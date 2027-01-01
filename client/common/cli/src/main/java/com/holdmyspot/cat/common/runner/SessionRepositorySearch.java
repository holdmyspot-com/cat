package com.holdmyspot.cat.common.runner;

import com.holdmyspot.cat.common.ExecutableFiles;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.TemporaryDirectories;

import java.io.IOException;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.BiPredicate;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

/**
 * Searches the repository of a session's project for files that a resume denies the session reading. It looks for their
 * paths in every commit of the object store and every index, and for the content of the denied files among the objects
 * of the store. It reads the content of no file that the session that asked for the resume may not read. The session
 * can write that repository, so the search runs no program that it names, reads only files
 * below its {@code .git} folder, and refuses a repository that it cannot read completely. Git runs with an empty home
 * that each search creates below {@code .cat/search-homes} in the user's home directory and deletes when it ends.
 */
public final class SessionRepositorySearch
{
	/**
	 * The most commits that one Git command lists, which keeps its command line within what every platform accepts.
	 */
	private static final int COMMITS_PER_COMMAND = 200;
	/**
	 * An object ID under either of Git's hash algorithms, SHA-1 or SHA-256.
	 */
	static final Pattern OBJECT_ID = Pattern.compile("[0-9a-f]{40}|[0-9a-f]{64}");
	/**
	 * One entry that {@code git ls-tree -r} writes: the mode and path of a file or of a submodule.
	 */
	private static final Pattern TREE_ENTRY = Pattern.compile("(?<mode>[0-7]{6}) (?:blob|commit) [0-9a-f]+\t(?<path>.*)",
		Pattern.DOTALL);
	/**
	 * One entry that {@code git ls-files --stage} writes: the file's mode and its path.
	 */
	private static final Pattern STAGED_ENTRY = Pattern.compile("(?<mode>[0-7]{6}) [0-9a-f]+ [0-3]\t(?<path>.*)",
		Pattern.DOTALL);
	/**
	 * One line that {@code git cat-file --batch-check} writes in the format {@code %(objecttype) %(objectname)}.
	 */
	private static final Pattern OBJECT_LINE = Pattern.compile(
		"(?<type>commit|tree|blob|tag) (?<id>[0-9a-f]{40}|[0-9a-f]{64})");
	/**
	 * What separates the names of a path that Git lists.
	 */
	private static final Pattern SEPARATOR = Pattern.compile("/");
	/**
	 * What separates the names of such a path on Windows, which also reads a backslash as a separator.
	 */
	private static final Pattern WINDOWS_SEPARATOR = Pattern.compile("[/\\\\]");
	/**
	 * The folder below the user's home directory in which each search creates the home of its Git. It lies outside every
	 * folder that CAT lets a sandboxed session write.
	 */
	private static final Path SEARCH_HOMES = Path.of(".cat/search-homes");
	/**
	 * The largest block of memory that the search's Git may allocate at once, in the form of Git's
	 * {@code GIT_ALLOC_LIMIT}, which stops Git at an object that the session made to exhaust memory. It does not bound
	 * what Git holds in total: the search does that by having Git list one tree at a time and print each file as it
	 * reaches it, and by refusing a configuration file or an index that would have Git hold far more than it reads.
	 */
	private static final String GIT_ALLOCATION_LIMIT = "512m";
	private final Path project;
	private final Map<String, String> parentEnvironment;
	private final ExecutableFiles executables;
	private final Platform platform;
	/**
	 * Indicates whether a denied place covers a path of the repository that differs from it in letter case, because the
	 * platform's files do.
	 */
	private final boolean ignoresCase;
	private final Clock clock;
	private final Limits limits;
	/**
	 * Indicates whether the search can leave out a file's content, given the real path of the denied file or folder and
	 * the real path of a file or folder that is it or lies below it. The search looks for no content at or below a path
	 * that it can leave out.
	 */
	private final BiPredicate<Path, Path> isSettled;
	/**
	 * Indicates whether the session that asked for the resume may read the file at a real path. The search reads the
	 * content of no other file, so that its result cannot tell that session what such a file holds.
	 */
	private final Predicate<Path> mayRead;

	/**
	 * Creates a search.
	 *
	 * @param project           the session's project folder
	 * @param parentEnvironment the environment of the process that resumes the session
	 * @param executables       starts Git
	 * @param platform          the platform whose comparison of file names the search uses, which is letter case ignored
	 *                          on macOS and Windows, and whose home variable names the user's home directory in
	 *                          {@code parentEnvironment}
	 * @param clock             tells the time by which the search must end
	 * @param limits            how much one search may do
	 * @param isSettled         indicates whether the search can leave out the content of a path, given the real path of
	 *                          a denied file or folder and a real path that is it or lies below it, such as because the
	 *                          session has never been able to read that path
	 * @param mayRead           indicates whether the session that asked for the resume may read the file at a real path
	 * @throws NullPointerException if any argument is null
	 */
	public SessionRepositorySearch(Path project, Map<String, String> parentEnvironment, ExecutableFiles executables,
		Platform platform, Clock clock, Limits limits, BiPredicate<Path, Path> isSettled, Predicate<Path> mayRead)
	{
		requireThat(project, "project").isNotNull();
		requireThat(parentEnvironment, "parentEnvironment").isNotNull();
		requireThat(executables, "executables").isNotNull();
		requireThat(platform, "platform").isNotNull();
		requireThat(clock, "clock").isNotNull();
		requireThat(limits, "limits").isNotNull();
		requireThat(isSettled, "isSettled").isNotNull();
		requireThat(mayRead, "mayRead").isNotNull();

		this.project = project;
		this.parentEnvironment = parentEnvironment;
		this.executables = executables;
		this.platform = platform;
		this.ignoresCase = platform.isMacos() || platform.isWindows();
		this.clock = clock;
		this.limits = limits;
		this.isSettled = isSettled;
		this.mayRead = mayRead;
	}

	/**
	 * Finds which of the places, and which of the denied files' content, the repository holds. A commit counts whether
	 * or not a ref or a reflog entry reaches it. The search ends at the first file that it finds at a place, and at the
	 * first object that holds a denied file's content, so the result names only what it found up to then. With no place
	 * and no denied file, nothing is searched. Nothing of the repository is searched either when a file of
	 * {@code deniedFiles} or {@code catDeniedFiles} that the search cannot leave out is one that the session that asked
	 * for the resume may not read.
	 *
	 * @param places           the places of the repository to look at
	 * @param deniedFiles      the files and folders that the resume's caller newly denies the session reading, and the
	 *                         login and key files, whose content is looked for
	 * @param catDeniedFiles   the files and folders that only CAT's own options newly deny the session reading, whose
	 *                         content is looked for unless a file of {@code suppliedFiles} holds it too
	 * @param catDeniedFolders the folders that CAT itself chose to hide and newly denies the session reading, whose
	 *                         content is looked for as that of {@code catDeniedFiles} is, except that what the session
	 *                         that asked for the resume may not read in them is neither read nor looked for
	 * @param suppliedFiles    the files and folders whose content the session was given, such as the copy of its project
	 *                         that its start made and its evidence
	 * @param isWithheld       indicates whether the start withheld the session's project's file at a path, with
	 *                         {@code /} between names, from the session, so that the content of the file there now is not
	 *                         looked for
	 * @return what the repository holds
	 * @throws IOException if the search cannot tell what the repository holds; its message holds nothing that Git
	 *                     printed
	 */
	public Findings find(Collection<Place> places, Collection<Path> deniedFiles, Collection<Path> catDeniedFiles,
		Collection<Path> catDeniedFolders, Collection<Path> suppliedFiles, Predicate<String> isWithheld)
		throws IOException
	{
		Findings findings = new Findings(new LinkedHashSet<>(), new LinkedHashSet<>(), new LinkedHashSet<>(),
			new LinkedHashSet<>());
		if (places.isEmpty() && deniedFiles.isEmpty() && catDeniedFiles.isEmpty() && catDeniedFolders.isEmpty())
			return findings;

		SearchDeadline deadline = new SearchDeadline(clock, limits.time());
		try
		{
			// Looked at before the repository, so that the outcome does not depend on what the repository holds
			List<Path> newlyDenied = new ArrayList<>(deniedFiles);
			newlyDenied.addAll(catDeniedFiles);
			findings.uncompared().addAll(DeniedBlobs.findUncomparable(project, newlyDenied, isWithheld, isSettled, mayRead,
				deadline));
			if (!findings.uncompared().isEmpty())
				return findings;
			List<String> gitFolders = SearchableRepository.findGitFolders(project, deadline);
			Path searchHomes = Files.createDirectories(platform.homeDirectory(parentEnvironment).resolve(SEARCH_HOMES));
			try (TemporaryDirectories scratch = new TemporaryDirectories())
			{
				Path searchHome = scratch.add(Files.createTempDirectory(searchHomes, "search-"));
				SearchGit git = createGit(searchHome, deadline);
				SearchableRepository.requireOwnSettings(git, project, gitFolders);
				for (String gitFolder : gitFolders)
					requireReadableHistory(git, gitFolder);
				Map<String, Path> deniedById = DeniedBlobs.findIds(git, project, deniedFiles, isWithheld, isSettled,
					mayRead, deadline);
				List<Path> catDenied = new ArrayList<>(catDeniedFiles);
				catDenied.addAll(catDeniedFolders);
				Map<String, Path> catById = DeniedBlobs.findIds(git, project, catDenied, isWithheld, isSettled, mayRead,
					deadline);
				// CAT's folders hold copies of what sessions were given, which the resume does not keep from this one
				if (!catById.isEmpty())
				{
					catById.keySet().removeAll(DeniedBlobs.findIds(git, project, suppliedFiles, _ -> false,
						(_, path) -> !Files.isReadable(path), mayRead, deadline).keySet());
				}
				catById.forEach(deniedById::putIfAbsent);
				findObjects(git, places, deniedById, findings);
				// Git lists every entry of an index that it is given no path for
				if (!places.isEmpty())
				{
					SearchableIndex.requirePlainIndexes(project, gitFolders, limits.entries(), deadline);
					for (String gitFolder : gitFolders)
						findStaged(git, gitFolder, places, findings.staged());
				}
			}
		}
		catch (SearchStop _)
		{
			return findings;
		}
		catch (FileSystemException e)
		{
			throw new SearchRefusal("CAT cannot access " + e.getFile(), e);
		}
		return findings;
	}

	/**
	 * Creates the access to Git of one search, with a home that holds nothing and with an environment that keeps Git from
	 * reading the system's, the user's and the session's configuration, which could have it write files.
	 *
	 * @param searchHome an empty folder of this search, outside every folder that a session can write
	 * @param deadline   the time by which the search must end
	 * @return the access
	 * @throws IOException if the home or the empty configuration file cannot be created
	 */
	private SearchGit createGit(Path searchHome, SearchDeadline deadline) throws IOException
	{
		Path home = Files.createDirectory(searchHome.resolve("home"));
		Path globalConfiguration = Files.createFile(searchHome.resolve("gitconfig"));
		Map<String, String> environment = HarnessProjectRepository.environment(parentEnvironment, home);
		environment.put("USERPROFILE", home.toString());
		environment.put("XDG_CONFIG_HOME", home.toString());
		environment.put("GIT_CONFIG_GLOBAL", globalConfiguration.toString());
		environment.put("GIT_CEILING_DIRECTORIES", searchHome.toString());
		// Git writes a trace to the file that these variables, or else its configuration, name
		environment.put("GIT_TRACE2", "0");
		environment.put("GIT_TRACE2_EVENT", "0");
		environment.put("GIT_TRACE2_PERF", "0");
		environment.put("GIT_ALLOC_LIMIT", GIT_ALLOCATION_LIMIT);
		return new SearchGit(project, home, environment, executables, deadline, limits.entries());
	}

	/**
	 * Indicates whether a path is a folder or lies below it.
	 *
	 * @param path   a path in the repository
	 * @param folder another path in the repository
	 * @return {@code true} if {@code path} is {@code folder} or lies below it
	 */
	static boolean isAtOrBelow(String path, String folder)
	{
		return path.equals(folder) || path.startsWith(folder + "/");
	}

	/**
	 * Requires that Git can follow every ref and reflog entry to the start of its history, so that a missing commit or
	 * an unreadable reflog does not go unnoticed.
	 *
	 * @param git       runs Git on the project
	 * @param gitFolder the Git folder whose refs and reflogs are followed
	 * @throws IOException if they cannot be followed
	 */
	private static void requireReadableHistory(SearchGit git, String gitFolder) throws IOException
	{
		git.forEachLine("read the history of " + gitFolder + " of the session's project", _ ->
		{
		}, List.of("-c", "core.commitGraph=false", "--git-dir=" + gitFolder, "--work-tree=.", "--no-replace-objects",
			"rev-list", "--all", "--reflog", "--quiet"));
	}

	/**
	 * Finds the files that an index holds at the places.
	 *
	 * @param git       runs Git on the project
	 * @param gitFolder the Git folder whose index is listed
	 * @param places    the places to list
	 * @param staged    receives the first regular file, under each place that covers it
	 * @throws IOException if the index cannot be listed, or it holds a file at a place
	 */
	private void findStaged(SearchGit git, String gitFolder, Collection<Place> places, Set<HeldEntry> staged)
		throws IOException
	{
		// With more than one thread, Git reads entries from the positions that the index records, which can differ from
		// those at which CAT's check of the index read them
		List<String> arguments = new ArrayList<>(List.of("-c", "index.threads=false", "--git-dir=" + gitFolder,
			"--work-tree=.", "--no-replace-objects", "ls-files", "--stage", "-z"));
		appendPlaces(arguments, places);
		git.forEachNulRecord("list the index of " + gitFolder + " of the session's project", record ->
		{
			Matcher entry = STAGED_ENTRY.matcher(record);
			if (!entry.matches())
				throw refuseUnlisted(gitFolder);
			addRegularFile(staged, entry.group("mode"), entry.group("path"), gitFolder, places);
		}, arguments);
	}

	/**
	 * Lists every object of the store, finds the content of the denied files among its blobs, and finds the files that
	 * the trees of its commits hold at the places.
	 *
	 * @param git        runs Git on the project
	 * @param places     the places to list
	 * @param deniedById the denied path by the ID of each blob that it holds
	 * @param findings   receives what the store holds
	 * @throws IOException if the objects cannot be listed, or a commit holds a file at a place
	 */
	private void findObjects(SearchGit git, Collection<Place> places, Map<String, Path> deniedById, Findings findings)
		throws IOException
	{
		List<String> commits = new ArrayList<>(COMMITS_PER_COMMAND);
		Set<String> listedTrees = new HashSet<>();
		git.forEachLine("list the objects of the session's project", line ->
		{
			Matcher object = OBJECT_LINE.matcher(line);
			if (!object.matches())
				throw refuseUnlisted(".git");
			String type = object.group("type");
			Path denied = deniedById.get(object.group("id"));
			if (type.equals("blob") && denied != null)
			{
				findings.stored().add(denied);
				// One such object refuses the resume, so the search reads no more of what the repository holds
				throw new SearchStop();
			}
			if (type.equals("commit") && !places.isEmpty())
			{
				commits.add(object.group("id"));
				if (commits.size() == COMMITS_PER_COMMAND)
				{
					findCommitted(git, commits, places, listedTrees, findings.committed());
					commits.clear();
				}
			}
		}, List.of("--git-dir=.git", "--work-tree=.", "--no-replace-objects", "cat-file", "--batch-all-objects",
			"--unordered", "--buffer", "--batch-check=%(objecttype) %(objectname)"));
		if (!commits.isEmpty())
			findCommitted(git, commits, places, listedTrees, findings.committed());
	}

	/**
	 * Finds the files that the trees of commits hold at the places. A tree that an earlier commit holds too is not listed
	 * again.
	 *
	 * @param git         runs Git on the project
	 * @param commits     the IDs of the commits
	 * @param places      the places to list
	 * @param listedTrees the IDs of the trees that have been listed, which receives those that this method lists
	 * @param committed   receives the first regular file, under each place that covers it
	 * @throws IOException if the commits' trees cannot be listed, or one holds a file at a place
	 */
	private void findCommitted(SearchGit git, List<String> commits, Collection<Place> places, Set<String> listedTrees,
		Set<HeldEntry> committed) throws IOException
	{
		for (String tree : findTrees(git, commits))
		{
			if (listedTrees.add(tree))
				listTree(git, tree, places, committed);
		}
	}

	/**
	 * Finds the tree of each commit.
	 *
	 * @param git     runs Git on the project
	 * @param commits the IDs of the commits
	 * @return the ID of each commit's tree, in the order of the commits
	 * @throws IOException if Git cannot name the tree of each commit
	 */
	private static List<String> findTrees(SearchGit git, List<String> commits) throws IOException
	{
		// A commit graph, which the session can write, would give Git another tree for a commit
		List<String> arguments = new ArrayList<>(List.of("-c", "core.commitGraph=false", "--git-dir=.git", "--work-tree=.",
			"--no-replace-objects", "rev-parse"));
		for (String commit : commits)
			arguments.add(commit + "^{tree}");
		List<String> trees = new ArrayList<>(commits.size());
		git.forEachLine("find the trees of the commits of the session's project", trees::add, arguments);
		boolean listedEach = trees.size() == commits.size() &&
			trees.stream().allMatch(tree -> OBJECT_ID.matcher(tree).matches());
		if (!listedEach)
			throw refuseUnlisted(".git");
		return trees;
	}

	/**
	 * Finds the files that a tree holds at the places. Git prints each file as it reaches it, so the search ends a
	 * listing that holds more than it may, such as one of trees that reuse each other, before Git has read all of it.
	 *
	 * @param git       runs Git on the project
	 * @param tree      the ID of the tree
	 * @param places    the places to list
	 * @param committed receives the first regular file, under each place that covers it
	 * @throws IOException if the tree cannot be listed, or it holds a file at a place
	 */
	private void listTree(SearchGit git, String tree, Collection<Place> places, Set<HeldEntry> committed)
		throws IOException
	{
		List<String> arguments = new ArrayList<>(List.of("--git-dir=.git", "--work-tree=.", "--no-replace-objects",
			"ls-tree", "-r", "-z", tree));
		// "ls-tree" cannot ignore the letter case of names, so where the platform does, it lists the whole tree
		if (!ignoresCase)
			appendPlaces(arguments, places);
		git.forEachNulRecord("list the commits of the session's project", record ->
		{
			Matcher entry = TREE_ENTRY.matcher(record);
			if (!entry.matches())
				throw refuseUnlisted(".git");
			String file = entry.group("path");
			if (places.stream().anyMatch(place -> covers(place.path(), file)))
				addRegularFile(committed, entry.group("mode"), file, ".git", places);
		}, arguments);
	}

	/**
	 * Limits a listing to the places.
	 *
	 * @param arguments the command, which receives the places as its paths
	 * @param places    the places
	 */
	private void appendPlaces(List<String> arguments, Collection<Place> places)
	{
		String magic = ":(top,literal)";
		if (ignoresCase)
			magic = ":(top,literal,icase)";
		arguments.add("--");
		for (Place place : places)
			arguments.add(magic + place.path());
	}

	/**
	 * Records a listed entry that is a regular file and ends the search at the first one that a place does not withhold.
	 *
	 * @param entries   receives that entry under each place that covers it and does not withhold it
	 * @param mode      the entry's mode
	 * @param file      the entry's path
	 * @param gitFolder the Git folder that listed it
	 * @param places    the places that were searched
	 * @throws SearchRefusal if the entry's path has a {@code ..} part, or no place covers the entry
	 * @throws SearchStop    if a place that covers the entry does not withhold it
	 */
	private void addRegularFile(Set<HeldEntry> entries, String mode, String file, String gitFolder,
		Collection<Place> places) throws SearchRefusal, SearchStop
	{
		// A tree or an index that the session made can name "..", which would lead the checks of the path to another file
		if (hasParentPart(file))
			throw new SearchRefusal(gitFolder + " of the session's project lists a path with a \"..\" part");
		List<Place> matching = places.stream().filter(place -> covers(place.path(), file)).toList();
		if (matching.isEmpty())
			throw refuseUnlisted(gitFolder);
		if (!mode.startsWith("100"))
			return;
		for (Place place : matching)
		{
			if (!place.isWithheld().test(file))
				entries.add(new HeldEntry(place.denied(), file));
		}
		// One such file refuses the resume, so the search reads and keeps no more of what the repository holds
		if (!entries.isEmpty())
			throw new SearchStop();
	}

	/**
	 * Indicates whether a path has a {@code ..} part, as the platform separates names.
	 *
	 * @param file a path in the repository
	 * @return {@code true} if one of its names is {@code ..}
	 */
	private boolean hasParentPart(String file)
	{
		Pattern separator = SEPARATOR;
		if (platform.isWindows())
			separator = WINDOWS_SEPARATOR;
		return separator.splitAsStream(file).anyMatch(".."::equals);
	}

	/**
	 * Indicates whether a searched place covers a path, as the platform compares names.
	 *
	 * @param place the place
	 * @param file  a path in the repository
	 * @return {@code true} if the path is the place or lies below it
	 */
	private boolean covers(String place, String file)
	{
		if (ignoresCase)
			return isAtOrBelow(file.toLowerCase(Locale.ROOT), place.toLowerCase(Locale.ROOT));
		return isAtOrBelow(file, place);
	}

	/**
	 * Refuses output that the search cannot read.
	 *
	 * @param gitFolder the Git folder that Git read
	 * @return the refusal
	 */
	private static SearchRefusal refuseUnlisted(String gitFolder)
	{
		return new SearchRefusal("Git did not list everything that " + gitFolder + " of the session's project holds");
	}

	/**
	 * A place of the repository at which a file is one that the resume denies.
	 *
	 * @param path       the path in the repository, with {@code /} between names, which covers the files below it
	 * @param denied     the denied path that the place stands for, as the resume names it
	 * @param isWithheld indicates whether the start withheld the file at a path that the place covers from the session,
	 *                   so that what the repository holds there does not count
	 */
	public record Place(String path, Path denied, Predicate<String> isWithheld)
	{
		/**
		 * Creates a place.
		 *
		 * @param path       the path in the repository, with {@code /} between names, which covers the files below it
		 * @param denied     the denied path that the place stands for, as the resume names it
		 * @param isWithheld indicates whether the start withheld the file at a path that the place covers from the
		 *                   session, so that what the repository holds there does not count
		 * @throws NullPointerException     if any argument is null
		 * @throws IllegalArgumentException if {@code path} is blank
		 */
		public Place
		{
			requireThat(path, "path").isNotBlank();
			requireThat(denied, "denied").isNotNull();
			requireThat(isWithheld, "isWithheld").isNotNull();
		}
	}

	/**
	 * How much one search may do before it is refused.
	 *
	 * @param time    how long the search may take
	 * @param entries the most entries that the search reads from what Git lists
	 */
	public record Limits(Duration time, int entries)
	{
		/**
		 * The limits of a resume's search: far more than searching a large repository takes, so that only a search that
		 * would not end reaches them.
		 */
		public static final Limits DEFAULT = new Limits(Duration.ofMinutes(5), 10_000_000);

		/**
		 * Creates limits.
		 *
		 * @param time    how long the search may take
		 * @param entries the most entries that the search reads from what Git lists
		 * @throws NullPointerException     if {@code time} is null
		 * @throws IllegalArgumentException if {@code time} or {@code entries} are not positive
		 */
		public Limits
		{
			requireThat(time, "time").isGreaterThan(Duration.ZERO);
			requireThat(entries, "entries").isPositive();
		}
	}

	/**
	 * A regular file that the repository holds at a place.
	 *
	 * @param denied the denied path that the place stands for
	 * @param file   the file's path in the repository
	 */
	public record HeldEntry(Path denied, String file)
	{
	}

	/**
	 * What the search found in the repository before it ended.
	 *
	 * @param committed  files that a commit holds
	 * @param staged     files that an index holds
	 * @param stored     denied files whose content the object store holds
	 * @param uncompared denied files and folders that hold a file that the search cannot leave out and that the session
	 *                   that asked for the resume may not read; when there is one, nothing of the repository was searched
	 */
	public record Findings(Set<HeldEntry> committed, Set<HeldEntry> staged, Set<Path> stored, Set<Path> uncompared)
	{
	}
}
