package com.holdmyspot.cat.common.optimizer.workspace;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.optimizer.inventory.FileEntry;
import com.holdmyspot.cat.common.optimizer.inventory.FileEntry.SymbolicLink;
import com.holdmyspot.cat.common.optimizer.inventory.FileInventory;
import com.holdmyspot.cat.common.optimizer.inventory.InventoryScanner;
import com.holdmyspot.cat.common.optimizer.inventory.Overlay;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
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
