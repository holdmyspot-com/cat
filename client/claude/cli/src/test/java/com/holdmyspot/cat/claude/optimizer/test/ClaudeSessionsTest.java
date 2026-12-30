package com.holdmyspot.cat.claude.optimizer.test;

import com.holdmyspot.cat.common.JvmScope;

import com.holdmyspot.cat.common.fakes.test.GitProjects;
import com.holdmyspot.cat.common.fakes.test.TestJvmScope;

import com.holdmyspot.cat.common.fakes.test.Yielding;
import static com.holdmyspot.cat.common.optimizer.adapter.fakes.test.SessionRequestFixtures.partOf;
import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;
import static java.nio.file.FileVisitResult.CONTINUE;
import static java.nio.file.FileVisitResult.SKIP_SUBTREE;

import com.holdmyspot.cat.claude.ClaudeSessionHarness;
import com.holdmyspot.cat.claude.optimizer.ClaudeSessions;
import com.holdmyspot.cat.claude.runner.ClaudeRunnerCli;
import com.holdmyspot.cat.claude.secrets.ClaudeSessionsSecrets;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.PluginInfo;
import com.holdmyspot.cat.common.PortableFiles;
import com.holdmyspot.cat.common.PortablePaths;
import com.holdmyspot.cat.common.SessionDirectory;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.optimizer.adapter.RunnerSessions;
import com.holdmyspot.cat.common.optimizer.adapter.fakes.test.ContractAuthorFixtures;
import com.holdmyspot.cat.common.optimizer.adapter.fakes.test.RoleRuleFixtures;
import com.holdmyspot.cat.common.optimizer.contract.DerivedSource;
import com.holdmyspot.cat.common.optimizer.contract.Part;
import com.holdmyspot.cat.common.optimizer.contract.TestWorkspace;
import com.holdmyspot.cat.common.optimizer.contract.ToolCall;
import com.holdmyspot.cat.common.optimizer.contract.TrialPlugin;
import com.holdmyspot.cat.common.optimizer.contract.TrialProfile;
import com.holdmyspot.cat.common.optimizer.port.HookInvocation;
import com.holdmyspot.cat.common.optimizer.port.HookRegistration;
import com.holdmyspot.cat.common.optimizer.port.LoadedSources;
import com.holdmyspot.cat.common.optimizer.port.PluginBase;
import com.holdmyspot.cat.common.optimizer.port.RateLimitWindow;
import com.holdmyspot.cat.common.optimizer.port.RequestUsage;
import com.holdmyspot.cat.common.optimizer.port.SessionHandle;
import com.holdmyspot.cat.common.optimizer.port.SessionRequest;
import com.holdmyspot.cat.common.optimizer.port.SessionResult;
import com.holdmyspot.cat.common.optimizer.port.SessionRole;
import com.holdmyspot.cat.common.optimizer.port.TokenUsage;
import com.holdmyspot.cat.common.optimizer.inventory.Overlay;
import com.holdmyspot.cat.common.optimizer.port.UnreachableReference;
import com.holdmyspot.cat.common.optimizer.workspace.ForkTree;
import com.holdmyspot.cat.common.optimizer.workspace.Workspace;
import com.holdmyspot.cat.common.optimizer.workspace.WorktreeLinks;
import com.holdmyspot.cat.common.runner.HarnessCapacity;
import com.holdmyspot.cat.common.runner.HarnessRunnerOptions;
import com.holdmyspot.cat.common.runner.NestedSession;
import com.holdmyspot.cat.common.runner.SessionRequestAccess;
import com.holdmyspot.cat.common.runner.fakes.test.RequestingNestedSession;
import com.holdmyspot.cat.common.runner.fakes.test.ScriptedHarness;
import com.holdmyspot.cat.common.runner.fakes.test.ScriptedHarness.Turn;
import com.holdmyspot.cat.common.runner.fakes.test.ScriptedProcess.InterruptedTurn;
import com.holdmyspot.cat.common.runner.launcher.RunnerArguments;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.PrintWriter;
import java.io.StringReader;
import java.io.StringWriter;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.stream.Stream;

import org.testng.SkipException;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import tools.jackson.databind.json.JsonMapper;

/**
 * Tests {@link ClaudeSessions} over the real runner bridge with a scripted harness.
 * <p>
 * Inline rejection and error events use the fields documented by Anthropic's Agent SDK v0.2.163, which bundles
 * Claude Code 2.1.286, in
 * <a href="https://github.com/anthropics/claude-agent-sdk-python/blob/v0.2.163/src/claude_agent_sdk/types.py">
 * RateLimitInfo and ResultMessage</a>. Their values are representative parser inputs, not recorded provider outcomes.
 */
public final class ClaudeSessionsTest
{
	/**
	 * The model and reasoning effort of a session whose profile the test does not examine.
	 */
	private static final TrialProfile SESSION_PROFILE = new TrialProfile("model-a", "low");
	private static final Duration LIMIT = Duration.ofMinutes(5);

	/**
	 * Creates the test.
	 */
	public ClaudeSessionsTest()
	{
	}

	/**
	 * Reads the lines of a recorded harness event file.
	 *
	 * @param name the resource name below {@code optimizer}
	 * @return the lines
	 * @throws IOException if the resource cannot be read
	 */
	private static List<String> recorded(String name) throws IOException
	{
		try (InputStream stream = ClaudeSessionsTest.class.getResourceAsStream("/optimizer/" + name))
		{
			requireThat(stream, "resource").isNotNull();
			return new String(stream.readAllBytes(), UTF_8).lines().toList();
		}
	}

	/**
	 * Creates a port whose runner plays a script.
	 *
	 * @param jvm the borrowed process scope
	 * @param resultsFolder the directory for session folders
	 * @param capacity the shared capacity
	 * @param clock the clock for time limits
	 * @param arguments receives the runner's options for each session
	 * @param script what the harness does, turn by turn
	 * @return the port
	 */
	private static ClaudeSessions port(JvmScope jvm, Path resultsFolder, HarnessCapacity capacity, Clock clock,
		List<List<String>> arguments, List<Turn> script)
	{
		return port(jvm, resultsFolder, capacity, clock, arguments, script, new CopyOnWriteArrayList<>());
	}

	/**
	 * Creates a port and observes the prompts that CAT sends through the bridge.
	 *
	 * @param jvm the borrowed process scope
	 * @param resultsFolder the directory for session folders
	 * @param capacity the shared capacity
	 * @param clock the clock for time limits
	 * @param arguments receives the runner's options for each session
	 * @param script what the harness does, turn by turn
	 * @param requests receives the decoded prompts in turn order
	 * @return the port
	 */
	private static ClaudeSessions port(JvmScope jvm, Path resultsFolder, HarnessCapacity capacity, Clock clock,
		List<List<String>> arguments, List<Turn> script, List<String> requests)
	{
		RunnerSessions.Settings settings = new RunnerSessions.Settings(jvm, resultsFolder, resultsFolder, List::of, false,
			Map.of(), resultsFolder, capacity, clock, Yielding.fileReplacer());
		return ClaudeSessionsSecrets.getClaudeSessionsAccess().newClaudeSessions(settings, (options, input, output) ->
		{
			arguments.add(options);
			// Claude fails a turn that the caller interrupts
			ScriptedHarness.serve(Path.of(ScriptedHarness.optionValue(options, "--results")), "claude", script, input,
				output, requests, InterruptedTurn.FAILS);
		});
	}

	/**
	 * Returns the roles whose runner options are checked.
	 *
	 * @return the session roles
	 */
	@DataProvider
	public Object[][] sessionRoles()
	{
		return new Object[][] {{SessionRole.TRIAL}, {SessionRole.EVALUATOR}, {SessionRole.TRIAL_FAILURE_CLASSIFIER},
			{SessionRole.PROMPT_AUTHOR}, {SessionRole.CONTRACT_AUTHOR}};
	}

	/**
	 * Verifies that a trial passes exactly its plugins to the runner, CAT as the artifact to install and every other
	 * plugin on its own, that a trial without CAT does not install it, and that every other session installs no plugin
	 * and runs from the port's artifact.
	 *
	 * @param role the session's role
	 * @throws IOException if a fixture cannot be created or read
	 * @throws InterruptedException if the wait is interrupted
	 * @throws ExecutionException if the session cannot determine a result
	 * @throws TimeoutException if the session does not finish
	 */
	@Test(dataProvider = "sessionRoles", timeOut = 120_000)
	public void passesPluginsOnlyForTrialSessions(SessionRole role)
		throws IOException, InterruptedException, ExecutionException, TimeoutException
	{
		try (TestJvmScope jvm = new TestJvmScope())
		{
			// Requirement: R-E20
			try (TemporaryDirectories cleanup = new TemporaryDirectories())
			{
				Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-role-sessions-"));
				Path source = Files.createDirectories(root.resolve("source"));
				Path artifact = plugin(RoleRuleFixtures.write(root.resolve("artifact")), "cat");
				RunnerSessions.Settings settings = new RunnerSessions.Settings(jvm, artifact, root.resolve("results"), List::of,
					true, Map.of(), root, HarnessCapacity.unlimited(), Clock.systemUTC(), Yielding.fileReplacer());
				List<List<String>> arguments = new CopyOnWriteArrayList<>();
				ClaudeSessions sessions = ClaudeSessionsSecrets.getClaudeSessionsAccess().
					newClaudeSessions(settings, (options, input, output) ->
				{
					arguments.add(options);
					ScriptedHarness.serve(Path.of(ScriptedHarness.optionValue(options, "--results")), "claude",
						List.of(Turn.replies("ok")), input, output);
				});
				// CAT is recognized by its manifest's repository, whatever the user named it
				Path cat = plugin(root.resolve("plugins/workflow"), "workflow");
				Files.writeString(cat.resolve(".claude-plugin/plugin.json"), "{\"name\": \"workflow\", \"repository\": \"" +
					PluginInfo.CAT_REPOSITORY + "\"}\n");
				Path tools = plugin(root.resolve("plugins/tools"), "tools");
				List<Path> plugins = List.of();
				if (role == SessionRole.TRIAL)
					plugins = List.of(tools, cat);

				SessionResult result = await(sessions.start(new SessionRequest(role, partOf(role), source, List.of("brief"),
					List.of(), LIMIT, SESSION_PROFILE, TestWorkspace.NONE, plugins)));

				requireThat(result, "result").isInstanceOf(SessionResult.Completed.class);
				requireThat(arguments.size(), "arguments.size()").isEqualTo(1);
				List<String> options = arguments.getFirst();
				// Requirement: R-I9
				requireThat(options, "options").doesNotContain("--session-requests");
				if (role == SessionRole.TRIAL)
				{
					requireThat(options, "options").contains("--install-cat");
					requireThat(ScriptedHarness.optionValue(options, "--artifact"), "artifact").isEqualTo(cat.toString());
					requireThat(options.subList(0, 2), "plugin").isEqualTo(List.of("--plugin", tools.toString()));
					requireThat(options.lastIndexOf("--plugin"), "lastPlugin").isEqualTo(0);

					requireThat(await(sessions.start(new SessionRequest(role, partOf(role), source, List.of("brief"),
						List.of(), LIMIT, SESSION_PROFILE, TestWorkspace.NONE, List.of(tools)))), "withoutCat").
						isInstanceOf(SessionResult.Completed.class);
					requireThat(arguments.getLast(), "withoutCatOptions").doesNotContain("--install-cat");
					requireThat(ScriptedHarness.optionValue(arguments.getLast(), "--artifact"), "withoutCatArtifact").
						isEqualTo(artifact.toString());
					return;
				}
				requireThat(options, "options").doesNotContain("--install-cat").doesNotContain("--plugin");
				requireThat(ScriptedHarness.optionValue(options, "--artifact"), "artifact").isEqualTo(artifact.toString());
			}
		}
	}

	/**
	 * Writes a plugin manifest into a directory.
	 *
	 * @param directory the plugin directory
	 * @param name the plugin's name
	 * @return the directory
	 * @throws IOException if the manifest cannot be written
	 */
	private static Path plugin(Path directory, String name) throws IOException
	{
		Files.createDirectories(directory.resolve(".claude-plugin"));
		Files.writeString(directory.resolve(".claude-plugin/plugin.json"), "{\"name\": \"" + name + "\"}\n");
		return directory;
	}

	/**
	 * Returns each session role with a part that it may request.
	 *
	 * @return the roles and parts
	 */
	@DataProvider
	public Object[][] sessionParts()
	{
		return new Object[][] {{SessionRole.TRIAL, Part.DEVELOPMENT}, {SessionRole.TRIAL, Part.HELD_OUT},
			{SessionRole.EVALUATOR, Part.HELD_OUT}, {SessionRole.TRIAL_FAILURE_CLASSIFIER, Part.DEVELOPMENT},
			{SessionRole.PROMPT_AUTHOR, Part.DEVELOPMENT}, {SessionRole.CONTRACT_AUTHOR, Part.DEVELOPMENT},
			{SessionRole.EVALUATOR_TRIALS_AUTHOR, Part.DEVELOPMENT}, {SessionRole.ASSERTION_REWRITER, Part.DEVELOPMENT},
			{SessionRole.ALTERED_TEXT_AUTHOR, Part.DEVELOPMENT}, {SessionRole.EVALUATOR_REFUSAL_ANALYST, Part.DEVELOPMENT}};
	}

	/**
	 * Verifies that the held-out results folder beside the results folder exists before the session starts, that a
	 * session of the held-out part runs under it and is denied nothing, and that a session of the development part runs
	 * under the results folder, passes each listed held-out directory to the runner through {@code --deny-read} and
	 * passes the held-out results folder through {@code --cat-deny-read}.
	 *
	 * @param role the session's role
	 * @param part the part that the session may read
	 * @throws IOException          if a fixture cannot be created or read
	 * @throws InterruptedException if the wait is interrupted
	 * @throws ExecutionException   if the session cannot determine a result
	 * @throws TimeoutException     if the session does not finish
	 */
	@Test(dataProvider = "sessionParts", timeOut = 120_000)
	public void deniesHeldOutReadsToDevelopmentSessions(SessionRole role, Part part)
		throws IOException, InterruptedException, ExecutionException, TimeoutException
	{
		try (TestJvmScope jvm = new TestJvmScope())
		{
			// Requirement: R-E24
			try (TemporaryDirectories cleanup = new TemporaryDirectories())
			{
				Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-denied-reads-")).
					toRealPath();
				Path source = Files.createDirectories(root.resolve("source"));
				Path artifact = RoleRuleFixtures.write(root.resolve("artifact"));
				Path heldOut = Files.createDirectories(root.resolve("campaign/held_out"));
				Path resultsFolder = root.resolve("results");
				Path heldOutResultsFolder = root.resolve("results-held_out");
				RunnerSessions.Settings settings = new RunnerSessions.Settings(jvm, artifact, resultsFolder,
					() -> List.of(heldOut),
					false, Map.of(), root, HarnessCapacity.unlimited(), Clock.systemUTC(), Yielding.fileReplacer());
				List<List<String>> arguments = new CopyOnWriteArrayList<>();
				List<Boolean> heldOutResultsFolderExisted = new CopyOnWriteArrayList<>();
				ClaudeSessions sessions = ClaudeSessionsSecrets.getClaudeSessionsAccess().
					newClaudeSessions(settings, (options, input, output) ->
				{
					arguments.add(options);
					heldOutResultsFolderExisted.add(Files.isDirectory(heldOutResultsFolder));
					ScriptedHarness.serve(Path.of(ScriptedHarness.optionValue(options, "--results")), "claude",
						List.of(Turn.replies("ok")), input, output);
				});

				SessionResult result = await(sessions.start(new SessionRequest(role, part, source, List.of("brief"),
					List.of(), LIMIT, SESSION_PROFILE)));

				requireThat(result, "result").isInstanceOf(SessionResult.Completed.class);
				requireThat(arguments.size(), "arguments.size()").isEqualTo(1);
				requireThat(heldOutResultsFolderExisted, "heldOutResultsFolderExisted").isEqualTo(List.of(true));
				List<String> options = arguments.get(0);
				Path expectedResultsFolder;
				List<String> expectedDenied;
				List<String> expectedCatDenied;
				if (part == Part.HELD_OUT)
				{
					expectedResultsFolder = heldOutResultsFolder;
					expectedDenied = List.of();
					expectedCatDenied = List.of();
				}
				else
				{
					expectedResultsFolder = resultsFolder;
					expectedDenied = List.of(heldOut.toString());
					expectedCatDenied = List.of(heldOutResultsFolder.toString());
				}
				requireThat(ScriptedHarness.optionValue(options, "--results"), "resultsFolder").
					isEqualTo(expectedResultsFolder.toString());
				requireThat(optionValues(options, "--deny-read"), "denied").isEqualTo(expectedDenied);
				requireThat(optionValues(options, RunnerArguments.CAT_DENY_READ_OPTION), "catDenied").
					isEqualTo(expectedCatDenied);
				requireThat(((SessionResult.Completed) result).transcript().startsWith(expectedResultsFolder), "transcript").
					isTrue();
			}
		}
	}

	/**
	 * Returns the values that a runner's arguments pass for an option.
	 *
	 * @param options the runner arguments
	 * @param option  the option's name
	 * @return the argument after each occurrence of the option, in the order of the arguments
	 */
	private static List<String> optionValues(List<String> options, String option)
	{
		List<String> values = new ArrayList<>();
		for (int i = 0; i < options.size() - 1; ++i)
		{
			if (options.get(i).equals(option))
				values.add(options.get(i + 1));
		}
		return values;
	}

	/**
	 * Verifies that every session passes the host session's project to the runner through {@code --cat-deny-read}, so
	 * that the session cannot read the project's files around its own nested session.
	 *
	 * @param role the session's role
	 * @param part the part that the session may read
	 * @throws IOException          if a fixture cannot be created or read
	 * @throws InterruptedException if the wait is interrupted
	 * @throws ExecutionException   if the session cannot determine a result
	 * @throws TimeoutException     if the session does not finish
	 */
	@Test(dataProvider = "sessionParts", timeOut = 120_000)
	public void deniesHostProjectReads(SessionRole role, Part part)
		throws IOException, InterruptedException, ExecutionException, TimeoutException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-host-project-")).
				toRealPath();
			Path source = Files.createDirectories(project.resolve("source"));
			Path artifact = RoleRuleFixtures.write(project.resolve("artifact"));
			Path resultsFolder = project.resolve(".cat/sessions/session-1/optimizer-nested-sessions/claude");
			RunnerSessions.Settings settings = new RunnerSessions.Settings(jvm, artifact, resultsFolder, List::of, false,
				Map.of(), project, HarnessCapacity.unlimited(), Clock.systemUTC(), Yielding.fileReplacer(), Optional.empty(),
				project);
			List<List<String>> arguments = new CopyOnWriteArrayList<>();
			ClaudeSessions sessions = ClaudeSessionsSecrets.getClaudeSessionsAccess().
				newClaudeSessions(settings, (options, input, output) ->
			{
				arguments.add(options);
				ScriptedHarness.serve(Path.of(ScriptedHarness.optionValue(options, "--results")), "claude",
					List.of(Turn.replies("ok")), input, output);
			});

			SessionResult result = await(sessions.start(new SessionRequest(role, part, source, List.of("brief"),
				List.of(), LIMIT, SESSION_PROFILE)));

			requireThat(result, "result").isInstanceOf(SessionResult.Completed.class);
			requireThat(optionValues(arguments.get(0), RunnerArguments.CAT_DENY_READ_OPTION), "catDenied").
				contains(project.toString());
		}
	}

	/**
	 * Verifies that a contract author session receives its draft directory and the context file of the contract tools as
	 * the workspace files that the runner copies into the session's project, that nothing passes the project read-only,
	 * and that the runner denies the session reading only the held-out locations, so that the session may run the
	 * launcher and write the draft and the proposal file in its project.
	 *
	 * @throws IOException if a fixture cannot be created or read
	 * @throws InterruptedException if the wait is interrupted
	 * @throws ExecutionException if the session cannot determine a result
	 * @throws TimeoutException if the session does not finish
	 */
	@Test(timeOut = 120_000)
	public void contractAuthorWritesDraftAndRunsTools()
		throws IOException, InterruptedException, ExecutionException, TimeoutException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-contract-author-")).
				toRealPath();
			Path source = Files.createDirectories(root.resolve("source"));
			Path artifact = RoleRuleFixtures.write(root.resolve("artifact"));
			Path heldOut = Files.createDirectories(root.resolve("campaign/held_out"));
			Path launcher = root.resolve("image/bin/prompt-optimizer");
			RunnerSessions.Settings settings = new RunnerSessions.Settings(jvm, artifact, root.resolve("results"),
				() -> List.of(heldOut), false, Map.of(), root, HarnessCapacity.unlimited(), Clock.systemUTC(),
				Yielding.fileReplacer());
			List<List<String>> arguments = new CopyOnWriteArrayList<>();
			List<List<String>> received = new CopyOnWriteArrayList<>();
			ClaudeSessions sessions = ClaudeSessionsSecrets.getClaudeSessionsAccess().
				newClaudeSessions(settings, (options, input, output) ->
			{
				arguments.add(options);
				received.add(ContractAuthorFixtures.regularFiles(Path.of(ScriptedHarness.optionValue(options,
					"--workspace"))));
				ScriptedHarness.serve(Path.of(ScriptedHarness.optionValue(options, "--results")), "claude",
					List.of(Turn.replies("ok")), input, output);
			});

			SessionResult result = await(sessions.start(new SessionRequest(SessionRole.CONTRACT_AUTHOR,
				Part.DEVELOPMENT, source, List.of("brief"), List.of(), LIMIT, SESSION_PROFILE,
				ContractAuthorFixtures.files(JsonMapper.builder().build()), List.of())));

			requireThat(result, "result").isInstanceOf(SessionResult.Completed.class);
			List<String> options = arguments.getFirst();
			requireThat(ScriptedHarness.optionValue(options, "--project"), "project").isEqualTo(source.toString());
			requireThat(received, "received").isEqualTo(List.of(ContractAuthorFixtures.FILES));
			requireThat(options, "options").doesNotContain("--read-only-evidence");
			requireThat(optionValues(options, "--deny-read"), "denied").isEqualTo(List.of(heldOut.toString()));
			Path heldOutResults = root.resolve("results-held_out");
			requireThat(optionValues(options, RunnerArguments.CAT_DENY_READ_OPTION), "catDenied").
				isEqualTo(List.of(heldOutResults.toString()));
			for (Path path : List.of(heldOut, heldOutResults))
				requireThat(launcher.startsWith(path), "launcher.startsWith(" + path + ")").isFalse();
		}
	}

	/**
	 * Verifies that a development session started for a campaign in a session's CAT session directory runs under that
	 * session's results folder and is denied reading the {@code held_out} directories of the campaigns of every session
	 * and the session's held-out results folder.
	 *
	 * @throws IOException if a fixture cannot be created or read
	 * @throws InterruptedException if the wait is interrupted
	 * @throws ExecutionException if the session cannot determine a result
	 * @throws TimeoutException if the session does not finish
	 */
	@Test(timeOut = 120_000)
	public void deniesHeldOutReadsInSessionDirectory()
		throws IOException, InterruptedException, ExecutionException, TimeoutException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-session-denied-")).
				toRealPath();
			Path source = Files.createDirectories(root.resolve("source"));
			Path artifact = RoleRuleFixtures.write(root.resolve("artifact"));
			JsonMapper json = JsonMapper.builder().build();
			String sessionId = "2c4e6a8b-1d3f-4a5c-9e7b-0f2d4c6e8a1b";
			String otherSessionId = "5a7c9e1b-3d2f-4a6b-8c0e-9f1d3b5a7c2e";
			SessionDirectory session = GitProjects.openSession(root, sessionId, ClaudeSessionHarness.HARNESS,
				root.resolve("configuration"), Instant.EPOCH, json);
			Path heldOut = Files.createDirectories(session.campaigns().resolve("c1/held_out"));
			Path otherHeldOut = Files.createDirectories(root.resolve(".cat/sessions/" + otherSessionId +
				"/optimizer/c2/held_out"));
			RunnerSessions.Settings settings = new RunnerSessions.Settings(jvm, artifact, session.resultsFolder("claude"),
				() -> List.of(heldOut, otherHeldOut), false, Map.of(), root, HarnessCapacity.unlimited(),
				Clock.systemUTC(), Yielding.fileReplacer());
			List<List<String>> arguments = new CopyOnWriteArrayList<>();
			ClaudeSessions sessions = ClaudeSessionsSecrets.getClaudeSessionsAccess().
				newClaudeSessions(settings, (options, input, output) ->
			{
				arguments.add(options);
				ScriptedHarness.serve(Path.of(ScriptedHarness.optionValue(options, "--results")), "claude",
					List.of(Turn.replies("ok")), input, output);
			});

			SessionResult result = await(sessions.start(new SessionRequest(SessionRole.PROMPT_AUTHOR,
				Part.DEVELOPMENT, source, List.of("brief"), List.of(), LIMIT, SESSION_PROFILE)));

			requireThat(result, "result").isInstanceOf(SessionResult.Completed.class);
			List<String> options = arguments.getFirst();
			Path sessionDirectory = root.resolve(".cat/sessions/" + sessionId);
			requireThat(ScriptedHarness.optionValue(options, "--results"), "resultsFolder").
				isEqualTo(sessionDirectory.resolve("optimizer-nested-sessions/claude").toString());
			requireThat(optionValues(options, "--deny-read"), "denied").isEqualTo(List.of(
				sessionDirectory.resolve("optimizer/c1/held_out").toString(),
				root.resolve(".cat/sessions/" + otherSessionId + "/optimizer/c2/held_out").toString()));
			requireThat(optionValues(options, RunnerArguments.CAT_DENY_READ_OPTION), "catDenied").isEqualTo(List.of(
				sessionDirectory.resolve("optimizer-nested-sessions/claude-held_out").toString()));
		}
	}

	/**
	 * Returns each settings file that outranks CAT's isolated settings, with a setting that turns off the sandbox
	 * that denies held-out reads and the setting's name.
	 *
	 * @return the file's location, its content and the setting's name
	 */
	@DataProvider
	public Object[][] exposingSettings()
	{
		List<Object[]> rows = new ArrayList<>();
		for (String location : List.of("managed", ".claude/settings.json", ".claude/settings.local.json"))
		{
			rows.add(new Object[]{location, "{\"sandbox\": {\"enabled\": false}}", "sandbox.enabled"});
			rows.add(new Object[]{location, "{\"sandbox\": {\"allowUnsandboxedCommands\": true}}",
				"sandbox.allowUnsandboxedCommands"});
			rows.add(new Object[]{location, "{\"sandbox\": {\"excludedCommands\": [\"cat\"]}}",
				"sandbox.excludedCommands"});
			rows.add(new Object[]{location, "{\"sandbox\": {\"filesystem\": {\"allowRead\": [\"/tmp/held-out\"]}}}",
				"sandbox.filesystem.allowRead"});
		}
		return rows.toArray(Object[][]::new);
	}

	/**
	 * Verifies that a managed or project settings file that turns off the sandbox, lets commands run outside it,
	 * excludes commands from it, or re-allows reads that it denies is reported with the file and the setting, and
	 * that the message asks the user to remove the setting and run {@code start} again.
	 *
	 * @param location {@code managed} for the managed settings file, or the project-relative path of the file
	 * @param content the file's content
	 * @param setting the name of the setting that the message names
	 * @throws IOException if a fixture cannot be created or read
	 */
	@Test(dataProvider = "exposingSettings")
	public void reportsSettingThatTurnsOffTheSandbox(String location, String content, String setting)
		throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope())
		{
			// Requirement: R-E24
			try (TemporaryDirectories cleanup = new TemporaryDirectories())
			{
				Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-exposure-")).
					toRealPath();
				Path project = Files.createDirectories(root.resolve("project"));
				Path managed = root.resolve("managed-settings.json");
				Path file;
				if (location.equals("managed"))
					file = managed;
				else
					file = project.resolve(location);
				Files.createDirectories(file.getParent());
				Files.writeString(file, content, UTF_8);

				Optional<String> exposure = exposurePort(jvm, root, managed).findHeldOutExposure(project);

				requireThat(exposure.isPresent(), "exposure.isPresent").isTrue();
				requireThat(exposure.orElseThrow(), "exposure").contains(file.toString()).contains(setting).
					contains("held-out").contains("run `start` again");
			}
		}
	}

	/**
	 * Verifies that no exposure is reported when the managed and project settings files are absent, hold no sandbox
	 * settings, keep the sandbox on, or hold an empty or absent {@code sandbox.filesystem.allowRead}, and that the
	 * host's user settings, which CAT's isolated settings replace, are not consulted even when they turn the sandbox
	 * off.
	 *
	 * @throws IOException if a fixture cannot be created or read
	 */
	@Test
	public void reportsNoExposureWhenTheSandboxStaysOn() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope())
		{
			// Requirement: R-E24
			try (TemporaryDirectories cleanup = new TemporaryDirectories())
			{
				Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-exposure-")).
					toRealPath();
				Path project = Files.createDirectories(root.resolve("project"));
				Path managed = root.resolve("managed-settings.json");
				Files.writeString(root.resolve("settings.json"), "{\"sandbox\": {\"enabled\": false}}", UTF_8);
				ClaudeSessions sessions = exposurePort(jvm, root, managed);
				requireThat(sessions.findHeldOutExposure(project), "absent").isEmpty();

				Files.writeString(managed, "{\"permissions\": {\"allow\": []}}", UTF_8);
				Files.createDirectories(project.resolve(".claude"));
				Files.writeString(project.resolve(".claude/settings.json"),
					"{\"sandbox\": {\"enabled\": true, \"allowUnsandboxedCommands\": false, \"excludedCommands\": []," +
						" \"filesystem\": {\"allowRead\": []}}}", UTF_8);
				Files.writeString(project.resolve(".claude/settings.local.json"),
					"{\"sandbox\": {\"filesystem\": {\"allowWrite\": [\"/tmp\"]}}}", UTF_8);
				requireThat(sessions.findHeldOutExposure(project), "sandboxOn").isEmpty();
			}
		}
	}

	/**
	 * Verifies that a project settings file that is not a regular file, such as the {@code /dev/null} that a sandboxed
	 * Claude Code session mounts over each project settings file that does not exist, counts as absent, so
	 * {@code start} gets past the check as it does for a project without the file, and that a real settings file
	 * beside such a placeholder is still read. A directory stands in for the placeholder, because a test cannot mount
	 * a device and a directory is not a regular file on every platform.
	 *
	 * @throws IOException if a fixture cannot be created or read
	 */
	@Test
	public void treatsNonRegularSettingsAsAbsent() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope())
		{
			try (TemporaryDirectories cleanup = new TemporaryDirectories())
			{
				Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-exposure-")).
					toRealPath();
				Path project = Files.createDirectories(root.resolve("project"));
				Path local = project.resolve(".claude/settings.local.json");
				Files.createDirectories(project.resolve(".claude/settings.json"));
				Files.createDirectories(local);
				ClaudeSessions sessions = exposurePort(jvm, root, root.resolve("managed-settings.json"));

				requireThat(sessions.findHeldOutExposure(project), "placeholders").isEmpty();

				Files.delete(local);
				Files.writeString(local, "{\"sandbox\": {\"enabled\": false}}", UTF_8);

				requireThat(sessions.findHeldOutExposure(project).orElseThrow(), "realFile").
					contains(local.toString()).contains("sandbox.enabled");
			}
		}
	}

	/**
	 * Verifies that an empty project settings file that nobody may write and that Git does not track, which Claude
	 * Code's sandbox leaves at each absent protected path while a command runs in the project, counts as absent, so
	 * {@code start} gets past the check, and that a real settings file beside it is still read.
	 *
	 * @throws IOException if a fixture cannot be created or read
	 */
	@Test
	public void treatsSandboxPlaceholderSettingsAsAbsent() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope())
		{
			// Requirement: R-I123
			try (TemporaryDirectories cleanup = new TemporaryDirectories())
			{
				Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-exposure-")).
					toRealPath();
				if (!PortableFiles.hasModes(root))
					throw new SkipException("The file system has no POSIX modes, and no such sandbox runs on it");
				Path project = Files.createDirectories(root.resolve("project"));
				Path local = project.resolve(".claude/settings.local.json");
				Files.createDirectories(local.getParent());
				PortableFiles.setReadOnly(Files.writeString(project.resolve(".claude/settings.json"), "", UTF_8));
				PortableFiles.setReadOnly(Files.writeString(local, "", UTF_8));
				ClaudeSessions sessions = exposurePort(jvm, root, root.resolve("managed-settings.json"));

				requireThat(sessions.findHeldOutExposure(project), "placeholders").isEmpty();

				Files.delete(local);
				Files.writeString(local, "{\"sandbox\": {\"enabled\": false}}", UTF_8);

				requireThat(sessions.findHeldOutExposure(project).orElseThrow(), "realFile").
					contains(local.toString()).contains("sandbox.enabled");
			}
		}
	}

	/**
	 * Verifies that a managed settings file that has the shape of a sandbox placeholder file, empty, untracked and
	 * writable by nobody, is read as any managed settings file is, and so is reported as not a JSON object: the sandbox
	 * leaves its files at the project's protected paths, not at the host administrator's.
	 *
	 * @throws IOException if a fixture cannot be created or read
	 */
	@Test
	public void reportsPlaceholderShapedManaged() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope())
		{
			// Requirement: R-I123
			try (TemporaryDirectories cleanup = new TemporaryDirectories())
			{
				Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-exposure-")).
					toRealPath();
				if (!PortableFiles.hasModes(root))
					throw new SkipException("The file system has no POSIX modes, and no such sandbox runs on it");
				Path project = Files.createDirectories(root.resolve("project"));
				Path managed = root.resolve("managed-settings.json");
				PortableFiles.setReadOnly(Files.writeString(managed, "", UTF_8));
				ClaudeSessions sessions = exposurePort(jvm, root, managed);

				requireThat(sessions.findHeldOutExposure(project).orElseThrow(), "exposure").
					contains(managed.toString()).contains("is not a JSON object");
			}
		}
	}

	/**
	 * Verifies that the port names no project settings file as unloaded and lists no unloaded setting of a project that
	 * has settings, a hook and an MCP server, because trials load them.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	// Requirement: R-I258
	@Test
	public void loadsAllProjectSettings() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-unloaded-"));
			Path project = Files.createDirectory(root.resolve("project"));
			write(project.resolve(".claude/settings.json"), """
				{"model": "model-a", "hooks": {"SessionStart": [{"hooks": [{"type": "command", "command": "./setup.sh"}]}]}}
				""");
			write(project.resolve(".mcp.json"), """
				{"mcpServers": {"docs": {"command": "docs-server"}}}
				""");
			ClaudeSessions sessions = exposurePort(jvm, root, root.resolve("managed-settings.json"));

			requireThat(sessions.unloadedSettingsFiles(), "unloadedSettingsFiles").isEmpty();
			requireThat(sessions.unloadedSettings(project), "unloadedSettings").isEmpty();
		}
	}

	/**
	 * Supplies settings files that are not JSON objects: where the file lies, and its text.
	 *
	 * @return for each case, {@code true} for the managed settings file or {@code false} for a project settings file,
	 *   and the file's text
	 */
	@DataProvider
	public Object[][] settingsThatAreNotObjects()
	{
		return new Object[][]
		{
			{false, ""},
			{false, "\n"},
			{false, "{not json"},
			{false, "[]"},
			{false, "null"},
			{false, "sandbox: off"},
			{true, ""},
			{true, " \n"},
			{true, "{not json"}
		};
	}

	/**
	 * Verifies that a settings file that is not a JSON object is reported with its path, so that {@code start} stops,
	 * whether it is malformed, holds another JSON value, or is empty or blank while someone may write it; only the empty
	 * file that nobody may write and that the sandbox leaves in a project counts as absent.
	 *
	 * @param managed {@code true} for the managed settings file, or {@code false} for a project settings file
	 * @param text    the file's text
	 * @throws IOException if a fixture cannot be created or read
	 */
	@Test(dataProvider = "settingsThatAreNotObjects")
	public void reportsSettingsThatAreNotObjects(boolean managed, String text) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope())
		{
			// Requirement: R-I123
			try (TemporaryDirectories cleanup = new TemporaryDirectories())
			{
				Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-exposure-")).
					toRealPath();
				Path project = Files.createDirectories(root.resolve("project"));
				Path managedFile = root.resolve("managed-settings.json");
				Path file;
				if (managed)
					file = managedFile;
				else
					file = project.resolve(".claude/settings.json");
				Files.createDirectories(file.getParent());
				Files.writeString(file, text, UTF_8);
				ClaudeSessions sessions = exposurePort(jvm, root, managedFile);

				requireThat(sessions.findHeldOutExposure(project).orElseThrow(), "exposure").
					contains(file.toString()).contains("is not a JSON object");
			}
		}
	}

	/**
	 * Returns the runner settings of a port whose host configuration directory is {@code root} and that starts no
	 * session.
	 *
	 * @param jvm  the borrowed process scope
	 * @param root the host configuration directory
	 * @return the settings
	 */
	private static RunnerSessions.Settings exposureSettings(JvmScope jvm, Path root)
	{
		return new RunnerSessions.Settings(jvm, root, root.resolve("results"), List::of, false, Map.of(), root,
			HarnessCapacity.unlimited(), Clock.systemUTC(), Yielding.fileReplacer());
	}

	/**
	 * Creates a port that reads the given managed settings file and whose host configuration directory is
	 * {@code root}.
	 *
	 * @param jvm the borrowed process scope
	 * @param root the host configuration directory
	 * @param managed the managed settings file
	 * @return the port
	 */
	private static ClaudeSessions exposurePort(JvmScope jvm, Path root, Path managed)
	{
		return ClaudeSessionsSecrets.getClaudeSessionsAccess().newClaudeSessions(exposureSettings(jvm, root),
			(_, _, _) ->
			{
				throw new AssertionError("No session may start");
			}, List.of(managed));
	}

	/**
	 * Creates a request.
	 *
	 * @param source the directory that the session works in
	 * @param readOnly the evidence that the session may read
	 * @param turns the turns
	 * @return the request
	 */
	private static SessionRequest request(Path source, List<Path> readOnly, String... turns)
	{
		return request(SESSION_PROFILE, source, readOnly, turns);
	}

	/**
	 * Creates a request under a profile.
	 *
	 * @param profile the model and reasoning effort that the session starts under
	 * @param source the directory that the session works in
	 * @param readOnly the evidence that the session may read
	 * @param turns the turns
	 * @return the request
	 */
	private static SessionRequest request(TrialProfile profile, Path source, List<Path> readOnly, String... turns)
	{
		return new SessionRequest(SessionRole.TRIAL, Part.DEVELOPMENT, source, List.of(turns), readOnly, LIMIT, profile);
	}

	/**
	 * Waits for a session's result.
	 *
	 * @param handle the session
	 * @return the result
	 * @throws InterruptedException if the wait is interrupted
	 * @throws ExecutionException if the session could not determine a result
	 * @throws TimeoutException if the session does not end
	 */
	private static SessionResult await(SessionHandle handle)
		throws InterruptedException, ExecutionException, TimeoutException
	{
		return handle.completion().toCompletableFuture().get(60, TimeUnit.SECONDS);
	}

	/**
	 * Verifies that CAT preserves prompt and response order through the bridge, records the unchanged event lines,
	 * selects the nested session's project directory, removes its isolated home and derives usage, tool calls and prompt
	 * sources from recorded events. The observed model and parsed rate-limit windows are retained in the completed
	 * result.
	 *
	 * @throws IOException if a fixture cannot be created or read
	 * @throws InterruptedException if the wait is interrupted
	 * @throws ExecutionException if the session cannot determine a result
	 * @throws TimeoutException if the session does not finish
	 */
	@Test(timeOut = 120_000)
	public void completesEveryTurnWithObservedEvidence()
		throws IOException, InterruptedException, ExecutionException, TimeoutException
	{
		try (TestJvmScope jvm = new TestJvmScope())
		{
			// Requirement: R-C9
			// Requirement: R-E13
			// Requirement: R-E16
			// Requirement: R-E6
			try (TemporaryDirectories cleanup = new TemporaryDirectories())
			{
				Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-sessions-"));
				Path source = Files.createDirectories(root.resolve("source"));
				List<String> events = new ArrayList<>(recorded("claude-single-turn.jsonl"));
				events.addAll(recorded("claude-tool-calls.jsonl"));
				List<Turn> script = List.of(Turn.replies("first", events.toArray(String[]::new)),
					Turn.replies("second"));
				List<String> requests = new CopyOnWriteArrayList<>();
				ClaudeSessions sessions = port(jvm, root.resolve("results"), HarnessCapacity.unlimited(), Clock.systemUTC(),
					new CopyOnWriteArrayList<>(), script, requests);

				SessionResult result = await(sessions.start(request(source, List.of(), "one \"quoted\"", "two\nlines")));

				requireThat(requests, "requests").isEqualTo(List.of("one \"quoted\"", "two\nlines"));
				requireThat(result, "result").isInstanceOf(SessionResult.Completed.class);
				SessionResult.Completed completed = (SessionResult.Completed) result;
				requireThat(completed.responses(), "responses").isEqualTo(List.of(List.of("first"), List.of("second")));
				requireThat(completed.toolCalls(), "toolCalls").isEqualTo(List.of(
					new ToolCall("Bash", "true", 0), new ToolCall("Bash", "false", 1),
					new ToolCall("Read", null, null)));
				requireThat(completed.model(), "model").isEqualTo("claude-haiku-4-5-20251001");
				requireThat(completed.usage(), "usage").isEqualTo(new TokenUsage(56_055, 40_099, 565, 397));
				requireThat(completed.windows(), "windows").isEqualTo(List.of(
					new RateLimitWindow(0.3, Instant.ofEpochSecond(1_790_851_200L)),
					new RateLimitWindow(0.04, Instant.ofEpochSecond(1_791_064_800L))));
				requireThat(Files.readAllLines(completed.transcript()), "transcript").isEqualTo(events);
				requireThat(completed.effects(), "effects").isEqualTo(completed.transcript().getParent().getParent().
					resolve("project"));
				requireThat(completed.effects(), "effects").isDirectory();
				requireThat(Files.exists(completed.effects().resolveSibling("home")), "homeExists").isFalse();
				List<String> sources = completed.promptSources().lines().toList();
				requireThat(sources, "promptSources").contains("skill:cat:git-squash");
				requireThat(sources, "promptSources").contains("agent:cat:claude:optimize-medium");
			}
		}
	}

	/**
	 * Verifies that a session's handle reports each request of its subagents once, from the subagent transcripts that
	 * the runner copies into the session's folder when the session ends. A request has one line for each block of its
	 * content, and a resumed subagent's transcript can repeat an earlier request. The requests of the root agent's
	 * transcript are not reported, because the session's events report them.
	 *
	 * @throws IOException if a fixture cannot be created or read
	 * @throws InterruptedException if the wait is interrupted
	 * @throws ExecutionException if the session cannot determine a result
	 * @throws TimeoutException if the session does not finish
	 */
	@Test(timeOut = 120_000)
	public void reportsSubagentTranscriptRequestsOnce()
		throws IOException, InterruptedException, ExecutionException, TimeoutException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-subagents-"));
			Path source = Files.createDirectories(root.resolve("source"));
			ClaudeSessions sessions = port(jvm, root.resolve("results"), HarnessCapacity.unlimited(), Clock.systemUTC(),
				new CopyOnWriteArrayList<>(), List.of(Turn.replies("first")));
			SessionHandle handle = sessions.start(request(source, List.of(), "one"));
			SessionResult.Completed completed = (SessionResult.Completed) await(handle);
			// Stands for the copies that the runner makes of Claude Code's transcripts when the session ends
			Path transcripts = Files.createDirectories(completed.transcript().
				resolveSibling(NestedSession.SESSION_TRANSCRIPTS));
			Files.write(transcripts.resolve("0c4f.jsonl"), List.of(assistantRecord("msg_root", 1, 2, 3, 4, 0)));
			Files.write(transcripts.resolve("agent-a1.jsonl"), List.of(
				"""
				{"type":"user","message":{"role":"user","content":"find it"}}""",
				assistantRecord("msg_1", 3, 100, 20, 7, 2),
				assistantRecord("msg_1", 3, 100, 20, 7, 2),
				assistantRecord("msg_2", 1, 120, 0, 9, 0)));
			Files.write(transcripts.resolve("agent-b2.jsonl"), List.of(
				assistantRecord("msg_1", 3, 100, 20, 7, 2),
				assistantRecord("msg_3", 5, 0, 40, 11, 1)));

			List<RequestUsage> requests = handle.subagentRequests();

			requireThat(requests, "requests").isEqualTo(List.of(
				new RequestUsage("msg_1", new TokenUsage(123, 100, 7, 2)),
				new RequestUsage("msg_2", new TokenUsage(121, 120, 9, 0)),
				new RequestUsage("msg_3", new TokenUsage(45, 0, 11, 1))));
		}
	}

	/**
	 * Verifies that a session whose folder holds no subagent transcripts, as when the runner could not copy them,
	 * completes and reports no subagent requests.
	 *
	 * @throws IOException if a fixture cannot be created or read
	 * @throws InterruptedException if the wait is interrupted
	 * @throws ExecutionException if the session cannot determine a result
	 * @throws TimeoutException if the session does not finish
	 */
	@Test(timeOut = 120_000)
	public void missingSubagentTranscriptsGiveNoRequests()
		throws IOException, InterruptedException, ExecutionException, TimeoutException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-subagents-"));
			Path source = Files.createDirectories(root.resolve("source"));
			ClaudeSessions sessions = port(jvm, root.resolve("results"), HarnessCapacity.unlimited(), Clock.systemUTC(),
				new CopyOnWriteArrayList<>(), List.of(Turn.replies("first")));
			SessionHandle handle = sessions.start(request(source, List.of(), "one"));

			SessionResult result = await(handle);

			requireThat(result, "result").isInstanceOf(SessionResult.Completed.class);
			requireThat(handle.subagentRequests(), "requests").isEmpty();
		}
	}

	/**
	 * Verifies that a subagent transcript, or a line of one, that CAT cannot read or does not recognize gives no
	 * request, without failing, and that the other requests are still reported. Claude Code documents no format for its
	 * transcripts, so a later version can change them.
	 *
	 * @throws IOException if a fixture cannot be created or read
	 * @throws InterruptedException if the wait is interrupted
	 * @throws ExecutionException if the session cannot determine a result
	 * @throws TimeoutException if the session does not finish
	 */
	@Test(timeOut = 120_000)
	public void skipsUnreadableSubagentContent()
		throws IOException, InterruptedException, ExecutionException, TimeoutException
	{
		// Lines that are not JSON objects, such as a line that a stopped process left unfinished
		List<String> notRecords = List.of("not json", """
			{"type":"assistant","message":{"id":"msg_cut",""", "[1]", "\"assistant\"", "");
		// Records that do not describe a model request that this version of CAT knows
		List<String> notRequests = List.of(
			assistantRecord("msg_user", 1, 2, 3, 4, 0).replace("\"type\":\"assistant\"", "\"type\":\"user\""),
			assistantRecord("msg_moved", 1, 2, 3, 4, 0).replace("\"message\"", "\"response\""),
			assistantRecord("", 1, 2, 3, 4, 0),
			assistantRecord("msg_unnamed", 1, 2, 3, 4, 0).replace("\"id\":\"msg_unnamed\",", ""));
		// Requests with a count that is missing or is not a token count, which is unknown, not zero
		List<String> unknownCounts = List.of(
			assistantRecord("msg_missing", 1, 2, 3, 4, 0).replace(",\"output_tokens\":4", ""),
			assistantRecord("msg_thinking", 1, 2, 3, 4, 0).replace("{\"thinking_tokens\":0}", "null"),
			assistantRecord("msg_text", 1, 2, 3, 4, 0).replace("\"output_tokens\":4", "\"output_tokens\":\"4\""),
			assistantRecord("msg_negative", 1, 2, 3, -4, 0),
			assistantRecord("msg_huge", 1, 2, 3, 4, 0).replace("\"output_tokens\":4",
				"\"output_tokens\":99999999999999999999"));

		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-subagents-"));
			Path source = Files.createDirectories(root.resolve("source"));
			ClaudeSessions sessions = port(jvm, root.resolve("results"), HarnessCapacity.unlimited(), Clock.systemUTC(),
				new CopyOnWriteArrayList<>(), List.of(Turn.replies("first")));
			SessionHandle handle = sessions.start(request(source, List.of(), "one"));
			SessionResult.Completed completed = (SessionResult.Completed) await(handle);
			Path transcripts = Files.createDirectories(completed.transcript().
				resolveSibling(NestedSession.SESSION_TRANSCRIPTS));
			// A file that is not text and a folder where a file belongs, both read before the readable file
			Files.write(transcripts.resolve("agent-bytes.jsonl"), new byte[]{(byte) 0xC3, (byte) 0x28, '\n'});
			Files.createDirectory(transcripts.resolve("agent-folder.jsonl"));
			List<String> lines = new ArrayList<>(notRecords);
			lines.addAll(notRequests);
			lines.addAll(unknownCounts);
			lines.add(assistantRecord("msg_read", 1, 2, 3, 4, 0));
			Files.write(transcripts.resolve("agent-read.jsonl"), lines);

			List<RequestUsage> requests = handle.subagentRequests();

			requireThat(requests, "requests").isEqualTo(List.of(
				new RequestUsage("msg_read", new TokenUsage(6, 2, 4, 0))));
		}
	}

	/**
	 * Returns a line that a subagent's transcript holds for a model request, with the fields that CAT reads in the form
	 * that Claude Code 2.1.353 and 2.1.354 write them, and invented values.
	 *
	 * @param id            the request's message ID
	 * @param input         the input tokens that the cache neither served nor stored
	 * @param cacheRead     the input tokens that the cache served
	 * @param cacheCreation the input tokens that were stored in the cache
	 * @param output        the output tokens
	 * @param thinking      the reasoning tokens
	 * @return the line
	 */
	private static String assistantRecord(String id, long input, long cacheRead, long cacheCreation, long output,
		long thinking)
	{
		return """
			{"type":"assistant","isSidechain":true,"agentId":"a1","message":{"id":"%s","role":"assistant",\
			"model":"model-a","usage":{"input_tokens":%d,"cache_creation_input_tokens":%d,\
			"cache_read_input_tokens":%d,"output_tokens":%d,"output_tokens_details":{"thinking_tokens":%d}}}}""".
			formatted(id, input, cacheCreation, cacheRead, output, thinking);
	}

	/**
	 * Verifies that the runner receives the session's source as its project, and each read-only path as read-only
	 * evidence.
	 *
	 * @throws IOException if a fixture cannot be created or read
	 * @throws InterruptedException if the wait is interrupted
	 * @throws ExecutionException if the session cannot determine a result
	 * @throws TimeoutException if the session does not finish
	 */
	@Test(timeOut = 120_000)
	public void passesEvidenceToTheRunnerReadOnly()
		throws IOException, InterruptedException, ExecutionException, TimeoutException
	{
		try (TestJvmScope jvm = new TestJvmScope())
		{
			// Requirement: R-E13
			try (TemporaryDirectories cleanup = new TemporaryDirectories())
			{
				Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-sessions-"));
				Path source = Files.createDirectories(root.resolve("source"));
				Path first = Files.createDirectories(root.resolve("evidence-1"));
				Path second = Files.createDirectories(root.resolve("evidence-2"));
				List<List<String>> arguments = new CopyOnWriteArrayList<>();
				ClaudeSessions sessions = port(jvm, root.resolve("results"), HarnessCapacity.unlimited(), Clock.systemUTC(),
					arguments, List.of(Turn.replies("ok")));

				await(sessions.start(request(source, List.of(first, second), "evaluator")));

				requireThat(arguments.size(), "arguments.size()").isEqualTo(1);
				List<String> options = arguments.get(0);
				requireThat(ScriptedHarness.optionValue(options, "--project"), "project").isEqualTo(source.toString());
				int firstEvidence = options.indexOf("--read-only-evidence");
				requireThat(firstEvidence, "firstEvidence").isGreaterThanOrEqualTo(0);
				requireThat(options.subList(firstEvidence, firstEvidence + 4), "evidenceOptions").isEqualTo(List.of(
					"--read-only-evidence", first.toString(), "--read-only-evidence", second.toString()));
			}
		}
	}

	/**
	 * Verifies that an evaluator request sends its source as the project and each evidence path as read-only evidence.
	 *
	 * @throws IOException if a fixture cannot be created or read
	 * @throws InterruptedException if the wait is interrupted
	 * @throws ExecutionException if the session cannot determine a result
	 * @throws TimeoutException if the session does not finish
	 */
	@Test(timeOut = 120_000)
	public void passesEvaluatorEvidenceToRunnerReadOnly()
		throws IOException, InterruptedException, ExecutionException, TimeoutException
	{
		try (TestJvmScope jvm = new TestJvmScope())
		{
			// Requirement: R-E13
			try (TemporaryDirectories cleanup = new TemporaryDirectories())
			{
				Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-sessions-"));
				Path source = Files.createDirectories(root.resolve("source"));
				Path first = Files.createDirectories(root.resolve("evidence-1"));
				Path second = Files.createDirectories(root.resolve("evidence-2"));
				List<List<String>> arguments = new CopyOnWriteArrayList<>();
				ClaudeSessions sessions = port(jvm, root.resolve("results"), HarnessCapacity.unlimited(), Clock.systemUTC(),
					arguments, List.of(Turn.replies("ok")));
				SessionRequest request = new SessionRequest(SessionRole.EVALUATOR, Part.HELD_OUT, source, List.of("evaluator"),
					List.of(first, second), LIMIT, SESSION_PROFILE);

				SessionResult result = await(sessions.start(request));

				requireThat(result, "result").isInstanceOf(SessionResult.Completed.class);
				requireThat(arguments.size(), "arguments.size()").isEqualTo(1);
				List<String> options = arguments.get(0);
				requireThat(ScriptedHarness.optionValue(options, "--project"), "project").isEqualTo(source.toString());
				requireThat(options.stream().filter("--read-only-evidence"::equals).count(), "evidenceCount").isEqualTo(2L);
				int firstEvidence = options.indexOf("--read-only-evidence");
				requireThat(firstEvidence, "firstEvidence").isGreaterThanOrEqualTo(0);
				requireThat(options.subList(firstEvidence, firstEvidence + 4), "evidenceOptions").isEqualTo(List.of(
					"--read-only-evidence", first.toString(), "--read-only-evidence", second.toString()));
			}
		}
	}

	/**
	 * Verifies that a trial asks the runner for session transcripts, so that the tool results its agents received can
	 * be read, and that an evaluator does not.
	 *
	 * @throws IOException if a fixture cannot be created or read
	 * @throws InterruptedException if the wait is interrupted
	 * @throws ExecutionException if the session cannot determine a result
	 * @throws TimeoutException if the session does not finish
	 */
	@Test(timeOut = 120_000)
	public void trialsAskForSessionTranscripts()
		throws IOException, InterruptedException, ExecutionException, TimeoutException
	{
		try (TestJvmScope jvm = new TestJvmScope())
		{
			// Requirement: R-I7
			try (TemporaryDirectories cleanup = new TemporaryDirectories())
			{
				Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-sessions-"));
				Path source = Files.createDirectories(root.resolve("source"));
				List<List<String>> arguments = new CopyOnWriteArrayList<>();
				ClaudeSessions sessions = port(jvm, root.resolve("results"), HarnessCapacity.unlimited(), Clock.systemUTC(),
					arguments, List.of(Turn.replies("ok")));

				await(sessions.start(request(source, List.of(), "trial")));
				await(sessions.start(new SessionRequest(SessionRole.EVALUATOR, Part.HELD_OUT, source, List.of("evaluator"),
					List.of(), LIMIT, SESSION_PROFILE)));

				requireThat(arguments.size(), "arguments.size()").isEqualTo(2);
				requireThat(arguments.get(0).contains("--session-transcripts"), "trial").isTrue();
				requireThat(arguments.get(1).contains("--session-transcripts"), "evaluator").isFalse();
			}
		}
	}

	/**
	 * Verifies that only a trial and an evaluator are launched with a session role, which gives them their tools and
	 * prompt cache lifetime, and that every author role keeps Claude Code's defaults.
	 *
	 * @param role the session's role
	 * @throws IOException if a fixture cannot be created or read
	 * @throws InterruptedException if the wait is interrupted
	 * @throws ExecutionException if the session cannot determine a result
	 * @throws TimeoutException if the session does not finish
	 */
	@Test(dataProvider = "sessionRoles", timeOut = 120_000)
	public void launchesOnlyTrialAndEvaluatorWithRole(SessionRole role)
		throws IOException, InterruptedException, ExecutionException, TimeoutException
	{
		try (TestJvmScope jvm = new TestJvmScope())
		{
			try (TemporaryDirectories cleanup = new TemporaryDirectories())
			{
				Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-sessions-"));
				Path source = Files.createDirectories(root.resolve("source"));
				List<List<String>> arguments = new CopyOnWriteArrayList<>();
				Path artifact = plugin(RoleRuleFixtures.write(root.resolve("artifact")), "cat");
				RunnerSessions.Settings settings = new RunnerSessions.Settings(jvm, artifact, root.resolve("results"), List::of,
					true, Map.of(), root, HarnessCapacity.unlimited(), Clock.systemUTC(), Yielding.fileReplacer());
				ClaudeSessions sessions = ClaudeSessionsSecrets.getClaudeSessionsAccess().
					newClaudeSessions(settings, (options, input, output) ->
				{
					arguments.add(options);
					ScriptedHarness.serve(Path.of(ScriptedHarness.optionValue(options, "--results")), "claude",
						List.of(Turn.replies("ok")), input, output);
				});

				await(sessions.start(new SessionRequest(role, partOf(role), source, List.of("go"), List.of(), LIMIT,
					SESSION_PROFILE, TestWorkspace.NONE, List.of())));

				List<String> options = arguments.getFirst();
				if (role == SessionRole.TRIAL)
					requireThat(ScriptedHarness.optionValue(options, "--session-role"), "trial").isEqualTo("trial");
				else if (role == SessionRole.EVALUATOR)
					requireThat(ScriptedHarness.optionValue(options, "--session-role"), "evaluator").isEqualTo("evaluator");
				else
					requireThat(options, "options").doesNotContain("--session-role");
			}
		}
	}

	/**
	 * Verifies that a trial on the control source loads only {@code CLAUDE.md} files, so that Claude Code does not load
	 * {@code AGENTS.md} in place of the emptied target, and that another trial keeps the user's choice.
	 *
	 * @throws IOException if a fixture cannot be created or read
	 * @throws InterruptedException if the wait is interrupted
	 * @throws ExecutionException if the session cannot determine a result
	 * @throws TimeoutException if the session does not finish
	 */
	@Test(timeOut = 120_000)
	public void controlTrialLoadsOnlyClaudeMd()
		throws IOException, InterruptedException, ExecutionException, TimeoutException
	{
		try (TestJvmScope jvm = new TestJvmScope())
		{
			// Requirement: R-W10
			try (TemporaryDirectories cleanup = new TemporaryDirectories())
			{
				Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-sessions-"));
				Path source = Files.createDirectories(root.resolve("source"));
				List<List<String>> arguments = new CopyOnWriteArrayList<>();
				ClaudeSessions sessions = port(jvm, root.resolve("results"), HarnessCapacity.unlimited(), Clock.systemUTC(),
					arguments, List.of(Turn.replies("ok")));

				for (boolean controlSource : List.of(true, false))
				{
					await(sessions.start(new SessionRequest(SessionRole.TRIAL, Part.DEVELOPMENT, source, List.of("go"),
						List.of(), LIMIT, SESSION_PROFILE, TestWorkspace.NONE, List.of(), Optional.empty(),
						controlSource)));
				}

				requireThat(ScriptedHarness.optionValue(arguments.get(0), "--instruction-files"), "control").
					isEqualTo("claude-md");
				requireThat(arguments.get(1), "formal").doesNotContain("--instruction-files");
			}
		}
	}

	/**
	 * Verifies that CAT classifies its requested interrupt as Interrupted and retains the parsed windows when the
	 * bridge supplies a terminal completion. ResultMessage documents cancellation after interrupt; the test makes no
	 * claim about the native harness's stop timing.
	 *
	 * @throws IOException if a fixture cannot be created or read
	 * @throws InterruptedException if the wait is interrupted
	 * @throws ExecutionException if the session cannot determine a result
	 * @throws TimeoutException if the session does not finish
	 */
	@Test(timeOut = 120_000)
	public void reportsRequestedInterrupt()
		throws IOException, InterruptedException, ExecutionException, TimeoutException
	{
		try (TestJvmScope jvm = new TestJvmScope())
		{
			// Requirement: R-E15
			try (TemporaryDirectories cleanup = new TemporaryDirectories())
			{
				Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-sessions-"));
				Path source = Files.createDirectories(root.resolve("source"));
				CountDownLatch entered = new CountDownLatch(1);
				List<String> events = recorded("claude-single-turn.jsonl");
				List<Turn> script = List.of(Turn.blocksUntilInterrupted(events.toArray(String[]::new)).announcing(entered),
					Turn.replies("never"));
				ClaudeSessions sessions = port(jvm, root.resolve("results"), HarnessCapacity.unlimited(), Clock.systemUTC(),
					new CopyOnWriteArrayList<>(), script);
				SessionHandle handle = sessions.start(request(source, List.of(), "one", "two"));
				requireThat(entered.await(60, TimeUnit.SECONDS), "entered").isTrue();

				handle.interrupt();

				SessionResult result = await(handle);
				requireThat(result, "result").isInstanceOf(SessionResult.Interrupted.class);
				requireThat(result.windows().size(), "windows.size()").isEqualTo(2);
			}
		}
	}

	/**
	 * Verifies that a provider rejection for a rate limit holds the harness's sessions until the reported reset time,
	 * and that the session sends no further turn.
	 *
	 * @throws IOException if a fixture cannot be created or read
	 * @throws InterruptedException if the wait is interrupted
	 * @throws ExecutionException if the session cannot determine a result
	 * @throws TimeoutException if the session does not finish
	 */
	@Test(timeOut = 120_000)
	public void classifiesRateLimitRejection()
		throws IOException, InterruptedException, ExecutionException, TimeoutException
	{
		try (TestJvmScope jvm = new TestJvmScope())
		{
			// Requirement: R-E6
			try (TemporaryDirectories cleanup = new TemporaryDirectories())
			{
				Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-sessions-"));
				Path source = Files.createDirectories(root.resolve("source"));
				String rejected = "{\"type\":\"rate_limit_event\",\"rate_limit_info\":{\"status\":\"rejected\"," +
					"\"resetsAt\":1790851200,\"rateLimitType\":\"five_hour\",\"unifiedWindows\":{\"five_hour\":" +
					"{\"utilization\":1.0,\"resetsAt\":1790851200}}}}";
				List<String> requests = new CopyOnWriteArrayList<>();
				Instant resetsAt = Instant.ofEpochSecond(1_790_851_200L);
				HarnessCapacity capacity = HarnessCapacity.of(jvm.fileLocks(),
					root.resolve("locks"), 1, () ->
				{
					throw new AssertionError("The session must not wait for capacity");
				}, Clock.fixed(resetsAt.minus(Duration.ofHours(1)), ZoneOffset.UTC));
				ClaudeSessions sessions = port(jvm, root.resolve("results"), capacity, Clock.systemUTC(),
					new CopyOnWriteArrayList<>(),
					List.of(Turn.replies("limit", rejected), Turn.replies("never")), requests);

				SessionResult result = await(sessions.start(request(source, List.of(), "one", "two")));

				requireThat(result, "result").isEqualTo(new SessionResult.RateLimited(new HarnessCapacity.Hold(resetsAt, 0),
					List.of(new RateLimitWindow(1.0, resetsAt))));
				requireThat(capacity.hold(), "hold").isEqualTo(new HarnessCapacity.Hold(resetsAt, 0));
				requireThat(requests, "requests").isEqualTo(List.of("one"));
			}
		}
	}

	/**
	 * Verifies that CAT classifies an error result as an infrastructure failure, names the error and sends no further
	 * turn.
	 *
	 * @throws IOException if a fixture cannot be created or read
	 * @throws InterruptedException if the wait is interrupted
	 * @throws ExecutionException if the session cannot determine a result
	 * @throws TimeoutException if the session does not finish
	 */
	@Test(timeOut = 120_000)
	public void classifiesErrorResultAsFailure()
		throws IOException, InterruptedException, ExecutionException, TimeoutException
	{
		try (TestJvmScope jvm = new TestJvmScope())
		{
			// Requirement: R-E13
			try (TemporaryDirectories cleanup = new TemporaryDirectories())
			{
				Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-sessions-"));
				Path source = Files.createDirectories(root.resolve("source"));
				String error = "{\"type\":\"result\",\"subtype\":\"success\",\"is_error\":true,\"api_error_status\":500," +
					"\"terminal_reason\":\"model_error\",\"result\":\"details\"}";
				List<String> requests = new CopyOnWriteArrayList<>();
				ClaudeSessions sessions = port(jvm, root.resolve("results"), HarnessCapacity.unlimited(), Clock.systemUTC(),
					new CopyOnWriteArrayList<>(), List.of(Turn.replies("oops", error), Turn.replies("never")), requests);

				SessionResult result = await(sessions.start(request(source, List.of(), "one", "two")));

				requireThat(result, "result").isEqualTo(new SessionResult.Failed(
					"Claude reported an error result (api_error_status=500, terminal_reason=model_error)", List.of()));
				requireThat(requests, "requests").isEqualTo(List.of("one"));
			}
		}
	}

	/**
	 * Verifies that the instruction files that a Claude Code trial reads at the project root are {@code CLAUDE.md},
	 * {@code .claude/CLAUDE.md}, {@code CLAUDE.local.md} and every Markdown file below {@code .claude/rules}, in that
	 * order, and that other files are left out.
	 *
	 * @throws IOException if the files cannot be written
	 */
	@Test
	public void derivesClaudeInstructions() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-instructions-"));
			Path project = Files.createDirectories(root.resolve("project"));
			for (String file : List.of("CLAUDE.md", ".claude/CLAUDE.md", "CLAUDE.local.md", ".claude/rules/style.md",
				".claude/rules/java/testing.md", ".claude/rules/notes.txt", "docs/CLAUDE.md"))
			{
				Path path = project.resolve(file);
				Files.createDirectories(path.getParent());
				Files.writeString(path, "Instructions");
			}
			RunnerSessions.Settings settings = new RunnerSessions.Settings(jvm, root, root.resolve("results"), List::of,
				false, Map.of(), root, HarnessCapacity.unlimited(), Clock.systemUTC(), Yielding.fileReplacer());
			ClaudeSessions sessions = ClaudeSessionsSecrets.getClaudeSessionsAccess().newClaudeSessions(settings, (_, _, _) ->
			{
			});

			requireThat(sessions.loadedSources(project, List.of()).trials().stream().map(DerivedSource::path).toList(),
				"paths").isEqualTo(List.of("CLAUDE.md", ".claude/CLAUDE.md", "CLAUDE.local.md",
				".claude/rules/java/testing.md", ".claude/rules/style.md"));
		}
	}

	/**
	 * Verifies that the files that an instruction file imports through {@code @path} are listed after it, resolved
	 * against the importing file's directory, for at most four hops; and that a path in a code span or fenced code
	 * block, an email address, a missing file, a file outside the project and a file already listed are left out.
	 *
	 * @throws IOException if the files cannot be written
	 */
	@Test
	public void derivesImportedInstructions() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-imports-"));
			Path project = Files.createDirectories(root.resolve("project"));
			Map<String, String> files = Map.of(
				"CLAUDE.md", """
					@AGENTS.md
					Mention `@docs/span.md` or write to user@example.com, but read @docs/design\\ notes.md first.
					```
					@docs/fenced.md
					```
					@docs/a.md @docs/missing.md @../outside.md
					""",
				"AGENTS.md", "Answer briefly. @CLAUDE.md",
				"docs/a.md", "@b.md",
				"docs/b.md", "@c.md",
				"docs/c.md", "@d.md",
				"docs/d.md", "@e.md",
				"docs/e.md", "Too deep",
				"docs/design notes.md", "Design",
				"docs/span.md", "Span",
				"docs/fenced.md", "Fenced");
			for (Map.Entry<String, String> file : files.entrySet())
			{
				Path path = project.resolve(file.getKey());
				Files.createDirectories(path.getParent());
				Files.writeString(path, file.getValue());
			}
			Files.writeString(root.resolve("outside.md"), "Outside");
			RunnerSessions.Settings settings = new RunnerSessions.Settings(jvm, root, root.resolve("results"), List::of,
				false, Map.of(), root, HarnessCapacity.unlimited(), Clock.systemUTC(), Yielding.fileReplacer());
			ClaudeSessions sessions = ClaudeSessionsSecrets.getClaudeSessionsAccess().newClaudeSessions(settings, (_, _, _) ->
			{
			});

			requireThat(sessions.loadedSources(project, List.of()).trials().stream().map(DerivedSource::path).toList(),
				"paths").isEqualTo(List.of("CLAUDE.md", "AGENTS.md", "docs/design notes.md", "docs/a.md", "docs/b.md",
				"docs/c.md", "docs/d.md"));
		}
	}

	/**
	 * Verifies that an import of a missing file, and an import of a file outside the project, are reported as
	 * references that trials cannot receive, while an import that resolves in the project and a mention that names no
	 * file, such as a package scope, are not.
	 */
	@Test
	public void reportsUnreachableImports() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-imports-"));
			Path project = Files.createDirectories(root.resolve("project"));
			Files.writeString(project.resolve("CLAUDE.md"), """
				@AGENTS.md
				Install @types/node, then read @docs/missing.md and @../outside.md and @~/notes.md first
				""");
			Files.writeString(project.resolve("AGENTS.md"), "@./gone.txt");
			Files.writeString(root.resolve("outside.md"), "Outside");
			RunnerSessions.Settings settings = new RunnerSessions.Settings(jvm, root, root.resolve("results"), List::of,
				false, Map.of(), root, HarnessCapacity.unlimited(), Clock.systemUTC(), Yielding.fileReplacer());
			ClaudeSessions sessions = ClaudeSessionsSecrets.getClaudeSessionsAccess().newClaudeSessions(settings, (_, _, _) ->
			{
			});

			requireThat(sessions.loadedSources(project, List.of()).unreachable(), "unreachable").isEqualTo(List.of(
				new UnreachableReference("AGENTS.md", "./gone.txt", UnreachableReference.Problem.MISSING),
				new UnreachableReference("CLAUDE.md", "docs/missing.md", UnreachableReference.Problem.MISSING),
				new UnreachableReference("CLAUDE.md", "../outside.md", UnreachableReference.Problem.OUTSIDE_PROJECT),
				new UnreachableReference("CLAUDE.md", "~/notes.md", UnreachableReference.Problem.OUTSIDE_PROJECT)));
		}
	}

	/**
	 * Verifies that the imports of a prompt author's project that are links, to a file of the project and to a file
	 * outside it, are files that trials receive when they are read in the project as the session left it with the
	 * links that it started with, although the session's returned copy of the project holds no link.
	 *
	 * @throws IOException if a fixture file cannot be written
	 */
	@Test
	public void readsLinkedImportsOfPromptAuthorProject() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-linked-imports-"));
			Path project = Files.createDirectories(root.resolve("project"));
			Path external = Files.createDirectories(root.resolve("external")).resolve("reply-rules.md");
			Files.writeString(project.resolve("CLAUDE.md"), "Answer briefly.\n");
			Files.writeString(Files.createDirectories(project.resolve("shared")).resolve("handbook.md"), "Handbook\n");
			Files.writeString(external, "Close with the motto.\n");
			Files.createDirectories(project.resolve("docs"));
			Files.createSymbolicLink(project.resolve("docs/handbook.md"), Path.of("../shared/handbook.md"));
			Files.createSymbolicLink(project.resolve("docs/reply-rules.md"), external);
			Path campaign = root.resolve("campaign");
			ForkTree tree = ForkTree.record(project, campaign, Set.of(Path.of("CLAUDE.md"),
				Path.of("shared/handbook.md"), Path.of("docs/handbook.md"), Path.of("docs/reply-rules.md")));
			Workspace workspace = new Workspace(tree, campaign, campaign.resolve("worktree"), new WorktreeLinks()
			{
				@Override
				public boolean repair()
				{
					return true;
				}

				@Override
				public void recreate()
				{
				}
			});
			Path copy = workspace.prepareAuthoringCopy(Overlay.of(tree.inventory()));

			// The session imports both links, and the runner's copy of its project holds every file but no link
			Files.writeString(copy.resolve("CLAUDE.md"), "Answer briefly. @docs/handbook.md and @docs/reply-rules.md\n");
			Path effects = Files.createDirectories(root.resolve("effects"));
			try (Stream<Path> files = Files.walk(copy))
			{
				for (Path file : (Iterable<Path>) files::iterator)
				{
					Path target = effects.resolve(copy.relativize(file));
					if (Files.isDirectory(file, LinkOption.NOFOLLOW_LINKS))
						Files.createDirectories(target);
					else if (Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS))
						Files.copy(file, target);
				}
			}
			RunnerSessions.Settings settings = new RunnerSessions.Settings(jvm, root, root.resolve("results"), List::of,
				false, Map.of(), root, HarnessCapacity.unlimited(), Clock.systemUTC(), Yielding.fileReplacer());
			ClaudeSessions sessions = ClaudeSessionsSecrets.getClaudeSessionsAccess().newClaudeSessions(settings, (_, _, _) ->
			{
			});

			requireThat(sessions.loadedSources(effects, List.of()).unreachable(), "returned").isEqualTo(List.of(
				new UnreachableReference("CLAUDE.md", "docs/handbook.md", UnreachableReference.Problem.MISSING),
				new UnreachableReference("CLAUDE.md", "docs/reply-rules.md", UnreachableReference.Problem.MISSING)));
			LoadedSources loaded = sessions.loadedSources(workspace.linkedPromptAuthorEffects(copy, effects), List.of());
			requireThat(loaded.unreachable(), "linked").isEmpty();
			requireThat(loaded.trials().stream().map(DerivedSource::path).toList(), "trials").
				isEqualTo(List.of("CLAUDE.md", "docs/handbook.md", "docs/reply-rules.md"));
			workspace.deleteAuthoringCopies();
		}
	}

	/**
	 * Verifies that a project file that a hook of the project's settings or a server of the project's {@code .mcp.json}
	 * runs is listed with the hook's event or the server's name, whether the command names it through
	 * {@code CLAUDE_PROJECT_DIR} or relative to the project; and that a program name, a missing file and a file that is
	 * already listed are left out.
	 *
	 * @throws IOException if the files cannot be written
	 */
	@Test
	public void derivesFilesThatHooksAndServersRun() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-commands-"));
			Path project = Files.createDirectories(root.resolve("project"));
			write(project.resolve(".claude/settings.json"), """
				{"hooks": {"SessionStart": [{"hooks": [{"type": "command", \
				"command": "\\"$CLAUDE_PROJECT_DIR\\"/scripts/inject.sh"}]}], \
				"UserPromptSubmit": [{"hooks": [{"type": "command", \
				"command": "python3 tools/prompt.py --quiet && node missing.js"}]}]}}""");
			write(project.resolve(".claude/settings.local.json"), """
				{"hooks": {"Stop": [{"hooks": [{"type": "command", "command": "${CLAUDE_PROJECT_DIR}/scripts/inject.sh"}, \
				{"type": "command", "command": "$HOME/stop.sh"}]}]}}""");
			write(project.resolve(".mcp.json"), """
				{"mcpServers": {"docs": {"command": "node", "args": ["servers/docs.js"]}, \
				"web": {"type": "http", "url": "https://example.com/mcp"}}}""");
			for (String file : List.of("scripts/inject.sh", "tools/prompt.py", "servers/docs.js"))
				write(project.resolve(file), "script");
			RunnerSessions.Settings settings = new RunnerSessions.Settings(jvm, root, root.resolve("results"), List::of,
				false, Map.of(), root, HarnessCapacity.unlimited(), Clock.systemUTC(), Yielding.fileReplacer());
			ClaudeSessions sessions = ClaudeSessionsSecrets.getClaudeSessionsAccess().newClaudeSessions(settings, (_, _, _) ->
			{
			});

			List<DerivedSource> expected = List.of(
				new DerivedSource("scripts/inject.sh", "The SessionStart hook of `.claude/settings.json` runs this file"),
				new DerivedSource("tools/prompt.py",
					"The UserPromptSubmit hook of `.claude/settings.json` runs this file"),
				new DerivedSource("servers/docs.js", "The MCP server `docs` of `.mcp.json` runs this file"));
			LoadedSources loaded = sessions.loadedSources(project, List.of());
			requireThat(loaded.trials(), "trials").isEqualTo(expected);
			requireThat(loaded.production(), "production").isEqualTo(expected);
		}
	}

	/**
	 * Verifies that the user's sessions, but not trials, run each hook of the user's settings, each plugin that the
	 * settings enable and the trial plugins do not hold, and each MCP server of the user's configuration.
	 *
	 * @throws IOException if the files cannot be written
	 */
	@Test
	public void listsUserConfigurationThatTrialsLack() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-user-configuration-"));
			Path project = Files.createDirectories(root.resolve("project"));
			Path configuration = root.resolve("home/.claude");
			write(configuration.resolve("settings.json"), """
				{"hooks": {"SessionStart": [{"hooks": [{"type": "command", "command": "~/start.sh"}]}], \
				"Stop": [{"hooks": [{"type": "prompt", "prompt": "Check"}]}]}, \
				"enabledPlugins": {"tools@market": true, "extra@market": true, "off@market": false}}""");
			write(root.resolve("home/.claude.json"), """
				{"mcpServers": {"docs": {"command": "node", "args": ["docs.js"]}, \
				"web": {"type": "http", "url": "https://example.com/mcp"}}}""");
			List<PluginBase> plugins = List.of(new PluginBase(new TrialPlugin("tools@market", "b".repeat(64),
				new TrialPlugin.Installed(), List.of(), null), root.resolve("tools")));
			RunnerSessions.Settings settings = new RunnerSessions.Settings(jvm, root, root.resolve("results"), List::of,
				false, Map.of(), configuration, HarnessCapacity.unlimited(), Clock.systemUTC(), Yielding.fileReplacer());
			ClaudeSessions sessions = ClaudeSessionsSecrets.getClaudeSessionsAccess().newClaudeSessions(settings, (_, _, _) ->
			{
			});

			String settingsFile = PortablePaths.text(configuration.resolve("settings.json"));
			String serversFile = PortablePaths.text(root.resolve("home/.claude.json"));
			requireThat(sessions.loadedSources(project, plugins).homeOnly(), "homeOnly").isEqualTo(List.of(
				"the SessionStart hook `~/start.sh` of `" + settingsFile + "`",
				"the Stop hook of `" + settingsFile + "`",
				"the plugin `extra@market`",
				"the MCP server `docs` of `" + serversFile + "`",
				"the MCP server `web` of `" + serversFile + "`"));
		}
	}

	/**
	 * Verifies that malformed project MCP configuration fails source discovery.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void rejectsInvalidProjectConfiguration() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-invalid-project-config-"));
			Path project = Files.createDirectories(root.resolve("project"));
			Path configuration = project.resolve(".mcp.json");
			write(configuration, "{not json");
			RunnerSessions.Settings settings = new RunnerSessions.Settings(jvm, root, root.resolve("results"), List::of,
				false, Map.of(), root, HarnessCapacity.unlimited(), Clock.systemUTC(), Yielding.fileReplacer());
			ClaudeSessions sessions = ClaudeSessionsSecrets.getClaudeSessionsAccess().newClaudeSessions(settings,
				(_, _, _) ->
				{
				});

			IOException failure = null;
			try
			{
				sessions.loadedSources(project, List.of());
			}
			catch (IOException e)
			{
				failure = e;
			}
			requireThat(failure, "failure").isNotNull();
			requireThat(failure.getMessage(), "message").contains(configuration.toAbsolutePath().normalize().toString());
		}
	}

	/**
	 * Verifies that malformed user settings fail source discovery.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void rejectsInvalidUserConfiguration() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-invalid-user-config-"));
			Path project = Files.createDirectories(root.resolve("project"));
			Path configuration = root.resolve("home/.claude");
			Path settingsFile = configuration.resolve("settings.json");
			write(settingsFile, "{not json");
			RunnerSessions.Settings settings = new RunnerSessions.Settings(jvm, root, root.resolve("results"), List::of,
				false, Map.of(), configuration, HarnessCapacity.unlimited(), Clock.systemUTC(), Yielding.fileReplacer());
			ClaudeSessions sessions = ClaudeSessionsSecrets.getClaudeSessionsAccess().newClaudeSessions(settings,
				(_, _, _) ->
				{
				});

			IOException failure = null;
			try
			{
				sessions.loadedSources(project, List.of());
			}
			catch (IOException e)
			{
				failure = e;
			}
			requireThat(failure, "failure").isNotNull();
			requireThat(failure.getMessage(), "message").contains(settingsFile.toAbsolutePath().normalize().toString());
		}
	}

	/**
	 * Verifies that malformed user MCP configuration fails at either selected {@code .claude.json} location.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void rejectsMalformedUserServersConfiguration() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			for (boolean configured : List.of(false, true))
			{
				Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(),
					"cat-invalid-user-servers-"));
				Path project = Files.createDirectories(root.resolve("project"));
				Path directory = Files.createDirectories(root.resolve("home/.claude"));
				Path servers;
				Map<String, String> environment;
				if (configured)
				{
					servers = directory.resolve(".claude.json");
					environment = Map.of("CLAUDE_CONFIG_DIR", directory.toString());
				}
				else
				{
					servers = directory.resolveSibling(".claude.json");
					environment = Map.of();
				}
				write(servers, "{not json");
				RunnerSessions.Settings settings = new RunnerSessions.Settings(jvm, root, root.resolve("results"),
					List::of, false, environment, directory, HarnessCapacity.unlimited(), Clock.systemUTC(),
					Yielding.fileReplacer());
				ClaudeSessions sessions = ClaudeSessionsSecrets.getClaudeSessionsAccess().newClaudeSessions(settings,
					(_, _, _) ->
					{
					});

				IOException failure = null;
				try
				{
					sessions.loadedSources(project, List.of());
				}
				catch (IOException e)
				{
					failure = e;
				}
				requireThat(failure, "failure").isNotNull();
				requireThat(failure.getMessage(), "message").contains(servers.toAbsolutePath().normalize().toString());
			}
		}
	}

	/**
	 * Verifies that malformed present plugin manifests and hooks files fail hook discovery.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void rejectsMalformedPluginConfiguration() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-invalid-plugin-config-"));
			Path project = Files.createDirectories(root.resolve("project"));
			Path plugin = root.resolve("plugin");
			Path manifest = plugin.resolve(".claude-plugin/plugin.json");
			Path hooks = plugin.resolve("hooks/hooks.json");
			Files.createDirectories(manifest.getParent());
			Files.createDirectories(hooks.getParent());
			write(manifest, "{not json");
			List<PluginBase> plugins = List.of(new PluginBase(new TrialPlugin("plugin", "a".repeat(64),
				new TrialPlugin.Installed(), List.of(), null), plugin));
			RunnerSessions.Settings settings = new RunnerSessions.Settings(jvm, root, root.resolve("results"), List::of,
				false, Map.of(), root, HarnessCapacity.unlimited(), Clock.systemUTC(), Yielding.fileReplacer());
			ClaudeSessions sessions = ClaudeSessionsSecrets.getClaudeSessionsAccess().newClaudeSessions(settings,
				(_, _, _) ->
				{
				});
			IOException manifestFailure = null;
			try
			{
				sessions.hookRegistrations(project, plugins);
			}
			catch (IOException e)
			{
				manifestFailure = e;
			}
			requireThat(manifestFailure, "manifestFailure").isNotNull();
			requireThat(manifestFailure.getMessage(), "manifestMessage").contains(
				manifest.toAbsolutePath().normalize().toString());

			write(manifest, "{\"name\": \"plugin\"}");
			write(hooks, "{not json");
			IOException hooksFailure = null;
			try
			{
				sessions.hookRegistrations(project, plugins);
			}
			catch (IOException e)
			{
				hooksFailure = e;
			}
			requireThat(hooksFailure, "hooksFailure").isNotNull();
			requireThat(hooksFailure.getMessage(), "hooksMessage").contains(
				hooks.toAbsolutePath().normalize().toString());
		}
	}

	/**
	 * Verifies that the hooks that run before the model acts are the command hooks of the project's settings and of
	 * each trial plugin that run when a session starts, as a matcher that selects {@code startup} or no matcher
	 * declares, or when the user submits a prompt; that each runs in Bash with the project directory, the plugin
	 * directory and the empty harness home; and that its input holds the event, the directory and the prompt.
	 *
	 * @throws IOException if the files cannot be written
	 */
	@Test
	public void listsEarlyHooks() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-early-hooks-"));
			Path project = Files.createDirectories(root.resolve("project"));
			write(project.resolve(".claude/settings.json"), """
				{"hooks": {"SessionStart": [{"matcher": "startup", "hooks": [{"type": "command", "command": "a.sh"}]}, \
				{"matcher": "compact", "hooks": [{"type": "command", "command": "b.sh"}]}, \
				{"hooks": [{"type": "prompt", "prompt": "Check"}]}], \
				"UserPromptSubmit": [{"hooks": [{"type": "command", "command": "c.sh", "timeout": 5}]}], \
				"PreToolUse": [{"matcher": "Bash", "hooks": [{"type": "command", "command": "d.sh"}]}]}}""");
			Path tools = root.resolve("tools");
			write(tools.resolve(".claude-plugin/plugin.json"), "{\"name\": \"tools\"}");
			write(tools.resolve("hooks/hooks.json"), """
				{"hooks": {"SessionStart": [{"hooks": [{"type": "command", \
				"command": "${CLAUDE_PLUGIN_ROOT}/start.sh"}]}]}}""");
			List<PluginBase> plugins = List.of(new PluginBase(new TrialPlugin("tools@market", "b".repeat(64),
				new TrialPlugin.Installed(), List.of(), null), tools));
			RunnerSessions.Settings settings = new RunnerSessions.Settings(jvm, root, root.resolve("results"), List::of,
				false, Map.of(), root, HarnessCapacity.unlimited(), Clock.systemUTC(), Yielding.fileReplacer());
			ClaudeSessions sessions = ClaudeSessionsSecrets.getClaudeSessionsAccess().newClaudeSessions(settings, (_, _, _) ->
			{
			});
			Path home = root.resolve("home");

			List<HookInvocation> hooks = sessions.earlyHooks(project, plugins, Optional.of(home), "Hello");

			requireThat(hooks.stream().map(HookInvocation::name).toList(), "names").isEqualTo(List.of(
				"the SessionStart hook `a.sh` of `.claude/settings.json`",
				"the UserPromptSubmit hook `c.sh` of `.claude/settings.json`",
				"the SessionStart hook `${CLAUDE_PLUGIN_ROOT}/start.sh` of `hooks/hooks.json` in the plugin " +
					"`tools@market`"));
			HookInvocation start = hooks.getFirst();
			requireThat(start.command(), "command").isEqualTo(List.of("bash", "-c", "a.sh"));
			requireThat(start.environment().get("CLAUDE_PROJECT_DIR"), "CLAUDE_PROJECT_DIR").
				isEqualTo(project.toString());
			requireThat(start.environment().get("CLAUDE_CONFIG_DIR"), "CLAUDE_CONFIG_DIR").
				isEqualTo(home.resolve(".claude").toString());
			String homeVariable = Platform.current().homeVariable();
			requireThat(start.environment().get(homeVariable), homeVariable).isEqualTo(home.toString());
			requireThat(start.timeout(), "timeout").isEqualTo(Duration.ofSeconds(60));
			JsonMapper json = JsonMapper.builder().build();
			requireThat(json.readTree(start.input()).path("hook_event_name").asString(), "event").
				isEqualTo("SessionStart");
			requireThat(json.readTree(start.input()).path("source").asString(), "source").isEqualTo("startup");
			requireThat(json.readTree(start.input()).path("cwd").asString(), "cwd").isEqualTo(project.toString());
			HookInvocation prompt = hooks.get(1);
			requireThat(json.readTree(prompt.input()).path("prompt").asString(), "prompt").isEqualTo("Hello");
			requireThat(prompt.timeout(), "timeout").isEqualTo(Duration.ofSeconds(5));
			requireThat(hooks.get(2).environment().get("CLAUDE_PLUGIN_ROOT"), "CLAUDE_PLUGIN_ROOT").
				isEqualTo(tools.toString());

			HookInvocation user = sessions.earlyHooks(project, plugins, Optional.empty(), "Hello").getFirst();
			requireThat(user.environment().containsKey("CLAUDE_CONFIG_DIR"), "hasConfiguration").isFalse();
			requireThat(user.environment().containsKey(homeVariable), "hasHome").isFalse();
		}
	}

	/**
	 * Verifies that the hooks that Claude Code trials register are those of the project's shared and local settings,
	 * of each plugin's {@code hooks/hooks.json}, of each hooks file that its manifest names and of each declaration
	 * that its manifest holds inline; and that a hooks file that a project-built plugin's mapping copies from the project
	 * is named as the project's file.
	 *
	 * @throws IOException if the files cannot be written
	 */
	@Test
	public void listsHookRegistrations() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-hooks-"));
			Path project = Files.createDirectories(root.resolve("project"));
			write(project.resolve(".claude/settings.json"), """
				{"hooks": {"PreToolUse": [{"matcher": "Bash", "hooks": [{"type": "command", "command": "check.sh"}]}]}}""");
			write(project.resolve("plugin/hooks/hooks.json"), """
				{"hooks": {"UserPromptSubmit": [{"hooks": [{"type": "command", "command": "mapped.sh"}]}]}}""");

			Path tools = root.resolve("tools");
			write(tools.resolve(".claude-plugin/plugin.json"), """
				{"name": "tools", "hooks": ["./extra/hooks.json", {"Stop": [{"hooks": [{"type": "prompt"}]}]}]}""");
			write(tools.resolve("hooks/hooks.json"), """
				{"hooks": {"PostToolUse": [{"matcher": "Edit|Write", "hooks": [{"type": "command", "command": "a.sh"}, \
				{"type": "command", "command": "b.sh"}]}]}}""");
			write(tools.resolve("extra/hooks.json"), """
				{"hooks": {"SessionStart": [{"hooks": [{"type": "command", "command": "start.sh"}]}]}}""");
			Path cat = root.resolve("cat");
			write(cat.resolve(".claude-plugin/plugin.json"), "{\"name\": \"cat\"}");
			write(cat.resolve("hooks/hooks.json"), """
				{"hooks": {"Stop": [{"hooks": [{"type": "command", "command": "base.sh"}]}]}}""");

			List<PluginBase> plugins = List.of(
				new PluginBase(new TrialPlugin("tools@market", "b".repeat(64), new TrialPlugin.Installed(), List.of(), null),
					tools),
				new PluginBase(new TrialPlugin("cat", "a".repeat(64), new TrialPlugin.Build(List.of("build"),
					Path.of("out")), List.of(new TrialPlugin.Mapping(Path.of("plugin/hooks"), Path.of("hooks"))), null), cat));
			RunnerSessions.Settings settings = new RunnerSessions.Settings(jvm, root, root.resolve("results"), List::of,
				false, Map.of(), root, HarnessCapacity.unlimited(), Clock.systemUTC(), Yielding.fileReplacer());
			ClaudeSessions sessions = ClaudeSessionsSecrets.getClaudeSessionsAccess().newClaudeSessions(settings, (_, _, _) ->
			{
			});

			requireThat(sessions.hookRegistrations(project, plugins), "registrations").isEqualTo(List.of(
				new HookRegistration("", ".claude/settings.json", "PreToolUse", "Bash", "check.sh"),
				new HookRegistration("tools@market", "hooks/hooks.json", "PostToolUse", "Edit|Write", "a.sh"),
				new HookRegistration("tools@market", "hooks/hooks.json", "PostToolUse", "Edit|Write", "b.sh"),
				new HookRegistration("tools@market", "extra/hooks.json", "SessionStart", "", "start.sh"),
				new HookRegistration("tools@market", ".claude-plugin/plugin.json", "Stop", "", "prompt"),
				new HookRegistration("", "plugin/hooks/hooks.json", "UserPromptSubmit", "", "mapped.sh")));
		}
	}

	/**
	 * Returns the environments of a command that runs the optimizer, one for each route on which a session is
	 * refused here, how the reason starts on that route, and whether {@code claude-runner} takes the same route.
	 *
	 * @return the harness and run variables of the environment, the start of the reason, and whether the runner
	 * 	launcher takes the same route
	 */
	@DataProvider
	public static Object[][] launchRoutes()
	{
		return new Object[][]
		{
			// Claude Code runs the command, so the optimizer's session goes to the session's request server, and no
			// request server serves it here
			{Map.of("CLAUDECODE", "1"), "No request server serves this session", false},
			{Map.of("CODEX_THREAD_ID", "thread"), "CAT cannot start the session: Codex runs this command, and " +
				"CAT's Claude Code plugin holds no request server for a Codex session.", true},
			{Map.of("CAT_NESTED_SESSION", "1", "CLAUDECODE", "1"), "claude-runner refuses to start a session", true}
		};
	}

	/**
	 * Verifies that each of the optimizer's sessions takes its route: to the host session's request server when Claude
	 * Code runs the command, and refused when only Codex runs it or when it runs in a nested session that lets its
	 * session request no sessions. On the refused routes, {@code claude-runner} gives a launch from the same command the
	 * same refusal. No route starts a harness here, so the session ends as a launch refusal, which the optimizer does not
	 * retry.
	 *
	 * @param variables        the harness and run variables of the command's environment
	 * @param reason           the start of the reason on the route
	 * @param sharedWithRunner {@code true} if {@code claude-runner} takes the same route, so that it prints the same
	 *                         reason
	 * @throws IOException          if a fixture cannot be created
	 * @throws InterruptedException if the wait is interrupted
	 * @throws ExecutionException   if the session cannot determine a result
	 * @throws TimeoutException     if the session does not finish
	 */
	@Test(dataProvider = "launchRoutes", timeOut = 120_000)
	public void sessionsFollowLaunchRoute(Map<String, String> variables, String reason, boolean sharedWithRunner)
		throws IOException, InterruptedException, ExecutionException, TimeoutException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-routes-")).toRealPath();
			Path source = Files.createDirectories(home.resolve("source"));
			Path resultsFolder = home.resolve("results");
			// A file where the npm cache belongs keeps what a session needs unknown, so no route starts a harness
			Files.writeString(home.resolve(".npm"), "not a folder");
			Map<String, String> environment = new HashMap<>(variables);
			environment.put("PATH", "");
			environment.put(Platform.current().homeVariable(), home.toString());
			RunnerSessions.Settings settings = new RunnerSessions.Settings(jvm, home, resultsFolder, List::of, false,
				environment, home, HarnessCapacity.unlimited(), Clock.systemUTC(), Yielding.fileReplacer());

			ClaudeSessions sessions = new ClaudeSessions(settings);

			SessionResult result = await(sessions.start(new SessionRequest(SessionRole.EVALUATOR,
				partOf(SessionRole.EVALUATOR), source, List.of("brief"), List.of(), LIMIT, SESSION_PROFILE, TestWorkspace.NONE,
				List.of())));

			requireThat(result, "result").isInstanceOf(SessionResult.LaunchRefused.class);
			SessionResult.LaunchRefused refused = (SessionResult.LaunchRefused) result;
			requireThat(refused.reason(), "reason").startsWith(reason);
			requireThat(refused.windows(), "windows").isEmpty();
			if (sharedWithRunner)
			{
				StringWriter errors = new StringWriter();
				int status = ClaudeRunnerCli.launch(new String[]{"--project", source.toString(), "--results",
					resultsFolder.toString(), "--model", "sonnet", "--effort", "low"}, environment, jvm.waiting(),
					new StringReader(""), new ByteArrayOutputStream(), new PrintWriter(errors, true));

				requireThat(status, "status").isEqualTo(HarnessRunnerOptions.REFUSED_LAUNCH_STATUS);
				requireThat(errors.toString().strip(), "errors").isEqualTo(refused.reason());
			}
		}
	}

	/**
	 * Verifies that when Claude Code runs the command from a copy of CAT that is not the installed plugin, and no request
	 * server serves the session, the refusal names the installed plugin's request server, because only the installed
	 * plugin's has the sandbox exception.
	 *
	 * @throws IOException          if a fixture cannot be created
	 * @throws InterruptedException if the wait is interrupted
	 * @throws ExecutionException   if the session cannot determine a result
	 * @throws TimeoutException     if the session does not finish
	 */
	@Test(timeOut = 120_000)
	public void refusalNamesInstalledServer()
		throws IOException, InterruptedException, ExecutionException, TimeoutException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-installed-")).toRealPath();
			Path source = Files.createDirectories(home.resolve("source"));
			Path installed = Files.createDirectories(home.resolve("installed/.claude-plugin"));
			Files.writeString(installed.resolve("plugin.json"), "{}");
			Path records = Files.createDirectories(home.resolve("plugins")).resolve("installed_plugins.json");
			Files.writeString(records, JsonMapper.builder().build().writeValueAsString(Map.of("version", 2, "plugins",
				Map.of("cat@cat", List.of(Map.of("installPath", installed.getParent().toString()))))));
			Map<String, String> environment = new HashMap<>(Map.of("CLAUDECODE", "1"));
			environment.put("PATH", "");
			environment.put(Platform.current().homeVariable(), home.toString());
			RunnerSessions.Settings settings = new RunnerSessions.Settings(jvm, home, home.resolve("results"), List::of,
				false, environment, home, HarnessCapacity.unlimited(), Clock.systemUTC(), Yielding.fileReplacer());

			SessionResult result = await(new ClaudeSessions(settings).start(new SessionRequest(SessionRole.EVALUATOR,
				partOf(SessionRole.EVALUATOR), source, List.of("brief"), List.of(), LIMIT, SESSION_PROFILE, TestWorkspace.NONE,
				List.of())));

			requireThat(result, "result").isInstanceOf(SessionResult.LaunchRefused.class);
			requireThat(((SessionResult.LaunchRefused) result).reason(), "reason").
				contains(installed.getParent().resolve("bin/request-server").toString()).
				doesNotContain(home.resolve("bin/request-server").toString());
		}
	}

	/**
	 * Verifies that a session is refused when no harness runs the optimizer, whatever the
	 * session needs.
	 *
	 * @throws IOException          if a fixture cannot be created
	 * @throws InterruptedException if the wait is interrupted
	 * @throws ExecutionException   if the session cannot determine a result
	 * @throws TimeoutException     if the session does not finish
	 */
	@Test(timeOut = 120_000)
	public void noHarnessRefusesSession()
		throws IOException, InterruptedException, ExecutionException, TimeoutException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-no-harness-")).toRealPath();
			Path source = Files.createDirectories(home.resolve("source"));
			Path resultsFolder = home.resolve("results");
			Map<String, String> environment = new HashMap<>();
			environment.put("PATH", "");
			environment.put(Platform.current().homeVariable(), home.toString());
			RunnerSessions.Settings settings = new RunnerSessions.Settings(jvm, home, resultsFolder, List::of, false,
				environment, home, HarnessCapacity.unlimited(), Clock.systemUTC(), Yielding.fileReplacer());

			SessionResult result = await(new ClaudeSessions(settings).start(new SessionRequest(SessionRole.EVALUATOR,
				partOf(SessionRole.EVALUATOR), source, List.of("brief"), List.of(), LIMIT, SESSION_PROFILE, TestWorkspace.NONE,
				List.of())));

			requireThat(result, "result").isInstanceOf(SessionResult.LaunchRefused.class);
			requireThat(((SessionResult.LaunchRefused) result).reason(), "reason").
				contains("Run this command from a Claude Code or Codex session.");
		}
	}

	/**
	 * Verifies that inside a nested session that allows sessions, each of the optimizer's sessions goes to the nested
	 * session's runner, which starts it, and that the session completes with the requested session's reply and with its
	 * results copy where the optimizer reads its sessions' results copies.
	 *
	 * @throws IOException          if a fixture cannot be created
	 * @throws InterruptedException if the wait is interrupted
	 * @throws ExecutionException   if the session cannot determine a result
	 * @throws TimeoutException     if the session does not finish
	 */
	@Test(timeOut = 120_000)
	public void sessionsInsideNestedSessionUseItsRunner()
		throws IOException, InterruptedException, ExecutionException, TimeoutException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-in-session-")).toRealPath();
			Path source = Files.createDirectories(home.resolve("source"));
			Path resultsFolder = home.resolve("results");
			try (RequestingNestedSession parent = RequestingNestedSession.sandboxed(home.resolve("parent"), jvm.fileLocks(),
				1))
			{
				ClaudeSessions sessions = inNestedSession(jvm, home, resultsFolder, parent);

				SessionResult result = await(sessions.start(new SessionRequest(SessionRole.EVALUATOR,
					partOf(SessionRole.EVALUATOR), source, List.of("brief"), List.of(), LIMIT, SESSION_PROFILE,
					TestWorkspace.NONE, List.of())));

				requireThat(result, "result").isInstanceOf(SessionResult.Completed.class);
				SessionResult.Completed completed = (SessionResult.Completed) result;
				requireThat(completed.responses(), "responses").isEqualTo(List.of(List.of("reply 1")));
				// The optimizer reads the requested session's results copy, without its home, in its own results folder
				Path sessionFolder = completed.transcript().getParent().getParent();
				requireThat(Files.readString(sessionFolder.resolve("project/result.txt")), "result").isEqualTo("result");
				requireThat(Files.exists(sessionFolder.resolve("home")), "home").isFalse();
				requireThat(parent.launches().size(), "launches").isEqualTo(1);
				requireThat(ScriptedHarness.optionValue(parent.launches().getFirst(), "--model"), "model").
					isEqualTo(SESSION_PROFILE.model());
			}
		}
	}

	/**
	 * Supplies the session requests of a nested session whose runner refuses the optimizer's next session, and whether
	 * the nested session first serves the one session it allows.
	 *
	 * @return the session requests of the nested session and whether one session is served first
	 */
	@DataProvider
	public static Object[][] spentSessions()
	{
		return new Object[][]{{0, false}, {1, true}};
	}

	/**
	 * Verifies that inside a nested session that allows no session, or whose sessions are spent, the optimizer's
	 * session ends as a launch refusal, which pauses the optimizer instead of counting a failure, with the message that
	 * names the caller's options that would allow the session, and that it publishes no request and writes no nested
	 * session first.
	 *
	 * @param sessionRequests how many sessions the nested session allows
	 * @param serveFirst      indicates whether the nested session serves one session before
	 * @throws IOException          if a fixture cannot be created
	 * @throws InterruptedException if the wait is interrupted
	 * @throws ExecutionException   if the session cannot determine a result
	 * @throws TimeoutException     if the session does not finish
	 */
	@Test(dataProvider = "spentSessions", timeOut = 120_000)
	public void spentSessionRefusesSessionsBeforeChange(int sessionRequests, boolean serveFirst)
		throws IOException, InterruptedException, ExecutionException, TimeoutException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-in-session-")).toRealPath();
			Path source = Files.createDirectories(home.resolve("source"));
			Path resultsFolder = home.resolve("results");
			try (RequestingNestedSession parent = RequestingNestedSession.sandboxed(home.resolve("parent"), jvm.fileLocks(),
				sessionRequests))
			{
				ClaudeSessions sessions = inNestedSession(jvm, home, resultsFolder, parent);
				SessionRequest request = new SessionRequest(SessionRole.EVALUATOR, partOf(SessionRole.EVALUATOR), source,
					List.of("brief"), List.of(), LIMIT, SESSION_PROFILE, TestWorkspace.NONE, List.of());
				if (serveFirst)
					requireThat(await(sessions.start(request)), "first").isInstanceOf(SessionResult.Completed.class);
				List<String> requestsBefore = names(parent.requests());
				List<Path> nestedSessionsBefore = nestedSessions(home, home.resolve("parent"));
				if (serveFirst)
					requireThat(nestedSessionsBefore.size(), "nestedSessionsBefore").isEqualTo(1);
				String reason;
				if (sessionRequests == 0)
					reason = SessionRequestAccess.NO_REQUESTS_REASON;
				else
					reason = SessionRequestAccess.limitReason(sessionRequests);

				SessionResult result = await(sessions.start(request));

				requireThat(result, "result").isEqualTo(new SessionResult.LaunchRefused(
					SessionRequestAccess.refusalMessage(RunnerSessions.COMMAND, reason), List.of()));
				requireThat(names(parent.requests()), "requests").isEqualTo(requestsBefore);
				requireThat(nestedSessions(home, home.resolve("parent")), "nestedSessions").isEqualTo(nestedSessionsBefore);
			}
		}
	}

	/**
	 * Returns the production port of an optimizer that a Claude Code session runs inside a nested session.
	 *
	 * @param jvm           the borrowed process scope
	 * @param home          the user's home and the port's artifact
	 * @param resultsFolder the directory for session folders
	 * @param parent        the nested session
	 * @return the port
	 */
	private static ClaudeSessions inNestedSession(JvmScope jvm, Path home, Path resultsFolder,
		RequestingNestedSession parent)
	{
		Map<String, String> environment = new HashMap<>();
		environment.put("CAT_NESTED_SESSION", "1");
		environment.put("CLAUDECODE", "1");
		environment.put(SessionRequestAccess.REQUESTS_VARIABLE, parent.requests().toString());
		environment.put("PATH", "");
		environment.put(Platform.current().homeVariable(), home.toString());
		RunnerSessions.Settings settings = new RunnerSessions.Settings(jvm, home, resultsFolder, List::of, false,
			environment, home, HarnessCapacity.unlimited(), Clock.systemUTC(), Yielding.fileReplacer());
		return new ClaudeSessions(settings);
	}

	/**
	 * Returns the nested sessions that the optimizer's sessions keep, which are the directories that hold an {@code
	 * artifacts} directory outside the requesting nested session.
	 * <p>
	 * The walk does not enter the requesting nested session: its broker answers a session before it empties the session's
	 * slot, so the slot's folders can disappear while the caller looks for nested sessions.
	 *
	 * @param home       the folder that holds the optimizer's files
	 * @param requesting the folder of the requesting nested session, which is left out
	 * @return the nested sessions, sorted
	 * @throws IOException if the folder cannot be walked
	 */
	private static List<Path> nestedSessions(Path home, Path requesting) throws IOException
	{
		List<Path> nestedSessions = new ArrayList<>();
		Files.walkFileTree(home, new SimpleFileVisitor<>()
		{
			@Override
			public FileVisitResult preVisitDirectory(Path directory, BasicFileAttributes attributes)
			{
				if (directory.equals(requesting))
					return SKIP_SUBTREE;
				if (directory.getFileName().toString().equals("artifacts"))
					nestedSessions.add(directory.getParent());
				return CONTINUE;
			}
		});
		return nestedSessions.stream().sorted().toList();
	}

	/**
	 * Returns the sorted names in a directory.
	 *
	 * @param directory the directory
	 * @return the names, empty if the directory does not exist
	 * @throws IOException if the directory cannot be listed
	 */
	private static List<String> names(Path directory) throws IOException
	{
		if (!Files.exists(directory))
			return List.of();
		try (Stream<Path> entries = Files.list(directory))
		{
			return entries.map(path -> path.getFileName().toString()).sorted().toList();
		}
	}

	/**
	 * Writes a file and creates its directory.
	 *
	 * @param file    the file
	 * @param content the file's content
	 * @throws IOException if the file cannot be written
	 */
	private static void write(Path file, String content) throws IOException
	{
		Files.createDirectories(file.getParent());
		Files.writeString(file, content);
	}
}
