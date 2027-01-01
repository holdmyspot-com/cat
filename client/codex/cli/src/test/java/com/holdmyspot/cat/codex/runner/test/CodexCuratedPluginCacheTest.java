package com.holdmyspot.cat.codex.runner.test;

import com.holdmyspot.cat.common.fakes.test.GitWorkTrees;
import com.holdmyspot.cat.common.fakes.test.MarkerPrograms;
import com.holdmyspot.cat.common.fakes.test.TestJvmScope;

import com.holdmyspot.cat.common.fakes.test.Yielding;
import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.CodeLoadingVariables;
import com.holdmyspot.cat.common.ExecutableFiles;
import com.holdmyspot.cat.common.ExecutableFiles.ProcessLauncher;
import com.holdmyspot.cat.codex.runner.CodexCuratedPluginCache;
import com.holdmyspot.cat.codex.secrets.CodexCuratedPluginCacheAccess;
import com.holdmyspot.cat.codex.secrets.CodexCuratedPluginCacheAccess.Cleanup;
import com.holdmyspot.cat.codex.secrets.CodexCuratedPluginCacheSecrets;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.git.Git;
import com.holdmyspot.cat.common.secrets.ExecutableFilesSecrets;
import com.holdmyspot.cat.common.test.ExitedProcess;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.testng.annotations.Test;

/**
 * Tests {@link CodexCuratedPluginCache}.
 */
public final class CodexCuratedPluginCacheTest
{
	/**
	 * The verified parent revision supplied to every cache-seeding fixture.
	 */
	private static final String REVISION = "442228db01aedfd27c5fffbe57fb7e2ad6dc8117";

	/**
	 * Verifies that seeding a child's cache with a real Git gives it a work tree over the parent's objects with the
	 * verified revision checked out, detached from any branch, although the parent has moved past that revision, and
	 * starts no program that the parent's repository names in its configuration or its hooks.
	 *
	 * @throws IOException if fixture setup or cache seeding fails
	 */
	@Test
	public void cloneRunsNoRepositoryProgram() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = createFixtureRoot(jvm, cleanup);
			Path parentHome = root.resolve("parent");
			Path parent = createRealParent(parentHome);
			String verified = new Git(parent).lines("rev-parse", "HEAD").getFirst();
			Files.writeString(parent.resolve("plugin.md"), "unverified", StandardCharsets.UTF_8);
			GitWorkTrees.recordFiles(parent);
			MarkerPrograms programs = new MarkerPrograms(root.resolve("ran"));
			programs.nameAsMonitor(parent);
			programs.installHook(parent, "post-checkout");
			programs.nameAsFilter(parent, "parent", "*.md");
			Git parentGit = new Git(parent);
			parentGit.run("config", "core.sshCommand", programs.command("ssh"));
			parentGit.run("config", "uploadpack.packObjectsHook", programs.command("pack"));
			parentGit.run("config", "diff.external", programs.command("diff"));
			Path isolatedHome = root.resolve("isolated");

			boolean seeded = CodexCuratedPluginCache.seed(parentHome, isolatedHome, childEnvironment(root),
				controlledExecutables(CodeLoadingVariables::start));

			requireThat(programs.ran(), "ran").isEmpty();
			requireThat(seeded, "seeded").isTrue();
			Path child = isolatedHome.resolve(".tmp/plugins");
			requireThat(Files.readString(child.resolve("plugin.md")), "catalog").isEqualTo("catalog");
			requireThat(Files.isRegularFile(child.resolve(".git/objects/info/alternates")), "sharesParentObjects").
				isTrue();
			String checkedOut = GitWorkTrees.inTestRepository(child).run("rev-parse", "--symbolic-full-name", "HEAD").strip();
			requireThat(checkedOut, "checkedOut").isEqualTo("HEAD");
			requireThat(new Git(child).run("rev-parse", "HEAD").strip(), "revision").isEqualTo(verified);
		}
	}

	/**
	 * Verifies that seeding a child's cache runs no hook, not even one that the user's configuration names for every
	 * repository.
	 *
	 * @throws IOException if fixture setup or cache seeding fails
	 */
	@Test
	public void seedRunsNoHook() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = createFixtureRoot(jvm, cleanup);
			Path parentHome = root.resolve("parent");
			createRealParent(parentHome);
			MarkerPrograms programs = new MarkerPrograms(root.resolve("ran"));
			Map<String, String> environment = childEnvironment(root);
			Path hooks = Files.createDirectory(root.resolve("hooks"));
			programs.writeProgram(hooks.resolve("post-checkout"), "post-checkout");
			Path userConfiguration = Path.of(environment.get("HOME"), ".gitconfig");
			GitWorkTrees.inTestRepository(root).run("config", "--file", userConfiguration.toString(), "core.hooksPath",
				hooks.toString());
			Path isolatedHome = root.resolve("isolated");

			boolean seeded = CodexCuratedPluginCache.seed(parentHome, isolatedHome, environment,
				controlledExecutables(CodeLoadingVariables::start));

			requireThat(programs.ran(), "ran").isEmpty();
			requireThat(seeded, "seeded").isTrue();
		}
	}

	/**
	 * Verifies an incomplete parent cache leaves the child home untouched so Codex can perform its ordinary startup
	 * synchronization.
	 *
	 * @throws IOException if fixture setup or cache seeding fails
	 */
	@Test
	public void skipsUnverifiedSnapshot() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(
				jvm.temporaryDirectory(),
				"cat-curated-plugin-cache-"));
			Path parentHome = root.resolve("parent");
			Path parentTemporaryDirectory = Files.createDirectories(parentHome.resolve(".tmp"));
			Files.createDirectories(parentTemporaryDirectory.resolve("plugins/.git"));
			Path parentSentinel = Files.writeString(parentTemporaryDirectory.resolve("other-state"), "preserve");
			Path isolatedHome = root.resolve("isolated");

			boolean seeded = CodexCuratedPluginCache.seed(parentHome, isolatedHome, Map.of(), Yielding.executableFiles());

			requireThat(seeded, "seeded").isFalse();
			requireThat(Files.exists(isolatedHome.resolve(".tmp")), "isolatedTemporaryDirectory").isFalse();
			requireThat(Files.readString(parentSentinel), "parentState").isEqualTo("preserve");
		}
	}

	/**
	 * Verifies an owned partial-cache cleanup failure is reported with both filesystem failures.
	 *
	 * @throws IOException if fixture setup or cleanup fails
	 */
	@Test(expectedExceptions = IOException.class)
	public void reportsPartialCacheCleanupFailure() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = createFixtureRoot(jvm, cleanup);
			Path parentHome = createVerifiedParent(root);
			Path isolatedHome = root.resolve("isolated");
			IOException seedFailure = new IOException("checkout failed");
			IOException cleanupFailure = new IOException("cleanup failed");
			ExecutableFiles executables = controlledExecutables(failingCheckout(seedFailure));
			Cleanup failedCleanup = directory ->
			{
				throw cleanupFailure;
			};
			CodexCuratedPluginCacheAccess access = CodexCuratedPluginCacheSecrets.
				getCodexCuratedPluginCacheAccess();

			try
			{
				access.seed(parentHome, isolatedHome, Map.of("PATH", ""), executables, failedCleanup);
			}
			catch (IOException failure)
			{
				requireThat(failure.getMessage(), "failureMessage").contains(isolatedHome.resolve(".tmp").toString());
				requireThat(failure.getCause(), "cleanupCause").isReferenceEqualTo(cleanupFailure, "cleanupFailure");
				requireThat(List.of(failure.getSuppressed()), "suppressedFailures").
					contains(seedFailure);
				throw failure;
			}
		}
	}

	/**
	 * Verifies a failed seed returns false after successfully removing its owned partial cache.
	 *
	 * @throws IOException if fixture setup or cleanup fails
	 */
	@Test
	public void removesPartialCacheAfterSeedFailure() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = createFixtureRoot(jvm, cleanup);
			Path parentHome = createVerifiedParent(root);
			Path isolatedHome = root.resolve("isolated");
			ExecutableFiles executables = controlledExecutables(failingCheckout(new IOException("checkout failed")));
			Cleanup removePartial = TemporaryDirectories::deleteRecursively;

			boolean seeded = CodexCuratedPluginCacheSecrets.getCodexCuratedPluginCacheAccess().
				seed(parentHome, isolatedHome, Map.of("PATH", ""), executables, removePartial);

			requireThat(seeded, "seeded").isFalse();
			requireThat(Files.exists(isolatedHome.resolve(".tmp")), "partialCache").isFalse();
		}
	}

	/**
	 * Verifies that seeding a child's cache publishes the verified revision when Git succeeds.
	 *
	 * @throws IOException if fixture setup or cache seeding fails
	 */
	@Test
	public void seedsVerifiedSnapshot() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = createFixtureRoot(jvm, cleanup);
			Path parentHome = createVerifiedParent(root);
			Path isolatedHome = root.resolve("isolated");
			ExecutableFiles executables = controlledExecutables(builder -> new ExitedProcess(builder, 0, "", ""));

			boolean seeded = CodexCuratedPluginCache.seed(parentHome, isolatedHome, Map.of("PATH", ""), executables);

			requireThat(seeded, "seeded").isTrue();
			requireThat(Files.readString(isolatedHome.resolve(".tmp/plugins.sha")), "childRevision").
				isEqualTo(REVISION + System.lineSeparator());
		}
	}

	/**
	 * Verifies that seeding a child's cache starts the Git program that the calling thread chose, not the one that
	 * {@code PATH} names, for both of its commands.
	 *
	 * @throws IOException if fixture setup or cache seeding fails
	 */
	@Test
	public void seedsWithChosenGit() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = createFixtureRoot(jvm, cleanup);
			Path parentHome = createVerifiedParent(root);
			Path checked = root.resolve("checked").resolve("git");
			List<String> programs = new ArrayList<>();
			ExecutableFiles executables = controlledExecutables(builder ->
			{
				programs.add(builder.command().getFirst());
				return new ExitedProcess(builder, 0, "", "");
			});

			try (Git.ProgramChoice _ = Git.useProgram(checked))
			{
				requireThat(CodexCuratedPluginCache.seed(parentHome, root.resolve("isolated"), Map.of("PATH", ""),
					executables), "seeded").isTrue();
			}

			requireThat(Set.copyOf(programs), "programs").isEqualTo(Set.of(checked.toString()));
		}
	}

	/**
	 * Verifies that both of the Git processes that seed a child's cache get the environment passed for the child, and
	 * that the clone runs in the child's home and the checkout in the child's cache.
	 *
	 * @throws IOException if fixture setup or cache seeding fails
	 */
	@Test
	public void childProcessesGetEnvironmentAndFolder() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = createFixtureRoot(jvm, cleanup);
			Path parentHome = createVerifiedParent(root);
			Path isolatedHome = root.resolve("isolated");
			List<String> markers = new ArrayList<>();
			List<Path> folders = new ArrayList<>();
			ExecutableFiles executables = controlledExecutables(builder ->
			{
				// The other Git processes only list what the repository configures before the clone and the checkout run
				if (builder.command().contains("clone") || builder.command().contains("checkout"))
				{
					markers.add(builder.environment().get("CAT_MARKER"));
					folders.add(builder.directory().toPath());
				}
				return new ExitedProcess(builder, 0, "", "");
			});

			CodexCuratedPluginCache.seed(parentHome, isolatedHome, Map.of("PATH", "", "CAT_MARKER", "child"),
				executables);

			requireThat(markers, "markers").isEqualTo(List.of("child", "child"));
			requireThat(folders, "folders").isEqualTo(List.of(isolatedHome, isolatedHome.resolve(".tmp/plugins")));
		}
	}

	/**
	 * Verifies a preexisting child temporary directory and sibling files are preserved when seeding is refused.
	 *
	 * @throws IOException if fixture setup or cache seeding fails
	 */
	@Test
	public void preservesUnownedChildTemporaryDirectory() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = createFixtureRoot(jvm, cleanup);
			Path parentHome = createVerifiedParent(root);
			Path isolatedHome = root.resolve("isolated");
			Path childTemporaryDirectory = Files.createDirectories(isolatedHome.resolve(".tmp"));
			Path sibling = Files.writeString(childTemporaryDirectory.resolve("other-state"), "preserve");
			ExecutableFiles executables = controlledExecutables(builder ->
				new ExitedProcess(builder, 0, "", ""));

			boolean seeded = CodexCuratedPluginCache.seed(parentHome, isolatedHome, Map.of(), executables);

			requireThat(seeded, "seeded").isFalse();
			requireThat(Files.readString(sibling), "siblingState").isEqualTo("preserve");
			requireThat(Files.exists(childTemporaryDirectory), "childTemporaryDirectory").isTrue();
			requireThat(Files.exists(parentHome.resolve(".tmp/plugins.sha")), "parentRevision").isTrue();
		}
	}

	/**
	 * Creates a temporary fixture root for one cache test.
	 *
	 * @param jvm the test's temporary JVM scope
	 * @param cleanup the cleanup scope that owns the root
	 * @return the fixture root
	 * @throws IOException if the fixture root cannot be created
	 */
	private static Path createFixtureRoot(TestJvmScope jvm, TemporaryDirectories cleanup) throws IOException
	{
		return cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-curated-plugin-cache-"));
	}

	/**
	 * Creates a parent cache with the recorded verified revision used by cache-seeding tests.
	 *
	 * @param root the fixture root
	 * @return the parent Codex home
	 * @throws IOException if the parent snapshot cannot be created
	 */
	private static Path createVerifiedParent(Path root) throws IOException
	{
		Path parentHome = root.resolve("parent");
		Files.createDirectories(parentHome.resolve(".tmp/plugins/.git"));
		Files.writeString(parentHome.resolve(".tmp/plugins.sha"), REVISION + "\n");
		return parentHome;
	}

	/**
	 * Creates a parent cache that is a real Git repository, which holds the committed file {@code plugin.md}, and
	 * records its revision as the verified one.
	 *
	 * @param parentHome the parent Codex home, which is created
	 * @return the repository of the parent's cache
	 * @throws IOException if the parent snapshot cannot be created
	 */
	private static Path createRealParent(Path parentHome) throws IOException
	{
		Path parent = GitWorkTrees.create(parentHome.resolve(".tmp/plugins"));
		Files.writeString(parent.resolve("plugin.md"), "catalog", StandardCharsets.UTF_8);
		GitWorkTrees.recordFiles(parent);
		Files.writeString(parentHome.resolve(".tmp/plugins.sha"),
			new Git(parent).lines("rev-parse", "HEAD").getFirst() + "\n", StandardCharsets.UTF_8);
		return parent;
	}

	/**
	 * Creates the environment of a child whose Git sees a home folder that the test owns and no system configuration.
	 *
	 * @param root the fixture root, which receives the home folder
	 * @return the environment, which can be changed
	 * @throws IOException if the home folder cannot be created
	 */
	private static Map<String, String> childEnvironment(Path root) throws IOException
	{
		Map<String, String> environment = new HashMap<>();
		environment.put("PATH", System.getenv("PATH"));
		String systemRoot = System.getenv("SystemRoot");
		if (systemRoot != null)
			environment.put("SystemRoot", systemRoot);
		Path home = Files.createDirectory(root.resolve("home"));
		environment.put("HOME", home.toString());
		environment.put("USERPROFILE", home.toString());
		environment.put("XDG_CONFIG_HOME", home.toString());
		environment.put("GIT_CONFIG_NOSYSTEM", "1");
		return environment;
	}

	/**
	 * Creates a launcher whose Git fails to start a checkout and succeeds at every other command without output.
	 *
	 * @param failure the failure of the checkout
	 * @return the launcher
	 */
	private static ProcessLauncher failingCheckout(IOException failure)
	{
		return builder ->
		{
			if (builder.command().contains("checkout"))
				throw failure;
			return new ExitedProcess(builder, 0, "", "");
		};
	}

	/**
	 * Creates executable-file access with the supplied controlled Git launcher.
	 *
	 * @param launcher controls Git starts without launching a process
	 * @return the executable-file access
	 */
	private static ExecutableFiles controlledExecutables(ProcessLauncher launcher)
	{
		return ExecutableFilesSecrets.getExecutableFilesAccess().create(() -> {}, Clock.systemUTC(), launcher);
	}
}
