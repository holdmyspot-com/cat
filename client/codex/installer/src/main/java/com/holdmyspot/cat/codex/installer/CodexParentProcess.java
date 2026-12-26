package com.holdmyspot.cat.codex.installer;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.runner.policy.ProcessDescription;
import java.util.List;
import java.util.Optional;

/**
 * Finds the Codex process that runs a command, among the command's parent processes.
 */
public final class CodexParentProcess
{
	/**
	 * Prevents construction.
	 */
	private CodexParentProcess()
	{
	}

	/**
	 * Returns the nearest Codex process among the processes that run a command, skipping a process whose argv[0]
	 * basename is {@code codex-linux-sandbox}.
	 *
	 * @param ancestors the processes that run the command, from its parent up
	 * @return the nearest process whose executable is Codex's and whose argv[0] basename is not
	 *   {@code codex-linux-sandbox}, or empty if no such process exists
	 * @throws NullPointerException if {@code ancestors} is null
	 */
	public static Optional<ProcessDescription> nearest(List<ProcessDescription> ancestors)
	{
		requireThat(ancestors, "ancestors").isNotNull();
		return ancestors.stream().
			filter(process -> isCodex(process.command().orElse(""))).
			filter(process -> !isCodexSandbox(process.argumentZero().orElse(""))).
			findFirst();
	}

	/**
	 * Indicates whether argv[0] names the Codex sandbox helper.
	 *
	 * @param argumentZero the first command-line argument
	 * @return {@code true} if its basename is {@code codex-linux-sandbox}
	 */
	private static boolean isCodexSandbox(String argumentZero)
	{
		String name = argumentZero.replaceAll("^.*[/\\\\]", "");
		return name.equals("codex-linux-sandbox");
	}

	/**
	 * Indicates whether an executable is Codex's.
	 *
	 * @param executable the path of the executable
	 * @return {@code true} if its name is {@code codex} or {@code codex.exe}
	 */
	private static boolean isCodex(String executable)
	{
		String name = executable.replaceAll("^.*[/\\\\]", "");
		return name.equals("codex") || name.equals("codex.exe");
	}
}
