package com.holdmyspot.cat.common.runner;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

import com.holdmyspot.cat.common.git.Git;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;

/**
 * Lists the files and folders of a project that its Git ignore rules ignore, so that a copy of the project can leave
 * them out.
 */
final class IgnoredProjectFiles
{
	/**
	 * Prevents instantiation.
	 */
	private IgnoredProjectFiles()
	{
	}

	/**
	 * Returns what Git ignores in a project, as Git decides: the {@code .gitignore} files of the project, its
	 * {@code .git/info/exclude} and the user's global exclude file. A file that Git tracks is not ignored, whatever the
	 * rules say. A folder whose content is all ignored is listed once, not file by file.
	 * <p>
	 * A project without a {@code .git} entry at its root has no ignore rules that apply to it, even if a folder that
	 * holds it is a Git work tree, so nothing in it is ignored.
	 *
	 * @param project the real path of the project's root directory
	 * @return the real paths of the ignored files and folders, which is empty if the project has no {@code .git} entry
	 * @throws NullPointerException if {@code project} is null
	 * @throws IOException          if the project has a {@code .git} entry but Git cannot list its ignored files
	 */
	static Set<Path> list(Path project) throws IOException
	{
		requireThat(project, "project").isNotNull();
		Set<Path> ignored = new HashSet<>();
		if (!Files.exists(project.resolve(".git"), NOFOLLOW_LINKS))
			return ignored;
		byte[] output = new Git(project).bytes("ls-files", "-z", "--others", "--ignored", "--exclude-standard",
			"--directory");
		for (String entry : new String(output, UTF_8).split("\0"))
		{
			if (!entry.isEmpty())
				ignored.add(project.resolve(entry));
		}
		return ignored;
	}
}
