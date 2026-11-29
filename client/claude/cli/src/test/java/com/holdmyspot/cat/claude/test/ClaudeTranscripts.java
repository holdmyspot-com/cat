package com.holdmyspot.cat.claude.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Writes the transcript that Claude Code keeps of a session, in the form of Claude Code 2.1.332: the first records
 * name no folder, the first record that names one is an {@code attachment} record whose {@code cwd} is the folder that
 * Claude Code started in, and the {@code cwd} of a later record follows each {@code cd} that the agent runs.
 */
public final class ClaudeTranscripts
{
	/**
	 * Writes a session's transcript below a configuration directory.
	 *
	 * @param configurationDirectory Claude Code's configuration directory
	 * @param sessionId              the session's ID
	 * @param project                the folder that Claude Code started in
	 * @param laterWorkingDirectory  the {@code cwd} of the records that follow the first, after the agent changed folders
	 * @return the transcript
	 * @throws NullPointerException if any argument is null
	 * @throws IOException          if the file cannot be written
	 */
	public static Path write(Path configurationDirectory, String sessionId, Path project, Path laterWorkingDirectory)
		throws IOException
	{
		requireThat(configurationDirectory, "configurationDirectory").isNotNull();
		requireThat(sessionId, "sessionId").isNotNull();
		requireThat(project, "project").isNotNull();
		requireThat(laterWorkingDirectory, "laterWorkingDirectory").isNotNull();
		Path transcript = configurationDirectory.resolve("projects").resolve("-project-folder").
			resolve(sessionId + ".jsonl");
		Files.createDirectories(transcript.getParent());
		Files.writeString(transcript, """
			{"type":"permission-mode","permissionMode":"default","sessionId":"%1$s"}
			{"type":"file-history-snapshot","messageId":"0f7e4c1a-0000-4000-8000-000000000001",\
			"snapshot":{"trackedFileBackups":{}},"isSnapshotUpdate":false}
			{"parentUuid":null,"isSidechain":false,"type":"attachment","attachment":{"type":"hook_success",\
			"hookName":"SessionStart:startup"},"uuid":"0f7e4c1a-0000-4000-8000-000000000002",\
			"timestamp":"2026-11-28T12:00:00.000Z","cwd":%2$s,"sessionId":"%1$s","version":"2.1.332"}
			{"parentUuid":"0f7e4c1a-0000-4000-8000-000000000002","isSidechain":false,"type":"user",\
			"message":{"role":"user","content":"hello"},"uuid":"0f7e4c1a-0000-4000-8000-000000000003",\
			"timestamp":"2026-11-28T12:00:01.000Z","cwd":%2$s,"sessionId":"%1$s","version":"2.1.332"}
			{"parentUuid":"0f7e4c1a-0000-4000-8000-000000000003","isSidechain":false,"type":"assistant",\
			"uuid":"0f7e4c1a-0000-4000-8000-000000000004","timestamp":"2026-11-28T12:00:02.000Z",\
			"cwd":%3$s,"sessionId":"%1$s","version":"2.1.332"}
			""".formatted(sessionId, json(project), json(laterWorkingDirectory)));
		return transcript;
	}

	/**
	 * Returns a path as a JSON string, escaping the separators of a Windows path.
	 *
	 * @param path a path
	 * @return the JSON string, including its quotes
	 */
	private static String json(Path path)
	{
		return "\"" + path.toAbsolutePath().normalize().toString().replace("\\", "\\\\") + "\"";
	}

	/**
	 * Prevents instantiation.
	 */
	private ClaudeTranscripts()
	{
	}
}
