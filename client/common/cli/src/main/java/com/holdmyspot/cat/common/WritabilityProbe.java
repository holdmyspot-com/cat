package com.holdmyspot.cat.common;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/**
 * Tests, in the harness's own sandbox, whether commands can write a folder. It settles the folders that CAT's reading
 * of the sandbox's settings leaves uncertain.
 */
@FunctionalInterface
public interface WritabilityProbe
{
	/**
	 * The answer of a write test for one folder.
	 */
	sealed interface Result
	{
		/**
		 * The test created a file in the folder, so a command can write it.
		 */
		enum Created implements Result
		{
			/**
			 * The only instance.
			 */
			INSTANCE
		}

		/**
		 * The sandbox refused to create a file in the folder, so a command cannot write it.
		 *
		 * @param reason the operating system's reason
		 */
		record Refused(String reason) implements Result
		{
			/**
			 * Creates the answer.
			 *
			 * @param reason the operating system's reason
			 * @throws NullPointerException     if {@code reason} is null
			 * @throws IllegalArgumentException if {@code reason} is blank
			 */
			public Refused
			{
				requireThat(reason, "reason").isNotBlank();
			}
		}

		/**
		 * The test did not run for the folder, so nothing is known about it.
		 *
		 * @param cause why the test did not run
		 */
		record CouldNotRun(String cause) implements Result
		{
			/**
			 * Creates the answer.
			 *
			 * @param cause why the test did not run
			 * @throws NullPointerException     if {@code cause} is null
			 * @throws IllegalArgumentException if {@code cause} is blank
			 */
			public CouldNotRun
			{
				requireThat(cause, "cause").isNotBlank();
			}
		}
	}

	/**
	 * Tests whether commands can write each folder. A folder that the answer leaves out, and a failure to run the test,
	 * leave the folder uncertain.
	 *
	 * @param folders the absolute folders to test, which are not empty
	 * @return the answer for each folder that it tested
	 * @throws IOException if the test could not run
	 */
	Map<Path, Result> test(List<Path> folders) throws IOException;
}
