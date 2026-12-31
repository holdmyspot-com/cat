package com.holdmyspot.cat.common.runner;

import com.holdmyspot.cat.common.runner.policy.RealPaths;
import com.holdmyspot.cat.common.runner.policy.SessionRefusedException;
import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Keeps the request server from using a link in place of a folder of a response. A response folder lies where the
 * requesting session can write, so that session can put a symbolic link, or a Windows junction, to another folder of
 * the machine in place of the responses folder, of a request's response directory in it, or of the results folder in
 * that directory.
 * <p>
 * Each method checks the folders when it is called. It does not detect a process that replaces a folder with a link
 * after that check, while the caller still uses the folder.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 */
final class ResponseFolder
{
	/**
	 * Held while a link in place of a response folder is replaced, so that one thread of the request server does not
	 * remove the folder that another of its threads put in the link's place.
	 */
	private static final Object REPLACEMENT_LOCK = new Object();

	/**
	 * Prevents construction.
	 */
	private ResponseFolder()
	{
	}

	/**
	 * Finds a link in place of the responses folder or of a request's response directory.
	 *
	 * @param directory the request's response directory, whose parent is the responses folder
	 * @return the responses folder if it is a link, otherwise {@code directory} if it is a link, or empty if neither is
	 * @throws IOException if the attributes of either folder cannot be read
	 */
	static Optional<Path> findLink(Path directory) throws IOException
	{
		Path responses = directory.getParent();
		if (RealPaths.isLink(responses))
			return Optional.of(responses);
		if (RealPaths.isLink(directory))
			return Optional.of(directory);
		return Optional.empty();
	}

	/**
	 * Returns why a request is refused whose response folder is a link.
	 *
	 * @param link the link
	 * @return the reason, which names the link
	 */
	static String refusal(Path link)
	{
		return "CAT follows no link in place of a response folder, so it wrote nothing through this one: " + link;
	}

	/**
	 * Refuses a link in place of the responses folder or of a request's response directory.
	 *
	 * @param directory the request's response directory, whose parent is the responses folder
	 * @throws SessionRefusedException if either folder is a link
	 * @throws IOException             if the attributes of either folder cannot be read
	 */
	static void requireNoLink(Path directory) throws IOException
	{
		Optional<Path> link = findLink(directory);
		if (link.isPresent())
			throw new SessionRefusedException(refusal(link.get()));
	}

	/**
	 * Puts a folder in the place of a link that lies where the responses folder or a request's response directory
	 * belongs. The link is removed, leaving what it leads to unchanged, and the response directory is created as a folder
	 * of the responses folder. When neither is a link, nothing changes.
	 *
	 * @param directory the request's response directory, whose parent is the responses folder
	 * @return the link that was removed, with the responses folder taking precedence, or empty if neither was a link
	 * @throws IOException if a link cannot be removed or a folder cannot be created
	 */
	static Optional<Path> replaceLinks(Path directory) throws IOException
	{
		synchronized (REPLACEMENT_LOCK)
		{
			Optional<Path> link = findLink(directory);
			if (link.isEmpty())
				return link;
			replaceLink(directory.getParent());
			replaceLink(directory);
			Files.createDirectories(directory);
			return link;
		}
	}

	/**
	 * Replaces a link with an empty folder, leaving what the link leads to unchanged. Anything else stays as it is.
	 *
	 * @param folder the path that must not be a link
	 * @throws IOException if the link cannot be removed or the folder cannot be created
	 */
	static void replaceLink(Path folder) throws IOException
	{
		synchronized (REPLACEMENT_LOCK)
		{
			if (!RealPaths.isLink(folder))
				return;
			Files.delete(folder);
			Files.createDirectory(folder);
		}
	}

	/**
	 * Writes the response of a request into its response directory, atomically. A link in place of the responses folder
	 * or of the directory is first replaced, as {@link #replaceLinks(Path)} does.
	 *
	 * @param json      the document mapper
	 * @param directory the request's response directory
	 * @param response  the response
	 * @throws IOException if the response cannot be written
	 */
	static void write(JsonMapper json, Path directory, ObjectNode response) throws IOException
	{
		replaceLinks(directory);
		SessionRequestCli.write(json, directory.resolve(WorktreeResponse.FILE_NAME), response);
	}

	/**
	 * Creates the results folder of a request, which must not exist yet. Nothing that already lies at its path is
	 * followed or used.
	 *
	 * @param results the results folder, directly inside the request's response directory
	 * @throws SessionRefusedException if the responses folder or the response directory is a link, or something already
	 *                                 lies at {@code results}
	 * @throws IOException             if the folder cannot be created
	 */
	static void createResults(Path results) throws IOException
	{
		requireNoLink(results.getParent());
		try
		{
			Files.createDirectory(results);
		}
		catch (FileAlreadyExistsException e)
		{
			throw new SessionRefusedException("CAT follows no link in place of the results folder, so it makes that " +
				"folder itself, and something already lies there: " + results, e);
		}
	}
}
