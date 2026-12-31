package com.holdmyspot.cat.common.runner.policy;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.TemporaryDirectories;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * The folder of the nested session that a slot runs. The slot lies where the session that requested the nested session
 * can write, so that requester could put a link, or another folder, in the place of this folder, which would lead a
 * process outside the requester's sandbox to another session's files.
 */
public final class SlotSessionFolder
{
	/**
	 * The folders in which CAT follows no link, each before the folders that it holds.
	 */
	private final List<Path> linkFreeFolders;
	private final Path session;

	/**
	 * Creates the folder of a slot's nested session.
	 *
	 * @param slotFolder         the absolute folder of the slot, which lies in the folder that holds the slots
	 * @param harness            the harness of the nested session, which names the folder in the slot's folder that holds
	 *                           the session's folder
	 * @param slotId             the identifier of the slot's nested session, which names the session's folder
	 * @param foldersReadThrough the folders inside the session's folder that CAT reads through, relative to it, each
	 *                           after the folders that hold it
	 * @throws NullPointerException     if any argument, or any element of {@code foldersReadThrough}, is null
	 * @throws IllegalArgumentException if {@code slotFolder} is relative or is the root of a file system, if
	 *                                  {@code harness} or {@code slotId} are blank, or if {@code foldersReadThrough}
	 *                                  holds an absolute path
	 */
	public SlotSessionFolder(Path slotFolder, String harness, String slotId, List<Path> foldersReadThrough)
	{
		requireThat(slotFolder, "slotFolder").isAbsolute();
		requireThat(slotFolder.getNameCount(), "slotFolder.getNameCount()").isPositive();
		requireThat(harness, "harness").isNotBlank();
		requireThat(slotId, "slotId").isNotBlank();
		requireThat(foldersReadThrough, "foldersReadThrough").isNotNull();
		Path harnessFolder = slotFolder.resolve(harness);
		this.session = harnessFolder.resolve(slotId);
		List<Path> folders = new ArrayList<>(List.of(slotFolder.getParent(), slotFolder, harnessFolder, session));
		for (Path folder : foldersReadThrough)
		{
			requireThat(folder.isAbsolute(), "folder.isAbsolute()").isFalse();
			folders.add(session.resolve(folder));
		}
		this.linkFreeFolders = List.copyOf(folders);
	}

	/**
	 * Returns the folder. CAT follows no link in place of the folder that holds the slots, the slot's folder, the
	 * harness's folder, the session's folder, or a folder that CAT reads through.
	 *
	 * @return the folder, or empty if it does not exist
	 * @throws SessionRefusedException if one of those folders is a link, which includes a link to a missing entry
	 * @throws IOException             if the folders cannot be read
	 */
	public Optional<Path> find() throws IOException
	{
		// The requester could plant a link that leads CAT to another session's files. Each folder is checked before the
		// folders that it holds, because a check below a link reads what the link leads to.
		for (Path folder : linkFreeFolders)
		{
			if (RealPaths.isLink(folder))
			{
				throw new SessionRefusedException("CAT follows no link in place of a folder of a requested session's " +
					"slot, so remove this one and request the session again: " + folder);
			}
		}
		if (!Files.isDirectory(session, LinkOption.NOFOLLOW_LINKS))
			return Optional.empty();
		return Optional.of(session);
	}

	/**
	 * Returns the folder, as {@link #find()} does, when it must exist.
	 *
	 * @return the folder
	 * @throws SessionRefusedException if a link lies where {@link #find()} refuses one
	 * @throws IOException             if the folder does not exist or cannot be read
	 */
	public Path require() throws IOException
	{
		Optional<Path> found = find();
		if (found.isEmpty())
			throw new IOException("The slot holds no folder of the requested session: " + session);
		return found.get();
	}

	/**
	 * Copies from the folder, and removes the copy if the folder is no longer in its place once the copy is made. This
	 * does not detect a folder that was moved away and back while the copy was being made, and can miss a new folder
	 * that was created in the place of the deleted folder.
	 *
	 * @param copier makes the copy from the folder
	 * @return the directory that holds the copy
	 * @throws NullPointerException    if {@code copier} is null
	 * @throws SessionRefusedException if a link lies where {@link #find()} refuses one, before or after the copy is made,
	 *                                 or if another folder took the folder's place while the copy was being made
	 * @throws IOException             if the folder does not exist, before or after the copy is made, or if the copy
	 *                                 cannot be made or removed
	 */
	public Path copy(Copier copier) throws IOException
	{
		requireThat(copier, "copier").isNotNull();
		Path folder = require();
		Object identity = identify(folder);
		Path copied = copier.copy(folder);

		// The requester could swap the folder between the check and the copy, so the copy could hold another session's
		// files
		boolean unchanged = false;
		try
		{
			unchanged = identify(require()).equals(identity);
		}
		finally
		{
			if (!unchanged)
				TemporaryDirectories.deleteRecursively(copied);
		}
		if (!unchanged)
		{
			throw new SessionRefusedException("The folder of the requested session was replaced while CAT copied from " +
				"it, so CAT removed the copy; request the session again: " + folder);
		}
		return copied;
	}

	/**
	 * Returns a value that differs between two folders that exist at the same time. A folder that is created after
	 * another one is deleted can get the deleted folder's value.
	 *
	 * @param folder the folder
	 * @return the file system's key of the folder, or the folder's creation time if the file system has no key
	 * @throws IOException if the folder's attributes cannot be read
	 */
	private static Object identify(Path folder) throws IOException
	{
		BasicFileAttributes attributes = Files.readAttributes(folder, BasicFileAttributes.class,
			LinkOption.NOFOLLOW_LINKS);
		Object key = attributes.fileKey();
		if (key == null)
			return attributes.creationTime();
		return key;
	}

	/**
	 * A copy out of the folder of a slot's nested session.
	 */
	@FunctionalInterface
	public interface Copier
	{
		/**
		 * Copies from the folder of a nested session.
		 *
		 * @param session the folder of the nested session
		 * @return the directory that holds the copy, which did not exist before
		 * @throws IOException if the copy cannot be made
		 */
		Path copy(Path session) throws IOException;
	}
}
