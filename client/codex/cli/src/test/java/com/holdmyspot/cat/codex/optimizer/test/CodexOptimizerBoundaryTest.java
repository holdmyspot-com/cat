package com.holdmyspot.cat.codex.optimizer.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static org.testng.Assert.expectThrows;

import com.holdmyspot.cat.codex.optimizer.CodexOptimizerBoundary;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.git.Git;
import com.holdmyspot.cat.common.optimizer.cli.Command;
import com.holdmyspot.cat.common.runner.RequestServer;
import com.holdmyspot.cat.common.runner.launcher.ParentPolicySource;
import com.holdmyspot.cat.common.runner.launcher.ProcessIdentity;
import com.holdmyspot.cat.common.runner.policy.CheckedHarnessPrograms;
import com.holdmyspot.cat.common.runner.policy.HostAccess;
import com.holdmyspot.cat.common.runner.policy.ParentPolicy;
import com.holdmyspot.cat.common.runner.policy.PolicyRefusal;
import com.holdmyspot.cat.common.runner.policy.ProcessDescription;
import com.holdmyspot.cat.common.runner.policy.WriteUncertainty;
import com.holdmyspot.cat.common.test.NpmInstalls;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.testng.SkipException;
import org.testng.annotations.Test;

/**
 * Exercises the real launch boundary with protected-session records supplied in memory, without a host process.
 */
public final class CodexOptimizerBoundaryTest
{
	/**
	 * Creates the test.
	 */
	public CodexOptimizerBoundaryTest()
	{
	}

	/**
	 * When the installation probe cannot write, background mode reports the host reason and foreground remains
	 * available. A missing directory simulates probe refusal on every platform.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void sandboxedBackgroundNamesReason() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory("optimizer-boundary"));
			try (CodexOptimizerBoundary boundary = new CodexOptimizerBoundary(project.resolve("unwritable-install"),
				project, () ->
				{
					throw new AssertionError("Foreground sandbox needs no unsandboxed identity read");
				}, () -> "the permission profile denies reads, so the launcher stayed sandboxed"))
			{
				requireThat(boundary.backgroundRefusal().orElseThrow(), "reason").contains("denies reads").
					contains("foreground slices");
				boundary.validate(new Command.Continue("campaign-1"));
			}
		}
	}

	/**
	 * An unsandboxed launcher rejects an untrusted caller before campaign work.
	 *
	 * @throws IOException if validation fails
	 */
	@Test(expectedExceptions = IOException.class, expectedExceptionsMessageRegExp = ".*thread identity is untrusted.*")
	public void unsandboxedLaunchRequiresTrustedIdentity() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("optimizer-install"));
			try (CodexOptimizerBoundary boundary = new CodexOptimizerBoundary(plugin, plugin, () ->
			{
				throw new PolicyRefusal("thread identity is untrusted", "Start a new session");
			}, () -> "sandboxed"))
			{
				boundary.validate(new Command.Continue("campaign-1"));
			}
		}
	}

	/**
	 * The exception accepts a validated project target and refuses an existing file outside that project.
	 *
	 * @throws IOException if validation or fixture creation fails
	 */
	@Test
	public void targetMustBelongToValidatedHostProject() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("optimizer-boundary"));
			Path plugin = Files.createDirectory(root.resolve("plugin"));
			Path project = Files.createDirectory(root.resolve("project"));
			Path target = Files.writeString(project.resolve("prompt.md"), "prompt");
			Path outside = Files.writeString(root.resolve("outside.md"), "other project");
			ParentPolicy policy = new ParentPolicy(true, List.of(project), List.of(), List.of(), List.of(),
				HostAccess.NONE, false, List.of());
			RequestServer.Session session = session(root, project, policy);
			try (CodexOptimizerBoundary boundary = new CodexOptimizerBoundary(plugin, project, () -> session,
				() -> "sandboxed"))
			{
				requireThat(boundary.backgroundRefusal(), "outsidesandbox").isEmpty();
				boundary.validate(new Command.Start(target, 1, null, null));
				requireThat(boundary.session(), "validatedhost").isEqualTo(session);
				try
				{
					boundary.validate(new Command.Start(outside, 1, null, null));
					throw new AssertionError("An outside target was accepted");
				}
				catch (IOException refused)
				{
					requireThat(refused.getMessage(), "refusal").contains("outside the session");
				}
				expectThrows(IOException.class, boundary::session);
			}
		}
	}

	/**
	 * A session whose sandbox may let its commands write more than CAT read may change the plugin, so the
	 * unsandboxed launcher refuses it, although no write root that CAT read holds the plugin.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void refusesUnreadWritesOnPluginFolder() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("optimizer-boundary")).toRealPath();
			Path plugin = Files.createDirectory(root.resolve("plugin"));
			Path project = Files.createDirectory(root.resolve("project"));
			Path target = Files.writeString(project.resolve("prompt.md"), "prompt");
			RequestServer.Session session = session(root, project, mayWriteMore(project, List.of()));
			try (CodexOptimizerBoundary boundary = new CodexOptimizerBoundary(plugin, project, () -> session,
				() -> "sandboxed"))
			{
				IOException refused = expectThrows(IOException.class,
					() -> boundary.validate(new Command.Start(target, 1, null, null)));

				requireThat(refused.getMessage(), "refusal").contains(plugin.toString());
			}
		}
	}

	/**
	 * A session whose sandbox may let its commands write more than CAT read may change {@code git}, so the
	 * optimizer refuses it, although no write root that CAT read holds the program.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void refusesUnreadWritesOnGit() throws IOException
	{
		if (Platform.current().isWindows())
			throw new SkipException("The fixture's programs have no Windows extension");
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("codex-boundary-")).toRealPath();
			Path bin = programs(root);
			ParentPolicy policy = mayWriteMore(root.resolve("project"), List.of());

			PolicyRefusal refused = expectThrows(PolicyRefusal.class, () ->
				CodexOptimizerBoundary.validateEnvironment(Map.of("PATH", bin.toString()), policy));

			requireThat(refused.getMessage(), "message").contains(bin.resolve("git").toString());
		}
	}

	/**
	 * A session whose sandbox may let its commands write more than CAT read may change {@code codex}, so the
	 * optimizer refuses it even when {@code git} is a protected source.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void refusesUnreadWritesOnCodex() throws IOException
	{
		if (Platform.current().isWindows())
			throw new SkipException("The fixture's programs have no Windows extension");
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("codex-boundary-")).toRealPath();
			Path bin = programs(root);
			ParentPolicy policy = mayWriteMore(root.resolve("project"), List.of(bin.resolve("git")));

			PolicyRefusal refused = expectThrows(PolicyRefusal.class, () ->
				CodexOptimizerBoundary.validateEnvironment(Map.of("PATH", bin.toString()), policy));

			requireThat(refused.getMessage(), "message").contains(bin.resolve("codex").toString());
		}
	}

	/**
	 * The optimizer starts the {@code codex} that it checked, by that file's path, so a {@code codex} that appears
	 * after the check in an earlier folder of {@code PATH}, which the session may write, is not run.
	 *
	 * @throws IOException if validation or fixture creation fails
	 */
	@Test
	public void startsCheckedCodex() throws IOException
	{
		if (Platform.current().isWindows())
			throw new SkipException("The fixture's programs have no Windows extension");
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("codex-boundary-")).toRealPath();
			Path bin = programs(root);
			Path plugin = Files.createDirectory(root.resolve("plugin"));
			Path project = Files.createDirectory(root.resolve("project"));
			Path earlier = Files.createDirectory(project.resolve("bin"));
			ParentPolicy policy = new ParentPolicy(true, List.of(project), List.of(), List.of(), List.of(),
				HostAccess.NONE, false, List.of());
			RequestServer.Session session = session(root, project, policy);
			try (CodexOptimizerBoundary boundary = new CodexOptimizerBoundary(plugin, project, () -> session,
				() -> "sandboxed", Map.of("PATH", earlier + File.pathSeparator + bin)))
			{
				boundary.validate(new Command.Continue("campaign-1"));
				Path created = Files.createFile(earlier.resolve("codex"));
				requireThat(created.toFile().setExecutable(true), "setExecutable").isTrue();

				requireThat(boundary.codexProgram(), "program").isEqualTo(bin.resolve("codex").toString());
			}
		}
	}

	/**
	 * The optimizer's later Git commands start the {@code git} that it checked, by that file's path, so a {@code git}
	 * that appears after the check in an earlier folder of {@code PATH}, which the session may write, is not run. Closing
	 * the boundary ends that choice.
	 *
	 * @throws IOException if validation or fixture creation fails
	 */
	@Test
	public void startsCheckedGit() throws IOException
	{
		if (Platform.current().isWindows())
			throw new SkipException("The fixture's programs have no Windows extension");
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("codex-boundary-")).toRealPath();
			Path bin = programs(root);
			Path plugin = Files.createDirectory(root.resolve("plugin"));
			Path project = Files.createDirectory(root.resolve("project"));
			Path earlier = Files.createDirectory(project.resolve("bin"));
			ParentPolicy policy = new ParentPolicy(true, List.of(project), List.of(), List.of(), List.of(),
				HostAccess.NONE, false, List.of());
			RequestServer.Session session = session(root, project, policy);
			List<String> started = new ArrayList<>();
			Git git = capturingGit(project, started);
			try (CodexOptimizerBoundary boundary = new CodexOptimizerBoundary(plugin, project, () -> session,
				() -> "sandboxed", Map.of("PATH", earlier + File.pathSeparator + bin)))
			{
				boundary.validate(new Command.Continue("campaign-1"));
				Path created = Files.createFile(earlier.resolve("git"));
				requireThat(created.toFile().setExecutable(true), "setExecutable").isTrue();

				expectThrows(IOException.class, () -> git.status("rev-parse", "--git-common-dir"));
			}
			expectThrows(IOException.class, () -> git.status("rev-parse", "--git-common-dir"));

			requireThat(started, "started").isEqualTo(List.of(bin.resolve("git").toString(), "git"));
		}
	}

	/**
	 * A session without a sandbox cannot be kept from changing any program, so the optimizer's Git commands keep
	 * starting the {@code git} that the system finds on {@code PATH}.
	 *
	 * @throws IOException if validation or fixture creation fails
	 */
	@Test
	public void keepsGitFromPathWithoutSandbox() throws IOException
	{
		if (Platform.current().isWindows())
			throw new SkipException("The fixture's programs have no Windows extension");
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("codex-boundary-")).toRealPath();
			Path bin = programs(root);
			Path plugin = Files.createDirectory(root.resolve("plugin"));
			Path project = Files.createDirectory(root.resolve("project"));
			RequestServer.Session session = session(root, project, ParentPolicy.UNSANDBOXED);
			List<String> started = new ArrayList<>();
			Git git = capturingGit(project, started);
			try (CodexOptimizerBoundary boundary = new CodexOptimizerBoundary(plugin, project, () -> session,
				() -> "sandboxed", Map.of("PATH", bin.toString())))
			{
				boundary.validate(new Command.Continue("campaign-1"));

				expectThrows(IOException.class, () -> git.status("rev-parse", "--git-common-dir"));
			}

			requireThat(started, "started").isEqualTo(List.of("git"));
		}
	}

	/**
	 * A command that takes no parsed command, such as {@code harness-info}, also runs outside a Codex session's
	 * sandbox, so it refuses a {@code git} that the session may write.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void refusesWritableProgramWithoutCommand() throws IOException
	{
		if (Platform.current().isWindows())
			throw new SkipException("The fixture's programs have no Windows extension");
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("codex-boundary-")).toRealPath();
			Path bin = programs(root);
			Path plugin = Files.createDirectory(root.resolve("plugin"));
			Path project = Files.createDirectory(root.resolve("project"));
			ParentPolicy policy = new ParentPolicy(true, List.of(bin), List.of(), List.of(), List.of(), HostAccess.NONE,
				false, List.of());
			RequestServer.Session session = session(root, project, policy);
			try (CodexOptimizerBoundary boundary = new CodexOptimizerBoundary(plugin, project, () -> session,
				() -> "sandboxed", Map.of("PATH", bin.toString())))
			{
				IOException refused = expectThrows(IOException.class,
					() -> boundary.validatePrograms(List.of(process("codex"))));

				requireThat(refused.getMessage(), "refusal").contains(bin.resolve("git").toString());
			}
		}
	}

	/**
	 * A command that takes no parsed command starts the {@code codex} and {@code git} that it checked, by their paths,
	 * so programs that appear after the check in an earlier folder of {@code PATH}, which the session may write, are not
	 * run.
	 *
	 * @throws IOException if validation or fixture creation fails
	 */
	@Test
	public void startsCheckedProgramsWithoutCommand() throws IOException
	{
		if (Platform.current().isWindows())
			throw new SkipException("The fixture's programs have no Windows extension");
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("codex-boundary-")).toRealPath();
			Path bin = programs(root);
			Path plugin = Files.createDirectory(root.resolve("plugin"));
			Path project = Files.createDirectory(root.resolve("project"));
			Path earlier = Files.createDirectory(project.resolve("bin"));
			ParentPolicy policy = new ParentPolicy(true, List.of(project), List.of(), List.of(), List.of(),
				HostAccess.NONE, false, List.of());
			RequestServer.Session session = session(root, project, policy);
			List<String> started = new ArrayList<>();
			Git git = capturingGit(project, started);
			try (CodexOptimizerBoundary boundary = new CodexOptimizerBoundary(plugin, project, () -> session,
				() -> "sandboxed", Map.of("PATH", earlier + File.pathSeparator + bin)))
			{
				boundary.validatePrograms(List.of(process("sh"), process("codex")));
				Path created = Files.createFile(earlier.resolve("git"));
				requireThat(created.toFile().setExecutable(true), "setExecutable").isTrue();

				expectThrows(IOException.class, () -> git.status("rev-parse", "--git-common-dir"));
				requireThat(boundary.codexProgram(), "program").isEqualTo(bin.resolve("codex").toString());
			}

			requireThat(started, "started").isEqualTo(List.of(bin.resolve("git").toString()));
		}
	}

	/**
	 * A command that takes no parsed command checks no program when no Codex process started it, as when Claude Code
	 * starts it inside its own sandbox, or when the Codex session is not sandboxed.
	 *
	 * @throws IOException if validation or fixture creation fails
	 */
	@Test
	public void checksNoProgramWithoutSandboxedCodex() throws IOException
	{
		if (Platform.current().isWindows())
			throw new SkipException("The fixture's programs have no Windows extension");
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("codex-boundary-")).toRealPath();
			Path bin = programs(root);
			Path plugin = Files.createDirectory(root.resolve("plugin"));
			Path project = Files.createDirectory(root.resolve("project"));
			ParentPolicy writable = new ParentPolicy(true, List.of(bin), List.of(), List.of(), List.of(),
				HostAccess.NONE, false, List.of());
			Map<String, String> environment = Map.of("PATH", bin.toString());
			RequestServer.Session sandboxed = session(root, project, writable);
			RequestServer.Session unsandboxed = session(root, project, ParentPolicy.UNSANDBOXED);
			try (CodexOptimizerBoundary otherHarness = new CodexOptimizerBoundary(plugin, project, () -> sandboxed,
				() -> "sandboxed", environment);
				CodexOptimizerBoundary noSandbox = new CodexOptimizerBoundary(plugin, project, () -> unsandboxed,
					() -> "sandboxed", environment))
			{
				otherHarness.validatePrograms(List.of(process("claude")));
				noSandbox.validatePrograms(List.of(process("codex")));

				requireThat(otherHarness.codexProgram(), "otherHarnessProgram").isEqualTo("codex");
				requireThat(noSandbox.codexProgram(), "unsandboxedProgram").isEqualTo("codex");
			}
		}
	}

	/**
	 * The optimizer passes a Claude peer the file that its {@code claude} link on {@code PATH} led to when the
	 * optimizer checked it, so that changing the link afterwards changes nothing. Closing the boundary ends that choice.
	 *
	 * @throws IOException if validation or fixture creation fails
	 */
	@Test
	public void passesCheckedClaudeToPeers() throws IOException
	{
		if (Platform.current().isWindows())
			throw new SkipException("The fixture's programs have no Windows extension");
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("codex-boundary-")).toRealPath();
			Path bin = programs(root);
			Path installed = Files.createFile(root.resolve("installed-claude"));
			requireThat(installed.toFile().setExecutable(true), "setExecutable").isTrue();
			Files.createSymbolicLink(bin.resolve("claude"), installed);
			Path plugin = Files.createDirectory(root.resolve("plugin"));
			Path project = Files.createDirectory(root.resolve("project"));
			ParentPolicy policy = new ParentPolicy(true, List.of(project), List.of(), List.of(), List.of(),
				HostAccess.NONE, false, List.of());
			RequestServer.Session session = session(root, project, policy);
			Map<String, String> passedToPeer = new HashMap<>();
			try (CodexOptimizerBoundary boundary = new CodexOptimizerBoundary(plugin, project, () -> session,
				() -> "sandboxed", Map.of("PATH", bin.toString())))
			{
				boundary.validatePrograms(List.of(process("codex")));

				boundary.requireTrustedClaude();
				CheckedHarnessPrograms.passTo(passedToPeer);
			}
			Map<String, String> passedAfterClosing = new HashMap<>();
			CheckedHarnessPrograms.passTo(passedAfterClosing);

			requireThat(CheckedHarnessPrograms.passed("claude", passedToPeer), "passed").
				isEqualTo(Optional.of(installed));
			requireThat(CheckedHarnessPrograms.passed("claude", passedAfterClosing), "afterClosing").
				isEqualTo(Optional.empty());
		}
	}

	/**
	 * A {@code claude} that the session may write does not stop a command that starts none, but is refused, by its
	 * path, to a command that starts a Claude peer, and is not passed on.
	 *
	 * @throws IOException if validation or fixture creation fails
	 */
	@Test
	public void refusesWritableClaudeToPeers() throws IOException
	{
		if (Platform.current().isWindows())
			throw new SkipException("The fixture's programs have no Windows extension");
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("codex-boundary-")).toRealPath();
			Path bin = programs(root);
			Path plugin = Files.createDirectory(root.resolve("plugin"));
			Path project = Files.createDirectory(root.resolve("project"));
			Path writable = Files.createDirectory(project.resolve("bin"));
			Path claude = Files.createFile(writable.resolve("claude"));
			requireThat(claude.toFile().setExecutable(true), "setExecutable").isTrue();
			ParentPolicy policy = new ParentPolicy(true, List.of(project), List.of(), List.of(), List.of(),
				HostAccess.NONE, false, List.of());
			RequestServer.Session session = session(root, project, policy);
			Map<String, String> passedToPeer = new HashMap<>();
			try (CodexOptimizerBoundary boundary = new CodexOptimizerBoundary(plugin, project, () -> session,
				() -> "sandboxed", Map.of("PATH", writable + File.pathSeparator + bin)))
			{
				boundary.validatePrograms(List.of(process("codex")));

				IOException refused = expectThrows(IOException.class, boundary::requireTrustedClaude);
				CheckedHarnessPrograms.passTo(passedToPeer);
				requireThat(refused.getMessage(), "refusal").contains(claude.toString());
			}

			requireThat(CheckedHarnessPrograms.passed("claude", passedToPeer), "passed").isEqualTo(Optional.empty());
		}
	}

	/**
	 * Accepts the no-pagination setting that Codex gives its tool shells.
	 *
	 * @throws IOException   if validation refuses the environment
	 * @throws PolicyRefusal if validation refuses an executable
	 */
	@Test
	public void acceptsCodexPagerSetting() throws IOException, PolicyRefusal
	{
		CodexOptimizerBoundary.validateEnvironment(Map.of("GIT_PAGER", "cat"), ParentPolicy.UNSANDBOXED);
	}

	/**
	 * Refuses an environment that can select a pager executable.
	 *
	 * @throws IOException   if validation refuses the environment
	 * @throws PolicyRefusal if validation refuses an executable
	 */
	@Test(expectedExceptions = IOException.class,
		expectedExceptionsMessageRegExp = ".*Git override GIT_PAGER.*")
	public void refusesPagerExecutable() throws IOException, PolicyRefusal
	{
		CodexOptimizerBoundary.validateEnvironment(Map.of("GIT_PAGER", "less"), ParentPolicy.UNSANDBOXED);
	}

	/**
	 * Git environment overrides are refused before an unsandboxed optimizer can execute them.
	 *
	 * @throws Exception if validation fails
	 */
	@Test(expectedExceptions = IOException.class,
		expectedExceptionsMessageRegExp = ".*Git override GIT_CONFIG_COUNT.*")
	public void refusesGitEnvironmentOverrides() throws Exception
	{
		CodexOptimizerBoundary.validateEnvironment(Map.of("GIT_CONFIG_COUNT", "1"),
			ParentPolicy.UNSANDBOXED);
	}

	/**
	 * Environment path variables cannot reinterpret a relative directory outside the validated project.
	 *
	 * @throws Exception if validation fails
	 */
	@Test(expectedExceptions = IOException.class,
		expectedExceptionsMessageRegExp = ".*absolute directory in CODEX_HOME.*")
	public void refusesRelativeConfigurationHome() throws Exception
	{
		CodexOptimizerBoundary.validateEnvironment(Map.of("CODEX_HOME", "relative"), ParentPolicy.UNSANDBOXED);
	}

	/**
	 * When {@code codex} on {@code PATH} is npm's launcher, the optimizer refuses an environment whose session may
	 * write the package that holds Codex's native program, as it refuses one that may write a native Codex.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void refusesNpmCodexWhosePackageIsWritable() throws IOException
	{
		// Requirement: R-I62
		if (Platform.current().isWindows())
			throw new SkipException("The fixture's programs have no Windows extension");
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("codex-boundary-npm-")).toRealPath();
			Path bin = Files.createDirectory(root.resolve("bin"));
			Path git = Files.createFile(bin.resolve("git"));
			requireThat(git.toFile().setExecutable(true), "setExecutable").isTrue();
			NpmInstalls.Codex codex = NpmInstalls.codex(bin, root.resolve("lib/node_modules"), Platform.current());
			ParentPolicy policy = new ParentPolicy(true, List.of(codex.platform()), List.of(), List.of(), List.of(),
				HostAccess.NONE, false, List.of());

			PolicyRefusal refused = expectThrows(PolicyRefusal.class, () ->
				CodexOptimizerBoundary.validateEnvironment(Map.of("PATH", bin.toString()), policy));

			requireThat(refused.getMessage(), "message").contains(codex.platform().toString());
		}
	}

	/**
	 * Returns the description of a process that runs a program.
	 *
	 * @param program the program's name
	 * @return the description
	 */
	private static ProcessDescription process(String program)
	{
		return new ProcessDescription(7, Optional.empty(), Optional.of("/usr/bin/" + program), Optional.of(program),
			Optional.of(List.of()));
	}

	/**
	 * Creates a folder that holds executable files named {@code git} and {@code codex}.
	 *
	 * @param root the folder to create it in
	 * @return the folder of the programs
	 * @throws IOException if a file cannot be created
	 */
	private static Path programs(Path root) throws IOException
	{
		Path bin = Files.createDirectory(root.resolve("bin"));
		for (String name : List.of("git", "codex"))
			requireThat(Files.createFile(bin.resolve(name)).toFile().setExecutable(true), "setExecutable").isTrue();
		return bin;
	}

	/**
	 * Returns Git that records the program of each command and starts no process.
	 *
	 * @param project the repository directory
	 * @param started receives the program of each command
	 * @return Git whose commands each fail with {@code IOException}
	 */
	private static Git capturingGit(Path project, List<String> started)
	{
		return new Git(project, builder ->
		{
			started.add(builder.command().getFirst());
			throw new IOException("captured");
		});
	}

	/**
	 * Returns the policy of a session that may write its project, and whose sandbox may let its commands write more
	 * than CAT read.
	 *
	 * @param project          the folder that the session may write
	 * @param protectedSources the paths that the session's commands cannot change
	 * @return the policy
	 */
	private static ParentPolicy mayWriteMore(Path project, List<Path> protectedSources)
	{
		return new ParentPolicy(true, List.of(project), List.of(), List.of(), List.of(), HostAccess.NONE, false,
			protectedSources).withWriteUncertainties(Set.of(WriteUncertainty.MAY_WRITE_MORE));
	}

	/**
	 * Returns a session whose records state one policy.
	 *
	 * @param root    the folder that holds the session's Codex home
	 * @param project the session's project
	 * @param policy  the policy of the session's commands
	 * @return the session
	 */
	private static RequestServer.Session session(Path root, Path project, ParentPolicy policy)
	{
		return new RequestServer.Session(new ParentPolicySource()
		{
			@Override
			public String harnessName()
			{
				return "Codex";
			}

			@Override
			public String permissionEntries(List<Path> writes, Set<String> hosts)
			{
				return "fixture permissions";
			}

			@Override
			public ParentPolicy read(Optional<String> askingThread)
			{
				return policy;
			}
		}, project.resolve("rollout.jsonl"), project, Optional.empty(), new ProcessIdentity(42, "fixture"),
			root.resolve("codex-home"));
	}
}
