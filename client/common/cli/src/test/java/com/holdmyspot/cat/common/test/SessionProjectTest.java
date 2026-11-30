package com.holdmyspot.cat.common.test;

import static com.holdmyspot.cat.common.test.SessionHarnesses.HARNESS_A;
import static com.holdmyspot.cat.common.test.SessionHarnesses.HARNESS_B;
import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.SessionProject;
import com.holdmyspot.cat.common.SessionRecordException;
import com.holdmyspot.cat.common.TemporaryDirectories;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.testng.annotations.Test;
import tools.jackson.databind.json.JsonMapper;

/**
 * Tests {@link SessionProject}, the one lookup of a session's project folder in the harness's own record.
 */
public final class SessionProjectTest
{
	private static final String SESSION_ID = "ff46b68a-55dd-4224-89aa-065d419b8827";
	private static final JsonMapper JSON = JsonMapper.builder().build();

	/**
	 * Creates the test fixture.
	 */
	public SessionProjectTest()
	{
	}

	/**
	 * Verifies that the project is the folder that the harness's record of the session names, whatever folder the
	 * caller runs in, and that the result names the record.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void projectIsTheFolderTheRecordNames() throws IOException
	{
		// Requirement: R-W13
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path configuration = cleanup.add(Files.createTempDirectory("cat-configuration-"));
			Path project = cleanup.add(Files.createTempDirectory("cat-project-"));
			Path record = SessionRecords.write(HARNESS_A, configuration, SESSION_ID, project);

			SessionProject found = SessionProject.resolve(HARNESS_A, SESSION_ID, configuration, JSON);

			requireThat(found.project(), "project").isEqualTo(project.toAbsolutePath().normalize());
			requireThat(found.transcript(), "transcript").isEqualTo(record.toAbsolutePath().normalize());
		}
	}

	/**
	 * Verifies that a record in the second location that a harness keeps its transcripts in, such as an archive, is
	 * found.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void findsRecordInAnyTranscriptLocation() throws IOException
	{
		// Requirement: R-W13
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path configuration = cleanup.add(Files.createTempDirectory("cat-configuration-"));
			Path project = cleanup.add(Files.createTempDirectory("cat-project-"));
			Path archived = configuration.resolve("archived_sessions/rollout-2026-11-28T10-00-00-" + SESSION_ID + ".jsonl");
			Files.createDirectories(archived.getParent());
			Files.writeString(archived, project + "\n");

			SessionProject found = SessionProject.resolve(HARNESS_B, SESSION_ID, configuration, JSON);

			requireThat(found.project(), "project").isEqualTo(project.toAbsolutePath().normalize());
		}
	}

	/**
	 * Verifies that a session without a record is refused, naming the session's ID and the folder that was searched,
	 * and that nothing is guessed from the working directory.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void refusesWhenNoRecordExists() throws IOException
	{
		// Requirement: R-W13
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path configuration = cleanup.add(Files.createTempDirectory("cat-configuration-"));
			try
			{
				SessionProject.resolve(HARNESS_A, SESSION_ID, configuration, JSON);
				throw new AssertionError("Accepted a session without a record");
			}
			catch (SessionRecordException e)
			{
				requireThat(e.getMessage(), "message").contains(SESSION_ID).contains(configuration.toString());
			}
		}
	}

	/**
	 * Verifies that a session whose record is held by more than one file is refused, naming the files, because the
	 * files may name different projects.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void refusesWhenTwoFilesHoldTheRecord() throws IOException
	{
		// Requirement: R-W13
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path configuration = cleanup.add(Files.createTempDirectory("cat-configuration-"));
			Path project = cleanup.add(Files.createTempDirectory("cat-project-"));
			Path first = SessionRecords.write(HARNESS_A, configuration, SESSION_ID, project);
			Path second = configuration.resolve("projects/other/" + SESSION_ID + ".jsonl");
			Files.createDirectories(second.getParent());
			Files.writeString(second, project + "\n");
			try
			{
				SessionProject.resolve(HARNESS_A, SESSION_ID, configuration, JSON);
				throw new AssertionError("Accepted two records");
			}
			catch (SessionRecordException e)
			{
				requireThat(e.getMessage(), "message").contains(SESSION_ID).contains(first.toString()).
					contains(second.toString());
			}
		}
	}

	/**
	 * Verifies that a record that is reached through a project folder and through a link to that folder is one record,
	 * so that the session's project is found instead of the session being refused for having two records.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void linkedFolderRecordIsOneRecord() throws IOException
	{
		// Requirement: R-W13
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path configuration = cleanup.add(Files.createTempDirectory("cat-configuration-"));
			Path project = cleanup.add(Files.createTempDirectory("cat-project-"));
			Path record = SessionRecords.write(HARNESS_A, configuration, SESSION_ID, project);
			Path alias = record.getParent().resolveSibling("alias-of-project-folder");
			Files.createSymbolicLink(alias, record.getParent().getFileName());

			SessionProject found = SessionProject.resolve(HARNESS_A, SESSION_ID, configuration, JSON);

			requireThat(found.project(), "project").isEqualTo(project.toAbsolutePath().normalize());
			requireThat(Files.isSameFile(found.transcript(), record), "isRecord").isTrue();
		}
	}

	/**
	 * Verifies that a record that is reached through a link, and a different file that holds the same session, are two
	 * records and are refused.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void refusesLinkedFolderAndOtherFile() throws IOException
	{
		// Requirement: R-W13
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path configuration = cleanup.add(Files.createTempDirectory("cat-configuration-"));
			Path project = cleanup.add(Files.createTempDirectory("cat-project-"));
			Path record = SessionRecords.write(HARNESS_A, configuration, SESSION_ID, project);
			Files.createSymbolicLink(record.getParent().resolveSibling("alias-of-project-folder"),
				record.getParent().getFileName());
			Path other = configuration.resolve("projects/other/" + SESSION_ID + ".jsonl");
			Files.createDirectories(other.getParent());
			Files.writeString(other, project + "\n");
			try
			{
				SessionProject.resolve(HARNESS_A, SESSION_ID, configuration, JSON);
				throw new AssertionError("Accepted two records");
			}
			catch (SessionRecordException e)
			{
				requireThat(e.getMessage(), "message").contains("more than one record").contains(other.toString());
			}
		}
	}

	/**
	 * Verifies that a record that names no project folder is refused, naming the session and the record.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void refusesRecordThatNamesNoProject() throws IOException
	{
		// Requirement: R-W13
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path configuration = cleanup.add(Files.createTempDirectory("cat-configuration-"));
			Path record = configuration.resolve("projects/p/" + SESSION_ID + ".jsonl");
			Files.createDirectories(record.getParent());
			Files.writeString(record, "\n");
			try
			{
				SessionProject.resolve(HARNESS_A, SESSION_ID, configuration, JSON);
				throw new AssertionError("Accepted a record without a project");
			}
			catch (SessionRecordException e)
			{
				requireThat(e.getMessage(), "message").contains(SESSION_ID).contains(record.toString());
			}
		}
	}

	/**
	 * Verifies that a recorded project that no longer exists is refused, so that opening the session's directory cannot
	 * re-create a deleted project.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void refusesRecordedProjectThatIsGone() throws IOException
	{
		// Requirement: R-W13
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path configuration = cleanup.add(Files.createTempDirectory("cat-configuration-"));
			Path gone = cleanup.add(Files.createTempDirectory("cat-project-")).resolve("deleted");
			SessionRecords.write(HARNESS_A, configuration, SESSION_ID, gone);
			try
			{
				SessionProject.resolve(HARNESS_A, SESSION_ID, configuration, JSON);
				throw new AssertionError("Accepted a project that is gone");
			}
			catch (SessionRecordException e)
			{
				requireThat(e.getMessage(), "message").contains(SESSION_ID).contains(gone.toString());
			}
			requireThat(Files.exists(gone), "goneExists").isFalse();
		}
	}

	/**
	 * Verifies that an ID that is not a UUID in canonical form is refused before any record is searched.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test(expectedExceptions = IOException.class, expectedExceptionsMessageRegExp = ".*not a UUID in canonical form.*")
	public void refusesSessionIdThatIsNotAUuid() throws IOException
	{
		// Requirement: R-W13
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path configuration = cleanup.add(Files.createTempDirectory("cat-configuration-"));
			SessionProject.resolve(HARNESS_A, "../session", configuration, JSON);
		}
	}
}
