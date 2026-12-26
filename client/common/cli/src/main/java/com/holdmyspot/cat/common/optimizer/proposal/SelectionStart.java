package com.holdmyspot.cat.common.optimizer.proposal;

import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.common.FileReplacer;
import com.holdmyspot.cat.common.optimizer.contract.ScenarioFormatException;
import com.holdmyspot.cat.common.optimizer.execution.CacheEntry;
import com.holdmyspot.cat.common.optimizer.execution.TunedAssertionCache;
import com.holdmyspot.cat.common.optimizer.execution.TunedAssertionCacheFiles;
import com.holdmyspot.cat.common.optimizer.execution.TuningIdentity;
import com.holdmyspot.cat.common.optimizer.inventory.Sha256;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Keeps, among the records of one assertion's selection, the tuned-assertion cache that the selection started from and
 * the pairs that it tried, so that a command that resumes the selection starts from that cache again for those pairs.
 * <p>
 * The project's tuning store grows while a selection runs. A resumed command that started from what the store holds by
 * then would skip steps that the stopped command ran, so it would count its validation attempts, its repairs of an
 * entry's text and its rewrites from zero, and could run sessions that the stopped command did not. A pair that the
 * stopped command never tried has no such steps, so its entry is the one that the project holds now.
 * <p>
 * The record is kept for one tuning identity, and a command resumes from it only once a session of the selection
 * completed under that identity.
 */
final class SelectionStart
{
	private static final String FILES = "files";
	private static final String USED = "used";
	private static final String TRIED = "tried";
	private final JsonMapper json;
	private final FileReplacer replacer;
	private final Path record;
	private final String assertionId;
	private final TuningIdentity identity;
	/**
	 * Guards {@code tried}, {@code used} and the writes of the record.
	 */
	private final Object lock = new Object();
	private final Set<CacheEntry.Pair> tried = new LinkedHashSet<>();
	private Optional<TunedAssertionCache> start = Optional.empty();
	private boolean used;
	private boolean resumed;

	/**
	 * Finds the cache that the project holds now for the assertion.
	 */
	@FunctionalInterface
	interface Lookup
	{
		/**
		 * Returns the cache.
		 *
		 * @return empty if there is none
		 * @throws IOException if a cache cannot be read
		 */
		Optional<TunedAssertionCache> find() throws IOException;
	}

	/**
	 * Creates the keeper of one selection's start.
	 *
	 * @param json        the JSON mapper
	 * @param replacer    replaces a file with its new version
	 * @param journal     the directory of the records of the selection's sessions, which may not exist
	 * @param assertionId the assertion's identifier
	 * @param identity    the assertion's current tuning identity
	 */
	SelectionStart(JsonMapper json, FileReplacer replacer, Path journal, String assertionId, TuningIdentity identity)
	{
		this.json = json;
		this.replacer = replacer;
		this.record = journal.resolve("start-" + Sha256.of(identity.toString().getBytes(UTF_8)).hex() + ".json");
		this.assertionId = assertionId;
		this.identity = identity;
	}

	/**
	 * Returns the cache that the selection starts from, and records it. A selection that resumes a stopped one takes the
	 * recorded trials, the recorded entry of each pair that the stopped one tried, and the entry that {@code lookup}
	 * finds for each other pair. Every other selection takes what {@code lookup} finds.
	 * <p>
	 * The selection calls this once, before any of its sessions.
	 *
	 * @param lookup finds the cache that the project holds now
	 * @return empty if the selection starts without a cache
	 * @throws IOException if the record cannot be read or written, or {@code lookup} fails
	 */
	Optional<TunedAssertionCache> resolve(Lookup lookup) throws IOException
	{
		Optional<TunedAssertionCache> recorded = Optional.empty();
		if (Files.isRegularFile(record))
		{
			JsonNode node = json.readTree(Files.readString(record, UTF_8));
			if (node.path(USED).asBoolean())
			{
				resumed = true;
				used = true;
				for (JsonNode pair : node.path(TRIED))
				{
					tried.add(new CacheEntry.Pair(pair.get(0).asString(), pair.get(1).asString(), pair.get(2).asString()));
				}
				recorded = cache(node);
			}
		}
		if (resumed)
			start = resumedFrom(recorded, lookup.find());
		else
			start = lookup.find();
		write();
		return start;
	}

	/**
	 * Indicates whether the selection resumes a stopped one, as {@link #resolve(Lookup)} found.
	 *
	 * @return {@code true} if it does
	 */
	boolean resumed()
	{
		return resumed;
	}

	/**
	 * Records the pairs that the selection has tried. This method and {@link #used()} may overlap calls of each other.
	 *
	 * @param pairs the pairs
	 * @throws IOException if the record cannot be written
	 */
	void tried(Set<CacheEntry.Pair> pairs) throws IOException
	{
		synchronized (lock)
		{
			if (tried.addAll(pairs))
				write();
		}
	}

	/**
	 * Records that a session of the selection completed, from which on a later command resumes the selection. This method
	 * and {@link #tried(Set)} may overlap calls of each other.
	 *
	 * @throws IOException if the record cannot be written
	 */
	void used() throws IOException
	{
		synchronized (lock)
		{
			if (used)
				return;
			used = true;
			write();
		}
	}

	/**
	 * Returns the cache that a resumed selection starts from.
	 *
	 * @param recorded what the stopped selection started from
	 * @param current  what the project holds now
	 * @return empty if neither gives the selection a trial or an entry
	 */
	private Optional<TunedAssertionCache> resumedFrom(Optional<TunedAssertionCache> recorded,
		Optional<TunedAssertionCache> current)
	{
		// A cache of another identity gives a selection nothing, and its content must not pass for the current identity's
		Optional<TunedAssertionCache> before = recorded.filter(cache -> cache.identity().equals(identity));
		List<CacheEntry> entries = new ArrayList<>();
		before.ifPresent(cache -> cache.entries().stream().filter(entry -> tried.contains(entry.pair())).
			forEach(entries::add));
		current.filter(cache -> cache.identity().equals(identity)).ifPresent(cache -> cache.entries().stream().
			filter(entry -> !tried.contains(entry.pair())).forEach(entries::add));
		if (before.isEmpty() && entries.isEmpty())
			return Optional.empty();
		return Optional.of(new TunedAssertionCache(assertionId, identity,
			before.map(TunedAssertionCache::trials).orElse(List.of()), entries));
	}

	/**
	 * Returns the cache that a record holds.
	 *
	 * @param node the record
	 * @return empty if the selection started without a cache
	 * @throws IOException if the record holds no cache that can be read
	 */
	private Optional<TunedAssertionCache> cache(JsonNode node) throws IOException
	{
		JsonNode files = node.path(FILES);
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
	 * Writes the record, so that no reader sees a part of it.
	 *
	 * @throws IOException if the file cannot be written
	 */
	private void write() throws IOException
	{
		ObjectNode node = json.createObjectNode();
		node.put(USED, used);
		ArrayNode pairs = node.putArray(TRIED);
		for (CacheEntry.Pair pair : tried)
			pairs.addArray().add(pair.harness()).add(pair.model()).add(pair.effort());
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
