package com.holdmyspot.cat.codex.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.codex.secrets.CodexSubagentStartHookSecrets;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.ProjectRuleLoader;
import com.holdmyspot.cat.common.SessionDirectory;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.ToolScope;
import com.holdmyspot.cat.common.fakes.test.GitProjects;
import com.holdmyspot.cat.common.fakes.test.TestToolScope;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import org.testng.annotations.Test;
import tools.jackson.databind.JsonNode;
import com.holdmyspot.cat.common.fakes.test.Yielding;

/**
 * Verifies Codex SubagentStart rule injection.
 */
public final class CodexSubagentStartHookTest
{
	private static final String PARENT_ID = "01a147d8-bf56-7283-92b4-12dcaeb53738";
	private static final String AGENT_ID = "01a147d9-171e-7123-a7e9-d7fd43687c9a";

	/**
	 * Verifies the harness hook selects only rules addressed to the spawned Codex agent type.
	 */
	@Test
	public void filtersRulesForSubagentAudience() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory("cat-subagent-start-"));
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			Path rules = Files.createDirectories(plugin.resolve("rules/common"));
			Files.writeString(rules.resolve("main.md"), "---\nagents: [\"main\"]\n---\nmain guidance");
			Files.writeString(rules.resolve("subagents.md"), "---\nagents: [\"subagents\"]\n---\nsubagent guidance");
			Files.writeString(rules.resolve("reviewer.md"), "---\nagents: [\"cat:reviewer\"]\n---\nreviewer guidance");

			String reviewer = context(invoke(event(project, "cat:reviewer"), Map.of("PLUGIN_ROOT", plugin.toString()),
				project));
			String worker = context(invoke(event(project, "cat:worker"), Map.of("PLUGIN_ROOT", plugin.toString()),
				project));

			requireThat(reviewer, "reviewer").contains("subagent guidance").contains("reviewer guidance").
				doesNotContain("main guidance");
			requireThat(worker, "worker").contains("subagent guidance").doesNotContain("reviewer guidance").
				doesNotContain("main guidance");
		}
	}

	/**
	 * Verifies a subagent's rules state as {@code CAT_TEMP} the CAT session directory that its {@code agent_id} names,
	 * which is the thread ID that its own shells receive, and that the hook creates that directory and its marker.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void namesSubagentSessionDirectory() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory("cat-subagent-start-"));
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			Files.writeString(Files.createDirectories(plugin.resolve("rules/codex")).resolve("cat-env.md"),
				"`CAT_TEMP` is `${CAT_PROJECT_ROOT}/.cat/sessions/" + SessionDirectory.SESSION_ID_DIRECTIVE + "/temp`.\n");

			HookResult result = invoke(event(project, "cat:worker"), Map.of("PLUGIN_ROOT", plugin.toString()),
				project);

			requireThat(result.error(), "error").isEmpty();
			requireThat(context(result), "context").contains("`CAT_TEMP` is `${CAT_PROJECT_ROOT}/.cat/sessions/" + AGENT_ID +
				"/temp`.");
			requireThat(project.resolve(".cat/sessions").resolve(AGENT_ID).resolve("temp"), "agentTemp").isDirectory();
			requireThat(project.resolve(".cat/sessions").resolve(AGENT_ID).resolve("session.json"), "agentMarker").
				isRegularFile();
			requireThat(Files.exists(project.resolve(".cat/sessions").resolve(PARENT_ID)), "parentDirectoryExists").isFalse();
		}
	}

	/**
	 * Verifies that the bundled Codex rules that SubagentStart writes state the project directory that the hook
	 * resolved, and the session temporary directory that the subagent's {@code agent_id} names in it, as literal paths,
	 * even when the hook process runs in a subdirectory of the project.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void statesProjectDirectoryInSubagentRules() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory("cat-subagent-start-")).toAbsolutePath().normalize();
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			CodexSessionStartHookTest.copyBundledRules(plugin);
			Path module = Files.createDirectories(project.resolve("module"));

			HookResult result = invoke(event(module, "cat:worker"), Map.of("PLUGIN_ROOT", plugin.toString()), project);

			requireThat(result.error(), "error").isEmpty();
			Path rulesFile = project.resolve(".cat/sessions").resolve(AGENT_ID).resolve("rules.md");
			CodexSessionStartHookTest.assertStatesProjectDirectories(Files.readString(rulesFile, UTF_8), project, AGENT_ID,
				module);
		}
	}

	/**
	 * Verifies that a subagent receives the guidance on reading a file whole followed by a pointer to a rules file in the
	 * CAT session directory of its {@code agent_id}, which tells it not to read the rules file of the agent that started
	 * it, since that file states the other agent's {@code CAT_TEMP}.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void deliversRulesThroughSubagentFile() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory("cat-subagent-start-"));
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			Path codexRules = Files.createDirectories(plugin.resolve("rules/codex"));
			Files.writeString(codexRules.resolve("read-file.md"), "# Reading Command Output\n\nRun `" +
				ProjectRuleLoader.PLUGIN_ROOT_DIRECTIVE + "/bin/run-part`.\n");
			Files.writeString(codexRules.resolve("cat-env.md"), "# CAT Environment\n\n`CAT_TEMP` is " +
				"`${CAT_PROJECT_ROOT}/.cat/sessions/" + SessionDirectory.SESSION_ID_DIRECTIVE + "/temp`.\n");
			Files.writeString(Files.createDirectories(plugin.resolve("rules/common")).resolve("guidance.md"),
				"---\nagents: [\"subagents\"]\n---\nsubagent guidance");

			HookResult result = invoke(event(project, "cat:worker"), Map.of("PLUGIN_ROOT", plugin.toString()),
				project);

			Path rulesFile = project.resolve(".cat/sessions").resolve(AGENT_ID).resolve("rules.md");
			Path parentRulesFile = project.resolve(".cat/sessions").resolve(PARENT_ID).resolve("rules.md");
			requireThat(context(result), "context").
				startsWith("# Reading Command Output\n\nRun `" + plugin.resolve("bin/run-part") + "`.\n\n# CAT Rules\n\n").
				contains("`" + parentRulesFile + "` belongs to the agent that started you: do not read it. CAT's rules " +
					"for this session are in `" + rulesFile + "`. Read that whole file, as described above, before you plan").
				doesNotContain("subagent guidance").doesNotContain("CAT Environment");
			requireThat(Files.readString(rulesFile, UTF_8), "rules").contains("subagent guidance").
				contains("# Session Timezone\n\n").contains("The session's effective local timezone is `").
				contains("`CAT_TEMP` is `${CAT_PROJECT_ROOT}/.cat/sessions/" + AGENT_ID + "/temp`.").
				doesNotContain("# Reading Command Output");
			requireThat(Files.exists(project.resolve(".cat/sessions").resolve(PARENT_ID)), "parentDirectoryExists").isFalse();
			requireThat(result.error(), "error").isEmpty();
		}
	}

	/**
	 * Verifies that the pointer of a subagent, after its instruction to read its rules file at the start, names that
	 * file again in an instruction for after a compaction, since Codex runs no hook in a subagent's thread after it
	 * compacts the subagent's conversation.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void namesRulesFileForCompactedSubagent() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory("cat-subagent-start-"));
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			Files.writeString(Files.createDirectories(plugin.resolve("rules/codex")).resolve("read-file.md"),
				"# Reading Command Output\n");

			HookResult result = invoke(event(project, "cat:worker"), Map.of("PLUGIN_ROOT", plugin.toString()),
				project);

			String context = context(result);
			String rulesFile = "`" + project.resolve(".cat/sessions").resolve(AGENT_ID).resolve("rules.md") + "`";
			String afterStartInstruction = context.substring(context.indexOf(rulesFile) + rulesFile.length());
			requireThat(afterStartInstruction, "afterStartInstruction").contains("compacted").contains(rulesFile);
			requireThat(result.error(), "error").isEmpty();
		}
	}

	/**
	 * Verifies that the pointer of a subagent to its rules file names in full a file whose path holds
	 * {@code .cat/sessions/} twice, as the path of a project inside a CAT session directory does.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void namesExactRulesPathToSubagent() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path outer = cleanup.add(Files.createTempDirectory("cat-subagent-start-"));
			Path project = Files.createDirectories(outer.resolve(
				".cat/sessions/0d9c8b7a-6f5e-4d3c-8b2a-1f0e9d8c7b6a/slots/d01/codex/s-01/project"));
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			Files.writeString(Files.createDirectories(plugin.resolve("rules/codex")).resolve("read-file.md"),
				"# Reading Command Output\n");

			HookResult result = invoke(event(project, "cat:worker"), Map.of("PLUGIN_ROOT", plugin.toString()),
				project);

			String rulesFile = "`" + project.resolve(".cat/sessions").resolve(AGENT_ID).resolve("rules.md") + "`";
			requireThat(context(result), "context").contains(rulesFile);
		}
	}

	/**
	 * Verifies that an input without {@code agent_id} gives the subagent every rule in the response and leaves the rules
	 * file of the session's main agent unchanged, since the subagent then shares that agent's CAT session directory.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void inlinesRulesWithoutAgentId() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory("cat-subagent-start-"));
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			Files.writeString(Files.createDirectories(plugin.resolve("rules/codex")).resolve("read-file.md"),
				"# Reading Command Output\n");
			Files.writeString(Files.createDirectories(plugin.resolve("rules/common")).resolve("guidance.md"),
				"---\nagents: [\"subagents\"]\n---\nsubagent guidance");
			Path parentRulesFile = Files.createDirectories(project.resolve(".cat/sessions").resolve(PARENT_ID)).
				resolve("rules.md");
			Files.writeString(parentRulesFile, "main agent rules");
			String input = "{\"session_id\":\"" + PARENT_ID + "\",\"cwd\":" + jsonString(project) +
				",\"agent_type\":\"cat:worker\"}";

			HookResult result = invoke(input, Map.of("PLUGIN_ROOT", plugin.toString()), project);

			requireThat(context(result), "context").contains("# Reading Command Output").contains("subagent guidance");
			requireThat(context(result), "timezoneContext").contains("# Session Timezone\n\n").
				contains("The session's effective local timezone is `");
			requireThat(Files.readString(parentRulesFile, UTF_8), "parentRules").isEqualTo("main agent rules");
			requireThat(result.error(), "error").isEmpty();
		}
	}

	/**
	 * Verifies that a SubagentStart whose {@code cwd} is a folder below the project, because the agent changed folders,
	 * names the project that the rollout of the session names: the rules go in that project and no CAT folder appears
	 * in the folder below it.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void laterEventNamesTheProjectInTheRollout() throws IOException
	{
		// Requirement: R-W13
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory("cat-subagent-start-")).toRealPath();
			Path module = Files.createDirectories(project.resolve("client/common/cli"));
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			Path codexHome = cleanup.add(Files.createTempDirectory("cat-codex-home-"));
			CodexRollouts.write(codexHome, PARENT_ID, PARENT_ID, project, module);

			HookResult result = invokeAsGiven(event(module, "cat:worker"), Map.of("PLUGIN_ROOT", plugin.toString(),
				"CODEX_HOME", codexHome.toString()));

			requireThat(result.error(), "error").isEmpty();
			requireThat(project.resolve(".cat/sessions").resolve(AGENT_ID), "agentDirectory").isDirectory();
			requireThat(Files.exists(module.resolve(".cat")), "moduleCatExists").isFalse();
		}
	}

	/**
	 * Verifies that a SubagentStart whose session has no rollout is refused, naming the session and the folder
	 * searched, and that the event's {@code cwd} is not taken as the project.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void refusesSessionWithoutRollout() throws IOException
	{
		// Requirement: R-W13
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory("cat-subagent-start-")).toRealPath();
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			Path codexHome = cleanup.add(Files.createTempDirectory("cat-codex-home-"));

			HookResult result = invokeAsGiven(event(project, "cat:worker"), Map.of("PLUGIN_ROOT", plugin.toString(),
				"CODEX_HOME", codexHome.toString()));

			requireThat(result.error(), "error").contains(PARENT_ID).contains(codexHome.toString());
			requireThat(Files.exists(project.resolve(".cat")), "projectCatExists").isFalse();
		}
	}

	/**
	 * Returns a SubagentStart input of a subagent in a project directory.
	 *
	 * @param cwd the subagent's working directory
	 * @param agentType the subagent's type
	 * @return the input's JSON
	 */
	private static String event(Path cwd, String agentType)
	{
		return "{\"session_id\":\"" + PARENT_ID + "\",\"agent_id\":\"" + AGENT_ID + "\",\"cwd\":" + jsonString(cwd) +
			",\"agent_type\":\"" + agentType + "\"}";
	}

	/**
	 * Runs the SubagentStart hook with supplied input and process state. Codex has written the rollout of the parent
	 * thread, which names {@code project} as the folder that the thread started in, in the folder that
	 * {@code CODEX_HOME} names, or else in a new one, before it runs the hook.
	 *
	 * @param input the hook input
	 * @param environment the process environment
	 * @param project the folder that the session started in
	 * @return the captured standard streams
	 */
	private static HookResult invoke(String input, Map<String, String> environment, Path project)
	{
		assert input != null;
		assert environment != null;
		assert project != null;
		try (TemporaryDirectories homes = new TemporaryDirectories())
		{
			Map<String, String> recorded = new HashMap<>(environment);
			if (!recorded.containsKey("CODEX_HOME"))
				recorded.put("CODEX_HOME", homes.add(Files.createTempDirectory("cat-codex-home-")).toString());
			CodexRollouts.write(Path.of(recorded.get("CODEX_HOME")), PARENT_ID, PARENT_ID, project, project);
			return invokeAsGiven(input, recorded);
		}
		catch (IOException e)
		{
			throw new UncheckedIOException(e);
		}
	}

	/**
	 * Runs the SubagentStart hook with exactly the input and environment that it is given.
	 *
	 * @param input the hook input
	 * @param environment the process environment
	 * @return the captured standard streams
	 */
	private static HookResult invokeAsGiven(String input, Map<String, String> environment)
	{
		assert input != null;
		assert environment != null;
		ByteArrayOutputStream output = new ByteArrayOutputStream();
		ByteArrayOutputStream error = new ByteArrayOutputStream();
		Map<String, String> harnessEnvironment = new HashMap<>(environment);
		// A home folder that no test creates, outside every project directory, because a project directory that
		// contains the home folder is refused
		harnessEnvironment.putIfAbsent(Platform.current().homeVariable(),
			Path.of(System.getProperty("java.io.tmpdir"), "cat-absent-home").toString());
		CodexSubagentStartHookSecrets.getCodexSubagentStartHookAccess().run(new String[0],
			new ByteArrayInputStream(input.getBytes(UTF_8)), output, new PrintStream(error, true, UTF_8),
			harnessEnvironment, Yielding.waiting(), GitProjects.IGNORING);
		return new HookResult(output.toString(UTF_8), error.toString(UTF_8));
	}

	/**
	 * Extracts the returned SubagentStart context.
	 *
	 * @param result the captured hook result
	 * @return the additional context
	 * @throws IOException if the result is not JSON
	 */
	private static String context(HookResult result) throws IOException
	{
		assert result != null;
		try (ToolScope scope = new TestToolScope())
		{
			JsonNode envelope = scope.json().readTree(result.output());
			return envelope.at("/hookSpecificOutput/additionalContext").asString();
		}
	}

	/**
	 * Captures the hook's standard streams.
	 *
	 * @param output the standard output
	 * @param error the standard error
	 */
	private record HookResult(String output, String error)
	{
	}

	/**
	 * Returns a path as a JSON string, escaping the separators of a Windows path.
	 *
	 * @param path a path
	 * @return the JSON string, including its quotes
	 */
	private static String jsonString(Path path)
	{
		return "\"" + path.toString().replace("\\", "\\\\") + "\"";
	}
}
