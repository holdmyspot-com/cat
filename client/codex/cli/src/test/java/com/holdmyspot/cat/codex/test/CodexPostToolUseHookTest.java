package com.holdmyspot.cat.codex.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;
import static java.util.concurrent.TimeUnit.MINUTES;

import com.holdmyspot.cat.codex.CodexPostToolUseHook;
import com.holdmyspot.cat.codex.CodexPostToolUseHook.FolderEmptying;
import com.holdmyspot.cat.codex.CodexReadPart;
import com.holdmyspot.cat.codex.CommandShell;
import com.holdmyspot.cat.common.TemporaryDirectories;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.io.UncheckedIOException;
import java.nio.file.AccessDeniedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BrokenBarrierException;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.testng.annotations.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Verifies that the Codex PostToolUse hook replaces a {@code run-part} or {@code read-part} result that Codex cut with
 * the command that prints the same part again, keeps a saved output while a part that Codex cut has not been read
 * again uncut, deletes the output after its last part is shown uncut otherwise, recording the deletion only in a CAT
 * session directory, and leaves every result that it does not replace unchanged.
 */
public final class CodexPostToolUseHookTest
{
	private static final String BIN = "/plugin/bin/";
	private static final String INSTRUCTION = "[The output was cut off because you set max_output_tokens. Run the " +
		"following command without max_output_tokens to see it: ";
	private static final JsonMapper JSON = JsonMapper.builder().build();
	/**
	 * A Codex thread ID in canonical form.
	 */
	private static final String SESSION_ID = "01a147d8-bf56-7283-92b4-12dcaeb53738";

	/**
	 * Creates a test instance.
	 */
	public CodexPostToolUseHookTest()
	{
	}

	/**
	 * Verifies that a cut part that more parts follow is replaced by an instruction to print the same part again from
	 * the position at which the agent's {@code read-part} command started it, without the part's lines or the command
	 * that prints the next part.
	 *
	 * @throws IOException if the hook response is not JSON
	 */
	@Test
	public void cutPartRepeatsItsStart() throws IOException
	{
		String result = """
			Warning: truncated output (original token count: 10108)
			line 40
			…120 tokens truncated…
			line 90
			[More output follows: 900 of the output's 1500 bytes remain, in at least 1 more part. To read the next \
			part, run: %sread-part /tmp/out\\ 1.txt 91]
			""".formatted(BIN);
		HookResult hook = invoke(CommandShell.POSIX, BIN + "read-part /tmp/out\\ 1.txt 40", result);

		requireThat(reason(hook), "reason").isEqualTo(INSTRUCTION + BIN + "read-part /tmp/out\\ 1.txt 40]\n");
	}

	/**
	 * Verifies that a cut part that splits a long line keeps the agent's position, including its byte offset.
	 *
	 * @throws IOException if the hook response is not JSON
	 */
	@Test
	public void cutSplitLineKeepsByteOffset() throws IOException
	{
		String result = """
			…3 tokens truncated…
			end of a long line
			[The last line continues at the start of the next part. More output follows: 900 of the output's 1500 bytes \
			remain, in at least 1 more part. To read the next part, run: %sread-part /tmp/out.txt 7:80001]
			""".formatted(BIN);
		HookResult hook = invoke(CommandShell.POSIX, BIN + "read-part /tmp/out.txt 7:40001; echo done", result);

		requireThat(reason(hook), "reason").isEqualTo(INSTRUCTION + BIN + "read-part /tmp/out.txt 7:40001]\n");
	}

	/**
	 * Verifies that a cut last part of a {@code run-part} command is replaced by an instruction to print the saved output
	 * from its first line, quoting the saved file's path for the shell.
	 *
	 * @throws IOException if the hook response is not JSON
	 */
	@Test
	public void cutLastPartReadsSavedFile() throws IOException
	{
		String result = """
			Warning: truncated output (original token count: 9000)
			first
			…40 tokens truncated…
			last
			[End of /tmp/it's here.txt. The file was deleted]
			""";
		HookResult hook = invoke(CommandShell.POSIX, BIN + "run-part <<'EOF'\ncat notes.md\nEOF", result);

		requireThat(reason(hook), "reason").isEqualTo(INSTRUCTION + BIN + "read-part '/tmp/it'\"'\"'s here.txt' 1]\n");
	}

	/**
	 * Verifies that in PowerShell, a cut part of a {@code read-part} command whose quoted path holds spaces is replaced
	 * by an instruction to print the same part again from the position at which the agent's command started it.
	 *
	 * @throws IOException if the hook response is not JSON
	 */
	@Test
	public void powerShellCutPartRepeatsItsStart() throws IOException
	{
		String readPart = "& 'C:\\Program Files\\cat\\bin\\read-part.cmd' '\"C:\\work\\out 1.txt\"'";
		String result = """
			Warning: truncated output (original token count: 10108)
			line 40
			…120 tokens truncated…
			line 90
			[More output follows: 900 of the output's 1500 bytes remain, in at least 1 more part. To read the next \
			part, run: %s 91]
			""".formatted(readPart);
		HookResult hook = invoke(CommandShell.POWERSHELL, readPart + " 40", result);

		requireThat(reason(hook), "reason").isEqualTo(INSTRUCTION + readPart + " 40]\n");
	}

	/**
	 * Verifies that in PowerShell, a cut last part of a {@code run-part} command is replaced by an instruction that runs
	 * the {@code read-part} launcher of the same folder on the saved output from its first line, quoting the saved
	 * file's path for PowerShell and for the {@code cmd.exe} that runs the launcher.
	 *
	 * @throws IOException if the hook response is not JSON
	 */
	@Test
	public void powerShellCutLastPartReadsSavedFile() throws IOException
	{
		String result = """
			Warning: truncated output (original token count: 9000)
			first
			…40 tokens truncated…
			last
			[End of C:\\work\\it's here.txt. The file was deleted]
			""";
		HookResult hook = invoke(CommandShell.POWERSHELL, "$OutputEncoding = [Text.UTF8Encoding]::new()\n" +
			"@'\nGet-Content notes.md\n'@ | & C:\\cat\\bin\\run-part.cmd", result);

		requireThat(reason(hook), "reason").isEqualTo(INSTRUCTION +
			"& C:\\cat\\bin\\read-part.cmd '\"C:\\work\\it''s here.txt\"' 1]\n");
	}

	/**
	 * Verifies that a cut result without the closing line of a part is replaced by an instruction to run the agent's
	 * command again.
	 *
	 * @throws IOException if the hook response is not JSON
	 */
	@Test
	public void cutResultWithoutPartEndingRerunsCommand() throws IOException
	{
		String command = BIN + "read-part /tmp/out.txt 400";
		HookResult hook = invoke(CommandShell.POSIX, command,
			"…2 tokens truncated…\n[/tmp/out.txt ends before position 400]\n");

		requireThat(reason(hook), "reason").isEqualTo(INSTRUCTION + command + "]\n");
	}

	/**
	 * Verifies that a cut result of a {@code run-part} command from an earlier release that could not save the output,
	 * which ends with the line {@code [End of output]}, passes unchanged and deletes nothing: no saved file holds the
	 * lines that Codex removed, and running the command again would be cut the same way.
	 *
	 * @throws IOException if the test folders cannot be used
	 */
	@Test
	public void cutUnsavedOutputPassesUnchanged() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path temporary = cleanup.add(Files.createTempDirectory("post-tool-use-test-"));
			Path saved = savedOutput(temporary, true);
			String result = """
				Warning: truncated output (original token count: 20000)
				first
				…900 tokens truncated…
				last
				[End of output]
				""";

			HookResult hook = invoke(CommandShell.POSIX, BIN + "run-part <<'EOF'\ncat notes.md\nEOF", result,
				Map.of("TMPDIR", temporary.toString()));

			requireThat(hook.output(), "output").isEmpty();
			requireThat(hook.error(), "error").isEmpty();
			requireThat(saved, "saved").isRegularFile();
		}
	}

	/**
	 * Verifies that an uncut result of a {@code run-part} command from an earlier release that could not save the
	 * output, which ends with the line {@code [End of output]}, passes unchanged and deletes nothing.
	 *
	 * @throws IOException if the test folders cannot be used
	 */
	@Test
	public void uncutUnsavedOutputPassesUnchanged() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path temporary = cleanup.add(Files.createTempDirectory("post-tool-use-test-"));
			Path saved = savedOutput(temporary, true);

			HookResult hook = invoke(CommandShell.POSIX, BIN + "run-part <<'EOF'\nls\nEOF", "a\n[End of output]\n",
				Map.of("TMPDIR", temporary.toString()));

			requireThat(hook.output(), "output").isEmpty();
			requireThat(hook.error(), "error").isEmpty();
			requireThat(saved, "saved").isRegularFile();
		}
	}

	/**
	 * Verifies that a result of a {@code run-part} command that could not save the output, which ends with the line
	 * {@code [End of output. Not saved: <reasons>]}, passes unchanged and deletes nothing, whether Codex cut it or not,
	 * as a result that ends with the line {@code [End of output]} does.
	 *
	 * @throws IOException if the test folders cannot be used
	 */
	@Test
	public void unsavedOutputWithReasonPassesUnchanged() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path temporary = cleanup.add(Files.createTempDirectory("post-tool-use-test-"));
			Path saved = savedOutput(temporary, true);
			String end = "[End of output. Not saved: AccessDeniedException: /home/u/.codex/sessions]\n";
			// Results that Codex cut, then ones that it did not
			List<String> results = List.of(
				"Warning: truncated output (original token count: 20000)\nfirst\n…900 tokens truncated…\nlast\n" + end,
				"…9 tokens truncated…\n" + end,
				"a\n" + end,
				end);

			for (String result : results)
			{
				HookResult hook = invoke(CommandShell.POSIX, BIN + "run-part --project '/work/my project' <<'EOF'\n" +
					"cat notes.md\nEOF", result, Map.of("TMPDIR", temporary.toString()));

				requireThat(hook.output(), "output").withContext(result, "result").isEmpty();
				requireThat(hook.error(), "error").withContext(result, "result").isEmpty();
				requireThat(saved, "saved").isRegularFile();
			}
		}
	}

	/**
	 * Verifies that a cut last part of a {@code run-part} command that names its project with {@code --project} is
	 * replaced by an instruction to print the saved output from its first line, in POSIX and PowerShell command forms,
	 * whether or not the project's path holds spaces or a single quote, and whether or not the launcher's path is quoted.
	 *
	 * @throws IOException if the hook response is not JSON
	 */
	@Test
	public void cutRunPartWithProjectReadsSavedFile() throws IOException
	{
		String posixResult = "…40 tokens truncated…\nlast\n[End of /tmp/out.txt. The file was deleted]\n";
		String posixReadPart = INSTRUCTION + BIN + "read-part /tmp/out.txt 1]\n";
		// POSIX commands, each written the way the rule tells the agent to quote the project
		Map<String, String> posixCommands = Map.of(
			BIN + "run-part --project '/work/project' <<'EOF'\ncat notes.md\nEOF", posixReadPart,
			BIN + "run-part --project '/work/my project' <<'EOF'\ncat notes.md\nEOF", posixReadPart,
			BIN + "run-part --project '/work/it'\\''s here' <<'EOF'\ncat notes.md\nEOF", posixReadPart);
		for (Map.Entry<String, String> command : posixCommands.entrySet())
		{
			HookResult hook = invoke(CommandShell.POSIX, command.getKey(), posixResult);
			requireThat(reason(hook), "reason").withContext(command.getKey(), "command").isEqualTo(command.getValue());
		}

		String powerShellResult = "…40 tokens truncated…\nlast\n[End of C:\\work\\out.txt. The file was deleted]\n";
		String powerShellPrefix = "$OutputEncoding = [Text.UTF8Encoding]::new()\n@'\nGet-Content notes.md\n'@ | ";
		// PowerShell commands, with an unquoted launcher, then a quoted one whose path holds spaces
		Map<String, String> powerShellCommands = Map.of(
			powerShellPrefix + "& C:\\cat\\bin\\run-part.cmd --project 'C:\\work\\project'",
			INSTRUCTION + "& C:\\cat\\bin\\read-part.cmd C:\\work\\out.txt 1]\n",
			powerShellPrefix + "& C:\\cat\\bin\\run-part.cmd --project 'C:\\work\\my project'",
			INSTRUCTION + "& C:\\cat\\bin\\read-part.cmd C:\\work\\out.txt 1]\n",
			powerShellPrefix + "& 'C:\\Program Files\\cat\\bin\\run-part.cmd' --project 'C:\\work\\it''s here'",
			INSTRUCTION + "& 'C:\\Program Files\\cat\\bin\\read-part.cmd' C:\\work\\out.txt 1]\n");
		for (Map.Entry<String, String> command : powerShellCommands.entrySet())
		{
			HookResult hook = invoke(CommandShell.POWERSHELL, command.getKey(), powerShellResult);
			requireThat(reason(hook), "reason").withContext(command.getKey(), "command").isEqualTo(command.getValue());
		}
	}

	/**
	 * Verifies that an uncut last part of a {@code run-part} command that names its project with {@code --project}
	 * deletes the saved output.
	 *
	 * @throws IOException if the test folders cannot be used
	 */
	@Test
	public void deletesAfterLastPartOfRunPartWithProject() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory("post-tool-use test-"));
			Path saved = savedOutput(project.resolve(".cat/sessions").resolve(SESSION_ID).resolve("temp"), true);

			HookResult hook = invoke(CommandShell.POSIX, BIN + "run-part --project " +
				CommandShell.POSIX.quote(project.toString()) + " <<'EOF'\nls\nEOF", lastPart("a", saved), Map.of());

			requireThat(hook.output(), "output").isEmpty();
			requireThat(hook.error(), "error").isEmpty();
			requireDeleted(saved);
		}
	}

	/**
	 * Verifies that an uncut last part of a PowerShell {@code run-part} command that names its project with
	 * {@code --project} deletes the saved output, whether the launcher's path is quoted or not and
	 * whether the project's path holds a space or a doubled single quote.
	 *
	 * @throws IOException if the test folders cannot be used
	 */
	@Test
	public void deletesAfterPowerShellRunPartWithProject() throws IOException
	{
		String prefix = "$OutputEncoding = [Text.UTF8Encoding]::new()\n@'\nGet-Content notes.md\n'@ | ";
		// PowerShell commands, written the way the rule tells the agent to quote the project: an unquoted launcher with
		// a project whose path holds a space, then a quoted launcher whose path holds a space with a project whose
		// path holds a doubled single quote
		List<String> commands = List.of(prefix + "& C:\\cat\\bin\\run-part.cmd --project 'C:\\work\\my project'",
			prefix + "& 'C:\\Program Files\\cat\\bin\\run-part.cmd' --project 'C:\\work\\it''s here'");
		for (String command : commands)
		{
			try (TemporaryDirectories cleanup = new TemporaryDirectories())
			{
				Path project = cleanup.add(Files.createTempDirectory("post-tool-use test-"));
				Path saved = savedOutput(project.resolve(".cat/sessions").resolve(SESSION_ID).resolve("temp"), true);

				HookResult hook = invoke(CommandShell.POWERSHELL, command, lastPart("a", saved), Map.of());

				requireThat(hook.output(), "output").withContext(command, "command").isEmpty();
				requireThat(hook.error(), "error").withContext(command, "command").isEmpty();
				requireDeleted(saved);
			}
		}
	}

	/**
	 * Verifies that a result that Codex did not cut passes unchanged.
	 */
	@Test
	public void uncutResultPassesUnchanged()
	{
		HookResult hook = invoke(CommandShell.POSIX, BIN + "read-part /tmp/out.txt",
			"line 1\n[End of /tmp/out.txt. The file was deleted]\n");

		requireThat(hook.output(), "output").isEmpty();
		requireThat(hook.error(), "error").isEmpty();
	}

	/**
	 * Verifies that a cut result of a command that runs neither script passes unchanged.
	 */
	@Test
	public void otherCommandPassesUnchanged()
	{
		HookResult hook = invoke(CommandShell.POSIX, "cat notes.md",
			"Warning: truncated output (original token count: 20000)\n[x]\n");

		requireThat(hook.output(), "output").isEmpty();
		requireThat(hook.error(), "error").isEmpty();
	}

	/**
	 * Verifies that an event that is not JSON leaves the result unchanged and reports the failure on standard error.
	 */
	@Test
	public void malformedEventPassesUnchanged()
	{
		HookResult hook = invoke(CommandShell.POSIX, new ByteArrayInputStream("{".getBytes(UTF_8)));

		requireThat(hook.output(), "output").isEmpty();
		requireThat(hook.error(), "error").startsWith("CAT PostToolUse: ");
	}

	/**
	 * Verifies that a {@code run-part} result whose only part Codex did not cut deletes the saved output
	 * in the session's temporary directory and leaves the result unchanged.
	 *
	 * @throws IOException if the test folders cannot be used
	 */
	@Test
	public void deletesAfterLastPartOfRunPart() throws IOException
	{
		// Requirement: R-W13
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory("post-tool-use-test-"));
			Path saved = savedOutput(project.resolve(".cat/sessions").resolve(SESSION_ID).resolve("temp"), true);

			HookResult hook = invoke(CommandShell.POSIX, BIN + "run-part <<'EOF'\nls\nEOF", lastPart("a", saved),
				Map.of());

			requireThat(hook.output(), "output").isEmpty();
			requireThat(hook.error(), "error").isEmpty();
			requireDeleted(saved);
			requireThat(readDeleted(saved, Map.of()), "readError").contains("was deleted after its last part was read");
		}
	}

	/**
	 * Verifies that a {@code read-part} result that prints the last part uncut removes the whole folder of a saved
	 * output in the temporary folder that {@code run-part} falls back to outside a session, where nothing else would
	 * remove it, and leaves the result unchanged, and that {@code read-part} then does not claim a deletion.
	 *
	 * @throws IOException if the test folders cannot be used
	 */
	@Test
	public void deletesAfterLastPartOfReadPart() throws IOException
	{
		// Requirement: R-W13
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path temporary = cleanup.add(Files.createTempDirectory("post-tool-use-test-"));
			Path saved = savedOutput(temporary, true);

			HookResult hook = invoke(CommandShell.POSIX, readPart(saved, "40"), lastPart("z", saved),
				Map.of("TMPDIR", temporary.toString()));

			requireThat(hook.output(), "output").isEmpty();
			requireThat(hook.error(), "error").isEmpty();
			requireRemoved(saved);
			requireThat(readDeleted(saved, Map.of("TMPDIR", temporary.toString())), "readError").
				contains("no saved output").doesNotContain("was deleted");
		}
	}

	/**
	 * Verifies that the result of a command that wrote no output, whose only line is the line that ends the last part,
	 * deletes the saved output.
	 *
	 * @throws IOException if the test folders cannot be used
	 */
	@Test
	public void deletesAfterEmptyOutput() throws IOException
	{
		// Requirement: R-W13
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path temporary = cleanup.add(Files.createTempDirectory("post-tool-use-test-"));
			Path saved = savedOutput(temporary, true);

			HookResult hook = invoke(CommandShell.POSIX, BIN + "run-part <<'EOF'\ntrue\nEOF",
				"[End of " + saved + ". The file was deleted]\n", Map.of("TMPDIR", temporary.toString()));

			requireThat(hook.output(), "output").isEmpty();
			requireThat(hook.error(), "error").isEmpty();
			requireRemoved(saved);
		}
	}

	/**
	 * Verifies that a last part that Codex cut keeps the saved output, which its repaired result prints again.
	 *
	 * @throws IOException if the test folders cannot be used
	 */
	@Test
	public void keepsAfterCutLastPart() throws IOException
	{
		// Requirement: R-W13
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path temporary = cleanup.add(Files.createTempDirectory("post-tool-use-test-"));
			Path saved = savedOutput(temporary, true);

			HookResult hook = invoke(CommandShell.POSIX, readPart(saved, "40"),
				"…9 tokens truncated…\n" + lastPart("z", saved), Map.of("TMPDIR", temporary.toString()));

			requireThat(reason(hook), "reason").isEqualTo(INSTRUCTION + readPart(saved, "40") + "]\n");
			requireThat(saved, "saved").isRegularFile();
		}
	}

	/**
	 * Verifies that an uncut last part of a file that is not directly inside a {@code run-part-*} folder keeps the
	 * file.
	 *
	 * @throws IOException if the test folders cannot be used
	 */
	@Test
	public void keepsFileOutsideRunPartFolder() throws IOException
	{
		// Requirement: R-W13
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path temporary = cleanup.add(Files.createTempDirectory("post-tool-use-test-"));
			Path folder = Files.createDirectories(temporary.resolve("notes"));
			Path saved = Files.writeString(folder.resolve("output.txt"), "z\n");
			Files.writeString(folder.resolve("output.txt.exit-status"), "0\n");

			HookResult hook = invoke(CommandShell.POSIX, readPart(saved, "1"), lastPart("z", saved),
				Map.of("TMPDIR", temporary.toString()));

			requireThat(hook.output(), "output").isEmpty();
			requireThat(saved, "saved").isRegularFile();
		}
	}

	/**
	 * Verifies that an uncut last part of an {@code output.txt} without {@code output.txt.exit-status} beside it keeps
	 * the file, which {@code run-part} did not save.
	 *
	 * @throws IOException if the test folders cannot be used
	 */
	@Test
	public void keepsOutputWithoutExitStatus() throws IOException
	{
		// Requirement: R-W13
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path temporary = cleanup.add(Files.createTempDirectory("post-tool-use-test-"));
			Path saved = savedOutput(temporary, false);

			HookResult hook = invoke(CommandShell.POSIX, readPart(saved, "1"), lastPart("z", saved),
				Map.of("TMPDIR", temporary.toString()));

			requireThat(hook.output(), "output").isEmpty();
			requireThat(saved, "saved").isRegularFile();
		}
	}

	/**
	 * Verifies that an uncut part that more parts follow keeps the saved output.
	 *
	 * @throws IOException if the test folders cannot be used
	 */
	@Test
	public void keepsAfterPartThatMoreFollow() throws IOException
	{
		// Requirement: R-W13
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path temporary = cleanup.add(Files.createTempDirectory("post-tool-use-test-"));
			Path saved = savedOutput(temporary, true);

			HookResult hook = invoke(CommandShell.POSIX, BIN + "run-part <<'EOF'\nls\nEOF",
				"a\n[More output follows: 900 of the output's 1500 bytes remain, in at least 1 more part. To read the " +
					"next part, run: " + readPart(saved, "2") + "]\n",
				Map.of("TMPDIR", temporary.toString()));

			requireThat(hook.output(), "output").isEmpty();
			requireThat(saved, "saved").isRegularFile();
		}
	}

	/**
	 * Verifies that an uncut last part keeps a saved output whose earlier part Codex cut, whether the cut part is one of
	 * {@code read-part} or the first part of {@code run-part}, in a session directory and in the fallback folder.
	 *
	 * @throws IOException if the test folders cannot be used
	 */
	@Test
	public void keepsOutputWithCutPart() throws IOException
	{
		// Requirement: R-W13
		for (boolean inSession : List.of(true, false))
		{
			for (boolean cutRunPart : List.of(true, false))
			{
				try (TemporaryDirectories cleanup = new TemporaryDirectories())
				{
					Fixture fixture = fixture(cleanup, inSession);
					String command = readPart(fixture.saved(), "2");
					if (cutRunPart)
						command = BIN + "run-part <<'EOF'\ncat notes.md\nEOF";

					reason(fixture.invoke(command, cut(morePart(fixture.saved(), "5"))));
					fixture.readUncut("40", lastPart("z", fixture.saved()));

					requireThat(fixture.saved(), "saved").withContext(inSession, "inSession").
						withContext(command, "command").isRegularFile();
				}
			}
		}
	}

	/**
	 * Verifies that reading a cut part again uncut lets the next uncut last part delete the saved output, and that the
	 * part read again, which more parts follow, deletes nothing itself, even after the last part was read.
	 *
	 * @throws IOException if the test folders cannot be used
	 */
	@Test
	public void deletesAfterCutPartIsReadAgain() throws IOException
	{
		// Requirement: R-W13
		for (boolean inSession : List.of(true, false))
		{
			try (TemporaryDirectories cleanup = new TemporaryDirectories())
			{
				Fixture fixture = fixture(cleanup, inSession);

				reason(fixture.invoke(readPart(fixture.saved(), "2"), cut(morePart(fixture.saved(), "5"))));
				fixture.readUncut("40", lastPart("z", fixture.saved()));
				fixture.readUncut("2", morePart(fixture.saved(), "5"));
				requireThat(fixture.saved(), "saved").withContext(inSession, "inSession").isRegularFile();

				fixture.readUncut("40", lastPart("z", fixture.saved()));

				fixture.requireGone();
			}
		}
	}

	/**
	 * Verifies that a saved output with several cut parts, one of which starts inside a split line, stays until every one
	 * of them is read again uncut.
	 *
	 * @throws IOException if the test folders cannot be used
	 */
	@Test
	public void keepsUntilEveryCutPartIsReadAgain() throws IOException
	{
		// Requirement: R-W13
		for (boolean inSession : List.of(true, false))
		{
			try (TemporaryDirectories cleanup = new TemporaryDirectories())
			{
				Fixture fixture = fixture(cleanup, inSession);
				List<String> positions = List.of("1", "3", "7:40001");
				for (String position : positions)
					reason(fixture.invoke(readPart(fixture.saved(), position), cut(morePart(fixture.saved(), "99"))));

				for (String position : positions)
				{
					fixture.readUncut("99", lastPart("z", fixture.saved()));
					requireThat(fixture.saved(), "saved").withContext(position, "unreadPosition").isRegularFile();
					fixture.readUncut(position, morePart(fixture.saved(), "99"));
				}
				fixture.readUncut("99", lastPart("z", fixture.saved()));

				fixture.requireGone();
			}
		}
	}

	/**
	 * Verifies that a cut last part read again uncut deletes the saved output.
	 *
	 * @throws IOException if the test folders cannot be used
	 */
	@Test
	public void deletesAfterCutLastPartIsReadAgain() throws IOException
	{
		// Requirement: R-W13
		for (boolean inSession : List.of(true, false))
		{
			try (TemporaryDirectories cleanup = new TemporaryDirectories())
			{
				Fixture fixture = fixture(cleanup, inSession);

				reason(fixture.invoke(readPart(fixture.saved(), "40"), cut(lastPart("z", fixture.saved()))));
				fixture.readUncut("40", lastPart("z", fixture.saved()));

				fixture.requireGone();
			}
		}
	}

	/**
	 * Verifies that a line's number and its first byte, such as {@code 7} and {@code 7:1}, name the same position, and
	 * that a later byte of the line names another one.
	 *
	 * @throws IOException if the test folders cannot be used
	 */
	@Test
	public void lineAndItsFirstByteAreOnePosition() throws IOException
	{
		// Requirement: R-W13
		// Positions that name one place: the position of the cut part, then the one that reads it again
		List<List<String>> samePositions = List.of(List.of("7", "7:1"), List.of("7:1", "7"));
		for (List<String> positions : samePositions)
		{
			try (TemporaryDirectories cleanup = new TemporaryDirectories())
			{
				Fixture fixture = fixture(cleanup, false);

				reason(fixture.invoke(readPart(fixture.saved(), positions.getFirst()),
					cut(morePart(fixture.saved(), "99"))));
				fixture.readUncut(positions.getLast(), morePart(fixture.saved(), "99"));
				fixture.readUncut("99", lastPart("z", fixture.saved()));

				fixture.requireGone();
			}
		}
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = fixture(cleanup, false);

			reason(fixture.invoke(readPart(fixture.saved(), "7:2"), cut(morePart(fixture.saved(), "99"))));
			fixture.readUncut("7", morePart(fixture.saved(), "99"));
			fixture.readUncut("99", lastPart("z", fixture.saved()));

			requireThat(fixture.saved(), "saved").isRegularFile();
		}
	}

	/**
	 * Verifies that PowerShell commands whose quoted path holds spaces record a cut part and clear its record.
	 *
	 * @throws IOException if the test folders cannot be used
	 */
	@Test
	public void powerShellRecordsAndClearsCutParts() throws IOException
	{
		// Requirement: R-W13
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path temporary = cleanup.add(Files.createTempDirectory("post tool use test-"));
			Path saved = savedOutput(temporary, true);
			Map<String, String> environment = Map.of("TMPDIR", temporary.toString());
			CommandShell shell = CommandShell.POWERSHELL;
			String launcher = BIN + "read-part.cmd";
			String runPart = "$OutputEncoding = [Text.UTF8Encoding]::new()\n@'\nGet-Content notes.md\n'@ | & " + BIN +
				"run-part.cmd";
			String morePart = "a\n[More output follows: 900 of the output's 1500 bytes remain, in at least 1 more part. " +
				"To read the next part, run: " + shell.command(launcher, saved.toString(), "9") + "]\n";
			String first = shell.command(launcher, saved.toString());
			String third = shell.command(launcher, saved.toString(), "3");
			String last = shell.command(launcher, saved.toString(), "9");

			reason(invoke(shell, runPart, cut(morePart), environment));
			reason(invoke(shell, third, cut(morePart), environment));
			requireUnchanged(invoke(shell, last, lastPart("z", saved), environment));
			requireUnchanged(invoke(shell, first, morePart, environment));
			requireUnchanged(invoke(shell, last, lastPart("z", saved), environment));
			requireThat(saved, "saved").isRegularFile();
			requireUnchanged(invoke(shell, third, morePart, environment));
			requireUnchanged(invoke(shell, last, lastPart("z", saved), environment));

			requireRemoved(saved);
		}
	}

	/**
	 * Verifies that a descriptor number that starts a redirection, as in {@code 2>&1}, is not a position.
	 *
	 * @throws IOException if the test folders cannot be used
	 */
	@Test
	public void redirectedDescriptorIsNotAPosition() throws IOException
	{
		// Requirement: R-W13
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = fixture(cleanup, false);
			String command = BIN + "read-part " + CommandShell.POSIX.quote(fixture.saved().toString()) + " 2>&1";

			requireThat(reason(fixture.invoke(command, cut(morePart(fixture.saved(), "99")))), "reason").
				isEqualTo(INSTRUCTION + readPart(fixture.saved(), "1") + "]\n");
			requireUnchanged(fixture.invoke(command, morePart(fixture.saved(), "99")));
			fixture.readUncut("99", lastPart("z", fixture.saved()));

			fixture.requireGone();
		}
	}

	/**
	 * Verifies that an uncut result keeps the record of a cut part when it does not show that part read again: a
	 * {@code run-part} result, a {@code read-part} command whose position is a variable, and a command whose first
	 * {@code read-part} call names another file than the one whose part ends the result.
	 *
	 * @throws IOException if the test folders cannot be used
	 */
	@Test
	public void otherResultsKeepCutPartRecord() throws IOException
	{
		// Requirement: R-W13
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = fixture(cleanup, false);
			Path other = savedOutput(fixture.saved().getParent().getParent(), true);
			String quoted = CommandShell.POSIX.quote(fixture.saved().toString());
			reason(fixture.invoke(readPart(fixture.saved(), "1"), cut(morePart(fixture.saved(), "99"))));
			List<String> commands = List.of(BIN + "run-part <<'EOF'\ncat notes.md\nEOF",
				BIN + "read-part " + quoted + " \"$position\"",
				readPart(other, "1") + "; " + readPart(fixture.saved(), "5"));

			for (String command : commands)
			{
				requireUnchanged(fixture.invoke(command, morePart(fixture.saved(), "99")));
				fixture.readUncut("99", lastPart("z", fixture.saved()));

				requireThat(fixture.saved(), "saved").withContext(command, "command").isRegularFile();
			}
		}
	}

	/**
	 * Verifies that a cut result of a file that {@code run-part} did not save writes nothing beside it.
	 *
	 * @throws IOException if the test folders cannot be used
	 */
	@Test
	public void cutResultOfUnsavedFileWritesNothing() throws IOException
	{
		// Requirement: R-W13
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path temporary = cleanup.add(Files.createTempDirectory("post-tool-use-test-"));
			Path withoutStatus = savedOutput(temporary, false);
			Path folder = Files.createDirectories(temporary.resolve("notes"));
			Path outside = Files.writeString(folder.resolve("output.txt"), "z\n");
			Files.writeString(folder.resolve("output.txt.exit-status"), "0\n");

			for (Path file : List.of(withoutStatus, outside))
			{
				List<String> before = names(file.getParent());
				for (String result : List.of(morePart(file, "5"), lastPart("z", file)))
					reason(invoke(CommandShell.POSIX, readPart(file, "2"), cut(result),
						Map.of("TMPDIR", temporary.toString())));

				requireThat(names(file.getParent()), "files").isEqualTo(before);
			}
		}
	}

	/**
	 * Verifies that hooks that run at once, one for each cut part, keep the record of every part.
	 *
	 * @throws IOException if the test folders cannot be used
	 * @throws InterruptedException if the test is interrupted
	 * @throws ExecutionException if a hook fails
	 */
	@Test
	public void parallelCutsKeepEveryRecord() throws IOException, InterruptedException, ExecutionException
	{
		// Requirement: R-W13
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = fixture(cleanup, false);
			int parts = 16;
			CyclicBarrier allStarted = new CyclicBarrier(parts);
			List<Callable<HookResult>> cuts = new ArrayList<>();
			for (String position : IntStream.rangeClosed(1, parts).mapToObj(String::valueOf).toList())
			{
				cuts.add(() ->
				{
					await(allStarted);
					return fixture.invoke(readPart(fixture.saved(), position), cut(morePart(fixture.saved(), "99")));
				});
			}

			try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor())
			{
				for (Future<HookResult> hook : executor.invokeAll(cuts))
					reason(hook.get());
			}

			// The output, its exit status, then one record for each part
			requireThat(names(fixture.saved().getParent()), "files").size().isEqualTo(parts + 2);
		}
	}

	/**
	 * Verifies that two hooks that delete the same output at once both finish without a report.
	 *
	 * @throws IOException if the test folders cannot be used
	 * @throws InterruptedException if the test is interrupted
	 * @throws ExecutionException if a hook fails
	 */
	@Test
	public void parallelDeletionsReportNothing() throws IOException, InterruptedException, ExecutionException
	{
		// Requirement: R-W13
		for (boolean inSession : List.of(true, false))
		{
			try (TemporaryDirectories cleanup = new TemporaryDirectories())
			{
				Fixture fixture = fixture(cleanup, inSession);
				CyclicBarrier bothDeleting = new CyclicBarrier(2);
				Callable<HookResult> deletion = () ->
				{
					AtomicBoolean first = new AtomicBoolean(true);
					return fixture.invokeLastPart(folder ->
					{
						if (first.getAndSet(false))
							await(bothDeleting);
						TemporaryDirectories.deleteContents(folder);
					});
				};

				try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor())
				{
					for (Future<HookResult> hook : executor.invokeAll(List.of(deletion, deletion)))
						requireUnchanged(hook.get());
				}

				fixture.requireGone();
			}
		}
	}

	/**
	 * Verifies that a hook whose saved output another hook deletes first finishes without a report, whether its own
	 * deletion then finds nothing or loses an entry that it was about to delete.
	 *
	 * @throws IOException if the test folders cannot be used
	 */
	@Test
	public void alreadyDeletedOutputIsNotAFailure() throws IOException
	{
		// Requirement: R-W13
		for (boolean inSession : List.of(true, false))
		{
			for (boolean losesEntry : List.of(true, false))
			{
				try (TemporaryDirectories cleanup = new TemporaryDirectories())
				{
					Fixture fixture = fixture(cleanup, inSession);
					AtomicBoolean first = new AtomicBoolean(true);

					HookResult hook = fixture.invokeLastPart(folder ->
					{
						if (first.getAndSet(false))
						{
							requireUnchanged(fixture.invokeLastPart(TemporaryDirectories::deleteContents));
							if (losesEntry)
								Files.delete(fixture.saved());
						}
						TemporaryDirectories.deleteContents(folder);
					});

					requireUnchanged(hook);
					fixture.requireGone();
				}
			}
		}
	}

	/**
	 * Verifies that a cut part's record that appears while a hook deletes an output outside a session directory does not
	 * leave the output's folder behind.
	 *
	 * @throws IOException if the test folders cannot be used
	 */
	@Test
	public void recordAddedDuringDeletionIsRemoved() throws IOException
	{
		// Requirement: R-W13
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = fixture(cleanup, false);
			AtomicBoolean first = new AtomicBoolean(true);

			HookResult hook = fixture.invokeLastPart(folder ->
			{
				TemporaryDirectories.deleteContents(folder);
				if (first.getAndSet(false))
					Files.createFile(folder.resolve("output.txt.cut-2-1"));
			});

			requireUnchanged(hook);
			requireRemoved(fixture.saved());
		}
	}

	/**
	 * Verifies that a file system failure that does not come from another hook is reported.
	 *
	 * @throws IOException if the test folders cannot be used
	 */
	@Test
	public void reportsDeniedDeletion() throws IOException
	{
		// Requirement: R-W13
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = fixture(cleanup, false);

			HookResult hook = fixture.invokeLastPart(folder ->
			{
				throw new AccessDeniedException(folder.toString());
			});

			requireThat(hook.output(), "output").isEmpty();
			requireThat(hook.error(), "error").startsWith("CAT PostToolUse: ").contains(
				fixture.saved().getParent().toString());
			requireThat(fixture.saved(), "saved").isRegularFile();
		}
	}

	/**
	 * Verifies that a cut part that cannot be recorded is still replaced by the instruction to print it again, and that
	 * the failure is reported.
	 *
	 * @throws IOException if the test folders cannot be used
	 */
	@Test
	public void reportsFailedRecordAndRepairsResult() throws IOException
	{
		// Requirement: R-W13
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = fixture(cleanup, false);
			// A position whose record's name is longer than a file system allows
			String position = "1".repeat(300);

			HookResult hook = fixture.invoke(readPart(fixture.saved(), position), cut(morePart(fixture.saved(), "99")));

			requireThat(hook.error(), "error").startsWith("CAT PostToolUse: Cannot record the cut part");
			requireThat(JSON.readTree(hook.output()).path("reason").stringValue(), "reason").
				isEqualTo(INSTRUCTION + readPart(fixture.saved(), position) + "]\n");
		}
	}

	/**
	 * Verifies that a record that cannot be cleared is reported and keeps the saved output.
	 *
	 * @throws IOException if the test folders cannot be used
	 */
	@Test
	public void reportsFailedClearingAndKeepsOutput() throws IOException
	{
		// Requirement: R-W13
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = fixture(cleanup, false);
			Path folder = fixture.saved().getParent();
			List<String> before = names(folder);
			reason(fixture.invoke(readPart(fixture.saved(), "40"), cut(lastPart("z", fixture.saved()))));
			List<String> records = new ArrayList<>(names(folder));
			records.removeAll(before);
			requireThat(records, "records").size().isEqualTo(1);
			// A directory that holds a file cannot be deleted as a record is
			Path record = folder.resolve(records.getFirst());
			Files.delete(record);
			Files.createFile(Files.createDirectory(record).resolve("entry"));

			HookResult hook = fixture.invoke(readPart(fixture.saved(), "40"), lastPart("z", fixture.saved()));

			requireThat(hook.output(), "output").isEmpty();
			requireThat(hook.error(), "error").startsWith("CAT PostToolUse: Cannot clear the record of a cut part");
			requireThat(fixture.saved(), "saved").isRegularFile();
		}
	}

	/**
	 * Verifies that a cut part whose start the command does not tell keeps the saved output, even after the part that the
	 * repaired result names is read again: a command that runs {@code read-part} more than once, one whose position is a
	 * variable, and one whose call ends inside a quote.
	 *
	 * @throws IOException if the test folders cannot be used
	 */
	@Test
	public void unknownStartKeepsOutput() throws IOException
	{
		// Requirement: R-W13
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path temporary = cleanup.add(Files.createTempDirectory("post-tool-use-test-"));
			Map<String, String> environment = Map.of("TMPDIR", temporary.toString());
			Path saved = savedOutput(temporary, true);
			String quoted = CommandShell.POSIX.quote(saved.toString());
			// Each command, then the position that its repaired result names
			Map<String, String> commands = Map.of(
				readPart(saved, "3") + "; " + readPart(saved, "5"), "3",
				readPart(saved, "3") + "\n" + readPart(saved, "5"), "3",
				BIN + "run-part <<'EOF'\nls\nEOF\n" + readPart(saved, "3") + "; " + readPart(saved, "5"), "1",
				BIN + "read-part " + quoted + " \"$pos\"", "1",
				BIN + "run-part <<'EOF'\nls\nEOF\n" + BIN + "read-part " + quoted + " \"$pos\"", "1",
				"bash -c \"" + BIN + "read-part " + saved.getFileName() + "\"", "1");

			for (Map.Entry<String, String> command : commands.entrySet())
			{
				Path output = savedOutput(temporary, true);
				String run = command.getKey().replace(saved.toString(), output.toString());

				reason(invoke(CommandShell.POSIX, run, cut(morePart(output, "99")), environment));
				requireUnchanged(invoke(CommandShell.POSIX, readPart(output, "99"), lastPart("z", output), environment));
				requireUnchanged(invoke(CommandShell.POSIX, readPart(output, command.getValue()), morePart(output, "99"),
					environment));
				requireUnchanged(invoke(CommandShell.POSIX, readPart(output, "99"), lastPart("z", output), environment));

				requireThat(output, "output").withContext(run, "command").isRegularFile();
			}
		}
	}

	/**
	 * Verifies that an uncut result of a command that runs {@code read-part} more than once clears no record.
	 *
	 * @throws IOException if the test folders cannot be used
	 */
	@Test
	public void severalReadPartsClearNothing() throws IOException
	{
		// Requirement: R-W13
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = fixture(cleanup, false);
			reason(fixture.invoke(readPart(fixture.saved(), "3"), cut(morePart(fixture.saved(), "99"))));

			requireUnchanged(fixture.invoke(readPart(fixture.saved(), "3") + "; " + readPart(fixture.saved(), "5"),
				morePart(fixture.saved(), "99")));
			fixture.readUncut("99", lastPart("z", fixture.saved()));

			requireThat(fixture.saved(), "saved").isRegularFile();
		}
	}

	/**
	 * Verifies that {@code read-part} in the here-document of a {@code run-part} command, or in PowerShell in the
	 * here-string that is piped to it, is not a call: the cut first part is at position {@code 1}, and reading it again
	 * uncut lets the last part delete the output.
	 *
	 * @throws IOException if the test folders cannot be used
	 */
	@Test
	public void hereDocumentTextIsNotACall() throws IOException
	{
		// Requirement: R-W13
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = fixture(cleanup, false);
			String script = BIN + "read-part notes.txt \"$position\"\n" + BIN + "read-part other.txt 3\n";
			String command = BIN + "run-part --project '/work/R&D' <<'EOF'\n" + script + "EOF";

			requireThat(reason(fixture.invoke(command, cut(morePart(fixture.saved(), "99")))), "reason").
				isEqualTo(INSTRUCTION + readPart(fixture.saved(), "1") + "]\n");
			fixture.readUncut("1", morePart(fixture.saved(), "99"));
			fixture.readUncut("99", lastPart("z", fixture.saved()));

			fixture.requireGone();
		}
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = fixture(cleanup, false);
			CommandShell shell = CommandShell.POWERSHELL;
			String launcher = BIN + "read-part.cmd";
			String saved = fixture.saved().toString();
			String script = "& " + launcher + " notes.txt 3\n& " + launcher + " other.txt\n";
			String command = "@'\n" + script + "'@ | & " + BIN + "run-part.cmd";
			String morePart = "a\n[More output follows: 900 of the output's 1500 bytes remain, in at least 1 more part. " +
				"To read the next part, run: " + shell.command(launcher, saved, "99") + "]\n";

			requireThat(reason(invoke(shell, command, cut(morePart), fixture.environment())), "reason").
				isEqualTo(INSTRUCTION + shell.command(launcher, saved, "1") + "]\n");
			requireUnchanged(invoke(shell, shell.command(launcher, saved), morePart, fixture.environment()));
			requireUnchanged(invoke(shell, shell.command(launcher, saved, "99"), lastPart("z", fixture.saved()),
				fixture.environment()));

			fixture.requireGone();
		}
	}

	/**
	 * Verifies that a call ends at an unquoted line break, so that a call that names no position is at position
	 * {@code 1} when another line follows it.
	 *
	 * @throws IOException if the test folders cannot be used
	 */
	@Test
	public void lineBreakEndsCall() throws IOException
	{
		// Requirement: R-W13
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = fixture(cleanup, false);
			String command = BIN + "read-part " + CommandShell.POSIX.quote(fixture.saved().toString()) + "\ntrue";

			reason(fixture.invoke(command, cut(morePart(fixture.saved(), "99"))));
			requireUnchanged(fixture.invoke(command, morePart(fixture.saved(), "99")));
			fixture.readUncut("99", lastPart("z", fixture.saved()));

			fixture.requireGone();
		}
	}

	/**
	 * Verifies that a position on a continued line, after a backslash in a POSIX shell and a backtick in PowerShell, is
	 * the position of the call.
	 *
	 * @throws IOException if the test folders cannot be used
	 */
	@Test
	public void continuedLineNamesPosition() throws IOException
	{
		// Requirement: R-W13
		for (CommandShell shell : CommandShell.values())
		{
			try (TemporaryDirectories cleanup = new TemporaryDirectories())
			{
				Fixture fixture = fixture(cleanup, false);
				String launcher = BIN + shell.launcher("read-part");
				String saved = fixture.saved().toString();
				String continuation = " \\\n3";
				if (shell == CommandShell.POWERSHELL)
					continuation = " `\n3";
				String command = shell.command(launcher, saved) + continuation;
				String morePart = "a\n[More output follows: 900 of the output's 1500 bytes remain, in at least 1 more " +
					"part. To read the next part, run: " + shell.command(launcher, saved, "99") + "]\n";
				String lastPart = lastPart("z", fixture.saved());

				reason(invoke(shell, command, cut(morePart), fixture.environment()));
				requireUnchanged(invoke(shell, shell.command(launcher, saved), morePart, fixture.environment()));
				requireUnchanged(invoke(shell, shell.command(launcher, saved, "99"), lastPart, fixture.environment()));
				requireThat(fixture.saved(), "saved").withContext(shell, "shell").isRegularFile();
				requireUnchanged(invoke(shell, command, morePart, fixture.environment()));
				requireUnchanged(invoke(shell, shell.command(launcher, saved, "99"), lastPart, fixture.environment()));

				fixture.requireGone();
			}
		}
	}

	/**
	 * Verifies that PowerShell's redirection of all streams, {@code *>&1}, is not a position.
	 *
	 * @throws IOException if the test folders cannot be used
	 */
	@Test
	public void allStreamsRedirectionIsNotAPosition() throws IOException
	{
		// Requirement: R-W13
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = fixture(cleanup, false);
			CommandShell shell = CommandShell.POWERSHELL;
			String launcher = BIN + "read-part.cmd";
			String saved = fixture.saved().toString();
			String command = shell.command(launcher, saved) + " *>&1";
			String morePart = "a\n[More output follows: 900 of the output's 1500 bytes remain, in at least 1 more part. " +
				"To read the next part, run: " + shell.command(launcher, saved, "99") + "]\n";

			reason(invoke(shell, command, cut(morePart), fixture.environment()));
			requireUnchanged(invoke(shell, command, morePart, fixture.environment()));
			requireUnchanged(invoke(shell, shell.command(launcher, saved, "99"), lastPart("z", fixture.saved()),
				fixture.environment()));

			fixture.requireGone();
		}
	}

	/**
	 * Verifies that a cut result without a part's closing line, of a file that {@code run-part} saved, writes nothing in
	 * the output's folder.
	 *
	 * @throws IOException if the test folders cannot be used
	 */
	@Test
	public void cutWithoutClosingLineWritesNothing() throws IOException
	{
		// Requirement: R-W13
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = fixture(cleanup, false);
			List<String> before = names(fixture.saved().getParent());

			reason(fixture.invoke(readPart(fixture.saved(), "400"),
				cut("[" + fixture.saved() + " ends before position 400]\n")));

			requireThat(names(fixture.saved().getParent()), "files").isEqualTo(before);
		}
	}

	/**
	 * Verifies that an uncut {@code read-part} result without a part's closing line, at the position of a cut part,
	 * clears nothing, so that a later uncut last part keeps the output.
	 *
	 * @throws IOException if the test folders cannot be used
	 */
	@Test
	public void resultWithoutClosingLineClearsNothing() throws IOException
	{
		// Requirement: R-W13
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = fixture(cleanup, false);
			reason(fixture.invoke(readPart(fixture.saved(), "3"), cut(morePart(fixture.saved(), "99"))));

			fixture.readUncut("3", "a\n");
			fixture.readUncut("99", lastPart("z", fixture.saved()));

			requireThat(fixture.saved(), "saved").isRegularFile();
		}
	}

	/**
	 * Verifies that a deletion that fails is reported on standard error and leaves the result unchanged.
	 *
	 * @throws IOException if the test folders cannot be used
	 */
	@Test
	public void reportsFailedDeletion() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path temporary = cleanup.add(Files.createTempDirectory("post-tool-use-test-"));
			Path saved = savedOutput(temporary, true);
			byte[] event = event(readPart(saved, "1"), lastPart("z", saved));

			HookResult hook = invoke(CommandShell.POSIX, new ByteArrayInputStream(event),
				Map.of("TMPDIR", temporary.toString()), directory ->
				{
					throw new IOException("Cannot delete " + directory);
				});

			requireThat(hook.output(), "output").isEmpty();
			requireThat(hook.error(), "error").startsWith("CAT PostToolUse: ").contains("Cannot delete");
			requireThat(saved, "saved").isRegularFile();
			requireThat(Files.exists(Path.of(saved + ".deleted")), "deletionRecorded").isFalse();
		}
	}

	/**
	 * Requires that the hook deleted a saved output, leaving in its folder only the file that records the deletion.
	 *
	 * @param saved the saved output
	 * @throws IOException if the folder cannot be listed
	 */
	private static void requireDeleted(Path saved) throws IOException
	{
		assert saved != null;
		try (Stream<Path> files = Files.list(saved.getParent()))
		{
			requireThat(files.map(file -> file.getFileName().toString()).toList(), "files").
				isEqualTo(List.of("output.txt.deleted"));
		}
	}

	/**
	 * Requires that the hook removed a saved output's folder.
	 *
	 * @param saved the saved output
	 */
	private static void requireRemoved(Path saved)
	{
		assert saved != null;
		requireThat(Files.exists(saved.getParent()), "folderExists").isFalse();
	}

	/**
	 * Returns what {@code read-part} reports about a saved output that the hook deleted, requiring that it fails.
	 *
	 * @param saved the deleted output
	 * @param environment the environment of {@code read-part}
	 * @return its standard error
	 */
	private static String readDeleted(Path saved, Map<String, String> environment)
	{
		assert saved != null;
		assert environment != null;
		ByteArrayOutputStream error = new ByteArrayOutputStream();
		int status = CodexReadPart.run(new String[]{saved.toString()}, CommandShell.POSIX, Path.of(BIN, "read-part"),
			environment, new ByteArrayOutputStream(), new PrintStream(error, true, UTF_8));
		requireThat(status, "status").isEqualTo(1);
		return error.toString(UTF_8);
	}

	/**
	 * Creates the folder of a saved output in a session directory or in the fallback folder of {@code run-part}.
	 *
	 * @param cleanup removes the folders that this method creates
	 * @param inSession {@code true} to create the folder in a session directory
	 * @return the saved output and the hook's environment for it
	 * @throws IOException if the folders cannot be created
	 */
	private static Fixture fixture(TemporaryDirectories cleanup, boolean inSession) throws IOException
	{
		assert cleanup != null;
		Path root = cleanup.add(Files.createTempDirectory("post tool use test-"));
		if (inSession)
			return new Fixture(savedOutput(root.resolve(".cat/sessions").resolve(SESSION_ID).resolve("temp"), true),
				Map.of(), true);
		return new Fixture(savedOutput(root, true), Map.of("TMPDIR", root.toString()), false);
	}

	/**
	 * Returns a part that more parts follow, as {@code read-part} prints it.
	 *
	 * @param saved the saved output
	 * @param next the position of the next part
	 * @return the part
	 */
	private static String morePart(Path saved, String next)
	{
		assert saved != null;
		assert next != null;
		return "a\n[More output follows: 900 of the output's 1500 bytes remain, in at least 1 more part. To read the " +
			"next part, run: " + readPart(saved, next) + "]\n";
	}

	/**
	 * Returns a result as Codex shows it after removing lines from its middle.
	 *
	 * @param result the whole result
	 * @return the cut result
	 */
	private static String cut(String result)
	{
		assert result != null;
		return "…9 tokens truncated…\n" + result;
	}

	/**
	 * Returns the names of the entries of a folder, in order.
	 *
	 * @param folder the folder
	 * @return the names
	 * @throws IOException if the folder cannot be listed
	 */
	private static List<String> names(Path folder) throws IOException
	{
		assert folder != null;
		try (Stream<Path> files = Files.list(folder))
		{
			return files.map(file -> file.getFileName().toString()).sorted().toList();
		}
	}

	/**
	 * Requires that the hook passed a result unchanged and reported nothing.
	 *
	 * @param hook the captured streams
	 */
	private static void requireUnchanged(HookResult hook)
	{
		assert hook != null;
		requireThat(hook.output(), "output").isEmpty();
		requireThat(hook.error(), "error").isEmpty();
	}

	/**
	 * Waits until every party of a barrier arrives. The time limit only ends a test whose other party failed.
	 *
	 * @param barrier the barrier
	 * @throws IOException if the wait fails
	 */
	private static void await(CyclicBarrier barrier) throws IOException
	{
		assert barrier != null;
		try
		{
			barrier.await(1, MINUTES);
		}
		catch (InterruptedException e)
		{
			Thread.currentThread().interrupt();
			throw new IOException(e);
		}
		catch (BrokenBarrierException | TimeoutException e)
		{
			throw new IOException(e);
		}
	}

	/**
	 * Creates the folder of a saved output the way {@code run-part} does.
	 *
	 * @param temporary the temporary directory that holds the folder
	 * @param exitStatus {@code true} to save the command's exit status beside the output
	 * @return the saved output
	 * @throws IOException if the folder cannot be created
	 */
	private static Path savedOutput(Path temporary, boolean exitStatus) throws IOException
	{
		assert temporary != null;
		Path folder = Files.createTempDirectory(Files.createDirectories(temporary), "run-part-");
		Path saved = Files.writeString(folder.resolve("output.txt"), "a\nz\n");
		if (exitStatus)
			Files.writeString(folder.resolve("output.txt.exit-status"), "0\n");
		return saved.toAbsolutePath().normalize();
	}

	/**
	 * Returns the {@code read-part} command that prints a part of a saved output.
	 *
	 * @param saved the saved output
	 * @param position the part's position
	 * @return the command
	 */
	private static String readPart(Path saved, String position)
	{
		assert saved != null;
		assert position != null;
		return CommandShell.POSIX.command(BIN + "read-part", saved.toString(), position);
	}

	/**
	 * Returns the last part of a saved output as {@code read-part} prints it.
	 *
	 * @param line the part's only line
	 * @param saved the saved output
	 * @return the part
	 */
	private static String lastPart(String line, Path saved)
	{
		assert line != null;
		assert saved != null;
		return line + "\n[End of " + saved + ". The file was deleted]\n";
	}

	/**
	 * Returns a Bash PostToolUse event.
	 *
	 * @param command the shell command that the agent ran
	 * @param result the command's result as Codex showed it
	 * @return the event
	 */
	private static byte[] event(String command, String result)
	{
		assert command != null;
		assert result != null;
		return JSON.writeValueAsBytes(Map.of("hook_event_name", "PostToolUse", "tool_name", "Bash",
			"tool_input", Map.of("command", command), "tool_response", result));
	}

	/**
	 * Runs the hook on a Bash PostToolUse event in an environment without a temporary folder variable.
	 *
	 * @param shell the shell that ran the command
	 * @param command the shell command that the agent ran
	 * @param result the command's result as Codex showed it
	 * @return the captured streams
	 */
	private static HookResult invoke(CommandShell shell, String command, String result)
	{
		return invoke(shell, command, result, Map.of());
	}

	/**
	 * Runs the hook on a Bash PostToolUse event.
	 *
	 * @param shell the shell that ran the command
	 * @param command the shell command that the agent ran
	 * @param result the command's result as Codex showed it
	 * @param environment the hook's environment
	 * @return the captured streams
	 */
	private static HookResult invoke(CommandShell shell, String command, String result,
		Map<String, String> environment)
	{
		return invoke(shell, new ByteArrayInputStream(event(command, result)), environment,
			TemporaryDirectories::deleteContents);
	}

	/**
	 * Runs the hook on an event in an environment without a temporary folder variable.
	 *
	 * @param shell the shell that ran the event's command
	 * @param input the event
	 * @return the captured streams
	 */
	private static HookResult invoke(CommandShell shell, ByteArrayInputStream input)
	{
		return invoke(shell, input, Map.of(), TemporaryDirectories::deleteContents);
	}

	/**
	 * Runs the hook on an event.
	 *
	 * @param shell the shell that ran the event's command
	 * @param input the event
	 * @param environment the hook's environment
	 * @param emptying deletes the files of a saved output's folder
	 * @return the captured streams
	 */
	private static HookResult invoke(CommandShell shell, ByteArrayInputStream input, Map<String, String> environment,
		FolderEmptying emptying)
	{
		assert input != null;
		ByteArrayOutputStream output = new ByteArrayOutputStream();
		ByteArrayOutputStream error = new ByteArrayOutputStream();
		CodexPostToolUseHook.run(new String[0], shell, environment, emptying, input, output,
			new PrintStream(error, true, UTF_8));
		return new HookResult(output.toString(UTF_8), error.toString(UTF_8));
	}

	/**
	 * Returns the result that a blocking hook response shows the model in place of the command's result.
	 *
	 * @param hook the captured streams
	 * @return the response's reason
	 * @throws IOException if the response is not JSON
	 */
	private static String reason(HookResult hook) throws IOException
	{
		assert hook != null;
		requireThat(hook.error(), "error").isEmpty();
		JsonNode response = JSON.readTree(hook.output());
		requireThat(response.path("decision").stringValue(), "decision").isEqualTo("block");
		return response.path("reason").stringValue();
	}

	/**
	 * A saved output and the environment in which the hook recognizes it.
	 *
	 * @param saved the saved output
	 * @param environment the hook's environment
	 * @param inSession {@code true} if the output is in a session directory
	 */
	private record Fixture(Path saved, Map<String, String> environment, boolean inSession)
	{
		/**
		 * Creates a fixture.
		 *
		 * @param saved the saved output
		 * @param environment the hook's environment
		 * @param inSession {@code true} if the output is in a session directory
		 */
		private Fixture
		{
			assert saved != null;
			assert environment != null;
		}

		/**
		 * Runs the hook on the result of a POSIX command.
		 *
		 * @param command the command
		 * @param result the command's result as Codex showed it
		 * @return the captured streams
		 */
		private HookResult invoke(String command, String result)
		{
			return CodexPostToolUseHookTest.invoke(CommandShell.POSIX, command, result, environment);
		}

		/**
		 * Runs the hook on an uncut result of a {@code read-part} command, requiring that it passes unchanged without a
		 * report.
		 *
		 * @param position the position that the command names
		 * @param result the command's result
		 */
		private void readUncut(String position, String result)
		{
			requireUnchanged(invoke(readPart(saved, position), result));
		}

		/**
		 * Runs the hook on an uncut last part.
		 *
		 * @param emptying deletes the files of the output's folder
		 * @return the captured streams
		 */
		private HookResult invokeLastPart(FolderEmptying emptying)
		{
			byte[] event = event(readPart(saved, "40"), lastPart("z", saved));
			return CodexPostToolUseHookTest.invoke(CommandShell.POSIX, new ByteArrayInputStream(event), environment,
				emptying);
		}

		/**
		 * Requires that the hook deleted the output: leaving only the record of the deletion in a session directory, and
		 * no folder elsewhere.
		 */
		private void requireGone()
		{
			try
			{
				if (inSession)
					requireDeleted(saved);
				else
					requireRemoved(saved);
			}
			catch (IOException e)
			{
				throw new UncheckedIOException(e);
			}
		}
	}

	/**
	 * The streams that one hook invocation wrote.
	 *
	 * @param output the hook's standard output
	 * @param error the hook's standard error
	 */
	private record HookResult(String output, String error)
	{
		/**
		 * Creates a result.
		 *
		 * @param output the hook's standard output
		 * @param error the hook's standard error
		 */
		private HookResult
		{
			assert output != null;
			assert error != null;
		}
	}
}
