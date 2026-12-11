package com.holdmyspot.cat.common.optimizer.execution.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.campaign.AuditEntry;
import com.holdmyspot.cat.common.optimizer.campaign.AuditLog;
import com.holdmyspot.cat.common.optimizer.campaign.AuditSampling;
import com.holdmyspot.cat.common.optimizer.campaign.EvaluatorVerdict;
import com.holdmyspot.cat.common.optimizer.campaign.Harness;
import com.holdmyspot.cat.common.optimizer.campaign.Verdict;
import com.holdmyspot.cat.common.optimizer.execution.Driver;
import com.holdmyspot.cat.common.optimizer.execution.PilotAudit;
import com.holdmyspot.cat.common.optimizer.execution.PilotAuditLog;
import com.holdmyspot.cat.common.optimizer.port.SessionResult;
import com.holdmyspot.cat.common.optimizer.store.test.InMemoryCampaignStore;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import org.testng.annotations.Test;

/**
 * Tests that the audit of a guard pilot trial counts the trial as a candidate of its assertion, audits the trials that
 * the campaign's audit sampling covers and each trial on which the certified evaluator's two verdicts differ, and
 * queues the disagreements with the xhigh-tier evaluator's verdict and the trial's final response.
 */
public final class PilotAuditLogTest
{
	private static final String CAMPAIGN = "pilot-audit-campaign";
	private static final String TEST = "formatting";
	private static final String ASSERTION = "uses_requested_tone";
	private static final String RESPONSE = "The held-out final response of the audited pilot trial.";
	private static final int SAMPLE = Driver.AUDIT_SAMPLE;

	/**
	 * A trial on which both verdicts of the certified evaluator agree with the xhigh-tier evaluator's is audited and
	 * queues no disagreement.
	 *
	 * @throws IOException if the store cannot be written
	 */
	@Test
	public void agreeingTrialIsAuditedWithoutAnEntry() throws IOException
	{
		InMemoryCampaignStore store = new InMemoryCampaignStore();
		PilotAuditLog audits = new PilotAuditLog(store, CAMPAIGN, Harness.CLAUDE, null);

		audits.audit(trial(Verdict.PASS, Verdict.PASS, Verdict.PASS));

		AuditLog log = store.readAuditLog(CAMPAIGN);
		requireThat(log.audited(TEST, ASSERTION, Harness.CLAUDE), "audited").isEqualTo(1);
		requireThat(log.candidates(TEST, ASSERTION, Harness.CLAUDE), "candidates").isEqualTo(1);
		requireThat(log.entries(), "entries").isEmpty();
	}

	/**
	 * A trial on which both verdicts of the certified evaluator differ from the xhigh-tier evaluator's joins the queue
	 * with the trial's final response, and the entry names the pilot trial.
	 *
	 * @throws IOException if the store cannot be written
	 */
	@Test
	public void disagreementJoinsTheQueueWithResponse() throws IOException
	{
		InMemoryCampaignStore store = new InMemoryCampaignStore();
		PilotAuditLog audits = new PilotAuditLog(store, CAMPAIGN, Harness.CLAUDE, null);

		audits.audit(trial(Verdict.FAIL, Verdict.FAIL, Verdict.PASS));

		AuditLog log = store.readAuditLog(CAMPAIGN);
		requireThat(log.entries().size(), "entries").isEqualTo(1);
		AuditEntry entry = log.entries().getFirst();
		requireThat(entry.test(), "test").isEqualTo(TEST);
		requireThat(entry.assertion(), "assertion").isEqualTo(ASSERTION);
		requireThat(entry.harness(), "harness").isEqualTo(Harness.CLAUDE);
		requireThat(entry.trial(), "trial").isEqualTo("pilot trial 3 of test formatting");
		requireThat(entry.response(), "response").isEqualTo(RESPONSE);
		requireThat(entry.certified().verdict(), "certified").isEqualTo(Verdict.FAIL);
		requireThat(entry.audit().verdict(), "audit").isEqualTo(Verdict.PASS);
		requireThat(entry.status(), "status").isEqualTo(AuditEntry.Status.OPEN);
	}

	/**
	 * When the certified evaluator's two verdicts differ, the entry holds the verdict that the xhigh-tier evaluator did
	 * not give, so that the queue names the verdict that the audit disputes.
	 *
	 * @throws IOException if the store cannot be written
	 */
	@Test
	public void differingVerdictsQueueTheDissenter() throws IOException
	{
		InMemoryCampaignStore store = new InMemoryCampaignStore();
		PilotAuditLog audits = new PilotAuditLog(store, CAMPAIGN, Harness.CLAUDE, null);

		audits.audit(trial(Verdict.PASS, Verdict.FAIL, Verdict.PASS));

		AuditLog log = store.readAuditLog(CAMPAIGN);
		requireThat(log.entries().size(), "entries").isEqualTo(1);
		requireThat(log.entries().getFirst().certified().verdict(), "certified").isEqualTo(Verdict.FAIL);
		requireThat(log.entries().getFirst().audit().verdict(), "audit").isEqualTo(Verdict.PASS);
	}

	/**
	 * A trial after the audit sample's first {@value Driver#AUDIT_SAMPLE}, in a campaign that has no audit seed yet, is
	 * counted as a candidate and audited only if the certified evaluator's two verdicts differ.
	 *
	 * @throws IOException if the store cannot be written
	 */
	@Test
	public void pastSampleAuditedOnlyWhenVerdictsDiffer() throws IOException
	{
		InMemoryCampaignStore store = new InMemoryCampaignStore();
		store.writeAuditLog(CAMPAIGN, new AuditLog(List.of(new AuditLog.AuditCount(TEST, ASSERTION, Harness.CLAUDE,
			SAMPLE, SAMPLE)), List.of()));
		PilotAuditLog audits = new PilotAuditLog(store, CAMPAIGN, Harness.CLAUDE, null);

		audits.audit(trial(Verdict.PASS, Verdict.PASS, Verdict.PASS));

		AuditLog agreeing = store.readAuditLog(CAMPAIGN);
		requireThat(agreeing.candidates(TEST, ASSERTION, Harness.CLAUDE), "agreeingCandidates").isEqualTo(SAMPLE + 1);
		requireThat(agreeing.audited(TEST, ASSERTION, Harness.CLAUDE), "agreeingAudited").isEqualTo(SAMPLE);

		audits.audit(trial(Verdict.PASS, Verdict.FAIL, Verdict.PASS));

		AuditLog differing = store.readAuditLog(CAMPAIGN);
		requireThat(differing.candidates(TEST, ASSERTION, Harness.CLAUDE), "differingCandidates").
			isEqualTo(SAMPLE + 2);
		requireThat(differing.audited(TEST, ASSERTION, Harness.CLAUDE), "differingAudited").isEqualTo(SAMPLE + 1);
	}

	/**
	 * Past the first {@value Driver#AUDIT_SAMPLE} candidates, a campaign that recorded an audit seed audits the trials
	 * that the seed draws, as the campaign's own trials are, so that the sample is the same whichever trials come
	 * first.
	 *
	 * @throws IOException if the store cannot be written
	 */
	@Test
	public void seedDrawsTheAuditedTrialsPastTheSample() throws IOException
	{
		long seed = 7L;
		int candidates = 3 * SAMPLE;
		InMemoryCampaignStore store = new InMemoryCampaignStore();
		PilotAuditLog audits = new PilotAuditLog(store, CAMPAIGN, Harness.CLAUDE, seed);
		int drawn = 0;
		for (int ordinal = 1; ordinal <= candidates; ++ordinal)
		{
			audits.audit(trial(Verdict.PASS, Verdict.PASS, Verdict.PASS));
			if (AuditSampling.covers(seed, TEST, ASSERTION, Harness.CLAUDE, ordinal, SAMPLE))
				++drawn;
		}

		AuditLog log = store.readAuditLog(CAMPAIGN);
		requireThat(log.candidates(TEST, ASSERTION, Harness.CLAUDE), "candidates").isEqualTo(candidates);
		requireThat(log.audited(TEST, ASSERTION, Harness.CLAUDE), "audited").isEqualTo(drawn);
		requireThat(drawn, "drawn").isGreaterThan(SAMPLE);
		requireThat(drawn, "drawnLessThanAll").isLessThan(candidates);
	}

	/**
	 * A pilot that names no harness belongs to the campaign's owner, whose evaluators decide its trials.
	 *
	 * @throws IOException if the store cannot be written
	 */
	@Test
	public void pilotWithoutAHarnessCountsForTheOwner() throws IOException
	{
		InMemoryCampaignStore store = new InMemoryCampaignStore();
		PilotAuditLog audits = new PilotAuditLog(store, CAMPAIGN, Harness.CODEX, null);

		audits.audit(trial(null, Verdict.FAIL, Verdict.FAIL, Verdict.PASS));

		AuditLog log = store.readAuditLog(CAMPAIGN);
		requireThat(log.audited(TEST, ASSERTION, Harness.CODEX), "audited").isEqualTo(1);
		requireThat(log.entries().getFirst().harness(), "harness").isEqualTo(Harness.CODEX);
	}

	/**
	 * Returns the audit of a Claude pilot trial of the {@value #ASSERTION} assertion.
	 *
	 * @param first  the verdict of the certified evaluator's first session
	 * @param second the verdict of the certified evaluator's second session
	 * @param xhigh  the verdict of the pilot's xhigh-tier evaluator
	 * @return the audit
	 */
	private static PilotAudit trial(Verdict first, Verdict second, Verdict xhigh)
	{
		return trial(Harness.CLAUDE, first, second, xhigh);
	}

	/**
	 * Returns the audit of a pilot trial of the {@value #ASSERTION} assertion.
	 *
	 * @param harness the harness whose trial it is, or {@code null} if the pilot names none
	 * @param first   the verdict of the certified evaluator's first session
	 * @param second  the verdict of the certified evaluator's second session
	 * @param xhigh   the verdict of the pilot's xhigh-tier evaluator
	 * @return the audit
	 */
	private static PilotAudit trial(Harness harness, Verdict first, Verdict second, Verdict xhigh)
	{
		SessionResult.Completed completed = new SessionResult.Completed(Path.of("pilot/transcript.jsonl"),
			List.of(List.of("an earlier message"), List.of(RESPONSE)), Path.of("pilot/effects"),
			Path.of("pilot/initial"), null, null, null, List.of(), "review", List.of());
		return new PilotAudit(harness, TEST, "pilot trial 3 of test formatting", completed, List.of(
			new PilotAudit.Assertion(ASSERTION, verdict("assertion-evaluator-low", "low-model", "low", first),
				verdict("assertion-evaluator-low", "low-model", "low", second),
				verdict("assertion-evaluator-xhigh", "xhigh-model", "xhigh", xhigh))));
	}

	/**
	 * Returns a verdict of an evaluator.
	 *
	 * @param agent   the evaluator's agent
	 * @param model   the evaluator's model
	 * @param effort  the evaluator's reasoning effort
	 * @param verdict whether the trial passed the assertion
	 * @return the verdict
	 */
	private static EvaluatorVerdict verdict(String agent, String model, String effort, Verdict verdict)
	{
		return new EvaluatorVerdict(agent, model, effort, verdict, "The evaluator's evidence.");
	}
}
