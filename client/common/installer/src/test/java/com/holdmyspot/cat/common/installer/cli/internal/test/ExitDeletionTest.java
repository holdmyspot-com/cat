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
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.stream.Collectors;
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
	 * The longest time that the test waits for a process or a deletion. A deletion needs several starts of Windows
	 * PowerShell one after another, and the first start of Windows PowerShell on the hosted Windows ARM64 runner took
	 * 27 seconds, while the next ones took less than one second, so a limit of the same size as one slow start would
	 * fail a correct deletion.
	 */
	private static final Duration LIMIT = Duration.ofMinutes(2);

	/**
	 * Creates the test.
	 */
	public ExitDeletionTest()
	{
	}

	/**
	 * The commands delete the folder once the process that they wait for has exited and the file of the folder that
	 * another process held open has been closed, and report nothing.
	 *
	 * @throws IOException          if the fixture cannot be created
	 * @throws InterruptedException if the thread is interrupted while it waits
	 */
	@Test
	public void deletesAfterExitAndClose() throws IOException, InterruptedException
	{
		// Requirement: R-I198
		Platform platform = Platform.current();
		if (!platform.isWindows())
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
				long holderStarting = System.nanoTime();
				requireThat(holderOutput.readLine(), "holderSays").isEqualTo("ready");
				Duration holderStarted = elapsedSince(holderStarting);

				ByteArrayOutputStream stderr = new ByteArrayOutputStream();
				DetachedProcessStarter starter = new DetachedProcessStarter();
				ExitDeletion deletion = new ExitDeletion(platform, Map.of("SystemRoot", systemRoot),
					command -> starter.start(waitForStandIn(command, installer.pid())), new PrintStream(stderr, true, UTF_8));
				long deleting = System.nanoTime();
				deletion.delete(List.of(folder));
				installer.getOutputStream().close();
				holder.getOutputStream().close();

				boolean installerExited = installer.waitFor(LIMIT.toSeconds(), TimeUnit.SECONDS);
				Duration installerExitedAfter = elapsedSince(deleting);
				requireThat(installerExited, "installerExited").
					withContext(installerExitedAfter, "installerExitedAfterDeletionStarted").
					withContext(powerShellProcesses(), "powerShellProcesses").isTrue();
				boolean deleted = awaitDeletion(watcher, folder);
				Duration deletedAfter = elapsedSince(deleting);
				requireThat(deleted, "folderDeleted").
					withContext(stderr.toString(UTF_8), "stderr").
					withContext(holderStarted, "holderStarted").
					withContext(installerExitedAfter, "installerExitedAfterDeletionStarted").
					withContext(deletedAfter, "waitedForDeletion").
					withContext(powerShellProcesses(), "powerShellProcesses").isTrue();
				requireThat(stderr.toString(UTF_8), "stderr").isEmpty();
			}
		}
	}

	/**
	 * The program that deletes the folders holds none of the handles that its starter inherited from the installer's
	 * caller. A caller reads the installer's output until its pipe ends, and the pipe ends only when every process
	 * that holds it has exited, so a deleter that held it would keep the caller waiting until the installer's process
	 * exited, and the installer's process waits for the caller.
	 *
	 * @throws IOException          if the fixture cannot be created
	 * @throws InterruptedException if the thread is interrupted while it waits
	 * @throws ExecutionException   if the output cannot be read
	 */
	@Test
	public void deleterDoesNotHoldStarterOutput() throws IOException, InterruptedException, ExecutionException
	{
		// Requirement: R-I198
		Platform platform = Platform.current();
		if (!platform.isWindows())
			throw new SkipException("Only Windows PowerShell on Windows runs the commands");
		String systemRoot = System.getenv("SystemRoot");
		requireThat(systemRoot, "systemRoot").isNotNull();
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(testDirectory("exit-deletion-"));
			Path folder = root.resolve("version folder");
			Files.createDirectories(folder);
			Files.writeString(folder.resolve("file"), "content");
			// Stands in for the installer's process, which the deleter waits for, and exits once its input ends
			String standingIn = "$null = [Console]::In.ReadToEnd()\n";
			// Stands in for the installer: it starts the command that ExitDeletion produced as the installer does, with
			// its own input, output and error redirected, so that the command inherits the handles that the stand-in
			// itself inherited, among them the pipe through which the test reads its output
			String starting = "$info = New-Object System.Diagnostics.ProcessStartInfo\n" +
				"$info.FileName = $env:STARTER_PROGRAM\n" +
				"$info.Arguments = $env:STARTER_ARGUMENTS\n" +
				"$info.UseShellExecute = $false\n" +
				"$info.RedirectStandardInput = $true\n" +
				"$info.RedirectStandardOutput = $true\n" +
				"$info.RedirectStandardError = $true\n" +
				"$process = [System.Diagnostics.Process]::Start($info)\n" +
				"$process.StandardInput.Close()\n" +
				"'started'\n";
			// Closing a process closes its input and waits for it to exit, so a failed assertion leaves none running
			try (WatchService watcher = root.getFileSystem().newWatchService();
				Process installer = start(powershell(systemRoot, standingIn), Map.of(), Redirect.DISCARD))
			{
				root.register(watcher, ENTRY_DELETE);
				List<List<String>> started = new ArrayList<>();
				ByteArrayOutputStream stderr = new ByteArrayOutputStream();
				ExitDeletion deletion = new ExitDeletion(platform, Map.of("SystemRoot", systemRoot),
					command -> started.add(waitForStandIn(command, installer.pid())), new PrintStream(stderr, true, UTF_8));
				deletion.delete(List.of(folder));
				requireThat(started, "started").size().isEqualTo(1);
				List<String> command = started.getFirst();
				String arguments = String.join(" ", command.subList(1, command.size()));

				try (Process starter = start(powershell(systemRoot, starting),
					Map.of("STARTER_PROGRAM", command.getFirst(), "STARTER_ARGUMENTS", arguments), Redirect.PIPE);
					BufferedReader starterOutput = starter.inputReader(UTF_8))
				{
					// The output ends when the stand-in for the installer and the starter have exited, while the deleter
					// is still waiting for the process of the other stand-in, unless the deleter holds the pipe too
					long waiting = System.nanoTime();
					CompletableFuture<String> output = CompletableFuture.supplyAsync(() ->
						starterOutput.lines().collect(Collectors.joining("\n")));
					String text = null;
					String processes = "";
					try
					{
						text = output.get(LIMIT.toSeconds(), TimeUnit.SECONDS);
					}
					catch (TimeoutException _)
					{
						// text stays null, which the assertion below reports; the processes that are still running show
						// whether the starter, the command or the deleter holds the pipe, or has not yet started
						processes = powerShellProcesses();
					}
					requireThat(text, "outputOfStarter").
						withContext("the output of the starter's process ends only when the deleter does not hold its pipe",
							"reason").
						withContext(elapsedSince(waiting), "waited").
						withContext(processes, "powerShellProcessesAtTimeout").isEqualTo("started");
					requireThat(installer.isAlive(), "installerAlive").isTrue();
				}
				installer.getOutputStream().close();
				long deleting = System.nanoTime();
				boolean deleted = awaitDeletion(watcher, folder);
				requireThat(deleted, "folderDeleted").
					withContext(stderr.toString(UTF_8), "stderr").
					withContext(elapsedSince(deleting), "waitedForDeletion").
					withContext(powerShellProcesses(), "powerShellProcesses").isTrue();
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
	 * Returns the time that has passed since a reading of {@link System#nanoTime()}.
	 *
	 * @param startNanos the reading
	 * @return the time that has passed
	 */
	private static Duration elapsedSince(long startNanos)
	{
		return Duration.ofNanos(System.nanoTime() - startNanos);
	}

	/**
	 * Describes the Windows PowerShell processes that are running, so that a failed wait shows which of the processes
	 * that the commands start still run and whether they use the processor, or have not started.
	 *
	 * @return a line for each process, or an empty string if none runs
	 */
	private static String powerShellProcesses()
	{
		return ProcessHandle.allProcesses().
			filter(process -> process.info().command().
				map(command -> command.toLowerCase(Locale.ROOT).endsWith("\\powershell.exe")).orElse(false)).
			map(ExitDeletionTest::describe).
			collect(Collectors.joining("\n"));
	}

	/**
	 * Describes a process by its identifier, its parent's, its age and the processor time that it has used.
	 *
	 * @param process the process
	 * @return the description
	 */
	private static String describe(ProcessHandle process)
	{
		String parent = process.parent().map(handle -> Long.toString(handle.pid())).orElse("unknown");
		String age = process.info().startInstant().
			map(started -> Duration.between(started, Instant.now()).toString()).orElse("unknown");
		String processorTime = process.info().totalCpuDuration().map(Duration::toString).orElse("unknown");
		return "process " + process.pid() + ", parent " + parent + ", running for " + age + ", processor time " +
			processorTime;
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
