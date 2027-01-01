package com.holdmyspot.cat.common.runner.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static org.testng.Assert.expectThrows;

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
}
