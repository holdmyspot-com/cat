package com.holdmyspot.cat.common.optimizer.lint;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.optimizer.contract.Assertion;
import com.holdmyspot.cat.common.optimizer.contract.BuiltInTool;
import com.holdmyspot.cat.common.optimizer.contract.Contract;
import com.holdmyspot.cat.common.optimizer.contract.DrawStream;
import com.holdmyspot.cat.common.optimizer.contract.DrawnTestCase;
import com.holdmyspot.cat.common.optimizer.contract.EvidenceScope;
import com.holdmyspot.cat.common.optimizer.contract.JudgedAssertion;
import com.holdmyspot.cat.common.optimizer.contract.Part;
import com.holdmyspot.cat.common.optimizer.contract.PromptTest;
import com.holdmyspot.cat.common.optimizer.contract.Split;
import com.holdmyspot.cat.common.optimizer.contract.TestCase;
import com.holdmyspot.cat.common.optimizer.contract.TestWorkspace;
import com.holdmyspot.cat.common.optimizer.execution.CapCalibrator;
import com.holdmyspot.cat.common.optimizer.execution.JudgeProtocol;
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
 * Runs the checks of lint that run no trial, in one pass: held-out secrecy, and then, for every prompt test of a
 * contract, staging, assertion preparation and sufficiency, and then the judged checks of the tests that passed
 * them and have no matching lint record. A test that fails a check gets no judged check, and the other tests are
 * still checked.
 * <p>
 * No evidence that a check returns names a part of the split, because the contract author reads it.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe if its collaborators are.
 */
public final class LintChecks
{
	private final JudgeProtocol judge;
	private final CapCalibrator calibrator;
	private final HeldOutSecrecy secrecy;
	private final Path temporaryDirectory;
	private final ToolAcceptance toolAcceptance;

	/**
	 * Creates the checks, which ask each built-in tool itself whether it accepts a test case's values.
	 *
	 * @param judge              renders the judge prompts
	 * @param calibrator         calibrates the first certification attempt's cap
	 * @param secrecy            checks that development sessions cannot read held-out content
	 * @param temporaryDirectory the existing directory in which a check stages a workspace, which this class empties
	 *                           again
	 * @throws NullPointerException if any of the arguments are null
	 */
	public LintChecks(JudgeProtocol judge, CapCalibrator calibrator, HeldOutSecrecy secrecy,
		Path temporaryDirectory)
	{
		this(judge, calibrator, secrecy, temporaryDirectory, BuiltInTool::validate);
	}

	/**
	 * Creates the checks.
	 *
	 * @param judge              renders the judge prompts
	 * @param calibrator         calibrates the first certification attempt's cap
	 * @param secrecy            checks that development sessions cannot read held-out content
	 * @param temporaryDirectory the existing directory in which a check stages a workspace, which this class empties
	 *                           again
	 * @param toolAcceptance     checks that a built-in tool accepts a test case's values
	 * @throws NullPointerException if any of the arguments are null
	 */
	public LintChecks(JudgeProtocol judge, CapCalibrator calibrator, HeldOutSecrecy secrecy,
		Path temporaryDirectory, ToolAcceptance toolAcceptance)
	{
		requireThat(judge, "judge").isNotNull();
		requireThat(calibrator, "calibrator").isNotNull();
		requireThat(secrecy, "secrecy").isNotNull();
		requireThat(temporaryDirectory, "temporaryDirectory").isNotNull();
		requireThat(toolAcceptance, "toolAcceptance").isNotNull();
		this.judge = judge;
		this.calibrator = calibrator;
		this.secrecy = secrecy;
		this.temporaryDirectory = temporaryDirectory;
		this.toolAcceptance = toolAcceptance;
	}

	/**
	 * Checks held-out secrecy and then every prompt test of a contract. A test with a matching lint record still gets
	 * every check but the judged ones. If a development session could read held-out content, which is CAT's defect and
	 * no test's, nothing else is checked.
	 *
	 * @param contract the contract that the proposal would freeze
	 * @param matched  the tests whose lint record matches, which get no judged check
	 * @param judged   runs the judged checks of a test
	 * @param layout   where the campaign keeps held-out content
	 * @return a pause if held-out content is exposed; otherwise the failures of every test
	 * @throws NullPointerException if any of the arguments are null
	 * @throws UncheckedIOException if a directory cannot be created or removed
	 */
	public LintOutcome run(Contract contract, Set<String> matched, JudgedChecks judged, HeldOutLayout layout)
	{
		requireThat(contract, "contract").isNotNull();
		requireThat(matched, "matched").isNotNull();
		requireThat(judged, "judged").isNotNull();
		Optional<SecrecyBreach> breach = secrecy.check(layout);
		if (breach.isPresent())
			return new LintOutcome.Paused(breach.get());
		Optional<String> calibration = calibration(contract);
		List<LintFailure> failures = new ArrayList<>();
		try (TemporaryDirectories directories = new TemporaryDirectories())
		{
			for (PromptTest test : contract.tests())
			{
				List<LintFailure> own = new ArrayList<>();
				staging(test, directories, own);
				preparation(contract, test, directories, own);
				sufficiency(contract, test, own);
				calibration.ifPresent(evidence -> own.add(new LintFailure(test.id(), LintCheck.SUFFICIENCY, evidence)));
				if (own.isEmpty() && !matched.contains(test.id()))
				{
					for (String refusal : judged.refusals(test))
						own.add(new LintFailure(test.id(), LintCheck.JUDGED_ASSERTIONS, refusal));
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
	 * Calibrates the cap of the first certification attempt at the contract's minimum pass rate.
	 *
	 * @param contract the contract
	 * @return the evidence of a cap that does not calibrate, or empty if it does
	 */
	private Optional<String> calibration(Contract contract)
	{
		try
		{
			calibrator.calibrate(ErrorBudget.certificationLevel(1), contract.minimumPassRate());
			return Optional.empty();
		}
		catch (CapCalibrationException e)
		{
			return Optional.of("The trial cap of the first certification attempt does not calibrate at the minimum " +
				"pass rate " + contract.minimumPassRate().toPlainString() + ": " + e.getMessage() +
				" Propose a lower minimum pass rate.");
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
	 * Checks that every built-in tool accepts each test case's values, and that every judged assertion's judge prompt
	 * renders for each test case.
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
		Map<EvidenceScope, List<JudgedAssertion>> judged = new LinkedHashMap<>();
		try
		{
			for (JudgedAssertion assertion : JudgedAssertion.ofJudgeable(test, contract.requirements()))
				judged.computeIfAbsent(assertion.scope(), _ -> new ArrayList<>()).add(assertion);
		}
		catch (IllegalArgumentException e)
		{
			failures.add(new LintFailure(test.id(), LintCheck.ASSERTION_PREPARATION, e.getMessage()));
			return;
		}
		SessionResult.Completed evidence = null;
		if (!judged.isEmpty())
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
			for (Map.Entry<EvidenceScope, List<JudgedAssertion>> group : judged.entrySet())
			{
				try
				{
					judge.request(contract.judge(), drawn, evidence, group.getValue(), List.of(), "");
				}
				catch (IllegalArgumentException e)
				{
					failures.add(new LintFailure(test.id(), LintCheck.ASSERTION_PREPARATION, "The judge prompt of " +
						"the assertions with the " + EnumNames.lowerCase(group.getKey()) +
						" evidence scope does not render for " + describe(i, testCase) + ": " + e.getMessage()));
				}
			}
		}
	}

	/**
	 * Returns the stand-in for a trial's result, which a judge prompt renders against.
	 *
	 * @param directories owns the directories that this method creates
	 * @return a result with one empty reply and an empty project
	 * @throws IOException if a directory or file cannot be created
	 */
	private SessionResult.Completed evidence(TemporaryDirectories directories) throws IOException
	{
		Path directory = directories.add(Files.createTempDirectory(temporaryDirectory, "lint-judge-"));
		Path transcript = Files.createFile(directory.resolve("transcript.jsonl"));
		Path effects = Files.createDirectory(directory.resolve("effects"));
		Path initialProject = Files.createDirectory(directory.resolve("initial-project"));
		return new SessionResult.Completed(transcript, List.of(List.of("reply")), effects, initialProject, null, null,
			null, List.of(), "none", List.of());
	}

	/**
	 * Checks that the test's held-out part supports a verdict: it has at least
	 * {@value Proposal#MINIMUM_OUTCOMES} distinct expected outcomes and a test case of every boundary class. A
	 * failure names the boundary class and no part.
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
			Set<String> named = heldOutClasses;
			if (named.isEmpty())
				named = classes;
			if (named.isEmpty())
			{
				failures.add(new LintFailure(test.id(), LintCheck.SUFFICIENCY, "The test has too few distinct " +
					"expected outcomes to reach a verdict. Add test cases whose expected outcomes differ from every " +
					"other test case's, ignoring case and spacing."));
			}
			else
			{
				failures.add(new LintFailure(test.id(), LintCheck.SUFFICIENCY, "Boundary class " + names(named) +
					" has too few distinct expected outcomes for the test to reach a verdict. Add test cases of the " +
					"class whose expected outcomes differ from every other test case's, ignoring case and spacing."));
			}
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
	 * Returns boundary classes as a notice names them.
	 *
	 * @param classes the classes
	 * @return the classes in backticks, separated by commas
	 */
	private static String names(Set<String> classes)
	{
		StringBuilder names = new StringBuilder();
		for (String boundaryClass : classes)
		{
			if (!names.isEmpty())
				names.append(", ");
			names.append('`').append(boundaryClass).append('`');
		}
		return names.toString();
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
