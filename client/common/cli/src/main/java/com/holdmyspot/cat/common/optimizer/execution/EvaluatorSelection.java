package com.holdmyspot.cat.common.optimizer.execution;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.campaign.Verdict;
import com.holdmyspot.cat.common.optimizer.contract.Assertion;
import com.holdmyspot.cat.common.optimizer.contract.AssertionEvaluatorProfile;
import com.holdmyspot.cat.common.optimizer.contract.AssertionEvaluatorTierResolution;
import com.holdmyspot.cat.common.optimizer.contract.AssertionExamples;
import com.holdmyspot.cat.common.optimizer.contract.DrawStream;
import com.holdmyspot.cat.common.optimizer.contract.DrawnTestCase;
import com.holdmyspot.cat.common.optimizer.contract.JudgedAssertion;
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
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.UnaryOperator;
import tools.jackson.databind.json.JsonMapper;

/**
 * Chooses the certified assertion evaluator of one evaluated assertion, and tunes the assertion's text, on the
 * assertion tuning trials that the contract author wrote.
 * <p>
 * The cheapest tier evaluates each assertion tuning trial twice, in two fresh sessions and without the expected
 * verdict. A trial on which either verdict differs from its expected verdict is a disagreement. While disagreements
 * remain, a rewrite session of the contract author settles each by rewriting the assertion's text, changing the
 * expected verdict or voiding the trial. A rewrite is requested only if the previous one in the tier strictly reduced
 * the disagreements, and at most {@value #MAXIMUM_REWRITES} are requested in a tier. The next tier then repeats the
 * procedure with the same trials and the text as it stands. When no tier before the xhigh tier agrees with every
 * expected verdict, the xhigh-tier evaluator is the certified evaluator, with the reason
 * {@value #REFINEMENT_EXHAUSTED}. No verdict of any evaluator sets or changes an expected verdict.
 * <p>
 * <b>Thread Safety:</b> This class is not thread-safe.
 */
public final class EvaluatorSelection
{
	/**
	 * The most rewrites that one tier is given.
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
	private final JudgeProtocol judge;
	private final AssertionEvaluatorProfile evaluator;
	private final AssertionEvaluatorTiers tiers;
	private final TrialProfile authoring;
	private final Split split;
	private final SelectionSessions sessions;
	private final AssertionExampleEvidence evidence;
	private final MadeUpTrialsProtocol madeUpTrials;
	private final AssertionRewriteProtocol rewriting;

	/**
	 * Creates the selection.
	 *
	 * @param json      the operation-owned JSON mapper
	 * @param judge     builds each assertion evaluator session's request and reads its verdict
	 * @param evaluator the assertion evaluator's prompts, rubric and decision rule, which each tier runs with its own
	 *                  model and effort
	 * @param tiers     resolves an assertion evaluator agent to its model and effort
	 * @param authoring the profile that the contract author's sessions run in
	 * @param split     the split of test cases into the development and held-out parts
	 * @param sessions  runs each session
	 * @throws NullPointerException if any argument is null
	 */
	public EvaluatorSelection(JsonMapper json, JudgeProtocol judge, AssertionEvaluatorProfile evaluator,
		AssertionEvaluatorTiers tiers, TrialProfile authoring, Split split, SelectionSessions sessions)
	{
		requireThat(json, "json").isNotNull();
		requireThat(judge, "judge").isNotNull();
		requireThat(evaluator, "evaluator").isNotNull();
		requireThat(tiers, "tiers").isNotNull();
		requireThat(authoring, "authoring").isNotNull();
		requireThat(split, "split").isNotNull();
		requireThat(sessions, "sessions").isNotNull();
		this.json = json;
		this.judge = judge;
		this.evaluator = evaluator;
		this.tiers = tiers;
		this.authoring = authoring;
		this.split = split;
		this.sessions = sessions;
		this.evidence = new AssertionExampleEvidence(json, judge);
		this.madeUpTrials = new MadeUpTrialsProtocol(json);
		this.rewriting = new AssertionRewriteProtocol(json);
	}

	/**
	 * Selects the certified evaluator of an evaluated assertion and tunes the assertion's text.
	 *
	 * @param test            the assertion's prompt test
	 * @param assertion       the evaluated assertion, with its declared text
	 * @param project         the staged project that the made-up trials of an actions assertion change
	 * @param authorDirectory the existing, empty directory that the contract author's sessions work in
	 * @param scratch         an existing, private directory for the files that the evaluator sessions read
	 * @return the certified evaluator, the text and the trials that remain, and what the contract author changed
	 * @throws NullPointerException if any argument is null
	 * @throws IOException          if a session does not complete, the contract author's output or an evaluator's
	 *                              verdict is invalid, a made-up trial cannot be staged, or the harness defines no
	 *                              agent for the cheapest, medium or high tier
	 * @throws InterruptedException if the operation is interrupted
	 */
	public EvaluatorSelectionResult select(PromptTest test, JudgedAssertion assertion, Path project,
		Path authorDirectory, Path scratch) throws IOException, InterruptedException
	{
		requireThat(test, "test").isNotNull();
		requireThat(assertion, "assertion").isNotNull();
		requireThat(project, "project").isNotNull();
		requireThat(authorDirectory, "authorDirectory").isNotNull();
		requireThat(scratch, "scratch").isNotNull();
		List<AssertionEvaluatorTierResolution> ladder = resolveTiers();
		List<TestCase> cases = split.testCases(test, Part.DEVELOPMENT);
		if (cases.isEmpty())
			throw new IOException("The prompt test '" + test.id() + "' has no development test case");
		State state = new State(test, cases, project, scratch, assertion);
		state.live.addAll(writeTrials(test, assertion, authorDirectory, cases, scratch));

		List<TuningRecord> remaining = List.of();
		for (AssertionEvaluatorTierResolution resolution : ladder)
		{
			remaining = tune(state, resolution, authorDirectory);
			if (remaining.isEmpty())
			{
				return new EvaluatorSelectionResult(resolution, null, state.text, state.live, state.rewrites,
					state.changes, List.of());
			}
		}
		return new EvaluatorSelectionResult(tiers.xhigh(), REFINEMENT_EXHAUSTED, state.text, state.live, state.rewrites,
			state.changes, remaining);
	}

	/**
	 * Resolves the tiers that are tried before the xhigh tier, in order.
	 *
	 * @return the resolutions
	 * @throws IOException          if the harness defines none of an agent, or an agent cannot be resolved
	 * @throws InterruptedException if the operation is interrupted
	 */
	private List<AssertionEvaluatorTierResolution> resolveTiers() throws IOException, InterruptedException
	{
		List<AssertionEvaluatorTierResolution> ladder = new ArrayList<>(TIERS.size());
		for (String agent : TIERS)
		{
			Optional<AssertionEvaluatorTierResolution> resolution = tiers.resolve(agent);
			if (resolution.isEmpty())
			{
				throw new IOException("The harness defines no " + agent + " agent, and every tier before " +
					AssertionEvaluatorTiers.XHIGH_AGENT + " must be defined to select an evaluator");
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
	private List<MadeUpTrial> writeTrials(PromptTest test, JudgedAssertion assertion, Path authorDirectory,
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
	 * Tunes the assertion against one tier.
	 *
	 * @param state      the state that the tiers share
	 * @param resolution the tier's agent, model and effort
	 * @param directory  the contract author's directory
	 * @return the disagreements that remain, empty if the tier agrees with every expected verdict
	 * @throws IOException          if a session does not complete or its output is invalid
	 * @throws InterruptedException if the operation is interrupted
	 */
	private List<TuningRecord> tune(State state, AssertionEvaluatorTierResolution resolution, Path directory)
		throws IOException, InterruptedException
	{
		AssertionEvaluatorProfile profile = evaluator.withResolution(resolution);
		Map<String, List<AssertionVerdict>> verdicts = new HashMap<>();
		int rewrites = 0;
		int previous = Integer.MAX_VALUE;
		while (true)
		{
			JudgedAssertion current = state.current();
			List<TuningRecord> records = evaluate(state, profile, current, verdicts);
			List<TuningRecord> disagreements = records.stream().filter(TuningRecord::disagrees).toList();
			if (disagreements.isEmpty() || rewrites == MAXIMUM_REWRITES ||
				rewrites > 0 && disagreements.size() >= previous)
			{
				return disagreements;
			}
			previous = disagreements.size();
			++rewrites;
			SessionRequest request = rewriting.request(directory, authoring, current, records, state.test, state.cases);
			SessionResult.Completed completed = completed(sessions.run(request), "The rewrite session");
			AssertionRewrite rewrite = rewriting.read(completed, state.text, records);
			if (state.apply(resolution.agent(), rewrite))
				verdicts.clear();
		}
	}

	/**
	 * Evaluates each assertion tuning trial that has no verdicts under the current text, twice.
	 *
	 * @param state    the state that the tiers share
	 * @param profile  the tier's profile
	 * @param current  the assertion with its current text
	 * @param verdicts the verdicts of the tier under the current text, by trial id
	 * @return each trial with its two verdicts
	 * @throws IOException          if a session does not complete or its verdict is invalid
	 * @throws InterruptedException if the operation is interrupted
	 */
	private List<TuningRecord> evaluate(State state, AssertionEvaluatorProfile profile, JudgedAssertion current,
		Map<String, List<AssertionVerdict>> verdicts) throws IOException, InterruptedException
	{
		List<TuningRecord> records = new ArrayList<>(state.live.size());
		for (MadeUpTrial trial : state.live)
		{
			List<AssertionVerdict> given = verdicts.get(trial.id());
			if (given == null)
			{
				RecordedTrial recorded = state.recorded(trial);
				TestCase testCase = state.cases.get(trial.testCase() - 1);
				DrawnTestCase drawn = new DrawnTestCase(state.test.id(), state.test.id(), testCase,
					state.test.expandTurns(testCase), state.test.expectedBehaviour(), "made-up",
					DrawStream.Kind.DEVELOPMENT, 0, true);
				given = new ArrayList<>(SESSIONS_PER_TRIAL);
				for (int i = 0; i < SESSIONS_PER_TRIAL; ++i)
				{
					SessionRequest request = evidence.request(profile, drawn, recorded, current, state.scratch);
					SessionResult.Completed completed = completed(sessions.run(request),
						"The assertion evaluator session for the made-up trial '" + trial.id() + "'");
					Optional<List<AssertionVerdict>> decided = judge.verdicts(completed, List.of(current));
					if (decided.isEmpty() || decided.get().size() != 1)
					{
						throw new IOException("The assertion evaluator's verdict for the made-up trial '" + trial.id() +
							"' does not decide the assertion '" + current.assertion().id() + "' exactly once");
					}
					given.add(decided.get().getFirst());
				}
				verdicts.put(trial.id(), given);
			}
			records.add(new TuningRecord(trial, given));
		}
		return records;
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
	 * What the tiers of one selection share: the assertion's text, the trials that remain and what the contract
	 * author changed.
	 */
	private final class State
	{
		private final PromptTest test;
		private final List<TestCase> cases;
		private final Path project;
		private final Path scratch;
		private final JudgedAssertion declared;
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
		State(PromptTest test, List<TestCase> cases, Path project, Path scratch, JudgedAssertion declared)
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
		JudgedAssertion current()
		{
			Assertion assertion = declared.assertion();
			return new JudgedAssertion(new Assertion(assertion.id(), assertion.kind(), assertion.tool(),
				assertion.onToolFailure(), text, assertion.judgeReason(), assertion.evidenceScope()),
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
