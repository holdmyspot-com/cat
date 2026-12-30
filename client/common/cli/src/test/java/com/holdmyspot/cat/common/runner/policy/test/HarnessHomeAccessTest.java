package com.holdmyspot.cat.common.runner.policy.test;

import com.holdmyspot.cat.common.runner.policy.HarnessHomeAccess;
import com.holdmyspot.cat.common.runner.policy.HostAccess;
import com.holdmyspot.cat.common.runner.policy.ParentPolicy;
import com.holdmyspot.cat.common.runner.policy.SessionRefusedException;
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
}
