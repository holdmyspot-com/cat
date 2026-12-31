package com.holdmyspot.cat.common.runner;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.file.FileVisitOption.FOLLOW_LINKS;
import static java.nio.file.FileVisitResult.CONTINUE;
import static java.nio.file.FileVisitResult.SKIP_SUBTREE;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static java.nio.file.StandardOpenOption.APPEND;
import static java.nio.file.StandardOpenOption.CREATE;

import com.holdmyspot.cat.common.ExecutableFiles;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.PortablePaths;
import com.holdmyspot.cat.common.SessionIgnore;
import com.holdmyspot.cat.common.StubDirectory;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.git.Git;
import com.holdmyspot.cat.common.secrets.HarnessProjectRepositoryAccess;
import com.holdmyspot.cat.common.secrets.HarnessProjectRepositorySecrets;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.AccessDeniedException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.SortedSet;
import java.util.StringJoiner;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static java.nio.charset.StandardCharsets.UTF_8;

/**
 * Creates the independent Git baseline for a copied harness project.
 */
public final class HarnessProjectRepository
{
	/**
	 * The author and committer date of every baseline commit, in Git's internal format (2000-01-01T00:00:00Z).
	 */
	private static final String BASELINE_DATE = "@946684800 +0000";
	/**
	 * What {@code git log --raw} writes before each path that a commit changed: the old and the new mode, the old and the
	 * new object name, and the kind of change. A new mode that starts with {@code 100} says that the commit holds a
	 * regular file at the path.
	 */
	private static final Pattern RAW_CHANGE_HEADER = Pattern.compile(
		":[0-7]{6} (?<mode>[0-7]{6}) [0-9a-f]+ [0-9a-f]+ [A-Z]");
	/**
	 * What {@code git ls-files --stage -z} writes for each entry of an index: the mode, the object name, the merge stage
	 * and the path. A mode that starts with {@code 100} says that the index holds a regular file at the path.
	 */
	private static final Pattern STAGED_ENTRY = Pattern.compile("(?<mode>[0-7]{6}) [0-9a-f]+ [0-3]\t(?<path>.*)",
		Pattern.DOTALL);

	static
	{
		HarnessProjectRepositorySecrets.setHarnessProjectRepositoryAccess(new HarnessProjectRepositoryAccess()
		{
			@Override
			public Map<String, String> environment(Map<String, String> parentEnvironment, Path gitHome)
			{
				return HarnessProjectRepository.environment(parentEnvironment, gitHome);
			}

			@Override
			public HarnessProjectRepository.Identity identity(String hostName, String hostEmail)
			{
				return HarnessProjectRepository.identity(hostName, hostEmail);
			}

			@Override
			public String identityValue(List<String> command, int exitCode, String output, String error)
				throws IOException
			{
				return HarnessProjectRepository.identityValue(command, exitCode, output, error);
			}
		});
	}

	/**
	 * Makes a copied project a clean repository whose baseline is the copied fixture, apart from its stub directory and
	 * its hidden files, and that never starts background maintenance. Its baseline and later commits use the source
	 * project's Git user name and email, resolved with the parent environment. If either value is missing, both use
	 * {@code CAT fixture <cat-fixture@example.invalid>}. It starts the Git program that {@link Git#program()} returns,
	 * and runs no program that the copied project names, as {@link Git} describes.
	 * <p>
	 * The stub programs stay in the project, but the baseline leaves their directory out, with any link that leads to
	 * it, and the repository ignores them, so that Git neither tracks their files nor reports them as untracked: an agent
	 * that asks Git what the project holds must not be told of the programs that stand in for the real ones.
	 * <p>
	 * A hidden file, such as one that holds a key that the session must not read, stays in the project too, but no commit
	 * and no object of the repository holds its content, so that an agent cannot read it through Git. The repository's
	 * own exclude file names it, so that Git does not list it as untracked unless the project's ignore rules re-include
	 * it. A path of {@code hiddenFiles} that leads to nothing, or to anything that does not lie in the project, hides
	 * nothing.
	 * <p>
	 * The repository also ignores the CAT session directories through its own exclude file, so that CAT, when it opens a
	 * session directory in the project, does not add them to the project's {@code .gitignore}: a change to that file in
	 * the session is the agent's. The baseline still holds every fixture file below those directories.
	 * <p>
	 * A nested repository that has no commit checked out, whose folder {@code git add} refuses, gets a submodule entry
	 * in the baseline as one with a commit does, so the baseline holds none of its files. With no commit for the entry to
	 * name, it names the empty tree. The entry is marked assume-unchanged: Git in this repository reports no change in
	 * the folder, not its removal, and no commit that is made there later.
	 * <p>
	 * A project that already holds an entry named {@code .git} at its top level, in any letter case and of any file
	 * type, is refused before anything is written, because Git run on a supplied entry can write to another repository
	 * or file.
	 *
	 * @param sourceProject     the source project whose Git identity is inherited
	 * @param project           the copied project directory
	 * @param sessionFolder     the owned session folder that may hold setup-only state
	 * @param parentEnvironment the environment resolved by the production entry point
	 * @param executables       runs Git
	 * @param stubDirectory     the directory of {@code project} that holds stub programs, relative to the project,
	 *                          written with {@code /} and valid as {@link StubDirectory#problem(String)} decides, or
	 *                          {@code null} if the project has none
	 * @param hiddenFiles       the files and directories that the repository must not hold
	 * @throws NullPointerException if any of the arguments other than {@code stubDirectory} are null
	 * @throws IOException         if {@code project} already holds a {@code .git} entry, Git cannot resolve the identity
	 *                             or create the independent baseline, or {@code stubDirectory} is not a directory of
	 *                             {@code project}
	 */
	public static void initialize(Path sourceProject, Path project, Path sessionFolder,
		Map<String, String> parentEnvironment, ExecutableFiles executables, String stubDirectory, List<Path> hiddenFiles)
		throws IOException
	{
		requireThat(sourceProject, "sourceProject").isNotNull();
		requireThat(project, "project").isNotNull();
		requireThat(sessionFolder, "sessionFolder").isNotNull();
		requireThat(parentEnvironment, "parentEnvironment").isNotNull();
		requireThat(executables, "executables").isNotNull();
		requireThat(hiddenFiles, "hiddenFiles").isNotNull();

		Optional<Path> gitEntry = findGitEntry(project);
		if (gitEntry.isPresent())
		{
			throw new IOException("CAT creates the session project's Git repository itself, but the project already holds " +
				gitEntry.get() + ". Remove or rename that entry in the project or workspace that it was copied from, then " +
				"launch again.");
		}

		String hostName = readIdentity(sourceProject, parentEnvironment, executables, "user.name");
		String hostEmail = readIdentity(sourceProject, parentEnvironment, executables, "user.email");
		Identity identity = identity(hostName, hostEmail);
		Path root = project.toRealPath();
		List<Path> hidden = findContained(root, hiddenFiles);
		Git git = git(project, sessionFolder, parentEnvironment, executables);
		git.run("init", "--quiet");
		// Before any file is added, so that the baseline commit cannot hold the directory
		if (stubDirectory != null)
			ignore(project, stubDirectory);
		StringBuilder hiddenLines = new StringBuilder();
		for (Path file : hidden)
			hiddenLines.append(excludePattern(root.relativize(file))).append('\n');
		exclude(project, hiddenLines.toString());
		// The project's own ignore rules can re-include an excluded file, so Git takes the baseline while none is there
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path aside = cleanup.add(Files.createTempDirectory(sessionFolder, "hidden-files-"));
			for (int i = 0; i < hidden.size(); ++i)
				Files.move(hidden.get(i), aside.resolve(Integer.toString(i)));
			// "git add" fails on a folder of these, so their entries must be in the index first
			recordCommitlessRepositories(git, root);
			for (List<String> arguments : commands(identity.name(), identity.email()))
				git.run(arguments.toArray(String[]::new));
			for (int i = 0; i < hidden.size(); ++i)
				Files.move(aside.resolve(Integer.toString(i)), hidden.get(i));
		}
		// After the baseline commit, so that it holds the fixture's own files below the CAT session directories
		exclude(project, SessionIgnore.ENTRY + "\n");
	}

	/**
	 * Finds the files that a session project's repository holds at or below some paths. It searches every commit that
	 * {@code HEAD}, a ref or a reflog entry reaches, without replacement objects, and every index: the repository's own
	 * and that of each linked worktree that the repository holds a folder for, also one whose worktree is gone. It runs
	 * no program that the repository names, as {@link Git} describes. A symbolic link holds no file.
	 *
	 * @param project           the session's copied project, whose {@code .git} folder holds the repository
	 * @param sessionFolder     the nested session's folder, in which the Git home is created if it is missing
	 * @param parentEnvironment the environment resolved by the production entry point
	 * @param executables       runs Git
	 * @param paths             the paths to search, relative to the project and written with {@code /}
	 * @return the files
	 * @throws IOException if the project has no {@code .git} folder, or Git cannot read the whole history and every index
	 */
	static HeldFiles findHeldFiles(Path project, Path sessionFolder, Map<String, String> parentEnvironment,
		ExecutableFiles executables, Collection<String> paths) throws IOException
	{
		Set<String> committed = new LinkedHashSet<>();
		Set<String> staged = new LinkedHashSet<>();
		HeldFiles held = new HeldFiles(committed, staged);
		// Git lists every path when it is given none
		if (paths.isEmpty())
			return held;
		// A .git file or link would let the session choose which repository answers
		Path repository = project.resolve(".git");
		if (!Files.isDirectory(repository, NOFOLLOW_LINKS))
			throw new IOException("The session's project holds no repository at " + repository);
		// Git can leave a reflog that it cannot read out of a history without saying so, and still succeed
		requireReadable(repository.resolve("logs"));
		Path worktrees = repository.resolve("worktrees");
		requireReadable(worktrees);

		List<String> gitDirectories = new ArrayList<>(List.of(".git"));
		// A linked worktree's commits can be reached only through its own folder once its "gitdir" file is gone
		if (!Files.notExists(worktrees))
		{
			try (Stream<Path> folders = Files.list(worktrees))
			{
				folders.filter(Files::isDirectory).sorted().
					forEach(linked -> gitDirectories.add(".git/worktrees/" + linked.getFileName()));
			}
		}
		Git git = git(project, sessionFolder, parentEnvironment, executables);
		for (String gitDirectory : gitDirectories)
		{
			addCommitted(committed, git, gitDirectory, paths);
			addStaged(staged, git, gitDirectory, paths);
		}
		return held;
	}

	/**
	 * Indicates whether a path of a repository is a given path or lies below it.
	 *
	 * @param path   the path, relative to the repository's top-level directory and written with {@code /}
	 * @param folder the given path, written in the same way
	 * @return {@code true} if it is or does
	 */
	static boolean isAtOrBelow(String path, String folder)
	{
		return path.equals(folder) || path.startsWith(folder + "/");
	}

	/**
	 * Adds the files at or below some paths that a commit holds, of those that {@code HEAD}, a ref or a reflog entry of
	 * one Git directory reaches.
	 *
	 * @param committed    receives the files
	 * @param git          the session project's repository
	 * @param gitDirectory the Git directory, relative to the project
	 * @param paths        the paths to search, relative to the project and written with {@code /}
	 * @throws IOException if Git cannot read the whole history
	 */
	private static void addCommitted(Set<String> committed, Git git, String gitDirectory, Collection<String> paths)
		throws IOException
	{
		List<String> arguments = new ArrayList<>(List.of("-c", "log.follow=false", "--git-dir=" + gitDirectory,
			"--work-tree=.", "--no-replace-objects", "log", "--all", "--reflog", "--full-history", "--root",
			"--diff-merges=separate", "--no-renames", "--no-relative", "--no-show-signature", "--no-color", "--raw",
			"--no-abbrev", "--format=", "-z"));
		String[] fields = list(git, arguments, gitDirectory, paths);
		for (int i = 0; i < fields.length; i += 2)
		{
			Matcher header = RAW_CHANGE_HEADER.matcher(fields[i]);
			// Git's messages arrive with its listing, and one such as about a ref that it cannot read, after which it still
			// succeeds, leaves commits unlisted
			if (!header.matches() || (i + 1) == fields.length)
				throw unlisted(gitDirectory, fields[i]);
			addRegularFile(committed, header.group("mode"), fields[i + 1], gitDirectory, paths);
		}
	}

	/**
	 * Adds the files at or below some paths that the index of one Git directory holds.
	 *
	 * @param staged       receives the files
	 * @param git          the session project's repository
	 * @param gitDirectory the Git directory, relative to the project
	 * @param paths        the paths to search, relative to the project and written with {@code /}
	 * @throws IOException if Git cannot read the whole index
	 */
	private static void addStaged(Set<String> staged, Git git, String gitDirectory, Collection<String> paths)
		throws IOException
	{
		List<String> arguments = new ArrayList<>(List.of("--git-dir=" + gitDirectory, "--work-tree=.", "ls-files",
			"--stage", "-z"));
		for (String field : list(git, arguments, gitDirectory, paths))
		{
			Matcher entry = STAGED_ENTRY.matcher(field);
			if (!entry.matches())
				throw unlisted(gitDirectory, field);
			addRegularFile(staged, entry.group("mode"), entry.group("path"), gitDirectory, paths);
		}
	}

	/**
	 * Runs a Git command that lists what a repository holds at or below some paths.
	 *
	 * @param git          the session project's repository
	 * @param arguments    the command's arguments before the paths, ending with those that make it separate what it
	 *                     writes with null characters; this method appends the paths
	 * @param gitDirectory the Git directory that the command reads, relative to the project
	 * @param paths        the paths, relative to the project and written with {@code /}
	 * @return what the command wrote, split at the null characters
	 * @throws IOException if Git fails
	 */
	private static String[] list(Git git, List<String> arguments, String gitDirectory, Collection<String> paths)
		throws IOException
	{
		arguments.add("--");
		for (String path : paths)
			arguments.add(":(top,literal)" + path);
		// Git's output is bounded, and lists only what lies at the searched paths
		Git.Outcome outcome = git.outcome(arguments.toArray(String[]::new));
		if (outcome.status() != 0)
		{
			throw new IOException("Git exited with status " + outcome.status() + " while it read " + gitDirectory +
				" of the session's project");
		}
		if (outcome.output().isEmpty())
			return new String[0];
		return outcome.output().split("\0");
	}

	/**
	 * Adds a path that Git listed to the files, if what Git lists there is a regular file.
	 *
	 * @param files        receives the path
	 * @param mode         the mode that Git listed for the path
	 * @param path         the path
	 * @param gitDirectory the Git directory that Git read, relative to the project
	 * @param paths        the searched paths
	 * @throws IOException if the path is not at or below a searched one
	 */
	private static void addRegularFile(Set<String> files, String mode, String path, String gitDirectory,
		Collection<String> paths) throws IOException
	{
		if (paths.stream().noneMatch(searched -> isAtOrBelow(path, searched)))
			throw unlisted(gitDirectory, path);
		if (mode.startsWith("100"))
			files.add(path);
	}

	/**
	 * Returns the failure of a listing that holds something other than the entries that Git was asked for.
	 *
	 * @param gitDirectory the Git directory that Git read, relative to the project
	 * @param written      what Git wrote
	 * @return the failure
	 */
	private static IOException unlisted(String gitDirectory, String written)
	{
		return new IOException("Git did not list everything that " + gitDirectory + " of the session's project holds: it " +
			"wrote \"" + written + "\"");
	}

	/**
	 * Requires that every file and folder of a folder of a repository be readable, following links.
	 *
	 * @param folder the folder, which need not exist
	 * @throws IOException if one of them cannot be read
	 */
	private static void requireReadable(Path folder) throws IOException
	{
		if (Files.notExists(folder, NOFOLLOW_LINKS))
			return;
		try (Stream<Path> entries = Files.walk(folder, FOLLOW_LINKS))
		{
			Optional<Path> unreadable = entries.filter(entry -> !Files.isReadable(entry)).findFirst();
			if (unreadable.isPresent())
				throw new AccessDeniedException(unreadable.get().toString());
		}
		catch (UncheckedIOException e)
		{
			throw e.getCause();
		}
	}

	/**
	 * Returns access to a repository in a nested session's folder that runs Git with the session's isolated Git home and
	 * without the programs that the repository names.
	 *
	 * @param repository        the repository's working folder
	 * @param sessionFolder     the nested session's folder, in which the Git home is created if it is missing
	 * @param parentEnvironment the environment resolved by the production entry point
	 * @param executables       the runner's executable-file services
	 * @return the access
	 * @throws IOException if the Git home cannot be created
	 */
	static Git git(Path repository, Path sessionFolder, Map<String, String> parentEnvironment,
		ExecutableFiles executables) throws IOException
	{
		Path gitHome = sessionFolder.resolve("git-home");
		Files.createDirectories(gitHome);
		return new Git(repository, environment(parentEnvironment, gitHome), builder ->
		{
			// ProcessBuilder would search this process's PATH for the program, not the PATH that Git runs with
			List<String> command = builder.command();
			command.set(0, Platform.current().findProgram(command.getFirst(), builder.environment()));
			return executables.run(builder);
		});
	}

	/**
	 * Finds a top-level entry of a directory named {@code .git} in any letter case, because a file system that ignores
	 * case opens {@code .GIT} when Git asks for {@code .git}. No link is followed, so an entry of any file type
	 * matches, a link that leads nowhere included.
	 *
	 * @param directory the directory to search
	 * @return the entry's path, one of them if several match, or an empty {@code Optional} if none does
	 * @throws IOException if the directory cannot be read
	 */
	static Optional<Path> findGitEntry(Path directory) throws IOException
	{
		try (Stream<Path> entries = Files.list(directory))
		{
			return entries.filter(entry -> entry.getFileName().toString().equalsIgnoreCase(".git")).findAny();
		}
	}

	/**
	 * Finds the files and directories of a project that a list of paths leads to. A path that leads to nothing, or to
	 * anything that does not lie in the project, adds nothing, and neither does one that leads into a directory that
	 * another path leads to.
	 *
	 * @param project the real path of the project directory
	 * @param paths   the paths
	 * @return the real paths
	 * @throws IOException if a path cannot be resolved
	 */
	private static List<Path> findContained(Path project, List<Path> paths) throws IOException
	{
		SortedSet<Path> targets = new TreeSet<>();
		for (Path path : paths)
		{
			if (!Files.exists(path))
				continue;
			Path target = path.toRealPath();
			boolean liesInProject = target.startsWith(project) && !target.equals(project);
			if (liesInProject)
				targets.add(target);
		}
		List<Path> contained = new ArrayList<>();
		// A directory sorts before what it holds
		for (Path target : targets)
		{
			if (contained.stream().noneMatch(target::startsWith))
				contained.add(target);
		}
		return contained;
	}

	/**
	 * Adds a stub directory to a repository's own exclude file, which no commit holds, so that Git neither adds the
	 * directory's files nor lists them as untracked. Git tracks a link as a file of its own, so each link on the
	 * directory's path is excluded as well as the directory that the path leads to.
	 *
	 * @param project   the repository's top-level directory
	 * @param directory the directory, relative to {@code project} and written with {@code /}
	 * @throws IOException if {@link StubDirectory#resolve(Path, String)} refuses the directory, or a link cannot be read
	 *                     or the exclude file cannot be written
	 */
	private static void ignore(Path project, String directory) throws IOException
	{
		Path root = project.toRealPath();
		try
		{
			StubDirectory.resolve(root, directory);
		}
		catch (IllegalArgumentException e)
		{
			throw new IOException(e.getMessage(), e);
		}
		StringBuilder lines = new StringBuilder();
		// The real path of the part of the directory's path that has been read
		Path current = root;
		for (String name : directory.split("/"))
		{
			Path next = current.resolve(name);
			// A link's line has no final '/', which would make it match a directory only
			if (Files.isSymbolicLink(next))
				lines.append(excludePattern(root.relativize(next))).append('\n');
			current = next.toRealPath();
		}
		lines.append(excludePattern(root.relativize(current))).append("/\n");
		exclude(root, lines.toString());
	}

	/**
	 * Appends lines to a repository's own exclude file, which no commit holds.
	 *
	 * @param project the repository's top-level directory
	 * @param lines   the lines, each ending with a line feed
	 * @throws IOException if the exclude file cannot be written
	 */
	private static void exclude(Path project, String lines) throws IOException
	{
		Path information = Files.createDirectories(project.resolve(".git").resolve("info"));
		// The file that Git created may lack a final line feed
		Files.writeString(information.resolve("exclude"), "\n" + lines, UTF_8, CREATE, APPEND);
	}

	/**
	 * Returns the exclude-file pattern that matches one path of a repository and no other.
	 *
	 * @param path the path, relative to the repository's top-level directory
	 * @return the pattern, without a final {@code /}
	 */
	private static String excludePattern(Path path)
	{
		StringJoiner pattern = new StringJoiner("/", "/", "");
		// A name's characters that Git would read as a pattern are escaped
		for (Path name : path)
			pattern.add(name.toString().replaceAll("[\\[*?\\\\]", "\\\\$0"));
		return pattern.toString();
	}

	/**
	 * Adds a submodule entry to a repository's empty index for each nested repository that
	 * {@link #findCommitlessRepositories(Git, Path)} finds. The entry names the empty tree and is marked
	 * assume-unchanged.
	 *
	 * @param git  the project's repository
	 * @param root the real path of the project directory
	 * @throws IOException if the project cannot be read or Git fails
	 */
	private static void recordCommitlessRepositories(Git git, Path root) throws IOException
	{
		List<String> folders = findCommitlessRepositories(git, root);
		if (folders.isEmpty())
			return;

		// The index is still empty, so this is the ID of the empty tree under the repository's hash algorithm
		String emptyTree = git.run("write-tree").strip();
		for (String folder : folders)
		{
			git.run("update-index", "--add", "--cacheinfo", "160000," + emptyTree + "," + folder);
			// Otherwise, once the folder holds staged files, Git looks for the commit that is checked out there, and
			// "git add --all" and "git commit --all" fail
			git.run("update-index", "--assume-unchanged", "--", folder);
		}
	}

	/**
	 * Finds the nested repositories of a project that have no commit checked out and that Git does not ignore. A
	 * repository inside another nested repository is not found, as {@code git add} does not add it.
	 *
	 * @param git  the project's repository, which holds the ignore rules
	 * @param root the real path of the project directory
	 * @return the folder of each repository, relative to {@code root} and written with {@code /}
	 * @throws IOException if the project cannot be read or Git fails
	 */
	private static List<String> findCommitlessRepositories(Git git, Path root) throws IOException
	{
		List<String> folders = new ArrayList<>();
		Files.walkFileTree(root, new SimpleFileVisitor<>()
		{
			@Override
			public FileVisitResult preVisitDirectory(Path directory, BasicFileAttributes attributes) throws IOException
			{
				if (directory.equals(root))
					return CONTINUE;
				if (directory.getFileName().toString().equals(".git"))
					return SKIP_SUBTREE;
				Path gitEntry = directory.resolve(".git");
				if (!Files.exists(gitEntry, NOFOLLOW_LINKS))
					return CONTINUE;

				Git.Outcome head = git.outcome("--git-dir=" + gitEntry, "rev-parse", "--quiet", "--verify", "HEAD");
				return switch (head.status())
				{
					// A commit is checked out, which "git add" records
					case 0 -> SKIP_SUBTREE;
					case 1 ->
					{
						String folder = PortablePaths.text(root.relativize(directory));
						if (!isIgnored(git, folder))
							folders.add(folder);
						yield SKIP_SUBTREE;
					}
					// Git cannot read a repository here, so "git add" adds the folder's files one by one, or says what is wrong
					case 128 -> CONTINUE;
					default -> throw new IOException("git rev-parse exited with status " + head.status() + " for " + gitEntry +
						": " + head.output());
				};
			}
		});
		return folders;
	}

	/**
	 * Indicates whether a repository's ignore rules ignore a path.
	 *
	 * @param git  the repository
	 * @param path the path, relative to the repository's top-level directory and written with {@code /}
	 * @return {@code true} if Git ignores the path
	 * @throws IOException if Git cannot decide
	 */
	private static boolean isIgnored(Git git, String path) throws IOException
	{
		// "./" keeps Git from reading a name that starts with ':' as a pathspec keyword
		Git.Outcome outcome = git.outcome("check-ignore", "--quiet", "--no-index", "--", "./" + path);
		return switch (outcome.status())
		{
			case 0 -> true;
			case 1 -> false;
			default -> throw new IOException("git check-ignore exited with status " + outcome.status() + " for " + path +
				": " + outcome.output());
		};
	}

	/**
	 * Reads one Git identity value from the source project with the parent's configuration.
	 *
	 * @param sourceProject     the source project directory
	 * @param parentEnvironment the complete parent process environment
	 * @param executables       runs Git
	 * @param key               the Git identity configuration key
	 * @return the configured value, or null when Git reports a missing value with status one and no output
	 * @throws IOException if Git cannot run, fails, or is interrupted
	 */
	private static String readIdentity(Path sourceProject, Map<String, String> parentEnvironment,
		ExecutableFiles executables, String key) throws IOException
	{
		List<String> command = List.of(Git.program(), "config", "--get", key);
		try (Process process = HarnessProcessStarter.start(command, sourceProject, parentEnvironment, executables))
		{
			HarnessStandardError stderr = new HarnessStandardError(process.getErrorStream());
			try
			{
				// A configuration value must be retained intact to pass it as one argument to the copy's git config.
				String output = new String(process.getInputStream().readAllBytes(), UTF_8);
				int exitCode = process.waitFor();
				String error = stderr.await();
				return identityValue(command, exitCode, output, error);
			}
			finally
			{
				stderr.close();
			}
		}
		catch (InterruptedException e)
		{
			Thread.currentThread().interrupt();
			throw new IOException("Interrupted while running Git identity command: " + command, e);
		}
		catch (IOException e)
		{
			throw new IOException("Unable to resolve Git identity using " + command + ": " + e.getMessage(), e);
		}
	}

	/**
	 * Chooses the identity of the copy's commits. The source project's name and email are used. If either value is
	 * missing, both are the fixture's.
	 *
	 * @param hostName  the source project's Git user name, or {@code null} if it has none
	 * @param hostEmail the source project's Git user email, or {@code null} if it has none
	 * @return the identity
	 */
	static Identity identity(String hostName, String hostEmail)
	{
		boolean incompleteIdentity = hostName == null || hostEmail == null;
		if (incompleteIdentity)
			return new Identity("CAT fixture", "cat-fixture@example.invalid");
		return new Identity(hostName, hostEmail);
	}

	/**
	 * Interprets the result of {@code git config --get} for an identity key.
	 *
	 * @param command  the command that ran
	 * @param exitCode the command's exit status
	 * @param output   the command's standard output
	 * @param error    the command's standard error
	 * @return the configured value without its final line feed, or {@code null} if Git reports a missing value with
	 *   status one and no output
	 * @throws IOException if the command failed
	 */
	static String identityValue(List<String> command, int exitCode, String output, String error) throws IOException
	{
		boolean missing = exitCode == 1 && output.isEmpty() && error.isEmpty();
		if (missing)
			return null;
		if (exitCode != 0)
			throw new IOException("Git identity command failed: " + command + ": " + error.strip());
		if (output.endsWith("\n"))
			return output.substring(0, output.length() - 1);
		return output;
	}

	/**
	 * Returns the Git commands that configure the identity of the copy's new repository and create its baseline, in
	 * order.
	 *
	 * @param name  the Git user name
	 * @param email the Git user email
	 * @return the arguments of each command
	 */
	private static List<List<String>> commands(String name, String email)
	{
		return List.of(
			// Detached maintenance outlives the command that starts it and races the deletion of the session folder
			List.of("config", "maintenance.auto", "false"),
			List.of("config", "gc.auto", "0"),
			List.of("config", "user.name", name),
			List.of("config", "user.email", email),
			List.of("add", "--all"),
			List.of("-c", "commit.gpgSign=false", "commit", "--quiet", "--allow-empty", "--no-verify", "-m",
				"CAT fixture baseline"));
	}

	/**
	 * Returns the environment that isolates the baseline's Git commands from the user's configuration. The baseline's
	 * author and committer dates are fixed, so the same fixture and identity always give the same commit hash. The
	 * hash appears in the session's Git status, so a stable hash keeps that text the same from one session to the
	 * next.
	 *
	 * @param parentEnvironment the environment resolved by the production entry point
	 * @param gitHome the session-owned directory that Git uses as its home
	 * @return the Git environment
	 */
	static Map<String, String> environment(Map<String, String> parentEnvironment, Path gitHome)
	{
		Map<String, String> environment = new HashMap<>(HarnessEnvironment.scrub(parentEnvironment));
		environment.put("HOME", gitHome.toString());
		environment.put("GIT_CONFIG_NOSYSTEM", "1");
		environment.put("GIT_TERMINAL_PROMPT", "0");
		environment.put("GIT_AUTHOR_DATE", BASELINE_DATE);
		environment.put("GIT_COMMITTER_DATE", BASELINE_DATE);
		return environment;
	}

	/**
	 * The files that a session project's repository holds, as {@link #findHeldFiles} finds them, each relative to the
	 * project and written with {@code /}.
	 *
	 * @param committed the files that a commit holds
	 * @param staged    the files that an index holds
	 */
	record HeldFiles(Set<String> committed, Set<String> staged)
	{
	}

	/**
	 * The Git identity of the copy's commits.
	 *
	 * @param name  the user name
	 * @param email the user email
	 */
	public record Identity(String name, String email)
	{
	}

	/**
	 * Prevents construction of utility class instances.
	 */
	private HarnessProjectRepository()
	{
	}
}
