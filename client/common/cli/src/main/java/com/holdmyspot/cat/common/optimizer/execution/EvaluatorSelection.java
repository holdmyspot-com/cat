package com.holdmyspot.cat.common.optimizer.execution;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.campaign.Verdict;
import com.holdmyspot.cat.common.optimizer.contract.Assertion;
import com.holdmyspot.cat.common.optimizer.contract.AssertionEvaluatorProfile;
import com.holdmyspot.cat.common.optimizer.contract.AssertionEvaluatorTierResolution;
import com.holdmyspot.cat.common.optimizer.contract.AssertionExamples;
import com.holdmyspot.cat.common.optimizer.contract.DrawStream;
import com.holdmyspot.cat.common.optimizer.contract.DrawnTestCase;
import com.holdmyspot.cat.common.optimizer.contract.EvaluatedAssertion;
import com.holdmyspot.cat.common.optimizer.contract.Part;
import com.holdmyspot.cat.common.optimizer.contract.PromptTest;
import com.holdmyspot.cat.common.optimizer.contract.RecordedTrial;
import com.holdmyspot.cat.common.optimizer.contract.Split;
import com.holdmyspot.cat.common.optimizer.contract.TestCase;
import com.holdmyspot.cat.common.optimizer.contract.TrialProfile;
import com.holdmyspot.cat.common.optimizer.evidence.ActivityFile;
import com.holdmyspot.cat.common.optimizer.evidence.SessionEvidence;
import com.holdmyspot.cat.common.optimizer.port.AssertionEvaluatorTiers;
import com.holdmyspot.cat.common.optimizer.port.SessionRequest;
import com.holdmyspot.cat.common.optimizer.port.SessionResult;
import com.holdmyspot.cat.common.optimizer.report.EnumNames;
import com.holdmyspot.cat.common.optimizer.workspace.FileTree;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.UnaryOperator;
import tools.jackson.databind.json.JsonMapper;

/**
 * Chooses the certified assertion evaluator of one evaluated assertion in each requested harness, and tunes the
 * assertion's text, on the assertion tuning trials that the contract author wrote once and on assertion certification
 * trials.
 * <p>
 * The cheapest tier of each harness evaluates each assertion tuning trial twice, in two fresh sessions and without the
 * expected verdict. A trial on which any verdict of any harness differs from its expected verdict is a disagreement.
 * While disagreements remain, one rewrite session of the contract author receives the verdicts of every harness and
 * settles each disagreement by rewriting the assertion's text, changing the expected verdict or voiding the trial. A
 * rewrite is requested only if the previous one strictly reduced the number of disagreements, and at most
 * {@value #MAXIMUM_REWRITES} are requested. Each harness then goes on by itself, with its own copy of the text and the
 * trials.
 * <p>
 * A tier that agrees with every assertion tuning trial is validated on assertion certification trials. A separate
 * session of the contract author writes 59 of them from the frozen text, a trial that repeats another counts once and
 * is replaced, and the tier evaluates each once. The tier is certified when it matches every expected verdict. A
 * mismatch is checked by two xhigh-tier evaluators of different harnesses, or by two sessions of the one harness's
 * xhigh-tier evaluator when only one harness is requested. A trial on which both side with the tier against the
 * expected verdict is voided and replaced by a trial of the same class and kind that a session writes without seeing
 * a verdict, and that the tier evaluates. Any other mismatch fails the attempt. The mismatched trials then join the
 * assertion tuning trials, one rewrite session rewrites the text against them without counting toward the limit of
 * {@value #MAXIMUM_REWRITES}, and the tier is validated on 59 new assertion certification trials.
 * <p>
 * After {@value #MAXIMUM_ATTEMPTS} failed attempts, and for a tier that does not agree with every assertion tuning
 * trial, the harness tries its next tier, {@code medium} and then {@code high}, with the trials and the text as they
 * stand. When no tier of a harness before the xhigh tier passes, the harness's xhigh-tier evaluator is its certified
 * evaluator, with the reason {@value #VALIDATION_FAILED} if a tier agreed with every assertion tuning trial and failed
 * validation, otherwise {@value #REFINEMENT_EXHAUSTED}. No verdict of any evaluator sets or changes an expected
 * verdict.
 * <p>
 * <b>Thread Safety:</b> This class is not thread-safe.
 */
public final class EvaluatorSelection
{
	/**
	 * The most rewrites that the shared text is given.
	 */
	public static final int MAXIMUM_REWRITES = 6;
	/**
	 * The reason that records that no tier before the xhigh tier agreed with every expected verdict.
	 */
	public static final String REFINEMENT_EXHAUSTED = "refinement_exhausted";
	/**
	 * The reason that records that a tier agreed with every assertion tuning trial but no tier before the xhigh tier
	 * passed validation.
	 */
	public static final String VALIDATION_FAILED = "validation_failed";
	private static final List<String> TIERS = List.of("assertion-evaluator-low", "assertion-evaluator-medium",
		"assertion-evaluator-high");
	/**
	 * The most validation attempts that one tier gets.
	 */
	public static final int MAXIMUM_ATTEMPTS = 2;
	private static final int SESSIONS_PER_TRIAL = 2;
	private static final int MAXIMUM_REPLACEMENT_SESSIONS = 3;
	private final JsonMapper json;
	private final TrialProfile authoring;
	private final Split split;
	private final SelectionSessions sessions;
	private final List<SelectionHarness> harnesses;
	private final MadeUpTrialsProtocol madeUpTrials;
	private final AssertionRewriteProtocol rewriting;

	/**
	 * Creates the selection.
	 *
	 * @param json      the operation-owned JSON mapper
	 * @param authoring the profile that the contract author's sessions run in
	 * @param split     the split of test cases into the development and held-out parts
	 * @param sessions  runs the contract author's sessions
	 * @param harnesses the requested harnesses, each with what runs its assertion evaluator sessions
	 * @throws NullPointerException     if any argument is null
	 * @throws IllegalArgumentException if {@code harnesses} is empty or two harnesses share a name
	 */
	public EvaluatorSelection(JsonMapper json, TrialProfile authoring, Split split, SelectionSessions sessions,
		List<SelectionHarness> harnesses)
	{
		requireThat(json, "json").isNotNull();
		requireThat(authoring, "authoring").isNotNull();
		requireThat(split, "split").isNotNull();
		requireThat(sessions, "sessions").isNotNull();
		requireThat(harnesses, "harnesses").isNotEmpty();
		Set<String> names = new HashSet<>();
		for (SelectionHarness harness : harnesses)
		{
			if (!names.add(harness.name()))
				throw new IllegalArgumentException("Two harnesses are named '" + harness.name() + "'");
		}
		this.json = json;
		this.authoring = authoring;
		this.split = split;
		this.sessions = sessions;
		this.harnesses = List.copyOf(harnesses);
		this.madeUpTrials = new MadeUpTrialsProtocol(json);
		this.rewriting = new AssertionRewriteProtocol(json);
	}

	/**
	 * Selects the certified evaluator of an evaluated assertion in each harness and tunes the assertion's text.
	 *
	 * @param test            the assertion's prompt test
	 * @param assertion       the evaluated assertion, with its declared text
	 * @param project         the staged project that the made-up trials of an actions assertion change
	 * @param authorDirectory the existing, empty directory that the contract author's sessions work in
	 * @param scratch         an existing, private directory for the files that the evaluator sessions read
	 * @return the text and the trials that remain, what the contract author changed, and each harness's certified
	 *   evaluator
	 * @throws NullPointerException if any argument is null
	 * @throws IOException          if a session does not complete, the contract author's output or an evaluator's
	 *                              verdict is invalid, a made-up trial cannot be staged, or a harness defines no agent
	 *                              for the cheapest, medium or high tier
	 * @throws InterruptedException if the operation is interrupted
	 */
	public EvaluatorSelectionResult select(PromptTest test, EvaluatedAssertion assertion, Path project,
		Path authorDirectory, Path scratch) throws IOException, InterruptedException
	{
		requireThat(test, "test").isNotNull();
		requireThat(assertion, "assertion").isNotNull();
		requireThat(project, "project").isNotNull();
		requireThat(authorDirectory, "authorDirectory").isNotNull();
		requireThat(scratch, "scratch").isNotNull();
		List<Member> members = new ArrayList<>(harnesses.size());
		for (SelectionHarness harness : harnesses)
			members.add(new Member(harness, new AssertionExampleEvidence(json, harness.protocol()), resolveTiers(harness)));
		List<TestCase> cases = split.testCases(test, Part.DEVELOPMENT);
		if (cases.isEmpty())
			throw new IOException("The prompt test '" + test.id() + "' has no development test case");
		State state = new State(test, cases, project, scratch, assertion);
		state.live.addAll(writeTrials(test, assertion, authorDirectory, cases, scratch));

		List<Candidate> cheapest = new ArrayList<>(members.size());
		for (Member member : members)
			cheapest.add(new Candidate(member, member.ladder().getFirst()));
		List<TuningRecord> tuned = tune(state, cheapest, authorDirectory, false);
		List<EvaluatorSelectionResult.HarnessSelection> selections = new ArrayList<>(members.size());
		for (Member member : members)
			selections.add(certify(state.fork(), member, members, tuned, authorDirectory));
		return new EvaluatorSelectionResult(state.text, state.live, state.rewrites, state.changes, selections);
	}

	/**
	 * Resolves the tiers that a harness tries before its xhigh tier, in order.
	 *
	 * @param harness the harness
	 * @return the resolutions
	 * @throws IOException          if the harness defines no agent for a tier, or an agent cannot be resolved
	 * @throws InterruptedException if the operation is interrupted
	 */
	private static List<AssertionEvaluatorTierResolution> resolveTiers(SelectionHarness harness)
		throws IOException, InterruptedException
	{
		List<AssertionEvaluatorTierResolution> ladder = new ArrayList<>(TIERS.size());
		for (String agent : TIERS)
		{
			Optional<AssertionEvaluatorTierResolution> resolution = harness.tiers().resolve(agent);
			if (resolution.isEmpty())
			{
				throw new IOException("The harness '" + harness.name() + "' defines no " + agent + " agent, and every " +
					"tier before " + AssertionEvaluatorTiers.XHIGH_AGENT + " must be defined to select an evaluator");
			}
			ladder.add(resolution.get());
		}
		return ladder;
	}

	/**
	 * Runs the contract author's session that writes the assertion tuning trials.
	 *
	 * @param test            the prompt test
	 * @param assertion       the evaluated assertion
	 * @param authorDirectory the author's directory
	 * @param cases           the development test cases
	 * @param scratch         the scratch directory
	 * @return the trials
	 * @throws IOException          if the session does not complete or its output is invalid
	 * @throws InterruptedException if the operation is interrupted
	 */
	private List<MadeUpTrial> writeTrials(PromptTest test, EvaluatedAssertion assertion, Path authorDirectory,
		List<TestCase> cases, Path scratch) throws IOException, InterruptedException
	{
		SessionRequest request = madeUpTrials.request(authorDirectory, authoring, MadeUpTrialsJob.TUNING, assertion,
			test, cases);
		SessionResult.Completed completed = completed(sessions.run(request), "The made-up trials session");
		List<MadeUpTrial> trials = madeUpTrials.read(completed, MadeUpTrialsJob.TUNING, assertion, cases, scratch);
		for (MadeUpTrial trial : trials)
			requireTurns(test, trial);
		return trials;
	}

	/**
	 * Requires a made-up trial to answer every turn of the prompt test.
	 *
	 * @param test  the prompt test
	 * @param trial the trial
	 * @throws IOException if the trial's turns of trial_response are not the test's turns
	 */
	private static void requireTurns(PromptTest test, MadeUpTrial trial) throws IOException
	{
		int turns = test.turns().size();
		if (trial.responses().size() != turns)
		{
			throw new IOException("The made-up trial '" + trial.id() + "' has " + trial.responses().size() +
				" turns of trial_response, but the prompt test has " + turns);
		}
	}

	/**
	 * Tunes the assertion's text against one tier of each of some harnesses, until no tier disagrees with an expected
	 * verdict or no further rewrite is allowed.
	 *
	 * @param state      the state that the harnesses read, which this call changes
	 * @param candidates the harnesses, each with the tier whose verdicts the text is tuned to
	 * @param directory  the contract author's directory
	 * @param free       {@code true} if the first rewrite is not counted toward the limit, because it follows a failed
	 *                   validation attempt
	 * @return each assertion tuning trial that remains with the verdicts of every harness under the final text
	 * @throws IOException          if a session does not complete or its output is invalid
	 * @throws InterruptedException if the operation is interrupted
	 */
	private List<TuningRecord> tune(State state, List<Candidate> candidates, Path directory, boolean free)
		throws IOException, InterruptedException
	{
		int previous = Integer.MAX_VALUE;
		boolean rewritten = false;
		while (true)
		{
			EvaluatedAssertion current = state.current();
			List<TuningRecord> records = new ArrayList<>(state.live.size());
			for (MadeUpTrial trial : state.live)
			{
				Map<String, List<AssertionVerdict>> given = new LinkedHashMap<>();
				for (Candidate candidate : candidates)
				{
					given.put(candidate.member().harness().name(), verdicts(state, candidate.member(), candidate.tier(),
						current, trial));
				}
				records.add(new TuningRecord(trial, given));
			}
			int disagreements = disagreeing(records).size();
			if (disagreements == 0)
				return records;
			boolean counted = !free || rewritten;
			if (counted && (state.counted == MAXIMUM_REWRITES || rewritten && disagreements >= previous))
				return records;
			previous = disagreements;
			rewritten = true;
			if (counted)
				++state.counted;
			SessionRequest request = rewriting.request(directory, authoring, current, records, state.test, state.cases);
			SessionResult.Completed completed = completed(sessions.run(request), "The rewrite session");
			AssertionRewrite rewrite = rewriting.read(completed, state.text, records);
			state.apply(candidates.getFirst().tier().agent(), rewrite);
		}
	}

	/**
	 * Returns the records on which a verdict differs from the expected verdict.
	 *
	 * @param records the records
	 * @return the disagreements
	 */
	private static List<TuningRecord> disagreeing(List<TuningRecord> records)
	{
		return records.stream().filter(TuningRecord::disagrees).toList();
	}

	/**
	 * Selects the certified evaluator of one harness: the first of its tiers, cheapest first, that agrees with every
	 * assertion tuning trial and passes validation on assertion certification trials, otherwise its xhigh tier.
	 *
	 * @param lane      the harness's own copy of the state, which this call changes
	 * @param member    the harness
	 * @param members   every requested harness
	 * @param tuned     each trial with the verdicts of every harness's cheapest tier under the shared text
	 * @param directory the contract author's directory
	 * @return the harness's selection
	 * @throws IOException          if a session does not complete or its output is invalid
	 * @throws InterruptedException if the operation is interrupted
	 */
	private EvaluatorSelectionResult.HarnessSelection certify(State lane, Member member, List<Member> members,
		List<TuningRecord> tuned, Path directory) throws IOException, InterruptedException
	{
		String name = member.harness().name();
		List<EvaluatorSelectionResult.Attempt> attempts = new ArrayList<>();
		List<TuningRecord> remaining = new ArrayList<>();
		for (TuningRecord record : tuned)
		{
			TuningRecord own = new TuningRecord(record.trial(), Map.of(name, record.verdicts().get(name)));
			if (own.disagrees())
				remaining.add(own);
		}
		boolean failedValidation = false;
		List<AssertionEvaluatorTierResolution> ladder = member.ladder();
		for (int i = 0; i < ladder.size(); ++i)
		{
			AssertionEvaluatorTierResolution tier = ladder.get(i);
			if (i > 0)
				remaining = evaluateTuningTrials(lane, member, tier);
			if (!remaining.isEmpty())
				continue;
			remaining = validate(lane, member, members, tier, directory, attempts);
			if (attempts.getLast().passed())
			{
				return harnessSelection(lane, name, tier, null, List.of(), attempts,
					MadeUpTrialsJob.CERTIFICATION.minimum());
			}
			failedValidation = true;
		}
		String reason = REFINEMENT_EXHAUSTED;
		if (failedValidation)
			reason = VALIDATION_FAILED;
		return harnessSelection(lane, name, member.harness().tiers().xhigh(), reason, remaining, attempts, 0);
	}

	/**
	 * Evaluates every assertion tuning trial that remains with one tier of a harness, by itself, under the lane's text.
	 *
	 * @param lane   the harness's own copy of the state
	 * @param member the harness
	 * @param tier   the tier
	 * @return the trials on which the tier disagrees, with its verdicts alone
	 * @throws IOException          if a session does not complete or its verdict is invalid
	 * @throws InterruptedException if the operation is interrupted
	 */
	private List<TuningRecord> evaluateTuningTrials(State lane, Member member, AssertionEvaluatorTierResolution tier)
		throws IOException, InterruptedException
	{
		EvaluatedAssertion current = lane.current();
		List<TuningRecord> remaining = new ArrayList<>();
		for (MadeUpTrial trial : lane.live)
		{
			List<AssertionVerdict> given = verdicts(lane, member, tier, current, trial);
			TuningRecord own = new TuningRecord(trial, Map.of(member.harness().name(), given));
			if (own.disagrees())
				remaining.add(own);
		}
		return remaining;
	}

	/**
	 * Validates a tier that agrees with every assertion tuning trial: runs up to {@value #MAXIMUM_ATTEMPTS} attempts,
	 * and between them joins the mismatched assertion certification trials to the assertion tuning trials and rewrites
	 * the text against them.
	 *
	 * @param lane      the harness's own copy of the state, which this call changes
	 * @param member    the harness
	 * @param members   every requested harness
	 * @param tier      the tier
	 * @param directory the contract author's directory
	 * @param attempts  receives each attempt
	 * @return the assertion tuning trials on which the tier disagrees when the text could not be tuned to the joined
	 *   trials, otherwise an empty list
	 * @throws IOException          if a session does not complete or its output is invalid
	 * @throws InterruptedException if the operation is interrupted
	 */
	private List<TuningRecord> validate(State lane, Member member, List<Member> members,
		AssertionEvaluatorTierResolution tier, Path directory, List<EvaluatorSelectionResult.Attempt> attempts)
		throws IOException, InterruptedException
	{
		for (int number = 1; number <= MAXIMUM_ATTEMPTS; ++number)
		{
			EvaluatorSelectionResult.Attempt attempt = attempt(lane, member, members, tier, directory);
			attempts.add(attempt);
			if (attempt.passed())
				return List.of();
			for (EvaluatorSelectionResult.Mismatch mismatch : attempt.mismatches())
			{
				if (!mismatch.voided())
					lane.live.add(mismatch.trial());
			}
			if (number == MAXIMUM_ATTEMPTS)
				break;
			List<TuningRecord> remaining = disagreeing(tune(lane, List.of(new Candidate(member, tier)), directory, true));
			if (!remaining.isEmpty())
				return remaining;
		}
		return List.of();
	}

	/**
	 * Runs one validation attempt: a separate session of the contract author writes the assertion certification
	 * trials from the frozen text, the tier evaluates each once, and each mismatch is cross-checked.
	 *
	 * @param lane      the harness's own copy of the state, which this call changes
	 * @param member    the harness
	 * @param members   every requested harness
	 * @param tier      the tier
	 * @param directory the contract author's directory
	 * @return the attempt
	 * @throws IOException          if a session does not complete or its output is invalid
	 * @throws InterruptedException if the operation is interrupted
	 */
	private EvaluatorSelectionResult.Attempt attempt(State lane, Member member, List<Member> members,
		AssertionEvaluatorTierResolution tier, Path directory) throws IOException, InterruptedException
	{
		EvaluatedAssertion frozen = lane.current();
		SessionRequest request = madeUpTrials.request(directory, authoring, MadeUpTrialsJob.CERTIFICATION, frozen,
			lane.test, lane.cases);
		lane.authorSessions += 1;
		int session = lane.authorSessions;
		SessionResult.Completed completed = completed(sessions.run(request), "The assertion certification trials session");
		MadeUpTrialsProtocol.Written written = madeUpTrials.readRepeating(completed, MadeUpTrialsJob.CERTIFICATION,
			frozen, lane.cases, lane.scratch, List.of());
		List<MadeUpTrial> trials = new ArrayList<>(MadeUpTrialsJob.CERTIFICATION.minimum());
		List<MadeUpTrial> seen = new ArrayList<>();
		for (MadeUpTrial trial : written.trials())
		{
			MadeUpTrial named = named(trial, session);
			requireTurns(lane.test, named);
			trials.add(named);
			seen.add(named);
		}
		for (MadeUpTrial repeat : written.repeats())
			seen.add(named(repeat, session));
		for (MadeUpTrial repeat : written.repeats())
			trials.add(replacement(lane, frozen, named(repeat, session), seen, directory));

		List<MadeUpTrial> evaluated = new ArrayList<>(trials.size());
		List<EvaluatorSelectionResult.Mismatch> mismatches = new ArrayList<>();
		// A voided trial's replacement is evaluated after the trials that are already waiting
		Deque<MadeUpTrial> waiting = new ArrayDeque<>(trials);
		while (!waiting.isEmpty())
		{
			MadeUpTrial trial = waiting.removeFirst();
			AssertionVerdict given = evaluate(lane, member, tier, frozen, trial);
			if (given.verdict() == trial.expectedVerdict())
			{
				evaluated.add(trial);
				continue;
			}
			List<AssertionVerdict> check = crossCheck(lane, members, frozen, trial);
			boolean voided = check.stream().allMatch(verdict -> verdict.verdict() == given.verdict());
			MadeUpTrial replacement = null;
			if (voided)
			{
				replacement = replacement(lane, frozen, trial, seen, directory);
				waiting.addLast(replacement);
			}
			else
				evaluated.add(trial);
			mismatches.add(new EvaluatorSelectionResult.Mismatch(trial, given, check, voided, replacement));
		}
		return new EvaluatorSelectionResult.Attempt(tier, evaluated, mismatches);
	}

	/**
	 * Returns the trial of a session of the contract author under an id that no trial of another session has.
	 *
	 * @param trial   the trial
	 * @param session the number of the session among the sessions that wrote assertion certification trials for the
	 *                harness
	 * @return the trial
	 */
	private static MadeUpTrial named(MadeUpTrial trial, int session)
	{
		return trial.withId("c" + session + "-" + trial.id());
	}

	/**
	 * Has a session that sees no verdict write the one trial that takes the place of a voided or repeated assertion
	 * certification trial, in the same class and of the same kind.
	 *
	 * @param lane      the harness's own copy of the state, which this call changes
	 * @param frozen    the assertion with its frozen text
	 * @param replaced  the voided or repeated trial
	 * @param seen      every trial of the attempt, which the replacement must not repeat, and which this call extends
	 * @param directory the contract author's directory
	 * @return the replacement
	 * @throws IOException          if a session does not complete, its output is invalid, or it repeats a trial of the
	 *                              attempt in each of {@value #MAXIMUM_REPLACEMENT_SESSIONS} sessions
	 * @throws InterruptedException if the operation is interrupted
	 */
	private MadeUpTrial replacement(State lane, EvaluatedAssertion frozen, MadeUpTrial replaced, List<MadeUpTrial> seen,
		Path directory) throws IOException, InterruptedException
	{
		for (int i = 0; i < MAXIMUM_REPLACEMENT_SESSIONS; ++i)
		{
			SessionRequest request = madeUpTrials.requestReplacement(directory, authoring, frozen, lane.test, lane.cases,
				replaced.trialClass(), replaced.kind());
			lane.authorSessions += 1;
		int session = lane.authorSessions;
			SessionResult.Completed completed = completed(sessions.run(request), "The replacement session");
			MadeUpTrialsProtocol.Written written = madeUpTrials.readRepeating(completed, MadeUpTrialsJob.REPLACEMENT,
				frozen, lane.cases, lane.scratch, seen);
			if (written.trials().isEmpty())
			{
				seen.add(named(written.repeats().getFirst(), session));
				continue;
			}
			MadeUpTrial replacement = named(written.trials().getFirst(), session);
			if (!replacement.trialClass().equals(replaced.trialClass()) || replacement.kind() != replaced.kind())
			{
				throw new IOException("The replacement '" + replacement.id() + "' has the class '" +
					replacement.trialClass() + "' and the kind " + EnumNames.lowerCase(replacement.kind()) + ", but " +
					"it must have the class '" + replaced.trialClass() + "' and the kind " +
					EnumNames.lowerCase(replaced.kind()));
			}
			requireTurns(lane.test, replacement);
			seen.add(replacement);
			return replacement;
		}
		throw new IOException("The replacement sessions for the made-up trial '" + replaced.id() + "' repeated a " +
			"made-up trial of the attempt " + MAXIMUM_REPLACEMENT_SESSIONS + " times");
	}

	/**
	 * Has two xhigh-tier evaluators evaluate a trial that a tier's verdict differs from, to decide whether the author's
	 * expected verdict was wrong. The evaluators are those of the first two requested harnesses, or two sessions of the
	 * evaluator of the only requested harness.
	 *
	 * @param lane    the harness's own copy of the state, which this call changes
	 * @param members every requested harness
	 * @param frozen  the assertion with its frozen text
	 * @param trial   the trial
	 * @return the two verdicts
	 * @throws IOException          if a session does not complete or its verdict is invalid
	 * @throws InterruptedException if the operation is interrupted
	 */
	private List<AssertionVerdict> crossCheck(State lane, List<Member> members, EvaluatedAssertion frozen,
		MadeUpTrial trial) throws IOException, InterruptedException
	{
		Member second = members.getFirst();
		if (members.size() > 1)
			second = members.get(1);
		else
			lane.weakerCheck = true;
		List<AssertionVerdict> verdicts = new ArrayList<>(2);
		for (Member checker : List.of(members.getFirst(), second))
			verdicts.add(evaluate(lane, checker, checker.harness().tiers().xhigh(), frozen, trial));
		return verdicts;
	}

	/**
	 * Returns the two verdicts that a tier of a harness gives an assertion tuning trial under the current text,
	 * evaluating the trial twice unless the lane's cache holds its verdicts.
	 *
	 * @param state      the state that the harness reads
	 * @param member     the harness
	 * @param resolution the tier's agent, model and effort
	 * @param current    the assertion with its current text
	 * @param trial      the trial
	 * @return the two verdicts
	 * @throws IOException          if a session does not complete or its verdict is invalid
	 * @throws InterruptedException if the operation is interrupted
	 */
	private List<AssertionVerdict> verdicts(State state, Member member, AssertionEvaluatorTierResolution resolution,
		EvaluatedAssertion current, MadeUpTrial trial) throws IOException, InterruptedException
	{
		Map<String, List<AssertionVerdict>> cache = state.cache(member, resolution);
		List<AssertionVerdict> given = cache.get(trial.id());
		if (given != null)
			return given;
		given = new ArrayList<>(SESSIONS_PER_TRIAL);
		for (int i = 0; i < SESSIONS_PER_TRIAL; ++i)
			given.add(evaluate(state, member, resolution, current, trial));
		cache.put(trial.id(), given);
		return given;
	}

	/**
	 * Evaluates a trial once, in a fresh session of a tier of a harness, without its expected verdict.
	 *
	 * @param state      the state that holds the trial's record
	 * @param member     the harness
	 * @param resolution the tier's agent, model and effort
	 * @param current    the assertion with the text to evaluate
	 * @param trial      the trial
	 * @return the verdict
	 * @throws IOException          if the session does not complete or its verdict is invalid
	 * @throws InterruptedException if the operation is interrupted
	 */
	private AssertionVerdict evaluate(State state, Member member, AssertionEvaluatorTierResolution resolution,
		EvaluatedAssertion current, MadeUpTrial trial) throws IOException, InterruptedException
	{
		AssertionEvaluatorProfile profile = member.harness().evaluator().withResolution(resolution);
		RecordedTrial recorded = state.recorded(trial);
		TestCase testCase = state.cases.get(trial.testCase() - 1);
		DrawnTestCase drawn = new DrawnTestCase(state.test.id(), state.test.id(), testCase,
			state.test.expandTurns(testCase), state.test.expectedBehaviour(), "made-up", DrawStream.Kind.DEVELOPMENT, 0,
			true);
		SessionRequest request = member.evidence().request(profile, drawn, recorded, current, state.scratch);
		SessionResult.Completed completed = completed(member.harness().sessions().run(request),
			"The assertion evaluator session of the harness '" + member.harness().name() + "' for the made-up trial '" +
			trial.id() + "'");
		Optional<List<AssertionVerdict>> decided = member.harness().protocol().verdicts(completed, List.of(current));
		if (decided.isEmpty() || decided.get().size() != 1)
		{
			throw new IOException("The verdict of the harness '" + member.harness().name() + "' for the made-up " +
				"trial '" + trial.id() + "' does not decide the assertion '" + current.assertion().id() +
				"' exactly once");
		}
		return decided.get().getFirst();
	}

	/**
	 * Returns a completed session.
	 *
	 * @param result the session's result
	 * @param name   names the session
	 * @return the completed session
	 * @throws IOException if the session did not complete
	 */
	private static SessionResult.Completed completed(SessionResult result, String name) throws IOException
	{
		if (result instanceof SessionResult.Completed completed)
			return completed;
		StringBuilder detail = new StringBuilder(result.getClass().getSimpleName());
		if (result instanceof SessionResult.Failed failed)
			detail.append(": ").append(failed.reason());
		else if (result instanceof SessionResult.LaunchRefused refused)
			detail.append(": ").append(refused.reason());
		throw new IOException(name + " did not complete (" + detail + ")");
	}

	/**
	 * A harness with what selection derived from it.
	 *
	 * @param harness  the harness
	 * @param evidence builds the evidence of an assertion evaluator session of the harness
	 * @param ladder   the harness's agents before its xhigh tier, from the cheapest, resolved
	 */
	private record Member(SelectionHarness harness, AssertionExampleEvidence evidence,
		List<AssertionEvaluatorTierResolution> ladder)
	{
	}

	/**
	 * A harness with the tier whose verdicts the assertion's text is tuned to.
	 *
	 * @param member the harness
	 * @param tier   the tier's agent, model and effort
	 */
	private record Candidate(Member member, AssertionEvaluatorTierResolution tier)
	{
	}

	/**
	 * What the harnesses of one selection share: the assertion's text, the trials that remain and what the contract
	 * author changed.
	 */
	private final class State
	{
		private final PromptTest test;
		private final List<TestCase> cases;
		private final Path project;
		private final Path scratch;
		private final EvaluatedAssertion declared;
		private final List<MadeUpTrial> live = new ArrayList<>();
		private final List<EvaluatorSelectionResult.Rewrite> rewrites = new ArrayList<>();
		private final List<EvaluatorSelectionResult.Change> changes = new ArrayList<>();
		private final Map<String, RecordedTrial> recorded;
		private final Map<String, Map<String, List<AssertionVerdict>>> cached = new HashMap<>();
		private String text;
		private int counted;
		private int authorSessions;
		private boolean weakerCheck;

		/**
		 * Creates the state.
		 *
		 * @param test      the prompt test
		 * @param cases     the development test cases
		 * @param project   the staged project
		 * @param scratch   the scratch directory
		 * @param declared  the evaluated assertion with its declared text
		 */
		State(PromptTest test, List<TestCase> cases, Path project, Path scratch, EvaluatedAssertion declared)
		{
			this.test = test;
			this.cases = cases;
			this.project = project;
			this.scratch = scratch;
			this.declared = declared;
			this.recorded = new HashMap<>();
			this.text = declared.assertion().statement();
		}

		/**
		 * Creates a copy of another state, which a harness changes by itself.
		 *
		 * @param other the state to copy
		 */
		private State(State other)
		{
			this.test = other.test;
			this.cases = other.cases;
			this.project = other.project;
			this.scratch = other.scratch;
			this.declared = other.declared;
			this.live.addAll(other.live);
			this.rewrites.addAll(other.rewrites);
			this.changes.addAll(other.changes);
			this.recorded = other.recorded;
			other.cached.forEach((key, verdicts) -> this.cached.put(key, new HashMap<>(verdicts)));
			this.text = other.text;
			this.counted = other.counted;
			this.authorSessions = other.authorSessions;
			this.weakerCheck = other.weakerCheck;
		}

		/**
		 * Returns a copy of this state, which a harness changes by itself.
		 *
		 * @return the copy
		 */
		State fork()
		{
			return new State(this);
		}

		/**
		 * Returns the verdicts that a tier of a harness gave the trials under the current text, by trial id, which the
		 * caller updates.
		 *
		 * @param member     the harness
		 * @param resolution the tier
		 * @return the verdicts
		 */
		Map<String, List<AssertionVerdict>> cache(Member member, AssertionEvaluatorTierResolution resolution)
		{
			return cached.computeIfAbsent(member.harness().name() + "/" + resolution.agent(), _ -> new HashMap<>());
		}

		/**
		 * Returns the evaluated assertion with its current text.
		 *
		 * @return the assertion
		 */
		EvaluatedAssertion current()
		{
			Assertion assertion = declared.assertion();
			return new EvaluatedAssertion(new Assertion(assertion.id(), assertion.kind(), assertion.tool(),
				assertion.onToolFailure(), text, assertion.evaluatorReason(), assertion.evidenceScope()),
				declared.requirement());
		}

		/**
		 * Applies the settlements of a rewrite, in order.
		 *
		 * @param agent   the assertion evaluator agent whose disagreements the rewrite settled
		 * @param rewrite the rewrite
		 * @return {@code true} if the rewrite changed the text
		 */
		boolean apply(String agent, AssertionRewrite rewrite)
		{
			for (AssertionRewrite.Settlement settlement : rewrite.settlements())
			{
				changes.add(new EvaluatorSelectionResult.Change(agent, settlement));
				int index = indexOf(settlement.trialId());
				switch (settlement.kind())
				{
					case REWRITE ->
					{
					}
					case CHANGE_EXPECTED_VERDICT -> live.set(index, live.get(index).
						withExpectedVerdict(opposite(live.get(index))));
					case VOID -> live.remove(index);
				}
			}
			if (rewrite.assertionText() == null)
				return false;
			rewrites.add(new EvaluatorSelectionResult.Rewrite(agent, text, rewrite.assertionText(),
				rewrite.measurableConditions()));
			text = rewrite.assertionText();
			cached.clear();
			return true;
		}

		/**
		 * Returns the position of a trial that remains.
		 *
		 * @param id the trial's id
		 * @return the position
		 * @throws IllegalStateException if no such trial remains
		 */
		private int indexOf(String id)
		{
			for (int i = 0; i < live.size(); ++i)
			{
				if (live.get(i).id().equals(id))
					return i;
			}
			throw new IllegalStateException("The settled trial '" + id + "' does not remain");
		}

		/**
		 * Returns the record of a made-up trial, staging its files on first use.
		 *
		 * @param trial the trial
		 * @return the record
		 * @throws IOException if the activity or the project changes cannot be staged
		 */
		RecordedTrial recorded(MadeUpTrial trial) throws IOException
		{
			RecordedTrial found = recorded.get(trial.id());
			if (found == null)
			{
				found = stage(trial, project, scratch);
				recorded.put(trial.id(), found);
			}
			return found;
		}
	}

	/**
	 * Returns a harness's selection.
	 *
	 * @param lane          the state that the harness read
	 * @param name          the harness's name
	 * @param evaluator     the certified evaluator
	 * @param reason        the reason for the xhigh-tier evaluator, or {@code null}
	 * @param disagreements the remaining disagreements
	 * @param attempts      the validation attempts
	 * @param trialCount    N
	 * @return the selection
	 */
	private static EvaluatorSelectionResult.HarnessSelection harnessSelection(State lane, String name,
		AssertionEvaluatorTierResolution evaluator, String reason, List<TuningRecord> disagreements,
		List<EvaluatorSelectionResult.Attempt> attempts, int trialCount)
	{
		return new EvaluatorSelectionResult.HarnessSelection(name, evaluator, reason, disagreements, lane.text, lane.live,
			lane.rewrites, lane.changes, new EvaluatorSelectionResult.Validation(attempts, trialCount, lane.weakerCheck));
	}

	/**
	 * Returns the other verdict.
	 *
	 * @param trial the trial
	 * @return the verdict that the trial does not expect
	 */
	private static Verdict opposite(MadeUpTrial trial)
	{
		if (trial.expectedVerdict() == Verdict.PASS)
			return Verdict.FAIL;
		return Verdict.PASS;
	}

	/**
	 * Stages a made-up trial as the record that an assertion evaluator reads: for a response assertion its replies
	 * alone, and for an actions assertion also its activity and a project that has its changes.
	 *
	 * @param trial   the trial
	 * @param project the staged project that the trial changes
	 * @param scratch the scratch directory
	 * @return the record
	 * @throws IOException if the activity or a project change cannot be staged
	 */
	private RecordedTrial stage(MadeUpTrial trial, Path project, Path scratch) throws IOException
	{
		if (trial.activity() == null)
			return RecordedTrial.written(trial.responses(), new SessionEvidence(List.of()), project, project);
		Path directory = Files.createTempDirectory(scratch, "made-up-trial-");
		Path file = directory.resolve(ActivityFile.EXAMPLE_NAME);
		Files.writeString(file, json.writeValueAsString(trial.activity()));
		SessionEvidence activity = ActivityFile.read(json, file, UnaryOperator.identity());
		AssertionExamples.requireCatForm(json, activity);
		Path effects = Files.createDirectory(directory.resolve("project"));
		FileTree.copy(project, effects, _ -> false);
		Path root = effects.toRealPath();
		for (MadeUpTrial.ProjectChange change : trial.projectChanges())
		{
			Path target = effects.resolve(change.path());
			Files.deleteIfExists(target);
			if (change.content() == null)
				continue;
			Files.createDirectories(target.getParent());
			if (!target.getParent().toRealPath().startsWith(root) || Files.isSymbolicLink(target))
			{
				throw new IOException("The made-up trial '" + trial.id() + "' changes '" + change.path() + "', which " +
					"leaves the project");
			}
			Files.writeString(target, change.content());
		}
		return RecordedTrial.written(trial.responses(), activity, project, effects);
	}
}
