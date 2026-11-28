package com.holdmyspot.cat.common.runner.login;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.io.IOException;
import java.net.ConnectException;
import java.net.StandardProtocolFamily;
import java.net.UnixDomainSocketAddress;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.channels.SocketChannel;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.UserPrincipal;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Removes the login folders that servers that have ended left behind. A server that runs holds an exclusive lock on the
 * lock file in its folder, which the operating system releases when the process ends however it ends, so a folder whose
 * lock the sweep can acquire belongs to a server that has ended. The socket alone cannot tell, because a connection is
 * also refused while a live server has created its folder and not yet bound the socket.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 */
public final class LoginFolderSweep
{
	/**
	 * How old a lock file must be before the sweep takes a lock that it acquires as proof that its server has ended: a
	 * server creates its lock file and then locks it, and the sweep must not remove the folder in between.
	 */
	private static final Duration LOCK_FILE_GRACE = Duration.ofMinutes(1);
	/**
	 * How old a folder without a lock file must be before the sweep considers removing it: a server of an earlier
	 * version leaves no lock file, and a server that is creating its folder has none yet.
	 */
	private static final Duration UNMARKED_GRACE = Duration.ofDays(1);
	/**
	 * The names of the folders that login services create: the prefix and the digits that the folder's creation adds.
	 */
	private static final Pattern FOLDER_NAME = Pattern.compile(CodexLoginService.FOLDER_PREFIX + "[0-9]+");

	/**
	 * What the sweep found of a folder that is named like a login service's.
	 */
	public enum Outcome
	{
		/**
		 * The folder's lock was free and its lock file older than the grace period: its server has ended, and the sweep
		 * removed it.
		 */
		REMOVED_ENDED,
		/**
		 * The folder has no lock file, is older than a day and its socket does not exist or refuses connections, so the
		 * sweep removed it.
		 */
		REMOVED_UNMARKED,
		/**
		 * A server that runs holds the folder, and the sweep kept it.
		 */
		LIVE,
		/**
		 * The folder is too young to tell whether its server runs, and the sweep kept it.
		 */
		TOO_NEW,
		/**
		 * Another user owns the folder, and the sweep left it alone.
		 */
		NOT_OURS,
		/**
		 * The name is a link or a file, and the sweep left it alone.
		 */
		NOT_A_FOLDER,
		/**
		 * The sweep could not read the folder or remove its parts, and kept it.
		 */
		UNREADABLE
	}

	/**
	 * What the sweep found of one folder.
	 *
	 * @param folder  the folder
	 * @param outcome the outcome
	 * @param detail  what the outcome rests on
	 */
	public record Result(Path folder, Outcome outcome, String detail)
	{
	}

	/**
	 * Prevents instantiation.
	 */
	private LoginFolderSweep()
	{
	}

	/**
	 * Sweeps the login folders in some folders. A folder that does not exist is skipped. The sweep never follows a link
	 * and removes nothing but a folder's socket, its lock file and the folder.
	 *
	 * @param parents the folders that may hold login folders
	 * @param self    the user whose folders the sweep may remove
	 * @param now     the time that ages the folders
	 * @return what the sweep found of each folder, in the order that it examined them
	 * @throws NullPointerException if any of the arguments are null
	 */
	public static List<Result> sweep(List<Path> parents, UserPrincipal self, Instant now)
	{
		requireThat(parents, "parents").isNotNull();
		requireThat(self, "self").isNotNull();
		requireThat(now, "now").isNotNull();
		List<Result> results = new ArrayList<>();
		Set<Path> seen = new LinkedHashSet<>();
		for (Path parent : parents)
		{
			if (!Files.isDirectory(parent))
				continue;
			List<Path> folders = new ArrayList<>();
			try (DirectoryStream<Path> entries = Files.newDirectoryStream(parent))
			{
				for (Path entry : entries)
				{
					if (FOLDER_NAME.matcher(entry.getFileName().toString()).matches())
						folders.add(entry);
				}
			}
			catch (IOException e)
			{
				results.add(new Result(parent, Outcome.UNREADABLE, "Cannot list the folder: " + e));
				continue;
			}
			folders.sort(null);
			for (Path folder : folders)
			{
				if (seen.add(folder.toAbsolutePath().normalize()))
					results.add(inspect(folder, self, now));
			}
		}
		return results;
	}

	/**
	 * Decides what to do with a folder.
	 *
	 * @param folder the folder
	 * @param self   the user whose folders the sweep may remove
	 * @param now    the time that ages the folder
	 * @return what the sweep found
	 */
	private static Result inspect(Path folder, UserPrincipal self, Instant now)
	{
		try
		{
			BasicFileAttributes attributes = Files.readAttributes(folder, BasicFileAttributes.class,
				LinkOption.NOFOLLOW_LINKS);
			if (!attributes.isDirectory())
				return new Result(folder, Outcome.NOT_A_FOLDER, "It is a link or a file, not a folder");
			UserPrincipal owner = Files.getOwner(folder, LinkOption.NOFOLLOW_LINKS);
			if (!owner.equals(self))
				return new Result(folder, Outcome.NOT_OURS, "It belongs to " + owner.getName());
			if (LoginFolderLock.isHeldByThisProcess(folder.toRealPath()))
				return new Result(folder, Outcome.LIVE, "A service in this process holds its lock");
			Path lockFile = folder.resolve(LoginFolderLock.NAME);
			if (!Files.exists(lockFile, LinkOption.NOFOLLOW_LINKS))
				return inspectUnmarked(folder, attributes, now);
			return inspectLocked(folder, lockFile, now);
		}
		catch (IOException e)
		{
			return new Result(folder, Outcome.UNREADABLE, "Cannot read or remove it: " + e);
		}
	}

	/**
	 * Decides what to do with a folder that has a lock file.
	 *
	 * @param folder   the folder
	 * @param lockFile the lock file
	 * @param now      the time that ages the lock file
	 * @return what the sweep found
	 * @throws IOException if the lock file or the folder cannot be read
	 */
	private static Result inspectLocked(Path folder, Path lockFile, Instant now) throws IOException
	{
		BasicFileAttributes lockAttributes = Files.readAttributes(lockFile, BasicFileAttributes.class,
			LinkOption.NOFOLLOW_LINKS);
		if (!lockAttributes.isRegularFile())
			return new Result(folder, Outcome.UNREADABLE, "Its lock file is a link or not a file");
		try (FileChannel channel = FileChannel.open(lockFile, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS);
			FileLock lock = tryLock(channel))
		{
			if (lock == null)
				return new Result(folder, Outcome.LIVE, "A running process holds its lock");
			Instant created = lockAttributes.lastModifiedTime().toInstant();
			if (created.plus(LOCK_FILE_GRACE).isAfter(now))
			{
				return new Result(folder, Outcome.TOO_NEW,
					"Its lock file is younger than " + LOCK_FILE_GRACE.toMinutes() + " minute, so its server may " +
					"be starting");
			}
			Result refusal = unexpectedEntries(folder);
			if (refusal != null)
				return refusal;
			// The lock is held while the files go, so that no sweep of another server removes them at once
			Files.deleteIfExists(folder.resolve(CodexLoginService.SOCKET_NAME));
			Files.deleteIfExists(lockFile);
		}
		Files.delete(folder);
		return new Result(folder, Outcome.REMOVED_ENDED, "Nothing held its lock");
	}

	/**
	 * Tries to lock a lock file.
	 *
	 * @param channel the lock file's channel
	 * @return the lock, or {@code null} if a process holds it, which may be this one
	 * @throws IOException if the file cannot be locked
	 */
	private static FileLock tryLock(FileChannel channel) throws IOException
	{
		try
		{
			return channel.tryLock();
		}
		catch (OverlappingFileLockException _)
		{
			return null;
		}
	}

	/**
	 * Decides what to do with a folder that has no lock file.
	 *
	 * @param folder     the folder
	 * @param attributes the folder's attributes
	 * @param now        the time that ages the folder
	 * @return what the sweep found
	 * @throws IOException if the folder cannot be read or removed
	 */
	private static Result inspectUnmarked(Path folder, BasicFileAttributes attributes, Instant now)
		throws IOException
	{
		if (attributes.lastModifiedTime().toInstant().plus(UNMARKED_GRACE).isAfter(now))
		{
			return new Result(folder, Outcome.TOO_NEW,
				"It has no lock file and is younger than a day, so its server may be starting or may be an earlier " +
				"version");
		}
		Path socket = folder.resolve(CodexLoginService.SOCKET_NAME);
		if (Files.exists(socket, LinkOption.NOFOLLOW_LINKS))
		{
			try (SocketChannel channel = SocketChannel.open(StandardProtocolFamily.UNIX))
			{
				channel.connect(UnixDomainSocketAddress.of(socket));
				return new Result(folder, Outcome.LIVE, "Its socket accepts connections");
			}
			catch (ConnectException _)
			{
				// Nothing listens on the socket
			}
		}
		Result refusal = unexpectedEntries(folder);
		if (refusal != null)
			return refusal;
		Files.deleteIfExists(socket);
		Files.delete(folder);
		return new Result(folder, Outcome.REMOVED_UNMARKED, "It has no lock file, is older than a day, and nothing " +
			"listens on its socket");
	}

	/**
	 * Returns the refusal to remove a folder that holds an entry that no server creates.
	 *
	 * @param folder the folder
	 * @return the refusal, or {@code null} if the folder holds only a socket and a lock file
	 * @throws IOException if the folder cannot be listed
	 */
	private static Result unexpectedEntries(Path folder) throws IOException
	{
		try (DirectoryStream<Path> entries = Files.newDirectoryStream(folder))
		{
			for (Path entry : entries)
			{
				String name = entry.getFileName().toString();
				if (!name.equals(CodexLoginService.SOCKET_NAME) && !name.equals(LoginFolderLock.NAME))
				{
					return new Result(folder, Outcome.UNREADABLE,
						"It holds " + name + ", which a login service does not create, so none of it is removed");
				}
			}
		}
		catch (NoSuchFileException _)
		{
			return new Result(folder, Outcome.UNREADABLE, "It ended while the sweep read it");
		}
		return null;
	}
}
