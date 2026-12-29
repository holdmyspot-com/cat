package com.holdmyspot.cat.common.runner.policy.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static org.testng.Assert.expectThrows;

import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.runner.policy.SessionRefusedException;
import com.holdmyspot.cat.common.runner.policy.SubfolderFileCheck;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;

/**
 * Tests which names of a command {@link SubfolderFileCheck} refuses.
 */
public final class SubfolderFileCheckTest
{
	/**
	 * Creates the test.
	 */
	public SubfolderFileCheckTest()
	{
	}

	/**
	 * Returns names that lead to a file in a subfolder of the project or workspace.
	 *
	 * @return the names, relative to the project
	 */
	@DataProvider
	public static Object[][] subfolderFiles()
	{
		return new Object[][]{
			// The name has a folder
			{"keys/token"},
			{"./keys/token"},
			// A folder of the project whose name is ~
			{"./~/token"},
			// A link in the top folder leads into a subfolder
			{"link-to-token"},
			// A link that is a subfolder leads out of the project
			{"linked/token"},
			// The path leaves the project and comes back
			{"../project/keys/token"},
			// The workspace is a subfolder of the project
			{"workspace/token"}};
	}

	/**
	 * Verifies that a command is refused when it names, by a relative path, an existing file in a subfolder, also
	 * through a symbolic link.
	 *
	 * @param name the name
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(dataProvider = "subfolderFiles")
	public void refusesFileInSubfolder(String name) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			List<Path> folders = createFolders(cleanup);

			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> SubfolderFileCheck.requireNoneNamed("the helper of a settings file", List.of("token", name), folders,
					folders));

			requireThat(refusal.getMessage(), "message").contains("the helper of a settings file names " + name + ",").
				contains("Move the key outside the project and name it by its full path");
		}
	}

	/**
	 * Returns names that lead to no file in a subfolder of the project or workspace by a relative path.
	 *
	 * @return the names, relative to the project or the workspace
	 */
	@DataProvider
	public static Object[][] otherNames()
	{
		return new Object[][]{
			// A file directly in the project or the workspace
			{"token"},
			{"./token"},
			{"keys/../token"},
			// A link in the top folder that leads out of the project
			{"link-to-outside"},
			// A file outside the project
			{"../outside/keys/token"},
			// No file
			{"keys/absent"},
			{"keys"},
			// A path under the home folder
			{"~/keys/token"}};
	}

	/**
	 * Verifies that a command may name a file directly in the project or workspace, a file outside both, and words that
	 * name no file.
	 *
	 * @param name the name
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(dataProvider = "otherNames")
	public void acceptsOtherNames(String name) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			List<Path> folders = createFolders(cleanup);

			SubfolderFileCheck.requireNoneNamed("the helper of a settings file", List.of(name), folders, folders);
		}
	}

	/**
	 * Verifies that a command may name by its full path a file in a subfolder, which is not a relative path.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void acceptsFullPath() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			List<Path> folders = createFolders(cleanup);

			SubfolderFileCheck.requireNoneNamed("the helper of a settings file",
				List.of(folders.getFirst().resolve("keys/token").toString()), folders, folders);
		}
	}

	/**
	 * Returns names that a command reads from a folder that is neither the project nor the workspace, with whether they
	 * lead to a file in a subfolder of one of them.
	 *
	 * @return the folder, below the test's directory, the name, and whether the command is refused
	 */
	@DataProvider
	public static Object[][] namesReadElsewhere()
	{
		return new Object[][]{
			// A folder outside the project
			{"outside", "../project/keys/token", true},
			{"outside", "../project/token", false},
			{"outside", "keys/token", false},
			// A subfolder of the project
			{"project/keys", "token", true},
			{"project/keys", "../token", false}};
	}

	/**
	 * Verifies that a command which reads its relative paths from another folder is refused only when a name leads to a
	 * file in a subfolder of the project or workspace.
	 *
	 * @param readFolder the folder that the command reads from, below the test's directory
	 * @param name       the name
	 * @param refused    whether the command is refused
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(dataProvider = "namesReadElsewhere")
	public void decidesByWhereTheNamedFileLies(String readFolder, String name, boolean refused) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			List<Path> folders = createFolders(cleanup);
			List<Path> readFolders = List.of(folders.getFirst().resolveSibling(readFolder));

			if (refused)
			{
				expectThrows(SessionRefusedException.class, () -> SubfolderFileCheck.requireNoneNamed(
					"the helper of a settings file", List.of(name), readFolders, folders));
			}
			else
			{
				SubfolderFileCheck.requireNoneNamed("the helper of a settings file", List.of(name), readFolders,
					folders);
			}
		}
	}

	/**
	 * Creates a project with a workspace in it, both with a file in their top folder and in a subfolder, and links.
	 *
	 * @param cleanup removes the folders
	 * @return the project and the workspace
	 * @throws IOException if the fixture cannot be written
	 */
	private static List<Path> createFolders(TemporaryDirectories cleanup) throws IOException
	{
		Path root = cleanup.add(Files.createTempDirectory("subfolder-files-")).toRealPath();
		Path project = root.resolve("project");
		for (String file : List.of("project/token", "project/keys/token", "project/~/token", "project/workspace/token",
			"outside/token", "outside/keys/token"))
		{
			Path path = root.resolve(file);
			Files.createDirectories(path.getParent());
			Files.writeString(path, "secret");
		}
		Files.createSymbolicLink(project.resolve("link-to-token"), Path.of("keys/token"));
		Files.createSymbolicLink(project.resolve("link-to-outside"), root.resolve("outside/token"));
		Files.createSymbolicLink(project.resolve("linked"), root.resolve("outside"));
		return List.of(project, project.resolve("workspace"));
	}
}
