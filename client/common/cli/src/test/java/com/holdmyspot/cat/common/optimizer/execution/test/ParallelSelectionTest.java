package com.holdmyspot.cat.common.optimizer.execution.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.Yielding;
import com.holdmyspot.cat.common.optimizer.execution.EvaluatorSelection;
import com.holdmyspot.cat.common.optimizer.execution.EvaluatorSelectionResult;
import com.holdmyspot.cat.common.optimizer.execution.ParallelWindow;
import com.holdmyspot.cat.common.optimizer.execution.RecordedSelectionSessions;
import com.holdmyspot.cat.common.optimizer.execution.SelectionHarness;
import com.holdmyspot.cat.common.optimizer.execution.SelectionSessions;
import com.holdmyspot.cat.common.optimizer.port.SessionRequest;
import com.holdmyspot.cat.common.optimizer.port.SessionResult;
import com.holdmyspot.cat.common.optimizer.port.SessionRole;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import tools.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;

/**
 * Tests that evaluator selection runs the sessions that do not depend on one another side by side, up to its window,
 * and that it records, decides and fails as it does when it runs them one at a time.
 */
public final class ParallelSelectionTest
{
	private static final Duration PATIENCE = Duration.ofSeconds(5);
	private static final int WINDOW = 4;
	private final SelectionFixture fixture = new SelectionFixture();

	/**
	 * How the fake assertion evaluator reads the evaluator trials and the altered texts. No verdict depends on how many
	 * sessions read the same trial before, so the order in which sessions run side by side changes none of them.
	 *
	 * @param name      names the scenario
	 * @param evaluator decides the verdict on a trial
	 * @param altering  decides the verdict on an altered text, or {@code null} for the script's default
	 * @param authoring changes the trials that the author writes, for the assertion tuning trials and for each set of
	 *                  trials of assertion certification
	 */
	private record Scenario(String name, SelectionScript.Evaluator evaluator, SelectionScript.AlteredEvaluator altering,
		UnaryOperator<ObjectNode> authoring)
	{
		/**
		 * Creates a scenario in which the author writes its trials in the order that the fixture gives them.
		 *
		 * @param name      names the scenario
		 * @param evaluator decides the verdict on a trial
		 * @param altering  decides the verdict on an altered text, or {@code null} for the script's default
		 */
		Scenario(String name, SelectionScript.Evaluator evaluator, SelectionScript.AlteredEvaluator altering)
		{
			this(name, evaluator, altering, UnaryOperator.identity());
		}

		@Override
		public String toString()
		{
			return name;
		}
	}

	/**
	 * What one run of selection leaves behind.
	 *
	 * @param result   the selection's result
	 * @param journal  the content of each recorded session, by file name
	 * @param sessions the sessions that ran, as text, sorted
	 */
	private record Outcome(EvaluatorSelectionResult result, Map<String, String> journal, List<String> sessions)
	{
	}

	/**
	 * Creates the test.
	 */
	public ParallelSelectionTest()
	{
	}

	/**
	 * Returns the scenarios whose results a parallel run must match.
	 *
	 * @return the scenarios
	 */
	@DataProvider(name = "scenarios")
	public Object[][] scenarios()
	{
		return new Object[][]
			{
				{agreeing()},
				{new Scenario("the cheapest tier disagrees on some trials", evaluation ->
				{
					String expected = SelectionFixture.expectedOf(evaluation.trial());
					if (evaluation.model().equals("model-low") && evaluation.trial() % 7 == 0)
						return SelectionFixture.opposite(expected);
					return expected;
				}, null)},
				{new Scenario("only the xhigh tier agrees", evaluation ->
				{
					String expected = SelectionFixture.expectedOf(evaluation.trial());
					if (evaluation.model().equals("model-xhigh"))
						return expected;
					return SelectionFixture.opposite(expected);
				}, null)},
				{new Scenario("an altered text changes no verdict",
					evaluation -> SelectionFixture.expectedOf(evaluation.trial()),
					evaluation -> SelectionFixture.expectedOf(evaluation.trial()))},
				{byClass()}
			};
	}

	/**
	 * Returns the scenario in which every tier reads each trial as its expected verdict and the author writes the
	 * trials class by class, so that the first trials of a set are all of one class.
	 *
	 * @return the scenario
	 */
	private Scenario byClass()
	{
		return new Scenario("the author writes the trials class by class",
			evaluation -> SelectionFixture.expectedOf(evaluation.trial()), null, fixture::byClass);
	}

	/**
	 * Returns the sizes of the window that a stopped selection resumes with.
	 *
	 * @return the sizes
	 */
	@DataProvider(name = "windowSizes")
	public Object[][] windowSizes()
	{
		return new Object[][]
			{
				{1},
				{WINDOW}
			};
	}

	/**
	 * Returns the scenario in which every tier reads each trial as its expected verdict.
	 *
	 * @return the scenario
	 */
	private static Scenario agreeing()
	{
		return new Scenario("every tier agrees", evaluation -> SelectionFixture.expectedOf(evaluation.trial()), null);
	}

	/**
	 * Sessions that do not depend on one another run side by side, and no more of them run at once than the window
	 * allows. The probe holds the first four assertion evaluator sessions until all four have started, so a run that
	 * starts them one at a time times out instead.
	 *
	 * @throws IOException          if a session or a directory fails
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test
	public void sessionsRunSideBySideUpToTheWindow() throws IOException, InterruptedException
	{
		// Requirement: R-L40
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Rig rig = new Rig(cleanup.add(Files.createTempDirectory("parallel-selection")));
			SelectionScript script = script(agreeing());
			ConcurrencyProbe probe = new ConcurrencyProbe(script, SessionRole.EVALUATOR, WINDOW, PATIENCE);

			EvaluatorSelectionResult result = rig.select(new ParallelWindow(WINDOW), probe);

			requireThat(probe.highest(), "highest").isEqualTo(WINDOW);
			requireThat(result.harnesses().getFirst().evaluator().model(), "evaluator").isEqualTo("model-low");
		}
	}

	/**
	 * A window of size one runs one session at a time, as selection did before it had a window.
	 *
	 * @throws IOException          if a session or a directory fails
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test
	public void windowOfOneRunsOneSessionAtATime() throws IOException, InterruptedException
	{
		// Requirement: R-L40
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Rig rig = new Rig(cleanup.add(Files.createTempDirectory("parallel-selection")));
			SelectionScript script = script(agreeing());
			ConcurrencyProbe probe = new ConcurrencyProbe(script, SessionRole.EVALUATOR, 1, PATIENCE);

			rig.select(ParallelWindow.serial(), probe);

			requireThat(probe.highest(), "highest").isEqualTo(1);
		}
	}

	/**
	 * A run that uses a window decides, records and counts what a run that uses one session at a time does: the same
	 * result, the same recorded sessions in the same places, and the same sessions.
	 *
	 * @param scenario how the fake assertion evaluator reads the trials
	 * @throws IOException          if a session or a directory fails
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(dataProvider = "scenarios")
	public void parallelRunMatchesSerialRun(Scenario scenario) throws IOException, InterruptedException
	{
		// Requirement: R-L41, R-L44
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Rig rig = new Rig(cleanup.add(Files.createTempDirectory("parallel-selection")));
			Outcome serial = rig.outcome(ParallelWindow.serial(), scenario);
			Outcome parallel = rig.outcome(new ParallelWindow(WINDOW), scenario);

			requireThat(parallel.result(), "result").isEqualTo(serial.result());
			requireThat(parallel.journal(), "journal").isEqualTo(serial.journal());
			requireThat(parallel.sessions(), "sessions").isEqualTo(serial.sessions());
			requireThat(serial.journal().isEmpty(), "serialJournalIsEmpty").isFalse();
		}
	}

	/**
	 * A session that does not complete ends the selection with the failure that a run of one session at a time throws,
	 * which names the first trial in order whose session failed.
	 *
	 * @throws IOException          if a directory fails
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test
	public void failedSessionEndsWithTheSerialFailure() throws IOException, InterruptedException
	{
		// Requirement: R-L41
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Rig rig = new Rig(cleanup.add(Files.createTempDirectory("parallel-selection")));
			String serial = failureOf(rig, ParallelWindow.serial());
			String parallel = failureOf(rig, new ParallelWindow(WINDOW));

			requireThat(serial, "serial").contains("'t7'");
			requireThat(parallel, "parallel").isEqualTo(serial);
		}
	}

	/**
	 * A selection that stopped part-way through, with sessions running side by side, continues at the first session that
	 * is not recorded: none of the sessions that completed runs again, none is recorded twice, and the result and the
	 * record are those of a selection that was not stopped.
	 *
	 * @throws IOException          if a session or a directory fails
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test
	public void stoppedRunResumesWithoutRepeats() throws IOException, InterruptedException
	{
		// Requirement: R-L41
		resumeAfterStop(agreeing(), WINDOW, 60);
	}

	/**
	 * A selection that stopped among its first sessions, which are those of one trial of each class, continues at the
	 * first session that is not recorded: none of the sessions that completed runs again, none is recorded twice, and
	 * the result and the record are those of a selection that was not stopped, as for trials that the author wrote class
	 * by class.
	 *
	 * @param size the window's size
	 * @throws IOException          if a session or a directory fails
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(dataProvider = "windowSizes")
	public void runStoppedInItsFirstSessionsResumes(int size) throws IOException, InterruptedException
	{
		// Requirement: R-L44
		resumeAfterStop(byClass(), size, 4);
	}

	/**
	 * Runs a selection that stops after some sessions have completed, runs it again from its record, and requires that
	 * the two runs together did what a selection that was not stopped does.
	 *
	 * @param scenario how the fake assertion evaluator reads the trials
	 * @param size     the window's size
	 * @param stopAt   the number of completed sessions after which every further session fails
	 * @throws IOException          if a session or a directory fails
	 * @throws InterruptedException if the test is interrupted
	 */
	private void resumeAfterStop(Scenario scenario, int size, int stopAt) throws IOException, InterruptedException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Rig rig = new Rig(cleanup.add(Files.createTempDirectory("parallel-selection")));
			Outcome whole = rig.outcome(ParallelWindow.serial(), scenario);
			rig.clear();
			SelectionScript script = script(scenario);
			AtomicInteger completed = new AtomicInteger();
			SelectionSessions stopping = request ->
			{
				if (completed.get() >= stopAt)
					return new SessionResult.Failed("The driver was asked to stop.", List.of());
				SessionResult result = script.run(request);
				completed.incrementAndGet();
				return result;
			};
			boolean stopped = false;
			try
			{
				rig.select(new ParallelWindow(size), stopping);
			}
			catch (IOException _)
			{
				stopped = true;
			}
			requireThat(stopped, "stopped").isTrue();
			int recorded = rig.journal().size();
			requireThat(recorded, "recordedByTheStoppedRun").isEqualTo(script.everything.size());
			requireThat(recorded < whole.journal().size(), "stoppedMidway").isTrue();

			EvaluatorSelectionResult resumed = rig.select(new ParallelWindow(size), script);

			requireThat(script.everything.size(), "sessionsOfBothRuns").isEqualTo(whole.journal().size());
			requireThat(rig.journal(), "journal").isEqualTo(whole.journal());
			requireThat(resumed, "result").isEqualTo(whole.result());
		}
	}

	/**
	 * Runs selection with a window and returns the message of the failure when the assertion evaluator sessions of the
	 * trial {@code t7} do not complete.
	 *
	 * @param rig    the rig
	 * @param window the window
	 * @return the message
	 * @throws IOException          if a directory fails
	 * @throws InterruptedException if the test is interrupted
	 */
	private String failureOf(Rig rig, ParallelWindow window) throws IOException, InterruptedException
	{
		rig.clear();
		SelectionScript script = script(agreeing());
		SelectionSessions failing = request ->
		{
			if (request.role() == SessionRole.EVALUATOR && request.turns().getFirst().contains("[t7] Reply"))
				return new SessionResult.Failed("The provider is unavailable.", List.of());
			return script.run(request);
		};
		try
		{
			rig.select(window, failing);
		}
		catch (IOException e)
		{
			return e.getMessage();
		}
		throw new AssertionError("The selection did not fail");
	}

	/**
	 * Returns a script for a scenario.
	 *
	 * @param scenario the scenario
	 * @return the script
	 */
	private SelectionScript script(Scenario scenario)
	{
		SelectionScript script = new SelectionScript(fixture, scenario.evaluator(),
			rewriting -> SelectionScript.rewriteAll(fixture, rewriting));
		if (scenario.altering() != null)
			script.altering(scenario.altering());
		script.authoring(scenario.authoring());
		script.certifying(scenario.authoring());
		return script;
	}

	/**
	 * Returns a request as text that tells it from the others.
	 *
	 * @param request the request
	 * @return the text
	 */
	private static String describe(SessionRequest request)
	{
		return request.role() + "|" + request.profile().model() + "|" + request.source() + "|" +
			String.join("\n", request.turns());
	}

	/**
	 * The directories of one selection and the record of its sessions.
	 */
	private final class Rig
	{
		private final Path root;

		/**
		 * Creates the rig.
		 *
		 * @param root an existing directory
		 */
		Rig(Path root)
		{
			this.root = root;
		}

		/**
		 * Removes everything that a selection left, including its record of sessions.
		 *
		 * @throws IOException if the directories cannot be removed
		 */
		void clear() throws IOException
		{
			TemporaryDirectories.deleteRecursively(root.resolve("work"));
			TemporaryDirectories.deleteRecursively(root.resolve("journal"));
		}

		/**
		 * Runs selection, from the sessions that its record holds.
		 *
		 * @param window   the window
		 * @param sessions runs the sessions that its record does not hold
		 * @return the result
		 * @throws IOException          if a session does not complete or a directory fails
		 * @throws InterruptedException if the test is interrupted
		 */
		EvaluatorSelectionResult select(ParallelWindow window, SelectionSessions sessions)
			throws IOException, InterruptedException
		{
			Path work = root.resolve("work");
			TemporaryDirectories.deleteRecursively(work);
			Files.createDirectories(work);
			Path project = Files.createDirectory(work.resolve("project"));
			Path authorDirectory = Files.createDirectory(work.resolve("author"));
			Path scratch = Files.createDirectory(work.resolve("scratch"));
			Path journal = root.resolve("journal");
			SelectionHarness harness = fixture.harness("claude", fixture.tiers, new RecordedSelectionSessions(
				fixture.json, Yielding.fileReplacer(), journal.resolve("claude"), sessions), work);
			EvaluatorSelection selection = new EvaluatorSelection(fixture.json, SelectionFixture.AUTHORING, fixture.split,
				new RecordedSelectionSessions(fixture.json, Yielding.fileReplacer(), journal.resolve("author"), sessions),
				List.of(harness), fixture.clock, window);
			return selection.select(fixture.test, fixture.evaluated(), project, authorDirectory, scratch,
				Optional.empty());
		}

		/**
		 * Runs selection from nothing and returns what it left behind.
		 *
		 * @param window   the window
		 * @param scenario how the fake assertion evaluator reads the trials
		 * @return the outcome
		 * @throws IOException          if a session or a directory fails
		 * @throws InterruptedException if the test is interrupted
		 */
		Outcome outcome(ParallelWindow window, Scenario scenario) throws IOException, InterruptedException
		{
			clear();
			SelectionScript script = script(scenario);
			EvaluatorSelectionResult result = select(window, script);
			List<String> sessions = script.everything.stream().map(ParallelSelectionTest::describe).sorted().toList();
			return new Outcome(result, journal(), sessions);
		}

		/**
		 * Returns the content of each recorded session.
		 *
		 * @return the content, by the file's path below the record
		 * @throws IOException if a file cannot be read
		 */
		Map<String, String> journal() throws IOException
		{
			Path journal = root.resolve("journal");
			Map<String, String> content = new TreeMap<>();
			if (Files.isDirectory(journal))
			{
				try (Stream<Path> files = Files.walk(journal))
				{
					for (Path file : files.filter(Files::isRegularFile).toList())
						content.put(journal.relativize(file).toString(), Files.readString(file));
				}
			}
			return content;
		}
	}
}
