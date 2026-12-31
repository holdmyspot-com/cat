package com.holdmyspot.cat.common.optimizer.workspace;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.PortablePaths;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.PortableFiles;
import com.holdmyspot.cat.common.optimizer.inventory.FileEntry;
import com.holdmyspot.cat.common.optimizer.inventory.FileEntry.RegularFile;
import com.holdmyspot.cat.common.optimizer.inventory.FileEntry.SymbolicLink;
import com.holdmyspot.cat.common.optimizer.inventory.FileInventory;
import com.holdmyspot.cat.common.optimizer.inventory.InventoryScanner;
import com.holdmyspot.cat.common.optimizer.inventory.Overlay;

import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;

/**
 * The files of one inventory as a session's project holds them, with every symbolic link kept as a link.
 * <p>
 * A link stays a link. Its target is relative: the target of a link that leads outside the project, which the fork
 * records under its absolute path, lies in a <b>copies directory</b> beside the project. A project file that is not
 * editable and that the caller names, such as a file that a contract declares its target refers to, is a link to its
 * copy in the copies directory too. The session's runner keeps each such link a link to the real copy, which the
 * session's sandbox lets it read and not write, and the copies are read-only files besides. Nothing in the project or
 * the copies directory leads to a path outside them.
 * <p>
 * The copies directory holds {@code external/}, where each external file lies under its absolute path minus the
 * file-system root, and {@code project/}, where each copied project file lies at its path.
 * <p>
 * A link leads to everything that its target holds, apart from the excluded files. A file below the target that the
 * tree does not otherwise hold is a read-only copy. When the tree holds no file below the target, the link leads to a
 * copy of the target, in which each nested link is replaced by copies of what it leads to. When the tree holds some
 * file below the target, the link leads to the target's own path in the project, where each other file is a link to its
 * copy. The tree leaves out a link that leads to an excluded path.
 * <p>
 * The tree is computed over the inventory, without touching the file system, and then written to the project and the
 * copies directory. Git metadata never appears, and neither do CAT's session directories, because a trial agent must
 * not read other trials or formal assignments.
 * <p>
 * <b>Thread Safety:</b> This class is immutable and thread-safe.
 */
final class LinkedTree
{
	private static final String EXTERNAL = "external";
	private static final String PROJECT = "project";
	/**
	 * The length of the longest target path that a relative link is written with on Windows. Windows resolves a
	 * relative link whose target path is much longer, from about 320 characters, to nothing.
	 */
	private static final int MAXIMUM_RELATIVE_TARGET_LENGTH = 259;
	private final FileInventory inventory;
	private final Path project;
	private final Path copies;
	/**
	 * Accepts each project path that the tree may hold. It rejects the excluded paths, which the session must not read at
	 * their own paths or through a link.
	 */
	private final Predicate<Path> allowed;
	/**
	 * Accepts each project file that the tree holds whether or not a link leads to it.
	 */
	private final Predicate<Path> kept;
	private final Set<Path> readOnly;
	private final Map<Path, Placed> projectFiles = new LinkedHashMap<>();
	private final Map<Path, Placed> copyFiles = new LinkedHashMap<>();
	private final Map<Path, Path> links = new LinkedHashMap<>();
	/**
	 * The key of each recorded file whose content the tree copies for a recorded symbolic link, mapped to the key of the
	 * first such link that the computation reaches.
	 */
	private final Map<Path, Path> linkedCopies = new LinkedHashMap<>();
	private final Set<Path> directories = new HashSet<>();
	private final Set<Path> visited = new HashSet<>();

	/**
	 * A regular file to write.
	 *
	 * @param source the key of the recorded file whose content and mode the file holds
	 * @param file   the recorded file
	 */
	private record Placed(Path source, RegularFile file)
	{
	}

	/**
	 * Computes the tree.
	 *
	 * @param inventory the candidate's inventory
	 * @param project   where the project directory will be, which link targets are relative to
	 * @param copies    where the copies directory will be
	 * @param allowed   accepts each path, relative to the project, that the tree may hold; the tree leaves out a file at
	 *                  a rejected path, and a link that leads to one
	 * @param kept      accepts the path, relative to the project, of each file that the tree holds whether or not a link
	 *                  leads to it; it accepts only paths that {@code allowed} accepts
	 * @param readOnly  the project files that the session receives as read-only copies
	 * @throws IOException if a project file that {@code readOnly} names cannot be resolved
	 */
	private LinkedTree(FileInventory inventory, Path project, Path copies, Predicate<Path> allowed,
		Predicate<Path> kept, Set<Path> readOnly) throws IOException
	{
		this.inventory = inventory;
		this.project = project;
		this.copies = copies;
		this.allowed = allowed;
		this.kept = kept;
		this.readOnly = readOnly;
		for (Path key : inventory.entries().keySet())
		{
			if (!PortablePaths.isRooted(key) && !InventoryScanner.isOmitted(key) && kept.test(key))
				stageKey(key);
		}
	}

	/**
	 * Computes the tree of an inventory.
	 *
	 * @param inventory the candidate's inventory, whose links can all be dereferenced
	 * @param project   where the project directory will be
	 * @param copies    where the copies directory will be, beside the project
	 * @param allowed   accepts each path, relative to the project, that the tree may hold; the tree leaves out a file at
	 *                  a rejected path, and a link that leads to one
	 * @param kept      accepts the path, relative to the project, of each file that the tree holds whether or not a link
	 *                  leads to it; it accepts only paths that {@code allowed} accepts
	 * @param readOnly  the project files that the session receives as read-only copies
	 * @return the tree
	 * @throws NullPointerException if any of the arguments are null
	 * @throws IOException          if a link cannot be resolved
	 */
	static LinkedTree of(FileInventory inventory, Path project, Path copies, Predicate<Path> allowed,
		Predicate<Path> kept, Set<Path> readOnly) throws IOException
	{
		requireThat(inventory, "inventory").isNotNull();
		requireThat(project, "project").isNotNull();
		requireThat(copies, "copies").isNotNull();
		requireThat(allowed, "allowed").isNotNull();
		requireThat(kept, "kept").isNotNull();
		requireThat(readOnly, "readOnly").isNotNull();
		return new LinkedTree(inventory, project, copies, allowed, kept, readOnly);
	}

	/**
	 * Finds the recorded files whose content the tree of an inventory copies for a recorded symbolic link, such as the
	 * files of a directory that a link leads to and that {@code kept} rejects.
	 *
	 * @param inventory the candidate's inventory, whose links can all be dereferenced
	 * @param kept      accepts the path, relative to the project, of each file that the tree holds whether or not a link
	 *                  leads to it
	 * @param readOnly  the project files that the session receives as read-only copies
	 * @return the key of each such file, mapped to the key of a link for which the tree copies it
	 * @throws NullPointerException if any of the arguments are null
	 * @throws IOException          if a link cannot be resolved
	 */
	static Map<Path, Path> findLinkedCopies(FileInventory inventory, Predicate<Path> kept, Set<Path> readOnly)
		throws IOException
	{
		// The tree is computed without touching the file system, so these paths only say where each file would go
		return Map.copyOf(of(inventory, Path.of(PROJECT), Path.of("copies"), _ -> true, kept, readOnly).linkedCopies);
	}

	/**
	 * Finds the paths of the project at which the tree of an inventory holds a file or a symbolic link.
	 *
	 * @param inventory the candidate's inventory, whose links can all be dereferenced
	 * @param allowed   accepts each path, relative to the project, that the tree may hold
	 * @param kept      accepts the path, relative to the project, of each file that the tree holds whether or not a link
	 *                  leads to it; it accepts only paths that {@code allowed} accepts
	 * @param readOnly  the project files that the session receives as read-only copies
	 * @return immutable set of the paths, relative to the project
	 * @throws NullPointerException if any of the arguments are null
	 * @throws IOException          if a link cannot be resolved
	 */
	static Set<Path> findHeldPaths(FileInventory inventory, Predicate<Path> allowed, Predicate<Path> kept,
		Set<Path> readOnly) throws IOException
	{
		// The tree is computed without touching the file system, so these paths only say where each file would go
		Path project = Path.of(PROJECT);
		LinkedTree tree = of(inventory, project, Path.of("copies"), allowed, kept, readOnly);
		Set<Path> held = new HashSet<>(tree.projectFiles.keySet());
		for (Path link : tree.links.keySet())
		{
			if (link.startsWith(project))
				held.add(project.relativize(link));
		}
		return Set.copyOf(held);
	}

	/**
	 * Adds the entry at a key and what it leads to.
	 *
	 * @param key a key of the inventory
	 * @throws IOException if a link cannot be resolved
	 */
	private void stageKey(Path key) throws IOException
	{
		if (!visited.add(key))
			return;
		FileEntry entry = inventory.entries().get(key);
		boolean copy = !PortablePaths.isRooted(key) && readOnly.contains(key);
		switch (entry)
		{
			case RegularFile file ->
			{
				if (!copy)
					place(key, file);
				else
					copyOf(key, key, file);
			}
			case SymbolicLink _ ->
			{
				Optional<Path> resolved = inventory.resolve(key);
				if (resolved.isEmpty())
					return;
				Path target = resolved.get();
				if (!allowed.test(target))
					return;
				if (!PortablePaths.isRooted(target) && !holdsAny(target) && !copy)
				{
					// Nothing at the target is in the tree, so the link's own path holds what the target held
					copyContent(key, target);
					return;
				}
				if (copy && inventory.entries().get(target) instanceof RegularFile file)
				{
					linkedCopies.putIfAbsent(target, key);
					copyOf(key, target, file);
				}
				else
				{
					stageTarget(key, target);
					links.put(location(key), location(target));
				}
			}
			case null, default ->
			{
				// A pipe or device has no content to copy
			}
		}
	}

	/**
	 * Places a regular file at its own path.
	 *
	 * @param key  the file's key
	 * @param file the recorded file
	 */
	private void place(Path key, RegularFile file)
	{
		Path location = location(key);
		if (PortablePaths.isRooted(key))
			copyFiles.put(copies.relativize(location), new Placed(key, file));
		else
			projectFiles.put(project.relativize(location), new Placed(key, file));
	}

	/**
	 * Makes a project path a link to a read-only copy of a file.
	 *
	 * @param path   the project path that the session reads
	 * @param source the key of the file that the copy holds
	 * @param file   the recorded file
	 */
	private void copyOf(Path path, Path source, RegularFile file)
	{
		Path copy;
		if (PortablePaths.isRooted(source))
		{
			place(source, file);
			copy = location(source);
		}
		else
		{
			copy = copies.resolve(PROJECT).resolve(source);
			copyFiles.put(copies.relativize(copy), new Placed(source, file));
		}
		links.put(location(path), copy);
	}

	/**
	 * Indicates whether the tree holds a file at or below a path.
	 *
	 * @param path a path relative to the project
	 * @return {@code true} if the tree holds a file at or below the path
	 */
	private boolean holdsAny(Path path)
	{
		for (Path key : inventory.entries().keySet())
		{
			if (!PortablePaths.isRooted(key) && key.startsWith(path) && !InventoryScanner.isOmitted(key) && kept.test(key))
				return true;
		}
		return false;
	}

	/**
	 * Makes a link lead to read-only copies of what it leads to, for a link whose target holds no file that the tree
	 * holds whether or not a link leads to it. Such files are the only editable ones, so the session may change nothing
	 * that the link leads to.
	 *
	 * @param path   the link's key
	 * @param target the resolved target, relative to the project
	 */
	private void copyContent(Path path, Path target)
	{
		Path root = copies.resolve(PROJECT).resolve(target);
		// A directory without files still has to exist for the link to lead somewhere
		if (!copyFilesBehind(path, target, root))
			directories.add(root);
		links.put(location(path), root);
	}

	/**
	 * Copies every file at or below a path, replacing each link there by copies of what it leads to. A link inside the
	 * copies directory would lead the session to a path that its sandbox does not know to protect. The recursion ends
	 * because the inventory's links can all be dereferenced, as {@link #of} requires.
	 *
	 * @param link        the key of the link that the files are copied for
	 * @param from        the file or directory to copy: relative to the project, or absolute for an external one
	 * @param destination where the copy of {@code from} lies in the copies directory
	 * @return {@code true} if any file was copied
	 */
	private boolean copyFilesBehind(Path link, Path from, Path destination)
	{
		boolean found = false;
		for (Map.Entry<Path, FileEntry> entry : inventory.entries().entrySet())
		{
			Path key = entry.getKey();
			if (!isBehindLink(key, from))
				continue;
			Path copy = destination.resolve(from.relativize(key));
			if (entry.getValue() instanceof RegularFile file)
			{
				copyFiles.put(copies.relativize(copy), new Placed(key, file));
				linkedCopies.putIfAbsent(key, link);
				found = true;
			}
			else if (entry.getValue() instanceof SymbolicLink)
			{
				Optional<Path> target = inventory.resolve(key);
				if (target.isPresent() && allowed.test(target.get()) && copyFilesBehind(link, target.get(), copy))
					found = true;
			}
		}
		return found;
	}

	/**
	 * Indicates whether the session receives the entry at a key through a link to a path: the entry lies at or below the
	 * path, and is neither excluded nor left out of every project.
	 *
	 * @param key    a key of the inventory
	 * @param target the link's resolved target: relative to the project, or absolute for an external file or directory
	 * @return {@code true} if the session receives the entry through the link
	 */
	private boolean isBehindLink(Path key, Path target)
	{
		if (!key.startsWith(target) || PortablePaths.isRooted(key) != PortablePaths.isRooted(target))
			return false;
		return PortablePaths.isRooted(key) || (!InventoryScanner.isOmitted(key) && allowed.test(key));
	}

	/**
	 * Adds everything at or below a path that a link leads to, for a link that keeps leading to that path. A project file
	 * there that the tree does not hold whether or not a link leads to it becomes a link to a read-only copy.
	 *
	 * @param link   the link's key
	 * @param target the resolved target: relative to the project, or absolute for an external file or directory
	 * @throws IOException if a link cannot be resolved
	 */
	private void stageTarget(Path link, Path target) throws IOException
	{
		if (target.toString().isEmpty())
			return;
		boolean found = false;
		for (Map.Entry<Path, FileEntry> entry : inventory.entries().entrySet())
		{
			Path key = entry.getKey();
			if (!isBehindLink(key, target))
				continue;
			found = true;
			boolean heldWithoutLink = PortablePaths.isRooted(key) || kept.test(key);
			if (!heldWithoutLink && entry.getValue() instanceof RegularFile file)
			{
				// The link leads the session to this file too, and only as a copy is the file one that it cannot change
				linkedCopies.putIfAbsent(key, link);
				copyOf(key, key, file);
			}
			else
				stageKey(key);
		}
		// A directory without files still has to exist for the link to lead somewhere
		if (!found)
			directories.add(location(target));
	}

	/**
	 * Returns where a key's file lies.
	 *
	 * @param key a key of the inventory, or a path that resolution of a link produced
	 * @return a path in the project for a key inside it, and in the copies directory for an external key
	 */
	private Path location(Path key)
	{
		if (PortablePaths.isRooted(key))
			return copies.resolve(EXTERNAL).resolve(key.getRoot().relativize(key));
		return project.resolve(key);
	}

	/**
	 * Indicates whether the project holds any link to a copy, so that the copies directory has files.
	 *
	 * @return {@code true} if the copies directory holds a file or directory
	 */
	boolean hasCopies()
	{
		return !copyFiles.isEmpty() || directories.stream().anyMatch(directory -> directory.startsWith(copies));
	}

	/**
	 * Writes the project's files and links.
	 *
	 * @param tree      the fork tree that holds the recorded files' content
	 * @param overlay   the candidate whose snapshot this tree was computed from; its edits replace recorded content
	 * @param directory the directory to fill, which stands for the project directory that the tree was computed for
	 * @throws IOException if a file cannot be written
	 */
	void writeProject(ForkTree tree, Overlay overlay, Path directory) throws IOException
	{
		write(tree, overlay, directory, project, projectFiles);
		writeLinks(directory, project);
	}

	/**
	 * Writes the copies directory's files and makes each of them, and each directory below the copies directory,
	 * read-only, so that a session that is denied writing them by its sandbox cannot write them where no sandbox
	 * confines it either.
	 *
	 * @param tree      the fork tree that holds the recorded files' content
	 * @param overlay   the candidate whose snapshot this tree was computed from; its edits replace recorded content
	 * @param directory the directory to fill, which stands for the copies directory that the tree was computed for
	 * @throws IOException if a file cannot be written
	 */
	void writeCopies(ForkTree tree, Overlay overlay, Path directory) throws IOException
	{
		write(tree, overlay, directory, copies, copyFiles);
		writeLinks(directory, copies);
		makeReadOnly(directory);
	}

	/**
	 * Makes every file and every directory below a directory read-only, each directory once everything in it exists.
	 *
	 * @param directory the directory, whose own mode stays as it is so that it can still be moved
	 * @throws IOException if a mode cannot be set
	 */
	private static void makeReadOnly(Path directory) throws IOException
	{
		Files.walkFileTree(directory, new SimpleFileVisitor<>()
		{
			@Override
			public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) throws IOException
			{
				if (!attributes.isSymbolicLink())
					PortableFiles.setReadOnly(file);
				return FileVisitResult.CONTINUE;
			}

			@Override
			public FileVisitResult postVisitDirectory(Path visited, IOException failure) throws IOException
			{
				if (failure != null)
					throw failure;
				if (!visited.equals(directory))
					PortableFiles.setReadOnly(visited);
				return FileVisitResult.CONTINUE;
			}
		});
	}

	/**
	 * Writes files.
	 *
	 * @param tree      the fork tree
	 * @param overlay   the candidate
	 * @param directory the directory to fill
	 * @param root      the directory that {@code directory} stands for
	 * @param files     the files to write, by path relative to {@code root}
	 * @throws IOException if a file cannot be written
	 */
	private void write(ForkTree tree, Overlay overlay, Path directory, Path root, Map<Path, Placed> files)
		throws IOException
	{
		Files.createDirectories(directory);
		for (Path wanted : directories)
		{
			if (wanted.startsWith(root))
				Files.createDirectories(directory.resolve(root.relativize(wanted)));
		}
		for (Map.Entry<Path, Placed> entry : files.entrySet())
		{
			Path file = directory.resolve(entry.getKey());
			Files.createDirectories(file.getParent());
			tree.writeFile(overlay, entry.getValue().source(), entry.getValue().file(), file);
		}
	}

	/**
	 * Writes the links that lie in a directory, after every file exists so that Windows creates a link to a directory
	 * as one.
	 *
	 * @param directory the directory to fill
	 * @param root      the directory that {@code directory} stands for
	 * @throws IOException if a link cannot be created
	 */
	private void writeLinks(Path directory, Path root) throws IOException
	{
		List<Map.Entry<Path, Path>> mine = links.entrySet().stream().
			filter(entry -> entry.getKey().startsWith(root)).toList();
		for (Map.Entry<Path, Path> entry : mine)
		{
			Path link = directory.resolve(root.relativize(entry.getKey()));
			Files.createDirectories(link.getParent());
			Path target = entry.getValue();
			Path text = entry.getKey().getParent().relativize(target);
			if (Platform.current().isWindows() && target.toString().length() > MAXIMUM_RELATIVE_TARGET_LENGTH)
			{
				// Windows resolves an absolute link to a path of any length that it allows, unlike a relative one
				text = target.toAbsolutePath().normalize();
			}
			Files.createSymbolicLink(link, text);
		}
	}
}
