package com.holdmyspot.cat.claude.installer;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.claude.installer.ClaudeReleaseFacts.SandboxBehavior;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Takes a settings document as a release of Claude Code takes it, for the settings that decide where the sandbox lets
 * commands write.
 * <p>
 * Claude Code checks a settings document against its schema when it loads the document, and what it does with a value
 * of the wrong type depends on where the document comes from:
 * <ul>
 *   <li>A user, project, local or command line document that holds a rejected value is out of effect as a whole: none
 *   of its settings count, not the sandbox that it enables and not its grants or denials. The exception is a list of
 *   permission rules, from which Claude Code removes the elements that are not strings and keeps the rest. It also
 *   removes the rules that it cannot parse, which CAT keeps, so that it overestimates.</li>
 *   <li>A managed document stays in effect. A Boolean setting that Claude Code can restrict reads the strings
 *   {@code "true"} and {@code "false"} as those Booleans and any other value as its restrictive value:
 *   {@code sandbox.enabled}, {@code allowManagedPermissionRulesOnly} and
 *   {@code sandbox.network.allowManagedDomainsOnly} become {@code true}, and {@code sandbox.filesystem.disabled} and
 *   {@code sandbox.allowUnsandboxedCommands} become {@code false}. A {@code sandbox.network} that is not an object
 *   holds its restrictive value in its place, and so do a {@code sandbox} and a {@code sandbox.filesystem} of a
 *   release that keeps their locks
 *   ({@link SandboxBehavior#NON_OBJECT_SANDBOX_KEEPS_LOCKS}), apart from {@code sandbox.enabled}, which stays unset.
 *   Another setting that is not an object is dropped, and one that is not a list of strings is dropped too, or loses
 *   the elements that are not strings if some are. A {@code sandbox.filesystem.denyWrite} or {@code denyRead} that
 *   Claude Code could not read in full, and a {@code permissions.deny} or {@code ask} that it could not read at all,
 *   withhold the grants of their block: {@code allowWrite} and {@code allowRead}, or {@code allow} and
 *   {@code additionalDirectories}.</li>
 * </ul>
 * A null value is an absent setting.
 */
final class ClaudeSettingsDocument
{
	/**
	 * What Claude Code could read of a list of strings.
	 */
	private enum Reading
	{
		/**
		 * The list is absent or every element is a string.
		 */
		COMPLETE,
		/**
		 * Some elements were not strings and were dropped, and some were kept.
		 */
		TRIMMED,
		/**
		 * The setting was dropped.
		 */
		UNREADABLE
	}

	/**
	 * Prevents instantiation.
	 */
	private ClaudeSettingsDocument()
	{
	}

	/**
	 * Takes a settings document as Claude Code does.
	 *
	 * @param document  the document, which is not changed
	 * @param managed   {@code true} if the document is a managed one
	 * @param behaviors how the sandbox of the session's release treats a session
	 * @return the settings that Claude Code uses, or empty if Claude Code takes the whole document out of effect
	 * @throws NullPointerException     if {@code document} or {@code behaviors} are null
	 * @throws IllegalArgumentException if {@code document} is not a JSON object
	 */
	static Optional<ObjectNode> accept(JsonNode document, boolean managed, List<SandboxBehavior> behaviors)
	{
		requireThat(document, "document").isNotNull();
		requireThat(document.isObject(), "document.isObject()").isTrue();
		requireThat(behaviors, "behaviors").isNotNull();
		ObjectNode copy = ((ObjectNode) document).deepCopy();
		if (managed)
		{
			readManaged(copy, behaviors);
			return Optional.of(copy);
		}
		if (findRejectedSetting(copy).isEmpty())
			return Optional.of(copy);
		return Optional.empty();
	}

	/**
	 * Indicates whether Claude Code puts a restrictive value in place of a value of a managed document that it cannot
	 * read. When it does, the document's settings may be only such values, because CAT does not check the type of every
	 * setting.
	 *
	 * @param document  the managed document, which is not changed
	 * @param behaviors how the sandbox of the session's release treats a session
	 * @return {@code true} if Claude Code puts a restrictive value in place of one of its values
	 * @throws NullPointerException     if {@code document} or {@code behaviors} are null
	 * @throws IllegalArgumentException if {@code document} is not a JSON object
	 */
	static boolean substitutes(JsonNode document, List<SandboxBehavior> behaviors)
	{
		requireThat(document, "document").isNotNull();
		requireThat(document.isObject(), "document.isObject()").isTrue();
		requireThat(behaviors, "behaviors").isNotNull();
		return readManaged(((ObjectNode) document).deepCopy(), behaviors);
	}

	/**
	 * Returns a setting for which Claude Code takes a document of a scope that is not managed out of effect.
	 *
	 * @param document the document, which is not changed
	 * @return the setting's dotted name, such as {@code sandbox.filesystem.denyWrite}, or empty if Claude Code keeps
	 *         the document
	 * @throws NullPointerException     if {@code document} is null
	 * @throws IllegalArgumentException if {@code document} is not a JSON object
	 */
	static Optional<String> rejectedSetting(JsonNode document)
	{
		requireThat(document, "document").isNotNull();
		requireThat(document.isObject(), "document.isObject()").isTrue();
		return findRejectedSetting(((ObjectNode) document).deepCopy());
	}

	/**
	 * Returns the first setting of a document of a scope that is not managed that Claude Code's schema rejects, after
	 * it removes the elements of the lists of permission rules that are not strings.
	 *
	 * @param root the document, which this method changes
	 * @return the setting's dotted name, or empty if Claude Code keeps the document
	 */
	private static Optional<String> findRejectedSetting(ObjectNode root)
	{
		JsonNode permissions = root.path("permissions");
		if (permissions.isObject())
		{
			for (String key : List.of("allow", "deny"))
			{
				if (permissions.path(key).isArray())
					removeNonStrings((ArrayNode) permissions.path(key));
			}
		}
		if (!isBooleanOrAbsent(root, "allowManagedPermissionRulesOnly"))
			return Optional.of("allowManagedPermissionRulesOnly");
		if (!isObjectOrAbsent(root, "sandbox"))
			return Optional.of("sandbox");
		if (!isObjectOrAbsent(root, "permissions"))
			return Optional.of("permissions");
		JsonNode sandbox = root.path("sandbox");
		if (isPresent(sandbox))
		{
			if (!isBooleanOrAbsent(sandbox, "enabled"))
				return Optional.of("sandbox.enabled");
			if (!isBooleanOrAbsent(sandbox, "allowUnsandboxedCommands"))
				return Optional.of("sandbox.allowUnsandboxedCommands");
			if (!isObjectOrAbsent(sandbox, "network"))
				return Optional.of("sandbox.network");
			if (!isObjectOrAbsent(sandbox, "filesystem"))
				return Optional.of("sandbox.filesystem");
			JsonNode network = sandbox.path("network");
			if (isPresent(network) && !isBooleanOrAbsent(network, "allowManagedDomainsOnly"))
				return Optional.of("sandbox.network.allowManagedDomainsOnly");
			JsonNode filesystem = sandbox.path("filesystem");
			if (isPresent(filesystem))
			{
				if (!isBooleanOrAbsent(filesystem, "disabled"))
					return Optional.of("sandbox.filesystem.disabled");
				if (!isStringListOrAbsent(filesystem, "allowWrite"))
					return Optional.of("sandbox.filesystem.allowWrite");
				if (!isStringListOrAbsent(filesystem, "denyWrite"))
					return Optional.of("sandbox.filesystem.denyWrite");
			}
		}
		if (!isPresent(permissions))
			return Optional.empty();
		for (String key : List.of("additionalDirectories", "allow", "deny"))
		{
			if (!isStringListOrAbsent(permissions, key))
				return Optional.of("permissions." + key);
		}
		return Optional.empty();
	}

	/**
	 * Reads a managed document the way Claude Code does, which keeps the document in effect.
	 *
	 * @param root      the document, which this method changes
	 * @param behaviors how the sandbox of the session's release treats a session
	 * @return {@code true} if Claude Code puts a restrictive value in place of a value that it cannot read
	 */
	private static boolean readManaged(ObjectNode root, List<SandboxBehavior> behaviors)
	{
		boolean substituted = restrictBoolean(root, "allowManagedPermissionRulesOnly", true);
		JsonNode sandbox = root.path("sandbox");
		if (isPresent(sandbox))
		{
			if (sandbox instanceof ObjectNode object)
				substituted |= readManagedSandbox(object, behaviors);
			else if (behaviors.contains(SandboxBehavior.NON_OBJECT_SANDBOX_KEEPS_LOCKS))
			{
				// The locks of the sandbox take their restrictive values, apart from sandbox.enabled
				ObjectNode locks = root.putObject("sandbox");
				locks.put("allowUnsandboxedCommands", false);
				locks.putObject("network").put("allowManagedDomainsOnly", true);
				locks.putObject("filesystem").put("disabled", false);
				substituted = true;
			}
			else
				root.remove("sandbox");
		}
		JsonNode permissions = root.path("permissions");
		if (isPresent(permissions))
		{
			if (permissions instanceof ObjectNode object)
				readManagedPermissions(object);
			else
			{
				// The permission locks that take their restrictive values do not decide where commands write
				root.remove("permissions");
				substituted = true;
			}
		}
		return substituted;
	}

	/**
	 * Reads the {@code sandbox} setting of a managed document.
	 *
	 * @param sandbox   the setting, which this method changes
	 * @param behaviors how the sandbox of the session's release treats a session
	 * @return {@code true} if Claude Code puts a restrictive value in place of a value that it cannot read
	 */
	private static boolean readManagedSandbox(ObjectNode sandbox, List<SandboxBehavior> behaviors)
	{
		boolean substituted = restrictBoolean(sandbox, "enabled", true);
		substituted |= restrictBoolean(sandbox, "allowUnsandboxedCommands", false);
		JsonNode network = sandbox.path("network");
		if (isPresent(network))
		{
			if (network instanceof ObjectNode object)
				substituted |= restrictBoolean(object, "allowManagedDomainsOnly", true);
			else
			{
				sandbox.putObject("network").put("allowManagedDomainsOnly", true);
				substituted = true;
			}
		}
		JsonNode filesystem = sandbox.path("filesystem");
		if (!isPresent(filesystem))
			return substituted;
		if (!(filesystem instanceof ObjectNode object))
		{
			if (!behaviors.contains(SandboxBehavior.NON_OBJECT_SANDBOX_KEEPS_LOCKS))
			{
				sandbox.remove("filesystem");
				return substituted;
			}
			sandbox.putObject("filesystem").put("disabled", false);
			return true;
		}
		substituted |= restrictBoolean(object, "disabled", false);
		readList(object, "allowWrite");
		readList(object, "allowRead");
		boolean readable = readList(object, "denyWrite") == Reading.COMPLETE;
		if (readList(object, "denyRead") != Reading.COMPLETE)
			readable = false;
		if (!readable)
		{
			object.remove("allowWrite");
			object.remove("allowRead");
		}
		return substituted;
	}

	/**
	 * Reads the {@code permissions} setting of a managed document.
	 *
	 * @param permissions the setting, which this method changes
	 */
	private static void readManagedPermissions(ObjectNode permissions)
	{
		if (permissions.path("allow").isArray())
			removeNonStrings((ArrayNode) permissions.path("allow"));
		else
			readList(permissions, "allow");
		readList(permissions, "additionalDirectories");
		boolean readable = readList(permissions, "deny") != Reading.UNREADABLE;
		if (readList(permissions, "ask") == Reading.UNREADABLE)
			readable = false;
		if (!readable)
		{
			permissions.remove("allow");
			permissions.remove("additionalDirectories");
		}
	}

	/**
	 * Reads a list of strings the way Claude Code reads one in a managed document: a value that is not a list, or a
	 * list with no string, is dropped, and a list with some strings keeps them.
	 *
	 * @param parent the setting that holds the list, which this method changes
	 * @param key    the list's key
	 * @return what Claude Code could read
	 */
	private static Reading readList(ObjectNode parent, String key)
	{
		JsonNode value = parent.path(key);
		if (!isPresent(value))
			return Reading.COMPLETE;
		if (!(value instanceof ArrayNode array))
		{
			parent.remove(key);
			return Reading.UNREADABLE;
		}
		List<String> strings = new ArrayList<>();
		for (JsonNode element : array.values())
		{
			if (element.isString())
				strings.add(element.stringValue());
		}
		if (strings.size() == array.size())
			return Reading.COMPLETE;
		if (strings.isEmpty())
		{
			parent.remove(key);
			return Reading.UNREADABLE;
		}
		ArrayNode kept = parent.putArray(key);
		for (String string : strings)
			kept.add(string);
		return Reading.TRIMMED;
	}

	/**
	 * Reads a Boolean setting of a managed document: the strings {@code "true"} and {@code "false"} are those Booleans,
	 * and another value that is not a Boolean is the setting's restrictive value.
	 *
	 * @param parent      the setting that holds the Boolean, which this method changes
	 * @param key         the Boolean's key
	 * @param restrictive the value that Claude Code uses in place of one that it cannot read
	 * @return {@code true} if Claude Code puts the restrictive value in place of the setting's value
	 */
	private static boolean restrictBoolean(ObjectNode parent, String key, boolean restrictive)
	{
		JsonNode value = parent.path(key);
		if (!isPresent(value) || value.isBoolean())
			return false;
		if (value.isString() && (value.stringValue().equals("true") || value.stringValue().equals("false")))
		{
			parent.put(key, Boolean.parseBoolean(value.stringValue()));
			return false;
		}
		parent.put(key, restrictive);
		return true;
	}

	/**
	 * Removes the elements of a list that are not strings.
	 *
	 * @param list the list, which this method changes
	 */
	private static void removeNonStrings(ArrayNode list)
	{
		for (int i = list.size() - 1; i >= 0; --i)
		{
			if (!list.get(i).isString())
				list.remove(i);
		}
	}

	/**
	 * Indicates whether a setting is present, which a missing node and a null value are not.
	 *
	 * @param node the setting's value
	 * @return {@code true} if it is present
	 */
	private static boolean isPresent(JsonNode node)
	{
		return !node.isMissingNode() && !node.isNull();
	}

	/**
	 * Indicates whether a setting is absent or an object.
	 *
	 * @param parent the object that holds the setting
	 * @param key    the setting's key
	 * @return {@code true} if it is
	 */
	private static boolean isObjectOrAbsent(JsonNode parent, String key)
	{
		JsonNode value = parent.path(key);
		return !isPresent(value) || value.isObject();
	}

	/**
	 * Indicates whether a setting is absent or a Boolean.
	 *
	 * @param parent the object that holds the setting
	 * @param key    the setting's key
	 * @return {@code true} if it is
	 */
	private static boolean isBooleanOrAbsent(JsonNode parent, String key)
	{
		JsonNode value = parent.path(key);
		return !isPresent(value) || value.isBoolean();
	}

	/**
	 * Indicates whether a setting is absent or a list of strings.
	 *
	 * @param parent the object that holds the setting
	 * @param key    the setting's key
	 * @return {@code true} if it is
	 */
	private static boolean isStringListOrAbsent(JsonNode parent, String key)
	{
		JsonNode value = parent.path(key);
		if (!isPresent(value))
			return true;
		if (!value.isArray())
			return false;
		for (JsonNode element : value.values())
		{
			if (!element.isString())
				return false;
		}
		return true;
	}
}
