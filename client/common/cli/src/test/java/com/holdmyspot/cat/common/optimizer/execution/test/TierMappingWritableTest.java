package com.holdmyspot.cat.common.optimizer.execution.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.UnwritableFolder;
import com.holdmyspot.cat.common.optimizer.contract.RoleAgent;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.testng.annotations.Test;

/**
 * Tests that a campaign refuses to measure a tier mapping that it cannot store, and says which folder it cannot write.
 */
public final class TierMappingWritableTest
{
	/**
	 * Creates the test.
	 */
	public TierMappingWritableTest()
	{
	}

	/**
	 * A problem type that needs a measurement while the folder of the tier mapping cannot be written is refused before
	 * any session runs, because a measurement that cannot be stored spends its sessions for nothing. The error names the
	 * folder.
	 *
	 * @throws IOException if the test directory cannot be used
	 */
	@Test
	public void unwritableFolderRefusesMeasurement() throws IOException
	{
		// Requirement: R-E28
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path folder = cleanup.add(Files.createTempDirectory("tier-mapping-unwritable")).resolve("tier-mapping");
			UnwritableFolder.create(folder);
			TierRig rig = new TierRig(folder);

			IOException thrown = null;
			try
			{
				rig.tiers().tier(RoleAgent.TRIAL_FAILURE_CLASSIFIER);
			}
			catch (IOException e)
			{
				thrown = e;
			}

			requireThat(thrown, "thrown").isNotNull();
			requireThat(thrown.getMessage(), "message").contains(folder.toString()).contains("is not writable");
			requireThat(rig.sessions, "sessions").isEmpty();
		}
	}

	/**
	 * A folder that can be written, and one that does not exist yet below a folder that can be written, pass the check.
	 *
	 * @throws IOException if the test directory cannot be used
	 */
	@Test
	public void writableFolderPassesTheCheck() throws IOException
	{
		// Requirement: R-E28
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path existing = cleanup.add(Files.createTempDirectory("tier-mapping-writable"));
			new TierRig(existing).mapping.requireWritable();
			new TierRig(existing.resolve("not/yet")).mapping.requireWritable();

			requireThat(Files.isDirectory(existing.resolve("not/yet")), "created").isTrue();
		}
	}
}
