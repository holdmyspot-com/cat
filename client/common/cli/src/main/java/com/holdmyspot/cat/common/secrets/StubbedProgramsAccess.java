package com.holdmyspot.cat.common.secrets;

import java.util.Set;

import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.StubbedPrograms;

/**
 * Exposes how {@link StubbedPrograms} reads the absolute paths in a script to the module's tests.
 */
@FunctionalInterface
public interface StubbedProgramsAccess
{
	/**
	 * Returns the absolute paths by which a script's text names programs of a command name, in the forms that
	 * {@link StubbedPrograms#find} describes.
	 *
	 * @param script   the script's text
	 * @param name     the command name
	 * @param platform the platform that runs the script
	 * @return the paths, each once, whether or not a file is at them, with forward slashes on Windows; they are text
	 *   because the host may be unable to name a path of another platform
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code name} is blank
	 */
	Set<String> findNamedPaths(String script, String name, Platform platform);
}
