package com.holdmyspot.cat.codex.runner;

import com.holdmyspot.cat.codex.layout.CodexSystemFolder;
import com.holdmyspot.cat.common.BoundedInput;
import com.holdmyspot.cat.common.runner.policy.ChildPolicy;
import com.holdmyspot.cat.common.runner.policy.ParentPolicy;
import com.holdmyspot.cat.common.runner.policy.ParentWrites;
import com.holdmyspot.cat.common.runner.policy.PolicyRefusal;
import com.holdmyspot.cat.common.runner.policy.SessionRefusedException;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.FileVisitOption;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map.Entry;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Stream;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.dataformat.toml.TomlMapper;

/**
 * Checks, for {@link CodexConnectionConfiguration}, the machine-wide files that Codex reads for every session: that no
 * session which asks for this one can change them, and that those which are not configuration layers only restrict the
 * session.
 */
final class CodexMachineFileCheck
{
	/**
	 * The levels below the machine-wide {@code skills} folder in which CAT looks for a {@code SKILL.md} file. Codex
	 * {@code rust-v0.180.0} lists folders down to six levels below that folder, so it loads no skill file below the
	 * seventh.
	 */
	private static final int SKILLS_SEARCH_DEPTH = 7;
	/**
	 * Every top-level entry of the requirements file that Codex {@code rust-v0.180.0} reads
	 * ({@code ConfigRequirementsToml} in {@code codex-rs/config/src/config_requirements.rs}), under each of its names.
	 * The file may set one of them only if {@link #RESTRICTING_REQUIREMENTS} lists it or
	 * {@code requireRestrictingRequirement} checks its value. An entry that Codex does not read passes, because it has
	 * no effect.
	 */
	private static final Set<String> PUBLISHED_REQUIREMENTS = Set.of("""
		additional_developer_instructions allow_appshots allow_browser_and_computer_use allow_local allow_login_shell
		allow_managed_hooks_only allow_remote_control allowed_approval_policies allowed_approvals_reviewers
		allowed_chatgpt_workspaces allowed_login_methods allowed_model_providers allowed_permission_profiles
		allowed_sandbox_modes allowed_web_search_modes application apps auto_review browser_use chatgpt_base_url
		check_for_update_on_startup cli_auth_credentials_store computer_use config_server default_permissions
		enforce_residency experimental_network feature_requirements features feedback gateway guardian_extra_policy
		guardian_policy_config hooks in_app_browser log_dir marketplaces mcp_servers model_catalog_json model_provider
		model_providers models network_proxy otel permissions plugins remote_sandbox_config rules sqlite_home
		unsafe_enforce_sqlite_journal_mode windows workload_grants workspace_announcements
		""".strip().split("\\s+"));
	/**
	 * The requirements entries that the file may set to any value. Each limits what a session may do or choose, such as
	 * its sandbox modes, login methods, plugins and MCP servers, or changes what the model is told or which model a
	 * thread starts with. None names a server, a destination or a program that Codex uses, or gives a command more
	 * access.
	 */
	private static final Set<String> RESTRICTING_REQUIREMENTS = Set.of("additional_developer_instructions",
		"allow_appshots", "allow_browser_and_computer_use", "allow_local", "allow_login_shell",
		"allow_managed_hooks_only", "allow_remote_control", "allowed_approvals_reviewers", "allowed_chatgpt_workspaces",
		"allowed_login_methods", "allowed_sandbox_modes", "check_for_update_on_startup", "enforce_residency", "feedback",
		"guardian_extra_policy", "guardian_policy_config", "marketplaces", "mcp_servers", "models", "plugins",
		"remote_sandbox_config", "rules", "windows", "workspace_announcements");

	/**
	 * Prevents instantiation.
	 */
	private CodexMachineFileCheck()
	{
	}

	/**
	 * Refuses a session when the commands of a sandboxed session that asks for it, directly or through other sessions,
	 * can change or create a machine-wide file or folder: the path, anything in it or a folder above it. The path need
	 * not exist.
	 *
	 * @param path   the absolute path of the file or folder
	 * @param policy the session's policy
	 * @throws SessionRefusedException if the commands can change or create the path or anything in it
	 * @throws IOException             if a folder cannot be listed or a symbolic link cannot be read
	 */
	static void requireUnchangeable(Path path, ChildPolicy policy) throws IOException
	{
		assert path != null;
		assert policy != null;
		String fix = "Keep the commands of the session that asks for this one from writing " + path + ", anything in " +
			"it or a folder above it, then start the session again";
		try
		{
			for (ParentWrites writes : policy.parentWrites())
			{
				ParentPolicy requester = writes.asParentPolicy();
				requester.requireTrustedWithParents(path, fix);
				// A writable path below a folder, or a link in it, changes what Codex reads through the folder
				requester.requireTrustedTreeDespiteUnreadWrites(path);
			}
		}
		catch (PolicyRefusal e)
		{
			throw new SessionRefusedException("CAT does not start the session: Codex reads " + path + " for the " +
				"session, and CAT cannot rely on it while the session that asks for this one runs commands: " + e.reason() +
				". " + e.fix() + ".", e);
		}
	}

	/**
	 * Refuses a session for which a machine-wide file other than a configuration layer would let it do more than its
	 * policy allows. Codex reads these files and folders for every session: {@code hooks.json}, {@code rules},
	 * {@code agents} and {@code skills} beside the system configuration layer, and the requirements file. Each is
	 * refused, whether or not it exists, if {@link #requireUnchangeable(Path, ChildPolicy)} refuses it. The session is
	 * also refused if:
	 * <ul>
	 * <li>{@code hooks.json} does not show that it declares no hook</li>
	 * <li>{@code rules}, {@code agents} or {@code skills} holds a rules file, role file or skill that Codex loads</li>
	 * <li>the requirements file declares hooks, does not allow the approval policy {@code never} or cached web search,
	 * or has another entry that CAT does not know to only restrict the session</li>
	 * </ul>
	 *
	 * @param system the machine-wide folder
	 * @param policy the session's policy
	 * @throws SessionRefusedException if a file or folder is refused
	 * @throws IOException             if one of them cannot be read or listed, or the location of the requirements
	 *                                 file cannot be read
	 */
	static void requireHarmlessFiles(CodexSystemFolder system, ChildPolicy policy) throws IOException
	{
		assert system != null;
		assert policy != null;
		requireNoHooks(system.hooks(), policy);
		// Codex reads only the rules files that the folder itself holds
		requireNoLoadedFile(system.rules(), 1, name -> name.endsWith(".rules"), "an exec policy rules file", policy);
		requireNoLoadedFile(system.agents(), Integer.MAX_VALUE, name -> name.endsWith(".toml"), "a subagent role file",
			policy);
		requireNoLoadedFile(system.skills(), SKILLS_SEARCH_DEPTH, "SKILL.md"::equals, "a skill file", policy);
		requireRestrictingRequirements(system.requirements(), policy);
	}

	/**
	 * Refuses a session when the machine-wide hooks file can be changed by a requesting session's commands or does not
	 * show that it declares no hook.
	 *
	 * @param file   the hooks file, which may not exist
	 * @param policy the session's policy
	 * @throws SessionRefusedException if the file is refused
	 * @throws IOException             if the file or a symbolic link on the way to it cannot be read
	 */
	private static void requireNoHooks(Path file, ChildPolicy policy) throws IOException
	{
		requireUnchangeable(file, policy);
		if (!Files.isRegularFile(file))
			return;
		String text = BoundedInput.readUtf8(file, CodexConnectionConfiguration.MAXIMUM_CONFIGURATION_BYTES,
			"Codex hooks file");
		JsonNode values;
		try
		{
			values = JsonMapper.builder().build().readTree(text);
		}
		catch (JacksonException e)
		{
			throw new SessionRefusedException("CAT does not start the session: it cannot parse " + file + ", so it " +
				"cannot tell whether the file declares hooks, which Codex runs outside the sandbox of the session's " +
				"commands. Fix or remove the file, then start the session again.", e);
		}
		if (declaresNoHook(values))
			return;

		throw new SessionRefusedException("CAT does not start the session: Codex loads hooks from " + file + " for " +
			"every session and runs them outside the sandbox of the session's commands, and the file does not show that " +
			"it declares none. Remove the file, or the hooks in it, then start the session again.");
	}

	/**
	 * Indicates whether a hooks file declares no hook: it is empty, or an object whose {@code hooks} entry is absent or
	 * lists no hook for any event.
	 *
	 * @param values the file's content
	 * @return {@code true} if the file declares no hook
	 */
	private static boolean declaresNoHook(JsonNode values)
	{
		if (values.isMissingNode())
			return true;
		if (!values.isObject())
			return false;
		JsonNode hooks = values.path("hooks");
		return hooks.isMissingNode() ||
			(hooks.isObject() && hooks.valueStream().allMatch(event -> event.isArray() && event.isEmpty()));
	}

	/**
	 * Refuses a session when a requesting session's commands can change a machine-wide folder, or the folder holds a
	 * file that Codex loads from it.
	 *
	 * @param folder   the folder, which may not exist
	 * @param depth    the levels below the folder whose files Codex loads
	 * @param isLoaded indicates whether Codex loads a file of that name
	 * @param content  what such a file is, as the refusal names it
	 * @param policy   the session's policy
	 * @throws SessionRefusedException if the folder is refused
	 * @throws IOException             if the folder, a folder in it or a symbolic link cannot be read
	 */
	private static void requireNoLoadedFile(Path folder, int depth, Predicate<String> isLoaded, String content,
		ChildPolicy policy) throws IOException
	{
		requireUnchangeable(folder, policy);
		if (!Files.isDirectory(folder))
			return;
		// Codex follows symbolic links when it reads these folders
		try (Stream<Path> files = Files.walk(folder, depth, FileVisitOption.FOLLOW_LINKS))
		{
			Path loaded = files.filter(file -> !Files.isDirectory(file) &&
				isLoaded.test(file.getFileName().toString())).findFirst().orElse(null);
			if (loaded != null)
			{
				throw new SessionRefusedException("CAT does not start the session: Codex loads " + loaded + ", " +
					content + ", for every session, and CAT cannot tell whether it only restricts the session. Remove " +
					loaded + ", then start the session again.");
			}
		}
		catch (UncheckedIOException e)
		{
			throw new IOException("CAT cannot list " + folder + ", which Codex reads for the session: " +
				e.getCause().getMessage(), e.getCause());
		}
	}

	/**
	 * Refuses a session when a requesting session's commands can change the requirements file, or the file has an entry
	 * that CAT does not know to only restrict the session.
	 *
	 * @param file   the requirements file, which may not exist
	 * @param policy the session's policy
	 * @throws SessionRefusedException if the file is refused
	 * @throws IOException             if the file or a symbolic link on the way to it cannot be read
	 */
	private static void requireRestrictingRequirements(Path file, ChildPolicy policy) throws IOException
	{
		requireUnchangeable(file, policy);
		if (!Files.isRegularFile(file))
			return;
		String text = BoundedInput.readUtf8(file, CodexConnectionConfiguration.MAXIMUM_CONFIGURATION_BYTES,
			"Codex requirements file");
		JsonNode requirements;
		try
		{
			requirements = TomlMapper.builder().build().readTree(text);
		}
		catch (JacksonException e)
		{
			throw new SessionRefusedException("CAT does not start the session: it cannot parse the Codex requirements " +
				"file " + file + ", so it cannot tell whether the file gives the session more access than its sandbox " +
				"policy allows. Fix the file, then start the session again.", e);
		}
		for (Entry<String, JsonNode> entry : requirements.properties())
			requireRestrictingRequirement(file, entry.getKey(), entry.getValue(), policy);
	}

	/**
	 * Refuses an entry of the requirements file that CAT does not know to only restrict the session.
	 *
	 * @param file   the requirements file
	 * @param name   the entry's name
	 * @param value  the entry's value
	 * @param policy the session's policy
	 * @throws SessionRefusedException if the entry is refused
	 */
	private static void requireRestrictingRequirement(Path file, String name, JsonNode value, ChildPolicy policy)
		throws SessionRefusedException
	{
		switch (name)
		{
			case "features", "feature_requirements" -> requireHarmlessFeatureRequirements(file, name, value, policy);
			case "hooks" -> throw refusedRequirement(file, name, "Codex runs outside the sandbox of the session's " +
				"commands");
			case "allowed_approval_policies" ->
			{
				if (!isListed(value, CodexAppServerProtocol.APPROVAL_POLICY))
				{
					throw refusedRequirement(file, name, "does not allow the approval policy " +
						CodexAppServerProtocol.APPROVAL_POLICY + ", so Codex would replace the policy that CAT sets on the " +
						"session's thread");
				}
			}
			case "allowed_web_search_modes" ->
			{
				// Codex always allows "disabled". When the list allows another mode and leaves out "cached", Codex
				// gives that mode, such as live search, to a session that asks for cached search
				boolean keepsSearchCached = isListed(value, "cached") ||
					(value.isArray() && value.valueStream().allMatch(mode -> mode.asString("").equals("disabled")));
				if (!keepsSearchCached)
				{
					throw refusedRequirement(file, name, "does not allow cached web search, so Codex could give the " +
						"session another mode, such as live search");
				}
			}
			case "allowed_permission_profiles", "default_permissions" -> throw refusedRequirement(file, name,
				"can make Codex replace the permission profile that CAT gives the session with one that allows more");
			case "permissions" ->
			{
				boolean onlyDeniesReads = value.isObject() &&
					value.propertyNames().stream().allMatch("filesystem"::equals) &&
					value.path("filesystem").propertyNames().stream().allMatch("deny_read"::equals);
				if (!onlyDeniesReads)
					throw unknownRequirement(file, name);
			}
			default ->
			{
				boolean isRefused = PUBLISHED_REQUIREMENTS.contains(name) && !RESTRICTING_REQUIREMENTS.contains(name);
				if (isRefused)
					throw unknownRequirement(file, name);
			}
		}
	}

	/**
	 * Refuses a features entry of the requirements file that would turn on a feature that a configuration layer may not
	 * turn on either.
	 *
	 * @param file     the requirements file
	 * @param name     the name of the table
	 * @param features the table's value
	 * @param policy   the session's policy
	 * @throws SessionRefusedException if the value is not a table or has an entry that is not harmless
	 */
	private static void requireHarmlessFeatureRequirements(Path file, String name, JsonNode features, ChildPolicy policy)
		throws SessionRefusedException
	{
		if (!features.isObject())
			throw unknownRequirement(file, name);
		for (Entry<String, JsonNode> entry : features.properties())
		{
			if (!CodexConnectionConfiguration.isHarmlessFeature(entry.getKey(), entry.getValue(), policy))
				throw unknownRequirement(file, name + "." + entry.getKey());
		}
	}

	/**
	 * Indicates whether a list holds a text.
	 *
	 * @param list the value that should be a list
	 * @param text the text
	 * @return {@code true} if the value is a list that holds the text
	 */
	private static boolean isListed(JsonNode list, String text)
	{
		return list.isArray() && list.valueStream().anyMatch(element -> element.asString("").equals(text));
	}

	/**
	 * Returns the refusal of a session whose requirements file has an entry that CAT does not know to only restrict the
	 * session.
	 *
	 * @param file  the requirements file
	 * @param entry the entry's name
	 * @return the refusal
	 */
	private static SessionRefusedException unknownRequirement(Path file, String entry)
	{
		return refusedRequirement(file, entry, "CAT does not know to only restrict the session");
	}

	/**
	 * Returns the refusal of a session because of an entry of the requirements file. The refusal does not quote the
	 * entry's value, which may hold a secret.
	 *
	 * @param file    the requirements file
	 * @param entry   the entry's name
	 * @param problem why the entry is refused, as a clause that follows "which"
	 * @return the refusal
	 */
	private static SessionRefusedException refusedRequirement(Path file, String entry, String problem)
	{
		return new SessionRefusedException("CAT does not start the session: the Codex requirements file " + file +
			" sets " + entry + ", which " + problem + ". Change or remove the entry in " + file + ", then start the " +
			"session again.");
	}
}
