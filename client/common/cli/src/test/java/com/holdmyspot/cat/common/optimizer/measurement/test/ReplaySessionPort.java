package com.holdmyspot.cat.common.optimizer.measurement.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.port.FollowUp;
import com.holdmyspot.cat.common.optimizer.port.RateLimitWindow;
import com.holdmyspot.cat.common.optimizer.port.SessionRequest;
import com.holdmyspot.cat.common.optimizer.port.SessionResult;
import com.holdmyspot.cat.common.optimizer.port.TokenUsage;
import com.holdmyspot.cat.common.optimizer.port.test.FakeSessionPort;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * A session port that starts no harness: each session answers from a script, the scripts taken in turn, and is asked
 * the turns that the request's follow-up chooses, as a session runner asks them. A driver's dry run uses it in place
 * of the harness's port.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 */
public final class ReplaySessionPort extends FakeSessionPort
{
	private final List<Script> scripts;
	private final AtomicInteger next = new AtomicInteger();

	/**
	 * What one replayed session answers.
	 *
	 * @param answers the final message of each turn, in order; the session ends when the follow-up asks for a turn
	 *                that has no answer
	 * @param usage   the tokens that the session reports
	 * @param model   the model that the session reports
	 * @param windows the rate-limit windows that the session reports
	 * @param failure the reason that the session fails without completing, or empty if it completes
	 */
	public record Script(List<String> answers, Optional<TokenUsage> usage, String model,
		List<RateLimitWindow> windows, Optional<String> failure)
	{
		/**
		 * Creates a script.
		 *
		 * @param answers the final message of each turn
		 * @param usage   the tokens that the session reports
		 * @param model   the model that the session reports
		 * @param windows the rate-limit windows that the session reports
		 * @param failure the reason that the session fails, or empty
		 * @throws NullPointerException     if an argument is null
		 * @throws IllegalArgumentException if a completing script has no answer
		 */
		public Script
		{
			requireThat(answers, "answers").isNotNull();
			requireThat(usage, "usage").isNotNull();
			requireThat(model, "model").isNotNull();
			requireThat(windows, "windows").isNotNull();
			requireThat(failure, "failure").isNotNull();
			if (failure.isEmpty())
				requireThat(answers, "answers").isNotEmpty();
			answers = List.copyOf(answers);
			windows = List.copyOf(windows);
		}

		/**
		 * Returns a script whose session fails without completing.
		 *
		 * @param reason the reason that the session reports
		 * @return the script
		 * @throws NullPointerException if {@code reason} is null
		 */
		public static Script failing(String reason)
		{
			return new Script(List.of(), Optional.empty(), "", List.of(), Optional.of(reason));
		}

		/**
		 * Reads a script from a recorded selection session: the record format of CAT's selection, whose
		 * {@code responses} hold each turn's messages, or a file of the same form that a dry run writes.
		 *
		 * @param json   the JSON mapper
		 * @param record the record file
		 * @return the script, which answers each turn with the turn's last message
		 * @throws NullPointerException if an argument is null
		 * @throws IOException          if the file cannot be read or holds no responses
		 */
		public static Script read(JsonMapper json, Path record) throws IOException
		{
			requireThat(json, "json").isNotNull();
			JsonNode root = json.readTree(Files.readString(record));
			List<String> answers = new ArrayList<>();
			for (JsonNode turn : root.path("responses"))
			{
				if (!turn.isArray() || turn.isEmpty())
					throw new IOException("A turn of " + record + " has no message");
				answers.add(turn.get(turn.size() - 1).asString());
			}
			if (answers.isEmpty())
				throw new IOException(record + " holds no responses");
			Optional<TokenUsage> usage = Optional.empty();
			JsonNode tokens = root.path("usage");
			if (tokens.isObject())
			{
				usage = Optional.of(new TokenUsage(tokens.path("input").asLong(), tokens.path("cached_input").asLong(),
					tokens.path("output").asLong(), tokens.path("reasoning_output").asLong()));
			}
			List<RateLimitWindow> windows = new ArrayList<>();
			for (JsonNode window : root.path("windows"))
			{
				windows.add(new RateLimitWindow(window.path("utilization").asDouble(),
					Instant.parse(window.path("resets_at").asString())));
			}
			String model = "";
			if (root.path("model").isString())
				model = root.get("model").asString();
			return new Script(answers, usage, model, windows, Optional.empty());
		}
	}

	/**
	 * Creates a port.
	 *
	 * @param scripts the scripts, which the sessions take in turn, starting again after the last
	 * @throws NullPointerException     if {@code scripts} is null
	 * @throws IllegalArgumentException if {@code scripts} is empty
	 */
	public ReplaySessionPort(List<Script> scripts)
	{
		requireThat(scripts, "scripts").isNotEmpty();
		this.scripts = List.copyOf(scripts);
		onStart(this::play);
	}

	/**
	 * Plays the next script in a session.
	 *
	 * @param session the session
	 */
	private void play(FakeSession session)
	{
		Script script = scripts.get(Math.floorMod(next.getAndIncrement(), scripts.size()));
		session.reportWindows(script.windows());
		script.usage().ifPresent(session::reportUsage);
		if (script.failure().isPresent())
		{
			session.end(new SessionResult.Failed(script.failure().get(), script.windows()));
			return;
		}
		SessionRequest request = session.request();
		List<List<String>> responses = new ArrayList<>();
		for (int i = 0; i < request.turns().size() && i < script.answers().size(); ++i)
			responses.add(List.of(script.answers().get(i)));
		try
		{
			if (request.followUp().isPresent())
			{
				FollowUp followUp = request.followUp().get();
				for (int i = 0; i < followUp.maxTurns() && responses.size() < script.answers().size(); ++i)
				{
					Optional<String> turn = followUp.next(completed(request, responses, script));
					if (turn.isEmpty())
						break;
					responses.add(List.of(script.answers().get(responses.size())));
				}
			}
			session.end(completed(request, responses, script));
		}
		catch (RuntimeException e)
		{
			session.fail(e);
		}
	}

	/**
	 * Returns the result of a session after its latest turn.
	 *
	 * @param request   the session's request
	 * @param responses the responses so far
	 * @param script    the session's script
	 * @return the result
	 */
	private static SessionResult.Completed completed(SessionRequest request, List<List<String>> responses,
		Script script)
	{
		Path source = request.source();
		int requested = Math.max(request.turns().size(), responses.size());
		boolean endedEarly = requested > responses.size();
		return new SessionResult.Completed(source, responses, source, source, script.model(), null,
			script.usage().orElse(null), script.windows(), "none", List.of(), requested, endedEarly, Map.of());
	}
}
