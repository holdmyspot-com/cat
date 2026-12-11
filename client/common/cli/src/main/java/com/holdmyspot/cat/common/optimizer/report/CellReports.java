package com.holdmyspot.cat.common.optimizer.report;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.campaign.Baseline;
import com.holdmyspot.cat.common.optimizer.campaign.Campaign;
import com.holdmyspot.cat.common.optimizer.campaign.CellCounts;
import com.holdmyspot.cat.common.optimizer.campaign.CellTier;
import com.holdmyspot.cat.common.optimizer.campaign.PromptCertificationAttempt;
import com.holdmyspot.cat.common.optimizer.campaign.Comparability;
import com.holdmyspot.cat.common.optimizer.campaign.Pairing;
import com.holdmyspot.cat.common.optimizer.campaign.DecisionTable;
import com.holdmyspot.cat.common.optimizer.campaign.Harness;
import com.holdmyspot.cat.common.optimizer.campaign.IncumbentBaseline;
import com.holdmyspot.cat.common.optimizer.campaign.Lineage;
import com.holdmyspot.cat.common.optimizer.campaign.PairCounts;
import com.holdmyspot.cat.common.optimizer.campaign.Reference;
import com.holdmyspot.cat.common.optimizer.campaign.CommitGate;
import com.holdmyspot.cat.common.optimizer.contract.Assertion;
import com.holdmyspot.cat.common.optimizer.contract.Cell;
import com.holdmyspot.cat.common.optimizer.contract.Contract;
import com.holdmyspot.cat.common.optimizer.contract.PromptTest;
import com.holdmyspot.cat.common.optimizer.statistics.PairedComparison;
import com.holdmyspot.cat.common.optimizer.statistics.Comparison;
import com.holdmyspot.cat.common.optimizer.statistics.ComparisonBoundaries;
import com.holdmyspot.cat.common.optimizer.statistics.ConfidenceBound;
import com.holdmyspot.cat.common.optimizer.statistics.ConfidenceBounds;
import com.holdmyspot.cat.common.optimizer.statistics.DecisionBoundaries;
import com.holdmyspot.cat.common.optimizer.statistics.ExploratoryBounds;
import com.holdmyspot.cat.common.optimizer.statistics.Interval;
import com.holdmyspot.cat.common.optimizer.statistics.SignificanceLevel;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Builds the estimated pass rate, improvement over the incumbent, comparison with the minimum pass rate and error
 * bars for each cell.
 */
final class CellReports
{
	/**
	 * The label of a development pass rate.
	 */
	static final String DEVELOPMENT_ESTIMATE = "development estimate";
	/**
	 * The label of a formal pass rate.
	 */
	static final String FORMAL_ESTIMATE = "formal estimate";
	/**
	 * The comparison state of every development cell.
	 */
	static final String PROMPT_NOT_CERTIFIED = "prompt not certified";
	/**
	 * The state of a cell that is proven better than the incumbent.
	 */
	static final String PROVEN_BETTER = "proven better";
	/**
	 * The state of a cell that is proven worse than the incumbent.
	 */
	static final String PROVEN_WORSE = "proven worse";
	/**
	 * The state of a cell that is neither proven better nor proven worse.
	 */
	static final String UNDECIDED = "undecided";
	/**
	 * The state of a control comparison that has not started.
	 */
	private static final String NOT_RUN = "not run";
	/**
	 * The method of the descriptive error bar.
	 */
	private static final String WILSON = "Wilson 95% interval";

	/**
	 * Prevents instantiation.
	 */
	private CellReports()
	{
	}

	/**
	 * Builds the reports of a campaign's cells.
	 *
	 * @param campaign the campaign, which has a confirmed contract
	 * @param attempt the prompt certification attempt to report, or {@code null} to report the working candidate's
	 *   development results
	 * @return the reports in contract order: every cell of the prompt certification scope and every development cell for
	 *   development results, each development cell under a tool-output token limit right after its contract cell,
	 *   or the cells that the attempt certifies
	 */
	static List<CellReport> of(Campaign campaign, PromptCertificationAttempt attempt)
	{
		List<CellReport> reports = new ArrayList<>();
		if (attempt == null)
		{
			List<String> scope = CellTier.scopeCellIds(campaign.contract());
			for (String cell : CellTier.withDevelopmentCellIds(campaign, scope))
				reports.add(development(campaign, cell));
		}
		else
		{
			Contract contract = campaign.contract();
			if (campaign.header().evaluationHarnesses().size() > 1)
			{
				contract = campaign.lineages().stream().filter(lineage -> lineage.number() == attempt.lineage()).
					map(Lineage::contract).findFirst().orElseThrow();
			}
			for (String cell : attempt.procedure().cells())
				reports.add(formal(campaign, attempt, cell, harness(contract, cell)));
		}
		return reports;
	}

	/**
	 * Builds the report of a cell from the working candidate's development counts.
	 *
	 * @param campaign the campaign
	 * @param cell the cell's identifier
	 * @return the report
	 */
	private static CellReport development(Campaign campaign, String cell)
	{
		CellCounts counts = campaign.development().count(cell);
		int trials = counts.outcomes();
		CellReport.PassRate passRate = passRate(DEVELOPMENT_ESTIMATE, counts, "no adopted development outcomes");
		List<CellReport.ErrorBar> errorBars = new ArrayList<>();
		if (trials > 0)
			errorBars.add(wilson(counts));
		return new CellReport(cell, counts.passes(), trials, passRate,
			developmentImprovement(campaign, cell, counts),
			developmentComparison(counts, campaign.contract().minimumPassRate()), errorBars,
			harness(campaign.contract(), cell));
	}

	/**
	 * Finds the harness label for a resolved cell in a shared contract.
	 *
	 * @param contract the contract that assigned the cell
	 * @param cell     the cell's identifier
	 * @return the harness, or empty for a singleton report
	 */
	private static Optional<Harness> harness(Contract contract, String cell)
	{
		if (contract.profiles().byHarness().size() < 2)
			return Optional.empty();
		return contract.findCell(cell).flatMap(Cell::harness);
	}

	/**
	 * Returns the exploratory improvement of the working candidate over the incumbent baseline.
	 *
	 * @param campaign the campaign
	 * @param cell the cell's identifier
	 * @param counts the working candidate's development counts
	 * @return the improvement
	 */
	private static CellReport.Improvement developmentImprovement(Campaign campaign, String cell,
		CellCounts counts)
	{
		if (campaign.development().working().isIncumbent())
			return CellReport.Improvement.unavailable("The working candidate is the incumbent.");
		if (counts.outcomes() == 0)
			return CellReport.Improvement.unavailable("The working candidate has no development outcomes.");
		IncumbentBaseline baseline = campaign.baseline();
		Comparability comparability = Comparability.of(campaign.identity(), baseline.identity(), cell);
		if (!comparability.isComparable())
			return CellReport.Improvement.unavailable(comparability.unavailable());
		CellCounts incumbent = baseline.count(cell);
		if (incumbent.outcomes() == 0)
			return CellReport.Improvement.unavailable("The incumbent baseline has no outcomes.");
		Interval candidate = ExploratoryBounds.wilson(counts.passes(), counts.outcomes());
		Interval other = ExploratoryBounds.wilson(incumbent.passes(), incumbent.outcomes());
		Interval difference = new Interval(candidate.lower() - other.upper(), candidate.upper() - other.lower());
		return new CellReport.Improvement(null, points(counts, incumbent), incumbentCounts(baseline, incumbent),
			deficiency(baseline, incumbent, CellTier.scopeCells(campaign.contract()).size(),
				campaign.contract().minimumPassRate()), difference,
			"exploratory difference of the two 95% Wilson intervals", null, null, null);
	}

	/**
	 * Compares a development cell with the commit gate, giving the reasons that it falls short.
	 *
	 * @param counts the cell's development counts
	 * @param minimumPassRate the campaign's minimum pass rate {@code p_min}
	 * @return the comparison
	 */
	private static CellReport.Threshold developmentComparison(CellCounts counts, BigDecimal minimumPassRate)
	{
		List<String> reasons = new ArrayList<>();
		int trials = counts.outcomes();
		if (trials < CommitGate.MINIMUM_TRIALS)
			reasons.add("fewer than " + CommitGate.MINIMUM_TRIALS + " outcomes");
		if (!CommitGate.meetsPassRateThreshold(counts, minimumPassRate))
		{
			reasons.add("fewer than " + CommitGate.minimumObservedPassRate(minimumPassRate).movePointRight(2).
				stripTrailingZeros().toPlainString() + "% passes");
		}
		List<Integer> batches = counts.completedBatchFailures();
		if (batches.size() < 2)
			reasons.add("fewer than two complete batches of " + CellCounts.BATCH_SIZE + " outcomes");
		else
		{
			int latest = batches.getLast();
			int previous = batches.get(batches.size() - 2);
			int limit = CommitGate.batchFailureLimit(minimumPassRate);
			if (Math.max(latest, previous) > limit)
			{
				String failures = "failures";
				if (limit == 1)
					failures = "failure";
				reasons.add("a latest complete batch has more than " + limit + " " + failures);
			}
		}
		String commitGate = "not met";
		if (CommitGate.isMetInCell(counts, minimumPassRate))
			commitGate = "met";
		return new CellReport.Threshold(PROMPT_NOT_CERTIFIED, minimumPassRate, commitGate, reasons, null, null, null,
			List.of(), List.of(), null);
	}

	/**
	 * Builds the report of a cell from a prompt certification attempt's counts.
	 *
	 * @param campaign  the campaign
	 * @param attempt   the attempt
	 * @param cell      the cell's identifier
	 * @param harness the harness if the attempt covers more than one harness
	 * @return the report
	 */
	private static CellReport formal(Campaign campaign, PromptCertificationAttempt attempt, String cell,
		Optional<Harness> harness)
	{
		CellCounts counts = attempt.count(cell);
		DecisionBoundaries boundaries = attempt.procedure().boundaries();
		SignificanceLevel alpha = boundaries.level();
		ConfidenceBound lower = ConfidenceBounds.lower(counts.passes(), counts.failures(), alpha);
		ConfidenceBound upper = ConfidenceBounds.upper(counts.passes(), counts.failures(), alpha,
			boundaries.minimumPassRate());
		String state = switch (DecisionTable.minimumDecision(boundaries, counts))
		{
			case PROMPT_CERTIFIED -> "prompt certified";
			case CLEARLY_BELOW -> "clearly below";
			case CAP_REACHED, OUT_OF_REACH, UNDECIDED -> UNDECIDED;
			case BELOW_CONTROL, BELOW_INCUMBENT -> throw new AssertionError("The minimum pass rate part cannot be " +
				"below control or below incumbent");
		};
		String cellState = switch (DecisionTable.cellDecision(attempt, cell))
		{
			case PROMPT_CERTIFIED -> "prompt certified";
			case CLEARLY_BELOW -> "clearly below";
			case BELOW_CONTROL -> "below control";
			case BELOW_INCUMBENT -> "below incumbent";
			case CAP_REACHED, OUT_OF_REACH -> "inconclusive";
			case UNDECIDED -> UNDECIDED;
		};
		CellReport.Threshold comparison = new CellReport.Threshold(state, boundaries.minimumPassRate(), null,
			List.of(), lower.value(), upper.value(), alpha.probability(),
			paired(campaign, attempt, cell, Reference.CONTROL), paired(campaign, attempt, cell, Reference.INCUMBENT),
			cellState);
		List<CellReport.ErrorBar> errorBars = new ArrayList<>();
		errorBars.add(new CellReport.ErrorBar("one-sided lower confidence bound at alpha_i", true,
			alpha.probability(), false, counts.outcomes(), new Interval(lower.value(), 1.0)));
		errorBars.add(wilson(counts));
		return new CellReport(cell, counts.passes(), counts.outcomes(),
			passRate(FORMAL_ESTIMATE, counts, "no adopted formal outcomes"),
			formalImprovement(campaign, attempt, cell, counts, lower, upper), comparison, errorBars, harness);
	}

	/**
	 * Returns the comparison of each assertion of a cell with one kind of reference trial. When the attempt's minimum
	 * pass rate implies the comparisons, each assertion of the cell's prompt test is listed as implied by it; otherwise,
	 * before the comparisons start, each is listed as not run. When the candidate is the incumbent, the cell has no
	 * incumbent comparisons.
	 *
	 * @param campaign the campaign
	 * @param attempt the attempt
	 * @param cell the cell's identifier
	 * @param reference the kind of reference trial
	 * @return the comparisons, in assertion order
	 */
	private static List<CellReport.PairedReport> paired(Campaign campaign, PromptCertificationAttempt attempt,
		String cell, Reference reference)
	{
		List<CellReport.PairedReport> reports = new ArrayList<>();
		if (reference == Reference.INCUMBENT &&
			attempt.candidate().snapshot().equals(campaign.incumbent().snapshot()))
		{
			return reports;
		}
		Pairing pairing = attempt.pairing(reference, cell);
		boolean implied = PairedComparison.isImpliedBy(attempt.procedure().boundaries().minimumPassRate());
		if (implied || !pairing.isComparing())
		{
			Optional<PromptTest> test = campaign.contract().findCell(cell).
				flatMap(found -> campaign.contract().findTest(found.testId()));
			if (test.isEmpty())
				return reports;
			String state;
			if (implied)
				state = CellReport.PairedReport.IMPLIED;
			else
				state = NOT_RUN;
			for (Assertion assertion : test.get().allAssertions())
				reports.add(new CellReport.PairedReport(assertion.id(), state, 0, 0, 0));
			return reports;
		}

		String below = switch (reference)
		{
			case CONTROL -> "below control";
			case INCUMBENT -> "below incumbent";
		};
		SignificanceLevel level = attempt.procedure().boundaries().level();
		for (Map.Entry<String, PairCounts> comparison : pairing.comparisons().entrySet())
		{
			PairCounts pairs = comparison.getValue();
			String state;
			if (PairedComparison.passes(pairs.tally(), level))
				state = "passed";
			else if (PairedComparison.isBelow(pairs.tally(), level))
				state = below;
			else
				state = UNDECIDED;
			reports.add(new CellReport.PairedReport(comparison.getKey(), state, pairs.pairs(),
				pairs.candidatePasses(), pairs.referencePasses()));
		}
		return reports;
	}

	/**
	 * Returns the improvement of an attempt's candidate over the incumbent.
	 *
	 * @param campaign the campaign
	 * @param attempt the attempt
	 * @param cell the cell's identifier
	 * @param counts the attempt's counts for the cell
	 * @param lower the prompt certification lower bound
	 * @param upper the prompt certification upper bound
	 * @return the improvement
	 */
	private static CellReport.Improvement formalImprovement(Campaign campaign, PromptCertificationAttempt attempt,
		String cell, CellCounts counts, ConfidenceBound lower, ConfidenceBound upper)
	{
		Comparability comparability = Comparability.of(attempt.identity(), attempt.procedure().baselineIdentity(), cell);
		if (!comparability.isComparable())
			return CellReport.Improvement.unavailable(comparability.unavailable());
		ComparisonBoundaries boundaries = comparison(attempt, cell);
		Comparison frozen = boundaries.comparison();
		String state = improvementState(boundaries, counts);
		Double points = null;
		CellReport.IncumbentCounts incumbentCounts = null;
		String deficiency = null;
		IncumbentBaseline baseline = campaign.baseline();
		if (baseline != null && baseline.index() == attempt.procedure().baselineIndex() &&
			Comparability.of(attempt.identity(), baseline.identity(), cell).isComparable())
		{
			CellCounts incumbent = baseline.count(cell);
			incumbentCounts = incumbentCounts(baseline, incumbent);
			deficiency = deficiency(baseline, incumbent, attempt.procedure().cells().size(),
				campaign.contract().minimumPassRate());
			if (counts.outcomes() > 0 && incumbent.outcomes() > 0)
				points = points(counts, incumbent);
		}
		return new CellReport.Improvement(null, points, incumbentCounts, deficiency,
			frozen.difference(lower, upper), "[LC - UI(k), UC - LI(k)] at the attempt's prompt certification level", state,
			frozen.incumbentUpper().doubleValue(), frozen.incumbentLower().doubleValue());
	}

	/**
	 * Returns the comparison boundaries that an attempt froze for a cell.
	 *
	 * @param attempt the attempt
	 * @param cell the cell's identifier
	 * @return the boundaries
	 */
	static ComparisonBoundaries comparison(PromptCertificationAttempt attempt, String cell)
	{
		int position = attempt.procedure().cells().indexOf(cell);
		requireThat(position, "position").withContext(cell, "cell").isNotNegative();
		return attempt.procedure().boundaries().comparisons().get(position);
	}

	/**
	 * Classifies an attempt's candidate as proven better, proven worse or undecided against the incumbent in a cell.
	 *
	 * @param boundaries the comparison boundaries that the attempt froze for the cell
	 * @param counts the attempt's counts for the cell
	 * @return {@code proven better}, {@code proven worse} or {@code undecided}
	 */
	static String improvementState(ComparisonBoundaries boundaries, CellCounts counts)
	{
		if (boundaries.isProvenBetter(counts.passes(), counts.failures()))
			return PROVEN_BETTER;
		if (boundaries.isProvenWorse(counts.passes(), counts.failures()))
			return PROVEN_WORSE;
		return UNDECIDED;
	}

	/**
	 * Returns a pass rate.
	 *
	 * @param label the label
	 * @param counts the counts
	 * @param missing the reason that there is no rate if there are no outcomes
	 * @return the pass rate
	 */
	private static CellReport.PassRate passRate(String label, CellCounts counts, String missing)
	{
		if (counts.outcomes() == 0)
			return new CellReport.PassRate(label, null, missing);
		return new CellReport.PassRate(label, (double) counts.passes() / counts.outcomes(), null);
	}

	/**
	 * Returns the descriptive Wilson interval of a cell.
	 *
	 * @param counts the counts, which hold at least one outcome
	 * @return the error bar
	 */
	private static CellReport.ErrorBar wilson(CellCounts counts)
	{
		return new CellReport.ErrorBar(WILSON, false, null, true, counts.outcomes(),
			ExploratoryBounds.wilson(counts.passes(), counts.outcomes()));
	}

	/**
	 * Returns the candidate's pass rate minus the incumbent's, in percentage points.
	 *
	 * @param candidate the candidate's counts, which hold at least one outcome
	 * @param incumbent the incumbent's counts, which hold at least one outcome
	 * @return the difference
	 */
	private static double points(CellCounts candidate, CellCounts incumbent)
	{
		return 100.0 * ((double) candidate.passes() / candidate.outcomes() -
			(double) incumbent.passes() / incumbent.outcomes());
	}

	/**
	 * Returns the incumbent's counts in its baseline.
	 *
	 * @param baseline the baseline
	 * @param counts the cell's counts
	 * @return the counts
	 */
	private static CellReport.IncumbentCounts incumbentCounts(IncumbentBaseline baseline, CellCounts counts)
	{
		return new CellReport.IncumbentCounts(baseline.index(), counts.passes(), counts.outcomes());
	}

	/**
	 * Indicates whether the incumbent is proven deficient in a cell.
	 *
	 * @param baseline the baseline
	 * @param counts the cell's counts
	 * @param cells the number of cells in the prompt certification scope
	 * @param minimumPassRate the campaign's minimum pass rate {@code p_min}
	 * @return {@code proven deficient} or {@code deficiency unproven}
	 */
	private static String deficiency(IncumbentBaseline baseline, CellCounts counts, int cells,
		BigDecimal minimumPassRate)
	{
		if (Baseline.isProvenDeficient(counts, baseline.index(), cells, minimumPassRate))
			return "proven deficient";
		return "deficiency unproven";
	}
}
