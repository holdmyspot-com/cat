package com.holdmyspot.cat.common.optimizer.execution.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.Yielding;
import com.holdmyspot.cat.common.optimizer.execution.TrialTasks;
import com.holdmyspot.cat.common.optimizer.report.TrialProgress;
import com.holdmyspot.cat.common.optimizer.store.FileCampaignStore;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.testng.annotations.Test;
import tools.jackson.databind.json.JsonMapper;

/**
 * Tests {@link TrialTasks}.
 */
public final class TrialTasksTest
{
	private static final JsonMapper JSON = JsonMapper.builder().build();
	private static final String CAMPAIGN = "campaign-trial-tasks";

	/**
	 * A trial record that cannot be read does not stop the usage report, because the report can still show everything
	 * that the session usage records say. The result holds no trial and states why.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void unreadableTrialRecordDoesNotThrow() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path campaigns = cleanup.add(Files.createTempDirectory("cat-trial-tasks-"));
			Path trials = FileCampaignStore.heldOutDirectory(campaigns, CAMPAIGN).resolve("trials");
			Files.createDirectories(trials);
			Files.writeString(trials.resolve("bad.json"), "this is not a trial record", UTF_8);
			FileCampaignStore store = new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer());

			TrialProgress progress = TrialTasks.read(store, CAMPAIGN);

			requireThat(progress.tasks(), "tasks").isEmpty();
			requireThat(progress.unreadable(), "unreadable").contains("bad.json").contains("is not valid JSON");
		}
	}
}
