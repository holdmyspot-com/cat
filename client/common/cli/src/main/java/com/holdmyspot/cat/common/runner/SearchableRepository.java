package com.holdmyspot.cat.common.runner;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static java.nio.charset.StandardCharsets.UTF_8;
import static java.nio.file.FileVisitResult.CONTINUE;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

/**
 * The checks that a session project's repository passes before a search reads what it holds, so that Git reads only
 * files below the project's {@code .git} folder and can list everything that the repository holds: the folder's entries
 * are checked before Git reads the repository, and the names of its settings before any command that applies them. The
 * session can write that folder, so a repository that fails a check is not searched.
 */
final class SearchableRepository
{
	/**
	 * The names of the configuration files that Git reads in the {@code .git} folder and in the folder of each linked
	 * work tree.
	 */
	private static final List<String> CONFIGURATION_FILES = List.of("config", "config.worktree");
	/**
	 * The entries of a {@code .git} folder with which Git reads files outside the folder or lists only part of what the
	 * repository holds: the folder of another repository that it shares, the object stores that it borrows from, the
	 * commits at which its history is cut or rewritten, and the repositories of its submodules.
	 */
	private static final List<String> UNSEARCHABLE_ENTRIES = List.of("commondir", "objects/info/alternates", "shallow",
		"info/grafts", "modules");
	/**
	 * The most linked work trees that a search reads, because it runs Git once for each. CAT creates none, and a session
	 * needs only a few.
	 */
	private static final int MAXIMUM_WORKTREES = 100;
	/**
	 * The largest configuration file that Git reads for a search, in bytes, which is 1 MiB: far more than a repository's
	 * settings take, and little enough for Git to hold.
	 */
	private static final int MAXIMUM_CONFIGURATION_BYTES = 1024 * 1024;
	/**
	 * The longest {@code commondir} file that is read: it holds one path.
	 */
	private static final int MAXIMUM_COMMONDIR_BYTES = 4096;

	/**
	 * Checks the repository of a session's project and finds its Git folders, without running Git.
	 *
	 * @param project  the session's project folder
	 * @param deadline the time by which the search must end
	 * @return the repository's Git folder and that of each linked work tree, relative to the project
	 * @throws SearchRefusal if the project holds no repository; if the repository holds a link, a special file, an
	 *                       entry that cannot be read, an entry that takes Git outside the repository or hides part of
	 *                       it, or more than 100 linked work trees; or if the time ends
	 * @throws IOException   if the repository cannot be listed
	 */
	static List<String> findGitFolders(Path project, SearchDeadline deadline) throws IOException
	{
		Path repository = project.resolve(".git");
		if (!Files.isDirectory(repository, NOFOLLOW_LINKS))
			throw new SearchRefusal("the session's project holds no repository at " + repository);
		requirePlainEntries(repository, deadline);
		for (String entry : UNSEARCHABLE_ENTRIES)
		{
			Path found = repository.resolve(entry);
			if (!Files.notExists(found, NOFOLLOW_LINKS))
			{
				throw new SearchRefusal("CAT does not search a repository that holds " + found +
					", with which Git can miss part of what the repository holds");
			}
		}

		List<String> gitFolders = new ArrayList<>(List.of(".git"));
		for (Path linked : findWorktreeFolders(repository.resolve("worktrees")))
		{
			requireSharesRepository(linked, repository);
			gitFolders.add(".git/worktrees/" + linked.getFileName());
		}
		return gitFolders;
	}

	/**
	 * Requires that no configuration file of the repository holds a setting with which Git reads other files or
	 * interprets the repository differently: {@code include.*}, {@code includeIf.*} or {@code extensions.*}. CAT's setup
	 * of a session project's repository writes none of them. Git reads only the names of the settings to check them, and
	 * no file of more than 1 MiB.
	 *
	 * @param git        runs Git for the search
	 * @param project    the session's project folder
	 * @param gitFolders the Git folders that {@link #findGitFolders} found in the project
	 * @throws SearchRefusal if a configuration file is larger than 1 MiB or holds such a setting, or Git cannot list its
	 *                       settings
	 * @throws IOException   if Git cannot be run
	 */
	static void requireOwnSettings(SearchGit git, Path project, List<String> gitFolders) throws IOException
	{
		for (String gitFolder : gitFolders)
		{
			for (String name : CONFIGURATION_FILES)
			{
				Path file = project.resolve(gitFolder).resolve(name).toAbsolutePath();
				if (Files.notExists(file, NOFOLLOW_LINKS))
					continue;
				if (Files.size(file) > MAXIMUM_CONFIGURATION_BYTES)
					throw new SearchRefusal(file + " is larger than 1 MiB, which is the most that CAT lets Git read of it");
				git.forEachSettingName(file, setting -> requireOwnSetting(file, setting));
			}
		}
	}

	/**
	 * Requires that a setting does not take Git to other files or change how Git interprets the repository.
	 *
	 * @param file    the configuration file that holds the setting
	 * @param setting the setting's name, with its section in lower case
	 * @throws SearchRefusal if the setting does
	 */
	private static void requireOwnSetting(Path file, String setting) throws SearchRefusal
	{
		// An include would have Git read files outside the repository, and an extension can have it read less than the
		// repository holds
		boolean changesWhatGitReads = setting.startsWith("include.") || setting.startsWith("includeif.") ||
			setting.startsWith("extensions.");
		if (changesWhatGitReads)
		{
			throw new SearchRefusal(file + " holds an include or extension setting, with which Git can read other files or " +
				"miss part of what the repository holds");
		}
	}

	/**
	 * Requires that everything below a folder is a folder or a regular file that can be read. No link is followed.
	 *
	 * @param repository the folder
	 * @param deadline   the time by which the search must end
	 * @throws SearchRefusal if an entry is a link, a Windows junction or a special file, or cannot be read, or if the
	 *                       time ends
	 * @throws IOException   if a folder cannot be listed
	 */
	private static void requirePlainEntries(Path repository, SearchDeadline deadline) throws IOException
	{
		Files.walkFileTree(repository, new SimpleFileVisitor<>()
		{
			@Override
			public FileVisitResult preVisitDirectory(Path folder, BasicFileAttributes attributes) throws IOException
			{
				requirePlainEntry(folder, attributes, deadline);
				return CONTINUE;
			}

			@Override
			public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) throws IOException
			{
				requirePlainEntry(file, attributes, deadline);
				return CONTINUE;
			}

			@Override
			public FileVisitResult visitFileFailed(Path file, IOException failure) throws IOException
			{
				throw new SearchRefusal("CAT cannot read " + file, failure);
			}
		});
	}

	/**
	 * Requires that an entry is a folder or a regular file that can be read.
	 *
	 * @param entry      the entry
	 * @param attributes the entry's attributes, read without following a link
	 * @param deadline   the time by which the search must end
	 * @throws SearchRefusal if the entry is a link, a Windows junction or a special file, or cannot be read, or if the
	 *                       time ends
	 */
	private static void requirePlainEntry(Path entry, BasicFileAttributes attributes, SearchDeadline deadline)
		throws SearchRefusal
	{
		deadline.remaining();
		// A Windows junction reports itself as "other", as a named pipe or a socket does
		if (attributes.isSymbolicLink() || attributes.isOther())
		{
			throw new SearchRefusal("CAT does not search a repository that holds " + entry +
				", which is neither a regular file nor a folder");
		}
		if (!Files.isReadable(entry))
			throw new SearchRefusal("CAT cannot read " + entry);
	}

	/**
	 * Finds the folders that Git keeps for linked work trees.
	 *
	 * @param worktrees the folder that holds them, which need not exist
	 * @return the folders, in the order of their names
	 * @throws SearchRefusal if there are more than 100
	 * @throws IOException   if the folder cannot be listed
	 */
	private static List<Path> findWorktreeFolders(Path worktrees) throws IOException
	{
		if (!Files.isDirectory(worktrees, NOFOLLOW_LINKS))
			return List.of();
		List<Path> folders;
		try (Stream<Path> entries = Files.list(worktrees))
		{
			folders = entries.filter(Files::isDirectory).limit(MAXIMUM_WORKTREES + 1).sorted().toList();
		}
		if (folders.size() > MAXIMUM_WORKTREES)
		{
			throw new SearchRefusal(worktrees + " holds more than " + MAXIMUM_WORKTREES +
				" folders, which is the most that CAT searches");
		}
		return folders;
	}

	/**
	 * Requires that Git, reading the folder of a linked work tree, reads the repository that holds that folder.
	 *
	 * @param folder     the linked work tree's Git folder
	 * @param repository the repository's {@code .git} folder
	 * @throws SearchRefusal if the folder's {@code commondir} file is missing or does not lead to the repository
	 * @throws IOException   if the file cannot be read or its path cannot be resolved
	 */
	private static void requireSharesRepository(Path folder, Path repository) throws IOException
	{
		Path file = folder.resolve("commondir");
		boolean leadsToRepository = false;
		if (Files.isRegularFile(file, NOFOLLOW_LINKS))
		{
			byte[] content;
			try (InputStream input = Files.newInputStream(file))
			{
				content = input.readNBytes(MAXIMUM_COMMONDIR_BYTES + 1);
			}
			// Git takes the whole content as the path, apart from the line ends at its end
			int length = content.length;
			while (length > 0 && (content[length - 1] == '\n' || content[length - 1] == '\r'))
				--length;
			leadsToRepository = content.length <= MAXIMUM_COMMONDIR_BYTES &&
				leadsTo(folder, new String(content, 0, length, UTF_8), repository.toRealPath());
		}
		if (!leadsToRepository)
			throw new SearchRefusal(folder + " holds no commondir file that leads to " + repository);
	}

	/**
	 * Indicates whether a path leads from a folder to another folder.
	 *
	 * @param folder the folder at which a relative path starts
	 * @param path   the path
	 * @param target the real path of the other folder
	 * @return {@code true} if the path leads to {@code target}
	 * @throws IOException if the path cannot be resolved
	 */
	private static boolean leadsTo(Path folder, String path, Path target) throws IOException
	{
		try
		{
			return folder.resolve(path).toRealPath().equals(target);
		}
		catch (NoSuchFileException | InvalidPathException _)
		{
			return false;
		}
	}

	/**
	 * Prevents construction of utility class instances.
	 */
	private SearchableRepository()
	{
	}
}
