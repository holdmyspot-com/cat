package com.holdmyspot.cat.common.optimizer.inventory.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.inventory.FileContent;
import com.holdmyspot.cat.common.optimizer.inventory.FileDelta;
import com.holdmyspot.cat.common.optimizer.inventory.Hunk;
import com.holdmyspot.cat.common.optimizer.inventory.Hunks;
import com.holdmyspot.cat.common.optimizer.inventory.UnifiedDiff;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.List;

import org.testng.annotations.Test;

/**
 * Verifies the text that CAT shows a prompt author for each changed hunk.
 */
public final class UnifiedDiffHunkTest
{
	private static final Path PATH = Path.of("AGENTS.md");

	/**
	 * Creates the test.
	 */
	public UnifiedDiffHunkTest()
	{
	}

	/**
	 * Verifies that the text of an edited file's hunk holds the removed and the added lines of that hunk only.
	 */
	@Test
	public void editedHunkHoldsItsLinesOnly()
	{
		// Requirement: R-D10
		FileDelta file = delta("a\nb\nc\nd\ne\n", "a\nB\nc\nd\nE\nF\n");
		List<Hunk> hunks = Hunks.between(file);

		requireThat(hunks.size(), "hunks").isEqualTo(2);
		requireThat(UnifiedDiff.hunk(file, hunks.get(0)), "first").isEqualTo("-b\n+B\n");
		requireThat(UnifiedDiff.hunk(file, hunks.get(1)), "second").isEqualTo("-e\n+E\n+F\n");
	}

	/**
	 * Verifies that the text of a created file holds every line as added, and that of a deleted file every line as
	 * removed, because each is one whole-file hunk.
	 */
	@Test
	public void createdAndDeletedFilesAreWholeFileHunks()
	{
		// Requirement: R-D10
		FileDelta created = new FileDelta(PATH, null, content("x\ny\n"), PosixFilePermissions.fromString("rw-r--r--"));
		FileDelta deleted = new FileDelta(PATH, content("x\ny\n"), null, PosixFilePermissions.fromString("rw-r--r--"));

		requireThat(UnifiedDiff.hunk(created, Hunks.between(created).getFirst()), "created").isEqualTo("+x\n+y\n");
		requireThat(UnifiedDiff.hunk(deleted, Hunks.between(deleted).getFirst()), "deleted").isEqualTo("-x\n-y\n");
	}

	/**
	 * Verifies that a final line without a terminator is marked, so that a change of the final newline is visible.
	 */
	@Test
	public void marksAMissingFinalNewline()
	{
		// Requirement: R-D10
		FileDelta file = delta("a\nb\n", "a\nb");

		requireThat(UnifiedDiff.hunk(file, Hunks.between(file).getFirst()), "hunk").
			isEqualTo("-b\n+b\n\\ No newline at end of file\n");
	}

	/**
	 * Verifies that the text of a binary file's hunk says that the content differs instead of showing bytes.
	 */
	@Test
	public void binaryHunkSaysThatContentDiffers()
	{
		// Requirement: R-D10
		FileDelta file = new FileDelta(PATH, content("a\n"), new FileContent(new byte[]{'a', 0, 'b'}),
			PosixFilePermissions.fromString("rw-r--r--"));

		requireThat(UnifiedDiff.hunk(file, Hunks.between(file).getFirst()), "hunk").
			isEqualTo("Binary content differs; the whole file is one hunk.\n");
	}

	/**
	 * Returns a change of a text file.
	 *
	 * @param before the working text
	 * @param after the prompt author's text
	 * @return the change
	 */
	private static FileDelta delta(String before, String after)
	{
		return new FileDelta(PATH, content(before), content(after), PosixFilePermissions.fromString("rw-r--r--"));
	}

	/**
	 * Returns UTF-8 content.
	 *
	 * @param text the text
	 * @return the content
	 */
	private static FileContent content(String text)
	{
		return new FileContent(text.getBytes(StandardCharsets.UTF_8));
	}
}
