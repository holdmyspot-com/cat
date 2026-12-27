package com.holdmyspot.cat.common.runner.policy;

/**
 * How the paths that a session's commands may write can differ from the write roots and write denials that a
 * {@link ParentPolicy} holds, where CAT cannot read everything that the session's sandbox is configured with.
 */
public enum WriteUncertainty
{
	/**
	 * The commands may be unable to write some path inside the write roots, so no write root shows that a child may
	 * write it.
	 */
	MAY_WRITE_LESS,
	/**
	 * The commands may write a path outside the write roots, or inside a write denial, so a command that wrote a file
	 * does not show that it ran outside the sandbox.
	 */
	MAY_WRITE_MORE
}
