package com.holdmyspot.cat.common.runner;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.runner.policy.ParentPolicy;
import com.holdmyspot.cat.common.runner.policy.RealPaths;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Keeps from a requested session the read-only evidence that lies where a read denial covers it.
 * <p>
 * A requested session reads copies of the evidence, in a folder that no denial of the originals covers. So the denials
 * apply to the path that each copy was packed from, and what they cover is deleted from the copy.
 */
final class RequestedEvidence
{
	/**
	 * Deletes from a request's copies of its evidence what lies under a read denial where the original is, and returns
	 * the copies that remain.
	 *
	 * @param copies       the copies of the evidence
	 * @param originals    the real path that each copy was packed from, in the order of {@code copies}
	 * @param namedDenials the paths that the request and the requesting session's launch deny reading
	 * @param policies     the readings of the policy of the requesting session's sandbox; a path that any of them denies
	 *                     is denied
	 * @return the copies whose originals no denial covers, in their order, each without the files and folders whose
	 *   originals a denial covers
	 * @throws NullPointerException     if any argument is null
	 * @throws IllegalArgumentException if {@code originals} names a different number of paths than {@code copies}
	 * @throws IOException              if a symbolic link in a path cannot be read, or a denied copy cannot be deleted
	 */
	static List<Path> removeDenied(List<Path> copies, List<Path> originals, List<Path> namedDenials,
		List<ParentPolicy> policies) throws IOException
	{
		requireThat(copies, "copies").isNotNull();
		requireThat(originals, "originals").size().isEqualTo(copies.size());
		requireThat(namedDenials, "namedDenials").isNotNull();
		requireThat(policies, "policies").isNotNull();

		List<Path> named = RealPaths.resolveAll(namedDenials.stream().
			map(denial -> denial.toAbsolutePath().normalize()).
			toList());
		List<Path> remaining = new ArrayList<>();
		for (int index = 0; index < copies.size(); ++index)
		{
			Path copy = copies.get(index);
			Path original = originals.get(index).normalize();
			Set<Path> denials = findDenials(original, named, policies);
			if (denials.stream().anyMatch(original::startsWith))
			{
				TemporaryDirectories.deleteRecursively(copy);
				continue;
			}
			for (Path denial : denials)
			{
				if (denial.startsWith(original))
					delete(copy, original.relativize(denial));
			}
			remaining.add(copy);
		}
		return List.copyOf(remaining);
	}

	/**
	 * Finds the denials that concern one evidence.
	 *
	 * @param original the real path of the evidence
	 * @param named    the real paths that the request and the requesting session's launch deny reading
	 * @param policies the readings of the policy of the requesting session's sandbox
	 * @return {@code named}, the denial of each policy that covers {@code original}, and each denial of a policy that
	 *   lies inside {@code original}
	 * @throws IOException if a symbolic link in a path cannot be read
	 */
	private static Set<Path> findDenials(Path original, List<Path> named, List<ParentPolicy> policies)
		throws IOException
	{
		Set<Path> denials = new LinkedHashSet<>(named);
		for (ParentPolicy policy : policies)
		{
			if (!policy.sandboxed())
				continue;
			// Honors the re-allowances, and also reports a denial that lies inside the path
			Optional<Path> denial = policy.readDenial(original);
			denial.ifPresent(denials::add);
			for (Path inside : RealPaths.resolveAll(policy.readDenials()))
			{
				if (inside.startsWith(original))
					denials.add(inside);
			}
		}
		return denials;
	}

	/**
	 * Deletes a file or folder of a copy, without following a symbolic link that the copy holds.
	 *
	 * @param copy the copy of a folder
	 * @param part the path to delete, relative to {@code copy}
	 * @throws IOException if the path cannot be deleted
	 */
	private static void delete(Path copy, Path part) throws IOException
	{
		Path reached = copy;
		for (Path name : part)
		{
			reached = reached.resolve(name);
			// A link leads out of the copy, so it goes instead of what lies behind it
			if (Files.isSymbolicLink(reached))
				break;
		}
		TemporaryDirectories.deleteRecursively(reached);
	}

	/**
	 * Prevents construction.
	 */
	private RequestedEvidence()
	{
	}
}
