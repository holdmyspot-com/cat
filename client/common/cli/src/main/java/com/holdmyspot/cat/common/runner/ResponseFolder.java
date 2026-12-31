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
	 * or of the directory is first replaced, as {@link #replaceLinks(Path)} does. What the request left in the folder
	 * went with the folder that the link replaced, so the response written then states only that the request was not
	 * carried out: its status is that of {@code response} if that reports a refusal or a failure and {@code refused}
	 * otherwise, its reason adds {@link #refusal(Path)} to the reason of {@code response}, and it holds no other field of
	 * {@code response} except {@code format_version} and {@code id}.
	 *
	 * @param json      the document mapper
	 * @param directory the request's response directory
	 * @param response  the response, which holds {@code format_version}, {@code id} and {@code status}, and
	 *                  {@code reason} unless it has none
	 * @throws IOException if the response cannot be written
	 */
	static void write(JsonMapper json, Path directory, ObjectNode response) throws IOException
	{
		Optional<Path> link = replaceLinks(directory);
		ObjectNode written = response;
		if (link.isPresent())
			written = refuse(json, response, refusal(link.get()));
		SessionRequestCli.write(json, directory.resolve(WorktreeResponse.FILE_NAME), written);
	}

	/**
	 * Returns the response that reports that a request was not carried out in place of another response.
	 *
	 * @param json     the document mapper
	 * @param response the other response
	 * @param refusal  why the other response cannot be given
	 * @return the response
	 */
	private static ObjectNode refuse(JsonMapper json, ObjectNode response, String refusal)
	{
		String status = response.path("status").asString("");
		if (!status.equals(WorktreeRequest.FAILED))
			status = WorktreeRequest.REFUSED;
		String reason = response.path("reason").asString("");
		if (reason.isEmpty())
			reason = refusal;
		else if (!reason.contains(refusal))
			reason = reason + "\n" + refusal;
		return json.createObjectNode().put("format_version", response.path("format_version").asInt()).
			put("id", response.path("id").asString("")).put("status", status).put("reason", reason);
	}

	/**
	 * Creates a folder of a response, which must not exist yet. Nothing that already lies at its path is followed or
	 * used.
	 *
	 * @param folder the folder, whose parent exists
	 * @throws SessionRefusedException if the parent of {@code folder} or the folder that holds that parent is a link, or
	 *                                 something already lies at {@code folder}
	 * @throws IOException             if the folder cannot be created
	 */
	static void createFolder(Path folder) throws IOException
	{
		requireNoLink(folder.getParent());
		try
		{
			Files.createDirectory(folder);
		}
		catch (FileAlreadyExistsException e)
		{
			throw new SessionRefusedException("CAT follows no link in place of a folder of a response, so it makes that " +
				"folder itself, and something already lies there: " + folder, e);
		}
	}
}
