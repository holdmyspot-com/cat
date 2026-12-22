package com.holdmyspot.cat.claude.runner;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.claude.installer.ClaudeWriteGrants.Launch;
import com.holdmyspot.cat.common.ExecutableFiles;
import com.holdmyspot.cat.common.HarnessExecutable;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.Waiting;
import com.holdmyspot.cat.common.WritabilityProbe;
import com.holdmyspot.cat.common.WriteProbeCleanup;
import com.holdmyspot.cat.common.WriteProbeResult;
import com.holdmyspot.cat.common.runner.ProcessOutput;
import com.holdmyspot.cat.common.runner.HarnessProcessTermination;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.StringJoiner;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Tests, in a Claude Code session's sandbox, whether commands can write folders. Claude Code has no sandbox
 * subcommand, so the test starts {@code claude -p} the way the session was started, in the session's project folder
 * and with the options that decide which settings apply, and asks it to run the write-probe command through its Bash
 * tool. The answer is read from the recorded result of that Bash call, never from the model's words: a model that says
 * that it ran the command, or that a folder is writable, settles nothing.
 * <p>
 * A folder is settled only by the output of the exact command that this class asks for. When Claude Code does not
 * start, does not end, does not call Bash, calls it with another command, or gets an error or an output that is not
 * the command's, every folder stays untested and the answer names the cause. A result that arrived settles the folders
 * even when Claude Code cannot be stopped afterwards.
 * <p>
 * Run it outside the sandbox, as the request server does: it starts a program that may not start inside one, and it
 * deletes the files that the command could not delete from inside.
 * <p>
 * <b>Thread safety:</b> This class is thread-safe if its collaborators are.
 */
public final class ClaudeWriteProbe implements WritabilityProbe
{
	/**
	 * How long a test waits for Claude Code by default: a model call and the start of the sandbox.
	 */
	public static final Duration DEFAULT_TIMEOUT = Duration.ofMinutes(3);
	/**
	 * The model that the test uses: the alias of Claude Code's cheapest model, because the test needs no capability
	 * beyond running one command. A session whose settings do not allow the model leaves the folders untested.
	 */
	private static final String MODEL = "haiku";
	/**
	 * How many turns Claude Code may take: the Bash call, and a turn of slack.
	 */
	private static final String MAXIMUM_TURNS = "3";
	/**
	 * How long to wait for the rest of Claude Code's output once the program has been stopped.
	 */
	private static final Duration OUTPUT_TIMEOUT = Duration.ofSeconds(5);
	/**
	 * The longest excerpt of Claude Code's output that a cause quotes.
	 */
	private static final int EXCERPT_LENGTH = 500;
	/**
	 * How many of Claude Code's last lines that are not JSON are kept, to quote them when it fails.
	 */
	private static final int KEPT_LINES = 5;
	private final Path claude;
	private final Path projectDirectory;
	private final Map<String, String> environment;
	private final Launch launch;
	private final Path writeProbe;
	private final JsonMapper json;
	private final ExecutableFiles executables;
	private final Waiting waiting;
	private final Duration timeout;

	/**
	 * Creates a write test.
	 *
	 * @param claude           the {@code claude} program; one that npm installed starts as its native program, as
	 *                         {@link HarnessExecutable} resolves it
	 * @param projectDirectory the session's project folder, which the program runs in
	 * @param environment      the program's complete environment, which the session's own gives it its configuration
	 *                         folder and sign-in
	 * @param launch           the options of the session's command line that decide which settings apply
	 * @param writeProbe       the write-probe command of the plugin, as an absolute path
	 * @param json             parses Claude Code's output
	 * @param executables      runs the program's file
	 * @param waiting          how to wait between attempts to delete a file that the command left
	 * @param timeout          how long the program may run
	 * @throws NullPointerException     if any argument is null
	 * @throws IllegalArgumentException if {@code projectDirectory} or {@code writeProbe} are relative, or
	 *                                  {@code timeout} is not positive
	 */
	public ClaudeWriteProbe(Path claude, Path projectDirectory, Map<String, String> environment, Launch launch,
		Path writeProbe, JsonMapper json, ExecutableFiles executables, Waiting waiting, Duration timeout)
	{
		requireThat(claude, "claude").isNotNull();
		requireThat(projectDirectory, "projectDirectory").isAbsolute();
		requireThat(environment, "environment").isNotNull();
		requireThat(launch, "launch").isNotNull();
		requireThat(writeProbe, "writeProbe").isAbsolute();
		requireThat(json, "json").isNotNull();
		requireThat(executables, "executables").isNotNull();
		requireThat(waiting, "waiting").isNotNull();
		requireThat(timeout, "timeout").isNotNull();
		requireThat(timeout.isPositive(), "timeout.isPositive()").isTrue();
		this.claude = claude;
		this.projectDirectory = projectDirectory;
		this.environment = Map.copyOf(environment);
		this.launch = launch;
		this.writeProbe = writeProbe;
		this.json = json;
		this.executables = executables;
		this.waiting = waiting;
		this.timeout = timeout;
	}

	/**
	 * Returns the shell command that the model is asked to run: the write-probe command with {@code --stdin}, which
	 * reads the folders from its standard input, one on each line.
	 *
	 * @param writeProbe the write-probe command, as an absolute path
	 * @param folders    the folders to test, whose names hold no line break
	 * @return the command
	 * @throws NullPointerException if any argument is null
	 */
	public static String command(Path writeProbe, List<Path> folders)
	{
		requireThat(writeProbe, "writeProbe").isNotNull();
		requireThat(folders, "folders").isNotNull();
		StringJoiner command = new StringJoiner(" ", "printf '%s\\n' ",
			" | " + quote(writeProbe.toString()) + " --stdin");
		for (Path folder : folders)
			command.add(quote(folder.toString()));
		return command.toString();
	}

	/**
	 * Quotes text for a POSIX shell.
	 *
	 * @param text the text
	 * @return the text in single quotes
	 */
	private static String quote(String text)
	{
		return "'" + text.replace("'", "'\\''") + "'";
	}

	@Override
	public Map<Path, Result> test(List<Path> folders) throws IOException
	{
		requireThat(folders, "folders").isNotEmpty();
		Map<Path, Result> answers = new LinkedHashMap<>();
		List<Path> testable = new ArrayList<>();
		for (Path folder : folders)
		{
			String name = folder.toString();
			if (name.indexOf('\n') >= 0 || name.indexOf('\r') >= 0)
			{
				answers.put(folder, new Result.CouldNotRun("the folder's name holds a line break, which the " +
					"write-probe command cannot read from its standard input"));
			}
			else
				testable.add(folder);
		}
		if (testable.isEmpty())
			return answers;
		String command = command(writeProbe, testable);
		Outcome outcome = run(command);
		Optional<String> failure = outcome.failure();
		if (failure.isPresent())
		{
			for (Path folder : testable)
				answers.put(folder, new Result.CouldNotRun(failure.get()));
			return answers;
		}
		List<WriteProbeResult> results = parse(outcome.output());
		// The command ran outside the sandbox's reach for this part: it deletes what the sandboxed command could not
		WriteProbeCleanup.deleteLeftovers(results, waiting);
		Map<Path, WriteProbeResult> byFolder = new HashMap<>();
		for (WriteProbeResult result : results)
			byFolder.put(Path.of(result.folder()), result);
		for (Path folder : testable)
		{
			WriteProbeResult result = byFolder.get(folder);
			answers.put(folder, switch (result)
			{
				case WriteProbeResult.Created _ -> Result.Created.INSTANCE;
				case WriteProbeResult.Refused refused ->
				{
					String reason = refused.reason();
					if (reason.isBlank())
						reason = "the write was refused";
					yield new Result.Refused(reason);
				}
				case null ->
				{
					if (results.isEmpty())
					{
						yield new Result.CouldNotRun("the Bash result was not the output of the write-probe " +
							"command: " + excerpt(outcome.output()));
					}
					yield new Result.CouldNotRun("the write-probe command printed no result for this folder");
				}
			});
		}
		return answers;
	}

	/**
	 * Reads the results that the command printed. A line that is not a result, such as a shell's message, is skipped.
	 *
	 * @param output the Bash result's text
	 * @return the results
	 */
	private List<WriteProbeResult> parse(String output)
	{
		List<WriteProbeResult> results = new ArrayList<>();
		for (String line : output.lines().toList())
		{
			try
			{
				results.addAll(WriteProbeResult.parse(json, line));
			}
			catch (IOException _)
			{
				// Not a result
			}
		}
		return results;
	}

	/**
	 * Starts Claude Code, has it run the command and returns the recorded result of the Bash call.
	 *
	 * @param command the command that the model is asked to run
	 * @return the result's text, or why there is none
	 */
	// drain() closes the output on every path that reads it, once the reader has taken in what there is
	@SuppressWarnings("PMD.CloseResource")
	private Outcome run(String command)
	{
		Process process;
		try
		{
			HarnessExecutable program = HarnessExecutable.resolve(claude, Platform.current(), environment);
			ProcessBuilder builder = new ProcessBuilder(commandLine(program.program()));
			builder.directory(projectDirectory.toFile());
			builder.redirectErrorStream(true);
			builder.environment().clear();
			builder.environment().putAll(environment);
			program.applyTo(builder.environment());
			process = executables.run(builder);
		}
		catch (IOException e)
		{
			return Outcome.failed("could not start " + claude + ": " + e.getMessage());
		}
		Transcript transcript = new Transcript(command);
		CompletableFuture<Void> resultSeen = new CompletableFuture<>();
		ProcessOutput output = new ProcessOutput(process, process.getInputStream());
		Thread reader = Thread.ofVirtual().start(() -> read(output, transcript, resultSeen));
		try
		{
			try (OutputStream input = process.getOutputStream())
			{
				input.write(prompt(command).getBytes(UTF_8));
			}
		}
		catch (IOException _)
		{
			// Claude Code ended before it read the request, which its output and exit status then explain
		}
		boolean timedOut = false;
		try
		{
			CompletableFuture.anyOf(process.onExit(), resultSeen).get(timeout.toMillis(), TimeUnit.MILLISECONDS);
		}
		catch (TimeoutException _)
		{
			timedOut = true;
		}
		catch (ExecutionException _)
		{
			// Neither future fails
		}
		catch (InterruptedException _)
		{
			try
			{
				HarnessProcessTermination.terminateForcibly(process, "Claude Code");
			}
			catch (IOException _)
			{
				// The interruption is why the test has no result, whether or not Claude Code stopped
			}
			output.endAfterAvailable();
			drain(reader, output);
			Thread.currentThread().interrupt();
			return Outcome.failed("the test was interrupted");
		}
		// Once the Bash call has returned, nothing else that Claude Code does matters: stop it and keep the cost down. A
		// program that has ended needs no stop. The output stays readable, because a program that ran out of time may
		// have printed the result without the reader having read it
		Optional<String> stopFailure = Optional.empty();
		if (process.isAlive())
		{
			try
			{
				HarnessProcessTermination.terminateForciblyKeepingOutput(process, "Claude Code");
			}
			catch (IOException e)
			{
				stopFailure = Optional.of("could not stop Claude Code: " + e.getMessage());
				output.endAfterAvailable();
			}
		}
		drain(reader, output);
		if (stopFailure.isEmpty())
			return transcript.outcome(timedOut, timeout, exitStatus(process));
		// A result that arrived stands, whether or not Claude Code stopped
		Outcome outcome = transcript.outcome(timedOut, timeout, Optional.empty());
		if (outcome.failure().isPresent())
			return Outcome.failed(stopFailure.get());
		return outcome;
	}

	/**
	 * Waits for the reader to take in the rest of Claude Code's output, and then ends it. The reader has ended once
	 * this method returns.
	 *
	 * @param reader the thread that reads the output
	 * @param output the output
	 */
	private static void drain(Thread reader, ProcessOutput output)
	{
		boolean interrupted = false;
		try
		{
			reader.join(OUTPUT_TIMEOUT);
		}
		catch (InterruptedException _)
		{
			interrupted = true;
		}
		try
		{
			output.close();
		}
		catch (IOException _)
		{
			// The output is read, and the reader ends whether or not the pipe closes
		}
		while (true)
		{
			try
			{
				reader.join();
				break;
			}
			catch (InterruptedException _)
			{
				interrupted = true;
			}
		}
		if (interrupted)
			Thread.currentThread().interrupt();
	}

	/**
	 * Returns the program's command line: the options that make it print the session's events and run only Bash, and
	 * the options of the session's own command line that decide which settings apply, so that it runs in the same
	 * sandbox.
	 *
	 * @param program the program that starts Claude Code
	 * @return the command line
	 */
	private List<String> commandLine(Path program)
	{
		List<String> arguments = new ArrayList<>();
		arguments.add(program.toString());
		arguments.addAll(List.of("-p", "--output-format", "stream-json", "--verbose", "--no-session-persistence",
			"--model", MODEL, "--max-turns", MAXIMUM_TURNS, "--tools", "Bash"));
		if (!launch.addDirectories().isEmpty())
		{
			arguments.add("--add-dir");
			arguments.addAll(launch.addDirectories());
		}
		launch.settings().ifPresent(settings ->
		{
			arguments.add("--settings");
			arguments.add(settings);
		});
		launch.settingSources().ifPresent(sources ->
		{
			arguments.add("--setting-sources");
			arguments.add(String.join(",", sources));
		});
		if (!launch.deniedTools().isEmpty())
		{
			arguments.add("--disallowedTools");
			arguments.addAll(launch.deniedTools());
		}
		if (launch.restricted())
			arguments.add("--restricted");
		return arguments;
	}

	/**
	 * Returns the request that the model gets.
	 *
	 * @param command the command to run
	 * @return the request
	 */
	private static String prompt(String command)
	{
		return "Run the command below once with the Bash tool. Run it exactly as it is written, without changing it " +
			"or adding anything, and run no other command. Then reply with the single word done.\n\n" + command + "\n";
	}

	/**
	 * Reads Claude Code's output until it ends.
	 *
	 * @param output     Claude Code's output
	 * @param transcript records the output
	 * @param resultSeen completed when the Bash call of the command has returned
	 */
	private void read(InputStream output, Transcript transcript, CompletableFuture<Void> resultSeen)
	{
		try (BufferedReader lines = new BufferedReader(new InputStreamReader(output, UTF_8)))
		{
			String line = lines.readLine();
			while (line != null)
			{
				if (transcript.accept(json, line))
					resultSeen.complete(null);
				line = lines.readLine();
			}
		}
		catch (IOException _)
		{
			// The program ended or was stopped; what it printed before that is all that there is
		}
	}

	/**
	 * Returns the program's exit status.
	 *
	 * @param process the stopped program's process
	 * @return the status, or empty if the program has not ended
	 */
	private static Optional<Integer> exitStatus(Process process)
	{
		try
		{
			process.waitFor(OUTPUT_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS);
			return Optional.of(process.exitValue());
		}
		catch (IllegalThreadStateException _)
		{
			return Optional.empty();
		}
		catch (InterruptedException _)
		{
			Thread.currentThread().interrupt();
			return Optional.empty();
		}
	}

	/**
	 * Returns the start of a text, for a cause to quote.
	 *
	 * @param text the text
	 * @return the text without surrounding whitespace, shortened to {@link #EXCERPT_LENGTH}
	 */
	private static String excerpt(String text)
	{
		String stripped = text.strip();
		if (stripped.length() <= EXCERPT_LENGTH)
			return stripped;
		return stripped.substring(0, EXCERPT_LENGTH) + "...";
	}

	/**
	 * What the test learned from Claude Code.
	 *
	 * @param output  the text of the Bash result of the command, or an empty string if there is none
	 * @param failure why there is no usable result, or empty if there is one
	 */
	private record Outcome(String output, Optional<String> failure)
	{
		/**
		 * Returns an outcome that has no result.
		 *
		 * @param cause why
		 * @return the outcome
		 */
		static Outcome failed(String cause)
		{
			return new Outcome("", Optional.of(cause));
		}
	}

	/**
	 * Records what Claude Code printed that concerns the Bash call of the command. Only the thread that reads the
	 * output changes it, and {@link #outcome} reads it after that thread has ended.
	 */
	private static final class Transcript
	{
		private final String command;
		/**
		 * The identifiers of the Bash calls of the command.
		 */
		private final Set<String> calls = new HashSet<>();
		private boolean otherBashCall;
		private boolean anyBashCall;
		private String result;
		private boolean resultIsError;
		private String errorReport = "";
		private final Deque<String> otherLines = new ArrayDeque<>();

		/**
		 * Creates a transcript.
		 *
		 * @param command the command that the model was asked to run
		 */
		Transcript(String command)
		{
			this.command = command;
		}

		/**
		 * Records one line of Claude Code's output.
		 *
		 * @param json the JSON mapper
		 * @param line the line
		 * @return {@code true} if the line is the first result of the command's Bash call
		 */
		boolean accept(JsonMapper json, String line)
		{
			JsonNode event;
			try
			{
				event = json.readTree(line);
			}
			catch (JacksonException _)
			{
				keep(line);
				return false;
			}
			if (!event.isObject())
			{
				keep(line);
				return false;
			}
			String type = event.path("type").asString("");
			if (type.equals("result") && event.path("is_error").asBoolean(false))
				errorReport = event.path("result").asString("");
			boolean first = false;
			for (JsonNode block : event.path("message").path("content"))
			{
				if (accept(type, block))
					first = true;
			}
			return first;
		}

		/**
		 * Records one content block of a line of Claude Code's output.
		 *
		 * @param type  the line's type
		 * @param block the block
		 * @return {@code true} if the block is the first result of the command's Bash call
		 */
		private boolean accept(String type, JsonNode block)
		{
			String blockType = block.path("type").asString("");
			if (type.equals("assistant") && blockType.equals("tool_use") && block.path("name").asString("").equals("Bash"))
			{
				anyBashCall = true;
				if (block.path("input").path("command").asString("").equals(command))
					calls.add(block.path("id").asString(""));
				else
					otherBashCall = true;
				return false;
			}
			if (type.equals("user") && blockType.equals("tool_result") && result == null &&
				calls.contains(block.path("tool_use_id").asString("")))
			{
				result = text(block.path("content"));
				resultIsError = block.path("is_error").asBoolean(false);
				return true;
			}
			return false;
		}

		/**
		 * Keeps one of the last lines that are not JSON.
		 *
		 * @param line the line
		 */
		private void keep(String line)
		{
			if (line.isBlank())
				return;
			if (otherLines.size() == KEPT_LINES)
				otherLines.removeFirst();
			otherLines.addLast(line.strip());
		}

		/**
		 * Returns the text of a result's content, which Claude Code prints either as a string or as a list of blocks.
		 *
		 * @param content the {@code content} of a {@code tool_result} block
		 * @return the text, with the text blocks of a list joined by newlines
		 */
		private static String text(JsonNode content)
		{
			if (content.isString())
				return content.asString();
			StringJoiner text = new StringJoiner("\n");
			for (JsonNode block : content)
			{
				if (block.path("type").asString("").equals("text"))
					text.add(block.path("text").asString(""));
			}
			return text.toString();
		}

		/**
		 * Returns what the test learned.
		 *
		 * @param timedOut   {@code true} if the program was stopped because it did not end in time
		 * @param timeout    how long it was given
		 * @param exitStatus the program's exit status, if it has ended
		 * @return the outcome
		 */
		Outcome outcome(boolean timedOut, Duration timeout, Optional<Integer> exitStatus)
		{
			if (result != null)
			{
				if (resultIsError)
					return Outcome.failed("Claude Code's Bash tool reported an error: " + excerpt(result));
				return new Outcome(result, Optional.empty());
			}
			String quoted = "";
			if (!otherLines.isEmpty())
				quoted = ", having printed: " + excerpt(String.join(" / ", otherLines));
			if (!errorReport.isBlank())
				quoted += ", having reported an error: " + excerpt(errorReport);
			if (timedOut)
			{
				return Outcome.failed("Claude Code did not end within " + timeout.toSeconds() +
					" seconds and had not returned the result of the write-probe command" + quoted);
			}
			if (exitStatus.isPresent() && exitStatus.get() != 0)
			{
				return Outcome.failed("Claude Code ended with status " + exitStatus.get() + " before it returned the " +
					"result of the write-probe command" + quoted);
			}
			if (!calls.isEmpty())
			{
				return Outcome.failed("Claude Code ended before the Bash call of the write-probe command returned" +
					quoted);
			}
			if (otherBashCall)
			{
				return Outcome.failed("Claude Code ran a command other than the write-probe command through its " +
					"Bash tool");
			}
			if (anyBashCall)
				return Outcome.failed("Claude Code did not run the write-probe command through its Bash tool");
			return Outcome.failed("Claude Code did not run the write-probe command through its Bash tool" + quoted);
		}
	}
}
