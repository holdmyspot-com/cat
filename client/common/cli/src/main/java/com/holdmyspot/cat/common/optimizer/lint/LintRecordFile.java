package com.holdmyspot.cat.common.optimizer.lint;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.contract.ScenarioFormatException;
import com.holdmyspot.cat.common.optimizer.contract.WorkspaceLimitException;
import com.holdmyspot.cat.common.optimizer.contract.WorkspaceReadBudget;
import com.holdmyspot.cat.common.optimizer.inventory.Sha256;
import com.holdmyspot.cat.common.secrets.WorkspaceReadBudgetSecrets;

import java.io.IOException;
import java.io.Writer;
import java.nio.file.Path;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

import tools.jackson.core.JacksonException;
import tools.jackson.core.JsonGenerator;
import tools.jackson.core.StreamWriteFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Reads and writes a prompt test's {@code lint.json}, which delivery writes beside its scenario:
 * <pre>{@code
 * {
 *   "format_version": 1,
 *   "components": {"rubric": "5f...", "scenario": "a1...", "workspace": "09..."}
 * }
 * }</pre>
 * CAT owns the file: the contract author never writes it. Unknown fields are refused.
 */
public final class LintRecordFile
{
	/**
	 * The file's name in a prompt test directory.
	 */
	public static final String NAME = "lint.json";
	/**
	 * The format version that this class reads and writes.
	 */
	public static final int FORMAT_VERSION = 1;
	/**
	 * What to do about a refused file, which CAT wrote when it delivered the prompt test.
	 */
	private static final String CORRECTION = "CAT writes this file when it delivers a prompt test that passed lint. " +
		"Remove it, and CAT lints the test again.";
	private static final String FORMAT_VERSION_FIELD = "format_version";
	private static final String COMPONENTS = "components";

	/**
	 * Prevents instantiation.
	 */
	private LintRecordFile()
	{
	}

	/**
	 * Writes the file.
	 *
	 * @param json   the JSON mapper
	 * @param record the lint record
	 * @param out    the writer that receives the file's content
	 * @throws NullPointerException if any of the arguments are null
	 * @throws IOException          if {@code out} fails
	 */
	public static void write(JsonMapper json, LintRecord record, Writer out) throws IOException
	{
		requireThat(json, "json").isNotNull();
		requireThat(record, "record").isNotNull();
		requireThat(out, "out").isNotNull();
		try (JsonGenerator generator = json.writerWithDefaultPrettyPrinter().
			without(StreamWriteFeature.AUTO_CLOSE_TARGET).createGenerator(out))
		{
			generator.writeStartObject();
			generator.writeNumberProperty(FORMAT_VERSION_FIELD, FORMAT_VERSION);
			generator.writeObjectPropertyStart(COMPONENTS);
			for (Map.Entry<String, Sha256> component : record.components().entrySet())
				generator.writeStringProperty(component.getKey(), component.getValue().hex());
			generator.writeEndObject();
			generator.writeEndObject();
		}
		out.write('\n');
	}

	/**
	 * Reads the file, refusing content that does not follow the format.
	 *
	 * @param json     the JSON mapper
	 * @param content  the file's content
	 * @param location the file's name in a problem
	 * @return the lint record
	 * @throws NullPointerException    if any of the arguments are null
	 * @throws ScenarioFormatException if the content is not one object of {@link #FORMAT_VERSION} with exactly the
	 *                                 file's fields, or a component is not a SHA-256 digest, or there is no component
	 */
	public static LintRecord read(JsonMapper json, byte[] content, String location) throws ScenarioFormatException
	{
		requireThat(json, "json").isNotNull();
		requireThat(content, "content").isNotNull();
		requireThat(location, "location").isNotNull();
		JsonNode root;
		try
		{
			root = json.readerFor(JsonNode.class).with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS,
				DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY).readValue(content);
		}
		catch (JacksonException e)
		{
			throw problem(location, "the file is not valid JSON: " + e.getOriginalMessage());
		}
		if (root == null || !root.isObject())
			throw problem(location, "the file must hold one JSON object");
		for (String name : root.propertyNames())
		{
			if (!name.equals(FORMAT_VERSION_FIELD) && !name.equals(COMPONENTS))
			{
				throw problem(location, "the field '" + name + "' is unknown. Fields: " + FORMAT_VERSION_FIELD + ", " +
					COMPONENTS);
			}
		}
		JsonNode version = root.get(FORMAT_VERSION_FIELD);
		if (version == null || !version.isInt() || version.intValue() != FORMAT_VERSION)
		{
			throw problem(location, FORMAT_VERSION_FIELD + " must be " + FORMAT_VERSION + ", but it is " +
				Objects.toString(version, "missing"));
		}
		JsonNode components = root.get(COMPONENTS);
		if (components == null || !components.isObject() || components.isEmpty())
			throw problem(location, COMPONENTS + " must be an object with a digest for each component");
		Map<String, Sha256> digests = new TreeMap<>();
		for (Map.Entry<String, JsonNode> component : components.properties())
		{
			JsonNode digest = component.getValue();
			if (!digest.isString())
			{
				throw problem(location, "the component '" + component.getKey() + "' must be a string, but it is " +
					digest);
			}
			Sha256 value;
			try
			{
				value = new Sha256(digest.stringValue());
			}
			catch (IllegalArgumentException _)
			{
				throw problem(location, "the component '" + component.getKey() +
					"' must be 64 lowercase hexadecimal digits, but it is " + digest);
			}
			String name = LintComponents.currentName(component.getKey());
			Sha256 other = digests.put(name, value);
			if (other != null && !other.equals(value))
			{
				throw problem(location, "the components '" + component.getKey() + "' and '" + name +
					"' hold different digests. Remove '" + component.getKey() + "', which an earlier version wrote.");
			}
		}
		return new LintRecord(digests);
	}

	/**
	 * Compares the file with the components of the prompt test as it is now.
	 *
	 * @param json     the JSON mapper
	 * @param content  the file's content
	 * @param location the file's name in a problem
	 * @param current  the components of the test as it is now
	 * @return {@link LintMatch.Unreadable} if the file does not read or has another format version, otherwise the
	 *         result of {@link LintRecord#compare}
	 * @throws NullPointerException if any of the arguments are null
	 */
	public static LintMatch match(JsonMapper json, byte[] content, String location, LintRecord current)
	{
		requireThat(current, "current").isNotNull();
		try
		{
			return read(json, content, location).compare(current);
		}
		catch (ScenarioFormatException e)
		{
			return new LintMatch.Unreadable(e.getMessage());
		}
	}

	/**
	 * Compares a file with the components of the prompt test as it is now.
	 *
	 * @param json    the JSON mapper
	 * @param file    the file, which problems name
	 * @param current the components of the test as it is now
	 * @param budget  the budget that limits the file's bytes
	 * @return the result of {@link #match(JsonMapper, byte[], String, LintRecord)} for the file's content
	 * @throws NullPointerException    if any of the arguments are null
	 * @throws IOException             if the file cannot be read
	 * @throws WorkspaceLimitException if the file holds more bytes than the budget's limit
	 */
	public static LintMatch match(JsonMapper json, Path file, LintRecord current, WorkspaceReadBudget budget)
		throws IOException, WorkspaceLimitException
	{
		requireThat(file, "file").isNotNull();
		requireThat(budget, "budget").isNotNull();
		byte[] content = WorkspaceReadBudgetSecrets.getWorkspaceReadBudgetAccess().readFileWithinLimit(budget, file,
			file.toString());
		return match(json, content, file.toString(), current);
	}

	/**
	 * Returns the refusal of a file.
	 *
	 * @param location the file's name
	 * @param problem  what is wrong, phrased as a clause
	 * @return the exception
	 */
	private static ScenarioFormatException problem(String location, String problem)
	{
		return new ScenarioFormatException(location + ": " + problem + ". " + CORRECTION);
	}
}
