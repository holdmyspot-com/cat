package com.holdmyspot.cat.common.optimizer.cli;

import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.optimizer.campaign.Campaign;
import com.holdmyspot.cat.common.optimizer.contract.EvidenceScope;
import com.holdmyspot.cat.common.optimizer.contract.AssertionEvaluatorProfile;
import com.holdmyspot.cat.common.optimizer.contract.PromptTest;
import com.holdmyspot.cat.common.optimizer.contract.ProposalSchema;
import com.holdmyspot.cat.common.optimizer.contract.TestValueJson;
import com.holdmyspot.cat.common.optimizer.contract.TrialProfile;
import com.holdmyspot.cat.common.optimizer.contract.WorkspaceCollisionException;
import com.holdmyspot.cat.common.optimizer.execution.AssertionLint.Finding;
import com.holdmyspot.cat.common.optimizer.inventory.Sha256;
import com.holdmyspot.cat.common.optimizer.lint.EvaluatedChecks;
import com.holdmyspot.cat.common.optimizer.proposal.AssertionChecks;
import com.holdmyspot.cat.common.optimizer.proposal.AssertionChecks.ExampleResult;
import com.holdmyspot.cat.common.optimizer.proposal.AssertionChecks.EvaluatedExample;
import com.holdmyspot.cat.common.optimizer.proposal.AssertionChecks.PreparedExample;
import com.holdmyspot.cat.common.optimizer.proposal.ConcurrentChecks;
import com.holdmyspot.cat.common.optimizer.proposal.ConcurrentChecks.Check;
import com.holdmyspot.cat.common.optimizer.proposal.ConcurrentChecks.Scope;
import com.holdmyspot.cat.common.optimizer.proposal.DerivedProposal.ExampleEvaluation;
import com.holdmyspot.cat.common.optimizer.proposal.DerivedProposal.TestReport;
import com.holdmyspot.cat.common.optimizer.proposal.EvaluatedAssertionChecks;
import com.holdmyspot.cat.common.optimizer.proposal.ProposalCheck.Assessment;
import com.holdmyspot.cat.common.optimizer.proposal.ProposalCheck.EvaluatorInputs;
import com.holdmyspot.cat.common.PortablePaths;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Runs the evaluated checks for one author operation and keeps its latest report for each checked test. It observes
 * the author's mechanically valid proposal, and runs the checks on request, after validation.
 * <p>
 * The checks of one assessment are independent, so those of its tests, and those of each test's examples, run
 * concurrently, up to the ceiling that bounds simultaneous sessions. Their records, reports and refusals equal those of
 * a serial run.
 * <p>
 * <b>Thread Safety:</b> The caller runs one assessment at a time.
 */
final class AssertionCheckRun implements Consumer<Assessment>, EvaluatedChecks
{
	private static final int ATTEMPTS = Campaign.INFRASTRUCTURE_FAILURE_LIMIT;
	private final JsonMapper json;
	private final ProposalSchema schema;
	private final EvaluatedAssertionChecks checks;
	private final Path project;
	private final Path directory;
	private final Sha256 base;
	private final AssertionAttemptFile attempts;
	private final TrialProfile lintProfile;
	private final ConcurrentChecks concurrency;
	private final Map<String, TestReport> reports = new ConcurrentHashMap<>();
	private Assessment observed;

	/**
	 * Creates a check run for the staged default project.
	 *
	 * @param json the campaign's mapper
	 * @param schema the schema that records the checked inputs
	 * @param checks the evaluated assertion checks, with the campaign's records and session port
	 * @param project the staged default project
	 * @param directory the private evaluator directory
	 * @param base the snapshot of the default project
	 * @param attempts persists failures across slices
	 * @param lintProfile the model and effort for assertion lint
	 * @param ceiling the most evaluator sessions that run at once, as for the guard pilot
	 */
	AssertionCheckRun(JsonMapper json, ProposalSchema schema, EvaluatedAssertionChecks checks, Path project,
		Path directory, Sha256 base, AssertionAttemptFile attempts, TrialProfile lintProfile, int ceiling)
	{
		this.json = json;
		this.schema = schema;
		this.checks = checks;
		this.project = project;
		this.directory = directory;
		this.base = base;
		this.attempts = attempts;
		this.lintProfile = lintProfile;
		this.concurrency = new ConcurrentChecks(ceiling);
	}

	/**
	 * Keeps the assessment of a mechanically valid proposal, which the checks read.
	 *
	 * @param assessment the mechanically checked draft
	 */
	@Override
	public void accept(Assessment assessment)
	{
		observed = assessment;
	}

	/**
	 * Checks every mechanically eligible test of the observed proposal.
	 *
	 * @return refusals for the author, in test order, or none if no proposal was observed
	 * @throws Interrupted if the command or an evaluator is interrupted
	 * @throws Unavailable if an evaluator gives no usable result within its attempts
	 * @throws UncheckedIOException if evidence or a held-out record cannot be read or written
	 */
	List<String> run()
	{
		EvaluatorInputs inputs = evaluatorInputs();
		if (inputs == null)
			return List.of();
		Scope scope = concurrency.scope();
		List<Check<List<String>>> tests = new ArrayList<>();
		for (PromptTest test : inputs.tests())
			tests.add(() -> refusals(scope, test, inputs));
		List<String> refusals = new ArrayList<>();
		try
		{
			for (List<String> forTest : scope.all(tests))
				refusals.addAll(forTest);
		}
		catch (InterruptedException e)
		{
			throw new Interrupted(e);
		}
		catch (IOException e)
		{
			throw new UncheckedIOException(e);
		}
		return List.copyOf(refusals);
	}

	/**
	 * Checks one test of the observed proposal and keeps its report. A test that has no evaluated check, or that the
	 * observed proposal does not hold as it is, starts no session.
	 *
	 * @param test the test that passed its mechanical checks
	 * @return the refusals for the test
	 * @throws Interrupted if the command or an evaluator is interrupted
	 * @throws Unavailable if an evaluator gives no usable result within its attempts
	 * @throws UncheckedIOException if evidence or a held-out record cannot be read or written
	 */
	@Override
	public List<String> refusals(PromptTest test)
	{
		EvaluatorInputs inputs = evaluatorInputs();
		if (inputs == null || !inputs.tests().contains(test))
			return List.of();
		try
		{
			return refusals(concurrency.scope(), test, inputs);
		}
		catch (InterruptedException e)
		{
			throw new Interrupted(e);
		}
		catch (IOException e)
		{
			throw new UncheckedIOException(e);
		}
	}

	/**
	 * Checks one test and keeps its report.
	 *
	 * @param scope the scope that bounds the sessions of the checks that run together
	 * @param test the test that passed its mechanical checks
	 * @param inputs the eligible declarations and frozen evaluator
	 * @return the refusals for the test
	 * @throws IOException if the evaluator's input or record cannot be read or written
	 * @throws InterruptedException if a session or the command is interrupted
	 */
	private List<String> refusals(Scope scope, PromptTest test, EvaluatorInputs inputs) throws IOException,
		InterruptedException
	{
		List<String> refusals = new ArrayList<>();
		reports.put(test.id(), checkTest(scope, test, inputs, observed.examples(), refusals));
		return List.copyOf(refusals);
	}

	/**
	 * Returns the evaluator's inputs from the observed proposal.
	 *
	 * @return the inputs, or {@code null} if no proposal was observed or its tests need no evaluator
	 */
	private EvaluatorInputs evaluatorInputs()
	{
		if (observed == null)
			return null;
		return observed.evaluatorInputs().orElse(null);
	}

	/**
	 * Returns the reports from this operation, with evaluations only.
	 *
	 * @return each checked test's latest report by ID
	 */
	Map<String, TestReport> reports()
	{
		return Map.copyOf(reports);
	}

	/**
	 * Checks a test's prepared examples and lints its assertion declarations.
	 *
	 * @param scope the scope that bounds the sessions of the checks that run together
	 * @param test the test that passed its mechanical checks
	 * @param inputs the eligible declarations and frozen evaluator
	 * @param examples the prepared examples of the proposal
	 * @param refusals the correction diagnostics to append to, which receive a diagnostic for each test case whose
	 *   workspace file the staged project already holds, once per case
	 * @return the accepted verdicts and warnings for the proposal
	 * @throws IOException if the evaluator's input or record cannot be read or written
	 * @throws InterruptedException if a session or the command is interrupted
	 */
	private TestReport checkTest(Scope scope, PromptTest test, EvaluatorInputs inputs,
		List<PreparedExample> examples, List<String> refusals) throws IOException, InterruptedException
	{
		String definition = schema.evaluatedCheckDefinition(test, inputs.requirements(), inputs.evaluator());
		List<Check<ExampleOutcome>> tasks = new ArrayList<>();
		for (PreparedExample prepared : examples)
		{
			if (!prepared.test().id().equals(test.id()))
				continue;
			EvaluatedExample selected = AssertionChecks.selectExample(test, inputs.requirements(), prepared.check()).
				orElse(null);
			if (selected == null)
				continue;
			tasks.add(() -> exampleOutcome(scope, test, definition, inputs, prepared, selected));
		}
		List<ExampleEvaluation> evaluations = new ArrayList<>();
		for (ExampleOutcome outcome : scope.all(tasks))
		{
			if (outcome.collision() != null)
			{
				if (!refusals.contains(outcome.collision()))
					refusals.add(outcome.collision());
				continue;
			}
			if (outcome.result().disposition() == AssertionChecks.Disposition.REFUSAL)
				refusals.add(outcome.result().diagnostic(outcome.prepared()).orElseThrow());
			evaluations.add(ExampleEvaluation.of(outcome.result()));
		}

		AssertionEvaluatorProfile linter = inputs.evaluator().withProfile(lintProfile);
		String lintDefinition = schema.evaluatedCheckDefinition(test, inputs.requirements(), linter);
		Sha256 key = Sha256.of(("review\n" + lintDefinition).getBytes(StandardCharsets.UTF_8));
		return scope.session(() ->
		{
			for (int count = attempts.failures(key); count < ATTEMPTS; ++count)
			{
				scope.checkpoint();
				Optional<List<Finding>> lint = checks.lint(key, linter, test, inputs.requirements(), directory);
				if (lint.isPresent())
				{
					attempts.decided(key);
					return report(test, evaluations, lint.orElseThrow(), refusals);
				}
				attempts.failed(key, count + 1);
			}
			throw new Unavailable("The assertion lint of prompt test `" + test.id() + "`");
		});
	}

	/**
	 * Runs one example, or finds that its workspace file cannot be staged.
	 *
	 * @param scope the scope that bounds the sessions of the checks that run together
	 * @param test the checked test
	 * @param definition the checked test's serialized definition and evaluator
	 * @param inputs the eligible declarations and frozen evaluator
	 * @param prepared the example and case selected by its authored order
	 * @param selected the one assertion to evaluate
	 * @return the example's outcome
	 * @throws IOException if the example or its record cannot be read or written
	 * @throws InterruptedException if a session or the command is interrupted
	 */
	private ExampleOutcome exampleOutcome(Scope scope, PromptTest test, String definition, EvaluatorInputs inputs,
		PreparedExample prepared, EvaluatedExample selected) throws IOException, InterruptedException
	{
		try
		{
			return new ExampleOutcome(prepared, example(scope, definition, inputs, prepared, selected), null);
		}
		catch (WorkspaceCollisionException e)
		{
			// The case's workspace file cannot be staged, so the author corrects the test, and no evaluator runs
			return new ExampleOutcome(prepared, null, "Prompt test `" + test.id() + "`, values file case " +
				prepared.casePosition() + ": " + e.getMessage() + ". Give the workspace file another path.");
		}
	}

	/**
	 * The result of one example, in the order of the examples.
	 *
	 * @param prepared the example
	 * @param result the evaluation, or {@code null} if the workspace file collided
	 * @param collision the refusal for a workspace file that cannot be staged, or {@code null}
	 */
	private record ExampleOutcome(PreparedExample prepared, ExampleResult result, String collision)
	{
	}

	/**
	 * Runs an example with a fresh directory on each attempt, or reads the complete recorded evaluation. The example
	 * holds one of the scope's permits for all its attempts, so a failed example ends before another one starts.
	 *
	 * @param scope the scope that bounds the sessions of the checks that run together
	 * @param definition the checked test's serialized definition and evaluator
	 * @param inputs the eligible declarations and frozen evaluator
	 * @param prepared the example and case selected by its authored order
	 * @param selected the one assertion to evaluate
	 * @return the example evaluation
	 * @throws IOException if the example or its record cannot be read or written
	 * @throws InterruptedException if a session or the command is interrupted
	 */
	private ExampleResult example(Scope scope, String definition, EvaluatorInputs inputs, PreparedExample prepared,
		EvaluatedExample selected) throws IOException, InterruptedException
	{
		Sha256 key = exampleKey(definition, prepared, selected);
		return scope.session(() ->
		{
			for (int count = attempts.failures(key); count < ATTEMPTS; ++count)
			{
				scope.checkpoint();
				try (TemporaryDirectories temporary = new TemporaryDirectories())
				{
					Path scratch = temporary.add(Files.createTempDirectory(directory.getParent(),
						"assertion-example-"));
					Optional<ExampleResult> result = checks.example(key, inputs.evaluator(), prepared, selected,
						project, scratch);
					if (result.isPresent())
					{
						attempts.decided(key);
						return result.orElseThrow();
					}
				}
				attempts.failed(key, count + 1);
			}
			throw new Unavailable("The evaluator for prompt test `" + prepared.test().id() + "`, assertion `" +
				prepared.check().assertionId() + "`, example `" + prepared.check().exampleId() + "`");
		});
	}

	/**
	 * Identifies a check by its exact inputs and, for actions, the default workspace evidence.
	 *
	 * @param definition the checked test's serialized definition and evaluator
	 * @param prepared the selected example and case
	 * @param selected the assertion to decide
	 * @return the held-out record key
	 */
	private Sha256 exampleKey(String definition, PreparedExample prepared, EvaluatedExample selected)
	{
		ObjectNode identity = json.createObjectNode().put("kind", "example").put("definition", definition).
			put("assertion", prepared.check().assertionId()).put("example", prepared.check().exampleId()).
			put("position", prepared.casePosition()).put("expected_outcome", prepared.testCase().expectedOutcome());
		TestValueJson.write(prepared.testCase().values(), identity.putArray("values"));
		if (selected.assertion().scope() == EvidenceScope.ACTIONS)
		{
			identity.put("base", base.hex());
			ArrayNode excluded = identity.putArray("excluded");
			prepared.excluded().stream().map(PortablePaths::text).sorted().forEach(excluded::add);
		}
		return Sha256.of(json.writeValueAsBytes(identity));
	}

	/**
	 * Collects reportable findings and adds a refusal when an assertion needs unavailable evidence.
	 *
	 * @param test the linted test
	 * @param examples the test's example evaluations
	 * @param findings the test's lint findings
	 * @param refusals the correction diagnostics to append to
	 * @return the report
	 */
	private static TestReport report(PromptTest test, List<ExampleEvaluation> examples, List<Finding> findings,
		List<String> refusals)
	{
		for (Finding finding : findings)
			finding.refusal(test.id()).ifPresent(refusals::add);
		return new TestReport(examples, findings);
	}

	/**
	 * Carries an evaluator interruption across the synchronous author validation callback.
	 */
	static final class Interrupted extends RuntimeException
	{
		private static final long serialVersionUID = 1L;

		/**
		 * Creates an interruption.
		 *
		 * @param cause the underlying interruption
		 */
		Interrupted(InterruptedException cause)
		{
			super(cause);
		}
	}

	/**
	 * Carries work that remains pending when a slice stops admitting sessions.
	 */
	static final class Deferred extends RuntimeException
	{
		private static final long serialVersionUID = 1L;

		/**
		 * Creates a deferred check.
		 *
		 * @param reason why the check will run in another slice
		 */
		Deferred(String reason)
		{
			super(reason);
		}
	}

	/**
	 * Reports a check whose attempts did not return a usable result.
	 */
	static final class Unavailable extends RuntimeException
	{
		private static final long serialVersionUID = 1L;

		/**
		 * Creates a failure.
		 *
		 * @param check the check that did not finish
		 */
		Unavailable(String check)
		{
			super(check + " did not produce a valid result after " + ATTEMPTS + " attempts.");
		}
	}
}
