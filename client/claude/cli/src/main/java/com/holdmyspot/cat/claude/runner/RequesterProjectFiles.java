package com.holdmyspot.cat.claude.runner;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.common.SandboxPlaceholderFiles;
import com.holdmyspot.cat.common.runner.policy.SessionRefusedException;
import java.io.IOException;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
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
 * every file under {@code .claude/skills}, {@code .claude/agents}, {@code .claude/commands} and {@code .claude/hooks}.
 * The comparison reads each file once. A process that may write a file can change it afterwards, before Claude Code
 * reads it.
 *
 * @param requesterProject the requesting session's project folder
 */
public record RequesterProjectFiles(Path requesterProject)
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
	 * What a refusal tells the requester to do.
	 */
	private static final String REMEDY = " A session whose commands run in a sandbox may start a Claude Code session " +
		"only with Claude Code project files identical to its own, because those files can make the new session run " +
		"programs outside the sandbox. Request the session with identical files, or request it from a session whose " +
		"commands are not sandboxed. A resumed session keeps the project copy of its earlier turns, so request a new " +
		"session instead of resuming it.";

	/**
	 * Creates the comparison with a requesting session's project.
	 *
	 * @param requesterProject the requesting session's project folder
	 * @throws NullPointerException     if {@code requesterProject} is null
	 * @throws IllegalArgumentException if {@code requesterProject} is not absolute
	 */
	public RequesterProjectFiles
	{
		requireThat(requesterProject, "requesterProject").isAbsolute();
	}

	/**
	 * Refuses a requested session whose files differ from the requesting session's.
	 * <p>
	 * A file that only one of the two projects holds differs. A symbolic link counts as what it leads to, but a link of
	 * the requested session that leads outside its folder is accepted only if the requesting session's entry at the
	 * same path leads to the same place, and one that leads to no file only if both links name the same absolute path.
	 * An empty file that a sandbox put at a protected name counts as absent.
	 * <p>
	 * Claude Code also reads {@code .mcp.json} in every folder above a project. One in a folder above the requested
	 * session's project that is not also above the requester's must be a file with the content of the requester's, or
	 * with no server. Claude Code loads settings, skills, agents and commands from each added folder, so each such file
	 * of an added folder must be identical to the requester's file at the same path; the requester's project may hold
	 * more. The requested session's project must have a Git directory of its own, because Claude Code reads the local
	 * settings of the repository that holds a project.
	 *
	 * @param childProject     the requested session's project folder
	 * @param addedDirectories the folders that the requested session adds with {@code --add-dir} and that the requesting
	 *                         session chose
	 * @throws NullPointerException    if any of the arguments are null
	 * @throws SessionRefusedException if the requested session is refused
	 * @throws IOException             if a file or folder cannot be read
	 */
	public void requireIdentical(Path childProject, List<Path> addedDirectories) throws IOException
	{
		requireThat(childProject, "childProject").isNotNull();
		requireThat(addedDirectories, "addedDirectories").isNotNull();
		Path child = childProject.toRealPath();
		Path requester = requesterProject.toRealPath();

		requireOwnRepository(child);
		requireNoOtherServersAbove(child, requester);

		Comparison projects = new Comparison(child, requester, true);
		projects.requireSame(MCP_CONFIGURATION);
		projects.requireSameConfigurationFolder(PROJECT_ENTRIES);
		for (Path directory : addedDirectories)
		{
			Comparison added = new Comparison(directory.toRealPath(), requester, false);
			added.requireSameConfigurationFolder(ADDED_FOLDER_ENTRIES);
		}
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
		Path repository = project.resolve(".git");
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
	 * Refuses a project above which a folder that is not also above the requester's project holds an {@code .mcp.json}
	 * that could start a server that the requester's project does not.
	 *
	 * @param child     the requested session's project folder
	 * @param requester the requesting session's project folder
	 * @throws SessionRefusedException if such a file exists
	 * @throws IOException             if a file cannot be read
	 */
	private static void requireNoOtherServersAbove(Path child, Path requester) throws IOException
	{
		Path configuration = requester.resolve(MCP_CONFIGURATION);
		for (Path folder = child.getParent(); folder != null && !requester.startsWith(folder); folder = folder.getParent())
		{
			Path above = folder.resolve(MCP_CONFIGURATION);
			if (!isAllowedAbove(above, configuration))
			{
				throw new SessionRefusedException(above + ", which Claude Code reads for the requested session because it " +
					"reads " + MCP_CONFIGURATION + " in every folder above a project, differs from " + configuration +
					" of the requesting session's project. Remove " + above + " or make it identical." + REMEDY);
			}
		}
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
	 * The folders that two entries lead to, whose contents are compared once, so that links that form a cycle end.
	 *
	 * @param own       the real path of the requested session's folder, or {@code null} if it has none
	 * @param requester the real path of the requesting session's folder, or {@code null} if it has none
	 */
	private record FolderPair(Path own, Path requester)
	{
	}

	/**
	 * The comparison of one folder of a requested session with the requesting session's project.
	 */
	private static final class Comparison
	{
		private final Path folder;
		private final Path requester;
		private final boolean isProject;
		/**
		 * The folders whose contents this comparison has compared or is comparing, which it does not compare again.
		 */
		private final Set<FolderPair> compared = new HashSet<>();

		/**
		 * Creates a comparison.
		 *
		 * @param folder    the real path of the requested session's project or of a folder that it adds
		 * @param requester the real path of the requesting session's project
		 * @param isProject {@code true} if {@code folder} is the requested session's project, whose files must be all of
		 *                  the requester's, {@code false} if it is an added folder, which may hold fewer
		 */
		Comparison(Path folder, Path requester, boolean isProject)
		{
			this.folder = folder;
			this.requester = requester;
			this.isProject = isProject;
		}

		/**
		 * Compares the entries of the {@code .claude} folder that can make Claude Code run programs.
		 *
		 * @param entries the names of those entries
		 * @throws SessionRefusedException if the requested session is refused
		 * @throws IOException             if a file or folder cannot be read
		 */
		void requireSameConfigurationFolder(List<String> entries) throws IOException
		{
			Entry own = Entry.read(folder.resolve(CONFIGURATION_FOLDER));
			// A link that leads elsewhere can gain any of the entries later, so it is judged as a whole
			if (leavesFolder(own))
			{
				requireSameTarget(CONFIGURATION_FOLDER, own, Entry.read(requester.resolve(CONFIGURATION_FOLDER)));
				return;
			}
			for (String entry : entries)
				requireSame(CONFIGURATION_FOLDER.resolve(entry));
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
			if (leavesFolder(own))
			{
				requireSameTarget(relative, own, requesters);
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
				}
				case ABSENT, DIRECTORY ->
				{
					boolean requesterHoldsFile = requesters.kind() == Kind.FILE || requesters.kind() == Kind.OTHER;
					if (isProject && requesterHoldsFile)
						throw differs(relative);
					requireSameChildren(relative, own, requesters);
				}
				case OTHER -> throw differs(relative);
				case BROKEN_LINK -> throw new AssertionError("A link to no file leaves every folder: " + relative);
			}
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
			if (isProject)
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
			String destination = "outside " + folder;
			String linkRemedy = "";
			if (own.kind() == Kind.BROKEN_LINK)
			{
				destination = "to no file";
				linkRemedy = " Remove the link, or create the file that it names.";
			}
			throw new SessionRefusedException(folder.resolve(relative) + " of the requested session leads " + destination +
				", and " + relative + " of the requesting session's project " + requester +
				" does not lead to the same place." + linkRemedy + REMEDY);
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
				relative + " in the requesting session's project " + requester + "." + REMEDY);
		}
	}
}
