package com.holdmyspot.cat.common.optimizer.cli;

import com.holdmyspot.cat.common.FileReplacer;
import com.holdmyspot.cat.common.optimizer.campaign.Campaign;
import com.holdmyspot.cat.common.optimizer.inventory.Sha256;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Map;
import java.util.TreeMap;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Records the failed attempts of the assertion checks that are undecided, each under the key of its check. The
 * campaign lock guards the file against other commands, and the methods of one instance exclude one another because
 * the checks of one command run concurrently.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 */
final class AssertionAttemptFile
{
	private final Object lock = new Object();
	private final Path file;
	private final JsonMapper json;
	private final FileReplacer replacer;

	/**
	 * Opens the local counter.
	 *
	 * @param heldOut the campaign's private held-out directory
	 * @param json the campaign's mapper
	 * @param replacer atomically replaces the counter
	 */
	AssertionAttemptFile(Path heldOut, JsonMapper json, FileReplacer replacer)
	{
		this.file = heldOut.resolve("assertion_attempts.json");
		this.json = json;
		this.replacer = replacer;
	}

	/**
	 * Returns the attempts that already failed for a check.
	 *
	 * @param key the exact input key of the check
	 * @return its failed attempts, or zero for a different or unseen check
	 * @throws IOException if the count cannot be read
	 */
	int failures(Sha256 key) throws IOException
	{
		synchronized (lock)
		{
			return read().getOrDefault(key.hex(), 0);
		}
	}

	/**
	 * Records the failure count before more attempts can run.
	 *
	 * @param key the logical check
	 * @param failures the failures, including the one that just ended
	 * @throws IOException if the count cannot be stored
	 */
	void failed(Sha256 key, int failures) throws IOException
	{
		synchronized (lock)
		{
			Map<String, Integer> counts = read();
			counts.put(key.hex(), failures);
			write(counts);
		}
	}

	/**
	 * Clears the count of a completed check.
	 *
	 * @param key the completed check's inputs
	 * @throws IOException if the count cannot be read or cleared
	 */
	void decided(Sha256 key) throws IOException
	{
		synchronized (lock)
		{
			Map<String, Integer> counts = read();
			if (counts.remove(key.hex()) != null)
				write(counts);
		}
	}

	/**
	 * Resets each exhausted budget before the campaign accepts a retry choice.
	 *
	 * @throws IOException if the count cannot be read or cleared
	 */
	void retry() throws IOException
	{
		synchronized (lock)
		{
			Map<String, Integer> counts = read();
			if (counts.values().removeIf(failures -> failures == Campaign.INFRASTRUCTURE_FAILURE_LIMIT))
				write(counts);
		}
	}

	/**
	 * Replaces the failure record.
	 *
	 * @param counts the failed attempts of each undecided check, by key; the file is removed if there are none
	 * @throws IOException if the record cannot be stored
	 */
	private void write(Map<String, Integer> counts) throws IOException
	{
		if (counts.isEmpty())
		{
			Files.deleteIfExists(file);
			return;
		}
		ObjectNode node = json.createObjectNode();
		ObjectNode checks = node.putObject("checks");
		for (Map.Entry<String, Integer> count : counts.entrySet())
			checks.put(count.getKey(), count.getValue());
		Path temporary = Files.createTempFile(file.getParent(), ".assertion-attempts-", ".json");
		try
		{
			Files.write(temporary, json.writeValueAsBytes(node));
			replacer.replace(temporary, file);
		}
		finally
		{
			Files.deleteIfExists(temporary);
		}
	}

	/**
	 * Reads the current failure record.
	 *
	 * @return the failed attempts of each undecided check, by key, which is empty before any recorded failure
	 * @throws IOException if the record is not readable or does not describe failures
	 */
	private Map<String, Integer> read() throws IOException
	{
		Map<String, Integer> counts = new TreeMap<>();
		if (Files.notExists(file, LinkOption.NOFOLLOW_LINKS))
			return counts;
		if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS))
			throw new IOException("The assertion attempt count is not a regular file.");
		try
		{
			JsonNode saved = json.readTree(Files.readAllBytes(file));
			JsonNode checks = saved.path("checks");
			if (checks.isMissingNode() && saved.has("check"))
				checks = json.createObjectNode().put(saved.path("check").asString(), saved.path("failures").intValue());
			if (!checks.isObject())
				throw new IOException("The assertion attempt count is malformed.");
			for (Map.Entry<String, JsonNode> entry : checks.properties())
			{
				JsonNode count = entry.getValue();
				if (!entry.getKey().matches("[0-9a-f]{64}") || !count.isInt() || count.intValue() < 1 ||
					count.intValue() > Campaign.INFRASTRUCTURE_FAILURE_LIMIT)
				{
					throw new IOException("The assertion attempt count is malformed.");
				}
				counts.put(entry.getKey(), count.intValue());
			}
			return counts;
		}
		catch (tools.jackson.core.JacksonException e)
		{
			throw new IOException("The assertion attempt count is malformed.", e);
		}
	}
}
