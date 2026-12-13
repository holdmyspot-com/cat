package com.holdmyspot.cat.common.optimizer.report;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.campaign.Applicability;
import com.holdmyspot.cat.common.optimizer.campaign.AuditEntry;
import com.holdmyspot.cat.common.optimizer.campaign.Campaign;
import com.holdmyspot.cat.common.optimizer.campaign.Candidate;
import com.holdmyspot.cat.common.optimizer.campaign.CellCounts;
import com.holdmyspot.cat.common.optimizer.campaign.CellTier;
import com.holdmyspot.cat.common.optimizer.campaign.PromptCertificationAttempt;
import com.holdmyspot.cat.common.optimizer.campaign.PromptCertificationParameters;
import com.holdmyspot.cat.common.optimizer.campaign.CommandCounts;
import com.holdmyspot.cat.common.optimizer.campaign.Comparability;
import com.holdmyspot.cat.common.optimizer.campaign.DecisionTable;
import com.holdmyspot.cat.common.optimizer.campaign.FailureGroup;
import com.holdmyspot.cat.common.optimizer.campaign.Choice;
import com.holdmyspot.cat.common.optimizer.campaign.ConcurrencyPolicy;
import com.holdmyspot.cat.common.optimizer.campaign.EarlyEndCounts;
import com.holdmyspot.cat.common.optimizer.campaign.ImprovementOffer;
import com.holdmyspot.cat.common.optimizer.campaign.KeepImprovement;
import com.holdmyspot.cat.common.optimizer.campaign.Lifecycle;
import com.holdmyspot.cat.common.optimizer.campaign.MeasurementCondition;
import com.holdmyspot.cat.common.optimizer.campaign.MeasurementIdentity;
import com.holdmyspot.cat.common.optimizer.campaign.Outcome;
import com.holdmyspot.cat.common.optimizer.campaign.PendingDecision;
import com.holdmyspot.cat.common.optimizer.campaign.Purpose;
import com.holdmyspot.cat.common.optimizer.campaign.Revert;
import com.holdmyspot.cat.common.optimizer.campaign.StallProgress;
import com.holdmyspot.cat.common.optimizer.campaign.Throttle;
import com.holdmyspot.cat.common.optimizer.contract.Cell;
import com.holdmyspot.cat.common.optimizer.contract.PromptCertificationScope;
import com.holdmyspot.cat.common.optimizer.contract.Contract;
import com.holdmyspot.cat.common.optimizer.contract.AssertionEvaluatorProfile;
import com.holdmyspot.cat.common.optimizer.contract.Part;
import com.holdmyspot.cat.common.optimizer.contract.TrialProfiles;
import com.holdmyspot.cat.common.optimizer.inventory.BlockedEdit;
import com.holdmyspot.cat.common.optimizer.execution.PromptAuthorConflict;
import com.holdmyspot.cat.common.optimizer.statistics.Comparison;
import com.holdmyspot.cat.common.optimizer.statistics.ComparisonBoundaries;
import com.holdmyspot.cat.common.optimizer.statistics.ConfidenceBounds;
import com.holdmyspot.cat.common.optimizer.statistics.DecisionBoundaries;
import com.holdmyspot.cat.common.optimizer.statistics.ExploratoryBounds;
import com.holdmyspot.cat.common.optimizer.statistics.Interval;

import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * The status of a campaign: the JSON that the driver emits and the human summary that the user reads.
 * <p>
 * The report shows each cell's estimated pass rate, improvement over the incumbent, comparison with the minimum pass
 * rate and error bars, the trial profiles, the development cell tier, the outcome names, the claim and its limitations,
 * the minimum remaining trials, token statistics, the descriptive check by concurrency level, the snapshot size
 * comparisons and retained prompt author diagnoses, and the choices that the user may give now, with the evidence of a
 * keep-improvement choice. It never shows a pooled pass fraction, a token total, a time estimate or a completion
 * probability.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 *
 * @param status               what the host does next, or how the campaign ended
 * @param campaignId           the campaign's identifier
 * @param lifecycle            the campaign's lifecycle state
 * @param phase                the phase that the cell reports describe
 * @param attempt              the prompt certification index that the report describes, or 0 if none
 * @param candidate            the number of the candidate that the report describes
 * @param snapshot             the hexadecimal identity of that candidate's snapshot
 * @param outcome              {@code infrastructure failure} when a precise failure stopped the slice of an active
 *                             campaign or of a campaign without an outcome, otherwise the label of the campaign's
 *                             outcome, {@code interrupted} if work stopped without one, or {@code null}
 * @param outcomeDetail        the precise infrastructure failure when the outcome is {@code infrastructure failure},
 *                             otherwise {@code null}
 * @param delivery             the label of the result that the campaign decided to deliver, or {@code null} if none
 * @param deliveryAttempt      the prompt certification index of the delivered snapshot, or 0 if none or
 *                             prompt-uncertified
 * @param pending              a description of the decision that the campaign waits for, or {@code null} if none
 * @param choices              the answers that the user may give now
 * @param blockedEdits         the warnings of a pending blocked-edit decision, empty if none is asked now
 * @param cells                the four outputs of each cell
 * @param allocation           the adopted outcomes of each cell in the reported phase; allocation is not a benchmark
 *                             weight
 * @param benchmark            the benchmark weights, or {@code null} before a contract is confirmed
 * @param trialProfiles        the confirmed trial profiles and cells, or {@code null} before a contract is confirmed
 * @param cellTier             the prompt certification scope and each test's weakest cell and development cells, or
 *                             {@code null} before a contract is confirmed
 * @param remaining            the minimum remaining trials
 * @param tokens               the token statistics
 * @param concurrency          the concurrency state
 * @param earlyEndShare        the share of completed trials in the reported phase that ended early
 * @param assumptions          the descriptive check by concurrency level
 * @param attempts             every prompt certification attempt
 * @param keepOffers           each {@code keep improvement} choice with its evidence
 * @param claim                the statement that the measurements support, or {@code null} before a contract is
 *                             confirmed
 * @param limitations          what the claim does not cover
 * @param conditions           the measurement conditions that the claim holds under
 * @param optimization         descriptive snapshot comparisons and retained prompt author diagnoses
 * @param reverts              withdrawn working candidates and the estimates that triggered their replacement
 * @param addedTestCases       the test cases added to the development part of the tests after prompt certification
 *                             attempts ended with formal failures, in the order they were added
 * @param certifiedEnvironment the environment that the campaign's delivered prompt certification was measured in, or
 *                             {@code null} if the campaign delivered none
 * @param lint                 how far lint got with each prompt test before confirmation, or {@code null} if the report
 *                             shows no lint
 * @param tokenUsage           the tokens that the campaign's nested sessions used, by stage, role and tier, or
 *                             {@code null} if the report shows none
 * @param auditQueue           the disagreements between a certified evaluator and the xhigh-tier evaluator that audited
 *                             it, each with the user's ruling once the user made one, in the order the audits found
 *                             them
 * @param evaluators           the evaluator of each evaluated assertion and the xhigh-tier evaluator's share of the
 *                             evaluation
 * @param removal              what the retained records of the guard pilot show about removing the target prompt file,
 *                             or {@code null} if the report shows no removal evidence
 * @param continuation         what the result that carries the report permits the host agent to do next, which never
 *                             depends on the words of {@code pending} or of the summary
 */
public record StatusReport(ReportStatus status, String campaignId, Lifecycle lifecycle, Phase phase, int attempt,
	int candidate, String snapshot, String outcome, String outcomeDetail,
	String delivery, int deliveryAttempt, String pending,
	List<ChoiceItem> choices, List<BlockedEdit> blockedEdits, List<CellReport> cells,
	Map<String, Integer> allocation,
	Benchmark benchmark, TrialProfiles trialProfiles, CellTierReport cellTier, RemainingWork remaining,
	TokenStatistics tokens,
	Concurrency concurrency,
	EarlyEndShare earlyEndShare,
	AssumptionReport assumptions, List<AttemptSummary> attempts, List<KeepOffer> keepOffers, String claim,
	List<String> limitations, Map<String, String> conditions, OptimizationReport optimization, List<Revert> reverts,
	List<AddedTestCaseReport> addedTestCases, PromptCertifiedEnvironment certifiedEnvironment,
	LintReport lint, TokenUsageProfile tokenUsage, List<AuditEntry> auditQueue, EvaluatorReport evaluators,
	RemovalReport removal, Continuation continuation)
{
	/**
	 * The text of an outcome that is not a pass or fail outcome: work stopped and can resume.
	 */
	static final String INTERRUPTED = "interrupted";
	/**
	 * The text of an outcome that is not a pass or fail outcome: a precise failure stopped work.
	 */
	static final String INFRASTRUCTURE_FAILURE = "infrastructure failure";
	/**
	 * The decision that a confirmed campaign waits for after a revision request, once the contract author's revised
	 * proposal is stored and no pending decision remains.
	 */
	public static final String REVISION_PENDING = "A revised contract waits for confirmation. `start` shows its " +
		"proposal, `approve` accepts it and `request-changes` changes it";
	/**
	 * The limitations that every result carries.
	 */
	private static final List<String> FIXED_LIMITATIONS = List.of(
		"A pass means the evaluator accepted the response. It is not actual compliance, and the evaluator is not " +
			"calibrated against human review.",
		"The benchmark covers the contract's tests. It does not cover usage frequencies or scenarios that the " +
			"contract omits.",
		"Provider prompt caching is assumed to behave as it did during the measurements.",
		PromptCertifiedEnvironment.MACHINE_LIMITATION,
		"Conditions that CAT cannot observe may differ, and trials cannot be replayed deterministically.");
	/**
	 * The limitation that applies when an evaluator below the xhigh tier decides an assertion.
	 */
	private static final String CHEAPER_TIER_LIMITATION = "An evaluator below the xhigh tier is certified on evaluator " +
		"trials that the contract author wrote, so its agreement counts hold for those trials and for the pilot and " +
		"audited trials, not the campaign's real trials, and they say nothing about what the user wants.";
	/**
	 * The limitation that applies when the prompt system has symbolic links.
	 */
	private static final String SYMBOLIC_LINK_LIMITATION = "Trials hold each symbolic link as a link, with a " +
		"read-only copy of each target outside the project, and hold only the files that the prompt system loads and " +
		"the files that the contract declares the target refers to. A file that a prompt names in its text without a " +
		"loader loading it is absent from trials, and an agent that tries to read it fails. To give trials such a " +
		"file, run `request-changes` with feedback that names it, so that the contract declares it as a referenced " +
		"file.";

	/**
	 * The concurrency state that limits how many trials run at once.
	 * <p>
	 * <b>Thread Safety:</b> This class is thread-safe.
	 *
	 * @param window the most trials that may run at once for the work that the campaign does now
	 * @param ceiling the campaign's ceiling
	 * @param infrastructureHalvings the halvings of every concurrency window after trial attempts without an outcome
	 * @param holdUntil the instant before which no trial is admitted, or {@code null} if none
	 * @param windowCap the window that the last rate-limit response set, or 0 if none
	 * @param backoffs the consecutive rate-limit backoffs
	 * @param sharedHoldUntil the end of the hold on the harness's shared capacity, which stops the trials of every
	 *   campaign of the harness, or {@code null} if none lasts
	 * @param commands how the shell commands of the reported phase's completed trial sessions ran, by purpose, in
	 *   purpose order; empty if none completed
	 */
	public record Concurrency(int window, int ceiling, int infrastructureHalvings, Instant holdUntil, int windowCap,
		int backoffs, Instant sharedHoldUntil, Map<Purpose, CommandCounts> commands)
	{
		/**
		 * Creates the state.
		 *
		 * @param window the most trials that may run at once for the work that the campaign does now
		 * @param ceiling the campaign's ceiling
		 * @param infrastructureHalvings the halvings of every concurrency window after trial attempts without an outcome
		 * @param holdUntil the instant before which no trial is admitted, or {@code null} if none
		 * @param windowCap the window that the last rate-limit response set, or 0 if none
		 * @param backoffs the consecutive rate-limit backoffs
		 * @param sharedHoldUntil the end of the hold on the harness's shared capacity, or {@code null} if none lasts
		 * @param commands how the shell commands of the reported phase's completed trial sessions ran, by purpose
		 * @throws NullPointerException if {@code commands} is null
		 * @throws IllegalArgumentException if {@code window} or {@code ceiling} are not positive, or
		 *   {@code infrastructureHalvings}, {@code windowCap} or {@code backoffs} are negative
		 */
		public Concurrency
		{
			requireThat(window, "window").isPositive();
			requireThat(ceiling, "ceiling").isPositive();
			requireThat(infrastructureHalvings, "infrastructureHalvings").isNotNegative();
			requireThat(windowCap, "windowCap").isNotNegative();
			requireThat(backoffs, "backoffs").isNotNegative();
			requireThat(commands, "commands").isNotNull();
			Map<Purpose, CommandCounts> ordered = new EnumMap<>(Purpose.class);
			ordered.putAll(commands);
			commands = Collections.unmodifiableMap(ordered);
		}
	}

	/**
	 * The number of completed trials in the reported phase that ended early.
	 *
	 * @param endedEarly the completed trials that ended early
	 * @param completed the completed trials in the reported phase
	 */
	public record EarlyEndShare(int endedEarly, int completed)
	{
		/** Creates the counts. */
		public EarlyEndShare
		{
			requireThat(endedEarly, "endedEarly").isNotNegative();
			requireThat(completed, "completed").isNotNegative();
			requireThat(endedEarly, "endedEarly").isLessThanOrEqualTo(completed, "completed");
		}
	}

	/**
	 * Creates a report.
	 *
	 * @param status               what the host does next, or how the campaign ended
	 * @param campaignId           the campaign's identifier
	 * @param lifecycle            the campaign's lifecycle state
	 * @param phase                the phase that the cell reports describe
	 * @param attempt              the prompt certification index that the report describes, or 0 if none
	 * @param candidate            the number of the candidate that the report describes
	 * @param snapshot             the hexadecimal identity of that candidate's snapshot
	 * @param outcome              {@code infrastructure failure} when a precise failure stopped the slice of an active
	 *                             campaign or of a campaign without an outcome, otherwise the label of the campaign's
	 *                             outcome, {@code interrupted} if work stopped without one, or {@code null}
	 * @param outcomeDetail        the precise infrastructure failure when the outcome is {@code infrastructure failure},
	 *                             otherwise {@code null}
	 * @param delivery             the label of the result that the campaign decided to deliver, or {@code null} if none
	 * @param deliveryAttempt      the prompt certification index of the delivered snapshot, or 0 if none or
	 *                             prompt-uncertified
	 * @param pending              a description of the decision that the campaign waits for, or {@code null} if none
	 * @param choices              the answers that the user may give now
	 * @param blockedEdits         the warnings of a pending blocked-edit decision, empty if none is asked now
	 * @param cells                the four outputs of each cell
	 * @param allocation           the adopted outcomes of each cell in the reported phase
	 * @param benchmark            the benchmark weights, or {@code null} before a contract is confirmed
	 * @param trialProfiles        the confirmed trial profiles and cells, or {@code null} before a contract is confirmed
	 * @param cellTier             the prompt certification scope and each test's weakest cell and development cells, or
	 *                             {@code null} before a contract is confirmed
	 * @param remaining            the minimum remaining trials
	 * @param tokens               the token statistics
	 * @param concurrency          the concurrency state
	 * @param assumptions          the descriptive check by concurrency level
	 * @param attempts             every prompt certification attempt
	 * @param keepOffers           each {@code keep improvement} choice with its evidence
	 * @param claim                the statement that the measurements support, or {@code null} before a contract is
	 *                             confirmed
	 * @param limitations          what the claim does not cover
	 * @param conditions           the measurement conditions that the claim holds under
	 * @param optimization         descriptive snapshot comparisons and retained prompt author diagnoses
	 * @param reverts              withdrawn working candidates and the estimates that triggered their replacement
	 * @param addedTestCases       the test cases added to the development part of the tests after prompt certification
	 *                             attempts ended with formal failures, in the order they were added
	 * @param certifiedEnvironment the environment that the campaign's delivered prompt certification was measured in, or
	 *                             {@code null} if the campaign delivered none
	 * @param lint                 how far lint got with each prompt test before confirmation, or {@code null} if the
	 *                             report shows no lint
	 * @param tokenUsage           the tokens that the campaign's nested sessions used, or {@code null} if the report
	 *                             shows none
	 * @param auditQueue           the disagreements between a certified evaluator and the xhigh-tier evaluator that
	 *                             audited it
	 * @param evaluators           the evaluator of each evaluated assertion and the xhigh-tier evaluator's share of the
	 *                             evaluation
	 * @param removal              what the retained records of the guard pilot show about removing the target prompt
	 *                             file, or {@code null} if the report shows no removal evidence
	 * @param continuation         what the result that carries the report permits the host agent to do next
	 * @throws NullPointerException     if any argument other than {@code outcome}, {@code outcomeDetail},
	 *                                  {@code delivery}, {@code pending}, {@code benchmark}, {@code trialProfiles},
	 *                                  {@code cellTier}, {@code claim}, {@code certifiedEnvironment}, {@code lint},
	 *                                  {@code tokenUsage} or {@code removal} is null
	 * @throws IllegalArgumentException if {@code attempt}, {@code candidate} or {@code deliveryAttempt} are negative
	 */
	public StatusReport
	{
		requireThat(status, "status").isNotNull();
		requireThat(campaignId, "campaignId").isNotBlank();
		requireThat(lifecycle, "lifecycle").isNotNull();
		requireThat(phase, "phase").isNotNull();
		requireThat(attempt, "attempt").isNotNegative();
		requireThat(candidate, "candidate").isNotNegative();
		requireThat(snapshot, "snapshot").isNotBlank();
		requireThat(deliveryAttempt, "deliveryAttempt").isNotNegative();
		requireThat(choices, "choices").isNotNull();
		requireThat(blockedEdits, "blockedEdits").isNotNull();
		requireThat(cells, "cells").isNotNull();
		requireThat(allocation, "allocation").isNotNull();
		requireThat(remaining, "remaining").isNotNull();
		requireThat(tokens, "tokens").isNotNull();
		requireThat(concurrency, "concurrency").isNotNull();
		requireThat(assumptions, "assumptions").isNotNull();
		requireThat(attempts, "attempts").isNotNull();
		requireThat(keepOffers, "keepOffers").isNotNull();
		requireThat(limitations, "limitations").isNotNull();
		requireThat(conditions, "conditions").isNotNull();
		requireThat(optimization, "optimization").isNotNull();
		requireThat(evaluators, "evaluators").isNotNull();
		requireThat(continuation, "continuation").isNotNull();
		choices = List.copyOf(choices);
		blockedEdits = List.copyOf(blockedEdits);
		cells = List.copyOf(cells);
		allocation = Map.copyOf(allocation);
		attempts = List.copyOf(attempts);
		keepOffers = List.copyOf(keepOffers);
		limitations = List.copyOf(limitations);
		conditions = Map.copyOf(conditions);
		reverts = List.copyOf(reverts);
		addedTestCases = List.copyOf(addedTestCases);
	}

	/**
	 * Returns every outcome label that a campaign can report.
	 * <p>
	 * The {@code prompt not certified} label describes a prompt-uncertified delivery rather than a campaign outcome, so
	 * it is absent.
	 *
	 * @return the labels, in campaign outcome order
	 */
	public static List<String> outcomeLabels()
	{
		List<String> labels = new ArrayList<>();
		for (Outcome outcome : Outcome.values())
		{
			if (outcome != Outcome.PROMPT_NOT_CERTIFIED)
				labels.add(outcome.label());
		}
		labels.add(INTERRUPTED);
		labels.add(INFRASTRUCTURE_FAILURE);
		return labels;
	}

	/**
	 * Builds the report of a campaign.
	 *
	 * @param campaign the campaign
	 * @param evidence what the campaign does not persist
	 * @return the report
	 * @throws NullPointerException if any argument is null
	 */
	public static StatusReport of(Campaign campaign, ReportEvidence evidence)
	{
		requireThat(campaign, "campaign").isNotNull();
		requireThat(evidence, "evidence").isNotNull();
		PromptCertificationAttempt attempt = Phase.reportedAttempt(campaign).orElse(null);
		Phase phase = Phase.of(campaign);
		Candidate candidate = campaign.development().working();
		int attemptIndex = 0;
		if (attempt != null)
		{
			candidate = attempt.candidate();
			attemptIndex = attempt.index();
		}
		AssumptionReport assumptions = AssumptionReport.of(evidence);
		String outcome = null;
		String outcomeDetail = null;
		// An active campaign's outcome is an earlier prompt certification attempt's, which the attempts still report.
		// Showing it instead of the failure would hide why the slice stopped, and the host agent would keep running slices
		// that stop at once
		boolean showsFailure = evidence.infrastructureFailure() != null &&
			(campaign.lifecycle() == Lifecycle.ACTIVE || campaign.outcome() == null);
		if (showsFailure)
		{
			outcome = INFRASTRUCTURE_FAILURE;
			outcomeDetail = evidence.infrastructureFailure();
		}
		else if (campaign.outcome() != null)
			outcome = campaign.outcome().label();
		else if (evidence.interrupted())
			outcome = INTERRUPTED;
		String delivery = null;
		int deliveryAttempt = 0;
		if (campaign.delivery() != null)
		{
			delivery = campaign.delivery().label().label();
			deliveryAttempt = campaign.delivery().attempt();
		}

		List<CellReport> cells = List.of();
		Map<String, Integer> allocation = new LinkedHashMap<>();
		Benchmark benchmark = null;
		TrialProfiles trialProfiles = null;
		String claim = null;
		EvaluatorReport evaluators = EvaluatorReport.of(campaign, evidence);
		List<AttemptSummary> attempts = new ArrayList<>();
		List<KeepOffer> keepOffers = new ArrayList<>();
		List<String> limitations = new ArrayList<>(FIXED_LIMITATIONS);
		limitations.addAll(PromptCertifiedEnvironment.acceptedChangeLines(campaign.identity()));
		if (campaign.isConfirmed())
		{
			cells = CellReports.of(campaign, attempt);
			for (CellReport cell : cells)
				allocation.put(cell.cell(), cell.trials());
			benchmark = benchmark(campaign.contract());
			trialProfiles = campaign.contract().profiles();
			claim = claim(campaign, candidate, evaluators);
			if (evaluators.hasCheaperTier())
				limitations.add(CHEAPER_TIER_LIMITATION);
			limitations.addAll(campaign.contract().limitations());
			attempts = attempts(campaign);
			keepOffers = keepOffers(campaign);
		}
		if (evidence.symbolicLinks())
			limitations.add(SYMBOLIC_LINK_LIMITATION);
		Map<String, String> conditions = conditions(campaign.identity());
		OptimizationReport optimization = OptimizationReport.of(campaign);

		List<ChoiceItem> choices = choices(campaign);
		return new StatusReport(status(campaign, evidence), campaign.header().id(), campaign.lifecycle(),
			phase, attemptIndex,
			candidate.number(), candidate.snapshot().hex(), outcome, outcomeDetail, delivery, deliveryAttempt,
			describe(campaign, evidence), choices, blockedEdits(campaign), cells, allocation,
			benchmark, trialProfiles, CellTierReport.of(campaign), RemainingWork.of(campaign),
			TokenStatistics.of(campaign.optimization().tokenUsage()),
			concurrency(campaign, evidence.sharedHoldUntil(), commands(campaign, phase, attemptIndex)),
			earlyEndShare(campaign, phase, attemptIndex), assumptions,
			attempts, keepOffers, claim, limitations, conditions,
			optimization, campaign.development().reverts(), AddedTestCaseReport.of(campaign),
			evidence.certifiedEnvironment(), evidence.lint(), evidence.tokenUsage(),
			evidence.auditQueue(), evaluators,
			RemovalReport.of(campaign, evidence.pilots(), evidence.schema(), optimization),
			Continuation.of(campaign, evidence.pilotUnfinished(), choices));
	}

	/**
	 * Returns the report with another continuation, for a result whose caller may do less with the campaign than its
	 * stored state permits, or whose material changes what the user is asked.
	 *
	 * @param continuation what the result permits the host agent to do next
	 * @return the report
	 * @throws NullPointerException if {@code continuation} is null
	 */
	public StatusReport withContinuation(Continuation continuation)
	{
		return new StatusReport(status, campaignId, lifecycle, phase, attempt, candidate, snapshot, outcome,
			outcomeDetail, delivery, deliveryAttempt, pending, choices, blockedEdits, cells, allocation, benchmark,
			trialProfiles, cellTier, remaining, tokens, concurrency, earlyEndShare, assumptions, attempts, keepOffers,
			claim, limitations, conditions, optimization, reverts, addedTestCases, certifiedEnvironment, lint,
			tokenUsage, auditQueue, evaluators, removal, continuation);
	}

	/**
	 * Counts completed trials in the phase that the report describes.
	 *
	 * @param campaign the campaign
	 * @param phase the reported phase
	 * @param attempt the reported prompt certification attempt, or 0 for development
	 * @return the share counts
	 */
	private static EarlyEndShare earlyEndShare(Campaign campaign, Phase phase, int attempt)
	{
		long endedEarly = 0;
		long completed = 0;
		for (Map.Entry<Purpose, Map<Integer, EarlyEndCounts>> entry :
			campaign.optimization().earlyEnds().entrySet())
		{
			boolean formal = switch (entry.getKey())
			{
				case FORMAL, CONTROL, INCUMBENT -> true;
				default -> false;
			};
			if (formal != (phase == Phase.FORMAL))
				continue;
			int attemptIndex = 0;
			if (phase == Phase.FORMAL)
				attemptIndex = attempt;
			EarlyEndCounts counts = entry.getValue().get(attemptIndex);
			if (counts == null)
				continue;
			completed += counts.completed();
			endedEarly += counts.endedEarly();
		}
		return new EarlyEndShare(Math.toIntExact(endedEarly), Math.toIntExact(completed));
	}

	/**
	 * Returns what the host agent does next, or how a campaign that ended finished.
	 * <p>
	 * An inactive campaign reports its recorded outcome or delivery label, or {@code interrupted} if neither exists. An
	 * active campaign whose guard pilot a command left with trials to run is {@code running}: the host agent repeats
	 * the command, and the campaign waits for the user only once the pilot ends.
	 *
	 * @param campaign the campaign
	 * @param evidence what the campaign does not persist
	 * @return the status
	 */
	private static ReportStatus status(Campaign campaign, ReportEvidence evidence)
	{
		return switch (campaign.lifecycle())
		{
			case FINISHED, CLOSED, CANCELLED ->
			{
				if (campaign.outcome() != null)
					yield new ReportStatus.Ended(campaign.outcome());
				if (campaign.delivery() != null)
					yield new ReportStatus.Ended(campaign.delivery().label());
				yield new ReportStatus.Interrupted();
			}
			case ACTIVE ->
			{
				if (evidence.pilotUnfinished())
					yield new ReportStatus.Active(Status.RUNNING);
				if (!campaign.isConfirmed() || campaign.pending() != null || campaign.revisionRequested())
					yield new ReportStatus.Active(Status.AWAITING_USER);
				yield new ReportStatus.Active(Status.RUNNING);
			}
		};
	}

	/**
	 * Describes the decision that a campaign waits for.
	 *
	 * @param campaign the campaign
	 * @param evidence what the campaign does not persist
	 * @return the description, or {@code null} if the campaign is inactive or waits for no decision
	 */
	private static String describe(Campaign campaign, ReportEvidence evidence)
	{
		if (campaign.lifecycle() != Lifecycle.ACTIVE)
			return null;
		PendingDecision pending = campaign.pending();
		if (pending == null)
		{
			// A revised proposal that a command left with its guard pilot unfinished is not yet ready to confirm
			if (campaign.isConfirmed() && campaign.revisionRequested() && !evidence.pilotUnfinished())
				return REVISION_PENDING;
			return null;
		}
		return switch (pending)
		{
			case PendingDecision.MeasurementChanged changed -> describeMeasurementChanged(campaign.identity(), changed);
			case PendingDecision.ConflictFound conflicts -> describeConflict(conflicts.current());
			case PendingDecision.UnownedChange change -> "a change that CAT did not make: " + change.description();
			case PendingDecision.TrialFailures _ -> "a trial ran without an outcome and needs a retry";
			case PendingDecision.CalibrationFailure failure -> "calibration failed: " + failure.detail();
			case PendingDecision.PilotFailure failure ->
				"a guard pilot trial ran without an outcome and needs a retry: " + failure.detail();
			case PendingDecision.AssertionCheckFailure failure ->
				"an assertion check needs a retry: " + failure.detail();
			case PendingDecision.ContractRevision revision -> describeRevision(revision);
			case PendingDecision.CheckpointReached checkpoint ->
				"review checkpoint reached in cell " + checkpoint.cell() + " after " + checkpoint.outcomes() +
					" outcomes";
			case PendingDecision.FailuresNotReproduced notReproduced ->
				describeNotReproduced(campaign.attempt(notReproduced.attempt()));
			case PendingDecision.ImprovementProven proven ->
				"attempt " + proven.attempt() + " proved an improvement without certifying";
			case PendingDecision.RegressionTradeOff tradeOff ->
				"attempt " + tradeOff.attempt() + " prompt certified but is proven worse in a cell";
			case PendingDecision.PromptCertificationUnavailable unavailable -> unavailable.outcome().label();
			case PendingDecision.BlockedEdits warnings ->
			{
				List<String> edits = new ArrayList<>();
				for (BlockedEdit warning : warnings.warnings())
					edits.add("requirement " + warning.requirement() + " at " + warning.path());
				yield "a prompt author needs edits outside the editable files: " + String.join("; ", edits);
			}
			case PendingDecision.TestRevisionBlocked blocked -> describeBlocked(blocked);
			case PendingDecision.LintPaused paused -> paused.detail();
			case PendingDecision.DevelopmentStalled stalled -> describeStalled(campaign, stalled);
		};
	}

	/**
	 * Describes the measurement conditions that changed, naming each condition's recorded and observed values when
	 * known.
	 *
	 * @param recorded the campaign's recorded measurement conditions
	 * @param changed the pending measurement change
	 * @return the description
	 */
	private static String describeMeasurementChanged(MeasurementIdentity recorded,
		PendingDecision.MeasurementChanged changed)
	{
		MeasurementIdentity observed = changed.observed();
		Set<String> cells = new TreeSet<>(recorded.cells().keySet());
		cells.addAll(observed.cells().keySet());
		for (MeasurementIdentity accepted : recorded.acceptedChanges())
			cells.addAll(accepted.cells().keySet());

		List<String> details = new ArrayList<>();
		for (MeasurementCondition condition : changed.changed())
		{
			String from = recorded.values().get(condition);
			String to = observed.values().get(condition);
			boolean campaignWide = from != null && to != null && !from.equals(to) &&
				!recorded.equivalentValue(observed, null, condition);
			if (campaignWide)
			{
				details.add(describeConditionChange(condition.displayName(), from, to,
					acceptedValues(recorded, null, condition, from)));
			}
			boolean cellReported = false;
			for (String cell : cells)
			{
				String fromCell = recorded.valueOf(cell, condition);
				String toCell = observed.valueOf(cell, condition);
				if (fromCell == null || toCell == null || fromCell.equals(toCell) ||
					recorded.equivalentValue(observed, cell, condition))
				{
					continue;
				}
				if (campaignWide && fromCell.equals(from) && toCell.equals(to))
					continue;
				details.add(describeConditionChange(condition.displayName() + " in cell " + cell, fromCell, toCell,
					acceptedValues(recorded, cell, condition, fromCell)));
				cellReported = true;
			}
			if (!campaignWide && !cellReported)
				details.add(describeUnavailableChange(condition.displayName(), from, to));
		}

		StringBuilder text = new StringBuilder(256);
		if (details.size() == 1)
		{
			text.append("a measurement condition changed: ").append(details.getFirst());
			if (changed.isLoaderChanged())
				text.append(" (cannot continue within this campaign)");
			return text.toString();
		}
		text.append("measurement conditions changed:");
		for (String detail : details)
			text.append("\n  - ").append(detail);
		if (changed.isLoaderChanged())
			text.append("\nA loader configuration change cannot continue within this campaign.");
		return text.toString();
	}

	/**
	 * Formats one changed condition whose recorded and observed values are both known.
	 *
	 * @param name the condition's human-readable name, with any cell qualifier
	 * @param recorded the recorded value
	 * @param observed the observed value
	 * @param accepted previously accepted values other than {@code recorded}
	 * @return the formatted change
	 */
	private static String describeConditionChange(String name, String recorded, String observed, List<String> accepted)
	{
		StringBuilder text = new StringBuilder(128).append(name).append(" changed from ").append(singleLine(recorded));
		if (!accepted.isEmpty())
			text.append(" (also accepted: ").append(String.join(", ", accepted)).append(')');
		return text.append(" to ").append(singleLine(observed)).toString();
	}

	/**
	 * Formats one changed condition when its recorded or observed value is unavailable.
	 *
	 * @param name the condition's human-readable name
	 * @param recorded the recorded value, or {@code null} if unknown
	 * @param observed the observed value, or {@code null} if unknown
	 * @return the formatted change
	 */
	private static String describeUnavailableChange(String name, String recorded, String observed)
	{
		if (recorded != null)
			return name + " changed (recorded: " + singleLine(recorded) + "; observed value unknown)";
		if (observed != null)
			return name + " changed (recorded value unknown; observed: " + singleLine(observed) + ")";
		return name + " changed (recorded and observed values unknown)";
	}

	/**
	 * Returns previously accepted values of a condition that differ from its originally recorded value.
	 *
	 * @param recorded the campaign's recorded conditions
	 * @param cell the cell identifier, or {@code null} for campaign-wide conditions
	 * @param condition the condition
	 * @param original the originally recorded value
	 * @return the distinct previously accepted values, in acceptance order
	 */
	private static List<String> acceptedValues(MeasurementIdentity recorded, String cell,
		MeasurementCondition condition, String original)
	{
		Set<String> accepted = new LinkedHashSet<>();
		for (MeasurementIdentity change : recorded.acceptedChanges())
		{
			String value;
			if (cell == null)
				value = change.values().get(condition);
			else
				value = change.valueOf(cell, condition);
			if (value != null && !value.equals(original))
				accepted.add(singleLine(value));
		}
		return List.copyOf(accepted);
	}

	/**
	 * Replaces line breaks in a recorded or observed value so each changed condition renders on one line.
	 *
	 * @param value the value
	 * @return the value with line breaks written as {@code \\n}
	 */
	private static String singleLine(String value)
	{
		return value.replace("\r\n", "\\n").replace("\n", "\\n");
	}

	/**
	 * Describes a contract revision that the contract author has not derived.
	 *
	 * @param revision the pending decision
	 * @return what the campaign kept and what the user may do, true of whether a derivation failed
	 */
	private static String describeRevision(PendingDecision.ContractRevision revision)
	{
		if (!revision.hasFailed())
		{
			return "a contract revision is being derived from the feedback that the campaign kept. If no command is " +
				"deriving it, run `decide` with `retry` to derive it again";
		}
		return "the contract author could not derive the contract revision: " + revision.failure() + "\nThe " +
			"campaign kept the feedback. Run `decide` with `retry` to derive the revision from it again, or " +
			"`request-changes` with other feedback";
	}

	/**
	 * Describes the prompt tests whose development stalled.
	 *
	 * @param campaign the campaign
	 * @param stalled the pending decision
	 * @return each test with each of its cells' development estimates after each of the rounds without progress
	 */
	private static String describeStalled(Campaign campaign, PendingDecision.DevelopmentStalled stalled)
	{
		StringBuilder text = new StringBuilder(256).append("development stalled: ").
			append(StallProgress.ROUNDS).append(" completed rounds in a row made no progress in test");
		if (stalled.tests().size() > 1)
			text.append('s');
		text.append(' ').append(String.join(", ", stalled.tests())).
			append(". Each cell's development estimate (95% lower bound) after each round:");
		for (String test : stalled.tests())
		{
			StallProgress progress = campaign.development().stalls().get(test);
			if (progress == null)
				continue;
			text.append("\n  test ").append(test).append(':');
			for (int i = 0; i < progress.rounds().size(); ++i)
			{
				text.append("\n    round ").append(i + 1).append(':');
				for (Map.Entry<String, Double> estimate : progress.rounds().get(i).entrySet())
				{
					text.append(' ').append(estimate.getKey()).append(' ').
						append(String.format(Locale.ROOT, "%.3f", estimate.getValue()));
				}
			}
		}
		return text.toString();
	}

	/**
	 * Describes a test revision that needs the user's decision.
	 *
	 * @param blocked the blocked test revision
	 * @return the test, why no revision can proceed and the proposed requirement change, if any
	 */
	private static String describeBlocked(PendingDecision.TestRevisionBlocked blocked)
	{
		String text = switch (blocked.reason())
		{
			case UNPROVABLE -> "no organic test can prove the claims of test " + blocked.test() + ": ";
			case REQUIREMENT_CHANGE -> "a revision of test " + blocked.test() + " would change its claims: ";
		} + blocked.reasons();
		if (blocked.proposedChange().isBlank())
			return text;
		return text + "\nProposed requirement change: " + blocked.proposedChange();
	}

	/**
	 * Describes the failure groups of an ended attempt that did not reproduce in development.
	 *
	 * @param attempt the attempt
	 * @return each such group with its formal failures and reproduction counts
	 */
	private static String describeNotReproduced(PromptCertificationAttempt attempt)
	{
		List<String> groups = new ArrayList<>();
		for (FailureGroup group : attempt.groups())
		{
			if (group.status() != FailureGroup.Status.NOT_REPRODUCED)
				continue;
			groups.add("cell " + group.cellId() + ", test " + group.testId() + ", assertion " +
				group.failed().assertionId() + " through " + group.failed().behavior() + ": " +
				group.formalFailures() + " formal failures; " + group.failures() + " of " + group.trials() +
				" reproduction trials in " + group.rounds().size() + " rounds failed that way");
		}
		return "formal failures of attempt " + attempt.index() + " did not reproduce in development: " +
			String.join("; ", groups);
	}

	/**
	 * Describes the first unresolved conflict and its offered resolutions.
	 *
	 * @param conflict the conflict
	 * @return its requirements, quotations and numbered resolutions
	 */
	private static String describeConflict(PromptAuthorConflict conflict)
	{
		StringBuilder text = new StringBuilder(256);
		text.append("conflicting requirements: ").append(String.join(", ", conflict.requirementIds())).append('\n');
		for (PromptAuthorConflict.Quotation quotation : conflict.quotations())
			text.append(quotation.path()).append(": ").append(quotation.text()).append('\n');
		for (int i = 0; i < conflict.resolutions().size(); ++i)
		{
			text.append("  ").append(i + 1).append(". ").append(conflict.resolutions().get(i));
			if (i + 1 == conflict.recommended())
				text.append(" (recommended: ").append(conflict.reason()).append(')');
			text.append('\n');
		}
		return text.toString().stripTrailing();
	}

	/**
	 * Returns the warnings of the blocked-edit decision that a campaign asks for now.
	 *
	 * @param campaign the campaign
	 * @return the warnings, empty if the campaign asks for no blocked-edit decision now
	 */
	private static List<BlockedEdit> blockedEdits(Campaign campaign)
	{
		if (campaign.lifecycle() == Lifecycle.ACTIVE &&
			campaign.pending() instanceof PendingDecision.BlockedEdits warnings)
		{
			return warnings.warnings();
		}
		return List.of();
	}

	/**
	 * Returns the answers that the user may give now.
	 *
	 * @param campaign the campaign
	 * @return the choices
	 */
	private static List<ChoiceItem> choices(Campaign campaign)
	{
		List<ChoiceItem> items = new ArrayList<>();
		for (Choice choice : campaign.choices())
		{
			switch (choice)
			{
				case RESOLUTION ->
				{
					PromptAuthorConflict conflict = ((PendingDecision.ConflictFound) campaign.pending()).current();
					for (int i = 1; i <= conflict.resolutions().size(); ++i)
						items.add(new ChoiceItem(choice, 0, false, 0, conflict, i));
				}
				case KEEP_IMPROVEMENT ->
				{
					for (ImprovementOffer offer : KeepImprovement.offers(campaign))
						items.add(new ChoiceItem(choice, offer.attempt(), offer.historical(), 0));
				}
				case MORE_EVIDENCE ->
				{
					int above = 0;
					if (campaign.pending() instanceof PendingDecision.CheckpointReached checkpoint)
						above = checkpoint.outcomes();
					items.add(new ChoiceItem(choice, 0, false, above));
				}
				default -> items.add(new ChoiceItem(choice, 0, false, 0));
			}
		}
		return items;
	}

	/**
	 * Returns the benchmark weights of a contract: each cell of the prompt certification scope weighs its prompt test's
	 * held-out test cases equally.
	 *
	 * @param contract the contract
	 * @return the benchmark
	 */
	private static Benchmark benchmark(Contract contract)
	{
		List<Benchmark.CellWeights> weights = new ArrayList<>();
		for (Cell cell : CellTier.scopeCells(contract))
		{
			int testCases = contract.split().testCases(contract.testOf(cell), Part.HELD_OUT).size();
			weights.add(new Benchmark.CellWeights(cell.id(), testCases, 1.0 / testCases));
		}
		return new Benchmark(weights);
	}

	/**
	 * Returns the measurement conditions by name. A condition of one cell is named
	 * {@code CONDITION[cell]}.
	 *
	 * @param identity the measurement identity
	 * @return the value of each recorded condition
	 */
	private static Map<String, String> conditions(MeasurementIdentity identity)
	{
		Map<String, String> conditions = new LinkedHashMap<>();
		for (Map.Entry<MeasurementCondition, String> entry : identity.values().entrySet())
			conditions.put(EnumNames.lowerCase(entry.getKey()), entry.getValue());
		for (Map.Entry<String, Map<MeasurementCondition, String>> cell : identity.cells().entrySet())
		{
			for (Map.Entry<MeasurementCondition, String> entry : cell.getValue().entrySet())
				conditions.put(EnumNames.lowerCase(entry.getKey()) + "[" + cell.getKey() + "]", entry.getValue());
		}
		return conditions;
	}

	/**
	 * Returns the statement that the measurements support. The benchmark counts the cells of the prompt certification
	 * scope; a claim that covers only each test's weakest cell names each test's profile and says that no other
	 * profile was prompt certified.
	 *
	 * @param campaign the campaign, which has a confirmed contract
	 * @param candidate the candidate that the report describes
	 * @param evaluators the evaluator of each evaluated assertion
	 * @return the claim
	 */
	private static String claim(Campaign campaign, Candidate candidate, EvaluatorReport evaluators)
	{
		Contract contract = campaign.contract();
		AssertionEvaluatorProfile evaluator = contract.evaluator();
		List<String> values = new ArrayList<>();
		for (Map.Entry<String, String> entry : new TreeMap<>(conditions(campaign.identity())).entrySet())
			values.add(entry.getKey() + "=" + entry.getValue());
		List<Cell> scopeCells = CellTier.scopeCells(contract);
		StringBuilder text = new StringBuilder(1_024).append("The pass rates describe candidate ").
			append(candidate.number()).
			append(" on the held-out part of the balanced benchmark of ").append(scopeCells.size()).
			append(" cells, whose weights are testing assumptions, not usage frequencies, under the measured " +
				"conditions ").append(String.join(", ", values)).
			append(". The evaluators apply the decision rule: ").append(evaluator.decisionRule());
		if (text.charAt(text.length() - 1) != '.')
			text.append('.');
		List<String> statements = evaluators.statements();
		if (!statements.isEmpty())
			text.append(" Evaluators: ").append(String.join("; ", statements)).append('.');
		String claim = text.toString();
		if (contract.profiles().scope() != PromptCertificationScope.WEAKEST_CELL)
			return claim;
		List<String> profiles = new ArrayList<>();
		boolean shared = contract.profiles().byHarness().size() > 1;
		for (Cell cell : scopeCells)
		{
			String harness = "";
			if (shared)
				harness = " in " + cell.harness().orElseThrow().commandName();
			profiles.add(cell.testId() + harness + " under " + cell.profile().label());
		}
		return claim + " Prompt certification covered only each test's weakest cell: " + String.join(", ", profiles) +
			". No other profile was prompt certified.";
	}

	/**
	 * Returns how the shell commands of the reported phase's completed trial sessions ran. A prompt certification
	 * attempt's report counts its formal, control and incumbent trials; a development report counts the trials of every
	 * other purpose.
	 *
	 * @param campaign the campaign
	 * @param phase    the reported phase
	 * @param attempt  the reported prompt certification index, or 0 if none
	 * @return the counts by purpose
	 */
	private static Map<Purpose, CommandCounts> commands(Campaign campaign, Phase phase, int attempt)
	{
		Map<Purpose, CommandCounts> counts = new EnumMap<>(Purpose.class);
		if (phase == Phase.UNCONFIRMED)
			return counts;
		for (Map.Entry<Purpose, Map<Integer, CommandCounts>> entry : campaign.optimization().commands().entrySet())
		{
			boolean promptCertification = switch (entry.getKey())
			{
				case FORMAL, CONTROL, INCUMBENT -> true;
				case DEVELOPMENT, RACE, BASELINE, DIAGNOSTIC, PROMOTION, REPRODUCTION -> false;
			};
			if (promptCertification != (phase == Phase.FORMAL))
				continue;
			CommandCounts observed = entry.getValue().get(attempt);
			if (observed != null)
				counts.put(entry.getKey(), observed);
		}
		return counts;
	}

	/**
	 * Returns the concurrency state.
	 *
	 * @param campaign the campaign
	 * @param sharedHoldUntil the end of the hold on the harness's shared capacity, or {@code null} if none lasts
	 * @param commands how the shell commands of the reported phase's completed trial sessions ran, by purpose
	 * @return the state
	 */
	private static Concurrency concurrency(Campaign campaign, Instant sharedHoldUntil,
		Map<Purpose, CommandCounts> commands)
	{
		Throttle throttle = campaign.throttle();
		Instant holdUntil = null;
		if (!throttle.holdUntil().equals(Instant.EPOCH))
			holdUntil = throttle.holdUntil();
		return new Concurrency(ConcurrencyPolicy.window(campaign), campaign.ceiling(), campaign.windows().halvings(),
			holdUntil, throttle.windowCap(), throttle.backoffs(), sharedHoldUntil, commands);
	}

	/**
	 * Returns every prompt certification attempt with its applicability.
	 *
	 * @param campaign the campaign, which has a confirmed contract
	 * @return the summaries
	 */
	private static List<AttemptSummary> attempts(Campaign campaign)
	{
		List<AttemptSummary> summaries = new ArrayList<>();
		for (PromptCertificationAttempt attempt : campaign.attempts())
		{
			Applicability applicability = Applicability.of(attempt, campaign.development().working().snapshot(),
				campaign.identity(), PromptCertificationParameters.current(attempt.index(),
				campaign.contract().minimumPassRate()));
			String outcome = null;
			if (attempt.outcome() != null)
				outcome = attempt.outcome().label();
			summaries.add(AttemptSummary.of(attempt.index(), outcome, applicability, undecided(attempt)));
		}
		return summaries;
	}

	/**
	 * Describes the cells that ended an inconclusive attempt: each cell that was out of reach or reached its cap, with
	 * its adopted counts.
	 *
	 * @param attempt the attempt
	 * @return the descriptions, in cell order, or empty unless the attempt ended inconclusive
	 */
	private static List<String> undecided(PromptCertificationAttempt attempt)
	{
		if (attempt.outcome() != Outcome.INCONCLUSIVE)
			return List.of();
		List<String> undecided = new ArrayList<>();
		for (String cell : attempt.procedure().cells())
		{
			String reason = switch (DecisionTable.cellDecision(attempt, cell))
			{
				case OUT_OF_REACH -> "out of reach";
				case CAP_REACHED -> "at its cap";
				case UNDECIDED, PROMPT_CERTIFIED, CLEARLY_BELOW, BELOW_CONTROL, BELOW_INCUMBENT -> null;
			};
			if (reason != null)
			{
				CellCounts counts = attempt.count(cell);
				undecided.add(cell + " " + reason + " with " + counts.passes() + " passes and " + counts.failures() +
					" failures");
			}
		}
		return undecided;
	}

	/**
	 * Returns each keep-improvement choice with the evidence that qualifies it.
	 *
	 * @param campaign the campaign, which has a confirmed contract
	 * @return the offers
	 */
	private static List<KeepOffer> keepOffers(Campaign campaign)
	{
		List<KeepOffer> offers = new ArrayList<>();
		for (ImprovementOffer offer : KeepImprovement.offers(campaign))
		{
			PromptCertificationAttempt attempt = campaign.attempt(offer.attempt());
			if (!Comparability.of(attempt.identity(), attempt.procedure().baselineIdentity()).isComparable())
				continue;
			DecisionBoundaries boundaries = attempt.procedure().boundaries();
			double weakest = 1.0;
			List<KeepOffer.CellEvidence> cells = new ArrayList<>();
			for (String cell : attempt.procedure().cells())
			{
				CellCounts counts = attempt.count(cell);
				weakest = Math.min(weakest, ExploratoryBounds.wilson(counts.passes(), counts.outcomes()).lower());
				ComparisonBoundaries comparison = CellReports.comparison(attempt, cell);
				Comparison frozen = comparison.comparison();
				Interval difference = frozen.difference(
					ConfidenceBounds.lower(counts.passes(), counts.failures(), boundaries.level()),
					ConfidenceBounds.upper(counts.passes(), counts.failures(), boundaries.level(),
						boundaries.minimumPassRate()));
				String state = CellReports.improvementState(comparison, counts);
				String note = null;
				if (!state.equals(CellReports.PROVEN_BETTER) && difference.lower() < 0)
				{
					note = "Not proven better: the candidate might be slightly worse, because the lower end of the " +
						"difference interval is below 0.";
				}
				cells.add(new KeepOffer.CellEvidence(cell, counts.passes(), counts.outcomes(), state,
					frozen.incumbentUpper().doubleValue(), frozen.incumbentLower().doubleValue(), difference, note));
			}
			List<String> differing = new ArrayList<>();
			for (MeasurementCondition condition : offer.differing())
				differing.add(EnumNames.lowerCase(condition));
			offers.add(new KeepOffer(offer.attempt(), offer.historical(), differing, weakest, cells));
		}
		return offers;
	}

	/**
	 * Returns the JSON status.
	 *
	 * @param mapper the mapper that creates the nodes
	 * @return the JSON object
	 * @throws NullPointerException if {@code mapper} is null
	 */
	public ObjectNode toJson(JsonMapper mapper)
	{
		requireThat(mapper, "mapper").isNotNull();
		return ReportJson.of(this, mapper);
	}

	/**
	 * Returns the human summary.
	 *
	 * @param zone the user's time zone, in which the summary shows times
	 * @return the summary text
	 * @throws NullPointerException if {@code zone} is null
	 */
	public String summary(ZoneId zone)
	{
		requireThat(zone, "zone").isNotNull();
		return ReportSummary.of(this, zone);
	}
}
