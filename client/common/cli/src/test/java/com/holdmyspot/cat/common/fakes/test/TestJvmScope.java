package com.holdmyspot.cat.common.fakes.test;

import com.holdmyspot.cat.common.AbstractJvmScope;
import com.holdmyspot.cat.common.JvmScope;
import com.holdmyspot.cat.common.ExecutableFiles;
import java.nio.file.Path;

/**
 * Supplies {@link JvmScope} values with the build's temporary directory for tests. Retries yield instead of sleeping,
 * and executable retries use a test's own controlled runner when it supplies one.
 */
public final class TestJvmScope extends AbstractJvmScope
{
	/**
	 * Creates a scope from the build's {@code cat.session.temp} property, read once for this scope.
	 */
	public TestJvmScope()
	{
		this(buildTemporaryDirectory(System.getProperty("cat.session.temp")));
	}

	/**
	 * Returns the build's temporary directory from the value of its {@code cat.session.temp} property.
	 *
	 * @param value the property's value, or null if the build did not set it
	 * @return the directory
	 * @throws IllegalStateException if {@code value} is null, blank, still holds a Maven expression such as
	 *   {@code ${project.rootDirectory}}, or is not an absolute path. A directory made from such a value would be
	 *   created below whatever directory the test JVM runs in.
	 */
	public static Path buildTemporaryDirectory(String value)
	{
		if (value == null || value.isBlank())
			throw new IllegalStateException("The build did not set cat.session.temp");
		if (value.contains("${"))
		{
			throw new IllegalStateException("cat.session.temp still holds a Maven expression, so the build did not " +
				"resolve it: " + value);
		}
		Path directory = Path.of(value);
		if (!directory.isAbsolute())
			throw new IllegalStateException("cat.session.temp is not an absolute path: " + value);
		return directory;
	}

	/**
	 * Creates a scope with a test-owned temporary directory.
	 *
	 * @param temporaryDirectory the directory for temporary files
	 * @throws NullPointerException if {@code temporaryDirectory} is null
	 */
	public TestJvmScope(Path temporaryDirectory)
	{
		super(temporaryDirectory, Yielding.waiting());
	}

	/**
	 * Creates a scope with an explicitly controlled executable-file runner.
	 *
	 * @param temporaryDirectory the directory for temporary files
	 * @param executableFiles the executable-file runner, which must not sleep
	 * @throws NullPointerException if any argument is null
	 */
	public TestJvmScope(Path temporaryDirectory, ExecutableFiles executableFiles)
	{
		super(temporaryDirectory, Yielding.waiting(), executableFiles);
	}
}
