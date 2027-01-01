package com.holdmyspot.cat.codex.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;
import static java.util.concurrent.TimeUnit.MINUTES;

import com.holdmyspot.cat.codex.CodexPostToolUseHook;
import com.holdmyspot.cat.codex.CodexPostToolUseHook.FolderEmptying;
import com.holdmyspot.cat.codex.CodexReadPart;
import com.holdmyspot.cat.codex.CommandShell;
import com.holdmyspot.cat.codex.secrets.CodexPostToolUseHookSecrets;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.SessionDirectory;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.GitProjects;
import com.holdmyspot.cat.common.fakes.test.Yielding;
import com.holdmyspot.cat.common.test.FolderLink;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.io.UncheckedIOException;
import java.nio.file.AccessDeniedException;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.HashMap;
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
import java.util.stream.Stream;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Verifies that the Codex PostToolUse hook replaces a {@code run-part} or {@code read-part} result that Codex cut with
 * the command that prints the same part again, stops deleting saved outputs for the rest of a session once Codex has
 * cut any result of it, deletes an output after its last part is shown uncut until then, recording the deletion only
 * in a CAT session directory, and leaves every result that it does not replace unchanged.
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
	 * The thread ID of a subagent of that thread, or of another session.
	 */
	private static final String OTHER_ID = "01a147d8-bf56-7283-92b4-12dcaeb53739";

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
	 * Verifies that once Codex cuts the result of any command, with either of its markers, no saved output of the session
	 * is deleted, neither one that already exists nor one that is saved later, and that {@code read-part} says that each
	 * is kept.
	 *
	 * @throws IOException if the test folders cannot be used
	 */
	@Test
	public void cutOfAnyResultStopsDeletion() throws IOException
	{
		// Requirement: R-W13
		List<String> cuts = List.of("Warning: truncated output (original token count: 20000)\nx\n",
			"x\n…9 tokens truncated…\ny\n");
		for (boolean inSession : List.of(true, false))
		{
			for (String cutResult : cuts)
			{
				try (TemporaryDirectories cleanup = new TemporaryDirectories())
				{
					Fixture fixture = fixture(cleanup, inSession);

					requireUnchanged(fixture.invoke("cat notes.md", cutResult));
					Path later = savedOutput(fixture.saved().getParent().getParent(), true);

					for (Path output : List.of(fixture.saved(), later))
					{
						requireUnchanged(fixture.invoke(readPart(output, "1"), lastPart("z", output)));
						requireThat(output, "output").withContext(inSession, "inSession").
							withContext(cutResult, "cutResult").isRegularFile();
						requireThat(readOutput(output, fixture.thread(SESSION_ID)), "readOutput").
							endsWith(". The file is kept]\n");
					}
				}
			}
		}
	}

	/**
	 * Verifies that a cut result of one session does not stop deletion in another session of the same project.
	 *
	 * @throws IOException if the test folders cannot be used
	 */
	@Test
	public void cutOfAnotherSessionDoesNotStopDeletion() throws IOException
	{
		// Requirement: R-W13
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = fixture(cleanup, true);
			Path project = project(fixture.saved());
			CodexRollouts.write(Path.of(fixture.environment().get("CODEX_HOME")), OTHER_ID, OTHER_ID, project, project);
			Files.createDirectories(project.resolve(".cat/sessions").resolve(OTHER_ID).resolve("temp"));

			requireUnchanged(invoke(CommandShell.POSIX, new ByteArrayInputStream(event(OTHER_ID, null, "cat notes.md",
				cut("x\n"))), fixture.environment(), CodexPostToolUseHookTest::empty));

			requireThat(readOutput(fixture.saved(), fixture.thread(SESSION_ID)), "readOutput").
				endsWith(". The file was deleted]\n");
			requireUnchanged(fixture.invokeLastPart(CodexPostToolUseHookTest::empty));
			fixture.requireGone();
		}
	}

	/**
	 * Returns the folders of a CAT session directory that a link can stand for when Codex cuts a result.
	 *
	 * @return each folder, relative to the session directory
	 */
	@DataProvider
	public Object[][] linkedSessionFolders()
	{
		return new Object[][]{{""}, {"temp"}};
	}

	/**
	 * Verifies that a cut result of a session whose directory or temporary folder is a link is recorded in a real folder
	 * in the project, writes nothing where the link led, and reports the link on standard error and to the user, without
	 * replacing the result of a command that it does not repair.
	 *
	 * @param folder the folder that is a link, relative to the session directory
	 * @throws IOException if the test folders cannot be used
	 */
	@Test(dataProvider = "linkedSessionFolders")
	public void cutIsNotRecordedThroughLink(String folder) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("post-tool-use-test-")).toRealPath();
			Path project = root.resolve("project");
			Path session = project.resolve(".cat/sessions").resolve(SESSION_ID);
			Path linked = session.resolve(folder);
			Files.createDirectories(linked.getParent());
			Path outside = Files.createDirectory(root.resolve("outside"));
			Files.createSymbolicLink(linked, outside);
			Map<String, String> environment = new HashMap<>(codexHome(project, root.resolve("home")));
			environment.put("TMPDIR", Files.createDirectory(root.resolve("tmp")).toString());

			HookResult hook = invoke(CommandShell.POSIX, "cat notes.md", cut("x\n"), environment);

			try (Stream<Path> entries = Files.list(outside))
			{
				requireThat(entries.toList(), "outsideEntries").isEmpty();
			}
			Path temp = session.resolve("temp");
			requireThat(Files.isDirectory(linked, LinkOption.NOFOLLOW_LINKS), "linkedIsFolder").
				withContext(hook.error(), "error").isTrue();
			try (Stream<Path> records = Files.list(temp))
			{
				requireThat(records.toList(), "records").isNotEmpty();
			}
			requireThat(hook.error(), "error").contains(linked.toString());
			JsonNode response = JSON.readTree(hook.output());
			requireThat(response.path("systemMessage").asString(), "systemMessage").contains(linked.toString());
			requireThat(response.has("decision"), "hasDecision").isFalse();
		}
	}

	/**
	 * Verifies that one response both replaces a cut result with the command that prints it again and tells the user
	 * about the link that recording the cut removed.
	 *
	 * @throws IOException if the test folders cannot be used
	 */
	@Test
	public void repairsResultAndTellsUserAboutLink() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("post-tool-use-test-")).toRealPath();
			Path project = root.resolve("project");
			Path temp = Files.createDirectories(project.resolve(".cat/sessions").resolve(SESSION_ID)).resolve("temp");
			Files.createSymbolicLink(temp, Files.createDirectory(root.resolve("outside")));
			Map<String, String> environment = new HashMap<>(codexHome(project, root.resolve("home")));
			environment.put("TMPDIR", Files.createDirectory(root.resolve("tmp")).toString());
			Path saved = project.resolve("output.txt");

			HookResult hook = invoke(CommandShell.POSIX, readPart(saved, "2"), cut(morePart(saved, "99")), environment);

			JsonNode response = JSON.readTree(hook.output());
			requireThat(response.path("decision").asString(), "decision").isEqualTo("block");
			requireThat(response.path("reason").asString(), "reason").
				isEqualTo(INSTRUCTION + readPart(saved, "2") + "]\n");
			requireThat(response.path("systemMessage").asString(), "systemMessage").contains(temp.toString());
		}
	}

	/**
	 * Returns the projects that a thread can run in.
	 *
	 * @return one case for a CAT project and one for a project without CAT
	 */
	@DataProvider
	public Object[][] catProjects()
	{
		return new Object[][]{{true}, {false}};
	}

	/**
	 * Verifies that a cut result, when a link that the user can replace stands above the folder that {@code TMPDIR}
	 * names, creates no file and no folder where the link leads, and reports the link on standard error and to the user.
	 *
	 * @param catProject {@code true} if the thread's project uses CAT
	 * @throws IOException if the test folders cannot be used
	 */
	@Test(dataProvider = "catProjects")
	public void cutIsNotRecordedThroughLinkedTemporary(boolean catProject) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("post-tool-use-test-")).toRealPath();
			Path project = root.resolve("project");
			Path outside = Files.createDirectory(root.resolve("outside"));
			Path link = Files.createSymbolicLink(root.resolve("link"), outside);
			Map<String, String> environment = new HashMap<>(codexHome(project, root.resolve("home")));
			if (!catProject)
				removeCatFolder(project);
			environment.put("TMPDIR", link.resolve("tmp").toString());

			HookResult hook = invoke(CommandShell.POSIX, "cat notes.md", cut("x\n"), environment);

			try (Stream<Path> entries = Files.list(outside))
			{
				requireThat(entries.toList(), "outsideEntries").withContext(hook.error(), "error").isEmpty();
			}
			requireThat(hook.error(), "error").contains(link + " is a link, and CAT writes nothing through it.");
			requireThat(JSON.readTree(hook.output()).path("systemMessage").asString(), "systemMessage").
				contains(link + " is a link, and CAT writes nothing through it.");
		}
	}

	/**
	 * Returns how the project's {@code .gitignore} can stand when the hook creates the thread's CAT session directory.
	 *
	 * @return one case for a link, which CAT leaves unchanged, and one for no file, which CAT creates, each with the
	 *   start of what the user is told
	 */
	@DataProvider
	public Object[][] gitignoreStates()
	{
		return new Object[][]
		{
			{true, "CAT could not add /.cat/sessions/ to "},
			{false, "CAT added /.cat/sessions/ to "}
		};
	}

	/**
	 * Verifies that a cut result whose recording creates the thread's CAT session directory tells the user, through
	 * {@code systemMessage}, what CAT did about the project's {@code .gitignore}, and writes nothing through a
	 * {@code .gitignore} that is a link.
	 *
	 * @param linked {@code true} if {@code .gitignore} is a link
	 * @param told the start of what the user is told, which the file's path follows
	 * @throws IOException if the test folders cannot be used
	 */
	@Test(dataProvider = "gitignoreStates")
	public void cutTellsUserAboutGitignore(boolean linked, String told) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("post-tool-use-test-")).toRealPath();
			Path project = root.resolve("project");
			Map<String, String> environment = new HashMap<>(codexHome(project, root.resolve("home")));
			environment.put("TMPDIR", Files.createDirectory(root.resolve("tmp")).toString());
			Path session = project.resolve(".cat/sessions").resolve(SESSION_ID);
			Files.delete(session.resolve("temp"));
			Files.delete(session);
			Path gitignore = project.resolve(".gitignore");
			Path outside = Files.writeString(root.resolve("outside"), "build/\n");
			if (linked)
				Files.createSymbolicLink(gitignore, outside);
			ByteArrayOutputStream output = new ByteArrayOutputStream();
			ByteArrayOutputStream error = new ByteArrayOutputStream();

			CodexPostToolUseHookSecrets.getCodexPostToolUseHookAccess().run(new String[0], CommandShell.POSIX,
				environment, CodexPostToolUseHookTest::empty,
				new ByteArrayInputStream(event("cat notes.md", cut("x\n"))), output,
				new PrintStream(error, true, UTF_8), Yielding.waiting(), GitProjects.NOT_IGNORING);

			JsonNode response = JSON.readTree(output.toString(UTF_8));
			requireThat(response.path("systemMessage").asString(), "systemMessage").
				withContext(error.toString(UTF_8), "error").contains(told + gitignore);
			requireThat(Files.readString(outside), "outside").isEqualTo("build/\n");
		}
	}

	/**
	 * Verifies that reading the last part of a saved output outside a CAT session, when a link that the user can replace
	 * stands above the folder that {@code TMPDIR} names, creates no folder where the link leads.
	 *
	 * @throws IOException if the test folders cannot be used
	 */
	@Test
	public void lookupCreatesNoFolderThroughLink() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("post-tool-use-test-")).toRealPath();
			Path outside = Files.createDirectory(root.resolve("outside"));
			Path link = Files.createSymbolicLink(root.resolve("link"), outside);
			Path saved = savedOutput(root.resolve("elsewhere"), true);
			Map<String, String> environment = new HashMap<>(codexHome(root.resolve("project"), root.resolve("home")));
			environment.put("TMPDIR", link.resolve("tmp").toString());

			HookResult hook = invoke(CommandShell.POSIX, readPart(saved, "1"), lastPart("z", saved), environment);

			try (Stream<Path> entries = Files.list(outside))
			{
				requireThat(entries.toList(), "outsideEntries").withContext(hook.error(), "error").isEmpty();
			}
		}
	}

	/**
	 * Removes the CAT folders that {@link #codexHome(Path, Path)} created in a project, so that the project uses no CAT.
	 *
	 * @param project the project
	 * @throws IOException if a folder cannot be removed
	 */
	private static void removeCatFolder(Path project) throws IOException
	{
		assert project != null;
		Files.delete(project.resolve(".cat/sessions").resolve(SESSION_ID).resolve("temp"));
		Files.delete(project.resolve(".cat/sessions").resolve(SESSION_ID));
		Files.delete(project.resolve(".cat/sessions"));
		Files.delete(project.resolve(".cat"));
	}

	/**
	 * Verifies that the event of a subagent's command, which names the subagent in {@code agent_id}, stops
	 * deletion in the subagent's own CAT session directory.
	 *
	 * @throws IOException if the test folders cannot be used
	 */
	@Test
	public void cutOfSubagentStopsItsDeletion() throws IOException
	{
		// Requirement: R-W13
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = fixture(cleanup, true);
			Path project = project(fixture.saved());
			CodexRollouts.write(Path.of(fixture.environment().get("CODEX_HOME")), OTHER_ID, SESSION_ID, project, project);
			Path saved = savedOutput(project.resolve(".cat/sessions").resolve(OTHER_ID).resolve("temp"), true);

			requireUnchanged(invoke(CommandShell.POSIX, new ByteArrayInputStream(event(SESSION_ID, OTHER_ID,
				"cat notes.md", cut("x\n"))), fixture.environment(), CodexPostToolUseHookTest::empty));
			requireUnchanged(invoke(CommandShell.POSIX, new ByteArrayInputStream(event(SESSION_ID, OTHER_ID,
				readPart(saved, "1"), lastPart("z", saved))), fixture.environment(), CodexPostToolUseHookTest::empty));

			requireThat(saved, "saved").isRegularFile();
			requireThat(readOutput(saved, fixture.thread(OTHER_ID)), "readOutput").endsWith(". The file is kept]\n");
		}
	}

	/**
	 * Verifies that a session whose result Codex cut deletes no output that another session saved in the same project.
	 *
	 * @throws IOException if the test folders cannot be used
	 */
	@Test
	public void cutKeepsOutputOfAnotherSession() throws IOException
	{
		// Requirement: R-W13
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = fixture(cleanup, true);
			Path saved = savedOutput(project(fixture.saved()).resolve(".cat/sessions").resolve(OTHER_ID).
				resolve("temp"), true);

			requireUnchanged(fixture.invoke("cat notes.md", cut("x\n")));
			requireUnchanged(fixture.invoke(readPart(saved, "1"), lastPart("z", saved)));

			requireThat(saved, "saved").isRegularFile();
			requireThat(readOutput(saved, fixture.thread(SESSION_ID)), "readOutput").endsWith(". The file is kept]\n");
		}
	}

	/**
	 * Verifies that a session whose result Codex cut keeps an output that another session saved in another project,
	 * and that {@code read-part} says that it is kept.
	 *
	 * @throws IOException if the test folders cannot be used
	 */
	@Test
	public void cutKeepsOutputOfAnotherProject() throws IOException
	{
		// Requirement: R-W13
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = fixture(cleanup, true);
			Path otherProject = cleanup.add(Files.createTempDirectory("post-tool-use-other-"));
			Path saved = savedOutput(otherProject.resolve(".cat/sessions").resolve(OTHER_ID).resolve("temp"), true);

			requireUnchanged(fixture.invoke("cat notes.md", cut("x\n")));
			requireUnchanged(fixture.invoke(readPart(saved, "1"), lastPart("z", saved)));

			requireThat(saved, "saved").isRegularFile();
			requireThat(readOutput(saved, fixture.thread(SESSION_ID)), "readOutput").endsWith(". The file is kept]\n");
		}
	}

	/**
	 * Verifies that the output of a thread whose result Codex cut is kept when another session reads it.
	 *
	 * @throws IOException if the test folders cannot be used
	 */
	@Test
	public void outputOfCutThreadSurvivesAnotherSession() throws IOException
	{
		// Requirement: R-W13
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = fixture(cleanup, true);
			Path saved = fixture.saved();

			requireUnchanged(fixture.invoke("cat notes.md", cut("x\n")));
			requireUnchanged(invoke(CommandShell.POSIX, new ByteArrayInputStream(event(OTHER_ID, null,
				readPart(saved, "1"), lastPart("z", saved))), fixture.environment(), CodexPostToolUseHookTest::empty));

			requireThat(saved, "saved").isRegularFile();
		}
	}

	/**
	 * Verifies that a cut is recorded for a result of several mebibytes, which Codex shows when the agent sets a large
	 * {@code max_output_tokens}, so that the outputs are kept.
	 *
	 * @throws IOException if the test folders cannot be used
	 */
	@Test
	public void cutOfLargeResultStopsDeletion() throws IOException
	{
		// Requirement: R-W13
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = fixture(cleanup, true);

			requireUnchanged(fixture.invoke("cat notes.md", cut("x".repeat(3 * 1024 * 1024))));
			requireUnchanged(fixture.invokeLastPart(CodexPostToolUseHookTest::empty));

			requireThat(fixture.saved(), "saved").isRegularFile();
		}
	}

	/**
	 * Verifies that an output that an earlier build saved, which its {@code run-part} did not mark as one to delete after
	 * it is read, is not deleted, whether or not that build had recorded a cut of it, and that
	 * {@code read-part} says that it is kept.
	 *
	 * @throws IOException if the test folders cannot be used
	 */
	@Test
	public void outputOfEarlierBuildIsNotDeleted() throws IOException
	{
		for (boolean inSession : List.of(true, false))
		{
			for (boolean recordedCut : List.of(true, false))
			{
				try (TemporaryDirectories cleanup = new TemporaryDirectories())
				{
					Fixture fixture = fixture(cleanup, inSession);
					Files.delete(Path.of(fixture.saved() + ".delete-after-read"));
					if (recordedCut)
						Files.createFile(Path.of(fixture.saved() + ".kept"));

					requireUnchanged(fixture.invokeLastPart(CodexPostToolUseHookTest::empty));

					requireThat(fixture.saved(), "saved").withContext(inSession, "inSession").
						withContext(recordedCut, "recordedCut").isRegularFile();
					requireThat(readOutput(fixture.saved(), fixture.thread(SESSION_ID)), "readOutput").
						endsWith(". The file is kept]\n");
				}
			}
		}
	}

	/**
	 * Verifies that a cut last part of a kept output, which says that the file is kept, is replaced by an instruction to
	 * print the saved output rather than to run the command again.
	 *
	 * @throws IOException if the test folders cannot be used
	 */
	@Test
	public void cutKeptLastPartReadsSavedFile() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = fixture(cleanup, false);

			HookResult hook = fixture.invoke(BIN + "run-part <<'EOF'\nls\nEOF",
				cut(keptLastPart("z", fixture.saved())));

			requireThat(reason(hook), "reason").isEqualTo(INSTRUCTION + readPart(fixture.saved(), "1") + "]\n");
		}
	}

	/**
	 * Verifies that a descriptor number that starts a redirection, as in {@code 2>&1}, is not the position that the
	 * repaired result names.
	 *
	 * @throws IOException if the test folders cannot be used
	 */
	@Test
	public void redirectedDescriptorIsNotAPosition() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = fixture(cleanup, false);
			String command = BIN + "read-part " + CommandShell.POSIX.quote(fixture.saved().toString()) + " 2>&1";

			requireThat(reason(fixture.invoke(command, cut(morePart(fixture.saved(), "99")))), "reason").
				isEqualTo(INSTRUCTION + readPart(fixture.saved(), "1") + "]\n");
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
						empty(folder);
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
	 * Returns the ways in which a folder can be a link to another folder.
	 *
	 * @return one case for each kind of link
	 */
	@DataProvider
	public Object[][] folderLinks()
	{
		return new Object[][]{{FolderLink.SYMBOLIC_LINK}, {FolderLink.JUNCTION}};
	}

	/**
	 * Verifies that a result that shows the last part of a saved output deletes nothing when the session's temporary
	 * directory is a link, and reports the link to the user.
	 *
	 * @param link how the temporary directory leads elsewhere
	 * @throws IOException if the test folders cannot be used
	 */
	@Test(dataProvider = "folderLinks")
	public void keepsOutputBehindLinkedTemporary(FolderLink link) throws IOException
	{
		// Requirement: R-W13
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("post-tool-use-test-")).toRealPath();
			Path temporary = root.resolve("project/.cat/sessions").resolve(SESSION_ID).resolve("temp");
			Path saved = savedOutput(temporary, true);
			Path outside = root.resolve("outside");
			link.swapIn(temporary, outside, outside);

			HookResult hook = invoke(CommandShell.POSIX, BIN + "run-part <<'EOF'\nls\nEOF", lastPart("a", saved),
				Map.of());

			Path target = outside.resolve(temporary.relativize(saved));
			requireThat(target, "savedOutputAtTarget").withContext(hook.error(), "error").isRegularFile();
			requireThat(Files.exists(target.resolveSibling("output.txt.deleted")), "recordAtTarget").isFalse();
			requireThat(hook.error(), "error").contains(temporary + " is a link");
			requireThat(JSON.readTree(hook.output()).path("systemMessage").asString(), "systemMessage").
				contains(temporary + " is a link");
		}
	}

	/**
	 * Verifies that a deletion whose output folder is swapped for a link after its files are deleted records nothing
	 * where the link leads, removes the link and tells the user.
	 *
	 * @param link how the output folder leads elsewhere
	 * @throws IOException if the test folders cannot be used
	 */
	@Test(dataProvider = "folderLinks")
	public void recordsNothingBehindSwappedFolder(FolderLink link) throws IOException
	{
		// Requirement: R-W13
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = fixture(cleanup, true);
			Path root = cleanup.add(Files.createTempDirectory("post-tool-use-outside-")).toRealPath();
			Path outside = Files.createDirectory(root.resolve("outside"));
			Path folder = fixture.saved().getParent();

			HookResult hook = fixture.invokeLastPart(emptied ->
			{
				empty(emptied);
				link.swapIn(emptied, root.resolve("moved"), outside);
			});

			try (Stream<Path> entries = Files.list(outside))
			{
				requireThat(entries.toList(), "outsideEntries").withContext(hook.error(), "error").isEmpty();
			}
			requireThat(hook.error(), "error").contains("CAT removed a link at " + folder);
			requireThat(JSON.readTree(hook.output()).path("systemMessage").asString(), "systemMessage").
				contains("CAT removed a link at " + folder);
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
							requireUnchanged(fixture.invokeLastPart(CodexPostToolUseHookTest::empty));
							if (losesEntry)
								Files.delete(fixture.saved());
						}
						empty(folder);
					});

					requireUnchanged(hook);
					fixture.requireGone();
				}
			}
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
	 * Verifies that a cut that cannot be recorded is reported, and that the cut result is still replaced by the
	 * instruction to print the part again. A file stands where the session's temporary directory belongs.
	 *
	 * @throws IOException if the test folders cannot be used
	 */
	@Test
	public void reportsFailedRecordAndRepairsResult() throws IOException
	{
		// Requirement: R-W13
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory("post-tool-use-test-"));
			Path session = Files.createDirectories(project.resolve(".cat/sessions").resolve(SESSION_ID));
			Files.createFile(session.resolve("temp"));
			Map<String, String> environment = codexHome(project,
				cleanup.add(Files.createTempDirectory("post-tool-use-home-")));
			Path saved = project.resolve("output.txt");

			HookResult hook = invoke(CommandShell.POSIX, readPart(saved, "2"), cut(morePart(saved, "99")), environment);

			requireThat(hook.error(), "error").startsWith("CAT PostToolUse: Cannot record that Codex cut a result").
				contains("FileAlreadyExistsException").contains(session.resolve("temp").toString());
			requireThat(JSON.readTree(hook.output()).path("reason").stringValue(), "reason").
				isEqualTo(INSTRUCTION + readPart(saved, "2") + "]\n");
		}
	}

	/**
	 * Verifies that a cut that another hook records while a deletion is under way stops the deletion's next attempt.
	 *
	 * @throws IOException if the test folders cannot be used
	 */
	@Test
	public void cutDuringDeletionStopsIt() throws IOException
	{
		// Requirement: R-W13
		for (boolean inSession : List.of(true, false))
		{
			try (TemporaryDirectories cleanup = new TemporaryDirectories())
			{
				Fixture fixture = fixture(cleanup, inSession);

				HookResult hook = fixture.invokeLastPart(folder ->
				{
					requireUnchanged(fixture.invoke("cat notes.md", cut("x\n")));
					// Fails this attempt, as another hook's change to the folder does
					throw new FileSystemException(folder.toString());
				});

				requireUnchanged(hook);
				requireThat(fixture.saved(), "saved").withContext(inSession, "inSession").isRegularFile();
			}
		}
	}

	/**
	 * Verifies that {@code read-part} in the here-document of a {@code run-part} command, or in PowerShell in the
	 * here-string that is piped to it, is not a call: the repaired result of the cut first part starts at position
	 * {@code 1}.
	 *
	 * @throws IOException if the test folders cannot be used
	 */
	@Test
	public void hereDocumentTextIsNotACall() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = fixture(cleanup, false);
			String script = BIN + "read-part notes.txt \"$position\"\n" + BIN + "read-part other.txt 3\n";
			String command = BIN + "run-part --project '/work/R&D' <<'EOF'\n" + script + "EOF";

			requireThat(reason(fixture.invoke(command, cut(morePart(fixture.saved(), "99")))), "reason").
				isEqualTo(INSTRUCTION + readPart(fixture.saved(), "1") + "]\n");

			CommandShell shell = CommandShell.POWERSHELL;
			String launcher = BIN + "read-part.cmd";
			String saved = fixture.saved().toString();
			String powerShell = "@'\n& " + launcher + " notes.txt 3\n'@ | & " + BIN + "run-part.cmd";
			requireThat(reason(invoke(shell, powerShell, cut(morePart(shell, launcher, saved)), fixture.environment())),
				"reason").isEqualTo(INSTRUCTION + shell.command(launcher, saved, "1") + "]\n");
		}
	}

	/**
	 * Verifies that a call ends at an unquoted line break, so that the repaired result of a call that names no position
	 * starts at position {@code 1} when another line follows it.
	 *
	 * @throws IOException if the test folders cannot be used
	 */
	@Test
	public void lineBreakEndsCall() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = fixture(cleanup, false);
			String command = BIN + "read-part " + CommandShell.POSIX.quote(fixture.saved().toString()) + "\ntrue";

			requireThat(reason(fixture.invoke(command, cut(morePart(fixture.saved(), "99")))), "reason").
				isEqualTo(INSTRUCTION + readPart(fixture.saved(), "1") + "]\n");
		}
	}

	/**
	 * Verifies that a position on a continued line, after a backslash in a POSIX shell and a backtick in PowerShell, is
	 * the position that the repaired result names.
	 *
	 * @throws IOException if the test folders cannot be used
	 */
	@Test
	public void continuedLineNamesPosition() throws IOException
	{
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

				requireThat(reason(invoke(shell, command, cut(morePart(shell, launcher, saved)), fixture.environment())),
					"reason").isEqualTo(INSTRUCTION + shell.command(launcher, saved, "3") + "]\n");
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
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = fixture(cleanup, false);
			CommandShell shell = CommandShell.POWERSHELL;
			String launcher = BIN + "read-part.cmd";
			String saved = fixture.saved().toString();
			String command = shell.command(launcher, saved) + " *>&1";

			requireThat(reason(invoke(shell, command, cut(morePart(shell, launcher, saved)), fixture.environment())),
				"reason").isEqualTo(INSTRUCTION + shell.command(launcher, saved, "1") + "]\n");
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
		{
			Path saved = savedOutput(root.resolve(".cat/sessions").resolve(SESSION_ID).resolve("temp"), true);
			Map<String, String> environment = new HashMap<>(codexHome(root,
				cleanup.add(Files.createTempDirectory("post-tool-use-home-"))));
			environment.put("TMPDIR", Files.createDirectories(root.resolve("tmp")).toString());
			return new Fixture(saved, environment, true);
		}
		// An output that run-part saved outside a Codex thread, in TMPDIR
		Map<String, String> environment = new HashMap<>(codexHome(root.resolve("project"), root.resolve("home")));
		environment.put("TMPDIR", root.toString());
		return new Fixture(savedOutput(root, true), environment, false);
	}

	/**
	 * Writes the rollout of the session's thread in a new Codex home.
	 *
	 * @param project the project that the rollout names
	 * @param home the user's home folder
	 * @return the variables that locate the Codex home and the home folder
	 * @throws IOException if the folders cannot be created
	 */
	private static Map<String, String> codexHome(Path project, Path home) throws IOException
	{
		assert project != null;
		assert home != null;
		Path codexHome = Files.createDirectories(project.resolve("codex"));
		Files.createDirectories(home);
		// An existing session directory, so that the hook asks Git nothing
		Path temp = project.resolve(".cat/sessions").resolve(SESSION_ID).resolve("temp");
		if (Files.notExists(temp.getParent()))
			Files.createDirectories(temp);
		CodexRollouts.write(codexHome, SESSION_ID, SESSION_ID, project, project);
		return Map.of("CODEX_HOME", codexHome.toString(), Platform.current().homeVariable(), home.toString());
	}

	/**
	 * Returns the project of a saved output that is in a session directory.
	 *
	 * @param saved the saved output
	 * @return the project
	 */
	private static Path project(Path saved)
	{
		assert saved != null;
		// <project>/.cat/sessions/<id>/temp/run-part-*/output.txt
		Path project = saved;
		for (int i = 0; i < 6; ++i)
			project = project.getParent();
		return project;
	}

	/**
	 * Returns what {@code read-part} prints for a saved output, requiring that it succeeds.
	 *
	 * @param saved the saved output
	 * @param environment the environment of {@code read-part}
	 * @return its standard output
	 */
	private static String readOutput(Path saved, Map<String, String> environment)
	{
		assert saved != null;
		assert environment != null;
		ByteArrayOutputStream output = new ByteArrayOutputStream();
		ByteArrayOutputStream error = new ByteArrayOutputStream();
		int status = CodexReadPart.run(new String[]{saved.toString()}, CommandShell.POSIX, Path.of(BIN, "read-part"),
			environment, output, new PrintStream(error, true, UTF_8));
		requireThat(status, "status").withContext(error.toString(UTF_8), "error").isEqualTo(0);
		return output.toString(UTF_8);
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
	 * Returns a part that more parts follow, whose next part starts at line 99.
	 *
	 * @param shell the shell that runs the command that the part names
	 * @param launcher the {@code read-part} launcher
	 * @param saved the saved output
	 * @return the part
	 */
	private static String morePart(CommandShell shell, String launcher, String saved)
	{
		assert shell != null;
		assert launcher != null;
		assert saved != null;
		return "a\n[More output follows: 900 of the output's 1500 bytes remain, in at least 1 more part. To read the " +
			"next part, run: " + shell.command(launcher, saved, "99") + "]\n";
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
		Files.createFile(folder.resolve("output.txt.delete-after-read"));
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
	 * Returns the last part of a kept output as {@code read-part} prints it.
	 *
	 * @param line the part's only line
	 * @param saved the saved output
	 * @return the part
	 */
	private static String keptLastPart(String line, Path saved)
	{
		assert line != null;
		assert saved != null;
		return line + "\n[End of " + saved + ". The file is kept]\n";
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
		return event(SESSION_ID, null, command, result);
	}

	/**
	 * Returns the Bash PostToolUse event of a session or of its subagent.
	 *
	 * @param sessionId the event's {@code session_id}
	 * @param agentId the subagent's thread ID, or null for the main agent
	 * @param command the shell command that the agent ran
	 * @param result the command's result as Codex showed it
	 * @return the event
	 */
	private static byte[] event(String sessionId, String agentId, String command, String result)
	{
		assert sessionId != null;
		assert command != null;
		assert result != null;
		Map<String, Object> event = new HashMap<>(Map.of("hook_event_name", "PostToolUse", "session_id", sessionId,
			"tool_name", "Bash", "tool_input", Map.of("command", command), "tool_response", result));
		if (agentId != null)
			event.put("agent_id", agentId);
		return JSON.writeValueAsBytes(event);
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
			CodexPostToolUseHookTest::empty);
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
		return invoke(shell, input, Map.of(), CodexPostToolUseHookTest::empty);
	}

	/**
	 * Runs the hook on an event.
	 *
	 * @param shell the shell that ran the event's command
	 * @param input the event
	 * @param environment the hook's environment; without {@code CODEX_HOME}, the hook gets a new Codex home whose
	 *   thread has no CAT session directory
	 * @param emptying deletes the files of a saved output's folder
	 * @return the captured streams
	 */
	private static HookResult invoke(CommandShell shell, ByteArrayInputStream input, Map<String, String> environment,
		FolderEmptying emptying)
	{
		assert input != null;
		ByteArrayOutputStream output = new ByteArrayOutputStream();
		ByteArrayOutputStream error = new ByteArrayOutputStream();
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Map<String, String> variables = new HashMap<>(environment);
			if (!variables.containsKey("CODEX_HOME"))
			{
				Path home = cleanup.add(Files.createTempDirectory("post-tool-use-home-"));
				variables.putAll(codexHome(home.resolve("project"), home.resolve("home")));
				variables.putIfAbsent("TMPDIR", home.toString());
			}
			CodexPostToolUseHook.run(new String[0], shell, variables, emptying, input, output,
				new PrintStream(error, true, UTF_8), Yielding.waiting());
		}
		catch (IOException e)
		{
			throw new UncheckedIOException(e);
		}
		return new HookResult(output.toString(UTF_8), error.toString(UTF_8));
	}

	/**
	 * Deletes the files of a saved output's folder as the hook's entry point does.
	 *
	 * @param folder the folder
	 * @throws IOException if an entry cannot be deleted
	 */
	private static void empty(Path folder) throws IOException
	{
		SessionDirectory.emptyFolder(folder, Yielding.waiting());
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
		 * Returns the environment of a command of a thread.
		 *
		 * @param threadId the thread's ID
		 * @return the environment
		 */
		private Map<String, String> thread(String threadId)
		{
			Map<String, String> variables = new HashMap<>(environment);
			variables.put("CODEX_THREAD_ID", threadId);
			return variables;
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
