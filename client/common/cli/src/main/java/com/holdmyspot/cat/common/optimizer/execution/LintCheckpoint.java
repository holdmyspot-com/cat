package com.holdmyspot.cat.common.optimizer.execution;

import java.io.IOException;
import java.util.Map;

/**
 * Keeps the progress of lint trials while they run, so that a process that ends before they do, such as one that a
 * failed host turn or a killed command stops, loses only the trials in flight.
 */
@FunctionalInterface
public interface LintCheckpoint
{
	/**
	 * Keeps the lint trials as they stand: before a new trial launches, after each observer decision and when a trial
	 * ends. A test whose trials have not all ended holds the trials that ended and says why it is unfinished, so that a
	 * later run keeps them.
	 *
	 * @param results the lint trials of each prompt test that has them, by prompt test, in contract order
	 * @throws NullPointerException if {@code results} is null
	 * @throws IOException          if the results cannot be kept
	 */
	void save(Map<String, LintResult> results) throws IOException;
}
