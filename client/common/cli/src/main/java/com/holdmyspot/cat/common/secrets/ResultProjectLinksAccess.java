package com.holdmyspot.cat.common.secrets;

import com.holdmyspot.cat.common.runner.ResultProjectLinks;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Map;

/**
 * Exposes how {@link ResultProjectLinks} creates the links that a draft's declarations name to the module's tests.
 */
@FunctionalInterface
public interface ResultProjectLinksAccess
{
	/**
	 * Creates each declared link in the map's order, and leaves a link that already has its declared target.
	 *
	 * @param declarations the literal target of each link, by the link's absolute path
	 * @throws IOException if a link has another target than the declared one, or a link cannot be read or created; a
	 *                     refused call removes the links that it created
	 */
	void createDeclaredLinks(Map<Path, Path> declarations) throws IOException;
}
