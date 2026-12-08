package com.holdmyspot.cat.common.optimizer.store;

import static com.holdmyspot.cat.common.optimizer.store.JsonFields.VERSION;

import com.holdmyspot.cat.common.optimizer.contract.AgentTier;
import com.holdmyspot.cat.common.optimizer.contract.KindAnswer;
import com.holdmyspot.cat.common.optimizer.contract.KindCase;
import com.holdmyspot.cat.common.optimizer.contract.KindCases;
import com.holdmyspot.cat.common.optimizer.contract.TierKind;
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
 * Converts the entries and the kind cases of the tier mapping to and from JSON.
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
	private static final String KIND = "kind";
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
		ObjectNode root = json.createObjectNode().put(VERSION, FORMAT_VERSION).put(KIND, entry.kind().label()).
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
				for (KindAnswer answer : run.answers())
				{
					answers.addObject().put("case_id", answer.caseId()).put("correct_answer", answer.correctAnswer()).
						put("answer", answer.answer());
				}
			}
		}
		ArrayNode voided = record.putArray("voided_cases");
		measurement.voidedCases().forEach(kindCase -> writeCase(voided.addObject(), kindCase));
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
		requireFields(root, Set.of(VERSION, KIND, "harness", "tier", "model", "effort", "measurement"));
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
				List<KindAnswer> answers = new ArrayList<>();
				for (JsonNode answer : JsonFields.elements(run, "answers"))
				{
					requireFields(answer, Set.of("case_id", "correct_answer", "answer"));
					answers.add(new KindAnswer(JsonFields.text(answer, "case_id"), JsonFields.text(answer, "correct_answer"),
						JsonFields.text(answer, "answer")));
				}
				runs.add(new TierRun(EnumNames.parse(JsonFields.text(run, "tier"), AgentTier.class),
					JsonFields.text(run, "model"), JsonFields.text(run, "effort"), answers));
			}
			rounds.add(runs);
		}
		List<KindCase> voided = new ArrayList<>();
		for (JsonNode node : JsonFields.elements(record, "voided_cases"))
			voided.add(readCase(node));
		TierMeasurementRecord measurement = new TierMeasurementRecord(rounds, voided,
			JsonFields.text(record, "cases_digest"));
		return new TierMappingEntry(EnumNames.parse(JsonFields.text(root, KIND), TierKind.class),
			JsonFields.text(root, "harness"), EnumNames.parse(JsonFields.text(root, "tier"), AgentTier.class),
			JsonFields.text(root, "model"), JsonFields.text(root, "effort"), measurement);
	}

	/**
	 * Converts the kind cases of a kind to JSON.
	 *
	 * @param json  the JSON mapper
	 * @param cases the kind cases
	 * @return the document
	 * @throws NullPointerException if any argument is null
	 */
	public static ObjectNode writeCases(JsonMapper json, KindCases cases)
	{
		ObjectNode root = json.createObjectNode().put(VERSION, FORMAT_VERSION).put(KIND, cases.kind().label());
		ArrayNode array = root.putArray(CASES);
		cases.cases().forEach(kindCase -> writeCase(array.addObject(), kindCase));
		return root;
	}

	/**
	 * Reads the kind cases of a kind.
	 *
	 * @param root the document
	 * @return the kind cases
	 * @throws IllegalArgumentException if the document does not describe valid kind cases
	 */
	public static KindCases readCases(JsonNode root)
	{
		JsonFields.requireVersion(root, FORMAT_VERSION);
		requireFields(root, Set.of(VERSION, KIND, CASES));
		List<KindCase> cases = new ArrayList<>();
		for (JsonNode node : JsonFields.elements(root, CASES))
			cases.add(readCase(node));
		return new KindCases(EnumNames.parse(JsonFields.text(root, KIND), TierKind.class), cases);
	}

	/**
	 * Writes a kind case.
	 *
	 * @param node     the object to write the case into
	 * @param kindCase the case
	 */
	private static void writeCase(ObjectNode node, KindCase kindCase)
	{
		node.put("id", kindCase.id()).put("correct_answer", kindCase.correctAnswer());
		ObjectNode input = node.putObject("input");
		new TreeMap<>(kindCase.input()).forEach(input::put);
	}

	/**
	 * Reads a kind case.
	 *
	 * @param node the case
	 * @return the case
	 * @throws IllegalArgumentException if the node does not describe a valid case
	 */
	private static KindCase readCase(JsonNode node)
	{
		requireFields(node, Set.of("id", "correct_answer", "input"));
		JsonNode input = JsonFields.field(node, "input");
		JsonFields.requireObject(input, "input");
		Map<String, String> texts = new TreeMap<>();
		input.properties().forEach(entry -> texts.put(entry.getKey(), JsonFields.stringValue(entry.getValue(),
			entry.getKey())));
		return new KindCase(JsonFields.text(node, "id"), JsonFields.text(node, "correct_answer"), texts);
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
