package com.holdmyspot.cat.common.optimizer.workspace.test;

import static com.holdmyspot.cat.common.optimizer.workspace.test.ProjectFixtures.READ_WRITE;
import static com.holdmyspot.cat.common.optimizer.workspace.test.ProjectFixtures.writeFile;
import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

import com.holdmyspot.cat.common.PortableFiles;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.optimizer.workspace.FileTree;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Set;

import org.testng.SkipException;
import org.testng.annotations.Test;

/**
 * Verifies how {@link FileTree} copies a directory tree.
 */
public final class FileTreeTest
{
	/**
	 * The permissions of a file that nobody may write.
	 */
	private static final Set<PosixFilePermission> READ_ONLY = Set.copyOf(PosixFilePermissions.fromString("r--r--r--"));

	/**
	 * Creates the test.
	 */
	public FileTreeTest()
	{
	}

	/**
	 * Verifies that a copy leaves out the empty files that nobody may write and that Git does not track, which Claude
	 * Code's sandbox leaves at the paths it protects while a command runs, and copies an empty file that someone may
	 * write and a non-empty file that nobody may write.
	 *
	 * @throws IOException if the fixture cannot be created or copied
	 */
	@Test
	public void copyLeavesOutSandboxPlaceholderFiles() throws IOException
	{
		// Requirement: R-I123
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-file-tree-"));
			if (!PortableFiles.hasModes(root))
				throw new SkipException("The file system has no POSIX modes, and no such sandbox runs on it");
			Path source = root.resolve("source");
			writeFile(source.resolve("empty.md"), "", READ_WRITE);
			writeFile(source.resolve("notes.md"), "notes", READ_ONLY);
			writeFile(source.resolve(".mcp.json"), "", READ_ONLY);
			writeFile(source.resolve(".claude/settings.local.json"), "", READ_ONLY);
			Path copy = root.resolve("copy");

			FileTree.copy(source, copy, _ -> false);

			requireThat(Files.readString(copy.resolve("empty.md")), "empty").isEmpty();
			requireThat(Files.readString(copy.resolve("notes.md")), "notes").isEqualTo("notes");
			requireThat(Files.exists(copy.resolve(".mcp.json"), NOFOLLOW_LINKS), "mcp").isFalse();
			requireThat(Files.exists(copy.resolve(".claude/settings.local.json"), NOFOLLOW_LINKS), "settings").
				isFalse();
		}
	}
}
