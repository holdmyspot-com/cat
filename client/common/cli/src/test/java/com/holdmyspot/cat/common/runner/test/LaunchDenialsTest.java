package com.holdmyspot.cat.common.runner.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.testng.Assert.expectThrows;

import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.runner.CatDenials;
import com.holdmyspot.cat.common.runner.LaunchDenials;
import com.holdmyspot.cat.common.runner.policy.ParentPolicy;
import com.holdmyspot.cat.common.runner.policy.SessionRefusedException;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.test.WindowsJunctions;
import org.testng.SkipException;
import org.testng.annotations.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * Tests which paths a launch's read denials cover.
 */
public final class LaunchDenialsTest
{
	/**
	 * Verifies that a path that reaches a denied folder through {@code ..} after a symbolic link is covered, and may not
	 * be written, and that a denial so named covers the folder that it reaches.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void coversPathsPastLink() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path base = cleanup.add(Files.createTempDirectory("launch-denials-")).toRealPath();
			Path held = cleanup.add(Files.createTempDirectory("launch-denials-held-")).toRealPath();
			Path session = cleanup.add(Files.createTempDirectory("launch-denials-session-")).toRealPath();
			Path denied = Files.createDirectory(base.resolve("private"));
			Path secret = Files.writeString(denied.resolve("secret.md"), "secret");
			Path link = Files.createSymbolicLink(held.resolve("link"), Files.createDirectory(base.resolve("below")));
			Path pastLink = link.resolve("../private/secret.md");
			// The file that removing ".." with the link's name names, which Windows reads through the path
			Files.writeString(Files.createDirectory(held.resolve("private")).resolve("secret.md"), "held");
			Path reached = pastLink.toRealPath();

			LaunchDenials named = LaunchDenials.of(List.of(denied), CatDenials.NONE, ParentPolicy.UNSANDBOXED, session);
			requireThat(named.covers(pastLink), "covers").isEqualTo(reached.equals(secret));
			if (reached.equals(secret))
			{
				requireThat(named.findOverlapping(link.resolve("..")).isPresent(), "overlaps").isTrue();
				expectThrows(SessionRefusedException.class, () -> named.requireWritesOutside(List.of(pastLink)));
			}

			LaunchDenials namedPastLink = LaunchDenials.of(List.of(link.resolve("../private")), CatDenials.NONE,
				ParentPolicy.UNSANDBOXED, session);
			requireThat(namedPastLink.covers(reached), "coversReached").isTrue();
		}
	}

	/**
	 * Verifies that a launch that denies reading a path refuses a session folder that passes a symbolic link, also when
	 * the names below the link do not exist yet.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void refusesFolderPastLink() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path base = cleanup.add(Files.createTempDirectory("launch-denials-")).toRealPath();
			Path denied = Files.createDirectory(base.resolve("private"));
			Path target = Files.createDirectories(base.resolve("target/session"));
			Path link = Files.createSymbolicLink(base.resolve("link"), target.getParent());

			for (Path folder : List.of(link, link.resolve("session"), link.resolve("missing/session")))
			{
				expectThrows(SessionRefusedException.class, () -> LaunchDenials.of(List.of(denied), CatDenials.NONE,
					ParentPolicy.UNSANDBOXED, folder));
			}
		}
	}

	/**
	 * Verifies that a launch that denies reading a path refuses a session folder that passes a Windows junction, also
	 * when the names below the junction do not exist yet.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void refusesFolderPastJunction() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path base = cleanup.add(Files.createTempDirectory("launch-denials-")).toRealPath();
			Path denied = Files.createDirectory(base.resolve("private"));
			Path target = Files.createDirectories(base.resolve("target/session"));
			Path junction = base.resolve("junction");
			WindowsJunctions.create(junction, target.getParent());

			for (Path folder : List.of(junction, junction.resolve("session"), junction.resolve("missing/session")))
			{
				expectThrows(SessionRefusedException.class, () -> LaunchDenials.of(List.of(denied), CatDenials.NONE,
					ParentPolicy.UNSANDBOXED, folder));
			}
		}
	}

	/**
	 * Verifies that a launch that denies reading a path refuses a session folder that passes a Windows junction when the
	 * junction, or a folder above it, is named by its Windows short name, also when the names below the junction do not
	 * exist yet.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void refusesJunctionByShortName() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path base = cleanup.add(Files.createTempDirectory("launch-denials-")).toRealPath();
			Path denied = Files.createDirectory(base.resolve("private"));
			Path target = Files.createDirectories(base.resolve("target/session"));
			WindowsJunctions.create(base.resolve("longjunctionname"), target.getParent());
			Path folder = Files.createDirectory(base.resolve("longfoldername"));
			WindowsJunctions.create(folder.resolve("junction"), target.getParent());
			// The short names that Windows gives the first such names in a directory, on a volume that makes short names
			Path shortJunction = base.resolve("LONGJU~1");
			Path shortFolder = base.resolve("LONGFO~1");
			if (!Files.isDirectory(shortJunction) || !Files.isDirectory(shortFolder))
				throw new SkipException("The file system gives the names in " + base + " no short names");

			for (Path junction : List.of(shortJunction, shortFolder.resolve("junction")))
			{
				for (Path session : List.of(junction, junction.resolve("missing/session")))
				{
					expectThrows(SessionRefusedException.class, () -> LaunchDenials.of(List.of(denied), CatDenials.NONE,
						ParentPolicy.UNSANDBOXED, session));
				}
			}
		}
	}

	/**
	 * Verifies that a launch that denies reading a path refuses a session folder that passes a symbolic link to a folder
	 * beside it whose name differs only in letter case, also when the names below the link do not exist yet.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void refusesLinkToCaseSibling() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path base = cleanup.add(Files.createTempDirectory("launch-denials-")).toRealPath();
			Files.createFile(base.resolve("case"));
			if (Files.exists(base.resolve("Case")))
				throw new SkipException("The file system of " + base + " ignores letter case");
			requireRefusesLinkToCaseSibling(base);
		}
	}

	/**
	 * Verifies that a launch that denies reading a path refuses a session folder that passes a symbolic link to a folder
	 * beside it whose name differs only in letter case, in a Windows folder that tells names apart by their letter case.
	 * Windows compares paths without regard to letter case, so only the test of each part of the path finds this link.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void refusesCaseSiblingLinkOnWindows() throws IOException
	{
		if (!Platform.current().isWindows())
			throw new SkipException("Only Windows compares paths without regard to letter case");
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path base = cleanup.add(Files.createTempDirectory("launch-denials-")).toRealPath();
			Fsutil.enableCaseSensitivity(base);
			requireRefusesLinkToCaseSibling(base);
		}
	}

	/**
	 * Creates the folder {@code session} and a link {@code Session} to it, and requires that a launch that denies reading
	 * a path refuses a session folder that passes the link.
	 *
	 * @param base an empty folder that tells names apart by their letter case
	 * @throws IOException if the fixture cannot be created
	 */
	private static void requireRefusesLinkToCaseSibling(Path base) throws IOException
	{
		Path denied = Files.createDirectory(base.resolve("private"));
		Path target = Files.createDirectory(base.resolve("session"));
		Path link = Files.createSymbolicLink(base.resolve("Session"), target);

		for (Path session : List.of(link, link.resolve("missing/session")))
		{
			expectThrows(SessionRefusedException.class, () -> LaunchDenials.of(List.of(denied), CatDenials.NONE,
				ParentPolicy.UNSANDBOXED, session));
		}
	}

	/**
	 * Verifies that the refusal of a session folder names the outermost link that the folder's path passes, not a link
	 * below it, and advises removing that link only if the user did not create it.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void namesLinkThatItRefuses() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path base = cleanup.add(Files.createTempDirectory("launch-denials-")).toRealPath();
			Path denied = Files.createDirectory(base.resolve("private"));
			Path target = Files.createDirectory(base.resolve("target"));
			Files.createSymbolicLink(target.resolve("inner"), Files.createDirectory(base.resolve("elsewhere")));
			Path link = Files.createSymbolicLink(base.resolve("link"), target);
			Path session = link.resolve("inner/missing");

			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> LaunchDenials.of(List.of(denied), CatDenials.NONE, ParentPolicy.UNSANDBOXED, session));
			requireThat(refusal.getMessage(), "message").contains("passes " + link + ", ").
				contains("Remove " + link + " only if");
		}
	}

	/**
	 * Verifies that a launch that denies reading a path accepts a session folder that is named by its Windows short name,
	 * also when the names below it do not exist yet.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void acceptsFolderByShortName() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path base = cleanup.add(Files.createTempDirectory("launch-denials-")).toRealPath();
			Path denied = Files.createDirectory(base.resolve("private"));
			Path folder = Files.createDirectory(base.resolve("longfoldername"));
			// The short name that Windows gives the first such name in a directory, on a volume that makes short names
			Path shortName = base.resolve("LONGFO~1");
			if (!Files.isDirectory(shortName))
				throw new SkipException("The file system gives " + folder + " no short name");

			for (Path session : List.of(shortName, shortName.resolve("missing/session")))
			{
				LaunchDenials denials = LaunchDenials.of(List.of(denied), CatDenials.NONE, ParentPolicy.UNSANDBOXED,
					session);
				requireThat(denials.covers(denied), "covers").isTrue();
			}
		}
	}

	/**
	 * Runs {@code fsutil}, the Windows file system utility.
	 */
	private static final class Fsutil
	{
		/**
		 * Makes a folder tell the names of its entries apart by their letter case. Skips the running test if
		 * {@code fsutil} refuses.
		 *
		 * @param folder an empty folder on Windows
		 * @throws SkipException if {@code fsutil} ends with a failure
		 * @throws IOException   if {@code fsutil} cannot be started or its output cannot be read
		 */
		static void enableCaseSensitivity(Path folder) throws IOException
		{
			ProcessBuilder builder = new ProcessBuilder("fsutil.exe", "file", "setCaseSensitiveInfo", folder.toString(),
				"enable").redirectErrorStream(true);
			try (Process process = builder.start())
			{
				String output = new String(process.getInputStream().readAllBytes(), UTF_8);
				int exitCode = process.onExit().join().exitValue();
				if (exitCode != 0)
				{
					throw new SkipException("fsutil did not make " + folder + " case-sensitive and ended with exit code " +
						exitCode + ": " + output);
				}
			}
		}
	}
}
