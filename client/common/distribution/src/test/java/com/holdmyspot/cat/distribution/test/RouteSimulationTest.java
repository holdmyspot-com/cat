package com.holdmyspot.cat.distribution.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.ToolScope;
import com.holdmyspot.cat.common.fakes.test.TestToolScope;
import com.holdmyspot.cat.distribution.test.RouteSimulation.Action;
import com.holdmyspot.cat.distribution.test.RouteSimulation.Change;
import com.holdmyspot.cat.distribution.test.RouteSimulation.Compaction;
import com.holdmyspot.cat.distribution.test.RouteSimulation.Context;
import com.holdmyspot.cat.distribution.test.RouteSimulation.Gap;
import com.holdmyspot.cat.distribution.test.RouteSimulation.GapType;
import com.holdmyspot.cat.distribution.test.RouteSimulation.Read;
import com.holdmyspot.cat.distribution.test.RouteSimulation.Resumption;
import com.holdmyspot.cat.distribution.test.RouteSimulation.Step;
import com.holdmyspot.cat.distribution.test.RouteSimulation.Turn;
import com.holdmyspot.cat.distribution.test.RuleReadGraph.RuleFile;
import org.testng.annotations.Test;

/**
 * Tests the offline simulation of the rule reads that a declared sequence of actions requires. No model is called and
 * no agent is observed.
 */
public final class RouteSimulationTest
{
	private static final String EAGER_INDEX = RuleRoutingText.EAGER_INDEX;
	private static final String CODE_INDEX = RuleRoutingText.area("code.md");
	private static final String TESTS_INDEX = RuleRoutingText.area("tests.md");
	/**
	 * A rule of the code index that requires {@link #SHARED_RULE}.
	 */
	private static final String FIRST_RULE = "include/common/first.md";
	/**
	 * Another rule of the code index that requires {@link #SHARED_RULE}.
	 */
	private static final String SECOND_RULE = "include/common/second.md";
	/**
	 * The prerequisite of two rules, which the code index also routes to.
	 */
	private static final String SHARED_RULE = "include/common/shared.md";
	/**
	 * The rule of the eager index's direct route.
	 */
	private static final String REPLY_RULE = "include/common/reply.md";
	private static final String TESTING_RULE = "include/common/testing.md";
	private static final String EAGER_TEXT = """
		## Guidance

		When replying, lazy load `../include/common/reply.md`.

		- Writing a test: read `../include/common/rule-routing/tests.md`.
		- Editing source code: read `../include/common/rule-routing/code.md`.
		""";
	private static final String CODE_TEXT = """
		## Guidance

		When adding a type, lazy load `../first.md`.

		When naming it, lazy load `../second.md`.

		When it holds a constant, lazy load `../shared.md`.
		""";
	private static final String TESTS_TEXT = """
		## Guidance

		When writing a test, lazy load `../testing.md`.
		""";
	private static final String FIRST_TEXT = "a".repeat(30);
	private static final String SECOND_TEXT = "b".repeat(50);
	/**
	 * 100 bytes in UTF-8, in 50 characters, so that a count of characters differs from a count of bytes.
	 */
	private static final String SHARED_TEXT = "\u00e9".repeat(50);
	private static final String REPLY_TEXT = "r".repeat(20);
	private static final String TESTING_TEXT = "t".repeat(40);

	/**
	 * A {@code depends-on} entry that names no rule file stops the simulation, although no action reads the file that
	 * holds the entry.
	 */
	// Requirement: R-I162
	@Test(expectedExceptions = IllegalArgumentException.class,
		expectedExceptionsMessageRegExp = "(?s).*include/common/first\\.md.*gone\\.md.*")
	public void missingPrerequisiteIsRefused()
	{
		Map<String, RuleFile> files = files();
		files.put(FIRST_RULE, rule(FIRST_TEXT, "./gone.md"));

		RouteSimulation.run(new RuleReadGraph(files), List.of());
	}

	/**
	 * A reference in a rule's text that names no rule file stops the simulation.
	 */
	// Requirement: R-I162
	@Test(expectedExceptions = IllegalArgumentException.class,
		expectedExceptionsMessageRegExp = "(?s).*include/common/first\\.md.*\\./gone\\.md.*")
	public void missingReferenceIsRefused()
	{
		Map<String, RuleFile> files = files();
		files.put(FIRST_RULE, rule("When needed, lazy load `./gone.md`."));

		RouteSimulation.run(new RuleReadGraph(files), List.of());
	}

	/**
	 * Rules that require each other can be read in no order, so the simulation refuses them and names the cycle.
	 */
	// Requirement: R-I162
	@Test(expectedExceptions = IllegalArgumentException.class,
		expectedExceptionsMessageRegExp = "(?s).*cycle.*include/common/first\\.md.*include/common/shared\\.md.*")
	public void prerequisiteCycleIsRefused()
	{
		Map<String, RuleFile> files = files();
		files.put(SHARED_RULE, rule(SHARED_TEXT, "first.md"));

		RouteSimulation.run(new RuleReadGraph(files), List.of());
	}

	/**
	 * An action that forbids a rule file that does not exist stops the simulation, because a misspelled path would
	 * otherwise pass as a rule that was never read.
	 */
	// Requirement: R-I162
	@Test(expectedExceptions = IllegalArgumentException.class,
		expectedExceptionsMessageRegExp = "(?s).*include/common/gone\\.md.*")
	public void unknownForbiddenRuleIsRefused()
	{
		run(new Action("main", "edit", List.of(), List.of(), Set.of("include/common/gone.md"), Set.of()));
	}

	/**
	 * An action that leaves a rule file that does not exist unsettled stops the simulation, because it would report a
	 * gap about no rule.
	 */
	// Requirement: R-I162
	@Test(expectedExceptions = IllegalArgumentException.class,
		expectedExceptionsMessageRegExp = "(?s).*include/common/gone\\.md.*")
	public void unknownUnsettledRuleIsRefused()
	{
		run(new Action("main", "edit", List.of(), List.of(), Set.of(), Set.of("include/common/gone.md")));
	}

	/**
	 * A change of a rule that gives its text a reference to a missing rule file stops the simulation, although the
	 * references resolved before the change.
	 */
	// Requirement: R-I162
	@Test(expectedExceptions = IllegalArgumentException.class,
		expectedExceptionsMessageRegExp = "(?s).*include/common/shared\\.md.*\\./gone\\.md.*")
	public void changeBreakingAReferenceIsRefused()
	{
		run(action("main", "first", "code", FIRST_RULE), new Change(SHARED_RULE, "When needed, lazy load `./gone.md`."));
	}

	/**
	 * Two rules that require a third, needed one after the other, read it once, before the first of them.
	 */
	// Requirement: R-I162
	@Test
	public void sharedPrerequisiteIsReadOnce()
	{
		RouteSimulation result = run(action("main", "first", "code", FIRST_RULE),
			action("main", "second", "code", SECOND_RULE));

		requireThat(reads(result), "reads").
			isEqualTo(List.of(List.of(List.of(CODE_INDEX, SHARED_RULE, FIRST_RULE), List.of(SECOND_RULE))));
		requireThat(bytes(result), "bytes").isEqualTo(List.of(CODE_TEXT.length() + 180));
		Turn second = result.contexts().getFirst().turns().get(1);
		requireThat(second.reused(), "second.reused()").isEqualTo(List.of(new Read(CODE_INDEX, CODE_TEXT.length()),
			new Read(SHARED_RULE, 100)));
		requireThat(second.bytes(), "second.bytes()").isEqualTo(50);
		requireThat(second.cumulativeBytes(), "second.cumulativeBytes()").isEqualTo(CODE_TEXT.length() + 180);
		requireThat(second.cumulativeCalls(), "second.cumulativeCalls()").isEqualTo(4);
		requireThat(result.gaps(), "gaps").isEmpty();
	}

	/**
	 * A compaction starts a new context, which reads the shared prerequisite and the index again.
	 */
	// Requirement: R-I162
	@Test
	public void compactionReadsPrerequisiteAgain()
	{
		RouteSimulation result = run(action("main", "first", "code", FIRST_RULE), new Compaction("main"),
			action("main", "second", "code", SECOND_RULE));

		requireThat(reads(result), "reads").isEqualTo(List.of(List.of(List.of(CODE_INDEX, SHARED_RULE, FIRST_RULE)),
			List.of(List.of(CODE_INDEX, SHARED_RULE, SECOND_RULE))));
		requireThat(bytes(result), "bytes").isEqualTo(List.of(CODE_TEXT.length() + 130, CODE_TEXT.length() + 150));
		requireThat(result.contexts().get(1).compactions(), "compactions").isEqualTo(1);
		requireThat(result.gaps(), "gaps").isEmpty();
	}

	/**
	 * A context that resumes after an interruption holds what it read before, so it reads only what it lacks.
	 */
	// Requirement: R-I162
	@Test
	public void resumedContextKeepsWhatItHeld()
	{
		RouteSimulation result = run(action("main", "first", "code", FIRST_RULE), new Resumption("main"),
			action("main", "second", "code", SECOND_RULE));

		requireThat(reads(result), "reads").
			isEqualTo(List.of(List.of(List.of(CODE_INDEX, SHARED_RULE, FIRST_RULE), List.of(SECOND_RULE))));
		requireThat(bytes(result), "bytes").isEqualTo(List.of(CODE_TEXT.length() + 180));
		requireThat(result.contexts().getFirst().compactions(), "compactions").isEqualTo(0);
		requireThat(result.gaps(), "gaps").isEmpty();
	}

	/**
	 * Each requirement of a rule that the context already holds counts as an avoidable repeat: a prerequisite that two
	 * needs of one action share, and the index and rules that a later action requires again.
	 */
	// Requirement: R-I162
	@Test
	public void avoidableRepeatsAreCounted()
	{
		RouteSimulation result = run(action("main", "edit", "code", FIRST_RULE, SECOND_RULE),
			action("main", "review", "code", FIRST_RULE));

		Context context = result.contexts().getFirst();
		requireThat(context.turns().stream().map(Turn::repeats).toList(), "turnRepeats").isEqualTo(List.of(1, 3));
		requireThat(context.repeats(), "context.repeats()").isEqualTo(4);
		requireThat(result.report(), "report").contains("reads: 4, avoidable repeats: 4\n");
	}

	/**
	 * A child has its own context, which holds nothing that its parent read, and its reads add nothing to the parent's.
	 */
	// Requirement: R-I162
	@Test
	public void freshChildReadsPrerequisiteAgain()
	{
		RouteSimulation result = run(action("main", "first", "code", FIRST_RULE),
			action("child", "delegated", "code", SECOND_RULE), action("main", "second", "code", SECOND_RULE));

		requireThat(result.contexts().stream().map(Context::recipient).toList(), "recipients").
			isEqualTo(List.of("main", "child"));
		requireThat(reads(result), "reads").isEqualTo(List.of(
			List.of(List.of(CODE_INDEX, SHARED_RULE, FIRST_RULE), List.of(SECOND_RULE)),
			List.of(List.of(CODE_INDEX, SHARED_RULE, SECOND_RULE))));
		requireThat(bytes(result), "bytes").isEqualTo(List.of(CODE_TEXT.length() + 180, CODE_TEXT.length() + 150));
	}

	/**
	 * A route whose condition does not hold reads nothing, and the result names the rule as excluded.
	 */
	// Requirement: R-I162
	@Test
	public void excludedRouteIsNotRead()
	{
		RouteSimulation result = run(action("main", "edit", "tests", TESTING_RULE));

		requireThat(reads(result), "reads").isEqualTo(List.of(List.of(List.of(TESTS_INDEX, TESTING_RULE))));
		requireThat(bytes(result), "bytes").isEqualTo(List.of(TESTS_TEXT.length() + 40));
		requireThat(result.contexts().getFirst().turns().getFirst().excluded(), "excluded").
			isEqualTo(List.of(REPLY_RULE));
		requireThat(result.gaps(), "gaps").isEmpty();
	}

	/**
	 * A rule whose condition first holds at a later action is read at that action, which is no gap.
	 */
	// Requirement: R-I162
	@Test
	public void ruleIsReadWhenItsConditionHolds()
	{
		RouteSimulation result = run(action("main", "first", "code"), action("main", "second", "code", SHARED_RULE));

		requireThat(reads(result), "reads").isEqualTo(List.of(List.of(List.of(CODE_INDEX), List.of(SHARED_RULE))));
		requireThat(bytes(result), "bytes").isEqualTo(List.of(CODE_TEXT.length() + 100));
		requireThat(result.contexts().getFirst().turns().getFirst().excluded(), "excluded").contains(SHARED_RULE);
		requireThat(result.gaps(), "gaps").isEmpty();
	}

	/**
	 * A rule that changed after the context read it is read again when it is next required.
	 */
	// Requirement: R-I162
	@Test
	public void changedRuleIsReadAgain()
	{
		RouteSimulation result = run(action("main", "first", "code", FIRST_RULE), new Change(SHARED_RULE, "new"),
			action("main", "second", "code", SECOND_RULE), action("main", "third", "code", FIRST_RULE));

		requireThat(reads(result), "reads").isEqualTo(List.of(List.of(List.of(CODE_INDEX, SHARED_RULE, FIRST_RULE),
			List.of(SHARED_RULE, SECOND_RULE), List.of())));
		requireThat(bytes(result), "bytes").isEqualTo(List.of(CODE_TEXT.length() + 183));
	}

	/**
	 * A task whose actions present no kind and no condition reads none of the rules.
	 */
	// Requirement: R-I162
	@Test
	public void unrelatedTaskReadsNoRule()
	{
		RouteSimulation result = run(action("main", "greet", ""), action("main", "thank", ""));

		requireThat(reads(result), "reads").isEqualTo(List.of(List.of(List.of(), List.of())));
		requireThat(bytes(result), "bytes").isEqualTo(List.of(0));
		requireThat(result.gaps(), "gaps").isEmpty();
	}

	/**
	 * A rule that an action needs and that no visible route names is a missing route, while a rule that a visible route
	 * names and whose condition does not hold is excluded, and neither is listed as the other.
	 */
	// Requirement: R-I162
	@Test
	public void excludedAndMissingRouteAreDistinct()
	{
		RouteSimulation result = run(action("main", "edit", "tests", FIRST_RULE));

		requireThat(reads(result), "reads").isEqualTo(List.of(List.of(List.of(TESTS_INDEX))));
		requireThat(bytes(result), "bytes").isEqualTo(List.of(TESTS_TEXT.length()));
		requireThat(result.contexts().getFirst().turns().getFirst().excluded(), "excluded").
			isEqualTo(List.of(REPLY_RULE, TESTING_RULE));
		requireThat(result.gaps(), "gaps").isEqualTo(List.of(new Gap(GapType.MISSING_ROUTE, "edit", FIRST_RULE)));
	}

	/**
	 * A needed rule that no route names at its action, and that a later action of the same context reads, is read late.
	 */
	// Requirement: R-I162
	@Test
	public void needMetAtALaterActionIsLate()
	{
		RouteSimulation result = run(action("main", "edit", "tests", FIRST_RULE),
			action("main", "review", "code", FIRST_RULE));

		requireThat(reads(result), "reads").
			isEqualTo(List.of(List.of(List.of(TESTS_INDEX), List.of(CODE_INDEX, SHARED_RULE, FIRST_RULE))));
		requireThat(bytes(result), "bytes").isEqualTo(List.of(TESTS_TEXT.length() + CODE_TEXT.length() + 130));
		requireThat(result.gaps(), "gaps").isEqualTo(List.of(new Gap(GapType.LATE_READ, "edit", FIRST_RULE)));
	}

	/**
	 * A read of a rule that its action forbids is reported, here a prerequisite of a needed rule.
	 */
	// Requirement: R-I162
	@Test
	public void forbiddenReadIsReported()
	{
		RouteSimulation result = run(new Action("main", "edit", List.of("code"), List.of(FIRST_RULE),
			Set.of(SHARED_RULE, SECOND_RULE), Set.of()));

		requireThat(reads(result), "reads").isEqualTo(List.of(List.of(List.of(CODE_INDEX, SHARED_RULE, FIRST_RULE))));
		requireThat(result.gaps(), "gaps").isEqualTo(List.of(new Gap(GapType.FORBIDDEN_READ, "edit", SHARED_RULE)));
	}

	/**
	 * A rule whose condition the declared path does not settle is not read and is reported, rather than listed as
	 * excluded.
	 */
	// Requirement: R-I162
	@Test
	public void unsettledConditionIsReported()
	{
		RouteSimulation result = run(new Action("main", "edit", List.of("tests"), List.of(), Set.of(),
			Set.of(TESTING_RULE)));

		requireThat(reads(result), "reads").isEqualTo(List.of(List.of(List.of(TESTS_INDEX))));
		requireThat(result.contexts().getFirst().turns().getFirst().excluded(), "excluded").
			isEqualTo(List.of(REPLY_RULE));
		requireThat(result.gaps(), "gaps").
			isEqualTo(List.of(new Gap(GapType.UNSETTLED_CONDITION, "edit", TESTING_RULE)));
	}

	/**
	 * A companion that a rule's own route names is reached once that rule is read, even when the action lists the
	 * companion first.
	 */
	// Requirement: R-I162
	@Test
	public void companionIsReadAfterItsRule()
	{
		Map<String, RuleFile> files = files();
		String testing = "When a test is slow, lazy load `./slow.md`.";
		files.put(TESTING_RULE, rule(testing));
		files.put("include/common/slow.md", rule("s"));

		RouteSimulation result = RouteSimulation.run(new RuleReadGraph(files),
			List.of(action("main", "edit", "tests", "include/common/slow.md", TESTING_RULE)));

		requireThat(reads(result), "reads").
			isEqualTo(List.of(List.of(List.of(TESTS_INDEX, TESTING_RULE, "include/common/slow.md"))));
		requireThat(bytes(result), "bytes").isEqualTo(List.of(TESTS_TEXT.length() + testing.length() + 1));
		requireThat(result.gaps(), "gaps").isEmpty();
	}

	/**
	 * A companion that only another rule's text names, and that companion's prerequisite, are listed as unread when no
	 * action reads them, so that the report shows each rule whose route no action exercises.
	 */
	// Requirement: R-I162
	@Test
	public void unreadCompanionIsListed()
	{
		Map<String, RuleFile> files = files();
		files.put(TESTING_RULE, rule("When a test is slow, lazy load `./slow.md`."));
		files.put("include/common/slow.md", rule("s", "base.md"));
		files.put("include/common/base.md", rule("b"));

		RouteSimulation result = RouteSimulation.run(new RuleReadGraph(files),
			List.of(action("main", "edit", "tests", TESTING_RULE)));

		requireThat(result.unread(), "unread").isEqualTo(List.of("include/common/base.md", FIRST_RULE, REPLY_RULE,
			SECOND_RULE, SHARED_RULE, "include/common/slow.md"));
	}

	/**
	 * A verb that routes one rule does not route a rule that the next sentence only mentions.
	 */
	// Requirement: R-I162
	@Test
	public void mentionInNextSentenceIsNoRoute()
	{
		RouteSimulation result = runTestingText("Lazy load `./first.md`. The limits of `./second.md` hold.",
			FIRST_RULE, SECOND_RULE);

		requireThat(reads(result), "reads").
			isEqualTo(List.of(List.of(List.of(TESTS_INDEX, TESTING_RULE, SHARED_RULE, FIRST_RULE))));
		requireThat(result.gaps(), "gaps").isEqualTo(List.of(new Gap(GapType.MISSING_ROUTE, "edit", SECOND_RULE)));
	}

	/**
	 * A verb does not route a rule that a later paragraph mentions, even when no punctuation ends the verb's paragraph.
	 */
	// Requirement: R-I162
	@Test
	public void mentionInNextParagraphIsNoRoute()
	{
		RouteSimulation result = runTestingText("Lazy load `./first.md`\n\nThe limits of `./second.md` hold.",
			FIRST_RULE, SECOND_RULE);

		requireThat(reads(result), "reads").
			isEqualTo(List.of(List.of(List.of(TESTS_INDEX, TESTING_RULE, SHARED_RULE, FIRST_RULE))));
		requireThat(result.gaps(), "gaps").isEqualTo(List.of(new Gap(GapType.MISSING_ROUTE, "edit", SECOND_RULE)));
	}

	/**
	 * A reading verb that "do not", "never", "without" or "not" negates routes nothing.
	 */
	// Requirement: R-I162
	@Test
	public void negatedVerbIsNoRoute()
	{
		RouteSimulation result = runTestingText("Do not lazy load `./first.md`. Never read `./second.md`. Rename it " +
			"without loading `./reply-format.md`. You must not follow `./shared.md`.", FIRST_RULE, SECOND_RULE,
			SHARED_RULE, "include/common/reply-format.md");

		requireThat(reads(result), "reads").isEqualTo(List.of(List.of(List.of(TESTS_INDEX, TESTING_RULE))));
		requireThat(result.gaps(), "gaps").isEqualTo(List.of(new Gap(GapType.MISSING_ROUTE, "edit", FIRST_RULE),
			new Gap(GapType.MISSING_ROUTE, "edit", SECOND_RULE), new Gap(GapType.MISSING_ROUTE, "edit", SHARED_RULE),
			new Gap(GapType.MISSING_ROUTE, "edit", "include/common/reply-format.md")));
	}

	/**
	 * Rule files that are loaded from disk, with CRLF line ends, give a prerequisite that {@code depends-on} declares
	 * before its rule and a rule that {@code paths} restricts when its condition holds, count the bytes of each body with
	 * LF line ends and without frontmatter and comments, and give no route to a path that only a comment names.
	 *
	 * @throws IOException if the rule files cannot be written or read
	 */
	// Requirement: R-I162
	@Test
	public void loadedFilesGiveReadOrderAndBytes() throws IOException
	{
		String index = """
			## Guidance

			When writing a test, lazy load `../testing.md`.
			""";
		String comment = "<!-- When it is slow, lazy load `../hidden.md`. -->\n";
		String base = "Name the outcome.\n";
		String testing = "Test the outcome.\n";
		String java = "Write Java.\n";
		try (TemporaryDirectories cleanup = new TemporaryDirectories(); ToolScope scope = new TestToolScope())
		{
			Path rules = cleanup.add(Files.createTempDirectory("cat-route-load-"));
			writeWithCrlf(rules.resolve(EAGER_INDEX), EAGER_TEXT);
			writeWithCrlf(rules.resolve(CODE_INDEX), "## Guidance\n");
			writeWithCrlf(rules.resolve(TESTS_INDEX), index + comment);
			writeWithCrlf(rules.resolve(REPLY_RULE), "Reply.\n");
			writeWithCrlf(rules.resolve("include/common/base.md"), base);
			writeWithCrlf(rules.resolve(TESTING_RULE), "---\ndepends-on:\n  - base.md\n---\n" + testing);
			writeWithCrlf(rules.resolve("include/common/hidden.md"), "Hidden.\n");
			writeWithCrlf(rules.resolve("common/java.md"), "---\npaths:\n  - \"**/*.java\"\n---\n" + java);

			RouteSimulation result = RouteSimulation.run(RuleReadGraph.load(rules, scope.yaml()),
				List.of(action("main", "edit", "tests", TESTING_RULE, "common/java.md", "include/common/hidden.md")));

			requireThat(result.contexts().getFirst().turns().getFirst().reads(), "reads").
				isEqualTo(List.of(new Read(TESTS_INDEX, index.length() + 1),
					new Read("include/common/base.md", base.length()), new Read(TESTING_RULE, testing.length()),
					new Read("common/java.md", java.length())));
			requireThat(result.gaps(), "gaps").
				isEqualTo(List.of(new Gap(GapType.MISSING_ROUTE, "edit", "include/common/hidden.md")));
		}
	}

	/**
	 * A rule under {@code include/} that no chain of recognized routes reaches is listed, together with a rule that only
	 * such a rule names, although no action needs either.
	 */
	// Requirement: R-I162
	@Test
	public void unroutedIncludeRuleIsReported()
	{
		Map<String, RuleFile> files = files();
		files.put("include/common/orphan.md", rule("When needed, lazy load `./orphan-child.md`."));
		files.put("include/common/orphan-child.md", rule("c"));

		RouteSimulation result = RouteSimulation.run(new RuleReadGraph(files), List.of());

		requireThat(result.unrouted(), "unrouted").
			isEqualTo(List.of("include/common/orphan-child.md", "include/common/orphan.md"));
		requireThat(result.report(), "report").contains("include/ rules that no chain of recognized routes reaches: 2\n" +
			"\tinclude/common/orphan-child.md\n\tinclude/common/orphan.md\n");
	}

	/**
	 * One task that reads, explains, edits and reports reads each rule at the first action that needs it, and no later
	 * action reads it again.
	 */
	// Requirement: R-I162
	@Test
	public void readExplainEditReportInOneContext()
	{
		RouteSimulation result = run(action("main", "read", ""), action("main", "explain", "", REPLY_RULE),
			action("main", "edit", "code tests", FIRST_RULE, TESTING_RULE), action("main", "report", "", REPLY_RULE));

		requireThat(reads(result), "reads").isEqualTo(List.of(List.of(List.of(), List.of(REPLY_RULE),
			List.of(CODE_INDEX, TESTS_INDEX, SHARED_RULE, FIRST_RULE, TESTING_RULE), List.of())));
		requireThat(bytes(result), "bytes").
			isEqualTo(List.of(CODE_TEXT.length() + TESTS_TEXT.length() + 190));
		requireThat(result.contexts().getFirst().turns().stream().map(Turn::cumulativeCalls).toList(), "calls").
			isEqualTo(List.of(0, 1, 6, 6));
		requireThat(result.gaps(), "gaps").isEmpty();
		requireThat(result.unread(), "unread").isEqualTo(List.of(SECOND_RULE));
	}

	/**
	 * The printed report gives each context's reads and totals and each gap, and says that it is not the route-recall
	 * score.
	 */
	// Requirement: R-I162
	@Test
	public void reportGivesTotalsAndGaps()
	{
		RouteSimulation result = run(action("main", "edit", "tests", FIRST_RULE, TESTING_RULE));

		requireThat(result.report(), "report").
			contains("not the route-recall score").
			contains("Context main, compactions before it: 0, bytes: " + (TESTS_TEXT.length() + 40) +
				", reads: 2, avoidable repeats: 0\n").
			contains("\tAction edit, bytes: " + (TESTS_TEXT.length() + 40) +
				", reads: 2, held rules reused: 0, avoidable repeats: 0, reachable rules excluded: 1\n").
			contains("\t\t40 " + TESTING_RULE + "\n").
			contains("MISSING_ROUTE at edit: " + FIRST_RULE).
			contains("Routed rules that no action reads: 4");
	}

	/**
	 * Over the shipped rules of each harness, the references resolve, and a task that reads, explains, edits and reports
	 * a change to a Java project reads no rule twice in one context and reads the same rules after a compaction and in a
	 * child. The report is printed with its gaps. No gap fails the test, because which rules a chain of routes reaches
	 * depends on how the shipped rules word their routes.
	 *
	 * @throws IOException        if the bundled rules cannot be read
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	// Requirement: R-I162
	@Test
	public void shippedRulesReadOncePerContext() throws IOException, URISyntaxException
	{
		List<String> editKinds = List.of("changes", "code", "tests_and_builds");
		List<String> editNeeds = List.of("include/common/backward-design.md", "include/common/design-quality.md",
			"include/common/write-clearly/change-claims.md", "include/common/tdd.md", "include/common/testing.md",
			"include/common/error-handling.md", "include/common/semantic-blank-lines.md",
			"include/documentation/interface-contracts.md", "include/java/standard-apis.md", "include/java/exceptions.md",
			"include/java/javadoc.md");
		List<Step> steps = List.of(
			action("main", "read", List.of(), List.of("common/java.md")),
			action("main", "explain", List.of("writing"), List.of("include/common/write-clearly/explanations.md")),
			action("main", "edit", editKinds, editNeeds),
			action("main", "report", List.of("writing", "tests_and_builds"),
				List.of("include/common/write-clearly/replies.md", "include/common/check-assumptions.md",
					"include/common/build-verification.md", "include/common/write-clearly/explanations.md")),
			new Compaction("main"),
			action("main", "edit-after-compaction", editKinds, editNeeds),
			action("child", "edit-in-child", editKinds, editNeeds));

		for (String harness : List.of("claude", "codex"))
		{
			RuleReadGraph graph = shippedRules(harness);
			requireThat(graph.problems(), harness + ".problems").isEmpty();

			RouteSimulation result = RouteSimulation.run(graph, steps);

			System.out.println(harness + ": " + result.report());
			requireThat(result.contexts().size(), harness + ".contexts.size()").isEqualTo(3);
			for (Context context : result.contexts())
			{
				List<String> read = context.turns().stream().flatMap(turn -> turn.reads().stream()).map(Read::rule).
					toList();
				requireThat(read, harness + ".read").doesNotContainDuplicates();
			}
			Context compacted = result.contexts().get(1);
			Context child = result.contexts().get(2);
			requireThat(compacted.turns().getFirst().reads(), harness + ".compacted.reads()").
				isEqualTo(child.turns().getFirst().reads());
			requireThat(compacted.bytes(), harness + ".compacted.bytes()").isEqualTo(child.bytes()).isPositive();
		}
	}

	/**
	 * Returns the in-memory rule files: an eager index with one direct route and the kinds {@code tests} and
	 * {@code code}, their indexes, and the rules that the routes name, of which {@code first.md} and
	 * {@code second.md} require {@code shared.md}.
	 *
	 * @return the rule files, by path
	 */
	private static Map<String, RuleFile> files()
	{
		Map<String, RuleFile> result = new LinkedHashMap<>();
		result.put(EAGER_INDEX, rule(EAGER_TEXT));
		result.put(CODE_INDEX, rule(CODE_TEXT));
		result.put(TESTS_INDEX, rule(TESTS_TEXT));
		result.put(FIRST_RULE, rule(FIRST_TEXT, "shared.md"));
		result.put(SECOND_RULE, rule(SECOND_TEXT, "./shared.md"));
		result.put(SHARED_RULE, rule(SHARED_TEXT));
		result.put(REPLY_RULE, rule(REPLY_TEXT));
		result.put(TESTING_RULE, rule(TESTING_TEXT));
		return result;
	}

	/**
	 * Returns a rule file that no path restricts.
	 *
	 * @param body          the file's text
	 * @param prerequisites the references of its {@code depends-on} frontmatter
	 * @return the rule file
	 */
	private static RuleFile rule(String body, String... prerequisites)
	{
		return new RuleFile(body, List.of(prerequisites), false);
	}

	/**
	 * Returns an action that forbids no read and settles every condition.
	 *
	 * @param recipient the agent that acts
	 * @param name      the action's name
	 * @param kinds     the kinds of next action, separated by spaces; empty for none
	 * @param needs     the rules whose condition holds
	 * @return the action
	 */
	private static Action action(String recipient, String name, String kinds, String... needs)
	{
		List<String> kindList = new ArrayList<>();
		if (!kinds.isEmpty())
			kindList.addAll(List.of(kinds.split(" ")));
		return action(recipient, name, kindList, List.of(needs));
	}

	/**
	 * Returns an action that forbids no read and settles every condition.
	 *
	 * @param recipient the agent that acts
	 * @param name      the action's name
	 * @param kinds     the kinds of next action
	 * @param needs     the rules whose condition holds
	 * @return the action
	 */
	private static Action action(String recipient, String name, List<String> kinds, List<String> needs)
	{
		return new Action(recipient, name, kinds, needs, Set.of(), Set.of());
	}

	/**
	 * Simulates steps over the in-memory rule files.
	 *
	 * @param steps the steps
	 * @return the simulation
	 */
	private static RouteSimulation run(Step... steps)
	{
		return RouteSimulation.run(new RuleReadGraph(files()), List.of(steps));
	}

	/**
	 * Simulates an edit that writes a test over the in-memory rule files, with a new text for the testing rule and a
	 * further rule, {@code reply-format.md}, that the text can name.
	 *
	 * @param testingText the text of the testing rule
	 * @param needs       the rules whose condition holds, besides the testing rule
	 * @return the simulation
	 */
	private static RouteSimulation runTestingText(String testingText, String... needs)
	{
		Map<String, RuleFile> files = files();
		files.put(TESTING_RULE, rule(testingText));
		files.put("include/common/reply-format.md", rule("f"));

		List<String> allNeeds = new ArrayList<>();
		allNeeds.add(TESTING_RULE);
		allNeeds.addAll(List.of(needs));
		return RouteSimulation.run(new RuleReadGraph(files),
			List.of(action("main", "edit", List.of("tests"), allNeeds)));
	}

	/**
	 * Writes a rule file with CRLF line ends.
	 *
	 * @param file the file
	 * @param text its text, with LF line ends
	 * @throws IOException if the file cannot be written
	 */
	private static void writeWithCrlf(Path file, String text) throws IOException
	{
		Files.createDirectories(file.getParent());
		Files.writeString(file, text.replace("\n", "\r\n"));
	}

	/**
	 * Returns the rules that each action reads.
	 *
	 * @param result the simulation
	 * @return the rules of each action's reads, by context and then by action
	 */
	private static List<List<List<String>>> reads(RouteSimulation result)
	{
		return result.contexts().stream().map(context -> context.turns().stream().
			map(turn -> turn.reads().stream().map(Read::rule).toList()).toList()).toList();
	}

	/**
	 * Returns the bytes that each context reads.
	 *
	 * @param result the simulation
	 * @return the bytes of each context
	 */
	private static List<Integer> bytes(RouteSimulation result)
	{
		return result.contexts().stream().map(Context::bytes).toList();
	}

	/**
	 * Returns the shipped rules of a harness's plugin.
	 *
	 * @param harness the harness
	 * @return the rules
	 * @throws IOException        if the bundled rules cannot be read
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	private static RuleReadGraph shippedRules(String harness) throws IOException, URISyntaxException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories(); ToolScope scope = new TestToolScope())
		{
			Path rules = cleanup.add(Files.createTempDirectory("cat-route-simulation-")).resolve("rules");
			BundledRules.copy(rules, harness);
			return RuleReadGraph.load(rules, scope.yaml());
		}
	}
}
