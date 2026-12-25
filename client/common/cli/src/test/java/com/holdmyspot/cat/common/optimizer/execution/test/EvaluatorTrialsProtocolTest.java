package com.holdmyspot.cat.common.optimizer.execution.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.campaign.Verdict;
import com.holdmyspot.cat.common.optimizer.contract.EvidenceScope;
import com.holdmyspot.cat.common.optimizer.contract.EvaluatedAssertion;
import com.holdmyspot.cat.common.optimizer.contract.TestCase;
import com.holdmyspot.cat.common.optimizer.evidence.SessionEvidence;
import com.holdmyspot.cat.common.optimizer.execution.EvaluatorTrial;
import com.holdmyspot.cat.common.optimizer.execution.EvaluatorTrialsJob;
import com.holdmyspot.cat.common.optimizer.execution.EvaluatorTrialsProtocol;
import com.holdmyspot.cat.common.optimizer.execution.story.test.FakeStoryExpander;
import com.holdmyspot.cat.common.optimizer.port.SessionRequest;
import com.holdmyspot.cat.common.optimizer.port.SessionResult;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;

import static org.testng.Assert.expectThrows;

/**
 * Tests the evaluator trials that a contract author session writes and that CAT accepts.
 */
public final class EvaluatorTrialsProtocolTest
{
	private final SelectionFixture fixture = new SelectionFixture();
	private final EvaluatorTrialsProtocol protocol = new EvaluatorTrialsProtocol(fixture.json);
	private final List<TestCase> cases = fixture.developmentCases();

	/**
	 * Creates the test.
	 */
	public EvaluatorTrialsProtocolTest()
	{
	}

	/**
	 * Verifies that the evaluator trials that a session writes are at least 40, with at least 3 instances of each class
	 * and of each kind.
	 *
	 * @throws IOException if a directory fails
	 */
	@Test
	public void tuningSessionWritesAtLeast40Trials() throws IOException
	{
		// Requirement: R-L26
		List<EvaluatorTrial> trials = read(fixture.trials(45, cases.size()), EvaluatorTrialsJob.TUNING);
		requireThat(trials.size(), "trials").isEqualTo(45);
		requireThat(trials.getFirst().id(), "id").isEqualTo("t0");
		requireThat(trials.getFirst().trialClass(), "class").isEqualTo(fixture.classes().getFirst());
		requireThat(trials.getFirst().kind(), "kind").isEqualTo(EvaluatorTrial.Kind.CLEAR_PASS);
		requireThat(trials.getFirst().expectedVerdict().name(), "expectedVerdict").isEqualTo("PASS");
		requireThat(read(fixture.trials(40, cases.size()), EvaluatorTrialsJob.TUNING).size(), "exactly40").isEqualTo(40);

		IOException tooFew = expectThrows(IOException.class, () -> read(fixture.trials(39, cases.size()),
			EvaluatorTrialsJob.TUNING));
		requireThat(tooFew.getMessage(), "message").contains("at least 40").contains("39");
	}

	/**
	 * Verifies that a class with fewer than 3 evaluator trials is refused, naming the class.
	 */
	@Test
	public void eachClassNeedsThreeTrials()
	{
		// Requirement: R-L26
		ObjectNode output = fixture.trials(45, cases.size());
		ArrayNode trials = (ArrayNode) output.get("trials");
		// Move all but two trials of off_topic into another class
		int kept = 0;
		for (tools.jackson.databind.JsonNode trial : trials)
		{
			if (!trial.get("class").asString().equals("off_topic"))
				continue;
			kept += 1;
			if (kept > 2)
				((ObjectNode) trial).put("class", "too_long");
		}
		IOException e = expectThrows(IOException.class, () -> read(output, EvaluatorTrialsJob.TUNING));
		requireThat(e.getMessage(), "message").contains("off_topic").contains("at least 3");
	}

	/**
	 * Verifies that a class that the trials leave out is refused, because each boundary class and each behavior needs
	 * at least 3 evaluator trials, whether or not the author used it.
	 */
	@Test
	public void everyAllowedClassNeedsThreeTrials()
	{
		// Requirement: R-L26
		List<String> classes = fixture.classes();
		requireThat(classes.size(), "classes").isGreaterThan(3);
		String left = classes.getLast();
		ObjectNode output = fixture.trials(45, cases.size());
		for (tools.jackson.databind.JsonNode trial : output.get("trials"))
		{
			if (trial.get("class").asString().equals(left))
				((ObjectNode) trial).put("class", classes.getFirst());
		}
		IOException e = expectThrows(IOException.class, () -> read(output, EvaluatorTrialsJob.TUNING));
		requireThat(e.getMessage(), "message").contains("'" + left + "'").contains("0 evaluator trials").
			contains("at least 3");
	}

	/**
	 * Verifies that a kind with fewer than 3 evaluator trials is refused, naming the kind.
	 */
	@Test
	public void eachKindNeedsThreeTrials()
	{
		// Requirement: R-L26
		ObjectNode output = fixture.trials(45, cases.size());
		int kept = 0;
		for (tools.jackson.databind.JsonNode trial : output.get("trials"))
		{
			if (!trial.get("kind").asString().equals("near_boundary"))
				continue;
			kept += 1;
			if (kept > 2)
				((ObjectNode) trial).put("kind", "clear_pass").put("expected_verdict", "pass");
		}
		IOException e = expectThrows(IOException.class, () -> read(output, EvaluatorTrialsJob.TUNING));
		requireThat(e.getMessage(), "message").contains("near_boundary").contains("at least 3");
	}

	/**
	 * Returns each job that needs a spread of evaluator trials, with the number of trials that it accepts and a verdict
	 * that a class is made to lack.
	 *
	 * @return the job, the count and the lacked verdict
	 */
	@DataProvider
	public Object[][] lackedVerdicts()
	{
		return new Object[][]
			{
				{EvaluatorTrialsJob.TUNING, 45, "fail"},
				{EvaluatorTrialsJob.TUNING, 45, "pass"},
				{EvaluatorTrialsJob.ASSERTION_CERTIFICATION, 59, "fail"},
				{EvaluatorTrialsJob.ASSERTION_CERTIFICATION, 59, "pass"}
			};
	}

	/**
	 * Verifies that a set in which a class has no trial of one expected verdict is refused, naming each such class and
	 * the verdict that it lacks.
	 *
	 * @param job    the job
	 * @param count  the number of trials
	 * @param lacked the expected verdict that two classes are made to lack
	 */
	@Test(dataProvider = "lackedVerdicts")
	public void eachClassNeedsBothExpectedVerdicts(EvaluatorTrialsJob job, int count, String lacked)
	{
		// Requirement: R-L26
		String kept = SelectionFixture.opposite(lacked);
		ObjectNode output = fixture.trials(count, cases.size());
		for (tools.jackson.databind.JsonNode trial : output.get("trials"))
		{
			String trialClass = trial.get("class").asString();
			if (trialClass.equals("off_topic") || trialClass.equals("long_input"))
				((ObjectNode) trial).put("kind", "near_boundary").put("expected_verdict", kept);
		}
		IOException e = expectThrows(IOException.class, () -> read(output, job));
		requireThat(e.getMessage(), "message").
			contains("The class 'off_topic' has no evaluator trial with expected verdict " + lacked).
			contains("The class 'long_input' has no evaluator trial with expected verdict " + lacked).
			doesNotContain("'too_long'").doesNotContain("'short_input'");
	}

	/**
	 * Verifies that each session that writes a set of evaluator trials is told that every class needs a trial of each
	 * expected verdict.
	 */
	@Test
	public void authorIsAskedForBothVerdictsOfEachClass()
	{
		// Requirement: R-L26
		for (EvaluatorTrialsJob job : List.of(EvaluatorTrialsJob.TUNING, EvaluatorTrialsJob.ASSERTION_CERTIFICATION))
		{
			SessionRequest request = protocol.request(Path.of("author"), SelectionFixture.AUTHORING, job,
				fixture.evaluated(), fixture.test, cases);
			requireThat(request.turns().getFirst(), job.name()).contains("In each of these classes, write at least one " +
				"evaluator trial that expects `pass` and at least one that expects `fail`.");
		}
	}

	/**
	 * Verifies that a replacement with the other expected verdict than the one that its set needs gets one correction
	 * turn that names the class and the verdict, and that a replacement with the needed verdict gets none.
	 */
	@Test
	public void replacementMissingVerdictIsCorrected()
	{
		// Requirement: R-L27
		String trialClass = fixture.classes().getFirst();
		SessionRequest request = protocol.requestReplacement(Path.of("author"), SelectionFixture.AUTHORING,
			fixture.evaluated(), fixture.test, cases, trialClass, EvaluatorTrial.Kind.NEAR_BOUNDARY,
			Optional.of(Verdict.FAIL));
		ArrayNode passing = fixture.json.createArrayNode();
		passing.add(fixture.trial(7, trialClass, "near_boundary", "pass", cases.size()));
		ArrayNode failing = fixture.json.createArrayNode();
		failing.add(fixture.trial(7, trialClass, "near_boundary", "fail", cases.size()));
		String wrong = fixture.json.writeValueAsString(fixture.json.createObjectNode().set("trials", passing));
		String valid = fixture.json.writeValueAsString(fixture.json.createObjectNode().set("trials", failing));

		ScriptedAuthor.Session corrected = ScriptedAuthor.run(request, List.of(wrong, valid));
		ScriptedAuthor.Session accepted = ScriptedAuthor.run(request, List.of(valid));

		requireThat(request.turns().getFirst(), "request").contains("Its expected verdict is `fail`.");
		requireThat(corrected.sent().size(), "sent").isEqualTo(1);
		requireThat(corrected.sent().getFirst(), "turn").contains("The class '" + trialClass + "' has no other " +
			"evaluator trial with expected verdict fail, so the replacement 't7' must expect fail");
		requireThat(accepted.sent(), "accepted").isEmpty();
	}

	/**
	 * Verifies that the assertion certification job accepts exactly 59 evaluator trials.
	 *
	 * @throws IOException if a directory fails
	 */
	@Test
	public void trialSetNeedsExactly59Trials() throws IOException
	{
		// Requirement: R-L26
		requireThat(read(fixture.trials(59, cases.size()), EvaluatorTrialsJob.ASSERTION_CERTIFICATION).size(), "trials").
			isEqualTo(59);
		for (int count : new int[]{58, 60})
		{
			IOException e = expectThrows(IOException.class, () -> read(fixture.trials(count, cases.size()),
				EvaluatorTrialsJob.ASSERTION_CERTIFICATION));
			requireThat(e.getMessage(), "message").contains("exactly 59");
		}
	}

	/**
	 * Verifies that a trial of a class that is neither a boundary class of the development test cases nor a behavior
	 * of the requirement, of a test case that is not a development test case, and with a verdict that its kind
	 * contradicts is refused.
	 */
	@Test
	public void invalidTrialsAreRefused()
	{
		// Requirement: R-L26
		refused(trial -> trial.put("class", "invented_class"), "invented_class");
		refused(trial -> trial.put("test_case", cases.size() + 1), "test case");
		refused(trial -> trial.put("kind", "clear_pass").put("expected_verdict", "fail"), "clear_pass");
		refused(trial -> trial.put("kind", "clear_fail").put("expected_verdict", "pass"), "clear_fail");
		refused(trial -> trial.put("id", "t1"), "t1");
		refused(trial -> trial.putNull("trial_response"), "trial_response");
		refused(trial -> trial.put("expected_verdict", "maybe"), "expected_verdict");
	}

	/**
	 * Verifies that a trial that repeats another, except for whitespace and letter case, is refused.
	 */
	@Test
	public void repeatedTrialIsRefused()
	{
		// Requirement: R-L26
		ObjectNode output = fixture.trials(45, cases.size());
		ArrayNode trials = (ArrayNode) output.get("trials");
		ObjectNode repeated = ((ObjectNode) trials.get(0)).deepCopy();
		ObjectNode last = (ObjectNode) trials.get(44);
		last.set("trial_response", repeated.get("trial_response"));
		last.put("test_case", repeated.get("test_case").asInt());
		IOException e = expectThrows(IOException.class, () -> read(output, EvaluatorTrialsJob.TUNING));
		requireThat(e.getMessage(), "message").contains("repeats").contains("t0").contains("t44");
	}

	/**
	 * Verifies that a response assertion's trial has no story and no project changes, and that an actions assertion's
	 * trial has a story and project changes and no response, because CAT derives the response from the story.
	 *
	 * @throws IOException if a directory fails
	 */
	@Test
	public void storyMatchesEvidenceScope() throws IOException
	{
		// Requirement: R-I209
		refused(trial -> trial.putArray("trial_story"), "trial_story");
		refused(trial -> trial.putArray("project_changes"), "project_changes");

		EvaluatedAssertion actions = fixture.evaluated(SelectionFixture.ORIGINAL_TEXT, EvidenceScope.ACTIONS);
		ObjectNode valid = fixture.withStory(fixture.trials(45, cases.size()));
		List<EvaluatorTrial> trials = read(valid, EvaluatorTrialsJob.TUNING, actions);
		requireThat(trials.getFirst().story(), "story").isNotNull();
		requireThat(trials.getFirst().responses().getFirst().getFirst(), "response").contains("[t0] Reply number 0");
		requireThat(trials.getFirst().projectChanges().getFirst().path(), "path").isEqualTo("notes.md");
		requireThat(trials.getFirst().projectChanges().getLast().content(), "deleted").isNull();

		ObjectNode withResponse = fixture.withStory(fixture.trials(45, cases.size()));
		((ObjectNode) withResponse.get("trials").get(0)).set("trial_response", fixture.json.createArrayNode().
			add(fixture.json.createArrayNode().add("A reply.")));
		IOException response = expectThrows(IOException.class, () -> read(withResponse, EvaluatorTrialsJob.TUNING,
			actions));
		requireThat(response.getMessage(), "response").contains("trial_response").contains("trial_story");
		IOException missing = expectThrows(IOException.class, () -> read(fixture.trials(45, cases.size()),
			EvaluatorTrialsJob.TUNING, actions));
		requireThat(missing.getMessage(), "missing").contains("trial_story");
		ObjectNode escaping = fixture.withStory(fixture.trials(45, cases.size()));
		((ObjectNode) ((ArrayNode) escaping.get("trials").get(0).get("project_changes")).get(0)).put("path", "../outside");
		IOException outside = expectThrows(IOException.class, () -> read(escaping, EvaluatorTrialsJob.TUNING, actions));
		requireThat(outside.getMessage(), "outside").contains("../outside");
	}

	/**
	 * Verifies that a story that breaks a rule of every harness is refused when CAT reads the trials, naming the trial,
	 * the turn and the step.
	 */
	@Test
	public void storyRulesApplyWhenTrialsAreRead()
	{
		// Requirement: R-I209
		EvaluatedAssertion actions = fixture.evaluated(SelectionFixture.ORIGINAL_TEXT, EvidenceScope.ACTIONS);
		ObjectNode output = fixture.withStory(fixture.trials(45, cases.size()));
		ObjectNode trial = (ObjectNode) output.get("trials").get(2);
		ArrayNode steps = (ArrayNode) trial.get("trial_story").get(0);
		steps.addObject().put("step", "receive_reply").put("child", "ghost").put("text", "x");
		steps.addObject().put("step", "write_message").put("text", "Done.");
		IOException e = expectThrows(IOException.class, () -> read(output, EvaluatorTrialsJob.TUNING, actions));
		requireThat(e.getMessage(), "message").contains("'t2'").contains("turn 1").contains("ghost");
	}

	/**
	 * Verifies that CAT asks every requested harness to expand every trial story once, in one batch, that each harness's
	 * activity is the one that its own expander made, and that asking again for an activity does not expand again.
	 *
	 * @throws IOException if a directory fails
	 */
	@Test
	public void expandsEachStoryForEveryRequestedHarness() throws IOException
	{
		// Requirement: R-I209
		FakeStoryExpander alpha = new FakeStoryExpander("alpha-story-1", 3);
		FakeStoryExpander beta = new FakeStoryExpander("beta-story-1", 4);
		EvaluatorTrialsProtocol expanding = new EvaluatorTrialsProtocol(fixture.json, Map.of("alpha", alpha, "beta",
			beta));
		EvaluatedAssertion actions = fixture.evaluated(SelectionFixture.ORIGINAL_TEXT, EvidenceScope.ACTIONS);
		ObjectNode output = fixture.withStory(fixture.trials(45, cases.size()));

		List<EvaluatorTrial> trials = read(expanding, SelectionFixture.completed(fixture.json.writeValueAsString(output)),
			EvaluatorTrialsJob.TUNING, actions);

		requireThat(alpha.calls().size(), "alphaCalls").isEqualTo(1);
		requireThat(beta.calls().size(), "betaCalls").isEqualTo(1);
		requireThat(alpha.calls().getFirst().size(), "alphaStories").isEqualTo(45);
		requireThat(alpha.calls().getFirst().getFirst().trialId(), "firstId").isEqualTo("t0");
		for (EvaluatorTrial trial : trials)
		{
			SessionEvidence a = expanding.activity("alpha", trial);
			SessionEvidence b = expanding.activity("beta", trial);
			requireThat(((SessionEvidence.Tool) a.entries().getFirst()).output(), "alpha").isEqualTo(alpha.marker());
			requireThat(((SessionEvidence.Tool) b.entries().getFirst()).output(), "beta").isEqualTo(beta.marker());
		}
		requireThat(alpha.calls().size(), "alphaCallsAfter").isEqualTo(1);
		expanding.expand(trials);
		requireThat(beta.calls().size(), "betaCallsAfter").isEqualTo(1);
	}

	/**
	 * Verifies that a harness that cannot record a step makes the author's one correction turn name the harness, the
	 * trial, the turn, the step and the reason, and that the corrected output is the one that CAT reads.
	 *
	 * @throws IOException if a directory fails
	 */
	@Test
	public void refusalNamesHarnessAndStep() throws IOException
	{
		// Requirement: R-I209
		FakeStoryExpander alpha = new FakeStoryExpander("alpha-story-1", 3);
		FakeStoryExpander beta = new FakeStoryExpander("beta-story-1", 4).refusing("t3", "it records no child");
		EvaluatorTrialsProtocol expanding = new EvaluatorTrialsProtocol(fixture.json, Map.of("alpha", alpha, "beta",
			beta));
		EvaluatedAssertion actions = fixture.evaluated(SelectionFixture.ORIGINAL_TEXT, EvidenceScope.ACTIONS);
		SessionRequest request = expanding.request(Path.of("author"), SelectionFixture.AUTHORING,
			EvaluatorTrialsJob.TUNING, actions, fixture.test, cases);
		String refused = fixture.json.writeValueAsString(fixture.withStory(fixture.trials(45, cases.size())));
		FakeStoryExpander accepting = new FakeStoryExpander("beta-story-1", 4);
		ObjectNode corrected = fixture.withStory(fixture.trials(45, cases.size()));
		((ObjectNode) corrected.get("trials").get(3)).put("id", "t3_again");
		String valid = fixture.json.writeValueAsString(corrected);

		ScriptedAuthor.Session session = ScriptedAuthor.run(request, List.of(refused, valid));

		requireThat(session.sent().size(), "sent").isEqualTo(1);
		requireThat(session.sent().getFirst(), "turn").contains("beta").contains("'t3'").contains("turn 1").
			contains("step 1").contains("it records no child").contains("complete corrected output").
			doesNotContain("alpha");
		IOException e = expectThrows(IOException.class, () -> read(expanding, SelectionFixture.completed(refused),
			EvaluatorTrialsJob.TUNING, actions));
		requireThat(e.getMessage(), "message").contains("beta").contains("'t3'").contains("it records no child");
		requireThat(read(new EvaluatorTrialsProtocol(fixture.json, Map.of("alpha", alpha, "beta", accepting)),
			session.result(), EvaluatorTrialsJob.TUNING, actions).size(), "corrected").isEqualTo(45);
	}

	/**
	 * Verifies that two trials that have the same response but different stories are not repeats of one another, and
	 * that two trials that have the same story are.
	 *
	 * @throws IOException if a directory fails
	 */
	@Test
	public void repeatDetectionReadsTheStory() throws IOException
	{
		// Requirement: R-I209
		EvaluatedAssertion actions = fixture.evaluated(SelectionFixture.ORIGINAL_TEXT, EvidenceScope.ACTIONS);
		ObjectNode different = fixture.withStory(fixture.trials(45, cases.size()));
		ArrayNode trials = (ArrayNode) different.get("trials");
		ObjectNode first = (ObjectNode) trials.get(0);
		ObjectNode last = (ObjectNode) trials.get(44);
		last.put("test_case", first.get("test_case").asInt());
		last.set("trial_story", first.get("trial_story").deepCopy());
		IOException repeated = expectThrows(IOException.class, () -> read(different, EvaluatorTrialsJob.TUNING, actions));
		requireThat(repeated.getMessage(), "message").contains("repeats").contains("t0").contains("t44");

		ObjectNode distinct = fixture.withStory(fixture.trials(45, cases.size()));
		ArrayNode distinctTrials = (ArrayNode) distinct.get("trials");
		ObjectNode firstDistinct = (ObjectNode) distinctTrials.get(0);
		ObjectNode lastDistinct = (ObjectNode) distinctTrials.get(44);
		lastDistinct.put("test_case", firstDistinct.get("test_case").asInt());
		ArrayNode story = (ArrayNode) firstDistinct.get("trial_story").deepCopy();
		((ObjectNode) story.get(0).get(0)).put("command", "cat other.md");
		lastDistinct.set("trial_story", story);
		requireThat(read(distinct, EvaluatorTrialsJob.TUNING, actions).size(), "trials").isEqualTo(45);
	}

	/**
	 * Verifies that an expander that returns an activity that is not in CAT's activity form stops the work with an
	 * error that names the harness and the form, and that the author gets no correction turn for it.
	 */
	@Test
	public void defectiveExpansionStopsWithoutCorrection()
	{
		// Requirement: R-I209
		FakeStoryExpander defective = new FakeStoryExpander("defective-story-1", 5).defective();
		EvaluatorTrialsProtocol expanding = new EvaluatorTrialsProtocol(fixture.json, Map.of("alpha",
			new FakeStoryExpander("alpha-story-1", 3), "gamma", defective));
		EvaluatedAssertion actions = fixture.evaluated(SelectionFixture.ORIGINAL_TEXT, EvidenceScope.ACTIONS);
		SessionRequest request = expanding.request(Path.of("author"), SelectionFixture.AUTHORING,
			EvaluatorTrialsJob.TUNING, actions, fixture.test, cases);
		String answer = fixture.json.writeValueAsString(fixture.withStory(fixture.trials(45, cases.size())));

		UncheckedIOException e = expectThrows(UncheckedIOException.class, () -> ScriptedAuthor.run(request,
			List.of(answer, answer)));
		requireThat(e.getMessage(), "message").contains("gamma").contains("defective-story-1");
		UncheckedIOException again = expectThrows(UncheckedIOException.class, () -> read(expanding,
			SelectionFixture.completed(answer), EvaluatorTrialsJob.TUNING, actions));
		requireThat(again.getMessage(), "message").contains("gamma").contains("defective-story-1");
	}

	/**
	 * Verifies that the schema of the assertion certification job fixes the count at 59 and the tuning job's schema asks
	 * for at least 40.
	 */
	@Test
	public void schemaCarriesTheJobsCount()
	{
		// Requirement: R-L26
		requireThat(fixture.json.readTree(EvaluatorTrialsProtocol.resultSchema(EvaluatorTrialsJob.TUNING)).
			get("properties").get("trials").get("minItems").asInt(), "tuningMinimum").isEqualTo(40);
		tools.jackson.databind.JsonNode assertionCertification = fixture.json.readTree(EvaluatorTrialsProtocol.
			resultSchema(EvaluatorTrialsJob.ASSERTION_CERTIFICATION)).get("properties").get("trials");
		requireThat(assertionCertification.get("minItems").asInt(), "minimum").isEqualTo(59);
		requireThat(assertionCertification.get("maxItems").asInt(), "maximum").isEqualTo(59);
	}

	/**
	 * Returns the requests of the three sessions that write evaluator trials, with the job that each one does and the
	 * trials that a valid answer holds.
	 *
	 * @return each request's name, its request and the job
	 */
	@DataProvider
	public Object[][] authorRequests()
	{
		EvaluatedAssertion assertion = fixture.evaluated();
		Path directory = Path.of("author");
		return new Object[][]
			{
				{"tuning", protocol.request(directory, SelectionFixture.AUTHORING, EvaluatorTrialsJob.TUNING, assertion,
					fixture.test, cases), EvaluatorTrialsJob.TUNING, 45},
				{"replacementSet", protocol.requestReplacementSet(directory, SelectionFixture.AUTHORING,
					EvaluatorTrialsJob.ASSERTION_CERTIFICATION, assertion, fixture.test, cases, List.of("Altered text.")),
					EvaluatorTrialsJob.ASSERTION_CERTIFICATION, 59},
				{"replacement", protocol.requestReplacement(directory, SelectionFixture.AUTHORING, assertion, fixture.test,
					cases, fixture.classes().getFirst(), EvaluatorTrial.Kind.CLEAR_PASS, Optional.empty()),
						EvaluatorTrialsJob.REPLACEMENT, 1}
			};
	}

	/**
	 * Verifies that an author whose first output CAT refuses receives that refusal, word for word, as one more turn of
	 * the same session, and that the corrected output is the one that CAT reads.
	 *
	 * @param name    the request's name
	 * @param request the request
	 * @param job     the job that the request asks for
	 * @param count   the number of trials that a valid answer holds
	 * @throws IOException if a directory fails
	 */
	@Test(dataProvider = "authorRequests")
	public void refusedOutputGetsOneCorrectionTurn(String name, SessionRequest request, EvaluatorTrialsJob job, int count)
		throws IOException
	{
		// Requirement: R-L37
		String refused = flatTrialResponse(count);
		String refusal = expectThrows(IOException.class, () -> read(SelectionFixture.completed(refused), job)).
			getMessage();
		String valid = fixture.json.writeValueAsString(fixture.trials(count, cases.size()));

		ScriptedAuthor.Session session = ScriptedAuthor.run(request, List.of(refused, valid));

		requireThat(session.sent().size(), name).isEqualTo(1);
		requireThat(session.sent().getFirst(), name).contains(refusal).contains("complete corrected output").
			doesNotContain("{{");
		requireThat(read(session.result(), job).size(), name).isEqualTo(count);
	}

	/**
	 * Verifies that an author whose corrected output CAT also refuses gets no second correction, and that the refusal
	 * is the one that CAT raised for the output without a correction turn.
	 *
	 * @param name    the request's name
	 * @param request the request
	 * @param job     the job that the request asks for
	 * @param count   the number of trials that a valid answer holds
	 */
	@Test(dataProvider = "authorRequests")
	public void refusedTwiceKeepsTheUsualRefusal(String name, SessionRequest request, EvaluatorTrialsJob job,
		int count)
	{
		// Requirement: R-L37
		String refused = flatTrialResponse(count);
		String refusal = expectThrows(IOException.class, () -> read(SelectionFixture.completed(refused), job)).
			getMessage();

		ScriptedAuthor.Session session = ScriptedAuthor.run(request, List.of(refused, refused, refused));

		requireThat(session.sent().size(), name).isEqualTo(1);
		IOException e = expectThrows(IOException.class, () -> read(session.result(), job));
		requireThat(e.getMessage(), name).isEqualTo(refusal);
	}

	/**
	 * Verifies that a valid first output gets no correction turn.
	 *
	 * @param name    the request's name
	 * @param request the request
	 * @param job     the job that the request asks for
	 * @param count   the number of trials that a valid answer holds
	 * @throws IOException if a directory fails
	 */
	@Test(dataProvider = "authorRequests")
	public void validOutputGetsNoCorrectionTurn(String name, SessionRequest request, EvaluatorTrialsJob job, int count)
		throws IOException
	{
		// Requirement: R-L37
		String valid = fixture.json.writeValueAsString(fixture.trials(count, cases.size()));

		ScriptedAuthor.Session session = ScriptedAuthor.run(request, List.of(valid));

		requireThat(session.sent(), name).isEmpty();
		requireThat(session.result().responses().size(), name).isEqualTo(1);
		requireThat(read(session.result(), job).size(), name).isEqualTo(count);
	}

	/**
	 * Verifies that an author whose trial answers more turns than the prompt test has receives one correction turn that
	 * names every such trial, and that the corrected output is the one that CAT reads. The correction names every trial
	 * because one correction turn is all that the author gets.
	 *
	 * @param name    the request's name
	 * @param request the request
	 * @param job     the job that the request asks for
	 * @param count   the number of trials that a valid answer holds
	 * @throws IOException if a directory fails
	 */
	@Test(dataProvider = "authorRequests")
	public void wrongTurnCountGetsCorrectionTurn(String name, SessionRequest request, EvaluatorTrialsJob job,
		int count) throws IOException
	{
		// Requirement: R-I191
		ObjectNode wrong = fixture.trials(count, cases.size());
		ArrayNode trials = (ArrayNode) wrong.get("trials");
		addSecondTurn((ObjectNode) trials.get(0));
		String lastId = trials.get(count - 1).get("id").asString();
		if (count > 1)
			addSecondTurn((ObjectNode) trials.get(count - 1));
		String valid = fixture.json.writeValueAsString(fixture.trials(count, cases.size()));

		ScriptedAuthor.Session session = ScriptedAuthor.run(request,
			List.of(fixture.json.writeValueAsString(wrong), valid));

		requireThat(session.sent().size(), name).isEqualTo(1);
		String turn = session.sent().getFirst();
		requireThat(turn, name).contains("The evaluator trial 't0' has 2 turns of trial_response, but the prompt test " +
			"has 1").contains("complete corrected output");
		requireThat(turn, name).contains("'" + lastId + "'");
		requireThat(read(session.result(), job).size(), name).isEqualTo(count);
	}

	/**
	 * Adds a second turn to a trial's response.
	 *
	 * @param trial the trial
	 */
	private void addSecondTurn(ObjectNode trial)
	{
		((ArrayNode) trial.get("trial_response")).addArray().add("A second turn.");
	}

	/**
	 * Returns an output whose trial 20 writes its trial_response as a flat list of strings.
	 *
	 * @param count the number of trials
	 * @return the output
	 */
	private String flatTrialResponse(int count)
	{
		ObjectNode output = fixture.trials(count, cases.size());
		ArrayNode flat = fixture.json.createArrayNode();
		flat.add("A reply.");
		if (count > 19)
			((ObjectNode) output.get("trials").get(19)).set("trial_response", flat);
		else
			((ObjectNode) output.get("trials").get(0)).set("trial_response", flat);
		return fixture.json.writeValueAsString(output);
	}

	/**
	 * Verifies that a change to the first trial is refused with a message that contains a fragment.
	 *
	 * @param change   changes the first trial
	 * @param fragment what the message names
	 */
	private void refused(Consumer<ObjectNode> change, String fragment)
	{
		ObjectNode output = fixture.trials(45, cases.size());
		change.accept((ObjectNode) output.get("trials").get(0));
		IOException e = expectThrows(IOException.class, () -> read(output, EvaluatorTrialsJob.TUNING));
		requireThat(e.getMessage(), "message").contains(fragment);
	}

	/**
	 * Reads an output for the fixture's response assertion.
	 *
	 * @param output the output
	 * @param job    the job
	 * @return the trials
	 * @throws IOException if CAT refuses the output
	 */
	private List<EvaluatorTrial> read(ObjectNode output, EvaluatorTrialsJob job) throws IOException
	{
		return read(output, job, fixture.evaluated());
	}

	/**
	 * Reads an output.
	 *
	 * @param output    the output
	 * @param job       the job
	 * @param assertion the assertion
	 * @return the trials
	 * @throws IOException if CAT refuses the output
	 */
	private List<EvaluatorTrial> read(ObjectNode output, EvaluatorTrialsJob job, EvaluatedAssertion assertion)
		throws IOException
	{
		return read(SelectionFixture.completed(fixture.json.writeValueAsString(output)), job, assertion);
	}

	/**
	 * Reads a completed session of the response assertion the way that selection reads it: a tuning job refuses a
	 * trial that repeats another, and the other jobs set it apart.
	 *
	 * @param result the session
	 * @param job    the job
	 * @return the trials
	 * @throws IOException if CAT refuses the output
	 */
	private List<EvaluatorTrial> read(SessionResult.Completed result, EvaluatorTrialsJob job) throws IOException
	{
		return read(result, job, fixture.evaluated());
	}

	/**
	 * Reads a completed session the way that selection reads it: a tuning job refuses a trial that repeats another, and
	 * the other jobs set it apart.
	 *
	 * @param result    the session
	 * @param job       the job
	 * @param assertion the assertion
	 * @return the trials
	 * @throws IOException if CAT refuses the output
	 */
	private List<EvaluatorTrial> read(SessionResult.Completed result, EvaluatorTrialsJob job,
		EvaluatedAssertion assertion) throws IOException
	{
		return read(protocol, result, job, assertion);
	}

	/**
	 * Reads a completed session with a protocol, the way that selection reads it.
	 *
	 * @param reading   the protocol
	 * @param result    the session
	 * @param job       the job
	 * @param assertion the assertion
	 * @return the trials
	 * @throws IOException if CAT refuses the output
	 */
	private List<EvaluatorTrial> read(EvaluatorTrialsProtocol reading, SessionResult.Completed result,
		EvaluatorTrialsJob job, EvaluatedAssertion assertion) throws IOException
	{
		if (job == EvaluatorTrialsJob.TUNING)
			return reading.read(result, job, assertion, cases);
		return reading.readRepeating(result, job, assertion, cases, List.of()).trials();
	}
}
