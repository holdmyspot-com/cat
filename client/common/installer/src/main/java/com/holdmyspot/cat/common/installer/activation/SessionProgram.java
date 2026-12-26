package com.holdmyspot.cat.common.installer.activation;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.nio.file.Path;
import java.util.Optional;

/**
 * The harness program of the session whose command runs the installer.
 *
 * @param program the program that runs the session, or empty if CAT cannot identify it
 */
public record SessionProgram(Optional<Path> program)
{
	/**
	 * Creates the program of a session.
	 *
	 * @param program the program that runs the session, or empty if CAT cannot identify it
	 * @throws NullPointerException if {@code program} is null
	 */
	public SessionProgram
	{
		requireThat(program, "program").isNotNull();
	}
}
