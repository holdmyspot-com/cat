package com.holdmyspot.cat.common.optimizer.execution.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.Yielding;
import com.holdmyspot.cat.common.optimizer.contract.Part;
import com.holdmyspot.cat.common.optimizer.contract.ToolCall;
import com.holdmyspot.cat.common.optimizer.contract.TrialProfile;
import com.holdmyspot.cat.common.optimizer.execution.RecordedSelectionSessions;
import com.holdmyspot.cat.common.optimizer.port.RateLimitWindow;
import com.holdmyspot.cat.common.optimizer.port.SessionRequest;
import com.holdmyspot.cat.common.optimizer.port.SessionResult;
import com.holdmyspot.cat.common.optimizer.port.SessionRole;
import com.holdmyspot.cat.common.optimizer.port.TokenUsage;
import org.testng.annotations.Test;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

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
