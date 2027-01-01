package com.holdmyspot.cat.common.optimizer.workspace;

import java.io.IOException;
import java.nio.file.Path;

/**
 * Adds, recreates, removes and repairs Git's registration of a campaign's optimization worktree, which lies in the
 * {@code worktree} directory of the campaign directory. Git records the registration in the {@code worktrees}
 * directory of the project's repository.
 * <p>
 * No operation deletes or writes through a link on the way to a campaign's worktree or to its registration.
 * <p>
 * <b>Thread Safety:</b> Implementations must be thread-safe.
 */
public interface WorktreeRegistrar
{
	/**
	 * Adds the campaign's worktree, detached at the project's {@code HEAD}, creating the directory that holds the
	 * registrations if the repository has none. When the worktree has no {@code .git} file, a registration that names
	 * it and is not locked is removed first, because Git refuses to add a worktree that is still registered.
	 *
	 * @param project  the project, which is the top-level directory of its repository
	 * @param campaign the campaign directory
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws WorktreeRefusedException if a link stands on the way to the worktree or the repository's registrations,
	 *                                  or the operation is otherwise refused before it changes anything
	 * @throws IOException              if Git fails
	 */
	void add(Path project, Path campaign) throws IOException;

	/**
	 * Removes the campaign's worktree and its registration as {@link #remove(Path, Path)} does, and adds the worktree
	 * again as {@link #add(Path, Path)} does. A worktree that {@link #remove(Path, Path)} leaves in place because of a
	 * lock is not added again. The caller then writes the files that the worktree must hold.
	 *
	 * @param project  the project, which is the top-level directory of its repository
	 * @param campaign the campaign directory
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws WorktreeRefusedException if a link stands on the way to the worktree or the repository's registrations,
	 *                                  its registration is locked, CAT cannot tell whether a locked registration names
	 *                                  the worktree, or the operation is otherwise refused before it changes anything
	 * @throws IOException              if the worktree cannot be deleted or Git fails
	 */
	void recreate(Path project, Path campaign) throws IOException;

	/**
	 * Removes the campaign's worktree and Git's registration of it. The worktree's files are deleted following no link
	 * among them. The registrations removed are those whose {@code gitdir} file names the worktree, and the one that the
	 * worktree's {@code .git} file names when {@link #repair(Path, Path)} could give it to this worktree, as in a copied
	 * project. A registration of another worktree stays, also while that worktree's directory is missing. A worktree is
	 * left in place while one of the registrations to remove is locked, also when it has no {@code .git} file. It is
	 * also left in place when CAT cannot tell whether a locked registration names it, because the registrations cannot
	 * be read or a locked registration's {@code gitdir} file is not a regular file. A worktree that does not exist
	 * leaves only the removal of the registrations that name it and are not locked.
	 *
	 * @param project  the project, which is the top-level directory of its repository
	 * @param campaign the campaign directory
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws WorktreeRefusedException if a link stands on the way to the worktree or the repository's registrations,
	 *                                  its registration is locked, CAT cannot tell whether a locked registration names
	 *                                  the worktree, or the operation is otherwise refused before it changes anything
	 * @throws IOException              if the worktree cannot be deleted or Git fails
	 */
	void remove(Path project, Path campaign) throws IOException;

	/**
	 * Repairs the links between the campaign's worktree and the project's repository when they name another location:
	 * the worktree's {@code .git} file and its registration's {@code gitdir} file. Only the registration that the
	 * {@code .git} file names is repaired, and only when its {@code gitdir} names the {@code .git} file of the same
	 * campaign's worktree, below the same session, at whichever location the project had.
	 *
	 * @param project  the project, which is the top-level directory of its repository
	 * @param campaign the campaign directory
	 * @return {@code true} if the links name the worktree and the project's repository afterwards; {@code false} if
	 *   the worktree names no registration that the repository can give it, so that only
	 *   {@link #recreate(Path, Path)} reconnects it
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws WorktreeRefusedException if a link stands on the way to the worktree's {@code .git} file or its
	 *                                  registration, or is that file, or the operation is otherwise refused before it
	 *                                  changes anything
	 * @throws IOException              if Git fails or the links cannot be read or written
	 */
	boolean repair(Path project, Path campaign) throws IOException;
}
