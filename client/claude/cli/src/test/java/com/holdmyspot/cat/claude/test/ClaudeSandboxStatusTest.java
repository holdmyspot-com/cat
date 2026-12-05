package com.holdmyspot.cat.claude.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.claude.ClaudePathCheck;
import com.holdmyspot.cat.claude.installer.ClaudeWriteGrants;
import com.holdmyspot.cat.claude.policy.ClaudeSession;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.WritabilityProbe;
import com.holdmyspot.cat.common.WritabilityProbe.Result;
import com.holdmyspot.cat.common.WritablePathEntries;
import com.holdmyspot.cat.common.runner.policy.HarnessProcesses;
import com.holdmyspot.cat.common.runner.policy.ProcessDescription;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.testng.annotations.Test;

/**
 * Verifies the report that a Claude Code session's request server gives the {@code sandbox-status} skill.
 */
public final class ClaudeSandboxStatusTest
{
	/**
	 * The identifier of the session's Claude Code process.
	 */
	private static final long PROCESS_ID = 4242;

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
	 * A session whose settings turn the sandbox off, but whose process's starting environment the system does not
	 * report, may have a sandbox that a relaunch hold keeps on: the folders that the settings let that sandbox write
	 * are checked rather than passed over.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void unreportedEnvironmentChecksGrants() throws IOException
	{
		// Requirement: R-I60, R-I112
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			Path bin = Files.createDirectories(fixture.root.resolve("bin"));
			fixture.settings("{\"sandbox\":{\"enabled\":false,\"filesystem\":{\"allowWrite\":[" +
				json(bin.toString()) + "]}}}");
			fixture.startingEnvironment = null;

			String report = fixture.report(Platform.MACOS_ARM64, bin);

			requireThat(report, "report").contains("- " + bin + ": ").doesNotContain("no sandbox in effect");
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
	 * turn it on, or an environment that the system does not report and that may hold a relaunch hold, leave its
	 * folders unknown, because CAT cannot read Claude Code's Windows sandbox: the report says which, names no folder
	 * and runs no test.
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

			fixture.settings("{\"sandbox\":{\"enabled\":false,\"filesystem\":{\"allowWrite\":[" +
				json(bin.toString()) + "]}}}");
			fixture.startingEnvironment = null;

			String unreported = fixture.report(Platform.WINDOWS_X64, bin);

			requireThat(fixture.claudes, "claudes").isEmpty();
			requireThat(off, "off").contains("leave its sandbox off").doesNotContain(bin.toString()).
				contains(WritablePathEntries.COVERAGE);
			requireThat(on, "on").contains("Windows sandbox may be on").doesNotContain(bin.toString()).
				contains(WritablePathEntries.COVERAGE);
			// A relaunch hold that the system does not report may keep the sandbox on
			requireThat(unreported, "unreported").contains("Windows sandbox may be on").
				doesNotContain(bin.toString());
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
		 * The environment that the session's process started with, or {@code null} if the system does not report it.
		 */
		private Map<String, String> startingEnvironment = Map.of();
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
			ClaudeSession session = ClaudeSession.of(Map.of(), PROCESS_ID, project, configuration, home, "user");
			HarnessProcesses processes = new HarnessProcesses()
			{
				@Override
				public Optional<ProcessDescription> find(long processId)
				{
					if (!running || processId != PROCESS_ID)
						return Optional.empty();
					return Optional.of(new ProcessDescription(processId, Optional.empty(),
						Optional.of(claude.toString()), Optional.of("claude"), Optional.of(arguments)));
				}

				@Override
				public Optional<Map<String, String>> startingEnvironment(long processId, Set<String> names)
				{
					if (!running || processId != PROCESS_ID || startingEnvironment == null)
						return Optional.empty();
					Map<String, String> variables = new HashMap<>(startingEnvironment);
					variables.keySet().retainAll(names);
					return Optional.of(variables);
				}
			};
			return ClaudePathCheck.report(environment, session, processes, platform, (program, launch, directory) ->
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
