package com.holdmyspot.cat.common.optimizer.port;

import java.util.Optional;

/**
 * Chooses more turns for a session from its replies to the turns that its request lists and to the turns that this
 * follow-up chose before.
 */
@FunctionalInterface
public interface FollowUp
{
	/**
	 * Returns the number of turns that this follow-up may send after the session's last listed turn.
	 *
	 * @return the number of turns, at least one
	 */
	default int maxTurns()
	{
		return 1;
	}

	/**
	 * Returns the turn to send after the session's latest turn. The session asks again after each turn that it sends,
	 * up to {@link #maxTurns()} turns.
	 *
	 * @param result the session's result after its latest turn
	 * @return the turn, or empty to end the session
	 * @throws NullPointerException if {@code result} is null
	 */
	Optional<String> next(SessionResult.Completed result);
}
