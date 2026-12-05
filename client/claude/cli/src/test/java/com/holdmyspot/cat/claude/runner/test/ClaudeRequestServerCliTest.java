package com.holdmyspot.cat.claude.runner.test;

import com.holdmyspot.cat.claude.runner.ClaudeRequestServerCli;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.optimizer.proposal.HookReport;
import com.holdmyspot.cat.common.runner.HarnessEnvironment;
import com.holdmyspot.cat.common.runner.HookComparisonRequest;
import com.holdmyspot.cat.common.runner.HookComparisonResult;
import com.holdmyspot.cat.common.runner.RequestServer;
import com.holdmyspot.cat.common.runner.RequestedRunner;
import com.holdmyspot.cat.common.runner.launcher.ChildBound;
import com.holdmyspot.cat.common.runner.launcher.ParentPolicySource;
import com.holdmyspot.cat.common.runner.launcher.ProcessIdentity;
import com.holdmyspot.cat.common.runner.policy.ParentPolicy;
import com.holdmyspot.cat.common.test.NpmInstalls;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.testng.SkipException;
import org.testng.annotations.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static org.testng.Assert.expectThrows;

/**
 * Tests {@link ClaudeRequestServerCli}.
 */
public final class ClaudeRequestServerCliTest
{
	/**
	 * Creates the test fixture.
	 */
	public ClaudeRequestServerCliTest()
	{
	}

	/**
	 * Verifies that the server refuses to run in a nested session, on every platform, so that a session that
	 * starts it as a background command is not left with a command that never ends and keeps its turn open.
	 */
	@Test
	public void refusesInNestedSession()
	{
		Map<String, String> inNestedSession = Map.of(HarnessEnvironment.NESTED_SESSION_VARIABLE,
			HarnessEnvironment.NESTED_SESSION_VALUE);

		for (Platform platform : Platform.values())
		{
			requireThat(ClaudeRequestServerCli.refusal(platform, inNestedSession).orElseThrow(), "refusal").
				withContext(platform, "platform").contains("no request server serves such a session");
		}
	}

	/**
	 * Verifies that outside a nested session the server runs on every platform, native Windows included, where CAT
	 * reads only a Claude Code session whose sandbox is off and its children get none.
	 */
	@Test
	public void runsOnEveryPlatform()
	{
		// Requirement: R-I37, R-I44
		for (Platform platform : Platform.values())
		{
			requireThat(ClaudeRequestServerCli.refusal(platform, Map.of("PATH", "/bin")), "refusal").
				withContext(platform, "platform").isEmpty();
		}
	}

	/**
	 * Verifies that on macOS the server brokers a Claude Code optimizer's comparison of a Codex evaluator's startup
	 * hooks to the Codex runner, naming {@code codex} on its {@code PATH} as the Codex executable and as the program
	 * that starts the sandbox, so that the comparison runs under {@code codex sandbox} without bubblewrap, which macOS
	 * lacks.
	 *
	 * @throws IOException          if the fixture cannot be written or the comparison fails
	 * @throws InterruptedException if the comparison is interrupted
	 */
	@Test
	public void brokersCodexComparisonOnMacos() throws IOException, InterruptedException
	{
		// Requirement: R-I54
		if (Platform.current().isWindows())
			throw new SkipException("The server finds codex on PATH as Windows does, by its extension");
		JsonMapper json = JsonMapper.builder().build();
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("claude-codex-comparison-")).toRealPath();
			Path bin = Files.createDirectory(root.resolve("bin"));
			Path codex = Files.createFile(bin.resolve("codex"));
			requireThat(codex.toFile().setExecutable(true), "setExecutable").isTrue();
			ByteArrayOutputStream launch = new ByteArrayOutputStream();
			HookComparisonResult expected = new HookComparisonResult(HookReport.NONE, List.of(), List.of());

			HookComparisonResult result = broker(root, bin, launch, json, expected);

			requireThat(result, "result").isEqualTo(expected);
			JsonNode sent = json.readTree(launch.toByteArray());
			requireThat(sent.path("executable").asString(), "executable").isEqualTo(codex.toString());
			requireThat(sent.path("sandbox").asString(), "sandbox").isEqualTo(codex.toString());
		}
	}

	/**
	 * Verifies that when {@code codex} on the server's {@code PATH} is npm's launcher, the server brokers the comparison
	 * with the launcher as the Codex executable and as the program that starts the sandbox, which the runner resolves
	 * to the native program of the launcher's platform package.
	 *
	 * @throws IOException          if the fixture cannot be written or the comparison fails
	 * @throws InterruptedException if the comparison is interrupted
	 */
	@Test
	public void brokersNpmCodexComparison() throws IOException, InterruptedException
	{
		// Requirement: R-I62
		if (Platform.current().isWindows())
			throw new SkipException("The server finds codex on PATH as Windows does, by its extension");
		JsonMapper json = JsonMapper.builder().build();
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("claude-codex-comparison-")).toRealPath();
			Path bin = Files.createDirectory(root.resolve("bin"));
			NpmInstalls.Codex codex = NpmInstalls.codex(bin, root.resolve("npm-packages"), Platform.MACOS_ARM64);
			ByteArrayOutputStream launch = new ByteArrayOutputStream();
			HookComparisonResult expected = new HookComparisonResult(HookReport.NONE, List.of(), List.of());

			HookComparisonResult result = broker(root, bin, launch, json, expected);

			requireThat(result, "result").isEqualTo(expected);
			JsonNode sent = json.readTree(launch.toByteArray());
			Path launcher = codex.command().toRealPath();
			requireThat(sent.path("executable").asString(), "executable").isEqualTo(launcher.toString());
			requireThat(sent.path("sandbox").asString(), "sandbox").isEqualTo(launcher.toString());
		}
	}

	/**
	 * Verifies that when {@code codex} on the server's {@code PATH} is npm's launcher whose platform package is missing,
	 * the server refuses the comparison with Codex's own reason before it starts the runner.
	 *
	 * @throws IOException          if the fixture cannot be written
	 * @throws InterruptedException if the comparison is interrupted
	 */
	@Test
	public void refusesNpmCodexWithoutPlatformPackage() throws IOException, InterruptedException
	{
		// Requirement: R-I62
		if (Platform.current().isWindows())
			throw new SkipException("The server finds codex on PATH as Windows does, by its extension");
		JsonMapper json = JsonMapper.builder().build();
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("claude-codex-comparison-")).toRealPath();
			Path bin = Files.createDirectory(root.resolve("bin"));
			NpmInstalls.Codex codex = NpmInstalls.codex(bin, root.resolve("npm-packages"), Platform.MACOS_ARM64);
			Files.delete(codex.program());
			ByteArrayOutputStream launch = new ByteArrayOutputStream();
			HookComparisonResult expected = new HookComparisonResult(HookReport.NONE, List.of(), List.of());

			IOException refused = expectThrows(IOException.class, () -> broker(root, bin, launch, json, expected));

			requireThat(refused.getMessage(), "message").isEqualTo("Missing optional dependency " +
				"@openai/codex-darwin-arm64. Reinstall Codex: npm install -g @openai/codex@latest");
			requireThat(launch.size(), "launchedRunner").isEqualTo(0);
		}
	}

	/**
	 * Asks the macOS server, whose {@code PATH} is {@code bin}, to compare the startup hooks of a Codex evaluator
	 * with a runner that answers {@code expected}.
	 *
	 * @param root     the fixture's folder
	 * @param bin      the folder that the server's {@code PATH} names
	 * @param launch   receives what the server writes to the runner's standard input
	 * @param json     writes the runner's answer
	 * @param expected the runner's answer
	 * @return the comparison's result
	 * @throws IOException          if the fixture cannot be written or the comparison fails
	 * @throws InterruptedException if the comparison is interrupted
	 */
	private static HookComparisonResult broker(Path root, Path bin, ByteArrayOutputStream launch, JsonMapper json,
		HookComparisonResult expected) throws IOException, InterruptedException
	{
		Path project = Files.createDirectory(root.resolve("project"));
		Path transcript = Files.createFile(root.resolve("transcript.jsonl"));
		Path scratch = Files.createDirectory(root.resolve("scratch"));
		Path runner = Files.createDirectories(root.resolve("artifact/bin")).resolve("runner");
		Path codexHome = Files.createDirectory(root.resolve("codex-home"));
		Map<String, String> environment = Map.of("PATH", bin.toString(), "CODEX_HOME", codexHome.toString());
		ParentPolicySource owner = new ParentPolicySource()
		{
			@Override
			public String harnessName()
			{
				return "Claude Code";
			}

			@Override
			public String permissionEntries(List<Path> writes, Set<String> hosts)
			{
				return "";
			}

			@Override
			public ParentPolicy read(Optional<String> askingThread)
			{
				return ParentPolicy.UNSANDBOXED;
			}
		};
		RequestedRunner.Selection selection = new RequestedRunner.Selection(root.resolve("artifact"), runner,
			(_, directory) ->
			{
				Files.write(directory.resolve("runner.stdout"), json.writeValueAsBytes(expected.document(json)));
				return new RunnerProcess(launch);
			});

		RequestServer.ComparisonHost host = ClaudeRequestServerCli.comparisonHost(Platform.MACOS_ARM64,
			environment).orElseThrow();
		return host.open(new RequestServer.Session(owner, transcript, project, Optional.empty(),
				new ProcessIdentity(1, "start"), root.resolve("configuration")), new ChildBound(owner), _ -> selection).
			compare(new HookComparisonRequest(Files.createDirectory(root.resolve("inputs")).resolve("workspace"),
				List.of()), Optional.empty(), scratch);
	}

	/**
	 * A Codex runner that has read the request server's launch and exited.
	 */
	private static final class RunnerProcess extends Process
	{
		private final OutputStream input;

		/**
		 * Creates a process.
		 *
		 * @param input receives what the request server writes to the runner's standard input
		 */
		RunnerProcess(OutputStream input)
		{
			this.input = input;
		}

		@Override
		public OutputStream getOutputStream()
		{
			return input;
		}

		@Override
		public InputStream getInputStream()
		{
			return InputStream.nullInputStream();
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
			// The process has already exited
		}
	}
}
