package com.holdmyspot.cat.common.runner.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.Pause;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.TestJvmScope;
import com.holdmyspot.cat.common.runner.SessionRequestForwarder;
import com.holdmyspot.cat.common.runner.fakes.test.RequestingNestedSession;
import com.holdmyspot.cat.common.runner.launcher.RunnerArguments;
import java.io.IOException;
import java.io.StringReader;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.testng.annotations.Test;
import tools.jackson.databind.json.JsonMapper;

/**
 * Tests that the answer schema of a served session reaches the nested session's runner as a file that the option
 * names.
 */
public final class ServedSessionAnswerSchemaTest
{
	private static final String COMMAND = "The prompt optimizer";
	private static final String RECORDS = """
		{"type":"turn","prompt":"task"}
		{"type":"complete"}
		""";
	private static final String SCHEMA = "{\"type\":\"object\",\"required\":[\"assertions\"]}";

	/**
	 * Creates the test.
	 */
	public ServedSessionAnswerSchemaTest()
	{
	}

	/**
	 * Verifies that a served session's launch names a file that holds the schema of the session's own launch, and that
	 * a launch without a schema has no such option.
	 *
	 * @throws IOException if fixture or session I/O fails
	 */
	@Test(timeOut = 30_000)
	public void launchNamesAnswerSchema() throws IOException
	{
		// Requirement: R-I220
		try (TestJvmScope jvm = new TestJvmScope(); TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "served-")).toRealPath();
			Path schema = Files.writeString(root.resolve("answer-schema.json"), SCHEMA);
			try (RequestingNestedSession parent = new RequestingNestedSession(root.resolve("parent"), jvm.fileLocks(), 2))
			{
				List<String> with = new ArrayList<>(arguments(root, "with"));
				with.addAll(List.of(RunnerArguments.ANSWER_SCHEMA_OPTION, schema.toString()));
				SessionRequestForwarder.serve(COMMAND, "claude", Files.createDirectories(root.resolve("own-with")), with,
					new StringReader(RECORDS), new StringWriter(), parent.requests(), bounded());
				SessionRequestForwarder.serve(COMMAND, "claude", Files.createDirectories(root.resolve("own-without")),
					arguments(root, "without"), new StringReader(RECORDS), new StringWriter(), parent.requests(),
					bounded());

				List<List<String>> launches = parent.launches();
				List<String> launch = launches.getFirst();
				int index = launch.indexOf(RunnerArguments.ANSWER_SCHEMA_OPTION);
				requireThat(index, "index").isNotNegative();
				JsonMapper json = JsonMapper.builder().build();
				requireThat(json.readTree(Files.readString(Path.of(launch.get(index + 1)))), "schema").
					isEqualTo(json.readTree(SCHEMA));
				requireThat(launches.get(1), "without").doesNotContain(RunnerArguments.ANSWER_SCHEMA_OPTION);
			}
		}
	}

	/**
	 * Returns the options of a session that names its project, results folder, model and effort.
	 *
	 * @param root the folder that holds the session's inputs
	 * @param name the name of the session's results folder
	 * @return the options
	 * @throws IOException if the project cannot be written
	 */
	private static List<String> arguments(Path root, String name) throws IOException
	{
		Path project = Files.createDirectories(root.resolve("project"));
		Files.writeString(project.resolve("marker"), "project bytes");
		return List.of("--project", project.toString(), "--results", root.resolve(name).toString(), "--model",
			"model-a", "--effort", "effort-a");
	}

	/**
	 * Returns a pause that fails a session that does not end within a bounded number of checks.
	 *
	 * @return the pause
	 */
	private static Pause bounded()
	{
		AtomicInteger checks = new AtomicInteger();
		return () ->
		{
			if (checks.incrementAndGet() > 10_000_000)
				throw new IOException("The served session did not end");
			Thread.yield();
		};
	}
}
