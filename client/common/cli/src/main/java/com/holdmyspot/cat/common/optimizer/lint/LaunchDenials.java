package com.holdmyspot.cat.common.optimizer.lint;

import java.nio.file.Path;
import java.util.Set;

/**
 * Says what the launch of each kind of development session denies reading.
 */
@FunctionalInterface
public interface LaunchDenials
{
	/**
	 * Returns the locations that the launch of a session of a kind denies the session reading.
	 *
	 * @param kind the kind of session
	 * @return the denied locations; a denied directory covers every file below it
	 * @throws NullPointerException if {@code kind} is null
	 * @throws java.io.UncheckedIOException if the launch's configuration cannot be read
	 */
	Set<Path> deniedReads(DevelopmentSession kind);
}
