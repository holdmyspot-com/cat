package com.holdmyspot.cat.common.optimizer.report;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.campaign.Applicability;
import com.holdmyspot.cat.common.optimizer.campaign.AuditEntry;
import com.holdmyspot.cat.common.optimizer.campaign.AuditLog;
import com.holdmyspot.cat.common.optimizer.campaign.Campaign;
import com.holdmyspot.cat.common.optimizer.campaign.Harness;
import com.holdmyspot.cat.common.optimizer.contract.Assertion;
import com.holdmyspot.cat.common.optimizer.contract.AssertionEvaluatorSetting;
import com.holdmyspot.cat.common.optimizer.contract.AssertionEvaluatorTierResolution;
import com.holdmyspot.cat.common.optimizer.contract.Contract;
import com.holdmyspot.cat.common.optimizer.contract.PromptTest;
import com.holdmyspot.cat.common.optimizer.execution.EvaluatorSelection;
import com.holdmyspot.cat.common.optimizer.port.AssertionEvaluatorTiers;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;

/**
 * The evaluator of each evaluated assertion in each harness, and how much of the evaluation the xhigh-tier evaluator
 * does.
 * <p>
 * An assertion that the contract records no valid setting for, because it records none or its setting is stale, is not
 * evaluated: the report lists it with the cause and counts it in neither share. Each audited trial is attributed to
 * the harness whose evaluators decided it, so a campaign that more than one harness evaluates counts it for that
 * harness only.
 * <p>
 * <b>Thread Safety:</b> This class is immutable and thread-safe.
 *
 * @param settings the evaluator of each evaluated assertion, in the order of the harnesses, tests and
 *   assertions
 * @param shares the xhigh-tier evaluator's share of each harness's evaluation, for each harness that has evaluated
 *   assertions or evaluator sessions
 */
public record EvaluatorReport(List<EvaluatorSettingEntry> settings, List<EvaluatorShares> shares)
{
	/**
	 * The report of a campaign that has no confirmed contract.
	 */
	public static final EvaluatorReport NONE = new EvaluatorReport(List.of(), List.of());
	private static final String UNRECORDED_REASON = "no reason recorded";

	/**
	 * Creates a report.
	 *
	 * @param settings the evaluator of each evaluated assertion
	 * @param shares the xhigh-tier evaluator's share of each harness's evaluation
	 * @throws NullPointerException if any argument is null
	 */
	public EvaluatorReport
	{
		requireThat(settings, "settings").isNotNull();
		requireThat(shares, "shares").isNotNull();
		settings = List.copyOf(settings);
		shares = List.copyOf(shares);
	}

	/**
	 * Builds the report of a campaign.
	 *
	 * @param campaign the campaign
	 * @param evidence what the campaign does not persist
	 * @return the report, which is empty if the campaign has no confirmed contract
	 * @throws NullPointerException if any argument is null
	 */
	public static EvaluatorReport of(Campaign campaign, ReportEvidence evidence)
	{
		requireThat(campaign, "campaign").isNotNull();
		requireThat(evidence, "evidence").isNotNull();
		if (!campaign.isConfirmed())
			return NONE;
		Contract contract = campaign.contract();
		TokenUsageProfile usage = evidence.tokenUsage();
		Set<Harness> harnesses = EnumSet.copyOf(campaign.header().evaluationHarnesses());
		List<EvaluatorSettingEntry> settings = new ArrayList<>();
		List<EvaluatorShares> shares = new ArrayList<>();
		for (Harness harness : harnesses)
		{
			int assertions = 0;
			int xhighAssertions = 0;
			Map<String, Integer> assertionReasons = new TreeMap<>();
			for (PromptTest test : contract.tests())
			{
				for (Assertion assertion : test.evaluatedAssertions())
				{
					EvaluatorSettingEntry entry = entry(contract, harness, test.id(), assertion.id(), evidence);
					settings.add(entry);
					if (!entry.evaluated())
						continue;
					++assertions;
					if (entry.xhigh())
					{
						++xhighAssertions;
						String reason = entry.reason();
						if (reason == null)
							reason = UNRECORDED_REASON;
						assertionReasons.merge(reason, 1, Integer::sum);
					}
				}
			}
			int sessions = 0;
			int xhighSessions = 0;
			int sessionsWithoutAgent = 0;
			Map<String, Integer> sessionStages = new TreeMap<>();
			if (usage != null)
			{
				for (TokenUsageProfile.EvaluatorSessions row : usage.evaluatorSessions())
				{
					if (row.harness() != harness)
						continue;
					sessions += row.sessions();
					if (row.agent() == null)
						sessionsWithoutAgent += row.sessions();
					else if (row.agent().equals(AssertionEvaluatorTiers.XHIGH_AGENT))
					{
						xhighSessions += row.sessions();
						sessionStages.merge(row.stage().label(), row.sessions(), Integer::sum);
					}
				}
			}
			if (assertions > 0 || sessions > 0)
			{
				shares.add(new EvaluatorShares(harness, assertions, xhighAssertions, assertionReasons, sessions,
					xhighSessions, sessionsWithoutAgent, sessionStages));
			}
		}
		return new EvaluatorReport(settings, shares);
	}

	/**
	 * Returns the evaluator of one assertion in one harness.
	 * <p>
	 * An assertion that the contract records no setting for, or whose evaluator setting is stale, has no evaluator.
	 *
	 * @param contract the confirmed contract
	 * @param harness the harness
	 * @param test the identifier of the assertion's test
	 * @param assertion the identifier of the assertion
	 * @param evidence what the campaign does not persist
	 * @return the evaluator setting
	 */
	private static EvaluatorSettingEntry entry(Contract contract, Harness harness, String test,
		String assertion, ReportEvidence evidence)
	{
		Optional<AssertionEvaluatorSetting> setting = contract.evaluatorSetting(harness, test, assertion);
		int pilot = 0;
		for (PilotAgreement agreement : evidence.pilotAgreements())
		{
			if (agreement.harness() == harness && agreement.test().equals(test) &&
				agreement.assertion().equals(assertion))
			{
				pilot += agreement.trials();
			}
		}
		int audited = 0;
		for (AuditLog.AuditCount count : evidence.auditCounts())
		{
			if (count.harness() == harness && count.test().equals(test) && count.assertion().equals(assertion))
				audited += count.audited();
		}
		int disagreements = 0;
		for (AuditEntry entry : evidence.auditQueue())
		{
			if (entry.harness() == harness && entry.test().equals(test) && entry.assertion().equals(assertion))
				++disagreements;
		}
		int agreed = Math.max(0, audited - disagreements);
		Map<String, AssertionEvaluatorTierResolution> current = evidence.currentEvaluators().get(harness);
		if (setting.isEmpty())
			return new EvaluatorSettingEntry(harness, test, assertion, null, null, null, null, 0, 0, null, false);
		AssertionEvaluatorSetting recorded = setting.orElseThrow();
		String stale = staleness(harness, recorded.resolution(), current);
		if (stale != null)
			return new EvaluatorSettingEntry(harness, test, assertion, null, null, null, null, 0, 0, stale, false);
		boolean noTierTried = AssertionEvaluatorTiers.XHIGH_AGENT.equals(recorded.resolution().agent()) &&
			EvaluatorSelection.NO_CHEAPER_TIER_PASSED.equals(recorded.reason()) && current != null &&
			!current.keySet().containsAll(AssertionEvaluatorTiers.CHEAPER_AGENTS);
		return new EvaluatorSettingEntry(harness, test, assertion, recorded.resolution().agent(),
			recorded.resolution().model(), recorded.resolution().effort(), recorded.reason(), pilot, agreed, null,
			noTierTried);
	}

	/**
	 * Returns why an evaluator setting is stale.
	 *
	 * @param harness the harness that runs the evaluator
	 * @param recorded the resolution that the evaluator setting records
	 * @param current what each evaluator agent of the harness resolves to now, or {@code null} if the harness could not
	 *   be resolved
	 * @return the cause, or {@code null} if the evaluator setting still holds or the harness could not be resolved
	 */
	private static String staleness(Harness harness, AssertionEvaluatorTierResolution recorded,
		Map<String, AssertionEvaluatorTierResolution> current)
	{
		if (current == null)
			return null;
		Optional<AssertionEvaluatorTierResolution> now = Optional.ofNullable(current.get(recorded.agent()));
		if (!Applicability.evaluatorSettingStale(recorded, now))
			return null;
		if (now.isEmpty())
			return recorded.agent() + " no longer exists in " + harness.commandName();
		return recorded.agent() + " now resolves to " + now.get().model() + " at " + now.get().effort() +
			" effort, not " + recorded.model() + " at " + recorded.effort() + " effort";
	}

	/**
	 * Returns the statements of the evaluator settings that the claim lists.
	 *
	 * @return one statement for each evaluated assertion, each beginning with the assertion and its harness
	 */
	List<String> statements()
	{
		List<String> statements = new ArrayList<>();
		for (EvaluatorSettingEntry entry : settings)
		{
			statements.add(entry.test() + " / " + entry.assertion() + " in " +
				entry.harness().commandName() + ": " + entry.statement());
		}
		return statements;
	}

	/**
	 * Indicates whether a cheaper tier than the xhigh tier decides an assertion.
	 *
	 * @return {@code true} if one does
	 */
	boolean hasCheaperTier()
	{
		return settings.stream().anyMatch(entry -> entry.evaluated() && !entry.xhigh());
	}

	/**
	 * Returns the lines of the text status that show the xhigh-tier evaluator's shares and the assertions that are not
	 * evaluated.
	 *
	 * @return the lines, or none if there is nothing to show
	 */
	List<String> render()
	{
		List<String> lines = new ArrayList<>();
		Map<Harness, Integer> notEvaluated = new EnumMap<>(Harness.class);
		for (EvaluatorSettingEntry entry : settings)
		{
			if (!entry.evaluated())
				notEvaluated.merge(entry.harness(), 1, Integer::sum);
		}
		if (shares.isEmpty() && notEvaluated.isEmpty())
			return lines;
		lines.add("Evaluator shares (an assertion with no valid evaluator setting is not evaluated and is in neither " +
			"share; no share pauses or stops the campaign):");
		for (Harness harness : EnumSet.allOf(Harness.class))
		{
			for (EvaluatorShares share : shares)
			{
				if (share.harness() != harness)
					continue;
				if (share.assertions() > 0)
					lines.add("  " + share.assertionLine());
				if (share.sessions() > 0)
					lines.add("  " + share.sessionLine());
			}
			Integer count = notEvaluated.get(harness);
			if (count == null)
				continue;
			if (count == 1)
			{
				lines.add("  " + harness.commandName() + ": 1 evaluated assertion is not evaluated because it has no " +
					"valid evaluator setting");
			}
			else
			{
				lines.add("  " + harness.commandName() + ": " + count + " evaluated assertions are not evaluated " +
					"because they have no valid evaluator setting");
			}
		}
		return lines;
	}
}
