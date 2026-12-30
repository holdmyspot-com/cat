package com.holdmyspot.cat.common.runner.policy.test;

import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.runner.policy.HostAccess;
import com.holdmyspot.cat.common.runner.policy.ParentPolicy;
import com.holdmyspot.cat.common.runner.policy.PluginAccess;
import com.holdmyspot.cat.common.runner.policy.SessionRefusedException;
import com.holdmyspot.cat.common.test.WindowsShares;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.testng.annotations.Test;

/**
 * Tests which plugin folders {@link PluginAccess} lets a session have another session load a plugin from.
 */
public final class PluginAccessTest
{
	/**
	 * Creates the test.
	 */
	public PluginAccessTest()
	{
	}

	/**
	 * Verifies that a plugin folder that is named on a share is refused when the asking session is sandboxed, although
	 * its commands may write no folder, with a message that says what to do.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test(expectedExceptions = SessionRefusedException.class, expectedExceptionsMessageRegExp =
		"CAT does not run the plugin .*starts with two separators.*copy the plugin to a folder on a drive.*")
	public void refusesPluginOnShare() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-plugin-")).toRealPath();
			Path plugin = WindowsShares.pathOnShare(Files.createDirectory(root.resolve("plugin")));
			ParentPolicy sandboxed = new ParentPolicy(true, List.of(), List.of(), List.of(), List.of(), HostAccess.ALL,
				false, List.of());

			PluginAccess.requireTrusted(plugin, List.of(sandboxed));
		}
	}
}
