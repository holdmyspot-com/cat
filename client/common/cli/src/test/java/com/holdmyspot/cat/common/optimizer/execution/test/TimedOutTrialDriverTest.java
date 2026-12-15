package com.holdmyspot.cat.common.optimizer.execution.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.optimizer.campaign.Campaign;
import com.holdmyspot.cat.common.optimizer.campaign.Failure;
import com.holdmyspot.cat.common.optimizer.campaign.TrialFailureClass;
import com.holdmyspot.cat.common.optimizer.campaign.TrialKey;
import com.holdmyspot.cat.common.optimizer.campaign.Verdict;
import com.holdmyspot.cat.common.optimizer.campaign.test.Builder;
import com.holdmyspot.cat.common.optimizer.contract.Assertion;
import com.holdmyspot.cat.common.optimizer.contract.AssertionKind;
import com.holdmyspot.cat.common.optimizer.contract.Contract;
import com.holdmyspot.cat.common.optimizer.contract.MappedAssertion;
import com.holdmyspot.cat.common.optimizer.contract.PromptTest;
import com.holdmyspot.cat.common.optimizer.contract.Requirement;
import com.holdmyspot.cat.common.optimizer.contract.TestCase;
import com.holdmyspot.cat.common.optimizer.contract.test.ContractFixtures;
import com.holdmyspot.cat.common.optimizer.execution.Driver;
import com.holdmyspot.cat.common.optimizer.port.SessionResult;
import com.holdmyspot.cat.common.optimizer.port.SessionRole;
import com.holdmyspot.cat.common.optimizer.port.test.FakeSessionPort.FakeSession;
import com.holdmyspot.cat.common.optimizer.store.TrialRecord;
import org.testng.annotations.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.util.List;
import java.util.Map;

/**
 * Tests how {@link Driver} consumes a trial session that CAT stopped at its time limit. The session port supplies the
 * result that {@link SessionResult.Completed} defines for such a trial; these tests do not run or stop a session.
 */
public final class TimedOutTrialDriverTest
{
	/**
	 * The fixture test whose case assignments provide both development and held-out parts.
	 */
	private static final String TEST = "formatting";
	/**
	 * The mapped assertion that a reply could satisfy if the trial were evaluated.
	 */
	private static final String FIRST_REPLY = "first_reply";

	/**
	 * Creates the test fixture.
	 */
	public TimedOutTrialDriverTest()
	{
	}

	/**
	 * A trial that reached its time limit is recorded once as a failure that names the time limit, even though the
	 * reply that it gave before the limit would satisfy its assertion. It is neither retried as an infrastructure
	 * attempt nor evaluated.
	 *
	 * @throws IOException if the fixture cannot be used
	 */
	@Test
	public void timedOutTrialFailsWithoutRetry() throws IOException
	{
		// Requirement: R-I178
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			DriverHarness harness = new DriverHarness(cleanup.add(Files.createTempDirectory("timed-out-driver")),
				new Builder().confirmed(contract(), 1).working(1).readyBaseline().
					development(TEST, 10, 0).window(1).build());
			harness.trials(_ -> timedOutResult(harness));
			harness.classifiers(_ -> harness.classified(TrialFailureClass.BLOCKING));
			TrialKey key;
			try (Driver driver = harness.open())
			{
				Campaign assigned = harness.runUntil(driver, state -> !state.trials().isEmpty());
				key = assigned.trials().getFirst().key();
				harness.runUntil(driver, () -> !harness.promptAuthor().briefs().isEmpty());
			}

			TrialRecord record = harness.store().readRecord(DriverHarness.CAMPAIGN, key).orElseThrow();
			requireThat(record.infrastructureAttempts(), "infrastructureAttempts").isEmpty();
			requireThat(record.sessions().size(), "finishedSessions").isEqualTo(1);
			requireThat(record.outcome().verdict(), "verdict").isEqualTo(Verdict.FAIL);
			requireThat(record.outcome().evaluator(), "evaluator").isEmpty();
			requireThat(record.outcome().rationale(), "rationale").startsWith("Time limit:").
				contains("time limit").contains("turn 2 of 2");
			Failure failure = harness.promptAuthor().briefs().getFirst().developmentFailures().getFirst();
			requireThat(failure.rationale(), "failureRationale").startsWith("Time limit:");
			List<FakeSession> evaluators = harness.sessions().sessions().stream().
				filter(session -> session.request().role() == SessionRole.EVALUATOR).toList();
			requireThat(evaluators, "evaluatorSessions").isEmpty();
		}
	}

	/**
	 * Returns one two-turn test whose mapped assertion inspects only turn one.
	 *
	 * @return the fully tool-decided contract
	 */
	private static Contract contract()
	{
		Contract fixture = ContractFixtures.contract();
		PromptTest original = fixture.findTest(TEST).orElseThrow();
		Requirement requirement = new Requirement(FIRST_REPLY, "The first reply is pass.", Requirement.GOAL,
			null, List.of("reply_not_exact"));
		List<TestCase> cases = original.testCases().stream().map(testCase -> new TestCase(testCase.values(),
			"The first reply is pass for the input " + testCase.describedValues() + ".")).toList();
		PromptTest test = new PromptTest(original.id(), original.riskRank(), List.of(requirement.id()), List.of(),
			"The user asks for a fixed first reply before a follow-up.",
			List.of("Reply pass in {{tone}} style.", "Now address {{audience}} reader."), original.timeLimit(),
			"The first reply is pass; no assertion depends on the follow-up.", List.of(), original.variables(),
			List.of(), cases, List.of(new MappedAssertion(new Assertion(FIRST_REPLY, AssertionKind.EFFECT,
				"exact-text turn=1 pass", "The first reply is pass."), requirement.id())), List.of(), List.of());
		List<Requirement> requirements = List.of(requirement);
		List<PromptTest> tests = List.of(test);
		return new Contract(requirements, tests, ContractFixtures.profiles(requirements, tests), fixture.evaluator(),
			fixture.limitations(), fixture.minimumPassRate(), fixture.salt());
	}

	/**
	 * Supplies the result of a trial whose second turn reached the time limit after its first reply, which would
	 * satisfy the assertion.
	 *
	 * @param harness the test's session and evidence fixture
	 * @return the completed result with the time limit set
	 */
	private static SessionResult.Completed timedOutResult(DriverHarness harness)
	{
		SessionResult.Completed completed = harness.completed("pass", DriverHarness.MODEL);
		return new SessionResult.Completed(completed.transcript(), completed.responses(), completed.effects(),
			completed.initialProject(), completed.model(), completed.reasoning(), completed.usage(), completed.windows(),
			completed.promptSources(), completed.toolCalls(), 2, false, Map.of(), true);
	}
}
