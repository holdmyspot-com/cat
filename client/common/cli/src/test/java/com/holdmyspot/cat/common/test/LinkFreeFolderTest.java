package com.holdmyspot.cat.common.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.common.LinkFreeFolder;
import com.holdmyspot.cat.common.LinkRefusedException;
import com.holdmyspot.cat.common.LinkedSessionFolderException;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.PortableFiles;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.Yielding;
import com.holdmyspot.cat.common.secrets.LinkFreeFolderSecrets;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.channels.ClosedByInterruptException;
import java.nio.file.AccessDeniedException;
import java.nio.file.DirectoryNotEmptyException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import org.testng.SkipException;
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
	 * Returns the ways in which entries are reached.
	 *
	 * @return {@code false} for the way of the platform, and {@code true} for reaching every entry by path
	 */
	@DataProvider
	public Object[][] entryAccesses()
	{
		return new Object[][]{{false}, {true}};
	}

	/**
	 * Returns each way in which entries are reached, with each kind of link to a folder.
	 *
	 * @return whether every entry is reached by path, and the kind of link
	 */
	@DataProvider
	public Object[][] entryAccessesAndLinks()
	{
		return new Object[][]
		{
			{false, FolderLink.SYMBOLIC_LINK},
			{false, FolderLink.JUNCTION},
			{true, FolderLink.SYMBOLIC_LINK},
			{true, FolderLink.JUNCTION}
		};
	}

	/**
	 * Returns each deletion with each way in which entries are reached and each kind of link to a folder.
	 *
	 * @return the deletion, whether every entry is reached by path, and the kind of link
	 */
	@DataProvider
	public Object[][] deletionsAccessesAndLinks()
	{
		List<Object[]> cases = new ArrayList<>();
		for (Deletion deletion : Deletion.values())
		{
			for (Object[] access : entryAccessesAndLinks())
				cases.add(new Object[]{deletion, access[0], access[1]});
		}
		return cases.toArray(new Object[0][]);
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
	 * Verifies that a session's folder that is swapped for a link after the file's content is written, and before the
	 * file gets its name, gives the file its name in the folder that was checked. Windows names a file by its path, so
	 * there CAT refuses the link.
	 *
	 * @param link the kind of link
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test(dataProvider = "folderLinks")
	public void createdFileIsNamedInCheckedFolder(FolderLink link) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-link-free-"));
			Path project = Files.createDirectory(root.resolve("project"));
			Path session = Files.createDirectories(project.resolve(SESSION));
			Path outside = Files.createDirectory(root.resolve("outside"));
			Path moved = root.resolve("moved");
			LinkFreeFolder folder = new LinkFreeFolder(project, Yielding.waiting());

			Exception refusal = null;
			try
			{
				LinkFreeFolderSecrets.getLinkFreeFolderAccess().createIfMissing(folder, session.resolve("session.json"),
					"ours".getBytes(UTF_8), _ -> {}, _ -> link.swapIn(session, moved, outside));
			}
			catch (LinkRefusedException e)
			{
				refusal = e;
			}

			if (Platform.current().isWindows())
				requireLinkRefused(refusal);
			else
			{
				requireThat(refusal, "refusal").isNull();
				requireRegularFile(moved.resolve("session.json"), "ours");
			}
			requireEmpty(outside);
		}
	}

	/**
	 * Verifies that where a complete file is named with a hard link by its path, as on Windows, a session's folder that
	 * is swapped for a link after the file is closed, and before it gets its name, is refused, and that nothing is
	 * created where the link leads.
	 *
	 * @param link the kind of link
	 * @throws IOException if the link is refused
	 */
	@Test(dataProvider = "folderLinks", expectedExceptions = LinkRefusedException.class,
		expectedExceptionsMessageRegExp = ".* is a link, and CAT writes nothing through it")
	public void hardLinkNamingRefusesSwappedFolder(FolderLink link) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-link-free-"));
			Path project = Files.createDirectory(root.resolve("project"));
			Path session = Files.createDirectories(project.resolve(SESSION));
			Path outside = Files.createDirectory(root.resolve("outside"));
			Path moved = root.resolve("moved");
			LinkFreeFolder folder = LinkFreeFolderSecrets.getLinkFreeFolderAccess().
				newByPathNamingByHardLink(project, Yielding.waiting());

			try
			{
				LinkFreeFolderSecrets.getLinkFreeFolderAccess().createIfMissing(folder, session.resolve("session.json"),
					"ours".getBytes(UTF_8), _ -> {}, _ -> link.swapIn(session, moved, outside));
			}
			finally
			{
				requireEmpty(outside);
			}
		}
	}

	/**
	 * Verifies that where a complete file is named with a hard link by its path, as on Windows, a file that is swapped
	 * for a link before it gets its name is refused, and that no file is created under that name.
	 *
	 * @throws IOException if the link is refused
	 */
	@Test(expectedExceptions = LinkRefusedException.class,
		expectedExceptionsMessageRegExp = ".* is a link, and CAT writes nothing through it")
	public void hardLinkNamingRefusesSwappedFile() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-link-free-"));
			Path project = Files.createDirectory(root.resolve("project"));
			Path session = Files.createDirectories(project.resolve(SESSION));
			Path outside = Files.writeString(root.resolve("outside.json"), "theirs", UTF_8);
			Path file = session.resolve("session.json");
			LinkFreeFolder folder = LinkFreeFolderSecrets.getLinkFreeFolderAccess().
				newByPathNamingByHardLink(project, Yielding.waiting());

			try
			{
				LinkFreeFolderSecrets.getLinkFreeFolderAccess().createIfMissing(folder, file, "ours".getBytes(UTF_8),
					_ -> {}, partial -> swapForFileLink(partial, outside));
			}
			finally
			{
				requireThat(Files.notExists(file, LinkOption.NOFOLLOW_LINKS), "fileIsMissing").isTrue();
				requireThat(Files.readString(outside, UTF_8), "outside").isEqualTo("theirs");
			}
		}
	}

	/**
	 * Verifies that a partial file that is swapped for a link before it is named leaves the file that the link leads to
	 * as it was, and does not make the created file a second name of it. Windows names a file by its path, so there CAT
	 * refuses the link.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void swappedPartialFileNamesNoOutsideFile() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-link-free-"));
			Path project = Files.createDirectory(root.resolve("project"));
			Path session = Files.createDirectories(project.resolve(SESSION));
			Path outside = Files.writeString(root.resolve("outside.json"), "theirs", UTF_8);
			Path file = session.resolve("session.json");
			LinkFreeFolder folder = new LinkFreeFolder(project, Yielding.waiting());

			Exception refusal = null;
			try
			{
				LinkFreeFolderSecrets.getLinkFreeFolderAccess().createIfMissing(folder, file, "ours".getBytes(UTF_8),
					_ -> {}, partial -> swapForFileLink(partial, outside));
			}
			catch (LinkRefusedException e)
			{
				refusal = e;
			}

			if (Platform.current().isWindows())
				requireLinkRefused(refusal);
			else
				requireThat(refusal, "refusal").isNull();
			requireThat(Files.readString(outside, UTF_8), "outside").isEqualTo("theirs");
			Files.writeString(outside, "changed", UTF_8);
			if (Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS))
				requireThat(Files.readString(file, UTF_8), "content").isNotEqualTo("changed");
		}
	}

	/**
	 * Verifies that a file that another process creates while the content is written is not replaced.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void createKeepsFileCreatedBeforeNaming() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-link-free-"));
			Path project = Files.createDirectory(root.resolve("project"));
			Path file = project.resolve(SESSION + "/session.json");
			LinkFreeFolder folder = new LinkFreeFolder(project, Yielding.waiting());

			LinkFreeFolderSecrets.getLinkFreeFolderAccess().createIfMissing(folder, file, "ours".getBytes(UTF_8),
				_ -> {}, _ -> writeFile(file, "theirs"));

			requireRegularFile(file, "theirs");
		}
	}

	/**
	 * Verifies that a session's folder that is swapped for a link after an empty file is created leaves the file in the
	 * folder that was checked, and creates nothing where the link leads. Windows moves no folder that holds an open file,
	 * so there the swap is refused.
	 *
	 * @param link the kind of link
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test(dataProvider = "folderLinks")
	public void emptyFileIsCreatedInCheckedFolder(FolderLink link) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-link-free-"));
			Path project = Files.createDirectory(root.resolve("project"));
			Path session = Files.createDirectories(project.resolve(SESSION));
			Path outside = Files.createDirectory(root.resolve("outside"));
			Path moved = root.resolve("moved");
			LinkFreeFolder folder = new LinkFreeFolder(project, Yielding.waiting());

			Exception refusal = null;
			try
			{
				LinkFreeFolderSecrets.getLinkFreeFolderAccess().createEmptyIfMissing(folder, session.resolve("record"),
					() -> link.swapIn(session, moved, outside));
			}
			catch (UncheckedIOException e)
			{
				refusal = e;
			}

			if (Platform.current().isWindows())
				requireSwapRefusedByWindows(refusal);
			else
			{
				requireThat(refusal, "refusal").isNull();
				requireRegularFile(moved.resolve("record"), "");
			}
			requireEmpty(outside);
		}
	}

	/**
	 * Verifies that every write of one instance goes to the project folder that its first write reached, although the
	 * link that names the project leads elsewhere afterwards.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void laterWritesStayInFirstResolvedProject() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-link-free-"));
			Path first = Files.createDirectory(root.resolve("first"));
			Path second = Files.createDirectory(root.resolve("second"));
			Path project = Files.createSymbolicLink(root.resolve("project"), first);
			Path file = project.resolve(SESSION + "/rules.md");
			LinkFreeFolder folder = new LinkFreeFolder(project, Yielding.waiting());
			folder.write(file, "earlier".getBytes(UTF_8));
			Files.delete(project);
			Files.createSymbolicLink(project, second);

			folder.write(file, "later".getBytes(UTF_8));

			requireRegularFile(first.resolve(SESSION + "/rules.md"), "later");
			requireEmpty(second);
		}
	}

	/**
	 * Verifies that where entries are reached by path, and a hard link can follow a link, a file is created under its
	 * own name, readable and writable by its owner only.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void byPathCreatesFileUnderItsName() throws IOException
	{
		requireNotWindows();
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-link-free-"));
			Path project = Files.createDirectory(root.resolve("project"));
			Path file = project.resolve(SESSION + "/session.json");
			LinkFreeFolder folder = LinkFreeFolderSecrets.getLinkFreeFolderAccess().newByPath(project, Yielding.waiting());
			List<Path> created = new ArrayList<>();

			LinkFreeFolderSecrets.getLinkFreeFolderAccess().createIfMissing(folder, file, "ours".getBytes(UTF_8),
				created::add, _ -> {});

			requireRegularFile(file, "ours");
			requireThat(created.stream().map(Path::getFileName).toList(), "created").
				isEqualTo(List.of(file.getFileName()));
			requireThat(PosixFilePermissions.toString(Files.getPosixFilePermissions(file)), "permissions").
				isEqualTo("rw-------");
		}
	}

	/**
	 * Verifies that where entries are reached by path, a session's folder that is swapped for a link after the empty
	 * file is created gives the link's target no file. Windows moves no folder that holds an open file, so there the swap
	 * is refused; elsewhere CAT refuses the link.
	 *
	 * @param link the kind of link
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test(dataProvider = "folderLinks")
	public void byPathRefusesSwappedFolder(FolderLink link) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-link-free-"));
			Path project = Files.createDirectory(root.resolve("project"));
			Path session = Files.createDirectories(project.resolve(SESSION));
			Path outside = Files.createDirectory(root.resolve("outside"));
			Path moved = root.resolve("moved");
			LinkFreeFolder folder = LinkFreeFolderSecrets.getLinkFreeFolderAccess().newByPath(project, Yielding.waiting());

			Exception refusal = null;
			try
			{
				LinkFreeFolderSecrets.getLinkFreeFolderAccess().createIfMissing(folder, session.resolve("session.json"),
					"ours".getBytes(UTF_8), _ -> link.swapIn(session, moved, outside), _ -> {});
			}
			catch (IOException | UncheckedIOException e)
			{
				refusal = e;
			}

			if (Platform.current().isWindows())
				requireSwapRefusedByWindows(refusal);
			else
				requireLinkRefused(refusal);
			requireEmpty(outside);
		}
	}

	/**
	 * Verifies that where entries are reached by path, a new file that is swapped for a link before it is checked leaves
	 * the file that the link leads to as it was.
	 *
	 * @throws IOException if the write is refused
	 */
	@Test(expectedExceptions = LinkRefusedException.class,
		expectedExceptionsMessageRegExp = ".* is a link, and CAT writes nothing through it")
	public void byPathRefusesSwappedFile() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-link-free-"));
			Path project = Files.createDirectory(root.resolve("project"));
			Path outside = Files.writeString(root.resolve("outside.json"), "theirs", UTF_8);
			LinkFreeFolder folder = LinkFreeFolderSecrets.getLinkFreeFolderAccess().newByPath(project, Yielding.waiting());

			try
			{
				LinkFreeFolderSecrets.getLinkFreeFolderAccess().createIfMissing(folder,
					project.resolve(SESSION + "/session.json"), "ours".getBytes(UTF_8),
					created -> swapForFileLink(created, outside), _ -> {});
			}
			finally
			{
				requireThat(Files.readString(outside, UTF_8), "outside").isEqualTo("theirs");
			}
		}
	}

	/**
	 * Verifies that a session's folder that is swapped for a link before it is opened is refused, and that nothing is
	 * created where the link leads.
	 *
	 * @param byPath indicates whether every entry is reached by path
	 * @param link   the kind of link
	 * @throws IOException if the link is refused
	 */
	@Test(dataProvider = "entryAccessesAndLinks", expectedExceptions = LinkRefusedException.class,
		expectedExceptionsMessageRegExp = ".* is a link, and CAT writes nothing through it")
	public void folderSwappedBeforeOpenIsRefused(boolean byPath, FolderLink link) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-link-free-"));
			Path project = Files.createDirectory(root.resolve("project"));
			Path session = Files.createDirectories(project.resolve(SESSION));
			Path outside = Files.createDirectory(root.resolve("outside"));
			Path moved = root.resolve("moved");
			LinkFreeFolder folder = newFolder(project, byPath);

			try
			{
				LinkFreeFolderSecrets.getLinkFreeFolderAccess().createFolder(folder, session.resolve("temp"), opened ->
				{
					if (opened.equals(session))
						link.swapIn(session, moved, outside);
				});
			}
			finally
			{
				requireEmpty(outside);
			}
		}
	}

	/**
	 * Verifies that a folder that is gone after it was created, as when a link took its place and was removed again, is
	 * refused.
	 *
	 * @param byPath indicates whether every entry is reached by path
	 * @throws IOException if the folder is refused
	 */
	@Test(dataProvider = "entryAccesses", expectedExceptions = LinkRefusedException.class,
		expectedExceptionsMessageRegExp = ".* is missing after it was created, and CAT writes nothing into it")
	public void folderDeletedAfterCreationIsRefused(boolean byPath) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-link-free-"));
			Path project = Files.createDirectory(root.resolve("project"));
			Path session = project.resolve(SESSION);
			LinkFreeFolder folder = newFolder(project, byPath);

			LinkFreeFolderSecrets.getLinkFreeFolderAccess().createFolder(folder, session, opened ->
			{
				if (opened.equals(session))
					delete(session);
			});
		}
	}

	/**
	 * Verifies that a file that is swapped for a link before it is read is refused, and that the file that the link leads
	 * to stays as it was.
	 *
	 * @param byPath indicates whether every entry is reached by path
	 * @throws IOException if the link is refused
	 */
	@Test(dataProvider = "entryAccesses", expectedExceptions = LinkRefusedException.class,
		expectedExceptionsMessageRegExp = ".* is a link, and CAT writes nothing through it")
	public void fileSwappedBeforeReadIsRefused(boolean byPath) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-link-free-"));
			Path project = Files.createDirectory(root.resolve("project"));
			Path session = Files.createDirectories(project.resolve(SESSION));
			Path file = Files.writeString(session.resolve("rules.md"), "earlier", UTF_8);
			Path outside = Files.writeString(root.resolve("outside.md"), "theirs", UTF_8);
			LinkFreeFolder folder = newFolder(project, byPath);

			try
			{
				LinkFreeFolderSecrets.getLinkFreeFolderAccess().rewrite(folder, file,
					_ -> Optional.of("ours".getBytes(UTF_8)), () -> swapForFileLink(file, outside), _ -> {});
			}
			finally
			{
				requireThat(Files.readString(outside, UTF_8), "outside").isEqualTo("theirs");
			}
		}
	}

	/**
	 * Verifies that a new file that is swapped for a second name of an outside file, before a changed file gets its
	 * content, does not change who may read or write the outside file.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void rewriteKeepsModeOfHardLinkedFile() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-link-free-"));
			if (!root.getFileSystem().supportedFileAttributeViews().contains("posix"))
				throw new SkipException("The file system holds no POSIX permissions");
			Path project = Files.createDirectory(root.resolve("project"));
			Path session = Files.createDirectories(project.resolve(SESSION));
			Path file = Files.writeString(session.resolve("rules.md"), "earlier", UTF_8);
			Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rw-r--r--"));
			Path outside = Files.writeString(root.resolve("outside.md"), "theirs", UTF_8);
			Files.setPosixFilePermissions(outside, PosixFilePermissions.fromString("rw-------"));
			LinkFreeFolder folder = new LinkFreeFolder(project, Yielding.waiting());

			LinkFreeFolderSecrets.getLinkFreeFolderAccess().rewrite(folder, file,
				_ -> Optional.of("ours".getBytes(UTF_8)), () -> {}, created -> swapForHardLink(created, outside));

			requireThat(PosixFilePermissions.toString(Files.getPosixFilePermissions(outside)), "permissions").
				isEqualTo("rw-------");
			requireThat(Files.readString(outside, UTF_8), "outside").isEqualTo("theirs");
		}
	}

	/**
	 * Verifies that a file that cannot be written after it was created under its name does not stay, so that a later
	 * call writes it.
	 *
	 * @throws IOException if the write fails
	 */
	@Test(expectedExceptions = ClosedByInterruptException.class)
	public void byPathRemovesFileThatCannotBeWritten() throws IOException
	{
		requireNotWindows();
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-link-free-"));
			Path project = Files.createDirectory(root.resolve("project"));
			Path file = project.resolve(SESSION + "/session.json");
			LinkFreeFolder folder = LinkFreeFolderSecrets.getLinkFreeFolderAccess().newByPath(project, Yielding.waiting());

			try
			{
				// An interrupted thread's next write to a file fails
				LinkFreeFolderSecrets.getLinkFreeFolderAccess().createIfMissing(folder, file, "ours".getBytes(UTF_8),
					_ -> Thread.currentThread().interrupt(), _ -> {});
			}
			finally
			{
				// Cleared so that the interrupt reaches nothing else that runs on this thread
				Thread.interrupted();
				requireThat(Files.notExists(file, LinkOption.NOFOLLOW_LINKS), "fileIsMissing").isTrue();
			}
		}
	}

	/**
	 * Verifies that deleting a folder deletes its files, its read-only entries and the links that it holds, and keeps
	 * what those links lead to.
	 *
	 * @param byPath indicates whether every entry is reached by path
	 * @param link   the kind of link to a folder
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test(dataProvider = "entryAccessesAndLinks")
	public void deletionKeepsWhatLinksLeadTo(boolean byPath, FolderLink link) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-link-free-"));
			Path project = Files.createDirectory(root.resolve("project"));
			Path temporary = Files.createDirectories(project.resolve(SESSION).resolve("temp"));
			Path outside = Files.createDirectory(root.resolve("outside"));
			Path theirs = Files.writeString(outside.resolve("theirs"), "theirs", UTF_8);
			Path nested = Files.createDirectory(temporary.resolve("nested"));
			link.create(nested.resolve("folder-link"), outside);
			Files.createSymbolicLink(nested.resolve("file-link"), theirs);
			PortableFiles.setReadOnly(Files.writeString(nested.resolve("read-only"), "ours", UTF_8));
			PortableFiles.setReadOnly(nested);

			newFolder(project, byPath).deleteRecursively(temporary);

			requireThat(Files.exists(temporary, LinkOption.NOFOLLOW_LINKS), "temporaryExists").isFalse();
			requireRegularFile(theirs, "theirs");
		}
	}

	/**
	 * Verifies that a link at the entry to delete is deleted itself, and that what it leads to stays.
	 *
	 * @param deletion the deletion
	 * @param byPath   indicates whether every entry is reached by path
	 * @param link     the kind of link
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test(dataProvider = "deletionsAccessesAndLinks")
	public void linkAtDeletedEntryIsNotFollowed(Deletion deletion, boolean byPath, FolderLink link) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-link-free-"));
			Path project = Files.createDirectory(root.resolve("project"));
			Path session = Files.createDirectories(project.resolve(SESSION));
			Path outside = Files.createDirectory(root.resolve("outside"));
			Path theirs = Files.writeString(outside.resolve("theirs"), "theirs", UTF_8);
			Path entry = session.resolve("temp");
			link.create(entry, outside);

			deletion.delete(newFolder(project, byPath), entry);

			requireThat(Files.exists(entry, LinkOption.NOFOLLOW_LINKS), "entryExists").isFalse();
			requireRegularFile(theirs, "theirs");
		}
	}

	/**
	 * Verifies that a deletion is refused when a folder above the entry is a link.
	 *
	 * @param deletion the deletion
	 * @param byPath   indicates whether every entry is reached by path
	 * @param link     the kind of link
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test(dataProvider = "deletionsAccessesAndLinks", expectedExceptions = LinkRefusedException.class,
		expectedExceptionsMessageRegExp = ".* is a link, and CAT deletes nothing through it\\..*")
	public void linkAboveDeletedEntryRefusesDeletion(Deletion deletion, boolean byPath, FolderLink link)
		throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-link-free-"));
			Path project = Files.createDirectory(root.resolve("project"));
			Path session = Files.createDirectories(project.resolve(SESSION));
			Path outside = Files.createDirectory(root.resolve("outside"));
			Path theirs = Files.writeString(Files.createDirectory(outside.resolve("nested")).resolve("theirs"), "theirs",
				UTF_8);
			link.create(session.resolve("temp"), outside);

			try
			{
				deletion.delete(newFolder(project, byPath), session.resolve("temp/nested"));
			}
			finally
			{
				requireRegularFile(theirs, "theirs");
			}
		}
	}

	/**
	 * Verifies that a deletion is refused when {@code .cat} or {@code .cat/sessions} above the entry are links.
	 *
	 * @param kept the folder that is a link, relative to the project
	 * @param link the kind of link
	 * @throws IOException if the deletion is refused
	 */
	@Test(dataProvider = "keptFolderLinks", expectedExceptions = LinkedSessionFolderException.class)
	public void linkedSessionFolderRefusesDeletion(String kept, FolderLink link) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-link-free-"));
			Path project = Files.createDirectory(root.resolve("project"));
			Path outside = Files.createDirectory(root.resolve("outside"));
			Path theirs = Files.createDirectories(outside.resolve(Path.of(kept).relativize(Path.of(SESSION))));
			Path linked = project.resolve(kept);
			Files.createDirectories(linked.getParent());
			link.create(linked, outside);

			try
			{
				new LinkFreeFolder(project, Yielding.waiting()).deleteRecursively(project.resolve(SESSION));
			}
			finally
			{
				requireThat(theirs, "theirs").isDirectory();
			}
		}
	}

	/**
	 * Verifies that a folder that is swapped for a link while its parent is being deleted loses nothing where the link
	 * leads.
	 *
	 * @param byPath indicates whether every entry is reached by path
	 * @param link   the kind of link
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test(dataProvider = "entryAccessesAndLinks", expectedExceptions = LinkRefusedException.class,
		expectedExceptionsMessageRegExp = ".* is a link, and CAT deletes nothing through it\\..*")
	public void folderSwappedDuringDeletionIsRefused(boolean byPath, FolderLink link) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-link-free-"));
			Path project = Files.createDirectory(root.resolve("project"));
			Path temporary = Files.createDirectories(project.resolve(SESSION).resolve("temp"));
			Path nested = Files.createDirectory(temporary.resolve("nested"));
			Path outside = Files.createDirectory(root.resolve("outside"));
			Path theirs = Files.writeString(outside.resolve("theirs"), "theirs", UTF_8);
			Path moved = root.resolve("moved");
			LinkFreeFolder folder = newFolder(project, byPath);

			try
			{
				LinkFreeFolderSecrets.getLinkFreeFolderAccess().deleteRecursively(folder, temporary, opened ->
				{
					if (opened.equals(nested))
						link.swapIn(nested, moved, outside);
				});
			}
			finally
			{
				requireRegularFile(theirs, "theirs");
			}
		}
	}

	/**
	 * Verifies that a folder that is swapped for a link while a folder below it is being deleted loses nothing where the
	 * link leads.
	 *
	 * @param byPath indicates whether every entry is reached by path
	 * @param link   the kind of link
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test(dataProvider = "entryAccessesAndLinks", expectedExceptions = LinkRefusedException.class,
		expectedExceptionsMessageRegExp = ".* is a link, and CAT deletes nothing through it\\..*")
	public void folderSwappedAboveDeletionLosesNothing(boolean byPath, FolderLink link) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-link-free-"));
			Path project = Files.createDirectory(root.resolve("project"));
			Path temporary = Files.createDirectories(project.resolve(SESSION).resolve("temp"));
			Path nested = Files.createDirectory(temporary.resolve("nested"));
			Files.writeString(nested.resolve("ours"), "ours", UTF_8);
			Path outside = Files.createDirectory(root.resolve("outside"));
			Path theirs = Files.writeString(Files.createDirectory(outside.resolve("nested")).resolve("ours"), "theirs",
				UTF_8);
			Path moved = root.resolve("moved");
			LinkFreeFolder folder = newFolder(project, byPath);

			try
			{
				LinkFreeFolderSecrets.getLinkFreeFolderAccess().deleteRecursively(folder, temporary, opened ->
				{
					if (opened.equals(nested))
						link.swapIn(temporary, moved, outside);
				});
			}
			finally
			{
				requireRegularFile(theirs, "theirs");
			}
		}
	}

	/**
	 * Verifies that deleting a single entry keeps a folder that is not empty, and names it.
	 *
	 * @param byPath indicates whether every entry is reached by path
	 * @throws IOException if the folder is not empty
	 */
	@Test(dataProvider = "entryAccesses", expectedExceptions = DirectoryNotEmptyException.class,
		expectedExceptionsMessageRegExp = ".*temp")
	public void deleteKeepsFolderThatIsNotEmpty(boolean byPath) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-link-free-"));
			Path project = Files.createDirectory(root.resolve("project"));
			Path temporary = Files.createDirectories(project.resolve(SESSION).resolve("temp"));
			Path ours = Files.writeString(temporary.resolve("ours"), "ours", UTF_8);

			try
			{
				newFolder(project, byPath).delete(temporary);
			}
			finally
			{
				requireRegularFile(ours, "ours");
			}
		}
	}

	/**
	 * Skips a test of the way that Windows does not use.
	 */
	private static void requireNotWindows()
	{
		if (Platform.current().isWindows())
			throw new SkipException("Windows names a complete file with a hard link, which follows no link");
	}

	/**
	 * Replaces a file with a link to another file.
	 *
	 * @param file   the file
	 * @param target the file that the link leads to
	 * @throws UncheckedIOException if the file cannot be replaced
	 */
	private static void swapForFileLink(Path file, Path target)
	{
		try
		{
			Files.delete(file);
			Files.createSymbolicLink(file, target);
		}
		catch (IOException e)
		{
			throw new UncheckedIOException(e);
		}
	}

	/**
	 * Replaces a file with a second name of another file.
	 *
	 * @param file   the file
	 * @param target the file that gets a second name
	 * @throws UncheckedIOException if the file cannot be replaced
	 */
	private static void swapForHardLink(Path file, Path target)
	{
		try
		{
			Files.delete(file);
			Files.createLink(file, target);
		}
		catch (IOException e)
		{
			throw new UncheckedIOException(e);
		}
	}

	/**
	 * Deletes an empty folder.
	 *
	 * @param folder the folder
	 * @throws UncheckedIOException if the folder cannot be deleted
	 */
	private static void delete(Path folder)
	{
		try
		{
			Files.delete(folder);
		}
		catch (IOException e)
		{
			throw new UncheckedIOException(e);
		}
	}

	/**
	 * Creates the access to a project's files.
	 *
	 * @param project the project folder
	 * @param byPath  indicates whether the access reaches every entry by path
	 * @return the access
	 */
	private static LinkFreeFolder newFolder(Path project, boolean byPath)
	{
		if (byPath)
			return LinkFreeFolderSecrets.getLinkFreeFolderAccess().newByPath(project, Yielding.waiting());
		return new LinkFreeFolder(project, Yielding.waiting());
	}

	/**
	 * Checks that CAT refused a link.
	 *
	 * @param failure how the write during which the link was swapped in failed, or {@code null} if it did not fail
	 */
	private static void requireLinkRefused(Exception failure)
	{
		requireThat(failure, "failure").isInstanceOf(LinkRefusedException.class);
		requireThat(failure.getMessage(), "message").endsWith(" is a link, and CAT writes nothing through it");
	}

	/**
	 * Checks that Windows refused to move a folder that held an open file.
	 *
	 * @param failure how the write during which the move was attempted failed, or {@code null} if it did not fail
	 */
	private static void requireSwapRefusedByWindows(Exception failure)
	{
		requireThat(failure, "failure").isInstanceOf(UncheckedIOException.class);
		requireThat(failure.getCause(), "cause").isInstanceOf(AccessDeniedException.class);
	}

	/**
	 * Writes a file.
	 *
	 * @param file    the file
	 * @param content the content
	 * @throws UncheckedIOException if the file cannot be written
	 */
	private static void writeFile(Path file, String content)
	{
		try
		{
			Files.writeString(file, content, UTF_8);
		}
		catch (IOException e)
		{
			throw new UncheckedIOException(e);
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

	/**
	 * The ways in which {@link LinkFreeFolder} deletes.
	 */
	private enum Deletion
	{
		/**
		 * A file, a link, or a folder with its contents.
		 */
		RECURSIVE,
		/**
		 * The contents of a folder.
		 */
		CONTENTS,
		/**
		 * A file, a link or an empty folder.
		 */
		SINGLE_ENTRY;

		/**
		 * Deletes an entry this way.
		 *
		 * @param folder the access to the project's files
		 * @param entry  the entry
		 * @throws IOException if the entry cannot be deleted
		 */
		void delete(LinkFreeFolder folder, Path entry) throws IOException
		{
			switch (this)
			{
				case RECURSIVE -> folder.deleteRecursively(entry);
				case CONTENTS -> folder.deleteContents(entry);
				case SINGLE_ENTRY -> folder.delete(entry);
			}
		}
	}
}
