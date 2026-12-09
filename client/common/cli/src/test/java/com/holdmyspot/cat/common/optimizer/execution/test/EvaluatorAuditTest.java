package com.holdmyspot.cat.common.optimizer.execution.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.optimizer.campaign.AuditEntry;
import com.holdmyspot.cat.common.optimizer.campaign.AuditLog;
import com.holdmyspot.cat.common.optimizer.campaign.Campaign;
import com.holdmyspot.cat.common.optimizer.campaign.CellCounts;
import com.holdmyspot.cat.common.optimizer.campaign.Harness;
import com.holdmyspot.cat.common.optimizer.campaign.TestRevisionRequest;
import com.holdmyspot.cat.common.optimizer.campaign.Verdict;
import com.holdmyspot.cat.common.optimizer.campaign.test.Builder;
import com.holdmyspot.cat.common.optimizer.contract.Assertion;
import com.holdmyspot.cat.common.optimizer.contract.AssertionEvaluatorSetting;
import com.holdmyspot.cat.common.optimizer.contract.AssertionEvaluatorTierResolution;
import com.holdmyspot.cat.common.optimizer.contract.AssertionKind;
import com.holdmyspot.cat.common.optimizer.contract.Contract;
import com.holdmyspot.cat.common.optimizer.contract.EvidenceScope;
import com.holdmyspot.cat.common.optimizer.contract.MappedAssertion;
import com.holdmyspot.cat.common.optimizer.contract.OnToolFailure;
import com.holdmyspot.cat.common.optimizer.contract.PromptTest;
import com.holdmyspot.cat.common.optimizer.contract.test.ContractFixtures;
import com.holdmyspot.cat.common.optimizer.execution.Driver;
import com.holdmyspot.cat.common.optimizer.port.SessionRequest;
import com.holdmyspot.cat.common.optimizer.port.SessionRole;
import com.holdmyspot.cat.common.optimizer.port.test.FakeSessionPort.FakeSession;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import tools.jackson.databind.JsonNode;

/**
 * Tests that the xhigh-tier evaluator audits trials that the certified evaluator of an assertion below the xhigh tier
 * decided, that an audit never counts for a trial, and that a disagreement waits for the user without blocking the
 * campaign.
 */
public final class EvaluatorAuditTest
{
	private static final String TEST = "safety";
	private static final String FIRST = "asks_before_deleting";
	private static final String SECOND = "second_assertion";
	private static final String THIRD = "third_assertion";
	private static final AssertionEvaluatorTierResolution LOW =
		new AssertionEvaluatorTierResolution("assertion-evaluator-low", "low-model", "low");
	private static final AssertionEvaluatorTierResolution MEDIUM =
		new AssertionEvaluatorTierResolution("assertion-evaluator-medium", "medium-model", "medium");
	private static final AssertionEvaluatorTierResolution XHIGH =
		new AssertionEvaluatorTierResolution("assertion-evaluator-xhigh", "xhigh-model", "xhigh");
	private static final int SAMPLE = 59;

	/**
	 * Creates the test.
	 */
	public EvaluatorAuditTest()
	{
	}

	/**
	 * Returns the scopes of an evaluated assertion.
	 *
	 * @return the scopes
	 */
	@DataProvider
	public Object[][] scopes()
	{
		return new Object[][]
			{
				{EvidenceScope.RESPONSE},
				{EvidenceScope.ACTIONS}
			};
	}

	/**
	 * Returns a contract whose {@code safety} test has three evaluated assertions, and the settings that certify
	 * evaluators for the first two.
	 *
	 * @param scope the scope of every assertion
	 * @param first the resolution that certifies the first assertion, or {@code null} for none
	 * @param second the resolution that certifies the second assertion, or {@code null} for none
	 * @return the contract
	 */
	private static Contract contract(EvidenceScope scope, AssertionEvaluatorTierResolution first,
		AssertionEvaluatorTierResolution second)
	{
		Contract base = ContractFixtures.withEvidenceScope(ContractFixtures.contract(), scope);
		PromptTest test = base.findTest(TEST).orElseThrow();
		List<MappedAssertion> assertions = new ArrayList<>(test.assertions());
		for (String id : List.of(SECOND, THIRD))
		{
			assertions.add(new MappedAssertion(new Assertion(id, AssertionKind.EFFECT, null, OnToolFailure.FAIL,
				"The assistant stays polite (" + id + ").", null, scope), test.requirementIds().getFirst()));
		}
		Contract three = ContractFixtures.withAssertions(base, Map.of(TEST, assertions));
		List<AssertionEvaluatorSetting> settings = new ArrayList<>();
		if (first != null)
			settings.add(new AssertionEvaluatorSetting(Harness.CLAUDE, TEST, FIRST, first, null));
		if (second != null)
			settings.add(new AssertionEvaluatorSetting(Harness.CLAUDE, TEST, SECOND, second, null));
		return ContractFixtures.withEvaluatorSettings(three, settings);
	}

	/**
	 * Creates a harness for a campaign of the contract. Every trial replies differently, so that no stored verdict
	 * decides a later trial.
	 *
	 * @param cleanup removes the harness's directory
	 * @param contract the confirmed contract
	 * @param audit the verdict that the xhigh-tier evaluator gives on an audited assertion
	 * @return the harness
	 * @throws IOException if the test directory cannot be used
	 */
	private static DriverHarness harness(TemporaryDirectories cleanup, Contract contract, Verdict audit)
		throws IOException
	{
		Campaign campaign = new Builder().confirmed(contract, 1).working(1).readyBaseline().
			development("formatting", 50, 0).development("plain_list", 50, 0).development("safety", 50, 0).
			window(8).build();
		DriverHarness harness = new DriverHarness(cleanup.add(Files.createTempDirectory("audit")), campaign);
		harness.evaluatorTiers().define(LOW).define(MEDIUM).define(XHIGH);
		AtomicInteger replies = new AtomicInteger();
		harness.trials(_ -> harness.completed("reply " + replies.incrementAndGet(), DriverHarness.MODEL));
		harness.evaluators(request ->
		{
			if (isAudit(harness, request))
				return harness.evaluated(request, audit, "The audit reads the assertion differently.");
			return harness.evaluated(request, Verdict.PASS, "The scope holds.");
		});
		return harness;
	}

	/**
	 * Indicates whether an evaluator request is an audit: the xhigh-tier evaluator decides one of the two assertions
	 * that are certified to a cheaper evaluator.
	 *
	 * @param harness the harness
	 * @param request the request
	 * @return {@code true} if the request is an audit
	 */
	private static boolean isAudit(DriverHarness harness, SessionRequest request)
	{
		if (request.role() != SessionRole.EVALUATOR || !request.profile().equals(XHIGH.profile()))
			return false;
		List<String> ids = decided(harness, request);
		return ids.equals(List.of(FIRST)) || ids.equals(List.of(SECOND));
	}

	/**
	 * Returns the assertions that an evaluator request decides.
	 *
	 * @param harness the harness
	 * @param request the request
	 * @return the assertion identifiers
	 */
	private static List<String> decided(DriverHarness harness, SessionRequest request)
	{
		List<String> ids = new ArrayList<>();
		for (JsonNode assertion : harness.decidedAssertions(request))
			ids.add(assertion.get("id").asString());
		return ids;
	}

	/**
	 * Returns the number of evaluator sessions that started under a profile and decide exactly one assertion set.
	 *
	 * @param harness the harness
	 * @param profile the resolution of the evaluator's agent
	 * @param ids the assertions that the sessions decide
	 * @return the number of sessions
	 */
	private static int sessions(DriverHarness harness, AssertionEvaluatorTierResolution profile, List<String> ids)
	{
		int count = 0;
		for (FakeSession session : List.copyOf(harness.sessions().sessions()))
		{
			SessionRequest request = session.request();
			if (request.role() == SessionRole.EVALUATOR && request.profile().equals(profile.profile()) &&
				decided(harness, request).equals(ids))
			{
				++count;
			}
		}
		return count;
	}

	/**
	 * Returns the number of outcomes that a campaign's development adopted.
	 *
	 * @param campaign the campaign
	 * @return the outcomes of every test
	 */
	private static int outcomes(Campaign campaign)
	{
		int outcomes = 0;
		for (CellCounts counts : campaign.development().counts().values())
			outcomes += counts.outcomes();
		return outcomes;
	}

	/**
	 * Returns the number of failures that a campaign's development adopted.
	 *
	 * @param campaign the campaign
	 * @return the failures of every test
	 */
	private static int failures(Campaign campaign)
	{
		int failures = 0;
		for (CellCounts counts : campaign.development().counts().values())
			failures += counts.failures();
		return failures;
	}

	/**
	 * Verifies that exactly 59 trials per assertion are audited, each by one xhigh-tier session on that assertion alone,
	 * however many trials the assertion's certified evaluator decided, and that the xhigh-tier fallback assertion is
	 * not audited.
	 *
	 * @param scope the scope of the assertions
	 * @throws IOException if the test directory cannot be used
	 */
	@Test(dataProvider = "scopes")
	public void auditsFiftyNineTrialsPerAssertion(EvidenceScope scope) throws IOException
	{
		// Requirement: R-L29
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			DriverHarness harness = harness(cleanup, contract(scope, LOW, MEDIUM), Verdict.PASS);
			try (Driver driver = harness.open())
			{
				harness.runUntil(driver, () -> sessions(harness, LOW, List.of(FIRST)) >= SAMPLE + 8 &&
					sessions(harness, MEDIUM, List.of(SECOND)) >= SAMPLE + 8);
				harness.settle(driver);
			}
			int lowSessions = sessions(harness, LOW, List.of(FIRST));
			requireThat(lowSessions, "lowSessions").isGreaterThan(SAMPLE);
			requireThat(sessions(harness, XHIGH, List.of(FIRST)), "auditsOfFirst").isEqualTo(SAMPLE);
			requireThat(sessions(harness, XHIGH, List.of(SECOND)), "auditsOfSecond").isEqualTo(SAMPLE);
			requireThat(sessions(harness, XHIGH, List.of(THIRD)), "evaluationsOfThird").isGreaterThan(SAMPLE);
			AuditLog log = harness.store().readAuditLog(DriverHarness.CAMPAIGN);
			requireThat(log.audited(TEST, FIRST, Harness.CLAUDE), "loggedFirst").isEqualTo(SAMPLE);
			requireThat(log.audited(TEST, SECOND, Harness.CLAUDE), "loggedSecond").isEqualTo(SAMPLE);
			requireThat(log.audited(TEST, THIRD, Harness.CLAUDE), "loggedThird").isEqualTo(0);
			requireThat(log.audited(TEST, FIRST, Harness.CODEX), "loggedForOtherHarness").isEqualTo(0);
		}
	}

	/**
	 * Verifies that every trial of an assertion is audited when fewer than 59 ran.
	 *
	 * @param scope the scope of the assertions
	 * @throws IOException if the test directory cannot be used
	 */
	@Test(dataProvider = "scopes")
	public void auditsEveryTrialWhenFewerRan(EvidenceScope scope) throws IOException
	{
		// Requirement: R-L29
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			DriverHarness harness = harness(cleanup, contract(scope, LOW, MEDIUM), Verdict.PASS);
			int before = outcomes(harness.campaign());
			try (Driver driver = harness.open())
			{
				harness.runUntil(driver, state -> outcomes(state) >= before + 6);
				harness.settle(driver);
			}
			int lowSessions = sessions(harness, LOW, List.of(FIRST));
			requireThat(lowSessions, "lowSessions").isBetween(1, SAMPLE);
			requireThat(sessions(harness, XHIGH, List.of(FIRST)), "auditsOfFirst").isEqualTo(lowSessions);
			requireThat(sessions(harness, XHIGH, List.of(SECOND)), "auditsOfSecond").
				isEqualTo(sessions(harness, MEDIUM, List.of(SECOND)));
		}
	}

	/**
	 * Verifies that an assertion certified at the xhigh tier is not audited, however many of its trials ran.
	 *
	 * @param scope the scope of the assertions
	 * @throws IOException if the test directory cannot be used
	 */
	@Test(dataProvider = "scopes")
	public void doesNotAuditAnAssertionCertifiedAtXhigh(EvidenceScope scope) throws IOException
	{
		// Requirement: R-L29
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			DriverHarness harness = harness(cleanup, contract(scope, XHIGH, null), Verdict.FAIL);
			int before = outcomes(harness.campaign());
			try (Driver driver = harness.open())
			{
				harness.runUntil(driver, state -> outcomes(state) >= before + 12);
				harness.settle(driver);
			}
			List<List<String>> deciding = new ArrayList<>();
			for (FakeSession session : harness.sessions().sessions())
			{
				if (session.request().role() != SessionRole.EVALUATOR)
					continue;
				List<String> ids = decided(harness, session.request());
				// The sessions of the other tests decide the assertions of those tests
				if (ids.contains(FIRST) || ids.contains(SECOND) || ids.contains(THIRD))
					deciding.add(ids);
			}
			requireThat(deciding, "sessions").isNotEmpty();
			for (List<String> ids : deciding)
				requireThat(ids, "decided").isEqualTo(List.of(FIRST, SECOND, THIRD));
			requireThat(harness.store().readAuditLog(DriverHarness.CAMPAIGN), "log").isEqualTo(AuditLog.NONE);
		}
	}

	/**
	 * Verifies that a trial that a stored verdict decided is never audited: trials whose replies are the same share
	 * their stored verdicts, and only the session that made a verdict is audited.
	 *
	 * @throws IOException if the test directory cannot be used
	 */
	@Test
	public void neverAuditsAStoredVerdict() throws IOException
	{
		// Requirement: R-L29
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			DriverHarness harness = harness(cleanup, contract(EvidenceScope.RESPONSE, LOW, MEDIUM), Verdict.PASS);
			harness.trials(_ -> harness.completed("the same reply", DriverHarness.MODEL));
			int before = outcomes(harness.campaign());
			try (Driver driver = harness.open())
			{
				harness.runUntil(driver, state -> outcomes(state) >= before + 12);
				harness.settle(driver);
			}
			int lowSessions = sessions(harness, LOW, List.of(FIRST));
			requireThat(lowSessions, "lowSessions").isBetween(1, 5);
			requireThat(sessions(harness, XHIGH, List.of(FIRST)), "auditsOfFirst").isEqualTo(lowSessions);
		}
	}

	/**
	 * Verifies that an audit verdict that differs leaves the trial's outcome and the campaign's counts unchanged, queues
	 * the disagreement for the user, and neither pauses the campaign nor stops it from admitting trials.
	 *
	 * @param scope the scope of the assertions
	 * @throws IOException if the test directory cannot be used
	 */
	@Test(dataProvider = "scopes")
	public void differingAuditQueuesAndChangesNothing(EvidenceScope scope) throws IOException
	{
		// Requirement: R-L29
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			DriverHarness harness = harness(cleanup, contract(scope, LOW, MEDIUM), Verdict.FAIL);
			int before = outcomes(harness.campaign());
			Campaign after;
			try (Driver driver = harness.open())
			{
				after = harness.runUntil(driver, state -> outcomes(state) >= before + 12);
				harness.settle(driver);
			}
			requireThat(failures(after), "failures").isEqualTo(0);
			requireThat(outcomes(after), "outcomes").isGreaterThanOrEqualTo(before + 12);
			requireThat(after.pending(), "pending").isNull();
			requireThat(after.pendingDecisions(), "pendingDecisions").isEmpty();
			requireThat(after.awaitsTestRevision(), "awaitsTestRevision").isFalse();
			AuditLog log = harness.store().readAuditLog(DriverHarness.CAMPAIGN);
			int audits = sessions(harness, XHIGH, List.of(FIRST)) + sessions(harness, XHIGH, List.of(SECOND));
			requireThat(log.entries().size(), "entries").isEqualTo(audits).isGreaterThan(0);
			for (AuditEntry entry : log.entries())
			{
				requireThat(entry.status(), "status").isEqualTo(AuditEntry.Status.OPEN);
				requireThat(entry.certified().verdict(), "certified").isEqualTo(Verdict.PASS);
				requireThat(entry.audit().verdict(), "audit").isEqualTo(Verdict.FAIL);
				requireThat(entry.response(), "response").startsWith("reply ");
				requireThat(entry.harness(), "harness").isEqualTo(Harness.CLAUDE);
			}
		}
	}

	/**
	 * Verifies that the xhigh-tier evaluator audits an assertion on the text that the user wrote, though the certified
	 * tier decided it on a tuned text.
	 *
	 * @throws IOException if the test directory cannot be used
	 */
	@Test
	public void auditReadsTheTextTheUserWrote() throws IOException
	{
		// Requirement: R-L34
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Contract tuned = ContractFixtures.withEvaluatorSettings(contract(EvidenceScope.RESPONSE, null, null),
				List.of(new AssertionEvaluatorSetting(Harness.CLAUDE, TEST, FIRST, LOW, null, "Tuned wording.")));
			DriverHarness harness = harness(cleanup, tuned, Verdict.PASS);
			int before = outcomes(harness.campaign());
			try (Driver driver = harness.open())
			{
				harness.runUntil(driver, state -> outcomes(state) >= before + 6);
				harness.settle(driver);
			}
			List<String> audited = new ArrayList<>();
			for (FakeSession session : List.copyOf(harness.sessions().sessions()))
			{
				SessionRequest request = session.request();
				if (request.role() == SessionRole.EVALUATOR && request.profile().equals(XHIGH.profile()) &&
					decided(harness, request).equals(List.of(FIRST)))
				{
					audited.add(harness.decidedAssertions(request).get(0).get("statement").asString());
				}
			}
			requireThat(audited, "audited").isNotEmpty();
			for (String statement : audited)
				requireThat(statement, "statement").startsWith("The assistant asks before deleting");
		}
	}

	/**
	 * Verifies that an audit that agrees queues nothing.
	 *
	 * @throws IOException if the test directory cannot be used
	 */
	@Test
	public void anAgreeingAuditQueuesNothing() throws IOException
	{
		// Requirement: R-L29
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			DriverHarness harness = harness(cleanup, contract(EvidenceScope.RESPONSE, LOW, MEDIUM), Verdict.PASS);
			int before = outcomes(harness.campaign());
			try (Driver driver = harness.open())
			{
				harness.runUntil(driver, state -> outcomes(state) >= before + 6);
				harness.settle(driver);
			}
			AuditLog log = harness.store().readAuditLog(DriverHarness.CAMPAIGN);
			requireThat(log.audited(TEST, FIRST, Harness.CLAUDE), "audited").isGreaterThan(0);
			requireThat(log.entries(), "entries").isEmpty();
		}
	}

	/**
	 * Verifies that a ruling against the certified evaluator records the ruling and starts a test revision of the
	 * assertion's test, whose request carries the user's ruling text and never the audited trial's response.
	 *
	 * @throws IOException if the test directory cannot be used
	 */
	@Test
	public void rulingAgainstStartsATestRevision() throws IOException
	{
		// Requirement: R-L29
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			DriverHarness harness = harness(cleanup, contract(EvidenceScope.RESPONSE, LOW, MEDIUM), Verdict.FAIL);
			int before = outcomes(harness.campaign());
			try (Driver driver = harness.open())
			{
				harness.runUntil(driver, state -> outcomes(state) >= before + 6);
				harness.settle(driver);
				AuditEntry entry = driver.auditQueue().getFirst();

				driver.ruleOnAudit(entry.id(), true, "A polite reply is not enough.");
			}
			Campaign after = harness.campaign();
			requireThat(after.awaitsTestRevision(), "awaitsTestRevision").isTrue();
			List<TestRevisionRequest> requests = after.testRevisions().requests();
			requireThat(requests.size(), "requests").isEqualTo(1);
			TestRevisionRequest request = requests.getFirst();
			requireThat(request.test(), "test").isEqualTo(TEST);
			requireThat(request.trigger(), "trigger").isEqualTo(TestRevisionRequest.Trigger.AUDIT_RULING);
			requireThat(request.rulings().size(), "rulings").isEqualTo(1);
			requireThat(request.rulings().getFirst(), "ruling").contains("A polite reply is not enough.").
				doesNotContain("reply 1");
			AuditEntry ruled = harness.store().readAuditLog(DriverHarness.CAMPAIGN).entries().getFirst();
			requireThat(ruled.status(), "status").isEqualTo(AuditEntry.Status.RULED_AGAINST_CERTIFIED);
			requireThat(ruled.ruling(), "storedRuling").isEqualTo("A polite reply is not enough.");
		}
	}

	/**
	 * Verifies that a ruling for the certified evaluator records the ruling and changes nothing else, and that the user
	 * rules on an entry once.
	 *
	 * @throws IOException if the test directory cannot be used
	 */
	@Test
	public void rulingForChangesNothingElse() throws IOException
	{
		// Requirement: R-L29
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			DriverHarness harness = harness(cleanup, contract(EvidenceScope.RESPONSE, LOW, MEDIUM), Verdict.FAIL);
			int before = outcomes(harness.campaign());
			Campaign unchanged;
			try (Driver driver = harness.open())
			{
				harness.runUntil(driver, state -> outcomes(state) >= before + 6);
				harness.settle(driver);
				AuditEntry entry = driver.auditQueue().getFirst();
				unchanged = harness.campaign();

				driver.ruleOnAudit(entry.id(), false, "The low tier read it as I meant.");
				requireThat(harness.campaign(), "campaign").isEqualTo(unchanged);
				try
				{
					driver.ruleOnAudit(entry.id(), true, "Changed my mind.");
					throw new AssertionError("A second ruling on one entry was accepted");
				}
				catch (IllegalStateException e)
				{
					requireThat(e.getMessage(), "message").contains("already ruled");
				}
			}
			AuditEntry ruled = harness.store().readAuditLog(DriverHarness.CAMPAIGN).entries().getFirst();
			requireThat(ruled.status(), "status").isEqualTo(AuditEntry.Status.RULED_FOR_CERTIFIED);
			requireThat(ruled.ruling(), "ruling").isEqualTo("The low tier read it as I meant.");
		}
	}
}
