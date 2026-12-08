package com.holdmyspot.cat.common.optimizer.execution;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.contract.DrawnTestCase;
import com.holdmyspot.cat.common.optimizer.contract.EvidenceScope;
import com.holdmyspot.cat.common.optimizer.contract.AssertionEvaluatorProfile;
import com.holdmyspot.cat.common.optimizer.contract.EvaluatedAssertion;
import com.holdmyspot.cat.common.optimizer.contract.RecordedTrial;
import com.holdmyspot.cat.common.optimizer.evidence.ActivityFile;
import com.holdmyspot.cat.common.optimizer.evidence.EvidenceSection;
import com.holdmyspot.cat.common.optimizer.port.SessionRequest;
import com.holdmyspot.cat.common.optimizer.port.SessionResult;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import tools.jackson.databind.json.JsonMapper;

/**
 * Prepares a frozen evaluator request for one rendered assertion example.
 */
public final class AssertionExampleEvidence
{
	private final JsonMapper json;
	private final EvaluatorProtocol evaluator;

	/**
	 * Creates the request builder.
	 *
	 * @param json the operation-owned mapper
	 * @param evaluator the protocol for the frozen evaluator
	 * @throws NullPointerException if any argument is null
	 */
	public AssertionExampleEvidence(JsonMapper json, EvaluatorProtocol evaluator)
	{
		requireThat(json, "json").isNotNull();
		requireThat(evaluator, "evaluator").isNotNull();
		this.json = json;
		this.evaluator = evaluator;
	}

	/**
	 * Builds the request that evaluates an example using its assertion's evidence scope. An actions request uses the
	 * example's normalized activity in the transcript slot. A response request uses the replies and the supplied case.
	 * The caller keeps the rendered example and scratch directory available until the evaluator finishes with the
	 * request.
	 *
	 * @param profile the frozen evaluator profile
	 * @param testCase the drawn test case whose values filled the example
	 * @param example the rendered example
	 * @param assertion the only assertion the evaluator decides
	 * @param scratch an existing directory owned by the caller
	 * @return the evaluator request
	 * @throws NullPointerException if any argument is null
	 * @throws IOException if actions evidence cannot be read or written
	 */
	public SessionRequest request(AssertionEvaluatorProfile profile, DrawnTestCase testCase, RecordedTrial example,
		EvaluatedAssertion assertion, Path scratch) throws IOException
	{
		requireThat(profile, "profile").isNotNull();
		requireThat(testCase, "testCase").isNotNull();
		requireThat(example, "example").isNotNull();
		requireThat(assertion, "assertion").isNotNull();
		requireThat(scratch, "scratch").isNotNull();

		Path activity = scratch.resolve(ActivityFile.EXAMPLE_NAME);
		String section = "";
		if (assertion.scope() == EvidenceScope.ACTIONS)
		{
			activity = Files.createTempDirectory(scratch, "example-activity-").resolve(ActivityFile.EXAMPLE_NAME);
			section = actionsSection(example, activity);
			ActivityFile.write(json, activity, example.activity());
		}
		SessionResult.Completed evidence = new SessionResult.Completed(activity, example.replies(), example.effects(),
			example.initialProject(), null, null, null, List.of(), "none", List.of());
		return evaluator.request(profile, testCase, evidence, List.of(assertion), List.of(), section);
	}

	/**
	 * Adds the example's evidence description after the paths that the evaluator protocol remaps.
	 *
	 * @param example the rendered example
	 * @param activity the example's materialized activity path
	 * @return the rendered evidence section
	 * @throws IOException if the project's file changes cannot be read
	 */
	private static String actionsSection(RecordedTrial example, Path activity) throws IOException
	{
		Path effects = example.effects();
		String section = EvidenceSection.render(example.activity(), activity, effects, example.initialProject());
		String body = EvidenceSection.withoutPaths(section, activity, effects);
		return section.substring(0, section.length() - body.length()) + """
			This record is an authored assertion example. Decide its one listed assertion.
			The transcript path provides the example's normalized activity, including tool output.

			""" + body;
	}
}
