package com.holdmyspot.cat.common.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static org.testng.Assert.expectThrows;

import com.holdmyspot.cat.common.StubDirectory;
import com.holdmyspot.cat.common.TemporaryDirectories;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.testng.annotations.Test;

/**
 * Tests {@link StubDirectory}, which decides whether a scenario's stub directory names a directory inside a trial's
 * workspace.
 */
public final class StubDirectoryTest
{
	/**
	 * Creates the test fixture.
	 */
	public StubDirectoryTest()
	{
	}

	/**
	 * Verifies that a relative path of directory names written with {@code /} is valid.
	 */
	@Test
	public void acceptsRelativePath()
	{
		// Requirement: R-I186
		requireThat(StubDirectory.problem("stubs"), "single").isNull();
		requireThat(StubDirectory.problem(".stubs/bin"), "nested").isNull();
		requireThat(StubDirectory.problem("a.b/c d"), "dotsAndSpaces").isNull();
	}

	/**
	 * Verifies that a path that is rooted, climbs out of the workspace, uses another separator or has a segment that
	 * no file system accepts is refused with the reason.
	 */
	@Test
	public void describesEachRefusedPath()
	{
		// Requirement: R-I186
		requireThat(StubDirectory.problem(""), "empty").contains("empty");
		requireThat(StubDirectory.problem("   "), "blank").contains("empty");
		requireThat(StubDirectory.problem("/usr/bin"), "rooted").contains("relative");
		requireThat(StubDirectory.problem("C:/stubs"), "drive").contains("relative");
		requireThat(StubDirectory.problem("a\\b"), "backslash").contains("'/'");
		requireThat(StubDirectory.problem("../bin"), "parent").contains("'..'");
		requireThat(StubDirectory.problem("a/../../b"), "inner").contains("'..'");
		requireThat(StubDirectory.problem("."), "dot").contains("'.'");
		requireThat(StubDirectory.problem("a//b"), "doubled").contains("empty segment");
		requireThat(StubDirectory.problem("a/"), "trailing").contains("empty segment");
		requireThat(StubDirectory.problem("a/{{notes}}"), "placeholder").contains("placeholder");
		requireThat(StubDirectory.problem("a/b?"), "reserved").contains("'?'");
	}

	/**
	 * Verifies that a stub directory must hold a workspace entry, and that the problem tells a file from a missing
	 * directory.
	 */
	@Test
	public void checksAgainstWorkspaceEntries()
	{
		// Requirement: R-I186
		List<String> paths = List.of("docs/notes.md", "stubs/find", "stubs/nested/other", "tool");
		requireThat(StubDirectory.problem("stubs", paths), "directory").isNull();
		requireThat(StubDirectory.problem("stubs/nested", paths), "nested").isNull();
		requireThat(StubDirectory.problem("missing", paths), "missing").contains("missing").
			contains("holds no file").contains("workspace");
		requireThat(StubDirectory.problem("tool", paths), "file").contains("tool").contains("not a directory");
		requireThat(StubDirectory.problem("stub", paths), "prefix").contains("holds no file");
	}

	/**
	 * Verifies that resolving a stub directory returns the real directory below the workspace root.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void resolvesDirectoryInsideRoot() throws IOException
	{
		// Requirement: R-I186
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("stub-directory-"));
			Path stubs = Files.createDirectories(root.resolve("stubs").resolve("bin"));

			requireThat(StubDirectory.resolve(root, "stubs/bin").toRealPath(), "resolved").
				isEqualTo(stubs.toRealPath());
		}
	}

	/**
	 * Verifies that a missing directory and a file are refused with their path.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void refusesMissingDirectoryAndFile() throws IOException
	{
		// Requirement: R-I186
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("stub-directory-"));
			Files.writeString(root.resolve("file"), "x");

			IllegalArgumentException missing = expectThrows(IllegalArgumentException.class,
				() -> StubDirectory.resolve(root, "absent"));
			requireThat(missing.getMessage(), "missing").contains("absent").contains("no directory");
			IllegalArgumentException file = expectThrows(IllegalArgumentException.class,
				() -> StubDirectory.resolve(root, "file"));
			requireThat(file.getMessage(), "file").contains("file").contains("not a directory");
			IllegalArgumentException escaping = expectThrows(IllegalArgumentException.class,
				() -> StubDirectory.resolve(root, "../outside"));
			requireThat(escaping.getMessage(), "escaping").contains("'..'");
		}
	}

	/**
	 * Verifies that a symbolic link that leaves the root, whether the directory itself or a directory above it, is
	 * refused, because the trial would run a program from outside its workspace.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void refusesLinkThatLeavesRoot() throws IOException
	{
		// Requirement: R-I186
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path base = cleanup.add(Files.createTempDirectory("stub-directory-"));
			Path root = Files.createDirectory(base.resolve("root"));
			Path outside = Files.createDirectories(base.resolve("outside").resolve("bin"));
			try
			{
				Files.createSymbolicLink(root.resolve("direct"), outside);
				Files.createSymbolicLink(root.resolve("above"), outside.getParent());
			}
			catch (UnsupportedOperationException | IOException _)
			{
				// The platform does not let this account create symbolic links
				return;
			}

			IllegalArgumentException direct = expectThrows(IllegalArgumentException.class,
				() -> StubDirectory.resolve(root, "direct"));
			requireThat(direct.getMessage(), "direct").contains("outside");
			IllegalArgumentException above = expectThrows(IllegalArgumentException.class,
				() -> StubDirectory.resolve(root, "above/bin"));
			requireThat(above.getMessage(), "above").contains("outside");
		}
	}
}
