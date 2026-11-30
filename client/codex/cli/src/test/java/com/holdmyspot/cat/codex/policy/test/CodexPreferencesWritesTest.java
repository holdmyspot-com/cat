package com.holdmyspot.cat.codex.policy.test;

import static com.holdmyspot.cat.codex.policy.test.CodexParentSession.toml;
import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.codex.policy.CodexPolicyReader;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.SandboxWrites;
import com.holdmyspot.cat.common.TemporaryDirectories;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import org.testng.annotations.Test;

/**
 * Verifies that the overestimating reading of {@link CodexPolicyReader} reads the preferences of
 * {@code com.openai.codex} from every file that macOS searches for them, the user's own included.
 */
public final class CodexPreferencesWritesTest
{
	/**
	 * Creates a test instance.
	 */
	public CodexPreferencesWritesTest()
	{
	}

	/**
	 * Verifies that a managed layer that the user's own preferences file holds gives its grants to the session's
	 * folders-on-PATH check.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void readsTheUsersOwnPreferences() throws IOException
	{
		// Requirement: R-I55
		if (Platform.current().isWindows())
			return;
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			CodexParentSession session = new CodexParentSession(cleanup.add(Files.createTempDirectory("codex-policy")));
			Path extra = session.folder("other/preferences-tools");
			String layer = "sandbox_mode = \"workspace-write\"\n[sandbox_workspace_write]\nwritable_roots = [" +
				toml(extra) + "]\n";
			session.write("home/Library/Preferences/com.openai.codex.plist",
				"<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<plist version=\"1.0\"><dict>" +
					"<key>config_toml_base64</key><string>" +
					Base64.getEncoder().encodeToString(layer.getBytes(StandardCharsets.UTF_8)) +
					"</string></dict></plist>\n");

			SandboxWrites writes = session.readWideWrites("exec", "summarize");

			requireThat(writes.grants().stream().anyMatch(grant -> grant.path().equals(extra) && !grant.possible()),
				"extraGranted").isTrue();
			requireThat(writes.problems(), "problems").isEmpty();
		}
	}
}
