package com.holdmyspot.cat.common.optimizer.proposal.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.optimizer.contract.Assertion;
import com.holdmyspot.cat.common.optimizer.contract.AssertionKind;
import com.holdmyspot.cat.common.optimizer.contract.EvidenceScope;
import com.holdmyspot.cat.common.optimizer.contract.AssertionEvaluatorProfile;
import com.holdmyspot.cat.common.optimizer.contract.EvaluatedAssertion;
import com.holdmyspot.cat.common.optimizer.contract.MappedAssertion;
import com.holdmyspot.cat.common.optimizer.contract.OnToolFailure;
import com.holdmyspot.cat.common.optimizer.contract.Part;
import com.holdmyspot.cat.common.optimizer.contract.PromptTest;
import com.holdmyspot.cat.common.optimizer.contract.PromptTestFiles;
import com.holdmyspot.cat.common.optimizer.contract.Requirement;
import com.holdmyspot.cat.common.optimizer.contract.RiskRank;
import com.holdmyspot.cat.common.optimizer.contract.Scenario;
import com.holdmyspot.cat.common.optimizer.contract.TestCase;
import com.holdmyspot.cat.common.optimizer.contract.TrialProfile;
import com.holdmyspot.cat.common.optimizer.contract.VariableDeclaration;
import com.holdmyspot.cat.common.optimizer.contract.test.ContractFixtures;
import com.holdmyspot.cat.common.optimizer.execution.AssertionLint.Finding;
import com.holdmyspot.cat.common.optimizer.execution.AssertionLint.ProblemType;
import com.holdmyspot.cat.common.optimizer.execution.AssertionVerdict;
import com.holdmyspot.cat.common.optimizer.execution.prompt.EvaluatorPrompt;
import com.holdmyspot.cat.common.optimizer.inventory.FileContent;
import com.holdmyspot.cat.common.optimizer.inventory.Sha256;
import com.holdmyspot.cat.common.optimizer.port.FollowUp;
import com.holdmyspot.cat.common.optimizer.port.SessionRequest;
import com.holdmyspot.cat.common.optimizer.port.SessionResult;
import com.holdmyspot.cat.common.optimizer.port.SessionRole;
import com.holdmyspot.cat.common.optimizer.proposal.AssertionChecks.Disposition;
import com.holdmyspot.cat.common.optimizer.proposal.AssertionChecks.ExampleResult;
import com.holdmyspot.cat.common.optimizer.proposal.AssertionChecks.EvaluatedExample;
import com.holdmyspot.cat.common.optimizer.proposal.AssertionChecks.PreparedExample;
import com.holdmyspot.cat.common.optimizer.proposal.AssertionExampleCheck;
import com.holdmyspot.cat.common.optimizer.proposal.EvaluatorTemplate;
import com.holdmyspot.cat.common.optimizer.proposal.EvaluatedAssertionChecks;
import com.holdmyspot.cat.common.optimizer.store.test.InMemoryCampaignStore;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Tests proposal assertion checks with a model-free evaluator callback.
 */
public final class EvaluatedAssertionChecksTest
{
	private static final String CAMPAIGN = "campaign";
	private static final String ASSERTION_ID = "clear_subject";
	private static final String TEST_ID = "report";
	private static final String EXAMPLE_ID = "fail_missing";
	private static final String EXPECTED_OUTCOME = "The private Budget report is complete.";
	private static final String REPLY = "The reply omits Budget.";
	private static final String RATIONALE = "The evaluator found the subject clear.";
	private static final Sha256 EXAMPLE_KEY = Sha256.of("example".getBytes(UTF_8));
	private static final Sha256 LINT_KEY = Sha256.of("review".getBytes(UTF_8));
	private static final Requirement REQUIREMENT = new Requirement("clarity", "Report the requested subject.",
		"AGENTS.md", null, List.of("unclear"));
	private static final Map<String, Requirement> REQUIREMENTS = Map.of(REQUIREMENT.id(), REQUIREMENT);
	private static final MappedAssertion RESPONSE = new MappedAssertion(new Assertion(ASSERTION_ID,
		AssertionKind.EFFECT, null, OnToolFailure.FAIL,
		"The reply identifies the subject and gives this outcome. {{expected_outcome}}", "Meaning needs an evaluator.",
		EvidenceScope.RESPONSE), REQUIREMENT.id());
	private static final MappedAssertion ACTIONS = new MappedAssertion(new Assertion(ASSERTION_ID,
		AssertionKind.EFFECT, null, OnToolFailure.FAIL, "The report contains the requested subject.",
		"Meaning needs an evaluator.", EvidenceScope.ACTIONS), REQUIREMENT.id());
	private static final MappedAssertion MECHANICAL = new MappedAssertion(new Assertion("exact",
		AssertionKind.EFFECT, "exact-text Yes.", "The reply says Yes."), REQUIREMENT.id());
	private static final TestCase CASE = ContractFixtures.testCase(EXPECTED_OUTCOME, "complete",
		Map.of("subject", "Budget"));
	private static final String PASS = """
		{"assertions":[{"id":"clear_subject","verdict":"pass","behavior":null,
		"rationale":"The evaluator found the subject clear."}]}
		""";
	private static final String FINDING = """
		{"reviews":[{"assertion_id":"clear_subject","problem_type":"response_depends_on_actions",
		"rationale":"Project evidence is needed.","tool":null}]}
		""";
	private static final String EMPTY_REVIEW = "{\"reviews\":[]}";
	private static final String NO_FINDING = """
		{"reviews":[{"assertion_id":"clear_subject","problem_type":"no_finding","rationale":"The scope fits.","tool":null}]}
		""";
	private final JsonMapper json = JsonMapper.builder().build();
	private final AssertionEvaluatorProfile profile = new EvaluatorTemplate(json, new TrialProfile("frozen-evaluator",
		"high")).
		profile("Check the required subject.", "Pass only when the evidence supports the assertion.");

	/**
	 * Creates the test.
	 */
	public EvaluatedAssertionChecksTest()
	{
	}

	/**
	 * Runs one held-out example, persists the rendered reply and returned verdict, and reuses that result.
	 *
	 * @throws IOException if the example cannot be prepared or read
	 * @throws InterruptedException if the check is interrupted
	 */
	@Test
	public void recordsAndReusesTheExample() throws IOException, InterruptedException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("evaluated-assertion-checks"));
			Path project = Files.createDirectory(root.resolve("project"));
			Path scratch = Files.createDirectory(root.resolve("scratch"));
			PreparedExample prepared = prepare(test(List.of(RESPONSE)), project);
			EvaluatedExample example = selected(prepared);
			InMemoryCampaignStore store = new InMemoryCampaignStore();
			AtomicInteger requests = new AtomicInteger();
			EvaluatedAssertionChecks checks = new EvaluatedAssertionChecks(json, new EvaluatorPrompt(json, root), store,
				CAMPAIGN, request ->
				{
					requests.incrementAndGet();
					assertHeldOut(request);
					requireThat(request.readOnly(), "readOnly").isEmpty();
					requireThat(request.turns().getFirst(), "turn").contains("Find Budget.").contains(REPLY).
						contains("The reply identifies the subject and gives this outcome. " + EXPECTED_OUTCOME).
						doesNotContain(EXAMPLE_ID).doesNotContain("Report activity");
					return completed(PASS);
				});

			ExampleResult result = checks.example(EXAMPLE_KEY, profile, prepared, example, project, scratch).
				orElseThrow();
			requireThat(result.verdict(), "verdict").isEqualTo(new AssertionVerdict(ASSERTION_ID, null, RATIONALE));
			requireThat(result.disposition(), "disposition").isEqualTo(Disposition.REFUSAL);
			ObjectNode stored = store.readAssertionCheck(CAMPAIGN, EXAMPLE_KEY).orElseThrow();
			requireThat(stored.toString(), "stored").contains(REPLY).contains(EXPECTED_OUTCOME).contains(RATIONALE);
			requireThat(checks.example(EXAMPLE_KEY, profile, prepared, example, project, scratch), "reused").
				isEqualTo(Optional.of(result));
			requireThat(requests.get(), "requests").isEqualTo(1);
		}
	}

	/**
	 * Persists the action evidence of the filled example with no dependency on its temporary copies.
	 *
	 * @throws IOException if the example cannot be prepared or read
	 * @throws InterruptedException if the check is interrupted
	 */
	@Test
	public void retainsFilledActionEvidence() throws IOException, InterruptedException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("evaluated-assertion-checks"));
			Path project = Files.createDirectory(root.resolve("project"));
			Path scratch = Files.createDirectory(root.resolve("scratch"));
			PreparedExample prepared = prepare(test(List.of(ACTIONS)), project);
			InMemoryCampaignStore store = new InMemoryCampaignStore();
			EvaluatedAssertionChecks checks = new EvaluatedAssertionChecks(json, new EvaluatorPrompt(json, root), store,
				CAMPAIGN, request ->
				{
					assertHeldOut(request);
					requireThat(request.evidencePrompt().orElseThrow().transcript(), "activity").isRegularFile();
					requireThat(Files.readString(scratch.resolve("project").resolve("Budget.txt")), "project").
						isEqualTo("Filled report for Budget.");
					return completed(PASS);
				});

			requireThat(checks.example(EXAMPLE_KEY, profile, prepared, selected(prepared), project, scratch).
				isPresent(), "result").isTrue();
			ObjectNode stored = store.readAssertionCheck(CAMPAIGN, EXAMPLE_KEY).orElseThrow();
			requireThat(stored.toString(), "stored").contains("Report activity for Budget.").contains("Budget.txt").
				contains(RATIONALE).doesNotContain(scratch.toString());
		}
	}

	/**
	 * Runs one lint with no case or evidence access, retaining a complete lint even if it has no findings.
	 *
	 * @param output the complete evaluator result
	 * @param findings the findings that result represents
	 * @throws IOException if the lint cannot be read or written
	 * @throws InterruptedException if the check is interrupted
	 */
	@Test(dataProvider = "completeReviews")
	public void recordsAndReusesTheReview(String output, List<Finding> findings)
		throws IOException, InterruptedException
	{
		Path directory = Path.of("evaluator");
		InMemoryCampaignStore store = new InMemoryCampaignStore();
		AtomicInteger requests = new AtomicInteger();
		EvaluatedAssertionChecks checks = new EvaluatedAssertionChecks(json, new EvaluatorPrompt(json, directory), store,
			CAMPAIGN, request ->
			{
				requests.incrementAndGet();
				assertHeldOut(request);
				requireThat(request.readOnly(), "readOnly").isEmpty();
				requireThat(request.turns().getFirst(), "turn").contains(MECHANICAL.assertion().tool()).
					contains(REQUIREMENT.description()).doesNotContain(EXPECTED_OUTCOME).doesNotContain(REPLY).
					doesNotContain(EXAMPLE_ID);
				return completed(output);
			});
		PromptTest test = test(List.of(RESPONSE, MECHANICAL));

		requireThat(checks.lint(LINT_KEY, profile, test, REQUIREMENTS, directory), "findings").
			isEqualTo(Optional.of(findings));
		requireThat(store.readAssertionCheck(CAMPAIGN, LINT_KEY).isPresent(), "recorded").isTrue();
		requireThat(checks.lint(LINT_KEY, profile, test, REQUIREMENTS, directory), "reused").
			isEqualTo(Optional.of(findings));
		requireThat(requests.get(), "requests").isEqualTo(1);
	}

	/**
	 * Returns the valid result with a refusal and the valid empty lint.
	 *
	 * @return the lint cases
	 */
	@DataProvider
	public static Object[][] completeReviews()
	{
		return new Object[][]
			{
				{FINDING, List.of(new Finding(ASSERTION_ID, ProblemType.RESPONSE_DEPENDS_ON_ACTIONS,
					"Project evidence is needed.", null))},
				{NO_FINDING, List.of()}
			};
	}

	/**
	 * Skips lints for tests consisting of mechanical assertions.
	 *
	 * @throws IOException if the lint record cannot be read
	 * @throws InterruptedException if the check is interrupted
	 */
	@Test
	public void skipsMechanicalOnlyReview() throws IOException, InterruptedException
	{
		Path directory = Path.of("evaluator");
		InMemoryCampaignStore store = new InMemoryCampaignStore();
		EvaluatedAssertionChecks checks = new EvaluatedAssertionChecks(json, new EvaluatorPrompt(json, directory), store,
			CAMPAIGN, _ ->
			{
				throw new AssertionError("The mechanical test cannot start an evaluator session");
			});

		requireThat(checks.lint(LINT_KEY, profile, test(List.of(MECHANICAL)), REQUIREMENTS, directory), "result").
			isEqualTo(Optional.of(List.of()));
		requireThat(store.readAssertionCheck(CAMPAIGN, LINT_KEY).isEmpty(), "unrecorded").isTrue();
	}

	/**
	 * Leaves no record for a failure, interruption, malformed response, or response without a complete result.
	 *
	 * @param description what made the result incomplete
	 * @param response the incomplete model-free result
	 * @throws IOException if the example or a record cannot be read
	 * @throws InterruptedException if the check is interrupted
	 */
	@Test(dataProvider = "incompleteResults")
	public void leavesIncompleteResultsUnrecorded(String description, SessionResult response)
		throws IOException, InterruptedException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("evaluated-assertion-checks"));
			Path project = Files.createDirectory(root.resolve("project"));
			Path scratch = Files.createDirectory(root.resolve("scratch"));
			PromptTest test = test(List.of(RESPONSE));
			PreparedExample prepared = prepare(test, project);
			InMemoryCampaignStore store = new InMemoryCampaignStore();
			AtomicInteger requests = new AtomicInteger();
			EvaluatedAssertionChecks checks = new EvaluatedAssertionChecks(json, new EvaluatorPrompt(json, root), store,
				CAMPAIGN, _ ->
				{
					requests.incrementAndGet();
					return response;
				});

			requireThat(checks.example(EXAMPLE_KEY, profile, prepared, selected(prepared), project, scratch).
				isEmpty(), "incompleteExample").withContext(description, "result").isTrue();
			requireThat(checks.lint(LINT_KEY, profile, test, REQUIREMENTS, root).isEmpty(), "incompleteReview").
				withContext(description, "result").isTrue();
			requireThat(requests.get(), "attempts").isEqualTo(2);
			requireThat(store.readAssertionCheck(CAMPAIGN, EXAMPLE_KEY).isEmpty(), "exampleUnrecorded").isTrue();
			requireThat(store.readAssertionCheck(CAMPAIGN, LINT_KEY).isEmpty(), "reviewUnrecorded").isTrue();
		}
	}

	/**
	 * Returns representative unsuccessful evaluator results.
	 *
	 * @return the incomplete result cases
	 */
	@DataProvider
	public static Object[][] incompleteResults()
	{
		return new Object[][]
			{
				{"runner failure", new SessionResult.Failed("failed", List.of())},
				{"interruption", new SessionResult.Interrupted(List.of())},
				{"malformed response", completed("not JSON")},
				{"absent verdict", completed("{\"assertions\":[],\"reviews\":[]}")},
				{"ended early", new SessionResult.Completed(Path.of("transcript"), List.of(List.of(PASS)),
					Path.of("effects"), Path.of("initial"), null, null, null, List.of(), "none", List.of(), 2, true,
					Map.of())}
			};
	}

	/**
	 * Gives an invalid lint one correction turn in the same session, and keeps the corrected lint.
	 *
	 * @throws IOException if the lint cannot be read or written
	 * @throws InterruptedException if the check is interrupted
	 */
	@Test
	public void correctsAnInvalidReviewInTheSameSession() throws IOException, InterruptedException
	{
		// Requirement: R-L38
		Path directory = Path.of("evaluator");
		InMemoryCampaignStore store = new InMemoryCampaignStore();
		AtomicInteger requests = new AtomicInteger();
		List<String> corrections = new CopyOnWriteArrayList<>();
		EvaluatedAssertionChecks checks = new EvaluatedAssertionChecks(json, new EvaluatorPrompt(json, directory), store,
			CAMPAIGN, request ->
			{
				requests.incrementAndGet();
				return answered(request, corrections, EMPTY_REVIEW, NO_FINDING);
			});

		requireThat(checks.lint(LINT_KEY, profile, test(List.of(RESPONSE)), REQUIREMENTS, directory), "findings").
			isEqualTo(Optional.of(List.of()));
		requireThat(requests.get(), "sessions").isEqualTo(1);
		requireThat(corrections.size(), "correctionTurns").isEqualTo(1);
		requireThat(corrections.getFirst(), "correction").contains("Assertion `clear_subject` has no row.").
			doesNotContain("{{");
		requireThat(store.readAssertionCheck(CAMPAIGN, LINT_KEY).isPresent(), "recorded").isTrue();
	}

	/**
	 * Treats a lint that is still invalid after its correction turn as unfinished, so that the caller's fresh-session
	 * attempts apply.
	 *
	 * @throws IOException if the lint cannot be read or written
	 * @throws InterruptedException if the check is interrupted
	 */
	@Test
	public void leavesAnUncorrectedReviewUnrecorded() throws IOException, InterruptedException
	{
		// Requirement: R-L38
		Path directory = Path.of("evaluator");
		InMemoryCampaignStore store = new InMemoryCampaignStore();
		AtomicInteger requests = new AtomicInteger();
		List<String> corrections = new CopyOnWriteArrayList<>();
		EvaluatedAssertionChecks checks = new EvaluatedAssertionChecks(json, new EvaluatorPrompt(json, directory), store,
			CAMPAIGN, request ->
			{
				requests.incrementAndGet();
				return answered(request, corrections, EMPTY_REVIEW, EMPTY_REVIEW);
			});

		requireThat(checks.lint(LINT_KEY, profile, test(List.of(RESPONSE)), REQUIREMENTS, directory).isEmpty(),
			"unfinished").isTrue();
		requireThat(requests.get(), "sessions").isEqualTo(1);
		requireThat(corrections.size(), "correctionTurns").isEqualTo(1);
		requireThat(store.readAssertionCheck(CAMPAIGN, LINT_KEY).isEmpty(), "unrecorded").isTrue();
	}

	/**
	 * Sends no correction turn after a valid lint.
	 *
	 * @throws IOException if the lint cannot be read or written
	 * @throws InterruptedException if the check is interrupted
	 */
	@Test
	public void sendsNoCorrectionAfterAValidReview() throws IOException, InterruptedException
	{
		// Requirement: R-L38
		Path directory = Path.of("evaluator");
		List<String> corrections = new CopyOnWriteArrayList<>();
		EvaluatedAssertionChecks checks = new EvaluatedAssertionChecks(json, new EvaluatorPrompt(json, directory),
			new InMemoryCampaignStore(), CAMPAIGN, request -> answered(request, corrections, NO_FINDING, NO_FINDING));

		requireThat(checks.lint(LINT_KEY, profile, test(List.of(RESPONSE)), REQUIREMENTS, directory).isPresent(),
			"finished").isTrue();
		requireThat(corrections, "correctionTurns").isEmpty();
	}

	/**
	 * Gives an invalid example verdict one correction turn in the same session, and keeps the corrected verdict.
	 *
	 * @throws IOException if the example cannot be prepared or read
	 * @throws InterruptedException if the check is interrupted
	 */
	@Test
	public void correctsAnInvalidExampleInTheSameSession() throws IOException, InterruptedException
	{
		// Requirement: R-L38
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("evaluated-assertion-checks"));
			Path project = Files.createDirectory(root.resolve("project"));
			Path scratch = Files.createDirectory(root.resolve("scratch"));
			PreparedExample prepared = prepare(test(List.of(RESPONSE)), project);
			InMemoryCampaignStore store = new InMemoryCampaignStore();
			AtomicInteger requests = new AtomicInteger();
			List<String> corrections = new CopyOnWriteArrayList<>();
			EvaluatedAssertionChecks checks = new EvaluatedAssertionChecks(json, new EvaluatorPrompt(json, root), store,
				CAMPAIGN, request ->
				{
					requests.incrementAndGet();
					return answered(request, corrections, "not JSON", PASS);
				});

			ExampleResult result = checks.example(EXAMPLE_KEY, profile, prepared, selected(prepared), project, scratch).
				orElseThrow();
			requireThat(result.verdict(), "verdict").isEqualTo(new AssertionVerdict(ASSERTION_ID, null, RATIONALE));
			requireThat(requests.get(), "sessions").isEqualTo(1);
			requireThat(corrections.size(), "correctionTurns").isEqualTo(1);
			requireThat(corrections.getFirst(), "correction").contains("not exactly one JSON object").
				doesNotContain("{{");
			requireThat(store.readAssertionCheck(CAMPAIGN, EXAMPLE_KEY).isPresent(), "recorded").isTrue();
		}
	}

	/**
	 * Treats an example verdict that is still invalid after its correction turn as unfinished, and sends no correction
	 * after a valid verdict.
	 *
	 * @throws IOException if the example cannot be prepared or read
	 * @throws InterruptedException if the check is interrupted
	 */
	@Test
	public void leavesAnUncorrectedExampleUnrecorded() throws IOException, InterruptedException
	{
		// Requirement: R-L38
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("evaluated-assertion-checks"));
			Path project = Files.createDirectory(root.resolve("project"));
			Path scratch = Files.createDirectory(root.resolve("scratch"));
			PreparedExample prepared = prepare(test(List.of(RESPONSE)), project);
			InMemoryCampaignStore store = new InMemoryCampaignStore();
			List<String> corrections = new CopyOnWriteArrayList<>();
			AtomicInteger requests = new AtomicInteger();
			EvaluatedAssertionChecks checks = new EvaluatedAssertionChecks(json, new EvaluatorPrompt(json, root), store,
				CAMPAIGN, request ->
				{
					requests.incrementAndGet();
					return answered(request, corrections, "not JSON", "{\"assertions\":[]}");
				});

			requireThat(checks.example(EXAMPLE_KEY, profile, prepared, selected(prepared), project, scratch).isEmpty(),
				"unfinished").isTrue();
			requireThat(requests.get(), "sessions").isEqualTo(1);
			requireThat(corrections.size(), "correctionTurns").isEqualTo(1);
			requireThat(store.readAssertionCheck(CAMPAIGN, EXAMPLE_KEY).isEmpty(), "unrecorded").isTrue();

			List<String> none = new CopyOnWriteArrayList<>();
			Path fresh = Files.createDirectory(root.resolve("fresh"));
			EvaluatedAssertionChecks valid = new EvaluatedAssertionChecks(json, new EvaluatorPrompt(json, root),
				new InMemoryCampaignStore(), CAMPAIGN, request -> answered(request, none, PASS, PASS));
			requireThat(valid.example(EXAMPLE_KEY, profile, prepared, selected(prepared), project, fresh).isPresent(),
				"finished").isTrue();
			requireThat(none, "correctionTurns").isEmpty();
		}
	}

	/**
	 * Answers a request as a session does: it replies to the first turn, and then to the turn that the request's
	 * follow-up chooses, if any.
	 *
	 * @param request the evaluator request
	 * @param corrections receives each turn that the follow-up chose
	 * @param first the reply to the request's turn
	 * @param second the reply to the correction turn
	 * @return the session's result
	 */
	private static SessionResult answered(SessionRequest request, List<String> corrections, String first,
		String second)
	{
		SessionResult.Completed result = completed(first);
		Optional<FollowUp> followUp = request.followUp();
		if (followUp.isEmpty())
			return result;
		Optional<String> turn = followUp.get().next(result);
		if (turn.isEmpty())
			return result;
		corrections.add(turn.get());
		return new SessionResult.Completed(Path.of("transcript"), List.of(List.of(first), List.of(second)),
			Path.of("effects"), Path.of("initial"), null, null, null, List.of(), "none", List.of());
	}

	/**
	 * Checks the identity of the evaluator request.
	 *
	 * @param request the dispatched request
	 */
	private void assertHeldOut(SessionRequest request)
	{
		requireThat(request.role(), "role").isEqualTo(SessionRole.EVALUATOR);
		requireThat(request.part(), "part").isEqualTo(Part.HELD_OUT);
		requireThat(request.profile(), "profile").isEqualTo(profile.profile());
	}

	/**
	 * Gives the evaluator one response as though a session finished.
	 *
	 * @param response the final reply
	 * @return the completed result
	 */
	private static SessionResult.Completed completed(String response)
	{
		return new SessionResult.Completed(Path.of("transcript"), List.of(List.of(response)), Path.of("effects"),
			Path.of("initial"), null, null, null, List.of(), "none", List.of());
	}

	/**
	 * Creates the prompt test whose designated example an evaluator will check.
	 *
	 * @param assertions the test's declared assertions
	 * @return the test
	 */
	private static PromptTest test(List<MappedAssertion> assertions)
	{
		String example = ASSERTION_ID + "/" + EXAMPLE_ID;
		String activity = """
			{"format_version":1,"entries":[],"received":["Report activity for {{subject}}."]}
			""";
		PromptTest.Draft draft = new PromptTest.Draft(Path.of(TEST_ID), "Read the report.", Map.of(),
			Map.of(example + "/replies.json", new FileContent("[[\"The reply omits {{subject}}.\"]]".getBytes(UTF_8)),
				example + "/activity.json", new FileContent(activity.getBytes(UTF_8)),
				example + "/project/{{subject}}.txt", new FileContent("Filled report for {{subject}}.".getBytes(UTF_8))),
			Set.of(ASSERTION_ID, example, example + "/project"));
		return new PromptTest(TEST_ID, new RiskRank(2), List.of(REQUIREMENT.id()), List.of(),
			"The user asks about a report.", List.of("Find {{subject}}."), Duration.ofMinutes(1),
			"Report the requested subject.", List.of(), List.of(new VariableDeclaration("subject", "The subject.")),
			List.of(), List.of(CASE), assertions, List.of(), List.of(), Optional.of(draft));
	}

	/**
	 * Prepares the only case that fills the example.
	 *
	 * @param test the test that owns the example
	 * @param project the project directory
	 * @return the example bound to its case
	 */
	private static PreparedExample prepare(PromptTest test, Path project)
	{
		Scenario scenario = new Scenario(test.variables(), test.turns(),
			test.assertions().stream().map(MappedAssertion::assertion).toList());
		PromptTestFiles files = new PromptTestFiles(project, project, scenario, List.of(), Map.of(), Map.of(),
			List.of(CASE));
		AssertionExampleCheck check = new AssertionExampleCheck(TEST_ID, ASSERTION_ID, EXAMPLE_ID, null, false);
		return new PreparedExample(check, test, CASE, 1, files, Set.of());
	}

	/**
	 * Binds the prepared example to the one evaluated assertion.
	 *
	 * @param prepared the example bound to its case
	 * @return the selected assertion and example
	 */
	private static EvaluatedExample selected(PreparedExample prepared)
	{
		Assertion assertion = prepared.test().assertions().getFirst().assertion();
		return new EvaluatedExample(prepared.test(), new EvaluatedAssertion(assertion, REQUIREMENT), prepared.check());
	}
}
