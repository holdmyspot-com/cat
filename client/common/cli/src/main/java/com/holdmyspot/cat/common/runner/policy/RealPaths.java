package com.holdmyspot.cat.common.runner.policy;

import java.io.IOException;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

/**
 * Resolves the paths of a sandbox policy to the files that the operating system would reach through them, so that two
 * paths that name the same file through a symbolic link or a {@code ..} name compare equal, finds the folders whose
 * writers can change where such a link leads, finds the link that a path passes, resolves a path only if it passes no
 * link, and tells whether an entry is a link.
 */
public final class RealPaths
{
	/**
	 * The most symbolic links that one resolution follows, the limit at which Linux reports a link loop.
	 */
	private static final int MAX_LINKS = 40;

	/**
	 * Resolves a path to the file that it reaches. The part of the path that exists resolves to its real path; the
	 * names below it that do not exist yet are appended to that. A symbolic link whose target does not exist resolves
	 * through its target, so that a file created later through the link counts as inside the target's folder.
	 *
	 * @param path an absolute path
	 * @return the resolved path, absolute and normalized
	 * @throws NullPointerException     if {@code path} is null
	 * @throws IllegalArgumentException if {@code path} is relative
	 * @throws IOException              if a symbolic link cannot be read, or more than 40 links are followed
	 */
	public static Path resolve(Path path) throws IOException
	{
		requireThat(path, "path").isNotNull();
		requireThat(path.isAbsolute(), "path.isAbsolute()").isTrue();
		return resolve(path, path, 0);
	}

	/**
	 * Resolves a path to the file that it reaches.
	 *
	 * @param original      the path that the caller asked to resolve, for error messages
	 * @param path          the absolute path to resolve
	 * @param linksFollowed the number of symbolic links followed so far
	 * @return the resolved path
	 * @throws IOException if a symbolic link cannot be read, or more than 40 links are followed
	 */
	private static Path resolve(Path original, Path path, int linksFollowed) throws IOException
	{
		Path existing;
		Path base;
		boolean retried = false;
		while (true)
		{
			existing = findExisting(path);
			boolean danglingLink = Files.isSymbolicLink(existing) && Files.notExists(existing);
			if (danglingLink)
			{
				if (linksFollowed >= MAX_LINKS)
					throw new FileSystemException(original.toString(), null, "Too many levels of symbolic links");
				Path target = existing.resolveSibling(Files.readSymbolicLink(existing));
				base = resolve(original, target, linksFollowed + 1);
				break;
			}
			try
			{
				base = existing.toRealPath();
				break;
			}
			catch (NoSuchFileException e)
			{
				if (retried || !Files.notExists(existing, LinkOption.NOFOLLOW_LINKS))
					throw e;
				retried = true;
			}
		}
		return appendNamesBelow(base, existing, path);
	}

	/**
	 * Resolves a path that passes no link. A path passes a link if {@link #findPassedLink(Path)} finds one, or if
	 * {@link #resolve(Path)} returns a path that differs from it in more than the spelling of its names. Names that the
	 * file system stores in another spelling, such as a Windows short name or other letter case on a case-insensitive
	 * file system, are no link.
	 *
	 * @param path an absolute path
	 * @return the path as {@link #resolve(Path)} returns it, or empty if {@code path} passes a link
	 * @throws NullPointerException     if {@code path} is null
	 * @throws IllegalArgumentException if {@code path} is relative
	 * @throws IOException              if an entry of the path cannot be read, or more than 40 links are followed
	 */
	public static Optional<Path> resolveUnlessLinked(Path path) throws IOException
	{
		Path resolved = resolve(path);

		// Each part is asked too, because comparing with the resolved path can miss a link: toRealPath() leaves a junction
		// unresolved on some Windows volumes, and Windows compares paths without regard to letter case, which a
		// case-sensitive folder distinguishes
		if (findPassedLink(path).isPresent())
			return Optional.empty();

		// A path that is equal as written must not be respelled: macOS lists each parent folder to respell a path, which
		// fails below a folder that may be entered but not listed
		if (resolved.equals(path) || spellAsStored(resolved).equals(spellAsStored(path)))
			return Optional.of(resolved);
		return Optional.empty();
	}

	/**
	 * Finds the outermost existing part of a path that is a link. A symbolic link is one. An entry that Java reports as
	 * "other" than a file, a directory or a symbolic link, such as a Windows junction or mounted volume, is one too,
	 * unless it is still reported as "other" when links are followed and has the same real path whether or not they are
	 * followed, as a folder of Windows ProjFS or of a cloud storage provider does. Such an entry whose target or real
	 * path cannot be read is a link.
	 *
	 * @param path an absolute path
	 * @return the link, or empty if no existing part of {@code path} is one
	 * @throws NullPointerException     if {@code path} is null
	 * @throws IllegalArgumentException if {@code path} is relative
	 * @throws IOException              if the attributes of a part itself cannot be read
	 */
	public static Optional<Path> findPassedLink(Path path) throws IOException
	{
		requireThat(path, "path").isNotNull();
		requireThat(path.isAbsolute(), "path.isAbsolute()").isTrue();
		// Outermost first, so that the parts above a tested part are no links: a link above a part also changes the part's
		// real path
		for (int count = 1; count <= path.getNameCount(); ++count)
		{
			Path part = path.getRoot().resolve(path.subpath(0, count));
			if (isPassedLink(part))
				return Optional.of(part);
		}
		return Optional.empty();
	}

	/**
	 * Returns the outermost link, as {@link #findPassedLink(Path)} defines it, among the parts of a path that are below a
	 * folder. The folder and the parts above it are not tested, because they may be links, such as those through which
	 * a user reaches a project.
	 *
	 * @param folder an absolute folder
	 * @param path   the folder or a path below it
	 * @return the link, which is {@code path} or a folder above it, or empty if no part below {@code folder} that exists
	 *         is a link
	 * @throws NullPointerException     if any argument is null
	 * @throws IllegalArgumentException if {@code folder} is relative, or {@code path} is neither {@code folder} nor below
	 *                                  it
	 * @throws IOException              if the attributes of a part itself cannot be read
	 */
	public static Optional<Path> findPassedLinkBelow(Path folder, Path path) throws IOException
	{
		requireThat(folder, "folder").isNotNull();
		requireThat(path, "path").isNotNull();
		requireThat(folder.isAbsolute(), "folder.isAbsolute()").isTrue();
		requireThat(path.startsWith(folder), "path.startsWith(folder)").isTrue();
		// A path relative to itself has one empty part, which stands for the folder
		if (path.equals(folder))
			return Optional.empty();
		Path part = folder;
		for (Path step : folder.relativize(path))
		{
			part = part.resolve(step);
			if (isPassedLink(part))
				return Optional.of(part);
		}
		return Optional.empty();
	}

	/**
	 * Indicates whether an entry is a link itself, as {@link #findPassedLink(Path)} defines. The parts above the entry
	 * are not tested, so the result is meaningful only when none of the parts that the caller cares about is a link.
	 *
	 * @param part an absolute path
	 * @return {@code true} if the entry is a link; {@code false} if it is no link or does not exist
	 * @throws NullPointerException     if {@code part} is null
	 * @throws IllegalArgumentException if {@code part} is relative
	 * @throws IOException              if the attributes of the entry itself cannot be read
	 */
	public static boolean isPassedLink(Path part) throws IOException
	{
		requireThat(part, "part").isNotNull();
		requireThat(part.isAbsolute(), "part.isAbsolute()").isTrue();
		BasicFileAttributes attributes;
		try
		{
			attributes = Files.readAttributes(part, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
		}
		catch (NoSuchFileException _)
		{
			return false;
		}
		if (attributes.isSymbolicLink())
			return true;
		if (!attributes.isOther())
			return false;
		// Windows reports as "other" each reparse point that is no symbolic link: a junction and a mounted volume, which
		// lead to a folder elsewhere, and also a folder of ProjFS or of a storage provider, which holds its own content
		try
		{
			// The paths are compared as text, because Windows compares paths without regard to letter case
			boolean leadsNowhereElse = Files.readAttributes(part, BasicFileAttributes.class).isOther() &&
				part.toRealPath().toString().equals(part.toRealPath(LinkOption.NOFOLLOW_LINKS).toString());
			return !leadsNowhereElse;
		}
		catch (IOException _)
		{
			return true;
		}
	}

	/**
	 * Returns a path with the names of its existing part spelled as the file system stores them. Follows no link; the
	 * names below the existing part stay as written.
	 *
	 * @param path an absolute path
	 * @return the path so spelled
	 * @throws IOException if the existing part cannot be read
	 */
	private static Path spellAsStored(Path path) throws IOException
	{
		Path existing = findExisting(path);
		return appendNamesBelow(existing.toRealPath(LinkOption.NOFOLLOW_LINKS), existing, path);
	}

	/**
	 * Returns the longest leading part of a path that names an entry, which may be a link whose target does not exist.
	 *
	 * @param path an absolute path
	 * @return that part, or the root of {@code path} if no longer part names an entry
	 */
	private static Path findExisting(Path path)
	{
		Path existing = path;
		while (existing.getParent() != null && Files.notExists(existing, LinkOption.NOFOLLOW_LINKS))
			existing = existing.getParent();
		return existing;
	}

	/**
	 * Appends to a folder the names that a path has below one of its leading parts.
	 *
	 * @param folder the folder that stands for {@code part}
	 * @param part   a leading part of {@code path}
	 * @param path   an absolute path
	 * @return {@code folder} if {@code part} is the whole of {@code path}, or else the names below {@code part} in
	 *   {@code folder}, normalized
	 */
	private static Path appendNamesBelow(Path folder, Path part, Path path)
	{
		if (part.getNameCount() == path.getNameCount())
			return folder;
		return folder.resolve(path.subpath(part.getNameCount(), path.getNameCount())).normalize();
	}

	/**
	 * Resolves paths to the files that they reach.
	 *
	 * @param paths absolute paths
	 * @return the resolved paths, each once, in their order
	 * @throws NullPointerException     if {@code paths} or any of its elements are null
	 * @throws IllegalArgumentException if any of {@code paths} is relative
	 * @throws IOException              if a symbolic link cannot be read, or more than 40 links are followed
	 */
	public static List<Path> resolveAll(Collection<Path> paths) throws IOException
	{
		requireThat(paths, "paths").isNotNull();
		Set<Path> resolved = new LinkedHashSet<>();
		for (Path path : paths)
			resolved.add(resolve(path));
		return List.copyOf(resolved);
	}

	/**
	 * Returns the folders that hold the symbolic links that reaching a path passes, those that a link's target names
	 * included. Whoever writes one of these folders can point its link elsewhere, and so change which file the path
	 * reaches.
	 *
	 * @param path an absolute path
	 * @return the folders, each once, in the order in which reaching the path passes their links, or none if it passes
	 *   no link
	 * @throws NullPointerException     if {@code path} is null
	 * @throws IllegalArgumentException if {@code path} is relative
	 * @throws IOException              if a symbolic link cannot be read, or more than 40 links are passed
	 */
	public static List<Path> findLinkFolders(Path path) throws IOException
	{
		Set<Path> folders = new LinkedHashSet<>();
		resolveChecked(path, (holder, entry) ->
		{
			if (Files.isSymbolicLink(entry))
				folders.add(holder);
		});
		return List.copyOf(folders);
	}

	/**
	 * Follows the symbolic links that reaching a path passes, showing each entry on the way to a check before it is
	 * passed, those that a link's target names included. Another kind of link, such as a Windows junction, is not
	 * followed: its name stays in the returned path.
	 *
	 * @param path  an absolute path, whose parts need not exist
	 * @param check receives each entry and the folder that holds it; it stops the walk by throwing
	 * @return the path that reaching {@code path} leads to, which names no symbolic link
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code path} is relative
	 * @throws IOException              if {@code check} throws it, if a symbolic link cannot be read, or more than 40
	 *                                  links are passed
	 */
	public static Path resolveChecked(Path path, EntryCheck check) throws IOException
	{
		requireThat(path, "path").isNotNull();
		requireThat(path.isAbsolute(), "path.isAbsolute()").isTrue();
		requireThat(check, "check").isNotNull();
		Deque<Path> names = new ArrayDeque<>();
		path.forEach(names::add);
		// Never names a link, so removing its last name, which ".." does, reaches the folder that holds it
		Path reached = path.getRoot();
		int linksPassed = 0;
		while (!names.isEmpty())
		{
			Path next = reached.resolve(names.removeFirst()).normalize();
			check.check(reached, next);
			if (!Files.isSymbolicLink(next))
			{
				reached = next;
				continue;
			}
			if (linksPassed >= MAX_LINKS)
				throw new FileSystemException(path.toString(), null, "Too many levels of symbolic links");
			++linksPassed;
			Path target = reached.resolve(Files.readSymbolicLink(next));
			for (int i = target.getNameCount() - 1; i >= 0; --i)
				names.addFirst(target.getName(i));
			reached = target.getRoot();
		}
		return reached;
	}

	/**
	 * Indicates whether an entry is a symbolic link or another kind of link, such as a Windows junction. Every entry that
	 * Java reports as "other" than a file, a directory or a symbolic link counts, so unlike
	 * {@link #findPassedLink(Path)} this also counts a folder of Windows ProjFS or of a cloud storage provider.
	 *
	 * @param entry the entry
	 * @return {@code true} if the entry is a link; {@code false} if it is a file or a directory or does not exist
	 * @throws NullPointerException if {@code entry} is null
	 * @throws IOException          if the entry's attributes cannot be read
	 */
	public static boolean isLink(Path entry) throws IOException
	{
		requireThat(entry, "entry").isNotNull();
		BasicFileAttributes attributes;
		try
		{
			attributes = Files.readAttributes(entry, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
		}
		catch (NoSuchFileException _)
		{
			return false;
		}
		return attributes.isSymbolicLink() || attributes.isOther();
	}

	/**
	 * Indicates whether a resolved path lies inside, or is, one of some resolved folders.
	 *
	 * @param path    a resolved path
	 * @param folders resolved folders
	 * @return {@code true} if {@code path} is one of {@code folders} or lies below one of them
	 * @throws NullPointerException if any of the arguments are null
	 */
	public static boolean isInsideAny(Path path, Collection<Path> folders)
	{
		requireThat(path, "path").isNotNull();
		requireThat(folders, "folders").isNotNull();
		for (Path folder : folders)
		{
			if (path.startsWith(folder))
				return true;
		}
		return false;
	}

	/**
	 * Returns the paths that reach neither one of some files and folders nor anything below one of those folders. A path
	 * of either argument counts as the file that it reaches through symbolic links, so that no link leads a returned path
	 * into {@code folders}.
	 *
	 * @param paths   the files and directories, which need not exist
	 * @param folders the files and folders that the returned paths lie outside, which need not exist
	 * @return the paths of {@code paths} that lie outside {@code folders}, as given, in their order
	 * @throws NullPointerException if any of the arguments or their elements are null
	 * @throws IOException          if a symbolic link cannot be read, or more than 40 links are followed
	 */
	public static List<Path> findOutside(List<Path> paths, Collection<Path> folders) throws IOException
	{
		requireThat(paths, "paths").isNotNull();
		requireThat(folders, "folders").isNotNull();
		List<Path> resolvedFolders = new ArrayList<>();
		for (Path folder : folders)
			resolvedFolders.add(resolve(folder.toAbsolutePath()));
		List<Path> result = new ArrayList<>();
		for (Path path : paths)
		{
			if (!isInsideAny(resolve(path.toAbsolutePath()), resolvedFolders))
				result.add(path);
		}
		return List.copyOf(result);
	}

	/**
	 * Prevents construction.
	 */
	private RealPaths()
	{
	}

	/**
	 * Checks an entry on the way to a path.
	 */
	@FunctionalInterface
	public interface EntryCheck
	{
		/**
		 * Checks an entry before it is passed.
		 *
		 * @param holder the folder that holds the entry, whose path names no symbolic link
		 * @param entry  the entry's path, which need not exist
		 * @throws IOException if the entry must not be passed, or cannot be read
		 */
		void check(Path holder, Path entry) throws IOException;
	}
}
