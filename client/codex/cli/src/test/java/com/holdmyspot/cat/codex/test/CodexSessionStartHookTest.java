package com.holdmyspot.cat.codex.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.codex.CodexSessionStartHook;
import com.holdmyspot.cat.codex.policy.CodexHookSandbox;
import com.holdmyspot.cat.codex.policy.test.CodexParentSession;
import com.holdmyspot.cat.codex.runner.CodexAuthentication;
import com.holdmyspot.cat.codex.runner.CodexRunner;
import com.holdmyspot.cat.codex.runner.CodexSessionLogin;
import com.holdmyspot.cat.codex.runner.test.CodexSourceHomes;
import com.holdmyspot.cat.codex.secrets.CodexSessionStartHookSecrets;
import com.holdmyspot.cat.codex.secrets.CodexSubagentStartHookSecrets;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.ProjectRuleLoader;
import com.holdmyspot.cat.common.SessionDirectory;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.ToolScope;
import com.holdmyspot.cat.common.WritablePathEntries;
import com.holdmyspot.cat.common.fakes.test.GitProjects;
import com.holdmyspot.cat.common.fakes.test.TestToolScope;
import com.holdmyspot.cat.common.fakes.test.Yielding;
import com.holdmyspot.cat.common.runner.AuthenticationOptions;
import com.holdmyspot.cat.common.runner.HarnessDependencyCaches;
import com.holdmyspot.cat.common.runner.HarnessEnvironment;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.PrintStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import tools.jackson.databind.JsonNode;

/**
 * Verifies Codex SessionStart rule injection.
 */
public final class CodexSessionStartHookTest
{
	private static final String CAT_TEMP_RULE = "`CAT_TEMP` is `${CAT_PROJECT_ROOT}/.cat/sessions/" +
		SessionDirectory.SESSION_ID_DIRECTIVE + "/temp`.\n";

	/**
	 * Verifies delegation variables use the installed strongest implementer and follow changes to its model.
	 */
	@Test
	public void derivesDelegationTierFromAgent() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			Path project = cleanup.add(Files.createTempDirectory("cat-project-rules-"));
			writeReadingGuidance(plugin);
			Path agent = Files.createDirectories(plugin.resolve("agents/codex")).
				resolve("optimize-xhigh.toml");
			String definition = """
				model = "%s"
				model_reasoning_effort = "%s"
				developer_instructions = '''
				Implementer guidance.
				'''
				""";
			Path lazy = Files.createDirectories(plugin.resolve("rules/include/common")).resolve("delegation.md");
			Files.writeString(lazy, "An owned finding is not an escalation to ${CAT_RULE_STRONGEST_IMPLEMENTER}.");
			Path direct = Files.createDirectories(plugin.resolve("rules/common")).resolve("delegation.md");
			Files.writeString(direct, "<!-- cat:include ../include/common/delegation.md -->");
			for (String model : new String[] {"gpt-6.1-sol", "alternate-model"})
			{
				String effort = "high";
				if (model.equals("alternate-model"))
					effort = "medium";
				Files.writeString(agent, definition.formatted(model, effort));
				HookResult result = invoke(event(project),
					Map.of("PLUGIN_ROOT", plugin.toString()), project);
				String rules = sessionRules(result);

				requireThat(result.error(), "error").isEmpty();
				requireThat(rules, "rules").contains("An owned finding is not an escalation to " +
					model + " at " + effort + " reasoning.").contains(
					"`${CAT_RULE_STRONGEST_IMPLEMENTER}` stands for " + model + " at " + effort +
						" reasoning.");
			}
		}
	}

	/**
	 * Verifies unconditional rules are injected while path-scoped rules remain lazy.
	 */
	@Test
	public void injectsDirectAndPathScopedRules() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory("cat-session-start-"));
			Path ruleDirectory = Files.createDirectories(project.resolve(".cat/rules/common"));
			Files.writeString(ruleDirectory.resolve("z.md"), "z rule");
			Files.writeString(ruleDirectory.resolve("a.md"), "---\npaths: [\"*.java\"]\n---\njava rule");
			writeReadingGuidance(project);
			HookResult result = invoke(event(project), Map.of("PLUGIN_ROOT", project.toString()),
				project);
			String rules = sessionRules(result);
			requireThat(rules, "rules").contains("z rule").
				contains("Load `" + ruleDirectory.resolve("a.md") +
					"` only when you read or edit a file inside the project `${CAT_PROJECT_ROOT}" +
					"` whose path relative to it matches [*.java].").
				doesNotContain("java rule");
			requireThat(result.error(), "error").isEmpty();
		}
	}

	/**
	 * Verifies a session that CAT's runner started in a run still receives CAT's rules.
	 */
	@Test
	public void injectsRulesInNestedSession() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory("cat-session-start-"));
			Path ruleDirectory = Files.createDirectories(project.resolve(".cat/rules/common"));
			Files.writeString(ruleDirectory.resolve("z.md"), "z rule");
			writeReadingGuidance(project);
			HookResult result = invoke(event(project), Map.of("PLUGIN_ROOT", project.toString(),
				HarnessEnvironment.NESTED_SESSION_VARIABLE, HarnessEnvironment.NESTED_SESSION_VALUE), project);

			requireThat(sessionRules(result), "rules").contains("z rule");
			requireThat(result.error(), "error").isEmpty();
		}
	}

	/**
	 * Verifies CAT installation variables must agree with Codex's harness plugin root and cannot override it.
	 */
	@Test
	public void rejectsConflictingInstallationDirectory() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			writeReadingGuidance(plugin);
			Path conflictingPlugin = cleanup.add(Files.createTempDirectory("cat-conflicting-plugin-"));
			Path project = cleanup.add(Files.createTempDirectory("cat-project-rules-"));
			Files.writeString(Files.createDirectories(plugin.resolve("rules/common")).resolve("rule.md"), "rule");

			HookResult matching = invoke(event(project), Map.of("PLUGIN_ROOT", plugin.toString(),
				"CAT_INSTALL_DIR", plugin.toString()), project);
			HookResult conflicting = invoke(event(project), Map.of("PLUGIN_ROOT", plugin.toString(),
				"CAT_INSTALL_DIR", conflictingPlugin.toString()), project);
			HookResult unsupported = invoke(event(project), Map.of("PLUGIN_ROOT", plugin.toString(),
				"CAT_PROJECT_DIR", project.toString()), project);

			requireThat(sessionRules(matching), "matchingRules").contains("rule");
			requireThat(matching.error(), "matchingError").isEmpty();
			assertStopped(conflicting, "conflicting");
			requireThat(conflicting.error(), "conflictingError").contains("CAT_INSTALL_DIR conflicts with Codex PLUGIN_ROOT");
			assertStopped(unsupported, "unsupported");
			requireThat(unsupported.error(), "unsupportedError").contains("CAT_PROJECT_DIR conflicts with Codex PLUGIN_ROOT");
		}
	}

	/**
	 * Verifies a session that a CAT runner started loads CAT's rules with no conflict message: the {@code CAT_}
	 * variables that the Codex runner sets in the session's environment, and every other variable that a CAT runner
	 * sets in a session, including the class of the user's login, are accepted by the hook.
	 */
	@Test
	public void loadsRulesInRunnerStartedSession() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			writeReadingGuidance(plugin);
			Path project = cleanup.add(Files.createTempDirectory("cat-project-rules-"));
			Path sessionFolder = cleanup.add(Files.createTempDirectory("cat-session-"));
			Files.writeString(Files.createDirectories(plugin.resolve("rules/common")).resolve("rule.md"), "rule");
			Map<String, String> environment = new HashMap<>();
			Path source = CodexSourceHomes.create(sessionFolder, "source");
			CodexSourceHomes.apiKeyLogin(source.resolve(".codex"));
			CodexAuthentication authentication = CodexAuthentication.read(new AuthenticationOptions(Optional.of(source),
				Optional.empty(), false), Map.of(), Platform.current());
			try (CodexSessionLogin login = authentication.open(Map.of()))
			{
				CodexRunner.processEnvironment(Map.of("PATH", "/usr/bin"), HarnessDependencyCaches.NONE, sessionFolder,
					sessionFolder, sessionFolder, Platform.LINUX_X64, login).forEach((name, value) ->
				{
					if (name.startsWith("CAT_"))
						environment.put(name, value);
				});
			}
			for (String name : HarnessEnvironment.RUNNER_VARIABLES)
				environment.putIfAbsent(name, "subscription");
			environment.put("PLUGIN_ROOT", plugin.toString());

			HookResult result = invoke(event(project), environment, project);

			requireThat(sessionRules(result), "rules").contains("rule");
			requireThat(result.error(), "error").isEmpty();
		}
	}

	/**
	 * Verifies bundled rules precede project rules in the harness-specific order.
	 */
	@Test
	public void injectsAllRuleLocationsInOrder() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory("cat-session-start-"));
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			writeReadingGuidance(plugin);
			Files.writeString(Files.createDirectories(plugin.resolve("rules/common")).resolve("a.md"), "plugin common");
			Files.writeString(Files.createDirectories(plugin.resolve("rules/codex")).resolve("a.md"), "plugin codex");
			Files.writeString(Files.createDirectories(project.resolve(".cat/rules/common")).resolve("a.md"),
				"project common");
			Files.writeString(Files.createDirectories(project.resolve(".cat/rules/codex")).resolve("a.md"), "project codex");
			String rules = sessionRules(invoke(event(project),
				Map.of("PLUGIN_ROOT", plugin.toString()), project));
			requireThat(rules, "rules").contains("plugin common").contains("plugin codex").
				contains("project common").contains("project codex");
			requireThat(rules.indexOf("plugin common"), "pluginCommonIndex").
				isLessThan(rules.indexOf("plugin codex"));
			requireThat(rules.indexOf("plugin codex"), "pluginCodexIndex").
				isLessThan(rules.indexOf("project common"));
			requireThat(rules.indexOf("project common"), "projectCommonIndex").
				isLessThan(rules.indexOf("project codex"));
		}
	}

	/**
	 * Verifies Codex injects a user rule derived from its harness configuration directory without placing it in a
	 * project.
	 */
	@Test
	public void injectsUserRulesOutsideTheProject() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory("cat-project-rules-"));
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			writeReadingGuidance(plugin);
			Path userHome = cleanup.add(Files.createTempDirectory("cat-user-home-"));
			Path codexHome = userHome.resolve(".codex");
			Files.writeString(Files.createDirectories(userHome.resolve(".cat/rules/common")).resolve("personal.md"),
				"personal guidance");

			HookResult result = invoke(event(project), Map.of("PLUGIN_ROOT", plugin.toString(),
				"CODEX_HOME", codexHome.toString(), Platform.current().homeVariable(), userHome.toString()), project);

			requireThat(sessionRules(result), "rules").contains("personal guidance");
			requireThat(result.error(), "error").isEmpty();
		}
	}

	/**
	 * Verifies path-scoped bundled rules remain lazy.
	 */
	@Test
	public void keepsPathScopedBundledRulesLazy() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory("cat-session-start-"));
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			writeReadingGuidance(plugin);
			Files.writeString(Files.createDirectories(plugin.resolve("rules/common")).resolve("path.md"),
				"---\npaths: [\"*.java\"]\n---\nbundled java rule");
			String rules = sessionRules(invoke(event(project),
				Map.of("PLUGIN_ROOT", plugin.toString()), project));
			requireThat(rules, "rules").contains("Load `" + plugin.resolve("rules/common/path.md") +
				"` only when you read or edit a file inside the project `${CAT_PROJECT_ROOT}" +
				"` whose path relative to it matches [*.java].").doesNotContain("bundled java rule");
		}
	}

	/**
	 * Verifies Codex receives bundled lazy rule paths below the {@code ${CAT_PLUGIN_ROOT}} notation, which its skill
	 * environment rule resolves, instead of absolute paths or references relative to removed rule sources.
	 */
	@Test
	public void resolvesBundledLazyRuleReferences() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory("cat-session-start-"));
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			writeReadingGuidance(plugin);
			Path lazyRule = plugin.resolve("rules/include/java/javadoc.md");
			Files.writeString(Files.createDirectories(plugin.resolve("rules/common")).resolve("rule-routing.md"),
				"Before editing Java, lazy load `../include/java/javadoc.md`.\n");
			Files.createDirectories(lazyRule.getParent());
			Files.writeString(lazyRule, "Javadoc guidance\n");

			String rules = sessionRules(invoke(event(project),
				Map.of("PLUGIN_ROOT", plugin.toString()), project));

			requireThat(rules, "rules").contains("`${CAT_PLUGIN_ROOT}/rules/include/java/javadoc.md`").
				doesNotContain(lazyRule.toString()).doesNotContain("`../include/java/javadoc.md`");
		}
	}

	/**
	 * Verifies Codex receives the hook's plugin root wherever a bundled rule writes the plugin-root directive, while
	 * the {@code ${CAT_PLUGIN_ROOT}} notation stays as written.
	 */
	@Test
	public void statesPluginRootInBundledRules() throws IOException
	{
		// Requirement: R-I5
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory("cat-session-start-"));
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			writeReadingGuidance(plugin);
			Files.writeString(Files.createDirectories(plugin.resolve("rules/codex")).resolve("cat-env.md"),
				"The plugin directory is `" + ProjectRuleLoader.PLUGIN_ROOT_DIRECTIVE + "`. Replace " +
				"`${CAT_PLUGIN_ROOT}` with it.\n");

			String rules = sessionRules(invoke(event(project),
				Map.of("PLUGIN_ROOT", plugin.toString()), project));

			requireThat(rules, "rules").contains("The plugin directory is `" + plugin + "`.").
				contains("`${CAT_PLUGIN_ROOT}`").doesNotContain(ProjectRuleLoader.PLUGIN_ROOT_DIRECTIVE);
		}
	}

	/**
	 * Verifies the hook creates the CAT session directory of the session that the input's {@code session_id} names in the
	 * session's project directory, with its {@code temp} directory, so the agent can create a child directory there
	 * without first creating its parent, and a marker that records the harness, its configuration directory and where
	 * the session's transcript is kept. The hook no longer creates the shared temporary directory.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void createsSessionDirectory() throws IOException
	{
		// Requirement: R-W13
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory("cat-session-start-"));
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			Path configuration = project.resolve("codex-home");
			writeReadingGuidance(plugin);
			Path directory = project.resolve(".cat/sessions").resolve(sessionId());

			HookResult result = invoke(event(project), Map.of("PLUGIN_ROOT", plugin.toString(), "CODEX_HOME",
				configuration.toString()), project);

			requireThat(result.error(), "error").isEmpty();
			requireThat(directory.resolve("temp"), "temp").isDirectory();
			requireThat(Files.exists(project.resolve(".cat/work/temp")), "sharedTempExists").isFalse();
			JsonNode marker = readJson(Files.readString(directory.resolve("session.json"), UTF_8));
			requireThat(marker.path("harness").asString(), "harness").isEqualTo("codex");
			requireThat(marker.path("configuration_directory").asString(), "configurationDirectory").
				isEqualTo(configuration.toString());
			requireThat(marker.path("transcripts").get(0).asString(), "liveTranscript").
				isEqualTo("sessions/**/rollout-*-" + sessionId() + ".jsonl");
			requireThat(marker.path("transcripts").get(1).asString(), "archivedTranscript").
				isEqualTo("archived_sessions/rollout-*-" + sessionId() + ".jsonl");
		}
	}

	/**
	 * Verifies SessionStart removes the CAT session directory of another session whose marker is older than a day and
	 * whose transcript the configuration directory no longer holds, and keeps the directory of a session whose transcript
	 * is archived.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void sweepsGoneSessions() throws IOException
	{
		// Requirement: R-W13
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory("cat-session-start-"));
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			Path configuration = project.resolve("codex-home");
			writeReadingGuidance(plugin);
			String gone = "11111111-1111-4111-8111-111111111111";
			String archived = "22222222-2222-4222-8222-222222222222";
			Path transcript = configuration.resolve("archived_sessions/rollout-2026-10-14T10-00-00-" + archived +
				".jsonl");
			Files.createDirectories(transcript.getParent());
			Files.writeString(transcript, "{}\n", UTF_8);
			Path goneDirectory = writeOldMarker(project, gone, configuration);
			Path archivedDirectory = writeOldMarker(project, archived, configuration);

			HookResult result = invoke(event(project), Map.of("PLUGIN_ROOT", plugin.toString(), "CODEX_HOME",
				configuration.toString()), project);

			requireThat(result.error(), "error").isEmpty();
			requireThat(Files.exists(goneDirectory), "goneExists").isFalse();
			requireThat(archivedDirectory, "archivedDirectory").isDirectory();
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
			Path project = cleanup.add(Files.createTempDirectory("cat-session-start-"));
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			Path configuration = project.resolve("codex-home");
			writeReadingGuidance(plugin);
			String other = "33333333-3333-4333-8333-333333333333";
			Path folder = Files.createDirectories(project.resolve(".cat/work/" + other + "/temp")).getParent();
			Files.writeString(folder.resolve("session.json"), "{\"harness\":\"codex\"}", UTF_8);

			HookResult result = invoke("{\"session_id\":\"" + sessionId() + "\",\"cwd\":" + jsonString(project) +
				",\"source\":\"" + source + "\"}", Map.of("PLUGIN_ROOT", plugin.toString(), "CODEX_HOME",
				configuration.toString()), project);

			requireThat(result.error(), "error").isEmpty();
			requireThat(Files.readString(folder.resolve("session.json"), UTF_8), "marker").
				isEqualTo("{\"harness\":\"codex\"}");
			requireThat(folder.resolve("temp"), "temp").isDirectory();
			requireThat(Files.exists(project.resolve(".cat/sessions/" + other)), "moved").isFalse();
		}
	}

	/**
	 * Verifies that the hook takes the project from the rollout that Codex keeps of the session, the folder that the
	 * session started in, and not from the {@code cwd} of the event, which names another folder, and that no CAT folder
	 * is created in the event's folder.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void projectIsTheFolderInTheRollout() throws IOException
	{
		// Requirement: R-W13
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory("cat-session-start-")).toRealPath();
			Path elsewhere = cleanup.add(Files.createTempDirectory("cat-elsewhere-")).toRealPath();
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			Path codexHome = cleanup.add(Files.createTempDirectory("cat-codex-home-"));
			writeReadingGuidance(plugin);
			CodexRollouts.write(codexHome, sessionId(), sessionId(), project, elsewhere);

			HookResult result = invokeAsGiven(event(elsewhere), Map.of("PLUGIN_ROOT", plugin.toString(),
				"CODEX_HOME", codexHome.toString()), GitProjects.IGNORING);

			requireThat(result.error(), "error").isEmpty();
			requireThat(project.resolve(".cat/sessions").resolve(sessionId()), "sessionDirectory").isDirectory();
			requireThat(Files.exists(elsewhere.resolve(".cat")), "elsewhereCatExists").isFalse();
		}
	}

	/**
	 * Verifies that a session whose rollout does not exist is refused, naming the session and the folder searched, and
	 * that the event's {@code cwd} is not taken as the project.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void refusesSessionWithoutRollout() throws IOException
	{
		// Requirement: R-W13
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory("cat-session-start-")).toRealPath();
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			Path codexHome = cleanup.add(Files.createTempDirectory("cat-codex-home-"));
			writeReadingGuidance(plugin);

			HookResult result = invokeAsGiven(event(project), Map.of("PLUGIN_ROOT", plugin.toString(),
				"CODEX_HOME", codexHome.toString()), GitProjects.IGNORING);

			assertStopped(result, "withoutRollout");
			requireThat(result.error(), "error").contains(sessionId()).contains(codexHome.toString());
			requireThat(Files.exists(project.resolve(".cat")), "projectCatExists").isFalse();
		}
	}

	/**
	 * Verifies the hook refuses a {@code session_id} that is not a UUID in canonical form and creates no CAT session
	 * directory.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void rejectsNonCanonicalSessionId() throws IOException
	{
		// Requirement: R-W13
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory("cat-session-start-"));
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			writeReadingGuidance(plugin);

			HookResult result = invoke("{\"session_id\":\"{" + sessionId() + "}\",\"cwd\":" + jsonString(project) + "}",
				Map.of("PLUGIN_ROOT", plugin.toString()), project);

			assertStopped(result, "nonCanonical");
			requireThat(result.error(), "error").contains("not a UUID in canonical form");
			requireThat(Files.exists(project.resolve(".cat/sessions")), "sessionsRootExists").isFalse();
		}
	}

	/**
	 * Verifies that SessionStart stops a session whose project folder is the user's home folder, tells the user that
	 * the home folder cannot be a CAT project, and creates no CAT session directory in the home folder.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void refusesHomeFolderProject() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(Files.createTempDirectory("cat-home-"));
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			writeReadingGuidance(plugin);

			HookResult result = invoke(event(home), Map.of("PLUGIN_ROOT", plugin.toString(),
				Platform.current().homeVariable(), home.toString()), home);

			assertStopped(result, "homeFolder");
			requireThat(readResponse(result).path("systemMessage").asString(), "systemMessage").
				contains("cannot be a CAT project").contains("Open a folder below the home folder");
			requireThat(Files.exists(home.resolve(".cat/sessions")), "sessionsRootExists").isFalse();
		}
	}

	/**
	 * Verifies that the folder that the rollout names takes precedence over the {@code cwd} of the event.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void prefersRolloutFolderToEventCwd() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path eventFolder = cleanup.add(Files.createTempDirectory("cat-event-folder-"));
			Path rolloutProject = cleanup.add(Files.createTempDirectory("cat-rollout-project-"));
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			writeReadingGuidance(plugin);
			Files.writeString(Files.createDirectories(eventFolder.resolve(".cat/rules/common")).resolve("rule.md"),
				"event folder");
			Files.writeString(Files.createDirectories(rolloutProject.resolve(".cat/rules/common")).resolve("rule.md"),
				"rollout project");

			String rules = sessionRules(invoke(event(eventFolder), Map.of("PLUGIN_ROOT",
				plugin.toString()), rolloutProject));

			requireThat(rules, "rules").contains("rollout project").doesNotContain("event folder");
		}
	}

	/**
	 * Verifies that the bundled Codex rules that SessionStart writes state the project directory that the hook resolved,
	 * and that directory's session temporary directory, as literal paths, even when the hook process runs in a
	 * subdirectory of the project, so the agent never takes either directory from its own working directory.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void statesProjectDirectoryInSessionRules() throws IOException
	{
		// Requirement: R-W13
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory("cat-session-start-")).toAbsolutePath().normalize();
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			copyBundledRules(plugin);
			Path module = Files.createDirectories(project.resolve("module"));

			HookResult result = invoke(event(module), Map.of("PLUGIN_ROOT", plugin.toString()), project);

			requireThat(result.error(), "error").isEmpty();
			assertStatesProjectDirectories(sessionRules(result), project, sessionId(), module);
		}
	}

	/**
	 * Verifies that the bundled Codex rules that SessionStart writes state the user rule directory as a literal path
	 * when the user has one, and do not mention it when the user has none.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void statesUserRulesInSessionRules() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory("cat-session-start-")).toAbsolutePath().normalize();
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			Path userHome = cleanup.add(Files.createTempDirectory("cat-user-home-")).toAbsolutePath().normalize();
			Path emptyHome = cleanup.add(Files.createTempDirectory("cat-empty-home-"));
			copyBundledRules(plugin);
			Path personal = userHome.resolve(".cat/rules/common/personal.md");
			Files.createDirectories(personal.getParent());
			Files.writeString(personal, "personal guidance");
			String homeVariable = Platform.current().homeVariable();

			String withUserRules = sessionRules(invoke(event(project), Map.of("PLUGIN_ROOT", plugin.toString(),
				homeVariable, userHome.toString()), project));
			String withoutUserRules = sessionRules(invoke(event(project), Map.of("PLUGIN_ROOT", plugin.toString(),
				homeVariable, emptyHome.toString()), project));

			requireThat(withUserRules, "withUserRules").
				contains("`CAT_USER_RULES` is `" + userHome.resolve(".cat/rules") + "`").
				doesNotContain(ProjectRuleLoader.USER_RULES_DIRECTIVE);
			requireThat(withoutUserRules, "withoutUserRules").doesNotContain("CAT_USER_RULES").
				doesNotContain(ProjectRuleLoader.USER_RULES_DIRECTIVE).contains("`CAT_PROJECT_ROOT` is `" + project + "`");
		}
	}

	/**
	 * Verifies that SessionStart shows the user, rather than the agent, a warning naming a user rule's bare reference
	 * relative to its own directory and its replacement, still delivers the rule, and shows no warning without one.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void warnsUserAboutRelativeRuleReference() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory("cat-session-start-")).toAbsolutePath().normalize();
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			Path userHome = cleanup.add(Files.createTempDirectory("cat-user-home-")).toAbsolutePath().normalize();
			Path cleanHome = cleanup.add(Files.createTempDirectory("cat-clean-home-")).toAbsolutePath().normalize();
			copyBundledRules(plugin);
			Path personal = userHome.resolve(".cat/rules/common/personal.md");
			Files.createDirectories(personal.getParent());
			Files.writeString(personal, "# Personal\n\nBefore reviewing, load `review.md`.\n");
			Files.writeString(personal.resolveSibling("review.md"), "Review guidance");
			Path cleanRule = cleanHome.resolve(".cat/rules/common/personal.md");
			Files.createDirectories(cleanRule.getParent());
			Files.writeString(cleanRule, "# Personal\n\nFor example, `docs/example.md`.\n");
			String homeVariable = Platform.current().homeVariable();

			HookResult warned = invoke(event(project), Map.of("PLUGIN_ROOT", plugin.toString(), homeVariable,
				userHome.toString()), project);
			// Both sessions share one rules file, so the first session's rules are read before the second starts
			String warnedRules = sessionRules(warned);
			HookResult clean = invoke(event(project), Map.of("PLUGIN_ROOT", plugin.toString(), homeVariable,
				cleanHome.toString()), project);

			Path listFile = project.resolve(".cat/sessions").resolve(sessionId()).resolve("relative-rule-references.md");
			requireThat(readResponse(warned).path("systemMessage").asString(), "systemMessage").
				contains(personal + ":3: `review.md`").
				contains("`${CAT_USER_RULES}/common/review.md`").
				contains("Replace each rule reference listed in `" + listFile + "` with the form shown for it.");
			requireThat(warnedRules, "rules").contains("Before reviewing, load").
				doesNotContain("relative to the rule's own directory");
			requireThat(readResponse(clean).has("systemMessage"), "clean.hasSystemMessage").isFalse();
			requireThat(Files.exists(listFile), "listFileAfterFix").isFalse();
		}
	}

	/**
	 * Verifies that the SessionStart that creates the session's CAT session directory in a project where Git does not
	 * ignore it adds CAT's lines to the project's {@code .gitignore} and tells the user through {@code systemMessage},
	 * which Codex shows the user, and that a later SessionStart of the same session says nothing about it.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void tellsUserAboutAddedIgnoreLines() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory("cat-session-start-")).toAbsolutePath().normalize();
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			copyBundledRules(plugin);
			Map<String, String> environment = Map.of("PLUGIN_ROOT", plugin.toString(),
				Platform.current().homeVariable(), project.resolveSibling(project.getFileName() + "-home").toString());

			HookResult first = invoke(event(project), environment, project, GitProjects.NOT_IGNORING);
			HookResult second = invoke(event(project), environment, project, GitProjects.NOT_IGNORING);

			requireThat(readResponse(first).path("systemMessage").asString(), "systemMessage").
				contains("CAT added /.cat/sessions/ to " + project.resolve(".gitignore")).
				contains("Commit the change when convenient.");
			requireThat(Files.readString(project.resolve(".gitignore"), UTF_8), "gitignore").
				isEqualTo("# Per-session files of the CAT plugin for Claude Code and Codex " +
					"(https://github.com/holdmyspot-com/cat)\n/.cat/sessions/\n");
			requireThat(readResponse(second).has("systemMessage"), "second.hasSystemMessage").isFalse();
		}
	}

	/**
	 * Verifies that SessionStart lists every relative rule reference in the session's directory, and that SubagentStart
	 * of a subagent that shares that directory neither writes the list nor warns.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void listsReferencesAtSessionStartOnly() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory("cat-session-start-")).toAbsolutePath().normalize();
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			copyBundledRules(plugin);
			Path rule = project.resolve(".cat/rules/common/team.md");
			Files.createDirectories(rule.getParent());
			Files.writeString(rule, "# Team\n\nLoad `build.md`.\n");
			Files.writeString(rule.resolveSibling("build.md"), "Build guidance");
			Path listFile = project.resolve(".cat/sessions").resolve(sessionId()).resolve("relative-rule-references.md");
			ByteArrayOutputStream subagentOutput = new ByteArrayOutputStream();
			ByteArrayOutputStream subagentError = new ByteArrayOutputStream();

			Path codexHome = cleanup.add(Files.createTempDirectory("cat-codex-home-"));
			CodexRollouts.write(codexHome, sessionId(), sessionId(), project, project);
			CodexSubagentStartHookSecrets.getCodexSubagentStartHookAccess().run(new String[0],
				new ByteArrayInputStream(("{\"session_id\":\"" + sessionId() + "\",\"cwd\":" + jsonString(project) +
					",\"agent_type\":\"cat:worker\"}").getBytes(UTF_8)), subagentOutput,
				new PrintStream(subagentError, true, UTF_8), Map.of("PLUGIN_ROOT", plugin.toString(),
					"CODEX_HOME", codexHome.toString(),
					Platform.current().homeVariable(), project.resolveSibling(project.getFileName() + "-home").toString()),
				Yielding.waiting(), GitProjects.IGNORING);
			requireThat(readJson(subagentOutput.toString(UTF_8)).has("systemMessage"), "subagent.hasSystemMessage").
				isFalse();
			requireThat(Files.exists(listFile), "listFileAfterSubagentStart").isFalse();

			HookResult warned = invoke(event(project), Map.of("PLUGIN_ROOT", plugin.toString(),
				"CODEX_HOME", codexHome.toString()), project);

			requireThat(Files.readString(listFile, UTF_8), "list").isEqualTo(rule + ":3: `build.md` is relative to " +
				"the rule's directory; write `${CAT_PROJECT_ROOT}/.cat/rules/common/build.md`\n");
			requireThat(readResponse(warned).has("systemMessage"), "warned.hasSystemMessage").isTrue();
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
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory("cat-session-start-")).toAbsolutePath().normalize();
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			copyBundledRules(plugin);
			Path rule = project.resolve(".cat/rules/common/team.md");
			Files.createDirectories(rule.getParent());
			Files.writeString(rule, "# Team\n\nBefore building, load `build.md`.\n");
			Files.writeString(rule.resolveSibling("build.md"), "Build guidance");
			// A directory where the list file belongs makes writing the file fail
			Path listFile = Files.createDirectories(project.resolve(".cat/sessions").resolve(sessionId()).
				resolve("relative-rule-references.md/blocked")).getParent();

			HookResult result = invoke(event(project), Map.of("PLUGIN_ROOT", plugin.toString()), project);

			requireThat(readResponse(result).path("systemMessage").asString(), "systemMessage").
				contains(rule + ":3: `build.md`");
			requireThat(sessionRules(result), "rules").contains("Before building, load");
			requireThat(result.error(), "error").contains("CAT could not update the list of relative rule references in " +
				listFile);
		}
	}

	/**
	 * Copies the bundled Codex rules, their common request-execution dependency and the common guidance on questions
	 * for the user that a Codex rule includes into a plugin directory.
	 *
	 * @param plugin the plugin directory
	 * @throws IOException if the rules cannot be copied
	 */
	static void copyBundledRules(Path plugin) throws IOException
	{
		Path commonSource = Path.of("../../common/rules/src/main/resources/rules");
		for (String commonFile : List.of("common/request-execution.md",
			"include/common/questions-for-the-user-content.md"))
		{
			Path copy = plugin.resolve("rules").resolve(commonFile);
			Files.createDirectories(copy.getParent());
			Files.copy(commonSource.resolve(commonFile), copy);
		}

		Path source = Path.of("../rules/src/main/resources/rules/codex");
		Path target = plugin.resolve("rules/codex");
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
	 * Requires that rules state a project directory and a session's temporary directory in it as literal paths, that
	 * the temporary directory exists, and that the rules neither define the project directory through the agent's
	 * environment context nor name the directory that the hook process ran in.
	 *
	 * @param rules the rendered rules
	 * @param project the project directory that the hook resolved
	 * @param sessionId the ID that names the session's CAT session directory
	 * @param module the directory that the hook process ran in
	 * @throws IOException if the temporary directory cannot be inspected
	 */
	static void assertStatesProjectDirectories(String rules, Path project, String sessionId, Path module)
		throws IOException
	{
		Path temp = project.resolve(".cat/sessions").resolve(sessionId).resolve("temp");
		requireThat(rules, "rules").contains("`CAT_PROJECT_ROOT` is `" + project + "`").
			contains("`CAT_TEMP` is `" + temp + "`").
			doesNotContain("`<cwd>` element").
			doesNotContain(module.toString());
		requireThat(temp, "temp").isDirectory();
	}

	/**
	 * Verifies a hook input without {@code cwd} still takes the project from the rollout.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void needsNoCwdInEvent() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory("cat-session-start-"));
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			writeReadingGuidance(plugin);
			Files.writeString(Files.createDirectories(project.resolve(".cat/rules/common")).resolve("rule.md"),
				"rollout project");

			HookResult result = invoke("{\"session_id\":\"" + sessionId() + "\"}", Map.of("PLUGIN_ROOT",
				plugin.toString()), project);

			requireThat(sessionRules(result), "rules").contains("rollout project");
			requireThat(result.error(), "error").isEmpty();
		}
	}

	/**
	 * Verifies the hook writes the session's rules to a file named after the session, and sends only the guidance on
	 * reading a file whole followed by a pointer that tells the agent to read that file whole before anything else.
	 */
	@Test
	public void deliversRulesThroughSessionFile() throws IOException
	{
		// Requirement: R-W13
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory("cat-session-start-"));
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			writeReadingGuidance(plugin);
			Files.writeString(Files.createDirectories(plugin.resolve("rules/codex")).resolve("cat-env.md"),
				"# CAT Environment\n\nEnvironment guidance\n\n" + CAT_TEMP_RULE);
			Files.writeString(Files.createDirectories(project.resolve(".cat/rules/common")).resolve("rule.md"),
				"project guidance");

			HookResult result = invoke(event(project), Map.of("PLUGIN_ROOT", plugin.toString()), project);

			Path rulesFile = project.resolve(".cat/sessions").resolve(sessionId()).resolve("rules.md");
			requireThat(context(result), "context").
				startsWith("# Reading Command Output\n\nRun `" + plugin.resolve("bin/run-part") + "`.\n\n# CAT Rules\n\n").
				contains("CAT's rules for this session are in `" + rulesFile + "`. Read that whole file, as described " +
					"above, before you plan, run another command, or respond, even when you could answer the request " +
					"without it, then apply every instruction in it for the rest of this conversation.").
				doesNotContain("Environment guidance").doesNotContain("project guidance");
			requireThat(Files.readString(rulesFile, UTF_8), "rules").startsWith("# CAT Environment").
				contains("project guidance").doesNotContain("# Reading Command Output").
				contains("`CAT_TEMP` is `${CAT_PROJECT_ROOT}/.cat/sessions/" + sessionId() + "/temp`.");
			requireThat(result.error(), "error").isEmpty();
		}
	}

	/**
	 * Verifies that, without the guidance on reading a file whole, the hook sends every rule in its response and writes
	 * no rules file, because the agent would have no instruction on how to read that file whole.
	 */
	@Test
	public void inlinesRulesWithoutReadingGuidance() throws IOException
	{
		// Requirement: R-W13
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory("cat-session-start-"));
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			Files.writeString(Files.createDirectories(plugin.resolve("rules/codex")).resolve("cat-env.md"),
				"# CAT Environment\n\nEnvironment guidance\n\n" + CAT_TEMP_RULE);
			Files.writeString(Files.createDirectories(project.resolve(".cat/rules/common")).resolve("rule.md"),
				"project guidance");

			HookResult result = invoke(event(project), Map.of("PLUGIN_ROOT", plugin.toString()), project);

			requireThat(context(result), "context").contains("Environment guidance").contains("project guidance").
				doesNotContain("CAT's rules for this session are in").
				contains("`CAT_TEMP` is `${CAT_PROJECT_ROOT}/.cat/sessions/" + sessionId() + "/temp`.");
			requireThat(Files.exists(project.resolve(".cat/sessions").resolve(sessionId()).resolve("rules.md")),
				"rulesFileExists").isFalse();
			requireThat(result.error(), "error").isEmpty();
		}
	}

	/**
	 * Verifies the hook stops the session when the harness omits the session identifier that names its rules file.
	 */
	@Test
	public void rejectsMissingSessionId() throws IOException
	{
		// Requirement: R-W13
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory("cat-session-start-"));
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			writeReadingGuidance(plugin);

			HookResult result = invoke("{\"cwd\":" + jsonString(project) + "}", Map.of("PLUGIN_ROOT", plugin.toString()),
				project);

			assertStopped(result, "missingSessionId");
			requireThat(result.error(), "error").contains("session_id");
		}
	}

	/**
	 * Verifies malformed input, missing installation directories, and invalid rules fail safely.
	 */
	@Test
	public void failsSafelyForInvalidInputsAndRules() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory("cat-session-start-"));
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			writeReadingGuidance(plugin);
			Files.writeString(Files.createDirectories(project.resolve(".cat/rules/common")).resolve("rule.md"),
				"---\npaths:");

			HookResult malformed = invoke("{", Map.of("PLUGIN_ROOT", plugin.toString()), project);
			HookResult missingInstallDirectory = invoke("{}", Map.of("CAT_INSTALL_DIR", project.toString()), project);
			HookResult invalidRule = invoke(event(project), Map.of("PLUGIN_ROOT", plugin.toString()), project);
			HookResult oversized = invoke("x".repeat(1_048_577), Map.of("PLUGIN_ROOT", plugin.toString()),
				project);

			assertStopped(malformed, "malformed");
			assertStopped(missingInstallDirectory, "missingInstallDirectory");
			assertStopped(invalidRule, "invalidRule");
			assertStopped(oversized, "oversized");
			requireThat(malformed.error(), "malformedError").contains("CAT SessionStart:");
			requireThat(missingInstallDirectory.error(), "missingInstallDirectoryError").
				contains("Codex PLUGIN_ROOT is not set");
			requireThat(invalidRule.error(), "invalidRuleError").contains("Unterminated frontmatter");
			requireThat(oversized.error(), "oversizedError").contains("input is too large");
		}
	}

	/**
	 * Verifies invalid project roots and unsafe or oversized rule files fail safely.
	 */
	@Test
	public void failsForUnsafeRootsAndRules() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory("cat-session-start-"));
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			writeReadingGuidance(plugin);
			Path outsideDirectory = cleanup.add(Files.createTempDirectory("cat-outside-rule-"));
			Path outside = outsideDirectory.resolve("outside.md");
			Files.writeString(outside, "outside rule");
			Path rules = Files.createDirectories(project.resolve(".cat/rules/common"));
			Files.createSymbolicLink(rules.resolve("unsafe.md"), outside);

			HookResult invalidProject = invoke(event(project), Map.of("PLUGIN_ROOT", plugin.toString()),
				project.resolve("missing"));
			HookResult unsafeRule = invoke(event(project), Map.of("PLUGIN_ROOT", plugin.toString()), project);
			Files.delete(rules.resolve("unsafe.md"));
			Files.writeString(rules.resolve("large.md"), "x".repeat(1_048_577));
			HookResult oversizedRule = invoke(event(project), Map.of("PLUGIN_ROOT", plugin.toString()), project);

			assertStopped(invalidProject, "invalidProject");
			assertStopped(unsafeRule, "unsafeRule");
			assertStopped(oversizedRule, "oversizedRule");
			requireThat(invalidProject.error(), "invalidProjectError").contains("which is not a folder");
			requireThat(unsafeRule.error(), "unsafeRuleError").
				contains("CAT rule must be a regular file, not a symbolic link").
				contains("Replace the symbolic link");
			requireThat(oversizedRule.error(), "oversizedRuleError").contains("CAT rule is too large");
		}
	}

	/**
	 * Verifies a failed SessionStart response stops the current turn and explains the failure.
	 *
	 * @param result the captured hook result
	 * @param name the assertion-name prefix
	 * @throws IOException if the response is not JSON
	 */
	private static void assertStopped(HookResult result, String name) throws IOException
	{
		JsonNode envelope = readResponse(result);
		requireThat(envelope.has("continue"), name + "ContinueField").isTrue();
		requireThat(envelope.path("continue").asBoolean(), name + "Continue").isFalse();
		requireThat(envelope.path("stopReason").asString(), name + "StopReason").isNotBlank();
		requireThat(envelope.path("systemMessage").asString(), name + "SystemMessage").isNotBlank();
	}

	/**
	 * Verifies that a SessionStart whose sandbox lets the session's commands write a folder on {@code PATH} tells the
	 * user, through {@code systemMessage}, which folder and which setting grants the write, and keeps both out of the
	 * agent's context.
	 *
	 * @param grant what the configuration file adds to the writable roots, in TOML
	 * @param setting the setting that the message names
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test(dataProvider = "writeGrants")
	public void warnsOfWritablePathFolder(String grant, String setting) throws IOException
	{
		// Requirement: R-I29
		// Requirement: R-I25
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			writeReadingGuidance(plugin);
			CodexParentSession session = new CodexParentSession(cleanup.add(Files.createTempDirectory("codex-hook")));
			Path tools = session.folder("other/tools");
			Path bin = Files.createDirectories(tools.resolve("bin"));
			Path configuration = session.write("home/.codex/config.toml", """
				sandbox_mode = "workspace-write"
				[sandbox_workspace_write]
				""" + grant.formatted(CodexParentSession.toml(tools)));

			HookResult result = invokeInSandbox(event(session.project()), session, plugin, bin);

			requireThat(result.error(), "error").isEmpty();
			JsonNode response = readResponse(result);
			requireThat(response.path("systemMessage").asString(), "systemMessage").contains(bin.toString()).
				contains(setting);
			requireThat(response.path("systemMessage").asString(), "systemMessage").
				contains(configuration.toString()).contains(WritablePathEntries.COVERAGE);
			requireSessionContinues(response);
			requireThat(context(result), "context").doesNotContain(bin.toString());
		}
	}

	/**
	 * Returns the settings that grant a sandbox write, which the session-start check names.
	 *
	 * @return the TOML that grants the write, and the setting that the message names
	 */
	@DataProvider
	public static Object[][] writeGrants()
	{
		return new Object[][]{{"writable_roots = [%s]\n", "sandbox_workspace_write.writable_roots"}};
	}

	/**
	 * Verifies that a SessionStart whose project folder holds a folder of {@code PATH} names the working directory as
	 * what grants the write, because Codex's {@code workspace-write} mode always lets commands write it.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void warnsOfPathFolderInProject() throws IOException
	{
		// Requirement: R-I25
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			writeReadingGuidance(plugin);
			CodexParentSession session = new CodexParentSession(cleanup.add(Files.createTempDirectory("codex-hook")));
			session.write("home/.codex/config.toml", "sandbox_mode = \"workspace-write\"\n");
			Path bin = Files.createDirectories(session.project().resolve("node_modules/.bin"));

			HookResult result = invokeInSandbox(event(session.project()), session, plugin, bin);

			requireThat(readResponse(result).path("systemMessage").asString(), "systemMessage").
				contains(bin.toString()).contains("working directory");
		}
	}

	/**
	 * Verifies that a SessionStart on Windows checks the folders on {@code PATH} against the machine-wide
	 * configuration in the program data folder: a folder that its {@code writable_roots} grants is reported.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void warnsOfWritablePathFolderOnWindows() throws IOException
	{
		// Requirement: R-I31
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			writeReadingGuidance(plugin);
			CodexParentSession session = new CodexParentSession(cleanup.add(Files.createTempDirectory("codex-hook")));
			Path tools = session.folder("other/tools");
			Path bin = Files.createDirectories(tools.resolve("bin"));
			session.onWindows((key, name) -> Optional.empty());
			session.writeSystem("config.toml", """
				sandbox_mode = "workspace-write"
				[sandbox_workspace_write]
				writable_roots = [%s]
				""".formatted(CodexParentSession.toml(tools)));

			HookResult result = invokeInSandbox(event(session.project()), session, plugin, bin);

			requireThat(result.error(), "error").isEmpty();
			requireThat(readResponse(result).path("systemMessage").asString(), "systemMessage").contains(bin.toString()).
				contains("sandbox_workspace_write.writable_roots");
		}
	}

	/**
	 * Verifies that a SessionStart on Windows, where Windows names no program data folder, tells the user that it
	 * could not check the folders on {@code PATH}, and why, because the machine-wide files that it reads from the
	 * fallback folder may not be the ones that Codex reads.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void reportsUnknownProgramDataOnWindows() throws IOException
	{
		// Requirement: R-I31
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			writeReadingGuidance(plugin);
			CodexParentSession session = new CodexParentSession(cleanup.add(Files.createTempDirectory("codex-hook")));
			Path bin = Files.createDirectories(session.folder("other/tools").resolve("bin"));
			session.write("home/.codex/config.toml", "sandbox_mode = \"workspace-write\"\n");
			session.onWindowsWithoutProgramData("SHGetKnownFolderPath failed with HRESULT 0x80070005");

			HookResult result = invokeInSandbox(event(session.project()), session, plugin, bin);

			requireThat(readResponse(result).path("systemMessage").asString(), "systemMessage").
				contains("could not check the folders on PATH").contains("0x80070005");
			requireThat(result.error(), "error").contains("0x80070005");
		}
	}

	/**
	 * Returns the user's configurations and machine-wide requirements under which Codex on native Windows runs the
	 * session in an implementation other than {@code mxc}, in none, or in one that CAT cannot tell.
	 *
	 * @return each configuration and requirements, empty if absent
	 */
	@DataProvider
	public static Object[][] recommendingMxc()
	{
		String mxc = "[windows]\nsandbox = \"mxc\"\n";
		return new Object[][]{{"[windows]\nsandbox = \"elevated\"\n", ""},
			{"[windows]\nsandbox = \"unelevated\"\n", ""}, {"", ""},
			{mxc + "[features]\nprefer_mxc = true\n", ""}, {mxc + "allow_mxc = true\n", ""},
			{mxc, "[windows]\nallow_mxc = true\n"},
			{mxc, "[windows]\nallowed_sandbox_implementations = [\"elevated\"]\n"}};
	}

	/**
	 * Verifies that a SessionStart on native Windows recommends Codex's {@code mxc} implementation to the user when the
	 * session runs in another one, in none, or in one that CAT cannot tell, and still injects the rules.
	 *
	 * @param configuration the user's configuration
	 * @param requirements  the machine-wide requirements
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test(dataProvider = "recommendingMxc")
	public void recommendsMxcOnWindows(String configuration, String requirements) throws IOException
	{
		// Requirement: R-I38, R-I47
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			writeReadingGuidance(plugin);
			CodexParentSession session = new CodexParentSession(cleanup.add(Files.createTempDirectory("codex-hook")));
			Path bin = Files.createDirectories(session.folder("other/tools").resolve("bin"));
			session.onWindows((key, name) -> Optional.empty());
			session.write("home/.codex/config.toml", configuration);
			if (!requirements.isEmpty())
				session.writeSystem("requirements.toml", requirements);

			HookResult result = invokeInSandbox(event(session.project()), session, plugin, bin);

			requireThat(readResponse(result).path("systemMessage").asString(), "systemMessage").
				contains("[windows] sandbox = \"mxc\"").contains("26100.9278").contains("26200.9278").
				contains("Windows Server").doesNotContain("could not check");
			requireThat(context(result), "context").contains("CAT's rules for this session are in");
		}
	}

	/**
	 * Verifies that a SessionStart recommends nothing about the Windows sandbox when Codex runs the session in
	 * {@code mxc}, by the user's configuration, the launch's override or the requirements, or off Windows.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void recommendsNothingUnderMxcOrOffWindows() throws IOException
	{
		// Requirement: R-I38, R-I47
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			writeReadingGuidance(plugin);
			CodexParentSession offWindows = new CodexParentSession(cleanup.add(Files.createTempDirectory("codex-hook")));
			Path bin = Files.createDirectories(offWindows.folder("other/tools").resolve("bin"));
			offWindows.write("home/.codex/config.toml", "[windows]\nsandbox = \"elevated\"\n");
			requireThat(readResponse(invokeInSandbox(event(offWindows.project()), offWindows, plugin, bin)).
				path("systemMessage").asString(""), "offWindows").doesNotContain("mxc");

			CodexParentSession selected = new CodexParentSession(cleanup.add(Files.createTempDirectory("codex-hook")));
			bin = Files.createDirectories(selected.folder("other/tools").resolve("bin"));
			selected.onWindows((key, name) -> Optional.empty());
			selected.write("home/.codex/config.toml", "[windows]\nsandbox = \"mxc\"\n");
			requireThat(readResponse(invokeInSandbox(event(selected.project()), selected, plugin, bin)).
				path("systemMessage").asString(""), "selected").doesNotContain("mxc");

			CodexParentSession overridden = new CodexParentSession(cleanup.add(Files.createTempDirectory("codex-hook")));
			bin = Files.createDirectories(overridden.folder("other/tools").resolve("bin"));
			overridden.onWindows((key, name) -> Optional.empty());
			overridden.write("home/.codex/config.toml", "[windows]\nsandbox = \"elevated\"\n");
			CodexHookSandbox sandbox = overridden.sandbox("-c", "windows.sandbox=\"mxc\"", "exec",
				"--skip-git-repo-check", "summarize");
			requireThat(readResponse(invokeInSandbox(event(overridden.project()), overridden, plugin, bin, sandbox)).
				path("systemMessage").asString(""), "overridden").doesNotContain("mxc");

			CodexParentSession required = new CodexParentSession(cleanup.add(Files.createTempDirectory("codex-hook")));
			bin = Files.createDirectories(required.folder("other/tools").resolve("bin"));
			required.onWindows((key, name) -> Optional.empty());
			required.write("home/.codex/config.toml", "[windows]\nsandbox = \"elevated\"\n");
			required.writeSystem("requirements.toml", "[windows]\nrequire_mxc = true\n");
			requireThat(readResponse(invokeInSandbox(event(required.project()), required, plugin, bin)).
				path("systemMessage").asString(""), "required").doesNotContain("mxc");
		}
	}

	/**
	 * Verifies that a SessionStart adds nothing for the user when no folder on {@code PATH} is writable by the
	 * sandbox, and when the session has no sandbox, including a session that no layer gives a sandbox mode.
	 *
	 * @param configuration the user's configuration, with the folder that grants the write in place of {@code %s}
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test(dataProvider = "quietConfigurations")
	public void addsNothingWhenNoPathFolderIsWritable(String configuration) throws IOException
	{
		// Requirement: R-I25
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			writeReadingGuidance(plugin);
			CodexParentSession session = new CodexParentSession(cleanup.add(Files.createTempDirectory("codex-hook")));
			Path tools = session.folder("other/tools");
			Path bin = Files.createDirectories(tools.resolve("bin"));
			session.write("home/.codex/config.toml", configuration.formatted(CodexParentSession.toml(tools)));

			HookResult result = invokeInSandbox(event(session.project()), session, plugin, bin);

			requireThat(readResponse(result).has("systemMessage"), "hasSystemMessage").isFalse();
			requireThat(result.error(), "error").isEmpty();
		}
	}

	/**
	 * Returns the configurations whose session-start check tells the user nothing.
	 *
	 * @return each configuration, with the folder that it grants in place of {@code %s}
	 */
	@DataProvider
	public static Object[][] quietConfigurations()
	{
		String roots = "[sandbox_workspace_write]\nwritable_roots = [%s]\n";
		return new Object[][]{{"sandbox_mode = \"read-only\"\n"}, {"sandbox_mode = \"danger-full-access\"\n"},
			{"sandbox_mode = \"read-only\"\n" + roots}, {"sandbox_mode = \"danger-full-access\"\n" + roots},
			{roots}, {""}};
	}

	/**
	 * Verifies that a SessionStart whose configuration sets no sandbox mode, and so has no sandbox, adds nothing for
	 * the user about a folder of {@code PATH} in the project, which the working directory's grant would cover in a
	 * sandbox.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void addsNothingForUnsandboxedProject() throws IOException
	{
		// Requirement: R-I25
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			writeReadingGuidance(plugin);
			CodexParentSession session = new CodexParentSession(cleanup.add(Files.createTempDirectory("codex-hook")));
			session.write("home/.codex/config.toml", "[sandbox_workspace_write]\nwritable_roots = [" +
				CodexParentSession.toml(session.folder("other/tools")) + "]\n");
			Path bin = Files.createDirectories(session.project().resolve("node_modules/.bin"));

			HookResult result = invokeInSandbox(event(session.project()), session, plugin, bin);

			requireThat(readResponse(result).has("systemMessage"), "hasSystemMessage").isFalse();
			requireThat(result.error(), "error").isEmpty();
		}
	}

	/**
	 * Verifies that a SessionStart whose configuration layers disagree on whether the sandbox is on tells the user that
	 * the folder on {@code PATH} may be writable, because CAT cannot tell which mode the session runs in.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void warnsOfPossiblyWritablePathFolder() throws IOException
	{
		// Requirement: R-I29
		// Requirement: R-I25
		// Requirement: R-I27
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			writeReadingGuidance(plugin);
			CodexParentSession session = new CodexParentSession(cleanup.add(Files.createTempDirectory("codex-hook")));
			Path bin = Files.createDirectories(session.folder("other/tools").resolve("bin"));
			session.write("home/.codex/config.toml", "sandbox_mode = \"danger-full-access\"\n" +
				"[profiles.dev]\nsandbox_mode = \"workspace-write\"\n[sandbox_workspace_write]\nwritable_roots = [" +
				CodexParentSession.toml(session.folder("other/tools")) + "]\n");

			HookResult result = invokeInSandbox(event(session.project()), session, plugin, bin);

			requireThat(readResponse(result).path("systemMessage").asString(), "systemMessage").contains(bin.toString()).
				contains("may be writable").contains("sandbox_workspace_write.writable_roots").
				contains(WritablePathEntries.COVERAGE);
		}
	}

	/**
	 * Verifies that a SessionStart whose configuration grants a pattern that may match a folder of {@code PATH} tells
	 * the user that the folder may be writable and names the setting.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void warnsOfPossibleFolderForPatternGrant() throws IOException
	{
		// Requirement: R-I27
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			writeReadingGuidance(plugin);
			CodexParentSession session = new CodexParentSession(cleanup.add(Files.createTempDirectory("codex-hook")));
			Path bin = Files.createDirectories(session.folder("other/tools").resolve("bin"));
			Path configuration = session.write("home/.codex/config.toml", "sandbox_mode = \"workspace-write\"\n" +
				"[sandbox_workspace_write]\nwritable_roots = [" +
				CodexParentSession.toml(session.folder("other/tools") + File.separator + "b*") + "]\n");

			HookResult result = invokeInSandbox(event(session.project()), session, plugin, bin);

			requireThat(readResponse(result).path("systemMessage").asString(), "systemMessage").contains(bin.toString()).
				contains("may be writable").contains("sandbox_workspace_write.writable_roots").
				contains(configuration.toString());
		}
	}

	/**
	 * Verifies that a SessionStart whose configuration gives a grant a value of the wrong type tells the user that the
	 * folder on {@code PATH} may be writable and names the setting, instead of saying that it could not check.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void warnsOfPossibleFolderForWrongTypeGrant() throws IOException
	{
		// Requirement: R-I27
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			writeReadingGuidance(plugin);
			CodexParentSession session = new CodexParentSession(cleanup.add(Files.createTempDirectory("codex-hook")));
			Path bin = Files.createDirectories(session.folder("other/tools").resolve("bin"));
			Path configuration = session.write("home/.codex/config.toml", "sandbox_mode = \"workspace-write\"\n" +
				"[sandbox_workspace_write]\nwritable_roots = \"/some/folder\"\n");

			HookResult result = invokeInSandbox(event(session.project()), session, plugin, bin);

			requireThat(readResponse(result).path("systemMessage").asString(), "systemMessage").contains(bin.toString()).
				contains("may be writable").contains("sandbox_workspace_write.writable_roots").
				contains(configuration.toString()).doesNotContain("could not check").doesNotContain("could not read");
		}
	}

	/**
	 * Verifies that a SessionStart whose configuration cannot be read tells the user, in {@code systemMessage}, which
	 * file CAT could not read, and writes the same reason to its diagnostic output.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void tellsUserOfUnreadableConfiguration() throws IOException
	{
		// Requirement: R-I29
		// Requirement: R-I30
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			writeReadingGuidance(plugin);
			CodexParentSession session = new CodexParentSession(cleanup.add(Files.createTempDirectory("codex-hook")));
			Path bin = Files.createDirectories(session.folder("other/tools").resolve("bin"));
			Path configuration = session.write("home/.codex/config.toml", "sandbox_mode = [\"not a mode\"\n");

			HookResult result = invokeInSandbox(event(session.project()), session, plugin, bin);

			requireThat(readResponse(result).path("systemMessage").asString(), "systemMessage").
				contains("could not check").contains(configuration.toString()).contains(WritablePathEntries.COVERAGE);
			requireThat(result.error(), "error").contains(configuration.toString());
			requireSessionContinues(readResponse(result));
		}
	}

	/**
	 * Verifies that a SessionStart that cannot find the Codex process that runs it tells the user so, and still
	 * reports the folders that the configuration might make writable.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void tellsUserWhenProcessCannotBeRead() throws IOException
	{
		// Requirement: R-I30
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			writeReadingGuidance(plugin);
			CodexParentSession session = new CodexParentSession(cleanup.add(Files.createTempDirectory("codex-hook")));
			Path tools = session.folder("other/tools");
			Path bin = Files.createDirectories(tools.resolve("bin"));
			session.write("home/.codex/config.toml", "sandbox_mode = \"read-only\"\n" +
				"[sandbox_workspace_write]\nwritable_roots = [" + CodexParentSession.toml(tools) + "]\n");

			HookResult result = invokeInSandbox(event(session.project()), session, plugin, bin,
				session.sandboxWithoutCodex());

			String message = readResponse(result).path("systemMessage").asString();
			requireThat(message, "systemMessage").contains("Codex process").contains(bin.toString()).
				contains("may be writable");
			requireThat(result.error(), "error").contains("Codex process");
			requireSessionContinues(readResponse(result));
		}
	}

	/**
	 * Verifies that SessionStart checks the folders on {@code PATH} and SubagentStart does not: a subagent that starts
	 * in a session whose sandbox lets commands write a folder of {@code PATH} gets its rules and no warning, while the
	 * session's own start gives the warning.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void skipsPathCheckAtSubagentStart() throws IOException
	{
		// Requirement: R-I25
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			writeReadingGuidance(plugin);
			CodexParentSession session = new CodexParentSession(cleanup.add(Files.createTempDirectory("codex-hook")));
			Path tools = session.folder("other/tools");
			Path bin = Files.createDirectories(tools.resolve("bin"));
			session.write("home/.codex/config.toml", "sandbox_mode = \"workspace-write\"\n[sandbox_workspace_write]\n" +
				"writable_roots = [" + CodexParentSession.toml(tools) + "]\n");

			HookResult sessionStart = invokeInSandbox(event(session.project()), session, plugin, bin);

			ByteArrayOutputStream output = new ByteArrayOutputStream();
			ByteArrayOutputStream error = new ByteArrayOutputStream();
			CodexSubagentStartHookSecrets.getCodexSubagentStartHookAccess().run(new String[0],
				new ByteArrayInputStream(("{\"session_id\":\"" + sessionId() + "\",\"agent_id\":\"" +
					"019a2b3c-9a8b-7c6d-8e5f-0a1b2c3d4e5f\",\"cwd\":" + jsonString(session.project()) +
					",\"agent_type\":\"cat:worker\"}").getBytes(UTF_8)), output, new PrintStream(error, true, UTF_8),
				Map.of("PLUGIN_ROOT", plugin.toString(), "PATH", bin.toString(), "CODEX_HOME",
					session.home().resolve(".codex").toString(), Platform.current().homeVariable(),
					session.home().toString(), "TMPDIR", session.folder("tmp").toString()), Yielding.waiting(),
				GitProjects.IGNORING);

			requireThat(readResponse(sessionStart).path("systemMessage").asString(), "sessionStartMessage").
				contains(bin.toString());
			JsonNode subagent = readJson(output.toString(UTF_8));
			requireThat(subagent.has("systemMessage"), "subagentHasSystemMessage").isFalse();
			requireThat(subagent.path("hookSpecificOutput").path("additionalContext").asString(), "subagentContext").
				isNotBlank();
			requireThat(error.toString(UTF_8), "subagentError").isEmpty();
		}
	}

	/**
	 * Verifies that the temporary folder that the session's {@code TMPDIR} names is a grant only in a session with a
	 * sandbox: a folder of {@code PATH} in it is reported when the configuration sets a sandbox mode, and is not when no
	 * layer sets one.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void reportsTemporaryFolderOnlyWithSandbox() throws IOException
	{
		// Requirement: R-I25
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			writeReadingGuidance(plugin);
			CodexParentSession unsandboxed = new CodexParentSession(cleanup.add(Files.createTempDirectory("codex-hook")));
			Path unsandboxedBin = Files.createDirectories(unsandboxed.folder("tmp").resolve("bin"));
			unsandboxed.write("home/.codex/config.toml", "");
			CodexParentSession sandboxed = new CodexParentSession(cleanup.add(Files.createTempDirectory("codex-hook")));
			Path sandboxedBin = Files.createDirectories(sandboxed.folder("tmp").resolve("bin"));
			sandboxed.write("home/.codex/config.toml", "sandbox_mode = \"workspace-write\"\n");

			HookResult without = invokeInSandbox(event(unsandboxed.project()), unsandboxed, plugin, unsandboxedBin);
			HookResult with = invokeInSandbox(event(sandboxed.project()), sandboxed, plugin, sandboxedBin);

			requireThat(readResponse(without).has("systemMessage"), "withoutHasSystemMessage").isFalse();
			requireThat(readResponse(with).path("systemMessage").asString(), "withMessage").
				contains(sandboxedBin.toString()).contains("TMPDIR");
		}
	}

	/**
	 * Verifies that a denial keeps a folder of {@code PATH} out of the warning only when CAT is certain of it: a folder
	 * in the {@code .git} folder that Codex protects inside a root that the user's configuration grants is not
	 * reported, and one inside a root that only a project's configuration, which Codex may not apply, grants still is.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void leavesOutOnlyCertainlyDeniedFolder() throws IOException
	{
		// Requirement: R-I25
		// Requirement: R-I27
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			writeReadingGuidance(plugin);
			CodexParentSession certain = new CodexParentSession(cleanup.add(Files.createTempDirectory("codex-hook")));
			Path certainBin = Files.createDirectories(certain.folder("other/tools").resolve(".git/bin"));
			certain.write("home/.codex/config.toml", "sandbox_mode = \"workspace-write\"\n[sandbox_workspace_write]\n" +
				"writable_roots = [" + CodexParentSession.toml(certain.folder("other/tools")) + "]\n");
			CodexParentSession uncertain = new CodexParentSession(cleanup.add(Files.createTempDirectory("codex-hook")));
			Path uncertainBin = Files.createDirectories(uncertain.folder("other/maybe").resolve(".git/bin"));
			uncertain.write("home/.codex/config.toml", "sandbox_mode = \"workspace-write\"\n");
			uncertain.write("project/.codex/config.toml", "[sandbox_workspace_write]\nwritable_roots = [" +
				CodexParentSession.toml(uncertain.folder("other/maybe")) + "]\n");

			HookResult denied = invokeInSandbox(event(certain.project()), certain, plugin, certainBin);
			HookResult possible = invokeInSandbox(event(uncertain.project()), uncertain, plugin, uncertainBin);

			requireThat(readResponse(denied).has("systemMessage"), "deniedHasSystemMessage").isFalse();
			requireThat(readResponse(possible).path("systemMessage").asString(), "possibleMessage").
				contains(uncertainBin.toString()).contains("may be writable");
		}
	}

	/**
	 * Verifies that the response to a hook that checks the sandbox lets the session continue: it carries the agent's
	 * rules and does not stop the session.
	 *
	 * @param response the hook's response
	 */
	private static void requireSessionContinues(JsonNode response)
	{
		requireThat(response.has("continue"), "hasContinue").isFalse();
		requireThat(response.path("hookSpecificOutput").path("additionalContext").asString(), "context").isNotBlank();
	}

	/**
	 * Verifies that the hook's public entry point, which reads the sandbox of the process that runs it, injects the
	 * project's rules on every platform that Codex runs on, so that a machine on which the sandbox cannot be read does
	 * not stop the session's rules.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void injectsRulesFromThisProcess() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			writeReadingGuidance(plugin);
			Path project = cleanup.add(Files.createTempDirectory("cat-session-start-"));
			Path ruleDirectory = Files.createDirectories(project.resolve(".cat/rules/common"));
			Files.writeString(ruleDirectory.resolve("session.md"), "project session rule");
			ByteArrayOutputStream output = new ByteArrayOutputStream();
			ByteArrayOutputStream error = new ByteArrayOutputStream();
			Path codexHome = cleanup.add(Files.createTempDirectory("cat-codex-home-"));
			CodexRollouts.write(codexHome, sessionId(), sessionId(), project, project);
			Map<String, String> environment = Map.of("PLUGIN_ROOT", plugin.toString(), "CODEX_HOME", codexHome.toString(),
				Platform.current().homeVariable(),
				Path.of(System.getProperty("java.io.tmpdir"), "cat-absent-home").toString());

			CodexSessionStartHook.run(new String[0], new ByteArrayInputStream(event(project).getBytes(UTF_8)), output,
				new PrintStream(error, true, UTF_8), environment, Yielding.waiting());

			HookResult result = new HookResult(output.toString(UTF_8), error.toString(UTF_8));
			requireThat(sessionRules(result), "rules").contains("project session rule");
		}
	}

	/**
	 * Runs the SessionStart hook in the Codex session of a fixture, with a folder on {@code PATH}, and captures its
	 * standard streams.
	 *
	 * @param input the hook input
	 * @param session the Codex session
	 * @param plugin the plugin directory
	 * @param bin the folder that {@code PATH} names
	 * @return the captured standard streams
	 * @throws IOException if the session's temporary folder cannot be created
	 */
	private static HookResult invokeInSandbox(String input, CodexParentSession session, Path plugin, Path bin)
		throws IOException
	{
		return invokeInSandbox(input, session, plugin, bin, session.sandbox("exec", "--skip-git-repo-check", "summarize"));
	}

	/**
	 * Runs the SessionStart hook in the Codex session of a fixture, with a folder on {@code PATH} and a given source of
	 * the session's sandbox, and captures its standard streams.
	 *
	 * @param input the hook input
	 * @param session the Codex session
	 * @param plugin the plugin directory
	 * @param bin the folder that {@code PATH} names
	 * @param sandbox the source of the session's sandbox
	 * @return the captured standard streams
	 * @throws IOException if the session's temporary folder cannot be created
	 */
	private static HookResult invokeInSandbox(String input, CodexParentSession session, Path plugin, Path bin,
		CodexHookSandbox sandbox) throws IOException
	{
		ByteArrayOutputStream output = new ByteArrayOutputStream();
		ByteArrayOutputStream error = new ByteArrayOutputStream();
		// The configuration file of the fixture is in Codex's default home, where the rollout is too
		Path codexHome = session.home().resolve(".codex");
		CodexRollouts.write(codexHome, sessionId(), sessionId(), session.project(), session.project());
		Map<String, String> environment = Map.of("PLUGIN_ROOT", plugin.toString(), "PATH", bin.toString(),
			"CODEX_HOME", codexHome.toString(), Platform.current().homeVariable(), session.home().toString(),
			"TMPDIR", session.folder("tmp").toString());
		CodexSessionStartHookSecrets.getCodexSessionStartHookAccess().run(new String[0],
			new ByteArrayInputStream(input.getBytes(UTF_8)), output, new PrintStream(error, true, UTF_8), environment,
			Yielding.waiting(), GitProjects.IGNORING, Optional.of(sandbox));
		return new HookResult(output.toString(UTF_8), error.toString(UTF_8));
	}

	/**
	 * Runs the SessionStart hook with supplied input and process state in a project whose Git ignores the CAT session
	 * directories, then captures its standard streams.
	 *
	 * @param input the hook input
	 * @param environment the process environment
	 * @param workingDirectory the folder that the session started in
	 * @return the captured standard streams
	 */
	private static HookResult invoke(String input, Map<String, String> environment, Path workingDirectory)
	{
		return invoke(input, environment, workingDirectory, GitProjects.IGNORING);
	}

	/**
	 * Runs the SessionStart hook with supplied input, process state and a kind of Git work tree, then captures its
	 * standard streams. Codex has written the rollout of the session that the input names, in the folder that
	 * {@code CODEX_HOME} names, or else in a new one, before it runs the hook, and the rollout names {@code project} as
	 * the folder that the session started in.
	 *
	 * @param input the hook input
	 * @param environment the process environment
	 * @param project the folder that the session started in
	 * @param git the kind of Git work tree that the project is
	 * @return the captured standard streams
	 */
	private static HookResult invoke(String input, Map<String, String> environment, Path project, GitProjects git)
	{
		assert input != null;
		assert environment != null;
		assert project != null;
		assert git != null;
		try (TemporaryDirectories homes = new TemporaryDirectories())
		{
			Map<String, String> recorded = new HashMap<>(environment);
			String configured = recorded.get("CODEX_HOME");
			Path codexHome;
			if (configured == null)
			{
				codexHome = homes.add(Files.createTempDirectory("cat-codex-home-"));
				recorded.put("CODEX_HOME", codexHome.toString());
			}
			else
				codexHome = Path.of(configured);
			Matcher session = Pattern.compile("\"session_id\":\"([0-9a-f-]{36})\"").matcher(input);
			if (session.find())
				CodexRollouts.write(codexHome, session.group(1), session.group(1), project, project);
			return invokeAsGiven(input, recorded, git);
		}
		catch (IOException e)
		{
			throw new UncheckedIOException(e);
		}
	}

	/**
	 * Runs the SessionStart hook with exactly the input and environment that it is given, then captures its standard
	 * streams.
	 *
	 * @param input the hook input
	 * @param environment the process environment
	 * @param git the kind of Git work tree that the project is
	 * @return the captured standard streams
	 */
	private static HookResult invokeAsGiven(String input, Map<String, String> environment, GitProjects git)
	{
		assert input != null;
		assert environment != null;
		assert git != null;
		ByteArrayOutputStream output = new ByteArrayOutputStream();
		ByteArrayOutputStream error = new ByteArrayOutputStream();
		Map<String, String> harnessEnvironment = new HashMap<>(environment);
		// A home folder that no test creates, outside every project directory, because a project directory that
		// contains the home folder is refused
		harnessEnvironment.putIfAbsent(Platform.current().homeVariable(),
			Path.of(System.getProperty("java.io.tmpdir"), "cat-absent-home").toString());
		CodexSessionStartHookSecrets.getCodexSessionStartHookAccess().run(new String[0],
			new ByteArrayInputStream(input.getBytes(UTF_8)), output, new PrintStream(error, true, UTF_8),
			harnessEnvironment, Yielding.waiting(), git);
		return new HookResult(output.toString(UTF_8), error.toString(UTF_8));
	}

	/**
	 * Returns the Codex session identifier that the test events carry.
	 *
	 * @return a UUID version 7 session identifier
	 */
	private static String sessionId()
	{
		return "019a2b3c-4d5e-7f60-8a1b-2c3d4e5f6a7b";
	}

	/**
	 * Returns a SessionStart event for a session in a project directory.
	 *
	 * @param cwd the session's working directory
	 * @return the event's JSON
	 */
	private static String event(Path cwd)
	{
		assert cwd != null;
		return "{\"session_id\":\"" + sessionId() + "\",\"cwd\":" + jsonString(cwd) + "}";
	}

	/**
	 * Writes the bundled Codex rule on reading a file whole, which every session that keeps its rules in a file needs.
	 *
	 * @param plugin the plugin directory
	 * @throws IOException if the rule cannot be written
	 */
	private static void writeReadingGuidance(Path plugin) throws IOException
	{
		assert plugin != null;
		Files.writeString(Files.createDirectories(plugin.resolve("rules/codex")).resolve("read-file.md"),
			"# Reading Command Output\n\nRun `" + ProjectRuleLoader.PLUGIN_ROOT_DIRECTIVE + "/bin/run-part`.\n");
	}

	/**
	 * Returns the rules that the hook wrote to the file its returned context names.
	 *
	 * @param result the captured hook result
	 * @return the rules file's content
	 * @throws IOException if the result is not JSON or its context names no readable rules file
	 */
	private static String sessionRules(HookResult result) throws IOException
	{
		assert result != null;
		String context = context(result);
		Matcher pointer = Pattern.compile("CAT's rules for this session are in `([^`]+)`").matcher(context);
		if (!pointer.find())
			throw new IOException("The SessionStart context names no rules file:\n" + context + "\n" + result.error());
		return Files.readString(Path.of(pointer.group(1)), UTF_8);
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
		JsonNode envelope = readResponse(result);
		return envelope.at("/hookSpecificOutput/additionalContext").asString();
	}

	/**
	 * Creates the CAT session directory of another session with a Codex marker that is two days old.
	 *
	 * @param project the project
	 * @param sessionId the other session's ID
	 * @param configuration the configuration directory that the marker names
	 * @return the session's CAT session directory
	 * @throws IOException if the directory cannot be created
	 */
	private static Path writeOldMarker(Path project, String sessionId, Path configuration) throws IOException
	{
		Path directory = project.resolve(".cat/sessions").resolve(sessionId);
		Files.createDirectories(directory.resolve("temp"));
		Files.writeString(directory.resolve("session.json"), "{\"harness\":\"codex\",\"configuration_directory\":" +
			jsonString(configuration) + ",\"created_at\":\"" + Instant.now().minus(Duration.ofDays(2)) +
			"\",\"transcripts\":[\"sessions/**/rollout-*-" + sessionId + ".jsonl\",\"archived_sessions/rollout-*-" +
			sessionId + ".jsonl\"]}", UTF_8);
		return directory;
	}

	/**
	 * Parses JSON text.
	 *
	 * @param text the JSON text
	 * @return the parsed value
	 */
	private static JsonNode readJson(String text)
	{
		try (ToolScope scope = new TestToolScope())
		{
			return scope.json().readTree(text);
		}
	}

	/**
	 * Parses one harness hook response within its bounded JSON operation.
	 *
	 * @param result the captured hook result
	 * @return the parsed response envelope
	 * @throws IOException if the response is not JSON
	 */
	private static JsonNode readResponse(HookResult result) throws IOException
	{
		assert result != null;
		try (ToolScope scope = new TestToolScope())
		{
			return scope.json().readTree(result.output());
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
