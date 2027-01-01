package com.holdmyspot.cat.codex.secrets;

import com.holdmyspot.cat.codex.CodexPostToolUseHook;
import com.holdmyspot.cat.codex.CommandShell;
import com.holdmyspot.cat.common.SessionIgnore;
import com.holdmyspot.cat.common.Waiting;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.PrintStream;
import java.util.Map;

/**
 * Exposes to the module's tests a {@link CodexPostToolUseHook} whose session directory decides what to add to the
 * project's {@code .gitignore} from the answers that a given Git gives.
 */
@FunctionalInterface
public interface CodexPostToolUseHookAccess
{
	/**
	 * Processes one Codex PostToolUse event and writes CAT's hook response.
	 *
	 * @param args        a non-null empty command-line argument array
	 * @param shell       the shell that ran the agent's command
	 * @param environment the hook's environment
	 * @param emptying    deletes the files of a saved output's folder
	 * @param input       non-null harness hook input
	 * @param output      non-null harness hook output
	 * @param error       non-null diagnostic output
	 * @param waiting     how the hook waits between the attempts of a retried operation
	 * @param git         answers what Git ignores in the project
	 * @throws NullPointerException if any argument is null
	 */
	void run(String[] args, CommandShell shell, Map<String, String> environment,
		CodexPostToolUseHook.FolderEmptying emptying, InputStream input, OutputStream output, PrintStream error,
		Waiting waiting, SessionIgnore.GitQueries git);
}
