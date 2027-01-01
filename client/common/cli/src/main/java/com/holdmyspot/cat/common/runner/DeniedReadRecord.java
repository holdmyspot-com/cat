package com.holdmyspot.cat.common.runner;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.runner.policy.RealPaths;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * What every launch of a nested session so far has denied it reading, so that a resume searches the session's
 * repository only for what the session may have read before.
 * <p>
 * The record starts with the denials of the session's start, and each later launch narrows it to what that launch
 * denies too. A denied folder covers what lies below it, apart from the paths below it that a launch let the session
 * read nonetheless, such as its evidence or a path that the sandbox of the session which asked for the launch allows
 * again. All paths are real paths. A denied file can lie anywhere on the machine, so the record holds absolute paths.
 *
 * @param enforcesReads {@code true} if at every launch the session's commands could not read what the launch denied
 * @param denied        the files and folders that every launch denied the session reading, by its caller's denials,
 *                      by the sandbox of the session that asked for the launch or as login and key files
 * @param absent        the paths that a launch did not deny only because nothing was there, and that every other
 *                      launch denied
 * @param hidden        the files and folders that every launch kept the session from reading: those of {@code denied}
 *                      and those that only CAT's own options name, such as {@code --cat-folder-deny-read}
 * @param readable      the files and folders that CAT let the session read at a launch, also below a folder that it
 *                      denied, such as the session's evidence
 * @param reallowed     the files and folders that the sandbox of the session which asked for a launch allowed again
 *                      below a folder that it denied
 */
record DeniedReadRecord(boolean enforcesReads, Set<Path> denied, Set<Path> absent, Set<Path> hidden,
	Set<Path> readable, Set<Path> reallowed)
{
	/**
	 * A record that covers no path.
	 */
	static final DeniedReadRecord NOTHING = new DeniedReadRecord(false, Set.of(), Set.of(), Set.of(), Set.of(),
		Set.of());
	/**
	 * The version of the record's JSON form.
	 */
	private static final int FORMAT_VERSION = 1;

	/**
	 * Creates a record.
	 *
	 * @param enforcesReads {@code true} if at every launch the session's commands could not read what the launch denied
	 * @param denied        the files and folders that every launch denied the session reading
	 * @param absent        the paths that a launch did not deny only because nothing was there, and that every other
	 *                      launch denied
	 * @param hidden        the files and folders that every launch kept the session from reading
	 * @param readable      the files and folders that CAT let the session read at a launch
	 * @param reallowed     the files and folders that the sandbox of the session which asked for a launch allowed again
	 * @throws NullPointerException if any argument is null or contains null
	 */
	DeniedReadRecord
	{
		requireThat(denied, "denied").isNotNull();
		requireThat(absent, "absent").isNotNull();
		requireThat(hidden, "hidden").isNotNull();
		requireThat(readable, "readable").isNotNull();
		requireThat(reallowed, "reallowed").isNotNull();
		denied = Set.copyOf(denied);
		absent = Set.copyOf(absent);
		hidden = Set.copyOf(hidden);
		readable = Set.copyOf(readable);
		reallowed = Set.copyOf(reallowed);
	}

	/**
	 * Returns the record of one launch.
	 *
	 * @param denied          the files and folders that the launch denies the session reading whether or not anything
	 *                        is there
	 * @param deniedIfPresent the files and folders that the launch denies the session reading only if something is there
	 * @param catDenied       the files and folders that only CAT's own options name and that the launch keeps the session
	 *                        from reading
	 * @param readable        the files and folders that CAT lets the session read
	 * @param reallowed       the files and folders that the asking session's sandbox allows below a folder that it denies
	 * @param enforcesReads   {@code true} if the session's commands cannot read what the launch denies
	 * @return the record
	 * @throws IOException if a symbolic link in a path cannot be read
	 */
	static DeniedReadRecord of(Collection<Path> denied, Collection<Path> deniedIfPresent, Collection<Path> catDenied,
		Collection<Path> readable, Collection<Path> reallowed, boolean enforcesReads) throws IOException
	{
		Set<Path> present = new LinkedHashSet<>();
		for (Path path : denied)
			present.add(resolve(path));
		Set<Path> absent = new LinkedHashSet<>();
		for (Path path : deniedIfPresent)
		{
			Path real = resolve(path);
			if (Files.notExists(real, NOFOLLOW_LINKS))
				absent.add(real);
			else
				present.add(real);
		}
		absent.removeAll(present);
		Set<Path> hidden = new LinkedHashSet<>(present);
		for (Path path : catDenied)
			hidden.add(resolve(path));
		Set<Path> opened = new LinkedHashSet<>();
		for (Path path : readable)
			opened.add(resolve(path));
		Set<Path> allowedAgain = new LinkedHashSet<>();
		for (Path path : reallowed)
			allowedAgain.add(resolve(path));
		return new DeniedReadRecord(enforcesReads, present, absent, hidden, opened, allowedAgain);
	}

	/**
	 * Returns the real path of a path.
	 *
	 * @param path the path
	 * @return the real path
	 * @throws IOException if a symbolic link in the path cannot be read
	 */
	private static Path resolve(Path path) throws IOException
	{
		return RealPaths.resolve(path.toAbsolutePath());
	}

	/**
	 * Reads a record from its JSON form.
	 *
	 * @param text the JSON form
	 * @return the record, or empty if {@code text} is not one that {@link #toJson} returns
	 */
	static Optional<DeniedReadRecord> parse(String text)
	{
		try
		{
			JsonNode content = JsonMapper.builder().build().readTree(text);
			JsonNode version = content.path("format_version");
			JsonNode enforcesReads = content.path("enforces_reads");
			List<JsonNode> lists = Stream.of("paths", "absent_paths", "hidden_paths", "readable_paths", "reallowed_paths").
				map(content::path).toList();
			boolean isRecord = content.size() == 7 && version.isInt() && version.intValue() == FORMAT_VERSION &&
				enforcesReads.isBoolean() && lists.stream().allMatch(DeniedReadRecord::isPathList);
			if (!isRecord)
				return Optional.empty();
			return Optional.of(new DeniedReadRecord(enforcesReads.booleanValue(), toPaths(lists.get(0)),
				toPaths(lists.get(1)), toPaths(lists.get(2)), toPaths(lists.get(3)), toPaths(lists.get(4))));
		}
		catch (JacksonException | InvalidPathException _)
		{
			return Optional.empty();
		}
	}

	/**
	 * Indicates whether a JSON value is a list of strings.
	 *
	 * @param node the value
	 * @return {@code true} if the value is an array that holds only strings
	 */
	private static boolean isPathList(JsonNode node)
	{
		return node.isArray() && node.valueStream().allMatch(JsonNode::isString);
	}

	/**
	 * Returns the paths of a list of strings.
	 *
	 * @param node the list
	 * @return the paths
	 * @throws InvalidPathException if a string is not a path
	 */
	private static Set<Path> toPaths(JsonNode node)
	{
		Set<Path> paths = new LinkedHashSet<>();
		node.valueStream().forEach(entry -> paths.add(Path.of(entry.stringValue())));
		return paths;
	}

	/**
	 * Returns the record's JSON form: an object with a {@code format_version} of {@code 1}, the boolean
	 * {@code enforces_reads} and the arrays {@code paths}, {@code absent_paths}, {@code hidden_paths},
	 * {@code readable_paths} and {@code reallowed_paths}, whose paths are written as the platform writes them.
	 *
	 * @return the JSON form
	 */
	String toJson()
	{
		JsonMapper json = JsonMapper.builder().build();
		ObjectNode content = json.createObjectNode().put("format_version", FORMAT_VERSION).
			put("enforces_reads", enforcesReads);
		addPaths(content.putArray("paths"), denied);
		addPaths(content.putArray("absent_paths"), absent);
		addPaths(content.putArray("hidden_paths"), hidden);
		addPaths(content.putArray("readable_paths"), readable);
		addPaths(content.putArray("reallowed_paths"), reallowed);
		return json.writeValueAsString(content);
	}

	/**
	 * Adds paths to a JSON array.
	 *
	 * @param array the array
	 * @param paths the paths
	 */
	private static void addPaths(ArrayNode array, Set<Path> paths)
	{
		paths.stream().map(Path::toString).sorted().forEach(array::add);
	}

	/**
	 * Returns the record of the launches that this record covers and of one more launch.
	 *
	 * @param launch the record of the other launch
	 * @return the record
	 */
	DeniedReadRecord narrowedBy(DeniedReadRecord launch)
	{
		Set<Path> launchRead = launch.findRead();
		Set<Path> earlierRead = findRead();
		Set<Path> stillDenied = findStillCovered(denied, launch.denied, launchRead);
		Set<Path> stillAbsent = new LinkedHashSet<>();
		for (Path path : absent)
		{
			if (launch.absent.contains(path) || isDenied(path, launch.denied, launchRead))
				stillAbsent.add(path);
		}
		for (Path path : launch.absent)
		{
			if (absent.contains(path) || isDenied(path, denied, earlierRead))
				stillAbsent.add(path);
		}
		stillAbsent.removeAll(stillDenied);
		Set<Path> stillHidden = findStillCovered(hidden, launch.hidden, launchRead);
		Set<Path> opened = new LinkedHashSet<>(readable);
		opened.addAll(launch.readable);
		Set<Path> allowedAgain = new LinkedHashSet<>(reallowed);
		allowedAgain.addAll(launch.reallowed);
		return new DeniedReadRecord(enforcesReads && launch.enforcesReads, stillDenied, stillAbsent, stillHidden, opened,
			allowedAgain);
	}

	/**
	 * Returns the record as a resume goes by it when the sandbox of the session that asks for the resume denies reading
	 * files and folders. What this record says about a path below one of those folders is left out, because the resume's
	 * outcome would otherwise show that session whether the folder holds a file under a name that it chose. Where this
	 * record says that a launch let the session read such a path, the returned record says that a launch let the session
	 * read that denied folder, so that no denial of the folder, or of a folder above it, counts as one that every launch
	 * made. What this record says about a path that the resume lets the session read stays. Which files exist is not
	 * looked at.
	 *
	 * @param deniedFolders the real paths of what the asking session's sandbox denies reading
	 * @param stillReadable the real paths of the files and folders that the resume lets the session read
	 * @return the record
	 */
	DeniedReadRecord ignoringEntriesBelow(Collection<Path> deniedFolders, Collection<Path> stillReadable)
	{
		Set<Path> read = findRead();
		Set<Path> foldersReadInside = deniedFolders.stream().
			filter(folder -> read.stream().anyMatch(open -> isBelowDenial(open, List.of(folder), stillReadable))).
			collect(Collectors.toCollection(LinkedHashSet::new));
		Predicate<Path> isKept = path -> !isBelowDenial(path, deniedFolders, stillReadable);
		Predicate<Path> isStillDenial = isKept.and(path -> !foldersReadInside.contains(path));
		Set<Path> allowedAgain = findMatching(reallowed, isKept);
		allowedAgain.addAll(foldersReadInside);
		return new DeniedReadRecord(enforcesReads, findMatching(denied, isStillDenial),
			findMatching(absent, isStillDenial), findMatching(hidden, isStillDenial), findMatching(readable, isKept),
			allowedAgain);
	}

	/**
	 * Indicates whether a path lies below a folder that the asking session's sandbox denies and is not one that the
	 * resume lets the session read. A resume does not go by the name of such a path, only by what the folder holds.
	 *
	 * @param path          the real path
	 * @param deniedFolders the real paths of what the asking session's sandbox denies reading
	 * @param stillReadable the real paths of the files and folders that the resume lets the session read
	 * @return {@code true} if {@code path} lies below a path of {@code deniedFolders}, is not that path itself, and is
	 *   neither a path of {@code stillReadable} nor inside one
	 */
	static boolean isBelowDenial(Path path, Collection<Path> deniedFolders, Collection<Path> stillReadable)
	{
		return deniedFolders.stream().anyMatch(folder -> isBelow(path, folder)) &&
			!RealPaths.isInsideAny(path, stillReadable);
	}

	/**
	 * Returns the paths of a set that pass a test.
	 *
	 * @param paths the paths
	 * @param test  the test
	 * @return a new, modifiable set
	 */
	private static Set<Path> findMatching(Set<Path> paths, Predicate<Path> test)
	{
		return paths.stream().filter(test).collect(Collectors.toCollection(LinkedHashSet::new));
	}

	/**
	 * Returns what a launch let the session read below a folder that it denied.
	 *
	 * @return the paths of {@link #readable} and {@link #reallowed}
	 */
	private Set<Path> findRead()
	{
		Set<Path> read = new LinkedHashSet<>(readable);
		read.addAll(reallowed);
		return read;
	}

	/**
	 * Returns what both the launches that this record covers and one more launch kept from the session.
	 *
	 * @param earlier       the files and folders that the launches of this record kept from the session
	 * @param later         the files and folders that the other launch kept from the session
	 * @param laterReadable the files and folders that the other launch let the session read
	 * @return the paths of {@code earlier} that the other launch covers, and those of {@code later} that this record's
	 *   launches covered
	 */
	private Set<Path> findStillCovered(Set<Path> earlier, Set<Path> later, Set<Path> laterReadable)
	{
		Set<Path> covered = new LinkedHashSet<>();
		for (Path path : earlier)
		{
			if (isDenied(path, later, laterReadable))
				covered.add(path);
		}
		for (Path path : later)
		{
			if (isDenied(path, earlier, findRead()))
				covered.add(path);
		}
		return covered;
	}

	/**
	 * Indicates whether a search for what a resume denies can leave a path out. It can if every launch so far denied the
	 * session reading the path and everything below it, or if nothing was there at a launch that did not deny it and
	 * nothing is there now. It also can if the resume itself lets the session read the path, inside the path that it
	 * denies.
	 *
	 * @param target        the real path that the resume denies
	 * @param path          the real path, which is {@code target} or lies below it
	 * @param stillReadable the real paths of the files and folders that the resume lets the session read
	 * @return {@code true} if the search can leave {@code path} out
	 */
	boolean isSettled(Path target, Path path, Collection<Path> stillReadable)
	{
		return absent.contains(path) && Files.notExists(path, NOFOLLOW_LINKS) ||
			isCovered(denied, target, path, stillReadable);
	}

	/**
	 * Indicates whether a search for what only CAT's options deny can leave a path out, because every launch so far kept
	 * the session from reading the path and everything below it, or the resume itself lets the session read the path,
	 * inside the path that it denies.
	 *
	 * @param target        the real path that the resume denies
	 * @param path          the real path, which is {@code target} or lies below it
	 * @param stillReadable the real paths of the files and folders that the resume lets the session read
	 * @return {@code true} if the search can leave {@code path} out
	 */
	boolean isHidden(Path target, Path path, Collection<Path> stillReadable)
	{
		return isCovered(hidden, target, path, stillReadable);
	}

	/**
	 * Indicates whether folders that every launch denied cover a path and everything below it.
	 *
	 * @param folders       the files and folders that every launch denied the session reading
	 * @param target        the real path that the resume denies
	 * @param path          the real path, which is {@code target} or lies below it
	 * @param stillReadable the real paths of the files and folders that the resume lets the session read
	 * @return {@code true} if they cover it, or the resume lets the session read {@code path} inside {@code target}
	 */
	private boolean isCovered(Set<Path> folders, Path target, Path path, Collection<Path> stillReadable)
	{
		// What the resume opens inside the path that it denies stays open, so what an earlier launch let the session read
		// there needs no search either
		List<Path> openInside = stillReadable.stream().filter(open -> isBelow(open, target)).toList();
		if (RealPaths.isInsideAny(path, openInside))
			return true;
		List<Path> opened = findRead().stream().filter(open -> !RealPaths.isInsideAny(open, openInside)).toList();
		return isDenied(path, folders, opened) && opened.stream().noneMatch(open -> isBelow(open, path));
	}

	/**
	 * Indicates whether denied folders cover a path.
	 *
	 * @param path   the real path
	 * @param denied the real paths of the denied files and folders
	 * @param opened the real paths that the session reads also below a denied folder
	 * @return {@code true} if {@code path} is or lies below a path of {@code denied}, and no path of {@code opened} below
	 *   that one holds {@code path}
	 */
	private static boolean isDenied(Path path, Collection<Path> denied, Collection<Path> opened)
	{
		return denied.stream().anyMatch(folder -> path.startsWith(folder) &&
			opened.stream().noneMatch(open -> isBelow(open, folder) && path.startsWith(open)));
	}

	/**
	 * Indicates whether a path lies below a folder.
	 *
	 * @param path   the path
	 * @param folder the folder
	 * @return {@code true} if {@code path} lies below {@code folder} and is not {@code folder} itself
	 */
	private static boolean isBelow(Path path, Path folder)
	{
		return path.startsWith(folder) && !path.equals(folder);
	}
}
