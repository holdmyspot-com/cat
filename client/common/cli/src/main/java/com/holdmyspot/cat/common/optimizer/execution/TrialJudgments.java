package com.holdmyspot.cat.common.optimizer.execution;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.campaign.FailedAssertion;
import com.holdmyspot.cat.common.optimizer.campaign.Verdict;
import com.holdmyspot.cat.common.optimizer.contract.EvidenceScope;
import com.holdmyspot.cat.common.optimizer.contract.JudgedAssertion;
import com.holdmyspot.cat.common.optimizer.execution.InFlight.Pending;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The judging of one completed trial, whose judged assertions are decided one evidence scope at a time: each scope
 * that has an assertion to decide gets its own judge sessions, and the trial completes once every scope is decided,
 * with one verdict.
 * <p>
 * <b>Thread Safety:</b> This class is not thread-safe. The driver's thread is its only user.
 */
final class TrialJudgments
{
	private final Pending pending;
	private final Map<EvidenceScope, List<JudgedAssertion>> byScope = new EnumMap<>(EvidenceScope.class);
	private final Map<EvidenceScope, Judgment> decided = new EnumMap<>(EvidenceScope.class);
	private boolean abandoned;

	/**
	 * Creates the judging of a trial whose scopes are not decided yet.
	 *
	 * @param pending the completed trial
	 * @throws NullPointerException     if {@code pending} is null
	 * @throws IllegalArgumentException if the trial has no judged assertion
	 */
	TrialJudgments(Pending pending)
	{
		requireThat(pending, "pending").isNotNull();
		requireThat(pending.assertions(), "pending.assertions()").isNotEmpty();
		this.pending = pending;
		for (JudgedAssertion assertion : pending.assertions())
			byScope.computeIfAbsent(assertion.scope(), _ -> new ArrayList<>()).add(assertion);
	}

	/**
	 * Returns the completed trial.
	 *
	 * @return the trial
	 */
	Pending pending()
	{
		return pending;
	}

	/**
	 * Returns the trial's judged assertions by scope.
	 *
	 * @return the assertions of each scope that has any, the {@code response} scope first, each in the order of its
	 *   test
	 */
	Map<EvidenceScope, List<JudgedAssertion>> byScope()
	{
		return new LinkedHashMap<>(byScope);
	}

	/**
	 * Drops the trial's judging because a judge could not decide one of its scopes, so that the trial reruns and the
	 * other scopes' results are ignored.
	 */
	void abandon()
	{
		abandoned = true;
	}

	/**
	 * Indicates whether a judge's failure dropped the trial's judging.
	 *
	 * @return {@code true} if the judging is abandoned
	 */
	boolean isAbandoned()
	{
		return abandoned;
	}

	/**
	 * Records the verdict of one scope.
	 *
	 * @param scope    the scope
	 * @param judgment the verdict for the scope's assertions
	 * @return {@code true} if every scope of the trial is decided
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if the trial has no assertion of the scope
	 */
	boolean decide(EvidenceScope scope, Judgment judgment)
	{
		requireThat(scope, "scope").isNotNull();
		requireThat(judgment, "judgment").isNotNull();
		requireThat(byScope.containsKey(scope), "byScope.containsKey(scope)").withContext(scope, "scope").isTrue();
		decided.put(scope, judgment);
		return decided.keySet().equals(byScope.keySet());
	}

	/**
	 * Returns the trial's verdict: it fails when any scope failed, and the rationale and the failures list each
	 * scope's in turn, the {@code response} scope first.
	 *
	 * @return the verdict
	 * @throws IllegalStateException if a scope is not decided
	 */
	Judgment judgment()
	{
		requireDecided();
		return merged(new ArrayList<>(decided.values()));
	}

	/**
	 * Returns the verdict of a trial from the verdicts of its parts: it fails when any part failed, and the
	 * rationale and the failures list each part's in turn.
	 *
	 * @param judgments the parts' verdicts, in order
	 * @return the verdict
	 * @throws NullPointerException     if {@code judgments} is null
	 * @throws IllegalArgumentException if {@code judgments} is empty
	 */
	static Judgment merged(List<Judgment> judgments)
	{
		requireThat(judgments, "judgments").isNotEmpty();
		if (judgments.size() == 1)
			return judgments.getFirst();
		Verdict verdict = Verdict.PASS;
		StringBuilder rationale = new StringBuilder();
		List<FailedAssertion> failures = new ArrayList<>();
		for (Judgment judgment : judgments)
		{
			if (judgment.verdict() == Verdict.FAIL)
				verdict = Verdict.FAIL;
			if (!rationale.isEmpty())
				rationale.append('\n');
			rationale.append(judgment.rationale());
			failures.addAll(judgment.failures());
		}
		return new Judgment(verdict, rationale.toString(), failures);
	}

	/**
	 * Throws if a scope is not decided.
	 *
	 * @throws IllegalStateException if a scope is not decided
	 */
	private void requireDecided()
	{
		if (!decided.keySet().equals(byScope.keySet()))
			throw new IllegalStateException("Decided scopes " + decided.keySet() + " of " + byScope.keySet());
	}
}
