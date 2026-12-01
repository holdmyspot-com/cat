package com.holdmyspot.cat.common.installer.engine;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

import com.holdmyspot.cat.common.FileReplacer;
import com.holdmyspot.cat.common.Waiting;
import java.io.IOException;
import java.nio.file.DirectoryNotEmptyException;
import java.nio.file.DirectoryStream;
import java.nio.file.FileSystemException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Saves what an update may change of the earlier version's installation, so that an update that fails can restore it
 * exactly: folder trees, such as the harness's plugin folders and CAT's data directory, and single files, such as
 * the harness's configuration. A tree saved with links shares its files with the snapshot through hard links where
 * the file system supports them, which costs no file content; it suits a tree whose files the installer and the
 * harness only create, replace or delete, never rewrite in place. Every other tree and every file is copied. Restoring
 * makes each saved tree and file hold what it held when the snapshot was taken, deletes what was created since, and
 * deletes the trees, files and folders that were absent then. Excluded paths inside a tree are neither saved nor
 * restored.
 * <p>
 * Only the holder of the harness's {@link OperationLock operation lock} may take, restore or discard a snapshot.
 */
final class UpdateSnapshot
{
	private final Path directory;
	private final List<Tree> trees;
	private final List<Path> files;
	/**
	 * The folders that were absent when the snapshot was taken, which restoring deletes once they are empty.
	 */
	private final Set<Path> absentFolders;
	private final FileReplacer replacer;
	private final Waiting waiting;

	/**
	 * Creates a snapshot that was taken.
	 *
	 * @param directory     the real path of the folder that holds the snapshot
	 * @param trees         the saved trees, at their real paths
	 * @param files         the saved files, at their real paths
	 * @param absentFolders the folders that were absent
	 * @param replacer      replaces a restored file
	 * @param waiting       creates the pauses between deletion retries
	 */
	private UpdateSnapshot(Path directory, List<Tree> trees, List<Path> files, Set<Path> absentFolders,
		FileReplacer replacer, Waiting waiting)
	{
		this.directory = directory;
		this.trees = trees;
		this.files = files;
		this.absentFolders = absentFolders;
		this.replacer = replacer;
		this.waiting = waiting;
	}

	/**
	 * Takes a snapshot, first deleting any snapshot that an earlier update left in {@code directory}.
	 *
	 * @param directory the folder in which to keep the snapshot, which none of {@code trees} or {@code files} may
	 *                  contain unless it is excluded
	 * @param trees     the folder trees to save
	 * @param files     the files to save, outside every tree
	 * @param replacer  replaces a restored file, retrying while Windows refuses the replacement
	 * @param waiting   creates the pauses between deletion retries
	 * @return the snapshot
	 * @throws IOException if a tree or file holds an entry that is neither a file, a folder nor a symbolic link, a
	 *                     saved file is not a regular file, or the snapshot cannot be written; nothing of the snapshot
	 *                     remains then
	 */
	static UpdateSnapshot take(Path directory, List<Tree> trees, List<Path> files, FileReplacer replacer,
		Waiting waiting) throws IOException
	{
		Path root = LinkSafeDeletion.resolveRoot(directory);
		LinkSafeDeletion.delete(root, root.getParent(), waiting);
		Files.createDirectories(root);
		List<Tree> realTrees = new ArrayList<>(trees.size());
		List<Path> realFiles = new ArrayList<>(files.size());
		Set<Path> absentFolders = new LinkedHashSet<>();
		UpdateSnapshot snapshot = new UpdateSnapshot(root, realTrees, realFiles, absentFolders, replacer, waiting);
		try
		{
			for (Tree tree : trees)
			{
				Path folder = LinkSafeDeletion.resolveRoot(tree.folder());
				Set<Path> excluded = new LinkedHashSet<>();
				for (Path path : tree.excluded())
					excluded.add(folder.resolve(tree.folder().relativize(path)));
				Tree realTree = new Tree(folder, tree.linked(), excluded);
				realTrees.add(realTree);
				if (Files.exists(folder, NOFOLLOW_LINKS))
					snapshot.save(realTree, snapshot.savedTree(realTrees.size() - 1));
				else
					absentFolders.addAll(absent(folder));
			}
			Files.createDirectories(root.resolve("files"));
			for (Path file : files)
			{
				Path real = LinkSafeDeletion.resolveRoot(file);
				realFiles.add(real);
				if (Files.exists(real, NOFOLLOW_LINKS))
				{
					if (!Files.isRegularFile(real, NOFOLLOW_LINKS))
						throw new IOException(real + " cannot be saved because it is not a regular file");
					Files.copy(real, snapshot.savedFile(realFiles.size() - 1), StandardCopyOption.COPY_ATTRIBUTES);
				}
				else
					absentFolders.addAll(absent(real.getParent()));
			}
		}
		catch (IOException | RuntimeException e)
		{
			try
			{
				snapshot.discard();
			}
			catch (IOException discardFailure)
			{
				e.addSuppressed(discardFailure);
			}
			throw e;
		}
		return snapshot;
	}

	/**
	 * Returns a folder and its ancestors that do not exist, deepest first.
	 *
	 * @param folder the folder
	 * @return the folders
	 */
	private static List<Path> absent(Path folder)
	{
		List<Path> absent = new ArrayList<>();
		for (Path current = folder; current != null && !Files.exists(current, NOFOLLOW_LINKS);
			current = current.getParent())
		{
			absent.add(current);
		}
		return absent;
	}

	/**
	 * Returns where the snapshot keeps a tree.
	 *
	 * @param index the tree's index
	 * @return the saved tree's folder
	 */
	private Path savedTree(int index)
	{
		return directory.resolve("trees").resolve(String.valueOf(index));
	}

	/**
	 * Returns where the snapshot keeps a file.
	 *
	 * @param index the file's index
	 * @return the saved file
	 */
	private Path savedFile(int index)
	{
		return directory.resolve("files").resolve(String.valueOf(index));
	}

	/**
	 * Saves a tree, except its excluded paths, and except the files that disappear while it is saved, because a
	 * running CAT session may delete its own files in the data directory.
	 *
	 * @param tree  the tree, at its real path
	 * @param saved where to save it
	 * @throws IOException if the tree holds an entry that is neither a file, a folder nor a symbolic link, or the
	 *                     snapshot cannot be written
	 */
	private void save(Tree tree, Path saved) throws IOException
	{
		Path folder = tree.folder();
		Files.createDirectories(saved.getParent());
		Files.walkFileTree(folder, new SimpleFileVisitor<>()
		{
			@Override
			public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attributes) throws IOException
			{
				if (tree.excluded().contains(dir))
					return FileVisitResult.SKIP_SUBTREE;
				if (attributes.isOther())
					throw new IOException(dir + " cannot be saved because it is not a file, a folder or a link");
				Files.createDirectory(saved.resolve(folder.relativize(dir).toString()));
				return FileVisitResult.CONTINUE;
			}

			@Override
			public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) throws IOException
			{
				if (tree.excluded().contains(file))
					return FileVisitResult.CONTINUE;
				Path copy = saved.resolve(folder.relativize(file).toString());
				try
				{
					if (attributes.isSymbolicLink())
						Files.createSymbolicLink(copy, Files.readSymbolicLink(file));
					else if (attributes.isRegularFile())
						linkOrCopy(file, copy, tree.linked());
					else
						throw new IOException(file + " cannot be saved because it is not a file, a folder or a link");
				}
				catch (NoSuchFileException _)
				{
					// The entry was deleted after the folder was listed, so the tree no longer holds it
				}
				return FileVisitResult.CONTINUE;
			}

			@Override
			public FileVisitResult visitFileFailed(Path file, IOException failure) throws IOException
			{
				if (failure instanceof NoSuchFileException)
					return FileVisitResult.CONTINUE;
				throw failure;
			}
		});
	}

	/**
	 * Gives a file a second name, as a hard link when it is wanted and the file system supports it, and otherwise as
	 * a copy.
	 *
	 * @param source the file
	 * @param target the second name, which does not exist
	 * @param linked whether a hard link is wanted
	 * @throws IOException if the file cannot be linked or copied
	 */
	private static void linkOrCopy(Path source, Path target, boolean linked) throws IOException
	{
		if (linked)
		{
			try
			{
				Files.createLink(target, source);
				return;
			}
			catch (UnsupportedOperationException | FileSystemException _)
			{
				// The file system has no hard links, or none between these folders, so the file is copied
				Files.deleteIfExists(target);
			}
		}
		Files.copy(source, target, StandardCopyOption.COPY_ATTRIBUTES, NOFOLLOW_LINKS);
	}

	/**
	 * Restores every saved tree and file, and deletes the trees, files and folders that were absent when the
	 * snapshot was taken. The snapshot is kept, so that a failed restoration can be repeated.
	 *
	 * @throws IOException if a path cannot be restored or deleted
	 */
	void restore() throws IOException
	{
		for (int index = 0; index < trees.size(); ++index)
		{
			Tree tree = trees.get(index);
			Path saved = savedTree(index);
			if (Files.exists(saved, NOFOLLOW_LINKS))
				mirror(saved, tree.folder(), tree);
			else
				delete(tree.folder());
		}
		for (int index = 0; index < files.size(); ++index)
		{
			Path file = files.get(index);
			Path saved = savedFile(index);
			if (Files.exists(saved, NOFOLLOW_LINKS))
				restoreFile(saved, file);
			else
				delete(file);
		}
		List<Path> folders = new ArrayList<>(absentFolders);
		folders.sort(Comparator.comparingInt(Path::getNameCount).reversed());
		for (Path folder : folders)
		{
			try
			{
				if (Files.isDirectory(folder, NOFOLLOW_LINKS))
					Files.deleteIfExists(folder);
			}
			catch (DirectoryNotEmptyException _)
			{
				// Something other than the update wrote into the folder, so it is kept with what it holds
			}
		}
	}

	/**
	 * Makes a path hold what the snapshot saved of it.
	 *
	 * @param saved  the saved entry
	 * @param target the path
	 * @param tree   the tree that holds the path
	 * @throws IOException if the path cannot be restored
	 */
	private void mirror(Path saved, Path target, Tree tree) throws IOException
	{
		if (Files.isSymbolicLink(saved))
		{
			Path link = Files.readSymbolicLink(saved);
			if (Files.isSymbolicLink(target) && Files.readSymbolicLink(target).equals(link))
				return;
			delete(target);
			Files.createSymbolicLink(target, link);
			return;
		}
		if (Files.isRegularFile(saved, NOFOLLOW_LINKS))
		{
			if (Files.isRegularFile(target, NOFOLLOW_LINKS) &&
				(Files.isSameFile(saved, target) || Files.mismatch(saved, target) == -1))
			{
				return;
			}
			delete(target);
			linkOrCopy(saved, target, tree.linked());
			return;
		}
		if (!Files.isDirectory(target, NOFOLLOW_LINKS))
		{
			delete(target);
			Files.createDirectory(target);
		}
		List<Path> created = new ArrayList<>();
		try (DirectoryStream<Path> entries = Files.newDirectoryStream(target))
		{
			for (Path entry : entries)
			{
				if (!tree.excluded().contains(entry) &&
					!Files.exists(saved.resolve(entry.getFileName().toString()), NOFOLLOW_LINKS))
				{
					created.add(entry);
				}
			}
		}
		for (Path entry : created)
			delete(entry);
		try (DirectoryStream<Path> entries = Files.newDirectoryStream(saved))
		{
			for (Path entry : entries)
				mirror(entry, target.resolve(entry.getFileName().toString()), tree);
		}
	}

	/**
	 * Makes a file hold what the snapshot saved of it, replacing it in one step.
	 *
	 * @param saved the saved file
	 * @param file  the file
	 * @throws IOException if the file cannot be restored
	 */
	private void restoreFile(Path saved, Path file) throws IOException
	{
		if (Files.isRegularFile(file, NOFOLLOW_LINKS) && Files.mismatch(saved, file) == -1)
			return;
		if (Files.isDirectory(file, NOFOLLOW_LINKS))
			delete(file);
		Files.createDirectories(file.getParent());
		Path temporary = Files.createTempFile(file.getParent(), ".cat-restore-", ".tmp");
		try
		{
			Files.copy(saved, temporary, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.COPY_ATTRIBUTES);
			replacer.replace(temporary, file);
		}
		finally
		{
			Files.deleteIfExists(temporary);
		}
	}

	/**
	 * Deletes a path, and everything inside it when it is a folder. A symbolic link is deleted as an entry.
	 *
	 * @param path the path, whose ancestors are not links
	 * @throws IOException if the path cannot be deleted
	 */
	private void delete(Path path) throws IOException
	{
		if (Files.isSymbolicLink(path))
			Files.delete(path);
		else
			LinkSafeDeletion.delete(path, path.getParent(), waiting);
	}

	/**
	 * Deletes the snapshot.
	 *
	 * @throws IOException if the snapshot cannot be deleted
	 */
	void discard() throws IOException
	{
		LinkSafeDeletion.delete(directory, directory.getParent(), waiting);
	}

	/**
	 * Returns the folder that holds the snapshot.
	 *
	 * @return the folder
	 */
	Path directory()
	{
		return directory;
	}

	/**
	 * A folder tree that a snapshot saves.
	 *
	 * @param folder   the tree's absolute, normalized folder
	 * @param linked   whether the snapshot may share the tree's files through hard links, because the installer and
	 *                 the harness only create, replace or delete them
	 * @param excluded the absolute, normalized paths inside the tree that the snapshot neither saves nor restores
	 */
	record Tree(Path folder, boolean linked, Set<Path> excluded)
	{
	}
}
