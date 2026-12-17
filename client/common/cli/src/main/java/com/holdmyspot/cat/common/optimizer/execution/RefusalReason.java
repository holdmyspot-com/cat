package com.holdmyspot.cat.common.optimizer.execution;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.contract.EvaluatedAssertion;
import com.holdmyspot.cat.common.optimizer.port.SessionResult;
import com.holdmyspot.cat.common.optimizer.proposal.JsonResponse;

import java.util.Optional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Why CAT refuses an assertion evaluator's answer that was asked to decide one assertion.
 * <p>
 * An answer has one reason, the first that applies in this order: the answer is not one object whose only field is
 * the list {@code assertions} ({@link #SCHEMA}); the list is empty ({@link #NOT_DECIDED}); an item does not have the
 * shape of the result schema ({@link #SCHEMA}); an item names another identifier ({@link #OTHER_ID}); the assertion's
 * identifier appears more than once ({@link #DECIDED_TWICE}); a failing item names a behavior that the assertion does
 * not admit ({@link #BEHAVIOR_NOT_ADMITTED}).
 * <p>
 * <b>Thread Safety:</b> This class is immutable.
 */
public enum RefusalReason
{
	/**
	 * The answer, or its item, does not have the shape of the result schema.
	 */
	SCHEMA,
	/**
	 * The answer's list of assertions has no item.
	 */
	NOT_DECIDED,
	/**
	 * The answer decides the assertion more than once.
	 */
	DECIDED_TWICE,
	/**
	 * The answer names an identifier that is not the assertion's.
	 */
	OTHER_ID,
	/**
	 * The answer fails the assertion through a behavior that the assertion does not admit.
	 */
	BEHAVIOR_NOT_ADMITTED;

	/**
	 * Returns why CAT refuses an answer.
	 *
	 * @param json    the JSON mapper
	 * @param answer  the session that answered
	 * @param decided the assertion that the session had to decide
	 * @return the reason, or empty if the answer decides the assertion exactly once
	 * @throws NullPointerException if any argument is null
	 */
	public static Optional<RefusalReason> of(JsonMapper json, SessionResult.Completed answer,
		EvaluatedAssertion decided)
	{
		requireThat(json, "json").isNotNull();
		requireThat(answer, "answer").isNotNull();
		requireThat(decided, "decided").isNotNull();
		Optional<ObjectNode> output = new JsonResponse(json).parseFinalResponse(answer);
		if (output.isEmpty() || output.get().size() != 1)
			return Optional.of(SCHEMA);
		JsonNode items = output.get().get("assertions");
		if (items == null || !items.isArray())
			return Optional.of(SCHEMA);
		if (items.isEmpty())
			return Optional.of(NOT_DECIDED);
		for (JsonNode item : items)
		{
			if (!hasShape(item))
				return Optional.of(SCHEMA);
		}
		String expected = decided.assertion().id();
		int named = 0;
		for (JsonNode item : items)
		{
			if (!item.get("id").asString().equals(expected))
				return Optional.of(OTHER_ID);
			++named;
		}
		if (named > 1)
			return Optional.of(DECIDED_TWICE);
		JsonNode item = items.get(0);
		if (item.get("verdict").asString().equals("fail") && !decided.admits(item.get("behavior").asString()))
			return Optional.of(BEHAVIOR_NOT_ADMITTED);
		return Optional.empty();
	}

	/**
	 * Indicates whether an item has the shape of the result schema: an object of exactly the fields {@code id},
	 * {@code verdict}, {@code rationale} and {@code behavior}, with a string identifier, a non-blank rationale, and
	 * either the verdict {@code pass} with no behavior or the verdict {@code fail} with a behavior.
	 *
	 * @param item the item
	 * @return {@code true} if it has the shape
	 */
	private static boolean hasShape(JsonNode item)
	{
		if (!item.isObject() || item.size() != 4)
			return false;
		JsonNode id = item.get("id");
		JsonNode verdict = item.get("verdict");
		JsonNode rationale = item.get("rationale");
		JsonNode behavior = item.get("behavior");
		if (id == null || !id.isString() || verdict == null || !verdict.isString() || rationale == null ||
			!rationale.isString() || rationale.asString().isBlank() || behavior == null)
		{
			return false;
		}
		return switch (verdict.asString())
		{
			case "pass" -> behavior.isNull();
			case "fail" -> behavior.isString();
			default -> false;
		};
	}
}
