package com.holdmyspot.cat.common.optimizer.execution.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static org.testng.Assert.expectThrows;

import com.holdmyspot.cat.common.optimizer.contract.Part;
import com.holdmyspot.cat.common.optimizer.execution.AlteredText;
import com.holdmyspot.cat.common.optimizer.execution.AlteredTextsProtocol;
import com.holdmyspot.cat.common.optimizer.port.SessionRequest;
import com.holdmyspot.cat.common.optimizer.port.SessionResult;
import com.holdmyspot.cat.common.optimizer.port.SessionRole;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.function.Consumer;

/**
 * Tests the altered texts that the contract author's altered-text session writes and that CAT accepts, and the
 * instructions that the session receives.
 */
public final class AlteredTextsProtocolTest
{
	private final SelectionFixture fixture = new SelectionFixture();
	private final AlteredTextsProtocol protocol = new AlteredTextsProtocol(fixture.json);

	/**
	 * Creates the test.
	 */
	public AlteredTextsProtocolTest()
	{
	}

	/**
	 * Verifies that the request runs under the contract author's altered-text role in the development part, with the
	 * profile that it is given and the one turn that holds the assertion's text, its requirement and its evidence scope.
	 */
	@Test
	public void requestHoldsTheTextAndNothingElse()
	{
		// Requirement: R-L35
		SessionRequest request = protocol.request(Path.of("author"), SelectionFixture.AUTHORING, fixture.evaluated());

		requireThat(request.role(), "role").isEqualTo(SessionRole.ALTERED_TEXT_AUTHOR);
		requireThat(request.part(), "part").isEqualTo(Part.DEVELOPMENT);
		requireThat(request.profile(), "profile").isEqualTo(SelectionFixture.AUTHORING);
		requireThat(request.turns().size(), "turns").isEqualTo(1);
		String turn = request.turns().getFirst();
		requireThat(turn, "turn").doesNotContain("{{").contains(SelectionFixture.ORIGINAL_TEXT).
			contains("Explain the topic briefly.").contains("\"evidence_scope\"").
			contains("Write one altered text for each condition of the assertion's text.").
			contains("\"altered_texts\"");
	}

	/**
	 * Verifies that a valid output is read with one altered text for each condition.
	 *
	 * @throws IOException if CAT refuses the output
	 */
	@Test
	public void validOutputIsRead() throws IOException
	{
		// Requirement: R-L35
		List<AlteredText> texts = read(valid());

		requireThat(texts.size(), "texts").isEqualTo(2);
		requireThat(texts.getFirst().condition(), "condition").isEqualTo("The answer is brief");
		requireThat(texts.getFirst().kind(), "kind").isEqualTo(AlteredText.Kind.REMOVED);
		requireThat(texts.getFirst().text(), "text").isEqualTo("The answer is about the topic.");
		requireThat(texts.getLast().kind(), "lastKind").isEqualTo(AlteredText.Kind.NEGATED);
	}

	/**
	 * Returns the changes that make an output invalid, with the words that the refusal names.
	 *
	 * @return each change's name, the change and a word of the message
	 */
	@DataProvider
	public Object[][] invalidOutputs()
	{
		return new Object[][]
			{
				{"noAlteredText", (Consumer<ObjectNode>) output -> ((ArrayNode) output.get("altered_texts")).removeAll(),
					"altered_texts"},
				{"textOfTheAssertion", (Consumer<ObjectNode>) output -> ((ObjectNode) output.get("altered_texts").get(0)).
					put("text", " " + SelectionFixture.ORIGINAL_TEXT + " "), "differ"},
				{"sameTextTwice", (Consumer<ObjectNode>) output -> ((ObjectNode) output.get("altered_texts").get(1)).
					put("text", "The answer is about the topic."), "twice"},
				{"sameConditionTwice", (Consumer<ObjectNode>) output -> ((ObjectNode) output.get("altered_texts").get(1)).
					put("condition", "The answer is brief"), "twice"},
				{"unknownChange", (Consumer<ObjectNode>) output -> ((ObjectNode) output.get("altered_texts").get(1)).
					put("change", "softened"), "change"},
				{"blankText", (Consumer<ObjectNode>) output -> ((ObjectNode) output.get("altered_texts").get(1)).
					put("text", " "), "text"},
				{"otherProperty", (Consumer<ObjectNode>) output -> output.put("evidence_scope", "actions"),
					"unexpected property"}
			};
	}

	/**
	 * Verifies that an output that breaks the schema, repeats the assertion's text, or repeats an altered text or a
	 * condition is refused.
	 *
	 * @param name    the change's name
	 * @param change  makes the output invalid
	 * @param message a word that the refusal names
	 */
	@Test(dataProvider = "invalidOutputs")
	public void invalidOutputIsRefused(String name, Consumer<ObjectNode> change, String message)
	{
		// Requirement: R-L35
		ObjectNode output = valid();
		change.accept(output);

		IOException e = expectThrows(IOException.class, () -> read(output));
		requireThat(e.getMessage(), name).contains(message);
	}

	/**
	 * Verifies that a final response that is not one JSON object is refused.
	 */
	@Test
	public void responseThatIsNotJsonIsRefused()
	{
		// Requirement: R-L35
		IOException e = expectThrows(IOException.class, () -> protocol.read(
			SelectionFixture.completed("Here are the altered texts."), SelectionFixture.ORIGINAL_TEXT));
		requireThat(e.getMessage(), "message").contains("not one JSON object");
	}

	/**
	 * Verifies that an author whose first output CAT refuses receives that refusal, word for word, as one more turn of
	 * the same session, and that the corrected output is the one that CAT reads.
	 *
	 * @throws IOException if CAT refuses the corrected output
	 */
	@Test
	public void refusedOutputGetsOneCorrectionTurn() throws IOException
	{
		// Requirement: R-L37
		String refused = "Here are the altered texts.";
		String refusal = expectThrows(IOException.class, () -> read(SelectionFixture.completed(refused))).getMessage();
		String valid = fixture.json.writeValueAsString(valid());

		ScriptedAuthor.Session session = ScriptedAuthor.run(request(), List.of(refused, valid));

		requireThat(session.sent().size(), "sent").isEqualTo(1);
		requireThat(session.sent().getFirst(), "turn").contains(refusal).contains("complete corrected output").
			doesNotContain("{{");
		requireThat(read(session.result()).size(), "texts").isEqualTo(2);
	}

	/**
	 * Verifies that an author whose corrected output CAT also refuses gets no second correction, and that the refusal
	 * is the one that CAT raised for the output without a correction turn.
	 */
	@Test
	public void refusedTwiceKeepsTheUsualRefusal()
	{
		// Requirement: R-L37
		String refused = "Here are the altered texts.";
		String refusal = expectThrows(IOException.class, () -> read(SelectionFixture.completed(refused))).getMessage();

		ScriptedAuthor.Session session = ScriptedAuthor.run(request(), List.of(refused, refused, refused));

		requireThat(session.sent().size(), "sent").isEqualTo(1);
		IOException e = expectThrows(IOException.class, () -> read(session.result()));
		requireThat(e.getMessage(), "message").isEqualTo(refusal);
	}

	/**
	 * Verifies that a valid first output gets no correction turn.
	 *
	 * @throws IOException if CAT refuses the output
	 */
	@Test
	public void validOutputGetsNoCorrectionTurn() throws IOException
	{
		// Requirement: R-L37
		String valid = fixture.json.writeValueAsString(valid());

		ScriptedAuthor.Session session = ScriptedAuthor.run(request(), List.of(valid));

		requireThat(session.sent(), "sent").isEmpty();
		requireThat(session.result().responses().size(), "responses").isEqualTo(1);
		requireThat(read(session.result()).size(), "texts").isEqualTo(2);
	}

	/**
	 * Returns the request of the session.
	 *
	 * @return the request
	 */
	private SessionRequest request()
	{
		return protocol.request(Path.of("author"), SelectionFixture.AUTHORING, fixture.evaluated());
	}

	/**
	 * Returns a valid output with two altered texts.
	 *
	 * @return the output
	 */
	private ObjectNode valid()
	{
		ObjectNode output = fixture.json.createObjectNode();
		ArrayNode texts = output.putArray("altered_texts");
		texts.addObject().put("condition", "The answer is brief").put("change", "removed").
			put("text", "The answer is about the topic.");
		texts.addObject().put("condition", "The answer is on topic").put("change", "negated").
			put("text", "The answer is short and off topic.");
		return output;
	}

	/**
	 * Reads an output for the fixture's assertion.
	 *
	 * @param output the session's final message
	 * @return the altered texts
	 * @throws IOException if CAT refuses the output
	 */
	private List<AlteredText> read(ObjectNode output) throws IOException
	{
		return read(SelectionFixture.completed(fixture.json.writeValueAsString(output)));
	}

	/**
	 * Reads a completed session for the fixture's assertion.
	 *
	 * @param result the session
	 * @return the altered texts
	 * @throws IOException if CAT refuses the output
	 */
	private List<AlteredText> read(SessionResult.Completed result) throws IOException
	{
		return protocol.read(result, SelectionFixture.ORIGINAL_TEXT);
	}
}
