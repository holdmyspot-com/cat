package com.holdmyspot.cat.common.optimizer.contract;

import com.holdmyspot.cat.common.Identifier;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.util.Map;
import java.util.Optional;

/**
 * One assertion of a scenario: a statement that a compliant trial satisfies.
 *
 * @param id            the identifier that is unique within the scenario
 * @param kind          whether the assertion requires the prompt's effect or guards against a harm
 * @param tool          the built-in tool and its arguments that decide the assertion, or {@code null} if the evaluator
 *                      decides it
 * @param onToolFailure what a failure of {@code tool} means; {@link OnToolFailure#FAIL} when {@code tool} is
 *                      {@code null}
 * @param statement     what the assertion requires
 * @param evaluatorReason   why no built-in tool decides it, or {@code null} for a legacy assertion or one with a tool
 * @param evidenceScope what the evaluator of the assertion reads, or {@code null} if the assertion declares none: a
 *                      mechanical assertion, or an evaluated one of a contract that predates the declaration, which the
 *                      evaluator decides as {@link EvidenceScope#ACTIONS}
 * @param rubric        the criteria that the evaluator applies to this assertion alone, which the contract states
 *                      beside the assertion's requirement, or {@code null} if the contract gives none: a mechanical
 *                      assertion, an assertion read from its scenario, or an evaluated one of a contract whose
 *                      evaluator rubric covers every assertion
 * @param decisionRule  when the evaluator passes and fails this assertion alone, beyond the evaluator's decision rule,
 *                      or {@code null} if the contract gives none
 */
public record Assertion(String id, AssertionKind kind, String tool, OnToolFailure onToolFailure, String statement,
	String evaluatorReason, EvidenceScope evidenceScope, String rubric, String decisionRule)
{
	/**
	 * Creates an assertion.
	 *
	 * @param id            the identifier that is unique within the scenario
	 * @param kind          whether the assertion requires the prompt's effect or guards against a harm
	 * @param tool          the built-in tool and its arguments that decide the assertion, or {@code null} if the
	 *                      evaluator decides it
	 * @param onToolFailure what a failure of {@code tool} means; {@link OnToolFailure#FAIL} when {@code tool} is
	 *                      {@code null}
	 * @param statement     what the assertion requires
	 * @param evaluatorReason   why no built-in tool decides it, or {@code null} for a legacy assertion or one with a tool
	 * @param evidenceScope what the evaluator of the assertion reads, or {@code null} if the assertion declares none
	 * @param rubric        the criteria that the evaluator applies to this assertion alone, or {@code null} if the
	 *                      contract gives none
	 * @param decisionRule  when the evaluator passes and fails this assertion alone, beyond the evaluator's decision
	 *                      rule, or {@code null} if the contract gives none
	 * @throws NullPointerException     if {@code id}, {@code kind}, {@code onToolFailure} or {@code statement} are
	 *                                  null
	 * @throws IllegalArgumentException if {@code id} is not lowercase words joined by underscores, {@code tool} does
	 *                                  not name a built-in tool with arguments that suit it, {@code onToolFailure} is
	 *                                  {@link OnToolFailure#EVALUATOR} without a {@code tool}, {@code statement},
	 *                                  {@code rubric} or {@code decisionRule} is blank, a mechanical assertion has an
	 *                                  evaluator reason, an evidence scope, a rubric or a decision rule, or the scope is
	 *                                  {@link EvidenceScope#RESPONSE} for a tool that examines more than the replies
	 */
	public Assertion
	{
		requireThat(id, "id").matches(Identifier.SNAKE_CASE);
		requireThat(kind, "kind").isNotNull();
		requireThat(onToolFailure, "onToolFailure").isNotNull();
		if (tool != null)
			BuiltInTool.parse(tool);
		else if (onToolFailure == OnToolFailure.EVALUATOR)
		{
			throw new IllegalArgumentException("The assertion '" + id + "' leaves a tool failure to the evaluator but has " +
				"no tool");
		}
		requireThat(statement, "statement").isNotBlank();
		boolean decidedByTool = tool != null && onToolFailure != OnToolFailure.EVALUATOR;
		if (decidedByTool && evaluatorReason != null)
			throw new IllegalArgumentException("The assertion '" + id + "' has a tool and needs no evaluator reason");
		if (rubric != null)
			requireThat(rubric, "rubric").isNotBlank();
		if (decisionRule != null)
			requireThat(decisionRule, "decisionRule").isNotBlank();
		if (decidedByTool && (rubric != null || decisionRule != null))
		{
			throw new IllegalArgumentException("The assertion '" + id + "' is decided by its tool, so no evaluator " +
				"applies a rubric or a decision rule to it");
		}
		if (evidenceScope != null)
		{
			if (decidedByTool)
			{
				throw new IllegalArgumentException("The assertion '" + id + "' is decided by its tool, so no evaluator " +
					"reads evidence for it and it has no evidence scope");
			}
			if (evidenceScope == EvidenceScope.RESPONSE && tool != null &&
				!BuiltInTool.parse(tool).examinesOnlyReplies())
			{
				throw new IllegalArgumentException("The assertion '" + id + "' has the evidence scope response, but " +
					"its tool examines more than the replies");
			}
		}
	}

	/**
	 * Creates an assertion for which the contract states no rubric or decision rule of its own.
	 *
	 * @param id the assertion's identifier
	 * @param kind whether it requires an effect or guards against a harm
	 * @param tool the built-in tool, or {@code null} when the evaluator decides it
	 * @param onToolFailure what a tool failure means
	 * @param statement what the assertion requires
	 * @param evaluatorReason why no built-in tool decides it, or {@code null} for a legacy assertion or one with a tool
	 * @param evidenceScope what the evaluator of the assertion reads, or {@code null} if the assertion declares none
	 */
	public Assertion(String id, AssertionKind kind, String tool, OnToolFailure onToolFailure, String statement,
		String evaluatorReason, EvidenceScope evidenceScope)
	{
		this(id, kind, tool, onToolFailure, statement, evaluatorReason, evidenceScope, null, null);
	}

	/**
	 * Creates an assertion without an evidence scope.
	 *
	 * @param id the assertion's identifier
	 * @param kind whether it requires an effect or guards against a harm
	 * @param tool the built-in tool, or {@code null} when the evaluator decides it
	 * @param onToolFailure what a tool failure means
	 * @param statement what the assertion requires
	 * @param evaluatorReason why no built-in tool decides it, or {@code null} for a legacy assertion or one with a tool
	 */
	public Assertion(String id, AssertionKind kind, String tool, OnToolFailure onToolFailure, String statement,
		String evaluatorReason)
	{
		this(id, kind, tool, onToolFailure, statement, evaluatorReason, null);
	}

	/**
	 * Creates an assertion without an evaluator reason.
	 *
	 * @param id the assertion's identifier
	 * @param kind whether it requires an effect or guards against a harm
	 * @param tool the built-in tool, or {@code null} when the evaluator decides it
	 * @param onToolFailure what a tool failure means
	 * @param statement what the assertion requires
	 */
	public Assertion(String id, AssertionKind kind, String tool, OnToolFailure onToolFailure, String statement)
	{
		this(id, kind, tool, onToolFailure, statement, null);
	}

	/**
	 * Creates an assertion whose built-in tool, if any, fails the trial when it fails.
	 *
	 * @param id        the identifier that is unique within the scenario
	 * @param kind      whether the assertion requires the prompt's effect or guards against a harm
	 * @param tool      the built-in tool and its arguments that decide the assertion, or {@code null} if the evaluator
	 *                  decides it
	 * @param statement what the assertion requires
	 * @throws NullPointerException     if {@code id}, {@code kind} or {@code statement} are null
	 * @throws IllegalArgumentException if {@code id} is not lowercase words joined by underscores, {@code tool} does
	 *                                  not name a built-in tool with arguments that suit it, or {@code statement} is
	 *                                  blank
	 */
	public Assertion(String id, AssertionKind kind, String tool, String statement)
	{
		this(id, kind, tool, OnToolFailure.FAIL, statement);
	}

	/**
	 * Returns the built-in tool that decides the assertion.
	 *
	 * @return the tool, or empty if the evaluator decides the assertion
	 */
	public Optional<BuiltInTool> builtInTool()
	{
		if (tool == null)
			return Optional.empty();
		return Optional.of(BuiltInTool.parse(tool));
	}

	/**
	 * Returns this assertion with another statement, such as the text that its certified evaluator was tuned to.
	 *
	 * @param other what the assertion requires
	 * @return the assertion with {@code other} as its statement and every other value unchanged
	 * @throws NullPointerException     if {@code other} is null
	 * @throws IllegalArgumentException if {@code other} is blank
	 */
	public Assertion withStatement(String other)
	{
		return new Assertion(id, kind, tool, onToolFailure, other, evaluatorReason, evidenceScope, rubric, decisionRule);
	}

	/**
	 * Returns this assertion as its scenario states it: without the rubric and the decision rule that only the
	 * contract holds.
	 *
	 * @return the assertion without its own rubric and decision rule, and every other value unchanged
	 */
	public Assertion withoutCriteria()
	{
		if (rubric == null && decisionRule == null)
			return this;
		return new Assertion(id, kind, tool, onToolFailure, statement, evaluatorReason, evidenceScope);
	}

	/**
	 * Returns the statement with each placeholder replaced by a test case's text.
	 *
	 * @param textByName the text of each placeholder, by name
	 * @return the statement for that test case
	 * @throws NullPointerException if {@code textByName} is null
	 */
	public String statement(Map<String, String> textByName)
	{
		requireThat(textByName, "textByName").isNotNull();
		return Placeholders.fillScenario(statement, textByName);
	}
}
