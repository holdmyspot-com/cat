package com.holdmyspot.cat.common.runner;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.runner.policy.ExtraPermissions;
import com.holdmyspot.cat.common.runner.policy.ParentPolicy;
import com.holdmyspot.cat.common.runner.policy.RealPaths;
import com.holdmyspot.cat.common.runner.policy.SessionRefusedException;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.stream.Stream;

/**
 * The read denials of a launch that no permission which CAT adds for the session may undo: the paths that the launch's
 * {@code --deny-read} names, and those that the sandbox of the session that asks for the launch denies reading. Each
 * one covers everything below it, so that no evidence, link target or writable folder there opens what it denies.
 * <p>
 * The denials that only CAT's options name are not among them, as {@link CatDenials} describes. A file that lies below
 * one of these denials stays open only in the session's own folder and in the folders of
 * {@link CatDenials#folders()}.
 * <p>
 * Whoever chooses one of those folders names it by a path that passes no link. In a launch that denies reading a path,
 * {@link #of} refuses a folder whose path passes a link by then, so that no link decides which files an exception
 * opens.
 * <p>
 * The paths are compared as the files that they reach through symbolic links.
 */
public final class LaunchDenials
{
	private final ParentPolicy bound;
	private final List<Path> namedDenials;
	private final List<Path> policyDenials;
	private final List<Path> policyReallowances;
	private final List<Path> catFolders;

	/**
	 * Creates the denials.
	 *
	 * @param bound              the policy of the session that asks for the launch
	 * @param namedDenials       the real paths that the launch's {@code --deny-read} names
	 * @param policyDenials      the real paths that the asking session's sandbox denies reading
	 * @param policyReallowances the real paths inside {@code policyDenials} that the asking session reads nonetheless
	 * @param catFolders         the real paths of the session's folders and of CAT's folders, which these denials do not
	 *                           cover when such a folder lies below them
	 */
	private LaunchDenials(ParentPolicy bound, List<Path> namedDenials, List<Path> policyDenials,
		List<Path> policyReallowances, List<Path> catFolders)
	{
		this.bound = bound;
		this.namedDenials = List.copyOf(namedDenials);
		this.policyDenials = List.copyOf(policyDenials);
		this.policyReallowances = List.copyOf(policyReallowances);
		this.catFolders = List.copyOf(catFolders);
	}

	/**
	 * Returns the denials of a launch.
	 *
	 * @param deniedReads    the files and directories that the launch denies the session reading
	 * @param catDenials     the denials that only CAT's options name; their paths in {@code deniedReads} are no launch
	 *                       denials
	 * @param bound          the policy of the session that asks for the launch
	 * @param sessionFolder  the folder of the launch's session
	 * @return the denials
	 * @throws NullPointerException    if any argument is null
	 * @throws SessionRefusedException if the launch or {@code bound} denies reading a path, and the path of
	 *                                 {@code sessionFolder} or of one of the folders of {@code catDenials} passes a link,
	 *                                 as {@link RealPaths#resolveUnlessLinked(Path)} reports
	 * @throws IOException             if an entry in a path cannot be read
	 */
	public static LaunchDenials of(List<Path> deniedReads, CatDenials catDenials, ParentPolicy bound,
		Path sessionFolder) throws IOException
	{
		requireThat(deniedReads, "deniedReads").isNotNull();
		requireThat(catDenials, "catDenials").isNotNull();
		requireThat(bound, "bound").isNotNull();
		requireThat(sessionFolder, "sessionFolder").isNotNull();

		// The paths are compared as written, so that no link or other name that a session request gives for a path
		// removes the denial of that path
		List<Path> named = new ArrayList<>(deniedReads);
		named.removeAll(catDenials.paths());
		List<Path> namedDenials = resolve(named);
		List<Path> exceptions = new ArrayList<>(catDenials.folders());
		exceptions.add(sessionFolder);
		List<Path> catFolders;
		// Without a denial there is no exception that a link could move
		if (deniesReading(deniedReads, catDenials, bound))
		{
			// Each exception is the path that the check saw, because resolving the folder again would follow a link put
			// there since and open what that link reaches. The check runs before the folders are taken out of the bound's
			// denials, so that a moved one removes none of them
			catFolders = new ArrayList<>();
			for (Path folder : exceptions)
				catFolders.add(requireNotMoved(folder));
		}
		else
			catFolders = resolve(exceptions);

		List<Path> policyDenials = new ArrayList<>();
		List<Path> policyReallowances = List.of();
		if (bound.sandboxed())
		{
			policyDenials.addAll(RealPaths.resolveAll(bound.readDenials()));
			// The asking session's sandbox also lists the folders that CAT hides from that session
			policyDenials.removeAll(catFolders);
			policyReallowances = RealPaths.resolveAll(bound.readReallowances());
		}
		return new LaunchDenials(bound, namedDenials, policyDenials, policyReallowances, catFolders);
	}

	/**
	 * Indicates whether a launch denies reading a path, apart from the denials that only CAT's options name.
	 *
	 * @param deniedReads the files and directories that the launch denies the session reading
	 * @param catDenials  the denials that only CAT's options name; their paths in {@code deniedReads} are no launch
	 *                    denials
	 * @param bound       the policy of the session that asks for the launch
	 * @return {@code true} if the launch or {@code bound} denies reading a path
	 * @throws NullPointerException if any argument is null
	 */
	public static boolean deniesReading(List<Path> deniedReads, CatDenials catDenials, ParentPolicy bound)
	{
		requireThat(deniedReads, "deniedReads").isNotNull();
		requireThat(catDenials, "catDenials").isNotNull();
		requireThat(bound, "bound").isNotNull();
		boolean namesDenial = !catDenials.paths().containsAll(deniedReads);
		return namesDenial || (bound.sandboxed() && !bound.readDenials().isEmpty());
	}

	/**
	 * Returns the real path of a folder that is an exception from these denials, and refuses the folder if its path
	 * passes a link.
	 * <p>
	 * The request server, broker or runner that chose the folder passed a path that passes no link. A sandboxed requester
	 * can replace the folder with a link into a denied folder before the session starts, which would open that folder
	 * through the exception.
	 *
	 * @param folder the folder as the launch was given it
	 * @return the real path that the check saw
	 * @throws SessionRefusedException if the folder's path passes a link, as
	 *                                 {@link RealPaths#resolveUnlessLinked(Path)} reports
	 * @throws IOException             if an entry in the path cannot be read
	 */
	private static Path requireNotMoved(Path folder) throws IOException
	{
		Path given = folder.toAbsolutePath().normalize();
		Optional<Path> checked = RealPaths.resolveUnlessLinked(given);
		if (checked.isPresent())
			return checked.get();

		// A link that is left unresolved, or that changes only letter case on Windows, leaves no other folder to name
		Path target = RealPaths.resolve(given);
		String reached = "";
		if (!target.equals(given))
			reached = " The folder's path reaches " + target + ".";
		Optional<Path> link = RealPaths.findPassedLink(given);
		if (link.isPresent())
		{
			throw new SessionRefusedException("CAT does not start the session, because the path of the folder " + given +
				" passes " + link.get() + ", which could let the session read what is denied: it is a link, a junction or a " +
				"mounted volume, or CAT cannot read where it leads." + reached + " Use a path that passes none of these, " +
				"such as by moving the folder; for a mounted volume, use its drive letter. Remove " + link.get() +
				" only if it is a link or a junction that you did not create.");
		}
		// No part is a link when looked for again: the link was removed since, or only the resolved path showed one
		throw new SessionRefusedException("CAT does not start the session, because the path of the folder " + given +
			" passed a link, a junction or a mounted volume when CAT checked it, which could let the session read what is " +
			"denied." + reached + " Start the session again. If CAT refuses it again, use a path that passes none of these.");
	}

	/**
	 * Indicates whether these denials keep a path from the session.
	 *
	 * @param path a file or directory
	 * @return {@code true} if a denial names {@code path} or a folder that holds it, and no folder of CAT's between the
	 *   two holds {@code path}
	 * @throws NullPointerException if {@code path} is null
	 * @throws IOException          if a symbolic link in the path cannot be read
	 */
	public boolean covers(Path path) throws IOException
	{
		requireThat(path, "path").isNotNull();
		Path resolved = RealPaths.resolve(path.toAbsolutePath());
		return findNamedDenialOf(resolved).isPresent() || findPolicyDenialOf(resolved).isPresent();
	}

	/**
	 * Returns the paths that these denials do not keep from the session.
	 *
	 * @param paths the files and directories
	 * @return the paths of {@code paths} that {@link #covers(Path)} does not report, in their order
	 * @throws NullPointerException if {@code paths} is null or contains null
	 * @throws IOException          if a symbolic link in a path cannot be read
	 */
	public List<Path> uncovered(List<Path> paths) throws IOException
	{
		requireThat(paths, "paths").isNotNull();
		List<Path> result = new ArrayList<>();
		for (Path path : paths)
		{
			if (!covers(path))
				result.add(path);
		}
		return List.copyOf(result);
	}

	/**
	 * Returns a test of which files the session that asks for the launch may read itself, as its sandbox decides: those
	 * outside what that sandbox denies it, which includes the folders of other requested sessions when it is confined to
	 * its own folder, and in its own folder those that no denial inside that folder names. Neither the exceptions that a
	 * folder of CAT's makes from these denials nor the session's folder of the launch counts.
	 *
	 * @return a test of a path that is absolute and reaches its file through no symbolic link, which holds for every path
	 *   when that session is not sandboxed
	 * @throws IOException if a symbolic link in a path cannot be read, or a path follows more than 40 links
	 */
	Predicate<Path> findRequesterReadable() throws IOException
	{
		return bound.readCoverageWithSessionFoldersOpen().negate();
	}

	/**
	 * Returns the paths that the asking session's sandbox denies reading, apart from those inside a path that it allows
	 * again.
	 *
	 * @return the real paths
	 */
	public List<Path> findPolicyReads()
	{
		return policyDenials.stream().filter(denial -> !RealPaths.isInsideAny(denial, policyReallowances)).toList();
	}

	/**
	 * Returns the paths that the asking session's sandbox allows below a folder that it denies, apart from those that
	 * the launch's {@code --deny-read} covers.
	 *
	 * @return the real paths
	 * @throws IOException if a symbolic link in a path cannot be read
	 */
	public List<Path> findReallowedReads() throws IOException
	{
		return uncovered(policyReallowances);
	}

	/**
	 * Returns the files and folders that a launch lets the session read even below a folder that it denies: the session's
	 * own folder, the evidence that these denials do not keep from the session, and the link targets that the launch
	 * grants.
	 *
	 * @param sessionFolder    the folder of the launch's session
	 * @param readOnlyEvidence the evidence directories and files that the launch's caller lets the session read
	 * @param grantedTargets   the link targets that the launch grants the session
	 * @return the files and folders
	 * @throws NullPointerException if any argument is null or a list contains null
	 * @throws IOException          if a symbolic link in a path cannot be read
	 */
	public List<Path> findOpened(Path sessionFolder, List<Path> readOnlyEvidence, List<Path> grantedTargets)
		throws IOException
	{
		requireThat(sessionFolder, "sessionFolder").isNotNull();
		requireThat(readOnlyEvidence, "readOnlyEvidence").isNotNull();
		requireThat(grantedTargets, "grantedTargets").isNotNull();
		List<Path> opened = new ArrayList<>();
		opened.add(sessionFolder);
		opened.addAll(uncovered(readOnlyEvidence));
		opened.addAll(grantedTargets);
		return List.copyOf(opened);
	}

	/**
	 * Finds a denial that reading a path, with everything below it, would undo.
	 *
	 * @param path a file or directory
	 * @return the denial that covers {@code path}, as {@link #covers(Path)} describes, or else one that lies inside
	 *   {@code path}; empty if reading {@code path} opens nothing that is denied
	 * @throws NullPointerException if {@code path} is null
	 * @throws IOException          if a symbolic link in the path cannot be read
	 */
	public Optional<Path> findOverlapping(Path path) throws IOException
	{
		requireThat(path, "path").isNotNull();
		Path resolved = RealPaths.resolve(path.toAbsolutePath());
		return findNamedDenialOf(resolved).
			or(() -> findPolicyDenialOf(resolved)).
			or(() -> Stream.concat(namedDenials.stream(), policyDenials.stream()).
				filter(denial -> denial.startsWith(resolved)).
				findFirst());
	}

	/**
	 * Refuses extra permissions that let the session write what these denials keep from it, as a session reads what it
	 * may write.
	 *
	 * @param writes the files and directories that the extra permissions let the session write
	 * @throws NullPointerException    if {@code writes} is null or contains null
	 * @throws SessionRefusedException if a denial covers one of {@code writes}, as {@link #covers(Path)} describes
	 * @throws IOException             if a symbolic link in a path cannot be read
	 */
	public void requireWritesOutside(List<Path> writes) throws IOException
	{
		requireThat(writes, "writes").isNotNull();
		for (Path write : writes)
		{
			Path resolved = RealPaths.resolve(write.toAbsolutePath());
			Optional<Path> named = findNamedDenialOf(resolved);
			if (named.isPresent())
				throw refusal(write, named.get(), "--deny-read denies it reading", "stop denying " + named.get());
			Optional<Path> policy = findPolicyDenialOf(resolved);
			if (policy.isPresent())
			{
				throw refusal(write, policy.get(), "the sandbox of the session that asks for this one denies reading",
					"let that session read " + policy.get());
			}
		}
	}

	/**
	 * Returns the refusal of a write that a denial covers.
	 *
	 * @param write  the path that the extra permissions let the session write
	 * @param denial the denial that covers {@code write}
	 * @param source what denies {@code denial}, worded to follow "inside {@code denial}, which "
	 * @param remedy what else than removing the write avoids the refusal
	 * @return the refusal
	 */
	private static SessionRefusedException refusal(Path write, Path denial, String source, String remedy)
	{
		return new SessionRefusedException("The extra permissions of " + ExtraPermissions.OPTION +
			" let the session write " + write + ", inside " + denial + ", which " + source + ". CAT does not start the " +
			"session, because the write would let it read what is denied. Remove the write from " +
			ExtraPermissions.OPTION + " or " + remedy + ".");
	}

	/**
	 * Finds the path of the launch's {@code --deny-read} that covers a path.
	 *
	 * @param path a real path
	 * @return the denial, or empty if none covers the path
	 */
	private Optional<Path> findNamedDenialOf(Path path)
	{
		return namedDenials.stream().filter(denial -> coversBelow(denial, path)).findFirst();
	}

	/**
	 * Finds the denial of the asking session's sandbox that covers a path.
	 *
	 * @param path a real path
	 * @return the denial, or empty if none covers the path or that session reads it nonetheless
	 */
	private Optional<Path> findPolicyDenialOf(Path path)
	{
		if (RealPaths.isInsideAny(path, policyReallowances))
			return Optional.empty();
		return policyDenials.stream().filter(denial -> coversBelow(denial, path)).findFirst();
	}

	/**
	 * Indicates whether one denial covers a path.
	 *
	 * @param denial a real denied path
	 * @param path   a real path
	 * @return {@code true} if {@code path} is or lies inside {@code denial}, and no folder of CAT's below
	 *   {@code denial} holds {@code path}
	 */
	private boolean coversBelow(Path denial, Path path)
	{
		return path.startsWith(denial) && catFolders.stream().noneMatch(folder -> path.startsWith(folder) &&
			folder.startsWith(denial) && !folder.equals(denial));
	}

	/**
	 * Returns the real paths of paths.
	 *
	 * @param paths the paths
	 * @return the real path of each, each once
	 * @throws IOException if a symbolic link in a path cannot be read
	 */
	private static List<Path> resolve(List<Path> paths) throws IOException
	{
		return RealPaths.resolveAll(paths.stream().map(Path::toAbsolutePath).toList());
	}
}
