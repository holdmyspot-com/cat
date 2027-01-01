package com.holdmyspot.cat.common.runner;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static java.nio.file.StandardOpenOption.CREATE;
import static java.nio.file.StandardOpenOption.READ;
import static java.nio.file.StandardOpenOption.WRITE;

import com.holdmyspot.cat.common.ExclusiveFileLock;
import com.holdmyspot.cat.common.FileLocks;
import com.holdmyspot.cat.common.FileReplacer;
import com.holdmyspot.cat.common.LockFileOpener;
import com.holdmyspot.cat.common.Pause;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.PortableFiles;
import com.holdmyspot.cat.common.Waiting;
import com.holdmyspot.cat.common.installation.CapacityLocks;
import com.holdmyspot.cat.common.secrets.HarnessCapacityAccess;
import com.holdmyspot.cat.common.secrets.HarnessCapacityAccess.HoldReplacement;
import com.holdmyspot.cat.common.secrets.HarnessCapacitySecrets;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.channels.Channels;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.SeekableByteChannel;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Bounds how many harness sessions run at once, across every CAT process that shares one lock directory, and holds
 * every new session of the harness after the provider rejects or refuses a request.
 * <p>
 * Each permit is an exclusive lock on one of {@code maximum} slot files, so the operating system releases a permit when
 * its process dies. Instances that use the same files draw from the same slots, even inside one JVM, and no instance
 * opens a slot file whose permit this JVM holds, because closing that file would release the permit's lock for other
 * processes (see {@link ExclusiveFileLock}).
 * <p>
 * The slot files and the hold files lie directly in the pool's directory. The pools that {@link #forHome} creates share
 * one directory, and each starts the names of its files with its harness name and a hyphen. No operation follows a
 * symbolic link at one of these files: it fails with an {@code IOException} that names the link.
 * <p>
 * The hold lives in {@code hold.json} beside the slot files, so every instance of the pool honours it: no
 * permit is granted until the hold ends. A rate-limit rejection with a future reset time holds until that time. A
 * rejection without one, or a refusal, holds for the next hold length: 1 minute, doubling with each rejection or
 * refusal that follows the end of a hold, up to 30 minutes. A rejection or refusal while a hold lasts changes neither
 * the hold nor the next length, and a turn that completes resets the next length to 1 minute. Updates are atomic and
 * serialized by {@code hold.lock}, and no update moves the end of a hold earlier. A {@code hold.json} larger than
 * 64 KiB is malformed. An unlimited pool has no hold.
 */
public final class HarnessCapacity
{
	static
	{
		HarnessCapacitySecrets.setHarnessCapacityAccess(new HarnessCapacityAccess()
		{
			@Override
			public HarnessCapacity of(FileLocks fileLocks, Path lockDirectory, int maximum, Pause pause, Clock clock,
				LockFileOpener opener)
			{
				return HarnessCapacity.of(fileLocks, lockDirectory, maximum, pause, clock, opener);
			}

			@Override
			public HarnessCapacity of(FileLocks fileLocks, Path lockDirectory, int maximum, Pause pause, Clock clock,
				Supplier<UUID> holdNames, HoldReplacement holdReplacement)
			{
				return HarnessCapacity.of(fileLocks, lockDirectory, "", maximum, pause, clock, CREATING_OPENER,
					holdNames, holdReplacement);
			}

			@Override
			public HarnessCapacity of(FileLocks fileLocks, Path lockDirectory, int maximum, Pause pause, Clock clock,
				HoldReplacement holdReplacement)
			{
				return HarnessCapacity.of(fileLocks, lockDirectory, "", maximum, pause, clock, CREATING_OPENER,
					holdReplacement);
			}
		});
	}

	/**
	 * The highest number of harness sessions that CAT may run at once.
	 */
	public static final int MAXIMUM_CONCURRENCY = 16;
	private static final Duration RETRY_INTERVAL = Duration.ofMillis(100);
	/**
	 * The longest hold.
	 */
	private static final Duration LONGEST_HOLD = Duration.ofMinutes(30);
	/**
	 * The number of doubled holds after which every hold lasts {@link #LONGEST_HOLD}.
	 */
	private static final int LONGEST_BACKOFFS = 6;
	private static final String HOLD_FILE = "hold.json";
	private static final String HOLD_LOCK = "hold.lock";
	private static final int HOLD_FORMAT_VERSION = 1;
	/**
	 * The size of the largest hold file that a pool reads. A hold file holds one small object, so a larger file is not
	 * one that CAT wrote.
	 */
	private static final int MAXIMUM_HOLD_FILE_BYTES = 64 * 1024;
	private static final Set<String> HOLD_FIELDS = Set.of("format_version", "ends_at", "backoffs");
	private static final JsonMapper JSON = JsonMapper.builder().build();
	private static final Permit UNLIMITED_PERMIT = () ->
	{
	};
	/**
	 * Opens the slot and hold lock files, creating them if needed and refusing a symbolic link.
	 */
	private static final LockFileOpener CREATING_OPENER = HarnessCapacity::openLockFile;
	private final FileLocks fileLocks;
	private final Path lockDirectory;
	/**
	 * What starts the name of each of the pool's files, which tells them apart from the files of other pools in the same
	 * directory. It is empty for a pool that has its directory to itself.
	 */
	private final String filePrefix;
	private final int maximum;
	private final Pause pause;
	private final Clock clock;
	private final LockFileOpener opener;
	/**
	 * Supplies the UUID in the name of each temporary hold file, or {@code null} for an unlimited pool.
	 */
	private final Supplier<UUID> holdNames;
	/**
	 * Moves each temporary hold file over the hold file, or {@code null} for an unlimited pool.
	 */
	private final HoldReplacement holdReplacement;

	/**
	 * Creates a capacity pool backed by lock files.
	 *
	 * @param fileLocks       the process-owned lock coordinator, or {@code null} for an unlimited pool
	 * @param lockDirectory   the directory that holds the slot files, or {@code null} for an unlimited pool
	 * @param filePrefix      what starts the name of each of the pool's files
	 * @param maximum         the number of slots
	 * @param pause           the wait between attempts to acquire a slot
	 * @param clock           the clock that decides whether a hold lasts
	 * @param opener          opens the slot and hold lock files
	 * @param holdNames       supplies the UUID in the name of each temporary hold file, or {@code null} for an unlimited
	 *   pool
	 * @param holdReplacement moves each temporary hold file over the hold file, or {@code null} for an unlimited pool
	 */
	private HarnessCapacity(FileLocks fileLocks, Path lockDirectory, String filePrefix, int maximum, Pause pause,
		Clock clock, LockFileOpener opener, Supplier<UUID> holdNames, HoldReplacement holdReplacement)
	{
		this.fileLocks = fileLocks;
		this.lockDirectory = lockDirectory;
		this.filePrefix = filePrefix;
		this.maximum = maximum;
		this.pause = pause;
		this.clock = clock;
		this.opener = opener;
		this.holdNames = holdNames;
		this.holdReplacement = holdReplacement;
	}

	/**
	 * Creates a capacity pool whose slots are files in a directory.
	 *
	 * @param fileLocks the process-owned lock coordinator
	 * @param lockDirectory the directory that holds the slot files. It is created on first use.
	 * @param maximum the number of permits that may be held at once, from 1 to {@link #MAXIMUM_CONCURRENCY}
	 * @param pause the wait that {@link #acquire()} performs between attempts, and that a replacement of the hold file
	 *   performs while Windows refuses it
	 * @param clock the clock that decides whether a hold lasts
	 * @return the pool
	 * @throws NullPointerException if any argument is null
	 * @throws IllegalArgumentException if {@code maximum} is out of range
	 */
	public static HarnessCapacity of(FileLocks fileLocks, Path lockDirectory, int maximum, Pause pause, Clock clock)
	{
		return of(fileLocks, lockDirectory, maximum, pause, clock, CREATING_OPENER);
	}

	/**
	 * Creates a capacity pool whose slots are files in a directory, opening its lock files through a given opener.
	 *
	 * @param fileLocks the process-owned lock coordinator
	 * @param lockDirectory the directory that holds the slot files. It is created on first use.
	 * @param maximum the number of permits that may be held at once, from 1 to {@link #MAXIMUM_CONCURRENCY}
	 * @param pause the wait that {@link #acquire()} performs between attempts, and that a replacement of the hold file
	 *   performs while Windows refuses it
	 * @param clock the clock that decides whether a hold lasts
	 * @param opener opens the slot and hold lock files, creating them if needed
	 * @return the pool
	 * @throws NullPointerException if any argument is null
	 * @throws IllegalArgumentException if {@code maximum} is out of range
	 */
	static HarnessCapacity of(FileLocks fileLocks, Path lockDirectory, int maximum, Pause pause, Clock clock,
		LockFileOpener opener)
	{
		return of(fileLocks, lockDirectory, "", maximum, pause, clock, opener);
	}

	/**
	 * Creates a capacity pool whose files are in a directory that other pools may share.
	 *
	 * @param fileLocks the process-owned lock coordinator
	 * @param lockDirectory the directory that holds the pool's files. It is created on first use.
	 * @param filePrefix what starts the name of each of the pool's files
	 * @param maximum the number of permits that may be held at once, from 1 to {@link #MAXIMUM_CONCURRENCY}
	 * @param pause the wait that {@link #acquire()} performs between attempts, and that a replacement of the hold file
	 *   performs while Windows refuses it
	 * @param clock the clock that decides whether a hold lasts
	 * @param opener opens the slot and hold lock files, creating them if needed
	 * @return the pool
	 * @throws NullPointerException if any argument is null
	 * @throws IllegalArgumentException if {@code maximum} is out of range
	 */
	private static HarnessCapacity of(FileLocks fileLocks, Path lockDirectory, String filePrefix, int maximum,
		Pause pause, Clock clock, LockFileOpener opener)
	{
		return of(fileLocks, lockDirectory, filePrefix, maximum, pause, clock, opener,
			new FileReplacer(Platform.current(), pause, clock)::replace);
	}

	/**
	 * Creates a capacity pool whose files are in a directory that other pools may share, replacing its hold file as
	 * given.
	 *
	 * @param fileLocks       the process-owned lock coordinator
	 * @param lockDirectory   the directory that holds the pool's files. It is created on first use.
	 * @param filePrefix      what starts the name of each of the pool's files
	 * @param maximum         the number of permits that may be held at once, from 1 to {@link #MAXIMUM_CONCURRENCY}
	 * @param pause           the wait that {@link #acquire()} performs between attempts
	 * @param clock           the clock that decides whether a hold lasts
	 * @param opener          opens the slot and hold lock files, creating them if needed
	 * @param holdReplacement moves each temporary hold file over the hold file
	 * @return the pool
	 * @throws NullPointerException     if any argument is null
	 * @throws IllegalArgumentException if {@code maximum} is out of range
	 */
	private static HarnessCapacity of(FileLocks fileLocks, Path lockDirectory, String filePrefix, int maximum,
		Pause pause, Clock clock, LockFileOpener opener, HoldReplacement holdReplacement)
	{
		return of(fileLocks, lockDirectory, filePrefix, maximum, pause, clock, opener, UUID::randomUUID,
			holdReplacement);
	}

	/**
	 * Creates a capacity pool whose files are in a directory that other pools may share, naming and replacing its hold
	 * files as given.
	 *
	 * @param fileLocks       the process-owned lock coordinator
	 * @param lockDirectory   the directory that holds the pool's files. It is created on first use.
	 * @param filePrefix      what starts the name of each of the pool's files
	 * @param maximum         the number of permits that may be held at once, from 1 to {@link #MAXIMUM_CONCURRENCY}
	 * @param pause           the wait that {@link #acquire()} performs between attempts
	 * @param clock           the clock that decides whether a hold lasts
	 * @param opener          opens the slot and hold lock files, creating them if needed
	 * @param holdNames       supplies the UUID in the name of each temporary hold file
	 * @param holdReplacement moves each temporary hold file over the hold file
	 * @return the pool
	 * @throws NullPointerException     if any argument is null
	 * @throws IllegalArgumentException if {@code maximum} is out of range
	 */
	private static HarnessCapacity of(FileLocks fileLocks, Path lockDirectory, String filePrefix, int maximum,
		Pause pause, Clock clock, LockFileOpener opener, Supplier<UUID> holdNames, HoldReplacement holdReplacement)
	{
		requireThat(fileLocks, "fileLocks").isNotNull();
		requireThat(lockDirectory, "lockDirectory").isNotNull();
		requireThat(maximum, "maximum").isBetween(1, MAXIMUM_CONCURRENCY + 1);
		requireThat(pause, "pause").isNotNull();
		requireThat(clock, "clock").isNotNull();
		requireThat(opener, "opener").isNotNull();
		requireThat(holdNames, "holdNames").isNotNull();
		requireThat(holdReplacement, "holdReplacement").isNotNull();
		return new HarnessCapacity(fileLocks, lockDirectory.toAbsolutePath().normalize(), filePrefix, maximum, pause,
			clock, opener, holdNames, holdReplacement);
	}

	/**
	 * Creates a pool that grants every request immediately and uses no files.
	 *
	 * @return the pool
	 */
	public static HarnessCapacity unlimited()
	{
		return new HarnessCapacity(null, null, "", MAXIMUM_CONCURRENCY, () ->
		{
			throw new AssertionError("An unlimited pool never waits");
		}, Clock.systemUTC(), CREATING_OPENER, null, null);
	}

	/**
	 * Creates the capacity pool that every CAT process shares for one harness.
	 * <p>
	 * The pool's files lie directly in {@link CapacityLocks#root(Path) the capacity lock folder}, and their names start
	 * with the harness name and a hyphen, so sessions of different harnesses do not compete for permits.
	 * {@link #acquire()} retries every 100 milliseconds, and the system clock decides whether a hold lasts.
	 *
	 * @param fileLocks the process-owned lock coordinator
	 * @param home the user's home directory
	 * @param harness the harness name, which starts the name of each of the pool's files
	 * @param maximum the number of permits that may be held at once, from 1 to {@link #MAXIMUM_CONCURRENCY}
	 * @param waiting how the pool waits between attempts
	 * @return the pool
	 * @throws NullPointerException if any argument is null
	 * @throws IllegalArgumentException if {@code harness} is blank or {@code maximum} is out of range
	 */
	public static HarnessCapacity forHome(FileLocks fileLocks, Path home, String harness, int maximum, Waiting waiting)
	{
		requireThat(fileLocks, "fileLocks").isNotNull();
		requireThat(home, "home").isNotNull();
		requireThat(harness, "harness").isNotBlank();
		requireThat(waiting, "waiting").isNotNull();
		return of(fileLocks, CapacityLocks.root(home), harness + "-", maximum, waiting.every(RETRY_INTERVAL),
			Clock.systemUTC(), CREATING_OPENER);
	}

	/**
	 * Takes a permit, waiting through the pause until no hold lasts and a slot is free.
	 *
	 * @return the permit. Close it to release the slot.
	 * @throws IOException if the hold file cannot be read or is malformed, a slot file cannot be locked, one of these
	 *   files is a symbolic link, or the pause fails
	 */
	public Permit acquire() throws IOException
	{
		while (true)
		{
			Optional<Permit> permit = tryAcquire();
			if (permit.isPresent())
				return permit.get();
			pause.pause();
		}
	}

	/**
	 * Takes a permit, waiting through the pause until no hold lasts and a slot is free, but no longer than a limit.
	 *
	 * @param limit the longest wait
	 * @return the permit. Close it to release the slot.
	 * @throws NullPointerException if {@code limit} is null
	 * @throws HarnessCapacityWaitExpiredException if the clock passed the limit without a free slot
	 * @throws IOException if the hold file cannot be read or is malformed, a slot file cannot be locked, one of these
	 *   files is a symbolic link, or the pause fails
	 */
	public Permit acquire(Duration limit) throws IOException
	{
		requireThat(limit, "limit").isNotNull();
		Instant deadline = clock.instant().plus(limit);
		while (true)
		{
			Optional<Permit> permit = tryAcquire();
			if (permit.isPresent())
				return permit.get();
			if (!clock.instant().isBefore(deadline))
			{
				throw new HarnessCapacityWaitExpiredException("No harness capacity became free within " +
					limit.toSeconds() + " seconds");
			}
			pause.pause();
		}
	}

	/**
	 * Takes a permit if one is free and no hold lasts, without waiting.
	 *
	 * @return the permit, or empty if a hold lasts or every slot is held. Close the permit to release the slot.
	 * @throws IOException if the hold file cannot be read or is malformed, a slot file cannot be locked, or one of these
	 *   files is a symbolic link
	 */
	public Optional<Permit> tryAcquire() throws IOException
	{
		if (lockDirectory == null)
			return Optional.of(UNLIMITED_PERMIT);
		if (clock.instant().isBefore(readHold().endsAt()))
			return Optional.empty();
		Files.createDirectories(lockDirectory);
		for (int slot = 0; slot < maximum; ++slot)
		{
			Optional<ExclusiveFileLock> lock = fileLocks.tryLock(capacityFile("slot-" + slot + ".lock"), opener);
			if (lock.isPresent())
				return Optional.of(lock.get()::close);
		}
		return Optional.empty();
	}

	/**
	 * Returns the harness's hold, which may already have ended.
	 *
	 * @return the hold, or {@link Hold#NONE} if none was recorded or the pool is unlimited
	 * @throws IOException if the hold file cannot be read, is malformed or is a symbolic link
	 */
	public Hold hold() throws IOException
	{
		if (lockDirectory == null)
			return Hold.NONE;
		return readHold();
	}

	/**
	 * Records that the provider rejected a request because of a rate limit.
	 *
	 * @param resetsAt when the provider accepts requests again, or {@code null} if it did not say
	 * @return the hold after the rejection, or {@link Hold#NONE} if the pool is unlimited
	 * @throws IOException if the hold file cannot be read, locked or written, is malformed, or it or its lock file is a
	 *   symbolic link
	 */
	public Hold reject(Instant resetsAt) throws IOException
	{
		if (lockDirectory == null)
			return Hold.NONE;
		synchronized (holdMonitor())
		{
			try (FileChannel channel = opener.open(capacityFile(HOLD_LOCK));
				FileLock _ = channel.lock())
			{
				Hold current = readHold();
				Instant now = clock.instant();
				Hold next;
				if (resetsAt != null && resetsAt.isAfter(now))
				{
					if (!resetsAt.isAfter(current.endsAt()))
						return current;
					next = new Hold(resetsAt, current.backoffs());
				}
				else
					next = current.extendedAt(now);
				if (!next.equals(current))
					writeHold(next);
				return next;
			}
		}
	}

	/**
	 * Records that the provider refused a request with HTTP status 403.
	 *
	 * @return the hold after the refusal, and whether the refusal followed the end of a 30-minute hold. An unlimited
	 *   pool returns {@link Hold#NONE} and {@code false}.
	 * @throws IOException if the hold file cannot be read, locked or written, is malformed, or it or its lock file is a
	 *   symbolic link
	 */
	public Refusal refuse() throws IOException
	{
		if (lockDirectory == null)
			return new Refusal(Hold.NONE, false);
		synchronized (holdMonitor())
		{
			try (FileChannel channel = opener.open(capacityFile(HOLD_LOCK));
				FileLock _ = channel.lock())
			{
				Hold current = readHold();
				Instant now = clock.instant();
				boolean afterLongestHold = !now.isBefore(current.endsAt()) && current.backoffs() >= LONGEST_BACKOFFS;
				Hold next = current.extendedAt(now);
				if (!next.equals(current))
					writeHold(next);
				return new Refusal(next, afterLongestHold);
			}
		}
	}

	/**
	 * Records that a turn completed, which resets the next hold length to 1 minute without ending a hold that lasts.
	 *
	 * @throws IOException if the hold file cannot be read, locked or written, is malformed, or it or its lock file is a
	 *   symbolic link
	 */
	public void completeTurn() throws IOException
	{
		if (lockDirectory == null || readHold().backoffs() == 0)
			return;
		synchronized (holdMonitor())
		{
			try (FileChannel channel = opener.open(capacityFile(HOLD_LOCK));
				FileLock _ = channel.lock())
			{
				Hold current = readHold();
				if (current.backoffs() != 0)
					writeHold(new Hold(current.endsAt(), 0));
			}
		}
	}

	/**
	 * Returns the object that serializes this directory's hold updates inside this JVM, creating the directory.
	 *
	 * @return the monitor that every instance over the same directory shares, whatever path it was given
	 * @throws IOException if the directory cannot be created or resolved
	 */
	private Object holdMonitor() throws IOException
	{
		Files.createDirectories(lockDirectory);
		return fileLocks.monitor(capacityFile(HOLD_LOCK));
	}

	/**
	 * Returns the path of one of the pool's files.
	 *
	 * @param name the file's name without the pool's prefix
	 * @return the file
	 */
	private Path capacityFile(String name)
	{
		return lockDirectory.resolve(filePrefix + name);
	}

	/**
	 * Opens a lock file for writing, creating it if needed.
	 *
	 * @param file the lock file
	 * @return the open channel, which the caller owns
	 * @throws IOException if the file cannot be opened or is a symbolic link
	 */
	private static FileChannel openLockFile(Path file) throws IOException
	{
		try
		{
			return FileChannel.open(file, CREATE, WRITE, NOFOLLOW_LINKS);
		}
		catch (IOException e)
		{
			throw openFailure(file, e);
		}
	}

	/**
	 * Opens the hold file for reading.
	 *
	 * @param file the hold file
	 * @return the open channel, which the caller owns
	 * @throws java.nio.file.NoSuchFileException if the file does not exist
	 * @throws IOException if the file cannot be opened or is a symbolic link
	 */
	private static SeekableByteChannel openHoldFile(Path file) throws IOException
	{
		try
		{
			return Files.newByteChannel(file, READ, NOFOLLOW_LINKS);
		}
		catch (IOException e)
		{
			throw openFailure(file, e);
		}
	}

	/**
	 * Returns the failure to report for a file that could not be opened without following a link.
	 *
	 * @param file the file
	 * @param failure why the file could not be opened
	 * @return a refusal that names the file if it is a symbolic link, and {@code failure} otherwise
	 */
	private static IOException openFailure(Path file, IOException failure)
	{
		if (Files.isSymbolicLink(file))
		{
			return new IOException("The harness capacity file " + file + " is a symbolic link, which CAT does not " +
				"follow. Delete the link.", failure);
		}
		return failure;
	}

	/**
	 * Reads the hold file.
	 *
	 * @return the recorded hold, or {@link Hold#NONE} if the file does not exist
	 * @throws IOException if the file cannot be read, does not match its format or is a symbolic link
	 */
	private Hold readHold() throws IOException
	{
		Path file = capacityFile(HOLD_FILE);
		byte[] content;
		try (SeekableByteChannel channel = openHoldFile(file))
		{
			if (channel.size() > MAXIMUM_HOLD_FILE_BYTES)
				throw malformedHold(file, "it is larger than " + MAXIMUM_HOLD_FILE_BYTES + " bytes", null);
			// The limit also applies to the read, because the file can grow after its size was checked
			content = Channels.newInputStream(channel).readNBytes(MAXIMUM_HOLD_FILE_BYTES);
		}
		catch (NoSuchFileException _)
		{
			return Hold.NONE;
		}
		JsonNode root;
		try
		{
			root = JSON.readTree(content);
		}
		catch (JacksonException e)
		{
			throw malformedHold(file, "it is not JSON", e);
		}
		if (root == null || !root.isObject())
			throw malformedHold(file, "it is not a JSON object", null);
		Set<String> unknown = new HashSet<>(root.propertyNames());
		unknown.removeAll(HOLD_FIELDS);
		if (!unknown.isEmpty())
			throw malformedHold(file, "it has unknown fields " + unknown, null);
		JsonNode version = root.path("format_version");
		if (!version.isInt() || version.asInt() != HOLD_FORMAT_VERSION)
			throw malformedHold(file, "format_version is " + version + " instead of " + HOLD_FORMAT_VERSION, null);
		JsonNode endsAt = root.path("ends_at");
		if (!endsAt.isString())
			throw malformedHold(file, "ends_at is not an ISO-8601 instant", null);
		Instant end;
		try
		{
			end = Instant.parse(endsAt.asString());
		}
		catch (DateTimeParseException e)
		{
			throw malformedHold(file, "ends_at is not an ISO-8601 instant", e);
		}
		JsonNode backoffs = root.path("backoffs");
		if (!backoffs.isInt() || backoffs.asInt() < 0 || backoffs.asInt() > LONGEST_BACKOFFS)
			throw malformedHold(file, "backoffs is not an integer from 0 to " + LONGEST_BACKOFFS, null);
		return new Hold(end, backoffs.asInt());
	}

	/**
	 * Returns the exception that reports a malformed hold file.
	 *
	 * @param file the hold file
	 * @param problem how the file departs from its format
	 * @param cause the parsing failure, or {@code null}
	 * @return the exception
	 */
	private static IOException malformedHold(Path file, String problem, Exception cause)
	{
		return new IOException("The harness hold file " + file + " is malformed: " + problem + ". Delete the file to " +
			"clear the hold.", cause);
	}

	/**
	 * Replaces the hold file atomically. The caller holds the hold lock.
	 *
	 * @param hold the hold to record
	 * @throws IOException if the file cannot be written
	 */
	private void writeHold(Hold hold) throws IOException
	{
		ObjectNode root = JSON.createObjectNode();
		root.put("format_version", HOLD_FORMAT_VERSION);
		root.put("ends_at", hold.endsAt().toString());
		root.put("backoffs", hold.backoffs());
		Path file = capacityFile(HOLD_FILE);
		// A sandboxed command can write this directory, so the content goes only into a file that this call creates,
		// under a name that cannot be planted in advance
		Path temporary = capacityFile("hold-" + holdNames.get() + ".tmp");
		try
		{
			try (OutputStream output = PortableFiles.createNew(temporary))
			{
				output.write(JSON.writeValueAsBytes(root));
			}
			holdReplacement.replace(temporary, file);
		}
		catch (IOException e)
		{
			Files.deleteIfExists(temporary);
			throw e;
		}
	}

	/**
	 * A hold on a harness's new sessions.
	 *
	 * @param endsAt when the hold ends; it lasts while the current time is before this instant
	 * @param backoffs the number of doubled holds since the last completed turn, from 0 to 6. The next hold without
	 *   a reset time lasts 2<sup>{@code backoffs}</sup> minutes, up to 30 minutes.
	 */
	public record Hold(Instant endsAt, int backoffs)
	{
		/**
		 * No hold.
		 */
		public static final Hold NONE = new Hold(Instant.EPOCH, 0);

		/**
		 * Creates a hold.
		 *
		 * @param endsAt when the hold ends; it lasts while the current time is before this instant
		 * @param backoffs the number of doubled holds since the last completed turn, from 0 to 6
		 * @throws NullPointerException if {@code endsAt} is null
		 * @throws IllegalArgumentException if {@code backoffs} is out of range
		 */
		public Hold
		{
			requireThat(endsAt, "endsAt").isNotNull();
			requireThat(backoffs, "backoffs").isBetween(0, true, LONGEST_BACKOFFS, true);
		}

		/**
		 * Returns the hold after a rejection without a reset time, or a refusal.
		 *
		 * @param now the current time
		 * @return this hold if it lasts at {@code now}; otherwise a hold that starts at {@code now} and lasts the next
		 *   hold length
		 */
		private Hold extendedAt(Instant now)
		{
			if (now.isBefore(endsAt))
				return this;
			Duration length = Duration.ofMinutes(1L << backoffs);
			if (length.compareTo(LONGEST_HOLD) > 0)
				length = LONGEST_HOLD;
			return new Hold(now.plus(length), Math.min(backoffs + 1, LONGEST_BACKOFFS));
		}
	}

	/**
	 * The outcome of a refusal.
	 *
	 * @param hold the hold after the refusal
	 * @param afterLongestHold {@code true} if the refusal followed the end of a 30-minute hold
	 */
	public record Refusal(Hold hold, boolean afterLongestHold)
	{
		/**
		 * Creates the outcome of a refusal.
		 *
		 * @param hold the hold after the refusal
		 * @param afterLongestHold {@code true} if the refusal followed the end of a 30-minute hold
		 * @throws NullPointerException if {@code hold} is null
		 */
		public Refusal
		{
			requireThat(hold, "hold").isNotNull();
		}
	}

	/**
	 * Holds one unit of capacity until it is closed.
	 */
	@FunctionalInterface
	public interface Permit extends AutoCloseable
	{
		/**
		 * Releases the capacity. Closing a permit again has no effect.
		 *
		 * @throws IOException if the slot cannot be released
		 */
		@Override
		void close() throws IOException;
	}
}
