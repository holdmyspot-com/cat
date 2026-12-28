package com.holdmyspot.cat.common.optimizer.cli.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.common.ExecutableFiles;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.PortableFiles;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.TestJvmScope;
import com.holdmyspot.cat.common.git.Git;
import com.holdmyspot.cat.common.optimizer.campaign.Harness;
import com.holdmyspot.cat.common.optimizer.cli.HarnessMetadata;
import com.holdmyspot.cat.common.optimizer.cli.HarnessRuntime;
import com.holdmyspot.cat.common.optimizer.cli.PeerTrialSessions;
import com.holdmyspot.cat.common.optimizer.contract.Part;
import com.holdmyspot.cat.common.optimizer.contract.TestWorkspace;
import com.holdmyspot.cat.common.optimizer.contract.TrialProfile;
import com.holdmyspot.cat.common.optimizer.contract.WorkspaceFile;
import com.holdmyspot.cat.common.optimizer.contract.test.ContractFixtures;
import com.holdmyspot.cat.common.optimizer.evidence.ActivityFile;
import com.holdmyspot.cat.common.optimizer.evidence.SessionEvidence;
import com.holdmyspot.cat.common.optimizer.execution.story.IdentifiedStory;
import com.holdmyspot.cat.common.optimizer.execution.story.StoryExpansion;
import com.holdmyspot.cat.common.optimizer.execution.story.StoryStep;
import com.holdmyspot.cat.common.optimizer.execution.story.TrialStory;
import com.holdmyspot.cat.common.optimizer.port.SessionHandle;
import com.holdmyspot.cat.common.optimizer.port.SessionRequest;
import com.holdmyspot.cat.common.optimizer.port.SessionResult;
import com.holdmyspot.cat.common.optimizer.port.SessionRole;
import com.holdmyspot.cat.common.optimizer.port.TurnObserver;
import com.holdmyspot.cat.common.optimizer.port.test.FakeProfileInventory;
import com.holdmyspot.cat.common.optimizer.proposal.ProfileEvidence;
import com.holdmyspot.cat.common.runner.HarnessCapacity;
import com.holdmyspot.cat.common.runner.RetainedNestedSessionClient;
import com.holdmyspot.cat.common.runner.RetainedTrialClaim;
import com.holdmyspot.cat.common.runner.RetainedTrialResponse.HarnessSession;
import com.holdmyspot.cat.common.runner.RetainedTrialResponse.Identity;
import com.holdmyspot.cat.common.runner.SessionRequestAccess;
import com.holdmyspot.cat.common.runner.SessionRequestForwarder.Route;
import com.holdmyspot.cat.common.runner.policy.CheckedHarnessPrograms;
import com.holdmyspot.cat.common.secrets.ExecutableFilesSecrets;
import com.holdmyspot.cat.common.secrets.HarnessTrialSecrets;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.testng.annotations.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Checks the owner's typed exchange with a fake installed harness.
 */
public final class PeerTrialSessionsTest
{
	/**
	 * Creates the test.
	 */
	public PeerTrialSessionsTest()
	{
	}

	/**
	 * Verifies that the owner sends a retained trial through its broker and acknowledges its observer's evidence-based
	 * decision before returning the harness's terminal result, and that the handle then reports the number of tool calls
	 * that the installed harness counted over all the trial's agents.
	 *
	 * @throws IOException          if the test's files or streams fail
	 * @throws ExecutionException   if the harness exchange fails
	 * @throws InterruptedException if the test is interrupted
	 * @throws TimeoutException     if the exchange does not end
	 */
	@Test
	public void preservesClaimAndDecidesFromPeerEvidence()
		throws IOException, ExecutionException, InterruptedException, TimeoutException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "peer-trial-")).toRealPath();
			Path artifact = project.resolve("installed-claude");
			Path requests = project.resolve("owner/requests");
			Path results = project.resolve("results");
			Path staged = Files.createDirectory(project.resolve("staged"));
			UUID requestId = UUID.randomUUID();
			UUID generation = UUID.randomUUID();
			UUID sessionId = UUID.randomUUID();
			RetainedTrialClaim claim = new RetainedTrialClaim(requestId,
				new Identity(generation, Optional.of(new HarnessSession("claude", sessionId.toString()))), 1);
			JsonMapper json = jvm.json();
			Path retained = results.resolve("claude").resolve(sessionId.toString());
			Path transcript = evidence(retained);
			PeerHarnessProcess peer = new PeerHarnessProcess(peerRecords(json, retained, transcript));
			ExecutableFiles executables = ExecutableFilesSecrets.getExecutableFilesAccess().create(Thread::yield,
				Clock.systemUTC(), builder ->
				{
					String launcher = "prompt-optimizer";
					if (Platform.current().isWindows())
						launcher += ".cmd";
					requireThat(builder.command(), "command").isEqualTo(List.of(
						artifact.resolve("bin").resolve(launcher).toString(), "harness-trial"));
					requireThat(builder.directory().toPath(), "directory").isEqualTo(project);
					requireThat(builder.environment().containsKey(SessionRequestAccess.REQUESTS_VARIABLE),
						"routeInEnvironment").isFalse();
					return peer;
				});
			try (TestJvmScope scope = new TestJvmScope(jvm.temporaryDirectory(), executables))
			{
				RetainedNestedSessionClient retainedTrials = new RetainedNestedSessionClient(Optional::empty,
					scope.json(), Thread::yield);
				PeerTrialSessions sessions = new PeerTrialSessions(scope, artifact, metadata(), Route.SERVER, requests,
					project, results, List::of, HarnessCapacity.unlimited(), retainedTrials);
				SessionRequest request = new SessionRequest(SessionRole.TRIAL, Part.DEVELOPMENT, staged,
					List.of("first", "second"), List.of(), Duration.ofSeconds(20), new TrialProfile("model", "low")).
					withTurnObserver(new TurnObserver()
					{
						@Override
						public boolean endAfter(int turn, SessionResult.Completed result) throws IOException
						{
							requireThat(turn, "turn").isEqualTo(1);
							requireThat(result.responses(), "replies").isEqualTo(List.of(List.of("first reply")));
							SessionEvidence observed = sessions.readEvidence(result.transcript());
							requireThat(observed.entries(), "nativeActivity").isEqualTo(List.of(
								new SessionEvidence.Hook(1, "root", "SessionStart", "succeeded")));
							return true;
						}

						@Override
						public Map<String, Integer> settledAssertions()
						{
							return Map.of("reply", 1);
						}
					});

				SessionHandle handle = sessions.startTrial(request, requestId, Optional.of(claim));
				SessionResult result = handle.completion().toCompletableFuture().get(10, TimeUnit.SECONDS);

				requireThat(result instanceof SessionResult.Completed, "completed").isTrue();
				SessionResult.Completed complete = (SessionResult.Completed) result;
				requireThat(complete.turnsNotRun(), "skipped").isEqualTo(List.of(2));
				requireThat(complete.settledAssertions(), "settled").isEqualTo(Map.of("reply", 1));
				requireThat(handle.toolCallCount(), "toolCallCount").isEqualTo(OptionalInt.of(4));
				List<String> messages = peer.received.toString(UTF_8).lines().toList();
				requireThat(messages.size(), "messages").isEqualTo(2);
				JsonNode start = json.readTree(messages.getFirst());
				requireThat(start.path("request_id").asString(), "originalRequest").isEqualTo(requestId.toString());
				requireThat(start.path("requests").asString(), "ownerChannel").isEqualTo(requests.toString());
				requireThat(start.path("route").asString(), "ownerRoute").isEqualTo("SERVER");
				requireThat(start.path("harness").asString(), "peerHarness").isEqualTo("claude");
				requireThat(start.path("claim").path("slot_generation").asString(), "generation").
					isEqualTo(generation.toString());
				requireThat(start.path("claim").path("session_id").asString(), "retainedSession").
					isEqualTo(sessionId.toString());
				JsonNode decision = json.readTree(messages.get(1));
				requireThat(decision.path("type").asString(), "decisionType").isEqualTo("decision");
				requireThat(decision.path("progress").path("ended_early").asBoolean(), "earlyDecision").isTrue();
			}
		}
	}

	/**
	 * Verifies that the installed harness's trial process receives the Git program and the harness programs that the
	 * owner chose, since the harness starts them itself, from the owner's process.
	 *
	 * @throws IOException          if the test's files or streams fail
	 * @throws ExecutionException   if the harness exchange fails
	 * @throws InterruptedException if the test is interrupted
	 * @throws TimeoutException     if the exchange does not end
	 */
	@Test
	public void trialProcessReceivesCheckedPrograms()
		throws IOException, ExecutionException, InterruptedException, TimeoutException
	{
		String failed = """
			{"type":"result","session":{"type":"failed","reason":"not run","windows":[]}}
			""";
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories();
			PeerHarnessProcess peer = new PeerHarnessProcess(failed))
		{
			Path project = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "peer-git-")).toRealPath();
			Path git = project.resolve("checked/git");
			Path program = project.resolve("checked/harness-a");
			Map<String, String> received = new ConcurrentHashMap<>();
			ExecutableFiles executables = ExecutableFilesSecrets.getExecutableFilesAccess().create(Thread::yield,
				Clock.systemUTC(), builder ->
				{
					received.putAll(builder.environment());
					return peer;
				});
			try (TestJvmScope scope = new TestJvmScope(jvm.temporaryDirectory(), executables);
				Git.ProgramChoice _ = Git.useProgram(git);
				CheckedHarnessPrograms.Choice _ = CheckedHarnessPrograms.use("harness-a", program))
			{
				PeerTrialSessions sessions = new PeerTrialSessions(scope, project.resolve("installed-claude"), metadata(),
					Route.SERVER, project.resolve("owner/requests"), project, project.resolve("results"), List::of,
					HarnessCapacity.unlimited(),
					new RetainedNestedSessionClient(Optional::empty, scope.json(), Thread::yield));
				SessionRequest request = new SessionRequest(SessionRole.TRIAL, Part.DEVELOPMENT,
					Files.createDirectory(project.resolve("staged")), List.of("first"), List.of(), Duration.ofSeconds(20),
					new TrialProfile("model", "low"));

				sessions.startTrial(request, UUID.randomUUID(), Optional.empty()).completion().toCompletableFuture().
					get(10, TimeUnit.SECONDS);
			}

			try (Git.ProgramChoice _ = Git.usePassedProgram(received))
			{
				requireThat(Git.program(), "harnessGit").isEqualTo(git.toString());
			}
			requireThat(CheckedHarnessPrograms.passed("harness-a", received), "harnessProgram").
				isEqualTo(Optional.of(program));
		}
	}

	/**
	 * Verifies that the installed harness's process that expands stories receives the Git program and the harness
	 * programs that the owner chose.
	 *
	 * @throws IOException          if the test's files or streams fail
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test
	public void informationPeerReceivesCheckedPrograms() throws IOException, InterruptedException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "peer-git-")).toRealPath();
			Path git = project.resolve("checked/git");
			Path program = project.resolve("checked/harness-a");
			JsonMapper json = jvm.json();
			Map<String, String> received = new ConcurrentHashMap<>();
			ExecutableFiles executables = ExecutableFilesSecrets.getExecutableFilesAccess().create(Thread::yield,
				Clock.systemUTC(), builder ->
				{
					received.putAll(builder.environment());
					try
					{
						ObjectNode manifest = json.createObjectNode().put("format_version", 1).put("form", "peer-form-7");
						manifest.putObject("activities");
						manifest.putArray("refusals");
						Files.writeString(Path.of(builder.command().get(4)), json.writeValueAsString(manifest));
					}
					catch (IOException e)
					{
						throw new UncheckedIOException(e);
					}
					return new PeerHarnessProcess("");
				});
			try (TestJvmScope scope = new TestJvmScope(jvm.temporaryDirectory(), executables);
				Git.ProgramChoice _ = Git.useProgram(git);
				CheckedHarnessPrograms.Choice _ = CheckedHarnessPrograms.use("harness-a", program))
			{
				PeerTrialSessions sessions = new PeerTrialSessions(scope, project.resolve("installed-claude"), metadata(),
					Route.SERVER, project.resolve("owner/requests"), project, project.resolve("results"), List::of,
					HarnessCapacity.unlimited(),
					new RetainedNestedSessionClient(Optional::empty, scope.json(), Thread::yield));

				sessions.expandStories(List.of(new IdentifiedStory("t1",
					new TrialStory(List.of(List.of(new StoryStep.WriteMessage(null, "done")))))));
			}

			try (Git.ProgramChoice _ = Git.usePassedProgram(received))
			{
				requireThat(Git.program(), "harnessGit").isEqualTo(git.toString());
			}
			requireThat(CheckedHarnessPrograms.passed("harness-a", received), "harnessProgram").
				isEqualTo(Optional.of(program));
		}
	}

	/**
	 * Verifies that the workspace that the installed harness reads from the owner's start record holds an executable
	 * file as executable and any other file as not executable. The file names have extensions that Windows runs or not,
	 * because it decides by the name.
	 *
	 * @throws IOException          if the test's files or streams fail
	 * @throws ExecutionException   if the harness exchange fails
	 * @throws InterruptedException if the test is interrupted
	 * @throws TimeoutException     if the exchange does not end
	 */
	@Test
	public void peerWorkspaceKeepsExecutableFiles()
		throws IOException, ExecutionException, InterruptedException, TimeoutException
	{
		String failed = """
			{"type":"result","session":{"type":"failed","reason":"not run","windows":[]}}
			""";
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories();
			PeerHarnessProcess peer = new PeerHarnessProcess(failed))
		{
			Path project = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "peer-files-")).toRealPath();
			JsonMapper json = jvm.json();
			ExecutableFiles executables = ExecutableFilesSecrets.getExecutableFilesAccess().create(Thread::yield,
				Clock.systemUTC(), _ -> peer);
			try (TestJvmScope scope = new TestJvmScope(jvm.temporaryDirectory(), executables))
			{
				PeerTrialSessions sessions = new PeerTrialSessions(scope, project.resolve("installed-claude"), metadata(),
					Route.SERVER, project.resolve("owner/requests"), project, project.resolve("results"), List::of,
					HarnessCapacity.unlimited(),
					new RetainedNestedSessionClient(Optional::empty, scope.json(), Thread::yield));
				TestWorkspace workspace = new TestWorkspace(Map.of(
					"run.cmd", new WorkspaceFile("run.cmd", "echo run\n", "", false, false, true),
					"notes.txt", new WorkspaceFile("notes.txt", "notes\n")), Map.of(), "reply", Optional.empty());
				SessionRequest request = new SessionRequest(SessionRole.TRIAL, Part.DEVELOPMENT,
					Files.createDirectory(project.resolve("staged")), List.of("first"), List.of(), Duration.ofSeconds(20),
					new TrialProfile("model", "low"), workspace);

				sessions.startTrial(request, UUID.randomUUID(), Optional.empty()).completion().toCompletableFuture().
					get(10, TimeUnit.SECONDS);

				JsonNode start = json.readTree(peer.received.toString(UTF_8).lines().findFirst().orElseThrow());
				TestWorkspace received = (TestWorkspace) HarnessTrialSecrets.getHarnessTrialAccess().
					startedRequest(json, start).files();
				Path written = Files.createDirectory(project.resolve("written"));
				received.write(written);
				requireThat(PortableFiles.mode(written.resolve("run.cmd")), "program").
					contains(PosixFilePermission.OWNER_EXECUTE);
				requireThat(PortableFiles.mode(written.resolve("notes.txt")), "notes").
					doesNotContain(PosixFilePermission.OWNER_EXECUTE);
			}
		}
	}

	/**
	 * Verifies that the owner sends its stories to the installed harness's own process and reads back the activity
	 * that the harness expanded and the steps that it refused.
	 *
	 * @throws IOException          if the test's files or streams fail
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test
	public void expandsStoriesInThePeerProcess() throws IOException, InterruptedException
	{
		// Requirement: R-I209
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "peer-story-")).toRealPath();
			Path artifact = project.resolve("installed-claude");
			JsonMapper json = jvm.json();
			int[] launches = new int[1];
			ExecutableFiles executables = ExecutableFilesSecrets.getExecutableFilesAccess().create(Thread::yield,
				Clock.systemUTC(), builder ->
				{
					++launches[0];
					String launcher = "prompt-optimizer";
					if (Platform.current().isWindows())
						launcher += ".cmd";
					List<String> command = builder.command();
					requireThat(command.size(), "commandSize").isEqualTo(5);
					requireThat(command.get(0), "launcher").isEqualTo(
						artifact.resolve("bin").resolve(launcher).toString());
					requireThat(command.subList(1, 3), "subcommand").isEqualTo(
						List.of("harness-info", "expand-trial-stories"));
					requireThat(builder.directory().toPath(), "directory").isEqualTo(project);
					try
					{
						JsonNode input = json.readTree(Files.readString(Path.of(command.get(3))));
						requireThat(input.path("stories").size(), "stories").isEqualTo(2);
						requireThat(input.path("stories").get(0).path("trial_id").asString(), "first").
							isEqualTo("t1");
						Path output = Path.of(command.get(4));
						Path activity = output.resolveSibling("activity-1.json");
						ActivityFile.write(json, activity, new SessionEvidence(List.of(
							new SessionEvidence.Tool(1, "root", "Read", "notes.md", false, null, "text")),
							List.of("text")));
						ObjectNode manifest = json.createObjectNode().put("format_version", 1).
							put("form", "peer-form-7");
						manifest.putObject("activities").put("t1", activity.getFileName().toString());
						manifest.putArray("refusals").addObject().put("trial_id", "t2").put("turn", 1).
							put("step", 2).put("reason", "A reply needs text.");
						Files.writeString(output, json.writeValueAsString(manifest));
					}
					catch (IOException e)
					{
						throw new UncheckedIOException(e);
					}
					return new PeerHarnessProcess("");
				});
			try (TestJvmScope scope = new TestJvmScope(jvm.temporaryDirectory(), executables))
			{
				RetainedNestedSessionClient retainedTrials = new RetainedNestedSessionClient(Optional::empty,
					scope.json(), Thread::yield);
				PeerTrialSessions sessions = new PeerTrialSessions(scope, artifact, metadata(), Route.SERVER,
					project.resolve("owner/requests"), project, project.resolve("results"), List::of,
					HarnessCapacity.unlimited(), retainedTrials);
				TrialStory story = new TrialStory(List.of(List.of(new StoryStep.WriteMessage(null, "done"))));

				StoryExpansion expansion = sessions.expandStories(List.of(new IdentifiedStory("t1", story),
					new IdentifiedStory("t2", story)));

				requireThat(launches[0], "launches").isEqualTo(1);
				requireThat(expansion.form(), "form").isEqualTo("peer-form-7");
				requireThat(expansion.activities().keySet(), "expanded").isEqualTo(Set.of("t1"));
				requireThat(expansion.activities().get("t1").entries(), "entries").isEqualTo(List.of(
					new SessionEvidence.Tool(1, "root", "Read", "notes.md", false, null, "text")));
				requireThat(expansion.refusals(), "refusals").isEqualTo(List.of(
					new StoryExpansion.Refusal("t2", 1, 2, "A reply needs text.")));
			}
		}
	}

	/**
	 * Provides the harness's trial metadata.
	 *
	 * @return the selected harness
	 */
	private static HarnessMetadata metadata()
	{
		FakeProfileInventory profiles = new FakeProfileInventory();
		return new HarnessMetadata(Harness.CLAUDE,
			new ProfileEvidence(profiles.inventory(), profiles.ranking(), Map.of()),
			ContractFixtures.evaluator().profile(), List.of(), "0".repeat(64), List.of(),
			new HarnessRuntime("test-1.0", 1, "1.0", 1, true), Optional.empty());
	}

	/**
	 * Writes one retained trial's effects and activity before its turn is exposed.
	 *
	 * @param retained the session results folder
	 * @return the retained transcript
	 * @throws IOException if a fixture file cannot be created
	 */
	private static Path evidence(Path retained) throws IOException
	{
		Files.createDirectories(retained.resolve("project"));
		Files.createDirectories(retained.resolve("initial-project"));
		Path artifacts = Files.createDirectories(retained.resolve("artifacts"));
		Path transcript = Files.writeString(artifacts.resolve("events.jsonl"), "{}\n");
		Files.writeString(artifacts.resolve("harness-evidence.json"), """
			{"format_version":1,
			"entries":[{"type":"hook","entry":{"turn":1,"agent":"root","hook":"SessionStart","status":"succeeded"}}],
			"received":[]}
			""");
		return transcript;
	}

	/**
	 * Describes the harness's first completed turn and then its result after the owner ends it early.
	 *
	 * @param json       the fixture mapper
	 * @param retained   the session's results folder
	 * @param transcript its event archive
	 * @return the harness's event stream
	 */
	private static String peerRecords(JsonMapper json, Path retained, Path transcript)
	{
		ObjectNode completed = json.createObjectNode().put("type", "completed").put("transcript", transcript.toString()).
			put("effects", retained.resolve("project").toString()).
			put("initial_project", retained.resolve("initial-project").toString()).
			put("prompt_sources", "none").put("requested_turns", 2).put("ended_early", false);
		completed.putArray("responses").addArray().add("first reply");
		completed.putArray("windows");
		completed.putArray("tool_calls");
		completed.putNull("usage");
		completed.putObject("settled_assertions");
		ObjectNode turn = json.createObjectNode().put("type", "turn").put("turn", 1);
		turn.set("session", completed);
		ObjectNode result = json.createObjectNode().put("type", "result").put("all_agents_tool_calls", 4);
		ObjectNode terminal = completed.deepCopy().put("ended_early", true);
		terminal.putObject("settled_assertions").put("reply", 1);
		result.set("session", terminal);
		return json.writeValueAsString(turn) + '\n' + json.writeValueAsString(result) + '\n';
	}

	/**
	 * Replays deterministic event bytes and captures the records the owner sends.
	 */
	private static final class PeerHarnessProcess extends Process
	{
		private final ByteArrayOutputStream received = new ByteArrayOutputStream();
		private final InputStream replies;

		/**
		 * Creates a replay process.
		 *
		 * @param records the harness's replies
		 */
		private PeerHarnessProcess(String records)
		{
			replies = new ByteArrayInputStream(records.getBytes(UTF_8));
		}

		@Override
		public OutputStream getOutputStream()
		{
			return received;
		}

		@Override
		public InputStream getInputStream()
		{
			return replies;
		}

		@Override
		public InputStream getErrorStream()
		{
			return InputStream.nullInputStream();
		}

		@Override
		public int waitFor()
		{
			return 0;
		}

		@Override
		public int exitValue()
		{
			return 0;
		}

		@Override
		public void destroy()
		{
		}
	}
}
