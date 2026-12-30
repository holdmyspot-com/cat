package com.holdmyspot.cat.distribution.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.distribution.test.RuleRoutingText.Route;
import org.testng.annotations.Test;

/**
 * Tests the structure of the bundled rule routing: the eager index holds only area entries, each area entry names one
 * area index, every routed rule file is reachable from the eager index through an area index, and no trigger of a rule
 * file is written twice.
 */
public final class RuleRoutingStructureTest
{
	/**
	 * The rule files that each hold guidance for one decision, relative to the bundled {@code rules} directory. Each of
	 * them must be reachable from the eager index, because no other path delivers it.
	 */
	static final List<String> ROUTED_RULES = List.of(
		"include/class-design.md", "include/class-design/constructor-parameters.md",
		"include/common/actionable-documentation.md", "include/common/agent-handoffs.md",
		"include/common/auto-approval.md", "include/common/background-commands.md",
		"include/common/backward-design.md", "include/common/boolean-negation.md",
		"include/common/bounded-input-memory.md", "include/common/build-caching.md",
		"include/common/build-verification.md", "include/common/build-workflow.md",
		"include/common/cat-update/replaced-plugin-paths.md", "include/common/check-assumptions.md",
		"include/common/ci-debugging.md", "include/common/cli-output.md",
		"include/common/commit-messages.md", "include/common/consistent-parameters.md",
		"include/common/consistent-terminology.md", "include/common/constants.md",
		"include/common/construction-failure-cleanup.md", "include/common/contract-design.md",
		"include/common/contract-retirement.md", "include/common/cost-estimates.md",
		"include/common/credential-copies.md", "include/common/delegation.md",
		"include/common/delegation/acceptance.md", "include/common/design-feasibility.md",
		"include/common/design-quality.md", "include/common/diagnostic-runs.md",
		"include/common/diagnostic-suppression.md", "include/common/distinguishing-causes.md",
		"include/common/environment.md", "include/common/error-handling.md", "include/common/evidence-size.md",
		"include/common/execution-lifecycle.md", "include/common/expensive-verification-runs.md",
		"include/common/external-waits.md", "include/common/external-workarounds.md",
		"include/common/failure-prevention.md", "include/common/failure-regression-promotion.md",
		"include/common/field-initialization.md", "include/common/flaky-tests.md",
		"include/common/fragile-hosted-builds.md", "include/common/git-history-scope.md",
		"include/common/git-identity.md", "include/common/harness-runners.md", "include/common/idempotency.md",
		"include/common/identifier-naming.md", "include/common/implementation-planning.md",
		"include/common/install-running-work.md", "include/common/launcher-environment.md",
		"include/common/limitations-and-workarounds.md", "include/common/local-variable-types.md",
		"include/common/log-content.md", "include/common/lost-context.md",
		"include/common/method-chain-layout.md", "include/common/minimal-grants.md", "include/common/money.md",
		"include/common/monotonic-progress.md", "include/common/named-conditions.md",
		"include/common/numeric-precision.md", "include/common/operator-precedence.md",
		"include/common/parameter-validation.md", "include/common/performance-changes.md",
		"include/common/persisted-paths.md", "include/common/persistent-guidance-placement.md",
		"include/common/planning-references.md", "include/common/prefer-reuse.md",
		"include/common/preserve-required-distinctions.md", "include/common/process-command-lines.md",
		"include/common/progress-reporting.md", "include/common/prompt-prerequisites.md",
		"include/common/prompt-vs-cli.md",
		"include/common/publishing-workflows.md", "include/common/range-parameters.md",
		"include/common/reflection.md", "include/common/remote-runner-testing.md",
		"include/common/requirement-coverage.md", "include/common/rule-organization.md",
		"include/common/rules-own-tool-requirements.md", "include/common/run-comparisons.md",
		"include/common/run-comparisons/failure-baseline.md", "include/common/runner-disk-space.md",
		"include/common/runner-memory.md", "include/common/sandbox-placeholders.md",
		"include/common/semantic-blank-lines.md", "include/common/shard-coverage.md",
		"include/common/skill-interruption-reporting.md", "include/common/tdd.md",
		"include/common/temporary-resources.md", "include/common/temporary-resources/agent-cleanup.md",
		"include/common/terminal-turn-errors.md", "include/common/testing.md",
		"include/common/type-organization.md", "include/common/upstream-fallbacks.md",
		"include/common/user-run-commands.md", "include/common/user-timezone.md",
		"include/common/workflow-error-reporting.md", "include/common/write-clearly.md",
		"include/common/write-clearly/change-claims.md", "include/common/write-clearly/explanations.md",
		"include/common/write-clearly/naming.md", "include/common/write-clearly/questions.md",
		"include/common/write-clearly/related-terms.md", "include/common/write-clearly/replies.md",
		"include/common/write-clearly/unexpected-result.md", "include/common/write-clearly/value-labels.md",
		"include/documentation/declared-values.md", "include/documentation/interface-contracts.md",
		"include/documentation/source-comments.md", "include/documentation/standalone-documents.md",
		"include/java/standard-apis.md");
	/**
	 * The rules that hold CAT's own procedures, such as committing, updating CAT or reviewing a change's code flow,
	 * relative to the bundled {@code rules} directory. Each of them stays reachable from the eager index.
	 */
	private static final List<String> PROCEDURE_RULES = List.of(
		"include/common/git-amend.md", "include/common/git-commit.md", "include/common/git-merge-linear.md",
		"include/common/git-rebase.md", "include/common/git-rewrite-history.md", "include/common/git-squash.md",
		"include/common/cat-help.md", "include/common/cat-update.md", "include/common/cat-uninstall.md",
		"include/common/sandbox-status.md", "include/common/prompt-optimizer.md",
		"include/common/code-flow-review.md", "include/common/question-plan.md",
		"include/common/remote-runner-session.md");
	/**
	 * Phrases that belong to the condition of one route, so that an area entry must not repeat them.
	 */
	private static final List<String> ROUTE_QUALIFIERS = List.of(
		"too large to read in one tool output", "longer than the shell", "default time limit",
		"that the project does not ship", "whatever the task is called", "release step", "concurrently or one after",
		"WORKAROUND", "many minutes", "shared capacity", "write set", "approval reviewer", "negation",
		"absolute path", "idempoten", "calculates money");
	/**
	 * The most bytes that one area entry may take.
	 */
	private static final int MAX_ENTRY_BYTES = 1_500;
	/**
	 * The most characters that one line of a routing file may take, counting a tab as two.
	 */
	private static final int MAX_LINE_WIDTH = 120;

	/**
	 * Matches a rule file that another rule file names or includes, relative to its own directory.
	 */
	private static final Pattern RULE_REFERENCE = Pattern.compile("(?:`|cat:include )([^`$\\s]+\\.md)");

	/**
	 * Matches a character that no bundled file's name holds, as a placeholder such as {@code <path>.md} and a pattern
	 * such as {@code *.md} do.
	 */
	private static final Pattern NOT_IN_FILE_NAME = Pattern.compile("[<>:\"|?*]");

	/** Creates a test instance. */
	public RuleRoutingStructureTest()
	{
	}

	/**
	 * Verifies that every rule file that a route named before the restructuring, and every rule that holds one of
	 * CAT's procedures, is reachable from the eager index through an area entry and the area index that it names.
	 *
	 * @throws IOException        if the bundled rules cannot be read
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	@Test
	public void everyRoutedRuleIsReachable() throws IOException, URISyntaxException
	{
		// Requirement: R-I137
		// Requirement: R-I215
		// Requirement: R-I265
		RuleRoutingText text = RuleRoutingText.load();
		Set<String> reachable = new LinkedHashSet<>();
		for (String index : text.entryIndexes())
		{
			if (text.areaRoutes.containsKey(index))
			{
				for (Route route : text.areaRoutes.get(index))
					reachable.addAll(route.targets());
			}
		}
		List<String> unreachable = new ArrayList<>();
		List<String> required = new ArrayList<>(ROUTED_RULES);
		required.addAll(PROCEDURE_RULES);
		for (String rule : required)
		{
			if (!reachable.contains(rule))
				unreachable.add(rule);
		}
		requireThat(unreachable, "unreachable").isEmpty();
	}

	/**
	 * Verifies that the rule on a user's decisions is reachable from the eagerly loaded rules.
	 *
	 * @throws IOException        if the bundled rules cannot be read
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	@Test
	public void userDecisionRuleIsReachable() throws IOException, URISyntaxException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path rules = cleanup.add(Files.createTempDirectory("cat-question-rules-")).resolve("rules");
			BundledRules.copy(rules);
			Set<String> reachable = new LinkedHashSet<>();
			Deque<String> pending = new ArrayDeque<>();
			try (Stream<Path> eager = Files.list(rules.resolve("common")))
			{
				eager.forEach(file -> pending.add("common/" + file.getFileName()));
			}
			while (!pending.isEmpty())
			{
				String file = pending.removeFirst();
				Matcher matcher = RULE_REFERENCE.matcher(Files.readString(rules.resolve(file)));
				while (matcher.find())
				{
					String reference = matcher.group(1);
					// Such a reference names no file, and Windows cannot parse it as a path
					if (NOT_IN_FILE_NAME.matcher(reference).find())
						continue;
					String target = RuleRoutingText.resolve(file.substring(0, file.lastIndexOf('/')), reference);
					if (Files.isRegularFile(rules.resolve(target)) && reachable.add(target))
						pending.add(target);
				}
			}
			requireThat(reachable, "reachable").contains("include/common/user-decisions.md");
		}
	}

	/**
	 * Verifies that each area entry names exactly one rule file, which is an area index, and that each area index is
	 * named by exactly one entry.
	 *
	 * @throws IOException        if the bundled rules cannot be read
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	@Test
	public void eachAreaNamesOneIndex() throws IOException, URISyntaxException
	{
		// Requirement: R-I136
		// Requirement: R-I137
		RuleRoutingText text = RuleRoutingText.load();
		Map<String, Integer> entriesPerIndex = new LinkedHashMap<>();
		for (String index : text.areaRoutes.keySet())
			entriesPerIndex.put(RuleRoutingText.area(index), 0);
		List<String> problems = new ArrayList<>();
		for (String entry : text.entries)
		{
			Set<String> targets = RuleRoutingText.ruleFilesNamedBy("common", entry);
			if (targets.size() != 1)
				problems.add("names " + targets.size() + " rule files: " + entry);
			for (String target : targets)
			{
				if (entriesPerIndex.containsKey(target))
					entriesPerIndex.merge(target, 1, Integer::sum);
				else
					problems.add("names a file that is no area index: " + target);
			}
		}
		for (Map.Entry<String, Integer> index : entriesPerIndex.entrySet())
		{
			if (index.getValue() != 1)
				problems.add(index.getKey() + " is named by " + index.getValue() + " entries");
		}
		requireThat(problems, "problems").isEmpty();
	}

	/**
	 * Verifies that no two routes to the same rule files have one trigger, whether their texts are identical or share
	 * their prose.
	 *
	 * @throws IOException        if the bundled rules cannot be read
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	@Test
	public void noTriggerIsWrittenTwice() throws IOException, URISyntaxException
	{
		// Requirement: R-I139
		RuleRoutingText text = RuleRoutingText.load();
		List<Route> routes = text.allRoutes();
		List<String> repeats = new ArrayList<>();
		for (int i = 0; i < routes.size(); ++i)
		{
			Route first = routes.get(i);
			for (int j = i + 1; j < routes.size(); ++j)
			{
				Route second = routes.get(j);
				if (!first.targets().equals(second.targets()))
					continue;
				if (first.text().equals(second.text()) || RuleRoutingText.shareProse(first, second))
					repeats.add(first.file() + " and " + second.file() + ": " + first.targets());
			}
		}
		requireThat(repeats, "triggersWrittenTwice").isEmpty();
	}

	/**
	 * Verifies that no route repeats the trigger of a route that names other rule files, so that each trigger is written
	 * in one route with every rule that it selects.
	 *
	 * @throws IOException        if the bundled rules cannot be read
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	@Test
	public void noRouteRepeatsAnotherRoutesTrigger() throws IOException, URISyntaxException
	{
		// Requirement: R-I136
		RuleRoutingText text = RuleRoutingText.load();
		List<Route> routes = text.allRoutes();
		List<String> repeats = new ArrayList<>();
		for (int i = 0; i < routes.size(); ++i)
		{
			Route first = routes.get(i);
			for (int j = i + 1; j < routes.size(); ++j)
			{
				Route second = routes.get(j);
				if (first.file().equals(second.file()) || first.targets().equals(second.targets()))
					continue;
				if (RuleRoutingText.shareProse(first, second))
					repeats.add(first.file() + " and " + second.file() + ": " + first.targets() + " and " +
						second.targets());
			}
		}
		requireThat(repeats, "routesThatRepeatAnotherTrigger").isEmpty();
	}

	/**
	 * Verifies that only an area entry of the eager index names a rule file, so that the eager index routes to no rule
	 * itself.
	 *
	 * @throws IOException        if the bundled rules cannot be read
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	@Test
	public void topLevelHoldsOnlyAreas() throws IOException, URISyntaxException
	{
		// Requirement: R-I136
		RuleRoutingText text = RuleRoutingText.load();
		requireThat(text.eagerRoutes, "eagerRoutes").isEmpty();
	}

	/**
	 * Verifies that there are few area entries, that each is short and repeats no phrase that belongs to one route, and
	 * that the paragraph that introduces them states when to name the areas of an action and when to read their indexes.
	 *
	 * @throws IOException        if the bundled rules cannot be read
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	@Test
	public void areaEntriesCarryNoRouteDetail() throws IOException, URISyntaxException
	{
		// Requirement: R-I136
		// Requirement: R-I215
		// Requirement: R-I265
		RuleRoutingText text = RuleRoutingText.load();
		requireThat(text.entries.size(), "entries.size()").isBetween(5, true, 10, true);
		List<String> problems = new ArrayList<>();
		for (String entry : text.entries)
		{
			if (entry.getBytes(UTF_8).length > MAX_ENTRY_BYTES)
				problems.add("longer than " + MAX_ENTRY_BYTES + " bytes: " + entry);
			for (String qualifier : ROUTE_QUALIFIERS)
			{
				if (entry.contains(qualifier))
					problems.add("repeats the route qualifier '" + qualifier + "': " + entry);
			}
		}
		requireThat(problems, "entryProblems").isEmpty();
		String eager = RuleRoutingText.collapse(text.eagerText);
		requireThat(eager, "eager").
			contains("Name the areas of your next action before each action, and again when a message or a result " +
				"arrives.").
			contains("The first time an area applies in this conversation, read its index before the action").
			contains("One action can be in several areas: read the index of each.");
	}

	/**
	 * Verifies that the failure entry says what counts as a failure, and that a route that must fire before any
	 * failure exists is reachable by an action.
	 *
	 * @throws IOException        if the bundled rules cannot be read
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	@Test
	public void failureEntryDefinesFailure() throws IOException, URISyntaxException
	{
		// Requirement: R-I140
		RuleRoutingText text = RuleRoutingText.load();
		String failureEntry = null;
		for (String entry : text.entries)
		{
			if (entry.contains("rule-routing/failures.md"))
				failureEntry = entry;
		}
		requireThat(failureEntry, "failureEntry").isNotNull();
		requireThat(failureEntry, "failureEntry").
			contains("failure").contains("warning").contains("finding").contains("refusal").
			contains("apparent limitation").contains("scope violation").contains("misapplied instruction").
			contains("rejected output").contains("skipped gate");
		List<Route> writeSet = text.areaRoutesTo("commands.md", "include/common/failure-prevention.md");
		requireThat(writeSet.stream().anyMatch(r -> r.text().contains("write set")), "writeSetRoute").isTrue();
		List<Route> relax = text.areaRoutesTo("changes.md", "include/common/diagnostic-suppression.md");
		requireThat(relax.stream().anyMatch(r -> r.text().contains("relaxing a check")), "relaxRoute").isTrue();
		requireThat(text.areaRoutesTo("code.md", "include/common/error-handling.md").size(), "codeErrorHandling").
			isEqualTo(1);
	}

	/**
	 * Verifies that writing a patch to another project's code reaches the external-workaround rule from the index for
	 * source code, so that an agent reads it while writing the patch, not only after a failure.
	 *
	 * @throws IOException        if the bundled rules cannot be copied
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	@Test
	public void patchingAnotherProjectIsReachedFromCode() throws IOException, URISyntaxException
	{
		// Requirement: R-I140
		RuleRoutingText text = RuleRoutingText.load();
		List<Route> code = text.areaRoutesTo("code.md", "include/common/external-workarounds.md");
		String clause = "When writing a local patch or workaround to another project's code, including an edit to a " +
			"vendored copy that this project keeps of a library, or updating a dependency or upstream base that such " +
			"a patch targets, lazy load";
		requireThat(code.stream().anyMatch(r -> r.text().startsWith(clause)), "codeHasPatchRoute").isTrue();
	}

	/**
	 * Verifies that the area entry for agents and work names no end of a turn, so that it does not fire on every turn.
	 *
	 * @throws IOException        if the bundled rules cannot be read
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	@Test
	public void delegatingEntryExcludesFinishingATurn() throws IOException, URISyntaxException
	{
		// Requirement: R-I136
		RuleRoutingText text = RuleRoutingText.load();
		String entry = null;
		for (String candidate : text.entries)
		{
			if (candidate.contains("rule-routing/workflows.md"))
				entry = candidate;
		}
		requireThat(entry, "delegatingEntry").isNotNull();
		requireThat(entry, "delegatingEntry").doesNotContain("final reply").doesNotContain("hand back");
	}

	/**
	 * Verifies that the clause about an upstream fix for a defect that a workaround marker names is its own condition
	 * of the route, as in the failure index, wherever it appears.
	 *
	 * @throws IOException        if the bundled rules cannot be read
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	@Test
	public void upstreamFixClauseIsItsOwnCondition() throws IOException, URISyntaxException
	{
		// Requirement: R-I141
		RuleRoutingText text = RuleRoutingText.load();
		Pattern well = Pattern.compile("adopting an upstream fix for a defect that a `WORKAROUND:` marker names");
		List<String> files = new ArrayList<>(List.of(RuleRoutingText.collapse(text.eagerText)));
		for (String area : text.areaText.values())
			files.add(RuleRoutingText.collapse(area));
		for (String file : files)
		{
			Matcher matcher = Pattern.compile("a `WORKAROUND:` marker names").matcher(file);
			while (matcher.find())
			{
				int start = Math.max(0, matcher.start() - "adopting an upstream fix for a defect that ".length());
				String before = file.substring(start, matcher.end());
				requireThat(well.matcher(before).find(), "wellFormedClause").isTrue();
			}
		}
	}

	/**
	 * Verifies that the command index reaches the rule on background commands by one route that names each moment at
	 * which a command starts to run unattended: any other command started in the background, a command that may outlast
	 * the shell tool's default time limit, and a command that the harness moves into the background.
	 *
	 * @throws IOException        if the bundled rules cannot be read
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	@Test
	public void backgroundCommandsAreReachedAtEachStart() throws IOException, URISyntaxException
	{
		// Requirement: R-I141
		RuleRoutingText text = RuleRoutingText.load();
		List<Route> routes = text.areaRoutesTo("commands.md", "include/common/background-commands.md");
		requireThat(routes.size(), "routes.size()").isEqualTo(1);
		requireThat(routes.getFirst().text(), "route").
			contains("Before you start any other command in the background,").
			contains("before you start a command that may take longer than the shell tool's default time limit,").
			contains("moves a running command into the background");
	}

	/**
	 * Verifies that a route that names a hand-back or final reply as a moment for the background-command rule or for
	 * the cleanup rule also names the state that the moment depends on, so that the moment alone does not load them.
	 *
	 * @throws IOException        if the bundled rules cannot be read
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	@Test
	public void finalReplyMomentHasItsCondition() throws IOException, URISyntaxException
	{
		// Requirement: R-I141
		RuleRoutingText text = RuleRoutingText.load();
		Map<String, String> conditions = Map.of(
			"include/common/background-commands.md", "while a command you started",
			"include/common/temporary-resources/agent-cleanup.md", "while you hold");
		for (Map.Entry<String, String> condition : conditions.entrySet())
		{
			List<Route> routes = new ArrayList<>();
			for (Route route : text.allRoutes())
			{
				if (route.targets().contains(condition.getKey()))
					routes.add(route);
			}
			requireThat(routes.isEmpty(), "noRouteTo(" + condition.getKey() + ")").isFalse();
			for (Route route : routes)
			{
				if (route.text().contains("final reply"))
					requireThat(route.text(), route.file()).contains(condition.getValue());
			}
		}
	}

	/**
	 * Verifies that the area indexes route to the rules on expensive verification runs, planning references and flaky
	 * tests, and that the flaky-test rule has one route.
	 *
	 * @throws IOException        if the bundled rules cannot be read
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	@Test
	public void flakyPlanAndCostlyRunRulesAreRouted() throws IOException, URISyntaxException
	{
		// Requirement: R-I141
		RuleRoutingText text = RuleRoutingText.load();
		List<Route> expensiveRuns = text.areaRoutesTo("tests-and-builds.md",
			"include/common/expensive-verification-runs.md");
		requireThat(expensiveRuns, "expensiveRunRoutes").isNotEmpty();
		List<Route> planning = text.areaRoutesTo("changes.md", "include/common/planning-references.md");
		requireThat(planning, "planningRoutes").isNotEmpty();
		List<Route> flaky = text.areaRoutesTo("tests-and-builds.md", "include/common/flaky-tests.md");
		requireThat(flaky.size(), "flaky.size()").isEqualTo(1);
	}

	/**
	 * Verifies that routes that name one rule file for one trigger are one paragraph: the approval route with the
	 * sandbox start error, the failure-prevention route with the retry condition, the failure-baseline route, and the
	 * check-assumptions routes for reader-facing claims and for operations on files.
	 *
	 * @throws IOException        if the bundled rules cannot be read
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	@Test
	public void routesToOneRuleWithOneTriggerAreMerged() throws IOException, URISyntaxException
	{
		// Requirement: R-I141
		RuleRoutingText text = RuleRoutingText.load();
		List<Route> approval = text.areaRoutesTo("commands.md", "include/common/auto-approval.md");
		requireThat(approval.size(), "approval.size()").isEqualTo(1);
		requireThat(approval.getFirst().text(), "approvalRoute").contains("approval reviewer").
			contains("bwrap: Can't get type of source");
		List<Route> claims = text.areaRoutesTo("writing.md", "include/common/check-assumptions.md");
		requireThat(claims.size(), "claims.size()").isEqualTo(1);
		requireThat(claims.getFirst().text(), "claimsRoute").
			contains("reports a tool, skill, subagent, command, test, or investigation as completed, failed, or " +
				"unavailable").
			contains("a task-supplied result is still a reported claim").
			contains("before drafting an answer to a user question");
		List<Route> operations = text.areaRoutesTo("commands.md", "include/common/check-assumptions.md");
		requireThat(operations.size(), "operations.size()").isEqualTo(1);
		requireThat(operations.getFirst().text(), "operationsRoute").
			contains("before directly operating on a named artifact");
		List<Route> prevention = text.areaRoutesTo("failures.md", "include/common/failure-prevention.md");
		List<Route> retry = prevention.stream().
			filter(r -> r.text().contains("retry, resume, continue, restart or rerun")).
			toList();
		requireThat(retry.size(), "retry.size()").isEqualTo(1);
		requireThat(retry.getFirst().text(), "retryRoute").
			contains("When analyzing a reported or newly observed unexpected failure").
			contains("as a negative test does");
		List<Route> baseline = text.areaRoutesTo("failures.md", "include/common/run-comparisons/failure-baseline.md");
		requireThat(baseline.size(), "baseline.size()").isEqualTo(1);
		requireThat(baseline.getFirst().text(), "baselineRoute").
			contains("before you say or act on whether the change caused it").
			contains("accept a failure as a baseline entry");
	}

	/**
	 * Verifies that the command index sends an agent that is about to state or act on what a file that the user named
	 * holds, or to set aside the user's explicit answer about it, to the rule on checking assumptions, and that the
	 * writing index sends an agent to it before the agent states that a file exists.
	 *
	 * @throws IOException        if the bundled rules cannot be read
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	@Test
	public void namedFileContentReachesCheckAssumptions() throws IOException, URISyntaxException
	{
		// Requirement: R-I141
		RuleRoutingText text = RuleRoutingText.load();
		List<Route> operations = text.areaRoutesTo("commands.md", "include/common/check-assumptions.md");
		requireThat(operations.size(), "operations.size()").isEqualTo(1);
		requireThat(operations.getFirst().text(), "operationsRoute").
			contains("before stating or acting on what a file or other artifact that the user named holds or is, " +
				"such as its content, format, type or validity, or setting aside the user's explicit answer about it");
		List<Route> claims = text.areaRoutesTo("writing.md", "include/common/check-assumptions.md");
		requireThat(claims.size(), "claims.size()").isEqualTo(1);
		requireThat(claims.getFirst().text(), "claimsRoute").
			contains("before stating to the user as fact that a file exists or that an account, plan or product " +
				"feature is available");
	}

	/**
	 * Verifies that no line of a routing file is wider than the limit.
	 *
	 * @throws IOException        if the bundled rules cannot be read
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	@Test
	public void routingLinesFitTheWidthLimit() throws IOException, URISyntaxException
	{
		// Requirement: R-I141
		RuleRoutingText text = RuleRoutingText.load();
		Map<String, String> files = new LinkedHashMap<>(text.areaText);
		files.put("rule-routing.md", text.eagerText);
		List<String> tooWide = new ArrayList<>();
		for (Map.Entry<String, String> file : files.entrySet())
		{
			int number = 0;
			for (String line : file.getValue().split("\\R"))
			{
				++number;
				int width = line.replace("\t", "\t\t").length();
				if (width > MAX_LINE_WIDTH)
					tooWide.add(file.getKey() + ":" + number + " is " + width + " wide");
			}
		}
		requireThat(tooWide, "linesTooWide").isEmpty();
	}
}
