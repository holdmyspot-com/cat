package com.holdmyspot.cat.claude.policy;

import com.holdmyspot.cat.claude.installer.ClaudeWriteGrants;
import com.holdmyspot.cat.claude.policy.ClaudeOption.Arity;
import com.holdmyspot.cat.claude.policy.ClaudeOption.Effect;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static com.holdmyspot.cat.claude.policy.ClaudeOption.Arity.FLAG;
import static com.holdmyspot.cat.claude.policy.ClaudeOption.Arity.OPTIONAL_VALUE;
import static com.holdmyspot.cat.claude.policy.ClaudeOption.Arity.VALUE;
import static com.holdmyspot.cat.claude.policy.ClaudeOption.Arity.VARIADIC;
import static com.holdmyspot.cat.claude.policy.ClaudeOption.Effect.ADD_DIRECTORIES;
import static com.holdmyspot.cat.claude.policy.ClaudeOption.Effect.DENIED_TOOLS;
import static com.holdmyspot.cat.claude.policy.ClaudeOption.Effect.NONE;
import static com.holdmyspot.cat.claude.policy.ClaudeOption.Effect.RESTRICTED;
import static com.holdmyspot.cat.claude.policy.ClaudeOption.Effect.SETTINGS;
import static com.holdmyspot.cat.claude.policy.ClaudeOption.Effect.SETTING_SOURCES;
import static com.holdmyspot.cat.claude.policy.ClaudeOption.Effect.UNSUPPORTED;

/**
 * The facts about the Claude Code release that CAT reads a session's sandbox policy for: its command-line options,
 * where it looks for settings, and what its sandbox lets commands write without any setting. Each fact was read from
 * that release's {@code --help} output or its bundled program. A later release may change them; correct them here.
 * <p>
 * The bundled program leaves these facts open, because the release decides them while it runs:
 * <ul>
 *   <li>Which further paths the sandbox keeps commands from writing. It names some only while it runs, such as paths
 *   in {@code .claude} and in the configuration folder and, inside a Git repository's folders, more than the hooks
 *   and the configuration. The policy therefore protects the whole {@code .claude} folder of each protected folder
 *   and the whole configuration folder, but protects no Git path other than {@link #GIT_WRITE_DENIALS} in each
 *   protected folder and, in a linked worktree that holds the working folder or a write root, its {@code .git} file,
 *   its {@code commondir} file, and the hooks and the configuration of the folder that it shares with its main
 *   worktree.</li>
 *   <li>Whether the sandbox runs on native Windows. It runs there only while a switch that an environment variable or
 *   Claude Code's servers set is on, so the policy refuses a session on native Windows whose settings turn the sandbox
 *   on, unless the managed {@code sandbox.enabledPlatforms} leaves Windows out.</li>
 *   <li>Which write roots get {@link #FOLDER_WRITE_DENIALS} and {@link #GIT_WRITE_DENIALS}. The program applies the
 *   first to the working folder, its ancestors, the user's home folder and the added folders, and the second to the
 *   repository of the working folder; CAT applies both to every write root as well.</li>
 *   <li>Whether a built-in rule keeps commands from reading a folder of {@link #BUILT_IN_HOME_WRITES}, which would
 *   take it away.</li>
 *   <li>Whether a relaunch hold keeps the sandbox on. A process that starts with {@link #RELAUNCH_SANDBOX_HOLD} set
 *   to a hold that does not leave the sandbox to the settings keeps it on only while a switch that Claude Code's
 *   servers set is on, so the policy refuses a session whose settings turn the sandbox off and whose process started
 *   with such a hold, and the reading of where commands may write takes the sandbox to be possibly on. Because the
 *   program removes the variable after reading it, CAT reads it from the environment that the process started with,
 *   which Linux and macOS report. Native Windows reports only the environment that the process has now, and Linux
 *   and macOS may hide another process's environment; the policy then refuses a session whose settings turn the sandbox
 *   off unless the managed settings or {@code --settings} set {@code sandbox.enabled} or leave the platform out, and
 *   the reading of where commands may write takes the sandbox to be possibly on.</li>
 *   <li>Whether Claude Code's servers set the sandbox switches {@code disableNoSandbox},
 *   {@code forbidUnsandboxedCommands} and {@code requireSandboxedAttempt}. The program's reader of them is stubbed in
 *   2.1.337 and returns no switch, so CAT models none of them; a later release may fill it in.</li>
 *   <li>Where the system's temporary folder of Claude Code's process is. The sandbox lets commands write
 *   {@code claude-<uid>} in it when the temporary folder inside {@code CLAUDE_CODE_TMPDIR} has a path longer than 44
 *   bytes; only {@link #FALLBACK_TEMPORARY_DIRECTORY_VARIABLE} may name it.</li>
 * </ul>
 */
final class ClaudeRelease
{
	/**
	 * The Claude Code release that the facts describe.
	 */
	static final String VERSION = "2.1.337";
	/**
	 * The command-line options. Each option of the release's {@code --help} output is listed, followed by the hidden
	 * options that hosts of the Claude Agent SDK pass and the one that Claude Code passes to a session that it resumes
	 * itself.
	 */
	static final List<ClaudeOption> OPTIONS = List.of(
		option(VARIADIC, ADD_DIRECTORIES, "--add-dir"),
		option(VALUE, NONE, "--agent"),
		option(VALUE, NONE, "--agents"),
		option(FLAG, NONE, "--allow-dangerously-skip-permissions"),
		option(VARIADIC, NONE, "--allowedTools", "--allowed-tools"),
		option(VALUE, NONE, "--append-system-prompt"),
		option(VALUE, NONE, "--autocompact"),
		option(FLAG, NONE, "--ax-screen-reader"),
		option(FLAG, NONE, "--bg", "--background"),
		// Skips hooks and changes which settings load in ways the help text does not fully state
		option(FLAG, UNSUPPORTED, "--bare"),
		option(VARIADIC, NONE, "--betas"),
		option(FLAG, NONE, "--brief"),
		option(FLAG, NONE, "--chrome"),
		// Runs the session somewhere else, under a sandbox that this computer's settings do not describe
		option(OPTIONAL_VALUE, UNSUPPORTED, "--cloud"),
		option(FLAG, NONE, "-c", "--continue"),
		option(FLAG, NONE, "--dangerously-skip-permissions"),
		option(OPTIONAL_VALUE, NONE, "-d", "--debug"),
		option(VALUE, NONE, "--debug-file"),
		option(FLAG, UNSUPPORTED, "--desktop"),
		option(FLAG, NONE, "--disable-slash-commands"),
		option(VARIADIC, DENIED_TOOLS, "--disallowedTools", "--disallowed-tools"),
		option(VALUE, NONE, "--effort"),
		option(VALUE, UNSUPPORTED, "--environment"),
		option(FLAG, NONE, "--exclude-dynamic-system-prompt-sections"),
		option(VALUE, NONE, "--fallback-model"),
		option(VARIADIC, NONE, "--file"),
		option(FLAG, NONE, "--fork-session"),
		option(FLAG, NONE, "--forward-subagent-text"),
		option(OPTIONAL_VALUE, NONE, "--from-pr"),
		option(FLAG, NONE, "-h", "--help"),
		option(FLAG, NONE, "--ide"),
		option(FLAG, NONE, "--include-hook-events"),
		option(FLAG, NONE, "--include-partial-messages"),
		option(VALUE, NONE, "--input-format"),
		option(VALUE, NONE, "--json-schema"),
		option(VALUE, NONE, "--max-budget-usd"),
		option(VARIADIC, NONE, "--mcp-config"),
		option(VALUE, NONE, "--model"),
		option(VALUE, NONE, "-n", "--name"),
		option(FLAG, NONE, "--no-chrome"),
		option(FLAG, NONE, "--no-session-persistence"),
		option(VALUE, NONE, "--output-format"),
		option(VALUE, NONE, "--permission-mode"),
		option(VALUE, NONE, "--permission-prompts"),
		option(VALUE, NONE, "--plugin-dir"),
		option(VALUE, NONE, "--plugin-url"),
		option(FLAG, NONE, "-p", "--print"),
		option(OPTIONAL_VALUE, NONE, "--prompt-suggestions"),
		option(OPTIONAL_VALUE, NONE, "--remote-control"),
		option(VALUE, NONE, "--remote-control-session-name-prefix"),
		option(FLAG, NONE, "--replay-user-messages"),
		option(FLAG, RESTRICTED, "--restricted"),
		option(OPTIONAL_VALUE, NONE, "-r", "--resume"),
		// Disables customizations; whether the user's sandbox settings still apply is not stated
		option(FLAG, UNSUPPORTED, "--safe-mode"),
		option(VALUE, NONE, "--session-id"),
		option(VALUE, SETTING_SOURCES, "--setting-sources"),
		option(VALUE, SETTINGS, "--settings"),
		option(FLAG, NONE, "--strict-mcp-config"),
		option(VALUE, NONE, "--system-prompt"),
		option(VALUE, NONE, "--system-prompt-snapshot"),
		option(OPTIONAL_VALUE, UNSUPPORTED, "--teleport"),
		option(FLAG, UNSUPPORTED, "--tmux"),
		option(VARIADIC, NONE, "--tools"),
		option(FLAG, NONE, "--verbose"),
		option(FLAG, NONE, "-v", "--version"),
		// Moves the session into a new folder that the hook environment may not name
		option(OPTIONAL_VALUE, UNSUPPORTED, "-w", "--worktree"),
		// Hidden options
		option(FLAG, NONE, "-d2e", "--debug-to-stderr"),
		option(FLAG, NONE, "--enable-auth-status"),
		option(VALUE, NONE, "--max-thinking-tokens"),
		option(VALUE, NONE, "--max-turns"),
		option(VALUE, NONE, "--permission-prompt-tool"),
		option(VALUE, NONE, "--resume-session-at"),
		option(VALUE, NONE, "--system-prompt-file"),
		option(VALUE, NONE, "--append-system-prompt-file"),
		option(VALUE, UNSUPPORTED, "--managed-settings"),
		option(VALUE, UNSUPPORTED, "--project-config-root"),
		// Added by /background to the session that it resumes, which then continues the interrupted reply
		option(FLAG, NONE, "--reply-on-resume"));
	/**
	 * The folder of the managed settings on Linux.
	 */
	static final Path LINUX_MANAGED_DIRECTORY = ClaudeWriteGrants.LINUX_MANAGED_DIRECTORY;
	/**
	 * The folder of the managed settings on macOS.
	 */
	static final Path MACOS_MANAGED_DIRECTORY = ClaudeWriteGrants.MACOS_MANAGED_DIRECTORY;
	/**
	 * The folder of the managed settings on native Windows.
	 */
	static final Path WINDOWS_MANAGED_DIRECTORY = ClaudeWriteGrants.WINDOWS_MANAGED_DIRECTORY;
	/**
	 * The folder of the Windows managed settings, which Claude Code also reads on WSL when an administrator source
	 * asks it to.
	 */
	static final Path WSL_WINDOWS_MANAGED_DIRECTORY = ClaudeWriteGrants.WSL_WINDOWS_MANAGED_DIRECTORY;
	/**
	 * The managed settings file, inside a managed settings folder.
	 */
	static final String MANAGED_FILE = ClaudeWriteGrants.MANAGED_FILE;
	/**
	 * The folder of managed settings drop-in files, inside a managed settings folder. Claude Code merges its
	 * {@code .json} files onto the managed settings file in the order of their names.
	 */
	static final String MANAGED_DROP_INS = ClaudeWriteGrants.MANAGED_DROP_INS;
	/**
	 * The copy of the settings that the user's organization manages from its server, inside Claude Code's
	 * configuration folder. It is read as managed settings whose precedence over the managed files is not known.
	 */
	static final String REMOTE_SETTINGS = ClaudeWriteGrants.REMOTE_SETTINGS;
	/**
	 * The settings key that makes Claude Code on WSL apply the Windows policy chain, including registry policies that
	 * CAT cannot read.
	 */
	static final String WSL_INHERITS_WINDOWS_SETTINGS = ClaudeWriteGrants.WSL_INHERITS_WINDOWS_SETTINGS;
	/**
	 * The folders that the sandbox lets commands write without any setting, other than the working directories. On
	 * Windows, where they name no folder that exists, they lie on the current drive.
	 */
	static final List<Path> BUILT_IN_WRITES = ClaudeWriteGrants.BUILT_IN_WRITES;
	/**
	 * The folders inside the user's home folder that the sandbox lets commands write without any setting, unless a
	 * setting keeps commands from reading them and no setting lets them read them again.
	 */
	static final List<String> BUILT_IN_HOME_WRITES = ClaudeWriteGrants.BUILT_IN_HOME_WRITES;
	/**
	 * The environment variable that names the temporary folder that Claude Code gives commands, which the sandbox lets
	 * them write.
	 */
	static final String TEMPORARY_DIRECTORY_VARIABLE = ClaudeWriteGrants.TEMPORARY_DIRECTORY_VARIABLE;
	/**
	 * The environment variable that Claude Code sets for sandboxed commands, unless it is already set, to the
	 * temporary folder that the sandbox lets them write.
	 */
	static final String FALLBACK_TEMPORARY_DIRECTORY_VARIABLE =
		ClaudeWriteGrants.FALLBACK_TEMPORARY_DIRECTORY_VARIABLE;
	/**
	 * The paths that the sandbox keeps commands from writing inside the working folder, inside its ancestors up to
	 * the user's home folder and inside each folder that commands may write.
	 */
	static final List<String> FOLDER_WRITE_DENIALS = ClaudeWriteGrants.FOLDER_WRITE_DENIALS;
	/**
	 * The paths of a Git repository that the sandbox keeps commands from writing.
	 */
	static final List<String> GIT_WRITE_DENIALS = ClaudeWriteGrants.GIT_WRITE_DENIALS;
	/**
	 * The variable through which Claude Code hands a restart of itself the state of its sandbox: a comma-separated list
	 * of words that starts with {@code on}. Claude Code sets it when it restarts itself after the project's root folder
	 * moves while its sandbox is on, reads it once when it starts, and removes it from its own environment. A value
	 * that is not empty and that leaves out {@link #HOLD_LEFT_TO_SETTINGS} keeps the sandbox on, whatever the user,
	 * project and local settings say, unless the managed settings or {@code --settings} set {@code sandbox.enabled},
	 * while a switch that Claude Code's servers set is on.
	 */
	static final String RELAUNCH_SANDBOX_HOLD = "CLAUDE_CODE_RELAUNCH_SANDBOX_HOLD";
	/**
	 * The word of {@link #RELAUNCH_SANDBOX_HOLD} that leaves the sandbox to the settings.
	 */
	static final String HOLD_LEFT_TO_SETTINGS = "isOnLeftToSettings";
	/**
	 * The settings of each scope that Claude Code loads, by the name that {@code --setting-sources} gives it.
	 */
	static final Map<String, SettingsScope> SETTING_SOURCE_NAMES = Map.of("user", SettingsScope.USER, "project",
		SettingsScope.PROJECT, "local", SettingsScope.LOCAL);

	/**
	 * Prevents instantiation.
	 */
	private ClaudeRelease()
	{
	}

	/**
	 * Returns an option.
	 *
	 * @param arity  how many of the following arguments the option takes
	 * @param effect what the option does to the session's sandbox policy
	 * @param names  the spellings of the option
	 * @return the option
	 */
	private static ClaudeOption option(Arity arity, Effect effect, String... names)
	{
		return new ClaudeOption(List.of(names), arity, effect);
	}
}
