package com.holdmyspot.cat.common.optimizer.cli;

import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.optimizer.campaign.Campaign;
import com.holdmyspot.cat.common.optimizer.campaign.Harness;
import com.holdmyspot.cat.common.optimizer.contract.AgentTier;
import com.holdmyspot.cat.common.optimizer.contract.RoleAgent;
import com.holdmyspot.cat.common.optimizer.contract.TierMappingEntry;
import com.holdmyspot.cat.common.optimizer.contract.TierProblemType;
import com.holdmyspot.cat.common.optimizer.contract.TierRun;
import com.holdmyspot.cat.common.optimizer.execution.FileTierJournal;
import com.holdmyspot.cat.common.optimizer.execution.TierJournal;
import com.holdmyspot.cat.common.optimizer.execution.TierMeasurement;
import com.holdmyspot.cat.common.optimizer.inventory.Sha256;
import com.holdmyspot.cat.common.optimizer.port.SessionHandle;
import com.holdmyspot.cat.common.optimizer.port.SessionPort;
import com.holdmyspot.cat.common.optimizer.port.SessionRequest;
import com.holdmyspot.cat.common.optimizer.port.SessionResult;
import com.holdmyspot.cat.common.optimizer.port.TokenUsage;
import com.holdmyspot.cat.common.optimizer.store.BundledTierMapping;
import com.holdmyspot.cat.common.optimizer.store.BundledTierMappingGenerator;
import com.holdmyspot.cat.common.optimizer.store.TierMappingDigests;
import com.holdmyspot.cat.common.runner.AuthenticationEvidence;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * The release command that measures the tier of each problem type of one harness on live sessions and writes that
 * harness's bundled tier mapping:
 * {@code generate-tier-mapping <harness> <output file> --confirm-live-calls [--keep-passed <report file>]
 * [--max-concurrency <n>]}.
 * <p>
 * The command makes live model calls, so it starts nothing without {@value #CONFIRMATION}. Its sessions, the contract
 * author's and each tier's, run through the harness's own runner on the login that the source home gives, and the
 * command refuses before it starts one when that login is the Claude API key. It writes the file only when every
 * problem type has a tier that answered every problem type case correctly, and reports the pairs that it measured and
 * the tokens that its sessions used. Whether or not it writes the file, it writes an evidence file beside it, named
 * {@code <output file name>.evidence.json}, which holds the cases and each tier's answers for each problem type that it
 * finished ({@link TierMappingEvidence}).
 * <p>
 * {@value #KEEP_PASSED} names the report of an earlier run of this command on the same harness. The command then keeps
 * each pair that the report passed, measures every other pair, and writes the mapping from both under the same rule. It
 * lists the kept pairs in its report, counts only the sessions and tokens of the pairs that it measured, and writes
 * evidence only for those. It cannot tell which agent definitions the earlier run measured, so its report says that
 * the kept tiers hold only if that report comes from the same release build ({@link TierMappingEarlierReport#CAVEAT}).
 * <p>
 * {@value Commands#MAX_CONCURRENCY} sets how many sessions of one tier run at once, as it does for the campaigns, and
 * its default is the campaigns' default. The sessions of the measurement run concurrently, so the command serializes
 * the start of a session and counts under a lock, and its mapping, evidence and report are those of a run with one
 * session at a time.
 * <p>
 * The command keeps a journal in {@code <output file name>.journal}, beside the output file, of each contract author
 * answer and each tier's answer that a session finished. A run that stops after it has started repeats none of them
 * when the same command runs again with the same agent definitions and prompts. The command deletes the journal once
 * every problem type has been measured, whether or not a tier answered every case, and keeps it when a session fails
 * or the command is interrupted.
 * <p>
 * <b>Thread Safety:</b> This class is not thread-safe, except that its sessions may run on several threads at once.
 */
final class TierMappingRelease
{
	static final String COMMAND = "generate-tier-mapping";
	static final String CONFIRMATION = "--confirm-live-calls";
	static final String KEEP_PASSED = "--keep-passed";
	private static final String USAGE = COMMAND + " <claude|codex> <output-file> " + CONFIRMATION + " [" + KEEP_PASSED +
		" <report-file>] [" + Commands.MAX_CONCURRENCY + " <1.." + Campaign.MAXIMUM_CEILING + ">]";
	private static final String JOURNAL_SUFFIX = ".journal";
	private static final String KEPT = "kept";
	private static final String KEPT_CAVEAT = "kept_caveat";
	private static final int MAXIMUM_ARGUMENT_LENGTH = 16_384;
	/**
	 * The longest argument that the command names as an unsupported option, so that it never echoes a long value.
	 */
	private static final int MAXIMUM_OPTION_LENGTH = 64;
	private final AbstractOptimizerCommandScope scope;
	private final Harness harness;
	private final Path output;
	private final PrintStream out;
	private final Path evidenceFile;
	private final Optional<TierMappingEarlierReport> earlier;
	private final int ceiling;
	private final Path journalFolder;
	private final Lock startLock = new ReentrantLock();
	private final Lock countLock = new ReentrantLock();
	private final List<TierMeasurement.Measured> measured = new ArrayList<>();
	private boolean evidenceWritten;
	private String evidenceFailure = "";
	private String journalFailure = "";
	private int sessions;
	private int unreported;
	private long input;
	private long cachedInput;
	private long outputTokens;
	private long reasoningOutput;

	/**
	 * Runs the command.
	 *
	 * @param scope the harness's scope
	 * @param args  the command's name and arguments, without the options that choose the sessions' credential
	 * @param out   receives the report or the failure
	 * @return 0 if the file was written, 1 if the measurement failed or a session was refused, or 2 for invalid
	 *   arguments, a missing confirmation, or a command that no harness session may run
	 * @throws NullPointerException if any argument is null
	 */
	static int run(AbstractOptimizerCommandScope scope, List<String> args, PrintStream out)
	{
		JsonMapper json = scope.json();
		List<String> operands = new ArrayList<>();
		Optional<String> reportName = Optional.empty();
		Optional<String> concurrency = Optional.empty();
		for (int index = 1; index < args.size(); ++index)
		{
			String value = args.get(index);
			if (value.equals(CONFIRMATION))
				continue;
			if (value.equals(KEEP_PASSED))
			{
				boolean hasFile = index + 1 < args.size() && !args.get(index + 1).startsWith("--") &&
					!args.get(index + 1).isBlank() && args.get(index + 1).length() <= MAXIMUM_ARGUMENT_LENGTH;
				if (reportName.isPresent() || !hasFile)
				{
					return invalid(json, out, KEEP_PASSED + " takes the report file of an earlier run, once. Expected " +
						USAGE);
				}
				++index;
				reportName = Optional.of(args.get(index));
				continue;
			}
			if (value.equals(Commands.MAX_CONCURRENCY))
			{
				boolean hasValue = index + 1 < args.size() && !args.get(index + 1).startsWith("--");
				if (concurrency.isPresent() || !hasValue)
				{
					return invalid(json, out, Commands.MAX_CONCURRENCY + " takes the number of sessions that run at once, " +
						"once. Expected " + USAGE);
				}
				++index;
				concurrency = Optional.of(args.get(index));
				continue;
			}
			if (value.startsWith("--") && value.length() <= MAXIMUM_OPTION_LENGTH)
			{
				out.println(Commands.statusMessage(json, "invalid_input", "Unsupported option: " + value + ". Expected " +
					USAGE));
				return 2;
			}
			operands.add(value);
		}
		if (operands.size() != 2 || operands.stream().anyMatch(value -> value.isBlank() ||
			value.length() > MAXIMUM_ARGUMENT_LENGTH))
		{
			return invalid(json, out, "Expected " + USAGE);
		}
		Optional<Harness> requested = Harness.fromCommandName(operands.getFirst());
		if (requested.isEmpty())
			return invalid(json, out, "Expected " + USAGE);
		int ceiling;
		try
		{
			String text = concurrency.orElse(null);
			if (text != null && text.length() > MAXIMUM_OPTION_LENGTH)
				text = text.substring(0, MAXIMUM_OPTION_LENGTH) + "...";
			ceiling = Commands.ceiling(text);
		}
		catch (InvalidCommandException e)
		{
			return invalid(json, out, e.getMessage() + ". Expected " + USAGE);
		}
		Path output;
		try
		{
			output = scope.directory().resolve(operands.get(1)).normalize();
		}
		catch (InvalidPathException _)
		{
			return invalid(json, out, "Expected " + USAGE);
		}
		Harness running = scope.harness();
		if (requested.get() != running)
		{
			return invalid(json, out, "This launcher runs the sessions of " + running.commandName() + ", so it cannot " +
				"generate the tier mapping of " + requested.get().commandName() + ". Run the " +
				requested.get().commandName() + " launcher instead.");
		}
		Path folder = output.getParent();
		if (folder == null || !Files.isDirectory(folder) || Files.isDirectory(output))
		{
			return invalid(json, out, "The output file must be a file in an existing folder. Expected " + USAGE);
		}
		if (!args.contains(CONFIRMATION))
		{
			return invalid(json, out, COMMAND + " makes live model calls on the login of " + running.commandName() +
				" and spends its allowance. Run it again with " + CONFIRMATION + " to start them. Expected " + USAGE);
		}
		Optional<TierMappingEarlierReport> earlier = Optional.empty();
		if (reportName.isPresent())
		{
			try
			{
				Path file = scope.directory().resolve(reportName.get()).normalize();
				earlier = Optional.of(TierMappingEarlierReport.read(json, file, running));
			}
			catch (InvalidPathException _)
			{
				return invalid(json, out, "Expected " + USAGE);
			}
			catch (IllegalArgumentException e)
			{
				return invalid(json, out, e.getMessage());
			}
		}
		return new TierMappingRelease(scope, running, output, earlier, ceiling, out).generate();
	}

	/**
	 * Creates a command.
	 *
	 * @param scope   the harness's scope
	 * @param harness the harness whose mapping the command generates
	 * @param output  the file to write
	 * @param earlier the report of an earlier run whose passed pairs are kept, or empty to measure every pair
	 * @param ceiling the most sessions of one tier that run at once
	 * @param out     receives the report
	 */
	private TierMappingRelease(AbstractOptimizerCommandScope scope, Harness harness, Path output,
		Optional<TierMappingEarlierReport> earlier, int ceiling, PrintStream out)
	{
		this.scope = scope;
		this.harness = harness;
		this.output = output;
		this.evidenceFile = TierMappingEvidence.fileFor(output);
		this.earlier = earlier;
		this.ceiling = ceiling;
		this.journalFolder = output.resolveSibling(output.getFileName() + JOURNAL_SUFFIX);
		this.out = out;
	}

	/**
	 * Measures every problem type that is not kept and writes the mapping.
	 *
	 * @return the exit code
	 */
	private int generate()
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Optional<String> refusal = scope.noHarnessRefusal();
			if (refusal.isEmpty())
				refusal = scope.nestedSessionRefusal();
			if (refusal.isPresent())
				return status("refused", refusal.get(), 2);
			refusal = scope.launchRefusal();
			if (refusal.isEmpty())
				refusal = credentialRefusal(scope.sessions().authentication());
			if (refusal.isPresent())
				return status("refused", refusal.get(), 1);
			Optional<AuthenticationEvidence> authentication = scope.sessions().authentication();
			Path work = cleanup.add(Files.createTempDirectory(scope.temporaryDirectory(), "tier-mapping-"));
			TierJournal journal = new FileTierJournal(scope.json(), scope.fileReplacer(), journalFolder, fingerprint());
			TierMeasurement measurement = scope.tierMeasurement(this::runSession, work, journal, ceiling);
			BundledTierMapping mapping;
			try
			{
				mapping = BundledTierMappingGenerator.generate(harness.commandName(), kept(), problemType ->
				{
					TierMeasurement.Measured result = measurement.measure(problemType, harness.commandName());
					measured.add(result);
					return result.entry();
				}, scope.agentsFolder(), extension());
			}
			finally
			{
				writeEvidence();
				deleteFinishedJournal();
			}
			BundledTierMappingGenerator.write(scope.json(), mapping, output);
			ObjectNode report = report("generated", "Wrote the bundled tier mapping of " + harness.commandName() +
				" to " + output + "." + keptNotice() + evidenceNotice() + journalNotice());
			authentication.ifPresent(evidence -> report.set("authentication", evidence.toJson(scope.json())));
			out.println(scope.json().writeValueAsString(report));
			return 0;
		}
		catch (IOException e)
		{
			return failure(e.getMessage());
		}
		catch (InterruptedException _)
		{
			Thread.currentThread().interrupt();
			return failure("The measurement was interrupted, and no file was written.");
		}
	}

	/**
	 * Returns what identifies the agents and prompts that the sessions of the measurement run with, so that the journal
	 * of a run is not read by a run of other ones.
	 *
	 * @return the harness and the digest of each agent definition and of each prompt
	 * @throws IOException if a definition or a prompt cannot be read
	 */
	private String fingerprint() throws IOException
	{
		StringBuilder text = new StringBuilder(harness.commandName());
		for (Map.Entry<String, Sha256> definition : TierMappingDigests.
			definitionDigests(scope.agentsFolder(), extension()).entrySet())
		{
			text.append('\n').append(definition.getKey()).append('=').append(definition.getValue().hex());
		}
		for (Map.Entry<RoleAgent, Sha256> prompt : TierMappingDigests.promptDigests().entrySet())
			text.append('\n').append(prompt.getKey().label()).append('=').append(prompt.getValue().hex());
		return text.toString();
	}

	/**
	 * Deletes the journal once every problem type has been measured, whether or not a tier answered each of its cases,
	 * because the run that repeats a finished run measures from the start. A journal that cannot be deleted is kept, and
	 * {@link #journalNotice()} says so.
	 */
	private void deleteFinishedJournal()
	{
		if (measured.size() + kept().size() < TierProblemType.values().length)
			return;
		try
		{
			TemporaryDirectories.deleteRecursively(journalFolder);
		}
		catch (IOException e)
		{
			journalFailure = " The journal " + journalFolder + " cannot be deleted: " + e;
		}
	}

	/**
	 * Returns the sentence that tells the reader where the journal is, if one is left.
	 *
	 * @return a sentence that starts with a space and says that the same command run again repeats none of the sessions
	 *         that finished, or an empty string if there is no journal
	 */
	private String journalNotice()
	{
		if (!journalFailure.isEmpty())
			return journalFailure;
		if (!Files.isDirectory(journalFolder))
			return "";
		return " The sessions that finished are in the journal " + journalFolder + ", and running the same command " +
			"again repeats none of them.";
	}

	/**
	 * Writes the evidence file of the problem types that the measurement finished, whether the measurement succeeded,
	 * found no tier for a problem type, or stopped. A failure to write it does not replace the measurement's own result:
	 * it is kept for {@link #report(String, String)}, which names it.
	 */
	private void writeEvidence()
	{
		try
		{
			TierMappingEvidence.write(scope.json(), evidenceFile, harness.commandName(), measured);
			evidenceWritten = true;
		}
		catch (IOException e)
		{
			evidenceFailure = "The evidence file " + evidenceFile + " cannot be written: " + e;
		}
	}

	/**
	 * Returns the sentence that tells the reader where the evidence of the measurement is.
	 *
	 * @return a sentence that starts with a space and names the evidence file, or an empty string if the file was not
	 *         written. When pairs are kept, the sentence says that the evidence covers only the pairs measured in this
	 *         run.
	 */
	private String evidenceNotice()
	{
		if (!evidenceWritten)
			return "";
		if (earlier.isPresent())
		{
			return " The cases and each tier's answers of the pairs measured in this run are in " + evidenceFile +
				". It holds none of the kept pairs.";
		}
		return " The cases and each tier's answers are in " + evidenceFile + ".";
	}

	/**
	 * Returns the sentence that tells the reader which pairs were kept without being measured.
	 *
	 * @return a sentence that starts with a space and says how many pairs the earlier report kept, or an empty string
	 *         if no earlier report was given. It points to the caveat in the report.
	 */
	private String keptNotice()
	{
		if (earlier.isEmpty())
			return "";
		return " It kept " + kept().size() + " pairs of " + earlier.get().file() + " without measuring them; the field " +
			KEPT_CAVEAT + " says what that means.";
	}

	/**
	 * Returns the tier of each pair that this run keeps from the earlier report.
	 *
	 * @return the kept tiers, which are empty if no earlier report was given
	 */
	private Map<TierProblemType, AgentTier> kept()
	{
		return earlier.map(TierMappingEarlierReport::kept).orElse(Map.of());
	}

	/**
	 * Returns why the sessions may not run on the credential that they would use.
	 *
	 * @param authentication the authentication that the sessions report
	 * @return the reason, or empty if the credential may be used
	 * @throws IOException if the credential cannot be examined
	 */
	private Optional<String> credentialRefusal(Optional<AuthenticationEvidence> authentication) throws IOException
	{
		if (authentication.isPresent())
			return scope.credentialRefusal(authentication.get());
		if (harness != Harness.CLAUDE)
			return Optional.empty();
		return Optional.of("The runner of these sessions chooses their credential without this command, so the " +
			"command cannot show that it avoids the Claude API key. Run it from a session that is not nested.");
	}

	/**
	 * Returns the extension of the harness's agent definitions.
	 *
	 * @return the extension, without the dot
	 */
	private String extension()
	{
		return switch (harness)
		{
			case CLAUDE -> "md";
			case CODEX -> "toml";
		};
	}

	/**
	 * Runs one session of the measurement, waits for its result and counts its tokens.
	 *
	 * @param request the session's request
	 * @param role    the role that the session is for
	 * @param agent   the agent that the session runs under
	 * @return the session's result
	 * @throws IOException          if the session cannot start
	 * @throws InterruptedException if the thread is interrupted while it waits, in which case the session is interrupted
	 */
	private SessionResult runSession(SessionRequest request, RoleAgent role, String agent)
		throws IOException, InterruptedException
	{
		SessionPort port = scope.sessions();
		SessionHandle handle;
		startLock.lock();
		try
		{
			handle = port.start(request);
		}
		finally
		{
			startLock.unlock();
		}
		SessionResult result;
		try
		{
			result = handle.completion().toCompletableFuture().get();
		}
		catch (ExecutionException e)
		{
			result = new SessionResult.Failed("The " + role.label() + " measurement session under the " + agent +
				" agent failed: " + e.getCause(), List.of());
		}
		catch (InterruptedException e)
		{
			handle.interrupt();
			throw e;
		}
		TokenUsage usage = null;
		if (result instanceof SessionResult.Completed completed)
			usage = completed.usage();
		if (usage == null)
			usage = handle.usage().orElse(null);
		count(usage);
		return result;
	}

	/**
	 * Counts one session.
	 *
	 * @param usage the tokens that the session reported, or {@code null} if it reported none
	 */
	private void count(TokenUsage usage)
	{
		countLock.lock();
		try
		{
			++sessions;
			if (usage == null)
			{
				++unreported;
				return;
			}
			input += usage.input();
			cachedInput += usage.cachedInput();
			outputTokens += usage.output();
			reasoningOutput += usage.reasoningOutput();
		}
		finally
		{
			countLock.unlock();
		}
	}

	/**
	 * Builds the report of the pairs that were measured and the cost of the sessions that ran.
	 *
	 * @param status  the status
	 * @param message the explanation
	 * @return the report
	 */
	private ObjectNode report(String status, String message)
	{
		JsonMapper json = scope.json();
		ObjectNode report = json.createObjectNode();
		report.put("status", status);
		report.put("message", message);
		report.put(TierMappingEarlierReport.HARNESS, harness.commandName());
		ArrayNode pairs = report.putArray(TierMappingEarlierReport.PAIRS);
		for (TierProblemType problemType : TierProblemType.values())
		{
			AgentTier keptTier = kept().get(problemType);
			if (keptTier != null)
			{
				pairs.addObject().put(TierMappingEarlierReport.AGENT, problemType.role().label()).
					put(TierMappingEarlierReport.PROBLEM_TYPE, problemType.label()).
					put(TierMappingEarlierReport.PASSED, true).put(TierMappingEarlierReport.TIER, keptTier.suffix()).
					put(KEPT, true);
				continue;
			}
			for (TierMeasurement.Measured result : measured)
			{
				if (result.entry().problemType() == problemType)
					addMeasuredPair(pairs.addObject(), result.entry());
			}
		}
		if (earlier.isPresent())
		{
			report.put("kept_from", earlier.get().file().toString());
			report.put(KEPT_CAVEAT, TierMappingEarlierReport.CAVEAT);
		}
		if (evidenceWritten)
			report.put("evidence_file", evidenceFile.toString());
		if (!evidenceFailure.isEmpty())
			report.put("evidence_error", evidenceFailure);
		report.put("sessions", sessions);
		ObjectNode tokens = report.putObject("tokens");
		tokens.put("input", input);
		tokens.put("cached_input", cachedInput);
		tokens.put("output", outputTokens);
		tokens.put("reasoning_output", reasoningOutput);
		tokens.put("sessions_without_usage", unreported);
		return report;
	}

	/**
	 * Describes a pair that this run measured.
	 *
	 * @param pair  the object to fill
	 * @param entry the pair's measurement
	 */
	private void addMeasuredPair(ObjectNode pair, TierMappingEntry entry)
	{
		pair.put(TierMappingEarlierReport.AGENT, entry.role().label());
		pair.put(TierMappingEarlierReport.PROBLEM_TYPE, entry.problemType().label());
		pair.put(TierMappingEarlierReport.PASSED, entry.passed());
		pair.put(TierMappingEarlierReport.TIER, entry.tier().suffix());
		if (earlier.isPresent())
			pair.put(KEPT, false);
		pair.put("voided_cases", entry.measurement().voidedCases().size());
		ArrayNode rounds = pair.putArray("rounds");
		for (List<TierRun> round : entry.measurement().rounds())
		{
			ArrayNode runs = rounds.addArray();
			for (TierRun run : round)
			{
				runs.addObject().put("tier", run.tier().suffix()).put("correct", run.correctCount()).
					put("cases", run.answers().size());
			}
		}
	}

	/**
	 * Prints a failure with the cost of the sessions that ran before it.
	 *
	 * @param message what failed
	 * @return the exit code, which is 1
	 */
	private int failure(String message)
	{
		out.println(scope.json().writeValueAsString(report("error", message + evidenceNotice() + journalNotice())));
		return 1;
	}

	/**
	 * Prints a refusal that happened before any session started.
	 *
	 * @param status   the status
	 * @param message  the explanation
	 * @param exitCode the exit code
	 * @return {@code exitCode}
	 */
	private int status(String status, String message, int exitCode)
	{
		out.println(Commands.statusMessage(scope.json(), status, message));
		return exitCode;
	}

	/**
	 * Prints invalid input.
	 *
	 * @param json    the JSON mapper
	 * @param out     receives the message
	 * @param message the explanation
	 * @return the exit code, which is 2
	 */
	private static int invalid(JsonMapper json, PrintStream out, String message)
	{
		out.println(Commands.statusMessage(json, "invalid_input", message));
		return 2;
	}
}
