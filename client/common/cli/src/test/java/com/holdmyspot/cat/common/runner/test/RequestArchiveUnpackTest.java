package com.holdmyspot.cat.common.runner.test;

import static java.nio.charset.StandardCharsets.UTF_8;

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
import org.testng.annotations.Test;

/**
 * Tests the links that a receiver accepts when it unpacks a request archive.
 */
public final class RequestArchiveUnpackTest
{
	/**
	 * Verifies that a workspace link whose target does not exist is refused when the target names another link of the
	 * workspace in another letter case, so that it would leave the workspace on a file system that ignores case.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test(expectedExceptions = IOException.class, expectedExceptionsMessageRegExp = ".*some file system takes as one.*")
	public void refusesLinkNamedInOtherCase() throws IOException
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
				writeLink(archive, "workspace/.cat/tests", "../d/a/../payload");
			}

			RequestArchive.unpack(source, Files.createDirectory(root.resolve("session")), RequestLimits.UNBOUNDED);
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
