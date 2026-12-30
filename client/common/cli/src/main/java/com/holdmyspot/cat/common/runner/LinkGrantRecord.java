package com.holdmyspot.cat.common.runner;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static java.nio.file.StandardCopyOption.ATOMIC_MOVE;

import com.holdmyspot.cat.common.optimizer.inventory.Sha256;
import com.holdmyspot.cat.common.runner.policy.RealPaths;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * The record of the link targets that the first launch of a nested session granted the session, which keeps a launch
 * that continues the session from granting what a link leads to that the session's project gained since.
 * <p>
 * The record lies in the nested session's control folder, which the session's commands can neither read nor write. It
 * holds the SHA-256 digest of each target's real path, so that it names no file of the machine.
 */
public final class LinkGrantRecord
{
	private static final String FILE_NAME = "link-targets.json";
	/**
	 * The version of the record's format, the only one that {@link #retainFirstGranted(Path, List)} reads and writes.
	 */
	private static final int FORMAT_VERSION = 1;
	/**
	 * The key of the record's format version.
	 */
	private static final String FORMAT_VERSION_KEY = "format_version";
	/**
	 * The key of the list of the granted targets' digests.
	 */
	private static final String TARGET_DIGESTS_KEY = "target_digests";

	/**
	 * Returns the link targets that a launch of a nested session may grant the session. The first call for a session
	 * records {@code targets}, even when they are empty, and returns them all. Each later call returns only those that
	 * the record holds, and leaves the record as it is.
	 *
	 * @param sessionFolder the nested session's folder
	 * @param targets       the targets that the launch would grant without the record
	 * @return the targets to grant, in the order of {@code targets}
	 * @throws NullPointerException if any argument is null
	 * @throws IOException          if a symbolic link in a path cannot be read, or the record cannot be read or written
	 *                              or is not one that this method writes
	 */
	public static List<Path> retainFirstGranted(Path sessionFolder, List<Path> targets) throws IOException
	{
		requireThat(sessionFolder, "sessionFolder").isNotNull();
		requireThat(targets, "targets").isNotNull();
		Path folder = RealPaths.resolve(sessionFolder.toAbsolutePath().normalize());
		Path record = folder.resolve(NestedSessionManager.CONTROL_DIRECTORY).resolve(FILE_NAME);
		if (Files.notExists(record, NOFOLLOW_LINKS))
		{
			write(record, targets);
			return List.copyOf(targets);
		}

		Set<String> recorded = read(record);
		List<Path> granted = new ArrayList<>();
		for (Path target : targets)
		{
			if (recorded.contains(digest(target)))
				granted.add(target);
		}
		return List.copyOf(granted);
	}

	/**
	 * Returns the digest under which the record holds a target.
	 *
	 * @param target the target
	 * @return the digest of the target's real path, as lowercase hexadecimal digits
	 * @throws IOException if a symbolic link in the path cannot be read
	 */
	private static String digest(Path target) throws IOException
	{
		Path real = RealPaths.resolve(target.toAbsolutePath().normalize());
		return Sha256.of(real.toString().getBytes(StandardCharsets.UTF_8)).hex();
	}

	/**
	 * Creates the record.
	 *
	 * @param record  the record's file
	 * @param targets the targets to record
	 * @throws IOException if a symbolic link in a path cannot be read, or the record cannot be written
	 */
	private static void write(Path record, List<Path> targets) throws IOException
	{
		JsonMapper json = JsonMapper.builder().build();
		ObjectNode content = json.createObjectNode().put(FORMAT_VERSION_KEY, FORMAT_VERSION);
		ArrayNode digests = content.putArray(TARGET_DIGESTS_KEY);
		for (Path target : targets)
			digests.add(digest(target));

		Path folder = Files.createDirectories(record.getParent());
		// A record that a failed write leaves half written would refuse every later launch of the session
		Path temporary = Files.createTempFile(folder, FILE_NAME, ".tmp");
		try
		{
			Files.writeString(temporary, json.writeValueAsString(content));
			Files.move(temporary, record, ATOMIC_MOVE);
		}
		finally
		{
			Files.deleteIfExists(temporary);
		}
	}

	/**
	 * Reads the record.
	 *
	 * @param record the record's file
	 * @return the digests that it holds
	 * @throws IOException if the file cannot be read or is not such a record
	 */
	private static Set<String> read(Path record) throws IOException
	{
		JsonNode content;
		try
		{
			content = JsonMapper.builder().build().readTree(Files.readString(record));
		}
		catch (JacksonException e)
		{
			throw new IOException("The record of granted link targets is not JSON: " + record, e);
		}

		JsonNode version = content.path(FORMAT_VERSION_KEY);
		boolean isRecord = content.size() == 2 && version.isInt() && version.intValue() == FORMAT_VERSION &&
			content.path(TARGET_DIGESTS_KEY).isArray();
		if (!isRecord)
			throw new IOException("The record of granted link targets is malformed or unsupported: " + record);
		Set<String> digests = new LinkedHashSet<>();
		for (JsonNode entry : content.path(TARGET_DIGESTS_KEY))
		{
			if (!entry.isString())
				throw new IOException("The record of granted link targets holds a non-string digest: " + record);
			digests.add(entry.stringValue());
		}
		return digests;
	}

	/**
	 * Prevents construction.
	 */
	private LinkGrantRecord()
	{
	}
}
