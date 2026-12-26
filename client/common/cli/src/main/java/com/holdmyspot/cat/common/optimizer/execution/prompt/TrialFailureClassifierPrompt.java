package com.holdmyspot.cat.common.optimizer.execution.prompt;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.campaign.TrialFailureClass;
import com.holdmyspot.cat.common.optimizer.campaign.TrialFailureClassification;
import com.holdmyspot.cat.common.optimizer.contract.BuiltInToolResult;
import com.holdmyspot.cat.common.optimizer.contract.ProblemTypeAnswer;
import com.holdmyspot.cat.common.optimizer.contract.ProblemTypeCase;
import com.holdmyspot.cat.common.optimizer.contract.Part;
import com.holdmyspot.cat.common.optimizer.contract.DrawnTestCase;
import com.holdmyspot.cat.common.optimizer.contract.PromptTest;
import com.holdmyspot.cat.common.optimizer.contract.TrialProfile;
import com.holdmyspot.cat.common.optimizer.evidence.EvidencePrompt;
import com.holdmyspot.cat.common.optimizer.execution.TrialFailureClassifierProtocol;
import com.holdmyspot.cat.common.optimizer.port.SessionRequest;
import com.holdmyspot.cat.common.optimizer.port.SessionResult;
import com.holdmyspot.cat.common.optimizer.port.SessionRole;
import com.holdmyspot.cat.common.optimizer.proposal.JsonResponse;
import com.holdmyspot.cat.common.optimizer.proposal.PromptTemplate;
import com.holdmyspot.cat.common.optimizer.report.EnumNames;

import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.UnaryOperator;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Builds requests that decide the trial failure class of one failed development trial, and reads the trial failure
 * class from the classifier session's final response.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 */
public final class TrialFailureClassifierPrompt implements TrialFailureClassifierProtocol
{
	private static final Duration TIME_LIMIT = Duration.ofMinutes(10);
	private static final String PROMPT_RESOURCE = "/optimizer/trial-failure-classifier/trial-failure-classifier.md";
	private static final String SCHEMA_RESOURCE = "/optimizer/trial-failure-classifier/trial-failure-class.schema.json";
	/**
	 * Matches a character for which {@code Character.isWhitespace} is false. It names code points instead of using a
	 * shorthand class, whose characters differ between regular expression dialects.
	 */
	private static final String NOT_BLANK_PATTERN = "[^\\u0009-\\u000D\\u001C-\\u0020\\u1680\\u2000-\\u2006" +
		"\\u2008-\\u200A\\u2028\\u2029\\u205F\\u3000]";
	private final JsonMapper json;
	private final Path classifierDirectory;
	private final JsonResponse responses;
	private final String prompt;
	private final String resultSchema;
	private final String answerSchema;

	/**
	 * Creates the classifier prompt.
	 *
	 * @param json the operation-owned JSON mapper
	 * @param classifierDirectory the existing directory that classifier sessions work in; it must contain no prompt
	 *   files, so those sessions do not load the candidate's instructions
	 * @throws NullPointerException if any of the arguments are null
	 * @throws UncheckedIOException if the packaged classifier prompt or result schema cannot be read
	 */
	public TrialFailureClassifierPrompt(JsonMapper json, Path classifierDirectory)
	{
		requireThat(json, "json").isNotNull();
		requireThat(classifierDirectory, "classifierDirectory").isNotNull();
		this.json = json;
		this.classifierDirectory = classifierDirectory;
		this.responses = new JsonResponse(json);
		this.prompt = PromptTemplate.load(PROMPT_RESOURCE).text();
		ObjectNode schema = (ObjectNode) json.readTree(PromptTemplate.load(SCHEMA_RESOURCE).text());
		this.resultSchema = pretty(schema);
		this.answerSchema = answerSchema(schema);
	}

	/**
	 * Returns the JSON schema that the harness holds a classifier session's answer to, so that the model cannot finish
	 * with an answer that {@link #classification} refuses for its form. It is the result schema that the prompt shows,
	 * without its annotations and with the string type of the trial failure class spelled out, because the schema uses
	 * only what both harnesses' model services accept for an answer's schema. Its pattern for the rationale refuses
	 * exactly the texts that CAT finds blank, which the packaged pattern does not: the regular expression dialect of
	 * JSON Schema also counts some characters as whitespace that Java does not, such as the no-break space.
	 *
	 * @param resultSchema the packaged result schema, which this method edits into the answer's schema
	 * @return the schema as compact JSON text
	 */
	private static String answerSchema(ObjectNode resultSchema)
	{
		resultSchema.remove(List.of("$schema", "title"));
		ObjectNode properties = (ObjectNode) resultSchema.get("properties");
		((ObjectNode) properties.get("trial_failure_class")).put("type", "string");
		ObjectNode rationale = (ObjectNode) properties.get("rationale");
		rationale.remove("description");
		rationale.put("pattern", NOT_BLANK_PATTERN);
		return resultSchema.toString();
	}

	/**
	 * {@inheritDoc}
	 * <p>
	 * The prompt defines both trial failure classes and gives the result schema, then the evidence as data: the failure
	 * record, the test case, every message of the reply and the built-in tool results as JSON, and the rendered trial
	 * activity and file changes. The effects directory and the directory that holds the trial's transcript are
	 * readable. The session's harness holds its answer to the result schema.
	 */
	@Override
	public SessionRequest request(TrialProfile profile, DrawnTestCase testCase, SessionResult.Completed evidence,
		List<BuiltInToolResult> results, String evidenceSection, String failure)
	{
		requireThat(profile, "profile").isNotNull();
		requireThat(testCase, "testCase").isNotNull();
		requireThat(evidence, "evidence").isNotNull();
		requireThat(results, "results").isNotNull();
		requireThat(evidenceSection, "evidenceSection").isNotNull();
		requireThat(failure, "failure").isNotNull();
		ArrayNode responseArray = json.createArrayNode();
		for (List<String> turn : evidence.responses())
		{
			ArrayNode messages = responseArray.addArray();
			turn.forEach(messages::add);
		}
		Map<String, String> textByName = PromptTest.textByName(testCase.testCase());
		ArrayNode resultArray = json.createArrayNode();
		for (BuiltInToolResult result : results)
		{
			resultArray.addObject().
				put("assertion_id", result.assertion().id()).
				put("statement", result.assertion().statement(textByName)).
				put("tool", result.assertion().tool()).
				put("on_tool_failure", EnumNames.lowerCase(result.assertion().onToolFailure())).
				put("passed", result.passed()).
				put("observed", result.observed());
		}
		return evidenceRequest(classifierDirectory, profile, Map.of(
			"failure", failure, "test_case", pretty(TestCaseJson.encode(json, testCase)), "responses", pretty(responseArray),
			"evidence", evidenceSection, "tool_results", pretty(resultArray)), evidence.transcript(), evidence.effects());
	}

	/**
	 * Builds the request that gives the evidence of one problem type case to a fresh classifier session. The case has no
	 * trial, so the effects directory and the transcript are the empty ones that the caller supplies.
	 *
	 * @param directory  the existing directory that the session works in, which must contain no prompt files
	 * @param profile    the model and effort that the session runs under
	 * @param problemTypeCase   the problem type case, whose texts are the values that {@link #request} fills in
	 * @param transcript the transcript that the prompt names
	 * @param effects    the effects directory that the prompt names
	 * @return the request
	 * @throws NullPointerException     if any argument is null
	 * @throws IllegalArgumentException if a JSON text of the case is not JSON
	 */
	public SessionRequest problemTypeCaseRequest(Path directory, TrialProfile profile, ProblemTypeCase problemTypeCase,
		Path transcript,
		Path effects)
	{
		requireThat(directory, "directory").isNotNull();
		requireThat(profile, "profile").isNotNull();
		requireThat(problemTypeCase, "problemTypeCase").isNotNull();
		requireThat(transcript, "transcript").isNotNull();
		requireThat(effects, "effects").isNotNull();
		Map<String, String> input = problemTypeCase.input();
		try
		{
			return evidenceRequest(directory, profile, Map.of(
				"failure", input.get("failure"),
				"test_case", pretty(json.readTree(input.get("test_case"))),
				"responses", pretty(json.readTree(input.get("responses"))),
				"evidence", input.get("evidence"),
				"tool_results", pretty(json.readTree(input.get("tool_results")))), transcript, effects);
		}
		catch (JacksonException e)
		{
			throw new IllegalArgumentException("A text of the problem type case '" + problemTypeCase.id() +
				"' is not JSON: " +
				e.getOriginalMessage(), e);
		}
	}

	/**
	 * Reads the answer of a classifier session to a problem type case.
	 *
	 * @param result the completed session
	 * @return the label of the trial failure class that the session chose, or {@link ProblemTypeAnswer#INVALID} if its
	 *         final response is not a classification
	 * @throws NullPointerException if {@code result} is null
	 */
	public String problemTypeAnswer(SessionResult.Completed result)
	{
		requireThat(result, "result").isNotNull();
		Optional<TrialFailureClassification> classification = classification(result);
		if (classification.isEmpty())
			return ProblemTypeAnswer.INVALID;
		return classification.get().trialFailureClass().label();
	}

	/**
	 * Builds a classifier request from the texts of the evidence.
	 *
	 * @param directory  the directory that the session works in
	 * @param profile    the session's profile
	 * @param texts      the values of the evidence placeholders, which the prompt's own placeholders complete
	 * @param transcript the transcript that the prompt names
	 * @param effects    the effects directory that the prompt names
	 * @return the request
	 */
	private SessionRequest evidenceRequest(Path directory, TrialProfile profile, Map<String, String> texts,
		Path transcript, Path effects)
	{
		Map<String, String> values = new HashMap<>(texts);
		values.put("effects", effects.toString());
		values.put("transcript", transcript.toString());
		values.put("result_schema", resultSchema);
		EvidencePrompt evidencePrompt = new EvidencePrompt(prompt, values, transcript, effects);
		List<Path> readOnly = new ArrayList<>();
		readOnly.add(effects);
		Path transcriptDirectory = transcript.getParent();
		if (transcriptDirectory != null && !readOnly.contains(transcriptDirectory))
			readOnly.add(transcriptDirectory);
		return new SessionRequest(SessionRole.TRIAL_FAILURE_CLASSIFIER, Part.DEVELOPMENT, directory,
			List.of(evidencePrompt.render(UnaryOperator.identity())), readOnly, TIME_LIMIT, profile).
			withEvidencePrompt(evidencePrompt).
			withAnswerSchema(answerSchema);
	}

	/**
	 * Returns JSON as indented text.
	 *
	 * @param node the JSON
	 * @return the text
	 */
	private String pretty(JsonNode node)
	{
		return json.writerWithDefaultPrettyPrinter().writeValueAsString(node);
	}

	/**
	 * {@inheritDoc}
	 * <p>
	 * The output is the final response when it is exactly one JSON object, bare or alone inside one Markdown code
	 * fence, that holds exactly an {@code trial_failure_class} of {@code blocking} or {@code self_recovering} and a
	 * non-blank {@code rationale}, as the result schema requires. The classifier keeps the rationale as the session
	 * wrote it.
	 */
	@Override
	public Optional<TrialFailureClassification> classification(SessionResult.Completed result)
	{
		requireThat(result, "result").isNotNull();
		Optional<ObjectNode> output = responses.parseFinalResponse(result);
		if (output.isEmpty() || output.get().size() != 2)
			return Optional.empty();
		JsonNode trialFailureClass = output.get().get("trial_failure_class");
		JsonNode rationale = output.get().get("rationale");
		if (trialFailureClass == null || !trialFailureClass.isString() || rationale == null || !rationale.isString() ||
			rationale.asString().isBlank())
		{
			return Optional.empty();
		}
		for (TrialFailureClass candidate : TrialFailureClass.values())
		{
			if (candidate.label().equals(trialFailureClass.asString()))
				return Optional.of(new TrialFailureClassification(candidate, rationale.asString()));
		}
		return Optional.empty();
	}
}
