package com.holdmyspot.cat.codex.measurement.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.Yielding;
import com.holdmyspot.cat.common.optimizer.cli.OptimizerCommandScope;
import com.holdmyspot.cat.common.optimizer.measurement.test.AuthorTrialsDriver;
import com.holdmyspot.cat.common.optimizer.measurement.test.DriverOptions;
import com.holdmyspot.cat.common.optimizer.measurement.test.TrialFormat;
import com.holdmyspot.cat.common.optimizer.port.SessionPort;
import com.holdmyspot.cat.common.runner.HarnessEnvironment;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.testng.annotations.Test;

/**
 * Tests {@link CodexDriverHarness}, which lets the evaluator trials author drivers start new Codex sessions from a
 * session of another harness, whose environment names no Codex thread.
 */
public final class CodexDriverHarnessTest
{
	/**
	 * Creates the test.
	 */
	public CodexDriverHarnessTest()
	{
	}

	/**
	 * Returns the environment of a driver that no Codex session runs, whose source home holds an API key login.
	 *
	 * @param home the user's home folder
	 * @return the environment
	 */
	private static Map<String, String> environment(Path home)
	{
		Map<String, String> environment = new HashMap<>(HarnessEnvironment.homeVariables(home, Platform.current()));
		environment.put("OPENAI_API_KEY", "fixture-key");
		return environment;
	}

	/**
	 * Returns the options of a run of one real session.
	 *
	 * @param root the folder that holds the run's folders
	 * @return the options
	 */
	private static List<String> run(Path root)
	{
		return new ArrayList<>(List.of("--held-out", root.resolve("held_out").toString(), "--project",
			root.resolve("project").toString(), "--test", "a_test", "--assertion", "an_assertion", "--work",
			root.resolve("work").toString(), "--pairs", "1", "--tree-commit", "abc123", "--artifact",
			root.resolve("artifact").toString(), "--home", root.resolve("home").toString(), "--max-sessions", "1"));
	}

	/**
	 * Returns why the harness refuses to build a run's port.
	 *
	 * @param harness     the harness
	 * @param scope       the open scope
	 * @param environment the driver's environment
	 * @param options     the run's options
	 * @return the reason
	 * @throws AssertionError if the harness builds the port
	 */
	private static String refusal(CodexDriverHarness harness, OptimizerCommandScope scope,
		Map<String, String> environment, DriverOptions options)
	{
		try
		{
			harness.sessions(scope, environment, options);
		}
		catch (IOException e)
		{
			return e.getMessage();
		}
		throw new AssertionError("The port was built without a request directory");
	}

	/**
	 * Verifies that the login check answers from the source home's login when no Codex session runs the driver.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void loginCheckNeedsNoCodexThread() throws IOException
	{
		// Requirement: R-I222
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("codex-driver-login")).toRealPath();
			Path home = Files.createDirectory(root.resolve("home"));
			Path project = Files.createDirectory(root.resolve("project"));
			ByteArrayOutputStream outBytes = new ByteArrayOutputStream();
			ByteArrayOutputStream errBytes = new ByteArrayOutputStream();
			int exit;
			try (PrintStream out = new PrintStream(outBytes, true, StandardCharsets.UTF_8);
				PrintStream err = new PrintStream(errBytes, true, StandardCharsets.UTF_8))
			{
				exit = AuthorTrialsDriver.run(List.of("--check-login", "--artifact", root.resolve("artifact").toString(),
						"--home", home.toString(), "--project", project.toString()), environment(home),
					new CodexDriverHarness(Yielding.waiting()), TrialFormat.ofProtocol(), (_, _) ->
					{
						throw new AssertionError("A login check builds no protocol");
					}, out, err);
			}
			String errors = errBytes.toString(StandardCharsets.UTF_8);
			requireThat(exit, "exit").withContext(errors, "errors").isEqualTo(0);
			requireThat(outBytes.toString(StandardCharsets.UTF_8).strip(), "out").withContext(errors, "errors").
				isEqualTo("login: yes");
		}
	}

	/**
	 * Verifies that a real run's port keeps its sessions' folders in the work folder when no Codex session runs the
	 * driver.
	 *
	 * @throws IOException if the fixture cannot be created or the port cannot be built
	 */
	@Test
	public void realRunNeedsNoCodexThread() throws IOException
	{
		// Requirement: R-I222
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("codex-driver-run")).toRealPath();
			Path home = Files.createDirectory(root.resolve("home"));
			Path project = Files.createDirectory(root.resolve("project"));
			Path requests = Files.createDirectory(root.resolve("requests"));
			List<String> arguments = run(root);
			arguments.addAll(List.of("--requests", requests.toString()));
			DriverOptions options = DriverOptions.parse(arguments);
			Map<String, String> environment = environment(home);
			CodexDriverHarness harness = new CodexDriverHarness(Yielding.waiting());
			try (OptimizerCommandScope scope = harness.open(environment, home, project, root.resolve("artifact")))
			{
				SessionPort port = harness.sessions(scope, environment, options);
				Path work = root.resolve("work");
				for (Path folder : port.resultsFolders())
					requireThat(folder.startsWith(work), "folder.startsWith(work)").withContext(folder, "folder").isTrue();
			}
		}
	}

	/**
	 * Verifies that a real run that names no request directory is refused before any session starts, because only the
	 * request server of the session that runs the driver can start a Codex session.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void realRunNeedsRequestDirectory() throws IOException
	{
		// Requirement: R-I222
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("codex-driver-requests")).toRealPath();
			Path home = Files.createDirectory(root.resolve("home"));
			Path project = Files.createDirectory(root.resolve("project"));
			DriverOptions options = DriverOptions.parse(run(root));
			Map<String, String> environment = environment(home);
			CodexDriverHarness harness = new CodexDriverHarness(Yielding.waiting());
			String message;
			try (OptimizerCommandScope scope = harness.open(environment, home, project, root.resolve("artifact")))
			{
				message = refusal(harness, scope, environment, options);
			}
			requireThat(message, "message").contains("--requests");
			requireThat(Files.exists(root.resolve("work")), "workExists").isFalse();
		}
	}
}
