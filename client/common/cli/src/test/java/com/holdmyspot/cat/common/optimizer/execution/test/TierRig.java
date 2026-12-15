package com.holdmyspot.cat.common.optimizer.execution.test;

import com.holdmyspot.cat.common.optimizer.contract.AgentTier;
import com.holdmyspot.cat.common.optimizer.contract.ProblemTypeCase;
import com.holdmyspot.cat.common.optimizer.contract.ProblemTypeCases;
import com.holdmyspot.cat.common.optimizer.contract.Part;
import com.holdmyspot.cat.common.optimizer.contract.RoleAgent;
import com.holdmyspot.cat.common.optimizer.contract.RoleAgentResolution;
import com.holdmyspot.cat.common.optimizer.contract.TierProblemType;
import com.holdmyspot.cat.common.optimizer.contract.TrialProfile;
import com.holdmyspot.cat.common.optimizer.execution.CampaignTiers;
import com.holdmyspot.cat.common.optimizer.execution.ProblemTypeCaseAuthor;
import com.holdmyspot.cat.common.optimizer.execution.ProblemTypeProbe;
import com.holdmyspot.cat.common.optimizer.execution.TierMeasurement;
import com.holdmyspot.cat.common.optimizer.port.SessionRequest;
import com.holdmyspot.cat.common.optimizer.port.SessionResult;
import com.holdmyspot.cat.common.optimizer.port.SessionRole;
import com.holdmyspot.cat.common.optimizer.store.test.InMemoryCampaignStore;
import com.holdmyspot.cat.common.optimizer.store.test.TierMappingFixture;
import com.holdmyspot.cat.common.optimizer.store.BundledTierMapping;
import com.holdmyspot.cat.common.optimizer.port.test.FakeRoleAgents;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import tools.jackson.databind.json.JsonMapper;

/**
 * The fakes and builders that the tier mapping tests share: role agents whose tiers resolve to distinct models, a
 * scripted session port that answers problem type cases, and a problem type case author that records its jobs.
 */
final class TierRig
{
	static final JsonMapper JSON = JsonMapper.builder().build();
	static final String HARNESS = "claude";
	static final String CAMPAIGN = "tier-campaign";
	final FakeRoleAgents agents = new FakeRoleAgents();
	final Path directory;
	final InMemoryCampaignStore store = new InMemoryCampaignStore();
	final List<SessionRequest> sessions = new ArrayList<>();
	final List<RoleAgent> roles = new ArrayList<>();
	final List<String> agentNames = new ArrayList<>();
	final List<TierProblemType> written = new ArrayList<>();
	final List<List<ProblemTypeCase>> replaced = new ArrayList<>();
	private final Map<TierProblemType, ProblemTypeCases> cases = new EnumMap<>(TierProblemType.class);
	private final Map<TierProblemType, List<ProblemTypeCase>> replacements = new EnumMap<>(TierProblemType.class);
	private final Map<String, String> answers = new HashMap<>();
	private final Map<String, String> observedModels = new HashMap<>();
	private final Set<String> unobserved = new HashSet<>();
	private int movedAfter = Integer.MAX_VALUE;
	private int casesPerProblemType = ProblemTypeCases.MINIMUM;

	/**
	 * Creates a rig.
	 *
	 * @param directory a directory that campaigns must leave empty, where the tier mapping that campaigns no longer
	 *   store used to live
	 */
	TierRig(Path directory)
	{
		this.directory = directory;
		defineTiers("");
	}

	/**
	 * Defines the agent of every tier of every role that has tiers with a model and an effort named after the tier.
	 *
	 * @param suffix text that the models end with, so that a test can change every model
	 */
	void defineTiers(String suffix)
	{
		for (RoleAgent role : RoleAgent.values())
		{
			if (role.defaultTier().isEmpty())
				continue;
			for (AgentTier tier : AgentTier.values())
				agents.define(new RoleAgentResolution(role.agentName(tier), model(tier) + suffix, effort(tier)));
		}
	}

	/**
	 * Returns the model that a tier resolves to before a test changes it.
	 *
	 * @param tier the tier
	 * @return the model
	 */
	static String model(AgentTier tier)
	{
		return "model-" + tier.suffix();
	}

	/**
	 * Returns the effort that a tier resolves to before a test changes it.
	 *
	 * @param tier the tier
	 * @return the effort
	 */
	static String effort(AgentTier tier)
	{
		return "effort-" + tier.suffix();
	}

	/**
	 * Sets how many problem type cases the author writes for each problem type.
	 *
	 * @param count the number of cases
	 * @return this rig
	 */
	TierRig casesPerProblemType(int count)
	{
		this.casesPerProblemType = count;
		return this;
	}

	/**
	 * Makes the harness report another model for the sessions of a tier than the one that the tier's agent names, as it
	 * does when a model alias resolves to a concrete model.
	 *
	 * @param tier  the tier
	 * @param model the model that the harness reports
	 * @return this rig
	 */
	TierRig observed(AgentTier tier, String model)
	{
		observedModels.put(model(tier), model);
		return this;
	}

	/**
	 * Makes the harness events of the sessions of a tier name no model.
	 *
	 * @param tier the tier
	 * @return this rig
	 */
	TierRig unobserved(AgentTier tier)
	{
		unobserved.add(model(tier));
		return this;
	}

	/**
	 * Makes the harness report another model than the usual one for every session that starts after the first
	 * {@code count} sessions, as it does when a model alias moves while the measurement runs.
	 *
	 * @param count the number of sessions that report the usual model
	 * @return this rig
	 */
	TierRig movedAfter(int count)
	{
		this.movedAfter = count;
		return this;
	}

	/**
	 * Makes the sessions of a model answer a case with a given answer instead of the correct one.
	 *
	 * @param problemType   the problem type
	 * @param model  the model whose sessions answer
	 * @param caseId the case's identifier
	 * @param answer the answer
	 * @return this rig
	 */
	TierRig answer(TierProblemType problemType, String model, String caseId, String answer)
	{
		answers.put(key(problemType, model, caseId), answer);
		return this;
	}

	/**
	 * Makes the sessions of a tier answer a case wrongly, with the problem type's other answer, or with the problem
	 * type's own label if the case's correct answer is the other one.
	 *
	 * @param problemType   the problem type
	 * @param tier   the tier
	 * @param caseId the case's identifier
	 * @return this rig
	 */
	TierRig wrong(TierProblemType problemType, AgentTier tier, String caseId)
	{
		ProblemTypeCase problemTypeCase = casesOf(problemType).cases().stream().filter(candidate -> candidate.id().
			equals(caseId)).findFirst().
			orElseThrow();
		String wrongAnswer = problemType.label();
		if (problemTypeCase.correctAnswer().equals(problemType.label()))
			wrongAnswer = problemType.otherAnswer();
		return answer(problemType, model(tier), caseId, wrongAnswer);
	}

	/**
	 * Returns the problem type cases that the author writes for a problem type, creating them on first use.
	 *
	 * @param problemType the problem type
	 * @return the cases
	 */
	ProblemTypeCases casesOf(TierProblemType problemType)
	{
		return cases.computeIfAbsent(problemType, _ -> cases(problemType, casesPerProblemType, ""));
	}

	/**
	 * Builds problem type cases whose first half have the problem type as their correct answer and whose second half have
	 * the other answer.
	 *
	 * @param problemType   the problem type
	 * @param count  the number of cases
	 * @param prefix text that each case's identifier starts with
	 * @return the cases
	 */
	static ProblemTypeCases cases(TierProblemType problemType, int count, String prefix)
	{
		return TierMappingFixture.cases(problemType, count, prefix);
	}

	/**
	 * Builds one problem type case.
	 *
	 * @param problemType    the problem type
	 * @param id      the case's identifier
	 * @param answer  the correct answer
	 * @param content text that each input value holds
	 * @return the case
	 */
	static ProblemTypeCase problemTypeCase(TierProblemType problemType, String id, String answer, String content)
	{
		return TierMappingFixture.problemTypeCase(problemType, id, answer, content);
	}

	/**
	 * Returns the measurement that uses this rig's agents, sessions, author and probes, as the generator runs it.
	 *
	 * @return the measurement
	 */
	TierMeasurement measurement()
	{
		return new TierMeasurement(agents, this::run, new RigAuthor(), RigProbe::new);
	}

	/**
	 * Returns the tiers of the campaign, as a command that starts the campaign's sessions sees them.
	 *
	 * @return the tiers
	 */
	CampaignTiers tiers()
	{
		return tiers(BundledTierMapping.empty(HARNESS));
	}

	/**
	 * Returns the tiers of the campaign when CAT bundles a tier mapping for the harness.
	 *
	 * @param bundled the bundled tier mapping
	 * @return the tiers
	 */
	CampaignTiers tiers(BundledTierMapping bundled)
	{
		return new CampaignTiers(JSON, HARNESS, CAMPAIGN, agents, bundled, store);
	}

	/**
	 * Answers a session of the measurement.
	 *
	 * @param request the request
	 * @param role    the role that the session is for
	 * @param agent   the agent that the session runs under
	 * @return the result
	 */
	private SessionResult run(SessionRequest request, RoleAgent role, String agent)
	{
		sessions.add(request);
		roles.add(role);
		agentNames.add(agent);
		String[] turn = request.turns().getFirst().split("\\|");
		TierProblemType problemType = TierProblemType.valueOf(turn[0].toUpperCase(Locale.ROOT));
		String caseId = turn[1];
		String answer = answers.get(key(problemType, request.profile().model(), caseId));
		if (answer == null)
		{
			List<ProblemTypeCase> known = new ArrayList<>(casesOf(problemType).cases());
			known.addAll(replacements.getOrDefault(problemType, List.of()));
			answer = known.stream().filter(candidate -> candidate.id().equals(caseId)).findFirst().orElseThrow().
				correctAnswer();
		}
		Path none = Path.of("none");
		String configured = request.profile().model();
		String observed = observedModels.getOrDefault(configured, configured);
		String reasoning = request.profile().effort();
		if (sessions.size() > movedAfter)
			observed += "-moved";
		if (unobserved.contains(configured))
		{
			observed = null;
			reasoning = null;
		}
		return new SessionResult.Completed(none, List.of(List.of(answer)), none, none, observed, reasoning,
			null, List.of(), "none", List.of());
	}

	/**
	 * Returns the number of sessions that ran at a tier's model.
	 *
	 * @param tier the tier
	 * @return the count
	 */
	long sessionsAt(AgentTier tier)
	{
		return sessions.stream().filter(request -> request.profile().model().equals(model(tier))).count();
	}

	/**
	 * Returns the profile of a tier of a role.
	 *
	 * @param role the role
	 * @param tier the tier
	 * @return the profile
	 * @throws IOException if the agent cannot be resolved
	 */
	TrialProfile profile(RoleAgent role, AgentTier tier) throws IOException
	{
		return agents.resolve(role, tier).profile();
	}

	/**
	 * Builds the key of an answer override.
	 *
	 * @param problemType   the problem type
	 * @param model  the model
	 * @param caseId the case
	 * @return the key
	 */
	private static String key(TierProblemType problemType, String model, String caseId)
	{
		return problemType.label() + "|" + model + "|" + caseId;
	}

	/**
	 * The problem type case author that records its jobs and writes cases that this rig describes.
	 */
	private final class RigAuthor implements ProblemTypeCaseAuthor
	{
		@Override
		public ProblemTypeCases write(TierProblemType problemType)
		{
			written.add(problemType);
			return casesOf(problemType);
		}

		@Override
		public List<ProblemTypeCase> replace(TierProblemType problemType, List<ProblemTypeCase> voided)
		{
			replaced.add(voided);
			List<ProblemTypeCase> replacementCases = new ArrayList<>();
			for (ProblemTypeCase original : voided)
				replacementCases.add(problemTypeCase(problemType, original.id() + "-r1", original.correctAnswer(),
					"replacement"));
			replacements.computeIfAbsent(problemType, _ -> new ArrayList<>()).addAll(replacementCases);
			return replacementCases;
		}
	}

	/**
	 * Asks a case by naming it in the turn, and reads the session's final message as the answer.
	 */
	private static final class RigProbe implements ProblemTypeProbe
	{
		private final TierProblemType problemType;

		/**
		 * Creates a probe.
		 *
		 * @param problemType the problem type
		 */
		RigProbe(TierProblemType problemType)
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
			return new SessionRequest(role, part, Path.of("probe"), List.of(problemType.label() + "|" + problemTypeCase.id()),
				List.of(), Duration.ofMinutes(1), profile);
		}

		@Override
		public String answer(SessionResult.Completed result)
		{
			return result.responses().getLast().getLast();
		}
	}
}
