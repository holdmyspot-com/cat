package com.holdmyspot.cat.common.optimizer.execution;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.common.PortablePaths;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.optimizer.campaign.Campaign;
import com.holdmyspot.cat.common.optimizer.campaign.CellTier;
import com.holdmyspot.cat.common.optimizer.campaign.Harness;
import com.holdmyspot.cat.common.optimizer.campaign.MeasurementIdentity;
import com.holdmyspot.cat.common.optimizer.contract.AssertionEvaluatorTierResolution;
import com.holdmyspot.cat.common.optimizer.contract.Cell;
import com.holdmyspot.cat.common.optimizer.contract.PromptCertificationScope;
import com.holdmyspot.cat.common.optimizer.contract.Contract;
import com.holdmyspot.cat.common.optimizer.contract.DrawStream;
import com.holdmyspot.cat.common.optimizer.contract.DrawnTestCase;
import com.holdmyspot.cat.common.optimizer.contract.Generator;
import com.holdmyspot.cat.common.optimizer.contract.EvaluatedAssertion;
import com.holdmyspot.cat.common.optimizer.contract.Part;
import com.holdmyspot.cat.common.optimizer.contract.ProposalSchema;
import com.holdmyspot.cat.common.optimizer.contract.PromptTest;
import com.holdmyspot.cat.common.optimizer.contract.TestCase;
import com.holdmyspot.cat.common.optimizer.contract.TrialPlugin;
import com.holdmyspot.cat.common.optimizer.contract.TrialProfiles;
import com.holdmyspot.cat.common.optimizer.inventory.FileInventory;
import com.holdmyspot.cat.common.optimizer.inventory.Overlay;
import com.holdmyspot.cat.common.optimizer.inventory.Sha256;
import com.holdmyspot.cat.common.optimizer.port.SessionPort;
import com.holdmyspot.cat.common.optimizer.port.SourceSelection;
import com.holdmyspot.cat.common.optimizer.port.SessionResult;
import com.holdmyspot.cat.common.optimizer.port.WorkspacePort;
import com.holdmyspot.cat.common.optimizer.report.EnumNames;
import com.holdmyspot.cat.common.runner.TrialPluginInput;
import com.holdmyspot.cat.common.secrets.GuardPilotSecrets;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.random.RandomGenerator;

import tools.jackson.databind.json.JsonMapper;

/**
 * Runs the guard pilot of a proposed contract before CAT presents it: at least {@value #TRIALS} control trials of each
 * prompt test in each applicable harness's weakest cell, and at least {@value #TRIALS_PER_CLASS} of each boundary
 * class of the test, on development test cases only, decided by the proposed built-in tools and evaluator. The results
 * show how often the agent already passes each assertion without the target prompts, so that the user can see a guard
 * that the agent fails even before any prompt is optimized.
 * <p>
 * Pilot trials are targeted: they enter no count, record no campaign event and spend no allowance.
 * <p>
 * A session that ends without an outcome is an infrastructure attempt, and its logical trial runs again with the same
 * test case. After {@value Campaign#INFRASTRUCTURE_FAILURE_LIMIT} infrastructure failures of one logical trial, the
 * pilot pauses: it starts no further session, and its result says that the user must choose to retry or to stop. A
 * pilot that runs again keeps the trials that it decided.
 * A trial interrupted by a host crash resumes in its original session when the broker can continue its completed
 * prefix. An attempt whose prefix cannot be continued is counted only after the broker settles its original launch.
 * <p>
 * A pilot that runs in a {@link PilotSlice} stops admitting trials as the driver does, cancels the sessions that still
 * run when the grace period ends, and stays unfinished, so that the next command continues it. A cancelled session is
 * not an infrastructure attempt: its trial runs again as the same logical trial with the same test case.
 */
public final class GuardPilot
{
	static
	{
		GuardPilotSecrets.setGuardPilotAccess(GuardPilot::new);
	}

	/**
	 * The least number of control trials of each prompt test.
	 */
	public static final int TRIALS = 20;
	/**
	 * The least number of control trials of each boundary class of a prompt test. A test with more than
	 * {@code TRIALS / TRIALS_PER_CLASS} classes runs more than {@value #TRIALS} trials.
	 */
	public static final int TRIALS_PER_CLASS = 2;
	/**
	 * Removes one of a passing pilot trial's project directories.
	 */
	@FunctionalInterface
	public interface DirectoryRemoval
	{
		/**
		 * Deletes a project directory.
		 *
		 * @param directory the project directory
		 * @throws IOException if the directory cannot be deleted
		 */
		void remove(Path directory) throws IOException;
	}

	/**
	 * Why a pilot that was kept before it ran every trial stopped, as a later reader sees it if the process that ran
	 * the pilot ended without finishing it.
	 */
	private static final String UNFINISHED = "The process that ran the pilot ended before every trial did";
	private final SessionPort sessions;
	/**
	 * The model and effort that the owner's xhigh-tier evaluator resolves to now, which is the reference evaluator of
	 * the pilot's trials.
	 */
	private final AssertionEvaluatorTierResolution ownerEvaluator;
	private final Map<Harness, SessionPort> harnesses;
	/**
	 * The evaluator of each harness whose pilot trials its own xhigh-tier evaluator decides.
	 */
	private final Map<Harness, PilotEvaluator> harnessEvaluators;
	private final WorkspacePort workspace;
	private final Path target;
	private final DirectoryRemoval directoryRemoval;
	private final EvaluatorProtocol evaluator;
	private final VerdictRecords verdicts;
	private final ProposalSchema schema;
	private final JsonMapper json;
	private final int ceiling;
	/**
	 * The consistency checks of the assertions that the certified non-xhigh tiers evaluate.
	 */
	private final PilotChecks checks;
	/**
	 * Audits the pilot trials whose assertions the checks evaluated.
	 */
	private final PilotAudits audits;

	/**
	 * Creates a guard pilot.
	 *
	 * @param sessions starts the trial and evaluator sessions
	 * @param ownerEvaluator the owner's xhigh-tier evaluator, the reference evaluator that decides the trials of every
	 *   harness that has no evaluator of its own
	 * @param workspace stages the control source that the trials work in
	 * @param target the normalized relative path of the target prompt
	 * @param evaluator writes the evaluator requests and reads their verdicts
	 * @param verdicts the campaign's stored verdicts, which the pilot's trials take and write as any trial does
	 * @param schema writes the definition of each prompt test, whose identity decides whether a stored pilot still
	 *   applies
	 * @param json reads and writes the hook configurations from which control trials remove the target's dependents
	 * @param ceiling the maximum number of sessions that run at the same time
	 * @throws NullPointerException     if any required argument is null
	 * @throws IllegalArgumentException if {@code target} is absolute or {@code ceiling} is not positive
	 */
	public GuardPilot(SessionPort sessions, AssertionEvaluatorTierResolution ownerEvaluator, WorkspacePort workspace,
		Path target, EvaluatorProtocol evaluator, VerdictRecords verdicts, ProposalSchema schema, JsonMapper json,
		int ceiling)
	{
		this(sessions, ownerEvaluator, workspace, target, evaluator, verdicts, schema, json, ceiling,
			TemporaryDirectories::deleteRecursively);
	}

	/**
	 * Creates a guard pilot with an owner evaluator and harness-specific trial sessions.
	 *
	 * @param sessions starts the owner evaluator and settles broker launches for removed harnesses
	 * @param ownerEvaluator the owner's xhigh-tier evaluator, the reference evaluator that decides the trials of every
	 *   harness that has no evaluator of its own
	 * @param harnesses starts trial sessions for each selected harness
	 * @param workspace stages the control source that the trials work in
	 * @param target the normalized relative path of the target prompt
	 * @param evaluator writes the evaluator requests and reads their verdicts
	 * @param verdicts the campaign's stored verdicts, which the pilot's trials take and write as any trial does
	 * @param schema writes the definition of each prompt test
	 * @param json reads and writes the hook configurations from which control trials remove the target's dependents
	 * @param ceiling the maximum number of sessions that run at the same time
	 * @throws NullPointerException     if any argument or harness entry is null
	 * @throws IllegalArgumentException if {@code target} is absolute or {@code ceiling} is not positive
	 */
	public GuardPilot(SessionPort sessions, AssertionEvaluatorTierResolution ownerEvaluator,
		Map<Harness, SessionPort> harnesses, WorkspacePort workspace, Path target, EvaluatorProtocol evaluator,
		VerdictRecords verdicts, ProposalSchema schema, JsonMapper json, int ceiling)
	{
		this(sessions, ownerEvaluator, harnesses, Map.of(), workspace, target, evaluator, verdicts, schema, json,
			ceiling, TemporaryDirectories::deleteRecursively);
	}

	/**
	 * Creates a guard pilot in which each listed harness's own xhigh-tier evaluator decides that harness's trials.
	 *
	 * @param sessions starts the owner evaluator and settles broker launches for removed harnesses
	 * @param ownerEvaluator the owner's xhigh-tier evaluator, the reference evaluator that decides the trials of every
	 *   harness that has no evaluator of its own
	 * @param harnesses starts trial sessions for each selected harness
	 * @param evaluators the evaluator of each harness whose trials the owner's evaluator does not decide
	 * @param workspace stages the control source that the trials work in
	 * @param target the normalized relative path of the target prompt
	 * @param evaluator writes the evaluator requests and reads their verdicts
	 * @param verdicts the campaign's stored verdicts, which the pilot's trials take and write as any trial does
	 * @param schema writes the definition of each prompt test
	 * @param json reads and writes the hook configurations from which control trials remove the target's dependents
	 * @param ceiling the maximum number of sessions that run at the same time
	 * @throws NullPointerException     if any argument or map entry is null
	 * @throws IllegalArgumentException if {@code target} is absolute or {@code ceiling} is not positive
	 */
	public GuardPilot(SessionPort sessions, AssertionEvaluatorTierResolution ownerEvaluator,
		Map<Harness, SessionPort> harnesses, Map<Harness, PilotEvaluator> evaluators, WorkspacePort workspace,
		Path target, EvaluatorProtocol evaluator, VerdictRecords verdicts, ProposalSchema schema, JsonMapper json,
		int ceiling)
	{
		this(sessions, ownerEvaluator, harnesses, evaluators, workspace, target, evaluator, verdicts, schema, json,
			ceiling, TemporaryDirectories::deleteRecursively);
	}

	/**
	 * Creates a guard pilot with a supplied project-directory remover.
	 *
	 * @param sessions starts the trial and evaluator sessions
	 * @param ownerEvaluator the owner's xhigh-tier evaluator, the reference evaluator that decides the trials of every
	 *   harness that has no evaluator of its own
	 * @param workspace stages the control source that the trials work in
	 * @param target the normalized relative path of the target prompt
	 * @param evaluator writes the evaluator requests and reads their verdicts
	 * @param verdicts the campaign's stored verdicts, which the pilot's trials take and write as any trial does
	 * @param schema writes the definition of each prompt test, whose identity decides whether a stored pilot still
	 *   applies
	 * @param json reads and writes the hook configurations from which control trials remove the target's dependents
	 * @param ceiling the maximum number of sessions that run at the same time
	 * @param directoryRemoval deletes project directories of passing trials
	 * @throws NullPointerException if any required argument is null
	 * @throws IllegalArgumentException if {@code target} is absolute or {@code ceiling} is not positive
	 */
	private GuardPilot(SessionPort sessions, AssertionEvaluatorTierResolution ownerEvaluator, WorkspacePort workspace,
		Path target, EvaluatorProtocol evaluator, VerdictRecords verdicts, ProposalSchema schema, JsonMapper json,
		int ceiling, DirectoryRemoval directoryRemoval)
	{
		this(sessions, ownerEvaluator, Map.of(), Map.of(), workspace, target, evaluator, verdicts, schema, json,
			ceiling, directoryRemoval);
	}

	/**
	 * Creates a guard pilot with harness sessions and a supplied project-directory remover.
	 *
	 * @param sessions starts the owner evaluator and provides the default trial sessions
	 * @param ownerEvaluator the owner's xhigh-tier evaluator, the reference evaluator that decides the trials of every
	 *   harness that has no evaluator of its own
	 * @param harnesses starts trial sessions for the selected harnesses
	 * @param evaluators the evaluator of each harness whose trials the owner's evaluator does not decide
	 * @param workspace stages the control source that the trials work in
	 * @param target the normalized relative path of the target prompt
	 * @param evaluator writes the evaluator requests and reads their verdicts
	 * @param verdicts the campaign's stored verdicts, which the pilot's trials take and write as any trial does
	 * @param schema writes the definition of each prompt test
	 * @param json reads and writes the control hook configurations
	 * @param ceiling the maximum number of sessions that run at the same time
	 * @param directoryRemoval deletes project directories of passing trials
	 */
	private GuardPilot(SessionPort sessions, AssertionEvaluatorTierResolution ownerEvaluator,
		Map<Harness, SessionPort> harnesses, Map<Harness, PilotEvaluator> evaluators, WorkspacePort workspace,
		Path target, EvaluatorProtocol evaluator, VerdictRecords verdicts, ProposalSchema schema, JsonMapper json,
		int ceiling, DirectoryRemoval directoryRemoval)
	{
		this(sessions, ownerEvaluator, harnesses, evaluators, workspace, target, evaluator, verdicts, schema, json,
			ceiling, directoryRemoval, PilotChecks.none(), PilotAudits.none());
	}

	/**
	 * Creates a guard pilot with consistency checks.
	 *
	 * @param sessions starts the owner evaluator and provides the default trial sessions
	 * @param ownerEvaluator the owner's xhigh-tier evaluator, the reference evaluator that decides the trials of every
	 *   harness that has no evaluator of its own
	 * @param harnesses starts trial sessions for the selected harnesses
	 * @param evaluators the evaluator of each harness whose trials the owner's evaluator does not decide
	 * @param workspace stages the control source that the trials work in
	 * @param target the normalized relative path of the target prompt
	 * @param evaluator writes the evaluator requests and reads their verdicts
	 * @param verdicts the campaign's stored verdicts, which the pilot's trials take and write as any trial does
	 * @param schema writes the definition of each prompt test
	 * @param json reads and writes the control hook configurations
	 * @param ceiling the maximum number of sessions that run at the same time
	 * @param directoryRemoval deletes project directories of passing trials
	 * @param checks the consistency checks of the assertions that a certified non-xhigh tier evaluates
	 * @param audits audits the trials whose assertions the checks evaluated
	 */
	private GuardPilot(SessionPort sessions, AssertionEvaluatorTierResolution ownerEvaluator,
		Map<Harness, SessionPort> harnesses, Map<Harness, PilotEvaluator> evaluators, WorkspacePort workspace,
		Path target, EvaluatorProtocol evaluator, VerdictRecords verdicts, ProposalSchema schema, JsonMapper json,
		int ceiling, DirectoryRemoval directoryRemoval, PilotChecks checks, PilotAudits audits)
	{
		requireThat(checks, "checks").isNotNull();
		requireThat(audits, "audits").isNotNull();
		requireThat(sessions, "sessions").isNotNull();
		requireThat(ownerEvaluator, "ownerEvaluator").isNotNull();
		requireThat(workspace, "workspace").isNotNull();
		FileInventory.requireInventoryPath(target, "target");
		requireThat(PortablePaths.isRooted(target), "target.isRooted()").isFalse();
		requireThat(directoryRemoval, "directoryRemoval").isNotNull();
		requireThat(evaluator, "evaluator").isNotNull();
		requireThat(verdicts, "verdicts").isNotNull();
		requireThat(schema, "schema").isNotNull();
		requireThat(json, "json").isNotNull();
		requireThat(ceiling, "ceiling").isPositive();
		this.sessions = sessions;
		this.ownerEvaluator = ownerEvaluator;
		this.harnesses = Map.copyOf(harnesses);
		this.harnessEvaluators = Map.copyOf(evaluators);
		this.workspace = workspace;
		this.target = target;
		this.directoryRemoval = directoryRemoval;
		this.evaluator = evaluator;
		this.verdicts = verdicts;
		this.schema = schema;
		this.json = json;
		this.ceiling = ceiling;
		this.checks = checks;
		this.audits = audits;
	}

	/**
	 * Returns a pilot that also checks the verdicts of the assertions that a certified non-xhigh tier evaluates: that
	 * tier evaluates each freshly evaluated assertion of each trial twice with the assertion's tuned text. The checks
	 * decide no rate and no trial's verdict; they only record whether the tier's verdicts agree with each other and
	 * with the xhigh evaluator's.
	 *
	 * @param checks the checks
	 * @return the pilot
	 * @throws NullPointerException if {@code checks} is null
	 */
	public GuardPilot withChecks(PilotChecks checks)
	{
		return new GuardPilot(sessions, ownerEvaluator, harnesses, harnessEvaluators, workspace, target, evaluator,
			verdicts, schema, json, ceiling, directoryRemoval, checks, audits);
	}

	/**
	 * Returns a pilot that audits each trial whose assertions the checks evaluated. The pilot keeps the trial's project
	 * copies until the audit has returned, and deletes those of a passing trial after it.
	 *
	 * @param audits the audits
	 * @return the pilot
	 * @throws NullPointerException if {@code audits} is null
	 */
	public GuardPilot withAudits(PilotAudits audits)
	{
		return new GuardPilot(sessions, ownerEvaluator, harnesses, harnessEvaluators, workspace, target, evaluator,
			verdicts, schema, json, ceiling, directoryRemoval, checks, audits);
	}

	/**
	 * Returns the boundary classes of a prompt test's development test cases, which the pilot samples.
	 *
	 * @param contract the proposed contract
	 * @param test the prompt test
	 * @return the distinct classes in alphabetical order, without the empty class of untagged test cases
	 * @throws NullPointerException if any of the arguments are null
	 */
	public static List<String> boundaryClasses(Contract contract, PromptTest test)
	{
		requireThat(contract, "contract").isNotNull();
		requireThat(test, "test").isNotNull();
		Set<String> classes = new TreeSet<>();
		for (TestCase testCase : contract.split().testCases(test, Part.DEVELOPMENT))
		{
			if (!testCase.boundaryClass().isEmpty())
				classes.add(testCase.boundaryClass());
		}
		return List.copyOf(classes);
	}

	/**
	 * Returns how many trials the pilot of a prompt test draws: {@value #TRIALS}, or {@value #TRIALS_PER_CLASS} of
	 * each boundary class of its development test cases if that is more.
	 *
	 * @param contract the proposed contract
	 * @param test the prompt test
	 * @return the number of trials
	 * @throws NullPointerException if any of the arguments are null
	 */
	public static int trialCount(Contract contract, PromptTest test)
	{
		return Math.max(TRIALS, TRIALS_PER_CLASS * boundaryClasses(contract, test).size());
	}

	/**
	 * Returns a prompt test's pilot cell for a single-harness contract.
	 *
	 * @param contract the proposed contract
	 * @param testId the prompt test
	 * @return the cell, or empty if it depends on an unranked model family
	 * @throws NullPointerException if an argument is null
	 * @throws IllegalArgumentException if the test has no cell or the contract has multiple harnesses
	 */
	public static Optional<Cell> pilotCell(Contract contract, String testId)
	{
		requireThat(contract, "contract").isNotNull();
		TrialProfiles profiles = contract.profiles();
		if (profiles.byHarness().size() > 1)
			throw new IllegalArgumentException("Choose a harness before selecting a pilot cell");
		return pilotCell(profiles, testId);
	}

	/**
	 * Returns the cell that a prompt test's pilot runs in: the test's weakest cell when every model is allowed, since
	 * the prompt certification scope is known only at confirmation.
	 *
	 * @param profiles the trial profiles of one harness
	 * @param testId the prompt test
	 * @return the cell, or empty if it depends on a model whose family is unranked
	 * @throws NullPointerException if any of the arguments are null
	 * @throws IllegalArgumentException if the test has no cell
	 */
	public static Optional<Cell> pilotCell(TrialProfiles profiles, String testId)
	{
		requireThat(profiles, "profiles").isNotNull();
		return CellTier.weakestCell(profiles, PromptCertificationScope.WEAKEST_CELL, testId);
	}

	/**
	 * Returns the identity of a prompt test's definition: the test and the requirements that it checks, which the trials
	 * and the evaluator receive, the evaluator that decides its trials, and the dependents of the target that control
	 * trials remove.
	 *
	 * @param contract the proposed contract
	 * @param test     a prompt test of {@code contract}
	 * @return the identity, which changes whenever the scenario, the test cases, the assertions, a checked
	 *   requirement, the evaluator or a dependent changes
	 * @throws NullPointerException if any of the arguments are null
	 */
	public Sha256 definition(Contract contract, PromptTest test)
	{
		return definition(schema, contract, test, null);
	}

	/**
	 * Returns the identity of a prompt test's definition for the control trials of one harness, which is the identity
	 * that the pilot stores in the record of the test and harness.
	 *
	 * @param schema   writes the definition
	 * @param contract the contract
	 * @param test     a prompt test of {@code contract}
	 * @param harness  the harness of the pilot's cell, whose packaged dependents the definition keeps, or {@code null}
	 *                 to keep every dependent
	 * @return the identity, which changes whenever the scenario, the test cases, the assertions, a checked
	 *   requirement, the evaluator or a kept dependent changes
	 * @throws NullPointerException if {@code schema}, {@code contract} or {@code test} are null
	 */
	public static Sha256 definition(ProposalSchema schema, Contract contract, PromptTest test, Harness harness)
	{
		requireThat(schema, "schema").isNotNull();
		return Sha256.of(schema.toJson(contract, test, harness).getBytes(UTF_8));
	}

	/**
	 * Checks whether the stored controls of each harness ran under the proposed conditions, without starting any
	 * sessions. A result that recorded failed trials can still match its conditions.
	 *
	 * @param contract the proposal's contract
	 * @param plugins the prepared trial plugins of each harness, in installation order
	 * @param control the control overlay
	 * @param selection the files the control trials receive
	 * @param stored the previously presented pilot results
	 * @return whether each stored result matches its current conditions
	 * @throws NullPointerException if any of the arguments are null
	 */
	public boolean matchesStored(Contract contract, Map<Harness, List<TrialPlugin>> plugins, Overlay control,
		SourceSelection selection, Map<String, PilotResult> stored)
	{
		requireThat(plugins, "plugins").isNotEmpty();
		// The pilot of a shared contract is keyed by harness, so each stored result names its own
		boolean shared = plugins.size() > 1;
		Harness sole = plugins.keySet().iterator().next();
		Sha256 files = control.snapshot().identity();
		for (PilotResult result : stored.values())
		{
			Harness harness = sole;
			if (shared)
				harness = result.harness();
			if (harness == null || !plugins.containsKey(harness))
				return false;
			TrialProfiles profiles = contract.profiles().forHarness(harness);
			Optional<PromptTest> test = contract.findTest(result.testId());
			if (test.isEmpty() || profiles.cellsOf(result.testId()).isEmpty())
				return false;
			Optional<Cell> cell = pilotCell(profiles, result.testId());
			if (cell.isEmpty() || !conditionsFor(contract, test.orElseThrow(), cell.orElseThrow(), shared, files,
				selection, plugins.get(harness)).matches(result))
				return false;
		}
		return true;
	}

	/**
	 * Runs each applicable test and harness whose stored pilot needs more trials.
	 * <p>
	 * A stored pilot is reused when it ran every trial, every trial ended with a decision, and its test's definition,
	 * its cell, the control source's files, the selection, the session environment version and the evaluator version are
	 * unchanged, so a revision reruns only the tests whose definition changed or whose earlier pilot has a failed trial,
	 * and every test once the trials' projects or the sessions change what the model receives or how the evaluator
	 * decides. A stored pilot that is unfinished but otherwise unchanged keeps the trials that it decided, with their
	 * test cases, and runs only the others. A test whose cell is unknown, or that
	 * has no development test case, has no pilot. A session that the provider rejects because of a rate limit, or
	 * refuses, runs again once the harness's shared hold ends: a trial with the same test case, and an evaluator without
	 * spending one of its attempts. A refusal that follows a 30-minute hold starts no further session, because waiting
	 * does not fix it, and each unfinished test's result records why the pilot stopped.
	 * <p>
	 * A trial session that fails or cannot start, an evaluator that fails
	 * {@value Driver#EVALUATOR_ATTEMPTS} times, and a trial record that cannot be read are infrastructure attempts: the
	 * logical trial runs again with the same test case. When one logical trial has
	 * {@value Campaign#INFRASTRUCTURE_FAILURE_LIMIT} infrastructure failures, no further session starts, and each
	 * unfinished test's result is paused. A trial or evaluator session that CAT interrupts is not an infrastructure
	 * attempt, and nothing pauses on interruptions alone: no further session starts, each unfinished test's result
	 * records the interruption as why the pilot stopped, and a later run keeps the decided trials and decides the
	 * others. A trial whose built-in tool cannot be decided from its record is not an
	 * infrastructure attempt. The pilot records that the proposed tool could not decide the trial.
	 *
	 * @param contract the proposed contract
	 * @param plugins the campaign's trial plugins, which every trial installs
	 * @param control the control source: the incumbent with the target prompt file emptied and its dependents in the
	 *   project removed
	 * @param excluded the project-relative paths that the staged control source leaves out, so that a trial cannot
	 *   read the prompt tests
	 * @param selection the files of the control source that the staged control source holds
	 * @param stored the pilots previously stored for the campaign, by test and harness
	 * @param random draws the seed of each test's development stream
	 * @return the pilots by test and harness, in contract order
	 * @throws NullPointerException if any of the arguments are null
	 * @throws IllegalArgumentException if harness trial ports are missing or disagree with the assigned profiles
	 * @throws IOException if the control source or its copies of the trial plugins cannot be staged, or the project
	 *   copies of a control trial that passes every assertion cannot be deleted
	 * @throws InterruptedException if the thread is interrupted while it waits for a session. Every running session
	 *   is interrupted too.
	 */
	public Map<String, PilotResult> run(Contract contract, List<TrialPlugin> plugins, Overlay control,
		Set<Path> excluded, SourceSelection selection, Map<String, PilotResult> stored, RandomGenerator random)
		throws IOException, InterruptedException
	{
		return run(contract, plugins, control, excluded, selection, stored, random, _ ->
		{
		});
	}

	/**
	 * Runs each applicable test and harness whose stored pilot needs more trials, as
	 * {@link #run(Contract, List, Overlay, Set, SourceSelection, Map, RandomGenerator)} does, and hands the pilots to a
	 * checkpoint before a new trial launches, after each observer decision and when a trial is decided.
	 *
	 * @param contract the proposed contract
	 * @param plugins the campaign's trial plugins, which every trial installs
	 * @param control the control source: the incumbent with the target prompt file emptied and its dependents in the
	 *   project removed
	 * @param excluded the project-relative paths that the staged control source leaves out, so that a trial cannot
	 *   read the prompt tests
	 * @param selection the files of the control source that the staged control source holds
	 * @param stored the pilots previously stored for the campaign, by test and harness
	 * @param random draws the seed of each test's development stream
	 * @param checkpoint keeps the pilots' in-progress launches, observer decisions and trial results. A pilot that has
	 *   more trials to run at that point has a stop reason that says so.
	 * @return the pilots by test and harness, in contract order
	 * @throws NullPointerException if any of the arguments are null
	 * @throws IllegalArgumentException if harness trial ports are missing or disagree with the assigned profiles
	 * @throws IOException if the control source or its copies of the trial plugins cannot be staged, the project
	 *   copies of a control trial that passes every assertion cannot be deleted, or the checkpoint fails. A failed
	 *   checkpoint starts no further session and interrupts the running ones.
	 * @throws InterruptedException if the thread is interrupted while it waits for a session. Every running session
	 *   is interrupted too.
	 */
	public Map<String, PilotResult> run(Contract contract, List<TrialPlugin> plugins, Overlay control,
		Set<Path> excluded, SourceSelection selection, Map<String, PilotResult> stored, RandomGenerator random,
		PilotCheckpoint checkpoint) throws IOException, InterruptedException
	{
		return run(contract, plugins, control, excluded, selection, stored, random, checkpoint, null);
	}

	/**
	 * Runs each applicable test and harness whose stored pilot needs more trials, as
	 * {@link #run(Contract, List, Overlay, Set, SourceSelection, Map, RandomGenerator, PilotCheckpoint)} does, within
	 * a slice's time bound.
	 * <p>
	 * The pilot admits a trial only if the slice's admission rule does: the trial is expected to end by the slice's
	 * deadline, which the 90th-percentile duration of the trials that completed in this slice decides once 5 have
	 * completed, and the prompt test's time limit decides before. Evaluators start until the grace period ends. When the
	 * grace period ends, or the host interrupts the command, the pilot interrupts the sessions that still run and
	 * ignores their results. A pilot that the slice left with trials to run says so in its stop reason, and
	 * {@link #endedBySlice(Map)} recognizes it.
	 *
	 * @param contract the proposed contract
	 * @param plugins the campaign's trial plugins, which every trial installs
	 * @param control the control source: the incumbent with the target prompt file emptied and its dependents in the
	 *   project removed
	 * @param excluded the project-relative paths that the staged control source leaves out, so that a trial cannot
	 *   read the prompt tests
	 * @param selection the files of the control source that the staged control source holds
	 * @param stored the pilots previously stored for the campaign, by test and harness
	 * @param random draws the seed of each test's development stream
	 * @param checkpoint keeps the pilots' in-progress launches, observer decisions and trial results
	 * @param slice the time bound, or {@code null} if the pilot runs until every trial ends or the pilot stops
	 * @return the pilots by test and harness, in contract order
	 * @throws NullPointerException if any of the arguments other than {@code slice} are null
	 * @throws IllegalArgumentException if harness trial ports are missing or disagree with the assigned profiles
	 * @throws IOException if the control source or its copies of the trial plugins cannot be staged, the project
	 *   copies of a control trial that passes every assertion cannot be deleted, the host's interrupt record cannot
	 *   be read, a session cannot be interrupted, or the checkpoint fails. A failure starts no further session and
	 *   interrupts the running ones.
	 * @throws InterruptedException if the thread is interrupted while it waits for a session. Every running session
	 *   is interrupted too.
	 */
	public Map<String, PilotResult> run(Contract contract, List<TrialPlugin> plugins, Overlay control,
		Set<Path> excluded, SourceSelection selection, Map<String, PilotResult> stored, RandomGenerator random,
		PilotCheckpoint checkpoint, PilotSlice slice) throws IOException, InterruptedException
	{
		requireThat(plugins, "plugins").isNotNull();
		return runPilot(contract, _ -> plugins, control, excluded, selection, stored, random, checkpoint, slice);
	}

	/**
	 * Runs controls from one staged source with each harness's ordered plugin copies.
	 *
	 * @param contract the proposed contract
	 * @param plugins the prepared plugin lists, keyed by the selected harness
	 * @param control the common control overlay
	 * @param excluded the project-relative paths that the staged source leaves out
	 * @param selection the union of files that the harness trial projects receive
	 * @param stored the previous pilots, by test and harness
	 * @param random draws the seed of each test's development stream
	 * @param checkpoint persists the pilots
	 * @param slice the time bound, or null for a full pilot
	 * @return the pilots by test and harness, in contract order
	 * @throws IOException if the source or plugins cannot be staged or the pilots cannot be stored
	 * @throws InterruptedException if the thread is interrupted while waiting for a session
	 * @throws IllegalArgumentException if plugin lists are missing or do not match the harness scope
	 */
	public Map<String, PilotResult> run(Contract contract, Map<Harness, List<TrialPlugin>> plugins, Overlay control,
		Set<Path> excluded, SourceSelection selection, Map<String, PilotResult> stored, RandomGenerator random,
		PilotCheckpoint checkpoint, PilotSlice slice) throws IOException, InterruptedException
	{
		Set<Harness> scope = contract.profiles().byHarness().keySet();
		if (scope.isEmpty() || !scope.equals(plugins.keySet()))
			throw new IllegalArgumentException("Provide trial plugin lists for the harness scope " + scope);
		return runPilot(contract, plugins::get, control, excluded, selection, stored, random, checkpoint, slice);
	}

	/**
	 * Runs or resumes the controls for each selected harness and test whose pilot remains pending.
	 *
	 * @param contract the proposed contract
	 * @param pluginSelection selects the prepared plugins for a harness
	 * @param control the common control overlay
	 * @param excluded the project-relative paths that the staged source leaves out
	 * @param selection the project files that trial projects receive
	 * @param stored the previous pilots
	 * @param random draws the seed of each test's development stream
	 * @param checkpoint persists the pilots
	 * @param slice the time bound, or null for a full pilot
	 * @return the pilots in contract order
	 * @throws IOException if the source or plugins cannot be staged or the pilots cannot be stored
	 * @throws InterruptedException if waiting for a session is interrupted
	 */
	private Map<String, PilotResult> runPilot(Contract contract, Function<Harness, List<TrialPlugin>> pluginSelection,
		Overlay control, Set<Path> excluded, SourceSelection selection, Map<String, PilotResult> stored,
		RandomGenerator random, PilotCheckpoint checkpoint, PilotSlice slice) throws IOException, InterruptedException
	{
		requireThat(checkpoint, "checkpoint").isNotNull();
		requireThat(contract, "contract").isNotNull();
		requireThat(control, "control").isNotNull();
		requireThat(excluded, "excluded").isNotNull();
		requireThat(selection, "selection").isNotNull();
		requireThat(stored, "stored").isNotNull();
		requireThat(random, "random").isNotNull();
		Map<Harness, TrialProfiles> scopes = contract.profiles().byHarness();
		boolean shared = scopes.size() > 1;
		if ((shared || !harnesses.isEmpty()) && !harnesses.keySet().equals(scopes.keySet()))
			throw new IllegalArgumentException("Provide harness trial ports for " + scopes.keySet());
		List<TrialProfiles> localProfiles = List.copyOf(scopes.values());
		if (localProfiles.isEmpty())
			localProfiles = List.of(contract.profiles());
		Map<String, PilotResult> pilots = new LinkedHashMap<>();
		Set<String> matching = new HashSet<>();
		List<Pilot> pending = new ArrayList<>();
		// Keyed by files rather than the overlay, so that a pilot still applies when confirmation records the fork
		Sha256 files = control.snapshot().identity();
		for (PromptTest test : contract.tests())
		{
			if (contract.split().testCases(test, Part.DEVELOPMENT).isEmpty())
				continue;
			for (TrialProfiles local : localProfiles)
			{
				if (local.cellsOf(test.id()).isEmpty())
					continue;
				Optional<Cell> selected = pilotCell(local, test.id());
				if (selected.isEmpty())
					continue;
				Cell cell = selected.orElseThrow();
				List<TrialPlugin> plugins = List.copyOf(pluginSelection.apply(cell.harness().orElse(null)));
				PilotConditions conditions = conditionsFor(contract, test, cell, shared, files, selection, plugins);
				String key = PilotResult.key(test.id(), conditions.harness());
				PilotResult earlier = stored.get(key);
				if (earlier != null && conditions.matches(earlier))
				{
					matching.add(key);
					if (earlier.appliesTo(conditions.definition(), cell.id(), conditions.control()))
					{
						pilots.put(key, earlier);
						continue;
					}
				}
				else
					earlier = null;
				pending.add(preparePilot(test, boundaryClasses(contract, test), trialCount(contract, test), conditions, earlier,
					random));
				// Reserves the test and harness's place in contract order
				pilots.put(key, null);
			}
		}
		discardObsolete(stored, matching, scopes);
		if (pending.stream().anyMatch(Pilot::isPaused))
		{
			for (Pilot pilot : pending)
			{
				if (!pilot.isPaused())
					pilot.stop(UNFINISHED, false);
				pilots.put(pilot.key(), pilot.result());
			}
			return pilots;
		}
		Set<Path> selectedRoots = new HashSet<>(selection.roots());
		selectedRoots.add(target);
		SourceSelection controlSelection = new SourceSelection(selectedRoots, selection.names(), selection.patterns(),
			selection.copies());
		Set<Path> controlExcluded = new HashSet<>(excluded);
		controlExcluded.remove(target);
		Path source = workspace.stage(control, controlExcluded, controlSelection);
		StagedTarget.read(source, control.snapshot(), target);
		if (!pending.isEmpty())
		{
			Map<Optional<Harness>, List<TrialPluginInput>> directories = new HashMap<>();
			for (Pilot pilot : pending)
			{
				Optional<Harness> harness = pilot.conditions.cell().harness();
				if (!directories.containsKey(harness))
				{
					directories.put(harness, TrialPlugins.of(harness.orElse(null), pilot.conditions.plugins(),
						contract, workspace, source, true, json));
				}
				pilot.stagedOn(new TrialSource(source, control.snapshot(), true, directories.get(harness)));
			}
			Map<String, PilotResult> places = pilots;
			new TrialRun(sessions, ownerEvaluator, harnessEvaluators, target, evaluator, verdicts, directoryRemoval,
				ceiling, "pilot", contract, pending, () -> checkpoint.save(snapshot(places, pending)), slice).run();
		}
		for (Pilot pilot : pending)
			pilots.put(pilot.key(), pilot.result());
		return pilots;
	}

	/**
	 * Returns the pilots as they stand while they run.
	 *
	 * @param places  the pilots by test and harness in contract order, with {@code null} for pending pilots
	 * @param pending the pilots that run
	 * @return the pilots by test and harness, in contract order
	 */
	private static Map<String, PilotResult> snapshot(Map<String, PilotResult> places, List<Pilot> pending)
	{
		Map<String, PilotResult> snapshot = new LinkedHashMap<>(places);
		for (Pilot pilot : pending)
			snapshot.put(pilot.key(), pilot.interim());
		return snapshot;
	}

	/**
	 * Builds the identities used both to reuse a stored pilot and to confirm its proposal.
	 *
	 * @param contract the proposal's contract
	 * @param test the prompt test
	 * @param cell the selected pilot cell
	 * @param shared whether the persisted pilot key includes the harness
	 * @param files the control snapshot's identity
	 * @param selection the files the control trials receive
	 * @param plugins the trial plugins in installation order
	 * @return the current control conditions
	 */
	private PilotConditions conditionsFor(Contract contract, PromptTest test, Cell cell, boolean shared, Sha256 files,
		SourceSelection selection, List<TrialPlugin> plugins)
	{
		Harness harness = cell.harness().orElse(null);
		Sha256 definition = definition(schema, contract, test, harness);
		SessionPort trials = trialSessions(harness);
		Harness pilotHarness = null;
		if (shared)
			pilotHarness = harness;
		Map<String, PilotCheck> testChecks = checks.forTest(harness, test.id());
		Sha256 checkDigest = checks.digest(harness, test.id());
		return new PilotConditions(cell, pilotHarness, trials, definition,
			controlIdentity(files, selection, trials, harness, plugins, checkDigest), plugins, testChecks, audits);
	}

	/**
	 * Prepares a pilot, keeping its draws and receipts when its previous conditions still apply.
	 *
	 * @param test the prompt test
	 * @param classes the boundary classes that the pilot samples
	 * @param trialCount the number of trials that the pilot draws
	 * @param conditions the current conditions of its control trials
	 * @param earlier the matching prior pilot, or {@code null} if there is none
	 * @param random supplies seeds for new pilots
	 * @return the prepared pilot
	 */
	private static Pilot preparePilot(PromptTest test, List<String> classes, int trialCount,
		PilotConditions conditions, PilotResult earlier, RandomGenerator random)
	{
		if (earlier == null)
			return new Pilot(test, classes, trialCount, conditions, random.nextLong(), List.of(), Map.of());
		Pilot pilot = new Pilot(test, classes, trialCount, conditions, earlier.seed(), earlier.trials(),
			earlier.pendingTrials());
		String pause = retainedPause(earlier);
		pilot.stop(pause, pause != null);
		return pilot;
	}

	/**
	 * Selects the trial sessions, or the owner's broker for an unassigned or removed harness.
	 *
	 * @param harness the assigned harness, or {@code null} for a legacy pilot
	 * @return the session port
	 */
	private SessionPort trialSessions(Harness harness)
	{
		if (harness == null)
			return sessions;
		return harnesses.getOrDefault(harness, sessions);
	}

	/**
	 * Grants another budget to exhausted draws after the user chooses retry. The caller persists this reset before
	 * recording the campaign's choice, so either write can be interrupted without losing the choice or its effect.
	 *
	 * @param pilots the persisted pilot results
	 * @return the results with exhausted draw budgets cleared and all decided trials kept
	 */
	public static Map<String, PilotResult> retryPaused(Map<String, PilotResult> pilots)
	{
		Map<String, PilotResult> reset = new LinkedHashMap<>(pilots);
		reset.replaceAll((_, pilot) ->
		{
			Map<Integer, PilotTrialRecovery> recovery = new LinkedHashMap<>(pilot.pendingTrials());
			boolean resetPositions = recovery.values().removeIf(PilotTrialRecovery::isExhausted);
			if (!pilot.paused() && !resetPositions)
				return pilot;
			return new PilotResult(pilot.testId(), pilot.definition(), pilot.cellId(), pilot.control(), pilot.seed(),
				pilot.trials(), pilot.failedTrials(), UNFINISHED, false, recovery, pilot.harness(), pilot.trialCount());
		});
		return reset;
	}

	/**
	 * Recognizes an exhausted draw before admitting any work, including a checkpoint that precedes the pause report.
	 *
	 * @param pilot the previous result for the same pilot
	 * @return the pause reason, or {@code null} if its trials can continue
	 */
	private static String retainedPause(PilotResult pilot)
	{
		if (pilot.paused())
			return pilot.stopReason();
		return pilot.pendingTrials().entrySet().stream().filter(entry -> entry.getValue().isExhausted()).
			min(Map.Entry.comparingByKey()).map(entry -> exhaustionReason(pilot.key(), entry.getKey(),
				entry.getValue().infrastructureAttempts())).orElse(null);
	}

	/**
	 * Describes the exhausted draw and every prior failure in its current budget.
	 *
	 * @param test     the test's identifier
	 * @param position the zero-based draw position
	 * @param attempts why the attempts ended
	 * @return the reason the pilot paused
	 */
	private static String exhaustionReason(String test, int position, List<String> attempts)
	{
		return TrialRun.exhaustionReason("Pilot trial " + (position + 1) + " of `" + test + "`", attempts);
	}

	/**
	 * Settles old launches whose pilot no longer describes the proposed test, cell or source.
	 *
	 * @param stored the previous pilots
	 * @param matching the keys that will retain the previous pilot
	 * @param scopes the selected harness profiles
	 * @throws IOException if an obsolete launch cannot be settled
	 */
	private void discardObsolete(Map<String, PilotResult> stored, Set<String> matching,
		Map<Harness, TrialProfiles> scopes) throws IOException
	{
		for (PilotResult previous : stored.values())
		{
			if (matching.contains(previous.key()))
				continue;
			Harness harness = previous.harness();
			if (harness == null && scopes.size() == 1)
				harness = scopes.keySet().iterator().next();
			SessionPort trials = trialSessions(harness);
			for (PilotTrialRecovery trial : previous.pendingTrials().values())
			{
				if (trial.requestId().isPresent())
					TrialRun.discard(trials, TrialRun.observe(trials, trial.requestId().orElseThrow(), "pilot"), "pilot");
			}
		}
	}

	/**
	 * Returns why the pilots paused.
	 *
	 * @param pilots the pilots by test and harness
	 * @return the reason, which names the logical trial whose attempts ended without an outcome; empty if no pilot paused
	 * @throws NullPointerException if {@code pilots} is null
	 */
	public static Optional<String> pauseReason(Map<String, PilotResult> pilots)
	{
		requireThat(pilots, "pilots").isNotNull();
		for (PilotResult pilot : pilots.values())
		{
			if (pilot.paused())
				return Optional.of(pilot.stopReason());
		}
		return Optional.empty();
	}

	/**
	 * Indicates whether the pilots stopped because the slice that ran them ended: a later command continues them.
	 *
	 * @param pilots the pilots by test and harness
	 * @return {@code true} if a pilot stopped because its slice ended before it ran every trial
	 * @throws NullPointerException if {@code pilots} is null
	 */
	public static boolean endedBySlice(Map<String, PilotResult> pilots)
	{
		requireThat(pilots, "pilots").isNotNull();
		for (PilotResult pilot : pilots.values())
		{
			if (TrialRun.SLICE_ENDED.equals(pilot.stopReason()))
				return true;
		}
		return false;
	}

	/**
	 * Indicates whether the stored pilots include a checkpoint left while trials remained to run.
	 *
	 * @param pilots the pilots by test and harness
	 * @return whether a checkpoint was saved during execution or at the end of a slice
	 * @throws NullPointerException if {@code pilots} is null
	 */
	public static boolean hasUnfinishedCheckpoint(Map<String, PilotResult> pilots)
	{
		return endedBySlice(pilots) || pilots.values().stream().anyMatch(pilot -> UNFINISHED.equals(pilot.stopReason()));
	}

	/**
	 * The conditions that distinguish the results of control trials for one harness.
	 *
	 * @param cell the cell in which the trials run
	 * @param harness the harness for a shared pilot, or {@code null} for a singleton
	 * @param trialSessions starts and observes the harness's trials
	 * @param definition the identity of the prompt test
	 * @param control the identity of the control source and execution conditions
	 * @param plugins the plugins installed by these control trials
	 * @param checks the consistency check of each assertion that has one, by assertion identifier
	 * @param audits audits the trials whose assertions the checks evaluated
	 */
	private record PilotConditions(Cell cell, Harness harness, SessionPort trialSessions, Sha256 definition,
		Sha256 control, List<TrialPlugin> plugins, Map<String, PilotCheck> checks, PilotAudits audits)
	{
		/**
		 * Checks that a stored result describes these controls.
		 *
		 * @param result the stored pilot
		 * @return whether it ran under these conditions
		 */
		private boolean matches(PilotResult result)
		{
			return result.ranIn(definition, cell.id(), control);
		}
	}

	/**
	 * The pilot of one prompt test while it runs. The scheduling thread owns all state except the synchronized
	 * recovery state and snapshots, which the turn observers also access.
	 */
	private static final class Pilot extends TrialBatch
	{
		/**
		 * The boundary classes that the first draws sample, {@value #TRIALS_PER_CLASS} trials each.
		 */
		private final List<String> classes;
		private final PilotConditions conditions;
		private final long seed;
		/**
		 * The record of each decided trial, by draw position; {@code null} for a trial that is undecided.
		 */
		private final PilotTrial[] trials;
		private final List<String> failedTrials = new ArrayList<>();
		/**
		 * The staged control source that the trials run on, or {@code null} before it is staged.
		 */
		private TrialSource source;

		/**
		 * Creates a pilot.
		 *
		 * @param test the prompt test
		 * @param classes the boundary classes that the pilot samples
		 * @param trialCount the number of trials that the pilot draws
		 * @param conditions the current conditions of the control trials
		 * @param seed the seed of the test's development stream
		 * @param kept the trials that an earlier run of this pilot decided, which this pilot keeps
		 * @param undecided the earlier pilot's undecided trials, by draw position
		 */
		Pilot(PromptTest test, List<String> classes, int trialCount, PilotConditions conditions, long seed,
			List<PilotTrial> kept, Map<Integer, PilotTrialRecovery> undecided)
		{
			super(test, conditions.cell(), conditions.trialSessions(), trialCount, "pilot", kept.size(), undecided);
			this.classes = classes;
			this.trials = new PilotTrial[trialCount];
			this.conditions = conditions;
			this.seed = seed;
			for (PilotTrial trial : kept)
				trials[trial.position()] = trial;
		}

		@Override
		public String key()
		{
			return PilotResult.key(test().id(), conditions.harness());
		}

		@Override
		public Map<String, PilotCheck> checks()
		{
			return conditions.checks();
		}

		@Override
		public PilotAudits audits()
		{
			return conditions.audits();
		}

		/**
		 * Draws the test case of each trial. The first draws, {@value #TRIALS_PER_CLASS} for each boundary class of the
		 * test, take the classes in turn, so that every class has {@value #TRIALS_PER_CLASS} trials whatever the stream
		 * draws; the others draw from every development test case. A kept trial still draws, so that every later trial
		 * keeps its test case.
		 *
		 * @param contract the proposed contract
		 * @return the drawn test cases, by draw position
		 */
		@Override
		public List<DrawnTestCase> testCases(Contract contract)
		{
			Generator generator = new Generator(contract);
			DrawStream stream = DrawStream.create(DrawStream.Kind.DEVELOPMENT, seed);
			String cellId = conditions.cell().id();
			List<DrawnTestCase> drawn = new ArrayList<>(trialCount());
			for (int position = 0; position < trialCount(); ++position)
			{
				DrawnTestCase testCase;
				if (position < TRIALS_PER_CLASS * classes.size())
					testCase = generator.drawOfClass(cellId, classes.get(position % classes.size()), stream);
				else
					testCase = generator.draw(cellId, stream);
				drawn.add(generator.markTargeted(testCase));
			}
			return drawn;
		}

		/**
		 * Sets the staged control source that the trials run on.
		 *
		 * @param source the staged control source
		 */
		void stagedOn(TrialSource source)
		{
			this.source = source;
		}

		@Override
		public TrialSource source(int position)
		{
			return source;
		}

		@Override
		public Part part()
		{
			return Part.DEVELOPMENT;
		}

		@Override
		public String trialName(int position)
		{
			String name = "pilot trial " + (position + 1) + " of test " + test().id();
			Harness harness = conditions.harness();
			if (harness == null)
				return name;
			return name + ", harness " + EnumNames.lowerCase(harness);
		}

		@Override
		public String exhaustionReason(int position, List<String> attempts)
		{
			return GuardPilot.exhaustionReason(key(), position, attempts);
		}

		@Override
		public boolean deletesPassingProjects()
		{
			return true;
		}

		@Override
		public Optional<SessionResult.Completed> reusable(int position)
		{
			// A pilot trial always runs its own session
			return Optional.empty();
		}

		@Override
		public Map<String, VerdictRecord> keptVerdicts(int position, DrawnTestCase testCase,
			SessionResult.Completed trial, List<EvaluatedAssertion> assertions)
		{
			// A pilot trial that is decided again ran a new session, so no earlier verdict applies to it
			return Map.of();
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
			TestCase testCase = decision.testCase().testCase();
			trials[decision.position()] = new PilotTrial(decision.position(), testCase.describedValues(),
				testCase.expectedOutcome(), testCase.boundaryClass(), decision.assertions(), decision.record(),
				infrastructureAttempts, decision.consistency());
		}

		@Override
		protected void recordFailure(int position, SessionResult.Completed trial, String reason,
			List<String> infrastructureAttempts)
		{
			failedTrials.add(reason);
		}

		/**
		 * Returns the pilot's result.
		 *
		 * @return the result, whose trials are in draw order
		 */
		PilotResult result()
		{
			return result(stopReason(), isPaused());
		}

		/**
		 * Returns the pilot's result as it stands while the pilot runs: a pilot with trials left to run says that it did
		 * not finish, so that a later run keeps the trials that it decided and runs the others.
		 *
		 * @return the result, whose trials are in draw order
		 */
		PilotResult interim()
		{
			synchronized (stateLock)
			{
				if (isFinished())
					return result(null, false);
				return result(UNFINISHED, false);
			}
		}

		/**
		 * Returns the pilot's result with a reason why it stopped.
		 *
		 * @param reason why the pilot stopped before running every trial, or {@code null}
		 * @param pause {@code true} if the pilot paused for the user's choice
		 * @return the result, whose trials are in draw order
		 */
		private PilotResult result(String reason, boolean pause)
		{
			synchronized (stateLock)
			{
				List<PilotTrial> decided = new ArrayList<>();
				for (PilotTrial trial : trials)
				{
					if (trial != null)
						decided.add(trial);
				}
				return new PilotResult(test().id(), conditions.definition(), conditions.cell().id(), conditions.control(),
					seed, decided, failedTrials, reason, pause, pendingTrials(), conditions.harness(), trialCount());
			}
		}
	}

	/**
	 * Returns the identity of the conditions that control trials run in: the control source's files, the files of it
	 * that the trials' projects hold, the session environment version and the evaluator version.
	 *
	 * @param files the identity of the control source's files
	 * @param selection the files of the control source that the staged control source holds
	 * @param trials the trial sessions of the selected harness
	 * @param harness the assigned harness, or null for an unassigned singleton
	 * @param plugins the selected trial plugins
	 * @param checkDigest the description of the consistency checks, or {@code null} if the trials have none
	 * @return the identity
	 */
	private Sha256 controlIdentity(Sha256 files, SourceSelection selection, SessionPort trials, Harness harness,
		List<TrialPlugin> plugins, Sha256 checkDigest)
	{
		StringBuilder conditions = new StringBuilder(files.hex()).append("\nselection\n").
			append(selection.describe()).append("\nsession environment version ").
			append(trials.sessionEnvironmentVersion()).append("\nevaluator version ").
			append(sessions.evaluatorVersion());
		if (harness != null && !plugins.isEmpty())
		{
			conditions.append("\ntrial plugins ").
				append(new TreeMap<>(MeasurementIdentity.ofPlugins(plugins, Map.of()).values()));
		}
		if (checkDigest != null)
			conditions.append("\nconsistency checks ").append(checkDigest.hex());
		return Sha256.of(conditions.toString().getBytes(UTF_8));
	}
}
