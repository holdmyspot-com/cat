package com.holdmyspot.cat.common.runner.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.TestJvmScope;
import com.holdmyspot.cat.common.runner.RequestArchive;
import com.holdmyspot.cat.common.runner.RequestLimits;
import java.io.IOException;
import java.io.OutputStream;
import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream;
import org.apache.commons.compress.archivers.tar.TarConstants;
import org.testng.SkipException;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;

/**
 * Tests the links that a receiver accepts when it unpacks a request archive, and what checking the entries against
 * them costs.
 */
public final class RequestArchiveUnpackTest
{
	/**
	 * Supplies targets of a workspace link in which {@code ..} follows a name that leads to no existing directory.
	 *
	 * @return the targets
	 */
	@DataProvider
	public Object[][] parentsAfterMissingDirectory()
	{
		return new Object[][]
			{
				// Another letter case of the link d/A, which a file system that ignores case would follow
				{"../d/a/../payload"},
				// A name that the workspace lacks
				{"../missing/../payload"}
			};
	}

	/**
	 * Verifies that a workspace link whose target does not exist is refused when {@code ..} in it follows a name that
	 * leads to no existing directory, so that where {@code ..} leads is unknown.
	 *
	 * @param target the link's target
	 * @throws IOException if fixture I/O fails
	 */
	@Test(dataProvider = "parentsAfterMissingDirectory")
	public void refusesParentAfterMissingDirectory(String target) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
		     TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "unpack-")).toRealPath();
			Path source = root.resolve("request.tar");
			try (OutputStream bytes = Files.newOutputStream(source);
			     TarArchiveOutputStream archive = new TarArchiveOutputStream(bytes, UTF_8.name()))
			{
				writeLink(archive, "workspace/d/A", "..");
				writeLink(archive, "workspace/.cat/tests", target);
			}

			String refusal = "reaches \"..\" after";
			// A file system that ignores case follows d/a to the link d/A, which leads out of the workspace
			if (Platform.current().isWindows() && target.equals("../d/a/../payload"))
				refusal = "which lies outside the workspace";
			try
			{
				RequestArchive.unpack(source, Files.createDirectory(root.resolve("session")), RequestLimits.UNBOUNDED);
				throw new AssertionError("A link that may lead out of the workspace was unpacked");
			}
			catch (IOException e)
			{
				requireThat(e.getMessage(), "message").contains(refusal);
			}
		}
	}

	/**
	 * Verifies that checking that no entry passes through a link costs about one step for each entry and directory,
	 * not one for each level above each entry: unpacking 1,000 directories, 1,001 levels below the project, takes less
	 * than a second of the unpacking thread's user-mode CPU time, which about 1,000,000 climbing steps exceed. That time
	 * leaves out the kernel's work of creating the directories and the time that the thread waits, so that neither a slow
	 * file system nor other load on the machine counts against the limit.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void unpacksManyDeepEntries() throws IOException
	{
		if (!Platform.current().isLinux())
			throw new SkipException("This platform may not store a path of 2,000 bytes");
		try (TestJvmScope jvm = new TestJvmScope();
		     TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "unpack-")).toRealPath();
			Path source = root.resolve("request.tar");
			String deep = "project/" + "a/".repeat(1000);
			try (OutputStream bytes = Files.newOutputStream(source);
			     TarArchiveOutputStream archive = new TarArchiveOutputStream(bytes, UTF_8.name()))
			{
				for (int i = 0; i < 1000; ++i)
					writeLongNamedDirectory(archive, deep + "d" + i + "/");
				writeLink(archive, "project/link", "a");
			}
			Path session = Files.createDirectory(root.resolve("session"));
			ThreadMXBean threads = ManagementFactory.getThreadMXBean();
			Duration userTimeBefore = Duration.ofNanos(threads.getCurrentThreadUserTime());

			RequestArchive.unpack(source, session, RequestLimits.UNBOUNDED);

			Duration userTime = Duration.ofNanos(threads.getCurrentThreadUserTime()).minus(userTimeBefore);
			requireThat(userTime, "userTime").isLessThan(Duration.ofSeconds(1));
			requireThat(session.resolve(deep + "d999"), "lastDirectory").isDirectory();
		}
	}

	/**
	 * Writes a directory entry whose name of 100 bytes or more is in a GNU long-name entry, which the archive writer
	 * itself would write only after work that grows with the square of the name's length.
	 *
	 * @param archive the archive that receives the entries
	 * @param name    the directory's name, ending with {@code /}
	 * @throws IOException if the entries cannot be written
	 */
	private static void writeLongNamedDirectory(TarArchiveOutputStream archive, String name) throws IOException
	{
		byte[] content = (name + "\0").getBytes(UTF_8);
		TarArchiveEntry longName = new TarArchiveEntry("././@LongLink", TarConstants.LF_GNUTYPE_LONGNAME);
		longName.setSize(content.length);
		archive.putArchiveEntry(longName);
		archive.write(content);
		archive.closeArchiveEntry();
		// A reader takes the name from the long-name entry instead
		archive.putArchiveEntry(new TarArchiveEntry("x/"));
		archive.closeArchiveEntry();
	}

	/**
	 * Writes one symbolic-link entry.
	 *
	 * @param archive the archive that receives the entry
	 * @param name    the entry's name
	 * @param target  the link's target
	 * @throws IOException if the entry cannot be written
	 */
	private static void writeLink(TarArchiveOutputStream archive, String name, String target) throws IOException
	{
		TarArchiveEntry entry = new TarArchiveEntry(name, TarConstants.LF_SYMLINK);
		entry.setLinkName(target);
		archive.putArchiveEntry(entry);
		archive.closeArchiveEntry();
	}
}
