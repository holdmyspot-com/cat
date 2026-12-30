package com.holdmyspot.cat.claude.runner;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.claude.installer.LinkedWorkTree;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.SandboxPlaceholderFiles;
import com.holdmyspot.cat.common.runner.policy.ParentPolicy;
import com.holdmyspot.cat.common.runner.policy.PolicyRefusal;
import com.holdmyspot.cat.common.runner.policy.RealPaths;
import com.holdmyspot.cat.common.runner.policy.SessionRefusedException;
import com.holdmyspot.cat.common.runner.policy.WriteUncertainty;
import java.io.IOException;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.UserPrincipal;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeSet;
import java.util.stream.Stream;

/**
 * Compares the files that can make Claude Code run programs, in a session that a sandboxed session requests, with those
 * of the requesting session's project. The requesting session chooses the requested session's project, so without this
 * comparison it could add, for example, a hook or an MCP server that runs a program outside the sandbox.
 * <p>
 * The compared files are {@code .claude/settings.json}, {@code .claude/settings.local.json}, {@code .mcp.json} and
 * every file under {@code .claude/skills}, {@code .claude/agents}, {@code .claude/commands} and {@code .claude/hooks},
 * and every file under {@code .claude/skills} and {@code .claude/commands} of each folder below the requested session's
 * project. The comparison reads each file once. A process that may write a file can change it afterwards, before
 * Claude Code reads it, so a symbolic link among the compared files to a place that the commands of either session can
 * write is refused whatever it holds. A link in the requested session's project, or in a folder that it adds, that
 * leads outside that project or folder is refused when the requester's commands can write what it leads to, a file or
 * a folder, even if no compared file is there now, because they can change what is there later.
 * <p>
 * A compared file of the requester that its commands may change or replace is refused even when the requested
 * session's is identical: they may write the file, a symbolic link on the way to it, or a folder above either, which
 * lets them move a folder on the path away and put another one in its place. So is an {@code .mcp.json} in a folder
 * above both projects. The comparison does not check whether the requester's commands can write the requested
 * session's own files.
 *
 * @param requesterProject the requesting session's project folder
 * @param user             the user that the sessions run as, who must own a repository for Claude Code to keep its
 *                         local settings at its root
 * @param userHome         the home folder of {@code user}
 * @param platform         the platform that the sessions run on, which decides where Claude Code keeps a repository's
 *                         local settings
 */
public record RequesterProjectFiles(Path requesterProject, UserPrincipal user, Path userHome, Platform platform)
{
	/**
	 * The folder of a project that holds Claude Code's settings, skills, agents, commands and hooks.
	 */
	private static final Path CONFIGURATION_FOLDER = Path.of(".claude");
	/**
	 * The file that configures the MCP servers that Claude Code starts for a project.
	 */
	private static final Path MCP_CONFIGURATION = Path.of(".mcp.json");
	/**
	 * The entry of a folder that makes it the root of a Git repository.
	 */
	private static final Path GIT_ENTRY = Path.of(".git");
	/**
	 * The file of a project's own settings, which Claude Code reads from the root of the repository that holds the
	 * project.
	 */
	private static final Path LOCAL_SETTINGS = CONFIGURATION_FOLDER.resolve("settings.local.json");
	/**
	 * The entries of the {@code .claude} folder of a folder below a project that Claude Code loads when a session works
	 * in that folder.
	 */
	private static final List<String> NESTED_FOLDER_ENTRIES = List.of("skills", "commands");
	/**
	 * The entries of a project's {@code .claude} folder that can make Claude Code run programs when the folder is one
	 * that a session adds with {@code --add-dir}.
	 */
	private static final List<String> ADDED_FOLDER_ENTRIES = List.of("settings.json", "settings.local.json", "skills",
		"agents", "commands");
	/**
	 * The entries of a session's own project's {@code .claude} folder that can make Claude Code run programs.
	 */
	private static final List<String> PROJECT_ENTRIES = Stream.concat(ADDED_FOLDER_ENTRIES.stream(),
		Stream.of("hooks")).toList();
	/**
	 * What every refusal of a compared file tells a requester that resumed a session.
	 */
	private static final String RESUMED_SESSION_REMEDY = " A resumed session keeps the project copy of its earlier " +
		"turns, so request a new session instead of resuming it.";
	/**
	 * What the refusal of a file that differs tells the requester to do.
	 */
	private static final String REMEDY = " A session whose commands run in a sandbox may start a Claude Code session " +
		"only with Claude Code project files identical to its own, which its commands cannot change or replace, because " +
		"those files can make the new session run programs outside the sandbox. Request the session with identical " +
		"files, or request it from a session whose commands are not sandboxed." + RESUMED_SESSION_REMEDY;
	/**
	 * The rule that a refused symbolic link among the compared files breaks, as its refusal states it.
	 */
	private static final String LINK_REQUIREMENT = "A link in the Claude Code project files must lead to a place that " +
		"neither the requesting session's commands nor the requested session's can write, even if the contents match, " +
		"because they can differ by the time Claude Code reads them. ";
	/**
	 * What the refusal of a symbolic link tells the requester to do when CAT can tell what the commands that can change
	 * it may write.
	 */
	private static final String LINK_REMEDY = "Remove the link or make it lead to such a place, or request the session " +
		"from a session whose commands are not sandboxed";
	/**
	 * What the refusal of a file that only the requester's side holds, and that the requester's commands can change,
	 * tells the requester to do: its local settings outside its project, or an {@code .mcp.json} above both projects.
	 */
	private static final String PROTECT_REMEDY = "Keep the requesting session's commands from writing the file and " +
		"every folder above it, or request the session from a session whose commands are not sandboxed";
	/**
	 * What the refusal of a compared file that the requester's commands may change tells the requester to do.
	 */
	private static final String WRITABLE_FILE_REMEDY = "An identical file of the requested session does not help, " +
		"because those commands could have written or replaced this one. Keep them from writing the file and every " +
		"folder above it, remove the file from both sessions' files, or request the session from a session whose " +
		"commands are not sandboxed";

	/**
	 * Creates the comparison with a requesting session's project.
	 *
	 * @param requesterProject the requesting session's project folder
	 * @param user             the user that the sessions run as, who must own a repository for Claude Code to keep its
	 *                         local settings at its root
	 * @param userHome         the home folder of {@code user}
	 * @param platform         the platform that the sessions run on, which decides where Claude Code keeps a
	 *                         repository's local settings
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code requesterProject} or {@code userHome} are not absolute
	 */
	public RequesterProjectFiles
	{
		requireThat(requesterProject, "requesterProject").isAbsolute();
		requireThat(user, "user").isNotNull();
		requireThat(userHome, "userHome").isAbsolute();
		requireThat(platform, "platform").isNotNull();
	}

	/**
	 * Refuses a requested session whose files differ from the requesting session's.
	 * <p>
	 * A file that only one of the two projects holds differs. A symbolic link counts as what it leads to, but a link of
	 * the requested session that leads outside its folder is accepted only if the requesting session's entry at the
	 * same path leads to the same place, and one that leads to no file only if both links name the same absolute path.
	 * An empty file that a sandbox put at a protected name counts as absent.
	 * <p>
	 * The requester's {@code .claude/settings.local.json} is the one at the root of the repository that holds its
	 * project, which is the main checkout for a linked work tree. It is the project's own file when the root holds none,
	 * on Windows, when the root is the home folder, and when {@code user} does not own the root or its {@code .git} or
	 * {@code .claude} entry. In a folder below the requested session's project, every file under {@code .claude/skills}
	 * and {@code .claude/commands} must be identical to the requester's file at the same path; the requester's project
	 * may hold more.
	 * <p>
	 * A file that both sessions hold is refused, even if the contents match, when the requester's commands may change or
	 * replace the requester's file: write the file, a symbolic link on the way to it, also one on the way to the
	 * requester's project as it is named, or a folder above either. A symbolic link among the compared files of the
	 * requester's project is refused in the same cases, wherever it leads. When CAT cannot tell all that the commands
	 * may write, they may write any folder, so each of those files and links is refused. The session is also refused if
	 * they may change or replace the local settings file that Claude Code reads for the requester from outside its
	 * project. While the repository root holds no such file, Claude Code reads the project's own, so the commands' being
	 * able to create one at the root does not get the session refused.
	 * <p>
	 * A compared path of either session that is reached through a symbolic link is refused, even if the contents match,
	 * when the commands of either session can change what it leads to, or a link on the way there. A link that stays
	 * among the compared files of its own folder is excepted only from this check of what it leads to, because those
	 * files are compared and protected where they are: a link of the requester's project, and what it leads to, must
	 * still be beyond the reach of the requester's commands, as the paragraph above states.
	 * <p>
	 * A symbolic link anywhere in the requested session's project, or in an added folder, that leads outside that
	 * project or folder, to a file, a folder or no file, is refused when the requester's commands can change what it
	 * leads to, anything below that, a folder above it or a link on the way, even if no {@code .claude} folder is there.
	 * Claude Code loads skills and commands from the {@code .claude} folder of a folder that it works in, and the
	 * commands could add such a folder, or put one in place of a file, after this comparison.
	 * <p>
	 * Claude Code also reads {@code .mcp.json} in every folder above a project. One in a folder above the requested
	 * session's project that is not also above the requester's must be a file with the content of the requester's, or
	 * with no server. One that exists in a folder above both projects is refused when the requester's commands may
	 * change or replace it. Claude Code loads settings, skills, agents and commands from each added folder, so each such
	 * file of an added folder must be identical to the requester's file at the same path; the requester's project may
	 * hold more. The requested session's project must have a Git directory of its own, because Claude Code reads the
	 * local settings of the repository that holds a project.
	 *
	 * @param childProject     the requested session's project folder
	 * @param addedDirectories the folders that the requested session adds with {@code --add-dir} and that the requesting
	 *                         session chose
	 * @param requesterWrites  what the commands of the requesting session, and of the sandboxed sessions above it, may
	 *                         write
	 * @param childWrites      what the commands of the requested session may write
	 * @throws NullPointerException    if any of the arguments are null
	 * @throws SessionRefusedException if the requested session is refused
	 * @throws IOException             if a file or folder cannot be read
	 */
	public void requireIdentical(Path childProject, List<Path> addedDirectories, List<ParentPolicy> requesterWrites,
		List<ParentPolicy> childWrites) throws IOException
	{
		requireThat(childProject, "childProject").isNotNull();
		requireThat(addedDirectories, "addedDirectories").isNotNull();
		requireThat(requesterWrites, "requesterWrites").isNotNull();
		requireThat(childWrites, "childWrites").isNotNull();
		Path child = childProject.toRealPath();
		Path requester = requesterProject.toRealPath();

		requireOwnRepository(child);
		Writers writers = new Writers(requesterWrites, childWrites);
		requireNoOtherServersAbove(child, requester, writers);

		Path localSettings = findLocalSettings(requester);
		// The local settings of another folder, such as a main checkout, are judged before the comparison, so that the
		// refusal names them as the file that Claude Code reads for the requester
		if (!localSettings.equals(requester.resolve(LOCAL_SETTINGS)))
		{
			writers.requireRequesterCannotChange(localSettings, "Claude Code reads the requesting session's local " +
				"settings from " + localSettings + ", which the requesting session's commands can change", PROTECT_REMEDY);
		}
		RequesterFiles requesterFiles = new RequesterFiles(requester, requesterProject, localSettings);
		List<Path> requesterPlaces = comparedPlaces(requester, true);

		Comparison projects = new Comparison(child, requesterFiles, true, writers, comparedPlaces(child, true),
			requesterPlaces);
		projects.requireSame(MCP_CONFIGURATION);
		projects.requireSameConfigurationFolder(CONFIGURATION_FOLDER, PROJECT_ENTRIES);
		List<Path> childFolders = checkLinksAndFindFolders(child, writers);
		requireSameNestedFiles(child, childFolders, requesterFiles, writers);
		for (Path directory : addedDirectories)
		{
			Path realDirectory = directory.toRealPath();
			Comparison added = new Comparison(realDirectory, requesterFiles, false, writers,
				comparedPlaces(realDirectory, false), requesterPlaces);
			added.requireSameConfigurationFolder(CONFIGURATION_FOLDER, ADDED_FOLDER_ENTRIES);
			// The folders below an added folder are not compared, so only its links matter here
			checkLinksAndFindFolders(realDirectory, writers);
		}
	}

	/**
	 * Returns the file that Claude Code reads as the local settings of the requesting session's project.
	 *
	 * @param project the real path of the requesting session's project
	 * @return the file, which need not exist
	 * @throws IOException if a Git file or the settings file cannot be read
	 */
	private Path findLocalSettings(Path project) throws IOException
	{
		Path own = project.resolve(LOCAL_SETTINGS);
		Optional<Path> root = findRepositoryRoot(project);
		if (root.isEmpty() || !keepsLocalSettingsAtRoot(root.get()))
			return own;
		Path atRoot = root.get().resolve(LOCAL_SETTINGS);
		// Claude Code still reads a file that an earlier version left in the project while the root has none
		if (Entry.read(atRoot).kind() == Kind.ABSENT)
			return own;
		return atRoot;
	}

	/**
	 * Indicates whether Claude Code keeps the local settings of a repository at its root. Claude Code documents that it
	 * keeps them in the project instead on Windows, when the root is the home folder, and when the user does not own the
	 * root or its {@code .git} or {@code .claude} entry.
	 *
	 * @param root the real path of the repository's root
	 * @return {@code true} if the settings are at the root
	 * @throws IOException if the owner of one of those entries cannot be read
	 */
	private boolean keepsLocalSettingsAtRoot(Path root) throws IOException
	{
		boolean rootIsHome = root.equals(RealPaths.resolve(userHome));
		if (platform.isWindows() || rootIsHome)
			return false;
		for (Path entry : List.of(root, root.resolve(GIT_ENTRY), root.resolve(CONFIGURATION_FOLDER)))
		{
			boolean ownedByAnotherUser = Files.exists(entry, LinkOption.NOFOLLOW_LINKS) &&
				!Files.getOwner(entry, LinkOption.NOFOLLOW_LINKS).equals(user);
			if (ownedByAnotherUser)
				return false;
		}
		return true;
	}

	/**
	 * Returns the folder at which Claude Code keeps the local settings of the repository that holds a folder.
	 *
	 * @param folder the real path of a folder
	 * @return the main checkout of a linked work tree that Claude Code recognizes, otherwise the nearest folder that
	 *   holds {@code .git}, or empty if no repository holds {@code folder}
	 * @throws IOException if a Git file cannot be read
	 */
	private static Optional<Path> findRepositoryRoot(Path folder) throws IOException
	{
		Optional<LinkedWorkTree> workTree = LinkedWorkTree.enclosing(folder);
		if (workTree.isPresent())
		{
			LinkedWorkTree tree = workTree.get();
			boolean hasMainCheckout = tree.claudeCodeRecognizes() &&
				tree.commonDirectory().orElseThrow().endsWith(GIT_ENTRY);
			if (hasMainCheckout)
				return Optional.ofNullable(tree.commonDirectory().orElseThrow().getParent());
			return Optional.of(tree.root());
		}
		for (Path candidate = folder; candidate != null; candidate = candidate.getParent())
		{
			if (Files.isDirectory(candidate.resolve(GIT_ENTRY)))
				return Optional.of(candidate);
		}
		return Optional.empty();
	}

	/**
	 * Compares the skills and commands of the folders below a requested session's project with the requester's.
	 *
	 * @param child     the real path of the requested session's project
	 * @param folders   the paths of the folders below {@code child}
	 * @param requester the requesting session's files
	 * @param writers   what the commands of the two sessions may write
	 * @throws SessionRefusedException if the requested session is refused
	 * @throws IOException             if a file or folder cannot be read
	 */
	private static void requireSameNestedFiles(Path child, List<Path> folders, RequesterFiles requester,
		Writers writers) throws IOException
	{
		for (Path folder : folders)
		{
			Path configuration = child.relativize(folder).resolve(CONFIGURATION_FOLDER);
			// The requester's project may hold more, so there is nothing to compare where the requested one has none
			if (Entry.read(child.resolve(configuration)).kind() == Kind.ABSENT)
				continue;
			List<Path> childPlaces = new ArrayList<>(comparedPlaces(child, true));
			List<Path> requesterPlaces = new ArrayList<>(comparedPlaces(requester.project(), true));
			for (String entry : NESTED_FOLDER_ENTRIES)
			{
				childPlaces.add(child.resolve(configuration).resolve(entry));
				requesterPlaces.add(requester.project().resolve(configuration).resolve(entry));
			}
			Comparison nested = new Comparison(child, requester, false, writers, childPlaces, requesterPlaces);
			nested.requireSameConfigurationFolder(configuration, NESTED_FOLDER_ENTRIES);
		}
	}

	/**
	 * Checks every symbolic link below a folder of a requested session, including those in folders that links lead to,
	 * and returns the folders below it. A folder that several paths lead to is returned once, under a path without links
	 * if it has one below {@code root}. The session is refused at a link that leads outside {@code root} where the
	 * requester's commands can change what it leads to.
	 *
	 * @param root    the real path of the requested session's project or of a folder that it adds
	 * @param writers what the commands of the two sessions may write
	 * @return the paths of the folders
	 * @throws SessionRefusedException if the requested session is refused
	 * @throws IOException             if a folder cannot be listed or a link cannot be read
	 */
	private static List<Path> checkLinksAndFindFolders(Path root, Writers writers) throws IOException
	{
		List<Path> folders = new ArrayList<>();
		Set<Path> listed = new HashSet<>();
		Deque<Path> unlinked = new ArrayDeque<>();
		// Listed after every folder that no link leads to, so that a folder below the root keeps its own path
		Deque<Path> linked = new ArrayDeque<>();
		unlinked.add(root);
		while (!unlinked.isEmpty() || !linked.isEmpty())
		{
			Path folder;
			if (unlinked.isEmpty())
				folder = linked.remove();
			else
				folder = unlinked.remove();
			if (!listed.add(folder.toRealPath()))
				continue;
			if (!folder.equals(root))
				folders.add(folder);
			try (Stream<Path> children = Files.list(folder))
			{
				for (Path child : children.sorted().toList())
				{
					boolean isLink = Files.isSymbolicLink(child);
					// Checked before the folder that the link leads to is listed
					if (isLink)
						writers.requireRequesterCannotChangeOutwardLink(child, root);
					if (!Files.isDirectory(child))
						continue;
					if (isLink)
						linked.add(child);
					else
						unlinked.add(child);
				}
			}
		}
		return folders;
	}

	/**
	 * Refuses a project whose Git directory is not its own. A {@code .git} file, a link and a {@code commondir} file
	 * each make Git, and so Claude Code, use another repository.
	 *
	 * @param project the requested session's project folder
	 * @throws SessionRefusedException if the project has no Git directory of its own
	 */
	private static void requireOwnRepository(Path project) throws SessionRefusedException
	{
		Path repository = project.resolve(GIT_ENTRY);
		boolean ownRepository = Files.isDirectory(repository, LinkOption.NOFOLLOW_LINKS) &&
			Files.notExists(repository.resolve("commondir"), LinkOption.NOFOLLOW_LINKS);
		if (!ownRepository)
		{
			throw new SessionRefusedException(repository + " is not a Git directory that the requested session's " +
				"project has to itself, so Claude Code could read the local settings of another repository. Remove any " +
				".git entry from the request's workspace, or request the session from a session whose commands are not " +
				"sandboxed.");
		}
	}

	/**
	 * Refuses a project above which an {@code .mcp.json} could start a server that the requester's project does not: one
	 * in a folder that is not also above the requester's project and that differs, or one in a folder above both
	 * projects that the requester's commands can change.
	 *
	 * @param child     the requested session's project folder
	 * @param requester the requesting session's project folder
	 * @param writers   what the commands of the two sessions may write
	 * @throws SessionRefusedException if such a file exists
	 * @throws IOException             if a file cannot be read
	 */
	private static void requireNoOtherServersAbove(Path child, Path requester, Writers writers) throws IOException
	{
		Path configuration = requester.resolve(MCP_CONFIGURATION);
		for (Path folder = child.getParent(); folder != null; folder = folder.getParent())
		{
			Path above = folder.resolve(MCP_CONFIGURATION);
			boolean isAboveRequester = requester.startsWith(folder);
			if (!isAboveRequester)
			{
				if (!isAllowedAbove(above, configuration))
				{
					throw new SessionRefusedException(above + ", which Claude Code reads for the requested session because " +
						"it reads " + MCP_CONFIGURATION + " in every folder above a project, differs from " + configuration +
						" of the requesting session's project. Remove " + above + " or make it identical." + REMEDY);
				}
				continue;
			}
			// The requester's own file is compared with the requested session's
			if (!folder.equals(requester) && isServerConfiguration(above))
			{
				writers.requireRequesterCannotChange(above, "The requesting session's commands can change or replace " +
					above + ", which Claude Code reads for the requested session", PROTECT_REMEDY);
			}
		}
	}

	/**
	 * Indicates whether a path holds something that Claude Code could read as an {@code .mcp.json}.
	 *
	 * @param path the path of an {@code .mcp.json}
	 * @return {@code true} if {@code path} is a symbolic link or leads to something other than a folder
	 * @throws IOException if the path cannot be read
	 */
	private static boolean isServerConfiguration(Path path) throws IOException
	{
		Kind kind = Entry.read(path).kind();
		return Files.isSymbolicLink(path) || kind == Kind.FILE || kind == Kind.OTHER;
	}

	/**
	 * Indicates whether an {@code .mcp.json} above a requested session's project starts no server that the requester's
	 * project does not.
	 *
	 * @param above         the path of the {@code .mcp.json} above the requested session's project
	 * @param configuration the path of the {@code .mcp.json} of the requester's project
	 * @return {@code true} if {@code above} is absent or a folder, or is a file, not a link, that holds no server or the
	 *   content of {@code configuration}
	 * @throws IOException if a file cannot be read
	 */
	private static boolean isAllowedAbove(Path above, Path configuration) throws IOException
	{
		// The file that a link leads to can change, so a link is refused whatever it leads to now
		if (Files.isSymbolicLink(above))
			return false;
		Entry entry = Entry.read(above);
		return switch (entry.kind())
		{
			case ABSENT, DIRECTORY -> true;
			case FILE ->
			{
				Entry requesters = Entry.read(configuration);
				boolean sameAsRequester = requesters.kind() == Kind.FILE && Files.mismatch(above, requesters.target()) == -1;
				byte[] noServers = ClaudeMarketplace.EMPTY_MCP_CONFIGURATION.getBytes(UTF_8);
				// The size is checked first, so that a large file is not read into memory
				boolean holdsNoServer = Files.size(above) == noServers.length &&
					Arrays.equals(Files.readAllBytes(above), noServers);
				yield sameAsRequester || holdsNoServer;
			}
			case BROKEN_LINK, OTHER -> false;
		};
	}

	/**
	 * Returns the places of a folder whose files are compared.
	 *
	 * @param folder    the real path of a project or of a folder that a session adds
	 * @param isProject {@code true} if {@code folder} is a session's own project, {@code false} if it is a folder that a
	 *                  session adds
	 * @return the places, which need not exist
	 */
	private static List<Path> comparedPlaces(Path folder, boolean isProject)
	{
		List<String> entries = ADDED_FOLDER_ENTRIES;
		if (isProject)
			entries = PROJECT_ENTRIES;
		List<Path> places = new ArrayList<>();
		for (String entry : entries)
			places.add(folder.resolve(CONFIGURATION_FOLDER).resolve(entry));
		if (isProject)
			places.add(folder.resolve(MCP_CONFIGURATION));
		return places;
	}

	/**
	 * What a path of a compared folder leads to.
	 */
	private enum Kind
	{
		ABSENT,
		FILE,
		DIRECTORY,
		BROKEN_LINK,
		OTHER
	}

	/**
	 * A path of a compared folder.
	 *
	 * @param kind   what the path leads to
	 * @param target the real path of the file or folder that the path leads to, the text of a link that leads to no file,
	 *               or {@code null} if the path is absent
	 */
	private record Entry(Kind kind, Path target)
	{
		private static final Entry ABSENT = new Entry(Kind.ABSENT, null);

		/**
		 * Reads what a path leads to, following symbolic links. A sandbox's placeholder file counts as absent.
		 *
		 * @param path a path
		 * @return what the path leads to
		 * @throws IOException if the path cannot be read
		 */
		static Entry read(Path path) throws IOException
		{
			BasicFileAttributes attributes;
			try
			{
				attributes = Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
			}
			catch (NoSuchFileException _)
			{
				return ABSENT;
			}
			catch (FileSystemException e)
			{
				// Linux reports a path below a file with this exception instead
				if (isBelowFile(path))
					return ABSENT;
				throw e;
			}

			Path target;
			try
			{
				target = path.toRealPath();
			}
			catch (FileSystemException e)
			{
				if (attributes.isSymbolicLink())
					return new Entry(Kind.BROKEN_LINK, Files.readSymbolicLink(path));
				throw e;
			}
			BasicFileAttributes targetAttributes = Files.readAttributes(target, BasicFileAttributes.class);
			if (SandboxPlaceholderFiles.isPlaceholder(target, targetAttributes))
				return ABSENT;
			if (targetAttributes.isDirectory())
				return new Entry(Kind.DIRECTORY, target);
			if (targetAttributes.isRegularFile())
				return new Entry(Kind.FILE, target);
			return new Entry(Kind.OTHER, target);
		}

		/**
		 * Indicates whether a path continues below a file.
		 *
		 * @param path a path
		 * @return {@code true} if an ancestor of {@code path} is a regular file
		 */
		private static boolean isBelowFile(Path path)
		{
			for (Path ancestor = path.getParent(); ancestor != null; ancestor = ancestor.getParent())
			{
				if (Files.isRegularFile(ancestor))
					return true;
			}
			return false;
		}

		/**
		 * Returns the names that a folder holds.
		 *
		 * @return the names, or an empty list if the path does not lead to a folder
		 * @throws IOException if the folder cannot be listed
		 */
		List<String> names() throws IOException
		{
			if (kind != Kind.DIRECTORY)
				return List.of();
			try (Stream<Path> children = Files.list(target))
			{
				return children.map(child -> child.getFileName().toString()).toList();
			}
		}
	}

	/**
	 * What the commands of the two sessions may write.
	 *
	 * @param requester what the commands of the requesting session, and of the sandboxed sessions above it, may write
	 * @param requested what the commands of the requested session may write
	 */
	private record Writers(List<ParentPolicy> requester, List<ParentPolicy> requested)
	{
		/**
		 * Refuses a path that is reached through a symbolic link when the commands of a session can change what it leads
		 * to, or a link on the way there. A path that no link leads to is accepted.
		 *
		 * @param path           a compared path, below the real path of its compared folder
		 * @param entry          what the path leads to
		 * @param comparedPlaces the compared places of that folder; a link that stays among them is accepted
		 * @throws SessionRefusedException if the commands of a session can change what the link leads to
		 * @throws IOException             if a link cannot be read
		 */
		private void requireUnwritableTarget(Path path, Entry entry, List<Path> comparedPlaces) throws IOException
		{
			boolean isLink = Files.isSymbolicLink(path);
			if (!isLink && entry.kind() == Kind.ABSENT)
				return;
			Path parent = path.getParent().toRealPath();
			if (!isLink && parent.equals(path.getParent()))
				return;

			Path destination = parent.resolve(path.getFileName());
			if (isLink)
				destination = parent.resolve(Files.readSymbolicLink(path));
			Path target = RealPaths.resolve(destination);
			List<Path> linkFolders = RealPaths.findLinkFolders(destination);
			boolean staysCompared = RealPaths.isInsideAny(target, comparedPlaces) &&
				linkFolders.stream().allMatch(folder -> RealPaths.isInsideAny(folder, comparedPlaces));
			if (staysCompared)
				return;

			List<Path> changeable = new ArrayList<>();
			changeable.add(target);
			changeable.addAll(linkFolders);
			requireUnwritable(requester, "requesting", path, changeable);
			requireUnwritable(requested, "requested", path, changeable);
		}

		/**
		 * Refuses a compared file, or a compared symbolic link, of the requesting session that its commands may change or
		 * replace.
		 *
		 * @param file the file or link
		 * @throws SessionRefusedException if the commands may change or replace it
		 * @throws IOException             if a link cannot be read
		 */
		private void requireRequesterCannotChange(Path file) throws IOException
		{
			requireRequesterCannotChange(file, "The requesting session's commands can change or replace " + file,
				WRITABLE_FILE_REMEDY);
		}

		/**
		 * Refuses a path that the requesting session's commands may change or replace, as
		 * {@link #requireUnchangeable} decides.
		 *
		 * @param path   the absolute path, which need not exist
		 * @param claim  how the refusal names the path and says that the commands can change it
		 * @param remedy what the refusal tells the requester to do, without the final period
		 * @throws SessionRefusedException if the commands may change or replace what is at {@code path}
		 * @throws IOException             if a link cannot be read
		 */
		private void requireRequesterCannotChange(Path path, String claim, String remedy) throws IOException
		{
			for (ParentPolicy policy : requester)
			{
				String fix = chooseRemedy(policy, "requesting", "remove the file from both sessions' files", remedy);
				try
				{
					requireUnchangeable(policy, path, fix);
				}
				catch (PolicyRefusal e)
				{
					throw new SessionRefusedException(claim + ": " + e.reason() + ". " + fix + "." + RESUMED_SESSION_REMEDY, e);
				}
			}
		}

		/**
		 * Returns what a refusal tells the requester to do. When CAT cannot tell all that a session's commands may write,
		 * no folder is known to be out of their reach, so protecting a file or moving a link's target does not help.
		 *
		 * @param policy            what the session's commands may write
		 * @param session           which of the two sessions it is, as the refusal names it
		 * @param removal           what the requester can remove instead, as part of a sentence
		 * @param knownWritesRemedy what the refusal says when CAT can tell what the commands may write, without the final
		 *                          period
		 * @return the remedy, without the final period
		 */
		private static String chooseRemedy(ParentPolicy policy, String session, String removal, String knownWritesRemedy)
		{
			if (!writesUnknownPaths(policy))
				return knownWritesRemedy;
			return "Start the " + session + " session, and each sandboxed session above it, with sandbox settings and " +
				"options that CAT knows, " + removal + ", or request the session from a session whose commands are not " +
				"sandboxed";
		}

		/**
		 * Indicates whether CAT cannot tell all that a session's commands may write.
		 *
		 * @param policy what the session's commands may write
		 * @return {@code true} if the commands are sandboxed and may write more than the policy holds
		 */
		private static boolean writesUnknownPaths(ParentPolicy policy)
		{
			return policy.sandboxed() && policy.writeUncertainties().contains(WriteUncertainty.MAY_WRITE_MORE);
		}

		/**
		 * Refuses a path when a session's commands may change what is there: write it, a symbolic link on the way to it,
		 * or a folder above either, which lets them move a folder on the path away and put another one in its place. When
		 * CAT cannot tell all that the commands may write, they may write any folder.
		 *
		 * @param policy what the session's commands may write
		 * @param path   the absolute path, which need not exist
		 * @param fix    what the user does to fix the refusal, without the final period
		 * @throws PolicyRefusal if the commands may change or replace what is at {@code path}
		 * @throws IOException   if a link cannot be read
		 */
		private static void requireUnchangeable(ParentPolicy policy, Path path, String fix)
			throws IOException, PolicyRefusal
		{
			if (writesUnknownPaths(policy))
			{
				throw new PolicyRefusal("CAT cannot read all of what the session's sandbox lets its commands write, so " +
					"they may write any folder above " + path, fix, path);
			}
			// The folders that hold the path and what it leads to are checked first, so that the refusal names a folder
			// that the commands may write rather than a file inside it
			for (Path reached : List.of(path, RealPaths.resolve(path)))
			{
				Path folder = reached.getParent();
				if (folder != null)
					policy.requireTrusted(folder);
			}
			policy.requireTrustedWithParents(path, fix);
		}

		/**
		 * Refuses a link that leads outside a folder of the requested session when the requesting session's commands can
		 * change what it leads to: the file or folder that it reaches, anything below that folder or reached from a link
		 * there, a folder above it, or a link on the way.
		 *
		 * @param link a symbolic link
		 * @param root the real path of the requested session's project or of a folder that it adds, below which the link
		 *             was found
		 * @throws SessionRefusedException if the commands can change what the link leads to
		 * @throws IOException             if a link cannot be read or a folder cannot be listed
		 */
		private void requireRequesterCannotChangeOutwardLink(Path link, Path root) throws IOException
		{
			Path destination = link.getParent().toRealPath().resolve(Files.readSymbolicLink(link));
			Path target = RealPaths.resolve(destination);
			List<Path> linkFolders = RealPaths.findLinkFolders(destination);
			boolean staysInside = target.startsWith(root) &&
				linkFolders.stream().allMatch(folder -> folder.startsWith(root));
			if (staysInside)
				return;

			for (ParentPolicy policy : requester)
			{
				String fix = chooseRemedy(policy, "requesting", "remove the link", LINK_REMEDY);
				try
				{
					requireUnchangeable(policy, target, fix);
					for (Path folder : linkFolders)
						requireUnchangeable(policy, folder, fix);
					policy.requireTrustedTreeDespiteUnreadWrites(target);
				}
				catch (PolicyRefusal e)
				{
					throw new SessionRefusedException(link + " is a symbolic link that leads to " + target + ", which the " +
						"requesting session's commands can change: " + e.reason() + ". The requested session can read what a " +
						"link leads to, and those commands could change it after CAT compares the files, for example by putting " +
						"a folder with a .claude skill there, so a link that leads outside " + root + " must lead to a place " +
						"that they cannot write. " + fix + "." + RESUMED_SESSION_REMEDY, e);
				}
			}
		}

		/**
		 * Refuses a link when one session's commands can change one of the places that decide what it leads to.
		 *
		 * @param policies what the session's commands may write
		 * @param session  which of the two sessions it is, as the refusal names it
		 * @param path     the compared path that the link leads from
		 * @param places   the real paths of the link's target and of the folders that hold the links on the way to it
		 * @throws SessionRefusedException if the session's commands can change one of {@code places}
		 * @throws IOException             if a link cannot be read
		 */
		private static void requireUnwritable(List<ParentPolicy> policies, String session, Path path, List<Path> places)
			throws IOException
		{
			for (ParentPolicy policy : policies)
			{
				String fix = chooseRemedy(policy, session, "remove the link", LINK_REMEDY);
				for (Path place : places)
				{
					try
					{
						policy.requireTrustedWithParents(place, fix);
					}
					catch (PolicyRefusal e)
					{
						throw new SessionRefusedException(path + " leads through a symbolic link to " + places.getFirst() +
							", which the " + session + " session's commands can change: " + e.reason() + ". " + LINK_REQUIREMENT +
							fix + "." + RESUMED_SESSION_REMEDY, e);
					}
				}
			}
		}
	}

	/**
	 * The folders that two entries lead to, whose contents are compared once, so that links that form a cycle end.
	 *
	 * @param own       the real path of the requested session's folder, or {@code null} if it has none
	 * @param requester the real path of the requesting session's folder, or {@code null} if it has none
	 */
	private record FolderPair(Path own, Path requester)
	{
	}

	/**
	 * The files of a requesting session that a requested session's are compared with.
	 *
	 * @param project       the real path of the requesting session's project
	 * @param namedProject  the path that the requesting session's project is given by, which can lead through symbolic
	 *                      links
	 * @param localSettings the file that Claude Code reads as the requesting session's local settings
	 */
	private record RequesterFiles(Path project, Path namedProject, Path localSettings)
	{
		/**
		 * Returns the requester's file at a path of its project.
		 *
		 * @param relative the path relative to a project
		 * @return the file, which need not exist
		 */
		Path resolve(Path relative)
		{
			if (relative.equals(LOCAL_SETTINGS))
				return localSettings;
			return project.resolve(relative);
		}

		/**
		 * Returns the requester's file at a path of its project, below the path that the project is given by, so that a
		 * check of what may replace the file also reaches the symbolic links on the way to the project.
		 *
		 * @param relative the path relative to a project
		 * @return the file, which need not exist; local settings outside the project are returned as {@link #resolve} does
		 */
		Path resolveAsNamed(Path relative)
		{
			Path file = resolve(relative);
			if (!file.equals(project.resolve(relative)))
				return file;
			return namedProject.resolve(relative);
		}

		/**
		 * Returns how a refusal names the requester's file at a path of its project.
		 *
		 * @param relative the path relative to a project
		 * @return the name
		 */
		String describe(Path relative)
		{
			Path file = resolve(relative);
			if (file.equals(project.resolve(relative)))
				return relative + " in the requesting session's project " + project;
			return "the local settings file " + file + " that Claude Code reads for the requesting session";
		}
	}

	/**
	 * The comparison of one folder of a requested session with the requesting session's project.
	 */
	private static final class Comparison
	{
		private final Path folder;
		private final RequesterFiles requester;
		private final boolean requiresAll;
		private final Writers writers;
		private final List<Path> ownPlaces;
		private final List<Path> requesterPlaces;
		/**
		 * The folders whose contents this comparison has compared or is comparing, which it does not compare again.
		 */
		private final Set<FolderPair> compared = new HashSet<>();

		/**
		 * Creates a comparison.
		 *
		 * @param folder          the real path of the requested session's project or of a folder that it adds
		 * @param requester       the requesting session's files
		 * @param requiresAll     {@code true} if {@code folder} must hold every compared file of the requester,
		 *                        {@code false} if it may hold fewer
		 * @param writers         what the commands of the two sessions may write
		 * @param ownPlaces       the compared places of {@code folder}
		 * @param requesterPlaces the compared places of the requester's project
		 */
		Comparison(Path folder, RequesterFiles requester, boolean requiresAll, Writers writers, List<Path> ownPlaces,
			List<Path> requesterPlaces)
		{
			this.folder = folder;
			this.requester = requester;
			this.requiresAll = requiresAll;
			this.writers = writers;
			this.ownPlaces = ownPlaces;
			this.requesterPlaces = requesterPlaces;
		}

		/**
		 * Compares the entries of the {@code .claude} folder that can make Claude Code run programs.
		 *
		 * @param configurationFolder the {@code .claude} folder's path relative to each of the two folders
		 * @param entries             the names of those entries
		 * @throws SessionRefusedException if the requested session is refused
		 * @throws IOException             if a file or folder cannot be read
		 */
		void requireSameConfigurationFolder(Path configurationFolder, List<String> entries) throws IOException
		{
			Entry own = Entry.read(folder.resolve(configurationFolder));
			Entry requesters = Entry.read(requester.resolve(configurationFolder));
			requireUnwritableTargets(configurationFolder, own, requesters);
			// A link that leads elsewhere can gain any of the entries later, so it is also judged as a whole
			if (leavesFolder(own))
			{
				requireSameTarget(configurationFolder, own, requesters);
				if (own.kind() == Kind.BROKEN_LINK)
					return;
			}
			for (String entry : entries)
				requireSame(configurationFolder.resolve(entry));
		}

		/**
		 * Compares one path, and everything below it.
		 *
		 * @param relative the path relative to each of the two folders
		 * @throws SessionRefusedException if the requested session is refused
		 * @throws IOException             if a file or folder cannot be read
		 */
		void requireSame(Path relative) throws IOException
		{
			Entry own = Entry.read(folder.resolve(relative));
			Entry requesters = Entry.read(requester.resolve(relative));
			requireUnwritableTargets(relative, own, requesters);
			if (leavesFolder(own))
			{
				requireSameTarget(relative, own, requesters);
				// The links inside a folder that both sessions lead to are still checked
				if (own.kind() == Kind.BROKEN_LINK)
					return;
			}
			switch (own.kind())
			{
				case FILE ->
				{
					boolean identical = requesters.kind() == Kind.FILE &&
						Files.mismatch(own.target(), requesters.target()) == -1;
					if (!identical)
						throw differs(relative);
					writers.requireRequesterCannotChange(requester.resolveAsNamed(relative));
				}
				case ABSENT, DIRECTORY ->
				{
					boolean requesterHoldsFile = requesters.kind() == Kind.FILE || requesters.kind() == Kind.OTHER;
					if (requiresAll && requesterHoldsFile)
						throw differs(relative);
					requireSameChildren(relative, own, requesters);
				}
				case OTHER -> throw differs(relative);
				case BROKEN_LINK -> throw new AssertionError("A link to no file leaves every folder: " + relative);
			}
		}

		/**
		 * Refuses a compared path, of either session, when a symbolic link leads from it to a place that the commands of a
		 * session can write, and a symbolic link of the requester that its commands can replace.
		 *
		 * @param relative   the path relative to each of the two folders
		 * @param own        the requested session's entry at {@code relative}
		 * @param requesters the requesting session's entry at {@code relative}
		 * @throws SessionRefusedException if the requested session is refused
		 * @throws IOException             if a link cannot be read
		 */
		private void requireUnwritableTargets(Path relative, Entry own, Entry requesters) throws IOException
		{
			writers.requireUnwritableTarget(folder.resolve(relative), own, ownPlaces);
			writers.requireUnwritableTarget(requester.resolve(relative), requesters, requesterPlaces);
			// A link is judged here, because what it leads to is compared once, possibly under another path
			if (Files.isSymbolicLink(requester.resolve(relative)))
				writers.requireRequesterCannotChange(requester.resolveAsNamed(relative));
		}

		/**
		 * Compares what two folders hold.
		 *
		 * @param relative   the folders' path relative to each of the two compared folders
		 * @param own        the requested session's entry at {@code relative}
		 * @param requesters the requesting session's entry at {@code relative}
		 * @throws SessionRefusedException if the requested session is refused
		 * @throws IOException             if a file or folder cannot be read
		 */
		private void requireSameChildren(Path relative, Entry own, Entry requesters) throws IOException
		{
			if (!compared.add(new FolderPair(own.target(), requesters.target())))
				return;
			SortedSet<String> names = new TreeSet<>(own.names());
			if (requiresAll)
				names.addAll(requesters.names());
			for (String name : names)
				requireSame(relative.resolve(name));
		}

		/**
		 * Indicates whether an entry of the requested session leads outside the compared folder or to no file.
		 *
		 * @param own the entry
		 * @return {@code true} if the entry is a link to no file or leads to a file or folder outside the compared folder
		 */
		private boolean leavesFolder(Entry own)
		{
			return own.kind() == Kind.BROKEN_LINK || (own.target() != null && !own.target().startsWith(folder));
		}

		/**
		 * Accepts an entry that leads outside the compared folder only if the requester's entry leads to the same place,
		 * and a link to no file only if the requester's entry is a link that names the same absolute path.
		 *
		 * @param relative   the entry's path relative to each of the two folders
		 * @param own        the requested session's entry
		 * @param requesters the requesting session's entry
		 * @throws SessionRefusedException if the requester's entry leads elsewhere
		 */
		private void requireSameTarget(Path relative, Entry own, Entry requesters) throws SessionRefusedException
		{
			// A relative link to no file names a different place in each project, where different files can appear
			boolean samePlace = own.equals(requesters) && (own.kind() != Kind.BROKEN_LINK || own.target().isAbsolute());
			if (samePlace)
				return;
			String destination = "to " + own.target() + ", outside " + folder + ",";
			String linkRemedy = "";
			if (own.kind() == Kind.BROKEN_LINK)
			{
				destination = "to no file";
				linkRemedy = " Remove the link, or create the file that it names.";
			}
			throw new SessionRefusedException(folder.resolve(relative) + " of the requested session leads " + destination +
				" and " + requester.describe(relative) + " does not lead to the same place." + linkRemedy + REMEDY);
		}

		/**
		 * Returns the refusal of a path whose content differs.
		 *
		 * @param relative the path relative to each of the two folders
		 * @return the refusal
		 */
		private SessionRefusedException differs(Path relative)
		{
			return new SessionRefusedException(folder.resolve(relative) + " of the requested session differs from " +
				requester.describe(relative) + "." + REMEDY);
		}
	}
}
