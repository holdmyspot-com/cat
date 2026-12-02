package com.holdmyspot.cat.common.runner.policy;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

/**
 * Folders whose writes CAT requires a session's sandbox to deny, because CAT trusts their files and runs them outside
 * that sandbox, and what the user does to add the denials again. CAT's install adds these denials to the harness's
 * settings, so a session that lacks them lost them after the install.
 *
 * @param folders the absolute folders
 * @param fix     what the user does to add the denials again, as one or more sentences without the last one's final
 *                period
 */
public record RequiredWriteDenials(List<Path> folders, String fix)
{
	/**
	 * Creates the denials.
	 *
	 * @param folders the absolute folders
	 * @param fix     what the user does to add the denials again, as one or more sentences without the last one's
	 *                final period
	 * @throws NullPointerException     if any of the arguments are null, or {@code folders} contains null
	 * @throws IllegalArgumentException if {@code folders} is empty or holds a relative path, or {@code fix} is blank
	 */
	public RequiredWriteDenials
	{
		folders = List.copyOf(folders);
		requireThat(folders, "folders").isNotEmpty();
		for (Path folder : folders)
			requireThat(folder, "folder").isAbsolute();
		requireThat(fix, "fix").isNotBlank();
	}

	/**
	 * Returns a refusal with the fix that adds these denials again when the path that it refuses lies in one of the
	 * folders, as the folder's path names it or as the file system resolves it. Any other refusal is returned
	 * unchanged.
	 *
	 * @param refusal the refusal
	 * @return the refusal, with this fix when it refuses a path in one of the folders
	 * @throws NullPointerException if {@code refusal} is null
	 * @throws IOException          if a symbolic link in a path cannot be read, or a path follows more than 40 links
	 */
	public PolicyRefusal explain(PolicyRefusal refusal) throws IOException
	{
		requireThat(refusal, "refusal").isNotNull();
		Optional<Path> source = refusal.source();
		if (source.isEmpty())
			return refusal;
		Path path = source.get().normalize();
		if (RealPaths.isInsideAny(path, folders) ||
			RealPaths.isInsideAny(RealPaths.resolve(path), RealPaths.resolveAll(folders)))
		{
			return refusal.withFix(fix);
		}
		return refusal;
	}
}
