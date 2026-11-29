package com.holdmyspot.cat.codex;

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
 * Reads the folder that Codex started a thread in from the thread's rollout. The rollout's first record is
 * {@code session_meta}, whose payload's {@code cwd} is the thread's starting folder. Codex's SQLite state, whose
 * {@code threads.cwd} a later change of the thread's settings overwrites, is not read.
 */
final class CodexSessionRecord
{
	/**
	 * Finds the folder that the rollout's {@code session_meta} record names.
	 *
	 * @param rollout the thread's rollout
	 * @param json    parses the rollout's records
	 * @return the folder, or empty if the first record is not a {@code session_meta} record that names one, or is
	 *         not JSON
	 * @throws NullPointerException if any argument is null
	 * @throws IOException          if the rollout cannot be read
	 */
	static Optional<Path> projectIn(Path rollout, JsonMapper json) throws IOException
	{
		requireThat(rollout, "rollout").isNotNull();
		requireThat(json, "json").isNotNull();
		try (BufferedReader reader = Files.newBufferedReader(rollout, StandardCharsets.UTF_8))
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
					return Optional.empty();
				}
				JsonNode type = record.get("type");
				if (type == null || !type.isString() || !type.asString().equals("session_meta"))
					return Optional.empty();
				JsonNode payload = record.get("payload");
				JsonNode cwd = null;
				if (payload != null)
					cwd = payload.get("cwd");
				if (cwd == null || !cwd.isString() || cwd.asString().isBlank())
					return Optional.empty();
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
	private CodexSessionRecord()
	{
	}
}
