package com.holdmyspot.cat.common.optimizer.execution;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.campaign.Harness;
import com.holdmyspot.cat.common.optimizer.campaign.Verdict;
import com.holdmyspot.cat.common.optimizer.inventory.Sha256;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The guard pilot of one prompt test in one harness: its development controls in the test's weakest cell, which
 * show how often the agent passes each assertion without the target prompts. The trials enter no count and spend no
 * allowance.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 *
 * @param testId the prompt test
 * @param definition the identity of the prompt test and the requirements that it checks when the pilot ran; a pilot
 *   whose test has another identity no longer applies
 * @param cellId the cell that the trials ran in
 * @param control the identity of the conditions that the trials ran in: the control source's files, the session
 *   environment version and the evaluator version
 * @param seed the seed of the development stream that draws the trials' test cases, which a resumed pilot draws again
 * @param trials the trials that the proposed built-in tools or evaluator decided, in draw order
 * @param failedTrials why each trial that the proposed built-in tools could not decide ended, one entry per trial
 * @param stopReason why the pilot stopped before running every trial, or {@code null} if it ran every trial
 * @param paused {@code true} if the pilot stopped because one of its trials ended without an outcome too many times,
 *   which the user answers by choosing to retry or to stop; {@code false} if the pilot ran every trial or stopped for
 *   another reason
 * @param pendingTrials recovery and earlier infrastructure attempts of each undecided trial, by draw position
 * @param harness the harness that qualifies a shared result, or {@code null} for a single harness
 * @param trialCount the number of trials that the pilot draws: at least {@value GuardPilot#TRIALS}, and more when the
 *   test has more boundary classes than that number allows 2 trials each
 */
public record PilotResult(String testId, Sha256 definition, String cellId, Sha256 control, long seed,
	List<PilotTrial> trials, List<String> failedTrials, String stopReason, boolean paused,
	Map<Integer, PilotTrialRecovery> pendingTrials, Harness harness, int trialCount)
{
	/**
	 * Creates a pilot result.
	 *
	 * @param testId the prompt test
	 * @param definition the identity of the prompt test and the requirements that it checks when the pilot ran
	 * @param cellId the cell that the trials ran in
	 * @param control the identity of the conditions that the trials ran in
	 * @param seed the seed of the development stream that draws the trials' test cases
	 * @param trials the trials that the proposed built-in tools or evaluator decided, in draw order
	 * @param failedTrials why each trial that the proposed built-in tools could not decide ended, one entry per trial
	 * @param stopReason why the pilot stopped before running every trial, or {@code null} if it ran every trial
	 * @param paused {@code true} if the pilot stopped because one of its trials ended without an outcome too many times
	 * @param pendingTrials recovery of undecided trials, by draw position
	 * @param harness the harness that qualifies a shared result, or {@code null} for a single harness
	 * @param trialCount the number of trials that the pilot draws
	 * @throws NullPointerException if a required argument, trial, failure, pending position or pending state is null
	 * @throws IllegalArgumentException if {@code testId}, {@code cellId}, a reason in {@code failedTrials} or a non-null
	 *   {@code stopReason} are blank, {@code trialCount} is less than {@value GuardPilot#TRIALS}, a trial's position
	 *   is outside the pilot, two trials hold one position, or {@code paused} is {@code true} and {@code stopReason}
	 *   is null, a pending position is already decided or outside the pilot, or a shared cell's harness does not
	 *   match the result's harness
	 */
	public PilotResult
	{
		requireThat(testId, "testId").isNotBlank();
		requireThat(definition, "definition").isNotNull();
		requireThat(cellId, "cellId").isNotBlank();
		requireThat(control, "control").isNotNull();
		requireThat(trialCount, "trialCount").isGreaterThanOrEqualTo(GuardPilot.TRIALS);
		if (harness != null && !cellId.startsWith(harness.commandName() + ":"))
			throw new IllegalArgumentException("Pilot cell " + cellId + " does not belong to " + harness);
		trials = List.copyOf(trials);
		Set<Integer> positions = new HashSet<>();
		for (PilotTrial trial : trials)
		{
			if (trial.position() >= trialCount)
				throw new IllegalArgumentException("Invalid trial position " + trial.position());
			if (!positions.add(trial.position()))
				throw new IllegalArgumentException("Two trials hold the position " + trial.position());
		}
		pendingTrials = Map.copyOf(pendingTrials);
		for (int pending : pendingTrials.keySet())
		{
			if (pending < 0 || pending >= trialCount || positions.contains(pending))
				throw new IllegalArgumentException("Invalid undecided trial position " + pending);
		}
		failedTrials = List.copyOf(failedTrials);
		for (String reason : failedTrials)
			requireThat(reason, "reason").isNotBlank();
		if (stopReason != null)
			requireThat(stopReason, "stopReason").isNotBlank();
		else if (paused)
			throw new IllegalArgumentException("A paused pilot must say why it paused");
	}

	/**
	 * Creates a result of a pilot that draws {@value GuardPilot#TRIALS} trials.
	 *
	 * @param testId the prompt test
	 * @param definition the identity of the prompt test and the requirements that it checks when the pilot ran
	 * @param cellId the cell that the trials ran in
	 * @param control the identity of the conditions that the trials ran in
	 * @param seed the seed of the development stream that draws the trials' test cases
	 * @param trials the trials that the proposed built-in tools or evaluator decided, in draw order
	 * @param failedTrials why each trial that the proposed built-in tools could not decide ended, one entry per trial
	 * @param stopReason why the pilot stopped before running every trial, or {@code null} if it ran every trial
	 * @param paused {@code true} if the pilot stopped because one of its trials ended without an outcome too many times
	 * @param pendingTrials recovery of undecided trials, by draw position
	 * @param harness the harness that qualifies a shared result, or {@code null} for a single harness
	 * @throws NullPointerException if a required argument, trial, failure, pending position or pending state is null
	 * @throws IllegalArgumentException if {@code testId}, {@code cellId}, a reason in {@code failedTrials} or a non-null
	 *   {@code stopReason} are blank, two trials hold one position, or {@code paused} is {@code true} and
	 *   {@code stopReason} is null, a pending position is already decided or outside the pilot, or a shared cell's
	 *   harness does not match the result's harness
	 */
	public PilotResult(String testId, Sha256 definition, String cellId, Sha256 control, long seed,
		List<PilotTrial> trials, List<String> failedTrials, String stopReason, boolean paused,
		Map<Integer, PilotTrialRecovery> pendingTrials, Harness harness)
	{
		this(testId, definition, cellId, control, seed, trials, failedTrials, stopReason, paused, pendingTrials,
			harness, GuardPilot.TRIALS);
	}

	/**
	 * Creates a result for a single harness.
	 *
	 * @param testId the prompt test
	 * @param definition the identity of the prompt test and the requirements that it checks
	 * @param cellId the cell that the trials ran in
	 * @param control the identity of the conditions that the trials ran in
	 * @param seed the seed of the development stream
	 * @param trials the decided trials in draw order
	 * @param failedTrials why each undecided trial ended
	 * @param stopReason why the pilot stopped early, or {@code null} if it ran every trial
	 * @param paused {@code true} if the pilot stopped for the user's choice to retry or to stop
	 * @param pendingTrials recovery of undecided trials, by draw position
	 * @throws NullPointerException if any required argument, trial, failure or pending position or state is null
	 * @throws IllegalArgumentException if an ID, a failure or a non-null stop reason is blank, two trials share a
	 *   position, a paused pilot has no stop reason, or a pending position is already decided or outside the pilot
	 */
	public PilotResult(String testId, Sha256 definition, String cellId, Sha256 control, long seed,
		List<PilotTrial> trials, List<String> failedTrials, String stopReason, boolean paused,
		Map<Integer, PilotTrialRecovery> pendingTrials)
	{
		this(testId, definition, cellId, control, seed, trials, failedTrials, stopReason, paused, pendingTrials, null);
	}

	/**
	 * Creates a pilot result with no tracked undecided trials.
	 *
	 * @param testId the prompt test
	 * @param definition the identity of the prompt test and the requirements that it checks when the pilot ran
	 * @param cellId the cell that the trials ran in
	 * @param control the identity of the conditions that the trials ran in
	 * @param seed the seed of the development stream that draws the trials' test cases
	 * @param trials the trials that the proposed built-in tools or evaluator decided, in draw order
	 * @param failedTrials why each trial that the proposed built-in tools could not decide ended, one entry per trial
	 * @param stopReason why the pilot stopped before running every trial, or {@code null} if it ran every trial
	 * @param paused {@code true} if the pilot stopped because one of its trials ended without an outcome too many times
	 * @throws NullPointerException if any argument other than {@code stopReason} is null, or {@code trials} or
	 *   {@code failedTrials} contains null
	 * @throws IllegalArgumentException if {@code testId}, {@code cellId}, a reason in {@code failedTrials} or a non-null
	 *   {@code stopReason} are blank, two trials hold one position, or a paused pilot has no stop reason
	 */
	public PilotResult(String testId, Sha256 definition, String cellId, Sha256 control, long seed,
		List<PilotTrial> trials, List<String> failedTrials, String stopReason, boolean paused)
	{
		this(testId, definition, cellId, control, seed, trials, failedTrials, stopReason, paused, Map.of());
	}

	/**
	 * Returns the key of this test and harness in a pilot checkpoint.
	 *
	 * @return the checkpoint key
	 */
	public String key()
	{
		return key(testId, harness);
	}

	/**
	 * Returns the key of a test and harness in a pilot checkpoint.
	 *
	 * @param testId the prompt test
	 * @param harness the harness that qualifies a shared result, or {@code null} for a single harness
	 * @return the checkpoint key
	 * @throws NullPointerException if {@code testId} is null
	 */
	public static String key(String testId, Harness harness)
	{
		requireThat(testId, "testId").isNotNull();
		if (harness == null)
			return testId;
		return harness.commandName() + ":" + testId;
	}

	/**
	 * Returns the number of trials that decided an assertion.
	 *
	 * @param assertionId the assertion
	 * @return the number of trials that passed or failed it
	 * @throws NullPointerException if {@code assertionId} is null
	 */
	public int decided(String assertionId)
	{
		requireThat(assertionId, "assertionId").isNotNull();
		int decided = 0;
		for (PilotTrial trial : trials)
		{
			if (trial.assertions().containsKey(assertionId))
				++decided;
		}
		return decided;
	}

	/**
	 * Returns the number of trials that passed an assertion.
	 *
	 * @param assertionId the assertion
	 * @return the number of trials that passed it
	 * @throws NullPointerException if {@code assertionId} is null
	 */
	public int passes(String assertionId)
	{
		requireThat(assertionId, "assertionId").isNotNull();
		int passes = 0;
		for (PilotTrial trial : trials)
		{
			if (trial.assertions().getOrDefault(assertionId, false))
				++passes;
		}
		return passes;
	}

	/**
	 * Returns the assertions whose certified evaluator checked a trial of this pilot.
	 *
	 * @return the identifiers, in the order in which the trials first name them
	 */
	public Set<String> checkedAssertions()
	{
		Set<String> checked = new LinkedHashSet<>();
		for (PilotTrial trial : trials)
			checked.addAll(trial.consistency().keySet());
		return checked;
	}

	/**
	 * Returns the draw positions of the trials on which the two verdicts of an assertion's consistency check differed.
	 *
	 * @param assertionId the assertion
	 * @return the positions, in draw order
	 * @throws NullPointerException if {@code assertionId} is null
	 */
	public List<Integer> disagreements(String assertionId)
	{
		requireThat(assertionId, "assertionId").isNotNull();
		List<Integer> positions = new ArrayList<>();
		for (PilotTrial trial : trials)
		{
			PilotConsistency check = trial.consistency().get(assertionId);
			if (check != null && !check.isConsistent())
				positions.add(trial.position());
		}
		return positions;
	}

	/**
	 * Returns how many trials of an assertion the assertion's certified evaluator checked twice and gave, both times,
	 * the verdict that the xhigh-tier evaluator gave.
	 *
	 * @param assertionId the assertion
	 * @return the number of trials
	 * @throws NullPointerException if {@code assertionId} is null
	 */
	public int agreements(String assertionId)
	{
		requireThat(assertionId, "assertionId").isNotNull();
		int agreed = 0;
		for (PilotTrial trial : trials)
		{
			PilotConsistency check = trial.consistency().get(assertionId);
			if (check == null)
				continue;
			Verdict xhigh = Verdict.FAIL;
			if (trial.assertions().get(assertionId))
				xhigh = Verdict.PASS;
			if (check.first() == xhigh && check.second() == xhigh)
				++agreed;
		}
		return agreed;
	}

	/**
	 * Returns how many trials of each boundary class decided an assertion. Trials of untagged test cases are listed
	 * under the empty class.
	 *
	 * @param assertionId the assertion
	 * @return the number of trials that passed or failed the assertion, by class, in the order in which the trials'
	 *   classes first appear
	 * @throws NullPointerException if {@code assertionId} is null
	 */
	public Map<String, Integer> decidedByClass(String assertionId)
	{
		requireThat(assertionId, "assertionId").isNotNull();
		Map<String, Integer> decided = new LinkedHashMap<>();
		for (PilotTrial trial : trials)
		{
			if (trial.assertions().containsKey(assertionId))
				decided.merge(trial.boundaryClass(), 1, Integer::sum);
		}
		return decided;
	}

	/**
	 * Returns how many trials of each boundary class failed an assertion. A class in which no trial failed it is
	 * absent.
	 *
	 * @param assertionId the assertion
	 * @return the number of trials that failed the assertion, by class, in the order in which the trials' classes first
	 *   appear; trials of untagged test cases are listed under the empty class
	 * @throws NullPointerException if {@code assertionId} is null
	 */
	public Map<String, Integer> failuresByClass(String assertionId)
	{
		requireThat(assertionId, "assertionId").isNotNull();
		Map<String, Integer> failures = new LinkedHashMap<>();
		for (PilotTrial trial : trials)
		{
			if (Boolean.FALSE.equals(trial.assertions().get(assertionId)))
				failures.merge(trial.boundaryClass(), 1, Integer::sum);
		}
		return failures;
	}

	/**
	 * Indicates whether the trials that decided an assertion passed it less often than a rate. An assertion that no
	 * trial decided is not below any rate.
	 *
	 * @param assertionId the assertion
	 * @param rate a rate between 0 and 1, such as the contract's minimum pass rate
	 * @return {@code true} if at least one trial decided the assertion and its passes divided by those trials is less
	 *   than {@code rate}
	 * @throws NullPointerException if any of the arguments are null
	 */
	public boolean isBelow(String assertionId, BigDecimal rate)
	{
		requireThat(rate, "rate").isNotNull();
		int decided = decided(assertionId);
		if (decided == 0)
			return false;
		BigDecimal passes = BigDecimal.valueOf(passes(assertionId));
		return passes.compareTo(rate.multiply(BigDecimal.valueOf(decided))) < 0;
	}

	/**
	 * Indicates whether this pilot still describes a prompt test: it ran every trial, every trial ended with a decision,
	 * and the test's definition, its weakest cell and the conditions of its control trials are the ones that it ran
	 * with.
	 *
	 * @param definition the current identity of the prompt test and the requirements that it checks
	 * @param cellId the test's current weakest cell
	 * @param control the identity of the current conditions of control trials: the control source's files, the
	 *   session environment version and the evaluator version
	 * @return {@code true} if the pilot need not run again
	 * @throws NullPointerException if any of the arguments are null
	 */
	public boolean appliesTo(Sha256 definition, String cellId, Sha256 control)
	{
		return stopReason == null && failedTrials.isEmpty() && pendingTrials.isEmpty() &&
			ranIn(definition, cellId, control);
	}

	/**
	 * Indicates whether this pilot's trials ran under the current definition, cell and conditions, so that a pilot that
	 * did not finish keeps them and runs only the trials that it lacks.
	 *
	 * @param definition the current identity of the prompt test and the requirements that it checks
	 * @param cellId the test's current weakest cell
	 * @param control the identity of the current conditions of control trials: the control source's files, the
	 *   session environment version and the evaluator version
	 * @return {@code true} if the trials still describe the test
	 * @throws NullPointerException if any of the arguments are null
	 */
	public boolean ranIn(Sha256 definition, String cellId, Sha256 control)
	{
		requireThat(definition, "definition").isNotNull();
		requireThat(cellId, "cellId").isNotNull();
		requireThat(control, "control").isNotNull();
		return this.definition.equals(definition) && this.cellId.equals(cellId) && this.control.equals(control);
	}
}
