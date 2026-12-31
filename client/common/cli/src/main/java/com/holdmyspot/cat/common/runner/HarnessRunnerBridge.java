package com.holdmyspot.cat.common.runner;

import com.holdmyspot.cat.common.FileReplacer;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.Closeable;
import java.io.IOException;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.FutureTask;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;


/**
 * Forwards line-delimited JSON requests to one persistent harness process and writes each response.
 */
public final class HarnessRunnerBridge
{
	/**
	 * The {@code type} of the record that tells the client the identifier that the harness gave the session.
	 */
	static final String SESSION_ID_RECORD = "session_id";
	/**
	 * The field of {@link #SESSION_ID_RECORD} that holds the identifier.
	 */
	static final String SESSION_ID_FIELD = "session_id";
	/**
	 * How often the heartbeat checks for a quiet turn.
	 */
	private static final Duration HEARTBEAT_PERIOD = Duration.ofSeconds(1);
	/**
	 * How often the request broker of a session looks for the session's launches and their records, the pace at which
	 * a host session's request server looks for its own.
	 */
	private static final Duration REQUEST_SCAN_PERIOD = Duration.ofMillis(100);
	/**
	 * How often the bridge checks a conversation for the asking session's next message.
	 */
	private static final Duration CONVERSATION_POLL = Duration.ofMillis(100);

	/**
	 * Starts one session and serves turn and completion messages until completion. Harness events are written once as
	 * {@code harness_event} responses; the terminal response records the status, error, final assistant response
	 * and every assistant message in order. A turn that fails ends with a {@code turn_failed} response that records
	 * why, and the bridge then fails at its next request, unless the harness keeps running and either the client
	 * interrupted the turn, as Claude Code fails the turn that it was asked to interrupt, or the records are a
	 * conversation's: a failed turn then ends only that turn, so the bridge keeps serving and the next turn continues
	 * the same session. A conversation whose last turn failed fails at {@code complete}.
	 *
	 * @param starter starts the isolated persistent session
	 *
	 * @param input the JSONL client input
	 *
	 * @param output the JSONL client output
	 *
	 * @return the nested session that completed the protocol
	 *
	 * @throws IOException if the bridge protocol, harness, or stream fails
	 */
	public static NestedSession serve(NestedSessionStarter starter, Reader input, Writer output) throws IOException
	{
		return serve(starter, (NestedSessionManager) null, input, output);
	}

	/**
	 * Starts one session and retains the complete JSONL bridge transcript at the requested path.
	 *
	 * @param starter starts the isolated persistent session
	 *
	 * @param input the JSONL client input
	 *
	 * @param output the durable JSONL client-output destination, where nothing lies yet
	 *
	 * @return the nested session that completed the protocol
	 *
	 * @throws IOException if something already lies at {@code output}, or the bridge protocol, harness, or transcript
	 *                     I/O fails
	 */
	public static NestedSession serve(NestedSessionStarter starter, Reader input, Path output) throws IOException
	{
		return serve(starter, (NestedSessionManager) null, input, output);
	}

	/**
	 * Starts one session and serves JSONL messages while applying nested-session lifecycle transitions.
	 * <p>
	 * While a turn writes no response for 30 seconds, the bridge writes a {@code waiting} response with the turn's
	 * {@code quiet_seconds}, and repeats it every 30 seconds while the turn stays quiet.
	 * The session's {@link HarnessRunnerScope} supplies the clock that times the quiet turn and the heartbeat that checks
	 * it.
	 * <p>
	 * When the session serves requests for other sessions, an {@code interrupt} request stops the admission of
	 * requested sessions as soon as the bridge has read the time that it received the request, before anything
	 * that waits, if a turn is active. An {@code interrupt} request that arrives when no turn is active is
	 * ignored, the session keeps serving, and no request is refused. When the turn ends between that check and
	 * the record of the interrupt, the bridge admits requested sessions again at once. An {@code interrupt}
	 * request that arrives during a turn is recorded as {@code interrupted}, with {@code received_at}, the time
	 * of its receipt. The bridge then records {@code admissions_stopped} with {@code stopped_at}, the time that
	 * the admission stopped, and {@code last_admitted_at}, the time of the last admission of a requested
	 * session, which is absent when none was admitted. No session was admitted after {@code received_at} unless
	 * {@code last_admitted_at} is later than it. The bridge stops the requested sessions that were admitted
	 * until then at the same time as it interrupts the turn, not before, and records {@code session_stopped}
	 * with {@code request_id} and {@code stopped_at} for each one. The next turn admits requested sessions
	 * again. Times are in the session's clock.
	 *
	 * @param starter starts the isolated persistent session
	 *
	 * @param manager the nested-session manager, or {@code null} when the caller owns lifecycle transitions
	 *
	 * @param input the JSONL client input
	 *
	 * @param output the JSONL client output
	 *
	 * @return the nested session that completed the protocol
	 *
	 * @throws IOException if the bridge protocol, harness, lifecycle, or stream fails,
	 *                     or the session changed a read-only copy of the target of a project link outside it
	 */
	public static NestedSession serve(NestedSessionStarter starter, NestedSessionManager manager, Reader input,
		Writer output) throws IOException
	{
		return serve(starter, manager, input, output, null, null).session();
	}

	/**
	 * Serves a bridge with optional requested-session ownership.
	 *
	 * @param starter starts the parent session
	 * @param manager the lifecycle manager
	 * @param input the bridge input
	 * @param output the bridge output
	 * @param options the runner options, null when the caller does not serve the session as a runner
	 * @param requestedStarter starts child runners, null only when no request broker starts
	 * @return the parent nested session and whether its runner suspended
	 * @throws IOException if the bridge or a request broker fails,
	 *                     or the session changed a read-only copy of the target of a project link outside it
	 */
	private static ServedSession serve(NestedSessionStarter starter, NestedSessionManager manager, Reader input,
		Writer output, HarnessRunnerOptions options, RequestedSessionStarter requestedStarter) throws IOException
	{
		requireThat(starter, "starter").isNotNull();
		requireThat(input, "input").isNotNull();
		requireThat(output, "output").isNotNull();
		if (options == null || options.conversation() == null)
			return serve(starter, manager, input, output, options, requestedStarter, null);
		// The folder is checked before the session starts
		try (Conversation conversation = Conversation.open(options.conversation()))
		{
			// However the session ends, the asking session learns that no further turn_end comes
			String status = "failed";
			try
			{
				ServedSession nestedSession = serve(starter, manager, input, conversation.childWriter(output), options,
					requestedStarter, conversation);
				status = "completed";
				return nestedSession;
			}
			finally
			{
				conversation.end(status);
			}
		}
	}

	/**
	 * Serves a bridge with optional requested-session ownership, reading its records from {@code input} or from a
	 * conversation.
	 *
	 * @param starter starts the parent session
	 * @param manager the lifecycle manager
	 * @param input the bridge input when {@code conversation} is null
	 * @param output the bridge output
	 * @param options the runner options, null when the caller does not serve the session as a runner
	 * @param requestedStarter starts child runners, null only when no request broker starts
	 * @param conversation the conversation whose messages are the bridge's records, or null to read {@code input}
	 * @return the parent nested session and whether its runner suspended
	 * @throws IOException if the bridge or a request broker fails,
	 *                     or the session changed a read-only copy of the target of a project link outside it
	 */
	private static ServedSession serve(NestedSessionStarter starter, NestedSessionManager manager, Reader input,
		Writer output, HarnessRunnerOptions options, RequestedSessionStarter requestedStarter,
		Conversation conversation) throws IOException
	{
		NestedSession nestedSession = null;
		boolean completed = false;
		String suspension = null;
		int turnNumber = 0;
		FutureTask<Void> activeTurn = null;
		// The thread of the last turn that started, which may still write the nested session after the turn is stopped
		Thread activeTurnThread = null;
		CountDownLatch activeTurnStarted = null;
		// Set once the client interrupts the active turn
		AtomicBoolean activeTurnInterrupted = new AtomicBoolean();
		AtomicBoolean transcriptRecorded = new AtomicBoolean();
		AtomicBoolean harnessSessionRecorded = new AtomicBoolean();
		// A nested session in a slot is fed by its server, which sends the complete record unless it ends first. A nested
		// session whose server ended before the nested session did records no end, so that its harness session can
		// continue.
		boolean recordsEnd = true;
		// A runner that resumes a nested session records no end until its harness reports the nested session's harness
		// session, so that a session that the harness cannot continue stays retained
		boolean resumes = options != null && options.resumeSlot() != null && manager != null;
		boolean tracksTurnCheckpoints = manager != null && manager.tracksTurnCheckpoints();
		// A conversation stays open after a turn fails while the harness keeps running, so that the asking session can
		// send the next turn once the cause is gone, such as a usage limit that resets
		boolean continueAfterFailedTurn = conversation != null || (options != null && options.continueAfterFailedTurn());
		// The records of a conversation come from a session that plays the user, so nothing scores each turn's reply and
		// a turn need not wait for the harness's background work, which would hold the asking session's next message back
		TurnMode turnMode;
		if (continueAfterFailedTurn)
			turnMode = TurnMode.CONVERSATION;
		else
			turnMode = TurnMode.STANDARD;
		// Why the last turn failed, if the bridge kept serving after it failed
		AtomicReference<IOException> failedTurn = new AtomicReference<>();
		// The time of the last admission of a requested session, if the broker has admitted one
		AtomicReference<Instant> lastAdmittedAt = new AtomicReference<>();
		try
		{
			try (LiveNestedSession session = starter.start();
				ClientOutput client = ClientOutput.open(session, output);
				SessionRequestBroker broker = requestBroker(session, manager, options, requestedStarter,
					lastAdmittedAt);
				InterruptStops interruptStops = new InterruptStops())
			{
				try
				{
					nestedSession = session.nestedSession();
					if (manager != null)
						manager.markIdle(nestedSession);
					ObjectNode started = event(session.scope(), "started");
					if (resumes)
					{
						// The resumed session's turns continue after the last turn that ended
						turnNumber = manager.turnNumber(nestedSession);
						started.put("resumed", true);
					}
					client.write(started);
					recordHarnessSession(session, manager, client, harnessSessionRecorded);
					try (BufferedReader lines = lines(session, input, conversation))
					{
						String line = lines.readLine();
						while (line != null)
						{
							JsonNode request = read(session.scope(), line);
							String type = requiredText(request, "type");
							if (type.equals("turn"))
							{
								awaitActiveTurn(activeTurn);
								// An interrupt stopped admissions for the turn that it ended, not for the turns that follow
								if (broker != null)
									broker.resumeAdmissions();
								failedTurn.set(null);
								String prompt = requiredText(request, "prompt");
								int currentTurn = turnNumber + 1;
								CountDownLatch turnStarted = new CountDownLatch(1);
								AtomicBoolean turnInterrupted = new AtomicBoolean();
								// An interrupt that this thread reads next must stop this turn even if the turn's thread has not
								// yet sent it to the harness
								session.prepareTurn();
								client.startTurn();
								activeTurn = new FutureTask<>(session.duringTurn(() ->
								{
									try
									{
										turnStarted.countDown();
										HarnessProcessResult result;
										boolean recoverableEvidence = true;
										try
										{
											if (tracksTurnCheckpoints)
												manager.recordTurnInProgress(session.nestedSession(), currentTurn);
											if (manager != null)
												manager.markWorking(session.nestedSession());
											result = session.sendTurn(prompt, harnessEvent ->
											{
												if (manager != null)
													manager.appendTurnEvent(session.nestedSession(), currentTurn, harnessEvent);
												forwardHarnessEvent(session, client, harnessEvent);
												recordSessionTranscript(session, client, transcriptRecorded);
												recordHarnessSession(session, manager, client, harnessSessionRecorded);
											}, turnMode);
											recordSessionTranscript(session, client, transcriptRecorded);
											recordHarnessSession(session, manager, client, harnessSessionRecorded);
											if (manager != null)
												manager.writeTurnOutput(session.nestedSession(), currentTurn, result);
											if (manager != null && result.terminal())
												manager.recordTurnEnded(session.nestedSession(), currentTurn);
											if (!result.completed())
												throw harnessTurnFailure(result, session.processIsAlive());
											// The requester reads the copy once it reads this turn's response
											if (options != null && options.turnCopy() != null)
											{
												Path evidence = session.nestedSession().directory();
												if (tracksTurnCheckpoints && options.sessionTranscripts() &&
													!turnInterrupted.get())
												{
													try
													{
													evidence = captureRetainedTurn(session, currentTurn,
														Optional.ofNullable(options.resultProjectLinks()));
													}
													catch (IOException _)
													{
														// The ordinary results copy can still serve this turn. Recovery
														// cannot use it as a complete prefix.
														recoverableEvidence = false;
													}
												}
											// A requester replaces a link in a copy of its own, while this copy lies in a
											// folder that the requesting session can write, so a link there is reported
											ResultsCopy.requireNoLinkedTurnFolder(options.turnCopy());
											if (options.resultProjectLinks() == null ||
												!evidence.equals(session.nestedSession().directory()))
													ResultsCopy.copyTurn(evidence, options.turnCopy());
												else
													ResultsCopy.copyTurn(evidence, options.turnCopy(), options.resultProjectLinks());
											}
										}
										catch (IOException | RuntimeException e)
										{
											TerminalHarnessTurnFailure terminalFailure = terminalHarnessFailure(e);
											if (terminalFailure != null)
												persistTerminalFailure(manager, session, currentTurn, terminalFailure);
											if (broker != null)
												broker.stopChildren(requestId -> recordSessionStopped(session, client, requestId));
											reportTurnFailure(session, client, e);
											if (session.processIsAlive())
											{
												// The interrupt ended only this turn, and the harness serves the next one
												if (turnInterrupted.get())
												{
													if (manager != null)
													{
														if (terminalFailure == null)
															manager.recordTurnEnded(session.nestedSession(), currentTurn);
														manager.markIdle(session.nestedSession());
													}
													return null;
												}
												// The turn failed, and the harness serves the next one. The conversation's end still reports
												// the failure if no later turn replaces it.
												if (continueAfterFailedTurn)
												{
													failedTurn.set(asIoException(e));
													if (manager != null)
														manager.markIdle(session.nestedSession());
													return null;
												}
											}
											throw e;
										}
										if (manager != null)
											manager.markIdle(session.nestedSession());
										ObjectNode response = event(session.scope(), "turn_completed");
										response.put("exit_code", result.exitCode());
										response.put("error", result.standardError());
										response.put("assistant_response", result.assistantResponse());
										ArrayNode reply = response.putArray("assistant_messages");
										for (String message : result.assistantMessages())
											reply.add(message);
										if (tracksTurnCheckpoints && recoverableEvidence && !turnInterrupted.get())
										{
											String replyJson = session.scope().json().writer().without(SerializationFeature.INDENT_OUTPUT).
												writeValueAsString(response);
											manager.recordTurnCompleted(session.nestedSession(), currentTurn, replyJson);
										}
										client.endTurn(response);
										return null;
									}
									finally
									{
										client.endTurn();
									}
								}));
								activeTurnThread = Thread.ofPlatform().start(activeTurn);
								activeTurnStarted = turnStarted;
								activeTurnInterrupted = turnInterrupted;
								turnNumber = currentTurn;
							}
							else if (type.equals("steer"))
							{
								if (!client.turnActive())
									throw new IOException("Bridge has no active turn to steer");
								awaitRequestedTurnStart(request, activeTurnStarted);
								session.steer(requiredText(request, "prompt"));
								client.write(event(session.scope(), "steered"));
							}
							else if (type.equals("interrupt"))
							{
								// The time of receipt is read before anything that can wait, so that the 15 seconds that bound an
								// interrupt are measured from it
								Instant received = session.scope().clock().instant();
								// The session's commands may still ask for sessions, and nothing that waits for the client or for
								// the turn may come between the receipt and the refusal of their requests. An interrupt that
								// finds no turn to stop is ignored, and the session keeps serving, so it refuses no request: a
								// stray interrupt must not stop a session that a background driver is serving. The flag is read
								// without waiting for the output.
								long stoppedRound = 0;
								Instant admissionsStoppedAt = null;
								Instant lastAdmitted = null;
								boolean stoppedHere = false;
								if (broker != null && client.turnActive())
								{
									stoppedHere = true;
									stoppedRound = broker.stopAdmissions();
									admissionsStoppedAt = session.scope().clock().instant();
									lastAdmitted = lastAdmittedAt.get();
								}
								// A client cannot know whether its interrupt reaches the bridge before or after the turn ends. Once the
								// turn has ended there is nothing to stop, so the request is ignored, the admissions that the
								// check above stopped resume, and the session keeps serving.
								boolean interruptedTurn = false;
								if (client.turnActive())
								{
									awaitRequestedTurnStart(request, activeTurnStarted);
									activeTurnInterrupted.set(true);
									// The record precedes the end of the turn that it stops, so a client can tell which turn the
									// interrupt ended
									ObjectNode interrupted = event(session.scope(), "interrupted").
										put("received_at", received.toString());
									if (client.writeInTurn(interrupted))
									{
										interruptedTurn = true;
										if (broker != null)
										{
											// Neither the interrupt nor the record waits for the requested sessions to stop, which takes
											// as long as the slowest of them needs. The stop covers the sessions admitted until now, not
											// those that the next turn admits.
											ObjectNode admissionsStopped = event(session.scope(), "admissions_stopped").
												put("stopped_at", admissionsStoppedAt.toString());
											if (lastAdmitted != null)
												admissionsStopped.put("last_admitted_at", lastAdmitted.toString());
											client.write(admissionsStopped);
											long round = stoppedRound;
											interruptStops.start(() -> broker.stopChildren(round, requestId ->
												recordSessionStopped(session, client, requestId)));
										}
										session.interrupt();
									}
								}
								if (!interruptedTurn && stoppedHere)
									broker.resumeAdmissions();
							}
							else if (type.equals("complete"))
							{
								awaitActiveTurn(activeTurn);
								IOException lastFailure = failedTurn.get();
								if (lastFailure != null)
									throw lastFailure;
								client.write(event(session.scope(), "completed"));
								completed = true;
								break;
							}
							else if (type.equals("suspend"))
							{
								if (!tracksTurnCheckpoints || options == null || options.slotId() == null ||
									options.turnCopy() == null || !options.sessionTranscripts() ||
									conversation != null || !manager.claimedStartup(nestedSession))
								{
									throw new IOException("Suspending a session requires a managed slot with retained " +
										"turn evidence");
								}
								awaitActiveTurn(activeTurn);
								JsonNode expected = request.path("completed_turns");
								if (request.size() != 2 || !expected.isInt() || turnNumber < 1 ||
									expected.intValue() != turnNumber || failedTurn.get() != null ||
									!harnessSessionRecorded.get() ||
									!RetainedTrialPrefix.validates(nestedSession.directory(), turnNumber))
								{
									throw new IOException("The session has no ready checkpoint for the requested turn count");
								}
								ObjectNode response = event(session.scope(), "suspended").put("completed_turns", turnNumber);
								suspension = session.scope().json().writer().without(SerializationFeature.INDENT_OUTPUT).
									writeValueAsString(response);
								completed = true;
								break;
							}
							else
								throw new IOException("Unsupported bridge message type: " + type);
							line = lines.readLine();
						}
					}
					// Input that ends without complete means that the requester has gone away, so no one reads the rest of
					// the turn: the failure below stops it instead of waiting for it
					if (!completed)
					{
						if (options != null && options.slotId() != null)
							recordsEnd = false;
						throw new IOException("Bridge input ended without a complete message");
					}
				}
				catch (IOException | RuntimeException e)
				{
					// Interrupt the turn first, so that closing the session does not close the harness under a turn that can
					// still end by itself
					stopTurn(activeTurn);
					throw e;
				}
			}
			if (manager != null && suspension == null)
				manager.markCompleted(nestedSession);
			if (suspension != null)
			{
				output.write(suspension + "\n");
				output.flush();
			}
		return new ServedSession(nestedSession, suspension != null);
		}
		catch (IOException e)
		{
			// The nested session's end must follow the turn's last write to it
			endTurn(activeTurn, activeTurnThread);
			if (manager != null && nestedSession != null && recordsEnd && (!resumes || harnessSessionRecorded.get()))
			{
				String diagnostic = e.getMessage();
				if (diagnostic == null)
					diagnostic = e.getClass().getSimpleName();
				manager.fail(nestedSession, diagnostic);
				throw e;
			}
			throw e;
		}
		finally
		{
			// The caller may remove the nested session once the bridge returns, so the turn must have stopped writing to it
			endTurn(activeTurn, activeTurnThread);
		}
	}

	/**
	 * Captures the same latest-turn evidence for the requester and any later recovery. Codex's observer uses the
	 * root native rollout as well as the runner's events.
	 *
	 * @param session the running nested session
	 * @param turn the completed turn number
	 * @param links the selected project directory whose link declarations the snapshot carries
	 * @return the private snapshot directory
	 * @throws IOException if the turn evidence cannot be captured
	 */
	private static Path captureRetainedTurn(LiveNestedSession session, int turn, Optional<Path> links)
		throws IOException
	{
		Optional<String> nativeRoot = Optional.empty();
		if (session.nestedSession().harness().equals("codex"))
		{
			Path transcript = session.sessionTranscript().orElseThrow(() ->
				new IOException("The finished Codex turn has no native transcript"));
			nativeRoot = Optional.of(transcript.getFileName().toString());
		}
		return RetainedTrialPrefix.capture(session.nestedSession().directory(), turn, nativeRoot, links);
	}

	/**
	 * Returns the bridge's records as lines.
	 *
	 * @param session      the live harness session, whose scope paces the checks for a conversation's next message
	 * @param input        the bridge input when {@code conversation} is null
	 * @param conversation the conversation whose messages are the bridge's records, or null to read {@code input}
	 * @return the lines
	 */
	private static BufferedReader lines(LiveNestedSession session, Reader input, Conversation conversation)
	{
		if (conversation == null)
			return new BufferedReader(input);
		return new BufferedReader(conversation.records(session.scope().waiting().every(CONVERSATION_POLL)));
	}

	/**
	 * Interrupts a turn that is still running.
	 *
	 * @param turn the last turn that started, or {@code null} if none started
	 */
	private static void stopTurn(FutureTask<Void> turn)
	{
		if (turn != null)
			turn.cancel(true);
	}

	/**
	 * Interrupts a turn that is still running and waits for its thread to end, so that the turn no longer writes the
	 * nested session. Call it only once the session is closed, which ends a turn that waits for the harness.
	 *
	 * @param turn   the last turn that started, or {@code null} if none started
	 * @param thread the thread of {@code turn}, or {@code null} if none started
	 */
	private static void endTurn(FutureTask<Void> turn, Thread thread)
	{
		stopTurn(turn);
		if (thread == null)
			return;
		try
		{
			thread.join();
		}
		catch (InterruptedException _)
		{
			// The bridge's caller is stopping it, and the turn has already been asked to end
			Thread.currentThread().interrupt();
		}
	}

	/**
	 * Tells the client that the active turn failed, so that it stops waiting for the turn's {@code turn_completed}
	 * response. Unless the harness keeps running and the bridge keeps serving after the turn, the bridge reports the
	 * same failure again when it receives its next request.
	 *
	 * @param session the live harness session
	 * @param client  the bridge's output
	 * @param failure why the turn failed
	 */
	private static void reportTurnFailure(LiveNestedSession session, ClientOutput client, Exception failure)
	{
		assert failure != null;
		String error = failure.getMessage();
		if (error == null || error.isBlank())
			error = failure.getClass().getSimpleName();
		try
		{
			client.endTurn(event(session.scope(), "turn_failed").put("error", error));
		}
		catch (IOException e)
		{
			failure.addSuppressed(e);
		}
	}

	/**
	 * Returns a turn's failure as the {@code IOException} that the bridge reports.
	 *
	 * @param failure why the turn failed
	 * @return {@code failure} if it is an {@code IOException}; otherwise a failure that it causes
	 */
	private static IOException asIoException(Exception failure)
	{
		if (failure instanceof IOException io)
			return io;
		return new IOException("Active harness turn failed", failure);
	}

	/**
	 * Waits for the active turn so a later bridge request observes its terminal outcome.
	 *
	 * @param activeTurn the active turn, or {@code null} when none was started
	 *
	 * @throws IOException if the turn failed or this thread was interrupted
	 */
	private static void awaitActiveTurn(Future<?> activeTurn) throws IOException
	{
		if (activeTurn == null)
			return;
		try
		{
			activeTurn.get();
		}
		catch (InterruptedException e)
		{
			Thread.currentThread().interrupt();
			throw new IOException("Interrupted while waiting for the active harness turn", e);
		}
		catch (ExecutionException e)
		{
			Throwable cause = e.getCause();
			if (cause instanceof IOException failure)
				throw failure;
			throw new IOException("Active harness turn failed", cause);
		}
	}

	/**
	 * Waits for the currently submitted turn only when a test explicitly requests an active-turn control point.
	 *
	 * @param request the steering or interruption request
	 *
	 * @param turnStarted the current turn's start signal
	 *
	 * @throws IOException if the requested control point is unsupported or the wait is interrupted
	 */
	private static void awaitRequestedTurnStart(JsonNode request, CountDownLatch turnStarted) throws IOException
	{
		assert request != null;
		if (!request.has("after"))
			return;
		if (!"turn_started".equals(requiredText(request, "after")))
			throw new IOException("Unsupported bridge control point: " + requiredText(request, "after"));
		if (turnStarted == null)
			throw new IOException("Bridge has no submitted turn start to await");
		try
		{
			turnStarted.await();
		}
		catch (InterruptedException e)
		{
			Thread.currentThread().interrupt();
			throw new IOException("Interrupted while waiting for the active harness turn to start", e);
		}
	}

	/**
	 * Starts one managed session and retains the complete JSONL bridge transcript at the requested path. The bridge
	 * creates the transcript itself: it writes nothing where a file or a link already lies, a link to nothing included.
	 *
	 * @param starter starts the isolated persistent session
	 *
	 * @param manager the nested-session manager, or {@code null} when the caller owns lifecycle transitions
	 *
	 * @param input the JSONL client input
	 *
	 * @param output the durable JSONL client-output destination, where nothing lies yet
	 *
	 * @return the nested session that completed the protocol
	 *
	 * @throws IOException if something already lies at {@code output}, if the bridge protocol, harness, lifecycle, or
	 *                     transcript I/O fails, or the session changed a read-only copy of the target of a project link
	 *                     outside it
	 */
	public static NestedSession serve(NestedSessionStarter starter, NestedSessionManager manager, Reader input,
		Path output) throws IOException
	{
		requireThat(output, "output").isNotNull();
		Path parent = output.toAbsolutePath().normalize().getParent();
		if (parent == null)
			throw new IOException("Bridge transcript has no parent directory: " + output);
		Files.createDirectories(parent);
		try (Writer transcript = transcriptWriter(OutputTranscript.create(output)))
		{
			return serve(starter, manager, input, transcript);
		}
	}

	/**
	 * Starts one managed session and directs its JSONL transcript and receipt to the destinations that a runner's
	 * options request.
	 * <p>
	 * When the options name an output file, the transcript goes there instead of to {@code output}, as
	 * {@link HarnessRunnerOptions#output()} describes. When they also name a receipt, the bridge writes a receipt that
	 * names the nested session's retained project and that transcript, then prunes the nested session's runtime files.
	 *
	 * @param starter starts the isolated persistent session
	 *
	 * @param manager the nested-session manager
	 *
	 * @param options the runner's parsed options
	 *
	 * @param json the operation-owned JSON mapper that writes the receipt
	 *
	 * @param replacer replaces the receipt
	 *
	 * @param input the JSONL client input
	 *
	 * @param output the JSONL client output when the options name no output file
	 *
	 * @return the nested session that completed the protocol
	 *
	 * @throws IOException if the options' output file cannot take the transcript, the bridge protocol, harness,
	 *                     lifecycle, transcript or receipt I/O fails, or the session changed a read-only copy of the
	 *                     target of a project link outside it
	 */
	public static NestedSession serve(NestedSessionStarter starter, NestedSessionManager manager,
		HarnessRunnerOptions options, JsonMapper json, FileReplacer replacer, Reader input, Writer output)
		throws IOException
	{
		return serve(starter, manager, options, json, replacer, input, output, null);
	}

	/**
	 * Serves a managed bridge with requested child sessions, then writes its retained-evidence receipt. The bridge
	 * reads its records from the options' input file when they name one, from their {@link Conversation} when they
	 * name one, and from {@code input} otherwise. A conversation also receives the bridge's records, and its last line,
	 * however the session ends, is {@code {"ended": "completed"}} when the bridge completed and
	 * {@code {"ended": "failed"}} otherwise.
	 * <p>
	 * The manager's project copy leaves out the files that the project's Git ignore rules ignore if the options say so,
	 * as {@link NestedSessionManager#skipGitignored(boolean)} describes.
	 *
	 * @param starter starts the parent session
	 * @param manager the lifecycle manager
	 * @param options runner options
	 * @param json the receipt mapper
	 * @param replacer replaces the receipt
	 * @param input the bridge input when the options name no input file
	 * @param output the bridge output when no output path is requested
	 * @param requestedStarter starts requested child runners
	 * @return the completed nested session
	 * @throws IOException if the options' output file cannot take the transcript, bridge execution or evidence
	 *                     publication fails, or the session changed a read-only copy of the target of a project link
	 *                     outside it
	 */
	public static NestedSession serve(NestedSessionStarter starter, NestedSessionManager manager,
		HarnessRunnerOptions options, JsonMapper json, FileReplacer replacer, Reader input, Writer output,
		RequestedSessionStarter requestedStarter)
		throws IOException
	{
		requireThat(manager, "manager").isNotNull();
		requireThat(options, "options").isNotNull();
		requireThat(json, "json").isNotNull();
		requireThat(replacer, "replacer").isNotNull();
		manager.skipGitignored(options.skipGitignored());
		if (options.input() != null)
		{
			try (Reader records = Files.newBufferedReader(options.input(), StandardCharsets.UTF_8))
			{
				return serveRecords(starter, manager, options, json, replacer, records, output, requestedStarter);
			}
		}
		return serveRecords(starter, manager, options, json, replacer, input, output, requestedStarter);
	}

	/**
	 * Serves a managed bridge from one record source, then writes its retained-evidence receipt. A suspended
	 * session keeps the runtime files needed to continue its harness session.
	 *
	 * @param starter          starts the parent session
	 * @param manager          the lifecycle manager
	 * @param options          runner options
	 * @param json             the receipt mapper
	 * @param replacer         replaces the receipt
	 * @param input            the bridge's records
	 * @param output           the bridge output when no output path is requested
	 * @param requestedStarter starts requested child runners
	 * @return the completed nested session
	 * @throws IOException if bridge execution or evidence publication fails,
	 *                     or the session changed a read-only copy of the target of a project link outside it
	 */
	private static NestedSession serveRecords(NestedSessionStarter starter, NestedSessionManager manager,
		HarnessRunnerOptions options, JsonMapper json, FileReplacer replacer, Reader input, Writer output,
		RequestedSessionStarter requestedStarter) throws IOException
	{
		if (options.output() == null)
			return serve(starter, manager, input, output, options, requestedStarter).session();
		ServedSession served;
		Path parent = options.output().toAbsolutePath().getParent();
		Files.createDirectories(parent);
		OutputStream file;
		// A request server gives the runner that it starts in a slot a response folder that holds no transcript, so
		// anything at the path of that runner's transcript was put there by something else and stays
		if (options.slotId() == null)
			file = OutputTranscript.open(options.output());
		else
			file = OutputTranscript.create(options.output());
		try (Writer transcript = transcriptWriter(file))
		{
			served = serve(starter, manager, input, transcript, options, requestedStarter);
		}
		NestedSession nestedSession = served.session();
		if (options.receipt() != null)
		{
			List<Path> sessionTranscripts = List.of();
			if (options.sessionTranscripts())
				sessionTranscripts = sessionTranscripts(nestedSession);
			NestedSessionReceipt.write(json, replacer, options.receipt(), nestedSession, options.output(),
				sessionTranscripts);
			if (!served.suspended())
				manager.pruneRuntime(nestedSession);
		}
		return nestedSession;
	}

	/**
	 * Returns the writer of a bridge transcript.
	 *
	 * @param file the transcript's stream, which closing the writer closes
	 * @return the UTF-8 writer of the transcript, which fails on a character that UTF-8 cannot encode
	 */
	private static Writer transcriptWriter(OutputStream file)
	{
		return new BufferedWriter(new OutputStreamWriter(file, StandardCharsets.UTF_8.newEncoder()));
	}

	/**
	 * The outcome of serving one nested session's input stream.
	 *
	 * @param session the parent nested session
	 * @param suspended whether the runner retained a ready checkpoint for continuation
	 */
	private record ServedSession(NestedSession session, boolean suspended)
	{
	}

	/**
	 * Starts request discovery for a session whose runner gave it access to session requests, so that each runner
	 * launch that the session's commands make is answered, with a refusal when the options allow no session request.
	 * The broker looks for launches and their records every {@link #REQUEST_SCAN_PERIOD}, apart from the heartbeat.
	 *
	 * @param session the parent session
	 * @param manager the nested session's lifecycle manager, which is not null when {@code options} is not null
	 * @param options runner options, null when the caller does not serve the session as a runner
	 * @param starter starts child runners
	 * @param lastAdmittedAt receives the time of each admission of a requested session
	 * @return the started broker, or null if {@code options} is null or the session's nested session has no requests
	 *         directory
	 * @throws NullPointerException if the broker starts and {@code starter} is null
	 * @throws IOException          if the broker cannot state the nested session's limits
	 */
	private static SessionRequestBroker requestBroker(LiveNestedSession session, NestedSessionManager manager,
		HarnessRunnerOptions options, RequestedSessionStarter starter, AtomicReference<Instant> lastAdmittedAt)
		throws IOException
	{
		if (options == null || !Files.isDirectory(SessionRequestAccess.requestsDirectory(session.nestedSession())))
			return null;
		requireThat(starter, "requestedStarter").isNotNull();
		SessionRequestBroker broker = new SessionRequestBroker(session.nestedSession(), manager, options,
			session.catPlugin().orElse(null), session.ownerPolicy().orElse(null), starter);
		try
		{
			// Set before the broker starts, so that no admission goes unrecorded
			broker.onAdmission(() -> lastAdmittedAt.set(session.scope().clock().instant()));
			if (options.resumeSlot() != null)
				broker.endUnanswered();
			broker.start(session.scope().tickerEvery(REQUEST_SCAN_PERIOD));
		}
		catch (IOException | RuntimeException e)
		{
			try
			{
				broker.close();
			}
			catch (IOException suppressed)
			{
				e.addSuppressed(suppressed);
			}
			throw e;
		}
		return broker;
	}

	/**
	 * Prevents construction of utility class instances.
	 */
	private HarnessRunnerBridge()
	{
	}

	/**
	 * Persists a provider-reported terminal failure without replacing that failure if persistence itself fails.
	 *
	 * @param manager the nested session manager, or null when the session is unmanaged
	 * @param session the live nested session
	 * @param turnNumber the terminal turn number
	 * @param failure the provider-reported terminal failure
	 */
	private static void persistTerminalFailure(NestedSessionManager manager, LiveNestedSession session, int turnNumber,
		TerminalHarnessTurnFailure failure)
	{
		if (manager == null)
			return;
		try
		{
			manager.writeTurnOutput(session.nestedSession(), turnNumber, failure.result());
			manager.recordTurnEnded(session.nestedSession(), turnNumber);
		}
		catch (IOException | RuntimeException persistFailure)
		{
			failure.addSuppressed(persistFailure);
		}
	}

	/**
	 * Returns whether a caught exception contains a provider-reported terminal turn result.
	 *
	 * @param failure the caught exception
	 * @return the typed terminal failure, or null when it is an ordinary exception
	 */
	private static TerminalHarnessTurnFailure terminalHarnessFailure(Exception failure)
	{
		if (failure instanceof TerminalHarnessTurnFailure terminalFailure)
			return terminalFailure;
		return null;
	}

	/**
	 * Converts a harness turn that ended without a terminal result into the bridge's caller-visible failure.
	 *
	 * @param result the completed harness turn result
	 * @param harnessRuns indicates whether the harness process is still alive
	 *
	 * @return the failure that preserves the harness exit status and safe diagnostic, or, if the harness runs, its
	 *   own description of the failure
	 */
	private static IOException harnessTurnFailure(HarnessProcessResult result, boolean harnessRuns)
	{
		assert result != null;
		// A harness that still runs names why it failed the turn, such as a usage limit, in its own words
		if (harnessRuns && !result.standardError().isBlank())
			return new IOException("The harness failed the turn and keeps running: " + result.standardError().strip());
		String diagnostic = "Harness process ended before completing the requested turn (exit status " +
			result.exitCode() + ")";
		if (!result.standardError().isBlank())
			diagnostic += "; inspect the retained turn stderr artifact for details";
		return new IOException(diagnostic);
	}

	/**
	 * Parses one JSONL request.
	 *
	 * @param scope the live session scope
	 *
	 * @param line the request line
	 *
	 * @return the parsed object
	 *
	 * @throws IOException if the line is not a JSON object
	 */
	private static JsonNode read(HarnessRunnerScope scope, String line) throws IOException
	{
		assert scope != null;
		assert line != null;
		try
		{
			JsonNode result = scope.json().readTree(line);
			if (!result.isObject())
				throw new IOException("Bridge message must be a JSON object");
			return result;
		}
		catch (JacksonException e)
		{
			throw new IOException("Invalid bridge JSON", e);
		}
	}

	/**
	 * Gets a required non-blank string property.
	 *
	 * @param object the request object
	 *
	 * @param name the property name
	 *
	 * @return the property value
	 *
	 * @throws IOException if the property is absent or invalid
	 */
	private static String requiredText(JsonNode object, String name) throws IOException
	{
		assert object != null;
		assert name != null;
		JsonNode value = object.path(name);
		if (!value.isString() || value.stringValue().isBlank())
			throw new IOException("Bridge message requires a non-blank " + name);
		return value.stringValue();
	}

	/**
	 * Writes the record that tells the client when a requested session was stopped.
	 *
	 * @param session   the live harness session whose clock reads the time
	 * @param client    the JSONL client output
	 * @param requestId the identifier of the request that started the session
	 * @throws IOException if client output fails
	 */
	private static void recordSessionStopped(LiveNestedSession session, ClientOutput client, String requestId)
		throws IOException
	{
		assert session != null;
		assert client != null;
		assert requestId != null;
		client.write(event(session.scope(), "session_stopped").put("request_id", requestId).
			put("stopped_at", session.scope().clock().instant().toString()));
	}

	/**
	 * Creates a bridge response object.
	 *
	 * @param scope the live session scope
	 *
	 * @param type the response type
	 *
	 * @return the response object
	 */
	private static ObjectNode event(HarnessRunnerScope scope, String type)
	{
		assert scope != null;
		assert type != null;
		return scope.json().createObjectNode().put("type", type);
	}

	/**
	 * Writes one harness event before its enclosing turn reaches completion.
	 *
	 * @param session the live harness session
	 *
	 * @param client the JSONL client output
	 *
	 * @param harnessEvent the raw harness event line
	 *
	 * @throws IOException if client output fails
	 */
	private static void forwardHarnessEvent(LiveNestedSession session, ClientOutput client, String harnessEvent)
		throws IOException
	{
		assert session != null;
		assert client != null;
		assert harnessEvent != null;
		ObjectNode response = event(session.scope(), "harness_event");
		response.put("event", harnessEvent);
		client.write(response);
	}

	/**
	 * Tells the client, once and as soon as the session's native transcript is known, where the harness writes it.
	 *
	 * @param session the live harness session
	 *
	 * @param client the JSONL client output
	 *
	 * @param recorded whether the record was written already
	 *
	 * @throws IOException if client output fails
	 */
	private static void recordSessionTranscript(LiveNestedSession session, ClientOutput client, AtomicBoolean recorded)
		throws IOException
	{
		assert session != null;
		assert client != null;
		assert recorded != null;
		if (recorded.get())
			return;
		Optional<Path> transcript = session.sessionTranscript();
		if (transcript.isEmpty() || !recorded.compareAndSet(false, true))
			return;
		ObjectNode response = event(session.scope(), "session_transcript");
		response.put("path", transcript.get().toString());
		client.write(response);
	}

	/**
	 * Records the identifier that the harness gave its session in the nested session's manifest, once the harness has
	 * reported it, and tells the client the identifier in a {@code session_id} record, once per session.
	 *
	 * @param session  the session
	 * @param manager  the nested session's lifecycle manager, or {@code null} if the caller does not own the nested
	 *                 session
	 * @param client   the client
	 * @param recorded indicates whether the identifier was recorded already
	 * @throws IOException if the nested session recorded another identifier, or the record cannot be written
	 */
	private static void recordHarnessSession(LiveNestedSession session, NestedSessionManager manager, ClientOutput client,
		AtomicBoolean recorded) throws IOException
	{
		assert session != null;
		assert client != null;
		assert recorded != null;
		if (recorded.get())
			return;
		Optional<String> id = session.harnessSessionId();
		if (id.isEmpty())
			return;
		// A nested session that records another session refuses this one before the session counts as recorded
		if (manager != null)
			manager.recordHarnessSession(session.nestedSession(), id.get());
		if (!recorded.compareAndSet(false, true))
			return;
		ObjectNode response = event(session.scope(), SESSION_ID_RECORD);
		response.put(SESSION_ID_FIELD, id.get());
		client.write(response);
	}

	/**
	 * Lists the copies of the session transcripts that a nested session kept, in name order.
	 *
	 * @param nestedSession the completed nested session
	 *
	 * @return the copies, none if the nested session kept no directory of them
	 *
	 * @throws IOException if the directory cannot be listed
	 */
	private static List<Path> sessionTranscripts(NestedSession nestedSession) throws IOException
	{
		assert nestedSession != null;
		Path directory = nestedSession.sessionTranscripts();
		if (!Files.isDirectory(directory))
			return List.of();
		try (Stream<Path> files = Files.list(directory))
		{
			return files.sorted().toList();
		}
	}

	/**
	 * Stops requested sessions after an interrupt, each stop on its own thread, and waits for the stops when it is
	 * closed.
	 * <p>
	 * <b>Thread Safety:</b> This class is not thread-safe; only the bridge's own thread uses it.
	 */
	private static final class InterruptStops implements Closeable
	{
		private final List<FutureTask<Void>> stops = new ArrayList<>();

		/**
		 * A stop of requested sessions.
		 */
		@FunctionalInterface
		interface Stop
		{
			/**
			 * Stops the sessions.
			 *
			 * @throws IOException if a session cannot be stopped
			 */
			void run() throws IOException;
		}

		/**
		 * Runs a stop on its own thread.
		 *
		 * @param stop the stop
		 */
		void start(Stop stop)
		{
			assert stop != null;
			FutureTask<Void> task = new FutureTask<>(() ->
			{
				stop.run();
				return null;
			});
			stops.add(task);
			Thread.ofPlatform().name("stop-requested-sessions").start(task);
		}

		/**
		 * Waits for every stop to end.
		 *
		 * @throws IOException if a stop failed or the wait was interrupted
		 */
		@Override
		public void close() throws IOException
		{
			IOException failed = null;
			for (FutureTask<Void> task : stops)
			{
				IOException failure;
				try
				{
					task.get();
					continue;
				}
				catch (ExecutionException e)
				{
					if (e.getCause() instanceof IOException cause)
						failure = cause;
					else
						failure = new IOException(e.getCause().getMessage(), e.getCause());
				}
				catch (InterruptedException e)
				{
					Thread.currentThread().interrupt();
					failure = new IOException("Interrupted while waiting for the requested sessions to stop", e);
				}
				if (failed == null)
					failed = failure;
				else
					failed.addSuppressed(failure);
			}
			if (failed != null)
				throw failed;
		}
	}

	/**
	 * The bridge's JSONL output to its client. While a turn writes no response for {@link #QUIET_INTERVAL}, it tells
	 * the client that the turn is still running, and repeats that every {@link #QUIET_INTERVAL}.
	 * <p>
	 * <b>Thread Safety:</b> This class is thread-safe.
	 */
	private static final class ClientOutput implements Closeable
	{
		/**
		 * How long a turn stays quiet before the client is told that it is still running.
		 */
		private static final Duration QUIET_INTERVAL = Duration.ofSeconds(30);
		/**
		 * Guards the output and the turn's timing.
		 */
		private final Object lock = new Object();
		private final HarnessRunnerScope scope;
		private final Writer output;
		private final Clock clock;
		/**
		 * Indicates whether a turn has been submitted and has not yet ended. Changed only while holding {@link #lock},
		 * so that no {@code waiting} response follows {@code turn_completed}, and read without it, so that a request
		 * does not wait for a response that is being written.
		 */
		private volatile boolean turnActive;
		/**
		 * When the active turn started or last wrote a response other than {@code waiting}.
		 */
		private Instant lastResponse;
		/**
		 * When the next {@code waiting} response is due if the turn stays quiet.
		 */
		private Instant nextWaiting;
		/**
		 * Stops the heartbeat.
		 */
		private Closeable heartbeat;

		/**
		 * Creates the output.
		 *
		 * @param scope  the live session scope
		 * @param output the JSONL client output
		 * @param clock  measures how long a turn has been quiet
		 */
		private ClientOutput(HarnessRunnerScope scope, Writer output, Clock clock)
		{
			this.scope = scope;
			this.output = output;
			this.clock = clock;
		}

		/**
		 * Creates the output of a session and starts its heartbeat. The session's scope supplies the clock that
		 * measures how long a turn has been quiet and the heartbeat that runs the check.
		 *
		 * @param session the live harness session
		 * @param output  the JSONL client output
		 * @return the output
		 */
		static ClientOutput open(LiveNestedSession session, Writer output)
		{
			assert session != null;
			assert output != null;
			ClientOutput client = new ClientOutput(session.scope(), output, session.scope().clock());
			client.heartbeat = session.scope().tickerEvery(HEARTBEAT_PERIOD).start(() ->
			{
				try
				{
					client.reportQuietTurn();
				}
				catch (IOException _)
				{
					// The client's output has failed; the bridge reports that failure at its next response.
				}
			});
			return client;
		}

		/**
		 * Writes one response.
		 *
		 * @param event the response
		 * @throws IOException if output fails
		 */
		void write(ObjectNode event) throws IOException
		{
			assert event != null;
			synchronized (lock)
			{
				writeLine(event);
				lastResponse = clock.instant();
				nextWaiting = lastResponse.plus(QUIET_INTERVAL);
			}
		}

		/**
		 * Writes one response while a turn is active, so that it precedes the turn's {@code turn_completed} or
		 * {@code turn_failed} response.
		 *
		 * @param event the response
		 * @return {@code false} if no turn is active, in which case nothing is written
		 * @throws IOException if output fails
		 */
		boolean writeInTurn(ObjectNode event) throws IOException
		{
			assert event != null;
			synchronized (lock)
			{
				if (!turnActive)
					return false;
				write(event);
				return true;
			}
		}

		/**
		 * Records that a turn was submitted.
		 */
		void startTurn()
		{
			synchronized (lock)
			{
				lastResponse = clock.instant();
				nextWaiting = lastResponse.plus(QUIET_INTERVAL);
				turnActive = true;
			}
		}

		/**
		 * Ends the active turn and then writes its {@code turn_completed} or {@code turn_failed} response. A client may
		 * send an interrupt as soon as it reads that response, before the turn's thread returns, so the turn ends first
		 * and the interrupt finds no active turn.
		 *
		 * @param event the response
		 * @throws IOException if output fails
		 */
		void endTurn(ObjectNode event) throws IOException
		{
			assert event != null;
			synchronized (lock)
			{
				turnActive = false;
				write(event);
			}
		}

		/**
		 * Records that the active turn has ended, whether or not it completed.
		 */
		void endTurn()
		{
			synchronized (lock)
			{
				turnActive = false;
			}
		}

		/**
		 * Indicates whether a turn has been submitted and has not yet ended.
		 *
		 * @return {@code true} if a turn is active
		 */
		boolean turnActive()
		{
			return turnActive;
		}

		/**
		 * Writes a {@code waiting} response if the active turn has been quiet for another {@link #QUIET_INTERVAL}.
		 *
		 * @throws IOException if output fails
		 */
		void reportQuietTurn() throws IOException
		{
			synchronized (lock)
			{
				if (!turnActive)
					return;
				Instant now = clock.instant();
				if (now.isBefore(nextWaiting))
					return;
				ObjectNode waiting = event(scope, "waiting");
				waiting.put("quiet_seconds", Duration.between(lastResponse, now).toSeconds());
				writeLine(waiting);
				while (!nextWaiting.isAfter(now))
					nextWaiting = nextWaiting.plus(QUIET_INTERVAL);
			}
		}

		/**
		 * Writes and flushes one JSONL line.
		 *
		 * @param event the response
		 * @throws IOException if output fails
		 */
		private void writeLine(ObjectNode event) throws IOException
		{
			output.write(scope.json().writer().without(SerializationFeature.INDENT_OUTPUT).writeValueAsString(event));
			output.write('\n');
			output.flush();
		}

		@Override
		public void close() throws IOException
		{
			heartbeat.close();
		}
	}
}
