package com.holdmyspot.cat.common.optimizer.execution.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static org.testng.Assert.expectThrows;

import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.Yielding;
import com.holdmyspot.cat.common.optimizer.contract.EvidenceScope;
import com.holdmyspot.cat.common.optimizer.execution.EvaluatorSelection;
import com.holdmyspot.cat.common.optimizer.execution.EvaluatorSelectionResult;
import com.holdmyspot.cat.common.optimizer.execution.EvaluatorTrial;
import com.holdmyspot.cat.common.optimizer.execution.ParallelWindow;
import com.holdmyspot.cat.common.optimizer.execution.RecordedSelectionSessions;
import com.holdmyspot.cat.common.optimizer.execution.SelectionSessions;
import com.holdmyspot.cat.common.optimizer.execution.TunedAssertionCache;
import com.holdmyspot.cat.common.optimizer.port.SessionRequest;
import com.holdmyspot.cat.common.optimizer.port.SessionResult;
import com.holdmyspot.cat.common.optimizer.port.SessionRole;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Tests that evaluator selection checks every trial that the contract author wrote before any evaluator session of the
 * trial's set starts, and that the first evaluator sessions of a set cover one trial of each class, so that a failure
 * that every trial of a class shares surfaces after a few sessions and not after dozens.
 */
public final class SelectionPreflightTest
{
	private static final Pattern TRIAL = Pattern.compile("\\[t(\\d+)] Reply");
	private static final String ALTERED_TEXT = "Altered condition";
	private static final int WINDOW = 4;
	private final SelectionFixture fixture = new SelectionFixture();

	/**
	 * What a test needs to run selection once.
	 *
	 * @param project the staged project
	 * @param author  the contract author's directory
	 * @param scratch the scratch directory
	 * @param root    the directory that holds the others
	 */
	private record Work(Path project, Path author, Path scratch, Path root)
	{
	}

	/**
	 * The sessions of an assertion evaluator, which remember the order in which their places were decided.
	 */
	private static final class Recording implements SelectionSessions
	{
		private final SelectionSessions delegate;
		private final List<SessionRequest> reserved = new ArrayList<>();

		/**
		 * Creates the sessions.
		 *
		 * @param delegate runs each session
		 */
		Recording(SelectionSessions delegate)
		{
			this.delegate = delegate;
		}

		@Override
		public SessionResult run(SessionRequest request) throws IOException, InterruptedException
		{
			return delegate.run(request);
		}

		@Override
		public Reserved reserve(SessionRequest request)
		{
			synchronized (reserved)
			{
				reserved.add(request);
			}
			return () -> delegate.run(request);
		}

		/**
		 * Returns the numbers of the trials that the assertion evaluator sessions of the trial sets read, in the order
		 * in which the sessions were placed. The sessions of the wording sensitivity check are left out.
		 *
		 * @return the numbers
		 */
		List<Integer> trialNumbers()
		{
			List<Integer> numbers = new ArrayList<>();
			synchronized (reserved)
			{
				for (SessionRequest request : reserved)
				{
					String turn = request.turns().getFirst();
					if (request.role() == SessionRole.EVALUATOR && !turn.contains(ALTERED_TEXT))
						numbers.add(trialNumber(turn));
				}
			}
			return numbers;
		}
	}

	/**
	 * Creates the test.
	 */
	public SelectionPreflightTest()
	{
	}

	/**
	 * Returns the windows that the order of the first sessions is checked with.
	 *
	 * @return the windows' sizes
	 */
	@DataProvider(name = "windows")
	public Object[][] windows()
	{
		return new Object[][]
			{
				{1},
				{WINDOW}
			};
	}

	/**
	 * An evaluator trial of an actions assertion whose project change leaves the project through a link of the staged
	 * project is refused when the trial set is read, before any assertion evaluator session starts, with the notice that
	 * staging the trial gave.
	 *
	 * @throws IOException          if a directory fails
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test
	public void unstageableTuningTrialFailsEarly() throws IOException, InterruptedException
	{
		// Requirement: R-L42
		SelectionScript script = script().authoring(output -> leaving(fixture.withStory(output)));
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Work work = work(cleanup.add(Files.createTempDirectory("selection-preflight")));
			Path outside = Files.createDirectory(work.root().resolve("outside"));
			Files.createSymbolicLink(work.project().resolve("linked"), outside);

			IOException e = expectThrows(IOException.class, () -> select(work, ParallelWindow.serial(), script, script,
				EvidenceScope.ACTIONS, Optional.empty()));

			requireThat(e.getMessage(), "message").isEqualTo("The evaluator trial 't44' changes 'linked/evil.md', " +
				"which leaves the project");
			requireThat(evaluations(script), "evaluatorSessions").isEqualTo(0);
			requireThat(script.requests(SessionRole.EVALUATOR_TRIALS_AUTHOR).size(), "authorSessions").isEqualTo(1);
			requireThat(Files.exists(outside.resolve("evil.md")), "outsideWritten").isFalse();
		}
	}

	/**
	 * An evaluator trial of assertion certification that cannot be staged is refused when its set is read: the set's
	 * wording sensitivity check and its evaluations do not start, and the sessions that did run are those of the
	 * assertion tuning trials and of their own check.
	 *
	 * @throws IOException          if a directory fails
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test
	public void unstageableFullSetTrialFailsEarly()
		throws IOException, InterruptedException
	{
		// Requirement: R-L42
		SelectionScript script = script().authoring(fixture::withStory).
			certifying(output -> leaving(fixture.withStory(output)));
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Work work = work(cleanup.add(Files.createTempDirectory("selection-preflight")));
			Path outside = Files.createDirectory(work.root().resolve("outside"));
			Files.createSymbolicLink(work.project().resolve("linked"), outside);

			IOException e = expectThrows(IOException.class, () -> select(work, ParallelWindow.serial(), script, script,
				EvidenceScope.ACTIONS, Optional.empty()));

			requireThat(e.getMessage(), "message").contains("changes 'linked/evil.md', which leaves the project");
			// Each assertion tuning trial twice, then each of them once under each of the two altered texts
			requireThat(evaluations(script), "evaluatorSessions").isEqualTo(4 * SelectionFixture.TRIALS);
		}
	}

	/**
	 * A tuned-assertion cache whose trial answers another number of turns than the prompt test has is refused when the
	 * cache is read, before any session starts.
	 *
	 * @throws IOException          if a directory fails
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test
	public void cachedTrialOfAnotherTurnCountIsRefused() throws IOException, InterruptedException
	{
		// Requirement: R-L42
		SelectionScript first = script();
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Work work = work(cleanup.add(Files.createTempDirectory("selection-preflight")));
			EvaluatorSelectionResult tuned = select(work, ParallelWindow.serial(), first, first, EvidenceScope.RESPONSE,
				Optional.empty());
			TunedAssertionCache cache = tuned.cache();
			List<EvaluatorTrial> trials = new ArrayList<>(cache.trials());
			EvaluatorTrial trial = trials.getFirst();
			List<List<String>> responses = List.of(trial.responses().getFirst(), trial.responses().getFirst());
			trials.set(0, new EvaluatorTrial(trial.id(), trial.testCase(), trial.trialClass(), trial.kind(),
				trial.expectedVerdict(), trial.intent(), responses, trial.story(), trial.projectChanges()));
			TunedAssertionCache damaged = new TunedAssertionCache(cache.assertionId(), cache.identity(), trials,
				cache.entries());
			SelectionScript second = script();
			Work again = work(cleanup.add(Files.createTempDirectory("selection-preflight")));

			IOException e = expectThrows(IOException.class, () -> select(again, ParallelWindow.serial(), second, second,
				EvidenceScope.RESPONSE, Optional.of(damaged)));

			requireThat(e.getMessage(), "message").contains("'" + trial.id() + "' has 2 turns of trial_response, but " +
				"the prompt test has 1");
			requireThat(second.everything.size(), "sessions").isEqualTo(0);
		}
	}

	/**
	 * The first evaluator sessions of the assertion tuning trials read one trial of each class, each in its two sessions,
	 * however the author ordered the trials, and the other trials follow in the order in which the author wrote them.
	 *
	 * @param size the window's size
	 * @throws IOException          if a directory fails
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(dataProvider = "windows")
	public void tuningStartsWithOneTrialOfEachClass(int size) throws IOException, InterruptedException
	{
		// Requirement: R-L43
		SelectionScript script = script().authoring(fixture::byClass);
		Recording evaluators = new Recording(script);
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Work work = work(cleanup.add(Files.createTempDirectory("selection-preflight")));

			EvaluatorSelectionResult result = select(work, new ParallelWindow(size), script, evaluators,
				EvidenceScope.RESPONSE, Optional.empty());

			List<Integer> numbers = evaluators.trialNumbers();
			int classes = fixture.classes().size();
			List<Integer> first = numbers.subList(0, 2 * classes);
			Set<String> read = new HashSet<>();
			for (int i = 0; i < first.size(); i += 2)
			{
				requireThat(first.get(i + 1), "secondSession").isEqualTo(first.get(i));
				read.add(fixture.classes().get(first.get(i) % classes));
			}
			requireThat(read, "classesOfTheFirstSessions").isEqualTo(new HashSet<>(fixture.classes()));
			List<Integer> rest = new ArrayList<>();
			for (int i = 2 * classes; i < 2 * SelectionFixture.TRIALS; i += 2)
				rest.add(numbers.get(i));
			List<Integer> expected = new ArrayList<>();
			for (EvaluatorTrial trial : result.trials())
				expected.add(Integer.parseInt(trial.id().substring(1)));
			expected.removeAll(first.stream().distinct().toList());
			requireThat(rest, "restInAuthorOrder").isEqualTo(expected);
			// No session is added: each trial is read twice, and then the 59 trials of certification once each
			requireThat(numbers.size(), "sessions").isEqualTo(2 * SelectionFixture.TRIALS + 59);
			for (EvaluatorTrial trial : result.trials())
			{
				int number = Integer.parseInt(trial.id().substring(1));
				requireThat(Collections.frequency(numbers.subList(0, 2 * SelectionFixture.TRIALS), number), trial.id()).
					isEqualTo(2);
			}
		}
	}

	/**
	 * The first evaluations of a set of trials of assertion certification read one trial of each class, and every trial
	 * is still evaluated exactly once.
	 *
	 * @param size the window's size
	 * @throws IOException          if a directory fails
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(dataProvider = "windows")
	public void fullSetStartsWithEachClass(int size) throws IOException, InterruptedException
	{
		// Requirement: R-L43
		SelectionScript script = script().certifying(fixture::byClass);
		Recording evaluators = new Recording(script);
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Work work = work(cleanup.add(Files.createTempDirectory("selection-preflight")));

			select(work, new ParallelWindow(size), script, evaluators, EvidenceScope.RESPONSE, Optional.empty());

			List<Integer> numbers = evaluators.trialNumbers();
			int classes = fixture.classes().size();
			int tuning = 2 * SelectionFixture.TRIALS;
			requireThat(numbers.size(), "sessions").isEqualTo(tuning + 59);
			Set<String> read = new HashSet<>();
			for (int number : numbers.subList(tuning, tuning + classes))
				read.add(fixture.classes().get(number % 100 % classes));
			requireThat(read, "classesOfTheFirstEvaluations").isEqualTo(new HashSet<>(fixture.classes()));
			requireThat(new HashSet<>(numbers.subList(tuning, numbers.size())).size(), "trialsEvaluated").isEqualTo(59);
		}
	}

	/**
	 * An assertion evaluator that cannot give a verdict for the trials of one class fails the selection after the
	 * sessions of the first trial of each class, not after the sessions of every trial that comes before that class.
	 *
	 * @param size the window's size
	 * @throws IOException          if a directory fails
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(dataProvider = "windows")
	public void failingClassFailsAfterFewSessions(int size)
		throws IOException, InterruptedException
	{
		// Requirement: R-L43
		SelectionScript script = script().authoring(fixture::byClass);
		int classes = fixture.classes().size();
		SelectionSessions garbling = request ->
		{
			if (request.role() == SessionRole.EVALUATOR && trialNumber(request.turns().getFirst()) % classes ==
				classes - 1)
				return SelectionFixture.completed("This is not a verdict.");
			return script.run(request);
		};
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Work work = work(cleanup.add(Files.createTempDirectory("selection-preflight")));

			IOException e = expectThrows(IOException.class, () -> select(work, new ParallelWindow(size), script, garbling,
				EvidenceScope.RESPONSE, Optional.empty()));

			requireThat(e.getMessage(), "message").contains("does not decide the assertion");
			// The sessions before the failing class, and those that a window starts before it sees the failure
			requireThat(evaluations(script), "evaluatorSessions").isLessThanOrEqualTo(2 * classes + size);
		}
	}

	/**
	 * An answer that decides an assertion other than the one that the session was asked about is refused with a message
	 * that names the identifier that the answer used and the identifier that it had to use, and that says when a later
	 * run reads the refused verdict again.
	 *
	 * @throws IOException          if a directory fails
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test
	public void refusedVerdictNamesTheIdentifiers() throws IOException, InterruptedException
	{
		// Requirement: R-I210
		SelectionScript script = script().authoring(fixture::byClass);
		String wrongId = "some_other_assertion";
		SelectionSessions answering = request ->
		{
			if (request.role() != SessionRole.EVALUATOR)
				return script.run(request);
			ObjectNode item = fixture.json.createObjectNode().put("id", wrongId).put("verdict", "pass").
				put("rationale", "The evidence decides it.").putNull("behavior");
			ObjectNode message = fixture.json.createObjectNode();
			message.putArray("assertions").add(item);
			return SelectionFixture.completed(fixture.json.writeValueAsString(message));
		};
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Work work = work(cleanup.add(Files.createTempDirectory("selection-refusal")));
			Path journal = cleanup.add(Files.createTempDirectory("journal"));
			SelectionSessions recorded = new RecordedSelectionSessions(fixture.json, Yielding.fileReplacer(), journal,
				answering);

			IOException e = expectThrows(IOException.class, () -> select(work, new ParallelWindow(1), script, recorded,
				EvidenceScope.RESPONSE, Optional.empty()));

			String message = e.getMessage();
			requireThat(message, "message").contains("does not decide the assertion '" + SelectionFixture.ASSERTION_ID +
				"' exactly once").
				contains("the answer's item has id '" + wrongId + "', which is not an assertion decided in this session; " +
					"expected: '" + SelectionFixture.ASSERTION_ID + "'").
				contains("A later run reads this verdict again from ").
				contains(" only when its whole request is identical").
				doesNotContain("until that file is deleted");
		}
	}

	/**
	 * Returns the number of assertion evaluator sessions that a script ran.
	 *
	 * @param script the script
	 * @return the number
	 */
	private static int evaluations(SelectionScript script)
	{
		return (int) script.everything.stream().filter(request -> request.role() == SessionRole.EVALUATOR).count();
	}

	/**
	 * Returns the number of the trial that an assertion evaluator session reads.
	 *
	 * @param turn the session's turn
	 * @return the number
	 */
	private static int trialNumber(String turn)
	{
		Matcher matcher = TRIAL.matcher(turn);
		if (!matcher.find())
			throw new AssertionError("The evaluator request names no trial: " + turn);
		return Integer.parseInt(matcher.group(1));
	}

	/**
	 * Returns a script whose assertion evaluator reads each trial as its expected verdict.
	 *
	 * @return the script
	 */
	private SelectionScript script()
	{
		return new SelectionScript(fixture, evaluation -> SelectionFixture.expectedOf(evaluation.trial()),
			rewriting -> SelectionScript.rewriteAll(fixture, rewriting));
	}

	/**
	 * Gives the last trial of an author's output a project change that leaves the project through the link
	 * {@code linked}.
	 *
	 * @param output the output
	 * @return the output
	 */
	private ObjectNode leaving(ObjectNode output)
	{
		ArrayNode trials = (ArrayNode) output.get("trials");
		ObjectNode last = (ObjectNode) trials.get(trials.size() - 1);
		((ArrayNode) last.get("project_changes")).addObject().put("path", "linked/evil.md").put("content", "written");
		return output;
	}

	/**
	 * Creates the staged project and the directories of one selection.
	 *
	 * @param root an existing directory
	 * @return the directories
	 * @throws IOException if a directory cannot be created
	 */
	private static Work work(Path root) throws IOException
	{
		Path project = Files.createDirectory(root.resolve("project"));
		Files.writeString(project.resolve("notes.md"), "original");
		Files.writeString(project.resolve("old.md"), "to delete");
		Path author = Files.createDirectory(root.resolve("author"));
		Path scratch = Files.createDirectory(root.resolve("scratch"));
		return new Work(project, author, scratch, root);
	}

	/**
	 * Runs selection of the fixture's assertion with one harness.
	 *
	 * @param work       the directories
	 * @param window     the window
	 * @param author     runs the contract author's sessions
	 * @param evaluators runs the assertion evaluator's sessions
	 * @param scope      the assertion's evidence scope
	 * @param stored     the tuned-assertion cache of an earlier campaign
	 * @return the result
	 * @throws IOException          if a session does not complete or a directory fails
	 * @throws InterruptedException if the test is interrupted
	 */
	private EvaluatorSelectionResult select(Work work, ParallelWindow window, SelectionSessions author,
		SelectionSessions evaluators, EvidenceScope scope, Optional<TunedAssertionCache> stored)
		throws IOException, InterruptedException
	{
		EvaluatorSelection selection = new EvaluatorSelection(fixture.json, SelectionFixture.AUTHORING, fixture.split,
			author, List.of(fixture.harness("claude", fixture.tiers, evaluators, work.root())), fixture.clock, window);
		return selection.select(fixture.test, fixture.evaluated(SelectionFixture.ORIGINAL_TEXT, scope), work.project(),
			work.author(), work.scratch(), stored);
	}
}
