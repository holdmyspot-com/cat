package com.holdmyspot.cat.common.optimizer.execution.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.contract.AgentTier;
import com.holdmyspot.cat.common.optimizer.contract.TierProblemType;
import com.holdmyspot.cat.common.optimizer.execution.TierJournal;
import com.holdmyspot.cat.common.optimizer.execution.TierMeasurement.Measured;
import com.holdmyspot.cat.common.optimizer.port.SessionResult;

import java.io.IOException;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import org.testng.annotations.Test;

/**
 * Tests that a tier measurement runs the sessions of a tier at once up to its limit, and that doing so changes none of
 * its results.
 */
public final class TierMeasurementConcurrencyTest
{
	private static final TierProblemType PROBLEM_TYPE = TierProblemType.ACTION_DECIDABLE_BY_TOOL;

	/**
	 * Creates the test.
	 */
	public TierMeasurementConcurrencyTest()
	{
	}

	/**
	 * The sessions of a tier run at once, and no more of them than the limit: each session waits until as many sessions
	 * as the limit run together, which only happens if that many start before any ends.
	 *
	 * @throws IOException          if a session does not overlap the others
	 * @throws InterruptedException if the measurement is interrupted
	 */
	@Test
	public void sessionsOfATierRunAtOnceUpToTheLimit() throws IOException, InterruptedException
	{
		// Requirement: R-E31
		int limit = 3;
		CountDownLatch together = new CountDownLatch(limit);
		ScriptedTiers script = new ScriptedTiers().intercept(_ ->
		{
			together.countDown();
			if (!together.await(5, TimeUnit.SECONDS))
				throw new IOException("Fewer than " + limit + " sessions ran at once");
			return null;
		});

		Measured measured = script.measurement(TierJournal.none(), limit).measure(PROBLEM_TYPE, TierRig.HARNESS);

		requireThat(script.peak.get(), "peak").isEqualTo(limit);
		requireThat(script.asked.size(), "sessions").isEqualTo(6);
		requireThat(measured.entry().tier(), "tier").isEqualTo(AgentTier.LOW);
	}

	/**
	 * A measurement with a limit above 1 gives the entry and the cases of a measurement with limit 1: the answers of
	 * each tier are in the order of the cases, and the tier, the void cases, their replacements and the rounds are the
	 * same, whichever session ends first.
	 *
	 * @throws IOException          if a session fails
	 * @throws InterruptedException if the measurement is interrupted
	 */
	@Test
	public void resultsEqualThoseOfASerialRun() throws IOException, InterruptedException
	{
		// Requirement: R-E31
		for (int limit : new int[]
			{
				2, 6
			})
		{
			ScriptedTiers serial = scripted();
			ScriptedTiers concurrent = scripted();
			Measured expected = serial.measurement(TierJournal.none(), 1).measure(PROBLEM_TYPE, TierRig.HARNESS);

			Measured actual = concurrent.measurement(TierJournal.none(), limit).measure(PROBLEM_TYPE, TierRig.HARNESS);

			requireThat(expected.entry().measurement().voidedCases().size(), "voided").isEqualTo(1);
			requireThat(expected.entry().measurement().rounds().size(), "rounds").isEqualTo(2);
			requireThat(actual.entry(), "entry").isEqualTo(expected.entry());
			requireThat(actual.cases(), "cases").isEqualTo(expected.cases());
			requireThat(new TreeSet<>(concurrent.asked), "asked").isEqualTo(new TreeSet<>(serial.asked));
		}
	}

	/**
	 * Builds the script of the comparison: the low tier misses two cases, the medium tier misses one, and the high tier
	 * and every other tier miss a case that every tier gets wrong, which so is void and replaced.
	 *
	 * @return the script
	 */
	private static ScriptedTiers scripted()
	{
		return new ScriptedTiers().
			wrong(AgentTier.LOW, "case-2").wrong(AgentTier.LOW, "case-5").
			wrong(AgentTier.MEDIUM, "case-5").
			wrongAtEveryTier("case-6").
			wrong(AgentTier.LOW, "case-6-r1");
	}

	/**
	 * Once a session fails, no further session starts. The sessions that were running finish, the failure that the
	 * measurement reports is the one of the first case in the order of the cases, and the sessions of the cases that
	 * had not started never run.
	 *
	 * @throws InterruptedException if the measurement is interrupted
	 */
	@Test
	public void aFailureStartsNoFurtherSession() throws InterruptedException
	{
		// Requirement: R-E31
		CountDownLatch failed = new CountDownLatch(1);
		CountDownLatch running = new CountDownLatch(1);
		AtomicReference<Thread> failing = new AtomicReference<>();
		ScriptedTiers script = new ScriptedTiers().intercept(request ->
		{
			if (ScriptedTiers.name(request).endsWith("/case-2"))
			{
				// The other session is running, so that the failure finds one session running and four that have not started
				running.await();
				failing.set(Thread.currentThread());
				failed.countDown();
				return new SessionResult.Failed("scripted failure", List.of());
			}
			running.countDown();
			failed.await();
			// The failing session's worker records the failure and then takes every case that is left, and starts none of
			// them. It waits for more work only when none is left, so let the other session end after that
			Thread worker = failing.get();
			while (worker.getState() != Thread.State.WAITING)
				Thread.yield();
			return null;
		});

		try
		{
			script.measurement(TierJournal.none(), 2).measure(PROBLEM_TYPE, TierRig.HARNESS);
			throw new AssertionError("Expected the measurement to fail");
		}
		catch (IOException e)
		{
			requireThat(e.getMessage(), "message").contains("'case-2'").contains("did not complete");
		}
		Set<String> asked = new TreeSet<>(script.asked);
		requireThat(asked, "asked").isEqualTo(Set.of("low/case-1", "low/case-2"));
	}
}
