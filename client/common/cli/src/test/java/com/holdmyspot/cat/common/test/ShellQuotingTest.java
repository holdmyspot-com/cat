package com.holdmyspot.cat.common.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_16LE;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.ShellQuoting;
import java.io.IOException;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.testng.SkipException;
import org.testng.annotations.Test;

/**
 * Tests that a shell passes a word that {@link ShellQuoting} quoted to a program unchanged, by starting the shell.
 */
public final class ShellQuotingTest
{
	/**
	 * The longest time that a shell may take to run one command.
	 */
	private static final Duration SHELL_TIMEOUT = Duration.ofSeconds(60);

	/**
	 * Creates a test instance.
	 */
	public ShellQuotingTest()
	{
	}

	/**
	 * Verifies that a POSIX shell passes each word that {@link ShellQuoting#posix(String)} quotes to {@code printf}
	 * unchanged, including a word with a space, a {@code '}, a {@code "}, a {@code $}, a backquote, a backslash, a
	 * newline, or nothing at all.
	 *
	 * @throws IOException          if the shell cannot be run
	 * @throws InterruptedException if the thread is interrupted while it waits for the shell
	 * @throws SkipException        if the platform is Windows, where no POSIX shell is certain to be installed
	 */
	@Test
	public void posixShellPassesQuotedWordUnchanged() throws IOException, InterruptedException
	{
		if (Platform.current().isWindows())
			throw new SkipException("Windows has no POSIX shell that every installation provides");
		for (String word : List.of("plain", "/opt/cat-o'brien plugin/bin/run-part", "it's", "a'b'c", "''", "with space",
			"say \"hi\"", "$HOME", "`date`", "back\\slash", "first\nsecond", ""))
		{
			String output = run("sh", "-c", "printf %s " + ShellQuoting.posix(word));

			requireThat(output, "output").withContext(word, "word").isEqualTo(word);
		}
	}

	/**
	 * Verifies that Windows PowerShell passes each word that {@link ShellQuoting#powerShell(String)} quotes to a
	 * script block's parameter unchanged, including a word with a space, a {@code '}, a typographic single quote, a
	 * {@code "}, a {@code $}, a backquote or a backslash.
	 *
	 * @throws IOException          if PowerShell cannot be run
	 * @throws InterruptedException if the thread is interrupted while it waits for PowerShell
	 * @throws SkipException        if the platform is not Windows
	 */
	@Test
	public void powerShellPassesQuotedWordUnchanged() throws IOException, InterruptedException
	{
		if (!Platform.current().isWindows())
			throw new SkipException("Only Windows has the Windows PowerShell that the quoting is for");
		for (String word : List.of("plain", "C:\\Users\\cat-o'brien\\plugin\\bin\\run-part.cmd", "it's", "it\u2018s",
			"it\u2019s", "with space", "say \"hi\"", "$HOME", "`date`", "back\\slash\\"))
		{
			// The word is written in Base64 so that the console's code page cannot change a character of it
			String script = "& { param([string] $word) [Console]::Out.Write([Convert]::ToBase64String(" +
				"[Text.Encoding]::UTF8.GetBytes($word))) } " + ShellQuoting.powerShell(word);
			String encoded = Base64.getEncoder().encodeToString(script.getBytes(UTF_16LE));

			String output = run("powershell.exe", "-NoProfile", "-NonInteractive", "-EncodedCommand", encoded);

			String received = new String(Base64.getDecoder().decode(output.strip()), UTF_8);
			requireThat(received, "received").withContext(word, "word").isEqualTo(word);
		}
	}

	/**
	 * Runs a program with no standard input and returns what it writes to its standard output.
	 *
	 * @param command the program and its arguments
	 * @return the program's standard output
	 * @throws IOException          if the program cannot be started, does not exit within the time limit, or exits
	 *                              with a nonzero status
	 * @throws InterruptedException if the thread is interrupted while it waits for the program
	 */
	private static String run(String... command) throws IOException, InterruptedException
	{
		ProcessBuilder builder = new ProcessBuilder(command);
		builder.redirectError(ProcessBuilder.Redirect.DISCARD);
		try (Process process = builder.start())
		{
			process.getOutputStream().close();
			String output = new String(process.getInputStream().readAllBytes(), UTF_8);
			if (!process.waitFor(SHELL_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS))
			{
				process.destroyForcibly();
				throw new IOException(command[0] + " did not exit within " + SHELL_TIMEOUT);
			}
			if (process.exitValue() != 0)
				throw new IOException(command[0] + " exited with status " + process.exitValue() + ": " + output);
			return output;
		}
	}
}
