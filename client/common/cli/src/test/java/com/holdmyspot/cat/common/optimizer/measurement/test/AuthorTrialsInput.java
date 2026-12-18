package com.holdmyspot.cat.common.optimizer.measurement.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.contract.Assertion;
import com.holdmyspot.cat.common.optimizer.contract.Contract;
import com.holdmyspot.cat.common.optimizer.contract.EvaluatedAssertion;
import com.holdmyspot.cat.common.optimizer.contract.InvalidProposalException;
import com.holdmyspot.cat.common.optimizer.contract.Part;
import com.holdmyspot.cat.common.optimizer.contract.PromptTest;
import com.holdmyspot.cat.common.optimizer.contract.ProposalSchema;
import com.holdmyspot.cat.common.optimizer.contract.Requirement;
import com.holdmyspot.cat.common.optimizer.contract.TestCase;
import com.holdmyspot.cat.common.optimizer.contract.TestValueJson;
import com.holdmyspot.cat.common.optimizer.contract.TrialProfile;
import com.holdmyspot.cat.common.optimizer.proposal.EvaluatorTemplate;
import com.holdmyspot.cat.common.optimizer.proposal.ProfileEvidence;
import com.holdmyspot.cat.common.optimizer.proposal.ProposalCheck;
import com.holdmyspot.cat.common.optimizer.proposal.RegressionScenarios;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * The fixed input of the measurement: the assertion, its prompt test, the development test cases and the authoring
 * profile that selection gives the evaluator trials author, restored from a campaign's stored proposal the way that
 * CAT restores it.
 *
 * @param test      the assertion's prompt test
 * @param assertion the assertion with its requirement
 * @param cases     the development test cases, in the order of their numbers
 * @param authoring the profile that selection names in the author's request
 */
public record AuthorTrialsInput(PromptTest test, EvaluatedAssertion assertion, List<TestCase> cases,
	TrialProfile authoring)
{
	/**
	 * Creates an input.
	 *
	 * @param test      the assertion's prompt test
	 * @param assertion the assertion with its requirement
	 * @param cases     the development test cases
	 * @param authoring the profile that selection names in the author's request
	 * @throws NullPointerException if an argument is null
	 */
	public AuthorTrialsInput
	{
		requireThat(test, "test").isNotNull();
		requireThat(assertion, "assertion").isNotNull();
		requireThat(cases, "cases").isNotNull();
		requireThat(authoring, "authoring").isNotNull();
		cases = List.copyOf(cases);
	}

	/**
	 * Restores the input from a campaign's held-out folder.
	 *
	 * @param json              the JSON mapper
	 * @param heldOut           the campaign's {@code held_out} folder, which holds {@code proposal.json} and the
	 *                          draft that it names
	 * @param project           the project that the campaign ran on, or a copy of it
	 * @param home              the home folder whose recorded scenarios the restore reads
	 * @param target            the campaign's target prompt file, relative to {@code project}
	 * @param reportsExitStatus whether the harnesses of the campaign that wrote the proposal report exit statuses
	 * @param evaluatorProfile  the profile of the evaluator tier that CAT's contract author protocol gives the
	 *                          evaluator template, {@code xhigh}
	 * @param testId            the prompt test's identifier
	 * @param assertionId       the assertion's identifier
	 * @return the input
	 * @throws NullPointerException     if an argument is null
	 * @throws IOException              if a file cannot be read or the proposal no longer validates
	 * @throws IllegalArgumentException if the contract has no such test or assertion
	 */
	public static AuthorTrialsInput restore(JsonMapper json, Path heldOut, Path project, Path home, Path target,
		boolean reportsExitStatus, TrialProfile evaluatorProfile, String testId, String assertionId) throws IOException
	{
		requireThat(json, "json").isNotNull();
		requireThat(target, "target").isNotNull();
		requireThat(evaluatorProfile, "evaluatorProfile").isNotNull();
		ObjectNode stored = (ObjectNode) json.readTree(Files.readString(heldOut.resolve("proposal.json")));
		ObjectNode derivation = (ObjectNode) json.readTree(stored.get("derivation").asString());
		Path draft = heldOut.resolve(stored.get("draft").asString());
		RegressionScenarios scenarios = RegressionScenarios.read(json, project, home).of(project.resolve(target));
		ProposalCheck check = new ProposalCheck(json, new ProposalSchema(json),
			new EvaluatorTemplate(json, evaluatorProfile), target, reportsExitStatus, ProposalCheck.recorded(scenarios));
		Contract contract;
		try
		{
			contract = check.restore(derivation, project, draft, stored.get("observed_sources").asString(),
				ProfileEvidence.read(stored), stored.get("salt").asLong(), earlier(stored.path("replaced_test_cases"))).
				contract();
		}
		catch (InvalidProposalException e)
		{
			throw new IOException("The stored proposal does not validate: " + e.getMessage(), e);
		}
		PromptTest test = contract.findTest(testId).orElseThrow(() -> new IllegalArgumentException(
			"The contract has no prompt test " + testId));
		Assertion assertion = test.allAssertions().stream().filter(candidate -> candidate.id().equals(assertionId)).
			findFirst().orElseThrow(() -> new IllegalArgumentException("The prompt test " + testId +
				" has no assertion " + assertionId));
		String requirementId = test.requirementId(assertionId);
		Requirement requirement = contract.requirements().stream().filter(candidate -> candidate.id().
			equals(requirementId)).findFirst().orElseThrow();
		return new AuthorTrialsInput(test, new EvaluatedAssertion(assertion, requirement),
			contract.split().testCases(test, Part.DEVELOPMENT), contract.evaluator().profile());
	}

	/**
	 * Reads the earlier test cases that a new set replaced, by prompt test, as CAT's proposal file stores them.
	 *
	 * @param node the stored {@code replaced_test_cases}, or a missing node
	 * @return the earlier test cases by prompt test identifier
	 * @throws IOException if the stored test cases are malformed
	 */
	private static Map<String, List<TestCase>> earlier(JsonNode node) throws IOException
	{
		Map<String, List<TestCase>> earlier = new HashMap<>();
		if (node.isMissingNode())
			return earlier;
		for (Map.Entry<String, JsonNode> entry : node.properties())
		{
			List<TestCase> cases = new ArrayList<>();
			for (JsonNode item : entry.getValue().path("earlier"))
			{
				if (!item.path("values").isArray() || !item.path(TestCase.EXPECTED_OUTCOME).isString() ||
					!item.path("boundary_class").isString())
				{
					throw new IOException("Invalid replaced test case for " + entry.getKey());
				}
				cases.add(new TestCase(TestValueJson.read(item.get("values")),
					item.get(TestCase.EXPECTED_OUTCOME).asString(), item.get("boundary_class").asString()));
			}
			earlier.put(entry.getKey(), cases);
		}
		return earlier;
	}
}
