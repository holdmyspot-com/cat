package com.holdmyspot.cat.common.runner.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static org.testng.Assert.expectThrows;

import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.TestJvmScope;
import com.holdmyspot.cat.common.runner.policy.FileCopies;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.testng.SkipException;
import org.testng.annotations.Test;

/**
 * Tests {@link FileCopies}.
 */
public final class FileCopiesTest
{
	/**
	 * Creates the test fixture.
	 */
	public FileCopiesTest()
	{
	}

	/**
	 * Verifies that a file that was replaced by a link after a walk found it is refused and its target is not copied.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void refusesLink() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-copies-"));
			Path secret = Files.writeString(root.resolve("secret"), "secret");
			Path file = Files.createSymbolicLink(root.resolve("file"), secret);
			Path copy = root.resolve("copy");

			IOException refusal = expectThrows(IOException.class, () -> FileCopies.copy(file, copy));

			requireThat(refusal.getMessage(), "message").contains("not a regular file");
			requireThat(Files.exists(copy, NOFOLLOW_LINKS), "copyExists").isFalse();
		}
	}

	/**
	 * Verifies that an entry that is neither a regular file, a directory nor a link is refused.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void refusesSpecialFile() throws IOException
	{
		Path device = Path.of("/dev/null");
		if (!Files.exists(device))
			throw new SkipException("This platform has no /dev/null to stand for a special file");
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-copies-"));
			Path copy = root.resolve("copy");

			IOException refusal = expectThrows(IOException.class, () -> FileCopies.copy(device, copy));

			requireThat(refusal.getMessage(), "message").contains("not a regular file");
			requireThat(Files.exists(copy, NOFOLLOW_LINKS), "copyExists").isFalse();
		}
	}
}
