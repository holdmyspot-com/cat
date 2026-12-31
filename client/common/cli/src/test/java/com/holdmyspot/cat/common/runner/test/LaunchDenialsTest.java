package com.holdmyspot.cat.common.runner.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static org.testng.Assert.expectThrows;

import com.holdmyspot.cat.common.runner.CatDenials;
import com.holdmyspot.cat.common.runner.LaunchDenials;
import com.holdmyspot.cat.common.runner.policy.ParentPolicy;
import com.holdmyspot.cat.common.runner.policy.SessionRefusedException;
import com.holdmyspot.cat.common.TemporaryDirectories;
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
}
