package com.holdmyspot.cat.common.optimizer.lint;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.nio.file.Path;
import java.util.Set;

/**
 * Where a campaign keeps held-out content.
 *
 * @param directories the held-out directories
 * @param files       every held-out file of the campaign, lint's records included
 */
public record HeldOutLayout(Set<Path> directories, Set<Path> files)
{
	/**
	 * Creates a layout.
	 *
	 * @param directories the held-out directories
	 * @param files       every held-out file of the campaign
	 * @throws NullPointerException if any of the arguments are null
	 */
	public HeldOutLayout
	{
		requireThat(directories, "directories").isNotNull();
		requireThat(files, "files").isNotNull();
		directories = Set.copyOf(directories);
		files = Set.copyOf(files);
	}
}
