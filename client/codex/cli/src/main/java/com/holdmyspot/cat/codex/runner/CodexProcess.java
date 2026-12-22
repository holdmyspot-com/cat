package com.holdmyspot.cat.codex.runner;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.common.FileReplacer;
import com.holdmyspot.cat.common.runner.HarnessProcess;
import com.holdmyspot.cat.common.runner.HarnessEventListener;
import com.holdmyspot.cat.common.runner.HarnessProcessResult;
import com.holdmyspot.cat.common.runner.HarnessProcessStarter;
import com.holdmyspot.cat.common.runner.HarnessRunnerScope;
import com.holdmyspot.cat.common.runner.HarnessSessionTranscripts;
import com.holdmyspot.cat.common.runner.HarnessStandardError;
import com.holdmyspot.cat.common.runner.HarnessProcessTermination;
import com.holdmyspot.cat.common.runner.ProcessOutput;

import java.io.BufferedReader;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;

/**
 * Adapts Codex's app-server CLI process to the multi-request {@link HarnessProcess} contract.
 */
public final class CodexProcess implements HarnessProcess
{
	/**
	 * How long to wait for the operating system to report Codex's exit once its output has ended.
	 */
	private static final Duration EXIT_TIMEOUT = Duration.ofSeconds(10);
	/**
	 * How long {@link #close()} waits for Codex to exit by itself after its input is closed, before it terminates the
	 * process tree. It matches the time that a Claude session gets.
	 */
	private static final Duration STOP_GRACE = Duration.ofSeconds(10);
	/**
	 * How long {@link #inspectHooks(Path)} waits for the app-server's answers.
	 */
	static final Duration HOOK_INSPECTION_TIMEOUT = Duration.ofSeconds(15);
	/**
	 * How long a failed hook inspection waits for Codex's standard error to end once Codex has been stopped. A process
	 * that Codex started may keep the stream open after Codex ends.
	 */
	private static final Duration STANDARD_ERROR_WAIT = Duration.ofSeconds(2);
	/**
	 * The longest that closing waits for the output reader to take in the rest of an exited app-server's output.
	 */
	private static final Duration OUTPUT_WAIT = Duration.ofSeconds(5);
	/**
	 * The most lines that a failed hook inspection names among the lines that Codex sent in place of an answer.
	 */
	private static final int MAXIMUM_NAMED_LINES = 20;
	/**
	 * Reads {@link System#nanoTime()} and waits in real time.
	 */
	private static final CodexProcessTimer SYSTEM_TIMER = new CodexProcessTimer()
	{
		@Override
		public long nanoTime()
		{
			return System.nanoTime();
		}

		@Override
		public <E> E poll(BlockingQueue<E> queue, Duration timeout) throws InterruptedException
		{
			return queue.poll(timeout.toNanos(), TimeUnit.NANOSECONDS);
		}
	};
	private final Process process;
	private final HarnessRunnerScope scope;
	private final OutputStreamWriter input;
	/**
	 * Guards writes to {@link #input}. A lock instead of the input's monitor, so that {@link #close()} can stop waiting
	 * for a writer that waits for Codex.
	 */
	private final ReentrantLock inputLock = new ReentrantLock();
	/**
	 * Codex's standard-output lines in arrival order, followed by one {@link OutputLine} that marks the end of the
	 * stream. A turn waits on this queue rather than on the pipe, because interrupting a thread does not end a read of
	 * a pipe, and a caller that stops a turn by interrupting its thread would otherwise wait for Codex forever.
	 */
	private final BlockingQueue<OutputLine> output = new LinkedBlockingQueue<>();
	/**
	 * Codex's standard output, which the output reader thread reads.
	 */
	private final ProcessOutput standardOutput;
	/**
	 * Moves Codex's standard output into {@link #output}.
	 */
	private final Thread outputReader;
	private final HarnessStandardError standardError;
	private final boolean verifyCatHookDelivery;
	/**
	 * Copies the rollouts of the app-server's threads once it exits, or {@code null} if the nested session keeps no
	 * session transcripts. Codex keeps every thread's rollout in the nested session's home either way, so that the nested
	 * session's harness session can continue after its runner ends.
	 */
	private final HarnessSessionTranscripts transcripts;
	/**
	 * How long {@link #close()} waits for Codex to exit after its input is closed before it terminates the process tree.
	 */
	private final Duration stopGrace;
	private final StringBuilder startupEvents = new StringBuilder();
	/**
	 * Whether the app-server handshake has started; guarded by {@link #inputLock}.
	 */
	private boolean protocolStarted;
	/**
	 * The path of the root thread's rollout, or an empty string until Codex answers the {@code thread/start} request.
	 */
	private volatile String rollout = "";
	/**
	 * The next JSON-RPC request identifier; guarded by {@link #inputLock}.
	 */
	private long nextRequestId = 3;
	/**
	 * The root thread's identifier, or {@code null} until Codex answers the {@code thread/start} request; written while
	 * {@link #inputLock} is held.
	 */
	private volatile String threadId;
	private String effort = "";
	/**
	 * The JSON schema that Codex holds each turn's final answer to, or {@code null} if the answers follow no schema.
	 */
	private final String answerSchema;
	/**
	 * Indicates whether a turn has been requested and has not yet ended; guarded by {@link #inputLock}.
	 */
	private boolean turnActive;
	/**
	 * The active turn's identifier, or {@code null} until Codex answers the {@code turn/start} request; guarded by
	 * {@link #inputLock}.
	 */
	private String turnId;
	/**
	 * Indicates whether the caller has prepared a turn that it has not yet sent; guarded by {@link #inputLock}.
	 */
	private boolean turnPrepared;
	/**
	 * Indicates whether the caller asked to interrupt the active turn, or the prepared turn before sending it; guarded
	 * by {@link #inputLock}.
	 */
	private boolean interruptRequested;

	/**
	 * Wraps a started Codex app-server process.
	 *
	 * @param process the started Codex app-server process
	 * @param scope services owned for this app-server lifetime
	 * @param verifyCatHookDelivery whether CAT hook configuration and delegated-hook delivery must be verified
	 * @param transcripts copies the rollouts of the app-server's threads once it exits, or {@code null} if the nested
	 *   session keeps no session transcripts
	 * @throws NullPointerException if {@code process} or {@code scope} are null
	 */
	public CodexProcess(Process process, HarnessRunnerScope scope, boolean verifyCatHookDelivery,
		HarnessSessionTranscripts transcripts)
	{
		this(process, scope, verifyCatHookDelivery, transcripts, null);
	}

	/**
	 * Wraps a started Codex app-server process whose turns hold their final answers to a JSON schema.
	 *
	 * @param process               the started Codex app-server process
	 * @param scope                 services owned for this app-server lifetime
	 * @param verifyCatHookDelivery whether CAT hook configuration and delegated-hook delivery must be verified
	 * @param transcripts           copies the rollouts of the app-server's threads once it exits, or {@code null} if
	 *                              the nested session keeps no session transcripts
	 * @param answerSchema          the JSON schema that each turn's final answer follows, as JSON text, or
	 *                              {@code null} if the answers follow no schema
	 * @throws NullPointerException if {@code process} or {@code scope} are null
	 */
	public CodexProcess(Process process, HarnessRunnerScope scope, boolean verifyCatHookDelivery,
		HarnessSessionTranscripts transcripts, String answerSchema)
	{
		this(process, scope, verifyCatHookDelivery, transcripts, answerSchema, STOP_GRACE);
	}

	/**
	 * Wraps a started Codex app-server process and sets how long closing it waits for Codex.
	 *
	 * @param process               the started Codex app-server process
	 * @param scope                 services owned for this app-server lifetime
	 * @param verifyCatHookDelivery whether CAT hook configuration and delegated-hook delivery must be verified
	 * @param transcripts           copies the rollouts of the app-server's threads once it exits, or {@code null} if
	 *                              the nested session keeps no session transcripts
	 * @param answerSchema          the JSON schema that each turn's final answer follows, as JSON text, or
	 *                              {@code null} if the answers follow no schema
	 * @param stopGrace             how long {@link #close()} waits for Codex to exit after closing its input, before
	 *                              it terminates the process tree
	 * @throws NullPointerException     if {@code process}, {@code scope} or {@code stopGrace} are null
	 * @throws IllegalArgumentException if {@code stopGrace} is negative
	 */
	public CodexProcess(Process process, HarnessRunnerScope scope, boolean verifyCatHookDelivery,
		HarnessSessionTranscripts transcripts, String answerSchema, Duration stopGrace)
	{
		requireThat(process, "process").isNotNull();
		requireThat(scope, "scope").isNotNull();
		requireThat(stopGrace, "stopGrace").isGreaterThanOrEqualTo(Duration.ZERO);
		this.stopGrace = stopGrace;
		this.process = process;
		this.scope = scope;
		this.verifyCatHookDelivery = verifyCatHookDelivery;
		this.transcripts = transcripts;
		this.answerSchema = answerSchema;
		input = new OutputStreamWriter(process.getOutputStream(), UTF_8);
		standardError = new HarnessStandardError(new ProcessOutput(process, process.getErrorStream()));
		// A request has to see Codex close its output while Codex runs on, to fail instead of waiting for more
		standardOutput = ProcessOutput.endingWithPipe(process, process.getInputStream());
		// The output reader thread owns Codex's standard output and closes it when the stream ends.
		outputReader = Thread.ofVirtual().start(() -> readOutput(standardOutput));
	}

	/**
	 * Moves each line of Codex's standard output into {@link #output}. Ends with one end-of-stream entry when Codex
	 * closes its output or exits, or reading fails.
	 *
	 * @param stream Codex's standard output
	 */
	private void readOutput(InputStream stream)
	{
		assert stream != null;
		try (BufferedReader lines = new BufferedReader(new InputStreamReader(stream, UTF_8)))
		{
			String line = lines.readLine();
			while (line != null)
			{
				output.add(new OutputLine(line, null));
				line = lines.readLine();
			}
			output.add(new OutputLine(null, null));
		}
		catch (IOException e)
		{
			output.add(new OutputLine(null, e));
		}
	}

	/**
	 * Locates the rollouts that Codex writes below a Codex home.
	 *
	 * @param codexHome the Codex home, whose {@code sessions} directory holds the rollouts of its threads
	 * @param destination the directory that receives the copies
	 * @return the rollouts' location
	 * @throws NullPointerException if any argument is null
	 */
	public static HarnessSessionTranscripts rollouts(Path codexHome, Path destination)
	{
		requireThat(codexHome, "codexHome").isNotNull();
		return new HarnessSessionTranscripts(codexHome.resolve("sessions"), destination,
			name -> name.startsWith("rollout-") && name.endsWith(".jsonl"));
	}

	/**
	 * Initializes the app-server and creates its one workspace-write thread.
	 *
	 * @param workingDirectory the copied-project directory
	 * @param model the optional model name
	 * @throws IOException if startup fails or no thread ID is returned
	 */
	public void initialize(Path workingDirectory, String model) throws IOException
	{
		initialize(workingDirectory, model, "", "");
	}

	/**
	 * Initializes the app-server and creates its one workspace-write thread with an optional direct agent contract.
	 *
	 * @param workingDirectory the copied-project directory
	 * @param model the optional model name
	 * @param developerInstructions the optional direct developer contract
	 * @param effort the optional reasoning effort
	 * @throws IOException if startup fails or no thread ID is returned
	 */
	public void initialize(Path workingDirectory, String model, String developerInstructions, String effort)
		throws IOException
	{
		initialize(workingDirectory, model, developerInstructions, effort, "");
	}

	/**
	 * Initializes the app server with optional profile-based filesystem authority.
	 *
	 * @param workingDirectory the copied project directory
	 * @param model the optional model name
	 * @param developerInstructions the optional direct agent contract
	 * @param effort the optional reasoning effort
	 * @param permissionProfile the optional named Codex permission profile
	 * @throws IOException if startup fails or no thread ID is returned
	 */
	void initialize(Path workingDirectory, String model, String developerInstructions, String effort,
		String permissionProfile) throws IOException
	{
		initialize(workingDirectory, model, developerInstructions, effort, permissionProfile, null, Map.of());
	}

	/**
	 * Initializes the app-server and continues a thread that an earlier app-server of the nested session started, instead
	 * of starting one.
	 *
	 * @param workingDirectory the copied-project directory
	 * @param threadId         the recorded thread
	 * @param model            the model name, or empty to keep the thread's
	 * @param effort           the reasoning effort, or empty for Codex's default
	 * @throws IOException if startup fails or Codex does not resume the thread
	 */
	public void resume(Path workingDirectory, String threadId, String model, String effort) throws IOException
	{
		requireThat(threadId, "threadId").isNotBlank();
		initialize(workingDirectory, model, "", effort, "", threadId, Map.of());
	}

	/**
	 * Initializes the app server with optional profile-based filesystem authority, and starts the session's thread or
	 * continues a recorded one.
	 *
	 * @param workingDirectory      the copied project directory
	 * @param model                 the optional model name
	 * @param developerInstructions the optional direct agent contract
	 * @param effort                the optional reasoning effort
	 * @param permissionProfile     the optional named Codex permission profile
	 * @param resumedThread         the recorded thread to continue, or {@code null} to start a thread
	 * @param boundHooks            the transferred exact trial hook keys and their full native hashes
	 * @throws IOException if startup fails or no thread ID is returned
	 */
	void initialize(Path workingDirectory, String model, String developerInstructions, String effort,
		String permissionProfile, String resumedThread, Map<String, String> boundHooks) throws IOException
	{
		requireThat(workingDirectory, "workingDirectory").isNotNull();
		requireThat(model, "model").isNotNull();
		requireThat(developerInstructions, "developerInstructions").isNotNull();
		requireThat(effort, "effort").isNotNull();
		this.effort = effort;
		inputLock.lock();
		try
		{
			initializeProtocol(null);
			if (verifyCatHookDelivery || !boundHooks.isEmpty())
			{
				// Codex records accepted approvals in its writable trial home when it lists hooks.
				JsonNode hooks = readHooks(workingDirectory, null);
				if (verifyCatHookDelivery)
					CodexHookDelivery.verifyConfiguredHooks(hooks);
				if (!boundHooks.isEmpty())
				{
					CodexPluginHooks.requireTrusted(CodexPluginHooks.records(hooks.path("result"), workingDirectory),
						boundHooks);
				}
			}
			String thread;
			if (resumedThread == null)
			{
				thread = CodexAppServerProtocol.threadStart(workingDirectory, model, developerInstructions,
					permissionProfile);
			}
			else
			{
				thread = CodexAppServerProtocol.threadResume(workingDirectory, resumedThread, model,
					developerInstructions, permissionProfile);
			}
			threadId = threadId(readResponse(2, thread, null));
		}
		finally
		{
			inputLock.unlock();
		}
	}

	/**
	 * Initializes a fresh app-server and returns its native hook state without starting or resuming a thread, waiting
	 * at most {@link #HOOK_INSPECTION_TIMEOUT} for the app-server's answers.
	 *
	 * @param workingDirectory the absolute project directory to inspect
	 * @return the app-server's unmodified {@code hooks/list} result object
	 * @throws IllegalArgumentException if the working directory is relative
	 * @throws IOException if startup fails, Codex refuses to list hooks or Codex does not answer in time
	 */
	public JsonNode inspectHooks(Path workingDirectory) throws IOException
	{
		return inspectHooks(workingDirectory, HOOK_INSPECTION_TIMEOUT);
	}

	/**
	 * Initializes a fresh app-server and returns its native hook state without starting or resuming a thread. When the
	 * app-server has not answered both the handshake and the hook request by the deadline, this method stops it.
	 *
	 * @param workingDirectory the absolute project directory to inspect
	 * @param deadline how long the handshake and the hook request may take together
	 * @return the app-server's unmodified {@code hooks/list} result object
	 * @throws IllegalArgumentException if the working directory is relative
	 * @throws IOException if startup fails, Codex refuses to list hooks or Codex does not answer in time
	 */
	public JsonNode inspectHooks(Path workingDirectory, Duration deadline) throws IOException
	{
		return inspectHooks(workingDirectory, deadline, SYSTEM_TIMER);
	}

	/**
	 * Initializes a fresh app-server and returns its native hook state without starting or resuming a thread, as
	 * {@link #inspectHooks(Path, Duration)} does, measuring the deadline through a timer. When the app-server has not
	 * answered both the handshake and the hook request by the time that the timer reports the deadline as passed, this
	 * method stops it.
	 *
	 * @param workingDirectory the absolute project directory to inspect
	 * @param deadline         how long the handshake and the hook request may take together
	 * @param timer            measures the deadline, and waits for Codex's output
	 * @return the app-server's unmodified {@code hooks/list} result object
	 * @throws NullPointerException     if any argument is null
	 * @throws IllegalArgumentException if the working directory is relative
	 * @throws IOException              if startup fails, Codex refuses to list hooks or Codex does not answer in time
	 */
	public JsonNode inspectHooks(Path workingDirectory, Duration deadline, CodexProcessTimer timer) throws IOException
	{
		requireThat(workingDirectory, "workingDirectory").isNotNull();
		requireThat(deadline, "deadline").isNotNull();
		requireThat(timer, "timer").isNotNull();
		if (!workingDirectory.isAbsolute())
			throw new IllegalArgumentException("workingDirectory must be absolute");
		Deadline end = new Deadline(timer, timer.nanoTime() + deadline.toNanos());
		inputLock.lock();
		try
		{
			String awaited = "initialize";
			try
			{
				initializeProtocol(end);
				awaited = "hooks/list";
				return readHooks(workingDirectory, end).path("result");
			}
			catch (DeadlineExceeded e)
			{
				try (ProcessOutput _ = standardOutput;
					Closeable _ = standardError::close)
				{
					try
					{
						HarnessProcessTermination.terminateForciblyKeepingOutput(process, "Codex");
					}
					catch (IOException stopFailure)
					{
						// The missed deadline is what failed the inspection, whether or not Codex stopped
						e.addSuppressed(stopFailure);
					}
					throw new IOException(noHookState(deadline, awaited), e);
				}
			}
		}
		finally
		{
			inputLock.unlock();
		}
	}

	/**
	 * Describes an inspection that Codex did not answer by its deadline, with what Codex printed on its standard error
	 * and the lines that it sent in place of the answers, so that the cause can be found without repeating the
	 * inspection. The caller holds {@link #inputLock} and has stopped Codex.
	 *
	 * @param deadline how long Codex had to answer
	 * @param awaited the method of the request whose answer Codex owed
	 * @return the message
	 * @throws IOException if reading Codex's standard error fails or this thread is interrupted
	 */
	private String noHookState(Duration deadline, String awaited) throws IOException
	{
		String error = standardError.await(STANDARD_ERROR_WAIT).strip();
		if (error.isEmpty())
			error = "nothing";
		List<String> sent = unansweredLines();
		String lines;
		if (sent.isEmpty())
			lines = "none";
		else
			lines = String.join(", ", sent);
		return "Codex did not return hook state within the inspection deadline of " + deadline.toMillis() +
			" ms, while waiting for the answer to " + awaited + ". Codex printed on its standard error: " + error +
			". Codex also sent these lines, which are not an answer to a request of this client: " + lines + ".";
	}

	/**
	 * Names the lines that Codex sent while the client waited for its answers and that are not those answers, such as
	 * a request that Codex made of the client or a notification.
	 *
	 * @return each line's method and, if it has one, its request identifier, at most {@link #MAXIMUM_NAMED_LINES} of
	 *   them
	 */
	private List<String> unansweredLines()
	{
		List<String> named = new ArrayList<>();
		List<String> lines = startupEvents.toString().lines().toList();
		for (String line : lines.subList(0, Math.min(lines.size(), MAXIMUM_NAMED_LINES)))
		{
			JsonNode event = parse(line);
			if (event == null)
				continue;
			String name = event.path("method").asString("a line without a method");
			JsonNode id = event.path("id");
			if (id.isMissingNode() || id.isNull())
				named.add(name);
			else
				named.add(name + " (id " + id.asString() + ")");
		}
		if (lines.size() > MAXIMUM_NAMED_LINES)
			named.add("and " + (lines.size() - MAXIMUM_NAMED_LINES) + " more");
		return named;
	}

	/**
	 * Performs the app-server handshake while the caller holds {@link #inputLock}.
	 *
	 * @param deadline when to stop waiting for the app-server's answer, or {@code null} to wait as long as it takes
	 * @throws IOException if the app-server was already initialized or the handshake fails
	 */
	private void initializeProtocol(Deadline deadline) throws IOException
	{
		if (protocolStarted)
			throw new IOException("Codex app-server initialization has already started");
		protocolStarted = true;
		requireResult(readResponse(1, CodexAppServerProtocol.initialize(), deadline), "initialize");
		writeDuringStartup(CodexAppServerProtocol.initialized(), "after its response to request 1");
	}

	/**
	 * Reads the full hook response while the caller holds {@link #inputLock}.
	 *
	 * @param workingDirectory the absolute project directory
	 * @param deadline when to stop waiting for the app-server's answer, or {@code null} to wait as long as it takes
	 * @return the app-server's response
	 * @throws IOException if the request fails or does not return a result
	 */
	private JsonNode readHooks(Path workingDirectory, Deadline deadline) throws IOException
	{
		long requestId = nextRequestId;
		nextRequestId += 1;
		JsonNode response = readResponse(requestId, CodexAppServerProtocol.hooksList(requestId, workingDirectory),
			deadline);
		requireResult(response, "hooks/list");
		return response;
	}

	/**
	 * Validates the object result returned by an app-server request.
	 *
	 * @param response the app-server's response
	 * @param operation the native method name
	 * @throws IOException if the app-server returned an error or omitted the result object
	 */
	private static void requireResult(JsonNode response, String operation) throws IOException
	{
		JsonNode error = response.path("error");
		if (!error.isMissingNode() && !error.isNull())
		{
			String message = error.path("message").asString("unknown error");
			throw new IOException("Codex app-server refused " + operation + ": " + message);
		}
		if (!response.path("result").isObject())
			throw new IOException("Codex app-server returned no result object for " + operation);
	}

	@Override
	public void prepareTurn()
	{
		inputLock.lock();
		try
		{
			turnPrepared = true;
			interruptRequested = false;
		}
		finally
		{
			inputLock.unlock();
		}
	}

	/**
	 * Sends one text turn and reads through its completion notification.
	 *
	 * @param request the non-blank user prompt
	 * @return the captured app-server event stream for the turn
	 * @throws IOException if input or output fails
	 */
	@Override
	public HarnessProcessResult sendTurn(String request) throws IOException
	{
		return sendTurn(request, event ->
		{
		});
	}

	/**
	 * Sends one text turn and reads through the root thread's turn completion.
	 * <p>
	 * The result's assistant messages contain every non-blank {@code agentMessage} item that the root thread completed
	 * during the turn, in completion order. Its assistant response is the last of those messages, or empty when none
	 * were collected.
	 * Messages from child threads are excluded. A turn that ends because the caller interrupted it through
	 * {@link #interrupt()} is a completed turn.
	 * <p>
	 * On the first turn, the listener first receives the lines Codex printed during start-up, such as the
	 * {@code thread/started} notification, in arrival order; later turns do not receive them again. The listener then
	 * receives each line of this turn. The result's event stream holds the same lines.
	 * <p>
	 * When Codex answers the {@code turn/start} request with an error, such as for a prompt longer than its input
	 * limit, the turn fails with Codex's error message.
	 *
	 * @param request the non-blank user prompt
	 * @param listener receives each harness event line
	 * @return the captured app-server event stream for the turn
	 * @throws IOException if input or output fails, the listener fails, or the thread is interrupted while it waits
	 *   for Codex's output
	 */
	@Override
	public HarnessProcessResult sendTurn(String request, HarnessEventListener listener) throws IOException
	{
		requireThat(request, "request").isNotBlank();
		requireThat(listener, "listener").isNotNull();
		long turnRequestId;
		String startup;
		StringBuilder events;
		inputLock.lock();
		try
		{
			if (threadId == null)
				throw new IOException("Codex app-server was not initialized");
			turnRequestId = nextRequestId;
			nextRequestId += 1;
			input.write(CodexAppServerProtocol.turnStart(turnRequestId, threadId, request, effort, answerSchema));
			input.flush();
			turnActive = true;
			turnId = null;
			// An interrupt of the prepared turn is sent once Codex identifies the turn
			interruptRequested = turnPrepared && interruptRequested;
			turnPrepared = false;
			startup = startupEvents.toString();
			events = new StringBuilder(startup);
			startupEvents.setLength(0);
		}
		finally
		{
			inputLock.unlock();
		}
		// The turn reads output without holding the input lock, so interrupt() can write a request while it waits.
		try
		{
			// Lines Codex printed before this turn, such as thread/started, reach the listener ahead of the turn's own lines
			for (String startupLine : startup.lines().toList())
				listener.accept(startupLine);
			List<String> assistantMessages = new ArrayList<>();
			String line = nextLine();
			while (line != null)
			{
				events.append(line).append('\n');
				listener.accept(line);
				JsonNode event = parse(line);
				// Codex sends no turn/completed for a turn that it refused to start
				String refusal = turnStartError(event, turnRequestId);
				if (refusal != null)
				{
					return new HarnessProcessResult(1, events.toString(), "Codex app-server did not start the turn: " +
						refusal);
				}
				identifyTurn(event, turnRequestId);
				String rootMessage = rootAgentMessage(event);
				if (rootMessage != null && !rootMessage.isBlank())
					assistantMessages.add(rootMessage);
				if (turnCompletedFor(line, threadId))
				{
					boolean interrupted;
					inputLock.lock();
					try
					{
						turnActive = false;
						interrupted = interruptRequested;
					}
					finally
					{
						inputLock.unlock();
					}
					HarnessProcessResult result = completedTurn(events.toString(), line, assistantMessages, interrupted);
					if (result.completed() && transcripts != null)
						transcripts.copyCompletedLines(FileReplacer.retrying(scope.waiting()));
					return result;
				}
				line = nextLine();
			}
			String diagnostic = "Codex app-server ended before turn completion";
			// The exit comes first: a Codex that closed its output but runs on can keep its standard error open
			int exitStatus = exitStatus();
			String error = standardError.await();
			if (!error.isBlank())
				diagnostic += ": " + error;
			return new HarnessProcessResult(exitStatus, events.toString(), diagnostic);
		}
		finally
		{
			inputLock.lock();
			try
			{
				turnActive = false;
				turnId = null;
			}
			finally
			{
				inputLock.unlock();
			}
		}
	}

	/**
	 * Returns the next line of Codex's standard output, waiting for it as long as it takes.
	 *
	 * @return the line, or {@code null} if the stream has ended
	 * @throws IOException if reading the stream failed or the thread is interrupted while waiting
	 */
	private String nextLine() throws IOException
	{
		return nextLine(null);
	}

	/**
	 * Returns the next line of Codex's standard output.
	 *
	 * @param deadline when to stop waiting for the line, or {@code null} to wait as long as it takes
	 * @return the line, or {@code null} if the stream has ended
	 * @throws DeadlineExceeded if no line arrived by the deadline
	 * @throws IOException      if reading the stream failed or the thread is interrupted while waiting
	 */
	private String nextLine(Deadline deadline) throws IOException
	{
		OutputLine next;
		try
		{
			if (deadline == null)
				next = output.take();
			else
			{
				next = deadline.poll(output);
				if (next == null)
					throw new DeadlineExceeded();
			}
		}
		catch (InterruptedException e)
		{
			Thread.currentThread().interrupt();
			throw new IOException("Interrupted while waiting for Codex output", e);
		}
		if (next.line() != null)
			return next.line();
		// Keep the end-of-stream entry so a later read also observes that Codex's output has ended.
		output.add(next);
		if (next.failure() != null)
			throw new IOException("Unable to read Codex output", next.failure());
		return null;
	}

	/**
	 * Returns Codex's exit status once its output has ended. Codex closes its output before the operating system
	 * reports that it exited, so the status is not available at once.
	 *
	 * @return the exit status
	 * @throws IOException if Codex does not exit in time or the wait is interrupted
	 */
	private int exitStatus() throws IOException
	{
		try
		{
			if (!process.waitFor(EXIT_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS))
				throw new IOException("Codex closed its output but did not exit within " + EXIT_TIMEOUT.toSeconds() +
					" seconds");
		}
		catch (InterruptedException e)
		{
			Thread.currentThread().interrupt();
			throw new IOException("Interrupted while waiting for Codex to exit", e);
		}
		return process.exitValue();
	}

	/**
	 * Stops the active turn with a {@code turn/interrupt} request. Codex then ends the turn with status
	 * {@code interrupted}, which completes the turn that {@link #sendTurn(String, HarnessEventListener)} is reading.
	 * When Codex has not yet identified the requested turn, the request is sent as soon as it does, and an interrupt of a
	 * prepared turn that has not yet been sent is sent once Codex identifies that turn. Does nothing otherwise when no
	 * turn is in progress, since the turn the caller meant to stop has already ended.
	 *
	 * @throws IOException if the request cannot be written to Codex
	 */
	@Override
	public void interrupt() throws IOException
	{
		inputLock.lock();
		try
		{
			if (interruptRequested)
				return;
			if (!turnActive)
			{
				if (turnPrepared)
					interruptRequested = true;
				return;
			}
			interruptRequested = true;
			if (turnId != null)
				writeInterrupt();
		}
		finally
		{
			inputLock.unlock();
		}
	}

	/**
	 * Writes the {@code turn/interrupt} request for the identified active turn. The caller must hold the
	 * {@link #inputLock} lock.
	 *
	 * @throws IOException if the request cannot be written to Codex
	 */
	private void writeInterrupt() throws IOException
	{
		assert inputLock.isHeldByCurrentThread();
		assert turnId != null;
		input.write(CodexAppServerProtocol.turnInterrupt(nextRequestId, threadId, turnId));
		nextRequestId += 1;
		input.flush();
	}

	/**
	 * Records the active turn's identifier from Codex's answer to the {@code turn/start} request, and sends an
	 * interrupt that the caller requested before Codex identified the turn.
	 *
	 * @param event a harness event, or {@code null} if the line was not JSON
	 * @param turnRequestId the {@code turn/start} request's identifier
	 * @throws IOException if a pending interrupt cannot be written to Codex
	 */
	private void identifyTurn(JsonNode event, long turnRequestId) throws IOException
	{
		if (event == null || event.path("id").asLong(-1) != turnRequestId)
			return;
		JsonNode id = event.path("result").path("turn").path("id");
		if (!id.isString() || id.stringValue().isBlank())
			return;
		inputLock.lock();
		try
		{
			turnId = id.stringValue();
			if (interruptRequested)
				writeInterrupt();
		}
		finally
		{
			inputLock.unlock();
		}
	}

	/**
	 * Returns the message of Codex's error answer to the {@code turn/start} request.
	 *
	 * @param event a harness event, or {@code null} if the line was not JSON
	 * @param turnRequestId the {@code turn/start} request's identifier
	 * @return the error's message, or {@code null} if the event is not an error answer to that request
	 */
	private static String turnStartError(JsonNode event, long turnRequestId)
	{
		if (event == null || event.path("id").asLong(-1) != turnRequestId)
			return null;
		JsonNode error = event.path("error");
		if (!error.isObject())
			return null;
		return error.path("message").asString("");
	}

	/**
	 * Returns the text of an {@code agentMessage} item that the root thread completed.
	 *
	 * @param event a harness event, or {@code null} if the line was not JSON
	 * @return the message text, or {@code null} if the event is not a completed root-thread {@code agentMessage}
	 */
	private String rootAgentMessage(JsonNode event)
	{
		if (event == null || !event.path("method").asString("").equals("item/completed"))
			return null;
		JsonNode params = event.path("params");
		if (!threadId.equals(params.path("threadId").asString("")))
			return null;
		JsonNode item = params.path("item");
		if (!item.path("type").asString("").equals("agentMessage") || !item.path("text").isString())
			return null;
		return item.path("text").stringValue();
	}

	/**
	 * Parses one harness event line.
	 *
	 * @param line the raw line
	 * @return the parsed event, or {@code null} if the line is not JSON
	 */
	private JsonNode parse(String line)
	{
		assert line != null;
		try
		{
			return scope.json().readTree(line);
		}
		catch (JacksonException _)
		{
			// The complete harness stream remains retained even when an unrelated diagnostic line is not protocol JSON.
			return null;
		}
	}

	/**
	 * Indicates whether one harness event completes the thread that received the current request.
	 *
	 * @param event the raw harness event
	 * @param targetThreadId the requested thread identifier
	 * @return {@code true} if the event completes that thread
	 * @throws IOException if a completion event is malformed
	 */
	private boolean turnCompletedFor(String event, String targetThreadId) throws IOException
	{
		assert event != null;
		assert targetThreadId != null;
		if (!event.contains("\"method\":\"turn/completed\""))
			return false;
		try
		{
			JsonNode node = scope.json().readTree(event);
			return targetThreadId.equals(node.path("params").path("threadId").stringValue());
		}
		catch (JacksonException e)
		{
			throw new IOException("Invalid Codex turn completion event", e);
		}
	}

	/**
	 * Indicates whether the Codex app-server remains alive.
	 *
	 * @return true if the process remains alive
	 */
	@Override
	public boolean isAlive()
	{
		return process.isAlive();
	}

	/**
	 * Returns the harness process identifier.
	 *
	 * @return the positive harness process identifier
	 */
	public long pid()
	{
		return process.pid();
	}

	/**
	 * Returns the harness process's start, which tells it apart from a later process with its identifier.
	 *
	 * @return the harness process's start
	 * @throws IOException if the process has ended or the operating system does not report its start
	 */
	public String processStart() throws IOException
	{
		return HarnessProcessStarter.startOf(process);
	}

	/**
	 * Returns the root thread's rollout once Codex has answered the {@code thread/start} request.
	 *
	 * @return the rollout, or none if the nested session keeps no session transcripts or Codex reported no path
	 */
	@Override
	public Optional<Path> sessionTranscript()
	{
		String path = rollout;
		if (transcripts == null || path.isBlank())
			return Optional.empty();
		return Optional.of(Path.of(path));
	}

	/**
	 * Returns the root thread's identifier once Codex has answered the {@code thread/start} request.
	 *
	 * @return the identifier, or none until Codex answers
	 */
	@Override
	public Optional<String> harnessSessionId()
	{
		return Optional.ofNullable(threadId);
	}

	/**
	 * Closes app-server input, waits for the app-server to exit by itself, and then copies the rollouts of its threads
	 * into the nested session's harness session transcripts directory if the nested session keeps them, so that what each
	 * thread's model received outlives the Codex home. Terminates the process tree if the app-server has not exited when
	 * the grace period ends, or if the thread is interrupted while it waits. When another thread is still writing to the
	 * app-server or waiting for its answer after the grace period, the process tree is terminated first, which fails that
	 * call.
	 *
	 * @throws IOException if closing input fails, the thread is interrupted, the process tree cannot be terminated, or
	 *                     the rollouts cannot be copied
	 */
	@Override
	public void close() throws IOException
	{
		// A write to the input, or a wait for an answer to it, holds the lock for as long as Codex keeps running
		boolean stopped = HarnessProcessTermination.lockStoppingHolder(inputLock, process, stopGrace, "Codex");
		// The resource runs after the input's close also when that fails, such as on a broken pipe with unsent bytes,
		// which must not leave the process running
		try (Closeable _ = this::stopAndCopyRollouts)
		{
			try
			{
				input.close();
			}
			catch (IOException e)
			{
				// What a write left unsent cannot reach a process that was stopped
				if (!stopped)
					throw e;
			}
		}
		finally
		{
			inputLock.unlock();
		}
	}

	/**
	 * Waits for Codex, whose input {@link #close()} has closed, to exit, stopping its process tree if it does
	 * not, closes its output streams and then copies the rollouts if the nested session keeps them.
	 *
	 * @throws IOException if the thread is interrupted, the process tree cannot be terminated, or the rollouts cannot be
	 *                     copied
	 */
	private void stopAndCopyRollouts() throws IOException
	{
		try (ProcessOutput _ = standardOutput;
			Closeable _ = standardError::close)
		{
			if (!exitsAfterInputCloses())
				HarnessProcessTermination.terminateKeepingOutput(process, "Codex");
			standardError.await();
			// A turn that another thread reads needs what Codex printed, which closing would discard
			outputReader.join(OUTPUT_WAIT);
		}
		catch (InterruptedException e)
		{
			Thread.currentThread().interrupt();
			throw new IOException("Interrupted while waiting for Codex to exit", e);
		}
		if (transcripts != null)
			transcripts.copy();
	}

	/**
	 * Waits up to {@link #stopGrace} for Codex to exit after its input has closed.
	 *
	 * @return {@code true} if Codex exited; {@code false} if it is still running, or if the wait was interrupted, which
	 *   stops waiting and leaves the thread interrupted
	 */
	private boolean exitsAfterInputCloses()
	{
		try
		{
			return process.waitFor(stopGrace.toMillis(), TimeUnit.MILLISECONDS);
		}
		catch (InterruptedException _)
		{
			Thread.currentThread().interrupt();
			return false;
		}
	}

	/**
	 * Converts a terminal turn notification into a process result.
	 *
	 * @param events the captured app-server event stream
	 * @param notification the terminal turn notification
	 * @param assistantMessages non-blank completed root-thread messages in completion order; read without mutation
	 * @param interruptRequested whether the caller interrupted the turn
	 * @return a successful result only when Codex completed the turn successfully, or ended it as {@code interrupted}
	 *   after the caller interrupted it
	 * @throws IOException if the notification is malformed
	 */
	private HarnessProcessResult completedTurn(String events, String notification, List<String> assistantMessages,
		boolean interruptRequested) throws IOException
	{
		assert events != null;
		assert notification != null;
		assert assistantMessages != null;

		String assistantResponse = "";
		if (!assistantMessages.isEmpty())
			assistantResponse = assistantMessages.getLast();

		try
		{
			JsonNode turn = scope.json().readTree(notification).path("params").path("turn");
			String status = turn.path("status").stringValue();
			if ("completed".equals(status))
			{
				if (verifyCatHookDelivery)
					CodexHookDelivery.verifySubagentDelivery(events, scope.json());
				return new HarnessProcessResult(0, events, "", true, assistantResponse, assistantMessages);
			}
			if (interruptRequested && "interrupted".equals(status))
				return new HarnessProcessResult(0, events, "", true, assistantResponse, assistantMessages);
			String diagnostic = "Codex turn finished with status " + status;
			JsonNode error = turn.path("error").path("message");
			if (error.isString() && !error.stringValue().isBlank())
				diagnostic += ": " + error.stringValue();
			return new HarnessProcessResult(1, events, diagnostic, false, true);
		}
		catch (JacksonException e)
		{
			throw new IOException("Codex app-server returned malformed turn/completed notification", e);
		}
	}

	/**
	 * Writes a request and reads through its matching JSON-RPC response.
	 *
	 * @param requestId the request identifier
	 * @param request the JSON-RPC request line
	 * @param deadline when to stop waiting for the response, or {@code null} to wait as long as it takes
	 * @return the decoded response
	 * @throws DeadlineExceeded if the response did not arrive by the deadline
	 * @throws IOException if the app-server returns invalid JSON, exits or omits the response
	 */
	private JsonNode readResponse(long requestId, String request, Deadline deadline) throws IOException
	{
		assert requestId > 0;
		assert request != null;
		writeDuringStartup(request, "before responding to request " + requestId);
		String line = nextLine(deadline);
		while (line != null)
		{
			try
			{
				JsonNode event = scope.json().readTree(line);
				JsonNode id = event.path("id");
				if (!event.has("method") && id.isIntegralNumber() && id.canConvertToLong() && id.longValue() == requestId)
					return event;
			}
			catch (JacksonException e)
			{
				throw new IOException("Codex app-server returned malformed JSON while responding to request " +
					requestId, e);
			}
			startupEvents.append(line).append('\n');
			line = nextLine(deadline);
		}
		throw ended("before responding to request " + requestId, null);
	}

	/**
	 * Writes a line to the app-server while it starts.
	 *
	 * @param line  the line
	 * @param stage when the app-server ended if the line cannot be written, such as
	 *              {@code "before responding to request 1"}
	 * @throws IOException if the line cannot be written
	 */
	private void writeDuringStartup(String line, String stage) throws IOException
	{
		try
		{
			input.write(line);
			input.flush();
		}
		catch (IOException e)
		{
			// An app-server that ended before reading, such as one whose bubblewrap could not start, closed its input,
			// and the broken pipe hides the cause that the app-server printed on its standard error
			throw ended(stage, e);
		}
	}

	/**
	 * Returns the failure of an app-server that ended while it started, with what it printed on its standard error,
	 * which names the cause. It waits for that stream to end only briefly, because an app-server that closed its
	 * standard output can run on with its standard error open.
	 *
	 * @param stage when the app-server ended, such as {@code "before responding to request 1"}
	 * @param cause the failure to write to the app-server, or {@code null} if its output ended
	 * @return the failure
	 * @throws IOException if the standard error cannot be read
	 */
	private IOException ended(String stage, IOException cause) throws IOException
	{
		String diagnostic = "Codex app-server ended " + stage;
		String error = standardError.await(STANDARD_ERROR_WAIT).strip();
		if (!error.isEmpty())
			diagnostic += ": " + error;
		return new IOException(diagnostic, cause);
	}

	/**
	 * Extracts the thread ID from one thread/start response.
	 *
	 * @param response the response JSON
	 * @return the non-blank thread ID
	 * @throws IOException if Codex did not start the thread, or the response is malformed or omits the ID
	 */
	private String threadId(JsonNode response) throws IOException
	{
		assert response != null;
		JsonNode error = response.path("error").path("message");
		if (error.isString())
			throw new IOException("Codex app-server did not start the thread: " + error.stringValue());
		JsonNode thread = response.path("result").path("thread");
		JsonNode id = thread.path("id");
		if (!id.isString() || id.stringValue().isBlank())
			throw new IOException("Codex app-server returned no thread identifier");
		rollout = thread.path("path").asString("");
		return id.stringValue();
	}

	/**
	 * The time by which a request must be answered.
	 *
	 * @param timer    measures the time, and waits within it
	 * @param endNanos the end, as a reading of {@link CodexProcessTimer#nanoTime()}
	 */
	private record Deadline(CodexProcessTimer timer, long endNanos)
	{
		/**
		 * Waits until a queue has an element or this deadline passes.
		 *
		 * @param <E>   the type of the queue's elements
		 * @param queue the queue
		 * @return the queue's head, which this method removes, or {@code null} if the deadline passed first
		 * @throws InterruptedException if the thread is interrupted while it waits
		 */
		private <E> E poll(BlockingQueue<E> queue) throws InterruptedException
		{
			return timer.poll(queue, Duration.ofNanos(Math.max(0, endNanos - timer.nanoTime())));
		}
	}

	/**
	 * The failure of a wait that passed its {@link Deadline}.
	 */
	private static final class DeadlineExceeded extends IOException
	{
		private static final long serialVersionUID = 1L;

		/**
		 * Creates the failure.
		 */
		private DeadlineExceeded()
		{
			super("The app-server did not answer by its deadline");
		}
	}

	/**
	 * One entry read from Codex's standard output.
	 *
	 * @param line    the output line, or {@code null} when the stream has ended
	 * @param failure the failure that ended the stream, or {@code null} when the stream ended normally or
	 *                {@code line} is present
	 */
	private record OutputLine(String line, IOException failure)
	{
	}
}
