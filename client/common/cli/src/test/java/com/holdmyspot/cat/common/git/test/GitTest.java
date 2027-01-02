package com.holdmyspot.cat.common.git.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.testng.Assert.expectThrows;

import com.holdmyspot.cat.common.CodeLoadingVariables;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.delegation.Repositories;
import com.holdmyspot.cat.common.delegation.SourceSnapshot;
import com.holdmyspot.cat.common.fakes.test.GitWorkTrees;
import com.holdmyspot.cat.common.fakes.test.MarkerPrograms;
import com.holdmyspot.cat.common.git.Git;
import com.holdmyspot.cat.common.test.ExitedProcess;
import java.io.ByteArrayInputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;

/**
 * Tests {@link Git}.
 */
public final class GitTest
{
	/**
	 * Creates the test fixture.
	 */
	public GitTest()
	{
	}

	/**
	 * Verifies that {@link Git#status(String...)} returns zero when Git succeeds.
	 *
	 * @throws IOException if the repository fixture cannot be created
	 */
	@Test
	public void returnsZeroWhenGitSucceeds() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Git git = repository(cleanup);

			int status = git.status("rev-parse", "--git-common-dir");

			requireThat(status, "status").isEqualTo(0);
		}
	}

	/**
	 * Verifies that {@link Git#status(String...)} returns a nonzero exit status instead of throwing.
	 *
	 * @throws IOException if the repository fixture cannot be created
	 */
	@Test
	public void returnsNonzeroStatusWithoutThrowing() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Git git = repository(cleanup);

			int notIgnored = git.status("check-ignore", "--quiet", "file.txt");
			int fatal = git.status("rev-parse", "--verify", "refs/heads/missing");

			requireThat(notIgnored, "notIgnored").isNotEqualTo(0);
			requireThat(fatal, "fatal").isNotEqualTo(0);
		}
	}

	/**
	 * Verifies that {@link Git#outcome(String...)} returns the exit status and Git's message instead of throwing, in
	 * English.
	 *
	 * @throws IOException if the repository fixture cannot be created
	 */
	@Test
	public void returnsStatusAndMessageWithoutThrowing() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Git git = repository(cleanup);

			Git.Outcome succeeded = git.outcome("rev-parse", "--git-common-dir");
			Git.Outcome fatal = git.outcome("rev-parse", "--verify", "refs/heads/missing");

			requireThat(succeeded.status(), "succeeded.status").isEqualTo(0);
			requireThat(succeeded.output().strip(), "succeeded.output").isEqualTo(".git");
			requireThat(fatal.status(), "fatal.status").isEqualTo(128);
			requireThat(fatal.output(), "fatal.output").startsWith("fatal: ");
		}
	}

	/**
	 * Verifies that {@link Git#run(String...)} returns only Git's stdout when Git also warns on its stderr.
	 *
	 * @throws IOException if Git fails
	 */
	@Test
	public void returnsOnlyStdout() throws IOException
	{
		Git git = Git.inCatRepository(Path.of("repository"), Map.of(), builder -> new ExitedProcess(builder, 0,
			"file.txt\n", "warning: in the working copy of 'file.txt', LF will be replaced by CRLF\n"));

		String output = git.run("ls-files");

		requireThat(output, "output").isEqualTo("file.txt\n");
	}

	/**
	 * Verifies that the failure of a command reports what Git printed to its stdout and to its stderr.
	 *
	 * @throws IOException the expected failure
	 */
	@Test(expectedExceptions = IOException.class,
		expectedExceptionsMessageRegExp = "(?s).*git commit: On branch main\nfatal: cannot lock ref\n")
	public void reportsBothStreamsOfFailedCommand() throws IOException
	{
		Git git = Git.inCatRepository(Path.of("repository"), Map.of(),
			builder -> new ExitedProcess(builder, 128, "On branch main\n", "fatal: cannot lock ref\n"));

		git.run("commit");
	}

	/**
	 * Returns the outputs that a program can fill before it finishes writing its other output.
	 *
	 * @return for each case, {@code true} if the program fills its stderr, or {@code false} if it fills its stdout
	 */
	@DataProvider
	public static Object[][] filledOutputs()
	{
		return new Object[][]
		{
			{true},
			{false}
		};
	}

	/**
	 * Verifies that {@link Git#run(String...)} reads both outputs at once, so that Git cannot block on a full pipe while
	 * the other one is read.
	 *
	 * @param fillsStderr {@code true} if Git fills its stderr first, or {@code false} if it fills its stdout first
	 * @throws IOException if Git fails
	 */
	@Test(dataProvider = "filledOutputs")
	public void readsBothOutputsAtOnce(boolean fillsStderr) throws IOException
	{
		Git git = Git.inCatRepository(Path.of("repository"), Map.of(), _ -> new FullPipeProcess(fillsStderr));

		String output = git.run("ls-files");

		requireThat(output, "output").isEqualTo("standard output");
	}

	/**
	 * Verifies that {@link Git#status(String...)} passes each argument to Git unchanged, including one that holds a
	 * space.
	 *
	 * @throws IOException if the repository fixture cannot be created
	 */
	@Test
	public void passesEachArgumentUnchanged() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Git git = repository(cleanup);
			Path ignoreFile = Path.of(git.lines("rev-parse", "--absolute-git-dir").getFirst()).resolve("info/exclude");
			Files.writeString(ignoreFile, "a b.txt\n", UTF_8);

			int spaced = git.status("check-ignore", "--quiet", "a b.txt");
			int joined = git.status("check-ignore", "--quiet", "ab.txt");

			requireThat(spaced, "spaced").isEqualTo(0);
			requireThat(joined, "joined").isNotEqualTo(0);
		}
	}

	/**
	 * Verifies that an explicit environment replaces inherited process variables.
	 *
	 * @throws IOException if the repository fixture cannot be created or Git fails
	 */
	@Test
	public void explicitEnvironmentDoesNotInherit()	throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("cat-git-"));
			AtomicReference<Map<String, String>> observed = new AtomicReference<>();
			Git git = new Git(directory, Map.of("GIT_CONFIG_NOSYSTEM", "1"), builder ->
			{
				observed.set(Map.copyOf(builder.environment()));
				return builder.start();
			});

			git.run("init", "--quiet");

			requireThat(observed.get(), "environment").isEqualTo(Map.of("GIT_CONFIG_NOSYSTEM", "1"));
		}
	}

	/**
	 * Returns the environment variables with which Git takes a repository, a part of one, or a configuration file from
	 * somewhere other than the folder that it runs in: those that Git binds to one repository, without the ones that
	 * hold the parent's settings.
	 *
	 * @return one variable per row
	 */
	@DataProvider
	public static Object[][] repositoryLocalVariables()
	{
		return new Object[][]
			{
				{"GIT_ALTERNATE_OBJECT_DIRECTORIES"},
				{"GIT_COMMON_DIR"},
				{"GIT_CONFIG"},
				{"GIT_DIR"},
				{"GIT_GRAFT_FILE"},
				{"GIT_IMPLICIT_WORK_TREE"},
				{"GIT_INDEX_FILE"},
				{"GIT_OBJECT_DIRECTORY"},
				{"GIT_PREFIX"},
				{"GIT_REPLACE_REF_BASE"},
				{"GIT_SHALLOW_FILE"},
				{"GIT_WORK_TREE"}
			};
	}

	/**
	 * Verifies that Git does not receive an inherited variable that would have it use another repository than the one of
	 * its folder, and still receives the ones that hold the parent's settings.
	 *
	 * @param variable the variable that the command's environment holds
	 * @throws IOException if the folder cannot be created
	 */
	@Test(dataProvider = "repositoryLocalVariables")
	public void dropsInheritedRepositoryVariables(String variable) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("cat-git-"));
			AtomicReference<Map<String, String>> observed = new AtomicReference<>();
			Map<String, String> inherited = Map.of(variable, directory.resolve("other").toString(),
				"GIT_CONFIG_NOSYSTEM", "1", "GIT_CONFIG_COUNT", "0");
			Git git = new Git(directory, inherited, builder ->
			{
				observed.set(Map.copyOf(builder.environment()));
				throw new IOException("captured");
			});

			expectThrows(IOException.class, () -> git.run("rev-parse", "--git-common-dir"));

			requireThat(observed.get().keySet(), "environmentNames").doesNotContain(variable).
				contains("GIT_CONFIG_NOSYSTEM").contains("GIT_CONFIG_COUNT");
		}
	}

	/**
	 * Verifies that a command reads the index file that its caller names, although CAT drops an inherited
	 * {@code GIT_INDEX_FILE}.
	 *
	 * @throws IOException if the repository fixture cannot be created or Git fails
	 */
	@Test
	public void readsIndexFileThatCallerNames() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-git-"));
			Path project = GitWorkTrees.create(root.resolve("project"));
			Files.writeString(project.resolve("staged.md"), "staged", UTF_8);
			GitWorkTrees.recordFiles(project);
			Git git = new Git(project);

			requireThat(git.lines(root.resolve("absent-index"), "ls-files"), "namedIndex").isEmpty();
			requireThat(git.lines("ls-files"), "ownIndex").contains("staged.md");
		}
	}

	/**
	 * Verifies that Git starts the chosen program on the choosing thread and on a thread that it creates while the choice
	 * is open, and the {@code git} on {@code PATH} once the choice is closed.
	 *
	 * @throws IOException          if the fixture cannot be created
	 * @throws InterruptedException if the wait for the created thread is interrupted
	 */
	@Test
	public void startsChosenProgram() throws IOException, InterruptedException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("cat-git-"));
			Path chosen = directory.resolve("chosen-git");
			List<String> started = new CopyOnWriteArrayList<>();
			Git git = new Git(directory, builder ->
			{
				started.add(builder.command().getFirst());
				throw new IOException("captured");
			});

			try (Git.ProgramChoice _ = Git.useProgram(chosen))
			{
				expectThrows(IOException.class, () -> git.status("rev-parse", "--git-common-dir"));
				Thread.ofVirtual().start(() ->
				expectThrows(IOException.class, () -> git.status("rev-parse", "--git-common-dir"))).join();
			}
			expectThrows(IOException.class, () -> git.status("rev-parse", "--git-common-dir"));

			requireThat(started, "started").isEqualTo(List.of(chosen.toString(), chosen.toString(), "git"));
		}
	}

	/**
	 * Verifies that a program that reads the environment prepared for it chooses the preparing thread's Git program, and
	 * that preparing the same environment on a thread that holds no choice removes the passed program.
	 */
	@Test
	public void passesChosenProgramToStartedProgram()
	{
		Path chosen = Path.of("/checked/git").toAbsolutePath();
		Map<String, String> environment = new HashMap<>();
		try (Git.ProgramChoice _ = Git.useProgram(chosen))
		{
			Git.passProgramTo(environment);
		}
		try (Git.ProgramChoice _ = Git.usePassedProgram(environment))
		{
			requireThat(Git.program(), "passed").isEqualTo(chosen.toString());
		}

		Git.passProgramTo(environment);

		requireThat(environment, "environment").isEqualTo(Map.of());
		requireThat(Git.program(), "afterClosing").isEqualTo("git");
	}

	/**
	 * Verifies real delegate clones have separate repository state and exact snapshot bytes.
	 *
	 * @throws IOException if the repository fixture cannot be created or Git fails
	 */
	@Test
	public void delegateRepositoriesAreIndependent() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory("cat-delegation-source-"));
			Path cohort = cleanup.add(Files.createTempDirectory("cat-delegation-cohort-"));
			Files.writeString(project.resolve("source.txt"), "dirty source");
			SourceSnapshot snapshot = SourceSnapshot.capture(project, cohort, List.of("source.txt"));
			Map<String, String> environment = Map.of("PATH", System.getenv("PATH"));
			Repositories.RepositorySet repositories = Repositories.create(cohort, snapshot, List.of("alpha", "beta"),
				environment, CodeLoadingVariables::start);
			Path alpha = repositories.workProjects().get("alpha");
			Path beta = repositories.workProjects().get("beta");
			Git alphaGit = new Git(alpha, environment, CodeLoadingVariables::start);
			alphaGit.run("config", "user.name", "Alpha only");
			Files.writeString(alpha.resolve("source.txt"), "alpha edit");

			int betaAlphaConfig = GitWorkTrees.inTestRepository(beta).status("config", "--local", "--get", "user.name");
			requireThat(Files.readString(beta.resolve("source.txt")), "betaBytes").isEqualTo("dirty source");
			requireThat(betaAlphaConfig, "betaDoesNotHaveAlphaConfig").isEqualTo(1);
			requireThat(Files.readString(project.resolve("source.txt")), "parentBytes").isEqualTo("dirty source");
		}
	}

	/**
	 * Verifies that {@code git init} runs with hooks turned off, because Git 2.46 and later runs the
	 * {@code reference-transaction} hook during it when {@code .git} holds hooks but no {@code HEAD}.
	 *
	 * @throws IOException if the fixture cannot be created or Git fails
	 */
	@Test
	public void initRunsWithHooksTurnedOff() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("cat-git-"));
			AtomicReference<List<String>> observed = new AtomicReference<>();
			Git git = new Git(directory, Map.of("GIT_CONFIG_NOSYSTEM", "1"), builder ->
			{
				observed.set(List.copyOf(builder.command()));
				return builder.start();
			});
			// A hooks folder that holds no hook: Windows allows no file named "?"
			String noHooks = "/dev/null";
			if (Platform.current().isWindows())
				noHooks = "?";

			git.run("init", "--quiet");

			requireThat(observed.get(), "command").contains("core.hooksPath=" + noHooks);
		}
	}

	/**
	 * Verifies that a command that needs an object that the repository lacks fetches nothing, so the program that the
	 * repository names for its remote does not run.
	 *
	 * @throws IOException if the repository fixture cannot be created or Git fails
	 */
	@Test
	public void fetchesNoMissingObject() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Git git = repository(cleanup);
			Path gitDirectory = Path.of(git.lines("rev-parse", "--absolute-git-dir").getFirst());
			Path directory = gitDirectory.getParent();
			Files.writeString(directory.resolve("file.txt"), "content", UTF_8);
			git.run("add", "file.txt");
			GitWorkTrees.commit(directory, "file");
			String tree = git.lines("rev-parse", "HEAD^{tree}").getFirst();
			Path object = gitDirectory.resolve("objects").resolve(tree.substring(0, 2)).resolve(tree.substring(2));
			// Windows refuses to delete a file that is read-only, as Git makes its objects
			requireThat(object.toFile().setWritable(true), "writable").isTrue();
			Files.delete(object);
			Path marks = cleanup.add(Files.createTempDirectory("cat-marks-"));
			MarkerPrograms programs = new MarkerPrograms(marks.resolve("ran"));
			git.run("config", "core.repositoryformatversion", "1");
			git.run("config", "extensions.partialClone", "marker");
			git.run("config", "remote.marker.url", directory.toString());
			git.run("config", "remote.marker.promisor", "true");
			git.run("config", "remote.marker.uploadpack", programs.command("uploadpack"));

			git.outcome("status", "--porcelain");

			requireThat(programs.ran(), "ran").isEmpty();
		}
	}

	/**
	 * Verifies that adding and committing files runs no program that the repository's configuration names: not the
	 * monitor, a filter or a hook.
	 *
	 * @throws IOException if the repository fixture cannot be created or Git fails
	 */
	@Test
	public void commitRunsNoConfiguredProgram() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-git-marks-"));
			Path project = GitWorkTrees.create(root.resolve("project"));
			Files.writeString(project.resolve("file.txt"), "content", UTF_8);
			MarkerPrograms programs = new MarkerPrograms(root.resolve("ran"));
			programs.nameAsMonitor(project);
			programs.nameAsFilter(project, "local", "*.txt");
			programs.installHook(project, "post-commit");
			programs.installHook(project, "post-index-change");
			programs.installHook(project, "prepare-commit-msg");
			programs.installHook(project, "reference-transaction");
			Git git = new Git(project);

			git.run("add", "--all");
			commitIndex(git);

			requireThat(programs.ran(), "ran").isEmpty();
			requireThat(GitWorkTrees.committedFiles(project), "committedFiles").isEqualTo(List.of("file.txt"));
		}
	}

	/**
	 * Verifies that adding and committing files runs no filter of a submodule that lies in the work tree to which
	 * {@code core.worktree} points, which is not the folder that holds {@code .git}.
	 *
	 * @throws IOException if the repository fixture cannot be created or Git fails
	 */
	@Test
	public void commitRunsNoFilterInMovedWorkTree() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-git-moved-"));
			Path project = GitWorkTrees.create(root.resolve("project"));
			Path submodule = GitWorkTrees.create(project.resolve("moved/submodule"));
			Files.writeString(submodule.resolve("part.md"), "part", UTF_8);
			GitWorkTrees.recordFiles(submodule);
			String commit = new Git(submodule).lines("rev-parse", "HEAD").getFirst();
			Git git = new Git(project);
			// The index records the path in the work tree, which the configuration names relative to ".git"
			git.run("update-index", "--add", "--cacheinfo", "160000," + commit + ",submodule");
			git.run("config", "core.worktree", "../moved");
			MarkerPrograms programs = new MarkerPrograms(root.resolve("ran"));
			programs.nameAsFilter(submodule, "nested", "*.md");
			// Git reads a file through its clean filter when the file's time differs from the recorded one
			Files.setLastModifiedTime(submodule.resolve("part.md"), FileTime.fromMillis(0));

			git.run("add", "--all");
			commitIndex(git);

			requireThat(programs.ran(), "ran").isEmpty();
		}
	}

	/**
	 * Verifies that a command that reads file content runs with each filter program that the repository itself
	 * configures replaced by the one that the user's or the system's configuration names, or by no program, so that the
	 * user's own filters still run and the repository's do not.
	 * <p>
	 * The scripted process prints what {@code git config --null --show-scope --get-regexp} prints in Git 2.43.0.
	 *
	 * @throws IOException if Git fails
	 */
	@Test
	public void keepsOnlyUnconfiguredFilters() throws IOException
	{
		String configured = "system\0filter.site.smudge\nsite-smudge\0" +
			"global\0filter.lfs.clean\ngit-lfs clean -- %f\0" +
			"global\0filter.lfs.required\ntrue\0" +
			"local\0filter.lfs.clean\nmarker\0" +
			"local\0filter.local.smudge\nmarker\0" +
			"local\0filter.local.required\ntrue\0" +
			"worktree\0filter.tree.process\nmarker\0";

		List<String> command = commandAfterListing(configured, "");

		requireThat(command, "command").contains("filter.lfs.clean=git-lfs clean -- %f").
			contains("filter.local.smudge=").contains("filter.local.required=false").contains("filter.tree.process=");
		boolean overridesTheUsersKey = command.stream().anyMatch(argument ->
			argument.startsWith("filter.site.") || argument.startsWith("filter.lfs.required="));
		requireThat(overridesTheUsersKey, "overridesTheUsersKey").isFalse();
	}

	/**
	 * Verifies that Git does not read file content in a repository that configures a filter whose name a command line
	 * cannot override, because Git ends the name of a configuration entry that it takes from the command line at the
	 * first equals sign.
	 */
	@Test
	public void refusesFilterThatCannotBeOverridden()
	{
		IOException refusal = expectThrows(IOException.class,
			() -> commandAfterListing("local\0filter.a=b.smudge\nmarker\0", ""));

		requireThat(refusal.getMessage(), "message").contains("filter.a=b.smudge");
	}

	/**
	 * Returns commands that run through different ways of blocking the repository's programs.
	 *
	 * @return the subcommand and arguments of each command
	 */
	@DataProvider
	public static Object[][] commandsThatBlockPrograms()
	{
		return new Object[][]
		{
			{new String[]{"status"}},
			{new String[]{"ls-files"}},
			// Initializes the existing repository again
			{new String[]{"init", "--quiet"}}
		};
	}

	/**
	 * Verifies that a command turns off each hook that configuration defines, whether the user's configuration, the
	 * repository's or a file that the repository's includes defines it, and so does each Git process that inspects the
	 * repository for the command. Git 2.54 and later runs such a hook unless {@code hook.<name>.enabled} is false.
	 *
	 * @param arguments the command's subcommand and arguments
	 * @throws IOException if the repository fixture cannot be created or Git fails
	 */
	@Test(dataProvider = "commandsThatBlockPrograms")
	public void turnsOffEachConfiguredHook(String[] arguments) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("cat-git-"));
			Map<String, String> environment = isolatedEnvironment(directory);
			List<List<String>> started = new ArrayList<>();
			Git git = new Git(directory, environment, builder ->
			{
				started.add(List.copyOf(builder.command()));
				return CodeLoadingVariables.start(builder);
			});
			git.run("init", "--quiet");
			Git.inCatRepository(directory, environment, CodeLoadingVariables::start).
				run("config", "--global", "hook.global-hook.command", "marker");
			git.run("config", "hook.local.hook.command", "marker");
			git.run("config", "hook.local.hook.event", "pre-commit");
			Files.writeString(directory.resolve("included.config"), "[hook \"included hook\"]\n\tevent = pre-commit\n",
				UTF_8);
			git.run("config", "include.path", "../included.config");
			started.clear();

			git.run(arguments);

			// "config" starts no program, so the processes that list the configuration need no override
			List<List<String>> commands = started.stream().filter(command -> !command.contains("config")).toList();
			requireThat(commands, "commands").isNotEmpty();
			for (List<String> command : commands)
			{
				List<String> hookSettings = IntStream.range(1, command.size()).
					filter(i -> command.get(i - 1).equals("-c") && command.get(i).startsWith("hook.")).
					mapToObj(command::get).
					sorted().
					toList();
				requireThat(hookSettings, "hookSettings").withContext(command, "command").isEqualTo(List.of(
					"hook.global-hook.enabled=false", "hook.included hook.enabled=false", "hook.local.hook.enabled=false"));
			}
		}
	}

	/**
	 * Verifies that a {@code config} command, which reads no file content and runs no hook, keeps its words in a
	 * repository that configures a hook.
	 *
	 * @throws IOException if the repository fixture cannot be created or Git fails
	 */
	@Test
	public void keepsWordsOfConfigCommand() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("cat-git-"));
			Map<String, String> environment = isolatedEnvironment(directory);
			AtomicReference<List<String>> observed = new AtomicReference<>();
			Git git = new Git(directory, environment, builder ->
			{
				observed.set(List.copyOf(builder.command()));
				return CodeLoadingVariables.start(builder);
			});
			git.run("init", "--quiet");
			git.run("config", "hook.local.event", "pre-commit");

			git.status("config", "--get", "hook.local.event");

			requireThat(observed.get(), "command").
				isEqualTo(List.of(Git.program(), "config", "--get", "hook.local.event"));
		}
	}

	/**
	 * Verifies that naming a file of the index, which Git reads the index for, runs no file system monitor that the
	 * repository's configuration names.
	 *
	 * @throws IOException if the repository fixture cannot be created or Git fails
	 */
	@Test
	public void revParseRunsNoMonitor() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-git-"));
			Path project = GitWorkTrees.create(root.resolve("project"));
			Files.writeString(project.resolve("file.txt"), "content", UTF_8);
			Git git = new Git(project);
			git.run("add", "file.txt");
			MarkerPrograms programs = new MarkerPrograms(root.resolve("ran"));
			programs.nameAsMonitor(project);

			git.run("rev-parse", "--verify", ":file.txt");

			requireThat(programs.ran(), "ran").isEmpty();
		}
	}

	/**
	 * Verifies that a command does not run in a repository that configures a hook whose name a command line cannot
	 * override, because Git ends the name of a configuration entry that it takes from the command line at the first
	 * equals sign.
	 */
	@Test
	public void refusesHookThatCannotBeTurnedOff()
	{
		IOException refusal = expectThrows(IOException.class, () -> commandAfterListing("", "hook.a=b.event\0"));

		requireThat(refusal.getMessage(), "message").contains("hook.a=b");
	}

	/**
	 * Verifies that a command does not run in a repository that configures more hooks than CAT turns off, so that their
	 * names do not use up memory.
	 */
	@Test
	public void refusesTooManyHooks()
	{
		String hooks = IntStream.rangeClosed(0, 1000).
			mapToObj(number -> "hook.name" + number + ".event\0").
			collect(Collectors.joining());

		IOException refusal = expectThrows(IOException.class, () -> commandAfterListing("", hooks));

		requireThat(refusal.getMessage(), "message").contains("more than 1000 hooks");
	}

	/**
	 * Verifies that a command does not run in a repository that sets more filter entries than CAT overrides, so that
	 * their names do not use up memory.
	 */
	@Test
	public void refusesTooManyFilters()
	{
		String filters = IntStream.rangeClosed(0, 1000).
			mapToObj(number -> "local\0filter.name" + number + ".smudge\nmarker\0").
			collect(Collectors.joining());

		IOException refusal = expectThrows(IOException.class, () -> commandAfterListing(filters, ""));

		requireThat(refusal.getMessage(), "message").contains("more than 1000 filter entries");
	}

	/**
	 * Runs {@code git status} through a scripted Git, which reports the given filter and hook configuration and succeeds
	 * at every command without output otherwise. It prints what Git 2.43.0 prints for each listing.
	 *
	 * @param filters what Git prints when it is asked for the filter configuration
	 * @param hooks   what Git prints when it is asked for the names of the hook entries
	 * @return the command that ran {@code status}
	 * @throws IOException if Git fails
	 */
	private static List<String> commandAfterListing(String filters, String hooks) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("cat-git-"));
			List<List<String>> started = new ArrayList<>();
			Git git = new Git(directory, builder ->
			{
				List<String> command = List.copyOf(builder.command());
				started.add(command);
				String printed = "";
				if (command.getLast().startsWith("^filter"))
					printed = filters;
				else if (command.getLast().startsWith("^hook"))
					printed = hooks;
				return new ExitedProcess(builder, 0, printed, "");
			});

			git.run("status");

			return started.getLast();
		}
	}

	/**
	 * Returns the commands that compare a work tree with what Git recorded of it.
	 *
	 * @return the subcommand and arguments of each command
	 */
	@DataProvider
	public static Object[][] workTreeCommands()
	{
		return new Object[][]
		{
			{new String[]{"status", "--porcelain"}},
			{new String[]{"diff", "HEAD"}},
			{new String[]{"add", "--all"}},
			{new String[]{"add", "--intent-to-add", "--force", "--", "."}}
		};
	}

	/**
	 * Verifies that a command that compares a work tree does not look inside a submodule: it runs no filter of the
	 * submodule, not even one that another process configures just before the command starts, as sandboxed code that can
	 * write the submodule might, and it does not report the submodule's uncommitted files. The repository converts line
	 * endings, as Git on Windows does by default, so Git also warns about them.
	 *
	 * @param arguments the command's subcommand and arguments
	 * @throws IOException if the repository fixture cannot be created or Git fails
	 */
	@Test(dataProvider = "workTreeCommands")
	public void staysOutOfSubmodule(String[] arguments) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-git-"));
			Path project = projectWithSubmodule(root);
			// Git then warns about each file with LF endings that it adds, naming ".gitmodules", on its standard error
			new Git(project).run("config", "core.autocrlf", "true");
			Path submodule = project.resolve("module");
			Files.writeString(submodule.resolve("untracked.md"), "untracked", UTF_8);
			// Git reads a file through its clean filter when the file's time differs from the recorded one
			Files.setLastModifiedTime(submodule.resolve("part.md"), FileTime.fromMillis(0));
			Files.writeString(project.resolve("added.txt"), "added", UTF_8);
			MarkerPrograms programs = new MarkerPrograms(root.resolve("ran"));
			Git git = new Git(project, builder ->
			{
				if (builder.command().contains(arguments[0]))
					programs.nameAsFilter(submodule, "nested", "*.md");
				return CodeLoadingVariables.start(builder);
			});

			String output = git.run(arguments);

			requireThat(programs.ran(), "ran").isEmpty();
			requireThat(output, "output").doesNotContain("module");
			if (arguments[0].equals("add"))
				requireThat(new Git(project).lines("ls-files"), "indexedFiles").contains("added.txt");
		}
	}

	/**
	 * Verifies that an {@code add} that names no file adds none in a repository that holds a submodule, which
	 * {@code add} is kept out of by naming paths to leave out.
	 *
	 * @throws IOException if the repository fixture cannot be created or Git fails
	 */
	@Test
	public void addNamingNoFileAddsNothing() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-git-"));
			Path project = projectWithSubmodule(root);
			Files.writeString(project.resolve("added.txt"), "added", UTF_8);
			Git git = new Git(project);

			git.run("add", "--intent-to-add", "--force", "--");

			requireThat(git.lines("ls-files"), "indexedFiles").doesNotContain("added.txt");
		}
	}

	/**
	 * Verifies that a changed submodule commit is still reported, without looking inside the submodule, whatever the
	 * repository configures about how submodules are shown.
	 *
	 * @throws IOException if the repository fixture cannot be created or Git fails
	 */
	@Test
	public void reportsChangedSubmoduleCommit() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-git-"));
			Path project = projectWithSubmodule(root);
			Path submodule = project.resolve("module");
			GitWorkTrees.recordFiles(submodule);
			String commit = new Git(submodule).lines("rev-parse", "HEAD").getFirst();
			Git git = new Git(project);
			// Each of these has Git run a command inside the submodule to show its changed commit
			git.run("config", "diff.submodule", "diff");
			git.run("config", "status.submoduleSummary", "true");

			requireThat(git.lines("status", "--porcelain"), "porcelain").isEqualTo(List.of(" M module"));
			requireThat(git.run("diff", "HEAD"), "diff").contains("+Subproject commit " + commit + "\n");
			requireThat(git.outcome("status").output(), "status").contains("module").
				doesNotContain("Submodules changed");
		}
	}

	/**
	 * Returns the settings with which Git hides a submodule's changes, as the commands that make each setting in a
	 * repository whose {@code .gitmodules} sets {@code ignore = none} for the submodule {@code module}.
	 *
	 * @return the Git commands of each setting
	 */
	@DataProvider
	public static Object[][] ignoreAllSettings()
	{
		return new Object[][]
		{
			{new String[][]{{"config", "--file", ".gitmodules", "submodule.module.ignore", "all"}}},
			{new String[][]{{"config", "submodule.module.ignore", "all"}}},
			{new String[][]
			{
				{"config", "--file", ".gitmodules", "--unset", "submodule.module.ignore"},
				{"config", "diff.ignoreSubmodules", "all"}
			}}
		};
	}

	/**
	 * Verifies that neither {@code status} nor a {@code diff} reports the changed commit of a submodule whose changes the
	 * project has Git hide.
	 *
	 * @param settings the Git commands that have Git hide the submodule
	 * @throws IOException if the repository fixture cannot be created or Git fails
	 */
	@Test(dataProvider = "ignoreAllSettings")
	public void hidesCommitOfSubmoduleIgnoredByProject(String[][] settings) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-git-"));
			Path project = projectWithSubmodule(root);
			Git git = new Git(project);
			Git setup = GitWorkTrees.inTestRepository(project);
			for (String[] setting : settings)
				setup.run(setting);
			git.run("add", "--all");
			GitWorkTrees.commit(project, "ignore the submodule");
			GitWorkTrees.recordFiles(project.resolve("module"));

			requireThat(git.lines("status", "--porcelain"), "porcelain").isEmpty();
			requireThat(git.lines("diff", "HEAD"), "diff").isEmpty();
			// A path without "--" before it, which "--" cannot follow
			requireThat(git.lines("diff", "HEAD", ".gitmodules"), "pathDiff").isEmpty();
		}
	}

	/**
	 * Verifies that {@code status} reports, and a {@code diff} does not, a staged commit of a submodule whose changes
	 * the project has Git hide, which is what Git does when it looks inside submodules.
	 *
	 * @throws IOException if the repository fixture cannot be created or Git fails
	 */
	@Test
	public void reportsStagedCommitOfIgnoredSubmodule() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-git-"));
			Path project = projectWithSubmodule(root);
			Path submodule = project.resolve("module");
			Git git = new Git(project);
			git.run("config", "submodule.module.ignore", "all");
			GitWorkTrees.recordFiles(submodule);
			String commit = new Git(submodule).lines("rev-parse", "HEAD").getFirst();
			git.run("update-index", "--cacheinfo", "160000," + commit + ",module");

			requireThat(git.lines("status", "--porcelain"), "porcelain").isEqualTo(List.of("M  module"));
			requireThat(git.lines("diff", "HEAD"), "diff").isEmpty();
		}
	}

	/**
	 * Verifies that the removal of a folder's files is reported when a submodule whose changes the project has Git hide
	 * takes the folder's place, both while the replacement is staged and in a diff of the commit that records it.
	 *
	 * @throws IOException if the repository fixture cannot be created or Git fails
	 */
	@Test
	public void reportsFilesReplacedByIgnoredSubmodule() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-git-"));
			Path project = GitWorkTrees.create(root.resolve("project"));
			Path folder = Files.createDirectory(project.resolve("module"));
			Path file = Files.writeString(folder.resolve("old.md"), "old", UTF_8);
			GitWorkTrees.recordFiles(project);
			Git git = new Git(project);
			Git.inCatRepository(project, isolatedEnvironment(root), CodeLoadingVariables::start).
				run("rm", "--quiet", "-r", "module");
			Files.deleteIfExists(file);
			Path submodule = GitWorkTrees.create(folder);
			Files.writeString(submodule.resolve("part.md"), "part", UTF_8);
			GitWorkTrees.recordFiles(submodule);
			Git setup = GitWorkTrees.inTestRepository(project);
			setup.run("config", "--file", ".gitmodules", "submodule.module.path", "module");
			setup.run("config", "--file", ".gitmodules", "submodule.module.ignore", "all");
			git.run("add", "module", ".gitmodules");

			requireThat(git.lines("status", "--porcelain"), "porcelain").contains("D  module/old.md");
			requireThat(git.lines("diff", "HEAD"), "changes").contains("diff --git a/module/old.md b/module/old.md");

			GitWorkTrees.commit(project, "replace the folder");
			requireThat(git.lines("diff", "HEAD~1", "HEAD", "--", "."), "committedChanges").
				contains("diff --git a/module/old.md b/module/old.md");
		}
	}

	/**
	 * Verifies that a command that CAT does not run on a repository that it did not create is refused before any Git
	 * process starts, so that no program that the command or the repository would have started runs.
	 *
	 * @param arguments the command's arguments
	 * @throws IOException if Git fails
	 */
	@Test(dataProvider = "unlistedCommands", expectedExceptions = UnsupportedOperationException.class)
	public void refusesUnlistedSubcommand(String[] arguments) throws IOException
	{
		Git git = new Git(Path.of("repository"), Map.of(), builder ->
		{
			throw new AssertionError("Git started: " + builder.command());
		});

		git.status(arguments);
	}

	/**
	 * Returns commands that CAT does not run on a repository that it did not create.
	 *
	 * @return the arguments of each command
	 */
	@DataProvider
	public static Object[][] unlistedCommands()
	{
		return new Object[][]
			{
				{new String[]{"merge", "HEAD"}},
				// A name that a repository can define as an alias, which runs any command
				{new String[]{"publish"}},
				// "--namespace" takes the next word as its value, so the subcommand is "merge"
				{new String[]{"--namespace", "status", "merge"}},
				{new String[]{"-c", "a.b=c"}},
				// A setting that the subcommand does not take, and a listed setting with another value
				{new String[]{"-c", "core.fsmonitor=marker", "ls-files"}},
				{new String[]{"-c", "core.commitGraph=true", "rev-parse", "HEAD"}},
				// "hash-object" takes no Git folder besides ".git"
				{new String[]{"--git-dir=other", "hash-object", "--no-filters", "--", "file"}},
				// Neither do "cat-file" and "ls-tree"
				{new String[]{"--git-dir=other", "cat-file", "--batch-all-objects",
					"--batch-check=%(objecttype) %(objectname)"}},
				{new String[]{"--git-dir=other", "ls-tree", "-r", "-z", "HEAD"}},
				// The only work tree that CAT names is the folder that Git runs in
				{new String[]{"--work-tree=other", "ls-files", "-z"}},
				// Each is a word that CAT passes before other subcommands, not before this one
				{new String[]{"--no-replace-objects", "hash-object", "--no-filters", "--", "file"}},
				{new String[]{"--no-replace-objects", "status"}},
				{new String[]{"-c", "index.threads=false", "rev-list", "--quiet", "--all"}},
				// Git runs programs after a commit, such as the merge drivers that apply an autostash
				{new String[]{"commit", "--quiet", "--allow-empty", "--message", "committed"}},
				{new String[]{"commit", "--all", "--allow-empty"}},
				{new String[]{"stash", "apply"}},
				{new String[0]}
			};
	}

	/**
	 * Verifies that a diff shows the change and starts no external diff program that the repository's configuration
	 * names, neither for all files nor for the files that an attribute selects.
	 *
	 * @throws IOException if the repository fixture cannot be created or Git fails
	 */
	@Test
	public void diffRunsNoExternalProgram() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-git-"));
			Path project = GitWorkTrees.create(root.resolve("project"));
			Path plain = Files.writeString(project.resolve("plain.txt"), "old\n", UTF_8);
			Path selected = Files.writeString(project.resolve("selected.marker"), "old\n", UTF_8);
			GitWorkTrees.recordFiles(project);
			Files.writeString(plain, "changed plain\n", UTF_8);
			Files.writeString(selected, "changed selected\n", UTF_8);
			MarkerPrograms programs = new MarkerPrograms(root.resolve("ran"));
			Git git = new Git(project);
			git.run("config", "diff.external", programs.command("external"));
			git.run("config", "diff.marker.command", programs.command("driver"));
			MarkerPrograms.addAttributes(project, "*.marker diff=marker");

			String output = git.run("diff", "HEAD");

			requireThat(programs.ran(), "ran").isEmpty();
			requireThat(output, "output").contains("+changed plain").contains("+changed selected");
		}
	}

	/**
	 * Verifies that a commit starts no signing program, although the repository's configuration asks for signatures.
	 *
	 * @throws IOException if the repository fixture cannot be created or Git fails
	 */
	@Test
	public void commitRunsNoSigningProgram() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-git-"));
			Path project = GitWorkTrees.create(root.resolve("project"));
			MarkerPrograms programs = new MarkerPrograms(root.resolve("ran"));
			Git git = new Git(project);
			git.run("config", "commit.gpgSign", "true");
			git.run("config", "gpg.program", programs.writeProgram(root.resolve("signer"), "signer").toString());

			commitIndex(git);

			requireThat(programs.ran(), "ran").isEmpty();
		}
	}

	/**
	 * Verifies that showing a commit starts no text converter that the repository's configuration names.
	 *
	 * @throws IOException if the repository fixture cannot be created or Git fails
	 */
	@Test
	public void showRunsNoTextConverter() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-git-"));
			Path project = GitWorkTrees.create(root.resolve("project"));
			Files.writeString(project.resolve("selected.marker"), "content\n", UTF_8);
			GitWorkTrees.recordFiles(project);
			MarkerPrograms programs = new MarkerPrograms(root.resolve("ran"));
			Git git = new Git(project);
			git.run("config", "diff.marker.textconv", programs.copyingCommand("converter"));
			MarkerPrograms.addAttributes(project, "*.marker diff=marker");

			String output = git.run("show", "HEAD");

			requireThat(programs.ran(), "ran").isEmpty();
			requireThat(output, "output").contains("+content");
		}
	}

	/**
	 * Verifies that showing a signed commit starts no program that checks the signature, although the repository's
	 * configuration asks for the check.
	 *
	 * @throws IOException if the repository fixture cannot be created or Git fails
	 */
	@Test
	public void showRunsNoSignatureCheck() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-git-"));
			Path project = GitWorkTrees.create(root.resolve("project"));
			GitWorkTrees.recordFiles(project);
			GitWorkTrees.inTestRepository(project).run("update-ref", "HEAD", GitWorkTrees.storeSignedCommit(project));
			MarkerPrograms programs = new MarkerPrograms(root.resolve("ran"));
			Git git = new Git(project);
			git.run("config", "gpg.program", programs.writeProgram(root.resolve("verifier"), "verifier").toString());
			git.run("config", "log.showSignature", "true");

			String output = git.run("show", "HEAD");

			requireThat(programs.ran(), "ran").isEmpty();
			requireThat(output, "output").contains("signed");
		}
	}

	/**
	 * Verifies that showing a signed commit starts no program that checks the signature, although the default format
	 * that the repository's configuration names prints the result of that check.
	 *
	 * @throws IOException if the repository fixture cannot be created or Git fails
	 */
	@Test
	public void showIgnoresConfiguredFormat() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-git-"));
			Path project = GitWorkTrees.create(root.resolve("project"));
			GitWorkTrees.recordFiles(project);
			GitWorkTrees.inTestRepository(project).run("update-ref", "HEAD", GitWorkTrees.storeSignedCommit(project));
			MarkerPrograms programs = new MarkerPrograms(root.resolve("ran"));
			Git git = new Git(project);
			git.run("config", "gpg.program", programs.writeProgram(root.resolve("verifier"), "verifier").toString());
			git.run("config", "format.pretty", "format:%GG");

			String output = git.run("show", "HEAD");

			requireThat(programs.ran(), "ran").isEmpty();
			requireThat(output, "output").contains("signed");
		}
	}

	/**
	 * Verifies that a commit is refused while the ref {@code MERGE_AUTOSTASH} holds a stash, which Git applies after a
	 * commit through a merge driver that the repository's configuration names, so the driver does not run.
	 *
	 * @throws IOException if the repository fixture cannot be created or Git fails
	 */
	@Test
	public void refusesCommitWithPendingAutostash() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-git-"));
			Path project = GitWorkTrees.create(root.resolve("project"));
			MarkerPrograms programs = new MarkerPrograms(root.resolve("ran"));
			stageCommitWithPendingAutostash(project, programs);
			Git git = new Git(project);
			String head = git.lines("rev-parse", "HEAD").getFirst();

			expectThrows(UnsupportedOperationException.class,
				() -> git.status("commit", "--quiet", "--allow-empty", "--message", "committed"));

			requireThat(programs.ran(), "ran").isEmpty();
			requireThat(git.lines("rev-parse", "HEAD").getFirst(), "head").isEqualTo(head);
		}
	}

	/**
	 * Verifies that {@code init} is refused before Git starts where the folder that it would write holds a repository
	 * without a {@code HEAD}. Git does not read the configuration there when CAT lists the configured hooks, so a hook
	 * that the configuration defines could run.
	 *
	 * @param existing  the file that the folder holds before the command, relative to the folder
	 * @param arguments the command's arguments
	 * @throws IOException if the fixture cannot be created
	 */
	@Test(dataProvider = "unreadableInitTargets")
	public void refusesInitOfUninspectableRepository(String existing, String[] arguments) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("cat-git-"));
			Path file = directory.resolve(existing);
			Files.createDirectories(file.getParent());
			Files.writeString(file, "[hook \"local\"]\n\tevent = reference-transaction\n", UTF_8);
			Git git = new Git(directory, Map.of(), builder ->
			{
				throw new AssertionError("Git started: " + builder.command());
			});

			IOException refusal = expectThrows(IOException.class, () -> git.status(arguments));

			requireThat(refusal.getMessage(), "message").contains("Refusing to run");
		}
	}

	/**
	 * Returns the folders that {@code init} would write without CAT being able to read their configuration.
	 *
	 * @return for each case, a file that the folder holds and the command's arguments
	 */
	@DataProvider
	public static Object[][] unreadableInitTargets()
	{
		return new Object[][]
			{
				{".git/config", new String[]{"init", "--quiet"}},
				// A file that names the repository's folder
				{".git", new String[]{"init", "--quiet"}},
				// Names the folder whose configuration the repository shares
				{".git/commondir", new String[]{"init", "--quiet"}}
			};
	}

	/**
	 * Verifies that an option that CAT does not pass is refused before any Git process starts, so that no option can
	 * have Git start a program that the repository names.
	 *
	 * @param arguments the command's arguments
	 * @throws IOException if Git fails
	 */
	@Test(dataProvider = "unlistedOptions", expectedExceptions = UnsupportedOperationException.class)
	public void refusesUnlistedOption(String[] arguments) throws IOException
	{
		Git git = new Git(Path.of("repository"), Map.of(), builder ->
		{
			throw new AssertionError("Git started: " + builder.command());
		});

		git.status(arguments);
	}

	/**
	 * Returns commands that pass an option that CAT does not pass.
	 *
	 * @return the arguments of each command
	 */
	@DataProvider
	public static Object[][] unlistedOptions()
	{
		return new Object[][]
			{
				// Each switches on again a program that a protection switches off
				{new String[]{"commit-tree", "-S", "tree"}},
				// CAT records only a first commit
				{new String[]{"commit-tree", "-p", "parent", "tree"}},
				{new String[]{"show", "--ext-diff", "HEAD"}},
				{new String[]{"diff", "--textconv", "HEAD"}},
				{new String[]{"status", "--ignore-submodules=none"}},
				{new String[]{"-c", "core.fsmonitor=marker", "status"}},
				{new String[]{"-c", "commit.gpgSign=false", "status"}},
				// Git accepts an abbreviation of "--textconv"
				{new String[]{"diff", "--textco", "HEAD"}},
				// Each starts a program that the repository names, or enters submodules
				{new String[]{"add", "-p"}},
				{new String[]{"add", "-i"}},
				{new String[]{"checkout", "--merge", "HEAD"}},
				{new String[]{"worktree", "remove", "folder"}},
				// Checks out files with filters that only the new work tree's configuration may name
				{new String[]{"worktree", "add", "--detach", "folder"}},
				{new String[]{"worktree", "move", "folder", "other"}},
				{new String[]{"worktree"}},
				// Acts on another repository than the one whose configuration CAT reads
				{new String[]{"--git-dir=other", "status"}},
				{new String[]{"--git-dir=other", "add", "--all"}},
				{new String[]{"init", "--quiet", "other"}},
				{new String[]{"init", "--", "other"}},
				// Reads the paths in another way than the paths that CAT leaves out
				{new String[]{"--literal-pathspecs", "add", "--all"}},
				// Starts the editor that the repository's configuration names
				{new String[]{"config", "edit"}},
				{new String[]{"config", "--", "edit"}},
				// Each changes references that CAT does not name
				{new String[]{"update-ref", "--stdin"}},
				{new String[]{"update-ref", "-d", "HEAD"}},
				// CAT passes none of these
				{new String[]{"config", "--global", "user.name", "name"}},
				{new String[]{"config", "--list"}},
				{new String[]{"config", "--local", "--get", "user.name"}},
				{new String[]{"config", "--unset", "user.name"}},
				{new String[]{"config", "--file", "file", "user.name"}},
				// Lacks words of the list of a file's setting names, which CAT runs only with all of them
				{new String[]{"config", "--file", "file", "--list"}},
				{new String[]{"diff", "--name-only", "HEAD"}},
				{new String[]{"init", "--bare"}},
				{new String[]{"init", "--separate-git-dir=store"}},
				{new String[]{"init", "-q"}},
				{new String[]{"read-tree", "--reset", "HEAD"}},
				{new String[]{"read-tree", "-u", "HEAD"}},
				{new String[]{"rev-parse", "--git-dir"}},
				{new String[]{"rev-parse", "--symbolic-full-name", "HEAD"}},
				{new String[]{"status", "--branch"}},
				{new String[]{"status", "--porcelain=v2"}},
				{new String[]{"worktree", "prune", "--porcelain"}},
				{new String[]{"worktree", "prune", "--quiet"}},
				{new String[]{"worktree", "list"}},
				// CAT passes "--quiet" to a checkout itself
				{new String[]{"checkout", "--quiet", "HEAD"}},
				// Each starts a filter or a text converter that the repository names
				{new String[]{"cat-file", "--filters", "HEAD:file"}},
				{new String[]{"cat-file", "--textconv", "HEAD:file"}},
				// Each can start a program that the repository names: the one that lists the refs of an alternate
				// repository, or the one that checks the signature that a format shows
				{new String[]{"rev-list", "--alternate-refs", "--all"}},
				{new String[]{"rev-list", "--format=%GG", "HEAD"}},
				// Writes an object, which CAT does not do
				{new String[]{"hash-object", "-w", "--no-filters", "--", "file"}},
				{new String[]{"ls-tree", "--name-only", "HEAD"}},
				// The list of a file's setting names with a further word, and with two words in another order
				{new String[]{"config", "--file", "file", "--no-includes", "--name-only", "--list", "-z", "user.name"}},
				{new String[]{"config", "--file", "file", "--name-only", "--no-includes", "--list", "-z"}}
			};
	}

	/**
	 * Verifies that cloning a repository over another protocol than the local one fails and starts no program that the
	 * environment names for that protocol.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void cloneRunsNoSshProgram() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-git-"));
			MarkerPrograms programs = new MarkerPrograms(root.resolve("ran"));
			Map<String, String> environment = isolatedEnvironment(root);
			environment.put("GIT_SSH_COMMAND", programs.command("ssh"));
			Git git = new Git(root, environment, CodeLoadingVariables::start);

			IOException failure = expectThrows(IOException.class,
				() -> git.run("clone", "--quiet", "ssh://host.invalid/repository", "clone"));

			requireThat(failure.getMessage(), "message").contains("ssh");
			requireThat(programs.ran(), "ran").isEmpty();
		}
	}

	/**
	 * Verifies that a command that replaces the work tree's files leaves a submodule's files alone, although the
	 * repository's configuration has Git enter submodules, so no filter of the submodule runs.
	 *
	 * @param arguments the command's subcommand and arguments
	 * @throws IOException if the repository fixture cannot be created or Git fails
	 */
	@Test(dataProvider = "commandsThatReplaceFiles")
	public void entersNoSubmodule(String[] arguments) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-git-"));
			Path project = projectWithSubmodule(root);
			Path submodule = project.resolve("module");
			Path part = Files.writeString(submodule.resolve("part.md"), "newer part", UTF_8);
			GitWorkTrees.recordFiles(submodule);
			// Records the submodule's new commit, which Git's default restrictions leave unstaged
			GitWorkTrees.inTestRepository(project).run("add", "module");
			GitWorkTrees.commit(project, "update module");
			Git git = new Git(project);
			git.run("config", "submodule.recurse", "true");
			git.run("config", "submodule.module.url", "./module");
			MarkerPrograms programs = new MarkerPrograms(root.resolve("ran"));
			programs.nameAsFilter(submodule, "nested", "*.md");

			git.run(arguments);

			requireThat(programs.ran(), "ran").isEmpty();
			requireThat(Files.readString(part), "part").isEqualTo("newer part");
		}
	}

	/**
	 * Returns commands that set the work tree's files to those of the previous commit.
	 *
	 * @return the arguments of each command
	 */
	@DataProvider
	public static Object[][] commandsThatReplaceFiles()
	{
		return new Object[][]
			{
				{new String[]{"reset", "--quiet", "--hard", "HEAD~1"}},
				{new String[]{"checkout", "--detach", "HEAD~1"}}
			};
	}

	/**
	 * Verifies that a checkout, after which Git lists the files that differ from the checked-out commit by default, runs
	 * no filter of a submodule, although the repository's configuration has Git report every change of the submodule.
	 *
	 * @throws IOException if the repository fixture cannot be created or Git cannot run
	 */
	@Test
	public void checkoutDescribesNoSubmoduleFiles() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-git-"));
			Path project = projectWithSubmodule(root);
			Path submodule = project.resolve("module");
			Git git = new Git(project);
			MarkerPrograms programs = new MarkerPrograms(root.resolve("ran"));
			programs.nameAsFilter(submodule, "nested", "*.md");
			// Has Git read the file again, which runs the filter
			Files.setLastModifiedTime(submodule.resolve("part.md"), FileTime.from(Instant.parse("2030-01-01T00:00:00Z")));

			git.status("checkout", "--detach", "HEAD");

			requireThat(programs.ran(), "ran").isEmpty();
		}
	}

	/**
	 * Creates a repository whose commit holds the submodule {@code module}, which holds the committed file
	 * {@code part.md}, and a {@code .gitmodules} that has Git report every change of the submodule.
	 *
	 * @param root the folder that receives the repository
	 * @return the repository's work tree
	 * @throws IOException if the repository cannot be created
	 */
	private static Path projectWithSubmodule(Path root) throws IOException
	{
		Path project = GitWorkTrees.create(root.resolve("project"));
		Path submodule = GitWorkTrees.create(project.resolve("module"));
		Files.writeString(submodule.resolve("part.md"), "part", UTF_8);
		GitWorkTrees.recordFiles(submodule);
		// Overrides "diff.ignoreSubmodules", so only the command line keeps Git out of the submodule
		Files.writeString(project.resolve(".gitmodules"),
			"[submodule \"module\"]\n\tpath = module\n\turl = ./module\n\tignore = none\n", UTF_8);
		Git git = new Git(project);
		git.run("add", "module", ".gitmodules");
		GitWorkTrees.commit(project, "add module");
		return project;
	}

	/**
	 * Stages a change of a file in a repository whose ref {@code MERGE_AUTOSTASH} holds a stash of another change of
	 * that file, and names a merge driver for the file.
	 *
	 * @param project  the repository's work tree
	 * @param programs records whether the merge driver ran
	 * @throws IOException if the repository cannot be prepared
	 */
	private static void stageCommitWithPendingAutostash(Path project, MarkerPrograms programs) throws IOException
	{
		Path file = Files.writeString(project.resolve("merged.txt"), "first\n2\n3\n4\nlast\n", UTF_8);
		GitWorkTrees.recordFiles(project);
		// The stash and the commit change different lines, so applying the stash after the commit merges the two
		Git unrestricted = GitWorkTrees.inTestRepository(project);
		Files.writeString(file, "stashed\n2\n3\n4\nlast\n", UTF_8);
		String stash = unrestricted.lines("stash", "create").getFirst();
		unrestricted.run("update-ref", "MERGE_AUTOSTASH", stash);
		Files.writeString(file, "first\n2\n3\n4\ncommitted\n", UTF_8);
		Git git = new Git(project);
		git.run("add", "--all");
		git.run("config", "merge.marker.driver", programs.command("driver"));
		MarkerPrograms.addAttributes(project, "merged.txt merge=marker");
	}

	/**
	 * Records what a repository's index holds as a commit without a parent, and moves the head to it.
	 *
	 * @param git the repository's Git
	 * @throws IOException if Git fails
	 */
	private static void commitIndex(Git git) throws IOException
	{
		String tree = git.run("write-tree").strip();
		String commit = git.run("commit-tree", tree, "-m", "files").strip();
		git.run("update-ref", "HEAD", commit);
	}

	/**
	 * Creates an empty repository whose Git processes see neither the user's nor the system's configuration.
	 *
	 * @param cleanup deletes the repository when the test ends
	 * @return Git for the repository
	 * @throws IOException if the repository cannot be created
	 */
	private static Git repository(TemporaryDirectories cleanup) throws IOException
	{
		Path directory = cleanup.add(Files.createTempDirectory("cat-git-"));
		Git git = new Git(directory, isolatedEnvironment(directory), CodeLoadingVariables::start);
		git.run("init", "--quiet");
		return git;
	}

	/**
	 * Creates the environment of Git processes that see neither the user's nor the system's configuration, but a home
	 * folder that the test owns.
	 *
	 * @param directory the folder that receives the home folder
	 * @return the environment
	 * @throws IOException if the home folder cannot be created
	 */
	private static Map<String, String> isolatedEnvironment(Path directory) throws IOException
	{
		Map<String, String> environment = new HashMap<>();
		String path = System.getenv("PATH");
		if (path != null)
			environment.put("PATH", path);
		String systemRoot = System.getenv("SystemRoot");
		if (systemRoot != null)
			environment.put("SystemRoot", systemRoot);
		Path home = Files.createDirectory(directory.resolve("home"));
		environment.put("HOME", home.toString());
		environment.put("USERPROFILE", home.toString());
		environment.put("XDG_CONFIG_HOME", home.toString());
		environment.put("GIT_CONFIG_NOSYSTEM", "1");
		return environment;
	}

	/**
	 * Stands in for a program that writes more to one of its output pipes than the pipe holds before it writes its other
	 * output. As {@link Process} documents, such a program blocks until its reader reads the filled pipe, so the other
	 * output arrives only after the filled one was read to its end. A reader that reads the other one first gets a
	 * failure in place of waiting forever.
	 * <p>
	 * <b>Thread Safety:</b> Each stream may be read on a thread of its own.
	 */
	private static final class FullPipeProcess extends Process
	{
		/**
		 * Opens when the output that the program filled was read to its end.
		 */
		private final CountDownLatch drained = new CountDownLatch(1);
		private final InputStream stdout;
		private final InputStream stderr;

		/**
		 * Creates the process.
		 *
		 * @param fillsStderr {@code true} if the program fills its stderr, or {@code false} if it fills its stdout
		 */
		private FullPipeProcess(boolean fillsStderr)
		{
			if (fillsStderr)
			{
				stdout = afterDrained("standard output");
				stderr = drainable("standard error");
			}
			else
			{
				stdout = drainable("standard output");
				stderr = afterDrained("standard error");
			}
		}

		/**
		 * Returns the output of the pipe that the program filled.
		 *
		 * @param text what the program wrote
		 * @return a stream whose end lets the program write its other output
		 */
		private InputStream drainable(String text)
		{
			return new FilterInputStream(new ByteArrayInputStream(text.getBytes(UTF_8)))
			{
				@Override
				public int read(byte[] buffer, int offset, int length) throws IOException
				{
					int count = super.read(buffer, offset, length);
					if (count == -1)
						drained.countDown();
					return count;
				}
			};
		}

		/**
		 * Returns the output that the program writes after it wrote the whole of the other one.
		 *
		 * @param text what the program writes
		 * @return a stream that delivers nothing until the other output was read to its end
		 */
		private InputStream afterDrained(String text)
		{
			return new FilterInputStream(new ByteArrayInputStream(text.getBytes(UTF_8)))
			{
				@Override
				public int read(byte[] buffer, int offset, int length) throws IOException
				{
					try
					{
						if (!drained.await(10, TimeUnit.SECONDS))
							throw new IOException("The program blocks on its other output, which no one reads");
					}
					catch (InterruptedException e)
					{
						Thread.currentThread().interrupt();
						throw new IOException("Interrupted while waiting for the program", e);
					}
					return super.read(buffer, offset, length);
				}
			};
		}

		@Override
		public OutputStream getOutputStream()
		{
			return OutputStream.nullOutputStream();
		}

		@Override
		public InputStream getInputStream()
		{
			return stdout;
		}

		@Override
		public InputStream getErrorStream()
		{
			return stderr;
		}

		@Override
		public int waitFor()
		{
			return 0;
		}

		@Override
		public int exitValue()
		{
			return 0;
		}

		@Override
		public void destroy()
		{
			// The process runs nothing
		}
	}
}
