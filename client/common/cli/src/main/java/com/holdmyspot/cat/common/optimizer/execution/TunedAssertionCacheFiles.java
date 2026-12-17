package com.holdmyspot.cat.common.optimizer.execution;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.common.optimizer.campaign.Verdict;
import com.holdmyspot.cat.common.optimizer.contract.ScenarioFormatException;
import com.holdmyspot.cat.common.optimizer.execution.story.TrialStory;
import com.holdmyspot.cat.common.optimizer.execution.story.TrialStoryReader;
import com.holdmyspot.cat.common.optimizer.report.EnumNames;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Writes and reads the files of a tuned-assertion cache, which delivery writes in {@code calibration/<assertion id>/}
 * beside the scenario:
 * <ul>
 * <li>{@value #TUNING}: the tuning identity and the assertion tuning trials;</li>
 * <li>{@code entries/<harness>--<model>--<effort>.json}: one cache entry.</li>
 * </ul>
 * CAT owns the files: the contract author never writes them. Every file holds one JSON object with
 * {@value #FORMAT_VERSION_FIELD} {@value #FORMAT_VERSION}, and unknown fields are refused.
 */
public final class TunedAssertionCacheFiles
{
	/**
	 * The name of the folder, beside the scenario, that holds a folder for each assertion's cache.
	 */
	public static final String FOLDER = "calibration";
	/**
	 * The name, in an assertion's folder, of the file that holds the tuning identity and the assertion tuning trials.
	 */
	public static final String TUNING = "tuning.json";
	/**
	 * The name, in an assertion's folder, of the folder that holds a file for each cache entry.
	 */
	public static final String ENTRIES = "entries";
	/**
	 * The format version that this class reads and writes.
	 */
	public static final int FORMAT_VERSION = 2;
	/**
	 * The format version of the files that the release before this one wrote.
	 */
	private static final int PREVIOUS_FORMAT_VERSION = 1;
	private static final String CORRECTION = "CAT writes this file when it delivers a prompt test. Remove the " +
		"assertion's calibration folder, and CAT tunes the assertion again.";
	private static final String FORMAT_VERSION_FIELD = "format_version";
	private static final String IDENTITY = "identity";
	private static final String TRIALS = "trials";
	private static final Set<String> TUNING_FIELDS = Set.of(FORMAT_VERSION_FIELD, IDENTITY, TRIALS);
	private static final Set<String> IDENTITY_FIELDS = Set.of("requirement", "requirement_digest", "evidence_scope",
		"boundary_classes", "fixture_digests", "assertion_digest");
	private static final Set<String> TRIAL_FIELDS = Set.of("id", "test_case", "trial_class", "kind", "expected_verdict",
		"intent", "responses", "story", "project_changes");
	private static final Set<String> CHANGE_FIELDS = Set.of("path", "content");
	private static final Set<String> ENTRY_FIELDS = Set.of(FORMAT_VERSION_FIELD, "harness", "model", "effort", "text",
		"altered_texts", "check", "first_round_disagreements", "agreed", "trial_ids", "last_use", "evaluator_version",
		"story_form");
	private static final String SEPARATOR = "--";

	/**
	 * Prevents instantiation.
	 */
	private TunedAssertionCacheFiles()
	{
	}

	/**
	 * Returns the files of an assertion's cache.
	 *
	 * @param json  the JSON mapper
	 * @param cache the cache
	 * @return the content of each file, by its path in the assertion's folder, with {@code /} separators
	 * @throws NullPointerException if an argument is null
	 */
	public static Map<String, byte[]> write(JsonMapper json, TunedAssertionCache cache)
	{
		requireThat(json, "json").isNotNull();
		requireThat(cache, "cache").isNotNull();
		Map<String, byte[]> files = new LinkedHashMap<>();
		ObjectNode tuning = json.createObjectNode();
		tuning.put(FORMAT_VERSION_FIELD, FORMAT_VERSION);
		TuningIdentity identity = cache.identity();
		ObjectNode identityNode = tuning.putObject(IDENTITY);
		identityNode.put("requirement", identity.requirement());
		identityNode.put("requirement_digest", identity.requirementDigest());
		identityNode.put("evidence_scope", identity.evidenceScope());
		strings(identityNode.putArray("boundary_classes"), identity.boundaryClasses());
		strings(identityNode.putArray("fixture_digests"), identity.fixtureDigests());
		identityNode.put("assertion_digest", identity.assertionDigest());
		ArrayNode trials = tuning.putArray(TRIALS);
		for (EvaluatorTrial trial : cache.trials())
			trials.add(trialNode(json, trial));
		files.put(TUNING, bytes(json, tuning));
		for (CacheEntry entry : cache.entries())
			files.put(entryPath(entry), bytes(json, entryNode(json, entry)));
		return files;
	}

	/**
	 * Returns the path, in an assertion's folder, of an entry's file.
	 *
	 * @param entry the entry
	 * @return the path, with {@code /} separators
	 * @throws NullPointerException if {@code entry} is null
	 */
	public static String entryPath(CacheEntry entry)
	{
		requireThat(entry, "entry").isNotNull();
		return ENTRIES + "/" + entry.harness() + SEPARATOR + entry.model() + SEPARATOR + entry.effort() + ".json";
	}

	/**
	 * Reads an assertion's cache, refusing content that does not follow the format.
	 *
	 * @param json        the JSON mapper
	 * @param assertionId the assertion's identifier, which names its folder
	 * @param files       the content of each file in the assertion's folder, by its path in the folder, with {@code /}
	 *                    separators
	 * @return the cache
	 * @throws NullPointerException    if an argument is null
	 * @throws ScenarioFormatException if {@value #TUNING} is missing, a file does not follow the format, or a file of the
	 *                                 {@value #ENTRIES} folder is not named for its entry
	 */
	public static TunedAssertionCache read(JsonMapper json, String assertionId, Map<String, byte[]> files)
		throws ScenarioFormatException
	{
		requireThat(json, "json").isNotNull();
		requireThat(assertionId, "assertionId").isNotBlank();
		requireThat(files, "files").isNotNull();
		String folder = FOLDER + "/" + assertionId + "/";
		byte[] tuningBytes = files.get(TUNING);
		if (tuningBytes == null)
			throw problem(folder + TUNING, "the file is missing");
		JsonNode tuning = object(json, tuningBytes, folder + TUNING, TUNING_FIELDS);
		requireVersion(tuning, folder + TUNING);
		JsonNode identityNode = tuning.get(IDENTITY);
		if (identityNode == null || !identityNode.isObject())
			throw problem(folder + TUNING, IDENTITY + " must be an object");
		fields(identityNode, IDENTITY_FIELDS, folder + TUNING);
		String location = folder + TUNING;
		TuningIdentity identity;
		try
		{
			identity = new TuningIdentity(text(identityNode, "requirement", location),
				text(identityNode, "requirement_digest", location), text(identityNode, "evidence_scope", location),
				texts(identityNode, "boundary_classes", location), texts(identityNode, "fixture_digests", location),
				text(identityNode, "assertion_digest", location));
		}
		catch (IllegalArgumentException e)
		{
			throw problem(location, e.getMessage());
		}
		JsonNode trialNodes = tuning.get(TRIALS);
		if (trialNodes == null || !trialNodes.isArray())
			throw problem(location, TRIALS + " must be an array");
		List<EvaluatorTrial> trials = new ArrayList<>();
		for (JsonNode trial : trialNodes)
			trials.add(trial(trial, location));
		List<CacheEntry> entries = new ArrayList<>();
		for (Map.Entry<String, byte[]> file : files.entrySet())
		{
			String path = file.getKey();
			if (path.equals(TUNING))
				continue;
			String name = folder + path;
			if (!path.startsWith(ENTRIES + "/") || !path.endsWith(".json"))
				throw problem(name, "the file is not one of the files that CAT writes");
			CacheEntry entry = entry(json, file.getValue(), name);
			if (!entryPath(entry).equals(path))
				throw problem(name, "the file is not named for its entry. Its name must be " + entryPath(entry));
			entries.add(entry);
		}
		try
		{
			return new TunedAssertionCache(assertionId, identity, trials, entries);
		}
		catch (IllegalArgumentException e)
		{
			throw problem(folder, e.getMessage());
		}
	}

	/**
	 * What the files of an assertion's cache hold, read from a store that an earlier release of CAT may have written.
	 *
	 * @param cache  the cache, or empty if the files hold none that this release can use
	 * @param notice why the files were not used, or empty if they were used
	 */
	public record Stored(Optional<TunedAssertionCache> cache, Optional<String> notice)
	{
		/**
		 * Creates the result.
		 *
		 * @param cache  the cache, or empty
		 * @param notice why the files were not used, or empty
		 * @throws NullPointerException if an argument is null
		 */
		public Stored
		{
			requireThat(cache, "cache").isNotNull();
			requireThat(notice, "notice").isNotNull();
		}
	}

	/**
	 * Reads an assertion's cache from files that this release or the release before it wrote. Files of format version
	 * 1 whose trials have no activity are migrated in memory, and files of format version 1 that hold an activity are
	 * not used, because the story that an activity was written from cannot be recovered.
	 *
	 * @param json        the JSON mapper
	 * @param assertionId the assertion's identifier, which names its folder
	 * @param files       the content of each file in the assertion's folder, by its path in the folder, with {@code /}
	 *                    separators
	 * @return the cache and the notice. The notice says why a cache of format version 1 is not used.
	 * @throws NullPointerException    if an argument is null
	 * @throws ScenarioFormatException if a file does not follow the format
	 */
	public static Stored readStored(JsonMapper json, String assertionId, Map<String, byte[]> files)
		throws ScenarioFormatException
	{
		requireThat(json, "json").isNotNull();
		requireThat(assertionId, "assertionId").isNotBlank();
		requireThat(files, "files").isNotNull();
		String folder = FOLDER + "/" + assertionId + "/";
		byte[] tuningBytes = files.get(TUNING);
		if (tuningBytes == null)
			throw problem(folder + TUNING, "the file is missing");
		JsonNode tuning = parse(json, tuningBytes, folder + TUNING);
		JsonNode version = tuning.get(FORMAT_VERSION_FIELD);
		if (version == null || !version.isInt() || version.intValue() != PREVIOUS_FORMAT_VERSION)
			return new Stored(Optional.of(read(json, assertionId, files)), Optional.empty());
		JsonNode trials = tuning.get(TRIALS);
		if (trials != null && trials.isArray())
		{
			for (JsonNode trial : trials)
			{
				JsonNode activity = trial.get("activity");
				if (activity != null && !activity.isNull())
				{
					return new Stored(Optional.empty(), Optional.of("The cache of the assertion '" + assertionId + "' in " +
						folder + " was written with the activity of each evaluator trial, which CAT no longer reads, " +
						"because it keeps the story that an activity is expanded from"));
				}
			}
		}
		return new Stored(Optional.of(read(json, assertionId, migrate(json, files, folder))), Optional.empty());
	}

	/**
	 * Returns the files of an assertion's cache as the current format version holds them. The trials of the previous
	 * version have no activity, and each entry records no evaluator version and no story form.
	 *
	 * @param json   the JSON mapper
	 * @param files  the files of the previous format version
	 * @param folder the assertion's folder, for a problem
	 * @return the files of the current format version
	 * @throws ScenarioFormatException if a file does not follow the format
	 */
	private static Map<String, byte[]> migrate(JsonMapper json, Map<String, byte[]> files, String folder)
		throws ScenarioFormatException
	{
		Map<String, byte[]> migrated = new LinkedHashMap<>();
		for (Map.Entry<String, byte[]> file : files.entrySet())
		{
			ObjectNode node = (ObjectNode) parse(json, file.getValue(), folder + file.getKey());
			node.put(FORMAT_VERSION_FIELD, FORMAT_VERSION);
			if (file.getKey().equals(TUNING))
			{
				JsonNode trials = node.get(TRIALS);
				if (trials != null && trials.isArray())
				{
					for (JsonNode trial : trials)
					{
						if (trial.isObject())
							((ObjectNode) trial).remove("activity");
					}
				}
			}
			else
			{
				node.put("evaluator_version", CacheEntry.UNRECORDED_VERSION);
				node.put("story_form", CacheEntry.UNRECORDED_FORM);
			}
			migrated.put(file.getKey(), bytes(json, node));
		}
		return migrated;
	}

	/**
	 * Parses a file that must hold one JSON object.
	 *
	 * @param json     the JSON mapper
	 * @param content  the file's content
	 * @param location the file's name in a problem
	 * @return the object
	 * @throws ScenarioFormatException if the content is not one JSON object
	 */
	private static JsonNode parse(JsonMapper json, byte[] content, String location) throws ScenarioFormatException
	{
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
		return root;
	}

	/**
	 * Reads the cache that an assertion's folder holds on disk.
	 *
	 * @param json        the JSON mapper
	 * @param assertionId the assertion's identifier, which names its folder
	 * @param folder      the assertion's folder
	 * @return the cache
	 * @throws NullPointerException if an argument is null
	 * @throws IOException          if a file cannot be read or does not follow the format. The message names the file.
	 */
	public static TunedAssertionCache readFolder(JsonMapper json, String assertionId, Path folder) throws IOException
	{
		requireThat(json, "json").isNotNull();
		requireThat(assertionId, "assertionId").isNotBlank();
		requireThat(folder, "folder").isNotNull();
		Map<String, byte[]> files = files(folder);
		try
		{
			return read(json, assertionId, files);
		}
		catch (ScenarioFormatException e)
		{
			throw new IOException("The tuned-assertion cache " + folder + " does not follow the format: " +
				e.getMessage() + " " + CORRECTION, e);
		}
	}

	/**
	 * Reads the cache that an assertion's folder holds on disk, from a release that this release or the release before
	 * it wrote, as {@link #readStored(JsonMapper, String, Map)} does.
	 *
	 * @param json        the JSON mapper
	 * @param assertionId the assertion's identifier, which names its folder
	 * @param folder      the assertion's folder
	 * @return the cache and the notice
	 * @throws NullPointerException if an argument is null
	 * @throws IOException          if a file cannot be read or does not follow the format. The message names the file.
	 */
	public static Stored readStoredFolder(JsonMapper json, String assertionId, Path folder) throws IOException
	{
		requireThat(json, "json").isNotNull();
		requireThat(assertionId, "assertionId").isNotBlank();
		requireThat(folder, "folder").isNotNull();
		Map<String, byte[]> files = files(folder);
		try
		{
			return readStored(json, assertionId, files);
		}
		catch (ScenarioFormatException e)
		{
			throw new IOException("The tuned-assertion cache " + folder + " does not follow the format: " +
				e.getMessage() + " " + CORRECTION, e);
		}
	}

	/**
	 * Returns the content of the files that a folder holds.
	 *
	 * @param folder the folder
	 * @return the content of each file, by its path in the folder, with {@code /} separators
	 * @throws IOException if a file cannot be read
	 */
	private static Map<String, byte[]> files(Path folder) throws IOException
	{
		Map<String, byte[]> files = new HashMap<>();
		try (Stream<Path> walk = Files.walk(folder))
		{
			for (Path file : walk.filter(Files::isRegularFile).toList())
				files.put(folder.relativize(file).toString().replace('\\', '/'), Files.readAllBytes(file));
		}
		return files;
	}

	/**
	 * Returns the node of a trial.
	 *
	 * @param json  the JSON mapper
	 * @param trial the trial
	 * @return the node
	 */
	private static ObjectNode trialNode(JsonMapper json, EvaluatorTrial trial)
	{
		ObjectNode node = json.createObjectNode();
		node.put("id", trial.id());
		node.put("test_case", trial.testCase());
		node.put("trial_class", trial.trialClass());
		node.put("kind", EnumNames.lowerCase(trial.kind()));
		node.put("expected_verdict", EnumNames.lowerCase(trial.expectedVerdict()));
		node.put("intent", trial.intent());
		ArrayNode responses = node.putArray("responses");
		for (List<String> turn : trial.responses())
			strings(responses.addArray(), turn);
		if (trial.story() != null)
			node.set("story", trial.story().toJson(json));
		if (trial.projectChanges() != null)
		{
			ArrayNode changes = node.putArray("project_changes");
			for (EvaluatorTrial.ProjectChange change : trial.projectChanges())
			{
				ObjectNode changeNode = changes.addObject();
				changeNode.put("path", change.path());
				if (change.content() != null)
					changeNode.put("content", change.content());
			}
		}
		return node;
	}

	/**
	 * Returns the node of an entry.
	 *
	 * @param json  the JSON mapper
	 * @param entry the entry
	 * @return the node
	 */
	private static ObjectNode entryNode(JsonMapper json, CacheEntry entry)
	{
		ObjectNode node = json.createObjectNode();
		node.put(FORMAT_VERSION_FIELD, FORMAT_VERSION);
		node.put("harness", entry.harness());
		node.put("model", entry.model());
		node.put("effort", entry.effort());
		node.put("text", entry.text());
		strings(node.putArray("altered_texts"), entry.alteredTexts());
		node.put("check", EnumNames.lowerCase(entry.check()));
		node.put("first_round_disagreements", entry.firstRoundDisagreements());
		node.put("agreed", entry.agreed());
		strings(node.putArray("trial_ids"), entry.trialIds());
		node.put("last_use", entry.lastUse().toString());
		node.put("evaluator_version", entry.evaluatorVersion());
		node.put("story_form", entry.storyForm());
		return node;
	}

	/**
	 * Adds texts to an array.
	 *
	 * @param array the array
	 * @param texts the texts
	 */
	private static void strings(ArrayNode array, List<String> texts)
	{
		for (String text : texts)
			array.add(text);
	}

	/**
	 * Returns a node's pretty-printed content.
	 *
	 * @param json the JSON mapper
	 * @param node the node
	 * @return the content, ending in a newline
	 */
	private static byte[] bytes(JsonMapper json, JsonNode node)
	{
		return (json.writerWithDefaultPrettyPrinter().writeValueAsString(node) + "\n").getBytes(UTF_8);
	}

	/**
	 * Reads one entry.
	 *
	 * @param json     the JSON mapper
	 * @param content  the file's content
	 * @param location the file's name in a problem
	 * @return the entry
	 * @throws ScenarioFormatException if the content does not follow the format
	 */
	private static CacheEntry entry(JsonMapper json, byte[] content, String location) throws ScenarioFormatException
	{
		JsonNode node = object(json, content, location, ENTRY_FIELDS);
		requireVersion(node, location);
		WordingSensitivityCheckResult check = null;
		String checkName = text(node, "check", location);
		for (WordingSensitivityCheckResult candidate : WordingSensitivityCheckResult.values())
		{
			if (EnumNames.lowerCase(candidate).equals(checkName))
				check = candidate;
		}
		if (check == null)
			throw problem(location, "check must be not_run, passed or failed, but it is '" + checkName + "'");
		JsonNode disagreements = node.get("first_round_disagreements");
		if (disagreements == null || !disagreements.isInt())
			throw problem(location, "first_round_disagreements must be an integer");
		JsonNode agreed = node.get("agreed");
		if (agreed == null || !agreed.isBoolean())
			throw problem(location, "agreed must be true or false");
		Instant lastUse;
		try
		{
			lastUse = Instant.parse(text(node, "last_use", location));
		}
		catch (DateTimeParseException e)
		{
			throw problem(location, "last_use must be an instant: " + e.getMessage());
		}
		JsonNode version = node.get("evaluator_version");
		if (version == null || !version.isInt())
			throw problem(location, "evaluator_version must be an integer");
		try
		{
			return new CacheEntry(text(node, "harness", location), text(node, "model", location),
				text(node, "effort", location), text(node, "text", location), texts(node, "altered_texts", location),
				check, disagreements.intValue(), agreed.booleanValue(), texts(node, "trial_ids", location), lastUse,
				version.intValue(), text(node, "story_form", location));
		}
		catch (IllegalArgumentException e)
		{
			throw problem(location, e.getMessage());
		}
	}

	/**
	 * Reads one trial.
	 *
	 * @param node     the trial's node
	 * @param location the file's name in a problem
	 * @return the trial
	 * @throws ScenarioFormatException if the node does not follow the format
	 */
	private static EvaluatorTrial trial(JsonNode node, String location) throws ScenarioFormatException
	{
		if (!node.isObject())
			throw problem(location, "each trial must be an object");
		fields(node, TRIAL_FIELDS, location);
		JsonNode testCase = node.get("test_case");
		if (testCase == null || !testCase.isInt())
			throw problem(location, "test_case must be an integer");
		EvaluatorTrial.Kind kind = null;
		String kindName = text(node, "kind", location);
		for (EvaluatorTrial.Kind candidate : EvaluatorTrial.Kind.values())
		{
			if (EnumNames.lowerCase(candidate).equals(kindName))
				kind = candidate;
		}
		if (kind == null)
			throw problem(location, "kind must be clear_pass, clear_fail or near_boundary, but it is '" + kindName + "'");
		Verdict verdict;
		try
		{
			verdict = Verdict.valueOf(text(node, "expected_verdict", location).toUpperCase(Locale.ROOT));
		}
		catch (IllegalArgumentException _)
		{
			throw problem(location, "expected_verdict must be pass or fail");
		}
		JsonNode turns = node.get("responses");
		if (turns == null || !turns.isArray())
			throw problem(location, "responses must be an array of arrays");
		List<List<String>> responses = new ArrayList<>();
		for (JsonNode turn : turns)
		{
			if (!turn.isArray())
				throw problem(location, "responses must be an array of arrays");
			List<String> messages = new ArrayList<>();
			for (JsonNode message : turn)
			{
				if (!message.isString())
					throw problem(location, "each response must be a string");
				messages.add(message.stringValue());
			}
			responses.add(messages);
		}
		TrialStory story = null;
		if (node.has("story"))
		{
			try
			{
				story = TrialStoryReader.read(node.get("story"), "The story ");
			}
			catch (IOException e)
			{
				throw problem(location, e.getMessage());
			}
		}
		List<EvaluatorTrial.ProjectChange> changes = null;
		JsonNode changeNodes = node.get("project_changes");
		if (changeNodes != null)
		{
			if (!changeNodes.isArray())
				throw problem(location, "project_changes must be an array");
			changes = new ArrayList<>();
			for (JsonNode change : changeNodes)
			{
				if (!change.isObject())
					throw problem(location, "each project change must be an object");
				fields(change, CHANGE_FIELDS, location);
				String content = null;
				if (change.has("content"))
					content = text(change, "content", location);
				changes.add(new EvaluatorTrial.ProjectChange(text(change, "path", location), content));
			}
		}
		try
		{
			return new EvaluatorTrial(text(node, "id", location), testCase.intValue(), text(node, "trial_class", location),
				kind, verdict, text(node, "intent", location), responses, story, changes);
		}
		catch (IllegalArgumentException e)
		{
			throw problem(location, e.getMessage());
		}
	}

	/**
	 * Parses a file that must hold one object.
	 *
	 * @param json     the JSON mapper
	 * @param content  the file's content
	 * @param location the file's name in a problem
	 * @param allowed  the names of the object's fields
	 * @return the object
	 * @throws ScenarioFormatException if the content is not one JSON object with only the allowed fields
	 */
	private static JsonNode object(JsonMapper json, byte[] content, String location, Set<String> allowed)
		throws ScenarioFormatException
	{
		JsonNode root = parse(json, content, location);
		fields(root, allowed, location);
		return root;
	}

	/**
	 * Requires an object to have no field other than the allowed ones.
	 *
	 * @param node     the object
	 * @param allowed  the allowed names
	 * @param location the file's name in a problem
	 * @throws ScenarioFormatException if the object has another field
	 */
	private static void fields(JsonNode node, Set<String> allowed, String location) throws ScenarioFormatException
	{
		for (String name : node.propertyNames())
		{
			if (!allowed.contains(name))
				throw problem(location, "the field '" + name + "' is unknown");
		}
	}

	/**
	 * Requires the format version.
	 *
	 * @param root     the file's object
	 * @param location the file's name in a problem
	 * @throws ScenarioFormatException if the version is missing or not {@value #FORMAT_VERSION}
	 */
	private static void requireVersion(JsonNode root, String location) throws ScenarioFormatException
	{
		JsonNode version = root.get(FORMAT_VERSION_FIELD);
		if (version == null || !version.isInt() || version.intValue() != FORMAT_VERSION)
		{
			String found = "missing";
			if (version != null)
				found = version.toString();
			throw problem(location, FORMAT_VERSION_FIELD + " must be " + FORMAT_VERSION + ", but it is " + found);
		}
	}

	/**
	 * Returns a string field.
	 *
	 * @param node     the object
	 * @param name     the field's name
	 * @param location the file's name in a problem
	 * @return the field's value
	 * @throws ScenarioFormatException if the field is missing or not a string
	 */
	private static String text(JsonNode node, String name, String location) throws ScenarioFormatException
	{
		JsonNode value = node.get(name);
		if (value == null || !value.isString())
			throw problem(location, name + " must be a string");
		return value.stringValue();
	}

	/**
	 * Returns an array-of-strings field.
	 *
	 * @param node     the object
	 * @param name     the field's name
	 * @param location the file's name in a problem
	 * @return the field's values
	 * @throws ScenarioFormatException if the field is missing or not an array of strings
	 */
	private static List<String> texts(JsonNode node, String name, String location) throws ScenarioFormatException
	{
		JsonNode value = node.get(name);
		if (value == null || !value.isArray())
			throw problem(location, name + " must be an array of strings");
		List<String> texts = new ArrayList<>();
		for (JsonNode element : value)
		{
			if (!element.isString())
				throw problem(location, name + " must be an array of strings");
			texts.add(element.stringValue());
		}
		return texts;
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
