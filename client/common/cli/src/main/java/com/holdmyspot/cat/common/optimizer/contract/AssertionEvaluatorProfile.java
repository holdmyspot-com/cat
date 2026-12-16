package com.holdmyspot.cat.common.optimizer.contract;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.util.List;
import java.util.function.Function;

/**
 * The model, effort and instructions of the assertion evaluator that decides a test's assertions that no built-in tool
 * decides.
 * <p>
 * Built-in tools decide their assertions first. An actions assertion evaluator receives their results as evidence and
 * decides the assertions left to it.
 *
 * @param profile the role profile that the assertion evaluator session runs under
 * @param prompt the instructions that the assertion evaluator session receives
 * @param rubric what the assertion evaluator checks in a trial's text, file effects and tool effects
 * @param decisionRule how the assertion evaluator turns its findings into a pass or a failure
 * @param resultSchema the JSON schema, as JSON text, that an assertion evaluator result must satisfy
 * @param responsePrompt the instructions that a session evaluating {@link EvidenceScope#RESPONSE} assertions receives,
 *   or {@code null} for an assertion evaluator frozen before the scope existed, whose assertions are all
 *   {@link EvidenceScope#ACTIONS}
 * @param agent the assertion evaluator agent whose resolution {@code profile} holds, or {@code null} for an assertion
 *   evaluator that no agent resolved to. The contract does not store it: its identity is that of the evaluator
 *   settings, which record the agent
 */
public record AssertionEvaluatorProfile(TrialProfile profile, String prompt, String rubric, String decisionRule,
	String resultSchema, String responsePrompt, String agent)
{
	/**
	 * Creates an assertion evaluator profile.
	 *
	 * @param profile the role profile that the assertion evaluator session runs under
	 * @param prompt the instructions that the assertion evaluator session receives
	 * @param rubric what the assertion evaluator checks in a trial's text, file effects and tool effects
	 * @param decisionRule how the assertion evaluator turns its findings into a pass or a failure
	 * @param resultSchema the JSON schema, as JSON text, that an assertion evaluator result must satisfy
	 * @param responsePrompt the instructions that a session evaluating {@link EvidenceScope#RESPONSE} assertions
	 *   receives, or {@code null} for an assertion evaluator frozen before the scope existed
	 * @param agent the assertion evaluator agent whose resolution {@code profile} holds, or {@code null} for none
	 * @throws NullPointerException if any of the arguments other than {@code responsePrompt} and {@code agent} are null
	 * @throws IllegalArgumentException if {@code profile} does not name both a model and an effort, or any other
	 *   argument is blank
	 */
	public AssertionEvaluatorProfile
	{
		requireThat(profile, "profile").isNotNull();
		requireThat(profile.isComplete(), "profile.isComplete()").withContext(profile, "profile").isTrue();
		requireThat(prompt, "prompt").isNotBlank();
		requireThat(rubric, "rubric").isNotBlank();
		requireThat(decisionRule, "decisionRule").isNotBlank();
		requireThat(resultSchema, "resultSchema").isNotBlank();
		if (responsePrompt != null)
			requireThat(responsePrompt, "responsePrompt").isNotBlank();
		if (agent != null)
			requireThat(agent, "agent").isNotBlank();
	}

	/**
	 * Creates an assertion evaluator profile that no assertion evaluator agent resolved to.
	 *
	 * @param profile the role profile that the assertion evaluator session runs under
	 * @param prompt the instructions that the assertion evaluator session receives
	 * @param rubric what the assertion evaluator checks in a trial's text, file effects and tool effects
	 * @param decisionRule how the assertion evaluator turns its findings into a pass or a failure
	 * @param resultSchema the JSON schema, as JSON text, that an assertion evaluator result must satisfy
	 * @param responsePrompt the instructions that a session evaluating {@link EvidenceScope#RESPONSE} assertions
	 *   receives, or {@code null} for an assertion evaluator frozen before the scope existed
	 * @throws NullPointerException if any argument other than {@code responsePrompt} is null
	 * @throws IllegalArgumentException if {@code profile} does not name both a model and an effort, or any other
	 *   argument is blank
	 */
	public AssertionEvaluatorProfile(TrialProfile profile, String prompt, String rubric, String decisionRule,
		String resultSchema, String responsePrompt)
	{
		this(profile, prompt, rubric, decisionRule, resultSchema, responsePrompt, null);
	}

	/**
	 * Creates an assertion evaluator profile without a response prompt, as an assertion evaluator frozen before the scope
	 * existed has.
	 *
	 * @param profile the role profile that the assertion evaluator session runs under
	 * @param prompt the instructions that the assertion evaluator session receives
	 * @param rubric what the assertion evaluator checks in a trial's text, file effects and tool effects
	 * @param decisionRule how the assertion evaluator turns its findings into a pass or a failure
	 * @param resultSchema the JSON schema, as JSON text, that an assertion evaluator result must satisfy
	 * @throws NullPointerException if any argument is null
	 * @throws IllegalArgumentException if {@code profile} does not name both a model and an effort, or any other
	 *   argument is blank
	 */
	public AssertionEvaluatorProfile(TrialProfile profile, String prompt, String rubric, String decisionRule,
		String resultSchema)
	{
		this(profile, prompt, rubric, decisionRule, resultSchema, null);
	}

	/**
	 * Returns the instructions of a session that evaluates assertions of one scope.
	 *
	 * @param scope the scope of the session's assertions
	 * @return the response prompt for {@link EvidenceScope#RESPONSE}, otherwise the prompt
	 * @throws NullPointerException if {@code scope} is null
	 * @throws IllegalStateException if {@code scope} is {@link EvidenceScope#RESPONSE} and the assertion evaluator has
	 *   no response prompt
	 */
	public String prompt(EvidenceScope scope)
	{
		requireThat(scope, "scope").isNotNull();
		return switch (scope)
		{
			case ACTIONS -> prompt;
			case RESPONSE ->
			{
				if (responsePrompt == null)
					throw new IllegalStateException("The assertion evaluator was frozen without a response prompt");
				yield responsePrompt;
			}
		};
	}

	/**
	 * Returns the rubric that a session receives which decides some assertions: the shared rubric, then the rubric of
	 * each of those assertions that has one, after its identifier.
	 *
	 * @param decided the assertions that the session decides, in order
	 * @return the rubric of the session
	 * @throws NullPointerException if {@code decided} is null or holds null
	 */
	public String rubric(List<Assertion> decided)
	{
		return withOwnText(rubric, decided, Assertion::rubric);
	}

	/**
	 * Returns the decision rule that a session receives which decides some assertions: the shared decision rule, then
	 * the decision rule of each of those assertions that has one, after its identifier.
	 *
	 * @param decided the assertions that the session decides, in order
	 * @return the decision rule of the session
	 * @throws NullPointerException if {@code decided} is null or holds null
	 */
	public String decisionRule(List<Assertion> decided)
	{
		return withOwnText(decisionRule, decided, Assertion::decisionRule);
	}

	/**
	 * Appends the text that each assertion states for itself to the shared text.
	 *
	 * @param shared  the text that applies to every assertion
	 * @param decided the assertions, in order
	 * @param own     returns an assertion's own text, or {@code null} if it has none
	 * @return {@code shared} if no assertion has its own text, otherwise {@code shared} followed by each own text after
	 *   the identifier of its assertion
	 * @throws NullPointerException if {@code decided} is null or holds null
	 */
	private static String withOwnText(String shared, List<Assertion> decided, Function<Assertion, String> own)
	{
		requireThat(decided, "decided").isNotNull();
		StringBuilder text = new StringBuilder(shared);
		for (Assertion assertion : decided)
		{
			String ownText = own.apply(assertion);
			if (ownText != null)
				text.append("\n\nFor `").append(assertion.id()).append("`: ").append(ownText);
		}
		return text.toString();
	}

	/**
	 * Returns the assertion evaluator's instructions under another role profile, which no assertion evaluator agent
	 * resolved to.
	 *
	 * @param other the role profile that the assertion evaluator session runs under
	 * @return the assertion evaluator
	 * @throws NullPointerException if {@code other} is null
	 * @throws IllegalArgumentException if {@code other} does not name both a model and an effort
	 */
	public AssertionEvaluatorProfile withProfile(TrialProfile other)
	{
		return new AssertionEvaluatorProfile(other, prompt, rubric, decisionRule, resultSchema, responsePrompt, null);
	}

	/**
	 * Returns the assertion evaluator's instructions under the model and effort that an assertion evaluator agent
	 * resolved to, which the result names.
	 *
	 * @param resolution the resolution of the assertion evaluator agent that evaluates
	 * @return the assertion evaluator
	 * @throws NullPointerException if {@code resolution} is null
	 */
	public AssertionEvaluatorProfile withResolution(AssertionEvaluatorTierResolution resolution)
	{
		requireThat(resolution, "resolution").isNotNull();
		return new AssertionEvaluatorProfile(resolution.profile(), prompt, rubric, decisionRule, resultSchema,
			responsePrompt, resolution.agent());
	}
}
