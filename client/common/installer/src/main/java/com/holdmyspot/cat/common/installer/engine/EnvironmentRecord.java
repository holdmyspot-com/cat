package com.holdmyspot.cat.common.installer.engine;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

import com.holdmyspot.cat.common.BoundedInput;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Optional;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * The environment that a harness home is installed for: the folders that the entries which the installer maintains in
 * the harness's configuration name. The record is a JSON object that maps each environment variable that selects such
 * a folder to the absolute folder. The folders are the datum that the record keeps, so the record holds them as the
 * installer saw them and not relative to anything.
 */
public final class EnvironmentRecord
{
	/**
	 * The largest supported record.
	 */
	private static final int MAXIMUM_BYTES = 1024 * 1024;
	private static final JsonMapper MAPPER = JsonMapper.builder().build();

	/**
	 * Prevents construction.
	 */
	private EnvironmentRecord()
	{
	}

	/**
	 * Reads a record.
	 *
	 * @param file the record
	 * @return the recorded folders by the variable that selects each, or empty when the record does not exist, as
	 * 	when an earlier release installed the harness home
	 * @throws NullPointerException if {@code file} is null
	 * @throws IOException          if the record is a link, cannot be read or is malformed
	 */
	public static Optional<Map<String, Path>> read(Path file) throws IOException
	{
		requireThat(file, "file").isNotNull();
		StateFiles.requireNoLinks(file);
		if (!Files.exists(file, NOFOLLOW_LINKS))
			return Optional.empty();
		String text = BoundedInput.readUtf8(file, MAXIMUM_BYTES, "The environment record");
		JsonNode root;
		try
		{
			root = MAPPER.readTree(text);
		}
		catch (JacksonException e)
		{
			throw new IOException("The environment record is not valid JSON: " + file, e);
		}
		if (root == null || !root.isObject())
			throw new IOException("The environment record must contain a JSON object: " + file);
		Map<String, Path> folders = new LinkedHashMap<>();
		for (Entry<String, JsonNode> property : root.properties())
		{
			if (!property.getValue().isString())
				throw new IOException("The environment record's " + property.getKey() + " must be a string: " + file);
			Path folder;
			try
			{
				folder = Path.of(property.getValue().stringValue());
			}
			catch (InvalidPathException e)
			{
				throw new IOException("The environment record's " + property.getKey() + " is not a path: " + file, e);
			}
			if (!folder.isAbsolute())
				throw new IOException("The environment record's " + property.getKey() + " must be absolute: " + file);
			folders.put(property.getKey(), folder);
		}
		return Optional.of(folders);
	}

	/**
	 * Writes a record, unless it already holds the same folders.
	 *
	 * @param file    the record
	 * @param folders the folders by the variable that selects each
	 * @throws NullPointerException if any of the arguments are null
	 * @throws IOException          if the record cannot be read or written
	 */
	public static void write(Path file, Map<String, Path> folders) throws IOException
	{
		requireThat(folders, "folders").isNotNull();
		if (read(file).filter(recorded -> recorded.equals(folders)).isPresent())
			return;
		ObjectNode root = MAPPER.createObjectNode();
		for (Entry<String, Path> folder : folders.entrySet())
			root.put(folder.getKey(), folder.getValue().toString());
		StateFiles.write(file, (MAPPER.writeValueAsString(root) + "\n").getBytes(UTF_8));
	}
}
