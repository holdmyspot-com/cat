package com.holdmyspot.cat.common.installer.cli.internal.test;

import static com.holdmyspot.cat.common.installer.trust.test.ReleaseFixtures.testDirectory;
import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.installer.activation.HarnessCommand;
import com.holdmyspot.cat.common.installer.cli.internal.HarnessProgram;
import com.holdmyspot.cat.common.installer.engine.test.RecordingIntegration;
import com.holdmyspot.cat.common.release.EntryCommand;
import com.holdmyspot.cat.common.runner.policy.ProcessDescription;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.testng.annotations.Test;

/**
 * Tests the warning of a harness program on the search path that is not the recorded one. The Windows lookup is tested
 * with a Windows platform on the file system that runs the test.
 */
public final class HarnessProgramTest
{
	/**
	 * Creates the test.
	 */
	public HarnessProgramTest()
	{
	}

	/**
	 * On Windows the warning names the batch file that {@code Path} and {@code PATHEXT} find, not the POSIX script
	 * beside it, and the recorded batch file that {@code cmd.exe} runs.
	 *
	 * @throws IOException if the programs cannot be written
	 */
	@Test
	public void windowsBatchFileWarns() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(testDirectory("other-program-windows-")).toRealPath();
			Path recorded = batchFile(root.resolve("recorded-tools"));
			Path found = batchFile(root.resolve("user-tools"));

			Optional<String> warning = windowsWarning(root, recorded, found.getParent());

			requireThat(warning.orElse(""), "warning").contains("PATH is " + found + ",").
				contains("CAT uses " + recorded + ",");
		}
	}

	/**
	 * On Windows there is no warning when {@code Path} finds the recorded batch file.
	 *
	 * @throws IOException if the programs cannot be written
	 */
	@Test
	public void windowsRecordedBatchFileWarnsNothing() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(testDirectory("other-program-windows-same-")).toRealPath();
			Path recorded = batchFile(root.resolve("recorded-tools"));

			Optional<String> warning = windowsWarning(root, recorded, recorded.getParent());

			requireThat(warning.isEmpty(), "warningIsEmpty").isTrue();
		}
	}

	/**
	 * When the two programs cannot be compared, the warning says so, names both and says how to change the program that
	 * CAT uses, instead of failing the install.
	 *
	 * @throws IOException if the program or the link cannot be written
	 */
	@Test
	public void uncomparableProgramsWarn() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(testDirectory("other-program-uncompared-")).toRealPath();
			// A link to itself, whose attributes the file system cannot read
			Path looping = root.resolve("looping.cmd");
			Files.createSymbolicLink(looping, looping);
			Path found = batchFile(root.resolve("user-tools"));

			Optional<String> warning = windowsWarning(root, looping, found.getParent());

			EntryCommand entryCommand = new EntryCommand(Platform.WINDOWS_X64, Map.of(), null);
			requireThat(warning.orElse(""), "warning").contains("could not check").contains(found.toString()).
				contains(looping.toString()).contains(" To change the program that CAT uses, delete the policy " +
					root.resolve("policy.json") + " and run the CAT entry command in a terminal, which then records the " +
					"harness-a program that PATH names: " + entryCommand.forHarness("harness-a") + ".");
		}
	}

	/**
	 * When a session runs the installer and its program is another file than the recorded one, the warning names both
	 * and says how to change the recorded one, although the search path names the recorded program.
	 *
	 * @throws IOException if the programs cannot be written
	 */
	@Test
	public void otherSessionProgramWarns() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(testDirectory("session-program-other-")).toRealPath();
			Path recorded = program(root.resolve("recorded-tools/harness-a"));
			Path session = program(root.resolve("session-tools/harness-a"));

			Optional<String> warning = sessionWarning(root, recorded, List.of(process(session)), recorded.getParent());

			EntryCommand entryCommand = new EntryCommand(Platform.LINUX_X64, Map.of(), null);
			requireThat(warning.orElse(""), "warning").contains("This session runs " + session + ",").
				contains("CAT uses " + recorded + ",").contains(" To change the program that CAT uses, delete the " +
					"policy " + root.resolve("policy.json") + " and run the CAT entry command in a terminal, which then " +
					"records the harness-a program that PATH names: " + entryCommand.forHarness("harness-a") + ".");
		}
	}

	/**
	 * When the session runs the recorded program, here through a link, there is no warning, although the search path
	 * names another program.
	 *
	 * @throws IOException if the programs or the link cannot be written
	 */
	@Test
	public void sameSessionProgramGivesNoWarning() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(testDirectory("session-program-same-")).toRealPath();
			Path recorded = program(root.resolve("recorded-tools/harness-a"));
			Path link = Files.createSymbolicLink(root.resolve("link"), recorded);
			Path other = program(root.resolve("other-tools/harness-a"));

			Optional<String> warning = sessionWarning(root, recorded, List.of(process(link)), other.getParent());

			requireThat(warning, "warning").isEmpty();
		}
	}

	/**
	 * A recorded program that npm installed is compared as the native program that it starts: a session that runs that
	 * native program gets no warning, and a session that runs another one is warned.
	 *
	 * @throws IOException if the packages cannot be written
	 */
	@Test
	public void npmProgramIsResolvedBeforeComparison() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(testDirectory("session-program-npm-")).toRealPath();
			Path launcher = npmLauncher(root);
			Path nativeProgram = program(root.resolve("node_modules/@openai/codex-linux-x64/vendor/" +
				"x86_64-unknown-linux-musl/bin/codex"));
			Files.writeString(root.resolve("node_modules/@openai/codex-linux-x64/package.json"),
				"{\"name\": \"@openai/codex\"}");
			Path other = program(root.resolve("other-tools/codex"));

			Optional<String> same = sessionWarning(root, launcher, List.of(process(nativeProgram)), other.getParent());
			Optional<String> different = sessionWarning(root, launcher, List.of(process(other)), other.getParent());

			requireThat(same, "same").isEmpty();
			requireThat(different.orElse(""), "different").contains("This session runs " + other + ",").
				contains("CAT uses " + launcher + ",");
		}
	}

	/**
	 * When the native program that npm's recorded launcher starts is missing, the two programs cannot be compared, and
	 * the warning says so and why.
	 *
	 * @throws IOException if the package cannot be written
	 */
	@Test
	public void missingNativeProgramWarnsOfNoComparison() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(testDirectory("session-program-uncompared-")).toRealPath();
			Path launcher = npmLauncher(root);
			Path session = program(root.resolve("session-tools/codex"));

			Optional<String> warning = sessionWarning(root, launcher, List.of(process(session)), launcher.getParent());

			requireThat(warning.orElse(""), "warning").contains("CAT uses " + launcher + ",").
				contains("could not check whether " + session + ",").
				contains("Missing optional dependency @openai/codex-linux-x64.").
				contains("To change the program that CAT uses,");
		}
	}

	/**
	 * When a session runs the installer but its program cannot be identified, the warning says so, and the program on
	 * the search path is not compared.
	 *
	 * @throws IOException if the programs cannot be written
	 */
	@Test
	public void unidentifiedSessionProgramDoesNotUsePath() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(testDirectory("session-program-unknown-")).toRealPath();
			Path recorded = program(root.resolve("recorded-tools/harness-a"));
			Path other = program(root.resolve("other-tools/harness-a"));
			ProcessDescription unreadable = new ProcessDescription(1, Optional.empty(), Optional.empty(),
				Optional.empty(), Optional.empty());

			Optional<String> warning = sessionWarning(root, recorded, List.of(unreadable), other.getParent());

			requireThat(warning.orElse(""), "warning").contains("CAT uses " + recorded + ",").
				contains("cannot identify the Product harness-a that runs this session").
				doesNotContain(other.toString());
		}
	}

	/**
	 * When no session runs the installer, as when the user runs it in a terminal, the program that the search path
	 * names is compared.
	 *
	 * @throws IOException if the programs cannot be written
	 */
	@Test
	public void terminalInstallComparesSearchPath() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(testDirectory("session-program-terminal-")).toRealPath();
			// The search path holds a folder of this file system, which only the running platform's lookup can read: on
			// Windows, a Linux lookup would split the path at the colon after its drive letter and find nothing
			Platform platform = Platform.current();
			String name = "harness-a";
			if (platform.isWindows())
				name += ".cmd";
			Path recorded = program(root.resolve("recorded-tools").resolve(name));
			Path other = program(root.resolve("other-tools").resolve(name));

			Optional<String> warning = warning(platform, root, recorded, List.of(), other.getParent());

			requireThat(warning.orElse(""), "warning").
				contains("The first harness-a on the installer's PATH is " + other + ",");
		}
	}

	/**
	 * Writes an executable program.
	 *
	 * @param file the program's file
	 * @return the file
	 * @throws IOException if the file cannot be written
	 */
	private static Path program(Path file) throws IOException
	{
		Files.createDirectories(file.getParent());
		Files.writeString(file, "#!/bin/sh\n");
		if (!file.toFile().setExecutable(true))
			throw new IOException("Cannot make " + file + " executable");
		return file;
	}

	/**
	 * Writes Codex's npm package, without the package of the platform's native program, and the link that npm puts on
	 * the search path.
	 *
	 * @param root the folder that holds the packages
	 * @return the link
	 * @throws IOException if the package or the link cannot be written
	 */
	private static Path npmLauncher(Path root) throws IOException
	{
		Path codex = root.resolve("node_modules/@openai/codex");
		Path script = program(codex.resolve("bin/codex.js"));
		Files.writeString(codex.resolve("package.json"), "{\"name\": \"@openai/codex\"}");
		Path bin = Files.createDirectories(root.resolve("bin"));
		return Files.createSymbolicLink(bin.resolve("codex"), script);
	}

	/**
	 * Returns a parent process that runs a program.
	 *
	 * @param program the program
	 * @return the process
	 */
	private static ProcessDescription process(Path program)
	{
		return new ProcessDescription(1, Optional.empty(), Optional.of(program.toString()), Optional.empty(),
			Optional.empty());
	}

	/**
	 * Returns the warning of a Linux install.
	 *
	 * @param root      the test directory
	 * @param recorded  the recorded program
	 * @param ancestors the processes that run the installer
	 * @param folder    the folder that the search path names
	 * @return the warning, or empty for none
	 */
	private static Optional<String> sessionWarning(Path root, Path recorded, List<ProcessDescription> ancestors,
		Path folder)
	{
		return warning(Platform.LINUX_X64, root, recorded, ancestors, folder);
	}

	/**
	 * Returns the warning of an install that recorded a program which it runs without a command prefix.
	 *
	 * @param platform  the platform that the installer runs on
	 * @param root      the test directory
	 * @param recorded  the recorded program
	 * @param ancestors the processes that run the installer
	 * @param folder    the folder that the search path names
	 * @return the warning, or empty for none
	 */
	private static Optional<String> warning(Platform platform, Path root, Path recorded,
		List<ProcessDescription> ancestors, Path folder)
	{
		return HarnessProgram.otherProgramWarning(new HarnessCommand(List.of(recorded.toString()), Map.of()),
			platform, root.resolve("policy.json"), new RecordingIntegration().warningOfOtherProgram(), ancestors,
			Map.of("PATH", folder.toString()), new EntryCommand(platform, Map.of(), null));
	}

	/**
	 * Writes a harness program as npm installs one on Windows: a batch file and a POSIX script.
	 *
	 * @param directory the folder to write them into
	 * @return the batch file
	 * @throws IOException if the files cannot be written
	 */
	private static Path batchFile(Path directory) throws IOException
	{
		Files.createDirectories(directory);
		Files.writeString(directory.resolve("harness-a"), "#!/bin/sh\n");
		return Files.writeString(directory.resolve("harness-a.cmd"), "@echo off\r\n");
	}

	/**
	 * Returns the warning of a Windows install that recorded a batch file.
	 *
	 * @param root     the test directory
	 * @param recorded the recorded batch file
	 * @param folder   the folder that the search path names
	 * @return the warning, or empty for none
	 */
	private static Optional<String> windowsWarning(Path root, Path recorded, Path folder)
	{
		HarnessCommand command = new HarnessCommand(List.of(root.resolve("cmd.exe").toString(), "/d", "/s", "/c",
			recorded.toString()), Map.of());
		return HarnessProgram.otherProgramWarning(command, Platform.WINDOWS_X64, root.resolve("policy.json"),
			new RecordingIntegration().warningOfOtherProgram(), List.of(),
			Map.of("Path", folder.toString(), "PATHEXT", ".COM;.EXE;.BAT;.CMD"),
			new EntryCommand(Platform.WINDOWS_X64, Map.of(), null));
	}
}
