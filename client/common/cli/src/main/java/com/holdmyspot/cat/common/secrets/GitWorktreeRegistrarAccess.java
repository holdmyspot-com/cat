package com.holdmyspot.cat.common.secrets;

import com.holdmyspot.cat.common.optimizer.workspace.GitWorktreeRegistrar;
import java.io.IOException;
import java.nio.file.Path;

/**
 * Exposes how {@link GitWorktreeRegistrar} repairs the links of a worktree step by step to the tests of CAT's modules.
 */
@FunctionalInterface
public interface GitWorktreeRegistrarAccess
{
	/**
	 * Repairs the links of a campaign's worktree as {@link GitWorktreeRegistrar#repair(Path, Path)} does, running an
	 * action between the reading of the links and the writing of them.
	 *
	 * @param registrar the registrar
	 * @param project   the project, which is the top-level directory of its repository
	 * @param campaign  the campaign directory
	 * @param afterRead runs after the links are read, when they name a registration of the project's repository
	 * @return {@code true} if the worktree's links are intact on return
	 * @throws NullPointerException if any argument is null
	 * @throws IOException          if the links cannot be repaired
	 */
	boolean repair(GitWorktreeRegistrar registrar, Path project, Path campaign, Runnable afterRead) throws IOException;
}
