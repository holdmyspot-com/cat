package com.holdmyspot.cat.common.optimizer.lint.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.optimizer.contract.AssertionKind;
import com.holdmyspot.cat.common.optimizer.contract.BuiltInTool;
import com.holdmyspot.cat.common.optimizer.contract.Contract;
import com.holdmyspot.cat.common.optimizer.contract.DrawnTestCase;
import com.holdmyspot.cat.common.optimizer.contract.AssertionEvaluatorProfile;
import com.holdmyspot.cat.common.optimizer.contract.EvaluatedAssertion;
import com.holdmyspot.cat.common.optimizer.contract.MappedAssertion;
import com.holdmyspot.cat.common.optimizer.contract.Assertion;
import com.holdmyspot.cat.common.optimizer.contract.Part;
import com.holdmyspot.cat.common.optimizer.contract.PromptTest;
import com.holdmyspot.cat.common.optimizer.contract.Split;
import com.holdmyspot.cat.common.optimizer.contract.TestCase;
import com.holdmyspot.cat.common.optimizer.contract.WorkspaceFile;
import com.holdmyspot.cat.common.optimizer.contract.test.ContractFixtures;
import com.holdmyspot.cat.common.optimizer.contract.BuiltInToolResult;
import com.holdmyspot.cat.common.optimizer.execution.AssertionVerdict;
import com.holdmyspot.cat.common.optimizer.execution.CapCalibrator;
import com.holdmyspot.cat.common.optimizer.execution.EvaluatorProtocol;
import com.holdmyspot.cat.common.optimizer.execution.prompt.EvaluatorPrompt;
import com.holdmyspot.cat.common.optimizer.execution.test.FixedCalibrator;
import com.holdmyspot.cat.common.optimizer.lint.DevelopmentSession;
import com.holdmyspot.cat.common.optimizer.lint.HeldOutLayout;
import com.holdmyspot.cat.common.optimizer.lint.HeldOutSecrecy;
import com.holdmyspot.cat.common.optimizer.lint.EvaluatedChecks;
import com.holdmyspot.cat.common.optimizer.lint.LintCheck;
import com.holdmyspot.cat.common.optimizer.lint.LintChecks;
import com.holdmyspot.cat.common.optimizer.lint.LintFailure;
import com.holdmyspot.cat.common.optimizer.lint.LintOutcome;
import com.holdmyspot.cat.common.optimizer.lint.LintReport;
import com.holdmyspot.cat.common.optimizer.lint.SecrecyBreach;
import com.holdmyspot.cat.common.optimizer.lint.ToolAcceptance;
import com.holdmyspot.cat.common.optimizer.port.SessionRequest;
import com.holdmyspot.cat.common.optimizer.port.SessionResult;
import com.holdmyspot.cat.common.optimizer.statistics.CapCalibrationException;
import com.holdmyspot.cat.common.optimizer.statistics.ErrorBudget;
import com.holdmyspot.cat.common.optimizer.statistics.SignificanceLevel;

import org.testng.annotations.Test;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Tests {@link LintChecks}.
 */
public final class LintChecksTest
{
	private static final String TEST_IDS = "formatting, plain_list, safety";
	private static final FixedCalibrator CALIBRATOR = new FixedCalibrator(FixedCalibrator.STANDARD_CAP);

	/**
	 * Creates the test fixture.
	 */
	public LintChecksTest()
	{
	}

	/**
	 * Verifies that a contract that meets every check has no failure, and that the evaluated checks run for every test.
	 *
	 * @throws IOException if a directory cannot be created
	 */
	@Test
	public void passesEveryCheck() throws IOException
	{
		// Requirement: R-I92
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Evaluated evaluated = new Evaluated();
			Fixture checks = checks(scope, new EvaluatorPrompt(JsonMapper.builder().build(), directory(scope)), CALIBRATOR);

			LintReport report = run(checks, contract(), Set.of(), evaluated);

			requireThat(report.failures(), "failures").isEmpty();
			requireThat(String.join(", ", evaluated.tests), "evaluated").isEqualTo(TEST_IDS);
		}
	}

	/**
	 * Verifies that a workspace that does not stage fails one test, gives it no evaluated check, and leaves another test
	 * evaluated in the same pass.
	 *
	 * @throws IOException if a directory cannot be created
	 */
	@Test
	public void failsStagingWithoutEvaluatingTheTest() throws IOException
	{
		// Requirement: R-I92
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Contract contract = ContractFixtures.withWorkspaceFiles(contract(), "formatting",
				List.of(new WorkspaceFile("notes/" + "a".repeat(300) + ".md", "a name that is too long")));
			Evaluated evaluated = new Evaluated();
			Fixture checks = checks(scope, new EvaluatorPrompt(JsonMapper.builder().build(), directory(scope)), CALIBRATOR);

			LintReport report = run(checks, contract, Set.of(), evaluated);

			requireThat(report.failedTests(), "failedTests").isEqualTo(Set.of("formatting"));
			LintFailure failure = report.failures("formatting").getFirst();
			requireThat(failure.check(), "check").isEqualTo(LintCheck.STAGING);
			requireThat(failure.evidence(), "evidence").contains("Test case 1").contains("does not stage");
			requireThat(String.join(", ", evaluated.tests), "evaluated").isEqualTo("plain_list, safety");
		}
	}

	/**
	 * Verifies that a workspace that stages passes the check.
	 *
	 * @throws IOException if a directory cannot be created
	 */
	@Test
	public void stagesEveryTestCaseOfAWorkspace() throws IOException
	{
		// Requirement: R-I92
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Contract contract = ContractFixtures.withWorkspaceFiles(contract(), "formatting",
				List.of(new WorkspaceFile("notes/a.md", "Alpha"), new WorkspaceFile("notes/b.md", "Beta")));
			Fixture checks = checks(scope, new EvaluatorPrompt(JsonMapper.builder().build(), directory(scope)), CALIBRATOR);

			LintReport report = run(checks, contract, Set.of(), new Evaluated());

			requireThat(report.failures(), "failures").isEmpty();
		}
	}

	/**
	 * Verifies that an evaluator prompt that does not render fails the test's assertion preparation, and that the test
	 * gets no evaluated check.
	 *
	 * @throws IOException if a directory cannot be created
	 */
	@Test
	public void failsAEvaluatorPromptThatDoesNotRender() throws IOException
	{
		// Requirement: R-I92
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			RenderingEvaluator broken = new RenderingEvaluator(directory(scope), testCase ->
			{
				if (testCase.testId().equals("safety"))
					throw new IllegalArgumentException("The rubric has no placeholder for the verdicts.");
			});
			Evaluated evaluated = new Evaluated();

			LintReport report = run(checks(scope, broken, CALIBRATOR), contract(), Set.of(), evaluated);

			requireThat(report.failedTests(), "failedTests").isEqualTo(Set.of("safety"));
			LintFailure failure = report.failures("safety").getFirst();
			requireThat(failure.check(), "check").isEqualTo(LintCheck.ASSERTION_PREPARATION);
			requireThat(failure.evidence(), "evidence").contains("evaluator prompt").contains("Test case 1").
				contains("no placeholder for the verdicts");
			requireThat(String.join(", ", evaluated.tests), "evaluated").isEqualTo("formatting, plain_list");
		}
	}

	/**
	 * Verifies that a test with only built-in tools, whose arguments every test case's values fit, passes assertion
	 * preparation without an evaluator prompt.
	 *
	 * @throws IOException if a directory cannot be created
	 */
	@Test
	public void preparesBuiltInTools() throws IOException
	{
		// Requirement: R-I92
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Contract contract = ContractFixtures.withAssertions(contract(), Map.of("plain_list",
				List.of(new MappedAssertion(new Assertion("list_file_exists", AssertionKind.EFFECT,
					"file-exists lists/{{kind}}.txt", "The list is saved."), "r1"))));
			List<String> rendered = new ArrayList<>();
			RenderingEvaluator recording = new RenderingEvaluator(directory(scope),
				testCase -> rendered.add(testCase.testId()));

			LintReport report = run(checks(scope, recording, CALIBRATOR), contract, Set.of(), new Evaluated());

			requireThat(report.failures(), "failures").isEmpty();
			requireThat(rendered.contains("plain_list"), "renderedForToolOnlyTest").isFalse();
			requireThat(rendered.contains("formatting"), "renderedForEvaluatedTest").isTrue();
		}
	}

	/**
	 * Verifies that a built-in tool that rejects a test case's values fails assertion preparation of that test, which
	 * then gets no evaluated check while the other tests are still evaluated.
	 * <p>
	 * A prompt test's constructor already refuses a tool that rejects any of its test cases, so the rejection is
	 * injected through the tool acceptance that the checks use.
	 *
	 * @throws IOException if a directory cannot be created
	 */
	@Test
	public void failsAToolThatRejectsATestCase() throws IOException
	{
		// Requirement: R-I92
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Contract contract = ContractFixtures.withAssertions(contract(), Map.of("plain_list",
				List.of(new MappedAssertion(new Assertion("list_file_exists", AssertionKind.EFFECT,
					"file-exists lists/{{kind}}.txt", "The list is saved."), "r1"))));
			List<String> accepted = new ArrayList<>();
			ToolAcceptance rejecting = (tool, textByName) ->
			{
				accepted.add(tool.name());
				if (textByName.get("kind").equals("fruits"))
					throw new IllegalArgumentException("The path 'lists/fruits.txt' is not allowed.");
			};
			Evaluated evaluated = new Evaluated();
			Fixture checks = checks(scope, new EvaluatorPrompt(JsonMapper.builder().build(), directory(scope)), CALIBRATOR,
				rejecting);

			LintReport report = run(checks, contract, Set.of(), evaluated);

			requireThat(report.failedTests(), "failedTests").isEqualTo(Set.of("plain_list"));
			LintFailure failure = report.failures("plain_list").getFirst();
			requireThat(failure.check(), "check").isEqualTo(LintCheck.ASSERTION_PREPARATION);
			requireThat(failure.evidence(), "evidence").contains("list_file_exists").contains("Test case").
				contains("lists/fruits.txt");
			requireThat(accepted.isEmpty(), "toolsChecked").isFalse();
			requireThat(String.join(", ", evaluated.tests), "evaluated").isEqualTo("formatting, safety");
		}
	}

	/**
	 * Verifies that sufficiency evidence of a test without boundary classes names no class.
	 *
	 * @throws IOException if a directory cannot be created
	 */
	@Test
	public void failsATestWithoutClassesAndOutcomes() throws IOException
	{
		// Requirement: R-I92
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Contract base = contract();
			String outcome = outcomeIn(base, Part.HELD_OUT, "single");
			Contract contract = withTestCases(base, "plain_list", List.of(
				ContractFixtures.testCase(outcome, Map.of("kind", "colors")),
				ContractFixtures.testCase(outcome, Map.of("kind", "fruits"))));
			Fixture checks = checks(scope, new EvaluatorPrompt(JsonMapper.builder().build(), directory(scope)), CALIBRATOR);

			LintReport report = run(checks, contract, Set.of(), new Evaluated());

			requireThat(report.failedTests(), "failedTests").isEqualTo(Set.of("plain_list"));
			LintFailure failure = report.failures("plain_list").getFirst();
			requireThat(failure.check(), "check").isEqualTo(LintCheck.SUFFICIENCY);
			requireThat(failure.evidence(), "evidence").startsWith("The test has too few distinct expected outcomes").
				doesNotContain("class").doesNotContain("held-out").doesNotContain("development").
				doesNotContain("part");
		}
	}

	/**
	 * Verifies that a test whose held-out part has one distinct outcome fails the sufficiency check, naming no class and
	 * no part, so that the failure does not tell which classes the held-out part holds.
	 *
	 * @throws IOException if a directory cannot be created
	 */
	@Test
	public void failsAHeldOutPartWithOneOutcome() throws IOException
	{
		// Requirement: R-I92
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Contract base = contract();
			String outcome = outcomeIn(base, Part.HELD_OUT, "single");
			Contract contract = withTestCases(base, "plain_list", List.of(
				ContractFixtures.testCase(outcome, "boundary_one", Map.of("kind", "colors")),
				ContractFixtures.testCase(outcome, "boundary_one", Map.of("kind", "fruits"))));
			Evaluated evaluated = new Evaluated();
			Fixture checks = checks(scope, new EvaluatorPrompt(JsonMapper.builder().build(), directory(scope)), CALIBRATOR);

			LintReport report = run(checks, contract, Set.of(), evaluated);

			requireThat(report.failedTests(), "failedTests").isEqualTo(Set.of("plain_list"));
			LintFailure failure = report.failures("plain_list").getFirst();
			requireThat(failure.check(), "check").isEqualTo(LintCheck.SUFFICIENCY);
			requireThat(failure.evidence(), "evidence").startsWith("The test has too few distinct expected outcomes").
				doesNotContain("boundary_one").doesNotContain("class").doesNotContain("held-out").
				doesNotContain("development").doesNotContain("part");
			requireThat(String.join(", ", evaluated.tests), "evaluated").isEqualTo("formatting, safety");
		}
	}

	/**
	 * Verifies that a boundary class without a test case in the held-out part fails, naming that class only.
	 *
	 * @throws IOException if a directory cannot be created
	 */
	@Test
	public void failsAClassWithoutAHeldOutCase() throws IOException
	{
		// Requirement: R-I92
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Contract base = contract();
			String lonely = outcomeIn(base, Part.DEVELOPMENT, "lonely");
			Contract contract = withTestCases(base, "plain_list", List.of(
				ContractFixtures.testCase("first a", "boundary_a", Map.of("kind", "colors")),
				ContractFixtures.testCase("second a", "boundary_a", Map.of("kind", "fruits")),
				ContractFixtures.testCase("first c", "boundary_c", Map.of("kind", "animals")),
				ContractFixtures.testCase("second c", "boundary_c", Map.of("kind", "tools")),
				ContractFixtures.testCase(lonely, "boundary_b", Map.of("kind", "trees"))));
			Fixture checks = checks(scope, new EvaluatorPrompt(JsonMapper.builder().build(), directory(scope)), CALIBRATOR);

			LintReport report = run(checks, contract, Set.of(), new Evaluated());

			requireThat(report.failures(), "failures").size().isEqualTo(1);
			LintFailure failure = report.failures().getFirst();
			requireThat(failure.testId(), "testId").isEqualTo("plain_list");
			requireThat(failure.evidence(), "evidence").contains("`boundary_b`").doesNotContain("boundary_a").
				doesNotContain("boundary_c").doesNotContain("held-out").doesNotContain("development");
		}
	}

	/**
	 * Verifies that each boundary class without a held-out test case fails on its own, and that no evidence names two
	 * classes.
	 *
	 * @throws IOException if a directory cannot be created
	 */
	@Test
	public void failsEachClassWithoutHeldOutCaseAlone() throws IOException
	{
		// Requirement: R-I92
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Contract base = contract();
			String lonelyB = outcomeIn(base, Part.DEVELOPMENT, "lonely b");
			String lonelyC = outcomeIn(base, Part.DEVELOPMENT, "lonely c");
			Contract contract = withTestCases(base, "plain_list", List.of(
				ContractFixtures.testCase("first a", "boundary_a", Map.of("kind", "colors")),
				ContractFixtures.testCase("second a", "boundary_a", Map.of("kind", "fruits")),
				ContractFixtures.testCase("first d", "boundary_d", Map.of("kind", "stones")),
				ContractFixtures.testCase("second d", "boundary_d", Map.of("kind", "rivers")),
				ContractFixtures.testCase(lonelyB, "boundary_b", Map.of("kind", "animals")),
				ContractFixtures.testCase(lonelyC, "boundary_c", Map.of("kind", "trees"))));
			Fixture checks = checks(scope, new EvaluatorPrompt(JsonMapper.builder().build(), directory(scope)), CALIBRATOR);

			LintReport report = run(checks, contract, Set.of(), new Evaluated());

			List<LintFailure> failures = report.failures("plain_list");
			List<String> named = new ArrayList<>();
			for (LintFailure failure : failures)
			{
				requireThat(failure.check(), "check").isEqualTo(LintCheck.SUFFICIENCY);
				List<String> classes = new ArrayList<>();
				for (String boundaryClass : List.of("boundary_a", "boundary_b", "boundary_c", "boundary_d"))
				{
					if (failure.evidence().contains(boundaryClass))
						classes.add(boundaryClass);
				}
				requireThat(classes, "classes").size().isLessThanOrEqualTo(1);
				requireThat(failure.evidence(), "evidence").startsWith("Boundary class `").
					doesNotContain("held-out").doesNotContain("development").doesNotContain("part");
				named.addAll(classes);
			}
			requireThat(named, "named").containsExactly(List.of("boundary_b", "boundary_c"));
		}
	}

	/**
	 * Verifies that a test without a held-out test case fails once for its outcomes, naming no class, and once for each
	 * class, naming that class only.
	 *
	 * @throws IOException if a directory cannot be created
	 */
	@Test
	public void namesOneClassPerEmptyHeldOutFailure() throws IOException
	{
		// Requirement: R-I92
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Contract base = contract();
			Contract contract = withTestCases(base, "plain_list", List.of(
				ContractFixtures.testCase(outcomeIn(base, Part.DEVELOPMENT, "lonely b"), "boundary_b",
					Map.of("kind", "animals")),
				ContractFixtures.testCase(outcomeIn(base, Part.DEVELOPMENT, "lonely c"), "boundary_c",
					Map.of("kind", "trees"))));
			Fixture checks = checks(scope, new EvaluatorPrompt(JsonMapper.builder().build(), directory(scope)), CALIBRATOR);

			LintReport report = run(checks, contract, Set.of(), new Evaluated());

			List<String> evidence = new ArrayList<>();
			for (LintFailure failure : report.failures("plain_list"))
				evidence.add(failure.evidence());
			requireThat(evidence, "evidence").size().isEqualTo(3);
			requireThat(evidence.getFirst(), "outcomes").startsWith("The test has too few distinct expected outcomes").
				doesNotContain("boundary_");
			requireThat(evidence.get(1), "firstClass").startsWith("Boundary class `boundary_b` ").
				doesNotContain("boundary_c");
			requireThat(evidence.get(2), "secondClass").startsWith("Boundary class `boundary_c` ").
				doesNotContain("boundary_b");
		}
	}

	/**
	 * Verifies that a test whose boundary classes each have two outcomes meets the sufficiency check.
	 *
	 * @throws IOException if a directory cannot be created
	 */
	@Test
	public void passesEveryBoundaryClass() throws IOException
	{
		// Requirement: R-I92
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Contract contract = withTestCases(contract(), "plain_list", List.of(
				ContractFixtures.testCase("first a", "boundary_a", Map.of("kind", "colors")),
				ContractFixtures.testCase("second a", "boundary_a", Map.of("kind", "fruits")),
				ContractFixtures.testCase("first b", "boundary_b", Map.of("kind", "animals")),
				ContractFixtures.testCase("second b", "boundary_b", Map.of("kind", "tools"))));
			Fixture checks = checks(scope, new EvaluatorPrompt(JsonMapper.builder().build(), directory(scope)), CALIBRATOR);

			LintReport report = run(checks, contract, Set.of(), new Evaluated());

			requireThat(report.failures(), "failures").isEmpty();
		}
	}

	/**
	 * Verifies that a minimum pass rate whose first-attempt cap does not calibrate pauses the whole pass once, as CAT's
	 * defect and no test's: the pause names the minimum pass rate, offers retry and stop, fails no test and evaluators
	 * nothing. The calibration is of the first attempt's level at the contract's minimum pass rate.
	 *
	 * @throws IOException if a directory cannot be created
	 */
	@Test
	public void pausesOnACapThatDoesNotCalibrate() throws IOException
	{
		// Requirement: R-I92
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			EvaluatorPrompt prompt = new EvaluatorPrompt(JsonMapper.builder().build(), directory(scope));
			List<SignificanceLevel> levels = new ArrayList<>();
			List<BigDecimal> rates = new ArrayList<>();
			Fixture failing = checks(scope, prompt, (level, minimumPassRate) ->
			{
				levels.add(level);
				rates.add(minimumPassRate);
				throw new CapCalibrationException("No cap reaches the required power.");
			});
			Evaluated evaluated = new Evaluated();

			LintOutcome outcome = failing.checks().run(contract(), Set.of(), evaluated, failing.layout());

			LintOutcome.Uncalibrated paused = (LintOutcome.Uncalibrated) outcome;
			requireThat(paused.minimumPassRate(), "minimumPassRate").isEqualTo(contract().minimumPassRate());
			requireThat(paused.choices(), "choices").isEqualTo(List.of(LintOutcome.Choice.RETRY,
				LintOutcome.Choice.STOP));
			requireThat(paused.message(), "message").contains("p_min").contains("0.95").
				contains("No cap reaches the required power.").doesNotContain("Prompt test");
			requireThat(levels, "levels").isEqualTo(List.of(ErrorBudget.promptCertificationLevel(1)));
			requireThat(rates, "rates").isEqualTo(List.of(contract().minimumPassRate()));
			requireThat(evaluated.tests, "evaluated").isEmpty();
		}
	}

	/**
	 * Verifies that a test with a matching lint record gets no evaluated check but still gets the other checks.
	 *
	 * @throws IOException if a directory cannot be created
	 */
	@Test
	public void runsNoEvaluatedCheckOnARecordMatch() throws IOException
	{
		// Requirement: R-I92
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Contract contract = ContractFixtures.withWorkspaceFiles(contract(), "safety",
				List.of(new WorkspaceFile("notes/" + "a".repeat(300) + ".md", "a name that is too long")));
			Evaluated evaluated = new Evaluated();
			Fixture checks = checks(scope, new EvaluatorPrompt(JsonMapper.builder().build(), directory(scope)), CALIBRATOR);

			LintReport report = run(checks, contract, Set.of("formatting", "plain_list", "safety"), evaluated);

			requireThat(evaluated.tests, "evaluated").isEmpty();
			requireThat(report.failedTests(), "failedTests").isEqualTo(Set.of("safety"));
			requireThat(report.failures("safety").getFirst().check(), "check").isEqualTo(LintCheck.STAGING);
		}
	}

	/**
	 * Verifies that the refusals of the evaluated checks arrive as lint failures of their test.
	 *
	 * @throws IOException if a directory cannot be created
	 */
	@Test
	public void reportsEvaluatedRefusalsAsLintFailures() throws IOException
	{
		// Requirement: R-I92
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			String refusal = "The evaluator passed safety's failing example.";
			EvaluatedChecks evaluated = test ->
			{
				if (test.id().equals("safety"))
					return List.of(refusal);
				return List.of();
			};
			Fixture checks = checks(scope, new EvaluatorPrompt(JsonMapper.builder().build(), directory(scope)), CALIBRATOR);

			LintReport report = run(checks, contract(), Set.of(), evaluated);

			requireThat(report.failures(), "failures").isEqualTo(List.of(
				new LintFailure("safety", LintCheck.EVALUATED_ASSERTIONS, refusal)));
			requireThat(report.failures().getFirst().message(), "message").isEqualTo(
				"Prompt test `safety` failed assertion examples: " + refusal);
		}
	}

	/**
	 * Verifies that a launch that does not deny a held-out directory pauses the pass with a retry and a stop choice,
	 * names the session kind and the path, and checks and evaluates nothing, even when every lint record matches.
	 *
	 * @throws IOException if a directory cannot be created
	 */
	@Test
	public void pausesOnAnUndeniedDirectory() throws IOException
	{
		// Requirement: R-I92
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Path heldOut = directory(scope);
			HeldOutLayout layout = new HeldOutLayout(Set.of(heldOut), Set.of(heldOut.resolve("values.json")));
			Evaluated evaluated = new Evaluated();
			LintChecks checks = new LintChecks(new RenderingEvaluator(directory(scope), _ ->
			{
				throw new AssertionError("An evaluator prompt rendered");
			}), CALIBRATOR, new HeldOutSecrecy(kind ->
			{
				if (kind == DevelopmentSession.TRIAL_FAILURE_CLASSIFIER)
					return Set.of();
				return Set.of(heldOut);
			}), directory(scope));

			LintOutcome outcome = checks.run(contract(), Set.of("formatting", "plain_list", "safety"), evaluated, layout);

			LintOutcome.Exposed paused = (LintOutcome.Exposed) outcome;
			requireThat(paused.breach(), "breach").isEqualTo(new SecrecyBreach(DevelopmentSession.TRIAL_FAILURE_CLASSIFIER,
				heldOut));
			requireThat(paused.choices(), "choices").isEqualTo(List.of(LintOutcome.Choice.RETRY,
				LintOutcome.Choice.STOP));
			requireThat(paused.breach().message(),
				"message").contains("trial failure classifier").contains(heldOut.toString());
			requireThat(evaluated.tests, "evaluated").isEmpty();
		}
	}

	/**
	 * Verifies that a held-out file outside the held-out directories pauses the pass, even when every launch denies
	 * the file.
	 *
	 * @throws IOException if a directory cannot be created
	 */
	@Test
	public void pausesOnAStrayHeldOutFile() throws IOException
	{
		// Requirement: R-I92
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Path heldOut = directory(scope);
			Path stray = directory(scope).resolve("lint.json");
			HeldOutLayout layout = new HeldOutLayout(Set.of(heldOut), Set.of(heldOut.resolve("values.json"), stray));
			EvaluatorPrompt prompt = new EvaluatorPrompt(JsonMapper.builder().build(), directory(scope));
			LintChecks exposed = new LintChecks(prompt, CALIBRATOR, new HeldOutSecrecy(_ -> Set.of(heldOut)),
				directory(scope));
			LintChecks denied = new LintChecks(prompt, CALIBRATOR,
				new HeldOutSecrecy(_ -> Set.of(heldOut, stray)), directory(scope));

			LintOutcome outcome = exposed.run(contract(), Set.of(), new Evaluated(), layout);

			requireThat(((LintOutcome.Exposed) outcome).breach(), "breach").
				isEqualTo(new SecrecyBreach(DevelopmentSession.DEVELOPMENT_TRIAL, stray));
			LintOutcome deniedOutcome = denied.run(contract(), Set.of(), new Evaluated(), layout);

			requireThat(((LintOutcome.Exposed) deniedOutcome).breach(), "deniedBreach").
				isEqualTo(new SecrecyBreach(DevelopmentSession.DEVELOPMENT_TRIAL, stray));
		}
	}

	/**
	 * Verifies that a launch that denies the campaign's held-out directory but not the held-out results folder breaches
	 * secrecy, naming the folder.
	 *
	 * @throws IOException if a directory cannot be created
	 */
	@Test
	public void undeniedHeldOutResultsBreachSecrecy() throws IOException
	{
		// Requirement: R-I92
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Path heldOut = directory(scope);
			Path results = directory(scope);
			HeldOutLayout layout = new HeldOutLayout(Set.of(heldOut, results), Set.of(heldOut.resolve("values.json")));
			HeldOutSecrecy secrecy = new HeldOutSecrecy(_ -> Set.of(heldOut));

			Optional<SecrecyBreach> breach = secrecy.check(layout);

			requireThat(breach, "breach").isEqualTo(Optional.of(new SecrecyBreach(DevelopmentSession.DEVELOPMENT_TRIAL,
				results)));
			requireThat(new HeldOutSecrecy(_ -> Set.of(heldOut, results)).check(layout), "denied").isEmpty();
		}
	}

	/**
	 * Runs the checks with the layout that every launch denies, and returns the failures.
	 *
	 * @param checks   the checks and the layout that they run with
	 * @param contract the contract
	 * @param matched  the tests whose lint record matches
	 * @param evaluated   runs the evaluated checks
	 * @return the report of a pass that was not paused
	 */
	private static LintReport run(Fixture checks, Contract contract, Set<String> matched, EvaluatedChecks evaluated)
	{
		LintOutcome outcome = checks.checks().run(contract, matched, evaluated, checks.layout());
		if (outcome instanceof LintOutcome.Checked checked)
			return checked.report();
		throw new AssertionError("The pass paused: " + outcome);
	}

	/**
	 * Returns the fixture contract.
	 *
	 * @return the contract
	 */
	private static Contract contract()
	{
		return ContractFixtures.contract();
	}

	/**
	 * Returns an empty directory that the scope removes.
	 *
	 * @param scope owns the directory
	 * @return the directory
	 * @throws IOException if the directory cannot be created
	 */
	private static Path directory(TemporaryDirectories scope) throws IOException
	{
		return scope.add(Files.createTempDirectory("lint-checks-"));
	}

	/**
	 * Returns the checks of an evaluator and a calibrator, whose launches deny a held-out directory that holds the
	 * campaign's held-out files.
	 *
	 * @param scope      owns the directories
	 * @param evaluator      renders the evaluator prompts
	 * @param calibrator calibrates the cap
	 * @return the checks with their layout
	 * @throws IOException if a directory cannot be created
	 */
	private static Fixture checks(TemporaryDirectories scope, EvaluatorProtocol evaluator, CapCalibrator calibrator)
		throws IOException
	{
		return checks(scope, evaluator, calibrator, BuiltInTool::validate);
	}

	/**
	 * Returns checks that run with a tool acceptance, and the layout that every launch denies.
	 *
	 * @param scope      owns the directories that this method creates
	 * @param evaluator      renders the evaluator prompts
	 * @param calibrator calibrates the cap
	 * @param acceptance checks that a tool accepts a test case's values
	 * @return the checks and the layout that they run with
	 * @throws IOException if a directory cannot be created
	 */
	private static Fixture checks(TemporaryDirectories scope, EvaluatorProtocol evaluator, CapCalibrator calibrator,
		ToolAcceptance acceptance) throws IOException
	{
		Path heldOut = directory(scope);
		HeldOutLayout layout = new HeldOutLayout(Set.of(heldOut),
			Set.of(heldOut.resolve("lint").resolve("safety.json"), heldOut.resolve("values.json")));
		return new Fixture(new LintChecks(evaluator, calibrator, new HeldOutSecrecy(_ -> Set.of(heldOut)),
			directory(scope), acceptance), layout);
	}

	/**
	 * Returns an expected outcome that the contract's split places in a part when it is a test's only outcome.
	 *
	 * @param contract the contract
	 * @param part     the part
	 * @param prefix   the start of the outcome
	 * @return the outcome
	 */
	private static String outcomeIn(Contract contract, Part part, String prefix)
	{
		Split split = contract.split();
		for (int i = 0; i < 1_000; ++i)
		{
			String outcome = prefix + " " + i;
			if (split.partOf(outcome) == part)
				return outcome;
		}
		throw new AssertionError("No outcome lands in " + part);
	}

	/**
	 * Returns a contract in which one test has other test cases and no committed ones.
	 *
	 * @param contract  the contract
	 * @param testId    the test
	 * @param testCases the test's test cases
	 * @return the contract
	 */
	private static Contract withTestCases(Contract contract, String testId, List<TestCase> testCases)
	{
		List<PromptTest> tests = new ArrayList<>();
		for (PromptTest test : contract.tests())
		{
			if (!test.id().equals(testId))
			{
				tests.add(test);
				continue;
			}
			tests.add(new PromptTest(test.id(), test.riskRank(), test.requirementIds(), test.absentTriggers(),
				test.applicability(), test.turns(), test.timeLimit(), test.expectedBehaviour(),
				test.uncoveredInteractions(), test.variables(), List.of(), testCases, test.assertions(),
				test.regressionScenarios(), test.workspaceFiles(), Optional.empty()));
		}
		return new Contract(contract.requirements(), tests, contract.profiles(), contract.evaluator(),
			contract.limitations(), contract.minimumPassRate(), contract.salt());
	}

	/**
	 * Checks and the layout of the held-out content that they run with.
	 *
	 * @param checks the checks
	 * @param layout where the campaign keeps held-out content
	 */
	private record Fixture(LintChecks checks, HeldOutLayout layout)
	{
	}

	/**
	 * Renders evaluator prompts with the real prompt after a hook sees each test case.
	 */
	private static final class RenderingEvaluator implements EvaluatorProtocol
	{
		private final EvaluatorPrompt prompt;
		private final Consumer<DrawnTestCase> hook;

		/**
		 * Creates an evaluator.
		 *
		 * @param directory the directory that the real prompt's evaluator sessions work in
		 * @param hook      sees each test case before its prompt renders, and may refuse it
		 */
		private RenderingEvaluator(Path directory, Consumer<DrawnTestCase> hook)
		{
			this.prompt = new EvaluatorPrompt(JsonMapper.builder().build(), directory);
			this.hook = hook;
		}

		@Override
		public SessionRequest request(AssertionEvaluatorProfile profile, DrawnTestCase testCase,
			SessionResult.Completed evidence,
			List<EvaluatedAssertion> assertions, List<BuiltInToolResult> results, String evidenceSection)
		{
			hook.accept(testCase);
			return prompt.request(profile, testCase, evidence, assertions, results, evidenceSection);
		}

		@Override
		public Optional<List<AssertionVerdict>> verdicts(SessionResult.Completed result,
			List<EvaluatedAssertion> decided)
		{
			return prompt.verdicts(result, decided);
		}
	}

	/**
	 * Records the tests that the evaluated checks ran for.
	 */
	private static final class Evaluated implements EvaluatedChecks
	{
		private final List<String> tests = new ArrayList<>();

		@Override
		public List<String> refusals(PromptTest test)
		{
			tests.add(test.id());
			return List.of();
		}
	}
}
