package com.holdmyspot.cat.codex.optimizer.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.codex.optimizer.CodexSessions;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.TestJvmScope;
import com.holdmyspot.cat.common.fakes.test.Yielding;
import com.holdmyspot.cat.common.optimizer.adapter.RunnerSessions;
import com.holdmyspot.cat.common.optimizer.contract.AssertionExamples;
import com.holdmyspot.cat.common.optimizer.evidence.SessionEvidence;
import com.holdmyspot.cat.common.optimizer.execution.story.IdentifiedStory;
import com.holdmyspot.cat.common.optimizer.execution.story.StoryExpansion;
import com.holdmyspot.cat.common.optimizer.execution.story.test.RecordedAnswerStories;
import com.holdmyspot.cat.common.runner.HarnessCapacity;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.testng.annotations.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Checks that Codex expands the evaluator trials that a contract author wrote before stories existed. The check runs
 * offline and starts no session.
 */
public final class RecordedAnswerStoriesTest
{
	private static final JsonMapper JSON = JsonMapper.builder().build();

	/**
	 * Creates the test.
	 */
	public RecordedAnswerStoriesTest()
	{
	}

	/**
	 * Verifies that the 46 recorded trials, converted to stories, expand for Codex into activities in the form that CAT
	 * writes.
	 *
	 * @throws IOException if the answer cannot be read
	 */
	@Test
	public void expandsTheRecordedTrials() throws IOException
	{
		// Requirement: R-I209
		List<JsonNode> trials = RecordedAnswerStories.trials(JSON);
		requireThat(trials.size(), "trials").isEqualTo(46);
		List<IdentifiedStory> stories = new ArrayList<>();
		for (JsonNode trial : trials)
			stories.add(new IdentifiedStory(trial.path("id").asString(), RecordedAnswerStories.story(JSON, trial)));
		try (TestJvmScope jvm = new TestJvmScope(); TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-recorded-"));
			CodexSessions sessions = new CodexSessions(new RunnerSessions.Settings(jvm, root, root, List::of, false,
				Map.of(), root, HarnessCapacity.unlimited(), Clock.systemUTC(), Yielding.fileReplacer()));
			StoryExpansion expansion = sessions.expandStories(stories);
			requireThat(expansion.refusals(), "refusals").isEmpty();
			for (JsonNode trial : trials)
			{
				SessionEvidence activity = expansion.activities().get(trial.path("id").asString());
				AssertionExamples.requireCatForm(JSON, activity);
			}
		}
	}
}
