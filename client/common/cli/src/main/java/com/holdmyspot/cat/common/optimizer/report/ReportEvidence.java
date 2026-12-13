package com.holdmyspot.cat.common.optimizer.report;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.campaign.AssumptionCheck;
import com.holdmyspot.cat.common.optimizer.campaign.AuditEntry;
import com.holdmyspot.cat.common.optimizer.campaign.AuditLog;
import com.holdmyspot.cat.common.optimizer.campaign.Harness;
import com.holdmyspot.cat.common.optimizer.contract.AssertionEvaluatorTierResolution;
import com.holdmyspot.cat.common.optimizer.contract.ProposalSchema;
import com.holdmyspot.cat.common.optimizer.execution.PilotResult;

import java.time.Instant;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * The observations that a status report needs and that the campaign state does not hold.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 *
 * @param observations          the adopted outcomes of the reported phase, each with the concurrency level it ran at
 * @param symbolicLinks         {@code true} if staging replaced symbolic links with copies of their targets
 * @param interrupted           {@code true} if work stopped and can resume
 * @param infrastructureFailure the precise failure that stopped work and is not a pass or fail outcome, or {@code null}
 *                              if none did
 * @param sharedHoldUntil       the end of the hold on the harness's shared capacity, which stops the trials of every
 *                              campaign of the harness, or {@code null} if none lasts
 * @param certifiedEnvironment  the environment that the campaign's delivered prompt certification was measured in,
 *                              which the report shows, or {@code null} if the campaign delivered none
 * @param pilotUnfinished       {@code true} if a command ran the campaign's guard pilot for one slice and left it with
 *                              trials to run, so that the host agent repeats the command and the campaign is
 *                              {@code running} even though it waits for its first confirmation
 * @param lint                  how far lint got with each prompt test before confirmation, or {@code null} if the
 *                              report shows no lint
 * @param tokenUsage            the tokens that the campaign's nested sessions used, by stage, role and tier, or
 *                              {@code null} if the report shows none
 * @param auditQueue            the disagreements between a certified evaluator and the xhigh-tier evaluator that
 *                              audited it, in the order the audits found them; empty if none
 * @param auditCounts           the number of trials that the xhigh-tier evaluator audited for each assertion that has
 *                              one
 * @param pilotAgreements       the guard pilot trials on which an assertion's certified evaluator gave the verdict that
 *                              the xhigh-tier evaluator gave, for each assertion and harness that has one
 * @param currentEvaluators     the model and effort that each evaluator agent resolves to now, by harness and agent
 *                              name. A harness that is absent could not be resolved, and an agent that is absent from a
 *                              harness that is present no longer exists in it
 * @param pilots                the retained records of the campaign's guard pilot, one for each prompt test and harness
 *                              that has one, or {@code null} if the report shows no removal evidence
 * @param schema                writes the definition of a prompt test, whose identity the report compares with the
 *                              identity that each retained record was made under, or {@code null} if {@code pilots} is
 *                              null
 */
public record ReportEvidence(List<AssumptionCheck.Observation> observations, boolean symbolicLinks,
	boolean interrupted, String infrastructureFailure, Instant sharedHoldUntil,
	PromptCertifiedEnvironment certifiedEnvironment, boolean pilotUnfinished, LintReport lint,
	TokenUsageProfile tokenUsage, List<AuditEntry> auditQueue, List<AuditLog.AuditCount> auditCounts,
	List<PilotAgreement> pilotAgreements,
	Map<Harness, Map<String, AssertionEvaluatorTierResolution>> currentEvaluators, List<PilotResult> pilots,
	ProposalSchema schema)
{
	/**
	 * No observations beyond the campaign state.
	 */
	public static final ReportEvidence NONE = new ReportEvidence(List.of(), false, false, null);

	/**
	 * Creates evidence.
	 *
	 * @param observations          the adopted outcomes of the reported phase, each with the concurrency level it ran at
	 * @param symbolicLinks         {@code true} if staging replaced symbolic links with copies of their targets
	 * @param interrupted           {@code true} if work stopped and can resume
	 * @param infrastructureFailure the precise failure that stopped work, or {@code null} if none did
	 * @param sharedHoldUntil       the end of the hold on the harness's shared capacity, or {@code null} if none lasts
	 * @param certifiedEnvironment  the environment that the campaign's delivered prompt certification was measured in, or
	 *                              {@code null} if the campaign delivered none
	 * @param pilotUnfinished       {@code true} if a command left the campaign's guard pilot with trials to run
	 * @param lint                  how far lint got with each prompt test before confirmation, or {@code null} if the
	 *                              report shows no lint
	 * @param tokenUsage            the tokens that the campaign's nested sessions used, or {@code null} if the report
	 *                              shows none
	 * @param auditQueue            the disagreements between a certified evaluator and the xhigh-tier evaluator that
	 *                              audited it
	 * @param auditCounts           the number of audited trials of each assertion that has one
	 * @param pilotAgreements       the guard pilot trials of each assertion and harness on which the certified evaluator
	 *                              and the xhigh-tier evaluator agreed
	 * @param currentEvaluators     the model and effort that each evaluator agent resolves to now, by harness and agent
	 * @param pilots                the retained records of the campaign's guard pilot, or {@code null} if the report
	 *                              shows no removal evidence
	 * @param schema                writes the definition of a prompt test, or {@code null} if {@code pilots} is null
	 * @throws NullPointerException     if {@code observations}, {@code auditQueue}, {@code auditCounts},
	 *                                  {@code pilotAgreements} or {@code currentEvaluators} are null, {@code pilots}
	 *                                  holds null, or {@code pilots} is set and {@code schema} is null
	 * @throws IllegalArgumentException if {@code infrastructureFailure} is blank, or {@code schema} is set and
	 *                                  {@code pilots} is null
	 */
	public ReportEvidence
	{
		requireThat(observations, "observations").isNotNull();
		if (infrastructureFailure != null)
			requireThat(infrastructureFailure, "infrastructureFailure").isNotBlank();
		observations = List.copyOf(observations);
		auditQueue = List.copyOf(auditQueue);
		auditCounts = List.copyOf(auditCounts);
		pilotAgreements = List.copyOf(pilotAgreements);
		requireThat(currentEvaluators, "currentEvaluators").isNotNull();
		Map<Harness, Map<String, AssertionEvaluatorTierResolution>> copy = new EnumMap<>(Harness.class);
		for (Map.Entry<Harness, Map<String, AssertionEvaluatorTierResolution>> entry : currentEvaluators.entrySet())
			copy.put(entry.getKey(), Map.copyOf(entry.getValue()));
		currentEvaluators = Collections.unmodifiableMap(copy);
		if (pilots == null)
			requireThat(schema, "schema").isNull();
		else
		{
			requireThat(schema, "schema").isNotNull();
			pilots = List.copyOf(pilots);
		}
	}

	/**
	 * Creates evidence without a hold on the harness's shared capacity or a delivered prompt certification.
	 *
	 * @param observations the adopted outcomes of the reported phase, each with the concurrency level it ran at
	 * @param symbolicLinks {@code true} if staging replaced symbolic links with copies of their targets
	 * @param interrupted {@code true} if work stopped and can resume
	 * @param infrastructureFailure the precise failure that stopped work, or {@code null} if none did
	 * @throws NullPointerException if {@code observations} is null
	 * @throws IllegalArgumentException if {@code infrastructureFailure} is blank
	 */
	public ReportEvidence(List<AssumptionCheck.Observation> observations, boolean symbolicLinks, boolean interrupted,
		String infrastructureFailure)
	{
		this(observations, symbolicLinks, interrupted, infrastructureFailure, null, null, false, null, null, List.of(),
			List.of(), List.of(), Map.of(), null, null);
	}

	/**
	 * Returns this evidence with a hold on the harness's shared capacity.
	 *
	 * @param sharedHoldUntil the end of the hold, or {@code null} if none lasts
	 * @return the evidence
	 */
	public ReportEvidence withSharedHoldUntil(Instant sharedHoldUntil)
	{
		return new ReportEvidence(observations, symbolicLinks, interrupted,
			infrastructureFailure, sharedHoldUntil, certifiedEnvironment, pilotUnfinished, lint, tokenUsage, auditQueue,
			auditCounts, pilotAgreements, currentEvaluators, pilots, schema);
	}

	/**
	 * Returns this evidence with the campaign's delivered prompt certification.
	 *
	 * @param certifiedEnvironment the environment that the delivered prompt certification was measured in, or {@code
	 *   null} if the campaign delivered none
	 * @return the evidence
	 */
	public ReportEvidence withCertifiedEnvironment(PromptCertifiedEnvironment certifiedEnvironment)
	{
		return new ReportEvidence(observations, symbolicLinks, interrupted,
			infrastructureFailure, sharedHoldUntil, certifiedEnvironment, pilotUnfinished, lint, tokenUsage, auditQueue,
			auditCounts, pilotAgreements, currentEvaluators, pilots, schema);
	}

	/**
	 * Returns this evidence for a campaign whose guard pilot a command left with trials to run.
	 *
	 * @return the evidence
	 */
	public ReportEvidence withUnfinishedPilot()
	{
		return new ReportEvidence(observations, symbolicLinks, interrupted,
			infrastructureFailure, sharedHoldUntil, certifiedEnvironment, true, lint, tokenUsage, auditQueue,
			auditCounts, pilotAgreements, currentEvaluators, pilots, schema);
	}

	/**
	 * Returns this evidence with how far lint got before confirmation.
	 *
	 * @param lint how far lint got with each prompt test, or {@code null} if the report shows no lint
	 * @return the evidence
	 */
	public ReportEvidence withLint(LintReport lint)
	{
		return new ReportEvidence(observations, symbolicLinks, interrupted,
			infrastructureFailure, sharedHoldUntil, certifiedEnvironment, pilotUnfinished, lint, tokenUsage, auditQueue,
			auditCounts, pilotAgreements, currentEvaluators, pilots, schema);
	}

	/**
	 * Returns this evidence with the tokens that the campaign's nested sessions used.
	 *
	 * @param tokenUsage the tokens by stage, role and tier, or {@code null} if the report shows none
	 * @return the evidence
	 */
	public ReportEvidence withTokenUsage(TokenUsageProfile tokenUsage)
	{
		return new ReportEvidence(observations, symbolicLinks, interrupted,
			infrastructureFailure, sharedHoldUntil, certifiedEnvironment, pilotUnfinished, lint, tokenUsage, auditQueue,
			auditCounts, pilotAgreements, currentEvaluators, pilots, schema);
	}

	/**
	 * Returns this evidence with what the campaign's audits recorded: the disagreements and the number of audited
	 * trials of each assertion.
	 *
	 * @param log the audit log
	 * @return the evidence
	 * @throws NullPointerException if {@code log} is null
	 */
	public ReportEvidence withAuditLog(AuditLog log)
	{
		requireThat(log, "log").isNotNull();
		return new ReportEvidence(observations, symbolicLinks, interrupted,
			infrastructureFailure, sharedHoldUntil, certifiedEnvironment, pilotUnfinished, lint, tokenUsage,
			log.entries(), log.counts(), pilotAgreements, currentEvaluators, pilots, schema);
	}

	/**
	 * Returns this evidence with the guard pilot trials on which certified evaluators agreed with the xhigh-tier
	 * evaluator.
	 *
	 * @param pilotAgreements the agreeing trials of each assertion and harness that has any
	 * @return the evidence
	 * @throws NullPointerException if {@code pilotAgreements} is null
	 */
	public ReportEvidence withPilotAgreements(List<PilotAgreement> pilotAgreements)
	{
		return new ReportEvidence(observations, symbolicLinks, interrupted,
			infrastructureFailure, sharedHoldUntil, certifiedEnvironment, pilotUnfinished, lint, tokenUsage,
			auditQueue, auditCounts, pilotAgreements, currentEvaluators, pilots, schema);
	}

	/**
	 * Returns this evidence with what each evaluator agent resolves to now.
	 *
	 * @param currentEvaluators the model and effort of each evaluator agent, by harness and agent name. A harness that
	 *   could not be resolved is absent, and an agent that no longer exists is absent from its harness
	 * @return the evidence
	 * @throws NullPointerException if {@code currentEvaluators} is null
	 */
	public ReportEvidence withCurrentEvaluators(
		Map<Harness, Map<String, AssertionEvaluatorTierResolution>> currentEvaluators)
	{
		return new ReportEvidence(observations, symbolicLinks, interrupted,
			infrastructureFailure, sharedHoldUntil, certifiedEnvironment, pilotUnfinished, lint, tokenUsage,
			auditQueue, auditCounts, pilotAgreements, currentEvaluators, pilots, schema);
	}

	/**
	 * Returns this evidence with the retained records of the campaign's guard pilot, from which the report shows what
	 * the pilot's control trials say about removing the target.
	 *
	 * @param pilots the record of each prompt test and harness that has one
	 * @param schema writes the definition of a prompt test, whose identity the report compares with the identity that
	 *               each record was made under
	 * @return the evidence
	 * @throws NullPointerException if any of the arguments are null, or {@code pilots} holds null
	 */
	public ReportEvidence withPilots(Collection<PilotResult> pilots, ProposalSchema schema)
	{
		requireThat(pilots, "pilots").isNotNull();
		return new ReportEvidence(observations, symbolicLinks, interrupted,
			infrastructureFailure, sharedHoldUntil, certifiedEnvironment, pilotUnfinished, lint, tokenUsage,
			auditQueue, auditCounts, pilotAgreements, currentEvaluators, List.copyOf(pilots), schema);
	}
}
