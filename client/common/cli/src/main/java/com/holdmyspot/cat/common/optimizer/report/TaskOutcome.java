package com.holdmyspot.cat.common.optimizer.report;

/**
 * How a task ended. A task is one trial with every session that ran it.
 */
public enum TaskOutcome
{
	/**
	 * The trial was evaluated and passed.
	 */
	COMPLETED_CORRECTLY,
	/**
	 * The trial was evaluated and failed.
	 */
	FAILED,
	/**
	 * The trial has no outcome: it waits, runs, was interrupted, or was dropped before it was evaluated.
	 */
	INCOMPLETE,
	/**
	 * No trial record describes the task, so nothing shows how it ended.
	 */
	UNKNOWN
}
