package com.holdmyspot.cat.common.optimizer.execution;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.campaign.Verdict;
import com.holdmyspot.cat.common.optimizer.contract.AssertionExamples;
import com.holdmyspot.cat.common.optimizer.contract.EvidenceScope;
import com.holdmyspot.cat.common.optimizer.contract.EvaluatedAssertion;
import com.holdmyspot.cat.common.optimizer.contract.Part;
import com.holdmyspot.cat.common.optimizer.contract.PromptTest;
import com.holdmyspot.cat.common.optimizer.contract.SchemaValidator;
import com.holdmyspot.cat.common.optimizer.contract.TestCase;
import com.holdmyspot.cat.common.optimizer.contract.TestWorkspace;
import com.holdmyspot.cat.common.optimizer.contract.TrialProfile;
import com.holdmyspot.cat.common.optimizer.evidence.SessionEvidence;
import com.holdmyspot.cat.common.optimizer.execution.story.IdentifiedStory;
import com.holdmyspot.cat.common.optimizer.execution.story.StoryExpander;
import com.holdmyspot.cat.common.optimizer.execution.story.StoryExpansion;
import com.holdmyspot.cat.common.optimizer.execution.story.TrialStory;
import com.holdmyspot.cat.common.optimizer.execution.story.TrialStoryReader;
import com.holdmyspot.cat.common.optimizer.execution.prompt.EvaluatorTrialsPrompt;
import com.holdmyspot.cat.common.optimizer.port.FollowUp;
import com.holdmyspot.cat.common.optimizer.port.SessionRequest;
import com.holdmyspot.cat.common.optimizer.port.SessionResult;
import com.holdmyspot.cat.common.optimizer.port.SessionRole;
import com.holdmyspot.cat.common.optimizer.proposal.JsonResponse;
import com.holdmyspot.cat.common.optimizer.proposal.PromptTemplate;
import com.holdmyspot.cat.common.optimizer.report.EnumNames;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Builds the contract author's request to write evaluator trials for one evaluated assertion, and reads and checks the
 * evaluator trials that its final response holds.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 */
public final class EvaluatorTrialsProtocol
{
	private static final String SCHEMA_RESOURCE = "/optimizer/evaluator-selection/evaluator-trials.schema.json";
	private static final Duration TIME_LIMIT = Duration.ofMinutes(30);
	private static final int MINIMUM_PER_GROUP = 3;
	private final JsonMapper json;
	private final EvaluatorTrialsPrompt prompt;
	private final JsonResponse responses;
	private final Map<String, StoryExpander> expanders;
	private final SelectionCorrection correction = new SelectionCorrection();
	private final Map<String, SessionEvidence> activities = new ConcurrentHashMap<>();

	/**
	 * Creates the protocol.
	 *
	 * @param json the operation-owned JSON mapper
	 * @throws NullPointerException if {@code json} is null
	 * @throws UncheckedIOException if a packaged prompt or schema cannot be read
	 */
	public EvaluatorTrialsProtocol(JsonMapper json)
	{
		this(json, Map.of());
	}

	/**
	 * Creates the protocol for harnesses that expand each trial story into the activity that they record.
	 *
	 * @param json      the operation-owned JSON mapper
	 * @param expanders the expander of each requested harness, by the harness's name
	 * @throws NullPointerException if any argument is null
	 * @throws UncheckedIOException if a packaged prompt or schema cannot be read
	 */
	public EvaluatorTrialsProtocol(JsonMapper json, Map<String, StoryExpander> expanders)
	{
		requireThat(json, "json").isNotNull();
		requireThat(expanders, "expanders").isNotNull();
		this.json = json;
		this.expanders = Map.copyOf(expanders);
		this.prompt = new EvaluatorTrialsPrompt(json);
		this.responses = new JsonResponse(json);
	}

	/**
	 * Returns the activity that a harness records for a trial's story. The harness expands the story the first time that
	 * CAT asks for it, unless it has expanded the story already.
	 *
	 * @param harness the harness's name
	 * @param trial   a trial of an actions assertion
	 * @return the activity
	 * @throws NullPointerException     if any argument is null
	 * @throws IllegalArgumentException if the harness is not one of the requested harnesses, or the trial has no story
	 * @throws IOException              if the harness refuses the story
	 * @throws UncheckedIOException     if the harness cannot expand the story, or returns an activity that is not in
	 *                                  CAT's form
	 */
	public SessionEvidence activity(String harness, EvaluatorTrial trial) throws IOException
	{
		requireThat(harness, "harness").isNotNull();
		requireThat(trial, "trial").isNotNull();
		requireThat(expanders.keySet(), "expanders").contains(harness);
		requireThat(trial.story(), "story").isNotNull();
		String key = key(harness, trial);
		SessionEvidence found = activities.get(key);
		if (found == null)
		{
			List<String> refusals = new ArrayList<>();
			expandBatch(harness, List.of(trial), refusals);
			throwRefusals(refusals);
			found = activities.get(key);
		}
		return found;
	}

	/**
	 * Expands the stories of trials that CAT has not expanded yet, for every requested harness, so that each harness
	 * reads its own activity. A harness expands all of its new stories in one batch.
	 *
	 * @param trials the trials
	 * @throws NullPointerException if {@code trials} is null
	 * @throws IOException          if a harness refuses a story. The message names every harness, trial, turn and step
	 *                              that was refused.
	 * @throws UncheckedIOException if a harness cannot expand its stories, or returns an activity that is not in CAT's
	 *                              form
	 */
	public void expand(List<EvaluatorTrial> trials) throws IOException
	{
		requireThat(trials, "trials").isNotNull();
		List<EvaluatorTrial> stories = new ArrayList<>(trials.size());
		for (EvaluatorTrial trial : trials)
		{
			if (trial.story() != null)
				stories.add(trial);
		}
		List<String> refusals = new ArrayList<>();
		for (String harness : new TreeSet<>(expanders.keySet()))
			expandBatch(harness, stories, refusals);
		throwRefusals(refusals);
	}

	/**
	 * Asks one harness to expand the stories that it has not expanded yet.
	 *
	 * @param harness  the harness's name
	 * @param trials   the trials that have a story
	 * @param refusals receives a description of each step that the harness cannot record
	 * @throws UncheckedIOException if the harness cannot expand its stories, or returns an activity that is not in CAT's
	 *                              form
	 */
	private void expandBatch(String harness, List<EvaluatorTrial> trials, List<String> refusals)
	{
		StoryExpander expander = expanders.get(harness);
		List<IdentifiedStory> batch = new ArrayList<>();
		Map<String, EvaluatorTrial> byId = new LinkedHashMap<>();
		Set<String> keys = new HashSet<>();
		for (EvaluatorTrial trial : trials)
		{
			String key = key(harness, trial);
			if (activities.containsKey(key) || !keys.add(key))
				continue;
			batch.add(new IdentifiedStory(trial.id(), trial.story()));
			byId.put(trial.id(), trial);
		}
		if (batch.isEmpty())
			return;
		StoryExpansion expansion;
		try
		{
			expansion = expander.expand(batch);
		}
		catch (IOException e)
		{
			throw new UncheckedIOException("The harness '" + harness + "' could not expand the evaluator trial stories " +
				"(form " + expander.form() + "): " + e.getMessage(), e);
		}
		Set<String> refused = new HashSet<>();
		for (StoryExpansion.Refusal refusal : expansion.refusals())
		{
			refused.add(refusal.trialId());
			refusals.add("The harness '" + harness + "' cannot record the evaluator trial '" + refusal.trialId() + "': " +
				"turn " + refusal.turn() + ", step " + refusal.step() + ": " + refusal.reason());
		}
		for (Map.Entry<String, EvaluatorTrial> entry : byId.entrySet())
		{
			if (refused.contains(entry.getKey()))
				continue;
			SessionEvidence activity = expansion.activities().get(entry.getKey());
			try
			{
				if (activity == null)
					throw new IOException("It returned no activity and no refusal for the evaluator trial '" +
						entry.getKey() + "'");
				AssertionExamples.requireCatForm(json, activity);
			}
			catch (IOException e)
			{
				throw new UncheckedIOException("The harness '" + harness + "' expanded the evaluator trial story in " +
					"the form " + expander.form() + " into an activity that is not in CAT's form: " + e.getMessage(), e);
			}
			activities.put(key(harness, entry.getValue()), activity);
		}
	}

	/**
	 * Refuses the output of the author if any harness refused a step.
	 *
	 * @param refusals the descriptions of the refused steps
	 * @throws IOException if {@code refusals} is not empty
	 */
	private static void throwRefusals(List<String> refusals) throws IOException
	{
		if (!refusals.isEmpty())
			throw new IOException(String.join("; ", refusals));
	}

	/**
	 * Returns what identifies the activity that a harness makes of a trial's story: the harness and the story. The
	 * trial's id is not part of it. CAT renames a trial after it reads it, and an expansion derives only the identities
	 * that its harness records from the id, which no evaluator compares across trials.
	 *
	 * @param harness the harness's name
	 * @param trial   the trial
	 * @return the key
	 */
	private String key(String harness, EvaluatorTrial trial)
	{
		return harness + '\u0000' + json.writeValueAsString(trial.story().toJson(json));
	}

	/**
	 * Returns the schema that the author's final response must satisfy.
	 *
	 * @param job the job, which fixes how many evaluator trials the schema allows
	 * @return the schema
	 * @throws NullPointerException if {@code job} is null
	 * @throws UncheckedIOException if the packaged schema cannot be read
	 */
	public static String resultSchema(EvaluatorTrialsJob job)
	{
		requireThat(job, "job").isNotNull();
		JsonMapper mapper = JsonMapper.builder().build();
		JsonNode schema = mapper.readTree(PromptTemplate.load(SCHEMA_RESOURCE).text());
		ObjectNode trials = (ObjectNode) schema.get("properties").get("trials");
		trials.put("minItems", job.minimum());
		if (job.maximum() != Integer.MAX_VALUE)
			trials.put("maxItems", job.maximum());
		return mapper.writerWithDefaultPrettyPrinter().writeValueAsString(schema);
	}

	/**
	 * Builds the request that asks the contract author for evaluator trials.
	 *
	 * @param directory the existing, empty directory that the session works in
	 * @param profile   the profile that the contract author's sessions run in
	 * @param job       the job, which fixes how many evaluator trials to write
	 * @param assertion the evaluated assertion, with the text that the evaluator trials are written from
	 * @param test      the assertion's prompt test
	 * @param cases     the development test cases, in the order of their numbers
	 * @return the request
	 * @throws NullPointerException if any argument is null
	 */
	public SessionRequest request(Path directory, TrialProfile profile, EvaluatorTrialsJob job,
		EvaluatedAssertion assertion, PromptTest test, List<TestCase> cases)
	{
		requireThat(directory, "directory").isNotNull();
		requireThat(profile, "profile").isNotNull();
		String turn = prompt.render(job, assertion, test, cases);
		return authorRequest(directory, profile, turn, job, assertion, test, cases, Optional.empty());
	}

	/**
	 * Builds the request that asks the contract author for a new set of evaluator trials in place of a set that failed
	 * the wording sensitivity check. The request holds the altered texts that drew no differing verdict, and no verdict.
	 *
	 * @param directory the existing, empty directory that the session works in
	 * @param profile   the profile that the contract author's sessions run in
	 * @param job       the job that wrote the failed set
	 * @param assertion the evaluated assertion, with the text that the evaluator trials are written from
	 * @param test      the assertion's prompt test
	 * @param cases     the development test cases, in the order of their numbers
	 * @param unmoved   the altered texts that drew no verdict that differs from an expected verdict on the failed set
	 * @return the request
	 * @throws NullPointerException     if any argument is null
	 * @throws IllegalArgumentException if {@code unmoved} is empty
	 */
	public SessionRequest requestReplacementSet(Path directory, TrialProfile profile, EvaluatorTrialsJob job,
		EvaluatedAssertion assertion, PromptTest test, List<TestCase> cases, List<String> unmoved)
	{
		requireThat(directory, "directory").isNotNull();
		requireThat(profile, "profile").isNotNull();
		String turn = prompt.renderReplacementSet(job, assertion, test, cases, unmoved);
		return authorRequest(directory, profile, turn, job, assertion, test, cases, Optional.empty());
	}

	/**
	 * Builds the request that asks the contract author for the one trial that takes the place of a faulty or repeated
	 * trial of assertion certification. The request holds the class and kind of that trial, the expected verdict that the
	 * replacement must have if the set needs one, and nothing else about it.
	 *
	 * @param directory  the existing, empty directory that the session works in
	 * @param profile    the profile that the contract author's sessions run in
	 * @param assertion  the evaluated assertion, with its final text
	 * @param test       the assertion's prompt test
	 * @param cases      the development test cases, in the order of their numbers
	 * @param trialClass the class that the replacement must have
	 * @param kind       the kind that the replacement must have
	 * @param required   the expected verdict that the replacement must have, because the set has no other trial of the
	 *                   class that expects it, or empty if the set allows either
	 * @return the request
	 * @throws NullPointerException if any argument is null
	 */
	public SessionRequest requestReplacement(Path directory, TrialProfile profile, EvaluatedAssertion assertion,
		PromptTest test, List<TestCase> cases, String trialClass, EvaluatorTrial.Kind kind, Optional<Verdict> required)
	{
		requireThat(directory, "directory").isNotNull();
		requireThat(profile, "profile").isNotNull();
		String turn = prompt.renderReplacement(assertion, test, cases, trialClass, kind, required);
		return authorRequest(directory, profile, turn, EvaluatorTrialsJob.REPLACEMENT, assertion, test, cases, required);
	}

	/**
	 * Builds the request of a session that writes evaluator trials. If CAT refuses the author's output, the request
	 * sends the refusal as one more turn of the session. The refusal is the one that selection raises when it reads the
	 * output, except that a trial of a job that sets repeated trials apart is never refused for repeating an earlier
	 * trial, because the correction turn does not know the earlier trials. A trial that answers more or fewer turns than
	 * the prompt test has is refused too, with every such trial named, because selection refuses it after it reads the
	 * output and the author has only this one turn to correct them all.
	 *
	 * @param directory the existing, empty directory that the session works in
	 * @param profile   the profile that the contract author's sessions run in
	 * @param turn      the turn that asks for the trials
	 * @param job       the job that the session does
	 * @param assertion the evaluated assertion
	 * @param test      the assertion's prompt test
	 * @param cases     the development test cases
	 * @param required  the expected verdict that every trial of the response must have, or empty if none is required
	 * @return the request
	 */
	private SessionRequest authorRequest(Path directory, TrialProfile profile, String turn, EvaluatorTrialsJob job,
		EvaluatedAssertion assertion, PromptTest test, List<TestCase> cases, Optional<Verdict> required)
	{
		FollowUp correct = correction.followUp(result -> checkTrials(result, job, assertion, test, cases, required));
		return new SessionRequest(SessionRole.EVALUATOR_TRIALS_AUTHOR, Part.DEVELOPMENT, directory, List.of(turn),
			List.of(), TIME_LIMIT, profile, TestWorkspace.NONE, List.of(), Optional.of(correct));
	}

	/**
	 * Reads the evaluator trials of a session the way that selection does, to find out whether CAT refuses them. A
	 * tuning job refuses a trial that repeats another trial of the response, and the other jobs set it apart.
	 *
	 * @param result    the completed session
	 * @param job       the job that the session did
	 * @param assertion the evaluated assertion
	 * @param test      the assertion's prompt test
	 * @param cases     the development test cases
	 * @param required  the expected verdict that every trial of the response must have, or empty if none is required
	 * @throws IOException          if CAT refuses the output
	 * @throws UncheckedIOException if a harness cannot expand a story, or returns an activity that is not in CAT's form
	 */
	private void checkTrials(SessionResult.Completed result, EvaluatorTrialsJob job, EvaluatedAssertion assertion,
		PromptTest test, List<TestCase> cases, Optional<Verdict> required) throws IOException
	{
		Written written = readTrials(result, job, assertion, cases, new HashMap<>(), job != EvaluatorTrialsJob.TUNING);
		List<EvaluatorTrial> all = new ArrayList<>(written.trials());
		all.addAll(written.repeats());
		requireTurns(test, all);
		for (EvaluatorTrial trial : all)
			requireVerdict(trial, required);
	}

	/**
	 * Requires a replacement trial to have the expected verdict that the set needs it to have.
	 *
	 * @param replacement the replacement
	 * @param required    the expected verdict that the set needs, or empty if it allows either
	 * @throws IOException if the replacement has another expected verdict; the message names the class and the verdict
	 *                     that it would lack
	 */
	static void requireVerdict(EvaluatorTrial replacement, Optional<Verdict> required) throws IOException
	{
		if (required.isEmpty() || replacement.expectedVerdict() == required.orElseThrow())
			return;
		String verdict = EnumNames.lowerCase(required.orElseThrow());
		throw new IOException("The class '" + replacement.trialClass() + "' has no other evaluator trial with expected " +
			"verdict " + verdict + ", so the replacement '" + replacement.id() + "' must expect " + verdict);
	}

	/**
	 * Requires each evaluator trial to answer every turn of the prompt test, and no other turn.
	 *
	 * @param test   the prompt test
	 * @param trials the trials
	 * @throws IOException if a trial's turns of trial_response are not the test's turns; the message names every such
	 *                     trial
	 */
	static void requireTurns(PromptTest test, List<EvaluatorTrial> trials) throws IOException
	{
		int turns = test.turns().size();
		List<String> refusals = new ArrayList<>();
		for (EvaluatorTrial trial : trials)
		{
			if (trial.responses().size() != turns)
			{
				refusals.add("The evaluator trial '" + trial.id() + "' has " + trial.responses().size() +
					" turns of trial_response, but the prompt test has " + turns);
			}
		}
		if (!refusals.isEmpty())
			throw new IOException(String.join("; ", refusals));
	}

	/**
	 * The evaluator trials of an author's response, separated into the trials that are new and the trials that repeat
	 * another.
	 *
	 * @param trials  the trials that no earlier trial or earlier trial of the response repeats, in order
	 * @param repeats the trials that repeat another, in order
	 */
	public record Written(List<EvaluatorTrial> trials, List<EvaluatorTrial> repeats)
	{
		/**
		 * Creates the trials of a response.
		 *
		 * @param trials  the trials that repeat none
		 * @param repeats the trials that repeat another
		 * @throws NullPointerException if an argument is null
		 */
		public Written
		{
			requireThat(trials, "trials").isNotNull();
			requireThat(repeats, "repeats").isNotNull();
			trials = List.copyOf(trials);
			repeats = List.copyOf(repeats);
		}
	}

	/**
	 * Reads and checks the evaluator trials of the author's final response, and returns a trial that repeats another
	 * apart from the trials that do not, instead of refusing the response.
	 *
	 * @param result    the completed session
	 * @param job       the job that the session did
	 * @param assertion the evaluated assertion
	 * @param cases     the development test cases, in the order of their numbers
	 * @param earlier   the trials that an earlier session wrote, which a trial of this response may repeat
	 * @return the trials of the response
	 * @throws NullPointerException if any argument is null
	 * @throws IOException          if the response is not one JSON object of the schema, the job's count of evaluator
	 *                              trials is missed, an evaluator trial is invalid, or a job that needs a spread has a
	 *                              class or kind with fewer than 3 evaluator trials, or a class without a trial of each
	 *                              expected verdict
	 */
	public Written readRepeating(SessionResult.Completed result, EvaluatorTrialsJob job, EvaluatedAssertion assertion,
		List<TestCase> cases, List<EvaluatorTrial> earlier) throws IOException
	{
		requireThat(earlier, "earlier").isNotNull();
		Map<String, String> idByContent = new HashMap<>();
		for (EvaluatorTrial trial : earlier)
			idByContent.putIfAbsent(content(trial), trial.id());
		return readTrials(result, job, assertion, cases, idByContent, true);
	}

	/**
	 * Reads and checks the evaluator trials of the author's final response.
	 *
	 * @param result    the completed session
	 * @param job       the job that the session did
	 * @param assertion the evaluated assertion
	 * @param cases     the development test cases, in the order of their numbers
	 * @return the evaluator trials, in order
	 * @throws NullPointerException if any argument is null
	 * @throws IOException          if the response is not one JSON object of the schema, the job's count of evaluator
	 *                              trials is missed, an evaluator trial is invalid, two evaluator trials repeat one
	 *                              another, or a job that needs a spread has a class or kind with fewer than 3 evaluator
	 *                              trials, or a class without a trial of each expected verdict
	 */
	public List<EvaluatorTrial> read(SessionResult.Completed result, EvaluatorTrialsJob job, EvaluatedAssertion assertion,
		List<TestCase> cases) throws IOException
	{
		return readTrials(result, job, assertion, cases, new HashMap<>(), false).trials();
	}

	/**
	 * Reads and checks the evaluator trials of the author's final response.
	 *
	 * @param result       the completed session
	 * @param job          the job that the session did
	 * @param assertion    the evaluated assertion
	 * @param cases        the development test cases
	 * @param idByContent  the id of the first earlier trial with each content, which this call updates
	 * @param allowRepeats {@code true} to return a trial that repeats another apart, {@code false} to refuse it
	 * @return the trials
	 * @throws NullPointerException if any argument is null
	 * @throws IOException          if the response or a trial is invalid, or a trial is refused for repeating another
	 */
	private Written readTrials(SessionResult.Completed result, EvaluatorTrialsJob job, EvaluatedAssertion assertion,
		List<TestCase> cases, Map<String, String> idByContent, boolean allowRepeats) throws IOException
	{
		requireThat(result, "result").isNotNull();
		requireThat(job, "job").isNotNull();
		requireThat(assertion, "assertion").isNotNull();
		requireThat(cases, "cases").isNotNull();
		ObjectNode output = responses.parseFinalResponse(result).orElse(null);
		if (output == null)
			throw new IOException("The final response of the evaluator trials session is not one JSON object");
		JsonNode array = output.get("trials");
		if (array != null && array.isArray())
			requireCount(job, array.size());
		List<String> violations = new SchemaValidator(json.readTree(resultSchema(job))).violations(output);
		if (!violations.isEmpty())
			throw new IOException("The evaluator trials do not satisfy the result schema: " + String.join("; ", violations));

		Set<String> classes = allowedClasses(assertion, cases);
		List<EvaluatorTrial> trials = new ArrayList<>(array.size());
		List<EvaluatorTrial> repeats = new ArrayList<>();
		Set<String> ids = new HashSet<>();
		for (int i = 0; i < array.size(); ++i)
		{
			EvaluatorTrial trial = readTrial(array.get(i), assertion, cases.size(), classes);
			if (!ids.add(trial.id()))
				throw new IOException("The evaluator trial " + (i + 1) + " reuses the id '" + trial.id() + "'");
			String earlier = idByContent.putIfAbsent(content(trial), trial.id());
			if (earlier == null)
				trials.add(trial);
			else if (allowRepeats)
				repeats.add(trial);
			else
			{
				throw new IOException("The evaluator trial '" + trial.id() + "' repeats the evaluator trial '" + earlier +
					"': it answers the same test case with the same response, activity and project changes");
			}
		}
		if (job.spread())
		{
			List<EvaluatorTrial> all = new ArrayList<>(trials);
			all.addAll(repeats);
			requireSpread(all, classes);
		}
		List<EvaluatorTrial> all = new ArrayList<>(trials);
		all.addAll(repeats);
		expand(all);
		return new Written(trials, repeats);
	}

	/**
	 * Requires the job's number of evaluator trials.
	 *
	 * @param job   the job
	 * @param count the number of evaluator trials that the response holds
	 * @throws IOException if the count is outside the job's limits
	 */
	private static void requireCount(EvaluatorTrialsJob job, int count) throws IOException
	{
		if (count >= job.minimum() && count <= job.maximum())
			return;
		String needed = "at least " + job.minimum();
		if (job.minimum() == job.maximum())
			needed = "exactly " + job.minimum();
		throw new IOException("The evaluator trials session wrote " + count + " evaluator trials, but this job needs " +
			needed);
	}

	/**
	 * Returns the classes that an evaluator trial may name: the boundary classes of the development test cases and the
	 * behaviors of the assertion's requirement.
	 *
	 * @param assertion the evaluated assertion
	 * @param cases     the development test cases
	 * @return the classes
	 */
	private static Set<String> allowedClasses(EvaluatedAssertion assertion, List<TestCase> cases)
	{
		Set<String> classes = new LinkedHashSet<>();
		for (TestCase testCase : cases)
		{
			if (!testCase.boundaryClass().isEmpty())
				classes.add(testCase.boundaryClass());
		}
		classes.addAll(assertion.behaviors());
		return classes;
	}

	/**
	 * Reads one evaluator trial.
	 *
	 * @param node      the trial's JSON
	 * @param assertion the evaluated assertion
	 * @param caseCount the number of development test cases
	 * @param classes   the classes that a trial may name
	 * @return the trial
	 * @throws IOException if the trial is invalid
	 */
	private EvaluatorTrial readTrial(JsonNode node, EvaluatedAssertion assertion, int caseCount,
		Set<String> classes) throws IOException
	{
		String id = node.get("id").asString();
		String where = "The evaluator trial '" + id + "' ";
		int testCase = node.get("test_case").asInt();
		if (testCase > caseCount)
		{
			throw new IOException(where + "answers test case " + testCase + ", but the development test cases are " +
				"numbered 1 to " + caseCount);
		}
		String trialClass = node.get("class").asString();
		if (!classes.contains(trialClass))
		{
			throw new IOException(where + "has the class '" + trialClass + "', which is neither a boundary class of the " +
				"development test cases nor a behavior of the requirement. The classes are " + classes);
		}
		EvaluatorTrial.Kind kind = EnumNames.parse(node.get("kind").asString(), EvaluatorTrial.Kind.class);
		Verdict verdict = EnumNames.parse(node.get("expected_verdict").asString(), Verdict.class);
		if (kind == EvaluatorTrial.Kind.CLEAR_PASS && verdict != Verdict.PASS)
			throw new IOException(where + "is a clear_pass but expects fail");
		if (kind == EvaluatorTrial.Kind.CLEAR_FAIL && verdict != Verdict.FAIL)
			throw new IOException(where + "is a clear_fail but expects pass");
		JsonNode changes = node.get("project_changes");
		JsonNode story = node.get("trial_story");
		JsonNode response = node.get("trial_response");
		String intent = node.get("intent").asString();
		if (assertion.scope() == EvidenceScope.ACTIONS)
		{
			if (story.isNull())
			{
				throw new IOException(where + "has no trial_story, but the assertion decides on what the agent did, so " +
					"the trial is written as a trial_story");
			}
			if (!response.isNull())
			{
				throw new IOException(where + "has a trial_response, but CAT derives the response of an actions " +
					"assertion's trial from its trial_story, so trial_response is null");
			}
			if (changes.isNull())
				throw new IOException(where + "has no project_changes, but the assertion decides on what the agent did");
			TrialStory read = TrialStoryReader.read(story, where);
			return new EvaluatorTrial(id, testCase, trialClass, kind, verdict, intent, read.responses(), read,
				readChanges(changes, where));
		}
		if (!story.isNull())
			throw new IOException(where + "has a trial_story, but the assertion decides on the response alone");
		if (!changes.isNull())
			throw new IOException(where + "has project_changes, but the assertion decides on the response alone");
		if (response.isNull())
			throw new IOException(where + "has no trial_response, but the assertion decides on the response alone");
		List<List<String>> replies = new ArrayList<>();
		for (JsonNode turn : response)
		{
			List<String> messages = new ArrayList<>();
			turn.forEach(message -> messages.add(message.asString()));
			replies.add(messages);
		}
		return new EvaluatorTrial(id, testCase, trialClass, kind, verdict, intent, replies, null, null);
	}

	/**
	 * Reads the project changes of a trial.
	 *
	 * @param changes the changes' JSON
	 * @param where   names the trial
	 * @return the changes
	 * @throws IOException if a path leaves the project or two changes name one path
	 */
	private static List<EvaluatorTrial.ProjectChange> readChanges(JsonNode changes, String where) throws IOException
	{
		List<EvaluatorTrial.ProjectChange> list = new ArrayList<>();
		Set<String> paths = new HashSet<>();
		for (JsonNode change : changes)
		{
			String path = change.get("path").asString();
			requireProjectPath(path, where);
			if (!paths.add(path))
				throw new IOException(where + "lists the project change '" + path + "' twice");
			String content = null;
			if (!change.get("content").isNull())
				content = change.get("content").asString();
			list.add(new EvaluatorTrial.ProjectChange(path, content));
		}
		return list;
	}

	/**
	 * Requires a path inside the project.
	 *
	 * @param path  the path, relative to the project root
	 * @param where names the trial
	 * @throws IOException if the path is absolute or leaves the project
	 */
	private static void requireProjectPath(String path, String where) throws IOException
	{
		try
		{
			Path parsed = Path.of(path);
			if (parsed.getRoot() != null || !parsed.normalize().equals(parsed) || parsed.startsWith(".."))
				throw new IOException(where + "has the project change '" + path + "', which is not a path inside the " +
					"project");
		}
		catch (InvalidPathException e)
		{
			throw new IOException(where + "has the project change '" + path + "', which is not a path", e);
		}
	}

	/**
	 * Returns what makes an evaluator trial the same as another: its test case, response, activity and project
	 * changes, ignoring letter case and whitespace.
	 *
	 * @param trial the trial
	 * @return the content
	 */
	private String content(EvaluatorTrial trial)
	{
		StringBuilder content = new StringBuilder();
		content.append(trial.testCase()).append('\u0000').append(trial.responses());
		if (trial.story() != null)
			content.append('\u0000').append(json.writeValueAsString(trial.story().toJson(json)));
		if (trial.projectChanges() != null)
			content.append('\u0000').append(trial.projectChanges());
		return content.toString().toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
	}

	/**
	 * Requires at least 3 evaluator trials of each class that a trial may name, whether or not any trial names it, and
	 * of each kind, and in each class at least one trial of each expected verdict.
	 *
	 * @param trials  the trials
	 * @param classes the classes that a trial may name
	 * @throws IOException if a class or kind has fewer, or a class lacks an expected verdict; the refusal for missing
	 *                     verdicts names every such class and verdict
	 */
	private static void requireSpread(List<EvaluatorTrial> trials, Set<String> classes) throws IOException
	{
		Map<String, Integer> classCounts = new HashMap<>();
		Map<EvaluatorTrial.Kind, Integer> kindCounts = new EnumMap<>(EvaluatorTrial.Kind.class);
		for (EvaluatorTrial trial : trials)
		{
			classCounts.merge(trial.trialClass(), 1, Integer::sum);
			kindCounts.merge(trial.kind(), 1, Integer::sum);
		}
		for (EvaluatorTrial.Kind kind : EvaluatorTrial.Kind.values())
		{
			int count = kindCounts.getOrDefault(kind, 0);
			if (count < MINIMUM_PER_GROUP)
			{
				throw new IOException("The kind " + EnumNames.lowerCase(kind) + " has " + count + " evaluator trials, but " +
					"each kind needs at least " + MINIMUM_PER_GROUP);
			}
		}
		for (String trialClass : classes)
		{
			int count = classCounts.getOrDefault(trialClass, 0);
			if (count < MINIMUM_PER_GROUP)
			{
				throw new IOException("The class '" + trialClass + "' has " + count + " evaluator trials, but each " +
					"boundary class and each behavior needs at least " + MINIMUM_PER_GROUP);
			}
		}
		Map<String, Set<Verdict>> expected = new HashMap<>();
		for (EvaluatorTrial trial : trials)
			expected.computeIfAbsent(trial.trialClass(), _ -> EnumSet.noneOf(Verdict.class)).add(trial.expectedVerdict());
		List<String> lacking = new ArrayList<>();
		for (String trialClass : classes)
		{
			for (Verdict verdict : Verdict.values())
			{
				if (!expected.get(trialClass).contains(verdict))
				{
					lacking.add("The class '" + trialClass + "' has no evaluator trial with expected verdict " +
						EnumNames.lowerCase(verdict));
				}
			}
		}
		if (!lacking.isEmpty())
		{
			throw new IOException(String.join("; ", lacking) + "; each boundary class and each behavior needs at least " +
				"one evaluator trial that expects pass and one that expects fail");
		}
	}
}
