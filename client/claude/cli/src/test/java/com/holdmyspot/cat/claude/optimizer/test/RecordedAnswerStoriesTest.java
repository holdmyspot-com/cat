package com.holdmyspot.cat.claude.optimizer.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.claude.optimizer.ClaudeSessions;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.TestJvmScope;
import com.holdmyspot.cat.common.fakes.test.Yielding;
import com.holdmyspot.cat.common.optimizer.adapter.RunnerSessions;
import com.holdmyspot.cat.common.optimizer.contract.AssertionExamples;
import com.holdmyspot.cat.common.optimizer.evidence.SessionEvidence;
import com.holdmyspot.cat.common.optimizer.execution.story.IdentifiedStory;
import com.holdmyspot.cat.common.optimizer.execution.story.StoryExpansion;
import com.holdmyspot.cat.common.optimizer.execution.story.TrialStory;
import com.holdmyspot.cat.common.optimizer.execution.story.test.RecordedAnswerStories;
import com.holdmyspot.cat.common.runner.HarnessCapacity;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.testng.annotations.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Checks what stories save, and what Claude's expansion changes, for the evaluator trials that a contract author wrote
 * before stories existed. The check runs offline and starts no session.
 */
public final class RecordedAnswerStoriesTest
{
	private static final JsonMapper JSON = JsonMapper.builder().build();
	private static final Pattern FRAME = Pattern.compile("(?s)\\[Subagent hand-back\\][^\n]*\n(.*?)\nagentId: .*");

	/**
	 * Creates the test.
	 */
	public RecordedAnswerStoriesTest()
	{
	}

	/**
	 * Verifies that the 46 recorded trials, converted to stories, expand for Claude into activities in the form that CAT
	 * writes, that the answer written with stories is at least 20 percent smaller than the recorded answer, and writes
	 * the sizes and the trials whose received text differs from what the author wrote to
	 * {@code target/recorded-answer-stories.txt}. A trial differs only after the hand-back frame is removed from the
	 * report that the root received.
	 *
	 * @throws IOException if the answer cannot be read or the report cannot be written
	 */
	@Test
	public void expandsTheRecordedTrials() throws IOException
	{
		// Requirement: R-I209
		List<JsonNode> trials = RecordedAnswerStories.trials(JSON);
		requireThat(trials.size(), "trials").isEqualTo(46);
		ArrayNode withStories = JSON.createArrayNode();
		List<IdentifiedStory> stories = new ArrayList<>();
		for (JsonNode trial : trials)
		{
			TrialStory story = RecordedAnswerStories.story(JSON, trial);
			stories.add(new IdentifiedStory(trial.path("id").asString(), story));
			ObjectNode copy = ((ObjectNode) trial).deepCopy();
			copy.remove("trial_activity");
			copy.putNull("trial_response");
			copy.set("trial_story", story.toJson(JSON));
			withStories.add(copy);
		}
		int recorded = RecordedAnswerStories.answer().getBytes(StandardCharsets.UTF_8).length;
		int recordedCompact = JSON.writeValueAsString(JSON.readTree(RecordedAnswerStories.answer())).
			getBytes(StandardCharsets.UTF_8).length;
		int storyCompact = JSON.writeValueAsString(JSON.createObjectNode().set("trials", withStories)).
			getBytes(StandardCharsets.UTF_8).length;

		List<String> report = new ArrayList<>();
		report.add("recorded answer bytes: " + recorded + " (compact " + recordedCompact + ")");
		report.add("story answer bytes (compact): " + storyCompact);
		report.add("saving against the compact recorded answer: " + (100 - 100 * storyCompact / recordedCompact) + "%");
		try (TestJvmScope jvm = new TestJvmScope(); TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-claude-recorded-"));
			ClaudeSessions sessions = new ClaudeSessions(new RunnerSessions.Settings(jvm, root, root, List::of, false,
				Map.of(), root, HarnessCapacity.unlimited(), Clock.systemUTC(), Yielding.fileReplacer()));
			StoryExpansion expansion = sessions.expandStories(stories);
			requireThat(expansion.refusals(), "refusals").isEmpty();
			for (JsonNode trial : trials)
			{
				String id = trial.path("id").asString();
				SessionEvidence activity = expansion.activities().get(id);
				AssertionExamples.requireCatForm(JSON, activity);
				List<String> expected = new ArrayList<>(RecordedAnswerStories.authorReceived(trial));
				List<String> actual = new ArrayList<>();
				for (String text : activity.received())
				{
					Matcher frame = FRAME.matcher(text);
					if (frame.matches())
						text = frame.group(1).lines().map(line -> line.substring(2)).reduce((a, b) -> a + "\n" + b).
							orElse("");
					actual.add(text);
				}
				Collections.sort(expected);
				Collections.sort(actual);
				if (!expected.equals(actual))
					report.add("received differs in " + id + ": author " + expected + " expanded " + actual);
			}
		}
		Files.createDirectories(Path.of("target"));
		Files.write(Path.of("target/recorded-answer-stories.txt"), report, StandardCharsets.UTF_8);
		requireThat(storyCompact, "storyBytes").isLessThan(recordedCompact * 80 / 100);
	}
}
