package com.holdmyspot.cat.common.secrets;

import com.holdmyspot.cat.common.optimizer.cli.HarnessTrial;
import com.holdmyspot.cat.common.optimizer.port.SessionHandle;
import com.holdmyspot.cat.common.optimizer.port.SessionRequest;
import com.holdmyspot.cat.common.optimizer.port.SessionResult;

import java.io.IOException;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Exposes the records that {@link HarnessTrial} exchanges with the owner of a trial.
 */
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

	/**
	 * Reads the trial that the installed harness runs for an owner's start record.
	 *
	 * @param json  reads the record
	 * @param start the owner's start record
	 * @return the trial's request
	 * @throws NullPointerException if any argument is null
	 * @throws IOException          if the record does not describe a supported trial
	 */
	SessionRequest startedRequest(JsonMapper json, JsonNode start) throws IOException;
}
