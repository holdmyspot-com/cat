package com.holdmyspot.cat.common.runner.policy;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * The file that a request server gives a child's runner with {@link #OPTION}: the child's {@link ChildPolicy}, which
 * the runner renders into the child harness's sandbox settings and which bounds every session that the child requests
 * in turn. The server writes it and the runner reads it. It is a JSON object whose {@code format_version} is
 * {@value #VERSION}, whose {@code sandboxed} is a boolean that says whether the parent, and so the child, has a
 * sandbox, whose {@code write_roots}, {@code write_denials}, {@code read_denials}, {@code parent_read_denials},
 * {@code read_reallowances} and {@code parent_read_reallowances} are arrays of absolute paths, whose {@code hosts} is
 * an array of host names in ascending order, whose {@code allow_local_binding} is a boolean, and whose
 * {@code sandbox_selection} is an object of string values, the parent's settings that select its harness's sandbox
 * implementation. {@code parent_read_denials} lists the part of {@code read_denials} that the parent's own policy
 * sets, as {@link ChildPolicy#parentReadDenials()} says, and {@code parent_read_reallowances} lists the parent's own
 * re-allowances, as {@link ChildPolicy#parentReadReallowances()} says. {@code parent_writes} is an array of objects,
 * one for each {@link ParentWrites} of {@link ChildPolicy#parentWrites()}, whose {@code write_roots},
 * {@code write_denials} and {@code protected_sources} are arrays of absolute paths, and whose
 * {@code write_uncertainties} is an array of {@link WriteUncertainty} names in lower case.
 * {@code confining_session_folders} is an array of the absolute session folders that confine the child's reads, as
 * {@link ChildPolicy#confiningSessionFolders()} says, empty if none does. Neither the document nor one of the objects
 * of {@code parent_writes} has another field.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 */
public final class PolicyBoundFile
{
	/**
	 * The runner option that names the file.
	 */
	public static final String OPTION = "--policy-bound";
	/**
	 * The file's name in a request's directory.
	 */
	public static final String FILE_NAME = "policy-bound.json";
	/**
	 * The version of the file's format.
	 */
	public static final int VERSION = 5;
	/**
	 * The size of the largest file that is read.
	 */
	public static final int MAXIMUM_BYTES = 1_048_576;
	private static final Set<String> FIELDS = Set.of("format_version", "sandboxed", "write_roots",
		"write_denials", "read_denials", "parent_read_denials", "read_reallowances", "parent_read_reallowances", "hosts",
		"allow_local_binding", "sandbox_selection", "parent_writes", "confining_session_folders");
	private static final Set<String> PARENT_WRITES_FIELDS = Set.of("write_roots", "write_denials",
		"protected_sources", "write_uncertainties");

	/**
	 * Prevents construction.
	 */
	private PolicyBoundFile()
	{
	}

	/**
	 * Reads a child's policy.
	 *
	 * @param json   the document mapper
	 * @param source the file
	 * @param sha256 the SHA-256 digest of the bytes that the runner's starter wrote, as
	 *               {@link RunnerInputFile#digest} returns it, or {@code null} if the launch names none
	 * @return the policy
	 * @throws NullPointerException    if {@code json} or {@code source} are null
	 * @throws SessionRefusedException if {@code sha256} is null, the file does not exist, or its digest differs from
	 *                                 {@code sha256}
	 * @throws IOException             if the file cannot be read, is larger than {@value #MAXIMUM_BYTES} bytes, or is
	 *                                 not a version {@value #VERSION} document with exactly the fields that the class
	 *                                 description gives
	 */
	public static ChildPolicy read(JsonMapper json, Path source, String sha256) throws IOException
	{
		requireThat(json, "json").isNotNull();
		requireThat(source, "source").isNotNull();
		JsonNode document;
		try
		{
			document = json.readTree(RunnerInputFile.readUtf8(source, sha256, MAXIMUM_BYTES, "policy bound"));
		}
		catch (JacksonException e)
		{
			throw new IOException("The policy bound " + source + " is not valid JSON", e);
		}
		if (!document.isObject())
			throw new IOException("The policy bound " + source + " is not a JSON object");
		requireFields(document, FIELDS, source);
		JsonNode version = document.path("format_version");
		if (!version.isInt() || version.intValue() != VERSION)
			throw new IOException("The policy bound " + source + " has an unsupported format_version: " + version);
		if (!document.path("sandboxed").isBoolean())
			throw new IOException("The policy bound " + source + " has a non-boolean sandboxed");
		if (!document.path("allow_local_binding").isBoolean())
			throw new IOException("The policy bound " + source + " has a non-boolean allow_local_binding");
		JsonNode selectionNode = document.path("sandbox_selection");
		if (!selectionNode.isObject())
			throw new IOException("The policy bound " + source + " has a sandbox_selection that is not an object");
		Map<String, String> selection = new LinkedHashMap<>();
		for (Map.Entry<String, JsonNode> setting : selectionNode.properties())
		{
			if (!setting.getValue().isString())
			{
				throw new IOException("The policy bound " + source + " has a sandbox_selection whose " +
					setting.getKey() + " is not a string");
			}
			selection.put(setting.getKey(), setting.getValue().stringValue());
		}
		try
		{
			return new ChildPolicy(document.path("sandboxed").booleanValue(), paths(document, "write_roots", source),
				paths(document, "write_denials", source), paths(document, "read_denials", source),
				paths(document, "read_reallowances", source), new LinkedHashSet<>(strings(document, "hosts", source)),
				document.path("allow_local_binding").booleanValue(), selection,
				paths(document, "parent_read_denials", source), paths(document, "parent_read_reallowances", source),
				parentWrites(document, source), paths(document, "confining_session_folders", source));
		}
		catch (IllegalArgumentException e)
		{
			throw new IOException("The policy bound " + source + " is not a valid policy: " + e.getMessage(), e);
		}
	}

	/**
	 * Checks that an object of a document has exactly some fields.
	 *
	 * @param object the object
	 * @param fields the fields
	 * @param source the document's file
	 * @throws IOException if the object has another field, or lacks one of {@code fields}
	 */
	private static void requireFields(JsonNode object, Set<String> fields, Path source) throws IOException
	{
		for (String field : object.propertyNames())
		{
			if (!fields.contains(field))
				throw new IOException("The policy bound " + source + " has an unknown field: " + field);
		}
		for (String field : fields)
		{
			if (!object.has(field))
				throw new IOException("The policy bound " + source + " lacks the field " + field);
		}
	}

	/**
	 * Reads the parent writes of a document.
	 *
	 * @param document the document
	 * @param source   the document's file
	 * @return the parent writes, in order
	 * @throws IOException              if {@code parent_writes} is not an array of objects with exactly the fields that
	 *                                  the class description gives
	 * @throws IllegalArgumentException if a path is not absolute
	 */
	private static List<ParentWrites> parentWrites(JsonNode document, Path source) throws IOException
	{
		JsonNode array = document.path("parent_writes");
		if (!array.isArray())
			throw new IOException("The policy bound " + source + " has a non-array parent_writes");
		List<ParentWrites> writes = new ArrayList<>();
		for (JsonNode element : array)
		{
			if (!element.isObject())
				throw new IOException("The policy bound " + source + " has a non-object element in parent_writes");
			requireFields(element, PARENT_WRITES_FIELDS, source);
			Set<WriteUncertainty> uncertainties = new LinkedHashSet<>();
			for (String name : strings(element, "write_uncertainties", source))
				uncertainties.add(uncertainty(name, source));
			writes.add(new ParentWrites(paths(element, "write_roots", source), paths(element, "write_denials", source),
				paths(element, "protected_sources", source), uncertainties));
		}
		return writes;
	}

	/**
	 * Parses the name that a document gives a write uncertainty.
	 *
	 * @param name   the name
	 * @param source the document's file
	 * @return the uncertainty
	 * @throws IOException if {@code name} is not the lower-case name of an uncertainty
	 */
	private static WriteUncertainty uncertainty(String name, Path source) throws IOException
	{
		for (WriteUncertainty uncertainty : WriteUncertainty.values())
		{
			if (name.equals(uncertainty.name().toLowerCase(Locale.ROOT)))
				return uncertainty;
		}
		throw new IOException("The policy bound " + source + " has an unknown write uncertainty: " + name);
	}

	/**
	 * Returns the arguments of a runner that a bounded session's runner starts for a session that the bounded session
	 * requests, with the requested session's bound: the bounded session's policy, so that the requested session's
	 * runner intersects its own needs with it and the requested session is never wider than the bounded session. The
	 * bound is written to {@value #FILE_NAME} in the requested session's directory.
	 *
	 * @param json      the document mapper
	 * @param arguments the runner's arguments
	 * @param directory the requested session's directory, which receives the bound's file
	 * @param policy    the bounded session's policy, or {@code null} if the bounded session has not started yet
	 * @return {@code arguments} followed by the options that {@link RunnerInputFile#write} returns for {@value #OPTION}
	 *         and the bound's file, or {@code arguments} unchanged if {@code policy} is null
	 * @throws NullPointerException       if {@code json}, {@code arguments} or {@code directory} is null
	 * @throws FileAlreadyExistsException if something, such as a symbolic link, exists at the bound's file
	 * @throws IOException                if the bound's file cannot be written
	 */
	public static List<String> boundArguments(JsonMapper json, List<String> arguments, Path directory,
		ChildPolicy policy) throws IOException
	{
		requireThat(json, "json").isNotNull();
		requireThat(arguments, "arguments").isNotNull();
		requireThat(directory, "directory").isNotNull();
		if (policy == null)
			return arguments;
		List<String> result = new ArrayList<>(arguments);
		result.addAll(RunnerInputFile.write(OPTION, Files.createDirectories(directory).resolve(FILE_NAME),
			document(json, policy)));
		return result;
	}

	/**
	 * Returns the arguments of a runner that a bounded session's runner starts for a session that the bounded session
	 * requests, as {@link #boundArguments(JsonMapper, List, Path, ChildPolicy)} returns them for the bound of the
	 * requested session.
	 *
	 * @param json      the document mapper
	 * @param arguments the runner's arguments
	 * @param directory the requested session's directory, which receives the bound's file
	 * @param requester the bounded session's policy, or {@code null} if the bounded session has not started yet
	 * @return {@code arguments} followed by the bound's options, or {@code arguments} unchanged if {@code requester} is
	 *         null
	 * @throws NullPointerException       if {@code json}, {@code arguments} or {@code directory} is null
	 * @throws FileAlreadyExistsException if something, such as a symbolic link, exists at the bound's file
	 * @throws IOException                if the bound's file cannot be written
	 */
	public static List<String> requestedArguments(JsonMapper json, List<String> arguments, Path directory,
		ChildPolicy requester) throws IOException
	{
		ChildPolicy bound = null;
		if (requester != null)
			bound = requester.boundForRequestedSession();
		return boundArguments(json, arguments, directory, bound);
	}

	/**
	 * Returns a child's policy as the file's text.
	 *
	 * @param json   the document mapper
	 * @param policy the child's policy
	 * @return the text
	 */
	private static String document(JsonMapper json, ChildPolicy policy)
	{
		ObjectNode document = json.createObjectNode().put("format_version", VERSION).
			put("sandboxed", policy.sandboxed());
		putPaths(document, "write_roots", policy.writeRoots());
		putPaths(document, "write_denials", policy.writeDenials());
		putPaths(document, "read_denials", policy.readDenials());
		putPaths(document, "parent_read_denials", policy.parentReadDenials());
		putPaths(document, "read_reallowances", policy.readReallowances());
		putPaths(document, "parent_read_reallowances", policy.parentReadReallowances());
		ArrayNode hosts = document.putArray("hosts");
		for (String host : new TreeSet<>(policy.hosts()))
			hosts.add(host);
		document.put("allow_local_binding", policy.allowLocalBinding());
		ObjectNode selection = document.putObject("sandbox_selection");
		for (Map.Entry<String, String> setting : new TreeMap<>(policy.sandboxSelection()).entrySet())
			selection.put(setting.getKey(), setting.getValue());
		putPaths(document, "confining_session_folders", policy.confiningSessionFolders());
		ArrayNode parentWrites = document.putArray("parent_writes");
		for (ParentWrites writes : policy.parentWrites())
		{
			ObjectNode element = parentWrites.addObject();
			putPaths(element, "write_roots", writes.writeRoots());
			putPaths(element, "write_denials", writes.writeDenials());
			putPaths(element, "protected_sources", writes.protectedSources());
			ArrayNode uncertainties = element.putArray("write_uncertainties");
			for (WriteUncertainty uncertainty : new TreeSet<>(writes.writeUncertainties()))
				uncertainties.add(uncertainty.name().toLowerCase(Locale.ROOT));
		}
		return json.writeValueAsString(document);
	}

	/**
	 * Reads an array of paths from a document.
	 *
	 * @param document the document
	 * @param field    the array's field
	 * @param source   the document's file
	 * @return the paths, in order
	 * @throws IOException if the field is not an array of text
	 */
	private static List<Path> paths(JsonNode document, String field, Path source) throws IOException
	{
		List<Path> paths = new ArrayList<>();
		for (String value : strings(document, field, source))
			paths.add(Path.of(value));
		return paths;
	}

	/**
	 * Reads an array of text from a document.
	 *
	 * @param document the document
	 * @param field    the array's field
	 * @param source   the document's file
	 * @return the text, in order
	 * @throws IOException if the field is not an array of text
	 */
	private static List<String> strings(JsonNode document, String field, Path source) throws IOException
	{
		JsonNode array = document.path(field);
		if (!array.isArray())
			throw new IOException("The policy bound " + source + " has a non-array " + field);
		List<String> values = new ArrayList<>();
		for (JsonNode element : array)
		{
			if (!element.isString())
				throw new IOException("The policy bound " + source + " has a non-text element in " + field);
			values.add(element.stringValue());
		}
		return values;
	}

	/**
	 * Adds an array of paths to a document.
	 *
	 * @param document the document
	 * @param field    the array's field
	 * @param paths    the paths, in order
	 */
	private static void putPaths(ObjectNode document, String field, List<Path> paths)
	{
		ArrayNode array = document.putArray(field);
		for (Path path : paths)
			array.add(path.toString());
	}
}
