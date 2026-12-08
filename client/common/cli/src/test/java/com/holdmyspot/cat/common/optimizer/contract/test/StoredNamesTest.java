package com.holdmyspot.cat.common.optimizer.contract.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.contract.StoredNames;
import org.testng.annotations.Test;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Tests {@link StoredNames}.
 */
public final class StoredNamesTest
{
	private static final JsonMapper JSON = JsonMapper.builder().build();

	/**
	 * Creates the test.
	 */
	public StoredNamesTest()
	{
	}

	/**
	 * Verifies that a property that an earlier version wrote moves to its current name.
	 */
	@Test
	public void movesEarlierName()
	{
		// Requirement: R-L33
		ObjectNode node = (ObjectNode) JSON.readTree("{\"judge_reason\": \"A\", \"other\": 1}");

		StoredNames.rename(node, "judge_reason", "evaluator_reason");

		requireThat(node, "node").isEqualTo(JSON.readTree("{\"evaluator_reason\": \"A\", \"other\": 1}"));
	}

	/**
	 * Verifies that a property that holds the current name is left, and that a property that holds neither is not
	 * created.
	 */
	@Test
	public void leavesCurrentName()
	{
		// Requirement: R-L33
		ObjectNode current = (ObjectNode) JSON.readTree("{\"evaluator_reason\": \"A\"}");
		ObjectNode neither = (ObjectNode) JSON.readTree("{\"other\": 1}");

		StoredNames.rename(current, "judge_reason", "evaluator_reason");
		StoredNames.rename(neither, "judge_reason", "evaluator_reason");

		requireThat(current, "current").isEqualTo(JSON.readTree("{\"evaluator_reason\": \"A\"}"));
		requireThat(neither, "neither").isEqualTo(JSON.readTree("{\"other\": 1}"));
	}

	/**
	 * Verifies that both names with the same value read as one property.
	 */
	@Test
	public void acceptsBothNamesWithSameValue()
	{
		// Requirement: R-L33
		ObjectNode node = (ObjectNode) JSON.readTree("{\"judge_reason\": \"A\", \"evaluator_reason\": \"A\"}");

		StoredNames.rename(node, "judge_reason", "evaluator_reason");

		requireThat(node, "node").isEqualTo(JSON.readTree("{\"evaluator_reason\": \"A\"}"));
	}

	/**
	 * Verifies that a property is read from either name without changing the object, and that both names with
	 * different values are refused.
	 */
	@Test
	public void getsEitherName()
	{
		// Requirement: R-L33
		ObjectNode earlier = (ObjectNode) JSON.readTree("{\"judge\": {\"model\": \"a\"}}");
		ObjectNode current = (ObjectNode) JSON.readTree("{\"evaluator\": {\"model\": \"a\"}}");
		ObjectNode neither = (ObjectNode) JSON.readTree("{}");
		ObjectNode both = (ObjectNode) JSON.readTree("{\"judge\": 1, \"evaluator\": 2}");

		requireThat(StoredNames.get(earlier, "judge", "evaluator"), "earlier").isEqualTo(earlier.get("judge"));
		requireThat(StoredNames.get(current, "judge", "evaluator"), "current").isEqualTo(current.get("evaluator"));
		requireThat(StoredNames.get(neither, "judge", "evaluator"), "neither").isNull();
		requireThat(earlier.has("judge"), "earlierKept").isTrue();
		try
		{
			StoredNames.get(both, "judge", "evaluator");
			throw new AssertionError("Different values were accepted");
		}
		catch (IllegalArgumentException e)
		{
			requireThat(e.getMessage(), "message").contains("judge").contains("evaluator");
		}
	}

	/**
	 * Verifies that both names with different values are refused with a message that names both.
	 */
	@Test
	public void refusesBothNamesWithDifferentValues()
	{
		// Requirement: R-L33
		ObjectNode node = (ObjectNode) JSON.readTree("{\"judge_reason\": \"A\", \"evaluator_reason\": \"B\"}");

		try
		{
			StoredNames.rename(node, "judge_reason", "evaluator_reason");
			throw new AssertionError("Different values were accepted");
		}
		catch (IllegalArgumentException e)
		{
			requireThat(e.getMessage(), "message").contains("judge_reason").contains("evaluator_reason");
		}
	}
}
