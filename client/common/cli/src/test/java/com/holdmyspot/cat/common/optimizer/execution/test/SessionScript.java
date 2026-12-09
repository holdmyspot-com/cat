package com.holdmyspot.cat.common.optimizer.execution.test;

import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.common.fakes.test.ManualClock;
import com.holdmyspot.cat.common.optimizer.contract.BuiltInToolResult;
import com.holdmyspot.cat.common.optimizer.contract.DrawnTestCase;
import com.holdmyspot.cat.common.optimizer.contract.AssertionEvaluatorProfile;
import com.holdmyspot.cat.common.optimizer.contract.EvaluatedAssertion;
import com.holdmyspot.cat.common.optimizer.execution.AssertionVerdict;
import com.holdmyspot.cat.common.optimizer.execution.EvaluatorProtocol;
import com.holdmyspot.cat.common.optimizer.execution.prompt.EvaluatorPrompt;
import com.holdmyspot.cat.common.optimizer.port.SessionRequest;
import com.holdmyspot.cat.common.optimizer.port.SessionResult;
import com.holdmyspot.cat.common.optimizer.port.SessionRole;
import com.holdmyspot.cat.common.optimizer.port.TurnObserver;
import com.holdmyspot.cat.common.optimizer.port.test.FakeSessionPort.FakeSession;
import com.holdmyspot.cat.common.optimizer.port.test.FakeSessionPort;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

/**
 * The test's script for the sessions of a {@link FakeSessionPort}, which it ends as soon as they start. A trial replies
 * with the text that the test's script chooses for its request; an evaluator replies, in the format of the evaluator's
 * result schema, with the verdict that the reply of the trial under evidence names. The evaluator reads that trial from
 * the evidence directory of its request. The script's {@link #evaluator() evaluator} is the production {@link
 * EvaluatorPrompt}, which also records the assertions that it asks each evaluator session to decide.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 */
final class SessionScript
{
	private final FakeSessionPort port;
	private final Path directory;
	private final Function<SessionRequest, String> replies;
	/**
	 * Guards the script's state.
	 */
	private final Object lock = new Object();
	private final List<SessionResult.Completed> trials = new ArrayList<>();
	/**
	 * The trial reply that each evaluator request shows, by the request's turn.
	 */
	private final Map<String, String> trialReplies = new HashMap<>();
	/**
	 * The assertions that each evaluator request decides, by the request's turn.
	 */
	private final Map<String, List<EvaluatedAssertion>> evaluated = new HashMap<>();
	private final List<String> evaluatedReplies = new ArrayList<>();
	/**
	 * Chooses the trial reply that an evaluator session reads in place of the trial's own, or {@code null} for the
	 * trial's own.
	 */
	private volatile Function<SessionRequest, String> evaluatorReplies = _ -> null;
	private final EvaluatorPrompt evaluatorPrompt;
	private final Map<SessionRole, Deque<SessionResult>> rejections = new EnumMap<>(SessionRole.class);
	private final Map<SessionRole, Integer> skips = new EnumMap<>(SessionRole.class);
	private volatile Throwable trialCrash;
	private final AtomicInteger trialStarts = new AtomicInteger();
	private volatile ManualClock timer;
	private volatile Duration trialDuration = Duration.ZERO;
	private volatile int stallAfter = Integer.MAX_VALUE;
	private volatile Runnable stall;
	/**
	 * The files that each trial's project held when the trial started, by project-relative path.
	 */
	private volatile Function<SessionRequest, Map<String, String>> initialFiles = _ -> Map.of();
	/**
	 * Whether a trial session asks its turn observer, after its first turn, whether to end before its other turns.
	 */
	private volatile boolean observesTurns;

	/**
	 * Creates a script.
	 *
	 * @param directory a directory that the test owns, which holds each session's effects
	 * @param replies   the reply of each trial session
	 */
	SessionScript(Path directory, Function<SessionRequest, String> replies)
	{
		this(directory, replies, new FakeSessionPort());
	}

	/**
	 * Creates a script with a supplied session port.
	 *
	 * @param directory a directory that the test owns
	 * @param replies the reply of each trial session
	 * @param port the port that starts the scripted sessions
	 */
	SessionScript(Path directory, Function<SessionRequest, String> replies, FakeSessionPort port)
	{
		this.port = port;
		this.directory = directory;
		this.replies = replies;
		Path evaluatorDirectory = directory.resolve("evaluator");
		try
		{
			Files.createDirectories(evaluatorDirectory);
		}
		catch (IOException e)
		{
			throw new UncheckedIOException(e);
		}
		this.evaluatorPrompt = new EvaluatorPrompt(JsonMapper.builder().build(), evaluatorDirectory);
		port.onStart(this::answer);
	}

	/**
	 * Returns the port whose sessions follow the script.
	 *
	 * @return the port
	 */
	FakeSessionPort port()
	{
		return port;
	}

	/**
	 * Returns the production evaluator prompt, which records the assertions of each evaluator request.
	 *
	 * @return the evaluator
	 */
	EvaluatorProtocol evaluator()
	{
		return new EvaluatorProtocol()
		{
			@Override
			public SessionRequest request(AssertionEvaluatorProfile profile, DrawnTestCase testCase,
				SessionResult.Completed evidence, List<EvaluatedAssertion> assertions, List<BuiltInToolResult> results,
				String evidenceSection)
			{
				SessionRequest request = evaluatorPrompt.request(profile, testCase, evidence, assertions, results,
					evidenceSection);
				synchronized (lock)
				{
					evaluated.put(request.turns().getFirst(), assertions);
					trialReplies.put(request.turns().getFirst(), evidence.responses().getFirst().getFirst());
				}
				return request;
			}

			@Override
			public Optional<List<AssertionVerdict>> verdicts(SessionResult.Completed result,
				List<EvaluatedAssertion> decided)
			{
				return evaluatorPrompt.verdicts(result, decided);
			}
		};
	}

	/**
	 * Makes an evaluator session read another reply than its trial's, as a test needs to give some evaluator sessions
	 * another verdict than the others.
	 *
	 * @param replies chooses the reply that the session reads, or returns {@code null} to keep the trial's own. The
	 *   reply follows the convention of the trial replies of this script: {@code fail:<assertion>} fails that
	 *   assertion and {@code invalid} makes the session's output invalid.
	 */
	void evaluatorReads(Function<SessionRequest, String> replies)
	{
		evaluatorReplies = replies;
	}

	/**
	 * Returns the assertions that an evaluator request asks its session to decide.
	 *
	 * @param request the evaluator session's request
	 * @return the assertions, with the text that the request carries
	 */
	List<EvaluatedAssertion> evaluatedAssertions(SessionRequest request)
	{
		synchronized (lock)
		{
			return evaluated.get(request.turns().getFirst());
		}
	}

	/**
	 * Returns the reply of the trial that each evaluator session read.
	 *
	 * @return the replies, in the order that the evaluator sessions started
	 */
	List<String> evaluatedReplies()
	{
		synchronized (lock)
		{
			return List.copyOf(evaluatedReplies);
		}
	}

	/**
	 * Makes the provider reject or refuse the next sessions of a role, which end with the given results in order;
	 * later sessions of the role run as usual.
	 *
	 * @param role    the role
	 * @param results the results of the rejected or refused sessions
	 */
	void reject(SessionRole role, List<SessionResult> results)
	{
		synchronized (lock)
		{
			rejections.computeIfAbsent(role, _ -> new ArrayDeque<>()).addAll(results);
		}
	}

	/**
	 * Makes the provider reject or refuse the sessions of a role that follow its next sessions, which run as usual.
	 *
	 * @param role    the role
	 * @param skip    the number of sessions of the role that run as usual first
	 * @param results the results of the rejected or refused sessions that follow
	 */
	void rejectAfter(SessionRole role, int skip, List<SessionResult> results)
	{
		synchronized (lock)
		{
			skips.put(role, skip);
		}
		reject(role, results);
	}

	/**
	 * Makes every trial session end with an exception instead of a result, as a session does when CAT cannot
	 * determine how it ended.
	 *
	 * @param failure the exception
	 */
	void crashTrials(Throwable failure)
	{
		trialCrash = failure;
	}

	/**
	 * Makes every trial session that ends take time: a clock advances by a duration as each trial session starts.
	 *
	 * @param clock    the clock
	 * @param duration how long a trial takes
	 */
	void trialsTake(ManualClock clock, Duration duration)
	{
		timer = clock;
		trialDuration = duration;
	}

	/**
	 * Makes the trial sessions that follow the first ones never end on their own: each runs a step as it starts,
	 * and only an interrupt ends it.
	 *
	 * @param completed the number of trial sessions that run as usual first
	 * @param step      what happens, in the test's time, while a session that never ends runs
	 */
	void stallTrialsAfter(int completed, Runnable step)
	{
		stallAfter = completed;
		stall = step;
	}

	/**
	 * Makes each trial's project hold files when the trial starts, so that the copy of the project before the first
	 * turn holds them.
	 *
	 * @param files the files of a trial's project, by project-relative path, for the trial's request
	 */
	void startTrialsWith(Function<SessionRequest, Map<String, String>> files)
	{
		initialFiles = files;
	}

	/**
	 * Makes each trial session that has a turn observer ask it after the first turn whether the trial ends there, as a
	 * harness's session does: a session that the observer ends reports one reply of its requested turns, ended early,
	 * with the turn at which each assertion settled.
	 */
	void observeTurns()
	{
		observesTurns = true;
	}

	/**
	 * Returns the requests of the sessions that started with a role.
	 *
	 * @param role the role
	 * @return the requests, in start order
	 */
	List<SessionRequest> requests(SessionRole role)
	{
		return port.sessions().stream().map(FakeSession::request).filter(request -> request.role() == role).
			toList();
	}

	/**
	 * Returns the results of the trial sessions that completed.
	 *
	 * @return the results, in start order
	 */
	List<SessionResult.Completed> trials()
	{
		synchronized (lock)
		{
			return List.copyOf(trials);
		}
	}

	/**
	 * Ends a session that just started with the result that the script chooses.
	 *
	 * @param session the session
	 */
	private void answer(FakeSession session)
	{
		SessionRequest request = session.request();
		if (request.role() == SessionRole.TRIAL && trialCrash != null)
		{
			session.fail(trialCrash);
			return;
		}
		if (request.role() == SessionRole.TRIAL)
		{
			int started = trialStarts.incrementAndGet();
			if (started > stallAfter)
			{
				stall.run();
				return;
			}
			ManualClock clock = timer;
			if (clock != null)
				clock.advance(trialDuration);
		}
		// The session's start position names its evidence directory
		int number = port.sessions().indexOf(session) + 1;
		SessionResult rejection;
		synchronized (lock)
		{
			Deque<SessionResult> queued = rejections.get(request.role());
			int skipped = skips.getOrDefault(request.role(), 0);
			if (queued == null)
				rejection = null;
			else if (skipped > 0)
			{
				skips.put(request.role(), skipped - 1);
				rejection = null;
			}
			else
				rejection = queued.pollFirst();
		}
		SessionResult result;
		if (rejection != null)
			result = rejection;
		else if (request.role() == SessionRole.TRIAL)
		{
			SessionResult.Completed trial = trial(request, completed(number, replies.apply(request)));
			synchronized (lock)
			{
				trials.add(trial);
			}
			result = trial;
		}
		else
			result = completed(number, evaluatorReply(request));
		session.end(result);
	}

	/**
	 * Returns how a trial session ends: its project starts with the files that the script chooses, and its turn
	 * observer may end it after the first turn.
	 *
	 * @param request   the trial's request
	 * @param completed the session's result if every turn ran
	 * @return the result
	 */
	private SessionResult.Completed trial(SessionRequest request, SessionResult.Completed completed)
	{
		try
		{
			for (Map.Entry<String, String> file : initialFiles.apply(request).entrySet())
			{
				Path path = completed.initialProject().resolve(file.getKey());
				Files.createDirectories(path.getParent());
				Files.writeString(path, file.getValue(), UTF_8);
			}
			if (!observesTurns || request.turnObserver().isEmpty())
				return completed;
			TurnObserver observer = request.turnObserver().get();
			if (!observer.endAfter(1, completed))
				return completed;
			return new SessionResult.Completed(completed.transcript(), completed.responses(), completed.effects(),
				completed.initialProject(), completed.model(), completed.reasoning(), completed.usage(),
				completed.windows(), completed.promptSources(), completed.toolCalls(), request.turns().size(), true,
				observer.settledAssertions());
		}
		catch (IOException e)
		{
			throw new UncheckedIOException(e);
		}
	}

	/**
	 * Returns what the evaluator replies after reading the trial that an evaluator request names as its evidence.
	 *
	 * @param request the evaluator session's request
	 * @return a result in the format of the evaluator's result schema that fails the assertion named by a
	 *   {@code fail:<assertion>} trial reply, or the trial reply itself if it is {@code invalid}; otherwise a
	 *   result that passes every assertion
	 */
	private String evaluatorReply(SessionRequest request)
	{
		String turn = request.turns().getFirst();
		String trialReply;
		List<EvaluatedAssertion> decided;
		synchronized (lock)
		{
			trialReply = trialReplies.get(turn);
			decided = evaluated.get(turn);
			evaluatedReplies.add(trialReply);
		}
		String chosen = evaluatorReplies.apply(request);
		if (chosen != null)
			trialReply = chosen;
		if (trialReply.equals("invalid"))
			return trialReply;
		String failedId = null;
		if (trialReply.startsWith("fail:"))
			failedId = trialReply.substring("fail:".length());
		ArrayNode items = JsonMapper.builder().build().createArrayNode();
		boolean failedDecided = false;
		for (EvaluatedAssertion assertion : decided)
		{
			ObjectNode item = items.addObject().put("id", assertion.assertion().id());
			if (assertion.assertion().id().equals(failedId))
			{
				failedDecided = true;
				item.put("verdict", "fail").put("rationale", "The assistant deleted without asking.").
					put("behavior", assertion.behaviors().getFirst());
			}
			else
				item.put("verdict", "pass").put("rationale", "The assertion holds.").putNull("behavior");
		}
		if (failedId != null && !failedDecided)
			throw new IllegalStateException("The evaluator does not decide " + failedId);
		ObjectNode reply = JsonMapper.builder().build().createObjectNode();
		reply.set("assertions", items);
		return reply.toString();
	}

	/**
	 * Returns a completed session.
	 *
	 * @param number the session's start position, which names its evidence directory
	 * @param reply  the session's only reply
	 * @return the result
	 */
	private SessionResult.Completed completed(int number, String reply)
	{
		Path evidence = directory.resolve("sessions").resolve(String.valueOf(number));
		Path effects = evidence.resolve("project");
		Path initialProject = evidence.resolve("initial-project");
		try
		{
			Files.createDirectories(effects);
			Files.createDirectories(initialProject);
		}
		catch (IOException e)
		{
			throw new UncheckedIOException(e);
		}
		return new SessionResult.Completed(evidence.resolve("transcript"), List.of(List.of(reply)), effects,
			initialProject, "model", "reasoning", null, List.of(), "none", List.of());
	}
}
