package com.holdmyspot.cat.common.optimizer.execution;

import com.holdmyspot.cat.common.optimizer.port.SessionRequest;
import com.holdmyspot.cat.common.optimizer.port.SessionResult;
import com.holdmyspot.cat.common.optimizer.port.SessionRole;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Creates a prompt author session request from the contract and outcomes in a {@link PromptAuthorBrief}, for the
 * {@link Driver}.
 * <p>
 * The driver selects the contract and outcomes the prompt author may see and validates its edits. The protocol writes
 * the request and reads the prompt author's report of edits it needed but did not make.
 */
public interface PromptAuthorProtocol
{
	/**
	 * Reads the complete evidence manifest and needed edits from the prompt author's final response.
	 *
	 * @param result the completed session
	 * @return the report, or empty if its shape or required values are invalid
	 */
	Optional<PromptAuthorReport> report(SessionResult.Completed result);
	/**
	 * Lists what makes the prompt author's final response an invalid report, so that the session can correct it and the
	 * user can learn why the attempt failed.
	 *
	 * @param result the completed session
	 * @param requirements the identifiers of the requirements of the confirmed contract, which each needed edit must
	 *   name
	 * @return the problems, each starting with the JSON path of the value that it concerns or describing the response
	 *   as a whole; empty if the response is a valid report
	 * @throws NullPointerException if any of the arguments are null
	 */
	List<String> problems(SessionResult.Completed result, Set<String> requirements);

	/**
	 * Creates the session request for one prompt author attempt.
	 *
	 * @param brief what the prompt author may see
	 * @param copy the existing project directory containing the working candidate that the prompt author edits
	 * @param changed finds the hunks that the session's edits make, for the turn that lists them and for the correction
	 *   turn, which are the session's up to two follow-up turns
	 * @return a request whose role is {@link SessionRole#PROMPT_AUTHOR}
	 * @throws NullPointerException if any of the arguments are null
	 */
	SessionRequest request(PromptAuthorBrief brief, Path copy, ChangedHunks changed);

	/**
	 * Reads the edits that a prompt author reported its requirements need but that it did not make.
	 *
	 * @param result the prompt author session's result
	 * @return the needed edits in report order, or empty if the final response is not a well-formed report
	 * @throws NullPointerException if {@code result} is null
	 */
	default Optional<List<NeededEdit>> neededEdits(SessionResult.Completed result)
	{
		return report(result).map(PromptAuthorReport::neededEdits);
	}
}
