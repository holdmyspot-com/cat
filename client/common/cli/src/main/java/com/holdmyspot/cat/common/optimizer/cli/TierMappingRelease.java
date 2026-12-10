package com.holdmyspot.cat.common.optimizer.cli;

import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.optimizer.campaign.Harness;
import com.holdmyspot.cat.common.optimizer.contract.RoleAgent;
import com.holdmyspot.cat.common.optimizer.contract.TierMappingEntry;
import com.holdmyspot.cat.common.optimizer.contract.TierRun;
import com.holdmyspot.cat.common.optimizer.execution.TierMeasurement;
import com.holdmyspot.cat.common.optimizer.port.SessionHandle;
import com.holdmyspot.cat.common.optimizer.port.SessionPort;
import com.holdmyspot.cat.common.optimizer.port.SessionRequest;
import com.holdmyspot.cat.common.optimizer.port.SessionResult;
import com.holdmyspot.cat.common.optimizer.port.TokenUsage;
import com.holdmyspot.cat.common.optimizer.store.BundledTierMapping;
import com.holdmyspot.cat.common.optimizer.store.BundledTierMappingGenerator;
import com.holdmyspot.cat.common.runner.AuthenticationEvidence;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ExecutionException;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * The release command that measures the tier of each problem type of one harness on live sessions and writes that
 * harness's bundled tier mapping: {@code generate-tier-mapping <harness> <output file> --confirm-live-calls}.
 * <p>
 * The command makes live model calls, so it starts nothing without {@value #CONFIRMATION}. Its sessions, the contract
 * author's and each tier's, run through the harness's own runner on the login that the source home gives, and the
 * command refuses before it starts one when that login is the Claude API key. It writes the file only when every
 * problem type has a tier that answered every problem type case correctly, and reports the pairs that it measured and
 * the tokens that its sessions used. Whether or not it writes the file, it writes an evidence file beside it, named
 * {@code <output file name>.evidence.json}, which holds the cases and each tier's answers for each problem type that it
 * finished ({@link TierMappingEvidence}).
 * <p>
 * <b>Thread Safety:</b> This class is not thread-safe.
 */
final class TierMappingRelease
{
	static final String COMMAND = "generate-tier-mapping";
	static final String CONFIRMATION = "--confirm-live-calls";
	private static final String USAGE = COMMAND + " <claude|codex> <output-file> " + CONFIRMATION;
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
	private final List<TierMeasurement.Measured> measured = new ArrayList<>();
	private boolean evidenceWritten;
	private String evidenceFailure = "";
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
		Optional<String> option = args.stream().skip(1).
			filter(value -> value.startsWith("--") && !value.equals(CONFIRMATION) &&
				value.length() <= MAXIMUM_OPTION_LENGTH).findFirst();
		if (option.isPresent())
		{
			out.println(Commands.statusMessage(json, "invalid_input", "Unsupported option: " + option.get() +
				". Expected " + USAGE));
			return 2;
		}
		List<String> operands = args.stream().skip(1).filter(value -> !value.equals(CONFIRMATION)).toList();
		if (operands.size() != 2 || operands.stream().anyMatch(value -> value.isBlank() ||
			value.length() > MAXIMUM_ARGUMENT_LENGTH))
		{
			return invalid(json, out, "Expected " + USAGE);
		}
		Optional<Harness> requested = Harness.fromCommandName(operands.getFirst());
		if (requested.isEmpty())
			return invalid(json, out, "Expected " + USAGE);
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
		return new TierMappingRelease(scope, running, output, out).generate();
	}

	/**
	 * Creates a command.
	 *
	 * @param scope   the harness's scope
	 * @param harness the harness whose mapping the command generates
	 * @param output  the file to write
	 * @param out     receives the report
	 */
	private TierMappingRelease(AbstractOptimizerCommandScope scope, Harness harness, Path output, PrintStream out)
	{
		this.scope = scope;
		this.harness = harness;
		this.output = output;
		this.evidenceFile = TierMappingEvidence.fileFor(output);
		this.out = out;
	}

	/**
	 * Measures every problem type and writes the mapping.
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
			TierMeasurement measurement = scope.tierMeasurement(this::runSession, work);
			BundledTierMapping mapping;
			try
			{
				mapping = BundledTierMappingGenerator.generate(harness.commandName(), problemType ->
				{
					TierMeasurement.Measured result = measurement.measure(problemType, harness.commandName());
					measured.add(result);
					return result.entry();
				}, scope.agentsFolder(), extension());
			}
			finally
			{
				writeEvidence();
			}
			BundledTierMappingGenerator.write(scope.json(), mapping, output);
			ObjectNode report = report("generated", "Wrote the bundled tier mapping of " + harness.commandName() +
				" to " + output + "." + evidenceNotice());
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
	 *         written
	 */
	private String evidenceNotice()
	{
		if (!evidenceWritten)
			return "";
		return " The cases and each tier's answers are in " + evidenceFile + ".";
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
		SessionHandle handle = port.start(request);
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
		report.put("harness", harness.commandName());
		ArrayNode pairs = report.putArray("pairs");
		for (TierMeasurement.Measured result : measured)
		{
			TierMappingEntry entry = result.entry();
			ObjectNode pair = pairs.addObject();
			pair.put("agent", entry.role().label());
			pair.put("problem_type", entry.problemType().label());
			pair.put("passed", entry.passed());
			pair.put("tier", entry.tier().suffix());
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
	 * Prints a failure with the cost of the sessions that ran before it.
	 *
	 * @param message what failed
	 * @return the exit code, which is 1
	 */
	private int failure(String message)
	{
		out.println(scope.json().writeValueAsString(report("error", message + evidenceNotice())));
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
