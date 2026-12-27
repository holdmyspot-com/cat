package com.holdmyspot.cat.common.secrets;

import com.holdmyspot.cat.common.optimizer.cli.AbstractOptimizerCommandScope;
import com.holdmyspot.cat.common.optimizer.cli.HarnessTrial;
import com.holdmyspot.cat.common.optimizer.port.SessionHandle;
import com.holdmyspot.cat.common.optimizer.port.SessionRequest;
import com.holdmyspot.cat.common.optimizer.port.SessionResult;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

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
	 * Serves a harness trial that ends before it starts a session, such as one whose start record is refused.
	 *
	 * @param scope  the installed harness's scope
	 * @param input  the owner's records
	 * @param output receives the harness's records
	 * @return 0 if the owner received the harness's record, or 1 if writing it failed
	 * @throws NullPointerException if any argument is null
	 */
	int run(AbstractOptimizerCommandScope scope, InputStream input, OutputStream output);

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
