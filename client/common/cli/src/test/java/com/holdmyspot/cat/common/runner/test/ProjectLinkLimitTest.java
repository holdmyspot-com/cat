package com.holdmyspot.cat.common.runner.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.TestJvmScope;
import com.holdmyspot.cat.common.runner.RequestArchive;
import com.holdmyspot.cat.common.runner.RequestLimits;
import com.holdmyspot.cat.common.runner.ResultProjectLinks;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.FileSystemException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Map.Entry;
import java.util.stream.Stream;
import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream;
import org.apache.commons.compress.archivers.tar.TarConstants;
import org.testng.SkipException;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;

/**
 * Tests the bounds on resolving the targets of supplied links: how many symbolic links one resolution of a target may
 * follow, counting those that the targets of the followed links pass through, how many names the targets that one
 * operation resolves may hold in total, how many folder levels their lookups may pass through in total, and how long a
 * target may be.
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
	 * Supplies each place that holds the links, with the part of the refusal of a long target that names the link and
	 * the limit: the draft's declaration is refused while it is read.
	 *
	 * @return the places and the parts of their refusals
	 */
	@DataProvider
	public Object[][] longTargetRefusals()
	{
		return new Object[][]
			{
				{Links.ON_DISK, "symbolic link long has a target longer than 4095 bytes in UTF-8"},
				{Links.DECLARED, "exceeds the maximum supported size of 4095 bytes: "}
			};
	}

	/**
	 * Verifies that a target of 4,096 bytes in UTF-8, which has only 4,095 characters, is refused.
	 *
	 * @param place   where the link is
	 * @param refusal the part of the refusal that names the limit
	 * @throws IOException if fixture I/O fails
	 */
	@Test(dataProvider = "longTargetRefusals")
	public void refusesTargetOverByteLimit(Links place, String refusal) throws IOException
	{
		String target = "./".repeat(2046) + "\u00E9/d";

		try
		{
			createLinks(place, Map.of("long", target));
			throw new AssertionError("A target longer than the limit was accepted");
		}
		catch (IOException e)
		{
			requireThat(e.getMessage(), "message").contains(refusal).contains("long");
		}
	}

	/**
	 * Verifies that a target of 4,095 bytes is accepted. Only Linux stores a target that long.
	 *
	 * @param place where the link is
	 * @throws IOException if the link is refused or fixture I/O fails
	 */
	@Test(dataProvider = "places")
	public void acceptsTargetAtByteLimit(Links place) throws IOException
	{
		if (!Platform.current().isLinux())
			throw new SkipException("This platform may not store a link target of 4,095 bytes");

		createLinks(place, Map.of("long", "./".repeat(2047) + "d"));
	}

	/**
	 * Verifies that chains of links that are created over 40 rounds, whose resolved targets hold 3,206,400 names in all,
	 * are accepted.
	 *
	 * @throws IOException if the links are refused or fixture I/O fails
	 */
	@Test
	public void acceptsChainsWithinNameLimit() throws IOException
	{
		createLinks(Links.ON_DISK, chains(4));
	}

	/**
	 * Verifies that a request is refused when the targets resolved for its project's links hold more than 4,000,000
	 * names over all links and rounds. The resolutions that create these links count 2,464,920 names; the others, of
	 * links that wait for a later round, take the total over the limit.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test(expectedExceptions = IOException.class,
		expectedExceptionsMessageRegExp = ".*more than 4000000 names.*")
	public void refusesArchiveOverNameLimit() throws IOException
	{
		createLinks(Links.ON_DISK, chains(6));
	}

	/**
	 * Verifies that a draft's links are refused when the targets resolved to check them hold more than 4,000,000 names
	 * in total, although each link's resolution stays within the number of links that it may follow.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test(expectedExceptions = IOException.class,
		expectedExceptionsMessageRegExp = ".*more than 4000000 names.*")
	public void refusesDraftOverNameLimit() throws IOException
	{
		Map<String, String> links = new LinkedHashMap<>();
		links.put("x", "./".repeat(500) + "d");
		// Each resolution follows x 40 times and counts 20,119 names
		for (int i = 0; i < 220; ++i)
			links.put("y" + i, "x/../".repeat(39) + "x");

		createLinks(Links.DECLARED, links);
	}

	/**
	 * Verifies that all names of a target count toward the limit even when resolving it stops at its first name, as it
	 * does here until the chain of 40 links that this name starts is complete. The names count before the target is
	 * normalized, which can take time that grows with the square of their number.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test(expectedExceptions = IOException.class,
		expectedExceptionsMessageRegExp = ".*more than 4000000 names.*")
	public void refusesTargetsStoppedAtFirstName() throws IOException
	{
		Map<String, String> links = new LinkedHashMap<>();
		for (int i = 0; i < 39; ++i)
			links.put("c" + i, "c" + (i + 1));
		links.put("c39", "d");
		// 1,983 names in 3,976 bytes, with few ".." so that normalizing the target stays fast enough for a test. The 40
		// rounds that create the chain try each of these links again.
		for (int i = 0; i < 100; ++i)
			links.put("y" + i, "c0/" + "a/".repeat(1972) + "../".repeat(9) + "..");

		createLinks(Links.ON_DISK, links);
	}

	/**
	 * Verifies that a target's names count before the target is normalized and checked for leaving the project: a link
	 * that leaves the project, whose names take the total over the limit, is refused for the total. The links before it
	 * point below a name that does not exist, and count 3,999,711 names in the first round.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test(expectedExceptions = IOException.class,
		expectedExceptionsMessageRegExp = ".*more than 4000000 names.*")
	public void countsTargetNamesBeforeNormalizing() throws IOException
	{
		Map<String, String> links = new LinkedHashMap<>();
		// 1,983 names each
		String missing = "m/" + "a/".repeat(1972) + "../".repeat(9) + "..";
		for (int i = 0; i < 2017; ++i)
			links.put("y" + i, missing);
		// 300 names, over the 289 that are left
		links.put("out", "../".repeat(299) + "..");

		createLinks(Links.ON_DISK, links);
	}

	/**
	 * Verifies that a draft's links are refused when the targets resolved to check them are looked up at more than
	 * 160,000,000 folder levels in total, although they stay within the limit of names: 81 targets each have 2,047
	 * names, looked up 1 to 2,047 levels deep, so each takes about 2,100,000 lookup steps, and together they hold only
	 * 165,807 names.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test(expectedExceptions = IOException.class,
		expectedExceptionsMessageRegExp = ".*more than 160000000 lookup steps.*")
	public void refusesDraftOverLookupLimit() throws IOException
	{
		createLinks(Links.DECLARED, linksOverLookupLimit());
	}

	/**
	 * Verifies that a request is refused when the targets resolved for its workspace's links take more than
	 * 160,000,000 lookup steps, and that the refusal leaves nothing unpacked. A workspace's link may point to a missing
	 * file, so the receiver looks up every name of the 81 targets.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void refusesArchiveOverLookupLimit() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
		     TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "link-limit-")).toRealPath();

			try
			{
				unpackRequest(root, "workspace", linksOverLookupLimit());
				throw new AssertionError("Links over the lookup step limit were accepted");
			}
			catch (IOException e)
			{
				requireThat(e.getMessage(), "message").contains("more than 160000000 lookup steps");
			}
			try (Stream<Path> unpacked = Files.list(root.resolve("session")))
			{
				requireThat(unpacked.toList(), "unpacked").isEmpty();
			}
		}
	}

	/**
	 * Supplies targets of 4,096 bytes or more: a relative one and an absolute one, which leads out of the project.
	 *
	 * @return the targets
	 */
	@DataProvider
	public Object[][] longArchiveTargets()
	{
		String root = FileSystems.getDefault().getRootDirectories().iterator().next().toString().replace('\\', '/');
		return new Object[][]
			{
				{"./".repeat(2047) + "dd"},
				{root + "a/".repeat(2047) + "aa"}
			};
	}

	/**
	 * Verifies that a link whose target is over the byte limit is refused as soon as it is read, before the entries
	 * after it, and that the refusal leaves nothing unpacked. The entry after the link is one that is refused too.
	 *
	 * @param target the link's target
	 * @throws IOException if fixture I/O fails
	 */
	@Test(dataProvider = "longArchiveTargets")
	public void refusesLongTargetWhenRead(String target) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
		     TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "link-limit-")).toRealPath();
			Path source = root.resolve("request.tar");
			try (OutputStream bytes = Files.newOutputStream(source);
			     TarArchiveOutputStream archive = new TarArchiveOutputStream(bytes, UTF_8.name()))
			{
				archive.putArchiveEntry(new TarArchiveEntry("project/d/"));
				archive.closeArchiveEntry();
				TarArchiveEntry file = new TarArchiveEntry("project/file.txt");
				file.setSize(1);
				archive.putArchiveEntry(file);
				archive.write('x');
				archive.closeArchiveEntry();
				putLink(archive, "project/long", target);
				archive.putArchiveEntry(new TarArchiveEntry("project/../outside"));
				archive.closeArchiveEntry();
			}
			Path session = Files.createDirectory(root.resolve("session"));

			try
			{
				RequestArchive.unpack(source, session, RequestLimits.UNBOUNDED);
				throw new AssertionError("A target longer than the limit was accepted");
			}
			catch (IOException e)
			{
				requireThat(e.getMessage(), "message").
					contains("symbolic link long has a target longer than 4095 bytes in UTF-8");
			}
			try (Stream<Path> unpacked = Files.list(session))
			{
				requireThat(unpacked.toList(), "unpacked").isEmpty();
			}
		}
	}

	/**
	 * Returns chains of 40 links each, in which every link passes through the next one and has a target of 501 names,
	 * and the last one leads to {@code d}. Each link comes before the one that it passes through, so that creating a
	 * chain on disk takes 40 rounds, whose resolutions count 801,600 names.
	 *
	 * @param count the number of chains
	 * @return the target of each link, by the link's name
	 */
	private static Map<String, String> chains(int count)
	{
		String prefix = "./".repeat(500);
		Map<String, String> links = new LinkedHashMap<>();
		for (int chain = 0; chain < count; ++chain)
		{
			for (int i = 0; i < 39; ++i)
				links.put("c" + chain + "-" + i, prefix + "c" + chain + "-" + (i + 1));
			links.put("c" + chain + "-39", prefix + "d");
		}
		return links;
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
	 * Returns 81 links whose targets each have 2,047 names that lead to nothing: looking up all of those names takes
	 * more than 160,000,000 lookup steps.
	 *
	 * @return the target of each link, by the link's name
	 */
	private static Map<String, String> linksOverLookupLimit()
	{
		String deep = "m/" + "a/".repeat(2045) + "a";
		Map<String, String> links = new LinkedHashMap<>();
		for (int i = 0; i < 81; ++i)
			links.put("y" + i, deep);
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
				case ON_DISK -> unpackRequest(root, "project", links);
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
	 * Unpacks a request that holds a project, with an empty directory named {@code d}, and a workspace, one of which
	 * holds the links.
	 *
	 * @param root   the directory that receives the request and the session, which is its {@code session} directory
	 * @param folder the request's directory that holds the links: {@code project} or {@code workspace}
	 * @param links  the target of each link, by the link's name
	 * @return the unpacked directory that holds the links
	 * @throws IOException if the request cannot be written, or is refused
	 */
	private static Path unpackRequest(Path root, String folder, Map<String, String> links) throws IOException
	{
		Path source = root.resolve("request.tar");
		try (OutputStream bytes = Files.newOutputStream(source);
		     TarArchiveOutputStream archive = new TarArchiveOutputStream(bytes, UTF_8.name()))
		{
			archive.putArchiveEntry(new TarArchiveEntry("project/d/"));
			archive.closeArchiveEntry();
			archive.putArchiveEntry(new TarArchiveEntry("workspace/"));
			archive.closeArchiveEntry();
			for (Entry<String, String> link : links.entrySet())
				putLink(archive, folder + "/" + link.getKey(), link.getValue());
		}
		Path session = Files.createDirectory(root.resolve("session"));
		RequestArchive.unpack(source, session, RequestLimits.UNBOUNDED);
		return session.resolve(folder);
	}

	/**
	 * Writes a symbolic link to an archive, with a target of 100 bytes or more in a GNU long-link entry, as the sender
	 * writes it. The archive writer's own handling of a long target takes time that grows with the square of its length,
	 * to cut it down for the link's header.
	 *
	 * @param archive the archive
	 * @param name    the link's entry name, shorter than 100 bytes
	 * @param target  the link's target
	 * @throws IOException if the entries cannot be written
	 */
	private static void putLink(TarArchiveOutputStream archive, String name, String target) throws IOException
	{
		String headerTarget = target;
		if (target.getBytes(UTF_8).length >= TarConstants.NAMELEN)
		{
			byte[] content = (target + "\0").getBytes(UTF_8);
			TarArchiveEntry longLink = new TarArchiveEntry("././@LongLink", TarConstants.LF_GNUTYPE_LONGLINK);
			longLink.setSize(content.length);
			archive.putArchiveEntry(longLink);
			archive.write(content);
			archive.closeArchiveEntry();
			// A reader takes the target from the long-link entry instead
			headerTarget = "-";
		}
		TarArchiveEntry entry = new TarArchiveEntry(name, TarConstants.LF_SYMLINK);
		entry.setLinkName(headerTarget);
		archive.putArchiveEntry(entry);
		archive.closeArchiveEntry();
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
