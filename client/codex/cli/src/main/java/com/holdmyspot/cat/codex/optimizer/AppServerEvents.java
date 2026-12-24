package com.holdmyspot.cat.codex.optimizer;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.codex.optimizer.RolloutMessages.RolloutMessage;
import com.holdmyspot.cat.common.optimizer.adapter.HarnessEvents;
import com.holdmyspot.cat.common.optimizer.contract.ToolCall;
import com.holdmyspot.cat.common.optimizer.port.RateLimitWindow;
import com.holdmyspot.cat.common.optimizer.port.RequestUsage;
import com.holdmyspot.cat.common.optimizer.port.TokenUsage;
import com.holdmyspot.cat.codex.secrets.AppServerEventsAccess;
import com.holdmyspot.cat.codex.secrets.AppServerEventsSecrets;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Reads a session's recorded Codex app-server activity and its model, token usage, rate limits and errors.
 * <p>
 * The parser follows the notifications that the runner captured:
 * <ul>
 *   <li>{@code thread/started} names the root thread, its model and its reasoning effort; an archive without thread
 *   initialization names the root in its first {@code turn/started} notification;</li>
 *   <li>{@code thread/settings/updated} reports the model and reasoning effort that the thread's turn runs at,
 *   which can differ from the defaults in {@code thread/started}. For the root thread, each non-blank value
 *   replaces the one observed so far; the notification of another thread changes nothing. When no root is known
 *   yet, the notification names the root;</li>
 *   <li>{@code thread/tokenUsage/updated} carries each thread's cumulative {@code total}, and the session's usage is
 *   the sum over every thread, so that child threads count. Its {@code last} holds the counts of the thread's latest
 *   model request alone. Codex 0.160.0 can send a notification again without a new request, so a request is
 *   identified by its thread and the thread's {@code total} after it. A {@code last} object that lacks one of the
 *   {@code inputTokens}, {@code cachedInputTokens}, {@code outputTokens} and {@code reasoningOutputTokens} gives no
 *   request, because a count that the harness did not report is unknown, not zero;</li>
 *   <li>{@code account/rateLimits/updated} carries the {@code primary} and {@code secondary} windows, which are
 *   reported in that order;</li>
 *   <li>{@code item/started} records an activity's position, and {@code item/completed} updates that same item;
 *   root and child tools retain their complete input and output. The list of root tool calls leaves out child calls.
 *   The number of tool calls of all agents counts, once each, the tool and command items of every thread and the
 *   {@code subAgentActivity} items of kind {@code started}, {@code interacted} or {@code interrupted}, because the
 *   version 2 multi-agent tools of Codex 0.160.0 and 0.179.0 report a call that starts a child, sends a message or
 *   interrupts or stops an agent only as such an item, and only once the call has succeeded. The number leaves out
 *   each call for which Codex reports no item: a {@code list_agents} or {@code update_plan} call, a failed call of one
 *   of those version 2 tools, a {@code stop_agent} call with which a worker stops itself, and a call that Codex
 *   rejects before it reports the item, such as a {@code wait_agent} call whose timeout exceeds the maximum;</li>
 *   <li>a {@code subAgentActivity} item of kind {@code started} or {@code completed} reports that the thread named by
 *   its {@code agentThreadId} started or ended, under the task path named by its {@code agentPath}. Codex 0.160.0
 *   reports neither the child's assignment nor what the child sent: a {@code wait} item has empty
 *   {@code receiverThreadIds} and {@code agentsStates}, and the messages that the root received come from the root's
 *   rollout instead;</li>
 *   <li>a {@code subAgentActivity} item of kind {@code interacted} reports that its thread sent a message through a
 *   collaboration tool, such as {@code send_message} or {@code followup_task}, to the thread named by its
 *   {@code agentThreadId}. When that thread is a started child, the message is retained without its text, which
 *   Codex records only in encrypted form; otherwise it is the child's message to its parent, which the parent's
 *   rollout supplies;</li>
 *   <li>hook notifications retain only their status, and root assistant items retain only response positions and
 *   the {@code questions} with which a user-input tool call asked the user for input;</li>
 *   <li>model output in a turn is a reasoning, reply or tool item, an {@code item/agentMessage/delta}, or reported
 *   token usage. A user-message item, a rate-limit update and a thread or turn status are not output. A
 *   {@code hook/started} notification marks a hook as running until its {@code hook/completed} notification;</li>
 *   <li>a {@code turn/completed} notification of the root thread whose status is neither {@code completed} nor
 *   {@code interrupted} reports an error, without Codex's error text;</li>
 *   <li>an {@code error} notification whose {@code willRetry} is {@code false} ends Codex's attempts at a request.
 *   When its {@code codexErrorInfo} holds {@code httpStatusCode} 403 under any key, the provider refused the request;
 *   when it holds 429, the provider rejected it because of a rate limit, without a reset time. Codex retries an error
 *   whose {@code willRetry} is {@code true}, so that error reports nothing.</li>
 * </ul>
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 */
public final class AppServerEvents extends HarnessEvents
{
	static
	{
		AppServerEventsSecrets.setAppServerEventsAccess(new AppServerEventsAccess()
		{
			@Override
			public AppServerEvents newAppServerEvents(JsonMapper json)
			{
				return new AppServerEvents(json);
			}
		});
	}

	private static final double PERCENT = 100.0;
	/**
	 * The HTTP status of a provider refusal.
	 */
	private static final int HTTP_FORBIDDEN = 403;
	/**
	 * The HTTP status of a rate-limit rejection.
	 */
	private static final int HTTP_TOO_MANY_REQUESTS = 429;
	/**
	 * The item types that only the model produces.
	 */
	private static final Set<String> MODEL_ITEMS = Set.of("reasoning", "agentMessage", "plan", "commandExecution",
		"collabAgentToolCall", "dynamicToolCall", "mcpToolCall", "fileChange", "webSearch", "imageView", "sleep",
		"imageGeneration");
	private final Map<String, TokenUsage> totals = new HashMap<>();
	private final Map<String, ToolCall> calls = new LinkedHashMap<>();
	/**
	 * The items of every thread that report a tool call, each as its thread and item identifiers joined by
	 * {@code :}, so that a call that several notifications report counts once.
	 */
	private final Set<String> allAgentsCallItems = new HashSet<>();
	private final AppServerEvidence evidence;
	private String rootThread;

	/**
	 * Creates a parser that has seen no events and knows of no message that a thread received from another agent.
	 *
	 * @param json the JSON mapper
	 * @throws NullPointerException if {@code json} is null
	 */
	AppServerEvents(JsonMapper json)
	{
		this(json, Map.of(), Map.of());
	}

	/**
	 * Creates a parser that has seen no events.
	 *
	 * @param json     the JSON mapper
	 * @param received the messages that each thread received from other agents, in the order that it received them,
	 *                 by the thread's identifier
	 * @param running  the results that each agent received from a command that was still running, in the order that
	 *                 it received them, by the identifier of the command's item
	 * @throws NullPointerException if any of the arguments are null
	 */
	AppServerEvents(JsonMapper json, Map<String, List<RolloutMessage>> received, Map<String, List<String>> running)
	{
		super(json);
		requireThat(received, "received").isNotNull();
		requireThat(running, "running").isNotNull();
		this.evidence = new AppServerEvidence(received, running);
	}

	@Override
	protected void read(JsonNode event)
	{
		JsonNode params = event.path("params");
		switch (event.path("method").asString(""))
		{
			case "thread/started" -> readThreadStarted(params.path("thread"));
			case "thread/settings/updated" -> readThreadSettings(params);
			case "thread/tokenUsage/updated" -> readTokenUsage(params);
			case "account/rateLimits/updated" -> readRateLimits(params.path("rateLimits"));
			case "turn/started" -> readTurnStarted(params);
			case "turn/completed" -> readTurnCompleted(params);
			case "error" -> readError(params);
			case "item/started" -> readItem(params);
			case "item/completed" ->
			{
				readItem(params);
				evidence.readCompletion(params, rootThread);
				setEvidence(evidence.snapshot(rootThread));
			}
			case "item/agentMessage/delta" -> setOutputProduced();
			case "hook/started", "hook/completed" ->
			{
				readHookRunning(event.path("method").asString("").equals("hook/started"), params.path("run"));
				evidence.readHook(params, rootThread);
				setEvidence(evidence.snapshot(rootThread));
			}
			default ->
			{
			}
		}
	}

	/**
	 * Records an activity item once, updating its completion without changing its invocation order. Only the root
	 * thread's tool and command items join the list of root tool calls, while the number of tool calls of all agents
	 * counts the calls that items of every thread report.
	 *
	 * @param params the notification's parameters, including the owning thread and tool item
	 */
	private void readItem(JsonNode params)
	{
		if (MODEL_ITEMS.contains(params.path("item").path("type").asString("")))
			setOutputProduced();
		if (rootThread == null || text(params.path("threadId")) == null)
			return;
		JsonNode item = params.path("item");
		String id = text(item.path("id"));
		if (id == null)
			return;
		String type = item.path("type").asString("");
		evidence.readActivity(params, rootThread);
		ToolCall call = switch (type)
		{
			case "commandExecution" -> commandCall(item);
			case "collabAgentToolCall", "dynamicToolCall", "mcpToolCall" ->
			{
				String tool = text(item.path("tool"));
				if (tool == null)
					yield null;
				yield new ToolCall(tool, null, null);
			}
			case "fileChange", "webSearch", "imageView", "sleep", "imageGeneration" ->
				new ToolCall(type, null, null);
			default -> null;
		};
		boolean reportsCall = switch (item.path("kind").asString(""))
		{
			case "started" -> true;
			case "interacted" -> true;
			case "interrupted" -> true;
			default -> false;
		};
		boolean reportsCollaborationCall = type.equals("subAgentActivity") && reportsCall;
		if (call != null || reportsCollaborationCall)
		{
			allAgentsCallItems.add(params.path("threadId").asString("") + ":" + id);
			setAllAgentsToolCallCount(allAgentsCallItems.size());
		}
		if (call == null)
		{
			setEvidence(evidence.snapshot(rootThread));
			return;
		}

		evidence.readTool(params, rootThread, call);
		setEvidence(evidence.snapshot(rootThread));
		if (params.path("threadId").asString("").equals(rootThread))
		{
			calls.put(id, call);
			setToolCalls(new ArrayList<>(calls.values()));
		}
	}

	/**
	 * Records that a hook started or completed.
	 *
	 * @param started {@code true} for a {@code hook/started} notification, {@code false} for a
	 *   {@code hook/completed} notification
	 * @param run the notification's {@code run} object
	 */
	private void readHookRunning(boolean started, JsonNode run)
	{
		String id = text(run.path("id"));
		if (id == null)
			id = text(run.path("eventName"));
		if (id == null)
			return;
		if (started)
			setHookStarted(id);
		else
			setHookCompleted(id);
	}

	/**
	 * Reads a command item's reported command and structured exit code, retaining absent values as null.
	 *
	 * @param item the command-execution item
	 * @return the recorded call
	 */
	private static ToolCall commandCall(JsonNode item)
	{
		String command = text(item.path("command"));
		JsonNode code = item.path("exitCode");
		Integer status = null;
		if (command != null && code.isIntegralNumber() && code.canConvertToInt())
			status = code.intValue();
		return new ToolCall("commandExecution", command, status);
	}

	/**
	 * Reads a {@code thread/started} notification.
	 *
	 * @param thread the notification's thread object
	 */
	private void readThreadStarted(JsonNode thread)
	{
		String id = text(thread.path("id"));
		if (id == null || rootThread != null && !rootThread.equals(id))
			return;
		rootThread = id;
		setModel(text(thread.path("model")));
		setReasoning(text(thread.path("reasoningEffort")));
	}

	/**
	 * Reads a {@code thread/settings/updated} notification. The root thread's settings replace the model and
	 * reasoning effort that {@code thread/started} reported, because they are the values that the turn runs at.
	 *
	 * @param params the notification's parameters
	 */
	private void readThreadSettings(JsonNode params)
	{
		String id = text(params.path("threadId"));
		if (id == null)
			return;
		if (rootThread == null)
			rootThread = id;
		if (!rootThread.equals(id))
			return;
		JsonNode settings = params.path("threadSettings");
		String model = text(settings.path("model"));
		if (model != null)
			setModel(model);
		String effort = text(settings.path("effort"));
		if (effort != null)
			setReasoning(effort);
	}

	/**
	 * Names the root from its first turn when the archive omits thread initialization, and records turn ordering.
	 *
	 * @param params the turn-start notification's parameters
	 */
	private void readTurnStarted(JsonNode params)
	{
		if (rootThread == null)
			rootThread = text(params.path("threadId"));
		evidence.readTurn(params, rootThread);
	}

	/**
	 * Reads a {@code thread/tokenUsage/updated} notification.
	 *
	 * @param params the notification's parameters
	 */
	private void readTokenUsage(JsonNode params)
	{
		JsonNode total = params.path("tokenUsage").path("total");
		if (!total.isObject() || !params.path("threadId").isString())
			return;
		setOutputProduced();
		String threadId = params.path("threadId").stringValue();
		TokenUsage threadTotal = counts(total);
		totals.put(threadId, threadTotal);
		JsonNode last = params.path("tokenUsage").path("last");
		if (reportsEveryCount(last))
		{
			addRequest(new RequestUsage(threadId + ":" + threadTotal.input() + ":" + threadTotal.output(),
				counts(last)));
		}
		long input = 0;
		long cached = 0;
		long output = 0;
		long reasoningOutput = 0;
		for (TokenUsage thread : totals.values())
		{
			input += thread.input();
			cached += thread.cachedInput();
			output += thread.output();
			reasoningOutput += thread.reasoningOutput();
		}
		setUsage(new TokenUsage(input, cached, output, reasoningOutput));
	}

	/**
	 * Indicates whether a {@code last} object reports every count that {@link #counts(JsonNode)} reads. A request
	 * whose object lacks one has no counts to report, because a count that the harness did not report is unknown, not
	 * zero.
	 *
	 * @param node the {@code last} object, or a node of another kind or a missing node
	 * @return {@code true} if the node is an object that reports the input, cached input, output and reasoning output
	 *   counts as integers
	 */
	private static boolean reportsEveryCount(JsonNode node)
	{
		return node.isObject() && node.path("inputTokens").isIntegralNumber() &&
			node.path("cachedInputTokens").isIntegralNumber() && node.path("outputTokens").isIntegralNumber() &&
			node.path("reasoningOutputTokens").isIntegralNumber();
	}

	/**
	 * Reads the token counts of a {@code total} or {@code last} object.
	 *
	 * @param node the object
	 * @return the counts, where a count that the object lacks is 0
	 */
	private static TokenUsage counts(JsonNode node)
	{
		return new TokenUsage(node.path("inputTokens").asLong(0), node.path("cachedInputTokens").asLong(0),
			node.path("outputTokens").asLong(0), node.path("reasoningOutputTokens").asLong(0));
	}

	/**
	 * Reads the {@code rateLimits} of an {@code account/rateLimits/updated} notification.
	 *
	 * @param limits the {@code rateLimits} object
	 */
	private void readRateLimits(JsonNode limits)
	{
		List<RateLimitWindow> latest = new ArrayList<>();
		Instant exhausted = null;
		for (String name : List.of("primary", "secondary"))
		{
			JsonNode window = limits.path(name);
			if (!window.path("usedPercent").isNumber() || !window.path("resetsAt").isNumber())
				continue;
			double used = window.path("usedPercent").asDouble();
			Instant resetsAt = Instant.ofEpochSecond(window.path("resetsAt").asLong());
			latest.add(new RateLimitWindow(Math.clamp(used / PERCENT, 0.0, 1.0), resetsAt));
			if (used >= PERCENT && (exhausted == null || resetsAt.isAfter(exhausted)))
				exhausted = resetsAt;
		}
		setWindows(latest);
		if (!limits.path("rateLimitReachedType").isNull() && !limits.path("rateLimitReachedType").isMissingNode())
			setRejection(new Rejection(exhausted));
	}

	/**
	 * Reads a {@code turn/completed} notification.
	 *
	 * @param params the notification's parameters
	 */
	private void readTurnCompleted(JsonNode params)
	{
		if (!params.path("threadId").asString("").equals(rootThread))
			return;
		String status = params.path("turn").path("status").asString("");
		if (!status.equals("completed") && !status.equals("interrupted"))
			setError("Codex turn finished with status " + status);
	}

	/**
	 * Reads an {@code error} notification.
	 *
	 * @param params the notification's parameters
	 */
	private void readError(JsonNode params)
	{
		JsonNode willRetry = params.path("willRetry");
		if (!willRetry.isBoolean() || willRetry.booleanValue())
			return;
		// Codex names the failure kind as the key, such as httpConnectionFailed or responseStreamDisconnected
		for (JsonNode info : params.path("error").path("codexErrorInfo"))
		{
			switch (info.path("httpStatusCode").asInt(0))
			{
				case HTTP_FORBIDDEN -> setRefused();
				case HTTP_TOO_MANY_REQUESTS ->
				{
					if (rejection().isEmpty())
						setRejection(new Rejection(null));
				}
				default ->
				{
				}
			}
		}
	}

	/**
	 * Returns a non-blank string value.
	 *
	 * @param node the JSON node
	 * @return the value, or {@code null} if the node is not a non-blank string
	 */
	private static String text(JsonNode node)
	{
		if (node.isString() && !node.stringValue().isBlank())
			return node.stringValue();
		return null;
	}
}
