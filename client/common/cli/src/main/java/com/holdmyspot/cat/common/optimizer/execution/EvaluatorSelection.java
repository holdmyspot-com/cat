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
import com.holdmyspot.cat.common.optimizer.workspace.FileTree;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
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
 * assertion's one shared text, on the assertion tuning trials that the contract author wrote once.
 * <p>
 * The cheapest tier of each harness evaluates each assertion tuning trial twice, in two fresh sessions and without the
 * expected verdict. A trial on which any verdict of any harness differs from its expected verdict is a disagreement.
 * While disagreements remain, one rewrite session of the contract author receives the verdicts of every harness and
 * settles each disagreement by rewriting the assertion's text, changing the expected verdict or voiding the trial. A
 * rewrite is requested only if the previous one strictly reduced the number of disagreements, and at most
 * {@value #MAXIMUM_REWRITES} are requested. Each harness whose cheapest tier still disagrees then tries its next
 * tier, {@code medium} and then {@code high}, by itself, with the same trials and the text as it stands. When no tier
 * of a harness before the xhigh tier agrees with every expected verdict, the harness's xhigh-tier evaluator is its
 * certified evaluator, with the reason {@value #REFINEMENT_EXHAUSTED}. No verdict of any evaluator sets or changes an
 * expected verdict.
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
	private static final List<String> TIERS = List.of("assertion-evaluator-low", "assertion-evaluator-medium",
		"assertion-evaluator-high");
	private static final int SESSIONS_PER_TRIAL = 2;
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

		List<TuningRecord> cheapest = tuneCheapest(state, members, authorDirectory);
		List<EvaluatorSelectionResult.HarnessSelection> selections = new ArrayList<>(members.size());
		for (Member member : members)
			selections.add(selectTier(state, member, cheapest));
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
		int turns = test.turns().size();
		for (MadeUpTrial trial : trials)
		{
			if (trial.responses().size() != turns)
			{
				throw new IOException("The made-up trial '" + trial.id() + "' has " + trial.responses().size() +
					" turns of trial_response, but the prompt test has " + turns);
			}
		}
		return trials;
	}

	/**
	 * Tunes the assertion's one text against the cheapest tier of every harness.
	 *
	 * @param state     the state that the harnesses share
	 * @param members   the harnesses
	 * @param directory the contract author's directory
	 * @return each assertion tuning trial that remains with the verdicts of every harness under the final text
	 * @throws IOException          if a session does not complete or its output is invalid
	 * @throws InterruptedException if the operation is interrupted
	 */
	private List<TuningRecord> tuneCheapest(State state, List<Member> members, Path directory)
		throws IOException, InterruptedException
	{
		Map<String, Map<String, List<AssertionVerdict>>> cached = new HashMap<>();
		int rewrites = 0;
		int previous = Integer.MAX_VALUE;
		while (true)
		{
			EvaluatedAssertion current = state.current();
			List<TuningRecord> records = new ArrayList<>(state.live.size());
			for (MadeUpTrial trial : state.live)
			{
				Map<String, List<AssertionVerdict>> given = new LinkedHashMap<>();
				for (Member member : members)
				{
					Map<String, List<AssertionVerdict>> cache = cached.computeIfAbsent(member.harness().name(),
						_ -> new HashMap<>());
					given.put(member.harness().name(), verdicts(state, member, member.ladder().getFirst(), current,
						trial, cache));
				}
				records.add(new TuningRecord(trial, given));
			}
			int disagreements = records.stream().filter(TuningRecord::disagrees).toList().size();
			if (disagreements == 0 || rewrites == MAXIMUM_REWRITES || rewrites > 0 && disagreements >= previous)
				return records;
			previous = disagreements;
			++rewrites;
			SessionRequest request = rewriting.request(directory, authoring, current, records, state.test, state.cases);
			SessionResult.Completed completed = completed(sessions.run(request), "The rewrite session");
			AssertionRewrite rewrite = rewriting.read(completed, state.text, records);
			if (state.apply(TIERS.getFirst(), rewrite))
				cached.clear();
		}
	}

	/**
	 * Selects the certified evaluator of one harness: its cheapest tier if that agreed with every expected verdict,
	 * otherwise the first of its next tiers that does, evaluated by itself under the text as it stands, otherwise its
	 * xhigh tier.
	 *
	 * @param state    the state that the harnesses share
	 * @param member   the harness
	 * @param cheapest each trial with the verdicts of every harness's cheapest tier under the final text
	 * @return the harness's selection
	 * @throws IOException          if a session does not complete or its verdict is invalid
	 * @throws InterruptedException if the operation is interrupted
	 */
	private EvaluatorSelectionResult.HarnessSelection selectTier(State state, Member member,
		List<TuningRecord> cheapest) throws IOException, InterruptedException
	{
		String name = member.harness().name();
		List<TuningRecord> remaining = new ArrayList<>();
		for (TuningRecord record : cheapest)
		{
			TuningRecord own = new TuningRecord(record.trial(), Map.of(name, record.verdicts().get(name)));
			if (own.disagrees())
				remaining.add(own);
		}
		if (remaining.isEmpty())
			return new EvaluatorSelectionResult.HarnessSelection(name, member.ladder().getFirst(), null, List.of());
		EvaluatedAssertion current = state.current();
		for (AssertionEvaluatorTierResolution resolution : member.ladder().subList(1, member.ladder().size()))
		{
			remaining.clear();
			for (MadeUpTrial trial : state.live)
			{
				List<AssertionVerdict> given = verdicts(state, member, resolution, current, trial, new HashMap<>());
				TuningRecord own = new TuningRecord(trial, Map.of(name, given));
				if (own.disagrees())
					remaining.add(own);
			}
			if (remaining.isEmpty())
				return new EvaluatorSelectionResult.HarnessSelection(name, resolution, null, List.of());
		}
		return new EvaluatorSelectionResult.HarnessSelection(name, member.harness().tiers().xhigh(),
			REFINEMENT_EXHAUSTED, remaining);
	}

	/**
	 * Returns the two verdicts that a tier of a harness gives an assertion tuning trial under the current text,
	 * evaluating the trial twice unless the cache holds its verdicts.
	 *
	 * @param state      the state that the harnesses share
	 * @param member     the harness
	 * @param resolution the tier's agent, model and effort
	 * @param current    the assertion with its current text
	 * @param trial      the trial
	 * @param cache      the verdicts of the tier under the current text, by trial id, which this call updates
	 * @return the two verdicts
	 * @throws IOException          if a session does not complete or its verdict is invalid
	 * @throws InterruptedException if the operation is interrupted
	 */
	private List<AssertionVerdict> verdicts(State state, Member member, AssertionEvaluatorTierResolution resolution,
		EvaluatedAssertion current, MadeUpTrial trial, Map<String, List<AssertionVerdict>> cache)
		throws IOException, InterruptedException
	{
		List<AssertionVerdict> given = cache.get(trial.id());
		if (given != null)
			return given;
		AssertionEvaluatorProfile profile = member.harness().evaluator().withResolution(resolution);
		RecordedTrial recorded = state.recorded(trial);
		TestCase testCase = state.cases.get(trial.testCase() - 1);
		DrawnTestCase drawn = new DrawnTestCase(state.test.id(), state.test.id(), testCase,
			state.test.expandTurns(testCase), state.test.expectedBehaviour(), "made-up", DrawStream.Kind.DEVELOPMENT, 0,
			true);
		given = new ArrayList<>(SESSIONS_PER_TRIAL);
		for (int i = 0; i < SESSIONS_PER_TRIAL; ++i)
		{
			SessionRequest request = member.evidence().request(profile, drawn, recorded, current, state.scratch);
			SessionResult.Completed completed = completed(member.harness().sessions().run(request),
				"The assertion evaluator session of the harness '" + member.harness().name() +
				"' for the made-up trial '" + trial.id() + "'");
			Optional<List<AssertionVerdict>> decided = member.harness().protocol().verdicts(completed, List.of(current));
			if (decided.isEmpty() || decided.get().size() != 1)
			{
				throw new IOException("The verdict of the harness '" + member.harness().name() + "' for the made-up " +
					"trial '" + trial.id() + "' does not decide the assertion '" + current.assertion().id() +
					"' exactly once");
			}
			given.add(decided.get().getFirst());
		}
		cache.put(trial.id(), given);
		return given;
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
		private final Map<String, RecordedTrial> recorded = new HashMap<>();
		private String text;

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
			this.text = declared.assertion().statement();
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
