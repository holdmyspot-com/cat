package com.holdmyspot.cat.common.optimizer.execution;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.contract.AssertionEvaluatorTierResolution;

import java.time.Instant;
import java.util.List;

/**
 * The assertion text that evaluator selection tuned for one pair of one harness: the model and effort that one
 * assertion evaluator tier resolved to.
 *
 * @param harness                  the name of the harness whose evaluator tier resolved to the pair
 * @param model                    the model of the pair
 * @param effort                   the reasoning effort of the pair
 * @param text                     the tuned assertion text
 * @param alteredTexts             the altered texts that the wording sensitivity check wrote for {@code text}, empty
 *                                 until the check has run
 * @param check                    what the wording sensitivity check decided for the entry's assertion tuning trials
 * @param firstRoundDisagreements  how many assertion tuning trials the pair disagreed with when its tuning first
 *                                 evaluated them, before any rewrite; it decides nothing
 * @param agreed                   {@code true} if the pair agreed with every assertion tuning trial that its tuning
 *                                 ended on
 * @param trialIds                 the identifiers of the assertion tuning trials that the entry was last tuned on
 * @param lastUse                  when a campaign last used the entry
 */
public record CacheEntry(String harness, String model, String effort, String text, List<String> alteredTexts,
	WordingSensitivityCheckResult check, int firstRoundDisagreements, boolean agreed, List<String> trialIds,
	Instant lastUse)
{
	/**
	 * Creates an entry.
	 *
	 * @param harness                 the name of the harness
	 * @param model                   the model of the pair
	 * @param effort                  the reasoning effort of the pair
	 * @param text                    the tuned assertion text
	 * @param alteredTexts            the altered texts
	 * @param check                   the wording sensitivity check result
	 * @param firstRoundDisagreements the number of disagreements in the first round
	 * @param agreed                  whether the pair agreed with every assertion tuning trial that its tuning ended on
	 * @param trialIds                the identifiers of the assertion tuning trials that the entry was last tuned on
	 * @param lastUse                 when a campaign last used the entry
	 * @throws NullPointerException     if an argument is null
	 * @throws IllegalArgumentException if a text is blank or {@code firstRoundDisagreements} is negative
	 */
	public CacheEntry
	{
		requireThat(harness, "harness").isNotBlank();
		requireThat(model, "model").isNotBlank();
		requireThat(effort, "effort").isNotBlank();
		requireThat(text, "text").isNotBlank();
		requireThat(alteredTexts, "alteredTexts").isNotNull();
		requireThat(check, "check").isNotNull();
		requireThat(firstRoundDisagreements, "firstRoundDisagreements").isNotNegative();
		requireThat(trialIds, "trialIds").isNotNull();
		requireThat(lastUse, "lastUse").isNotNull();
		alteredTexts = List.copyOf(alteredTexts);
		trialIds = List.copyOf(trialIds);
	}

	/**
	 * Indicates whether the entry is for the pair that an assertion evaluator tier of a harness resolved to.
	 *
	 * @param harnessName the harness's name
	 * @param tier        the tier's resolution
	 * @return {@code true} if the harness, the model and the effort are equal
	 * @throws NullPointerException if an argument is null
	 */
	public boolean isFor(String harnessName, AssertionEvaluatorTierResolution tier)
	{
		requireThat(harnessName, "harnessName").isNotNull();
		requireThat(tier, "tier").isNotNull();
		return harness.equals(harnessName) && model.equals(tier.model()) && effort.equals(tier.effort());
	}

	/**
	 * Returns this entry with another last use.
	 *
	 * @param instant when a campaign used the entry
	 * @return the entry
	 * @throws NullPointerException if {@code instant} is null
	 */
	public CacheEntry withLastUse(Instant instant)
	{
		return new CacheEntry(harness, model, effort, text, alteredTexts, check, firstRoundDisagreements, agreed,
			trialIds, instant);
	}

	/**
	 * Returns this entry with altered texts and the result of the wording sensitivity check on its assertion tuning
	 * trials.
	 *
	 * @param texts  the altered texts of the entry's text
	 * @param result the check's result
	 * @return the entry
	 * @throws NullPointerException if an argument is null
	 */
	public CacheEntry withWordingSensitivityCheck(List<String> texts, WordingSensitivityCheckResult result)
	{
		return new CacheEntry(harness, model, effort, text, texts, result, firstRoundDisagreements, agreed, trialIds,
			lastUse);
	}
}
