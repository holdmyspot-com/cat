package com.holdmyspot.cat.common.runner;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * The denied reads of a launch that CAT adds, to it or to the session that requested it, which no {@code --deny-read}
 * names.
 * <p>
 * {@code paths} are the ones that only CAT's own options name. They add to what the session may not read and are no
 * launch denials, so the session still reads what the launch gives it from inside them, such as its evidence. Only
 * {@code folders} also open what another denial covers, because a session request can name the other paths, and nothing
 * that a request names may loosen a denial.
 * <p>
 * {@code soleFolders} are the {@code folders} that no {@code --cat-deny-read} names, which only CAT's request server or
 * broker chose. A resume whose asking session may not read what one holds leaves that out of its search of the resumed
 * session's repository and is not refused for it. For a path that {@code --cat-deny-read} names, it is refused.
 * <p>
 * {@code loginFiles} are the files that the runner denies because they hold the session's login. They are launch
 * denials, but the session's copies of its project may hold them, so that the command that reads a key finds it there.
 * <p>
 * {@code requesterLoginFiles} are the login and key files that CAT denied the session that requested this one. They are
 * launch denials too, and the session's copies never hold them. Like {@code loginFiles}, and unlike the paths that
 * {@code --deny-read} names, one of them makes the copies leave Git data out only if it lies inside a folder that they
 * are made from.
 *
 * @param paths               the paths that {@code --cat-deny-read} or {@code --cat-folder-deny-read} names and that
 *   no {@code --deny-read} or {@code --cat-login-deny-read} names
 * @param folders             the entries of {@code paths} that {@code --cat-folder-deny-read} names
 * @param soleFolders         the entries of {@code folders} that no {@code --cat-deny-read} names
 * @param loginFiles          the denied login files that no {@code --deny-read} or {@code --cat-login-deny-read} names
 * @param requesterLoginFiles the paths that {@code --cat-login-deny-read} names and that no {@code --deny-read} names
 * @param requestInputs       the folder beside the transcript that {@code --output} names, in which a session request
 *   broker keeps the extracted inputs of its request, or empty for a launch without {@code --output}
 */
public record CatDenials(List<Path> paths, List<Path> folders, List<Path> soleFolders, List<Path> loginFiles,
	List<Path> requesterLoginFiles, Optional<Path> requestInputs)
{
	/**
	 * The denials of a launch that names none of CAT's.
	 */
	public static final CatDenials NONE = new CatDenials(List.of(), List.of());

	/**
	 * Creates the denials.
	 *
	 * @param paths               the paths that {@code --cat-deny-read} or {@code --cat-folder-deny-read} names and
	 *   that no {@code --deny-read} or {@code --cat-login-deny-read} names
	 * @param folders             the entries of {@code paths} that {@code --cat-folder-deny-read} names
	 * @param soleFolders         the entries of {@code folders} that no {@code --cat-deny-read} names
	 * @param loginFiles          the denied login files that no {@code --deny-read} or {@code --cat-login-deny-read}
	 *   names
	 * @param requesterLoginFiles the paths that {@code --cat-login-deny-read} names and that no {@code --deny-read}
	 *   names
	 * @param requestInputs       the folder beside the transcript that {@code --output} names, in which a session request
	 *   broker keeps the extracted inputs of its request, or empty for a launch without {@code --output}
	 * @throws NullPointerException     if any argument is null or contains null
	 * @throws IllegalArgumentException if {@code folders} holds a path that {@code paths} does not, or
	 *                                  {@code soleFolders} one that {@code folders} does not
	 */
	public CatDenials
	{
		requireThat(paths, "paths").isNotNull();
		requireThat(folders, "folders").isNotNull();
		requireThat(soleFolders, "soleFolders").isNotNull();
		requireThat(loginFiles, "loginFiles").isNotNull();
		requireThat(requesterLoginFiles, "requesterLoginFiles").isNotNull();
		requireThat(requestInputs, "requestInputs").isNotNull();
		paths = List.copyOf(paths);
		folders = List.copyOf(folders);
		soleFolders = List.copyOf(soleFolders);
		loginFiles = List.copyOf(loginFiles);
		requesterLoginFiles = List.copyOf(requesterLoginFiles);
		if (!paths.containsAll(folders))
		{
			throw new IllegalArgumentException("Each of CAT's folder denials must be one of its denials: " + folders +
				" is not all in " + paths);
		}
		if (!folders.containsAll(soleFolders))
		{
			throw new IllegalArgumentException("Each folder that only CAT's folder option names must be one of CAT's " +
				"folder denials: " + soleFolders + " is not all in " + folders);
		}
	}

	/**
	 * Creates the denials of CAT's own options, in which no {@code --cat-deny-read} names a folder.
	 *
	 * @param paths   the paths that {@code --cat-deny-read} or {@code --cat-folder-deny-read} names and that no
	 *   {@code --deny-read} names
	 * @param folders the entries of {@code paths} that {@code --cat-folder-deny-read} names
	 * @throws NullPointerException     if any argument is null or contains null
	 * @throws IllegalArgumentException if {@code folders} holds a path that {@code paths} does not
	 */
	public CatDenials(List<Path> paths, List<Path> folders)
	{
		this(paths, folders, folders, List.of(), List.of(), Optional.empty());
	}

	/**
	 * Returns the denied reads of a launch that its caller names, which are the ones that CAT does not add itself.
	 *
	 * @param deniedReads the denied reads of the launch
	 * @return the entries of {@code deniedReads} that none of {@code paths}, {@code loginFiles} and
	 *   {@code requesterLoginFiles} holds, in their order
	 * @throws NullPointerException if {@code deniedReads} is null
	 */
	public List<Path> findNamed(Collection<Path> deniedReads)
	{
		List<Path> named = new ArrayList<>(deniedReads);
		named.removeAll(paths);
		named.removeAll(loginFiles);
		named.removeAll(requesterLoginFiles);
		return named;
	}

	/**
	 * Returns these denials after the launch also denies the files of its login. Each of those files is then a launch
	 * denial, and it is one of {@code loginFiles} unless {@code --deny-read} already names it or it is one of
	 * {@code requesterLoginFiles}.
	 *
	 * @param denied      the login files that the launch denies
	 * @param deniedReads the denied reads of the launch before it denies them
	 * @return the denials
	 */
	CatDenials withLoginFiles(List<Path> denied, List<Path> deniedReads)
	{
		List<Path> remainingPaths = new ArrayList<>(paths);
		remainingPaths.removeAll(denied);
		List<Path> remainingFolders = new ArrayList<>(folders);
		remainingFolders.removeAll(denied);
		List<Path> remainingSoleFolders = new ArrayList<>(soleFolders);
		remainingSoleFolders.removeAll(denied);
		Set<Path> logins = new LinkedHashSet<>(loginFiles);
		logins.addAll(denied);
		logins.removeAll(findNamed(deniedReads));
		logins.removeAll(requesterLoginFiles);
		return new CatDenials(remainingPaths, remainingFolders, remainingSoleFolders, List.copyOf(logins),
			requesterLoginFiles, requestInputs);
	}
}
