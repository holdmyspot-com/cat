package com.holdmyspot.cat.common.optimizer.execution;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.campaign.Harness;
import com.holdmyspot.cat.common.optimizer.contract.PromptTest;
import com.holdmyspot.cat.common.optimizer.inventory.Sha256;
import com.holdmyspot.cat.common.optimizer.lint.LintFinding;
import com.holdmyspot.cat.common.optimizer.lint.LintFindings;
import com.holdmyspot.cat.common.optimizer.lint.LintTrialOutcome;

import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * The lint trials of one prompt test: the trials that ended, and the state of the ones that did not.
 *
 * @param testId        the prompt test
 * @param harness       the harness that the trials ran in
 * @param cellId        the cell that the trials ran in
 * @param evaluatorVersion  the evaluator version of the harness that the trials ran in, which reads their evidence
 * @param plan          the digest of everything that shapes each trial's session, by position
 * @param trials        the trials that ended, in position order
 * @param stopReason    why the trials stopped before every trial ended, or {@code null} if they did not
 * @param paused        {@code true} if the trials paused for the user's choice to retry or to stop
 * @param pendingTrials the recovery state of each trial that has not ended and has one, by position
 */
public record LintResult(String testId, Harness harness, String cellId, int evaluatorVersion, List<Sha256> plan,
	List<LintTrial> trials, String stopReason, boolean paused, Map<Integer, PilotTrialRecovery> pendingTrials)
{
	/**
	 * Creates a result.
	 *
	 * @param testId        the prompt test
	 * @param harness       the harness that the trials ran in
	 * @param cellId        the cell that the trials ran in
	 * @param evaluatorVersion  the evaluator version of the harness that the trials ran in, which reads their evidence
	 * @param plan          the digest of everything that shapes each trial's session, by position
	 * @param trials        the trials that ended
	 * @param stopReason    why the trials stopped before every trial ended, or {@code null} if they did not
	 * @param paused        {@code true} if the trials paused for the user's choice to retry or to stop
	 * @param pendingTrials the recovery state of each trial that has not ended and has one, by position
	 * @throws NullPointerException     if any of the arguments other than {@code stopReason} are null
	 * @throws IllegalArgumentException if {@code testId} or {@code cellId} are blank, a position falls outside
	 *                                  {@code plan}, two trials share a position, a trial that ended has a recovery
	 *                                  state, or the trials paused without a reason
	 */
	public LintResult
	{
		requireThat(testId, "testId").isNotBlank();
		requireThat(harness, "harness").isNotNull();
		requireThat(cellId, "cellId").isNotBlank();
		requireThat(plan, "plan").isNotNull();
		requireThat(trials, "trials").isNotNull();
		requireThat(pendingTrials, "pendingTrials").isNotNull();
		if (paused)
			requireThat(stopReason, "stopReason").isNotNull();
		Set<Integer> ended = new HashSet<>();
		for (LintTrial trial : trials)
		{
			requireThat(trial.position(), "trial.position()").isLessThan(plan.size(), "plan.size()");
			requireThat(ended.add(trial.position()), "ended.add(trial.position())").isTrue();
		}
		for (int position : pendingTrials.keySet())
		{
			requireThat(position, "position").isBetween(0, plan.size());
			requireThat(ended, "ended").doesNotContain(position);
		}
		plan = List.copyOf(plan);
		trials = trials.stream().sorted(Comparator.comparingInt(LintTrial::position)).toList();
		pendingTrials = Collections.unmodifiableMap(new LinkedHashMap<>(pendingTrials));
	}

	/**
	 * Returns the number of the test's lint trials.
	 *
	 * @return the number of trials
	 */
	public int trialCount()
	{
		return plan.size();
	}

	/**
	 * Returns the number of trials that ended, decided or failed.
	 *
	 * @return the number of trials
	 */
	public int decided()
	{
		return trials.size();
	}

	/**
	 * Indicates whether every lint trial ended.
	 *
	 * @return {@code true} if no trial is left to run
	 */
	public boolean isFinished()
	{
		return trials.size() == plan.size();
	}

	/**
	 * Returns the trial at a position.
	 *
	 * @param position the trial's position
	 * @return the trial, or empty if it has not ended
	 */
	public Optional<LintTrial> trial(int position)
	{
		return trials.stream().filter(trial -> trial.position() == position).findFirst();
	}

	/**
	 * Returns how the trials that ended ended.
	 *
	 * @return the outcomes, in position order
	 */
	public List<LintTrialOutcome> outcomes()
	{
		return trials.stream().map(LintTrial::outcome).toList();
	}

	/**
	 * Returns what the trials show about the test. The failures of the trials that ended count at once; the flags,
	 * which a later trial can raise or clear, count only once every trial ended.
	 *
	 * @param test the prompt test
	 * @return the failures in trial order, then the flags in assertion order
	 * @throws NullPointerException     if {@code test} is null
	 * @throws IllegalArgumentException if {@code test} is another test
	 */
	public List<LintFinding> findings(PromptTest test)
	{
		requireThat(test, "test").isNotNull();
		requireThat(test.id(), "test.id()").isEqualTo(testId, "testId");
		List<LintFinding> findings = LintFindings.of(test, outcomes(), position ->
			test.workspaceTargets(trial(position).orElseThrow().testCase()).keySet());
		if (isFinished())
			return findings;
		return findings.stream().filter(LintFinding::isFailure).toList();
	}
}
