package com.holdmyspot.cat.common.optimizer.execution.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.campaign.Harness;
import com.holdmyspot.cat.common.optimizer.campaign.OptimizationStage;
import com.holdmyspot.cat.common.optimizer.campaign.SessionUsageRecord;
import com.holdmyspot.cat.common.optimizer.contract.Part;
import com.holdmyspot.cat.common.optimizer.contract.RoleAgentResolution;
import com.holdmyspot.cat.common.optimizer.contract.TrialProfile;
import com.holdmyspot.cat.common.optimizer.execution.RecordedSessions;
import com.holdmyspot.cat.common.optimizer.execution.SessionUsageRecorder;
import com.holdmyspot.cat.common.optimizer.port.ExtraPermissionSessions;
import com.holdmyspot.cat.common.optimizer.port.SessionRequest;
import com.holdmyspot.cat.common.optimizer.port.SessionResult;
import com.holdmyspot.cat.common.optimizer.port.SessionRole;
import com.holdmyspot.cat.common.optimizer.port.TokenUsage;
import com.holdmyspot.cat.common.optimizer.port.test.FakeRoleAgents;
import com.holdmyspot.cat.common.optimizer.port.test.FakeSessionPort;
import com.holdmyspot.cat.common.optimizer.store.CampaignStore;
import com.holdmyspot.cat.common.optimizer.store.test.InMemoryCampaignStore;
import com.holdmyspot.cat.common.runner.policy.ExtraPermissions;

import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.testng.annotations.Test;

/**
 * Tests the session port that writes a usage record for each session that a command starts outside the driver.
 */
public final class RecordedSessionsTest
{
	private static final String CAMPAIGN = "campaign";
	private static final TokenUsage USAGE = new TokenUsage(1_000, 400, 200, 50);

	/**
	 * Creates the test.
	 */
	public RecordedSessionsTest()
	{
	}

	/**
	 * Returns a request.
	 *
	 * @param role the role of the session
	 * @return the request
	 */
	private static SessionRequest request(SessionRole role)
	{
		Part part = Part.DEVELOPMENT;
		if (role == SessionRole.EVALUATOR)
			part = Part.HELD_OUT;
		return new SessionRequest(role, part, Path.of("/staged").toAbsolutePath(), List.of("turn"), List.of(),
			Duration.ofMinutes(1), new TrialProfile("model-a", "low"));
	}

	/**
	 * Returns a completed result that reports counts.
	 *
	 * @param usage the counts
	 * @return the result
	 */
	private static SessionResult.Completed completed(TokenUsage usage)
	{
		return new SessionResult.Completed(Path.of("transcript"), List.of(List.of("reply")), Path.of("effects"),
			Path.of("project"), null, null, usage, List.of(), "sources", List.of());
	}

	/**
	 * A session that the port starts has a record that names the port's harness and stage, the request's role, model and
	 * effort, and no agent for a role that has none, and the record gets the session's counts when it ends.
	 *
	 * @throws IOException if the store cannot be read
	 */
	@Test
	public void sessionIsRecordedAtThePortsStage() throws IOException
	{
		// Requirement: R-E17
		InMemoryCampaignStore store = new InMemoryCampaignStore();
		FakeSessionPort wrapped = new FakeSessionPort();
		RecordedSessions port = new RecordedSessions(wrapped, new SessionUsageRecorder(store, CAMPAIGN), Harness.CLAUDE,
			OptimizationStage.GUARD_PILOT);

		port.start(request(SessionRole.TRIAL));
		wrapped.sessions().getFirst().end(completed(USAGE));

		List<SessionUsageRecord> records = store.readSessionUsage(CAMPAIGN);
		requireThat(records.isEmpty(), "empty").isFalse();
		SessionUsageRecord last = records.getLast();
		requireThat(last.harness(), "harness").isEqualTo(Harness.CLAUDE);
		requireThat(last.stage(), "stage").isEqualTo(OptimizationStage.GUARD_PILOT);
		requireThat(last.role(), "role").isEqualTo("trial");
		requireThat(last.agent(), "agent").isNull();
		requireThat(last.model(), "model").isEqualTo("model-a");
		requireThat(last.effort(), "effort").isEqualTo("low");
		requireThat(last.usage(), "usage").isEqualTo(USAGE);
	}

	/**
	 * A session of a role that has an agent is recorded under the agent and the model and effort that the agent
	 * resolves to.
	 *
	 * @throws IOException if the store cannot be read
	 */
	@Test
	public void roleSessionIsRecordedUnderItsAgent() throws IOException
	{
		// Requirement: R-E27
		InMemoryCampaignStore store = new InMemoryCampaignStore();
		FakeSessionPort wrapped = new FakeSessionPort();
		FakeRoleAgents agents = new FakeRoleAgents().
			define(new RoleAgentResolution("contract-author", "author-model", "author-effort"));
		RecordedSessions port = new RecordedSessions(new ExtraPermissionSessions(wrapped, ExtraPermissions.NONE, agents),
			new SessionUsageRecorder(store, CAMPAIGN), Harness.CLAUDE, OptimizationStage.DERIVATION);

		port.start(request(SessionRole.CONTRACT_AUTHOR));

		SessionUsageRecord record = store.readSessionUsage(CAMPAIGN).getLast();
		requireThat(record.stage(), "stage").isEqualTo(OptimizationStage.DERIVATION);
		requireThat(record.role(), "role").isEqualTo("contract author");
		requireThat(record.agent(), "agent").isEqualTo("contract-author");
		requireThat(record.model(), "model").isEqualTo("author-model");
		requireThat(record.effort(), "effort").isEqualTo("author-effort");
	}

	/**
	 * A caller that names the role and agent of a session gets a record with them.
	 *
	 * @throws IOException if the store cannot be read
	 */
	@Test
	public void namedRoleAndAgentAreRecorded() throws IOException
	{
		// Requirement: R-E29
		InMemoryCampaignStore store = new InMemoryCampaignStore();
		FakeSessionPort wrapped = new FakeSessionPort();
		RecordedSessions port = new RecordedSessions(wrapped, new SessionUsageRecorder(store, CAMPAIGN), Harness.CLAUDE,
			OptimizationStage.LINT);

		port.start(request(SessionRole.EVALUATOR), "assertion linter", "assertion-linter-medium");

		SessionUsageRecord record = store.readSessionUsage(CAMPAIGN).getLast();
		requireThat(record.stage(), "stage").isEqualTo(OptimizationStage.LINT);
		requireThat(record.role(), "role").isEqualTo("assertion linter");
		requireThat(record.agent(), "agent").isEqualTo("assertion-linter-medium");
		requireThat(record.model(), "model").isEqualTo("model-a");
	}

	/**
	 * A port for another stage records its sessions under that stage and shares the first port's recorder, so that a
	 * record that cannot be written stops the sessions of both.
	 *
	 * @throws IOException if the store cannot be read
	 */
	@Test
	public void portForAnotherStageRecordsUnderThatStage() throws IOException
	{
		// Requirement: R-E17
		InMemoryCampaignStore store = new InMemoryCampaignStore();
		FakeSessionPort wrapped = new FakeSessionPort();
		RecordedSessions derivation = new RecordedSessions(wrapped, new SessionUsageRecorder(store, CAMPAIGN),
			Harness.CLAUDE, OptimizationStage.DERIVATION);

		derivation.withStage(OptimizationStage.LINT).start(request(SessionRole.TRIAL));
		derivation.start(request(SessionRole.TRIAL));

		List<OptimizationStage> stages = store.readSessionUsage(CAMPAIGN).stream().map(SessionUsageRecord::stage).
			distinct().sorted().toList();
		requireThat(stages, "stages").isEqualTo(List.of(OptimizationStage.DERIVATION, OptimizationStage.LINT));
	}

	/**
	 * An evaluator session whose agent the caller names is recorded under that agent and the request's own model and
	 * effort, which the agent resolved to.
	 *
	 * @throws IOException if the store cannot be read
	 */
	@Test
	public void evaluatorIsRecordedUnderItsAgent() throws IOException
	{
		// Requirement: R-E17
		InMemoryCampaignStore store = new InMemoryCampaignStore();
		RecordedSessions port = new RecordedSessions(new FakeSessionPort(), new SessionUsageRecorder(store, CAMPAIGN),
			Harness.CODEX, OptimizationStage.GUARD_PILOT);

		port.startEvaluator(request(SessionRole.EVALUATOR), "assertion-evaluator-xhigh");

		SessionUsageRecord record = store.readSessionUsage(CAMPAIGN).getLast();
		requireThat(record.stage(), "stage").isEqualTo(OptimizationStage.GUARD_PILOT);
		requireThat(record.role(), "role").isEqualTo("evaluator");
		requireThat(record.agent(), "agent").isEqualTo("assertion-evaluator-xhigh");
		requireThat(record.model(), "model").isEqualTo("model-a");
		requireThat(record.effort(), "effort").isEqualTo("low");
	}

	/**
	 * An evaluator session whose caller names no agent is recorded under the port's evaluator agent, including after the
	 * port changes its stage, and an agent that the caller names takes its place.
	 *
	 * @throws IOException if the store cannot be read
	 */
	@Test
	public void unnamedEvaluatorAgentFallsBackToThePorts() throws IOException
	{
		// Requirement: R-E17
		InMemoryCampaignStore store = new InMemoryCampaignStore();
		RecordedSessions port = new RecordedSessions(new FakeSessionPort(), new SessionUsageRecorder(store, CAMPAIGN),
			Harness.CLAUDE, OptimizationStage.LINT).withEvaluatorAgent("assertion-evaluator-xhigh").
			withStage(OptimizationStage.GUARD_PILOT);

		port.startEvaluator(request(SessionRole.EVALUATOR), null);
		port.startEvaluator(request(SessionRole.EVALUATOR), "assertion-evaluator-low");

		List<SessionUsageRecord> records = store.readSessionUsage(CAMPAIGN);
		requireThat(records.stream().map(SessionUsageRecord::agent).toList(), "agents").
			isEqualTo(List.of("assertion-evaluator-xhigh", "assertion-evaluator-low"));
	}

	/**
	 * A trial that a recovering port starts is recorded like any other session.
	 *
	 * @throws IOException if the store cannot be read
	 */
	@Test
	public void recoverableTrialIsRecorded() throws IOException
	{
		// Requirement: R-E17
		InMemoryCampaignStore store = new InMemoryCampaignStore();
		FakeSessionPort wrapped = new FakeSessionPort();
		RecordedSessions port = new RecordedSessions(wrapped, new SessionUsageRecorder(store, CAMPAIGN), Harness.CLAUDE,
			OptimizationStage.LINT);

		port.startTrial(request(SessionRole.TRIAL), UUID.randomUUID(), Optional.empty());

		requireThat(store.readSessionUsage(CAMPAIGN).size(), "records").isEqualTo(1);
	}

	/**
	 * A record that cannot be written stops the next session that the port starts.
	 *
	 * @throws IOException if the fixture cannot be used
	 */
	@Test
	public void unwritableRecordStopsTheNextSession() throws IOException
	{
		// Requirement: R-E17
		InMemoryCampaignStore real = new InMemoryCampaignStore();
		CampaignStore refusing = (CampaignStore) Proxy.newProxyInstance(CampaignStore.class.getClassLoader(),
			new Class<?>[]{CampaignStore.class}, (_, method, arguments) ->
			{
				if (method.getName().equals("appendSessionUsage"))
					throw new IOException("The usage records cannot be stored");
				try
				{
					return method.invoke(real, arguments);
				}
				catch (InvocationTargetException e)
				{
					throw e.getCause();
				}
			});
		FakeSessionPort wrapped = new FakeSessionPort();
		RecordedSessions port = new RecordedSessions(wrapped, new SessionUsageRecorder(refusing, CAMPAIGN),
			Harness.CLAUDE, OptimizationStage.LINT);
		port.start(request(SessionRole.TRIAL));

		boolean stopped = false;
		try
		{
			port.start(request(SessionRole.TRIAL));
		}
		catch (IOException e)
		{
			stopped = true;
			requireThat(e.getMessage(), "message").contains("cannot be stored");
		}
		requireThat(stopped, "stopped").isTrue();
		requireThat(wrapped.sessions().size(), "started").isEqualTo(1);
	}
}
