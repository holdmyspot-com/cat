package com.holdmyspot.cat.common.optimizer.proposal.test;

import com.holdmyspot.cat.common.optimizer.campaign.Harness;
import com.holdmyspot.cat.common.optimizer.campaign.Verdict;
import com.holdmyspot.cat.common.optimizer.contract.Assertion;
import com.holdmyspot.cat.common.optimizer.contract.AssertionEvaluatorTierResolution;
import com.holdmyspot.cat.common.optimizer.contract.AssertionKind;
import com.holdmyspot.cat.common.optimizer.contract.Contract;
import com.holdmyspot.cat.common.optimizer.contract.MappedAssertion;
import com.holdmyspot.cat.common.optimizer.contract.OnToolFailure;
import com.holdmyspot.cat.common.optimizer.contract.PromptTest;
import com.holdmyspot.cat.common.optimizer.contract.TestCase;
import com.holdmyspot.cat.common.optimizer.contract.TestValue;
import com.holdmyspot.cat.common.optimizer.contract.test.ContractFixtures;
import com.holdmyspot.cat.common.optimizer.execution.WordingSensitivityCheckResult;
import com.holdmyspot.cat.common.optimizer.execution.AssertionRewrite;
import com.holdmyspot.cat.common.optimizer.execution.AssertionRewrite.MeasurableCondition;
import com.holdmyspot.cat.common.optimizer.execution.AssertionRewrite.Settlement;
import com.holdmyspot.cat.common.optimizer.execution.EvaluatorSelectionResult.CacheUse;
import com.holdmyspot.cat.common.optimizer.execution.EvaluatorSelectionResult.Change;
import com.holdmyspot.cat.common.optimizer.execution.EvaluatorSelectionResult.Rewrite;
import com.holdmyspot.cat.common.optimizer.execution.EvaluatorSelection;
import com.holdmyspot.cat.common.optimizer.execution.EvaluatorTrial;
import com.holdmyspot.cat.common.optimizer.port.AssertionEvaluatorTiers;
import com.holdmyspot.cat.common.optimizer.proposal.PilotDisagreement;
import com.holdmyspot.cat.common.optimizer.proposal.RecordedSelection;
import com.holdmyspot.cat.common.optimizer.proposal.RecordedValidation;
import com.holdmyspot.cat.common.optimizer.proposal.SelectionPlan;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Builds the contracts and recorded selections that the evaluator selection tests share.
 */
public final class SelectionFixtures
{
	/**
	 * The test whose assertions the fixtures select for.
	 */
	public static final String TEST_ID = "formatting";
	/**
	 * The assertion that the selection fixtures certify.
	 */
	public static final String ASSERTION_ID = "uses_requested_tone";
	/**
	 * The text of {@link #ASSERTION_ID}.
	 */
	public static final String ORIGINAL_TEXT = "The summary uses the requested tone.";
	/**
	 * The tuned text of the certified evaluator.
	 */
	public static final String TUNED_TEXT = "The summary names the requested tone in its first sentence.";
	/**
	 * The evaluator that the medium tier resolves to.
	 */
	public static final AssertionEvaluatorTierResolution MEDIUM =
		new AssertionEvaluatorTierResolution("assertion-evaluator-medium", "model-medium", "medium");
	/**
	 * The evaluator that the xhigh tier resolves to.
	 */
	public static final AssertionEvaluatorTierResolution XHIGH =
		new AssertionEvaluatorTierResolution(AssertionEvaluatorTiers.XHIGH_AGENT, "model-xhigh", "xhigh");

	/**
	 * Prevents instantiation.
	 */
	private SelectionFixtures()
	{
	}

	/**
	 * Returns the contract in which the {@code formatting} test has a second assertion.
	 *
	 * @param secondText the text of the second assertion
	 * @return the contract
	 */
	public static Contract contractWithSecondAssertion(String secondText)
	{
		Contract contract = ContractFixtures.contract();
		PromptTest test = contract.findTest(TEST_ID).orElseThrow();
		List<MappedAssertion> assertions = new ArrayList<>(test.assertions());
		assertions.add(ContractFixtures.evaluated("states_the_tone", AssertionKind.EFFECT, secondText, "r1"));
		return ContractFixtures.withAssertions(contract, Map.of(TEST_ID, assertions));
	}

	/**
	 * Returns a contract whose first assertion of the {@code formatting} test says something else.
	 *
	 * @param contract the contract
	 * @param text     the new text
	 * @return the contract
	 */
	public static Contract withFirstAssertionText(Contract contract, String text)
	{
		PromptTest test = contract.findTest(TEST_ID).orElseThrow();
		List<MappedAssertion> assertions = new ArrayList<>(test.assertions());
		MappedAssertion first = assertions.getFirst();
		assertions.set(0, ContractFixtures.evaluated(first.assertion().id(), first.assertion().kind(), text,
			first.requirementId()));
		return ContractFixtures.withAssertions(contract, Map.of(TEST_ID, assertions));
	}

	/**
	 * Returns a contract in which the {@code formatting} test's assertion that has the given identifier is decided by a
	 * built-in tool that leaves a tool failure to the evaluator.
	 *
	 * @param contract    the contract
	 * @param assertionId the identifier of the assertion to change
	 * @param tool        the tool that decides the assertion
	 * @param reason      why a pattern cannot decide the assertion alone
	 * @return the contract
	 */
	public static Contract withToolAndReason(Contract contract, String assertionId, String tool, String reason)
	{
		PromptTest test = contract.findTest(TEST_ID).orElseThrow();
		List<MappedAssertion> assertions = new ArrayList<>();
		for (MappedAssertion mapped : test.assertions())
		{
			Assertion assertion = mapped.assertion();
			if (assertion.id().equals(assertionId))
			{
				assertion = new Assertion(assertion.id(), assertion.kind(), tool, OnToolFailure.EVALUATOR,
					assertion.statement(), reason);
			}
			assertions.add(new MappedAssertion(assertion, mapped.requirementId()));
		}
		return ContractFixtures.withAssertions(contract, Map.of(TEST_ID, assertions));
	}

	/**
	 * Returns a contract in which the {@code formatting} test's assertion that has the given identifier is decided by a
	 * built-in tool, with the given meaning of a tool failure and no evaluator reason.
	 *
	 * @param contract      the contract
	 * @param assertionId   the identifier of the assertion to change
	 * @param tool          the tool that decides the assertion
	 * @param onToolFailure what a failure of the tool means
	 * @return the contract
	 */
	public static Contract withToolFailure(Contract contract, String assertionId, String tool,
		OnToolFailure onToolFailure)
	{
		PromptTest test = contract.findTest(TEST_ID).orElseThrow();
		List<MappedAssertion> assertions = new ArrayList<>();
		for (MappedAssertion mapped : test.assertions())
		{
			Assertion assertion = mapped.assertion();
			if (assertion.id().equals(assertionId))
				assertion = new Assertion(assertion.id(), assertion.kind(), tool, onToolFailure, assertion.statement());
			assertions.add(new MappedAssertion(assertion, mapped.requirementId()));
		}
		return ContractFixtures.withAssertions(contract, Map.of(TEST_ID, assertions));
	}

	/**
	 * Returns a contract whose {@code formatting} test has test cases with another boundary class and other values, and
	 * the same expected outcomes, so that each stays in its part of the split.
	 *
	 * @param contract the contract
	 * @return the contract
	 */
	public static Contract withChangedTestCases(Contract contract)
	{
		List<PromptTest> tests = new ArrayList<>();
		for (PromptTest test : contract.tests())
		{
			List<TestCase> cases = test.testCases();
			if (test.id().equals(TEST_ID))
			{
				cases = new ArrayList<>();
				for (TestCase testCase : test.testCases())
				{
					Map<String, TestValue> values = new LinkedHashMap<>();
					for (Map.Entry<String, TestValue> value : testCase.values().entrySet())
						values.put(value.getKey(), new TestValue.Text("another " + value.getKey()));
					cases.add(new TestCase(values, testCase.expectedOutcome(), "another_class"));
				}
			}
			tests.add(new PromptTest(test.id(), test.riskRank(), test.requirementIds(), test.absentTriggers(),
				test.applicability(), test.turns(), test.timeLimit(), test.expectedBehaviour(),
				test.uncoveredInteractions(), test.variables(), test.committedTestCases(), cases, test.assertions(),
				test.regressionScenarios(), test.workspaceFiles(), test.draft()));
		}
		return new Contract(contract.requirements(), tests, contract.profiles(), contract.evaluator(),
			contract.limitations(), contract.minimumPassRate(), contract.salt(), contract.dependents(),
			contract.referencedFiles());
	}

	/**
	 * Returns the identity of an assertion in a contract.
	 *
	 * @param contract    the contract
	 * @param assertionId the assertion's identifier
	 * @return the identity
	 */
	public static String identity(Contract contract, String assertionId)
	{
		PromptTest test = contract.findTest(TEST_ID).orElseThrow();
		Assertion assertion = test.allAssertions().stream().filter(candidate -> candidate.id().equals(assertionId)).
			findFirst().orElseThrow();
		return SelectionPlan.identity(contract, test, assertion);
	}

	/**
	 * Returns a selection that certified the medium tier, with a rewrite, a measurable condition, a changed expected
	 * verdict, a faulty trial, a reused cache entry and a pilot disagreement.
	 *
	 * @param contract    the contract that holds the assertion
	 * @param assertionId the assertion's identifier
	 * @param firstRound  the first-round disagreement count of the cache entry
	 * @return the selection
	 */
	public static RecordedSelection certified(Contract contract, String assertionId, int firstRound)
	{
		return new RecordedSelection(Harness.CLAUDE, TEST_ID, assertionId, identity(contract, assertionId),
			ORIGINAL_TEXT, MEDIUM, null, TUNED_TEXT,
			List.of(new Rewrite("low", ORIGINAL_TEXT, TUNED_TEXT,
				List.of(new MeasurableCondition("requested", "the first sentence names the tone")))),
			List.of(new Change("low", new Settlement("t3", AssertionRewrite.Kind.CHANGE_EXPECTED_VERDICT,
					"the summary never states a tone")),
				new Change("low", new Settlement("t7", AssertionRewrite.Kind.FAULTY,
					"the requirement does not decide a summary of two tones"))),
			List.of(new CacheUse(MEDIUM, true, firstRound, WordingSensitivityCheckResult.PASSED)),
			List.of(new PilotDisagreement("p2", Verdict.PASS, Verdict.FAIL)), validation());
	}

	/**
	 * Returns a validation of two attempts: the first has a mismatch that was upheld and a mismatch that was faulty,
	 * with its replacement, and the second passed. The weaker cross-check ran.
	 *
	 * @return the validation
	 */
	public static RecordedValidation validation()
	{
		return new RecordedValidation(59, true, List.of(
			new RecordedValidation.Attempt(MEDIUM, WordingSensitivityCheckResult.PASSED, 58, List.of(
				new RecordedValidation.Mismatch("c1-t105", "short_input", EvaluatorTrial.Kind.CLEAR_PASS, Verdict.PASS,
					Verdict.FAIL, List.of(Verdict.PASS, Verdict.PASS), false, null),
				new RecordedValidation.Mismatch("c1-t112", "long_input", EvaluatorTrial.Kind.NEAR_BOUNDARY, Verdict.FAIL,
					Verdict.PASS, List.of(Verdict.PASS, Verdict.PASS), true, "c1-t10001")), null),
			new RecordedValidation.Attempt(MEDIUM, WordingSensitivityCheckResult.PASSED, 59, List.of(), null)));
	}

	/**
	 * Returns a validation whose only attempt ended at the cap on faulty evaluator-trials: 10 trials were faulty and
	 * replaced, and the 11th faulty evaluator-trial was not replaced.
	 *
	 * @return the validation
	 */
	public static RecordedValidation cappedValidation()
	{
		List<RecordedValidation.Mismatch> mismatches = new ArrayList<>();
		for (int i = 0; i < 11; ++i)
		{
			String replacementId = null;
			boolean faulty = i < 10;
			if (faulty)
				replacementId = "c1-t" + (10_000 + i);
			mismatches.add(new RecordedValidation.Mismatch("c1-t" + (100 + i), "short_input", EvaluatorTrial.Kind.CLEAR_PASS,
				Verdict.PASS, Verdict.FAIL, List.of(Verdict.FAIL, Verdict.FAIL), faulty, replacementId));
		}
		return new RecordedValidation(0, false, List.of(
			new RecordedValidation.Attempt(MEDIUM, WordingSensitivityCheckResult.PASSED, 49, mismatches,
				EvaluatorSelection.TOO_MANY_FAULTY_TRIALS)));
	}

	/**
	 * Returns a selection that fell back to the xhigh tier.
	 *
	 * @param contract    the contract that holds the assertion
	 * @param assertionId the assertion's identifier
	 * @param reason      why the xhigh tier decides
	 * @param harness     the harness
	 * @return the selection
	 */
	public static RecordedSelection fellBack(Contract contract, String assertionId, String reason, Harness harness)
	{
		return new RecordedSelection(harness, TEST_ID, assertionId, identity(contract, assertionId),
			ORIGINAL_TEXT, XHIGH, reason, ORIGINAL_TEXT, List.of(), List.of(), List.of(), List.of());
	}

	/**
	 * Returns a selection of a harness that defines no assertion evaluator agent cheaper than the xhigh tier, so that
	 * the selection tried no tier.
	 *
	 * @param contract    the contract that holds the assertion
	 * @param assertionId the assertion's identifier
	 * @param harness     the harness
	 * @return the selection
	 */
	public static RecordedSelection noTierTried(Contract contract, String assertionId, Harness harness)
	{
		return new RecordedSelection(harness, TEST_ID, assertionId, identity(contract, assertionId), ORIGINAL_TEXT,
			XHIGH, EvaluatorSelection.NO_CHEAPER_TIER_PASSED, ORIGINAL_TEXT, List.of(), List.of(), List.of(), List.of(),
			RecordedValidation.NONE, true);
	}

	/**
	 * Returns a selection that fell back to the xhigh tier because a validation attempt ended at the cap on faulty
	 * evaluator-trials.
	 *
	 * @param contract    the contract that holds the assertion
	 * @param assertionId the assertion's identifier
	 * @return the selection
	 */
	public static RecordedSelection capped(Contract contract, String assertionId)
	{
		return new RecordedSelection(Harness.CLAUDE, TEST_ID, assertionId, identity(contract, assertionId),
			ORIGINAL_TEXT, XHIGH, EvaluatorSelection.TOO_MANY_FAULTY_TRIALS, ORIGINAL_TEXT, List.of(), List.of(), List.of(),
			List.of(), cappedValidation());
	}
}
