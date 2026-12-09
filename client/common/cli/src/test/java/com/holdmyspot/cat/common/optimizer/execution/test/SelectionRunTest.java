package com.holdmyspot.cat.common.optimizer.execution.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.Yielding;
import com.holdmyspot.cat.common.optimizer.campaign.Harness;
import com.holdmyspot.cat.common.optimizer.contract.Contract;
import com.holdmyspot.cat.common.optimizer.contract.test.ContractFixtures;
import com.holdmyspot.cat.common.optimizer.execution.SelectionHarness;
import com.holdmyspot.cat.common.optimizer.execution.SelectionSessions;
import com.holdmyspot.cat.common.optimizer.port.SessionResult;
import com.holdmyspot.cat.common.optimizer.port.SessionRole;
import com.holdmyspot.cat.common.optimizer.proposal.RecordedSelection;
import com.holdmyspot.cat.common.optimizer.proposal.SelectionFile;
import com.holdmyspot.cat.common.optimizer.proposal.SelectionRun;
import com.holdmyspot.cat.common.optimizer.store.FileCampaignStore;
import org.testng.annotations.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Tests that a campaign selects the evaluator of each evaluated assertion that has no valid selection, stores what it
 * selected, and resumes a selection that stopped without repeating a completed session.
 */
public final class SelectionRunTest
{
	private static final String CAMPAIGN = "campaign";
	private final SelectionFixture fixture = new SelectionFixture();

	/**
	 * A pending assertion is selected, its selection and cache are stored, and a second run starts no session.
	 *
	 * @throws IOException          if a directory cannot be used
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test
	public void pendingAssertionIsSelectedAndStored() throws IOException, InterruptedException
	{
		// Requirement: R-L28
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("selection-run"));
			SelectionScript script = new SelectionScript(fixture, _ -> "pass",
				rewriting -> SelectionScript.rewriteAll(fixture, rewriting));
			Rig rig = new Rig(root, script);

			SelectionRun.Result first = rig.run(script);

			requireThat(first.notices(), "notices").isEmpty();
			requireThat(first.selections().size(), "selections").isEqualTo(1);
			RecordedSelection selection = first.selections().getFirst();
			requireThat(selection.harness(), "harness").isEqualTo(Harness.CLAUDE);
			requireThat(selection.assertionId(), "assertion").isEqualTo(SelectionFixture.ASSERTION_ID);
			requireThat(new SelectionFile(rig.directory, fixture.json, Yielding.fileReplacer()).read(),
				"stored").isEqualTo(first.selections());
			requireThat(rig.store.readTunedAssertionCaches(CAMPAIGN, fixture.test.id()).keySet(), "caches").
				isEqualTo(Set.of(SelectionFixture.ASSERTION_ID));
			int sessions = script.everything.size();

			SelectionRun.Result second = rig.run(script);

			requireThat(second.selections(), "secondSelections").isEqualTo(first.selections());
			requireThat(script.everything.size(), "sessionsAfterSecondRun").isEqualTo(sessions);
		}
	}

	/**
	 * A selection that stops after some sessions leaves the assertion without a valid selection and says so, and the
	 * run that follows repeats no session that completed.
	 *
	 * @throws IOException          if a directory cannot be used
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test
	public void restartRepeatsNoCompletedSession() throws IOException, InterruptedException
	{
		// Requirement: R-L28
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("selection-run"));
			SelectionScript script = new SelectionScript(fixture, _ -> "pass",
				rewriting -> SelectionScript.rewriteAll(fixture, rewriting));
			Rig rig = new Rig(root, script);
			AtomicBoolean stopped = new AtomicBoolean(true);
			SelectionSessions flaky = request ->
			{
				if (request.role() == SessionRole.EVALUATOR && stopped.get())
					return new SessionResult.Failed("The provider is unavailable.", List.of());
				return script.run(request);
			};

			SelectionRun.Result first = rig.run(flaky);

			requireThat(first.selections(), "selections").isEmpty();
			requireThat(first.notices().size(), "notices").isEqualTo(1);
			requireThat(first.notices().getFirst(), "notice").contains(fixture.test.id()).
				contains(SelectionFixture.ASSERTION_ID).contains("The provider is unavailable.");
			requireThat(script.requests(SessionRole.MADE_UP_TRIALS_AUTHOR).size(), "authoredBefore").isEqualTo(1);
			stopped.set(false);

			SelectionRun.Result second = rig.run(flaky);

			requireThat(second.notices(), "secondNotices").isEmpty();
			requireThat(second.selections().size(), "secondSelections").isEqualTo(1);
			requireThat(script.requests(SessionRole.MADE_UP_TRIALS_AUTHOR).size(), "authoredAfter").isEqualTo(1);
		}
	}

	/**
	 * The harnesses, store and directories of one campaign.
	 */
	private final class Rig
	{
		private final Path directory;
		private final Path project;
		private final FileCampaignStore store;
		private final Contract contract;
		private final SelectionHarness harness;

		/**
		 * Creates the rig.
		 *
		 * @param root   an existing directory that holds the campaign
		 * @param script the sessions of the harness's evaluator
		 * @throws IOException if a directory cannot be created
		 */
		Rig(Path root, SelectionScript script) throws IOException
		{
			Path campaigns = Files.createDirectory(root.resolve("campaigns"));
			this.directory = Files.createDirectory(campaigns.resolve(CAMPAIGN));
			this.project = Files.createDirectory(root.resolve("project"));
			this.store = new FileCampaignStore(campaigns, fixture.json, Yielding.fileReplacer());
			this.contract = new Contract(List.of(fixture.requirement), List.of(fixture.test),
				ContractFixtures.profiles(List.of(fixture.requirement), List.of(fixture.test)), fixture.evaluator,
				List.of(), Contract.DEFAULT_MINIMUM_PASS_RATE, 7);
			this.harness = fixture.harness("claude", fixture.tiers, script, root);
		}

		/**
		 * Runs selection for the campaign's contract.
		 *
		 * @param sessions runs every session
		 * @return the result
		 * @throws IOException          if a directory cannot be used
		 * @throws InterruptedException if the test is interrupted
		 */
		SelectionRun.Result run(SelectionSessions sessions) throws IOException, InterruptedException
		{
			Map<Harness, SelectionHarness> harnesses = new LinkedHashMap<>();
			harnesses.put(Harness.CLAUDE, new SelectionHarness(harness.name(), harness.protocol(), harness.evaluator(),
				harness.tiers(), sessions));
			return new SelectionRun(fixture.json, Yielding.fileReplacer(), fixture.clock, store, CAMPAIGN, directory).
				run(contract, sessions, harnesses, () -> project, (_, agent) ->
			{
				try
				{
					return fixture.tiers.resolve(agent);
				}
				catch (InterruptedException e)
				{
					Thread.currentThread().interrupt();
					throw new IOException(e);
				}
			});
		}
	}
}
