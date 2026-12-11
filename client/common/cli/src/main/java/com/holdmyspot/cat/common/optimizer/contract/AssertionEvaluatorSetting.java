package com.holdmyspot.cat.common.optimizer.contract;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.campaign.Harness;

/**
 * The certified assertion evaluator of one evaluated assertion in one harness, recorded in the contract.
 * <p>
 * The setting records the evaluator agent with the model and effort that the agent resolved to when the evaluator
 * setting was recorded, so that a later change to the agent's definition does not alter which evaluator decided the
 * recorded verdicts. A tier that passed evaluator selection also records the assertion text that it was tuned to, which
 * it reads in place of the text that the user wrote. The contract identity covers every setting.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 *
 * @param harness the harness whose evaluator the setting names
 * @param testId the identifier of the prompt test that holds the assertion
 * @param assertionId the identifier of the assertion within its test
 * @param resolution the evaluator agent and the model and effort that it resolved to
 * @param reason why this evaluator was chosen when it is not the result of evaluator selection, which is the reason
 *   that evaluator selection ended at the xhigh tier, or {@code null} if there is none
 * @param tunedText the assertion text that the certified evaluator was tuned to and reads, or {@code null} if the
 *   evaluator reads the text that the user wrote, which is the case for every setting that has a {@code reason}
 * @param evidence what evaluator selection did before it certified the tier: the rewrites, the validation attempts, N,
 *   the faulty and replaced trials and whether the weaker cross-check ran, or {@code null} when the setting has no
 *   tuned text
 * @param noTierTried {@code true} if evaluator selection tried no tier below the xhigh tier, because the harness
 *   defined no assertion evaluator agent cheaper than the xhigh-tier agent when the setting was recorded. A later
 *   change to the harness's agents does not change it. It is {@code false} for a setting that an earlier version
 *   stored, which does not record it
 */
public record AssertionEvaluatorSetting(Harness harness, String testId, String assertionId,
	AssertionEvaluatorTierResolution resolution, String reason, String tunedText, SelectionEvidence evidence,
	boolean noTierTried)
{
	/**
	 * The number of trials of assertion certification on which a cheaper evaluator matched its expected verdict.
	 */
	public static final int ASSERTION_CERTIFICATION_SIZE = 59;

	/**
	 * Creates a setting whose evaluator reads the text that the user wrote.
	 *
	 * @param harness the harness whose evaluator the setting names
	 * @param testId the identifier of the prompt test that holds the assertion
	 * @param assertionId the identifier of the assertion within its test
	 * @param resolution the evaluator agent and the model and effort that it resolved to
	 * @param reason why this evaluator was chosen when it is not the result of evaluator selection, or {@code null}
	 *   if there is none
	 * @throws NullPointerException if {@code harness}, {@code testId}, {@code assertionId} or {@code resolution} are
	 *   null
	 * @throws IllegalArgumentException if {@code testId}, {@code assertionId} or a non-null {@code reason} is blank
	 */
	public AssertionEvaluatorSetting(Harness harness, String testId, String assertionId,
		AssertionEvaluatorTierResolution resolution, String reason)
	{
		this(harness, testId, assertionId, resolution, reason, null);
	}

	/**
	 * Creates a setting that has no evidence of the selection.
	 *
	 * @param harness the harness whose evaluator the setting names
	 * @param testId the identifier of the prompt test that holds the assertion
	 * @param assertionId the identifier of the assertion within its test
	 * @param resolution the evaluator agent and the model and effort that it resolved to
	 * @param reason why this evaluator was chosen when it is not the result of evaluator selection, or {@code null}
	 *   if there is none
	 * @param tunedText the assertion text that the certified evaluator reads, or {@code null} if the evaluator reads the
	 *   text that the user wrote
	 * @throws NullPointerException if {@code harness}, {@code testId}, {@code assertionId} or {@code resolution} are
	 *   null
	 * @throws IllegalArgumentException if {@code testId}, {@code assertionId}, a non-null {@code reason} or a non-null
	 *   {@code tunedText} is blank, or both {@code reason} and {@code tunedText} are present
	 */
	public AssertionEvaluatorSetting(Harness harness, String testId, String assertionId,
		AssertionEvaluatorTierResolution resolution, String reason, String tunedText)
	{
		this(harness, testId, assertionId, resolution, reason, tunedText, null);
	}

	/**
	 * Creates a setting that records that evaluator selection tried a tier below the xhigh tier, or has no record of
	 * whether it did.
	 *
	 * @param harness the harness whose evaluator the setting names
	 * @param testId the identifier of the prompt test that holds the assertion
	 * @param assertionId the identifier of the assertion within its test
	 * @param resolution the evaluator agent and the model and effort that it resolved to
	 * @param reason why this evaluator was chosen when it is not the result of evaluator selection, or {@code null}
	 *   if there is none
	 * @param tunedText the assertion text that the certified evaluator reads, or {@code null} if the evaluator reads the
	 *   text that the user wrote
	 * @param evidence what evaluator selection did before it certified the tier, or {@code null}
	 * @throws NullPointerException if {@code harness}, {@code testId}, {@code assertionId} or {@code resolution} are
	 *   null
	 * @throws IllegalArgumentException if {@code testId}, {@code assertionId}, a non-null {@code reason} or a non-null
	 *   {@code tunedText} is blank, both {@code reason} and {@code tunedText} are present, or {@code evidence} is given
	 *   without {@code tunedText}
	 */
	public AssertionEvaluatorSetting(Harness harness, String testId, String assertionId,
		AssertionEvaluatorTierResolution resolution, String reason, String tunedText, SelectionEvidence evidence)
	{
		this(harness, testId, assertionId, resolution, reason, tunedText, evidence, false);
	}

	/**
	 * Creates a setting.
	 *
	 * @param harness the harness whose evaluator the setting names
	 * @param testId the identifier of the prompt test that holds the assertion
	 * @param assertionId the identifier of the assertion within its test
	 * @param resolution the evaluator agent and the model and effort that it resolved to
	 * @param reason why this evaluator was chosen when it is not the result of evaluator selection, or {@code null}
	 *   if there is none
	 * @param tunedText the assertion text that the certified evaluator reads, or {@code null} if the evaluator reads the
	 *   text that the user wrote
	 * @param evidence what evaluator selection did before it certified the tier, or {@code null}
	 * @param noTierTried {@code true} if evaluator selection tried no tier below the xhigh tier
	 * @throws NullPointerException if {@code harness}, {@code testId}, {@code assertionId} or {@code resolution} are
	 *   null
	 * @throws IllegalArgumentException if {@code testId}, {@code assertionId}, a non-null {@code reason} or a non-null
	 *   {@code tunedText} is blank, both {@code reason} and {@code tunedText} are present, {@code evidence} is given
	 *   without {@code tunedText}, or {@code noTierTried} is {@code true} and the setting has no {@code reason}
	 */
	public AssertionEvaluatorSetting
	{
		requireThat(harness, "harness").isNotNull();
		requireThat(testId, "testId").isNotBlank();
		requireThat(assertionId, "assertionId").isNotBlank();
		requireThat(resolution, "resolution").isNotNull();
		if (reason != null)
			requireThat(reason, "reason").isNotBlank();
		if (tunedText != null)
		{
			requireThat(tunedText, "tunedText").isNotBlank();
			requireThat(reason, "reason").withContext(tunedText, "tunedText").isNull();
		}
		else if (evidence != null)
			throw new IllegalArgumentException("A setting that has no tuned text has no selection evidence");
		if (noTierTried)
			requireThat(reason, "reason").withContext(noTierTried, "noTierTried").isNotNull();
	}
}
