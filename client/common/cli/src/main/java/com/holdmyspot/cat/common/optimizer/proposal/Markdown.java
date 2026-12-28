package com.holdmyspot.cat.common.optimizer.proposal;

import com.holdmyspot.cat.common.PortablePaths;
import com.holdmyspot.cat.common.optimizer.campaign.Baseline;
import com.holdmyspot.cat.common.optimizer.campaign.Campaign;
import com.holdmyspot.cat.common.optimizer.campaign.CellTier;
import com.holdmyspot.cat.common.optimizer.campaign.CellCounts;
import com.holdmyspot.cat.common.optimizer.campaign.PromptCertificationProcedure;
import com.holdmyspot.cat.common.optimizer.campaign.Development;
import com.holdmyspot.cat.common.optimizer.campaign.Harness;
import com.holdmyspot.cat.common.optimizer.campaign.CommitGate;
import com.holdmyspot.cat.common.optimizer.campaign.Verdict;
import com.holdmyspot.cat.common.optimizer.contract.Assertion;
import com.holdmyspot.cat.common.optimizer.contract.AssertionEvaluatorTierResolution;
import com.holdmyspot.cat.common.optimizer.contract.Cell;
import com.holdmyspot.cat.common.optimizer.contract.PromptCertificationScope;
import com.holdmyspot.cat.common.optimizer.contract.Contract;
import com.holdmyspot.cat.common.optimizer.contract.Dependent;
import com.holdmyspot.cat.common.optimizer.contract.DerivedSource;
import com.holdmyspot.cat.common.optimizer.contract.EvidenceScope;
import com.holdmyspot.cat.common.optimizer.contract.WorkspaceFile;
import com.holdmyspot.cat.common.optimizer.contract.AssertionEvaluatorProfile;
import com.holdmyspot.cat.common.optimizer.contract.MappedAssertion;
import com.holdmyspot.cat.common.optimizer.contract.OnToolFailure;
import com.holdmyspot.cat.common.optimizer.contract.Part;
import com.holdmyspot.cat.common.optimizer.contract.Requirement;
import com.holdmyspot.cat.common.optimizer.contract.Split;
import com.holdmyspot.cat.common.optimizer.contract.PromptTest;
import com.holdmyspot.cat.common.optimizer.contract.Replaced;
import com.holdmyspot.cat.common.optimizer.contract.TestCase;
import com.holdmyspot.cat.common.optimizer.contract.TestValue;
import com.holdmyspot.cat.common.optimizer.contract.TrialPlugin;
import com.holdmyspot.cat.common.optimizer.contract.TrialProfiles;
import com.holdmyspot.cat.common.optimizer.contract.ValuesFile;
import com.holdmyspot.cat.common.optimizer.contract.VariableDeclaration;
import com.holdmyspot.cat.common.optimizer.delivery.DeliveredTest;
import com.holdmyspot.cat.common.optimizer.execution.AssertionLint;
import com.holdmyspot.cat.common.optimizer.execution.AssertionRewrite;
import com.holdmyspot.cat.common.optimizer.execution.AssertionLint.Finding;
import com.holdmyspot.cat.common.optimizer.execution.AssertionLint.ProblemType;
import com.holdmyspot.cat.common.optimizer.execution.EvaluatorSelection;
import com.holdmyspot.cat.common.optimizer.execution.EvaluatorSelectionResult;
import com.holdmyspot.cat.common.optimizer.execution.PilotResult;
import com.holdmyspot.cat.common.optimizer.inventory.EditableFiles;
import com.holdmyspot.cat.common.optimizer.lint.LintCheck;
import com.holdmyspot.cat.common.optimizer.lint.LintFailure;
import com.holdmyspot.cat.common.optimizer.lint.LintFinding;
import com.holdmyspot.cat.common.optimizer.lint.LintRevision;
import com.holdmyspot.cat.common.optimizer.lint.LintState;
import com.holdmyspot.cat.common.optimizer.lint.ProposalRevision;
import com.holdmyspot.cat.common.optimizer.lint.TrialCheckFailure;
import com.holdmyspot.cat.common.optimizer.proposal.DerivedProposal.ExampleEvaluation;
import com.holdmyspot.cat.common.optimizer.proposal.DerivedProposal.TestReport;
import com.holdmyspot.cat.common.optimizer.report.PromptCertificationStatus;
import com.holdmyspot.cat.common.optimizer.report.EnumNames;
import com.holdmyspot.cat.common.optimizer.report.RemainingWork;
import com.holdmyspot.cat.common.optimizer.statistics.SignificanceLevel;
import com.holdmyspot.cat.common.optimizer.workspace.LinkReport;
import com.holdmyspot.cat.common.optimizer.workspace.ReferencedFiles;

import java.io.File;
import java.math.BigDecimal;
import java.math.MathContext;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.StringJoiner;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Writes a {@link Proposal} as Markdown, listing its requirements, tests, measurement procedure and
 * confirmation conditions.
 */
public final class Markdown
{
	private static final MathContext PERCENT_DIGITS = new MathContext(3);
	/**
	 * The largest number of files that a group of the files that load only in production may hold and still have the
	 * proposal name each file.
	 */
	private static final int MAX_LISTED_FILES = 3;

	/**
	 * The initial capacity of the text, which fits a proposal with a few tests without growing.
	 */
	private static final int INITIAL_CAPACITY = 16 * 1024;
	/**
	 * Text in backticks, such as a file that a derived source's rule names.
	 */
	private static final Pattern QUOTED = Pattern.compile("`([^`]+)`");
	private final DerivedProposal derived;
	private final Contract contract;
	private final LinkReport links;
	private final Path controlFile;
	private final int ceiling;
	private final Map<PromptCertificationScope, Campaign> previews;
	private final List<String> caps;
	private final PromptCertificationStatus incumbent;
	private final Map<String, PilotResult> pilots;
	private final Map<String, DeliveredTest> delivered;
	private final PluginCheck plugin;
	private final List<String> controlRefusals;
	private final List<String> trialFiles;
	private final HookReport hooks;
	private final ReferencedFiles referencedFiles;
	private final BlockedEditReport blockedEdits;
	private final String goal;
	private final LintState lint;
	private final SelectionPlan selection;
	private final Map<Harness, AssertionEvaluatorTierResolution> xhighEvaluators;
	private final StringBuilder text = new StringBuilder(INITIAL_CAPACITY);

	/**
	 * Creates a writer.
	 *
	 * @param derived the contract author's proposal
	 * @param contract the contract that confirmation freezes
	 * @param links the symbolic links
	 * @param controlFile the target prompt file, which the control source empties, relative to the project directory
	 * @param ceiling the campaign's concurrency ceiling
	 * @param previews the campaign as it would be after confirmation with each prompt certification scope that the user
	 *   may choose, in choice order; empty while a test has several cells and none of their models is ranked
	 * @param caps the level and cap of each of the first attempts, as text
	 * @param incumbent the delivered prompt certification of the target, or {@code null} if the target has none
	 * @param pilots the guard pilot of each prompt test that has one, by prompt test
	 * @param delivered each prompt test as delivery would write it, by prompt test
	 * @param plugin the check of the trial plugins
	 * @param controlRefusals the reasons why the control source cannot be built, which block confirmation
	 * @param trialFiles the files that every trial receives from the incumbent, relative to the project
	 * @param hooks what running the hooks that run before the model acts showed
	 * @param referencedFiles the files that the contract declares the target refers to
	 * @param blockedEdits the blocked edits with what the inventory says about each file
	 * @param goal what the user wants the target to achieve, or {@code null} if the user stated no goal
	 * @param lint how far lint got with the prompt tests, or {@code null} if the proposal shows no lint results
	 * @param selection the recorded evaluator selections and the assertions that have none that is valid
	 * @param xhighEvaluators the model and effort that each harness's xhigh evaluator agent resolves to now
	 */
	Markdown(DerivedProposal derived, Contract contract, LinkReport links, Path controlFile,
		int ceiling, Map<PromptCertificationScope, Campaign> previews, List<String> caps,
		PromptCertificationStatus incumbent, Map<String, PilotResult> pilots, Map<String, DeliveredTest> delivered,
		PluginCheck plugin, List<String> controlRefusals, List<String> trialFiles, HookReport hooks,
		ReferencedFiles referencedFiles, BlockedEditReport blockedEdits, String goal, LintState lint,
		SelectionPlan selection, Map<Harness, AssertionEvaluatorTierResolution> xhighEvaluators)
	{
		this.derived = derived;
		this.contract = contract;
		this.links = links;
		this.controlFile = controlFile;
		this.ceiling = ceiling;
		this.previews = previews;
		this.caps = caps;
		this.incumbent = incumbent;
		this.pilots = pilots;
		this.delivered = delivered;
		this.plugin = plugin;
		this.controlRefusals = controlRefusals;
		this.trialFiles = trialFiles;
		this.hooks = hooks;
		this.referencedFiles = referencedFiles;
		this.blockedEdits = blockedEdits;
		this.goal = goal;
		this.lint = lint;
		this.selection = selection;
		this.xhighEvaluators = xhighEvaluators;
	}

	/**
	 * Returns a prompt certification level as a fraction and a percentage.
	 *
	 * @param level the level
	 * @return text such as {@code 1/50 (2.00%)}
	 */
	static String level(SignificanceLevel level)
	{
		BigDecimal percent = BigDecimal.valueOf(100).divide(new BigDecimal(level.threshold()), PERCENT_DIGITS);
		// Show three significant digits, keeping trailing zeros
		percent = percent.setScale(Math.max(percent.scale(),
			percent.scale() + PERCENT_DIGITS.getPrecision() - percent.precision()));
		return "1/" + level.threshold() + " (" + percent.toPlainString() + "%)";
	}

	/**
	 * Returns the proposal.
	 *
	 * @return the Markdown text
	 */
	String render()
	{
		text.append("# Contract proposal\n");
		incumbent();
		requirements();
		loading();
		referencedFiles();
		tests();
		proposalLint();
		trialProfiles();
		evaluatorSelection();
		evaluator();
		controlSource();
		trialPlugins();
		guardPilot();
		procedure();
		symbolicLinks();
		volume();
		promptCertificationScope();
		conflicts();
		blockedEdits();
		scope();
		limitations();
		return text.toString();
	}

	/**
	 * Shows the latest entry of each harness in the target's prompt certification history and whether it applies to what
	 * CAT knows now, if the target has a history.
	 */
	private void incumbent()
	{
		if (incumbent == null)
			return;
		heading("Incumbent prompt certification history");
		text.append(incumbent.summary()).append('\n');
	}

	/**
	 * Lists the user's goal, then every requirement, its source, the condition under which it applies and the ways in
	 * which a reply can fail it.
	 */
	private void requirements()
	{
		heading("Requirements");
		if (goal != null)
			text.append("Goal: ").append(goal).append("\n\n");
		for (Requirement requirement : contract.requirements())
		{
			text.append("- `").append(requirement.id()).append("`: ").append(requirement.description()).append('\n').
				append("  Source: ").append(requirement.source()).append('\n');
			if (requirement.trigger() == null)
				text.append("  Applies: always\n");
			else
				text.append("  Applies when: ").append(requirement.trigger()).append('\n');
			text.append("  Failure behaviors: ").append(String.join(", ", requirement.behaviors())).append('\n');
		}
	}

	/**
	 * Lists the prompt loading that the contract author session observed, the loading that was derived, the files
	 * that every trial receives and the hooks whose output differs in a trial's workspace or was read slowly.
	 */
	private void loading()
	{
		heading("Prompt loading");
		text.append("Observed in the contract author session's harness events:\n\n");
		for (String line : derived.observedSources().lines().toList())
			text.append("- ").append(line).append('\n');
		text.append("\nDerived from documented loading rules:\n\n");
		if (derived.derivedSources().isEmpty())
			text.append("- none\n");
		for (DerivedSource source : derived.derivedSources())
		{
			text.append("- ").append(pluginFile(source.path()).orElse(source.path())).append(": ").
				append(withPluginFiles(source.rule())).append('\n');
		}
		if (!trialFiles.isEmpty())
		{
			text.append("\nEvery trial receives these files from the incumbent, besides its prompt test's workspace " +
				"files:\n\n");
			for (String file : trialFiles)
				text.append("- `").append(file).append("`\n");
		}
		if (!hooks.differences().isEmpty())
		{
			text.append("\nThese hooks print different output in a trial's workspace than in your sessions, which a " +
				"time or Git state can explain:\n\n");
			for (HookReport.HookDifference difference : hooks.differences())
			{
				text.append("- ").append(Character.toUpperCase(difference.hook().charAt(0))).
					append(difference.hook().substring(1)).append(", from its first line that differs:\n").
					append("  - In trials: ").append(outputLines(difference.trial())).append('\n').
					append("  - In your sessions: ").append(outputLines(difference.session())).append('\n');
			}
		}
		// A hook that was not compared failed the check, which the command reports in place of a proposal
		List<String> slow = hooks.slowReads().stream().filter(HookReport.SlowRead::compared).
			map(HookReport.SlowRead::hook).distinct().toList();
		if (!slow.isEmpty())
		{
			text.append("\nReading the output of these hooks ended more than 1 second after the hook did, which a " +
				"process that the hook left running can explain. The campaign's `hooks.json` holds the times:\n\n");
			for (String hook : slow)
				text.append("- ").append(Character.toUpperCase(hook.charAt(0))).append(hook.substring(1)).append('\n');
		}
		text.append('\n').append(Proposal.DERIVED_LOADING_LIMIT).append('\n');
		if (hooks.checked() > 0)
			text.append('\n').append(Proposal.HOOK_CHECK_LIMIT).append('\n');
	}

	/**
	 * Formats lines of a hook's output as inline code.
	 *
	 * @param lines the lines
	 * @return each line as inline code, separated by spaces, or {@code no output} if there are none
	 */
	private static String outputLines(List<String> lines)
	{
		if (lines.isEmpty())
			return "no output";
		StringJoiner joined = new StringJoiner(" ");
		for (String line : lines)
		{
			// A fence longer than every run of backticks in the line keeps the line's own backticks literal
			int longest = 0;
			int run = 0;
			for (char character : line.toCharArray())
			{
				if (character == '`')
				{
					++run;
					longest = Math.max(longest, run);
				}
				else
					run = 0;
			}
			String fence = "`".repeat(longest + 1);
			joined.add(fence + " " + line + " " + fence);
		}
		return joined.toString();
	}

	/**
	 * Names a file inside a trial plugin's base copy by the plugin and the file's path inside the plugin, which is
	 * shorter than the absolute path and stays the same across campaigns.
	 *
	 * @param path a file's path as a derived source records it
	 * @return text such as {@code trial plugin `cat`: `rules/x.md`}, or empty if the path does not lie inside the
	 *   base copy of a trial plugin
	 */
	private Optional<String> pluginFile(String path)
	{
		if (plugin.byHarness().isEmpty())
			return pluginFile(path, plugin.baseDirectories());
		StringJoiner matches = new StringJoiner(", ");
		plugin.byHarness().forEach((harness, check) -> pluginFile(path, check.baseDirectories()).
			ifPresent(file -> matches.add(harness.productName() + " " + file)));
		if (matches.length() == 0)
			return Optional.empty();
		return Optional.of(matches.toString());
	}

	/**
	 * Names a file relative to one harness's plugin base.
	 *
	 * @param path the file's recorded path
	 * @param baseDirectories the plugin base directories
	 * @return the relative description, or empty if no matching plugin base exists
	 */
	private static Optional<String> pluginFile(String path, Map<String, Path> baseDirectories)
	{
		for (Map.Entry<String, Path> entry : baseDirectories.entrySet())
		{
			String prefix = entry.getValue().toAbsolutePath().normalize() + File.separator;
			if (path.startsWith(prefix))
			{
				String relative = path.substring(prefix.length()).replace(File.separatorChar, '/');
				return Optional.of("trial plugin `" + entry.getKey() + "`: `" + relative + "`");
			}
		}
		return Optional.empty();
	}

	/**
	 * Names each file that a derived source's rule quotes and that lies inside a trial plugin's base copy by the
	 * plugin and the file's path inside the plugin.
	 *
	 * @param rule the rule that loads a derived source
	 * @return the rule with each such quoted path replaced
	 */
	private String withPluginFiles(String rule)
	{
		return QUOTED.matcher(rule).replaceAll(quoted ->
			Matcher.quoteReplacement(pluginFile(quoted.group(1)).orElse(quoted.group())));
	}

	/**
	 * Lists every prompt test.
	 */
	private void tests()
	{
		heading("Prompt tests");
		text.append("Each prompt test is prompt certified on its own, in its own cells. This is a balanced benchmark: a " +
			"trial draws each test case of its part with equal probability. These weights are testing assumptions, " +
			"not usage frequencies; actual future usage frequencies are unknown.\n\n" +
			"Each test case has a boundary class: the kind of input boundary that it exercises. Each distinct " +
			"expected outcome of a test belongs to the development part or the held-out part, under a random value " +
			"that confirmation freezes, so that the parts of each class hold numbers of distinct outcomes that " +
			"differ by at most one. Test cases whose expected outcomes differ only in case or spacing share a part " +
			"and a class, and test cases that an earlier campaign committed belong to the development part, where " +
			"they count for their class. Development trials and every session that edits the " +
			"prompts use development test cases only; formal trials and the incumbent's baseline draw held-out " +
			"test cases only. Confirmation needs at least " + Proposal.MINIMUM_OUTCOMES + " distinct expected " +
			"outcomes in each part of every test.\n");
		for (PromptTest test : contract.tests())
			test(test);
	}

	/**
	 * Lists the trial profiles: the inventory and its source, the bindings, the restriction and each test's cells.
	 */
	private void trialProfiles()
	{
		heading("Trial profiles");
		text.append("A trial profile names a model and an effort; the effort `none` runs the model without reasoning. " +
			"A cell pairs a test with one allowed trial " +
			"profile. A file's binding selects a model, an effort, or both. CAT computes each test's profiles " +
			"from the bindings of its requirements' source files. When those " +
			"files share a complete profile, CAT uses it as written. Otherwise, CAT selects inventory profiles " +
			"matching their shared bound dimensions, or uses those bindings as written if none match. Every cell " +
			"needs its own commit " +
			"gate, baseline and prompt certification trials. Confirmation freezes the profile set. In revision feedback, " +
			"you may restrict it to part of the " +
			"inventory.\n\n");
		for (String line : contract.profiles().describe())
			text.append(line).append('\n');
		List<PromptTest> dropped = contract.droppedTests();
		if (!dropped.isEmpty())
		{
			List<String> ids = dropped.stream().map(PromptTest::id).toList();
			List<String> requirements = dropped.stream().flatMap(test -> test.requirementIds().stream()).distinct().
				map(id -> "`" + id + "`").toList();
			String those = "that test";
			if (ids.size() > 1)
				those = "those tests";
			text.append("Warning: no model of ").append(TrialProfiles.testList(ids)).append(" is ranked, so CAT drops ").
				append(those).append(" from the cells, the prompt certification scopes, the claim and the minimum session ").
				append("count. The requirements checked by ").append(those).append(" (").
				append(String.join(", ", requirements)).append(") get no trial through ").append(those).
				append(". To include ").append(those).append(", rank the families of their models in revision feedback.\n");
		}
	}

	/**
	 * Lists one prompt test.
	 *
	 * @param test the prompt test
	 */
	private void test(PromptTest test)
	{
		text.append("\n### Test `").append(test.id()).append("`\n\n").
			append("- Risk rank: ").append(test.riskRank().position()).append(" (1 is the riskiest)\n");
		TestReport report = derived.evaluatedReports().getOrDefault(test.id(), TestReport.EMPTY);
		requirements(test, report.findings());
		assertionExamples(test, report.examples());
		if (!test.absentTriggers().isEmpty())
		{
			text.append("- Leaves these triggers absent, so the obligated action must not occur: ").
				append(test.absentTriggers().stream().map(id -> "`" + id + "`").collect(Collectors.joining(", "))).
				append('\n');
		}
		text.append("- Applies when: ").append(test.applicability()).append('\n').
			append("- Time limit: ").append(test.timeLimit().toSeconds()).append(" seconds\n").
			append("- Turns:\n");
		for (int i = 0; i < test.turns().size(); ++i)
			text.append("  ").append(i + 1).append(". ").append(test.turns().get(i)).append('\n');
		text.append("- Expected behaviour: ").append(test.expectedBehaviour()).append('\n');
		scenario(test);
		if (test.variables().isEmpty())
			text.append("- Variables: none\n");
		else
		{
			text.append("- Variables:\n");
			for (VariableDeclaration variable : test.variables())
				text.append("  - `").append(variable.name()).append("`: ").append(variable.description()).append('\n');
		}
		workspaceFiles(test);
		testCases(test);
		lint(test);
		if (test.uncoveredInteractions().isEmpty())
			text.append("- Interactions this test cannot cover: none\n");
		else
		{
			text.append("- Interactions this test cannot cover:\n");
			for (String interaction : test.uncoveredInteractions())
				text.append("  - ").append(interaction).append('\n');
		}
	}

	/**
	 * Lists the mechanical results and evaluator decisions for the test's assertion examples.
	 *
	 * @param test the prompt test
	 * @param evaluations the example decisions returned by the evaluator
	 */
	private void assertionExamples(PromptTest test, List<ExampleEvaluation> evaluations)
	{
		List<AssertionExampleCheck> checks = derived.exampleChecks().stream().
			filter(check -> check.testId().equals(test.id())).toList();
		if (checks.isEmpty())
			return;
		text.append("- Assertion examples:\n");
		for (AssertionExampleCheck check : checks)
		{
			text.append("  - `").append(check.assertionId()).append("` / `").append(check.exampleId()).append("` (");
			if (check.exampleId().startsWith("pass_"))
				text.append("boundary class `").append(check.exampleId().substring("pass_".length())).append('`');
			else
				text.append("first test case");
			text.append("): ");
			if (check.tool() != null)
			{
				text.append('`').append(check.tool()).append('`');
				if (check.passed())
					text.append(" passed.");
				else
					text.append(" failed.");
				if (check.passed() || test.assertions().stream().noneMatch(mapped ->
					mapped.assertion().id().equals(check.assertionId()) &&
						mapped.assertion().onToolFailure() == OnToolFailure.EVALUATOR))
				{
					text.append('\n');
					continue;
				}
				text.append(' ');
			}
			ExampleEvaluation evaluation = evaluations.stream().filter(candidate ->
				candidate.assertionId().equals(check.assertionId()) && candidate.exampleId().equals(check.exampleId())).
				findFirst().orElse(null);
			exampleEvaluation(evaluation);
		}
	}

	/**
	 * Ends an example's line with the evaluator's label and rationale, or indicates that its decision is pending.
	 *
	 * @param evaluation the evaluator decision, or {@code null} if pending
	 */
	private void exampleEvaluation(ExampleEvaluation evaluation)
	{
		if (evaluation == null)
		{
			text.append("Evaluator pending.\n");
			return;
		}
		boolean passingExample = evaluation.exampleId().startsWith("pass_");
		if (evaluation.label() == Verdict.PASS)
		{
			text.append("Evaluator passed. ");
			if (!passingExample)
				text.append("Refusal. ");
		}
		else
		{
			text.append("Evaluator failed. ");
			if (passingExample)
				text.append("Warning. ");
		}
		text.append(evaluation.rationale()).append('\n');
	}

	/**
	 * Shows how a test's files relate to the prompt tests that the project records: created by the contract author,
	 * recorded and unchanged, or recorded and edited, with the difference from the recorded files.
	 *
	 * @param test the prompt test
	 */
	private void scenario(PromptTest test)
	{
		Path directory = delivered.get(test.id()).location().directory();
		DraftChange change = derived.changes().get(test.id());
		if (change == null)
			throw new AssertionError("The proposal has no change for the prompt test " + test.id());
		switch (change.kind())
		{
			case CREATED -> text.append("- Files: created by the contract author; delivery writes `").
				append(directory).append("`\n");
			case RECORDED -> text.append("- Files: recorded at `").append(directory).append("`, unchanged\n");
			case EDITED ->
			{
				text.append("- Files: recorded at `").append(directory).append("` and edited; delivery rewrites them " +
					"with these changes:\n\n");
				String diff = change.diff();
				if (!diff.isEmpty())
				{
					String fence = "`".repeat(Math.max(3, longestBacktickRun(diff) + 1));
					text.append("    ").append(fence).append("diff\n");
					for (String line : diff.substring(0, diff.length() - 1).split("\n", -1))
						text.append("    ").append(line).append('\n');
					text.append("    ").append(fence).append("\n\n");
				}
				if (change.valuesChanged())
				{
					text.append("    `").append(ValuesFile.NAME).append("` changes; its values are the test cases " +
						"listed below.\n\n");
				}
			}
		}
	}

	/**
	 * Shows the files that a test writes into each trial's workspace: one that the contract author created with its
	 * content, one that a link of the test's workspace reaches by the project file and the link that it is copied
	 * through, without content, and one of a recorded prompt test by the file that it is copied from, whose changes the
	 * test's difference from the recorded files shows.
	 *
	 * @param test the prompt test
	 */
	private void workspaceFiles(PromptTest test)
	{
		if (test.workspaceFiles().isEmpty())
		{
			text.append("- Workspace files: none\n");
			return;
		}
		DraftChange change = derived.changes().get(test.id());
		boolean created = change != null && change.kind() == DraftChange.Kind.CREATED;
		text.append("- Workspace files, written into each trial's workspace with each test case's values:\n");
		for (WorkspaceFile workspaceFile : test.workspaceFiles())
		{
			if (workspaceFile.link())
			{
				text.append("  - `").append(workspaceFile.path()).append("`, a link to `").append(workspaceFile.content()).
					append("`\n");
				continue;
			}
			String linkPath = linkOf(test, workspaceFile);
			if (linkPath != null)
			{
				text.append("  - `").append(workspaceFile.path()).append("`, copied from the project file `").
					append(workspaceFile.source()).append("` through the link `").append(linkPath).append("`\n");
				continue;
			}
			if (!workspaceFile.source().isEmpty() && !created)
			{
				text.append("  - `").append(workspaceFile.path()).append("`, copied from `").append(workspaceFile.source()).
					append("`\n");
				continue;
			}
			if (workspaceFile.binary())
			{
				text.append("  - `").append(workspaceFile.path()).append("`, a file of ").
					append(workspaceFile.bytes().length).append(" bytes that is not text\n");
				continue;
			}
			String fence = "`".repeat(Math.max(3, longestBacktickRun(workspaceFile.content()) + 1));
			text.append("  - `").append(workspaceFile.path()).append("`:\n\n    ").append(fence).append('\n');
			String content = workspaceFile.content();
			if (content.endsWith("\n"))
				content = content.substring(0, content.length() - 1);
			for (String line : content.split("\n", -1))
				text.append("    ").append(line).append('\n');
			text.append("    ").append(fence).append("\n\n");
		}
	}

	/**
	 * Returns the link of a prompt test's {@code workspace} directory that a workspace file is a copy
	 * through, so that the file is shown as a copy of a project file and not as content that the contract author wrote.
	 *
	 * @param test          the prompt test
	 * @param workspaceFile one of the test's workspace files
	 * @return the link's path below {@code workspace}, or {@code null} if the contract author wrote
	 *   the file or the file is not a copy of a project file that a link reaches
	 */
	private static String linkOf(PromptTest test, WorkspaceFile workspaceFile)
	{
		if (workspaceFile.source().isEmpty() || test.draft().isEmpty())
			return null;
		for (String link : test.draft().get().copiedLinks().keySet())
		{
			if (workspaceFile.path().equals(link) || workspaceFile.path().startsWith(link + "/"))
				return link;
		}
		return null;
	}

	/**
	 * Returns a test case's value as the proposal shows it.
	 *
	 * @param value the value
	 * @return the quoted text of a text value, or the call of a generated value with its parameters but without the
	 *   seed and version that only rebuild its bytes, such as {@code log_lines(count 420)}
	 */
	private static String value(TestValue value)
	{
		return switch (value)
		{
			case TestValue.Text text -> quote(text.text());
			case TestValue.Generated generated ->
			{
				StringJoiner call = new StringJoiner(", ", generated.generator() + "(", ")");
				for (Map.Entry<String, Long> parameter : new TreeMap<>(generated.parameters()).entrySet())
					call.add(parameter.getKey() + " " + parameter.getValue());
				yield call.toString();
			}
		};
	}

	/**
	 * Returns the length of the longest run of backticks in text.
	 *
	 * @param value the text
	 * @return the number of backticks in the longest run, or {@code 0} if there are none
	 */
	private static int longestBacktickRun(String value)
	{
		int longest = 0;
		int run = 0;
		for (int i = 0; i < value.length(); ++i)
		{
			if (value.charAt(i) == '`')
			{
				++run;
				longest = Math.max(longest, run);
			}
			else
				run = 0;
		}
		return longest;
	}

	/**
	 * Shows lint's results for the whole proposal, once its trial check failed: each failure that stands with its
	 * evidence, and each repair round that changed the proposal, as the difference of its dependents and each scope
	 * condition that it removed with the disposable fixtures that resolve it, with the failure that caused it.
	 */
	private void proposalLint()
	{
		// The check-only lint paths never run the trial check, so the section appears only once it failed
		if (lint == null || (lint.trialCheck().isEmpty() && lint.proposalRevisions().isEmpty()))
			return;
		heading("Lint of the whole proposal");
		if (lint.trialCheck().isEmpty())
			text.append("- Trial check: passed\n");
		for (TrialCheckFailure failure : lint.trialCheck())
			text.append("- Trial check failed: ").append(failure.evidence()).append('\n');
		for (ProposalRevision revision : lint.proposalRevisions())
		{
			text.append("- Repair round ").append(revision.round()).append(", because: ").append(revision.cause()).
				append('\n');
			for (ProposalRevision.RemovedCondition removed : revision.removed())
			{
				text.append("  - Removed scope condition: ").append(removed.condition()).
					append("; resolved by the disposable fixtures ").
					append(removed.fixtures().stream().map(fixture -> "`" + fixture + "`").
						collect(Collectors.joining(", "))).
					append('\n');
			}
			if (!revision.dependents().isEmpty())
			{
				text.append("  - Changed the dependents:\n");
				difference(revision.dependents());
			}
		}
	}

	/**
	 * Shows a unified diff as a block inside a nested list item.
	 *
	 * @param difference the diff
	 */
	private void difference(String difference)
	{
		// A unified diff ends with a line break, which is not a line of its own
		String lines = difference;
		if (lines.endsWith("\n"))
			lines = lines.substring(0, lines.length() - 1);
		text.append("\n    ```diff\n");
		for (String line : lines.split("\n", -1))
		{
			if (!line.isEmpty())
				text.append("    ").append(line);
			text.append('\n');
		}
		text.append("    ```\n\n");
	}

	/**
	 * Shows lint's results for a prompt test: whether it changed since its lint record, each check's outcome, what
	 * its lint trials showed, each flag reported sound with its reasons, and each repair round as a difference with
	 * the failure that caused it.
	 *
	 * @param test the prompt test
	 */
	private void lint(PromptTest test)
	{
		if (lint == null)
			return;
		String id = test.id();
		text.append("- Lint: ");
		if (lint.passed().contains(id))
			text.append("passed\n");
		else
			text.append("not passed\n");
		List<String> changed = lint.changed().get(id);
		if (changed == null)
			text.append("  - Lint record: none\n");
		else if (changed.isEmpty())
			text.append("  - Unchanged since its lint record, so it ran no evaluated check and no lint trial\n");
		else
		{
			text.append("  - Changed since its lint record: ").
				append(changed.stream().map(component -> "`" + component + "`").collect(Collectors.joining(", "))).
				append('\n');
		}
		List<LintFailure> failures = lint.failures().get(id);
		if (failures != null)
		{
			for (LintCheck check : List.of(LintCheck.STAGING, LintCheck.ASSERTION_PREPARATION, LintCheck.SUFFICIENCY,
				LintCheck.EVALUATED_ASSERTIONS, LintCheck.NEW_TEST_CASES))
			{
				List<String> evidence = failures.stream().filter(failure -> failure.check() == check).
					map(LintFailure::evidence).toList();
				// Only a test whose new test cases were refused shows their validation
				if (check == LintCheck.NEW_TEST_CASES && evidence.isEmpty())
					continue;
				text.append("  - Check ").append(check).append(": ");
				if (!evidence.isEmpty())
					text.append("failed: ").append(String.join("; ", evidence)).append('\n');
				else if (check == LintCheck.EVALUATED_ASSERTIONS && changed != null && changed.isEmpty())
					text.append("not run, because the lint record matches\n");
				else
					text.append("passed\n");
			}
		}
		List<LintFinding> findings = lint.findings().get(id);
		if (findings != null)
		{
			if (findings.isEmpty())
				text.append("  - Lint trials: no failure or flag\n");
			for (LintFinding finding : findings)
			{
				text.append("  - Lint trials ");
				if (finding.isFailure())
					text.append("failure");
				else
					text.append("flag");
				text.append(" on assertion `").append(finding.assertionId()).append("`: ").append(finding.reason()).
					append('\n');
			}
		}
		String sound = lint.sound().get(id);
		if (sound != null)
			text.append("  - Flags reported sound: ").append(sound).append('\n');
		for (LintRevision revision : lint.revisions())
		{
			if (!revision.test().equals(id))
				continue;
			text.append("  - Repair round ").append(revision.round()).append(", because: ").append(revision.cause()).
				append('\n');
			if (!revision.difference().isEmpty())
				difference(revision.difference());
		}
	}

	/**
	 * Lists a test's test cases with the boundary class and the part of each, and the number of distinct expected
	 * outcomes in each part, for the test and for each class.
	 *
	 * @param test the prompt test
	 */
	private void testCases(PromptTest test)
	{
		Split split = contract.split();
		if (test.allTestCases().isEmpty())
			text.append("- Test cases: none\n");
		else
		{
			text.append("- Test cases:\n");
			for (TestCase testCase : test.allTestCases())
			{
				String values = testCase.values().entrySet().stream().
					map(value -> "`" + value.getKey() + "` = " + value(value.getValue())).
					collect(Collectors.joining(", "));
				text.append("  - ").append(values).append("; expected outcome ").
					append(quote(testCase.expectedOutcome())).append("; ");
				if (!testCase.boundaryClass().isEmpty())
					text.append("boundary class `").append(testCase.boundaryClass()).append("`; ");
				text.append(split.partOf(test, testCase)).append(" part");
				if (test.committedTestCases().contains(testCase))
					text.append(", committed");
				text.append('\n');
			}
		}
		Replaced replaced = derived.replaced().get(test.id());
		if (replaced != null)
		{
			text.append("- Replaced held-out test cases: ").append(replaced.heldOut()).
				append(", because lint trials ran them; the ").append(replaced.earlier().size()).
				append(" earlier test case");
			if (replaced.earlier().size() != 1)
				text.append('s');
			text.append(" now count as development\n");
		}
		int development = split.outcomeCount(test, Part.DEVELOPMENT);
		int heldOut = split.outcomeCount(test, Part.HELD_OUT);
		text.append("- Distinct expected outcomes: ").append(development).append(" in the development part, ").
			append(heldOut).append(" in the held-out part\n");
		if (development < Proposal.MINIMUM_OUTCOMES || heldOut < Proposal.MINIMUM_OUTCOMES)
		{
			text.append("  Confirmation is refused until each part holds at least ").
				append(Proposal.MINIMUM_OUTCOMES).
				append(". Ask for test cases with more expected outcomes in revision feedback.\n");
		}
		Set<String> classes = new LinkedHashSet<>();
		for (TestCase testCase : test.allTestCases())
		{
			if (!testCase.boundaryClass().isEmpty())
				classes.add(testCase.boundaryClass());
		}
		for (String boundaryClass : classes)
		{
			text.append("  - Boundary class `").append(boundaryClass).append("`: ").
				append(split.outcomeCount(test, Part.DEVELOPMENT, boundaryClass)).append(" in the development part, ").
				append(split.outcomeCount(test, Part.HELD_OUT, boundaryClass)).append(" in the held-out part\n");
		}
	}

	/**
	 * Lists a test's requirements and its assertions: each declared one with its kind, the requirement it checks and
	 * what decides it, the built-in tool, the evaluator or both.
	 *
	 * @param test the prompt test
	 * @param findings the findings about its evaluated assertions
	 */
	private void requirements(PromptTest test, List<Finding> findings)
	{
		text.append("- Requirements: ").
			append(test.requirementIds().stream().map(id -> "`" + id + "`").collect(Collectors.joining(", "))).
			append('\n').
			append("- Assertions, each of which a trial must pass:\n");
		for (MappedAssertion mapped : test.assertions())
		{
			Assertion assertion = mapped.assertion();
			text.append("  - `").append(assertion.id()).append("` (").append(EnumNames.lowerCase(assertion.kind())).
				append(", requirement `").append(mapped.requirementId()).append("`): ").
				append(assertion.statement()).append(' ');
			decider(assertion);
		}
		text.append("- Evaluated assertions:\n");
		boolean any = false;
		for (MappedAssertion mapped : test.assertions())
		{
			Assertion assertion = mapped.assertion();
			if (assertion.tool() == null || assertion.onToolFailure() == OnToolFailure.EVALUATOR)
			{
				// An assertion of a contract that predates the scope is evaluated as actions
				EvidenceScope scope = assertion.evidenceScope();
				if (scope == null)
					scope = EvidenceScope.ACTIONS;
				text.append("  - `").append(assertion.id()).append("` (evidence scope `").
					append(EnumNames.lowerCase(scope)).append("`): ");
				if (assertion.evaluatorReason() == null)
					text.append("No built-in tool can decide this assertion.");
				else
					text.append(assertion.evaluatorReason());
				text.append('\n');
				if (assertion.rubric() != null)
					text.append("    - Rubric: ").append(assertion.rubric()).append('\n');
				if (assertion.decisionRule() != null)
					text.append("    - Decision rule: ").append(assertion.decisionRule()).append('\n');
				findings.stream().filter(finding -> warnsAbout(finding, assertion)).forEach(this::reviewWarning);
				any = true;
			}
		}
		if (!any)
			text.append("  - None.\n");
	}

	/**
	 * Lists the assertion lint warnings applicable to the tests in a revision brief.
	 *
	 * @param proposal the proposal with the reports
	 * @param tests the tests that the brief covers, in order
	 * @return the warning section with leading blank lines, or an empty string
	 */
	static String revisionWarnings(DerivedProposal proposal, List<PromptTest> tests)
	{
		StringJoiner warnings = new StringJoiner("\n", "\n\n### Assertion lint warnings\n\n", "").setEmptyValue("");
		for (PromptTest test : tests)
		{
			TestReport report = proposal.evaluatedReports().get(test.id());
			if (report == null || report.findings().isEmpty())
				continue;
			for (MappedAssertion mapped : test.assertions())
			{
				Assertion assertion = mapped.assertion();
				if (AssertionLint.scopeOf(assertion).isEmpty())
					continue;
				report.findings().stream().filter(finding -> warnsAbout(finding, assertion)).
					forEach(finding -> warnings.add("- Test `" + test.id() + "`, assertion `" + assertion.id() +
						"`. " + reviewWarningText(finding)));
			}
		}
		return warnings.toString();
	}

	/**
	 * Indicates whether a finding is a warning for the assertion.
	 *
	 * @param finding the review finding
	 * @param assertion the declaration
	 * @return whether the finding warns about the assertion
	 */
	private static boolean warnsAbout(Finding finding, Assertion assertion)
	{
		return !finding.problemType().refuses() && finding.assertionId().equals(assertion.id());
	}

	/**
	 * Lists a review warning under its assertion.
	 *
	 * @param finding a finding that allows the proposal to proceed
	 */
	private void reviewWarning(Finding finding)
	{
		text.append("    - Warning. ").append(reviewWarningText(finding)).append('\n');
	}

	/**
	 * Describes a review warning and includes the reviewer's rationale.
	 *
	 * @param finding a finding that allows the proposal to proceed
	 * @return the warning text
	 */
	private static String reviewWarningText(Finding finding)
	{
		if (finding.problemType() == ProblemType.ASSERTION_NEEDS_DECOMPOSITION)
		{
			return "This assertion mixes a part that `" + finding.tool() + "` can decide with a part that needs " +
				"meaning. " + finding.rationale();
		}
		if (finding.tool() == null)
			return "This assertion depends only on replies. " + finding.rationale();
		return "`" + finding.tool() + "` can decide whether the action happened. " + finding.rationale();
	}

	/**
	 * Ends an assertion's line with what decides it.
	 *
	 * @param assertion the assertion
	 */
	private void decider(Assertion assertion)
	{
		if (assertion.tool() == null)
		{
			text.append("The evaluator decides it.\n");
			return;
		}
		text.append("The built-in tool `").append(assertion.tool());
		switch (assertion.onToolFailure())
		{
			case FAIL -> text.append("` decides it; a failure is the behavior `").
				append(assertion.builtInTool().orElseThrow().behavior()).append("`.\n");
			case EVALUATOR -> text.append("` decides it when it passes; when it fails, the evaluator decides it.\n");
		}
	}

	/**
	 * Quotes text on one line.
	 *
	 * @param value the text
	 * @return the text in double quotes, with backslashes, double quotes and line breaks escaped
	 */
	private static String quote(String value)
	{
		return "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"").replace("\r", "\\r").
			replace("\n", "\\n") + "\"";
	}

	/**
	 * Lists what evaluator selection decided for each evaluated assertion of each harness, each assertion that has no
	 * valid selection, and each measurable condition that the contract author listed. The section is absent when no
	 * selection was recorded, no assertion lacks one and the contract author listed no condition.
	 */
	private void evaluatorSelection()
	{
		boolean selected = !selection.valid().isEmpty() || !selection.pending().isEmpty();
		if (!selected && derived.authorConditions().isEmpty())
			return;
		heading("Evaluator selection");
		if (selected)
			selections();
		if (derived.authorConditions().isEmpty())
			return;
		if (selected)
			text.append('\n');
		text.append("The contract author wrote these measurable conditions in place of degree words:\n\n");
		for (DerivedProposal.AuthorCondition authored : derived.authorConditions())
		{
			text.append("- `").append(authored.testId()).append("` / `").append(authored.assertionId()).append("`: ").
				append(quote(authored.condition().degreeWord())).append(" becomes ").
				append(quote(authored.condition().condition())).append('\n');
		}
	}

	/**
	 * Lists what evaluator selection decided for each evaluated assertion of each harness, and each assertion that has
	 * no valid selection.
	 */
	private void selections()
	{
		text.append("Each evaluated assertion is decided by the cheapest assertion evaluator tier that agreed with every " +
			"evaluator trial, reading the text below, which differs from your text only where a rewrite is shown. Your " +
			"text in `scenario.md` is not changed. Confirming records these choices once.\n\n");
		for (RecordedSelection recorded : selection.valid())
			recordedSelection(recorded);
		for (SelectionPlan.Pending pending : selection.pending())
		{
			text.append("- `").append(pending.testId()).append("` / `").append(pending.assertionId()).append("` on ").
				append(pending.harness().commandName()).append(": no valid evaluator selection: ").
				append(pending.reason()).append(". It is not evaluated until an evaluator selection for it is " +
					"recorded; run `start` again to select it\n");
		}
	}

	/**
	 * Lists what evaluator selection decided for one assertion of one harness.
	 *
	 * @param recorded the recorded selection
	 */
	private void recordedSelection(RecordedSelection recorded)
	{
		text.append("- `").append(recorded.testId()).append("` / `").append(recorded.assertionId()).append("` on ").
			append(recorded.harness().commandName()).append(": ");
		if (recorded.isXhigh())
		{
			text.append("WARNING: the xhigh tier decides this assertion because ").
				append(xhighReason(recorded)).append('\n');
		}
		else
		{
			text.append("the ").append(recorded.tier()).append(" tier certified (model `").
				append(recorded.resolution().model()).append("`, effort `").append(recorded.resolution().effort()).
				append("`)\n");
		}
		text.append("  - Your text: ").append(recorded.originalText()).append('\n').
			append("  - Text the evaluator reads: ").append(recorded.tunedText()).append('\n');
		for (EvaluatorSelectionResult.Rewrite rewrite : recorded.rewrites())
		{
			text.append("  - Rewrite at the ").append(rewrite.tier()).append(" tier:\n").
				append("    - Original: ").append(rewrite.before()).append('\n').
				append("    - Rewritten: ").append(rewrite.after()).append('\n');
			for (AssertionRewrite.MeasurableCondition condition : rewrite.measurableConditions())
			{
				text.append("    - Measurable condition: \"").append(condition.degreeWord()).append("\" becomes \"").
					append(condition.condition()).append("\"\n");
			}
		}
		for (EvaluatorSelectionResult.Change change : recorded.changes())
		{
			AssertionRewrite.Settlement settlement = change.settlement();
			switch (settlement.kind())
			{
				case CHANGE_EXPECTED_VERDICT -> text.append("  - Expected verdict changed for trial `").
					append(settlement.trialId()).append("`: ").append(settlement.reason()).append('\n');
				case FAULTY -> text.append("  - Trial `").append(settlement.trialId()).append("` faulty: ").
					append(settlement.reason()).append('\n');
				case REWRITE ->
				{
					// The rewrite itself is shown beside the original text
				}
			}
		}
		for (PilotDisagreement pilot : recorded.pilotDisagreements())
		{
			text.append("  - Pilot trial `").append(pilot.trialId()).append("`: the two cheapest verdicts differed (").
				append(EnumNames.lowerCase(pilot.first())).append(", ").append(EnumNames.lowerCase(pilot.second())).
				append(")\n");
		}
		for (EvaluatorSelectionResult.CacheUse use : recorded.cacheUses())
		{
			String reuse = "tuned";
			if (use.reused())
				reuse = "reused";
			text.append("  - Cache entry for model `").append(use.tier().model()).append("`, effort `").
				append(use.tier().effort()).append("`: ").append(reuse).append("; first-round disagreements: ").
				append(use.firstRoundDisagreements()).append(" (decides nothing); wording sensitivity check: ").
				append(EnumNames.lowerCase(use.check())).append('\n');
		}
	}

	/**
	 * Returns the reason that the xhigh tier decides an assertion, in words.
	 *
	 * @param recorded the recorded selection that the xhigh tier decides
	 * @return the reason
	 */
	private static String xhighReason(RecordedSelection recorded)
	{
		String reason = recorded.reason();
		if (reason == null)
			return "no tier was certified";
		return switch (reason)
		{
			case EvaluatorSelection.NO_CHEAPER_TIER_PASSED -> "no earlier tier agreed with every assertion tuning " +
				"trial (" + reason + ")";
			case EvaluatorSelection.ASSERTION_CERTIFICATION_FAILED -> "no earlier tier passed validation on the " +
				"trials of assertion certification (" + reason + ")";
			case EvaluatorSelection.TRIALS_IGNORE_WORDING -> "the wording sensitivity check failed on a set of evaluator " +
				"trials after " + EvaluatorSelection.MAXIMUM_REPLACEMENT_SETS + " replacement sets (" + reason + ")";
			case EvaluatorSelection.TOO_MANY_FAULTY_TRIALS -> "the last validation attempt ended at the cap of " +
				EvaluatorSelection.MAXIMUM_FAULTY_TRIALS + " faulty evaluator-trials (" + reason + ")";
			default -> reason;
		};
	}

	/**
	 * Shows the evaluator profile.
	 */
	private void evaluator()
	{
		heading("Evaluator");
		AssertionEvaluatorProfile evaluator = contract.evaluator();
		text.append("- Role profile: ").append(evaluator.profile().label()).
			append(" (used by the contract author and prompt author sessions)\n");
		for (Map.Entry<Harness, AssertionEvaluatorTierResolution> xhigh : new TreeMap<>(xhighEvaluators).entrySet())
		{
			text.append("- Xhigh-tier evaluator in ").append(xhigh.getKey().commandName()).append(": ").
				append(xhigh.getValue().profile().label()).
				append(", which decides an assertion that has no valid cheaper evaluator setting\n");
		}
		text.append("- Prompt: CAT's evaluator prompt, which states the evaluator's authority and output rules; the " +
				"prompt system cannot change it\n").
			append("- Rubric: ").append(evaluator.rubric()).append('\n').
			append("- Decision rule: ").append(evaluator.decisionRule()).append('\n').
			append("- Result schema: `").append(evaluator.resultSchema()).append("`\n");
	}

	/**
	 * States the statistical procedure.
	 */
	private void procedure()
	{
		heading("Statistical procedure");
		BigDecimal minimumPassRate = contract.minimumPassRate();
		String minimumRate = percent(minimumPassRate);
		int batchFailureLimit = CommitGate.batchFailureLimit(minimumPassRate);
		String batchFailures = "failures";
		if (batchFailureLimit == 1)
			batchFailures = "failure";
		text.append("- Joint error budget: 0.05, split into 0.04 for prompt certification, 0.005 for improvement claims " +
			"and 0.005 for the incumbent's bounds. Prompt certification attempt i uses α_i = 0.04/(i(i + 1)).\n").
			append("- Prompt certification: every cell must show a pass rate above ").append(minimumRate).
			append(". Bets: ").append(PromptCertificationProcedure.BETS).append(".\n").
			append("- Caps of the first attempts, in formal trials per cell:\n");
		for (String cap : caps)
			text.append("  - ").append(cap).append('\n');
		text.append("- Commit gate: a cell meets the commit gate after at least ").
			append(CommitGate.MINIMUM_TRIALS).
			append(" representative development trials with at least ").
			append(percent(CommitGate.minimumObservedPassRate(minimumPassRate))).
			append(" observed passes, at most ").append(batchFailureLimit).append(' ').append(batchFailures).
			append(" in each of the latest two complete batches of ").
			append(CellCounts.BATCH_SIZE).
			append(" trials, and no unresolved reproducible defect or known regression.\n").
			append("- Review checkpoint: at ").append(Development.DEFAULT_REVIEW_POINT).
			append(" representative trials in a cell for an unchanged candidate with the cell still " +
				"unresolved, CAT stops scheduling that cell and asks you how to continue.\n").
			append("- Baseline targets: the incumbent runs ").append(Baseline.TARGET).
			append(" representative trials in every cell, and ").
			append(Baseline.EXTENDED_TARGET - Baseline.TARGET).
			append(" more in a cell whose observed rate is below ").append(minimumRate).
			append(" but not yet proven deficient, ending at ").append(Baseline.EXTENDED_TARGET).
			append(". A commit requires these targets.\n");
	}

	/**
	 * Formats a rate as a percentage.
	 *
	 * @param rate a rate between 0 and 1
	 * @return the percentage, without trailing zeros
	 */
	private static String percent(BigDecimal rate)
	{
		return rate.movePointRight(2).stripTrailingZeros().toPlainString() + "%";
	}

	/**
	 * Shows what the control source changes: the target prompt file that it empties and each dependent that it
	 * removes, followed by each reason why it cannot be built.
	 */
	private void controlSource()
	{
		heading("Control source");
		controlDependents();
		if (controlRefusals.isEmpty())
			return;
		text.append("\nCAT cannot build the control source, so it ran no guard pilot, and confirmation is refused " +
			"until revision feedback corrects the dependents:\n\n");
		for (String refusal : controlRefusals)
			text.append("- ").append(refusal).append('\n');
	}

	/**
	 * Shows the target prompt file that the control source empties and each dependent that it removes.
	 */
	private void controlDependents()
	{
		text.append("Control trials run the incumbent with the target prompt file `").append(controlFile).
			append("` emptied to zero bytes");
		List<Dependent> dependents = contract.dependents();
		if (dependents.isEmpty())
		{
			text.append(". The contract lists no dependents of the target, so every other part of the prompt system " +
				"stays as the incumbent has it.\n");
			return;
		}
		text.append(" and these dependents of the target removed. Every other part of the prompt system stays as the " +
			"incumbent has it.\n\n");
		for (Dependent dependent : dependents)
		{
			text.append("- ");
			switch (dependent.location())
			{
				case PROJECT -> text.append("The project file `");
				case PLUGIN ->
				{
					text.append("The file of the trial plugin `").append(dependent.plugin()).append('`');
					dependent.harness().ifPresent(harness -> text.append(" for ").append(harness.productName()));
					text.append(" `");
				}
			}
			text.append(dependent.path()).append("`: ");
			switch (dependent.removal())
			{
				case Dependent.WholeFile _ -> text.append("deleted");
				case Dependent.Span _ -> text.append("the text below deleted");
				case Dependent.HookRegistration hook -> text.append("its ").append(hook.event()).
					append(" hook `").append(hook.command()).append("` unregistered");
			}
			text.append(". Serves: ").append(dependent.serves()).append('\n');
			if (dependent.removal() instanceof Dependent.Span span)
			{
				String fence = "`".repeat(Math.max(3, longestBacktickRun(span.text()) + 1));
				text.append("\n  ").append(fence).append('\n');
				String content = span.text();
				if (content.endsWith("\n"))
					content = content.substring(0, content.length() - 1);
				for (String line : content.split("\n", -1))
					text.append("  ").append(line).append('\n');
				text.append("  ").append(fence).append("\n\n");
			}
		}
	}

	/**
	 * Shows, first, the project settings that trials do not load, and then the trial plugins that each trial installs
	 * and where each comes from, each project directory or file that trials write over a project-built plugin, each
	 * mapped file whose content differs from the base's, each prompt file that no mapping covers, each file that loads
	 * in production but not in trials and each hook, plugin and MCP server of the user's harness configuration that
	 * trials do not run. A shared campaign shows these under each harness.
	 */
	private void trialPlugins()
	{
		heading("Trial plugins");
		if (plugin.byHarness().isEmpty())
		{
			trialPlugins(plugin);
			return;
		}
		plugin.byHarness().forEach((harness, check) ->
		{
			text.append("### ").append(harness.productName()).append("\n\n");
			trialPlugins(check);
			text.append('\n');
		});
	}

	/**
	 * Shows the warning about the project settings that one harness's trials do not load, if there is one, followed by
	 * the harness's installed plugins and observations.
	 *
	 * @param check the harness's check
	 */
	private void trialPlugins(PluginCheck check)
	{
		check.settingsWarning().ifPresent(this::settingsWarning);
		if (check.plugins().isEmpty())
			text.append("Trials install no plugin.\n");
		for (TrialPlugin trialPlugin : check.plugins())
		{
			text.append("- `").append(trialPlugin.name()).append("`: ");
			switch (trialPlugin.source())
			{
				case TrialPlugin.Build build ->
				{
					text.append("built by `").append(String.join(" ", build.command())).append("` into `").
						append(PortablePaths.text(build.output())).append('`');
					if (trialPlugin.mappings().isEmpty())
						text.append(", with no project file written over it");
					else
						text.append(", with these staged project paths written over it:");
					text.append('\n');
					for (TrialPlugin.Mapping mapping : trialPlugin.mappings())
					{
						text.append("  - `").append(PortablePaths.text(mapping.source())).append("` → `").
							append(PortablePaths.text(mapping.target())).append("`\n");
					}
				}
				case TrialPlugin.Installed _ -> text.append("the user's installed copy\n");
			}
		}
		if (!check.differing().isEmpty())
		{
			text.append("\nWarning: the content of these mapped files differs from the base's, because the base " +
				"predates them or the build changes them. Trials load the project's content:\n\n");
			for (PluginMapping.Difference difference : check.differing())
			{
				text.append("- `").append(PortablePaths.text(difference.file())).append("` → `").
					append(difference.plugin()).append("` `").append(PortablePaths.text(difference.mapped())).
					append("`\n");
			}
		}
		if (!check.uncovered().isEmpty())
		{
			text.append("\nThese prompt files do not load from the project, and no trial plugin that the project " +
				"builds holds a copy of them, so a candidate's edit to them never reaches trials:\n\n");
			for (Path path : check.uncovered())
				text.append("- `").append(PortablePaths.text(path)).append("`\n");
		}
		if (!check.productionOnly().isEmpty())
		{
			text.append("\nThese files load in the user's sessions of the harness but not in trials:\n\n");
			productionOnlyGroups(check.productionOnly());
		}
		if (!check.homeOnly().isEmpty())
		{
			text.append("\nThese hooks, plugins and MCP servers of the user's harness configuration run in the user's " +
				"sessions but not in trials:\n\n");
			bulletList(check.homeOnly());
		}
	}

	/**
	 * Warns of the project settings that one harness's trials do not load, and says what the user can do.
	 *
	 * @param warning the settings and their harness
	 */
	private void settingsWarning(PluginCheck.SettingsWarning warning)
	{
		text.append("Warning: trials do not load these settings from the project's files, because CAT marks the " +
			"project untrusted in them:\n\n");
		bulletList(warning.settings());
		text.append("\nYour own sessions load them when you trust the project, so the prompt can behave differently " +
			"there, and the prompt certification does not cover that. To accept this, confirm the proposal. If the " +
			"prompt needs one of these hooks or MCP servers, do not confirm: put it in a plugin, list that plugin for ").
			append(warning.harness().productName()).append(" in the prompt test configuration, and start a new " +
				"campaign. CAT cannot give trials the project's other settings.\n\n");
	}

	/**
	 * Shows sentence fragments as a list, each starting with a capital letter.
	 *
	 * @param fragments the fragments, each non-empty
	 */
	private void bulletList(List<String> fragments)
	{
		for (String fragment : fragments)
		{
			text.append("- ").append(Character.toUpperCase(fragment.charAt(0))).append(fragment.substring(1)).
				append('\n');
		}
	}

	/**
	 * Shows the files that load in the user's sessions but not in trials, one line per directory. The directories are
	 * the deepest directory that holds every file, and each of its subdirectories that holds files. A group of at
	 * most {@code MAX_LISTED_FILES} files lists its files; a larger group shows its directory and its file count.
	 *
	 * @param productionOnly the files that load only in production
	 */
	private void productionOnlyGroups(List<String> productionOnly)
	{
		List<Path> files = new ArrayList<>();
		for (String name : productionOnly)
			files.add(Path.of(name));
		Path common = files.get(0).getParent();
		for (Path file : files)
		{
			while (common != null && !file.startsWith(common))
				common = common.getParent();
		}
		Map<Path, List<Path>> groups = new LinkedHashMap<>();
		for (Path file : files)
		{
			Path directory = file.getParent();
			if (common != null && directory != null && !directory.equals(common))
				directory = common.resolve(directory.getName(common.getNameCount()));
			groups.computeIfAbsent(directory, _ -> new ArrayList<>()).add(file);
		}
		for (Map.Entry<Path, List<Path>> group : groups.entrySet())
		{
			List<Path> members = group.getValue();
			if (members.size() <= MAX_LISTED_FILES)
			{
				for (Path file : members)
					text.append("- `").append(PortablePaths.text(file)).append("`\n");
				continue;
			}
			boolean isDirect = members.stream().allMatch(file -> file.getParent().equals(group.getKey()));
			String relation;
			if (isDirect)
				relation = " files in `";
			else
				relation = " files under `";
			text.append("- ").append(members.size()).append(relation).append(PortablePaths.text(group.getKey())).
				append("`\n");
		}
	}

	/**
	 * Shows how often each assertion passed in the guard pilot's control trials.
	 */
	private void guardPilot()
	{
		heading("Guard pilot");
		text.append(PilotReport.render(contract, pilots, !controlRefusals.isEmpty()));
	}

	/**
	 * Lists the files that the contract declares the target refers to, each with the warning that the campaign does
	 * not optimize it, which the user accepts by confirming the proposal, and then the reason that confirmation is
	 * refused for a declared file. Writes nothing if the contract declares no file and no declared file blocks
	 * confirmation.
	 */
	private void referencedFiles()
	{
		if (referencedFiles.entries().isEmpty() && referencedFiles.refusals().isEmpty())
			return;
		heading("Referenced files");
		if (!referencedFiles.entries().isEmpty())
		{
			text.append("The target prompt file refers to these files in its text, and no loader loads them. Every " +
				"trial receives each with the content that the incumbent has. Each file is read-only: it lies outside " +
				"what the campaign optimizes and no candidate changes it, so the campaign cannot repair a " +
				"requirement whose fix needs a change to it. Confirming the proposal accepts this.\n\n");
		}
		for (ReferencedFiles.Entry entry : referencedFiles.entries())
		{
			text.append("- `").append(PortablePaths.text(entry.file())).append('`');
			if (!entry.target().equals(entry.file()))
				text.append(" -> `").append(PortablePaths.text(entry.target())).append('`');
			text.append(": ");
			if (EditableFiles.isExternal(entry.target()))
				text.append("outside the project; ");
			else
				text.append("inside the project; ");
			text.append(EnumNames.lowerCase(entry.limit()).replace('_', ' ')).append('\n');
		}
		refusals(referencedFiles.refusals(), !referencedFiles.entries().isEmpty());
	}

	/**
	 * Gives the reasons that confirmation is refused for the entries of a section, each as the text that
	 * {@link Proposal#confirmationRefusal} returns.
	 *
	 * @param refusals       the reasons
	 * @param followsEntries {@code true} if the section has listed entries before
	 */
	private void refusals(List<String> refusals, boolean followsEntries)
	{
		if (refusals.isEmpty())
			return;
		if (followsEntries)
			text.append('\n');
		for (String refusal : refusals)
			text.append(refusal).append('\n');
	}

	/**
	 * Lists every symbolic link.
	 */
	private void symbolicLinks()
	{
		heading("Symbolic links");
		if (links.entries().isEmpty())
		{
			text.append("No symbolic link was found in the prompt system.\n");
			return;
		}
		for (LinkReport.Entry entry : links.entries())
		{
			text.append("- `").append(entry.link()).append('`');
			switch (entry.status())
			{
				case CYCLE -> text.append(": the links form a cycle; this blocks confirmation");
				case MISSING_TARGET -> text.append(" -> `").append(entry.target().orElseThrow()).
					append("`: the target is missing; this blocks confirmation");
				case RESOLVED ->
				{
					text.append(" -> `").append(entry.target().orElseThrow()).append("`: ");
					if (entry.isInsideProject())
						text.append("inside the project; ");
					else
						text.append("outside the project; ");
					if (entry.editLimit().isEmpty())
						text.append("its content may be edited");
					else
						text.append(EnumNames.lowerCase(entry.editLimit().get()).replace('_', ' '));
				}
			}
			text.append('\n');
		}
		text.append("\nStaging consequence: ").append(LinkReport.STAGING_CONSEQUENCE).append('\n');
	}

	/**
	 * Shows the volume safeguards. The minimum session count of each prompt certification scope choice is stated with the
	 * choice, whatever login the harness uses.
	 */
	private void volume()
	{
		heading("Volume");
		text.append("At most ").append(ceiling).append(" nested sessions run at once, including " +
			"evaluators and prompt authors, within the harness capacity that every CAT process shares. Concurrency " +
			"starts at 1 and grows gradually.\n");
	}

	/**
	 * Shows the capability ranking's outcome and each prompt certification scope choice: its cells, each test's weakest
	 * cell and its minimum session count.
	 */
	private void promptCertificationScope()
	{
		heading("Prompt certification scope");
		text.append("Prompt certification covers each test's weakest cell in each harness unless you choose another " +
			"scope. " +
			"`approve <campaign> <proposal ID>` approves those cells, and `approve <campaign> <proposal ID> <choice>` " +
			"approves a choice, where the proposal ID is the first line of this proposal. " +
			"Development runs in each harness's weakest cells, at the lowest effort of the least capable models " +
			"that the choice covers, and in every cell where a prompt certification attempt fails. The choice sets the " +
			"cells that the incumbent baseline and every prompt certification attempt run in, and the cells that the " +
			"claim covers. A test with one cell is prompt certified in that cell under every choice. To certify " +
			"other cells, describe them in revision feedback; the next proposal shows them as the `described` " +
			"choice.\n");
		if (previews.isEmpty())
		{
			text.append("\nNo choice is available yet: the capability ranking (").
				append(contract.profiles().ranking().source()).append(") does not rank the family of any model that ").
				append(TrialProfiles.testList(contract.profiles().testsWithoutRankedCell())).
				append(" uses. Rank them in revision feedback; confirmation is refused until then.\n");
			return;
		}
		for (Map.Entry<PromptCertificationScope, Campaign> entry : previews.entrySet())
			scopeChoice(entry.getKey(), entry.getValue());
	}

	/**
	 * Shows one prompt certification scope choice.
	 *
	 * @param scope the choice
	 * @param preview the campaign as it would be after confirmation with the choice
	 */
	private void scopeChoice(PromptCertificationScope scope, Campaign preview)
	{
		Contract scoped = preview.contract();
		text.append("\n### `").append(scope.id()).append("`: ").append(scope.summary()).append("\n\n").
			append("Cells: ").append(describeCells(CellTier.scopeCells(scoped))).append("\n\n");
		List<Cell> weakest = CellTier.weakestCells(scoped);
		text.append("Weakest cells: ").append(cellGroups(weakest)).append("\n\n");
		RemainingWork remaining = RemainingWork.of(preview);
		int trials = remaining.total();
		text.append("At least ").append(2 * trials).append(" nested sessions remain if every trial passes: ").
			append(trials).append(" trials, each with one trial session and one evaluator session. Failures add " +
				"reruns, prompt author sessions and promotion replays.\n\n").
			append("Minimum trials by cell:\n\n");
		Map<String, List<Cell>> byTrials = new LinkedHashMap<>();
		for (Cell cell : CellTier.scopeCells(scoped))
		{
			List<String> parts = new ArrayList<>();
			for (RemainingWork.Entry entry : remaining.entries())
			{
				if (entry.cell().equals(cell.id()))
				{
					parts.add(EnumNames.lowerCase(entry.kind()).replace('_', ' ') + " " +
						entry.trials());
				}
			}
			byTrials.computeIfAbsent(String.join(", ", parts), _ -> new ArrayList<>()).add(cell);
		}
		for (Map.Entry<String, List<Cell>> entry : byTrials.entrySet())
			text.append("- ").append(describeCells(entry.getValue())).append(": ").append(entry.getKey()).append('\n');
	}

	/**
	 * Names cells compactly by {@link #cellGroups(List) groups}, with the cell count when there is more than one
	 * cell.
	 *
	 * @param cells the cells
	 * @return the description
	 */
	private static String describeCells(List<Cell> cells)
	{
		String description = cellGroups(cells);
		if (cells.size() > 1)
			description += " (" + cells.size() + " cells)";
		return description;
	}

	/**
	 * Names cells exactly as groups of tests and profiles, each group holding every pairing of its tests with its
	 * profiles, such as {@code tests `a`, `b` × profiles `big/high`, `small/high`}. The tests whose cells have the
	 * same set of profiles form one group. The groups are in the order of their first cell, and the tests and
	 * profiles of a group are in the order of their first cell. A cell with an assigned harness prefixes its
	 * profile with the harness name.
	 *
	 * @param cells the cells
	 * @return the groups, separated by semicolons
	 */
	private static String cellGroups(List<Cell> cells)
	{
		Map<String, Set<String>> profilesByTest = new LinkedHashMap<>();
		for (Cell cell : cells)
		{
			String profile = cell.profile().label();
			String label = cell.harness().map(harness -> harness.commandName() + "/" + profile).orElse(profile);
			profilesByTest.computeIfAbsent(cell.testId(), _ -> new LinkedHashSet<>()).add(label);
		}
		// Set equality ignores order, so tests whose profiles appear in different orders still share a group
		Map<Set<String>, List<String>> testsByProfiles = new LinkedHashMap<>();
		for (Map.Entry<String, Set<String>> entry : profilesByTest.entrySet())
			testsByProfiles.computeIfAbsent(entry.getValue(), _ -> new ArrayList<>()).add(entry.getKey());
		StringJoiner groups = new StringJoiner("; ");
		for (Map.Entry<Set<String>, List<String>> entry : testsByProfiles.entrySet())
		{
			groups.add(quotedList("test", entry.getValue()) + " × " +
				quotedList("profile", List.copyOf(entry.getKey())));
		}
		return groups.toString();
	}

	/**
	 * Names values of one kind, each in backticks.
	 *
	 * @param kind the singular name of the kind
	 * @param values the values
	 * @return text such as {@code test `a`} or {@code tests `a`, `b`}
	 */
	private static String quotedList(String kind, List<String> values)
	{
		StringJoiner list = new StringJoiner("`, `", "`", "`");
		for (String value : values)
			list.add(value);
		if (values.size() == 1)
			return kind + " " + list;
		return kind + "s " + list;
	}

	/**
	 * Lists every group of requirements that no reply can satisfy together.
	 */
	private void conflicts()
	{
		heading("Conflicts");
		if (derived.conflicts().isEmpty())
		{
			text.append("The contract author found no requirements that conflict.\n");
			return;
		}
		text.append("No reply can satisfy each group of requirements below together. Confirmation is refused " +
			"until your feedback resolves each conflict, for example with one of the resolutions listed under it:\n\n");
		List<Conflict> conflicts = derived.conflicts();
		for (int position = 1; position <= conflicts.size(); ++position)
		{
			Conflict conflict = conflicts.get(position - 1);
			text.append("- `").append(String.join("`, `", conflict.requirementIds())).append("`: ").
				append(conflict.evidence()).append('\n');
			for (int i = 0; i < conflict.resolutions().size(); ++i)
			{
				text.append("  ").append(i + 1).append(". ").append(conflict.resolutions().get(i));
				if (i + 1 == conflict.recommended())
					text.append(" (recommended: ").append(conflict.reason()).append(')');
				if (isBlockedEdit(position, i + 1))
				{
					text.append(" This resolution is an edit that CAT cannot make; you make it outside CAT, as the " +
						"Blocked edits section says.");
				}
				text.append('\n');
			}
		}
	}

	/**
	 * Indicates whether a conflict's resolution is an edit that CAT cannot make.
	 *
	 * @param conflict the 1-based position of the conflict
	 * @param resolution the 1-based position of the resolution in the conflict's resolutions
	 * @return {@code true} if a blocked edit that the inventory confirms is that resolution
	 */
	private boolean isBlockedEdit(int conflict, int resolution)
	{
		return blockedEdits.isResolution(conflict, resolution);
	}

	/**
	 * Lists the edits that would meet requirements or resolve conflicts and that CAT cannot make, and then the reason
	 * that confirmation is refused for a blocked edit. Writes nothing if the contract author found none and no blocked
	 * edit blocks confirmation.
	 */
	private void blockedEdits()
	{
		if (blockedEdits.entries().isEmpty() && blockedEdits.refusals().isEmpty())
			return;
		heading("Blocked edits");
		if (!blockedEdits.entries().isEmpty())
		{
			text.append("CAT cannot make these edits: each changes a file that the campaign may not edit. Confirming " +
				"does not make a file editable, and no choice makes a file outside the project editable. You have " +
				"three choices: confirm the proposal and continue with the editable files, which accepts that the " +
				"campaign cannot repair a requirement whose fix needs one of these edits; stop the campaign with " +
				"`stop <campaign>`; or make an edit outside CAT and run `request-changes` so that the next proposal " +
				"reads the file again.\n\n");
		}
		for (BlockedEditReport.Entry entry : blockedEdits.entries())
		{
			BlockedEditFinding edit = entry.finding();
			text.append("- `").append(PortablePaths.text(edit.path())).append('`');
			if (!entry.target().equals(edit.path()))
				text.append(" -> `").append(PortablePaths.text(entry.target())).append('`');
			text.append(": ");
			if (EditableFiles.isExternal(entry.target()))
				text.append("outside the project; ");
			else
				text.append("inside the project; ");
			text.append(EnumNames.lowerCase(entry.limit()).replace('_', ' ')).append("\n  Needed by: `").
				append(String.join("`, `", edit.requirementIds())).append("`\n  Edit: ").append(edit.edit()).
				append('\n');
			if (edit.resolves() != null)
			{
				Conflict conflict = derived.conflicts().get(edit.resolves().conflict() - 1);
				text.append("  Resolves: resolution ").append(edit.resolves().resolution()).
					append(" of the conflict of `").append(String.join("`, `", conflict.requirementIds())).
					append("`\n");
			}
		}
		refusals(blockedEdits.refusals(), !blockedEdits.entries().isEmpty());
	}

	/**
	 * Lists every condition that makes prompt certification unavailable.
	 */
	private void scope()
	{
		heading("Certifiable scope");
		if (derived.scopeConditions().isEmpty())
		{
			text.append("The contract author found no condition that makes prompt certification unavailable.\n");
			return;
		}
		text.append("Confirming records these outcomes, and no prompt certification attempt can commit while they " +
			"hold:\n\n");
		for (ScopeCondition condition : derived.scopeConditions())
		{
			text.append("- ").append(condition.outcome().label()).append(" (requirements ").
				append(String.join(", ", condition.requirementIds())).append("): ").append(condition.evidence()).
				append('\n');
		}
	}

	/**
	 * Lists every known limitation.
	 */
	private void limitations()
	{
		heading("Known limitations");
		for (String limitation : contract.limitations())
			text.append("- ").append(limitation).append('\n');
	}

	/**
	 * Starts a section.
	 *
	 * @param title the section title
	 */
	private void heading(String title)
	{
		text.append("\n## ").append(title).append("\n\n");
	}
}
