package com.holdmyspot.cat.common;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * What {@link WriteProbeCommand} found in one folder. The command prints one result as one line of JSON, which
 * {@link #parse(JsonMapper, String)} reads back.
 */
public sealed interface WriteProbeResult
{
	/**
	 * Returns the folder that was tested, as an absolute path.
	 *
	 * @return the folder
	 */
	String folder();

	/**
	 * The command created a file in the folder, so the folder is writable.
	 *
	 * @param folder  the folder that was tested, as an absolute path
	 * @param name    the name of the file that was created
	 * @param deleted {@code true} if the command deleted the file again
	 */
	record Created(String folder, String name, boolean deleted) implements WriteProbeResult
	{
		/**
		 * Creates a result.
		 *
		 * @param folder  the folder that was tested, as an absolute path
		 * @param name    the name of the file that was created
		 * @param deleted {@code true} if the command deleted the file again
		 * @throws NullPointerException if {@code folder} or {@code name} are null
		 */
		public Created
		{
			requireThat(folder, "folder").isNotNull();
			requireThat(name, "name").isNotNull();
		}
	}

	/**
	 * The operating system refused to create a file in the folder.
	 *
	 * @param folder the folder that was tested, as an absolute path
	 * @param reason the operating system's reason
	 */
	record Refused(String folder, String reason) implements WriteProbeResult
	{
		/**
		 * Creates a result.
		 *
		 * @param folder the folder that was tested, as an absolute path
		 * @param reason the operating system's reason
		 * @throws NullPointerException if {@code folder} or {@code reason} are null
		 */
		public Refused
		{
			requireThat(folder, "folder").isNotNull();
			requireThat(reason, "reason").isNotNull();
		}
	}

	/**
	 * Returns the result as one line of JSON.
	 *
	 * @param json the JSON mapper
	 * @return the line, without a line terminator
	 * @throws NullPointerException if {@code json} is null
	 */
	default String toLine(JsonMapper json)
	{
		requireThat(json, "json").isNotNull();
		ObjectNode node = json.createObjectNode();
		node.put("folder", folder());
		switch (this)
		{
			case Created created ->
			{
				node.put("result", "created");
				node.put("name", created.name());
				node.put("deleted", created.deleted());
			}
			case Refused refused ->
			{
				node.put("result", "refused");
				node.put("reason", refused.reason());
			}
		}
		return json.writeValueAsString(node);
	}

	/**
	 * Reads the results that the command printed.
	 *
	 * @param json   the JSON mapper
	 * @param output the command's standard output
	 * @return the results, in the order that the command printed them
	 * @throws NullPointerException if any argument is null
	 * @throws IOException          if a line is not a result
	 */
	static List<WriteProbeResult> parse(JsonMapper json, String output) throws IOException
	{
		requireThat(json, "json").isNotNull();
		requireThat(output, "output").isNotNull();
		List<WriteProbeResult> results = new ArrayList<>();
		for (String line : output.lines().toList())
		{
			if (line.isBlank())
				continue;
			JsonNode node;
			try
			{
				node = json.readTree(line);
			}
			catch (JacksonException e)
			{
				throw new IOException("Not a write-probe result: " + line, e);
			}
			results.add(parse(node, line));
		}
		return results;
	}

	/**
	 * Reads one result.
	 *
	 * @param node the line's JSON
	 * @param line the line, for the message of an error
	 * @return the result
	 * @throws IOException if the line is not a result
	 */
	private static WriteProbeResult parse(JsonNode node, String line) throws IOException
	{
		String folder = node.path("folder").asString(null);
		String result = node.path("result").asString(null);
		if (folder == null)
			throw new IOException("Not a write-probe result: " + line);
		if ("created".equals(result))
		{
			String name = node.path("name").asString(null);
			JsonNode deleted = node.path("deleted");
			if (name == null || !deleted.isBoolean())
				throw new IOException("Not a write-probe result: " + line);
			return new Created(folder, name, deleted.asBoolean());
		}
		if ("refused".equals(result))
		{
			String reason = node.path("reason").asString(null);
			if (reason == null)
				throw new IOException("Not a write-probe result: " + line);
			return new Refused(folder, reason);
		}
		throw new IOException("Not a write-probe result: " + line);
	}
}
