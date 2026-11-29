package com.holdmyspot.cat.codex.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.codex.CodexSessionHarness;
import com.holdmyspot.cat.common.SessionProject;
import com.holdmyspot.cat.common.SessionRecordException;
import com.holdmyspot.cat.common.TemporaryDirectories;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.testng.annotations.Test;
import tools.jackson.databind.json.JsonMapper;

/**
 * Pins the form of Codex's rollout, the record from which CAT takes a Codex thread's project folder.
 */
public final class CodexSessionRecordTest
{
	private static final String THREAD_ID = "019a1b2c-3d4e-7f80-9a1b-2c3d4e5f6a7b";
	private static final String SESSION_ID = "019a1b2c-0000-7f80-9a1b-2c3d4e5f6a7b";
	private static final JsonMapper JSON = JsonMapper.builder().build();

	/**
	 * Creates the test fixture.
	 */
	public CodexSessionRecordTest()
	{
	}

	/**
	 * Verifies that the project is the {@code cwd} of the rollout's {@code session_meta} record, which is the folder
	 * that the thread started in, and not the folder that a later turn ran in, for the rollout of Codex 0.172 and the
	 * older rollout of Codex 0.141.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void projectIsTheFolderTheThreadStartedIn() throws IOException
	{
		// Requirement: R-W13
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path codexHome = cleanup.add(Files.createTempDirectory("codex-home-"));
			Path project = cleanup.add(Files.createTempDirectory("codex-project-"));
			Path module = Files.createDirectories(project.resolve("client/common/cli"));
			Path rollout = CodexRollouts.write(codexHome, THREAD_ID, SESSION_ID, project, module);

			SessionProject found = SessionProject.resolve(CodexSessionHarness.HARNESS, THREAD_ID, codexHome, JSON);

			requireThat(found.project(), "project").isEqualTo(project.toAbsolutePath().normalize());
			requireThat(found.transcript(), "transcript").isEqualTo(rollout.toAbsolutePath().normalize());

			Path older = cleanup.add(Files.createTempDirectory("codex-older-home-"));
			CodexRollouts.writeOlder(older, THREAD_ID, project);
			requireThat(SessionProject.resolve(CodexSessionHarness.HARNESS, THREAD_ID, older, JSON).project(),
				"olderProject").isEqualTo(project.toAbsolutePath().normalize());
		}
	}

	/**
	 * Verifies that the rollout of an archived thread is found, because an archived thread can be unarchived.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void findsArchivedRollout() throws IOException
	{
		// Requirement: R-W13
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path codexHome = cleanup.add(Files.createTempDirectory("codex-home-"));
			Path project = cleanup.add(Files.createTempDirectory("codex-project-"));
			Path rollout = CodexRollouts.write(codexHome, THREAD_ID, SESSION_ID, project, project);
			Path archived = codexHome.resolve("archived_sessions").resolve(rollout.getFileName());
			Files.createDirectories(archived.getParent());
			Files.move(rollout, archived);

			requireThat(SessionProject.resolve(CodexSessionHarness.HARNESS, THREAD_ID, codexHome, JSON).project(),
				"project").isEqualTo(project.toAbsolutePath().normalize());
		}
	}

	/**
	 * Verifies that a rollout whose first record is not a {@code session_meta} that names a working directory is
	 * refused, naming the thread and the rollout, rather than taking a later record's folder.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void refusesRolloutWhoseFirstRecordIsNotSessionMeta() throws IOException
	{
		// Requirement: R-W13
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path codexHome = cleanup.add(Files.createTempDirectory("codex-home-"));
			Path rollout = codexHome.resolve("sessions/2026/11/28/rollout-2026-11-28T12-00-00-" + THREAD_ID + ".jsonl");
			Files.createDirectories(rollout.getParent());
			Files.writeString(rollout, """
				{"timestamp":"2026-11-28T12:00:00.000Z","type":"turn_context","payload":{"cwd":"%s"}}
				""".formatted(codexHome.toString().replace("\\", "\\\\")));
			try
			{
				SessionProject.resolve(CodexSessionHarness.HARNESS, THREAD_ID, codexHome, JSON);
				throw new AssertionError("Accepted a rollout whose first record is not session_meta");
			}
			catch (SessionRecordException e)
			{
				requireThat(e.getMessage(), "message").contains(THREAD_ID).contains(rollout.toString());
			}
		}
	}
}
