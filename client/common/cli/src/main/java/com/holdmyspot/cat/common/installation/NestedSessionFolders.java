package com.holdmyspot.cat.common.installation;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.nio.file.Path;

/**
 * Locates folders for requested sessions below the user's {@code .cat} directory, outside every project: one folder for
 * each harness that requests sessions, which holds one folder for each requesting session.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 */
public final class NestedSessionFolders
{
	/**
	 * Prevents instantiation.
	 */
	private NestedSessionFolders()
	{
	}

	/**
	 * Returns the directory that holds the folders of all requested sessions.
	 *
	 * @param userHome the user's home directory
	 * @return {@code .cat/nested} below {@code userHome}
	 * @throws NullPointerException if {@code userHome} is null
	 */
	public static Path root(Path userHome)
	{
		requireThat(userHome, "userHome").isNotNull();
		return userHome.resolve(".cat/nested");
	}

	/**
	 * Returns the directory that holds the folders of the sessions that one harness's sessions requested.
	 *
	 * @param userHome the user's home directory
	 * @param harness  the requesting sessions' harness identifier
	 * @return {@code <harness>} below {@link #root(Path)}
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code harness} does not name one folder, because it is blank, is {@code .} or
	 *                                  {@code ..}, or holds a path separator
	 */
	public static Path harnessFolder(Path userHome, String harness)
	{
		requireFolderName(harness, "harness");
		return root(userHome).resolve(harness);
	}

	/**
	 * Returns the directory that holds the folders of the sessions that one session requested.
	 *
	 * @param userHome  the user's home directory
	 * @param harness   the requesting session's harness identifier
	 * @param sessionId the requesting session's ID
	 * @return {@code <sessionId>} below {@link #harnessFolder(Path, String)}
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code harness} or {@code sessionId} does not name one folder, because it is
	 *                                  blank, is {@code .} or {@code ..}, or holds a path separator
	 */
	public static Path requesterFolder(Path userHome, String harness, String sessionId)
	{
		requireFolderName(sessionId, "sessionId");
		return harnessFolder(userHome, harness).resolve(sessionId);
	}

	/**
	 * Requires text to name one folder below the folder that it is resolved against.
	 *
	 * @param text      the text
	 * @param parameter the name of the parameter that holds the text
	 * @throws NullPointerException     if {@code text} is null
	 * @throws IllegalArgumentException if {@code text} is blank, is {@code .} or {@code ..}, or holds a path separator
	 */
	private static void requireFolderName(String text, String parameter)
	{
		requireThat(text, parameter).isNotBlank();
		if (text.equals(".") || text.equals("..") || text.contains("/") || text.contains("\\"))
			throw new IllegalArgumentException(parameter + " must name one folder: " + text);
	}
}
