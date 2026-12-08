package com.holdmyspot.cat.common.optimizer.store.test;

import static com.holdmyspot.cat.common.optimizer.store.test.CampaignStoreContract.header;
import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.Yielding;
import com.holdmyspot.cat.common.optimizer.campaign.Campaign;
import com.holdmyspot.cat.common.optimizer.campaign.LogicalTrial;
import com.holdmyspot.cat.common.optimizer.campaign.Harness;
import com.holdmyspot.cat.common.optimizer.campaign.OptimizationStage;
import com.holdmyspot.cat.common.optimizer.campaign.SessionUsageRecord;
import com.holdmyspot.cat.common.optimizer.campaign.TrialState;
import com.holdmyspot.cat.common.optimizer.campaign.test.Builder;
import com.holdmyspot.cat.common.optimizer.contract.TrialProfile;
import com.holdmyspot.cat.common.optimizer.execution.AssertionVerdict;
import com.holdmyspot.cat.common.optimizer.execution.VerdictKey;
import com.holdmyspot.cat.common.optimizer.execution.VerdictRecord;
import com.holdmyspot.cat.common.optimizer.inventory.Sha256;
import com.holdmyspot.cat.common.optimizer.port.SessionRole;
import com.holdmyspot.cat.common.optimizer.store.FileCampaignStore;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import org.testng.annotations.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Tests that campaign files name the evaluator, in writing and in reading, and that they still load when an earlier
 * version wrote the evaluator.
 */
public final class EvaluatorNamesStoreTest
{
	private static final JsonMapper JSON = JsonMapper.builder().build();
	private static final String ID = "campaign-1";

	/**
	 * Creates the test.
	 */
	public EvaluatorNamesStoreTest()
	{
	}

	/**
	 * Verifies that the snapshot holds no evaluator name: its contract, its measurement conditions, its trial states and
	 * the evaluator profile of a trial are all written with the evaluator names.
	 *
	 * @throws IOException if the campaign cannot be stored
	 */
	@Test
	public void writesOnlyEvaluatorNames() throws IOException
	{
		// Requirement: R-L33
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path campaigns = cleanup.add(Files.createTempDirectory("evaluator-names"));
			FileCampaignStore store = new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer());
			store.replaceSnapshot(campaign());

			JsonNode written = JSON.readTree(Files.readString(snapshot(campaigns), UTF_8));

			requireThat(EarlierNames.find(written), "earlierNames").isEmpty();
			JsonNode conditions = written.path("identity").path("conditions");
			requireThat(conditions.has("evaluator"), "evaluator").isTrue();
			requireThat(conditions.has("evaluator_harness"), "evaluatorHarness").isTrue();
			requireThat(written.toString(), "text").contains("\"state\":\"evaluated\"");
		}
	}

	/**
	 * Verifies that a snapshot that an earlier version wrote loads, and that writing the loaded campaign again
	 * replaces every evaluator name.
	 *
	 * @throws IOException if the campaign cannot be stored or loaded
	 */
	@Test
	public void loadsEarlierNamesAndRewritesThem() throws IOException
	{
		// Requirement: R-L33
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path campaigns = cleanup.add(Files.createTempDirectory("earlier-names"));
			FileCampaignStore store = new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer());
			store.replaceSnapshot(campaign());
			Path snapshot = snapshot(campaigns);
			String current = Files.readString(snapshot, UTF_8);
			JsonNode earlier = EarlierNames.earlierForm(JSON.readTree(current));
			requireThat(EarlierNames.find(earlier), "earlierNames").isNotEmpty();
			Files.writeString(snapshot, JSON.writeValueAsString(earlier), UTF_8);

			Campaign loaded = store.load(ID).orElseThrow();
			store.replaceSnapshot(loaded);

			requireThat(Files.readString(snapshot, UTF_8), "rewritten").isEqualTo(current);
		}
	}

	/**
	 * Verifies that a snapshot that holds a condition under both its names with different values is refused, and the
	 * refusal names both.
	 *
	 * @throws IOException if the campaign cannot be stored
	 */
	@Test
	public void refusesTwoConditionNames() throws IOException
	{
		// Requirement: R-L33
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path campaigns = cleanup.add(Files.createTempDirectory("both-names"));
			FileCampaignStore store = new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer());
			store.replaceSnapshot(campaign());
			Path snapshot = snapshot(campaigns);
			ObjectNode root = (ObjectNode) JSON.readTree(Files.readString(snapshot, UTF_8));
			((ObjectNode) root.get("identity").get("conditions")).put("judge", "another-version");
			Files.writeString(snapshot, JSON.writeValueAsString(root), UTF_8);

			try
			{
				store.load(ID);
				throw new AssertionError("A condition under both names was accepted");
			}
			catch (IOException | IllegalArgumentException e)
			{
				requireThat(e.getMessage(), "message").contains("judge").contains("evaluator");
			}
		}
	}

	/**
	 * Verifies that the token usage records name the evaluator stage and role, and that a record that an earlier
	 * version wrote loads under the evaluator names.
	 *
	 * @throws IOException if a record cannot be stored or loaded
	 */
	@Test
	public void usageRecordsNameTheEvaluator() throws IOException
	{
		// Requirement: R-L33
		requireThat(SessionRole.EVALUATOR.label(), "roleLabel").isEqualTo("evaluator");
		requireThat(OptimizationStage.EVALUATOR_SELECTION.label(), "stageLabel").isEqualTo("evaluator selection");
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path campaigns = cleanup.add(Files.createTempDirectory("usage-names"));
			FileCampaignStore store = new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer());
			store.replaceSnapshot(campaign());
			SessionUsageRecord record = new SessionUsageRecord(Harness.CODEX, OptimizationStage.EVALUATOR_SELECTION,
				SessionRole.EVALUATOR.label(), "agent", "session-1", "model-a", "effort-a", null);
			store.appendSessionUsage(ID, record);
			List<Path> files;
			try (Stream<Path> stream = Files.list(campaigns.resolve(ID).resolve("session_usage")))
			{
				files = stream.toList();
			}
			requireThat(files.size(), "usageFiles").isEqualTo(1);
			Path file = files.getFirst();
			String current = Files.readString(file, UTF_8);
			requireThat(current, "usage").contains("evaluator_selection").doesNotContain("judge");
			Files.writeString(file, current.replace("evaluator_selection", "judge_selection").
				replace("\"evaluator\"", "\"judge\""), UTF_8);

			List<SessionUsageRecord> loaded = store.readSessionUsage(ID);

			requireThat(loaded, "loaded").isEqualTo(List.of(record));
		}
	}

	/**
	 * Verifies that a stored verdict names the evaluator that decided it, and that a verdict that an earlier version
	 * stored under the evaluator's name loads.
	 *
	 * @throws IOException if a verdict cannot be stored or loaded
	 */
	@Test
	public void verdictNamesTheEvaluator() throws IOException
	{
		// Requirement: R-L33
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path campaigns = cleanup.add(Files.createTempDirectory("verdict-names"));
			FileCampaignStore store = new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer());
			store.replaceSnapshot(campaign());
			VerdictKey key = new VerdictKey(Sha256.of("verdict".getBytes(UTF_8)));
			VerdictRecord verdict = new VerdictRecord(new AssertionVerdict("asks_first", null, "It asked first."),
				"evaluator-model", "high", "development trial 3 of cell safety, series 1");
			store.writeVerdict(ID, key, verdict);
			Path file = campaigns.resolve(ID).resolve("held_out").resolve("verdicts").
				resolve(key.digest().hex() + ".json");
			JsonNode written = JSON.readTree(Files.readString(file, UTF_8));
			requireThat(EarlierNames.find(written), "earlierNames").isEmpty();
			requireThat(written.path("evaluator").path("model").asString(), "model").isEqualTo("evaluator-model");

			Files.writeString(file, JSON.writeValueAsString(EarlierNames.earlierForm(written)), UTF_8);

			requireThat(store.readVerdict(ID, key), "earlier").isEqualTo(Optional.of(verdict));
		}
	}

	/**
	 * Returns a campaign that holds a trial that an evaluator decided.
	 *
	 * @return the campaign
	 */
	private static Campaign campaign()
	{
		LogicalTrial base = CampaignStoreContract.trial(5, TrialState.EVALUATED);
		LogicalTrial evaluated = new LogicalTrial(base.key(), base.testCase(), base.identity(), base.allocation(),
			base.state(), base.verdict(), base.rationale(), base.failedAssertions(), base.classification(),
			base.infrastructureFailures(), base.infrastructureAttempts(), base.observations(), base.responses(),
			base.files(), Optional.of(new TrialProfile("evaluator-model", "high")));
		return new Builder().header(header(ID)).confirmed().working(1).trial(evaluated).build();
	}

	/**
	 * Returns a campaign's snapshot.
	 *
	 * @param campaigns the directory that holds the campaigns
	 * @return the snapshot's file
	 */
	private static Path snapshot(Path campaigns)
	{
		return campaigns.resolve(ID).resolve("held_out").resolve("campaign.json");
	}
}
