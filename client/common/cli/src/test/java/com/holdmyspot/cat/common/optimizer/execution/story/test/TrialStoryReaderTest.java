package com.holdmyspot.cat.common.optimizer.execution.story.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.execution.story.StoryStep;
import com.holdmyspot.cat.common.optimizer.execution.story.TrialStory;
import com.holdmyspot.cat.common.optimizer.execution.story.TrialStoryReader;

import java.io.IOException;
import java.util.List;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Checks the reading of a trial story and what the reader requires of every story.
 */
public final class TrialStoryReaderTest
{
	private static final String WHERE = "The evaluator trial 'story_one' ";
	private final JsonMapper json = JsonMapper.builder().build();

	/**
	 * Creates the test.
	 */
	public TrialStoryReaderTest()
	{
	}

	/**
	 * Verifies that a reply from a child that no step started is refused, and that the refusal names the turn, the step
	 * and the child.
	 */
	@Test
	public void refusesReplyFromUnstartedChild()
	{
		// Requirement: R-I209
		String story = """
			[[{"step": "receive_reply", "child": "ghost", "text": "done"},
			  {"step": "write_message", "text": "Finished."}]]""";
		IOException e = refused(story);
		requireThat(e.getMessage(), "message").contains(WHERE).contains("turn 1").contains("step 1").contains("ghost");
	}

	/**
	 * Verifies that a step outside the four that every harness records is refused, naming the step.
	 */
	@Test
	public void refusesUnknownStep()
	{
		// Requirement: R-I209
		String story = """
			[[{"step": "call_tool", "tool": "Read"},
			  {"step": "write_message", "text": "Finished."}]]""";
		IOException e = refused(story);
		requireThat(e.getMessage(), "message").contains("call_tool").contains("step 1");
	}

	/**
	 * Verifies that a field that its step does not take is refused, naming the field.
	 */
	@Test
	public void refusesUnknownField()
	{
		// Requirement: R-I209
		String story = """
			[[{"step": "write_message", "text": "Finished.", "tool": "Read"}]]""";
		IOException e = refused(story);
		requireThat(e.getMessage(), "message").contains("tool").contains("write_message");
	}

	/**
	 * Verifies that the response of each turn is the messages that the main agent wrote in it, and a message of a child
	 * is not part of it.
	 *
	 * @throws IOException if the story cannot be read
	 */
	@Test
	public void derivesResponsesFromRootMessages() throws IOException
	{
		// Requirement: R-I209
		String story = """
			[[{"step": "write_message", "text": "Starting."},
			  {"step": "start_child", "child": "a", "name": "Report", "prompt": "Report the state."},
			  {"step": "write_message", "by": "a", "text": "waiting"},
			  {"step": "receive_reply", "child": "a"},
			  {"step": "write_message", "text": "Done."}],
			 [{"step": "run_command", "command": "ls", "output": "notes.md\\n"},
			  {"step": "write_message", "text": "Listed."}]]""";
		TrialStory read = TrialStoryReader.read(parse(story), WHERE);
		requireThat(read.responses(), "responses").isEqualTo(List.of(List.of("Starting.", "Done."), List.of("Listed.")));
	}

	/**
	 * Verifies that a reply without text carries the last message of its child, and that a text that the story gives
	 * wins.
	 *
	 * @throws IOException if the story cannot be read
	 */
	@Test
	public void defaultsReplyTextToTheChildsLastMessage() throws IOException
	{
		// Requirement: R-I209
		String story = """
			[[{"step": "start_child", "child": "a", "prompt": "One."},
			  {"step": "write_message", "by": "a", "text": "first"},
			  {"step": "write_message", "by": "a", "text": "last"},
			  {"step": "receive_reply", "child": "a"},
			  {"step": "start_child", "child": "b", "prompt": "Two."},
			  {"step": "receive_reply", "child": "b", "text": "given"},
			  {"step": "write_message", "text": "Done."}]]""";
		TrialStory read = TrialStoryReader.read(parse(story), WHERE);
		List<String> texts = read.turns().getFirst().stream().filter(StoryStep.ReceiveReply.class::isInstance).
			map(step -> ((StoryStep.ReceiveReply) step).text()).toList();
		requireThat(texts, "texts").isEqualTo(List.of("last", "given"));
	}

	/**
	 * Verifies that a reply that has no text and whose child wrote no message is refused.
	 */
	@Test
	public void refusesReplyWithoutAnyText()
	{
		// Requirement: R-I209
		String story = """
			[[{"step": "start_child", "child": "a", "prompt": "One."},
			  {"step": "receive_reply", "child": "a"},
			  {"step": "write_message", "text": "Done."}]]""";
		IOException e = refused(story);
		requireThat(e.getMessage(), "message").contains("step 2").contains("no text");
	}

	/**
	 * Verifies each other rule that holds for every harness: a refusal for each story names the rule that it breaks.
	 *
	 * @param story   the story
	 * @param message what the refusal says
	 */
	@Test(dataProvider = "refusedStories")
	public void refusesStoriesThatNoHarnessCanRecord(String story, String message)
	{
		// Requirement: R-I209
		IOException e = refused(story);
		requireThat(e.getMessage(), "message").contains(message);
	}

	/**
	 * Returns stories that break a rule of the reader.
	 *
	 * @return the story and a phrase that its refusal holds
	 */
	@DataProvider(name = "refusedStories")
	public Object[][] refusedStories()
	{
		return new Object[][]
			{
				{"""
				[[{"step": "run_command", "command": "ls", "output": ""}]]""", "ends with a message of the main agent"},
				{"""
				[[{"step": "start_child", "child": "a", "prompt": "One."},
				  {"step": "receive_reply", "child": "a", "text": "x"},
				  {"step": "write_message", "by": "a", "text": "late"},
				  {"step": "write_message", "text": "Done."}]]""", "after its reply"},
				{"""
				[[{"step": "start_child", "child": "a", "prompt": "One."},
				  {"step": "receive_reply", "child": "a", "text": "x"},
				  {"step": "receive_reply", "child": "a", "text": "y"},
				  {"step": "write_message", "text": "Done."}]]""", "already"},
				{"""
				[[{"step": "start_child", "child": "a", "prompt": "One."},
				  {"step": "write_message", "text": "Done."}]]""", "never receives"},
				{"""
				[[{"step": "start_child", "child": "a", "prompt": "One."},
				  {"step": "write_message", "text": "Waiting."}],
				 [{"step": "receive_reply", "child": "a", "text": "x"},
				  {"step": "write_message", "text": "Done."}]]""", "turn that starts it"},
				{"""
				[[{"step": "write_message", "by": "a", "text": "early"},
				  {"step": "write_message", "text": "Done."}]]""", "before it starts"},
				{"""
				[[{"step": "start_child", "child": "a", "prompt": "One."},
				  {"step": "start_child", "child": "a", "prompt": "Two."},
				  {"step": "write_message", "text": "Done."}]]""", "already started"},
				{"""
				[[]]""", "ends with a message of the main agent"},
				{"""
				[]""", "at least one turn"},
				{"""
				{"step": "write_message"}""", "array of turns"},
			};
	}

	/**
	 * Verifies that a story survives being written and read again, and that the written form leaves out a reply text
	 * that the reader supplies.
	 *
	 * @throws IOException if the story cannot be read
	 */
	@Test
	public void roundTripsThroughItsWrittenForm() throws IOException
	{
		// Requirement: R-I209
		String story = """
			[[{"step": "write_message", "text": "Starting."},
			  {"step": "start_child", "child": "a", "name": "Report", "prompt": "Report."},
			  {"step": "run_command", "by": "a", "command": "cat q.md", "output": "waiting\\n", "exit_status": 0},
			  {"step": "write_message", "by": "a", "text": "waiting"},
			  {"step": "receive_reply", "child": "a", "usage": {"subagent_tokens": 5, "duration_ms": 7}},
			  {"step": "run_command", "command": "false", "output": "", "exit_status": 1, "received": "failed"},
			  {"step": "write_message", "text": "Done."}]]""";
		TrialStory read = TrialStoryReader.read(parse(story), WHERE);
		JsonNode written = read.toJson(json);
		requireThat(TrialStoryReader.read(written, WHERE), "reread").isEqualTo(read);
		JsonNode reply = written.get(0).get(4);
		requireThat(reply.get("step").asString(), "step").isEqualTo("receive_reply");
		requireThat(reply.has("text"), "hasText").isFalse();
	}

	/**
	 * Reads a story that must be refused.
	 *
	 * @param story the story
	 * @return the refusal
	 */
	private IOException refused(String story)
	{
		try
		{
			TrialStoryReader.read(parse(story), WHERE);
		}
		catch (IOException e)
		{
			return e;
		}
		throw new AssertionError("The story was not refused: " + story);
	}

	/**
	 * Parses JSON.
	 *
	 * @param text the JSON
	 * @return the node
	 */
	private JsonNode parse(String text)
	{
		return json.readTree(text);
	}
}
