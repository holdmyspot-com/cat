package com.holdmyspot.cat.common.runner.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.TestJvmScope;
import com.holdmyspot.cat.common.runner.RequestArchive;
import com.holdmyspot.cat.common.runner.RequestLimits;
import com.holdmyspot.cat.common.runner.ResultProjectLinks;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Map.Entry;
import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream;
import org.apache.commons.compress.archivers.tar.TarConstants;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;

/**
 * Tests how many symbolic links one resolution of a link's target may follow, counting those that the targets of the
 * followed links pass through.
 */
public final class ProjectLinkLimitTest
{
	/**
	 * Where the links that a target passes through are when the target is resolved.
	 */
	private enum Links
	{
		/**
		 * The links of a request's project, which the receiver creates and resolves on disk.
		 */
		ON_DISK,
		/**
		 * The links that a session returns for a draft, which are resolved from their declarations before any is created.
		 */
		DECLARED
	}

	/**
	 * Supplies each place that holds the links.
	 *
	 * @return the places
	 */
	@DataProvider
	public Object[][] places()
	{
		return new Object[][]
			{
				{Links.ON_DISK},
				{Links.DECLARED}
			};
	}

	/**
	 * Verifies that links that each pass through the next one twice are refused: the links nest only 8 deep, but
	 * resolving the first one's target follows 254 links.
	 *
	 * @param place where the links are
	 * @throws IOException if fixture I/O fails
	 */
	@Test(dataProvider = "places", expectedExceptions = FileSystemException.class,
		expectedExceptionsMessageRegExp = ".*Too many levels of symbolic links")
	public void refusesLinksThatEachPassNextTwice(Links place) throws IOException
	{
		Map<String, String> links = new LinkedHashMap<>();
		for (int i = 0; i < 7; ++i)
		{
			String next = "l" + (i + 1);
			links.put("l" + i, next + "/../" + next);
		}
		links.put("l7", "d");

		createLinks(place, links);
	}

	/**
	 * Verifies that a target whose resolution follows 40 links in total, some of them in the targets of others, is
	 * accepted.
	 *
	 * @param place where the links are
	 * @throws IOException if the links are refused or fixture I/O fails
	 */
	@Test(dataProvider = "places")
	public void acceptsFortyLinks(Links place) throws IOException
	{
		createLinks(place, linksThatFollowForty());
	}

	/**
	 * Verifies that a target whose resolution follows 41 links in total is refused.
	 *
	 * @param place where the links are
	 * @throws IOException if fixture I/O fails
	 */
	@Test(dataProvider = "places", expectedExceptions = FileSystemException.class,
		expectedExceptionsMessageRegExp = ".*Too many levels of symbolic links")
	public void refusesFortyOneLinks(Links place) throws IOException
	{
		Map<String, String> links = linksThatFollowForty();
		links.put("many", links.get("many") + "/../s");

		createLinks(place, links);
	}

	/**
	 * Returns links of which the last, {@code many}, has a target whose resolution follows 40 links: {@code x} 8 times,
	 * each of which passes through {@code s} 4 times.
	 *
	 * @return the target of each link, by the link's name
	 */
	private static Map<String, String> linksThatFollowForty()
	{
		Map<String, String> links = new LinkedHashMap<>();
		links.put("s", "d");
		links.put("x", "s/../s/../s/../s");
		links.put("many", "x/../x/../x/../x/../x/../x/../x/../x");
		return links;
	}

	/**
	 * Creates links beside an empty directory named {@code d} through the operation that accepts links of that kind.
	 *
	 * @param place where the links are
	 * @param links the target of each link, by the link's name
	 * @throws FileSystemException if a link's target passes through too many links
	 * @throws IOException         if fixture I/O fails
	 */
	private static void createLinks(Links place, Map<String, String> links) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
		     TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "link-limit-")).toRealPath();
			Path created = switch (place)
			{
				case ON_DISK -> unpackProject(root, links);
				case DECLARED -> restoreDraft(root, links);
			};
			for (Entry<String, String> link : links.entrySet())
			{
				requireThat(Files.readSymbolicLink(created.resolve(link.getKey())), link.getKey()).
					isEqualTo(Path.of(link.getValue()));
			}
		}
	}

	/**
	 * Unpacks a request whose project holds the links.
	 *
	 * @param root  the directory that receives the request and the session
	 * @param links the target of each link, by the link's name
	 * @return the unpacked project
	 * @throws IOException if the request cannot be written, or is refused
	 */
	private static Path unpackProject(Path root, Map<String, String> links) throws IOException
	{
		Path source = root.resolve("request.tar");
		try (OutputStream bytes = Files.newOutputStream(source);
		     TarArchiveOutputStream archive = new TarArchiveOutputStream(bytes, UTF_8.name()))
		{
			archive.putArchiveEntry(new TarArchiveEntry("project/d/"));
			archive.closeArchiveEntry();
			for (Entry<String, String> link : links.entrySet())
			{
				TarArchiveEntry entry = new TarArchiveEntry("project/" + link.getKey(), TarConstants.LF_SYMLINK);
				entry.setLinkName(link.getValue());
				archive.putArchiveEntry(entry);
				archive.closeArchiveEntry();
			}
		}
		Path session = Files.createDirectory(root.resolve("session"));
		RequestArchive.unpack(source, session, RequestLimits.UNBOUNDED);
		return session.resolve("project");
	}

	/**
	 * Restores the links that a session returns for a draft.
	 *
	 * @param root  the directory that receives the returned project and, beside it, the link declarations
	 * @param links the target of each link, by the link's name
	 * @return the restored draft
	 * @throws IOException if a declaration cannot be written, or the links are refused
	 */
	private static Path restoreDraft(Path root, Map<String, String> links) throws IOException
	{
		Path project = root.resolve("project");
		Path draft = project.resolve("draft");
		Files.createDirectories(draft.resolve("d"));
		Path declarations = Files.createDirectories(root.resolve("project-link-declarations/draft"));
		for (Entry<String, String> link : links.entrySet())
			Files.writeString(declarations.resolve(link.getKey()), link.getValue());
		ResultProjectLinks.restore(project, "draft");
		return draft;
	}
}
