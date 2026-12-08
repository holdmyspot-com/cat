package com.holdmyspot.cat.common.optimizer.port.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.contract.Part;
import com.holdmyspot.cat.common.optimizer.contract.RoleAgentResolution;
import com.holdmyspot.cat.common.optimizer.contract.TrialProfile;
import com.holdmyspot.cat.common.optimizer.port.ExtraPermissionSessions;
import com.holdmyspot.cat.common.optimizer.port.SessionPort;
import com.holdmyspot.cat.common.optimizer.port.SessionRequest;
import com.holdmyspot.cat.common.optimizer.port.SessionRole;
import com.holdmyspot.cat.common.runner.policy.ExtraPermissions;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import org.testng.annotations.Test;

/**
 * Tests that a port which applies extra permissions asks for them in every session it starts and otherwise behaves
 * as the port it wraps.
 */
public final class ExtraPermissionSessionsTest
{
	/**
	 * Creates the test.
	 */
	public ExtraPermissionSessionsTest()
	{
	}

	/**
	 * Returns a request that asks for no extra permissions.
	 *
	 * @param role the role of the session
	 * @param part the part of the contract that the session reads
	 * @return the request
	 */
	private static SessionRequest request(SessionRole role, Part part)
	{
		return new SessionRequest(role, part, Path.of("/staged").toAbsolutePath(), List.of("turn"), List.of(),
			Duration.ofMinutes(1), new TrialProfile("model-a", "low"));
	}

	/**
	 * Verifies that every session that the port starts, whatever its role, asks for the extra permissions, and that
	 * the wrapped port answers the port's other questions.
	 *
	 * @throws IOException if a session fails to start
	 */
	@Test
	public void everySessionAsksForExtraPermissions() throws IOException
	{
		// Requirement: R-I11
		FakeSessionPort wrapped = new FakeSessionPort();
		ExtraPermissions extra = new ExtraPermissions(List.of(Path.of("/cache/npm").toAbsolutePath()),
			Set.of("registry.example.com"));
		SessionPort port = new ExtraPermissionSessions(wrapped, extra, new FakeRoleAgents());

		port.start(request(SessionRole.TRIAL, Part.DEVELOPMENT));
		port.start(request(SessionRole.EVALUATOR, Part.HELD_OUT));

		requireThat(wrapped.sessions().size(), "sessions.size()").isEqualTo(2);
		for (FakeSessionPort.FakeSession session : wrapped.sessions())
			requireThat(session.request().extraPermissions(), "extraPermissions").isEqualTo(extra);
		requireThat(port.evaluatorVersion(), "evaluatorVersion").isEqualTo(FakeSessionPort.EVALUATOR_VERSION);
	}

	/**
	 * Verifies that a port without extra permissions starts sessions that ask for none.
	 *
	 * @throws IOException if a session fails to start
	 */
	@Test
	public void noExtraPermissionsAskForNothing() throws IOException
	{
		// Requirement: R-I11
		FakeSessionPort wrapped = new FakeSessionPort();
		SessionPort port = new ExtraPermissionSessions(wrapped, ExtraPermissions.NONE, new FakeRoleAgents());

		port.start(request(SessionRole.TRIAL_FAILURE_CLASSIFIER, Part.DEVELOPMENT));

		requireThat(wrapped.sessions().getFirst().request().extraPermissions(), "extraPermissions").
			isEqualTo(ExtraPermissions.NONE);
	}

	/**
	 * Verifies that a session starts under the model and effort that its agent names when the session starts, not when
	 * the port was created, and that the port reports the same profile that it starts the session under.
	 *
	 * @throws IOException if a session fails to start
	 */
	@Test
	public void reportsTheProfileThatASessionStartsUnder() throws IOException
	{
		// Requirement: R-E17
		FakeSessionPort wrapped = new FakeSessionPort();
		FakeRoleAgents agents = new FakeRoleAgents();
		SessionPort port = new ExtraPermissionSessions(wrapped, ExtraPermissions.NONE, agents);
		SessionRequest classifier = request(SessionRole.TRIAL_FAILURE_CLASSIFIER, Part.DEVELOPMENT);
		SessionRequest evaluator = request(SessionRole.EVALUATOR, Part.HELD_OUT);

		agents.define(new RoleAgentResolution("trial-failure-classifier-low", "model-b", "low"));
		requireThat(port.effectiveProfile(classifier), "classifier").isEqualTo(new TrialProfile("model-b", "low"));
		requireThat(port.effectiveProfile(evaluator), "evaluator").isEqualTo(evaluator.profile());
		port.start(classifier);
		agents.define(new RoleAgentResolution("trial-failure-classifier-low", "model-c", "high"));
		port.start(classifier);

		requireThat(wrapped.sessions().stream().map(session -> session.request().profile()).toList(), "started").
			isEqualTo(List.of(new TrialProfile("model-b", "low"), new TrialProfile("model-c", "high")));
		requireThat(wrapped.effectiveProfile(classifier), "unwrapped").isEqualTo(classifier.profile());
	}
}
