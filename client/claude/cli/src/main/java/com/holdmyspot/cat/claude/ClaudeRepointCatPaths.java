package com.holdmyspot.cat.claude;

import com.holdmyspot.cat.claude.installer.Activation;
import com.holdmyspot.cat.claude.layout.ClaudeInstallation;
import com.holdmyspot.cat.claude.runner.ClaudeAuthentication;
import com.holdmyspot.cat.codex.layout.CodexInstallation;
import com.holdmyspot.cat.common.CommandLineArguments;
import com.holdmyspot.cat.common.FileReplacer;
import com.holdmyspot.cat.common.Pause;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.installation.CatPathRepointer;
import com.holdmyspot.cat.common.runner.PluginDirectory;

import java.io.PrintStream;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/**
 * The {@code repoint-cat-paths} command of the Claude Code plugin, which repairs the paths in a project's scripts and
 * configuration files that lead into a replaced CAT version folder. {@link CatPathRepointer} states what the command
 * changes and prints.
 */
public final class ClaudeRepointCatPaths
{
	/**
	 * The environment variable that names Claude Code's configuration directory.
	 */
	private static final String HOME_VARIABLE = "CLAUDE_CONFIG_DIR";
	/**
	 * The environment variable that names each harness's configuration directory, mapped to that directory's default path
	 * relative to the user's home. A project may hold any of these directories, and the command leaves all of them alone.
	 */
	private static final Map<String, Path> DEFAULT_HOMES = Map.of(HOME_VARIABLE, Path.of(ClaudeAuthentication.FOLDER),
		"CODEX_HOME", CodexInstallation.defaultHome());

	/**
	 * Runs the command of the plugin that holds this code and exits with its status: 1 if no plugin holds this code.
	 *
	 * @param args the command-line arguments
	 * @throws NullPointerException if {@code args} is null
	 */
	public static void main(String[] args)
	{
		List<String> arguments = List.of(CommandLineArguments.recover(args));
		Path plugin;
		try
		{
			plugin = PluginDirectory.of(ClaudeRepointCatPaths.class);
		}
		catch (IllegalStateException e)
		{
			System.err.println(e.getMessage());
			System.exit(1);
			return;
		}
		System.exit(run(plugin, Platform.current().environment(System.getenv()), arguments,
			FileReplacer.retrying(Pause::sleeping), System.out, System.err));
	}

	/**
	 * Runs the command of one installed plugin.
	 *
	 * @param plugin      the plugin's version folder, which determines the installation
	 * @param environment the environment variables
	 * @param args        the command-line arguments
	 * @param replacer    replaces each changed file
	 * @param out         the standard output
	 * @param err         the standard error
	 * @return the exit status
	 * @throws NullPointerException if any of the arguments are null
	 */
	public static int run(Path plugin, Map<String, String> environment, List<String> args, FileReplacer replacer,
		PrintStream out, PrintStream err)
	{
		CatPathRepointer repointer = new CatPathRepointer(plugin, ClaudeInstallation::new,
			home -> new Activation().installed(home).version(), HOME_VARIABLE, DEFAULT_HOMES, environment,
			Platform.current(), replacer, out, err);
		return repointer.run(args);
	}

	/**
	 * Prevents instantiation.
	 */
	private ClaudeRepointCatPaths()
	{
	}
}
