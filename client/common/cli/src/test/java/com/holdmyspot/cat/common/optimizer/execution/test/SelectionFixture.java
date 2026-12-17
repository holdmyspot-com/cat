package com.holdmyspot.cat.common.optimizer.execution.test;

import com.holdmyspot.cat.common.fakes.test.ManualClock;
import com.holdmyspot.cat.common.optimizer.contract.Assertion;
import com.holdmyspot.cat.common.optimizer.contract.AssertionEvaluatorProfile;
import com.holdmyspot.cat.common.optimizer.contract.AssertionEvaluatorTierResolution;
import com.holdmyspot.cat.common.optimizer.contract.AssertionKind;
import com.holdmyspot.cat.common.optimizer.contract.EvidenceScope;
import com.holdmyspot.cat.common.optimizer.contract.EvaluatedAssertion;
import com.holdmyspot.cat.common.optimizer.contract.MappedAssertion;
import com.holdmyspot.cat.common.optimizer.contract.OnToolFailure;
import com.holdmyspot.cat.common.optimizer.contract.Part;
import com.holdmyspot.cat.common.optimizer.contract.PromptTest;
import com.holdmyspot.cat.common.optimizer.contract.Requirement;
import com.holdmyspot.cat.common.optimizer.contract.RiskRank;
import com.holdmyspot.cat.common.optimizer.contract.Split;
import com.holdmyspot.cat.common.optimizer.contract.TestCase;
import com.holdmyspot.cat.common.optimizer.contract.TestValue;
import com.holdmyspot.cat.common.optimizer.contract.TrialProfile;
import com.holdmyspot.cat.common.optimizer.contract.VariableDeclaration;
import com.holdmyspot.cat.common.optimizer.execution.SelectionHarness;
import com.holdmyspot.cat.common.optimizer.execution.SelectionSessions;
import com.holdmyspot.cat.common.optimizer.execution.prompt.EvaluatorPrompt;
import com.holdmyspot.cat.common.optimizer.execution.story.StoryExpander;
import com.holdmyspot.cat.common.optimizer.execution.story.test.FakeStoryExpander;
import com.holdmyspot.cat.common.optimizer.port.AssertionEvaluatorTiers;
import com.holdmyspot.cat.common.optimizer.port.SessionRequest;
import com.holdmyspot.cat.common.optimizer.port.SessionResult;
import com.holdmyspot.cat.common.optimizer.proposal.EvaluatorTemplate;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * The prompt test, assertion, tiers and evaluator trials that the evaluator selection tests share.
 */
final class SelectionFixture
{
	static final String ASSERTION_ID = "short_answer";
	static final String ORIGINAL_TEXT = "The answer is short.";
	static final int TRIALS = 45;
	static final int REPLACEMENT_BASE = 10_000;
	static final TrialProfile AUTHORING = new TrialProfile("author-model", "high");
	static final Map<String, String> TIER_MODELS = Map.of("assertion-evaluator-low", "model-low",
		"assertion-evaluator-medium", "model-medium", "assertion-evaluator-high", "model-high",
		"assertion-evaluator-xhigh", "model-xhigh");
	private static final List<String> LETTERS = List.of("a", "b", "c", "d", "e", "f", "g", "h", "i", "j", "k", "l");
	private static final List<String> BOUNDARY_CLASSES = List.of("short_input", "long_input", "empty_input");
	final JsonMapper json = JsonMapper.builder().build();
	final ManualClock clock = new ManualClock(Instant.parse("2026-12-08T09:00:00Z"));
	final Requirement requirement = new Requirement("explain_briefly", "Explain the topic briefly.", "prompt.md", null,
		List.of("too_long", "off_topic"));
	final PromptTest test;
	private final List<TestCase> cases;
	final Split split = new Split(7);
	final AssertionEvaluatorTiers tiers = agent ->
		Optional.of(new AssertionEvaluatorTierResolution(agent, TIER_MODELS.get(agent), "high"));
	final AssertionEvaluatorProfile evaluator = new EvaluatorTemplate(json, new TrialProfile("unused-model", "high")).
		profile("Decide the assertion.", "Pass only when the evidence supports the assertion.");

	/**
	 * Returns the tiers of a harness whose evaluator models are named after the harness.
	 *
	 * @param name the harness's name
	 * @return the tiers, which resolve {@code assertion-evaluator-low} to the model {@code <name>-low}
	 */
	static AssertionEvaluatorTiers tiersOf(String name)
	{
		return agent -> Optional.of(new AssertionEvaluatorTierResolution(agent,
			name + "-" + agent.substring("assertion-evaluator-".length()), "high"));
	}

	/**
	 * Returns a harness that runs its assertion evaluator sessions in some sessions.
	 *
	 * @param name     the harness's name
	 * @param tiers    the harness's assertion evaluator tiers
	 * @param sessions runs the harness's assertion evaluator sessions
	 * @param root     an existing directory that receives the harness's evaluator directory
	 * @return the harness
	 * @throws IOException if the directory cannot be created
	 */
	SelectionHarness harness(String name, AssertionEvaluatorTiers tiers, SelectionSessions sessions, Path root)
		throws IOException
	{
		return harness(name, tiers, sessions, root, new FakeStoryExpander("fake-story-1", 1));
	}

	/**
	 * Returns a harness that runs its assertion evaluator sessions in some sessions and expands trial stories with an
	 * expander.
	 *
	 * @param name     the harness's name
	 * @param tiers    the harness's assertion evaluator tiers
	 * @param sessions runs the harness's assertion evaluator sessions
	 * @param root     an existing directory that receives the harness's evaluator directory
	 * @param expander expands the stories of the trials that the harness evaluates
	 * @return the harness
	 * @throws IOException if the directory cannot be created
	 */
	SelectionHarness harness(String name, AssertionEvaluatorTiers tiers, SelectionSessions sessions, Path root,
		StoryExpander expander) throws IOException
	{
		Path directory = Files.createDirectory(root.resolve(name + "-evaluator"));
		return new SelectionHarness(name, new EvaluatorPrompt(json, directory), evaluator, tiers, sessions, expander);
	}

	/**
	 * Creates the fixture.
	 */
	SelectionFixture()
	{
		List<TestCase> cases = new ArrayList<>();
		for (int i = 0; i < LETTERS.size(); ++i)
		{
			String subject = "subject-" + LETTERS.get(i);
			cases.add(new TestCase(Map.of("topic", new TestValue.Text(subject)), "Explains " + subject,
				BOUNDARY_CLASSES.get(i % BOUNDARY_CLASSES.size())));
		}
		this.cases = List.copyOf(cases);
		this.test = test("brief_answer", ORIGINAL_TEXT);
	}

	/**
	 * Returns a prompt test that has the fixture's requirement and test cases and one evaluated assertion.
	 *
	 * @param id   the prompt test's identifier
	 * @param text the text of the prompt test's assertion, whose identifier is {@link #ASSERTION_ID}
	 * @return the prompt test
	 */
	PromptTest test(String id, String text)
	{
		return new PromptTest(id, new RiskRank(1), List.of(requirement.id()), List.of(),
			"Applies whenever the user asks for an explanation.", List.of("Explain {{topic}}."), Duration.ofMinutes(5),
			"Explains the topic in a few sentences.", List.of(), List.of(new VariableDeclaration("topic", "The topic")),
			List.of(), cases, List.of(new MappedAssertion(assertion(text, EvidenceScope.RESPONSE),
				requirement.id())), List.of(), List.of());
	}

	/**
	 * Returns the assertion with a text.
	 *
	 * @param text  the text
	 * @param scope the evidence scope
	 * @return the assertion
	 */
	static Assertion assertion(String text, EvidenceScope scope)
	{
		return new Assertion(ASSERTION_ID, AssertionKind.EFFECT, null, OnToolFailure.FAIL, text,
			"No tool can say what short means for this answer.", scope);
	}

	/**
	 * Returns the evaluated assertion with its original text and the response scope.
	 *
	 * @return the assertion
	 */
	EvaluatedAssertion evaluated()
	{
		return evaluated(ORIGINAL_TEXT, EvidenceScope.RESPONSE);
	}

	/**
	 * Returns the evaluated assertion.
	 *
	 * @param text  the text
	 * @param scope the evidence scope
	 * @return the assertion
	 */
	EvaluatedAssertion evaluated(String text, EvidenceScope scope)
	{
		return new EvaluatedAssertion(assertion(text, scope), requirement);
	}

	/**
	 * Returns the development test cases.
	 *
	 * @return the cases
	 */
	List<TestCase> developmentCases()
	{
		return split.testCases(test, Part.DEVELOPMENT);
	}

	/**
	 * Returns the held-out test cases.
	 *
	 * @return the cases
	 */
	List<TestCase> heldOutCases()
	{
		return split.testCases(test, Part.HELD_OUT);
	}

	/**
	 * Returns the expected verdict of a trial that the author builds.
	 *
	 * @param index the trial's number
	 * @return {@code pass} or {@code fail}
	 */
	static String expected(int index)
	{
		return switch (kind(index))
		{
			case "clear_pass" -> "pass";
			case "clear_fail" -> "fail";
			default ->
			{
				if (index % 2 == 0)
					yield "pass";
				yield "fail";
			}
		};
	}

	/**
	 * Returns the kind of a trial that the author builds.
	 *
	 * @param index the trial's number
	 * @return the kind
	 */
	static String kind(int index)
	{
		return List.of("clear_pass", "clear_fail", "near_boundary").get((index / 3) % 3);
	}

	/**
	 * Returns the classes that an evaluator trial may name: the boundary classes of the development test cases and the
	 * behaviors of the requirement.
	 *
	 * @return the classes
	 */
	List<String> classes()
	{
		Set<String> classes = new LinkedHashSet<>();
		for (TestCase testCase : developmentCases())
			classes.add(testCase.boundaryClass());
		classes.addAll(requirement.behaviors());
		return List.copyOf(classes);
	}

	/**
	 * Returns the evaluator trials that an author writes for a response assertion: every class that a trial may name with
	 * the same number of trials, and each kind in each class.
	 *
	 * @param count the number of trials
	 * @param cases the number of development test cases
	 * @return the trials
	 */
	ObjectNode trials(int count, int cases)
	{
		return trials(0, count, cases);
	}

	/**
	 * Returns the assertion tuning trials that an author writes for a response assertion, numbered from a base.
	 *
	 * @param base  the number of the first trial, a multiple of 100
	 * @param count the number of trials
	 * @param cases the number of development test cases
	 * @return the trials
	 */
	ObjectNode trials(int base, int count, int cases)
	{
		ArrayNode trials = json.createArrayNode();
		List<String> classes = classes();
		for (int i = 0; i < count; ++i)
			trials.add(trial(base + i, classes.get(i % classes.size()), kind(i), expected(i), cases));
		return json.createObjectNode().set("trials", trials);
	}

	/**
	 * Returns the expected verdict of any trial that the fake author writes: a tuning trial, an assertion
	 * assertion certification trial or a replacement.
	 *
	 * @param number the trial's number, as its response carries it
	 * @return {@code pass} or {@code fail}
	 */
	static String expectedOf(int number)
	{
		if (number >= REPLACEMENT_BASE)
		{
			if (number % 10 == 1)
				return "fail";
			return "pass";
		}
		return expected(number % 100);
	}

	/**
	 * Returns the other verdict.
	 *
	 * @param verdict {@code pass} or {@code fail}
	 * @return the other one
	 */
	static String opposite(String verdict)
	{
		if (verdict.equals("pass"))
			return "fail";
		return "pass";
	}

	/**
	 * Returns the trials of assertion certification that an author writes for a response assertion, numbered from a base.
	 *
	 * @param base  the number of the first trial
	 * @param count the number of trials
	 * @param cases the number of development test cases
	 * @return the trials, spread over the classes and kinds in the way that {@link #trials} spreads them
	 */
	ObjectNode assertionCertification(int base, int count, int cases)
	{
		ArrayNode trials = json.createArrayNode();
		List<String> classes = classes();
		for (int i = 0; i < count; ++i)
			trials.add(trial(base + i, classes.get(i % classes.size()), kind(i), expected(i), cases));
		return json.createObjectNode().set("trials", trials);
	}

	/**
	 * Returns the one trial that an author writes in place of another.
	 *
	 * @param position   how many replacements were written before it
	 * @param trialClass the class that the replacement must have
	 * @param kind       the kind that the replacement must have
	 * @param cases      the number of development test cases
	 * @return the trial, numbered {@code 10000 + 10 * position + k}, where {@code k} is 0 for clear_pass, 1 for
	 *   clear_fail and 2 for near_boundary
	 */
	ObjectNode replacement(int position, String trialClass, String kind, int cases)
	{
		int offset = List.of("clear_pass", "clear_fail", "near_boundary").indexOf(kind);
		int number = REPLACEMENT_BASE + 10 * position + offset;
		ArrayNode trials = json.createArrayNode();
		trials.add(trial(number, trialClass, kind, expectedOf(number), cases));
		return json.createObjectNode().set("trials", trials);
	}

	/**
	 * Returns one evaluator trial for a response assertion.
	 *
	 * @param index      the trial's number, which its response carries as {@code [t<number>]}
	 * @param trialClass the trial's class
	 * @param kind       the trial's kind
	 * @param verdict    the trial's expected verdict
	 * @param cases      the number of development test cases
	 * @return the trial
	 */
	ObjectNode trial(int index, String trialClass, String kind, String verdict, int cases)
	{
		ObjectNode trial = json.createObjectNode();
		trial.put("id", "t" + index).put("test_case", 1 + index % cases).put("class", trialClass).put("kind", kind).
			put("expected_verdict", verdict).put("intent", "Intent number " + index + ".");
		ArrayNode turns = trial.putArray("trial_response");
		turns.addArray().add("[t" + index + "] Reply number " + index + " about " + "x".repeat(1 + index % 7) + ".");
		trial.putNull("trial_story");
		trial.putNull("project_changes");
		return trial;
	}

	/**
	 * Gives each trial of an author's output the story of an actions assertion's trial: a read of {@code notes.md} and
	 * the response's messages, a changed {@code notes.md} and a deleted {@code old.md}. The trial's response is null,
	 * because CAT derives it from the story.
	 *
	 * @param output the output
	 * @return the output
	 */
	ObjectNode withStory(ObjectNode output)
	{
		for (JsonNode node : output.get("trials"))
		{
			ObjectNode trial = (ObjectNode) node;
			ArrayNode story = json.createArrayNode();
			for (JsonNode turn : trial.get("trial_response"))
			{
				ArrayNode steps = story.addArray();
				steps.addObject().put("step", "run_command").put("command", "cat notes.md").put("output", "text");
				for (JsonNode message : turn)
					steps.addObject().put("step", "write_message").put("text", message.asString());
			}
			trial.putNull("trial_response");
			trial.set("trial_story", story);
			ArrayNode changes = trial.putArray("project_changes");
			changes.addObject().put("path", "notes.md").put("content", "changed");
			changes.addObject().put("path", "old.md").putNull("content");
		}
		return output;
	}

	/**
	 * Orders the trials of an author's output by class, as an author that writes the trials class by class does.
	 *
	 * @param output the output
	 * @return the output
	 */
	ObjectNode byClass(ObjectNode output)
	{
		List<String> classes = classes();
		List<JsonNode> sorted = new ArrayList<>();
		output.get("trials").forEach(sorted::add);
		sorted.sort(Comparator.comparingInt(trial -> classes.indexOf(trial.get("class").asString())));
		ArrayNode array = json.createArrayNode();
		array.addAll(sorted);
		output.set("trials", array);
		return output;
	}

	/**
	 * Returns a completed session whose final message is a text.
	 *
	 * @param message the final message
	 * @return the result
	 */
	static SessionResult.Completed completed(String message)
	{
		Path none = Path.of("none");
		return new SessionResult.Completed(none, List.of(List.of(message)), none, none, "model", null, null, List.of(),
			"none", List.of());
	}

	/**
	 * Returns the assertion evaluator's final message.
	 *
	 * @param verdict the verdict, {@code pass} or {@code fail}
	 * @return the message
	 */
	String verdictMessage(String verdict)
	{
		ObjectNode item = json.createObjectNode().put("id", ASSERTION_ID).put("verdict", verdict).
			put("rationale", "The evidence decides it.");
		if (verdict.equals("fail"))
			item.put("behavior", "too_long");
		else
			item.putNull("behavior");
		ObjectNode message = json.createObjectNode();
		message.putArray("assertions").add(item);
		return json.writeValueAsString(message);
	}

	/**
	 * Returns the models of the assertion evaluator sessions among some requests, in order.
	 *
	 * @param requests the requests
	 * @return the models
	 */
	static List<String> evaluatorModels(List<SessionRequest> requests)
	{
		return requests.stream().filter(request -> request.role() == com.holdmyspot.cat.common.optimizer.port.
			SessionRole.EVALUATOR).map(request -> request.profile().model()).toList();
	}
}
