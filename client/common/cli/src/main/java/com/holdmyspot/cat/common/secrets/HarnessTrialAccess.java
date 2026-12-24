package com.holdmyspot.cat.common.secrets;

import com.holdmyspot.cat.common.optimizer.cli.HarnessTrial;
import com.holdmyspot.cat.common.optimizer.port.SessionHandle;
import com.holdmyspot.cat.common.optimizer.port.SessionResult;

import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Exposes the record with which {@link HarnessTrial} delivers a finished trial to the owner.
 */
@FunctionalInterface
public interface HarnessTrialAccess
{
	/**
	 * Builds the record that delivers a finished trial to the owner.
	 *
	 * @param json   writes the record
	 * @param handle the finished trial
	 * @param result how the trial ended
	 * @return the record, whose {@code all_agents_tool_calls} field holds the number of tool calls of the trial's root
	 *   agent and its subagents, and which has no such field if {@code handle} cannot tell that number
	 * @throws NullPointerException if any argument is null
	 */
	ObjectNode resultMessage(JsonMapper json, SessionHandle handle, SessionResult result);
}
