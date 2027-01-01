package com.holdmyspot.cat.common.runner;

import com.holdmyspot.cat.common.ExecutableFiles;
import com.holdmyspot.cat.common.Platform;

import java.io.IOException;
import java.nio.file.FileSystemException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Searches the repository of a session's project for files that a resume denies the session reading. It looks for their
 * paths in every commit of the object store and every index, and for the content of the denied files among the objects
 * of the store. The session can write that repository, so the search runs no program that it names, reads only files
 * below its {@code .git} folder, and refuses a repository that it cannot read completely.
 */
public final class SessionRepositorySearch
{
	/**
	 * How long one search may take: far longer than listing a large repository takes, so that only a search that would
	 * not end reaches it.
	 */
	public static final Duration TIME_LIMIT = Duration.ofMinutes(5);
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
	private final Path project;
	private final Path sessionFolder;
	private final Map<String, String> parentEnvironment;
	private final ExecutableFiles executables;
	/**
	 * Indicates whether a denied place covers a path of the repository that differs from it in letter case, because the
	 * platform's files do.
	 */
	private final boolean ignoresCase;
	private final Duration timeLimit;

	/**
	 * Creates a search.
	 *
	 * @param project           the session's project folder
	 * @param sessionFolder     the session's folder
	 * @param parentEnvironment the environment of the process that resumes the session
	 * @param executables       starts Git
	 * @param platform          the platform whose comparison of file names the search uses: macOS and Windows ignore
	 *                          letter case
	 * @param timeLimit         how long one search may take
	 */
	public SessionRepositorySearch(Path project, Path sessionFolder, Map<String, String> parentEnvironment,
		ExecutableFiles executables, Platform platform, Duration timeLimit)
	{
		this.project = project;
		this.sessionFolder = sessionFolder;
		this.parentEnvironment = parentEnvironment;
		this.executables = executables;
		this.ignoresCase = platform.isMacos() || platform.isWindows();
		this.timeLimit = timeLimit;
	}

	/**
	 * Finds which of the places, and which of the denied files' content, the repository holds. A commit counts whether
	 * or not a ref or a reflog entry reaches it. With no place, nothing is searched.
	 *
	 * @param places      paths in the repository to look for, with {@code /} between names; each covers the files below
	 *                    it
	 * @param deniedFiles the files and folders that the resume denies the session reading, whose content is looked for
	 * @param withheld    places that the start withheld from the session
	 * @return what the repository holds
	 * @throws IOException if the search cannot tell what the repository holds; its message holds nothing that Git
	 *                     printed
	 */
	public Findings find(Collection<String> places, Collection<Path> deniedFiles, Collection<String> withheld)
		throws IOException
	{
		Findings findings = new Findings(new LinkedHashSet<>(), new LinkedHashSet<>(), new LinkedHashSet<>());
		if (places.isEmpty())
			return findings;

		SearchDeadline deadline = new SearchDeadline(timeLimit);
		try
		{
			List<String> gitFolders = SearchableRepository.findGitFolders(project, deadline);
			SearchGit git = new SearchGit(project, sessionFolder, parentEnvironment, executables, deadline);
			for (String gitFolder : gitFolders)
			{
				requireReadableHistory(git, gitFolder);
				findStaged(git, gitFolder, places, findings.staged());
			}
			Map<String, Path> deniedById = DeniedBlobs.findIds(git, project, deniedFiles, withheld, deadline);
			findObjects(git, places, deniedById, findings);
		}
		catch (FileSystemException e)
		{
			throw new SearchRefusal("CAT cannot access " + e.getFile(), e);
		}
		return findings;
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
	 * @param staged    receives each regular file under each place that covers it
	 * @throws IOException if the index cannot be listed
	 */
	private void findStaged(SearchGit git, String gitFolder, Collection<String> places, Set<HeldEntry> staged)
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
	 * @throws IOException if the objects cannot be listed
	 */
	private void findObjects(SearchGit git, Collection<String> places, Map<String, Path> deniedById, Findings findings)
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
			if (type.equals("commit"))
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
	 * @param committed receives each regular file under each place that covers it
	 * @throws IOException if the commits cannot be listed
	 */
	private void findChanges(SearchGit git, List<String> commits, Collection<String> places, Set<HeldEntry> committed)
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
	private void appendPlaces(List<String> arguments, Collection<String> places)
	{
		String magic = ":(top,literal)";
		if (ignoresCase)
			magic = ":(top,literal,icase)";
		arguments.add("--");
		for (String place : places)
			arguments.add(magic + place);
	}

	/**
	 * Records a listed entry that is a regular file.
	 *
	 * @param entries   receives the entry under each place that covers it
	 * @param mode      the entry's mode
	 * @param file      the entry's path
	 * @param gitFolder the Git folder that listed it
	 * @param places    the places that were searched
	 * @throws SearchRefusal if no place covers the entry
	 */
	private void addRegularFile(Set<HeldEntry> entries, String mode, String file, String gitFolder,
		Collection<String> places) throws SearchRefusal
	{
		List<String> matching = places.stream().filter(place -> covers(place, file)).toList();
		if (matching.isEmpty())
			throw refuseUnlisted(gitFolder);
		if (mode.startsWith("100"))
		{
			for (String place : matching)
				entries.add(new HeldEntry(place, file));
		}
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
	 * A regular file that the repository holds at a place.
	 *
	 * @param place the searched place
	 * @param file  the file's path
	 */
	public record HeldEntry(String place, String file)
	{
	}

	/**
	 * What the repository holds.
	 *
	 * @param committed files that a commit holds
	 * @param staged    files that an index holds
	 * @param stored    denied files whose content the object store holds
	 */
	public record Findings(Set<HeldEntry> committed, Set<HeldEntry> staged, Set<Path> stored)
	{
	}
}
