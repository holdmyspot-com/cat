package com.holdmyspot.cat.common.test;

import static com.holdmyspot.cat.common.test.SessionHarnesses.HARNESS_A;
import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.ProjectRuleLoader;
import com.holdmyspot.cat.common.RuleSource;
import com.holdmyspot.cat.common.SessionDirectory;
import com.holdmyspot.cat.common.SessionRules;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.ToolScope;
import com.holdmyspot.cat.common.fakes.test.GitProjects;
import com.holdmyspot.cat.common.fakes.test.TestToolScope;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import tools.jackson.databind.json.JsonMapper;

/**
 * Tests {@link ProjectRuleLoader}.
 */
public final class ProjectRuleLoaderTest
{
	/**
	 * Creates a test instance.
	 */
	public ProjectRuleLoaderTest()
	{
	}

	/**
	 * Verifies bundled progress reporting is routed only to the main agent: neither start context routes it, the writing
	 * index routes it under a condition on the main agent, and the workflow index does not route it.
	 *
	 * @throws IOException if the rules or test filesystem cannot be read
	 */
	@Test
	public void routesProgressOnlyToMainAgent() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories(); ToolScope scope = new TestToolScope())
		{
			Path project = cleanup.add(Files.createTempDirectory("cat-project-rules-"));
			Path plugin = Path.of("../rules/src/main/resources");
			ProjectRuleLoader loader = new ProjectRuleLoader(scope.yaml());

			String main = loader.loadForMainAgent(plugin, project, "harnessa");
			String subagent = loader.loadForSubagent(plugin, project, "harnessa", "reviewer");
			String writing = loader.loadRule(plugin, Path.of("include/common/rule-routing/writing.md"));
			String workflows = loader.loadRule(plugin, Path.of("include/common/rule-routing/workflows.md"));

			requireThat(main, "main").doesNotContain("progress-reporting.md");
			requireThat(subagent, "subagent").doesNotContain("progress-reporting.md");
			requireThat(writing, "writing").
				contains("When you are the main agent and a task is expected to run for multiple minutes").
				contains("progress-reporting.md");
			requireThat(workflows, "workflows").doesNotContain("progress-reporting.md");
		}
	}

	/**
	 * Verifies the loader injects common and selected-harness rule bodies while retaining source-only design goals.
	 */
	@Test
	public void loadsCommonAndSelectedHarnessRules() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			Path project = cleanup.add(Files.createTempDirectory("cat-project-rules-"));
			String pluginCommon = "# Plugin Common\n\n## Design Goals\n\n- Preserve the source rule.\n\n" +
				"## Guidance\n\nplugin common\n";
			write(plugin, "rules/common/common.md", pluginCommon);
			write(plugin, "rules/harnessa/harnessa.md", "# Plugin Harness\n\nplugin harnessa\n");
			write(plugin, "rules/harnessb/harnessb.md", "plugin harnessb");
			write(project, ".cat/rules/common/common.md", "project common");
			write(project, ".cat/rules/harnessa/harnessa.md", "project harnessa");
			write(project, ".cat/rules/harnessb/harnessb.md", "project harnessb");
			write(project, ".cat/rules/harnessa/path.md", "---\npaths: [\"*.java\"]\n---\nproject Java rule");

			String context;
			try (ToolScope scope = new TestToolScope())
			{
				context = new ProjectRuleLoader(scope.yaml()).loadForMainAgent(plugin, project, "harnessa");
			}

			requireThat(context, "context").contains("plugin common").contains("plugin harnessa").
				contains("project common").contains("project harnessa").
				contains("Load `" + project.resolve(".cat/rules/harnessa/path.md") +
					"` only when you read or edit a file inside the project `${CAT_PROJECT_ROOT}" +
					"` whose path relative to it matches [*.java].").
				doesNotContain("## Design Goals").doesNotContain("### CAT rule:").
				doesNotContain("### CAT path-scoped rule:").doesNotContain("plugin harnessb").
				doesNotContain("project harnessb").doesNotContain("project Java rule");
			requireThat(context, "context").contains("plugin common\n\n---\n# Plugin Harness");
			requireThat(Files.readString(plugin.resolve("rules/common/common.md")), "sourceRule").
			contains("## Design Goals");
		}
	}

	/**
	 * Verifies bundled path triggers name the installed rule and restrict matching to project-relative paths.
	 */
	@Test
	public void restrictsBundledPathRulesToProject() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories(); ToolScope scope = new TestToolScope())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			Path project = cleanup.add(Files.createTempDirectory("cat-project-rules-"));
			write(plugin, "rules/common/path.md", "---\npaths: [\"**/rules/**/*.md\"]\n---\nBundled rule body");

			String context = new ProjectRuleLoader(scope.yaml()).loadForMainAgent(plugin, project, "harnessa");

			requireThat(context, "context").isEqualTo("Load `" + plugin.resolve("rules/common/path.md") +
				"` only when you read or edit a file inside the project `${CAT_PROJECT_ROOT}" +
				"` whose path relative to it matches [**/rules/**/*.md].");
		}
	}

	/**
	 * Verifies explicit installed rules use the loader's body rendering and absolute lazy-load paths.
	 */
	@Test
	public void rendersInstalledRuleForRole() throws IOException
	{
		// Requirement: R-E20
		try (TemporaryDirectories cleanup = new TemporaryDirectories(); ToolScope scope = new TestToolScope())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			write(plugin, "rules/include/common/role.md", "---\npaths: [\"*.md\"]\n---\n# Role\n\n" +
				"<!-- cat:include ../shared/details.md -->\n\n" +
				"Root: <!-- cat:plugin-root -->. Lazy load `${CAT_PLUGIN_ROOT}/rules/include/common/lazy.md`.");
			write(plugin, "rules/include/shared/details.md", "Complete included guidance. Lazy load `../common/lazy.md`.");
			write(plugin, "rules/include/common/lazy.md", "Lazy guidance");

			String context = new ProjectRuleLoader(scope.yaml()).loadRule(plugin, Path.of("include/common/role.md"));

			requireThat(context, "context").isEqualTo("# Role\n\nComplete included guidance. Lazy load `" +
				plugin.resolve("rules/include/common/lazy.md") + "`.\n\nRoot: " + plugin + ". Lazy load `" +
				plugin.resolve("rules/include/common/lazy.md") + "`.");
		}
	}

	/**
	 * Verifies included guidance receives the integration's supplied value without regex replacement interpretation.
	 */
	@Test
	public void substitutesRuleVariableInInclude() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories();
			ToolScope scope = new TestToolScope())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			write(plugin, "rules/include/common/role.md", "<!-- cat:include tier.md -->");
			write(plugin, "rules/include/common/tier.md", "Escalate to ${CAT_RULE_IMPLEMENTER}.");
			String tier = "model-$1 at high effort";
			ProjectRuleLoader loader = new ProjectRuleLoader(scope.yaml(), Platform.LINUX_X64,
				Map.of("IMPLEMENTER", () -> tier));

			requireThat(loader.loadRule(plugin, Path.of("include/common/role.md")), "rule").
				isEqualTo("Escalate to " + tier + ".");
		}
	}

	/**
	 * Verifies session context defines a variable before an agent reads a lazy rule that uses it.
	 */
	@Test
	public void definesLazyRuleVariable() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories();
			ToolScope scope = new TestToolScope())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			Path project = cleanup.add(Files.createTempDirectory("cat-project-rules-"));
			write(plugin, "rules/common/routing.md", "Lazy load `../include/common/tier.md`.");
			write(plugin, "rules/include/common/tier.md", "Escalate to ${CAT_RULE_IMPLEMENTER}.");
			ProjectRuleLoader loader = new ProjectRuleLoader(scope.yaml(), Platform.LINUX_X64,
				Map.of("IMPLEMENTER", () -> "model-a at high effort"));

			String context = loader.loadForMainAgent(plugin, project, "harness-a");

			requireThat(context, "context").contains("# CAT Rule Variables").
				contains("`${CAT_RULE_IMPLEMENTER}` stands for model-a at high effort.").
				contains("context variable, not a shell variable");
		}
	}

	/**
	 * Verifies an unknown variable in a lazy rule prevents a configured integration from injecting context.
	 */
	@Test(expectedExceptions = IOException.class, expectedExceptionsMessageRegExp =
		".*Unknown CAT rule variable UNKNOWN.*")
	public void rejectsUnknownLazyRuleVariable() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories();
			ToolScope scope = new TestToolScope())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			Path project = cleanup.add(Files.createTempDirectory("cat-project-rules-"));
			write(plugin, "rules/include/common/tier.md", "Escalate to ${CAT_RULE_UNKNOWN}.");
			new ProjectRuleLoader(scope.yaml(), Platform.LINUX_X64,
				Map.of("IMPLEMENTER", () -> "model-a at high effort")).
				loadForMainAgent(plugin, project, "harness-a");
		}
	}

	/**
	 * Verifies an unused variable does not require its integration's external metadata.
	 */
	@Test
	public void leavesUnusedVariableUnresolved() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories();
			ToolScope scope = new TestToolScope())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			Path project = cleanup.add(Files.createTempDirectory("cat-project-rules-"));
			write(plugin, "rules/include/common/tier.md", "No escalation guidance.");
			ProjectRuleLoader loader = new ProjectRuleLoader(scope.yaml(), Platform.LINUX_X64,
				Map.of("IMPLEMENTER", () ->
				{
					throw new IOException("Unused metadata must not be read");
				}));

			requireThat(loader.loadForMainAgent(plugin, project, "harness-a"), "context").isEmpty();
		}
	}

	/**
	 * Verifies an unprovided rule variable cannot reach an explicitly rendered rule.
	 */
	@Test(expectedExceptions = IOException.class, expectedExceptionsMessageRegExp =
		".*Unknown CAT rule variable UNKNOWN.*")
	public void rejectsUnknownRuleVariable() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories();
			ToolScope scope = new TestToolScope())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			write(plugin, "rules/include/common/role.md", "Escalate to ${CAT_RULE_UNKNOWN}.");

			new ProjectRuleLoader(scope.yaml()).loadRule(plugin, Path.of("include/common/role.md"));
		}
	}

	/**
	 * Verifies an explicitly requested installed rule cannot be silently omitted when its file is missing.
	 */
	@Test(expectedExceptions = IOException.class, expectedExceptionsMessageRegExp =
		".*rules[/\\\\]include[/\\\\]common[/\\\\]missing\\.md.*")
	public void rejectsMissingInstalledRule() throws IOException
	{
		// Requirement: R-E20
		try (TemporaryDirectories cleanup = new TemporaryDirectories(); ToolScope scope = new TestToolScope())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			new ProjectRuleLoader(scope.yaml()).loadRule(plugin, Path.of("include/common/missing.md"));
		}
	}

	/**
	 * Verifies recipient frontmatter selects rules independently for a parent and named harness subagent.
	 */
	@Test
	public void filtersRulesByAgentAudience() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories(); ToolScope scope = new TestToolScope())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			Path project = cleanup.add(Files.createTempDirectory("cat-project-rules-"));
			write(plugin, "rules/common/all.md", "all recipients");
			write(plugin, "rules/common/main.md", "---\nagents: [\"main\"]\n---\nmain only");
			write(plugin, "rules/common/subagents.md", "---\nagents: [\"subagents\"]\n---\nall subagents");
			write(plugin, "rules/common/reviewer.md", "---\nagents: [\"cat:reviewer\"]\n---\nreviewer only");
			write(plugin, "rules/common/main-reviewer.md", "---\nagents: [\"main\", \"cat:reviewer\"]\n---\n" +
				"primary or reviewer");
			write(plugin, "rules/common/everyone.md", "---\nagents: [\"main\", \"subagents\"]\n---\nprimary or any child");

			ProjectRuleLoader loader = new ProjectRuleLoader(scope.yaml());
			String main = loader.loadForMainAgent(plugin, project, "claude");
			String reviewer = loader.loadForSubagent(plugin, project, "claude", "cat:reviewer");
			String explorer = loader.loadForSubagent(plugin, project, "claude", "Explore");

			requireThat(main, "main").contains("all recipients").contains("main only").
				contains("primary or reviewer").contains("primary or any child").
				doesNotContain("all subagents").doesNotContain("reviewer only");
			requireThat(reviewer, "reviewer").contains("all recipients").contains("all subagents").
				contains("reviewer only").contains("primary or reviewer").contains("primary or any child").
				doesNotContain("main only");
			requireThat(explorer, "explorer").contains("all recipients").contains("all subagents").
				contains("primary or any child").doesNotContain("main only").doesNotContain("reviewer only").
				doesNotContain("primary or reviewer");
		}
	}

	/**
	 * Verifies that an {@code agents} list that holds an invalid entry, or that combines {@code subagents} with a named
	 * subagent type, is refused for every recipient, including a recipient that an earlier entry of the list addresses.
	 *
	 * @param agents     the YAML value of the rule's {@code agents} key
	 * @param toSubagent indicates whether the rules are loaded for a subagent instead of the main agent
	 * @param agentType  the subagent's type, blank for the main agent
	 * @throws IOException when the loader refuses the list, as the test expects
	 */
	@Test(dataProvider = "invalidAgentsLists", expectedExceptions = IOException.class,
		expectedExceptionsMessageRegExp = "Invalid agents frontmatter: .*invalid\\.md.*")
	public void rejectsInvalidAgentsList(String agents, boolean toSubagent, String agentType) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories(); ToolScope scope = new TestToolScope())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			Path project = cleanup.add(Files.createTempDirectory("cat-project-rules-"));
			write(plugin, "rules/common/invalid.md", "---\nagents: " + agents + "\n---\nGuidance");
			ProjectRuleLoader loader = new ProjectRuleLoader(scope.yaml());

			if (toSubagent)
				loader.loadForSubagent(plugin, project, "harnessa", agentType);
			else
				loader.loadForMainAgent(plugin, project, "harnessa");
		}
	}

	/**
	 * Provides each invalid {@code agents} list with the main agent, a subagent type that the lists name and a subagent
	 * type that they do not.
	 *
	 * @return for each combination, the list, whether the recipient is a subagent and the subagent's type
	 */
	@DataProvider(name = "invalidAgentsLists")
	public Object[][] invalidAgentsLists()
	{
		// Only a string can name a recipient, even after an entry that already addresses one
		List<String> nonStringEntry = List.of("[\"main\", 5]", "[\"cat:reviewer\", 5]", "[\"main\", null]");
		// A blank entry names no recipient, even after an entry that already addresses one
		List<String> blankEntry = List.of("[\"main\", \"\"]", "[\"cat:reviewer\", \"  \"]");
		// "subagents" already addresses every subagent type, so a list that also names one is contradictory
		List<String> subagentsWithNamedType = List.of("[\"main\", \"subagents\", \"cat:reviewer\"]",
			"[\"cat:reviewer\", \"subagents\"]");
		return Stream.of(nonStringEntry, blankEntry, subagentsWithNamedType).
			flatMap(List::stream).
			flatMap(agents -> Stream.of(new Object[]{agents, false, ""}, new Object[]{agents, true, "cat:reviewer"},
				new Object[]{agents, true, "Explore"})).
			toArray(Object[][]::new);
	}

	/**
	 * Verifies that a subagent of either harness receives the project's harness rules addressed to its agent type and
	 * not those addressed only to the main agent.
	 *
	 * @throws IOException if the rules or test filesystem cannot be read
	 */
	@Test
	public void filtersProjectRulesByAgentAudience() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories(); ToolScope scope = new TestToolScope())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			Path project = cleanup.add(Files.createTempDirectory("cat-project-rules-"));
			Files.createDirectories(plugin.resolve("rules/common"));
			ProjectRuleLoader loader = new ProjectRuleLoader(scope.yaml());
			for (String harness : List.of("claude", "codex"))
			{
				write(project, ".cat/rules/" + harness + "/main.md", "---\nagents: [\"main\"]\n---\n" + harness +
					" main rule");
				write(project, ".cat/rules/" + harness + "/reviewer.md", "---\nagents: [\"cat:reviewer\"]\n---\n" +
					harness + " reviewer rule");

				String reviewer = loader.loadForSubagent(plugin, project, harness, "cat:reviewer");

				requireThat(reviewer, harness + "Reviewer").contains(harness + " reviewer rule").
					doesNotContain(harness + " main rule");
			}
		}
	}

	/**
	 * Verifies direct lazy-rule routes precede other common guidance.
	 */
	@Test
	public void loadsRuleRoutingFirst() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			Path project = cleanup.add(Files.createTempDirectory("cat-project-rules-"));
			write(plugin, "rules/common/write-clearly.md", "# Write clearly\n\nWrite-clearly guidance\n");
			write(plugin, "rules/common/rule-routing.md", "# Routes\n\nRoute guidance\n");

			String context;
			try (ToolScope scope = new TestToolScope())
			{
				context = new ProjectRuleLoader(scope.yaml()).loadForMainAgent(plugin, project, "harnessa");
			}

			requireThat(context, "context").contains("# Routes").contains("# Write clearly");
			requireThat(context.indexOf("# Routes"), "routeIndex").isLessThan(context.indexOf("# Write clearly"));
		}
	}

	/**
	 * Verifies a user's or project's routing index that still has its former name, {@code default-rules.md}, keeps
	 * preceding the other rules of its directory, so existing rule trees need no change.
	 */
	@Test
	public void loadsFormerRoutingIndexFirst() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories(); ToolScope scope = new TestToolScope())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			Path userRules = cleanup.add(Files.createTempDirectory("cat-user-rules-"));
			Path project = cleanup.add(Files.createTempDirectory("cat-project-rules-"));
			write(userRules, "common/build.md", "# User build\n\nUser build guidance\n");
			write(userRules, "common/default-rules.md", "# User routes\n\nUser route guidance\n");
			write(project, ".cat/rules/common/build.md", "# Project build\n\nProject build guidance\n");
			write(project, ".cat/rules/common/default-rules.md", "# Project routes\n\nProject route guidance\n");

			String context = new ProjectRuleLoader(scope.yaml()).loadForMainAgent(plugin, userRules, project, "harnessa");

			requireThat(context, "context").contains("# User routes").contains("# User build").
				contains("# Project routes").contains("# Project build");
			requireThat(context.indexOf("# User routes"), "userRouteIndex").
				isLessThan(context.indexOf("# User build"));
			requireThat(context.indexOf("# Project routes"), "projectRouteIndex").
				isLessThan(context.indexOf("# Project build"));
		}
	}

	/**
	 * Verifies the harness CAT environment, which defines the {@code CAT_} names, precedes every other rule so each
	 * name is defined before a rule refers to it.
	 */
	@Test
	public void loadsCatEnvironmentFirst() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			Path project = cleanup.add(Files.createTempDirectory("cat-project-rules-"));
			write(plugin, "rules/common/rule-routing.md", "# Routes\n\nRoute guidance\n");
			write(plugin, "rules/harnessa/cat-env.md", "# CAT environment\n\nPlugin directory guidance\n");
			write(project, ".cat/rules/common/project.md", "# Project\n\nProject guidance\n");

			String context;
			try (ToolScope scope = new TestToolScope())
			{
				context = new ProjectRuleLoader(scope.yaml()).loadForMainAgent(plugin, project, "harnessa");
			}

			requireThat(context, "context").startsWith("# CAT environment").contains("# Routes").
				contains("# Project");
		}
	}

	/**
	 * Verifies the harness rule on reading a file whole follows the CAT environment directly and precedes every other
	 * rule, including a harness rule whose filename sorts before it.
	 */
	@Test
	public void loadsReadFileRuleAfterEnvironment() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			Path project = cleanup.add(Files.createTempDirectory("cat-project-rules-"));
			write(plugin, "rules/common/rule-routing.md", "# Routes\n\nRoute guidance\n");
			write(plugin, "rules/harnessa/cat-env.md", "# CAT environment\n\nPlugin directory guidance\n");
			write(plugin, "rules/harnessa/a-rendering.md", "# Rendering\n\nRendering guidance\n");
			write(plugin, "rules/harnessa/read-file.md", "# Reading files\n\nRead guidance\n");
			write(project, ".cat/rules/common/project.md", "# Project\n\nProject guidance\n");

			String context;
			try (ToolScope scope = new TestToolScope())
			{
				context = new ProjectRuleLoader(scope.yaml()).loadForMainAgent(plugin, project, "harnessa");
			}

			requireThat(context, "context").startsWith("# CAT environment").contains("# Reading files").
				contains("# Routes").contains("# Rendering").contains("# Project");
			int readFile = context.indexOf("# Reading files");
			requireThat(readFile, "readFile").isLessThan(context.indexOf("# Routes")).
				isLessThan(context.indexOf("# Rendering")).isLessThan(context.indexOf("# Project"));
		}
	}

	/**
	 * Verifies a session that keeps its rules in a file receives the harness rule on reading a file whole apart from
	 * the other rules, with the plugin root stated in it, while the other rules keep their order without it.
	 */
	@Test
	public void separatesReadingGuidanceFromSessionRules() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			Path project = cleanup.add(Files.createTempDirectory("cat-project-rules-"));
			write(plugin, "rules/common/rule-routing.md", "# Routes\n\nRoute guidance\n");
			write(plugin, "rules/harnessa/cat-env.md", "# CAT environment\n\nPlugin directory guidance\n");
			write(plugin, "rules/harnessa/read-file.md", "# Reading files\n\nRun `" +
				ProjectRuleLoader.PLUGIN_ROOT_DIRECTIVE + "/bin/run-part`\n");
			write(project, ".cat/rules/common/project.md", "# Project\n\nProject guidance\n");

			SessionRules session;
			try (ToolScope scope = new TestToolScope())
			{
				session = new ProjectRuleLoader(scope.yaml()).loadSessionForMainAgent(plugin, null, project, "harnessa");
			}

			requireThat(session.readingGuidance(), "readingGuidance").startsWith("# Reading files").
				contains("Run `" + plugin.resolve("bin/run-part") + "`").doesNotContain("# CAT environment").
				doesNotContain(ProjectRuleLoader.PLUGIN_ROOT_DIRECTIVE);
			requireThat(session.rules(), "rules").startsWith("# CAT environment").doesNotContain("# Reading files");
			requireThat(session.rules(), "rules").contains("# Routes").contains("# Project");
			requireThat(session.rules().indexOf("# Routes"), "routes").
				isLessThan(session.rules().indexOf("# Project"));
		}
	}

	/**
	 * Verifies that a bundled rule's shell-specific directive becomes a path below the plugin root, quoted so that its
	 * shell passes the path unchanged when the plugin root holds a {@code '}: a POSIX shell closes the quotes around an
	 * escaped {@code '}, and PowerShell doubles it.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void quotesPluginPathsForShells() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories(); ToolScope scope = new TestToolScope())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-o'brien-plugin-")).toAbsolutePath().normalize();
			Path project = cleanup.add(Files.createTempDirectory("cat-project-rules-"));
			write(plugin, "rules/harnessa/read-file.md", "posix: " + ProjectRuleLoader.POSIX_PLUGIN_PATH_DIRECTIVE +
				"/bin/run-part\npowershell: " + ProjectRuleLoader.POWERSHELL_PLUGIN_PATH_DIRECTIVE +
				"/bin/run-part.cmd\n");

			String guidance = new ProjectRuleLoader(scope.yaml()).
				loadSessionForMainAgent(plugin, null, project, "harnessa").readingGuidance();

			String posix = plugin.resolve("bin").resolve("run-part").toString();
			String powerShell = plugin.resolve("bin").resolve("run-part.cmd").toString();
			requireThat(guidance, "guidance").
				contains("posix: '" + posix.replace("'", "'\"'\"'") + "'\n").
				endsWith("powershell: '" + powerShell.replace("'", "''") + "'");
		}
	}

	/**
	 * Verifies that on Windows, a rule's include of {@code {platform}} names the harness's Windows fragment, and that
	 * the fragments themselves are not loaded as rules.
	 */
	@Test
	public void includesWindowsFragmentsOnWindows() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories(); ToolScope scope = new TestToolScope())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			Path project = cleanup.add(Files.createTempDirectory("cat-project-rules-"));
			writeHarnessRules(plugin);

			SessionRules session = new ProjectRuleLoader(scope.yaml(), Platform.WINDOWS_X64).
				loadSessionForMainAgent(plugin, null, project, "harnessa");

			requireThat(session.readingGuidance(), "readingGuidance").
				isEqualTo("# Reading files\n\nRun run-part.cmd\n\nRead every part");
			requireThat(session.rules(), "rules").startsWith("# CAT environment\n\nRemove-Item\n\nShared guidance").
				doesNotContain("rm -rf").doesNotContain("Run run-part");
		}
	}

	/**
	 * Verifies that on other platforms, a rule's include of {@code {platform}} names the harness's POSIX fragment.
	 */
	@Test
	public void includesPosixFragmentsOnLinux() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories(); ToolScope scope = new TestToolScope())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			Path project = cleanup.add(Files.createTempDirectory("cat-project-rules-"));
			writeHarnessRules(plugin);

			SessionRules session = new ProjectRuleLoader(scope.yaml(), Platform.LINUX_X64).
				loadSessionForMainAgent(plugin, null, project, "harnessa");

			requireThat(session.readingGuidance(), "readingGuidance").
				isEqualTo("# Reading files\n\nRun run-part\n\nRead every part");
			requireThat(session.rules(), "rules").startsWith("# CAT environment\n\nrm -rf\n\nShared guidance").
				doesNotContain("Remove-Item").doesNotContain("Run run-part");
		}
	}

	/**
	 * Verifies that the files a rule gives its reader include the fragment for the current platform only.
	 */
	@Test
	public void listsCurrentPlatformFragments() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories(); ToolScope scope = new TestToolScope())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-")).toAbsolutePath().normalize();
			Path project = cleanup.add(Files.createTempDirectory("cat-project-rules-"));
			writeHarnessRules(plugin);

			List<RuleSource> sources = new ProjectRuleLoader(scope.yaml(), Platform.WINDOWS_X64).
				sourcesForMainAgent(plugin, null, project, "harnessa");

			Path environment = plugin.resolve("rules/harnessa/cat-env.md");
			requireThat(sources, "sources").contains(new RuleSource(
				plugin.resolve("rules/harnessa/platform/windows/cat-env/temp.md"), RuleSource.Kind.INCLUDED,
				Optional.of(environment))).doesNotContain(new RuleSource(
				plugin.resolve("rules/harnessa/platform/posix/cat-env/temp.md"), RuleSource.Kind.INCLUDED,
				Optional.of(environment)));
		}
	}

	/**
	 * Writes harness rules whose platform differences are fragments that each rule includes, and a common rule.
	 *
	 * @param plugin the plugin directory
	 * @throws IOException if a file cannot be written
	 */
	private static void writeHarnessRules(Path plugin) throws IOException
	{
		write(plugin, "rules/common/rule-routing.md", "# Routes\n\nRoute guidance\n");
		write(plugin, "rules/harnessa/cat-env.md", "# CAT environment\n\n" +
			"<!-- cat:include platform/{platform}/cat-env/temp.md -->\n\nShared guidance\n");
		write(plugin, "rules/harnessa/read-file.md", "# Reading files\n\n" +
			"<!-- cat:include platform/{platform}/read-file/run-part.md -->\n\nRead every part\n");
		write(plugin, "rules/harnessa/platform/posix/cat-env/temp.md", "rm -rf\n");
		write(plugin, "rules/harnessa/platform/posix/read-file/run-part.md", "Run run-part\n");
		write(plugin, "rules/harnessa/platform/windows/cat-env/temp.md", "Remove-Item\n");
		write(plugin, "rules/harnessa/platform/windows/read-file/run-part.md", "Run run-part.cmd\n");
	}

	/**
	 * Verifies that, without the harness rule on reading a file whole, a session's reading guidance is empty and its
	 * rules are every rule that the primary agent receives inline.
	 */
	@Test
	public void keepsEveryRuleWithoutReadingGuidance() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories(); ToolScope scope = new TestToolScope())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			Path project = cleanup.add(Files.createTempDirectory("cat-project-rules-"));
			write(plugin, "rules/harnessa/cat-env.md", "# CAT environment\n\nPlugin directory guidance\n");
			ProjectRuleLoader loader = new ProjectRuleLoader(scope.yaml());

			SessionRules session = loader.loadSessionForMainAgent(plugin, null, project, "harnessa");

			requireThat(session.readingGuidance(), "readingGuidance").isEmpty();
			requireThat(session.rules(), "rules").isEqualTo(loader.loadForMainAgent(plugin, project, "harnessa"),
				"inline");
		}
	}

	/**
	 * Verifies declared prerequisite rules are injected first and YAML metadata remains out of the context.
	 */
	@Test
	public void ordersDependenciesWithoutMetadata() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			Path project = cleanup.add(Files.createTempDirectory("cat-project-rules-"));
			write(plugin, "rules/common/a-dependent.md", "---\ndepends-on: [\"../harnessa/b-intermediate.md\"]\n" +
				"---\n# Dependent\n\nDependent guidance\n");
			write(plugin, "rules/harnessa/b-intermediate.md", "---\ndepends-on: [\"./z-prerequisite.md\"]\n" +
				"---\n# Intermediate\n\nIntermediate guidance\n");
			write(plugin, "rules/harnessa/z-prerequisite.md", "# Prerequisite\n\nPrerequisite guidance\n");

			String context;
			try (ToolScope scope = new TestToolScope())
			{
				context = new ProjectRuleLoader(scope.yaml()).loadForMainAgent(plugin, project, "harnessa");
			}

			requireThat(context, "context").isEqualTo("# Prerequisite\n\nPrerequisite guidance\n\n---\n# Intermediate\n" +
				"\nIntermediate guidance\n\n---\n# Dependent\n\nDependent guidance").doesNotContain("depends-on").
				doesNotContain("---\n---");
		}
	}

	/**
	 * Verifies a rule and every declared prerequisite reach the same subagent audience.
	 */
	@Test
	public void loadsDependenciesForSubagents() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories(); ToolScope scope = new TestToolScope())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			Path project = cleanup.add(Files.createTempDirectory("cat-project-rules-"));
			write(plugin, "rules/common/backward-design.md", "---\ndepends-on: [\"./intermediate.md\"]\n---\n" +
				"# Backward Design\n\nDependent guidance\n");
			write(plugin, "rules/common/intermediate.md", "# Intermediate Goals\n\nPrerequisite guidance\n");

			String context = new ProjectRuleLoader(scope.yaml()).loadForSubagent(plugin, project, "harnessa", "worker");

			requireThat(context, "context").isEqualTo("# Intermediate Goals\n\nPrerequisite guidance\n\n---\n" +
				"# Backward Design\n\nDependent guidance");
		}
	}

	/**
	 * Verifies direct bundled rules name their lazy included rules below the plugin-root variable, which the injected
	 * skill environment defines once, instead of repeating the installed directory in every reference.
	 */
	@Test
	public void resolvesBundledLazyRuleReferences() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			Path project = cleanup.add(Files.createTempDirectory("cat-project-rules-"));
			Path lazyRule = plugin.resolve("rules/include/java/javadoc.md");
			write(plugin, "rules/common/rule-routing.md", "Before editing Java, lazy load `../include/java/javadoc.md`.\n");
			write(plugin, "rules/include/java/javadoc.md", "Javadoc guidance\n");

			String context;
			try (ToolScope scope = new TestToolScope())
			{
				context = new ProjectRuleLoader(scope.yaml()).loadForMainAgent(plugin, project, "harnessa");
			}

			requireThat(context, "context").contains("`${CAT_PLUGIN_ROOT}/rules/include/java/javadoc.md`").
				doesNotContain(lazyRule.toString()).doesNotContain("`../include/java/javadoc.md`");
		}
	}

	/**
	 * Verifies a direct rule expands source-only Markdown from its rule root without exposing the assembly directive or
	 * source-only design goals to the recipient.
	 */
	@Test
	public void expandsDirectRuleIncludes() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			Path project = cleanup.add(Files.createTempDirectory("cat-project-rules-"));
			write(plugin, "rules/common/direct.md", "# Direct\n\n<!-- cat:include ../include/common/body.md -->\n\n" +
				"Direct guidance\n");
			write(plugin, "rules/include/common/body.md", "## Design Goals\n\n- Source only.\n\n## Guidance\n\n" +
				"Shared guidance\n");

			String context;
			try (ToolScope scope = new TestToolScope())
			{
				context = new ProjectRuleLoader(scope.yaml()).loadForMainAgent(plugin, project, "harnessa");
			}

			requireThat(context, "context").contains("# Direct").contains("Shared guidance").
				contains("Direct guidance").doesNotContain("cat:include").doesNotContain("## Design Goals");
		}
	}

	/**
	 * Verifies a project rule, which no build step processes, reaches the session without its design goals or the
	 * comments that remind its developers why a goal was added.
	 */
	@Test
	public void stripsSourceOnlyProjectContent() throws IOException
	{
		// Requirement: R-I10
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			Path project = cleanup.add(Files.createTempDirectory("cat-project-rules-"));
			write(project, ".cat/rules/common/common.md", "# Project\n\n## Design Goals\n\n" +
				"<!-- Why the goal exists. -->\n- Source only.\n\n## Guidance\n\n<!-- A developer note. -->\n" +
				"Project guidance\n");

			String context;
			try (ToolScope scope = new TestToolScope())
			{
				context = new ProjectRuleLoader(scope.yaml()).loadForMainAgent(plugin, project, "harnessa");
			}

			requireThat(context, "context").contains("Project guidance").doesNotContain("## Design Goals").
				doesNotContain("Source only").doesNotContain("<!--");
		}
	}

	/**
	 * Verifies a direct rule that mentions the include directive within a line keeps that text, because only a line
	 * that consists of the directive includes a file.
	 */
	@Test
	public void keepsIncludeDirectiveMentionedInText() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			Path project = cleanup.add(Files.createTempDirectory("cat-project-rules-"));
			String mention = "Use `<!-- cat:include path -->` only to assemble source-only Markdown.";
			write(plugin, "rules/common/direct.md", "# Direct\n\n" + mention + "\n");

			String context;
			try (ToolScope scope = new TestToolScope())
			{
				context = new ProjectRuleLoader(scope.yaml()).loadForMainAgent(plugin, project, "harnessa");
			}

			requireThat(context, "context").contains(mention);
		}
	}

	/**
	 * Verifies a bundled rule states the plugin root in place of the plugin-root directive, including in source-only
	 * Markdown that it includes.
	 */
	@Test
	public void statesPluginRootInBundledRules() throws IOException
	{
		// Requirement: R-I5
		try (TemporaryDirectories cleanup = new TemporaryDirectories(); ToolScope scope = new TestToolScope())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			Path project = cleanup.add(Files.createTempDirectory("cat-project-rules-"));
			write(plugin, "rules/common/direct.md", "direct: " + ProjectRuleLoader.PLUGIN_ROOT_DIRECTIVE + "\n" +
				"<!-- cat:include ../include/common/body.md -->\n");
			write(plugin, "rules/include/common/body.md", "included: " + ProjectRuleLoader.PLUGIN_ROOT_DIRECTIVE + "\n");

			String context = new ProjectRuleLoader(scope.yaml()).loadForMainAgent(plugin.resolve("rules/.."), project,
				"harnessa");

			requireThat(context, "context").contains("direct: " + plugin + "\n").contains("included: " + plugin).
				doesNotContain(ProjectRuleLoader.PLUGIN_ROOT_DIRECTIVE);
		}
	}

	/**
	 * Verifies that a bundled rule states the project directory that the caller supplied wherever it writes the
	 * project-root directive, while project and user rules receive the directive unchanged.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void statesProjectRootInBundledRules() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories(); ToolScope scope = new TestToolScope())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			Path userRules = cleanup.add(Files.createTempDirectory("cat-user-rules-"));
			Path project = cleanup.add(Files.createTempDirectory("cat-project-rules-")).toAbsolutePath().normalize();
			write(plugin, "rules/harnessa/cat-env.md", "project: " + ProjectRuleLoader.PROJECT_ROOT_DIRECTIVE +
				"/.cat/sessions\n");
			write(userRules, "common/user.md", "user: " + ProjectRuleLoader.PROJECT_ROOT_DIRECTIVE);
			write(project, ".cat/rules/common/project.md", "own: " + ProjectRuleLoader.PROJECT_ROOT_DIRECTIVE);
			Files.createDirectories(project.resolve("module"));

			String context = new ProjectRuleLoader(scope.yaml()).loadForMainAgent(plugin, userRules,
				project.resolve("module/.."), "harnessa");

			requireThat(context, "context").contains("project: " + project + "/.cat/sessions\n").
				contains("user: " + ProjectRuleLoader.PROJECT_ROOT_DIRECTIVE).
				contains("own: " + ProjectRuleLoader.PROJECT_ROOT_DIRECTIVE);
		}
	}

	/**
	 * Verifies that a bundled rule states the user rule directory that the session loads wherever it writes the
	 * user-rules directive, and that a session without a user rule directory receives no paragraph that names it.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void statesUserRulesInBundledRules() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories(); ToolScope scope = new TestToolScope())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			Path userRules = cleanup.add(Files.createTempDirectory("cat-user-rules-")).toAbsolutePath().normalize();
			Path project = cleanup.add(Files.createTempDirectory("cat-project-rules-"));
			write(plugin, "rules/harnessa/cat-env.md", "# Environment\n\nBefore.\n\n`CAT_USER_RULES` is `" +
				ProjectRuleLoader.USER_RULES_DIRECTIVE + "`, the user rule directory.\nUse it in place of " +
				"`${CAT_USER_RULES}`.\n\nAfter.\n");
			Files.createDirectories(userRules.resolve("module"));
			ProjectRuleLoader loader = new ProjectRuleLoader(scope.yaml());

			String withUserRules = loader.loadForMainAgent(plugin, userRules.resolve("module/.."), project,
				"harnessa");
			String withoutUserRules = loader.loadForMainAgent(plugin, null, project, "harnessa");
			String missingUserRules = loader.loadForMainAgent(plugin, userRules.resolve("missing"), project,
				"harnessa");

			requireThat(withUserRules, "withUserRules").
				contains("Before.\n\n`CAT_USER_RULES` is `" + userRules + "`, the user rule directory.\n").
				contains("\n\nAfter.");
			for (String context : List.of(withoutUserRules, missingUserRules))
			{
				requireThat(context, "context").contains("Before.\n\nAfter.").doesNotContain("CAT_USER_RULES").
					doesNotContain(ProjectRuleLoader.USER_RULES_DIRECTIVE);
			}
		}
	}

	/**
	 * Verifies project and user rules receive the plugin-root directive unchanged, because the plugin root is not
	 * theirs to state.
	 * <p>
	 * The case creates real temporary directories and rule files on disk, then loads them through the real loader and
	 * tool scope, which takes over a second. The test keeps that boundary because it asserts the loaded rule text.
	 */
	@Test
	public void keepsPluginRootDirectiveOutsidePlugin() throws IOException
	{
		// Requirement: R-I5
		try (TemporaryDirectories cleanup = new TemporaryDirectories(); ToolScope scope = new TestToolScope())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			Path userRules = cleanup.add(Files.createTempDirectory("cat-user-rules-"));
			Path project = cleanup.add(Files.createTempDirectory("cat-project-rules-"));
			write(userRules, "common/user.md", "user: " + ProjectRuleLoader.PLUGIN_ROOT_DIRECTIVE);
			write(project, ".cat/rules/common/project.md", "project: " + ProjectRuleLoader.PLUGIN_ROOT_DIRECTIVE);

			String context = new ProjectRuleLoader(scope.yaml()).loadForMainAgent(plugin, userRules, project, "harnessa");

			requireThat(context, "context").contains("user: " + ProjectRuleLoader.PLUGIN_ROOT_DIRECTIVE).
				contains("project: " + ProjectRuleLoader.PLUGIN_ROOT_DIRECTIVE).doesNotContain(plugin.toString());
		}
	}

	/**
	 * Verifies the loader rejects a rule whose prerequisite is not selected for the current context.
	 */
	@Test(expectedExceptions = IOException.class, expectedExceptionsMessageRegExp = ".*dependency is not available.*")
	public void rejectsUnavailableDependency() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			Path project = cleanup.add(Files.createTempDirectory("cat-project-rules-"));
			write(plugin, "rules/common/dependent.md", "---\ndepends-on: [\"./missing.md\"]\n---\n" +
				"Dependent guidance\n");

			try (ToolScope scope = new TestToolScope())
			{
				new ProjectRuleLoader(scope.yaml()).loadForMainAgent(plugin, project, "harnessa");
			}
		}
	}

	/**
	 * Verifies the loader rejects a subagent's rule whose prerequisite only main agents load, instead of loading the
	 * prerequisite for the subagent or omitting it.
	 */
	@Test(expectedExceptions = IOException.class, expectedExceptionsMessageRegExp = ".*dependency is not available.*")
	public void rejectsDependencyOutsideAudience() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			Path project = cleanup.add(Files.createTempDirectory("cat-project-rules-"));
			write(plugin, "rules/common/dependent.md", "---\ndepends-on: [\"./main-only.md\"]\n---\n" +
				"Dependent guidance\n");
			write(plugin, "rules/common/main-only.md", "---\nagents: [\"main\"]\n---\nMain guidance\n");

			try (ToolScope scope = new TestToolScope())
			{
				new ProjectRuleLoader(scope.yaml()).loadForSubagent(plugin, project, "harnessa", "worker");
			}
		}
	}

	/**
	 * Verifies direct rules cannot use lazy-loaded path-scoped rules as prerequisites.
	 */
	@Test(expectedExceptions = IOException.class, expectedExceptionsMessageRegExp = ".*dependency is not available.*")
	public void rejectsPathScopedDependency() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			Path project = cleanup.add(Files.createTempDirectory("cat-project-rules-"));
			write(plugin, "rules/common/dependent.md", "---\ndepends-on: [\"./scoped.md\"]\n---\n" +
				"Dependent guidance\n");
			write(plugin, "rules/common/scoped.md", "---\npaths: [\"**/*.java\"]\n---\n" +
				"Scoped guidance\n");

			try (ToolScope scope = new TestToolScope())
			{
				new ProjectRuleLoader(scope.yaml()).loadForMainAgent(plugin, project, "harnessa");
			}
		}
	}

	/**
	 * Verifies lazy-loaded path-scoped rules cannot declare prerequisites.
	 */
	@Test(expectedExceptions = IOException.class, expectedExceptionsMessageRegExp = ".*Path-scoped rule cannot declare " +
		"depends-on.*")
	public void rejectsScopedRuleDependency() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			Path project = cleanup.add(Files.createTempDirectory("cat-project-rules-"));
			write(plugin, "rules/common/direct.md", "Direct guidance\n");
			write(plugin, "rules/common/scoped.md", "---\npaths: [\"**/*.java\"]\ndepends-on: [\"./direct.md\"]\n" +
				"---\nScoped guidance\n");

			try (ToolScope scope = new TestToolScope())
			{
				new ProjectRuleLoader(scope.yaml()).loadForMainAgent(plugin, project, "harnessa");
			}
		}
	}

	/**
	 * Verifies the loader rejects a frontmatter key that rules do not define, such as a misspelled dependency key,
	 * instead of ignoring the guidance it declares.
	 */
	@Test(expectedExceptions = IOException.class, expectedExceptionsMessageRegExp =
		".*Unknown frontmatter key depends_on.*supports agents, depends-on and paths.*")
	public void rejectsUnknownFrontmatterKey() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			Path project = cleanup.add(Files.createTempDirectory("cat-project-rules-"));
			write(plugin, "rules/common/direct.md", "Direct guidance\n");
			write(plugin, "rules/common/dependent.md", "---\ndepends_on: [\"./direct.md\"]\n---\n" +
				"Dependent guidance\n");

			try (ToolScope scope = new TestToolScope())
			{
				new ProjectRuleLoader(scope.yaml()).loadForMainAgent(plugin, project, "harnessa");
			}
		}
	}

	/**
	 * Verifies the loader rejects a circular dependency before it renders any rule context.
	 */
	@Test(expectedExceptions = IOException.class, expectedExceptionsMessageRegExp = ".*Cyclic rule dependency.*")
	public void rejectsCyclicDependency() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			Path project = cleanup.add(Files.createTempDirectory("cat-project-rules-"));
			write(plugin, "rules/common/first.md", "---\ndepends-on: [\"./second.md\"]\n---\n" +
				"First guidance\n");
			write(plugin, "rules/common/second.md", "---\ndepends-on: [\"./first.md\"]\n---\n" +
				"Second guidance\n");

			try (ToolScope scope = new TestToolScope())
			{
				new ProjectRuleLoader(scope.yaml()).loadForMainAgent(plugin, project, "harnessa");
			}
		}
	}

	/**
	 * Verifies a dependency cannot leave the rule tree that contains its declaring rule.
	 */
	@Test(expectedExceptions = IOException.class, expectedExceptionsMessageRegExp = ".*leaves its source root.*")
	public void rejectsOutsideRootDependency() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			Path project = cleanup.add(Files.createTempDirectory("cat-project-rules-"));
			write(plugin, "rules/common/dependent.md", "---\ndepends-on: [\"../../.cat/rules/common/terms.md\"]\n" +
				"---\nDependent guidance\n");

			try (ToolScope scope = new TestToolScope())
			{
				new ProjectRuleLoader(scope.yaml()).loadForMainAgent(plugin, project, "harnessa");
			}
		}
	}

	/**
	 * Verifies user-owned rules are injected between bundled and repository rules without requiring a repository change.
	 */
	@Test
	public void loadsUserRulesOutsideTheProject() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories(); ToolScope scope = new TestToolScope())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			Path userRules = cleanup.add(Files.createTempDirectory("cat-user-rules-"));
			Path project = cleanup.add(Files.createTempDirectory("cat-project-rules-"));
			Path userLazyRule = userRules.resolve("include/common/terms.md");
			write(plugin, "rules/common/rule.md", "bundled rule");
			write(userRules, "common/rule-routing.md", "user rule: lazy load `../include/common/terms.md`");
			write(userRules, "include/common/terms.md", "user terms");
			write(project, ".cat/rules/common/rule.md", "project rule");

			String context = new ProjectRuleLoader(scope.yaml()).loadForMainAgent(plugin, userRules, project, "harnessa");

			requireThat(context, "context").contains("bundled rule").contains("user rule").contains("project rule").
				contains("`" + userLazyRule + "`").doesNotContain("user terms");
			requireThat(context.indexOf("bundled rule"), "bundledIndex").isLessThan(context.indexOf("user rule"));
			requireThat(context.indexOf("user rule"), "userIndex").isLessThan(context.indexOf("project rule"));
		}
	}

	/**
	 * Verifies that the sources of a primary agent's rules are, once each: every rule that the loader injects or routes
	 * to, then every file that a listed file includes or refers to, and every prerequisite of a listed included rule.
	 * Rules for other harnesses and other recipients, files that no listed file names, and references that leave the
	 * rule roots or name no file are left out.
	 *
	 * @throws IOException if the rules cannot be written or read
	 */
	@Test
	public void listsSourcesForMainAgent() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories(); ToolScope scope = new TestToolScope())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			Path userRules = cleanup.add(Files.createTempDirectory("cat-user-rules-"));
			Path project = cleanup.add(Files.createTempDirectory("cat-project-rules-"));
			write(plugin, "rules/common/default.md", "<!-- cat:include ../include/common/body.md -->\n\n" +
				"Load `${CAT_PLUGIN_ROOT}/rules/include/common/lazy.md`.");
			write(plugin, "rules/include/common/body.md", "Before drafting, load `write.md`.");
			write(plugin, "rules/include/common/write.md", "Write clearly. See `lazy.md`.");
			write(plugin, "rules/include/common/lazy.md", "Lazy guidance");
			write(plugin, "rules/include/common/unused.md", "Never named");
			write(plugin, "rules/common/subagent.md", "---\nagents: [subagents]\n---\nSubagent rule");
			write(plugin, "rules/harnessa/path.md", "---\npaths: [\"*.java\"]\n---\nJava rule");
			write(plugin, "rules/harnessb/other.md", "Other harness");
			write(userRules, "common/personal.md", "Load `../include/common/detail.md`.");
			write(userRules, "include/common/detail.md", "---\ndepends-on: [prerequisite.md]\n---\nDetail");
			write(userRules, "include/common/prerequisite.md", "Prerequisite");
			write(project, ".cat/rules/common/project.md", "Project rule. See `missing.md` and `" +
				plugin.resolve("rules/include/common/unused.md") + "`.");

			List<RuleSource> sources = new ProjectRuleLoader(scope.yaml()).sourcesForMainAgent(plugin, userRules,
				project, "harnessa");

			Path defaultRule = plugin.resolve("rules/common/default.md");
			Path body = plugin.resolve("rules/include/common/body.md");
			Path personal = userRules.resolve("common/personal.md");
			Path detail = userRules.resolve("include/common/detail.md");
			requireThat(sources, "sources").isEqualTo(List.of(
				new RuleSource(defaultRule, RuleSource.Kind.INJECTED, Optional.empty()),
				new RuleSource(plugin.resolve("rules/harnessa/path.md"), RuleSource.Kind.ROUTED, Optional.empty()),
				new RuleSource(personal, RuleSource.Kind.INJECTED, Optional.empty()),
				new RuleSource(project.resolve(".cat/rules/common/project.md"), RuleSource.Kind.INJECTED,
					Optional.empty()),
				new RuleSource(body, RuleSource.Kind.INCLUDED, Optional.of(defaultRule)),
				new RuleSource(plugin.resolve("rules/include/common/lazy.md"), RuleSource.Kind.REFERENCED,
					Optional.of(defaultRule)),
				new RuleSource(detail, RuleSource.Kind.REFERENCED, Optional.of(personal)),
				new RuleSource(plugin.resolve("rules/include/common/write.md"), RuleSource.Kind.REFERENCED,
					Optional.of(body)),
				new RuleSource(userRules.resolve("include/common/prerequisite.md"), RuleSource.Kind.PREREQUISITE,
					Optional.of(detail))));
		}
	}

	/**
	 * Verifies that a referenced file addressed only to subagents is left out of the main agent's sources, whether it
	 * is a project rule or a bundled rule that keeps its {@code agents} frontmatter.
	 *
	 * @throws IOException if the rules cannot be written or read
	 */
	@Test
	public void omitsReferencedSubagentFile() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories(); ToolScope scope = new TestToolScope())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-")).toAbsolutePath().normalize();
			Path project = cleanup.add(Files.createTempDirectory("cat-project-rules-")).toAbsolutePath().normalize();
			write(project, ".cat/rules/common/routing.md", "Before reviewing, load " +
				"`${CAT_PROJECT_ROOT}/.cat/rules/include/subagents.md` and " +
				"`${CAT_PLUGIN_ROOT}/rules/include/common/bundled.md`.");
			write(project, ".cat/rules/include/subagents.md", "---\nagents: [\"subagents\"]\n---\nSubagent guidance");
			write(plugin, "rules/include/common/bundled.md", "---\nagents: [\"subagents\"]\n---\nBundled guidance");

			List<RuleSource> sources = new ProjectRuleLoader(scope.yaml()).sourcesForMainAgent(plugin, null,
				project, "harnessa");

			Path routing = project.resolve(".cat/rules/common/routing.md");
			requireThat(sources, "sources").isEqualTo(List.of(
				new RuleSource(routing, RuleSource.Kind.INJECTED, Optional.empty())));
		}
	}

	/**
	 * Verifies that a referenced file stays in the main agent's sources when its {@code agents} frontmatter names the
	 * main agent or is absent.
	 *
	 * @throws IOException if the rules cannot be written or read
	 */
	@Test
	public void listsReferencedMainAgentFile() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories(); ToolScope scope = new TestToolScope())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-")).toAbsolutePath().normalize();
			Path project = cleanup.add(Files.createTempDirectory("cat-project-rules-")).toAbsolutePath().normalize();
			write(project, ".cat/rules/common/routing.md", "Before building, load " +
				"`${CAT_PROJECT_ROOT}/.cat/rules/include/main.md`, " +
				"`${CAT_PROJECT_ROOT}/.cat/rules/include/everyone.md` and " +
				"`${CAT_PROJECT_ROOT}/.cat/rules/include/unrestricted.md`.");
			write(project, ".cat/rules/include/main.md", "---\nagents: [\"main\"]\n---\nMain guidance");
			write(project, ".cat/rules/include/everyone.md",
				"---\nagents: [\"main\", \"subagents\"]\n---\nShared guidance");
			write(project, ".cat/rules/include/unrestricted.md", "Unrestricted guidance");

			List<RuleSource> sources = new ProjectRuleLoader(scope.yaml()).sourcesForMainAgent(plugin, null,
				project, "harnessa");

			Path routing = project.resolve(".cat/rules/common/routing.md");
			requireThat(sources, "sources").isEqualTo(List.of(
				new RuleSource(routing, RuleSource.Kind.INJECTED, Optional.empty()),
				new RuleSource(project.resolve(".cat/rules/include/main.md"), RuleSource.Kind.REFERENCED,
					Optional.of(routing)),
				new RuleSource(project.resolve(".cat/rules/include/everyone.md"), RuleSource.Kind.REFERENCED,
					Optional.of(routing)),
				new RuleSource(project.resolve(".cat/rules/include/unrestricted.md"), RuleSource.Kind.REFERENCED,
					Optional.of(routing))));
		}
	}

	/**
	 * Verifies that a project rule's reference through the project directory lists the project rule that it names,
	 * and that such a reference to a project file outside the project's rules is left out.
	 *
	 * @throws IOException if the rules cannot be written or read
	 */
	@Test
	public void listsProjectRuleNamedThroughProjectRoot() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories(); ToolScope scope = new TestToolScope())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-")).toAbsolutePath().normalize();
			Path project = cleanup.add(Files.createTempDirectory("cat-project-rules-")).toAbsolutePath().normalize();
			write(project, ".cat/rules/common/routing.md", "Before building, load " +
				"`${CAT_PROJECT_ROOT}/.cat/rules/include/build.md`. See `${CAT_PROJECT_ROOT}/docs/guide.md`.");
			write(project, ".cat/rules/include/build.md", "Build guidance");
			write(project, "docs/guide.md", "Guide");

			List<RuleSource> sources = new ProjectRuleLoader(scope.yaml()).sourcesForMainAgent(plugin, null,
				project, "harnessa");

			Path routing = project.resolve(".cat/rules/common/routing.md");
			requireThat(sources, "sources").isEqualTo(List.of(
				new RuleSource(routing, RuleSource.Kind.INJECTED, Optional.empty()),
				new RuleSource(project.resolve(".cat/rules/include/build.md"), RuleSource.Kind.REFERENCED,
					Optional.of(routing))));
		}
	}

	/**
	 * Verifies that a user rule's reference through the user rule directory lists the user rule that it names.
	 *
	 * @throws IOException if the rules cannot be written or read
	 */
	@Test
	public void listsUserRuleNamedThroughUserRules() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories(); ToolScope scope = new TestToolScope())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-")).toAbsolutePath().normalize();
			Path userRules = cleanup.add(Files.createTempDirectory("cat-user-rules-")).toAbsolutePath().normalize();
			Path project = cleanup.add(Files.createTempDirectory("cat-project-rules-")).toAbsolutePath().normalize();
			write(userRules, "common/personal.md", "Before reviewing, load `${CAT_USER_RULES}/include/x.md`.");
			write(userRules, "include/x.md", "Review guidance");

			List<RuleSource> sources = new ProjectRuleLoader(scope.yaml()).sourcesForMainAgent(plugin, userRules,
				project, "harnessa");

			Path personal = userRules.resolve("common/personal.md");
			requireThat(sources, "sources").isEqualTo(List.of(
				new RuleSource(personal, RuleSource.Kind.INJECTED, Optional.empty()),
				new RuleSource(userRules.resolve("include/x.md"), RuleSource.Kind.REFERENCED, Optional.of(personal))));
		}
	}

	/**
	 * Verifies that a user rule that another user rule refers to is left out of the main agent's sources when its
	 * {@code agents} frontmatter addresses only subagents, and stays in them when it names the main agent.
	 *
	 * @throws IOException if the rules cannot be written or read
	 */
	@Test
	public void omitsReferencedSubagentUserFile() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories(); ToolScope scope = new TestToolScope())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-")).toAbsolutePath().normalize();
			Path userRules = cleanup.add(Files.createTempDirectory("cat-user-rules-")).toAbsolutePath().normalize();
			Path project = cleanup.add(Files.createTempDirectory("cat-project-rules-")).toAbsolutePath().normalize();
			write(userRules, "common/personal.md", "Before reviewing, load " +
				"`${CAT_USER_RULES}/include/subagents.md` and `${CAT_USER_RULES}/include/main.md`.");
			write(userRules, "include/subagents.md", "---\nagents: [\"subagents\"]\n---\nSubagent guidance");
			write(userRules, "include/main.md", "---\nagents: [\"main\"]\n---\nMain guidance");

			List<RuleSource> sources = new ProjectRuleLoader(scope.yaml()).sourcesForMainAgent(plugin, userRules,
				project, "harnessa");

			Path personal = userRules.resolve("common/personal.md");
			requireThat(sources, "sources").isEqualTo(List.of(
				new RuleSource(personal, RuleSource.Kind.INJECTED, Optional.empty()),
				new RuleSource(userRules.resolve("include/main.md"), RuleSource.Kind.REFERENCED, Optional.of(personal))));
		}
	}

	/**
	 * Verifies that a project rule's and a user rule's references through the plugin's rule directory list the
	 * bundled rules that they name.
	 *
	 * @throws IOException if the rules cannot be written or read
	 */
	@Test
	public void listsBundledRuleNamedThroughPluginRoot() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories(); ToolScope scope = new TestToolScope())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-")).toAbsolutePath().normalize();
			Path userRules = cleanup.add(Files.createTempDirectory("cat-user-rules-")).toAbsolutePath().normalize();
			Path project = cleanup.add(Files.createTempDirectory("cat-project-rules-")).toAbsolutePath().normalize();
			write(plugin, "rules/include/common/y.md", "Bundled guidance");
			write(plugin, "rules/include/common/z.md", "More bundled guidance");
			write(userRules, "common/personal.md", "Load `${CAT_PLUGIN_ROOT}/rules/include/common/z.md`.");
			write(project, ".cat/rules/common/team.md", "Load `${CAT_PLUGIN_ROOT}/rules/include/common/y.md`. " +
				"Never `${CAT_PLUGIN_ROOT}/rules/../escape.md`.");
			write(plugin, "escape.md", "Outside the bundled rules");

			List<RuleSource> sources = new ProjectRuleLoader(scope.yaml()).sourcesForMainAgent(plugin, userRules,
				project, "harnessa");

			Path personal = userRules.resolve("common/personal.md");
			Path team = project.resolve(".cat/rules/common/team.md");
			requireThat(sources, "sources").isEqualTo(List.of(
				new RuleSource(personal, RuleSource.Kind.INJECTED, Optional.empty()),
				new RuleSource(team, RuleSource.Kind.INJECTED, Optional.empty()),
				new RuleSource(plugin.resolve("rules/include/common/z.md"), RuleSource.Kind.REFERENCED,
					Optional.of(personal)),
				new RuleSource(plugin.resolve("rules/include/common/y.md"), RuleSource.Kind.REFERENCED,
					Optional.of(team))));
		}
	}

	/**
	 * Verifies a project rule that a session's rules send an agent to lazy load is copied without its frontmatter,
	 * design goals, comments and rule variables, and that the context names the copy instead of the original.
	 *
	 * @throws IOException if the rules cannot be written or read
	 */
	@Test
	public void copiesLazyRuleWithoutSourceOnlyContent() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories(); ToolScope scope = new TestToolScope())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-")).toAbsolutePath().normalize();
			Path project = cleanup.add(Files.createTempDirectory("cat-project-rules-")).toAbsolutePath().normalize();
			SessionDirectory session = openSession(project);
			Path copies = session.ruleCopies();
			write(project, ".cat/rules/common/routing.md",
				"Before building, lazy load `${CAT_PROJECT_ROOT}/.cat/rules/include/build.md`.");
			write(project, ".cat/rules/include/build.md", "---\nagents: [\"main\"]\n---\n## Design Goals\n\n" +
				"- Source only.\n\n## Guidance\n\n<!-- A developer note. -->\nBuild with ${CAT_RULE_BUILD_TOOL}.\n");
			ProjectRuleLoader loader = new ProjectRuleLoader(scope.yaml(), Platform.current(),
				Map.of("BUILD_TOOL", () -> "Maven"));

			String context = loader.loadForMainAgent(plugin, null, project, "harnessa", session);

			Path copy = copies.resolve("project/include/build.md");
			requireThat(context, "context").contains("`" + copy + "`").
				doesNotContain("${CAT_PROJECT_ROOT}/.cat/rules/include/build.md").
				doesNotContain(project.resolve(".cat/rules/include/build.md").toString());
			requireThat(Files.readString(copy), "copy").contains("Build with Maven.").doesNotContain("agents").
				doesNotContain("Design Goals").doesNotContain("Source only").doesNotContain("<!--").
				doesNotContain("${CAT_RULE_");
		}
	}

	/**
	 * Verifies a project rule whose lazy-load reference is not a valid path on any operating system, because it contains
	 * a NUL character, stays in the session's context with the reference left as written, and that the loader does not
	 * throw. A reference that the running operating system rejects as a path, such as one with a {@code <}, which
	 * Windows rejects, must be skipped the same way.
	 *
	 * @throws IOException if the rules cannot be written or read
	 */
	@Test
	public void skipsProjectReferenceThatIsNotAPath() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories(); ToolScope scope = new TestToolScope())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			Path project = cleanup.add(Files.createTempDirectory("cat-project-rules-"));
			write(project, ".cat/rules/common/routing.md", "Before building, lazy load `bad\u0000name.md`.");

			String context = new ProjectRuleLoader(scope.yaml()).loadForMainAgent(plugin, project, "harnessa");

			requireThat(context, "context").contains("Before building, lazy load `bad\u0000name.md`.");
		}
	}

	/**
	 * Verifies a bundled rule whose lazy-load reference is not a valid path on any operating system, because it
	 * contains a NUL character, stays in the session's context with the reference left as written, and that the loader
	 * does not throw.
	 *
	 * @throws IOException if the rules cannot be written or read
	 */
	@Test
	public void skipsBundledReferenceThatIsNotAPath() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories(); ToolScope scope = new TestToolScope())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			Path project = cleanup.add(Files.createTempDirectory("cat-project-rules-"));
			write(plugin, "rules/common/routing.md", "Before building, lazy load `bad\u0000name.md`.");

			String context = new ProjectRuleLoader(scope.yaml()).loadForMainAgent(plugin, project, "harnessa");

			requireThat(context, "context").contains("Before building, lazy load `bad\u0000name.md`.");
		}
	}

	/**
	 * Verifies a project rule whose lazy-load reference is not a valid path on any operating system, because it
	 * contains a NUL character, is not copied, stays in the session's context with the reference left as written, and
	 * that the loader does not throw, when the session writes copies of the rules that it names.
	 *
	 * @throws IOException if the rules cannot be written or read
	 */
	@Test
	public void skipsCopiedReferenceThatIsNotAPath() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories(); ToolScope scope = new TestToolScope())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-")).toAbsolutePath().normalize();
			Path project = cleanup.add(Files.createTempDirectory("cat-project-rules-")).toAbsolutePath().normalize();
			SessionDirectory session = openSession(project);
			write(project, ".cat/rules/common/routing.md", "Before building, lazy load `bad\u0000name.md`.");

			String context = new ProjectRuleLoader(scope.yaml()).loadForMainAgent(plugin, null, project, "harnessa",
				session);

			requireThat(context, "context").contains("Before building, lazy load `bad\u0000name.md`.");
		}
	}

	/**
	 * Verifies a bundled rule that writes the stand-in for the installation directory followed by names that are not a
	 * valid path on any operating system, because one contains a NUL character, keeps the stand-in and names as
	 * written in the session's context, and that the loader does not throw.
	 *
	 * @throws IOException if the rules cannot be written or read
	 */
	@Test
	public void keepsStandInPathThatIsNotAPath() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories(); ToolScope scope = new TestToolScope())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			Path project = cleanup.add(Files.createTempDirectory("cat-project-rules-"));
			write(plugin, "rules/common/routing.md", "Open <!-- cat:plugin-root -->/rules/bad\u0000name.md now.");

			String context = new ProjectRuleLoader(scope.yaml()).loadForMainAgent(plugin, project, "harnessa");

			requireThat(context, "context").contains("Open <!-- cat:plugin-root -->/rules/bad\u0000name.md now.");
		}
	}

	/**
	 * Verifies an installed rule that writes {@code ${CAT_PLUGIN_ROOT}} followed by names that are not a valid path on
	 * any operating system, because one contains a NUL character, keeps the notation and names as written in the
	 * rendered rule, and that the loader does not throw.
	 *
	 * @throws IOException if the rule cannot be written or read
	 */
	@Test
	public void keepsInstalledRuleRootPathThatIsNotAPath() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories(); ToolScope scope = new TestToolScope())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			write(plugin, "rules/common/routing.md", "Open ${CAT_PLUGIN_ROOT}/rules/bad\u0000name.md now.");

			String rule = new ProjectRuleLoader(scope.yaml()).loadRule(plugin, Path.of("common/routing.md"));

			requireThat(rule, "rule").contains("Open ${CAT_PLUGIN_ROOT}/rules/bad\u0000name.md now.");
		}
	}

	/**
	 * Verifies the instruction to load a path-scoped project or user rule names the rule's copy, and that the copy
	 * holds the rule without its frontmatter.
	 *
	 * @throws IOException if the rules cannot be written or read
	 */
	@Test
	public void pointsPathScopedProjectRuleAtCopy() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories(); ToolScope scope = new TestToolScope())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-")).toAbsolutePath().normalize();
			Path userRules = cleanup.add(Files.createTempDirectory("cat-user-rules-")).toAbsolutePath().normalize();
			Path project = cleanup.add(Files.createTempDirectory("cat-project-rules-")).toAbsolutePath().normalize();
			SessionDirectory session = openSession(project);
			Path copies = session.ruleCopies();
			write(project, ".cat/rules/common/java.md",
				"---\npaths: [\"*.java\"]\n---\n## Design Goals\n\n- Source only.\n\n## Guidance\n\nJava guidance\n");
			write(userRules, "common/text.md", "---\npaths: [\"*.txt\"]\n---\nText guidance");

			String context = new ProjectRuleLoader(scope.yaml()).loadForMainAgent(plugin, userRules, project, "harnessa",
				session);

			Path projectCopy = copies.resolve("project/common/java.md");
			Path userCopy = copies.resolve("user/common/text.md");
			String trigger = "` only when you read or edit a file inside the project `${CAT_PROJECT_ROOT}` whose path " +
				"relative to it matches ";
			requireThat(context, "context").contains("Load `" + userCopy + trigger + "[*.txt].").
				contains("Load `" + projectCopy + trigger + "[*.java].").
				doesNotContain(project.resolve(".cat/rules/common/java.md").toString()).
				doesNotContain(userRules.resolve("common/text.md").toString());
			requireThat(Files.readString(projectCopy), "projectCopy").contains("Java guidance").doesNotContain("paths").
				doesNotContain("Design Goals");
			requireThat(Files.readString(userCopy), "userCopy").isEqualTo("Text guidance");
		}
	}

	/**
	 * Returns the folders of a CAT session directory that hold the rules' copies and that a link can stand for, with
	 * each kind of link.
	 *
	 * @return the folder, relative to the session directory, and the kind of link
	 */
	@DataProvider
	public Object[][] linkedCopyFolders()
	{
		return new Object[][]
		{
			{"rule-copies", FolderLink.SYMBOLIC_LINK},
			{"rule-copies", FolderLink.JUNCTION},
			{"rule-copies/project", FolderLink.SYMBOLIC_LINK},
			{"rule-copies/project", FolderLink.JUNCTION}
		};
	}

	/**
	 * Verifies that a link in place of a folder of the rules' copies is replaced with a real folder, so that the copy is
	 * written there and nothing is created where the link led.
	 *
	 * @param folder the folder that is a link, relative to the session directory
	 * @param kind   the kind of link
	 * @throws IOException if the rules cannot be written or read
	 */
	@Test(dataProvider = "linkedCopyFolders")
	public void replacesLinkedRuleCopiesFolder(String folder, FolderLink kind) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories(); ToolScope scope = new TestToolScope())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-")).toRealPath();
			Path userRules = cleanup.add(Files.createTempDirectory("cat-user-rules-")).toRealPath();
			Path project = cleanup.add(Files.createTempDirectory("cat-project-rules-")).toRealPath();
			Path outside = cleanup.add(Files.createTempDirectory("cat-outside-"));
			SessionDirectory session = openSession(project);
			Path link = session.directory().resolve(folder);
			Files.createDirectories(link.getParent());
			kind.create(link, outside);
			write(project, ".cat/rules/common/java.md", "---\npaths: [\"*.java\"]\n---\nJava guidance\n");

			new ProjectRuleLoader(scope.yaml()).loadForMainAgent(plugin, userRules, project, "harnessa", session);

			requireThat(copiedFiles(outside), "outsideFiles").isEmpty();
			requireThat(Files.isDirectory(link, LinkOption.NOFOLLOW_LINKS), "linkIsFolder").isTrue();
			requireThat(Files.readString(session.ruleCopies().resolve("project/common/java.md")), "copy").
				contains("Java guidance");
			requireThat(session.linkNotice().orElse(""), "linkNotice").contains(link.toString());
		}
	}

	/**
	 * Verifies that when a link that CAT refuses to write through stops the copy of a rule, the notice for the user
	 * names the link.
	 *
	 * @throws IOException if the rules cannot be written or read
	 */
	@Test
	public void noticesRefusedLinkThatStopsCopy() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories(); ToolScope scope = new TestToolScope())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-")).toRealPath();
			Path userRules = cleanup.add(Files.createTempDirectory("cat-user-rules-")).toRealPath();
			Path project = cleanup.add(Files.createTempDirectory("cat-project-rules-")).toRealPath();
			Path outside = cleanup.add(Files.createTempDirectory("cat-outside-"));
			SessionDirectory session = openSession(project);
			Path sessions = project.resolve(".cat/sessions");
			FolderLink.SYMBOLIC_LINK.swapIn(sessions, outside.resolve("moved"),
				Files.createDirectory(outside.resolve("target")));
			write(project, ".cat/rules/common/java.md", "---\npaths: [\"*.java\"]\n---\nJava guidance\n");

			new ProjectRuleLoader(scope.yaml()).loadForMainAgent(plugin, userRules, project, "harnessa", session);

			requireThat(session.linkNotice().orElse(""), "linkNotice").
				contains(sessions + " is a link, and CAT writes nothing through it.");
		}
	}

	/**
	 * Verifies a rule's copy names the copies of the rules that it refers to, whether it names them from the project
	 * directory or relative to its own directory, and that the copies of those rules exist even when they refer to each
	 * other.
	 *
	 * @throws IOException if the rules cannot be written or read
	 */
	@Test
	public void rewritesReferencesInsideCopies() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories(); ToolScope scope = new TestToolScope())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-")).toAbsolutePath().normalize();
			Path project = cleanup.add(Files.createTempDirectory("cat-project-rules-")).toAbsolutePath().normalize();
			SessionDirectory session = openSession(project);
			Path copies = session.ruleCopies();
			write(project, ".cat/rules/common/routing.md",
				"Before building, lazy load `${CAT_PROJECT_ROOT}/.cat/rules/include/a.md`.");
			write(project, ".cat/rules/include/a.md",
				"A names `b.md` and `${CAT_PROJECT_ROOT}/.cat/rules/include/c.md`.");
			write(project, ".cat/rules/include/b.md", "B names `a.md`.");
			write(project, ".cat/rules/include/c.md", "C names no rule.");

			String context = new ProjectRuleLoader(scope.yaml()).loadForMainAgent(plugin, null, project, "harnessa",
				session);

			Path a = copies.resolve("project/include/a.md");
			Path b = copies.resolve("project/include/b.md");
			Path c = copies.resolve("project/include/c.md");
			requireThat(context, "context").contains("`" + a + "`");
			requireThat(Files.readString(a), "a").isEqualTo("A names `" + b + "` and `" + c + "`.");
			requireThat(Files.readString(b), "b").isEqualTo("B names `" + a + "`.");
			requireThat(Files.readString(c), "c").isEqualTo("C names no rule.");
			requireThat(copiedFiles(copies), "copiedFiles").
				isEqualTo(List.of("project/include/a.md", "project/include/b.md", "project/include/c.md"));
		}
	}

	/**
	 * Verifies a rule outside the {@code include} folder is copied to the same folder below the copy folder when a rule
	 * refers to it.
	 *
	 * @throws IOException if the rules cannot be written or read
	 */
	@Test
	public void copiesNestedRuleOutsideInclude() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories(); ToolScope scope = new TestToolScope())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-")).toAbsolutePath().normalize();
			Path project = cleanup.add(Files.createTempDirectory("cat-project-rules-")).toAbsolutePath().normalize();
			SessionDirectory session = openSession(project);
			Path copies = session.ruleCopies();
			String nested = "common/rule-coverage/plugin-rule-placement.md";
			write(project, ".cat/rules/common/routing.md",
				"Before placing a rule, lazy load `${CAT_PROJECT_ROOT}/.cat/rules/" + nested + "`.");
			write(project, ".cat/rules/" + nested, "Placement guidance");

			String context = new ProjectRuleLoader(scope.yaml()).loadForMainAgent(plugin, null, project, "harnessa",
				session);

			Path copy = copies.resolve("project/" + nested);
			requireThat(context, "context").contains("`" + copy + "`");
			requireThat(Files.readString(copy), "copy").isEqualTo("Placement guidance");
			requireThat(copiedFiles(copies), "copiedFiles").isEqualTo(List.of("project/" + nested));
		}
	}

	/**
	 * Verifies a user rule that another user rule names through the user rule directory is copied below the copy
	 * folder's {@code user} folder, and that the context names the copy.
	 *
	 * @throws IOException if the rules cannot be written or read
	 */
	@Test
	public void copiesUserRuleNamedThroughUserRules() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories(); ToolScope scope = new TestToolScope())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-")).toAbsolutePath().normalize();
			Path userRules = cleanup.add(Files.createTempDirectory("cat-user-rules-")).toAbsolutePath().normalize();
			Path project = cleanup.add(Files.createTempDirectory("cat-project-rules-")).toAbsolutePath().normalize();
			SessionDirectory session = openSession(project);
			Path copies = session.ruleCopies();
			write(userRules, "common/rule-routing.md", "When troubleshooting, lazy load `${CAT_USER_RULES}/include/lb.md`.");
			write(userRules, "include/lb.md", "---\nagents: [\"main\"]\n---\nLoad balancer guidance");

			String context = new ProjectRuleLoader(scope.yaml()).loadForMainAgent(plugin, userRules, project, "harnessa",
				session);

			Path copy = copies.resolve("user/include/lb.md");
			requireThat(context, "context").contains("`" + copy + "`").doesNotContain("${CAT_USER_RULES}/include/lb.md").
				doesNotContain(userRules.resolve("include/lb.md").toString());
			requireThat(Files.readString(copy), "copy").isEqualTo("Load balancer guidance");
			requireThat(copiedFiles(copies), "copiedFiles").isEqualTo(List.of("user/include/lb.md"));
		}
	}

	/**
	 * Verifies a reference to a rule inside the rule directory becomes the copy's path, while a reference to a bundled
	 * rule, to a project file outside the rules, to a rule of the other rule root, to no file, or to a file outside the
	 * rule directory stays as written and copies nothing.
	 *
	 * @throws IOException if the rules cannot be written or read
	 */
	@Test
	public void keepsReferencesOutsideRuleDirectory() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories(); ToolScope scope = new TestToolScope())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-")).toAbsolutePath().normalize();
			Path userRules = cleanup.add(Files.createTempDirectory("cat-user-rules-")).toAbsolutePath().normalize();
			Path project = cleanup.add(Files.createTempDirectory("cat-project-rules-")).toAbsolutePath().normalize();
			SessionDirectory session = openSession(project);
			Path copies = session.ruleCopies();
			List<String> unchanged = List.of("${CAT_PLUGIN_ROOT}/rules/include/common/x.md",
				"${CAT_PROJECT_ROOT}/docs/guide.md", "${CAT_USER_RULES}/include/u.md",
				"${CAT_PROJECT_ROOT}/.cat/rules/include/missing.md", "../../../docs/guide.md");
			write(plugin, "rules/include/common/x.md", "Bundled guidance");
			write(project, "docs/guide.md", "Guide");
			write(userRules, "include/u.md", "User guidance");
			write(project, ".cat/rules/include/inside.md", "Inside guidance");
			write(project, ".cat/rules/include/p.md", "Project guidance");
			StringBuilder routing = new StringBuilder("Inside: `${CAT_PROJECT_ROOT}/.cat/rules/include/inside.md`.");
			for (String reference : unchanged)
				routing.append(" Outside: `").append(reference).append("`.");
			write(project, ".cat/rules/common/routing.md", routing.toString());
			write(userRules, "common/personal.md", "Other root: `${CAT_PROJECT_ROOT}/.cat/rules/include/p.md`.");

			String context = new ProjectRuleLoader(scope.yaml()).loadForMainAgent(plugin, userRules, project, "harnessa",
				session);

			requireThat(context, "context").contains("Inside: `" + copies.resolve("project/include/inside.md") + "`.").
				contains("Other root: `${CAT_PROJECT_ROOT}/.cat/rules/include/p.md`.");
			for (String reference : unchanged)
				requireThat(context, "context").contains("Outside: `" + reference + "`.");
			requireThat(copiedFiles(copies), "copiedFiles").isEqualTo(List.of("project/include/inside.md"));
		}
	}

	/**
	 * Verifies a rule that declares prerequisites is listed by the copy of the rule and the copies of its
	 * prerequisites, for project and user rules, and that those copies exist.
	 *
	 * @throws IOException if the rules cannot be written or read
	 */
	@Test
	public void pointsLazyDependenciesAtCopies() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories(); ToolScope scope = new TestToolScope())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-")).toAbsolutePath().normalize();
			Path userRules = cleanup.add(Files.createTempDirectory("cat-user-rules-")).toAbsolutePath().normalize();
			Path project = cleanup.add(Files.createTempDirectory("cat-project-rules-")).toAbsolutePath().normalize();
			SessionDirectory session = openSession(project);
			Path copies = session.ruleCopies();
			write(project, ".cat/rules/include/dependent.md", "---\ndepends-on: [prerequisite.md]\n---\nDependent");
			write(project, ".cat/rules/include/prerequisite.md", "Prerequisite");
			write(userRules, "include/personal.md", "---\ndepends-on: [base.md]\n---\nPersonal");
			write(userRules, "include/base.md", "Base");

			String context = new ProjectRuleLoader(scope.yaml()).loadForMainAgent(plugin, userRules, project, "harnessa",
				session);

			requireThat(context, "context").contains("When lazy loading `" + copies.resolve("project/include/dependent.md") +
					"`, first lazy load `" + copies.resolve("project/include/prerequisite.md") + "`.").
				contains("When lazy loading `" + copies.resolve("user/include/personal.md") + "`, first lazy load `" +
					copies.resolve("user/include/base.md") + "`.").
				doesNotContain(".cat/rules/include/dependent.md").doesNotContain(userRules.toString());
			requireThat(copiedFiles(copies), "copiedFiles").isEqualTo(List.of("project/include/dependent.md",
				"project/include/prerequisite.md", "user/include/base.md", "user/include/personal.md"));
		}
	}

	/**
	 * Verifies a rule's copy holds the source-only Markdown that the rule includes, without the include directive, and
	 * that a reference inside the included Markdown names the copy of the rule that it refers to.
	 *
	 * @throws IOException if the rules cannot be written or read
	 */
	@Test
	public void expandsIncludesInCopies() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories(); ToolScope scope = new TestToolScope())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-")).toAbsolutePath().normalize();
			Path project = cleanup.add(Files.createTempDirectory("cat-project-rules-")).toAbsolutePath().normalize();
			SessionDirectory session = openSession(project);
			Path copies = session.ruleCopies();
			write(project, ".cat/rules/common/routing.md",
				"Before building, lazy load `${CAT_PROJECT_ROOT}/.cat/rules/include/main.md`.");
			write(project, ".cat/rules/include/main.md",
				"# Main\n\n<!-- cat:include ../fragments/body.md -->\n\nTail guidance\n");
			write(project, ".cat/rules/fragments/body.md",
				"## Design Goals\n\n- Source only.\n\n## Guidance\n\nFragment text naming `../include/ref.md`.\n");
			write(project, ".cat/rules/include/ref.md", "Ref guidance");

			new ProjectRuleLoader(scope.yaml()).loadForMainAgent(plugin, null, project, "harnessa", session);

			String main = Files.readString(copies.resolve("project/include/main.md"));
			requireThat(main, "main").contains("Fragment text naming `" + copies.resolve("project/include/ref.md") + "`.").
				contains("Tail guidance").doesNotContain("cat:include").doesNotContain("Design Goals");
			requireThat(copiedFiles(copies), "copiedFiles").
				isEqualTo(List.of("project/include/main.md", "project/include/ref.md"));
		}
	}

	/**
	 * Verifies loading the rules again rewrites a copy whose original changed.
	 *
	 * @throws IOException if the rules cannot be written or read
	 */
	@Test
	public void refreshesCopyAfterOriginalChanges() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories(); ToolScope scope = new TestToolScope())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-")).toAbsolutePath().normalize();
			Path project = cleanup.add(Files.createTempDirectory("cat-project-rules-")).toAbsolutePath().normalize();
			SessionDirectory session = openSession(project);
			Path copies = session.ruleCopies();
			write(project, ".cat/rules/common/routing.md",
				"Before building, lazy load `${CAT_PROJECT_ROOT}/.cat/rules/include/build.md`.");
			write(project, ".cat/rules/include/build.md", "Old guidance");
			ProjectRuleLoader loader = new ProjectRuleLoader(scope.yaml());
			loader.loadForMainAgent(plugin, null, project, "harnessa", session);
			Path copy = copies.resolve("project/include/build.md");
			requireThat(Files.readString(copy), "firstCopy").isEqualTo("Old guidance");

			write(project, ".cat/rules/include/build.md", "New guidance");
			loader.loadForSubagent(plugin, null, project, "harnessa", "worker", session);

			requireThat(Files.readString(copy), "secondCopy").isEqualTo("New guidance");
			requireThat(copiedFiles(copies), "copiedFiles").isEqualTo(List.of("project/include/build.md"));
		}
	}

	/**
	 * Verifies loading leaves no temporary file in the rule-copies folder, whether it writes the copies or finds them
	 * current.
	 *
	 * @throws IOException if the rules cannot be written or read
	 */
	@Test
	public void leavesNoTemporaryFileInCopiesFolder() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories(); ToolScope scope = new TestToolScope())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-")).toAbsolutePath().normalize();
			Path project = cleanup.add(Files.createTempDirectory("cat-project-rules-")).toAbsolutePath().normalize();
			SessionDirectory session = openSession(project);
			Path copies = session.ruleCopies();
			write(project, ".cat/rules/common/routing.md",
				"Before building, lazy load `${CAT_PROJECT_ROOT}/.cat/rules/include/build.md`.");
			write(project, ".cat/rules/include/build.md", "Build guidance");
			ProjectRuleLoader loader = new ProjectRuleLoader(scope.yaml());

			loader.loadForMainAgent(plugin, null, project, "harnessa", session);
			List<String> afterFirstLoad = temporaryFiles(copies);
			loader.loadForMainAgent(plugin, null, project, "harnessa", session);
			List<String> afterSecondLoad = temporaryFiles(copies);

			requireThat(copiedFiles(copies), "copiedFiles").isEqualTo(List.of("project/include/build.md"));
			requireThat(afterFirstLoad, "afterFirstLoad").isEmpty();
			requireThat(afterSecondLoad, "afterSecondLoad").isEmpty();
		}
	}

	/**
	 * Verifies loading again does not rewrite a copy whose content is already correct: the copy's last-modified time
	 * and file identity stay the same.
	 *
	 * @throws IOException if the rules cannot be written or read
	 */
	@Test
	public void keepsCurrentCopyUntouched() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories(); ToolScope scope = new TestToolScope())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-")).toAbsolutePath().normalize();
			Path project = cleanup.add(Files.createTempDirectory("cat-project-rules-")).toAbsolutePath().normalize();
			SessionDirectory session = openSession(project);
			Path copies = session.ruleCopies();
			write(project, ".cat/rules/common/routing.md",
				"Before building, lazy load `${CAT_PROJECT_ROOT}/.cat/rules/include/build.md`.");
			write(project, ".cat/rules/include/build.md", "Build guidance");
			ProjectRuleLoader loader = new ProjectRuleLoader(scope.yaml());
			loader.loadForMainAgent(plugin, null, project, "harnessa", session);
			Path copy = copies.resolve("project/include/build.md");
			// A rewrite sets the last-modified time to the time of the rewrite, which differs from this earlier time
			FileTime earlier = FileTime.from(Instant.now().minus(Duration.ofDays(1)).truncatedTo(ChronoUnit.SECONDS));
			Files.setLastModifiedTime(copy, earlier);
			// A rewrite replaces the copy with another file, so the hard link keeps the copy's earlier file. Windows reports
			// no fileKey for any file, so comparing file keys cannot tell a rewrite there from an untouched copy.
			Path earlierFile = Files.createLink(plugin.resolve("earlier-copy.md"), copy);

			loader.loadForSubagent(plugin, null, project, "harnessa", "worker", session);

			requireThat(Files.isSameFile(copy, earlierFile), "copyIsEarlierFile").isTrue();
			requireThat(Files.getLastModifiedTime(copy), "lastModifiedTime").isEqualTo(earlier);
			requireThat(Files.readString(copy), "copy").isEqualTo("Build guidance");
		}
	}

	/**
	 * Verifies a lazy rule whose copy cannot be rendered stays on its own path in the context, the loader reports the
	 * rule file and the cause in one line, and the other lazy rule keeps its copy.
	 *
	 * @param rule  the content of the lazy rule whose copy cannot be rendered
	 * @param cause text that the report of the failure holds
	 * @throws IOException if the rules cannot be written or read
	 */
	@Test(dataProvider = "unrenderableRules")
	public void keepsRulePathWhenCopyCannotBeRendered(String rule, String cause) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories(); ToolScope scope = new TestToolScope())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-")).toAbsolutePath().normalize();
			Path project = cleanup.add(Files.createTempDirectory("cat-project-rules-")).toAbsolutePath().normalize();
			SessionDirectory session = openSession(project);
			Path copies = session.ruleCopies();
			write(project, ".cat/rules/common/other.md", "Other injected guidance");
			write(project, ".cat/rules/common/routing.md",
				"Before building, lazy load `${CAT_PROJECT_ROOT}/.cat/rules/include/good.md`. " +
				"Before testing, lazy load `${CAT_PROJECT_ROOT}/.cat/rules/guides/broken.md`.");
			write(project, ".cat/rules/include/good.md", "Good guidance");
			write(project, ".cat/rules/guides/broken.md", rule);
			ByteArrayOutputStream errorBytes = new ByteArrayOutputStream();
			ProjectRuleLoader loader = new ProjectRuleLoader(scope.yaml(), Platform.current(), Map.of(),
				new PrintStream(errorBytes, true, StandardCharsets.UTF_8));

			String context = loader.loadForMainAgent(plugin, null, project, "harnessa", session);

			String report = errorBytes.toString(StandardCharsets.UTF_8);
			requireThat(context, "context").contains("Other injected guidance").
				contains("lazy load `" + copies.resolve("project/include/good.md") + "`.").
				contains("lazy load `${CAT_PROJECT_ROOT}/.cat/rules/guides/broken.md`.").
				doesNotContain(copies.resolve("project/guides/broken.md").toString());
			requireThat(copiedFiles(copies), "copiedFiles").isEqualTo(List.of("project/include/good.md"));
			requireThat(report.strip().lines().count(), "reportLines").isEqualTo(1L);
			requireThat(report, "report").contains(project.resolve(".cat/rules/guides/broken.md").toString()).
				contains(cause);
		}
	}

	/**
	 * Provides lazy rules whose copies cannot be rendered.
	 *
	 * @return for each rule, the rule's content and text that the report of the failure holds
	 */
	@DataProvider(name = "unrenderableRules")
	public Object[][] unrenderableRules()
	{
		return new Object[][]
			{
				{"Build with ${CAT_RULE_NO_SUCH_VARIABLE}.", "NO_SUCH_VARIABLE"},
				{"Before\n\n<!-- cat:include ../fragments/missing.md -->\n", "include"},
				{"---\nagents: [\"main\"]\nBuild guidance", "frontmatter"}
			};
	}

	/**
	 * Verifies a lazy rule whose copy cannot be rendered because the resolver of a rule variable that the rule uses
	 * throws an unchecked exception stays on its own path in the context, the loader reports the rule file and the cause
	 * in one line, and the other lazy rule keeps its copy and the rest of the rules load.
	 *
	 * @throws IOException if the rules cannot be written or read
	 */
	@Test
	public void keepsPathWhenResolverThrowsUnchecked() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories(); ToolScope scope = new TestToolScope())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-")).toAbsolutePath().normalize();
			Path project = cleanup.add(Files.createTempDirectory("cat-project-rules-")).toAbsolutePath().normalize();
			SessionDirectory session = openSession(project);
			Path copies = session.ruleCopies();
			write(project, ".cat/rules/common/other.md", "Other injected guidance");
			write(project, ".cat/rules/common/routing.md",
				"Before building, lazy load `${CAT_PROJECT_ROOT}/.cat/rules/include/good.md`. " +
				"Before testing, lazy load `${CAT_PROJECT_ROOT}/.cat/rules/guides/broken.md`.");
			write(project, ".cat/rules/include/good.md", "Good guidance");
			write(project, ".cat/rules/guides/broken.md", "Build with ${CAT_RULE_BROKEN}.");
			ByteArrayOutputStream errorBytes = new ByteArrayOutputStream();
			ProjectRuleLoader loader = new ProjectRuleLoader(scope.yaml(), Platform.current(),
				Map.of("BROKEN", () ->
				{
					throw new IllegalArgumentException("Resolver refuses the value");
				}), new PrintStream(errorBytes, true, StandardCharsets.UTF_8));

			String context = loader.loadForMainAgent(plugin, null, project, "harnessa", session);

			String report = errorBytes.toString(StandardCharsets.UTF_8);
			requireThat(context, "context").contains("Other injected guidance").
				contains("lazy load `" + copies.resolve("project/include/good.md") + "`.").
				contains("lazy load `${CAT_PROJECT_ROOT}/.cat/rules/guides/broken.md`.").
				doesNotContain(copies.resolve("project/guides/broken.md").toString());
			requireThat(copiedFiles(copies), "copiedFiles").isEqualTo(List.of("project/include/good.md"));
			requireThat(report.strip().lines().count(), "reportLines").isEqualTo(1L);
			requireThat(report, "report").contains(project.resolve(".cat/rules/guides/broken.md").toString()).
				contains("Resolver refuses the value");
		}
	}

	/**
	 * Verifies a lazy rule that is a symbolic link and declares prerequisites stays on its own path in the context while
	 * the other lazy rules keep their copies.
	 *
	 * @throws IOException if the rules cannot be written or read
	 */
	@Test
	public void keepsPathOfSymbolicLinkRule() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories(); ToolScope scope = new TestToolScope())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-")).toAbsolutePath().normalize();
			Path project = cleanup.add(Files.createTempDirectory("cat-project-rules-")).toAbsolutePath().normalize();
			SessionDirectory session = openSession(project);
			Path copies = session.ruleCopies();
			Path target = write(project, "docs/linked-target.md", "---\ndepends-on: [prerequisite.md]\n---\nLinked");
			write(project, ".cat/rules/include/prerequisite.md", "Prerequisite");
			Files.createSymbolicLink(project.resolve(".cat/rules/include/linked.md"), target);
			ByteArrayOutputStream errorBytes = new ByteArrayOutputStream();
			ProjectRuleLoader loader = new ProjectRuleLoader(scope.yaml(), Platform.current(), Map.of(),
				new PrintStream(errorBytes, true, StandardCharsets.UTF_8));

			String context = loader.loadForMainAgent(plugin, null, project, "harnessa", session);

			Path linked = project.resolve(".cat/rules/include/linked.md");
			String report = errorBytes.toString(StandardCharsets.UTF_8);
			requireThat(context, "context").contains("When lazy loading `.cat/rules/include/linked.md`, first lazy load `" +
					copies.resolve("project/include/prerequisite.md") + "`.").
				doesNotContain(copies.resolve("project/include/linked.md").toString());
			requireThat(copiedFiles(copies), "copiedFiles").isEqualTo(List.of("project/include/prerequisite.md"));
			requireThat(report.strip().lines().count(), "reportLines").isEqualTo(1L);
			requireThat(report, "report").contains(linked.toString());
		}
	}

	/**
	 * Verifies a copy that cannot be written leaves its rule on the rule's own path in the context, with one line in the
	 * report, while the other lazy rule keeps its copy and the rest of the rules load.
	 *
	 * @throws IOException if the rules cannot be written or read
	 */
	@Test
	public void keepsRulePathWhenCopyCannotBeWritten() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories(); ToolScope scope = new TestToolScope())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-")).toAbsolutePath().normalize();
			Path project = cleanup.add(Files.createTempDirectory("cat-project-rules-")).toAbsolutePath().normalize();
			SessionDirectory session = openSession(project);
			Path copies = session.ruleCopies();
			write(project, ".cat/rules/common/routing.md",
				"Before building, lazy load `${CAT_PROJECT_ROOT}/.cat/rules/include/build.md`. " +
				"Before testing, lazy load `${CAT_PROJECT_ROOT}/.cat/rules/include/test.md`.");
			write(project, ".cat/rules/include/build.md", "Build guidance");
			write(project, ".cat/rules/include/test.md", "Test guidance");
			// A folder where the copy belongs makes the copy's file impossible to write, while the copies folder stays usable
			Files.createDirectories(copies.resolve("project/include/test.md"));
			ByteArrayOutputStream errorBytes = new ByteArrayOutputStream();
			ProjectRuleLoader loader = new ProjectRuleLoader(scope.yaml(), Platform.current(), Map.of(),
				new PrintStream(errorBytes, true, StandardCharsets.UTF_8));

			String context = loader.loadForMainAgent(plugin, null, project, "harnessa", session);

			String report = errorBytes.toString(StandardCharsets.UTF_8);
			requireThat(context, "context").contains("lazy load `" + copies.resolve("project/include/build.md") + "`.").
				contains("lazy load `${CAT_PROJECT_ROOT}/.cat/rules/include/test.md`.").
				doesNotContain(copies.resolve("project/include/test.md").toString());
			requireThat(Files.readString(copies.resolve("project/include/build.md")), "buildCopy").
				isEqualTo("Build guidance");
			requireThat(report.strip().lines().count(), "reportLines").isEqualTo(1L);
			requireThat(report, "report").contains(project.resolve(".cat/rules/include/test.md").toString());
		}
	}

	/**
	 * Verifies a rule-copies folder that cannot be created leaves every lazy rule on its own path in the context, with
	 * one line in the report, and that the rest of the rules load.
	 *
	 * @throws IOException if the rules cannot be written or read
	 */
	@Test
	public void keepsPathsWhenCopiesFolderIsUnusable() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories(); ToolScope scope = new TestToolScope())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-")).toAbsolutePath().normalize();
			Path userRules = cleanup.add(Files.createTempDirectory("cat-user-rules-")).toAbsolutePath().normalize();
			Path project = cleanup.add(Files.createTempDirectory("cat-project-rules-")).toAbsolutePath().normalize();
			SessionDirectory session = openSession(project);
			// A regular file where the folder belongs
			Path copies = Files.writeString(session.ruleCopies(), "Not a folder");
			write(project, ".cat/rules/common/other.md", "Other injected guidance");
			write(project, ".cat/rules/common/routing.md",
				"Before building, lazy load `${CAT_PROJECT_ROOT}/.cat/rules/include/build.md`.");
			write(project, ".cat/rules/include/build.md", "Build guidance");
			write(project, ".cat/rules/common/java.md", "---\npaths: [\"*.java\"]\n---\nJava guidance");
			write(userRules, "include/personal.md", "---\ndepends-on: [base.md]\n---\nPersonal");
			write(userRules, "include/base.md", "Base");
			ByteArrayOutputStream errorBytes = new ByteArrayOutputStream();
			ProjectRuleLoader loader = new ProjectRuleLoader(scope.yaml(), Platform.current(), Map.of(),
				new PrintStream(errorBytes, true, StandardCharsets.UTF_8));

			String context = loader.loadForMainAgent(plugin, userRules, project, "harnessa", session);

			String report = errorBytes.toString(StandardCharsets.UTF_8);
			requireThat(context, "context").contains("Other injected guidance").
				contains("lazy load `${CAT_PROJECT_ROOT}/.cat/rules/include/build.md`.").
				contains("Load `" + project.resolve(".cat/rules/common/java.md") + "` only when you read or edit a file ").
				contains("When lazy loading `" + userRules.resolve("include/personal.md") + "`, first lazy load `" +
					userRules.resolve("include/base.md") + "`.").
				doesNotContain(copies.toString());
			requireThat(copies, "copies").isRegularFile();
			requireThat(report.strip().lines().count(), "reportLines").isEqualTo(1L);
			requireThat(report, "report").contains(copies.toString());
		}
	}

	/**
	 * Verifies a rule whose copy cannot be rendered and a rule-copies folder that cannot be created are two failures
	 * with two causes, so the report holds one line for each, and every lazy rule stays on its own path in the context.
	 *
	 * @throws IOException if the rules cannot be written or read
	 */
	@Test
	public void reportsRuleAndFolderFailuresApart() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories(); ToolScope scope = new TestToolScope())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-")).toAbsolutePath().normalize();
			Path project = cleanup.add(Files.createTempDirectory("cat-project-rules-")).toAbsolutePath().normalize();
			SessionDirectory session = openSession(project);
			// A regular file where the folder belongs
			Path copies = Files.writeString(session.ruleCopies(), "Not a folder");
			write(project, ".cat/rules/common/routing.md",
				"Before testing, lazy load `${CAT_PROJECT_ROOT}/.cat/rules/guides/broken.md`. " +
				"Before building, lazy load `${CAT_PROJECT_ROOT}/.cat/rules/include/good.md`.");
			write(project, ".cat/rules/guides/broken.md", "Build with ${CAT_RULE_NO_SUCH_VARIABLE}.");
			write(project, ".cat/rules/include/good.md", "Good guidance");
			ByteArrayOutputStream errorBytes = new ByteArrayOutputStream();
			ProjectRuleLoader loader = new ProjectRuleLoader(scope.yaml(), Platform.current(), Map.of(),
				new PrintStream(errorBytes, true, StandardCharsets.UTF_8));

			String context = loader.loadForMainAgent(plugin, null, project, "harnessa", session);

			List<String> reportLines = errorBytes.toString(StandardCharsets.UTF_8).strip().lines().toList();
			requireThat(context, "context").
				contains("lazy load `${CAT_PROJECT_ROOT}/.cat/rules/guides/broken.md`.").
				contains("lazy load `${CAT_PROJECT_ROOT}/.cat/rules/include/good.md`.").
				doesNotContain(copies.toString());
			requireThat(reportLines, "reportLines").size().isEqualTo(2);
			requireThat(reportLines.get(0), "ruleLine").contains(project.resolve(".cat/rules/guides/broken.md").toString()).
				contains("NO_SUCH_VARIABLE");
			requireThat(reportLines.get(1), "folderLine").contains(copies.toString());
		}
	}

	/**
	 * Opens a session's CAT session directory in a project.
	 *
	 * @param project the project
	 * @return the CAT session directory
	 * @throws IOException if the directory cannot be created
	 */
	private static SessionDirectory openSession(Path project) throws IOException
	{
		return GitProjects.openSession(project, "0c3e9e1a-5d3f-4d2b-9f51-2c8f6f0a7b11", HARNESS_A,
			project.resolve("configuration"), Instant.parse("2026-01-01T00:00:00Z"), JsonMapper.builder().build());
	}

	/**
	 * Lists the temporary files below a rule-copies folder.
	 *
	 * @param copies the rule-copies folder
	 * @return the slash-separated paths of the files whose names end in {@code .tmp}, relative to {@code copies},
	 *   sorted, or none if the folder does not exist
	 * @throws IOException if the folder cannot be read
	 */
	private static List<String> temporaryFiles(Path copies) throws IOException
	{
		return copiedFiles(copies).stream().filter(file -> file.endsWith(".tmp")).toList();
	}

	/**
	 * Lists the files below a rule-copies folder.
	 *
	 * @param copies the rule-copies folder
	 * @return the slash-separated paths of the files relative to {@code copies}, sorted, or none if the folder does not
	 *   exist
	 * @throws IOException if the folder cannot be read
	 */
	private static List<String> copiedFiles(Path copies) throws IOException
	{
		if (Files.notExists(copies))
			return List.of();
		try (Stream<Path> files = Files.walk(copies))
		{
			return files.filter(Files::isRegularFile).map(file -> copies.relativize(file).toString().replace('\\', '/')).
				sorted().toList();
		}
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
	 * Verifies that a rule dependency that starts at a root is refused.
	 *
	 * @param text the dependency's text
	 * @throws IOException if the rules cannot be written
	 */
	@Test(dataProvider = "rootedTexts", dataProviderClass = RootedPaths.class,
		expectedExceptions = IOException.class, expectedExceptionsMessageRegExp = ".*dependency must be relative.*")
	public void rejectsRootedDependency(String text) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories(); ToolScope scope = new TestToolScope())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));
			Path project = cleanup.add(Files.createTempDirectory("cat-project-rules-"));
			write(plugin, "rules/common/dependent.md", "---\ndepends-on: [\"" + text.replace("\\", "\\\\") +
				"\"]\n---\nDependent guidance\n");

			new ProjectRuleLoader(scope.yaml()).loadForMainAgent(plugin, project, "harnessa");
		}
	}

	/**
	 * Verifies that an installed rule requested by a path that starts at a root is refused.
	 *
	 * @param text the rule's text
	 * @throws IOException if the rule cannot be read
	 */
	@Test(dataProvider = "rootedTexts", dataProviderClass = RootedPaths.class,
		expectedExceptions = IllegalArgumentException.class)
	public void refusesRootedInstalledRule(String text) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories(); ToolScope scope = new TestToolScope())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-rules-"));

			new ProjectRuleLoader(scope.yaml()).loadRule(plugin, Path.of(text));
		}
	}
}
