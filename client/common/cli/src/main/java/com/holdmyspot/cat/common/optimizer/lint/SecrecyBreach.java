package com.holdmyspot.cat.common.optimizer.lint;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.nio.file.Path;

/**
 * A held-out location that a development session's launch does not deny reading. It is a defect of CAT, not of a prompt
 * test.
 *
 * @param kind the kind of session whose launch does not deny reading the location
 * @param path the held-out directory that the launch does not deny, or the held-out file that no held-out directory
 *             holds and the launch does not deny
 */
public record SecrecyBreach(DevelopmentSession kind, Path path)
{
	/**
	 * Creates a breach.
	 *
	 * @param kind the kind of session
	 * @param path the exposed location
	 * @throws NullPointerException if any of the arguments are null
	 */
	public SecrecyBreach
	{
		requireThat(kind, "kind").isNotNull();
		requireThat(path, "path").isNotNull();
	}

	/**
	 * Returns the breach as a notice shows it.
	 *
	 * @return the session kind and the path
	 */
	public String message()
	{
		return "A " + kind + " session's launch does not deny reading the held-out location `" + path + "`.";
	}
}
