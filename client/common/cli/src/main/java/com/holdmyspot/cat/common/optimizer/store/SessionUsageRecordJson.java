package com.holdmyspot.cat.common.optimizer.store;

import static com.holdmyspot.cat.common.optimizer.store.JsonFields.VERSION;
import static com.holdmyspot.cat.common.optimizer.store.JsonFields.nullable;
import static com.holdmyspot.cat.common.optimizer.store.JsonFields.requireVersion;
import static com.holdmyspot.cat.common.optimizer.store.JsonFields.stringValue;
import static com.holdmyspot.cat.common.optimizer.store.JsonFields.text;

import com.holdmyspot.cat.common.optimizer.campaign.Harness;
import com.holdmyspot.cat.common.optimizer.campaign.OptimizationStage;
import com.holdmyspot.cat.common.optimizer.campaign.SessionUsageRecord;
import com.holdmyspot.cat.common.optimizer.port.TokenUsage;
import com.holdmyspot.cat.common.optimizer.port.SessionRole;
import com.holdmyspot.cat.common.optimizer.report.EnumNames;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Reads and writes the file that holds one session usage record.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 */
final class SessionUsageRecordJson
{
	private static final int FORMAT_VERSION = 1;
	/**
	 * The name that earlier versions stored for the assertion evaluator's session role.
	 */
	private static final String EARLIER_EVALUATOR_ROLE = "judge";
	/**
	 * The name that earlier versions stored for the role of the session that writes evaluator trials.
	 */
	private static final String EARLIER_EVALUATOR_TRIALS_ROLE = "made up trials author";

	/**
	 * Prevents instantiation.
	 */
	private SessionUsageRecordJson()
	{
	}

	/**
	 * Encodes a record. A value that the record lacks is JSON {@code null}.
	 *
	 * @param json the JSON mapper
	 * @param record the record
	 * @return the document
	 */
	static ObjectNode write(JsonMapper json, SessionUsageRecord record)
	{
		ObjectNode root = json.createObjectNode();
		root.put(VERSION, FORMAT_VERSION);
		root.put("harness", record.harness().commandName());
		root.put("stage", EnumNames.lowerCase(record.stage()));
		root.put("role", record.role());
		root.put("agent", record.agent());
		root.put("session_id", record.sessionId());
		root.put("model", record.model());
		root.put("effort", record.effort());
		TokenUsage usage = record.usage();
		if (usage == null)
			root.putNull("usage");
		else
		{
			root.putObject("usage").
				put("input", usage.input()).
				put("cached_input", usage.cachedInput()).
				put("output", usage.output()).
				put("reasoning_output", usage.reasoningOutput());
		}
		return root;
	}

	/**
	 * Decodes a record.
	 *
	 * @param root the document
	 * @return the record
	 * @throws IllegalArgumentException if the document is malformed
	 */
	static SessionUsageRecord read(JsonNode root)
	{
		requireVersion(root, FORMAT_VERSION);
		String harnessName = text(root, "harness");
		Harness harness = Harness.fromCommandName(harnessName).orElseThrow(() ->
			new IllegalArgumentException("harness: " + harnessName + " is not a harness"));
		OptimizationStage stage = EnumNames.parse(text(root, "stage"), OptimizationStage.class);
		JsonNode usageNode = nullable(root, "usage");
		TokenUsage usage = null;
		if (usageNode != null)
		{
			usage = new TokenUsage(count(usageNode, "input"), count(usageNode, "cached_input"),
				count(usageNode, "output"), count(usageNode, "reasoning_output"));
		}
		return new SessionUsageRecord(harness, stage, currentRole(optionalText(root, "role")),
			optionalText(root, "agent"),
			optionalText(root, "session_id"), optionalText(root, "model"), optionalText(root, "effort"), usage);
	}

	/**
	 * Returns the current name of a session role, which earlier versions stored as {@code judge} for the assertion
	 * evaluator and as {@code made up trials author} for the author of evaluator trials.
	 *
	 * @param role the stored role, or {@code null} if the session had none
	 * @return the role's current name, or {@code null} if the session had none
	 */
	private static String currentRole(String role)
	{
		if (EARLIER_EVALUATOR_ROLE.equalsIgnoreCase(role))
			return SessionRole.EVALUATOR.label();
		if (EARLIER_EVALUATOR_TRIALS_ROLE.equalsIgnoreCase(role))
			return SessionRole.EVALUATOR_TRIALS_AUTHOR.label();
		return role;
	}

	/**
	 * Reads a string field that may be null.
	 *
	 * @param node the object that holds the field
	 * @param name the field's name
	 * @return the string, or {@code null} if the field is JSON {@code null}
	 * @throws IllegalArgumentException if the field is missing or is not a string
	 */
	private static String optionalText(JsonNode node, String name)
	{
		JsonNode value = nullable(node, name);
		if (value == null)
			return null;
		return stringValue(value, name);
	}

	/**
	 * Reads a token count.
	 *
	 * @param node the object that holds the field
	 * @param name the field's name
	 * @return the count
	 * @throws IllegalArgumentException if the field is missing or is not an integer
	 */
	private static long count(JsonNode node, String name)
	{
		JsonNode value = JsonFields.field(node, name);
		if (!value.isIntegralNumber())
			throw new IllegalArgumentException(name + ": must be an integer");
		return value.asLong();
	}
}
