package com.holdmyspot.cat.common.optimizer.contract;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.that;

import com.holdmyspot.cat.common.PortablePaths;
import com.holdmyspot.cat.common.git.GitDirectoryName;
import com.holdmyspot.cat.common.optimizer.contract.PromptTestFiles.WorkspaceEntry;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Stream;

/**
 * Reads the {@value PromptTestFiles#WORKSPACE} directory of one prompt test. A file of the directory, or a file of the
 * project that a link reaches, becomes a workspace file at its path below {@value PromptTestFiles#WORKSPACE}. A link of
 * the directory whose target lies inside the directory stays a link; every other link is replaced by its target.
 * <p>
 * The prompt test may lie in a draft directory, which holds files at their paths relative to the project. A link
 * resolves at the path where it lies relative to the draft directory: a target that the draft directory holds is read
 * from it, and any other target from the project with its symbolic links. That project can be a different directory
 * than the one that problems name files relative to, such as when the draft directory lies in a copy of the project
 * that lacks the project's links.
 * <p>
 * A link's target may have {@code ..} only before its names, so that its text shows the path that it names. A link
 * among the directories of that path can still lead elsewhere, so the place that the path of a target outside
 * {@value PromptTestFiles#WORKSPACE} leads to is checked too.
 * <p>
 * A read fails when it exceeds its {@link WorkspaceReadBudget}, gives a workspace path of more than
 * {@value #MAXIMUM_PATH_LENGTH} characters, nests more than {@value #MAXIMUM_DEPTH} directories below
 * {@value PromptTestFiles#WORKSPACE}, follows more than {@value #MAXIMUM_LINKS} links to resolve one link, or has a
 * link whose target has more than {@value #MAXIMUM_TARGET_NAMES} names.
 */
final class WorkspaceReader
{
	/**
	 * The most characters of a path below {@value PromptTestFiles#WORKSPACE}, with its {@code /} separators, as read and
	 * with a test case's values filled in, and of a link target with them filled in. Links can make such a path longer
	 * than any path on disk, and the read holds each one. It is the longest path that Linux accepts.
	 */
	static final int MAXIMUM_PATH_LENGTH = 4096;
	/**
	 * The most directories, linked ones included, that nest below {@value PromptTestFiles#WORKSPACE}. It bounds how
	 * deep the read recurses, which links can otherwise increase until the thread's stack overflows.
	 */
	private static final int MAXIMUM_DEPTH = 100;
	/**
	 * The most links that resolving one link follows, counting the link itself and each link among the directories of
	 * the targets. It bounds the work of resolving one link, because each followed link adds the names of its target to
	 * the path. Linux follows as many links in one path.
	 */
	private static final int MAXIMUM_LINKS = 40;
	/**
	 * The most names of the path, relative to the project or the draft directory, that a link's target leads to. The
	 * read holds each directory of that path.
	 */
	private static final int MAXIMUM_TARGET_NAMES = 256;
	/**
	 * The directory that problems name the files of {@link #tree} relative to.
	 */
	private final Path project;
	/**
	 * The project with its symbolic links, which holds every target that {@link #tree} does not. Problems name those
	 * files relative to it.
	 */
	private final Path projectWithLinks;
	/**
	 * The directory that holds the prompt test at its path relative to the project: the project or a draft directory.
	 */
	private final Path tree;
	/**
	 * The test root that holds the prompt test, relative to {@link #tree}, or an empty path if the tree is the root.
	 */
	private final Path root;
	/**
	 * The prompt test's {@value PromptTestFiles#WORKSPACE} directory relative to the project, or {@code null} before
	 * {@link #read(Path)}.
	 */
	private Path workspace;
	/**
	 * Each name of the prompt test's variables, which a workspace file's content may name, by itself, so that the names
	 * of a file's content are kept as these strings instead of new ones.
	 */
	private final Map<String, String> declaredNames = new HashMap<>();
	/**
	 * The variables that the content of each text file names, by the file, so that all workspace paths that lead to one
	 * file share one set.
	 */
	private final Map<Path, Set<String>> contentNamesByFile = new HashMap<>();
	/**
	 * The workspace files read so far, by path.
	 */
	private final Map<String, WorkspaceEntry> workspaceFiles = new TreeMap<>();
	/**
	 * The file that each workspace file is copied from, by the workspace file's path.
	 */
	private final Map<String, Path> sources = new TreeMap<>();
	/**
	 * The files and directories inside a test root that links reach, relative to the project.
	 */
	private final Set<Path> linkedTargets = new LinkedHashSet<>();
	/**
	 * The target of each link of the prompt test's own {@value PromptTestFiles#WORKSPACE} whose target lies outside
	 * it, by the link's path below {@value PromptTestFiles#WORKSPACE}, with {@code /} separators.
	 */
	private final Map<String, String> copiedLinks = new TreeMap<>();
	/**
	 * The room that is left for entries and file content, which other readers may share.
	 */
	private final WorkspaceReadBudget budget;
	/**
	 * The directories, relative to the project, that hold no {@value PromptTestFiles#SCENARIO} themselves or above
	 * them, so that no link to a path below them looks again.
	 */
	private final Set<Path> outsidePromptTests = new HashSet<>();

	/**
	 * Creates a reader.
	 *
	 * @param project          the directory that problems name the files of {@code tree} relative to
	 * @param projectWithLinks the project with its symbolic links, which holds every target that {@code tree} does not,
	 *                         and which problems name those files relative to
	 * @param tree             the directory that holds the prompt test at its path relative to the project: the project
	 *                         or a draft directory
	 * @param root             the test root that holds the prompt test, at or below {@code tree}
	 * @param declared         the names of the prompt test's variables
	 * @param budget           the room that is left for reading workspaces, which this reader reduces
	 */
	WorkspaceReader(Path project, Path projectWithLinks, Path tree, Path root, Set<String> declared,
		WorkspaceReadBudget budget)
	{
		assert root.startsWith(tree) : "root: " + root + ", tree: " + tree;
		this.project = project;
		this.projectWithLinks = projectWithLinks;
		this.tree = tree;
		this.root = tree.relativize(root);
		for (String name : declared)
			declaredNames.put(name, name);
		this.budget = budget;
	}

	/**
	 * Reads the {@value PromptTestFiles#WORKSPACE} directory of a prompt test.
	 *
	 * @param directory the prompt test directory, below the tree
	 * @throws IOException             if a file cannot be read
	 * @throws ScenarioFormatException if {@value PromptTestFiles#WORKSPACE} is not a directory, holds a special file,
	 *                                 or holds a link that is absolute, that has {@code ..} after a name in its target,
	 *                                 whose target is missing, lies outside the project or has a name that a file system
	 *                                 can open as {@code .git}, whose target directory holds the link, that forms a
	 *                                 cycle, or that reaches a prompt test directory
	 * @throws WorkspaceLimitException if the workspace exceeds a limit that the class description names
	 */
	void read(Path directory) throws IOException, ScenarioFormatException
	{
		Path workspace = directory.resolve(PromptTestFiles.WORKSPACE);
		if (!Files.exists(workspace, LinkOption.NOFOLLOW_LINKS))
			return;
		if (!Files.isDirectory(workspace, LinkOption.NOFOLLOW_LINKS))
		{
			throw new ScenarioFormatException(name(workspace) + ": " + PromptTestFiles.WORKSPACE +
				" must be a directory");
		}
		this.workspace = tree.relativize(workspace);
		// The path without links is opened for each entry, so that links above the directory are followed once
		walk(new LocatedFile(workspace.toRealPath(), workspace), this.workspace, "", new ArrayDeque<>(), null);
	}

	/**
	 * Returns the workspace files.
	 *
	 * @return the workspace files, sorted by path
	 */
	List<WorkspaceEntry> workspaceFiles()
	{
		return List.copyOf(workspaceFiles.values());
	}

	/**
	 * Returns the file that each workspace file is copied from.
	 *
	 * @return each file, by the workspace file's path
	 */
	Map<String, Path> sources()
	{
		return Map.copyOf(sources);
	}

	/**
	 * Returns the target of each link of the prompt test's own {@value PromptTestFiles#WORKSPACE} whose target lies
	 * outside it, so that the link's workspace files are copies of what it reaches.
	 *
	 * @return each target, relative to the link's directory, by the link's path below
	 *   {@value PromptTestFiles#WORKSPACE}; paths and targets have {@code /} separators
	 */
	Map<String, String> copiedLinks()
	{
		return Map.copyOf(copiedLinks);
	}

	/**
	 * Returns the files and directories inside a test root that links reach.
	 *
	 * @return the targets, relative to the project, in the order that they were reached
	 */
	Set<Path> linkedTargets()
	{
		return Set.copyOf(linkedTargets);
	}

	/**
	 * Reads the entries of a directory.
	 *
	 * @param directory     the directory
	 * @param relative      the directory's path relative to the project
	 * @param workspacePath the directory's path below {@value PromptTestFiles#WORKSPACE}, or an empty string for
	 *                      {@value PromptTestFiles#WORKSPACE} itself
	 * @param expanding     the linked directories whose entries are being read, relative to the project
	 * @param origin        the link whose target the directory is or lies in, or {@code null} for the prompt test's own
	 *                      {@value PromptTestFiles#WORKSPACE}
	 * @throws IOException             if a file cannot be read
	 * @throws ScenarioFormatException if an entry is refused
	 * @throws WorkspaceLimitException if the workspace exceeds a limit that the class description names
	 */
	private void walk(LocatedFile directory, Path relative, String workspacePath, Deque<Path> expanding, Path origin)
		throws IOException, ScenarioFormatException
	{
		if (!workspacePath.isEmpty() && Path.of(workspacePath).getNameCount() > MAXIMUM_DEPTH)
		{
			throw new WorkspaceLimitException(location(workspacePath) + ": " + PromptTestFiles.WORKSPACE +
				" nests more than " + MAXIMUM_DEPTH + " directories, the limit, at this path. A linked directory counts " +
				"as one; remove directories or links");
		}
		List<Path> entries;
		try (Stream<Path> list = Files.list(directory.reached()))
		{
			// Listing one entry past the room that is left refuses the read without holding the rest of a huge directory
			entries = new ArrayList<>(list.limit(budget.remainingEntries() + 1L).toList());
		}
		budget.expandEntries(entries.size(), location(workspacePath));
		entries.sort(null);
		for (Path listed : entries)
		{
			String name = listed.getFileName().toString();
			String path = name;
			if (!workspacePath.isEmpty())
				path = workspacePath + "/" + name;
			if (path.length() > MAXIMUM_PATH_LENGTH)
			{
				throw new WorkspaceLimitException(location(workspacePath) + ": the path below " + PromptTestFiles.WORKSPACE +
					" is longer than " + MAXIMUM_PATH_LENGTH + " characters, the limit, for an entry of this directory; " +
					"shorten its names or remove links");
			}
			Path entryRelative = relative.resolve(name);
			LocatedFile entry = directory.resolve(listed.getFileName());
			BasicFileAttributes attributes = Files.readAttributes(entry.reached(), BasicFileAttributes.class,
				LinkOption.NOFOLLOW_LINKS);
			if (attributes.isDirectory())
				walk(entry, entryRelative, path, expanding, origin);
			else if (attributes.isSymbolicLink())
			{
				if (origin != null)
					resolve(entry, entryRelative, path, expanding);
				else if (!addInternalLink(entry, entryRelative, path))
				{
					resolve(entry, entryRelative, path, expanding);
					copiedLinks.put(path, PortablePaths.text(Files.readSymbolicLink(entry.reached())));
				}
			}
			else if (!attributes.isRegularFile())
				throw problem(entry.named(), "a workspace file must be a regular file, a directory or a symbolic link");
			else if (origin != null && name.equals(PromptTestFiles.SCENARIO))
			{
				throw problem(origin, "the link reaches the prompt test directory " + name(directory.named()) +
					"; a trial may not receive a prompt test's files");
			}
			else
				addWorkspaceFile(path, entry);
		}
	}

	/**
	 * Adds a link of the prompt test's {@value PromptTestFiles#WORKSPACE} as a workspace file if its target lies inside
	 * {@value PromptTestFiles#WORKSPACE}.
	 *
	 * @param link          the link
	 * @param relative      the link's path relative to the project
	 * @param workspacePath the link's path below {@value PromptTestFiles#WORKSPACE}
	 * @return {@code false} if the link's target lies outside {@value PromptTestFiles#WORKSPACE} or is
	 *   {@value PromptTestFiles#WORKSPACE} itself, so that the link is replaced by its target
	 * @throws IOException             if a file cannot be read
	 * @throws ScenarioFormatException if the link's target is missing, the link leads through links inside
	 *                                 {@value PromptTestFiles#WORKSPACE} back to one of them, or the link or one of
	 *                                 those links has {@code ..} after a name in its target
	 * @throws WorkspaceLimitException if the link exceeds a limit that the class description names
	 */
	private boolean addInternalLink(LocatedFile link, Path relative, String workspacePath)
		throws IOException, ScenarioFormatException
	{
		Path first = internalTarget(link, relative, workspacePath);
		if (first == null)
			return false;
		Set<Path> chain = new HashSet<>();
		FollowedLinks links = new FollowedLinks();
		countLink(links, workspacePath);
		Path target = first;
		while (target != null)
		{
			Optional<LocatedFile> file = find(target, links, workspacePath);
			if (file.isEmpty())
				throw problem(link.named(), "the link's target " + display(target) + " does not exist");
			if (!chain.add(target))
				throw problem(link.named(), "the link's target " + display(target) + " forms a cycle of links");
			if (!Files.isSymbolicLink(file.get().reached()))
				break;
			countLink(links, workspacePath);
			target = internalTarget(file.get(), target, workspacePath);
		}
		String text = PortablePaths.text(relative.getParent().relativize(first));
		workspaceFiles.put(workspacePath, new WorkspaceEntry(workspacePath, false, Set.of(), Optional.of(text)));
		sources.put(workspacePath, link.named());
		return true;
	}

	/**
	 * Returns the target of a link if it lies inside the prompt test's {@value PromptTestFiles#WORKSPACE}, and counts
	 * the names of such a target as entries.
	 *
	 * @param link          the link
	 * @param relative      the link's path relative to the project
	 * @param workspacePath the path below {@value PromptTestFiles#WORKSPACE} of the workspace's link that leads here
	 * @return the target relative to the project, or {@code null} if the target is absolute, lies outside
	 *   {@value PromptTestFiles#WORKSPACE} or is {@value PromptTestFiles#WORKSPACE} itself
	 * @throws IOException             if the link cannot be read
	 * @throws ScenarioFormatException if the link's target has {@code ..} after a name
	 * @throws WorkspaceLimitException if the target's names exceed the room for entries
	 */
	private Path internalTarget(LocatedFile link, Path relative, String workspacePath)
		throws IOException, ScenarioFormatException
	{
		Path text = Files.readSymbolicLink(link.reached());
		if (text.isAbsolute() || text.getRoot() != null)
			return null;
		if (hasParentAfterName(text))
			throw parentAfterNameProblem(link.named(), text);
		Path target = relative.getParent().resolve(text).normalize();
		if (!target.startsWith(workspace) || target.equals(workspace))
			return null;
		expandTargetNames(text, target, workspacePath);
		return target;
	}

	/**
	 * Counts the names of a link's target as entries: those that the link stores or those of the path that they give,
	 * whichever are more. The system visits each name that the link stores, even one that normalizing the path removes.
	 *
	 * @param text          the target as the link stores it
	 * @param target        the path that the target gives, relative to the project
	 * @param workspacePath the path below {@value PromptTestFiles#WORKSPACE} of the workspace's link that leads here
	 * @throws WorkspaceLimitException if the names exceed the room for entries
	 */
	private void expandTargetNames(Path text, Path target, String workspacePath) throws WorkspaceLimitException
	{
		budget.expandEntries(Math.max(text.getNameCount(), target.getNameCount()), location(workspacePath));
	}

	/**
	 * Replaces a symbolic link by its target, following a chain of links to the first target that is not one.
	 *
	 * @param link          the link
	 * @param relative      the link's path relative to the project
	 * @param workspacePath the link's path below {@value PromptTestFiles#WORKSPACE}
	 * @param expanding     the linked directories whose entries are being read, relative to the project
	 * @throws IOException             if a file cannot be read
	 * @throws ScenarioFormatException if the link is refused
	 * @throws WorkspaceLimitException if the workspace exceeds a limit that the class description names
	 */
	private void resolve(LocatedFile link, Path relative, String workspacePath, Deque<Path> expanding)
		throws IOException, ScenarioFormatException
	{
		LocatedFile location = link;
		Path locationRelative = relative;
		Set<Path> chain = new HashSet<>();
		FollowedLinks links = new FollowedLinks();
		while (true)
		{
			countLink(links, workspacePath);
			Path text = Files.readSymbolicLink(location.reached());
			boolean projectLink = !isInTestRoot(locationRelative);
			// A copy of a project links to its copies directory by relative paths, except on Windows, where it holds a long
			// target as an absolute path. Reading that as the relative path reports a target outside the project, not an
			// absolute link that the user never wrote. A target that is not normalized can lead back into the project, so
			// its relative path would be accepted
			boolean holdsAbsoluteCopyTarget = projectLink && !project.equals(projectWithLinks) &&
				text.startsWith(CopiesDirectory.beside(projectWithLinks)) && text.equals(text.normalize());
			if (holdsAbsoluteCopyTarget)
				text = projectWithLinks.resolve(locationRelative).getParent().relativize(text);
			if (text.isAbsolute() || text.getRoot() != null)
			{
				if (projectLink)
					throw projectLinkProblem(link.named(), locationRelative, "target " + text + " is absolute");
				throw problem(location.named(), "the link's target " + text + " is absolute; write it relative to the " +
					"link's directory");
			}
			if (hasParentAfterName(text))
			{
				if (projectLink)
					throw projectLinkProblem(link.named(), locationRelative, "target " + text + " has '..' after a name");
				throw parentAfterNameProblem(location.named(), text);
			}
			Path parent = locationRelative.getParent();
			Path target;
			if (parent == null)
				target = text.normalize();
			else
				target = parent.resolve(text).normalize();
			// The system and the checks below visit every name of the target, so a deep target costs like many entries
			expandTargetNames(text, target, workspacePath);
			if (target.startsWith(".."))
			{
				if (projectLink)
				{
					// A copy of the project stores another target for a link that leads outside, one that names the copy's own
					// folders, which the user never wrote
					String stored = "";
					if (project.equals(projectWithLinks))
						stored = text + " ";
					throw projectLinkProblem(link.named(), locationRelative, "target " + stored + "lies outside the project");
				}
				throw problem(location.named(), "the link's target " + text + " lies outside the project");
			}
			if (hasGitName(target))
			{
				if (projectLink)
				{
					throw projectLinkProblem(link.named(), locationRelative, "target " + text + " has a name that a file " +
						"system can open as '.git', the directory that Git reserves");
				}
				throw problem(location.named(), "the link's target " + text + " has a name that a file system can open as " +
					"'.git', the directory that Git reserves");
			}
			if (target.toString().isEmpty() || locationRelative.startsWith(target))
			{
				throw problem(location.named(), "the link's target directory " + display(target) + " holds the link, so " +
					"its copy would hold itself");
			}
			Optional<LocatedFile> found = find(target, links, workspacePath);
			if (found.isEmpty())
				throw problem(location.named(), "the link's target " + display(target) + " does not exist");
			LocatedFile file = found.get();
			if (Files.isSymbolicLink(file.reached()))
			{
				if (!chain.add(target))
					throw problem(location.named(), "the link's target " + display(target) + " forms a cycle of links");
				location = file;
				locationRelative = target;
				continue;
			}
			if (expanding.contains(target))
			{
				throw problem(location.named(), "the link's target " + display(target) + " forms a cycle: it holds a link " +
					"that leads back to it");
			}
			requireOutsidePromptTests(location.named(), target);
			requireAllowedRealPath(link.named(), location.named(), file.reached(), target, workspacePath);
			if (isInTestRoot(target))
				linkedTargets.add(target);
			BasicFileAttributes attributes = Files.readAttributes(file.reached(), BasicFileAttributes.class,
				LinkOption.NOFOLLOW_LINKS);
			if (attributes.isDirectory())
			{
				int before = workspaceFiles.size();
				expanding.push(target);
				walk(file, target, workspacePath, expanding, link.named());
				expanding.pop();
				// A project directory that gives no file would leave the prompt test with a workspace that looks as if
				// it declared nothing. A directory of a test root is a shared fixture whose emptiness the test owns.
				if (workspaceFiles.size() == before && !isInTestRoot(target))
				{
					throw problem(link.named(), "the link's target directory " + display(target) + " holds no file, so no " +
						"trial receives a file through the link");
				}
			}
			else if (attributes.isRegularFile())
				addWorkspaceFile(workspacePath, file);
			else
				throw problem(location.named(), "the link's target " + display(target) + " is a special file");
			return;
		}
	}

	/**
	 * Indicates whether a link's target has {@code ..} after a name. The system resolves such a {@code ..} from the
	 * directory that the preceding name leads to, which a link can make a different directory than the text names.
	 *
	 * @param target the link's target as the link stores it
	 * @return {@code true} if a {@code ..} follows a name
	 */
	private static boolean hasParentAfterName(Path target)
	{
		boolean followsName = false;
		for (Path segment : target)
		{
			String name = segment.toString();
			if (name.equals("."))
				continue;
			if (!name.equals(".."))
				followsName = true;
			else if (followsName)
				return true;
		}
		return false;
	}

	/**
	 * Returns a problem with a link whose target has {@code ..} after a name.
	 *
	 * @param link   the link
	 * @param target the link's target as the link stores it
	 * @return the exception
	 */
	private ScenarioFormatException parentAfterNameProblem(Path link, Path target)
	{
		return problem(link, "the link's target " + target + " has '..' after a name; write '..' only at the start of " +
			"the target");
	}

	/**
	 * Indicates whether a path has a name that a file system can open as {@code .git}.
	 *
	 * @param path a path relative to the project
	 * @return {@code true} if one of the path's names is such a name
	 */
	private static boolean hasGitName(Path path)
	{
		for (Path name : path)
		{
			if (GitDirectoryName.matches(name.toString()))
				return true;
		}
		return false;
	}

	/**
	 * Refuses a target that a link among the directories of its path leads into Git's directory, outside the project or
	 * into a prompt test directory.
	 *
	 * @param link          the prompt test's link that reaches the target
	 * @param location      the last link of the chain, which names the target
	 * @param file          the target's file, which exists and is not itself a link
	 * @param target        the target, relative to the project
	 * @param workspacePath the link's path below {@value PromptTestFiles#WORKSPACE}
	 * @throws IOException             if the file that the target's path leads to cannot be determined
	 * @throws ScenarioFormatException if the target is refused
	 * @throws WorkspaceLimitException if the names of the file's path exceed the room for entries
	 */
	private void requireAllowedRealPath(Path link, Path location, Path file, Path target, String workspacePath)
		throws IOException, ScenarioFormatException
	{
		Optional<Path> reached = findRealPath(file, target);
		if (reached.isEmpty())
		{
			throw problem(link, "the link's target " + display(target) + " leads through a link to a place outside the " +
				"project");
		}
		if (hasGitName(reached.get()))
		{
			throw problem(link, "the link's target " + display(target) + " leads through a link to a name that a file " +
				"system can open as '.git', the directory that Git reserves");
		}
		// A link among the target's directories can lead to a far deeper file than the target's text names
		int furtherNames = Math.max(0, reached.get().getNameCount() - target.getNameCount());
		budget.expandEntries(furtherNames, location(workspacePath));
		requireOutsidePromptTests(location, reached.get());
	}

	/**
	 * Returns where the file that a target's path leads to lies, following every link among the path's directories. A
	 * file in the draft directory or the project has its path relative to that directory. For a prompt test that is read
	 * from the project, a file that the prompt test's own test root holds through a link to a directory elsewhere has
	 * its path below that test root, or its absolute real path when that directory has a name that a file system can
	 * open as {@code .git}.
	 *
	 * @param file   the file of the target, which exists
	 * @param target a path relative to the project
	 * @return the file's path as described above, or empty if the file lies in none of these directories
	 * @throws IOException if a real path cannot be determined
	 */
	private Optional<Path> findRealPath(Path file, Path target) throws IOException
	{
		Path real = file.toRealPath();
		// The draft directory comes first, because it can lie inside the project.
		for (Path directory : List.of(tree, projectWithLinks))
		{
			Path realDirectory = directory.toRealPath();
			if (real.startsWith(realDirectory))
				return Optional.of(realDirectory.relativize(real));
		}
		// A draft follows no link that leads the project's test root elsewhere: whoever writes the draft could otherwise
		// copy any file of that outside directory into the drafted test's workspace
		boolean readFromProject = tree.toRealPath().equals(projectWithLinks.toRealPath());
		if (!readFromProject)
			return Optional.empty();
		// Only the prompt test's own test root may lead elsewhere: a link at another test root could reach any directory
		Optional<Path> testRoot = PromptTestLocations.rootOf(target).
			filter(path -> path.equals(root) && Files.isDirectory(projectWithLinks.resolve(path)));
		if (testRoot.isEmpty())
			return Optional.empty();
		Path realTestRoot = projectWithLinks.resolve(testRoot.get()).toRealPath();
		if (!real.startsWith(realTestRoot))
			return Optional.empty();
		// The names below the test root would hide that the files are Git's
		if (hasGitName(realTestRoot))
			return Optional.of(real);
		return Optional.of(testRoot.get().resolve(realTestRoot.relativize(real)));
	}

	/**
	 * Returns a problem with a link of the project, outside every test root, that a prompt test's link reaches. The
	 * project's link is not the prompt test's to change, so the problem names the prompt test's link.
	 *
	 * @param link     the prompt test's link
	 * @param reached  the project's link, relative to the project
	 * @param property what is wrong with the project's link, such as its target being absolute
	 * @return the exception
	 */
	private ScenarioFormatException projectLinkProblem(Path link, Path reached, String property)
	{
		return problem(link, "the link reaches " + display(reached) + ", a link of the project whose " + property +
			", so no trial can receive it; link another file or remove the link");
	}

	/**
	 * Returns the file at a path relative to the project: the file of the tree if it holds one there, and otherwise the
	 * file of the project.
	 *
	 * @param relative a path relative to the project
	 * @return the file, which need not exist
	 */
	private Path locate(Path relative)
	{
		Path inTree = tree.resolve(relative);
		if (Files.exists(inTree, LinkOption.NOFOLLOW_LINKS))
			return inTree;
		return projectWithLinks.resolve(relative);
	}

	/**
	 * Finds the file at a path relative to the project: the file of the tree if it holds one there, and otherwise the
	 * file of the project. Unlike {@link #locate(Path)}, it follows the links among the path's directories itself, so
	 * that the system follows none of them.
	 *
	 * @param relative      a path relative to the project
	 * @param links         counts the followed links
	 * @param workspacePath the path below {@value PromptTestFiles#WORKSPACE} of the workspace's link that leads here
	 * @return the file, which can itself be a link, or empty if neither directory holds one
	 * @throws IOException             if a file cannot be read
	 * @throws WorkspaceLimitException if the followed links exceed a limit
	 */
	private Optional<LocatedFile> find(Path relative, FollowedLinks links, String workspacePath)
		throws IOException, WorkspaceLimitException
	{
		List<Path> directories = List.of(projectWithLinks);
		if (!tree.equals(projectWithLinks))
			directories = List.of(tree, projectWithLinks);
		int followedBefore = links.count;
		for (Path directory : directories)
		{
			// Only the links of the directory that holds the file lie on its path
			links.count = followedBefore;
			Optional<Path> reached = follow(directory, relative, links, workspacePath);
			if (reached.isPresent())
				return Optional.of(new LocatedFile(reached.get(), directory.resolve(relative)));
		}
		return Optional.empty();
	}

	/**
	 * Resolves a path one name at a time. Each link that is followed counts toward {@value #MAXIMUM_LINKS}, and each
	 * name of its target counts as an entry, including the names that normalizing a path would remove.
	 *
	 * @param directory     the directory that the path starts at
	 * @param relative      the path, relative to the directory
	 * @param links         counts the followed links
	 * @param workspacePath the path below {@value PromptTestFiles#WORKSPACE} of the workspace's link that leads here
	 * @return the path's file with no link among its directories, which can itself be a link, or empty if the path
	 *   leads to no file
	 * @throws IOException             if a file cannot be read
	 * @throws WorkspaceLimitException if the followed links exceed a limit
	 */
	private Optional<Path> follow(Path directory, Path relative, FollowedLinks links, String workspacePath)
		throws IOException, WorkspaceLimitException
	{
		Path current = directory.toRealPath();
		Deque<Path> names = new ArrayDeque<>();
		for (Path name : relative)
			names.add(name);
		while (!names.isEmpty())
		{
			Path name = names.remove();
			switch (name.toString())
			{
				case "", "." ->
				{
				}
				case ".." -> current = Objects.requireNonNullElse(current.getParent(), current);
				default -> current = current.resolve(name);
			}
			if (!Files.exists(current, LinkOption.NOFOLLOW_LINKS))
				return Optional.empty();
			if (names.isEmpty())
				break;
			BasicFileAttributes attributes = Files.readAttributes(current, BasicFileAttributes.class,
				LinkOption.NOFOLLOW_LINKS);
			if (attributes.isSymbolicLink())
			{
				countLink(links, workspacePath);
				Path text = Files.readSymbolicLink(current);
				budget.expandEntries(text.getNameCount(), location(workspacePath));
				current = current.getParent();
				if (text.getRoot() != null)
					current = current.resolve(text.getRoot());
				for (int index = text.getNameCount() - 1; index >= 0; --index)
					names.addFirst(text.getName(index));
			}
			else if (!attributes.isDirectory())
				return Optional.empty();
		}
		return Optional.of(current);
	}

	/**
	 * Counts a link that resolving a link of the workspace follows.
	 *
	 * @param links         the links followed so far
	 * @param workspacePath the path below {@value PromptTestFiles#WORKSPACE} of the workspace's link
	 * @throws WorkspaceLimitException if more than {@value #MAXIMUM_LINKS} links have been followed with this one
	 */
	private void countLink(FollowedLinks links, String workspacePath) throws WorkspaceLimitException
	{
		++links.count;
		if (links.count > MAXIMUM_LINKS)
		{
			throw new WorkspaceLimitException(location(workspacePath) + ": resolving this link follows more than " +
				MAXIMUM_LINKS + " links, the limit, counting the link itself and each link among the directories of the " +
				"targets; link the file or directory without those links");
		}
	}

	/**
	 * Refuses a link whose target lies at or below a prompt test directory.
	 *
	 * @param link   the link
	 * @param target the link's target, relative to the project
	 * @throws ScenarioFormatException if the target or a directory that holds it is a prompt test directory
	 * @throws WorkspaceLimitException if the target has more than {@value #MAXIMUM_TARGET_NAMES} names
	 */
	private void requireOutsidePromptTests(Path link, Path target) throws ScenarioFormatException
	{
		if (target.getNameCount() > MAXIMUM_TARGET_NAMES)
		{
			throw new WorkspaceLimitException(name(link) + ": the link's target has more " +
				"than " + MAXIMUM_TARGET_NAMES + " names, the limit, counting the names of the path that its links lead " +
				"to; move the file nearer to the project directory or remove the link");
		}
		List<Path> checked = new ArrayList<>();
		for (Path directory = target; directory != null && !outsidePromptTests.contains(directory);
			directory = directory.getParent())
		{
			if (Files.isRegularFile(locate(directory.resolve(PromptTestFiles.SCENARIO)), LinkOption.NOFOLLOW_LINKS))
			{
				throw problem(link, "the link reaches the prompt test directory " + display(directory) + "; a trial " +
					"may not receive a prompt test's files");
			}
			checked.add(directory);
		}
		outsidePromptTests.addAll(checked);
	}

	/**
	 * Indicates whether a path lies inside a test root.
	 *
	 * @param target a path relative to the project
	 * @return {@code true} if the path lies in the prompt test's test root or another test root
	 */
	private boolean isInTestRoot(Path target)
	{
		return root.toString().isEmpty() || target.startsWith(root) || PromptTestLocations.rootOf(target).isPresent();
	}

	/**
	 * Adds a workspace file.
	 *
	 * @param path the workspace file's path below {@value PromptTestFiles#WORKSPACE}
	 * @param file the file that the workspace file is copied from
	 * @throws IOException             if the file cannot be read
	 * @throws WorkspaceLimitException if the file exceeds the room for file content, or its variable names exceed the
	 *                                 room for entries
	 */
	private void addWorkspaceFile(String path, LocatedFile file) throws IOException, WorkspaceLimitException
	{
		String content = PromptTestFiles.utf8(budget.read(file.reached(), location(path)));
		WorkspaceEntry workspaceFile;
		if (content == null)
			workspaceFile = new WorkspaceEntry(path, false, Set.of());
		else
			workspaceFile = new WorkspaceEntry(path, true, variableNames(file.reached(), content, path));
		workspaceFiles.put(path, workspaceFile);
		sources.put(path, file.named());
	}

	/**
	 * Returns the variables that a file's content names, keeping one set for each file, whose names count as entries.
	 *
	 * @param file          the file
	 * @param content       the file's content
	 * @param workspacePath the workspace file's path below {@value PromptTestFiles#WORKSPACE}
	 * @return the names, which cannot be changed
	 * @throws WorkspaceLimitException if the names exceed the room for entries
	 */
	private Set<String> variableNames(Path file, String content, String workspacePath) throws WorkspaceLimitException
	{
		Set<String> kept = contentNamesByFile.get(file);
		if (kept != null)
			return kept;
		kept = Set.copyOf(Placeholders.scenarioNames(content, declaredNames));
		budget.expandEntries(kept.size(), location(workspacePath));
		contentNamesByFile.put(file, kept);
		return kept;
	}

	/**
	 * Returns a path of the workspace as a problem names it.
	 *
	 * @param workspacePath a path below {@value PromptTestFiles#WORKSPACE}, or an empty string for
	 *                      {@value PromptTestFiles#WORKSPACE} itself
	 * @return the path of the workspace's entry, relative to the project when it lies inside it
	 */
	private String location(String workspacePath)
	{
		return name(tree.resolve(workspace).resolve(workspacePath));
	}

	/**
	 * Returns a path relative to the project as a problem names it.
	 *
	 * @param relative the path
	 * @return the path with {@code /} between names
	 */
	private static String display(Path relative)
	{
		return relative.toString().replace('\\', '/');
	}

	/**
	 * Returns a problem with a file.
	 *
	 * @param file    the file
	 * @param message the problem
	 * @return the exception
	 */
	private ScenarioFormatException problem(Path file, String message)
	{
		requireThat(message, "message").isNotBlank();
		return new ScenarioFormatException(name(file) + ": " + message);
	}

	/**
	 * Returns a file as a problem names it.
	 *
	 * @param file a file of {@link #tree} or of {@link #projectWithLinks}
	 * @return the file's path relative to {@link #project} if the file lies in {@link #tree}, and otherwise relative to
	 *   {@link #projectWithLinks}
	 */
	private String name(Path file)
	{
		if (file.startsWith(tree))
			return PromptTestFiles.display(project, file);
		return PromptTestFiles.display(projectWithLinks, file);
	}

	/**
	 * A file of the workspace, or one that a link reaches.
	 *
	 * @param reached the file's path with no link among its directories, which the read opens, so that opening it does
	 *                not follow those links again
	 * @param named   the file's path as the workspace and its links name it, which problems and sources give
	 */
	private record LocatedFile(Path reached, Path named)
	{
		/**
		 * Creates a located file.
		 *
		 * @param reached the file's path with no link among its directories
		 * @param named   the file's path as the workspace and its links name it
		 */
		private LocatedFile
		{
			assert that(reached, "reached").isNotNull().elseThrow();
			assert that(named, "named").isNotNull().elseThrow();
		}

		/**
		 * Returns an entry of this directory.
		 *
		 * @param name the entry's name
		 * @return the entry
		 */
		LocatedFile resolve(Path name)
		{
			return new LocatedFile(reached.resolve(name), named.resolve(name));
		}
	}

	/**
	 * The links that resolving one link of the workspace has followed.
	 */
	private static final class FollowedLinks
	{
		/**
		 * The number of followed links, which {@link #MAXIMUM_LINKS} limits.
		 */
		private int count;
	}
}
