package com.holdmyspot.cat.common.optimizer.contract;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.util.List;

/**
 * One tier's run of every problem type case of a problem type: the model and effort that the tier resolved to, the
 * model and effort that the harness reported for its sessions, and its answer to each case.
 * <p>
 * The model that the tier's agent resolved to is the one that the agent definition names, which can be an alias. The
 * observed model is the concrete model that the harness reported for the sessions, which only the harness's events
 * show.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 *
 * @param tier           the tier
 * @param model          the model that the tier's agent resolved to
 * @param effort         the effort that the tier's agent resolved to
 * @param answers        the tier's answer to each problem type case, in the order that the cases ran
 * @param observedModel  the model that the harness reported for the tier's sessions, or {@code null} if its events
 *                       named none
 * @param observedEffort the effort that the harness reported for the tier's sessions, or {@code null} if its events
 *                       named none
 */
public record TierRun(AgentTier tier, String model, String effort, List<ProblemTypeAnswer> answers,
	String observedModel, String observedEffort)
{
	/**
	 * Creates a run whose sessions' model and effort the harness did not report.
	 *
	 * @param tier    the tier
	 * @param model   the model that the tier resolved to
	 * @param effort  the effort that the tier resolved to
	 * @param answers the tier's answer to each problem type case
	 * @throws NullPointerException     if any argument is null
	 * @throws IllegalArgumentException if {@code model} or {@code effort} are blank, or {@code answers} is empty
	 */
	public TierRun(AgentTier tier, String model, String effort, List<ProblemTypeAnswer> answers)
	{
		this(tier, model, effort, answers, null, null);
	}

	/**
	 * Creates a run.
	 *
	 * @param tier           the tier
	 * @param model          the model that the tier resolved to
	 * @param effort         the effort that the tier resolved to
	 * @param answers        the tier's answer to each problem type case
	 * @param observedModel  the model that the harness reported for the tier's sessions, or {@code null} if it
	 *                       reported none
	 * @param observedEffort the effort that the harness reported for the tier's sessions, or {@code null} if it
	 *                       reported none
	 * @throws NullPointerException     if {@code tier}, {@code model}, {@code effort} or {@code answers} is null
	 * @throws IllegalArgumentException if {@code model}, {@code effort}, {@code observedModel} or
	 *                                  {@code observedEffort} is blank, or {@code answers} is empty
	 */
	public TierRun
	{
		requireThat(tier, "tier").isNotNull();
		requireThat(model, "model").isNotBlank();
		requireThat(effort, "effort").isNotBlank();
		requireThat(answers, "answers").isNotEmpty();
		if (observedModel != null)
			requireThat(observedModel, "observedModel").isNotBlank();
		if (observedEffort != null)
			requireThat(observedEffort, "observedEffort").isNotBlank();
		answers = List.copyOf(answers);
	}

	/**
	 * Returns the number of problem type cases that the tier answered correctly.
	 *
	 * @return the count
	 */
	public int correctCount()
	{
		return (int) answers.stream().filter(ProblemTypeAnswer::correct).count();
	}

	/**
	 * Indicates whether the tier answered every problem type case correctly.
	 *
	 * @return {@code true} if it did
	 */
	public boolean answeredAllCorrectly()
	{
		return correctCount() == answers.size();
	}

	/**
	 * Returns the identifiers of the problem type cases that the tier answered wrongly.
	 *
	 * @return the identifiers, in the order that the cases ran
	 */
	public List<String> failedCaseIds()
	{
		return answers.stream().filter(answer -> !answer.correct()).map(ProblemTypeAnswer::caseId).toList();
	}
}
