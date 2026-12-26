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
 * @param evaluatorVersion         the version of the harness's assertion evaluator when the entry was tuned
 * @param storyForm                the form in which the harness expanded the stories of the tuning trials when the
 *                                 entry was tuned
 */
public record CacheEntry(String harness, String model, String effort, String text, List<String> alteredTexts,
	WordingSensitivityCheckResult check, int firstRoundDisagreements, boolean agreed, List<String> trialIds,
	Instant lastUse, int evaluatorVersion, String storyForm)
{
	/**
	 * The evaluator version of an entry that an earlier release of CAT wrote, which recorded none. Such an entry agrees
	 * with every harness's evaluator version and story form, and the first campaign that uses it records the harness's
	 * own.
	 */
	public static final int UNRECORDED_VERSION = 0;
	/**
	 * The story form of an entry that an earlier release of CAT wrote, which recorded none.
	 */
	public static final String UNRECORDED_FORM = "unrecorded";

	/**
	 * What a cache holds at most one entry for: one pair of one harness.
	 *
	 * @param harness the harness's name
	 * @param model   the model of the pair
	 * @param effort  the reasoning effort of the pair
	 */
	public record Pair(String harness, String model, String effort)
	{
		/**
		 * Creates a pair.
		 *
		 * @param harness the harness's name
		 * @param model   the model of the pair
		 * @param effort  the reasoning effort of the pair
		 * @throws NullPointerException     if an argument is null
		 * @throws IllegalArgumentException if an argument is blank
		 */
		public Pair
		{
			requireThat(harness, "harness").isNotBlank();
			requireThat(model, "model").isNotBlank();
			requireThat(effort, "effort").isNotBlank();
		}
	}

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
	 * @param evaluatorVersion        the version of the harness's assertion evaluator when the entry was tuned
	 * @param storyForm               the form in which the harness expanded the tuning trials' stories when the entry
	 *                                was tuned
	 * @throws NullPointerException     if an argument is null
	 * @throws IllegalArgumentException if a text is blank, {@code firstRoundDisagreements} is negative or
	 *                                  {@code evaluatorVersion} is negative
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
		requireThat(evaluatorVersion, "evaluatorVersion").isNotNegative();
		requireThat(storyForm, "storyForm").isNotBlank();
		alteredTexts = List.copyOf(alteredTexts);
		trialIds = List.copyOf(trialIds);
	}

	/**
	 * Returns the pair that the entry is for.
	 *
	 * @return the pair
	 */
	public Pair pair()
	{
		return new Pair(harness, model, effort);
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
			trialIds, instant, evaluatorVersion, storyForm);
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
			lastUse, evaluatorVersion, storyForm);
	}

	/**
	 * Indicates whether the entry was tuned under the evaluator version and story form that a harness has now.
	 *
	 * @param version the harness's evaluator version
	 * @param form    the harness's story form
	 * @return {@code true} if both are equal
	 * @throws NullPointerException if {@code form} is null
	 */
	public boolean agreesWith(int version, String form)
	{
		requireThat(form, "form").isNotNull();
		return evaluatorVersion == UNRECORDED_VERSION || evaluatorVersion == version && storyForm.equals(form);
	}

	/**
	 * Returns this entry as tuned under another evaluator version and story form.
	 *
	 * @param version the harness's evaluator version
	 * @param form    the harness's story form
	 * @return the entry
	 * @throws NullPointerException     if {@code form} is null
	 * @throws IllegalArgumentException if {@code version} is negative or {@code form} is blank
	 */
	public CacheEntry withIdentity(int version, String form)
	{
		return new CacheEntry(harness, model, effort, text, alteredTexts, check, firstRoundDisagreements, agreed,
			trialIds, lastUse, version, form);
	}
}
