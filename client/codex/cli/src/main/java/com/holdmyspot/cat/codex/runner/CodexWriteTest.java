package com.holdmyspot.cat.codex.runner;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.common.CommandLineArguments;
import com.holdmyspot.cat.common.JvmScope;
import com.holdmyspot.cat.common.HarnessExecutable;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.WritabilityProbe;
import com.holdmyspot.cat.common.WriteProbeCleanup;
import com.holdmyspot.cat.common.WriteProbeResult;
import com.holdmyspot.cat.common.runner.HarnessProcessTermination;
import com.holdmyspot.cat.common.runner.ProcessOutput;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Tests whether the commands of a Codex session can write a folder, by running CAT's write-probe command under
 * {@code codex sandbox}, which applies the sandbox that the session's own configuration selects. A sandbox that CAT
 * built from its own reading of that configuration would repeat the reading, and so prove nothing.
 * <p>
 * The test runs {@code codex sandbox -P <profile> -C <working directory> -c <override>... -p <configuration profile>
 * --include-managed-config -- <write-probe command> --stdin}, with each folder on a line of the command's standard
 * input. The code that starts {@code codex} runs outside the session's sandbox, so it also deletes a file that the
 * command created and could not delete.
 * <p>
 * A session that selects no permissions profile, because it uses the legacy {@code sandbox_mode}, is not tested. A
 * {@code codex} that cannot start or does not end in time, that does not accept an option of {@code codex sandbox},
 * or whose output is not the command's results, makes the test throw an {@link IOException} that names the cause, so
 * that each folder stays "may be writable".
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 */
@SuppressWarnings({"PMD.TestClassWithoutTestCases", "PMD.UnitTestShouldUseTestAnnotation"})
public final class CodexWriteTest implements WritabilityProbe
{
	/**
	 * The most of {@code codex}'s standard output that is read, in bytes.
	 */
	private static final int MAXIMUM_OUTPUT_BYTES = 1 << 20;
	/**
	 * The most of {@code codex}'s error output that is kept, in bytes.
	 */
	private static final int MAXIMUM_ERROR_BYTES = 1 << 14;
	/**
	 * The longest that a line of {@code codex}'s error output is quoted in a message.
	 */
	private static final int MAXIMUM_QUOTED_CHARACTERS = 300;
	private static final Pattern REFUSED_OPTION = Pattern.compile("unexpected argument '([^']+)'");

	/**
	 * How the session selects its sandbox.
	 */
	public sealed interface Selection
	{
		/**
		 * The session selects a named permissions profile, which {@code codex sandbox -P} applies.
		 *
		 * @param name the profile's name, such as {@code :workspace} or a profile that the configuration defines
		 */
		record Profile(String name) implements Selection
		{
			/**
			 * Creates a selection.
			 *
			 * @param name the profile's name
			 * @throws NullPointerException     if {@code name} is null
			 * @throws IllegalArgumentException if {@code name} is blank
			 */
			public Profile
			{
				requireThat(name, "name").isNotBlank();
			}
		}

		/**
		 * The session selects its sandbox with the legacy {@code sandbox_mode}, which {@code codex sandbox} has no
		 * option for.
		 *
		 * @param setting the setting that selects the sandbox, for the message
		 */
		record Legacy(String setting) implements Selection
		{
			/**
			 * Creates a selection.
			 *
			 * @param setting the setting that selects the sandbox
			 * @throws NullPointerException     if {@code setting} is null
			 * @throws IllegalArgumentException if {@code setting} is blank
			 */
			public Legacy
			{
				requireThat(setting, "setting").isNotBlank();
			}
		}
	}

	/**
	 * What the test replays of the Codex session that it tests.
	 *
	 * @param selection        how the session selects its sandbox
	 * @param workingDirectory the session's working directory
	 * @param overrides        the {@code key=value} overrides of the session's command line, in the order that Codex
	 *                         applies them
	 * @param configProfile    the configuration profile that the session's {@code -p} selects, or empty if none
	 */
	public record Session(Selection selection, Path workingDirectory, List<String> overrides,
		Optional<String> configProfile)
	{
		/**
		 * Creates a session.
		 *
		 * @param selection        how the session selects its sandbox
		 * @param workingDirectory the session's working directory
		 * @param overrides        the {@code key=value} overrides of the session's command line
		 * @param configProfile    the configuration profile that the session's {@code -p} selects, or empty if none
		 * @throws NullPointerException     if any argument is null
		 * @throws IllegalArgumentException if {@code workingDirectory} is relative
		 */
		public Session
		{
			requireThat(selection, "selection").isNotNull();
			requireThat(workingDirectory, "workingDirectory").isAbsolute();
			overrides = List.copyOf(overrides);
			requireThat(configProfile, "configProfile").isNotNull();
		}
	}

	private final JvmScope scope;
	private final Path codex;
	private final Path writeProbe;
	private final Session session;
	private final Map<String, String> environment;
	private final Duration timeout;

	/**
	 * Creates a write test.
	 *
	 * @param scope       the scope that supplies the JSON mapper, the process starter and the waiting
	 * @param codex       the Codex executable; a {@code codex} that npm installed starts as its native program, as
	 *                    {@link HarnessExecutable} resolves it
	 * @param writeProbe  CAT's write-probe command, which reads its folders from standard input
	 * @param session     the session to test
	 * @param environment the environment of the {@code codex} process, which is the session's, so that Codex finds the
	 *                    configuration that the session uses
	 * @param timeout     how long to wait for {@code codex sandbox} to end
	 * @throws NullPointerException     if any argument is null
	 * @throws IllegalArgumentException if {@code timeout} is not positive
	 */
	public CodexWriteTest(JvmScope scope, Path codex, Path writeProbe, Session session,
		Map<String, String> environment, Duration timeout)
	{
		requireThat(scope, "scope").isNotNull();
		requireThat(codex, "codex").isNotNull();
		requireThat(writeProbe, "writeProbe").isNotNull();
		requireThat(session, "session").isNotNull();
		requireThat(environment, "environment").isNotNull();
		requireThat(timeout, "timeout").isNotNull();
		requireThat(timeout.isPositive(), "timeout.isPositive()").isTrue();
		this.scope = scope;
		this.codex = codex;
		this.writeProbe = writeProbe;
		this.session = session;
		this.environment = Map.copyOf(environment);
		this.timeout = timeout;
	}

	@Override
	public Map<Path, Result> test(List<Path> folders) throws IOException
	{
		requireThat(folders, "folders").isNotNull();
		Selection selection = session.selection();
		if (selection instanceof Selection.Legacy legacy)
		{
			throw new IOException("the session selects its sandbox with " + legacy.setting() + ", not with a " +
				"permissions profile, and CAT tests only a session that selects a permissions profile");
		}
		String profile = ((Selection.Profile) selection).name();
		Map<Path, Result> answers = new LinkedHashMap<>();
		Map<String, Path> asked = new LinkedHashMap<>();
		for (Path folder : folders)
		{
			String name = folder.toAbsolutePath().toString();
			if (name.indexOf('\n') >= 0 || name.indexOf('\r') >= 0)
			{
				answers.put(folder, new Result.CouldNotRun("the folder's name holds a line break, which the " +
					"write-probe command cannot read from standard input"));
			}
			else
				asked.put(name, folder);
		}
		if (asked.isEmpty())
			return answers;
		Output output = run(profile, List.copyOf(asked.keySet()));
		if (output.exit() != 0)
			throw new IOException(failure(output));
		List<WriteProbeResult> results;
		try
		{
			results = WriteProbeResult.parse(scope.json(), output.stdout());
		}
		catch (IOException e)
		{
			throw new IOException("`codex sandbox` printed something other than the write-probe command's results" +
				quotedFirstLine(output.stdout()).map(line -> ": " + line).orElse(""), e);
		}
		if (results.isEmpty())
		{
			throw new IOException("`codex sandbox` ran the write-probe command, which printed no result" +
				quotedFirstLine(output.stderr()).map(line -> ": " + line).orElse(""));
		}
		for (WriteProbeResult result : results)
		{
			Path folder = asked.get(result.folder());
			if (folder == null)
				continue;
			switch (result)
			{
				case WriteProbeResult.Created _ -> answers.put(folder, Result.Created.INSTANCE);
				case WriteProbeResult.Refused refused -> answers.put(folder, refusal(refused));
			}
		}
		// This code runs outside the sandbox, so it can delete what the command could not
		WriteProbeCleanup.deleteLeftovers(results, scope.waiting());
		return answers;
	}

	/**
	 * Returns the answer for a refused folder.
	 *
	 * @param refused the command's result
	 * @return the answer, which gives the operating system's reason, or says that it gave none
	 */
	private static Result refusal(WriteProbeResult.Refused refused)
	{
		String reason = refused.reason();
		if (reason.isBlank())
			reason = "the operating system gave no reason";
		return new Result.Refused(reason);
	}

	/**
	 * What {@code codex sandbox} did.
	 *
	 * @param exit   its exit status
	 * @param stdout what it printed to its standard output
	 * @param stderr the start of what it printed to its standard error
	 */
	private record Output(int exit, String stdout, String stderr)
	{
	}

	/**
	 * Starts {@code codex sandbox} and waits for it.
	 *
	 * @param profile the permissions profile
	 * @param folders the folders to give the command, one for each line of its standard input
	 * @return what it did
	 * @throws IOException if {@code codex} cannot start, does not end in time or is interrupted
	 */
	@SuppressWarnings("PMD.CloseResource")
	private Output run(String profile, List<String> folders) throws IOException
	{
		List<String> command = new ArrayList<>(List.of("sandbox", "-P", profile, "-C",
			session.workingDirectory().toString()));
		for (String override : session.overrides())
			command.addAll(List.of("-c", override));
		session.configProfile().ifPresent(name -> command.addAll(List.of("-p", name)));
		command.addAll(List.of("--include-managed-config", "--", writeProbe.toString(), "--stdin"));
		// Java passes an argument's double quotes to a Windows program unescaped, so Codex would receive the
		// argument without them
		if (Platform.current().isWindows())
			command.replaceAll(CommandLineArguments::quote);
		Process process;
		try
		{
			HarnessExecutable program = HarnessExecutable.resolve(codex, Platform.current(), environment);
			command.addFirst(program.program().toString());
			ProcessBuilder builder = new ProcessBuilder(command).directory(session.workingDirectory().toFile());
			builder.environment().clear();
			builder.environment().putAll(environment);
			program.applyTo(builder.environment());
			process = scope.executableFiles().run(builder);
		}
		catch (IOException e)
		{
			throw new IOException("could not start " + codex + ": " + e.getMessage(), e);
		}
		AtomicReference<String> stdout = new AtomicReference<>("");
		AtomicReference<String> stderr = new AtomicReference<>("");
		byte[] input = String.join("\n", folders).concat("\n").getBytes(UTF_8);
		Thread writer = Thread.ofVirtual().start(() -> writeInput(process.getOutputStream(), input));
		// Neither stream waits for a process that left codex's process tree and holds a pipe open
		ProcessOutput output = new ProcessOutput(process, process.getInputStream());
		ProcessOutput error = new ProcessOutput(process, process.getErrorStream());
		Thread outputReader = Thread.ofVirtual().start(() -> stdout.set(readOutput(output, MAXIMUM_OUTPUT_BYTES)));
		Thread errorReader = Thread.ofVirtual().start(() -> stderr.set(readOutput(error, MAXIMUM_ERROR_BYTES)));
		try
		{
			if (!process.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS))
			{
				throw new IOException("`codex sandbox` did not end within " + timeout.toSeconds() + " seconds" +
					seconds(timeout));
			}
			// These end without a limit, because each stream ends once codex has exited
			outputReader.join();
			errorReader.join();
		}
		catch (InterruptedException e)
		{
			Thread.currentThread().interrupt();
			throw new IOException("the write test was interrupted", e);
		}
		finally
		{
			// Stop what codex started too and wait for it, so that nothing that it started goes on running in the
			// session's working directory
			try
			{
				if (process.isAlive())
					HarnessProcessTermination.terminate(process, "codex");
			}
			finally
			{
				// A codex that could not be stopped never exits, so this is what ends the readers
				output.endAfterAvailable();
				error.endAfterAvailable();
				writer.interrupt();
			}
		}
		return new Output(process.exitValue(), stdout.get(), stderr.get());
	}

	/**
	 * Returns the precision that a timeout needs when it is under a second.
	 *
	 * @param timeout the timeout
	 * @return text that follows the whole seconds, or an empty string
	 */
	private static String seconds(Duration timeout)
	{
		if (timeout.toSeconds() == 0)
			return " (" + timeout.toMillis() + " ms)";
		return "";
	}

	/**
	 * Writes the folders to the command's standard input and closes it.
	 *
	 * @param stream the standard input of the process
	 * @param input  the folders
	 */
	private static void writeInput(OutputStream stream, byte[] input)
	{
		try (stream)
		{
			stream.write(input);
		}
		catch (IOException _)
		{
			// The process ended without reading its input, which its exit status and output report
		}
	}

	/**
	 * Reads the start of a process's output and discards the rest, so that the process never blocks on a full pipe.
	 *
	 * @param stream  the process's output
	 * @param maximum the most bytes to keep
	 * @return the start of the output
	 */
	private static String readOutput(InputStream stream, int maximum)
	{
		try (stream)
		{
			String start = new String(stream.readNBytes(maximum), UTF_8);
			stream.transferTo(OutputStream.nullOutputStream());
			return start;
		}
		catch (IOException _)
		{
			// The process ended or was destroyed; what it printed before that is all that there is
			return "";
		}
	}

	/**
	 * Returns why {@code codex sandbox} failed. A {@code codex} that does not accept an option names it.
	 *
	 * @param output what the process did
	 * @return the message
	 */
	private static String failure(Output output)
	{
		Optional<String> line = quotedFirstLine(output.stderr());
		Matcher refused = REFUSED_OPTION.matcher(output.stderr());
		if (refused.find())
		{
			return "this Codex does not accept " + refused.group(1) + " in `codex sandbox`" +
				line.map(text -> " (it printed: " + text + ")").orElse("");
		}
		return "`codex sandbox` exited with status " + output.exit() + line.map(text -> ": " + text).orElse("");
	}

	/**
	 * Returns the first non-blank line of a text, shortened for a message.
	 *
	 * @param text the text
	 * @return the line, or empty if the text has none
	 */
	private static Optional<String> quotedFirstLine(String text)
	{
		for (String line : text.lines().toList())
		{
			String stripped = line.strip();
			if (stripped.isEmpty())
				continue;
			if (stripped.length() > MAXIMUM_QUOTED_CHARACTERS)
				stripped = stripped.substring(0, MAXIMUM_QUOTED_CHARACTERS) + "...";
			return Optional.of(stripped);
		}
		return Optional.empty();
	}
}
