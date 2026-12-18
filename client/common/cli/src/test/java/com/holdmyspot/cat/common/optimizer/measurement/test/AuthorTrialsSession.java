package com.holdmyspot.cat.common.optimizer.measurement.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.contract.RoleAgentResolution;
import com.holdmyspot.cat.common.optimizer.contract.TrialProfile;
import com.holdmyspot.cat.common.optimizer.port.FollowUp;
import com.holdmyspot.cat.common.optimizer.port.RateLimitWindow;
import com.holdmyspot.cat.common.optimizer.port.SessionHandle;
import com.holdmyspot.cat.common.optimizer.port.SessionPort;
import com.holdmyspot.cat.common.optimizer.port.SessionRequest;
import com.holdmyspot.cat.common.optimizer.port.SessionResult;
import com.holdmyspot.cat.common.optimizer.port.TokenUsage;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ExecutionException;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Runs one evaluator trials author session as selection runs it and measures it: the request's profile is replaced by
 * the contract author's agent, the session is timed on the monotonic clock, and its final answer is checked by the
 * request's own correction follow-up, which reads the trials the way that selection reads them.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 */
public final class AuthorTrialsSession
{
	private final JsonMapper json;

	/**
	 * Creates a runner.
	 *
	 * @param json the JSON mapper
	 * @throws NullPointerException if {@code json} is null
	 */
	public AuthorTrialsSession(JsonMapper json)
	{
		requireThat(json, "json").isNotNull();
		this.json = json;
	}

	/**
	 * Runs a session and measures it.
	 *
	 * @param port    the port, which resolves the contract author's agent
	 * @param request the request that the evaluator trials protocol built, with its correction follow-up
	 * @param context what the run fixes for the session
	 * @return the session's row
	 * @throws NullPointerException     if an argument is null
	 * @throws IllegalArgumentException if the request has no follow-up
	 * @throws IOException              if the agent cannot be resolved or the session cannot start
	 * @throws InterruptedException     if the thread is interrupted while the session runs; the session is asked to
	 *                                  stop
	 */
	public AuthorSessionRow run(SessionPort port, SessionRequest request, RunContext context)
		throws IOException, InterruptedException
	{
		requireThat(port, "port").isNotNull();
		requireThat(request, "request").isNotNull();
		requireThat(context, "context").isNotNull();
		requireThat(request.followUp(), "request.followUp()").isPresent();
		TrialProfile effective = port.effectiveProfile(request);
		String agent = port.roleAgent(request).map(RoleAgentResolution::agent).orElse("");
		SessionSetup setup = new SessionSetup(request.profile(), effective, agent,
			sha256(request.turns().getFirst()));
		SessionRequest started = request.withProfile(effective);
		Instant startedAt = Instant.now();
		long start = System.nanoTime();
		SessionHandle handle = port.start(started);
		SessionResult result;
		try
		{
			result = handle.completion().toCompletableFuture().get();
		}
		catch (ExecutionException e)
		{
			result = new SessionResult.Failed(String.valueOf(e.getCause()), List.of());
		}
		catch (InterruptedException e)
		{
			handle.interrupt();
			throw e;
		}
		long duration = System.nanoTime() - start;
		SessionMeasure measure;
		if (result instanceof SessionResult.Completed completed)
			measure = completed(request, completed, handle, startedAt, duration);
		else
		{
			measure = new SessionMeasure(startedAt, duration, SessionOutcome.NOT_COMPLETED, false, reason(result), 0, 0,
				handle.usage(), "", windows(result));
		}
		return new AuthorSessionRow(context, setup, measure);
	}

	/**
	 * Measures a completed session.
	 *
	 * @param request   the request
	 * @param completed the result
	 * @param handle    the session's handle
	 * @param startedAt when the session started
	 * @param duration  the session's duration in nanoseconds
	 * @return the measure
	 */
	private SessionMeasure completed(SessionRequest request, SessionResult.Completed completed, SessionHandle handle,
		Instant startedAt, long duration)
	{
		boolean correction = completed.responses().size() > request.turns().size();
		String answer = "";
		if (!completed.responses().isEmpty() && !completed.responses().getLast().isEmpty())
			answer = completed.responses().getLast().getLast();
		FollowUp check = request.followUp().orElseThrow();
		SessionOutcome outcome;
		String refusal;
		try
		{
			Optional<String> correctionTurn = check.next(completed);
			if (correctionTurn.isEmpty())
			{
				outcome = SessionOutcome.ACCEPTED;
				refusal = "";
			}
			else
			{
				outcome = SessionOutcome.REFUSED;
				refusal = correctionTurn.get().strip();
			}
		}
		catch (UncheckedIOException e)
		{
			outcome = SessionOutcome.REFUSED;
			refusal = String.valueOf(e.getCause().getMessage());
		}
		Optional<TokenUsage> usage = Optional.ofNullable(completed.usage()).or(handle::usage);
		String model = "";
		if (completed.model() != null)
			model = completed.model();
		return new SessionMeasure(startedAt, duration, outcome, correction, refusal, trialCount(answer),
			answer.getBytes(StandardCharsets.UTF_8).length, usage, model, completed.windows());
	}

	/**
	 * Returns the number of trials in an answer.
	 *
	 * @param answer the final answer
	 * @return the length of its {@code trials} array, or 0 if the answer is not a JSON object with one
	 */
	private int trialCount(String answer)
	{
		try
		{
			JsonNode trials = json.readTree(answer).path("trials");
			if (trials.isArray())
				return trials.size();
			return 0;
		}
		catch (JacksonException _)
		{
			return 0;
		}
	}

	/**
	 * Returns why a session did not complete.
	 *
	 * @param result the result
	 * @return the reason
	 */
	private static String reason(SessionResult result)
	{
		return switch (result)
		{
			case SessionResult.Failed failed -> "failed: " + failed.reason();
			case SessionResult.LaunchRefused refused -> "launch refused: " + refused.reason();
			case SessionResult.RateLimited limited -> "rate limited: " + limited.hold();
			case SessionResult.Refused refused -> "refused by the harness: " + refused.hold();
			case SessionResult.Interrupted _ -> "interrupted";
			case SessionResult.Completed _ -> throw new IllegalArgumentException("The session completed");
		};
	}

	/**
	 * Returns the rate-limit windows of a result.
	 *
	 * @param result the result
	 * @return the windows
	 */
	private static List<RateLimitWindow> windows(SessionResult result)
	{
		return switch (result)
		{
			case SessionResult.Failed failed -> failed.windows();
			case SessionResult.LaunchRefused refused -> refused.windows();
			case SessionResult.RateLimited limited -> limited.windows();
			case SessionResult.Refused refused -> refused.windows();
			case SessionResult.Interrupted interrupted -> interrupted.windows();
			case SessionResult.Completed completed -> completed.windows();
		};
	}

	/**
	 * Returns the hexadecimal SHA-256 digest of a text in UTF-8.
	 *
	 * @param text the text
	 * @return the digest
	 */
	public static String sha256(String text)
	{
		try
		{
			MessageDigest digest = MessageDigest.getInstance("SHA-256");
			return HexFormat.of().formatHex(digest.digest(text.getBytes(StandardCharsets.UTF_8)));
		}
		catch (NoSuchAlgorithmException e)
		{
			throw new AssertionError(e);
		}
	}
}
