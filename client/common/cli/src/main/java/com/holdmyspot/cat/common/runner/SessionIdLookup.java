package com.holdmyspot.cat.common.runner;

import java.io.IOException;
import java.io.PrintWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

/**
 * Tells the session that launched a nested session the identifier that the nested session's harness gave it, from the
 * {@code session_id} record that the launcher wrote.
 * <p>
 * The answer comes from the record in the file alone, never from the launcher's process, its output stream or the
 * harness, so it is the same for every harness and for a caller that lost the stream that it was following.
 */
public final class SessionIdLookup
{
	/**
	 * The exit status while the harness has not reported the session's identifier.
	 */
	public static final int NOT_REPORTED = ConversationReply.NOT_ENDED;
	private static final JsonMapper JSON = JsonMapper.builder().build();

	/**
	 * Prints the identifier that the harness gave the launched session, or says why there is none.
	 * <p>
	 * A session whose harness reported its identifier prints it alone. One that has not prints
	 * {@code the harness has not reported the session ID yet}, and one whose conversation ended without it prints
	 * {@code the conversation ended as <status> before the harness reported a session ID}. A transcript has no end line,
	 * so it never gives the second answer.
	 *
	 * @param source the folder of the session's conversation, or the transcript of a launch without one
	 * @param output receives the text
	 * @return {@code 0} if the harness reported the identifier, {@value #NOT_REPORTED} if it has not, or {@code 1} if
	 *         the conversation ended without it
	 * @throws NullPointerException if any argument is null
	 * @throws IOException          if the record cannot be read
	 */
	public static int print(Path source, PrintWriter output) throws IOException
	{
		requireThat(source, "source").isNotNull();
		requireThat(output, "output").isNotNull();
		Path file = source;
		if (Files.isDirectory(source))
			file = source.resolve(Conversation.FROM_CHILD_FILE);
		List<String> lines = Files.readAllLines(file);
		String sessionId = null;
		String ended = null;
		for (String line : lines)
		{
			JsonNode record;
			try
			{
				record = JSON.readTree(line);
			}
			catch (JacksonException _)
			{
				// The writer has not finished this line, and the next check reads it whole
				continue;
			}
			if (record.path("type").asString("").equals(HarnessRunnerBridge.SESSION_ID_RECORD))
			{
				sessionId = record.path(HarnessRunnerBridge.SESSION_ID_FIELD).asString("");
				break;
			}
			if (record.has("ended"))
				ended = record.path("ended").asString("");
		}
		if (sessionId != null && !sessionId.isEmpty())
		{
			output.println(sessionId);
			return 0;
		}
		if (ended == null)
		{
			output.println("the harness has not reported the session ID yet");
			return NOT_REPORTED;
		}
		output.println("the conversation ended as " + ended + " before the harness reported a session ID");
		return 1;
	}

	/**
	 * Prevents construction.
	 */
	private SessionIdLookup()
	{
	}
}
