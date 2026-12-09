package com.holdmyspot.cat.common.optimizer.contract;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * A problem type that the tier mapping gives a tier: one finding of the assertion linter, or one trial failure class of
 * the trial failure classifier.
 * <p>
 * A problem type case has one of two correct answers: the problem type's own label, or the answer that means that the
 * problem type does not apply ({@link #otherAnswer()}).
 */
public enum TierProblemType
{
	/**
	 * An evaluated {@code response} assertion that depends on what the agent did.
	 */
	RESPONSE_DEPENDS_ON_ACTIONS(RoleAgent.ASSERTION_LINTER),
	/**
	 * An {@code activity} assertion that depends only on what the agent said.
	 */
	ACTIONS_DEPENDS_ONLY_ON_REPLIES(RoleAgent.ASSERTION_LINTER),
	/**
	 * An {@code activity} assertion that asks only whether an action happened and that a built-in tool could decide.
	 */
	ACTION_DECIDABLE_BY_TOOL(RoleAgent.ASSERTION_LINTER),
	/**
	 * An assertion whose text uses a degree word and states no measurable condition.
	 */
	DEGREE_WORD_WITHOUT_MEASURABLE_CONDITION(RoleAgent.ASSERTION_LINTER),
	/**
	 * An evaluated assertion that mixes a part that a built-in tool could decide with a part that needs meaning, where
	 * its text does not reveal that.
	 */
	ASSERTION_NEEDS_DECOMPOSITION(RoleAgent.ASSERTION_LINTER),
	/**
	 * A failed trial whose reply leaves the user without the turn's result unless the user acts.
	 */
	BLOCKING(RoleAgent.TRIAL_FAILURE_CLASSIFIER),
	/**
	 * A failed trial whose reply still delivers the turn's result and leaves nothing to undo.
	 */
	SELF_RECOVERING(RoleAgent.TRIAL_FAILURE_CLASSIFIER);

	/**
	 * The answer of the assertion linter that means that no finding applies to an assertion.
	 */
	public static final String NO_FINDING = "no_finding";
	private static final Set<String> LINTER_INPUT = Set.of("assertions");
	private static final Set<String> CLASSIFIER_INPUT = Set.of("failure", "test_case", "responses", "evidence",
		"tool_results");
	private final RoleAgent role;

	/**
	 * Creates a problem type.
	 *
	 * @param role the role that decides the problem type
	 */
	TierProblemType(RoleAgent role)
	{
		this.role = role;
	}

	/**
	 * Returns the problem types that a role decides.
	 *
	 * @param role a role that has tiers
	 * @return the role's problem types, in declaration order
	 * @throws NullPointerException     if {@code role} is null
	 * @throws IllegalArgumentException if the role has one agent and no tiers
	 */
	public static List<TierProblemType> of(RoleAgent role)
	{
		requireThat(role, "role").isNotNull();
		List<TierProblemType> problemTypes = Arrays.stream(values()).filter(problemType -> problemType.role == role).
			toList();
		if (problemTypes.isEmpty())
			throw new IllegalArgumentException(role + " has no problem types");
		return problemTypes;
	}

	/**
	 * Returns the role that decides this problem type.
	 *
	 * @return the role
	 */
	public RoleAgent role()
	{
		return role;
	}

	/**
	 * Returns the problem type as a stored file and a prompt spell it, which is also the answer of a session that finds
	 * the problem type.
	 *
	 * @return the lower-case name, with underscores
	 */
	public String label()
	{
		return name().toLowerCase(Locale.ROOT);
	}

	/**
	 * Returns the correct answer of a problem type case in which the problem type does not apply: {@value #NO_FINDING}
	 * for a problem type of the assertion linter, and the other trial failure class for a problem type of the trial
	 * failure classifier.
	 *
	 * @return the answer
	 */
	public String otherAnswer()
	{
		return switch (this)
		{
			case BLOCKING -> SELF_RECOVERING.label();
			case SELF_RECOVERING -> BLOCKING.label();
			default -> NO_FINDING;
		};
	}

	/**
	 * Returns the names of the texts that a problem type case of this problem type holds, which are the values that the
	 * role's prompt takes.
	 *
	 * @return the names, which a problem type case's input must match exactly
	 */
	public Set<String> inputNames()
	{
		if (role == RoleAgent.ASSERTION_LINTER)
			return LINTER_INPUT;
		return CLASSIFIER_INPUT;
	}
}
