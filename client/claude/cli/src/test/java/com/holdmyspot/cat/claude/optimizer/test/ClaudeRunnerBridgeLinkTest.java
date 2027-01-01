package com.holdmyspot.cat.claude.optimizer.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.claude.policy.ClaudeCommandSession;
import com.holdmyspot.cat.claude.secrets.ClaudeSessionsSecrets;
import com.holdmyspot.cat.claude.test.ClaudeTranscripts;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.TestJvmScope;
import com.holdmyspot.cat.common.fakes.test.Yielding;
import com.holdmyspot.cat.common.optimizer.adapter.Bridge;
import com.holdmyspot.cat.common.optimizer.adapter.RunnerSessions;
import com.holdmyspot.cat.common.runner.HarnessCapacity;
import com.holdmyspot.cat.common.runner.LaunchRefusedException;

import java.io.IOException;
import java.io.StringReader;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.testng.annotations.Test;

/**
 * Tests what the bridge that {@link com.holdmyspot.cat.claude.optimizer.ClaudeSessions} launches through does about
 * a link in the Claude Code session's CAT session directory.
 */
public final class ClaudeRunnerBridgeLinkTest
{
	/**
	 * Creates a test instance.
	 */
	public ClaudeRunnerBridgeLinkTest()
	{
	}

	/**
	 * Verifies that a link in the session directory, which the bridge opens to find the request server's folder, is
	 * removed and named to the receiver that the bridge was created with.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void removedLinkIsNamedToReceiver() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-bridge-link-")).toRealPath();
			Path project = Files.createDirectory(root.resolve("project"));
			Path home = Files.createDirectory(root.resolve("home"));
			Path configuration = home.resolve(".claude");
			String sessionId = UUID.randomUUID().toString();
			ClaudeTranscripts.write(configuration, sessionId, project, project);
			Path session = Files.createDirectories(project.resolve(".cat/sessions").resolve(sessionId));
			Path outside = Files.createDirectory(root.resolve("outside"));
			Path link = Files.createSymbolicLink(session.resolve("temp"), outside);
			Map<String, String> environment = Map.of("PATH", "", Platform.current().homeVariable(), home.toString(),
				"CLAUDECODE", "1", ClaudeCommandSession.SESSION_VARIABLE, sessionId);
			RunnerSessions.Settings settings = new RunnerSessions.Settings(jvm,
				Files.createDirectory(root.resolve("artifact")), root.resolve("results"), List::of, false, environment,
				configuration, HarnessCapacity.unlimited(), Clock.systemUTC(), Yielding.fileReplacer());
			List<String> notices = new ArrayList<>();
			Bridge bridge = ClaudeSessionsSecrets.getClaudeSessionsAccess().newProductionBridge(settings, notices::add);

			// No request server serves the session, so the bridge refuses the launch after it opened the directory
			requireThat(refusal(bridge), "refusal").contains("No request server serves this session");

			requireThat(String.join("\n", notices), "notices").contains("CAT removed a link at " + link);
			requireThat(Files.isSymbolicLink(link), "isSymbolicLink").isFalse();
		}
	}

	/**
	 * Runs a session through a bridge that refuses it.
	 *
	 * @param bridge the bridge
	 * @return the reason of the refusal
	 * @throws IOException    if the bridge fails in another way
	 * @throws AssertionError if the bridge does not refuse the session
	 */
	private static String refusal(Bridge bridge) throws IOException
	{
		try
		{
			bridge.serve(List.of(), new StringReader(""), new StringWriter());
		}
		catch (LaunchRefusedException e)
		{
			return e.getMessage();
		}
		throw new AssertionError("The bridge did not refuse the session");
	}
}
