package com.holdmyspot.cat.codex.policy;

import com.holdmyspot.cat.codex.policy.PermissionEntry.Access;
import com.holdmyspot.cat.common.facts.VersionDifferences;
import com.holdmyspot.cat.common.runner.policy.HostAccess;
import com.holdmyspot.cat.common.runner.policy.PolicyRefusal;
import com.holdmyspot.cat.common.runner.policy.WriteUncertainty;
import java.io.BufferedReader;
import java.io.IOException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

/**
 * Reads the sandbox that Codex resolved for the latest turn of a thread, from the {@code permission_profile} of the
 * last {@code turn_context} record in the thread's rollout file.
 * <p>
 * The reader refuses, at any release, a record whose permission profile type or file system type it does not know. It
 * refuses another value that it does not know where the session's release is a scanned one or unknown, because an
 * unknown entry could deny what the reader would otherwise allow. For another release it notes the value for the
 * session's notice. A network state that it does not know leaves the network to the session's other sources. An
 * entry with an unknown access denies its path, and the sandbox says that the commands may write more than its
 * entries. An entry whose path type, special path kind, subpath or path the reader cannot read could govern any path,
 * and so could an entry below the workspace roots where it cannot read a workspace root. Where such an entry's access
 * is {@code deny}, the sandbox lets the commands read nothing and says that they may write less than its entries;
 * where it is {@code read}, the sandbox says that they may write less; and where it is {@code write}, the entry is
 * left out and the sandbox says that they may write more. The reader also reads the shell commands that the thread's
 * model asked Codex to run.
 */
public final class CodexRollout
{
	private static final JsonMapper JSON = JsonMapper.builder().build();
	private static final String FIX = "Update CAT to a release that supports this Codex release, then start a new " +
		"Codex session";
	/**
	 * The {@code cmd} string of a {@code tools.exec_command} call in a script, as a JSON string.
	 */
	private static final Pattern SCRIPT_COMMAND = Pattern.compile("\\bcmd\\s*:\\s*(\"(?:[^\"\\\\]|\\\\.)*\")");

	/**
	 * Prevents instantiation.
	 */
	private CodexRollout()
	{
	}

	/**
	 * Returns the identifier of the session that a rollout belongs to, from its {@code session_meta} record. A
	 * subagent thread's rollout names the session of the thread that started it.
	 *
	 * @param rollout the rollout file
	 * @return the session's identifier, or empty if the rollout's first record names none
	 * @throws IOException if the file cannot be read
	 */
	public static Optional<String> sessionId(Path rollout) throws IOException
	{
		try (BufferedReader reader = Files.newBufferedReader(rollout))
		{
			String line = reader.readLine();
			if (line == null)
				return Optional.empty();
			JsonNode record = JSON.readTree(line);
			if (!record.path("type").asString("").equals("session_meta"))
				return Optional.empty();
			JsonNode id = record.path("payload").path("session_id");
			if (!id.isString())
				return Optional.empty();
			return Optional.of(id.stringValue());
		}
		catch (JacksonException _)
		{
			return Optional.empty();
		}
	}

	/**
	 * The sandbox that a turn's record gives.
	 *
	 * @param sandbox      the sandbox, whose {@link CodexSandbox#writeUncertainties()} say how the folders that the
	 *                     record lets the commands write can differ from its entries, and which allows every host where
	 *                     the reader does not know the network state
	 * @param networkKnown indicates whether the reader knows the record's network state
	 */
	public record TurnSandbox(CodexSandbox sandbox, boolean networkKnown)
	{
		/**
		 * Creates a turn's sandbox.
		 *
		 * @param sandbox      the sandbox
		 * @param networkKnown indicates whether the reader knows the record's network state
		 * @throws NullPointerException if {@code sandbox} is null
		 */
		public TurnSandbox
		{
			requireThat(sandbox, "sandbox").isNotNull();
		}
	}

	/**
	 * Reads the sandbox of a thread's latest turn.
	 *
	 * @param rollout     the rollout file
	 * @param environment the environment of the session's Codex process
	 * @param slashTmp    the folder that Codex's {@code slash_tmp} special path names, or {@code null} if the machine
	 *                    has none
	 * @param differences the facts to read the session by, which collects the differences from them
	 * @return the sandbox, or empty if the rollout has no turn yet
	 * @throws IOException   if the file cannot be read
	 * @throws PolicyRefusal if the latest turn's record cannot be parsed, records an external sandbox, or holds a
	 *                       permission profile type or file system type that the reader does not know; or, where the
	 *                       release is scanned or unknown, holds another value that the reader does not know
	 */
	public static Optional<TurnSandbox> latestTurn(Path rollout, Map<String, String> environment, Path slashTmp,
		VersionDifferences differences) throws IOException, PolicyRefusal
	{
		Optional<JsonNode> payload = latestTurnPayload(rollout);
		if (payload.isEmpty())
			return Optional.empty();
		return Optional.of(sandbox(rollout, payload.get(), environment, slashTmp, differences));
	}

	/**
	 * Returns the name of the permissions profile that a thread's latest turn uses.
	 *
	 * @param rollout the rollout file
	 * @return the profile's name, or empty if the rollout has no turn yet or its latest turn names no profile
	 * @throws IOException   if the file cannot be read
	 * @throws PolicyRefusal if the latest turn's record cannot be parsed
	 */
	public static Optional<String> latestProfile(Path rollout) throws IOException, PolicyRefusal
	{
		return latestTurnPayload(rollout).map(payload -> payload.path("active_permission_profile").path("id")).
			filter(JsonNode::isString).map(JsonNode::stringValue);
	}

	/**
	 * Returns the reads that a thread's latest turn denies, as its {@code permission_profile} entries name them: the
	 * path of each denied path, and the pattern of each denied glob pattern, with the project roots' prefix replaced
	 * by each workspace root. Unlike {@link #latestTurn}, a pattern is named whether or not it matches an existing
	 * path.
	 *
	 * @param rollout     the rollout file
	 * @param environment the environment of the session's Codex process
	 * @param slashTmp    the folder that Codex's {@code slash_tmp} special path names, or {@code null} if the machine
	 *                    has none
	 * @param differences the facts to read the session by, which collects the differences from them
	 * @return the denied paths and patterns, in the profile's order, or an empty list if the rollout has no turn yet
	 *   or its latest turn's filesystem is not restricted
	 * @throws IOException   if the file cannot be read
	 * @throws PolicyRefusal if the latest turn's record cannot be parsed; or, where the release is scanned or unknown,
	 *                       holds a value that the reader does not know
	 */
	public static List<String> latestDeniedReads(Path rollout, Map<String, String> environment, Path slashTmp,
		VersionDifferences differences) throws IOException, PolicyRefusal
	{
		Optional<JsonNode> payload = latestTurnPayload(rollout);
		if (payload.isEmpty())
			return List.of();
		JsonNode fileSystem = payload.get().path("permission_profile").path("file_system");
		if (!fileSystem.path("type").asString("").equals("restricted"))
			return List.of();
		List<Path> workspaceRoots = new ArrayList<>();
		for (JsonNode root : payload.get().path("workspace_roots"))
			absolutePath(rollout, root.asString(""), differences).ifPresent(workspaceRoots::add);
		List<String> denied = new ArrayList<>();
		for (JsonNode entry : fileSystem.path("entries"))
		{
			if (!entry.path("access").asString("").equals("deny"))
				continue;
			JsonNode path = entry.path("path");
			switch (path.path("type").asString(""))
			{
				case "path" -> absolutePath(rollout, path.path("path").asString(""), differences).
					ifPresent(target -> denied.add(target.toString()));
				case "glob_pattern" -> denied.addAll(projectRootPatterns(path.path("pattern").asString(""),
					workspaceRoots));
				default ->
				{
					for (Path special : specialPaths(rollout, path.path("value"), workspaceRoots, environment, slashTmp,
						differences))
					{
						denied.add(special.toString());
					}
				}
			}
		}
		return denied;
	}

	/**
	 * Returns the latest shell command that a thread's model asked Codex to run whose text contains some text. A
	 * command is the {@code cmd} or {@code command} argument of a {@code function_call}, or the {@code cmd} string of
	 * each {@code tools.exec_command} call in the script of a {@code custom_tool_call}. A {@code command} that is an
	 * argument list is the script of a shell's {@code -c} or {@code -lc}, or else its arguments joined by spaces.
	 *
	 * @param rollout the rollout file
	 * @param text    the text
	 * @return the command, or empty if no call holds one that contains {@code text}
	 * @throws NullPointerException if any of the arguments are null
	 * @throws IOException          if the file cannot be read
	 */
	public static Optional<String> latestCommandContaining(Path rollout, String text) throws IOException
	{
		requireThat(rollout, "rollout").isNotNull();
		requireThat(text, "text").isNotNull();
		String latest = null;
		try (BufferedReader reader = Files.newBufferedReader(rollout))
		{
			for (String line = reader.readLine(); line != null; line = reader.readLine())
			{
				if (!line.contains("\"response_item\"") || !line.contains(text))
					continue;
				for (String command : commands(line))
				{
					if (command.contains(text))
						latest = command;
				}
			}
		}
		return Optional.ofNullable(latest);
	}

	/**
	 * Returns the shell commands of one rollout record, as {@link #latestCommandContaining(Path, String)} reads them.
	 *
	 * @param line the record's line
	 * @return the commands, in order, or an empty list if the record is no call or cannot be parsed
	 */
	private static List<String> commands(String line)
	{
		List<String> commands = new ArrayList<>();
		try
		{
			JsonNode payload = JSON.readTree(line).path("payload");
			switch (payload.path("type").asString(""))
			{
				case "function_call" ->
				{
					JsonNode arguments = JSON.readTree(payload.path("arguments").asString("{}"));
					JsonNode command = arguments.path("cmd");
					if (command.isMissingNode())
						command = arguments.path("command");
					if (command.isString())
						commands.add(command.stringValue());
					else if (command.isArray())
						commands.add(argumentList(command));
				}
				case "custom_tool_call" ->
				{
					Matcher matcher = SCRIPT_COMMAND.matcher(payload.path("input").asString(""));
					while (matcher.find())
						commands.add(JSON.readTree(matcher.group(1)).asString(""));
				}
				default ->
				{
				}
			}
		}
		catch (JacksonException _)
		{
			// A record that cannot be parsed names no command
		}
		return commands;
	}

	/**
	 * Returns the command of an argument list.
	 *
	 * @param arguments the argument list
	 * @return the script of a shell's {@code -c} or {@code -lc}, or else the arguments joined by spaces
	 */
	private static String argumentList(JsonNode arguments)
	{
		List<String> words = new ArrayList<>();
		for (JsonNode argument : arguments)
			words.add(argument.asString(""));
		if (words.size() == 3 && (words.get(1).equals("-c") || words.get(1).equals("-lc")))
			return words.get(2);
		return String.join(" ", words);
	}

	/**
	 * Returns the payload of a thread's latest {@code turn_context} record.
	 *
	 * @param rollout the rollout file
	 * @return the payload, or empty if the rollout has no turn yet
	 * @throws IOException   if the file cannot be read
	 * @throws PolicyRefusal if the latest turn's record cannot be parsed
	 */
	private static Optional<JsonNode> latestTurnPayload(Path rollout) throws IOException, PolicyRefusal
	{
		String latest = "";
		String previous = "";
		boolean latestIsLastLine = false;
		try (BufferedReader reader = Files.newBufferedReader(rollout))
		{
			for (String line = reader.readLine(); line != null; line = reader.readLine())
			{
				latestIsLastLine = false;
				if (!line.contains("\"turn_context\""))
					continue;
				previous = latest;
				latest = line;
				latestIsLastLine = true;
			}
		}
		if (latest.isEmpty())
			return Optional.empty();
		JsonNode record;
		try
		{
			record = JSON.readTree(latest);
		}
		catch (JacksonException e)
		{
			// Codex may be writing the file's last line
			if (!latestIsLastLine || previous.isEmpty())
				throw notJson(rollout, e);
			try
			{
				record = JSON.readTree(previous);
			}
			catch (JacksonException e2)
			{
				throw notJson(rollout, e2);
			}
		}
		if (!record.path("type").asString("").equals("turn_context"))
			return Optional.empty();
		return Optional.of(record.path("payload"));
	}

	/**
	 * Returns the refusal of a {@code turn_context} record that is not JSON.
	 *
	 * @param rollout the rollout file
	 * @param cause   why the record cannot be parsed
	 * @return the refusal
	 */
	private static PolicyRefusal notJson(Path rollout, JacksonException cause)
	{
		return new PolicyRefusal(describe(rollout, "a turn_context record that is not JSON: " +
			cause.getOriginalMessage()), FIX);
	}

	/**
	 * Reads the sandbox of a {@code turn_context} record.
	 *
	 * @param rollout     the rollout file
	 * @param payload     the record's payload
	 * @param environment the environment of the session's Codex process
	 * @param slashTmp    the folder that Codex's {@code slash_tmp} special path names, or {@code null} if the machine
	 *                    has none
	 * @param differences the facts to read the session by, which collects the differences from them
	 * @return the sandbox
	 * @throws PolicyRefusal if the record names an external sandbox, or holds a permission profile type or file system
	 *                       type that the reader does not know; or, where the release is scanned or unknown, holds
	 *                       another value that the reader does not know
	 */
	private static TurnSandbox sandbox(Path rollout, JsonNode payload, Map<String, String> environment,
		Path slashTmp, VersionDifferences differences) throws PolicyRefusal
	{
		JsonNode profile = payload.path("permission_profile");
		String type = profile.path("type").asString("");
		if (type.equals("disabled"))
			return new TurnSandbox(CodexSandbox.UNSANDBOXED, true);
		if (type.equals("external"))
		{
			throw new PolicyRefusal("Codex records that an external sandbox runs this session's commands, whose " +
				"policy CAT cannot read", "Start Codex with its own sandbox, then start a new Codex session");
		}
		if (!type.equals("managed"))
			throw differences.refusal(describe(rollout, "the permission_profile type \"" + type + "\""), FIX);
		String network = profile.path("network").asString("");
		boolean networkKnown = CodexAssumptions.ROLLOUT_NETWORK_STATES.contains(network);
		if (!networkKnown)
			refuseOrNote(rollout, "the network state \"" + network + "\"", differences);
		// A network state that the reader does not know leaves the network to the session's other sources
		HostAccess hosts = HostAccess.ALL;
		if (network.equals("restricted"))
			hosts = HostAccess.NONE;
		ProfileEntries entries = new ProfileEntries();
		List<Path> workspaceRoots = new ArrayList<>();
		JsonNode rootList = payload.path("workspace_roots");
		if (!rootList.isArray() && !differences.selection().keepsRefusals())
		{
			refuseOrNote(rollout, "a turn without a workspace_roots list", differences);
			entries.addUnreadableWorkspaceRoot();
		}
		for (JsonNode root : rootList)
		{
			absolutePath(rollout, root.asString(""), differences).
				ifPresentOrElse(workspaceRoots::add, entries::addUnreadableWorkspaceRoot);
		}

		JsonNode fileSystem = profile.path("file_system");
		String fileSystemType = fileSystem.path("type").asString("");
		switch (fileSystemType)
		{
			case "unrestricted" ->
			{
				for (Path root : FileSystems.getDefault().getRootDirectories())
					entries.add(root, Access.WRITE);
			}
			case "restricted" ->
			{
				for (JsonNode entry : fileSystem.path("entries"))
					addEntry(rollout, entry, workspaceRoots, environment, slashTmp, differences, entries);
			}
			default -> throw differences.refusal(describe(rollout, "the file_system type \"" + fileSystemType + "\""),
				FIX);
		}
		CodexSandbox recorded = entries.toSandbox(hosts, hosts.equals(HostAccess.ALL));
		return new TurnSandbox(recorded, networkKnown);
	}

	/**
	 * Adds the entries of one {@code permission_profile} entry.
	 *
	 * @param rollout        the rollout file
	 * @param entry          the entry
	 * @param workspaceRoots the turn's workspace roots
	 * @param environment    the environment of the session's Codex process
	 * @param slashTmp       the folder that Codex's {@code slash_tmp} special path names, or {@code null} if the
	 *                       machine has none
	 * @param differences    the facts to read the session by, which collects the differences from them
	 * @param entries        the entries to add to
	 * @throws PolicyRefusal if the entry holds a value that the reader does not know, where the release is scanned or
	 *                       unknown
	 */
	private static void addEntry(Path rollout, JsonNode entry, List<Path> workspaceRoots,
		Map<String, String> environment, Path slashTmp, VersionDifferences differences, ProfileEntries entries)
		throws PolicyRefusal
	{
		String accessName = entry.path("access").asString("");
		Access access = null;
		if (CodexAssumptions.ROLLOUT_ACCESS_MODES.contains(accessName))
			access = Access.ofName(accessName);
		if (access == null)
		{
			refuseOrNote(rollout, "the access \"" + accessName + "\"", differences);
			access = Access.DENY;
			// The access that CAT does not know could let the commands write
			entries.addUncertainty(WriteUncertainty.MAY_WRITE_MORE);
		}
		boolean skipMissing = entry.path("missing_path_behavior").asString("").equals("skip");
		JsonNode path = entry.path("path");
		String pathType = path.path("type").asString("");
		if (!CodexAssumptions.ROLLOUT_PATH_TYPES.contains(pathType))
		{
			refuseOrNote(rollout, "the path type \"" + pathType + "\"", differences);
			entries.addUnreadablePath(access);
			return;
		}
		List<Path> targets = new ArrayList<>();
		switch (pathType)
		{
			case "path" ->
			{
				Optional<Path> target = absolutePath(rollout, path.path("path").asString(""), differences);
				if (target.isPresent())
					targets.add(target.get());
				else
					entries.addUnreadablePath(access);
			}
			case "glob_pattern" ->
			{
				if (access != Access.DENY)
					return;
				String pattern = path.path("pattern").asString("");
				targets.addAll(deniedGlobMatches(rollout, pattern, workspaceRoots, differences, entries));
			}
			default ->
			{
				JsonNode value = path.path("value");
				if (!recordSpecialPath(rollout, value, access, differences, entries))
					return;
				targets.addAll(specialPaths(rollout, value, workspaceRoots, environment, slashTmp, differences));
			}
		}
		for (Path target : targets)
		{
			if (skipMissing && access == Access.WRITE && !Files.exists(target))
				continue;
			entries.add(target, access);
		}
	}

	/**
	 * Returns the existing paths that a turn's deny glob pattern matches.
	 *
	 * @param rollout        the rollout file
	 * @param pattern        the pattern, which may start with the project roots' prefix
	 * @param workspaceRoots the turn's workspace roots
	 * @param differences    the facts to read the session by, which collects the differences from them
	 * @param entries        the turn's entries, which record a pattern that the reader cannot read
	 * @return the paths
	 * @throws PolicyRefusal if a folder cannot be listed; or if the pattern is not absolute, where the release is
	 *                       scanned or unknown
	 */
	private static List<Path> deniedGlobMatches(Path rollout, String pattern, List<Path> workspaceRoots,
		VersionDifferences differences, ProfileEntries entries) throws PolicyRefusal
	{
		if (pattern.startsWith(CodexAssumptions.PROJECT_ROOTS_GLOB_PREFIX))
			entries.addWorkspaceRootEntry(Access.DENY);
		List<Path> matches = new ArrayList<>();
		for (String expanded : projectRootPatterns(pattern, workspaceRoots))
		{
			if (!expanded.startsWith("/"))
				entries.addUnreadablePath(Access.DENY);
			matches.addAll(globMatches(rollout, expanded, differences));
		}
		return matches;
	}

	/**
	 * Records what a special path entry leaves the reader unable to read: a kind that it does not know, a
	 * {@code project_roots} subpath that is not text, or a workspace root.
	 *
	 * @param rollout     the rollout file
	 * @param value       the special path's {@code value}
	 * @param access      the access of the entry
	 * @param differences the facts to read the session by, which collects the differences from them
	 * @param entries     the turn's entries, which record what the reader cannot read
	 * @return {@code false} if the subpath is not text, so that the entry names no path that the reader can apply
	 * @throws PolicyRefusal if the subpath is not text, where the release is scanned or unknown
	 */
	private static boolean recordSpecialPath(Path rollout, JsonNode value, Access access,
		VersionDifferences differences, ProfileEntries entries) throws PolicyRefusal
	{
		String kind = value.path("kind").asString("");
		if (!CodexAssumptions.ROLLOUT_SPECIAL_KINDS.contains(kind))
			entries.addUnreadablePath(access);
		if (!kind.equals("project_roots"))
			return true;
		JsonNode subpath = value.path("subpath");
		if (!subpath.isMissingNode() && !subpath.isNull() && !subpath.isString())
		{
			refuseOrNote(rollout, "a subpath that is not text", differences);
			entries.addUnreadablePath(access);
			return false;
		}
		entries.addWorkspaceRootEntry(access);
		return true;
	}

	/**
	 * Returns the paths of a special path.
	 *
	 * @param rollout        the rollout file
	 * @param value          the special path's {@code value}
	 * @param workspaceRoots the turn's workspace roots
	 * @param environment    the environment of the session's Codex process
	 * @param slashTmp       the folder that the {@code slash_tmp} kind names, or {@code null} if the machine has none
	 * @param differences    the facts to read the session by, which collects the differences from them
	 * @return the paths, or none for a kind that the reader does not know
	 * @throws PolicyRefusal if the special path's kind is unknown, where the release is scanned or unknown
	 */
	private static List<Path> specialPaths(Path rollout, JsonNode value, List<Path> workspaceRoots,
		Map<String, String> environment, Path slashTmp, VersionDifferences differences) throws PolicyRefusal
	{
		String kind = value.path("kind").asString("");
		if (!CodexAssumptions.ROLLOUT_SPECIAL_KINDS.contains(kind))
		{
			refuseOrNote(rollout, "the special path kind \"" + kind + "\"", differences);
			return List.of();
		}
		List<Path> paths = new ArrayList<>();
		switch (kind)
		{
			case "root" -> FileSystems.getDefault().getRootDirectories().forEach(paths::add);
			case "project_roots" ->
			{
				String subpath = value.path("subpath").asString(".");
				for (Path root : workspaceRoots)
					paths.add(root.resolve(subpath).normalize());
			}
			case "tmpdir" ->
			{
				String tmpdir = environment.getOrDefault("TMPDIR", "");
				if (!tmpdir.isBlank() && Path.of(tmpdir).isAbsolute())
					paths.add(Path.of(tmpdir).normalize());
			}
			case "slash_tmp" ->
			{
				if (slashTmp != null)
					paths.add(slashTmp);
			}
			default ->
			{
				// minimal: leaving it out is narrower
			}
		}
		return paths;
	}

	/**
	 * Expands a glob pattern that starts with the project roots' prefix into one pattern for each workspace root.
	 *
	 * @param pattern        the pattern
	 * @param workspaceRoots the turn's workspace roots
	 * @return the patterns
	 */
	private static List<String> projectRootPatterns(String pattern, List<Path> workspaceRoots)
	{
		String prefix = CodexAssumptions.PROJECT_ROOTS_GLOB_PREFIX;
		if (!pattern.startsWith(prefix))
			return List.of(pattern);
		String rest = pattern.substring(prefix.length()).replaceAll("^/+", "");
		List<String> patterns = new ArrayList<>();
		for (Path root : workspaceRoots)
			patterns.add(root.toString().replaceAll("/+$", "") + "/" + rest);
		return patterns;
	}

	/**
	 * Returns the existing paths that a deny glob matches.
	 *
	 * @param rollout     the rollout file
	 * @param pattern     the pattern
	 * @param differences the facts to read the session by, which collects the differences from them
	 * @return the paths, or none for a pattern that is not absolute
	 * @throws PolicyRefusal if a folder cannot be listed; or if the pattern is not absolute, where the release is
	 *                       scanned or unknown
	 */
	private static List<Path> globMatches(Path rollout, String pattern, VersionDifferences differences)
		throws PolicyRefusal
	{
		if (!pattern.startsWith("/"))
		{
			refuseOrNote(rollout, "the relative glob pattern \"" + pattern + "\"", differences);
			return List.of();
		}
		try
		{
			return GlobDenials.expand(pattern, Integer.MAX_VALUE);
		}
		catch (IOException e)
		{
			throw new PolicyRefusal("CAT cannot list the paths that the Codex deny pattern \"" + pattern + "\" " +
				"matches: " + e.getMessage(), "Make the folders of the pattern readable, then start a new Codex " +
				"session");
		}
	}

	/**
	 * Parses an absolute path of a rollout.
	 *
	 * @param rollout     the rollout file
	 * @param text        the path
	 * @param differences the facts to read the session by, which collects the differences from them
	 * @return the path, or empty if the text is not an absolute path
	 * @throws PolicyRefusal if the text is not an absolute path, where the release is scanned or unknown
	 */
	private static Optional<Path> absolutePath(Path rollout, String text, VersionDifferences differences)
		throws PolicyRefusal
	{
		try
		{
			Path path = Path.of(text);
			if (path.isAbsolute())
				return Optional.of(path.normalize());
		}
		catch (InvalidPathException _)
		{
			// Refused or noted below
		}
		refuseOrNote(rollout, "the path \"" + text + "\", which is not absolute", differences);
		return Optional.empty();
	}

	/**
	 * Refuses or notes a rollout value that the reader does not know.
	 *
	 * @param rollout     the rollout file
	 * @param value       a description of the value
	 * @param differences the facts to read the session by, which collects the differences from them
	 * @throws PolicyRefusal if the release is scanned or unknown
	 */
	private static void refuseOrNote(Path rollout, String value, VersionDifferences differences) throws PolicyRefusal
	{
		differences.refuseOrNote(describe(rollout, value), FIX);
	}

	/**
	 * Returns what a refusal or notice says about a rollout value that the reader does not know.
	 *
	 * @param rollout the rollout file
	 * @param value   a description of the value
	 * @return the description
	 */
	private static String describe(Path rollout, String value)
	{
		return "Codex's record of the session's sandbox in " + rollout + " holds " + value + ", which CAT does not " +
			"know";
	}
}
