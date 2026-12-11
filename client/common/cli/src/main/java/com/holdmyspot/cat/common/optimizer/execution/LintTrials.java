package com.holdmyspot.cat.common.optimizer.execution;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.common.PortablePaths;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.optimizer.campaign.Campaign;
import com.holdmyspot.cat.common.optimizer.campaign.Harness;
import com.holdmyspot.cat.common.optimizer.campaign.MeasurementIdentity;
import com.holdmyspot.cat.common.optimizer.contract.Cell;
import com.holdmyspot.cat.common.optimizer.contract.AssertionEvaluatorTierResolution;
import com.holdmyspot.cat.common.optimizer.contract.Contract;
import com.holdmyspot.cat.common.optimizer.contract.DrawStream;
import com.holdmyspot.cat.common.optimizer.contract.DrawnTestCase;
import com.holdmyspot.cat.common.optimizer.contract.Generator;
import com.holdmyspot.cat.common.optimizer.contract.AssertionEvaluatorProfile;
import com.holdmyspot.cat.common.optimizer.contract.EvaluatedAssertion;
import com.holdmyspot.cat.common.optimizer.contract.Part;
import com.holdmyspot.cat.common.optimizer.contract.PromptTest;
import com.holdmyspot.cat.common.optimizer.contract.TestCase;
import com.holdmyspot.cat.common.optimizer.contract.TestWorkspace;
import com.holdmyspot.cat.common.optimizer.contract.TrialPlugin;
import com.holdmyspot.cat.common.optimizer.contract.TrialProfiles;
import com.holdmyspot.cat.common.optimizer.inventory.FileInventory;
import com.holdmyspot.cat.common.optimizer.inventory.Overlay;
import com.holdmyspot.cat.common.optimizer.inventory.Sha256;
import com.holdmyspot.cat.common.optimizer.lint.LintFinding;
import com.holdmyspot.cat.common.optimizer.lint.LintKeys;
import com.holdmyspot.cat.common.optimizer.lint.LintPlan;
import com.holdmyspot.cat.common.optimizer.lint.LintRole;
import com.holdmyspot.cat.common.optimizer.port.SessionPort;
import com.holdmyspot.cat.common.optimizer.port.SessionResult;
import com.holdmyspot.cat.common.optimizer.port.SourceSelection;
import com.holdmyspot.cat.common.optimizer.port.WorkspacePort;
import com.holdmyspot.cat.common.optimizer.report.EnumNames;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;

/**
 * Runs the lint trials of prompt tests before CAT presents a proposal: one trial on the incumbent and one on the
 * control source for each test case of a test, development and held-out alike, in the test's weakest cell of the
 * lint harness: the harness that the campaign starts in when it evaluates the test, and otherwise the first harness by
 * name that does. The trials run through the lint harness's own port, and that harness's evaluator version reads their
 * evidence. What the trials show about a test is in {@link LintResult#findings}.
 * <p>
 * Lint trials are targeted, as the guard pilot's trials are: they enter no count, record no campaign event and spend no
 * allowance. Their nested results go to the held-out results folder. A trial keeps its project copies until
 * {@link #release(LintResult)}, so that a later lint decides it again on its record, without a session, when nothing
 * that shapes its session changed.
 * <p>
 * A session that ends without an outcome is an infrastructure attempt, and its logical trial runs again with the same
 * test case on the same source. After {@value Campaign#INFRASTRUCTURE_FAILURE_LIMIT} infrastructure failures of one
 * logical trial, lint pauses: it starts no further session, and later runs start none until
 * {@link #retryPaused(Map)} grants another allowance. A trial interrupted by a host crash resumes in its original
 * session when the broker can continue its completed prefix. Lint that runs in a {@link PilotSlice} stops admitting
 * trials as the guard pilot does and stays unfinished, so that the next command continues it.
 */
public final class LintTrials
{
	/**
	 * Why lint that was kept before every trial ended stopped, as a later reader sees it if the process that ran lint
	 * ended without finishing it.
	 */
	private static final String UNFINISHED = "The process that ran lint ended before every lint trial did";
	/**
	 * What the trials belong to in messages.
	 */
	private static final String NOUN = "lint";
	private final SessionPort sessions;
	private final Map<Harness, SessionPort> harnesses;
	private final WorkspacePort workspace;
	private final AssertionEvaluatorTierResolution ownerEvaluator;
	private final Path target;
	private final GuardPilot.DirectoryRemoval directoryRemoval;
	private final EvaluatorProtocol evaluator;
	private final VerdictRecords verdicts;
	private final JsonMapper json;
	private final int ceiling;

	/**
	 * Creates the runner.
	 *
	 * @param sessions   starts evaluators, and the trials of a harness without its own port
	 * @param ownerEvaluator the owner's xhigh-tier evaluator, the reference evaluator that decides every lint trial
	 * @param harnesses starts the trials of each harness that has its own port
	 * @param workspace  stages the sources
	 * @param target     the normalized project-relative path of the target prompt file
	 * @param evaluator      builds evaluator requests and reads their verdicts
	 * @param verdicts   the campaign's verdict records, which lint trials take and write as any trial does
	 * @param json       the JSON mapper that edits a dependent hook registration
	 * @param ceiling    the most sessions that run at a time
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code target} is absolute or not normalized, or {@code ceiling} is not
	 *                                  positive
	 */
	public LintTrials(SessionPort sessions, AssertionEvaluatorTierResolution ownerEvaluator,
		Map<Harness, SessionPort> harnesses, WorkspacePort workspace, Path target, EvaluatorProtocol evaluator,
		VerdictRecords verdicts, JsonMapper json, int ceiling)
	{
		requireThat(sessions, "sessions").isNotNull();
		requireThat(ownerEvaluator, "ownerEvaluator").isNotNull();
		requireThat(harnesses, "harnesses").isNotNull();
		requireThat(workspace, "workspace").isNotNull();
		FileInventory.requireInventoryPath(target, "target");
		requireThat(PortablePaths.isRooted(target), "target.isRooted()").isFalse();
		requireThat(evaluator, "evaluator").isNotNull();
		requireThat(verdicts, "verdicts").isNotNull();
		requireThat(json, "json").isNotNull();
		requireThat(ceiling, "ceiling").isPositive();
		this.sessions = sessions;
		this.ownerEvaluator = ownerEvaluator;
		this.harnesses = Map.copyOf(harnesses);
		this.workspace = workspace;
		this.target = target;
		this.directoryRemoval = TemporaryDirectories::deleteRecursively;
		this.evaluator = evaluator;
		this.verdicts = verdicts;
		this.json = json;
		this.ceiling = ceiling;
	}

	/**
	 * Runs the lint trials of prompt tests that an earlier lint did not end, and decides again the ones that it did.
	 * <p>
	 * An earlier trial is decided again on its record, without a session, when its project copies remain and nothing
	 * that shapes its session changed: the source that it ran on and the files of it that its project holds, the cell
	 * and its profile, the test case with its turns, values and workspace files, the trial plugins and the harness's
	 * session environment. The built-in tools then run again on the record, an evaluated assertion whose evaluating is
	 * unchanged keeps its verdict, and an evaluator decides only the other evaluated assertions. Any other trial runs a
	 * session. An earlier trial that no trial is decided on again has its project copies deleted, and an earlier
	 * launch that no trial resumes is discarded.
	 * <p>
	 * A test whose cell is unknown, or that no harness evaluates, has no lint trials. Lint that paused keeps its earlier
	 * results and starts no session until {@link #retryPaused(Map)}.
	 *
	 * @param contract   the proposed contract
	 * @param sources    what the trials run on
	 * @param tests      the tests to lint, with the test cases that a new held-out set added to each, which get no
	 *                   lint trial
	 * @param stored     the lint trials previously stored for the campaign, by test
	 * @param checkpoint keeps the lint trials before a new trial launches, after each observer decision and when a
	 *                   trial ends. A test with trials left to run at that point has a stop reason that says so.
	 * @param slice      the time bound, or {@code null} if lint runs until every trial ends or lint stops
	 * @return the lint trials by test, in contract order: those of {@code tests}, and the stored ones of the contract's
	 *   other tests
	 * @throws NullPointerException     if any of the arguments other than {@code slice} are null
	 * @throws IllegalArgumentException if {@code tests} names a test that the contract does not have, or
	 *                                  {@code sources} hold no trial plugins of a harness that lints a test
	 * @throws IOException              if a source or its copies of the trial plugins cannot be staged, an earlier
	 *                                  launch cannot be discarded, earlier project copies cannot be deleted or the
	 *                                  checkpoint fails. A failure while trials run starts no further session and
	 *                                  interrupts the running ones.
	 * @throws InterruptedException     if the thread is interrupted while it waits for a session. Every running
	 *                                  session is interrupted too.
	 */
	public Map<String, LintResult> run(Contract contract, LintSources sources, Map<String, Set<TestCase>> tests,
		Map<String, LintResult> stored, LintCheckpoint checkpoint, PilotSlice slice)
		throws IOException, InterruptedException
	{
		requireThat(contract, "contract").isNotNull();
		requireThat(sources, "sources").isNotNull();
		requireThat(tests, "tests").isNotNull();
		requireThat(stored, "stored").isNotNull();
		requireThat(checkpoint, "checkpoint").isNotNull();
		for (String testId : tests.keySet())
		{
			if (contract.findTest(testId).isEmpty())
				throw new IllegalArgumentException("The contract has no prompt test " + testId);
		}

		// The staged sources hold the target prompt file, which the trials run on
		Set<Path> roots = new HashSet<>(sources.selection().roots());
		roots.add(target);
		SourceSelection selection = new SourceSelection(roots, sources.selection().names(),
			sources.selection().patterns(), sources.selection().copies());
		Set<Path> excluded = new HashSet<>(sources.excluded());
		excluded.remove(target);
		Map<LintRole, Sha256> identities = Map.of(
			LintRole.INCUMBENT, sourceIdentity(sources.incumbent(), excluded, selection),
			LintRole.CONTROL, sourceIdentity(sources.control(), excluded, selection));
		Map<Harness, LintHarness> harnesses = new EnumMap<>(Harness.class);

		Map<String, LintResult> places = new LinkedHashMap<>();
		List<LintBatch> batches = new ArrayList<>();
		Obsolete obsolete = new Obsolete();
		Set<String> inContract = new HashSet<>();
		for (PromptTest test : contract.tests())
		{
			String id = test.id();
			inContract.add(id);
			LintResult earlier = stored.get(id);
			if (!tests.containsKey(id))
			{
				if (earlier != null)
					places.put(id, earlier);
				continue;
			}
			Optional<Harness> harness = lintHarness(contract, sources.starting(), id);
			Optional<Cell> cell = Optional.empty();
			LintHarness conditions = null;
			if (harness.isPresent())
			{
				conditions = harnesses.computeIfAbsent(harness.get(), key -> lintHarness(contract, sources, key,
					identities));
				cell = GuardPilot.pilotCell(conditions.profiles(), id);
			}
			if (cell.isEmpty())
			{
				obsolete.addAll(earlier);
				continue;
			}
			batches.add(prepare(contract, test, tests.get(id), cell.get(), conditions, earlier, obsolete));
			// Reserves the test's place in contract order
			places.put(id, null);
		}
		for (LintResult earlier : stored.values())
		{
			if (!inContract.contains(earlier.testId()))
				obsolete.addAll(earlier);
		}

		if (batches.stream().anyMatch(LintBatch::isPaused))
		{
			// Until the user chooses, lint keeps what it has and starts nothing
			for (LintBatch batch : batches)
				places.put(batch.key(), batch.whilePaused(stored.get(batch.key())));
			return places;
		}
		obsolete.settle();
		if (!batches.isEmpty())
		{
			Map<Harness, Map<LintRole, TrialSource>> staged = new EnumMap<>(Harness.class);
			for (LintBatch batch : batches)
			{
				LintHarness conditions = batch.conditions;
				Map<LintRole, TrialSource> harnessSources = staged.get(conditions.harness());
				if (harnessSources == null)
				{
					harnessSources = new EnumMap<>(LintRole.class);
					harnessSources.put(LintRole.INCUMBENT, stage(contract, sources.incumbent(), false, excluded,
						selection, conditions.cellHarness(), conditions.plugins()));
					harnessSources.put(LintRole.CONTROL, stage(contract, sources.control(), true, excluded, selection,
						conditions.cellHarness(), conditions.plugins()));
					staged.put(conditions.harness(), harnessSources);
				}
				batch.stagedOn(harnessSources);
			}
			Map<String, LintResult> reserved = places;
			new TrialRun(sessions, ownerEvaluator, target, evaluator, verdicts, directoryRemoval, ceiling, NOUN, contract,
				batches, () -> checkpoint.save(snapshot(reserved, batches)), slice).run();
		}
		for (LintBatch batch : batches)
			places.put(batch.key(), batch.result());
		return places;
	}

	/**
	 * Returns the harness that a test's lint trials run in: the harness that the campaign starts in when it evaluates
	 * the test, and otherwise the first harness by name that does.
	 *
	 * @param contract the proposed contract
	 * @param starting the harness that the campaign starts in
	 * @param testId   the test
	 * @return the harness; {@code starting} if the contract assigns no cells to harnesses; empty if no harness
	 *   evaluates the test
	 */
	public static Optional<Harness> lintHarness(Contract contract, Harness starting, String testId)
	{
		Map<Harness, TrialProfiles> byHarness = contract.profiles().byHarness();
		if (byHarness.isEmpty())
			return Optional.of(starting);
		List<Harness> candidates = new ArrayList<>();
		candidates.add(starting);
		byHarness.keySet().stream().filter(harness -> harness != starting).
			sorted(Comparator.comparing(EnumNames::lowerCase)).forEach(candidates::add);
		for (Harness harness : candidates)
		{
			TrialProfiles profiles = byHarness.get(harness);
			if (profiles != null && !profiles.cellsOf(testId).isEmpty())
				return Optional.of(harness);
		}
		return Optional.empty();
	}

	/**
	 * Returns what shapes the sessions of the lint trials that run in a harness.
	 *
	 * @param contract   the proposed contract
	 * @param sources    what the trials run on
	 * @param harness    the harness
	 * @param identities the identity of each staged source, by role
	 * @return the harness's conditions
	 * @throws IllegalArgumentException if {@code sources} hold no trial plugins of {@code harness}
	 */
	private LintHarness lintHarness(Contract contract, LintSources sources, Harness harness,
		Map<LintRole, Sha256> identities)
	{
		List<TrialPlugin> plugins = sources.plugins().get(harness);
		if (plugins == null)
		{
			throw new IllegalArgumentException("The sources hold no trial plugins of " + EnumNames.lowerCase(harness) +
				", which lints a test");
		}
		TrialProfiles profiles = contract.profiles();
		Harness cellHarness = null;
		if (!contract.profiles().byHarness().isEmpty())
		{
			profiles = contract.profiles().byHarness().get(harness);
			cellHarness = harness;
		}
		SessionPort trialSessions = trialSessions(harness);
		Conditions conditions = new Conditions(identities, Map.of(
			LintRole.INCUMBENT, pluginsIdentity(contract, cellHarness, plugins, LintRole.INCUMBENT),
			LintRole.CONTROL, pluginsIdentity(contract, cellHarness, plugins, LintRole.CONTROL)),
			EnumNames.lowerCase(harness) + " session environment version " + trialSessions.sessionEnvironmentVersion());
		return new LintHarness(harness, cellHarness, profiles, plugins, trialSessions, conditions);
	}

	/**
	 * Returns the port that starts the trials of a harness.
	 *
	 * @param harness the harness
	 * @return the harness's own port, or the port that starts evaluators if the harness has none
	 */
	private SessionPort trialSessions(Harness harness)
	{
		return harnesses.getOrDefault(harness, sessions);
	}

	/**
	 * Returns the identity of a staged source: its files, the files of it that the staged source holds and the paths
	 * that it leaves out.
	 *
	 * @param source    the source
	 * @param excluded  the project-relative paths that the staged source leaves out
	 * @param selection the files of the source that the staged source holds
	 * @return the identity
	 */
	private static Sha256 sourceIdentity(Overlay source, Set<Path> excluded, SourceSelection selection)
	{
		Set<String> paths = new TreeSet<>();
		for (Path path : excluded)
			paths.add(path.toString());
		String identity = source.snapshot().identity().hex() + "\nselection\n" + selection.describe() + "\nexcluded " +
			paths;
		return Sha256.of(identity.getBytes(UTF_8));
	}

	/**
	 * Returns the identity of the trial plugins that a trial installs: the plugins, and for a control trial the
	 * dependents that its copies of them leave out.
	 *
	 * @param contract  the proposed contract
	 * @param harness the harness that the cells belong to, or {@code null} if the contract assigns none
	 * @param plugins   the trial plugins, in installation order
	 * @param role      what the trial runs on
	 * @return the identity
	 */
	private static String pluginsIdentity(Contract contract, Harness harness, List<TrialPlugin> plugins,
		LintRole role)
	{
		StringBuilder identity = new StringBuilder("trial plugins ").
			append(new TreeMap<>(MeasurementIdentity.ofPlugins(plugins, Map.of()).values()));
		if (role == LintRole.CONTROL)
		{
			for (TrialPlugin plugin : plugins)
			{
				identity.append("\nremoved from ").append(plugin.name()).append(' ').
					append(contract.pluginRemovals(plugin, harness));
			}
		}
		return identity.toString();
	}

	/**
	 * Prepares the lint trials of one test, keeping what an earlier lint left that still applies.
	 *
	 * @param contract      the proposed contract
	 * @param test          the prompt test
	 * @param added         the test cases that a new held-out set added to the test
	 * @param cell          the cell that the trials run in
	 * @param conditions    the harness that the trials run in, and what shapes their sessions besides their test
	 *                      cases
	 * @param earlier       the test's earlier lint trials, or {@code null} if it has none
	 * @param obsolete      receives the earlier trials and launches that no trial keeps
	 * @return the test's trials
	 */
	private LintBatch prepare(Contract contract, PromptTest test, Set<TestCase> added, Cell cell,
		LintHarness conditions, LintResult earlier, Obsolete obsolete)
	{
		List<TestCase> testCases = LintPlan.testCases(test, added);
		List<Sha256> plan = new ArrayList<>(LintPlan.trialCount(testCases.size()));
		for (int position = 0; position < LintPlan.trialCount(testCases.size()); ++position)
		{
			TestCase testCase = testCases.get(LintPlan.testCaseIndex(position));
			LintRole role = LintPlan.role(position);
			Conditions shaping = conditions.conditions();
			plan.add(LintKeys.reuseKey(shaping.sources().get(role), role, cell.id(), cell.profile(),
				test.expandTurns(testCase), testCase, TestWorkspace.of(test, testCase), shaping.plugins().get(role),
				test.timeLimit(), shaping.measurement()));
		}
		Map<Integer, PilotTrialRecovery> pending = new LinkedHashMap<>();
		Map<Integer, LintTrial> reused = new HashMap<>();
		if (earlier != null)
		{
			for (Map.Entry<Integer, PilotTrialRecovery> entry : earlier.pendingTrials().entrySet())
			{
				int position = entry.getKey();
				if (position < plan.size() && earlier.plan().get(position).equals(plan.get(position)))
					pending.put(position, entry.getValue());
				else
					obsolete.add(earlier.harness(), entry.getValue());
			}
			reused = reusable(earlier, plan, pending.keySet(), obsolete);
		}
		LintBatch batch = new LintBatch(test, cell, conditions, testCases, plan, reused, pending,
			contract.evaluator().withResolution(ownerEvaluator));
		if (earlier != null)
		{
			String pause = retainedPause(earlier, pending);
			if (pause != null)
				batch.stop(pause, true);
		}
		return batch;
	}

	/**
	 * Matches earlier trials to the positions that are decided again on their records.
	 *
	 * @param earlier  the test's earlier lint trials
	 * @param plan     the digest of everything that shapes each trial's session, by position
	 * @param resumed  the positions whose earlier launch the trial resumes
	 * @param obsolete receives the earlier trials that no position is decided on
	 * @return the earlier trial of each position that is decided on its record, by position
	 */
	private static Map<Integer, LintTrial> reusable(LintResult earlier, List<Sha256> plan, Set<Integer> resumed,
		Obsolete obsolete)
	{
		Map<Sha256, Deque<LintTrial>> byKey = new HashMap<>();
		for (LintTrial trial : earlier.trials())
		{
			// A re-score reads the trial's project copies, so a trial without them runs again
			if (Files.isDirectory(trial.session().effects()) && Files.isDirectory(trial.session().initialProject()))
				byKey.computeIfAbsent(trial.reuseKey(), _ -> new ArrayDeque<>()).add(trial);
			else
				obsolete.add(trial);
		}
		Map<Integer, LintTrial> reused = new HashMap<>();
		for (int position = 0; position < plan.size(); ++position)
		{
			Deque<LintTrial> candidates = byKey.get(plan.get(position));
			if (!resumed.contains(position) && candidates != null && !candidates.isEmpty())
				reused.put(position, candidates.removeFirst());
		}
		for (Deque<LintTrial> unused : byKey.values())
			unused.forEach(obsolete::add);
		return reused;
	}

	/**
	 * Recognizes a pause that an earlier lint left, including a checkpoint that precedes the pause's report.
	 *
	 * @param earlier the test's earlier lint trials
	 * @param pending the earlier recovery state that the trials keep, by position
	 * @return the pause reason, or {@code null} if the trials can continue
	 */
	private static String retainedPause(LintResult earlier, Map<Integer, PilotTrialRecovery> pending)
	{
		if (earlier.paused())
			return earlier.stopReason();
		return pending.entrySet().stream().filter(entry -> entry.getValue().isExhausted()).
			min(Map.Entry.comparingByKey()).map(entry -> exhaustionReason(earlier.testId(), entry.getKey(),
				entry.getValue().infrastructureAttempts())).orElse(null);
	}

	/**
	 * Describes a logical trial that spent its infrastructure allowance.
	 *
	 * @param testId   the prompt test
	 * @param position the trial's position
	 * @param attempts why its attempts ended
	 * @return why lint paused
	 */
	private static String exhaustionReason(String testId, int position, List<String> attempts)
	{
		return TrialRun.exhaustionReason("Lint trial " + (position + 1) + " of `" + testId + "`", attempts);
	}

	/**
	 * Stages a source with its copies of the trial plugins.
	 *
	 * @param contract  the proposed contract
	 * @param source    the source
	 * @param control   {@code true} if {@code source} is the control source
	 * @param excluded  the project-relative paths that the staged source leaves out
	 * @param selection the files of the source that the staged source holds
	 * @param harness the harness that the cells belong to, or {@code null} if the contract assigns none
	 * @param plugins   the trial plugins, in installation order
	 * @return the staged source
	 * @throws IOException if the source or its copies of the plugins cannot be staged
	 */
	private TrialSource stage(Contract contract, Overlay source, boolean control, Set<Path> excluded,
		SourceSelection selection, Harness harness, List<TrialPlugin> plugins) throws IOException
	{
		Path directory = workspace.stage(source, excluded, selection);
		StagedTarget.read(directory, source.snapshot(), target);
		return new TrialSource(directory, source.snapshot(), control, TrialPlugins.of(harness, plugins, contract,
			workspace, directory, control, json));
	}

	/**
	 * Returns the lint trials as they stand while they run.
	 *
	 * @param places  the lint trials by test in contract order, with {@code null} for the tests that run
	 * @param batches the tests that run
	 * @return the lint trials by test, in contract order
	 */
	private static Map<String, LintResult> snapshot(Map<String, LintResult> places, List<LintBatch> batches)
	{
		Map<String, LintResult> snapshot = new LinkedHashMap<>(places);
		for (LintBatch batch : batches)
			snapshot.put(batch.key(), batch.interim());
		return snapshot;
	}

	/**
	 * Returns why the lint trials paused.
	 *
	 * @param results the lint trials by test
	 * @return the reason, which names the logical trial whose attempts ended without an outcome; empty if no test's
	 *   trials paused
	 * @throws NullPointerException if {@code results} is null
	 */
	public static Optional<String> pauseReason(Map<String, LintResult> results)
	{
		requireThat(results, "results").isNotNull();
		for (LintResult result : results.values())
		{
			if (result.paused())
				return Optional.of(result.stopReason());
		}
		return Optional.empty();
	}

	/**
	 * Indicates whether the lint trials stopped because the slice that ran them ended: a later command continues them.
	 *
	 * @param results the lint trials by test
	 * @return {@code true} if a test's trials stopped because their slice ended before every trial did
	 * @throws NullPointerException if {@code results} is null
	 */
	public static boolean endedBySlice(Map<String, LintResult> results)
	{
		requireThat(results, "results").isNotNull();
		for (LintResult result : results.values())
		{
			if (TrialRun.SLICE_ENDED.equals(result.stopReason()))
				return true;
		}
		return false;
	}

	/**
	 * Grants another allowance to the trials that spent theirs, after the user chooses to retry. The caller keeps
	 * the returned results before it records the user's choice, so that either write can be interrupted without losing
	 * the choice or its effect.
	 *
	 * @param results the lint trials by test
	 * @return the results without the pause and the spent allowances, with every trial that ended kept
	 * @throws NullPointerException if {@code results} is null
	 */
	public static Map<String, LintResult> retryPaused(Map<String, LintResult> results)
	{
		requireThat(results, "results").isNotNull();
		Map<String, LintResult> reset = new LinkedHashMap<>(results);
		reset.replaceAll((_, result) ->
		{
			Map<Integer, PilotTrialRecovery> recovery = new LinkedHashMap<>(result.pendingTrials());
			boolean spent = recovery.values().removeIf(PilotTrialRecovery::isExhausted);
			if (!result.paused() && !spent)
				return result;
			return new LintResult(result.testId(), result.harness(), result.cellId(), result.evaluatorVersion(),
				result.plan(),
				result.trials(), UNFINISHED, false, recovery);
		});
		return reset;
	}

	/**
	 * Deletes the project copies of a test's lint trials, once nothing decides them again.
	 *
	 * @param result the test's lint trials
	 * @throws NullPointerException if {@code result} is null
	 * @throws IOException          if a copy cannot be deleted
	 */
	public void release(LintResult result) throws IOException
	{
		requireThat(result, "result").isNotNull();
		for (LintTrial trial : result.trials())
			release(trial.session());
	}

	/**
	 * Deletes the project copies of a trial's session.
	 *
	 * @param session the record of the session
	 * @throws IOException if a copy cannot be deleted
	 */
	private void release(SessionResult.Completed session) throws IOException
	{
		directoryRemoval.remove(session.effects());
		directoryRemoval.remove(session.initialProject());
	}

	/**
	 * What shapes every lint trial's session besides its role, cell and test case.
	 *
	 * @param sources     the identity of each staged source, by role
	 * @param plugins     the identity of the trial plugins that each role's trials install, by role
	 * @param measurement the harness and its session environment
	 */
	private record Conditions(Map<LintRole, Sha256> sources, Map<LintRole, String> plugins, String measurement)
	{
	}

	/**
	 * The harness that lint trials run in, and what shapes their sessions there.
	 *
	 * @param harness       the harness
	 * @param cellHarness   the harness that the cells belong to, or {@code null} if the contract assigns none
	 * @param profiles      the trial profiles of the harness's cells
	 * @param plugins       the harness's trial plugins, in installation order
	 * @param trialSessions the port that starts the trials
	 * @param conditions    what shapes the trials' sessions besides their role, cell and test case
	 */
	private record LintHarness(Harness harness, Harness cellHarness, TrialProfiles profiles, List<TrialPlugin> plugins,
		SessionPort trialSessions, Conditions conditions)
	{
	}

	/**
	 * The earlier trials and launches that no lint trial keeps.
	 */
	private final class Obsolete
	{
		private final List<SessionResult.Completed> sessions = new ArrayList<>();
		/**
		 * The launches, by the harness that started them.
		 */
		private final Map<Harness, List<UUID>> launches = new EnumMap<>(Harness.class);

		/**
		 * Adds every trial and launch of an earlier lint of a test.
		 *
		 * @param earlier the earlier lint, or {@code null} if there is none
		 */
		void addAll(LintResult earlier)
		{
			if (earlier == null)
				return;
			earlier.trials().forEach(this::add);
			for (PilotTrialRecovery recovery : earlier.pendingTrials().values())
				add(earlier.harness(), recovery);
		}

		/**
		 * Adds an earlier trial.
		 *
		 * @param trial the trial
		 */
		void add(LintTrial trial)
		{
			sessions.add(trial.session());
		}

		/**
		 * Adds the launch of an earlier trial that had not ended.
		 *
		 * @param harness  the harness that started the launch
		 * @param recovery the trial's recovery state
		 */
		void add(Harness harness, PilotTrialRecovery recovery)
		{
			recovery.requestId().ifPresent(launch -> launches.computeIfAbsent(harness, _ -> new ArrayList<>()).
				add(launch));
		}

		/**
		 * Discards the launches, each through the port of the harness that started it, and deletes the trials'
		 * project copies.
		 *
		 * @throws IOException if a launch cannot be discarded or a copy cannot be deleted
		 */
		void settle() throws IOException
		{
			for (Map.Entry<Harness, List<UUID>> entry : launches.entrySet())
			{
				SessionPort trialSessions = trialSessions(entry.getKey());
				for (UUID launch : entry.getValue())
					TrialRun.discard(trialSessions, TrialRun.observe(trialSessions, launch, NOUN), NOUN);
			}
			for (SessionResult.Completed session : sessions)
				release(session);
		}
	}

	/**
	 * The lint trials of one prompt test while they run. The run's thread owns all state except the synchronized
	 * trials and recovery state, which the turn observers also access.
	 */
	private static final class LintBatch extends TrialBatch
	{
		/**
		 * The test cases that the trials run, by index.
		 */
		private final List<TestCase> testCases;
		private final List<Sha256> plan;
		/**
		 * The earlier trial of each position that is decided again on its record, by position.
		 */
		private final Map<Integer, LintTrial> reused;
		/**
		 * The harness that the trials run in, and what shapes their sessions there.
		 */
		private final LintHarness conditions;
		private final Harness harness;
		/**
		 * The evaluator version of the harness that the trials run in, which reads their evidence.
		 */
		private final int evaluatorVersion;
		private final AssertionEvaluatorProfile evaluatorProfile;
		/**
		 * The trial of each position that ended; {@code null} for a trial that did not.
		 */
		private final LintTrial[] trials;
		/**
		 * The staged source of each role, empty before the sources are staged.
		 */
		private final Map<LintRole, TrialSource> sources = new EnumMap<>(LintRole.class);

		/**
		 * Creates the trials of a test.
		 *
		 * @param test          the prompt test
		 * @param cell          the cell that the trials run in
		 * @param conditions    the harness that the trials run in, and what shapes their sessions there
		 * @param testCases     the test cases that the trials run, by index
		 * @param plan          the digest of everything that shapes each trial's session, by position
		 * @param reused        the earlier trial of each position that is decided again on its record
		 * @param undecided     the earlier recovery state that the trials keep, by position
		 * @param evaluatorProfile  the evaluator under the owner's xhigh-tier model and effort
		 */
		LintBatch(PromptTest test, Cell cell, LintHarness conditions, List<TestCase> testCases, List<Sha256> plan,
			Map<Integer, LintTrial> reused, Map<Integer, PilotTrialRecovery> undecided,
				AssertionEvaluatorProfile evaluatorProfile)
		{
			// A reused trial is decided again, so no trial counts as ended before the run
			super(test, cell, conditions.trialSessions(), plan.size(), NOUN, 0, undecided);
			this.testCases = List.copyOf(testCases);
			this.plan = List.copyOf(plan);
			this.reused = Map.copyOf(reused);
			this.conditions = conditions;
			this.harness = conditions.harness();
			this.evaluatorVersion = conditions.trialSessions().evaluatorVersion();
			this.evaluatorProfile = evaluatorProfile;
			this.trials = new LintTrial[plan.size()];
		}

		@Override
		public String key()
		{
			return test().id();
		}

		/**
		 * Returns the test case of each trial: the test case of its index, as a targeted trial in the stream of the
		 * test case's part.
		 *
		 * @param contract the proposed contract
		 * @return the test cases, by position
		 */
		@Override
		public List<DrawnTestCase> testCases(Contract contract)
		{
			List<DrawnTestCase> drawn = new ArrayList<>(trialCount());
			for (int position = 0; position < trialCount(); ++position)
			{
				TestCase testCase = testCases.get(LintPlan.testCaseIndex(position));
				DrawStream.Kind stream = DrawStream.Kind.DEVELOPMENT;
				if (contract.split().partOf(test(), testCase) == Part.HELD_OUT)
					stream = DrawStream.Kind.FORMAL;
				drawn.add(new DrawnTestCase(cell().id(), test().id(), testCase, test().expandTurns(testCase),
					test().expectedBehaviour(), Generator.IDENTITY, stream, position, true));
			}
			return drawn;
		}

		/**
		 * Sets the staged sources that the trials run on.
		 *
		 * @param staged the staged source of each role
		 */
		void stagedOn(Map<LintRole, TrialSource> staged)
		{
			sources.putAll(staged);
		}

		@Override
		public TrialSource source(int position)
		{
			return sources.get(LintPlan.role(position));
		}

		@Override
		public Part part()
		{
			return Part.HELD_OUT;
		}

		@Override
		public String trialName(int position)
		{
			return "lint trial " + (position + 1) + " of test " + test().id();
		}

		@Override
		public String exhaustionReason(int position, List<String> attempts)
		{
			return LintTrials.exhaustionReason(test().id(), position, attempts);
		}

		@Override
		public boolean deletesPassingProjects()
		{
			// A later lint decides a passing trial again on its project copies
			return false;
		}

		@Override
		public Optional<SessionResult.Completed> reusable(int position)
		{
			return Optional.ofNullable(reused.get(position)).map(LintTrial::session);
		}

		@Override
		public Map<String, VerdictRecord> keptVerdicts(int position, DrawnTestCase testCase,
			SessionResult.Completed trial, List<EvaluatedAssertion> assertions)
		{
			LintTrial earlier = reused.get(position);
			// A trial whose earlier record could not be read ran a new session, which no earlier verdict decided
			if (earlier == null || !earlier.session().equals(trial))
				return Map.of();
			Map<String, VerdictRecord> kept = new LinkedHashMap<>();
			for (EvaluatedAssertion assertion : assertions)
			{
				String id = assertion.assertion().id();
				VerdictRecord verdict = earlier.verdicts().get(id);
				if (verdict != null && evaluating(testCase, assertion).equals(earlier.evaluating().get(id)))
					kept.put(id, verdict);
			}
			return kept;
		}

		/**
		 * Returns the digest of what decides an evaluated assertion's verdict on a trial.
		 *
		 * @param testCase  the trial's test case
		 * @param assertion the evaluated assertion
		 * @return the digest
		 */
		private Sha256 evaluating(DrawnTestCase testCase, EvaluatedAssertion assertion)
		{
			return LintKeys.evaluating(evaluatorVersion, evaluatorProfile, testCase, assertion);
		}

		@Override
		public boolean isDecided(int position)
		{
			synchronized (stateLock)
			{
				return trials[position] != null;
			}
		}

		@Override
		protected void record(TrialDecision decision, List<String> infrastructureAttempts)
		{
			int position = decision.position();
			Map<String, VerdictRecord> decidedVerdicts = new LinkedHashMap<>();
			Map<String, Sha256> evaluating = new LinkedHashMap<>();
			for (EvaluatedAssertion assertion : decision.evaluated())
			{
				String id = assertion.assertion().id();
				VerdictRecord verdict = decision.verdicts().get(id);
				if (verdict != null)
				{
					decidedVerdicts.put(id, verdict);
					evaluating.put(id, evaluating(decision.testCase(), assertion));
				}
			}
			trials[position] = new LintTrial(position, LintPlan.role(position), decision.testCase().testCase(),
				plan.get(position), decision.trial(), decision.assertions(), decidedVerdicts, evaluating, decision.record(),
				Optional.empty(), attempts(position, decision.trial(), infrastructureAttempts));
		}

		@Override
		protected void recordFailure(int position, SessionResult.Completed trial, String reason,
			List<String> infrastructureAttempts)
		{
			LintFinding failure = new LintFinding(LintFinding.Kind.UNDECIDABLE_TOOL, "", List.of(position), reason);
			trials[position] = new LintTrial(position, LintPlan.role(position),
				testCases.get(LintPlan.testCaseIndex(position)), plan.get(position), trial, Map.of(), Map.of(), Map.of(),
				reason, Optional.of(failure), attempts(position, trial, infrastructureAttempts));
		}

		/**
		 * Returns why a trial's attempts ended without an outcome, including those of the earlier lint whose record
		 * the trial was decided on again.
		 *
		 * @param position               the trial's position
		 * @param trial                  the record of the session that decided the trial
		 * @param infrastructureAttempts why the trial's attempts in this run ended without an outcome
		 * @return the attempts
		 */
		private List<String> attempts(int position, SessionResult.Completed trial, List<String> infrastructureAttempts)
		{
			LintTrial earlier = reused.get(position);
			if (earlier == null || !earlier.session().equals(trial))
				return infrastructureAttempts;
			List<String> attempts = new ArrayList<>(earlier.infrastructureAttempts());
			attempts.addAll(infrastructureAttempts);
			return attempts;
		}

		/**
		 * Returns the trials' result.
		 *
		 * @return the result
		 */
		LintResult result()
		{
			return result(stopReason(), isPaused());
		}

		/**
		 * Returns the trials' result as it stands while they run: a test with trials left to run says that it did not
		 * finish, so that a later run keeps the trials that ended and runs the others.
		 *
		 * @return the result
		 */
		LintResult interim()
		{
			synchronized (stateLock)
			{
				if (isFinished())
					return result(null, false);
				return result(UNFINISHED, false);
			}
		}

		/**
		 * Returns the test's result while lint stays paused: the earlier result, paused if this test's trials paused.
		 *
		 * @param earlier the test's earlier lint trials, or {@code null} if it has none
		 * @return the result
		 */
		LintResult whilePaused(LintResult earlier)
		{
			if (earlier == null)
				return result(UNFINISHED, false);
			if (!isPaused())
				return earlier;
			return new LintResult(earlier.testId(), earlier.harness(), earlier.cellId(), earlier.evaluatorVersion(),
				earlier.plan(),
				earlier.trials(), stopReason(), true, earlier.pendingTrials());
		}

		/**
		 * Returns the trials' result with a reason why they stopped.
		 *
		 * @param reason why the trials stopped before every trial ended, or {@code null}
		 * @param pause  {@code true} if the trials paused for the user's choice
		 * @return the result
		 */
		private LintResult result(String reason, boolean pause)
		{
			synchronized (stateLock)
			{
				List<LintTrial> ended = new ArrayList<>();
				for (LintTrial trial : trials)
				{
					if (trial != null)
						ended.add(trial);
				}
				return new LintResult(test().id(), harness, cell().id(), evaluatorVersion, plan, ended, reason, pause,
					pendingTrials());
			}
		}
	}
}
