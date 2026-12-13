package com.holdmyspot.cat.common.optimizer.report;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.campaign.Campaign;
import com.holdmyspot.cat.common.optimizer.campaign.CellTier;
import com.holdmyspot.cat.common.optimizer.campaign.Harness;
import com.holdmyspot.cat.common.optimizer.campaign.PromptSize;
import com.holdmyspot.cat.common.optimizer.contract.Assertion;
import com.holdmyspot.cat.common.optimizer.contract.AssertionKind;
import com.holdmyspot.cat.common.optimizer.contract.Cell;
import com.holdmyspot.cat.common.optimizer.contract.Contract;
import com.holdmyspot.cat.common.optimizer.contract.PromptCertificationScope;
import com.holdmyspot.cat.common.optimizer.contract.PromptTest;
import com.holdmyspot.cat.common.optimizer.contract.ProposalSchema;
import com.holdmyspot.cat.common.optimizer.execution.GuardPilot;
import com.holdmyspot.cat.common.optimizer.execution.PilotResult;
import com.holdmyspot.cat.common.optimizer.execution.PilotTrial;
import com.holdmyspot.cat.common.optimizer.inventory.Sha256;
import com.holdmyspot.cat.common.optimizer.proposal.Proposal;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;

/**
 * What the retained records of a confirmed campaign's guard pilot show about removing the target prompt file, and
 * what they leave unknown. The pilot's control trials ran the incumbent with the target emptied, so the records show
 * which assertions passed without the target's text, which failed and which outcomes are missing. The report joins
 * them to the confirmed prompt certification scope and to the measured cost of the incumbent.
 * <p>
 * Building and describing the report reads records only and starts no session: the report takes no object that
 * can start one. The evidence is not a tested deletion and not a prompt certification: the control trials left the
 * empty target in place, ran each test in one cell and drew development test cases only.
 * <p>
 * A record is matched to its test by the test's identifier and harness. The report then compares the definition of
 * the test that the record was made under with the definition that the confirmed contract gives the test, and
 * reports a record made under another definition as {@link Finding#OTHER_DEFINITION}. The report does not check the
 * other conditions that a record was made under, which are the files of the control source, the version of the
 * session environment and the version of the assertion evaluator: they cannot be recomputed from the campaign and
 * the records, so a record made under earlier ones is reported like any other, and {@link #limits()} tells the
 * reader so.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 *
 * @param scope              the prompt certification scope that the user chose
 * @param scopeCells         the number of cells in the prompt certification scope
 * @param targetSize         the measured size of the incumbent target prompt file
 * @param targetFile         the file name of the target prompt file
 * @param controlSourceLimit the limitation of control trials that the confirmed contract records: the emptied
 *                           target stays in place, so a file that references it still does. {@code null} if the
 *                           contract records no such limitation.
 * @param instructionFileOf  the campaign's harnesses that read the target as an instruction file, in whose place a
 *                           harness can load another file once the target is deleted
 * @param tests              the evidence of each test and harness, in contract order
 */
public record RemovalReport(PromptCertificationScope scope, int scopeCells, PromptSize targetSize, String targetFile,
	String controlSourceLimit, List<Harness> instructionFileOf, List<TestEvidence> tests)
{
	/**
	 * Why the reach of the target is unknown.
	 */
	public static final String REACH_UNAVAILABLE = "No record shows how often a session loads the target or how much " +
		"of its guidance reaches the agent.";
	/**
	 * Why the saving of a removal is unknown.
	 */
	public static final String SAVING_UNAVAILABLE = "No trials compare sessions with and without the target on the " +
		"same test cases and cache conditions, so no saving in tokens is claimed and no break-even number of uses can " +
		"be given.";
	/**
	 * What the pilot's control trials ran, and why that is not a tested deletion.
	 */
	public static final String CONTROL = "Control trials ran the incumbent with the target prompt file emptied to " +
		"zero bytes and left in place, and with the listed dependents removed. That is not a tested deletion: a " +
		"deletion can break a file that still references the target, or make a harness load another file in the " +
		"target's place, and neither happens while the empty file exists.";

	/**
	 * Creates a report.
	 *
	 * @param scope              the prompt certification scope that the user chose
	 * @param scopeCells         the number of cells in the prompt certification scope
	 * @param targetSize         the measured size of the incumbent target prompt file
	 * @param targetFile         the file name of the target prompt file
	 * @param controlSourceLimit the limitation of control trials that the confirmed contract records, or {@code null}
	 *                           if the contract records no such limitation
	 * @param instructionFileOf  the campaign's harnesses that read the target as an instruction file
	 * @param tests              the evidence of each test and harness, in contract order
	 * @throws NullPointerException     if any argument other than {@code controlSourceLimit} is null
	 * @throws IllegalArgumentException if {@code scopeCells} is not positive, or {@code targetFile} or
	 *                                  {@code controlSourceLimit} are blank
	 */
	public RemovalReport
	{
		requireThat(scope, "scope").isNotNull();
		requireThat(scopeCells, "scopeCells").isPositive();
		requireThat(targetSize, "targetSize").isNotNull();
		requireThat(targetFile, "targetFile").isNotBlank();
		if (controlSourceLimit != null)
			requireThat(controlSourceLimit, "controlSourceLimit").isNotBlank();
		instructionFileOf = List.copyOf(instructionFileOf);
		tests = List.copyOf(tests);
	}

	/**
	 * Joins the retained records of a campaign's guard pilot to its confirmed scope and measured cost.
	 *
	 * @param campaign     the campaign
	 * @param pilots       the retained records of the campaign's guard pilot, or {@code null} if the report shows no
	 *                     removal evidence
	 * @param schema       writes the definition of a prompt test, which the report compares with the definition that
	 *                     each record was made under, or {@code null} if {@code pilots} is null
	 * @param optimization the campaign's measured prompt sizes and trial inputs
	 * @return the report, or {@code null} if {@code pilots} is null, before a contract is confirmed, or while a
	 *   revision of the confirmed contract waits for confirmation, since the retained records may then describe the
	 *   revised proposal
	 * @throws NullPointerException if {@code campaign} or {@code optimization} are null, or if {@code pilots} is not
	 *                              null and {@code schema} is
	 */
	static RemovalReport of(Campaign campaign, List<PilotResult> pilots, ProposalSchema schema,
		OptimizationReport optimization)
	{
		requireThat(campaign, "campaign").isNotNull();
		requireThat(optimization, "optimization").isNotNull();
		if (pilots == null)
			return null;
		requireThat(schema, "schema").isNotNull();
		if (!campaign.isConfirmed() || campaign.revisionRequested())
			return null;
		Contract contract = campaign.contract();
		Map<String, PilotResult> pilotByKey = new HashMap<>();
		for (PilotResult pilot : pilots)
			pilotByKey.put(pilot.key(), pilot);
		boolean shared = contract.profiles().byHarness().size() > 1;
		List<Cell> scopeCells = CellTier.scopeCells(contract);
		List<Cell> weakestCells = CellTier.weakestCells(contract);
		List<TestEvidence> tests = new ArrayList<>();
		for (PromptTest test : contract.tests())
		{
			for (Cell weakest : weakestCells)
			{
				if (!weakest.testId().equals(test.id()))
					continue;
				Harness harness = weakest.harness().orElse(null);
				Harness keyHarness = null;
				if (shared)
					keyHarness = harness;
				PilotResult pilot = pilotByKey.get(PilotResult.key(test.id(), keyHarness));
				Sha256 definition = GuardPilot.definition(schema, contract, test, harness);
				List<String> cells = scopeCells.stream().filter(cell ->
					cell.testId().equals(test.id()) && cell.harness().equals(weakest.harness())).map(Cell::id).toList();
				tests.add(TestEvidence.of(contract, test, weakest.harness(), pilot, definition, cells, optimization));
			}
		}
		Path target = campaign.header().target();
		Set<Harness> harnesses = contract.profiles().byHarness().keySet();
		if (harnesses.isEmpty())
			harnesses = Set.of(campaign.header().harness());
		List<Harness> instructionFileOf = new ArrayList<>();
		for (Harness harness : Harness.values())
		{
			if (harnesses.contains(harness) && harness.isInstructionFile(target))
				instructionFileOf.add(harness);
		}
		String controlSourceLimit = null;
		if (contract.limitations().contains(Proposal.CONTROL_SOURCE_LIMIT))
			controlSourceLimit = Proposal.CONTROL_SOURCE_LIMIT;
		return new RemovalReport(contract.profiles().scope(), scopeCells.size(), optimization.incumbent(),
			target.getFileName().toString(), controlSourceLimit, instructionFileOf, tests);
	}

	/**
	 * Returns the conditions that the records show under which a removal can cost more than it saves: a test with an
	 * assertion that failed with the target emptied, and an empty target. The saving of removing a target that has
	 * text is unknown, so the statement of a failed assertion says that its comparison with the saving is unknown. The
	 * saving in instruction text of removing an empty target is known to be zero, so its statement says so and says
	 * that only the costs of a removal, which no record measures, are unknown. No statement says that the cost is the
	 * greater.
	 *
	 * @return the statements, which are empty if the records show no such condition
	 */
	public List<String> costConditions()
	{
		List<String> statements = new ArrayList<>();
		for (TestEvidence test : tests)
		{
			if (test.finding() == Finding.FAILED)
			{
				statements.add("Cost condition for " + test.label() + ": an assertion failed with the target emptied; " +
					"whether that costs more than the saving is unknown.");
			}
		}
		if (targetSize.bytes() != null && targetSize.bytes() == 0)
		{
			statements.add("Cost condition: the target prompt file is empty, so a removal takes no instruction text " +
				"out of a session and its saving in instruction text is zero. What a removal costs is not measured, so " +
				"it is unknown.");
		}
		return statements;
	}

	/**
	 * Returns what the evidence cannot show, whatever the pilot's trials decided. The statements include the
	 * conditions of a record that the report does not compare with the current ones, so that a reader does not take a
	 * test shown as passed for one that passed under the current conditions.
	 *
	 * @return the statements
	 */
	public List<String> limits()
	{
		String cells = scopeCells + " cells";
		if (scopeCells == 1)
			cells = "1 cell";
		return List.of("the pilot ran each test in its weakest cell only. Its results are not extended to another " +
				"cell by capability rank.",
			"the pilot samples development test cases and can miss rare failures. It does not prove that the target " +
				"is redundant, and it does not identify which paragraph to remove.",
			"this evidence is not a prompt certification. The actual deletion, with the changes to the files that " +
				"reference the target, needs its own prompt certification in the " + cells + " of the prompt " +
				"certification scope.",
			"the report compares the test definition that each record was made under with the current one, and " +
				"nothing else: not the files of the control source, the version of the session environment or the " +
				"version of the assertion evaluator. A test shown as passed therefore passed under its current " +
				"definition, possibly with earlier control source files, an earlier session environment or an " +
				"earlier assertion evaluator.");
	}

	/**
	 * Describes the evidence for the text status.
	 *
	 * @return the lines
	 */
	public List<String> describe()
	{
		List<String> lines = new ArrayList<>();
		lines.add("Removal evidence from the guard pilot's retained records (no session ran to produce it):");
		lines.add("  " + CONTROL);
		if (controlSourceLimit != null)
			lines.add("  The confirmed contract records this limitation of its control trials: " + controlSourceLimit);
		for (Harness harness : instructionFileOf)
		{
			lines.add("  The target is the instruction file " + targetFile + " of " + harness.productName() +
				", which can load another instruction file in its place once the target is deleted. No control trial " +
				"shows what " + harness.productName() + " would then load.");
		}
		for (TestEvidence test : tests)
			test.describe(lines);
		String size = "  Target prompt file size, incumbent: " + ReportSummary.promptSize(targetSize);
		if (targetSize.bytes() != null)
			size += ". A removal takes that instruction text out of each session that loads the target.";
		lines.add(size);
		lines.add("  Reach: unknown. " + REACH_UNAVAILABLE);
		lines.add("  Saving: unknown. " + SAVING_UNAVAILABLE);
		List<String> costs = costConditions();
		for (String statement : costs)
			lines.add("  " + statement);
		if (costs.isEmpty())
			lines.add("  Cost conditions: none found in these records.");
		for (String limit : limits())
			lines.add("  Limit: " + limit);
		return lines;
	}

	/**
	 * Returns a count with its noun.
	 *
	 * @param count    the count
	 * @param singular the noun for a count of one
	 * @param plural   the noun for any other count
	 * @return the count and the noun
	 */
	private static String counted(int count, String singular, String plural)
	{
		if (count == 1)
			return "1 " + singular;
		return count + " " + plural;
	}

	/**
	 * What a pilot's retained record shows for a test: whether assertions passed, failed or have missing outcomes, or
	 * that the record does not describe the test that the contract defines.
	 */
	public enum Finding
	{
		/**
		 * Every planned trial decided every assertion, and every assertion passed in every trial.
		 */
		PASSED,
		/**
		 * At least one assertion failed in a trial.
		 */
		FAILED,
		/**
		 * No assertion failed, and at least one outcome is missing: a planned trial did not run or ended without a
		 * decision, or a decided trial did not decide an assertion.
		 */
		INCOMPLETE,
		/**
		 * The retained record was made under another definition of the test than the one that the confirmed contract
		 * gives it, so its outcomes, whatever they are, do not describe the test that the contract defines.
		 */
		OTHER_DEFINITION,
		/**
		 * The campaign retains no pilot record of the test, so every outcome is missing.
		 */
		UNRECORDED
	}

	/**
	 * The trials of a test's pilot.
	 * <p>
	 * <b>Thread Safety:</b> This class is thread-safe.
	 *
	 * @param planned   the number of trials that the pilot draws
	 * @param decided   the number of trials that ended with a decision
	 * @param undecided the number of trials that ended without a decision
	 * @param notRun    the number of planned trials that neither ended with a decision nor without one
	 */
	public record Trials(int planned, int decided, int undecided, int notRun)
	{
		/**
		 * Creates trial counts.
		 *
		 * @param planned   the number of trials that the pilot draws
		 * @param decided   the number of trials that ended with a decision
		 * @param undecided the number of trials that ended without a decision
		 * @param notRun    the number of planned trials that neither ended with a decision nor without one
		 * @throws IllegalArgumentException if {@code planned} is not positive or another count is negative
		 */
		public Trials
		{
			requireThat(planned, "planned").isPositive();
			requireThat(decided, "decided").isNotNegative();
			requireThat(undecided, "undecided").isNotNegative();
			requireThat(notRun, "notRun").isNotNegative();
		}
	}

	/**
	 * The outcomes of one assertion in a test's pilot.
	 * <p>
	 * <b>Thread Safety:</b> This class is thread-safe.
	 *
	 * @param id      the assertion's identifier
	 * @param kind    whether the assertion states a required effect or guards a protected behavior
	 * @param passed  the number of trials in which the assertion passed with the target emptied
	 * @param failed  the number of trials in which the assertion failed with the target emptied
	 * @param missing the number of planned trials that did not decide the assertion
	 */
	public record AssertionOutcome(String id, AssertionKind kind, int passed, int failed, int missing)
	{
		/**
		 * Creates an assertion's outcomes.
		 *
		 * @param id      the assertion's identifier
		 * @param kind    whether the assertion states a required effect or guards a protected behavior
		 * @param passed  the number of trials in which the assertion passed with the target emptied
		 * @param failed  the number of trials in which the assertion failed with the target emptied
		 * @param missing the number of planned trials that did not decide the assertion
		 * @throws NullPointerException     if {@code id} or {@code kind} are null
		 * @throws IllegalArgumentException if {@code id} is blank or a count is negative
		 */
		public AssertionOutcome
		{
			requireThat(id, "id").isNotBlank();
			requireThat(kind, "kind").isNotNull();
			requireThat(passed, "passed").isNotNegative();
			requireThat(failed, "failed").isNotNegative();
			requireThat(missing, "missing").isNotNegative();
		}
	}

	/**
	 * The pilot's trials of one boundary class of a test's development test cases.
	 * <p>
	 * <b>Thread Safety:</b> This class is thread-safe.
	 *
	 * @param boundaryClass the boundary class, or an empty string for the test cases that have none
	 * @param decided       the number of decided trials whose test case is of the class
	 * @param failed        the number of those trials in which an assertion failed
	 */
	public record ClassCoverage(String boundaryClass, int decided, int failed)
	{
		/**
		 * Creates a class's coverage.
		 *
		 * @param boundaryClass the boundary class, or an empty string for the test cases that have none
		 * @param decided       the number of decided trials whose test case is of the class
		 * @param failed        the number of those trials in which an assertion failed
		 * @throws NullPointerException     if {@code boundaryClass} is null
		 * @throws IllegalArgumentException if a count is negative or {@code failed} is greater than {@code decided}
		 */
		public ClassCoverage
		{
			requireThat(boundaryClass, "boundaryClass").isNotNull();
			requireThat(decided, "decided").isNotNegative();
			requireThat(failed, "failed").isNotNegative().isLessThanOrEqualTo(decided, "decided");
		}
	}

	/**
	 * What the retained record of one test and harness shows.
	 * <p>
	 * <b>Thread Safety:</b> This class is thread-safe.
	 *
	 * @param test                 the test's identifier
	 * @param harness              the harness of the test's cells, or empty if the contract assigns none
	 * @param finding              whether the assertions passed, failed or have missing outcomes, or that the record
	 *                             was made under another definition of the test
	 * @param pilotCell            the cell that the pilot's control trials ran in, or {@code null} without a record
	 * @param pilotCellInScope     {@code true} if the pilot's cell is one of the cells of the prompt certification
	 *                             scope
	 * @param stopReason           why the pilot stopped before it ran every trial, or {@code null} if it ran every
	 *                             trial or the campaign retains no record
	 * @param paused               {@code true} if the pilot stopped for the user's choice to retry or to stop
	 * @param trials               the pilot's trials
	 * @param assertions           the outcomes of each assertion that the test declares, in the test's order
	 * @param classes              the pilot's trials by boundary class of the test's development test cases, the test
	 *                             cases without a class last, or empty if the test's development test cases have no
	 *                             class
	 * @param untestedScopeCells   the cells of the prompt certification scope of the test and harness in which no
	 *                             control trial ran
	 * @param incumbentInputTokens the median input tokens of the incumbent trial sessions in the pilot's cell, or
	 *                             {@code null} if no such session reported them
	 * @param incumbentSessions    the number of incumbent trial sessions in the pilot's cell that reported input
	 *                             tokens
	 */
	public record TestEvidence(String test, Optional<Harness> harness, Finding finding, String pilotCell,
		boolean pilotCellInScope, String stopReason, boolean paused, Trials trials, List<AssertionOutcome> assertions,
		List<ClassCoverage> classes, List<String> untestedScopeCells, Long incumbentInputTokens, int incumbentSessions)
	{
		/**
		 * Creates a test's evidence.
		 *
		 * @param test                 the test's identifier
		 * @param harness              the harness of the test's cells, or empty if the contract assigns none
		 * @param finding              whether the assertions passed, failed or have missing outcomes, or that the
		 *                             record was made under another definition of the test
		 * @param pilotCell            the cell that the pilot's control trials ran in, or {@code null} without a
		 *                             record
		 * @param pilotCellInScope     {@code true} if the pilot's cell is one of the cells of the prompt certification
		 *                             scope
		 * @param stopReason           why the pilot stopped before it ran every trial, or {@code null} if it ran every
		 *                             trial or the campaign retains no record
		 * @param paused               {@code true} if the pilot stopped for the user's choice to retry or to stop
		 * @param trials               the pilot's trials
		 * @param assertions           the outcomes of each assertion that the test declares, in the test's order
		 * @param classes              the pilot's trials by boundary class of the test's development test cases
		 * @param untestedScopeCells   the cells of the prompt certification scope of the test and harness in which no
		 *                             control trial ran
		 * @param incumbentInputTokens the median input tokens of the incumbent trial sessions in the pilot's cell, or
		 *                             {@code null} if no such session reported them
		 * @param incumbentSessions    the number of incumbent trial sessions in the pilot's cell that reported input
		 *                             tokens
		 * @throws NullPointerException     if {@code test}, {@code harness}, {@code finding}, {@code trials},
		 *                                  {@code assertions}, {@code classes} or {@code untestedScopeCells} are null,
		 *                                  or if the finding is not {@link Finding#UNRECORDED} and the pilot's cell is
		 *                                  missing
		 * @throws IllegalArgumentException if {@code test}, {@code pilotCell} or {@code stopReason} are blank,
		 *                                  {@code incumbentSessions} is negative, the finding is
		 *                                  {@link Finding#UNRECORDED} and the pilot's cell or {@code stopReason} are
		 *                                  set, or {@code paused} is {@code true} and {@code stopReason} is null
		 */
		public TestEvidence
		{
			requireThat(test, "test").isNotBlank();
			requireThat(harness, "harness").isNotNull();
			requireThat(finding, "finding").isNotNull();
			requireThat(trials, "trials").isNotNull();
			requireThat(incumbentSessions, "incumbentSessions").isNotNegative();
			if (finding == Finding.UNRECORDED)
			{
				requireThat(pilotCell, "pilotCell").isNull();
				requireThat(stopReason, "stopReason").isNull();
			}
			else
				requireThat(pilotCell, "pilotCell").isNotBlank();
			if (stopReason != null)
				requireThat(stopReason, "stopReason").isNotBlank();
			else if (paused)
				throw new IllegalArgumentException("A paused pilot must say why it paused");
			assertions = List.copyOf(assertions);
			classes = List.copyOf(classes);
			untestedScopeCells = List.copyOf(untestedScopeCells);
		}

		/**
		 * Joins a test's retained record to the contract.
		 *
		 * @param contract     the confirmed contract
		 * @param test         the test
		 * @param harness      the harness of the test's cells, or empty if the contract assigns none
		 * @param pilot        the retained record of the test and harness, or {@code null} if the campaign retains none
		 * @param definition   the definition that the confirmed contract gives the test
		 * @param scopeCells   the cells of the prompt certification scope of the test and harness
		 * @param optimization the campaign's measured trial inputs
		 * @return the evidence
		 */
		private static TestEvidence of(Contract contract, PromptTest test, Optional<Harness> harness, PilotResult pilot,
			Sha256 definition, List<String> scopeCells, OptimizationReport optimization)
		{
			int planned = GuardPilot.trialCount(contract, test);
			List<PilotTrial> decided = List.of();
			int undecided = 0;
			if (pilot != null)
			{
				planned = pilot.trialCount();
				decided = pilot.trials();
				undecided = pilot.failedTrials().size();
			}
			Trials trials = new Trials(planned, decided.size(), undecided,
				Math.max(0, planned - decided.size() - undecided));
			List<AssertionOutcome> assertions = new ArrayList<>();
			boolean failed = false;
			boolean missing = trials.decided() < planned;
			for (Assertion assertion : test.allAssertions())
			{
				int decisions = 0;
				int passes = 0;
				if (pilot != null)
				{
					decisions = pilot.decided(assertion.id());
					passes = pilot.passes(assertion.id());
				}
				AssertionOutcome outcome = new AssertionOutcome(assertion.id(), assertion.kind(), passes,
					decisions - passes, Math.max(0, planned - decisions));
				assertions.add(outcome);
				failed |= outcome.failed() > 0;
				missing |= outcome.missing() > 0;
			}
			List<ClassCoverage> classes = classes(GuardPilot.boundaryClasses(contract, test), decided);
			if (pilot == null)
			{
				return new TestEvidence(test.id(), harness, Finding.UNRECORDED, null, false, null, false, trials, assertions,
					classes, scopeCells, null, 0);
			}
			Finding finding = Finding.PASSED;
			if (!pilot.definition().equals(definition))
				finding = Finding.OTHER_DEFINITION;
			else if (failed)
				finding = Finding.FAILED;
			else if (missing)
				finding = Finding.INCOMPLETE;
			Long median = null;
			int sessions = 0;
			for (OptimizationReport.InputComparison comparison : optimization.inputs())
			{
				if (comparison.cell().equals(pilot.cellId()))
				{
					median = comparison.incumbentMedian();
					sessions = comparison.incumbentSessions();
				}
			}
			List<String> untested = scopeCells.stream().filter(cell -> !cell.equals(pilot.cellId())).toList();
			return new TestEvidence(test.id(), harness, finding, pilot.cellId(), scopeCells.contains(pilot.cellId()),
				pilot.stopReason(), pilot.paused(), trials, assertions, classes, untested, median, sessions);
		}

		/**
		 * Counts a pilot's decided trials by boundary class.
		 *
		 * @param developmentClasses the boundary classes of the test's development test cases
		 * @param trials             the pilot's decided trials
		 * @return the coverage of each class in alphabetical order, the trials of test cases without a class last, or
		 *   an empty list if neither the test's development test cases nor the trials have a class
		 */
		private static List<ClassCoverage> classes(List<String> developmentClasses, List<PilotTrial> trials)
		{
			Map<String, Integer> decided = new HashMap<>();
			Map<String, Integer> failed = new HashMap<>();
			for (PilotTrial trial : trials)
			{
				decided.merge(trial.boundaryClass(), 1, Integer::sum);
				if (trial.assertions().containsValue(false))
					failed.merge(trial.boundaryClass(), 1, Integer::sum);
			}
			Set<String> named = new TreeSet<>(developmentClasses);
			named.addAll(decided.keySet());
			named.remove("");
			List<ClassCoverage> classes = new ArrayList<>();
			if (named.isEmpty())
				return classes;
			for (String boundaryClass : named)
			{
				classes.add(new ClassCoverage(boundaryClass, decided.getOrDefault(boundaryClass, 0),
					failed.getOrDefault(boundaryClass, 0)));
			}
			if (decided.containsKey(""))
				classes.add(new ClassCoverage("", decided.get(""), failed.getOrDefault("", 0)));
			return classes;
		}

		/**
		 * Returns the name that the text status gives the test and harness.
		 *
		 * @return the test's identifier, followed by the harness's command name in parentheses if the contract assigns
		 *   one
		 */
		public String label()
		{
			return harness.map(value -> test + " (" + value.commandName() + ")").orElse(test);
		}

		/**
		 * Adds the lines that describe this evidence in the text status.
		 *
		 * @param lines the lines
		 */
		private void describe(List<String> lines)
		{
			String heading = "  Test " + label();
			if (pilotCell != null)
				heading += " in cell " + pilotCell;
			String shown = switch (finding)
			{
				case PASSED -> "every assertion passed in every planned trial with the target emptied";
				case FAILED -> "an assertion failed with the target emptied";
				case INCOMPLETE -> "no assertion failed, and outcomes are missing";
				case OTHER_DEFINITION -> "the retained record was made under another definition of the test, so its " +
					"outcomes do not describe the test that the contract defines now";
				case UNRECORDED -> "no retained pilot record, so every outcome is missing";
			};
			lines.add(heading + ": " + shown);
			if (paused)
				lines.add("    the pilot paused before it finished: " + stopReason);
			else if (stopReason != null)
				lines.add("    the pilot stopped before it finished: " + stopReason);
			lines.add("    trials: " + trials.planned() + " planned, " + trials.decided() + " decided, " +
				trials.undecided() + " ended without a decision, " + trials.notRun() + " not run");
			for (AssertionOutcome assertion : assertions)
			{
				lines.add("    " + assertion.id() + " (" + EnumNames.lowerCase(assertion.kind()) + "): " +
					assertion.passed() + " passed, " + assertion.failed() + " failed, " + assertion.missing() + " missing");
			}
			for (ClassCoverage coverage : classes)
			{
				String name = "boundary class " + coverage.boundaryClass();
				if (coverage.boundaryClass().isEmpty())
					name = "no boundary class";
				if (coverage.decided() == 0)
					lines.add("    " + name + ": not sampled");
				else
				{
					lines.add("    " + name + ": " + counted(coverage.decided(), "trial", "trials") + " decided, " +
						coverage.failed() + " with a failed assertion");
				}
			}
			if (!untestedScopeCells.isEmpty())
			{
				lines.add("    cells of the prompt certification scope with no trial: " +
					String.join(", ", untestedScopeCells));
			}
			if (pilotCell == null)
				return;
			if (!pilotCellInScope)
				lines.add("    the pilot's cell is outside the prompt certification scope");
			String median = "unknown";
			if (incumbentInputTokens != null)
				median = incumbentInputTokens + " (" + counted(incumbentSessions, "session", "sessions") + ")";
			lines.add("    median input tokens of an incumbent trial session in this cell: " + median);
		}
	}
}
