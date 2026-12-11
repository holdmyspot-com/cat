package com.holdmyspot.cat.common.optimizer.campaign.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.campaign.PromptCertificationAttempt;
import com.holdmyspot.cat.common.optimizer.campaign.Outcome;
import com.holdmyspot.cat.common.secrets.PromptCertificationAttemptSecrets;
import org.testng.annotations.Test;

/**
 * Tests a prompt certification attempt's terminal outcome boundary.
 */
public final class PromptCertificationAttemptTest
{
	/**
	 * Creates the test.
	 */
	public PromptCertificationAttemptTest()
	{
	}

	/**
	 * Verifies that ending an attempt requires an outcome, so callers cannot leave it running.
	 */
	@Test(expectedExceptions = NullPointerException.class)
	public void endingRequiresOutcome()
	{
		// Requirement: R-F2
		PromptCertificationAttempt attempt = new Builder().confirmed().promptCertificationAttempt(1).build().attempt(1);
		PromptCertificationAttemptSecrets.getPromptCertificationAttemptAccess().end(attempt, null);
	}

	/**
	 * Verifies that ending an attempt records its outcome and leaves it no longer running.
	 */
	@Test
	public void endingRecordsOutcome()
	{
		// Requirement: R-F2
		PromptCertificationAttempt attempt = new Builder().confirmed().promptCertificationAttempt(1).build().attempt(1);
		PromptCertificationAttempt ended = PromptCertificationAttemptSecrets.getPromptCertificationAttemptAccess().
			end(attempt, Outcome.INCONCLUSIVE);
		requireThat(ended.outcome(), "outcome").isEqualTo(Outcome.INCONCLUSIVE);
		requireThat(ended.isRunning(), "running").isFalse();
	}
}
