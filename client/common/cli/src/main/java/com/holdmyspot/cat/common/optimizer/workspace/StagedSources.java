package com.holdmyspot.cat.common.optimizer.workspace;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.common.PortablePaths;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.optimizer.inventory.FileInventory;
import com.holdmyspot.cat.common.optimizer.inventory.Overlay;
import com.holdmyspot.cat.common.optimizer.inventory.Sha256;
import com.holdmyspot.cat.common.optimizer.port.SourceSelection;
import com.holdmyspot.cat.common.secrets.StagedSourcesAccess;
import com.holdmyspot.cat.common.secrets.StagedSourcesSecrets;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.StringJoiner;
import java.util.TreeSet;
import java.util.function.Predicate;

/**
 * Builds and deletes the staged source of each candidate: the directory that every trial session copies.
 * <p>
 * A staged source holds the fork's recorded files, including the participating ignored and external files, with the
 * candidate's overlay applied and the paths that the caller excludes left out. A caller can
 * also select the files that a source holds, so that a trial receives only those. Every symbolic
 * link stays a link, and its target is staged too. A target outside the project, and each selected file that the
 * selection names as a read-only copy, lies in a directory beside the source, and the session's sandbox denies it
 * writes. CAT's session directories are excluded. A staged source is a cache that is rebuilt from the overlay when
 * needed.
 * <p>
 * Concurrent requests from any threads or processes for one candidate, with the same excluded paths and selection,
 * return the same staged source. A reader in any process finds a staged source absent or complete, except while
 * {@link #delete(Sha256)} removes it.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 */
public final class StagedSources
{
	static
	{
		StagedSourcesSecrets.setStagedSourcesAccess(new StagedSourcesAccess()
		{
			@Override
			public List<StagedSourcesAccess.Source> sources(FileInventory inventory) throws WorkspaceException
			{
				Dereferenced files = Dereferenced.of(inventory);
				files.requireResolvable();
				return files.placements().stream().map(placement -> new StagedSourcesAccess.Source(placement.destination(),
					placement.source())).toList();
			}

			@Override
			public Map<Path, Path> findLinkedCopies(FileInventory inventory, Predicate<Path> kept, Set<Path> readOnly)
				throws IOException
			{
				Dereferenced.of(inventory).requireResolvable();
				return LinkedTree.findLinkedCopies(inventory, kept, readOnly);
			}

			@Override
			public Set<Path> findHeldPaths(FileInventory inventory, Predicate<Path> allowed, Predicate<Path> kept,
				Set<Path> readOnly) throws IOException
			{
				Dereferenced.of(inventory).requireResolvable();
				return LinkedTree.findHeldPaths(inventory, allowed, kept, readOnly);
			}
		});
	}

	/**
	 * Separates the parts of a staged source's name: the candidate's identity, the layout version, and the digest of the
	 * paths that the source leaves out and of the files that it selects.
	 */
	private static final String NAME_SEPARATOR = "-";
	/**
	 * The version of what a staged source holds, which is part of its name, so that a source built under another version
	 * is never reused. Change it whenever the same candidate, excluded paths and selection give a staged source other
	 * files, links or content.
	 */
	private static final String LAYOUT_VERSION = "v2";
	/**
	 * Ends the name of the directory that holds the copies that a staged source's links lead to.
	 */
	private static final String COPIES_SUFFIX = "-copies";
	private final ForkTree tree;
	private final Path storage;

	/**
	 * Creates the staged sources of a fork.
	 *
	 * @param tree the fork's files
	 * @param storage the directory that holds the staged sources, which this class creates if needed
	 * @throws NullPointerException if any of the arguments are null
	 */
	public StagedSources(ForkTree tree, Path storage)
	{
		requireThat(tree, "tree").isNotNull();
		requireThat(storage, "storage").isNotNull();
		this.tree = tree;
		this.storage = storage.toAbsolutePath().normalize();
	}

	/**
	 * Returns a staged source for a candidate, building it if it does not exist.
	 *
	 * @param candidate the candidate's overlay on the fork
	 * @param excluded  the project-relative paths to leave out of the source, with everything below them; no symbolic
	 *                  link of the source leads to them either
	 * @return the directory that trial sessions copy, whose name begins with the candidate's identity and depends on the
	 *   excluded paths
	 * @throws NullPointerException if any of the arguments are null
	 * @throws IllegalArgumentException if {@code candidate} is an overlay on a different fork, or an excluded path is
	 *   absolute
	 * @throws WorkspaceException if a symbolic link forms a cycle or leads to a missing target
	 * @throws IOException if the source cannot be built
	 */
	public Path stage(Overlay candidate, Set<Path> excluded) throws IOException
	{
		return stage(candidate, excluded, Optional.empty());
	}

	/**
	 * Returns a staged source for a candidate that holds only some of its files, building it if it does not exist.
	 *
	 * @param candidate the candidate's overlay on the fork
	 * @param excluded  the project-relative paths to leave out of the source, with everything below them, even where
	 *                  {@code selection} holds them; no symbolic link of the source leads to them either
	 * @param selection the files to stage
	 * @return the directory that trial sessions copy, whose name begins with the candidate's identity and depends on the
	 *   excluded paths and the selection
	 * @throws NullPointerException if any of the arguments are null
	 * @throws IllegalArgumentException if {@code candidate} is an overlay on a different fork, or an excluded path is
	 *   absolute
	 * @throws WorkspaceException if a symbolic link forms a cycle or leads to a missing target
	 * @throws IOException if the source cannot be built
	 */
	public Path stage(Overlay candidate, Set<Path> excluded, SourceSelection selection) throws IOException
	{
		requireThat(selection, "selection").isNotNull();
		return stage(candidate, excluded, Optional.of(selection));
	}

	/**
	 * Returns a staged source for a candidate, building it if it does not exist.
	 *
	 * @param candidate the candidate's overlay on the fork
	 * @param excluded  the project-relative paths to leave out of the source, with everything below them
	 * @param selection the files to stage, or empty to stage every file
	 * @return the directory that trial sessions copy
	 * @throws NullPointerException if any of the arguments are null
	 * @throws IllegalArgumentException if {@code candidate} is an overlay on a different fork, or an excluded path is
	 *   absolute
	 * @throws WorkspaceException if a symbolic link forms a cycle or leads to a missing target
	 * @throws IOException if the source cannot be built
	 */
	private Path stage(Overlay candidate, Set<Path> excluded, Optional<SourceSelection> selection)
		throws IOException
	{
		requireThat(candidate, "candidate").isNotNull();
		requireThat(excluded, "excluded").isNotNull();
		tree.requireSameFork(candidate);
		for (Path path : excluded)
			requireThat(PortablePaths.isRooted(path), "path.isRooted()").withContext(path, "path").isFalse();
		Path directory = storage.resolve(name(candidate.identity(), excluded, selection));
		if (Files.isDirectory(directory))
			return directory;
		Dereferenced files = Dereferenced.of(candidate.snapshot());
		files.requireResolvable();
		Predicate<Path> allowed = file -> excluded.stream().noneMatch(file::startsWith);
		Predicate<Path> kept = file -> allowed.test(file) && selection.map(chosen -> chosen.selects(file)).orElse(true);
		Path copies = copiesOf(directory);
		LinkedTree linked = LinkedTree.of(candidate.snapshot(), directory, copies, allowed, kept,
			selection.map(SourceSelection::copies).orElse(Set.of()));
		// The copies come first, so that no reader finds a source whose links lead nowhere
		if (linked.hasCopies() && !Files.isDirectory(copies))
			FileTree.build(copies, partial -> linked.writeCopies(tree, candidate, partial));
		FileTree.build(directory, partial -> linked.writeProject(tree, candidate, partial));
		return directory;
	}

	/**
	 * Returns the directory that holds the read-only copies that a staged source's links lead to.
	 *
	 * @param source a staged source
	 * @return the directory beside the source, whose name begins with the source's name
	 */
	private static Path copiesOf(Path source)
	{
		return source.resolveSibling(source.getFileName() + COPIES_SUFFIX);
	}

	/**
	 * Returns the name of a staged source.
	 *
	 * @param candidate the candidate's identity
	 * @param excluded  the paths that the source leaves out
	 * @param selection the files that the source holds, or empty if it holds every file
	 * @return the candidate's identity and the layout version, followed by a digest of the excluded paths and the
	 *   selection if the source leaves out any path or has a selection
	 */
	private static String name(Sha256 candidate, Set<Path> excluded, Optional<SourceSelection> selection)
	{
		String whole = candidate.hex() + NAME_SEPARATOR + LAYOUT_VERSION;
		if (excluded.isEmpty() && selection.isEmpty())
			return whole;
		StringJoiner lines = new StringJoiner("\n");
		for (Path path : new TreeSet<>(excluded))
			lines.add(PortablePaths.text(path.normalize()));
		selection.ifPresent(chosen -> lines.add("selection").add(chosen.describe()));
		return whole + NAME_SEPARATOR + Sha256.of(lines.toString().getBytes(UTF_8)).hex();
	}

	/**
	 * Deletes a candidate's staged sources, whatever paths they leave out. Deleting a source that does not exist does
	 * nothing.
	 *
	 * @param candidate the candidate's identity
	 * @throws NullPointerException if {@code candidate} is null
	 * @throws IOException if a source cannot be deleted
	 */
	public void delete(Sha256 candidate) throws IOException
	{
		requireThat(candidate, "candidate").isNotNull();
		// A source staged without a layout version can be named by the candidate's identity alone
		TemporaryDirectories.deleteRecursively(storage.resolve(candidate.hex()));
		if (Files.notExists(storage))
			return;
		try (DirectoryStream<Path> sources = Files.newDirectoryStream(storage,
			candidate.hex() + NAME_SEPARATOR + "*"))
		{
			for (Path source : sources)
				TemporaryDirectories.deleteRecursively(source);
		}
	}
}
