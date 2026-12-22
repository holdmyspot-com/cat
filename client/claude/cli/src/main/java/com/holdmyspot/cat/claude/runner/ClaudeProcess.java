package com.holdmyspot.cat.claude.runner;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.common.runner.HarnessProcess;
import com.holdmyspot.cat.common.runner.HarnessEventListener;
import com.holdmyspot.cat.common.runner.HarnessProcessResult;
import com.holdmyspot.cat.common.runner.TerminalHarnessTurnFailure;
import com.holdmyspot.cat.common.runner.ProcessOutput;
import com.holdmyspot.cat.common.runner.HarnessProcessTermination;
import com.holdmyspot.cat.common.runner.HarnessProcessStarter;
import com.holdmyspot.cat.common.runner.HarnessSessionTranscripts;
import com.holdmyspot.cat.common.runner.HarnessStandardError;

import java.io.BufferedReader;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.StringJoiner;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import com.holdmyspot.cat.common.runner.HarnessRunnerScope;
import com.holdmyspot.cat.common.runner.TurnMode;

/**
 * Adapts Claude's stream-json CLI process to the multi-request {@link HarnessProcess} contract.
 */
public final class ClaudeProcess implements HarnessProcess
{
	/**
	 * How long to wait for the operating system to report Claude's exit once its output has ended.
	 */
	private static final Duration EXIT_TIMEOUT = Duration.ofSeconds(10);
	/**
	 * How long {@link #close()} waits for Claude to exit by itself after its input is closed. A recorded session exited
	 * about 6 seconds after its input closed, having flushed its transcript and ended its own background tasks first,
	 * so this leaves a margin before the process tree is terminated.
	 */
	private static final Duration STOP_GRACE = Duration.ofSeconds(10);
	/**
	 * How long a turn waits, after it has stopped Claude, for the output that Claude printed before it stopped. The
	 * output ends as soon as the process tree is gone, so this bounds only a descendant that outlives it and holds the
	 * output open.
	 */
	private static final Duration DRAIN_TIMEOUT = Duration.ofSeconds(5);
	/**
	 * Reports that a turn's output began with a follow-up reply that Claude finished for an earlier turn.
	 */
	public static final String LATE_FOLLOW_UP = "Claude finished a follow-up reply to a background task's " +
		"completion after the previous turn had ended. Its lines are included in this turn's events, but its text is " +
		"not this turn's reply.";
	private final HarnessRunnerScope scope;
	private final Process process;
	private final OutputStreamWriter input;
	/**
	 * Guards writes to {@link #input}. A lock instead of the input's monitor, so that {@link #close()} can stop waiting
	 * for a writer that waits for Claude.
	 */
	private final Lock inputLock = new ReentrantLock();
	/**
	 * Claude's standard-output lines in arrival order, followed by one {@link OutputLine} that marks the end of the
	 * stream.
	 */
	private final BlockingQueue<OutputLine> output = new LinkedBlockingQueue<>();
	/**
	 * Claude's standard output, which the output reader thread reads.
	 */
	private final ProcessOutput standardOutput;
	/**
	 * Moves Claude's standard output into {@link #output}.
	 */
	private final Thread outputReader;
	private final HarnessStandardError standardError;
	/**
	 * Finds Claude Code's report that its command sandbox failed to start. One sandbox serves all of the process's turns,
	 * so the report is looked for in the first Bash result of the process, not of each turn.
	 */
	private final SandboxStartReport sandboxStartReport;
	/**
	 * Guards {@link #turnActive}, {@link #turnPrepared}, {@link #interruptPending} and {@link #interruptsSent} so an
	 * interrupt is requested only while a turn is in progress, and only after the turn's user message.
	 */
	private final Object turnLock = new Object();
	/**
	 * Indicates whether a turn has been sent and has not yet ended.
	 */
	private boolean turnActive;
	/**
	 * Indicates whether the caller has prepared a turn that it has not yet sent.
	 */
	private boolean turnPrepared;
	/**
	 * Indicates whether the caller interrupted the prepared turn before sending it, so that the interrupt is requested
	 * right after the turn's user message.
	 */
	private boolean interruptPending;
	/**
	 * How many interrupt requests have been written, which makes each request's identifier unique.
	 */
	private long interruptsSent;
	/**
	 * Indicates whether the turn in progress was interrupted, so that the turn ends at Claude's next {@code idle}
	 * state although a background task is still listed. Written under {@link #turnLock}.
	 */
	private volatile boolean turnInterrupted;
	/**
	 * Indicates whether Claude has printed a {@code session_state_changed} line since the process started. Turns run
	 * one at a time, but not always on the same thread.
	 */
	private volatile boolean sessionStatePrinted;
	/**
	 * Where Claude writes the root session's transcript, or {@code null} if the process keeps no transcripts.
	 */
	private final Path projectDirectory;
	/**
	 * Copies the session's transcripts when the process closes, or {@code null} if the process keeps no transcripts.
	 */
	private final HarnessSessionTranscripts transcripts;
	/**
	 * How long {@link #close()} waits for Claude to exit after its input is closed before it terminates the process.
	 */
	private final Duration stopGrace;
	/**
	 * The root session's identifier, or an empty string until Claude reports it.
	 */
	private volatile String sessionId = "";

	/**
	 * Wraps a started Claude process configured for stream-json input and output.
	 *
	 * @param scope services shared for the runner process lifetime
	 * @param process the started Claude process
	 * @throws NullPointerException if {@code scope} or {@code process} are null
	 */
	public ClaudeProcess(HarnessRunnerScope scope, Process process)
	{
		this(scope, process, null, null);
	}

	/**
	 * Wraps a started Claude process that was asked to keep its session transcripts.
	 *
	 * @param scope services shared for the runner process lifetime
	 * @param process the started Claude process
	 * @param projectDirectory the directory in which Claude writes the root session's transcript, which is named after
	 *   the session's identifier, or {@code null} if the process keeps no transcripts
	 * @param transcripts copies the transcripts of the root session and its subagents when the process closes, or
	 *   {@code null} if the process keeps no transcripts
	 * @throws NullPointerException if {@code scope} or {@code process} are null
	 */
	public ClaudeProcess(HarnessRunnerScope scope, Process process, Path projectDirectory,
		HarnessSessionTranscripts transcripts)
	{
		this(scope, process, projectDirectory, transcripts, STOP_GRACE);
	}

	/**
	 * Wraps a started Claude process and sets how long closing it waits for Claude to exit by itself.
	 *
	 * @param scope services shared for the runner process lifetime
	 * @param process the started Claude process
	 * @param projectDirectory the directory in which Claude writes the root session's transcript, or {@code null} if
	 *   the process keeps no transcripts
	 * @param transcripts copies the session's transcripts when the process closes, or {@code null} if the process keeps
	 *   no transcripts
	 * @param stopGrace how long {@link #close()} waits for Claude to exit after closing its input, before it terminates
	 *   the process
	 * @throws NullPointerException if {@code scope}, {@code process} or {@code stopGrace} are null
	 * @throws IllegalArgumentException if {@code stopGrace} is negative
	 */
	public ClaudeProcess(HarnessRunnerScope scope, Process process, Path projectDirectory,
		HarnessSessionTranscripts transcripts, Duration stopGrace)
	{
		requireThat(scope, "scope").isNotNull();
		requireThat(process, "process").isNotNull();
		requireThat(stopGrace, "stopGrace").isGreaterThanOrEqualTo(Duration.ZERO);
		this.stopGrace = stopGrace;
		this.scope = scope;
		this.process = process;
		this.projectDirectory = projectDirectory;
		this.transcripts = transcripts;
		input = new OutputStreamWriter(process.getOutputStream(), UTF_8);
		standardError = new HarnessStandardError(new ProcessOutput(process, process.getErrorStream()));
		sandboxStartReport = new SandboxStartReport(scope.json());
		// A turn has to see Claude close its output while Claude runs on, to fail instead of waiting for more
		standardOutput = ProcessOutput.endingWithPipe(process, process.getInputStream());
		// The output reader thread owns Claude's standard output and closes it when the stream ends.
		outputReader = Thread.ofVirtual().start(() -> readOutput(standardOutput));
	}

	/**
	 * Moves each line of Claude's standard output into {@link #output} so a turn can wait for the next line with a
	 * deadline. Ends with one end-of-stream entry when Claude closes its output or exits, or reading fails.
	 *
	 * @param stream Claude's standard output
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

	@Override
	public void prepareTurn()
	{
		synchronized (turnLock)
		{
			turnPrepared = true;
			interruptPending = false;
		}
	}

	/**
	 * Sends one user turn and reads Claude's output until the turn ends.
	 * <p>
	 * A turn ends when Claude reports that its session is idle after the turn's reply and no background task is listed.
	 * A child that is still running at the root's result, or that finishes during the root's last model call, makes
	 * Claude report its completion and then start a follow-up reply on its own; the turn includes both and ends once
	 * Claude is idle after the follow-up reply. The runner sets no time limit of its own on a turn: otherwise a turn
	 * ends only when it is interrupted or Claude exits.
	 * <p>
	 * The turn fails at once, without a completed result, if Claude starts a reply before it has ever reported its
	 * session state: such a Claude does not honour {@code CLAUDE_CODE_EMIT_SESSION_STATE_EVENTS}, so the runner cannot
	 * tell where its turns end.
	 * <p>
	 * When the turn's output begins with a follow-up reply that Claude finished for an earlier turn, the turn relays
	 * that reply's lines but does not end there or take its text as the turn's reply, and its result reports the late
	 * follow-up in {@link HarnessProcessResult#standardError()}.
	 * <p>
	 * When the turn's last root result reports an error, as when Claude could not reach the model service, the turn
	 * fails instead of completing with Claude's error text as its reply.
	 * <p>
	 * When the result of the process's first Bash call is Claude Code's report that its command sandbox failed to start,
	 * the turn fails at once: Claude Code may run every later command without the sandbox, so the runner stops the
	 * process tree, writes it no further input and reports the failure with the report and whether a Bash result
	 * followed it.
	 *
	 * @param request the non-blank user prompt
	 * @return the captured event stream for the turn
	 * @throws IOException if input or output fails, if the turn's last root result reports an error, or if the sandbox
	 *   failed to start
	 */
	@Override
	public HarnessProcessResult sendTurn(String request) throws IOException
	{
		return sendTurn(request, event ->
		{
		});
	}

	@Override
	public HarnessProcessResult sendTurn(String request, HarnessEventListener listener) throws IOException
	{
		return sendTurn(request, listener, TurnMode.STANDARD);
	}

	@Override
	public HarnessProcessResult sendTurn(String request, HarnessEventListener listener, TurnMode mode)
		throws IOException
	{
		requireThat(request, "request").isNotBlank();
		requireThat(listener, "listener").isNotNull();
		requireThat(mode, "mode").isNotNull();
		try
		{
			synchronized (turnLock)
			{
				turnActive = true;
				boolean interruptRequested = turnPrepared && interruptPending;
				turnInterrupted = interruptRequested;
				turnPrepared = false;
				interruptPending = false;
				inputLock.lock();
				try
				{
					input.write(ClaudeStreamingProtocol.userTurn(request));
					if (interruptRequested)
					{
						++interruptsSent;
						input.write(ClaudeStreamingProtocol.interrupt("cat-interrupt-" + interruptsSent));
					}
					input.flush();
				}
				finally
				{
					inputLock.unlock();
				}
			}
			StringBuilder events = new StringBuilder();
			// Where the turn's own reply begins in events: after any follow-up reply that belongs to an earlier turn
			int replyStart = 0;
			StringJoiner diagnostics = new StringJoiner("\n");
			TurnBoundary boundary = new TurnBoundary(scope.json(), sessionStatePrinted, mode);
			OutputLine next = nextLine();
			while (next.line() != null)
			{
				String line = next.line();
				events.append(line).append('\n');
				listener.accept(line);
				Optional<String> sandboxReport = sandboxStartReport.accept(line);
				if (sandboxReport.isPresent())
					throw sandboxStartFailure(sandboxReport.get(), events, listener);
				if (turnInterrupted)
					boundary.interrupted();
				LineEffect effect = boundary.accept(line);
				sessionStatePrinted = boundary.sessionStatePrinted();
				if (!boundary.sessionId().isEmpty())
					sessionId = boundary.sessionId();
				switch (effect)
				{
					case TURN_ENDS ->
					{
						Optional<String> error = boundary.errorResult();
						if (error.isPresent())
							throw new TerminalHarnessTurnFailure(new HarnessProcessResult(1, events.toString(), error.get(),
								false, true));
						return completedTurn(events.toString(), events.substring(replyStart), diagnostics.toString());
					}
					case EARLIER_FOLLOW_UP_ENDS ->
					{
						replyStart = events.length();
						diagnostics.add(LATE_FOLLOW_UP);
					}
					case SESSION_STATE_MISSING ->
					{
						// Claude keeps working on the turn; the caller ends the session once it sees the failure.
						return new HarnessProcessResult(1, events.toString(), sessionStateMissing(boundary.claudeVersion()));
					}
					case NONE ->
					{
					}
				}
				next = nextLine();
			}
			// Keep the end-of-stream entry so a later turn also observes that Claude's output has ended.
			output.add(next);
			if (next.failure() != null)
				throw new IOException("Unable to read Claude output", next.failure());
			// The exit comes first: a Claude that closed its output but runs on can keep its standard error open
			int exitStatus = exitStatus();
			String error = standardError.await();
			String diagnostic = "Claude process ended before result";
			if (!error.isBlank())
				diagnostic += ": " + error;
			return new HarnessProcessResult(exitStatus, events.toString(), diagnostic);
		}
		finally
		{
			synchronized (turnLock)
			{
				turnActive = false;
			}
		}
	}

	/**
	 * Stops Claude after it reported that its command sandbox failed to start, and describes the failure. Claude Code
	 * runs every command after that report without the sandbox, so the process tree is terminated before anything else
	 * is read or written; the runner writes no input to a process that it has stopped. The output that Claude printed
	 * before it stopped is read afterwards, to tell whether a Bash result followed the report.
	 *
	 * @param report the report in the result of the process's first Bash call
	 * @param events the turn's output lines so far, which receive the lines that Claude printed before it stopped
	 * @param listener receives each of those lines
	 * @return the terminal failure that ends the turn
	 * @throws IOException if the process tree cannot be confirmed stopped, or the wait for its output is interrupted
	 */
	private TerminalHarnessTurnFailure sandboxStartFailure(String report, StringBuilder events,
		HarnessEventListener listener) throws IOException
	{
		assert report != null;
		assert events != null;
		assert listener != null;
		HarnessProcessTermination.terminateKeepingOutput(process, "Claude");
		OutputLine next = nextLine(DRAIN_TIMEOUT);
		while (next != null && next.line() != null)
		{
			events.append(next.line()).append('\n');
			listener.accept(next.line());
			sandboxStartReport.accept(next.line());
			next = nextLine(DRAIN_TIMEOUT);
		}
		// Keep the end-of-stream entry so a later turn also observes that Claude's output has ended.
		if (next != null)
			output.add(next);
		return new TerminalHarnessTurnFailure(new HarnessProcessResult(1, events.toString(),
			sandboxStartFailed(report, sandboxStartReport.bashResultFollowed()), false, true));
	}

	/**
	 * Explains why a turn failed because Claude Code's command sandbox did not start.
	 *
	 * @param report the report in the result of the process's first Bash call
	 * @param bashResultFollowed whether a Bash result followed the report, which shows that a command ran after Claude
	 *   Code disabled its sandbox
	 * @return the diagnostic
	 */
	private static String sandboxStartFailed(String report, boolean bashResultFollowed)
	{
		assert report != null;
		String followed;
		if (bashResultFollowed)
			followed = "A Bash result followed the report; it shows whether a command ran outside the sandbox.";
		else
			followed = "No Bash result followed the report.";
		return "Claude Code's command sandbox failed to start: " + report + " The runner stopped the Claude process " +
			"and sent it no further input. " + followed;
	}

	/**
	 * Returns the next entry of Claude's standard output, waiting for it as long as it takes.
	 *
	 * @return the next output entry
	 * @throws IOException if the thread is interrupted while waiting
	 */
	private OutputLine nextLine() throws IOException
	{
		try
		{
			return output.take();
		}
		catch (InterruptedException e)
		{
			Thread.currentThread().interrupt();
			throw new IOException("Interrupted while waiting for Claude output", e);
		}
	}

	/**
	 * Returns the next entry of Claude's standard output, waiting for it up to a limit.
	 *
	 * @param timeout how long to wait for the entry
	 * @return the next output entry, or {@code null} if none arrived within {@code timeout}
	 * @throws IOException if the thread is interrupted while waiting
	 */
	private OutputLine nextLine(Duration timeout) throws IOException
	{
		try
		{
			return output.poll(timeout.toMillis(), TimeUnit.MILLISECONDS);
		}
		catch (InterruptedException e)
		{
			Thread.currentThread().interrupt();
			throw new IOException("Interrupted while waiting for Claude output", e);
		}
	}

	/**
	 * Explains why a turn failed because Claude did not report its session state.
	 *
	 * @param claudeVersion the version that Claude reported, or an empty string if it reported none
	 * @return the diagnostic
	 */
	static String sessionStateMissing(String claudeVersion)
	{
		assert claudeVersion != null;
		String claude;
		if (claudeVersion.isBlank())
			claude = "Claude Code (version not reported)";
		else
			claude = "Claude Code " + claudeVersion;
		return claude + " started a reply without reporting its session state, so the runner cannot tell where " +
			"its turns end. Nested Claude sessions need a Claude Code CLI that honours " +
			"CLAUDE_CODE_EMIT_SESSION_STATE_EVENTS; retrying with this CLI fails the same way.";
	}

	/**
	 * Extracts the root session's ordered non-blank assistant text blocks and distinct final response.
	 *
	 * @param events the complete harness event stream for the turn
	 * @param replyEvents the part of {@code events} that belongs to the turn's own reply
	 * @param diagnostics the turn's diagnostics, one per line, or an empty string if there are none
	 * @return a completed result carrying every non-blank assistant text block and the final assistant response
	 */
	private HarnessProcessResult completedTurn(String events, String replyEvents, String diagnostics)
	{
		assert events != null;
		assert replyEvents != null;
		assert diagnostics != null;
		List<String> assistantMessages = new ArrayList<>();
		String response = "";
		for (String line : replyEvents.lines().toList())
		{
			try
			{
				JsonNode event = scope.json().readTree(line);
				// A child agent's text belongs to the child session rather than the root's reply.
				if (event.path("parent_tool_use_id").isString())
					continue;
				if (event.path("result").isString() && !event.path("result").asString().isBlank())
				{
					response = event.path("result").asString();
					// A result may supply final text without an assistant event; avoid repeating an emitted final block.
					if (assistantMessages.isEmpty() || !assistantMessages.getLast().equals(response))
						assistantMessages.add(response);
				}
				// A session whose answers follow a schema answers with the value that Claude Code held to it, whatever the
				// model's text says
				if (event.path("type").asString().equals("result") && event.path("structured_output").isObject())
				{
					response = event.get("structured_output").toString();
					if (assistantMessages.isEmpty() || !assistantMessages.getLast().equals(response))
						assistantMessages.add(response);
				}
				for (JsonNode content : event.path("message").path("content"))
				{
					if (!content.path("type").asString().equals("text") || !content.path("text").isString())
						continue;
					String text = content.path("text").asString();
					if (text.isBlank())
						continue;
					response = text;
					if (event.path("type").asString().equals("assistant"))
						assistantMessages.add(text);
				}
			}
			catch (JacksonException _)
			{
				// Unrelated diagnostics remain in the retained harness stream.
			}
		}
		return new HarnessProcessResult(0, events, diagnostics, true, response, assistantMessages);
	}

	/**
	 * Sends another user message through Claude's stream-JSON input while a turn is active.
	 *
	 * @param request the non-blank user direction
	 * @throws IOException if the CLI input stream cannot accept the direction
	 */
	@Override
	public void steer(String request) throws IOException
	{
		requireThat(request, "request").isNotBlank();
		inputLock.lock();
		try
		{
			input.write(ClaudeStreamingProtocol.userTurn(request));
			input.flush();
		}
		finally
		{
			inputLock.unlock();
		}
	}

	/**
	 * Returns Claude's exit status once its output has ended. Claude closes its output before the operating system
	 * reports that it exited, so the status is not available at once.
	 *
	 * @return the exit status
	 * @throws IOException if Claude does not exit in time or the wait is interrupted
	 */
	private int exitStatus() throws IOException
	{
		try
		{
			if (!process.waitFor(EXIT_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS))
				throw new IOException("Claude closed its output but did not exit within " + EXIT_TIMEOUT.toSeconds() +
					" seconds");
		}
		catch (InterruptedException e)
		{
			Thread.currentThread().interrupt();
			throw new IOException("Interrupted while waiting for Claude to exit", e);
		}
		return process.exitValue();
	}

	/**
	 * Asks Claude to interrupt the turn in progress by writing a stream-json interrupt request to its standard input.
	 * Unlike terminating the process, the request lets Claude stop the turn's work, including background tasks, and
	 * report that it is idle while keeping the session for later turns. An interrupt of a prepared turn that has not
	 * yet been sent is requested right after the turn's user message. Does nothing otherwise when no turn is in
	 * progress, since the turn the caller meant to stop has already ended.
	 *
	 * @throws IOException if a turn is in progress but the process is no longer alive or the request cannot be written
	 */
	@Override
	public void interrupt() throws IOException
	{
		synchronized (turnLock)
		{
			if (!turnActive)
			{
				if (turnPrepared)
					interruptPending = true;
				return;
			}
			if (!process.isAlive())
				throw new IOException("Claude process is no longer alive");
			++interruptsSent;
			turnInterrupted = true;
			inputLock.lock();
			try
			{
				input.write(ClaudeStreamingProtocol.interrupt("cat-interrupt-" + interruptsSent));
				input.flush();
			}
			finally
			{
				inputLock.unlock();
			}
		}
	}

	/**
	 * Indicates whether the Claude process remains alive.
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
	 * Returns the root session's native transcript once Claude has reported the session's identifier.
	 *
	 * @return the transcript, or none if the process keeps no transcripts or Claude has not reported the identifier
	 */
	@Override
	public Optional<Path> sessionTranscript()
	{
		String id = sessionId;
		if (projectDirectory == null || id.isEmpty())
			return Optional.empty();
		return Optional.of(projectDirectory.resolve(id + ".jsonl"));
	}

	/**
	 * Returns the root session's identifier once Claude has reported it in its {@code init} event.
	 *
	 * @return the identifier, or none until Claude reports it
	 */
	@Override
	public Optional<String> harnessSessionId()
	{
		String id = sessionId;
		if (id.isEmpty())
			return Optional.empty();
		return Optional.of(id);
	}

	/**
	 * Closes input and waits for Claude to exit by itself, which lets it save its session and end its own background
	 * tasks, and then copies the session's transcripts if the process keeps them. Terminates the process tree only if
	 * Claude has not exited when the grace period ends, or if the thread is interrupted while it waits. When another
	 * thread is still writing to Claude after the grace period, the process tree is terminated first, which fails that
	 * write.
	 *
	 * @throws IOException if closing input fails, the thread is interrupted, the process tree cannot be terminated, or
	 *                     the transcripts cannot be copied
	 */
	@Override
	public void close() throws IOException
	{
		// A write to the input, or a wait for an answer to it, holds the lock for as long as Claude keeps running
		boolean stopped = HarnessProcessTermination.lockStoppingHolder(inputLock, process, stopGrace, "Claude");
		// The resource runs after the input's close also when that fails, such as on a broken pipe with unsent bytes,
		// which must not leave the process running
		try (Closeable _ = this::stopAndCopyTranscripts)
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
	 * Waits for Claude, whose input {@link #close()} has closed, to exit, stopping its process tree if it does
	 * not, closes its output streams and then copies the session's transcripts if the process keeps them.
	 *
	 * @throws IOException if the thread is interrupted, the process tree cannot be terminated, or the transcripts cannot
	 *                     be copied
	 */
	private void stopAndCopyTranscripts() throws IOException
	{
		// A child can keep standard error open after Claude exits, leaving the evaluator waiting for more output.
		// Stop the harness process tree first, then close the streams once no harness child can write to them.
		try (ProcessOutput _ = standardOutput;
			Closeable _ = standardError::close)
		{
			if (!exitsAfterInputCloses())
				HarnessProcessTermination.terminateKeepingOutput(process, "Claude");
			// Takes in what Claude wrote on its standard error before it ended, before closing discards it
			standardError.await(DRAIN_TIMEOUT);
			// A turn that another thread reads needs what Claude printed, which closing would discard
			awaitOutputReader();
		}
		standardError.await();
		if (transcripts != null)
			transcripts.copy();
	}

	/**
	 * Waits for the output reader to take in the rest of the output of the Claude process, which has ended. An
	 * interrupt stops waiting.
	 */
	private void awaitOutputReader()
	{
		try
		{
			outputReader.join(DRAIN_TIMEOUT);
		}
		catch (InterruptedException _)
		{
			Thread.currentThread().interrupt();
		}
	}

	/**
	 * Waits up to the stop grace for Claude to exit after its input has closed.
	 *
	 * @return true if Claude exited; false if it is still running, or if the wait was interrupted, which stops waiting
	 *   so that the caller terminates the process at once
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
	 * Tracks one turn's progress through Claude's output to decide where the turn ends.
	 * <p>
	 * Claude prints a {@code session_state_changed} line, because the runner sets
	 * {@code CLAUDE_CODE_EMIT_SESSION_STATE_EVENTS=1}, whenever its session starts or stops working: {@code running}
	 * before the first {@code system/init} line of a turn, and {@code idle} just after the root's final {@code result}
	 * once Claude has no queued work left for the root. A background task that finishes while the root is still
	 * replying queues a follow-up reply, so Claude is not idle until that follow-up's {@code result}; while a child
	 * agent that the root sees is running, Claude is not idle either.
	 * <p>
	 * {@code idle} does not mean that all background work has finished: a child agent's own background command can
	 * still be listed, and when it finishes the child restarts and the root may start a follow-up reply. So a
	 * {@link TurnMode#STANDARD standard} turn ends at an {@code idle} state only if the turn has replied to a user
	 * message and every task that the latest {@code background_tasks_changed} line listed is a shell command that the
	 * root started itself, or the turn was interrupted; otherwise the turn waits for the next {@code idle} state. A
	 * command that the root started never restarts the root when it finishes and may never finish, as a server does, so
	 * the turn does not wait for it; any other listed task can still start a follow-up reply and keeps the turn open.
	 * <p>
	 * A listed task is a shell command that the root started itself only if its {@code task_type} is {@code local_bash},
	 * the turn has seen a {@code task_started} line with its {@code task_id}, and the latest such line lacks
	 * {@code owned_by_subagent: true}, which Claude prints for a child agent's own command. A task with another
	 * {@code task_type} or none, with no {@code task_started} line, or with no {@code task_id} is not such a command.
	 * An interrupt does not stop a background command, so it is the one thing besides such a list that lets a standard
	 * turn end while another task is listed. A result or a change to the task list alone never ends a turn, even if the
	 * list empties after the last {@code idle} state: the turn then waits for the next {@code idle} state.
	 * <p>
	 * A turn of a {@link TurnMode#CONVERSATION conversation} ends at the first {@code idle} state that follows its
	 * reply, whatever the task list says. The asking session plays the user and scores nothing per turn, Claude queues
	 * a message that the asking session writes while background work runs, and a real user can type at {@code idle}, so
	 * waiting for the task list to empty only holds the turn open for as long as a background command lives. A reply
	 * that a finished task later causes is then a late follow-up of the earlier turn, as below.
	 * <p>
	 * A {@code result} whose {@code origin.kind} is {@code task-notification} and that arrives before the turn's first
	 * reply to a user message ends a follow-up reply that belongs to an earlier turn; it does not end this turn, and
	 * neither does the {@code idle} state that follows it.
	 * <p>
	 * A {@code system/init} line in a process that has never printed a session state means that Claude does not
	 * honour the setting, and the turn fails.
	 */
	public static final class TurnBoundary
	{
		/**
		 * Parses Claude's output lines.
		 */
		private final JsonMapper json;
		/**
		 * What the turn is for.
		 */
		private final TurnMode mode;
		/**
		 * Indicates whether Claude has printed a {@code session_state_changed} line since the process started.
		 */
		private boolean sessionStatePrinted;
		/**
		 * The tasks that the latest {@code background_tasks_changed} line listed.
		 */
		private List<JsonNode> listedTasks = List.of();
		/**
		 * The identifiers of the listed tasks whose latest {@code task_started} line does not say that a child agent owns
		 * them. A task leaves this set when it leaves the task list.
		 */
		private final Set<String> notSubagentOwnedTaskIds = new HashSet<>();
		/**
		 * Indicates whether the root session has printed a result line for a reply to a user message in this turn.
		 */
		private boolean answered;
		/**
		 * Indicates whether the turn was interrupted, which lets it end at an {@code idle} state although a background
		 * task other than a root command is still listed.
		 */
		private boolean interrupted;
		/**
		 * The version in the latest {@code system/init} line, or an empty string if there was none.
		 */
		private String claudeVersion = "";
		/**
		 * The session identifier in the latest {@code system/init} line, or an empty string if there was none.
		 */
		private String sessionId = "";
		/**
		 * The latest root result for a reply to a user message in this turn, or {@code null} if there was none.
		 */
		private JsonNode rootResult;

		/**
		 * Creates the state of a turn that has just been sent.
		 *
		 * @param json                parses Claude's output lines
		 * @param sessionStatePrinted whether Claude printed a {@code session_state_changed} line in an earlier turn
		 * @param mode                what the turn is for
		 */
		public TurnBoundary(JsonMapper json, boolean sessionStatePrinted, TurnMode mode)
		{
			assert json != null;
			assert mode != null;
			this.json = json;
			this.sessionStatePrinted = sessionStatePrinted;
			this.mode = mode;
		}

		/**
		 * Indicates whether Claude has printed a {@code session_state_changed} line since the process started.
		 *
		 * @return {@code true} if Claude reports its session state
		 */
		boolean sessionStatePrinted()
		{
			return sessionStatePrinted;
		}

		/**
		 * Returns the Claude version from the latest {@code system/init} line.
		 *
		 * @return the version, or an empty string if no {@code system/init} line reported one
		 */
		String claudeVersion()
		{
			return claudeVersion;
		}

		/**
		 * Returns the session identifier from the latest {@code system/init} line.
		 *
		 * @return the identifier, or an empty string if no {@code system/init} line reported one
		 */
		String sessionId()
		{
			return sessionId;
		}

		/**
		 * Describes the error that the latest root result for a reply to a user message in this turn reports. The
		 * description has the same form as the optimizer's for an error result, followed by Claude's text.
		 *
		 * @return the description, or none if there was no such result or it does not report an error
		 */
		Optional<String> errorResult()
		{
			if (rootResult == null || !rootResult.path("is_error").asBoolean(false))
				return Optional.empty();
			JsonNode status = rootResult.path("api_error_status");
			String statusText = "none";
			if (!status.isNull() && !status.isMissingNode())
				statusText = status.asString("none");
			String error = "Claude reported an error result (api_error_status=" + statusText + ", terminal_reason=" +
				rootResult.path("terminal_reason").asString("none") + ")";
			String text = rootResult.path("result").asString("");
			if (!text.isBlank())
				error += ": " + text;
			return Optional.of(error);
		}

		/**
		 * Records that the turn was interrupted. A background command outlives an interrupt, so the turn no longer
		 * waits for the tasks that Claude lists.
		 */
		void interrupted()
		{
			interrupted = true;
		}

		/**
		 * Records one output line.
		 *
		 * @param line a line of Claude's output
		 * @return what the line means for the turn
		 */
		public LineEffect accept(String line)
		{
			assert line != null;
			JsonNode event;
			try
			{
				event = json.readTree(line);
			}
			catch (JacksonException _)
			{
				// A diagnostic line that is not protocol JSON does not change the turn's progress.
				return LineEffect.NONE;
			}
			return switch (event.path("type").asString(""))
			{
				case "result" -> acceptResult(event);
				case "system" -> acceptSystem(event);
				default -> LineEffect.NONE;
			};
		}

		/**
		 * Records a root result line.
		 *
		 * @param event the parsed line
		 * @return what the line means for the turn
		 */
		private LineEffect acceptResult(JsonNode event)
		{
			assert event != null;
			if (!answered && event.path("origin").path("kind").asString("").equals("task-notification"))
				return LineEffect.EARLIER_FOLLOW_UP_ENDS;
			answered = true;
			// A child agent's result belongs to the child session rather than the root's reply.
			if (!event.path("parent_tool_use_id").isString())
				rootResult = event;
			return LineEffect.NONE;
		}

		/**
		 * Records a system line.
		 *
		 * @param event the parsed line
		 * @return what the line means for the turn
		 */
		private LineEffect acceptSystem(JsonNode event)
		{
			assert event != null;
			switch (event.path("subtype").asString(""))
			{
				case "background_tasks_changed" -> recordListedTasks(event.path("tasks"));
				case "task_started" -> recordTaskStarted(event);
				case "init" ->
				{
					claudeVersion = event.path("claude_code_version").asString("");
					sessionId = event.path("session_id").asString("");
					if (!sessionStatePrinted)
						return LineEffect.SESSION_STATE_MISSING;
				}
				case "session_state_changed" ->
				{
					sessionStatePrinted = true;
					if (event.path("state").asString("").equals("idle") && answered && (listsOnlyRootCommands() || interrupted ||
						mode == TurnMode.CONVERSATION))
					{
						return LineEffect.TURN_ENDS;
					}
				}
				default ->
				{
				}
			}
			return LineEffect.NONE;
		}

		/**
		 * Records the tasks that a {@code background_tasks_changed} line listed, and forgets the owner of every task that
		 * it no longer lists.
		 *
		 * @param tasks the line's {@code tasks} array
		 */
		private void recordListedTasks(JsonNode tasks)
		{
			assert tasks != null;
			List<JsonNode> listed = new ArrayList<>();
			Set<String> listedIds = new HashSet<>();
			for (JsonNode task : tasks)
			{
				listed.add(task);
				listedIds.add(taskId(task));
			}
			listedTasks = listed;
			notSubagentOwnedTaskIds.retainAll(listedIds);
		}

		/**
		 * Records who owns the task that a {@code task_started} line reports. A child agent's command that finishes
		 * restarts that child with a second line for the same task, so the latest line decides.
		 *
		 * @param event the parsed line
		 */
		private void recordTaskStarted(JsonNode event)
		{
			assert event != null;
			String taskId = taskId(event);
			if (taskId.isEmpty())
				return;
			if (event.path("owned_by_subagent").asBoolean(false))
				notSubagentOwnedTaskIds.remove(taskId);
			else
				notSubagentOwnedTaskIds.add(taskId);
		}

		/**
		 * Returns the identifier of a task.
		 *
		 * @param task a task of a {@code background_tasks_changed} line, or a {@code task_started} line
		 * @return the identifier, or an empty string if the task has none
		 */
		private static String taskId(JsonNode task)
		{
			assert task != null;
			return task.path("task_id").asString("");
		}

		/**
		 * Indicates whether every task that the latest {@code background_tasks_changed} line listed is a shell command that
		 * the root started itself, which includes a line that listed no task.
		 *
		 * @return {@code true} if no listed task can start a follow-up reply
		 */
		private boolean listsOnlyRootCommands()
		{
			for (JsonNode task : listedTasks)
			{
				boolean isCommand = task.path("task_type").asString("").equals("local_bash");
				boolean startedByRoot = notSubagentOwnedTaskIds.contains(taskId(task));
				if (!isCommand || !startedByRoot)
					return false;
			}
			return true;
		}
	}

	/**
	 * What one output line means for the turn in progress.
	 */
	public enum LineEffect
	{
		/**
		 * The turn continues.
		 */
		NONE,
		/**
		 * The line ends the turn.
		 */
		TURN_ENDS,
		/**
		 * The line ends a follow-up reply that Claude started for an earlier turn; the turn continues.
		 */
		EARLIER_FOLLOW_UP_ENDS,
		/**
		 * Claude started a reply without having reported its session state, so the turn fails.
		 */
		SESSION_STATE_MISSING
	}

	/**
	 * One entry read from Claude's standard output.
	 *
	 * @param line the output line, or {@code null} when the stream has ended
	 * @param failure the failure that ended the stream, or {@code null} when the stream ended normally or
	 *   {@code line} is present
	 */
	private record OutputLine(String line, IOException failure)
	{
	}
}
