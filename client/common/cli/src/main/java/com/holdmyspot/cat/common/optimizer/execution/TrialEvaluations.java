package com.holdmyspot.cat.common.optimizer.execution;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.campaign.FailedAssertion;
import com.holdmyspot.cat.common.optimizer.campaign.Verdict;
import com.holdmyspot.cat.common.optimizer.contract.AssertionEvaluatorProfile;
import com.holdmyspot.cat.common.optimizer.contract.EvidenceScope;
import com.holdmyspot.cat.common.optimizer.contract.EvaluatedAssertion;
import com.holdmyspot.cat.common.optimizer.contract.TrialProfile;
import com.holdmyspot.cat.common.optimizer.execution.InFlight.Pending;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The evaluating of one completed trial, whose evaluated assertions are decided one unit at a time: the assertions of
 * one evidence scope that one certified assertion evaluator decides form a unit, and each unit that has an assertion to
 * decide gets its own evaluator sessions. The trial completes once every unit is decided, with one verdict.
 * <p>
 * <b>Thread Safety:</b> This class is not thread-safe. The driver's thread is its only user.
 */
final class TrialEvaluations
{
	/**
	 * The assertions of one evidence scope that one assertion evaluator decides.
	 *
	 * @param scope the scope of the assertions
	 * @param evaluator the assertion evaluator, under the model and effort of its certified agent
	 * @param assertions the assertions, in the order of the trial's test
	 */
	record Unit(EvidenceScope scope, AssertionEvaluatorProfile evaluator, List<EvaluatedAssertion> assertions)
	{
		/**
		 * Creates a unit.
		 *
		 * @param scope the scope of the assertions
		 * @param evaluator the assertion evaluator
		 * @param assertions the assertions, in the order of the trial's test
		 * @throws NullPointerException     if any argument is null
		 * @throws IllegalArgumentException if {@code assertions} is empty
		 */
		Unit
		{
			requireThat(scope, "scope").isNotNull();
			requireThat(evaluator, "evaluator").isNotNull();
			requireThat(assertions, "assertions").isNotEmpty();
			assertions = List.copyOf(assertions);
		}

		/**
		 * Returns what identifies the unit among the trial's.
		 *
		 * @return the scope and the evaluator
		 */
		private Key key()
		{
			return new Key(scope, evaluator);
		}
	}

	/**
	 * Identifies a unit among a trial's.
	 *
	 * @param scope the scope of the unit's assertions
	 * @param evaluator the unit's assertion evaluator
	 */
	private record Key(EvidenceScope scope, AssertionEvaluatorProfile evaluator)
	{
	}

	private final Pending pending;
	private final List<Unit> units;
	private final Map<Key, Evaluation> decided = new HashMap<>();
	private boolean abandoned;

	/**
	 * Creates the evaluating of a trial whose units are not decided yet.
	 *
	 * @param pending the completed trial
	 * @param units the trial's units, the {@code response} scope's first
	 * @throws NullPointerException     if any argument is null
	 * @throws IllegalArgumentException if {@code units} is empty or two units share a scope and an evaluator
	 */
	TrialEvaluations(Pending pending, List<Unit> units)
	{
		requireThat(pending, "pending").isNotNull();
		requireThat(units, "units").isNotEmpty();
		Set<Key> keys = new HashSet<>();
		for (Unit unit : units)
			requireThat(keys.add(unit.key()), "keys.add(unit.key())").withContext(unit, "unit").isTrue();
		this.pending = pending;
		this.units = List.copyOf(units);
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
	 * Returns the trial's units.
	 *
	 * @return the units, the {@code response} scope's first, each scope's in the order of the first assertion that
	 *   its evaluator decides
	 */
	List<Unit> units()
	{
		return units;
	}

	/**
	 * Returns the evaluator whose verdict is recorded as the one that decided the trial: the evaluator of the first
	 * unit.
	 *
	 * @return the evaluator's profile
	 */
	TrialProfile evaluator()
	{
		return units.getFirst().evaluator().profile();
	}

	/**
	 * Drops the trial's evaluating because an evaluator could not decide one of its units, so that the trial reruns and
	 * the other units' results are ignored.
	 */
	void abandon()
	{
		abandoned = true;
	}

	/**
	 * Indicates whether an evaluator's failure dropped the trial's evaluating.
	 *
	 * @return {@code true} if the evaluating is abandoned
	 */
	boolean isAbandoned()
	{
		return abandoned;
	}

	/**
	 * Records the verdict of one unit.
	 *
	 * @param scope    the unit's scope
	 * @param evaluator    the unit's evaluator
	 * @param evaluation the verdict for the unit's assertions
	 * @return {@code true} if every unit of the trial is decided
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if the trial has no unit of the scope and the evaluator
	 */
	boolean decide(EvidenceScope scope, AssertionEvaluatorProfile evaluator, Evaluation evaluation)
	{
		requireThat(scope, "scope").isNotNull();
		requireThat(evaluator, "evaluator").isNotNull();
		requireThat(evaluation, "evaluation").isNotNull();
		Key key = new Key(scope, evaluator);
		requireThat(units.stream().anyMatch(unit -> unit.key().equals(key)), "hasUnit").
			withContext(scope, "scope").withContext(evaluator.profile(), "profile").isTrue();
		decided.put(key, evaluation);
		return decided.size() == units.size();
	}

	/**
	 * Returns the trial's verdict: it fails when any unit failed, and the rationale and the failures list each
	 * unit's in turn, the {@code response} scope first.
	 *
	 * @return the verdict
	 * @throws IllegalStateException if a unit is not decided
	 */
	Evaluation evaluation()
	{
		List<Evaluation> evaluations = new ArrayList<>();
		for (Unit unit : units)
		{
			Evaluation evaluation = decided.get(unit.key());
			if (evaluation == null)
				throw new IllegalStateException("Undecided unit " + unit.scope() + " of " + unit.evaluator().profile());
			evaluations.add(evaluation);
		}
		return merged(evaluations);
	}

	/**
	 * Returns the verdict of a trial from the verdicts of its parts: it fails when any part failed, and the
	 * rationale and the failures list each part's in turn.
	 *
	 * @param evaluations the parts' verdicts, in order
	 * @return the verdict
	 * @throws NullPointerException     if {@code evaluations} is null
	 * @throws IllegalArgumentException if {@code evaluations} is empty
	 */
	static Evaluation merged(List<Evaluation> evaluations)
	{
		requireThat(evaluations, "evaluations").isNotEmpty();
		if (evaluations.size() == 1)
			return evaluations.getFirst();
		Verdict verdict = Verdict.PASS;
		StringBuilder rationale = new StringBuilder();
		List<FailedAssertion> failures = new ArrayList<>();
		for (Evaluation evaluation : evaluations)
		{
			if (evaluation.verdict() == Verdict.FAIL)
				verdict = Verdict.FAIL;
			if (!rationale.isEmpty())
				rationale.append('\n');
			rationale.append(evaluation.rationale());
			failures.addAll(evaluation.failures());
		}
		return new Evaluation(verdict, rationale.toString(), failures);
	}
}
