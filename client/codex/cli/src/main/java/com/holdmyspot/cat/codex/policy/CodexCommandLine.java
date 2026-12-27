package com.holdmyspot.cat.codex.policy;

import com.holdmyspot.cat.codex.policy.CodexOption.Arity;
import com.holdmyspot.cat.codex.policy.CodexOption.Effect;
import com.holdmyspot.cat.codex.policy.CodexOptionFacts.CodexCommand;
import com.holdmyspot.cat.codex.policy.CodexOptionFacts.CommandKind;
import com.holdmyspot.cat.common.facts.FactSelection;
import com.holdmyspot.cat.common.facts.VersionDifferences;
import com.holdmyspot.cat.common.runner.policy.PolicyRefusal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

/**
 * Reads the options of a Codex command line that decide the session's sandbox policy, with the options and commands
 * that the facts of the session's release list.
 * <p>
 * The facts list every option of the {@code codex}, {@code exec}, {@code resume} and {@code fork} commands. An option
 * that they do not list is refused when the release is a scanned one or unknown, because Codex could give that option
 * an effect on the sandbox. Otherwise it is noted for the session's notice.
 */
public final class CodexCommandLine
{
	/**
	 * The fix of a refusal of the command line.
	 */
	private static final String START_PLAINLY = "Start Codex as an interactive session or with codex exec, without " +
		"that option, then start a new Codex session";

	/**
	 * Why the reader refuses a hook that runs in Codex's shared background server.
	 */
	private static final String SHARED_SERVER_REASON = "the hook runs in Codex's shared background server, which " +
		"serves more than one session, so CAT cannot tell which session's sandbox applies";
	/**
	 * The fix of the refusal of a hook that runs in Codex's shared background server.
	 */
	private static final String SHARED_SERVER_FIX = "Start Codex with --no-daemon, then start a new Codex session";

	/**
	 * Prevents instantiation.
	 */
	private CodexCommandLine()
	{
	}

	/**
	 * Indicates whether a command line runs Codex's shared background server, which serves more than one session
	 * and outlives each of its clients.
	 *
	 * @param arguments the arguments of the Codex process after its executable
	 * @param selection the facts to read the session by
	 * @return {@code true} if the reader refuses the command line because it runs the shared server; {@code false}
	 *         if it reads, or refuses it for another reason
	 * @throws NullPointerException if any of the arguments are null
	 */
	public static boolean runsSharedServer(List<String> arguments, FactSelection selection)
	{
		try
		{
			parse(arguments, new VersionDifferences(selection));
			return false;
		}
		catch (PolicyRefusal e)
		{
			return e.reason().equals(SHARED_SERVER_REASON);
		}
	}

	/**
	 * Reads a command line.
	 * <p>
	 * An argument that does not fit the facts of the session's release is refused when the release is a scanned one or
	 * unknown. Otherwise the release may accept it, so it is noted in {@code differences} and read as follows: an
	 * option that the facts do not list takes no value unless it is written {@code --name=value}; and an option that
	 * takes no value but is given one, and an option without its value, have no effect, and the returned launch records
	 * whether such an option decides the sandbox. The sandbox mode is returned as the command line gives it, whether or
	 * not the facts know it.
	 *
	 * @param arguments   the arguments of the Codex process after its executable
	 * @param differences the facts to read the session by, which collects the differences from them
	 * @return the options that decide the sandbox policy
	 * @throws NullPointerException if any of the arguments are null
	 * @throws PolicyRefusal        if the command line runs against a remote server, or runs Codex's shared background
	 *                              server or another command that runs no session; or, where the release is scanned or
	 *                              unknown, has an argument that does not fit its facts
	 */
	public static CodexLaunch parse(List<String> arguments, VersionDifferences differences) throws PolicyRefusal
	{
		requireThat(arguments, "arguments").isNotNull();
		requireThat(differences, "differences").isNotNull();
		FactSelection selection = differences.selection();
		Map<String, CodexOption> options = options(selection);
		Map<String, CommandKind> commands = commands(selection.values(CodexOptionFacts.COMMANDS));
		Map<String, CommandKind> execCommands = commands(selection.values(CodexOptionFacts.EXEC_COMMANDS));
		List<Level> levels = new ArrayList<>();
		Level level = new Level();
		levels.add(level);
		// 0 at the top-level command, 1 below exec, 2 when the command takes no further subcommand
		int depth = 0;
		boolean onlyPositionals = false;
		for (int index = 0; index < arguments.size(); ++index)
		{
			String argument = arguments.get(index);
			if (onlyPositionals || !argument.startsWith("-") || argument.equals("-"))
			{
				if (depth == 2)
					continue;
				Map<String, CommandKind> subcommands = commands;
				String shown = argument;
				if (depth == 1)
				{
					subcommands = execCommands;
					shown = "exec " + argument;
				}
				CommandKind kind = subcommands.get(argument);
				if (kind == null)
				{
					// The prompt: later words are positional arguments of the same command
					depth = 2;
					continue;
				}
				depth = depthBelow(kind, shown);
				level = new Level();
				levels.add(level);
				continue;
			}
			if (argument.equals("--"))
			{
				onlyPositionals = true;
				continue;
			}
			index = readOption(arguments, index, options, level, differences);
		}
		return combine(levels);
	}

	/**
	 * Returns the options of a session's release.
	 *
	 * @param selection the facts to read the session by
	 * @return the options, by each of their spellings
	 */
	private static Map<String, CodexOption> options(FactSelection selection)
	{
		Map<String, CodexOption> options = new HashMap<>();
		for (CodexOption option : selection.values(CodexOptionFacts.OPTIONS))
		{
			for (String name : option.names())
			{
				CodexOption previous = options.put(name, option);
				assert previous == null : name;
			}
		}
		return options;
	}

	/**
	 * Returns what each command runs.
	 *
	 * @param commands the commands
	 * @return what each runs, by the word that selects it
	 */
	private static Map<String, CommandKind> commands(List<CodexCommand> commands)
	{
		Map<String, CommandKind> kinds = new HashMap<>();
		for (CodexCommand command : commands)
			kinds.put(command.name(), command.kind());
		return kinds;
	}

	/**
	 * Returns where a command leaves the parsing of the command line.
	 *
	 * @param kind  what the command runs
	 * @param shown the command, as a refusal names it
	 * @return 1 if the command takes the commands below {@code exec}, or 2 if it takes no further subcommand
	 * @throws PolicyRefusal if the command runs Codex's shared background server or no session
	 */
	private static int depthBelow(CommandKind kind, String shown) throws PolicyRefusal
	{
		return switch (kind)
		{
			case EXEC -> 1;
			case SESSION -> 2;
			case SHARED_SERVER -> throw new PolicyRefusal(SHARED_SERVER_REASON, SHARED_SERVER_FIX);
			case UNSUPPORTED -> throw unsupportedCommand(shown);
		};
	}

	/**
	 * Returns the refusal of a Codex command that runs no session that the reader reads.
	 *
	 * @param command the command
	 * @return the refusal
	 */
	private static PolicyRefusal unsupportedCommand(String command)
	{
		return new PolicyRefusal("the hook runs in Codex's \"" + command + "\" command, whose sandbox CAT does not " +
			"read", START_PLAINLY);
	}

	/**
	 * Reads an option and its values.
	 *
	 * @param arguments   the arguments
	 * @param index       the index of the option
	 * @param options     the options of the session's release, by each of their spellings
	 * @param level       the options of the command that the option belongs to
	 * @param differences the facts to read the session by, which collects the differences from them
	 * @return the index of the option's last value, or of the option if it takes none
	 * @throws PolicyRefusal if the option selects a remote server; or, where the release is scanned or unknown, the
	 *                       facts do not list the option in the form given, or it lacks a value
	 */
	private static int readOption(List<String> arguments, int index, Map<String, CodexOption> options, Level level,
		VersionDifferences differences) throws PolicyRefusal
	{
		String argument = arguments.get(index);
		String name;
		Optional<String> attached;
		int equals = argument.indexOf('=');
		if (argument.startsWith("--") && equals > 0)
		{
			name = argument.substring(0, equals);
			attached = Optional.of(argument.substring(equals + 1));
		}
		else if (!argument.startsWith("--") && argument.length() > 2)
		{
			name = argument.substring(0, 2);
			attached = Optional.of(argument.substring(2));
		}
		else
		{
			name = argument;
			attached = Optional.empty();
		}
		CodexOption option = options.get(name);
		if (option == null || (option.arity() == Arity.FLAG && attached.isPresent()))
		{
			differences.refuseOrNote("Codex runs with the option \"" + argument + "\", which CAT does not know, so " +
				"CAT cannot tell whether it changes the session's sandbox", START_PLAINLY);
			if (option != null)
				level.unread(option.effect());
			return index;
		}
		if (option.arity() == Arity.FLAG)
		{
			level.flag(option.effect());
			return index;
		}
		int next = index;
		String value;
		if (attached.isPresent())
			value = attached.get();
		else
		{
			next = index + 1;
			if (next >= arguments.size())
			{
				differences.refuseOrNote("Codex runs with the option \"" + name + "\" without its value",
					START_PLAINLY);
				if (option.effect() == Effect.REMOTE_SERVER)
					throw remoteServer();
				level.unread(option.effect());
				return index;
			}
			value = arguments.get(next);
		}
		level.value(option.effect(), value);
		if (option.arity() == Arity.VALUES)
		{
			while (next + 1 < arguments.size() && !arguments.get(next + 1).startsWith("-"))
				++next;
		}
		return next;
	}

	/**
	 * Returns the refusal of a session that runs against a remote server.
	 *
	 * @return the refusal
	 */
	private static PolicyRefusal remoteServer()
	{
		return new PolicyRefusal("Codex runs against a remote server (--remote), whose sandbox CAT cannot read",
			"Start Codex without --remote, then start a new Codex session");
	}

	/**
	 * Combines the options of the top-level command and its subcommands the way Codex does.
	 *
	 * @param levels the options of each command, the top-level command first
	 * @return the combined options
	 */
	private static CodexLaunch combine(List<Level> levels)
	{
		List<String> overrides = new ArrayList<>();
		Optional<String> profile = Optional.empty();
		List<String> addDirs = new ArrayList<>();
		boolean ignoreUserConfig = false;
		boolean unreadSandboxOption = false;
		// The deepest command that chooses a sandbox decides all of it: -s, --approve-for-me and the bypass flag
		Level sandboxChoice = levels.getFirst();
		for (Level level : levels)
		{
			overrides.addAll(level.overrides);
			overrides.addAll(level.toggles);
			if (level.profile.isPresent())
				profile = level.profile;
			addDirs.addAll(level.addDirs);
			ignoreUserConfig |= level.ignoreUserConfig;
			unreadSandboxOption |= level.unreadSandboxOption;
			if (level.choosesSandbox())
				sandboxChoice = level;
		}
		if (sandboxChoice.approveForMe)
		{
			overrides.add("approvals_reviewer=\"auto_review\"");
			overrides.add("approval_policy=\"on-request\"");
			overrides.add("sandbox_mode=\"workspace-write\"");
		}
		return new CodexLaunch(overrides, profile, sandboxChoice.sandboxMode, sandboxChoice.bypassSandbox, addDirs,
			ignoreUserConfig, unreadSandboxOption);
	}

	/**
	 * The options of one command of a command line.
	 */
	private static final class Level
	{
		private final List<String> overrides = new ArrayList<>();
		private final List<String> toggles = new ArrayList<>();
		private final List<String> addDirs = new ArrayList<>();
		private Optional<String> profile = Optional.empty();
		private Optional<String> sandboxMode = Optional.empty();
		private boolean approveForMe;
		private boolean bypassSandbox;
		private boolean ignoreUserConfig;
		private boolean unreadSandboxOption;

		/**
		 * Creates the options of a command.
		 */
		private Level()
		{
		}

		/**
		 * Records a flag.
		 *
		 * @param effect what the flag changes
		 */
		private void flag(Effect effect)
		{
			switch (effect)
			{
				case APPROVE_FOR_ME -> approveForMe = true;
				case BYPASS -> bypassSandbox = true;
				case IGNORE_USER_CONFIG -> ignoreUserConfig = true;
				default ->
				{
					// The flag does not change the sandbox
				}
			}
		}

		/**
		 * Records an option's value.
		 *
		 * @param effect what the option changes
		 * @param value  the value
		 * @throws PolicyRefusal if the option selects a remote server
		 */
		private void value(Effect effect, String value) throws PolicyRefusal
		{
			switch (effect)
			{
				case OVERRIDE -> overrides.add(value);
				case ENABLE -> toggles.add("features." + value + "=true");
				case DISABLE -> toggles.add("features." + value + "=false");
				case PROFILE -> profile = Optional.of(value);
				case SANDBOX_MODE -> sandboxMode = Optional.of(value);
				case ADD_DIRECTORY -> addDirs.add(value);
				case REMOTE_SERVER -> throw remoteServer();
				default ->
				{
					// The option does not change the sandbox
				}
			}
		}

		/**
		 * Records an option that CAT cannot read in the form given.
		 *
		 * @param effect what the option changes
		 */
		private void unread(Effect effect)
		{
			unreadSandboxOption |= effect != Effect.NONE;
		}

		/**
		 * Indicates whether the command chooses the sandbox.
		 *
		 * @return {@code true} if the command has {@code -s}, {@code --approve-for-me} or the bypass flag
		 */
		private boolean choosesSandbox()
		{
			return sandboxMode.isPresent() || approveForMe || bypassSandbox;
		}
	}
}
