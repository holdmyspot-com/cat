package com.holdmyspot.cat.codex.runner;

import com.holdmyspot.cat.common.ShellQuoting;
import java.nio.file.Path;
import java.util.List;
import tools.jackson.databind.JsonNode;

/**
 * Why a session has no approval of one plugin's hooks, as far as codex-runner observed it.
 */
sealed interface CodexUnboundHooksCause
{
	/**
	 * Returns what codex-runner observed and, when approving the hooks in the user's Codex can help, how to approve
	 * them. The text holds paths, plugin IDs and Codex's trust statuses, and no other text of the user's configuration.
	 *
	 * @return the sentences, which refer to the plugin's hooks as "them"
	 */
	String explanation();

	/**
	 * Returns the POSIX shell command that starts a Codex program in a Codex home, between backticks.
	 *
	 * @param program the Codex program
	 * @param home    the Codex home
	 * @return the command
	 */
	private static String command(Path program, Path home)
	{
		return "`CODEX_HOME=" + ShellQuoting.posix(home.toString()) + " " + ShellQuoting.posix(program.toString()) + "`";
	}

	/**
	 * No bubblewrap can confine the Codex that would list the user's hooks.
	 */
	record NoBubblewrap() implements CodexUnboundHooksCause
	{
		@Override
		public String explanation()
		{
			return "The runner can check your approvals only on Linux with `bwrap` on the PATH.";
		}
	}

	/**
	 * The session that launches may not read the user's Codex configuration.
	 *
	 * @param configuration the user's {@code config.toml}
	 */
	record UnreadableConfiguration(Path configuration) implements CodexUnboundHooksCause
	{
		@Override
		public String explanation()
		{
			return "codex-runner did not ask Codex about your approvals, because this session may not read " +
				configuration + ".";
		}
	}

	/**
	 * The commands of the session that launches may write the user's Codex configuration, whose approvals therefore
	 * give no authority.
	 *
	 * @param configuration the user's {@code config.toml}
	 */
	record WritableConfiguration(Path configuration) implements CodexUnboundHooksCause
	{
		@Override
		public String explanation()
		{
			return "codex-runner did not ask Codex about your approvals, because this session's commands may write " +
				configuration + ", so the approvals in it may not be yours.";
		}
	}

	/**
	 * The user's Codex configuration holds no approval of the plugin's hooks that codex-runner can copy, so it did not
	 * ask Codex about them.
	 *
	 * @param configuration the user's {@code config.toml}, which may be absent
	 * @param pluginId      the plugin and marketplace ID under which codex-runner looked for the approvals
	 * @param program       the Codex program that codex-runner runs
	 * @param home          the user's Codex home
	 */
	record NoApproval(Path configuration, String pluginId, Path program, Path home) implements CodexUnboundHooksCause
	{
		@Override
		public String explanation()
		{
			return "codex-runner did not ask Codex about your approvals, because it found no approval of a hook of " +
				pluginId + " that it can copy in " + configuration + ". To approve them with the program and Codex home " +
				"that codex-runner uses, run " + command(program, home) + ", open `/hooks` and approve CAT's hooks.";
		}
	}

	/**
	 * The user's Codex listed its hooks, and codex-runner could copy no approval of the plugin's hooks.
	 *
	 * @param pluginId the plugin and marketplace ID under which codex-runner looked for the hooks
	 * @param hooks    the plugin's hooks as Codex listed them, which may be none
	 * @param program  the Codex program that codex-runner asked
	 * @param home     the user's Codex home
	 */
	record ListedHooks(String pluginId, List<JsonNode> hooks, Path program, Path home) implements CodexUnboundHooksCause
	{
		@Override
		public String explanation()
		{
			String command = command(program, home);
			if (hooks.isEmpty())
			{
				return "Codex lists no hook of " + pluginId + ". To check the program and Codex home that " +
					"codex-runner asked, run " + command + ", open `/hooks` and approve CAT's hooks if it lists them.";
			}
			String howToSee = " To see the program and Codex home that codex-runner asked, run " + command + ".";
			List<String> statuses = hooks.stream().
				map(hook -> hook.path("trustStatus").asString("")).
				filter(status -> !status.isBlank()).
				distinct().
				sorted().
				toList();
			boolean hashesCoverPluginFiles = hooks.stream().
				anyMatch(hook -> CodexPluginHooks.coversPluginFiles(hook.path("currentHash").asString("")));
			// An approval of a hash that omits the plugin's files would let changed files run as hooks, so none is copied
			if (!hashesCoverPluginFiles)
			{
				String reported = "Codex lists them";
				if (!statuses.isEmpty())
					reported = "Codex reports them as " + enumeration(statuses) + ",";
				return reported + " with hashes that do not include the plugin's files, so codex-runner cannot copy an " +
					"approval of them." + howToSee;
			}
			if (statuses.isEmpty())
				return "Codex lists them without a trust status." + howToSee;
			if (statuses.equals(List.of("trusted")))
				return "Codex reports them as trusted, yet this session has no approval of them." + howToSee;
			return "Codex reports them as " + enumeration(statuses) + ". To approve them in the Codex home that " +
				"codex-runner asked about, with the program that it asked, run " + command +
				", open `/hooks` and approve CAT's hooks.";
		}

		/**
		 * Returns words as an English enumeration, such as {@code a, b and c}.
		 *
		 * @param words at least one word
		 * @return the enumeration
		 */
		private static String enumeration(List<String> words)
		{
			String last = words.getLast();
			if (words.size() == 1)
				return last;
			return String.join(", ", words.subList(0, words.size() - 1)) + " and " + last;
		}
	}

	/**
	 * Codex could not be asked about the user's approvals when a session was resumed.
	 */
	record ListingFailed() implements CodexUnboundHooksCause
	{
		@Override
		public String explanation()
		{
			return "codex-runner could not ask Codex about your approvals; a new session asks again and fails with the " +
				"reason if it still cannot.";
		}
	}
}
