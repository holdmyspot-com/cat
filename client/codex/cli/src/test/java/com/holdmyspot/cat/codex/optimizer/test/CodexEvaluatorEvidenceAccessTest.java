package com.holdmyspot.cat.codex.optimizer.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.codex.optimizer.CodexSessions;
import com.holdmyspot.cat.codex.runner.CodexConnectionConfiguration;
import com.holdmyspot.cat.codex.runner.CodexParentMultiAgentState;
import com.holdmyspot.cat.codex.runner.CodexRunner;
import com.holdmyspot.cat.codex.runner.CodexSessionSandbox.ReadDenials;
import com.holdmyspot.cat.codex.runner.CodexRunner.SessionSandbox;
import com.holdmyspot.cat.codex.runner.CodexRunnerCli;
import com.holdmyspot.cat.codex.secrets.CodexSessionsSecrets;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.TestJvmScope;
import com.holdmyspot.cat.common.fakes.test.Yielding;
import com.holdmyspot.cat.common.optimizer.adapter.RunnerSessions;
import com.holdmyspot.cat.common.optimizer.adapter.fakes.test.RoleRuleFixtures;
import com.holdmyspot.cat.common.optimizer.contract.Part;
import com.holdmyspot.cat.common.optimizer.contract.TrialProfile;
import com.holdmyspot.cat.common.optimizer.port.SessionRequest;
import com.holdmyspot.cat.common.optimizer.port.SessionResult;
import com.holdmyspot.cat.common.optimizer.port.SessionRole;
import com.holdmyspot.cat.common.runner.HarnessCapacity;
import com.holdmyspot.cat.common.runner.HarnessDependencyCaches;
import com.holdmyspot.cat.common.runner.HarnessRunnerOptions;
import com.holdmyspot.cat.common.runner.HarnessTemporaryRoot;
import com.holdmyspot.cat.common.runner.NestedSession;
import com.holdmyspot.cat.common.runner.NestedSessionManager;
import com.holdmyspot.cat.common.runner.fakes.test.ScriptedHarness;
import com.holdmyspot.cat.common.runner.fakes.test.ScriptedHarness.Turn;
import com.holdmyspot.cat.common.runner.launcher.RunnerArguments;
import com.holdmyspot.cat.common.runner.policy.ChildPolicy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.dataformat.toml.TomlMapper;

/**
 * Tests that a Codex evaluator may read its trial's evidence, but not change it, while the rest of the host project
 * stays denied, however many nested sessions the trial's results folder holds.
 * <p>
 * The bridge stands in for the Codex runner up to the Codex process: it parses the runner options that
 * {@link CodexSessions} sends, as the runner does, and builds the sandbox that the runner gives the session: the
 * permission profile of its thread and the command that starts its app-server. The scripted harness then plays the
 * evaluator's reply in place of Codex.
 */
public final class CodexEvaluatorEvidenceAccessTest
{
	/**
	 * The longest that the evaluator session may run.
	 */
	private static final Duration LIMIT = Duration.ofMinutes(5);

	/**
	 * Creates the test.
	 */
	public CodexEvaluatorEvidenceAccessTest()
	{
	}

	/**
	 * Returns the platforms whose sandboxes deny paths in their own way.
	 *
	 * @return the platforms
	 */
	@DataProvider
	public Object[][] platforms()
	{
		return new Object[][]{{Platform.LINUX_X64}, {Platform.MACOS_ARM64}, {Platform.WINDOWS_X64}};
	}

	/**
	 * Verifies that the sandbox of a Codex evaluator, started for a development trial inside the host project, lets the
	 * evaluator read the trial's project and artifacts but write neither, denies it a sibling trial's session folder and
	 * the host project's other files, and leaves its own project and home writable to the app-server.
	 *
	 * @param platform the platform that the evaluator runs on
	 * @throws IOException          if a fixture cannot be created or read
	 * @throws InterruptedException if the wait is interrupted
	 * @throws ExecutionException   if the session cannot determine a result
	 * @throws TimeoutException     if the session does not finish
	 */
	@Test(dataProvider = "platforms", timeOut = 120_000)
	public void evaluatorReadsOnlyItsTrialsEvidence(Platform platform)
		throws IOException, InterruptedException, ExecutionException, TimeoutException
	{
		// Requirement: R-P2
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			EvaluatorSandbox sandbox = startEvaluator(jvm, cleanup, platform, 0, true).sandbox();

			for (Path evidence : sandbox.evidence())
				requireThat(sandbox.access(evidence), "access(" + evidence + ")").isEqualTo("read");
			requireThat(sandbox.access(sandbox.sibling()), "siblingAccess").isEqualTo("deny");
			requireThat(sandbox.access(sandbox.instructions()), "instructionsAccess").isEqualTo("deny");
			if (platform.isLinux())
			{
				Path hostProject = sandbox.instructions().getParent();
				requireThat(sandbox.profileDenies(hostProject), "repeatedProjectMask").isFalse();
				requireThat(sandbox.permissions().path("cat-runner").path("filesystem").path(hostProject.toString()).
					asString(""), "defaultProjectDenial").isEqualTo("deny");
				requireThat(sandbox.access(sandbox.evidence().getLast().resolve("reserved.txt")), "reservedEvidence").
					isEqualTo("deny");
			}
			for (String own : List.of("project", "home"))
			{
				Path path = sandbox.evaluatorFolder().resolve(own);
				requireThat(sandbox.mountedWritable(path), "mountedWritable(" + path + ")").isTrue();
			}
		}
	}

	/**
	 * Verifies that the sandbox of a Codex evaluator whose trial ran beside hundreds of other trials stays small enough
	 * for Codex to pass it to its sandbox helper, which receives the whole permission profile as one argument and fails
	 * to start the evaluator's thread once that argument reaches Linux's limit of 128 KiB. The permission profile and the
	 * app-server command each stay under 16 KiB, which no number of nested sessions changes, and the evaluator still
	 * reads the trial's evidence but no sibling trial's session folder.
	 *
	 * @param platform the platform that the evaluator runs on
	 * @throws IOException          if a fixture cannot be created or read
	 * @throws InterruptedException if the wait is interrupted
	 * @throws ExecutionException   if the session cannot determine a result
	 * @throws TimeoutException     if the session does not finish
	 */
	@Test(dataProvider = "platforms", timeOut = 120_000)
	public void evaluatorSandboxStaysBounded(Platform platform)
		throws IOException, InterruptedException, ExecutionException, TimeoutException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			EvaluatorSandbox sandbox = startEvaluator(jvm, cleanup, platform, 200, true).sandbox();

			int bound = 16 * 1024;
			requireThat(sandbox.profileBytes(), "profileBytes").isLessThan(bound);
			requireThat(String.join(" ", sandbox.command()).length(), "commandLength").isLessThan(bound);
			for (Path evidence : sandbox.evidence())
				requireThat(sandbox.access(evidence), "access(" + evidence + ")").isEqualTo("read");
			requireThat(sandbox.access(sandbox.sibling()), "siblingAccess").isEqualTo("deny");
			requireThat(sandbox.access(sandbox.instructions()), "instructionsAccess").isEqualTo("deny");
			for (String own : List.of("project", "home"))
			{
				Path path = sandbox.evaluatorFolder().resolve(own);
				requireThat(sandbox.mountedWritable(path), "mountedWritable(" + path + ")").isTrue();
			}
		}
	}

	/**
	 * Verifies that a Codex evaluator on Linux whose caller's {@code PATH} has no bubblewrap fails before its harness
	 * starts, and that the optimizer records the runner's message, which names the missing program and how to install
	 * it.
	 *
	 * @throws IOException          if a fixture cannot be created or read
	 * @throws InterruptedException if the wait is interrupted
	 * @throws ExecutionException   if the session cannot determine a result
	 * @throws TimeoutException     if the session does not finish
	 */
	@Test(timeOut = 120_000)
	public void evaluatorWithoutBubblewrapFailsOnLinux()
		throws IOException, InterruptedException, ExecutionException, TimeoutException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			EvaluatorStart start = startEvaluator(jvm, cleanup, Platform.LINUX_X64, 0, false);

			requireThat(start.result(), "result").isInstanceOf(SessionResult.Failed.class);
			requireThat(((SessionResult.Failed) start.result()).reason(), "reason").
				startsWith("On Linux, a Codex session that reads evidence needs bubblewrap (bwrap)").
				contains("bubblewrap package");
			requireThat(start.sandbox(), "sandbox").isNull();
		}
	}

	/**
	 * Starts an evaluator session for a development trial inside a host project, through a bridge that builds the
	 * evaluator's sandbox as the Codex runner does and then serves the evaluator's reply. The host project lies in the
	 * JVM's temporary directory.
	 *
	 * @param jvm        the JVM scope
	 * @param cleanup    deletes the fixture's directories
	 * @param platform   the platform that the evaluator runs on
	 * @param others     how many other nested sessions the trial's results folder holds besides the trial and one sibling
	 * @param bubblewrap whether the caller's {@code PATH} has bubblewrap
	 * @return how the session ended, with the evaluator's sandbox if the session completed
	 * @throws IOException          if a fixture cannot be created or read
	 * @throws InterruptedException if the wait is interrupted
	 * @throws ExecutionException   if the session cannot determine a result
	 * @throws TimeoutException     if the session does not finish
	 */
	private static EvaluatorStart startEvaluator(TestJvmScope jvm, TemporaryDirectories cleanup, Platform platform,
		int others, boolean bubblewrap) throws IOException, InterruptedException, ExecutionException, TimeoutException
	{
		Path hostProject = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-host-project-")).
			toRealPath();
		Path instructions = Files.writeString(hostProject.resolve("AGENTS.md"), "Follow the handbook.");
		Path artifact = RoleRuleFixtures.write(hostProject.resolve("artifact"));
		Path evaluatorSource = Files.createDirectories(hostProject.resolve("evaluator-source"));
		Path resultsFolder = hostProject.resolve(".cat/sessions/session-1/optimizer-nested-sessions/codex");
		NestedSessionManager trials = new NestedSessionManager(jvm.fileLocks(), resultsFolder, Clock.systemUTC(),
			Yielding.fileReplacer());
		NestedSession trial = trials.create("codex");
		NestedSession sibling = trials.create("codex");
		for (int i = 0; i < others; ++i)
			Files.createDirectories(resultsFolder.resolve("other-session-" + i));
		Path effects = trial.directory().resolve("project");
		Path trialArtifacts = trial.directory().resolve("artifacts");
		Path bin = Files.createDirectories(cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(),
			"cat-bin-")));
		if (bubblewrap)
		{
			Path bwrap = Files.writeString(bin.resolve("bwrap"), "");
			requireThat(bwrap.toFile().setExecutable(true), "setExecutable").isTrue();
		}

		RunnerSessions.Settings settings = new RunnerSessions.Settings(jvm, artifact, resultsFolder, List::of, false,
			Map.of(), hostProject, HarnessCapacity.unlimited(), Clock.systemUTC(), Yielding.fileReplacer(),
			Optional.empty(), hostProject);
		List<Path> configurations = new CopyOnWriteArrayList<>();
		List<Path> evaluatorFolders = new CopyOnWriteArrayList<>();
		List<SessionSandbox> sandboxes = new CopyOnWriteArrayList<>();
		CodexSessions sessions = CodexSessionsSecrets.getCodexSessionsAccess().
			newCodexSessions(settings, (arguments, input, output) ->
		{
			// The sandbox of the session that asks for the evaluator hides the host project, so the evaluator's launch
			// also gets what the request broker of that session adds: the denial of the results folder, which the broker
			// chose itself, so that the trial's evidence under it stays readable
			boolean askerHidesProject = platform.isLinux() && bubblewrap;
			List<String> launch = new ArrayList<>(arguments);
			if (askerHidesProject)
				launch.addAll(List.of(RunnerArguments.CAT_FOLDER_DENY_READ_OPTION, resultsFolder.toString()));
			HarnessRunnerOptions options = CodexRunnerCli.options(launch.toArray(String[]::new),
				HarnessTemporaryRoot.withoutSession("The evaluator runs outside a harness session"));
			NestedSessionManager evaluators = new NestedSessionManager(jvm.fileLocks(), options.resultsFolder(),
				Clock.systemUTC(), Yielding.fileReplacer());
			NestedSession evaluator = evaluators.create("codex");
			Path configuration = evaluator.directory().resolve("home/config.toml");
			Path project = evaluator.directory().resolve("project");
			Path source = evaluator.directory().resolve("missing.toml");
			ChildPolicy inherited = null;
			if (askerHidesProject)
			{
				Path reserved = Files.writeString(trialArtifacts.resolve("reserved.txt"), "reserved");
				inherited = new ChildPolicy(List.of(evaluator.directory()), List.of(),
					List.of(hostProject, reserved), List.of(), Set.of(), false);
				CodexConnectionConfiguration.copy(source, configuration, project,
					new HarnessDependencyCaches(List.of(), Map.of()), configuration.getParent().resolve("tmp"),
					0, null, platform, CodexParentMultiAgentState.NONE, inherited);
			}
			else
				CodexConnectionConfiguration.copy(source, configuration, project);
			sandboxes.add(CodexRunner.sessionSandbox(configuration, evaluators, evaluator, options.readOnlyEvidence(),
				options.deniedReads(), options.catDenials(), List.of(), platform, Map.of("PATH", bin.toString()), null,
				CodexRunner.appServerCommand("codex", false), inherited, ReadDenials.WHOLE_FOLDERS, null));
			configurations.add(configuration);
			evaluatorFolders.add(evaluator.directory());
			ScriptedHarness.serve(options.resultsFolder(), "codex", List.of(Turn.replies("{}")), input, output);
		});

		SessionResult result = sessions.start(new SessionRequest(SessionRole.EVALUATOR, Part.HELD_OUT, evaluatorSource,
			List.of("evaluator"), List.of(effects, trialArtifacts), LIMIT, new TrialProfile("gpt-6-luna", "low"))).
			completion().toCompletableFuture().get(60, TimeUnit.SECONDS);

		if (sandboxes.isEmpty())
			return new EvaluatorStart(result, null);
		requireThat(result, "result").isInstanceOf(SessionResult.Completed.class);
		requireThat(configurations.size(), "configurations.size()").isEqualTo(1);
		String configuration = Files.readString(configurations.getFirst());
		JsonNode permissions = TomlMapper.builder().build().readTree(configuration).path("permissions");
		SessionSandbox sandbox = sandboxes.getFirst();
		return new EvaluatorStart(result, new EvaluatorSandbox(permissions, sandbox.profile(), profileBytes(configuration),
			sandbox.command(), List.of(effects, trialArtifacts), sibling.directory(), instructions,
			evaluatorFolders.getFirst()));
	}

	/**
	 * How an evaluator session ended.
	 *
	 * @param result  the session's result
	 * @param sandbox the sandbox that the evaluator received, or {@code null} if the runner refused to start it
	 */
	private record EvaluatorStart(SessionResult result, EvaluatorSandbox sandbox)
	{
	}

	/**
	 * Returns the size of the permission profiles in a session's configuration, from the first {@code permissions}
	 * table to the end, which Codex resolves into the policy that its sandbox helper receives.
	 *
	 * @param configuration the session's configuration
	 * @return the size in UTF-8 bytes
	 */
	private static int profileBytes(String configuration)
	{
		int start = configuration.indexOf("[permissions.");
		if (start < 0)
			return 0;
		return configuration.substring(start).getBytes(UTF_8).length;
	}

	/**
	 * The sandbox that an evaluator session received.
	 *
	 * @param permissions  the {@code permissions} table of the session's configuration
	 * @param profile      the profile that the thread names
	 * @param profileBytes the size of the configuration's permission profiles in UTF-8 bytes
	 * @param command      the command that starts the session's app-server
	 * @param evidence     the trial's evidence
	 * @param sibling      a sibling trial's session folder
	 * @param instructions a file of the host project outside every nested session
	 * @param evaluatorFolder  the evaluator's own session folder
	 */
	private record EvaluatorSandbox(JsonNode permissions, String profile, int profileBytes, List<String> command,
		List<Path> evidence, Path sibling, Path instructions, Path evaluatorFolder)
	{
		/**
		 * Indicates whether the app-server's bubblewrap mounts leave an existing path writable, so that the thread's
		 * permission profile alone decides whether the evaluator's commands may write it.
		 *
		 * @param path an existing path
		 * @return {@code true} unless the path is hidden or mounted read-only
		 * @throws IOException if the real path of {@code path} cannot be read
		 */
		boolean mountedWritable(Path path) throws IOException
		{
			String mount = mount(path.toRealPath());
			return !mount.equals("--tmpfs") && !mount.equals("--ro-bind");
		}

		/**
		 * Returns the access that the evaluator's commands have to an existing path outside the evaluator's workspace. The
		 * app-server command's bubblewrap mounts decide what the app-server sees: a path under a {@code --tmpfs} that
		 * no later bind reopens is hidden, and one under a {@code --ro-bind} is read-only. Inside that view, the
		 * thread's permission profile, with the profiles that it extends, gives the path the access of the deepest
		 * entry that covers it, as Codex's sandbox resolves overlapping entries.
		 *
		 * @param path an existing path outside the evaluator's workspace
		 * @return {@code read}, {@code write} or {@code deny}, or {@code none} if nothing restricts the path
		 * @throws IOException if the real path of {@code path} cannot be read
		 */
		String access(Path path) throws IOException
		{
			Path real = path.toRealPath();
			String mount = mount(real);
			if (mount.equals("--tmpfs"))
				return "deny";
			String result = profileAccess(real);
			if (mount.equals("--ro-bind") && !result.equals("deny"))
				return "read";
			return result;
		}

		/**
		 * Returns whether the thread's profile or one it extends denies the exact path.
		 *
		 * @param path the absolute path
		 * @return whether any profile in the chain denies the path
		 */
		boolean profileDenies(Path path)
		{
			for (String name = profile; !name.isEmpty();)
			{
				JsonNode entry = permissions.path(name);
				if (entry.path("filesystem").path(path.toString()).asString("").equals("deny"))
					return true;
				name = entry.path("extends").asString("");
			}
			return false;
		}

		/**
		 * Returns the bubblewrap mount through which the app-server sees a path: the deepest mount that covers it
		 * after each mount has replaced the earlier mounts at or below its destination.
		 *
		 * @param real the path's real path
		 * @return the mount's option, such as {@code --tmpfs} or {@code --ro-bind}, or {@code --dev-bind} if the
		 *   command runs no bubblewrap
		 */
		private String mount(Path real)
		{
			Map<Path, String> mounts = new LinkedHashMap<>();
			int separator = command.indexOf("--");
			if (separator < 0)
				return "--dev-bind";
			for (int i = 1; i < separator; ++i)
			{
				String option = command.get(i);
				Path destination;
				switch (option)
				{
					case "--tmpfs" ->
					{
						destination = Path.of(command.get(i + 1));
						i += 1;
					}
					case "--bind", "--ro-bind", "--dev-bind" ->
					{
						destination = Path.of(command.get(i + 2));
						i += 2;
					}
					default ->
					{
						continue;
					}
				}
				mounts.keySet().removeIf(earlier -> earlier.startsWith(destination));
				mounts.put(destination, option);
			}
			String result = "--dev-bind";
			int depth = -1;
			for (Entry<Path, String> entry : mounts.entrySet())
			{
				if (real.startsWith(entry.getKey()) && entry.getKey().getNameCount() > depth)
				{
					depth = entry.getKey().getNameCount();
					result = entry.getValue();
				}
			}
			return result;
		}

		/**
		 * Returns the access that the thread's permission profile, with the profiles that it extends, gives to a path:
		 * that of the deepest entry that covers the path.
		 *
		 * @param real the path's real path
		 * @return {@code read}, {@code write} or {@code deny}, or {@code none} if no entry covers the path
		 */
		private String profileAccess(Path real)
		{
			String result = "none";
			int depth = -1;
			String current = profile;
			while (permissions.has(current))
			{
				JsonNode filesystem = permissions.path(current).path("filesystem");
				for (String entry : filesystem.propertyNames())
				{
					// Codex's own placeholders, such as its temporary directory, are not paths
					if (entry.startsWith(":"))
						continue;
					Path covering = Path.of(entry);
					if (real.startsWith(covering) && covering.getNameCount() > depth)
					{
						depth = covering.getNameCount();
						result = filesystem.get(entry).stringValue();
					}
				}
				current = permissions.path(current).path("extends").stringValue("");
			}
			return result;
		}
	}
}
