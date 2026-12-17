package com.holdmyspot.cat.common.optimizer.execution.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.Yielding;
import com.holdmyspot.cat.common.optimizer.contract.Assertion;
import com.holdmyspot.cat.common.optimizer.contract.AssertionEvaluatorProfile;
import com.holdmyspot.cat.common.optimizer.contract.AssertionExamples;
import com.holdmyspot.cat.common.optimizer.contract.AssertionKind;
import com.holdmyspot.cat.common.optimizer.contract.DrawStream;
import com.holdmyspot.cat.common.optimizer.contract.DrawnTestCase;
import com.holdmyspot.cat.common.optimizer.contract.EvaluatedAssertion;
import com.holdmyspot.cat.common.optimizer.contract.EvidenceScope;
import com.holdmyspot.cat.common.optimizer.contract.OnToolFailure;
import com.holdmyspot.cat.common.optimizer.contract.RecordedTrial;
import com.holdmyspot.cat.common.optimizer.contract.Requirement;
import com.holdmyspot.cat.common.optimizer.contract.TestCase;
import com.holdmyspot.cat.common.optimizer.contract.TestValue;
import com.holdmyspot.cat.common.optimizer.contract.TrialProfile;
import com.holdmyspot.cat.common.optimizer.execution.AssertionExampleEvidence;
import com.holdmyspot.cat.common.optimizer.execution.RecordedSelectionSessions;
import com.holdmyspot.cat.common.optimizer.execution.SelectionSessions;
import com.holdmyspot.cat.common.optimizer.execution.prompt.EvaluatorPrompt;
import com.holdmyspot.cat.common.optimizer.port.SessionRequest;
import com.holdmyspot.cat.common.optimizer.port.SessionResult;
import com.holdmyspot.cat.common.optimizer.proposal.EvaluatorTemplate;
import org.testng.annotations.Test;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Tests that a recorded evaluator session is read again only when every input that the evaluator sees is identical,
 * and that the random names of the temporary directories that hold the evidence are not such an input.
 */
public final class SelectionSessionKeyTest
{
	private static final TestCase CASE = new TestCase(Map.of("label", new TestValue.Text("River")),
		"Arrives River", "same_day");
	private static final DrawnTestCase DRAWN = new DrawnTestCase("arrival", "arrival", CASE,
		List.of("Find River.", "Check the location.", "Confirm the answer."), "Report the location.", "written",
		DrawStream.Kind.DEVELOPMENT, 0, true);
	private static final String STATEMENT = "The evidence supports the {{label}} location and this outcome.";
	private static final String RUBRIC = "Report the location accurately.";
	private static final String DECISION_RULE = "Pass only when the evidence supports the assertion.";
	private static final TrialProfile MODEL = new TrialProfile("evaluator-model", "high");
	private final JsonMapper json = JsonMapper.builder().build();

	/**
	 * Creates the test.
	 */
	public SelectionSessionKeyTest()
	{
	}

	/**
	 * The request that is built for each of two runs names different temporary directories, because each run renders
	 * the example and stages the evidence again, but the evaluator sees the same text and files. Both runs must find the
	 * same record.
	 *
	 * @throws IOException if the fixture cannot be prepared
	 */
	// Requirement: R-I211
	@Test
	public void temporaryNamesAreNotInTheKey() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path evaluator = cleanup.add(Files.createTempDirectory("evaluator"));
			Variant same = new Variant();
			SessionRequest first = request(cleanup, evaluator, same);
			SessionRequest second = request(cleanup, evaluator, same);
			requireThat(first.turns().getFirst(), "firstTurn").contains("effects: ");
			requireThat(first.turns(), "turns").isNotEqualTo(second.turns());
			requireThat(first.readOnly(), "readOnly").isNotEqualTo(second.readOnly());
			requireThat(recordName(cleanup, first), "recordName").isEqualTo(recordName(cleanup, second));
		}
	}

	/**
	 * A file that the evaluator can read but that the prompt does not show, because it did not change, is still part of
	 * what the evaluator sees, so a different content asks again.
	 *
	 * @throws IOException if the fixture cannot be prepared
	 */
	// Requirement: R-I211
	@Test
	public void evidenceFileContentIsPartOfTheKey() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path evaluator = cleanup.add(Files.createTempDirectory("evaluator"));
			Variant changed = new Variant().unchanged("The unchanged file now differs.");
			requireThat(request(cleanup, evaluator, changed).turns().getFirst(), "turn").doesNotContain("now differs");
			asksAgainWhenChanged(cleanup, evaluator, changed);
		}
	}

	/**
	 * The limit on the size of a tool's output changes what the evaluator can read, so a different limit asks again.
	 *
	 * @throws IOException if the fixture cannot be prepared
	 */
	// Requirement: R-I211
	@Test
	public void toolOutputTokenLimitIsPartOfTheKey() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path evaluator = cleanup.add(Files.createTempDirectory("evaluator"));
			asksAgainWhenChanged(cleanup, evaluator, new Variant().model(MODEL.withToolOutputTokenLimit(1_000)));
		}
	}

	/**
	 * The assertion's statement is part of the prompt, so a changed statement asks again.
	 *
	 * @throws IOException if the fixture cannot be prepared
	 */
	// Requirement: R-I211
	@Test
	public void statementIsPartOfTheKey() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path evaluator = cleanup.add(Files.createTempDirectory("evaluator"));
			asksAgainWhenChanged(cleanup, evaluator, new Variant().statement(STATEMENT + " It names the file."));
		}
	}

	/**
	 * The rubric paragraph is part of the prompt, so a changed rubric asks again.
	 *
	 * @throws IOException if the fixture cannot be prepared
	 */
	// Requirement: R-I211
	@Test
	public void rubricIsPartOfTheKey() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path evaluator = cleanup.add(Files.createTempDirectory("evaluator"));
			asksAgainWhenChanged(cleanup, evaluator, new Variant().rubric(RUBRIC + " Name the file."));
		}
	}

	/**
	 * The model decides the answer, so a different model asks again.
	 *
	 * @throws IOException if the fixture cannot be prepared
	 */
	// Requirement: R-I211
	@Test
	public void modelIsPartOfTheKey() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path evaluator = cleanup.add(Files.createTempDirectory("evaluator"));
			asksAgainWhenChanged(cleanup, evaluator, new Variant().model(new TrialProfile("other-model", "high")));
		}
	}

	/**
	 * A completed answer that run 1 recorded is read again, without a session, by a second run that stages new
	 * temporary directories for identical inputs. A second run whose evidence file differs starts the session again.
	 *
	 * @throws IOException          if the fixture cannot be prepared
	 * @throws InterruptedException if the test is interrupted
	 */
	// Requirement: R-I211
	@Test
	public void replayOnlyWhenIdentical() throws IOException, InterruptedException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path evaluator = cleanup.add(Files.createTempDirectory("evaluator"));
			Path journal = cleanup.add(Files.createTempDirectory("journal"));
			AtomicInteger started = new AtomicInteger();
			SelectionSessions port = request ->
			{
				int number = started.incrementAndGet();
				Path none = Path.of("none");
				return new SessionResult.Completed(none, List.of(List.of("answer " + number)), none, none, "model", null,
					null, List.of(), "none", List.of());
			};
			SessionRequest first = request(cleanup, evaluator, new Variant());
			SessionResult original = new RecordedSelectionSessions(json, Yielding.fileReplacer(), journal, port).
				run(first);
			requireThat(started.get(), "startedByFirstRun").isEqualTo(1);

			SessionRequest identical = request(cleanup, evaluator, new Variant());
			SessionResult replayed = new RecordedSelectionSessions(json, Yielding.fileReplacer(), journal, port).
				run(identical);
			requireThat(started.get(), "startedBySecondRun").isEqualTo(1);
			requireThat(replayed, "replayed").isEqualTo(original);

			SessionRequest changed = request(cleanup, evaluator, new Variant().unchanged("The unchanged file now differs."));
			SessionResult asked = new RecordedSelectionSessions(json, Yielding.fileReplacer(), journal, port).
				run(changed);
			requireThat(started.get(), "startedByThirdRun").isEqualTo(2);
			requireThat(((SessionResult.Completed) asked).responses(), "asked").isEqualTo(List.of(List.of("answer 2")));
		}
	}

	/**
	 * Checks that a request that changes one input has another key than a request that does not, and that two requests
	 * that change nothing have the same key. The second check keeps this test from passing because every request has a
	 * key of its own.
	 *
	 * @param cleanup deletes the directories that the test creates
	 * @param evaluator the directory that the evaluator sessions work in
	 * @param changed the inputs of the request that differs from the original
	 * @throws IOException if the fixture cannot be prepared
	 */
	private void asksAgainWhenChanged(TemporaryDirectories cleanup, Path evaluator, Variant changed) throws IOException
	{
		String original = recordName(cleanup, request(cleanup, evaluator, new Variant()));
		requireThat(recordName(cleanup, request(cleanup, evaluator, new Variant())), "unchanged").isEqualTo(original);
		requireThat(recordName(cleanup, request(cleanup, evaluator, changed)), "changed").isNotEqualTo(original);
	}

	/**
	 * Returns the name of the file that would hold the recorded session of a request.
	 *
	 * @param cleanup deletes the directories that the test creates
	 * @param request the request
	 * @return the file's name
	 * @throws IOException if the request cannot be reserved
	 */
	private String recordName(TemporaryDirectories cleanup, SessionRequest request) throws IOException
	{
		Path journal = cleanup.add(Files.createTempDirectory("journal"));
		return new RecordedSelectionSessions(json, Yielding.fileReplacer(), journal, session ->
		{
			throw new AssertionError("The test does not run sessions");
		}).reserve(request).record().orElseThrow().getFileName().toString();
	}

	/**
	 * Builds the evaluator request of an actions-scope assertion in new temporary directories, as each run of a
	 * selection does.
	 *
	 * @param cleanup deletes the directories that the test creates
	 * @param evaluator the directory that the evaluator sessions work in, which every run of a campaign shares
	 * @param variant the inputs that the test varies
	 * @return the request
	 * @throws IOException if the fixture cannot be prepared
	 */
	private SessionRequest request(TemporaryDirectories cleanup, Path evaluator, Variant variant) throws IOException
	{
		Path root = cleanup.add(Files.createTempDirectory("key-run"));
		Path rendered = Files.createDirectory(root.resolve("rendered"));
		Path scratch = Files.createDirectory(root.resolve("scratch"));
		Path replies = Files.writeString(root.resolve("replies.json"), """
			[["Checking {{label}}.", "{{label}} found."], ["Location confirmed."]]
			""");
		Path activity = Files.writeString(root.resolve("activity.json"), """
			{
			  "format_version": 1,
			  "entries": [{"type":"tool","entry":{
			    "turn":1,"agent":"root","tool":"Read","input":"{{label}}.txt","command":false,
			    "exit_status":null,"output":"coordinates {{label}}","running":[]
			  }}],
			  "received":["coordinates {{label}}"],
			  "empty_running_results":2
			}
			""");
		Path before = Files.writeString(root.resolve("before.txt"), "Old location {{label}}");
		Path after = Files.writeString(root.resolve("after.txt"), "New location {{label}}");
		Path unchanged = Files.writeString(root.resolve("unchanged.txt"), variant.unchanged);
		RecordedTrial example = AssertionExamples.render(json, DRAWN.turns().size(), CASE, Map.of("replies.json",
			replies, "activity.json", activity, "initial/{{label}}.txt", before, "project/{{label}}.txt", after,
			"initial/unchanged.txt", unchanged, "project/unchanged.txt", unchanged), Set.of("initial", "project"), null,
			rendered);
		// A file that the evaluator cannot read as text is named in the prompt by its path
		Files.write(rendered.resolve("project").resolve("blob.bin"), new byte[]
			{
				0, 1, 2, 3
			});
		Assertion assertion = new Assertion("supports_location", AssertionKind.EFFECT, null, OnToolFailure.FAIL,
			variant.statement, "Evaluate the meaning of the evidence.", EvidenceScope.ACTIONS);
		Requirement requirement = new Requirement("report_location", "Report the location.", "prompt.md", null,
			List.of("incorrect_location"));
		AssertionExampleEvidence evidence = new AssertionExampleEvidence(json, new EvaluatorPrompt(json,
			evaluator));
		AssertionEvaluatorProfile profile = new EvaluatorTemplate(json, variant.model).
			profile(variant.rubric, DECISION_RULE);
		return evidence.request(profile, DRAWN, example, new EvaluatedAssertion(assertion, requirement), scratch);
	}

	/**
	 * The inputs of a request that a test varies.
	 */
	private static final class Variant
	{
		private String statement = STATEMENT;
		private String rubric = RUBRIC;
		private TrialProfile model = MODEL;
		private String unchanged = "A file that the run did not change.";

		/**
		 * Sets the assertion's statement.
		 *
		 * @param text the statement
		 * @return this
		 */
		Variant statement(String text)
		{
			statement = text;
			return this;
		}

		/**
		 * Sets the rubric paragraph.
		 *
		 * @param text the paragraph
		 * @return this
		 */
		Variant rubric(String text)
		{
			rubric = text;
			return this;
		}

		/**
		 * Sets the evaluator's model, effort and tool output limit.
		 *
		 * @param profile the profile
		 * @return this
		 */
		Variant model(TrialProfile profile)
		{
			model = profile;
			return this;
		}

		/**
		 * Sets the content of the file that the run did not change.
		 *
		 * @param text the content
		 * @return this
		 */
		Variant unchanged(String text)
		{
			unchanged = text;
			return this;
		}
	}
}
