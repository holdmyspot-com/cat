package com.holdmyspot.cat.common.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.common.LinkFreeFolder;
import com.holdmyspot.cat.common.LinkedSessionFolderException;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.Yielding;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;

/**
 * Tests {@link LinkFreeFolder}. Each test puts a link where a sandboxed session could put one below its project, and
 * checks what lies outside the project.
 */
public final class LinkFreeFolderTest
{
	/**
	 * The path, relative to a project, of one session's directory.
	 */
	private static final String SESSION = ".cat/sessions/6d0f3c0a-8a0e-4a53-9a43-2b1f4f0f7c11";

	/**
	 * Creates a test instance.
	 */
	public LinkFreeFolderTest()
	{
	}

	/**
	 * Returns whether the file that a link leads to exists.
	 *
	 * @return one case for an existing file and one for a missing file
	 */
	@DataProvider
	public Object[][] targetStates()
	{
		return new Object[][]{{true}, {false}};
	}

	/**
	 * Returns the kinds of link to a folder.
	 *
	 * @return one case for each kind
	 */
	@DataProvider
	public Object[][] folderLinks()
	{
		return new Object[][]{{FolderLink.SYMBOLIC_LINK}, {FolderLink.JUNCTION}};
	}

	/**
	 * Returns each folder whose links are refused, with each kind of link.
	 *
	 * @return the folder, relative to the project, and the kind of link
	 */
	@DataProvider
	public Object[][] keptFolderLinks()
	{
		return new Object[][]
		{
			{".cat", FolderLink.SYMBOLIC_LINK},
			{".cat", FolderLink.JUNCTION},
			{".cat/sessions", FolderLink.SYMBOLIC_LINK},
			{".cat/sessions", FolderLink.JUNCTION}
		};
	}

	/**
	 * Verifies that writing a file whose path is a link creates a regular file, and leaves what the link led to as it
	 * was.
	 *
	 * @param targetExists {@code true} if the link leads to an existing file
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test(dataProvider = "targetStates")
	public void writeReplacesFileLink(boolean targetExists) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-link-free-"));
			Path session = Files.createDirectories(root.resolve("project/" + SESSION));
			Path outside = root.resolve("outside.md");
			if (targetExists)
				Files.writeString(outside, "theirs", UTF_8);
			Path file = Files.createSymbolicLink(session.resolve("rules.md"), outside);
			LinkFreeFolder folder = new LinkFreeFolder(root.resolve("project"), Yielding.waiting());

			folder.write(file, "ours".getBytes(UTF_8));

			requireUnchanged(outside, targetExists);
			requireRegularFile(file, "ours");
			requireThat(folder.removedLinks(), "removedLinks").isEqualTo(List.of(file));
		}
	}

	/**
	 * Verifies that creating a file whose path is a link creates a regular file, and leaves what the link led to as it
	 * was.
	 *
	 * @param targetExists {@code true} if the link leads to an existing file
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test(dataProvider = "targetStates")
	public void createReplacesFileLink(boolean targetExists) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-link-free-"));
			Path session = Files.createDirectories(root.resolve("project/" + SESSION));
			Path outside = root.resolve("outside.json");
			if (targetExists)
				Files.writeString(outside, "theirs", UTF_8);
			Path file = Files.createSymbolicLink(session.resolve("session.json"), outside);
			LinkFreeFolder folder = new LinkFreeFolder(root.resolve("project"), Yielding.waiting());

			folder.createIfMissing(file, "ours".getBytes(UTF_8));

			requireUnchanged(outside, targetExists);
			requireRegularFile(file, "ours");
		}
	}

	/**
	 * Verifies that creating a file that exists leaves it as it is.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void createKeepsExistingFile() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-link-free-"));
			Path session = Files.createDirectories(root.resolve("project/" + SESSION));
			Path file = Files.writeString(session.resolve("session.json"), "first", UTF_8);
			LinkFreeFolder folder = new LinkFreeFolder(root.resolve("project"), Yielding.waiting());

			folder.createIfMissing(file, "second".getBytes(UTF_8));

			requireRegularFile(file, "first");
		}
	}

	/**
	 * Verifies that writing a file that is a second name of another file leaves the other file as it was.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void writeLeavesHardLinkedFile() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-link-free-"));
			Path session = Files.createDirectories(root.resolve("project/" + SESSION));
			Path outside = Files.writeString(root.resolve("outside.md"), "theirs", UTF_8);
			Path file = Files.createLink(session.resolve("rules.md"), outside);
			LinkFreeFolder folder = new LinkFreeFolder(root.resolve("project"), Yielding.waiting());

			folder.write(file, "ours".getBytes(UTF_8));

			requireThat(Files.readString(outside, UTF_8), "outside").isEqualTo("theirs");
			requireRegularFile(file, "ours");
		}
	}

	/**
	 * Verifies that a link where a session's folder belongs is replaced with a real folder, so that nothing is created
	 * where it led.
	 *
	 * @param link the kind of link
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test(dataProvider = "folderLinks")
	public void linkedSessionFolderIsReplaced(FolderLink link) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-link-free-"));
			Path project = root.resolve("project");
			Files.createDirectories(project.resolve(".cat/sessions"));
			Path outside = Files.createDirectory(root.resolve("outside"));
			Path session = project.resolve(SESSION);
			link.create(session, outside);
			LinkFreeFolder folder = new LinkFreeFolder(project, Yielding.waiting());

			folder.createFolder(session.resolve("temp"));

			requireEmpty(outside);
			requireThat(Files.isDirectory(session, LinkOption.NOFOLLOW_LINKS), "sessionIsFolder").isTrue();
			requireThat(session.resolve("temp"), "temp").isDirectory();
			requireThat(folder.removedLinks(), "removedLinks").isEqualTo(List.of(session));
		}
	}

	/**
	 * Verifies that a link in place of {@code .cat} or {@code .cat/sessions} is refused by name, so that nothing is
	 * created where it leads.
	 *
	 * @param kept the folder that is a link, relative to the project
	 * @param link the kind of link
	 * @throws IOException if the link is refused
	 */
	@Test(dataProvider = "keptFolderLinks", expectedExceptions = LinkedSessionFolderException.class,
		expectedExceptionsMessageRegExp = ".*(\\.cat|sessions) is a link, and CAT writes nothing through it\\..*")
	public void linkedKeptFolderIsRefused(String kept, FolderLink link) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-link-free-"));
			Path project = Files.createDirectory(root.resolve("project"));
			Path outside = Files.createDirectory(root.resolve("outside"));
			Path linked = project.resolve(kept);
			Files.createDirectories(linked.getParent());
			link.create(linked, outside);
			LinkFreeFolder folder = new LinkFreeFolder(project, Yielding.waiting());

			try
			{
				folder.createFolder(project.resolve(SESSION + "/temp"));
			}
			finally
			{
				requireEmpty(outside);
			}
		}
	}

	/**
	 * Verifies that a project that is reached through a link is written to.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void projectReachedThroughLinkIsWritten() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-link-free-"));
			Path real = Files.createDirectory(root.resolve("real"));
			Path project = Files.createSymbolicLink(root.resolve("project"), real);
			LinkFreeFolder folder = new LinkFreeFolder(project, Yielding.waiting());

			folder.write(project.resolve(SESSION + "/rules.md"), "ours".getBytes(UTF_8));

			requireRegularFile(real.resolve(SESSION + "/rules.md"), "ours");
			requireThat(folder.removedLinks(), "removedLinks").isEmpty();
		}
	}

	/**
	 * Checks that the file that a link led to is as it was.
	 *
	 * @param outside the file
	 * @param existed {@code true} if the file existed, holding {@code theirs}
	 * @throws IOException if the file cannot be read
	 */
	private static void requireUnchanged(Path outside, boolean existed) throws IOException
	{
		if (existed)
			requireThat(Files.readString(outside, UTF_8), "outside").isEqualTo("theirs");
		else
			requireThat(Files.notExists(outside), "outsideMissing").isTrue();
	}

	/**
	 * Checks that a path is a regular file, not a link to one, with a content.
	 *
	 * @param file    the path
	 * @param content the content
	 * @throws IOException if the file cannot be read
	 */
	private static void requireRegularFile(Path file, String content) throws IOException
	{
		requireThat(Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS), "isRegularFile").isTrue();
		requireThat(Files.readString(file, UTF_8), "content").isEqualTo(content);
	}

	/**
	 * Checks that a folder holds nothing.
	 *
	 * @param folder the folder
	 * @throws IOException if the folder cannot be listed
	 */
	private static void requireEmpty(Path folder) throws IOException
	{
		try (Stream<Path> entries = Files.list(folder))
		{
			requireThat(entries.toList(), "entries").isEmpty();
		}
	}
}
