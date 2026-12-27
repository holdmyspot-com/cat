package com.holdmyspot.cat.codex.runner;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.codex.optimizer.CodexHookProcess;
import com.holdmyspot.cat.common.HarnessExecutable;
import com.holdmyspot.cat.common.Platform;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.Map;

/**
 * The sandbox that confines Codex while it installs a startup-hook comparison's plugins and lists their hooks.
 */
public sealed interface CodexHookConfinement
{
	/**
	 * Returns the program that starts the sandbox. A Codex that npm installed starts it as its native program.
	 *
	 * @return the absolute path to start, in which the symbolic links that lead to the program are kept, so that a
	 *         caller can check who may change them
	 * @throws IOException if the program cannot be resolved, or it is npm's Codex launcher and its native program is
	 *                     missing
	 */
	Path launcher() throws IOException;

	/**
	 * Returns the Codex program that installs the plugins and lists their hooks inside the sandbox. A Codex that npm
	 * installed is its native program, with the variables that npm's launcher sets.
	 *
	 * @param program     the Codex program name
	 * @param environment the launcher environment whose {@code PATH} names the program
	 * @return the program
	 * @throws IOException if the program cannot be resolved, or it is npm's launcher and its native program is
	 *                     missing
	 */
	HarnessExecutable codex(String program, Map<String, String> environment) throws IOException;

	/**
	 * Returns the confinement of a comparison that a request server brokers to the Codex runner: bubblewrap on Linux,
	 * and on macOS Codex's own sandbox, which the hooks run in too.
	 *
	 * @param hooks    the sandbox that starts the comparison's hooks, from the Codex executable that the request
	 *                 server chose
	 * @param launcher the program that the request server chose to start the sandbox: bubblewrap on Linux, and
	 *                 elsewhere the Codex executable itself
	 * @return the confinement
	 * @throws NullPointerException if any of the arguments are null
	 * @throws IOException          if the launch names another program than the Codex executable to start the sandbox
	 *                              off Linux, the hooks run on native Windows, where the request server selects no
	 *                              Windows implementation of the sandbox
	 */
	static CodexHookConfinement ofBrokeredLaunch(CodexHookProcess.Sandbox hooks, Path launcher) throws IOException
	{
		requireThat(hooks, "hooks").isNotNull();
		requireThat(launcher, "launcher").isNotNull();
		Platform platform = hooks.platform();
		if (platform.isWindows())
		{
			throw new IOException("A request server brokers no startup-hook comparison to the Codex runner on " +
				"native Windows, where it selects no Windows implementation of Codex's sandbox.");
		}
		if (platform.isLinux())
			return new Bubblewrap(launcher);
		if (!launcher.equals(hooks.executable()))
		{
			throw new IOException("Off Linux the brokered startup-hook comparison must start Codex's sandbox from " +
				"its Codex executable " + hooks.executable() + ", not " + launcher + ".");
		}
		return new CodexSandbox(hooks);
	}

	/**
	 * Bubblewrap, which puts scratch copies over the files that Codex writes in the owner's home.
	 *
	 * @param executable the bubblewrap executable
	 */
	record Bubblewrap(Path executable) implements CodexHookConfinement
	{
		/**
		 * Creates the confinement.
		 *
		 * @param executable the bubblewrap executable
		 * @throws NullPointerException if {@code executable} is null
		 */
		public Bubblewrap
		{
			requireThat(executable, "executable").isNotNull();
		}

		@Override
		public Path launcher()
		{
			return executable.toAbsolutePath();
		}

		@Override
		public HarnessExecutable codex(String program, Map<String, String> environment) throws IOException
		{
			Platform platform = Platform.current();
			return resolve(Path.of(platform.findProgram(program, environment)), platform, environment);
		}
	}

	/**
	 * Codex's own sandbox, which starts the hooks of the comparison, and whose Codex also installs the plugins and
	 * lists their hooks.
	 *
	 * @param sandbox the native Codex executable and the settings that choose its Windows implementation
	 */
	record CodexSandbox(CodexHookProcess.Sandbox sandbox) implements CodexHookConfinement
	{
		/**
		 * Creates the confinement.
		 *
		 * @param sandbox the native Codex executable and the settings that choose its Windows implementation
		 * @throws NullPointerException if {@code sandbox} is null
		 */
		public CodexSandbox
		{
			requireThat(sandbox, "sandbox").isNotNull();
		}

		@Override
		public Path launcher() throws IOException
		{
			return codex(Map.of()).program();
		}

		@Override
		public HarnessExecutable codex(String program, Map<String, String> environment) throws IOException
		{
			// The sandbox's own Codex installs the plugins, whatever program the search path names
			return codex(environment);
		}

		/**
		 * Returns the sandbox's own Codex program.
		 *
		 * @param environment the launcher environment
		 * @return the program
		 * @throws IOException if the program cannot be resolved, or it is npm's launcher and its native program is
		 *                     missing
		 */
		private HarnessExecutable codex(Map<String, String> environment) throws IOException
		{
			return resolve(sandbox.executable(), sandbox.platform(), environment);
		}
	}

	/**
	 * Returns the program that runs a Codex, keeping the symbolic links in the path that names it.
	 *
	 * @param codex       the Codex program or launcher
	 * @param platform    the platform that Codex runs on
	 * @param environment the launcher environment
	 * @return the program, at an absolute path
	 * @throws IOException if {@code codex} does not exist or cannot be read, or it is npm's launcher and its native
	 *                     program is missing
	 */
	private static HarnessExecutable resolve(Path codex, Platform platform, Map<String, String> environment)
		throws IOException
	{
		Path named = codex.toAbsolutePath();
		if (!Files.exists(named))
			throw new NoSuchFileException(named.toString());
		return HarnessExecutable.resolve(named, platform, environment);
	}
}
