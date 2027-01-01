package com.holdmyspot.cat.codex.secrets;

import com.holdmyspot.cat.codex.optimizer.CodexSessions;
import com.holdmyspot.cat.common.optimizer.adapter.Bridge;
import com.holdmyspot.cat.common.optimizer.adapter.RunnerSessions;
import java.util.function.Consumer;

/**
 * Exposes the creation of Codex session ports around a given bridge, and of their production bridge, to the
 * module's tests.
 */
public interface CodexSessionsAccess
{
	/**
	 * Creates a port.
	 *
	 * @param settings how the runner is configured
	 * @param bridge runs the runner's bridge
	 * @return the port
	 * @throws NullPointerException if any argument is null
	 */
	CodexSessions newCodexSessions(RunnerSessions.Settings settings, Bridge bridge);

	/**
	 * Creates the bridge that a port's public constructor creates, which launches through the production Codex route.
	 *
	 * @param settings    how the runner is configured
	 * @param linkNotices receives what opening the session directory says about the links that it removed there
	 * @return the bridge
	 * @throws NullPointerException if any argument is null
	 */
	Bridge newProductionBridge(RunnerSessions.Settings settings, Consumer<String> linkNotices);
}
