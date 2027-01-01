package com.holdmyspot.cat.common.test;

import static com.holdmyspot.cat.common.test.SessionHarnesses.HARNESS_A;
import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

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
import java.time.Instant;
import java.util.Optional;
import java.util.stream.Stream;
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
					() -> swapForLink(session.directory(), moved, link, outside), () -> {});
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
					() -> swapForLink(session.directory(), moved, link, outside),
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
	 * Moves a folder away and puts a link in its place.
	 *
	 * @param folder the folder
	 * @param moved  where to move it
	 * @param link   the kind of link
	 * @param target the folder that the link leads to
	 * @throws UncheckedIOException if the folder cannot be moved or the link cannot be created
	 */
	private static void swapForLink(Path folder, Path moved, FolderLink link, Path target)
	{
		try
		{
			Files.move(folder, moved);
			link.create(folder, target);
		}
		catch (IOException e)
		{
			throw new UncheckedIOException(e);
		}
	}

	/**
	 * Undoes {@link #swapForLink(Path, Path, FolderLink, Path)}.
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
