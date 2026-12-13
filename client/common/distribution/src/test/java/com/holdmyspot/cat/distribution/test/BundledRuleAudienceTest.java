package com.holdmyspot.cat.distribution.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.SortedSet;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.ProjectRuleLoader;
import com.holdmyspot.cat.common.ShellQuoting;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.ToolScope;
import com.holdmyspot.cat.common.fakes.test.TestToolScope;
import com.holdmyspot.cat.distribution.bundle.RuleArtifactRouter;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;

/**
 * Tests which bundled rules reach each agent audience.
 */
public final class BundledRuleAudienceTest
{
	/**
	 * The start of the former names of CAT's agent families and of the delegation rule's companion.
	 */
	private static final String FORMER_PREFIX = "plan-";
	/**
	 * The start of each paragraph of the clear-writing rule that every reply follows.
	 */
	private static final List<String> REPLY_PARAGRAPHS = List.of(
		"Before writing, identify the intended reader, where they will read the text,",
		"For every reader-facing artifact other than a prompt file, name the actor, input or state, action, " +
			"result, and next decision",
		"In text that states a condition for a reader to apply, a condition that selects a decision is not a name:",
		"Remove each qualifier in turn and compare the shorter name or description",
		"Omit an internal structural qualifier when the intended reader never uses that distinction.",
		"When a conclusion applies only to the items or cases established by a preceding condition, retain that subset",
		"When a name or description reports a value that is combined or chosen from several values,",
		"When reporting an implementation decision that the user did not need to approve, first state the observable",
		"When a check, observation, or result cannot prove a conclusion,",
		"When reporting an unavailable prerequisite that the reader must restore,",
		"When one word names two or more different things in the same project and the project cannot rename any of them,",
		"Lead with the answer or outcome and match the reader's requested level of detail.",
		"Concision does not permit leaving out text that the message refers to",
		"When discussing different scenarios, consider a compact visual before writing the comparison as prose.",
		"When a message to the user refers to text, such as an option, proposal, wording, quotation, file content,",
		"This requirement outranks the shortest-complete-response preference above",
		"After a completed check confirms the existing plan, report that confirmation and the next planned action.",
		"Before finalizing, read the actual draft",
		"Give an answer once, complete, after your last tool call.",
		"When the draft repeats an exact identifier, path, command, input, or other machine-readable value",
		"When a phrase in your reply points to one particular thing, such as \"the file's path\",");
	/**
	 * The clear-writing file whose guidance every reader already has, relative to the plugin's {@code rules}
	 * directory.
	 */
	private static final String CLEAR_WRITING_REPLIES = "include/common/write-clearly/replies.md";
	/**
	 * Each phrase by which a bundled rule refers to Clear Writing guidance, mapped to the files that hold that guidance,
	 * relative to the plugin's {@code rules} directory.
	 */
	private static final Map<String, List<String>> CLEAR_WRITING_REFERENCES = Map.of(
		// The naming criteria and the guidance on qualifiers that a name carries
		"the Clear Writing naming criteria",
		List.of("include/common/write-clearly/naming.md", CLEAR_WRITING_REPLIES),
		"the Clear Writing rule on product, framework, and implementation names",
		List.of("include/common/write-clearly/explanations.md"),
		"Clear Writing's rule on writing for the reader and the place they read", List.of(CLEAR_WRITING_REPLIES),
		"the foundational Clear Writing success-update guidance", List.of(CLEAR_WRITING_REPLIES),
		// The general writing routes later in the same file
		"the general Clear Writing routes below", List.of("common/rule-routing.md"));
	/**
	 * The condition, on one line, under which both the rule routing and the rest of the clear-writing rule have the
	 * writer read the explanation guidance and the guidance on claims about a change.
	 */
	private static final String EXPLANATION_TRIGGER = "When the text explains a cause, a diagnosis, a behavior that " +
		"its reader would not predict, or what places a case inside a category, threshold, or decision setting, or " +
		"states an instruction that depends on two inputs or states being different, also read " +
		"`${CAT_PLUGIN_ROOT}/rules/include/common/write-clearly/explanations.md` and " +
		"`${CAT_PLUGIN_ROOT}/rules/include/common/write-clearly/change-claims.md`.";
	/**
	 * The start of each paragraph of the clear-writing rule that applies when the writer does what
	 * {@link #EXPLANATION_TRIGGER} names.
	 */
	private static final List<String> EXPLANATION_PARAGRAPHS = List.of(
		"Use a product, framework, or implementation name only when it changes the explained behavior.",
		"When the instruction depends on two inputs or states being different, name the concrete alternatives",
		"Apply the same standard to a new category, exception, boundary, or conclusion.",
		"When defining a threshold, probability, range, or other decision setting, state the boundary and the decision",
		"When text states or depends on a behavior that its intended reader would not predict,");
	/**
	 * The start of each paragraph of the clear-writing rule that applies when naming a new concept.
	 */
	private static final List<String> NAMING_PARAGRAPHS = List.of(
		"Before naming a concept, identify the established terms already used for the same subject.",
		"Reuse an established term when it accurately denotes the same concept.",
		"Define a new term at its first use by saying what it represents, who uses it, and what result it affects,");
	/**
	 * The start of each paragraph of the clear-writing rule that applies when asking the user a question.
	 */
	private static final List<String> QUESTION_PARAGRAPHS = List.of(
		"When asking a reader to choose among alternatives, describe the concrete work each alternative starts");
	/**
	 * The start of each paragraph of the clear-writing rule that applies when recommending, designing, implementing, or
	 * reviewing a change.
	 */
	private static final List<String> CHANGE_CLAIM_PARAGRAPHS = List.of(
		"When an operation runs after work moves to another process, directory, or other state,",
		"When claiming that an operation changes a check, comparison, or later decision,",
		"When reporting that a rule, review, or check prevents a failure,");
	/**
	 * The start of each paragraph that the clear-writing rule keeps for prompt files.
	 */
	private static final List<String> PARENT_PARAGRAPHS = List.of(
		"For a prompt file, write first for the agent that executes it.");
	/**
	 * The paragraph starts of each part of the clear-writing rule.
	 */
	private static final List<List<String>> CLEAR_WRITING_PARTS = List.of(PARENT_PARAGRAPHS, REPLY_PARAGRAPHS,
		NAMING_PARAGRAPHS, QUESTION_PARAGRAPHS, EXPLANATION_PARAGRAPHS, CHANGE_CLAIM_PARAGRAPHS);

	/** Creates a test instance. */
	public BundledRuleAudienceTest()
	{
	}

	/**
	 * Verifies a subagent receives CAT's rule routing and request-execution rule in both harnesses, so it can
	 * lazy load engineering rules such as design quality, TDD and testing and decide which gaps to escalate, while the
	 * rules about interacting with the user stay with the main agent. Neither agent receives the design-quality rule
	 * itself at startup, nor the decision-area indexes that route to rules such as build workflow and failure
	 * regression promotion; both receive the routes to those indexes.
	 * <p>
	 * Copying and routing the complete bundled rule trees, then loading all four audience/harness combinations, can take
	 * over one second. A smaller synthetic tree would miss regressions in shipped audience metadata and dependencies.
	 */
	@Test
	public void subagentGetsRoutingNotUserRules() throws IOException, URISyntaxException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories(); ToolScope scope = new TestToolScope())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-bundled-rules-"));
			Path project = cleanup.add(Files.createTempDirectory("cat-bundled-rules-project-"));
			BundledRules.copy(plugin.resolve("rules"));
			RuleArtifactRouter.route(plugin, scope.yaml());
			ProjectRuleLoader loader = new ProjectRuleLoader(scope.yaml());

			for (String harness : List.of("claude", "codex"))
			{
				String subagent = loader.loadForSubagent(plugin, project, harness, "cat:reviewer");
				requireThat(subagent, harness + "Subagent").contains("# CAT Rule Routing").
					contains("include/common/design-quality.md`").doesNotContain("# Design Quality").
					contains("include/common/rule-routing/builds.md`").
					doesNotContain("# Build and CI Rule Routing").doesNotContain("# Test Rule Routing").
					contains("include/common/rule-routing/failures.md`").
					doesNotContain("# Failure and Workaround Rule Routing").
					contains("lazy load `").contains("# Request Execution").
					doesNotContain("# User Request Scheduling").doesNotContain("# File Links");

				String main = loader.loadForMainAgent(plugin, project, harness);
				requireThat(main, harness + "Main").contains("# CAT Rule Routing").
					contains("# Request Execution").contains("# User Request Scheduling").contains("# File Links").
					contains("include/common/rule-routing/builds.md`").contains("include/common/rule-routing/tests.md`").
					doesNotContain("# Build and CI Rule Routing").doesNotContain("# Test Rule Routing").
					doesNotContain("# Build Workflow Development").
					doesNotContain("# Remote Runner Testing").doesNotContain("# Design Quality");
			}
			requireThat(Files.readString(plugin.resolve("rules/include/common/rule-routing/failures.md")),
				"failureIndex").contains("A subagent does not load this rule");
		}
	}

	/**
	 * Verifies the bundled rule routing sends an agent that is about to save a memory to the rule that places persistent
	 * guidance in project rules, and that the rule names no harness.
	 *
	 * @throws IOException        if the bundled rules cannot be copied
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	@Test
	public void memoryRouteLoadsPlacementRule() throws IOException, URISyntaxException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-bundled-rules-"));
			BundledRules.copy(plugin.resolve("rules"));
			requireThat(Files.readString(plugin.resolve("rules/common/rule-routing.md")), "routing").
				contains("Before saving a memory").contains("include/common/persistent-guidance-placement.md");
			requireThat(Files.readString(plugin.resolve("rules/include/common/persistent-guidance-placement.md")),
				"rule").contains("the project's rules").doesNotContain("Claude").doesNotContain("Codex");
		}
	}

	/**
	 * Verifies a subagent of either harness receives the request-execution and goal guidance that governs how work is
	 * done, checked and reported, but not the guidance on talking with the user: reusing earlier answers, answering
	 * about content shown in the conversation and continuing an active goal. The main agent receives all of it.
	 *
	 * @throws IOException        if the bundled rules cannot be copied, routed, or loaded
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	@Test
	public void subagentGetsWorkGuidanceNotUserGuidance() throws IOException, URISyntaxException
	{
		List<String> workGuidance = List.of(
			"Resolve implementation questions yourself using the best long-term approach",
			"Before escalating a choice during authorized implementation",
			"When translating a request into a tool or workflow invocation, supply an optional limit",
			"When a request states or implies a factual claim that the requested action depends on, check the claim " +
				"before acting on it.",
			"For every workflow, name the terminal goal and the acceptance evidence that proves it.",
			"Record every required terminal gate and its required evidence before execution.",
			"Match evidence to the claim each terminal gate makes.",
			"When new work arises, such as a user instruction",
			"Do not mark a goal blocked because the current agent reaches a turn, token, context, polling, tool-wait, " +
				"or estimated duration limit.",
			"Before deciding whether a goal is blocked, reporting that work is blocked, or classifying a missing input as " +
				"external",
			"Before an irreversible action that represents completion");
		List<String> userGuidance = List.of(
			"Before re-answering a question, repeating an investigation, or redoing an action whose subject appeared " +
				"earlier in the conversation",
			"A context reset, compaction, handoff, or missing local recollection does not show that the earlier result " +
				"is absent or invalid.",
			"When the requester asks about content already in the conversation, such as a report, result, diff, or " +
				"sequence of events, answer from that content first",
			"With an active goal, do not stop because of turn length, context, task size, or a dirty worktree.");
		try (TemporaryDirectories cleanup = new TemporaryDirectories(); ToolScope scope = new TestToolScope())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-bundled-rules-"));
			Path project = cleanup.add(Files.createTempDirectory("cat-bundled-rules-project-"));
			BundledRules.copy(plugin.resolve("rules"));
			RuleArtifactRouter.route(plugin, scope.yaml());
			ProjectRuleLoader loader = new ProjectRuleLoader(scope.yaml());

			for (String harness : List.of("claude", "codex"))
			{
				String subagent = oneLine(loader.loadForSubagent(plugin, project, harness, "cat:reviewer"));
				String main = oneLine(loader.loadForMainAgent(plugin, project, harness));
				for (String guidance : workGuidance)
				{
					requireThat(subagent, harness + "Subagent").contains(guidance);
					requireThat(main, harness + "Main").contains(guidance);
				}
				for (String guidance : userGuidance)
				{
					requireThat(subagent, harness + "Subagent").doesNotContain(guidance);
					requireThat(main, harness + "Main").contains(guidance);
				}
			}
		}
	}

	/**
	 * Verifies the guidance on which questions to ask the user reaches the main agent of either harness and a Codex
	 * subagent exactly once each, but not a Claude subagent. A Codex agent receives it before its rules on requesting
	 * user input, which apply it.
	 *
	 * @throws IOException        if the bundled rules cannot be copied, routed, or loaded
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	@Test
	public void questionGuidanceReachesAskingAgents() throws IOException, URISyntaxException
	{
		String questionGuidance = "and apply its product-policy and material architecture/design classification; that " +
			"rule decides which decisions the user must settle.";
		try (TemporaryDirectories cleanup = new TemporaryDirectories(); ToolScope scope = new TestToolScope())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-bundled-rules-"));
			Path project = cleanup.add(Files.createTempDirectory("cat-bundled-rules-project-"));
			BundledRules.copy(plugin.resolve("rules"));
			RuleArtifactRouter.route(plugin, scope.yaml());
			ProjectRuleLoader loader = new ProjectRuleLoader(scope.yaml());

			String codexSubagent = oneLine(loader.loadForSubagent(plugin, project, "codex", "cat:reviewer"));
			String codexMain = oneLine(loader.loadForMainAgent(plugin, project, "codex"));
			for (String codex : List.of(codexSubagent, codexMain))
			{
				requireThat(occurrences(codex, questionGuidance), "codexQuestionGuidance").isEqualTo(1);
				requireThat(codex.indexOf(questionGuidance), "codexQuestionGuidanceIndex").
					isLessThan(codex.indexOf("# Requesting User Input"));
			}
			String claudeMain = oneLine(loader.loadForMainAgent(plugin, project, "claude"));
			requireThat(occurrences(claudeMain, questionGuidance), "claudeMainQuestionGuidance").isEqualTo(1);
			String claudeSubagent = oneLine(loader.loadForSubagent(plugin, project, "claude", "cat:reviewer"));
			requireThat(claudeSubagent, "claudeSubagent").doesNotContain(questionGuidance);
		}
	}

	/**
	 * Verifies Codex agents receive the read-file rule at startup, stating the installed plugin's directory, which
	 * holds the {@code run-part} and {@code read-part} commands it names, while Claude agents, which do not ship those
	 * commands, do not receive the rule. On Windows, the rule names the batch files that PowerShell runs. Both Codex
	 * audiences get the request server's direct launch instruction before the wrapper example.
	 *
	 * @throws IOException if the bundled rules cannot be copied, routed, or loaded
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	@Test
	public void codexAgentsGetReadFileRule() throws IOException, URISyntaxException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories(); ToolScope scope = new TestToolScope())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-bundled-rules-"));
			Path project = cleanup.add(Files.createTempDirectory("cat-bundled-rules-project-"));
			BundledRules.copy(plugin.resolve("rules"));
			RuleArtifactRouter.route(plugin, scope.yaml());
			String pluginRoot = "the CAT plugin's root directory, `" + plugin.toAbsolutePath().normalize() + "`.";

			for (Platform platform : List.of(Platform.LINUX_X64, Platform.WINDOWS_X64))
			{
				ProjectRuleLoader loader = new ProjectRuleLoader(scope.yaml(), platform);
				String runPart;
				Path bin = plugin.toAbsolutePath().normalize().resolve("bin");
				if (platform.isWindows())
					runPart = "& " + ShellQuoting.powerShell(bin.resolve("run-part.cmd").toString());
				else
					runPart = ShellQuoting.posix(bin.resolve("run-part").toString()) + " <<'EOF'";
				for (String codex : List.of(loader.loadSessionForMainAgent(plugin, null, project, "codex").
					readingGuidance(), loader.loadForSubagent(plugin, project, "codex", "cat:reviewer")))
				{
					requireThat(codex, platform + "Codex").contains("# Reading Command Output").contains(pluginRoot).
						contains(runPart).doesNotContain(ProjectRuleLoader.PLUGIN_ROOT_DIRECTIVE);
					String directStartup = "Start the CAT request server directly by its absolute path";
					requireThat(codex, platform + "CodexDirectStartup").contains(directStartup);
					requireThat(codex.indexOf(directStartup), platform + "CodexDirectStartupIndex").
						isLessThan(codex.indexOf(runPart));
				}
				requireThat(loader.loadForMainAgent(plugin, project, "claude"), platform + "Claude").
					doesNotContain("# Reading Command Output");
			}
		}
	}

	/**
	 * Verifies Codex agents receive the rule on commands that are still running at startup, both in a session's rules
	 * and in a subagent's, on POSIX and Windows, while Claude agents, which the rule's Codex tool results do not
	 * describe, do not receive it.
	 *
	 * @throws IOException if the bundled rules cannot be copied, routed, or loaded
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	@Test
	public void codexAgentsGetRunningCommandRule() throws IOException, URISyntaxException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories(); ToolScope scope = new TestToolScope())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-bundled-rules-"));
			Path project = cleanup.add(Files.createTempDirectory("cat-bundled-rules-project-"));
			BundledRules.copy(plugin.resolve("rules"));
			RuleArtifactRouter.route(plugin, scope.yaml());

			for (Platform platform : List.of(Platform.LINUX_X64, Platform.WINDOWS_X64))
			{
				ProjectRuleLoader loader = new ProjectRuleLoader(scope.yaml(), platform);
				for (String codex : List.of(loader.loadSessionForMainAgent(plugin, null, project, "codex").rules(),
					loader.loadForSubagent(plugin, project, "codex", "cat:reviewer")))
				{
					requireThat(codex, platform + "Codex").contains("# Commands Still Running");
				}
				requireThat(loader.loadForMainAgent(plugin, project, "claude"), platform + "Claude").
					doesNotContain("# Commands Still Running");
			}
		}
	}

	/**
	 * Verifies Claude agents receive, at startup in a session's rules and in a subagent's, the guidance to write,
	 * update and delete auto-memory files and the memory index with the file-editing tools and never through the shell,
	 * and to report a failed memory write instead of working around the sandbox, while Codex agents, whose sandbox does
	 * not govern Claude's memory folder, do not receive it.
	 *
	 * @throws IOException if the bundled rules cannot be copied, routed, or loaded
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	@Test
	public void claudeAgentsGetMemoryWriteGuidance() throws IOException, URISyntaxException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories(); ToolScope scope = new TestToolScope())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-bundled-rules-"));
			Path project = cleanup.add(Files.createTempDirectory("cat-bundled-rules-project-"));
			BundledRules.copy(plugin.resolve("rules"));
			RuleArtifactRouter.route(plugin, scope.yaml());
			ProjectRuleLoader loader = new ProjectRuleLoader(scope.yaml());

			for (String claude : List.of(loader.loadSessionForMainAgent(plugin, null, project, "claude").rules(),
				loader.loadForSubagent(plugin, project, "claude", "cat:reviewer")))
			{
				requireThat(oneLine(claude), "claude").contains("# Auto-Memory Writes").
					contains("When you save, update or delete a memory file or the memory index, use the Write or Edit " +
						"tool").
					contains("never shell redirection, `tee`, `sed -i` or any other shell command").
					contains("shell sandbox treats the memory folder as read-only").
					contains("If a memory write fails, report the failure instead of working around the sandbox");
			}
			requireThat(loader.loadForMainAgent(plugin, project, "codex"), "codex").doesNotContain("# Auto-Memory Writes");
		}
	}

	/**
	 * Verifies Claude agents receive, at startup in a session's rules and in a subagent's, the guidance to name the
	 * path of a recursive delete literally or through a variable guarded with {@code :?}, because Claude Code's
	 * permission check stops to ask the user about a path that a variable may leave empty, and that the temporary
	 * directory rule's removal command takes that path as its own text, while Codex agents, whose approval does not
	 * apply that check, do not receive it.
	 *
	 * @throws IOException if the bundled rules cannot be copied, routed, or loaded
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	@Test
	public void claudeAgentsGetRecursiveDeleteGuidance() throws IOException, URISyntaxException
	{
		// Requirement: R-I146
		try (TemporaryDirectories cleanup = new TemporaryDirectories(); ToolScope scope = new TestToolScope())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-bundled-rules-"));
			Path project = cleanup.add(Files.createTempDirectory("cat-bundled-rules-project-"));
			BundledRules.copy(plugin.resolve("rules"));
			RuleArtifactRouter.route(plugin, scope.yaml());
			ProjectRuleLoader loader = new ProjectRuleLoader(scope.yaml());

			for (String claude : List.of(loader.loadSessionForMainAgent(plugin, null, project, "claude").rules(),
				loader.loadForSubagent(plugin, project, "claude", "cat:reviewer")))
			{
				requireThat(oneLine(claude), "claude").contains("# Recursive Delete Paths").
					contains("Dangerous rm operation on possibly-empty variable path").
					contains("write its path literally, or write each variable in it as `\"${NAME:?}\"`").
					contains("rm -rf -- \"${S:?}\"/\"${c:?}\"-clone").
					contains("rm -rf -- \"${DIR:?}\"/*").
					contains("run the command first and write the path it printed literally");
			}
			requireThat(oneLine(loader.loadForMainAgent(plugin, project, "claude")), "temporaryDirectory").
				contains("Remove it with `rm -rf -- <directory>`, writing the directory's path itself in place of " +
					"`<directory>`, not a shell variable that holds it, once nothing needs it");
			requireThat(loader.loadForMainAgent(plugin, project, "codex"), "codex").
				doesNotContain("# Recursive Delete Paths");
		}
	}

	/**
	 * Verifies a session receives the bundled Java and Bash routes only through instructions to load their routing
	 * files when it reads or edits a matching file, so a session that never touches such a file does not carry them,
	 * while the route for choosing a Java API, which arises while designing before any Java file exists, stays
	 * reachable from the always-loaded routing through the interface-design area index. The main agent of either harness
	 * receives that routing.
	 * <p>
	 * The case copies the bundled rule tree, routes it and parses the routing YAML, which takes about 0.3 s alone
	 * and over a second during a parallel build.
	 *
	 * @throws IOException if the bundled rules cannot be copied, routed, or loaded
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	@Test
	public void languageRoutesLoadWithMatchingFiles() throws IOException, URISyntaxException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories(); ToolScope scope = new TestToolScope())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-bundled-rules-"));
			Path project = cleanup.add(Files.createTempDirectory("cat-bundled-rules-project-"));
			BundledRules.copy(plugin.resolve("rules"));
			RuleArtifactRouter.route(plugin, scope.yaml());
			Path include = plugin.toAbsolutePath().normalize().resolve("rules/include/common");
			Path interfaces = include.resolve("rule-routing/interfaces.md");

			ProjectRuleLoader loader = new ProjectRuleLoader(scope.yaml());
			String context = loader.loadForMainAgent(plugin, project, "claude");
			String codexContext = loader.loadForMainAgent(plugin, project, "codex");

			requireThat(codexContext, "codexContext").contains("# CAT Rule Routing").
				contains("include/common/rule-routing/interfaces.md`");
			requireThat(context, "context").contains("# CAT Rule Routing").
				contains("Load `" + include.resolve("java.md") + "` only when you read or edit a file").
				contains("Load `" + include.resolve("bash.md") + "` only when you read or edit a file").
				contains("include/common/rule-routing/interfaces.md`").
				doesNotContain("when selecting a platform or available project API").
				doesNotContain("When selecting a Java platform or available project API, lazy load").
				doesNotContain("When handling Java exceptions").doesNotContain("Before writing or editing Javadoc").
				doesNotContain("PipedInputStream").doesNotContain("When writing or reviewing Java control flow").
				doesNotContain("When defining Java POSIX permission values").
				doesNotContain("When documenting Bash functions");
			requireThat(Files.readString(interfaces), "interfaceIndex").
				contains("When selecting a Java platform or available project API, lazy load " +
					"`${CAT_PLUGIN_ROOT}/rules/include/java/standard-apis.md`.");
			requireThat(plugin.resolve("rules/include/java/standard-apis.md"), "standardApis").isRegularFile();
		}
	}

	/**
	 * Verifies an agent that is about to choose an agent for a delegated task reaches the agent-type rule in two ways,
	 * from the delegation rule and, before it launches a CAT agent, from the workflow index. Also verifies that the
	 * agent-type rule has the parent choose the agent family by the task's responsibility, send research of the web or
	 * a local codebase and a read-only fact check to a research agent and a runbook operator or a gate or test-suite run
	 * to an executor agent, launch every CAT agent without a model or effort setting and leave other agents to their own
	 * rules, choose the family and tier again before each launch, record in a note, plan or handoff what a task's
	 * contract leaves open and not a family or tier, and route each agent type to its own tier rule, and that the
	 * delegation rule no longer holds the agent families or the tiers that the agent-type rule and the tier rules now
	 * hold.
	 *
	 * @throws IOException        if the bundled rules cannot be copied, routed, or read
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	@Test
	public void agentTypeRuleRoutesToTierRules() throws IOException, URISyntaxException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories(); ToolScope scope = new TestToolScope())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-bundled-rules-"));
			BundledRules.copy(plugin.resolve("rules"));
			RuleArtifactRouter.route(plugin, scope.yaml());
			Path include = plugin.resolve("rules/include/common");
			String agentTypesPath = "`${CAT_PLUGIN_ROOT}/rules/include/common/delegation/agent-types.md`";

			String delegation = oneLine(Files.readString(include.resolve("delegation.md")));
			requireThat(delegation, "delegation").
				contains("Before choosing the agent for a delegated task, including a relaunch that replaces a stopped " +
					"agent, and before continuing an agent's work or sending it follow-up work, lazy load " +
					agentTypesPath + ".").
				doesNotContain("CAT ships these agent families").
				doesNotContain("- `research-*`: researches").
				doesNotContain("Launch each CAT agent with no model or effort setting of your own").
				doesNotContain("Before delegating research that needs a repository's source").
				doesNotContain("Choose the tier of each CAT agent other than").
				doesNotContain("Move a whole self-contained task to a lower tier").
				doesNotContain("Send a reviewer's re-review of a fix to the same reviewer").
				doesNotContain("re-brief the task one tier up").
				doesNotContain("one tier below").
				doesNotContain("executor-agents.md").
				doesNotContain(FORMER_PREFIX + "executor").doesNotContain(FORMER_PREFIX + "builder").
				doesNotContain(FORMER_PREFIX + "review");
			requireThat(oneLine(Files.readString(include.resolve("rule-routing/workflows.md"))), "workflowIndex").
				contains("Before launching a CAT agent, including a relaunch that replaces a stopped agent, and before " +
					"continuing an agent's work or sending it follow-up work, lazy load " + agentTypesPath + ".");

			Path agentTypesRule = include.resolve("delegation/agent-types.md");
			requireThat(agentTypesRule, "agentTypesRule").isRegularFile();
			String agentTypesText = Files.readString(agentTypesRule);
			requireThat(agentTypesText, "agentTypesText").
				startsWith("# Delegation: Choosing an Agent Type\n\n## Design Goals\n");
			String agentTypes = oneLine(agentTypesText);
			requireThat(agentTypes, "agentTypes").
				contains("Launch each CAT agent with no model or effort setting of your own, so that the model and " +
					"reasoning effort its definition sets apply").
				contains("This governs CAT's agents only; the harness's catch-all agent and any other agent are " +
					"launched under the rules that normally govern them.").
				contains("use the harness's catch-all agent only when no CAT agent has the tools the task needs, " +
					"naming the missing tool when you do").
				contains("Choose a CAT agent by the task's responsibility, not by which tools the agent has.").
				contains("Choose the agent family and its tier again before each launch of a CAT agent, including a " +
					"launch whose agent a note, plan or handoff already names. When you write a note, plan or " +
					"handoff for a task that you will delegate, record what its contract leaves open, not a family or " +
					"tier.").
				contains("- `executor-*`:").contains("- `planner-*`:").
				contains("- `planner-*`: drafts design or plan text, including decisions, requirements, work items, " +
					"gates and recorded rulings. - `requirements-*`: checks a plan or a change against the request, " +
					"design or plan that it implements.").doesNotContain("`" + "feasi" + "bility-*`").
				doesNotContain("`performance-*`, `requirements-*`").
				contains("- `research-*`: researches the web or a local codebase.").
				contains("Send research of the web or a local codebase, including a read-only fact check, to the CAT " +
					"agents whose names start with `research`.").
				contains("Have an `executor-*` agent follow a runbook as its operator, or run a gate or a test suite " +
					"and report its results, because such a task needs a shell.").
				doesNotContain("online").
				doesNotContain(FORMER_PREFIX + "executor").doesNotContain(FORMER_PREFIX + "builder").
				doesNotContain(FORMER_PREFIX + "review");
			String prefix = "`${CAT_PLUGIN_ROOT}/rules/include/common/delegation/";
			List<String> routes = List.of(
				"When you choose, relaunch, replace or continue an `executor-*` agent, lazy load " + prefix +
					"executor-agents.md`.",
				"When you choose, relaunch, replace or continue a `requirements-*`, `architecture-*`, `business-*`, " +
					"`deployment-*`, `design-*`, `legal-*`, `performance-*`, `security-*`, `testing-*` or `ux-*` " +
					"agent, lazy load " + prefix + "reviewer-agents.md`.",
				"When you choose, relaunch, replace or continue a `planner-*` agent, lazy load " + prefix +
					"planner-agents.md`.",
				"When you choose, relaunch, replace or continue a `research-*` agent, lazy load " + prefix +
					"research-agents.md`.");
			// The tier rules that a route names differ by harness, so each harness's copy resolves the routes
			for (String harness : List.of("claude", "codex"))
			{
				Path harnessPlugin = cleanup.add(Files.createTempDirectory("cat-bundled-rules-"));
				BundledRules.copy(harnessPlugin.resolve("rules"), harness);
				RuleArtifactRouter.route(harnessPlugin, scope.yaml());
				String routed = oneLine(Files.readString(harnessPlugin.resolve(
					"rules/include/common/delegation/agent-types.md")));
				for (String route : routes)
					requireThat(routed, harness + ".agentTypes").contains(route);
			}
		}
	}

	/**
	 * Verifies that every launch of a CAT agent reaches the agent-type rule and that the rule has the parent split the
	 * task before the launch. The two triggers, in the delegation rule and in the workflow index, name a relaunch that
	 * replaces a stopped agent, continuing an agent's work and follow-up work, besides a first launch. The agent-type
	 * rule has the parent split the task into segments that a check accepts apart, choose each segment's family and
	 * tier from its own contract, launch each on its own agent, check a producing segment's output before a consuming
	 * segment starts, sequence or combine segments that edit the same files, launch one agent for a task that no check
	 * accepts in parts, and select no tier from the task's difficulty, size or importance, the tier of the agent that
	 * the launch replaces or continues, or a tier that a plan names. Also verifies that the executor questions point to
	 * that paragraph and do not repeat it.
	 *
	 * @throws IOException        if the bundled rules cannot be copied, routed, or read
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	@Test
	public void everyLaunchSplitsTheTaskFirst() throws IOException, URISyntaxException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories(); ToolScope scope = new TestToolScope())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-bundled-rules-"));
			BundledRules.copy(plugin.resolve("rules"));
			RuleArtifactRouter.route(plugin, scope.yaml());
			Path include = plugin.resolve("rules/include/common");
			String agentTypesPath = "`${CAT_PLUGIN_ROOT}/rules/include/common/delegation/agent-types.md`";

			requireThat(oneLine(Files.readString(include.resolve("delegation.md"))), "delegation").
				contains("Before choosing the agent for a delegated task, including a relaunch that replaces a " +
					"stopped agent, and before continuing an agent's work or sending it follow-up work, lazy load " +
					agentTypesPath + ".");
			requireThat(oneLine(Files.readString(include.resolve("rule-routing/workflows.md"))), "workflowIndex").
				contains("Before launching a CAT agent, including a relaunch that replaces a stopped agent, and " +
					"before continuing an agent's work or sending it follow-up work, lazy load " + agentTypesPath + ".");

			String agentTypes = oneLine(Files.readString(include.resolve("delegation/agent-types.md")));
			String splitting = "Before each launch of a CAT agent, split the task into segments, each of which a " +
				"test, a script, a gate or a checklist can accept apart from the others. Count a relaunch that " +
				"replaces a stopped agent, and follow-up work that continues an agent's task, as a launch. Choose the " +
				"family and the tier of each segment from that segment's own contract, and launch each segment on its " +
				"own agent. A task that you do not split takes the tier that its hardest segment needs. A segment " +
				"that needs the output of another segment starts after you have checked that output. When two " +
				"segments would edit the same files at the same time, do not run them at once: run them in sequence " +
				"or give both to one agent, and say which you chose. A task that no check accepts in parts, such as " +
				"one small fix at a known place, is one segment: launch one agent and give the reason in one " +
				"sentence.";
			String tierSentence = "A tier follows what a segment's contract states and which checks accept the " +
				"segment. The difficulty, size or importance of the task, the tier of an agent that this launch " +
				"replaces or continues, and a tier that a plan names select nothing; the tier rule of the chosen " +
				"family gives the tier.";
			requireThat(agentTypes, "agentTypes").
				contains("including a launch whose agent a note, plan or handoff already names. When you write a " +
					"note, plan or handoff for a task that you will delegate, record what its contract leaves open, " +
					"not a family or tier. " + splitting + " " + tierSentence + " Each family's tiers have their own " +
					"rule:");
			requireThat(agentTypes, "agentTypes").
				contains("- Split the task before each launch of a CAT agent, including a relaunch that replaces a " +
					"stopped agent, into segments that a check accepts apart,");

			String executor = oneLine(Files.readString(include.resolve("delegation/executor-tier-questions.md")));
			requireThat(executor, "executor").
				contains("Before you answer the tier questions below, split the task into segments as the " +
					"agent-type rule directs: a " +
					"segment is a separate contract when a check can accept its result without the other segments, " +
					"such as an engine that a comparison script checks, rules that unit tests check, text that a " +
					"checklist checks and a build or a leak scan.").
				contains("the segment that the questions send to `executor-xhigh` does not raise the tier of the " +
					"others.").
				doesNotContain("takes the tier that its hardest segment selects").
				doesNotContain("A segment that depends on another waits for it");

			String bridge = "Before you answer the tier questions below, split the task into segments as the " +
				"agent-type rule directs";
			String segmentWhole = "a segment that a check accepts separately counts as a whole self-contained task";
			for (String name : List.of("reviewer", "planner", "research"))
			{
				String text = oneLine(Files.readString(include.resolve("delegation/" + name + "-tier-questions.md")));
				requireThat(text, name).contains(bridge).contains("for each segment's brief alone").
					contains(segmentWhole);
			}
			requireThat(oneLine(Files.readString(include.resolve("delegation/reviewer-tier-questions.md"))),
				"reviewer").contains("by answering these questions about each segment's review brief, in order").
				doesNotContain("about the whole review");
		}
	}

	/**
	 * Supplies each harness whose tier rules to check, with the extension of its agent definitions.
	 *
	 * @return the harness's name and the extension
	 */
	@DataProvider
	public Object[][] harnessesWithAgentExtensions()
	{
		return new Object[][]{{"claude", ".md"}, {"codex", ".toml"}};
	}

	/**
	 * Verifies the agent-type rule routes each agent family that a harness ships to exactly one tier rule, that the
	 * harness's plugin holds each of those tier rules, and that each tier rule holds one tier table with a row for every
	 * tier that the harness ships for its families, whose model and reasoning effort are the ones that the families'
	 * agent definitions declare. Also verifies that each tier rule routes to the questions that choose a tier, which
	 * name every executor tier and send a choice that a user or a documented interface can observe to the parent or a
	 * planner first, have the parent choose the tier again for each task, and select no tier from a failed attempt, from
	 * another agent's tier or, for a reviewer, from the executor agent that wrote the change; that the tier rules name no
	 * other harness; that the reviewer, planner and research questions name no runbook operator or test-suite run, whose
	 * tasks the agent-type rule sends to an executor agent; and that no tier rule ties the tier of the requirements
	 * review of an executor agent's commits to that agent's tier.
	 *
	 * @param harness   the harness whose rules to check
	 * @param extension the extension of the harness's agent definitions
	 * @throws IOException        if the bundled rules or agent definitions cannot be read, copied or routed
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	@Test(dataProvider = "harnessesWithAgentExtensions")
	public void tierRulesShipInEachHarness(String harness, String extension) throws IOException, URISyntaxException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories(); ToolScope scope = new TestToolScope())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-bundled-rules-"));
			BundledRules.copy(plugin.resolve("rules"), harness);
			RuleArtifactRouter.route(plugin, scope.yaml());
			Path delegation = plugin.resolve("rules/include/common/delegation");
			requireThat(Files.exists(delegation.resolve(FORMER_PREFIX + "executor-agents.md")), "oldCompanionExists").
				isFalse();

			Map<String, List<String>> typeFamilies = routedFamilies(delegation.resolve("agent-types.md"));
			Map<String, SortedSet<String>> shipped = shippedTiers(harness, extension);
			List<String> routedFamilies = new ArrayList<>();
			typeFamilies.values().forEach(routedFamilies::addAll);
			requireThat(routedFamilies, harness + "RoutedFamilies").size().
				isEqualTo(new TreeSet<>(routedFamilies).size());
			requireThat(new TreeSet<>(routedFamilies), harness + "RoutedFamilies").
				isEqualTo(new TreeSet<>(shipped.keySet()));

			String otherHarness = "Claude";
			if (harness.equals("claude"))
				otherHarness = "Codex";
			Pattern tierRow = Pattern.compile("(?m)^\\| `([a-z]+)` \\|");
			for (Map.Entry<String, List<String>> type : typeFamilies.entrySet())
			{
				String name = type.getKey();
				Path tierRule = delegation.resolve(name);
				requireThat(tierRule, harness + "." + name).isRegularFile();
				String text = Files.readString(tierRule);
				requireThat(text, harness + "." + name).startsWith("# Delegation: ").contains("\n## Design Goals\n").
					doesNotContain(otherHarness);

				SortedSet<String> tiers = shipped.get(type.getValue().getFirst());
				for (String family : type.getValue())
					requireThat(shipped.get(family), harness + "." + family + ".tiers").isEqualTo(tiers);
				List<String> named = new ArrayList<>();
				Matcher matcher = tierRow.matcher(text);
				while (matcher.find())
					named.add(matcher.group(1));
				requireThat(named, harness + "." + name + ".tierTable").size().isEqualTo(tiers.size());
				requireThat(new TreeSet<>(named), harness + "." + name + ".tiersNamed").isEqualTo(tiers);

				String questionsName = name.replace("-agents.md", "-tier-questions.md");
				requireThat(oneLine(text), harness + "." + name).
					contains("lazy load `${CAT_PLUGIN_ROOT}/rules/include/common/delegation/" + questionsName + "`, then " +
						"use this table.");
				requireThat(delegation.resolve(questionsName), harness + "." + questionsName).isRegularFile();
				requireThat(Files.readString(delegation.resolve(questionsName)), harness + "." + questionsName).
					doesNotContain("Claude").doesNotContain("Codex");
				requireTableBindings(harness, extension, text, type.getValue(), tiers);
			}

			String executor = oneLine(Files.readString(delegation.resolve("executor-agents.md")) + "\n" +
				Files.readString(delegation.resolve("executor-tier-questions.md")));
			requireThat(Files.readString(delegation.resolve("executor-agents.md")), "executorRule").
				startsWith("# Delegation: Executor Agents\n");
			requireThat(executor, "executor").
				contains("launch each with no model or effort setting of your own, as the agent-type rule directs " +
					"for every CAT agent.").
				contains("A tier used for an earlier task, or recorded in your notes or a handoff, selects nothing: " +
					"choose again for every task").
				contains("Send the work to that agent when the answer is its tier and it can still receive a message, " +
					"because it still holds the work's context; otherwise stop that agent and launch the tier that the " +
					"questions give, as the delegation rule directs for follow-up work.").
				contains("An `executor-xhigh` agent still implements a decided work item.").
				contains("settle it yourself or have a planner draft it before you launch any executor agent.").
				doesNotContain("leave open a choice that a user or a documented interface can observe, and name").
				doesNotContain("When you cannot name the open choice").
				doesNotContain("open internal implementation choice that the contract names").
				doesNotContain("one tier up").
				doesNotContain("difficult algorithmic");
			for (String tier : shipped.get("executor"))
				requireThat(executor, "executor").contains("`executor-" + tier + "`");

			for (String type : List.of("reviewer", "planner", "research"))
			{
				String rule = oneLine(Files.readString(delegation.resolve(type + "-agents.md")) + "\n" +
					Files.readString(delegation.resolve(type + "-tier-questions.md")));
				requireThat(rule, harness + "." + type).
					doesNotContain("by the judgment that the whole task needs").
					doesNotContain("one tier below").
					doesNotContain("one tier up").
					doesNotContain("re-brief").
					doesNotContain("runbook").
					doesNotContain("a test suite").
					contains("Move a whole self-contained task to a lower tier and not a piece of one").
					contains("clarify the brief with its findings and").
					contains("and do not start over.");
			}
			String reviewer = oneLine(Files.readString(delegation.resolve("reviewer-agents.md")) + "\n" +
				Files.readString(delegation.resolve("reviewer-tier-questions.md")));
			requireThat(reviewer, harness + ".reviewer").
				contains("Send it to the same reviewer when the answer is that reviewer's tier and it can still " +
					"receive a message: resuming it reuses its context, and a fresh agent re-reads everything.").
				contains("from its review brief alone").
				contains("an exact patch that `executor-low` applied can get `security-high`").
				contains("a change that `executor-xhigh` wrote can get `requirements-medium`").
				doesNotContain("`requirements-high` for `executor-xhigh`").
				doesNotContain("`requirements-medium` for `executor-high`");
			requireThat(oneLine(Files.readString(delegation.resolve("research-tier-questions.md"))), harness + ".research").
				contains("in the lowest tier whose answer you can accept").
				contains("The questions apply alike to a question about the web and to a lookup in a local codebase.");
		}
	}

	/**
	 * Verifies that both harnesses choose a tier by the same questions: each harness ships the identical text of the
	 * questions of each agent family, the questions put in order the tests that select every tier, and no harness's tier
	 * rule restates a question.
	 *
	 * @throws IOException        if the bundled rules cannot be copied
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	@Test
	public void harnessesShareTierQuestions() throws IOException, URISyntaxException
	{
		// Requirement: R-I120
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Map<String, Path> delegations = new LinkedHashMap<>();
			for (String harness : List.of("claude", "codex"))
			{
				Path rules = cleanup.add(Files.createTempDirectory("cat-bundled-rules-")).resolve("rules");
				BundledRules.copy(rules, harness);
				delegations.put(harness, rules.resolve("include/common/delegation"));
			}
			for (Map.Entry<String, List<String>> family : sharedQuestions().entrySet())
			{
				String questionsName = family.getKey() + "-tier-questions.md";
				String claude = Files.readString(delegations.get("claude").resolve(questionsName));
				String codex = Files.readString(delegations.get("codex").resolve(questionsName));
				requireThat(codex, questionsName).isEqualTo(claude);
				String shared = oneLine(claude);
				int position = 0;
				for (String sentence : family.getValue())
				{
					String rest = shared.substring(position);
					requireThat(rest, questionsName).contains(sentence);
					position += rest.indexOf(sentence) + sentence.length();
				}
				for (String harness : delegations.keySet())
				{
					String rule = oneLine(Files.readString(delegations.get(harness).resolve(family.getKey() + "-agents.md")));
					for (String sentence : family.getValue())
						requireThat(rule, harness + "." + family.getKey() + ".restatesQuestion").doesNotContain(sentence);
				}
			}
		}
	}

	/**
	 * Returns the sentences of each agent family's tier questions, in the order that they appear: the question that
	 * selects each tier, which both harnesses share.
	 *
	 * @return the sentences of each family's question file, by the family's name
	 */
	private static Map<String, List<String>> sharedQuestions()
	{
		Map<String, List<String>> questions = new LinkedHashMap<>();
		questions.put("executor", List.of(
			"1. Does the contract give every edit as exact text at an exact place, or every command to run as written? " +
				"Yes selects `executor-low`.",
			"2. Does the contract give the content of every change, so that the agent writes no new function, type or " +
				"test body? Yes selects `executor-medium`.",
			"3. Does the contract name, for every behavior that it states, a check that fails when that behavior is " +
				"wrong: a test that it lists or tells the agent to write with the cases named, a build or another gate, or " +
				"a comparison of the diff with text or a pattern that it gives? Before you answer no, add to the contract " +
				"every such check that you can name. Yes selects `executor-high`.",
			"4. Otherwise, `executor-xhigh` is selected:",
			"A security-sensitive or important subject does not select this tier when every behavior that the contract " +
				"states has a named check.",
			"A failed attempt alone selects no other tier: clarify the contract and answer the questions again."));
		questions.put("reviewer", List.of(
			"1. Does the brief list every criterion that the reviewer checks, such as each requirement, decision or rule " +
				"that the change must satisfy, and is each one decided by finding, or failing to find, text that the brief " +
				"names in files that it names? Yes selects the low tier.",
			"2. Does the brief list every criterion that the reviewer checks? Yes selects the medium tier.",
			"3. Otherwise, the high tier is selected:",
			"A requirements review of an `executor-*` agent's commits has three standing criteria that the brief lists: " +
				"that each requirement, decision or design section that its reading list cites is implemented, that the " +
				"tests check what each one requires, and that no behavior changes that none of them asks for. Such a " +
				"brief lists every criterion, but whether a change implements a requirement is not decided by finding " +
				"named text, so the review reaches the medium tier, unless the brief adds an open question.",
			"The tier of the review is independent of the tier of the executor agent that wrote the change."));
		questions.put("planner", List.of(
			"1. Does the brief state every decision that the text depends on, and give the words to record,",
			"2. Does the brief state every decision that the text depends on, so that the planner writes",
			"3. Otherwise, the high tier is selected:"));
		questions.put("research", List.of(
			"1. Does the brief ask only for what a page or a file that it names states,",
			"2. Does the brief ask only for facts, but over files or pages that it does not list,",
			"3. Otherwise, the high tier is selected:"));
		return questions;
	}

	/**
	 * Requires that the tier table of a tier rule gives, for each tier, the model and reasoning effort that every family
	 * of the rule binds for it, and a path and an example.
	 *
	 * @param harness   the harness whose rules are checked
	 * @param extension the extension of the harness's agent definitions
	 * @param rule      the tier rule's text
	 * @param families  the agent families that the rule covers
	 * @param tiers     the tiers that the families ship
	 * @throws IOException if an agent definition cannot be read
	 */
	private static void requireTableBindings(String harness, String extension, String rule, List<String> families,
		SortedSet<String> tiers) throws IOException
	{
		ClassLoader loader = BundledRuleAudienceTest.class.getClassLoader();
		Pattern model = Pattern.compile("(?m)^model\\s*[:=]\\s*\"?([^\"\\s]+)\"?\\s*$");
		Pattern effort = Pattern.compile(
			"(?m)^(?:effort|model_reasoning_effort)\\s*[:=]\\s*\"?([^\"\\s]+)\"?\\s*$");
		for (String tier : tiers)
		{
			Pattern row = Pattern.compile("(?m)^\\| `" + tier + "` \\| ([^|]+) \\| `([^`]+)` \\| `([^`]+)` \\| " +
				"([^|]+) \\|$");
			Matcher matcher = row.matcher(rule);
			requireThat(matcher.find(), harness + "." + tier + ".hasRow").isTrue();
			requireThat(matcher.group(1), harness + "." + tier + ".path").isNotBlank();
			requireThat(matcher.group(4), harness + "." + tier + ".example").isNotBlank();
			for (String family : families)
			{
				String definition = "agents/" + family + "-" + tier + extension;
				try (InputStream in = loader.getResourceAsStream(definition))
				{
					requireThat(in, definition).isNotNull();
					String content = new String(in.readAllBytes(), StandardCharsets.UTF_8);
					Matcher bound = model.matcher(content);
					requireThat(bound.find(), definition + ".hasModel").isTrue();
					requireThat(matcher.group(2), harness + "." + tier + ".model").isEqualTo(bound.group(1));
					bound = effort.matcher(content);
					requireThat(bound.find(), definition + ".hasEffort").isTrue();
					requireThat(matcher.group(3), harness + "." + tier + ".effort").isEqualTo(bound.group(1));
				}
			}
		}
	}

	/**
	 * Verifies that each harness ships the optimizer's role agents, and that the agent-type rule routes none of them:
	 * the tier rules stay the executor, reviewer, planner and research rules, and the families that the harness ships
	 * for them stay the families that those rules route, because the optimizer chooses a role agent itself.
	 *
	 * @param harness   the harness whose rules to check
	 * @param extension the extension of the harness's agent definitions
	 * @throws IOException        if the bundled rules or agent definitions cannot be read, copied or routed
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	@Test(dataProvider = "harnessesWithAgentExtensions")
	public void roleAgentsAreNotTierQuestionFamilies(String harness, String extension)
		throws IOException, URISyntaxException
	{
		// Requirement: R-E27
		try (TemporaryDirectories cleanup = new TemporaryDirectories(); ToolScope scope = new TestToolScope())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-bundled-rules-"));
			BundledRules.copy(plugin.resolve("rules"), harness);
			RuleArtifactRouter.route(plugin, scope.yaml());
			Path delegation = plugin.resolve("rules/include/common/delegation");
			Map<String, List<String>> typeFamilies = routedFamilies(delegation.resolve("agent-types.md"));
			requireThat(new TreeSet<>(typeFamilies.keySet()), harness + "TierRules").isEqualTo(new TreeSet<>(List.of(
				"executor-agents.md", "reviewer-agents.md", "planner-agents.md", "research-agents.md")));
			List<String> routed = new ArrayList<>();
			typeFamilies.values().forEach(routed::addAll);
			for (String family : List.of("assertion-linter", "trial-failure-classifier", "prompt-approach-ranker",
				"contract-author", "prompt-author"))
			{
				requireThat(routed, harness + "RoutedFamilies").doesNotContain(family);
			}
			requireThat(new TreeSet<>(routed), harness + "RoutedFamilies").
				isEqualTo(new TreeSet<>(shippedTiers(harness, extension).keySet()));
			for (String role : List.of("assertion-linter-low", "assertion-linter-medium", "assertion-linter-high",
				"trial-failure-classifier-low", "trial-failure-classifier-medium", "trial-failure-classifier-high",
				"prompt-approach-ranker", "contract-author", "prompt-author"))
			{
				requireThat(BundledRuleAudienceTest.class.getClassLoader().getResource("agents/" + role + extension),
					harness + "." + role).isNotNull();
			}
		}
	}

	/**
	 * Returns the agent families that the agent-type rule routes to each tier rule.
	 *
	 * @param agentTypes the agent-type rule
	 * @return the families of each tier rule, by the tier rule's file name, in the order of the routes
	 * @throws IOException if the rule cannot be read
	 */
	private static Map<String, List<String>> routedFamilies(Path agentTypes) throws IOException
	{
		Pattern route = Pattern.compile("When you choose, relaunch, replace or continue an? (.+?) agent, lazy load " +
			"`\\$\\{CAT_PLUGIN_ROOT}/rules/include/common/delegation/([a-z]+-agents\\.md)`\\.");
		Pattern family = Pattern.compile("`([a-z]+)-\\*`");
		Map<String, List<String>> typeFamilies = new LinkedHashMap<>();
		Matcher routes = route.matcher(oneLine(Files.readString(agentTypes)));
		while (routes.find())
		{
			List<String> families = new ArrayList<>();
			Matcher matcher = family.matcher(routes.group(1));
			while (matcher.find())
				families.add(matcher.group(1));
			requireThat(families, routes.group(2) + "Families").isNotEmpty();
			requireThat(typeFamilies.put(routes.group(2), families), routes.group(2) + "EarlierRoute").isNull();
		}
		requireThat(typeFamilies, "tierRules").isNotEmpty();
		return typeFamilies;
	}

	/**
	 * Returns the tiers that a harness ships for each agent family that a delegation rule routes, as its agent
	 * definitions declare them. The optimizer's agents, the assertion evaluator agents and the role agents, are left out.
	 *
	 * @param harness   the harness
	 * @param extension the extension of the harness's agent definitions
	 * @return the tiers of each family, by the family's name
	 * @throws IOException        if the class path cannot be read
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	private static Map<String, SortedSet<String>> shippedTiers(String harness, String extension)
		throws IOException, URISyntaxException
	{
		Pattern definition = Pattern.compile("(.+)-(low|medium|high|xhigh)" + Pattern.quote(extension));
		Map<String, SortedSet<String>> tiers = new LinkedHashMap<>();
		for (URL url : Collections.list(BundledRuleAudienceTest.class.getClassLoader().getResources("agents")))
		{
			if (!url.toString().matches(".*" + Pattern.quote(harness) + "[-/]plugin.*"))
				continue;
			URI root = url.toURI();
			if (!root.getScheme().equals("jar"))
			{
				collectTiers(Path.of(root), definition, tiers);
				continue;
			}
			String location = root.getSchemeSpecificPart();
			try (FileSystem contents = FileSystems.newFileSystem(Path.of(new URI(location.substring(0,
				location.indexOf("!/"))))))
			{
				collectTiers(contents.getPath("/agents"), definition, tiers);
			}
		}
		// The assertion evaluator agents and the role agents are the optimizer's, which chooses among them itself: no
		// delegation rule routes them, and no parent's questions choose among them
		tiers.remove("assertion-evaluator");
		tiers.remove("assertion-linter");
		tiers.remove("trial-failure-classifier");
		requireThat(tiers, harness + "ShippedAgents").isNotEmpty();
		return tiers;
	}

	/**
	 * Adds the family and tier of each agent definition in a folder.
	 *
	 * @param agents     the folder that holds the agent definitions
	 * @param definition matches a definition's file name, capturing the family and the tier
	 * @param tiers      receives the tiers of each family, by the family's name
	 * @throws IOException if the folder cannot be read
	 */
	private static void collectTiers(Path agents, Pattern definition, Map<String, SortedSet<String>> tiers)
		throws IOException
	{
		try (Stream<Path> files = Files.list(agents))
		{
			for (Path file : files.toList())
			{
				Matcher matcher = definition.matcher(file.getFileName().toString());
				if (matcher.matches())
					tiers.computeIfAbsent(matcher.group(1), family -> new TreeSet<>()).add(matcher.group(2));
			}
		}
	}

	/**
	 * Verifies research that needs a repository's source is delegated with a local clone: each harness's research tier
	 * rule, which the agent-type rule routes to when the parent chooses a research agent, has the parent shallow-clone
	 * each named repository into the session's temporary folder, or name the project's directory for a question about
	 * the project's own code, name its path in the brief, and, when its report lists more repositories, resume the
	 * same agent when the tier questions, answered again for the follow-up, select its tier; the shared research
	 * instructions have the agent search the clone or the project's directory and list the repositories it still
	 * needs; and the research agents of both harnesses stay without a shell, because they read untrusted content.
	 *
	 * @throws IOException if the bundled rules or agent definitions cannot be read, copied or routed
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	@Test
	public void researchRepositoryGuidanceIsReachable() throws IOException, URISyntaxException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories(); ToolScope scope = new TestToolScope())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-bundled-rules-"));
			BundledRules.copy(plugin.resolve("rules"));
			RuleArtifactRouter.route(plugin, scope.yaml());
			Path include = plugin.resolve("rules/include/common");

			requireThat(oneLine(Files.readString(include.resolve("rule-routing/workflows.md"))), "workflowIndex").
				contains("`${CAT_PLUGIN_ROOT}/rules/include/common/delegation.md`");
			for (String harness : List.of("claude", "codex"))
			{
				Path harnessPlugin = cleanup.add(Files.createTempDirectory("cat-bundled-rules-"));
				BundledRules.copy(harnessPlugin.resolve("rules"), harness);
				RuleArtifactRouter.route(harnessPlugin, scope.yaml());
				Path delegation = harnessPlugin.resolve("rules/include/common/delegation");
				requireThat(oneLine(Files.readString(delegation.resolve("agent-types.md"))), harness + ".agentTypes").
					contains("When you choose, relaunch, replace or continue a `research-*` agent, lazy load " +
						"`${CAT_PLUGIN_ROOT}/rules/include/common/delegation/research-agents.md`.");
				Path researchRule = delegation.resolve("research-agents.md");
				requireThat(oneLine(Files.readString(researchRule)), harness + ".research").
					contains("Research agents read untrusted content and must not run commands").
					contains("A question about the project's own code needs no clone: name the project's directory " +
						"in the brief.").
					contains("Before delegating research that needs a repository's source, shallow-clone each " +
						"repository that the question names").
					contains("`git clone --depth 1 --filter=blob:none --branch <tag>`").
					contains("into the session's temporary folder and name the clone's path in the brief").
					contains("resume the same agent with a message when the answer is its tier, and stop that agent and " +
						"launch an agent of the tier that the questions give when it is not, as the delegation " +
						"rule directs for follow-up work").
					contains("Never build or run code from a clone");
			}

			ClassLoader loader = BundledRuleAudienceTest.class.getClassLoader();
			try (InputStream in = loader.getResourceAsStream("agents/common/research.md"))
			{
				requireThat(in, "research.md").isNotNull();
				requireThat(oneLine(new String(in.readAllBytes(), StandardCharsets.UTF_8)), "research").
					contains("When the parent names a local clone of a repository, or the project's own directory " +
						"for a question about the project's code, answer source questions by searching and reading it").
					contains("citing file paths with line numbers and the commit that it is at").
					contains("end the report with a list of each repository that you need, the tag or commit, " +
						"and why").
					contains("Never run or build anything from a clone or the project's directory");
			}
			Pattern tools = Pattern.compile("(?m)^tools:\\s*(.*)$");
			for (String tier : List.of("low", "medium", "high"))
			{
				try (InputStream in = loader.getResourceAsStream("agents/research-" + tier + ".md"))
				{
					requireThat(in, "research-" + tier).isNotNull();
					Matcher matcher = tools.matcher(new String(in.readAllBytes(), StandardCharsets.UTF_8));
					requireThat(matcher.find(), "research-" + tier + "HasTools").isTrue();
					requireThat(matcher.group(1), "research-" + tier + "Tools").
						isEqualTo("Read, Grep, Glob, WebSearch, WebFetch");
				}
			}
		}
	}

	/**
	 * Verifies an agent that is about to delegate work can reach the packaged guidance on concurrent work in one working
	 * tree: the workflow area index routes delegation to the delegation rule, whose guidance has the agent give each
	 * concurrent piece of work that builds, tests or edits files its own isolated worktree or run the pieces one after
	 * another, and not treat a failure caused by another agent's concurrent build or edits as a defect of the change.
	 *
	 * @throws IOException        if the bundled rules cannot be copied, routed, or read
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	@Test
	public void concurrentDelegatesGetOwnWorkingTrees() throws IOException, URISyntaxException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories(); ToolScope scope = new TestToolScope())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-bundled-rules-"));
			BundledRules.copy(plugin.resolve("rules"));
			RuleArtifactRouter.route(plugin, scope.yaml());
			Path include = plugin.resolve("rules/include/common");

			requireThat(oneLine(Files.readString(include.resolve("rule-routing/workflows.md"))), "workflowIndex").
				contains("Before delegating work to a subagent, or when designing, updating, or executing a " +
					"prompt-driven workflow that delegates work, lazy load " +
					"`${CAT_PLUGIN_ROOT}/rules/include/common/delegation.md`.");

			String rule = oneLine(Files.readString(include.resolve("delegation.md")));
			requireThat(rule, "delegation").
				contains("a delegate that only builds or tests counts as write-capable here").
				contains("When you delegate two or more pieces of work that will build, test, or edit files in the " +
					"same working tree at the same time, give each its own isolated worktree and bring each one's " +
					"commits back through that integration; otherwise run them one after another.").
				contains("A failure that comes from another agent's concurrent build or edits in the same working " +
					"tree").
				contains("is not a defect of the change under test");
		}
	}

	/**
	 * Verifies an agent that reuses code that estimates something it cannot know exactly reaches the packaged guidance
	 * on the direction in which that code errs: the design-quality and prefer-reuse rules route to it, and it says that
	 * the contract states the direction, that a reuser confirms the direction matches, that differing directions need
	 * the caller's own reading or a direction parameter, and that an undecidable check reports its cause.
	 *
	 * @throws IOException        if the bundled rules cannot be copied, routed, or read
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	@Test
	public void estimateDirectionGuidanceIsReachable() throws IOException, URISyntaxException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-bundled-rules-"));
			BundledRules.copy(plugin.resolve("rules"));
			Path include = plugin.resolve("rules/include/common");

			String contract = oneLine(Files.readString(include.resolve("contract-design.md")));
			requireThat(contract, "contractDesign").
				contains("its contract states which way it errs").
				contains("Code that grants or limits access errs toward less access").
				contains("code that detects or warns errs toward reporting").
				contains("confirm that its direction matches the new caller's").
				contains("give the caller its own reading or a parameter that picks the direction").
				contains("reports that it could not check, naming the cause");
			requireThat(oneLine(Files.readString(include.resolve("prefer-reuse.md"))), "preferReuse").
				contains("When reusing code that estimates something it cannot know exactly, " +
					"lazy load `./contract-design.md` to check which way it errs.");
			requireThat(oneLine(Files.readString(include.resolve("design-quality.md"))), "designQuality").
				contains("When reusing code that estimates something it cannot know exactly, " +
					"lazy load `./contract-design.md` to check which way it errs.");
		}
	}

	/**
	 * Verifies an agent that splits work into shards or parallel parts reaches the packaged coverage requirement from
	 * every place that tells it to split: the CI shard guidance of the performance-change rule, the concurrent-units
	 * guidance of the monotonic-progress rule, the subtask guidance of the delegation rule, and the workflow area index
	 * and the rule routing that every agent receives at startup. The requirement lives in one rule, which has the
	 * splitter add a check after the shards finish that compares an independent enumeration of the work with what the
	 * shards report and fails, naming the items, for one that no shard executed, that several executed, or that failed,
	 * and which counts an empty or unreadable shard report as failed, not as zero items.
	 *
	 * @throws IOException        if the bundled rules cannot be copied, routed, or read
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	@Test
	public void shardCoverageGuidanceIsReachable() throws IOException, URISyntaxException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories(); ToolScope scope = new TestToolScope())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-bundled-rules-"));
			Path project = cleanup.add(Files.createTempDirectory("cat-bundled-rules-project-"));
			BundledRules.copy(plugin.resolve("rules"));
			RuleArtifactRouter.route(plugin, scope.yaml());
			Path include = plugin.resolve("rules/include/common");

			String rule = oneLine(Files.readString(include.resolve("shard-coverage.md")));
			requireThat(rule, "shardCoverage").
				startsWith("# Shard Coverage ").
				contains("add a coverage check that runs after every shard has finished").
				contains("compares the full list of work items with what the shards report").
				contains("fails, naming the items,").
				contains("was executed by no shard").
				contains("was executed by more than one shard").
				contains("failed, including a shard that crashed or timed out without reporting its items").
				contains("independent enumeration of the work").
				contains("not from the shards' own counts").
				contains("An empty or unreadable shard report counts as failed, never as zero items.");

			String lazyLoad = "lazy load `${CAT_PLUGIN_ROOT}/rules/include/common/shard-coverage.md`";
			requireThat(oneLine(Files.readString(include.resolve("performance-changes.md"))), "performanceChanges").
				contains(lazyLoad);
			requireThat(oneLine(Files.readString(include.resolve("monotonic-progress.md"))), "monotonicProgress").
				contains(lazyLoad);
			requireThat(oneLine(Files.readString(include.resolve("delegation.md"))), "delegation").
				contains(lazyLoad);
			String workflowIndex = oneLine(Files.readString(include.resolve("rule-routing/workflows.md")));
			requireThat(workflowIndex, "workflowIndex").contains(lazyLoad).
				contains("When splitting work into shards or parallel parts").
				doesNotContain("compares the full list of work items");

			ProjectRuleLoader loader = new ProjectRuleLoader(scope.yaml());
			for (String harness : List.of("claude", "codex"))
			{
				requireThat(oneLine(loader.loadForMainAgent(plugin, project, harness)), harness + "Main").
					contains("running work units in parallel or in sequence").
					contains("include/common/rule-routing/workflows.md`");
				requireThat(oneLine(loader.loadForSubagent(plugin, project, harness, "cat:reviewer")),
					harness + "Subagent").
					contains("running work units in parallel or in sequence").
					contains("include/common/rule-routing/workflows.md`");
			}
		}
	}

	/**
	 * Verifies the packaged guidance for cheaper ways to verify and to diagnose is present in the rule that owns each
	 * topic and reachable from the routing that precedes the work: the expensive-run rule has the agent test run-output
	 * consumers locally on downloaded artifacts, run a changed CI definition's static checks locally, and give a
	 * workflow's own planning and reporting logic a mode without the expensive steps; the flaky-test rule has the agent
	 * rerun the smallest scope and read the job's own retry attempts before calling a failure a flake; and the request
	 * execution rule has the agent switch to a cheaper or faster way that it recommends in the same turn.
	 *
	 * @throws IOException        if the bundled rules cannot be copied, routed, or read
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	@Test
	public void cheaperWorkGuidanceIsReachable() throws IOException, URISyntaxException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories(); ToolScope scope = new TestToolScope())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-bundled-rules-"));
			BundledRules.copy(plugin.resolve("rules"));
			RuleArtifactRouter.route(plugin, scope.yaml());
			Path include = plugin.resolve("rules/include/common");

			requireThat(oneLine(Files.readString(include.resolve("expensive-verification-runs.md"))), "expensiveRuns").
				contains("only consumes the outputs that earlier runs produced").
				contains("on artifacts downloaded from a recent run").
				contains("needs the runner's environment").
				contains("run locally every static check that the definition has").
				contains("`actionlint`").
				contains("`shellcheck`").
				contains("give it a mode that runs that logic without the expensive steps that it coordinates");
			requireThat(oneLine(Files.readString(include.resolve("flaky-tests.md"))), "flakyTests").
				contains("rerun the smallest scope that can show it").
				contains("only the named tests through a stress or repeat input").
				contains("read the job's log for the retry attempts that it already makes").
				contains("failed every attempt reproduces under that job's conditions");
			requireThat(oneLine(Files.readString(plugin.resolve("rules/common/request-execution.md"))),
				"requestExecution").
				contains("recommend a cheaper or faster way to do the work in progress").
				contains("switch to it in the same turn");

			String testingIndex = oneLine(Files.readString(include.resolve("rule-routing/tests.md")));
			requireThat(testingIndex, "testingIndex").
				contains("`${CAT_PLUGIN_ROOT}/rules/include/common/flaky-tests.md`");
			requireThat(oneLine(Files.readString(plugin.resolve("rules/common/rule-routing.md"))), "routing").
				contains("`${CAT_PLUGIN_ROOT}/rules/include/common/expensive-verification-runs.md`");
		}
	}

	/**
	 * Verifies an agent that decides whether a failure comes from its change or was already there, such as a regression
	 * in a fork of an upstream project, can reach the packaged guidance: the testing and build area index routes to the
	 * flaky-test rule, and that rule has the agent compare the failing run with a reference that differs only in the
	 * suspected change, prefer a reference that someone else ran in their own environment, such as the upstream
	 * project's CI logs for a fork, because it excludes the agent's environment as the cause, and otherwise run the
	 * reference and the changed version in its own environment, which isolates the change but does not exclude the
	 * environment.
	 *
	 * @throws IOException        if the bundled rules cannot be copied, routed, or read
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	@Test
	public void changeCauseGuidanceIsReachable() throws IOException, URISyntaxException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories(); ToolScope scope = new TestToolScope())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-bundled-rules-"));
			BundledRules.copy(plugin.resolve("rules"));
			RuleArtifactRouter.route(plugin, scope.yaml());
			Path include = plugin.resolve("rules/include/common");

			requireThat(oneLine(Files.readString(include.resolve("rule-routing/tests.md"))), "testingIndex").
				contains("`${CAT_PLUGIN_ROOT}/rules/include/common/flaky-tests.md`");
			requireThat(oneLine(Files.readString(include.resolve("rule-routing/builds.md"))), "buildIndex").
				contains("`${CAT_PLUGIN_ROOT}/rules/include/common/flaky-tests.md`");
			requireThat(oneLine(Files.readString(include.resolve("flaky-tests.md"))), "flakyTests").
				contains("whether a failure comes from your change or was already there").
				contains("compare the failing run with a reference that differs from it only in the suspected change").
				contains("Prefer a reference that someone else already ran in their own environment").
				contains("excludes the possibility that your environment causes the failure").
				contains("For a fork, use the same test or job in the upstream project's own CI logs").
				contains("run the reference and the changed version in your environment").
				contains("does not exclude your environment as the cause").
				contains("If only the changed version fails, the change is the likely cause").
				contains("confirm it with repeated runs when the failure is intermittent").
				contains("If both fail, the change is not the cause").
				contains("If neither fails on rerun, the failure did not reproduce").
				contains("treat it as possibly flaky");
		}
	}

	/**
	 * Verifies an agent that is about to rerun a failed operation that is expensive to run in full, or to count a
	 * conclusion that compares separate runs, can reach the packaged rule for that decision: the failure area index
	 * routes to the diagnostic-run rule, and the rule routing that every agent of either harness receives at startup
	 * routes to the run-comparison rule, so a comparison that is neither test nor build evidence reaches it too. The
	 * testing and build area index does not repeat that route.
	 *
	 * @throws IOException        if the bundled rules cannot be copied, routed, or read
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	@Test
	public void expensiveRunRulesAreRouted() throws IOException, URISyntaxException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories(); ToolScope scope = new TestToolScope())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-bundled-rules-"));
			Path project = cleanup.add(Files.createTempDirectory("cat-bundled-rules-project-"));
			BundledRules.copy(plugin.resolve("rules"));
			RuleArtifactRouter.route(plugin, scope.yaml());
			Path include = plugin.resolve("rules/include/common");

			requireThat(Files.readString(include.resolve("rule-routing/failures.md")), "failureIndex").
				contains("`${CAT_PLUGIN_ROOT}/rules/include/common/diagnostic-runs.md`");
			requireThat(Files.readString(include.resolve("diagnostic-runs.md")), "diagnosticRuns").
				startsWith("# Diagnostic Runs\n");
			requireThat(Files.readString(include.resolve("run-comparisons.md")), "runComparisons").
				startsWith("# Run Comparisons\n");
			requireThat(Files.readString(include.resolve("rule-routing/builds.md")), "buildIndex").
				doesNotContain("run-comparisons.md");
			requireThat(Files.readString(include.resolve("rule-routing/tests.md")), "testIndex").
				doesNotContain("run-comparisons.md");
			ProjectRuleLoader loader = new ProjectRuleLoader(scope.yaml());
			for (String harness : List.of("claude", "codex"))
			{
				requireThat(loader.loadForMainAgent(plugin, project, harness), harness + "Main").
					contains("include/common/run-comparisons.md`");
				requireThat(loader.loadForSubagent(plugin, project, harness, "cat:reviewer"), harness + "Subagent").
					contains("include/common/run-comparisons.md`");
			}
		}
	}

	/**
	 * Verifies that every agent of either harness reaches the build-verification rule when it offers a CI run as
	 * evidence that the tests pass, and the external-workaround rule when it writes a patch to another project's code
	 * or updates what such a patch targets: the routing that agents receive at startup carries each trigger, and the
	 * area index that it names routes to the rule.
	 *
	 * @throws IOException        if the bundled rules cannot be copied, routed, or read
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	@Test
	public void ciEvidenceAndPatchRulesAreRouted() throws IOException, URISyntaxException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories(); ToolScope scope = new TestToolScope())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-bundled-rules-"));
			Path project = cleanup.add(Files.createTempDirectory("cat-bundled-rules-project-"));
			BundledRules.copy(plugin.resolve("rules"));
			RuleArtifactRouter.route(plugin, scope.yaml());
			Path include = plugin.resolve("rules/include/common");

			requireThat(oneLine(Files.readString(plugin.resolve("rules/common/rule-routing.md"))), "routing").
				contains("as evidence that a project's build or tests pass, lazy load " +
					"`${CAT_PLUGIN_ROOT}/rules/include/common/build-verification.md`");
			String patchClause = "writing a local patch or workaround to another project's code, or updating a " +
				"dependency or upstream base that such a patch targets";
			requireThat(oneLine(Files.readString(include.resolve("rule-routing/failures.md"))), "failureIndex").
				contains(patchClause).
				contains("`${CAT_PLUGIN_ROOT}/rules/include/common/external-workarounds.md`");
			requireThat(oneLine(Files.readString(include.resolve("rule-routing/code.md"))), "codeIndex").
				contains(patchClause).
				contains("`${CAT_PLUGIN_ROOT}/rules/include/common/external-workarounds.md`");
			ProjectRuleLoader loader = new ProjectRuleLoader(scope.yaml());
			for (String harness : List.of("claude", "codex"))
			{
				for (String rules : List.of(oneLine(loader.loadForMainAgent(plugin, project, harness)),
					oneLine(loader.loadForSubagent(plugin, project, harness, "cat:reviewer"))))
				{
					requireThat(rules, harness + "Rules").
						contains("selecting or reporting a command or a CI run as evidence that a project's build or " +
							"tests pass").
						contains("include/common/rule-routing/code.md`").
						contains("include/common/rule-routing/failures.md`");
				}
			}
		}
	}

	/**
	 * Verifies an agent that is about to dispatch an expensive or shared-capacity verification run, or to act on a
	 * failure that a run of changed code shows, can reach the packaged rules for those decisions: the testing and build
	 * area index routes to the expensive-verification-runs rule, the failure area index routes to the failure-baseline
	 * rule, and the expensive-verification-runs rule itself states how to order a run that spans targets of differing
	 * speed or capacity, without the build-workflow rule repeating that ordering, and how to fill the provider's
	 * concurrency limit with independent runs: freely when the runner time costs nothing, and only with the user's
	 * permission when it costs money. The index also routes a change that lands while such a run is in progress to that
	 * rule, which then directs the agent to decide at once whether the run's result still counts instead of keeping the
	 * run only because it has started.
	 *
	 * @throws IOException        if the bundled rules cannot be copied, routed, or read
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	@Test
	public void verificationRunRulesAreRouted() throws IOException, URISyntaxException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories(); ToolScope scope = new TestToolScope())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-bundled-rules-"));
			BundledRules.copy(plugin.resolve("rules"));
			RuleArtifactRouter.route(plugin, scope.yaml());
			Path include = plugin.resolve("rules/include/common");

			requireThat(oneLine(Files.readString(plugin.resolve("rules/common/rule-routing.md"))), "routing").
				contains("`${CAT_PLUGIN_ROOT}/rules/include/common/expensive-verification-runs.md`").
				contains("when a change lands while such a run that you started is in progress");
			requireThat(Files.readString(include.resolve("rule-routing/failures.md")), "failureIndex").
				contains("`${CAT_PLUGIN_ROOT}/rules/include/common/run-comparisons/failure-baseline.md`");
			String expensiveRuns = oneLine(Files.readString(include.resolve("expensive-verification-runs.md")));
			requireThat(expensiveRuns, "expensiveRuns").startsWith("# Expensive Verification Runs ").
				contains("start that target first or in parallel").
				contains("up to the provider's concurrency limit").
				contains("Fill the limit without asking when the extra runner time is free").
				contains("treat them as costing money and ask").
				contains("decide at once whether the run's result still counts. Being already in progress is not a " +
					"reason to keep it.").
				doesNotContain("build-workflow.md");
			String buildWorkflow = oneLine(Files.readString(include.resolve("build-workflow.md")));
			requireThat(buildWorkflow, "buildWorkflow").doesNotContain("start that target first or in parallel");
			requireThat(Files.exists(include.resolve("run-comparisons/failure-baseline.md")),
				"failureBaselineExists").isTrue();
		}
	}

	/**
	 * Verifies an agent that waits for a hosted workflow run with several jobs, or sees one of its jobs fail while
	 * others still run, can reach the packaged rules for those decisions: the workflow area index routes to the
	 * external-waits rule, whose guidance ends the wait on the first failed job, sends the agent to the
	 * expensive-verification-runs rule before any new wait, and directs it to fix the failure at once; the testing and
	 * build area index routes the failed-job situation to the expensive-verification-runs rule, whose guidance decides
	 * whether the rest of the run continues, including how to check for an existing cache entry; and neither rule states
	 * the other's decision.
	 *
	 * @throws IOException        if the bundled rules cannot be copied, routed, or read
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	@Test
	public void hostedRunMonitoringRulesAreRouted() throws IOException, URISyntaxException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories(); ToolScope scope = new TestToolScope())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-bundled-rules-"));
			BundledRules.copy(plugin.resolve("rules"));
			RuleArtifactRouter.route(plugin, scope.yaml());
			Path include = plugin.resolve("rules/include/common");

			requireThat(oneLine(Files.readString(include.resolve("rule-routing/workflows.md"))), "workflowIndex").
				contains("another session's turn ending").
				contains("poll it, sleep").
				contains("lazy load `${CAT_PLUGIN_ROOT}/rules/include/common/external-waits.md`");
			requireThat(oneLine(Files.readString(plugin.resolve("rules/common/rule-routing.md"))), "routing").
				contains("has failed while other jobs of it are queued or running, lazy load " +
					"`${CAT_PLUGIN_ROOT}/rules/include/common/expensive-verification-runs.md`");

			String externalWaits = oneLine(Files.readString(include.resolve("external-waits.md")));
			requireThat(externalWaits, "externalWaits").
				contains("wait for the first failed part as well as for the whole operation").
				contains("per-part status interface").
				contains("before you start any new wait, lazy load " +
					"`${CAT_PLUGIN_ROOT}/rules/include/common/expensive-verification-runs.md`").
				contains("Start a new wait only for the parts that the decision keeps").
				contains("start diagnosing and fixing the failure at once").
				contains("Do not wait on it, through `--watch` or by running it yourself").
				doesNotContain("cancel the run now");

			String expensiveRuns = oneLine(Files.readString(include.resolve("expensive-verification-runs.md")));
			requireThat(expensiveRuns, "expensiveRuns").
				contains("whether the rest of the run has value").
				contains("list the repository's cache entries for it").
				contains("cancel the run now through the hosting service").
				contains("Neither a request to wait for the run to finish").
				doesNotContain("per-part status interface");
		}
	}

	/**
	 * Verifies an agent that writes or changes a build or job step that downloads from one upstream server, or sees a
	 * job fail because such a server was unreachable, can reach the packaged rule for that decision: the testing and
	 * build area index and the CI debugging rule route to the upstream-fallbacks rule, whose guidance adds a fallback
	 * that is tried only when the primary fails, accepts only an equivalent source whose content the same checks
	 * verify, does not leave the agent only waiting for the provider to recover, and counts the fallback as verified
	 * only after a run in the step's real environment with the primary forced to fail, which the agent's final reply
	 * names as outstanding.
	 *
	 * @throws IOException        if the bundled rules cannot be copied, routed, or read
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	@Test
	public void upstreamFallbackRuleIsRouted() throws IOException, URISyntaxException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories(); ToolScope scope = new TestToolScope())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-bundled-rules-"));
			BundledRules.copy(plugin.resolve("rules"));
			RuleArtifactRouter.route(plugin, scope.yaml());
			Path include = plugin.resolve("rules/include/common");

			requireThat(oneLine(Files.readString(include.resolve("rule-routing/builds.md"))), "buildIndex").
				contains("After you read the log of a job that failed on another machine, and before you choose a fix, " +
					"lazy load `${CAT_PLUGIN_ROOT}/rules/include/common/upstream-fallbacks.md` when the log shows a " +
					"download from an upstream server that failed because the server could not be reached").
				contains("from one upstream server, lazy load " +
					"`${CAT_PLUGIN_ROOT}/rules/include/common/upstream-fallbacks.md`.");

			requireThat(oneLine(Files.readString(include.resolve("ci-debugging.md"))), "ciDebugging").
				contains("When that log shows a download from an upstream server that failed because the server could " +
					"not be reached, lazy load `${CAT_PLUGIN_ROOT}/rules/include/common/upstream-fallbacks.md` before " +
					"you choose a fix.");

			String fallbacks = oneLine(Files.readString(include.resolve("upstream-fallbacks.md")));
			requireThat(fallbacks, "fallbacks").startsWith("# Upstream Download Fallbacks ").
				contains("The fallback runs only when the primary fails").
				contains("Never disable or relax a check to make a fallback work").
				contains("instead of only waiting for the provider to recover").
				contains("only after it has run once in the real environment where the step runs").
				contains("your final reply to the user says that the fallback is unverified and names that run");
		}
	}

	/**
	 * Verifies an agent that is about to install, update or uninstall CAT or a plugin can reach the packaged rule for
	 * that decision: the workflow area index routes to the install-running-work rule, whose guidance has the agent
	 * check for running work that uses the installed copy, wait for it or confirm that it uses its own copied runtime,
	 * and tell the user what an install they requested waits for.
	 * <p>
	 * The test copies the bundled rule tree to a temporary plugin and applies the real artifact router before
	 * reading the workflow index and routed rule. This physical packaging boundary verifies that the references
	 * reach the shipped files rather than only checking the source text.
	 *
	 * @throws IOException        if the bundled rules cannot be copied, routed, or read
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	@Test
	public void installRunningWorkRuleIsRouted() throws IOException, URISyntaxException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories(); ToolScope scope = new TestToolScope())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-bundled-rules-"));
			BundledRules.copy(plugin.resolve("rules"));
			RuleArtifactRouter.route(plugin, scope.yaml());
			Path include = plugin.resolve("rules/include/common");

			requireThat(oneLine(Files.readString(include.resolve("rule-routing/workflows.md"))), "workflowIndex").
				contains("Before installing, updating or uninstalling CAT or any plugin, lazy load " +
					"`${CAT_PLUGIN_ROOT}/rules/include/common/install-running-work.md`.");

			String rule = oneLine(Files.readString(include.resolve("install-running-work.md")));
			requireThat(rule, "installRunningWork").startsWith("# Installing Plugins ").
				contains("probe, screen or runner sessions").
				contains("wait for it to finish before you install").
				contains("uses its own copied runtime").
				contains("tell the user what it waits for");
		}
	}

	/**
	 * Verifies an agent that is about to apply a change meant to improve the performance of a program or build can
	 * reach the packaged rule for that decision: the rule routing that every agent of either harness receives at
	 * startup routes to the performance-change rule, whose guidance tells the reader to measure the change before and
	 * after on the same machine and input, to proceed on a meaningful improvement, to ask the user on a small one, and
	 * to leave the change unmade on a degradation.
	 *
	 * @throws IOException        if the bundled rules cannot be copied, routed, or read
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	@Test
	public void performanceChangeRuleIsRouted() throws IOException, URISyntaxException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories(); ToolScope scope = new TestToolScope())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-bundled-rules-"));
			Path project = cleanup.add(Files.createTempDirectory("cat-bundled-rules-project-"));
			BundledRules.copy(plugin.resolve("rules"));
			RuleArtifactRouter.route(plugin, scope.yaml());

			String rule = Files.readString(plugin.resolve("rules/include/common/performance-changes.md")).
				replaceAll("\\s+", " ");
			requireThat(rule, "performanceChanges").startsWith("# Performance Changes ").
				contains("same machine, the same input").contains("Ask the user whether to proceed").
				contains("Do not make the change.").contains("shard jobs that run on separate machines").
				contains("concurrent runner limit");
			String caching = Files.readString(plugin.resolve("rules/include/common/build-caching.md")).
				replaceAll("\\s+", " ");
			requireThat(caching, "buildCaching").contains("enable the build tool's own build cache").
				contains("shared or remote cache").contains("incremental compilation").
				contains("rules/include/common/build-verification.md` and").
				contains("rules/include/common/build-workflow.md` require");
			ProjectRuleLoader loader = new ProjectRuleLoader(scope.yaml());
			for (String harness : List.of("claude", "codex"))
			{
				requireThat(loader.loadForMainAgent(plugin, project, harness), harness + "Main").
					contains("include/common/performance-changes.md`").doesNotContain("# Performance Changes");
				requireThat(loader.loadForSubagent(plugin, project, harness, "cat:reviewer"), harness + "Subagent").
					contains("include/common/performance-changes.md`").doesNotContain("# Performance Changes");
			}
		}
	}

	/**
	 * Verifies an agent that has created a temporary file or directory, clone, worktree, or branch for its own work can
	 * reach the packaged rule on deleting it: the rule routing that every agent of either harness receives at startup
	 * routes to the workflow area index after a merge, when a step or work item finishes, when work is abandoned, and
	 * before a hand-back or final reply; the index and the temporary-resources rule route to the agent-cleanup rule,
	 * whose guidance has the agent delete a merged or abandoned clone or worktree with its branch, build output, and
	 * scratch files, including folders in its own session directory, keep what work still meant to be merged, an
	 * undelivered report, or a running process needs, and never delete what another session or the user owns.
	 *
	 * @throws IOException        if the bundled rules cannot be copied, routed, or read
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	@Test
	public void agentCleanupRuleIsRouted() throws IOException, URISyntaxException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories(); ToolScope scope = new TestToolScope())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-bundled-rules-"));
			Path project = cleanup.add(Files.createTempDirectory("cat-bundled-rules-project-"));
			BundledRules.copy(plugin.resolve("rules"));
			RuleArtifactRouter.route(plugin, scope.yaml());
			Path include = plugin.resolve("rules/include/common");
			String route = "lazy load `${CAT_PLUGIN_ROOT}/rules/include/common/temporary-resources/agent-cleanup.md`";

			requireThat(oneLine(Files.readString(plugin.resolve("rules/common/rule-routing.md"))), "routing").
				contains("and while you hold one: after you merge a clone's or worktree's changes, when a step or " +
					"work item finishes, when you abandon work, and before you hand back your result or send your " +
					"final reply, " + route);
			requireThat(oneLine(Files.readString(include.resolve("rule-routing/workflows.md"))), "workflowIndex").
				contains("lazy load `${CAT_PLUGIN_ROOT}/rules/include/common/temporary-resources.md`");
			requireThat(oneLine(Files.readString(include.resolve("temporary-resources.md"))), "temporaryResources").
				contains("that you created through your own tool calls, " + route);

			String rule = oneLine(Files.readString(include.resolve("temporary-resources/agent-cleanup.md")));
			requireThat(rule, "agentCleanup").startsWith("# Cleaning Up Your Working Files ").
				contains("the `.cat/sessions/<session id>/` directory that contains `${CAT_TEMP}`").
				contains("once every change on it that is to be kept is in its base branch").
				contains("`git worktree remove <path>`").
				contains("work that is abandoned: aborted, superseded, or rejected, with no plan to merge it").
				contains("Build output in a clone or worktree that you keep").
				contains("It holds work that is still meant to be merged or reported").
				contains("A report that you have not yet delivered cites it").
				contains("Never delete another session's directory").
				contains("When you cannot tell whether you created an artifact, leave it");

			ProjectRuleLoader loader = new ProjectRuleLoader(scope.yaml());
			for (String harness : List.of("claude", "codex"))
			{
				for (String context : List.of(loader.loadForMainAgent(plugin, project, harness),
					loader.loadForSubagent(plugin, project, harness, "cat:reviewer")))
				{
					requireThat(oneLine(context), harness + "Context").
						contains("and while you hold one: after you merge a clone's or worktree's changes, when a step " +
							"or work item finishes, when you abandon work, and before you hand back your result or " +
							"send your final reply, lazy load " +
							"`${CAT_PLUGIN_ROOT}/rules/include/common/temporary-resources/agent-cleanup.md`").
						contains("include/common/rule-routing/workflows.md`").
						doesNotContain("# Cleaning Up Your Working Files");
				}
			}
		}
	}

	/**
	 * Verifies an agent that writes or keeps a test of a script that the project owns, such as a generated launcher,
	 * a hook command, or shell command text in a rule, can reach the packaged rule for choosing its test language: the
	 * testing and build area index routes test design to the testing rule, whose guidance puts every test that runs
	 * such a script in the project's shell-test framework, forbids an application-language test from running one and
	 * limits it to what application code decides about the script, has the agent move the claims of such a test to a
	 * shell test even when it passes, and has the agent add a shell-test framework or ask the user when the project has
	 * none.
	 *
	 * @throws IOException        if the bundled rules cannot be copied, routed, or read
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	@Test
	public void scriptTestLanguageRuleIsRouted() throws IOException, URISyntaxException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories(); ToolScope scope = new TestToolScope())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-bundled-rules-"));
			BundledRules.copy(plugin.resolve("rules"));
			RuleArtifactRouter.route(plugin, scope.yaml());
			Path include = plugin.resolve("rules/include/common");

			requireThat(oneLine(Files.readString(include.resolve("rule-routing/tests.md"))), "testIndex").
				contains("When designing, changing, running to verify a change, or reviewing tests, lazy load " +
					"`${CAT_PLUGIN_ROOT}/rules/include/common/testing.md`.");
			String rule = oneLine(Files.readString(include.resolve("testing.md")));
			requireThat(rule, "testing").startsWith("# Testing Focus and Isolation ").
				contains("and for every test that runs a script the project owns: a shell script, generated " +
					"launcher, hook command, packaged command-line entry point, or shell command text in a rule or " +
					"document.").
				contains("An application-language test must not run such a script. It proves only what " +
					"application code decides about the script, such as the text the code generates, the hook " +
					"entries it writes, or the arguments it passes;").
				contains("Do not keep an application-language test that runs one, even when it passes: move each " +
					"claim about what the script does to a shell test").
				contains("When the project has no shell-test framework, add one if your task permits changing the " +
					"project's test dependencies; otherwise ask the user whether to add one.");
		}
	}

	/**
	 * Verifies an agent that writes or reviews a test that runs the same assertions over inputs of distinct categories
	 * can reach the packaged rule for grouping those inputs: the testing and build area index routes test design to the
	 * testing rule, whose guidance puts each category in its own named collection under a comment that says what the
	 * category represents and why its inputs get the expected outcome, and runs the shared check once over the union.
	 *
	 * @throws IOException        if the bundled rules cannot be copied, routed, or read
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	@Test
	public void groupedTestInputsRuleIsRouted() throws IOException, URISyntaxException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories(); ToolScope scope = new TestToolScope())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-bundled-rules-"));
			BundledRules.copy(plugin.resolve("rules"));
			RuleArtifactRouter.route(plugin, scope.yaml());
			Path include = plugin.resolve("rules/include/common");

			requireThat(oneLine(Files.readString(include.resolve("rule-routing/tests.md"))), "testIndex").
				contains("When designing, changing, running to verify a change, or reviewing tests, lazy load " +
					"`${CAT_PLUGIN_ROOT}/rules/include/common/testing.md`.");
			String rule = oneLine(Files.readString(include.resolve("testing.md")));
			requireThat(rule, "testing").
				contains("When one test runs the same assertions over many inputs that fall into distinct " +
					"categories, put each category's inputs in its own named collection").
				contains("says what the category represents and why its inputs get the expected outcome").
				contains("run the shared check once over the union of the collections").
				contains("whether the inputs are accepted or rejected");
		}
	}

	/**
	 * Verifies packaged path routes render installed rule paths and the current project's matching boundary.
	 * <p>
	 * The case routes a rule and loads it through the YAML-backed loader, which takes about 0.25 s alone when it
	 * runs first in its JVM and over a second during a parallel build.
	 */
	@Test
	public void packagedPathRulesMatchOnlyInsideProject() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories(); ToolScope scope = new TestToolScope())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-bundled-rules-"));
			Path project = cleanup.add(Files.createTempDirectory("cat-bundled-rules-project-"));
			Path direct = Files.createDirectories(plugin.resolve("rules/common")).resolve("path.md");
			Files.writeString(direct, "---\npaths: [\"**/rules/**/*.md\"]\n---\nBundled rule body");

			RuleArtifactRouter.route(plugin, scope.yaml());
			String context = new ProjectRuleLoader(scope.yaml()).loadForMainAgent(plugin, project, "codex");

			requireThat(context, "context").contains("Load `" + plugin.resolve("rules/include/common/path.md") +
				"` only when you read or edit a file inside the project `${CAT_PROJECT_ROOT}" +
				"` whose path relative to it matches [**/rules/**/*.md].").doesNotContain("Bundled rule body");
			requireThat(Files.readString(plugin.resolve("rules/include/common/path.md")), "lazyRule").
				isEqualTo("Bundled rule body");
		}
	}

	/**
	 * Verifies an agent of either harness, main or subagent, can reach the two credential-hygiene rules from the rule
	 * routing that it receives at startup, without receiving either rule itself: the rule on printing another process's
	 * command line has the agent replace the password of every URL in it with {@code ***} and prefer a listing of
	 * process IDs and command names, and the rule on credential files has the agent keep a copy of one where no session,
	 * results folder, trial project or commit can reach it and prefer a helper that reads the credential at runtime.
	 *
	 * @throws IOException        if the bundled rules cannot be copied, routed, or read
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	@Test
	public void credentialHygieneRulesAreRouted() throws IOException, URISyntaxException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories(); ToolScope scope = new TestToolScope())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-bundled-rules-"));
			Path project = cleanup.add(Files.createTempDirectory("cat-bundled-rules-project-"));
			BundledRules.copy(plugin.resolve("rules"));
			RuleArtifactRouter.route(plugin, scope.yaml());
			Path include = plugin.resolve("rules/include/common");

			String commandLines = oneLine(Files.readString(include.resolve("process-command-lines.md")));
			requireThat(commandLines, "commandLines").startsWith("# Process Command Lines ").
				contains("`***@`").contains("`ps -o pid,comm`").contains("`/proc/<pid>/cmdline`");
			String credentialCopies = oneLine(Files.readString(include.resolve("credential-copies.md")));
			requireThat(credentialCopies, "credentialCopies").startsWith("# Credential Copies ").
				contains("`auth.json`").contains("`.credentials.json`").contains("reads the credential at runtime").
					contains("`env | cut -d= -f1`").contains("recommend rotating it");

			ProjectRuleLoader loader = new ProjectRuleLoader(scope.yaml());
			for (String harness : List.of("claude", "codex"))
			{
				for (String context : List.of(loader.loadForMainAgent(plugin, project, harness),
					loader.loadForSubagent(plugin, project, harness, "cat:reviewer")))
				{
					requireThat(context, harness + "Context").contains("include/common/process-command-lines.md`").
						contains("include/common/credential-copies.md`").
							contains("printing an environment value").
						doesNotContain("# Process Command Lines").doesNotContain("# Credential Copies");
				}
			}
		}
	}

	/**
	 * Verifies the delegation rule has a parent run a requirements review of an executor agent's commits after their
	 * decisive checks and before integration, unless the work item is purely mechanical, with the combined diff as a
	 * file and no report, and leaves the reviewer's tier to the reviewer tier rule. It also verifies the rule sends an
	 * accepted finding as follow-up work that has the executor tier questions answered again, routes an unsettled
	 * decision and a design dispute, and that the executor tier rule of each harness sends follow-up work to the agent
	 * that did the work when the answer is its tier.
	 *
	 * @throws IOException        if the bundled rules cannot be copied or routed
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	@Test
	public void executorCommitsGetRequirementsReview() throws IOException, URISyntaxException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories(); ToolScope scope = new TestToolScope())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-bundled-rules-"));
			BundledRules.copy(plugin.resolve("rules"));
			RuleArtifactRouter.route(plugin, scope.yaml());
			Path include = plugin.resolve("rules/include/common");

			// Requirement: R-I100
			String delegation = oneLine(Files.readString(include.resolve("delegation.md")));
			requireThat(delegation, "delegation").
				contains("only when its result resolves a named decision that selects or changes implementation work, " +
					"or when it is the requirements review of an `executor-*` agent's commits that the acceptance " +
					"guidance below requires.").
				contains("for an `executor-*` agent's commits, that decision includes the requirements review below.").
				contains("After the decisive checks of an `executor-*` agent's commits pass, and before you integrate " +
					"them, have a `requirements-*` agent review them, unless the work item is purely mechanical: its " +
					"contract states each edit's location and content, as an `executor-low` task's does.").
				doesNotContain("`requirements-high` for `executor-xhigh`").
				contains("Save the commits' combined diff to a file").
				contains("Do not give it that agent's report").
				contains("that agent's worktree root").
				contains("a reading list of the task contract").
				contains("Give it three criteria to check, and list them in its brief: that each of those is implemented, " +
					"that their tests check what each one requires, and that no behavior changes that none of them asks " +
					"for.").
				doesNotContain("whether they change behavior that none of them asks for").
				contains("- Before a parent integrates an `executor-*` agent's commits for a work item that is not " +
					"purely mechanical, have a fresh requirements reviewer");

			// Requirement: R-I101
			requireThat(delegation, "delegation").
				contains("Decide each finding yourself, from the evidence it cites. Send each finding that you accept " +
					"as follow-up work within its contract and allowlist,").
				contains("When a finding shows that the task needed a decision that its contract did not settle, " +
					"settle that decision first and answer the questions for the fix against the completed contract.").
				contains("Rerun the decisive checks on the fix before you integrate it.").
				contains("A finding that disputes the design itself, rather than how the commits follow it, is a " +
					"design question: put it to the user, or, when another agent delegated the work to you, to that " +
					"agent, and do not send it to the executor agent.").
				contains("Dismiss a finding that the governing passages do not support, and state why when you report " +
					"the result.");
			for (String harness : List.of("claude", "codex"))
			{
				Path harnessPlugin = cleanup.add(Files.createTempDirectory("cat-bundled-rules-"));
				BundledRules.copy(harnessPlugin.resolve("rules"), harness);
				RuleArtifactRouter.route(harnessPlugin, scope.yaml());
				Path executorRule = harnessPlugin.resolve("rules/include/common/delegation/executor-tier-questions.md");
				requireThat(oneLine(Files.readString(executorRule)), harness + ".executorTierQuestions").
					contains("Send the work to that agent when the answer is its tier and it can still receive a " +
						"message, because it still holds the work's context; otherwise stop that agent and launch the " +
						"tier that the questions give, as the delegation rule directs for follow-up work.");
			}
		}
	}

	/**
	 * Verifies the routed reply guidance of the clear-writing rule, which every reply follows, in the paragraph that
	 * directly follows its guidance on what a reader-facing artifact names, has the writer of text that states a
	 * condition for a reader to apply give a condition that selects a decision as the full condition that the reader
	 * checks rather than a shorter label, so that the guidance to remove qualifiers from a name or description does not
	 * shorten such a condition.
	 *
	 * @throws IOException        if the bundled rules cannot be copied, routed, or read
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	@Test
	public void decisionConditionStatedInFull() throws IOException, URISyntaxException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories(); ToolScope scope = new TestToolScope())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-bundled-rules-"));
			BundledRules.copy(plugin.resolve("rules"));
			RuleArtifactRouter.route(plugin, scope.yaml());

			String replies = oneLine(Files.readString(
				plugin.resolve("rules/include/common/write-clearly/replies.md")));
			String condition = "In text that states a condition for a reader to apply, a condition that selects a " +
				"decision is not a name: state it as the full condition that the reader checks, even when a shorter label " +
				"exists.";
			requireThat(replies, "replies").
				contains("Use common precise language unless a specialized term preserves a necessary distinction. " +
					condition);
		}
	}

	/**
	 * Verifies the routed explanation guidance of the clear-writing rule, directly after its guidance to check cases of a
	 * new category, has the writer show the cases it checked when deciding whether a case falls inside the category
	 * requires judgment: one case inside it and one similar case outside it, each with the fact that places it there.
	 *
	 * @throws IOException        if the bundled rules cannot be copied, routed, or read
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	@Test
	public void judgedCategoryShowsCases() throws IOException, URISyntaxException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories(); ToolScope scope = new TestToolScope())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-bundled-rules-"));
			BundledRules.copy(plugin.resolve("rules"));
			RuleArtifactRouter.route(plugin, scope.yaml());

			String explanations = oneLine(Files.readString(
				plugin.resolve("rules/include/common/write-clearly/explanations.md")));
			String cases = "When deciding whether a case falls inside the category requires judgment, not a check of " +
				"facts the reader can see in the case, show the cases you checked: at least one case inside it and one " +
				"similar case outside it, each with the fact that places it there. These examples are not optional.";
			requireThat(explanations, "explanations").contains("instead of the example's label. " + cases);
		}
	}

	/**
	 * Verifies the clear-writing rule is split by when each part applies: its reply guidance, its naming guidance, its
	 * guidance on questions, its explanation guidance, its guidance on claims about a change, and the rest, which covers
	 * prompt files. Each paragraph is in exactly one of the six routed files, and the rest ends by pointing to the reply
	 * and explanation guidance.
	 *
	 * @throws IOException        if the bundled rules cannot be copied, routed, or read
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	@Test
	public void clearWritingSplitsByWhenItApplies() throws IOException, URISyntaxException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories(); ToolScope scope = new TestToolScope())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-bundled-rules-"));
			BundledRules.copy(plugin.resolve("rules"));
			RuleArtifactRouter.route(plugin, scope.yaml());
			Path include = plugin.resolve("rules/include/common");

			String parent = oneLine(Files.readString(include.resolve("write-clearly.md"))).strip();
			requireThat(parent, "parent").startsWith("# Clear Writing ## Design Goals");
			requireOnlyParagraphs(parent, "parent", PARENT_PARAGRAPHS);
			Map<String, List<String>> companions = new LinkedHashMap<>();
			companions.put("replies", REPLY_PARAGRAPHS);
			companions.put("naming", NAMING_PARAGRAPHS);
			companions.put("questions", QUESTION_PARAGRAPHS);
			companions.put("explanations", EXPLANATION_PARAGRAPHS);
			companions.put("change-claims", CHANGE_CLAIM_PARAGRAPHS);
			Map<String, String> titles = Map.of("replies", "Replies", "naming", "Naming", "questions", "Questions",
				"explanations", "Explanations", "change-claims", "Claims About a Change");
			for (Map.Entry<String, List<String>> companion : companions.entrySet())
			{
				String name = companion.getKey();
				String rule = oneLine(Files.readString(include.resolve("write-clearly/" + name + ".md")));
				requireThat(rule, name).startsWith("# Clear Writing: " + titles.get(name) + " ## Design Goals");
				requireOnlyParagraphs(rule, name, companion.getValue());
			}

			String pointer = "Also apply `${CAT_PLUGIN_ROOT}/rules/include/common/write-clearly/replies.md`: the main " +
				"agent receives it at session start, and any other agent reads it with this file. " + EXPLANATION_TRIGGER;
			requireThat(parent, "parent").endsWith("behind language that only an agent can interpret. " + pointer);
		}
	}

	/**
	 * Requires that a routed part of the clear-writing rule holds each of its own paragraphs once and no paragraph of
	 * another part.
	 *
	 * @param rule       the routed part, on one line
	 * @param name       the name of the part
	 * @param paragraphs the start of each paragraph that the part holds
	 */
	private static void requireOnlyParagraphs(String rule, String name, List<String> paragraphs)
	{
		for (List<String> part : CLEAR_WRITING_PARTS)
		{
			for (String paragraph : part)
			{
				if (part.equals(paragraphs))
				{
					requireThat(rule, name).contains(paragraph);
					requireThat(occurrences(rule, paragraph), name + "Occurrences").isEqualTo(1);
				}
				else
					requireThat(rule, name).doesNotContain(paragraph);
			}
		}
	}

	/**
	 * Verifies the main agent of either harness receives the clear-writing rule's reply guidance at session start, once
	 * and without the rest of that rule, and a subagent does not receive it there.
	 *
	 * @throws IOException        if the bundled rules cannot be copied, routed, or loaded
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	@Test
	public void replyGuidanceReachesMainAgentAtStart() throws IOException, URISyntaxException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories(); ToolScope scope = new TestToolScope())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-bundled-rules-"));
			Path project = cleanup.add(Files.createTempDirectory("cat-bundled-rules-project-"));
			BundledRules.copy(plugin.resolve("rules"));
			RuleArtifactRouter.route(plugin, scope.yaml());
			ProjectRuleLoader loader = new ProjectRuleLoader(scope.yaml());
			String title = "# Clear Writing: Replies";

			for (String harness : List.of("claude", "codex"))
			{
				String main = oneLine(loader.loadForMainAgent(plugin, project, harness));
				String subagent = oneLine(loader.loadForSubagent(plugin, project, harness, "cat:reviewer"));
				for (String paragraph : REPLY_PARAGRAPHS)
				{
					requireThat(main, harness + "Main").contains(paragraph);
					requireThat(occurrences(main, paragraph), harness + "MainOccurrences").isEqualTo(1);
					requireThat(subagent, harness + "Subagent").doesNotContain(paragraph);
				}
				requireThat(occurrences(main, title), harness + "MainTitles").isEqualTo(1);
				requireThat(subagent, harness + "Subagent").doesNotContain(title);
				for (List<String> part : CLEAR_WRITING_PARTS)
				{
					if (part.equals(REPLY_PARAGRAPHS))
						continue;
					for (String paragraph : part)
						requireThat(main, harness + "Main").doesNotContain(paragraph);
				}
			}
		}
	}

	/**
	 * Verifies the routed rule routing reads the clear-writing rule before writing a prompt or rule file, another
	 * document, a source comment, command help text, or an error message; reads its naming guidance before naming a new
	 * concept in any text; has an agent other than the main agent read the reply guidance before a response or report;
	 * adds the explanation guidance and the guidance on claims about a change when the writer does what
	 * {@link #EXPLANATION_TRIGGER} names; and reads the guidance on questions before any text that asks a reader to
	 * choose among alternatives. The
	 * unexpected-result route points to these routes and keeps the reply guidance, which every response and report
	 * follows.
	 *
	 * @throws IOException        if the bundled rules cannot be copied, routed, or read
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	@Test
	public void writingRouteSelectsClearWritingParts() throws IOException, URISyntaxException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories(); ToolScope scope = new TestToolScope())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-bundled-rules-"));
			BundledRules.copy(plugin.resolve("rules"));
			RuleArtifactRouter.route(plugin, scope.yaml());

			String routing = oneLine(Files.readString(plugin.resolve("rules/common/rule-routing.md")));
			String route = "Before writing or editing a prompt or rule file, another document, a source comment or " +
				"Javadoc, command help text, or an error message whose new evidence does not change the action the author " +
				"planned to take, read `${CAT_PLUGIN_ROOT}/rules/include/common/write-clearly.md` after the task gives the " +
				"reader-facing content and before drafting it. Before naming a new concept in any text, including a " +
				"response, read `${CAT_PLUGIN_ROOT}/rules/include/common/write-clearly/naming.md`. When you are not " +
				"the main agent, read " +
				"`${CAT_PLUGIN_ROOT}/rules/include/common/write-clearly/replies.md` before writing a response or a " +
				"report. " + EXPLANATION_TRIGGER + " Before writing text that asks a reader to choose among " +
				"alternatives, including a question to the user, a report to a delegating agent or a document, read " +
				"`${CAT_PLUGIN_ROOT}/rules/include/common/write-clearly/questions.md`. Do not load these routes merely " +
				"because a task mentions prose that the reader will not receive.";
			String unexpected = "This is the complete route for that update, apart from " +
				"`${CAT_PLUGIN_ROOT}/rules/include/common/write-clearly/replies.md`, which every response and report " +
				"follows: do not add a general reporting or failure-analysis rule merely because the update names a " +
				"failure.";
			requireThat(routing, "routing").
				contains(unexpected).
				contains("Do not replace it with the general Clear Writing routes below. " + route + " Before ").
				contains("or when a response, report or other reader-facing text reports a tool, skill, subagent, " +
					"command, test, or investigation as completed, failed, or unavailable (a task-supplied result " +
					"is still a reported claim)").
				contains("`${CAT_PLUGIN_ROOT}/rules/include/common/check-assumptions.md`").
				doesNotContain("one-file Clear Writing").doesNotContain("Before writing or editing another user response");
		}
	}

	/**
	 * Verifies the guidance on claims about a change loads after the design rules when recommending, designing,
	 * implementing, or reviewing a change; the rule on questions for the user reads only the gap classification, since
	 * the writing route reads the guidance on questions for every agent; and the identifier-naming rule loads the naming,
	 * reply and explanation guidance in place of the whole clear-writing rule, while another rule that depends on that
	 * rule keeps it.
	 *
	 * @throws IOException        if the bundled rules cannot be copied, routed, or read
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	@Test
	public void companionsLoadWithTheirRoutes() throws IOException, URISyntaxException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories(); ToolScope scope = new TestToolScope())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-bundled-rules-"));
			BundledRules.copy(plugin.resolve("rules"));
			RuleArtifactRouter.route(plugin, scope.yaml());
			String root = "${CAT_PLUGIN_ROOT}/rules/include/common/";

			String routing = oneLine(Files.readString(plugin.resolve("rules/common/rule-routing.md")));
			requireThat(routing, "routing").contains("lazy load `" + root + "backward-design.md`, then `" + root +
				"design-quality.md`, then `" + root + "write-clearly/change-claims.md`. A local rename");

			String questions = oneLine(Files.readString(
				plugin.resolve("rules/include/common/questions-for-the-user-content.md")));
			requireThat(questions, "questions").contains("Before asking the user a question, lazy load `" + root +
				"request-execution/gap-classification.md` and apply its product-policy and material " +
				"architecture/design classification; that rule decides which decisions the user must settle. Present " +
				"the concrete").doesNotContain("write-clearly/questions.md");

			String dependencies = Files.readString(plugin.resolve("rules/common/lazy-rule-dependencies.md"));
			requireThat(dependencies, "dependencies").
				contains("When lazy loading `" + root + "identifier-naming.md`, first lazy load `" + root +
					"write-clearly/naming.md` and `" + root + "write-clearly/replies.md` and `" + root +
					"write-clearly/explanations.md`.\n").
				contains("When lazy loading `" + root + "commit-messages.md`, first lazy load `" + root +
					"write-clearly.md`.\n");
		}
	}

	/**
	 * Verifies every reference that a bundled rule makes to Clear Writing guidance is a known reference, and that a rule
	 * which refers to guidance held outside {@code write-clearly/replies.md} lists the file that holds it among the
	 * prerequisites it lazy loads first. The rules of each harness are checked as its plugin holds them, including the
	 * tier rules that each harness supplies with its own content.
	 * <p>
	 * A reference is any occurrence, in a routed rule's text outside its Markdown headings, of "Clear Writing" or
	 * "clear-writing" in any letter case. Each reference must be part of a phrase that {@link #CLEAR_WRITING_REFERENCES}
	 * lists, so that a new reference fails until it is added there with the files that hold its guidance, and each
	 * listed phrase must still occur in some rule. Guidance in {@code write-clearly/replies.md} needs no prerequisite,
	 * because every reader already has it: the main agent at session start, any other agent through the reply route, and
	 * a reader of {@code write-clearly.md} through that file's pointer. A rule needs no prerequisite for guidance that it
	 * holds itself.
	 *
	 * @throws IOException        if the bundled rules cannot be copied, routed, or read
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	@Test
	public void clearWritingReferencesArePrerequisites() throws IOException, URISyntaxException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories(); ToolScope scope = new TestToolScope())
		{
			Pattern reference = Pattern.compile("(?i)clear[ -]writing");
			List<String> unknown = new ArrayList<>();
			List<String> unused = new ArrayList<>(CLEAR_WRITING_REFERENCES.keySet());
			// Each harness supplies its own tier rules, so each harness's rules are walked as its plugin holds them
			for (String harness : List.of("claude", "codex"))
			{
				Path plugin = cleanup.add(Files.createTempDirectory("cat-bundled-rules-"));
				BundledRules.copy(plugin.resolve("rules"), harness);
				RuleArtifactRouter.route(plugin, scope.yaml());
				Path rules = plugin.resolve("rules");
				String dependencies = Files.readString(rules.resolve("common/lazy-rule-dependencies.md"));
				try (Stream<Path> files = Files.walk(rules))
				{
					for (Path file : files.filter(Files::isRegularFile).toList())
					{
						String name = rules.relativize(file).toString().replace('\\', '/');
						String text = oneLine(Files.readString(file).replaceAll("(?m)^#.*$", ""));
						String prefix = "When lazy loading `${CAT_PLUGIN_ROOT}/rules/" + name + "`, first lazy load ";
						int start = dependencies.indexOf(prefix);
						String prerequisites;
						if (start < 0)
							prerequisites = "";
						else
							prerequisites = dependencies.substring(start, dependencies.indexOf('\n', start));
						for (Map.Entry<String, List<String>> known : CLEAR_WRITING_REFERENCES.entrySet())
						{
							if (!text.contains(known.getKey()))
								continue;
							unused.remove(known.getKey());
							text = text.replace(known.getKey(), "");
							for (String holder : known.getValue())
							{
								if (holder.equals(CLEAR_WRITING_REPLIES) || holder.equals(name))
									continue;
								requireThat(prerequisites, harness + "." + name + "Prerequisites").
									contains("`${CAT_PLUGIN_ROOT}/rules/" + holder + "`");
							}
						}
						Matcher matcher = reference.matcher(text);
						while (matcher.find())
						{
							unknown.add(harness + "/" + name + ": " + text.substring(Math.max(0, matcher.start() - 40),
								Math.min(text.length(), matcher.end() + 40)));
						}
					}
				}
			}
			requireThat(unknown, "unknownClearWritingReferences").isEmpty();
			requireThat(unused, "unusedClearWritingReferences").isEmpty();
		}
	}

	/**
	 * Verifies the routed error-handling rule, directly after its guidance on the context that a failure report gives,
	 * has a check or measurement that cannot run reported as not run with its reason, never as passed or as anything
	 * that a later run trusts as a pass, and has an unspecified handling of that case reported as an open decision.
	 *
	 * @throws IOException        if the bundled rules cannot be copied, routed, or read
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	@Test
	public void checkThatCannotRunIsNotPassed() throws IOException, URISyntaxException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories(); ToolScope scope = new TestToolScope())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-bundled-rules-"));
			BundledRules.copy(plugin.resolve("rules"));
			RuleArtifactRouter.route(plugin, scope.yaml());

			String errorHandling = oneLine(Files.readString(plugin.resolve("rules/include/common/error-handling.md")));
			String notRun = "When a check or measurement cannot run, report it as not run and name the reason. Never " +
				"report it as passed, and never write anything that a later run trusts as a pass, such as a cache entry, " +
				"a record or a skip. If the design does not say what happens when the check cannot run, report that as " +
				"an open decision rather than choosing.";
			requireThat(errorHandling, "errorHandling").
				contains("to diagnose and resolve the problem without further investigation. " + notRun);
		}
	}

	/**
	 * Verifies the routed guidance on questions for the user, directly after its guidance on writing a question that a
	 * reader of no files can answer, has the agent find what produced a condition that blocks a step before offering
	 * options, offer and recommend sending it to the agent or step of the workflow that made it and can correct it, and
	 * not offer only ways around the condition.
	 *
	 * @throws IOException        if the bundled rules cannot be copied, routed, or read
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	@Test
	public void blockedStepOptionsFixCause() throws IOException, URISyntaxException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories(); ToolScope scope = new TestToolScope())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-bundled-rules-"));
			BundledRules.copy(plugin.resolve("rules"));
			RuleArtifactRouter.route(plugin, scope.yaml());

			String questions = oneLine(Files.readString(
				plugin.resolve("rules/include/common/questions-for-the-user-content.md")));
			String fixCause = "Before offering options for a step that a condition blocks, find what produced the " +
				"condition. If an agent or step in the workflow made it and can correct it, offer sending it there, and " +
				"recommend that unless correcting it is impossible. Do not offer only options that work around the " +
				"condition.";
			requireThat(questions, "questions").
				contains("name a row, decision, or identifier only alongside that description. " + fixCause);
		}
	}

	/**
	 * Verifies the routed guidance on questions for the user, directly after its paragraph on a condition that blocks a
	 * step, has the agent establish what produced an environment refusal before it offers options, from what it can
	 * read without spending the user's resources, say which part of the cause is established and which is unknown, offer
	 * no option that switches off or skips the refusing check until the cause is established, and offer without further
	 * reading the fix that a refusal's text states as the whole cause, and asks, with the cost stated, when establishing
	 * the cause would spend money or live model calls. Verifies the paragraph occurs once, in the rule that the agent
	 * reads before it asks the user.
	 *
	 * @throws IOException        if the bundled rules cannot be copied, routed, or read
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	@Test
	public void refusalCauseIsEstablishedBeforeOptions() throws IOException, URISyntaxException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories(); ToolScope scope = new TestToolScope())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-bundled-rules-"));
			BundledRules.copy(plugin.resolve("rules"));
			RuleArtifactRouter.route(plugin, scope.yaml());

			String questions = oneLine(Files.readString(
				plugin.resolve("rules/include/common/questions-for-the-user-content.md")));
			String fixCause = "Do not offer only options that work around the condition. ";
			// Requirement: R-I157
			String establish = "Before offering options for a step that an environment refusal blocks, such as a " +
				"sandbox, permission, policy or tool check, establish what produced the refusal from what you can read " +
				"without spending the user's resources: the refusal text, the code or documentation that raised it, and " +
				"the settings it depends on. State which part of the cause is established and which is unknown, and do " +
				"not present a guess as the cause. ";
			requireThat(questions, "questions").contains(fixCause + establish);

			// Requirement: R-I158
			String noSwitchOff = "Offer no option that switches off or skips the refusing check until the cause is " +
				"established, because it may not remove the refusal and may hide a wrong policy. ";
			requireThat(questions, "questions").contains(establish + noSwitchOff);

			// Requirement: R-I159
			String limits = "When the refusal text already states the whole cause and a fix that only the user can " +
				"make, offer that fix without further reading; when establishing the cause would spend money or live " +
				"model calls, state the cost and ask. ";
			requireThat(questions, "questions").contains(noSwitchOff + limits + "A referent clarification");

			// Requirement: R-I160
			int occurrences = 0;
			for (int from = questions.indexOf("an environment refusal blocks"); from >= 0;
				from = questions.indexOf("an environment refusal blocks", from + 1))
				++occurrences;
			requireThat(occurrences, "occurrences").isEqualTo(1);
		}
	}

	/**
	 * Verifies the gap classification tells an agent to narrow a choice before it puts the choice to the user or the
	 * delegating agent: to remove the options and cases that its investigation, the written design or earlier rulings
	 * settle, to check whether each remaining case can occur, to state what it checked, and to ask a choice that no fact
	 * decides directly. Verifies that the questions rule and the request-execution rule still load it before the
	 * agent asks or escalates, so that the paragraph reaches the agent at that moment.
	 *
	 * @throws IOException        if the bundled rules cannot be copied, routed, or read
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	@Test
	public void escalatedChoiceIsNarrowedFirst() throws IOException, URISyntaxException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories(); ToolScope scope = new TestToolScope())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-bundled-rules-"));
			BundledRules.copy(plugin.resolve("rules"));
			RuleArtifactRouter.route(plugin, scope.yaml());

			String classification = oneLine(Files.readString(
				plugin.resolve("rules/include/common/request-execution/gap-classification.md")));
			String narrowing = "Before putting a choice to the user or the delegating agent, narrow it. List the " +
				"options and cases that you would offer, and remove each one that your own investigation, the written " +
				"design or the requester's earlier rulings settle, such as an option that breaks a stated requirement. " +
				"For each remaining case, check in the code, the configuration and the shipped files whether it can " +
				"occur at all, and drop it when it cannot. State in the question what you checked and what each check " +
				"settled, so that the requester can correct a wrong check. Put only the remaining question to the " +
				"requester, with the fewest options that cover it and your recommendation. Ask a choice that no fact " +
				"decides, such as a naming preference or a trade-off between cost and quality, directly, without " +
				"searching for a fact that would narrow it.";
			requireThat(classification, "classification").contains(narrowing);

			String questions = oneLine(Files.readString(
				plugin.resolve("rules/include/common/questions-for-the-user-content.md")));
			requireThat(questions, "questions").contains("Before asking the user a question, lazy load `" +
				"${CAT_PLUGIN_ROOT}/rules/include/common/request-execution/gap-classification.md`");
			String execution = oneLine(Files.readString(plugin.resolve("rules/common/request-execution.md")));
			requireThat(execution, "execution").contains("Before escalating a choice during authorized " +
				"implementation, such as asking the user or the delegating agent to choose or pausing work for that " +
				"choice, and before deciding whether such a choice is a product-policy gap, lazy load " +
				"`${CAT_PLUGIN_ROOT}/rules/include/common/request-execution/gap-classification.md`");
		}
	}

	/**
	 * Joins the lines of rendered rules, so that a sentence matches wherever the rule wraps it.
	 *
	 * @param rules the rendered rules
	 * @return the rules with every run of whitespace replaced by one space
	 */
	private static String oneLine(String rules)
	{
		return rules.replaceAll("\\s+", " ");
	}

	/**
	 * Counts the occurrences of a text in rendered rules.
	 *
	 * @param rules the rendered rules
	 * @param text  the text to count
	 * @return the number of non-overlapping occurrences
	 */
	private static int occurrences(String rules, String text)
	{
		int count = 0;
		int start = rules.indexOf(text);
		while (start >= 0)
		{
			++count;
			start = rules.indexOf(text, start + text.length());
		}
		return count;
	}
}
