package com.holdmyspot.cat.common.optimizer.proposal;

import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.common.FileReplacer;
import com.holdmyspot.cat.common.optimizer.contract.ScenarioFormatException;
import com.holdmyspot.cat.common.optimizer.execution.TunedAssertionCache;
import com.holdmyspot.cat.common.optimizer.execution.TunedAssertionCacheFiles;
import com.holdmyspot.cat.common.optimizer.execution.TuningIdentity;
import com.holdmyspot.cat.common.optimizer.inventory.Sha256;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;

/**
 * Keeps, among the records of one assertion's selection, the tuned-assertion cache that the selection started from, so
 * that a command that resumes the selection starts from that cache again.
 * <p>
 * The project's tuning store grows while a selection runs. A resumed command that started from what the store holds by
 * then would skip steps that the stopped command ran, so it would count its validation attempts, its repairs of an
 * entry's text and its rewrites from zero, and could run sessions that the stopped command did not.
 */
final class SelectionStart
{
	private static final String FILES = "files";
	private final JsonMapper json;
	private final FileReplacer replacer;

	/**
	 * Finds the cache that a selection which has no record yet starts from.
	 */
	@FunctionalInterface
	interface Lookup
	{
		/**
		 * Returns the cache.
		 *
		 * @return empty if the selection starts without a cache
		 * @throws IOException if a cache cannot be read
		 */
		Optional<TunedAssertionCache> find() throws IOException;
	}

	/**
	 * Creates the keeper.
	 *
	 * @param json     the JSON mapper
	 * @param replacer replaces a file with its new version
	 */
	SelectionStart(JsonMapper json, FileReplacer replacer)
	{
		this.json = json;
		this.replacer = replacer;
	}

	/**
	 * Returns the cache that a selection starts from: the one that the records keep for the assertion's tuning identity,
	 * if they keep one and also hold what a session of the selection gave, and otherwise the one that {@code lookup}
	 * finds, which the records then keep.
	 *
	 * @param journal     the directory of the records of the selection's sessions, which may not exist
	 * @param assertionId the assertion's identifier
	 * @param identity    the assertion's current tuning identity
	 * @param lookup      finds the cache of a selection that has no record
	 * @return empty if the selection starts without a cache
	 * @throws IOException if the records cannot be read or written, or {@code lookup} fails
	 */
	Optional<TunedAssertionCache> resolve(Path journal, String assertionId, TuningIdentity identity, Lookup lookup)
		throws IOException
	{
		Path record = journal.resolve("start-" + Sha256.of(identity.toString().getBytes(UTF_8)).hex() + ".json");
		if (Files.isRegularFile(record) && holdsSessions(journal))
			return read(record, assertionId);
		Optional<TunedAssertionCache> start = lookup.find();
		write(record, start);
		return start;
	}

	/**
	 * Indicates whether the records hold what any session of the selection gave: each session is recorded in a directory
	 * below them. Without one, there is nothing to resume, and the selection may start from a cache that another campaign
	 * has tuned since.
	 *
	 * @param journal the directory of the records
	 * @return true if they do
	 * @throws IOException if the directory cannot be listed
	 */
	private static boolean holdsSessions(Path journal) throws IOException
	{
		try (Stream<Path> children = Files.list(journal))
		{
			return children.anyMatch(Files::isDirectory);
		}
	}

	/**
	 * Reads a recorded start.
	 *
	 * @param record      the record's file
	 * @param assertionId the assertion's identifier
	 * @return empty if the selection started without a cache
	 * @throws IOException if the file cannot be read or holds no cache that can be read
	 */
	private Optional<TunedAssertionCache> read(Path record, String assertionId) throws IOException
	{
		JsonNode files = json.readTree(Files.readString(record, UTF_8)).path(FILES);
		if (!files.isObject())
			return Optional.empty();
		Map<String, byte[]> content = new LinkedHashMap<>();
		for (Map.Entry<String, JsonNode> file : files.properties())
			content.put(file.getKey(), file.getValue().asString().getBytes(UTF_8));
		try
		{
			return Optional.of(TunedAssertionCacheFiles.read(json, assertionId, content));
		}
		catch (ScenarioFormatException e)
		{
			throw new IOException(record + " does not follow the format of a tuned-assertion cache: " + e.getMessage(), e);
		}
	}

	/**
	 * Records a start, so that no reader sees a part of the record.
	 *
	 * @param record the record's file
	 * @param start  the cache that the selection starts from, or empty if it starts without one
	 * @throws IOException if the file cannot be written
	 */
	private void write(Path record, Optional<TunedAssertionCache> start) throws IOException
	{
		ObjectNode node = json.createObjectNode();
		if (start.isPresent())
		{
			ObjectNode files = node.putObject(FILES);
			for (Map.Entry<String, byte[]> file : TunedAssertionCacheFiles.write(json, start.get()).entrySet())
				files.put(file.getKey(), new String(file.getValue(), UTF_8));
		}
		Files.createDirectories(record.getParent());
		Path temporary = record.resolveSibling(record.getFileName() + "." + UUID.randomUUID() + ".tmp");
		Files.writeString(temporary, json.writeValueAsString(node), UTF_8);
		replacer.replace(temporary, record);
	}
}
