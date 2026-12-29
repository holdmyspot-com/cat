package com.holdmyspot.cat.common.installation.test;

import com.holdmyspot.cat.common.installation.NestedSessionFolders;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;

import java.nio.file.Path;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

/**
 * Tests {@link NestedSessionFolders}.
 */
public final class NestedSessionFoldersTest
{
	/**
	 * Verifies that each requesting session has its own folder, below its harness's folder in the user's {@code .cat}
	 * directory.
	 */
	@Test
	public void namesFoldersBelowUserCatDirectory()
	{
		// Requirement: R-I259
		Path home = Path.of("home-a");

		requireThat(NestedSessionFolders.root(home), "root").isEqualTo(Path.of("home-a/.cat/nested"));
		requireThat(NestedSessionFolders.harnessFolder(home, "harness-a"), "harnessFolder").
			isEqualTo(Path.of("home-a/.cat/nested/harness-a"));
		requireThat(NestedSessionFolders.requesterFolder(home, "harness-a", "session-1"), "requesterFolder").
			isEqualTo(Path.of("home-a/.cat/nested/harness-a/session-1"));
	}

	/**
	 * Returns names that do not name one folder below another.
	 *
	 * @return the names
	 */
	@DataProvider
	public Object[][] namesOutsideFolder()
	{
		return new Object[][]{{"."}, {".."}, {"../session-1"}, {"session-1/.."}, {"..\\session-1"}};
	}

	/**
	 * Verifies that a session ID cannot place the session's folder outside its harness's folder.
	 *
	 * @param sessionId the ID
	 */
	@Test(dataProvider = "namesOutsideFolder", expectedExceptions = IllegalArgumentException.class,
		expectedExceptionsMessageRegExp = "sessionId must name one folder:.*")
	public void refusesSessionIdOutsideHarnessFolder(String sessionId)
	{
		// Requirement: R-I259
		NestedSessionFolders.requesterFolder(Path.of("home-a"), "harness-a", sessionId);
	}

	/**
	 * Verifies that a harness identifier cannot place the harness's folder outside the nested folders' root.
	 *
	 * @param harness the identifier
	 */
	@Test(dataProvider = "namesOutsideFolder", expectedExceptions = IllegalArgumentException.class,
		expectedExceptionsMessageRegExp = "harness must name one folder:.*")
	public void refusesHarnessOutsideRoot(String harness)
	{
		// Requirement: R-I259
		NestedSessionFolders.harnessFolder(Path.of("home-a"), harness);
	}
}
