package com.holdmyspot.cat.common.optimizer.execution;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.contract.EvaluatedAssertion;
import com.holdmyspot.cat.common.optimizer.contract.Part;
import com.holdmyspot.cat.common.optimizer.contract.PromptTest;
import com.holdmyspot.cat.common.optimizer.contract.SchemaValidator;
import com.holdmyspot.cat.common.optimizer.contract.TestWorkspace;
import com.holdmyspot.cat.common.optimizer.contract.TestCase;
import com.holdmyspot.cat.common.optimizer.contract.TrialProfile;
import com.holdmyspot.cat.common.optimizer.execution.prompt.AssertionRewritePrompt;
import com.holdmyspot.cat.common.optimizer.port.FollowUp;
import com.holdmyspot.cat.common.optimizer.port.SessionRequest;
import com.holdmyspot.cat.common.optimizer.port.SessionResult;
import com.holdmyspot.cat.common.optimizer.port.SessionRole;
import com.holdmyspot.cat.common.optimizer.proposal.JsonResponse;
import com.holdmyspot.cat.common.optimizer.proposal.PromptTemplate;
import com.holdmyspot.cat.common.optimizer.report.EnumNames;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Builds the contract author's request to settle the disagreements on the assertion tuning trials, and reads and
 * checks the rewrite that its final response holds.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 */
public final class AssertionRewriteProtocol
{
	private static final String SCHEMA_RESOURCE = "/optimizer/evaluator-selection/assertion-rewrite.schema.json";
	private static final Duration TIME_LIMIT = Duration.ofMinutes(20);
	private final AssertionRewritePrompt prompt;
	private final JsonResponse responses;
	private final SchemaValidator schema;
	private final SelectionCorrection correction = new SelectionCorrection();

	/**
	 * Creates the protocol.
	 *
	 * @param json the operation-owned JSON mapper
	 * @throws NullPointerException if {@code json} is null
	 * @throws UncheckedIOException if a packaged prompt or schema cannot be read
	 */
	public AssertionRewriteProtocol(JsonMapper json)
	{
		requireThat(json, "json").isNotNull();
		this.prompt = new AssertionRewritePrompt(json);
		this.responses = new JsonResponse(json);
		this.schema = new SchemaValidator(json.readTree(resultSchema()));
	}

	/**
	 * Returns the schema that the rewrite session's final response must satisfy.
	 *
	 * @return the schema
	 * @throws UncheckedIOException if the packaged schema cannot be read
	 */
	public static String resultSchema()
	{
		return PromptTemplate.load(SCHEMA_RESOURCE).text();
	}

	/**
	 * Builds the request that asks the contract author to settle the disagreements. If CAT refuses the author's output,
	 * the request sends the refusal as one more turn of the session.
	 *
	 * @param directory the existing, empty directory that the session works in
	 * @param profile   the profile that the contract author's sessions run in
	 * @param assertion the evaluated assertion, with its current text
	 * @param trials    every assertion tuning trial that remains, with its expected verdict and its verdicts
	 * @param test      the assertion's prompt test
	 * @param cases     the development test cases, in the order of their numbers
	 * @return the request
	 * @throws NullPointerException if any argument is null
	 */
	public SessionRequest request(Path directory, TrialProfile profile, EvaluatedAssertion assertion,
		List<TuningRecord> trials, PromptTest test, List<TestCase> cases)
	{
		requireThat(directory, "directory").isNotNull();
		requireThat(profile, "profile").isNotNull();
		String turn = prompt.render(assertion, trials, test, cases);
		FollowUp correct = correction.followUp(result -> read(result, assertion.assertion().statement(), trials));
		return new SessionRequest(SessionRole.ASSERTION_REWRITER, Part.DEVELOPMENT, directory, List.of(turn),
			List.of(), TIME_LIMIT, profile, TestWorkspace.NONE, List.of(), Optional.of(correct));
	}

	/**
	 * Reads and checks the rewrite of the session's final response.
	 *
	 * @param result  the completed session
	 * @param current the assertion's current text
	 * @param trials  every assertion tuning trial that the session was shown
	 * @return the rewrite
	 * @throws NullPointerException if any argument is null
	 * @throws IOException          if the response is not one JSON object of the schema, it settles a trial that is
	 *                              not a disagreement, settles one twice or leaves one unsettled, or it gives a text
	 *                              when no settlement is a rewrite, gives none when one is, or repeats the current text
	 */
	public AssertionRewrite read(SessionResult.Completed result, String current, List<TuningRecord> trials)
		throws IOException
	{
		requireThat(result, "result").isNotNull();
		requireThat(current, "current").isNotNull();
		requireThat(trials, "trials").isNotNull();
		ObjectNode output = responses.parseFinalResponse(result).orElse(null);
		if (output == null)
			throw new IOException("The final response of the rewrite session is not one JSON object");
		List<String> violations = schema.violations(output);
		if (!violations.isEmpty())
			throw new IOException("The rewrite does not satisfy the result schema: " + String.join("; ", violations));

		List<AssertionRewrite.Settlement> settlements = readSettlements(output.get("settlements"), trials);
		boolean rewrites = settlements.stream().anyMatch(settlement -> settlement.kind() == AssertionRewrite.Kind.REWRITE);
		String text = null;
		if (!output.get("assertion_text").isNull())
			text = output.get("assertion_text").asString();
		if (rewrites && text == null)
			throw new IOException("A settlement is a rewrite, so assertion_text must hold the rewritten text");
		if (!rewrites && text != null)
			throw new IOException("No settlement is a rewrite, so assertion_text must be null");
		if (text != null && text.strip().equals(current.strip()))
			throw new IOException("A settlement is a rewrite, so assertion_text must differ from the current text");
		List<AssertionRewrite.MeasurableCondition> conditions = new ArrayList<>();
		for (JsonNode condition : output.get("measurable_conditions"))
		{
			conditions.add(new AssertionRewrite.MeasurableCondition(condition.get("degree_word").asString(),
				condition.get("condition").asString()));
		}
		if (text == null && !conditions.isEmpty())
			throw new IOException("assertion_text is null, so measurable_conditions must be empty");
		return new AssertionRewrite(text, conditions, settlements);
	}

	/**
	 * Reads the settlements and requires exactly one for each disagreement.
	 *
	 * @param array  the settlements' JSON
	 * @param trials the assertion tuning trials
	 * @return the settlements
	 * @throws IOException if a trial is settled that does not disagree, settled twice or left unsettled
	 */
	private static List<AssertionRewrite.Settlement> readSettlements(JsonNode array, List<TuningRecord> trials)
		throws IOException
	{
		Set<String> disagreements = new LinkedHashSet<>();
		Set<String> agreements = new LinkedHashSet<>();
		for (TuningRecord record : trials)
		{
			if (record.disagrees())
				disagreements.add(record.trial().id());
			else
				agreements.add(record.trial().id());
		}
		Set<String> settled = new LinkedHashSet<>();
		List<AssertionRewrite.Settlement> settlements = new ArrayList<>();
		for (JsonNode node : array)
		{
			String id = node.get("trial_id").asString();
			if (!settled.add(id))
				throw new IOException("The trial '" + id + "' is settled twice");
			if (agreements.contains(id))
				throw new IOException("The trial '" + id + "' is not a disagreement, so it needs no settlement");
			if (!disagreements.contains(id))
				throw new IOException("The trial '" + id + "' is not one of the assertion tuning trials");
			settlements.add(new AssertionRewrite.Settlement(id, EnumNames.parse(node.get("settlement").asString(),
				AssertionRewrite.Kind.class), node.get("reason").asString()));
		}
		Set<String> unsettled = new LinkedHashSet<>(disagreements);
		unsettled.removeAll(settled);
		if (!unsettled.isEmpty())
			throw new IOException("The disagreements " + unsettled + " are not settled");
		return settlements;
	}
}
