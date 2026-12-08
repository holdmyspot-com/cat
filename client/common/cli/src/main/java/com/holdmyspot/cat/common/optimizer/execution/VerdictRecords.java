package com.holdmyspot.cat.common.optimizer.execution;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.campaign.Harness;
import com.holdmyspot.cat.common.optimizer.contract.DrawnTestCase;
import com.holdmyspot.cat.common.optimizer.contract.AssertionEvaluatorProfile;
import com.holdmyspot.cat.common.optimizer.contract.EvaluatedAssertion;
import com.holdmyspot.cat.common.optimizer.port.SessionResult;
import com.holdmyspot.cat.common.optimizer.store.CampaignStore;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The verdicts that a campaign's evaluators made of assertions of the response scope, each stored under the key of its
 * evaluated assertion and the replies that it read. A trial whose replies have a stored verdict takes it in place of a
 * evaluator session, and the first verdict stored under a key is final. The records belong to one campaign and are
 * never found by another.
 * <p>
 * <b>Thread Safety:</b> This class is as thread-safe as its store.
 */
public final class VerdictRecords
{
	private final CampaignStore store;
	private final String campaignId;
	private final Harness harness;
	private final int evaluatorVersion;

	/**
	 * Creates the verdict records of a campaign.
	 *
	 * @param store        the store that holds the campaign
	 * @param campaignId   the campaign's identifier
	 * @param harness      the harness that runs the campaign's evaluators
	 * @param evaluatorVersion the version of the harness's evaluator
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code campaignId} is blank
	 */
	public VerdictRecords(CampaignStore store, String campaignId, Harness harness, int evaluatorVersion)
	{
		requireThat(store, "store").isNotNull();
		requireThat(campaignId, "campaignId").isNotBlank();
		requireThat(harness, "harness").isNotNull();
		this.store = store;
		this.campaignId = campaignId;
		this.harness = harness;
		this.evaluatorVersion = evaluatorVersion;
	}

	/**
	 * Returns the keys of the evaluated assertions of a trial of the response scope. An actions assertion's verdict is
	 * never looked up or recorded, so it needs no key.
	 *
	 * @param evaluator      the profile of the evaluator that decides the assertions
	 * @param testCase   the trial's test case
	 * @param assertions the assertions of the response scope that the evaluator decides
	 * @param trial      the trial session's result
	 * @return the key of each assertion, in order
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if the evaluator has no response prompt
	 */
	public List<VerdictKey> keys(AssertionEvaluatorProfile evaluator, DrawnTestCase testCase,
		List<EvaluatedAssertion> assertions, SessionResult.Completed trial)
	{
		return VerdictKey.of(harness, evaluatorVersion, evaluator, testCase, assertions, trial);
	}

	/**
	 * Returns the verdict stored under a key.
	 *
	 * @param key the key of an evaluated assertion's evidence
	 * @return the verdict, or empty if none is stored
	 * @throws NullPointerException if {@code key} is null
	 * @throws IOException          if the verdict cannot be read
	 */
	public Optional<VerdictRecord> find(VerdictKey key) throws IOException
	{
		return store.readVerdict(campaignId, key);
	}

	/**
	 * Returns a trial's evaluation from the verdict that counts for each of its evaluated assertions. A verdict that
	 * another trial's session made names that trial.
	 *
	 * @param assertions the trial's evaluated assertions, in order
	 * @param counted    the verdict that counts for each assertion, by assertion identifier
	 * @param trial      the description of the trial that is evaluated
	 * @return the evaluation
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if an assertion has no verdict
	 */
	public static Evaluation evaluation(List<EvaluatedAssertion> assertions, Map<String, VerdictRecord> counted,
		String trial)
	{
		requireThat(assertions, "assertions").isNotNull();
		requireThat(counted, "counted").isNotNull();
		requireThat(trial, "trial").isNotNull();
		List<AssertionVerdict> verdicts = new ArrayList<>(assertions.size());
		for (EvaluatedAssertion assertion : assertions)
		{
			VerdictRecord record = counted.get(assertion.assertion().id());
			requireThat(record, "counted.get(" + assertion.assertion().id() + ")").isNotNull();
			AssertionVerdict verdict = record.verdict();
			if (!record.trial().equals(trial))
			{
				verdict = new AssertionVerdict(verdict.assertion(), verdict.behavior(),
					verdict.rationale() + " (Recorded verdict of " + record.trial() + ".)");
			}
			verdicts.add(verdict);
		}
		return AssertionVerdict.evaluation(verdicts);
	}

	/**
	 * Stores a verdict under a key unless one is stored already.
	 *
	 * @param key     the key of an evaluated assertion's evidence
	 * @param verdict the verdict
	 * @return the verdict that counts for the key: {@code verdict}, or the verdict that was stored first
	 * @throws NullPointerException if any of the arguments are null
	 * @throws IOException          if the verdict cannot be read or written
	 */
	public VerdictRecord write(VerdictKey key, VerdictRecord verdict) throws IOException
	{
		return store.writeVerdict(campaignId, key, verdict);
	}
}
