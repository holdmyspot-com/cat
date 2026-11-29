package com.holdmyspot.cat.claude.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.claude.ClaudeSessionHarness;
import com.holdmyspot.cat.common.SessionProject;
import com.holdmyspot.cat.common.SessionRecordException;
import com.holdmyspot.cat.common.TemporaryDirectories;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.testng.annotations.Test;
import tools.jackson.databind.json.JsonMapper;

/**
 * Pins the form of Claude Code's transcript, the record from which CAT takes a Claude Code session's project folder.
 */
public final class ClaudeSessionRecordTest
{
	private static final String SESSION_ID = "ff46b68a-55dd-4224-89aa-065d419b8827";
	private static final JsonMapper JSON = JsonMapper.builder().build();

	/**
	 * Creates the test fixture.
	 */
	public ClaudeSessionRecordTest()
	{
	}

	/**
	 * Verifies that the project is the {@code cwd} of the first record that names one, skipping the leading records that
	 * name none, and not the {@code cwd} of the later records, which follows the agent's {@code cd} commands.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void projectIsTheFirstRecordedWorkingDirectory() throws IOException
	{
		// Requirement: R-W13
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path configuration = cleanup.add(Files.createTempDirectory("claude-configuration-"));
			Path project = cleanup.add(Files.createTempDirectory("claude-project-"));
			Path module = Files.createDirectories(project.resolve("client/common/cli"));
			Path transcript = ClaudeTranscripts.write(configuration, SESSION_ID, project, module);

			SessionProject found = SessionProject.resolve(ClaudeSessionHarness.HARNESS, SESSION_ID, configuration, JSON);

			requireThat(found.project(), "project").isEqualTo(project.toAbsolutePath().normalize());
			requireThat(found.transcript(), "transcript").isEqualTo(transcript.toAbsolutePath().normalize());
		}
	}

	/**
	 * Verifies that a transcript whose records name no folder is refused, naming the session and the transcript.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void refusesTranscriptWithoutWorkingDirectory() throws IOException
	{
		// Requirement: R-W13
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path configuration = cleanup.add(Files.createTempDirectory("claude-configuration-"));
			Path transcript = configuration.resolve("projects/-project-folder/" + SESSION_ID + ".jsonl");
			Files.createDirectories(transcript.getParent());
			Files.writeString(transcript, "{\"type\":\"permission-mode\",\"permissionMode\":\"default\"}\n");
			try
			{
				SessionProject.resolve(ClaudeSessionHarness.HARNESS, SESSION_ID, configuration, JSON);
				throw new AssertionError("Accepted a transcript that names no folder");
			}
			catch (SessionRecordException e)
			{
				requireThat(e.getMessage(), "message").contains(SESSION_ID).contains(transcript.toString());
			}
		}
	}

	/**
	 * Verifies that a transcript whose first {@code cwd} is not an absolute path is refused.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test(expectedExceptions = SessionRecordException.class)
	public void refusesRelativeWorkingDirectory() throws IOException
	{
		// Requirement: R-W13
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path configuration = cleanup.add(Files.createTempDirectory("claude-configuration-"));
			Path transcript = configuration.resolve("projects/-project-folder/" + SESSION_ID + ".jsonl");
			Files.createDirectories(transcript.getParent());
			Files.writeString(transcript, "{\"type\":\"user\",\"cwd\":\"relative/project\"}\n");
			SessionProject.resolve(ClaudeSessionHarness.HARNESS, SESSION_ID, configuration, JSON);
		}
	}
}
