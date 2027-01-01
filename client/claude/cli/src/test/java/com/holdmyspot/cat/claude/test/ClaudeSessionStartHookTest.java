package com.holdmyspot.cat.claude.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.claude.ClaudeSessionEndHook;
import com.holdmyspot.cat.claude.secrets.ClaudeSessionStartHookSecrets;
import com.holdmyspot.cat.claude.secrets.ClaudeSubagentStartHookSecrets;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.ProjectRuleLoader;
import com.holdmyspot.cat.common.SessionDirectory;
import com.holdmyspot.cat.common.SessionIgnore;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.ToolScope;
import com.holdmyspot.cat.common.WritablePathEntries;
import com.holdmyspot.cat.common.fakes.test.GitProjects;
import com.holdmyspot.cat.common.fakes.test.TestToolScope;
import com.holdmyspot.cat.claude.runner.ClaudeRunner;
import com.holdmyspot.cat.claude.runner.test.SourceHomes;
import com.holdmyspot.cat.common.runner.HarnessDependencyCaches;
import com.holdmyspot.cat.common.runner.HarnessEnvironment;
import com.holdmyspot.cat.common.runner.HarnessRunnerScope;
import com.holdmyspot.cat.common.runner.SessionRequestAccess;
import com.holdmyspot.cat.common.runner.fakes.test.TestHarnessRunnerScope;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import tools.jackson.databind.JsonNode;
import com.holdmyspot.cat.common.fakes.test.Yielding;

/**
 * Tests {@link com.holdmyspot.cat.claude.ClaudeSessionStartHook}.
 */
public final class ClaudeSessionStartHookTest
{
	private static final String SESSION_ID = "6b1f7c1e-5d0a-4c55-9a8e-2f6c0f1d2e3a";
	private static final String CAT_TEMP_RULE = "`CAT_TEMP` is `${CAT_PROJECT_ROOT}/.cat/sessions/" +
		SessionDirectory.SESSION_ID_DIRECTIVE + "/temp`.\n";

	/**
	 * Verifies delegation variables name the installed strongest implementer agent, whatever model it runs.
	 */
	@Test
	public void derivesDelegationTierFromAgent() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			Path project = cleanup.add(Files.createTempDirectory("cat-project-rules-"));
			Path agent = Files.createDirectories(plugin.resolve("agents")).
				resolve("executor-xhigh.md");
			String definition = """
				---
				model: %s
				effort: %s
				---
				Implementer guidance.
				""";
			Path lazy = Files.createDirectories(plugin.resolve("rules/include/common")).resolve("delegation.md");
			Files.writeString(lazy, "An owned finding is not an escalation to ${CAT_RULE_STRONGEST_IMPLEMENTER}.");
			Path direct = Files.createDirectories(plugin.resolve("rules/common")).resolve("delegation.md");
			Files.writeString(direct, "<!-- cat:include ../include/common/delegation.md -->");
			for (String model : List.of("opus", "alternate-model"))
			{
				String effort = "high";
				if (model.equals("alternate-model"))
					effort = "medium";
				Files.writeString(agent, definition.formatted(model, effort));
				HookResult result = invoke(cwdInput(project),
					Map.of("CLAUDE_PLUGIN_ROOT", plugin.toString()), project);
				String rules = Files.readString(referencedFile(context(result)));

				requireThat(result.error(), "error").isEmpty();
				requireThat(rules, "rules").contains("An owned finding is not an escalation to executor-xhigh.").
					contains("`${CAT_RULE_STRONGEST_IMPLEMENTER}` stands for executor-xhigh.");
			}
		}
	}

	/**
	 * Verifies Claude receives a short instruction that locates the complete main-agent rules in CAT's temporary root and
	 * requires reading that whole file rather than a searched subset.
	 */
	@Test
	public void injectsClaudeRules() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			Path project = cleanup.add(Files.createTempDirectory("cat-project-rules-"));
			write(plugin, "rules/common/common.md", "plugin common");
			write(plugin, "rules/claude/claude.md", "plugin claude");
			write(plugin, "rules/codex/codex.md", "plugin codex");
			write(project, ".cat/rules/common/common.md", "project common");
			write(project, ".cat/rules/claude/claude.md", "project claude");
			write(project, ".cat/rules/codex/codex.md", "project codex");

			HookResult result = invoke(cwdInput(project), Map.of("CLAUDE_PLUGIN_ROOT", plugin.toString()),
				project);
			String instruction = context(result);
			Path rules = referencedFile(instruction);

			requireThat(instruction, "instruction").startsWith("# CAT SessionStart Context").
				contains("Read the whole file").contains("with the Read tool").
				contains("Do not search it, list its headings, or read only part of it").doesNotContain("plugin common").
				doesNotContain("plugin claude").doesNotContain("project common").doesNotContain("project claude").
				doesNotContain("plugin codex");
			requireThat(rules, "rules").isEqualTo(project.resolve(".cat/sessions").resolve(sessionId(rules)).
				resolve("rules.md"));
			try
			{
				String completeRules = Files.readString(rules);
				requireThat(completeRules, "completeRules").contains("plugin common").contains("plugin claude").
					contains("project common").contains("project claude").doesNotContain("plugin codex");
			}
			finally
			{
				Files.deleteIfExists(rules);
			}
			requireThat(result.error(), "error").isEmpty();
		}
	}

	/**
	 * Verifies Claude injects a user rule derived from its harness configuration directory without placing it in a
	 * project.
	 */
	@Test
	public void injectsUserRulesOutsideTheProject() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			Path project = cleanup.add(Files.createTempDirectory("cat-project-rules-"));
			Path userHome = cleanup.add(Files.createTempDirectory("cat-user-home-"));
			Path configuration = userHome.resolve(".claude");
			write(userHome, ".cat/rules/common/personal.md", "personal guidance");

			HookResult result = invoke(cwdInput(project), Map.of("CLAUDE_PLUGIN_ROOT", plugin.toString(),
				"CLAUDE_CONFIG_DIR", configuration.toString(), Platform.current().homeVariable(), userHome.toString()),
				project);

			requireThat(completeContext(result), "context").contains("personal guidance");
			requireThat(result.error(), "error").isEmpty();
		}
	}

	/**
	 * Verifies a session that its runner lets start sessions of its own still receives CAT's rules.
	 */
	@Test
	public void loadsRulesWhenSessionsMayBeRequested() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			Path project = cleanup.add(Files.createTempDirectory("cat-project-rules-"));
			Path requests = cleanup.add(Files.createTempDirectory("cat-requests-"));
			write(plugin, "rules/common/rule.md", "rule");

			HookResult result = invoke(cwdInput(project), Map.of("CLAUDE_PLUGIN_ROOT", plugin.toString(),
				"CAT_SESSION_REQUESTS", requests.toString(),
				"CAT_REQUEST_SESSION", plugin.resolve("client/bin/request-session").toString()), project);

			requireThat(completeContext(result), "context").contains("rule");
			requireThat(result.error(), "error").isEmpty();
		}
	}

	/**
	 * Verifies CAT installation variables must agree with Claude's harness plugin root and cannot override it.
	 */
	@Test
	public void rejectsConflictingInstallationDirectory() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			Path conflictingPlugin = cleanup.add(Files.createTempDirectory("cat-conflicting-plugin-"));
			Path project = cleanup.add(Files.createTempDirectory("cat-project-rules-"));
			write(plugin, "rules/common/rule.md", "rule");

			HookResult matching = invoke(cwdInput(project), Map.of("CLAUDE_PLUGIN_ROOT", plugin.toString(),
				"CAT_INSTALL_DIR", plugin.toString()), project);
			HookResult conflicting = invoke(cwdInput(project), Map.of("CLAUDE_PLUGIN_ROOT", plugin.toString(),
				"CAT_INSTALL_DIR", conflictingPlugin.toString()), project);
			HookResult unsupported = invoke(cwdInput(project), Map.of("CLAUDE_PLUGIN_ROOT", plugin.toString(),
				"CAT_PROJECT_DIR", project.toString()), project);
			HookResult subagent = invokeSubagent(cwdInput(project), Map.of("CLAUDE_PLUGIN_ROOT", plugin.toString(),
				"CAT_INSTALL_DIR", conflictingPlugin.toString()), project);

			requireThat(completeContext(matching), "matchingContext").contains("rule");
			requireThat(matching.error(), "matchingError").isEmpty();
			requireRulesNotLoaded(subagent, "SubagentStart", "CAT_INSTALL_DIR conflicts with Claude CLAUDE_PLUGIN_ROOT");
			requireRulesNotLoaded(conflicting, "SessionStart",
				"CAT_INSTALL_DIR conflicts with Claude CLAUDE_PLUGIN_ROOT");
			requireThat(conflicting.error(), "conflictingError").
				contains("CAT_INSTALL_DIR conflicts with Claude CLAUDE_PLUGIN_ROOT");
			requireRulesNotLoaded(unsupported, "SessionStart", "CAT_PROJECT_DIR conflicts with Claude CLAUDE_PLUGIN_ROOT");
			requireThat(unsupported.error(), "unsupportedError").
				contains("CAT_PROJECT_DIR conflicts with Claude CLAUDE_PLUGIN_ROOT");
		}
	}

	/**
	 * Verifies a session that its runner lets request sessions still loads CAT's rules: the variables that the runner
	 * sets for those requests are not CAT installation variables that conflict with Claude's plugin root.
	 */
	@Test
	public void loadsRulesWhenSessionsAreRequestable() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			Path project = cleanup.add(Files.createTempDirectory("cat-project-rules-"));
			Path sessionFolder = cleanup.add(Files.createTempDirectory("cat-session-"));
			write(plugin, "rules/common/rule.md", "rule");
			SessionRequestAccess access = new SessionRequestAccess(sessionFolder.resolve("requests"),
				sessionFolder.resolve("responses"),
				sessionFolder.resolve("requested-results"), sessionFolder.resolve("request-session"),
				SessionRequestAccess.Shell.POSIX);
			Map<String, String> environment = new HashMap<>(access.environment());
			environment.put("CLAUDE_PLUGIN_ROOT", plugin.toString());

			HookResult result = invoke(cwdInput(project), environment, project);

			requireThat(completeContext(result), "context").contains("rule");
			requireThat(result.error(), "error").isEmpty();
		}
	}

	/**
	 * Verifies a session that a CAT runner started loads CAT's rules with no conflict message: every {@code CAT_}
	 * variable that the runner sets in the session's environment, including the class of the user's login, is
	 * accepted by the hook, and no other variable of the environment is needed.
	 */
	@Test
	public void loadsRulesInRunnerStartedSession() throws IOException
	{
		try (HarnessRunnerScope runner = new TestHarnessRunnerScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			Path project = cleanup.add(Files.createTempDirectory("cat-project-rules-"));
			Path sessionFolder = cleanup.add(Files.createTempDirectory("cat-session-"));
			write(plugin, "rules/common/rule.md", "rule");
			SessionRequestAccess access = new SessionRequestAccess(sessionFolder.resolve("requests"),
				sessionFolder.resolve("responses"),
				sessionFolder.resolve("requested-results"), sessionFolder.resolve("request-session"),
				SessionRequestAccess.Shell.POSIX);
			Map<String, String> sessionEnvironment = ClaudeRunner.processEnvironment(runner, Map.of("PATH", ""),
				HarnessDependencyCaches.NONE, sessionFolder.resolve("missing-settings.json"), sessionFolder, access,
				SourceHomes.keyHelper(sessionFolder));
			Map<String, String> environment = new HashMap<>();
			sessionEnvironment.forEach((name, value) ->
			{
				if (name.startsWith("CAT_"))
					environment.put(name, value);
			});
			requireThat(sessionEnvironment.keySet().stream().filter(name -> name.endsWith("_LOGIN")).toList(),
				"loginVariables").isEmpty();
			requireThat(environment.keySet(), "runnerVariables").containsAll(HarnessEnvironment.RUNNER_VARIABLES);
			environment.put("CLAUDE_PLUGIN_ROOT", plugin.toString());

			HookResult result = invoke(cwdInput(project), environment, project);

			requireThat(completeContext(result), "context").contains("rule");
			requireThat(result.error(), "error").isEmpty();
		}
	}

	/**
	 * Verifies SessionEnd removes the rule context owned by its session.
	 */
	@Test
	public void deletesContextWhenSessionEnds() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			Path project = cleanup.add(Files.createTempDirectory("cat-project-rules-"));
			write(plugin, "rules/common/rules.md", "rules");
			Path context = referencedFile(context(invoke(cwdInput(project),
				Map.of("CLAUDE_PLUGIN_ROOT", plugin.toString()), project)));

			String error = invokeSessionEnd("{\"session_id\":\"" + sessionId(context) + "\"}",
				Map.of("CLAUDE_PLUGIN_ROOT", plugin.toString()), project);

			requireThat(Files.exists(context), "contextExists").isFalse();
			requireThat(error, "error").isEmpty();
		}
	}

	/**
	 * Verifies one resumable session retains its context until it ends and that ending another session cannot remove it.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void preservesOtherResumableSessionContext() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			Path project = cleanup.add(Files.createTempDirectory("cat-project-rules-"));
			write(plugin, "rules/common/rules.md", "rules");
			String firstSession = UUID.randomUUID().toString();
			String secondSession = UUID.randomUUID().toString();
			Map<String, String> environment = Map.of("CLAUDE_PLUGIN_ROOT", plugin.toString());
			Path first = referencedFile(context(invoke("{\"cwd\":" + jsonString(project) + ",\"session_id\":\"" +
				firstSession + "\"}", environment, project)));
			Path second = referencedFile(context(invoke("{\"cwd\":" + jsonString(project) + ",\"session_id\":\"" +
				secondSession + "\"}", environment, project)));

			requireThat(Files.exists(first), "firstBeforeSessionEnd").isTrue();
			requireThat(Files.exists(second), "secondBeforeSessionEnd").isTrue();
			String error = invokeSessionEnd("{\"session_id\":\"" + firstSession + "\"}", environment, project);

			requireThat(Files.exists(first), "firstAfterSessionEnd").isFalse();
			requireThat(Files.exists(second), "secondAfterOtherSessionEnd").isTrue();
			requireThat(error, "error").isEmpty();
		}
	}

	/**
	 * Verifies SessionEnd also removes context owned by a subagent in its session.
	 */
	@Test
	public void deletesSubagentContextWhenSessionEnds() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			Path project = cleanup.add(Files.createTempDirectory("cat-project-rules-"));
			write(plugin, "rules/common/rules.md", "rules");
			Path context = referencedFile(context(invokeSubagent(cwdInput(project),
				Map.of("CLAUDE_PLUGIN_ROOT", plugin.toString()), project)));
			requireThat(context.getFileName().toString(), "contextName").isEqualTo("agent-test.md");
			requireThat(context.getParent().getFileName().toString(), "contextParent").isEqualTo("subagents");

			String error = invokeSessionEnd("{\"session_id\":\"" + sessionId(context.getParent()) + "\"}",
				Map.of("CLAUDE_PLUGIN_ROOT", plugin.toString()), project);

			requireThat(Files.exists(context), "contextExists").isFalse();
			requireThat(error, "error").isEmpty();
		}
	}

	/**
	 * Verifies path-scoped rules remain lazy and the hook event's directory takes precedence over configuration.
	 */
	@Test
	public void keepsRulesLazyAndPrefersHarnessCwd() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path configuredProject = cleanup.add(Files.createTempDirectory("cat-configured-project-"));
			Path harnessProject = cleanup.add(Files.createTempDirectory("cat-harness-project-"));
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			write(configuredProject, ".cat/rules/common/rule.md", "configured project");
			write(harnessProject, ".cat/rules/claude/path.md", "---\npaths: [\"*.java\"]\n---\nproject Java rule");
			write(harnessProject, ".cat/rules/claude/rule.md", "harness project");

			Path rules = referencedFile(context(invoke(cwdInput(harnessProject),
				Map.of("CLAUDE_PLUGIN_ROOT", plugin.toString()), harnessProject)));
			String context = Files.readString(rules);

			Path copy = rules.resolveSibling("rule-copies/project/claude/path.md");
			requireThat(context, "context").contains("harness project").
				contains("Load `" + copy +
					"` only when you read or edit a file inside the project `${CAT_PROJECT_ROOT}" +
					"` whose path relative to it matches [*.java].").
				doesNotContain("configured project").
				doesNotContain("project Java rule");
			requireThat(Files.readString(copy), "copy").isEqualTo("project Java rule");
		}
	}

	/**
	 * Verifies SessionStart writes the copies of the project and user rules that the rules file sends the agent to lazy
	 * load into the session directory's rule-copies folder, and that the rules file names the copies in place of the
	 * rule files.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void writesLazyRuleCopiesToSessionDirectory() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory("cat-project-rules-"));
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			write(project, ".cat/rules/common/routing.md",
				"Before building, lazy load `${CAT_PROJECT_ROOT}/.cat/rules/include/build.md`.");
			write(project, ".cat/rules/include/build.md", "---\nagents: [\"main\"]\n---\n## Design Goals\n\n" +
				"- Source only.\n\n## Guidance\n\nBuild guidance\n");
			write(project, ".cat/rules/claude/path.md", "---\npaths: [\"*.java\"]\n---\nJava guidance");
			Path copies = project.resolve(".cat/sessions").resolve(SESSION_ID).resolve("rule-copies");

			HookResult result = invoke("{\"cwd\":" + jsonString(project) + ",\"session_id\":\"" + SESSION_ID +
				"\",\"source\":\"startup\"}", Map.of("CLAUDE_PLUGIN_ROOT", plugin.toString()), project);
			String rules = Files.readString(referencedFile(context(result)));

			requireThat(result.error(), "error").isEmpty();
			requireThat(rules, "rules").contains("`" + copies.resolve("project/include/build.md") + "`").
				contains("Load `" + copies.resolve("project/claude/path.md") + "` only when you read or edit a file ").
				doesNotContain(project.resolve(".cat/rules/include/build.md").toString()).
				doesNotContain(project.resolve(".cat/rules/claude/path.md").toString());
			requireThat(Files.readString(copies.resolve("project/include/build.md")), "buildCopy").
				contains("Build guidance").doesNotContain("agents").doesNotContain("Design Goals").
				doesNotContain("Source only");
			requireThat(Files.readString(copies.resolve("project/claude/path.md")), "pathCopy").
				isEqualTo("Java guidance");
		}
	}

	/**
	 * Verifies SessionStart still writes the rules file, with every lazy rule on its own path, when the session's
	 * rule-copies folder cannot be created, and reports that failure in one line.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void writesRulesFileWithoutRuleCopies() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory("cat-project-rules-"));
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			write(project, ".cat/rules/common/routing.md",
				"Before building, lazy load `${CAT_PROJECT_ROOT}/.cat/rules/include/build.md`.");
			write(project, ".cat/rules/include/build.md", "Build guidance");
			write(project, ".cat/rules/claude/path.md", "---\npaths: [\"*.java\"]\n---\nJava guidance");
			Path directory = project.resolve(".cat/sessions").resolve(SESSION_ID);
			// A regular file where the rule-copies folder belongs
			Path copies = write(directory, "rule-copies", "Not a folder");

			HookResult result = invoke("{\"cwd\":" + jsonString(project) + ",\"session_id\":\"" + SESSION_ID +
				"\",\"source\":\"startup\"}", Map.of("CLAUDE_PLUGIN_ROOT", plugin.toString()), project);
			String rules = Files.readString(referencedFile(context(result)));

			requireThat(directory.resolve("rules.md"), "rulesFile").isRegularFile();
			requireThat(rules, "rules").contains("lazy load `${CAT_PROJECT_ROOT}/.cat/rules/include/build.md`.").
				contains("Load `" + project.resolve(".cat/rules/claude/path.md") + "` only when you read or edit a file ").
				doesNotContain(copies.toString());
			requireThat(result.error().strip().lines().toList(), "errorLines").size().isEqualTo(1);
			requireThat(result.error(), "error").contains(copies.toString());
		}
	}

	/**
	 * Verifies SubagentStart still writes the subagent's rules file, with every lazy rule on its own path, when the
	 * rule-copies folder that the subagent shares with its parent session cannot be created, and reports that failure in
	 * one line.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void writesSubagentRulesFileWithoutRuleCopies() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory("cat-project-rules-"));
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			write(project, ".cat/rules/common/routing.md",
				"Before building, lazy load `${CAT_PROJECT_ROOT}/.cat/rules/include/build.md`.");
			write(project, ".cat/rules/include/build.md", "Build guidance");
			Path directory = project.resolve(".cat/sessions").resolve(SESSION_ID);
			// A regular file where the rule-copies folder belongs
			Path copies = write(directory, "rule-copies", "Not a folder");

			HookResult result = invokeSubagent("{\"cwd\":" + jsonString(project) + ",\"session_id\":\"" + SESSION_ID +
				"\",\"agent_id\":\"a1b2c3\"}", Map.of("CLAUDE_PLUGIN_ROOT", plugin.toString()), project);
			String rules = Files.readString(referencedFile(context(result)));

			requireThat(rules, "rules").contains("lazy load `${CAT_PROJECT_ROOT}/.cat/rules/include/build.md`.").
				doesNotContain(copies.toString());
			requireThat(result.error().strip().lines().toList(), "errorLines").size().isEqualTo(1);
			requireThat(result.error(), "error").contains(copies.toString());
		}
	}

	/**
	 * Verifies a subagent shares its parent session's rule-copies folder, whose subagent rules file names those
	 * copies, and that SubagentStart leaves every copy in the folder, including one that no rule names any more.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void pointsSubagentAtSharedRuleCopies() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory("cat-project-rules-"));
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			write(project, ".cat/rules/common/routing.md",
				"Before building, lazy load `${CAT_PROJECT_ROOT}/.cat/rules/include/build.md`.");
			write(project, ".cat/rules/include/build.md", "Build guidance");
			Path copies = project.resolve(".cat/sessions").resolve(SESSION_ID).resolve("rule-copies");
			Map<String, String> environment = Map.of("CLAUDE_PLUGIN_ROOT", plugin.toString());
			invoke("{\"cwd\":" + jsonString(project) + ",\"session_id\":\"" + SESSION_ID + "\",\"source\":\"startup\"}",
				environment, project);
			write(copies, "project/include/stale.md", "A copy that no rule names");

			HookResult result = invokeSubagent("{\"cwd\":" + jsonString(project) + ",\"session_id\":\"" + SESSION_ID +
				"\",\"agent_id\":\"a1b2c3\"}", environment, project);
			String rules = Files.readString(referencedFile(context(result)));

			requireThat(result.error(), "error").isEmpty();
			requireThat(rules, "rules").contains("`" + copies.resolve("project/include/build.md") + "`").
				doesNotContain(project.resolve(".cat/rules/include/build.md").toString());
			requireThat(Files.readString(copies.resolve("project/include/build.md")), "buildCopy").
				isEqualTo("Build guidance");
			requireThat(Files.readString(copies.resolve("project/include/stale.md")), "staleCopy").
				isEqualTo("A copy that no rule names");
		}
	}

	/**
	 * Verifies SessionEnd deletes the session's rule-copies folder with its rules files and keeps the session's
	 * {@code temp} directory.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void deletesRuleCopiesWhenSessionEnds() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory("cat-project-rules-"));
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			write(project, ".cat/rules/common/routing.md",
				"Before building, lazy load `${CAT_PROJECT_ROOT}/.cat/rules/include/build.md`.");
			write(project, ".cat/rules/include/build.md", "Build guidance");
			Path directory = project.resolve(".cat/sessions").resolve(SESSION_ID);
			Map<String, String> environment = Map.of("CLAUDE_PLUGIN_ROOT", plugin.toString());
			invoke("{\"cwd\":" + jsonString(project) + ",\"session_id\":\"" + SESSION_ID + "\",\"source\":\"startup\"}",
				environment, project);
			requireThat(directory.resolve("rule-copies/project/include/build.md"), "copyBeforeSessionEnd").
				isRegularFile();

			String error = invokeSessionEnd("{\"session_id\":\"" + SESSION_ID + "\"}", environment, project);

			requireThat(error, "error").isEmpty();
			requireThat(Files.exists(directory.resolve("rule-copies")), "copiesExist").isFalse();
			requireThat(Files.exists(directory.resolve("rules.md")), "rulesExist").isFalse();
			requireThat(directory.resolve("temp"), "temp").isDirectory();
		}
	}

	/**
	 * Verifies the harness SubagentStart hook injects only rules addressed to the spawned agent type.
	 */
	@Test
	public void injectsRulesForSubagentAudience() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory("cat-project-rules-"));
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			write(plugin, "rules/common/main.md", "---\nagents: [\"main\"]\n---\nmain guidance");
			write(plugin, "rules/common/subagents.md", "---\nagents: [\"subagents\"]\n---\nsubagent guidance");
			write(plugin, "rules/common/reviewer.md", "---\nagents: [\"cat:reviewer\"]\n---\nreviewer guidance");

			String reviewer = completeContext(invokeSubagent("{\"cwd\":" + jsonString(project) +
				",\"agent_type\":\"cat:reviewer\"}", Map.of("CLAUDE_PLUGIN_ROOT", plugin.toString()), project));
			String explorer = completeContext(invokeSubagent("{\"cwd\":" + jsonString(project) +
				",\"agent_type\":\"Explore\"}", Map.of("CLAUDE_PLUGIN_ROOT", plugin.toString()), project));

			requireThat(reviewer, "reviewer").contains("subagent guidance").contains("reviewer guidance").
				doesNotContain("main guidance");
			requireThat(explorer, "explorer").contains("subagent guidance").doesNotContain("reviewer guidance").
				doesNotContain("main guidance");
		}
	}

	/**
	 * Verifies Claude receives bundled lazy rule paths below the {@code ${CAT_PLUGIN_ROOT}} notation, which its skill
	 * environment rule resolves, instead of absolute paths or references relative to removed rule sources.
	 */
	@Test
	public void resolvesBundledLazyRuleReferences() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory("cat-project-rules-"));
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			Path lazyRule = plugin.resolve("rules/include/java/javadoc.md");
			write(plugin, "rules/common/rule-routing.md", "Before editing Java, lazy load `../include/java/javadoc.md`.\n");
			write(plugin, "rules/include/java/javadoc.md", "Javadoc guidance\n");

			String context = completeContext(invoke(cwdInput(project),
				Map.of("CLAUDE_PLUGIN_ROOT", plugin.toString()), project));

			requireThat(context, "context").contains("`${CAT_PLUGIN_ROOT}/rules/include/java/javadoc.md`").
				doesNotContain(lazyRule.toString()).doesNotContain("`../include/java/javadoc.md`");
		}
	}

	/**
	 * Verifies the hook creates the session's CAT session directory in the directory that the session runs in, which the
	 * injected rules name as the project directory, even when an enclosing directory is a CAT project, and that it no
	 * longer creates the shared temporary directory.
	 */
	@Test
	public void createsSessionDirectoryInLaunchDirectory() throws IOException
	{
		// Requirement: R-W13
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path parent = cleanup.add(Files.createTempDirectory("cat-project-rules-"));
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			Files.createDirectories(parent.resolve(".cat"));
			Path session = Files.createDirectories(parent.resolve("module"));

			HookResult result = invoke("{\"cwd\":" + jsonString(session) + ",\"session_id\":\"" + SESSION_ID + "\"}",
				Map.of("CLAUDE_PLUGIN_ROOT", plugin.toString()), session);

			requireThat(result.error(), "error").isEmpty();
			requireThat(session.resolve(".cat/sessions/" + SESSION_ID + "/temp"), "catTemp").isDirectory();
			requireThat(Files.exists(session.resolve(".cat/work/temp")), "sharedTempExists").isFalse();
			requireThat(Files.exists(parent.resolve(".cat/sessions")), "parentSessionsRootExists").isFalse();
		}
	}

	/**
	 * Verifies SessionStart writes the main agent's rules to the CAT session directory that the input's
	 * {@code session_id} names, creates its {@code temp} directory and marker, and states that directory as
	 * {@code CAT_TEMP} in the rules.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void writesRulesToSessionDirectory() throws IOException
	{
		// Requirement: R-W13
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory("cat-project-rules-"));
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			Path configuration = project.resolve("claude-configuration");
			write(plugin, "rules/claude/cat-env.md", CAT_TEMP_RULE);
			Path directory = project.resolve(".cat/sessions").resolve(SESSION_ID);

			HookResult result = invoke("{\"cwd\":" + jsonString(project) + ",\"session_id\":\"" + SESSION_ID +
				"\",\"source\":\"startup\"}", Map.of("CLAUDE_PLUGIN_ROOT", plugin.toString(), "CLAUDE_CONFIG_DIR",
				configuration.toString()), project);
			Path rules = referencedFile(context(result));

			requireThat(result.error(), "error").isEmpty();
			requireThat(rules, "rules").isEqualTo(directory.resolve("rules.md"));
			requireThat(directory.resolve("temp"), "temp").isDirectory();
			requireThat(Files.readString(rules), "rulesContent").
				contains("`CAT_TEMP` is `${CAT_PROJECT_ROOT}/.cat/sessions/" + SESSION_ID + "/temp`.");
			try (ToolScope scope = new TestToolScope())
			{
				JsonNode marker = scope.json().readTree(Files.readString(directory.resolve("session.json")));
				requireThat(marker.path("harness").asString(), "harness").isEqualTo("claude");
				requireThat(marker.path("configuration_directory").asString(), "configurationDirectory").
					isEqualTo(configuration.toString());
				requireThat(marker.path("transcripts").get(0).asString(), "transcript").
					isEqualTo("projects/*/" + SESSION_ID + ".jsonl");
			}
		}
	}

	/**
	 * Verifies SubagentStart writes a subagent's rules to its own file in the CAT session directory of the parent
	 * session, whose ID the input's {@code session_id} carries, and states that directory as {@code CAT_TEMP} and the
	 * effective local timezone in the rules.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void writesSubagentRulesToSessionDirectory() throws IOException
	{
		// Requirement: R-W13
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory("cat-project-rules-"));
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			write(plugin, "rules/claude/cat-env.md", CAT_TEMP_RULE);
			Path directory = project.resolve(".cat/sessions").resolve(SESSION_ID);

			HookResult result = invokeSubagent("{\"cwd\":" + jsonString(project) + ",\"session_id\":\"" + SESSION_ID +
				"\",\"agent_id\":\"a1b2c3\"}", Map.of("CLAUDE_PLUGIN_ROOT", plugin.toString()), project);
			Path rules = referencedFile(context(result));

			requireThat(result.error(), "error").isEmpty();
			requireThat(rules, "rules").isEqualTo(directory.resolve("subagents/a1b2c3.md"));
			requireThat(Files.readString(rules), "subagentTimezone").contains("# Session Timezone\n\n").
				contains("The session's effective local timezone is `");
			requireThat(directory.resolve("session.json"), "marker").isRegularFile();
			requireThat(Files.readString(rules), "rulesContent").
				contains("`CAT_TEMP` is `${CAT_PROJECT_ROOT}/.cat/sessions/" + SESSION_ID + "/temp`.");
		}
	}

	/**
	 * Verifies that a SessionStart after a compaction, whose {@code source} is {@code compact}, gives the main agent an
	 * instruction of its own that names the same rules file, while a SessionStart at startup, on resume, or after
	 * {@code /clear} gives the instruction that a new session receives.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void givesCompactedSessionItsOwnInstruction() throws IOException
	{
		// Requirement: R-I223
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory("cat-project-rules-"));
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			write(plugin, "rules/common/rule.md", "plugin rule");
			Map<String, String> environment = Map.of("CLAUDE_PLUGIN_ROOT", plugin.toString());
			String input = "{\"cwd\":" + jsonString(project) + ",\"session_id\":\"" + SESSION_ID + "\",\"source\":\"";

			String startup = context(invoke(input + "startup\"}", environment, project));
			String resume = context(invoke(input + "resume\"}", environment, project));
			String clear = context(invoke(input + "clear\"}", environment, project));
			String compact = context(invoke(input + "compact\"}", environment, project));

			requireThat(resume, "resume").isEqualTo(startup);
			requireThat(clear, "clear").isEqualTo(startup);
			requireThat(compact, "compact").isNotEqualTo(startup);
			requireThat(referencedFile(compact), "compactRules").isEqualTo(referencedFile(startup));
			requireThat(Files.readString(referencedFile(compact)), "rulesContent").contains("plugin rule");
		}
	}

	/**
	 * Verifies that each instruction to read the rules file, at the start of a session and after a compaction, names in
	 * full a file whose path holds {@code .cat/sessions/} twice, as the path of a project inside a CAT session directory
	 * does.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void namesExactRulesPath() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path outer = cleanup.add(Files.createTempDirectory("cat-project-rules-"));
			Path project = Files.createDirectories(outer.resolve(
				".cat/sessions/0d9c8b7a-6f5e-4d3c-8b2a-1f0e9d8c7b6a/slots/d01/claude/s-01/project"));
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			write(plugin, "rules/common/rule.md", "plugin rule");
			Map<String, String> environment = Map.of("CLAUDE_PLUGIN_ROOT", plugin.toString());
			String input = "{\"cwd\":" + jsonString(project) + ",\"session_id\":\"" + SESSION_ID + "\",\"source\":\"";

			String startup = context(invoke(input + "startup\"}", environment, project));
			String compact = context(invoke(input + "compact\"}", environment, project));

			String rulesFile = "`" + project.resolve(".cat/sessions").resolve(SESSION_ID).resolve("rules.md") + "`";
			for (String instruction : List.of(startup, compact))
				requireThat(instruction, "instruction").contains(rulesFile);
		}
	}

	/**
	 * Verifies that a SessionStart after a subagent's compaction, whose input carries the subagent's {@code agent_id},
	 * points the subagent at its own rules file, rewritten with the rules addressed to its agent type, and leaves the
	 * main agent's rules file as the main agent's SessionStart wrote it.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void pointsCompactedSubagentAtOwnRules() throws IOException
	{
		// Requirement: R-I223
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory("cat-project-rules-"));
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			write(plugin, "rules/common/main.md", "---\nagents: [\"main\"]\n---\nfirst main guidance");
			write(plugin, "rules/common/subagents.md", "---\nagents: [\"subagents\"]\n---\nsubagent guidance");
			Map<String, String> environment = Map.of("CLAUDE_PLUGIN_ROOT", plugin.toString());
			Path directory = project.resolve(".cat/sessions").resolve(SESSION_ID);
			String input = "{\"cwd\":" + jsonString(project) + ",\"session_id\":\"" + SESSION_ID + "\",\"source\":\"";
			Path mainRules = referencedFile(context(invoke(input + "startup\"}", environment, project)));
			// The rules change while the main agent keeps the file that its SessionStart wrote
			write(plugin, "rules/common/main.md", "---\nagents: [\"main\"]\n---\nsecond main guidance");

			HookResult result = invoke(input + "compact\",\"agent_id\":\"a1b2c3\",\"agent_type\":\"Explore\"}",
				environment, project);
			Path rules = referencedFile(context(result));

			requireThat(result.error(), "error").isEmpty();
			requireThat(rules, "rules").isEqualTo(directory.resolve("subagents/a1b2c3.md"));
			requireThat(Files.readString(rules), "subagentRules").contains("subagent guidance").
				doesNotContain("main guidance");
			requireThat(Files.readString(mainRules), "mainRules").contains("first main guidance").
				doesNotContain("second main guidance");
		}
	}

	/**
	 * Verifies SessionStart refuses a {@code session_id} that is not a UUID in canonical form without writing rules or a
	 * CAT session directory.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void refusesNonCanonicalSessionId() throws IOException
	{
		// Requirement: R-W13
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory("cat-project-rules-"));
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));

			HookResult result = invoke("{\"cwd\":" + jsonString(project) + ",\"session_id\":\"" +
				SESSION_ID.toUpperCase(Locale.ROOT) + "\"}", Map.of("CLAUDE_PLUGIN_ROOT", plugin.toString()), project);

			requireRulesNotLoaded(result, "SessionStart", "not a UUID in canonical form");
			requireThat(result.error(), "error").contains("not a UUID in canonical form");
			requireThat(Files.exists(project.resolve(".cat/sessions")), "sessionsRootExists").isFalse();
		}
	}

	/**
	 * Verifies that SessionStart and SubagentStart refuse a session whose project folder is the user's home folder:
	 * each injects no rules and creates no CAT session directory in the home folder, reports the refusal on stderr,
	 * shows the user why through {@code systemMessage}, and tells the agent through {@code additionalContext} that CAT
	 * is not active in this session, why, and that the user should open a folder below the home folder.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void refusesHomeFolderProject() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories(); ToolScope scope = new TestToolScope())
		{
			Path home = cleanup.add(Files.createTempDirectory("cat-home-"));
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			Map<String, String> environment = Map.of("CLAUDE_PLUGIN_ROOT", plugin.toString(),
				Platform.current().homeVariable(), home.toString());
			String input = "{\"cwd\":" + jsonString(home) + ",\"session_id\":\"" + SESSION_ID;

			HookResult session = invoke(input + "\"}", environment, home);
			HookResult subagent = invokeSubagent(input + "\",\"agent_id\":\"a1b2c3\"}", environment, home);

			for (Map.Entry<String, HookResult> event : Map.of("SessionStart", session, "SubagentStart", subagent).
				entrySet())
			{
				HookResult result = event.getValue();
				requireThat(result.error(), "error").contains("CAT " + event.getKey() + ": ").
					contains("cannot be a CAT project");
				JsonNode response = scope.json().readTree(result.output());
				requireThat(response.path("systemMessage").asString(), "systemMessage").
					contains("CAT is not active in this session").contains(home.toString()).
					contains("cannot be a CAT project").contains("Open a folder below the home folder");
				JsonNode specific = response.path("hookSpecificOutput");
				requireThat(specific.path("hookEventName").asString(), "hookEventName").isEqualTo(event.getKey());
				requireThat(specific.path("additionalContext").asString(), "additionalContext").
					contains("CAT is not active in this session").contains(home.toString()).
					contains("cannot be a CAT project").contains("The user should open a folder below the home folder");
			}
			requireThat(Files.exists(home.resolve(".cat/sessions")), "sessionsRootExists").isFalse();
		}
	}

	/**
	 * Verifies SessionStart removes the CAT session directory of another session whose marker is older than a day and
	 * whose transcript the configuration directory no longer holds, and keeps the directory of a session whose transcript
	 * remains.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void sweepsGoneSessions() throws IOException
	{
		// Requirement: R-W13
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory("cat-project-rules-"));
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			Path configuration = project.resolve("claude-configuration");
			String gone = "11111111-1111-4111-8111-111111111111";
			String kept = "22222222-2222-4222-8222-222222222222";
			write(configuration, "projects/-project/" + kept + ".jsonl", "{}\n");
			Path goneDirectory = writeOldMarker(project, gone, configuration);
			Path keptDirectory = writeOldMarker(project, kept, configuration);

			HookResult result = invoke("{\"cwd\":" + jsonString(project) + ",\"session_id\":\"" + SESSION_ID +
				"\",\"source\":\"resume\"}", Map.of("CLAUDE_PLUGIN_ROOT", plugin.toString(), "CLAUDE_CONFIG_DIR",
				configuration.toString()), project);

			requireThat(result.error(), "error").isEmpty();
			requireThat(Files.exists(goneDirectory), "goneExists").isFalse();
			requireThat(keptDirectory, "keptDirectory").isDirectory();
			requireThat(project.resolve(".cat/sessions").resolve(SESSION_ID), "ownDirectory").isDirectory();
		}
	}

	/**
	 * Returns the {@code source} values of a SessionStart.
	 *
	 * @return one row per source
	 */
	@DataProvider
	public static Object[][] sources()
	{
		return new Object[][] {{"startup"}, {"resume"}};
	}

	/**
	 * Verifies SessionStart leaves a folder below {@code .cat/work} as it is, including one that a session ID names and
	 * that holds a marker, and does not move it to {@code .cat/sessions}.
	 *
	 * @param source the SessionStart source
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test(dataProvider = "sources")
	public void leavesWorkFolderAlone(String source) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory("cat-project-rules-"));
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			Path configuration = project.resolve("claude-configuration");
			String other = "33333333-3333-4333-8333-333333333333";
			Path folder = Files.createDirectories(project.resolve(".cat/work/" + other + "/temp")).getParent();
			Files.writeString(folder.resolve("session.json"), "{\"harness\":\"claude\"}", UTF_8);

			HookResult result = invoke("{\"cwd\":" + jsonString(project) + ",\"session_id\":\"" + SESSION_ID +
				"\",\"source\":\"" + source + "\"}", Map.of("CLAUDE_PLUGIN_ROOT", plugin.toString(), "CLAUDE_CONFIG_DIR",
				configuration.toString()), project);

			requireThat(result.error(), "error").isEmpty();
			requireThat(Files.readString(folder.resolve("session.json"), UTF_8), "marker").
				isEqualTo("{\"harness\":\"claude\"}");
			requireThat(folder.resolve("temp"), "temp").isDirectory();
			requireThat(Files.exists(project.resolve(".cat/sessions/" + other)), "moved").isFalse();
		}
	}

	/**
	 * Verifies that the directory Claude started in stays the project directory after the agent changes into a
	 * subdirectory, so the hooks neither write a context file into the subdirectory nor miss it when the session ends.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void keepsLaunchDirectoryAfterCd() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory("cat-project-rules-"));
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			write(project, ".cat/rules/common/rule.md", "launch project");
			Path module = Files.createDirectories(project.resolve("module"));
			Map<String, String> environment = Map.of("CLAUDE_PLUGIN_ROOT", plugin.toString(),
				"CLAUDE_PROJECT_DIR", project.toString());

			HookResult result = invoke(cwdInput(module), environment, module);
			Path context = referencedFile(context(result));

			requireThat(result.error(), "error").isEmpty();
			requireThat(Files.readString(context), "context").contains("launch project");
			requireThat(context.startsWith(project.resolve(".cat/sessions")), "contextInLaunchDirectory").isTrue();
			requireThat(Files.exists(module.resolve(".cat")), "moduleCatExists").isFalse();

			String error = invokeSessionEnd("{\"cwd\":" + jsonString(module) + ",\"session_id\":\"" + sessionId(context) +
				"\"}",
				environment, module);

			requireThat(error, "sessionEndError").isEmpty();
			requireThat(Files.exists(context), "contextExists").isFalse();
		}
	}

	/**
	 * Verifies that a SessionStart that fires before Claude Code has written the session's transcript takes the project
	 * from {@code CLAUDE_PROJECT_DIR}, the folder that Claude Code started in, not from the event's {@code cwd}, and
	 * creates the session's CAT directory there.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void startBeforeTranscriptUsesProjectDir() throws IOException
	{
		// Requirement: R-W13
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory("cat-project-rules-")).toRealPath();
			Path elsewhere = cleanup.add(Files.createTempDirectory("cat-elsewhere-")).toRealPath();
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			Path configuration = cleanup.add(Files.createTempDirectory("cat-claude-config-"));

			HookResult result = invokeAsGiven("{\"cwd\":" + jsonString(elsewhere) + ",\"session_id\":\"" + SESSION_ID +
				"\"}", Map.of("CLAUDE_PLUGIN_ROOT", plugin.toString(), "CLAUDE_PROJECT_DIR", project.toString(),
				"CLAUDE_CONFIG_DIR", configuration.toString()));

			requireThat(result.error(), "error").isEmpty();
			Path context = referencedFile(context(result));
			requireThat(context.startsWith(project.resolve(".cat/sessions").resolve(SESSION_ID)), "inProject").isTrue();
			requireThat(Files.exists(elsewhere.resolve(".cat")), "elsewhereCatExists").isFalse();
		}
	}

	/**
	 * Verifies that a SessionStart that Claude Code gives no {@code CLAUDE_PROJECT_DIR}, before the session's
	 * transcript exists, is refused, naming the session and the folder searched, and that the event's {@code cwd} is
	 * not taken as the project.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void startWithoutProjectDirOrRecordIsRefused() throws IOException
	{
		// Requirement: R-W13
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path elsewhere = cleanup.add(Files.createTempDirectory("cat-elsewhere-")).toRealPath();
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			Path configuration = cleanup.add(Files.createTempDirectory("cat-claude-config-"));

			HookResult result = invokeAsGiven("{\"cwd\":" + jsonString(elsewhere) + ",\"session_id\":\"" + SESSION_ID +
				"\"}", Map.of("CLAUDE_PLUGIN_ROOT", plugin.toString(), "CLAUDE_CONFIG_DIR", configuration.toString()));

			requireRulesNotLoaded(result, "SessionStart", configuration.toString());
			requireThat(result.error(), "error").contains(SESSION_ID).contains(configuration.toString());
			requireThat(Files.exists(elsewhere.resolve(".cat")), "elsewhereCatExists").isFalse();
		}
	}

	/**
	 * Verifies that the events that follow a SessionStart name the project that the session's transcript names, though
	 * the {@code cwd} of each is a folder below the project, and that none of them creates a CAT folder in that folder.
	 * The SessionEnd removes the context that the SessionStart wrote, and a SubagentStart writes its rules in the
	 * project.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void laterEventsNameTheProjectInTheTranscript() throws IOException
	{
		// Requirement: R-W13
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory("cat-project-rules-")).toRealPath();
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			Path configuration = cleanup.add(Files.createTempDirectory("cat-claude-config-"));
			Path module = Files.createDirectories(project.resolve("client/common/cli"));
			copyBundledRules(plugin);
			Map<String, String> started = Map.of("CLAUDE_PLUGIN_ROOT", plugin.toString(), "CLAUDE_PROJECT_DIR",
				project.toString(), "CLAUDE_CONFIG_DIR", configuration.toString());
			Map<String, String> later = Map.of("CLAUDE_PLUGIN_ROOT", plugin.toString(),
				"CLAUDE_CONFIG_DIR", configuration.toString());
			String startInput = "{\"cwd\":" + jsonString(project) + ",\"session_id\":\"" + SESSION_ID + "\"}";
			String laterInput = "{\"cwd\":" + jsonString(module) + ",\"session_id\":\"" + SESSION_ID + "\"}";
			Path context = referencedFile(context(invokeAsGiven(startInput, started)));
			ClaudeTranscripts.write(configuration, SESSION_ID, project, module);

			HookResult subagent = invokeSubagent(laterInput.replace("}", ",\"agent_id\":\"a1b2c3\"}"), later);
			requireThat(subagent.error(), "subagentError").isEmpty();
			requireThat(referencedFile(context(subagent)).startsWith(project.resolve(".cat/sessions")),
				"subagentInProject").isTrue();
			String error = invokeSessionEndAsGiven(laterInput, later);

			requireThat(error, "sessionEndError").isEmpty();
			requireThat(Files.exists(context), "contextExists").isFalse();
			requireThat(Files.exists(module.resolve(".cat")), "moduleCatExists").isFalse();
		}
	}

	/**
	 * Verifies that a later event of a session whose transcript is missing is refused, naming the session, and does not
	 * take the event's {@code cwd} as the project: the SessionEnd leaves the context that the SessionStart wrote.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void laterEventWithoutTranscriptIsRefused() throws IOException
	{
		// Requirement: R-W13
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory("cat-project-rules-")).toRealPath();
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			Path configuration = cleanup.add(Files.createTempDirectory("cat-claude-config-"));
			Map<String, String> started = Map.of("CLAUDE_PLUGIN_ROOT", plugin.toString(), "CLAUDE_PROJECT_DIR",
				project.toString(), "CLAUDE_CONFIG_DIR", configuration.toString());
			Path context = referencedFile(context(invokeAsGiven("{\"cwd\":" + jsonString(project) +
				",\"session_id\":\"" + SESSION_ID + "\"}", started)));

			String error = invokeSessionEndAsGiven("{\"cwd\":" + jsonString(project) + ",\"session_id\":\"" + SESSION_ID +
				"\"}", Map.of("CLAUDE_PLUGIN_ROOT", plugin.toString(), "CLAUDE_CONFIG_DIR", configuration.toString()));

			requireThat(error, "error").contains(SESSION_ID).contains(configuration.toString());
			requireThat(Files.exists(context), "contextExists").isTrue();
		}
	}

	/**
	 * Verifies that the bundled Claude rules that SessionStart writes state the directory Claude started in, and that
	 * directory's session temporary directory, as literal paths, even when the hook runs in a subdirectory that the
	 * agent changed into, so the agent never takes either directory from its own working directory.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void statesLaunchDirectoryInSessionRules() throws IOException
	{
		// Requirement: R-W13
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory("cat-project-rules-")).toAbsolutePath().normalize();
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			copyBundledRules(plugin);
			Path module = Files.createDirectories(project.resolve("module"));

			HookResult result = invoke("{\"cwd\":" + jsonString(module) + ",\"session_id\":\"" + SESSION_ID + "\"}",
				Map.of("CLAUDE_PLUGIN_ROOT", plugin.toString(), "CLAUDE_PROJECT_DIR", project.toString()), module);

			requireThat(result.error(), "error").isEmpty();
			assertStatesProjectDirectories(Files.readString(referencedFile(context(result))), project, module);
		}
	}

	/**
	 * Verifies that the bundled Claude rules that SessionStart writes state the user rule directory as a literal path
	 * when the user has one, and do not mention it when the user has none.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void statesUserRulesInSessionRules() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory("cat-project-rules-")).toAbsolutePath().normalize();
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			Path userHome = cleanup.add(Files.createTempDirectory("cat-user-home-")).toAbsolutePath().normalize();
			Path emptyHome = cleanup.add(Files.createTempDirectory("cat-empty-home-"));
			copyBundledRules(plugin);
			write(userHome, ".cat/rules/common/personal.md", "personal guidance");
			String homeVariable = Platform.current().homeVariable();

			String withUserRules = completeContext(invoke(cwdInput(project), Map.of("CLAUDE_PLUGIN_ROOT",
				plugin.toString(), "CLAUDE_CONFIG_DIR", userHome.resolve(".claude").toString(), homeVariable,
				userHome.toString()), project));
			String withoutUserRules = completeContext(invoke(cwdInput(project), Map.of("CLAUDE_PLUGIN_ROOT",
				plugin.toString(), "CLAUDE_CONFIG_DIR", emptyHome.resolve(".claude").toString(), homeVariable,
				emptyHome.toString()), project));

			requireThat(withUserRules, "withUserRules").
				contains("`CAT_USER_RULES` is `" + userHome.resolve(".cat/rules") + "`").
				doesNotContain(ProjectRuleLoader.USER_RULES_DIRECTIVE);
			requireThat(withoutUserRules, "withoutUserRules").doesNotContain("CAT_USER_RULES").
				doesNotContain(ProjectRuleLoader.USER_RULES_DIRECTIVE).contains("`CAT_PROJECT_ROOT` is `" + project + "`");
		}
	}

	/**
	 * Verifies that SessionStart shows the user, rather than the agent, a warning naming a project rule's reference
	 * relative to its own directory and its replacement, still delivers the rule, and shows no warning without one.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void warnsUserAboutRelativeRuleReference() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories(); ToolScope scope = new TestToolScope())
		{
			Path project = cleanup.add(Files.createTempDirectory("cat-project-rules-")).toAbsolutePath().normalize();
			Path cleanProject = cleanup.add(Files.createTempDirectory("cat-clean-rules-")).toAbsolutePath().normalize();
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			copyBundledRules(plugin);
			write(project, ".cat/rules/common/team.md", "# Team\n\nBefore building, load `../include/build.md`.\n");
			write(project, ".cat/rules/include/build.md", "Build guidance");
			write(cleanProject, ".cat/rules/common/team.md", "# Team\n\nFor example, `docs/example.md`.\n");

			HookResult warned = invoke(cwdInput(project), Map.of("CLAUDE_PLUGIN_ROOT", plugin.toString(),
				"CLAUDE_CONFIG_DIR", project.resolve(".claude").toString()), project);
			HookResult clean = invoke(cwdInput(cleanProject), Map.of("CLAUDE_PLUGIN_ROOT", plugin.toString(),
				"CLAUDE_CONFIG_DIR", cleanProject.resolve(".claude").toString()), cleanProject);

			JsonNode warnedEnvelope = scope.json().readTree(warned.output());
			String rules = completeContext(warned);
			Path listFile = project.resolve(".cat/sessions").resolve(sessionId(referencedFile(context(warned)))).
				resolve("relative-rule-references.md");
			requireThat(warnedEnvelope.path("systemMessage").asString(), "systemMessage").
				contains(project.resolve(".cat/rules/common/team.md") + ":3: `../include/build.md`").
				contains("`${CAT_PROJECT_ROOT}/.cat/rules/include/build.md`").
				contains("Replace each rule reference listed in `" + listFile + "` with the form shown for it.");
			requireThat(Files.readString(listFile, UTF_8), "list").
				contains(project.resolve(".cat/rules/common/team.md") + ":3: `../include/build.md`");
			requireThat(rules, "rules").contains("Before building, load").
				doesNotContain("relative to the rule's own directory");
			requireThat(scope.json().readTree(clean.output()).has("systemMessage"), "clean.hasSystemMessage").
				isFalse();
		}
	}

	/**
	 * Verifies that the SessionStart that creates the session's CAT session directory in a project where Git does not
	 * ignore it adds CAT's lines to the project's {@code .gitignore} and tells the user through {@code systemMessage},
	 * which Claude Code shows the user, and that a later SessionStart of the same session says nothing about it.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void tellsUserAboutAddedIgnoreLines() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories(); ToolScope scope = new TestToolScope())
		{
			Path project = cleanup.add(Files.createTempDirectory("cat-project-rules-")).toAbsolutePath().normalize();
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			copyBundledRules(plugin);
			Map<String, String> environment = Map.of("CLAUDE_PLUGIN_ROOT", plugin.toString(), "CLAUDE_CONFIG_DIR",
				project.resolve(".claude").toString());
			String input = "{\"cwd\":" + jsonString(project) + ",\"session_id\":\"" + SESSION_ID + "\"}";

			HookResult first = invoke(new String[0], input, environment, project, GitProjects.NOT_IGNORING);
			HookResult second = invoke(new String[0], input, environment, project, GitProjects.NOT_IGNORING);

			requireThat(scope.json().readTree(first.output()).path("systemMessage").asString(), "systemMessage").
				contains("CAT added /.cat/sessions/ to " + project.resolve(".gitignore")).
				contains("Commit the change when convenient.");
			requireThat(Files.readString(project.resolve(".gitignore"), UTF_8), "gitignore").
				isEqualTo("# Per-session files of the CAT plugin for Claude Code and Codex " +
					"(https://github.com/holdmyspot-com/cat)\n/.cat/sessions/\n");
			requireThat(scope.json().readTree(second.output()).has("systemMessage"), "second.hasSystemMessage").
				isFalse();
		}
	}

	/**
	 * Verifies that only SessionStart lists the relative rule references in the session's directory, and that a later
	 * SessionStart of the same session, after the references were fixed, removes that list and shows no warning.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void listsReferencesAtSessionStartOnly() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories(); ToolScope scope = new TestToolScope())
		{
			Path project = cleanup.add(Files.createTempDirectory("cat-project-rules-")).toAbsolutePath().normalize();
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			copyBundledRules(plugin);
			write(project, ".cat/rules/common/team.md", "# Team\n\nBefore building, load `../include/build.md`.\n");
			write(project, ".cat/rules/include/build.md", "Build guidance");
			Map<String, String> environment = Map.of("CLAUDE_PLUGIN_ROOT", plugin.toString(), "CLAUDE_CONFIG_DIR",
				project.resolve(".claude").toString());
			String input = "{\"cwd\":" + jsonString(project) + ",\"session_id\":\"" + SESSION_ID + "\"}";
			Path listFile = project.resolve(".cat/sessions").resolve(SESSION_ID).resolve("relative-rule-references.md");

			HookResult subagent = invokeSubagent("{\"cwd\":" + jsonString(project) + ",\"session_id\":\"" +
				SESSION_ID + "\",\"agent_id\":\"a1b2c3\"}", environment, project);
			requireThat(scope.json().readTree(subagent.output()).has("systemMessage"), "subagent.hasSystemMessage").
				isFalse();
			requireThat(Files.exists(listFile), "listFileAfterSubagentStart").isFalse();

			HookResult warned = invoke(input, environment, project);
			requireThat(scope.json().readTree(warned.output()).has("systemMessage"), "warned.hasSystemMessage").isTrue();
			requireThat(listFile, "listFile").isRegularFile();

			write(project, ".cat/rules/common/team.md", "# Team\n\nBefore building, load " +
				"`${CAT_PROJECT_ROOT}/.cat/rules/include/build.md`.\n");
			HookResult fixed = invoke(input, environment, project);
			requireThat(scope.json().readTree(fixed.output()).has("systemMessage"), "fixed.hasSystemMessage").isFalse();
			requireThat(Files.exists(listFile), "listFileAfterFix").isFalse();
		}
	}

	/**
	 * Verifies that when the list of relative rule references cannot be written, SessionStart still returns the agent's
	 * context and the user's warning, and reports the failure.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void warnsWhenReferenceListCannotBeWritten() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories(); ToolScope scope = new TestToolScope())
		{
			Path project = cleanup.add(Files.createTempDirectory("cat-project-rules-")).toAbsolutePath().normalize();
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			copyBundledRules(plugin);
			write(project, ".cat/rules/common/team.md", "# Team\n\nBefore building, load `../include/build.md`.\n");
			write(project, ".cat/rules/include/build.md", "Build guidance");
			// A directory where the list file belongs makes writing the file fail
			Path listFile = Files.createDirectories(project.resolve(".cat/sessions").resolve(SESSION_ID).
				resolve("relative-rule-references.md/blocked")).getParent();

			HookResult result = invoke("{\"cwd\":" + jsonString(project) + ",\"session_id\":\"" + SESSION_ID + "\"}",
				Map.of("CLAUDE_PLUGIN_ROOT", plugin.toString(), "CLAUDE_CONFIG_DIR", project.resolve(".claude").toString()),
				project);

			requireThat(scope.json().readTree(result.output()).path("systemMessage").asString(), "systemMessage").
				contains(project.resolve(".cat/rules/common/team.md") + ":3: `../include/build.md`");
			requireThat(completeContext(result), "rules").contains("Before building, load");
			requireThat(result.error(), "error").contains("CAT could not update the list of relative rule references in " +
				listFile);
		}
	}

	/**
	 * Verifies that the bundled Claude rules that SubagentStart writes state the directory Claude started in, and that
	 * directory's session temporary directory, as literal paths, even when the hook runs in a subdirectory that the
	 * agent changed into.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void statesLaunchDirectoryInSubagentRules() throws IOException
	{
		// Requirement: R-W13
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory("cat-project-rules-")).toAbsolutePath().normalize();
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			copyBundledRules(plugin);
			Path module = Files.createDirectories(project.resolve("module"));

			HookResult result = invokeSubagent("{\"cwd\":" + jsonString(module) + ",\"session_id\":\"" + SESSION_ID +
				"\",\"agent_id\":\"a1b2c3\"}", Map.of("CLAUDE_PLUGIN_ROOT", plugin.toString(), "CLAUDE_PROJECT_DIR",
				project.toString()), module);

			requireThat(result.error(), "error").isEmpty();
			assertStatesProjectDirectories(Files.readString(referencedFile(context(result))), project, module);
		}
	}

	/**
	 * Verifies that on Windows the bundled Claude rules, for the main agent and for a subagent, state the session's
	 * temporary directory with Windows separators throughout, the form in which Windows writes the path of the
	 * directory that the hook creates, and tell the agent to quote that path in the Git Bash commands that Claude Code
	 * runs on Windows, because Git Bash drops each backslash of an unquoted path.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void statesWindowsTemporaryDirectoryOnWindows() throws IOException
	{
		// Requirement: R-W13
		try (TemporaryDirectories cleanup = new TemporaryDirectories(); ToolScope scope = new TestToolScope())
		{
			Path project = cleanup.add(Files.createTempDirectory("cat-project-rules-")).toAbsolutePath().normalize();
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			copyBundledRules(plugin);
			ProjectRuleLoader loader = new ProjectRuleLoader(scope.yaml(), Platform.WINDOWS_X64);
			String temp = project + "\\.cat\\sessions\\" + SessionDirectory.SESSION_ID_DIRECTIVE + "\\temp";

			for (String rules : List.of(loader.loadForMainAgent(plugin, null, project, "claude"),
				loader.loadForSubagent(plugin, null, project, "claude", "worker")))
			{
				requireThat(rules, "rules").contains("`CAT_PROJECT_ROOT` is `" + project + "`").
					contains("`CAT_TEMP` is `" + temp + "`").contains("`mktemp -d -p '${CAT_TEMP}' ").
					doesNotContain(project + "/.cat/sessions/");
			}
		}
	}

	/**
	 * Copies the Claude rules that CAT bundles into a plugin directory.
	 *
	 * @param plugin the plugin directory
	 * @throws IOException if the rules cannot be copied
	 */
	private static void copyBundledRules(Path plugin) throws IOException
	{
		Path source = Path.of("../rules/src/main/resources/rules/claude");
		Path target = plugin.resolve("rules/claude");
		try (Stream<Path> files = Files.walk(source))
		{
			for (Path file : files.toList())
			{
				Path copy = target.resolve(source.relativize(file).toString());
				if (Files.isDirectory(file))
					Files.createDirectories(copy);
				else
					Files.copy(file, copy);
			}
		}
	}

	/**
	 * Requires that rules state a project directory and its session temporary directory as literal paths, that the
	 * temporary directory exists, and that the rules neither define the project directory as the agent's working
	 * directory nor name the subdirectory that the hook ran in.
	 *
	 * @param rules the rendered rules
	 * @param project the project directory that the hook resolved
	 * @param module the subdirectory that the hook ran in
	 * @throws IOException if the temporary directory cannot be inspected
	 */
	private static void assertStatesProjectDirectories(String rules, Path project, Path module) throws IOException
	{
		Path temp = project.resolve(".cat/sessions").resolve(SESSION_ID).resolve("temp");
		requireThat(rules, "rules").contains("`CAT_PROJECT_ROOT` is `" + project + "`").
			contains("`CAT_TEMP` is `" + temp + "`").
			doesNotContain("working directory that your environment information states").
			doesNotContain(module.toString());
		requireThat(temp, "temp").isDirectory();
	}

	/**
	 * Verifies that a {@code CLAUDE_PROJECT_DIR} that is not a directory fails the hook safely.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void rejectsMissingLaunchDirectory() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory("cat-project-rules-"));
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));

			HookResult result = invoke(cwdInput(project), Map.of("CLAUDE_PLUGIN_ROOT", plugin.toString(),
				"CLAUDE_PROJECT_DIR", project.resolve("missing").toString()), project);

			requireRulesNotLoaded(result, "SessionStart", "CLAUDE_PROJECT_DIR is not a directory");
			requireThat(result.error(), "error").contains("CLAUDE_PROJECT_DIR is not a directory");
			requireThat(Files.exists(project.resolve(".cat")), "projectCatExists").isFalse();
		}
	}

	/**
	 * Verifies Claude receives the hook's plugin root wherever a bundled rule writes the plugin-root directive, while
	 * the {@code ${CAT_PLUGIN_ROOT}} notation stays as written.
	 */
	@Test
	public void statesPluginRootInBundledRules() throws IOException
	{
		// Requirement: R-I5
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory("cat-project-rules-"));
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			write(plugin, "rules/claude/cat-env.md", "The plugin directory is `" +
				ProjectRuleLoader.PLUGIN_ROOT_DIRECTIVE + "`. Replace `${CAT_PLUGIN_ROOT}` with it.\n");

			String context = completeContext(invoke(cwdInput(project),
				Map.of("CLAUDE_PLUGIN_ROOT", plugin.toString()), project));

			requireThat(context, "context").contains("The plugin directory is `" + plugin + "`.").
				contains("`${CAT_PLUGIN_ROOT}`").doesNotContain(ProjectRuleLoader.PLUGIN_ROOT_DIRECTIVE);
		}
	}

	/**
	 * Verifies that malformed input and unavailable installation directories fail the event, which tells the user why and
	 * the agent that CAT's rules were not loaded.
	 */
	@Test
	public void failsSafelyForInvalidSessionStart() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory("cat-project-rules-"));
			HookResult malformed = invoke("{", Map.of("CLAUDE_PLUGIN_ROOT", project.toString()), project);
			HookResult missingInstallDirectory = invoke("{}", Map.of("CAT_INSTALL_DIR", project.toString()), project);

			requireRulesNotLoaded(malformed, "SessionStart", "Unexpected end-of-input");
			requireRulesNotLoaded(missingInstallDirectory, "SessionStart", "Claude CLAUDE_PLUGIN_ROOT is not set");
			requireThat(malformed.error(), "malformedError").contains("CAT SessionStart:");
			requireThat(missingInstallDirectory.error(), "missingInstallDirectoryError").
				contains("Claude CLAUDE_PLUGIN_ROOT is not set");
		}
	}

	/**
	 * Verifies blank input uses the working directory.
	 */
	@Test
	public void resolvesWorkingProject() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path workingProject = cleanup.add(Files.createTempDirectory("cat-working-project-"));
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			write(workingProject, ".cat/rules/common/rule.md", "working project");

			String workingContext = completeContext(invoke("", Map.of("CLAUDE_PLUGIN_ROOT", plugin.toString()),
				workingProject));

			requireThat(workingContext, "workingContext").contains("working project");
		}
	}

	/**
	 * Verifies unavailable project directories and unsafe or oversized rules fail safely.
	 */
	@Test
	public void failsForInvalidProjectAndRules() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory("cat-project-rules-"));
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			Path outsideDirectory = cleanup.add(Files.createTempDirectory("cat-outside-rule-"));
			Path outside = outsideDirectory.resolve("outside.md");
			Path rules = Files.createDirectories(project.resolve(".cat/rules/common"));
			Files.writeString(outside, "outside rule");
			Files.createSymbolicLink(rules.resolve("unsafe.md"), outside);

			HookResult invalidProject = invoke("{}", Map.of("CLAUDE_PLUGIN_ROOT", plugin.toString(),
				"CLAUDE_PROJECT_DIR", project.resolve("missing").toString()), project);
			HookResult unsafeRule = invoke("{}", Map.of("CLAUDE_PLUGIN_ROOT", plugin.toString()), project);
			Files.delete(rules.resolve("unsafe.md"));
			Files.writeString(rules.resolve("large.md"), "x".repeat(1_048_577));
			HookResult oversizedRule = invoke("{}", Map.of("CLAUDE_PLUGIN_ROOT", plugin.toString()), project);

			requireRulesNotLoaded(invalidProject, "SessionStart", "CLAUDE_PROJECT_DIR is not a directory");
			requireRulesNotLoaded(unsafeRule, "SessionStart", "CAT rule must be a regular file, not a symbolic link");
			requireRulesNotLoaded(oversizedRule, "SessionStart", "CAT rule is too large");
			requireThat(invalidProject.error(), "invalidProjectError").contains("CLAUDE_PROJECT_DIR is not a directory");
			requireThat(unsafeRule.error(), "unsafeRuleError").
				contains("CAT rule must be a regular file, not a symbolic link").
				contains("Replace the symbolic link");
			requireThat(oversizedRule.error(), "oversizedRuleError").contains("CAT rule is too large");
		}
	}

	/**
	 * Verifies oversized input and command-line arguments fail safely.
	 */
	@Test
	public void failsForOversizedInputAndArguments() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory("cat-project-rules-"));
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			HookResult oversized = invoke("x".repeat(1_048_577), Map.of("CLAUDE_PLUGIN_ROOT", plugin.toString()), project);
			HookResult arguments = invoke(new String[]{"unexpected"}, "{}", Map.of("CLAUDE_PLUGIN_ROOT", plugin.toString()),
				project);

			requireRulesNotLoaded(oversized, "SessionStart", "input is too large");
			requireRulesNotLoaded(arguments, "SessionStart", "accepts no arguments");
			requireThat(oversized.error(), "oversizedError").contains("input is too large");
			requireThat(arguments.error(), "argumentsError").contains("accepts no arguments");
		}
	}

	/**
	 * Verifies that an event that fails with an unchecked exception tells the user the exception, tells the agent that
	 * CAT's rules were not loaded, and reports the failure to the host.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void reportsUncheckedFailure() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory("cat-project-rules-"));
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			SessionIgnore.GitQueries failingGit = new SessionIgnore.GitQueries()
			{
				@Override
				public int checkIgnore(Path directory, String path)
				{
					throw new IllegalStateException("Git failed unexpectedly");
				}

				@Override
				public List<String> isInsideWorkTree(Path directory)
				{
					throw new IllegalStateException("Git failed unexpectedly");
				}
			};

			HookResult result = invoke(new String[0], cwdInput(project), Map.of("CLAUDE_PLUGIN_ROOT", plugin.toString()),
				project, failingGit);

			requireRulesNotLoaded(result, "SessionStart", "java.lang.IllegalStateException: Git failed unexpectedly");
			requireThat(result.error(), "error").contains("CAT SessionStart: ").contains("Git failed unexpectedly");
		}
	}

	/**
	 * Returns the session ID that names the CAT session directory holding a main agent's rules file or a subagents'
	 * directory.
	 *
	 * @param file a rules file or the subagents' directory, directly inside a CAT session directory
	 * @return the session ID
	 */
	private static String sessionId(Path file)
	{
		return file.getParent().getFileName().toString();
	}

	/**
	 * Creates the CAT session directory of another session with a marker that is two days old.
	 *
	 * @param project the project
	 * @param sessionId the other session's ID
	 * @param configuration the configuration directory that the marker names
	 * @return the session's CAT session directory
	 * @throws IOException if the directory cannot be created
	 */
	private static Path writeOldMarker(Path project, String sessionId, Path configuration) throws IOException
	{
		Path directory = Files.createDirectories(project.resolve(".cat/sessions").resolve(sessionId).resolve("temp")).
			getParent();
		Files.writeString(directory.resolve("session.json"), "{\"harness\":\"claude\",\"configuration_directory\":" +
			jsonString(configuration) + ",\"created_at\":\"" + Instant.now().minus(Duration.ofDays(2)) +
			"\",\"transcripts\":[\"projects/*/" + sessionId + ".jsonl\"]}", UTF_8);
		return directory;
	}

	/**
	 * Writes a UTF-8 rule below a root directory.
	 *
	 * @param root the rule root
	 * @param relativePath the relative rule path
	 * @param content the rule content
	 * @return the rule file
	 * @throws IOException if the rule cannot be written
	 */
	private static Path write(Path root, String relativePath, String content) throws IOException
	{
		requireThat(root, "root").isNotNull();
		requireThat(relativePath, "relativePath").isNotBlank();
		requireThat(content, "content").isNotNull();
		Path file = root.resolve(relativePath);
		Files.createDirectories(file.getParent());
		return Files.writeString(file, content);
	}

	/**
	 * Runs the SessionStart hook without arguments and captures its standard streams.
	 *
	 * @param input the hook input
	 * @param environment the process environment
	 * @param workingDirectory the process working directory
	 * @return the captured standard streams
	 * @throws IOException if a home folder for the hook cannot be created
	 */
	private static HookResult invoke(String input, Map<String, String> environment, Path workingDirectory)
		throws IOException
	{
		assert input != null;
		assert environment != null;
		assert workingDirectory != null;
		return invoke(new String[0], input, environment, workingDirectory);
	}

	/**
	 * Runs the SessionStart hook with supplied arguments in a project whose Git ignores the CAT session directories,
	 * and captures its standard streams.
	 *
	 * @param args the command-line arguments
	 * @param input the hook input
	 * @param environment the process environment
	 * @param workingDirectory the process working directory
	 * @return the captured standard streams
	 * @throws IOException if a home folder for the hook cannot be created
	 */
	private static HookResult invoke(String[] args, String input, Map<String, String> environment, Path workingDirectory)
		throws IOException
	{
		return invoke(args, input, environment, workingDirectory, GitProjects.IGNORING);
	}

	/**
	 * Runs the SessionStart hook with exactly the environment that it is given, which names no folder that Claude Code
	 * started in unless it sets {@code CLAUDE_PROJECT_DIR}, and captures its standard streams.
	 *
	 * @param input the hook input
	 * @param environment the process environment
	 * @return the captured standard streams
	 * @throws IOException if a home folder for the hook cannot be created
	 */
	private static HookResult invokeAsGiven(String input, Map<String, String> environment) throws IOException
	{
		assert input != null;
		assert environment != null;
		ByteArrayOutputStream output = new ByteArrayOutputStream();
		ByteArrayOutputStream error = new ByteArrayOutputStream();
		try (TemporaryDirectories homes = new TemporaryDirectories())
		{
			ClaudeSessionStartHookSecrets.getClaudeSessionStartHookAccess().run(new String[0],
				new ByteArrayInputStream(sessionInput(input).getBytes(UTF_8)), output, new PrintStream(error, true, UTF_8),
				withHome(environment, homes), Yielding.waiting(), GitProjects.IGNORING);
		}
		return new HookResult(output.toString(UTF_8), error.toString(UTF_8));
	}

	/**
	 * Runs the SessionStart hook with supplied arguments and answers about Git, and captures its standard streams.
	 *
	 * @param args the command-line arguments
	 * @param input the hook input
	 * @param environment the process environment
	 * @param workingDirectory the process working directory
	 * @param git answers what Git ignores in the project
	 * @return the captured standard streams
	 * @throws IOException if a home folder for the hook cannot be created
	 */
	private static HookResult invoke(String[] args, String input, Map<String, String> environment, Path workingDirectory,
		SessionIgnore.GitQueries git) throws IOException
	{
		assert args != null;
		assert input != null;
		assert environment != null;
		assert workingDirectory != null;
		assert git != null;
		ByteArrayOutputStream output = new ByteArrayOutputStream();
		ByteArrayOutputStream error = new ByteArrayOutputStream();
		try (TemporaryDirectories homes = new TemporaryDirectories())
		{
			ClaudeSessionStartHookSecrets.getClaudeSessionStartHookAccess().run(args,
				new ByteArrayInputStream(sessionInput(input).getBytes(UTF_8)), output, new PrintStream(error, true, UTF_8),
				withLaunchDirectory(withHome(environment, homes), workingDirectory), Yielding.waiting(), git);
		}
		return new HookResult(output.toString(UTF_8), error.toString(UTF_8));
	}

	/**
	 * Returns a hook's environment with {@code CLAUDE_PROJECT_DIR}, which Claude Code gives every hook, set to a folder
	 * unless the environment sets it.
	 *
	 * @param environment the environment that the test gives the hook
	 * @param launch      the folder that Claude Code started in
	 * @return {@code environment}, with {@code CLAUDE_PROJECT_DIR} set to {@code launch} if it does not set it
	 */
	private static Map<String, String> withLaunchDirectory(Map<String, String> environment, Path launch)
	{
		if (environment.containsKey("CLAUDE_PROJECT_DIR"))
			return environment;
		Map<String, String> withLaunch = new HashMap<>(environment);
		withLaunch.put("CLAUDE_PROJECT_DIR", launch.toString());
		return withLaunch;
	}

	/**
	 * Runs the SubagentStart hook and captures its standard streams.
	 *
	 * @param input the hook input
	 * @param environment the process environment
	 * @param workingDirectory the process working directory
	 * @return the captured standard streams
	 * @throws IOException if a home folder for the hook cannot be created
	 */
	private static HookResult invokeSubagent(String input, Map<String, String> environment, Path workingDirectory)
		throws IOException
	{
		assert workingDirectory != null;
		return invokeSubagent(input, withLaunchDirectory(environment, workingDirectory));
	}

	/**
	 * Runs the SubagentStart hook with exactly the environment that it is given, and captures its standard streams.
	 *
	 * @param input the hook input
	 * @param environment the process environment
	 * @return the captured standard streams
	 * @throws IOException if a home folder for the hook cannot be created
	 */
	private static HookResult invokeSubagent(String input, Map<String, String> environment) throws IOException
	{
		assert input != null;
		assert environment != null;
		ByteArrayOutputStream output = new ByteArrayOutputStream();
		ByteArrayOutputStream error = new ByteArrayOutputStream();
		try (TemporaryDirectories homes = new TemporaryDirectories())
		{
			ClaudeSubagentStartHookSecrets.getClaudeSubagentStartHookAccess().run(new String[0],
				new ByteArrayInputStream(sessionInput(input).getBytes(UTF_8)), output, new PrintStream(error, true, UTF_8),
				withHome(environment, homes), Yielding.waiting(), GitProjects.IGNORING);
		}
		return new HookResult(output.toString(UTF_8), error.toString(UTF_8));
	}

	/**
	 * Returns a hook's environment with the user's home folder set. A test that names no home folder gets a new empty
	 * one outside its project, because CAT refuses a project that is the home folder or contains it.
	 *
	 * @param environment the environment that the test gives the hook
	 * @param homes       owns the home folder that this method creates, for the duration of one hook run
	 * @return {@code environment}, with the home variable set to a new empty folder if {@code environment} does not
	 *   set it
	 * @throws IOException if the home folder cannot be created
	 */
	private static Map<String, String> withHome(Map<String, String> environment, TemporaryDirectories homes)
		throws IOException
	{
		String homeVariable = Platform.current().homeVariable();
		if (environment.containsKey(homeVariable))
			return environment;
		Map<String, String> withHome = new HashMap<>(environment);
		withHome.put(homeVariable, homes.add(Files.createTempDirectory("cat-hook-home-")).toString());
		return withHome;
	}

	/**
	 * Runs the SessionEnd hook and captures its diagnostic output.
	 *
	 * @param input the hook input
	 * @param environment the process environment
	 * @param workingDirectory the process working directory
	 * @return the diagnostic output
	 */
	private static String invokeSessionEnd(String input, Map<String, String> environment, Path workingDirectory)
	{
		assert input != null;
		assert environment != null;
		assert workingDirectory != null;
		ByteArrayOutputStream error = new ByteArrayOutputStream();
		Map<String, String> harnessEnvironment = new HashMap<>(environment);
		harnessEnvironment.putIfAbsent(Platform.current().homeVariable(), workingDirectory.resolve("home").toString());
		ClaudeSessionEndHook.run(new String[0], new ByteArrayInputStream(input.getBytes(UTF_8)),
			new PrintStream(error, true, UTF_8), withLaunchDirectory(harnessEnvironment, workingDirectory),
			Yielding.waiting());
		return error.toString(UTF_8);
	}

	/**
	 * Runs the SessionEnd hook with exactly the environment that it is given, and captures its diagnostic output.
	 *
	 * @param input the hook input
	 * @param environment the process environment
	 * @return the diagnostic output
	 */
	private static String invokeSessionEndAsGiven(String input, Map<String, String> environment)
	{
		assert input != null;
		assert environment != null;
		ByteArrayOutputStream error = new ByteArrayOutputStream();
		Map<String, String> harnessEnvironment = new HashMap<>(environment);
		harnessEnvironment.putIfAbsent(Platform.current().homeVariable(),
			Path.of(environment.get("CLAUDE_PLUGIN_ROOT")).resolve("home").toString());
		ClaudeSessionEndHook.run(new String[0], new ByteArrayInputStream(input.getBytes(UTF_8)),
			new PrintStream(error, true, UTF_8), harnessEnvironment, Yielding.waiting());
		return error.toString(UTF_8);
	}

	/**
	 * Adds the common Claude harness session metadata to a valid test event.
	 *
	 * @param input the hook input
	 * @return the input with session metadata when it is a complete JSON object
	 */
	private static String sessionInput(String input)
	{
		assert input != null;
		String sessionId = UUID.randomUUID().toString();
		if (input.isEmpty())
			return "{\"session_id\":\"" + sessionId + "\",\"agent_id\":\"agent-test\"}";
		if (!input.startsWith("{") || !input.endsWith("}") || input.contains("session_id"))
			return input;
		String separator = ",";
		if (input.equals("{}"))
			separator = "";
		return input.substring(0, input.length() - 1) + separator + "\"session_id\":\"" + sessionId +
			"\",\"agent_id\":\"agent-test\"}";
	}

	/**
	 * Extracts the returned SessionStart context.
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
	 * Checks the response of an event that failed: its {@code systemMessage} tells the user why, and its
	 * {@code additionalContext} tells the agent that CAT's rules were not loaded.
	 *
	 * @param result    the captured hook result
	 * @param eventName the hook event
	 * @param cause     text of why the event failed
	 * @throws IOException if the result is not JSON
	 */
	private static void requireRulesNotLoaded(HookResult result, String eventName, String cause) throws IOException
	{
		try (ToolScope scope = new TestToolScope())
		{
			JsonNode response = scope.json().readTree(result.output());
			requireThat(response.at("/hookSpecificOutput/hookEventName").asString(""), "hookEventName").
				isEqualTo(eventName);
			requireThat(response.at("/hookSpecificOutput/additionalContext").asString(""), "additionalContext").
				isEqualTo("CAT's rules were not loaded into this conversation, so none of them apply. CAT showed the " +
					"user why.");
			requireThat(response.path("systemMessage").asString(""), "systemMessage").
				startsWith("CAT " + eventName + " failed: ").contains(cause);
		}
	}

	/**
	 * Reads the complete rules from the file named by a successful hook response.
	 *
	 * @param result the hook response
	 * @return the complete rules
	 * @throws IOException if the referenced file cannot be read
	 */
	private static String completeContext(HookResult result) throws IOException
	{
		assert result != null;
		Path file = referencedFile(context(result));
		try
		{
			return Files.readString(file);
		}
		finally
		{
			Files.deleteIfExists(file);
		}
	}

	/**
	 * Extracts the file path enclosed in the instruction's first Markdown code span.
	 *
	 * @param instruction the hook instruction
	 * @return the referenced file
	 */
	private static Path referencedFile(String instruction)
	{
		assert instruction != null;
		int start = instruction.indexOf('`');
		int end = instruction.indexOf('`', start + 1);
		if (start == -1 || end == -1)
			throw new AssertionError("Expected a path in a Markdown code span: " + instruction);
		return Path.of(instruction.substring(start + 1, end));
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
	 * Returns hook input that names only the session's working directory.
	 *
	 * @param cwd the session's working directory
	 * @return the JSON input
	 */
	private static String cwdInput(Path cwd)
	{
		return "{\"cwd\":" + jsonString(cwd) + "}";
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

	/**
	 * Returns the sessions whose sandbox lets, or may let, commands write a folder of {@code PATH}, and the sessions
	 * whose settings cannot be read.
	 *
	 * @return each session's name
	 */
	@DataProvider
	public static Object[][] writablePathSessions()
	{
		return new Object[][]{{"allowWrite grant"}, {"additionalDirectories grant"}, {"project folder"},
			{"temporary folder"}, {"unreadable settings file"}, {"wrong-type grant"}};
	}

	/**
	 * Verifies that a SessionStart adds no notice about the folders on {@code PATH}, whatever the session's sandbox
	 * lets its commands write and whether its settings can be read, and still gives the agent its rules.
	 *
	 * @param session what the session's sandbox is like
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test(dataProvider = "writablePathSessions")
	public void addsNoPathNoticeAtSessionStart(String session) throws IOException
	{
		// Requirement: R-I61
		try (TemporaryDirectories cleanup = new TemporaryDirectories(); ToolScope scope = new TestToolScope())
		{
			PathSession start = pathSession(session, cleanup);

			HookResult result = invokeInSandbox(cwdInput(start.project()), start.environment(), start.project(),
				GitProjects.IGNORING);

			requireThat(result.error(), "error").isEmpty();
			JsonNode response = scope.json().readTree(result.output());
			requireThat(response.has("systemMessage"), "hasSystemMessage").isFalse();
			requireSessionContinues(response);
			requireThat(completeContext(result), "rules").contains("plugin common");
		}
	}

	/**
	 * Verifies that a SubagentStart adds no notice about the folders on {@code PATH}, whatever the session's sandbox
	 * lets its commands write, and still gives the subagent its rules.
	 *
	 * @param session what the session's sandbox is like
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test(dataProvider = "writablePathSessions")
	public void addsNoPathNoticeAtSubagentStart(String session) throws IOException
	{
		// Requirement: R-I61
		try (TemporaryDirectories cleanup = new TemporaryDirectories(); ToolScope scope = new TestToolScope())
		{
			PathSession start = pathSession(session, cleanup);

			HookResult result = invokeSubagent(cwdInput(start.project()), start.environment(), start.project());

			requireThat(result.error(), "error").isEmpty();
			JsonNode response = scope.json().readTree(result.output());
			requireThat(response.has("systemMessage"), "hasSystemMessage").isFalse();
			requireSessionContinues(response);
			requireThat(completeContext(result), "rules").contains("plugin common");
		}
	}

	/**
	 * Verifies that a SessionStart in a session whose sandbox lets commands write a folder of {@code PATH} still tells
	 * the user about a rule reference relative to its rule's directory and about the lines that CAT added to the
	 * project's {@code .gitignore}, and gives no notice about the folders on {@code PATH}.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void keepsOtherNoticesWithWritablePathFolder() throws IOException
	{
		// Requirement: R-I61
		try (TemporaryDirectories cleanup = new TemporaryDirectories(); ToolScope scope = new TestToolScope())
		{
			PathSession start = pathSession("allowWrite grant", cleanup);
			write(start.project(), ".cat/rules/common/team.md", "# Team\n\nBefore building, load `../include/build.md`.\n");
			write(start.project(), ".cat/rules/include/build.md", "Build guidance");

			HookResult result = invokeInSandbox(cwdInput(start.project()), start.environment(), start.project(),
				GitProjects.NOT_IGNORING);

			String message = scope.json().readTree(result.output()).path("systemMessage").asString();
			requireThat(message, "systemMessage").
				contains(start.project().resolve(".cat/rules/common/team.md") + ":3: `../include/build.md`").
				contains("CAT added /.cat/sessions/ to " + start.project().resolve(".gitignore")).
				doesNotContain(start.bin().toString()).
				// Each PATH notice that CAT writes ends with this sentence, including one that names no folder because CAT
				// could not read the sandbox's settings
				doesNotContain(WritablePathEntries.COVERAGE);
		}
	}

	/**
	 * Returns a session that runs in a project, with the folder on {@code PATH} that the named sandbox lets, or may let,
	 * its commands write, or whose settings cannot be read.
	 *
	 * @param session what the session's sandbox is like
	 * @param cleanup removes the folders that the session creates
	 * @return the session
	 * @throws IOException if the test filesystem cannot be used
	 */
	private static PathSession pathSession(String session, TemporaryDirectories cleanup) throws IOException
	{
		Path project = cleanup.add(Files.createTempDirectory("cat-project-rules-")).toRealPath();
		Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
		Path tools = cleanup.add(Files.createTempDirectory("cat-tools-")).toRealPath();
		Path bin = Files.createDirectories(tools.resolve("bin"));
		write(plugin, "rules/common/common.md", "plugin common");
		Path temporary = cleanup.add(Files.createTempDirectory("cat-claude-tmp-")).toRealPath();
		Map<String, String> extra = Map.of();
		switch (session)
		{
			case "allowWrite grant" -> write(project, ".claude/settings.json", "{\"sandbox\":{\"enabled\":true," +
				"\"filesystem\":{\"allowWrite\":[" + jsonString(tools) + "]}}}");
			case "additionalDirectories grant" -> write(project, ".claude/settings.json",
				"{\"sandbox\":{\"enabled\":true},\"permissions\":{\"additionalDirectories\":[" + jsonString(tools) + "]}}");
			case "project folder" ->
			{
				write(project, ".claude/settings.json", "{\"sandbox\":{\"enabled\":true}}");
				bin = Files.createDirectories(project.resolve("node_modules/.bin"));
			}
			case "temporary folder" ->
			{
				write(project, ".claude/settings.json", "{\"sandbox\":{\"enabled\":true}}");
				bin = Files.createDirectories(temporary.resolve("bin"));
				extra = Map.of("CLAUDE_CODE_TMPDIR", temporary.toString());
			}
			case "unreadable settings file" -> write(project, ".claude/settings.json", "{not json");
			case "wrong-type grant" -> write(project, ".claude/settings.json", "{\"sandbox\":{\"enabled\":true," +
				"\"filesystem\":{\"allowWrite\":5}}}");
			default -> throw new AssertionError(session);
		}
		Path configuration = cleanup.add(Files.createTempDirectory("cat-claude-config-")).toRealPath();
		Map<String, String> environment = new HashMap<>(extra);
		environment.put("CLAUDE_PLUGIN_ROOT", plugin.toString());
		environment.put("CLAUDE_CONFIG_DIR", configuration.toString());
		environment.put("CLAUDE_PROJECT_DIR", project.toString());
		environment.put("PATH", bin.toString());
		return new PathSession(project, bin, environment);
	}

	/**
	 * A session that runs in a project, with a folder on {@code PATH}.
	 *
	 * @param project     the project folder
	 * @param bin         the folder that {@code PATH} names
	 * @param environment the environment of the session's hooks
	 */
	private record PathSession(Path project, Path bin, Map<String, String> environment)
	{
	}

	/**
	 * Verifies the response to a hook of a session with a writable folder on {@code PATH} lets the session continue: it
	 * carries the agent's rules and does not stop the session.
	 *
	 * @param response the hook's response
	 */
	private static void requireSessionContinues(JsonNode response)
	{
		requireThat(response.has("continue"), "hasContinue").isFalse();
		requireThat(response.path("hookSpecificOutput").path("additionalContext").asString(), "context").isNotBlank();
	}

	/**
	 * Runs the SessionStart hook in a session whose project and environment the test sets up, and captures its standard
	 * streams.
	 *
	 * @param input            the hook input
	 * @param environment      the process environment
	 * @param workingDirectory the process working directory
	 * @param git              the kind of Git work tree that the project is
	 * @return the captured standard streams
	 * @throws IOException if a home folder for the hook cannot be created
	 */
	private static HookResult invokeInSandbox(String input, Map<String, String> environment, Path workingDirectory,
		GitProjects git) throws IOException
	{
		ByteArrayOutputStream output = new ByteArrayOutputStream();
		ByteArrayOutputStream error = new ByteArrayOutputStream();
		try (TemporaryDirectories homes = new TemporaryDirectories())
		{
			ClaudeSessionStartHookSecrets.getClaudeSessionStartHookAccess().run(new String[0],
				new ByteArrayInputStream(sessionInput(input).getBytes(UTF_8)), output, new PrintStream(error, true, UTF_8),
				withLaunchDirectory(withHome(environment, homes), workingDirectory), Yielding.waiting(), git);
		}
		return new HookResult(output.toString(UTF_8), error.toString(UTF_8));
	}
}
