package com.holdmyspot.cat.common.optimizer.cli;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.BoundedInput;
import com.holdmyspot.cat.common.optimizer.evidence.ActivityFile;
import com.holdmyspot.cat.common.optimizer.evidence.SessionEvidence;
import com.holdmyspot.cat.common.optimizer.execution.story.IdentifiedStory;
import com.holdmyspot.cat.common.optimizer.execution.story.StoryExpansion;
import com.holdmyspot.cat.common.optimizer.execution.story.TrialStoryReader;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * The files that carry evaluator trial stories to an installed harness, and the activities that it expands them into,
 * between the owner's process and the harness's own.
 * <p>
 * The input is {@code {"format_version":1,"stories":[{"trial_id":...,"story":...}]}}. The output is a manifest,
 * {@code {"format_version":1,"form":...,"activities":{<trial id>:<file name>},"refusals":[...]}}, beside which each
 * activity is a file in the activity format.
 */
final class PeerStories
{
	private static final int FORMAT_VERSION = 1;
	private static final int MAXIMUM_INPUT_BYTES = 16 * 1024 * 1024;
	private static final int MAXIMUM_MANIFEST_BYTES = 1_048_576;

	/**
	 * Writes the stories that a harness is asked to expand.
	 *
	 * @param json    the protocol mapper
	 * @param file    the file to write
	 * @param stories the stories
	 * @throws NullPointerException if any argument is null
	 * @throws IOException          if the file cannot be written
	 */
	static void writeInput(JsonMapper json, Path file, List<IdentifiedStory> stories) throws IOException
	{
		requireThat(json, "json").isNotNull();
		requireThat(file, "file").isNotNull();
		requireThat(stories, "stories").isNotNull();
		ObjectNode document = json.createObjectNode().put("format_version", FORMAT_VERSION);
		ArrayNode array = document.putArray("stories");
		for (IdentifiedStory story : stories)
		{
			ObjectNode entry = array.addObject();
			entry.put("trial_id", story.trialId());
			entry.set("story", story.story().toJson(json));
		}
		Files.writeString(file, json.writeValueAsString(document));
	}

	/**
	 * Reads the stories that a harness is asked to expand.
	 *
	 * @param json the protocol mapper
	 * @param file the file that the owner wrote
	 * @return the stories
	 * @throws NullPointerException if any argument is null
	 * @throws IOException          if the file is not an input file, or holds a story that is not one
	 */
	static List<IdentifiedStory> readInput(JsonMapper json, Path file) throws IOException
	{
		requireThat(json, "json").isNotNull();
		requireThat(file, "file").isNotNull();
		JsonNode document = json.readTree(BoundedInput.readUtf8(file, MAXIMUM_INPUT_BYTES,
			"Evaluator trial stories"));
		if (document == null || document.path("format_version").asInt(0) != FORMAT_VERSION)
			throw new IOException("Unsupported evaluator trial stories format");
		JsonNode array = document.path("stories");
		if (!array.isArray())
			throw new IOException("Expected evaluator trial stories");
		List<IdentifiedStory> stories = new ArrayList<>();
		for (JsonNode entry : array)
		{
			String id = HarnessPluginBases.text(entry, "trial_id");
			stories.add(new IdentifiedStory(id, TrialStoryReader.read(entry.path("story"),
				"The evaluator trial '" + id + "' ")));
		}
		return stories;
	}

	/**
	 * Writes an expansion: one file for each activity, beside the manifest.
	 *
	 * @param json      the protocol mapper
	 * @param manifest  the manifest file to write
	 * @param expansion the expansion
	 * @throws NullPointerException if any argument is null
	 * @throws IOException          if a file cannot be written
	 */
	static void writeOutput(JsonMapper json, Path manifest, StoryExpansion expansion) throws IOException
	{
		requireThat(json, "json").isNotNull();
		requireThat(manifest, "manifest").isNotNull();
		requireThat(expansion, "expansion").isNotNull();
		ObjectNode document = json.createObjectNode().put("format_version", FORMAT_VERSION).
			put("form", expansion.form());
		ObjectNode activities = document.putObject("activities");
		int count = 0;
		for (Map.Entry<String, SessionEvidence> entry : expansion.activities().entrySet())
		{
			count += 1;
			String name = "activity-" + count + ".json";
			ActivityFile.write(json, manifest.resolveSibling(name), entry.getValue());
			activities.put(entry.getKey(), name);
		}
		ArrayNode refusals = document.putArray("refusals");
		for (StoryExpansion.Refusal refusal : expansion.refusals())
		{
			refusals.addObject().put("trial_id", refusal.trialId()).put("turn", refusal.turn()).
				put("step", refusal.step()).put("reason", refusal.reason());
		}
		Files.writeString(manifest, json.writeValueAsString(document));
	}

	/**
	 * Reads an expansion that a harness wrote.
	 *
	 * @param json     the protocol mapper
	 * @param manifest the manifest file that the harness wrote
	 * @return the expansion
	 * @throws NullPointerException if any argument is null
	 * @throws IOException          if the manifest is not one, or names an activity that cannot be read
	 */
	static StoryExpansion readOutput(JsonMapper json, Path manifest) throws IOException
	{
		requireThat(json, "json").isNotNull();
		requireThat(manifest, "manifest").isNotNull();
		JsonNode document = json.readTree(BoundedInput.readUtf8(manifest, MAXIMUM_MANIFEST_BYTES,
			"Evaluator trial story expansion"));
		if (document == null || document.path("format_version").asInt(0) != FORMAT_VERSION)
			throw new IOException("Unsupported evaluator trial story expansion format");
		String form = HarnessPluginBases.text(document, "form");
		JsonNode files = document.path("activities");
		JsonNode refused = document.path("refusals");
		if (!files.isObject() || !refused.isArray())
			throw new IOException("Expected the activities and refusals of an evaluator trial story expansion");
		Path directory = manifest.toAbsolutePath().normalize().getParent();
		Map<String, SessionEvidence> activities = new LinkedHashMap<>();
		for (Map.Entry<String, JsonNode> entry : files.properties())
		{
			if (!entry.getValue().isString())
				throw new IOException("Expected the file name of the activity of the trial '" + entry.getKey() + "'");
			String name = entry.getValue().stringValue();
			Path file = directory.resolve(name).normalize();
			if (!directory.equals(file.getParent()))
				throw new IOException("Expected the activity of the trial '" + entry.getKey() + "' beside the manifest");
			activities.put(entry.getKey(), ActivityFile.read(json, file, UnaryOperator.identity()));
		}
		List<StoryExpansion.Refusal> refusals = new ArrayList<>();
		for (JsonNode refusal : refused)
		{
			if (!refusal.path("turn").isInt() || !refusal.path("step").isInt())
				throw new IOException("Expected the turn and step of a refused evaluator trial story");
			refusals.add(new StoryExpansion.Refusal(HarnessPluginBases.text(refusal, "trial_id"),
				refusal.path("turn").intValue(), refusal.path("step").intValue(),
				HarnessPluginBases.text(refusal, "reason")));
		}
		return new StoryExpansion(form, activities, refusals);
	}

	/**
	 * Prevents construction.
	 */
	private PeerStories()
	{
	}
}
