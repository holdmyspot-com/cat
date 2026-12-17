package com.holdmyspot.cat.common.optimizer.execution;

import java.io.IOException;

/**
 * Signals that a session of evaluator selection gave no answer that CAT can use because the session was refused: the
 * provider or the request server refused or ended the session, or CAT refuses the verdict that an assertion evaluator
 * gave. Output of the contract author that CAT refuses, and a session that CAT itself interrupted, are not such
 * refusals.
 */
public final class RefusedSessionException extends IOException
{
	private static final long serialVersionUID = 1L;

	/**
	 * Creates a refusal.
	 *
	 * @param message what was refused
	 */
	public RefusedSessionException(String message)
	{
		super(message);
	}
}
