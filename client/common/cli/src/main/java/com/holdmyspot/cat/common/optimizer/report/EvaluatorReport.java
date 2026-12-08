package com.holdmyspot.cat.common.optimizer.report;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.campaign.AuditEntry;
import com.holdmyspot.cat.common.optimizer.campaign.AuditLog;
import com.holdmyspot.cat.common.optimizer.campaign.Campaign;
import com.holdmyspot.cat.common.optimizer.campaign.Harness;
import com.holdmyspot.cat.common.optimizer.campaign.OptimizationStage;
import com.holdmyspot.cat.common.optimizer.contract.Assertion;
import com.holdmyspot.cat.common.optimizer.contract.AssertionEvaluatorSetting;
import com.holdmyspot.cat.common.optimizer.contract.Contract;
import com.holdmyspot.cat.common.optimizer.contract.PromptTest;
import com.holdmyspot.cat.common.optimizer.contract.TrialProfile;
import com.holdmyspot.cat.common.optimizer.port.AssertionEvaluatorTiers;
import java.util.ArrayList;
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
 * An assertion that the contract records no setting for is decided by the xhigh-tier evaluator, as a contract confirmed
 * before evaluator selection existed has no settings at all. Audit counts do not name a harness, so a campaign that
 * more than one harness evaluates attributes no audited trial to a harness's evaluator, which can only understate
 * its agreement counts.
 * <p>
 * <b>Thread Safety:</b> This class is immutable and thread-safe.
 *
 * @param certifications the evaluator of each evaluated assertion, in the order of the harnesses, tests and
 *   assertions
 * @param shares the xhigh-tier evaluator's share of each harness's evaluation, for each harness that has evaluated
 *   assertions or evaluator sessions
 */
public record EvaluatorReport(List<EvaluatorCertification> certifications, List<EvaluatorShares> shares)
{
	/**
	 * The report of a campaign that has no confirmed contract.
	 */
	public static final EvaluatorReport NONE = new EvaluatorReport(List.of(), List.of());
	private static final String UNRECORDED_REASON = "no reason recorded";

	/**
	 * Creates a report.
	 *
	 * @param certifications the evaluator of each evaluated assertion
	 * @param shares the xhigh-tier evaluator's share of each harness's evaluation
	 * @throws NullPointerException if any argument is null
	 */
	public EvaluatorReport
	{
		requireThat(certifications, "certifications").isNotNull();
		requireThat(shares, "shares").isNotNull();
		certifications = List.copyOf(certifications);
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
		boolean auditsAttributed = harnesses.size() == 1;
		List<EvaluatorCertification> certifications = new ArrayList<>();
		List<EvaluatorShares> shares = new ArrayList<>();
		for (Harness harness : harnesses)
		{
			TrialProfile fallback = contract.evaluator().profile();
			if (usage != null && usage.bindings().containsKey(harness))
				fallback = usage.bindings().get(harness);
			int assertions = 0;
			int xhighAssertions = 0;
			Map<String, Integer> assertionReasons = new TreeMap<>();
			for (PromptTest test : contract.tests())
			{
				for (Assertion assertion : test.evaluatedAssertions())
				{
					EvaluatorCertification certification = certification(contract, harness, test.id(),
						assertion.id(), fallback, auditsAttributed, evidence);
					certifications.add(certification);
					++assertions;
					if (certification.xhigh())
					{
						++xhighAssertions;
						String reason = certification.reason();
						if (reason == null)
							reason = UNRECORDED_REASON;
						assertionReasons.merge(reason, 1, Integer::sum);
					}
				}
			}
			int sessions = 0;
			int xhighSessions = 0;
			int sessionsWithoutAgent = 0;
			Map<String, Integer> sessionReasons = new TreeMap<>();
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
						sessionReasons.merge(work(row.stage()), row.sessions(), Integer::sum);
					}
				}
			}
			if (assertions > 0 || sessions > 0)
			{
				shares.add(new EvaluatorShares(harness, assertions, xhighAssertions, assertionReasons, sessions,
					xhighSessions, sessionsWithoutAgent, sessionReasons));
			}
		}
		return new EvaluatorReport(certifications, shares);
	}

	/**
	 * Returns the evaluator of one assertion in one harness.
	 *
	 * @param contract the confirmed contract
	 * @param harness the harness
	 * @param test the identifier of the assertion's test
	 * @param assertion the identifier of the assertion
	 * @param fallback the model and effort of the xhigh-tier evaluator for an assertion that has no setting
	 * @param auditsAttributed {@code true} if the audited trials belong to this harness's evaluator
	 * @param evidence what the campaign does not persist
	 * @return the certification
	 */
	private static EvaluatorCertification certification(Contract contract, Harness harness, String test,
		String assertion, TrialProfile fallback, boolean auditsAttributed, ReportEvidence evidence)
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
		int agreed = 0;
		if (auditsAttributed)
		{
			int audited = 0;
			for (AuditLog.AuditCount count : evidence.auditCounts())
			{
				if (count.test().equals(test) && count.assertion().equals(assertion))
					audited += count.audited();
			}
			int disagreements = 0;
			for (AuditEntry entry : evidence.auditQueue())
			{
				if (entry.test().equals(test) && entry.assertion().equals(assertion))
					++disagreements;
			}
			agreed = Math.max(0, audited - disagreements);
		}
		if (setting.isEmpty())
		{
			return new EvaluatorCertification(harness, test, assertion, AssertionEvaluatorTiers.XHIGH_AGENT,
				fallback.model(), fallback.effort(), AssertionEvaluatorSetting.CONFIRMED_BEFORE_CALIBRATION, pilot,
				agreed);
		}
		AssertionEvaluatorSetting recorded = setting.orElseThrow();
		return new EvaluatorCertification(harness, test, assertion, recorded.resolution().agent(),
			recorded.resolution().model(), recorded.resolution().effort(), recorded.reason(), pilot, agreed);
	}

	/**
	 * Returns the work that an xhigh-tier evaluator session did, which stands for the reason that it ran because the
	 * records name no reason for a session.
	 *
	 * @param stage the stage that was running when the session started
	 * @return the work
	 */
	private static String work(OptimizationStage stage)
	{
		return switch (stage)
		{
			case AUDIT -> "audits";
			case EVALUATOR_SELECTION, GUARD_PILOT -> "evaluator selection";
			case DEVELOPMENT, BASELINE, CERTIFICATION -> "trial evaluations";
			case DERIVATION, LINT, REVISION -> "contract checks";
		};
	}

	/**
	 * Returns the statements of the certifications that the claim lists.
	 *
	 * @return one statement for each evaluated assertion, each beginning with the assertion and its harness
	 */
	List<String> statements()
	{
		List<String> statements = new ArrayList<>();
		for (EvaluatorCertification certification : certifications)
		{
			statements.add(certification.test() + " / " + certification.assertion() + " in " +
				certification.harness().commandName() + ": " + certification.statement());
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
		return certifications.stream().anyMatch(certification -> !certification.xhigh());
	}

	/**
	 * Returns the lines of the text status that show the xhigh-tier evaluator's shares.
	 *
	 * @return the lines, or none if there is nothing to show
	 */
	List<String> render()
	{
		List<String> lines = new ArrayList<>();
		if (shares.isEmpty())
			return lines;
		lines.add("Evaluator shares (the xhigh-tier evaluator decides an assertion that has no valid cheaper " +
			"certification; no share pauses or stops the campaign):");
		for (EvaluatorShares share : shares)
		{
			if (share.assertions() > 0)
				lines.add("  " + share.assertionLine());
			if (share.sessions() > 0)
				lines.add("  " + share.sessionLine());
		}
		return lines;
	}
}
