package com.holdmyspot.cat.codex.runner;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.codex.optimizer.CodexHookProcess;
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
	 * Returns the program that starts the sandbox.
	 *
	 * @return the program's real path
	 * @throws IOException if the program cannot be resolved
	 */
	Path launcher() throws IOException;

	/**
	 * Returns the Codex executable that installs the plugins and lists their hooks inside the sandbox.
	 *
	 * @param program     the native Codex program name
	 * @param environment the launcher environment whose {@code PATH} names the program
	 * @return the executable's real path
	 * @throws IOException if the executable cannot be resolved
	 */
	Path codex(String program, Map<String, String> environment) throws IOException;

	/**
	 * Returns the confinement of a comparison that a request server brokers to the Codex runner.
	 *
	 * @param hooks    the sandbox that starts the comparison's hooks, from the Codex executable that the request
	 *                 server chose
	 * @param launcher the program that the request server chose to start the sandbox
	 * @return the confinement
	 * @throws NullPointerException if any of the arguments are null
	 */
	static CodexHookConfinement ofBrokeredLaunch(CodexHookProcess.Sandbox hooks, Path launcher)
	{
		requireThat(hooks, "hooks").isNotNull();
		return new Bubblewrap(launcher);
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
		public Path codex(String program, Map<String, String> environment) throws IOException
		{
			return Path.of(Platform.current().findProgram(program, environment)).toRealPath();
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
			return sandbox.executable().toRealPath();
		}

		@Override
		public Path codex(String program, Map<String, String> environment) throws IOException
		{
			// On native Windows the search path holds only npm's batch file, which cannot receive quoted settings
			return sandbox.executable().toRealPath();
		}
	}
}
