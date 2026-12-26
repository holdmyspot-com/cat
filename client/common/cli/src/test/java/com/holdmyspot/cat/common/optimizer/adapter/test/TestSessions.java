package com.holdmyspot.cat.common.optimizer.adapter.test;

import com.holdmyspot.cat.common.RuleVariableResolver;
import com.holdmyspot.cat.common.optimizer.adapter.Bridge;
import com.holdmyspot.cat.common.optimizer.adapter.HarnessEvents;
import com.holdmyspot.cat.common.optimizer.adapter.PluginFiles;
import com.holdmyspot.cat.common.optimizer.adapter.PromptSources;
import com.holdmyspot.cat.common.optimizer.adapter.RunnerSessions;
import com.holdmyspot.cat.common.optimizer.contract.DerivedSource;
import com.holdmyspot.cat.common.optimizer.contract.ToolCall;
import com.holdmyspot.cat.common.optimizer.evidence.SessionEvidence;
import com.holdmyspot.cat.common.optimizer.execution.story.TrialStory;
import com.holdmyspot.cat.common.optimizer.port.RateLimitWindow;
import com.holdmyspot.cat.common.optimizer.port.TokenUsage;

import com.holdmyspot.cat.common.runner.AuthenticationEvidence;
import com.holdmyspot.cat.common.runner.RetainedNestedSessionClient;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Runs sessions of the generic harness {@value #HARNESS}, whose events report only the model, its token usage and
 * rate-limit windows, whether the model produced output, the tool calls of its agents, whether a hook is running, and
 * whether the provider rejected or refused a request.
 */
public final class TestSessions extends RunnerSessions
{
	/**
	 * The harness's identifier.
	 */
	static final String HARNESS = "harness";
	/**
	 * An event that reports model output.
	 */
	static final String OUTPUT_EVENT = "{\"type\":\"output\"}";
	/**
	 * An event that reports the model {@code model-a}.
	 */
	static final String MODEL_EVENT = "{\"type\":\"model\",\"model\":\"model-a\"}";
	/**
	 * An event that reports a token usage of 10 input and 5 output tokens.
	 */
	static final String USAGE_EVENT = "{\"type\":\"usage\",\"input\":10,\"output\":5}";
	/**
	 * An event that reports a tool call of the session's root agent.
	 */
	static final String TOOL_EVENT = "{\"type\":\"tool\"}";
	/**
	 * An event that reports a tool call of a child agent of the session.
	 */
	static final String CHILD_TOOL_EVENT = "{\"type\":\"tool\",\"agent\":\"child\"}";
	/**
	 * The rate-limit window that {@link #WINDOW_EVENT} reports.
	 */
	static final RateLimitWindow WINDOW = new RateLimitWindow(0.25, Instant.ofEpochSecond(1_792_455_600L));
	/**
	 * An event that reports the rate-limit window {@link #WINDOW}.
	 */
	static final String WINDOW_EVENT = "{\"type\":\"window\",\"utilization\":0.25,\"resetsAt\":1792455600}";
	/**
	 * An event that reports that the hook {@code hook} started.
	 */
	static final String HOOK_STARTED_EVENT = "{\"type\":\"hook_started\",\"id\":\"hook\"}";
	/**
	 * An event that reports that the hook {@code hook} completed.
	 */
	static final String HOOK_COMPLETED_EVENT = "{\"type\":\"hook_completed\",\"id\":\"hook\"}";
	/**
	 * An event that reports a rate-limit rejection without a reset time.
	 */
	static final String REJECTED_EVENT = "{\"type\":\"rejected\"}";
	/**
	 * An event that reports that the provider refused a request and the harness gave up on it.
	 */
	static final String REFUSED_EVENT = "{\"type\":\"refused\"}";
	/**
	 * The instruction file that the harness reads at the project root.
	 */
	static final String INSTRUCTIONS = "HARNESS.md";
	/**
	 * The rule that loads {@link #INSTRUCTIONS}.
	 */
	static final String INSTRUCTIONS_RULE = "The harness reads HARNESS.md at the project root in every session";

	/**
	 * Creates a port.
	 *
	 * @param settings how the runner is configured
	 * @param bridge runs the runner's bridge
	 */
	TestSessions(Settings settings, Bridge bridge)
	{
		this(HARNESS, settings, bridge);
	}

	/**
	 * Creates a port with a retained session client.
	 *
	 * @param settings how the runner is configured
	 * @param bridge runs the runner's bridge
	 * @param retained the client that can inspect retained sessions
	 */
	TestSessions(Settings settings, Bridge bridge, RetainedNestedSessionClient retained)
	{
		super(HARNESS, settings, bridge, Optional.of(retained));
	}

	/**
	 * Creates a port for a harness that a nested session's runner serves, such as {@code claude}.
	 *
	 * @param harness  the harness's identifier
	 * @param settings how the runner is configured
	 * @param bridge   runs the runner's bridge
	 */
	public TestSessions(String harness, Settings settings, Bridge bridge)
	{
		super(harness, settings, bridge);
	}

	@Override
	protected Map<String, RuleVariableResolver> ruleVariables(Path artifact)
	{
		return Map.of();
	}

	@Override
	public int sessionEnvironmentVersion()
	{
		return 1;
	}

	@Override
	public String sessionEnvironmentRelease()
	{
		return "0.1";
	}

	@Override
	public int evaluatorVersion()
	{
		return 1;
	}

	@Override
	public String storyForm()
	{
		return "test-story-1";
	}

	@Override
	protected SessionEvidence expand(TrialStory story, String trialId)
	{
		throw new UnsupportedOperationException("The test harness expands no story");
	}

	@Override
	public boolean reportsExitStatus()
	{
		return true;
	}

	@Override
	public Optional<AuthenticationEvidence> authentication()
	{
		return Optional.empty();
	}

	@Override
	public List<String> unapprovedHooks(Path plugin)
	{
		return List.of();
	}

	@Override
	public List<Path> installedPlugins(String name)
	{
		return List.of();
	}

	@Override
	public List<String> installedPluginNames()
	{
		return List.of();
	}

	@Override
	protected List<DerivedSource> instructionFiles(Path project)
	{
		if (Files.isRegularFile(project.resolve(INSTRUCTIONS)))
			return List.of(new DerivedSource(INSTRUCTIONS, INSTRUCTIONS_RULE));
		return List.of();
	}

	@Override
	protected HarnessEvents newEvents(JsonMapper json)
	{
		return new Events(json);
	}

	@Override
	protected PromptSources newPromptSources(JsonMapper json, Map<String, Path> directories)
	{
		return new Sources(json, directories);
	}

	@Override
	protected List<String> readOnlyArguments(List<Path> evidence)
	{
		List<String> arguments = new ArrayList<>();
		for (Path path : evidence)
			arguments.addAll(List.of("--read-only-evidence", path.toString()));
		return arguments;
	}

	@Override
	protected List<String> controlSourceArguments()
	{
		return List.of("--control-source");
	}

	@Override
	protected List<Path> projectHookFiles()
	{
		return List.of();
	}

	@Override
	protected Optional<List<String>> hookProcess(JsonNode hook)
	{
		return Optional.empty();
	}

	@Override
	protected String pluginRootVariable()
	{
		return "PLUGIN_ROOT";
	}

	@Override
	protected Map<String, String> harnessHome(Path home)
	{
		return Map.of();
	}

	@Override
	protected UserConfiguration userConfiguration()
	{
		Path directory = settings().configurationDirectory();
		return new UserConfiguration(directory.resolve("hooks.json"), List.of(), directory.resolve("servers.json"),
			List.of());
	}

	@Override
	protected List<McpServer> projectMcpServers(Path project)
	{
		return List.of();
	}

	@Override
	protected List<HookDeclaration> pluginHooks(PluginFiles plugin, JsonMapper json)
	{
		return List.of();
	}

	/**
	 * Harness events that report the model, its token usage, a rate-limit window, model output, tool calls, hooks,
	 * rejections and refusals, and nothing else. Each tool event is a separate call. Only the root agent's calls join the
	 * list of tool calls, while the number of tool calls of all agents counts each agent's calls.
	 */
	static final class Events extends HarnessEvents
	{
		private final List<ToolCall> rootCalls = new ArrayList<>();
		private int callsOfAllAgents;

		/**
		 * Creates a parser.
		 *
		 * @param json the JSON mapper
		 */
		Events(JsonMapper json)
		{
			super(json);
		}

		@Override
		protected void read(JsonNode event)
		{
			String id = event.path("id").asString("");
			switch (event.path("type").asString(""))
			{
				case "model" -> setModel(event.path("model").asString());
				case "usage" -> setUsage(new TokenUsage(event.path("input").asLong(), 0, event.path("output").asLong(), 0));
				case "window" -> setWindows(List.of(new RateLimitWindow(event.path("utilization").asDouble(),
					Instant.ofEpochSecond(event.path("resetsAt").asLong()))));
				case "output" -> setOutputProduced();
				case "tool" -> readToolCall(event.path("agent").isMissingNode());
				case "hook_started" -> setHookStarted(id);
				case "hook_completed" -> setHookCompleted(id);
				case "rejected" -> setRejection(new Rejection(null));
				case "refused" -> setRefused();
				default ->
				{
				}
			}
		}

		/**
		 * Records a tool call.
		 *
		 * @param isRootCall {@code true} if the session's root agent made the call
		 */
		private void readToolCall(boolean isRootCall)
		{
			callsOfAllAgents = callsOfAllAgents + 1;
			setAllAgentsToolCallCount(callsOfAllAgents);
			if (isRootCall)
			{
				rootCalls.add(new ToolCall("tool", null, null));
				setToolCalls(rootCalls);
			}
		}
	}

	/**
	 * Harness events that report no prompt source.
	 */
	static final class Sources extends PromptSources
	{
		/**
		 * Creates an observation.
		 *
		 * @param json the JSON mapper
		 * @param directories maps each placeholder to a directory
		 */
		Sources(JsonMapper json, Map<String, Path> directories)
		{
			super(json, directories);
		}

		@Override
		protected void read(JsonNode event)
		{
		}
	}
}
