package com.holdmyspot.cat.codex.policy;

import com.holdmyspot.cat.codex.installer.CodexReleaseFacts;
import com.holdmyspot.cat.codex.policy.CodexOption.Arity;
import com.holdmyspot.cat.codex.policy.CodexOption.Effect;
import com.holdmyspot.cat.common.facts.HarnessFact;
import com.holdmyspot.cat.common.facts.VersionLimit;
import java.util.ArrayList;
import java.util.List;

import static com.holdmyspot.cat.codex.policy.CodexOption.Arity.FLAG;
import static com.holdmyspot.cat.codex.policy.CodexOption.Arity.VALUE;
import static com.holdmyspot.cat.codex.policy.CodexOption.Arity.VALUES;
import static com.holdmyspot.cat.codex.policy.CodexOption.Effect.ADD_DIRECTORY;
import static com.holdmyspot.cat.codex.policy.CodexOption.Effect.APPROVE_FOR_ME;
import static com.holdmyspot.cat.codex.policy.CodexOption.Effect.BYPASS;
import static com.holdmyspot.cat.codex.policy.CodexOption.Effect.DISABLE;
import static com.holdmyspot.cat.codex.policy.CodexOption.Effect.ENABLE;
import static com.holdmyspot.cat.codex.policy.CodexOption.Effect.IGNORE_USER_CONFIG;
import static com.holdmyspot.cat.codex.policy.CodexOption.Effect.NONE;
import static com.holdmyspot.cat.codex.policy.CodexOption.Effect.OVERRIDE;
import static com.holdmyspot.cat.codex.policy.CodexOption.Effect.PROFILE;
import static com.holdmyspot.cat.codex.policy.CodexOption.Effect.REMOTE_SERVER;
import static com.holdmyspot.cat.codex.policy.CodexOption.Effect.SANDBOX_MODE;
import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

/**
 * The command line of Codex as far as it decides a session's sandbox policy: its options and its commands, each with
 * the range of releases that has it.
 * <p>
 * A limit of a range is observed unless a release is known to have made the change: it is then only the oldest scanned
 * or observed release that shows it.
 */
final class CodexOptionFacts
{
	/**
	 * The options of the {@code codex}, {@code exec}, {@code resume} and {@code fork} commands.
	 */
	static final List<HarnessFact<CodexOption>> OPTIONS = facts(List.of(
		option(VALUE, OVERRIDE, "-c", "--config"),
		option(VALUE, PROFILE, "-p", "--profile"),
		option(VALUE, SANDBOX_MODE, "-s", "--sandbox"),
		option(VALUE, NONE, "-C", "--cd"),
		option(VALUE, ADD_DIRECTORY, "--add-dir"),
		option(VALUE, ENABLE, "--enable"),
		option(VALUE, DISABLE, "--disable"),
		option(VALUE, NONE, "-m", "--model"),
		option(VALUE, NONE, "--local-provider"),
		option(VALUE, NONE, "-a", "--ask-for-approval"),
		option(VALUE, REMOTE_SERVER, "--remote"),
		option(VALUE, REMOTE_SERVER, "--remote-auth-token-env"),
		option(VALUE, NONE, "--thread-source"),
		option(VALUE, NONE, "--output-schema"),
		option(VALUE, NONE, "--color"),
		option(VALUE, NONE, "-o", "--output-last-message"),
		option(VALUES, NONE, "-i", "--image"),
		option(FLAG, NONE, "--build-info"),
		option(FLAG, NONE, "--strict-config"),
		option(FLAG, NONE, "--oss"),
		option(FLAG, APPROVE_FOR_ME, "--approve-for-me", "--not-so-yolo"),
		option(FLAG, BYPASS, "--dangerously-bypass-approvals-and-sandbox", "--yolo"),
		option(FLAG, NONE, "--dangerously-bypass-hook-trust"),
		option(FLAG, NONE, "--worktree"),
		option(FLAG, NONE, "--search"),
		option(FLAG, NONE, "--no-alt-screen"),
		option(FLAG, NONE, "--no-daemon"),
		option(FLAG, NONE, "-h", "--help"),
		option(FLAG, NONE, "-V", "--version"),
		option(FLAG, NONE, "--skip-git-repo-check"),
		option(FLAG, NONE, "--ephemeral"),
		option(FLAG, IGNORE_USER_CONFIG, "--ignore-user-config"),
		option(FLAG, NONE, "--ignore-rules"),
		option(FLAG, NONE, "--json"),
		option(FLAG, NONE, "--experimental-json"),
		option(FLAG, NONE, "--last"),
		option(FLAG, NONE, "--all"),
		option(FLAG, NONE, "--include-non-interactive")));
	/**
	 * The commands below the top-level command. A word that names none of them is the prompt.
	 */
	static final List<HarnessFact<CodexCommand>> COMMANDS = facts(topLevelCommands());
	/**
	 * The commands below {@code exec}. A word that names none of them is the prompt.
	 */
	static final List<HarnessFact<CodexCommand>> EXEC_COMMANDS = facts(List.of(
		new CodexCommand("resume", CommandKind.SESSION),
		new CodexCommand("fork", CommandKind.SESSION),
		new CodexCommand("review", CommandKind.UNSUPPORTED)));

	/**
	 * Prevents instantiation.
	 */
	private CodexOptionFacts()
	{
	}

	/**
	 * Returns the commands below the top-level command.
	 *
	 * @return the commands
	 */
	private static List<CodexCommand> topLevelCommands()
	{
		List<CodexCommand> commands = new ArrayList<>(List.of(
			new CodexCommand("exec", CommandKind.EXEC),
			new CodexCommand("e", CommandKind.EXEC),
			new CodexCommand("resume", CommandKind.SESSION),
			new CodexCommand("fork", CommandKind.SESSION),
			new CodexCommand(CodexAssumptions.SHARED_SERVER_SUBCOMMAND, CommandKind.SHARED_SERVER)));
		for (String name : List.of("agents", "tcp-tunnel", "review", "login", "logout", "mcp", "mcp-server", "plugin",
			"remote-control", "app", "completion", "update", "doctor", "sandbox", "debug", "execpolicy", "apply", "a",
			"queue", "archive", "delete", "migrate-rollouts", "unarchive", "cloud", "cloud-tasks",
			"responses-api-proxy", "stdio-to-uds", "exec-server", "features", "help"))
		{
			commands.add(new CodexCommand(name, CommandKind.UNSUPPORTED));
		}
		return commands;
	}

	/**
	 * Returns an option.
	 *
	 * @param arity  the number of values that the option takes
	 * @param effect what the option changes
	 * @param names  the spellings of the option
	 * @return the option
	 */
	private static CodexOption option(Arity arity, Effect effect, String... names)
	{
		return new CodexOption(List.of(names), arity, effect);
	}

	/**
	 * Returns one fact for each value, each applying from the oldest scanned release on.
	 *
	 * @param <T>    the type of the values
	 * @param values the values
	 * @return the facts in the order of the values
	 */
	private static <T> List<HarnessFact<T>> facts(List<T> values)
	{
		VersionLimit from = VersionLimit.observed(CodexReleaseFacts.SCANNED.oldest().toString());
		List<HarnessFact<T>> facts = new ArrayList<>();
		for (T value : values)
			facts.add(HarnessFact.since(CodexReleaseFacts.HARNESS, value, from));
		return List.copyOf(facts);
	}

	/**
	 * A command of Codex.
	 *
	 * @param name the word that selects the command
	 * @param kind what the command runs
	 */
	record CodexCommand(String name, CommandKind kind)
	{
		/**
		 * Creates a command.
		 *
		 * @param name the word that selects the command
		 * @param kind what the command runs
		 * @throws NullPointerException     if any of the arguments are null
		 * @throws IllegalArgumentException if {@code name} is blank
		 */
		CodexCommand
		{
			requireThat(name, "name").isNotBlank();
			requireThat(kind, "kind").isNotNull();
		}
	}

	/**
	 * What a command runs.
	 */
	enum CommandKind
	{
		/**
		 * A session that CAT reads.
		 */
		SESSION,
		/**
		 * A non-interactive session that CAT reads, which has commands of its own.
		 */
		EXEC,
		/**
		 * Codex's shared background server, which serves more than one session.
		 */
		SHARED_SERVER,
		/**
		 * No session that CAT reads.
		 */
		UNSUPPORTED
	}
}
