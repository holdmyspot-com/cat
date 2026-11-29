package com.holdmyspot.cat.codex.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Writes the rollout that Codex keeps of a thread: the first record is {@code session_meta}, whose payload names the
 * thread's starting folder in {@code cwd}, and the later records, such as a {@code turn_context}, name the folder that
 * each turn ran in.
 */
public final class CodexRollouts
{
	/**
	 * Writes the rollout of a thread in the form of Codex 0.172, whose {@code session_meta} names the session in
	 * {@code session_id} and the thread in {@code id}, which differ for a subagent's thread.
	 *
	 * @param codexHome             Codex's home directory
	 * @param threadId              the thread's ID
	 * @param sessionId             the ID of the session that the thread belongs to
	 * @param project               the folder that the thread started in
	 * @param laterWorkingDirectory the folder that a later turn ran in
	 * @return the rollout
	 * @throws NullPointerException if any argument is null
	 * @throws IOException          if the file cannot be written
	 */
	public static Path write(Path codexHome, String threadId, String sessionId, Path project,
		Path laterWorkingDirectory) throws IOException
	{
		requireThat(codexHome, "codexHome").isNotNull();
		requireThat(threadId, "threadId").isNotNull();
		requireThat(sessionId, "sessionId").isNotNull();
		requireThat(project, "project").isNotNull();
		requireThat(laterWorkingDirectory, "laterWorkingDirectory").isNotNull();
		Path rollout = rolloutFile(codexHome.resolve("sessions/2026/11/28"), threadId);
		Files.writeString(rollout, """
			{"timestamp":"2026-11-28T12:00:00.000Z","type":"session_meta","payload":{"session_id":"%1$s","id":"%2$s",\
			"timestamp":"2026-11-28T12:00:00.000Z","cwd":%3$s,"originator":"codex_exec","cli_version":"0.172.0",\
			"source":"exec"}}
			{"timestamp":"2026-11-28T12:00:01.000Z","type":"turn_context","payload":{"turn_id":"t1","cwd":%4$s}}
			""".formatted(sessionId, threadId, json(project), json(laterWorkingDirectory)));
		return rollout;
	}

	/**
	 * Writes the rollout of a thread in the form of Codex 0.141, whose {@code session_meta} names the thread in
	 * {@code id} only.
	 *
	 * @param codexHome the Codex home directory
	 * @param threadId  the thread's ID
	 * @param project   the folder that the thread started in
	 * @return the rollout
	 * @throws NullPointerException if any argument is null
	 * @throws IOException          if the file cannot be written
	 */
	public static Path writeOlder(Path codexHome, String threadId, Path project) throws IOException
	{
		requireThat(codexHome, "codexHome").isNotNull();
		requireThat(threadId, "threadId").isNotNull();
		requireThat(project, "project").isNotNull();
		Path rollout = rolloutFile(codexHome.resolve("sessions/2026/11/28"), threadId);
		Files.writeString(rollout, """
			{"timestamp":"2026-11-28T12:00:00.000Z","type":"session_meta","payload":{"id":"%1$s",\
			"timestamp":"2026-11-28T12:00:00.000Z","cwd":%2$s,"originator":"codex_exec","cli_version":"0.141.0"}}
			""".formatted(threadId, json(project)));
		return rollout;
	}

	/**
	 * Returns a rollout's file, creating its folder.
	 *
	 * @param folder   the folder
	 * @param threadId the thread's ID
	 * @return the file
	 * @throws IOException if the folder cannot be created
	 */
	private static Path rolloutFile(Path folder, String threadId) throws IOException
	{
		Files.createDirectories(folder);
		return folder.resolve("rollout-2026-11-28T12-00-00-" + threadId + ".jsonl");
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
	private CodexRollouts()
	{
	}
}
