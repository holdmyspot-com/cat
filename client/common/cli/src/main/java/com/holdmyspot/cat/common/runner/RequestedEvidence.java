package com.holdmyspot.cat.common.runner;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.runner.policy.ParentPolicy;
import com.holdmyspot.cat.common.runner.policy.RealPaths;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/**
 * Keeps from a requested session the read-only evidence that lies where a read denial covers it.
 * <p>
 * A requested session reads copies of the evidence, in a folder that no denial of the originals covers. So the denials
 * apply to the path that each entry of a copy was packed from, and what they cover is left out while the copy is
 * extracted.
 */
final class RequestedEvidence
{
	/**
	 * Returns which entries of a request's archive the broker leaves out as it extracts the archive: each entry of an
	 * evidence whose original a read denial covers, and each entry of an evidence whose original the request does not
	 * name. A folder that only holds a denied file or folder is not covered, and neither is a file or folder that the
	 * requesting session's sandbox allows to be read again inside a denied folder.
	 *
	 * @param originals    the real path that each read-only evidence was packed from, in the order of the request's
	 *                     evidence
	 * @param namedDenials the paths that the request and the requesting session's launch deny reading, which nothing
	 *                     allows to be read again
	 * @param policies     the readings of the policy of the requesting session's sandbox; a path that any of them denies
	 *                     is denied
	 * @return a test of an entry's path relative to the extraction folder, which holds for an entry to leave out and
	 *   for no entry outside the read-only evidence
	 * @throws NullPointerException     if any argument is null
	 * @throws IllegalArgumentException if a path of {@code originals} is relative
	 * @throws IOException              if a symbolic link in a path cannot be read
	 */
	static Predicate<Path> findDenied(List<Path> originals, List<Path> namedDenials, List<ParentPolicy> policies)
		throws IOException
	{
		requireThat(originals, "originals").isNotNull();
		requireThat(namedDenials, "namedDenials").isNotNull();
		requireThat(policies, "policies").isNotNull();

		List<Path> named = RealPaths.resolveAll(namedDenials.stream().
			map(denial -> denial.toAbsolutePath().normalize()).
			toList());
		List<Predicate<Path>> denials = new ArrayList<>();
		denials.add(path -> RealPaths.isInsideAny(path, named));
		for (ParentPolicy policy : policies)
			denials.add(policy.readCoverage());
		List<Path> reached = new ArrayList<>();
		for (Path original : originals)
			reached.add(RealPaths.resolve(original.normalize()));

		Path evidence = Path.of(RequestArchive.READ_ONLY_EVIDENCE);
		return entry ->
		{
			if (!entry.startsWith(evidence) || entry.equals(evidence))
				return false;
			for (int index = 0; index < reached.size(); ++index)
			{
				Path copy = Path.of(RequestArchive.evidenceEntry(index));
				if (entry.startsWith(copy))
				{
					Path original = reached.get(index).resolve(copy.relativize(entry));
					return denials.stream().anyMatch(denial -> denial.test(original));
				}
			}
			return true;
		};
	}

	/**
	 * Prevents construction.
	 */
	private RequestedEvidence()
	{
	}
}
