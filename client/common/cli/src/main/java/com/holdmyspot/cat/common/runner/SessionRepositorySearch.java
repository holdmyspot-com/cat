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
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiPredicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

/**
 * Searches the repository of a session's project for files that a resume denies the session reading. It looks for their
 * paths in every commit of the object store and every index, and for the content of the denied files among the objects
 * of the store. The session can write that repository, so the search runs no program that it names, reads only files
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
	 * The header that {@code git log --raw} writes ahead of each changed path; the group is the file's new mode.
	 */
	private static final Pattern RAW_CHANGE_HEADER = Pattern.compile(
		":[0-7]{6} (?<mode>[0-7]{6}) [0-9a-f]+ [0-9a-f]+ [A-Z]");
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
	 * The folder below the user's home directory in which each search creates the home of its Git. It lies outside every
	 * folder that CAT lets a sandboxed session write.
	 */
	private static final Path SEARCH_HOMES = Path.of(".cat/search-homes");
	/**
	 * The largest block of memory that the search's Git may allocate at once, in the form of Git's
	 * {@code GIT_ALLOC_LIMIT}. A listing's commits, trees and paths are far smaller, and Git reads a large file in parts,
	 * so only an object that the session made to exhaust memory reaches it.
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
	 * @throws NullPointerException if any argument is null
	 */
	public SessionRepositorySearch(Path project, Map<String, String> parentEnvironment, ExecutableFiles executables,
		Platform platform, Clock clock, Limits limits, BiPredicate<Path, Path> isSettled)
	{
		requireThat(project, "project").isNotNull();
		requireThat(parentEnvironment, "parentEnvironment").isNotNull();
		requireThat(executables, "executables").isNotNull();
		requireThat(platform, "platform").isNotNull();
		requireThat(clock, "clock").isNotNull();
		requireThat(limits, "limits").isNotNull();
		requireThat(isSettled, "isSettled").isNotNull();

		this.project = project;
		this.parentEnvironment = parentEnvironment;
		this.executables = executables;
		this.platform = platform;
		this.ignoresCase = platform.isMacos() || platform.isWindows();
		this.clock = clock;
		this.limits = limits;
		this.isSettled = isSettled;
	}

	/**
	 * Finds which of the places, and which of the denied files' content, the repository holds. A commit counts whether
	 * or not a ref or a reflog entry reaches it. The search ends at the first file that it finds at a place, so the
	 * result names only what it found up to then. With no place and no denied file, nothing is searched.
	 *
	 * @param places         the places of the repository to look at
	 * @param deniedFiles    the files and folders that the resume's caller newly denies the session reading, and the
	 *                       login and key files, whose content is looked for
	 * @param catDeniedFiles the files and folders that only CAT's own options newly deny the session reading, whose
	 *                       content is looked for unless a file of {@code suppliedFiles} holds it too
	 * @param suppliedFiles  the files and folders whose content the session was given, such as the copy of its project
	 *                       that its start made and its evidence
	 * @param withheld       places of the session's project that the start withheld from the session, whose files'
	 *                       content is not looked for
	 * @return what the repository holds
	 * @throws IOException if the search cannot tell what the repository holds; its message holds nothing that Git
	 *                     printed
	 */
	public Findings find(Collection<Place> places, Collection<Path> deniedFiles, Collection<Path> catDeniedFiles,
		Collection<Path> suppliedFiles, Collection<String> withheld) throws IOException
	{
		Findings findings = new Findings(new LinkedHashSet<>(), new LinkedHashSet<>(), new LinkedHashSet<>());
		if (places.isEmpty() && deniedFiles.isEmpty() && catDeniedFiles.isEmpty())
			return findings;

		SearchDeadline deadline = new SearchDeadline(clock, limits.time());
		try
		{
			List<String> gitFolders = SearchableRepository.findGitFolders(project, deadline);
			Path searchHomes = Files.createDirectories(platform.homeDirectory(parentEnvironment).resolve(SEARCH_HOMES));
			try (TemporaryDirectories scratch = new TemporaryDirectories())
			{
				Path searchHome = scratch.add(Files.createTempDirectory(searchHomes, "search-"));
				SearchGit git = createGit(searchHome, deadline);
				SearchableRepository.requireOwnSettings(git, project, gitFolders);
				for (String gitFolder : gitFolders)
					requireReadableHistory(git, gitFolder);
				Map<String, Path> deniedById = DeniedBlobs.findIds(git, project, deniedFiles, withheld, isSettled,
					deadline);
				Map<String, Path> catById = DeniedBlobs.findIds(git, project, catDeniedFiles, withheld, isSettled, deadline);
				// CAT's folders hold copies of what sessions were given, which the resume does not keep from this one
				if (!catById.isEmpty())
				{
					catById.keySet().removeAll(DeniedBlobs.findIds(git, project, suppliedFiles, List.of(),
						(_, path) -> !Files.isReadable(path), deadline).keySet());
				}
				catById.forEach(deniedById::putIfAbsent);
				findObjects(git, places, deniedById, findings);
				// Git lists every entry of an index that it is given no path for
				if (!places.isEmpty())
				{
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
		List<String> arguments = new ArrayList<>(List.of("--git-dir=" + gitFolder, "--work-tree=.", "ls-files", "--stage",
			"-z"));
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
	 * its commits changed at the places.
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
		git.forEachLine("list the objects of the session's project", line ->
		{
			Matcher object = OBJECT_LINE.matcher(line);
			if (!object.matches())
				throw refuseUnlisted(".git");
			String type = object.group("type");
			Path denied = deniedById.get(object.group("id"));
			if (type.equals("blob") && denied != null)
				findings.stored().add(denied);
			if (type.equals("commit") && !places.isEmpty())
			{
				commits.add(object.group("id"));
				if (commits.size() == COMMITS_PER_COMMAND)
				{
					findChanges(git, commits, places, findings.committed());
					commits.clear();
				}
			}
		}, List.of("--git-dir=.git", "--work-tree=.", "cat-file", "--batch-all-objects", "--unordered", "--buffer",
			"--batch-check=%(objecttype) %(objectname)"));
		if (!commits.isEmpty())
			findChanges(git, commits, places, findings.committed());
	}

	/**
	 * Finds the files that commits changed at the places.
	 *
	 * @param git       runs Git on the project
	 * @param commits   the IDs of the commits
	 * @param places    the places to list
	 * @param committed receives the first regular file, under each place that covers it
	 * @throws IOException if the commits cannot be listed, or one holds a file at a place
	 */
	private void findChanges(SearchGit git, List<String> commits, Collection<Place> places, Set<HeldEntry> committed)
		throws IOException
	{
		// The options keep the repository's configuration from having Git follow renames, rewrite authors, or read a file
		// that orders the changes
		List<String> arguments = new ArrayList<>(List.of("-c", "log.follow=false", "-c", "diff.orderFile=/dev/null", "-c",
			"core.commitGraph=false", "--git-dir=.git", "--work-tree=.", "--no-replace-objects", "log", "--no-walk",
			"--root", "--diff-merges=separate", "--no-renames", "--no-relative", "--no-mailmap", "--no-show-signature",
			"--no-color", "--raw", "--no-abbrev", "--format=", "-z"));
		arguments.addAll(commits);
		appendPlaces(arguments, places);
		// Git writes a header and then a path for each change
		AtomicReference<String> pendingMode = new AtomicReference<>();
		git.forEachNulRecord("list the commits of the session's project", record ->
		{
			String mode = pendingMode.getAndSet(null);
			if (mode == null)
			{
				Matcher header = RAW_CHANGE_HEADER.matcher(record);
				if (!header.matches())
					throw refuseUnlisted(".git");
				pendingMode.set(header.group("mode"));
			}
			else
				addRegularFile(committed, mode, record, ".git", places);
		}, arguments);
		if (pendingMode.get() != null)
			throw refuseUnlisted(".git");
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
	 * @throws SearchRefusal if no place covers the entry
	 * @throws SearchStop    if a place that covers the entry does not withhold it
	 */
	private void addRegularFile(Set<HeldEntry> entries, String mode, String file, String gitFolder,
		Collection<Place> places) throws SearchRefusal, SearchStop
	{
		List<Place> matching = places.stream().filter(place -> covers(place.path(), file)).toList();
		if (matching.isEmpty())
			throw refuseUnlisted(gitFolder);
		if (!mode.startsWith("100"))
			return;
		for (Place place : matching)
		{
			boolean isWithheld = place.withheld().stream().anyMatch(start -> isAtOrBelow(file, start));
			if (!isWithheld)
				entries.add(new HeldEntry(place.denied(), file));
		}
		// One such file refuses the resume, so the search reads and keeps no more of what the repository holds
		if (!entries.isEmpty())
			throw new SearchStop();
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
	 * @param path     the path in the repository, with {@code /} between names, which covers the files below it
	 * @param denied   the denied path that the place stands for, as the resume names it
	 * @param withheld the paths in the repository at and below which the start withheld the files from the session,
	 *                 compared with letter case
	 */
	public record Place(String path, Path denied, List<String> withheld)
	{
		/**
		 * Creates a place.
		 *
		 * @param path     the path in the repository, with {@code /} between names, which covers the files below it
		 * @param denied   the denied path that the place stands for, as the resume names it
		 * @param withheld the paths in the repository at and below which the start withheld the files from the session,
		 *                 compared with letter case
		 * @throws NullPointerException     if any argument is null or {@code withheld} contains null
		 * @throws IllegalArgumentException if {@code path} is blank
		 */
		public Place
		{
			requireThat(path, "path").isNotBlank();
			requireThat(denied, "denied").isNotNull();
			withheld = List.copyOf(withheld);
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
	 * @param committed files that a commit holds
	 * @param staged    files that an index holds
	 * @param stored    denied files whose content the object store holds
	 */
	public record Findings(Set<HeldEntry> committed, Set<HeldEntry> staged, Set<Path> stored)
	{
	}
}
