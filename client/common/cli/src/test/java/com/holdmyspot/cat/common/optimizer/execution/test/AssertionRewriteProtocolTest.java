package com.holdmyspot.cat.common.optimizer.execution.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static org.testng.Assert.expectThrows;

import com.holdmyspot.cat.common.optimizer.campaign.Verdict;
import com.holdmyspot.cat.common.optimizer.execution.AssertionRewrite;
import com.holdmyspot.cat.common.optimizer.execution.AssertionRewriteProtocol;
import com.holdmyspot.cat.common.optimizer.execution.AssertionVerdict;
import com.holdmyspot.cat.common.optimizer.execution.EvaluatorTrial;
import com.holdmyspot.cat.common.optimizer.execution.TuningRecord;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Tests the rewrite that the contract author's rewrite session writes and that CAT accepts.
 */
public final class AssertionRewriteProtocolTest
{
	private static final String NEW_TEXT = "The answer has at most 3 sentences.";
	private final SelectionFixture fixture = new SelectionFixture();
	private final AssertionRewriteProtocol protocol = new AssertionRewriteProtocol(fixture.json);
	private final List<TuningRecord> trials = trials();

	/**
	 * Creates the test.
	 */
	public AssertionRewriteProtocolTest()
	{
	}

	/**
	 * Returns the properties that a rewrite must not carry, because the rewrite changes the assertion's text alone.
	 *
	 * @return the property names
	 */
	@DataProvider
	public Object[][] otherProperties()
	{
		return new Object[][]
			{
				{"requirement", "explain_in_detail"},
				{"evidence_scope", "actions"},
				{"tool", "exact-text"},
				{"on_tool_failure", "judge"},
				{"judge_reason", "A new reason"},
				{"evaluator_reason", "A new reason"}
			};
	}

	/**
	 * Verifies that a rewrite output that changes the requirement or the evidence scope, or the assertion's tool,
	 * failure handling or reason, is refused.
	 *
	 * @param property the property that the output adds
	 * @param value    its value
	 */
	@Test(dataProvider = "otherProperties")
	public void rewriteOfOtherFieldsIsRefused(String property, String value)
	{
		// Requirement: R-L26
		ObjectNode output = valid();
		output.put(property, value);
		IOException e = expectThrows(IOException.class, () -> read(output));
		requireThat(e.getMessage(), "message").contains(property).contains("unexpected property");
	}

	/**
	 * Verifies that a valid rewrite is read with its text, measurable conditions and settlements.
	 *
	 * @throws IOException if CAT refuses the output
	 */
	@Test
	public void validRewriteIsRead() throws IOException
	{
		// Requirement: R-L26
		AssertionRewrite rewrite = read(valid());
		requireThat(rewrite.assertionText(), "text").isEqualTo(NEW_TEXT);
		requireThat(rewrite.measurableConditions().getFirst().degreeWord(), "degreeWord").isEqualTo("short");
		requireThat(rewrite.settlements().stream().map(AssertionRewrite.Settlement::trialId).toList(), "settled").
			isEqualTo(List.of("t0", "t1"));
		requireThat(rewrite.settlements().getLast().kind(), "kind").isEqualTo(AssertionRewrite.Kind.FAULTY);
	}

	/**
	 * Verifies that a rewrite settles exactly the disagreements, once each.
	 */
	@Test
	public void rewriteSettlesEachDisagreementOnce()
	{
		// Requirement: R-L26
		ObjectNode missing = valid();
		((ArrayNode) missing.get("settlements")).remove(1);
		requireThat(expectThrows(IOException.class, () -> read(missing)).getMessage(), "missing").contains("t1");

		ObjectNode twice = valid();
		((ArrayNode) twice.get("settlements")).addObject().put("trial_id", "t0").put("settlement", "faulty").
			put("reason", "Again.");
		requireThat(expectThrows(IOException.class, () -> read(twice)).getMessage(), "twice").contains("t0");

		ObjectNode agreeing = valid();
		((ArrayNode) agreeing.get("settlements")).addObject().put("trial_id", "t2").put("settlement", "faulty").
			put("reason", "Not a disagreement.");
		requireThat(expectThrows(IOException.class, () -> read(agreeing)).getMessage(), "agreeing").contains("t2");
	}

	/**
	 * Verifies that the text is given exactly when a settlement is a rewrite, that it differs from the current text,
	 * and that no measurable condition is listed without it.
	 */
	@Test
	public void textFollowsTheSettlements()
	{
		// Requirement: R-L26
		change(output -> output.putNull("assertion_text"), "assertion_text");
		change(output -> output.put("assertion_text", SelectionFixture.ORIGINAL_TEXT), "differ");
		change(output ->
		{
			((ObjectNode) output.get("settlements").get(0)).put("settlement", "faulty");
			((ArrayNode) output.get("measurable_conditions")).addObject().put("degree_word", "few").
				put("condition", "at most 2");
		}, "assertion_text");
		change(output ->
		{
			((ObjectNode) output.get("settlements").get(0)).put("settlement", "faulty");
			output.putNull("assertion_text");
		}, "measurable_conditions");
	}

	/**
	 * Verifies that a rewrite is refused when its output is not one JSON object.
	 */
	@Test
	public void outputMustBeOneJsonObject()
	{
		// Requirement: R-L26
		IOException e = expectThrows(IOException.class, () -> protocol.read(SelectionFixture.completed("not json"),
			SelectionFixture.ORIGINAL_TEXT, trials));
		requireThat(e.getMessage(), "message").contains("JSON");
	}

	/**
	 * Verifies that a change to a valid output is refused with a message that contains a fragment.
	 *
	 * @param change   changes the output
	 * @param fragment what the message names
	 */
	private void change(Consumer<ObjectNode> change, String fragment)
	{
		ObjectNode output = valid();
		change.accept(output);
		IOException e = expectThrows(IOException.class, () -> read(output));
		requireThat(e.getMessage(), "message").contains(fragment);
	}

	/**
	 * Returns a valid output that rewrites the text for trial 0 and marks trial 1 faulty.
	 *
	 * @return the output
	 */
	private ObjectNode valid()
	{
		ObjectNode output = fixture.json.createObjectNode();
		output.put("assertion_text", NEW_TEXT);
		output.putArray("measurable_conditions").addObject().put("degree_word", "short").
			put("condition", "at most 3 sentences");
		ArrayNode settlements = output.putArray("settlements");
		settlements.addObject().put("trial_id", "t0").put("settlement", "rewrite").put("reason", "Loose text.");
		settlements.addObject().put("trial_id", "t1").put("settlement", "faulty").put("reason", "Undecided.");
		return output;
	}

	/**
	 * Reads an output.
	 *
	 * @param output the output
	 * @return the rewrite
	 * @throws IOException if CAT refuses the output
	 */
	private AssertionRewrite read(ObjectNode output) throws IOException
	{
		return protocol.read(SelectionFixture.completed(fixture.json.writeValueAsString(output)),
			SelectionFixture.ORIGINAL_TEXT, trials);
	}

	/**
	 * Returns three trials, of which the first two disagree.
	 *
	 * @return the trials
	 */
	private List<TuningRecord> trials()
	{
		List<TuningRecord> trials = new ArrayList<>();
		for (int i = 0; i < 3; ++i)
		{
			ObjectNode node = fixture.trial(i, "too_long", "near_boundary", "pass", 1);
			EvaluatorTrial trial = new EvaluatorTrial("t" + i, 1, "too_long", EvaluatorTrial.Kind.NEAR_BOUNDARY, Verdict.PASS,
				node.get("intent").asString(), List.of(List.of("[t" + i + "] Reply")), null, null);
			String behavior = null;
			if (i < 2)
				behavior = "too_long";
			trials.add(new TuningRecord(trial, Map.of("claude", List.of(new AssertionVerdict(SelectionFixture.ASSERTION_ID,
				behavior, "Rationale."), new AssertionVerdict(SelectionFixture.ASSERTION_ID, null, "Rationale.")))));
		}
		return trials;
	}
}
