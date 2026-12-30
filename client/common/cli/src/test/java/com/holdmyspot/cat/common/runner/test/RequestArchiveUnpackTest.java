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
import java.nio.file.Files;
import java.nio.file.Path;
import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream;
import org.apache.commons.compress.archivers.tar.TarConstants;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;

/**
 * Tests the links that a receiver accepts when it unpacks a request archive.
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
