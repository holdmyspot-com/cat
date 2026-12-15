package com.holdmyspot.cat.common.optimizer.execution.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.FileReplacer;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.Yielding;
import com.holdmyspot.cat.common.optimizer.contract.AgentTier;
import com.holdmyspot.cat.common.optimizer.contract.ProblemTypeCase;
import com.holdmyspot.cat.common.optimizer.contract.TierProblemType;
import com.holdmyspot.cat.common.optimizer.contract.TierRun;
import com.holdmyspot.cat.common.optimizer.execution.FileTierJournal;
import com.holdmyspot.cat.common.optimizer.execution.TierJournal;
import com.holdmyspot.cat.common.optimizer.execution.TierMeasurement.Measured;
import com.holdmyspot.cat.common.optimizer.port.SessionResult;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;

/**
 * Tests the journal that lets a measurement that failed run again without repeating the sessions that completed.
 */
public final class TierJournalTest
{
	private static final TierProblemType PROBLEM_TYPE = TierProblemType.ACTION_DECIDABLE_BY_TOOL;
	private static final FileReplacer REPLACER = Yielding.fileReplacer();

	/**
	 * Creates the test.
	 */
	public TierJournalTest()
	{
	}

	/**
	 * Returns the limits on the number of sessions that run at once: one, which runs them in order, and three.
	 *
	 * @return one row for each limit
	 */
	@DataProvider
	public Object[][] limits()
	{
		return new Object[][]
			{
				{1},
				{3}
			};
	}

	/**
	 * A measurement that fails part way, and then runs again on the same journal, repeats no session that completed and
	 * does not ask the contract author again. It gives the entry and the cases of a measurement that nothing
	 * interrupted.
	 *
	 * @param limit the most sessions that run at once
	 * @throws IOException          if the test directory cannot be used
	 * @throws InterruptedException if a measurement is interrupted
	 */
	@Test(dataProvider = "limits")
	public void rerunRepeatsNoCompletedSession(int limit) throws IOException, InterruptedException
	{
		// Requirement: R-E32
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("tier-journal")).resolve("journal");
			ScriptedTiers uninterrupted = scripted();
			Measured expected = uninterrupted.measurement(TierJournal.none(), 1).measure(PROBLEM_TYPE, TierRig.HARNESS);
			ScriptedTiers interrupted = scripted().intercept(request ->
			{
				if (ScriptedTiers.name(request).equals("low/case-5"))
					return new SessionResult.Failed("scripted failure", List.of());
				return null;
			});
			try
			{
				interrupted.measurement(new FileTierJournal(TierRig.JSON, REPLACER, directory, "release"), limit).
					measure(PROBLEM_TYPE, TierRig.HARNESS);
				throw new AssertionError("Expected the first measurement to fail");
			}
			catch (IOException e)
			{
				requireThat(e.getMessage(), "message").contains("'case-5'");
			}
			int completed = interrupted.asked.size() - 1;
			requireThat(completed, "completed").isGreaterThan(0);
			ScriptedTiers rerun = scripted();

			Measured actual = rerun.measurement(new FileTierJournal(TierRig.JSON, REPLACER, directory, "release"), limit).
				measure(PROBLEM_TYPE, TierRig.HARNESS);

			requireThat(actual.entry(), "entry").isEqualTo(expected.entry());
			requireThat(actual.cases(), "cases").isEqualTo(expected.cases());
			requireThat(rerun.asked.size() + completed, "sessionsInBothRuns").isEqualTo(uninterrupted.asked.size());
			requireThat(interrupted.authorWrites.get() + rerun.authorWrites.get(), "authorWrites").isEqualTo(1);
			requireThat(rerun.authorReplacements.get(), "rerunReplacements").isEqualTo(1);
		}
	}

	/**
	 * A measurement that fails in the round that runs after the contract author replaced its void cases repeats neither
	 * the replacement nor any session of the round before it.
	 *
	 * @throws IOException          if the test directory cannot be used
	 * @throws InterruptedException if a measurement is interrupted
	 */
	@Test
	public void rerunKeepsTheReplacementOfVoidCases() throws IOException, InterruptedException
	{
		// Requirement: R-E32
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("tier-journal")).resolve("journal");
			ScriptedTiers interrupted = scripted().intercept(request ->
			{
				if (ScriptedTiers.name(request).equals("low/case-1-r1"))
					return new SessionResult.Failed("scripted failure", List.of());
				return null;
			});
			try
			{
				interrupted.measurement(new FileTierJournal(TierRig.JSON, REPLACER, directory, "release"), 1).
					measure(PROBLEM_TYPE, TierRig.HARNESS);
				throw new AssertionError("Expected the first measurement to fail");
			}
			catch (IOException e)
			{
				requireThat(e.getMessage(), "message").contains("'case-1-r1'");
			}
			requireThat(interrupted.authorReplacements.get(), "replacements").isEqualTo(1);
			ScriptedTiers rerun = scripted();

			rerun.measurement(new FileTierJournal(TierRig.JSON, REPLACER, directory, "release"), 1).
				measure(PROBLEM_TYPE, TierRig.HARNESS);

			requireThat(rerun.authorWrites.get(), "writes").isEqualTo(0);
			requireThat(rerun.authorReplacements.get(), "replacements").isEqualTo(0);
			// The sessions of the round that failed: the low and medium tier ask each of the six cases again
			requireThat(rerun.asked.size(), "sessions").isEqualTo(12);
		}
	}

	/**
	 * A rerun that takes the answers of a tier from the journal still gives the model and the effort that the harness
	 * reported for that tier's sessions, which the journal kept beside the answers.
	 *
	 * @throws IOException          if the test directory cannot be used
	 * @throws InterruptedException if a measurement is interrupted
	 */
	@Test
	public void rerunKeepsTheObservedModel() throws IOException, InterruptedException
	{
		// Requirement: R-I197
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("tier-journal")).resolve("journal");
			ScriptedTiers interrupted = scripted().intercept(request ->
			{
				if (ScriptedTiers.name(request).equals("medium/case-6"))
					return new SessionResult.Failed("scripted failure", List.of());
				return null;
			});
			try
			{
				interrupted.measurement(new FileTierJournal(TierRig.JSON, REPLACER, directory, "release"), 1).
					measure(PROBLEM_TYPE, TierRig.HARNESS);
				throw new AssertionError("Expected the first measurement to fail");
			}
			catch (IOException e)
			{
				requireThat(e.getMessage(), "message").contains("'case-6'");
			}
			ScriptedTiers rerun = scripted();

			Measured actual = rerun.measurement(new FileTierJournal(TierRig.JSON, REPLACER, directory, "release"), 1).
				measure(PROBLEM_TYPE, TierRig.HARNESS);

			requireThat(rerun.asked.contains("low/case-1"), "lowRanAgain").isFalse();
			for (List<TierRun> round : actual.entry().measurement().rounds())
			{
				for (TierRun run : round)
				{
					requireThat(run.observedModel(), run.tier().suffix() + "Model").isEqualTo(run.model());
					requireThat(run.observedEffort(), run.tier().suffix() + "Effort").isEqualTo(run.effort());
				}
			}
		}
	}

	/**
	 * A result that a journal with another fingerprint recorded is not used, because the agent definitions or prompts
	 * that it depends on have changed.
	 *
	 * @throws IOException          if the test directory cannot be used
	 * @throws InterruptedException if a measurement is interrupted
	 */
	@Test
	public void resultsOfAnotherFingerprintAreNotUsed() throws IOException, InterruptedException
	{
		// Requirement: R-E32
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("tier-journal")).resolve("journal");
			scripted().measurement(new FileTierJournal(TierRig.JSON, REPLACER, directory, "first build"), 1).
				measure(PROBLEM_TYPE, TierRig.HARNESS);
			ScriptedTiers other = scripted();

			other.measurement(new FileTierJournal(TierRig.JSON, REPLACER, directory, "second build"), 1).
				measure(PROBLEM_TYPE, TierRig.HARNESS);

			requireThat(other.authorWrites.get(), "writes").isEqualTo(1);
			requireThat(other.asked.isEmpty(), "askedNothing").isFalse();
		}
	}

	/**
	 * A journal returns what it recorded, finds nothing for another key, and records nothing until it is asked to.
	 *
	 * @throws IOException if the test directory cannot be used
	 */
	@Test
	public void journalReturnsWhatItRecorded() throws IOException
	{
		// Requirement: R-E32
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("tier-journal")).resolve("journal");
			FileTierJournal journal = new FileTierJournal(TierRig.JSON, REPLACER, directory, "release");
			List<ProblemTypeCase> cases = TierRig.cases(PROBLEM_TYPE, 6, "").cases();
			requireThat(Files.exists(directory), "createdEarly").isFalse();
			requireThat(journal.answer("a"), "emptyAnswer").isEqualTo(Optional.empty());

			journal.recordAnswer("a", PROBLEM_TYPE.label());
			journal.recordCases("c", cases);

			requireThat(journal.answer("a"), "answer").isEqualTo(Optional.of(PROBLEM_TYPE.label()));
			requireThat(journal.answer("b"), "otherAnswer").isEqualTo(Optional.empty());
			requireThat(journal.cases("c"), "cases").isEqualTo(Optional.of(cases));
			try (Stream<Path> files = Files.list(directory))
			{
				requireThat(files.count(), "files").isEqualTo(2L);
			}
		}
	}

	/**
	 * Builds the script of the measurement: the low tier misses a case that the medium tier answers, so that the
	 * measurement runs two tiers, and every tier misses a case, which so is void and replaced and run again, and the low
	 * tier misses the replacement.
	 *
	 * @return the script
	 */
	private static ScriptedTiers scripted()
	{
		return new ScriptedTiers().
			wrong(AgentTier.LOW, "case-2").
			wrongAtEveryTier("case-1").
			wrong(AgentTier.LOW, "case-1-r1");
	}
}
