package com.holdmyspot.cat.common.optimizer.report;

import com.holdmyspot.cat.common.optimizer.campaign.Choice;
import com.holdmyspot.cat.common.optimizer.campaign.AssumptionCheck;
import com.holdmyspot.cat.common.optimizer.campaign.AuditEntry;
import com.holdmyspot.cat.common.optimizer.campaign.EvaluatorVerdict;
import com.holdmyspot.cat.common.optimizer.campaign.CommandCounts;
import com.holdmyspot.cat.common.optimizer.campaign.Purpose;
import com.holdmyspot.cat.common.optimizer.campaign.MeasurementCondition;
import com.holdmyspot.cat.common.optimizer.campaign.Harness;
import com.holdmyspot.cat.common.optimizer.campaign.Revert;
import com.holdmyspot.cat.common.optimizer.campaign.SequenceGroup;
import com.holdmyspot.cat.common.optimizer.campaign.SessionUsageRecord;
import com.holdmyspot.cat.common.optimizer.campaign.TrialKey;
import com.holdmyspot.cat.common.optimizer.contract.AssertionEvaluatorSetting;
import com.holdmyspot.cat.common.optimizer.contract.Cell;
import com.holdmyspot.cat.common.optimizer.contract.ProfileBinding;
import com.holdmyspot.cat.common.optimizer.contract.TrialProfile;
import com.holdmyspot.cat.common.optimizer.contract.TrialProfiles;
import com.holdmyspot.cat.common.optimizer.inventory.BlockedEdit;
import com.holdmyspot.cat.common.optimizer.port.RequestUsage;
import com.holdmyspot.cat.common.optimizer.port.SessionRole;
import com.holdmyspot.cat.common.optimizer.port.TokenUsage;
import com.holdmyspot.cat.common.optimizer.statistics.Interval;

import java.util.List;
import java.util.Map;
import java.util.OptionalDouble;
import java.util.OptionalLong;
import java.util.TreeMap;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Converts a {@link StatusReport} to JSON.
 */
final class ReportJson
{
	/**
	 * Prevents instantiation.
	 */
	private ReportJson()
	{
	}

	/**
	 * Converts a report.
	 *
	 * @param report the report
	 * @param mapper the mapper that creates the nodes
	 * @return the JSON object
	 */
	static ObjectNode of(StatusReport report, JsonMapper mapper)
	{
		ObjectNode root = mapper.createObjectNode();
		root.put("status", report.status().label());
		root.put("campaign", report.campaignId());
		root.put("lifecycle", EnumNames.lowerCase(report.lifecycle()));
		root.put("phase", EnumNames.lowerCase(report.phase()));
		root.put("attempt", report.attempt());
		ObjectNode candidate = root.putObject("candidate");
		candidate.put("number", report.candidate());
		candidate.put("snapshot", report.snapshot());
		putText(root, "outcome", report.outcome());
		putText(root, "outcome_detail", report.outcomeDetail());
		ObjectNode delivery = root.putObject("delivery");
		putText(delivery, "label", report.delivery());
		delivery.put("attempt", report.deliveryAttempt());
		putText(root, "pending", report.pending());
		root.set("continuation", report.continuation().toJson(mapper));
		choices(root.putArray("choices"), report);
		blockedEdits(root.putArray("blocked_edits"), report);
		ArrayNode cells = root.putArray("cells");
		for (CellReport cell : report.cells())
			cell(cells.addObject(), cell);
		ObjectNode allocation = root.putObject("allocation");
		for (Map.Entry<String, Integer> entry : report.allocation().entrySet())
			allocation.put(entry.getKey(), entry.getValue());
		benchmark(root, report);
		trialProfiles(root, report.trialProfiles());
		cellTier(root, report.cellTier());
		remaining(root.putObject("remaining"), report.remaining());
		tokens(root.putObject("tokens"), report.tokens());
		OptimizationJson.write(root, report.optimization());
		RemovalJson.write(root, report.removal());
		reverts(root.putArray("reverts"), report.reverts());
		addedTestCases(root.putArray("added_test_cases"), report.addedTestCases());
		lint(root, report.lint());
		auditQueue(root.putArray("audit_queue"), report.auditQueue());
		evaluators(root, report.evaluators());
		tokenUsage(root, report.tokenUsage());
		StatusReport.Concurrency concurrency = report.concurrency();
		ObjectNode concurrencyNode = root.putObject("concurrency");
		concurrencyNode.put("window", concurrency.window());
		concurrencyNode.put("ceiling", concurrency.ceiling());
		concurrencyNode.put("infrastructure_halvings", concurrency.infrastructureHalvings());
		if (concurrency.holdUntil() == null)
			concurrencyNode.putNull("hold_until");
		else
			concurrencyNode.put("hold_until", concurrency.holdUntil().toString());
		if (concurrency.sharedHoldUntil() == null)
			concurrencyNode.putNull("shared_hold_until");
		else
			concurrencyNode.put("shared_hold_until", concurrency.sharedHoldUntil().toString());
		concurrencyNode.put("window_cap", concurrency.windowCap());
		concurrencyNode.put("backoffs", concurrency.backoffs());
		ObjectNode earlyEndShare = root.putObject("early_end_share");
		earlyEndShare.put("ended_early", report.earlyEndShare().endedEarly());
		earlyEndShare.put("completed", report.earlyEndShare().completed());
		ObjectNode commands = concurrencyNode.putObject("commands");
		for (Map.Entry<Purpose, CommandCounts> entry : concurrency.commands().entrySet())
		{
			ObjectNode counts = commands.putObject(EnumNames.lowerCase(entry.getKey()));
			counts.put("trials", entry.getValue().sessions());
			counts.put("slow_known", entry.getValue().slowKnown());
			counts.put("slow", entry.getValue().slow());
			counts.put("empty_running_known", entry.getValue().emptyRunningKnown());
			counts.put("empty_running", entry.getValue().emptyRunning());
		}
		assumptions(root.putObject("assumptions"), report.assumptions());
		ArrayNode attempts = root.putArray("attempts");
		for (AttemptSummary attempt : report.attempts())
		{
			ObjectNode node = attempts.addObject();
			node.put("index", attempt.index());
			putText(node, "outcome", attempt.outcome());
			node.put("historical", attempt.historical());
			strings(node.putArray("changed"), attempt.changed());
			ArrayNode unchecked = node.putArray("unchecked");
			for (MeasurementCondition condition : attempt.unchecked())
				unchecked.add(EnumNames.lowerCase(condition));
			strings(node.putArray("undecided"), attempt.undecided());
		}
		keepOffers(root.putArray("keep_offers"), report);
		putText(root, "claim", report.claim());
		strings(root.putArray("limitations"), report.limitations());
		ObjectNode conditions = root.putObject("conditions");
		for (Map.Entry<String, String> entry : report.conditions().entrySet())
			conditions.put(entry.getKey(), entry.getValue());
		return root;
	}

	/**
	 * Adds the withdrawn candidates and the estimates that triggered each revert.
	 *
	 * @param array the report's revert array
	 * @param reverts the recorded withdrawals, in withdrawal order
	 */
	private static void reverts(ArrayNode array, List<Revert> reverts)
	{
		for (Revert revert : reverts)
		{
			ObjectNode node = array.addObject();
			ObjectNode withdrawn = node.putObject("withdrawn");
			withdrawn.put("number", revert.withdrawn().number());
			withdrawn.put("snapshot", revert.withdrawn().snapshot().hex());
			node.put("cell", revert.cell());
			node.put("upper_bound", revert.upperBound());
			node.put("predecessor_lower_bound", revert.predecessorLowerBound());
		}
	}

	/**
	 * Adds the test cases added to the development part of the tests.
	 *
	 * @param array the report's array of added test cases
	 * @param testCases the test cases, in the order they were added
	 */
	private static void addedTestCases(ArrayNode array, List<AddedTestCaseReport> testCases)
	{
		for (AddedTestCaseReport testCase : testCases)
		{
			ObjectNode node = array.addObject();
			node.put("attempt", testCase.attempt());
			node.put("test", testCase.testId());
			ArrayNode values = node.putArray("values");
			for (Map.Entry<String, String> value : testCase.values().entrySet())
				values.addObject().put("variable", value.getKey()).put("text", value.getValue());
			node.put("expected_outcome", testCase.expectedOutcome());
		}
	}

	/**
	 * Adds the disagreements between a certified evaluator and the xhigh-tier evaluator that audited it.
	 *
	 * @param queue the array that receives one element per disagreement
	 * @param entries the disagreements, in the order the audits found them
	 */
	private static void auditQueue(ArrayNode queue, List<AuditEntry> entries)
	{
		for (AuditEntry entry : entries)
		{
			ObjectNode element = queue.addObject();
			element.put("id", entry.id());
			element.put("test", entry.test());
			element.put("assertion", entry.assertion());
			element.put("harness", entry.harness().commandName());
			element.put("trial", entry.trial());
			element.put("response", entry.response());
			auditVerdict(element.putObject("certified"), entry.certified());
			auditVerdict(element.putObject("audit"), entry.audit());
			element.put("status", EnumNames.lowerCase(entry.status()));
			putText(element, "ruling", entry.ruling());
		}
	}

	/**
	 * Adds the evaluator of each evaluated assertion and the xhigh-tier evaluator's share of the evaluation.
	 *
	 * @param root the object that receives the arrays
	 * @param evaluators the evaluators
	 */
	private static void evaluators(ObjectNode root, EvaluatorReport evaluators)
	{
		ArrayNode settings = root.putArray("evaluator_settings");
		for (EvaluatorSettingEntry entry : evaluators.settings())
		{
			ObjectNode element = settings.addObject();
			element.put("harness", entry.harness().commandName());
			element.put("test", entry.test());
			element.put("assertion", entry.assertion());
			putText(element, "tier", entry.tier());
			putText(element, "agent", entry.agent());
			putText(element, "model", entry.model());
			putText(element, "effort", entry.effort());
			putText(element, "reason", entry.reason());
			putText(element, "stale", entry.stale());
			if (!entry.evaluated() || entry.xhigh())
			{
				element.putNull("assertion_certification_size");
				element.putNull("pilot_trials");
				element.putNull("audited_agreements");
			}
			else
			{
				element.put("assertion_certification_size", AssertionEvaluatorSetting.ASSERTION_CERTIFICATION_SIZE);
				element.put("pilot_trials", entry.pilotTrials());
				element.put("audited_agreements", entry.auditedAgreements());
			}
			element.put("statement", entry.statement());
		}
		ArrayNode shares = root.putArray("evaluator_shares");
		for (EvaluatorShares share : evaluators.shares())
		{
			ObjectNode element = shares.addObject();
			element.put("harness", share.harness().commandName());
			ObjectNode assertions = element.putObject("assertions");
			assertions.put("total", share.assertions());
			assertions.put("xhigh", share.xhighAssertions());
			reasons(assertions.putObject("by_reason"), share.assertionReasons());
			ObjectNode sessions = element.putObject("sessions");
			sessions.put("total", share.sessions());
			sessions.put("xhigh", share.xhighSessions());
			sessions.put("unclassified", share.sessionsWithoutAgent());
			reasons(sessions.putObject("by_stage"), share.sessionStages());
			putText(element, "warning", share.warning().orElse(null));
		}
	}

	/**
	 * Adds a count for each reason.
	 *
	 * @param node the object that receives the counts
	 * @param reasons the count of each reason
	 */
	private static void reasons(ObjectNode node, Map<String, Integer> reasons)
	{
		for (Map.Entry<String, Integer> reason : reasons.entrySet())
			node.put(reason.getKey(), reason.getValue());
	}

	/**
	 * Adds an evaluator's verdict on an audited trial.
	 *
	 * @param node the object that receives the verdict
	 * @param verdict the verdict
	 */
	private static void auditVerdict(ObjectNode node, EvaluatorVerdict verdict)
	{
		node.put("agent", verdict.agent());
		node.put("model", verdict.model());
		node.put("effort", verdict.effort());
		node.put("verdict", EnumNames.lowerCase(verdict.verdict()));
		node.put("rationale", verdict.rationale());
	}

	/**
	 * Adds how far lint got with each prompt test and with the trial check of the whole proposal before
	 * confirmation.
	 *
	 * @param root the report's object
	 * @param lint how far lint got, or {@code null} if the report shows no lint
	 */
	private static void lint(ObjectNode root, LintReport lint)
	{
		if (lint == null)
		{
			root.putNull("lint");
			return;
		}
		ObjectNode node = root.putObject("lint");
		ArrayNode tests = node.putArray("tests");
		for (LintReport.Test test : lint.tests())
		{
			ObjectNode element = tests.addObject();
			element.put("test", test.test());
			element.put("stage", EnumNames.lowerCase(test.stage()));
			element.put("round", test.round());
			element.put("decided", test.decided());
			element.put("total", test.total());
			strings(element.putArray("issues"), test.issues());
			ArrayNode changes = element.putArray("changes");
			for (LintReport.Change change : test.changes())
			{
				changes.addObject().put("round", change.round()).put("cause", change.cause()).
					put("difference", change.difference());
			}
		}
		ObjectNode trialCheck = node.putObject("trial_check");
		strings(trialCheck.putArray("failures"), lint.trialCheck().failures());
		trialCheck.put("round", lint.trialCheck().round());
		node.put("replaced_held_out_test_cases", lint.replaced());
	}

	/**
	 * Adds the choices.
	 *
	 * @param array the array
	 * @param report the report
	 */
	private static void choices(ArrayNode array, StatusReport report)
	{
		for (ChoiceItem choice : report.choices())
		{
			ObjectNode node = array.addObject();
			node.put("id", choice.id());
			node.put("label", choice.label());
			if (!choice.description().isEmpty())
				node.put("description", choice.description());
			if (choice.choice() == Choice.RESOLUTION)
			{
				node.put("recommended", choice.recommended());
				if (choice.recommended())
					node.put("reason", choice.reason());
			}
			if (choice.attempt() > 0)
			{
				node.put("attempt", choice.attempt());
				node.put("historical", choice.historical());
			}
			if (choice.reviewPointAbove() > 0)
				node.put("review_point_above", choice.reviewPointAbove());
		}
	}

	/**
	 * Adds the warnings of a pending blocked-edit decision.
	 *
	 * @param array the array
	 * @param report the report
	 */
	private static void blockedEdits(ArrayNode array, StatusReport report)
	{
		for (BlockedEdit warning : report.blockedEdits())
		{
			ObjectNode node = array.addObject();
			node.put("requirement", warning.requirement());
			node.put("path", warning.path().toString());
			node.put("target", warning.target().toString());
			node.put("limit", EnumNames.lowerCase(warning.limit()));
			ArrayNode choices = node.putArray("choices");
			for (BlockedEdit.Choice choice : warning.choices())
				choices.add(command(choice));
		}
	}

	/**
	 * Returns the command that gives a choice of a blocked-edit warning.
	 *
	 * @param choice the choice
	 * @return the {@code decide} identifier, or {@code request-changes} for a contract revision
	 */
	static String command(BlockedEdit.Choice choice)
	{
		return switch (choice)
		{
			case USE_EDITABLE_FILES -> "use_editable_files";
			case STOP_CAMPAIGN -> "stop";
			case REVISE_CAMPAIGN -> "request-changes";
		};
	}

	/**
	 * Adds a cell's four outputs.
	 *
	 * @param node the node
	 * @param report the cell's report
	 */
	private static void cell(ObjectNode node, CellReport report)
	{
		node.put("cell", report.cell());
		report.harness().ifPresent(harness -> node.put("evaluator", harness.commandName()));
		node.put("passes", report.passes());
		node.put("trials", report.trials());
		ObjectNode passRate = node.putObject("pass_rate");
		passRate.put("label", report.passRate().label());
		putNumber(passRate, "rate", report.passRate().rate());
		putText(passRate, "unavailable", report.passRate().unavailable());

		CellReport.Improvement improvement = report.improvement();
		ObjectNode improvementNode = node.putObject("improvement");
		putText(improvementNode, "unavailable", improvement.unavailable());
		putNumber(improvementNode, "points", improvement.points());
		if (improvement.incumbent() != null)
		{
			ObjectNode incumbent = improvementNode.putObject("incumbent");
			incumbent.put("baseline", improvement.incumbent().baseline());
			incumbent.put("passes", improvement.incumbent().passes());
			incumbent.put("trials", improvement.incumbent().trials());
		}
		putText(improvementNode, "deficiency", improvement.deficiency());
		if (improvement.difference() != null)
		{
			interval(improvementNode.putObject("difference"), improvement.difference());
			putText(improvementNode, "difference_method", improvement.differenceMethod());
		}
		putText(improvementNode, "state", improvement.state());
		putNumber(improvementNode, "incumbent_upper", improvement.incumbentUpper());
		putNumber(improvementNode, "incumbent_lower", improvement.incumbentLower());

		CellReport.Threshold comparison = report.comparison();
		ObjectNode comparisonNode = node.putObject("comparison");
		comparisonNode.put("state", comparison.state());
		comparisonNode.put("minimum_pass_rate", comparison.minimumPassRate());
		putText(comparisonNode, "commit_gate", comparison.commitGate());
		strings(comparisonNode.putArray("reasons"), comparison.reasons());
		putNumber(comparisonNode, "lower_bound", comparison.lowerBound());
		putNumber(comparisonNode, "upper_bound", comparison.upperBound());
		putNumber(comparisonNode, "alpha", comparison.alpha());
		paired(comparisonNode.putArray("controls"), comparison.controls(), "control");
		paired(comparisonNode.putArray("incumbents"), comparison.incumbents(), "incumbent");
		putText(comparisonNode, "cell_state", comparison.cellState());

		ArrayNode bars = node.putArray("error_bars");
		for (CellReport.ErrorBar bar : report.errorBars())
		{
			ObjectNode barNode = bars.addObject();
			barNode.put("method", bar.method());
			barNode.put("one_sided", bar.oneSided());
			barNode.put("exploratory", bar.exploratory());
			putNumber(barNode, "error_probability", bar.errorProbability());
			barNode.put("sample_size", bar.sampleSize());
			interval(barNode.putObject("interval"), bar.interval());
		}
	}


	/**
	 * Writes each assertion's comparison with one kind of reference trial.
	 *
	 * @param nodes the array to write to
	 * @param reports the comparisons
	 * @param reference the JSON name of the reference trials: {@code control} or {@code incumbent}
	 */
	private static void paired(ArrayNode nodes, List<CellReport.PairedReport> reports, String reference)
	{
		for (CellReport.PairedReport report : reports)
		{
			ObjectNode node = nodes.addObject();
			node.put("assertion_id", report.assertionId());
			node.put("state", report.state());
			node.put("pairs", report.pairs());
			node.put("candidate_passes", report.candidatePasses());
			node.put(reference + "_passes", report.referencePasses());
			putNumber(node, "candidate_rate", report.candidateRate());
			putNumber(node, reference + "_rate", report.referenceRate());
		}
	}
	/**
	 * Adds the benchmark weights.
	 *
	 * @param root the root
	 * @param report the report
	 */
	private static void benchmark(ObjectNode root, StatusReport report)
	{
		if (report.benchmark() == null)
		{
			root.putNull("benchmark");
			return;
		}
		ArrayNode array = root.putObject("benchmark").putArray("cells");
		for (Benchmark.CellWeights weights : report.benchmark().cells())
		{
			ObjectNode node = array.addObject();
			node.put("cell", weights.cell());
			node.put("test_cases", weights.testCases());
			node.put("test_case_weight", weights.testCaseWeight());
		}
	}

	/**
	 * Adds the confirmed trial profiles and cells.
	 *
	 * @param root the root
	 * @param profiles the trial profiles, or {@code null} before a contract is confirmed
	 */
	private static void trialProfiles(ObjectNode root, TrialProfiles profiles)
	{
		if (profiles == null)
		{
			root.putNull("trial_profiles");
			return;
		}
		ObjectNode node = root.putObject("trial_profiles");
		if (profiles.byHarness().size() > 1)
		{
			ArrayNode harnesses = node.putArray("evaluators");
			for (Map.Entry<Harness, TrialProfiles> entry : profiles.byHarness().entrySet())
			{
				ObjectNode harness = harnesses.addObject();
				harness.put("evaluator", entry.getKey().commandName());
				TrialProfiles local = entry.getValue();
				ObjectNode ranking = harness.putObject("ranking");
				ranking.put("source", local.ranking().source());
				ArrayNode families = ranking.putArray("families");
				local.ranking().families().forEach(families::add);
				localTrialProfiles(harness, local);
			}
			return;
		}
		localTrialProfiles(node, profiles);
	}

	/**
	 * Writes the inventory and cells of an individual harness.
	 *
	 * @param node     the object that receives the profile set
	 * @param profiles the individual profile set
	 */
	private static void localTrialProfiles(ObjectNode node, TrialProfiles profiles)
	{
		node.put("inventory_source", profiles.inventory().source());
		ArrayNode inventory = node.putArray("inventory");
		for (TrialProfile profile : profiles.inventory().profiles())
			profile(inventory.addObject(), profile);
		ArrayNode bindings = node.putArray("bindings");
		for (ProfileBinding binding : profiles.bindings())
		{
			ObjectNode bindingNode = bindings.addObject();
			bindingNode.put("file", binding.file());
			profile(bindingNode, binding.profile());
			bindingNode.put("outside_inventory", profiles.inventory().isOutside(binding.profile()));
		}
		ArrayNode restriction = node.putArray("restriction");
		for (TrialProfile pattern : profiles.restriction())
			profile(restriction.addObject(), pattern);
		ArrayNode cells = node.putArray("cells");
		for (Cell cell : profiles.cells())
		{
			ObjectNode cellNode = cells.addObject();
			cellNode.put("id", cell.id());
			cellNode.put("test", cell.testId());
			profile(cellNode, cell.profile());
		}
	}

	/**
	 * Adds the prompt certification scope and each test's weakest cell and development cells.
	 *
	 * @param root the root
	 * @param tier the cells, or {@code null} before a contract is confirmed
	 */
	private static void cellTier(ObjectNode root, CellTierReport tier)
	{
		if (tier == null)
		{
			root.putNull("cell_tier");
			return;
		}
		ObjectNode node = root.putObject("cell_tier");
		node.put("scope", EnumNames.lowerCase(tier.scope()));
		node.put("scope_cells", tier.scopeCells());
		ArrayNode tests = node.putArray("tests");
		for (CellTierReport.TestCells cells : tier.tests())
		{
			ObjectNode test = tests.addObject();
			test.put("test", cells.test());
			cells.harness().ifPresent(harness -> test.put("evaluator", harness.commandName()));
			test.put("weakest_cell", cells.weakestCell());
			ArrayNode development = test.putArray("development_cells");
			for (String cell : cells.developmentCells())
				development.add(cell);
		}
	}

	/**
	 * Adds a profile's model and effort. In a binding or the restriction, an empty value is an open dimension.
	 *
	 * @param node the node
	 * @param profile the profile
	 */
	private static void profile(ObjectNode node, TrialProfile profile)
	{
		node.put("model", profile.model());
		node.put("effort", profile.effort());
	}

	/**
	 * Adds the minimum remaining trials.
	 *
	 * @param node the node
	 * @param remaining the count
	 */
	private static void remaining(ObjectNode node, RemainingWork remaining)
	{
		node.put("phase", EnumNames.lowerCase(remaining.phase()));
		if (remaining.total() == null)
			node.putNull("total");
		else
			node.put("total", remaining.total().intValue());
		putText(node, "unavailable", remaining.unavailable());
		ArrayNode entries = node.putArray("entries");
		for (RemainingWork.Entry entry : remaining.entries())
		{
			ObjectNode entryNode = entries.addObject();
			entryNode.put("cell", entry.cell());
			entryNode.put("kind", EnumNames.lowerCase(entry.kind()));
			if (entry.trials() == null)
				entryNode.putNull("trials");
			else
				entryNode.put("trials", entry.trials().intValue());
			putText(entryNode, "unavailable", entry.unavailable());
		}
	}

	/**
	 * Adds the tokens that the campaign's nested sessions used, by stage, role and tier.
	 *
	 * @param root the report's object
	 * @param profile the profile, or {@code null} if the report shows none
	 */
	private static void tokenUsage(ObjectNode root, TokenUsageProfile profile)
	{
		if (profile == null)
		{
			root.putNull("token_usage");
			return;
		}
		ObjectNode node = root.putObject("token_usage");
		usage(node.putObject("total"), profile.total(), profile);
		ArrayNode stages = node.putArray("stages");
		for (TokenUsageProfile.StageUsage row : profile.stages())
		{
			ObjectNode stageNode = stages.addObject();
			stageNode.put("stage", EnumNames.lowerCase(row.stage()));
			usage(stageNode, row.usage(), profile);
		}
		ArrayNode stageSubjects = node.putArray("stage_subjects");
		for (TokenUsageProfile.StageSubjectUsage row : profile.stageSubjects())
		{
			ObjectNode rowNode = stageSubjects.addObject();
			rowNode.put("stage", EnumNames.lowerCase(row.stage()));
			subject(rowNode, row.subject());
			usage(rowNode, row.usage(), profile);
		}
		ArrayNode subjects = node.putArray("subjects");
		for (TokenUsageProfile.SubjectUsage row : profile.subjects())
		{
			ObjectNode rowNode = subjects.addObject();
			subject(rowNode, row.subject());
			usage(rowNode, row.usage(), profile);
		}
		ArrayNode without = node.putArray("without_counts");
		for (SessionUsageRecord record : profile.withoutCounts())
		{
			ObjectNode rowNode = without.addObject();
			rowNode.put("harness", record.harness().commandName());
			rowNode.put("stage", EnumNames.lowerCase(record.stage()));
			putText(rowNode, "role", record.role());
			putText(rowNode, "agent", record.agent());
			putText(rowNode, "session_id", record.sessionId());
			putText(rowNode, "model", record.model());
			putText(rowNode, "effort", record.effort());
		}
		node.put("without_session_id", profile.withoutSessionId());
		ObjectNode xhigh = node.putObject("xhigh");
		for (Map.Entry<Harness, TrialProfile> entry : new TreeMap<>(profile.bindings()).entrySet())
		{
			Harness harness = entry.getKey();
			ObjectNode harnessNode = xhigh.putObject(harness.commandName());
			harnessNode.put("model", entry.getValue().model());
			harnessNode.put("effort", entry.getValue().effort());
			xhighCounts(harnessNode.putObject("total"), profile.xhigh(harness));
			ObjectNode roles = harnessNode.putObject("roles");
			Map<String, TokenUsageProfile.XhighCounts> byRole = new TreeMap<>(profile.xhigh().
				getOrDefault(harness, Map.of()));
			for (Map.Entry<String, TokenUsageProfile.XhighCounts> role : byRole.entrySet())
				xhighCounts(roles.putObject(role.getKey()), role.getValue());
		}
		tasks(node.putObject("tasks"), profile.tasks());
		tierMerge(node.putArray("tier_merge"), profile.tierMerge());
	}

	/**
	 * Adds what the campaign's tasks used and how they ended, for the whole campaign, for each workload and for each
	 * task.
	 *
	 * @param node    the node
	 * @param profile the profile of the campaign's tasks
	 */
	private static void tasks(ObjectNode node, TaskUsageProfile profile)
	{
		taskGroup(node.putObject("total"), profile.total());
		node.put("sessions_without_task", profile.sessionsWithoutTask());
		if (profile.unreadableTrialRecords() != null)
			node.put("trial_records_unreadable", profile.unreadableTrialRecords());
		ArrayNode workloads = node.putArray("workloads");
		for (Map.Entry<SequenceGroup, TaskUsageProfile.TaskGroup> entry : profile.workloads().entrySet())
		{
			ObjectNode workloadNode = workloads.addObject();
			SequenceGroup workload = entry.getKey();
			workloadNode.put("cell", workload.cell());
			workloadNode.put("purpose", EnumNames.lowerCase(workload.purpose()));
			workloadNode.put("snapshot", workload.snapshot().hex());
			taskGroup(workloadNode, entry.getValue());
		}
		ArrayNode byTask = node.putArray("by_task");
		for (TaskUsageProfile.TaskUsage task : profile.tasks())
			task(byTask.addObject(), task);
	}

	/**
	 * Adds one task: the trial, how it ended, the number of its tool calls and model requests, and the model requests
	 * whose own counts the harness reported, each with its counts. A task whose harness reported no request has an
	 * empty list, and its reconciliation says so.
	 *
	 * @param node the node
	 * @param task the task
	 */
	private static void task(ObjectNode node, TaskUsageProfile.TaskUsage task)
	{
		TrialKey key = task.task();
		node.put("cell", key.cell());
		node.put("purpose", EnumNames.lowerCase(key.purpose()));
		node.put("snapshot", key.snapshot().hex());
		node.put("series", key.series());
		node.put("sequence", key.sequence());
		node.put("outcome", EnumNames.lowerCase(task.outcome()));
		node.put("sessions", task.sessions().size());
		node.put("reconciliation", EnumNames.lowerCase(task.reconciliation()));
		node.put("tool_calls", task.toolCalls());
		node.put("sessions_without_tool_calls", task.sessionsWithoutToolCalls());
		node.put("model_requests", task.modelRequests());
		ArrayNode requests = node.putArray("requests");
		for (RequestUsage request : task.requests())
		{
			ObjectNode requestNode = requests.addObject();
			requestNode.put("id", request.id());
			putCounts(requestNode, request.usage());
		}
	}

	/**
	 * Adds the numbers of a group of tasks: each count beside the tasks and sessions that it is out of, and null for
	 * a value that nothing was observed of.
	 *
	 * @param node  the node
	 * @param group the tasks
	 */
	private static void taskGroup(ObjectNode node, TaskUsageProfile.TaskGroup group)
	{
		node.put("tasks", group.tasks().size());
		node.put("completed_correctly", group.count(TaskOutcome.COMPLETED_CORRECTLY));
		node.put("failed", group.count(TaskOutcome.FAILED));
		node.put("incomplete", group.count(TaskOutcome.INCOMPLETE));
		node.put("unknown_outcome", group.count(TaskOutcome.UNKNOWN));
		node.put("without_usage_record", group.withoutUsageRecord());
		node.put("ended_without_usage_record", group.endedWithoutUsageRecord());
		node.put("with_session_without_counts", group.withSessionWithoutCounts());
		node.put("sessions", group.sessions());
		node.put("sessions_without_counts", group.sessionsWithoutCounts());
		tokenCounts(node, "reported", group.reported());
		node.put("requests", group.requests());
		node.put("tool_calls", group.toolCalls());
		node.put("sessions_without_tool_calls", group.sessionsWithoutToolCalls());
		tokenCounts(node, "observed", group.observed());
		ObjectNode reconciliation = node.putObject("reconciliation");
		for (TaskUsageProfile.Reconciliation value : TaskUsageProfile.Reconciliation.values())
			reconciliation.put(EnumNames.lowerCase(value), group.count(value));
		OptionalDouble tokensPerSuccess = group.tokensPerSuccess();
		if (tokensPerSuccess.isPresent())
			node.put("tokens_per_success", tokensPerSuccess.getAsDouble());
		else
			node.putNull("tokens_per_success");
		node.put("excluded_from_tokens_per_success", group.excludedFromCost());
		ObjectNode cache = node.putObject("cache");
		for (TaskUsageProfile.CacheCondition value : TaskUsageProfile.CacheCondition.values())
			cache.put(EnumNames.lowerCase(value), group.count(value));
		ArrayNode firstActions = node.putArray("first_actions");
		for (Map.Entry<String, Integer> entry : group.firstActions().entrySet())
		{
			ObjectNode actionNode = firstActions.addObject();
			actionNode.put("action", entry.getKey());
			actionNode.put("tasks", entry.getValue());
		}
		node.put("without_first_action", group.withoutFirstAction());
		node.put("with_complete_counts", group.withCompleteCounts());
		node.put("variation_tasks", group.variationTasks());
		OptionalLong leastTokens = group.leastTokens();
		if (leastTokens.isPresent())
			node.put("least_tokens", leastTokens.getAsLong());
		else
			node.putNull("least_tokens");
		OptionalLong mostTokens = group.mostTokens();
		if (mostTokens.isPresent())
			node.put("most_tokens", mostTokens.getAsLong());
		else
			node.putNull("most_tokens");
	}

	/**
	 * Adds token counts with the cached and the uncached part of the input and the reasoning part of the output.
	 * Cached input is part of the input and reasoning output is part of the output.
	 *
	 * @param node   the node
	 * @param name   the name
	 * @param counts the counts, or {@code null} if none were reported, which is written as null
	 */
	private static void tokenCounts(ObjectNode node, String name, TokenUsage counts)
	{
		if (counts == null)
		{
			node.putNull(name);
			return;
		}
		putCounts(node.putObject(name), counts);
	}

	/**
	 * Writes token counts into an object, with the cached and the uncached part of the input and the reasoning part of
	 * the output.
	 *
	 * @param node   the object that receives the counts
	 * @param counts the counts
	 */
	private static void putCounts(ObjectNode node, TokenUsage counts)
	{
		node.put("input", counts.input());
		node.put("cached_input", counts.cachedInput());
		node.put("uncached_input", counts.input() - counts.cachedInput());
		node.put("output", counts.output());
		node.put("reasoning_output", counts.reasoningOutput());
	}

	/**
	 * Adds the tiers that no problem type maps to, which are candidates to merge into the tier below.
	 *
	 * @param array the array that holds one object for each candidate
	 * @param report the tier merge report
	 */
	private static void tierMerge(ArrayNode array, TierMergeReport report)
	{
		for (TierMergeReport.Candidate candidate : report.candidates())
		{
			ObjectNode node = array.addObject();
			node.put("role", EnumNames.lowerCase(candidate.role()));
			node.put("harness", candidate.harness().commandName());
			node.put("tier", candidate.tier().suffix());
			node.put("below", candidate.below().suffix());
			node.put("counted", candidate.counted());
			if (candidate.meanInput().isEmpty())
			{
				node.putNull("mean_input");
				node.putNull("mean_output");
			}
			else
			{
				node.put("mean_input", candidate.meanInput().getAsDouble());
				node.put("mean_output", candidate.meanOutput().getAsDouble());
			}
		}
	}

	/**
	 * Adds a session subject.
	 *
	 * @param node the node
	 * @param subject the subject
	 */
	private static void subject(ObjectNode node, TokenUsageProfile.Subject subject)
	{
		putText(node, "role", subject.role());
		putText(node, "agent", subject.agent());
		putText(node, "model", subject.model());
		putText(node, "effort", subject.effort());
		node.put("label", subject.label());
	}

	/**
	 * Adds the sessions and tokens of a row.
	 *
	 * @param node the node
	 * @param usage the row's usage
	 * @param profile the profile that the row's shares are out of
	 */
	private static void usage(ObjectNode node, TokenUsageProfile.Usage usage, TokenUsageProfile profile)
	{
		node.put("sessions", usage.sessions());
		node.put("counted", usage.counted());
		node.put("input", usage.input());
		node.put("cached_input", usage.cachedInput());
		node.put("output", usage.output());
		node.put("tokens", usage.tokens());
		share(node, "token_share", profile.tokenShare(usage));
		share(node, "session_share", profile.sessionShare(usage));
	}

	/**
	 * Adds the sessions of one harness or role by whether they ran on the harness's xhigh binding.
	 *
	 * @param node the node
	 * @param counts the counts
	 */
	private static void xhighCounts(ObjectNode node, TokenUsageProfile.XhighCounts counts)
	{
		node.put("started", counts.started());
		node.put("xhigh", counts.xhigh());
		node.put("unclassified", counts.unclassified());
		share(node, "share", counts.share());
	}

	/**
	 * Adds a share.
	 *
	 * @param node the node
	 * @param name the name
	 * @param share the share, or {@link Double#NaN} if it has no denominator, which is written as null
	 */
	private static void share(ObjectNode node, String name, double share)
	{
		if (Double.isNaN(share))
			node.putNull(name);
		else
			node.put(name, share);
	}

	/**
	 * Adds the token statistics.
	 *
	 * @param node the node
	 * @param tokens the statistics
	 */
	private static void tokens(ObjectNode node, TokenStatistics tokens)
	{
		putText(node, "unavailable", tokens.unavailable());
		ObjectNode roles = node.putObject("roles");
		for (SessionRole role : SessionRole.values())
		{
			TokenStatistics.RoleUsage usage = tokens.roles().get(role);
			if (usage == null)
				continue;
			ObjectNode roleNode = roles.putObject(EnumNames.lowerCase(role));
			roleNode.put("sessions", usage.sessions());
			percentiles(roleNode.putObject("input"), usage.input());
			percentiles(roleNode.putObject("cached_input"), usage.cachedInput());
			percentiles(roleNode.putObject("output"), usage.output());
			percentiles(roleNode.putObject("reasoning_output"), usage.reasoningOutput());
		}
	}

	/**
	 * Adds percentiles.
	 *
	 * @param node the node
	 * @param percentiles the percentiles
	 */
	private static void percentiles(ObjectNode node, TokenStatistics.Percentiles percentiles)
	{
		node.put("median", percentiles.median());
		node.put("p90", percentiles.p90());
	}

	/**
	 * Adds the assumption review.
	 *
	 * @param node the node
	 * @param assumptions the review
	 */
	private static void assumptions(ObjectNode node, AssumptionReport assumptions)
	{
		ArrayNode rates = node.putArray("pass_rates_by_concurrency");
		for (AssumptionCheck.LevelRate rate : assumptions.passRatesByConcurrency())
		{
			ObjectNode rateNode = rates.addObject();
			rateNode.put("concurrency", rate.concurrency());
			rateNode.put("passes", rate.passes());
			rateNode.put("trials", rate.trials());
			interval(rateNode.putObject("interval"), rate.interval());
		}
		node.put("descriptive", true);
	}

	/**
	 * Adds the keep-improvement offers.
	 *
	 * @param array the array
	 * @param report the report
	 */
	private static void keepOffers(ArrayNode array, StatusReport report)
	{
		for (KeepOffer offer : report.keepOffers())
		{
			ObjectNode node = array.addObject();
			node.put("attempt", offer.attempt());
			node.put("historical", offer.historical());
			strings(node.putArray("differing"), offer.differing());
			node.put("weakest_lower_bound", offer.weakestLowerBound());
			ArrayNode cells = node.putArray("cells");
			for (KeepOffer.CellEvidence cell : offer.cells())
			{
				ObjectNode cellNode = cells.addObject();
				cellNode.put("cell", cell.cell());
				cellNode.put("passes", cell.passes());
				cellNode.put("trials", cell.trials());
				cellNode.put("state", cell.state());
				cellNode.put("incumbent_upper", cell.incumbentUpper());
				cellNode.put("incumbent_lower", cell.incumbentLower());
				interval(cellNode.putObject("difference"), cell.difference());
				putText(cellNode, "note", cell.note());
			}
		}
	}

	/**
	 * Adds an interval.
	 *
	 * @param node the node
	 * @param interval the interval
	 */
	private static void interval(ObjectNode node, Interval interval)
	{
		node.put("lower", interval.lower());
		node.put("upper", interval.upper());
	}

	/**
	 * Adds strings.
	 *
	 * @param array the array
	 * @param values the strings
	 */
	private static void strings(ArrayNode array, Iterable<String> values)
	{
		for (String value : values)
			array.add(value);
	}

	/**
	 * Adds a text, or null.
	 *
	 * @param node the node
	 * @param name the field name
	 * @param value the text, or {@code null}
	 */
	private static void putText(ObjectNode node, String name, String value)
	{
		if (value == null)
			node.putNull(name);
		else
			node.put(name, value);
	}

	/**
	 * Adds a number, or null.
	 *
	 * @param node the node
	 * @param name the field name
	 * @param value the number, or {@code null}
	 */
	private static void putNumber(ObjectNode node, String name, Double value)
	{
		if (value == null)
			node.putNull(name);
		else
			node.put(name, value.doubleValue());
	}
}
