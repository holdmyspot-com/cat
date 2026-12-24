package com.holdmyspot.cat.common.optimizer.store;

import static com.holdmyspot.cat.common.optimizer.store.JsonFields.VERSION;
import static com.holdmyspot.cat.common.optimizer.store.JsonFields.elements;
import static com.holdmyspot.cat.common.optimizer.store.JsonFields.integer;
import static com.holdmyspot.cat.common.optimizer.store.JsonFields.nullable;
import static com.holdmyspot.cat.common.optimizer.store.JsonFields.requireObject;
import static com.holdmyspot.cat.common.optimizer.store.JsonFields.stringValue;
import static com.holdmyspot.cat.common.optimizer.store.JsonFields.text;

import com.holdmyspot.cat.common.optimizer.campaign.Harness;
import com.holdmyspot.cat.common.optimizer.campaign.OptimizationStage;
import com.holdmyspot.cat.common.optimizer.campaign.SessionUsageRecord;
import com.holdmyspot.cat.common.optimizer.campaign.TrialKey;
import com.holdmyspot.cat.common.optimizer.port.RequestUsage;
import com.holdmyspot.cat.common.optimizer.port.TokenUsage;
import com.holdmyspot.cat.common.optimizer.port.SessionRole;
import com.holdmyspot.cat.common.optimizer.report.EnumNames;

import java.util.ArrayList;
import java.util.List;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Reads and writes the file that holds one session usage record.
 * <p>
 * A file in a format that held no task, first action or model requests, no number of tool calls, no observed model and
 * effort, or no model requests of subagents, loads as a record without them, so that a campaign that started under that
 * format still reports its sessions.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 */
final class SessionUsageRecordJson
{
	private static final int FORMAT_VERSION = 5;
	/**
	 * The format that held no task, first action or model requests.
	 */
	private static final int FORMAT_WITHOUT_TASK = 1;
	/**
	 * The format that held no number of tool calls.
	 */
	private static final int FORMAT_WITHOUT_TOOL_CALLS = 2;
	/**
	 * The newest format that held no observed model and effort.
	 */
	private static final int FORMAT_WITHOUT_OBSERVED_MODEL = 3;
	/**
	 * The newest format that held no model requests of a session's subagents.
	 */
	private static final int FORMAT_WITHOUT_SUBAGENT_REQUESTS = 4;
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
			writeCounts(root.putObject("usage"), usage);
		TrialKey task = record.task();
		if (task == null)
			root.putNull("task");
		else
			root.set("task", CampaignJson.writeKey(json, task));
		root.put("first_action", record.firstAction());
		writeRequests(root.putArray("requests"), record.requests());
		if (record.toolCalls() == null)
			root.putNull("tool_calls");
		else
			root.put("tool_calls", record.toolCalls().intValue());
		root.put("observed_model", record.observedModel());
		root.put("observed_effort", record.observedEffort());
		writeRequests(root.putArray("subagent_requests"), record.subagentRequests());
		return root;
	}

	/**
	 * Writes model requests.
	 *
	 * @param array    the array to write to
	 * @param requests the requests
	 */
	private static void writeRequests(ArrayNode array, List<RequestUsage> requests)
	{
		for (RequestUsage request : requests)
		{
			ObjectNode node = array.addObject();
			node.put("id", request.id());
			writeCounts(node, request.usage());
		}
	}

	/**
	 * Writes token counts.
	 *
	 * @param node  the object to write to
	 * @param usage the counts
	 */
	private static void writeCounts(ObjectNode node, TokenUsage usage)
	{
		node.put("input", usage.input()).
			put("cached_input", usage.cachedInput()).
			put("output", usage.output()).
			put("reasoning_output", usage.reasoningOutput());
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
		requireObject(root, "$");
		int version = integer(root, VERSION);
		if (version < FORMAT_WITHOUT_TASK || version > FORMAT_VERSION)
		{
			throw new IllegalArgumentException(VERSION + " is " + version + ", but this version of CAT reads " +
				FORMAT_WITHOUT_TASK + " to " + FORMAT_VERSION);
		}
		String harnessName = text(root, "harness");
		Harness harness = Harness.fromCommandName(harnessName).orElseThrow(() ->
			new IllegalArgumentException("harness: " + harnessName + " is not a harness"));
		OptimizationStage stage = EnumNames.parse(text(root, "stage"), OptimizationStage.class);
		JsonNode usageNode = nullable(root, "usage");
		TokenUsage usage = null;
		if (usageNode != null)
			usage = readCounts(usageNode);
		TrialKey task = null;
		String firstAction = null;
		List<RequestUsage> requests = List.of();
		Integer toolCalls = null;
		if (version != FORMAT_WITHOUT_TASK)
		{
			JsonNode taskNode = nullable(root, "task");
			if (taskNode != null)
				task = CampaignJson.readKey(taskNode);
			firstAction = optionalText(root, "first_action");
			requests = readRequests(root, "requests");
		}
		if (version > FORMAT_WITHOUT_TOOL_CALLS)
		{
			JsonNode toolCallsNode = nullable(root, "tool_calls");
			if (toolCallsNode != null)
				toolCalls = toolCalls(toolCallsNode);
		}
		String observedModel = null;
		String observedEffort = null;
		if (version > FORMAT_WITHOUT_OBSERVED_MODEL)
		{
			observedModel = optionalText(root, "observed_model");
			observedEffort = optionalText(root, "observed_effort");
		}
		List<RequestUsage> subagentRequests = List.of();
		if (version > FORMAT_WITHOUT_SUBAGENT_REQUESTS)
			subagentRequests = readRequests(root, "subagent_requests");
		return new SessionUsageRecord(harness, stage, currentRole(optionalText(root, "role")),
			optionalText(root, "agent"),
			optionalText(root, "session_id"), optionalText(root, "model"), optionalText(root, "effort"), usage, task,
			firstAction, requests, subagentRequests, toolCalls, observedModel, observedEffort);
	}

	/**
	 * Reads model requests.
	 *
	 * @param root the object that holds the field
	 * @param name the field's name
	 * @return the requests
	 * @throws IllegalArgumentException if the field is missing or is not an array of requests
	 */
	private static List<RequestUsage> readRequests(JsonNode root, String name)
	{
		List<RequestUsage> requests = new ArrayList<>();
		for (JsonNode request : elements(root, name))
			requests.add(new RequestUsage(text(request, "id"), readCounts(request)));
		return requests;
	}

	/**
	 * Reads the number of tool calls.
	 *
	 * @param node the field's value
	 * @return the number
	 * @throws IllegalArgumentException if the value is not a non-negative integer
	 */
	private static int toolCalls(JsonNode node)
	{
		if (!node.isIntegralNumber() || !node.canConvertToInt() || node.asInt() < 0)
			throw new IllegalArgumentException("tool_calls: must be a non-negative integer");
		return node.asInt();
	}

	/**
	 * Reads token counts.
	 *
	 * @param node the object that holds the counts
	 * @return the counts
	 * @throws IllegalArgumentException if a count is missing, is not an integer or is negative
	 */
	private static TokenUsage readCounts(JsonNode node)
	{
		return new TokenUsage(count(node, "input"), count(node, "cached_input"), count(node, "output"),
			count(node, "reasoning_output"));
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
