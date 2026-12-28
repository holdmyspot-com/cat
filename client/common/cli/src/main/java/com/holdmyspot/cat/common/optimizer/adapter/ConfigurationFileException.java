package com.holdmyspot.cat.common.optimizer.adapter;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.that;

import java.io.IOException;
import java.io.Serial;
import java.nio.file.Path;

/**
 * Thrown when a present configuration file does not supply one configuration object.
 * <p>
 * The message names the file by its absolute path and can quote its content. A caller that must not disclose that
 * content reports {@link #file()} and {@link #problem()} instead.
 */
public final class ConfigurationFileException extends IOException
{
	@Serial
	private static final long serialVersionUID = 1L;
	/**
	 * The absolute, normalized path of the file.
	 */
	private final transient Path file;
	/**
	 * Why the file does not supply an object, as a clause about "it" that quotes nothing of its content.
	 */
	private final String problem;

	/**
	 * Creates a failure.
	 *
	 * @param message what is wrong with the file, which can quote its content
	 * @param file    the file
	 * @param problem why the file does not supply an object, as a clause about "it" that quotes nothing of the file's
	 *                content
	 * @param cause   the underlying failure, or {@code null} if none occurred
	 */
	ConfigurationFileException(String message, Path file, String problem, Throwable cause)
	{
		super(message, cause);
		assert that(message, "message").isNotNull().elseThrow();
		assert that(file, "file").isNotNull().elseThrow();
		assert that(problem, "problem").isNotBlank().elseThrow();
		this.file = file.toAbsolutePath().normalize();
		this.problem = problem;
	}

	/**
	 * Returns the file.
	 *
	 * @return the absolute, normalized path of the file
	 */
	public Path file()
	{
		return file;
	}

	/**
	 * Returns why the file does not supply an object.
	 *
	 * @return a clause about "it", such as {@code it cannot be read}, that quotes nothing of the file's content
	 */
	public String problem()
	{
		return problem;
	}
}
