package com.holdmyspot.cat.common.runner;

import com.holdmyspot.cat.common.FileLocks;
import com.holdmyspot.cat.common.Pause;
import com.holdmyspot.cat.common.StubDirectory;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.runner.launcher.RunnerArguments;
import com.holdmyspot.cat.common.runner.policy.ExtraPermissions;
import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.PrintWriter;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.time.Instant;
import java.time.InstantSource;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

/**
 * Hands a runner launch to the runner that serves the session's requests outside its sandbox: inside a nested session,
 * the nested session's own runner, and outside a nested session, the session's request server.
 * <p>
 * A session's commands cannot start a sandboxed harness: they run in a sandbox, inside which no harness sandbox can
 * start. A runner launcher that the session runs packs the launch as a session request instead, waits for the runner
 * that serves it to finish it, and returns the requested session's transcript and receipt as its own. With {@code
 * --conversation}, the launch publishes the request without its records and sends each of the conversation's messages
 * as the request's next record while the session runs. When the parent's nested session may request no further session,
 * the parent refuses the request and the launch exits with status 2 and the reason. Inside a nested session, the parent
 * chooses the results folder, the artifact, its own denied reads, the limits of the sessions it requests and the source
 * home of their credential, so a launch may not choose them: the parent runner, which runs with
 * the user's permissions, would otherwise read files that the session chose. Outside a nested session, a launch chooses
 * the limits and the source home of the session it requests. The
 * copy of the session's nested session that its runner returns is copied into the launch's results folder, which inside
 * a nested session only a launch that names one has; otherwise the copy stays in the response that the nested session's
 * runner keeps. A launch may name the options that only narrow the requested session or describe its own inputs:
 * further denied reads, the workspace files, the read-only evidence, the tool-output token limit and the instruction
 * files. The files and directories that it names travel inside the request, so each must be one that the session's
 * sandbox lets it read. A wait for the session's request server ends with a failure once that server ends without
 * having published the response, because no server runs the request after that.
 */
public final class SessionRequestForwarder
{
	/**
	 * How often a served session's sender checks for its records and for the nested session's response.
	 */
	public static final Duration RESPONSE_POLL = Duration.ofMillis(100);
	/**
	 * How long a response that stays unreadable is waited for before it is reported. The wait is measured by the
	 * launch's clock, so it does not depend on how often the launch checks.
	 */
	private static final Duration UNREADABLE_RESPONSE_WAIT = Duration.ofMinutes(1);
	/**
	 * Options that the parent runner chooses for the sessions it requests inside a nested session, and their manifest
	 * fields.
	 */
	private static final Map<String, String> PARENT_OPTIONS = Map.of("--session-requests", "session_requests",
		"--request-depth", "request_depth", "--max-concurrency", "max_concurrency", "--capacity-wait", "capacity_wait",
		"--agent", "agent", AuthenticationOptions.HOME_OPTION, "home",
		RunnerArguments.HARNESS_HOME_OPTION, RequestArchive.HARNESS_HOME);
	/**
	 * The coordinator through which this process's waits ask whether a request server holds its session's lock. No
	 * waiting process holds that lock itself, so closing the channel that asked releases no lock of the process.
	 */
	private static final FileLocks SERVER_CHECKS = new FileLocks();
	/**
	 * How the failure of a request whose request server ended before answering it begins.
	 */
	static final String SERVER_ENDED = "The request server ended while this request was waiting for its response.";

	/**
	 * The runner that serves a launch's request.
	 */
	public enum Route
	{
		/**
		 * The nested session's runner, which chooses the limits of the sessions that its nested session's session requests.
		 */
		RUN,
		/**
		 * The session's request server, outside a nested session, which applies the limits that the launch names.
		 */
		SERVER;

		/**
		 * Returns the bounds that the route's requests stay within.
		 *
		 * @return the bounds
		 */
		private RequestLimits limits()
		{
			return switch (this)
			{
				case RUN -> RequestLimits.IN_NESTED_SESSION;
				case SERVER -> RequestLimits.UNBOUNDED;
			};
		}

		/**
		 * Returns the check of whether the route's runner can still answer a request.
		 *
		 * @param requests the directory into which the request is written
		 * @return the check
		 */
		private ServerCheck serverCheck(Path requests)
		{
			return switch (this)
			{
				// The nested session's runner lives as long as the nested session whose command waits
				case RUN -> () -> true;
				case SERVER ->
				{
					Path session = requests.toAbsolutePath().getParent();
					yield () -> RequestServer.serves(session, SERVER_CHECKS);
				}
			};
		}
	}

	/**
	 * Tells whether the runner that serves a request can still answer it.
	 */
	@FunctionalInterface
	interface ServerCheck
	{
		/**
		 * Indicates whether the runner can still answer the request.
		 *
		 * @return {@code false} if the runner has ended
		 * @throws IOException if the runner cannot be checked
		 */
		boolean isServed() throws IOException;
	}

	/**
	 * Options that a launch may name more than once.
	 */
	private static final Set<String> REPEATABLE_OPTIONS = Set.of("--plugin", TrialPluginInput.ID_OPTION, "--deny-read",
		RunnerArguments.CAT_DENY_READ_OPTION, "--read-only-evidence");
	/**
	 * The options that take a value and that a launch may name.
	 */
	private static final Set<String> VALUE_OPTIONS = Set.of("--artifact", "--results", "--project", "--plugin",
		"--model", "--effort", "--input", "--output", "--receipt", ExtraPermissions.OPTION, Conversation.OPTION,
		"--deny-read", RunnerArguments.CAT_DENY_READ_OPTION, "--workspace", "--read-only-evidence",
		"--instruction-files", "--session-role",
		"--tool-output-token-limit", RunnerArguments.RESUME_OPTION, TrialPluginInput.ID_OPTION,
		RunnerArguments.RESULT_PROJECT_LINKS_OPTION, RunnerArguments.STUB_DIRECTORY_OPTION,
		RunnerArguments.ANSWER_SCHEMA_OPTION);

	/**
	 * Forwards one launch and waits for its requested session to end. The launch writes its {@code --output} as
	 * {@link #forward(Route, String, String[], Reader, Path, Path, Pause, OutputStream, PrintWriter)} does.
	 *
	 * @param harness  the harness of the runner launcher
	 * @param args     the runner launcher's options
	 * @param input    the launch's {@code turn} and {@code complete} records when neither {@code --input} nor
	 *                 {@code --conversation} is given
	 * @param requests the nested session's requests directory
	 * @param pause    paces checks for the session's progress
	 * @param output   receives the session's transcript when {@code --output} is absent
	 * @param errors   receives the reason when the session does not complete, and what the session's runner wrote to
	 *                 standard error when it does
	 * @return {@code 0} if the session completed, {@code 75} if it found no capacity, {@code 2} if the nested session
	 *         allows no further session, or {@code 1} otherwise
	 * @throws IllegalArgumentException if an option is unknown, incomplete, repeated or chosen by the parent runner, if
	 *                                  {@code --input} and {@code --conversation} are both given, or if the launch
	 *                                  names no {@code --model} or no {@code --effort}
	 * @throws IOException              if the records are invalid, a file or directory that the launch names cannot be
	 *                                  read, {@code --output} names a link, a folder or another entry that is neither a
	 *                                  regular file nor the null device, or the transcript, request or response cannot
	 *                                  be read or written
	 */
	public static int forward(String harness, String[] args, Reader input, Path requests, Pause pause,
		OutputStream output, PrintWriter errors) throws IOException
	{
		return forward(Route.RUN, harness, args, input, requests, null, pause, output, errors);
	}

	/**
	 * Forwards one launch and waits for its requested session to end. The session's results are copied into the
	 * launch's results folder as {@code <results folder>/<harness>/<session ID>}, outside a nested session or when the
	 * launch names one inside a nested session. Outside a nested session, the response is removed once the launch has
	 * copied what it needs.
	 * <p>
	 * A regular file at {@code --output} is replaced: the launch removes that directory entry and writes the transcript
	 * into a new file, so the earlier file keeps its content under its other names. When the path is {@code /dev/null}
	 * and that entry is a device, the transcript is written to the device, which stays. When a link, a folder or another
	 * entry that is neither a regular file nor that device lies at the path, the launch fails before it publishes a
	 * request, and the entry and what it leads to stay as they are.
	 *
	 * @param route                the runner that serves the request
	 * @param harness              the harness of the runner launcher
	 * @param args                 the runner launcher's options
	 * @param input                the launch's {@code turn} and {@code complete} records when neither {@code --input} nor
	 *                             {@code --conversation} is given
	 * @param requests             the directory into which the launch writes its request
	 * @param defaultResultsFolder the results folder of a launch that names no {@code --results} outside a nested
	 *                             session, or {@code null} inside one
	 * @param pause                paces checks for the session's progress
	 * @param output               receives the session's transcript when {@code --output} is absent
	 * @param errors               receives the reason when the session does not complete, and what the session's runner
	 *                             wrote to standard error when it does
	 * @return {@code 0} if the session completed, {@code 75} if it found no capacity, {@code 2} if the session was
	 *         refused, or {@code 1} otherwise
	 * @throws NullPointerException     if any argument other than {@code defaultResultsFolder} is null, or if
	 *                                  {@code defaultResultsFolder} is null outside a nested session
	 * @throws IllegalArgumentException if an option is unknown, incomplete, repeated or, inside a nested session,
	 *                                  chosen by the parent runner, if {@code --input} and {@code --conversation} are
	 *                                  both given, if {@code --receipt} is given with {@code --output /dev/null}, or if
	 *                                  the launch names no {@code --model} or no {@code --effort}
	 * @throws IOException              if the records are invalid, a file or directory that the launch names cannot be
	 *                                  read, {@code --output} names a link, a folder or another entry that is neither a
	 *                                  regular file nor the null device, the transcript, request or response cannot be
	 *                                  read or written, the request server ends before it publishes the response, or the
	 *                                  session's nested session cannot be copied
	 */
	public static int forward(Route route, String harness, String[] args, Reader input, Path requests,
		Path defaultResultsFolder, Pause pause, OutputStream output, PrintWriter errors) throws IOException
	{
		return forward(route, harness, args, input, requests, defaultResultsFolder, InstantSource.system(),
			ResultsCopy.Mover.rename(), pause, output, errors);
	}

	/**
	 * Forwards one launch as {@link #forward(Route, String, String[], Reader, Path, Path, Pause, OutputStream,
	 * PrintWriter)} does, moving the session's results out of the response with a mover and timing a copy that replaces
	 * a move by a clock.
	 *
	 * @param route                the runner that serves the request
	 * @param harness              the harness of the runner launcher
	 * @param args                 the runner launcher's options
	 * @param input                the launch's {@code turn} and {@code complete} records when neither {@code --input} nor
	 *                             {@code --conversation} is given
	 * @param requests             the directory into which the launch writes its request
	 * @param defaultResultsFolder the results folder of a launch that names no {@code --results} outside a nested
	 *                             session, or {@code null} inside one
	 * @param clock                times a copy of the session's results and how long its response stays unreadable
	 * @param mover                renames the files and directories of the session's results into the launch's
	 *                             results folder
	 * @param pause                paces checks for the session's progress
	 * @param output               receives the session's transcript when {@code --output} is absent
	 * @param errors               receives the reason when the session does not complete, and what the session's runner
	 *                             wrote to standard error when it does
	 * @return {@code 0} if the session completed, {@code 75} if it found no capacity, {@code 2} if the session was
	 *         refused, or {@code 1} otherwise
	 * @throws NullPointerException     if any argument other than {@code defaultResultsFolder} is null, or if
	 *                                  {@code defaultResultsFolder} is null outside a nested session
	 * @throws IllegalArgumentException if an option is unknown, incomplete, repeated or, inside a nested session,
	 *                                  chosen by the parent runner, if {@code --input} and {@code --conversation} are
	 *                                  both given, if {@code --receipt} is given with {@code --output /dev/null}, or if
	 *                                  the launch names no {@code --model} or no {@code --effort}
	 * @throws IOException              if the records are invalid, a file or directory that the launch names cannot be
	 *                                  read, {@code --output} names a link, a folder or another entry that is neither a
	 *                                  regular file nor the null device, the transcript, request or response cannot be
	 *                                  read or written, the request server ends before it publishes the response, or the
	 *                                  session's nested session cannot be copied
	 */
	public static int forward(Route route, String harness, String[] args, Reader input, Path requests,
		Path defaultResultsFolder, InstantSource clock, ResultsCopy.Mover mover, Pause pause, OutputStream output,
		PrintWriter errors) throws IOException
	{
		requireThat(route, "route").isNotNull();
		requireThat(harness, "harness").isNotBlank();
		requireThat(args, "args").isNotNull();
		requireThat(input, "input").isNotNull();
		requireThat(requests, "requests").isDirectory();
		if (route == Route.SERVER)
			requireThat(defaultResultsFolder, "defaultResultsFolder").isNotNull();
		requireThat(clock, "clock").isNotNull();
		requireThat(mover, "mover").isNotNull();
		requireThat(pause, "pause").isNotNull();
		requireThat(output, "output").isNotNull();
		requireThat(errors, "errors").isNotNull();
		JsonMapper json = JsonMapper.builder().build();
		Launch launch = parse(json, route, harness, args);
		// Checked before the launch publishes anything, so that a path that cannot take the transcript starts no session
		if (launch.transcript() != null)
			OutputTranscript.requireUsable(launch.transcript());
		ObjectNode request = launch.request();
		String id = UUID.randomUUID().toString();
		stampProbe(route, request, requests, id, json);
		JsonNode response;
		AtomicReference<Optional<String>> incomplete = new AtomicReference<>(Optional.empty());
		if (launch.conversation() == null)
		{
			List<String> prompts;
			if (launch.records() == null)
				prompts = prompts(json, input);
			else
			{
				try (Reader file = Files.newBufferedReader(launch.records(), StandardCharsets.UTF_8))
				{
					prompts = prompts(json, file);
				}
			}
			// The launch holds its lock from before it publishes the request until it ends, so that its server stops the
			// requested session if the launch ends first
			try (StreamedRequest.Sender _ = new StreamedRequest.Sender(requests.toAbsolutePath(), id))
			{
				RequestArchive.pack(json, requests.toAbsolutePath().resolve(id + RequestArchive.EXTENSION), request,
					prompts, RequestArchive.NULL_DEVICE, route.limits());
				response = awaitTranscript(json, requests, id, route.serverCheck(requests), clock, pause, output,
					launch.transcript(), Function.identity(), (answer, records) -> incomplete.set(collect(route, harness, launch,
						defaultResultsFolder, requests, id, answer, clock, mover, records, errors)));
			}
		}
		else
		{
			// The conversation ends after the launch has what it keeps, so the asking session that reads its last line
			// finds the copy of its nested session in place
			response = converse(json, request, requests, id, route.serverCheck(requests), launch.conversation(),
				RequestArchive.NULL_DEVICE, route.limits(), clock, pause, output, launch.transcript(),
				(answer, records) -> incomplete.set(collect(route, harness, launch, defaultResultsFolder, requests, id,
					answer, clock, mover, records, errors)));
		}
		String status = response.path("status").asString();
		if (incomplete.get().isPresent() && status.equals("completed"))
		{
			errors.println(incomplete.get().get());
			return 1;
		}
		if (status.equals("completed"))
			return 0;
		errors.println("The requested session ended with status " + status + ": " +
			response.path("reason").asString());
		if (status.equals("capacity"))
			return HarnessCapacityWaitExpiredException.EXIT_STATUS;
		if (status.equals("refused"))
			return HarnessRunnerOptions.REFUSED_LAUNCH_STATUS;
		return 1;
	}

	/**
	 * Runs the sandbox probe of a launch that a harness session's command sends to the session's request server, which
	 * shows the server whether a sandbox confines the command. A launch inside a nested session goes to the nested
	 * session's runner, which set the session's sandbox itself, and runs none.
	 *
	 * @param route    the runner that serves the launch
	 * @param request  the launch's manifest
	 * @param requests the directory into which the launch is published
	 * @param id       the launch's name
	 * @param json     reads the session directory's marker
	 */
	private static void stampProbe(Route route, ObjectNode request, Path requests, String id, JsonMapper json)
	{
		if (route == Route.SERVER)
		{
			SandboxProbes.stamp(request, requests, id, request.path(RequestArchive.OPTIMIZER_SESSION).asBoolean(false),
				json);
		}
	}

	/**
	 * Keeps what a launch takes from its session's response: the receipt that {@code --receipt} names and the session's
	 * results, which go into the launch's results folder outside a nested session, and inside a nested session when the
	 * launch names one. Outside a nested session, the results move out of the response, which is removed once the launch
	 * has taken what it needs unless it holds partial results; inside one, the response keeps its results for as long as
	 * the nested session lasts, so they are copied. A copy that takes long enough to report its progress, including one
	 * that replaces a move that cannot rename, writes its progress records to {@code records}, and the receipt lists the
	 * summary of each such copy, its runner's and the launch's, as the reason why the session's end waited. A summary of
	 * the runner's copy that is malformed is left out of the receipt, and its reason goes to {@code errors}. A completed
	 * session's runner states no reason, so what it wrote to standard error goes to {@code errors} too.
	 *
	 * @param route                the runner that serves the request
	 * @param harness              the harness of the runner launcher
	 * @param launch               the launch
	 * @param defaultResultsFolder the results folder of a launch that names no {@code --results} outside a nested
	 *                             session, or {@code null} inside one
	 * @param requests             the directory into which the launch wrote its request
	 * @param id                   the request identifier
	 * @param response             the response
	 * @param clock                times a copy of the session's results
	 * @param mover                renames the files and directories of the session's results outside a nested session
	 * @param records              receives the copy's progress records, where the session's transcript goes
	 * @param errors               receives a completed session's runner warnings, the reason why the copy's progress
	 *                             records stopped, and why the response's summary of its runner's copy was ignored
	 * @return the reason why the copy of the session's nested session is incomplete, or empty if it is complete or the
	 *   launch copies none
	 * @throws IOException if the receipt or the session's nested session cannot be copied
	 */
	private static Optional<String> collect(Route route, String harness, Launch launch, Path defaultResultsFolder,
		Path requests, String id, JsonNode response, InstantSource clock, ResultsCopy.Mover mover, OutputStream records,
		PrintWriter errors) throws IOException
	{
		JsonMapper json = JsonMapper.builder().build();
		List<CopyProgress.Summary> copyTimes = new ArrayList<>();
		JsonNode serverCopyTime = response.path(SessionRequestBroker.RESULTS_COPY_PROGRESS_FIELD);
		if (!serverCopyTime.isMissingNode())
		{
			// A summary that cannot be read must not keep the session's results from the launch
			try
			{
				copyTimes.add(CopyProgress.Summary.fromJson(serverCopyTime));
			}
			catch (IOException e)
			{
				errors.println("The runner's results copy summary was ignored: " + e.getMessage());
			}
		}
		// A completed session states no reason, so its runner's warnings would otherwise reach nobody
		if (response.path("status").asString().equals("completed"))
		{
			String warnings = SessionRequestBroker.runnerDiagnostic(responses(requests, id), "");
			if (!warnings.isEmpty())
				errors.println(warnings);
		}
		Path childReceipt = responses(requests, id).resolve("receipt.json");
		boolean keepsReceipt = launch.receipt() != null && Files.isRegularFile(childReceipt);
		if (keepsReceipt)
			keepReceipt(json, childReceipt, launch.receipt(), copyTimes);
		Path resultsFolder = launch.resultsFolder();
		if (resultsFolder == null)
		{
			// Inside a nested session, the copy stays in the response, which the nested session's runner keeps while that
			// session lasts
			if (route != Route.SERVER)
				return Optional.empty();
			resultsFolder = defaultResultsFolder;
		}
		CopyProgress progress = new CopyProgress(json, CopyProgress.LAUNCHER, clock, line ->
		{
			records.write((line + "\n").getBytes(StandardCharsets.UTF_8));
			records.flush();
		});
		Optional<ResultsCopy.Mover> moves = Optional.empty();
		if (route == Route.SERVER)
			moves = Optional.of(mover);
		Optional<String> incomplete = copyResults(response, resultsFolder.resolve(harness), launch.project(),
			Optional.empty(), moves, progress);
		Optional<CopyProgress.Summary> copyTime = progress.finish();
		if (progress.failure().isPresent())
		{
			errors.println("The progress of the results copy could not be written: " +
				progress.failure().get().getMessage());
		}
		if (copyTime.isPresent() && keepsReceipt)
		{
			copyTimes.add(copyTime.get());
			keepReceipt(json, childReceipt, launch.receipt(), copyTimes);
		}
		if (route == Route.SERVER && !response.has(SessionRequestBroker.PARTIAL_RESULTS_FIELD))
			TemporaryDirectories.deleteRecursively(responses(requests, id));
		return incomplete;
	}

	/**
	 * Writes the receipt that {@code --receipt} names: a copy of the session's receipt, which also lists the summary of
	 * each copy of the session's results that took long enough to report its progress.
	 *
	 * @param json         writes the receipt
	 * @param childReceipt the session's receipt
	 * @param receipt      the file that {@code --receipt} names
	 * @param copyTimes    the summaries of the copies that reported their progress, in the order of the copies
	 * @throws IOException if the session's receipt cannot be read or is not a JSON object, or the receipt cannot be
	 *                     written
	 */
	private static void keepReceipt(JsonMapper json, Path childReceipt, Path receipt,
		List<CopyProgress.Summary> copyTimes) throws IOException
	{
		Files.createDirectories(receipt.toAbsolutePath().getParent());
		if (copyTimes.isEmpty())
		{
			Files.copy(childReceipt, receipt, StandardCopyOption.REPLACE_EXISTING);
			return;
		}
		if (!(json.readTree(childReceipt.toFile()) instanceof ObjectNode copy))
			throw new IOException("The session's receipt is not a JSON object: " + childReceipt);
		ArrayNode summaries = copy.putArray(NestedSessionReceipt.RESULTS_COPIES);
		for (CopyProgress.Summary copyTime : copyTimes)
			summaries.add(copyTime.toJson(json));
		SessionRequestCli.write(json, receipt, copy);
	}

	/**
	 * Copies or moves the session's results that a response names into a harness's results folder, under the identifier
	 * that the harness gave the session. The session ran in a slot, whose name every session of the slot shares, so the
	 * copy takes the session's own identifier, which no other session has.
	 *
	 * @param response       the response
	 * @param harnessResults the directory that holds the harness's results copies in the launch's results folder
	 * @param project        the project that the launch named, which the copy's manifest names
	 * @param retained       the guarded checkpoint that the request resumed, or empty
	 * @param mover          renames the results' files and directories out of the response, or empty to copy them
	 * @param progress       reports the copy's progress
	 * @return the reason why the copy is incomplete, or empty if the response names no results or the copy is
	 *   complete
	 * @throws IOException if the nested session cannot be copied
	 */
	private static Optional<String> copyResults(JsonNode response, Path harnessResults, Path project,
		Optional<RetainedTrialClaim> retained, Optional<ResultsCopy.Mover> mover, CopyProgress progress)
		throws IOException
	{
		String resultsCopy = response.path(SessionRequestBroker.RESULTS_COPY_FIELD).asString("");
		String sessionId = response.path(SessionRequestBroker.SESSION_ID).asString("");
		if (resultsCopy.isEmpty() || !RecordCopy.isSessionId(sessionId))
			return Optional.empty();
		if (retained.isPresent())
		{
			RetainedTrialClaim claim = retained.get();
			if (!claim.identity().session().orElseThrow().sessionId().equals(sessionId))
				throw new IOException("The resumed results name a different session");
			return ResultsCopy.transferResumed(Path.of(resultsCopy), harnessResults.resolve(sessionId), sessionId,
				project, claim.completedTurns(), mover, progress).incomplete();
		}
		return ResultsCopy.transferResumed(Path.of(resultsCopy), harnessResults.resolve(sessionId), sessionId, project,
			-1, mover, progress).incomplete();
	}

	/**
	 * Serves one session of a CAT command, such as the prompt optimizer, through the nested session's runner: streams
	 * the command's records to the requested session as it writes them, copies the session's records back as they
	 * arrive, and copies the session's results, which the nested session's runner names in its response, into the
	 * launch's {@code --results} as {@code <results folder>/<harness>/<session id>}, where the session ID is the one
	 * that the harness gave the session. The command creates that directory's {@code artifacts} once the runner reports
	 * the ID, so that what the command writes into the session's results while it runs has a place. Before the command
	 * reads the record that reports the end of a completed turn, that run holds the session's {@code project} and
	 * {@code initial-project} as the turn left them, so that the command can read what the session has written so far,
	 * as it does in a session that it runs directly. A nested session that allows no further session refuses the session
	 * before it publishes anything. The nested session's runner installs its own CAT for {@code --install-cat}, so a
	 * launch that names another CAT as {@code --artifact} sends that CAT as a plugin, as a launch that goes to a request
	 * server does.
	 *
	 * @param command     names the command in a refusal, such as {@code "The prompt optimizer"}
	 * @param harness     the harness of the session
	 * @param ownArtifact the CAT artifact that the command runs from
	 * @param arguments   the runner's options, which name {@code --results}
	 * @param input       the {@code turn}, {@code interrupt} and {@code complete} records, one per line
	 * @param output      receives the session's records, one per line, and the progress of a copy that takes long
	 * @param requests    the nested session's requests directory
	 * @param pause       paces checks for the session's progress, and throws once the calling thread is
	 *                    interrupted, which ends the request and stops the session
	 * @throws IllegalArgumentException if an option is unknown, incomplete, repeated or chosen by the parent runner, if
	 *                                  the launch names {@code --input} or {@code --conversation}, or no
	 *                                  {@code --results}, {@code --model} or {@code --effort}
	 * @throws LaunchRefusedException   if the nested session allows no further session or its runner refused the session
	 * @throws IOException              if the session did not complete, a file or directory that the launch names
	 *                                  cannot be read, the request or response cannot be read or written, or the results
	 *                                  copy cannot be copied in full
	 */
	public static void serve(String command, String harness, Path ownArtifact, List<String> arguments, Reader input,
		Writer output, Path requests, Pause pause) throws IOException
	{
		serve(Route.RUN, command, harness, ownArtifact, arguments, input, output, requests, pause);
	}

	/**
	 * Serves one session of a CAT command, such as the prompt optimizer, through the runner that a route names, as
	 * {@link #serve(String, String, Path, List, Reader, Writer, Path, Pause)} does inside a nested session. Outside a
	 * nested session, the response is removed once the command has copied the results copy.
	 *
	 * @param route       the runner that serves the request
	 * @param command     names the command in a refusal, such as {@code "The prompt optimizer"}
	 * @param harness     the harness of the session
	 * @param ownArtifact the CAT artifact that the command runs from
	 * @param arguments   the runner's options, which name {@code --results}
	 * @param input       the {@code turn}, {@code interrupt} and {@code complete} records, one per line
	 * @param output      receives the session's records, one per line, and the progress of a copy that takes long
	 * @param requests    the directory into which the command writes its request
	 * @param pause       paces checks for the session's progress, and throws once the calling thread is
	 *                    interrupted, which ends the request and stops the session
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if an option is unknown, incomplete, repeated or, inside a nested session,
	 *                                  chosen by the parent runner, if the launch names {@code --input} or {@code
	 *                                  --conversation}, or no {@code --results}, {@code --model} or {@code --effort}
	 * @throws LaunchRefusedException   if the nested session allows no further session or the runner refused the session
	 * @throws IOException              if the session did not complete, a file or directory that the launch names
	 *                                  cannot be read, the request or response cannot be read or written, or the results
	 *                                  copy cannot be copied in full
	 */
	public static void serve(Route route, String command, String harness, Path ownArtifact, List<String> arguments,
		Reader input, Writer output, Path requests, Pause pause) throws IOException
	{
		serve(route, UUID.randomUUID(), command, harness, ownArtifact, arguments, input, output, requests, pause);
	}

	/**
	 * Serves one session with the given request identifier.
	 *
	 * @param route       the runner that serves the request
	 * @param requestId   the request identifier
	 * @param command     names the command in a refusal
	 * @param harness     the harness of the session
	 * @param ownArtifact the CAT artifact that the command runs from
	 * @param arguments   the runner's options
	 * @param input       the streamed records
	 * @param output      receives the session's records, followed by the progress records of a copy of the session's
	 *                    results that takes long enough to report its progress
	 * @param requests    the request directory
	 * @param pause       paces progress checks
	 * @param clock       times a copy of the session's results and how long its response stays unreadable
	 * @param mover       renames the session's results out of the response outside a nested session
	 * @param retained    the checkpoint and original project of a guarded resume
	 * @param atOnce      {@code true} if the request carries every turn of {@code input}, which ends with
	 *                    {@code complete}, or {@code false} if the turns follow the request as records
	 * @throws IOException if forwarding fails
	 */
	private static void serveInternal(Route route, UUID requestId, String command, String harness, Path ownArtifact,
		List<String> arguments, Reader input, Writer output, Path requests, Pause pause, InstantSource clock,
		ResultsCopy.Mover mover, Optional<RetainedLaunch> retained, boolean atOnce) throws IOException
	{
		requireThat(route, "route").isNotNull();
		requireThat(requestId, "requestId").isNotNull();
		requireThat(command, "command").isNotBlank();
		requireThat(harness, "harness").isNotBlank();
		requireThat(ownArtifact, "ownArtifact").isNotNull();
		requireThat(arguments, "arguments").isNotNull();
		requireThat(input, "input").isNotNull();
		requireThat(output, "output").isNotNull();
		requireThat(requests, "requests").isNotNull();
		requireThat(pause, "pause").isNotNull();
		requireThat(clock, "clock").isNotNull();
		requireThat(mover, "mover").isNotNull();
		JsonMapper json = JsonMapper.builder().build();
		Launch launch = parse(json, route, harness, arguments.toArray(String[]::new));
		if (launch.records() != null || launch.conversation() != null)
			throw new InvalidArgumentsException("A served session takes its records from its input");
		if (launch.resultsFolder() == null)
			throw new InvalidArgumentsException("A served session names --results");
		if (!launch.request().has(RequestArchive.RESUME))
		{
			Optional<String> refusal = SessionRequestAccess.furtherRequestRefusal(requests);
			if (refusal.isPresent())
				throw new LaunchRefusedException(SessionRequestAccess.refusalMessage(command, refusal.get()));
		}
		String id = requestId.toString();
		ObjectNode request = launch.request();
		List<String> prompts;
		if (atOnce)
			prompts = prompts(json, input);
		else
		{
			prompts = List.of();
			request.put(StreamedRequest.INPUT_FIELD, StreamedRequest.STREAM);
		}
		request.put("turn_copy", true);
		stampProbe(route, request, requests, id, json);
		Optional<RetainedTrialClaim> claim = retained.map(RetainedLaunch::claim);
		if (claim.isPresent())
		{
			RetainedTrialResponse.HarnessSession session = claim.get().identity().session().orElseThrow();
			if (!session.harness().equals(harness) ||
				!session.sessionId().equals(request.path(RequestArchive.RESUME).stringValue("")))
			{
				throw new InvalidArgumentsException("The retained trial claim must match the resume harness and session");
			}
			request.set(RequestArchive.RETAINED_TRIAL_CLAIM, claim.get().write(json));
		}
		if (request.path("install_cat").asBoolean(false) && launch.artifact() != null &&
			!isSame(launch.artifact(), ownArtifact))
		{
			request.withArray("plugins").insert(0, launch.artifact().toString());
			if (request.has(TrialPluginInput.PROVENANCE_FIELD))
				request.withArray(TrialPluginInput.PROVENANCE_FIELD).insertNull(0);
		}
		JsonNode response;
		Path responses = responses(requests, id);
		try (RecordCopy copy = new RecordCopy(json, output, launch.resultsFolder().resolve(harness),
			     responses.resolve(SessionRequestBroker.TURN_COPY), claim);
		     TurnFeed records = streamedRecords(input, atOnce);
		     StreamedRequest.Sender sender = new StreamedRequest.Sender(requests.toAbsolutePath(), id))
		{
			// The sender's lock is held while the request is served whether or not its turns follow it, so that the
			// runner stops a session whose requester ended
			RequestArchive.pack(json, requests.toAbsolutePath().resolve(id + RequestArchive.EXTENSION), request,
				prompts, RequestArchive.NULL_DEVICE, route.limits());
			Pause sending;
			if (records == null)
				sending = pause;
			else
			{
				sending = () ->
				{
					for (Optional<String> next = records.poll(); next.isPresent(); next = records.poll())
						sender.send(next.get());
					pause.pause();
				};
			}
			response = await(json, requests, id, route.serverCheck(requests), clock, sending, copy);
			// The nested session's copy replaces the copies of the turns, which the copy of the nested session would
			// otherwise collide with. No such copy follows a response that holds partial results, so the turns' copies stay
			if (!response.has(SessionRequestBroker.PARTIAL_RESULTS_FIELD))
				copy.deleteTurnCopies();
		}
		String status = response.path("status").asString("");
		String reason = response.path("reason").asString("");
		boolean kept = !response.path(SessionRequestBroker.RESULTS_COPY_FIELD).asString("").isEmpty() &&
			RecordCopy.isSessionId(response.path(SessionRequestBroker.SESSION_ID).asString(""));
		Path project = retained.map(RetainedLaunch::project).orElse(launch.project());
		// Outside a nested session the response is removed next, so its results move. A copy that replaces the move, or
		// that takes long enough to report its progress, writes its progress records to the command's record stream,
		// which ignores them
		Optional<ResultsCopy.Mover> moves = Optional.empty();
		if (route == Route.SERVER)
			moves = Optional.of(mover);
		CopyProgress progress = new CopyProgress(json, CopyProgress.LAUNCHER, clock, line ->
		{
			output.write(line);
			output.write('\n');
			output.flush();
		});
		Optional<String> incomplete = copyResults(response, launch.resultsFolder().resolve(harness), project,
			retained.map(RetainedLaunch::claim), moves, progress);
		progress.finish();
		if (route == Route.SERVER && !response.has(SessionRequestBroker.PARTIAL_RESULTS_FIELD))
			TemporaryDirectories.deleteRecursively(responses(requests, id));
		boolean succeeded = status.equals("completed") || status.equals(SessionRequestBroker.SUSPENDED);
		if (incomplete.isPresent() && succeeded)
			throw new IOException(incomplete.get());
		if (!kept && succeeded)
			throw new IOException("The runner made no results copy of the requested session");
		if (status.equals("refused"))
		{
			if (SessionRequestAccess.isRequestLimit(reason))
				throw new LaunchRefusedException(SessionRequestAccess.refusalMessage(command, reason));
			throw new LaunchRefusedException(reason);
		}
		if (retained.isPresent() && status.equals(SessionRequestBroker.UNRESUMABLE))
			throw new RetainedTrialUnresumableException(reason);
		if (!succeeded)
			throw new IOException("The requested session ended with status " + status + ": " + reason);
		if (progress.failure().isPresent())
		{
			throw new IOException("The progress of the results copy could not be written: " +
				progress.failure().get().getMessage(), progress.failure().get());
		}
	}

	/**
	 * Serves one session using the caller's request identifier, so a caller that durably records the identifier before
	 * publication can recover the request after interruption.
	 *
	 * @param route       the runner that serves the request
	 * @param requestId   the caller-allocated identifier of this request
	 * @param command     names the command in a refusal
	 * @param harness     the harness of the session
	 * @param ownArtifact the CAT artifact that the command runs from
	 * @param arguments   the runner's options, which name {@code --results}
	 * @param input       the {@code turn}, {@code interrupt} and {@code complete} records, one per line
	 * @param output      receives the session's records, one per line, and the progress of a copy that takes long
	 * @param requests    the directory into which the command writes its request
	 * @param pause       paces checks for the session's progress
	 * @throws NullPointerException if any argument is null
	 * @throws IOException          if the session did not complete or its files cannot be read or written
	 */
	public static void serve(Route route, UUID requestId, String command, String harness, Path ownArtifact,
		List<String> arguments, Reader input, Writer output, Path requests, Pause pause) throws IOException
	{
		serve(route, requestId, command, harness, ownArtifact, arguments, input, output, requests, pause,
			InstantSource.system(), ResultsCopy.Mover.rename());
	}

	/**
	 * Serves one session as {@link #serve(Route, UUID, String, String, Path, List, Reader, Writer, Path, Pause)} does,
	 * moving the session's results out of the response with a mover and timing a copy that replaces a move by a clock.
	 *
	 * @param route       the runner that serves the request
	 * @param requestId   the caller-allocated identifier of this request
	 * @param command     names the command in a refusal
	 * @param harness     the harness of the session
	 * @param ownArtifact the CAT artifact that the command runs from
	 * @param arguments   the runner's options, which name {@code --results}
	 * @param input       the {@code turn}, {@code interrupt} and {@code complete} records, one per line
	 * @param output      receives the session's records, one per line, and the progress of a copy that takes long
	 * @param requests    the directory into which the command writes its request
	 * @param pause       paces checks for the session's progress
	 * @param clock       times a copy of the session's results and how long its response stays unreadable
	 * @param mover       renames the files and directories of the session's results into the launch's results folder
	 * @throws NullPointerException if any argument is null
	 * @throws IOException          if the session did not complete or its files cannot be read or written
	 */
	public static void serve(Route route, UUID requestId, String command, String harness, Path ownArtifact,
		List<String> arguments, Reader input, Writer output, Path requests, Pause pause, InstantSource clock,
		ResultsCopy.Mover mover) throws IOException
	{
		serveInternal(route, requestId, command, harness, ownArtifact, arguments, input, output, requests, pause,
			clock, mover, Optional.empty(), false);
	}

	/**
	 * Serves one session whose turns are all known before it starts, as
	 * {@link #serve(Route, UUID, String, String, Path, List, Reader, Writer, Path, Pause)} does, except that the request
	 * carries the turns, so that the runner gives them to the session as soon as it starts it, instead of in the scans
	 * that follow. Such a session cannot be interrupted between its turns: a requester that ends, or whose thread is
	 * interrupted, stops it.
	 *
	 * @param route       the runner that serves the request
	 * @param requestId   the caller-allocated identifier of this request
	 * @param command     names the command in a refusal
	 * @param harness     the harness of the session
	 * @param ownArtifact the CAT artifact that the command runs from
	 * @param arguments   the runner's options, which name {@code --results}
	 * @param input       the {@code turn} records, one per line, followed by {@code complete}
	 * @param output      receives the session's records, one per line, and the progress of a copy that takes long
	 * @param requests    the directory into which the command writes its request
	 * @param pause       paces checks for the session's progress
	 * @throws NullPointerException if any argument is null
	 * @throws IOException          if the records hold another type, do not end with {@code complete}, or hold a prompt
	 *                              that is too large to send with the request, or if the session did not complete or
	 *                              its files cannot be read or written
	 */
	public static void serveAtOnce(Route route, UUID requestId, String command, String harness, Path ownArtifact,
		List<String> arguments, Reader input, Writer output, Path requests, Pause pause) throws IOException
	{
		serveInternal(route, requestId, command, harness, ownArtifact, arguments, input, output, requests, pause,
			InstantSource.system(), ResultsCopy.Mover.rename(), Optional.empty(), true);
	}

	/**
	 * Returns the records that follow a request.
	 *
	 * @param input  the records
	 * @param atOnce {@code true} if the request carries its records
	 * @return the records, or {@code null} if the request carries them
	 */
	private static TurnFeed streamedRecords(Reader input, boolean atOnce)
	{
		if (atOnce)
			return null;
		return new TurnFeed(input);
	}

	/**
	 * Asks the broker to resume the exact retained trial checkpoint using a new publication identifier.
	 *
	 * @param route the runner that serves the request
	 * @param claim the retained trial prefix observed by the caller
	 * @param command names the command in a refusal
	 * @param harness the harness of the session
	 * @param ownArtifact the CAT artifact that the command runs from
	 * @param project the original project that the resumed caller's results copy names
	 * @param arguments the runner's options, including the matching resume ID and results directory
	 * @param input the streamed records
	 * @param output receives the session's records
	 * @param requests the request directory
	 * @param pause paces progress checks
	 * @throws NullPointerException if any argument is null
	 * @throws IOException if forwarding fails
	 */
	public static void serveRetainedTrial(Route route, RetainedTrialClaim claim, String command, String harness,
		Path ownArtifact, Path project, List<String> arguments, Reader input, Writer output, Path requests, Pause pause)
		throws IOException
	{
		requireThat(claim, "claim").isNotNull();
		requireThat(project, "project").isNotNull();
		serveInternal(route, UUID.randomUUID(), command, harness, ownArtifact, arguments, input, output, requests,
			pause, InstantSource.system(), ResultsCopy.Mover.rename(), Optional.of(new RetainedLaunch(claim, project)),
			false);
	}

	/**
	 * The information that a guarded resume must carry besides its options.
	 *
	 * @param claim the prefix to claim
	 * @param project the project that the results copy names
	 */
	private record RetainedLaunch(RetainedTrialClaim claim, Path project)
	{
	}

	/**
	 * Reads a launch's options.
	 *
	 * @param json    the manifest mapper
	 * @param route   the runner that serves the launch's request
	 * @param harness the harness of the runner launcher
	 * @param args    the launch's options
	 * @return the launch
	 * @throws IllegalArgumentException if an option is unknown, incomplete, repeated or, inside a nested session,
	 *                                  chosen by the parent runner, if {@code --input} and {@code --conversation} are
	 *                                  both given, if {@code --receipt} is given with {@code --output /dev/null}, or if
	 *                                  the launch names no {@code --model} or no {@code --effort}
	 * @throws IOException              if the file of {@code --extra-permissions} cannot be read
	 */
	private static Launch parse(JsonMapper json, Route route, String harness, String[] args) throws IOException
	{
		Path project = Path.of("").toAbsolutePath();
		ObjectNode request = json.createObjectNode().put("format_version", RequestArchive.VERSION).
			put("harness", harness);
		request.putArray("prompts");
		request.putArray("plugins");
		List<TrialPluginInput> plugins = new ArrayList<>();
		Path records = null;
		Path conversation = null;
		Path transcript = null;
		Path receipt = null;
		Path resultsFolder = null;
		Path artifact = null;
		Set<String> scalars = new HashSet<>();
		int pluginIdValue = -1;
		for (int index = 0; index < args.length; ++index)
		{
			String option = args[index];
			if (PARENT_OPTIONS.containsKey(option) && route == Route.RUN)
			{
				throw new InvalidArgumentsException("Inside a nested session, the parent runner chooses " + option +
					" for the sessions it starts");
			}
			if (!REPEATABLE_OPTIONS.contains(option) && !scalars.add(option))
				throw new InvalidArgumentsException("Repeated option: " + option);
			if (PARENT_OPTIONS.containsKey(option))
			{
				if (index + 1 == args.length)
					throw new InvalidArgumentsException("Missing value for " + option);
				index += 1;
				String field = PARENT_OPTIONS.get(option);
				switch (option)
				{
					case "--agent" -> request.put(field, args[index]);
					case AuthenticationOptions.HOME_OPTION ->
						request.put(field, AuthenticationOptions.parseHome(args[index]).toString());
					case RunnerArguments.HARNESS_HOME_OPTION ->
					{
						if (!Path.of(args[index]).isAbsolute())
						{
							throw new InvalidArgumentsException(option + " must name an absolute folder, but it names " +
								args[index] + ". Name the harness home by its absolute path.");
						}
						request.put(field, args[index]);
					}
					default -> request.put(field, count(option, args[index]));
				}
				continue;
			}
			switch (option)
			{
				case RunnerArguments.HELD_OUT_OPTION ->
				{
					request.put("held_out", true);
					continue;
				}
				case RunnerArguments.OPTIMIZER_SESSION_OPTION ->
				{
					request.put(RequestArchive.OPTIMIZER_SESSION, true);
					continue;
				}
				case "--install-cat" ->
				{
					request.put("install_cat", true);
					continue;
				}
				case RunnerArguments.READ_ONLY_LINKS_OPTION ->
				{
					// The broker holds every link's target read-only for a requested session, so the request carries no field
					continue;
				}
				case RunnerArguments.SKIP_GITIGNORED_OPTION ->
				{
					request.put(RequestArchive.SKIP_GITIGNORED, true);
					continue;
				}
				case "--session-transcripts" ->
				{
					request.put("session_transcripts", true);
					continue;
				}
				default ->
				{
				}
			}
			if (!VALUE_OPTIONS.contains(option))
				throw new InvalidArgumentsException("Unsupported option: " + option);
			if (index + 1 == args.length)
				throw new InvalidArgumentsException("Missing value for " + option);
			index += 1;
			String value = args[index];
			switch (option)
			{
				// The parent runner chooses the artifact; a served session may send it as a plugin
				case "--artifact" -> artifact = Path.of(value).toAbsolutePath();
				// The parent runner chooses the results folder; a served session's results copy is copied below it
				case "--results" -> resultsFolder = Path.of(value).toAbsolutePath();
				case "--project" -> project = Path.of(value).toAbsolutePath();
				case "--plugin" ->
				{
					plugins.add(new TrialPluginInput(Path.of(value).toAbsolutePath(), Optional.empty()));
					pluginIdValue = index + 2;
				}
				case TrialPluginInput.ID_OPTION ->
				{
					if (index != pluginIdValue)
						throw new InvalidArgumentsException(TrialPluginInput.ID_OPTION + " must follow --plugin");
					TrialPluginInput.bindLast(plugins, value);
				}
				case "--model", "--effort" -> request.put(option.substring(2), value);
				case "--input" -> records = Path.of(value);
				case Conversation.OPTION -> conversation = Path.of(value).toAbsolutePath();
				case "--output" -> transcript = Path.of(value);
				case "--receipt" -> receipt = Path.of(value);
				// The requested session's denials keep their two kinds apart, so that a path that the launch denies is a launch
				// denial of the requested session too
				case "--deny-read" -> request.withArray("deny_read").add(Path.of(value).toAbsolutePath().toString());
				case RunnerArguments.CAT_DENY_READ_OPTION ->
					request.withArray("cat_deny_read").add(Path.of(value).toAbsolutePath().toString());
				case "--read-only-evidence" ->
					request.withArray("read_only_evidence").add(Path.of(value).toAbsolutePath().toString());
				case "--workspace" -> request.put("workspace", Path.of(value).toAbsolutePath().toString());
				case RunnerArguments.RESULT_PROJECT_LINKS_OPTION -> request.put(ResultProjectLinks.FIELD, value);
				case RunnerArguments.STUB_DIRECTORY_OPTION ->
				{
					String problem = StubDirectory.problem(value);
					if (problem != null)
					{
						throw new InvalidArgumentsException(option + " must name a directory of the workspace by a " +
							"relative path, but " + problem + ": " + value);
					}
					request.put(RequestArchive.STUB_DIRECTORY, value);
				}
				case "--instruction-files" -> request.put("instruction_files", value);
				case "--session-role" -> request.put("session_role", value);
				case "--tool-output-token-limit" -> request.put("tool_output_token_limit", tokenLimit(value));
				case RunnerArguments.RESUME_OPTION ->
				{
					if (!NestedSessionManager.HARNESS_SESSION_ID.matcher(value).matches())
					{
						throw new InvalidArgumentsException(RunnerArguments.RESUME_OPTION + " needs the ID of a harness " +
							"session: " + value);
					}
					request.put(RequestArchive.RESUME, value);
				}
				case RunnerArguments.ANSWER_SCHEMA_OPTION -> request.set(RequestArchive.ANSWER_SCHEMA,
					json.readTree(HarnessRunnerOptions.readAnswerSchema(json, Path.of(value))));
				case ExtraPermissions.OPTION ->
				{
					ExtraPermissions extra = HarnessRunnerOptions.readExtraPermissions(json, Path.of(value));
					if (!extra.isEmpty())
						request.set(RequestArchive.EXTRA_PERMISSIONS, extra.toDocument(json));
				}
				default -> throw new InvalidArgumentsException("Unsupported option: " + option);
			}
		}
		if (conversation != null && records != null)
			throw new InvalidArgumentsException(Conversation.OPTION + " and --input cannot be used together");
		OutputTranscript.requireKeptForReceipt(transcript, receipt);
		if (request.has(RequestArchive.RESUME))
		{
			List<String> fixed = NestedSessionLaunch.fixedArguments(args);
			if (!fixed.isEmpty())
				throw fixedAtStart(fixed.getFirst());
		}
		if (request.has(RequestArchive.STUB_DIRECTORY) && !request.has("workspace"))
		{
			throw new InvalidArgumentsException(RunnerArguments.STUB_DIRECTORY_OPTION + " names a directory of the " +
				"--workspace copy, so the launch must name --workspace");
		}
		HarnessRunnerOptions.requireProfile(harness, request.path("model").asString(""),
			request.path("effort").asString(""));
		for (TrialPluginInput plugin : plugins)
			request.withArray("plugins").add(plugin.path().toString());
		TrialPluginInput.writeProvenance(plugins, request);
		// A launch that resumes a session continues in the project that the session's nested session copied at its start
		if (!request.has(RequestArchive.RESUME))
			request.put("project", project.toString());
		return new Launch(request, project, records, conversation, transcript, receipt, resultsFolder, artifact);
	}

	/**
	 * Returns the refusal of a launch that resumes a session and names an option that the session's nested session fixed
	 * at its start.
	 *
	 * @param option the option
	 * @return the refusal
	 */
	private static InvalidArgumentsException fixedAtStart(String option)
	{
		return new InvalidArgumentsException(RunnerArguments.RESUME_OPTION + " continues a nested session that fixed " +
			option + " at its start, so a launch that resumes a session cannot name it");
	}

	/**
	 * Returns whether two paths name the same file or directory.
	 *
	 * @param first  a path
	 * @param second another path
	 * @return {@code true} if both exist and are the same file, or if neither exists and both are the same path
	 * @throws IOException if the files cannot be compared
	 */
	private static boolean isSame(Path first, Path second) throws IOException
	{
		if (Files.exists(first) && Files.exists(second))
			return Files.isSameFile(first, second);
		return first.toAbsolutePath().normalize().equals(second.toAbsolutePath().normalize());
	}

	/**
	 * Reads the value of a limit that a launch outside a nested session names.
	 *
	 * @param option the option
	 * @param value  the option's value
	 * @return the limit
	 * @throws IllegalArgumentException if the value is not a whole number
	 */
	private static int count(String option, String value)
	{
		try
		{
			int count = Integer.parseInt(value);
			if (count >= 0)
				return count;
		}
		catch (NumberFormatException _)
		{
			// Refused below
		}
		throw new InvalidArgumentsException(option + " must be a whole number: " + value);
	}

	/**
	 * Reads the value of {@code --tool-output-token-limit}.
	 *
	 * @param value the option's value
	 * @return the limit
	 * @throws IllegalArgumentException if the value is not a positive whole number
	 */
	private static int tokenLimit(String value)
	{
		try
		{
			int limit = Integer.parseInt(value);
			if (limit > 0)
				return limit;
		}
		catch (NumberFormatException _)
		{
			// Refused below
		}
		throw new InvalidArgumentsException("--tool-output-token-limit must be a positive whole number: " + value);
	}

	/**
	 * A launch's options.
	 *
	 * @param request       the request's manifest, naming the files and directories that the launch names
	 * @param project       the project that the launch names, or the working directory if it names none; the request
	 *                      names it too until it is packed, which names the project's place in the request instead
	 * @param records       the file of {@code --input}, or null
	 * @param conversation  the folder of {@code --conversation}, or null
	 * @param transcript    the file of {@code --output}, or null
	 * @param receipt       the file of {@code --receipt}, or null
	 * @param resultsFolder the folder of {@code --results}, or null
	 * @param artifact      the folder of {@code --artifact}, or null
	 */
	private record Launch(ObjectNode request, Path project, Path records, Path conversation, Path transcript,
		Path receipt, Path resultsFolder, Path artifact)
	{
	}

	/**
	 * Returns the directory in which the nested session's runner answers a request.
	 *
	 * @param requests the nested session's requests directory
	 * @param id       the request identifier
	 * @return the directory
	 */
	private static Path responses(Path requests, String id)
	{
		return SessionRequestAccess.responsesDirectory(requests).resolve(id);
	}

	/**
	 * Returns the location where the broker offers the read-only evidence at a position in the request's evidence list.
	 *
	 * @param requests the request directory the launch uses
	 * @param requestId the launch identifier
	 * @param index the position in its evidence list
	 * @return the path in the child session for that evidence
	 */
	public static Path offeredEvidence(Path requests, UUID requestId, int index)
	{
		requireThat(requests, "requests").isNotNull();
		requireThat(requestId, "requestId").isNotNull();
		requireThat(index, "index").isNotNegative();
		return responses(requests, requestId.toString()).resolve(SessionRequestBroker.INPUTS).
			resolve(RequestArchive.evidenceEntry(index));
	}

	/**
	 * Publishes a request whose records come from a conversation and follows it: sends each of the conversation's
	 * messages as the request's next record and copies the requested session's records to the conversation and to the
	 * transcript, until the parent runner publishes its response. The sender's lock is held from before the request
	 * appears until this method returns, however it returns, so the parent runner stops a session whose requester
	 * ended. The conversation's last line names the response's status, or {@code failed} when the request cannot be
	 * followed to its response, and follows {@code afterResponse}, so that what that action leaves behind is in place
	 * when the asking session reads it, and what that action writes as records reaches the conversation before it.
	 *
	 * @param json          the manifest mapper
	 * @param request       the request's manifest, without its records
	 * @param requests      the nested session's requests directory
	 * @param id            the request identifier
	 * @param server        tells whether the runner that serves the request can still answer it
	 * @param folder        the conversation's folder
	 * @param nullDevice    the null device, which a sandbox mounts over each file that the session may not read
	 * @param limits        the bounds that the request's archive must stay within
	 * @param clock         measures how long the response stays unreadable
	 * @param pause         paces checks for progress
	 * @param output        receives the transcript when {@code transcript} is null
	 * @param transcript    the file that receives the transcript, in place of a regular file that lies there, the null
	 *                      device, or null
	 * @param afterResponse acts on the response before the conversation's last line is written
	 * @return the response
	 * @throws IllegalArgumentException if {@code folder} is not a new or empty folder
	 * @throws IOException              if the request cannot be published, a record cannot be sent, the wait fails, the
	 *                                  transcript's file cannot be written, {@code server} reports an end before the
	 *                                  response is published, or {@code afterResponse} fails
	 */
	static JsonNode converse(JsonMapper json, ObjectNode request, Path requests, String id, ServerCheck server,
		Path folder, Path nullDevice, RequestLimits limits, InstantSource clock, Pause pause, OutputStream output,
		Path transcript, ResponseAction afterResponse) throws IOException
	{
		try (Conversation messages = Conversation.open(folder);
		     StreamedRequest.Sender sender = new StreamedRequest.Sender(requests.toAbsolutePath(), id))
		{
			// However the request ends, the asking session learns that no further turn_end comes
			String status = "failed";
			try
			{
				request.put(StreamedRequest.INPUT_FIELD, StreamedRequest.CONVERSATION);
				RequestArchive.pack(json, requests.toAbsolutePath().resolve(id + RequestArchive.EXTENSION), request,
					List.of(), nullDevice, limits);
				Pause sending = () ->
				{
					for (Optional<String> next = messages.poll(); next.isPresent(); next = messages.poll())
						sender.send(next.get());
					pause.pause();
				};
				AtomicReference<String> responseStatus = new AtomicReference<>(status);
				try
				{
					return awaitTranscript(json, requests, id, server, clock, sending, output, transcript,
						messages::childOutput, (response, records) ->
						{
							responseStatus.set(response.path("status").asString(responseStatus.get()));
							afterResponse.accept(response, records);
						});
				}
				finally
				{
					status = responseStatus.get();
				}
			}
			finally
			{
				messages.end(status);
			}
		}
	}

	/**
	 * An action on a request's response.
	 */
	@FunctionalInterface
	interface ResponseAction
	{
		/**
		 * Acts on the response.
		 *
		 * @param response the response
		 * @param records  receives the records that the action writes, one per line, where the session's transcript goes
		 * @throws IOException if the action fails
		 */
		void accept(JsonNode response, OutputStream records) throws IOException;
	}

	/**
	 * Copies the requested session's transcript to {@code --output}, or to {@code output}, until the parent runner
	 * publishes its response, then follows {@code afterResponse} while the transcript's stream is still open. A regular
	 * file at {@code --output} is removed, and the transcript goes into a new file there. The null device receives the
	 * transcript and stays.
	 *
	 * @param json          the response mapper
	 * @param requests      the directory into which the request is written
	 * @param id            the request identifier
	 * @param server        tells whether the runner that serves the request can still answer it
	 * @param clock         measures how long the response stays unreadable
	 * @param pause         paces checks for progress
	 * @param output        receives the transcript when {@code transcript} is null
	 * @param transcript    the file that {@code --output} names, or null
	 * @param wrap          wraps the transcript's stream, so that a conversation also receives the records
	 * @param afterResponse acts on the response, writing its records after the transcript's
	 * @return the response
	 * @throws IOException if {@code transcript} names a link, a folder or another entry that is neither a regular file
	 *                     nor the null device, the transcript or response cannot be read, the transcript or output cannot
	 *                     be written, the runner ends before it publishes the response, or {@code afterResponse} fails
	 */
	private static JsonNode awaitTranscript(JsonMapper json, Path requests, String id, ServerCheck server,
		InstantSource clock, Pause pause, OutputStream output, Path transcript,
		Function<OutputStream, OutputStream> wrap, ResponseAction afterResponse) throws IOException
	{
		if (transcript == null)
			return awaitAndAct(json, requests, id, server, clock, pause, wrap.apply(output), afterResponse);
		Path parent = transcript.toAbsolutePath().getParent();
		Files.createDirectories(parent);
		try (OutputStream file = OutputTranscript.open(transcript))
		{
			return awaitAndAct(json, requests, id, server, clock, pause, wrap.apply(file), afterResponse);
		}
	}

	/**
	 * Copies the requested session's transcript until the parent runner publishes its response, then acts on the
	 * response.
	 *
	 * @param json          the response mapper
	 * @param requests      the directory into which the request is written
	 * @param id            the request identifier
	 * @param server        tells whether the runner that serves the request can still answer it
	 * @param clock         measures how long the response stays unreadable
	 * @param pause         paces checks for progress
	 * @param records       receives the transcript, then the records of {@code afterResponse}
	 * @param afterResponse acts on the response
	 * @return the response
	 * @throws IOException if the transcript or response cannot be read, the output cannot be written, the runner ends
	 *                     before it publishes the response, or {@code afterResponse} fails
	 */
	private static JsonNode awaitAndAct(JsonMapper json, Path requests, String id, ServerCheck server,
		InstantSource clock, Pause pause, OutputStream records, ResponseAction afterResponse) throws IOException
	{
		JsonNode response = await(json, requests, id, server, clock, pause, records);
		afterResponse.accept(response, records);
		return response;
	}

	/**
	 * Reads the prompts of a launch's records.
	 *
	 * @param json    the record mapper
	 * @param records the {@code turn} records followed by {@code complete}
	 * @return the prompts in order
	 * @throws IOException if a record is malformed or of another type, no turn precedes {@code complete}, or the
	 *                     records end without it
	 */
	private static List<String> prompts(JsonMapper json, Reader records) throws IOException
	{
		List<String> prompts = new ArrayList<>();
		BufferedReader lines = new BufferedReader(records);
		for (String line = lines.readLine(); line != null; line = lines.readLine())
		{
			if (line.isBlank())
				continue;
			JsonNode record;
			try
			{
				record = json.readTree(line);
			}
			catch (JacksonException e)
			{
				throw new IOException("Malformed record: " + line, e);
			}
			String type = record.path("type").asString();
			if (type.equals("complete"))
			{
				if (prompts.isEmpty())
					throw new IOException("A launch needs a turn record before complete");
				return prompts;
			}
			if (!type.equals("turn") || !record.path("prompt").isString())
			{
				throw new IOException("Inside a nested session, a launch accepts only turn records with a prompt, followed " +
					"by complete: " + line);
			}
			prompts.add(record.path("prompt").asString());
		}
		throw new IOException("The records ended without a complete record");
	}

	/**
	 * Copies the requested session's transcript as it grows, until the parent runner publishes its response.
	 *
	 * @param json      the response mapper
	 * @param requests  the directory into which the request is written
	 * @param id        the request identifier
	 * @param server    tells whether the runner that serves the request can still answer it
	 * @param clock     measures how long the response stays unreadable
	 * @param pause     paces checks for progress
	 * @param output    receives the transcript
	 * @return the response
	 * @throws IOException if the transcript cannot be read, the response stays unreadable for
	 *                     {@link #UNREADABLE_RESPONSE_WAIT}, the runner ends before it publishes the response, or the
	 *                     output cannot be written
	 */
	private static JsonNode await(JsonMapper json, Path requests, String id, ServerCheck server, InstantSource clock,
		Pause pause, OutputStream output) throws IOException
	{
		Path directory = responses(requests, id);
		Path transcript = directory.resolve("transcript.jsonl");
		Path response = directory.resolve("response.json");
		long copied = 0;
		Instant unreadableSince = null;
		while (true)
		{
			// Asked before the response is looked for: a runner that has ended publishes nothing more, so a response that
			// is missing now stays missing, and one that the runner published before it ended is found
			boolean served = server.isServed();
			// The parent publishes the response after the session's last record, so a final copy after it appears
			// returns the whole transcript.
			boolean ended = Files.isRegularFile(response);
			if (Files.isRegularFile(transcript))
			{
				try (InputStream bytes = Files.newInputStream(transcript))
				{
					bytes.skipNBytes(copied);
					copied += bytes.transferTo(output);
				}
				output.flush();
			}
			if (ended)
			{
				try
				{
					return json.readTree(response.toFile());
				}
				catch (JacksonException e)
				{
					// Right after the parent moves the response into place, Windows can refuse to open it while another
					// process, such as an indexer or antivirus, still holds it, and some file systems can briefly show
					// an incomplete document. Both end by themselves, so the read is retried, but a response that stays
					// unreadable for a minute is reported instead of waited for. The minute is measured rather than
					// counted in checks, because a pause that does not wait would otherwise spend it in moments.
					Instant now = clock.instant();
					if (unreadableSince == null)
						unreadableSince = now;
					else if (!now.isBefore(unreadableSince.plus(UNREADABLE_RESPONSE_WAIT)))
						throw e;
				}
			}
			else if (!served)
				throw serverEnded(requests, id);
			pause.pause();
		}
	}

	/**
	 * Withdraws a request that its ended request server has not answered, and returns the failure to report. A request
	 * that the server had not taken would otherwise be run by the next server, although its requester has failed.
	 *
	 * @param requests the directory into which the request was written
	 * @param id       the request identifier
	 * @return the failure
	 * @throws IOException if the request cannot be removed
	 */
	static IOException serverEnded(Path requests, String id) throws IOException
	{
		Files.deleteIfExists(requests.toAbsolutePath().resolve(id + RequestArchive.EXTENSION));
		return new IOException(SERVER_ENDED + " Start it again in the background, as a command of its own, then " +
			"launch again.");
	}

	/**
	 * Copies the requested session's records, one per line, to a served command's output, creating the
	 * {@code artifacts} directory of the session's nested session below the command's results folder once the session
	 * reports its start, and replacing its project, initial project and native transcript copies with the session's,
	 * which the runner copied, before the command reads each record that reports the end of a completed turn.
	 * <p>
	 * <b>Thread Safety:</b> This class is not thread-safe.
	 */
	private static final class RecordCopy extends OutputStream
	{
		/**
		 * The record mapper.
		 */
		private final JsonMapper json;
		/**
		 * Receives the records.
		 */
		private final Writer output;
		/**
		 * The folder of the command's results copies of the session's harness.
		 */
		private final Path harnessResults;
		/**
		 * The runner's copy of the session's project, initial project and native transcripts as of its last completed turn.
		 */
		private final Path turnCopy;
		/**
		 * The checkpoint claimed by a guarded resume, or empty for an ordinary launch.
		 */
		private final Optional<RetainedTrialClaim> claim;
		/**
		 * The bytes of a record whose line terminator has not arrived.
		 */
		private final ByteArrayOutputStream partial = new ByteArrayOutputStream();
		/**
		 * The native session identifier, supplied by a guarded claim or reported by the runner.
		 */
		private String sessionId = "";
		/**
		 * Indicates whether the nested session holds a copy of turn evidence.
		 */
		private boolean turnCopied;

		/**
		 * Creates a copy.
		 *
		 * @param json           the record mapper
		 * @param output         receives the records
		 * @param harnessResults the folder of the command's results copies of the session's harness
		 * @param turnCopy       the runner's copy of the session's project, initial project and native transcripts as
		 *                       of the end of its last completed turn, which exists once a turn has completed
		 * @param claim          the checkpoint that the broker must deliver before the resumed runner starts
		 */
		RecordCopy(JsonMapper json, Writer output, Path harnessResults, Path turnCopy,
			Optional<RetainedTrialClaim> claim)
		{
			this.json = json;
			this.output = output;
			this.harnessResults = harnessResults;
			this.turnCopy = turnCopy;
			this.claim = claim;
		}

		/**
		 * Removes the turn evidence that copies of turns left in the session's nested session.
		 *
		 * @throws IOException if they cannot be removed
		 */
		void deleteTurnCopies() throws IOException
		{
			if (turnCopied)
				ResultsCopy.deleteTurnCopies(harnessResults.resolve(sessionId));
			turnCopied = false;
		}

		/**
		 * Indicates whether a text can name the directory of a session's results.
		 *
		 * @param sessionId the text
		 * @return {@code true} if it is a session identifier, which names no other directory
		 */
		static boolean isSessionId(String sessionId)
		{
			return sessionId.matches("[A-Za-z0-9._-]+") && !sessionId.startsWith(".");
		}

		@Override
		public void write(int value) throws IOException
		{
			if (value != '\n')
			{
				partial.write(value);
				return;
			}
			String line = partial.toString(StandardCharsets.UTF_8);
			partial.reset();
			if (line.contains("\"session_id\"") || line.contains("\"turn_completed\"") ||
				claim.isPresent() && line.contains("\"started\""))
			{
				try
				{
					JsonNode record = json.readTree(line);
					String type = record.path("type").asString("");
					String id = record.path("session_id").asString("");
					if (claim.isPresent() && type.equals("started"))
					{
						if (!sessionId.isEmpty() || !record.path("resumed").asBoolean(false))
							throw new IOException("The runner did not identify a guarded trial resume");
						// The broker checked this binding before starting the runner. Claude reports its native ID
						// only after it receives a turn, so replay the prefix before forwarding the ready signal.
						sessionId = claim.get().identity().session().orElseThrow().sessionId();
						if (!isSessionId(sessionId))
							throw new IOException("The guarded trial ID cannot name the session's results");
						prepareResults();
						replayPrefix(claim.get());
					}
					else if (type.equals("session_id") && claim.isPresent())
					{
						if (!id.equals(sessionId))
							throw new IOException("The resumed runner reported a different trial session");
						return;
					}
					else if (type.equals("session_id") && sessionId.isEmpty() && isSessionId(id))
					{
						sessionId = id;
						prepareResults();
					}
					else if (type.equals("turn_completed") && !sessionId.isEmpty() && Files.isDirectory(turnCopy))
					{
						ResultsCopy.copyTurn(turnCopy, harnessResults.resolve(sessionId));
						turnCopied = true;
					}
				}
				catch (JacksonException _)
				{
					// The command reports the malformed record when it reads it
				}
			}
			output.write(line);
			output.write('\n');
		}

		/**
		 * Creates the directory for the session's live results.
		 *
		 * @throws IOException if the directory cannot be created
		 */
		private void prepareResults() throws IOException
		{
			Files.createDirectories(harnessResults.resolve(sessionId).resolve("artifacts"));
		}

		/**
		 * Supplies the retained project's evidence and prior turns before the driver can send a new turn.
		 *
		 * @param retained the checkpoint guarded by the broker
		 * @throws IOException if the runner's identity or any evidence differs from the claimed prefix
		 */
		private void replayPrefix(RetainedTrialClaim retained) throws IOException
		{
			RetainedTrialPrefix prefix = RetainedTrialPrefix.open(turnCopy.getParent(), retained.completedTurns());
			if (prefix.completedTurns() > 0)
			{
				ResultsCopy.copyTurn(prefix.directory(), harnessResults.resolve(sessionId));
				turnCopied = true;
			}
			prefix.replay(json, sessionId, output);
		}

		@Override
		public void flush() throws IOException
		{
			output.flush();
		}
	}

	/**
	 * Prevents construction.
	 */
	private SessionRequestForwarder()
	{
	}
}
