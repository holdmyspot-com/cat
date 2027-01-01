package com.holdmyspot.cat.claude.secrets;

import com.holdmyspot.cat.claude.optimizer.ClaudeSessions;
import com.holdmyspot.cat.common.optimizer.adapter.Bridge;
import com.holdmyspot.cat.common.optimizer.adapter.RunnerSessions;

import java.nio.file.Path;
import java.util.List;
import java.util.function.Consumer;

/**
 * Exposes the creation of Claude session ports around a given bridge, and of their production bridge, to the
 * module's tests.
 */
public interface ClaudeSessionsAccess
{
	/**
	 * Creates a port.
	 *
	 * @param settings how the runner is configured
	 * @param bridge runs the runner's bridge
	 * @return the port
	 * @throws NullPointerException if any argument is null
	 */
	ClaudeSessions newClaudeSessions(RunnerSessions.Settings settings, Bridge bridge);

	/**
	 * Creates a port that reads the given managed settings files.
	 *
	 * @param settings how the runner is configured
	 * @param bridge runs the runner's bridge
	 * @param managedSettings the managed settings files that the host's administrator may install
	 * @return the port
	 * @throws NullPointerException if any argument is null
	 */
	ClaudeSessions newClaudeSessions(RunnerSessions.Settings settings, Bridge bridge,
		List<Path> managedSettings);

	/**
	 * Creates the bridge that a port's public constructor creates, which launches through the production Claude route.
	 *
	 * @param settings    how the runner is configured
	 * @param linkNotices receives what opening the session directory says about the links that it removed there
	 * @return the bridge
	 * @throws NullPointerException if any argument is null
	 */
	Bridge newProductionBridge(RunnerSessions.Settings settings, Consumer<String> linkNotices);
}
