package com.holdmyspot.cat.common.test;

import static com.holdmyspot.cat.common.test.SessionHarnesses.HARNESS_A;
import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.ToolScope;
import com.holdmyspot.cat.common.fakes.test.GitProjects;
import com.holdmyspot.cat.common.fakes.test.Yielding;
import com.holdmyspot.cat.common.runner.RequestServer;
import com.holdmyspot.cat.common.runner.launcher.ParentPolicySource;
import com.holdmyspot.cat.common.runner.launcher.ProcessIdentity;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Gives a plugin's request server a session that a test makes up, so that the test runs the server with what the plugin
 * gives it.
 */
public final class ServedSessions
{
	private static final String SESSION_ID = "0f8fad5b-d9cb-469f-a165-70867728950e";

	/**
	 * Prevents instantiation.
	 */
	private ServedSessions()
	{
	}

	/**
	 * Returns a plugin's host that serves a session of the test. The host keeps every part that the plugin gave it except
	 * those that find the session and open its tool scope. The session's harness process is one that no process table
	 * lists, so a server that serves the session ends at once.
	 *
	 * @param host    what the plugin gives its server
	 * @param owner   the sandbox of the session
	 * @param project the session's project, which holds a {@code .cat} folder
	 * @param home    the session's home folder, which receives the session's record and transcript
	 * @return the host
	 * @throws NullPointerException if any of the arguments are null
	 * @throws IOException          if the session's files cannot be written
	 */
	public static RequestServer.Host of(RequestServer.Host host, ParentPolicySource owner, Path project, Path home)
		throws IOException
	{
		requireThat(host, "host").isNotNull();
		requireThat(owner, "owner").isNotNull();
		requireThat(project, "project").isNotNull();
		requireThat(home, "home").isNotNull();
		Path configuration = home.resolve(".harness-a");
		Path transcript = Files.writeString(home.resolve(SESSION_ID + ".jsonl"), "{}\n");
		SessionRecords.write(HARNESS_A, configuration, SESSION_ID, project);
		Map<String, String> environment = Map.of(HARNESS_A.sessionVariable(), SESSION_ID, "HOME", home.toString(),
			"USERPROFILE", home.toString());
		return new RequestServer.Host(host.harness(), Set.of(host.harness()), host.refusal(), host.plugin(),
			host.installed(), host.sandboxed(), () -> new RequestServer.Session(owner, transcript, project,
				Optional.empty(), new ProcessIdentity(1, "start"), configuration),
			linkNotices -> ToolScope.forSession(environment, List.of(HARNESS_A), Yielding.waiting(), GitProjects.IGNORING,
				linkNotices),
			host.logins(), host.starter(), host.processes(), host.pause(), host.platform(), host.sandboxStatus(),
			host.git());
	}
}
