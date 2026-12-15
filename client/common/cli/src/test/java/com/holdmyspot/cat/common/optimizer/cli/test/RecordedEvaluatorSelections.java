package com.holdmyspot.cat.common.optimizer.cli.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.Yielding;
import com.holdmyspot.cat.common.optimizer.proposal.RecordedSelection;
import com.holdmyspot.cat.common.optimizer.proposal.SelectionFile;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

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
		Files.writeString(directory.resolve(SelectionFile.NAME), text(resource), UTF_8);
		return new SelectionFile(directory, json, Yielding.fileReplacer()).read();
	}
}
