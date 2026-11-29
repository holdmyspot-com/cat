package com.holdmyspot.cat.claude;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.Optional;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Reads the folder that Claude Code started a session in from the session's transcript. Claude Code's transcript is a
 * file of JSON records, one per line. The first records, such as the permission mode, name no folder; the first record
 * that has a top-level string {@code cwd} names the folder that the session started in, and the {@code cwd} of every
 * later record follows the agent's {@code cd} commands.
 */
final class ClaudeSessionRecord
{
	/**
	 * Finds the folder that the first record with a {@code cwd} names.
	 *
	 * @param transcript the session's transcript
	 * @param json       parses the transcript's records
	 * @return the folder, or empty if no record names one before a record that is not JSON
	 * @throws NullPointerException if any argument is null
	 * @throws IOException          if the transcript cannot be read
	 */
	static Optional<Path> projectIn(Path transcript, JsonMapper json) throws IOException
	{
		requireThat(transcript, "transcript").isNotNull();
		requireThat(json, "json").isNotNull();
		try (BufferedReader reader = Files.newBufferedReader(transcript, StandardCharsets.UTF_8))
		{
			for (String line = reader.readLine(); line != null; line = reader.readLine())
			{
				if (line.isBlank())
					continue;
				JsonNode record;
				try
				{
					record = json.readTree(line);
				}
				catch (JacksonException _)
				{
					// A record that is not JSON ends the search: the session's folder is not named before it
					return Optional.empty();
				}
				JsonNode cwd = record.get("cwd");
				if (cwd == null || !cwd.isString() || cwd.asString().isBlank())
					continue;
				try
				{
					return Optional.of(Path.of(cwd.asString()));
				}
				catch (InvalidPathException _)
				{
					return Optional.empty();
				}
			}
		}
		return Optional.empty();
	}

	/**
	 * Prevents instantiation.
	 */
	private ClaudeSessionRecord()
	{
	}
}
