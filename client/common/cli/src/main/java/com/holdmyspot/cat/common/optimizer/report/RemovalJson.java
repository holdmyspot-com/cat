package com.holdmyspot.cat.common.optimizer.report;

import com.holdmyspot.cat.common.optimizer.campaign.Harness;

import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Writes the removal evidence of a guard pilot's retained records in status JSON.
 */
final class RemovalJson
{
	/**
	 * Prevents instantiation.
	 */
	private RemovalJson()
	{
	}

	/**
	 * Writes the removal evidence under {@code removal}, which is null if the report shows none. The reach and the
	 * saving are always null, each beside the reason that it is unavailable. {@code control_source_limit} is null if
	 * the confirmed contract records no limitation of its control trials.
	 * <p>
	 * {@code deletion_tested} is intentionally fixed at false and is computed from no record: every control trial of
	 * the pilot leaves the emptied target in place, so no retained record can establish a tested deletion, however
	 * many assertions passed. Code that derives the value from the records would report a deletion that no trial ran.
	 *
	 * @param root   the status object
	 * @param report the removal evidence, or {@code null} if the report shows none
	 */
	static void write(ObjectNode root, RemovalReport report)
	{
		if (report == null)
		{
			root.putNull("removal");
			return;
		}
		ObjectNode node = root.putObject("removal");
		node.put("deletion_tested", false);
		node.put("control_source_limit", report.controlSourceLimit());
		ArrayNode instructionFileOf = node.putArray("instruction_file_of");
		for (Harness harness : report.instructionFileOf())
			instructionFileOf.add(harness.commandName());
		node.put("scope", EnumNames.lowerCase(report.scope()));
		node.put("scope_cells", report.scopeCells());
		ObjectNode size = node.putObject("target_size");
		size.put("bytes", report.targetSize().bytes());
		size.put("words", report.targetSize().words());
		size.put("unavailable", report.targetSize().unavailable());
		node.putNull("reach");
		node.put("reach_unavailable", RemovalReport.REACH_UNAVAILABLE);
		node.putNull("saving");
		node.put("saving_unavailable", RemovalReport.SAVING_UNAVAILABLE);
		ArrayNode costConditions = node.putArray("cost_conditions");
		for (String statement : report.costConditions())
			costConditions.add(statement);
		ArrayNode limits = node.putArray("limits");
		for (String limit : report.limits())
			limits.add(limit);
		ArrayNode tests = node.putArray("tests");
		for (RemovalReport.TestEvidence test : report.tests())
			test(tests.addObject(), test);
	}

	/**
	 * Writes the evidence of one test and harness. Without a retained record, {@code pilot_cell},
	 * {@code pilot_cell_in_scope} and {@code paused} are null. {@code stop_reason} is null for a pilot that ran every
	 * trial and without a retained record.
	 *
	 * @param node the test's object
	 * @param test the evidence
	 */
	private static void test(ObjectNode node, RemovalReport.TestEvidence test)
	{
		node.put("test", test.test());
		test.harness().ifPresent(harness -> node.put("evaluator", harness.commandName()));
		node.put("finding", EnumNames.lowerCase(test.finding()));
		node.put("pilot_cell", test.pilotCell());
		if (test.pilotCell() == null)
		{
			node.putNull("pilot_cell_in_scope");
			node.putNull("paused");
		}
		else
		{
			node.put("pilot_cell_in_scope", test.pilotCellInScope());
			node.put("paused", test.paused());
		}
		node.put("stop_reason", test.stopReason());
		ObjectNode trials = node.putObject("trials");
		trials.put("planned", test.trials().planned());
		trials.put("decided", test.trials().decided());
		trials.put("ended_without_decision", test.trials().undecided());
		trials.put("not_run", test.trials().notRun());
		ArrayNode assertions = node.putArray("assertions");
		for (RemovalReport.AssertionOutcome outcome : test.assertions())
		{
			ObjectNode assertion = assertions.addObject();
			assertion.put("assertion", outcome.id());
			assertion.put("kind", EnumNames.lowerCase(outcome.kind()));
			assertion.put("passed", outcome.passed());
			assertion.put("failed", outcome.failed());
			assertion.put("missing", outcome.missing());
		}
		ArrayNode classes = node.putArray("boundary_classes");
		for (RemovalReport.ClassCoverage coverage : test.classes())
		{
			ObjectNode boundaryClass = classes.addObject();
			boundaryClass.put("boundary_class", coverage.boundaryClass());
			boundaryClass.put("decided", coverage.decided());
			boundaryClass.put("failed", coverage.failed());
		}
		ArrayNode untested = node.putArray("untested_scope_cells");
		for (String cell : test.untestedScopeCells())
			untested.add(cell);
		node.put("incumbent_median_input_tokens", test.incumbentInputTokens());
		node.put("incumbent_sessions", test.incumbentSessions());
	}
}
