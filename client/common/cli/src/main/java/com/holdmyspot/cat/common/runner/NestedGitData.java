package com.holdmyspot.cat.common.runner;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.ISO_8859_1;
import static java.nio.charset.StandardCharsets.UTF_8;
import static java.nio.file.FileVisitResult.CONTINUE;
import static java.nio.file.FileVisitResult.SKIP_SUBTREE;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

import com.holdmyspot.cat.common.runner.policy.RealPaths;
import com.holdmyspot.cat.common.runner.policy.SessionRefusedException;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Finds the Git data that the copies of a launch that denies paths inside their sources leave out, because it may hold
 * the content of a denied file. It reads files only: it runs no Git on a repository and changes nothing.
 * <p>
 * The {@code .git} folder of a repository is safe to copy only when the folder itself holds all of its data, no link is
 * inside it, its configuration moves or includes nothing, and its working folder neither holds nor lies below a
 * denied path. Every other {@code .git} entry is left out, and so is every bare repository: a folder that holds
 * {@code HEAD}, {@code objects} and {@code refs}.
 * <p>
 * Also left out are the folders that hold the data of those repositories, and of the source folders' own
 * repositories: each Git folder that a {@code .git} file or link or a {@code commondir} file names, and each folder of
 * Git objects that an {@code objects/info/alternates} file or a link names, however many of those files lead to it.
 */
final class NestedGitData
{
	/**
	 * The most bytes of a repository's configuration file that is checked. A larger one is not safe to copy.
	 */
	static final int MAXIMUM_CONFIG_BYTES = 1_048_576;
	/**
	 * The most bytes of a file that names Git folders or folders of Git objects. A larger one is refused, because it
	 * might hold a name that was not read.
	 */
	private static final int MAXIMUM_POINTER_BYTES = 1_048_576;
	/**
	 * The entries that make a folder a bare repository.
	 */
	private static final List<String> REPOSITORY_ENTRIES = List.of("HEAD", "objects", "refs");
	/**
	 * The entries that are left out of a source folder that is itself a Git folder, whose other files are copied.
	 */
	private static final List<String> ROOT_REPOSITORY_ENTRIES = List.of("HEAD", "objects", "refs", "packed-refs");
	/**
	 * The names of the folders in a folder of Git objects from which Git reads objects: the packs, and the loose objects,
	 * whose folders are named after the first two hexadecimal digits of their IDs.
	 */
	private static final Pattern OBJECT_FOLDER_NAME = Pattern.compile("pack|[0-9a-fA-F]{2}");
	private final List<SourceFolder> folders;
	private final Set<Path> deniedRelative;
	private final ConfigCheck configCheck;
	/**
	 * The repositories that were met in the source folders and are left out.
	 */
	private final Set<Path> repositories = new HashSet<>();
	/**
	 * The paths inside the source folders that Git data names as holding repository data.
	 */
	private final Set<Path> named = new HashSet<>();
	/**
	 * The real paths of the Git folders whose names of other folders have been read.
	 */
	private final Set<Path> followedGitFolders = new HashSet<>();
	/**
	 * The real paths of the folders of Git objects whose names of other folders have been read.
	 */
	private final Set<Path> followedStores = new HashSet<>();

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
	 * @param configCheck    as {@link #find} takes it
	 */
	private NestedGitData(List<SourceFolder> folders, Set<Path> deniedRelative, ConfigCheck configCheck)
	{
		this.folders = folders;
		this.deniedRelative = deniedRelative;
		this.configCheck = configCheck;
	}

	/**
	 * Finds the files and folders of Git data that the copies of some folders leave out.
	 *
	 * @param folders        the folders that are copied
	 * @param deniedRelative the denied paths, each relative to the folder that holds it
	 * @param configCheck    checks the configuration of a repository
	 * @return the paths to leave out, below the real paths of {@code folders}
	 * @throws NullPointerException    if any argument is null
	 * @throws SessionRefusedException if a file that names Git folders or folders of Git objects is larger than
	 *                                 1,048,576 bytes
	 * @throws IOException             if a folder or a file that must be searched cannot be read
	 */
	static Set<Path> find(List<SourceFolder> folders, Set<Path> deniedRelative, ConfigCheck configCheck)
		throws IOException
	{
		requireThat(folders, "folders").isNotNull();
		requireThat(deniedRelative, "deniedRelative").isNotNull();
		requireThat(configCheck, "configCheck").isNotNull();
		NestedGitData search = new NestedGitData(folders, deniedRelative, configCheck);
		for (SourceFolder folder : folders)
			search.search(folder);
		Set<Path> leftOut = new HashSet<>(search.repositories);
		leftOut.addAll(search.named);
		return leftOut;
	}

	/**
	 * Finds the paths inside some folders that Git data names as holding repository data: the Git folders that
	 * {@code .git} files and links and {@code commondir} files name, and the folders of Git objects that
	 * {@code objects/info/alternates} files and links name.
	 *
	 * @param folders        the folders that are copied
	 * @param deniedRelative the denied paths, each relative to the folder that holds it
	 * @return the named paths, below the real paths of {@code folders}
	 * @throws NullPointerException    if any argument is null
	 * @throws SessionRefusedException as {@link #find} does
	 * @throws IOException             as {@link #find} does
	 */
	static Set<Path> findNamed(List<SourceFolder> folders, Set<Path> deniedRelative) throws IOException
	{
		requireThat(folders, "folders").isNotNull();
		requireThat(deniedRelative, "deniedRelative").isNotNull();
		// Which repositories are safe to copy does not change what Git data names, as a safe one names nothing
		NestedGitData search = new NestedGitData(folders, deniedRelative, _ -> false);
		for (SourceFolder folder : folders)
			search.search(folder);
		return search.named;
	}

	/**
	 * Searches a folder that is copied for Git data, without following the links in it. Denied and left-out folders are
	 * searched too, because a repository in one can name a folder that lies elsewhere.
	 *
	 * @param folder the folder
	 * @throws IOException if a folder or a file that must be searched cannot be read
	 */
	private void search(SourceFolder folder) throws IOException
	{
		// The folder's own repository is not copied, but the folders that it names may be
		for (Path alias : folder.aliases())
		{
			Path entry = alias.resolve(".git");
			if (Files.isDirectory(entry, NOFOLLOW_LINKS))
				followGitFolder(entry);
			else if (Files.exists(entry, NOFOLLOW_LINKS))
				followNamedFolder(entry);
		}
		Path root = folder.real();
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
							repositories.add(directory.resolve(name));
						followGitFolder(directory);
					}
					return CONTINUE;
				}
				if (folder.isNeverCopied(directory))
					return SKIP_SUBTREE;
				boolean isLeftOut;
				if (isGitEntry(directory))
					isLeftOut = !isSafeRepository(root, directory);
				else
					isLeftOut = isBareRepository(directory);
				if (isLeftOut)
				{
					repositories.add(directory);
					followGitFolder(directory);
				}
				// A repository can hold the Git folders of its submodules
				return CONTINUE;
			}

			@Override
			public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) throws IOException
			{
				if (isGitEntry(file))
				{
					repositories.add(file);
					followNamedFolder(file);
				}
				return CONTINUE;
			}

			@Override
			public FileVisitResult visitFileFailed(Path file, IOException failure) throws IOException
			{
				// Nothing below a denied or left-out path is copied
				if (deniedRelative.stream().anyMatch(root.relativize(file)::startsWith) ||
					repositories.stream().anyMatch(file::startsWith))
				{
					return CONTINUE;
				}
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
	 * Leaves out the Git folder that a {@code .git} file or link names, with the data that that Git folder names.
	 *
	 * @param entry the {@code .git} file or link
	 * @throws IOException if the entry or a file that it leads to cannot be read
	 */
	private void followNamedFolder(Path entry) throws IOException
	{
		if (Files.isSymbolicLink(entry))
		{
			for (Path target : leaveOutNamed(entry.getParent(), Files.readSymbolicLink(entry).toString()))
				followGitFolder(target);
		}
		// Git reads a link to a file as the file that it leads to
		Optional<byte[]> content = readPointer(entry);
		if (content.isEmpty())
			return;
		String line = decodePointerLine(content.get());
		if (!line.startsWith("gitdir:"))
			return;
		String name = line.substring("gitdir:".length());
		if (name.startsWith(" "))
			name = name.substring(1);
		for (Path gitFolder : leaveOutNamed(entry.getParent(), name))
			followGitFolder(gitFolder);
	}

	/**
	 * Leaves out the folders that a Git folder names as holding its data, and the folders that those name in turn.
	 *
	 * @param first the Git folder
	 * @throws IOException if a folder or a file that names folders cannot be read
	 */
	private void followGitFolder(Path first) throws IOException
	{
		Deque<Path> pending = new ArrayDeque<>(List.of(first));
		while (!pending.isEmpty())
		{
			Path gitFolder = pending.remove();
			if (!Files.isDirectory(gitFolder) || !followedGitFolders.add(RealPaths.resolve(gitFolder)))
				continue;
			Optional<byte[]> common = readPointer(gitFolder.resolve("commondir"));
			if (common.isPresent())
				pending.addAll(leaveOutNamed(gitFolder, decodePointerLine(common.get())));
			Path objects = gitFolder.resolve("objects");
			// A link to a folder of objects names one elsewhere. A folder that is no link lies in the Git folder, so it is
			// left out or copied with that folder
			if (Files.isSymbolicLink(objects))
			{
				for (Path store : leaveOutNamed(gitFolder, "objects"))
					followStore(store);
			}
			else
				followStore(RealPaths.resolve(objects));
		}
	}

	/**
	 * Leaves out what a folder of Git objects names as holding more objects: the folders in its
	 * {@code info/alternates} file, followed in turn, and the targets of the links that Git would read objects through.
	 *
	 * @param first the real path of the folder of objects
	 * @throws IOException if a folder or a file that names folders cannot be read
	 */
	private void followStore(Path first) throws IOException
	{
		Deque<Path> pending = new ArrayDeque<>(List.of(first));
		while (!pending.isEmpty())
		{
			Path store = pending.remove();
			if (!Files.isDirectory(store) || !followedStores.add(store))
				continue;
			// A folder of objects that is a source folder is copied, so its folders of objects are left out one by one
			boolean isSourceFolder = folders.stream().anyMatch(folder -> folder.aliases().contains(store));
			for (Path objects : listObjectFolders(store))
			{
				if (isSourceFolder || Files.isSymbolicLink(objects))
					leaveOutNamed(store, objects.getFileName().toString());
				leaveOutLinkedFiles(objects);
			}
			Optional<byte[]> alternates = readPointer(store.resolve("info/alternates"));
			if (alternates.isEmpty())
				continue;
			for (String name : parseAlternates(alternates.get()))
				pending.addAll(leaveOutNamed(store, name));
		}
	}

	/**
	 * Returns the folders in a folder of Git objects from which Git reads objects.
	 *
	 * @param store the folder of objects
	 * @return the folders, including links to folders
	 * @throws IOException if the folder cannot be listed
	 */
	private static List<Path> listObjectFolders(Path store) throws IOException
	{
		try (Stream<Path> entries = Files.list(store))
		{
			return entries.filter(entry -> OBJECT_FOLDER_NAME.matcher(entry.getFileName().toString()).matches() &&
				Files.isDirectory(entry)).toList();
		}
	}

	/**
	 * Leaves out the targets of the links directly in a folder from which Git reads objects.
	 *
	 * @param objects the folder
	 * @throws IOException if the folder cannot be listed, or a link cannot be followed
	 */
	private void leaveOutLinkedFiles(Path objects) throws IOException
	{
		List<Path> links;
		try (Stream<Path> files = Files.list(objects))
		{
			links = files.filter(Files::isSymbolicLink).toList();
		}
		for (Path link : links)
			leaveOutNamed(objects, link.getFileName().toString());
	}

	/**
	 * Returns the names that an {@code objects/info/alternates} file holds, as Git reads them. A line that starts with
	 * {@code #} is a comment. A name that starts with a double quote is quoted as a C string is, and the character after
	 * its closing quote is skipped. Any other name ends at the next line feed. A name that ends in a carriage return,
	 * as in a file that was edited on Windows, is returned both with and without it.
	 *
	 * @param file the file's content
	 * @return the names
	 */
	private static List<String> parseAlternates(byte[] file)
	{
		// ISO-8859-1 keeps each byte, so that the bytes that a quoted name spells in octal can be decoded with the rest
		String content = new String(file, ISO_8859_1);
		int end = content.indexOf('\0');
		if (end >= 0)
			content = content.substring(0, end);
		List<String> names = new ArrayList<>();
		int start = 0;
		while (start < content.length())
		{
			boolean isComment = content.charAt(start) == '#';
			StringBuilder quoted = new StringBuilder();
			int next = -1;
			if (content.charAt(start) == '"')
				next = unquote(content, start, quoted);
			String name = quoted.toString();
			if (next < 0)
			{
				next = content.indexOf('\n', start);
				if (next < 0)
					next = content.length();
				name = content.substring(start, next);
			}
			start = next + 1;
			if (isComment || name.isEmpty())
				continue;
			String decoded = new String(name.getBytes(ISO_8859_1), UTF_8);
			names.add(decoded);
			if (decoded.length() > 1 && decoded.endsWith("\r"))
				names.add(decoded.substring(0, decoded.length() - 1));
		}
		return names;
	}

	/**
	 * Reads a name that is quoted as a C string is.
	 *
	 * @param content the text that holds the name
	 * @param start   the position of the opening quote
	 * @param name    receives the name
	 * @return the position after the closing quote, or -1 if the text is not a quoted name
	 */
	private static int unquote(String content, int start, StringBuilder name)
	{
		int position = start + 1;
		while (position < content.length())
		{
			char next = content.charAt(position);
			++position;
			if (next == '"')
				return position;
			if (next != '\\')
			{
				name.append(next);
				continue;
			}
			if (position == content.length())
				break;
			char escape = content.charAt(position);
			++position;
			int simple = "abfnrtv\\\"".indexOf(escape);
			if (simple >= 0)
			{
				name.append("\u0007\b\f\n\r\t\u000B\\\"".charAt(simple));
				continue;
			}
			int octalEnd = position + 2;
			if (octalEnd > content.length())
				break;
			String octal = escape + content.substring(position, octalEnd);
			if (!octal.matches("[0-3][0-7][0-7]"))
				break;
			name.append((char) Integer.parseInt(octal, 8));
			position = octalEnd;
		}
		name.setLength(0);
		return -1;
	}

	/**
	 * Reads a file that names Git folders or folders of Git objects.
	 *
	 * @param file the file, or a link to it
	 * @return its content, or an empty {@code Optional} if it is no regular file
	 * @throws SessionRefusedException if the file is larger than 1,048,576 bytes
	 * @throws IOException             if the file cannot be read
	 */
	private static Optional<byte[]> readPointer(Path file) throws IOException
	{
		if (!Files.isRegularFile(file))
			return Optional.empty();
		try (InputStream in = Files.newInputStream(file))
		{
			byte[] content = in.readNBytes(MAXIMUM_POINTER_BYTES + 1);
			if (content.length > MAXIMUM_POINTER_BYTES)
			{
				throw new SessionRefusedException("CAT cannot tell which folders " + file + " names as holding Git data, " +
					"because it is larger than " + MAXIMUM_POINTER_BYTES + " bytes. Shorten or remove the file, or launch " +
					"without --deny-read.");
			}
			return Optional.of(content);
		}
	}

	/**
	 * Returns the name that a {@code .git} file or a {@code commondir} file holds, as Git reads it: the text without the
	 * line endings at its end.
	 *
	 * @param file the file's content
	 * @return the text
	 */
	private static String decodePointerLine(byte[] file)
	{
		String line = new String(file, UTF_8);
		int end = line.indexOf('\0');
		if (end < 0)
			end = line.length();
		while (end > 0 && (line.charAt(end - 1) == '\n' || line.charAt(end - 1) == '\r'))
			--end;
		return line.substring(0, end);
	}

	/**
	 * Leaves out a path that Git data names, wherever it lies inside a folder that is copied.
	 *
	 * @param base    the folder that a relative name starts at
	 * @param pointer the name
	 * @return the real paths that the name can reach: by following its links first, and by removing each {@code ..}
	 *   with the name before it first, as Git does for some names; empty if the name is no path
	 * @throws IOException if a link in the path cannot be followed
	 */
	private Set<Path> leaveOutNamed(Path base, String pointer) throws IOException
	{
		Path path;
		try
		{
			path = base.resolve(pointer);
		}
		catch (InvalidPathException _)
		{
			return Set.of();
		}
		Path normalized = path.normalize();
		Set<Path> reached = new LinkedHashSet<>(List.of(RealPaths.resolve(path), RealPaths.resolve(normalized)));
		Set<Path> forms = new LinkedHashSet<>(reached);
		forms.add(normalized);
		for (Path form : forms)
		{
			for (SourceFolder folder : folders)
			{
				List<Path> inside = new ArrayList<>();
				if (folder.aliases().contains(form))
				{
					// The Git folder is the copied folder itself, whose other files are copied
					for (String name : ROOT_REPOSITORY_ENTRIES)
						inside.add(folder.real().resolve(name));
				}
				else
					folder.findRelative(form).ifPresent(relative -> inside.add(folder.real().resolve(relative)));
				for (Path found : inside)
				{
					if (!folder.isNeverCopied(found))
						named.add(found);
				}
			}
		}
		return reached;
	}
}
