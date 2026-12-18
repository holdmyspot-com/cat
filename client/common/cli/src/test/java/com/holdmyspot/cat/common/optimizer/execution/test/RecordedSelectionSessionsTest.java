package com.holdmyspot.cat.common.optimizer.execution.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static org.testng.Assert.expectThrows;

import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.Yielding;
import com.holdmyspot.cat.common.optimizer.contract.Part;
import com.holdmyspot.cat.common.optimizer.contract.TestCase;
import com.holdmyspot.cat.common.optimizer.contract.ToolCall;
import com.holdmyspot.cat.common.optimizer.contract.TrialProfile;
import com.holdmyspot.cat.common.optimizer.execution.EvaluatorTrial;
import com.holdmyspot.cat.common.optimizer.execution.EvaluatorTrialsJob;
import com.holdmyspot.cat.common.optimizer.execution.EvaluatorTrialsProtocol;
import com.holdmyspot.cat.common.optimizer.execution.RecordedSelectionSessions;
import com.holdmyspot.cat.common.optimizer.execution.SelectionSessions;
import com.holdmyspot.cat.common.optimizer.port.RateLimitWindow;
import com.holdmyspot.cat.common.optimizer.port.SessionRequest;
import com.holdmyspot.cat.common.optimizer.port.SessionResult;
import com.holdmyspot.cat.common.optimizer.port.SessionRole;
import com.holdmyspot.cat.common.optimizer.port.TokenUsage;
import org.testng.annotations.Test;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.BrokenBarrierException;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Tests that a restarted evaluator selection repeats no session that already completed.
 */
public final class RecordedSelectionSessionsTest
{
	private static final TrialProfile PROFILE = new TrialProfile("author-model", "high");
	private final JsonMapper json = JsonMapper.builder().build();

	/**
	 * A restarted command replays each completed session instead of running it again, and the replayed result keeps
	 * everything that selection reads from it.
	 *
	 * @throws IOException          if the test directory cannot be created
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test
	public void restartRepeatsNoCompletedSession() throws IOException, InterruptedException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path journal = cleanup.add(Files.createTempDirectory("journal"));
			AtomicInteger paid = new AtomicInteger();
			SessionResult.Completed original = completedWithEverything();
			RecordedSelectionSessions first = new RecordedSelectionSessions(json, Yielding.fileReplacer(), journal,
				session ->
				{
					paid.incrementAndGet();
					return original;
				});
			SessionRequest request = request("Write the trials.");
			first.run(request);
			RecordedSelectionSessions restarted = new RecordedSelectionSessions(json, Yielding.fileReplacer(),
				journal, session ->
				{
					paid.incrementAndGet();
					throw new AssertionError("A completed session ran again");
				});
			SessionResult replayed = restarted.run(request);
			requireThat(paid.get(), "paid").isEqualTo(1);
			requireThat(replayed, "replayed").isEqualTo(original);
		}
	}

	/**
	 * Two identical requests of one run are two sessions, and a restart replays them in order.
	 *
	 * @throws IOException          if the test directory cannot be created
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test
	public void repeatedRequestsReplayInOrder() throws IOException, InterruptedException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path journal = cleanup.add(Files.createTempDirectory("journal"));
			AtomicInteger count = new AtomicInteger();
			RecordedSelectionSessions first = new RecordedSelectionSessions(json, Yielding.fileReplacer(), journal,
				request -> completed("answer " + count.incrementAndGet()));
			SessionRequest request = request("Decide the assertion.");
			first.run(request);
			first.run(request);
			RecordedSelectionSessions restarted = new RecordedSelectionSessions(json, Yielding.fileReplacer(),
				journal, session ->
				{
					throw new AssertionError("A completed session ran again");
				});
			requireThat(responses(restarted.run(request)), "first").isEqualTo(List.of(List.of("answer 1")));
			requireThat(responses(restarted.run(request)), "second").isEqualTo(List.of(List.of("answer 2")));
		}
	}

	/**
	 * Asking a session again records the second answer next to the first, under the first record's name with
	 * {@code .again} before its extension, takes no place among the sessions of the same request, and a restart replays
	 * both answers.
	 *
	 * @throws IOException          if the test directory cannot be created
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test
	public void askingAgainTakesNoPlace() throws IOException, InterruptedException
	{
		// Requirement: R-I212
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path journal = cleanup.add(Files.createTempDirectory("journal"));
			AtomicInteger count = new AtomicInteger();
			RecordedSelectionSessions first = new RecordedSelectionSessions(json, Yielding.fileReplacer(), journal,
				request -> completed("answer " + count.incrementAndGet()));
			SessionRequest request = request("Decide the assertion.");
			SelectionSessions.Reserved refused = first.reserve(request);
			refused.run();
			SelectionSessions.Reserved again = refused.again();
			again.run();
			first.run(request);
			Path record = refused.record().orElseThrow();
			String name = record.getFileName().toString();
			requireThat(again.record().orElseThrow(), "again").isEqualTo(record.resolveSibling(
				name.substring(0, name.length() - ".json".length()) + ".again.json"));
			requireThat(name, "first").endsWith("-0.json");

			RecordedSelectionSessions restarted = new RecordedSelectionSessions(json, Yielding.fileReplacer(),
				journal, session ->
				{
					throw new AssertionError("A completed session ran again");
				});
			SelectionSessions.Reserved replayed = restarted.reserve(request);
			requireThat(responses(replayed.run()), "replayedFirst").isEqualTo(List.of(List.of("answer 1")));
			requireThat(responses(replayed.again().run()), "replayedAgain").isEqualTo(List.of(List.of("answer 2")));
			requireThat(responses(restarted.run(request)), "replayedSecond").isEqualTo(List.of(List.of("answer 3")));
		}
	}

	/**
	 * A session that did not complete is not recorded, so a restart runs it again, and a request that differs from the
	 * recorded ones runs.
	 *
	 * @throws IOException          if the test directory cannot be created
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test
	public void unfinishedAndNewSessionsRun() throws IOException, InterruptedException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path journal = cleanup.add(Files.createTempDirectory("journal"));
			AtomicInteger runs = new AtomicInteger();
			RecordedSelectionSessions first = new RecordedSelectionSessions(json, Yielding.fileReplacer(), journal,
				session ->
				{
					runs.incrementAndGet();
					return new SessionResult.Failed("The model refused.", List.of());
				});
			SessionRequest request = request("Write the trials.");
			first.run(request);
			RecordedSelectionSessions restarted = new RecordedSelectionSessions(json, Yielding.fileReplacer(),
				journal, session ->
				{
					runs.incrementAndGet();
					return completed("done");
				});
			restarted.run(request);
			restarted.run(request("Write the trials again."));
			requireThat(runs.get(), "runs").isEqualTo(3);
			RecordedSelectionSessions third = new RecordedSelectionSessions(json, Yielding.fileReplacer(), journal,
				session ->
				{
					throw new AssertionError("A completed session ran again");
				});
			requireThat(responses(third.run(request)), "replayed").isEqualTo(List.of(List.of("done")));
		}
	}

	/**
	 * A request that differs from a recorded one only in the schema that holds its answers runs, because a recorded
	 * answer that its harness did not hold to the schema may be one that the schema refuses, and a restart replays each
	 * of them.
	 *
	 * @throws IOException          if the test directory cannot be created
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test
	public void answerSchemaIsPartOfTheKey() throws IOException, InterruptedException
	{
		// Requirement: R-I220
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path journal = cleanup.add(Files.createTempDirectory("journal"));
			AtomicInteger runs = new AtomicInteger();
			RecordedSelectionSessions first = new RecordedSelectionSessions(json, Yielding.fileReplacer(), journal,
				session -> completed("answer " + runs.incrementAndGet()));
			SessionRequest free = request("Decide the assertion.");
			SessionRequest held = free.withAnswerSchema("{\"type\":\"object\"}");
			SessionRequest heldOtherwise = free.withAnswerSchema("{\"type\":\"object\",\"required\":[\"assertions\"]}");
			first.run(free);
			first.run(held);
			first.run(heldOtherwise);
			requireThat(runs.get(), "runs").isEqualTo(3);
			RecordedSelectionSessions restarted = new RecordedSelectionSessions(json, Yielding.fileReplacer(),
				journal, session ->
				{
					throw new AssertionError("A completed session ran again");
				});
			requireThat(responses(restarted.run(heldOtherwise)), "heldOtherwise").
				isEqualTo(List.of(List.of("answer 3")));
			requireThat(responses(restarted.run(held)), "held").isEqualTo(List.of(List.of("answer 2")));
			requireThat(responses(restarted.run(free)), "free").isEqualTo(List.of(List.of("answer 1")));
		}
	}

	/**
	 * A restarted command replays an author session that took a correction turn as the corrected result, runs no author
	 * session again, and reads the same trials as the run that stopped.
	 *
	 * @throws IOException          if CAT refuses the corrected output or a directory cannot be created
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test
	public void restartReplaysTheCorrectedAuthorSession() throws IOException, InterruptedException
	{
		// Requirement: R-L37
		SelectionFixture fixture = new SelectionFixture();
		EvaluatorTrialsProtocol protocol = new EvaluatorTrialsProtocol(fixture.json);
		List<TestCase> cases = fixture.developmentCases();
		SessionRequest request = protocol.request(Path.of("author"), PROFILE, EvaluatorTrialsJob.TUNING,
			fixture.evaluated(), fixture.test, cases);
		String valid = fixture.json.writeValueAsString(fixture.trials(45, cases.size()));
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path journal = cleanup.add(Files.createTempDirectory("journal"));
			AtomicInteger paid = new AtomicInteger();
			RecordedSelectionSessions first = new RecordedSelectionSessions(json, Yielding.fileReplacer(), journal,
				session ->
				{
					paid.incrementAndGet();
					return ScriptedAuthor.run(session, List.of(flatTrialResponse(fixture, cases), valid)).result();
				});
			SessionResult.Completed stopped = (SessionResult.Completed) first.run(request);
			List<EvaluatorTrial> expected = protocol.read(stopped, EvaluatorTrialsJob.TUNING, fixture.evaluated(),
				cases);
			RecordedSelectionSessions restarted = new RecordedSelectionSessions(json, Yielding.fileReplacer(),
				journal, session ->
				{
					throw new AssertionError("A completed session ran again");
				});

			SessionResult.Completed replayed = (SessionResult.Completed) restarted.run(request);

			requireThat(paid.get(), "paid").isEqualTo(1);
			requireThat(replayed.responses().size(), "turns").isEqualTo(2);
			requireThat(protocol.read(replayed, EvaluatorTrialsJob.TUNING, fixture.evaluated(), cases),
				"replayedTrials").isEqualTo(expected);
		}
	}

	/**
	 * A restarted command replays an author session whose corrected output was refused too, runs no author session
	 * again, and refuses it again with the refusal of the run that stopped instead of accepting it.
	 *
	 * @throws IOException          if a directory cannot be created
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test
	public void restartRefusesTwiceRefusedAgain() throws IOException, InterruptedException
	{
		// Requirement: R-L37
		SelectionFixture fixture = new SelectionFixture();
		EvaluatorTrialsProtocol protocol = new EvaluatorTrialsProtocol(fixture.json);
		List<TestCase> cases = fixture.developmentCases();
		SessionRequest request = protocol.request(Path.of("author"), PROFILE, EvaluatorTrialsJob.TUNING,
			fixture.evaluated(), fixture.test, cases);
		String refused = flatTrialResponse(fixture, cases);
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path journal = cleanup.add(Files.createTempDirectory("journal"));
			RecordedSelectionSessions first = new RecordedSelectionSessions(json, Yielding.fileReplacer(), journal,
				session -> ScriptedAuthor.run(session, List.of(refused, refused, refused)).result());
			SessionResult.Completed stopped = (SessionResult.Completed) first.run(request);
			IOException expected = expectThrows(IOException.class, () -> protocol.read(stopped,
				EvaluatorTrialsJob.TUNING, fixture.evaluated(), cases));
			RecordedSelectionSessions restarted = new RecordedSelectionSessions(json, Yielding.fileReplacer(),
				journal, session ->
				{
					throw new AssertionError("A completed session ran again");
				});

			SessionResult.Completed replayed = (SessionResult.Completed) restarted.run(request);

			IOException e = expectThrows(IOException.class, () -> protocol.read(replayed, EvaluatorTrialsJob.TUNING,
				fixture.evaluated(), cases));
			requireThat(e.getMessage(), "message").isEqualTo(expected.getMessage());
		}
	}

	/**
	 * Returns an output whose trial 20 writes its trial_response as a flat list of strings.
	 *
	 * @param fixture the fixture
	 * @param cases   the development test cases
	 * @return the output
	 */
	private String flatTrialResponse(SelectionFixture fixture, List<TestCase> cases)
	{
		ObjectNode output = fixture.trials(45, cases.size());
		((ObjectNode) output.get("trials").get(19)).set("trial_response", json.createArrayNode().add("A reply."));
		return json.writeValueAsString(output);
	}


	/**
	 * A session's place among identical requests is decided when it is reserved, so sessions that are reserved in one
	 * order and run in another are recorded, and replayed, in the order that they were reserved.
	 *
	 * @throws IOException          if the test directory cannot be created
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test
	public void reservedSessionsKeepTheirPlace() throws IOException, InterruptedException
	{
		// Requirement: R-L41
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path journal = cleanup.add(Files.createTempDirectory("journal"));
			AtomicInteger count = new AtomicInteger();
			RecordedSelectionSessions first = new RecordedSelectionSessions(json, Yielding.fileReplacer(), journal,
				request -> completed("ran " + count.incrementAndGet()));
			SessionRequest request = request("Decide the assertion.");
			SelectionSessions.Reserved reservedFirst = first.reserve(request);
			SelectionSessions.Reserved reservedSecond = first.reserve(request);

			// The session that was reserved second runs first
			reservedSecond.run();
			reservedFirst.run();

			RecordedSelectionSessions restarted = new RecordedSelectionSessions(json, Yielding.fileReplacer(),
				journal, session ->
				{
					throw new AssertionError("A completed session ran again");
				});
			requireThat(responses(restarted.run(request)), "reservedFirst").isEqualTo(List.of(List.of("ran 2")));
			requireThat(responses(restarted.run(request)), "reservedSecond").isEqualTo(List.of(List.of("ran 1")));
		}
	}

	/**
	 * Sessions that identical requests start on several threads at once are each recorded once, none of them takes
	 * another's place, and a restart replays every one of them.
	 *
	 * @throws IOException          if the test directory cannot be created
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test
	public void identicalRequestsOnThreadsRecordOnceEach() throws IOException, InterruptedException
	{
		// Requirement: R-L41
		int threads = 16;
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path journal = cleanup.add(Files.createTempDirectory("journal"));
			AtomicInteger count = new AtomicInteger();
			RecordedSelectionSessions recorder = new RecordedSelectionSessions(json, Yielding.fileReplacer(), journal,
				request -> completed("ran " + count.incrementAndGet()));
			SessionRequest request = request("Decide the assertion.");
			CyclicBarrier together = new CyclicBarrier(threads);
			List<Thread> started = new ArrayList<>();
			List<Throwable> failures = Collections.synchronizedList(new ArrayList<>());
			for (int i = 0; i < threads; ++i)
			{
				Thread thread = Thread.ofPlatform().start(() ->
				{
					try
					{
						together.await();
						recorder.run(request);
					}
					catch (IOException | InterruptedException | BrokenBarrierException | RuntimeException e)
					{
						failures.add(e);
					}
				});
				started.add(thread);
			}
			for (Thread thread : started)
				thread.join();

			requireThat(failures, "failures").isEmpty();
			requireThat(count.get(), "sessions").isEqualTo(threads);
			Set<String> files;
			try (Stream<Path> listed = Files.list(journal))
			{
				files = listed.map(file -> file.getFileName().toString()).collect(Collectors.toSet());
			}
			requireThat(files.size(), "files").isEqualTo(threads);
			RecordedSelectionSessions restarted = new RecordedSelectionSessions(json, Yielding.fileReplacer(),
				journal, session ->
				{
					throw new AssertionError("A completed session ran again");
				});
			Set<List<List<String>>> replayed = new HashSet<>();
			for (int i = 0; i < threads; ++i)
				replayed.add(responses(restarted.run(request)));
			requireThat(replayed.size(), "replayed").isEqualTo(threads);
		}
	}

	/**
	 * Returns the responses of a completed session.
	 *
	 * @param result the result
	 * @return the responses
	 */
	private static List<List<String>> responses(SessionResult result)
	{
		return ((SessionResult.Completed) result).responses();
	}

	/**
	 * Returns a request of the contract author.
	 *
	 * @param turn the turn
	 * @return the request
	 */
	private static SessionRequest request(String turn)
	{
		return new SessionRequest(SessionRole.EVALUATOR_TRIALS_AUTHOR, Part.DEVELOPMENT, Path.of("author"),
			List.of(turn), List.of(), Duration.ofMinutes(5), PROFILE);
	}

	/**
	 * Returns a completed session whose only response is a message.
	 *
	 * @param message the message
	 * @return the result
	 */
	private static SessionResult.Completed completed(String message)
	{
		Path none = Path.of("none");
		return new SessionResult.Completed(none, List.of(List.of(message)), none, none, "model", null, null, List.of(),
			"none", List.of());
	}

	/**
	 * Returns a completed session whose every field has a value.
	 *
	 * @return the result
	 */
	private static SessionResult.Completed completedWithEverything()
	{
		return new SessionResult.Completed(Path.of("transcript.jsonl"), List.of(List.of("one"), List.of("two", "three")),
			Path.of("effects"), Path.of("initial"), "model-x", "high", new TokenUsage(1, 2, 3, 4),
			List.of(new RateLimitWindow(0.5, Instant.parse("2026-12-08T10:00:00Z"))), "sources",
			List.of(new ToolCall("Bash", "ls", 0), new ToolCall("Read", null, null)), 3, true,
			Map.of("short_answer", 2));
	}
}
