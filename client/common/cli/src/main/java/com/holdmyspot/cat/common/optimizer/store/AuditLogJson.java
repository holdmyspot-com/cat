package com.holdmyspot.cat.common.optimizer.store;

import static com.holdmyspot.cat.common.optimizer.store.JsonFields.VERSION;
import static com.holdmyspot.cat.common.optimizer.store.JsonFields.elements;
import static com.holdmyspot.cat.common.optimizer.store.JsonFields.integer;
import static com.holdmyspot.cat.common.optimizer.store.JsonFields.nullable;
import static com.holdmyspot.cat.common.optimizer.store.JsonFields.requireVersion;
import static com.holdmyspot.cat.common.optimizer.store.JsonFields.text;

import com.holdmyspot.cat.common.optimizer.campaign.AuditEntry;
import com.holdmyspot.cat.common.optimizer.campaign.AuditLog;
import com.holdmyspot.cat.common.optimizer.campaign.AuditLog.AuditCount;
import com.holdmyspot.cat.common.optimizer.campaign.EvaluatorVerdict;
import com.holdmyspot.cat.common.optimizer.campaign.Harness;
import com.holdmyspot.cat.common.optimizer.campaign.Verdict;
import com.holdmyspot.cat.common.optimizer.report.EnumNames;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.util.ArrayList;
import java.util.List;

/**
 * Converts the audit log of a campaign to and from JSON. The entries hold trial responses, so the document belongs in
 * the campaign's held-out directory.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 */
final class AuditLogJson
{
	private static final int FORMAT_VERSION = 2;
	private static final String CERTIFIED = "certified";
	private static final String AUDIT = "audit";

	/**
	 * Prevents instantiation.
	 */
	private AuditLogJson()
	{
	}

	/**
	 * Converts an audit log to JSON.
	 *
	 * @param json the JSON mapper
	 * @param log  the log
	 * @return the document
	 */
	static ObjectNode write(JsonMapper json, AuditLog log)
	{
		ObjectNode root = json.createObjectNode();
		root.put(VERSION, FORMAT_VERSION);
		ArrayNode counts = root.putArray("counts");
		for (AuditCount count : log.counts())
			counts.addObject().put("test", count.test()).put("assertion", count.assertion()).
				put("harness", count.harness().commandName()).put("audited", count.audited()).
				put("candidates", count.candidates());
		ArrayNode entries = root.putArray("entries");
		for (AuditEntry entry : log.entries())
		{
			ObjectNode node = entries.addObject();
			node.put("id", entry.id());
			node.put("test", entry.test());
			node.put("assertion", entry.assertion());
			node.put("harness", entry.harness().commandName());
			node.put("trial", entry.trial());
			node.put("response", entry.response());
			writeVerdict(node.putObject(CERTIFIED), entry.certified());
			writeVerdict(node.putObject(AUDIT), entry.audit());
			node.put("status", EnumNames.lowerCase(entry.status()));
			node.put("ruling", entry.ruling());
		}
		return root;
	}

	/**
	 * Writes an evaluator's verdict.
	 *
	 * @param node    the object to write into
	 * @param verdict the verdict
	 */
	private static void writeVerdict(ObjectNode node, EvaluatorVerdict verdict)
	{
		node.put("agent", verdict.agent());
		node.put("model", verdict.model());
		node.put("effort", verdict.effort());
		node.put("verdict", EnumNames.lowerCase(verdict.verdict()));
		node.put("rationale", verdict.rationale());
	}

	/**
	 * Converts JSON to an audit log.
	 *
	 * @param root the document
	 * @return the log
	 * @throws IllegalArgumentException if the document is not an audit log of the current format
	 */
	static AuditLog read(JsonNode root)
	{
		requireVersion(root, FORMAT_VERSION);
		List<AuditCount> counts = new ArrayList<>();
		for (JsonNode node : elements(root, "counts"))
		{
			int audited = integer(node, "audited");
			// A log that was stored before the campaign counted candidates holds only the audited trials
			int candidates = audited;
			if (node.has("candidates"))
				candidates = integer(node, "candidates");
			counts.add(new AuditCount(text(node, "test"), text(node, "assertion"), readHarness(node), audited,
				candidates));
		}
		List<AuditEntry> entries = new ArrayList<>();
		for (JsonNode node : elements(root, "entries"))
		{
			JsonNode ruling = nullable(node, "ruling");
			String rulingText;
			if (ruling == null)
				rulingText = null;
			else
				rulingText = JsonFields.stringValue(ruling, "ruling");
			entries.add(new AuditEntry(integer(node, "id"), text(node, "test"), text(node, "assertion"),
				readHarness(node), text(node, "trial"), text(node, "response"), readVerdict(JsonFields.field(node, CERTIFIED)),
				readVerdict(JsonFields.field(node, AUDIT)),
				EnumNames.parse(text(node, "status"), AuditEntry.Status.class), rulingText));
		}
		return new AuditLog(counts, entries);
	}

	/**
	 * Reads the harness whose evaluators decided and audited a trial.
	 *
	 * @param node the object that holds the harness
	 * @return the harness
	 */
	private static Harness readHarness(JsonNode node)
	{
		String name = text(node, "harness");
		return Harness.fromCommandName(name).orElseThrow(() ->
			new IllegalArgumentException("harness: unknown harness " + name));
	}

	/**
	 * Reads an evaluator's verdict.
	 *
	 * @param node the object that holds the verdict
	 * @return the verdict
	 */
	private static EvaluatorVerdict readVerdict(JsonNode node)
	{
		return new EvaluatorVerdict(text(node, "agent"), text(node, "model"), text(node, "effort"),
			EnumNames.parse(text(node, "verdict"), Verdict.class), text(node, "rationale"));
	}
}
