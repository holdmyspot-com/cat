package com.holdmyspot.cat.distribution.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import java.io.IOException;
import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import com.holdmyspot.cat.distribution.test.RuleRoutingText.Route;
import org.testng.annotations.Test;

/**
 * Tests the structure of the bundled rule routing: the eager index names kinds of next action and routes the rest
 * directly, each area index holds the triggers of its kinds, every routed rule file is reachable from the eager index,
 * and a route that serves more than one kind keeps one trigger text.
 */
public final class RuleRoutingStructureTest
{
	/**
	 * The rule files that some route named before the eager index named kinds of action, relative to the bundled
	 * {@code rules} directory. Each of them stays reachable from the eager index.
	 */
	static final List<String> ROUTED_RULES = List.of(
		"include/class-design.md", "include/class-design/constructor-parameters.md",
		"include/common/actionable-documentation.md", "include/common/agent-handoffs.md",
		"include/common/auto-approval.md", "include/common/background-commands.md",
		"include/common/backward-design.md", "include/common/boolean-negation.md",
		"include/common/bounded-input-memory.md", "include/common/build-caching.md",
		"include/common/build-verification.md", "include/common/build-workflow.md",
		"include/common/check-assumptions.md", "include/common/ci-debugging.md", "include/common/cli-output.md",
		"include/common/commit-messages.md", "include/common/consistent-parameters.md",
		"include/common/consistent-terminology.md", "include/common/constants.md",
		"include/common/construction-failure-cleanup.md", "include/common/contract-design.md",
		"include/common/contract-retirement.md", "include/common/cost-estimates.md",
		"include/common/credential-copies.md", "include/common/delegation.md",
		"include/common/delegation/acceptance.md", "include/common/delegation/agent-types.md",
		"include/common/design-feasibility.md",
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
		"include/common/prompt-prerequisites.md", "include/common/prompt-vs-cli.md",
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
	 * The rule files whose decision no single action shows, or that apply to any reply, relative to the bundled
	 * {@code rules} directory. The eager index routes each of them directly.
	 */
	private static final List<String> DIRECT_RULES = List.of(
		"include/common/prefer-reuse.md", "include/common/lost-context.md", "include/common/cost-estimates.md",
		"include/common/preserve-required-distinctions.md", "include/common/consistent-terminology.md",
		"include/common/write-clearly/unexpected-result.md", "include/common/write-clearly.md",
		"include/common/write-clearly/naming.md", "include/common/write-clearly/replies.md",
		"include/common/check-assumptions.md", "include/common/write-clearly/explanations.md",
		"include/common/write-clearly/change-claims.md", "include/common/write-clearly/questions.md",
		"include/common/write-clearly/value-labels.md", "include/common/write-clearly/related-terms.md",
		"include/common/evidence-size.md", "include/common/backward-design.md", "include/common/design-quality.md",
		"include/common/prompt-vs-cli.md", "include/common/requirement-coverage.md",
		"include/common/run-comparisons.md", "include/common/terminal-turn-errors.md",
		"include/common/persistent-guidance-placement.md",
		"include/common/user-timezone.md", "include/common/execution-lifecycle.md",
		"include/common/process-command-lines.md", "include/common/credential-copies.md",
		"include/common/auto-approval.md", "include/common/user-run-commands.md");
	/**
	 * The rule files whose trigger is a state of the conversation, such as a planning document that describes the
	 * work or a path that another agent returned, rather than the kind of the next action, relative to the bundled
	 * {@code rules} directory. The eager index routes each of them directly and no area index repeats the route.
	 */
	private static final List<String> STATE_RULES = List.of(
		"include/common/planning-references.md", "include/common/constants.md", "include/common/build-verification.md",
		"include/common/sandbox-placeholders.md", "include/common/skill-interruption-reporting.md",
		"include/common/agent-handoffs.md", "include/common/temporary-resources/agent-cleanup.md",
		"include/common/background-commands.md", "include/common/expensive-verification-runs.md",
		"include/common/delegation/acceptance.md");
	/**
	 * Qualifiers that belong to one route, so that a class entry must not repeat them.
	 */
	private static final List<String> ROUTE_QUALIFIERS = List.of(
		"too large to read in one tool output", "longer than the shell", "default time limit",
		"that the project does not ship", "whatever the task is called", "release step", "concurrently or one after",
		"WORKAROUND", "many minutes", "shared capacity", "write set", "approval reviewer", "negation",
		"absolute path", "idempoten", "money");
	/**
	 * The most bytes that one class entry may take.
	 */
	private static final int MAX_ENTRY_BYTES = 1_500;
	/**
	 * The most characters that one line of a routing file may take, counting a tab as two.
	 */
	private static final int MAX_LINE_WIDTH = 120;

	/** Creates a test instance. */
	public RuleRoutingStructureTest()
	{
	}

	/**
	 * Verifies that every rule file that a route named before the restructuring, and every rule that holds one of
	 * CAT's procedures, is reachable from the eager index, through a direct route or through a class entry and the area
	 * index that it names.
	 *
	 * @throws IOException        if the bundled rules cannot be read
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	@Test
	public void everyRoutedRuleIsReachable() throws IOException, URISyntaxException
	{
		// Requirement: R-I137
		// Requirement: R-I215
		RuleRoutingText text = RuleRoutingText.load();
		Set<String> reachable = new LinkedHashSet<>(text.directTargets());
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
	 * Verifies that every area index is named by a class entry, and that every index that a class entry names exists.
	 *
	 * @throws IOException        if the bundled rules cannot be read
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	@Test
	public void everyAreaIndexHasAClassEntry() throws IOException, URISyntaxException
	{
		// Requirement: R-I137
		RuleRoutingText text = RuleRoutingText.load();
		Set<String> named = text.entryIndexes();
		List<String> unnamed = new ArrayList<>(text.areaRoutes.keySet());
		unnamed.removeAll(named);
		requireThat(unnamed, "indexesWithoutClassEntry").isEmpty();
		List<String> missing = new ArrayList<>(named);
		missing.removeAll(text.areaRoutes.keySet());
		requireThat(missing, "namedIndexesThatDoNotExist").isEmpty();
	}

	/**
	 * Verifies that the rules that apply to any reply, and those whose decision no single action shows, are routed
	 * directly, and that no area index repeats the route of a state rule.
	 *
	 * @throws IOException        if the bundled rules cannot be read
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	@Test
	public void replyAndStateRoutesStayDirect() throws IOException, URISyntaxException
	{
		// Requirement: R-I138
		RuleRoutingText text = RuleRoutingText.load();
		Set<String> direct = text.directTargets();
		List<String> notDirect = new ArrayList<>();
		for (String rule : DIRECT_RULES)
		{
			if (!direct.contains(rule))
				notDirect.add(rule);
		}
		for (String rule : STATE_RULES)
		{
			if (!direct.contains(rule))
				notDirect.add(rule);
		}
		requireThat(notDirect, "notDirect").isEmpty();
		Set<String> inAreas = text.areaTargets();
		List<String> repeated = new ArrayList<>();
		for (String rule : STATE_RULES)
		{
			if (inAreas.contains(rule))
				repeated.add(rule);
		}
		for (String rule : DIRECT_RULES)
		{
			if (rule.contains("write-clearly") && inAreas.contains(rule))
				repeated.add(rule);
		}
		requireThat(repeated, "directRulesRepeatedInAnAreaIndex").isEmpty();
	}

	/**
	 * Verifies that routes that name the same rule files and share their prose are identical, wherever they appear.
	 *
	 * @throws IOException        if the bundled rules cannot be read
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	@Test
	public void duplicatedRoutesKeepIdenticalTriggers() throws IOException, URISyntaxException
	{
		// Requirement: R-I139
		RuleRoutingText text = RuleRoutingText.load();
		List<Route> routes = text.allRoutes();
		List<String> drifted = new ArrayList<>();
		for (int i = 0; i < routes.size(); ++i)
		{
			Route first = routes.get(i);
			for (int j = i + 1; j < routes.size(); ++j)
			{
				Route second = routes.get(j);
				if (first.file().equals(second.file()) || !first.targets().equals(second.targets()))
					continue;
				if (RuleRoutingText.shareProse(first, second) && !first.text().equals(second.text()))
					drifted.add(first.file() + " and " + second.file() + ": " + first.targets());
			}
		}
		requireThat(drifted, "copiesWithDifferentTriggers").isEmpty();
	}

	/**
	 * Verifies that no route repeats the trigger of a route that names other rule files, so that no eager route
	 * covers the trigger of the area routes behind it.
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
	 * Verifies that the eager index holds no pointer: no paragraph that is not a class entry names an area index.
	 *
	 * @throws IOException        if the bundled rules cannot be read
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	@Test
	public void eagerIndexHoldsNoPointerRoute() throws IOException, URISyntaxException
	{
		// Requirement: R-I136
		RuleRoutingText text = RuleRoutingText.load();
		List<String> pointers = new ArrayList<>();
		for (Route route : text.eagerRoutes)
		{
			for (String target : route.targets())
			{
				if (target.startsWith(RuleRoutingText.AREA_DIRECTORY + "/"))
					pointers.add(target);
			}
		}
		requireThat(pointers, "pointerRoutes").isEmpty();
	}

	/**
	 * Verifies that the class entries name kinds of action, stay short, and repeat no qualifier that belongs to one
	 * route, and that the paragraph that introduces them states how to choose a kind.
	 *
	 * @throws IOException        if the bundled rules cannot be read
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	@Test
	public void classEntriesNameKindsOnly() throws IOException, URISyntaxException
	{
		// Requirement: R-I136
		// Requirement: R-I215
		RuleRoutingText text = RuleRoutingText.load();
		requireThat(text.entries.size(), "entries.size()").isBetween(5, true, 8, true);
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
			contains("name the next action's kind before each action").
			contains("the first time a kind arises in this conversation, read its index before the action").
			contains("one action can be several kinds");
	}

	/**
	 * Verifies that the routes for text that the agent writes for the user stay direct routes and are not reached
	 * through a class entry or an area index, because they apply to every reply.
	 *
	 * @throws IOException        if the bundled rules cannot be read
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	@Test
	public void writingForTheUserIsNotAClassEntry() throws IOException, URISyntaxException
	{
		// Requirement: R-I138
		RuleRoutingText text = RuleRoutingText.load();
		requireThat(text.entries.isEmpty(), "entries.isEmpty()").isFalse();
		requireThat(text.directTargets(), "directTargets").contains("include/common/write-clearly/replies.md");
		for (Route route : text.allRoutes())
		{
			if (route.file().startsWith(RuleRoutingText.AREA_DIRECTORY + "/"))
			{
				for (String target : route.targets())
					requireThat(target, "areaTarget").doesNotContain("write-clearly");
			}
		}
		for (String entry : text.entries)
			requireThat(entry, "entry").doesNotContain("write-clearly");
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
		List<Route> writeSet = text.directRoutesTo("include/common/failure-prevention.md");
		requireThat(writeSet.stream().anyMatch(r -> r.text().contains("write set")), "directWriteSetRoute").isTrue();
		for (String index : List.of("code.md", "builds.md", "tests.md"))
		{
			List<Route> relax = text.areaRoutesTo(index, "include/common/diagnostic-suppression.md");
			requireThat(relax.stream().anyMatch(r -> r.text().contains("relaxing a check")), index + "RelaxRoute").
				isTrue();
		}
		requireThat(text.areaRoutesTo("code.md", "include/common/error-handling.md").size(), "codeErrorHandling").
			isEqualTo(1);
	}

	/**
	 * Verifies that writing a patch to another project's code reaches the external-workaround rule from the index for
	 * source code, not only after a failure, with the same trigger as the failure index carries.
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
		List<Route> failures = text.areaRoutesTo("failures.md", "include/common/external-workarounds.md");
		String clause = "When writing a local patch or workaround to another project's code, including an edit to a " +
			"vendored copy that this project keeps of a library, or updating a dependency or upstream base that such " +
			"a patch targets, lazy load";
		requireThat(code.stream().anyMatch(r -> r.text().startsWith(clause)), "codeHasPatchRoute").isTrue();
		requireThat(failures.stream().anyMatch(r -> r.text().startsWith(clause)), "failuresHavePatchRoute").isTrue();
	}

	/**
	 * Verifies that the delegating entry names no end of a turn, so that it does not fire on every turn.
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
	 * Verifies that the entry for files applies design and review to the artifacts involved, so that they apply before
	 * a file exists.
	 *
	 * @throws IOException        if the bundled rules cannot be read
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	@Test
	public void designAndReviewApplyBeforeAFileExists() throws IOException, URISyntaxException
	{
		// Requirement: R-I136
		RuleRoutingText text = RuleRoutingText.load();
		String entry = null;
		for (String candidate : text.entries)
		{
			if (candidate.contains("rule-routing/documentation.md"))
				entry = candidate;
		}
		requireThat(entry, "filesEntry").isNotNull();
		requireThat(entry, "filesEntry").
			contains("When designing, recommending, reviewing or auditing, even without an edit, use the file kinds " +
				"below for the artifacts involved.").
			contains("For a proposed interface, component or feature, use the interface index even before a file " +
				"exists.");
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
	 * Verifies that the rule on background commands is reached by a direct route that names each moment at which a
	 * command starts to run unattended: any other command started in the background, a command that may outlast the
	 * shell tool's default time limit, and a command that the harness moves into the background.
	 *
	 * @throws IOException        if the bundled rules cannot be read
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	@Test
	public void backgroundCommandsAreReachedFromTheTop() throws IOException, URISyntaxException
	{
		// Requirement: R-I141
		RuleRoutingText text = RuleRoutingText.load();
		List<Route> routes = text.directRoutesTo("include/common/background-commands.md");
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
	 * Verifies that the routes that were missing from a pointer are reachable: expensive verification runs and the
	 * planning references are direct routes, and the flaky-test route is in both the test index and the build index
	 * with one trigger.
	 *
	 * @throws IOException        if the bundled rules cannot be read
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	@Test
	public void routesThatNoPointerCoveredAreReached() throws IOException, URISyntaxException
	{
		// Requirement: R-I141
		RuleRoutingText text = RuleRoutingText.load();
		requireThat(text.directTargets(), "directTargets").
			contains("include/common/expensive-verification-runs.md").
			contains("include/common/planning-references.md");
		String flaky = "include/common/flaky-tests.md";
		List<Route> tests = text.areaRoutesTo("tests.md", flaky);
		List<Route> builds = text.areaRoutesTo("builds.md", flaky);
		requireThat(tests.size(), "tests.size()").isEqualTo(1);
		requireThat(builds.size(), "builds.size()").isEqualTo(1);
		requireThat(builds.getFirst().text(), "buildsFlakyRoute").isEqualTo(tests.getFirst().text());
	}

	/**
	 * Verifies that routes that name one rule file for one trigger are one paragraph: the approval route with the
	 * sandbox start error, the failure-prevention route with the retry condition, the failure-baseline route, and the
	 * check-assumptions route with the reader-facing status update.
	 *
	 * @throws IOException        if the bundled rules cannot be read
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	@Test
	public void routesToOneRuleWithOneTriggerAreMerged() throws IOException, URISyntaxException
	{
		// Requirement: R-I141
		RuleRoutingText text = RuleRoutingText.load();
		List<Route> approval = text.directRoutesTo("include/common/auto-approval.md");
		requireThat(approval.size(), "approval.size()").isEqualTo(1);
		requireThat(approval.getFirst().text(), "approvalRoute").contains("approval reviewer").
			contains("bwrap: Can't get type of source");
		List<Route> assumptions = text.directRoutesTo("include/common/check-assumptions.md");
		requireThat(assumptions.size(), "assumptions.size()").isEqualTo(1);
		requireThat(assumptions.getFirst().text(), "assumptionsRoute").
			contains("reports a tool, skill, subagent, command, test, or investigation as completed, failed, or " +
				"unavailable").
			contains("a task-supplied result is still a reported claim").
			contains("before directly operating on a named artifact").
			contains("before drafting an answer to a user question");
		List<Route> prevention = text.areaRoutesTo("failures.md", "include/common/failure-prevention.md");
		requireThat(prevention.size(), "prevention.size()").isEqualTo(1);
		requireThat(prevention.getFirst().text(), "preventionRoute").
			contains("retry, resume, continue, restart or rerun").contains("as a negative test does");
		List<Route> baseline = text.areaRoutesTo("failures.md", "include/common/run-comparisons/failure-baseline.md");
		requireThat(baseline.size(), "baseline.size()").isEqualTo(1);
		requireThat(baseline.getFirst().text(), "baselineRoute").
			contains("before you say or act on whether the change caused it").
			contains("accept a failure as a baseline entry");
	}

	/**
	 * Verifies that the eager index sends an agent that is about to state or act on what a file that the user named
	 * holds, or to set aside the user's explicit answer about it, to the rule on checking assumptions, and that the
	 * route keeps its trigger for stating that a file exists.
	 *
	 * @throws IOException        if the bundled rules cannot be read
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	@Test
	public void namedFileContentReachesCheckAssumptions() throws IOException, URISyntaxException
	{
		// Requirement: R-I141
		RuleRoutingText text = RuleRoutingText.load();
		List<Route> assumptions = text.directRoutesTo("include/common/check-assumptions.md");
		requireThat(assumptions.size(), "assumptions.size()").isEqualTo(1);
		requireThat(assumptions.getFirst().text(), "assumptionsRoute").
			contains("before stating to the user as fact that a file exists or that an account, plan or product " +
				"feature is available").
			contains("before stating or acting on what a file or other artifact that the user named holds or is, " +
				"such as its content, format, type or validity, or setting aside the user's explicit answer about it");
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
