package com.holdmyspot.cat.common.optimizer.port.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static org.testng.Assert.expectThrows;

import com.holdmyspot.cat.common.optimizer.contract.AgentTier;
import com.holdmyspot.cat.common.optimizer.contract.Part;
import com.holdmyspot.cat.common.optimizer.contract.RoleAgent;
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
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import org.testng.annotations.Test;

/**
 * Tests that each optimizer role starts under the model and effort that its role agent resolves to, with fake sessions.
 */
public final class RoleLaunchTest
{
	/**
	 * Creates the test.
	 */
	public RoleLaunchTest()
	{
	}

	/**
	 * Returns a request whose profile is not the profile of any role agent.
	 *
	 * @param role the role of the session
	 * @return the request
	 */
	private static SessionRequest request(SessionRole role)
	{
		Part part = Part.DEVELOPMENT;
		if (role == SessionRole.EVALUATOR)
			part = Part.HELD_OUT;
		return new SessionRequest(role, part, Path.of("/staged").toAbsolutePath(), List.of("turn"),
			List.of(), Duration.ofMinutes(1), new TrialProfile("request-model", "request-effort"));
	}

	/**
	 * Verifies that each optimizer role starts under the model and effort of its role agent, with every job of the
	 * contract author under the one {@code contract-author} agent, and that a trial and an evaluator start under the
	 * profile in their requests.
	 *
	 * @throws IOException if a session fails to start
	 */
	@Test
	public void eachRoleStartsUnderItsAgent() throws IOException
	{
		// Requirement: R-E27
		FakeSessionPort sessions = new FakeSessionPort();
		FakeRoleAgents agents = new FakeRoleAgents();
		Map<SessionRole, RoleAgentResolution> expected = new LinkedHashMap<>();
		expected.put(SessionRole.TRIAL_FAILURE_CLASSIFIER,
			new RoleAgentResolution("trial-failure-classifier-low", "model-b", "low"));
		expected.put(SessionRole.PROMPT_APPROACH_RANKER,
			new RoleAgentResolution("prompt-approach-ranker", "model-c", "low"));
		expected.put(SessionRole.PROMPT_AUTHOR, new RoleAgentResolution("prompt-author", "model-d", "high"));
		RoleAgentResolution contractAuthor = new RoleAgentResolution("contract-author", "model-e", "high");
		expected.put(SessionRole.CONTRACT_AUTHOR, contractAuthor);
		expected.put(SessionRole.EVALUATOR_TRIALS_AUTHOR, contractAuthor);
		expected.put(SessionRole.ASSERTION_REWRITER, contractAuthor);
		expected.put(SessionRole.ALTERED_TEXT_AUTHOR, contractAuthor);
		// Requirement: R-I213
		expected.put(SessionRole.EVALUATOR_REFUSAL_ANALYST,
			new RoleAgentResolution("evaluator-refusal-analyst", "model-f", "high"));
		for (RoleAgentResolution agent : new LinkedHashSet<>(expected.values()))
			agents.define(agent);
		SessionPort port = new ExtraPermissionSessions(sessions, ExtraPermissions.NONE, agents);

		for (SessionRole role : expected.keySet())
			port.start(request(role));
		port.start(request(SessionRole.EVALUATOR));
		port.start(request(SessionRole.TRIAL));

		List<TrialProfile> profiles = new ArrayList<>();
		for (RoleAgentResolution agent : expected.values())
			profiles.add(agent.profile());
		profiles.add(request(SessionRole.EVALUATOR).profile());
		profiles.add(request(SessionRole.TRIAL).profile());
		requireThat(sessions.sessions().stream().map(session -> session.request().profile()).toList(), "profiles").
			isEqualTo(profiles);
	}

	/**
	 * Verifies that every session role other than a trial and an evaluator has a role agent, so that a role added to
	 * {@link SessionRole} cannot start under a profile that its request carries.
	 *
	 * @throws IOException if an agent cannot be resolved
	 */
	@Test
	public void everyOptimizerRoleHasAnAgent() throws IOException
	{
		// Requirement: R-E27
		SessionPort port = new ExtraPermissionSessions(new FakeSessionPort(), ExtraPermissions.NONE,
			new FakeRoleAgents());
		for (SessionRole role : SessionRole.values())
		{
			boolean hasAgent = port.roleAgent(request(role)).isPresent();
			requireThat(hasAgent, role + ".hasAgent").
				isEqualTo(role != SessionRole.TRIAL && role != SessionRole.EVALUATOR);
		}
	}

	/**
	 * Verifies that every job of the contract author names the {@code contract-author} agent, which is the agent that
	 * its session usage record names.
	 *
	 * @throws IOException if an agent cannot be resolved
	 */
	@Test
	public void contractAuthorJobsNameOneAgent() throws IOException
	{
		// Requirement: R-E27
		SessionPort port = new ExtraPermissionSessions(new FakeSessionPort(), ExtraPermissions.NONE,
			new FakeRoleAgents());
		for (SessionRole job : List.of(SessionRole.CONTRACT_AUTHOR, SessionRole.EVALUATOR_TRIALS_AUTHOR,
			SessionRole.ASSERTION_REWRITER, SessionRole.ALTERED_TEXT_AUTHOR))
		{
			requireThat(port.roleAgent(request(job)).orElseThrow().agent(), job + ".agent").
				isEqualTo("contract-author");
		}
	}

	/**
	 * Verifies that a launch of a role that has tiers, which gives no tier, runs the assertion linter at {@code medium}
	 * and the trial failure classifier at {@code low}, and that a given tier selects that tier's agent.
	 *
	 * @throws IOException if an agent cannot be resolved or a session fails to start
	 */
	@Test
	public void roleWithTiersRunsAtItsDefaultTier() throws IOException
	{
		// Requirement: R-E27
		FakeSessionPort sessions = new FakeSessionPort();
		FakeRoleAgents agents = new FakeRoleAgents();
		for (AgentTier tier : AgentTier.values())
		{
			agents.define(new RoleAgentResolution("assertion-linter-" + tier.suffix(), "linter-" + tier.suffix(), "low")).
				define(new RoleAgentResolution("trial-failure-classifier-" + tier.suffix(), "classifier-" + tier.suffix(),
					"low"));
		}
		SessionPort port = new ExtraPermissionSessions(sessions, ExtraPermissions.NONE, agents);

		requireThat(agents.resolve(RoleAgent.ASSERTION_LINTER).agent(), "linter").isEqualTo("assertion-linter-medium");
		requireThat(agents.resolve(RoleAgent.ASSERTION_LINTER).model(), "linter.model").isEqualTo("linter-medium");
		port.start(request(SessionRole.TRIAL_FAILURE_CLASSIFIER));
		requireThat(sessions.sessions().getFirst().request().profile().model(), "classifier.model").
			isEqualTo("classifier-low");
		for (AgentTier tier : AgentTier.values())
		{
			requireThat(agents.resolve(RoleAgent.ASSERTION_LINTER, tier).model(), "linter." + tier + ".model").
				isEqualTo("linter-" + tier.suffix());
			requireThat(agents.resolve(RoleAgent.TRIAL_FAILURE_CLASSIFIER, tier).model(),
				"classifier." + tier + ".model").isEqualTo("classifier-" + tier.suffix());
		}
	}

	/**
	 * Verifies that a role whose agent is gone cannot start a session and that the error names the agent, instead of the
	 * session starting under the profile in its request.
	 */
	@Test
	public void roleWithoutItsAgentDoesNotStart()
	{
		// Requirement: R-E27
		FakeSessionPort sessions = new FakeSessionPort();
		FakeRoleAgents agents = new FakeRoleAgents().remove("prompt-author");
		SessionPort port = new ExtraPermissionSessions(sessions, ExtraPermissions.NONE, agents);

		IOException e = expectThrows(IOException.class, () -> port.start(request(SessionRole.PROMPT_AUTHOR)));

		requireThat(e.getMessage(), "message").contains("prompt-author");
		requireThat(sessions.sessions(), "sessions").isEmpty();
	}
}
