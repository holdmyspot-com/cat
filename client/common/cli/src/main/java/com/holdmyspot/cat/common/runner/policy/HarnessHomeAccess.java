package com.holdmyspot.cat.common.runner.policy;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Decides whether a session may have another session run in a harness home. The harness reads its configuration,
 * permission rules, hooks, plugins, agents, skills, commands and server settings from the harness home, so a session
 * whose commands can write the folder, a folder that holds it, or anything in it, including what a link there leads to,
 * or a folder that holds a symbolic link on the way to any of these, could make the requested session run what the
 * session chose, with the permissions of the user who started the request server. So could a session that can write a
 * folder above the harness home, or above what a link there leads to, by moving that folder away and putting another
 * one in its place.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 */
public final class HarnessHomeAccess
{
	/**
	 * The folders of a harness home where the harness keeps its own history and logs: Claude Code's {@code projects}
	 * and Codex's {@code sessions}, {@code archived_sessions} and {@code log}. The harness reads no configuration from
	 * them, and they hold thousands of files, so the check does not look for links in them.
	 */
	private static final Set<String> HISTORY_FOLDERS = Set.of("projects", "sessions", "archived_sessions", "log");

	/**
	 * Prevents instantiation.
	 */
	private HarnessHomeAccess()
	{
	}

	/**
	 * Refuses a harness home in which a reading of a sandboxed session's policy does not let CAT start a session. A
	 * reading without a sandbox accepts every home, because nothing separates its commands from the user's own.
	 * <p>
	 * Each reading is checked alone, because the intersection of the readings drops a write that one of them allows and
	 * another denies, and the session's commands may have changed the folder while the one that allows it applied.
	 * <p>
	 * A reading refuses the home when the session's commands may write it, a folder that holds it, a path inside it, or
	 * what a symbolic link in it leads to, when they may write a folder that holds a symbolic link on the way to one of
	 * these, or a folder above the home or above what a link in it leads to, and, when the reading says that the
	 * commands may write more than it holds, when no protected source holds the home or what a link in it leads to. The
	 * check does not look for links in the folders where the harness keeps its history.
	 * <p>
	 * A sandboxed reading also refuses a home on a share or a device, whose files the policy's paths do not cover: one
	 * whose path starts with two separators, or that a symbolic link leads there.
	 *
	 * @param harnessHome the absolute harness home
	 * @param readings    the readings of the policies of the sessions whose commands the home must be safe from, or an
	 *                    empty list if there is none
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code harnessHome} is not absolute
	 * @throws SessionRefusedException  if a reading refuses the home, with a message that names a path and says how the
	 *                                  user lets CAT start a session in a home
	 * @throws IOException              if a symbolic link in a path cannot be read
	 */
	public static void requireTrusted(Path harnessHome, List<ParentPolicy> readings) throws IOException
	{
		requireThat(harnessHome, "harnessHome").isNotNull();
		requireThat(readings, "readings").isNotNull();
		// Ahead of the write checks: a path of a share matches no write root by its text, so they would pass it
		requireNoShare(harnessHome, readings.stream().anyMatch(ParentPolicy::sandboxed));
		requireThat(harnessHome, "harnessHome").isAbsolute();

		for (ParentPolicy reading : readings)
		{
			Optional<String> refusal = refusal(harnessHome, reading);
			if (refusal.isPresent())
				throw new SessionRefusedException(refusal.get());
		}
	}

	/**
	 * Refuses a session that has a sandbox a harness home on a share or a device, whose files the sandbox's rules do not
	 * cover: one whose path starts with two separators, or that a symbolic link leads to such a path. A session without
	 * a sandbox may use any harness home.
	 *
	 * @param harnessHome the harness home
	 * @param sandboxed   indicates whether a session that uses the home has a sandbox
	 * @throws NullPointerException    if {@code harnessHome} is null
	 * @throws SessionRefusedException if a session that uses the home has a sandbox and the home is on a share or a
	 *                                 device, with a message that names the home and says what to do
	 * @throws IOException             if a symbolic link in the path cannot be read
	 */
	public static void requireNoShare(Path harnessHome, boolean sandboxed) throws IOException
	{
		requireThat(harnessHome, "harnessHome").isNotNull();
		if (!sandboxed)
			return;
		try
		{
			CommandPaths.requireNoShare(harnessHome, "CAT does not start a session in the harness home " + harnessHome);
		}
		catch (PolicyRefusal e)
		{
			throw new SessionRefusedException(e.reason() + ". Name a harness home on a drive instead, then start a new " +
				"session and launch again.", e);
		}
	}

	/**
	 * Returns why one reading of a session's policy does not let CAT start a session in a harness home.
	 *
	 * @param harnessHome the absolute harness home
	 * @param policy      the reading
	 * @return the reason, or empty if the reading accepts the home
	 * @throws IOException if a symbolic link in a path cannot be read
	 */
	private static Optional<String> refusal(Path harnessHome, ParentPolicy policy) throws IOException
	{
		if (!policy.sandboxed())
			return Optional.empty();
		Path folder = RealPaths.resolve(harnessHome);
		List<Path> links = new ArrayList<>();
		Optional<Path> writable = firstWritable(folder, policy, links);
		if (writable.isEmpty())
			writable = firstWritableLinkFolder(harnessHome, policy, RealPaths.resolveAll(policy.protectedSources()));
		if (writable.isPresent())
		{
			Path path = writable.get();
			return Optional.of("The session's sandbox lets its commands write " + path + ", which is, holds or is held " +
				"by the harness home " + harnessHome + " or something that a link there leads to, or which holds a " +
				"symbolic link on the way to one of these. The requested session's harness reads its configuration, " +
				"permission rules, hooks, plugins, agents and skills there, so CAT does not start a session in that home. " +
				"Deny the session's commands writes to " + path + ", then check that folder for changes, start a new " +
				"session and launch again.");
		}
		// The search above passes a home, and a link's target, that a write denial or a protected source covers although
		// the commands may replace it, and it takes the policy to hold every path that they may write
		List<Path> read = new ArrayList<>(List.of(harnessHome));
		read.addAll(links);
		for (Path path : read)
		{
			Optional<String> refusal = replaceableRefusal(harnessHome, path, policy);
			if (refusal.isPresent())
				return refusal;
		}
		return Optional.empty();
	}

	/**
	 * Returns why the session's commands may change what the harness reads at a path, although they may write neither
	 * what the path leads to nor a folder that holds a symbolic link on the way to it.
	 *
	 * @param harnessHome the absolute harness home
	 * @param path        the harness home, or a symbolic link in it
	 * @param policy      the session's sandboxed policy
	 * @return the reason, or empty if the commands cannot change what the harness reads there
	 * @throws IOException if a symbolic link in a path cannot be read
	 */
	private static Optional<String> replaceableRefusal(Path harnessHome, Path path, ParentPolicy policy)
		throws IOException
	{
		String refused = "CAT does not start a session in the harness home " + harnessHome + ", where the requested " +
			"session's harness reads its configuration, permission rules, hooks, plugins, agents and skills: ";
		try
		{
			policy.requireTrusted(path);
		}
		catch (PolicyRefusal e)
		{
			return Optional.of(refused + e.reason() + ". " + e.fix() + ".");
		}
		try
		{
			policy.requireTrustedDespiteUnreadWrites(path);
		}
		catch (PolicyRefusal e)
		{
			// The check above passes, so only unread writes are left to refuse, and the reason ends with the unprotected path
			return Optional.of(refused + e.reason() + ". Change the session's sandbox settings and options to ones that " +
				"CAT knows, so that it can read all that they let its commands write, then check that folder for changes, " +
				"start a new session and launch again.");
		}
		try
		{
			policy.requireTrustedWithParents(path, "Move the harness home");
		}
		catch (PolicyRefusal e)
		{
			// The checks above pass, so what is left to refuse is a folder that the commands may write, which the refusal
			// names, or a path on a share or a device, whose refusal says how to fix it
			Optional<Path> folder = e.source();
			if (folder.isEmpty())
				return Optional.of(refused + e.reason() + ". " + e.fix() + ".");
			return Optional.of(refused + e.reason() + ". Deny the session's commands writes to " + folder.orElseThrow() +
				", or move the harness home, then check that folder for changes, start a new session and launch again.");
		}
		return Optional.empty();
	}

	/**
	 * Returns the first folder that the session's commands may write and that holds a symbolic link on the way to a
	 * path, which they can point elsewhere.
	 *
	 * @param path             the absolute path
	 * @param policy           the session's policy
	 * @param protectedSources the resolved paths that the session cannot change
	 * @return the folder, or empty if the commands may write none
	 * @throws IOException if a link cannot be read
	 */
	private static Optional<Path> firstWritableLinkFolder(Path path, ParentPolicy policy, List<Path> protectedSources)
		throws IOException
	{
		for (Path folder : RealPaths.findLinkFolders(path))
		{
			if (policy.mayWrite(folder) && !RealPaths.isInsideAny(folder, protectedSources))
				return Optional.of(folder);
		}
		return Optional.empty();
	}

	/**
	 * Returns the first path that the session's commands may write and that is the harness home, a folder that holds
	 * it, a path inside it, or the resolved target of a symbolic link anywhere in it other than in a folder of the
	 * harness's history.
	 *
	 * @param folder the resolved harness home
	 * @param policy the session's policy
	 * @param links  receives the symbolic links that the search follows, which are all of those that the check covers
	 *               if the result is empty
	 * @return the path, or empty if the commands may write none
	 * @throws IOException if a symbolic link in a path cannot be read
	 */
	private static Optional<Path> firstWritable(Path folder, ParentPolicy policy, List<Path> links) throws IOException
	{
		List<Path> protectedSources = RealPaths.resolveAll(policy.protectedSources());
		List<Path> roots = RealPaths.resolveAll(policy.writeRoots());
		for (Path root : roots)
		{
			// A root that holds the folder, or is the folder
			if (folder.startsWith(root) && policy.mayWrite(folder) && !RealPaths.isInsideAny(folder, protectedSources))
				return Optional.of(root);
		}
		Optional<Path> inside = rootInside(folder, roots, policy, protectedSources);
		if (inside.isPresent())
			return inside;
		// A link anywhere in the folder moves what the harness reads to a path that the folder's own check does not
		// cover. The files that the harness reads vary by harness and version, so every link counts, except those in the
		// folders where the harness keeps its history
		if (!Files.isDirectory(folder))
			return Optional.empty();
		Set<Path> visited = new HashSet<>();
		Optional<Path> writable = Optional.empty();
		try (Stream<Path> children = Files.list(folder))
		{
			for (Path child : (Iterable<Path>) children::iterator)
			{
				if (HISTORY_FOLDERS.contains(child.getFileName().toString()))
					continue;
				writable = firstWritableTarget(child, roots, policy, protectedSources, visited, links);
				if (writable.isPresent())
					break;
			}
		}
		return writable;
	}

	/**
	 * Returns the first root that lies inside a folder, other than the folder, and that the session's commands may
	 * write. Such a root may name one of the files that the harness reads.
	 *
	 * @param folder           the resolved folder
	 * @param roots            the resolved write roots
	 * @param policy           the session's policy
	 * @param protectedSources the resolved paths that the session cannot change
	 * @return the root, or empty if there is none
	 * @throws IOException if a symbolic link in a path cannot be read
	 */
	private static Optional<Path> rootInside(Path folder, List<Path> roots, ParentPolicy policy,
		List<Path> protectedSources) throws IOException
	{
		for (Path root : roots)
		{
			if (root.startsWith(folder) && !root.equals(folder) && policy.mayWrite(root) &&
				!RealPaths.isInsideAny(root, protectedSources))
			{
				return Optional.of(root);
			}
		}
		return Optional.empty();
	}

	/**
	 * Returns the first path that the session's commands may write and that is, holds or lies inside the resolved
	 * target of a link that is, or lies below, a path, or holds a link on the way to that target. The path itself is
	 * covered by the folder's check unless it is a link.
	 *
	 * @param entry            the path below the resolved harness home
	 * @param roots            the resolved write roots
	 * @param policy           the session's policy
	 * @param protectedSources the resolved paths that the session cannot change
	 * @param visited          the resolved targets that were already examined, which keeps a cycle of links finite
	 * @param links            receives the symbolic links that the search follows
	 * @return the path, or empty if the commands may write none
	 * @throws IOException if a link cannot be read
	 */
	private static Optional<Path> firstWritableTarget(Path entry, List<Path> roots, ParentPolicy policy,
		List<Path> protectedSources, Set<Path> visited, List<Path> links) throws IOException
	{
		if (!Files.isSymbolicLink(entry))
		{
			if (!Files.isDirectory(entry, LinkOption.NOFOLLOW_LINKS))
				return Optional.empty();
			Optional<Path> writable = Optional.empty();
			try (Stream<Path> children = Files.list(entry))
			{
				for (Path child : (Iterable<Path>) children::iterator)
				{
					writable = firstWritableTarget(child, roots, policy, protectedSources, visited, links);
					if (writable.isPresent())
						break;
				}
			}
			return writable;
		}
		links.add(entry);
		// Checked for every link, although two may lead to one target by different ways
		Optional<Path> linkFolder = firstWritableLinkFolder(entry, policy, protectedSources);
		if (linkFolder.isPresent())
			return linkFolder;
		Path target = RealPaths.resolve(entry);
		if (!visited.add(target))
			return Optional.empty();
		if (policy.mayWrite(target) && !RealPaths.isInsideAny(target, protectedSources))
			return Optional.of(target);
		Optional<Path> inside = rootInside(target, roots, policy, protectedSources);
		if (inside.isPresent())
			return inside;
		// The target may be a folder with links of its own
		return firstWritableTarget(target, roots, policy, protectedSources, visited, links);
	}
}
