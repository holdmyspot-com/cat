package com.holdmyspot.cat.common.runner;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.runner.policy.ParentPolicy;
import com.holdmyspot.cat.common.runner.policy.RealPaths;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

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
		return Optional.of("The session's sandbox lets its commands write " + path + ", which holds or is held by the " +
			"harness home " + harnessHome + ", whose configuration, permission rules, hooks, plugins, agents and " +
			"skills the requested session's harness reads, so CAT does not start a session in it. Deny the session's " +
			"commands writes to " + path + ", then run the command again.");
	}

	/**
	 * Returns the first path that the session's commands may write and that is the harness home, a folder that holds
	 * it, or a path inside it.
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
		for (Path root : roots)
		{
			// A root inside the folder, which may name one of the files that the harness reads
			if (root.startsWith(folder) && !root.equals(folder) && policy.mayWrite(root) &&
				!RealPaths.isInsideAny(root, protectedSources))
			{
				return Optional.of(root);
			}
		}
		return Optional.empty();
	}
}
