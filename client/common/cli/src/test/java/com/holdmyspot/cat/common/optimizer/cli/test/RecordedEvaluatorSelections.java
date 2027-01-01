package com.holdmyspot.cat.common.optimizer.cli.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.Yielding;
import com.holdmyspot.cat.common.optimizer.campaign.Harness;
import com.holdmyspot.cat.common.optimizer.proposal.RecordedSelection;
import com.holdmyspot.cat.common.optimizer.proposal.SelectionFile;
import com.holdmyspot.cat.common.optimizer.store.FileCampaignStore;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.UnaryOperator;

/**
 * The evaluator selections that a campaign records when it starts on one of the contract author outputs of
 * {@code OptimizerCoreTest}, kept as test resources so that a test that is not about evaluator selection can start
 * with the selection already done, instead of waiting for the fake sessions that the real selection starts.
 * <p>
 * Each resource is the {@code evaluator-selection.json} that the campaign's start wrote for its output, with the
 * evaluator that the fixture's cheapest tier certifies for every assertion. {@code OptimizerCoreTest} runs the real
 * selection on each output and requires that it records what the resource holds, so a resource cannot drift from what
 * selection produces. To record one again after the golden test refuses it, replace the resource with the file
 * that the refusal shows.
 * <p>
 * <b>Thread Safety:</b> This class is immutable and thread-safe.
 */
final class RecordedEvaluatorSelections
{
	/**
	 * The resource that holds the selections of the contract author output that has three prompt tests.
	 */
	static final String THREE_TESTS = "evaluator-selection-derivation.json";
	/**
	 * The resource that holds the selections of the contract author output that has one prompt test.
	 */
	static final String ONE_TEST = "evaluator-selection-derivation-one-test.json";

	/**
	 * Prevents instantiation.
	 */
	private RecordedEvaluatorSelections()
	{
	}

	/**
	 * Records, in a campaign's directory, the evaluator selections that fit a contract author output: those of the
	 * resource whose prompt tests are the output's, so that a start on the output finds each assertion's selection
	 * valid. Nothing is written if no resource fits, if the output is no JSON, or if the campaign's directory already
	 * holds selections.
	 * <p>
	 * A recorded selection is valid only while its assertion's identity is the one that it recorded, so an output that
	 * edits an assertion that a resource records gets selection for that assertion alone, from the real step.
	 *
	 * @param output   the contract author's output
	 * @param campaign the campaign's directory
	 * @param json     the JSON mapper
	 * @return {@code true} if selections were recorded
	 * @throws NullPointerException if an argument is null
	 * @throws IOException          if a resource cannot be read or the campaign's directory cannot be written
	 */
	static boolean record(String output, Path campaign, JsonMapper json) throws IOException
	{
		requireThat(output, "output").isNotNull();
		requireThat(campaign, "campaign").isNotNull();
		requireThat(json, "json").isNotNull();
		Path file = FileCampaignStore.heldOutDirectory(campaign).resolve(SelectionFile.NAME);
		if (Files.exists(file))
			return false;
		Set<String> tests = new HashSet<>();
		try
		{
			for (JsonNode test : json.readTree(output).path("tests"))
				tests.add(test.path("id").asString());
		}
		catch (JacksonException _)
		{
			// A test that makes the contract author answer with text that is no derivation has no selections to record
			return false;
		}
		for (String resource : List.of(THREE_TESTS, ONE_TEST))
		{
			String text = text(resource);
			Set<String> recorded = new HashSet<>();
			for (JsonNode selection : json.readTree(text).path("selections"))
				recorded.add(selection.path("test_id").asString());
			if (recorded.equals(tests))
			{
				Files.createDirectories(file.getParent());
				Files.writeString(file, text, UTF_8);
				return true;
			}
		}
		return false;
	}

	/**
	 * Adds, to the selections in a campaign's directory, a copy of each one for another harness, so that a start that
	 * compares that harness too finds each assertion's selection valid for it. A copy differs from its original in the
	 * harness and in the models that the named agents run on.
	 *
	 * @param campaign   the campaign's directory, which holds selections of one other harness
	 * @param harness    the harness of the copies
	 * @param agentModel returns the model that an agent, given by name, runs on under {@code harness}
	 * @param json       the JSON mapper
	 * @throws NullPointerException if an argument is null
	 * @throws IOException          if the campaign's selections cannot be read or written
	 */
	static void copyToHarness(Path campaign, Harness harness, UnaryOperator<String> agentModel, JsonMapper json)
		throws IOException
	{
		requireThat(campaign, "campaign").isNotNull();
		requireThat(harness, "harness").isNotNull();
		requireThat(agentModel, "agentModel").isNotNull();
		requireThat(json, "json").isNotNull();
		Path file = FileCampaignStore.heldOutDirectory(campaign).resolve(SelectionFile.NAME);
		JsonNode document = json.readTree(Files.readString(file, UTF_8));
		ArrayNode selections = (ArrayNode) document.path("selections");
		for (JsonNode original : selections.valueStream().toList())
		{
			ObjectNode copy = (ObjectNode) original.deepCopy();
			copy.put("harness", harness.commandName());
			for (JsonNode holder : copy.findParents("model"))
				((ObjectNode) holder).put("model", agentModel.apply(holder.path("agent").asString()));
			selections.add(copy);
		}
		Files.writeString(file, json.writeValueAsString(document), UTF_8);
	}

	/**
	 * Returns the text of a resource.
	 *
	 * @param resource the resource's name, which is {@link #THREE_TESTS} or {@link #ONE_TEST}
	 * @return the text, which is the content of an {@code evaluator-selection.json}
	 * @throws NullPointerException if {@code resource} is null
	 * @throws IOException          if the resource is missing or cannot be read
	 */
	static String text(String resource) throws IOException
	{
		requireThat(resource, "resource").isNotNull();
		try (InputStream in = RecordedEvaluatorSelections.class.getResourceAsStream(resource))
		{
			if (in == null)
				throw new IOException("The test resource " + resource + " is missing");
			return new String(in.readAllBytes(), UTF_8);
		}
	}

	/**
	 * Reads the selections that a resource records, with the format check and the parsing of a campaign's own file.
	 *
	 * @param resource the resource's name, which is {@link #THREE_TESTS} or {@link #ONE_TEST}
	 * @param json     the JSON mapper
	 * @param cleanup  removes the file that the selections are read from
	 * @return the selections
	 * @throws NullPointerException if an argument is null
	 * @throws IOException          if the resource cannot be read or is not a valid evaluator selection file
	 */
	static List<RecordedSelection> read(String resource, JsonMapper json, TemporaryDirectories cleanup)
		throws IOException
	{
		requireThat(json, "json").isNotNull();
		requireThat(cleanup, "cleanup").isNotNull();
		Path directory = cleanup.add(Files.createTempDirectory("recorded-selection"));
		Path file = Files.createDirectory(FileCampaignStore.heldOutDirectory(directory)).resolve(SelectionFile.NAME);
		Files.writeString(file, text(resource), UTF_8);
		return new SelectionFile(directory, json, Yielding.fileReplacer()).read();
	}
}
