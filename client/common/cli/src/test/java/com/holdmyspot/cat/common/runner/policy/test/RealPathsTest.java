package com.holdmyspot.cat.common.runner.policy.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static org.testng.Assert.expectThrows;

import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.runner.policy.RealPaths;
import com.holdmyspot.cat.common.test.WindowsJunctions;
import java.io.IOException;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.testng.SkipException;
import org.testng.annotations.Test;

/**
 * Tests {@link RealPaths}.
 */
public final class RealPathsTest
{
	/**
	 * Creates the test.
	 */
	public RealPathsTest()
	{
	}

	/**
	 * Verifies that a path's link folders are found through 40 symbolic links and that a path that passes more, such as
	 * one through a link to itself, is refused rather than answered with only some of them.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void findsLinkFoldersUpToLimit() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("real-paths-")).toRealPath();
			Path target = Files.createFile(root.resolve("target"));
			Path link = target;
			for (int i = 1; i <= 40; ++i)
				link = Files.createSymbolicLink(root.resolve("link-" + i), link);
			Path atLimit = link;
			Path pastLimit = Files.createSymbolicLink(root.resolve("link-41"), atLimit);
			Path loop = Files.createSymbolicLink(root.resolve("loop"), root.resolve("loop"));

			requireThat(RealPaths.findLinkFolders(atLimit), "folders").isEqualTo(List.of(root));
			expectThrows(FileSystemException.class, () -> RealPaths.findLinkFolders(pastLimit));
			expectThrows(FileSystemException.class, () -> RealPaths.findLinkFolders(loop));
		}
	}

	/**
	 * Verifies that a path passes no link when one of its parts is neither a file, a directory nor a symbolic link and
	 * leads nowhere else. The device file {@code /dev/null} stands for a folder of Windows ProjFS or of a cloud storage
	 * provider: Java reports each of them as "other", as it does a junction, but none of them leads to another file.
	 *
	 * @throws IOException if the path cannot be read
	 */
	@Test
	public void acceptsDeviceFileThatIsNoLink() throws IOException
	{
		if (Platform.current().isWindows())
			throw new SkipException("Windows has no /dev/null");
		Path device = Path.of("/dev/null");

		requireThat(RealPaths.resolveUnlessLinked(device), "resolved").isEqualTo(Optional.of(device));
	}

	/**
	 * Verifies that a Windows junction is found as the link that a path passes, also when nothing exists below it.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void findsJunctionThatPathPasses() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path base = cleanup.add(Files.createTempDirectory("real-paths-")).toRealPath();
			Path target = Files.createDirectory(base.resolve("target"));
			Path junction = base.resolve("junction");
			WindowsJunctions.create(junction, target);

			requireThat(RealPaths.findPassedLink(junction.resolve("missing")), "link").isEqualTo(Optional.of(junction));
		}
	}

	/**
	 * Verifies that only the paths that reach neither one of the given files and folders nor anything below one of them
	 * are found outside them, also when a symbolic link leads a path into a folder or names the folder, or a {@code ..}
	 * name follows a symbolic link into a folder.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void findsPathsOutsideFolders() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("real-paths-")).toRealPath();
			Path folder = Files.createDirectory(root.resolve("folder"));
			Path inside = Files.createFile(folder.resolve("inside"));
			Path linkInside = Files.createSymbolicLink(root.resolve("link-inside"), inside);
			Path linkToFolder = Files.createSymbolicLink(root.resolve("link-to-folder"), folder);
			Path sibling = Files.createFile(root.resolve("folder-sibling"));
			Path missing = root.resolve("missing");
			Path linkBelow = Files.createSymbolicLink(root.resolve("link-below"),
				Files.createDirectory(folder.resolve("below")));
			// Reaches "inside", although removing ".." with the name before it would give the file beside the folder
			Path pastLink = linkBelow.resolve("../inside");
			Path besideFolder = Files.createFile(root.resolve("inside"));
			List<Path> outside = new ArrayList<>();
			// Windows removes ".." before it follows the link, so there the path names the file beside the folder
			if (Files.isSameFile(pastLink, besideFolder))
				outside.add(pastLink);
			outside.addAll(List.of(sibling, missing));

			requireThat(RealPaths.findOutside(List.of(folder, inside, linkInside, pastLink, sibling, missing),
				List.of(linkToFolder)), "outside").isEqualTo(outside);
		}
	}
}
