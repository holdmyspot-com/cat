package com.holdmyspot.cat.common.optimizer.store;

import static com.holdmyspot.cat.common.optimizer.store.JsonFields.VERSION;
import static com.holdmyspot.cat.common.optimizer.store.JsonFields.bool;
import static com.holdmyspot.cat.common.optimizer.store.JsonFields.elements;
import static com.holdmyspot.cat.common.optimizer.store.JsonFields.field;
import static com.holdmyspot.cat.common.optimizer.store.JsonFields.intValue;
import static com.holdmyspot.cat.common.optimizer.store.JsonFields.integer;
import static com.holdmyspot.cat.common.optimizer.store.JsonFields.nullable;
import static com.holdmyspot.cat.common.optimizer.store.JsonFields.requireVersion;
import static com.holdmyspot.cat.common.optimizer.store.JsonFields.stringValue;
import static com.holdmyspot.cat.common.optimizer.store.JsonFields.text;

import com.holdmyspot.cat.common.optimizer.campaign.Harness;
import com.holdmyspot.cat.common.optimizer.contract.StoredNames;
import com.holdmyspot.cat.common.optimizer.contract.TestCase;
import com.holdmyspot.cat.common.optimizer.contract.TestValueJson;
import com.holdmyspot.cat.common.optimizer.contract.ToolCall;
import com.holdmyspot.cat.common.optimizer.execution.LintResult;
import com.holdmyspot.cat.common.optimizer.execution.LintTrial;
import com.holdmyspot.cat.common.optimizer.execution.PilotTrialRecovery;
import com.holdmyspot.cat.common.optimizer.inventory.Sha256;
import com.holdmyspot.cat.common.optimizer.execution.VerdictRecord;
import com.holdmyspot.cat.common.optimizer.lint.LintCheck;
import com.holdmyspot.cat.common.optimizer.lint.LintComponents;
import com.holdmyspot.cat.common.optimizer.lint.LintFailure;
import com.holdmyspot.cat.common.optimizer.lint.LintFinding;
import com.holdmyspot.cat.common.optimizer.lint.LintRepair;
import com.holdmyspot.cat.common.optimizer.lint.LintRevision;
import com.holdmyspot.cat.common.optimizer.lint.LintRole;
import com.holdmyspot.cat.common.optimizer.lint.LintRound;
import com.holdmyspot.cat.common.optimizer.lint.LintState;
import com.holdmyspot.cat.common.optimizer.lint.ProposalRevision;
import com.holdmyspot.cat.common.optimizer.lint.TrialCheckFailure;
import com.holdmyspot.cat.common.optimizer.port.RateLimitWindow;
import com.holdmyspot.cat.common.optimizer.port.SessionResult;
import com.holdmyspot.cat.common.optimizer.port.TokenUsage;
import com.holdmyspot.cat.common.optimizer.port.TurnObserver;
import com.holdmyspot.cat.common.optimizer.report.EnumNames;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.UUID;

/**
 * Converts the lint state of a campaign to and from JSON. Each lint trial's session is kept by the paths of its
 * records, its transcript and its project copies, which stay where the session left them.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 */
final class LintStateJson
{
	private static final int FORMAT_VERSION = 1;
	private static final JsonMapper MAPPER = JsonMapper.builder().build();
	private static final TypeReference<List<List<String>>> RESPONSES = new TypeReference<>()
	{
	};
	private static final TypeReference<List<ToolCall>> TOOLS = new TypeReference<>()
	{
	};
	private static final String BOUNDARY_CLASS = "boundary_class";
	private static final String TRIALS = "trials";
	private static final String REASON = "reason";
	private static final String INFRASTRUCTURE_ATTEMPTS = "infrastructure_attempts";
	private static final String EVALUATING = "evaluating";
	/**
	 * The name that earlier versions stored for {@link #EVALUATING}.
	 */
	private static final String EARLIER_EVALUATING = "judging";

	/**
	 * Prevents instantiation.
	 */
	private LintStateJson()
	{
	}

	/**
	 * Converts a lint state to JSON.
	 *
	 * @param json  the JSON mapper
	 * @param state the state
	 * @return the document
	 */
	static ObjectNode write(JsonMapper json, LintState state)
	{
		ObjectNode root = json.createObjectNode();
		root.put(VERSION, FORMAT_VERSION);
		ObjectNode changed = root.putObject("changed");
		state.changed().forEach((test, components) ->
		{
			ArrayNode names = changed.putArray(test);
			components.forEach(names::add);
		});
		ObjectNode failures = root.putObject("failures");
		state.failures().forEach((test, list) ->
		{
			ArrayNode array = failures.putArray(test);
			for (LintFailure failure : list)
			{
				array.addObject().put("check", EnumNames.lowerCase(failure.check())).
					put("evidence", failure.evidence());
			}
		});
		ObjectNode findings = root.putObject("findings");
		state.findings().forEach((test, list) ->
		{
			ArrayNode array = findings.putArray(test);
			list.forEach(finding -> array.add(writeFinding(json, finding)));
		});
		ObjectNode sound = root.putObject("sound");
		state.sound().forEach(sound::put);
		ArrayNode passed = root.putArray("passed");
		state.passed().forEach(passed::add);
		ArrayNode trials = root.putArray(TRIALS);
		for (LintResult result : state.trials().values())
			trials.add(writeResult(json, result));
		root.set("repair", writeRepair(json, state.repair()));
		root.put("announced", state.announced());
		ArrayNode pending = root.putArray("pending");
		for (LintRound round : state.pending())
			pending.add(writeRound(json, round));
		ArrayNode revisions = root.putArray("revisions");
		for (LintRevision revision : state.revisions())
		{
			revisions.addObject().put("round", revision.round()).put("test", revision.test()).
				put("cause", revision.cause()).put("difference", revision.difference());
		}
		ArrayNode trialCheck = root.putArray("trial_check");
		for (TrialCheckFailure failure : state.trialCheck())
		{
			ObjectNode node = trialCheck.addObject();
			if (failure.scopeCondition().isPresent())
				node.put("scope_condition", failure.scopeCondition().getAsInt());
			else
				node.putNull("scope_condition");
			node.put("evidence", failure.evidence());
		}
		ArrayNode proposalRevisions = root.putArray("proposal_revisions");
		for (ProposalRevision revision : state.proposalRevisions())
		{
			ObjectNode node = proposalRevisions.addObject().put("round", revision.round()).
				put("cause", revision.cause()).put("dependents", revision.dependents());
			ArrayNode removed = node.putArray("removed_scope_conditions");
			for (ProposalRevision.RemovedCondition condition : revision.removed())
			{
				ObjectNode removal = removed.addObject().put("condition", condition.condition());
				ArrayNode fixtures = removal.putArray("fixtures");
				condition.fixtures().forEach(fixtures::add);
			}
		}
		return root;
	}

	/**
	 * Converts JSON to a lint state.
	 *
	 * @param root the document
	 * @return the state
	 * @throws IllegalArgumentException if the document is not a lint state of the current format
	 */
	static LintState read(JsonNode root)
	{
		requireVersion(root, FORMAT_VERSION);
		Map<String, List<String>> changed = new LinkedHashMap<>();
		for (Map.Entry<String, JsonNode> entry : field(root, "changed").properties())
		{
			List<String> components = new ArrayList<>();
			for (JsonNode name : entry.getValue())
				components.add(LintComponents.currentName(stringValue(name, "changed")));
			changed.put(entry.getKey(), components);
		}
		Map<String, List<LintFailure>> failures = new LinkedHashMap<>();
		for (Map.Entry<String, JsonNode> entry : field(root, "failures").properties())
		{
			List<LintFailure> list = new ArrayList<>();
			for (JsonNode node : entry.getValue())
			{
				list.add(new LintFailure(entry.getKey(), EnumNames.parse(text(node, "check"), LintCheck.class),
					text(node, "evidence")));
			}
			failures.put(entry.getKey(), list);
		}
		Map<String, List<LintFinding>> findings = new LinkedHashMap<>();
		for (Map.Entry<String, JsonNode> entry : field(root, "findings").properties())
		{
			List<LintFinding> list = new ArrayList<>();
			for (JsonNode node : entry.getValue())
				list.add(readFinding(node));
			findings.put(entry.getKey(), list);
		}
		Map<String, String> sound = new LinkedHashMap<>();
		for (Map.Entry<String, JsonNode> entry : field(root, "sound").properties())
			sound.put(entry.getKey(), stringValue(entry.getValue(), "sound"));
		Set<String> passed = new LinkedHashSet<>();
		for (JsonNode node : elements(root, "passed"))
			passed.add(stringValue(node, "passed"));
		Map<String, LintResult> trials = new LinkedHashMap<>();
		for (JsonNode node : elements(root, TRIALS))
		{
			LintResult result = readResult(node);
			trials.put(result.testId(), result);
		}
		List<LintRound> pending = new ArrayList<>();
		for (JsonNode node : elements(root, "pending"))
			pending.add(readRound(node));
		List<LintRevision> revisions = new ArrayList<>();
		for (JsonNode node : elements(root, "revisions"))
		{
			revisions.add(new LintRevision(integer(node, "round"), text(node, "test"), text(node, "cause"),
				text(node, "difference")));
		}
		List<TrialCheckFailure> trialCheck = new ArrayList<>();
		for (JsonNode node : elements(root, "trial_check"))
		{
			JsonNode condition = nullable(node, "scope_condition");
			OptionalInt scopeCondition = OptionalInt.empty();
			if (condition != null)
				scopeCondition = OptionalInt.of(intValue(condition, "scope_condition"));
			trialCheck.add(new TrialCheckFailure(scopeCondition, text(node, "evidence")));
		}
		List<ProposalRevision> proposalRevisions = new ArrayList<>();
		for (JsonNode node : elements(root, "proposal_revisions"))
		{
			List<ProposalRevision.RemovedCondition> removed = new ArrayList<>();
			for (JsonNode removal : elements(node, "removed_scope_conditions"))
			{
				List<String> fixtures = new ArrayList<>();
				for (JsonNode fixture : elements(removal, "fixtures"))
					fixtures.add(stringValue(fixture, "fixtures"));
				removed.add(new ProposalRevision.RemovedCondition(text(removal, "condition"), fixtures));
			}
			proposalRevisions.add(new ProposalRevision(integer(node, "round"), text(node, "cause"),
				text(node, "dependents"), removed));
		}
		return new LintState(changed, failures, trials, findings, sound, passed, readRepair(field(root, "repair")),
			bool(root, "announced"), pending, revisions, trialCheck, proposalRevisions);
	}

	/**
	 * Converts a finding to JSON.
	 *
	 * @param json    the JSON mapper
	 * @param finding the finding
	 * @return the document
	 */
	private static ObjectNode writeFinding(JsonMapper json, LintFinding finding)
	{
		ObjectNode node = json.createObjectNode();
		node.put("kind", EnumNames.lowerCase(finding.kind()));
		node.put("assertion", finding.assertionId());
		ArrayNode trials = node.putArray(TRIALS);
		finding.trials().forEach(trials::add);
		node.put(REASON, finding.reason());
		return node;
	}

	/**
	 * Converts JSON to a finding.
	 *
	 * @param node the document
	 * @return the finding
	 */
	private static LintFinding readFinding(JsonNode node)
	{
		List<Integer> trials = new ArrayList<>();
		for (JsonNode position : elements(node, TRIALS))
			trials.add(intValue(position, TRIALS));
		return new LintFinding(EnumNames.parse(text(node, "kind"), LintFinding.Kind.class), text(node, "assertion"),
			trials, text(node, REASON));
	}

	/**
	 * Converts a round's ending for a test to JSON.
	 *
	 * @param json  the JSON mapper
	 * @param round the ending
	 * @return the document
	 */
	private static ObjectNode writeRound(JsonMapper json, LintRound round)
	{
		return json.createObjectNode().put("number", round.number()).put("test", round.test()).
			put("outcome", EnumNames.lowerCase(round.outcome())).put("detail", round.detail());
	}

	/**
	 * Converts JSON to a round's ending for a test.
	 *
	 * @param node the document
	 * @return the ending
	 */
	private static LintRound readRound(JsonNode node)
	{
		return new LintRound(integer(node, "number"), text(node, "test"),
			EnumNames.parse(text(node, "outcome"), LintRound.Outcome.class), text(node, "detail"));
	}

	/**
	 * Converts the repair loop to JSON.
	 *
	 * @param json   the JSON mapper
	 * @param repair the loop
	 * @return the document
	 */
	private static ObjectNode writeRepair(JsonMapper json, LintRepair repair)
	{
		ObjectNode node = json.createObjectNode();
		ArrayNode rounds = node.putArray("rounds");
		for (LintRound round : repair.rounds())
			rounds.add(writeRound(json, round));
		ObjectNode failing = node.putObject("failing_rounds");
		repair.failingRounds().forEach(failing::put);
		node.put("failed_sessions", repair.failedSessions());
		node.put("session_failure", repair.sessionFailure());
		node.put("feedback", repair.feedback());
		node.put("state", EnumNames.lowerCase(repair.state()));
		return node;
	}

	/**
	 * Converts JSON to the repair loop.
	 *
	 * @param node the document
	 * @return the loop
	 */
	private static LintRepair readRepair(JsonNode node)
	{
		List<LintRound> rounds = new ArrayList<>();
		for (JsonNode round : elements(node, "rounds"))
			rounds.add(readRound(round));
		Map<String, Integer> failing = new LinkedHashMap<>();
		for (Map.Entry<String, JsonNode> entry : field(node, "failing_rounds").properties())
			failing.put(entry.getKey(), intValue(entry.getValue(), "failing_rounds"));
		return new LintRepair(rounds, failing, integer(node, "failed_sessions"), text(node, "session_failure"),
			text(node, "feedback"), EnumNames.parse(text(node, "state"), LintRepair.State.class));
	}

	/**
	 * Converts a test's lint trials to JSON.
	 *
	 * @param json   the JSON mapper
	 * @param result the trials
	 * @return the document
	 */
	private static ObjectNode writeResult(JsonMapper json, LintResult result)
	{
		ObjectNode node = json.createObjectNode();
		node.put("test", result.testId());
		node.put("harness", result.harness().commandName());
		node.put("cell", result.cellId());
		node.put(LintComponents.EVALUATOR_VERSION, result.evaluatorVersion());
		ArrayNode plan = node.putArray("plan");
		for (Sha256 key : result.plan())
			plan.add(key.hex());
		ArrayNode trials = node.putArray(TRIALS);
		for (LintTrial trial : result.trials())
			trials.add(writeTrial(json, trial));
		node.put("stop_reason", result.stopReason());
		node.put("paused", result.paused());
		ArrayNode pending = node.putArray("pending_trials");
		result.pendingTrials().forEach((position, recovery) ->
			pending.add(writeRecovery(json, position, recovery)));
		return node;
	}

	/**
	 * Reads the version of the evaluator that ran a test's lint trials, which earlier versions stored as
	 * {@code judge_version}.
	 *
	 * @param node the document
	 * @return the version
	 * @throws IllegalArgumentException if the document holds the version under both names with different values or
	 *                                  holds no valid version
	 */
	private static int readEvaluatorVersion(JsonNode node)
	{
		StoredNames.get(node, "judge_version", LintComponents.EVALUATOR_VERSION);
		if (node.has(LintComponents.EVALUATOR_VERSION))
			return integer(node, LintComponents.EVALUATOR_VERSION);
		return integer(node, "judge_version");
	}

	/**
	 * Reads the digests of the inputs that each assertion's evaluator saw, which earlier versions stored as
	 * {@code judging}.
	 *
	 * @param node the lint trial document
	 * @return the digests
	 * @throws IllegalArgumentException if the document holds the digests under both names with different values or
	 *                                  holds none
	 */
	private static JsonNode evaluatingField(JsonNode node)
	{
		JsonNode stored = StoredNames.get(node, EARLIER_EVALUATING, EVALUATING);
		if (stored == null || stored.isNull())
			throw new IllegalArgumentException(EVALUATING + ": must have a value");
		return stored;
	}

	/**
	 * Converts JSON to a test's lint trials.
	 *
	 * @param node the document
	 * @return the trials
	 */
	private static LintResult readResult(JsonNode node)
	{
		String harnessName = text(node, "harness");
		Harness harness = Harness.fromCommandName(harnessName).orElseThrow(() ->
			new IllegalArgumentException("harness: unknown harness " + harnessName));
		List<Sha256> plan = new ArrayList<>();
		for (JsonNode key : elements(node, "plan"))
			plan.add(new Sha256(stringValue(key, "plan")));
		List<LintTrial> trials = new ArrayList<>();
		for (JsonNode trial : elements(node, TRIALS))
			trials.add(readTrial(trial));
		String stopReason = null;
		JsonNode stop = nullable(node, "stop_reason");
		if (stop != null)
			stopReason = stringValue(stop, "stop_reason");
		Map<Integer, PilotTrialRecovery> pending = new LinkedHashMap<>();
		for (JsonNode recovery : elements(node, "pending_trials"))
			pending.put(integer(recovery, "position"), readRecovery(recovery));
		return new LintResult(text(node, "test"), harness, text(node, "cell"), readEvaluatorVersion(node), plan,
			trials, stopReason, bool(node, "paused"), pending);
	}

	/**
	 * Converts a lint trial to JSON.
	 *
	 * @param json  the JSON mapper
	 * @param trial the trial
	 * @return the document
	 */
	private static ObjectNode writeTrial(JsonMapper json, LintTrial trial)
	{
		ObjectNode node = json.createObjectNode();
		node.put("position", trial.position());
		node.put("role", EnumNames.lowerCase(trial.role()));
		ObjectNode testCase = node.putObject("test_case");
		TestValueJson.write(trial.testCase().values(), testCase.putArray("values"));
		testCase.put(TestCase.EXPECTED_OUTCOME, trial.testCase().expectedOutcome());
		testCase.put(BOUNDARY_CLASS, trial.testCase().boundaryClass());
		node.put("reuse_key", trial.reuseKey().hex());
		node.set("session", writeSession(json, trial.session()));
		ObjectNode assertions = node.putObject("assertions");
		trial.assertions().forEach(assertions::put);
		ObjectNode verdicts = node.putObject("verdicts");
		trial.verdicts().forEach((assertion, verdict) -> verdicts.set(assertion,
			VerdictRecordJson.write(json, verdict)));
		ObjectNode evaluating = node.putObject(EVALUATING);
		trial.evaluating().forEach((assertion, digest) -> evaluating.put(assertion, digest.hex()));
		node.put("record", trial.record());
		if (trial.failure().isPresent())
			node.set("failure", writeFinding(json, trial.failure().get()));
		else
			node.putNull("failure");
		ArrayNode attempts = node.putArray(INFRASTRUCTURE_ATTEMPTS);
		trial.infrastructureAttempts().forEach(attempts::add);
		return node;
	}

	/**
	 * Converts JSON to a lint trial.
	 *
	 * @param node the document
	 * @return the trial
	 */
	private static LintTrial readTrial(JsonNode node)
	{
		JsonNode testCaseNode = field(node, "test_case");
		TestCase testCase = new TestCase(TestValueJson.read(field(testCaseNode, "values")),
			text(testCaseNode, TestCase.EXPECTED_OUTCOME), text(testCaseNode, BOUNDARY_CLASS));
		Map<String, Boolean> assertions = new LinkedHashMap<>();
		for (Map.Entry<String, JsonNode> entry : field(node, "assertions").properties())
		{
			if (!entry.getValue().isBoolean())
				throw new IllegalArgumentException("assertions: must be booleans");
			assertions.put(entry.getKey(), entry.getValue().asBoolean());
		}
		Map<String, VerdictRecord> verdicts = new LinkedHashMap<>();
		for (Map.Entry<String, JsonNode> entry : field(node, "verdicts").properties())
			verdicts.put(entry.getKey(), VerdictRecordJson.read(entry.getValue()));
		Map<String, Sha256> evaluating = new LinkedHashMap<>();
		for (Map.Entry<String, JsonNode> entry : evaluatingField(node).properties())
			evaluating.put(entry.getKey(), new Sha256(stringValue(entry.getValue(), EVALUATING)));
		Optional<LintFinding> failure = Optional.ofNullable(nullable(node, "failure")).
			map(LintStateJson::readFinding);
		return new LintTrial(integer(node, "position"), EnumNames.parse(text(node, "role"), LintRole.class),
			testCase, new Sha256(text(node, "reuse_key")), readSession(field(node, "session")), assertions, verdicts,
			evaluating, text(node, "record"), failure, attempts(node));
	}

	/**
	 * Converts a trial's session to JSON, by the paths of its records.
	 *
	 * @param json    the JSON mapper
	 * @param session the session
	 * @return the document
	 */
	private static ObjectNode writeSession(JsonMapper json, SessionResult.Completed session)
	{
		ObjectNode node = json.createObjectNode();
		node.put("transcript", session.transcript().toString());
		node.put("effects", session.effects().toString());
		node.put("initial_project", session.initialProject().toString());
		node.set("responses", json.valueToTree(session.responses()));
		node.put("model", session.model());
		node.put("reasoning", session.reasoning());
		node.set("usage", json.valueToTree(session.usage()));
		ArrayNode windows = node.putArray("windows");
		for (RateLimitWindow window : session.windows())
		{
			windows.addObject().put("utilization", window.utilization()).
				put("resets_at", window.resetsAt().toString());
		}
		node.put("prompt_sources", session.promptSources());
		node.set("tool_calls", json.valueToTree(session.toolCalls()));
		node.put("requested_turns", session.requestedTurns());
		node.put("ended_early", session.endedEarly());
		node.put("timed_out", session.timedOut());
		ObjectNode settled = node.putObject("settled_assertions");
		session.settledAssertions().forEach(settled::put);
		return node;
	}

	/**
	 * Converts JSON to a trial's session.
	 *
	 * @param node the document
	 * @return the session
	 */
	private static SessionResult.Completed readSession(JsonNode node)
	{
		List<RateLimitWindow> windows = new ArrayList<>();
		for (JsonNode window : elements(node, "windows"))
		{
			JsonNode utilization = field(window, "utilization");
			if (!utilization.isNumber())
				throw new IllegalArgumentException("utilization: must be a number");
			windows.add(new RateLimitWindow(utilization.asDouble(), Instant.parse(text(window, "resets_at"))));
		}
		Map<String, Integer> settled = new LinkedHashMap<>();
		for (Map.Entry<String, JsonNode> entry : field(node, "settled_assertions").properties())
			settled.put(entry.getKey(), intValue(entry.getValue(), "settled_assertions"));
		TokenUsage usage = null;
		JsonNode usageNode = nullable(node, "usage");
		if (usageNode != null)
			usage = MAPPER.treeToValue(usageNode, TokenUsage.class);
		return new SessionResult.Completed(Path.of(text(node, "transcript")),
			MAPPER.convertValue(field(node, "responses"), RESPONSES), Path.of(text(node, "effects")),
			Path.of(text(node, "initial_project")), optionalText(node, "model"), optionalText(node, "reasoning"),
			usage, windows, text(node, "prompt_sources"), MAPPER.convertValue(field(node, "tool_calls"), TOOLS),
			integer(node, "requested_turns"), bool(node, "ended_early"), settled,
			node.path("timed_out").asBoolean(false));
	}

	/**
	 * Returns a string field that may be null.
	 *
	 * @param node the object that holds the field
	 * @param name the field's name
	 * @return the string, or {@code null} if the field is null
	 */
	private static String optionalText(JsonNode node, String name)
	{
		JsonNode value = nullable(node, name);
		if (value == null)
			return null;
		return stringValue(value, name);
	}

	/**
	 * Converts the recovery state of a lint trial that has not ended to JSON.
	 *
	 * @param json     the JSON mapper
	 * @param position the trial's position
	 * @param recovery the recovery state
	 * @return the document
	 */
	private static ObjectNode writeRecovery(JsonMapper json, int position, PilotTrialRecovery recovery)
	{
		ObjectNode node = json.createObjectNode();
		node.put("position", position);
		recovery.requestId().ifPresent(id -> node.put("request_id", id.toString()));
		node.put("completed_turn", recovery.progress().completedTurn());
		node.put("ended_early", recovery.progress().endedEarly());
		ObjectNode settled = node.putObject("settled_assertions");
		recovery.progress().settledAssertions().forEach(settled::put);
		ArrayNode attempts = node.putArray(INFRASTRUCTURE_ATTEMPTS);
		recovery.infrastructureAttempts().forEach(attempts::add);
		recovery.discard().ifPresent(discard -> node.putObject("discard").put(REASON, discard.reason()).
			put("charged", discard.charged()));
		return node;
	}

	/**
	 * Converts JSON to the recovery state of a lint trial that has not ended.
	 *
	 * @param node the document
	 * @return the recovery state
	 */
	private static PilotTrialRecovery readRecovery(JsonNode node)
	{
		Optional<UUID> requestId = Optional.empty();
		JsonNode id = node.get("request_id");
		if (id != null)
			requestId = Optional.of(UUID.fromString(stringValue(id, "request_id")));
		Map<String, Integer> settled = new LinkedHashMap<>();
		for (Map.Entry<String, JsonNode> entry : field(node, "settled_assertions").properties())
			settled.put(entry.getKey(), intValue(entry.getValue(), "settled_assertions"));
		TurnObserver.Progress progress = new TurnObserver.Progress(integer(node, "completed_turn"), settled,
			bool(node, "ended_early"));
		Optional<PilotTrialRecovery.Discard> discard = Optional.empty();
		JsonNode discardNode = node.get("discard");
		if (discardNode != null)
		{
			discard = Optional.of(new PilotTrialRecovery.Discard(text(discardNode, REASON),
				bool(discardNode, "charged")));
		}
		return new PilotTrialRecovery(requestId, progress, attempts(node), discard);
	}

	/**
	 * Reads why a trial's earlier attempts ended without an outcome.
	 *
	 * @param node the trial
	 * @return the reasons
	 */
	private static List<String> attempts(JsonNode node)
	{
		List<String> attempts = new ArrayList<>();
		for (JsonNode reason : elements(node, INFRASTRUCTURE_ATTEMPTS))
			attempts.add(stringValue(reason, INFRASTRUCTURE_ATTEMPTS));
		return attempts;
	}
}
