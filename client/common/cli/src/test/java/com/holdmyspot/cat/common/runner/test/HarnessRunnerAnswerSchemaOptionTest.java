package com.holdmyspot.cat.common.runner.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static org.testng.Assert.expectThrows;

import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.TestJvmScope;
import com.holdmyspot.cat.common.runner.HarnessRunnerOptions;
import com.holdmyspot.cat.common.runner.HarnessTemporaryRoot;
import com.holdmyspot.cat.common.runner.InvalidArgumentsException;
import com.holdmyspot.cat.common.runner.launcher.RunnerArguments;
import java.io.IOException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.testng.annotations.Test;
import tools.jackson.databind.json.JsonMapper;

/**
 * Tests the launch option that names the file of the JSON schema that a session's harness holds each answer to.
 */
public final class HarnessRunnerAnswerSchemaOptionTest
{
	/**
	 * A root directory of the default file system, so that fixture paths are absolute on every platform.
	 */
	private static final Path ROOT = FileSystems.getDefault().getRootDirectories().iterator().next();
	private static final HarnessTemporaryRoot SESSION = HarnessTemporaryRoot.of(ROOT.resolve("caller-temp"));
	private final JsonMapper json = JsonMapper.builder().build();

	/**
	 * Creates the test fixture.
	 */
	public HarnessRunnerAnswerSchemaOptionTest()
	{
	}

	/**
	 * Returns a launch that names an artifact, a model and an effort, followed by the given options.
	 *
	 * @param options the launch's other options
	 * @return the launch's arguments
	 */
	private static String[] launch(String... options)
	{
		List<String> arguments = new ArrayList<>(List.of("--artifact", ROOT.resolve("artifact").toString(),
			"--model", "model-a", "--effort", "effort-a"));
		arguments.addAll(List.of(options));
		return arguments.toArray(String[]::new);
	}

	/**
	 * Verifies that the launch's schema file is read as the path that the launch gives, and that it is absent unless
	 * given.
	 */
	@Test
	public void parsesAnswerSchemaFile()
	{
		// Requirement: R-I220
		Path file = ROOT.resolve("results/answer-schema.json");
		HarnessRunnerOptions with = HarnessRunnerOptions.parse(launch(RunnerArguments.ANSWER_SCHEMA_OPTION,
			file.toString()), "harness", SESSION);
		HarnessRunnerOptions without = HarnessRunnerOptions.parse(launch(), "harness", SESSION);

		requireThat(with.answerSchema(), "answerSchema").isEqualTo(file);
		requireThat(without.answerSchema(), "without").isNull();
	}

	/**
	 * Verifies that the schema is read as compact JSON text of the file's object, that a launch without the option
	 * has none, and that a launch is refused when the file holds no JSON object or the option has no value.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void readsAnswerSchemaObject() throws IOException
	{
		// Requirement: R-I220
		try (TestJvmScope jvm = new TestJvmScope(); TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "schema-"));
			Path schema = Files.writeString(root.resolve("answer-schema.json"), """
				{
					"type": "object",
					"required": ["verdict"]
				}
				""");
			requireThat(HarnessRunnerOptions.readAnswerSchema(json, schema), "schema").
				isEqualTo("{\"type\":\"object\",\"required\":[\"verdict\"]}");
			requireThat(HarnessRunnerOptions.readAnswerSchema(json, null), "none").isNull();

			Path array = Files.writeString(root.resolve("array.json"), "[]");
			InvalidArgumentsException notObject = expectThrows(InvalidArgumentsException.class,
				() -> HarnessRunnerOptions.readAnswerSchema(json, array));
			requireThat(notObject.getMessage(), "notObject").contains(array.toString());

			InvalidArgumentsException missing = expectThrows(InvalidArgumentsException.class, () ->
				HarnessRunnerOptions.parse(launch(RunnerArguments.ANSWER_SCHEMA_OPTION), "harness", SESSION));
			requireThat(missing.getMessage(), "missing").contains("Missing value for");
		}
	}

	/**
	 * Verifies that the usage text lists the option.
	 */
	@Test
	public void usageListsAnswerSchema()
	{
		// Requirement: R-I220
		requireThat(HarnessRunnerOptions.usage("launcher"), "usage").contains(RunnerArguments.ANSWER_SCHEMA_OPTION);
	}
}
