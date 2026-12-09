package com.holdmyspot.cat.common.optimizer.store;

import static com.holdmyspot.cat.common.optimizer.store.JsonFields.VERSION;

import com.holdmyspot.cat.common.optimizer.contract.AgentTier;
import com.holdmyspot.cat.common.optimizer.contract.ProblemTypeAnswer;
import com.holdmyspot.cat.common.optimizer.contract.ProblemTypeCase;
import com.holdmyspot.cat.common.optimizer.contract.ProblemTypeCases;
import com.holdmyspot.cat.common.optimizer.contract.TierProblemType;
import com.holdmyspot.cat.common.optimizer.contract.TierMappingEntry;
import com.holdmyspot.cat.common.optimizer.contract.TierMeasurementRecord;
import com.holdmyspot.cat.common.optimizer.contract.TierRun;
import com.holdmyspot.cat.common.optimizer.report.EnumNames;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Converts the entries and the problem type cases of the tier mapping to and from JSON.
 * <p>
 * Each document starts with {@code format_version}. Keys are snake_case and constants are written by name in lower
 * case.
 * A reader rejects a document that has a field that the format does not define.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 */
public final class TierMappingJson
{
	private static final int FORMAT_VERSION = 1;
	private static final String AGENT = "agent";
	private static final String PROBLEM_TYPE = "problem_type";
	private static final String CASES = "cases";

	/**
	 * Prevents instantiation.
	 */
	private TierMappingJson()
	{
	}

	/**
	 * Converts an entry to JSON.
	 *
	 * @param json  the JSON mapper
	 * @param entry the entry
	 * @return the document
	 * @throws NullPointerException if any argument is null
	 */
	public static ObjectNode writeEntry(JsonMapper json, TierMappingEntry entry)
	{
		ObjectNode root = json.createObjectNode().put(VERSION, FORMAT_VERSION).
			put(AGENT, EnumNames.lowerCase(entry.problemType().role())).put(PROBLEM_TYPE, entry.problemType().label()).
			put("harness", entry.harness()).put("tier", EnumNames.lowerCase(entry.tier())).put("model", entry.model()).
			put("effort", entry.effort());
		TierMeasurementRecord measurement = entry.measurement();
		ObjectNode record = root.putObject("measurement");
		ArrayNode rounds = record.putArray("rounds");
		for (List<TierRun> round : measurement.rounds())
		{
			ArrayNode runs = rounds.addObject().putArray("runs");
			for (TierRun run : round)
			{
				ObjectNode node = runs.addObject().put("tier", EnumNames.lowerCase(run.tier())).put("model", run.model()).
					put("effort", run.effort());
				ArrayNode answers = node.putArray("answers");
				for (ProblemTypeAnswer answer : run.answers())
				{
					answers.addObject().put("case_id", answer.caseId()).put("correct_answer", answer.correctAnswer()).
						put("answer", answer.answer());
				}
			}
		}
		ArrayNode voided = record.putArray("voided_cases");
		measurement.voidedCases().forEach(problemTypeCase -> writeCase(voided.addObject(), problemTypeCase));
		record.put("cases_digest", measurement.casesDigest());
		return root;
	}

	/**
	 * Reads an entry.
	 *
	 * @param root the document
	 * @return the entry
	 * @throws IllegalArgumentException if the document does not describe a valid entry
	 */
	public static TierMappingEntry readEntry(JsonNode root)
	{
		JsonFields.requireVersion(root, FORMAT_VERSION);
		requireFields(root, Set.of(VERSION, AGENT, PROBLEM_TYPE, "harness", "tier", "model", "effort", "measurement"));
		TierProblemType problemType = readProblemType(root);
		JsonNode record = JsonFields.field(root, "measurement");
		JsonFields.requireObject(record, "measurement");
		requireFields(record, Set.of("rounds", "voided_cases", "cases_digest"));
		List<List<TierRun>> rounds = new ArrayList<>();
		for (JsonNode round : JsonFields.elements(record, "rounds"))
		{
			requireFields(round, Set.of("runs"));
			List<TierRun> runs = new ArrayList<>();
			for (JsonNode run : JsonFields.elements(round, "runs"))
			{
				requireFields(run, Set.of("tier", "model", "effort", "answers"));
				List<ProblemTypeAnswer> answers = new ArrayList<>();
				for (JsonNode answer : JsonFields.elements(run, "answers"))
				{
					requireFields(answer, Set.of("case_id", "correct_answer", "answer"));
					answers.add(new ProblemTypeAnswer(JsonFields.text(answer, "case_id"), JsonFields.text(answer,
						"correct_answer"),
						JsonFields.text(answer, "answer")));
				}
				runs.add(new TierRun(EnumNames.parse(JsonFields.text(run, "tier"), AgentTier.class),
					JsonFields.text(run, "model"), JsonFields.text(run, "effort"), answers));
			}
			rounds.add(runs);
		}
		List<ProblemTypeCase> voided = new ArrayList<>();
		for (JsonNode node : JsonFields.elements(record, "voided_cases"))
			voided.add(readCase(node));
		TierMeasurementRecord measurement = new TierMeasurementRecord(rounds, voided,
			JsonFields.text(record, "cases_digest"));
		return new TierMappingEntry(problemType, JsonFields.text(root, "harness"),
			EnumNames.parse(JsonFields.text(root, "tier"), AgentTier.class), JsonFields.text(root, "model"),
			JsonFields.text(root, "effort"), measurement);
	}

	/**
	 * Converts the problem type cases of a problem type to JSON.
	 *
	 * @param json  the JSON mapper
	 * @param cases the problem type cases
	 * @return the document
	 * @throws NullPointerException if any argument is null
	 */
	public static ObjectNode writeCases(JsonMapper json, ProblemTypeCases cases)
	{
		ObjectNode root = json.createObjectNode().put(VERSION, FORMAT_VERSION).
			put(AGENT, EnumNames.lowerCase(cases.problemType().role())).put(PROBLEM_TYPE, cases.problemType().label());
		ArrayNode array = root.putArray(CASES);
		cases.cases().forEach(problemTypeCase -> writeCase(array.addObject(), problemTypeCase));
		return root;
	}

	/**
	 * Reads the problem type cases of a problem type.
	 *
	 * @param root the document
	 * @return the problem type cases
	 * @throws IllegalArgumentException if the document does not describe valid problem type cases
	 */
	public static ProblemTypeCases readCases(JsonNode root)
	{
		JsonFields.requireVersion(root, FORMAT_VERSION);
		requireFields(root, Set.of(VERSION, AGENT, PROBLEM_TYPE, CASES));
		TierProblemType problemType = readProblemType(root);
		List<ProblemTypeCase> cases = new ArrayList<>();
		for (JsonNode node : JsonFields.elements(root, CASES))
			cases.add(readCase(node));
		return new ProblemTypeCases(problemType, cases);
	}

	/**
	 * Reads the problem type of a document and requires that the document names the agent that decides it, because a
	 * problem type is keyed by its agent.
	 *
	 * @param root the document
	 * @return the problem type
	 * @throws IllegalArgumentException if the document names no agent or problem type, or names another agent than the
	 *   one that decides the problem type
	 */
	private static TierProblemType readProblemType(JsonNode root)
	{
		TierProblemType problemType = EnumNames.parse(JsonFields.text(root, PROBLEM_TYPE), TierProblemType.class);
		String agent = JsonFields.text(root, AGENT);
		String expected = EnumNames.lowerCase(problemType.role());
		if (!agent.equals(expected))
		{
			throw new IllegalArgumentException(AGENT + ": the problem type " + problemType.label() + " belongs to " +
				expected + ", but the document names " + agent);
		}
		return problemType;
	}

	/**
	 * Writes a problem type case.
	 *
	 * @param node     the object to write the case into
	 * @param problemTypeCase the case
	 */
	private static void writeCase(ObjectNode node, ProblemTypeCase problemTypeCase)
	{
		node.put("id", problemTypeCase.id()).put("correct_answer", problemTypeCase.correctAnswer());
		ObjectNode input = node.putObject("input");
		new TreeMap<>(problemTypeCase.input()).forEach(input::put);
	}

	/**
	 * Reads a problem type case.
	 *
	 * @param node the case
	 * @return the case
	 * @throws IllegalArgumentException if the node does not describe a valid case
	 */
	private static ProblemTypeCase readCase(JsonNode node)
	{
		requireFields(node, Set.of("id", "correct_answer", "input"));
		JsonNode input = JsonFields.field(node, "input");
		JsonFields.requireObject(input, "input");
		Map<String, String> texts = new TreeMap<>();
		input.properties().forEach(entry -> texts.put(entry.getKey(), JsonFields.stringValue(entry.getValue(),
			entry.getKey())));
		return new ProblemTypeCase(JsonFields.text(node, "id"), JsonFields.text(node, "correct_answer"), texts);
	}

	/**
	 * Requires an object to have no field other than the ones that the format defines.
	 *
	 * @param node  the object
	 * @param names the names of the defined fields
	 * @throws IllegalArgumentException if the node is not an object or has another field
	 */
	private static void requireFields(JsonNode node, Set<String> names)
	{
		JsonFields.requireObject(node, "document");
		for (String name : node.propertyNames())
		{
			if (!names.contains(name))
				throw new IllegalArgumentException(name + ": is not a field of the tier mapping format");
		}
	}
}
