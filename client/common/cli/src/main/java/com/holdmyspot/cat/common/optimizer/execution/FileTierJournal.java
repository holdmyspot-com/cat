package com.holdmyspot.cat.common.optimizer.execution;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.common.FileReplacer;
import com.holdmyspot.cat.common.optimizer.contract.ProblemTypeCase;
import com.holdmyspot.cat.common.optimizer.inventory.Sha256;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * A journal that keeps each result in its own file of a directory, named by the digest of the journal's fingerprint and
 * the result's key.
 * <p>
 * A file is written once under a temporary name and then replaces the result's file, so a reader never sees a partial
 * result and sessions that end together never share a file. A result that another fingerprint recorded has another
 * file name and is never found.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 */
public final class FileTierJournal implements TierJournal
{
	private static final int FORMAT_VERSION = 1;
	private final JsonMapper json;
	private final FileReplacer replacer;
	private final Path directory;
	private final String fingerprint;

	/**
	 * Creates a journal.
	 *
	 * @param json        the operation-owned JSON mapper
	 * @param replacer    replaces a file with its new version
	 * @param directory   the directory that holds the journal's files, which is created when the journal first records
	 *                    something
	 * @param fingerprint names what the results depend on; a result that another fingerprint recorded is not found
	 * @throws NullPointerException if any argument is null
	 */
	public FileTierJournal(JsonMapper json, FileReplacer replacer, Path directory, String fingerprint)
	{
		requireThat(json, "json").isNotNull();
		requireThat(replacer, "replacer").isNotNull();
		requireThat(directory, "directory").isNotNull();
		requireThat(fingerprint, "fingerprint").isNotNull();
		this.json = json;
		this.replacer = replacer;
		this.directory = directory;
		this.fingerprint = fingerprint;
	}

	@Override
	public Optional<String> answer(String key) throws IOException
	{
		requireThat(key, "key").isNotNull();
		Path file = file(key);
		if (!Files.exists(file))
			return Optional.empty();
		JsonNode node = read(file, key);
		JsonNode answer = node.path("answer");
		if (!answer.isString())
			throw new IOException(file + " is not a journal record of an answer");
		return Optional.of(answer.asString());
	}

	@Override
	public void recordAnswer(String key, String answer) throws IOException
	{
		requireThat(key, "key").isNotNull();
		requireThat(answer, "answer").isNotNull();
		ObjectNode node = json.createObjectNode();
		node.put("format_version", FORMAT_VERSION);
		node.put("key", key);
		node.put("answer", answer);
		write(file(key), node);
	}

	@Override
	public Optional<List<ProblemTypeCase>> cases(String key) throws IOException
	{
		requireThat(key, "key").isNotNull();
		Path file = file(key);
		if (!Files.exists(file))
			return Optional.empty();
		JsonNode node = read(file, key);
		JsonNode array = node.path("cases");
		if (!array.isArray())
			throw new IOException(file + " is not a journal record of cases");
		List<ProblemTypeCase> cases = new ArrayList<>();
		for (JsonNode item : array)
		{
			Map<String, String> input = new TreeMap<>();
			item.path("input").propertyNames().forEach(name -> input.put(name, item.path("input").get(name).asString()));
			cases.add(new ProblemTypeCase(item.path("id").asString(), item.path("correct_answer").asString(), input));
		}
		return Optional.of(cases);
	}

	@Override
	public void recordCases(String key, List<ProblemTypeCase> cases) throws IOException
	{
		requireThat(key, "key").isNotNull();
		requireThat(cases, "cases").isNotNull();
		ObjectNode node = json.createObjectNode();
		node.put("format_version", FORMAT_VERSION);
		node.put("key", key);
		ArrayNode array = node.putArray("cases");
		for (ProblemTypeCase problemTypeCase : cases)
		{
			ObjectNode item = array.addObject();
			item.put("id", problemTypeCase.id());
			item.put("correct_answer", problemTypeCase.correctAnswer());
			ObjectNode input = item.putObject("input");
			new TreeMap<>(problemTypeCase.input()).forEach(input::put);
		}
		write(file(key), node);
	}

	/**
	 * Returns the file of a result.
	 *
	 * @param key the result's key
	 * @return the file, which may not exist
	 */
	private Path file(String key)
	{
		String name = Sha256.of((fingerprint + "\n" + key).getBytes(UTF_8)).hex();
		return directory.resolve(name + ".json");
	}

	/**
	 * Reads a result's record.
	 *
	 * @param file the record's file
	 * @param key  the key that the record must hold
	 * @return the record
	 * @throws IOException if the file cannot be read, is not JSON, or is not a record of this version for the key
	 */
	private JsonNode read(Path file, String key) throws IOException
	{
		JsonNode node;
		try
		{
			node = json.readTree(Files.readString(file, UTF_8));
		}
		catch (JacksonException e)
		{
			throw new IOException(file + " is not a journal record: " + e.getMessage(), e);
		}
		if (node.path("format_version").asInt() != FORMAT_VERSION || !node.path("key").asString("").equals(key))
			throw new IOException(file + " is not a journal record of this version for the key '" + key + "'");
		return node;
	}

	/**
	 * Writes a result's record.
	 *
	 * @param file the record's file
	 * @param node the record
	 * @throws IOException if the file cannot be written
	 */
	private void write(Path file, ObjectNode node) throws IOException
	{
		Files.createDirectories(directory);
		Path temporary = file.resolveSibling(file.getFileName() + "." + UUID.randomUUID() + ".tmp");
		Files.writeString(temporary, json.writerWithDefaultPrettyPrinter().writeValueAsString(node), UTF_8);
		replacer.replace(temporary, file);
	}
}
