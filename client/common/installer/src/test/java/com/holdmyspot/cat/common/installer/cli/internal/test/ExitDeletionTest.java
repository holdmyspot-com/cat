package com.holdmyspot.cat.common.installer.cli.internal.test;

import static com.holdmyspot.cat.common.installer.trust.test.ReleaseFixtures.testDirectory;
import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_16LE;
import static java.nio.charset.StandardCharsets.UTF_8;
import static java.nio.file.StandardWatchEventKinds.ENTRY_DELETE;

import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.installer.cli.internal.DetachedProcessStarter;
import com.holdmyspot.cat.common.installer.cli.internal.ExitDeletion;
import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.lang.ProcessBuilder.Redirect;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.WatchKey;
import java.nio.file.WatchService;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.testng.SkipException;
import org.testng.annotations.Test;

/**
 * Tests that the Windows PowerShell commands of {@link ExitDeletion} delete a folder that a running program's files
 * are in once that program has exited, which only Windows PowerShell on Windows can show: no other platform runs
 * them.
 */
public final class ExitDeletionTest
{
	/**
	 * The longest time that the test waits for a process or a deletion.
	 */
	private static final Duration LIMIT = Duration.ofSeconds(30);

	/**
	 * Creates the test.
	 */
	public ExitDeletionTest()
	{
	}

	/**
	 * The commands do not delete the folder while a file of it is open, even after the process that they wait for has
	 * exited, and delete it once the file is closed.
	 *
	 * @throws IOException          if the fixture cannot be created
	 * @throws InterruptedException if the thread is interrupted while it waits
	 */
	@Test
	public void deletesAfterExitAndClose() throws IOException, InterruptedException
	{
		if (!Platform.current().isWindows())
			throw new SkipException("Only Windows PowerShell on Windows runs the commands");
		String systemRoot = System.getenv("SystemRoot");
		requireThat(systemRoot, "systemRoot").isNotNull();
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(testDirectory("exit-deletion-"));
			Path folder = root.resolve("version folder");
			Path held = folder.resolve("bin").resolve("held file");
			Files.createDirectories(held.getParent());
			Files.writeString(folder.resolve("other file"), "other");
			// Holds a file of the folder open, without letting another process delete it, and says so. Once its input
			// ends, it keeps the file for three more seconds and then closes it.
			String holding = "$file = [System.IO.File]::Open($env:HELD, 'OpenOrCreate', 'ReadWrite', 'None')\n" +
				"'ready'\n" +
				"$null = [Console]::In.ReadToEnd()\n" +
				"Start-Sleep -Seconds 3\n" +
				"$file.Close()\n";
			// Stands in for the installer, whose process the commands wait for, and exits once its input ends
			String standingIn = "$null = [Console]::In.ReadToEnd()\n";
			// Closing a process closes its input and waits for it to exit, so a failed assertion leaves none running
			try (WatchService watcher = root.getFileSystem().newWatchService();
				Process holder = start(powershell(systemRoot, holding), Map.of("HELD", held.toString()), Redirect.PIPE);
				Process installer = start(powershell(systemRoot, standingIn), Map.of(), Redirect.DISCARD);
				BufferedReader holderOutput = holder.inputReader(UTF_8))
			{
				root.register(watcher, ENTRY_DELETE);
				requireThat(holderOutput.readLine(), "holderSays").isEqualTo("ready");

				ByteArrayOutputStream stderr = new ByteArrayOutputStream();
				DetachedProcessStarter starter = new DetachedProcessStarter();
				ExitDeletion deletion = new ExitDeletion(Platform.WINDOWS_X64, Map.of("SystemRoot", systemRoot),
					command -> starter.start(waitForStandIn(command, installer.pid())), new PrintStream(stderr, true, UTF_8));
				deletion.delete(List.of(folder));
				installer.getOutputStream().close();
				holder.getOutputStream().close();

				requireThat(installer.waitFor(LIMIT.toSeconds(), TimeUnit.SECONDS), "installerExited").isTrue();
				// The open file keeps the folder: the commands do not delete what a program still has open
				requireThat(Files.exists(held), "heldExistsAfterExit").isTrue();
				boolean deleted = awaitDeletion(watcher, folder);
				requireThat(deleted, "folderDeleted").withContext(stderr.toString(UTF_8), "stderr").isTrue();
				requireThat(stderr.toString(UTF_8), "stderr").isEmpty();
			}
		}
	}

	/**
	 * Replaces the process that the commands wait for with another one, in the nested encoded scripts of a command
	 * that {@link ExitDeletion} produced.
	 *
	 * @param command the program's path, then its arguments, whose last argument is the encoded script that starts the
	 *                program that waits and deletes
	 * @param pid     the process to wait for instead
	 * @return the command, with its scripts re-encoded
	 */
	private static List<String> waitForStandIn(List<String> command, long pid)
	{
		String starter = decode(command.getLast());
		Matcher start = Pattern.compile("'-EncodedCommand','([A-Za-z0-9+/=]+)'").matcher(starter);
		requireThat(start.find(), "startsThroughShell").withContext(starter, "starter").isTrue();
		String script = decode(start.group(1));
		String waiting = "Wait-Process -Id " + ProcessHandle.current().pid() + "\n";
		requireThat(script, "script").contains(waiting);
		String standIn = script.replace(waiting, "Wait-Process -Id " + pid + "\n");
		String replaced = starter.substring(0, start.start(1)) + encode(standIn) + starter.substring(start.end(1));
		List<String> result = new ArrayList<>(command);
		result.set(result.size() - 1, encode(replaced));
		return result;
	}

	/**
	 * Waits for a folder to be deleted.
	 *
	 * @param watcher a watcher that reports the deletions in the folder's parent
	 * @param folder  the folder
	 * @return {@code true} if the folder was deleted within {@link #LIMIT}
	 * @throws InterruptedException if the thread is interrupted while it waits
	 */
	private static boolean awaitDeletion(WatchService watcher, Path folder) throws InterruptedException
	{
		long deadline = System.nanoTime() + LIMIT.toNanos();
		while (Files.exists(folder))
		{
			WatchKey key = watcher.poll(Math.max(0, deadline - System.nanoTime()), TimeUnit.NANOSECONDS);
			if (key == null)
				return false;
			key.pollEvents();
			key.reset();
		}
		return true;
	}

	/**
	 * Returns the command that runs a Windows PowerShell script.
	 *
	 * @param systemRoot the Windows folder
	 * @param script     the script
	 * @return the command
	 */
	private static List<String> powershell(String systemRoot, String script)
	{
		return List.of(systemRoot + "\\System32\\WindowsPowerShell\\v1.0\\powershell.exe", "-NoProfile",
			"-NonInteractive", "-EncodedCommand", encode(script));
	}

	/**
	 * Starts a program whose input the test controls.
	 *
	 * @param command     the program's path, then its arguments
	 * @param environment the environment variables to add to the test's own
	 * @param output      where the program's standard output goes
	 * @return the process
	 * @throws IOException if the program cannot be started
	 */
	private static Process start(List<String> command, Map<String, String> environment, Redirect output)
		throws IOException
	{
		ProcessBuilder builder = new ProcessBuilder(command);
		builder.environment().putAll(environment);
		builder.redirectOutput(output);
		builder.redirectError(Redirect.DISCARD);
		return builder.start();
	}

	/**
	 * Encodes a Windows PowerShell script as its {@code -EncodedCommand} option takes it.
	 *
	 * @param script the script
	 * @return the Base64 of the script's UTF-16LE bytes
	 */
	private static String encode(String script)
	{
		return Base64.getEncoder().encodeToString(script.getBytes(UTF_16LE));
	}

	/**
	 * Decodes the value of Windows PowerShell's {@code -EncodedCommand} option.
	 *
	 * @param encoded the Base64 of a script's UTF-16LE bytes
	 * @return the script
	 */
	private static String decode(String encoded)
	{
		return new String(Base64.getDecoder().decode(encoded), UTF_16LE);
	}
}
