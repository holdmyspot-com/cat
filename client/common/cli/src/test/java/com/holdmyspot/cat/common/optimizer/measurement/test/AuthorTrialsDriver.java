package com.holdmyspot.cat.common.optimizer.measurement.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.cli.OptimizerCommandScope;
import com.holdmyspot.cat.common.optimizer.execution.EvaluatorTrialsJob;
import com.holdmyspot.cat.common.optimizer.execution.EvaluatorTrialsProtocol;
import com.holdmyspot.cat.common.optimizer.port.ExtraPermissionSessions;
import com.holdmyspot.cat.common.optimizer.port.SessionPort;
import com.holdmyspot.cat.common.optimizer.port.SessionRequest;
import com.holdmyspot.cat.common.runner.AuthenticationEvidence;
import com.holdmyspot.cat.common.runner.policy.ExtraPermissions;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.BiFunction;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Runs evaluator trials author sessions of one arm of the story format measurement, one session for each pair, and
 * appends a row for each to {@code rows.jsonl} in the work folder.
 * <p>
 * Each session is built by the evaluator trials protocol of the running tree for the fixed input, started through the
 * contract author's agent, and measured by {@link AuthorTrialsSession}. With {@code --replay} the sessions replay
 * recorded answers and no harness starts; see {@link DriverOptions}. The driver ships in no artifact: it lives in a
 * test module and is started with {@code java --module-path <test classes and dependencies> --module <main>}.
 */
public final class AuthorTrialsDriver
{
	private static final String ROWS = "rows.jsonl";
	private static final String WORK = "--work";

	/**
	 * Prevents instantiation.
	 */
	private AuthorTrialsDriver()
	{
	}

	/**
	 * Runs the driver.
	 *
	 * @param arguments   the command's arguments
	 * @param environment the process environment, which the caller's {@code main} method reads
	 * @param harness     the harness whose sessions the driver runs
	 * @param arm         the format that the caller's tree is expected to ask for
	 * @param protocols   builds the tree's evaluator trials protocol from the JSON mapper and the session port
	 * @param out         receives one line for each session, the prompt digest and, for a login check, only
	 *                    {@code login: yes}, {@code login: no} or {@code login: unknown} with the type of the failure
	 * @param err         receives refusals and failures
	 * @return the exit status: 0 on success, 2 for refused options, 1 for a failure
	 * @throws NullPointerException if an argument is null
	 */
	public static int run(List<String> arguments, Map<String, String> environment, DriverHarness harness,
		TrialFormat arm, BiFunction<JsonMapper, SessionPort, EvaluatorTrialsProtocol> protocols, PrintStream out,
		PrintStream err)
	{
		requireThat(arguments, "arguments").isNotNull();
		requireThat(environment, "environment").isNotNull();
		requireThat(harness, "harness").isNotNull();
		requireThat(arm, "arm").isNotNull();
		requireThat(protocols, "protocols").isNotNull();
		requireThat(out, "out").isNotNull();
		requireThat(err, "err").isNotNull();
		DriverOptions options;
		try
		{
			options = DriverOptions.parse(arguments);
		}
		catch (IllegalArgumentException e)
		{
			err.println(e.getMessage());
			return 2;
		}
		TrialFormat tree = TrialFormat.ofProtocol();
		if (tree != arm)
		{
			err.println("This tree's evaluator trials protocol asks for the " + tree.arm() + " format, not the " +
				arm.arm() + " format; run the " + tree.arm() + " driver here");
			return 2;
		}
		// The project is the working folder, as it is for the launcher
		try (OptimizerCommandScope scope = harness.open(environment, options.path("--home"), options.path("--project"),
			options.path("--artifact")))
		{
			if (options.checkLogin())
			{
				out.println("login: " + loginState(harness, scope, environment));
				return 0;
			}
			return measure(options, environment, harness, arm, protocols, scope, out);
		}
		catch (IOException | RuntimeException e)
		{
			e.printStackTrace(err);
			return 1;
		}
		catch (InterruptedException _)
		{
			Thread.currentThread().interrupt();
			err.println("Interrupted");
			return 1;
		}
	}

	/**
	 * Returns whether the harness holds a login, without printing anything that the login holds: {@code yes} if the
	 * runner would give a session at least one setting or file of the source home's login, {@code no} if it would
	 * give none, and {@code unknown} with the type of the failure if the login cannot be read.
	 *
	 * @param harness     the harness
	 * @param scope       the scope
	 * @param environment the process environment
	 * @return the state
	 */
	private static String loginState(DriverHarness harness, OptimizerCommandScope scope,
		Map<String, String> environment)
	{
		try
		{
			Optional<AuthenticationEvidence> evidence = harness.login(scope, environment);
			if (evidence.isPresent() && !evidence.get().parts().isEmpty())
				return "yes";
			return "no";
		}
		catch (IOException | RuntimeException e)
		{
			return "unknown (" + e.getClass().getSimpleName() + ")";
		}
	}

	/**
	 * Runs the sessions of the run's pairs.
	 *
	 * @param options     the options
	 * @param environment the process environment
	 * @param harness     the harness
	 * @param arm         the arm
	 * @param protocols   builds the tree's evaluator trials protocol
	 * @param scope       the open scope
	 * @param out         receives one line for each session
	 * @return the exit status
	 * @throws IOException          if the input cannot be restored, a session cannot start or a row cannot be
	 *                              written
	 * @throws InterruptedException if the thread is interrupted
	 */
	private static int measure(DriverOptions options, Map<String, String> environment, DriverHarness harness,
		TrialFormat arm, BiFunction<JsonMapper, SessionPort, EvaluatorTrialsProtocol> protocols,
		OptimizerCommandScope scope, PrintStream out) throws IOException, InterruptedException
	{
		JsonMapper json = scope.json();
		Path work = options.path(WORK);
		Path rows = work.resolve(ROWS);
		options.requireBudget(paidRows(json, rows));
		SessionPort base;
		String harnessVersion;
		if (options.paid())
		{
			// The port is built before the work folder is written, so a run that cannot start its sessions leaves none
			base = harness.sessions(scope, environment, options);
			harnessVersion = version(harness.versionCommand());
		}
		else
		{
			List<ReplaySessionPort.Script> scripts = new ArrayList<>();
			for (Path record : options.replay())
				scripts.add(ReplaySessionPort.Script.read(json, record));
			base = new ReplaySessionPort(scripts);
			harnessVersion = "replay";
		}
		Files.createDirectories(work);
		AuthorTrialsInput input = AuthorTrialsInput.restore(json, options.path("--held-out"),
			options.path("--project"), options.path("--home"), options.target(), options.reportsExitStatus(),
			scope.evaluatorTiers().xhigh().profile(), options.value("--test"), options.value("--assertion"));
		SessionPort port = new ExtraPermissionSessions(base, ExtraPermissions.NONE, scope.roleAgents());
		EvaluatorTrialsProtocol protocol = protocols.apply(json, port);
		RunContext context = new RunContext(harness.name(), arm, options.firstPair(), options.value("--tree-commit"),
			harnessVersion, options.concurrency(), options.paid());
		AuthorTrialsSession session = new AuthorTrialsSession(json);
		Object lock = new Object();
		List<Future<?>> futures = new ArrayList<>();
		try (ExecutorService executor = Executors.newFixedThreadPool(options.concurrency()))
		{
			for (int pair = options.firstPair(); pair <= options.lastPair(); ++pair)
			{
				RunContext pairContext = context.withPair(pair);
				futures.add(executor.submit(() ->
				{
					Path author = work.resolve("sessions").resolve(arm.arm() + "-" + pairContext.pair()).
						resolve("author");
					if (Files.exists(author))
						throw new IOException(author + " exists; a pair's session runs once");
					Files.createDirectories(author);
					SessionRequest request = protocol.request(author, input.authoring(), EvaluatorTrialsJob.TUNING,
						input.assertion(), input.test(), input.cases());
					AuthorSessionRow row = session.run(port, request, pairContext);
					synchronized (lock)
					{
						Path prompts = Files.createDirectories(work.resolve("prompts"));
						Path prompt = prompts.resolve(arm.arm() + "-" + row.setup().promptSha256() + ".md");
						if (Files.notExists(prompt))
							Files.writeString(prompt, request.turns().getFirst());
						Files.writeString(rows, json.writeValueAsString(row.toJson(json)) + "\n",
							StandardOpenOption.CREATE, StandardOpenOption.APPEND);
						out.println(summary(row));
					}
					return null;
				}));
			}
			for (Future<?> future : futures)
				future.get();
		}
		catch (ExecutionException e)
		{
			throw new IOException(e.getCause());
		}
		return 0;
	}

	/**
	 * Returns the number of paid sessions that the rows file records.
	 *
	 * @param json the JSON mapper
	 * @param rows the rows file
	 * @return the count
	 * @throws IOException if the file cannot be read
	 */
	private static int paidRows(JsonMapper json, Path rows) throws IOException
	{
		if (Files.notExists(rows))
			return 0;
		int count = 0;
		for (String line : Files.readAllLines(rows))
		{
			if (line.isBlank())
				continue;
			JsonNode row = json.readTree(line);
			if (row.path("paid").asBoolean())
				++count;
		}
		return count;
	}

	/**
	 * Returns the first line that a version command prints.
	 *
	 * @param command the command
	 * @return the line, or {@code unknown} with the reason
	 */
	private static String version(List<String> command)
	{
		try
		{
			Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
			String line;
			try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream(),
				StandardCharsets.UTF_8)))
			{
				line = reader.readLine();
			}
			process.waitFor();
			if (line == null)
				return "unknown: no output";
			return line.strip();
		}
		catch (IOException e)
		{
			return "unknown: " + e.getMessage();
		}
		catch (InterruptedException _)
		{
			Thread.currentThread().interrupt();
			return "unknown: interrupted";
		}
	}

	/**
	 * Returns a one-line summary of a session.
	 *
	 * @param row the session's row
	 * @return the summary
	 */
	private static String summary(AuthorSessionRow row)
	{
		String output = row.measure().usage().map(usage -> String.valueOf(usage.output())).orElse("unknown");
		return row.context().arm().arm() + " pair " + row.context().pair() + ": " + row.measure().outcome() +
			", correction turn " + row.measure().correctionTurn() + ", output tokens " + output + ", seconds " +
			SessionTable.seconds(row.measure().durationNanos()) + ", trials " + row.measure().trialCount() +
			", profile " + row.setup().effective().model() + "/" + row.setup().effective().effort() + " (" +
			row.setup().agent() + "), prompt " + row.setup().promptSha256() + ", missing " +
			row.missingFields();
	}
}
