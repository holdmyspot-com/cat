package com.holdmyspot.cat.common.runner.policy;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

/**
 * Decides whether a session may have another session load a plugin from a folder. The other session runs the plugin's
 * hooks outside the asking session's sandbox, so a session whose commands can change the folder could make those hooks
 * run what the session chose, with the permissions of the user who started the request server.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 */
public final class PluginAccess
{
	/**
	 * Prevents instantiation.
	 */
	private PluginAccess()
	{
	}

	/**
	 * Refuses a plugin folder that a reading of a sandboxed session's policy does not let CAT load a plugin from. A
	 * reading without a sandbox accepts every folder, because nothing separates its commands from the user's own.
	 * <p>
	 * Each reading is checked alone, because the intersection of the readings drops a write that one of them allows and
	 * another denies, and the session's commands may have changed the folder while the one that allows it applied.
	 * <p>
	 * A reading refuses the folder when a read denial holds it or a path inside it. It also refuses the folder when the
	 * session's commands may write it, a path inside it, or what a symbolic link in it leads to, when they may write a
	 * folder that holds a symbolic link on the way to any of these, when they may write a folder above the plugin folder,
	 * above what its path reaches or above a link on the way to it, and, when the reading says that the commands may
	 * write more than it holds, when no protected source holds the folder, what a link in it leads to and the links on
	 * the way to these.
	 *
	 * @param plugin   the absolute folder of the plugin
	 * @param readings the readings of the policies of the sessions whose commands the folder must be safe from, or an
	 *                 empty list if there is none
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code plugin} is not absolute
	 * @throws SessionRefusedException  if a reading refuses the folder, with a message that names the folder and says how
	 *                                  the user recovers
	 * @throws IOException              if a symbolic link in a path cannot be read, or a folder of the plugin cannot be
	 *                                  listed
	 */
	public static void requireTrusted(Path plugin, List<ParentPolicy> readings) throws IOException
	{
		requireThat(plugin, "plugin").isNotNull().isAbsolute();
		requireThat(readings, "readings").isNotNull();

		for (ParentPolicy reading : readings)
		{
			if (!reading.sandboxed())
				continue;
			requireReadable(plugin, reading);
			requireUnchangeable(plugin, reading);
		}
	}

	/**
	 * Refuses a plugin folder that the session may not read, or that holds a path that it may not read.
	 *
	 * @param plugin the absolute folder of the plugin
	 * @param policy the session's sandboxed policy
	 * @throws SessionRefusedException if a read denial holds the folder or a path inside it
	 * @throws IOException             if a symbolic link in a path cannot be read
	 */
	private static void requireReadable(Path plugin, ParentPolicy policy) throws IOException
	{
		Optional<Path> denial = policy.readDenial(plugin);
		if (denial.isPresent())
		{
			throw new SessionRefusedException("CAT does not run the plugin " + plugin + ", which the requesting session " +
				"may not read because its sandbox denies " + denial.get() + ". Request a plugin that the session may read.");
		}
	}

	/**
	 * Refuses a plugin folder whose content the session's commands may change.
	 *
	 * @param plugin the absolute folder of the plugin
	 * @param policy the session's sandboxed policy
	 * @throws SessionRefusedException if the commands may change what the folder holds
	 * @throws IOException             if a symbolic link in a path cannot be read, or a folder of the plugin cannot be
	 *                                 listed
	 */
	private static void requireUnchangeable(Path plugin, ParentPolicy policy) throws IOException
	{
		try
		{
			// The refusal names the path that is checked. When the given path holds a symbolic link, what the commands can
			// write is the folder that the path reaches, so that folder is checked first
			policy.requireTrusted(RealPaths.resolve(plugin));
			policy.requireTrustedTree(plugin);
		}
		catch (PolicyRefusal e)
		{
			throw refusal(plugin, e, "keep them from changing " + e.source().orElseThrow());
		}
		try
		{
			policy.requireTrustedTreeDespiteUnreadWrites(plugin);
		}
		catch (PolicyRefusal e)
		{
			// The check above passes, so only writes that CAT could not read are left to refuse
			throw refusal(plugin, e, "start the session with sandbox settings and options that CAT knows, so that it " +
				"can read all that they let its commands write");
		}
		try
		{
			policy.requireTrustedWithParents(plugin, "Keep the session's commands from replacing the plugin's folder");
		}
		catch (PolicyRefusal e)
		{
			// The checks above pass, so what is left to refuse is a folder that the commands may write, which the refusal
			// names, or a path on a share or a device
			throw refusal(plugin, e, e.source().map(folder -> "keep them from changing " + folder).
				orElse("copy the plugin to a folder on a drive"));
		}
	}

	/**
	 * Returns the refusal of a plugin folder whose content the session's commands may change.
	 *
	 * @param plugin the absolute folder of the plugin
	 * @param cause  the check's refusal, whose reason names what the commands may change
	 * @param fix    what the user can do instead of requesting a copy that the session cannot change, as a clause that
	 *               starts with a verb
	 * @return the refusal
	 */
	private static SessionRefusedException refusal(Path plugin, PolicyRefusal cause, String fix)
	{
		return new SessionRefusedException("CAT does not run the plugin " + plugin + ", whose hooks run outside the " +
			"session's sandbox: " + cause.reason() + ". Request a copy of the plugin that the session's commands cannot " +
			"change, such as the installed one, or " + fix + ", then check the plugin for changes, start a new session " +
			"and request again.", cause);
	}
}
