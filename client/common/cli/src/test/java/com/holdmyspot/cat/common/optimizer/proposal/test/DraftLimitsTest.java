package com.holdmyspot.cat.common.optimizer.proposal.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.optimizer.contract.WorkspaceReadBudget;
import com.holdmyspot.cat.common.optimizer.proposal.DraftDirectory;
import com.holdmyspot.cat.common.secrets.DraftDirectorySecrets;
import com.holdmyspot.cat.common.secrets.WorkspaceReadBudgetSecrets;
import com.holdmyspot.cat.common.test.SparseFiles;

import org.testng.annotations.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/**
 * Tests that {@link DraftDirectory} refuses to walk or hash a draft directory above the limits.
 */
public final class DraftLimitsTest
{
	/**
	 * The most bytes that the files of a draft directory may hold in all.
	 */
	private static final long BYTE_LIMIT = 256 * 1024 * 1024;
	/**
	 * The directory of the drafts' one prompt test, relative to a draft directory.
	 */
	private static final Path TEST = Path.of(".cat/tests/notes/topic");

	/**
	 * Creates the test.
	 */
	public DraftLimitsTest()
	{
	}

	/**
	 * Verifies that a draft directory whose files hold exactly the byte limit is accepted.
	 *
	 * @throws IOException if a file cannot be read or written
	 */
	@Test
	public void acceptsDraftAtByteLimit() throws IOException
	{
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Path draft = draft(scope, BYTE_LIMIT);

			requireThat(DraftDirectory.changedOutside(draft, TEST, Map.of()), "changed").isEmpty();
		}
	}

	/**
	 * Verifies that looking for changes in a draft directory of one byte more than the limit is refused with the
	 * directory and the limit.
	 *
	 * @throws IOException if a file cannot be read or written
	 */
	@Test(expectedExceptions = IOException.class, expectedExceptionsMessageRegExp =
		".*draft-limits[^/\\\\]*: the files in this folder hold more than 268435456 bytes, the limit\\..*")
	public void refusesChangeSearchAboveByteLimit() throws IOException
	{
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Path draft = draft(scope, BYTE_LIMIT);
			Files.writeString(draft.resolve("one_more"), "1", UTF_8);

			DraftDirectory.changedOutside(draft, TEST, Map.of());
		}
	}

	/**
	 * Verifies that copying a draft directory above the byte limit is refused.
	 *
	 * @throws IOException if a file cannot be read or written
	 */
	@Test(expectedExceptions = IOException.class, expectedExceptionsMessageRegExp =
		".*the files in this folder hold more than 268435456 bytes, the limit\\..*")
	public void refusesCopyOfOversizedDraft() throws IOException
	{
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Path source = draft(scope, BYTE_LIMIT + 1);
			Path target = scope.add(Files.createTempDirectory("draft-copy"));

			DraftDirectory.copy(source, target);
		}
	}

	/**
	 * Verifies that copying a prompt test whose directory is above the byte limit is refused with the directory.
	 *
	 * @throws IOException if a file cannot be read or written
	 */
	@Test(expectedExceptions = IOException.class, expectedExceptionsMessageRegExp =
		".*topic: the files in this folder hold more than 268435456 bytes, the limit\\..*")
	public void refusesCopyOfOversizedTest() throws IOException
	{
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Path source = draft(scope, BYTE_LIMIT + 1);
			Path target = scope.add(Files.createTempDirectory("draft-copy"));

			DraftDirectory.copyTest(source, TEST, target);
		}
	}

	/**
	 * Verifies that hashing the files that a session receives from a draft directory above the byte limit is refused.
	 *
	 * @throws IOException if a file cannot be read or written
	 */
	@Test(expectedExceptions = IOException.class, expectedExceptionsMessageRegExp =
		".*the files in this folder hold more than 268435456 bytes, the limit\\..*")
	public void refusesHashingOversizedReceivedFiles() throws IOException
	{
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			DraftDirectory.receivedFiles(draft(scope, BYTE_LIMIT + 1), List.of(TEST));
		}
	}

	/**
	 * Verifies that looking for a prompt test's shared files in a draft directory above the byte limit is refused.
	 *
	 * @throws IOException if a file cannot be read or written
	 */
	@Test(expectedExceptions = IOException.class, expectedExceptionsMessageRegExp =
		".*the files in this folder hold more than 268435456 bytes, the limit\\..*")
	public void refusesSharedFilesOfOversizedDraft() throws IOException
	{
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			DraftDirectory.sharedFiles(draft(scope, BYTE_LIMIT + 1), TEST);
		}
	}

	/**
	 * Verifies that revising a prompt test from a session's draft directory above the byte limit is refused.
	 *
	 * @throws IOException if a file cannot be read or written
	 */
	@Test(expectedExceptions = IOException.class, expectedExceptionsMessageRegExp =
		".*the files in this folder hold more than 268435456 bytes, the limit\\..*")
	public void refusesRevisionFromOversizedDraft() throws IOException
	{
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Path stored = draft(scope, 1);
			Path revision = draft(scope, BYTE_LIMIT + 1);

			DraftDirectory.revise(stored, TEST, revision);
		}
	}

	/**
	 * Verifies that revising the test cases of a stored draft directory above the byte limit is refused.
	 *
	 * @throws IOException if a file cannot be read or written
	 */
	@Test(expectedExceptions = IOException.class, expectedExceptionsMessageRegExp =
		".*the files in this folder hold more than 268435456 bytes, the limit\\..*")
	public void refusesNewTestCasesForOversizedDraft() throws IOException
	{
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Path stored = draft(scope, BYTE_LIMIT + 1);
			Path revision = draft(scope, 1);
			Files.writeString(revision.resolve(TEST).resolve("values.json"), "{}", UTF_8);

			DraftDirectory.reviseValues(stored, List.of(TEST), revision);
		}
	}

	/**
	 * Verifies that a draft directory of exactly the entry limit, counting its directories, is copied.
	 *
	 * @throws IOException if a file cannot be read or written
	 */
	@Test
	public void acceptsCopyOfDraftAtEntryLimit() throws IOException
	{
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Path source = draft(scope, 1);
			Path target = scope.add(Files.createTempDirectory("draft-copy"));

			DraftDirectorySecrets.getDraftDirectoryAccess().copy(source, target, budgetOfFiveEntries());

			requireThat(target.resolve(TEST).resolve("large.bin"), "copy").isRegularFile();
		}
	}

	/**
	 * Verifies that copying a draft directory of one entry more than the limit is refused with the directory and the
	 * limit.
	 *
	 * @throws IOException if a file cannot be read or written
	 */
	@Test(expectedExceptions = IOException.class, expectedExceptionsMessageRegExp =
		".*draft-limits[^/\\\\]*: this folder holds more than 5 files, directories and symbolic links, the limit\\..*")
	public void refusesCopyOfDraftAboveEntryLimit() throws IOException
	{
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Path source = draft(scope, 1);
			Files.writeString(source.resolve("one_more"), "1", UTF_8);
			Path target = scope.add(Files.createTempDirectory("draft-copy"));

			DraftDirectorySecrets.getDraftDirectoryAccess().copy(source, target, budgetOfFiveEntries());
		}
	}

	/**
	 * Returns a budget whose entry limit is the number of entries of {@link #draft}: the four directories of
	 * {@link #TEST} and the file in the last one.
	 *
	 * @return the budget
	 */
	private static WorkspaceReadBudget budgetOfFiveEntries()
	{
		return WorkspaceReadBudgetSecrets.getWorkspaceReadBudgetAccess().newBudget(5, 1024);
	}

	/**
	 * Returns a draft directory whose one prompt test directory holds one file.
	 *
	 * @param scope removes the directory
	 * @param size  the bytes of the file
	 * @return the draft directory
	 * @throws IOException if a file cannot be written
	 */
	private static Path draft(TemporaryDirectories scope, long size) throws IOException
	{
		Path draft = scope.add(Files.createTempDirectory("draft-limits"));
		Path test = Files.createDirectories(draft.resolve(TEST));
		SparseFiles.create(test.resolve("large.bin"), size);
		return draft;
	}
}
