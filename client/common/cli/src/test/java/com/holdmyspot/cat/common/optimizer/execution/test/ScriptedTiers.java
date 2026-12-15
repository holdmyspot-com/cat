package com.holdmyspot.cat.common.optimizer.execution.test;

import com.holdmyspot.cat.common.optimizer.contract.AgentTier;
import com.holdmyspot.cat.common.optimizer.contract.Part;
import com.holdmyspot.cat.common.optimizer.contract.ProblemTypeCase;
import com.holdmyspot.cat.common.optimizer.contract.ProblemTypeCases;
import com.holdmyspot.cat.common.optimizer.contract.RoleAgent;
import com.holdmyspot.cat.common.optimizer.contract.RoleAgentResolution;
import com.holdmyspot.cat.common.optimizer.contract.TierProblemType;
import com.holdmyspot.cat.common.optimizer.contract.TrialProfile;
import com.holdmyspot.cat.common.optimizer.execution.ProblemTypeCaseAuthor;
import com.holdmyspot.cat.common.optimizer.execution.ProblemTypeProbe;
import com.holdmyspot.cat.common.optimizer.execution.TierJournal;
import com.holdmyspot.cat.common.optimizer.execution.TierMeasurement;
import com.holdmyspot.cat.common.optimizer.port.SessionRequest;
import com.holdmyspot.cat.common.optimizer.port.SessionResult;
import com.holdmyspot.cat.common.optimizer.port.SessionRole;
import com.holdmyspot.cat.common.optimizer.port.test.FakeRoleAgents;
import com.holdmyspot.cat.common.optimizer.store.test.TierMappingFixture;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * The sessions, contract author and probes of a tier measurement that tests of concurrent and repeated measurements
 * script, each of them safe to call from several threads. Every problem type has six cases: the first three have the
 * problem type as their correct answer and the other three have the other answer. A tier answers each case correctly
 * unless the test names the case and the tier as wrong, and a replacement of a case has the correct answer of the case
 * that it replaces.
 */
final class ScriptedTiers
{
	/**
	 * Intercepts a session before the script answers it.
	 */
	@FunctionalInterface
	interface Interception
	{
		/**
		 * Intercepts a session.
		 *
		 * @param request the session's request
		 * @return the result that ends the session in place of the script's answer, or {@code null} to let the script
		 *         answer
		 * @throws IOException          if the session cannot run
		 * @throws InterruptedException if the session is interrupted
		 */
		SessionResult intercept(SessionRequest request) throws IOException, InterruptedException;
	}

	final FakeRoleAgents agents = new FakeRoleAgents();
	/**
	 * What each session that ran was asked, as {@code <tier suffix>/<case identifier>}, in the order that the sessions
	 * started.
	 */
	final List<String> asked = Collections.synchronizedList(new ArrayList<>());
	final AtomicInteger authorWrites = new AtomicInteger();
	final AtomicInteger authorReplacements = new AtomicInteger();
	final AtomicInteger running = new AtomicInteger();
	final AtomicInteger peak = new AtomicInteger();
	private final Set<String> wrong = Collections.synchronizedSet(new HashSet<>());
	private volatile Interception interception = _ -> null;

	/**
	 * Creates the script, which defines the agent of every tier of every role that has tiers.
	 */
	ScriptedTiers()
	{
		for (RoleAgent role : RoleAgent.values())
		{
			if (role.defaultTier().isEmpty())
				continue;
			for (AgentTier tier : AgentTier.values())
			{
				agents.define(new RoleAgentResolution(role.agentName(tier), "model-" + tier.suffix(),
					"effort-" + tier.suffix()));
			}
		}
	}

	/**
	 * Makes a tier answer a case wrongly: with the problem type's other answer, or with its label if the case's correct
	 * answer is the other answer.
	 *
	 * @param tier   the tier
	 * @param caseId the case's identifier
	 * @return this script
	 */
	ScriptedTiers wrong(AgentTier tier, String caseId)
	{
		wrong.add(tier.suffix() + "/" + caseId);
		return this;
	}

	/**
	 * Makes every tier answer a case wrongly, so that the case is void.
	 *
	 * @param caseId the case's identifier
	 * @return this script
	 */
	ScriptedTiers wrongAtEveryTier(String caseId)
	{
		for (AgentTier tier : AgentTier.values())
			wrong(tier, caseId);
		return this;
	}

	/**
	 * Sets what intercepts each session before the script answers it.
	 *
	 * @param interception the interception
	 * @return this script
	 */
	ScriptedTiers intercept(Interception interception)
	{
		this.interception = interception;
		return this;
	}

	/**
	 * Returns the measurement that uses this script.
	 *
	 * @param journal remembers the completed sessions
	 * @param limit   the most sessions that run at once
	 * @return the measurement
	 */
	TierMeasurement measurement(TierJournal journal, int limit)
	{
		return new TierMeasurement(agents, (request, _, _) -> run(request), new Author(), Probe::new, journal, limit);
	}

	/**
	 * Returns what a session was asked, as the script names it.
	 *
	 * @param request the session's request
	 * @return {@code <tier suffix>/<case identifier>}
	 */
	static String name(SessionRequest request)
	{
		String model = request.profile().model();
		return model.substring("model-".length()) + "/" + request.turns().getFirst().split("\\|")[1];
	}

	/**
	 * Answers a session.
	 *
	 * @param request the request
	 * @return the result
	 * @throws IOException          if the interception fails the session
	 * @throws InterruptedException if the session is interrupted
	 */
	private SessionResult run(SessionRequest request) throws IOException, InterruptedException
	{
		asked.add(name(request));
		int now = running.incrementAndGet();
		peak.accumulateAndGet(now, Math::max);
		try
		{
			SessionResult intercepted = interception.intercept(request);
			if (intercepted != null)
				return intercepted;
		}
		finally
		{
			running.decrementAndGet();
		}
		String[] turn = request.turns().getFirst().split("\\|");
		TierProblemType problemType = TierProblemType.valueOf(turn[0].toUpperCase(Locale.ROOT));
		String answer = correctAnswer(problemType, turn[1]);
		if (wrong.contains(name(request)))
		{
			answer = problemType.label();
			if (answer.equals(correctAnswer(problemType, turn[1])))
				answer = problemType.otherAnswer();
		}
		Path none = Path.of("none");
		return new SessionResult.Completed(none, List.of(List.of(answer)), none, none, request.profile().model(),
			request.profile().effort(), null, List.of(), "none", List.of());
	}

	/**
	 * Returns the correct answer of a case.
	 *
	 * @param problemType the problem type
	 * @param caseId      the case's identifier, which may end with {@code -r1}
	 * @return the answer
	 */
	private static String correctAnswer(TierProblemType problemType, String caseId)
	{
		if (Integer.parseInt(caseId.split("-")[1]) <= 3)
			return problemType.label();
		return problemType.otherAnswer();
	}

	/**
	 * The contract author that writes six cases and a replacement for each void case.
	 */
	private final class Author implements ProblemTypeCaseAuthor
	{
		@Override
		public ProblemTypeCases write(TierProblemType problemType)
		{
			authorWrites.incrementAndGet();
			return TierMappingFixture.cases(problemType, 6, "");
		}

		@Override
		public List<ProblemTypeCase> replace(TierProblemType problemType, List<ProblemTypeCase> voided)
		{
			authorReplacements.incrementAndGet();
			List<ProblemTypeCase> replacements = new ArrayList<>();
			for (ProblemTypeCase original : voided)
			{
				replacements.add(TierMappingFixture.problemTypeCase(problemType, original.id() + "-r1",
					original.correctAnswer(), "replacement"));
			}
			return replacements;
		}
	}

	/**
	 * A probe that asks a case by naming it in the turn and reads the session's final message as the answer.
	 */
	private static final class Probe implements ProblemTypeProbe
	{
		private final TierProblemType problemType;

		/**
		 * Creates a probe.
		 *
		 * @param problemType the problem type
		 */
		Probe(TierProblemType problemType)
		{
			this.problemType = problemType;
		}

		@Override
		public SessionRequest request(TrialProfile profile, ProblemTypeCase problemTypeCase)
		{
			SessionRole role = SessionRole.TRIAL_FAILURE_CLASSIFIER;
			Part part = Part.DEVELOPMENT;
			if (problemType.role() == RoleAgent.ASSERTION_LINTER)
			{
				role = SessionRole.EVALUATOR;
				part = Part.HELD_OUT;
			}
			return new SessionRequest(role, part, Path.of("probe"),
				List.of(problemType.label() + "|" + problemTypeCase.id()), List.of(), Duration.ofMinutes(1), profile);
		}

		@Override
		public String answer(SessionResult.Completed result)
		{
			return result.responses().getLast().getLast();
		}
	}
}
