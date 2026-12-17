package com.holdmyspot.cat.common.optimizer.execution;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.contract.EvaluatedAssertion;
import com.holdmyspot.cat.common.optimizer.contract.Part;
import com.holdmyspot.cat.common.optimizer.contract.PromptTest;
import com.holdmyspot.cat.common.optimizer.contract.SchemaValidator;
import com.holdmyspot.cat.common.optimizer.contract.TestCase;
import com.holdmyspot.cat.common.optimizer.contract.TestWorkspace;
import com.holdmyspot.cat.common.optimizer.contract.TrialProfile;
import com.holdmyspot.cat.common.optimizer.execution.prompt.RefusalAnalysisPrompt;
import com.holdmyspot.cat.common.optimizer.execution.prompt.RefusalAnalysisPrompt.RefusalEvidence;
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
import java.util.List;
import java.util.Optional;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Builds the evaluator refusal analyst's request to find why CAT refused assertion evaluators' answers, and reads and
 * checks the analysis that its final response holds.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 */
public final class RefusalAnalysisProtocol
{
	private static final String SCHEMA_RESOURCE = "/optimizer/evaluator-selection/refusal-analysis.schema.json";
	private static final Duration TIME_LIMIT = Duration.ofMinutes(20);
	private final RefusalAnalysisPrompt prompt;
	private final JsonResponse responses;
	private final SchemaValidator schema;
	private final SelectionCorrection correction = new SelectionCorrection();

	/**
	 * Where an analysis places the cause of refused answers.
	 */
	public enum CauseLocation
	{
		/**
		 * The assertion's tuned text, which CAT can repair.
		 */
		TUNED_TEXT,
		/**
		 * The evaluator prompt or its template.
		 */
		EVALUATOR_PROMPT,
		/**
		 * The evaluator trial that the evaluator read.
		 */
		TRIAL,
		/**
		 * Anywhere else, such as the model.
		 */
		OTHER
	}

	/**
	 * The analysis of refused answers.
	 *
	 * @param location      where the cause sits
	 * @param cause         the cause
	 * @param evidence      what shows the cause
	 * @param candidateText the replacement for the part that holds the cause
	 */
	public record RefusalAnalysis(CauseLocation location, String cause, String evidence, String candidateText)
	{
		/**
		 * Creates an analysis.
		 *
		 * @param location      where the cause sits
		 * @param cause         the cause
		 * @param evidence      what shows the cause
		 * @param candidateText the replacement for the part that holds the cause
		 * @throws NullPointerException if any argument is null
		 */
		public RefusalAnalysis
		{
			requireThat(location, "location").isNotNull();
			requireThat(cause, "cause").isNotNull();
			requireThat(evidence, "evidence").isNotNull();
			requireThat(candidateText, "candidateText").isNotNull();
		}

		/**
		 * Returns the analysis in the form that the analyst returned it.
		 *
		 * @param json the JSON mapper
		 * @return the analysis
		 * @throws NullPointerException if {@code json} is null
		 */
		public ObjectNode toJson(JsonMapper json)
		{
			requireThat(json, "json").isNotNull();
			return json.createObjectNode().
				put("cause_location", EnumNames.lowerCase(location)).
				put("cause", cause).
				put("evidence", evidence).
				put("candidate_text", candidateText);
		}
	}

	/**
	 * Creates the protocol.
	 *
	 * @param json the operation-owned JSON mapper
	 * @throws NullPointerException if {@code json} is null
	 * @throws UncheckedIOException if a packaged prompt or schema cannot be read
	 */
	public RefusalAnalysisProtocol(JsonMapper json)
	{
		requireThat(json, "json").isNotNull();
		this.prompt = new RefusalAnalysisPrompt(json);
		this.responses = new JsonResponse(json);
		this.schema = new SchemaValidator(json.readTree(resultSchema()));
	}

	/**
	 * Returns the schema that the analyst's final response must satisfy.
	 *
	 * @return the schema
	 * @throws UncheckedIOException if the packaged schema cannot be read
	 */
	public static String resultSchema()
	{
		return PromptTemplate.load(SCHEMA_RESOURCE).text();
	}

	/**
	 * Builds the request that asks the analyst for the analysis. If CAT refuses the analyst's output, the request sends
	 * the refusal as one more turn of the session.
	 *
	 * @param directory    the existing, empty directory that the session works in
	 * @param profile      the profile that the analyst's session runs in
	 * @param assertion    the evaluated assertion, with the text that the refused answers decided
	 * @param rubric       the rubric that the evaluator prompt gives for the assertion
	 * @param decisionRule the decision rule that the evaluator prompt gives for the assertion
	 * @param test         the assertion's prompt test
	 * @param cases        the development test cases
	 * @param evidence     why CAT asks, and the refused answers
	 * @return the request
	 * @throws NullPointerException if any argument is null
	 */
	public SessionRequest request(Path directory, TrialProfile profile, EvaluatedAssertion assertion, String rubric,
		String decisionRule, PromptTest test, List<TestCase> cases, RefusalEvidence evidence)
	{
		requireThat(directory, "directory").isNotNull();
		requireThat(profile, "profile").isNotNull();
		String turn = prompt.render(assertion, rubric, decisionRule, test, cases, evidence);
		FollowUp correct = correction.followUp(this::read);
		return new SessionRequest(SessionRole.EVALUATOR_REFUSAL_ANALYST, Part.DEVELOPMENT, directory, List.of(turn),
			List.of(), TIME_LIMIT, profile, TestWorkspace.NONE, List.of(), Optional.of(correct));
	}

	/**
	 * Reads and checks the analysis of the session's final response.
	 *
	 * @param result the completed session
	 * @return the analysis
	 * @throws NullPointerException if {@code result} is null
	 * @throws IOException          if the response is not one JSON object of the schema
	 */
	public RefusalAnalysis read(SessionResult.Completed result) throws IOException
	{
		requireThat(result, "result").isNotNull();
		ObjectNode output = responses.parseFinalResponse(result).orElse(null);
		if (output == null)
			throw new IOException("The final response of the refusal analysis session is not one JSON object");
		List<String> violations = schema.violations(output);
		if (!violations.isEmpty())
		{
			throw new IOException("The refusal analysis does not satisfy the result schema: " +
				String.join("; ", violations));
		}
		return new RefusalAnalysis(EnumNames.parse(output.get("cause_location").asString(), CauseLocation.class),
			output.get("cause").asString(), output.get("evidence").asString(), output.get("candidate_text").asString());
	}
}
