package com.holdmyspot.cat.common.optimizer.campaign.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.campaign.Admission;
import com.holdmyspot.cat.common.optimizer.campaign.Campaign;
import com.holdmyspot.cat.common.optimizer.campaign.CampaignEvent;
import com.holdmyspot.cat.common.optimizer.campaign.ConcurrencyPolicy;
import com.holdmyspot.cat.common.optimizer.campaign.Harness;
import com.holdmyspot.cat.common.optimizer.campaign.TrialFailureClass;
import com.holdmyspot.cat.common.optimizer.campaign.LogicalTrial;
import com.holdmyspot.cat.common.optimizer.campaign.Purpose;
import com.holdmyspot.cat.common.optimizer.campaign.Scheduler;
import com.holdmyspot.cat.common.optimizer.campaign.Throttle;
import com.holdmyspot.cat.common.optimizer.campaign.Transitions;
import com.holdmyspot.cat.common.optimizer.campaign.TrialFailureClassification;
import com.holdmyspot.cat.common.optimizer.campaign.TrialAttemptFailure;
import com.holdmyspot.cat.common.optimizer.campaign.TrialKey;
import com.holdmyspot.cat.common.optimizer.campaign.TrialState;
import com.holdmyspot.cat.common.optimizer.campaign.Verdict;
import com.holdmyspot.cat.common.optimizer.campaign.WorkUnit;
import com.holdmyspot.cat.common.optimizer.contract.Contract;
import com.holdmyspot.cat.common.optimizer.contract.TrialProfiles;
import com.holdmyspot.cat.common.optimizer.contract.test.ContractFixtures;
import com.holdmyspot.cat.common.optimizer.port.RateLimitWindow;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import org.testng.annotations.Test;

/**
 * Tests {@link Throttle}.
 */
public final class ThrottleTest
{
	private static final Instant NOW = Instant.parse("2026-10-01T12:00:00Z");

	/**
	 * Creates the test.
	 */
	public ThrottleTest()
	{
	}

	/**
	 * Returns a window without a reset time.
	 *
	 * @param utilization the reported utilization
	 * @return the window
	 */
	private static RateLimitWindow window(double utilization)
	{
		return new RateLimitWindow(utilization, null);
	}

	/**
	 * Verifies that utilization below 80% leaves growth unrestricted, and that 80% stops the window from growing.
	 */
	@Test
	public void eightyPercentStopsGrowth()
	{
		// Requirement: R-E6
		Throttle below = Throttle.NONE.observe(List.of(window(0.79)), 4);
		requireThat(below.limit(16), "below.limit").isEqualTo(16);
		requireThat(below.allowsAdmission(NOW), "below.allowsAdmission").isTrue();

		Throttle at = Throttle.NONE.observe(List.of(window(0.10), window(0.80)), 4);
		requireThat(at.limit(16), "at.limit").isEqualTo(4);
		requireThat(at.limit(2), "at.limit(2)").isEqualTo(2);
		requireThat(at.allowsAdmission(NOW), "at.allowsAdmission").isTrue();

		Throttle frozen = at.observe(List.of(window(0.90)), 4);
		requireThat(frozen.limit(16), "frozen.limit").isEqualTo(4);

		Throttle released = at.observe(List.of(window(0.50)), 4);
		requireThat(released.limit(16), "released.limit").isEqualTo(16);
	}

	/**
	 * Verifies that utilization near or at the limit stops the window from growing without lowering it or holding
	 * admissions, because only a rejection shows that the harness cannot serve another session: a provider pool can
	 * report one exhausted account while another serves the next request.
	 */
	@Test
	public void exhaustedWindowSetsNoHold()
	{
		// Requirement: R-E6
		Instant reset = NOW.plusSeconds(90);
		Throttle throttle = Throttle.NONE.observe(List.of(new RateLimitWindow(1.0, reset), window(0.97)), 6);
		requireThat(throttle, "throttle").isEqualTo(new Throttle(Instant.EPOCH, 6, 0, 6));
		requireThat(throttle.allowsAdmission(NOW), "allowsAdmission").isTrue();
	}

	/**
	 * Verifies that the harness's shared hold drops the window to 1, holds admissions until it ends, sets the backoff
	 * count, and never moves the end of a longer hold earlier.
	 */
	@Test
	public void sharedHoldHoldsAdmissions()
	{
		// Requirement: R-E6
		Instant end = NOW.plus(Duration.ofMinutes(4));
		Throttle held = Throttle.NONE.hold(end, 3);
		requireThat(held, "held").isEqualTo(new Throttle(end, 1, 3, 1));
		requireThat(held.allowsAdmission(end.minusMillis(1)), "beforeEnd").isFalse();
		requireThat(held.allowsAdmission(end), "atEnd").isTrue();

		Throttle earlier = held.hold(NOW.plus(Duration.ofMinutes(1)), 4);
		requireThat(earlier, "earlier").isEqualTo(new Throttle(end, 1, 4, 1));
	}

	/**
	 * Verifies that a rate-limited trial reruns as the same logical trial after the shared hold ends, without counting
	 * as an infrastructure failure.
	 */
	@Test
	public void rejectedTrialRerunsAfterWait()
	{
		// Requirement: R-E6
		Campaign campaign = new Builder().confirmed().window(4).build();
		campaign = TransitionSteps.assign(campaign, Purpose.DEVELOPMENT, "safety");
		TrialKey key = TransitionSteps.last(campaign);
		campaign = Transitions.apply(campaign, new CampaignEvent.Start(key));
		Instant reset = NOW.plus(Duration.ofMinutes(5));
		campaign = Transitions.apply(campaign, new CampaignEvent.HoldAdmissions(reset, 2));
		campaign = Transitions.apply(campaign, new CampaignEvent.Fail(key, TrialAttemptFailure.RATE_LIMITED,
			"rate limit reached", NOW));

		LogicalTrial trial = campaign.trials().getFirst();
		requireThat(trial.state(), "state").isEqualTo(TrialState.ASSIGNED);
		requireThat(trial.infrastructureFailures(), "infrastructureFailures").isEqualTo(0);
		requireThat(campaign.throttle(), "throttle").isEqualTo(new Throttle(reset, 1, 2, 1));
		requireThat(ConcurrencyPolicy.window(campaign), "window").isEqualTo(1);
		requireThat(Scheduler.plan(campaign, reset.minusMillis(1), 8), "beforeReset").isEmpty();
		requireThat(Scheduler.plan(campaign, reset, 8), "atReset").
			containsExactly(List.of(new Admission.Rerun(key)));
	}

	/**
	 * A held harness's assigned trial reserves no scheduler slot. Its sibling can take the available slot, and the
	 * original assignment leads the next plan when its harness can start again. A retained continuation releases its
	 * reservation only after the driver observes that the broker has a resumable prefix and no running session.
	 */
	@Test
	public void heldHarnessReleasesQueueSlot()
	{
		// Requirement: R-L8
		Contract base = ContractFixtures.contract();
		TrialProfiles shared = TrialProfiles.forHarnesses(Map.of(Harness.CLAUDE, base.profiles(),
			Harness.CODEX, base.profiles()));
		Contract contract = new Contract(base.requirements(), base.tests(), shared, base.evaluator(), base.limitations(),
			base.minimumPassRate(), base.salt());
		Campaign campaign = new Builder().confirmed(contract, 1).window(1).ceiling(1).build();
		String heldCell = shared.forHarness(Harness.CLAUDE).cells().getFirst().id();
		campaign = TransitionSteps.assign(campaign, Purpose.DEVELOPMENT, heldCell);
		TrialKey heldTrial = TransitionSteps.last(campaign);

		Predicate<String> runnable = cell -> shared.findCell(cell).orElseThrow().
			harness().orElseThrow() == Harness.CODEX;
		List<Admission> whileHeld = Scheduler.plan(campaign, NOW, 1, runnable);
		List<Admission> afterHold = Scheduler.plan(campaign, NOW.plusSeconds(60), 1, _ -> true);

		requireThat(whileHeld.size(), "unheldAdmissions").isEqualTo(1);
		requireThat(whileHeld.getFirst(), "unheldAdmission").isInstanceOf(Admission.Assign.class);
		Admission.Assign other = (Admission.Assign) whileHeld.getFirst();
		requireThat(other.purpose(), "purpose").isEqualTo(Purpose.DEVELOPMENT);
		requireThat(shared.findCell(other.cell()).orElseThrow().harness().orElseThrow(), "unheldHarness").
			isEqualTo(Harness.CODEX);
		requireThat(afterHold, "afterHold").containsExactly(List.of(new Admission.Rerun(heldTrial)));
		Campaign running = Transitions.apply(campaign, new CampaignEvent.Start(heldTrial));
		requireThat(Scheduler.plan(running, NOW, 1, runnable), "unconfirmedContinuation").isEmpty();
		requireThat(Scheduler.plan(running, NOW, 1, runnable, Set.of(heldTrial)), "readyContinuation").
			isEqualTo(whileHeld);
	}

	/**
	 * Verifies that reported utilization reaches the campaign's throttle state.
	 */
	@Test
	public void observedUtilizationReachesCampaign()
	{
		// Requirement: R-E6
		Campaign campaign = new Builder().confirmed().development("formatting", 50, 0).
			window(4).build();
		campaign = Transitions.apply(campaign, new CampaignEvent.ObserveRateLimit(List.of(window(0.85)),
			NOW));
		requireThat(campaign.throttle().windowCap(), "windowCap").isEqualTo(4);

		campaign = Transitions.apply(campaign, new CampaignEvent.ObserveRateLimit(
			List.of(new RateLimitWindow(0.97, NOW.plusSeconds(30))), NOW));
		requireThat(campaign.throttle().allowsAdmission(NOW), "allowsAdmission").isTrue();
		requireThat(ConcurrencyPolicy.window(campaign), "window").isEqualTo(4);
	}

	/**
	 * Returns the campaign after one passing development trial of the formatting cell, followed by the harness's
	 * report of its rate-limit window.
	 *
	 * @param campaign    the campaign
	 * @param utilization the reported utilization
	 * @param at          when the harness reported it
	 * @return the updated campaign
	 */
	private static Campaign passAndReport(Campaign campaign, double utilization, Instant at)
	{
		Campaign passed = TransitionSteps.adopt(campaign, Purpose.DEVELOPMENT, "formatting", Verdict.PASS);
		return Transitions.apply(passed, new CampaignEvent.ObserveRateLimit(List.of(window(utilization)), at));
	}

	/**
	 * Returns the window of the working candidate's development series, before the campaign's ceiling and throttle.
	 *
	 * @param campaign the campaign
	 * @return the window's size
	 */
	private static int developmentWindow(Campaign campaign)
	{
		return campaign.windows().window(WorkUnit.development(campaign.development().series()), 0,
			campaign.ceiling()).size();
	}

	/**
	 * Verifies that utilization reaching 80% right after a blocking failure lowered the window does not hold the
	 * window at 1: a campaign that sustained a window of 8 regrows to 8 while utilization stays at or above 80%, and no
	 * further.
	 */
	@Test
	public void freezeAfterResetRegrowsToLevelReached()
	{
		Campaign campaign = new Builder().confirmed().development("formatting", 100, 0).
			development("safety", 100, 0).window(8).ceiling(16).build();
		campaign = Transitions.apply(campaign, new CampaignEvent.ObserveRateLimit(List.of(window(0.50)), NOW));
		requireThat(ConcurrencyPolicy.window(campaign), "sustained").isEqualTo(8);

		campaign = TransitionSteps.fail(campaign, "safety", new TrialFailureClassification(TrialFailureClass.BLOCKING,
			"The reply stopped."));
		requireThat(ConcurrencyPolicy.window(campaign), "afterBlocking").isEqualTo(1);
		campaign = Transitions.apply(campaign, new CampaignEvent.ObserveRateLimit(List.of(window(0.80)), NOW));

		for (int pass = 0; pass < 7; ++pass)
			campaign = passAndReport(campaign, 0.85, NOW);
		requireThat(developmentWindow(campaign), "developmentWindow").isEqualTo(8);
		requireThat(ConcurrencyPolicy.window(campaign), "regrown").isEqualTo(8);

		for (int pass = 0; pass < 8; ++pass)
			campaign = passAndReport(campaign, 0.90, NOW);
		requireThat(developmentWindow(campaign), "grownDevelopmentWindow").isEqualTo(16);
		requireThat(ConcurrencyPolicy.window(campaign), "stopped").isEqualTo(8);
	}

	/**
	 * Verifies that while utilization stays at or above 80%, the window grows no further than the level that it
	 * reached before, and that a report below 80% lets it grow again.
	 */
	@Test
	public void eightyPercentStopsGrowthAtLevelReached()
	{
		Campaign campaign = new Builder().confirmed().development("formatting", 100, 0).
			development("safety", 100, 0).window(4).ceiling(16).build();
		campaign = Transitions.apply(campaign, new CampaignEvent.ObserveRateLimit(List.of(window(0.80)), NOW));
		for (int pass = 0; pass < 12; ++pass)
			campaign = passAndReport(campaign, 1.0, NOW);
		requireThat(developmentWindow(campaign), "developmentWindow").isEqualTo(16);
		requireThat(ConcurrencyPolicy.window(campaign), "stopped").isEqualTo(4);

		campaign = Transitions.apply(campaign, new CampaignEvent.ObserveRateLimit(List.of(window(0.79)), NOW));
		requireThat(ConcurrencyPolicy.window(campaign), "released").isEqualTo(16);
	}

	/**
	 * Verifies that after a rejection's hold ends, the window stays at 1 while utilization stays at or above 80%,
	 * because the rejection, unlike a failure that lowers a window, shows that the harness could not start another
	 * session.
	 */
	@Test
	public void rejectionKeepsWindowAtOneAtHighUse()
	{
		Campaign campaign = new Builder().confirmed().development("formatting", 100, 0).
			development("safety", 100, 0).window(8).ceiling(16).build();
		campaign = Transitions.apply(campaign, new CampaignEvent.ObserveRateLimit(List.of(window(0.50)), NOW));
		Instant end = NOW.plus(Duration.ofMinutes(2));
		campaign = Transitions.apply(campaign, new CampaignEvent.HoldAdmissions(end, 1));
		for (int pass = 0; pass < 7; ++pass)
			campaign = passAndReport(campaign, 0.95, end);
		requireThat(developmentWindow(campaign), "developmentWindow").isEqualTo(8);
		requireThat(ConcurrencyPolicy.window(campaign), "held").isEqualTo(1);
		requireThat(campaign.throttle().allowsAdmission(end), "holdEnded").isTrue();
	}
}
