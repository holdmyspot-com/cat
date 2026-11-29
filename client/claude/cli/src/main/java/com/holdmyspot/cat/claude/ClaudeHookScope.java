package com.holdmyspot.cat.claude;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.HookScope;
import com.holdmyspot.cat.common.SessionIgnore;
import com.holdmyspot.cat.common.Waiting;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import tools.jackson.databind.JsonNode;

/**
 * Translates Claude's hook environment at the harness boundary.
 */
final class ClaudeHookScope
{
	/**
	 * Prevents instantiation.
	 */
	private ClaudeHookScope()
	{
	}

	/**
	 * Opens a scope for one Claude hook invocation.
	 *
	 * @param environment the non-null harness hook environment
	 * @param waiting how the hook waits between the attempts of a retried operation
	 * @return the scope
	 * @throws IOException if Claude did not supply a usable plugin root or home directory, or if a CAT variable
	 *   conflicts with the plugin root
	 */
	static HookScope open(Map<String, String> environment, Waiting waiting) throws IOException
	{
		return HookScope.fromEnvironment(environment, "Claude", "CLAUDE_PLUGIN_ROOT",
			Platform.current().homeVariable(), ClaudeSessionHarness.HARNESS, waiting);
	}

	/**
	 * Opens a scope for one Claude hook invocation whose session directories decide what to add to the project's
	 * {@code .gitignore} from the answers that a given Git gives.
	 *
	 * @param environment the non-null harness hook environment
	 * @param waiting     how the hook waits between the attempts of a retried operation
	 * @param git         answers what Git ignores in the project
	 * @return the scope
	 * @throws IOException if Claude did not supply a usable plugin root or home directory, or if a CAT variable
	 *   conflicts with the plugin root
	 */
	static HookScope open(Map<String, String> environment, Waiting waiting, SessionIgnore.GitQueries git)
		throws IOException
	{
		return HookScope.fromEnvironment(environment, "Claude", "CLAUDE_PLUGIN_ROOT",
			Platform.current().homeVariable(), ClaudeSessionHarness.HARNESS, waiting, git);
	}

	/**
	 * Resolves the project directory of a Claude session: the directory that Claude started in, which Claude passes to
	 * every hook as {@code CLAUDE_PROJECT_DIR}, so that a SessionStart that fires before Claude has written the session's
	 * transcript has its project. Without the variable the project is the folder that the session's transcript names.
	 * The event's {@code cwd} is not the project: it follows each {@code cd} that the agent runs.
	 *
	 * @param scope the hook's scope
	 * @param event the hook event
	 * @param environment the hook environment
	 * @return the normalized project directory
	 * @throws NullPointerException if any of the arguments are null
	 * @throws IllegalStateException if {@code scope} is closed
	 * @throws IOException if the resolved project directory is not a directory, or the variable is unset and the
	 *   session has no usable transcript
	 */
	static Path projectDir(HookScope scope, JsonNode event, Map<String, String> environment) throws IOException
	{
		requireThat(scope, "scope").isNotNull();
		requireThat(event, "event").isNotNull();
		requireThat(environment, "environment").isNotNull();
		String launchDirectory = environment.getOrDefault("CLAUDE_PROJECT_DIR", "");
		if (launchDirectory.isEmpty())
			return scope.projectDir(event);
		Path result = Path.of(launchDirectory).toAbsolutePath().normalize();
		if (!Files.isDirectory(result))
			throw new IOException("CLAUDE_PROJECT_DIR is not a directory: " + result);
		return result;
	}
}
