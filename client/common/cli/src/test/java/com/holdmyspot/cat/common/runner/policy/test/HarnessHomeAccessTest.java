package com.holdmyspot.cat.common.runner.policy.test;

import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.runner.policy.HarnessHomeAccess;
import com.holdmyspot.cat.common.runner.policy.HostAccess;
import com.holdmyspot.cat.common.runner.policy.ParentPolicy;
import com.holdmyspot.cat.common.runner.policy.SessionRefusedException;
import com.holdmyspot.cat.common.test.WindowsShares;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.testng.annotations.Test;
import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static org.testng.Assert.expectThrows;

/**
 * Tests {@link HarnessHomeAccess}, which decides whether a session may have another session run in a harness home.
 */
public final class HarnessHomeAccessTest
{
	/**
	 * Creates the tests.
	 */
	public HarnessHomeAccessTest()
	{
	}

	/**
	 * Verifies that a sandboxed session may not have a session run in a harness home on a share, whose files its write
	 * roots, which name paths on drives, do not cover.
	 */
	@Test
	public void refusesHarnessHomeOnShare()
	{
		// Requirement: R-I300
		ParentPolicy reading = new ParentPolicy(true, List.of(Path.of("/written").toAbsolutePath()), List.of(), List.of(),
			List.of(), HostAccess.NONE, false, List.of());
		// Every platform keeps the backslashes of this path, while a Unix platform reads two slashes as one
		Path home = Path.of("\\\\server\\share\\home");

		SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
			() -> HarnessHomeAccess.requireTrusted(home, List.of(reading)));

		requireThat(refusal.getMessage(), "message").contains(home.toString()).contains("starts with two separators");
	}

	/**
	 * Verifies that a new session with a sandbox is refused a harness home on a share, although no reading of the
	 * requesting session's policy has a sandbox, and that a new session without one is not.
	 *
	 * @throws IOException if a path cannot be read
	 */
	@Test
	public void refusesShareHomeForSandboxedSession() throws IOException
	{
		// Requirement: R-I300
		Path home = Path.of("\\\\server\\share\\home");
		HarnessHomeAccess.requireNoShare(home, false);

		SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
			() -> HarnessHomeAccess.requireNoShare(home, true));

		requireThat(refusal.getMessage(), "message").contains(home.toString()).contains("starts with two separators");
	}

	/**
	 * Verifies that on Windows, a session with a sandbox is refused a harness home that a symbolic link leads to a share,
	 * while a session without a sandbox is not.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void refusesHomeLinkedToShare() throws IOException
	{
		// Requirement: R-I300
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-linked-home-")).toRealPath();
			Path share = WindowsShares.adminShare(Files.createDirectory(root.resolve("folder")));
			Path link = Files.createSymbolicLink(root.resolve("home"), share);
			HarnessHomeAccess.requireNoShare(link, false);

			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> HarnessHomeAccess.requireNoShare(link, true));

			requireThat(refusal.getMessage(), "message").contains(link.toString()).contains("starts with two separators");
		}
	}
}
