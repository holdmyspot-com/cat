package com.holdmyspot.cat.common.optimizer.adapter.test;

import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.TestJvmScope;
import com.holdmyspot.cat.common.fakes.test.Yielding;
import com.holdmyspot.cat.common.optimizer.adapter.RunnerSessions;
import com.holdmyspot.cat.common.optimizer.contract.TestWorkspace;
import com.holdmyspot.cat.common.optimizer.contract.TrialProfile;
import com.holdmyspot.cat.common.optimizer.evidence.EvidencePrompt;
import com.holdmyspot.cat.common.optimizer.port.FollowUp;
import com.holdmyspot.cat.common.optimizer.port.SessionRequest;
import com.holdmyspot.cat.common.optimizer.port.SessionResult;
import com.holdmyspot.cat.common.optimizer.port.SessionRole;
import com.holdmyspot.cat.common.runner.HarnessCapacity;
import com.holdmyspot.cat.common.runner.SessionRequestForwarder;
import com.holdmyspot.cat.common.runner.fakes.test.RequestingNestedSession;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;
import org.testng.annotations.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static com.holdmyspot.cat.common.optimizer.adapter.fakes.test.SessionRequestFixtures.partOf;
import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

/**
 * Tests how the optimizer hands a session's turns to the runner of the nested session that it runs in: a single-turn
 * evaluator session's turn travels with its launch, and a session that may send a follow-up turn sends its turns after
 * the session starts. The tests use the optimizer's own session, its production request bridge and the nested
 * session's own broker.
 */
public final class SingleTurnServedSessionTest
{
	private static final Duration WAIT = Duration.ofSeconds(60);
	private static final TrialProfile PROFILE = new TrialProfile("model-a", "low");
	private final JsonMapper json = JsonMapper.builder().build();

	/**
	 * Creates the test.
	 */
	public SingleTurnServedSessionTest()
	{
	}

	/**
	 * Verifies that a single-turn evaluator session publishes its launch with its turn and its {@code complete} record,
	 * so that the nested session's runner needs no further look for them, and that the turn's prompt names the evidence
	 * at the paths that the runner offers the session, as the prompt of a streamed turn does.
	 *
	 * @throws IOException          if a fixture cannot be created or read
	 * @throws InterruptedException if the wait is interrupted
	 * @throws ExecutionException   if the session cannot determine a result
	 * @throws TimeoutException     if the session does not end
	 */
	@Test(timeOut = 120_000)
	public void evaluatorTurnTravelsWithLaunch()
		throws IOException, InterruptedException, ExecutionException, TimeoutException
	{
		// Requirement: R-I207
		try (TestJvmScope jvm = new TestJvmScope();
		     TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-single-turn-")).
				toRealPath();
			Path source = Files.createDirectories(root.resolve("source"));
			Path effects = Files.createDirectories(root.resolve("trial").resolve("effects"));
			Files.writeString(effects.resolve("result.txt"), "result");
			Path artifacts = Files.createDirectories(root.resolve("trial").resolve("artifacts"));
			Path transcript = Files.writeString(artifacts.resolve("transcript.jsonl"), "{}\n");
			EvidencePrompt evidence = new EvidencePrompt("Read {{transcript}} and {{effects}}.",
				Map.of("transcript", transcript.toString(), "effects", effects.toString()), transcript, effects);
			try (RequestingNestedSession parent = RequestingNestedSession.sandboxed(root.resolve("parent"),
				jvm.fileLocks(), 1))
			{
				TestSessions sessions = sessions(jvm, root, parent);
				SessionRequest request = new SessionRequest(SessionRole.EVALUATOR, partOf(SessionRole.EVALUATOR),
					source, List.of(evidence.render(UnaryOperator.identity())), List.of(effects, artifacts),
					Duration.ofMinutes(5), PROFILE).withEvidencePrompt(evidence);

				SessionResult result = sessions.start(request).completion().toCompletableFuture().
					get(WAIT.toSeconds(), TimeUnit.SECONDS);

				requireThat(result, "result").isInstanceOf(SessionResult.Completed.class);
				requireThat(((SessionResult.Completed) result).responses(), "responses").
					isEqualTo(List.of(List.of("reply 1")));
				Path inputs = onlyInputs(parent);
				JsonNode manifest = json.readTree(inputs.resolve("request.json").toFile());
				requireThat(manifest.has("input"), "streamed").isFalse();
				requireThat(manifest.path("prompts").size(), "prompts").isEqualTo(1);
				Path offered = inputs.resolve("read_only_evidence");
				String prompt = "Read " + offered.resolve("1").resolve("transcript.jsonl") + " and " +
					offered.resolve("0") + ".";
				requireThat(Files.readString(inputs.resolve(manifest.path("prompts").get(0).asString())),
					"publishedPrompt").isEqualTo(prompt);
				requireThat(received(parent), "received").isEqualTo(List.of("turn " + prompt, "complete"));
			}
		}
	}

	/**
	 * Verifies that a session that may send a follow-up turn publishes its launch without its turns and sends each turn
	 * after the session starts, so that it can choose the follow-up from the replies.
	 *
	 * @throws IOException          if a fixture cannot be created or read
	 * @throws InterruptedException if the wait is interrupted
	 * @throws ExecutionException   if the session cannot determine a result
	 * @throws TimeoutException     if the session does not end
	 */
	@Test(timeOut = 120_000)
	public void followUpSessionStreamsTurns()
		throws IOException, InterruptedException, ExecutionException, TimeoutException
	{
		// Requirement: R-I207
		try (TestJvmScope jvm = new TestJvmScope();
		     TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-follow-up-")).
				toRealPath();
			Path source = Files.createDirectories(root.resolve("source"));
			try (RequestingNestedSession parent = RequestingNestedSession.sandboxed(root.resolve("parent"),
				jvm.fileLocks(), 1))
			{
				TestSessions sessions = sessions(jvm, root, parent);
				FollowUp none = _ -> Optional.empty();
				SessionRequest request = new SessionRequest(SessionRole.EVALUATOR_TRIALS_AUTHOR,
					partOf(SessionRole.EVALUATOR_TRIALS_AUTHOR), source, List.of("write the trials"), List.of(),
					Duration.ofMinutes(5), PROFILE, TestWorkspace.NONE, List.of(), Optional.of(none));

				SessionResult result = sessions.start(request).completion().toCompletableFuture().
					get(WAIT.toSeconds(), TimeUnit.SECONDS);

				requireThat(result, "result").isInstanceOf(SessionResult.Completed.class);
				JsonNode manifest = json.readTree(onlyInputs(parent).resolve("request.json").toFile());
				requireThat(manifest.path("input").asString(""), "input").isEqualTo("stream");
				requireThat(manifest.path("prompts").size(), "prompts").isEqualTo(0);
				requireThat(received(parent), "received").isEqualTo(List.of("turn write the trials", "complete"));
			}
		}
	}

	/**
	 * Returns the optimizer's port, which sends each session to the nested session's runner through the production
	 * request bridge.
	 *
	 * @param jvm    the process scope
	 * @param root   the folder of the test's artifact and results
	 * @param parent the nested session that the optimizer runs in
	 * @return the port
	 */
	private static TestSessions sessions(TestJvmScope jvm, Path root, RequestingNestedSession parent)
	{
		RunnerSessions.Settings settings = new RunnerSessions.Settings(jvm, root, root.resolve("results"), List::of,
			false, Map.of(), root, HarnessCapacity.unlimited(), Clock.systemUTC(), Yielding.fileReplacer());
		return new TestSessions("claude", settings, RunnerSessions.harnessBridge(settings, "claude",
			SessionRequestForwarder.Route.RUN, parent.requests()));
	}

	/**
	 * Returns the inputs that the nested session's runner unpacked from the only launch that it received.
	 *
	 * @param parent the nested session
	 * @return the directory of the launch's inputs
	 * @throws IOException if the responses cannot be listed, or the runner unpacked no launch or more than one
	 */
	private static Path onlyInputs(RequestingNestedSession parent) throws IOException
	{
		List<Path> inputs = new ArrayList<>();
		try (Stream<Path> responses = Files.list(parent.responses()))
		{
			for (Path response : responses.toList())
			{
				Path candidate = response.resolve("inputs");
				if (Files.isRegularFile(candidate.resolve("request.json")))
					inputs.add(candidate);
			}
		}
		if (inputs.size() != 1)
			throw new IOException("Expected the inputs of one launch, found: " + inputs);
		return inputs.getFirst();
	}

	/**
	 * Returns the records that the requested session received, each as its type followed by the turn's prompt.
	 *
	 * @param parent the nested session
	 * @return the records
	 */
	private List<String> received(RequestingNestedSession parent)
	{
		List<String> records = new ArrayList<>();
		for (String line : parent.received())
		{
			JsonNode record = json.readTree(line);
			String type = record.path("type").asString("");
			if (type.equals("turn"))
				records.add(type + " " + record.path("prompt").asString(""));
			else
				records.add(type);
		}
		return records;
	}
}
