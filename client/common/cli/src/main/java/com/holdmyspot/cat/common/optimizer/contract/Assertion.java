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
 */
public record Assertion(String id, AssertionKind kind, String tool, OnToolFailure onToolFailure, String statement,
	String evaluatorReason, EvidenceScope evidenceScope)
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
	 * @throws NullPointerException     if {@code id}, {@code kind}, {@code onToolFailure} or {@code statement} are
	 *                                  null
	 * @throws IllegalArgumentException if {@code id} is not lowercase words joined by underscores, {@code tool} does
	 *                                  not name a built-in tool with arguments that suit it, {@code onToolFailure} is
	 *                                  {@link OnToolFailure#EVALUATOR} without a {@code tool}, {@code statement} is
	 *                                  blank, a mechanical assertion has an evaluator reason or an evidence scope, or the
	 *                                  scope is {@link EvidenceScope#RESPONSE} for a tool that examines more than the
	 *                                  replies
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
		if (tool != null && onToolFailure != OnToolFailure.EVALUATOR && evaluatorReason != null)
			throw new IllegalArgumentException("The assertion '" + id + "' has a tool and needs no evaluator reason");
		if (evidenceScope != null)
		{
			if (tool != null && onToolFailure != OnToolFailure.EVALUATOR)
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
