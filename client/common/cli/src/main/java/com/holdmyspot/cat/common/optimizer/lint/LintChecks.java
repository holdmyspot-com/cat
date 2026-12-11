package com.holdmyspot.cat.common.optimizer.lint;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.optimizer.contract.Assertion;
import com.holdmyspot.cat.common.optimizer.contract.BuiltInTool;
import com.holdmyspot.cat.common.optimizer.contract.Contract;
import com.holdmyspot.cat.common.optimizer.contract.DrawStream;
import com.holdmyspot.cat.common.optimizer.contract.DrawnTestCase;
import com.holdmyspot.cat.common.optimizer.contract.EvidenceScope;
import com.holdmyspot.cat.common.optimizer.contract.EvaluatedAssertion;
import com.holdmyspot.cat.common.optimizer.contract.Part;
import com.holdmyspot.cat.common.optimizer.contract.PromptTest;
import com.holdmyspot.cat.common.optimizer.contract.Split;
import com.holdmyspot.cat.common.optimizer.contract.TestCase;
import com.holdmyspot.cat.common.optimizer.contract.TestWorkspace;
import com.holdmyspot.cat.common.optimizer.execution.CapCalibrator;
import com.holdmyspot.cat.common.optimizer.execution.EvaluatorProtocol;
import com.holdmyspot.cat.common.optimizer.port.SessionResult;
import com.holdmyspot.cat.common.optimizer.proposal.Proposal;
import com.holdmyspot.cat.common.optimizer.report.EnumNames;
import com.holdmyspot.cat.common.optimizer.statistics.CapCalibrationException;
import com.holdmyspot.cat.common.optimizer.statistics.ErrorBudget;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Runs the checks of lint that run no trial, in one pass: held-out secrecy and the calibration of the first
 * prompt certification attempt's cap, once for the pass, and then, for every prompt test of a contract, staging,
 * assertion preparation and sufficiency, and then the evaluated checks of the tests that passed them and have no
 * matching lint record. A test that fails a check gets no evaluated check, and the other tests are still checked.
 * <p>
 * No evidence that a check returns names a part of the split, because the contract author reads it.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe if its collaborators are.
 */
public final class LintChecks
{
	private final EvaluatorProtocol evaluator;
	private final CapCalibrator calibrator;
	private final HeldOutSecrecy secrecy;
	private final Path temporaryDirectory;
	private final ToolAcceptance toolAcceptance;

	/**
	 * Creates the checks, which ask each built-in tool itself whether it accepts a test case's values.
	 *
	 * @param evaluator              renders the evaluator prompts
	 * @param calibrator         calibrates the first prompt certification attempt's cap
	 * @param secrecy            checks that development sessions cannot read held-out content
	 * @param temporaryDirectory the existing directory in which a check stages a workspace, which this class empties
	 *                           again
	 * @throws NullPointerException if any of the arguments are null
	 */
	public LintChecks(EvaluatorProtocol evaluator, CapCalibrator calibrator, HeldOutSecrecy secrecy,
		Path temporaryDirectory)
	{
		this(evaluator, calibrator, secrecy, temporaryDirectory, BuiltInTool::validate);
	}

	/**
	 * Creates the checks.
	 *
	 * @param evaluator              renders the evaluator prompts
	 * @param calibrator         calibrates the first prompt certification attempt's cap
	 * @param secrecy            checks that development sessions cannot read held-out content
	 * @param temporaryDirectory the existing directory in which a check stages a workspace, which this class empties
	 *                           again
	 * @param toolAcceptance     checks that a built-in tool accepts a test case's values
	 * @throws NullPointerException if any of the arguments are null
	 */
	public LintChecks(EvaluatorProtocol evaluator, CapCalibrator calibrator, HeldOutSecrecy secrecy,
		Path temporaryDirectory, ToolAcceptance toolAcceptance)
	{
		requireThat(evaluator, "evaluator").isNotNull();
		requireThat(calibrator, "calibrator").isNotNull();
		requireThat(secrecy, "secrecy").isNotNull();
		requireThat(temporaryDirectory, "temporaryDirectory").isNotNull();
		requireThat(toolAcceptance, "toolAcceptance").isNotNull();
		this.evaluator = evaluator;
		this.calibrator = calibrator;
		this.secrecy = secrecy;
		this.temporaryDirectory = temporaryDirectory;
		this.toolAcceptance = toolAcceptance;
	}

	/**
	 * Checks held-out secrecy and the cap's calibration, and then every prompt test of a contract. A test with a
	 * matching lint record still gets every check but the evaluated ones. If a development session could read held-out
	 * content, or the cap does not calibrate at the contract's minimum pass rate, which is CAT's defect and no test's,
	 * nothing else is checked.
	 *
	 * @param contract the contract that the proposal would freeze
	 * @param matched  the tests whose lint record matches, which get no evaluated check
	 * @param evaluated   runs the evaluated checks of a test
	 * @param layout   where the campaign keeps held-out content
	 * @return a pause if held-out content is exposed or the cap does not calibrate; otherwise the failures of every
	 *   test
	 * @throws NullPointerException if any of the arguments are null
	 * @throws UncheckedIOException if a directory cannot be created or removed
	 */
	public LintOutcome run(Contract contract, Set<String> matched, EvaluatedChecks evaluated, HeldOutLayout layout)
	{
		requireThat(contract, "contract").isNotNull();
		requireThat(matched, "matched").isNotNull();
		requireThat(evaluated, "evaluated").isNotNull();
		Optional<SecrecyBreach> breach = secrecy.check(layout);
		if (breach.isPresent())
			return new LintOutcome.Exposed(breach.get());
		Optional<LintOutcome.Uncalibrated> uncalibrated = calibration(contract);
		if (uncalibrated.isPresent())
			return uncalibrated.get();
		List<LintFailure> failures = new ArrayList<>();
		try (TemporaryDirectories directories = new TemporaryDirectories())
		{
			for (PromptTest test : contract.tests())
			{
				List<LintFailure> own = new ArrayList<>();
				staging(test, directories, own);
				preparation(contract, test, directories, own);
				sufficiency(contract, test, own);
				if (own.isEmpty() && !matched.contains(test.id()))
				{
					for (String refusal : evaluated.refusals(test))
						own.add(new LintFailure(test.id(), LintCheck.EVALUATED_ASSERTIONS, refusal));
				}
				failures.addAll(own);
			}
		}
		catch (IOException e)
		{
			throw new UncheckedIOException(e);
		}
		return new LintOutcome.Checked(new LintReport(failures));
	}

	/**
	 * Calibrates the cap of the first prompt certification attempt at the contract's minimum pass rate.
	 *
	 * @param contract the contract
	 * @return the pause of a cap that does not calibrate, or empty if it does
	 */
	private Optional<LintOutcome.Uncalibrated> calibration(Contract contract)
	{
		try
		{
			calibrator.calibrate(ErrorBudget.promptCertificationLevel(1), contract.minimumPassRate());
			return Optional.empty();
		}
		catch (CapCalibrationException e)
		{
			return Optional.of(new LintOutcome.Uncalibrated(contract.minimumPassRate(), e.getMessage()));
		}
	}

	/**
	 * Stages every test case of a test as a trial's workspace would stage it.
	 *
	 * @param test        the test
	 * @param directories owns the directories that this method creates
	 * @param failures    the failures of the test, to which this method adds
	 * @throws IOException if a directory cannot be created
	 */
	private void staging(PromptTest test, TemporaryDirectories directories, List<LintFailure> failures)
		throws IOException
	{
		List<TestCase> testCases = test.allTestCases();
		for (int i = 0; i < testCases.size(); ++i)
		{
			TestCase testCase = testCases.get(i);
			Path workspace = directories.add(Files.createTempDirectory(temporaryDirectory, "lint-staging-"));
			try
			{
				TestWorkspace.of(test, testCase).write(workspace);
			}
			catch (FileSystemException e)
			{
				String reason = e.getReason();
				if (reason == null)
					reason = e.getClass().getSimpleName();
				failures.add(new LintFailure(test.id(), LintCheck.STAGING, describe(i, testCase) +
					" does not stage as a trial's workspace: " + reason));
			}
			catch (IllegalArgumentException e)
			{
				failures.add(new LintFailure(test.id(), LintCheck.STAGING, describe(i, testCase) +
					" does not stage as a trial's workspace: " + e.getMessage()));
			}
		}
	}

	/**
	 * Checks that every built-in tool accepts each test case's values, and that every evaluated assertion's evaluator
	 * prompt renders for each test case.
	 *
	 * @param contract    the contract
	 * @param test        the test
	 * @param directories owns the directories that this method creates
	 * @param failures    the failures of the test, to which this method adds
	 * @throws IOException if a directory cannot be created
	 */
	private void preparation(Contract contract, PromptTest test, TemporaryDirectories directories,
		List<LintFailure> failures) throws IOException
	{
		Map<EvidenceScope, List<EvaluatedAssertion>> evaluated = new LinkedHashMap<>();
		try
		{
			for (EvaluatedAssertion assertion : EvaluatedAssertion.ofEvaluable(test, contract.requirements()))
				evaluated.computeIfAbsent(assertion.scope(), _ -> new ArrayList<>()).add(assertion);
		}
		catch (IllegalArgumentException e)
		{
			failures.add(new LintFailure(test.id(), LintCheck.ASSERTION_PREPARATION, e.getMessage()));
			return;
		}
		SessionResult.Completed evidence = null;
		if (!evaluated.isEmpty())
			evidence = evidence(directories);
		List<TestCase> testCases = test.allTestCases();
		for (int i = 0; i < testCases.size(); ++i)
		{
			TestCase testCase = testCases.get(i);
			Map<String, String> textByName = PromptTest.textByName(testCase);
			for (Assertion assertion : test.allAssertions())
			{
				if (assertion.tool() == null)
					continue;
				try
				{
					BuiltInTool tool = assertion.builtInTool().orElseThrow();
					toolAcceptance.check(tool, textByName);
				}
				catch (IllegalArgumentException e)
				{
					failures.add(new LintFailure(test.id(), LintCheck.ASSERTION_PREPARATION, "The tool of assertion `" +
						assertion.id() + "` does not accept " + describe(i, testCase) + ": " + e.getMessage()));
				}
			}
			if (evidence == null)
				continue;
			DrawnTestCase drawn = new DrawnTestCase(test.id(), test.id(), testCase, test.expandTurns(testCase),
				test.expectedBehaviour(), "lint", DrawStream.Kind.FORMAL, 0, true);
			for (Map.Entry<EvidenceScope, List<EvaluatedAssertion>> group : evaluated.entrySet())
			{
				try
				{
					evaluator.request(contract.evaluator(), drawn, evidence, group.getValue(), List.of(), "");
				}
				catch (IllegalArgumentException e)
				{
					failures.add(new LintFailure(test.id(), LintCheck.ASSERTION_PREPARATION, "The evaluator prompt of " +
						"the assertions with the " + EnumNames.lowerCase(group.getKey()) +
						" evidence scope does not render for " + describe(i, testCase) + ": " + e.getMessage()));
				}
			}
		}
	}

	/**
	 * Returns the stand-in for a trial's result, which an evaluator prompt renders against.
	 *
	 * @param directories owns the directories that this method creates
	 * @return a result with one empty reply and an empty project
	 * @throws IOException if a directory or file cannot be created
	 */
	private SessionResult.Completed evidence(TemporaryDirectories directories) throws IOException
	{
		Path directory = directories.add(Files.createTempDirectory(temporaryDirectory, "lint-evaluator-"));
		Path transcript = Files.createFile(directory.resolve("transcript.jsonl"));
		Path effects = Files.createDirectory(directory.resolve("effects"));
		Path initialProject = Files.createDirectory(directory.resolve("initial-project"));
		return new SessionResult.Completed(transcript, List.of(List.of("reply")), effects, initialProject, null, null,
			null, List.of(), "none", List.of());
	}

	/**
	 * Checks that the test's held-out part supports a verdict: it has at least
	 * {@value Proposal#MINIMUM_OUTCOMES} distinct expected outcomes and a test case of every boundary class. A
	 * failure names no part. Only the failure of a class without a held-out test case names a class, that class
	 * alone, so that no failure tells which classes the held-out part holds.
	 *
	 * @param contract the contract, whose salt splits the test cases
	 * @param test     the test
	 * @param failures the failures of the test, to which this method adds
	 */
	private static void sufficiency(Contract contract, PromptTest test, List<LintFailure> failures)
	{
		Split split = contract.split();
		Set<String> classes = new LinkedHashSet<>();
		for (TestCase testCase : test.allTestCases())
		{
			if (!testCase.boundaryClass().isEmpty())
				classes.add(testCase.boundaryClass());
		}
		Set<String> heldOutClasses = new LinkedHashSet<>();
		for (TestCase testCase : split.testCases(test, Part.HELD_OUT))
		{
			if (!testCase.boundaryClass().isEmpty())
				heldOutClasses.add(testCase.boundaryClass());
		}
		if (split.outcomeCount(test, Part.HELD_OUT) < Proposal.MINIMUM_OUTCOMES)
		{
			failures.add(new LintFailure(test.id(), LintCheck.SUFFICIENCY, "The test has too few distinct " +
				"expected outcomes to reach a verdict. Add test cases whose expected outcomes differ from every " +
				"other test case's, ignoring case and spacing."));
		}
		for (String boundaryClass : classes)
		{
			if (!heldOutClasses.contains(boundaryClass))
			{
				failures.add(new LintFailure(test.id(), LintCheck.SUFFICIENCY, "Boundary class `" + boundaryClass +
					"` has too few distinct expected outcomes for the test to reach a verdict. Add a test case of " +
					"the class whose expected outcome differs from every other test case's, ignoring case and " +
					"spacing."));
			}
		}
	}

	/**
	 * Returns how a notice refers to a test case.
	 *
	 * @param index    the test case's position among the test's test cases, from 0
	 * @param testCase the test case
	 * @return the position and the expected outcome
	 */
	private static String describe(int index, TestCase testCase)
	{
		return "Test case " + (index + 1) + " (expected outcome \"" + testCase.expectedOutcome() + "\")";
	}
}
