package com.holdmyspot.cat.common.installer.cli.internal.test;

import static com.holdmyspot.cat.common.installer.trust.test.ReleaseFixtures.testDirectory;
import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.installer.activation.HarnessCommand;
import com.holdmyspot.cat.common.installer.cli.internal.HarnessProgram;
import com.holdmyspot.cat.common.installer.engine.test.RecordingIntegration;
import com.holdmyspot.cat.common.release.EntryCommand;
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
			new RecordingIntegration().warningOfOtherProgram(),
			Map.of("Path", folder.toString(), "PATHEXT", ".COM;.EXE;.BAT;.CMD"),
			new EntryCommand(Platform.WINDOWS_X64, Map.of(), null));
	}
}
