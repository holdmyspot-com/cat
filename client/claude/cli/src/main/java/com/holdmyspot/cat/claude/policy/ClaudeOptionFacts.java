package com.holdmyspot.cat.claude.policy;

import com.holdmyspot.cat.claude.installer.ClaudeReleaseFacts;
import com.holdmyspot.cat.claude.policy.ClaudeOption.Arity;
import com.holdmyspot.cat.claude.policy.ClaudeOption.Effect;
import com.holdmyspot.cat.common.facts.HarnessFact;
import com.holdmyspot.cat.common.facts.VersionLimit;
import java.util.ArrayList;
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
 * The command line of Claude Code as far as it decides a session's sandbox policy: its options, each with the range of
 * releases that lists it, and the names that {@code --setting-sources} gives the scopes of the settings. Each fact was
 * read from the {@code --help} output or the bundled program of a scanned release.
 * <p>
 * A limit of a range is observed unless a release is known to have made the change: it is then only the oldest scanned
 * or observed release that shows it.
 */
final class ClaudeOptionFacts
{
	/**
	 * The command-line options. Each option of a scanned release's {@code --help} output is listed, followed by the
	 * hidden options that hosts of the Claude Agent SDK pass and the one that Claude Code passes to a session that it
	 * resumes itself.
	 */
	static final List<HarnessFact<ClaudeOption>> OPTIONS = options();
	/**
	 * The settings of each scope that Claude Code loads, by the name that {@code --setting-sources} gives it.
	 */
	static final Map<String, SettingsScope> SETTING_SOURCE_NAMES = Map.of("user", SettingsScope.USER, "project",
		SettingsScope.PROJECT, "local", SettingsScope.LOCAL);

	/**
	 * Prevents instantiation.
	 */
	private ClaudeOptionFacts()
	{
	}

	/**
	 * Returns the facts of the command-line options.
	 *
	 * @return the facts
	 */
	private static List<HarnessFact<ClaudeOption>> options()
	{
		List<ClaudeOption> sinceOldest = List.of(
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
			option(VALUE, UNSUPPORTED, "--project-config-root"));
		List<HarnessFact<ClaudeOption>> facts = new ArrayList<>();
		VersionLimit oldest = VersionLimit.observed("2.1.318");
		for (ClaudeOption option : sinceOldest)
			facts.add(HarnessFact.since(ClaudeReleaseFacts.HARNESS, option, oldest));
		// Added by /background to the session that it resumes, which then continues the interrupted reply
		facts.add(HarnessFact.since(ClaudeReleaseFacts.HARNESS, option(FLAG, NONE, "--reply-on-resume"),
			VersionLimit.observed("2.1.337")));
		return List.copyOf(facts);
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
