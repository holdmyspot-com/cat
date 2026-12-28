package com.holdmyspot.cat.claude.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.claude.ClaudePathCheck;
import com.holdmyspot.cat.claude.installer.ClaudeWriteGrants;
import com.holdmyspot.cat.claude.policy.ClaudeSession;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.SessionDirectory;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.WritabilityProbe;
import com.holdmyspot.cat.common.WritabilityProbe.Result;
import com.holdmyspot.cat.common.WritablePathEntries;
import com.holdmyspot.cat.common.facts.HarnessRelease;
import com.holdmyspot.cat.common.runner.launcher.CommandProbe;
import com.holdmyspot.cat.common.runner.policy.HarnessProcesses;
import com.holdmyspot.cat.common.runner.policy.ProcessDescription;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.testng.annotations.Test;

/**
 * Verifies the report that a Claude Code session's request server gives the {@code sandbox-status} command.
 */
public final class ClaudeSandboxStatusTest
{
	/**
	 * The identifier of the session's Claude Code process.
	 */
	private static final long PROCESS_ID = 4242;
	/**
	 * The identifier of the session.
	 */
	private static final String SESSION_ID = "0b6f0a52-2d1c-4a8e-9b5a-7c3d2e1f4a6b";

	/**
	 * Creates the test.
	 */
	public ClaudeSandboxStatusTest()
	{
	}

	/**
	 * A folder that the settings grant for certain is writable without a test; a folder that only a pattern may grant
	 * is tested in the session's sandbox, with the session's program, command line and project, and is reported as
	 * settled by the test; a folder that no setting grants is not writable.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void testsUncertainFolderWithLaunch() throws IOException
	{
		// Requirement: R-I60, R-I58, R-I59
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			Path certain = Files.createDirectories(fixture.root.resolve("certain"));
			Path tools = Files.createDirectories(fixture.root.resolve("tools"));
			Path certainBin = Files.createDirectories(certain.resolve("bin"));
			Path toolsBin = Files.createDirectories(tools.resolve("bin"));
			Path plain = Files.createDirectories(fixture.root.resolve("plain"));
			Path added = Files.createDirectories(fixture.root.resolve("added"));
			fixture.settings("{\"sandbox\":{\"enabled\":true,\"filesystem\":{\"allowWrite\":[" + json(certain.toString()) +
				"," + json(tools + File.separator + "b*") + "]}}}");
			fixture.arguments = List.of("--add-dir", added.toString());
			fixture.answer = Result.Created.INSTANCE;
			// The test runs the program only where CAT can read the policy that says who may write it
			fixture.installClaude();
			fixture.start = Optional.of("start");
			fixture.written = false;

			String report = fixture.report(Platform.MACOS_ARM64, certainBin, toolsBin, plain);

			requireThat(fixture.tested, "tested").isEqualTo(List.of(List.of(toolsBin)));
			requireThat(fixture.claudes, "claudes").isEqualTo(List.of(fixture.claude));
			requireThat(fixture.launches.getFirst().addDirectories(), "addDirectories").isEqualTo(List.of(added.toString()));
			requireThat(fixture.projects, "projects").isEqualTo(List.of(fixture.project));
			requireThat(report, "report").contains("- " + certainBin + ": writable, granted by").
				contains("- " + toolsBin + ": writable, granted by").
				contains("the write test created a file there").
				contains("- " + plain + ": not writable: no sandbox setting").
				contains(WritablePathEntries.COVERAGE);
		}
	}

	/**
	 * When the path of the session's program is a link to a file that the session's commands may not write, the write
	 * test runs that file and not the link, so that a link that changes after CAT checked it cannot lead the test to
	 * another file.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void runsFileThatClaudeLinkLeadsTo() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			Path toolsBin = Files.createDirectories(fixture.root.resolve("tools").resolve("bin"));
			fixture.settings("{\"sandbox\":{\"enabled\":true,\"filesystem\":{\"allowWrite\":[" +
				json(fixture.root.resolve("tools") + File.separator + "b*") + "]}}}");
			fixture.installClaude();
			Path installed = Files.move(fixture.claude,
				Files.createDirectories(fixture.root.resolve("installed")).resolve("claude"));
			Files.createSymbolicLink(fixture.claude, installed);
			fixture.start = Optional.of("start");
			fixture.written = false;
			fixture.answer = Result.Created.INSTANCE;

			// The pattern leaves the folder uncertain on macOS, so only a write test can settle it
			fixture.report(Platform.MACOS_ARM64, toolsBin);

			requireThat(fixture.claudes, "claudes").isEqualTo(List.of(installed));
		}
	}

	/**
	 * The request server runs the write test's {@code claude} outside the session's sandbox, so it does not start a
	 * program that the session's commands may write: no test runs, and the report names the program and says why.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void runsNoTestWithWritableClaude() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			Path toolsBin = Files.createDirectories(fixture.root.resolve("tools").resolve("bin"));
			fixture.settings("{\"sandbox\":{\"enabled\":true,\"filesystem\":{\"allowWrite\":[" +
				json(fixture.claude.toString()) + "," + json(fixture.root.resolve("tools") + File.separator + "b*") + "]}}}");
			fixture.installClaude();
			fixture.start = Optional.of("start");
			fixture.written = false;
			fixture.answer = Result.Created.INSTANCE;

			// The pattern leaves the folder uncertain on macOS, so only a write test can settle it
			String report = fixture.report(Platform.MACOS_ARM64, toolsBin);

			requireThat(fixture.claudes, "claudes").isEqualTo(List.of());
			requireThat(report, "report").
				contains("CAT does not run claude with the program " + fixture.claude + ", because ");
		}
	}

	/**
	 * A session whose settings turn the sandbox off has no grant to check: the report names no folder, and no test
	 * runs.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void sessionWithoutSandboxRunsNoTest() throws IOException
	{
		// Requirement: R-I60, R-I59
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			Path bin = Files.createDirectories(fixture.root.resolve("bin"));
			fixture.settings("{\"sandbox\":{\"enabled\":false}}");

			String report = fixture.report(Platform.MACOS_ARM64, bin);

			requireThat(fixture.tested, "tested").isEmpty();
			requireThat(fixture.claudes, "claudes").isEmpty();
			requireThat(report, "report").doesNotContain(bin.toString()).contains("no sandbox in effect").
				contains(WritablePathEntries.COVERAGE);
		}
	}

	/**
	 * When CAT cannot read the session's command line, the uncertain folder stays "may be writable" and names the
	 * cause, and no test starts, because the test would not run the way the session was started.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void unreadableLaunchLeavesFolderUntested() throws IOException
	{
		// Requirement: R-I60, R-I58
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			Path tools = Files.createDirectories(fixture.root.resolve("tools"));
			Path toolsBin = Files.createDirectories(tools.resolve("bin"));
			fixture.settings("{\"sandbox\":{\"enabled\":true,\"filesystem\":{\"allowWrite\":[" +
				json(tools + File.separator + "b*") + "]}}}");
			fixture.running = false;

			String report = fixture.report(Platform.MACOS_ARM64, toolsBin);

			requireThat(fixture.claudes, "claudes").isEmpty();
			requireThat(report, "report").contains("- " + toolsBin + ": may be writable, because").
				contains("could not test: CAT could not read the session's command line").
				contains(String.valueOf(PROCESS_ID));
		}
	}

	/**
	 * On native Windows, settings that leave Claude Code's sandbox off give commands no sandbox, and settings that may
	 * turn it on leave its folders unknown, because CAT cannot read Claude Code's Windows sandbox: the report says
	 * which, names no folder and runs no test.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void nativeWindowsRunsNoTest() throws IOException
	{
		// Requirement: R-I60, R-I58, R-I112
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			Path bin = Files.createDirectories(fixture.root.resolve("bin"));
			fixture.settings("{\"sandbox\":{\"enabled\":false,\"filesystem\":{\"allowWrite\":[" +
				json(bin.toString()) + "]}}}");

			String off = fixture.report(Platform.WINDOWS_X64, bin);

			fixture.settings("{\"sandbox\":{\"enabled\":true,\"filesystem\":{\"allowWrite\":[" +
				json(bin.toString()) + "]}}}");

			String on = fixture.report(Platform.WINDOWS_X64, bin);

			requireThat(fixture.claudes, "claudes").isEmpty();
			requireThat(off, "off").contains("leave its sandbox off").doesNotContain(bin.toString()).
				contains(WritablePathEntries.COVERAGE);
			requireThat(on, "on").contains("Windows sandbox may be on").doesNotContain(bin.toString()).
				contains(WritablePathEntries.COVERAGE);
		}
	}

	/**
	 * A sandbox-status command that could not write its probe file runs in Claude Code's sandbox, so the report checks
	 * each folder against the sandbox's grants even where the settings turn the sandbox off, as a self-relaunch can hold
	 * it on.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void deniedProbeChecksFoldersDespiteSettings() throws IOException
	{
		// Requirement: R-I114
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			Path granted = Files.createDirectories(fixture.root.resolve("granted"));
			Path plain = Files.createDirectories(fixture.root.resolve("plain"));
			fixture.settings("{\"sandbox\":{\"enabled\":false,\"filesystem\":{\"allowWrite\":[" +
				json(granted.toString()) + "]}}}");
			fixture.start = Optional.of("start");
			fixture.written = false;

			String report = fixture.report(Platform.LINUX_X64, granted, plain);

			requireThat(report, "report").contains("- " + granted + ": writable, granted by").
				contains("- " + plain + ": not writable: no sandbox setting").
				doesNotContain("no sandbox in effect").contains(WritablePathEntries.COVERAGE);
		}
	}

	/**
	 * A sandbox-status command that wrote its probe file, in a folder that the session's sandbox would deny it, runs
	 * without a sandbox, so the report names no folder even where the settings turn the sandbox on.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void writtenProbeReportsNoSandbox() throws IOException
	{
		// Requirement: R-I114
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			Path granted = Files.createDirectories(fixture.root.resolve("granted"));
			fixture.settings("{\"sandbox\":{\"enabled\":true,\"filesystem\":{\"allowWrite\":[" +
				json(granted.toString()) + "]}}}");
			fixture.start = Optional.of("start");

			String report = fixture.report(Platform.LINUX_X64, granted);

			requireThat(fixture.claudes, "claudes").isEmpty();
			requireThat(report, "report").contains("ran without a sandbox").doesNotContain(granted.toString()).
				contains(WritablePathEntries.COVERAGE);
		}
	}

	/**
	 * A written probe file proves nothing where the session's sandbox would let commands write the probe's folder, as
	 * settings that lift the sandbox's file restrictions do, so the settings decide and the report checks the folders.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void probeFolderGrantLeavesStatusToSettings() throws IOException
	{
		// Requirement: R-I115
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			Path bin = Files.createDirectories(fixture.root.resolve("bin"));
			fixture.settings("{\"sandbox\":{\"enabled\":true,\"filesystem\":{\"disabled\":true}}}");
			fixture.start = Optional.of("start");

			String report = fixture.report(Platform.LINUX_X64, bin);

			requireThat(report, "report").doesNotContain("ran without a sandbox").contains(bin.toString()).
				contains(WritablePathEntries.COVERAGE);
		}
	}

	/**
	 * A written probe file proves nothing where the probe's folder is reached through a link that the session's commands
	 * can replace, although the link leads to a folder that they cannot write, so the settings decide and the report
	 * checks the folders.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void probeFolderLinkLeavesStatusToSettings() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			Path bin = Files.createDirectories(fixture.root.resolve("bin"));
			// The configuration folder, which holds the probe's folder, is a link in the home folder, as where it is kept
			// with the user's other dotfiles. The user has no settings file in it, whose own check would see the link
			Files.delete(fixture.configuration);
			Files.createSymbolicLink(fixture.configuration,
				Files.createDirectory(fixture.root.resolve("claude-configuration")));
			Files.writeString(Files.createDirectories(fixture.project.resolve(".claude")).resolve("settings.json"),
				"{\"sandbox\":{\"enabled\":true,\"filesystem\":{\"allowWrite\":[" + json(fixture.home.toString()) + "," +
					json(bin.toString()) + "]}}}");
			fixture.start = Optional.of("start");

			String report = fixture.report(Platform.LINUX_X64, bin);

			requireThat(report, "report").doesNotContain("ran without a sandbox").contains(bin.toString());
		}
	}

	/**
	 * A written probe file proves nothing where CAT cannot read all of a list that grants writes, in a session of a
	 * version that it has not scanned, because the sandbox may let commands write the probe's folder, so the settings
	 * decide and the report checks the folders.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void unreadableGrantLeavesStatusToSettings() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			Path granted = Files.createDirectories(fixture.root.resolve("granted"));
			fixture.settings("{\"sandbox\":{\"enabled\":true,\"filesystem\":{\"allowWrite\":[" +
				json(granted.toString()) + "]}}}");
			Path projectSettings = Files.createDirectories(fixture.project.resolve(".claude"));
			Files.writeString(projectSettings.resolve("settings.json"),
				"{\"sandbox\":{\"filesystem\":{\"allowWrite\":[{\"folder\":" + json(fixture.root.toString()) + "}]}}}");
			fixture.version = HarnessRelease.of("2.1.358");
			fixture.start = Optional.of("start");

			String report = fixture.report(Platform.LINUX_X64, granted);

			requireThat(report, "report").doesNotContain("ran without a sandbox").
				contains("- " + granted + ": writable, granted by").contains(WritablePathEntries.COVERAGE);
		}
	}

	/**
	 * On native Windows the probe alone decides: a denied write reports Claude Code's Windows sandbox on, whose folders
	 * CAT cannot read, even where the settings turn it off, and a written file reports no sandbox even where they turn
	 * it on. Neither names a folder or runs a test.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void nativeWindowsReportsProbe() throws IOException
	{
		// Requirement: R-I114
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			Path bin = Files.createDirectories(fixture.root.resolve("bin"));
			fixture.start = Optional.of("start");
			fixture.settings("{\"sandbox\":{\"enabled\":false}}");
			fixture.written = false;

			String on = fixture.report(Platform.WINDOWS_X64, bin);

			fixture.settings("{\"sandbox\":{\"enabled\":true}}");
			fixture.written = true;

			String off = fixture.report(Platform.WINDOWS_X64, bin);

			requireThat(fixture.claudes, "claudes").isEmpty();
			requireThat(on, "on").contains("Windows sandbox confines").doesNotContain(bin.toString()).
				contains(WritablePathEntries.COVERAGE);
			requireThat(off, "off").contains("ran without a sandbox").doesNotContain(bin.toString()).
				contains(WritablePathEntries.COVERAGE);
		}
	}

	/**
	 * A session of a version of Claude Code that CAT has not scanned, with an option that the facts it used do not
	 * list, is checked, and the report names the version, the scanned range, the version whose facts it used and the
	 * option.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void unscannedVersionIsNamed() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			Path granted = Files.createDirectories(fixture.root.resolve("granted"));
			fixture.settings("{\"sandbox\":{\"enabled\":true,\"filesystem\":{\"allowWrite\":[" +
				json(granted.toString()) + "]}}}");
			fixture.arguments = List.of("--bg-spare");
			fixture.version = HarnessRelease.of("2.1.358");
			fixture.start = Optional.of("start");
			// The probe could not write its file, so a sandbox confines the session's commands
			fixture.written = false;

			String report = fixture.report(Platform.LINUX_X64, granted);

			requireThat(report, "report").contains("- " + granted + ": writable, granted by").
				contains("CAT has not scanned Claude Code 2.1.358, only Claude Code 2.1.318 to 2.1.337").
				contains("the facts of 2.1.337").contains("--bg-spare").doesNotContain("CAT could not read");
		}
	}

	/**
	 * The report of a session whose version CAT cannot tell says so, and that of a session of a scanned version says
	 * nothing about its version.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void unknownVersionIsNamed() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			Path bin = Files.createDirectories(fixture.root.resolve("bin"));
			fixture.settings("{\"sandbox\":{\"enabled\":true}}");

			String unknown = fixture.report(Platform.LINUX_X64, bin);

			fixture.version = HarnessRelease.of("2.1.337");

			String scanned = fixture.report(Platform.LINUX_X64, bin);

			requireThat(unknown, "unknown").contains("CAT cannot tell which version of Claude Code runs this session");
			requireThat(scanned, "scanned").doesNotContain("version of Claude Code").doesNotContain("scanned");
		}
	}

	/**
	 * A settings file that CAT cannot read is named in the report, which says that other folders may be writable or
	 * that it could not check the folders.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void unreadableSettingsAreNamed() throws IOException
	{
		// Requirement: R-I60
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			Path bin = Files.createDirectories(fixture.root.resolve("bin"));
			fixture.settings("{\"sandbox\":");

			String report = fixture.report(Platform.MACOS_ARM64, bin);

			requireThat(report, "report").contains(fixture.configuration.resolve("settings.json").toString()).
				contains(WritablePathEntries.COVERAGE);
		}
	}

	/**
	 * Returns a string as a JSON string.
	 *
	 * @param text the text
	 * @return the JSON string, with its quotes
	 */
	private static String json(String text)
	{
		return "\"" + text.replace("\\", "\\\\") + "\"";
	}

	/**
	 * A Claude Code session with a user home, a project, and a write test that records how it was started.
	 */
	private static final class Fixture
	{
		private final Path root;
		private final Path home;
		private final Path configuration;
		private final Path project;
		private final Path claude;
		private List<String> arguments = List.of();
		private boolean running = true;
		/**
		 * The version of Claude Code that runs the session, or null if CAT cannot tell it.
		 */
		private HarnessRelease version;
		/**
		 * The start of the session's Claude Code process, or empty if the system does not report it, which keeps CAT
		 * from reading the session's policy.
		 */
		private Optional<String> start = Optional.empty();
		/**
		 * {@code true} if the sandbox-status command wrote its probe file.
		 */
		private boolean written = true;
		private Result answer = new Result.CouldNotRun("no answer was set");
		private final List<List<Path>> tested = new ArrayList<>();
		private final List<Path> claudes = new ArrayList<>();
		private final List<ClaudeWriteGrants.Launch> launches = new ArrayList<>();
		private final List<Path> projects = new ArrayList<>();

		/**
		 * Creates the fixture.
		 *
		 * @param cleanup removes the fixture's folders
		 * @throws IOException if the folders cannot be created
		 */
		private Fixture(TemporaryDirectories cleanup) throws IOException
		{
			this.root = cleanup.add(Files.createTempDirectory("claude-sandbox-status-")).toRealPath();
			this.home = Files.createDirectories(root.resolve("home"));
			this.configuration = Files.createDirectories(home.resolve(".claude"));
			this.project = Files.createDirectories(root.resolve("project"));
			this.claude = root.resolve("claude");
		}

		/**
		 * Writes a stand-in for the program of the session's Claude Code process. No test runs it.
		 *
		 * @throws IOException if the file cannot be written
		 */
		private void installClaude() throws IOException
		{
			// The zero byte makes the file read as a native program rather than a script that starts another one
			Files.writeString(claude, "native\0");
			requireThat(claude.toFile().setExecutable(true), "executable").isTrue();
		}

		/**
		 * Writes the user's settings.
		 *
		 * @param text the settings
		 * @throws IOException if the file cannot be written
		 */
		private void settings(String text) throws IOException
		{
			Files.writeString(configuration.resolve("settings.json"), text);
		}

		/**
		 * Returns the report of the session.
		 *
		 * @param platform the platform that runs the session
		 * @param folders  the folders of {@code PATH}
		 * @return the report
		 */
		private String report(Platform platform, Path... folders)
		{
			List<String> entries = new ArrayList<>();
			for (Path folder : folders)
				entries.add(folder.toString());
			Map<String, String> environment = Map.of("PATH", String.join(File.pathSeparator, entries));
			ClaudeSession session = ClaudeSession.of(Map.of(), PROCESS_ID, version, project, configuration, home, "user");
			HarnessProcesses processes = processId ->
			{
				if (!running || processId != PROCESS_ID)
					return Optional.empty();
				return Optional.of(new ProcessDescription(processId, start, Optional.of(claude.toString()),
					Optional.of("claude"), Optional.of(arguments)));
			};
			CommandProbe probe = new CommandProbe(SessionDirectory.sandboxProbes(configuration, SESSION_ID), written);
			return ClaudePathCheck.report(environment, session, processes, platform, probe,
				(program, launch, directory) ->
				{
					claudes.add(program);
					launches.add(launch);
					projects.add(directory);
					return probe();
				});
		}

		/**
		 * Returns a write test that records the folders that it is asked about and gives each the fixture's answer.
		 *
		 * @return the test
		 */
		private WritabilityProbe probe()
		{
			return folders ->
			{
				tested.add(List.copyOf(folders));
				Map<Path, Result> answers = new LinkedHashMap<>();
				for (Path folder : folders)
					answers.put(folder, answer);
				return answers;
			};
		}
	}
}
