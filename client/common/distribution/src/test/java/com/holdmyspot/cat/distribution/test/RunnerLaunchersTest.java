package com.holdmyspot.cat.distribution.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.common.fakes.test.RetiredNames;
import com.holdmyspot.cat.common.runner.LaunchRoute;
import com.holdmyspot.cat.distribution.bundle.Launcher;
import com.holdmyspot.cat.distribution.secrets.DistributionMainAccess;
import com.holdmyspot.cat.distribution.secrets.DistributionMainSecrets;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;

/**
 * Tests the launchers through which each plugin runs either harness, {@code claude-runner} and {@code codex-runner},
 * and the bundled rule that tells agents how to run them. Each plugin finds the other harness's artifact with a
 * launcher of its own harness and runs the runner launcher in that artifact's {@code bin/}, so neither plugin holds the
 * other harness's classes.
 */
public final class RunnerLaunchersTest
{
	private static final String CLAUDE_MODULE = "com.holdmyspot.cat.claude.cli";
	private static final String CODEX_MODULE = "com.holdmyspot.cat.codex.cli";
	private static final String COMMON_MODULE = "com.holdmyspot.cat.common.cli";
	/**
	 * The bundled rule that tells agents how to run a harness, relative to the class path.
	 */
	private static final String HARNESS_RUNNERS_RULE = "rules/include/common/harness-runners.md";
	/**
	 * The bundled rule on commands that a harness approves, relative to the class path.
	 */
	private static final String AUTO_APPROVAL_RULE = "rules/include/common/auto-approval.md";
	/**
	 * A launcher that a rule names in its plugin's {@code bin} folder, whose first group is the launcher's name without
	 * a Windows extension.
	 */
	private static final Pattern BIN_LAUNCHER = Pattern.compile(
		"\\$\\{CAT_PLUGIN_ROOT}[/\\\\]bin[/\\\\]([A-Za-z0-9][A-Za-z0-9_-]*)(?:\\.cmd|\\.ps1)?");
	/**
	 * The procedures that CAT offers on request, each a rule in {@code rules/include/common} whose companions lie in the
	 * folder of the same name.
	 */
	private static final List<String> PROCEDURES = List.of("cat-help", "cat-uninstall", "cat-update",
		"code-flow-review", "get-history", "git-amend", "git-commit", "git-merge-linear", "git-rebase",
		"git-rewrite-history", "git-squash", "prompt-optimizer", "question-plan", "remote-runner-session",
		"sandbox-status");

	/** Creates a test instance. */
	public RunnerLaunchersTest()
	{
	}

	/**
	 * Verifies that the Claude plugin's {@code bin/} holds {@code codex-artifact}, which finds the Codex artifact, and
	 * {@code claude-runner}, which the Codex plugin's {@code claude-runner} launcher runs.
	 */
	@Test
	public void claudePluginHoldsRunnerLaunchers()
	{
		// Requirement: R-I9, R-I11
		DistributionMainAccess access = DistributionMainSecrets.getDistributionMainAccess();
		requireThat(access.claudeLaunchers(), "claudeLaunchers").
			contains(new Launcher("codex-artifact", CLAUDE_MODULE,
				"com.holdmyspot.cat.claude.runner.CodexArtifact")).
			contains(new Launcher("claude-runner", CLAUDE_MODULE,
				"com.holdmyspot.cat.claude.runner.ClaudeRunnerCli")).
			contains(new Launcher("request-session", "com.holdmyspot.cat.common.cli",
				"com.holdmyspot.cat.common.runner.SessionRequestCli"));
	}

	/**
	 * Verifies that the Codex plugin's {@code bin/} holds {@code claude-artifact}, which finds the Claude artifact, and
	 * {@code codex-runner}, which the Claude plugin's {@code codex-runner} launcher runs.
	 */
	@Test
	public void codexPluginHoldsRunnerLaunchers()
	{
		// Requirement: R-I9, R-I11
		DistributionMainAccess access = DistributionMainSecrets.getDistributionMainAccess();
		requireThat(access.codexLaunchers(), "codexLaunchers").
			contains(new Launcher("claude-artifact", CODEX_MODULE,
				"com.holdmyspot.cat.codex.runner.ClaudeArtifact")).
			contains(new Launcher("codex-runner", CODEX_MODULE,
				"com.holdmyspot.cat.codex.runner.CodexRunnerCli")).
			contains(new Launcher("request-session", "com.holdmyspot.cat.common.cli",
				"com.holdmyspot.cat.common.runner.SessionRequestCli"));
	}

	/**
	 * Verifies that each plugin's {@code bin/} holds both runner launchers, so that a session of either harness, and a
	 * session that it requests, can run either harness through the same command.
	 */
	@Test
	public void bothPluginsHoldBothRunners()
	{
		// Requirement: R-I9, R-I11
		DistributionMainAccess access = DistributionMainSecrets.getDistributionMainAccess();
		requireThat(access.claudeLaunchers(), "claudeLaunchers").
			contains(new Launcher("codex-runner", CLAUDE_MODULE,
				"com.holdmyspot.cat.claude.runner.CodexRunnerRelay"));
		requireThat(access.codexLaunchers(), "codexLaunchers").
			contains(new Launcher("claude-runner", CODEX_MODULE,
				"com.holdmyspot.cat.codex.runner.ClaudeRunnerRelay"));
	}

	/**
	 * Verifies that each plugin's {@code bin/} holds the {@code request-server} that a session's agent starts, which
	 * serves the sessions that its harness's sessions request outside a nested session. The table is the same on every
	 * platform.
	 */
	@Test
	public void bothPluginsHoldRequestServer()
	{
		DistributionMainAccess access = DistributionMainSecrets.getDistributionMainAccess();
		requireThat(access.claudeLaunchers(), "claudeLaunchers").
			contains(new Launcher("request-server", CLAUDE_MODULE,
				"com.holdmyspot.cat.claude.runner.ClaudeRequestServerCli"));
		requireThat(access.codexLaunchers(), "codexLaunchers").
			contains(new Launcher("request-server", CODEX_MODULE,
				"com.holdmyspot.cat.codex.runner.CodexRequestServerCli"));
	}

	/**
	 * Verifies that each plugin's {@code bin/} holds {@code write-probe}, the command that a harness's own sandbox runs
	 * to create and delete a file in each folder that it is given.
	 */
	@Test
	public void bothPluginsHoldWriteProbe()
	{
		// Requirement: R-I56
		DistributionMainAccess access = DistributionMainSecrets.getDistributionMainAccess();
		Launcher writeProbe = new Launcher("write-probe", "com.holdmyspot.cat.common.cli",
			"com.holdmyspot.cat.common.WriteProbeCommand");
		requireThat(access.claudeLaunchers(), "claudeLaunchers").contains(writeProbe);
		requireThat(access.codexLaunchers(), "codexLaunchers").contains(writeProbe);
	}

	/**
	 * Verifies that each plugin's {@code bin/} holds {@code sandbox-status}, the command that CAT's sandbox status
	 * procedure runs to ask the session's request server for the report of its sandbox.
	 */
	@Test
	public void bothPluginsHoldSandboxStatus()
	{
		// Requirement: R-I60
		DistributionMainAccess access = DistributionMainSecrets.getDistributionMainAccess();
		Launcher sandboxStatus = new Launcher("sandbox-status", "com.holdmyspot.cat.common.cli",
			"com.holdmyspot.cat.common.runner.SandboxStatusCli");
		requireThat(access.claudeLaunchers(), "claudeLaunchers").contains(sandboxStatus);
		requireThat(access.codexLaunchers(), "codexLaunchers").contains(sandboxStatus);
	}

	/**
	 * Verifies that each plugin's {@code bin/} holds {@code repoint-cat-paths}, which repairs the paths in a project's
	 * scripts that lead into a replaced CAT version folder.
	 */
	@Test
	public void bothPluginsHoldRepointCatPaths()
	{
		// Requirement: R-I279
		DistributionMainAccess access = DistributionMainSecrets.getDistributionMainAccess();
		requireThat(access.claudeLaunchers(), "claudeLaunchers").
			contains(new Launcher("repoint-cat-paths", CLAUDE_MODULE,
				"com.holdmyspot.cat.claude.ClaudeRepointCatPaths"));
		requireThat(access.codexLaunchers(), "codexLaunchers").
			contains(new Launcher("repoint-cat-paths", CODEX_MODULE,
				"com.holdmyspot.cat.codex.CodexRepointCatPaths"));
	}

	/**
	 * Supplies each plugin's harness with the launchers that the plugin holds in {@code bin/}.
	 *
	 * @return the harness's name and its plugin's launchers
	 */
	@DataProvider
	public Object[][] plugins()
	{
		DistributionMainAccess access = DistributionMainSecrets.getDistributionMainAccess();
		return new Object[][]{{"claude", access.claudeLaunchers()}, {"codex", access.codexLaunchers()}};
	}

	/**
	 * Verifies that following any of CAT's procedures can run every launcher that it names: each
	 * {@code ${CAT_PLUGIN_ROOT}/bin/<launcher>} named in a procedure's rule or in its companions is in that plugin's
	 * {@code bin} folder. Besides the launchers of its modules, every plugin's {@code bin} folder holds the
	 * {@code installer} launcher.
	 *
	 * @param harness        the harness whose plugin to check
	 * @param imageLaunchers the launchers in the plugin's {@code bin} folder
	 * @throws IOException        if a rule cannot be read
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	@Test(dataProvider = "plugins")
	public void pluginHoldsLaunchersProceduresName(String harness, List<Launcher> imageLaunchers)
		throws IOException, URISyntaxException
	{
		Set<String> imageNames = new TreeSet<>(names(imageLaunchers));
		imageNames.add("installer");
		List<String> missing = new ArrayList<>();
		Set<String> found = new TreeSet<>();
		for (String procedure : PROCEDURES)
		{
			Set<String> named = new TreeSet<>();
			for (String module : List.of(harness, "common"))
			{
				forEachRuleTree(module, tree ->
				{
					Path common = tree.resolve("include/common");
					if (collectLaunchers(common.resolve(procedure + ".md"), named))
						found.add(procedure);
					collectLaunchers(common.resolve(procedure), named);
				});
			}
			for (String launcher : named)
			{
				if (!imageNames.contains(launcher))
					missing.add(procedure + " names bin/" + launcher);
			}
		}
		requireThat(found, "found").containsExactly(PROCEDURES);
		requireThat(missing, "missing").withContext(harness, "harness").isEmpty();
	}

	/**
	 * Adds the launchers that a rule, or the Markdown files of a folder of companions, name in the plugin's
	 * {@code bin} folder.
	 *
	 * @param path  the rule or the folder, which need not exist
	 * @param named receives the launchers' names
	 * @return {@code true} if {@code path} exists
	 * @throws IOException if a file cannot be read
	 */
	private static boolean collectLaunchers(Path path, Set<String> named) throws IOException
	{
		if (!Files.exists(path))
			return false;
		try (Stream<Path> files = Files.walk(path))
		{
			for (Path file : files.filter(candidate -> candidate.toString().endsWith(".md")).toList())
			{
				Matcher matcher = BIN_LAUNCHER.matcher(Files.readString(file));
				while (matcher.find())
					named.add(matcher.group(1));
			}
		}
		return true;
	}

	/**
	 * Visits a module's {@code rules} tree on the class path.
	 */
	@FunctionalInterface
	private interface RuleTreeVisitor
	{
		/**
		 * Visits the tree.
		 *
		 * @param rules the {@code rules} directory
		 * @throws IOException if the tree cannot be read
		 */
		void visit(Path rules) throws IOException;
	}

	/**
	 * Visits the {@code rules} tree of one rule module on the class path, whether a directory or a JAR.
	 *
	 * @param module  the module's harness, {@code claude}, {@code codex} or {@code common}
	 * @param visitor the visitor
	 * @throws IOException        if the tree cannot be read
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	private static void forEachRuleTree(String module, RuleTreeVisitor visitor) throws IOException,
		URISyntaxException
	{
		int visited = 0;
		for (URL url : resources("rules"))
		{
			if (!url.toString().matches(".*" + module + "[-/]rules.*"))
				continue;
			++visited;
			URI root = url.toURI();
			if (!root.getScheme().equals("jar"))
			{
				visitor.visit(Path.of(root));
				continue;
			}
			String location = root.getSchemeSpecificPart();
			Path jar = Path.of(new URI(location.substring(0, location.indexOf("!/"))));
			try (FileSystem contents = FileSystems.newFileSystem(jar))
			{
				visitor.visit(contents.getPath("/rules"));
			}
		}
		requireThat(visited, "visited").withContext(module, "module").isEqualTo(1);
	}

	/**
	 * Verifies that each plugin launches only its own harness's module or the common module.
	 */
	@Test
	public void imagesLaunchOnlyTheirOwnHarness()
	{
		DistributionMainAccess access = DistributionMainSecrets.getDistributionMainAccess();
		for (Launcher launcher : access.claudeLaunchers())
			requireThat(List.of(CLAUDE_MODULE, COMMON_MODULE), "modules").contains(launcher.module(), launcher.name());
		for (Launcher launcher : access.codexLaunchers())
			requireThat(List.of(CODEX_MODULE, COMMON_MODULE), "modules").contains(launcher.module(), launcher.name());
	}

	/**
	 * Verifies that the bundled rule on running a harness names both runner launchers and both artifact selectors in
	 * the plugin's {@code bin/}, each of which both plugins hold; names their use inside a nested session; tells the
	 * agent where each turn's reply is in the transcript; and holds no shell syntax, since Codex runs commands without
	 * a shell.
	 *
	 * @throws IOException if the rule cannot be read
	 */
	@Test
	public void runnerRuleNamesLaunchersAndReplies() throws IOException
	{
		List<URL> rules = resources(HARNESS_RUNNERS_RULE);
		requireThat(rules, "rules").size().isEqualTo(1);
		String rule = read(rules.getFirst());
		DistributionMainAccess access = DistributionMainSecrets.getDistributionMainAccess();
		for (String launcher : List.of("claude-runner", "claude-artifact", "codex-runner", "codex-artifact"))
		{
			requireThat(rule, "rule").contains("`${CAT_PLUGIN_ROOT}/bin/" + launcher + "`");
			requireThat(names(access.claudeLaunchers()), "claudeLaunchers").contains(launcher);
			requireThat(names(access.codexLaunchers()), "codexLaunchers").contains(launcher);
		}
		requireThat(rule, "rule").contains("CAT_SESSION_REQUESTS").contains("--input").contains("--request-depth").
			contains("--extra-permissions").contains("\"format_version\":1").
			contains("{\"type\":\"turn_completed\"").contains("assistant_response").contains("\"type\":\"turn_").
			doesNotContain("printf").doesNotContain(" | ").doesNotContain("$(").doesNotContain("```bash").
			doesNotContain("cannot start a harness");
	}

	/**
	 * Verifies that the bundled rule on running a harness says that a runner launch needs no sandbox and that only
	 * prompt optimization does.
	 *
	 * @throws IOException if the rule cannot be read
	 */
	@Test
	public void runnerRuleSaysLaunchNeedsNoSandbox() throws IOException
	{
		List<URL> rules = resources(HARNESS_RUNNERS_RULE);
		requireThat(rules, "rules").size().isEqualTo(1);
		String rule = read(rules.getFirst()).replaceAll("\\s+", " ");
		requireThat(rule, "rule").contains("A runner launch needs no sandbox: only prompt optimization does, and it " +
			"refuses to run without one.");
	}

	/**
	 * Verifies that the bundled rule on commands that a harness approves tells the agent to run a command again,
	 * unchanged, when its sandbox failed to start it, and not to change sandbox settings or create files in shared
	 * caches to avoid the failure.
	 *
	 * @throws IOException if the rule cannot be read
	 */
	@Test
	public void approvalRuleRetriesSandboxStartFailure() throws IOException
	{
		List<URL> rules = resources(AUTO_APPROVAL_RULE);
		requireThat(rules, "rules").size().isEqualTo(1);
		String rule = read(rules.getFirst()).replaceAll("\\s+", " ");
		requireThat(rule, "rule").contains("`bwrap: Can't get type of source`").contains("the command did not run").
			contains("run it again unchanged").contains("Do not change sandbox settings or create files in a shared cache");
	}

	/**
	 * Verifies that the command routing index loads the auto-approval rule when a sandboxed command failed before it
	 * ran.
	 *
	 * @throws IOException if the rule cannot be read
	 */
	@Test
	public void routingLoadsApprovalRuleOnStartFailure() throws IOException
	{
		List<URL> routing = resources("rules/include/common/rule-routing/commands.md");
		requireThat(routing, "routing").size().isEqualTo(1);
		String text = read(routing.getFirst()).replaceAll("\\s+", " ");
		requireThat(text, "commands.md").
			contains("and when a Bash command run in the sandbox fails with a sandbox start error such as " +
				"`bwrap: Can't get type of source`, lazy load `../auto-approval.md`.");
	}

	/**
	 * Verifies that the bundled rule on running a harness has the agent decide whether it runs inside a nested session
	 * before any step that applies only outside one, says that inside a nested session the agent neither selects an
	 * artifact nor verifies one, and does not present the runner launchers beside the nested session's
	 * {@code request-session} launcher as the only ones that work there, since the plugin's runner launchers forward a
	 * launch inside a nested session as well.
	 *
	 * @throws IOException if the rule cannot be read
	 */
	@Test
	public void runnerRuleChecksNestedSessionFirst() throws IOException
	{
		List<URL> rules = resources(HARNESS_RUNNERS_RULE);
		requireThat(rules, "rules").size().isEqualTo(1);
		String rule = read(rules.getFirst()).replaceAll("\\s+", " ");
		int check = rule.indexOf("First check whether the command environment sets `CAT_SESSION_REQUESTS`");
		requireThat(check, "check").isNotNegative();
		Map<String, String> outsideSteps = Map.of(
			"outsideSection", "### Outside a nested session",
			"artifactSelection", "selects. Run `<harness>-artifact` by its absolute path",
			"prerequisites", "Before a launch, require all of these exact prerequisites",
			"artifactVerification", "`--verify-artifact <artifact>` succeeds");
		for (Map.Entry<String, String> step : outsideSteps.entrySet())
			requireThat(rule.indexOf(step.getValue()), step.getKey()).isGreaterThan(check);
		requireThat(rule, "rule").
			contains("Do not run `<harness>-artifact` or `--verify-artifact`, and do not check the prerequisites of " +
				"\"Outside a nested session\"").
			contains("the plugin's `<harness>-runner` behaves the same way inside a nested session").
			doesNotContain("instead of the plugin's");
	}

	/**
	 * Verifies that the bundled rule on running a harness has the agent write the records file that {@code --input}
	 * names before the launch, and says that {@code --input} takes that file rather than a prompt file, which only the
	 * {@code request-session} launcher takes.
	 *
	 * @throws IOException if the rule cannot be read
	 */
	@Test
	public void runnerRuleWritesRecordsBeforeLaunch() throws IOException
	{
		List<URL> rules = resources(HARNESS_RUNNERS_RULE);
		requireThat(rules, "rules").size().isEqualTo(1);
		String rule = read(rules.getFirst()).replaceAll("\\s+", " ");
		requireThat(rule, "rule").
			contains("Before you run it, write the launch's records with a file-writing tool into a file").
			contains("`{\"type\":\"turn\",\"prompt\":\"<task>\"}`").
			contains("`--input` takes only that records file, never a prompt file; prompt files are for the " +
				"`request-session` launcher");
	}

	/**
	 * Verifies that the bundled rule on running a harness tells the agent to run the launcher with nothing in front of
	 * it, names every option that only CAT passes as one the agent never passes, and has it start the request server
	 * once, by its absolute path, before it launches outside a nested session.
	 *
	 * @throws IOException if the rule cannot be read
	 */
	@Test
	public void runnerRuleNamesOptionsOnlyCatPasses() throws IOException
	{
		List<URL> rules = resources(HARNESS_RUNNERS_RULE);
		requireThat(rules, "rules").size().isEqualTo(1);
		String rule = read(rules.getFirst()).replaceAll("\\s+", " ");
		requireThat(rule, "rule").
			contains("as one command with nothing in front of it, such as a variable assignment, `env` or `cd`").
			contains("Outside a nested session, the launcher asks this session's request server, " +
				"`${CAT_PLUGIN_ROOT}/bin/request-server`, to start the session").
			contains("start the request server once in the background, by its absolute path").
			doesNotContain("the launcher starts the session itself").
			doesNotContain("session launcher");
		int never = rule.indexOf("Never pass ");
		requireThat(never, "never").isNotNegative();
		String refusal = rule.substring(never, rule.indexOf("the launcher refuses them", never));
		for (String option : LaunchRoute.INTERNAL_OPTIONS)
			requireThat(refusal, "refusal").contains("`" + option + "`");
	}

	/**
	 * Verifies that the bundled rule on running a harness also covers a session request made with the
	 * {@code request-session} launcher: the request takes the model and the effort the same way, and its response names
	 * the transcript whose replies the agent reads.
	 *
	 * @throws IOException if the rule cannot be read
	 */
	@Test
	public void runnerRuleCoversSessionRequests() throws IOException
	{
		List<URL> rules = resources(HARNESS_RUNNERS_RULE);
		requireThat(rules, "rules").size().isEqualTo(1);
		requireThat(read(rules.getFirst()), "rule").contains("`request-session`").
			contains("Every launch and every session request takes `--model <model>` and `--effort <effort>`").
			contains("`transcript` field");
	}

	/**
	 * Verifies that the bundled rule on running a harness tells a session inside a nested session, which no
	 * instructions of its own tell, everything it needs to request a session: which command environment variable names
	 * the {@code request-session} launcher, in which file and folder its runner states how many sessions it allows and
	 * has accepted and how deep they may nest, what each launcher's exit status means, which inputs a request refuses,
	 * which response field names the native transcripts, and that a refusal's reason names the options of the nested
	 * session's caller.
	 *
	 * @throws IOException if the rule cannot be read
	 */
	@Test
	public void runnerRuleCoversNestedRequests() throws IOException
	{
		List<URL> rules = resources(HARNESS_RUNNERS_RULE);
		requireThat(rules, "rules").size().isEqualTo(1);
		String rule = read(rules.getFirst()).replaceAll("\\s+", " ");
		requireThat(rule, "rule").
			contains("`CAT_REQUEST_SESSION` holds the absolute path of the `request-session` launcher").
			contains("`limits.json` in the `response-area/responses` folder beside the folder that " +
				"`CAT_SESSION_REQUESTS` names").
			contains("`requests_allowed`").contains("`requests_used`").
			contains("`depth_remaining`").
			contains("`2` when this nested session's runner refused the launch").
			contains("`2` when this nested session's runner refused the request, `3` when the wait ended first").
			contains("A prompt file must not be a symbolic link").contains("`session_transcripts`").
			contains("which names the options with which this nested session's caller allows").
			doesNotContain("its instructions name").doesNotContain("session's instructions name").
			doesNotContain("The runner tells it how");
	}

	/**
	 * Verifies that the bundled rule on running a harness tells an agent outside a nested session which home folder's
	 * credential a launch uses, that it names another one with {@code --home <dir>} only as its task or the user states
	 * it, that it never names a gateway's class of login, which no runner takes, and tells an agent inside a nested
	 * session that the parent runner chooses the credential, so that it passes no home.
	 *
	 * @throws IOException if the rule cannot be read
	 */
	@Test
	public void runnerRuleNamesSourceHomeOptions() throws IOException
	{
		// Requirement: R-I14
		List<URL> rules = resources(HARNESS_RUNNERS_RULE);
		requireThat(rules, "rules").size().isEqualTo(1);
		String rule = read(rules.getFirst()).replaceAll("\\s+", " ");
		requireThat(rule, "rule").doesNotContain(RetiredNames.OPTION);
		int inside = rule.indexOf("### Inside a nested session");
		int outside = rule.indexOf("### Outside a nested session");
		int conversations = rule.indexOf("### Conversations");
		requireThat(inside, "inside").isNotNegative();
		requireThat(outside, "outside").isGreaterThan(inside);
		requireThat(conversations, "conversations").isGreaterThan(outside);
		requireThat(rule.substring(inside, outside), "insideSection").
			contains("The parent runner chooses the results folder, the artifact, the limits and the credential").
			contains("`--home`").doesNotContain(RetiredNames.OPTION);
		requireThat(rule.substring(outside, conversations), "outsideSection").
			contains("`--home <dir>`").contains("`CLAUDE_CONFIG_DIR`").doesNotContain(RetiredNames.OPTION).
			doesNotContain("which kind of login the gateway bills").
			doesNotContain("is available on `PATH` and authenticated");
	}

	/**
	 * Verifies that the bundled rule on running a harness tells an agent how to hold a conversation with a new
	 * session through any launcher: to keep the launcher running with {@code --conversation <folder>}, to append its
	 * turn, interrupt and end messages to the folder's {@code to-child.jsonl}, that {@code from-child.jsonl} holds the
	 * turn-level records and {@code events.jsonl} the harness's events, to wait for a turn to end with one
	 * {@code wait-until} whose check is the reply command, to print the reply with the same command, that the
	 * {@code ended} line comes last, and that the session stops with the command. The rule keeps its guidance on a
	 * launch's records file.
	 *
	 * @throws IOException if the rule cannot be read
	 */
	@Test
	public void runnerRuleCoversConversations() throws IOException
	{
		List<URL> rules = resources(HARNESS_RUNNERS_RULE);
		requireThat(rules, "rules").size().isEqualTo(1);
		String rule = read(rules.getFirst()).replaceAll("\\s+", " ");
		requireThat(rule, "rule").contains("Pass `--conversation <folder>` to either runner launcher").
			contains("or to the `request-session` launcher in place of `--prompt` and `--wait`").
			contains("in Claude Code, as a background command").
			contains("`<folder>/to-child.jsonl`").contains("`{\"turn\": \"<prompt>\"}`").
			contains("`{\"interrupt\": true}` ends the turn in progress, and the conversation goes on").
			contains("`{\"end\": true}`").contains("`<folder>/from-child.jsonl`").
			contains("`{\"turn_end\": <n>, \"status\": \"<status>\"}`").
			contains("`<folder>/events.jsonl`").contains("never read it to find a reply").
			contains("Before you read a turn's reply").contains("`{\"ended\": \"<status>\"}`").
			contains("\"${CAT_PLUGIN_ROOT}/bin/wait-until\" --deadline 2h --check " +
				"'\"${CAT_PLUGIN_ROOT}/bin/request-session\" --reply <folder> --turn <n> --status-only'").
			contains("\"${CAT_PLUGIN_ROOT}/bin/request-session\" --reply <folder> --turn <n> ```").
			contains("The new session stops when that command stops").
			contains("name that file with `--input <file>`");
	}

	/**
	 * Verifies that the bundled rule on running a harness says, before the launcher steps, that a runner is only for a
	 * task that needs a separate, isolated session, names the kinds of task that need one, and leaves whether any
	 * other task goes to a subagent to the agent's delegation rules instead of sending every such task to one.
	 *
	 * @throws IOException if the rule cannot be read
	 */
	@Test
	public void runnerRuleStartsOnlyIsolatedSessions() throws IOException
	{
		List<URL> rules = resources(HARNESS_RUNNERS_RULE);
		requireThat(rules, "rules").size().isEqualTo(1);
		String rule = read(rules.getFirst()).replaceAll("\\s+", " ");
		int isolation = rule.indexOf("only when the task needs a separate, isolated session");
		requireThat(isolation, "isolation").isNotNegative();
		requireThat(rule.indexOf("### Launcher"), "launcher").isGreaterThan(isolation);
		requireThat(rule, "rule").contains("runs in a harness other than yours").
			contains("tests a plugin or a fresh CAT installation").contains("starts from a fresh copy of the project").
			contains("must not see this session's context").
			contains("Do not start a runner for a task that needs no isolated session; whether you delegate it to a " +
				"subagent or do it yourself follows your delegation rules").
			doesNotContain("delegate it to that subagent instead");
	}

	/**
	 * Verifies that the bundled workflow routing loads the rule before the agent starts or requests a new agent
	 * session itself, and that its condition names no harness and no launcher, and relies on no instructions that a
	 * runner adds.
	 *
	 * @throws IOException if the routing cannot be read
	 */
	@Test
	public void workflowRoutingLoadsRunnerRule() throws IOException
	{
		List<URL> routing = resources("rules/include/common/rule-routing/workflows.md");
		requireThat(routing, "routing").size().isEqualTo(1);
		String text = read(routing.getFirst()).replaceAll("\\s+", " ");
		requireThat(text, "workflows.md").
			contains("Before you start or request a new agent session yourself, for example to test a plugin or a " +
				"fresh installation in a separate session, including from inside a nested session, lazy load " +
				"`../harness-runners.md`").
			doesNotContain("claude-runner").doesNotContain("codex-runner").doesNotContain("`request-session`").
			doesNotContain("Claude Code or Codex").doesNotContain("instructions name");
	}

	/**
	 * Verifies that the always-loaded rule routing loads the workflow routing before the agent starts or requests a
	 * new agent session itself, and that its condition names no harness and no launcher.
	 *
	 * @throws IOException if the routing cannot be read
	 */
	@Test
	public void ruleRoutingNamesNewSessionTrigger() throws IOException
	{
		List<URL> routing = resources("rules/common/rule-routing.md");
		requireThat(routing, "routing").size().isEqualTo(1);
		String text = read(routing.getFirst()).replaceAll("\\s+", " ");
		requireThat(text, "rule-routing.md").
			contains("such as delegating to or messaging an agent, starting a session,").
			contains("read `../include/common/rule-routing/workflows.md`").
			doesNotContain("`claude-runner`, `codex-runner` or `request-session` launcher").
			doesNotContain("Claude Code or Codex session");
	}

	/**
	 * Verifies that the bundled rule on expensive runs starts a counting run only after every known change has landed,
	 * until then allows only checks that can find new defects, and checks free disk space before a run starts.
	 *
	 * @throws IOException if the rule cannot be read
	 */
	@Test
	public void expensiveRunsStartAfterFreeze() throws IOException
	{
		List<URL> rules = resources("rules/include/common/expensive-verification-runs.md");
		requireThat(rules, "rules").size().isEqualTo(1);
		String text = read(rules.getFirst()).replaceAll("\\s+", " ");
		requireThat(text, "expensive-verification-runs.md").
			contains("Start a run whose result counts only for the final artifact, such as an acceptance or " +
				"prompt certification run, after every change that you know of has landed and the tree is frozen").
			contains("run only checks that can find a defect that no earlier run found, such as a scenario that has " +
				"never passed, and say why the counting run waits").
			contains("Compare the free disk space with what the run will write, such as clones, build output and " +
				"logs, and free space first when it is short");
	}

	/**
	 * Verifies that the bundled delegation rule tells the parent to quote brief here-documents, set a clone's commit
	 * identity, give a delegate the identifier of the resources it owns, and copy only the evidence its checks need.
	 *
	 * @throws IOException if the rule cannot be read
	 */
	@Test
	public void delegationRuleCoversBriefAndCloneSetup() throws IOException
	{
		List<URL> rules = resources("rules/include/common/delegation.md");
		requireThat(rules, "rules").size().isEqualTo(1);
		String text = read(rules.getFirst()).replaceAll("\\s+", " ");
		requireThat(text, "delegation.md").
			contains("quote its delimiter, as in `<<'EOF'`, so that the shell does not run backticks or expand `$` " +
				"in the brief").
			contains("Set a clone's `user.name` and `user.email` to the source repository's before the delegate " +
				"commits").
			contains("the identifier of that resource in its brief, and have it use only that identifier, never the " +
				"newest resource that it finds");
		List<URL> acceptance = resources("rules/include/common/delegation/acceptance.md");
		requireThat(acceptance, "acceptance").size().isEqualTo(1);
		String acceptanceText = read(acceptance.getFirst()).replaceAll("\\s+", " ");
		requireThat(acceptanceText, "delegationAcceptance").
			contains("copy only the files that those checks read");
	}

	/**
	 * Verifies that the bundled rule on cleaning up working files tells the agent to search briefs and running work
	 * for an artifact's path before it deletes the artifact.
	 *
	 * @throws IOException if the rule cannot be read
	 */
	@Test
	public void agentCleanupSearchesReferences() throws IOException
	{
		List<URL> rules = resources("rules/include/common/temporary-resources/agent-cleanup.md");
		requireThat(rules, "rules").size().isEqualTo(1);
		String text = read(rules.getFirst()).replaceAll("\\s+", " ");
		requireThat(text, "agent-cleanup.md").
			contains("search the briefs and running work for its path before you delete it");
	}

	/**
	 * Returns the names of launchers.
	 *
	 * @param launchers the launchers
	 * @return their names
	 */
	private static Set<String> names(List<Launcher> launchers)
	{
		Set<String> names = new TreeSet<>();
		for (Launcher launcher : launchers)
			names.add(launcher.name());
		return names;
	}

	/**
	 * Returns every class path location of a resource.
	 *
	 * @param name the resource's name
	 * @return the locations
	 * @throws IOException if the class path cannot be read
	 */
	private static List<URL> resources(String name) throws IOException
	{
		return new ArrayList<>(Collections.list(RunnerLaunchersTest.class.getClassLoader().getResources(name)));
	}

	/**
	 * Reads a resource.
	 *
	 * @param resource the resource's location
	 * @return its content
	 * @throws IOException if it cannot be read
	 */
	private static String read(URL resource) throws IOException
	{
		try (InputStream in = resource.openStream())
		{
			return new String(in.readAllBytes(), UTF_8);
		}
	}
}
