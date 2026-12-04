package com.holdmyspot.cat.common.runner;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.runner.policy.ParentPolicy;
import com.holdmyspot.cat.common.runner.policy.RealPaths;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Decides whether a session may have another session run in a harness home. The harness reads its configuration,
 * permission rules, hooks, plugins, agents and skills from the harness home, so a session whose commands can write the
 * folder, a folder that holds it, or any of those files could make the requested session run what the session chose,
 * with the permissions of the user who started the request server.
 * <p>
 * <b>Thread Safety:</b> This class is immutable and thread-safe.
 */
final class HarnessHomeAccess
{
	/**
	 * The entries of a harness home that a harness reads, for either harness.
	 */
	private static final List<String> ENTRIES = List.of("config.toml", "settings.json", "hooks.json", "rules", "plugins",
		"agents", "skills", "hooks");

	/**
	 * Prevents instantiation.
	 */
	private HarnessHomeAccess()
	{
	}

	/**
	 * Returns why a session's sandbox does not let it have a session run in a harness home. A session whose commands
	 * have no sandbox needs no check, because nothing separates its commands from the user's own.
	 *
	 * @param harnessHome the absolute harness home
	 * @param policy      the requesting session's policy
	 * @return the reason, which names the first path that the session's commands may write and says to deny the session
	 *         writes there, or empty if the session's commands may write none of them
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code harnessHome} is not absolute
	 * @throws IOException              if a symbolic link in a path cannot be read
	 */
	static Optional<String> refusal(Path harnessHome, ParentPolicy policy) throws IOException
	{
		requireThat(harnessHome, "harnessHome").isNotNull().isAbsolute();
		requireThat(policy, "policy").isNotNull();
		if (!policy.sandboxed())
			return Optional.empty();
		Path folder = RealPaths.resolve(harnessHome);
		Optional<Path> writable = firstWritable(folder, policy);
		if (writable.isEmpty())
			return Optional.empty();
		Path path = writable.get();
		return Optional.of("The session's sandbox lets its commands write " + path + ", which is, holds or is held by " +
			"the harness home " + harnessHome + " or something that a link there leads to, whose configuration, " +
			"permission rules, hooks, plugins, agents and skills the requested session's harness reads, so CAT does " +
			"not start a session in it. Deny the session's commands writes to " + path + ", then run the command " +
			"again.");
	}

	/**
	 * Returns the first path that the session's commands may write and that is the harness home, a folder that holds
	 * it, a path inside it, or the resolved target of a symbolic link among the entries that the harness reads.
	 *
	 * @param folder the resolved harness home
	 * @param policy the session's policy
	 * @return the path, or empty if the commands may write none
	 * @throws IOException if a symbolic link in a path cannot be read
	 */
	private static Optional<Path> firstWritable(Path folder, ParentPolicy policy) throws IOException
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
		// A link in the folder moves what the harness reads to a path that the folder's own check does not cover
		Set<Path> visited = new HashSet<>();
		for (String entry : ENTRIES)
		{
			Optional<Path> writable = firstWritableTarget(folder.resolve(entry), roots, policy, protectedSources,
				visited);
			if (writable.isPresent())
				return writable;
		}
		return Optional.empty();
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
	 * target of a link that is, or lies below, an entry that the harness reads. The entry itself is covered by the
	 * folder's check unless it is a link.
	 *
	 * @param entry            the entry's path below the resolved harness home
	 * @param roots            the resolved write roots
	 * @param policy           the session's policy
	 * @param protectedSources the resolved paths that the session cannot change
	 * @param visited          the resolved targets that were already examined, which keeps a cycle of links finite
	 * @return the path, or empty if the commands may write none
	 * @throws IOException if a link cannot be read
	 */
	private static Optional<Path> firstWritableTarget(Path entry, List<Path> roots, ParentPolicy policy,
		List<Path> protectedSources, Set<Path> visited) throws IOException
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
					writable = firstWritableTarget(child, roots, policy, protectedSources, visited);
					if (writable.isPresent())
						break;
				}
			}
			return writable;
		}
		Path target = RealPaths.resolve(entry);
		if (!visited.add(target))
			return Optional.empty();
		if (policy.mayWrite(target) && !RealPaths.isInsideAny(target, protectedSources))
			return Optional.of(target);
		Optional<Path> inside = rootInside(target, roots, policy, protectedSources);
		if (inside.isPresent())
			return inside;
		// The target may be a folder with links of its own
		return firstWritableTarget(target, roots, policy, protectedSources, visited);
	}
}
