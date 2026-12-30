package com.holdmyspot.cat.common.optimizer.cli;

import com.holdmyspot.cat.common.PortablePaths;
import com.holdmyspot.cat.common.optimizer.campaign.PendingDecision;
import com.holdmyspot.cat.common.optimizer.contract.Contract;
import com.holdmyspot.cat.common.optimizer.contract.InvalidProposalException;
import com.holdmyspot.cat.common.optimizer.contract.PromptTest;
import com.holdmyspot.cat.common.optimizer.contract.PromptTestLocations;
import com.holdmyspot.cat.common.optimizer.contract.TestCase;
import com.holdmyspot.cat.common.optimizer.contract.ToolCall;
import com.holdmyspot.cat.common.optimizer.contract.WorkspaceLimitException;
import com.holdmyspot.cat.common.optimizer.contract.WorkspaceReadBudget;
import com.holdmyspot.cat.common.optimizer.execution.LintResult;
import com.holdmyspot.cat.common.optimizer.execution.LintSources;
import com.holdmyspot.cat.common.optimizer.execution.LintTrial;
import com.holdmyspot.cat.common.optimizer.execution.LintTrials;
import com.holdmyspot.cat.common.optimizer.execution.PilotSlice;
import com.holdmyspot.cat.common.optimizer.inventory.FileContent;
import com.holdmyspot.cat.common.optimizer.inventory.FileDelta;
import com.holdmyspot.cat.common.optimizer.inventory.UnifiedDiff;
import com.holdmyspot.cat.common.optimizer.lint.FreshHeldOut;
import com.holdmyspot.cat.common.optimizer.lint.HeldOutLayout;
import com.holdmyspot.cat.common.optimizer.lint.EvaluatedChecks;
import com.holdmyspot.cat.common.optimizer.lint.LintCheck;
import com.holdmyspot.cat.common.optimizer.lint.LintChecks;
import com.holdmyspot.cat.common.optimizer.lint.LintComponents;
import com.holdmyspot.cat.common.optimizer.lint.LintFailure;
import com.holdmyspot.cat.common.optimizer.lint.LintFinding;
import com.holdmyspot.cat.common.optimizer.lint.LintInputs;
import com.holdmyspot.cat.common.optimizer.lint.LintMatch;
import com.holdmyspot.cat.common.optimizer.lint.LintOutcome;
import com.holdmyspot.cat.common.optimizer.lint.LintPlan;
import com.holdmyspot.cat.common.optimizer.lint.LintRecord;
import com.holdmyspot.cat.common.optimizer.lint.LintRecordFile;
import com.holdmyspot.cat.common.optimizer.lint.LintRepair;
import com.holdmyspot.cat.common.optimizer.lint.LintRevision;
import com.holdmyspot.cat.common.optimizer.lint.LintRound;
import com.holdmyspot.cat.common.optimizer.lint.LintState;
import com.holdmyspot.cat.common.optimizer.lint.ProposalRevision;
import com.holdmyspot.cat.common.optimizer.lint.ProposalRevision.RemovedCondition;
import com.holdmyspot.cat.common.optimizer.lint.TestLint;
import com.holdmyspot.cat.common.optimizer.lint.TrialCheckFailure;
import com.holdmyspot.cat.common.optimizer.port.SessionRequest;
import com.holdmyspot.cat.common.optimizer.port.SessionResult;
import com.holdmyspot.cat.common.optimizer.proposal.DerivedProposal;
import com.holdmyspot.cat.common.optimizer.proposal.FreshHeldOutProtocol;
import com.holdmyspot.cat.common.optimizer.proposal.LintRepairProtocol;
import com.holdmyspot.cat.common.optimizer.proposal.LintRepairProtocol.FindingEvidence;
import com.holdmyspot.cat.common.optimizer.proposal.LintRepairProtocol.ProposalResult;
import com.holdmyspot.cat.common.optimizer.proposal.LintRepairProtocol.TestRepair;
import com.holdmyspot.cat.common.optimizer.proposal.LintRepairProtocol.TrialEvidence;
import com.holdmyspot.cat.common.optimizer.proposal.ProfileEvidence;
import com.holdmyspot.cat.common.optimizer.proposal.ScopeCondition;
import com.holdmyspot.cat.common.optimizer.store.CampaignStore;
import com.holdmyspot.cat.common.secrets.WorkspaceReadBudgetSecrets;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.StringJoiner;
import java.util.TreeMap;
import java.util.TreeSet;
import tools.jackson.databind.json.JsonMapper;

/**
 * Lints the prompt tests of a campaign's proposal, or of a confirmed contract's test revision, before their guard
 * pilot: the checks that run no trial, the lint trials, the repair rounds, the new held-out test cases and the lint
 * records. Each call goes as far as it can and keeps its progress in the campaign's lint state, so that the next call
 * goes on from there.
 * <p>
 * <b>Thread Safety:</b> This class is not thread-safe. The caller holds the campaign's write lock.
 */
final class LintFlow
{
	/**
	 * How many times a session for new held-out test cases is started again in one call before lint pauses.
	 */
	private static final int FRESH_RETRIES = LintRepair.SESSION_RETRIES;
	/**
	 * The kind of a repair round's contract author session, which {@link Sessions#author} receives with the round's
	 * number.
	 */
	static final String REPAIR_SESSION = "lint repair";
	private final Inputs inputs;
	private final LintRepairProtocol repairProtocol;
	private final FreshHeldOutProtocol freshProtocol;
	private Path promptSystem;

	/**
	 * Creates a flow.
	 *
	 * @param inputs what the flow works with
	 */
	LintFlow(Inputs inputs)
	{
		this.inputs = inputs;
		this.repairProtocol = new LintRepairProtocol(inputs.json(), inputs.schema(), inputs.contractAuthor());
		this.freshProtocol = new FreshHeldOutProtocol(inputs.json(), inputs.schema(), inputs.contractAuthor());
	}

	/**
	 * Returns the staged prompt system that the contract author's sessions work in, staging it on first use.
	 *
	 * @return the directory
	 * @throws IOException if the prompt system cannot be staged
	 */
	private Path promptSystem() throws IOException
	{
		if (promptSystem == null)
			promptSystem = inputs.staging().stage();
		return promptSystem;
	}

	/**
	 * Runs the checks that run no trial on a proposal that the call that derived it still holds, with that call's
	 * evaluated checks for the tests that it derived. The state keeps each checked test's failures, so that later calls,
	 * which do not hold the evaluated checks, read the evaluated failures from it.
	 *
	 * @param derived the proposal
	 * @param state   the lint state
	 * @param live    runs the evaluated checks of the tests in {@code fresh}
	 * @param fresh   the tests whose evaluated checks {@code live} runs; the others read theirs from the state
	 * @return the state with the failures, and the pause if held-out content is exposed or the cap does not calibrate
	 * @throws IOException if a lint record cannot be read
	 */
	Checked check(DerivedProposal derived, LintState state, EvaluatedChecks live, Set<String> fresh) throws IOException
	{
		Work work = new Work(state);
		work.retain(derived.contract());
		Optional<Outcome> pause = check(derived, work, live, fresh);
		return new Checked(work.state(), pause.orElse(null));
	}

	/**
	 * Lints a proposal as far as the call can.
	 *
	 * @param proposal the proposal, which the checks of the call that derived it already checked
	 * @param state    the lint state
	 * @return the outcome
	 * @throws IOException          if the store, the workspace or a session fails
	 * @throws InterruptedException if the thread is interrupted while it waits for a session
	 */
	Outcome run(DerivedProposal proposal, LintState state) throws IOException, InterruptedException
	{
		Work work = new Work(state);
		DerivedProposal derived = proposal;
		work.retain(derived.contract());
		List<TrialCheckFailure> blocked = inputs.trialCheck().failures(derived);
		work.trialCheck = blocked;
		boolean done = work.pending.isEmpty() && blocked.isEmpty();
		for (PromptTest test : derived.contract().tests())
		{
			if (!work.passed.contains(test.id()))
				done = false;
		}
		// The call that passed the last test wrote the lint records, so a later call goes on to the pilot at once
		if (done)
			return new Outcome.Passed(derived);
		try
		{
			while (true)
			{
				Contract contract = derived.contract();
				Optional<Outcome> paused = check(derived, work, null, Set.of());
				if (paused.isPresent())
					return save(work, paused.get());
				// While the proposal's lint trials cannot run, no test gets a lint trial, passes lint or gets a record
				if (blocked.isEmpty())
				{
					Optional<Outcome> trialed = trials(derived, work);
					if (trialed.isPresent())
						return trialed.get();
					Set<String> passing = new LinkedHashSet<>();
					for (PromptTest test : contract.tests())
					{
						String id = test.id();
						if (!work.passed.contains(id) && work.failures.containsKey(id) &&
							(work.matched.contains(id) || work.findings.containsKey(id)) &&
							work.state().open(id).isEmpty())
						{
							work.passed.add(id);
							passing.add(id);
						}
					}
					// A test's record is written as soon as it passes, while other tests may still be repaired
					record(derived, work, passing);
				}
				List<TestLint> open = open(contract, work);
				if (!work.pending.isEmpty())
				{
					// The round's tests linted again, so the loop learns which of them the round left failing
					Set<String> failing = new LinkedHashSet<>();
					for (TestLint lint : open)
						failing.add(lint.test());
					for (LintRound round : work.pending)
					{
						if (round.outcome() == LintRound.Outcome.REFUSED ||
							round.outcome() == LintRound.Outcome.REQUIREMENT_CHANGE)
						{
							failing.add(round.test());
						}
					}
					if (!blocked.isEmpty())
						failing.add(LintRound.PROPOSAL);
					work.repair = work.repair.ended(work.pending, failing);
					work.pending = List.of();
					save(work);
				}
				if (!open.isEmpty() || !blocked.isEmpty())
				{
					Object repaired = repair(derived, open, blocked, work);
					if (repaired instanceof Outcome outcome)
						return outcome;
					derived = (DerivedProposal) repaired;
					blocked = inputs.trialCheck().failures(derived);
					work.trialCheck = blocked;
					save(work);
					continue;
				}
				Object fresh = freshHeldOut(derived, work);
				if (fresh instanceof Outcome outcome)
					return outcome;
				if (fresh != null)
				{
					derived = (DerivedProposal) fresh;
					continue;
				}
				record(derived, work, work.passed);
				save(work);
				return new Outcome.Passed(derived);
			}
		}
		catch (AssertionCheckRun.Deferred e)
		{
			// The state stays as the last step kept it, and the session's kept result lets the next call go on
			return new Outcome.Running(e.getMessage() + " " + inputs.again() + " to resume the assertion checks.");
		}
		catch (AssertionCheckRun.Unavailable e)
		{
			return paused(PendingDecision.LintPaused.Kind.SESSION, "Lint paused: the assertion checks of a " +
				"corrected prompt test stopped: " + sentence(e.getMessage()) + " Choose `retry` to check again, or " +
				"`stop`.", "");
		}
		catch (AssertionCheckRun.Interrupted e)
		{
			throw (InterruptedException) e.getCause();
		}
	}

	/**
	 * Runs the checks that run no trial, and keeps each test's failures. A test that already passed lint keeps its
	 * pass.
	 *
	 * @param derived the proposal
	 * @param work    the lint state, which this method updates
	 * @param live    runs the evaluated checks of the tests in {@code fresh}, or {@code null} if none
	 * @param fresh   the tests whose evaluated checks {@code live} runs
	 * @return the pause, if held-out content is exposed or the cap does not calibrate
	 * @throws IOException if a lint record cannot be read
	 */
	private Optional<Outcome> check(DerivedProposal derived, Work work, EvaluatedChecks live, Set<String> fresh)
		throws IOException
	{
		Contract contract = derived.contract();
		work.matched = matched(derived, work);
		Set<String> skipped = new HashSet<>(work.matched);
		skipped.addAll(work.passed);
		EvaluatedChecks evaluated = test ->
		{
			if (live != null && fresh.contains(test.id()))
				return live.refusals(test);
			List<String> refusals = new ArrayList<>();
			for (LintFailure failure : work.failures.getOrDefault(test.id(), List.of()))
			{
				if (failure.check() == LintCheck.EVALUATED_ASSERTIONS)
					refusals.add(failure.evidence());
			}
			return refusals;
		};
		LintOutcome outcome = inputs.checks().run(contract, skipped, evaluated, inputs.layout());
		return switch (outcome)
		{
			case LintOutcome.Paused paused -> Optional.of(paused(paused));
			case LintOutcome.Checked checked ->
			{
				for (PromptTest test : contract.tests())
				{
					if (work.passed.contains(test.id()))
						continue;
					// Refused new test cases stay a failure until a round revises the test
					List<LintFailure> failures = new ArrayList<>(checked.report().failures(test.id()));
					for (LintFailure failure : work.failures.getOrDefault(test.id(), List.of()))
					{
						if (failure.check() == LintCheck.NEW_TEST_CASES)
							failures.add(failure);
					}
					work.failures.put(test.id(), failures);
				}
				yield Optional.empty();
			}
		};
	}

	/**
	 * Returns the tests whose lint record matches them as they are now: the campaign's latest record of the test, or
	 * else the {@value LintRecordFile#NAME} beside its scenario in the project. A test's first comparison is kept as
	 * the components that changed since its record.
	 *
	 * @param derived the proposal
	 * @param work    the lint state, which this method updates
	 * @return the matching tests
	 * @throws IOException if a record cannot be read, or a {@value LintRecordFile#NAME} in the project holds more bytes
	 *                     than the limit of a {@link WorkspaceReadBudget}
	 */
	private Set<String> matched(DerivedProposal derived, Work work) throws IOException
	{
		Contract contract = derived.contract();
		Map<String, Set<TestCase>> added = FreshHeldOut.added(contract, derived.replaced());
		Map<String, PromptTestLocations.Location> locations = PromptTestLocations.of(contract, inputs.target());
		Set<String> matched = new HashSet<>();
		for (PromptTest test : contract.tests())
		{
			// A test that passed this lint wrote its own record, which is not the record that it was compared with
			if (work.passed.contains(test.id()) && work.failures.containsKey(test.id()))
				continue;
			LintRecord current = record(contract, test, added.getOrDefault(test.id(), Set.of()));
			Optional<LintMatch> match = inputs.store().readLintRecord(inputs.campaign(), test.id()).
				map(stored -> stored.compare(current));
			if (match.isEmpty())
			{
				PromptTestLocations.Location location = locations.get(test.id());
				Path file = inputs.root().resolve(location.directory().toString()).resolve(LintRecordFile.NAME);
				if (Files.isRegularFile(file))
				{
					try
					{
						match = Optional.of(LintRecordFile.match(inputs.json(), file, current, new WorkspaceReadBudget()));
					}
					catch (WorkspaceLimitException e)
					{
						throw new IOException(e.getMessage(), e);
					}
				}
			}
			if (match.isEmpty())
				continue;
			List<String> changed = switch (match.get())
			{
				case LintMatch.Matches _ ->
				{
					matched.add(test.id());
					yield List.of();
				}
				case LintMatch.Changed differs -> differs.components();
				case LintMatch.Unreadable _ -> List.of(LintRecordFile.NAME);
			};
			work.changed.putIfAbsent(test.id(), changed);
		}
		return matched;
	}

	/**
	 * Returns a test's lint record as the test is now.
	 *
	 * @param contract the contract
	 * @param test     the test
	 * @param added    the test cases that a new held-out set added to the test, which the record does not cover
	 * @return the record
	 */
	private LintRecord record(Contract contract, PromptTest test, Set<TestCase> added)
	{
		Map<String, FileContent> examples = test.draft().map(PromptTest.Draft::exampleFiles).orElse(Map.of());
		return LintComponents.of(LintInputs.of(test, examples, LintPlan.testCases(test, added), contract.evaluator(),
			inputs.evaluatorVersions().of(contract, test.id())));
	}

	/**
	 * Runs the lint trials of every test that passed the checks, has no matching lint record and has no findings yet.
	 *
	 * @param derived the proposal, whose lint trials can run
	 * @param work    the lint state, which this method updates
	 * @return the outcome if the trials paused, the slice ended or the trials were interrupted; empty if every test's
	 *   trials ended
	 * @throws IOException          if the trials cannot be run or kept
	 * @throws InterruptedException if the thread is interrupted while it waits for a session
	 */
	private Optional<Outcome> trials(DerivedProposal derived, Work work) throws IOException, InterruptedException
	{
		Contract contract = derived.contract();
		Map<String, Set<TestCase>> added = FreshHeldOut.added(contract, derived.replaced());
		Map<String, Set<TestCase>> due = new LinkedHashMap<>();
		for (PromptTest test : contract.tests())
		{
			String id = test.id();
			if (work.passed.contains(id) || work.matched.contains(id) || work.findings.containsKey(id) ||
				!work.failures.getOrDefault(id, List.of()).isEmpty())
			{
				continue;
			}
			due.put(id, added.getOrDefault(id, Set.of()));
		}
		if (due.isEmpty())
			return Optional.empty();
		LintSources sources = inputs.trialCheck().sources(derived);
		Map<String, LintResult> results = inputs.trials().run(contract, sources, due, work.trials,
			kept ->
			{
				work.trials = new LinkedHashMap<>(kept);
				save(work);
			}, inputs.slice());
		work.trials = new LinkedHashMap<>(results);
		save(work);
		Map<String, LintResult> running = new LinkedHashMap<>();
		for (String id : due.keySet())
		{
			LintResult result = results.get(id);
			if (result != null)
				running.put(id, result);
		}
		Optional<String> pause = LintTrials.pauseReason(running);
		if (pause.isPresent())
		{
			return Optional.of(save(work, paused(PendingDecision.LintPaused.Kind.TRIALS, "Lint paused: " +
				sentence(pause.get()) + " Choose `retry` to run the remaining lint trials, which keeps the trials " +
				"they decided, or `stop`.", "")));
		}
		for (Map.Entry<String, LintResult> entry : running.entrySet())
		{
			if (!entry.getValue().isFinished())
				return Optional.of(new Outcome.Running(progress(running)));
		}
		for (PromptTest test : contract.tests())
		{
			if (!due.containsKey(test.id()))
				continue;
			LintResult result = running.get(test.id());
			if (result == null)
				work.findings.put(test.id(), List.of());
			else
				work.findings.put(test.id(), result.findings(test));
		}
		save(work);
		return Optional.empty();
	}

	/**
	 * Returns how far the lint trials are, and the command that continues them.
	 *
	 * @param results the lint trials of each test that runs them
	 * @return the notice
	 */
	private String progress(Map<String, LintResult> results)
	{
		StringJoiner tests = new StringJoiner("; ");
		for (Map.Entry<String, LintResult> entry : results.entrySet())
		{
			tests.add("prompt test `" + entry.getKey() + "` " + entry.getValue().decided() + " of " +
				entry.getValue().trialCount());
		}
		return "Lint trials decided: " + tests + ". " + inputs.again() + " to continue them, which keeps the " +
			"trials they decided.";
	}

	/**
	 * Returns what lint found about each test that has not passed, in contract order.
	 *
	 * @param contract the contract
	 * @param work     the lint state
	 * @return the tests that the repair loop must repair
	 */
	private static List<TestLint> open(Contract contract, Work work)
	{
		LintState state = work.state();
		List<TestLint> open = new ArrayList<>();
		for (PromptTest test : contract.tests())
		{
			if (work.passed.contains(test.id()))
				continue;
			state.open(test.id()).ifPresent(open::add);
		}
		return open;
	}

	/**
	 * Announces the due repair round or runs it.
	 *
	 * @param derived  the proposal
	 * @param open     what lint found about each failing test
	 * @param failures why the proposal's lint trials cannot run; empty if they can run
	 * @param work     the lint state, which this method updates
	 * @return the outcome that ends the call, or the proposal after the round
	 * @throws IOException          if the store, the workspace or the session fails
	 * @throws InterruptedException if the thread is interrupted while it waits for the session
	 */
	private Object repair(DerivedProposal derived, List<TestLint> open, List<TrialCheckFailure> failures, Work work)
		throws IOException, InterruptedException
	{
		if (work.repair.state() == LintRepair.State.PASSED)
		{
			work.repair = new LintRepair(work.repair.rounds(), Map.of(), 0, "", work.repair.feedback(),
				LintRepair.State.DUE);
		}
		switch (work.repair.state())
		{
			case STALLED ->
			{
				return save(work, paused(PendingDecision.LintPaused.Kind.STALLED, work.repair.pauseMessage(), ""));
			}
			case SESSION_FAILED ->
			{
				return save(work, paused(PendingDecision.LintPaused.Kind.SESSION, work.repair.pauseMessage(), ""));
			}
			case REQUIREMENT_CHANGE ->
			{
				String proposed = "";
				for (LintRound round : work.repair.rounds())
				{
					int last = work.repair.rounds().getLast().number();
					if (round.number() == last && round.outcome() == LintRound.Outcome.REQUIREMENT_CHANGE)
					{
						String marker = " Proposed change: ";
						int at = round.detail().indexOf(marker);
						if (at >= 0)
							proposed = round.detail().substring(at + marker.length()).strip();
					}
				}
				return save(work, paused(PendingDecision.LintPaused.Kind.REQUIREMENT_CHANGE,
					work.repair.pauseMessage(), proposed));
			}
			case DUE, PASSED ->
			{
			}
		}
		if (!work.announced)
		{
			// The user sees why the contract author revises the tests before the round starts
			work.announced = true;
			return save(work, new Outcome.Running(work.repair.notice(open, failures) + " " + inputs.again() +
				" to start the round."));
		}
		// A pause in the round's own checks restores the state before the round, so that the next call runs it again
		LintState before = work.state();
		int number = work.repair.nextRound();
		List<TestRepair> tests = new ArrayList<>();
		for (TestLint lint : open)
		{
			PromptTest test = derived.contract().findTest(lint.test()).orElseThrow();
			tests.add(new TestRepair(lint.test(), lint.failures(), evidence(test, lint.findings(),
				work.trials.get(lint.test()))));
		}
		LintRepairProtocol.Repair repair = new LintRepairProtocol.Repair(derived, inputs.profiles(), number, tests,
			work.repair.rounds(), work.repair.feedback(), failures);
		SessionRequest request = repairProtocol.request(promptSystem(), repair);
		SessionResult result = inputs.sessions().author(request, derived, REPAIR_SESSION, Integer.toString(number));
		if (!(result instanceof SessionResult.Completed completed))
		{
			Failure failure = Failure.of(result);
			work.repair = work.repair.sessionFailed(failure.kind(), failure.reason());
			save(work);
			if (failure.kind() == LintRepair.SessionFailure.INTERRUPTED)
			{
				return new Outcome.Running("The contract author's session for lint repair round " + number +
					" was interrupted. " + inputs.again() + " to start it again.");
			}
			if (work.repair.state() == LintRepair.State.SESSION_FAILED)
				return save(work, paused(PendingDecision.LintPaused.Kind.SESSION, work.repair.pauseMessage(), ""));
			return derived;
		}
		AssertionCheckRun checks = inputs.sessions().checks();
		List<LintRound> endings;
		DerivedProposal revised = derived;
		List<String> fixtureTests = List.of();
		Optional<ProposalRevision> proposalRevision = Optional.empty();
		try
		{
			LintRepairProtocol.Round round = repairProtocol.result(completed, promptSystem(), repair, checks);
			Optional<ProposalResult> proposalResult = round.proposalResult();
			if (proposalResult.isPresent() && proposalResult.get().outcome() == ProposalResult.Outcome.NO_SAFE_PATH)
				return unavailable(completed, proposalResult.get(), work);
			endings = round.endings(number);
			if (round.proposal().isPresent())
				revised = round.proposal().get();
			fixtureTests = proposalResult.map(ProposalResult::fixtureTests).orElse(List.of());
			if (proposalResult.isPresent())
				proposalRevision = proposalRevision(number, failures, derived, proposalResult.get());
		}
		catch (InvalidProposalException e)
		{
			endings = repair.refused(e);
		}
		Set<String> revisedTests = new LinkedHashSet<>();
		for (LintRound ending : endings)
		{
			if (ending.test().equals(LintRound.PROPOSAL))
				continue;
			switch (ending.outcome())
			{
				case REVISED -> revisedTests.add(ending.test());
				case SOUND -> work.sound.put(ending.test(), ending.detail());
				case REFUSED, REQUIREMENT_CHANGE ->
				{
				}
			}
		}
		for (String test : revisedTests)
		{
			work.restart(test);
			TestLint cause = open.stream().filter(lint -> lint.test().equals(test)).findFirst().orElseThrow();
			work.revisions.add(new LintRevision(number, test, cause(cause), difference(derived, revised, test)));
		}
		for (String test : fixtureTests)
		{
			if (revisedTests.contains(test))
				continue;
			// The fixture changes the test's workspace, so its lint starts again; its check failures stay
			work.findings.remove(test);
			work.sound.remove(test);
			work.passed.remove(test);
			work.revisions.add(new LintRevision(number, test, cause(failures), difference(derived, revised, test)));
		}
		proposalRevision.ifPresent(work.proposalRevisions::add);
		if (!revisedTests.isEmpty())
		{
			// The corrected tests' evaluated checks run while this call still holds them, before the proposal is kept
			Optional<Outcome> pause = check(revised, work, checks, revisedTests);
			if (pause.isPresent())
			{
				// The round's result stays kept and nothing that it changed is stored, so that the next call
				// replays the round and runs the evaluated checks that the pause held back
				return save(new Work(before), pause.get());
			}
		}
		if (revised != derived)
		{
			// A test that the round did not revise keeps its evaluated report, such as one that received a fixture
			Map<String, DerivedProposal.TestReport> reports = new LinkedHashMap<>(derived.evaluatedReports());
			for (Map.Entry<String, DerivedProposal.TestReport> entry : checks.reports().entrySet())
			{
				if (revisedTests.contains(entry.getKey()))
					reports.put(entry.getKey(), entry.getValue());
			}
			revised = revised.withEvaluatedReports(reports);
			inputs.proposals().store(revised);
		}
		inputs.sessions().ended(completed);
		work.pending = endings;
		work.announced = false;
		save(work);
		return revised;
	}

	/**
	 * Ends a round that found that no test can take a required trial path without a persistent write, which makes
	 * prompt certification unavailable. The round leaves no ending, and its session's result is discarded.
	 *
	 * @param completed the round's session
	 * @param result    the round's result for the proposal
	 * @param work      the lint state, which this method updates
	 * @return the outcome
	 * @throws IOException if the session's usage or the state cannot be stored
	 */
	private Outcome unavailable(SessionResult.Completed completed, ProposalResult result, Work work)
		throws IOException
	{
		inputs.sessions().ended(completed);
		work.announced = false;
		save(work);
		return new Outcome.Unavailable("Lint: no prompt test can take a required trial path without a persistent " +
			"write outside the trial copy, so prompt certification is unavailable: " + sentence(result.reasons()));
	}

	/**
	 * Returns the evidence of a test's findings.
	 *
	 * @param test     the test
	 * @param findings the test's findings
	 * @param result   the test's lint trials, or {@code null} if it has none
	 * @return the evidence of each finding, in order
	 */
	private static List<FindingEvidence> evidence(PromptTest test, List<LintFinding> findings, LintResult result)
	{
		List<FindingEvidence> evidence = new ArrayList<>();
		List<TestCase> testCases = test.allTestCases();
		for (LintFinding finding : findings)
		{
			List<TrialEvidence> trials = new ArrayList<>();
			if (result != null)
			{
				for (int position : finding.trials())
				{
					LintTrial trial = result.trial(position).orElse(null);
					if (trial == null)
						continue;
					List<String> replies = new ArrayList<>();
					for (List<String> turn : trial.session().responses())
						replies.add(String.join("\n", turn));
					StringJoiner activity = new StringJoiner("\n").setEmptyValue("No tool calls.");
					for (ToolCall call : trial.session().toolCalls())
						activity.add(call.tool() + ": " + call.command());
					trials.add(new TrialEvidence(Math.max(0, testCases.indexOf(trial.testCase())),
						trial.testCase().expectedOutcome(), trial.role(), replies, activity.toString(), trial.record()));
				}
			}
			evidence.add(new FindingEvidence(finding, trials));
		}
		return evidence;
	}

	/**
	 * Returns the failures and flags that a round repaired for a test, as the proposal lists them.
	 *
	 * @param lint what lint found about the test
	 * @return the failures and flags with their evidence
	 */
	private static String cause(TestLint lint)
	{
		StringJoiner cause = new StringJoiner(" ");
		for (LintFailure failure : lint.failures())
			cause.add(sentence("The " + failure.check() + " check failed: " + failure.evidence()));
		for (LintFinding finding : lint.findings())
			cause.add(sentence("Lint trials showed: " + finding.reason()));
		return cause.toString();
	}

	/**
	 * Returns why the proposal's lint trials could not run, as the revision of a test that received a disposable
	 * fixture lists it.
	 *
	 * @param failures the failures of the proposal's trial check
	 * @return the failures with their evidence
	 */
	private static String cause(List<TrialCheckFailure> failures)
	{
		StringJoiner cause = new StringJoiner(" ");
		for (TrialCheckFailure failure : failures)
			cause.add(sentence("The proposal's lint trials could not run: " + failure.evidence()));
		return cause.toString();
	}

	/**
	 * Returns the change that a round made to the whole proposal, as the proposal lists it.
	 *
	 * @param number   the round's number
	 * @param failures the failures of the proposal's trial check that the round repaired
	 * @param derived  the proposal before the round
	 * @param result   the round's result for the proposal
	 * @return the change, or empty if the round changed neither the dependents nor the scope conditions
	 */
	private static Optional<ProposalRevision> proposalRevision(int number, List<TrialCheckFailure> failures,
		DerivedProposal derived, ProposalResult result)
	{
		List<RemovedCondition> removed = new ArrayList<>();
		for (Map.Entry<Integer, List<Path>> entry : result.removed().entrySet())
		{
			ScopeCondition condition = derived.scopeConditions().get(entry.getKey());
			String shown = condition.outcome().label() + " (requirements " +
				String.join(", ", condition.requirementIds()) + "): " + condition.evidence();
			removed.add(new RemovedCondition(shown, entry.getValue().stream().map(PortablePaths::text).toList()));
		}
		if (result.dependents().isEmpty() && removed.isEmpty())
			return Optional.empty();
		return Optional.of(new ProposalRevision(number, cause(failures), result.dependents(), removed));
	}

	/**
	 * Returns the change that a round made to a test's files, as a unified diff.
	 *
	 * @param before the proposal before the round
	 * @param after  the proposal after the round
	 * @param test   the test's identifier
	 * @return the diff, empty if no file of the test changed
	 * @throws IOException if a file cannot be read
	 */
	private static String difference(DerivedProposal before, DerivedProposal after, String test) throws IOException
	{
		Path directory = before.contract().findTest(test).flatMap(PromptTest::draft).map(PromptTest.Draft::directory).
			orElse(null);
		if (directory == null)
			return "";
		Map<String, byte[]> earlier = files(before.draft().resolve(directory.toString()));
		Map<String, byte[]> later = files(after.draft().resolve(directory.toString()));
		Set<String> names = new TreeSet<>(earlier.keySet());
		names.addAll(later.keySet());
		List<FileDelta> deltas = new ArrayList<>();
		for (String name : names)
		{
			byte[] old = earlier.get(name);
			byte[] now = later.get(name);
			if (old != null && now != null && java.util.Arrays.equals(old, now))
				continue;
			FileContent oldContent = null;
			if (old != null)
				oldContent = new FileContent(old);
			FileContent newContent = null;
			if (now != null)
				newContent = new FileContent(now);
			deltas.add(new FileDelta(directory.resolve(name), oldContent, newContent, Set.of()));
		}
		if (deltas.isEmpty())
			return "";
		return UnifiedDiff.of(deltas);
	}

	/**
	 * Returns the regular files below a directory, following the links to files.
	 *
	 * @param directory the directory
	 * @return each file's bytes, by its path relative to the directory with {@code /} separators; empty if the
	 *   directory does not exist
	 * @throws IOException if a file cannot be read, or the directory holds more than 100,000 files, directories and
	 *                     links, or its files hold more than 256 MiB in all
	 */
	private static Map<String, byte[]> files(Path directory) throws IOException
	{
		Map<String, byte[]> files = new TreeMap<>();
		if (!Files.isDirectory(directory))
			return files;
		try
		{
			Map<Path, byte[]> contents = WorkspaceReadBudgetSecrets.getWorkspaceReadBudgetAccess().
				readFolderWithinLimits(new WorkspaceReadBudget(), directory, directory.toString());
			for (Map.Entry<Path, byte[]> content : contents.entrySet())
				files.put(content.getKey().toString().replace('\\', '/'), content.getValue());
		}
		catch (WorkspaceLimitException e)
		{
			throw new IOException(e.getMessage(), e);
		}
		return files;
	}

	/**
	 * Asks the contract author for new test cases of every test that passed lint and whose lint trials ran a held-out
	 * test case, and runs the checks that run no trial on the new set. A failed check, or validation that refuses the
	 * new set, leaves the test failing, for the repair loop.
	 *
	 * @param derived the proposal
	 * @param work    the lint state, which this method updates
	 * @return {@code null} if no test needs new test cases, the outcome that ends the call, or the proposal to lint
	 *   next: the one with the new test cases, or {@code derived} if validation refused them
	 * @throws IOException          if the store, the workspace or the session fails
	 * @throws InterruptedException if the thread is interrupted while it waits for the session
	 */
	private Object freshHeldOut(DerivedProposal derived, Work work) throws IOException, InterruptedException
	{
		Contract contract = derived.contract();
		Map<String, LintResult> ran = new LinkedHashMap<>();
		for (Map.Entry<String, LintResult> entry : work.trials.entrySet())
		{
			if (work.passed.contains(entry.getKey()) && contract.findTest(entry.getKey()).isPresent())
				ran.put(entry.getKey(), entry.getValue());
		}
		List<String> affected = FreshHeldOut.affected(contract, ran);
		if (affected.isEmpty())
			return null;
		FreshHeldOutProtocol.Fresh fresh = new FreshHeldOutProtocol.Fresh(derived, inputs.profiles(), affected);
		SessionRequest request = freshProtocol.request(promptSystem(), fresh);
		String reason = "";
		for (int attempt = 0; attempt <= FRESH_RETRIES; ++attempt)
		{
			SessionResult result = inputs.sessions().author(request, derived, "new held-out test cases",
				String.join(",", affected));
			if (!(result instanceof SessionResult.Completed completed))
			{
				Failure failure = Failure.of(result);
				if (failure.kind() == LintRepair.SessionFailure.INTERRUPTED)
				{
					return new Outcome.Running("The contract author's session for new test cases was interrupted. " +
						inputs.again() + " to start it again.");
				}
				reason = failure.reason();
				if (failure.kind() == LintRepair.SessionFailure.FINAL)
					break;
				continue;
			}
			DerivedProposal replaced;
			try
			{
				replaced = freshProtocol.result(completed, promptSystem(), fresh).proposal();
			}
			catch (InvalidProposalException e)
			{
				// Refused new test cases go to the repair loop as a failed check does
				inputs.sessions().ended(completed);
				for (Map.Entry<String, List<String>> entry : freshProtocol.problemsByTest(fresh, e.problems()).
					entrySet())
				{
					String test = entry.getKey();
					List<LintFailure> failures = new ArrayList<>();
					for (String problem : entry.getValue())
						failures.add(new LintFailure(test, LintCheck.NEW_TEST_CASES, problem));
					work.passed.remove(test);
					work.findings.remove(test);
					work.failures.put(test, failures);
				}
				save(work);
				return derived;
			}
			if (replaced.evaluatedReports().isEmpty())
				replaced = replaced.withEvaluatedReports(derived.evaluatedReports());
			LintOutcome checked = FreshHeldOut.check(inputs.checks(), replaced.contract(), inputs.layout());
			inputs.proposals().store(replaced);
			inputs.sessions().ended(completed);
			return switch (checked)
			{
				case LintOutcome.Paused paused -> save(work, paused(paused));
				case LintOutcome.Checked report ->
				{
					for (String test : affected)
					{
						List<LintFailure> failures = report.report().failures(test);
						if (!failures.isEmpty())
						{
							// The new set goes to the repair loop as any failure of a check does
							work.passed.remove(test);
							work.findings.remove(test);
							work.failures.put(test, failures);
						}
					}
					save(work);
					yield replaced;
				}
			};
		}
		return save(work, paused(PendingDecision.LintPaused.Kind.SESSION, "Lint paused: the contract author's " +
			"session for new test cases failed: " + sentence(reason) + " Choose `retry` to start it again, or " +
			"`stop`.", ""));
	}

	/**
	 * Writes the lint record of each of some tests that passed this lint, and deletes the project copies of its lint
	 * trials.
	 *
	 * @param derived the proposal
	 * @param work    the lint state
	 * @param tests   the tests whose records to write
	 * @throws IOException if a record cannot be written or a copy cannot be deleted
	 */
	private void record(DerivedProposal derived, Work work, Set<String> tests) throws IOException
	{
		if (tests.isEmpty())
			return;
		Contract contract = derived.contract();
		Map<String, Set<TestCase>> added = FreshHeldOut.added(contract, derived.replaced());
		for (PromptTest test : contract.tests())
		{
			String id = test.id();
			if (!tests.contains(id) || !work.passed.contains(id) || !work.failures.containsKey(id))
				continue;
			inputs.store().writeLintRecord(inputs.campaign(), id, record(contract, test,
				added.getOrDefault(id, Set.of())));
			LintResult result = work.trials.get(id);
			if (result != null)
				inputs.trials().release(result);
		}
	}

	/**
	 * Keeps the lint state.
	 *
	 * @param work the lint state
	 * @throws IOException if the state cannot be stored
	 */
	private void save(Work work) throws IOException
	{
		inputs.store().writeLintState(inputs.campaign(), work.state());
	}

	/**
	 * Keeps the lint state and returns an outcome.
	 *
	 * @param work    the lint state
	 * @param outcome the outcome
	 * @return {@code outcome}
	 * @throws IOException if the state cannot be stored
	 */
	private Outcome save(Work work, Outcome outcome) throws IOException
	{
		save(work);
		return outcome;
	}

	/**
	 * Returns the pause of a check of the whole pass.
	 *
	 * @param paused the check's outcome
	 * @return the pause
	 */
	private static Outcome.Paused paused(LintOutcome.Paused paused)
	{
		String message = paused.message();
		if (!message.startsWith("Lint paused"))
			message = "Lint paused: " + message + " Choose `retry` to check again, or `stop`.";
		return paused(PendingDecision.LintPaused.Kind.CHECKS, message, "");
	}

	/**
	 * Returns a pause.
	 *
	 * @param kind           why lint paused
	 * @param detail         the pause's message
	 * @param proposedChange the requirement change that a round proposed, or an empty string
	 * @return the pause
	 */
	private static Outcome.Paused paused(PendingDecision.LintPaused.Kind kind, String detail, String proposedChange)
	{
		return new Outcome.Paused(new PendingDecision.LintPaused(kind, detail, proposedChange));
	}

	/**
	 * Returns text that ends a sentence.
	 *
	 * @param text the text
	 * @return the text, with a period added unless it ends with one
	 */
	private static String sentence(String text)
	{
		String stripped = text.strip();
		if (stripped.endsWith(".") || stripped.endsWith("?") || stripped.endsWith("!"))
			return stripped;
		return stripped + ".";
	}

	/**
	 * Runs the contract author's sessions for lint and keeps the proposals that they change.
	 */
	interface Sessions
	{
		/**
		 * Runs a contract author session, or returns the result of the same session that an earlier call kept.
		 *
		 * @param request the session's request
		 * @param current the proposal that the session changes
		 * @param kind    the purpose of the session
		 * @param input   what distinguishes the session from others of its kind for the same proposal
		 * @return the result
		 * @throws IOException          if the session cannot be run or kept
		 * @throws InterruptedException if the thread is interrupted while it waits for the session
		 */
		SessionResult author(SessionRequest request, DerivedProposal current, String kind, String input)
			throws IOException, InterruptedException;

		/**
		 * Records a completed session's usage and discards what was kept to recover it.
		 *
		 * @param completed the session
		 * @throws IOException if the usage cannot be recorded
		 */
		void ended(SessionResult.Completed completed) throws IOException;

		/**
		 * Returns the evaluated checks of a corrected contract.
		 *
		 * @return the checks
		 * @throws IOException if the checks' directory cannot be created
		 */
		AssertionCheckRun checks() throws IOException;
	}

	/**
	 * Keeps a proposal that lint changed.
	 */
	@FunctionalInterface
	interface Proposals
	{
		/**
		 * Keeps the proposal, as the campaign's stored proposal or test revision.
		 *
		 * @param proposal the proposal
		 * @throws IOException if the proposal cannot be stored
		 */
		void store(DerivedProposal proposal) throws IOException;
	}

	/**
	 * Stages the prompt system that the contract author's sessions work in.
	 */
	@FunctionalInterface
	interface Staging
	{
		/**
		 * Stages the prompt system.
		 *
		 * @return the directory
		 * @throws IOException if the prompt system cannot be staged
		 */
		Path stage() throws IOException;
	}

	/**
	 * Returns the evaluator version of the harness that lints a test, which its lint record holds.
	 */
	@FunctionalInterface
	interface EvaluatorVersions
	{
		/**
		 * Returns the evaluator version.
		 *
		 * @param contract the contract
		 * @param test     the test's identifier
		 * @return the version
		 */
		int of(Contract contract, String test);
	}

	/**
	 * Checks that a proposal's lint trials can run, and returns what they run on.
	 */
	interface TrialCheck
	{
		/**
		 * Returns why a proposal's lint trials cannot run: each scope condition that makes a required trial path
		 * write outside the trial copy, and the dependents that control trials cannot remove.
		 *
		 * @param proposal the proposal
		 * @return the failures, in order; empty if the lint trials can run
		 * @throws IOException if a file that the check reads cannot be read
		 */
		List<TrialCheckFailure> failures(DerivedProposal proposal) throws IOException;

		/**
		 * Returns what a proposal's lint trials run on.
		 *
		 * @param proposal a proposal whose lint trials can run
		 * @return the sources
		 * @throws IOException if a source cannot be read
		 */
		LintSources sources(DerivedProposal proposal) throws IOException;
	}

	/**
	 * What the flow works with.
	 *
	 * @param json           the JSON mapper
	 * @param schema         the proposal schema
	 * @param contractAuthor the contract author's protocol
	 * @param store          the campaign store
	 * @param campaign       the campaign's identifier
	 * @param root           the project root
	 * @param target         the campaign's target, relative to the project
	 * @param staging        stages the prompt system that the contract author's sessions work in
	 * @param profiles       the profile evidence that the proposal was derived with
	 * @param checks         the checks that run no trial
	 * @param layout         where the campaign keeps held-out content
	 * @param trials         runs the lint trials
	 * @param trialCheck     checks that a proposal's lint trials can run, and returns what they run on
	 * @param slice          the command's time bound, or {@code null} if lint runs until it ends
	 * @param evaluatorVersions  returns the evaluator version of the harness that lints a test
	 * @param sessions       runs the contract author's sessions
	 * @param proposals      keeps a proposal that lint changed
	 * @param again          the instruction that runs the command again, without the final period
	 */
	record Inputs(JsonMapper json, com.holdmyspot.cat.common.optimizer.contract.ProposalSchema schema,
		com.holdmyspot.cat.common.optimizer.proposal.ContractAuthorProtocol contractAuthor, CampaignStore store,
		String campaign, Path root, Path target, Staging staging, ProfileEvidence profiles, LintChecks checks,
		HeldOutLayout layout, LintTrials trials, TrialCheck trialCheck, PilotSlice slice,
			EvaluatorVersions evaluatorVersions,
		Sessions sessions, Proposals proposals, String again)
	{
	}

	/**
	 * The state after the checks of the call that derived a proposal.
	 *
	 * @param state the lint state
	 * @param pause the pause if held-out content is exposed or the cap does not calibrate, or {@code null}
	 */
	record Checked(LintState state, Outcome pause)
	{
	}

	/**
	 * How far a call linted.
	 */
	sealed interface Outcome
	{
		/**
		 * Every test passed lint.
		 *
		 * @param proposal the proposal, with every change that lint made
		 */
		record Passed(DerivedProposal proposal) implements Outcome
		{
		}

		/**
		 * Lint goes on in the next call: the slice ended, or a repair round is announced.
		 *
		 * @param notice what the user is told
		 */
		record Running(String notice) implements Outcome
		{
		}

		/**
		 * Lint waits for the user's choice.
		 *
		 * @param decision the pause
		 */
		record Paused(PendingDecision.LintPaused decision) implements Outcome
		{
		}

		/**
		 * A repair round found that no test can take a required trial path without a persistent write, so
		 * prompt certification is unavailable.
		 *
		 * @param notice what the user is told
		 */
		record Unavailable(String notice) implements Outcome
		{
		}
	}

	/**
	 * How a session ended without a result.
	 *
	 * @param kind   the kind of failure
	 * @param reason why the session ended
	 */
	private record Failure(LintRepair.SessionFailure kind, String reason)
	{
		/**
		 * Classifies a session that did not complete.
		 *
		 * @param result the session's result
		 * @return the failure
		 */
		static Failure of(SessionResult result)
		{
			return switch (result)
			{
				case SessionResult.Interrupted _ -> new Failure(LintRepair.SessionFailure.INTERRUPTED,
					"The session was interrupted.");
				case SessionResult.Failed failed -> new Failure(LintRepair.SessionFailure.REPEATABLE,
					"The session did not complete: " + sentence(failed.reason()));
				case SessionResult.LaunchRefused refused -> new Failure(LintRepair.SessionFailure.REPEATABLE,
					"The session did not start. " + sentence(refused.reason()));
				case SessionResult.Refused _ -> new Failure(LintRepair.SessionFailure.REPEATABLE,
					"The provider refused the session.");
				case SessionResult.RateLimited _ -> new Failure(LintRepair.SessionFailure.REPEATABLE,
					"The provider rejected the session because of a rate limit.");
				case SessionResult.Completed _ -> throw new IllegalArgumentException("The session completed");
			};
		}
	}

	/**
	 * The lint state while a call changes it.
	 */
	private static final class Work
	{
		private final Map<String, List<String>> changed;
		private final Map<String, List<LintFailure>> failures;
		private Map<String, LintResult> trials;
		private final Map<String, List<LintFinding>> findings;
		private final Map<String, String> sound;
		private final Set<String> passed;
		private LintRepair repair;
		private boolean announced;
		private List<LintRound> pending;
		private final List<LintRevision> revisions;
		private List<TrialCheckFailure> trialCheck;
		private final List<ProposalRevision> proposalRevisions;
		private Set<String> matched = Set.of();

		/**
		 * Starts from a stored state.
		 *
		 * @param state the state
		 */
		Work(LintState state)
		{
			this.changed = new LinkedHashMap<>(state.changed());
			this.failures = new LinkedHashMap<>(state.failures());
			this.trials = new LinkedHashMap<>(state.trials());
			this.findings = new LinkedHashMap<>(state.findings());
			this.sound = new LinkedHashMap<>(state.sound());
			this.passed = new LinkedHashSet<>(state.passed());
			this.repair = state.repair();
			this.announced = state.announced();
			this.pending = state.pending();
			this.revisions = new ArrayList<>(state.revisions());
			this.trialCheck = state.trialCheck();
			this.proposalRevisions = new ArrayList<>(state.proposalRevisions());
		}

		/**
		 * Drops what the state holds about tests that the contract does not have.
		 *
		 * @param contract the contract
		 */
		void retain(Contract contract)
		{
			Set<String> tests = new HashSet<>();
			for (PromptTest test : contract.tests())
				tests.add(test.id());
			for (Collection<String> keys : List.of(changed.keySet(), failures.keySet(), trials.keySet(),
				findings.keySet(), sound.keySet(), passed))
			{
				keys.retainAll(tests);
			}
		}

		/**
		 * Starts a changed test's lint again; its lint trials are kept so that unchanged ones can be reused.
		 *
		 * @param test the test's identifier
		 */
		void restart(String test)
		{
			failures.remove(test);
			findings.remove(test);
			sound.remove(test);
			passed.remove(test);
		}

		/**
		 * Returns the state as it stands.
		 *
		 * @return the state
		 */
		LintState state()
		{
			return new LintState(changed, failures, trials, findings, sound, passed, repair, announced, pending,
				revisions, trialCheck, proposalRevisions);
		}
	}
}
