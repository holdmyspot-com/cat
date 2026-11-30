package com.holdmyspot.cat.codex.runner;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.codex.optimizer.CodexHookProcess;
import com.holdmyspot.cat.common.HarnessExecutable;
import com.holdmyspot.cat.common.Platform;
import java.io.IOException;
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
	 * @return the program's real path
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
		public Path launcher() throws IOException
		{
			return executable.toRealPath();
		}

		@Override
		public HarnessExecutable codex(String program, Map<String, String> environment) throws IOException
		{
			Platform platform = Platform.current();
			Path found = Path.of(platform.findProgram(program, environment)).toRealPath();
			return HarnessExecutable.resolve(found, platform, environment);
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
			return codex(Map.of()).program().toRealPath();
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
			return HarnessExecutable.resolve(sandbox.executable().toRealPath(), sandbox.platform(), environment);
		}
	}
}
