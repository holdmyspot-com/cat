package com.holdmyspot.cat.claude.optimizer;

import com.holdmyspot.cat.common.optimizer.port.RequestUsage;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.file.DirectoryIteratorException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Reads the model requests that Claude Code records in the transcripts of a session's subagents. Claude Code documents
 * no format for these files. Claude Code 2.1.353 and 2.1.354 name each {@code agent-<agent id>.jsonl} and write an
 * {@code assistant} line for each block of a message's content, with the message's {@code id} and {@code usage}.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 */
final class SubagentTranscripts
{
	/**
	 * Matches the file names of subagent transcripts, which tells them from the root agent's transcript in the same
	 * directory.
	 */
	private static final String FILE_NAMES = "agent-*.jsonl";

	/**
	 * Prevents instantiation.
	 */
	private SubagentTranscripts()
	{
	}

	/**
	 * Reads the model requests of the subagent transcripts in a directory. A directory, file or line that cannot be read,
	 * or that is not in the form that this class knows, gives no request and no failure.
	 *
	 * @param directory the directory that holds a session's transcripts
	 * @param json      the JSON mapper
	 * @return each request that could be read, once, with the counts of its last line
	 */
	static List<RequestUsage> readRequests(Path directory, JsonMapper json)
	{
		Map<String, RequestUsage> requests = new LinkedHashMap<>();
		for (Path transcript : listTranscripts(directory))
			readTranscript(transcript, json, requests);
		return List.copyOf(requests.values());
	}

	/**
	 * Lists the subagent transcripts in a directory.
	 *
	 * @param directory the directory
	 * @return the regular files among them that could be listed, ordered by name
	 */
	private static List<Path> listTranscripts(Path directory)
	{
		List<Path> transcripts = new ArrayList<>();
		try (DirectoryStream<Path> entries = Files.newDirectoryStream(directory, FILE_NAMES))
		{
			for (Path entry : entries)
			{
				if (Files.isRegularFile(entry, LinkOption.NOFOLLOW_LINKS))
					transcripts.add(entry);
			}
		}
		catch (IOException | DirectoryIteratorException _)
		{
			// Requests that are not read are missing data, which the report shows by leaving their task out of the cost
		}
		transcripts.sort(null);
		return transcripts;
	}

	/**
	 * Adds the requests of one transcript, keeping those that were read before a failure to read on.
	 *
	 * @param transcript the transcript
	 * @param json       the JSON mapper
	 * @param requests   the requests by ID, to which this method adds
	 */
	private static void readTranscript(Path transcript, JsonMapper json, Map<String, RequestUsage> requests)
	{
		// A line holds one record, such as one block of a message, so one record at a time is held in memory
		try (BufferedReader lines = Files.newBufferedReader(transcript))
		{
			for (String line = lines.readLine(); line != null; line = lines.readLine())
				readRequest(line, json).ifPresent(request -> requests.put(request.id(), request));
		}
		catch (IOException _)
		{
			// As above, the requests that are not read are missing data
		}
	}

	/**
	 * Reads the model request that a line of a transcript describes.
	 *
	 * @param line the line
	 * @param json the JSON mapper
	 * @return the request, or empty if the line is not an {@code assistant} record that names its message and holds every
	 *   one of its token counts
	 */
	private static Optional<RequestUsage> readRequest(String line, JsonMapper json)
	{
		try
		{
			JsonNode record = json.readTree(line);
			if (!record.path("type").asString("").equals("assistant"))
				return Optional.empty();
			JsonNode message = record.path("message");
			String id = message.path("id").asString("");
			if (id.isBlank())
				return Optional.empty();
			return StreamJsonEvents.readTokenUsage(message.path("usage")).map(usage -> new RequestUsage(id, usage));
		}
		catch (JacksonException | IllegalArgumentException _)
		{
			// A line that is cut off, is not JSON or holds a count that is no token count describes no request
			return Optional.empty();
		}
	}
}
