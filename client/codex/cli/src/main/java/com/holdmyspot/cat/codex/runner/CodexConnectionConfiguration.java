package com.holdmyspot.cat.codex.runner;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.codex.CodexReadPart;
import com.holdmyspot.cat.codex.layout.CodexSystemFolder;
import com.holdmyspot.cat.common.BoundedInput;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.runner.HarnessDependencyCaches;
import com.holdmyspot.cat.common.runner.ProtectedProjectFiles;
import com.holdmyspot.cat.common.runner.SessionCommandLimits;
import com.holdmyspot.cat.common.runner.SessionRequestAccess;
import com.holdmyspot.cat.common.runner.policy.ChildNeeds;
import com.holdmyspot.cat.common.runner.policy.ChildPolicy;
import com.holdmyspot.cat.common.runner.policy.ExtraPermissions;
import com.holdmyspot.cat.common.runner.policy.ParentPolicy;
import com.holdmyspot.cat.common.runner.policy.RealPaths;
import com.holdmyspot.cat.common.runner.policy.SessionRefusedException;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import java.util.StringJoiner;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;
import tools.jackson.dataformat.toml.TomlMapper;

/**
 * Copies connection, project instruction and multi-agent settings for an isolated Codex process.
 */
public final class CodexConnectionConfiguration
{
	/**
	 * The largest size in bytes of a Codex configuration file or hooks file that CAT reads, far above the size that a
	 * person or a tool writes. CAT refuses a larger one.
	 */
	static final int MAXIMUM_CONFIGURATION_BYTES = 1_048_576;
	private static final String STARTUP_UPDATE_CHECK = "check_for_update_on_startup = false";
	static final String RUNNER_PERMISSION_PROFILE = "cat-runner";
	/**
	 * The sandbox mode of a session whose parent has no sandbox, under which Codex runs its commands without one.
	 */
	static final String FULL_ACCESS_MODE = "danger-full-access";
	private static final String VALIDATOR_PERMISSION_PROFILE = "cat-validator";
	private static final String DENIED_READS_PERMISSION_PROFILE = "cat-denied-reads";
	private static final String TEMPORARY_DIRECTORY = ":tmpdir";
	/**
	 * The {@code [features]} entry that makes Codex limit a profile's network to its {@code domains}.
	 */
	static final String NETWORK_PROXY_FEATURE = "network_proxy";
	/**
	 * The permission profiles that CAT gives a session's thread.
	 */
	private static final String MOUNTED_RUNNER_PERMISSION_PROFILE = "cat-mounted-runner";
	private static final List<String> SESSION_PERMISSION_PROFILES = List.of("cat-runner", "cat-validator",
		"cat-denied-reads", MOUNTED_RUNNER_PERMISSION_PROFILE);
	/**
	 * The top-level settings of the runner's own configuration that a session keeps. The settings that choose the
	 * session's credential and model host come from the launch's source home instead.
	 */
	private static final Set<String> CONNECTION_SETTINGS = Set.of("model", "model_reasoning_effort");
	/**
	 * The settings that choose a session's credential or its model host, which the session takes from its source home
	 * alone.
	 */
	private static final List<String> CREDENTIAL_SETTINGS = List.of("openai_base_url", "forced_login_method",
		"model_provider", "model_providers");
	/**
	 * The {@code [features]} entries that decide whether and how a session may start subagents.
	 */
	private static final List<String> MULTI_AGENT_FEATURES = List.of("multi_agent", "multi_agent_v2");
	/**
	 * The {@code [agents]} entries that enable the multi-agent tools and limit the subagents a session may start.
	 * {@code max_concurrent_threads_per_session} is another name of {@code max_threads}.
	 */
	private static final Set<String> AGENT_LIMITS = Set.of("enabled", "max_threads",
		"max_concurrent_threads_per_session", "max_depth", "job_max_runtime_seconds", "interrupt_message");
	/**
	 * The {@code [agents]} entries that a system or managed layer may set: the subagent limits and the model and
	 * reasoning effort of a subagent whose start names none. Every other entry declares a role, which can name a
	 * configuration file that Codex loads.
	 */
	private static final Set<String> HARMLESS_AGENT_KEYS = Stream.concat(AGENT_LIMITS.stream(),
		Stream.of("default_subagent_model", "default_subagent_reasoning_effort")).
		collect(Collectors.toUnmodifiableSet());
	/**
	 * Every top-level setting that the configuration schema of Codex {@code rust-v0.180.0}
	 * ({@code codex-rs/core/config.schema.json}) publishes. A system or managed layer may set one of them only if
	 * {@link #HARMLESS_LAYER_SETTINGS} lists it or {@code requireNarrowingSetting} checks its value. A setting that
	 * the schema does not publish passes, because CAT knows no effect of it.
	 */
	private static final Set<String> PUBLISHED_LAYER_SETTINGS = Set.of("""
		agents allow_login_shell allow_symlinked_codex_home analytics approval_policy approvals_reviewer apps
		apps_mcp_product_sku audio auto_review background_terminal_max_timeout browser_use chatgpt_base_url
		check_for_update_on_startup cli_auth_credentials_store cloud code_mode compact_prompt computer_use daybreak
		default_permissions desktop developer_instructions disable_paste_burst experimental_compact_prompt_file
		experimental_realtime_start_instructions experimental_realtime_webrtc_call_base_url
		experimental_realtime_ws_backend_prompt experimental_realtime_ws_base_url experimental_realtime_ws_model
		experimental_realtime_ws_startup_context experimental_thread_store experimental_use_unified_exec_tool features
		feedback file_opener forced_chatgpt_workspace_id forced_login_method ghost_snapshot goals hide_agent_reasoning
		history hooks include_apps_instructions include_collaboration_mode_instructions include_environment_context
		include_environment_context_time include_permissions_instructions instructions log_dir marketplaces
		mcp_enterprise_managed_auth mcp_oauth_callback_port mcp_oauth_callback_url mcp_oauth_credentials_store
		mcp_optional_startup_grace_ms mcp_servers memories model model_auto_compact_token_limit
		model_auto_compact_token_limit_scope model_catalog_json model_context_window model_instructions_file
		model_post_turn_compact_threshold_percent model_provider model_providers model_reasoning_effort
		model_reasoning_summary model_verbosity notice notify openai_base_url orchestrator oss_provider otel permissions
		personality plan_mode_reasoning_effort plugins profile profiles project_doc_fallback_filenames
		project_doc_max_bytes project_root_markers projects realtime responses responses_api_metadata review_model
		rollout_trace sandbox_mode sandbox_workspace_write service_tier shell_environment_policy
		show_raw_agent_reasoning skills sqlite_home suppress_unstable_features_warning thread_unload_delay_secs
		tool_output_token_limit tool_suggest tools tui web_search windows
		""".strip().split("\\s+"));
	/**
	 * The top-level settings that a system or managed layer may set to any value. They choose the model and how it
	 * answers, its instructions, what Codex records and reports, and how Codex's terminal interface looks, which no
	 * session of CAT's shows. None lets a command reach more, chooses a file, a server or a destination that Codex
	 * uses, or names a program that Codex starts.
	 */
	private static final Set<String> HARMLESS_LAYER_SETTINGS = Set.of("allow_login_shell", "analytics",
		"background_terminal_max_timeout", "check_for_update_on_startup", "compact_prompt",
		"developer_instructions", "disable_paste_burst", "feedback", "file_opener", "forced_chatgpt_workspace_id",
		"ghost_snapshot", "hide_agent_reasoning", "history", "include_apps_instructions",
		"include_collaboration_mode_instructions", "include_environment_context", "include_environment_context_time",
		"include_permissions_instructions", "instructions", "model", "model_auto_compact_token_limit",
		"model_auto_compact_token_limit_scope", "model_context_window", "model_post_turn_compact_threshold_percent",
		"model_reasoning_effort", "model_reasoning_summary", "model_verbosity", "notice", "personality",
		"plan_mode_reasoning_effort", "project_doc_max_bytes", "review_model", "service_tier",
		"show_raw_agent_reasoning", "suppress_unstable_features_warning", "thread_unload_delay_secs",
		"tool_output_token_limit", "tui");
	/**
	 * Every {@code [features]} entry that the configuration schema of Codex {@code rust-v0.180.0} publishes. A system
	 * or managed layer may set one of them only to a boolean that {@link #SELECTABLE_FEATURES} or
	 * {@link #REMOVABLE_FEATURES} allows, and {@code network_proxy} only as {@code isHarmlessFeature} says. An
	 * entry that the schema does not publish passes, because CAT knows no effect of it.
	 */
	private static final Set<String> PUBLISHED_FEATURES = Set.of("""
		agent_message_board agent_message_board_mcp analytics_plan_history api_key_cyber_access_programs
		api_key_model_discovery app_server_websocket_compression apply_patch_freeform apply_patch_preserve_line_endings
		apply_patch_streaming_events apps apps_early_resource_discovery apps_mcp_path_override async_compaction
		async_compaction_root_only auth_elicitation background_paginated_rollout_migration bedrock_setup_wizard
		browser_annotation_api browser_use browser_use_external browser_use_full_cdp_access catalog_apps_instructions
		chatgpt_account_switching chronicle cli_daybreak cli_resume_account_check code_mode code_mode_all_tools_schema
		code_mode_buffered_exec code_mode_host code_mode_host_grpc code_mode_host_output_truncation code_mode_interrupt
		code_mode_mcp_result_dedup code_mode_only code_mode_only_strict_3p_tools code_mode_prewarm
		code_mode_schema_composition code_mode_tool_description_first code_mode_tool_search codex_apps_mcp_2026_07_28
		codex_git_commit codex_hooks collab collaboration_modes command_sessions_world_state compact_filesystem_context
		compaction_image_budget compress_skill_paths computer_use concurrent_reasoning_summaries config_tools
		connector_tool_result_passthrough connectors content_item_kinds context_management credential_masking
		critical_path_timing current_time_reminder cwd_relative_turn_diffs daemon_auto_start daemon_updates
		daybreak_program_propagation default_mode_request_user_input defer_async_user_messaging defer_current_time_tool
		defer_environment_context defer_goal_tools defer_image_generation defer_mailbox_preemption deferred_executor
		deferred_tool_world_state elevated_windows_sandbox enable_experimental_windows_sandbox enable_fanout
		enable_mcp_apps enable_request_compression exec_permission_approvals executed_tool_call_metadata
		executor_capability_discovery executor_capability_discovery_v2 experimental_use_unified_exec_tool
		experimental_windows_sandbox external_agent_memory_import external_migration fast_mode file_backed_tool_audio
		gateway_setup_wizard gcp_setup_wizard goals guardian_approval guardian_audio_transcription
		guardian_conversation_history_tools guardian_denial_reconsideration guardian_enhanced_node_repl_transcripts
		guardian_ext guardian_include_additional_context guardian_native_action_framing
		guardian_native_multi_agent_history guardian_nested_approval_context guardian_node_repl_transcript_images
		guardian_recorded_items guardian_reuse_parent_compaction guardian_root_handoff_context
		guardian_trust_orchestrator_connectors guardianv2 guardianv2_decisions_comparison guardianv3
		hide_model_catalog_in_context hooks host_skills_read image_detail_original image_generation
		image_generation_animation image_resize_notice imagegenext in_app_browser in_app_chat in_app_dictation
		in_app_local_automation in_app_updates in_app_voice incremental_exec_tools incremental_tools
		incremental_tools_legacy instant_interrupt interrupt_on_cancel item_ids js_repl js_repl_tools_only
		local_thread_store_compression local_thread_store_shared_compression login_shell_package_path mcp_2026_07_28
		mcp_connection_sharing mcp_direct_call_mixed_output mcp_lazy_stdio_startup mcp_oauth_refresh_coordination
		mcp_refresh_reason_telemetry mcp_shared_repl_cwd mcp_tool_list_changed memories memory_tool mentions_v2
		model_catalog_in_context model_catalog_lookup multi_agent multi_agent_mode multi_agent_v2
		multi_agent_v2_dynamic_tools multi_env_copy_file multi_environment_mcp network_proxy non_prefixed_mcp_tool_names
		nonfatal_clock_read_errors omit_app_server_notification_media omit_skill_descriptions
		omit_tool_namespace_descriptions output_token_replay pathless_host_skills per_environment_context personality
		pets pets_creation plugin_discovery_prefetch plugin_hooks plugin_sharing plugins powershell_shell_version
		prediction_preserve_parent_tools prefer_mxc prefer_search_mcp prevent_idle_sleep psp realtime_conversation
		realtime_frames_local reasoning_effort_override recommended_plugins remote_compaction_v2 remote_control
		remote_models remote_plugin request_permissions request_permissions_tool request_rule resize_all_images
		respect_system_proxy responses_websockets responses_websockets_v2 restored_history_prewarm
		retain_client_developer_messages retain_client_tool_outputs reuse_executor_config_for_mcp rollout_budget
		rollout_image_blobs runtime_agent_instances runtime_metrics safe_image_decoder search_tool secret_auth_storage
		send_async_message send_message_to_user_async shell_snapshot shell_snapshot_v2 shell_tool shell_zsh_fork
		simplified_selection_hints skill_catalog_deltas skill_env_var_dependency_prompt skill_mcp_dependency_install
		skill_search skip_host_skill_discovery sleep_tool sqlite stable_environment_tools standalone_web_search
		statsig_gates steer step_model_switching subagent_default_context_limits subagent_thread_environments
		suppress_model_change_announcements system_proxy_fallback telepathy terminal_resize_reflow
		terminal_visualization_instructions token_budget tool_call_mcp_elicitation tool_registry tool_search
		tool_search_always_defer_mcp_tools tool_suggest transcript_v2 tui_app_server tui_dots tui_extensions_statusline
		tui_multi_backend tui_workspace ultrafast_mode unavailable_dummy_tools unbounded_connection_retries undo
		unified_exec unified_exec_tty unified_exec_zsh_fork unified_image_budget untrusted_as_tool_output
		use_agent_identity use_legacy_landlock use_linux_sandbox_bwrap use_xaa utc_environment_date view_image
		wake_on_agent_messages web_search web_search_cached web_search_indexed_default web_search_request
		windows_sandbox_service workspace_dependencies workspace_owner_usage_nudge worktrees write_stdin_approval
		""".strip().split("\\s+"));
	/**
	 * The features that a system or managed layer may turn on or off: they change how fast the model answers, whether
	 * the session may start subagents and which Windows sandbox its commands run in.
	 */
	private static final Set<String> SELECTABLE_FEATURES = Set.of("fast_mode", "multi_agent", "multi_agent_v2",
		"prefer_mxc", "ultrafast_mode");
	/**
	 * The features that a system or managed layer may turn off but not on: each gives the model or Codex a
	 * capability, such as a tool, plugins, hooks or a way to ask for more permissions, which turning it off takes
	 * away.
	 */
	private static final Set<String> REMOVABLE_FEATURES = Set.of("apps", "browser_use", "browser_use_external",
		"browser_use_full_cdp_access", "chronicle", "code_mode", "code_mode_host", "codex_hooks", "computer_use",
		"connectors", "deferred_executor", "enable_mcp_apps", "exec_permission_approvals", "external_migration",
		"goals", "hooks", "image_generation", "imagegenext", "in_app_browser", "js_repl", "memories", "memory_tool",
		"plugin_hooks", "plugin_sharing", "plugins", "remote_control", "remote_plugin", "request_permissions",
		"request_permissions_tool", "request_rule", "search_tool", "shell_tool", "standalone_web_search", "telepathy",
		"unified_exec", "view_image", "web_search", "web_search_cached", "web_search_request");
	/**
	 * The {@code web_search} values that a system or managed layer may set, under which Codex fetches no live page.
	 */
	private static final Set<String> HARMLESS_WEB_SEARCH_MODES = Set.of("disabled", "cached");
	/**
	 * The {@code [windows]} entries that a system or managed layer may set: the ones that choose the Windows sandbox
	 * implementation, which CAT reads when it chooses the session's.
	 */
	private static final Set<String> WINDOWS_SELECTION_KEYS = Set.of("sandbox", "allow_mxc");
	static final List<String> CAT_HOOK_KEYS = List.of("cat@cat:hooks/hooks.json:session_start:0:0",
		"cat@cat:hooks/hooks.json:subagent_start:0:0", "cat@cat:hooks/hooks.json:post_tool_use:0:0");
	private static final Pattern TRUSTED_HASH = Pattern.compile("sha256:[0-9a-f]{64}");
	/**
	 * The top-level setting of Codex's configuration whose value is the size of a conversation, in tokens, at which
	 * Codex compacts it. A session takes the source configuration's value, so that it compacts where the user chose
	 * and not at the model's default.
	 */
	private static final String AUTO_COMPACT_LIMIT = "model_auto_compact_token_limit";

	/**
	 * Returns the parent's explicitly configured project instruction settings as TOML. An absent setting stays absent;
	 * configured filename lists and byte limits retain their values regardless of their original TOML layout.
	 *
	 * @param source the host configuration file
	 * @return the configured instruction settings, or empty when none are set
	 * @throws NullPointerException if {@code source} is null
	 * @throws IOException if the configuration cannot be read or parsed
	 */
	public static Optional<String> instructionSettings(Path source) throws IOException
	{
		requireThat(source, "source").isNotNull();
		if (!Files.isRegularFile(source))
			return Optional.empty();
		String configuration = BoundedInput.readUtf8(source, MAXIMUM_CONFIGURATION_BYTES, "Codex configuration");
		return instructionSettings(parse(source, configuration, "instruction settings"));
	}

	/**
	 * Parses an already bounded Codex configuration.
	 *
	 * @param source        the source file, named when parsing fails
	 * @param configuration the configuration
	 * @param description   the part of the configuration that the caller needs
	 * @return the configuration's values
	 * @throws IOException if the configuration cannot be parsed
	 */
	private static JsonNode parse(Path source, String configuration, String description) throws IOException
	{
		assert source != null;
		assert configuration != null;
		try
		{
			return TomlMapper.builder().build().readTree(configuration);
		}
		catch (JacksonException e)
		{
			throw new IOException("Cannot parse Codex " + description + " from " + source, e);
		}
	}

	/**
	 * Extracts the explicitly configured instruction settings from a parsed host configuration.
	 *
	 * @param values the host configuration's values
	 * @return the configured instruction settings, or empty when none are set
	 */
	private static Optional<String> instructionSettings(JsonNode values)
	{
		assert values != null;
		TomlMapper mapper = TomlMapper.builder().build();
		ObjectNode selected = mapper.createObjectNode();
		for (String name : List.of("project_doc_fallback_filenames", "project_doc_max_bytes"))
		{
			if (values.has(name))
				selected.set(name, values.get(name));
		}
		if (selected.isEmpty())
			return Optional.empty();
		return Optional.of(mapper.writeValueAsString(selected));
	}

	/**
	 * Refuses a session for which a machine-wide file that Codex reads would give it more than its policy allows, sets
	 * something that CAT does not know to be harmless, or can be changed by the commands of a sandboxed session above
	 * this one. Codex merges the system and managed configuration layers into the session's own configuration, the
	 * system layer under it and the managed layer over it. It also reads, for every session, the {@code hooks.json} file
	 * and the {@code rules}, {@code agents} and {@code skills} folders beside the system layer, and the requirements
	 * file.
	 * <p>
	 * Each of these files and folders is refused, whether or not it exists, if the commands of a sandboxed session above
	 * this one can change or create it, anything in it or a folder above it.
	 * <p>
	 * Either layer is refused if it sets {@code openai_base_url}, {@code forced_login_method}, {@code model_provider}
	 * or {@code model_providers}, which would replace the credential or the model host that the session takes from its
	 * source home. Of the other top-level settings that the configuration schema of Codex {@code rust-v0.180.0}
	 * publishes, either layer may set only these; a setting that the schema does not publish passes:
	 * <ul>
	 * <li>{@code permissions}: an entry of one of the session's permission profiles may not let it write outside the
	 * policy's writes or inside its denials, read inside its read denials, reach a host outside its hosts, turn on its
	 * network without hosts or bind local addresses without the policy's permission, and may not be one whose effect
	 * CAT does not know. The managed layer may not replace a profile's {@code extends}.</li>
	 * <li>{@code default_permissions} and {@code sandbox_mode}: the managed layer may not name another permission
	 * profile than the session's, or set {@code danger-full-access}.</li>
	 * <li>{@code approval_policy}: the managed layer may set only {@code "never"}, because Codex turns its value into a
	 * requirement that replaces the policy that CAT sets on the session's thread.</li>
	 * <li>{@code sandbox_workspace_write}: {@code writable_roots} that are absolute paths that the session may write,
	 * {@code network_access = false}, {@code exclude_slash_tmp} and {@code exclude_tmpdir_env_var}.</li>
	 * <li>{@code features}: a published feature only as a boolean that turns off a capability, that chooses the model's
	 * speed, subagents or the Windows sandbox, or that sets {@code network_proxy}, which a session with hosts needs on;
	 * a feature that the schema does not publish passes.</li>
	 * <li>{@code agents}: subagent limits and default model, and no role.</li>
	 * <li>{@code web_search}: {@code "disabled"} or {@code "cached"}.</li>
	 * <li>{@code windows}: {@code sandbox} and {@code allow_mxc}.</li>
	 * <li>Settings of the model, its instructions, Codex's records and its terminal interface.</li>
	 * </ul>
	 * <p>
	 * The session is also refused if {@code hooks.json} does not show that it declares no hook, or if {@code rules},
	 * {@code agents} or {@code skills} holds a rules file, role file or skill that Codex loads. The requirements file is
	 * refused if it declares hooks; does not allow the approval policy {@code never} or cached web search; names
	 * permission profiles; has a {@code permissions} entry other than denied reads; turns on a feature that a layer may
	 * not; or has another entry that Codex reads and CAT does not know to only restrict the session.
	 *
	 * @param system the machine-wide folder; none of the files and folders in it need exist
	 * @param policy the session's policy
	 * @throws NullPointerException    if any of the arguments are null
	 * @throws SessionRefusedException if a file or folder is refused, or CAT cannot tell where the requirements file is
	 * @throws IOException             if a file, folder or symbolic link cannot be read, or the location of the
	 *                                 requirements file cannot be read
	 */
	public static void requireNarrowingLayers(CodexSystemFolder system, ChildPolicy policy) throws IOException
	{
		requireThat(system, "system").isNotNull();
		requireThat(policy, "policy").isNotNull();
		Optional<String> unsure = system.fallbackCause();
		if (unsure.isPresent())
		{
			throw new SessionRefusedException("CAT does not start the session: " + unsure.get() + ", so it cannot " +
				"tell whether the machine-wide files that Codex reads for the session give it more access than its sandbox " +
				"policy allows. Set the ProgramData environment variable to the absolute program data folder, such as " +
				"C:\\ProgramData, then start the session again.");
		}
		requireNarrowingLayer(system.config(), false, policy);
		Optional<Path> managed = system.managedConfig();
		if (managed.isPresent())
			requireNarrowingLayer(managed.get(), true, policy);
		CodexMachineFileCheck.requireHarmlessFiles(system, policy);
	}

	/**
	 * Refuses a session in a harness home whose configuration has entries in a permission profile that CAT gives the
	 * session. The runner gives the session its profile on the command line, as an inline table, and Codex merges an
	 * inline table into the table of the same name that its files hold, key by key, so an entry of the folder's own in
	 * that table survives in the session's profile and could give the session access that its sandbox policy does not.
	 * A table of another name, such as a profile of the user's own, is not the session's, and an empty one has no entry.
	 *
	 * @param configuration the harness home's {@code config.toml}, which names the refusal
	 * @param values        the parsed configuration
	 * @throws NullPointerException    if any of the arguments are null
	 * @throws SessionRefusedException if one of the session's profiles has an entry in the configuration
	 */
	public static void requireNoProfileEntries(Path configuration, JsonNode values) throws SessionRefusedException
	{
		requireThat(configuration, "configuration").isNotNull();
		requireThat(values, "values").isNotNull();
		JsonNode permissions = values.path("permissions");
		for (String profile : SESSION_PERMISSION_PROFILES)
		{
			JsonNode entries = permissions.path(profile);
			if (entries.isMissingNode() || entries.isObject() && entries.isEmpty())
				continue;
			String table = "permissions." + profile;
			String setting = table;
			if (entries.isObject())
				setting = table + "." + entries.propertyNames().iterator().next();
			throw new SessionRefusedException("CAT does not start the session: " + configuration + " sets " + setting +
				", an entry in the permission profile that CAT gives the session. Codex merges the profile that CAT " +
				"passes with the entries of the same profile that the folder holds, so the entry would give the " +
				"session access that its sandbox policy does not. Remove the entries of [permissions." + profile +
				"] from that file.");
		}
	}

	/**
	 * Refuses a session whose Codex configuration layer a requesting session's commands can change, would give it more
	 * than its policy allows, or sets something that CAT does not know to be harmless.
	 *
	 * @param layer   the layer, which may not exist
	 * @param managed {@code true} if the layer's values override the session's own configuration
	 * @param policy  the session's policy
	 * @throws SessionRefusedException if the layer is refused
	 * @throws IOException             if the layer or a symbolic link on the way to it cannot be read
	 */
	private static void requireNarrowingLayer(Path layer, boolean managed, ChildPolicy policy) throws IOException
	{
		// Ahead of the existence check: a command can create a missing layer before Codex reads it
		CodexMachineFileCheck.requireUnchangeable(layer, policy);
		if (!Files.isRegularFile(layer))
			return;
		String text = BoundedInput.readUtf8(layer, MAXIMUM_CONFIGURATION_BYTES, "Codex configuration layer");
		JsonNode values;
		try
		{
			values = TomlMapper.builder().build().readTree(text);
		}
		catch (JacksonException e)
		{
			throw new SessionRefusedException("CAT does not start the session: it cannot parse the Codex " +
				"configuration layer " + layer + ", which Codex merges into the session's configuration, so it cannot " +
				"tell whether the layer gives the session more access than its sandbox policy allows. Fix the file, " +
				"then start the session again.", e);
		}
		for (String setting : CREDENTIAL_SETTINGS)
		{
			if (values.has(setting))
				throw credentialLayer(layer, setting);
		}
		for (Entry<String, JsonNode> setting : values.properties())
			requireNarrowingSetting(layer, managed, setting.getKey(), setting.getValue(), policy);
	}

	/**
	 * Refuses a top-level setting of a Codex configuration layer that would give the session more than its policy
	 * allows, or that CAT does not know to be harmless.
	 *
	 * @param layer   the layer
	 * @param managed {@code true} if the layer's values override the session's own configuration
	 * @param setting the setting's name, which is no credential setting
	 * @param value   the setting's value
	 * @param policy  the session's policy
	 * @throws SessionRefusedException if the setting is refused
	 * @throws IOException             if the real path of a folder that the setting names cannot be read
	 */
	private static void requireNarrowingSetting(Path layer, boolean managed, String setting, JsonNode value,
		ChildPolicy policy) throws IOException
	{
		switch (setting)
		{
			case "sandbox_mode" ->
			{
				if (managed && value.asString("").equals(FULL_ACCESS_MODE))
					throw wideningLayer(layer, setting, value);
			}
			case "default_permissions" ->
			{
				if (managed && !value.asString("").equals(RUNNER_PERMISSION_PROFILE))
					throw wideningLayer(layer, setting, value);
			}
			case "approval_policy" ->
			{
				// Codex turns a managed value into a requirement that replaces the policy that CAT sets on the thread
				if (managed && !value.asString("").equals(CodexAppServerProtocol.APPROVAL_POLICY))
				{
					throw new SessionRefusedException("CAT does not start the session: the Codex configuration layer " +
						layer + " sets " + setting + " = " + value + ", which Codex turns into a requirement that replaces " +
						"the approval policy " + CodexAppServerProtocol.APPROVAL_POLICY + " that CAT sets on the session's " +
						"thread. Set it to \"" + CodexAppServerProtocol.APPROVAL_POLICY + "\" or remove it from " + layer +
						", then start the session again.");
				}
			}
			case "permissions" -> requireNarrowingProfiles(layer, managed, value, policy);
			case "sandbox_workspace_write" -> requireNarrowingWorkspaceWrite(layer, value, policy);
			case "features" -> requireHarmlessFeatures(layer, value, policy);
			case "agents" -> requireHarmlessKeys(layer, setting, value, HARMLESS_AGENT_KEYS);
			case "windows" -> requireHarmlessKeys(layer, setting, value, WINDOWS_SELECTION_KEYS);
			case "web_search" ->
			{
				if (!HARMLESS_WEB_SEARCH_MODES.contains(value.asString("")))
					throw unknownEffectLayer(layer, setting);
			}
			default ->
			{
				boolean isRefused = PUBLISHED_LAYER_SETTINGS.contains(setting) &&
					!HARMLESS_LAYER_SETTINGS.contains(setting);
				if (isRefused)
					throw unknownEffectLayer(layer, setting);
			}
		}
	}

	/**
	 * Refuses a layer's entries of the session's permission profiles that would widen the session.
	 *
	 * @param layer       the layer
	 * @param managed     {@code true} if the layer's values override the session's own configuration
	 * @param permissions the layer's {@code permissions} value
	 * @param policy      the session's policy
	 * @throws SessionRefusedException if an entry would widen the session
	 * @throws IOException             if the real path of an entry cannot be read
	 */
	private static void requireNarrowingProfiles(Path layer, boolean managed, JsonNode permissions,
		ChildPolicy policy) throws IOException
	{
		for (String profile : SESSION_PERMISSION_PROFILES)
		{
			JsonNode entries = permissions.path(profile);
			String setting = "permissions." + profile;
			if (entries.isMissingNode())
				continue;
			if (!entries.isObject())
				throw wideningLayer(layer, setting, entries);
			for (Entry<String, JsonNode> entry : entries.properties())
			{
				String name = setting + "." + entry.getKey();
				switch (entry.getKey())
				{
					case "extends" ->
					{
						if (managed)
							throw wideningLayer(layer, name, entry.getValue());
					}
					case "filesystem" -> requireNarrowingFilesystem(layer, name, entry.getValue(), policy);
					case "network" -> requireNarrowingNetwork(layer, name, entry.getValue(), policy);
					default -> throw wideningLayer(layer, name, entry.getValue());
				}
			}
		}
	}

	/**
	 * Refuses a layer's {@code [sandbox_workspace_write]} entries that would widen the session or that CAT does not
	 * know to be harmless.
	 *
	 * @param layer  the layer
	 * @param table  the layer's {@code sandbox_workspace_write} value
	 * @param policy the session's policy
	 * @throws SessionRefusedException if an entry is refused
	 * @throws IOException             if the real path of a writable root cannot be read
	 */
	private static void requireNarrowingWorkspaceWrite(Path layer, JsonNode table, ChildPolicy policy)
		throws IOException
	{
		if (!table.isObject())
			throw unknownEffectLayer(layer, "sandbox_workspace_write");
		for (Entry<String, JsonNode> entry : table.properties())
		{
			String name = "sandbox_workspace_write." + entry.getKey();
			JsonNode value = entry.getValue();
			switch (entry.getKey())
			{
				case "writable_roots" -> requireSessionWrites(layer, name, value, policy);
				case "network_access" ->
				{
					if (!value.isBoolean())
						throw unknownEffectLayer(layer, name);
					if (value.asBoolean())
						throw wideningLayer(layer, name, value);
				}
				case "exclude_slash_tmp", "exclude_tmpdir_env_var" ->
				{
					// CAT excludes neither temporary folder, so no value gives the session more
				}
				default -> throw unknownEffectLayer(layer, name);
			}
		}
	}

	/**
	 * Refuses a layer's writable roots that the session may not write.
	 *
	 * @param layer   the layer
	 * @param setting the name of the setting that holds the roots
	 * @param roots   the setting's value
	 * @param policy  the session's policy
	 * @throws SessionRefusedException if the value is not a list of absolute paths that the session may write
	 * @throws IOException             if the real path of a root cannot be read
	 */
	private static void requireSessionWrites(Path layer, String setting, JsonNode roots, ChildPolicy policy)
		throws IOException
	{
		if (!roots.isArray())
			throw unknownEffectLayer(layer, setting);
		for (JsonNode root : roots)
		{
			// Only an absolute path names the same folder to CAT as to Codex
			Optional<Path> folder = absolutePath(root);
			if (folder.isEmpty())
				throw unknownEffectLayer(layer, setting);
			if (!isWritableBySession(RealPaths.resolve(folder.orElseThrow()), policy))
				throw wideningLayer(layer, setting, roots);
		}
	}

	/**
	 * Returns the absolute path that a setting's value spells.
	 *
	 * @param value the value
	 * @return the path, or empty if the value is not a string that spells an absolute path
	 */
	private static Optional<Path> absolutePath(JsonNode value)
	{
		if (!value.isString())
			return Optional.empty();
		try
		{
			return Optional.of(Path.of(value.asString())).filter(Path::isAbsolute);
		}
		catch (InvalidPathException _)
		{
			return Optional.empty();
		}
	}

	/**
	 * Indicates whether the session may write a path: it is inside the policy's writes and outside its write and read
	 * denials.
	 *
	 * @param path   the real path
	 * @param policy the session's policy
	 * @return {@code true} if the session may write the path
	 * @throws IOException if the real path of a denial cannot be read
	 */
	private static boolean isWritableBySession(Path path, ChildPolicy policy) throws IOException
	{
		return RealPaths.isInsideAny(path, policy.writeRoots()) &&
			!RealPaths.isInsideAny(path, policy.writeDenials()) &&
			!RealPaths.isInsideAny(path, policy.readDenials());
	}

	/**
	 * Refuses a layer's {@code [features]} entries that would widen the session or that CAT does not know to be
	 * harmless.
	 *
	 * @param layer    the layer
	 * @param features the layer's {@code features} value
	 * @param policy   the session's policy
	 * @throws SessionRefusedException if an entry is refused
	 */
	private static void requireHarmlessFeatures(Path layer, JsonNode features, ChildPolicy policy)
		throws SessionRefusedException
	{
		if (!features.isObject())
			throw unknownEffectLayer(layer, "features");
		for (Entry<String, JsonNode> entry : features.properties())
		{
			String feature = entry.getKey();
			JsonNode value = entry.getValue();
			if (isHarmlessFeature(feature, value, policy))
				continue;

			String name = "features." + feature;
			if (feature.equals(NETWORK_PROXY_FEATURE) && value.isBoolean())
				throw wideningLayer(layer, name, value);
			throw unknownEffectLayer(layer, name);
		}
	}

	/**
	 * Indicates whether a {@code [features]} entry of a machine-wide file is harmless: the configuration schema of Codex
	 * {@code rust-v0.180.0} does not publish the feature, or the value is a boolean that turns off a capability, that
	 * chooses the model's speed, subagents or the Windows sandbox, or that sets {@code network_proxy}.
	 * {@code network_proxy = false} is harmless only for a session without hosts.
	 *
	 * @param feature the entry's name
	 * @param value   the entry's value
	 * @param policy  the session's policy
	 * @return {@code true} if the entry is harmless
	 */
	static boolean isHarmlessFeature(String feature, JsonNode value, ChildPolicy policy)
	{
		assert feature != null;
		assert value != null;
		assert policy != null;
		if (!PUBLISHED_FEATURES.contains(feature))
			return true;
		if (!value.isBoolean())
			return false;
		// Without the proxy, Codex does not limit the session's network to its hosts
		if (feature.equals(NETWORK_PROXY_FEATURE))
			return value.asBoolean() || policy.hosts().isEmpty();
		return SELECTABLE_FEATURES.contains(feature) || (!value.asBoolean() && REMOVABLE_FEATURES.contains(feature));
	}

	/**
	 * Refuses a layer's table that has an entry that CAT does not know to be harmless.
	 *
	 * @param layer    the layer
	 * @param setting  the name of the table
	 * @param table    the table's value
	 * @param harmless the names of the entries that the layer may set
	 * @throws SessionRefusedException if the value is not a table or has another entry
	 */
	private static void requireHarmlessKeys(Path layer, String setting, JsonNode table, Set<String> harmless)
		throws SessionRefusedException
	{
		if (!table.isObject())
			throw unknownEffectLayer(layer, setting);
		for (String key : table.propertyNames())
		{
			if (!harmless.contains(key))
				throw unknownEffectLayer(layer, setting + "." + key);
		}
	}

	/**
	 * Refuses a layer's filesystem entries of a session permission profile that would widen the session.
	 *
	 * @param layer      the layer
	 * @param setting    the name of the profile's filesystem table
	 * @param filesystem the table
	 * @param policy     the session's policy
	 * @throws SessionRefusedException if an entry would widen the session
	 * @throws IOException             if the real path of an entry cannot be read
	 */
	private static void requireNarrowingFilesystem(Path layer, String setting, JsonNode filesystem,
		ChildPolicy policy) throws IOException
	{
		if (!filesystem.isObject())
			throw wideningLayer(layer, setting, filesystem);
		for (Entry<String, JsonNode> entry : filesystem.properties())
		{
			String name = setting + ".\"" + entry.getKey() + '"';
			String access = entry.getValue().asString("");
			if (!entry.getValue().isString())
				throw wideningLayer(layer, name, entry.getValue());
			switch (access)
			{
				case "deny", "none" ->
				{
					// Denying a path only narrows the session
				}
				case "read" ->
				{
					if (!entry.getKey().startsWith(":") &&
						RealPaths.isInsideAny(RealPaths.resolve(Path.of(entry.getKey()).toAbsolutePath()),
							policy.readDenials()))
					{
						throw wideningLayer(layer, name, entry.getValue());
					}
				}
				case "write" ->
				{
					if (entry.getKey().equals(TEMPORARY_DIRECTORY))
						continue;
					if (entry.getKey().startsWith(":"))
						throw wideningLayer(layer, name, entry.getValue());
					if (!isWritableBySession(RealPaths.resolve(Path.of(entry.getKey()).toAbsolutePath()), policy))
						throw wideningLayer(layer, name, entry.getValue());
				}
				default -> throw wideningLayer(layer, name, entry.getValue());
			}
		}
	}

	/**
	 * Refuses a layer's network entries of a session permission profile that would widen the session.
	 *
	 * @param layer   the layer
	 * @param setting the name of the profile's network table
	 * @param network the table
	 * @param policy  the session's policy
	 * @throws SessionRefusedException if an entry would widen the session
	 */
	private static void requireNarrowingNetwork(Path layer, String setting, JsonNode network, ChildPolicy policy)
		throws SessionRefusedException
	{
		if (!network.isObject())
			throw wideningLayer(layer, setting, network);
		for (Entry<String, JsonNode> entry : network.properties())
		{
			String name = setting + "." + entry.getKey();
			JsonNode value = entry.getValue();
			switch (entry.getKey())
			{
				case "enabled" ->
				{
					if (!value.isBoolean() || value.asBoolean() && policy.hosts().isEmpty())
						throw wideningLayer(layer, name, value);
				}
				case "allow_local_binding" ->
				{
					if (!value.isBoolean() || value.asBoolean() && !policy.allowLocalBinding())
						throw wideningLayer(layer, name, value);
				}
				case "domains" ->
				{
					if (!value.isObject())
						throw wideningLayer(layer, name, value);
					for (Entry<String, JsonNode> domain : value.properties())
					{
						String access = domain.getValue().asString("");
						boolean listed = policy.hosts().contains(domain.getKey().strip().toLowerCase(Locale.ROOT));
						if (!access.equals("deny") && !(access.equals("allow") && listed))
							throw wideningLayer(layer, name + ".\"" + domain.getKey() + '"', domain.getValue());
					}
				}
				default -> throw wideningLayer(layer, name, value);
			}
		}
	}

	/**
	 * Returns the refusal of a session whose Codex configuration layer sets a setting that chooses the session's
	 * credential or its model host, which would replace the source home's. The refusal does not quote the setting's
	 * value, which may hold a secret.
	 *
	 * @param layer   the layer
	 * @param setting the setting
	 * @return the refusal
	 */
	private static SessionRefusedException credentialLayer(Path layer, String setting)
	{
		return new SessionRefusedException("CAT does not start the session: the Codex configuration layer " + layer +
			" sets " + setting + ", which Codex merges into the session's configuration and which would replace the " +
			"credential or the model host that the session takes from its source home. Remove the setting from " +
			layer + ", then start the session again.");
	}

	/**
	 * Returns the refusal of a session whose Codex configuration layer sets a setting that CAT does not know to be
	 * harmless. The refusal does not quote the setting's value, which may hold a secret.
	 *
	 * @param layer   the layer
	 * @param setting the setting
	 * @return the refusal
	 */
	private static SessionRefusedException unknownEffectLayer(Path layer, String setting)
	{
		return new SessionRefusedException("CAT does not start the session: the Codex configuration layer " + layer +
			" sets " + setting + ", which Codex merges into the session's configuration and which CAT does not know " +
			"to be harmless. Remove the setting from " + layer + ", then start the session again.");
	}

	/**
	 * Returns the refusal of a session whose Codex configuration layer would widen it.
	 *
	 * @param layer   the layer
	 * @param setting the setting that would widen the session
	 * @param value   the setting's value
	 * @return the refusal
	 */
	private static SessionRefusedException wideningLayer(Path layer, String setting, JsonNode value)
	{
		return new SessionRefusedException("CAT does not start the session: the Codex configuration " +
			"layer " + layer + " sets " + setting + " = " + value + ", which Codex merges into the session's " +
			"configuration and which would give the session more access than its sandbox policy allows. Remove the " +
			"setting from " + layer + ", then start the session again.");
	}

	/**
	 * Copies supported connection and project instruction settings and disables startup update checks in the isolated
	 * configuration, which also makes each session's working directory its project root, so that Codex looks for no
	 * root marker above it. On non-Windows platforms, the copied project's own Git directory is writable, except for
	 * its configuration and hooks; projects without a Git directory receive no Git grant.
	 * <p>
	 * When the host configuration sets the top-level {@code model_auto_compact_token_limit} to a positive integer, the
	 * isolated configuration sets it to the same value, so that Codex compacts the session's conversation at that
	 * many tokens. A host configuration without the setting gives the isolated configuration none.
	 *
	 * @param source      the host configuration file
	 * @param destination the isolated configuration file
	 * @param project     the copied project that the isolated session runs in
	 * @throws SessionRefusedException if the source configuration's {@code model_auto_compact_token_limit} is not a
	 *                                 positive integer
	 * @throws IOException             if configuration I/O fails
	 */
	public static void copy(Path source, Path destination, Path project) throws IOException
	{
		copy(source, destination, project, HarnessDependencyCaches.NONE, destination.getParent().resolve("tmp"));
	}

	/**
	 * Copies supported connection and project instruction settings and makes verified dependency caches available to
	 * shell commands.
	 *
	 * <p>
	 * Codex starts its own sandboxed shell processes. Passing a cache variable to the app server alone does not make
	 * it available to those shells, so a plain {@code npm install} can instead select the read-only default cache and
	 * fail before it reaches the registry. This configuration gives every shell the variables that name the caches and
	 * grants the caches the matching workspace-write authority.
	 *
	 * @param source             the host configuration file
	 * @param destination        the isolated configuration file
	 * @param project            the copied project that the isolated session runs in
	 * @param caches             the verified writable dependency caches
	 * @param temporaryDirectory the fresh temporary directory owned by the isolated runner
	 * @throws SessionRefusedException if the source configuration's {@code model_auto_compact_token_limit} is not a
	 *                                 positive integer
	 * @throws IOException             if configuration I/O fails
	 */
	public static void copy(Path source, Path destination, Path project, HarnessDependencyCaches caches,
		Path temporaryDirectory)
		throws IOException
	{
		copy(source, destination, project, caches, temporaryDirectory, 0, Platform.current());
	}

	/**
	 * Copies supported connection and project instruction settings, exposes verified dependency caches to shell
	 * commands and limits each tool output's retained tokens. On Windows, the session runs in the Windows sandbox
	 * implementation that the host configuration selects.
	 *
	 * @param source               the host configuration file
	 * @param destination          the isolated configuration file
	 * @param project              the copied project that the isolated session runs in
	 * @param caches               the verified writable dependency caches
	 * @param temporaryDirectory   the fresh temporary directory owned by the isolated runner
	 * @param toolOutputTokenLimit the most tokens of each tool output that the session keeps, or {@code 0} for
	 *   Codex's default
	 * @param platform             the platform that the session runs on
	 * @throws SessionRefusedException if the source configuration's {@code model_auto_compact_token_limit} is not a
	 *                                 positive integer
	 * @throws IOException             if configuration I/O fails
	 */
	public static void copy(Path source, Path destination, Path project, HarnessDependencyCaches caches,
		Path temporaryDirectory, int toolOutputTokenLimit, Platform platform) throws IOException
	{
		copy(source, destination, project, caches, temporaryDirectory, toolOutputTokenLimit, null, platform);
	}

	/**
	 * Copies the configuration as {@link #copy(Path, Path, Path, HarnessDependencyCaches, Path, int, Platform)} does,
	 * except that a session that may request sessions can also write the nested session's requests directory. Its
	 * commands receive the variables that name that directory and the {@code request-session} launcher.
	 *
	 * @param source               the host configuration file
	 * @param destination          the isolated configuration file
	 * @param project              the copied project that the isolated session runs in
	 * @param caches               the verified writable dependency caches
	 * @param temporaryDirectory   the fresh temporary directory owned by the isolated runner
	 * @param toolOutputTokenLimit the most tokens of each tool output that the session keeps, or {@code 0} for
	 *   Codex's default
	 * @param requestAccess        the session's access to requested sessions, or {@code null} if it may request none
	 * @param platform             the platform that the session runs on
	 * @throws SessionRefusedException if the source configuration's {@code model_auto_compact_token_limit} is not a
	 *                                 positive integer
	 * @throws IOException             if configuration I/O fails
	 */
	public static void copy(Path source, Path destination, Path project, HarnessDependencyCaches caches,
		Path temporaryDirectory, int toolOutputTokenLimit, SessionRequestAccess requestAccess, Platform platform)
		throws IOException
	{
		copy(source, destination, project, caches, temporaryDirectory, toolOutputTokenLimit, requestAccess, platform,
			CodexParentMultiAgentState.NONE);
	}

	/**
	 * Copies the configuration as
	 * {@link #copy(Path, Path, Path, HarnessDependencyCaches, Path, int, SessionRequestAccess, Platform)} does, and
	 * gives the session the multi-agent settings of the Codex thread that starts it, so that the session may start
	 * subagents exactly when that thread may: on its own initiative or only when asked.
	 * <p>
	 * The session gets the parent configuration's {@code [features]} entries {@code multi_agent} and
	 * {@code multi_agent_v2}, in whichever form they take, and its {@code [agents]} entries {@code enabled},
	 * {@code max_threads} (or its other name {@code max_concurrent_threads_per_session}), {@code max_depth},
	 * {@code job_max_runtime_seconds} and {@code interrupt_message}. It gets an {@code [agents.<role>]} table only if the
	 * table names no {@code config_file} or names one inside the session's own home or project, because the session
	 * cannot use a role whose file lies elsewhere. It gets no other entry of those tables.
	 * <p>
	 * The thread's recorded state then applies over those entries, as
	 * {@link CodexParentMultiAgentState#applyTo(ObjectNode, ObjectNode)} describes: where a configured entry and the
	 * recorded state contradict each other, the recorded state wins, because it is what the thread actually runs with.
	 *
	 * @param source               the host configuration file
	 * @param destination          the isolated configuration file
	 * @param project              the copied project that the isolated session runs in
	 * @param caches               the verified writable dependency caches
	 * @param temporaryDirectory   the fresh temporary directory owned by the isolated runner
	 * @param toolOutputTokenLimit the most tokens of each tool output that the session keeps, or {@code 0} for
	 *   Codex's default
	 * @param requestAccess        the session's access to requested sessions, or {@code null} if it may request none
	 * @param platform             the platform that the session runs on
	 * @param parentState          the multi-agent state that the starting Codex thread recorded, or
	 *   {@link CodexParentMultiAgentState#NONE} if no Codex thread starts the session
	 * @throws SessionRefusedException if the source configuration's {@code model_auto_compact_token_limit} is not a
	 *                                 positive integer
	 * @throws IOException             if configuration I/O fails
	 */
	public static void copy(Path source, Path destination, Path project, HarnessDependencyCaches caches,
		Path temporaryDirectory, int toolOutputTokenLimit, SessionRequestAccess requestAccess, Platform platform,
		CodexParentMultiAgentState parentState) throws IOException
	{
		requireThat(destination, "destination").isNotNull();
		requireThat(caches, "caches").isNotNull();
		copy(source, destination, project, caches, temporaryDirectory, toolOutputTokenLimit, requestAccess, platform,
			parentState, ChildPolicy.intersect(ParentPolicy.UNSANDBOXED, new ChildNeeds(
				destination.toAbsolutePath().getParent(), caches.directories(), List.of(), Set.of())));
	}

	/**
	 * Copies the configuration as
	 * {@link #copy(Path, Path, Path, HarnessDependencyCaches, Path, int, SessionRequestAccess, Platform,
	 * CodexParentMultiAgentState, ChildPolicy, ExtraPermissions)} does for a session that asks for no extra permissions.
	 *
	 * @param source               the host configuration file
	 * @param destination          the isolated configuration file
	 * @param project              the copied project that the isolated session runs in
	 * @param caches               the verified writable dependency caches
	 * @param temporaryDirectory   the fresh temporary directory owned by the isolated runner
	 * @param toolOutputTokenLimit the most tokens of each tool output that the session keeps, or {@code 0} for
	 *   Codex's default
	 * @param requestAccess        the session's access to requested sessions, or {@code null} if it may request none
	 * @param platform             the platform that the session runs on
	 * @param parentState          the multi-agent state that the starting Codex thread recorded, or
	 *   {@link CodexParentMultiAgentState#NONE} if no Codex thread starts the session
	 * @param policy               the session's policy
	 * @throws NullPointerException    if any of the arguments other than {@code requestAccess} are null
	 * @throws SessionRefusedException if the source configuration's {@code model_auto_compact_token_limit} is not a
	 *                                 positive integer
	 * @throws IOException             if configuration I/O fails
	 */
	public static void copy(Path source, Path destination, Path project, HarnessDependencyCaches caches,
		Path temporaryDirectory, int toolOutputTokenLimit, SessionRequestAccess requestAccess, Platform platform,
		CodexParentMultiAgentState parentState, ChildPolicy policy) throws IOException
	{
		copy(source, destination, project, caches, temporaryDirectory, toolOutputTokenLimit, requestAccess, platform,
			parentState, policy, ExtraPermissions.NONE);
	}

	/**
	 * Copies the configuration as
	 * {@link #copy(Path, Path, Path, HarnessDependencyCaches, Path, int, SessionRequestAccess, Platform,
	 * CodexParentMultiAgentState)} does, within a session policy.
	 * <p>
	 * The session may write a dependency cache only if the policy keeps it among its writes, may only read each path
	 * that the policy keeps it from writing, and may not read a path that the policy denies it reading. The session's
	 * commands may reach exactly the policy's hosts, through Codex's network proxy, and bind local addresses only if
	 * the policy allows it; a policy without hosts turns their network off. No network setting of the host
	 * configuration applies to the session. On Windows, the session runs in the Windows sandbox implementation that the
	 * policy's sandbox selection names. A policy without a sandbox runs the session's commands without one, as its
	 * parent's run.
	 * <p>
	 * With a sandbox, the configuration marks the project untrusted, under the project's path and under its real path,
	 * so that Codex applies none of the configuration, hooks and exec policies in the project's {@code .codex} folder,
	 * such as the command of an MCP server, which Codex would run outside the session's sandbox. It also keeps Codex's
	 * app server from recording the project as trusted when a thread starts in it. A policy without a sandbox records
	 * no trust.
	 *
	 * @param source               the host configuration file
	 * @param destination          the isolated configuration file
	 * @param project              the copied project that the isolated session runs in
	 * @param caches               the verified writable dependency caches
	 * @param temporaryDirectory   the fresh temporary directory owned by the isolated runner
	 * @param toolOutputTokenLimit the most tokens of each tool output that the session keeps, or {@code 0} for
	 *   Codex's default
	 * @param requestAccess        the session's access to requested sessions, or {@code null} if it may request none
	 * @param platform             the platform that the session runs on
	 * @param parentState          the multi-agent state that the starting Codex thread recorded, or
	 *   {@link CodexParentMultiAgentState#NONE} if no Codex thread starts the session
	 * @param policy               the session's policy
	 * @param extraPermissions     the writes and hosts that the session's launch asks for beyond what Codex needs; the
	 *   session may write each of the writes that the policy keeps, as it may write a dependency cache
	 * @throws NullPointerException    if any of the arguments other than {@code requestAccess} are null
	 * @throws SessionRefusedException if the source configuration's {@code model_auto_compact_token_limit} is not a
	 *                                 positive integer
	 * @throws IOException             if configuration I/O fails
	 */
	public static void copy(Path source, Path destination, Path project, HarnessDependencyCaches caches,
		Path temporaryDirectory, int toolOutputTokenLimit, SessionRequestAccess requestAccess, Platform platform,
		CodexParentMultiAgentState parentState, ChildPolicy policy, ExtraPermissions extraPermissions)
		throws IOException
	{
		copy(source, destination, project, caches, temporaryDirectory, toolOutputTokenLimit, requestAccess, platform,
			parentState, policy, extraPermissions, null);
	}

	/**
	 * Generates the session's current configuration and retains the native plugin registrations and trust from its
	 * previous launch, if any. The runner stages the new configuration in the same home as the retained configuration
	 * before replacing it. With a sandbox, the policy's mark of the project as untrusted replaces any retained trust of
	 * it.
	 *
	 * @param source                the host configuration file
	 * @param destination           the staged configuration in the session's home
	 * @param project               the session's project
	 * @param caches                the verified writable dependency caches
	 * @param temporaryDirectory    the session's temporary directory
	 * @param toolOutputTokenLimit  the maximum tokens of each tool output, or {@code 0} for Codex's default
	 * @param requestAccess         the session's request access, or {@code null} if it may request no sessions
	 * @param platform              the platform that the session runs on
	 * @param parentState           the parent thread's recorded multi-agent settings
	 * @param policy                the current sandbox policy
	 * @param extraPermissions      the writes and hosts the launch asks for beyond what Codex needs
	 * @param retainedConfiguration the session's previous configuration on resume, or {@code null} on a fresh launch
	 * @throws SessionRefusedException if the source configuration's {@code model_auto_compact_token_limit} is not a
	 *                                 positive integer
	 * @throws IOException             if a configuration cannot be read, parsed or written
	 */
	public static void copy(Path source, Path destination, Path project, HarnessDependencyCaches caches,
		Path temporaryDirectory, int toolOutputTokenLimit, SessionRequestAccess requestAccess, Platform platform,
		CodexParentMultiAgentState parentState, ChildPolicy policy, ExtraPermissions extraPermissions,
		Path retainedConfiguration) throws IOException
	{
		copy(source, destination, destination.getParent(), "", project, caches, temporaryDirectory,
			toolOutputTokenLimit, requestAccess, platform, parentState, policy, extraPermissions, retainedConfiguration);
	}

	/**
	 * Generates a session's configuration in the session's Codex folder, as
	 * {@link #copy(Path, Path, Path, HarnessDependencyCaches, Path, int, SessionRequestAccess, Platform,
	 * CodexParentMultiAgentState, ChildPolicy, ExtraPermissions, Path)} does, except that the session's commands get
	 * the session home as their home folder and its Codex folder, the configuration's folder, as their
	 * {@code CODEX_HOME}, and that the configuration takes the source home's settings that choose the session's
	 * credential and model host. The runner's own configuration gives the session no such setting.
	 *
	 * @param source                the runner's own Codex configuration, which may not exist
	 * @param destination           the staged configuration in the session's Codex folder
	 * @param sessionHome           the session's home, which holds its Codex folder and which its commands receive as
	 *                              their home folder and may write
	 * @param connectionSettings    the TOML of the source home's settings, as dotted keys of the configuration's root,
	 *                              or an empty string
	 * @param project               the session's project
	 * @param caches                the verified writable dependency caches
	 * @param temporaryDirectory    the session's temporary directory
	 * @param toolOutputTokenLimit  the maximum tokens of each tool output, or {@code 0} for Codex's default
	 * @param requestAccess         the session's request access, or {@code null} if it may request no sessions
	 * @param platform              the platform that the session runs on
	 * @param parentState           the parent thread's recorded multi-agent settings
	 * @param policy                the current sandbox policy
	 * @param extraPermissions      the writes and hosts the launch asks for beyond what Codex needs
	 * @param retainedConfiguration the session's previous configuration on resume, or {@code null} on a fresh launch
	 * @throws NullPointerException    if any of the arguments other than {@code requestAccess} and
	 *                                 {@code retainedConfiguration} are null
	 * @throws SessionRefusedException if the source configuration's {@code model_auto_compact_token_limit} is not a
	 *                                 positive integer
	 * @throws IOException             if a configuration cannot be read, parsed or written
	 */
	public static void copy(Path source, Path destination, Path sessionHome, String connectionSettings, Path project,
		HarnessDependencyCaches caches, Path temporaryDirectory, int toolOutputTokenLimit,
		SessionRequestAccess requestAccess, Platform platform, CodexParentMultiAgentState parentState,
		ChildPolicy policy, ExtraPermissions extraPermissions, Path retainedConfiguration) throws IOException
	{
		copy(source, destination, sessionHome, connectionSettings, project, caches, temporaryDirectory,
			toolOutputTokenLimit, requestAccess, platform, parentState, policy, extraPermissions, retainedConfiguration,
			null);
	}

	/**
	 * Writes a session's configuration as the overload without {@code harnessHome} does, for a session whose Codex home
	 * is a harness home of the caller's choice when {@code harnessHome} is not null. Codex reads that folder's own
	 * configuration itself, so the method copies nothing from {@code source} except the compaction limit,
	 * {@code model_auto_compact_token_limit}, which the destination holds as it does for a session in its own Codex
	 * folder; the commands' {@code CODEX_HOME} names the folder; and the method creates, writes and makes read-only
	 * nothing in it. A {@code source} that cannot be read, is larger than the supported size or is not TOML gives the
	 * session no compaction limit and fails nothing. The destination is no file of the folder: the caller turns it
	 * into the session's command-line settings.
	 *
	 * @param source                the host's configuration, which a harness home's session copies only its compaction
	 *                              limit from
	 * @param destination           the file to write
	 * @param sessionHome           the session's home, which its commands receive as their home folder
	 * @param connectionSettings    the TOML of the login's settings, as dotted keys of the configuration's root, or an
	 *                              empty string
	 * @param project               the session's project
	 * @param caches                the verified writable dependency caches
	 * @param temporaryDirectory    the session's temporary directory
	 * @param toolOutputTokenLimit  the maximum tokens of each tool output, or {@code 0} for Codex's default
	 * @param requestAccess         the session's request access, or {@code null} if it may request no sessions
	 * @param platform              the platform that the session runs on
	 * @param parentState           the parent thread's recorded multi-agent settings
	 * @param policy                the current sandbox policy
	 * @param extraPermissions      the writes and hosts the launch asks for beyond what Codex needs
	 * @param retainedConfiguration the session's previous configuration on resume, or {@code null}
	 * @param harnessHome           the harness home, or {@code null} for the session's own Codex folder, which is the
	 *                              parent of {@code destination}
	 * @throws NullPointerException    if any of the arguments other than {@code requestAccess},
	 *                                 {@code retainedConfiguration} and {@code harnessHome} are null
	 * @throws SessionRefusedException if the source configuration's {@code model_auto_compact_token_limit} is not a
	 *                                 positive integer
	 * @throws IOException             if a configuration cannot be read, parsed or written
	 */
	public static void copy(Path source, Path destination, Path sessionHome, String connectionSettings, Path project,
		HarnessDependencyCaches caches, Path temporaryDirectory, int toolOutputTokenLimit,
		SessionRequestAccess requestAccess, Platform platform, CodexParentMultiAgentState parentState,
		ChildPolicy policy, ExtraPermissions extraPermissions, Path retainedConfiguration, Path harnessHome)
		throws IOException
	{
		requireThat(source, "source").isNotNull();
		requireThat(destination, "destination").isNotNull();
		requireThat(sessionHome, "sessionHome").isNotNull();
		requireThat(connectionSettings, "connectionSettings").isNotNull();
		requireThat(project, "project").isNotNull();
		requireThat(caches, "caches").isNotNull();
		requireThat(temporaryDirectory, "temporaryDirectory").isNotNull();
		requireThat(platform, "platform").isNotNull();
		requireThat(parentState, "parentState").isNotNull();
		requireThat(toolOutputTokenLimit, "toolOutputTokenLimit").isNotNegative();
		requireThat(policy, "policy").isNotNull();
		requireThat(extraPermissions, "extraPermissions").isNotNull();
		StringBuilder copied = new StringBuilder(512).append(STARTUP_UPDATE_CHECK).append(System.lineSeparator());
		// A session whose parent has no sandbox runs without one too
		if (policy.sandboxed())
			copied.append("default_permissions = \"").append(RUNNER_PERMISSION_PROFILE).append('"');
		else
			copied.append("sandbox_mode = \"").append(FULL_ACCESS_MODE).append('"');
		// The session's working directory, the copied project, holds its own Git repository and is therefore its
		// project root anyway. Looking for a root marker in each directory above it costs one sandboxed helper process
		// per directory whenever a thread starts, and under concurrent sessions that delayed each thread's first
		// command by many seconds.
		copied.append(System.lineSeparator()).append("project_root_markers = []").append(System.lineSeparator());
		// A top-level key must precede every table
		if (toolOutputTokenLimit > 0)
			copied.append("tool_output_token_limit = ").append(toolOutputTokenLimit).append(System.lineSeparator());
		JsonNode sourceValues = null;
		String configuration = "";
		if (Files.isRegularFile(source))
		{
			try
			{
				configuration = BoundedInput.readUtf8(source, MAXIMUM_CONFIGURATION_BYTES, "Codex configuration");
				sourceValues = parse(source, configuration, "connection settings");
			}
			catch (IOException e)
			{
				// A session in a harness home never needed the host's configuration, so a host file that cannot be
				// read, is too large or is not TOML must not start failing its launch. The session then gets no
				// compaction limit.
				if (harnessHome == null)
					throw e;
			}
		}
		if (sourceValues != null)
		{
			// A session in a harness home takes the compaction limit from the source too, because the runner writes no
			// configuration in that folder for Codex to read it from
			OptionalLong autoCompactLimit = autoCompactLimit(source, sourceValues);
			if (autoCompactLimit.isPresent())
			{
				copied.append(AUTO_COMPACT_LIMIT).append(" = ").append(autoCompactLimit.getAsLong()).
					append(System.lineSeparator());
			}
		}
		JsonNode parentConfiguration = null;
		if (harnessHome == null && sourceValues != null)
		{
			parentConfiguration = sourceValues;
			instructionSettings(parentConfiguration).ifPresent(copied::append);
			for (String line : configuration.lines().toList())
			{
				String trimmed = line.stripLeading();
				if (trimmed.startsWith("["))
					break;
				int equals = trimmed.indexOf('=');
				if (equals < 1)
					continue;
				String name = trimmed.substring(0, equals).strip();
				if (CONNECTION_SETTINGS.contains(name))
					copied.append(line).append(System.lineSeparator());
			}
		}
		copied.append(connectionSettings);
		TomlMapper mapper = TomlMapper.builder().build();
		ObjectNode state = mapper.createObjectNode();
		if (retainedConfiguration != null)
		{
			JsonNode previous = parse(retainedConfiguration, BoundedInput.readUtf8(retainedConfiguration,
				MAXIMUM_CONFIGURATION_BYTES, "Codex configuration"), "retained configuration");
			for (String table : List.of("plugins", "marketplaces", "projects"))
			{
				if (previous.has(table))
					state.set(table, previous.get(table));
			}
			JsonNode hookState = previous.path("hooks").path("state");
			if (hookState.isObject())
				state.putObject("hooks").set("state", hookState);
		}
		if (policy.sandboxed())
			distrustProject(state, project, platform);
		// The mapper writes dotted keys, which belong at the root before any table header.
		if (!state.isEmpty())
			copied.append(System.lineSeparator()).append(mapper.writeValueAsString(state));
		List<Path> keptWrites = new ArrayList<>();
		for (Path cache : caches.directories())
		{
			if (policy.writeRoots().contains(RealPaths.resolve(cache.toAbsolutePath())))
				keptWrites.add(cache);
		}
		for (Path write : extraPermissions.writes())
		{
			if (policy.writeRoots().contains(RealPaths.resolve(write)) && !keptWrites.contains(write))
				keptWrites.add(write);
		}
		if (policy.sandboxed() && !keptWrites.isEmpty())
		{
			StringJoiner roots = new StringJoiner(", ", "[", "]");
			for (Path cache : keptWrites)
				roots.add('"' + toml(cache) + '"');
			copied.append(System.lineSeparator()).append("[sandbox_workspace_write]").append(System.lineSeparator()).
				append("writable_roots = ").append(roots).append(System.lineSeparator());
		}
		// The commands that a session runs get the nested session's home as their home and no harness credential, so that a
		// harness started from a command finds neither the user's login nor the user's configuration
		StringJoiner credentials = new StringJoiner(", ", "[", "]");
		for (String credential : new TreeSet<>(SessionCommandLimits.CREDENTIAL_VARIABLES))
			credentials.add('"' + credential + '"');
		copied.append(System.lineSeparator()).append("[shell_environment_policy]").append(System.lineSeparator()).
			append("exclude = ").append(credentials).append(System.lineSeparator()).
			append(System.lineSeparator()).append("[shell_environment_policy.set]").append(System.lineSeparator());
		Path codexFolder = destination.toAbsolutePath().getParent();
		if (harnessHome != null)
			codexFolder = harnessHome;
		Map<String, String> commandEnvironment = new TreeMap<>(caches.environment());
		commandEnvironment.putAll(SessionCommandLimits.homeEnvironment(sessionHome, platform));
		// A Codex that a command starts, such as a prompt optimizer's session, finds the session's own Codex folder
		commandEnvironment.put("CODEX_HOME", codexFolder.toString());
		// CAT's read part finds the limit in the session's Codex folder's configuration, which the runner does not write
		// in a harness home
		if (harnessHome != null && toolOutputTokenLimit > 0)
		{
			commandEnvironment.put(CodexReadPart.TOOL_OUTPUT_TOKEN_LIMIT_VARIABLE,
				String.valueOf(toolOutputTokenLimit));
		}
		List<Path> writable = new ArrayList<>(keptWrites);
		List<Path> unwritable = new ArrayList<>();
		if (requestAccess != null)
		{
			commandEnvironment.putAll(requestAccess.environment());
			writable.add(requestAccess.requests());
			// Codex's Linux sandbox shows a read-only folder inside a denied one only below a folder that the profile lets
			// the session write. No other platform needs that grant, so only on Linux may the session's commands write the
			// response area; they may not write the responses in it on any platform
			if (platform.isLinux())
				writable.add(requestAccess.responseArea());
			unwritable.add(requestAccess.responses());
		}
		for (Entry<String, String> variable : commandEnvironment.entrySet())
		{
			String value = TomlStrings.escape(variable.getValue());
			copied.append(variable.getKey()).append(" = \"").append(value).append('"').append(System.lineSeparator());
		}
		copied.append("TMPDIR = \"").append(toml(temporaryDirectory)).append('"').append(System.lineSeparator());
		ObjectNode features = mapper.createObjectNode();
		ObjectNode windows = mapper.createObjectNode();
		ObjectNode agents = mapper.createObjectNode();
		if (parentConfiguration != null)
			copyMultiAgentSettings(parentConfiguration, features, agents, sessionHome, project);
		parentState.applyTo(features, agents);
		if (policy.sandboxed())
		{
			// The session runs in the Windows sandbox implementation that wins for its parent's launch, with the
			// parent's settings that choose between implementations, and with none that the parent lacks, so that Codex
			// takes the machine-wide configuration's value where the parent's launch sets none
			if (platform.isWindows())
				putSandboxSelection(policy.sandboxSelection(), windows, features);
			// Without its network proxy, Codex ignores the profile's host list and lets the commands reach every host
			if (!policy.hosts().isEmpty())
				features.put(NETWORK_PROXY_FEATURE, true);
		}
		appendTable(copied, mapper, "features", features);
		appendTable(copied, mapper, "agents", agents);
		appendTable(copied, mapper, "windows", windows);
		if (policy.sandboxed())
		{
			appendRunnerProfile(copied, sessionHome, codexFolder, writable, unwritable, temporaryDirectory, project,
				platform, policy, harnessHome == null);
		}
		Files.createDirectories(destination.getParent());
		Files.writeString(destination, copied.toString());
	}

	/**
	 * Marks a project as untrusted in the state that a session's configuration holds, under each key by which Codex looks
	 * the project up, replacing any trust that the state records for it.
	 *
	 * @param state    the tables of the session's trust and registrations, whose {@code projects} table this changes
	 * @param project  the session's working directory, as the session receives it
	 * @param platform the platform that the session runs on
	 * @throws IOException if a symbolic link in the project's path cannot be read
	 */
	private static void distrustProject(ObjectNode state, Path project, Platform platform) throws IOException
	{
		// Codex looks up the real path of its working directory first, then the path that it received
		Set<String> keys = new LinkedHashSet<>();
		keys.add(projectKey(RealPaths.resolve(project.toAbsolutePath()).toString(), platform));
		keys.add(projectKey(project.toString(), platform));
		ObjectNode projects;
		if (state.path("projects") instanceof ObjectNode retained)
			projects = retained;
		else
			projects = state.putObject("projects");
		// On Windows, a retained entry can spell the project's path in another case
		List<String> replaced = projects.propertyNames().stream().
			filter(name -> keys.contains(projectKey(name, platform))).
			toList();
		projects.remove(replaced);
		for (String key : keys)
			projects.putObject(key).put("trust_level", "untrusted");
	}

	/**
	 * Returns a project's path as Codex compares it with the keys of its {@code projects} table.
	 *
	 * @param path     the project's path
	 * @param platform the platform that Codex runs on
	 * @return the path, with its ASCII letters in lowercase on Windows, where Codex ignores their case
	 */
	private static String projectKey(String path, Platform platform)
	{
		if (!platform.isWindows())
			return path;
		StringBuilder key = new StringBuilder(path);
		for (int index = 0; index < key.length(); ++index)
		{
			char character = key.charAt(index);
			if (character >= 'A' && character <= 'Z')
				key.setCharAt(index, Character.toLowerCase(character));
		}
		return key.toString();
	}

	/**
	 * Reads the size at which the source configuration makes Codex compact a conversation.
	 *
	 * @param source the source configuration file, named when the setting is refused
	 * @param values the source configuration's values
	 * @return the value of the top-level {@code model_auto_compact_token_limit} setting, or empty if the source has no
	 *         such setting
	 * @throws SessionRefusedException if the setting's value is not a positive integer
	 */
	private static OptionalLong autoCompactLimit(Path source, JsonNode values) throws SessionRefusedException
	{
		assert source != null;
		assert values != null;
		JsonNode limit = values.path(AUTO_COMPACT_LIMIT);
		if (limit.isMissingNode())
			return OptionalLong.empty();
		boolean isPositiveInteger = limit.isIntegralNumber() && limit.canConvertToLong() && limit.asLong() > 0;
		if (!isPositiveInteger)
		{
			throw new SessionRefusedException("CAT does not start the session: " + source + " sets " +
				AUTO_COMPACT_LIMIT + " to a value that is not a positive integer. Set it to the number of tokens at " +
				"which Codex compacts a conversation, or remove it.");
		}
		return OptionalLong.of(limit.asLong());
	}

	/**
	 * Adds a parent's Windows sandbox selection to a session's configuration tables.
	 *
	 * @param selection the selection, by dotted setting name, each value as TOML would spell a string or a boolean
	 * @param windows   receives the {@code [windows]} entries
	 * @param features  receives the {@code [features]} entries
	 */
	private static void putSandboxSelection(Map<String, String> selection, ObjectNode windows, ObjectNode features)
	{
		for (Entry<String, String> entry : selection.entrySet())
		{
			String key = entry.getKey();
			int dot = key.indexOf('.');
			ObjectNode table = switch (key.substring(0, Math.max(dot, 0)))
			{
				case "windows" -> windows;
				case "features" -> features;
				default -> throw new IllegalArgumentException("A sandbox selection names an unknown table: " + key);
			};
			String name = key.substring(dot + 1);
			String value = entry.getValue();
			if (value.equals("true") || value.equals("false"))
				table.put(name, Boolean.parseBoolean(value));
			else
				table.put(name, value);
		}
	}

	/**
	 * Copies the parent configuration's multi-agent entries.
	 *
	 * @param parent       the parent configuration's values
	 * @param features     receives the {@code [features]} entries
	 * @param agents       receives the {@code [agents]} entries
	 * @param isolatedHome the session's own home
	 * @param project      the copied project that the session runs in
	 */
	private static void copyMultiAgentSettings(JsonNode parent, ObjectNode features, ObjectNode agents,
		Path isolatedHome, Path project)
	{
		assert parent != null;
		assert features != null;
		assert agents != null;
		JsonNode parentFeatures = parent.path("features");
		for (String name : MULTI_AGENT_FEATURES)
		{
			if (parentFeatures.has(name))
				features.set(name, parentFeatures.get(name));
		}
		JsonNode parentAgents = parent.path("agents");
		if (!parentAgents.isObject())
			return;
		for (Entry<String, JsonNode> entry : parentAgents.properties())
		{
			String name = entry.getKey();
			JsonNode value = entry.getValue();
			if (AGENT_LIMITS.contains(name))
				agents.set(name, value);
			else if (value.isObject() && isAvailableRole(value, isolatedHome, project))
				agents.set(name, value);
		}
	}

	/**
	 * Returns whether a session can use an agent role that the parent configures.
	 *
	 * @param role         the role's {@code [agents.<role>]} table
	 * @param isolatedHome the session's own home
	 * @param project      the copied project that the session runs in
	 * @return {@code true} if the role names no {@code config_file}, or names one inside {@code isolatedHome} or
	 *   {@code project}
	 */
	private static boolean isAvailableRole(JsonNode role, Path isolatedHome, Path project)
	{
		JsonNode configFile = role.get("config_file");
		if (configFile == null)
			return true;
		if (!configFile.isString())
			return false;
		Path file;
		try
		{
			file = Path.of(configFile.asString());
		}
		catch (InvalidPathException _)
		{
			return false;
		}
		if (!file.isAbsolute())
			return false;
		Path normalized = file.normalize();
		return normalized.startsWith(isolatedHome.toAbsolutePath().normalize()) ||
			normalized.startsWith(project.toAbsolutePath().normalize());
	}

	/**
	 * Appends a table to the isolated configuration.
	 *
	 * @param configuration the isolated configuration being assembled
	 * @param mapper        the TOML mapper
	 * @param name          the table's name
	 * @param entries       the table's entries; an empty table is not appended
	 */
	private static void appendTable(StringBuilder configuration, TomlMapper mapper, String name, ObjectNode entries)
	{
		if (entries.isEmpty())
			return;
		configuration.append(System.lineSeparator()).append('[').append(name).append(']').
			append(System.lineSeparator()).append(mapper.writeValueAsString(entries).lines().
				collect(Collectors.joining(System.lineSeparator()))).append(System.lineSeparator());
	}

	/**
	 * Gives the nested process's own runtime state the same narrowly scoped write authority as its project workspace.
	 *
	 * <p>
	 * The harness shell starts from the copied project, while the runner deliberately puts its credentials, session
	 * state, plugins, and configuration in a sibling isolated home. A workspace-only profile cannot initialize that
	 * shell because its required home lies outside the workspace. The child profile extends the built-in workspace
	 * profile and adds the newly created isolated home, the harness temporary directory, the shared dependency caches,
	 * and the copied project's Git permissions. It never extends the host's own permission profiles: they grant the
	 * host's Codex home, CAT user directory and other workspaces, which a nested session must neither change nor see.
	 * Codex's Linux sandbox creates
	 * its process lock and scratch state under the harness temporary directory before a shell command can run, so it
	 * needs the same temporary-directory authority as the parent workspace-write sandbox. Its temporary directory is
	 * created inside the runner-owned home beneath CAT work storage, rather than granting global {@code /tmp}; the
	 * harness sandbox uses it before the first shell command can run.
	 * <p>
	 * A thread that names a profile ignores {@code [sandbox_workspace_write]}, so the profile carries the session's
	 * whole sandbox policy: the policy's write denials that exist stay readable only, its read denials that exist are
	 * denied, and its network rules apply, as {@link #appendNetwork(StringBuilder, Platform, ChildPolicy)} renders them.
	 * A denied path that is missing is left out, because Codex's Linux sandbox would create a placeholder there. The
	 * files that the session's own Codex app server executes or trusts inside the home stay read-only to the commands,
	 * as {@link #addIsolatedHomeProtections(Map, Path)} describes. None of these write protections, nor the grant of
	 * the project's Git folder, applies to a path that a read denial covers, which stays denied.
	 *
	 * @param configuration      the isolated configuration being assembled
	 * @param isolatedHome       the fresh runtime home that the runner owns
	 * @param codexFolder        the session's Codex folder, inside or equal to {@code isolatedHome}, whose
	 *                           configuration, hooks and plugins stay read-only to the commands
	 * @param writable           the other directories that the session may write: the verified shared dependency caches
	 *                           and the extra writes that its launch asks for, which the policy keeps, and, when the
	 *                           session may request sessions, the nested session's requests directory and on Linux its
	 *                           response area
	 * @param unwritable         the directories that the session may only read, even inside a {@code writable} one: the
	 *                           nested session's responses directory when the session may request sessions
	 * @param temporaryDirectory the fresh harness temporary directory owned by the runner
	 * @param project            the copied project that the isolated session runs in
	 * @param platform           the platform that the session runs on
	 * @param policy             the session's policy
	 * @param ownsCodexFolder    {@code true} if the Codex folder is the session's own, in which the runner creates and
	 *                           protects the files that Codex trusts; {@code false} for a harness home, in which it
	 *                           creates nothing
	 * @throws SessionRefusedException if the session must bind local addresses on macOS
	 * @throws IOException             if the real path of a policy denial cannot be read
	 */
	private static void appendRunnerProfile(StringBuilder configuration, Path isolatedHome, Path codexFolder,
		List<Path> writable, List<Path> unwritable, Path temporaryDirectory, Path project, Platform platform,
		ChildPolicy policy, boolean ownsCodexFolder) throws IOException
	{
		assert configuration != null;
		assert isolatedHome != null;
		assert codexFolder != null;
		assert writable != null;
		assert unwritable != null;
		assert temporaryDirectory != null;
		configuration.append(System.lineSeparator()).append("[permissions.").append(RUNNER_PERMISSION_PROFILE).
			append(']').append(System.lineSeparator()).append("extends = \":workspace\"").
			append(System.lineSeparator()).append("[permissions.").append(RUNNER_PERMISSION_PROFILE).
			append(".filesystem]").append(System.lineSeparator());
		// A TOML table may not name a key twice, so an entry for a path that an earlier one names replaces it
		Map<String, String> filesystem = new LinkedHashMap<>();
		filesystem.put(toml(isolatedHome), "write");
		filesystem.put(TEMPORARY_DIRECTORY, "write");
		for (Path directory : writable)
			filesystem.put(toml(directory), "write");
		// The entries that keep the session from writing a path, and the one that lets it write the project's Git folder
		Map<Path, String> protections = new LinkedHashMap<>();
		// A harness home is no folder that the runner may create files in, and the session may not write it anyway
		if (ownsCodexFolder)
			addIsolatedHomeProtections(protections, codexFolder);
		addProjectGitPermissions(protections, project, platform);
		for (Path directory : unwritable)
			protections.put(directory, "read");
		for (Path denial : policy.writeDenials())
		{
			// Codex's Linux sandbox creates an empty placeholder at a denied path that is missing, which would add an
			// entry to a folder of the user's, such as a dependency cache
			if (Files.exists(denial))
				protections.put(denial, "read");
		}
		// The project is the working directory, which the built-in workspace profile lets the session write
		List<Path> grants = new ArrayList<>(List.of(isolatedHome, temporaryDirectory, project));
		grants.addAll(writable);
		// Codex applies the most specific entry, so one of these inside a denied path would let the session read it
		for (Entry<Path, String> protection : protections.entrySet())
		{
			if (!isReadDenied(protection.getKey(), policy.readDenials(), grants))
				filesystem.put(toml(protection.getKey()), protection.getValue());
		}
		for (Path denial : outermostExisting(policy.readDenials(), grants))
			filesystem.put(toml(denial), "deny");
		for (Entry<String, String> entry : filesystem.entrySet())
		{
			configuration.append('"').append(entry.getKey()).append("\" = \"").append(entry.getValue()).append('"').
				append(System.lineSeparator());
		}
		appendNetwork(configuration, platform, policy);
	}

	/**
	 * Appends the runner profile's network rules. With hosts, the session's commands may reach exactly the policy's
	 * hosts, which Codex enforces only while its {@code network_proxy} feature is on, and may bind local addresses
	 * only if the policy allows it; Codex's proxy refuses a host that
	 * {@link ChildPolicy#needsLocalBinding(String) needs local binding} without that permission. Without hosts, their
	 * network is off.
	 * <p>
	 * On macOS, Codex's sandbox lets a session that may bind local addresses connect directly to every loopback port,
	 * bypassing the proxy's host list, so the runner refuses such a session rather than widen it.
	 *
	 * @param configuration the isolated configuration being assembled
	 * @param platform      the platform that the session runs on
	 * @param policy        the session's policy
	 * @throws SessionRefusedException if the session must bind local addresses on macOS
	 */
	private static void appendNetwork(StringBuilder configuration, Platform platform, ChildPolicy policy)
		throws SessionRefusedException
	{
		configuration.append("[permissions.").append(RUNNER_PERMISSION_PROFILE).append(".network]").
			append(System.lineSeparator());
		if (policy.hosts().isEmpty())
		{
			configuration.append("enabled = false").append(System.lineSeparator());
			return;
		}
		configuration.append("enabled = true").append(System.lineSeparator());
		if (policy.allowLocalBinding())
		{
			if (platform == Platform.MACOS_X64 || platform == Platform.MACOS_ARM64)
			{
				throw new SessionRefusedException("CAT does not start the session: its hosts " +
					new TreeSet<>(policy.hosts()) + " include localhost or a loopback, private or link-local " +
					"address, which Codex reaches only if the session may bind local addresses, and on macOS that " +
					"would let the session's commands reach every loopback port. Use hosts that are none of these.");
			}
			configuration.append("allow_local_binding = true").append(System.lineSeparator());
		}
		StringJoiner domains = new StringJoiner(", ", "domains = { ", " }");
		for (String host : new TreeSet<>(policy.hosts()))
			domains.add('"' + TomlStrings.escape(host) + "\" = \"allow\"");
		configuration.append(domains).append(System.lineSeparator());
	}

	/**
	 * Makes read-only the files that the session's own Codex app server executes or trusts inside its isolated home,
	 * while leaving the rest of the home writable.
	 * <p>
	 * The session's commands may write the home so that the harness and its tools keep their scratch state, but they
	 * may not rewrite the configuration, the hooks file beside it, or the plugin cache that holds the hook scripts.
	 * The app server reads a hook's declaration and its approval but never its script, so a command that rewrote the
	 * script would have the app server run the new program outside the command sandbox. The runner writes these files
	 * before the session starts, from outside the command sandbox, so making them read-only to the commands leaves the
	 * nested session's setup unaffected. A read entry also forbids creating the path, so a command cannot plant a
	 * user-level {@code hooks.json} that Codex would trust without an approval.
	 * <p>
	 * The sandbox puts an empty regular file at a read entry's path when nothing exists there, and a configuration
	 * reader rejects an empty file. The method therefore first writes a {@code hooks.json} that defines no hooks when
	 * the home has none, and leaves an existing one as it is. Codex also keeps a writable root's {@code .codex} folder
	 * read-only, so its sandbox cannot create that placeholder inside the session's Codex folder at all and refuses
	 * to start the thread. The method therefore also creates an empty plugin folder when the session installs no
	 * plugins.
	 *
	 * @param protections  the runner profile's entries that protect paths, which this adds to
	 * @param isolatedHome the session's Codex folder, which holds its configuration, hooks and plugins
	 * @throws IOException if the hooks file or the plugin folder cannot be created
	 */
	private static void addIsolatedHomeProtections(Map<Path, String> protections, Path isolatedHome)
		throws IOException
	{
		Files.createDirectories(isolatedHome);
		Path hooks = isolatedHome.resolve("hooks.json");
		if (!Files.exists(hooks, LinkOption.NOFOLLOW_LINKS))
			Files.writeString(hooks, "{\"hooks\":{}}" + System.lineSeparator());
		Path plugins = isolatedHome.resolve("plugins");
		if (!Files.exists(plugins, LinkOption.NOFOLLOW_LINKS))
			Files.createDirectory(plugins);
		for (String trusted : List.of("config.toml", "hooks.json", "plugins"))
			protections.put(isolatedHome.resolve(trusted), "read");
	}

	/**
	 * Lets the session write the copied project's Git metadata while keeping it from writing configuration and hooks.
	 *
	 * @param protections the runner profile's entries that protect paths, which this adds to
	 * @param project     the copied project that the isolated session runs in
	 * @param platform    the platform that the session runs on
	 */
	private static void addProjectGitPermissions(Map<Path, String> protections, Path project, Platform platform)
	{
		// Windows uses Codex's own Windows sandbox rather than Linux's read-only mounts. Without verified
		// protection for config and hooks there, keep Git metadata under the built-in workspace restrictions.
		if (platform.isWindows())
			return;
		Path git = project.resolve(".git");
		// A linked worktree or symbolic link can point outside the copied project; only its own directory is granted.
		if (!Files.isDirectory(git, LinkOption.NOFOLLOW_LINKS))
			return;

		// Configuration and hooks can make a later Git command execute session-written code. Give the session the
		// refs, objects and index it needs for commits and worktrees, while leaving those execution settings read-only.
		protections.put(git, "write");
		for (String protectedPath : ProtectedProjectFiles.gitNames())
			protections.put(git.resolve(protectedPath), "read");
	}

	/**
	 * Escapes one filesystem path for a TOML basic string.
	 *
	 * @param path the path to render
	 * @return a TOML-safe absolute path value
	 */
	private static String toml(Path path)
	{
		assert path != null;
		return TomlStrings.escape(path.toAbsolutePath().normalize().toString());
	}

	/**
	 * Adds the permission profile that a session's thread runs under.
	 *
	 * @param destination the isolated Codex configuration
	 * @param readOnlyEvidence the completed evidence directories and files that the session may read but not change
	 * @param deniedReads the existing files and directories that the session must not read
	 * @return the profile that the thread names, or an empty string if the thread uses the workspace-write sandbox
	 * @throws NullPointerException if any of the arguments are null
	 * @throws IOException          if the isolated configuration cannot be read, parsed or updated
	 */
	public static String addSessionProfile(Path destination, List<Path> readOnlyEvidence, List<Path> deniedReads)
		throws IOException
	{
		return addSessionProfile(destination, readOnlyEvidence, deniedReads, RUNNER_PERMISSION_PROFILE, List.of());
	}

	/**
	 * Adds the thread profile above the runner profile selected for its app-server command.
	 *
	 * @param destination the isolated Codex configuration
	 * @param readOnlyEvidence the evidence the thread may read
	 * @param deniedReads the additional paths the thread must not read
	 * @param runnerProfile the base profile of the thread
	 * @param workingFolders the folders that the built-in base of the runner profile lets the thread write, such as its
	 *   project, inside which a denial stays in effect although a folder around them is denied
	 * @return the thread's profile, or empty when the default runner sandbox applies
	 * @throws IOException if the configuration cannot be updated
	 */
	static String addSessionProfile(Path destination, List<Path> readOnlyEvidence, List<Path> deniedReads,
		String runnerProfile, List<Path> workingFolders) throws IOException
	{
		requireThat(destination, "destination").isNotNull();
		requireThat(readOnlyEvidence, "readOnlyEvidence").isNotNull();
		requireThat(deniedReads, "deniedReads").isNotNull();
		requireThat(workingFolders, "workingFolders").isNotNull();
		String profile = runnerProfile;
		if (!readOnlyEvidence.isEmpty())
		{
			addValidatorProfile(destination, readOnlyEvidence, runnerProfile);
			profile = VALIDATOR_PERMISSION_PROFILE;
		}
		if (!deniedReads.isEmpty())
		{
			addDeniedReadsProfile(destination, profile, deniedReads, workingFolders);
			return DENIED_READS_PERMISSION_PROFILE;
		}
		if (RUNNER_PERMISSION_PROFILE.equals(profile))
			return "";
		return profile;
	}

	/**
	 * Selects a runner profile for a Linux app-server that already masks the named directories. Keep the default
	 * profile for other commands. Repeating the same mask in the thread would cover the evidence mounts. Denials
	 * below an outer mask still apply to the paths that the app-server reopens.
	 *
	 * @param destination the isolated Codex configuration
	 * @param maskedDirectories the real directory paths masked by the app-server command
	 * @param reopenedPaths the paths the command reopens inside those masks
	 * @param policy the launch's full read and write restrictions
	 * @return the runner profile for the app-server's thread
	 * @throws IOException if the configuration cannot be read or updated
	 */
	static String addMountedRunnerProfile(Path destination, List<Path> maskedDirectories, List<Path> reopenedPaths,
		ChildPolicy policy) throws IOException
	{
		if (maskedDirectories.isEmpty() || policy == null)
			return RUNNER_PERMISSION_PROFILE;
		Set<Path> repeatedDenials = new HashSet<>(policy.readDenials());
		repeatedDenials.retainAll(maskedDirectories);
		if (repeatedDenials.isEmpty())
			return RUNNER_PERMISSION_PROFILE;
		String configuration = BoundedInput.readUtf8(destination, MAXIMUM_CONFIGURATION_BYTES, "Codex configuration");
		JsonNode permissions = parse(destination, configuration, "runner profile").path("permissions");
		if (!(permissions.path(RUNNER_PERMISSION_PROFILE) instanceof ObjectNode runner))
			throw new IOException("The mounted session is missing its CAT runner permission profile");
		ObjectNode mounted = runner.deepCopy();
		if (!(mounted.path("filesystem") instanceof ObjectNode filesystem))
			throw new IOException("The mounted session is missing its CAT runner filesystem permissions");
		List<String> keys = new ArrayList<>(filesystem.propertyNames());
		for (String key : keys)
		{
			if (filesystem.path(key).asString("").equals("deny"))
				filesystem.remove(key);
		}
		List<Path> grants = new ArrayList<>(reopenedPaths);
		grants.addAll(profileGrants(permissions, RUNNER_PERMISSION_PROFILE, List.of()));
		for (Path denial : outermostExisting(policy.readDenials(), grants, repeatedDenials))
			filesystem.put(denial.toString(), "deny");
		StringBuilder additions = new StringBuilder();
		appendTable(additions, TomlMapper.builder().build(), "permissions." + MOUNTED_RUNNER_PERMISSION_PROFILE, mounted);
		Files.writeString(destination, configuration + additions);
		return MOUNTED_RUNNER_PERMISSION_PROFILE;
	}

	/**
	 * Adds the profile that denies a session reading files and directories. The runner profile, which it extends, has
	 * entries that only decide whether the session may write a path: its read entries, and its write entry for the
	 * {@code .git} folder of a working folder. The profile also denies each of those paths that lies inside a denied
	 * path, because such an entry would let the session read it.
	 *
	 * @param destination    the isolated Codex configuration
	 * @param parentProfile  the profile whose permissions the session otherwise has
	 * @param deniedReads    the files and directories to deny; a path that no longer exists is skipped
	 * @param workingFolders the folders that the built-in base of the profile lets the session write
	 * @throws IOException if the isolated configuration cannot be read, parsed or updated
	 */
	private static void addDeniedReadsProfile(Path destination, String parentProfile, List<Path> deniedReads,
		List<Path> workingFolders) throws IOException
	{
		String configuration = BoundedInput.readUtf8(destination, MAXIMUM_CONFIGURATION_BYTES, "Codex configuration");
		if (!configuration.contains("[permissions." + RUNNER_PERMISSION_PROFILE + "]"))
			throw new IOException("Denying reads requires the CAT runner permission profile");
		String section = "[permissions." + DENIED_READS_PERMISSION_PROFILE;
		StringBuilder profile = new StringBuilder(configuration).append(System.lineSeparator()).append(section).
			append(']').append(System.lineSeparator()).append("extends = \"").append(parentProfile).append('"').
			append(System.lineSeparator()).append(section).append(".filesystem]").append(System.lineSeparator());
		JsonNode permissions;
		try
		{
			permissions = TomlMapper.builder().build().readTree(configuration).path("permissions");
		}
		catch (JacksonException e)
		{
			throw new IOException("Cannot parse the permission profiles of " + destination, e);
		}
		// The built-in profile's write of the working folder is more specific than a denial of a folder around it, so a
		// denial inside the working folder needs its own entry
		List<Path> grants = new ArrayList<>(workingFolders);
		grants.addAll(profileGrants(permissions, parentProfile, workingFolders));
		// A TOML table may not name a key twice
		Set<String> denied = new LinkedHashSet<>();
		for (Path deniedRead : outermostExisting(deniedReads, grants))
			denied.add(toml(deniedRead));
		// Codex applies the most specific entry, so an entry that only decides writing would let the session read its path
		// inside a denied path
		for (Path writingEntryPath : writingEntryPaths(permissions, parentProfile, workingFolders))
		{
			if (isReadDenied(writingEntryPath, deniedReads, grants))
				denied.add(toml(writingEntryPath));
		}
		for (String path : denied)
			profile.append('"').append(path).append("\" = \"deny\"").append(System.lineSeparator());
		Files.writeString(destination, profile.toString());
	}

	/**
	 * Returns the paths that the entries of a permission profile and of the profiles that it extends open to the
	 * session, for reading or writing. An entry of a runner profile that only decides writing, as
	 * {@link #writingEntryPaths(JsonNode, String, List)} returns it, opens nothing. The built-in profiles, whose names
	 * start with {@code :}, and the special paths, whose names do the same, add none.
	 *
	 * @param permissions    the configuration's {@code permissions} table
	 * @param profile        the profile
	 * @param workingFolders the folders that the built-in base of the profile lets the session write
	 * @return the paths, each resolved to the file that it reaches
	 * @throws IOException if a symbolic link in a path cannot be read
	 */
	private static List<Path> profileGrants(JsonNode permissions, String profile, List<Path> workingFolders)
		throws IOException
	{
		List<Path> grants = new ArrayList<>();
		for (ProfileEntry entry : profileEntries(permissions, profile, workingFolders))
		{
			if (!entry.access().equals("deny") && !entry.onlySetsWriting())
				grants.add(RealPaths.resolve(entry.path()));
		}
		return grants;
	}

	/**
	 * Returns the paths of the entries that only decide writing in the runner profiles of a permission profile's chain:
	 * the read entries, which keep the session from writing a path, and the write entry for the {@code .git} folder of a
	 * working folder, which lets the session write what the built-in base keeps it from writing.
	 *
	 * @param permissions    the configuration's {@code permissions} table
	 * @param profile        the profile
	 * @param workingFolders the folders that the built-in base of the profile lets the session write
	 * @return the paths, as the entries name them
	 */
	private static List<Path> writingEntryPaths(JsonNode permissions, String profile, List<Path> workingFolders)
	{
		return profileEntries(permissions, profile, workingFolders).stream().
			filter(ProfileEntry::onlySetsWriting).
			map(ProfileEntry::path).
			toList();
	}

	/**
	 * Returns the filesystem entries of a permission profile and of the profiles that it extends that name an absolute
	 * path.
	 *
	 * @param permissions    the configuration's {@code permissions} table
	 * @param profile        the profile
	 * @param workingFolders the folders that the built-in base of the profile lets the session write
	 * @return the entries, those of {@code profile} first
	 */
	private static List<ProfileEntry> profileEntries(JsonNode permissions, String profile, List<Path> workingFolders)
	{
		Set<Path> workingGitFolders = new HashSet<>();
		for (Path folder : workingFolders)
			workingGitFolders.add(folder.toAbsolutePath().normalize().resolve(".git"));
		List<ProfileEntry> result = new ArrayList<>();
		Set<String> visited = new HashSet<>();
		String name = profile;
		while (!name.startsWith(":") && visited.add(name))
		{
			boolean runner = name.equals(RUNNER_PERMISSION_PROFILE) || name.equals(MOUNTED_RUNNER_PERMISSION_PROFILE);
			JsonNode entries = permissions.path(name).path("filesystem");
			for (Entry<String, JsonNode> entry : entries.properties())
			{
				if (entry.getKey().startsWith(":") || !entry.getValue().isString())
					continue;
				Path path = Path.of(entry.getKey());
				String access = entry.getValue().asString();
				if (!path.isAbsolute())
					continue;
				boolean keepsFromWriting = access.equals("read");
				boolean opensWorkingGit = access.equals("write") && workingGitFolders.contains(path);
				result.add(new ProfileEntry(path, access, runner && (keepsFromWriting || opensWorkingGit)));
			}
			name = permissions.path(name).path("extends").asString(":");
		}
		return result;
	}

	/**
	 * Returns the read denials that Codex's sandbox can apply. Codex's Linux sandbox creates an empty placeholder at a
	 * missing denied path while the session runs, which would block CAT or the parent from creating that path, so a
	 * missing path is left out. A denial inside another one adds nothing, so it is left to the outer one, unless the
	 * profile grants a folder between them or the denied path
	 * itself: Codex applies the most specific entry, so that grant would let the session read the inner path, and the
	 * Linux sandbox hides a path inside a writable folder after it exposes that folder. Each denial is named by its
	 * real path, which also covers every symbolic-link alias.
	 *
	 * @param denials the files and directories that the session must not read
	 * @param grants  the absolute paths that the profile lets the session read or write
	 * @return the real paths of the existing denials that lie inside no other one, or inside a grant inside it, each
	 *   once, in their order
	 * @throws IOException if the real path of a denial or a grant cannot be read
	 */
	private static List<Path> outermostExisting(List<Path> denials, List<Path> grants) throws IOException
	{
		return outermostExisting(denials, grants, Set.of());
	}

	/**
	 * Finds the effective existing denials after excluding exact paths masked by the app-server.
	 *
	 * @param denials the paths to deny
	 * @param grants the paths the thread may read or write
	 * @param masked the real paths already masked outside the thread
	 * @return the real paths to deny in the thread
	 * @throws IOException if a denial or a grant cannot be resolved
	 */
	private static List<Path> outermostExisting(List<Path> denials, List<Path> grants, Set<Path> masked)
		throws IOException
	{
		List<Path> resolvedGrants = RealPaths.resolveAll(grants);
		List<Path> existing = new ArrayList<>(existingRealPaths(denials));
		existing.removeAll(masked);
		List<Path> outermost = new ArrayList<>();
		for (Path denial : existing)
		{
			boolean nested = existing.stream().anyMatch(other -> !other.equals(denial) &&
				isCoveredBy(denial, other, resolvedGrants));
			if (!nested)
				outermost.add(denial);
		}
		return outermost;
	}

	/**
	 * Indicates whether an existing read denial covers a path.
	 *
	 * @param path    the path, which may not exist
	 * @param denials the files and directories that the session must not read
	 * @param grants  the absolute paths that the profile lets the session read or write
	 * @return {@code true} if a denial is the path, or a directory around it with no grant between them
	 * @throws IOException if the real path of the path, a denial or a grant cannot be read
	 */
	private static boolean isReadDenied(Path path, List<Path> denials, List<Path> grants) throws IOException
	{
		Path realPath = RealPaths.resolve(path.toAbsolutePath().normalize());
		List<Path> resolvedGrants = RealPaths.resolveAll(grants);
		return existingRealPaths(denials).stream().anyMatch(denial -> isCoveredBy(realPath, denial, resolvedGrants));
	}

	/**
	 * Returns the real paths of the denials that exist.
	 *
	 * @param denials the files and directories that the session must not read
	 * @return the real paths, each once, in the order of {@code denials}
	 * @throws IOException if the real path of a denial cannot be read
	 */
	private static Set<Path> existingRealPaths(List<Path> denials) throws IOException
	{
		Set<Path> existing = new LinkedHashSet<>();
		for (Path denial : denials)
		{
			if (Files.exists(denial))
				existing.add(denial.toRealPath());
		}
		return existing;
	}

	/**
	 * Indicates whether a denial covers a path: the path is the denied one or lies below it, with no grant at or above
	 * the path inside the denied directory, which Codex would apply instead as the more specific entry.
	 *
	 * @param path   the path's real path
	 * @param denial the denial's real path
	 * @param grants the real paths that the profile lets the session read or write
	 * @return {@code true} if the denial covers the path
	 */
	private static boolean isCoveredBy(Path path, Path denial, List<Path> grants)
	{
		return path.startsWith(denial) && grants.stream().noneMatch(grant -> !grant.equals(denial) &&
			grant.startsWith(denial) && path.startsWith(grant));
	}

	/**
	 * Adds the profile used when an independent validator reads the completed evidence of the run that it validates.
	 *
	 * @param destination the isolated Codex configuration
	 * @param evidenceRoots the completed evidence directories and files
	 * @throws IOException if the isolated configuration cannot be updated
	 */
	public static void addValidatorProfile(Path destination, List<Path> evidenceRoots) throws IOException
	{
		addValidatorProfile(destination, evidenceRoots, RUNNER_PERMISSION_PROFILE);
	}

	/**
	 * Adds the read-only evidence grant above the runner profile selected for the thread.
	 *
	 * @param destination the isolated Codex configuration
	 * @param evidenceRoots the evidence paths
	 * @param runnerProfile the base profile of the thread
	 * @throws IOException if the configuration cannot be updated
	 */
	private static void addValidatorProfile(Path destination, List<Path> evidenceRoots, String runnerProfile)
		throws IOException
	{
		requireThat(evidenceRoots, "evidenceRoots").isNotEmpty();
		String configuration = BoundedInput.readUtf8(destination, MAXIMUM_CONFIGURATION_BYTES, "Codex configuration");
		if (!configuration.contains("[permissions." + RUNNER_PERMISSION_PROFILE + "]"))
			throw new IOException("Read-only validator evidence requires the CAT runner permission profile");
		// A validator's verdict is credible only if the harness can read the validated run's evidence but cannot rewrite
		// it.
		Files.writeString(destination, configuration + System.lineSeparator() + "[permissions." +
			VALIDATOR_PERMISSION_PROFILE + "]" + System.lineSeparator() + "extends = \"" + runnerProfile +
			"\"" + System.lineSeparator() + "[permissions." + VALIDATOR_PERMISSION_PROFILE + ".filesystem]" +
			System.lineSeparator() + evidencePermissions(evidenceRoots));
	}

	/**
	 * Renders the exact read-only authority needed for completed evidence.
	 *
	 * @param evidenceRoots the completed evidence directories and files
	 * @return TOML filesystem permission entries
	 * @throws IOException if an evidence entry cannot be canonicalized
	 */
	private static String evidencePermissions(List<Path> evidenceRoots) throws IOException
	{
		StringBuilder result = new StringBuilder();
		for (Path evidenceRoot : evidenceRoots)
		{
			String quotedEvidenceRoot = evidenceRoot.toRealPath().toString().replace("\\", "\\\\").replace("\"", "\\\"");
			result.append('"').append(quotedEvidenceRoot).append("\" = \"read\"").append(System.lineSeparator());
		}
		return result.toString();
	}

	/**
	 * Copies the host's existing approvals for CAT's hooks into an isolated Codex home.
	 * <p>
	 * Codex checks the copied approval against the installed declaration. Explicit host disablement is preserved even
	 * if the host has no approval for the hook.
	 *
	 * @param source the host Codex configuration file
	 * @param destination the isolated Codex configuration file
	 * @throws IOException if configuration I/O fails
	 */
	public static void copyTrustedCatHooks(Path source, Path destination) throws IOException
	{
		if (!Files.isRegularFile(source))
			return;
		JsonNode state = hookState(source);
		StringBuilder approvals = new StringBuilder(256);
		for (String key : CAT_HOOK_KEYS)
		{
			JsonNode hook = state.path(key);
			String hash = hook.path("trusted_hash").asString("");
			boolean approved = TRUSTED_HASH.matcher(hash).matches();
			boolean disabled = hook.path("enabled").isBoolean() && !hook.path("enabled").booleanValue();
			if (!approved && !disabled)
				continue;
			approvals.append(System.lineSeparator()).append("[hooks.state.\"").append(key).append("\"]").
				append(System.lineSeparator());
			if (approved)
				approvals.append("trusted_hash = \"").append(hash).append('"').append(System.lineSeparator());
			if (disabled)
				approvals.append("enabled = false").append(System.lineSeparator());
		}
		if (approvals.isEmpty())
			return;
		Files.createDirectories(destination.getParent());
		Files.writeString(destination, approvals.toString(), java.nio.file.StandardOpenOption.CREATE,
			java.nio.file.StandardOpenOption.APPEND);
	}

	/**
	 * Records a set of approvals whose native source and destination records have already been matched.
	 *
	 * @param destination the isolated configuration file
	 * @param bound exact trial hook keys mapped to their full native hashes
	 * @throws IOException if configuration I/O fails
	 */
	static void copyBoundHooks(Path destination, Map<String, String> bound) throws IOException
	{
		StringBuilder approvals = new StringBuilder(256);
		for (Entry<String, String> approval : bound.entrySet())
		{
			String key = TomlStrings.escape(approval.getKey());
			String hash = CodexPluginHooks.declarationHash(approval.getValue());
			approvals.append(System.lineSeparator()).append("[hooks.state.\"").append(key).
				append("\"]").append(System.lineSeparator()).
				append("trusted_hash = \"").append(hash).append('"').append(System.lineSeparator());
		}
		if (approvals.isEmpty())
			return;
		Files.createDirectories(destination.getParent());
		Files.writeString(destination, approvals.toString(), java.nio.file.StandardOpenOption.CREATE,
			java.nio.file.StandardOpenOption.APPEND);
	}

	/**
	 * Reads enabled host approval records without removing the native marketplace or source identity from their keys.
	 *
	 * @param source the host configuration file
	 * @return exact keys mapped to existing declaration approvals
	 * @throws IOException if the configuration cannot be read
	 */
	static Map<String, String> configuredHookApprovals(Path source) throws IOException
	{
		Map<String, String> approvals = new LinkedHashMap<>();
		if (!Files.isRegularFile(source))
			return approvals;
		for (Entry<String, JsonNode> entry : hookState(source).properties())
		{
			JsonNode hook = entry.getValue();
			String hash = hook.path("trusted_hash").asString("");
			JsonNode enabled = hook.path("enabled");
			if (TRUSTED_HASH.matcher(hash).matches() && (enabled.isMissingNode() ||
				(enabled.isBoolean() && enabled.booleanValue())))
			{
				approvals.put(entry.getKey(), hash);
			}
		}
		return approvals;
	}

	/**
	 * Returns the user's approvals of a plugin's hooks, from any marketplace. Codex keys an approval by
	 * {@code <plugin>@<marketplace>:<hook>}, where {@code <hook>} is the hooks file relative to the plugin directory,
	 * the event in snake case, the matcher group's index and the handler's index, separated by colons.
	 *
	 * @param source the host configuration file
	 * @param plugin the plugin's manifest name
	 * @return each approved hook's key without the plugin and marketplace, mapped to the hash that the user approved,
	 *   in configuration order; empty if {@code source} is not a file
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code plugin} is blank
	 * @throws IOException              if the configuration cannot be read
	 */
	public static Map<String, String> pluginHookApprovals(Path source, String plugin) throws IOException
	{
		requireThat(source, "source").isNotNull();
		requireThat(plugin, "plugin").isNotBlank();
		Map<String, String> approvals = new LinkedHashMap<>();
		if (!Files.isRegularFile(source))
			return approvals;
		Pattern key = Pattern.compile(Pattern.quote(plugin) + "@[^:\"]+:([^\"]+)");
		for (Entry<String, JsonNode> approval : hookState(source).properties())
		{
			Matcher match = key.matcher(approval.getKey());
			String hash = approval.getValue().path("trusted_hash").asString("");
			if (match.matches() && TRUSTED_HASH.matcher(hash).matches())
				approvals.put(match.group(1), hash);
		}
		return approvals;
	}

	/**
	 * Returns the hook state in an existing Codex configuration.
	 *
	 * @param source the configuration file
	 * @return the hook state, or a missing node
	 * @throws IOException if the configuration cannot be read or parsed
	 */
	private static JsonNode hookState(Path source) throws IOException
	{
		return parse(source, BoundedInput.readUtf8(source, MAXIMUM_CONFIGURATION_BYTES, "Codex configuration"),
			"hook state").
			path("hooks").path("state");
	}

	/**
	 * Prevents construction of utility class instances.
	 */
	private CodexConnectionConfiguration()
	{
	}

	/**
	 * A filesystem entry of a permission profile that names an absolute path.
	 *
	 * @param path            the path, as the entry names it
	 * @param access          the entry's access, such as {@code read}, {@code write} or {@code deny}
	 * @param onlySetsWriting indicates whether the entry only decides whether the session may write its path, and so
	 *                        opens no path that a denial covers: a runner profile's read entry, or its write entry for
	 *                        the {@code .git} folder of a working folder
	 */
	private record ProfileEntry(Path path, String access, boolean onlySetsWriting)
	{
	}
}
