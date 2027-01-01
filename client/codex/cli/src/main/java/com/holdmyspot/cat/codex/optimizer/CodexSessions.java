package com.holdmyspot.cat.codex.optimizer;

import static java.nio.charset.StandardCharsets.UTF_8;
import static com.holdmyspot.cat.codex.CodexPluginInfo.HARNESS_ID;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.codex.CommandShell;
import com.holdmyspot.cat.codex.layout.CodexInstallation;
import com.holdmyspot.cat.codex.runner.CodexAuthentication;
import com.holdmyspot.cat.codex.runner.CodexConnectionConfiguration;
import com.holdmyspot.cat.codex.runner.CodexRunnerCli;
import com.holdmyspot.cat.common.runner.AuthenticationEvidence;
import com.holdmyspot.cat.common.runner.RetainedNestedSessionClient;
import com.holdmyspot.cat.codex.secrets.CodexSessionsAccess;
import com.holdmyspot.cat.codex.secrets.CodexSessionsSecrets;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.PortablePaths;
import com.holdmyspot.cat.common.RuleVariableResolver;
import com.holdmyspot.cat.common.optimizer.adapter.Bridge;
import com.holdmyspot.cat.common.optimizer.adapter.HarnessEvents;
import com.holdmyspot.cat.common.optimizer.adapter.PluginFiles;
import com.holdmyspot.cat.common.optimizer.adapter.PromptSources;
import com.holdmyspot.cat.common.optimizer.adapter.RunnerSessions;
import com.holdmyspot.cat.common.optimizer.contract.DerivedSource;
import com.holdmyspot.cat.common.optimizer.evidence.SessionEvidence;
import com.holdmyspot.cat.common.optimizer.execution.story.StoryRefusalException;
import com.holdmyspot.cat.common.optimizer.execution.story.TrialStory;
import com.holdmyspot.cat.common.optimizer.port.SessionRequest;
import com.holdmyspot.cat.common.runner.HarnessEnvironment;
import com.holdmyspot.cat.common.runner.NestedSession;

import java.io.IOException;
import java.io.PrintWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;

import tools.jackson.core.JacksonException;
import tools.jackson.core.TokenStreamLocation;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.dataformat.toml.TomlMapper;

/**
 * Runs nested sessions through the Codex runner.
 * <p>
 * The runner's bridge sends the request's model as {@code thread/start}'s {@code model} and its reasoning effort as
 * {@code turn/start}'s {@code effort}.
 * <p>
 * The runner receives each path of {@link SessionRequest#readOnly()} as {@code --read-only-evidence}, so that an
 * evaluator may read its trial's evidence, but not change it, although every other file of the host project stays
 * denied.
 * <p>
 * Codex can shorten a tool's output before its model receives it. A trial asks the runner for session transcripts, so
 * that it keeps each thread's rollout, which records what the thread's model received, in the
 * {@value NestedSession#SESSION_TRANSCRIPTS} directory beside the transcript, and the tool results that the agents
 * received are read from there.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 */
public final class CodexSessions extends RunnerSessions
{
	static
	{
		CodexSessionsSecrets.setCodexSessionsAccess(new CodexSessionsAccess()
		{
			@Override
			public Bridge newProductionBridge(RunnerSessions.Settings settings, Consumer<String> linkNotices)
			{
				return productionBridge(settings, linkNotices);
			}

			@Override
			public CodexSessions newCodexSessions(RunnerSessions.Settings settings, Bridge bridge)
			{
				return new CodexSessions(settings, bridge);
			}
		});
	}

	/**
	 * The version of the environment that Codex sessions run in. Increment it in every release that changes what a
	 * session's model receives or how its actions take effect, and register the new version with the hash of the
	 * configuration, permission profile and developer instructions that the runner gives a session.
	 */
	private static final int SESSION_ENVIRONMENT_VERSION = 29;
	/**
	 * The CAT release that introduced {@link #SESSION_ENVIRONMENT_VERSION}. Set it to the release that ships a new
	 * version whenever the version changes.
	 */
	private static final String SESSION_ENVIRONMENT_RELEASE = "1.0";
	/**
	 * The version of the evaluator that Codex sessions run. Increment it in every release that changes the evaluator's
	 * role profile, prompts, rubric, decision rule or result schema, or the evidence an evaluator receives for the same
	 * harness events, and register the new version with the hash of the evaluator profile and the rendered evidence
	 * section.
	 */
	private static final int EVALUATOR_VERSION = 25;
	/**
	 * The table of a Codex {@code config.toml} that maps each MCP server's name to the server's settings.
	 */
	private static final String MCP_SERVERS = "mcp_servers";

	/**
	 * Creates a port that runs sessions through the real Codex runner.
	 *
	 * @param settings how the runner is configured
	 * @throws NullPointerException if {@code settings} is null
	 */
	public CodexSessions(Settings settings)
	{
		this(settings, productionBridge(settings));
	}

	/**
	 * Creates a production port whose trials can be recovered through the owning request server.
	 *
	 * @param settings how the runner is configured
	 * @param retainedTrials the authenticated retained-trial client
	 * @throws NullPointerException if an argument is null
	 */
	CodexSessions(Settings settings, RetainedNestedSessionClient retainedTrials)
	{
		super(HARNESS_ID, settings, productionBridge(settings), Optional.of(retainedTrials));
	}

	/**
	 * Creates a port.
	 *
	 * @param settings how the runner is configured
	 * @param bridge runs the runner's bridge
	 * @throws NullPointerException if any argument is null
	 */
	CodexSessions(Settings settings, Bridge bridge)
	{
		super(HARNESS_ID, settings, bridge);
	}

	@Override
	protected Map<String, RuleVariableResolver> ruleVariables(Path artifact)
	{
		return CodexRuleVariables.of(artifact);
	}

	@Override
	public int sessionEnvironmentVersion()
	{
		return SESSION_ENVIRONMENT_VERSION;
	}

	@Override
	public String sessionEnvironmentRelease()
	{
		return SESSION_ENVIRONMENT_RELEASE;
	}

	@Override
	public int evaluatorVersion()
	{
		return EVALUATOR_VERSION;
	}

	@Override
	public String storyForm()
	{
		return CodexStoryExpander.FORM;
	}

	@Override
	protected SessionEvidence expand(TrialStory story, String trialId) throws StoryRefusalException
	{
		return CodexStoryExpander.expand(story, trialId);
	}

	/**
	 * {@inheritDoc}
	 * <p>
	 * Codex reports the exit code of each command that it executes.
	 */
	@Override
	public boolean reportsExitStatus()
	{
		return true;
	}

	/**
	 * {@inheritDoc}
	 * <p>
	 * Outside a nested session, the authentication is the one that the runner takes from the command's source home, as
	 * {@link CodexAuthentication} reads it before the login opens. Its class is unknown for a login that the keyring may
	 * hold, which only the request server's login service reads, while each session's runner records the class that the
	 * service read. Inside a nested session, the nested session's runner passes on its own launch's source home, which
	 * the nested session's commands may not read, so the port reports none.
	 */
	@Override
	public Optional<AuthenticationEvidence> authentication() throws IOException
	{
		Map<String, String> environment = settings().environment();
		if (environment.containsKey(HarnessEnvironment.NESTED_SESSION_VARIABLE))
			return Optional.empty();
		return Optional.of(CodexAuthentication.read(settings().authentication(), environment, Platform.current()).
			evidence());
	}

	@Override
	public List<String> unapprovedHooks(Path plugin) throws IOException
	{
		return CodexHookApprovals.unapproved(plugin, settings().configurationDirectory(),
			JsonMapper.builder().build());
	}

	@Override
	public List<Path> installedPlugins(String name) throws IOException
	{
		return InstalledPlugins.of(settings().configurationDirectory(), name);
	}

	@Override
	public List<String> installedPluginNames() throws IOException
	{
		return InstalledPlugins.names(settings().configurationDirectory());
	}

	@Override
	protected HarnessEvents newEvents(JsonMapper json)
	{
		return new AppServerEvents(json);
	}

	/**
	 * {@inheritDoc}
	 * <p>
	 * The app-server does not report what a thread received from another agent, or what an agent received from a
	 * command that was still running, so the parser also takes those from the rollouts that the runner kept beside the
	 * transcript.
	 */
	@Override
	protected HarnessEvents newTranscriptEvents(Path transcript, JsonMapper json) throws IOException
	{
		requireThat(transcript, "transcript").isNotNull();
		requireThat(json, "json").isNotNull();
		Path rollouts = transcript.resolveSibling(NestedSession.SESSION_TRANSCRIPTS);
		return new AppServerEvents(json, RolloutMessages.read(rollouts, json),
			RolloutRunningCommands.read(rollouts, json));
	}

	/**
	 * {@inheritDoc}
	 * <p>
	 * The results are read from the rollouts that the runner kept beside the transcript.
	 */
	@Override
	protected SessionEvidence readReceived(SessionEvidence activity, Path transcript, JsonMapper json)
		throws IOException
	{
		requireThat(activity, "activity").isNotNull();
		requireThat(transcript, "transcript").isNotNull();
		requireThat(json, "json").isNotNull();
		List<String> received = RolloutToolResults.read(transcript.resolveSibling(NestedSession.SESSION_TRANSCRIPTS),
			json);
		return new SessionEvidence(activity.entries(), received, activity.commands());
	}

	/**
	 * {@inheritDoc}
	 * <p>
	 * Codex reads the first nonempty file at the project root: {@code AGENTS.override.md}, then {@code AGENTS.md},
	 * then the parent's configured fallback filenames in order. An explicit zero-byte instruction limit disables
	 * project instructions.
	 */
	@Override
	protected List<DerivedSource> instructionFiles(Path project) throws IOException
	{
		requireThat(project, "project").isNotNull();
		Path configuration = new CodexInstallation(settings().configurationDirectory().toAbsolutePath()).
			configuration();
		Optional<String> selected;
		try
		{
			selected = CodexConnectionConfiguration.instructionSettings(configuration);
		}
		catch (IOException e)
		{
			if (e.getCause() instanceof JacksonException parserFailure)
			{
				TokenStreamLocation location = parserFailure.getLocation();
				throw new IOException(e.getMessage() + " at line " + location.getLineNr() + ", column " +
					location.getColumnNr(), e);
			}
			throw e;
		}
		JsonNode values;
		try
		{
			values = TomlMapper.builder().build().readTree(selected.orElse(""));
		}
		catch (JacksonException e)
		{
			throw new IOException("Cannot parse Codex instruction settings from " + configuration, e);
		}
		JsonNode limit = values.path("project_doc_max_bytes");
		boolean instructionsDisabled = limit.isIntegralNumber() && limit.bigIntegerValue().signum() == 0;
		if (instructionsDisabled)
			return List.of();

		List<String> filenames = new ArrayList<>(List.of("AGENTS.override.md", "AGENTS.md"));
		filenames.addAll(values.path("project_doc_fallback_filenames").values().stream().map(JsonNode::asString).
			toList());
		for (String name : filenames)
		{
			Path file = project.resolve(name);
			boolean hasInstructions = Files.isRegularFile(file) && Files.size(file) > 0;
			if (hasInstructions)
				return List.of(new DerivedSource(name, "Codex reads " + name + " at the project root in every session"));
		}
		return List.of();
	}

	@Override
	protected PromptSources newPromptSources(JsonMapper json, Map<String, Path> directories)
	{
		return new AppServerPromptSources(json, directories);
	}

	/**
	 * {@inheritDoc}
	 * <p>
	 * Codex registers the hooks of the project's {@code .codex/hooks.json}.
	 */
	@Override
	protected List<Path> projectHookFiles()
	{
		return List.of(CodexInstallation.defaultHome().resolve("hooks.json"));
	}

	/**
	 * {@inheritDoc}
	 * <p>
	 * CAT marks the project untrusted in each Codex trial, so that Codex loads none of the project's settings from
	 * {@code .codex/config.toml} and {@code .codex/hooks.json}.
	 */
	@Override
	public List<Path> unloadedSettingsFiles()
	{
		return List.of(CodexInstallation.defaultConfiguration(), CodexInstallation.defaultHome().resolve("hooks.json"));
	}

	/**
	 * {@inheritDoc}
	 * <p>
	 * Lists each MCP server of {@code .codex/config.toml} that is not disabled, then the names of that file's other
	 * top-level settings, without their values, then each hook of {@code .codex/hooks.json} with its event and command.
	 * A file that is empty lists nothing.
	 *
	 * @throws IOException if a file exists but cannot be read or parsed; the message names the file
	 */
	@Override
	public List<String> unloadedSettings(Path project) throws IOException
	{
		requireThat(project, "project").isNotNull();
		List<String> settings = new ArrayList<>();
		Path configurationFile = CodexInstallation.defaultConfiguration();
		Optional<JsonNode> configuration = readProjectSettings(project.resolve(configurationFile),
			TomlMapper.builder().build());
		if (configuration.isPresent())
			settings.addAll(describeConfiguration(configuration.get(), configurationFile));

		Path hooksFile = CodexInstallation.defaultHome().resolve("hooks.json");
		Optional<JsonNode> hooks = readProjectSettings(project.resolve(hooksFile), settings().scope().json());
		if (hooks.isPresent())
			settings.addAll(describeHooks(hooks.get().path("hooks"), hooksFile));
		return List.copyOf(settings);
	}

	/**
	 * Reads one settings file of a project.
	 *
	 * @param file   the settings file
	 * @param mapper the mapper of the file's format
	 * @return the file's object, or empty if the file is absent, empty, the null device or a sandbox placeholder
	 * @throws IOException if the file exists but cannot be read or parsed; the message names the file
	 */
	private static Optional<JsonNode> readProjectSettings(Path file, ObjectMapper mapper) throws IOException
	{
		boolean isEmptyFile = Files.isRegularFile(file) && Files.size(file) == 0;
		if (isEmptyFile)
			return Optional.empty();
		return readConfigurationFile(file, mapper);
	}

	/**
	 * Describes what a project's Codex configuration holds.
	 *
	 * @param configuration the configuration
	 * @param file          the configuration file, as the descriptions name it
	 * @return a sentence fragment for each MCP server that is not disabled, followed by one that names every other
	 *   top-level setting, if there is any
	 */
	private static List<String> describeConfiguration(JsonNode configuration, Path file)
	{
		List<String> descriptions =
			new ArrayList<>(describeServers(enabledEntries(configuration.path(MCP_SERVERS)), file));
		List<String> otherSettings = new ArrayList<>(configuration.propertyNames());
		otherSettings.remove(MCP_SERVERS);
		if (otherSettings.isEmpty())
			return descriptions;
		String noun;
		if (otherSettings.size() == 1)
			noun = "setting";
		else
			noun = "settings";
		descriptions.add("the " + noun + " `" + String.join("`, `", otherSettings) + "` of `" + PortablePaths.text(file) +
			"`");
		return descriptions;
	}

	/**
	 * {@inheritDoc}
	 * <p>
	 * Codex runs a hook's command in its command shell: {@code commandWindows}, if the hook declares it, in PowerShell
	 * on Windows, and {@code command} otherwise.
	 */
	@Override
	protected Optional<List<String>> hookProcess(JsonNode hook)
	{
		requireThat(hook, "hook").isNotNull();
		CommandShell shell = CommandShell.current();
		String command = hook.path("command").asString("");
		JsonNode windows = hook.path("commandWindows");
		if (shell == CommandShell.POWERSHELL && windows.isString())
			command = windows.asString();
		return Optional.of(shell.processArguments(command, settings().environment()));
	}

	@Override
	protected String pluginRootVariable()
	{
		return "PLUGIN_ROOT";
	}

	/**
	 * {@inheritDoc}
	 * <p>
	 * Codex reads its configuration from {@code CODEX_HOME}.
	 */
	@Override
	protected Map<String, String> harnessHome(Path home)
	{
		requireThat(home, "home").isNotNull();
		return Map.of("CODEX_HOME", home.resolve(CodexInstallation.defaultHome()).toString());
	}

	/**
	 * {@inheritDoc}
	 * <p>
	 * Codex reads the project's MCP servers from the {@code mcp_servers} table of {@code .codex/config.toml}.
	 */
	@Override
	protected List<McpServer> projectMcpServers(Path project) throws IOException
	{
		requireThat(project, "project").isNotNull();
		Path file = CodexInstallation.defaultConfiguration();
		Path configuration = project.resolve(file);
		JsonNode root = readConfigurationFile(configuration, TomlMapper.builder().build()).
			orElse(JsonMapper.builder().build().missingNode());
		return mcpServers(file, root.path(MCP_SERVERS));
	}

	/**
	 * {@inheritDoc}
	 * <p>
	 * Codex reads the user's hooks from {@code hooks.json} in its home directory, and the user's plugins and MCP
	 * servers from the {@code plugins} and {@code mcp_servers} tables of {@code config.toml} there. An entry whose
	 * {@code enabled} key is {@code false} is disabled.
	 */
	@Override
	protected UserConfiguration userConfiguration() throws IOException
	{
		Path home = settings().configurationDirectory();
		Path configuration = new CodexInstallation(home.toAbsolutePath()).configuration();
		JsonNode root = readConfigurationFile(configuration, TomlMapper.builder().build()).
			orElse(JsonMapper.builder().build().missingNode());
		return new UserConfiguration(home.resolve("hooks.json"), enabledEntries(root.path("plugins")), configuration,
			enabledEntries(root.path(MCP_SERVERS)));
	}

	/**
	 * Lists the entries of a configuration table that are not disabled.
	 *
	 * @param table the table that maps each entry's name to its settings; any other value holds no entry
	 * @return the names of the entries whose {@code enabled} key is not {@code false}, in declaration order
	 */
	private static List<String> enabledEntries(JsonNode table)
	{
		List<String> names = new ArrayList<>();
		if (!table.isObject())
			return names;
		for (String name : table.propertyNames())
		{
			if (table.get(name).path("enabled").asBoolean(true))
				names.add(name);
		}
		return names;
	}

	/**
	 * {@inheritDoc}
	 * <p>
	 * Codex registers the hooks of each hooks file that the manifest's {@code hooks} property names and of each
	 * declaration that the property holds inline, or of {@code hooks/hooks.json} if the manifest declares no hooks.
	 */
	@Override
	protected List<HookDeclaration> pluginHooks(PluginFiles plugin, JsonMapper json) throws IOException
	{
		requireThat(plugin, "plugin").isNotNull();
		requireThat(json, "json").isNotNull();
		List<HookDeclaration> declarations = new ArrayList<>();
		for (CodexHookApprovals.HookSource source : CodexHookApprovals.sources(plugin::resolve, json))
			declarations.add(new HookDeclaration(source.file(), source.declaration().path("hooks")));
		return declarations;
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
		return List.of();
	}

	/**
	 * Creates the bridge through the production Codex launch route.
	 *
	 * @param settings how the runner is configured
	 * @return the runner bridge
	 * @throws NullPointerException if settings is null
	 */
	private static Bridge productionBridge(Settings settings)
	{
		return productionBridge(settings, new PrintWriter(System.err, true, UTF_8)::println);
	}

	/**
	 * Creates the bridge through the production Codex launch route.
	 *
	 * @param settings    how the runner is configured
	 * @param linkNotices receives what opening the session directory says about the links that it removed there
	 * @return the runner bridge
	 * @throws NullPointerException if any argument is null
	 */
	private static Bridge productionBridge(Settings settings, Consumer<String> linkNotices)
	{
		requireThat(settings, "settings").isNotNull();
		return productionBridge(settings, HARNESS_ID, CodexRunnerCli.MARKERS.running(settings.environment()),
			CodexInstalledCopies.in(settings.configurationDirectory()), linkNotices);
	}
}
