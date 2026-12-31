package com.holdmyspot.cat.common.runner;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;
import static java.nio.file.FileVisitResult.CONTINUE;
import static java.nio.file.FileVisitResult.SKIP_SUBTREE;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

import com.holdmyspot.cat.common.runner.policy.RealPaths;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Finds the Git data that the copies of a launch that denies paths inside their sources leave out, because it may hold
 * the content of a denied file. It reads files only: it runs no Git on a repository and changes nothing.
 * <p>
 * The {@code .git} folder of a repository is safe to copy only when the folder itself holds all of its data, no link is
 * inside it, its configuration moves or includes nothing, and its working folder neither holds nor lies below a
 * denied path. Every other {@code .git} entry is left out, with the Git folders that it names, and so is every bare
 * repository: a folder that holds {@code HEAD}, {@code objects} and {@code refs}.
 */
final class NestedGitData
{
	/**
	 * The most bytes of a repository's configuration file that is checked. A larger one is not safe to copy.
	 */
	static final int MAXIMUM_CONFIG_BYTES = 1_048_576;
	/**
	 * The most bytes of a file that names a Git folder. Git's own pointer files hold one path.
	 */
	private static final int MAXIMUM_POINTER_BYTES = 65_536;
	/**
	 * The entries that make a folder a bare repository.
	 */
	private static final List<String> REPOSITORY_ENTRIES = List.of("HEAD", "objects", "refs");
	/**
	 * The entries that are left out of a source folder that is itself a bare repository, whose other files are copied.
	 */
	private static final List<String> ROOT_REPOSITORY_ENTRIES = List.of("HEAD", "objects", "refs", "packed-refs");
	private final List<SourceFolder> folders;
	private final Set<Path> deniedRelative;
	private final Set<Path> neverCopied;
	private final ConfigCheck configCheck;
	private final Set<Path> leftOut = new HashSet<>();

	/**
	 * Decides whether the configuration of a repository lets its Git data be copied.
	 */
	@FunctionalInterface
	interface ConfigCheck
	{
		/**
		 * Indicates whether a configuration file neither moves the repository's working folder nor includes a file.
		 *
		 * @param config the configuration file
		 * @return {@code true} if it does neither
		 * @throws IOException if the file cannot be read
		 */
		boolean isSafe(Path config) throws IOException;
	}

	/**
	 * Creates a search.
	 *
	 * @param folders        as {@link #find} takes them
	 * @param deniedRelative as {@link #find} takes them
	 * @param neverCopied    as {@link #find} takes them
	 * @param configCheck    as {@link #find} takes it
	 */
	private NestedGitData(List<SourceFolder> folders, Set<Path> deniedRelative, Set<Path> neverCopied,
		ConfigCheck configCheck)
	{
		this.folders = folders;
		this.deniedRelative = deniedRelative;
		this.neverCopied = neverCopied;
		this.configCheck = configCheck;
	}

	/**
	 * Finds the files and folders of Git data that the copies of some folders leave out.
	 *
	 * @param folders        the folders that are copied
	 * @param deniedRelative the denied paths, each relative to the folder that holds it
	 * @param neverCopied    the folders below the real paths of {@code folders} that no copy holds
	 * @param configCheck    checks the configuration of a repository
	 * @return the paths to leave out, below the real paths of {@code folders}
	 * @throws NullPointerException if any argument is null
	 * @throws IOException          if a folder that may be copied cannot be read
	 */
	static Set<Path> find(List<SourceFolder> folders, Set<Path> deniedRelative, Set<Path> neverCopied,
		ConfigCheck configCheck) throws IOException
	{
		requireThat(folders, "folders").isNotNull();
		requireThat(deniedRelative, "deniedRelative").isNotNull();
		requireThat(neverCopied, "neverCopied").isNotNull();
		requireThat(configCheck, "configCheck").isNotNull();
		NestedGitData search = new NestedGitData(folders, deniedRelative, neverCopied, configCheck);
		for (SourceFolder folder : folders)
			search.search(folder.real());
		return search.leftOut;
	}

	/**
	 * Adds the Git data below a folder that its copy leaves out, without following links. Denied folders are searched
	 * too, because a {@code .git} file in one can name a Git folder that lies elsewhere.
	 *
	 * @param root the folder's real path
	 * @throws IOException if a folder that may be copied cannot be read
	 */
	private void search(Path root) throws IOException
	{
		Files.walkFileTree(root, new SimpleFileVisitor<>()
		{
			@Override
			public FileVisitResult preVisitDirectory(Path directory, BasicFileAttributes attributes)
				throws IOException
			{
				if (directory.equals(root))
				{
					if (isBareRepository(directory))
					{
						for (String name : ROOT_REPOSITORY_ENTRIES)
							leftOut.add(directory.resolve(name));
					}
					return CONTINUE;
				}
				if (neverCopied.contains(directory))
					return SKIP_SUBTREE;
				if (isGitEntry(directory))
				{
					// A safe repository is searched on: it can hold the Git folders of its submodules
					if (isSafeRepository(root, directory))
						return CONTINUE;
					leftOut.add(directory);
					leaveOutPointedFolders(directory);
					return SKIP_SUBTREE;
				}
				if (isBareRepository(directory))
				{
					leftOut.add(directory);
					return SKIP_SUBTREE;
				}
				return CONTINUE;
			}

			@Override
			public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) throws IOException
			{
				if (isGitEntry(file))
				{
					leftOut.add(file);
					leaveOutNamedFolder(file, attributes);
				}
				return CONTINUE;
			}

			@Override
			public FileVisitResult visitFileFailed(Path file, IOException failure) throws IOException
			{
				// Nothing below a denied path is copied
				if (deniedRelative.stream().anyMatch(root.relativize(file)::startsWith))
					return CONTINUE;
				throw failure;
			}
		});
	}

	/**
	 * Indicates whether an entry is named as a repository's Git data is, ignoring case, as a file system that ignores
	 * case reads it.
	 *
	 * @param entry the entry
	 * @return {@code true} if its name is {@code .git}
	 */
	private static boolean isGitEntry(Path entry)
	{
		return entry.getFileName().toString().equalsIgnoreCase(".git");
	}

	/**
	 * Indicates whether a folder is a bare repository.
	 *
	 * @param folder the folder
	 * @return {@code true} if it holds every entry of a repository
	 */
	private static boolean isBareRepository(Path folder)
	{
		return REPOSITORY_ENTRIES.stream().allMatch(name -> Files.exists(folder.resolve(name), NOFOLLOW_LINKS));
	}

	/**
	 * Indicates whether a {@code .git} folder is safe to copy.
	 *
	 * @param root      the real path of the folder that is copied
	 * @param gitFolder the {@code .git} folder
	 * @return {@code true} if it holds all of its data, moves and includes nothing, holds no link, and its working folder
	 *   neither holds nor lies below a denied path
	 * @throws IOException if its configuration cannot be read
	 */
	private boolean isSafeRepository(Path root, Path gitFolder) throws IOException
	{
		for (String elsewhere : List.of("objects/info/alternates", "commondir", "worktrees"))
		{
			if (Files.exists(gitFolder.resolve(elsewhere), NOFOLLOW_LINKS))
				return false;
		}
		// Git reads config.worktree only when config names it, so it is checked whether or not Git reads it
		for (String name : List.of("config", "config.worktree"))
		{
			Path config = gitFolder.resolve(name);
			if (!Files.exists(config, NOFOLLOW_LINKS))
				continue;
			boolean isChecked = Files.isRegularFile(config, NOFOLLOW_LINKS) && Files.size(config) <= MAXIMUM_CONFIG_BYTES;
			if (!isChecked || !configCheck.isSafe(config))
				return false;
		}
		if (holdsLink(gitFolder))
			return false;
		Path workingFolder = gitFolder.getParent();
		if (workingFolder.equals(root))
			return false;
		Path relative = root.relativize(workingFolder);
		return deniedRelative.stream().noneMatch(denied -> haveCommonStart(relative, denied));
	}

	/**
	 * Indicates whether one of two relative paths holds the other, comparing names ignoring case.
	 *
	 * @param first  a path
	 * @param second a path
	 * @return {@code true} if the names of the shorter path start the longer one
	 */
	private static boolean haveCommonStart(Path first, Path second)
	{
		int names = Math.min(first.getNameCount(), second.getNameCount());
		for (int i = 0; i < names; ++i)
		{
			if (!first.getName(i).toString().equalsIgnoreCase(second.getName(i).toString()))
				return false;
		}
		return true;
	}

	/**
	 * Indicates whether a folder holds a link at any depth.
	 *
	 * @param folder the folder
	 * @return {@code true} if it holds one, or cannot be read
	 */
	private static boolean holdsLink(Path folder)
	{
		boolean[] found = {false};
		try
		{
			Files.walkFileTree(folder, new SimpleFileVisitor<>()
			{
				@Override
				public FileVisitResult visitFile(Path file, BasicFileAttributes attributes)
				{
					if (!attributes.isSymbolicLink())
						return CONTINUE;
					found[0] = true;
					return FileVisitResult.TERMINATE;
				}
			});
		}
		catch (IOException _)
		{
			return true;
		}
		return found[0];
	}

	/**
	 * Leaves out the Git folders that a repository's own Git folder names as holding its data.
	 *
	 * @param gitFolder the Git folder
	 * @throws IOException if a pointer file cannot be read
	 */
	private void leaveOutPointedFolders(Path gitFolder) throws IOException
	{
		Optional<String> common = readPointer(gitFolder.resolve("commondir"));
		if (common.isPresent())
			leaveOutNamed(gitFolder, common.get().strip());
		Path objects = gitFolder.resolve("objects");
		Optional<String> alternates = readPointer(objects.resolve("info/alternates"));
		if (alternates.isEmpty())
			return;
		for (String line : alternates.get().lines().toList())
		{
			if (!line.isBlank() && !line.startsWith("#"))
				leaveOutNamed(objects, line);
		}
	}

	/**
	 * Leaves out the Git folder that a {@code .git} file or link names, with the folder that holds the data that that Git
	 * folder shares.
	 *
	 * @param entry      the {@code .git} file or link
	 * @param attributes its attributes
	 * @throws IOException if the entry or a pointer file cannot be read
	 */
	private void leaveOutNamedFolder(Path entry, BasicFileAttributes attributes) throws IOException
	{
		String named;
		if (attributes.isSymbolicLink())
			named = Files.readSymbolicLink(entry).toString();
		else
		{
			Optional<String> content = readPointer(entry);
			if (content.isEmpty() || !content.get().startsWith("gitdir:"))
				return;
			named = content.get().substring("gitdir:".length()).strip();
		}
		Optional<Path> gitFolder = leaveOutNamed(entry.getParent(), named);
		if (gitFolder.isEmpty())
			return;
		Optional<String> common = readPointer(gitFolder.get().resolve("commondir"));
		if (common.isPresent())
			leaveOutNamed(gitFolder.get(), common.get().strip());
	}

	/**
	 * Reads a file that names Git folders.
	 *
	 * @param file the file
	 * @return its content, or an empty {@code Optional} if it is no regular file or too large to name a folder
	 * @throws IOException if the file cannot be read
	 */
	private static Optional<String> readPointer(Path file) throws IOException
	{
		if (!Files.isRegularFile(file, NOFOLLOW_LINKS))
			return Optional.empty();
		try (InputStream in = Files.newInputStream(file, NOFOLLOW_LINKS))
		{
			byte[] content = in.readNBytes(MAXIMUM_POINTER_BYTES + 1);
			if (content.length > MAXIMUM_POINTER_BYTES)
				return Optional.empty();
			return Optional.of(new String(content, UTF_8));
		}
	}

	/**
	 * Leaves out a folder that Git data names, wherever it lies inside a folder that is copied.
	 *
	 * @param base    the folder that a relative name starts at
	 * @param pointer the name
	 * @return the real path of the named folder, or an empty {@code Optional} if the name is no path
	 * @throws IOException if a link in the path cannot be followed
	 */
	private Optional<Path> leaveOutNamed(Path base, String pointer) throws IOException
	{
		Path named;
		try
		{
			named = base.resolve(pointer);
		}
		catch (InvalidPathException _)
		{
			return Optional.empty();
		}
		Path real = RealPaths.resolve(named);
		for (Path form : List.of(named.normalize(), real))
		{
			for (SourceFolder folder : folders)
			{
				if (folder.aliases().contains(form))
				{
					// The Git folder is the copied folder itself, whose other files are copied
					for (String name : ROOT_REPOSITORY_ENTRIES)
						leftOut.add(folder.real().resolve(name));
				}
				else
					folder.findRelative(form).ifPresent(relative -> leftOut.add(folder.real().resolve(relative)));
			}
		}
		return Optional.of(real);
	}
}
