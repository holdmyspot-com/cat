package com.holdmyspot.cat.common.optimizer.execution.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.Yielding;
import com.holdmyspot.cat.common.optimizer.campaign.Harness;
import com.holdmyspot.cat.common.optimizer.contract.Contract;
import com.holdmyspot.cat.common.optimizer.contract.PromptTest;
import com.holdmyspot.cat.common.optimizer.contract.test.ContractFixtures;
import com.holdmyspot.cat.common.optimizer.execution.SelectionHarness;
import com.holdmyspot.cat.common.optimizer.execution.SelectionSessions;
import com.holdmyspot.cat.common.optimizer.execution.TunedAssertionCache;
import com.holdmyspot.cat.common.optimizer.execution.TunedAssertionCacheFiles;
import com.holdmyspot.cat.common.optimizer.port.AssertionEvaluatorTiers;
import com.holdmyspot.cat.common.optimizer.port.SessionResult;
import com.holdmyspot.cat.common.optimizer.port.SessionRole;
import com.holdmyspot.cat.common.optimizer.proposal.DeliveredCalibration;
import com.holdmyspot.cat.common.optimizer.proposal.RecordedSelection;
import com.holdmyspot.cat.common.optimizer.proposal.SelectionFile;
import com.holdmyspot.cat.common.optimizer.proposal.SelectionRun;
import com.holdmyspot.cat.common.optimizer.store.FileCampaignStore;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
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
			Rig rig = new Rig(root, script, CAMPAIGN);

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
		// Requirement: R-L25
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("selection-run"));
			SelectionScript script = new SelectionScript(fixture, _ -> "pass",
				rewriting -> SelectionScript.rewriteAll(fixture, rewriting));
			Rig rig = new Rig(root, script, CAMPAIGN);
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
				contains(SelectionFixture.ASSERTION_ID).contains("The provider is unavailable.").
				contains("`start`").doesNotContain("xhigh");
			requireThat(script.requests(SessionRole.EVALUATOR_TRIALS_AUTHOR).size(), "authoredBefore").isEqualTo(1);
			stopped.set(false);

			SelectionRun.Result second = rig.run(flaky);

			requireThat(second.notices(), "secondNotices").isEmpty();
			requireThat(second.selections().size(), "secondSelections").isEqualTo(1);
			requireThat(script.requests(SessionRole.EVALUATOR_TRIALS_AUTHOR).size(), "authoredAfter").isEqualTo(1);
		}
	}

	/**
	 * A campaign whose store holds no cache for an assertion reuses the cache that an earlier campaign delivered in the
	 * project's calibration folder, and tunes nothing.
	 *
	 * @throws IOException          if a directory cannot be used
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test
	public void anotherCampaignReusesDeliveredCache() throws IOException, InterruptedException
	{
		// Requirement: R-L28
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("selection-run"));
			SelectionScript script = new SelectionScript(fixture, _ -> "pass",
				rewriting -> SelectionScript.rewriteAll(fixture, rewriting));
			Rig earlier = new Rig(Files.createDirectory(root.resolve("earlier")), script, CAMPAIGN);
			earlier.run(script);
			int authored = script.requests(SessionRole.EVALUATOR_TRIALS_AUTHOR).size();
			requireThat(authored, "authored").isEqualTo(1);
			TunedAssertionCache cache = earlier.store.readTunedAssertionCaches(CAMPAIGN, fixture.test.id()).
				get(SelectionFixture.ASSERTION_ID);
			Path project = Files.createDirectory(root.resolve("delivered"));
			Path testDirectory = Path.of("prompts");
			Path folder = project.resolve(testDirectory).resolve(TunedAssertionCacheFiles.FOLDER).
				resolve(SelectionFixture.ASSERTION_ID);
			for (Map.Entry<String, byte[]> file : TunedAssertionCacheFiles.write(fixture.json, cache).entrySet())
			{
				Path target = folder.resolve(file.getKey());
				Files.createDirectories(target.getParent());
				Files.write(target, file.getValue());
			}
			DeliveredCalibration delivered = DeliveredCalibration.ofProject(fixture.json, project,
				Map.of(fixture.test.id(), testDirectory));
			Rig later = new Rig(Files.createDirectory(root.resolve("later")), script, "later-campaign");

			SelectionRun.Result result = later.run(script, delivered);

			requireThat(result.notices(), "notices").isEmpty();
			requireThat(result.selections().size(), "selections").isEqualTo(1);
			requireThat(script.requests(SessionRole.EVALUATOR_TRIALS_AUTHOR).size(), "authoredAfter").
				isEqualTo(authored);
		}
	}

	/**
	 * A campaign whose store holds a cache for an assertion keeps it, whatever the project's calibration folder holds.
	 *
	 * @throws IOException          if a directory cannot be used
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test
	public void campaignCacheWinsOverDeliveredCache() throws IOException, InterruptedException
	{
		// Requirement: R-L28
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("selection-run"));
			SelectionScript script = new SelectionScript(fixture, _ -> "pass",
				rewriting -> SelectionScript.rewriteAll(fixture, rewriting));
			Rig rig = new Rig(Files.createDirectory(root.resolve("campaign")), script, CAMPAIGN);
			rig.run(script, DeliveredCalibration.none());
			int authored = script.requests(SessionRole.EVALUATOR_TRIALS_AUTHOR).size();
			Files.delete(rig.directory.resolve(SelectionFile.NAME));
			Path project = Files.createDirectory(root.resolve("delivered"));
			Path folder = Files.createDirectories(project.resolve("prompts").resolve(
				TunedAssertionCacheFiles.FOLDER).resolve(SelectionFixture.ASSERTION_ID));
			Files.writeString(folder.resolve(TunedAssertionCacheFiles.TUNING), "not json");
			DeliveredCalibration delivered = DeliveredCalibration.ofProject(fixture.json, project,
				Map.of(fixture.test.id(), Path.of("prompts")));

			SelectionRun.Result result = rig.run(script, delivered);

			requireThat(result.notices(), "notices").isEmpty();
			requireThat(result.selections().size(), "selections").isEqualTo(1);
			requireThat(script.requests(SessionRole.EVALUATOR_TRIALS_AUTHOR).size(), "authoredAfter").
				isEqualTo(authored);
		}
	}

	/**
	 * A malformed delivered calibration folder keeps the xhigh tier deciding the assertion and says where the folder is.
	 *
	 * @throws IOException          if a directory cannot be used
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test
	public void malformedDeliveredCacheIsReported() throws IOException, InterruptedException
	{
		// Requirement: R-L28
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("selection-run"));
			SelectionScript script = new SelectionScript(fixture, _ -> "pass",
				rewriting -> SelectionScript.rewriteAll(fixture, rewriting));
			Path project = Files.createDirectory(root.resolve("delivered"));
			Path folder = Files.createDirectories(project.resolve("prompts").resolve(
				TunedAssertionCacheFiles.FOLDER).resolve(SelectionFixture.ASSERTION_ID));
			Files.writeString(folder.resolve(TunedAssertionCacheFiles.TUNING), "not json");
			DeliveredCalibration delivered = DeliveredCalibration.ofProject(fixture.json, project,
				Map.of(fixture.test.id(), Path.of("prompts")));
			Rig rig = new Rig(Files.createDirectory(root.resolve("campaign")), script, CAMPAIGN);

			SelectionRun.Result result = rig.run(script, delivered);

			requireThat(result.selections(), "selections").isEmpty();
			requireThat(result.notices().size(), "notices").isEqualTo(1);
			requireThat(result.notices().getFirst(), "notice").contains(TunedAssertionCacheFiles.TUNING);
		}
	}

	/**
	 * The four assertion evaluator agents of a harness.
	 *
	 * @return one row for each agent
	 */
	@DataProvider
	public Object[][] agents()
	{
		return new Object[][]
			{
				{"assertion-evaluator-low"},
				{"assertion-evaluator-medium"},
				{"assertion-evaluator-high"},
				{"assertion-evaluator-xhigh"}
			};
	}

	/**
	 * A harness that lacks any of the four assertion evaluator agents fails evaluator selection with a notice that names
	 * the missing agent, before any session starts, and records no selection, so no assertion is evaluated by the xhigh
	 * tier alone.
	 *
	 * @param missing the agent that the harness does not define
	 * @throws IOException          if a directory cannot be used
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(dataProvider = "agents")
	public void harnessMissingAnAgentFails(String missing) throws IOException, InterruptedException
	{
		// Requirement: R-L32
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("selection-run"));
			SelectionScript script = new SelectionScript(fixture, _ -> "pass",
				rewriting -> SelectionScript.rewriteAll(fixture, rewriting));
			AssertionEvaluatorTiers lacking = agent ->
			{
				if (agent.equals(missing))
					return Optional.empty();
				return fixture.tiers.resolve(agent);
			};
			Rig rig = new Rig(root, script, CAMPAIGN, lacking);

			SelectionRun.Result result = rig.run(script);

			requireThat(result.selections(), "selections").isEmpty();
			requireThat(result.notices().size(), "notices").isEqualTo(1);
			requireThat(result.notices().getFirst(), "notice").contains(missing);
			requireThat(script.everything, "sessions").isEmpty();
			requireThat(rig.store.readTunedAssertionCaches(CAMPAIGN, fixture.test.id()).keySet(), "caches").
				isEmpty();
			requireThat(new SelectionFile(rig.directory, fixture.json, Yielding.fileReplacer()).read(),
				"stored").isEmpty();
		}
	}

	/**
	 * The selections of different assertions run side by side: the probe holds the first two sessions of the contract
	 * author that write evaluator trials until both have started, which sessions of one assertion at a time cannot do.
	 * Each assertion's selection and cache are stored.
	 *
	 * @throws IOException          if a directory cannot be used
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test
	public void assertionsAreSelectedSideBySide() throws IOException, InterruptedException
	{
		// Requirement: R-L40
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("selection-run"));
			SelectionScript script = new SelectionScript(fixture, _ -> "pass",
				rewriting -> SelectionScript.rewriteAll(fixture, rewriting));
			Rig rig = new Rig(root, script, assertionTests(), 2);
			ConcurrencyProbe probe = new ConcurrencyProbe(script, SessionRole.EVALUATOR_TRIALS_AUTHOR, 2,
				Duration.ofSeconds(5));

			SelectionRun.Result result = rig.run(probe);

			requireThat(result.notices(), "notices").isEmpty();
			requireThat(result.selections().size(), "selections").isEqualTo(3);
			requireThat(probe.highest(), "highest").isEqualTo(2);
			for (PromptTest test : assertionTests())
			{
				requireThat(rig.store.readTunedAssertionCaches(CAMPAIGN, test.id()).keySet(), test.id()).
					isEqualTo(Set.of(SelectionFixture.ASSERTION_ID));
			}
			requireThat(new SelectionFile(rig.directory, fixture.json, Yielding.fileReplacer()).read(),
				"stored").isEqualTo(result.selections());
		}
	}

	/**
	 * Assertions whose selections run side by side end with the selections, the notices and the stored file that they
	 * end with when the assertions run one after another, in the order of the plan, whichever assertion finishes first.
	 * The first and the third assertion cannot finish, and the second one can.
	 *
	 * @throws IOException          if a directory cannot be used
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test
	public void parallelRunEndsWithSerialSelections() throws IOException, InterruptedException
	{
		// Requirement: R-L41
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			List<String> serial = outcomeOf(cleanup.add(Files.createTempDirectory("selection-run")), 1);
			List<String> parallel = outcomeOf(cleanup.add(Files.createTempDirectory("selection-run")), 4);

			requireThat(parallel, "parallel").isEqualTo(serial);
			requireThat(serial.size(), "lines").isEqualTo(3);
			requireThat(serial.getFirst(), "selected").contains("selected");
		}
	}

	/**
	 * Runs selection for three assertions, of which the first and the third cannot finish.
	 *
	 * @param root   an existing directory that holds the campaign
	 * @param window the most sessions that run at once
	 * @return the selected assertions in order, then each notice in order, then the stored selections, as text
	 * @throws IOException          if a directory cannot be used
	 * @throws InterruptedException if the test is interrupted
	 */
	private List<String> outcomeOf(Path root, int window) throws IOException, InterruptedException
	{
		SelectionScript script = new SelectionScript(fixture, _ -> "pass",
			rewriting -> SelectionScript.rewriteAll(fixture, rewriting));
		List<PromptTest> tests = assertionTests();
		Rig rig = new Rig(root, script, tests, window);
		SelectionSessions failing = request ->
		{
			if (request.role() == SessionRole.EVALUATOR && !request.turns().getFirst().contains(
				tests.get(1).evaluatedAssertions().getFirst().statement(Map.of())))
			{
				return new SessionResult.Failed("The provider is unavailable.", List.of());
			}
			return script.run(request);
		};

		SelectionRun.Result result = rig.run(failing);

		List<String> lines = new ArrayList<>();
		lines.add("selected " + result.selections().stream().map(selection -> selection.testId() + "/" +
			selection.assertionId() + "/" + selection.harness() + "/" + selection.resolution().model()).
			toList());
		lines.add("notices " + result.notices().stream().map(notice -> notice.replaceAll("'t[0-9]+'", "'t'")).
			toList());
		lines.add("stored " + new SelectionFile(rig.directory, fixture.json, Yielding.fileReplacer()).read().equals(
			result.selections()));
		return lines;
	}

	/**
	 * Returns three prompt tests that differ in their identifiers and in the text of their assertion.
	 *
	 * @return the prompt tests
	 */
	private List<PromptTest> assertionTests()
	{
		return List.of(fixture.test("brief_answer_first", "The first answer is short."),
			fixture.test("brief_answer_second", "The second answer is brief."),
			fixture.test("brief_answer_third", "The third answer is concise."));
	}

	/**
	 * The harnesses, store and directories of one campaign.
	 */
	private final class Rig
	{
		private final String campaign;
		private final Path directory;
		private final Path tuningStore;
		private final Path project;
		private final FileCampaignStore store;
		private final Contract contract;
		private final SelectionHarness harness;
		private final AssertionEvaluatorTiers tiers;
		private final int window;

		/**
		 * Creates the rig.
		 *
		 * @param root   an existing directory that holds the campaign
		 * @param script   the sessions of the harness's evaluator
		 * @param campaign the campaign's identifier
		 * @throws IOException if a directory cannot be created
		 */
		Rig(Path root, SelectionScript script, String campaign) throws IOException
		{
			this(root, script, campaign, fixture.tiers);
		}

		/**
		 * Creates the rig for a contract of several prompt tests.
		 *
		 * @param root     an existing directory that holds the campaign
		 * @param script   the sessions of the harness's evaluator
		 * @param tests    the contract's prompt tests
		 * @param window   the most sessions that run at once
		 * @throws IOException if a directory cannot be created
		 */
		Rig(Path root, SelectionScript script, List<PromptTest> tests, int window) throws IOException
		{
			this(root, script, CAMPAIGN, fixture.tiers, tests, window);
		}

		/**
		 * Creates the rig.
		 *
		 * @param root     an existing directory that holds the campaign
		 * @param script   the sessions of the harness's evaluator
		 * @param campaign the campaign's identifier
		 * @param tiers    resolves the harness's assertion evaluator agents
		 * @throws IOException if a directory cannot be created
		 */
		Rig(Path root, SelectionScript script, String campaign, AssertionEvaluatorTiers tiers) throws IOException
		{
			this(root, script, campaign, tiers, List.of(fixture.test), 1);
		}

		/**
		 * Creates the rig.
		 *
		 * @param root     an existing directory that holds the campaign
		 * @param script   the sessions of the harness's evaluator
		 * @param campaign the campaign's identifier
		 * @param tiers    resolves the harness's assertion evaluator agents
		 * @param tests    the contract's prompt tests
		 * @param window   the most sessions that run at once
		 * @throws IOException if a directory cannot be created
		 */
		Rig(Path root, SelectionScript script, String campaign, AssertionEvaluatorTiers tiers, List<PromptTest> tests,
			int window) throws IOException
		{
			this(root, script, campaign, tiers, tests, window, root.resolve("tuning"));
		}

		/**
		 * Creates the rig.
		 *
		 * @param root        an existing directory that holds the campaign
		 * @param script      the sessions of the harness's evaluator
		 * @param campaign    the campaign's identifier
		 * @param tiers       resolves the harness's assertion evaluator agents
		 * @param tests       the contract's prompt tests
		 * @param window      the most sessions that run at once
		 * @param tuningStore the project's tuning store, which another rig may share
		 * @throws IOException if a directory cannot be created
		 */
		Rig(Path root, SelectionScript script, String campaign, AssertionEvaluatorTiers tiers, List<PromptTest> tests,
			int window, Path tuningStore) throws IOException
		{
			this.campaign = campaign;
			this.tuningStore = tuningStore;
			this.tiers = tiers;
			this.window = window;
			Path campaigns = Files.createDirectory(root.resolve("campaigns"));
			this.directory = Files.createDirectory(campaigns.resolve(campaign));
			this.project = Files.createDirectory(root.resolve("project"));
			this.store = new FileCampaignStore(campaigns, fixture.json, Yielding.fileReplacer());
			this.contract = new Contract(List.of(fixture.requirement), tests,
				ContractFixtures.profiles(List.of(fixture.requirement), tests), fixture.evaluator,
				List.of(), Contract.DEFAULT_MINIMUM_PASS_RATE, 7);
			this.harness = fixture.harness("claude", tiers, script, root);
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
			return run(sessions, DeliveredCalibration.none());
		}

		/**
		 * Runs selection for the campaign's contract.
		 *
		 * @param sessions  runs every session
		 * @param delivered the calibration that the project delivered
		 * @return the result
		 * @throws IOException          if a directory cannot be used
		 * @throws InterruptedException if the test is interrupted
		 */
		SelectionRun.Result run(SelectionSessions sessions, DeliveredCalibration delivered)
			throws IOException, InterruptedException
		{
			Map<Harness, SelectionHarness> harnesses = new LinkedHashMap<>();
			harnesses.put(Harness.CLAUDE, new SelectionHarness(harness.name(), harness.protocol(), harness.evaluator(),
				harness.tiers(), sessions));
			return new SelectionRun(fixture.json, Yielding.fileReplacer(), fixture.clock, store, campaign, directory,
				tuningStore, delivered, window).
				run(contract, sessions, harnesses, () -> project, (_, agent) ->
			{
				try
				{
					return tiers.resolve(agent);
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
