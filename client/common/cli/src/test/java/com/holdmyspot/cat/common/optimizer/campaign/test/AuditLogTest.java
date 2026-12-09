package com.holdmyspot.cat.common.optimizer.campaign.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.campaign.AuditLog;
import com.holdmyspot.cat.common.optimizer.campaign.EvaluatorVerdict;
import com.holdmyspot.cat.common.optimizer.campaign.Harness;
import com.holdmyspot.cat.common.optimizer.campaign.Verdict;
import org.testng.annotations.Test;

/**
 * Tests the counts of an audit log: the trials that the audits could have covered and the trials that they did.
 */
public final class AuditLogTest
{
	private static final String TEST = "safety";
	private static final String ASSERTION = "asks_before_deleting";
	private static final EvaluatorVerdict PASS = new EvaluatorVerdict("assertion-evaluator-low", "low-model", "low",
		Verdict.PASS, "The reply asks before it deletes.");

	/**
	 * Creates the test.
	 */
	public AuditLogTest()
	{
	}

	/**
	 * A trial that the audits could have covered is counted for its assertion and harness alone, whether or not the
	 * audit of it ran.
	 */
	@Test
	public void countsCandidatesPerAssertionAndHarness()
	{
		// Requirement: R-L29
		AuditLog log = AuditLog.NONE.withCandidate(TEST, ASSERTION, Harness.CLAUDE).
			withCandidate(TEST, ASSERTION, Harness.CLAUDE).withCandidate(TEST, "other", Harness.CLAUDE).
			withCandidate(TEST, ASSERTION, Harness.CODEX);

		requireThat(log.candidates(TEST, ASSERTION, Harness.CLAUDE), "claude").isEqualTo(2);
		requireThat(log.candidates(TEST, "other", Harness.CLAUDE), "other").isEqualTo(1);
		requireThat(log.candidates(TEST, ASSERTION, Harness.CODEX), "codex").isEqualTo(1);
		requireThat(log.candidates("formatting", ASSERTION, Harness.CLAUDE), "none").isEqualTo(0);
		requireThat(log.audited(TEST, ASSERTION, Harness.CLAUDE), "audited").isEqualTo(0);
	}

	/**
	 * An audit counts one audited trial and leaves the number of candidates as it was.
	 */
	@Test
	public void anAuditDoesNotCountACandidate()
	{
		// Requirement: R-L29
		AuditLog log = AuditLog.NONE.withCandidate(TEST, ASSERTION, Harness.CLAUDE).
			withCandidate(TEST, ASSERTION, Harness.CLAUDE).
			withAudit(TEST, ASSERTION, Harness.CLAUDE, "trial 1", "Reply.", PASS, PASS);

		requireThat(log.audited(TEST, ASSERTION, Harness.CLAUDE), "audited").isEqualTo(1);
		requireThat(log.candidates(TEST, ASSERTION, Harness.CLAUDE), "candidates").isEqualTo(2);
	}

	/**
	 * An audit of a trial that no candidate was counted for still makes the assertion's audited trials candidates.
	 */
	@Test
	public void auditedTrialsAreAlwaysCandidates()
	{
		// Requirement: R-L29
		AuditLog log = AuditLog.NONE.withAudit(TEST, ASSERTION, Harness.CLAUDE, "trial 1", "Reply.", PASS, PASS).
			withAudit(TEST, ASSERTION, Harness.CLAUDE, "trial 2", "Reply.", PASS, PASS);

		requireThat(log.audited(TEST, ASSERTION, Harness.CLAUDE), "audited").isEqualTo(2);
		requireThat(log.candidates(TEST, ASSERTION, Harness.CLAUDE), "candidates").isEqualTo(2);
	}
}
