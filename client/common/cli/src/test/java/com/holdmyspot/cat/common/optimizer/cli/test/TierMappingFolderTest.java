package com.holdmyspot.cat.common.optimizer.cli.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.UnwritableFolder;
import com.holdmyspot.cat.common.fakes.test.Yielding;
import com.holdmyspot.cat.common.installation.CapacityLocks;
import com.holdmyspot.cat.common.optimizer.campaign.Harness;
import com.holdmyspot.cat.common.optimizer.port.test.FakeSessionPort;
import com.holdmyspot.cat.common.optimizer.store.TierMapping;
import com.holdmyspot.cat.common.optimizer.store.test.TierMappingFixture;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.testng.annotations.Test;
import tools.jackson.databind.json.JsonMapper;

/**
 * Tests the folder in which a command stores the tier mapping, with the scope that a command chooses it with and not a
 * folder that the test names.
 */
public final class TierMappingFolderTest
{
	/**
	 * Creates the test.
	 */
	public TierMappingFolderTest()
	{
	}

	/**
	 * A command in a sandboxed session stores the tier mapping that a measurement found. The sandbox of a Claude Code
	 * session, and the profile of a Codex session, keep every command from writing the plugin data folder, so a mapping
	 * stored there fails with "Read-only file system" and no campaign can start. The test makes the plugin data folder
	 * unwritable, stores a mapping through the scope's folder and reads it back.
	 *
	 * @throws IOException if the test directories cannot be used
	 */
	@Test
	public void storesMappingWhilePluginDataIsUnwritable() throws IOException
	{
		// Requirement: R-E28
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory("tier-mapping-folder-project-"));
			Path home = cleanup.add(Files.createTempDirectory("tier-mapping-folder-home-"));
			UnwritableFolder.create(home.resolve("plugins/data/cat-cat"));
			String harness = Harness.CLAUDE.commandName();
			try (TestOptimizerCommandScope<FakeSessionPort> scope = TestOptimizerCommandScope.of(Harness.CLAUDE,
				project))
			{
				scope.useHome(home);
				TierMapping mapping = new TierMapping(JsonMapper.builder().build(), Yielding.fileReplacer(),
					scope.tierMappingFolder());

				TierMappingFixture.seed(mapping, harness, scope.roleAgents());

				requireThat(mapping.readEntries(harness), "entries").isNotEmpty();
			}
		}
	}

	/**
	 * The folder of the stored tier mapping is below the user's CAT lock directory, the one place outside the project
	 * that the installer lets every sandboxed command write, and not in the harness's plugin data.
	 *
	 * @throws IOException if the test directories cannot be used
	 */
	@Test
	public void folderIsBelowCatLockDirectory() throws IOException
	{
		// Requirement: R-E28
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory("tier-mapping-folder-project-"));
			Path home = cleanup.add(Files.createTempDirectory("tier-mapping-folder-home-"));
			for (Harness harness : Harness.values())
			{
				try (TestOptimizerCommandScope<FakeSessionPort> scope = TestOptimizerCommandScope.of(harness, project))
				{
					scope.useHome(home);

					requireThat(scope.tierMappingFolder(), "folder").
						isEqualTo(CapacityLocks.root(home).resolve("tier-mapping"));
				}
			}
		}
	}
}
