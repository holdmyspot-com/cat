package com.holdmyspot.cat.common.optimizer.store.test;

import static com.holdmyspot.cat.common.optimizer.store.test.CampaignStoreContract.header;
import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.Yielding;
import com.holdmyspot.cat.common.optimizer.campaign.Harness;
import com.holdmyspot.cat.common.optimizer.campaign.OptimizationStage;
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
 * Tests that the session role of the contract author's evaluator trials is stored as the evaluator trials author, and
 * that a campaign that an earlier version stored under the made-up trials author still loads.
 */
public final class EarlierEvaluatorTrialRoleNamesTest
{
	private static final JsonMapper JSON = JsonMapper.builder().build();
	private static final String ID = "campaign-1";
	/**
	 * The stored label that earlier versions wrote in a usage record for the role.
	 */
	private static final String EARLIER_LABEL = "made up trials author";
	/**
	 * The stored name that earlier versions wrote as a key of the token usage by role.
	 */
	private static final String EARLIER_NAME = "made_up_trials_author";

	/**
	 * Creates the test.
	 */
	public EarlierEvaluatorTrialRoleNamesTest()
	{
	}

	/**
	 * Verifies that the role is named by evaluator trials, in its label and in its stored lower-case name, and that the
	 * name that earlier versions stored parses to the same role.
	 */
	@Test
	public void parsesEarlierRoleName()
	{
		requireThat(SessionRole.valueOf("EVALUATOR_TRIALS_AUTHOR").label(), "label").
			isEqualTo("evaluator trials author");
		requireThat(EnumNames.parse(EARLIER_NAME, SessionRole.class).name(), "earlier").
			isEqualTo("EVALUATOR_TRIALS_AUTHOR");
		requireThat(EnumNames.parse("evaluator_trials_author", SessionRole.class).name(), "current").
			isEqualTo("EVALUATOR_TRIALS_AUTHOR");
		requireThat(EnumNames.parse("judge", SessionRole.class), "earlierEvaluator").isEqualTo(SessionRole.EVALUATOR);
	}

	/**
	 * Verifies that a usage record writes the evaluator trials author, and that a record that an earlier version
	 * wrote under the made-up trials author loads as the evaluator trials author.
	 *
	 * @throws IOException if a record cannot be stored or loaded
	 */
	@Test
	public void loadsEarlierUsageRole() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path campaigns = cleanup.add(Files.createTempDirectory("earlier-trials-author-role"));
			FileCampaignStore store = new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer());
			store.replaceSnapshot(new Builder().header(header(ID)).confirmed().working(1).build());
			SessionUsageRecord record = new SessionUsageRecord(Harness.CODEX, OptimizationStage.PROMPT_CERTIFICATION,
				SessionRole.valueOf("EVALUATOR_TRIALS_AUTHOR").label(), "agent", "session-1", "model-a", "effort-a",
				null);
			store.appendSessionUsage(ID, record);
			List<Path> files;
			try (Stream<Path> stream = Files.list(campaigns.resolve(ID).resolve("session_usage")))
			{
				files = stream.toList();
			}
			requireThat(files.size(), "usageFiles").isEqualTo(1);
			Path file = files.getFirst();
			String current = Files.readString(file, UTF_8);
			requireThat(current, "usage").contains("\"evaluator trials author\"").
				doesNotContain("\"" + EARLIER_LABEL + "\"");
			Files.writeString(file, current.replace("\"evaluator trials author\"", "\"" + EARLIER_LABEL + "\""),
				UTF_8);

			requireThat(store.readSessionUsage(ID), "loaded").isEqualTo(List.of(record));
		}
	}
}
