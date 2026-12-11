package com.holdmyspot.cat.common.optimizer.campaign;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.PortablePaths;
import com.holdmyspot.cat.common.optimizer.inventory.BlockedEdit;
import com.holdmyspot.cat.common.optimizer.execution.PromptAuthorConflict;

import java.util.ArrayList;
import java.util.List;

/**
 * A decision that the campaign waits for the user to make. While one is pending, no new work starts.
 * <p>
 * {@link Campaign#choices()} lists the choices that the user may give.
 */
public sealed interface PendingDecision
{
	/**
	 * A trial attempt observed conditions that differ from the campaign's measurement identity.
	 * <p>
	 * <b>Thread Safety:</b> This class is thread-safe.
	 *
	 * @param observed the observed conditions
	 * @param changed the conditions whose observed value differs
	 */
	record MeasurementChanged(MeasurementIdentity observed, List<MeasurementCondition> changed)
		implements PendingDecision
	{
		/**
		 * Creates the decision.
		 *
		 * @param observed the observed conditions
		 * @param changed the conditions whose observed value differs
		 * @throws NullPointerException if any argument is null
		 * @throws IllegalArgumentException if {@code changed} is empty
		 */
		public MeasurementChanged
		{
			requireThat(observed, "observed").isNotNull();
			requireThat(changed, "changed").isNotEmpty();
			changed = List.copyOf(changed);
		}

		/**
		 * Indicates whether the loader configuration changed, which cannot start a new measurement identity.
		 *
		 * @return {@code true} if {@link MeasurementCondition#LOADER_CONFIGURATION} changed
		 */
		public boolean isLoaderChanged()
		{
			return changed.contains(MeasurementCondition.LOADER_CONFIGURATION);
		}
	}

	/**
	 * The optimization worktree holds a change that CAT did not make.
	 * <p>
	 * <b>Thread Safety:</b> This class is thread-safe.
	 *
	 * @param description what changed
	 */
	record UnownedChange(String description) implements PendingDecision
	{
		/**
		 * Creates the decision.
		 *
		 * @param description what changed
		 * @throws NullPointerException if {@code description} is null
		 * @throws IllegalArgumentException if {@code description} is blank
		 */
		public UnownedChange
		{
			requireThat(description, "description").isNotBlank();
		}
	}

	/**
	 * A trial had {@value Campaign#INFRASTRUCTURE_FAILURE_LIMIT} infrastructure failures since assignment or the last
	 * retry choice; the user must choose whether to retry or stop. Rate limits and interruptions are excluded.
	 * <p>
	 * <b>Thread Safety:</b> This class is thread-safe.
	 *
	 * @param key the trial
	 */
	record TrialFailures(TrialKey key) implements PendingDecision
	{
		/**
		 * Creates the decision.
		 *
		 * @param key the trial
		 * @throws NullPointerException if {@code key} is null
		 */
		public TrialFailures
		{
			requireThat(key, "key").isNotNull();
		}
	}

	/**
	 * A guard pilot trial had {@value Campaign#INFRASTRUCTURE_FAILURE_LIMIT} infrastructure failures; the user must
	 * choose whether to retry or stop. The pilot keeps the trials that it decided, and the proposal is not offered for
	 * confirmation until a pilot runs to its end.
	 * <p>
	 * <b>Thread Safety:</b> This class is thread-safe.
	 *
	 * @param detail which pilot trial failed and why
	 */
	record PilotFailure(String detail) implements PendingDecision
	{
		/**
		 * Creates the decision.
		 *
		 * @param detail which pilot trial failed and why
		 * @throws NullPointerException if {@code detail} is null
		 * @throws IllegalArgumentException if {@code detail} is blank
		 */
		public PilotFailure
		{
			requireThat(detail, "detail").isNotBlank();
		}
	}

	/**
	 * Lint stopped before every prompt test passed, and waits for the user. A paused check or lint trial, and a failed
	 * repair round session, offer retry and stop; repair rounds that leave a test failing offer more rounds and stop; a
	 * round that reports that a requirement must change offers its proposed change, if it has one, and stop. Before
	 * confirmation, {@code request-changes} also answers each of them.
	 * <p>
	 * <b>Thread Safety:</b> This class is thread-safe.
	 *
	 * @param kind           why lint stopped
	 * @param detail         what stopped lint, as the user reads it
	 * @param proposedChange the requirement change that the contract author proposes, or empty unless {@code kind} is
	 *                       {@link Kind#REQUIREMENT_CHANGE}
	 */
	record LintPaused(Kind kind, String detail, String proposedChange) implements PendingDecision
	{
		/**
		 * Creates the decision.
		 *
		 * @param kind           why lint stopped
		 * @param detail         what stopped lint, as the user reads it
		 * @param proposedChange the requirement change that the contract author proposes, or empty
		 * @throws NullPointerException     if any of the arguments are null
		 * @throws IllegalArgumentException if {@code detail} is blank, or {@code proposedChange} is not empty although
		 *                                  {@code kind} is not {@link Kind#REQUIREMENT_CHANGE}
		 */
		public LintPaused
		{
			requireThat(kind, "kind").isNotNull();
			requireThat(detail, "detail").isNotBlank();
			requireThat(proposedChange, "proposedChange").isNotNull();
			if (kind != Kind.REQUIREMENT_CHANGE)
				requireThat(proposedChange, "proposedChange").isEmpty();
		}

		/**
		 * Why lint stopped.
		 */
		public enum Kind
		{
			/**
			 * A check of the whole pass failed: held-out secrecy or the calibration of the first prompt certification
			 * attempt's cap. Only a change to CAT or its launch configuration can fix it.
			 */
			CHECKS,
			/**
			 * A lint trial had {@value Campaign#INFRASTRUCTURE_FAILURE_LIMIT} infrastructure failures.
			 */
			TRIALS,
			/**
			 * The contract author's session for a repair round failed after its retries.
			 */
			SESSION,
			/**
			 * Consecutive repair rounds left a prompt test failing.
			 */
			STALLED,
			/**
			 * A repair round reported that a requirement must change.
			 */
			REQUIREMENT_CHANGE
		}
	}

	/**
	 * Authored assertion checks exhausted their attempts while a draft was retained for retry.
	 *
	 * @param detail identifies the failed check
	 * @param feedback the revision feedback, or empty for an initial proposal or a test revision
	 */
	record AssertionCheckFailure(String detail, String feedback) implements PendingDecision
	{
		/**
		 * Creates the decision.
		 *
		 * @param detail identifies the failed check
		 * @param feedback the revision feedback, or empty when the author did not receive feedback
		 * @throws NullPointerException if an argument is null
		 * @throws IllegalArgumentException if the detail is blank
		 */
		public AssertionCheckFailure
		{
			requireThat(detail, "detail").isNotBlank();
			requireThat(feedback, "feedback").isNotNull();
		}
	}

	/**
	 * The user's feedback asked for a revised contract, which the contract author has not yet derived. The campaign
	 * keeps the feedback so that the revision survives a crash and a failed derivation; the revised contract that the
	 * user then confirms replaces the confirmed one. The user may retry the derivation from the saved feedback.
	 * <p>
	 * <b>Thread Safety:</b> This class is thread-safe.
	 *
	 * @param feedback the feedback that the revised contract must incorporate
	 * @param failure why the last derivation failed, or empty if a derivation has not failed since the feedback was
	 *   saved
	 */
	record ContractRevision(String feedback, String failure) implements PendingDecision
	{
		/**
		 * Creates the decision.
		 *
		 * @param feedback the feedback that the revised contract must incorporate
		 * @param failure why the last derivation failed, or empty if none has failed
		 * @throws NullPointerException if any argument is null
		 * @throws IllegalArgumentException if {@code feedback} is blank
		 */
		public ContractRevision
		{
			requireThat(feedback, "feedback").isNotBlank();
			requireThat(failure, "failure").isNotNull();
		}

		/**
		 * Indicates whether a derivation has failed.
		 *
		 * @return {@code false} if the contract author is deriving the revision or a crash ended its derivation
		 */
		public boolean hasFailed()
		{
			return !failure.isEmpty();
		}
	}

	/**
	 * Cap calibration failed, so the attempt stays uncommitted.
	 * <p>
	 * <b>Thread Safety:</b> This class is thread-safe.
	 *
	 * @param detail why calibration failed
	 */
	record CalibrationFailure(String detail) implements PendingDecision
	{
		/**
		 * Creates the decision.
		 *
		 * @param detail why calibration failed
		 * @throws NullPointerException if {@code detail} is null
		 * @throws IllegalArgumentException if {@code detail} is blank
		 */
		public CalibrationFailure
		{
			requireThat(detail, "detail").isNotBlank();
		}
	}

	/**
	 * A cell (prompt test and trial profile) reached the outcome count that triggers review without meeting the commit
	 * gate.
	 * <p>
	 * <b>Thread Safety:</b> This class is thread-safe.
	 *
	 * @param cell the cell's identifier
	 * @param outcomes the cell's development outcomes included in evidence
	 */
	record CheckpointReached(String cell, int outcomes) implements PendingDecision
	{
		/**
		 * Creates the decision.
		 *
		 * @param cell the cell's identifier
		 * @param outcomes the cell's development outcomes included in evidence
		 * @throws NullPointerException if {@code cell} is null
		 * @throws IllegalArgumentException if {@code cell} is blank or {@code outcomes} is negative
		 */
		public CheckpointReached
		{
			requireThat(cell, "cell").isNotBlank();
			requireThat(outcomes, "outcomes").isNotNegative();
		}
	}

	/**
	 * Development of some prompt tests stalled: {@value StallProgress#ROUNDS} consecutive completed rounds raised
	 * neither a development estimate of the test's cells above its best value nor the number of the test's cells
	 * that meet the commit gate's count conditions. {@link Development#stalls()} holds each stalled test's estimates
	 * after those rounds.
	 * <p>
	 * <b>Thread Safety:</b> This class is thread-safe.
	 *
	 * @param tests the identifiers of the stalled prompt tests, in contract order
	 */
	record DevelopmentStalled(List<String> tests) implements PendingDecision
	{
		/**
		 * Creates the decision.
		 *
		 * @param tests the identifiers of the stalled prompt tests, in contract order
		 * @throws NullPointerException if {@code tests} is null or contains null
		 * @throws IllegalArgumentException if {@code tests} is empty or contains a blank identifier
		 */
		public DevelopmentStalled
		{
			requireThat(tests, "tests").isNotEmpty();
			tests = List.copyOf(tests);
			for (String test : tests)
				requireThat(test, "test").isNotBlank();
		}
	}

	/**
	 * A prompt certification attempt ended without prompt certification and meets {@link KeepImprovement}'s conditions
	 * for offering its snapshot as an improvement over the original prompt system.
	 * <p>
	 * <b>Thread Safety:</b> This class is thread-safe.
	 *
	 * @param attempt the attempt's prompt certification index
	 */
	record ImprovementProven(int attempt) implements PendingDecision
	{
		/**
		 * Creates the decision.
		 *
		 * @param attempt the attempt's prompt certification index
		 * @throws IllegalArgumentException if {@code attempt} is not positive
		 */
		public ImprovementProven
		{
			requireThat(attempt, "attempt").isPositive();
		}
	}

	/**
	 * Every failure group of an ended prompt certification attempt either reproduced or ran its rounds without
	 * reproducing, and at least one did not reproduce. No prompt author works on a group that did not reproduce.
	 * <p>
	 * <b>Thread Safety:</b> This class is thread-safe.
	 *
	 * @param attempt the attempt's prompt certification index
	 */
	record FailuresNotReproduced(int attempt) implements PendingDecision
	{
		/**
		 * Creates the decision.
		 *
		 * @param attempt the attempt's prompt certification index
		 * @throws IllegalArgumentException if {@code attempt} is not positive
		 */
		public FailuresNotReproduced
		{
			requireThat(attempt, "attempt").isPositive();
		}
	}

	/**
	 * A prompt certification attempt certified, but some cell is proven worse than the original prompt system.
	 * <p>
	 * <b>Thread Safety:</b> This class is thread-safe.
	 *
	 * @param attempt the attempt's prompt certification index
	 */
	record RegressionTradeOff(int attempt) implements PendingDecision
	{
		/**
		 * Creates the decision.
		 *
		 * @param attempt the attempt's prompt certification index
		 * @throws IllegalArgumentException if {@code attempt} is not positive
		 */
		public RegressionTradeOff
		{
			requireThat(attempt, "attempt").isPositive();
		}
	}

	/**
	 * A condition makes prompt certification unavailable under the current confirmed contract.
	 * <p>
	 * <b>Thread Safety:</b> This class is thread-safe.
	 *
	 * @param outcome the {@code prompt certification unavailable} outcome
	 */
	record PromptCertificationUnavailable(Outcome outcome) implements PendingDecision
	{
		/**
		 * Creates the decision.
		 *
		 * @param outcome the {@code prompt certification unavailable} outcome
		 * @throws NullPointerException if {@code outcome} is null
		 * @throws IllegalArgumentException if {@code outcome} does not report unavailability
		 */
		public PromptCertificationUnavailable
		{
			requireThat(outcome, "outcome").isNotNull();
			requireThat(outcome.isUnavailable(), "outcome.isUnavailable()").isTrue();
		}
	}

	/**
	 * A prompt author reported conflicts held by the confirmed prompt system. Answers follow report order.
	 * <p>
	 * <b>Thread Safety:</b> This class is thread-safe.
	 *
	 * @param conflicts the conflicts, in report order
	 * @param resolutions the 1-based positions already selected, in conflict order
	 */
	record ConflictFound(List<PromptAuthorConflict> conflicts, List<Integer> resolutions) implements PendingDecision
	{
		/**
		 * Creates the decision.
		 *
		 * @param conflicts the ordered conflicts
		 * @param resolutions the selected 1-based resolution positions
		 * @throws NullPointerException if an argument or collection element is null
		 * @throws IllegalArgumentException if no conflicts exist, every conflict is answered, or an answer is out of range
		 */
		public ConflictFound
		{
			conflicts = List.copyOf(conflicts);
			resolutions = List.copyOf(resolutions);
			requireThat(conflicts, "conflicts").isNotEmpty();
			requireThat(resolutions.size(), "resolutions.size()").isLessThan(conflicts.size());
			for (int i = 0; i < resolutions.size(); ++i)
			{
				requireThat(resolutions.get(i), "resolution").isPositive().
					isLessThanOrEqualTo(conflicts.get(i).resolutions().size());
			}
		}

		/**
		 * Returns the first unanswered conflict.
		 *
		 * @return the conflict
		 */
		public PromptAuthorConflict current()
		{
			return conflicts.get(resolutions.size());
		}

		/**
		 * Adds the user's answer for the current conflict.
		 *
		 * @param resolution the 1-based position of its resolution
		 * @return all selected positions, including that answer
		 * @throws IllegalArgumentException if the position is out of range
		 */
		public List<Integer> choose(int resolution)
		{
			requireThat(resolution, "resolution").isPositive().isLessThanOrEqualTo(current().resolutions().size());
			List<Integer> chosen = new ArrayList<>(resolutions);
			chosen.add(resolution);
			return List.copyOf(chosen);
		}

		/**
		 * Builds revision feedback from each answered conflict's requirements, quotations and selected resolution.
		 *
		 * @param resolution the last conflict's 1-based resolution position
		 * @return the feedback for all conflicts
		 * @throws IllegalArgumentException if the position is out of range
		 * @throws IllegalStateException if more than one conflict remains unanswered
		 */
		public String feedback(int resolution)
		{
			List<Integer> chosen = choose(resolution);
			if (chosen.size() != conflicts.size())
				throw new IllegalStateException("More than one conflict still needs a resolution");
			StringBuilder feedback = new StringBuilder(256);
			for (int i = 0; i < chosen.size(); ++i)
			{
				PromptAuthorConflict conflict = conflicts.get(i);
				feedback.append("Requirements: ").append(String.join(", ", conflict.requirementIds())).append('\n');
				for (PromptAuthorConflict.Quotation quotation : conflict.quotations())
					feedback.append(PortablePaths.text(quotation.path())).append(": ").append(quotation.text()).append('\n');
				feedback.append("Resolution: ").append(conflict.resolutions().get(chosen.get(i) - 1)).append('\n');
			}
			return feedback.toString();
		}
	}

	/**
	 * A prompt author reported edits that its requirements need but that lie outside the editable files.
	 * <p>
	 * <b>Thread Safety:</b> This class is thread-safe.
	 *
	 * @param warnings the warnings, in report order
	 */
	record BlockedEdits(List<BlockedEdit> warnings) implements PendingDecision
	{
		/**
		 * Creates the decision.
		 *
		 * @param warnings the warnings, in report order
		 * @throws NullPointerException if {@code warnings} is null or contains null
		 * @throws IllegalArgumentException if {@code warnings} is empty
		 */
		public BlockedEdits
		{
			requireThat(warnings, "warnings").isNotEmpty();
			warnings = List.copyOf(warnings);
		}
	}

	/**
	 * A test revision found that it cannot proceed within the confirmed requirements.
	 * <p>
	 * <b>Thread Safety:</b> This class is thread-safe.
	 *
	 * @param test the identifier of the test that the revision examined
	 * @param reason why the revision cannot proceed
	 * @param reasons the test revision's explanation
	 * @param proposedChange the requirement change that the test revision proposes, or empty if it proposes none
	 */
	record TestRevisionBlocked(String test, Reason reason, String reasons, String proposedChange)
		implements PendingDecision
	{
		/**
		 * Creates the decision.
		 *
		 * @param test the identifier of the test that the revision examined
		 * @param reason why the revision cannot proceed
		 * @param reasons the test revision's explanation
		 * @param proposedChange the requirement change that the test revision proposes, or empty if it proposes none
		 * @throws NullPointerException if any argument is null
		 * @throws IllegalArgumentException if {@code test} or {@code reasons} are blank
		 */
		public TestRevisionBlocked
		{
			requireThat(test, "test").isNotBlank();
			requireThat(reason, "reason").isNotNull();
			requireThat(reasons, "reasons").isNotBlank();
			requireThat(proposedChange, "proposedChange").isNotNull();
		}

		/**
		 * Why a test revision cannot proceed.
		 */
		public enum Reason
		{
			/**
			 * No organic test can prove a claim of the confirmed requirements.
			 */
			UNPROVABLE,
			/**
			 * Correcting the test would change a confirmed requirement.
			 */
			REQUIREMENT_CHANGE
		}
	}
}
