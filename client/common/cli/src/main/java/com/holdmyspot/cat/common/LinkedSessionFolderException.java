package com.holdmyspot.cat.common;

import java.io.IOException;
import java.io.Serial;
import java.nio.file.Path;

/**
 * Reports that {@code .cat} or {@code .cat/sessions} of a project is a link. CAT writes nothing through it, so a
 * session of the project gets no CAT session directory until the user replaces the link with a folder.
 */
public final class LinkedSessionFolderException extends IOException
{
	@Serial
	private static final long serialVersionUID = 1L;

	/**
	 * Creates the exception.
	 *
	 * @param link the folder that is a link
	 */
	LinkedSessionFolderException(Path link)
	{
		super(link + " is a link, and CAT writes nothing through it. Replace the link with a folder, then start a new " +
			"session.");
	}
}
