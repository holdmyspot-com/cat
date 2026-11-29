package com.holdmyspot.cat.common.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.SessionHarness;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Writes the record that a test harness keeps of a session, which names the session's project.
 */
public final class SessionRecords
{
	/**
	 * Writes the first transcript location of a harness for a session, below a configuration directory.
	 *
	 * @param harness                the harness that keeps the record
	 * @param configurationDirectory the harness's configuration directory
	 * @param sessionId              the session's ID
	 * @param project                the project that the record names
	 * @return the record's file
	 * @throws NullPointerException if any argument is null
	 * @throws IOException          if the file cannot be written
	 */
	public static Path write(SessionHarness harness, Path configurationDirectory, String sessionId, Path project)
		throws IOException
	{
		requireThat(harness, "harness").isNotNull();
		requireThat(configurationDirectory, "configurationDirectory").isNotNull();
		requireThat(sessionId, "sessionId").isNotNull();
		requireThat(project, "project").isNotNull();
		String location = harness.transcripts().getFirst().replace(SessionHarness.SESSION_ID, sessionId).
			replace("**", "2026/11/28").replace("*", "project-folder");
		Path record = configurationDirectory.resolve(location);
		Files.createDirectories(record.getParent());
		Files.writeString(record, project.toAbsolutePath().normalize() + "\n{\"type\":\"user\"}\n");
		return record;
	}

	/**
	 * Prevents instantiation.
	 */
	private SessionRecords()
	{
	}
}
