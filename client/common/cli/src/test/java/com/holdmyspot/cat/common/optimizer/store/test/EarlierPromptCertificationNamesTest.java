package com.holdmyspot.cat.common.optimizer.store.test;

import static com.holdmyspot.cat.common.optimizer.store.test.CampaignStoreContract.header;
import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.Yielding;
import com.holdmyspot.cat.common.optimizer.campaign.Campaign;
import com.holdmyspot.cat.common.optimizer.campaign.Candidate;
import com.holdmyspot.cat.common.optimizer.campaign.DeliveryLabel;
import com.holdmyspot.cat.common.optimizer.campaign.DeliveryRequest;
import com.holdmyspot.cat.common.optimizer.campaign.Harness;
import com.holdmyspot.cat.common.optimizer.campaign.OptimizationStage;
import com.holdmyspot.cat.common.optimizer.campaign.Outcome;
import com.holdmyspot.cat.common.optimizer.campaign.PendingDecision;
import com.holdmyspot.cat.common.optimizer.campaign.SessionUsageRecord;
import com.holdmyspot.cat.common.optimizer.campaign.test.Builder;
import com.holdmyspot.cat.common.optimizer.port.SessionRole;
import com.holdmyspot.cat.common.optimizer.report.EnumNames;
import com.holdmyspot.cat.common.optimizer.store.FileCampaignStore;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import org.testng.annotations.Test;
import tools.jackson.databind.json.JsonMapper;

/**
 * Tests that stored names write the qualified prompt certification names, and that a campaign, a usage record and a
 * delivery label that an earlier version stored under the bare names still load.
 */
public final class EarlierPromptCertificationNamesTest
{
	private static final JsonMapper JSON = JsonMapper.builder().build();
	private static final String ID = "campaign-1";
	/**
	 * The name that earlier versions stored for the outcome of a certified prompt.
	 */
	private static final String EARLIER_CERTIFIED = "certified";
	/**
	 * The name that earlier versions stored for the outcome of an improvement kept without prompt certification.
	 */
	private static final String EARLIER_IMPROVED = "improved_not_certified";
	/**
	 * The name that earlier versions stored for the outcome of a prompt accepted without prompt certification.
	 */
	private static final String EARLIER_NOT_CERTIFIED = "not_certified";
	/**
	 * The name that earlier versions stored for the optimization stage that certifies a prompt.
	 */
	private static final String EARLIER_STAGE = "certification";
	/**
	 * The type that earlier versions stored for a pending decision that reports that prompt certification is unavailable.
	 */
	private static final String EARLIER_UNAVAILABLE = "certification_unavailable";
	/**
	 * The label that earlier versions stored for a delivery of a certified prompt.
	 */
	private static final String EARLIER_CERTIFIED_LABEL = "certified";
	/**
	 * The label that earlier versions stored for a delivery of an improvement kept without prompt certification.
	 */
	private static final String EARLIER_IMPROVED_LABEL = "improved, not certified";
	/**
	 * The label that earlier versions stored for a delivery of a prompt accepted without prompt certification.
	 */
	private static final String EARLIER_NOT_CERTIFIED_LABEL = "not certified";

	/**
	 * Creates the test.
	 */
	public EarlierPromptCertificationNamesTest()
	{
	}

	/**
	 * Verifies that an outcome and an optimization stage are named by prompt certification in their
	 * stored lower-case names.
	 */
	@Test
	public void outcomesNamePromptCertification()
	{
		requireThat(EnumNames.lowerCase(Outcome.PROMPT_CERTIFIED), "promptCertified").isEqualTo("prompt_certified");
		requireThat(EnumNames.lowerCase(Outcome.IMPROVED_PROMPT_NOT_CERTIFIED), "improved").
			isEqualTo("improved_prompt_not_certified");
		requireThat(EnumNames.lowerCase(Outcome.PROMPT_NOT_CERTIFIED), "notCertified").isEqualTo("prompt_not_certified");
		requireThat(EnumNames.lowerCase(OptimizationStage.PROMPT_CERTIFICATION), "stage").isEqualTo("prompt_certification");
		requireThat(Outcome.PROMPT_CERTIFIED.label(), "label").isEqualTo("prompt certified");
		requireThat(Outcome.IMPROVED_PROMPT_NOT_CERTIFIED.label(), "improvedLabel").
			isEqualTo("improved, prompt not certified");
		requireThat(Outcome.INCONCLUSIVE.label(), "inconclusiveLabel").
			isEqualTo("prompt not certified: inconclusive");
		requireThat(Outcome.INELIGIBLE_TRIAL_EFFECT.label(), "unavailableLabel").
			isEqualTo("prompt certification unavailable: ineligible trial effect");
		requireThat(DeliveryLabel.PROMPT_CERTIFIED.label(), "deliveryLabel").isEqualTo("prompt certified");
	}

	/**
	 * Verifies that the names that an earlier version stored for an outcome and a stage parse to the same constants.
	 */
	@Test
	public void parsesEarlierOutcomeAndStageNames()
	{
		requireThat(EnumNames.parse(EARLIER_CERTIFIED, Outcome.class),
			"promptCertified").isEqualTo(Outcome.PROMPT_CERTIFIED);
		requireThat(EnumNames.parse(EARLIER_IMPROVED, Outcome.class), "improved").
			isEqualTo(Outcome.IMPROVED_PROMPT_NOT_CERTIFIED);
		requireThat(EnumNames.parse(EARLIER_NOT_CERTIFIED, Outcome.class), "notCertified").
			isEqualTo(Outcome.PROMPT_NOT_CERTIFIED);
		requireThat(EnumNames.parse(EARLIER_STAGE, OptimizationStage.class), "stage").
			isEqualTo(OptimizationStage.PROMPT_CERTIFICATION);
		requireThat(EnumNames.parse("prompt_certified", Outcome.class), "current").isEqualTo(Outcome.PROMPT_CERTIFIED);
	}

	/**
	 * Verifies that the delivery labels that an earlier version stored in a prompt certification history parse to the
	 * same labels as the current texts.
	 */
	@Test
	public void readsEarlierDeliveryLabels()
	{
		requireThat(DeliveryLabel.fromLabel(EARLIER_CERTIFIED_LABEL).orElseThrow(), "promptCertified").
			isEqualTo(DeliveryLabel.PROMPT_CERTIFIED);
		requireThat(DeliveryLabel.fromLabel(EARLIER_IMPROVED_LABEL).orElseThrow(), "improved").
			isEqualTo(DeliveryLabel.IMPROVED_PROMPT_NOT_CERTIFIED);
		requireThat(DeliveryLabel.fromLabel(EARLIER_NOT_CERTIFIED_LABEL).orElseThrow(), "notCertified").
			isEqualTo(DeliveryLabel.PROMPT_NOT_CERTIFIED);
		requireThat(DeliveryLabel.fromLabel("prompt certified").orElseThrow(), "current").
			isEqualTo(DeliveryLabel.PROMPT_CERTIFIED);
		requireThat(DeliveryLabel.fromLabel("incumbent kept").orElseThrow(), "kept").
			isEqualTo(DeliveryLabel.INCUMBENT_KEPT);
	}

	/**
	 * Verifies that a snapshot writes the qualified names of an outcome, a delivery and a pending decision, and that a
	 * snapshot that an earlier version wrote loads, and writing the loaded campaign again replaces every bare name.
	 *
	 * @throws IOException if the campaign cannot be stored or loaded
	 */
	@Test
	public void loadsEarlierCampaignNamesAndRewritesThem() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path campaigns = cleanup.add(Files.createTempDirectory("earlier-prompt-certification-names"));
			FileCampaignStore store = new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer());
			store.replaceSnapshot(campaign());
			Path snapshot = campaigns.resolve(ID).resolve("held_out").resolve("campaign.json");
			String current = Files.readString(snapshot, UTF_8);
			requireThat(current, "current").contains("\"prompt_certification_unavailable\"").
				contains("\"improved_prompt_not_certified\"").doesNotContain("\"" + EARLIER_UNAVAILABLE + "\"").
				doesNotContain("\"" + EARLIER_IMPROVED + "\"");

			String earlier = current.
				replace("\"prompt_certification_unavailable\"", "\"" + EARLIER_UNAVAILABLE + "\"").
				replace("\"improved_prompt_not_certified\"", "\"" + EARLIER_IMPROVED + "\"");
			Files.writeString(snapshot, earlier, UTF_8);

			Campaign loaded = store.load(ID).orElseThrow();
			requireThat(loaded, "loaded").isEqualTo(campaign());
			store.replaceSnapshot(loaded);

			requireThat(Files.readString(snapshot, UTF_8), "rewritten").isEqualTo(current);
		}
	}

	/**
	 * Verifies that a usage record writes the qualified name of the stage of prompt certification, and that a
	 * record that an earlier version wrote loads.
	 *
	 * @throws IOException if a record cannot be stored or loaded
	 */
	@Test
	public void loadsEarlierUsageStageName() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path campaigns = cleanup.add(Files.createTempDirectory("earlier-stage-name"));
			FileCampaignStore store = new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer());
			store.replaceSnapshot(campaign());
			SessionUsageRecord record = new SessionUsageRecord(Harness.CODEX, OptimizationStage.PROMPT_CERTIFICATION,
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
			requireThat(current, "usage").contains("\"prompt_certification\"").doesNotContain("\"prompt certification\"");
			Files.writeString(file, current.replace("\"prompt_certification\"", "\"" + EARLIER_STAGE + "\""), UTF_8);

			requireThat(store.readSessionUsage(ID), "loaded").isEqualTo(List.of(record));
		}
	}

	/**
	 * Returns a campaign that ended with an improvement kept without prompt certification, and whose pending decision
	 * reports that prompt certification is unavailable.
	 *
	 * @return the campaign
	 */
	private static Campaign campaign()
	{
		return new Builder().header(header(ID)).confirmed().working(1).
			pending(new PendingDecision.PromptCertificationUnavailable(Outcome.UNSUPPORTED_OUTPUT)).
			outcome(Outcome.IMPROVED_PROMPT_NOT_CERTIFIED).
			delivery(new DeliveryRequest(new Candidate(3, Builder.snapshot("candidate-3")), 1,
				Outcome.IMPROVED_PROMPT_NOT_CERTIFIED)).
			build();
	}
}
