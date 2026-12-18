package com.holdmyspot.cat.common.optimizer.measurement.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.contract.TrialProfile;
import com.holdmyspot.cat.common.optimizer.port.RateLimitWindow;
import com.holdmyspot.cat.common.optimizer.port.TokenUsage;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * One evaluator trials author session of the measurement: one line of the driver's {@code rows.jsonl} and one row of
 * the report's table.
 *
 * @param context what the run fixed for the session
 * @param setup   how the session was started
 * @param measure what the session cost and how it ended
 */
public record AuthorSessionRow(RunContext context, SessionSetup setup, SessionMeasure measure)
{
	private static final String USAGE = "usage";

	/**
	 * Creates a row.
	 *
	 * @param context what the run fixed for the session
	 * @param setup   how the session was started
	 * @param measure what the session cost and how it ended
	 * @throws NullPointerException if an argument is null
	 */
	public AuthorSessionRow
	{
		requireThat(context, "context").isNotNull();
		requireThat(setup, "setup").isNotNull();
		requireThat(measure, "measure").isNotNull();
	}

	/**
	 * Returns the fields whose value the session left unknown, so that a dry run can show that every field of the
	 * report is filled. A refusal counts as missing only if the session was not accepted.
	 *
	 * @return the JSON names of the missing fields, in the order of the row
	 */
	public List<String> missingFields()
	{
		List<String> missing = new ArrayList<>();
		if (context.catCommit().isBlank())
			missing.add("cat_commit");
		if (context.harnessVersion().isBlank())
			missing.add("harness_version");
		if (setup.agent().isBlank())
			missing.add("agent");
		if (setup.promptSha256().isBlank())
			missing.add("prompt_sha256");
		if (measure.outcome() != SessionOutcome.ACCEPTED && measure.refusal().isBlank())
			missing.add("refusal");
		if (measure.usage().isEmpty())
			missing.add(USAGE);
		if (measure.model().isBlank())
			missing.add("model");
		return missing;
	}

	/**
	 * Returns the row as a JSON object.
	 *
	 * @param json the JSON mapper
	 * @return the object
	 * @throws NullPointerException if {@code json} is null
	 */
	public ObjectNode toJson(JsonMapper json)
	{
		requireThat(json, "json").isNotNull();
		ObjectNode node = json.createObjectNode();
		node.put("harness", context.harness());
		node.put("arm", context.arm().arm());
		node.put("pair", context.pair());
		node.put("cat_commit", context.catCommit());
		node.put("harness_version", context.harnessVersion());
		node.put("concurrency", context.concurrency());
		node.put("paid", context.paid());
		node.put("requested_model", setup.requested().model());
		node.put("requested_effort", setup.requested().effort());
		node.put("effective_model", setup.effective().model());
		node.put("effective_effort", setup.effective().effort());
		node.put("agent", setup.agent());
		node.put("prompt_sha256", setup.promptSha256());
		node.put("started_at", measure.startedAt().toString());
		node.put("duration_nanos", measure.durationNanos());
		node.put("outcome", measure.outcome().name().toLowerCase(Locale.ROOT));
		node.put("correction_turn", measure.correctionTurn());
		node.put("refusal", measure.refusal());
		node.put("trial_count", measure.trialCount());
		node.put("answer_bytes", measure.answerBytes());
		if (measure.usage().isPresent())
		{
			TokenUsage usage = measure.usage().get();
			node.putObject(USAGE).put("input", usage.input()).put("cached_input", usage.cachedInput()).
				put("output", usage.output()).put("reasoning_output", usage.reasoningOutput());
		}
		else
			node.putNull(USAGE);
		node.put("model", measure.model());
		ArrayNode windows = node.putArray("windows");
		for (RateLimitWindow window : measure.windows())
		{
			windows.addObject().put("utilization", window.utilization()).
				put("resets_at", window.resetsAt().toString());
		}
		return node;
	}

	/**
	 * Reads a row that {@link #toJson(JsonMapper)} wrote.
	 *
	 * @param node the object
	 * @return the row
	 * @throws NullPointerException     if {@code node} is null
	 * @throws IllegalArgumentException if a property is missing or invalid
	 */
	public static AuthorSessionRow read(JsonNode node)
	{
		requireThat(node, "node").isNotNull();
		RunContext context = new RunContext(text(node, "harness"), TrialFormat.fromArm(text(node, "arm")),
			node.path("pair").asInt(), text(node, "cat_commit"), text(node, "harness_version"),
			node.path("concurrency").asInt(), node.path("paid").asBoolean());
		SessionSetup setup = new SessionSetup(
			new TrialProfile(text(node, "requested_model"), text(node, "requested_effort")),
			new TrialProfile(text(node, "effective_model"), text(node, "effective_effort")), text(node, "agent"),
			text(node, "prompt_sha256"));
		Optional<TokenUsage> usage = Optional.empty();
		JsonNode tokens = node.path(USAGE);
		if (tokens.isObject())
		{
			usage = Optional.of(new TokenUsage(tokens.path("input").asLong(), tokens.path("cached_input").asLong(),
				tokens.path("output").asLong(), tokens.path("reasoning_output").asLong()));
		}
		List<RateLimitWindow> windows = new ArrayList<>();
		for (JsonNode window : node.path("windows"))
		{
			windows.add(new RateLimitWindow(window.path("utilization").asDouble(),
				Instant.parse(text(window, "resets_at"))));
		}
		SessionMeasure measure = new SessionMeasure(Instant.parse(text(node, "started_at")),
			node.path("duration_nanos").asLong(), SessionOutcome.valueOf(text(node, "outcome").toUpperCase(Locale.ROOT)),
			node.path("correction_turn").asBoolean(), text(node, "refusal"), node.path("trial_count").asInt(),
			node.path("answer_bytes").asLong(), usage, text(node, "model"), windows);
		return new AuthorSessionRow(context, setup, measure);
	}

	/**
	 * Returns a text property.
	 *
	 * @param node the object
	 * @param name the property's name
	 * @return the text
	 * @throws IllegalArgumentException if the property is missing or not text
	 */
	private static String text(JsonNode node, String name)
	{
		JsonNode value = node.path(name);
		if (!value.isString())
			throw new IllegalArgumentException("The row has no text property " + name + ": " + node);
		return value.asString();
	}
}
