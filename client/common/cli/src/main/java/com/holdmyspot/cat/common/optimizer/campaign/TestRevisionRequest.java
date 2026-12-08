package com.holdmyspot.cat.common.optimizer.campaign;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A request to examine, and if needed revise, one prompt test. While a request is pending, no new trial starts.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 *
 * @param test the identifier of the test
 * @param trigger what requested the revision
 * @param kinds the prompt author's kinds of failure that concern the test, in report order; empty if none
 * @param failures the failures of those kinds by the prompt author's failure identifier, in report order
 * @param rulings what the user ruled on assertions of the test that an audit questioned, in the order of the rulings;
 *   empty if none. A ruling names the assertion and says what the user decided, never what the audited trial held.
 */
public record TestRevisionRequest(String test, Trigger trigger, List<PromptAuthorKind> kinds,
	Map<String, Failure> failures, List<String> rulings)
{
	/**
	 * Creates a request that carries no ruling.
	 *
	 * @param test the identifier of the test
	 * @param trigger what requested the revision
	 * @param kinds the prompt author's kinds of failure that concern the test, in report order; empty if none
	 * @param failures the failures of those kinds by the prompt author's failure identifier, in report order
	 * @throws NullPointerException if any argument, collection element, key or value is null
	 * @throws IllegalArgumentException if {@code test} or a failure identifier is blank
	 */
	public TestRevisionRequest(String test, Trigger trigger, List<PromptAuthorKind> kinds,
		Map<String, Failure> failures)
	{
		this(test, trigger, kinds, failures, List.of());
	}

	/**
	 * Creates a request.
	 *
	 * @param test the identifier of the test
	 * @param trigger what requested the revision
	 * @param kinds the prompt author's kinds of failure that concern the test, in report order; empty if none
	 * @param failures the failures of those kinds by the prompt author's failure identifier, in report order
	 * @param rulings what the user ruled on assertions of the test that an audit questioned; empty if none
	 * @throws NullPointerException if any argument, collection element, key or value is null
	 * @throws IllegalArgumentException if {@code test} or a failure identifier is blank, or a ruling is blank
	 */
	public TestRevisionRequest
	{
		requireThat(test, "test").isNotBlank();
		requireThat(trigger, "trigger").isNotNull();
		kinds = List.copyOf(kinds);
		for (String id : failures.keySet())
			requireThat(id, "failureId").isNotBlank();
		failures = Collections.unmodifiableMap(new LinkedHashMap<>(failures));
		for (Failure failure : failures.values())
			requireThat(failure, "failure").isNotNull();
		rulings = List.copyOf(rulings);
		for (String ruling : rulings)
			requireThat(ruling, "ruling").isNotBlank();
	}

	/**
	 * Returns a request that adds the kinds and failures of another request for the same test to this one's.
	 *
	 * @param other the other request
	 * @return the merged request; an audit ruling takes precedence, then missing examples, then a defect, then a review
	 *   checkpoint, and the rulings of both requests are kept
	 * @throws NullPointerException if {@code other} is null
	 * @throws IllegalArgumentException if {@code other} names another test
	 */
	public TestRevisionRequest merge(TestRevisionRequest other)
	{
		requireThat(other.test(), "other.test()").isEqualTo(test, "test");
		Trigger merged = trigger;
		if (other.trigger() == Trigger.AUDIT_RULING)
			merged = Trigger.AUDIT_RULING;
		else if (trigger != Trigger.AUDIT_RULING && (other.trigger() == Trigger.MISSING_ASSERTION_EXAMPLES ||
			(trigger == Trigger.REVIEW_CHECKPOINT && other.trigger() == Trigger.TEST_DEFECT)))
		{
			merged = other.trigger();
		}
		List<PromptAuthorKind> mergedKinds = new ArrayList<>(kinds);
		for (PromptAuthorKind kind : other.kinds())
		{
			if (!mergedKinds.contains(kind))
				mergedKinds.add(kind);
		}
		Map<String, Failure> mergedFailures = new LinkedHashMap<>(failures);
		mergedFailures.putAll(other.failures());
		List<String> mergedRulings = new ArrayList<>(rulings);
		for (String ruling : other.rulings())
		{
			if (!mergedRulings.contains(ruling))
				mergedRulings.add(ruling);
		}
		return new TestRevisionRequest(test, merged, mergedKinds, mergedFailures, mergedRulings);
	}

	/**
	 * What requested a test revision.
	 */
	public enum Trigger
	{
		/**
		 * The prompt author classified a kind of failure of the test as a test defect.
		 */
		TEST_DEFECT,
		/**
		 * A cell of the test reached its review checkpoint, and no test revision examined the test since it last
		 * changed.
		 */
		REVIEW_CHECKPOINT,
		/**
		 * The test was confirmed before examples were required for its declared assertions.
		 */
		MISSING_ASSERTION_EXAMPLES,
		/**
		 * The user ruled that the xhigh-tier evaluator was right and the assertion's certified evaluator wrong about
		 * an audited trial, so the assertion or its test needs a change that settles the question.
		 */
		AUDIT_RULING
	}
}
