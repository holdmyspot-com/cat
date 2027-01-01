package com.holdmyspot.cat.common.test;

import static com.holdmyspot.cat.common.test.SessionHarnesses.HARNESS_A;
import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.common.LinkRefusedException;
import com.holdmyspot.cat.common.LinkedSessionFolderException;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.SessionDirectory;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.GitProjects;
import com.holdmyspot.cat.common.fakes.test.Yielding;
import com.holdmyspot.cat.common.secrets.SessionDirectorySecrets;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;
import org.testng.SkipException;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import tools.jackson.databind.json.JsonMapper;

/**
 * Tests what {@link SessionDirectory} creates and changes when a link stands where one of its files or folders belongs.
 * A session that runs in a sandbox can put such a link below its project, so each test checks what lies outside the
 * project.
 */
public final class SessionDirectoryLinkTest
{
	private static final String SESSION_ID = "9b0f6a52-3c1d-4f0e-8d7a-5e2b1c4a7f90";

	/**
	 * Creates a test instance.
	 */
	public SessionDirectoryLinkTest()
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
	 * Verifies that opening a session whose directory is a link creates a real directory, creates nothing where the
	 * link led, and tells the user about the link.
	 *
	 * @param link the kind of link
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test(dataProvider = "folderLinks")
	public void openReplacesLinkedSessionFolder(FolderLink link) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-session-link-"));
			Path project = Files.createDirectory(root.resolve("project"));
			Files.createDirectories(project.resolve(".cat/sessions"));
			Path outside = Files.createDirectory(root.resolve("outside"));
			Path directory = project.resolve(".cat/sessions/" + SESSION_ID);
			link.create(directory, outside);

			SessionDirectory session = openSession(project);

			requireEmpty(outside);
			requireThat(Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS), "directoryIsFolder").isTrue();
			requireThat(session.temp(), "temp").isDirectory();
			requireThat(Files.isRegularFile(session.marker(), LinkOption.NOFOLLOW_LINKS), "markerIsFile").isTrue();
			requireThat(session.linkNotice().orElse(""), "linkNotice").contains(directory.toString());
		}
	}

	/**
	 * Verifies that a project that is named by its Windows short name is opened as the project itself: the session's
	 * directory is in it, and a link there is the only link that is removed and named, under the name that the caller
	 * used.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void openReachesProjectByShortName() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-session-link-")).toRealPath();
			Path project = Files.createDirectory(root.resolve("longprojectname"));
			// The short name that Windows gives the first such name in a directory, on a volume that makes short names
			Path shortProject = root.resolve("LONGPR~1");
			if (!Files.isDirectory(shortProject))
				throw new SkipException("The file system gives the names in " + root + " no short names");
			Path directory = Files.createDirectories(project.resolve(".cat/sessions/" + SESSION_ID));
			Path outside = Files.createDirectory(root.resolve("outside"));
			WindowsJunctions.create(directory.resolve("temp"), outside);

			SessionDirectory session = openSession(shortProject);

			requireEmpty(outside);
			requireThat(Files.isDirectory(directory.resolve("temp"), LinkOption.NOFOLLOW_LINKS), "tempIsFolder").
				isTrue();
			requireThat(directory.resolve("session.json"), "marker").isRegularFile();
			requireThat(session.linkNotice(), "linkNotice").isEqualTo(Optional.of("CAT removed a link at " +
				shortProject.resolve(".cat/sessions/" + SESSION_ID + "/temp") +
				" and left what it led to unchanged."));
		}
	}

	/**
	 * Verifies that opening a session whose temporary directory is a link creates a real directory and creates nothing
	 * where the link led.
	 *
	 * @param link the kind of link
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test(dataProvider = "folderLinks")
	public void openReplacesLinkedTempFolder(FolderLink link) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-session-link-"));
			Path project = Files.createDirectory(root.resolve("project"));
			Path directory = Files.createDirectories(project.resolve(".cat/sessions/" + SESSION_ID));
			Path outside = Files.createDirectory(root.resolve("outside"));
			Path temp = directory.resolve("temp");
			link.create(temp, outside);

			SessionDirectory session = openSession(project);

			requireEmpty(outside);
			requireThat(Files.isDirectory(temp, LinkOption.NOFOLLOW_LINKS), "tempIsFolder").isTrue();
			requireThat(session.linkNotice().orElse(""), "linkNotice").contains(temp.toString());
		}
	}

	/**
	 * Verifies that opening a session that removes a link and then fails names the removed link in the failure's
	 * message.
	 *
	 * @param link the kind of link
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test(dataProvider = "folderLinks")
	public void failedOpenNamesRemovedLinks(FolderLink link) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-session-link-"));
			Path project = Files.createDirectory(root.resolve("project"));
			Path directory = Files.createDirectories(project.resolve(".cat/sessions/" + SESSION_ID));
			Path outside = Files.createDirectory(root.resolve("outside"));
			Path temp = directory.resolve("temp");
			link.create(temp, outside);
			String failure = "";

			try
			{
				// An interrupted thread cannot write the marker's content
				SessionDirectorySecrets.getSessionDirectoryAccess().open(project, SESSION_ID, HARNESS_A,
					project.resolve("configuration"), Instant.parse("2026-01-01T00:00:00Z"), JsonMapper.builder().build(),
					Yielding.waiting(), GitProjects.IGNORING, _ -> Thread.currentThread().interrupt());
			}
			catch (IOException e)
			{
				failure = String.valueOf(e.getMessage());
			}
			finally
			{
				// Cleared so that the interrupt reaches nothing else that runs on this thread
				Thread.interrupted();
			}

			requireThat(failure, "failure").
				contains("CAT removed a link at " + temp + " and left what it led to unchanged.");
		}
	}

	/**
	 * Verifies that opening a session of a project whose {@code .cat} or {@code .cat/sessions} is a link is refused by
	 * name, and creates nothing where the link leads.
	 *
	 * @param kept the folder that is a link, relative to the project
	 * @param link the kind of link
	 * @throws IOException if the link is refused
	 */
	@Test(dataProvider = "keptFolderLinks", expectedExceptions = LinkedSessionFolderException.class,
		expectedExceptionsMessageRegExp = ".*(\\.cat|sessions) is a link, and CAT writes nothing through it\\..*")
	public void openRefusesLinkedKeptFolder(String kept, FolderLink link) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-session-link-"));
			Path project = Files.createDirectory(root.resolve("project"));
			Path outside = Files.createDirectory(root.resolve("outside"));
			Path linked = project.resolve(kept);
			Files.createDirectories(linked.getParent());
			link.create(linked, outside);

			try
			{
				openSession(project);
			}
			finally
			{
				requireEmpty(outside);
			}
		}
	}

	/**
	 * Verifies that a session directory that is a link when the session ends keeps the rules files and rule copies where
	 * the link leads, and that the link is reported.
	 *
	 * @param link the kind of link
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test(dataProvider = "folderLinks", expectedExceptions = LinkRefusedException.class,
		expectedExceptionsMessageRegExp = ".* is a link, and CAT deletes nothing through it\\..*")
	public void rulesFilesBehindLinkStay(FolderLink link) throws IOException
	{
		// Requirement: R-W13
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-session-link-"));
			SessionDirectory session = openSession(Files.createDirectory(root.resolve("project")));
			Path copies = Files.createDirectories(session.ruleCopies());
			List<Path> theirs = List.of(copies.resolve("copy.md"), session.rulesFile(),
				session.subagentRulesFile("agent1"));
			for (Path file : theirs)
			{
				Files.createDirectories(file.getParent());
				Files.writeString(file, "theirs");
			}
			Path outside = root.resolve("outside");
			link.swapIn(session.directory(), outside, outside);

			try
			{
				session.deleteRulesFiles();
			}
			finally
			{
				for (Path file : theirs)
				{
					Path target = outside.resolve(session.directory().relativize(file));
					requireThat(target, "target").isRegularFile();
				}
			}
		}
	}

	/**
	 * Verifies that only its owner may read or write a session's marker.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void markerIsReadableByOwnerOnly() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-session-link-"));
			if (!root.getFileSystem().supportedFileAttributeViews().contains("posix"))
				throw new SkipException("The file system holds no POSIX permissions");

			SessionDirectory session = openSession(Files.createDirectory(root.resolve("project")));

			requireThat(PosixFilePermissions.toString(Files.getPosixFilePermissions(session.marker())),
				"permissions").isEqualTo("rw-------");
		}
	}

	/**
	 * Verifies that writing the main agent's rules file replaces a link at its path with the file, and leaves what the
	 * link led to as it was.
	 *
	 * @param targetExists {@code true} if the link leads to an existing file
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test(dataProvider = "targetStates")
	public void rulesFileLinkIsReplaced(boolean targetExists) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-session-link-"));
			SessionDirectory session = openSession(Files.createDirectory(root.resolve("project")));
			Path outside = root.resolve("outside.md");
			if (targetExists)
				Files.writeString(outside, "theirs", UTF_8);
			Files.createSymbolicLink(session.rulesFile(), outside);

			session.writeRulesFile("rules");

			requireUnchanged(outside, targetExists);
			requireRegularFile(session.rulesFile(), "rules");
		}
	}

	/**
	 * Verifies that writing a subagent's rules file replaces a link at its path with the file, and leaves what the link
	 * led to as it was.
	 *
	 * @param targetExists {@code true} if the link leads to an existing file
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test(dataProvider = "targetStates")
	public void subagentRulesFileLinkIsReplaced(boolean targetExists) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-session-link-"));
			SessionDirectory session = openSession(Files.createDirectory(root.resolve("project")));
			Path outside = root.resolve("outside.md");
			if (targetExists)
				Files.writeString(outside, "theirs", UTF_8);
			Path file = session.subagentRulesFile("agent1");
			Files.createDirectory(file.getParent());
			Files.createSymbolicLink(file, outside);

			session.writeSubagentRulesFile("agent1", "rules");

			requireUnchanged(outside, targetExists);
			requireRegularFile(file, "rules");
		}
	}

	/**
	 * Verifies that writing a rules file that is a second name of another file leaves the other file as it was.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void hardLinkedRulesFileIsReplaced() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-session-link-"));
			SessionDirectory session = openSession(Files.createDirectory(root.resolve("project")));
			Path outside = Files.writeString(root.resolve("outside.md"), "theirs", UTF_8);
			Files.createLink(session.rulesFile(), outside);

			session.writeRulesFile("rules");

			requireThat(Files.readString(outside, UTF_8), "outside").isEqualTo("theirs");
			requireRegularFile(session.rulesFile(), "rules");
		}
	}

	/**
	 * Verifies that a link in place of the folder of the subagents' rules files is replaced with a real folder, so that
	 * nothing is created where it led.
	 *
	 * @param link the kind of link
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test(dataProvider = "folderLinks")
	public void linkedSubagentsFolderIsReplaced(FolderLink link) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-session-link-"));
			SessionDirectory session = openSession(Files.createDirectory(root.resolve("project")));
			Path outside = Files.createDirectory(root.resolve("outside"));
			Path file = session.subagentRulesFile("agent1");
			link.create(file.getParent(), outside);

			session.writeSubagentRulesFile("agent1", "rules");

			requireEmpty(outside);
			requireRegularFile(file, "rules");
			requireThat(session.linkNotice().orElse(""), "linkNotice").contains(file.getParent().toString());
		}
	}

	/**
	 * Verifies that a session directory that is swapped for a link after its folders are checked, and before the rules
	 * file is written, gives the link's target no content.
	 *
	 * @param link the kind of link
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test(dataProvider = "folderLinks")
	public void swappedFolderReceivesNoContent(FolderLink link) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-session-link-"));
			SessionDirectory session = openSession(Files.createDirectory(root.resolve("project")));
			Path outside = Files.createDirectory(root.resolve("outside"));
			Path moved = root.resolve("moved");
			try
			{
				SessionDirectorySecrets.getSessionDirectoryAccess().writeRulesFile(session, "rules",
					() -> link.swapIn(session.directory(), moved, outside), () -> {});
				requireRegularFile(moved.resolve("rules.md"), "rules");
			}
			catch (IOException e)
			{
				// Windows reaches a file by its path, so it refuses the write once the path passes the link
				if (!Platform.current().isWindows())
					throw e;
			}
			requireEmpty(outside);
		}
	}

	/**
	 * Verifies that a session directory that is swapped for a link while the rules file is created, and swapped back
	 * before the new file is checked, gives the link's target no content.
	 *
	 * @param link the kind of link
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test(dataProvider = "folderLinks")
	public void swappedBackFolderReceivesNoContent(FolderLink link) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-session-link-"));
			SessionDirectory session = openSession(Files.createDirectory(root.resolve("project")));
			Path outside = Files.createDirectory(root.resolve("outside"));
			Path moved = root.resolve("moved");
			try
			{
				SessionDirectorySecrets.getSessionDirectoryAccess().writeRulesFile(session, "rules",
					() -> link.swapIn(session.directory(), moved, outside),
					() -> swapBack(session.directory(), moved));
				requireRegularFile(session.rulesFile(), "rules");
			}
			catch (IOException e)
			{
				// Windows reaches a file by its path, so it refuses the write once the file is missing at that path
				if (!Platform.current().isWindows())
					throw e;
			}
			finally
			{
				// Checked even if the write fails, because a write can fail after it has put content in the file
				requireNoContent(outside);
			}
		}
	}

	/**
	 * Verifies that creating an empty file through a temporary directory that is a link creates the file in a real
	 * directory, creates nothing where the link led, and returns a notice for the user that names the link.
	 *
	 * @param link the kind of link
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test(dataProvider = "folderLinks")
	public void createEmptyFileReplacesLinkedTemp(FolderLink link) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-session-link-"));
			Path project = Files.createDirectory(root.resolve("project"));
			Path directory = Files.createDirectories(project.resolve(".cat/sessions/" + SESSION_ID));
			Path outside = Files.createDirectory(root.resolve("outside"));
			Path temp = directory.resolve("temp");
			link.create(temp, outside);
			Path record = temp.resolve("record");

			Optional<String> notice = SessionDirectory.createEmptyFile(record, Yielding.waiting());

			requireEmpty(outside);
			requireRegularFile(record, "");
			requireThat(notice.orElse(""), "notice").contains(temp.toString());
		}
	}

	/**
	 * Returns each place of a link on the way to a temporary folder, with each kind of link.
	 *
	 * @return the link, the temporary folder, both relative to the test's folder, and the kind of link
	 */
	@DataProvider
	public Object[][] replacedTemporaryFolders()
	{
		return new Object[][]
		{
			{"tmp", "tmp", FolderLink.SYMBOLIC_LINK},
			{"tmp", "tmp", FolderLink.JUNCTION},
			{"parent", "parent/tmp", FolderLink.SYMBOLIC_LINK},
			{"parent", "parent/tmp", FolderLink.JUNCTION}
		};
	}

	/**
	 * Verifies that creating an empty file in a temporary folder outside every session, when a link that the user can
	 * replace stands on the way to the folder, is refused by name and creates nothing where the link leads.
	 *
	 * @param linkName  the link, relative to the test's folder
	 * @param temporary the temporary folder, relative to the test's folder
	 * @param link      the kind of link
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test(dataProvider = "replacedTemporaryFolders")
	public void createEmptyFileRefusesReplacedFolder(String linkName, String temporary, FolderLink link)
		throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-session-link-")).toRealPath();
			Path outside = Files.createDirectory(root.resolve("outside"));
			link.create(root.resolve(linkName), outside);
			// The folder that the link leads to holds the rest of the path, so that a write through the link would succeed
			Path reached = Files.createDirectories(outside.resolve(Path.of(linkName).relativize(Path.of(temporary))));
			String refusal = "";

			try
			{
				SessionDirectory.createEmptyFile(root.resolve(temporary).resolve("record"), Yielding.waiting());
			}
			catch (IOException e)
			{
				refusal = e.getMessage();
			}

			requireEmpty(reached);
			requireThat(refusal, "refusal").
				contains(root.resolve(linkName) + " is a link, and CAT writes nothing through it.");
		}
	}

	/**
	 * Verifies that creating an empty file in a temporary folder whose path passes a link in a folder that the user
	 * cannot write, as {@code /tmp} of macOS does, creates the file where the link leads.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void createEmptyFileFollowsFixedLink() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-session-link-")).toRealPath();
			if (!root.getFileSystem().supportedFileAttributeViews().contains("posix"))
				throw new SkipException("The test cannot make a folder that its user cannot write without POSIX permissions");
			Path real = Files.createDirectory(root.resolve("real"));
			Path fixed = Files.createDirectory(root.resolve("fixed"));
			Path link = Files.createSymbolicLink(fixed.resolve("tmp"), real);
			Set<PosixFilePermission> writable = Files.getPosixFilePermissions(fixed);
			Files.setPosixFilePermissions(fixed, PosixFilePermissions.fromString("r-x------"));
			try
			{
				requireThat(PosixFilePermissions.toString(Files.getPosixFilePermissions(fixed)), "permissions").
					isEqualTo("r-x------");
				if (Files.isWritable(fixed))
					throw new SkipException("This user can write a folder whose permissions grant no writing");

				SessionDirectory.createEmptyFile(link.resolve("record"), Yielding.waiting());

				requireRegularFile(real.resolve("record"), "");
			}
			finally
			{
				Files.setPosixFilePermissions(fixed, writable);
			}
		}
	}

	/**
	 * Verifies that creating an empty file outside every session, when a link stands at the file's own name, replaces
	 * the link with the file, creates nothing where the link led, and returns a notice that names the link.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void createEmptyFileReplacesLinkedName() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-session-link-")).toRealPath();
			Path temporary = Files.createDirectory(root.resolve("tmp"));
			Path outside = root.resolve("outside");
			Path record = Files.createSymbolicLink(temporary.resolve("record"), outside);

			Optional<String> notice = SessionDirectory.createEmptyFile(record, Yielding.waiting());

			requireRegularFile(record, "");
			requireThat(Files.notExists(outside), "outsideMissing").isTrue();
			requireThat(notice.orElse(""), "notice").contains(record.toString());
		}
	}

	/**
	 * Undoes {@link FolderLink#swapIn(Path, Path, Path)}.
	 *
	 * @param folder the path that holds the link
	 * @param moved  the folder that was moved away
	 * @throws UncheckedIOException if the link cannot be removed or the folder cannot be moved
	 */
	private static void swapBack(Path folder, Path moved)
	{
		try
		{
			Files.delete(folder);
			Files.move(moved, folder);
		}
		catch (IOException e)
		{
			throw new UncheckedIOException(e);
		}
	}

	/**
	 * Opens a session of a project.
	 *
	 * @param project the project
	 * @return the session directory
	 * @throws IOException if the directory cannot be created
	 */
	private static SessionDirectory openSession(Path project) throws IOException
	{
		return GitProjects.openSession(project, SESSION_ID, HARNESS_A, project.resolve("configuration"),
			Instant.parse("2026-01-01T00:00:00Z"), JsonMapper.builder().build());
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
	 * Checks that no file of a folder holds content. Windows can leave the empty file that it created through a link.
	 *
	 * @param folder the folder
	 * @throws IOException if the folder or a file cannot be read
	 */
	private static void requireNoContent(Path folder) throws IOException
	{
		try (Stream<Path> entries = Files.list(folder))
		{
			for (Path entry : entries.toList())
				requireThat(Files.size(entry), "size").isEqualTo(0L);
		}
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
