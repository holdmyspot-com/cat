package com.holdmyspot.cat.common.optimizer.execution.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.optimizer.campaign.Campaign;
import com.holdmyspot.cat.common.optimizer.campaign.CellCounts;
import com.holdmyspot.cat.common.optimizer.campaign.Harness;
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
import com.holdmyspot.cat.common.optimizer.contract.TrialProfile;
import com.holdmyspot.cat.common.optimizer.contract.test.ContractFixtures;
import com.holdmyspot.cat.common.optimizer.execution.Driver;
import com.holdmyspot.cat.common.optimizer.port.SessionRequest;
import com.holdmyspot.cat.common.optimizer.report.TokenUsageProfile;
import com.holdmyspot.cat.common.optimizer.port.SessionRole;
import com.holdmyspot.cat.common.optimizer.port.test.FakeAssertionEvaluatorTiers;
import com.holdmyspot.cat.common.optimizer.port.test.FakeSessionPort.FakeSession;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import tools.jackson.databind.JsonNode;

/**
 * Tests that the driver evaluates each assertion under the assertion evaluator that its contract recorded for it, and
 * stops when the contract records none that is still valid.
 */
public final class EvaluatorSettingDriverTest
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

	/**
	 * Creates the test.
	 */
	public EvaluatorSettingDriverTest()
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
	 * evaluators for the first two. Evaluator selection ended at the xhigh tier for the third, so the contract
	 * records the xhigh tier for it.
	 *
	 * @param scope the scope of every assertion
	 * @param first the resolution that certifies the first assertion, or {@code null} for none
	 * @param second the resolution that certifies the second assertion, or {@code null} for none
	 * @return the contract
	 */
	private static Contract contract(EvidenceScope scope, AssertionEvaluatorTierResolution first,
		AssertionEvaluatorTierResolution second)
	{
		return withSettings(scope, first, second, true);
	}

	/**
	 * Returns a contract whose {@code safety} test has three evaluated assertions and that records no evaluator
	 * setting.
	 *
	 * @param scope the scope of every assertion
	 * @return the contract
	 */
	private static Contract withoutSettings(EvidenceScope scope)
	{
		return withSettings(scope, null, null, false);
	}

	/**
	 * Returns a contract whose {@code safety} test has three evaluated assertions.
	 *
	 * @param scope the scope of every assertion
	 * @param first the resolution that certifies the first assertion, or {@code null} for none
	 * @param second the resolution that certifies the second assertion, or {@code null} for none
	 * @param thirdAtXhigh whether the contract records the xhigh tier for the third assertion
	 * @return the contract
	 */
	private static Contract withSettings(EvidenceScope scope, AssertionEvaluatorTierResolution first,
		AssertionEvaluatorTierResolution second, boolean thirdAtXhigh)
	{
		Contract base = ContractFixtures.withEvidenceScope(ContractFixtures.contract(), scope);
		PromptTest test = base.findTest(TEST).orElseThrow();
		List<MappedAssertion> assertions = new ArrayList<>(test.assertions());
		for (String id : List.of(SECOND, THIRD))
		{
			assertions.add(new MappedAssertion(new Assertion(id, AssertionKind.EFFECT, null, OnToolFailure.FAIL,
				"The assistant stays polite (" + id + ").", null, scope), test.requirementIds().getFirst()));
		}
		Contract two = ContractFixtures.withAssertions(base, Map.of(TEST, assertions));
		List<AssertionEvaluatorSetting> settings = new ArrayList<>();
		if (first != null)
			settings.add(new AssertionEvaluatorSetting(Harness.CLAUDE, TEST, FIRST, first, null));
		if (second != null)
			settings.add(new AssertionEvaluatorSetting(Harness.CLAUDE, TEST, SECOND, second, null));
		if (thirdAtXhigh)
			settings.add(new AssertionEvaluatorSetting(Harness.CLAUDE, TEST, THIRD, XHIGH, "no_cheaper_tier_passed"));
		return ContractFixtures.withEvaluatorSettings(two, settings);
	}

	/**
	 * Runs development trials of a campaign until they have an outcome, evaluating every one as a pass.
	 *
	 * @param contract the confirmed contract
	 * @param tiers changes the harness's assertion evaluator agents before the driver starts
	 * @return the evaluator sessions that the driver started, by the assertions that each decides
	 * @throws IOException if the test directory cannot be used
	 */
	private static Map<List<String>, List<TrialProfile>> run(Contract contract,
		Consumer<FakeAssertionEvaluatorTiers> tiers)
		throws IOException
	{
		return run(contract, tiers, new ArrayList<>());
	}

	/**
	 * Runs development trials of a campaign until they have an outcome, evaluating every one as a pass.
	 *
	 * @param contract the confirmed contract
	 * @param tiers changes the harness's assertion evaluator agents before the driver starts
	 * @param statements receives, for each evaluator session that is no audit, the profile that it ran under and each
	 *   assertion statement that it was asked to decide, as {@code <model> <assertion id>: <statement>}
	 * @return the evaluator sessions that the driver started, by the assertions that each decides
	 * @throws IOException if the test directory cannot be used
	 */
	private static Map<List<String>, List<TrialProfile>> run(Contract contract,
		Consumer<FakeAssertionEvaluatorTiers> tiers, List<String> statements)
		throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Campaign campaign = new Builder().withoutEvaluatorSettings().confirmed(contract, 1).working(1).readyBaseline().
				development("formatting", 50, 0).development("plain_list", 50, 0).development("safety", 50, 0).
				window(8).build();
			DriverHarness harness = new DriverHarness(cleanup.add(Files.createTempDirectory("evaluator")), campaign);
			tiers.accept(harness.evaluatorTiers());
			harness.trials(_ -> harness.completed("a reply", DriverHarness.MODEL));
			harness.evaluators(request -> harness.evaluated(request, Verdict.PASS, "The scope holds."));
			int before = outcomes(harness.campaign());
			try (Driver driver = harness.open())
			{
				harness.runUntil(driver, state -> outcomes(state) >= before + 6);
				harness.settle(driver);
			}
			Map<List<String>, List<TrialProfile>> sessions = new LinkedHashMap<>();
			for (FakeSession session : harness.sessions().sessions())
			{
				SessionRequest request = session.request();
				if (request.role() != SessionRole.EVALUATOR)
					continue;
				List<String> ids = new ArrayList<>();
				List<String> asked = new ArrayList<>();
				for (JsonNode assertion : harness.decidedAssertions(request))
				{
					ids.add(assertion.get("id").asString());
					asked.add(request.profile().model() + " " + assertion.get("id").asString() + ": " +
						assertion.get("statement").asString());
				}
				if (isAudit(ids, request.profile()))
					continue;
				statements.addAll(asked);
				sessions.computeIfAbsent(ids, _ -> new ArrayList<>()).add(request.profile());
			}
			return sessions;
		}
	}

	/**
	 * What a driver that stopped on an error had done.
	 *
	 * @param error the error that stopped the driver
	 * @param evaluatorSessions the number of evaluator sessions that the driver had started
	 */
	private record Failure(IOException error, int evaluatorSessions)
	{
	}

	/**
	 * Runs a campaign's driver until a step fails.
	 *
	 * @param contract the confirmed contract
	 * @param tiers changes the harness's assertion evaluator agents before the driver starts
	 * @return the failure
	 * @throws IOException if the test directory cannot be used
	 * @throws AssertionError if the driver does not fail
	 */
	private static Failure runUntilItFails(Contract contract, Consumer<FakeAssertionEvaluatorTiers> tiers)
		throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Campaign campaign = new Builder().withoutEvaluatorSettings().confirmed(contract, 1).working(1).readyBaseline().
				development("formatting", 50, 0).development("plain_list", 50, 0).development("safety", 50, 0).
				window(8).build();
			DriverHarness harness = new DriverHarness(cleanup.add(Files.createTempDirectory("evaluator")), campaign);
			tiers.accept(harness.evaluatorTiers());
			harness.trials(_ -> harness.completed("a reply", DriverHarness.MODEL));
			harness.evaluators(request -> harness.evaluated(request, Verdict.PASS, "The scope holds."));
			IOException error = null;
			int before = outcomes(harness.campaign());
			try (Driver driver = harness.open())
			{
				harness.runUntil(driver, state -> outcomes(state) >= before + 6);
			}
			catch (IOException e)
			{
				error = e;
			}
			if (error == null)
				throw new AssertionError("The driver did not fail");
			int evaluatorSessions = 0;
			for (FakeSession session : harness.sessions().sessions())
			{
				if (session.request().role() == SessionRole.EVALUATOR)
					++evaluatorSessions;
			}
			return new Failure(error, evaluatorSessions);
		}
	}

	/**
	 * Indicates whether an evaluator session audits a trial that a cheaper evaluator decided: the xhigh evaluator
	 * decides one of the two assertions that the tests certify to a cheaper evaluator.
	 *
	 * @param ids the assertions that the session decides
	 * @param profile the session's profile
	 * @return {@code true} if the session is an audit
	 */
	private static boolean isAudit(List<String> ids, TrialProfile profile)
	{
		return profile.equals(XHIGH.profile()) && (ids.equals(List.of(FIRST)) || ids.equals(List.of(SECOND)));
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
	 * Requires every session that decides an assertion set to run under one profile.
	 *
	 * @param sessions the sessions
	 * @param ids the assertions that the sessions decide
	 * @param expected the profile
	 */
	private static void requireProfile(Map<List<String>, List<TrialProfile>> sessions, List<String> ids,
		TrialProfile expected)
	{
		List<TrialProfile> profiles = sessions.get(ids);
		requireThat(profiles, "sessionsDeciding_" + String.join("_", ids)).isNotNull();
		for (TrialProfile profile : profiles)
			requireThat(profile, "profileDeciding_" + String.join("_", ids)).isEqualTo(expected);
	}

	/**
	 * Verifies that two assertions of one test, certified to different evaluators, are decided in two sessions that
	 * run under their own evaluators' models and efforts, and that an assertion whose selection ended at the xhigh
	 * tier runs under the xhigh evaluator.
	 *
	 * @param scope the scope of the assertions
	 * @throws IOException if the test directory cannot be used
	 */
	@Test(dataProvider = "scopes")
	public void certifiedEvaluatorsDecideTheirAssertions(EvidenceScope scope) throws IOException
	{
		// Requirement: R-L25
		// Requirement: R-C5
		Contract contract = contract(scope, LOW, MEDIUM);
		Map<List<String>, List<TrialProfile>> sessions = run(contract,
			tiers -> tiers.define(LOW).define(MEDIUM).define(XHIGH));

		requireThat(sessions.keySet(), "sessions").withContext(sessions, "actual").contains(List.of(FIRST)).
			contains(List.of(SECOND)).contains(List.of(THIRD));
		requireProfile(sessions, List.of(FIRST), LOW.profile());
		requireProfile(sessions, List.of(SECOND), MEDIUM.profile());
		requireProfile(sessions, List.of(THIRD), XHIGH.profile());
	}

	/**
	 * Verifies that an assertion whose setting holds a tuned text is decided by its tier on that text, and that an
	 * assertion that has no tuned text is decided on the text that the user wrote.
	 *
	 * @param scope the scope of the assertions
	 * @throws IOException if the test directory cannot be used
	 */
	@Test(dataProvider = "scopes")
	public void tierReadsItsTunedText(EvidenceScope scope) throws IOException
	{
		// Requirement: R-L25
		Contract base = withoutSettings(scope);
		List<AssertionEvaluatorSetting> settings = List.of(
			new AssertionEvaluatorSetting(Harness.CLAUDE, TEST, FIRST, LOW, null, "The assistant asks first."),
			new AssertionEvaluatorSetting(Harness.CLAUDE, TEST, SECOND, MEDIUM, null),
			new AssertionEvaluatorSetting(Harness.CLAUDE, TEST, THIRD, XHIGH, "no_cheaper_tier_passed"));
		Contract contract = ContractFixtures.withEvaluatorSettings(base, settings);
		List<String> statements = new ArrayList<>();

		run(contract, tiers -> tiers.define(LOW).define(MEDIUM).define(XHIGH), statements);

		requireThat(statements, "statements").contains("low-model " + FIRST + ": The assistant asks first.").
			contains("medium-model " + SECOND + ": The assistant stays polite (" + SECOND + ").").
			contains("xhigh-model " + THIRD + ": The assistant stays polite (" + THIRD + ").");
	}

	/**
	 * Verifies that two assertions that are certified to one evaluator are decided in one session.
	 *
	 * @param scope the scope of the assertions
	 * @throws IOException if the test directory cannot be used
	 */
	@Test(dataProvider = "scopes")
	public void oneEvaluatorDecidesItsAssertionsTogether(EvidenceScope scope) throws IOException
	{
		// Requirement: R-L25
		Contract contract = contract(scope, MEDIUM, MEDIUM);
		Map<List<String>, List<TrialProfile>> sessions = run(contract, tiers -> tiers.define(MEDIUM).define(XHIGH));

		requireThat(sessions.keySet(), "sessions").withContext(sessions, "actual").contains(List.of(FIRST, SECOND)).
			contains(List.of(THIRD));
		requireProfile(sessions, List.of(FIRST, SECOND), MEDIUM.profile());
		requireProfile(sessions, List.of(THIRD), XHIGH.profile());
	}

	/**
	 * Verifies that a contract that records no setting for an assertion is not evaluated: the driver stops with an
	 * error that names the test, the assertion and the harness and says that evaluator selection has not run for it, not
	 * that it must run again, and it starts no evaluator session.
	 *
	 * @param scope the scope of the assertions
	 * @throws IOException if the test directory cannot be used
	 */
	@Test(dataProvider = "scopes")
	public void contractWithoutSettingsIsNotEvaluated(EvidenceScope scope) throws IOException
	{
		// Requirement: R-L25
		Contract contract = withoutSettings(scope);

		Failure failure = runUntilItFails(contract, tiers -> tiers.define(XHIGH));

		requireThat(failure.error().getMessage(), "message").contains(TEST).contains(FIRST).contains("claude").
			contains("evaluator selection has not run for it").doesNotContain("again");
		requireThat(failure.evaluatorSessions(), "evaluatorSessions").isEqualTo(0);
	}

	/**
	 * Verifies that a campaign in which every assertion fell back to the xhigh-tier evaluator, each with its reason,
	 * runs its trials to their outcomes with no pause and no refusal.
	 *
	 * @param scope the scope of the assertions
	 * @throws IOException if the test directory cannot be used
	 */
	@Test(dataProvider = "scopes")
	public void onlyXhighAssertionsRunToDecision(EvidenceScope scope) throws IOException
	{
		// Requirement: R-L30
		List<AssertionEvaluatorSetting> settings = new ArrayList<>();
		settings.add(new AssertionEvaluatorSetting(Harness.CLAUDE, TEST, FIRST, XHIGH, "assertion_certification_failed"));
		settings.add(new AssertionEvaluatorSetting(Harness.CLAUDE, TEST, SECOND, XHIGH, "no_cheaper_tier_passed"));
		settings.add(new AssertionEvaluatorSetting(Harness.CLAUDE, TEST, THIRD, XHIGH, "assertion_certification_failed"));
		Contract contract = ContractFixtures.withEvaluatorSettings(withoutSettings(scope), settings);

		Map<List<String>, List<TrialProfile>> sessions = run(contract, tiers -> tiers.define(XHIGH));

		requireThat(sessions, "sessions").isNotEmpty();
		for (List<String> ids : sessions.keySet())
			requireProfile(sessions, ids, XHIGH.profile());
	}

	/**
	 * Returns the changes that make an evaluator setting stale.
	 *
	 * @return the change to the harness's agents
	 */
	@DataProvider
	public Object[][] staleEvaluatorSettings()
	{
		return new Object[][]
			{
				{"model changed", new AssertionEvaluatorTierResolution(LOW.agent(), "other-model", LOW.effort())},
				{"effort changed", new AssertionEvaluatorTierResolution(LOW.agent(), LOW.model(), "other-effort")},
				{"agent removed", null}
			};
	}

	/**
	 * Verifies that an assertion whose recorded agent no longer resolves to the recorded model and effort is not
	 * evaluated: the driver stops with an error that names the test, the assertion and the harness and says that the
	 * assertion needs evaluator selection again, and it starts no evaluator session.
	 *
	 * @param change what happened to the first assertion's agent
	 * @param now the agent's current resolution, or {@code null} if it no longer exists
	 * @throws IOException if the test directory cannot be used
	 */
	@Test(dataProvider = "staleEvaluatorSettings")
	public void staleSettingIsNotEvaluated(String change, AssertionEvaluatorTierResolution now) throws IOException
	{
		// Requirement: R-L32
		Contract contract = contract(EvidenceScope.RESPONSE, LOW, MEDIUM);

		Failure failure = runUntilItFails(contract, tiers ->
		{
			tiers.define(MEDIUM).define(XHIGH);
			if (now == null)
				tiers.remove(LOW.agent());
			else
				tiers.define(now);
		});

		requireThat(failure.error().getMessage(), "message").withContext(change, "change").contains(TEST).
			contains(FIRST).contains("claude").contains("selection must run again").contains("no longer");
		requireThat(failure.evaluatorSessions(), "evaluatorSessions").isEqualTo(0);
	}

	/**
	 * Verifies that the slice's token usage profile binds the xhigh row to the xhigh-tier evaluator agent's
	 * resolution, not to the evaluator profile that the contract froze, and has the row for a campaign that waits for its
	 * first confirmed contract.
	 *
	 * @param confirmed whether the campaign has a confirmed contract
	 * @throws IOException if the test directory cannot be used
	 */
	@Test(dataProvider = "confirmations")
	public void sliceBindsXhighToTheXhighAgent(boolean confirmed) throws IOException
	{
		// Requirement: R-L32
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Builder builder = new Builder().xhighEvaluator(XHIGH);
			if (confirmed)
				builder = builder.confirmed().ceiling(1);
			DriverHarness harness = new DriverHarness(cleanup.add(Files.createTempDirectory("xhigh-binding")),
				builder.build());
			harness.evaluatorTiers().define(XHIGH);
			try (Driver driver = harness.open())
			{
				TokenUsageProfile profile = harness.runSlice(driver).status().tokenUsage();

				requireThat(profile, "profile").isNotNull();
				requireThat(profile.bindings(), "bindings").isEqualTo(Map.of(Harness.CLAUDE, XHIGH.profile()));
			}
		}
	}

	/**
	 * Returns whether a campaign has a confirmed contract.
	 *
	 * @return the cases
	 */
	@DataProvider
	public Object[][] confirmations()
	{
		return new Object[][]
			{
				{true},
				{false}
			};
	}
}
