package com.holdmyspot.cat.common.installer.engine;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.runner.policy.ApprovedKeyHelperPrograms;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * The files in a home folder that install makes read-only to a harness's sessions: the shell startup files and the
 * file in which the user adds programs that a key helper may run.
 * <p>
 * Each harness runs CAT's request server outside its sandbox when a command names it by its absolute path, after it
 * strips a few wrapper words such as {@code nohup}. A session that could write a startup file could define a function
 * under such a wrapper's name there, and the shell that runs the next such command would load it and run the session's
 * own code outside the sandbox. A session that could write the file of added programs could approve its own code as a
 * key helper of a session that it asks CAT to start, and a key helper runs outside every sandbox.
 */
public final class ReadOnlyHomeFiles
{
	/**
	 * The names of the startup files that Bash and Zsh read from the home folder.
	 */
	private static final List<String> STARTUP_FILE_NAMES = List.of(".bashrc", ".bash_profile", ".bash_login",
		".bash_logout", ".profile", ".zshrc", ".zshenv", ".zprofile", ".zlogin");

	/**
	 * Prevents instantiation.
	 */
	private ReadOnlyHomeFiles()
	{
	}

	/**
	 * Returns the files of a home folder that install makes read-only, whether or not they exist.
	 *
	 * @param userHome the absolute home folder
	 * @return the files, in a stable order
	 * @throws NullPointerException     if {@code userHome} is null
	 * @throws IllegalArgumentException if {@code userHome} is relative
	 */
	public static List<Path> in(Path userHome)
	{
		requireThat(userHome, "userHome").isAbsolute();
		Path home = userHome.normalize();
		List<Path> files = new ArrayList<>();
		for (String name : STARTUP_FILE_NAMES)
			files.add(home.resolve(name));
		files.add(ApprovedKeyHelperPrograms.additionsFile(home));
		return List.copyOf(files);
	}
}
