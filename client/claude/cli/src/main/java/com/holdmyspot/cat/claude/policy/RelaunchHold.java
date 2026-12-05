package com.holdmyspot.cat.claude.policy;

/**
 * What the environment that a session's Claude Code process started with says about a relaunch hold: the value of
 * {@value ClaudeRelease#RELAUNCH_SANDBOX_HOLD} that Claude Code sets when it restarts itself, and that may keep its
 * sandbox on although the session's settings turn it off.
 */
enum RelaunchHold
{
	/**
	 * The process started without a hold that may keep the sandbox on: the variable is absent or empty, or its value
	 * leaves the sandbox to the settings.
	 */
	NONE,
	/**
	 * The process started with a hold that may keep the sandbox on.
	 */
	HELD,
	/**
	 * The operating system does not report the environment that the process started with, so the process may have
	 * started with a hold.
	 */
	UNKNOWN
}
