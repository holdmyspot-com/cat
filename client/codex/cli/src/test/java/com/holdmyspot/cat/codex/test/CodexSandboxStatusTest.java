package com.holdmyspot.cat.codex.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.codex.CodexPathCheck;
import com.holdmyspot.cat.codex.policy.test.CodexParentSession;
import com.holdmyspot.cat.codex.runner.CodexWriteTest;
import com.holdmyspot.cat.codex.runner.CodexWriteTest.Selection;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.WritabilityProbe;
import com.holdmyspot.cat.common.WritabilityProbe.Result;
import com.holdmyspot.cat.common.WritablePathEntries;
import com.holdmyspot.cat.common.fakes.test.TestJvmScope;
import com.holdmyspot.cat.common.runner.launcher.CommandProbe;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;

/**
 * Verifies the report that a Codex session's request server gives the {@code sandbox-status} command.
 */
public final class CodexSandboxStatusTest
{
	/**
	 * The program of the Codex process of {@link CodexParentSession}.
	 */
	private static final Path CODEX = CodexParentSession.CODEX_PROGRAM;

	/**
	 * Creates the test.
	 */
	public CodexSandboxStatusTest()
	{
	}

	/**
	 * A folder that a permissions profile may grant is tested with {@code codex sandbox}, which the test starts with
	 * the session's program, permissions profile, working directory, overrides and configuration profile, and the
	 * report says that the test settled it; a folder that no setting grants is not writable.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void testsUncertainFolderWithProfile() throws IOException
	{
		// Requirement: R-I60, R-I57, R-I59
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			CodexParentSession session = new CodexParentSession(cleanup.add(Files.createTempDirectory(
				"codex-sandbox-status-")));
			Path tools = session.folder("other/tools");
			Path toolsBin = Files.createDirectories(tools.resolve("bin"));
			Path plain = Files.createDirectories(session.folder("other/plain").resolve("bin"));
			session.write("home/.codex/config.toml", """
				default_permissions = "p"
				[permissions.p]
				extends = ":workspace"
				[permissions.p.filesystem]
				%s = "write"
				[profiles.dev]
				model = "o3"
				""".formatted(CodexParentSession.toml(tools)));
			Recorder recorder = new Recorder(Result.Created.INSTANCE);

			String report = session.sandboxStatus(toolsBin + File.pathSeparator + plain, recorder, "-p", "dev", "-c",
				"model=\"o4\"", "exec", "task");

			requireThat(recorder.programs, "programs").isEqualTo(List.of(CODEX));
			requireThat(recorder.tested, "tested").isEqualTo(List.of(List.of(toolsBin)));
			CodexWriteTest.Session replayed = recorder.sessions.getFirst();
			requireThat(replayed.selection(), "selection").isEqualTo(new Selection.Profile("p"));
			requireThat(replayed.workingDirectory(), "workingDirectory").isEqualTo(session.project());
			requireThat(replayed.overrides(), "overrides").isEqualTo(List.of("model=\"o4\""));
			requireThat(replayed.configProfile(), "configProfile").isEqualTo(Optional.of("dev"));
			requireThat(report, "report").contains("- " + toolsBin + ": writable, granted by").
				contains("the write test created a file there").
				contains("- " + plain + ": not writable: no sandbox setting").
				contains(WritablePathEntries.COVERAGE);
		}
	}

	/**
	 * A session whose sandbox lets its commands write the Codex program that runs it gets no write test, which would
	 * start that program outside the sandbox: its uncertain folder stays "may be writable" and the report says why.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void writableProgramRunsNoTest() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			CodexParentSession session = new CodexParentSession(cleanup.add(Files.createTempDirectory(
				"codex-sandbox-status-")));
			Path tools = session.folder("other/tools");
			Path toolsBin = Files.createDirectories(tools.resolve("bin"));
			Path install = CodexParentSession.CODEX_PROGRAM.getParent();
			session.write("home/.codex/config.toml", """
				default_permissions = "p"
				[permissions.p]
				extends = ":workspace"
				[permissions.p.filesystem]
				%s = "write"
				%s = "write"
				[profiles.dev]
				model = "o3"
				""".formatted(CodexParentSession.toml(tools), CodexParentSession.toml(install)));
			Recorder recorder = new Recorder(Result.Created.INSTANCE);

			String report = session.sandboxStatus(toolsBin.toString(), recorder, "-p", "dev", "exec", "task");

			requireThat(recorder.programs, "programs").isEmpty();
			requireThat(report, "report").contains("- " + toolsBin + ": may be writable, because").
				contains("; could not test: CAT does not run codex sandbox").
				contains("lets its commands write " + CodexParentSession.CODEX_PROGRAM);
		}
	}

	/**
	 * A session that selects its sandbox with the legacy {@code sandbox_mode} is not tested, because
	 * {@code codex sandbox} applies only a permissions profile: its uncertain folder stays "may be writable" and the
	 * report names the setting.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void legacySessionNamesSetting() throws IOException
	{
		// Requirement: R-I60, R-I57
		try (TestJvmScope scope = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			CodexParentSession session = new CodexParentSession(cleanup.add(Files.createTempDirectory(
				scope.temporaryDirectory(), "codex-sandbox-status-")));
			Path tools = session.folder("other/tools");
			Path toolsBin = Files.createDirectories(tools.resolve("bin"));
			// Layers that disagree on the sandbox mode leave the configured root uncertain
			session.write("home/.codex/config.toml", """
				sandbox_mode = "read-only"
				[profiles.dev]
				sandbox_mode = "workspace-write"
				[sandbox_workspace_write]
				writable_roots = [%s]
				""".formatted(CodexParentSession.toml(tools)));
			Path missing = cleanup.add(Files.createTempDirectory(scope.temporaryDirectory(), "codex-missing-"));
			List<CodexWriteTest.Session> sessions = new ArrayList<>();
			CodexPathCheck.Tester tester = (program, replayed) ->
			{
				sessions.add(replayed);
				return new CodexWriteTest(scope, missing.resolve("codex"), missing.resolve("write-probe"), replayed,
					Map.of(), Duration.ofSeconds(5));
			};

			String report = session.sandboxStatus(toolsBin.toString(), tester, "exec", "task");

			requireThat(sessions.getFirst().selection(), "selection").isEqualTo(new Selection.Legacy("sandbox_mode"));
			requireThat(report, "report").contains("- " + toolsBin + ": may be writable, because").
				contains("; could not test: the session selects its sandbox with " +
					"sandbox_mode, not with a permissions profile");
		}
	}

	/**
	 * The report of a session of a version that CAT has not scanned ends with the notice that names the version and the
	 * option that no fact covers, and the report of a session of the scanned version has no such notice.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void reportOfUnscannedVersionEndsWithNotice() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			CodexParentSession session = new CodexParentSession(cleanup.add(Files.createTempDirectory(
				"codex-sandbox-status-")));
			Path bin = session.folder("other/bin");
			CodexPathCheck.Tester tester = (program, replayed) ->
			{
				throw new AssertionError("No folder of this session is uncertain");
			};

			String scanned = session.sandboxStatus(bin.toString(), tester, "exec", "task");
			session.runs(CodexParentSession.codexReporting("0.172.0"));
			String unscanned = session.sandboxStatus(bin.toString(), tester, "--mystery-option", "exec", "task");

			requireThat(scanned, "scanned").doesNotContain("CAT has not scanned");
			requireThat(unscanned, "unscanned").contains("CAT has not scanned Codex 0.172.0").
				contains("--mystery-option");
		}
	}

	/**
	 * A session whose configuration names no sandbox has no grant to check: the report names no folder, and no test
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
			CodexParentSession session = new CodexParentSession(cleanup.add(Files.createTempDirectory(
				"codex-sandbox-status-")));
			Path bin = Files.createDirectories(session.folder("other/tools").resolve("bin"));
			session.write("home/.codex/config.toml", "sandbox_mode = \"danger-full-access\"\n");
			Recorder recorder = new Recorder(Result.Created.INSTANCE);

			String report = session.sandboxStatus(bin.toString(), recorder, "exec", "task");

			requireThat(recorder.programs, "programs").isEmpty();
			requireThat(report, "report").doesNotContain(bin.toString()).contains("no sandbox in effect").
				contains(WritablePathEntries.COVERAGE);
		}
	}

	/**
	 * On native Windows the report ends with the recommendation of Codex's {@code mxc} sandbox implementation when
	 * CAT cannot tell that Codex applies it to the session.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void nativeWindowsRecommendsMxc() throws IOException
	{
		// Requirement: R-I60
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			CodexParentSession session = new CodexParentSession(cleanup.add(Files.createTempDirectory(
				"codex-sandbox-status-")));
			session.onWindows((key, name) -> Optional.empty());
			Path bin = Files.createDirectories(session.folder("other/tools").resolve("bin"));
			session.write("home/.codex/config.toml", "sandbox_mode = \"workspace-write\"\n");
			Recorder recorder = new Recorder(Result.Created.INSTANCE);

			String report = session.sandboxStatus(bin.toString(), recorder, "exec", "task");

			requireThat(report, "report").contains(WritablePathEntries.COVERAGE).contains("[windows] sandbox = \"mxc\"");
		}
	}

	/**
	 * A configuration that CAT cannot read is named in the report.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void unreadableConfigurationIsNamed() throws IOException
	{
		// Requirement: R-I60
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			CodexParentSession session = new CodexParentSession(cleanup.add(Files.createTempDirectory(
				"codex-sandbox-status-")));
			Path bin = Files.createDirectories(session.folder("other/tools").resolve("bin"));
			Path configuration = session.write("home/.codex/config.toml", "sandbox_mode = \n");
			Recorder recorder = new Recorder(Result.Created.INSTANCE);

			String report = session.sandboxStatus(bin.toString(), recorder, "exec", "task");

			requireThat(report, "report").contains(configuration.toString()).contains(WritablePathEntries.COVERAGE);
		}
	}

	/**
	 * The report follows the probe of the {@code sandbox-status} command, as the child that the same command asks for
	 * does: a command that created its probe file, in a folder that the session's sandbox denies, ran without a sandbox,
	 * so the report says so and checks no folder, while one that could not create it gets the report of the session's
	 * sandbox, and a file in a folder that the sandbox lets commands write proves nothing.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void reportFollowsCommandProbe() throws IOException
	{
		// Requirement: R-I115
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			CodexParentSession session = new CodexParentSession(cleanup.add(Files.createTempDirectory(
				"codex-sandbox-status-")));
			Path tools = session.folder("other/tools");
			Path bin = Files.createDirectories(tools.resolve("bin"));
			session.write("home/.codex/config.toml", """
				sandbox_mode = "workspace-write"
				[sandbox_workspace_write]
				writable_roots = [%s]
				network_access = true
				""".formatted(CodexParentSession.toml(tools)));
			Recorder recorder = new Recorder(Result.Created.INSTANCE);

			String written = session.sandboxStatus(bin.toString(), recorder, new CommandProbe(session.probes(), true),
				"exec", "task");
			requireThat(written, "written").contains("ran without a sandbox").doesNotContain(bin.toString()).
				contains(WritablePathEntries.COVERAGE);

			String denied = session.sandboxStatus(bin.toString(), recorder, new CommandProbe(session.probes(), false),
				"exec", "task");
			requireThat(denied, "denied").contains("- " + bin + ": writable").doesNotContain("ran without a sandbox");

			session.write("home/.codex/config.toml", """
				sandbox_mode = "workspace-write"
				[sandbox_workspace_write]
				writable_roots = [%s, %s]
				network_access = true
				""".formatted(CodexParentSession.toml(tools), CodexParentSession.toml(session.codexHome())));
			String granted = session.sandboxStatus(bin.toString(), recorder, new CommandProbe(session.probes(), true),
				"exec", "task");
			requireThat(granted, "granted").contains("- " + bin + ": writable").doesNotContain("ran without a sandbox");
		}
	}

	/**
	 * A written probe file does not report a command as run without a sandbox where the probe's folder is reached
	 * through a link that the session's commands can replace, although the link leads to a folder that they cannot write.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void probeFolderLinkProvesNothing() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			CodexParentSession session = new CodexParentSession(cleanup.add(Files.createTempDirectory(
				"codex-sandbox-status-")));
			Path tools = session.folder("other/tools");
			Path bin = Files.createDirectories(tools.resolve("bin"));
			Path folder = Files.createSymbolicLink(tools.resolve("probes"), session.probes());
			session.write("home/.codex/config.toml", """
				sandbox_mode = "workspace-write"
				[sandbox_workspace_write]
				writable_roots = [%s]
				network_access = true
				""".formatted(CodexParentSession.toml(tools)));
			Recorder recorder = new Recorder(Result.Created.INSTANCE);

			String report = session.sandboxStatus(bin.toString(), recorder, new CommandProbe(folder, true), "exec",
				"task");

			requireThat(report, "report").doesNotContain("ran without a sandbox").
				contains("- " + bin + ": writable");
		}
	}

	/**
	 * Returns configurations of an unscanned version's session from which CAT cannot tell every path that the sandbox
	 * lets commands write.
	 *
	 * @return the configuration
	 */
	@DataProvider
	public Object[][] uncertainWrites()
	{
		String profile = """
			default_permissions = "p"
			[permissions.p]
			extends = ":read-only"
			[permissions.p.network]
			enabled = true
			[permissions.p.filesystem]
			""";
		return new Object[][]
		{
			{"sandbox_mode = \"isolated\"\n"},
			{"default_permissions = \":isolated\"\n"},
			{profile + "\"relative/out\" = \"write\"\n"},
			{profile + "\"/opt\" = \"append\"\n"}
		};
	}

	/**
	 * Verifies that a written probe file does not report a command as run without a sandbox where CAT cannot tell
	 * every path that the sandbox lets commands write, since the sandbox may have let the command write it.
	 *
	 * @param configuration the session's configuration
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test(dataProvider = "uncertainWrites")
	public void uncertainWritesProveNothing(String configuration) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			CodexParentSession session = new CodexParentSession(cleanup.add(Files.createTempDirectory(
				"codex-sandbox-status-")));
			Path bin = session.folder("other/bin");
			session.write("home/.codex/config.toml", configuration);
			session.runs(CodexParentSession.codexReporting("0.172.0"));
			Recorder recorder = new Recorder(Result.Created.INSTANCE);

			String report = session.sandboxStatus(bin.toString(), recorder, new CommandProbe(session.probes(), true),
				"exec", "task");

			requireThat(report, "report").doesNotContain("ran without a sandbox");
		}
	}

	/**
	 * A write test that records how it was started and what it was asked, and gives every folder one answer.
	 */
	private static final class Recorder implements CodexPathCheck.Tester
	{
		private final Result answer;
		private final List<Path> programs = new ArrayList<>();
		private final List<CodexWriteTest.Session> sessions = new ArrayList<>();
		private final List<List<Path>> tested = new ArrayList<>();

		/**
		 * Creates a recorder.
		 *
		 * @param answer the answer for every folder
		 */
		private Recorder(Result answer)
		{
			this.answer = answer;
		}

		@Override
		public WritabilityProbe probe(Path codex, CodexWriteTest.Session session)
		{
			programs.add(codex);
			sessions.add(session);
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
