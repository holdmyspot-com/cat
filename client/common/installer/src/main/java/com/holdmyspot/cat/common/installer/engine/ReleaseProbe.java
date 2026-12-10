package com.holdmyspot.cat.common.installer.engine;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.installation.PluginVersion;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

/**
 * Asks the operating system about an installed release, so that an install can decide whether the release works before
 * it removes the releases that it replaces, and which programs of those releases still run.
 * <p>
 * <b>Thread Safety:</b> Implementations must be safe for the single thread that holds the harness lock to call.
 */
public interface ReleaseProbe
{
	/**
	 * Checks an installed release: the release's own installer launcher starts from the release's version folder, by
	 * its absolute path, and reports that the harness has the release installed and consistently.
	 *
	 * @param versionFolder the version folder of the release that the install installed
	 * @param version       the plugin version that the folder holds
	 * @return empty when the release passes; otherwise the reason that it failed, as a sentence without a final period
	 * @throws NullPointerException if any of the arguments are null
	 */
	Optional<String> check(Path versionFolder, PluginVersion version);

	/**
	 * Lists the programs that run now, so that an install can tell which of them run from a version folder that it
	 * deletes. A program whose executable cannot be read, such as one of another account, is not listed.
	 *
	 * @return the running programs
	 */
	List<RunningProgram> runningPrograms();

	/**
	 * A program that runs.
	 *
	 * @param id         the operating system's identifier of the program's process
	 * @param executable the absolute path of the program's executable file
	 */
	record RunningProgram(long id, Path executable)
	{
		/**
		 * Creates a running program.
		 *
		 * @param id         the operating system's identifier of the program's process
		 * @param executable the absolute path of the program's executable file
		 * @throws NullPointerException if {@code executable} is null
		 */
		public RunningProgram
		{
			requireThat(executable, "executable").isNotNull();
		}
	}
}
