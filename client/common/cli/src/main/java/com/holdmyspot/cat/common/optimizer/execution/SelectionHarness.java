package com.holdmyspot.cat.common.optimizer.execution;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.contract.AssertionEvaluatorProfile;
import com.holdmyspot.cat.common.optimizer.execution.story.StoryExpander;
import com.holdmyspot.cat.common.optimizer.port.AssertionEvaluatorTiers;

/**
 * One requested harness of evaluator selection: what runs and resolves that harness's assertion evaluator sessions.
 *
 * @param name      the harness's name, which identifies it in the results and in the contract author's job
 * @param protocol  builds each of the harness's assertion evaluator session requests and reads its verdict
 * @param evaluator the assertion evaluator's prompts, rubric and decision rule, which each of the harness's tiers runs
 *                  with its own model and effort
 * @param tiers     resolves an assertion evaluator agent of the harness to its model and effort
 * @param sessions  runs the harness's assertion evaluator sessions
 * @param expander  expands a trial story into the activity that the harness records
 */
public record SelectionHarness(String name, EvaluatorProtocol protocol, AssertionEvaluatorProfile evaluator,
	AssertionEvaluatorTiers tiers, SelectionSessions sessions, StoryExpander expander)
{
	/**
	 * Creates a harness.
	 *
	 * @param name      the harness's name
	 * @param protocol  builds each assertion evaluator session request and reads its verdict
	 * @param evaluator the assertion evaluator's prompts, rubric and decision rule
	 * @param tiers     resolves an assertion evaluator agent of the harness
	 * @param sessions  runs the harness's assertion evaluator sessions
	 * @param expander  expands a trial story into the activity that the harness records
	 * @throws NullPointerException     if any argument is null
	 * @throws IllegalArgumentException if {@code name} is blank
	 */
	public SelectionHarness
	{
		requireThat(name, "name").isNotBlank();
		requireThat(protocol, "protocol").isNotNull();
		requireThat(evaluator, "evaluator").isNotNull();
		requireThat(tiers, "tiers").isNotNull();
		requireThat(sessions, "sessions").isNotNull();
		requireThat(expander, "expander").isNotNull();
	}
}
