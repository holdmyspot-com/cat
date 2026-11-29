package com.holdmyspot.cat.common.installer.engine.test;

import static com.holdmyspot.cat.common.installer.trust.test.ReleaseFixtures.testDirectory;
import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.FileReplacer;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.PortableFiles;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.installer.engine.TreeCopy;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Clock;
import org.testng.annotations.Test;

/**
 * Tests that the installer's tree copy keeps what it copies, whichever replacer forces it.
 */
public final class TreeCopyTest
{
	/**
	 * Creates the test.
	 */
	public TreeCopyTest()
	{
	}

	/**
	 * A copy keeps files, their executable bits and the links that stay inside the tree, with a replacer that forces
	 * to the storage device and with one that does not.
	 *
	 * @throws IOException if the fixture cannot be created or inspected
	 */
	@Test
	public void copiesFilesModesAndInnerLinks() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(testDirectory("tree-copy-")).toRealPath();
			Path nested = Files.createDirectories(root.resolve("source/nested"));
			Path source = nested.getParent();
			Files.writeString(nested.resolve("file"), "content");
			Path program = Files.writeString(source.resolve("program"), "#!/bin/sh\n");
			if (PortableFiles.hasModes(program))
				PortableFiles.setMode(program, PosixFilePermissions.fromString("rwxr-xr-x"));
			Files.createSymbolicLink(source.resolve("link"), Path.of("nested"));

			FileReplacer[] replacers =
			{
				FileReplacer.retrying(interval -> () ->
				{
				}),
				FileReplacer.withoutForcing(Platform.current(), () ->
				{
				}, Clock.systemUTC())
			};
			for (int i = 0; i < replacers.length; ++i)
			{
				Path target = root.resolve("target" + i);
				TreeCopy.copy(source, target, replacers[i]);
				requireThat(Files.readString(target.resolve("nested/file")), "copied").isEqualTo("content");
				if (PortableFiles.hasModes(program))
				{
					requireThat(PortableFiles.mode(target.resolve("program")), "mode").
						isEqualTo(PortableFiles.mode(program));
				}
				requireThat(Files.isSymbolicLink(target.resolve("link")), "isLink").isTrue();
			}
		}
	}

	/**
	 * A link that leaves the copied tree is refused.
	 *
	 * @throws IOException if the fixture cannot be created or inspected
	 */
	@Test
	public void refusesLinkOutsideTree() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(testDirectory("tree-copy-outside-")).toRealPath();
			Path source = Files.createDirectories(root.resolve("source"));
			Path outside = Files.createDirectory(root.resolve("outside"));
			Files.createSymbolicLink(source.resolve("link"), outside);

			boolean refused = false;
			try
			{
				TreeCopy.copy(source, root.resolve("target"), FileReplacer.withoutForcing(Platform.current(), () ->
				{
				}, Clock.systemUTC()));
			}
			catch (IOException _)
			{
				refused = true;
			}
			requireThat(refused, "refused").isTrue();
		}
	}
}
