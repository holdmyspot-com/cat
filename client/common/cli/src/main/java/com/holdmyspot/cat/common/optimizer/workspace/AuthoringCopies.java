package com.holdmyspot.cat.common.optimizer.workspace;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.optimizer.inventory.FileEntry;
import com.holdmyspot.cat.common.optimizer.inventory.FileEntry.SymbolicLink;
import com.holdmyspot.cat.common.optimizer.inventory.FileInventory;
import com.holdmyspot.cat.common.optimizer.inventory.InventoryScanner;
import com.holdmyspot.cat.common.optimizer.inventory.Overlay;

import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/**
 * Prepares the directory that a prompt author session edits and captures the session's delta.
 * <p>
 * An authoring copy holds the working candidate as a staged source does: every symbolic link stays a link, a target
 * outside the project and each file that the caller names as a read-only copy lie in a directory beside the copy, and
 * the session's runner copies them read-only. Scanning the copy before and after the session yields two inventories
 * whose difference is the session's delta. A prompt author session that edits the runner's copy of the authoring copy
 * leaves its edits in its effects directory instead, which holds no link, so the scan of the effects holds the copy's
 * links that the effects do not replace.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 */
public final class AuthoringCopies
{
	private final ForkTree tree;
	private final Path storage;

	/**
	 * Creates the authoring copies of a fork.
	 *
	 * @param tree the fork's files
	 * @param storage the directory that holds the copies, which this class creates if needed
	 * @throws NullPointerException if any of the arguments are null
	 */
	public AuthoringCopies(ForkTree tree, Path storage)
	{
		requireThat(tree, "tree").isNotNull();
		requireThat(storage, "storage").isNotNull();
		this.tree = tree;
		this.storage = storage.toAbsolutePath().normalize();
	}

	/**
	 * Prepares a copy of the working candidate for a prompt author session. Each call returns a new directory that no
	 * other call, in any thread or process, returns.
	 *
	 * @param working the working candidate's overlay on the fork
	 * @return the directory that the prompt author edits
	 * @throws NullPointerException if {@code working} is null
	 * @throws IllegalArgumentException if {@code working} is an overlay on a different fork
	 * @throws WorkspaceException if a symbolic link forms a cycle or leads to a missing target
	 * @throws IOException if the copy cannot be prepared
	 */
	public Path prepare(Overlay working) throws IOException
	{
		return prepare(working, Set.of());
	}

	/**
	 * Prepares a copy of the working candidate for a prompt author session, as {@link #prepare(Overlay)} does, in which
	 * some project files are links to read-only copies. Each call returns a new directory that no other call, in any
	 * thread or process, returns.
	 *
	 * @param working  the working candidate's overlay on the fork
	 * @param readOnly the project files that the session receives as read-only copies, relative to the project
	 * @return the directory that the prompt author edits
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code working} is an overlay on a different fork
	 * @throws WorkspaceException       if a symbolic link forms a cycle or leads to a missing target
	 * @throws IOException              if the copy cannot be prepared
	 */
	public Path prepare(Overlay working, Set<Path> readOnly) throws IOException
	{
		requireThat(working, "working").isNotNull();
		requireThat(readOnly, "readOnly").isNotNull();
		tree.requireSameFork(working);
		Dereferenced files = Dereferenced.of(working.snapshot());
		files.requireResolvable();
		Files.createDirectories(storage);
		Path copy = Files.createTempDirectory(storage, "copy-");
		Path copies = copiesOf(copy);
		try
		{
			LinkedTree linked = LinkedTree.of(working.snapshot(), copy, copies, _ -> true, readOnly);
			if (linked.hasCopies())
				linked.writeCopies(tree, working, Files.createDirectories(copies));
			linked.writeProject(tree, working, copy);
		}
		catch (IOException | RuntimeException e)
		{
			try
			{
				TemporaryDirectories.deleteRecursively(copy);
				TemporaryDirectories.deleteRecursively(copies);
			}
			catch (IOException suppressed)
			{
				e.addSuppressed(suppressed);
			}
			throw e;
		}
		return copy;
	}

	/**
	 * Scans an authoring copy, without following links.
	 *
	 * @param copy a directory that {@link #prepare(Overlay)} returned
	 * @return the copy's inventory, rooted at {@code copy}
	 * @throws NullPointerException if {@code copy} is null
	 * @throws IllegalArgumentException if {@code copy} is not a directory that this class prepared
	 * @throws IOException if the copy cannot be read
	 */
	public FileInventory scan(Path copy) throws IOException
	{
		return InventoryScanner.scan(requireCopy(copy), Set.of());
	}

	/**
	 * Scans the effects of a prompt author session that ran on an authoring copy, under the rules that
	 * {@link #scan(Path)} applies to the copy.
	 *
	 * @param copy a directory that {@link #prepare(Overlay)} returned, which the session's project source was
	 * @param effects the directory that holds the session's project effects
	 * @return the effects' inventory, rooted at {@code effects}
	 * @throws NullPointerException if any of the arguments are null
	 * @throws IllegalArgumentException if {@code copy} is not a directory that this class prepared, or
	 *   {@code effects} is not a directory
	 * @throws IOException if the effects cannot be read
	 */
	public FileInventory scanEffects(Path copy, Path effects) throws IOException
	{
		requireCopy(copy);
		requireThat(effects, "effects").isNotNull();
		FileInventory scanned = InventoryScanner.scan(effects, Set.of());
		// The runner's copy of the session's project holds no link, so a link of the copy that the effects do not
		// replace with a file is as the session left it
		Map<Path, FileEntry> entries = new HashMap<>(scanned.entries());
		for (Map.Entry<Path, FileEntry> entry : InventoryScanner.scan(copy, Set.of()).entries().entrySet())
		{
			if (entry.getValue() instanceof SymbolicLink)
				entries.putIfAbsent(entry.getKey(), entry.getValue());
		}
		return new FileInventory(scanned.root(), entries);
	}

	/**
	 * Returns the project of a prompt author session as the session left it, with the symbolic links that the session
	 * started with. The runner's copy of the session's project holds no link, so a link of the authoring copy that
	 * the effects do not replace with a file is as the session left it, as {@link #scanEffects(Path, Path)} counts it.
	 * The links keep their target text, and the returned directory lies beside the authoring copy at the same depth, so
	 * a relative link that leads to the read-only copies beside the authoring copy leads to them from the returned
	 * directory too. {@link #delete(Path)} deletes the returned directory with the authoring copy.
	 *
	 * @param copy a directory that {@link #prepare(Overlay)} returned, which the session's project source was
	 * @param effects the directory that holds the session's project effects
	 * @return {@code effects}, if the authoring copy holds no link, or else a new directory that holds a copy of each
	 *   regular file of the effects and each link of the authoring copy that the effects do not replace
	 * @throws NullPointerException if any of the arguments are null
	 * @throws IllegalArgumentException if {@code copy} is not a directory that this class prepared, or
	 *   {@code effects} is not a directory
	 * @throws IOException if a file cannot be read or written
	 */
	public Path linkedEffects(Path copy, Path effects) throws IOException
	{
		Path normalized = requireCopy(copy);
		requireThat(effects, "effects").isNotNull();
		if (!Files.isDirectory(effects))
			throw new IllegalArgumentException(effects + " is not a directory.");
		Map<Path, Path> links = new HashMap<>();
		for (Map.Entry<Path, FileEntry> entry : InventoryScanner.scan(normalized, Set.of()).entries().entrySet())
		{
			if (entry.getValue() instanceof SymbolicLink link)
				links.put(entry.getKey(), link.target());
		}
		if (links.isEmpty())
			return effects;
		Path view = viewOf(normalized);
		TemporaryDirectories.deleteRecursively(view);
		Files.createDirectory(view);
		Files.walkFileTree(effects, new SimpleFileVisitor<>()
		{
			@Override
			public FileVisitResult preVisitDirectory(Path directory, BasicFileAttributes attributes)
				throws IOException
			{
				Files.createDirectories(view.resolve(effects.relativize(directory)));
				return FileVisitResult.CONTINUE;
			}

			@Override
			public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) throws IOException
			{
				if (attributes.isRegularFile())
				{
					Files.copy(file, view.resolve(effects.relativize(file)),
						StandardCopyOption.COPY_ATTRIBUTES);
				}
				return FileVisitResult.CONTINUE;
			}
		});
		for (Map.Entry<Path, Path> link : links.entrySet())
		{
			Path location = view.resolve(link.getKey());
			try
			{
				Files.createDirectories(location.getParent());
				Files.createSymbolicLink(location, link.getValue());
			}
			catch (FileAlreadyExistsException _)
			{
				// A file of the effects replaces the link, or lies where one of the link's directories would, and is the
				// session's own
			}
		}
		return view;
	}

	/**
	 * Deletes an authoring copy. Deleting a copy that does not exist does nothing.
	 *
	 * @param copy a directory that {@link #prepare(Overlay)} returned
	 * @throws NullPointerException if {@code copy} is null
	 * @throws IllegalArgumentException if {@code copy} is not a directory that this class prepared
	 * @throws IOException if the copy cannot be deleted
	 */
	public void delete(Path copy) throws IOException
	{
		Path normalized = requireCopy(copy);
		TemporaryDirectories.deleteRecursively(normalized);
		TemporaryDirectories.deleteRecursively(copiesOf(normalized));
		TemporaryDirectories.deleteRecursively(viewOf(normalized));
	}

	/**
	 * Returns the directory that holds the read-only copies that an authoring copy's links lead to.
	 *
	 * @param copy an authoring copy
	 * @return the directory beside the copy
	 */
	private static Path copiesOf(Path copy)
	{
		return copy.resolveSibling(copy.getFileName() + "-copies");
	}

	/**
	 * Returns the directory that holds a prompt author session's project with the authoring copy's links.
	 *
	 * @param copy an authoring copy
	 * @return the directory beside the copy
	 */
	private static Path viewOf(Path copy)
	{
		return copy.resolveSibling(copy.getFileName() + "-linked");
	}

	/**
	 * Requires that a path is a directory that this class prepares.
	 *
	 * @param copy the path
	 * @return the normalized path
	 */
	private Path requireCopy(Path copy)
	{
		requireThat(copy, "copy").isNotNull();
		Path normalized = copy.toAbsolutePath().normalize();
		if (!storage.equals(normalized.getParent()))
			throw new IllegalArgumentException(copy + " is not an authoring copy under " + storage + ".");
		return normalized;
	}
}
