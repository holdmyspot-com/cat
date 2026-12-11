package com.holdmyspot.cat.common.optimizer.proposal;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.campaign.Harness;
import com.holdmyspot.cat.common.optimizer.contract.AssertionEvaluatorSetting;
import com.holdmyspot.cat.common.optimizer.contract.AssertionEvaluatorTierResolution;
import com.holdmyspot.cat.common.optimizer.contract.SelectionEvidence;
import com.holdmyspot.cat.common.optimizer.execution.EvaluatorSelectionResult.CacheUse;
import com.holdmyspot.cat.common.optimizer.execution.EvaluatorSelectionResult.Change;
import com.holdmyspot.cat.common.optimizer.execution.EvaluatorSelectionResult.HarnessSelection;
import com.holdmyspot.cat.common.optimizer.execution.EvaluatorSelectionResult.Rewrite;
import com.holdmyspot.cat.common.optimizer.port.AssertionEvaluatorTiers;

import java.util.ArrayList;
import java.util.List;

/**
 * What evaluator selection decided for one evaluated assertion of one harness, kept so that a later proposal shows
 * it and a later campaign reuses it while it is valid.
 * <p>
 * An evaluator setting of the contract holds the evaluator and the reason, and the text of a tier that was certified.
 * The text that the evaluator reads is also kept here.
 * <p>
 * <b>Thread Safety:</b> This class is immutable and thread-safe.
 *
 * @param harness             the harness whose evaluator the selection decided
 * @param testId              the identifier of the assertion's test
 * @param assertionId         the identifier of the assertion
 * @param identity            the identity of the assertion when the selection ran, which a change to the assertion's
 *                            wording, requirement or evidence scope changes
 * @param originalText        the assertion's text as the user wrote it
 * @param resolution          the certified evaluator, or the xhigh-tier evaluator when no earlier tier was certified
 * @param reason              why the xhigh-tier evaluator was chosen, or {@code null} when a tier was certified
 * @param tunedText           the text that the evaluator reads
 * @param rewrites            each rewrite of the text that the harness's tiers made, in order
 * @param changes             each settlement that the contract author made, in order
 * @param cacheUses           the tuned-assertion cache entry of each tier that the harness tried, in order
 * @param pilotDisagreements  the pilot trials on which the two cheapest verdicts differed
 * @param validation          what validation on trials of assertion certification decided: N, whether the weaker check
 *                            ran, and each attempt with its mismatches, faulty trials and replacements
 * @param noTierTried         {@code true} if no tier below the xhigh tier was tried, because the harness defined no
 *                            assertion evaluator agent cheaper than the xhigh-tier agent when the selection ran
 */
public record RecordedSelection(Harness harness, String testId, String assertionId, String identity,
	String originalText, AssertionEvaluatorTierResolution resolution, String reason, String tunedText,
	List<Rewrite> rewrites, List<Change> changes, List<CacheUse> cacheUses,
	List<PilotDisagreement> pilotDisagreements, RecordedValidation validation, boolean noTierTried)
{
	/**
	 * The prefix that every assertion evaluator tier's agent name shares.
	 */
	private static final String AGENT_PREFIX = "assertion-evaluator-";

	/**
	 * Creates a recorded selection of a harness that reached no validation.
	 *
	 * @param harness            the harness
	 * @param testId             the test's identifier
	 * @param assertionId        the assertion's identifier
	 * @param identity           the assertion's identity
	 * @param originalText       the assertion's text as the user wrote it
	 * @param resolution         the evaluator
	 * @param reason             why the xhigh-tier evaluator was chosen, or {@code null}
	 * @param tunedText          the text that the evaluator reads
	 * @param rewrites           the rewrites
	 * @param changes            the settlements
	 * @param cacheUses          the cache entries that the harness used
	 * @param pilotDisagreements the pilot trials on which the two cheapest verdicts differed
	 * @throws NullPointerException     if an argument other than {@code reason} is null
	 * @throws IllegalArgumentException if a text is blank
	 */
	public RecordedSelection(Harness harness, String testId, String assertionId, String identity,
		String originalText, AssertionEvaluatorTierResolution resolution, String reason, String tunedText,
		List<Rewrite> rewrites, List<Change> changes, List<CacheUse> cacheUses,
		List<PilotDisagreement> pilotDisagreements)
	{
		this(harness, testId, assertionId, identity, originalText, resolution, reason, tunedText, rewrites, changes,
			cacheUses, pilotDisagreements, RecordedValidation.NONE);
	}

	/**
	 * Creates a recorded selection that tried a tier below the xhigh tier, or has no record of whether it did.
	 *
	 * @param harness            the harness
	 * @param testId             the test's identifier
	 * @param assertionId        the assertion's identifier
	 * @param identity           the assertion's identity
	 * @param originalText       the assertion's text as the user wrote it
	 * @param resolution         the evaluator
	 * @param reason             why the xhigh-tier evaluator was chosen, or {@code null}
	 * @param tunedText          the text that the evaluator reads
	 * @param rewrites           the rewrites
	 * @param changes            the settlements
	 * @param cacheUses          the cache entries that the harness used
	 * @param pilotDisagreements the pilot trials on which the two cheapest verdicts differed
	 * @param validation         what validation decided
	 * @throws NullPointerException     if an argument other than {@code reason} is null
	 * @throws IllegalArgumentException if a text is blank
	 */
	public RecordedSelection(Harness harness, String testId, String assertionId, String identity,
		String originalText, AssertionEvaluatorTierResolution resolution, String reason, String tunedText,
		List<Rewrite> rewrites, List<Change> changes, List<CacheUse> cacheUses,
		List<PilotDisagreement> pilotDisagreements, RecordedValidation validation)
	{
		this(harness, testId, assertionId, identity, originalText, resolution, reason, tunedText, rewrites, changes,
			cacheUses, pilotDisagreements, validation, false);
	}

	/**
	 * Creates a recorded selection.
	 *
	 * @param harness            the harness
	 * @param testId             the test's identifier
	 * @param assertionId        the assertion's identifier
	 * @param identity           the assertion's identity
	 * @param originalText       the assertion's text as the user wrote it
	 * @param resolution         the evaluator
	 * @param reason             why the xhigh-tier evaluator was chosen, or {@code null}
	 * @param tunedText          the text that the evaluator reads
	 * @param rewrites           the rewrites
	 * @param changes            the settlements
	 * @param cacheUses          the cache entries that the harness used
	 * @param pilotDisagreements the pilot trials on which the two cheapest verdicts differed
	 * @param validation         what validation decided
	 * @param noTierTried        {@code true} if no tier below the xhigh tier was tried
	 * @throws NullPointerException     if an argument other than {@code reason} is null
	 * @throws IllegalArgumentException if a text is blank, or {@code noTierTried} is {@code true} and {@code reason} is
	 *                                  null
	 */
	public RecordedSelection
	{
		requireThat(harness, "harness").isNotNull();
		requireThat(testId, "testId").isNotBlank();
		requireThat(assertionId, "assertionId").isNotBlank();
		requireThat(identity, "identity").isNotBlank();
		requireThat(originalText, "originalText").isNotBlank();
		requireThat(resolution, "resolution").isNotNull();
		if (reason != null)
			requireThat(reason, "reason").isNotBlank();
		requireThat(tunedText, "tunedText").isNotBlank();
		rewrites = List.copyOf(rewrites);
		changes = List.copyOf(changes);
		cacheUses = List.copyOf(cacheUses);
		pilotDisagreements = List.copyOf(pilotDisagreements);
		requireThat(validation, "validation").isNotNull();
		if (noTierTried)
			requireThat(reason, "reason").withContext(noTierTried, "noTierTried").isNotNull();
	}

	/**
	 * Records what evaluator selection decided for one harness.
	 *
	 * @param testId             the test's identifier
	 * @param assertionId        the assertion's identifier
	 * @param identity           the assertion's identity
	 * @param originalText       the assertion's text as the user wrote it
	 * @param selection          the harness's selection
	 * @param pilotDisagreements the pilot trials on which the two cheapest verdicts differed
	 * @return the record
	 * @throws NullPointerException     if an argument is null
	 * @throws IllegalArgumentException if the selection names an unknown harness
	 */
	public static RecordedSelection of(String testId, String assertionId, String identity, String originalText,
		HarnessSelection selection, List<PilotDisagreement> pilotDisagreements)
	{
		requireThat(selection, "selection").isNotNull();
		Harness harness = Harness.fromCommandName(selection.harness()).orElseThrow(() ->
			new IllegalArgumentException("Unknown harness '" + selection.harness() + "'"));
		return new RecordedSelection(harness, testId, assertionId, identity, originalText, selection.evaluator(),
			selection.reason(), selection.assertionText(), selection.rewrites(), selection.changes(),
			selection.cacheUses(), pilotDisagreements, RecordedValidation.of(selection.validation()));
	}

	/**
	 * Returns the evaluator setting that the contract records for this selection.
	 *
	 * @return the setting
	 */
	public AssertionEvaluatorSetting setting()
	{
		if (reason != null)
			return new AssertionEvaluatorSetting(harness, testId, assertionId, resolution, reason, null, null,
				noTierTried);
		List<SelectionEvidence.ReplacedTrial> replaced = new ArrayList<>();
		for (RecordedValidation.Attempt attempt : validation.attempts())
		{
			for (RecordedValidation.Mismatch mismatch : attempt.mismatches())
			{
				if (mismatch.faulty())
					replaced.add(new SelectionEvidence.ReplacedTrial(mismatch.trialId(), mismatch.replacementId()));
			}
		}
		SelectionEvidence evidence = new SelectionEvidence(rewrites.size(), validation.attempts().size(),
			validation.trialCount(), validation.weakerCheck(), replaced);
		return new AssertionEvaluatorSetting(harness, testId, assertionId, resolution, null, tunedText, evidence);
	}

	/**
	 * Indicates whether the evaluator is the xhigh-tier evaluator, which decides the assertion when no earlier tier was
	 * certified.
	 *
	 * @return {@code true} for the xhigh tier
	 */
	public boolean isXhigh()
	{
		return resolution.agent().equals(AssertionEvaluatorTiers.XHIGH_AGENT);
	}

	/**
	 * Returns this selection with the pilot trials on which the two cheapest verdicts differed.
	 *
	 * @param disagreements the pilot trials, which replace the earlier ones
	 * @return the selection
	 * @throws NullPointerException if {@code disagreements} is null
	 */
	public RecordedSelection withPilotDisagreements(List<PilotDisagreement> disagreements)
	{
		requireThat(disagreements, "disagreements").isNotNull();
		return new RecordedSelection(harness, testId, assertionId, identity, originalText, resolution, reason,
			tunedText, rewrites, changes, cacheUses, disagreements, validation, noTierTried);
	}

	/**
	 * Returns the name of the evaluator's tier.
	 *
	 * @return the tier, such as {@code low}
	 */
	public String tier()
	{
		return tierOf(resolution);
	}

	/**
	 * Returns the name of a resolution's tier.
	 *
	 * @param resolution the resolution
	 * @return the tier, such as {@code low}
	 * @throws NullPointerException if {@code resolution} is null
	 */
	public static String tierOf(AssertionEvaluatorTierResolution resolution)
	{
		requireThat(resolution, "resolution").isNotNull();
		String agent = resolution.agent();
		if (agent.startsWith(AGENT_PREFIX))
			return agent.substring(AGENT_PREFIX.length());
		return agent;
	}
}
