package com.holdmyspot.cat.common.runner.test;

import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.Yielding;
import com.holdmyspot.cat.common.runner.Conversation;
import com.holdmyspot.cat.common.runner.SessionIdLookup;
import com.holdmyspot.cat.common.runner.SessionRequestCli;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.testng.annotations.Test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

/**
 * Tests {@link SessionIdLookup}, which {@code request-session --session-id} runs.
 */
public final class SessionIdLookupTest
{
	private static final String SESSION_ID = "5f0c2a8e-7b1d-4e3a-9c6f-2d8b1a4e7c90";
	private static final String SESSION_ID_RECORD = "{\"type\":\"session_id\",\"session_id\":\"" + SESSION_ID + "\"}";

	/**
	 * Creates the test fixture.
	 */
	public SessionIdLookupTest()
	{
	}

	/**
	 * Verifies that a conversation whose child reported its session ID prints the ID alone, whatever else the
	 * conversation holds, and that it prints it again after the conversation ended.
	 *
	 * @throws IOException if the conversation's files cannot be written
	 */
	@Test(timeOut = 10_000)
	public void printsReportedId() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path folder = cleanup.add(Files.createTempDirectory("cat-conversation-")).resolve("conversation");
			try (Conversation conversation = Conversation.open(folder))
			{
				conversation.childRecord("{\"type\":\"started\"}");
				conversation.childRecord(SESSION_ID_RECORD);
				conversation.childRecord("{\"type\":\"turn_completed\",\"exit_code\":0,\"error\":\"\"," +
					"\"assistant_response\":\"one\"}");

				requireThat(print(folder), "whileRunning").isEqualTo("0|" + SESSION_ID + "\n");

				conversation.end("completed");

				requireThat(print(folder), "afterEnd").isEqualTo("0|" + SESSION_ID + "\n");
			}
		}
	}

	/**
	 * Verifies that a conversation whose harness has not reported its session ID answers {@code 75} while the
	 * conversation runs, for any records that it holds, and that the answer changes to the ID once it arrives. The
	 * answer is the one that a Claude Code session gives before its first turn and a Codex session never gives.
	 *
	 * @throws IOException if the conversation's files cannot be written
	 */
	@Test(timeOut = 10_000)
	public void reportsIdNotReportedYetWhileRunning() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path folder = cleanup.add(Files.createTempDirectory("cat-conversation-")).resolve("conversation");
			try (Conversation conversation = Conversation.open(folder))
			{
				requireThat(print(folder), "beforeAnyRecord").
					isEqualTo("75|the harness has not reported the session ID yet\n");
				conversation.childRecord("{\"type\":\"started\"}");
				conversation.childRecord("{\"type\":\"waiting\",\"quiet_seconds\":30}");
				requireThat(print(folder), "whileQuiet").
					isEqualTo("75|the harness has not reported the session ID yet\n");

				conversation.childRecord(SESSION_ID_RECORD);

				requireThat(print(folder), "afterReport").isEqualTo("0|" + SESSION_ID + "\n");
			}
		}
	}

	/**
	 * Verifies that a conversation that ended before its harness reported a session ID says so and fails, so that a
	 * caller that asks again never waits for an ID that cannot come.
	 *
	 * @throws IOException if the conversation's files cannot be written
	 */
	@Test(timeOut = 10_000)
	public void failsWhenConversationEndedWithoutId() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path folder = cleanup.add(Files.createTempDirectory("cat-conversation-")).resolve("conversation");
			try (Conversation conversation = Conversation.open(folder))
			{
				conversation.childRecord("{\"type\":\"started\"}");
				conversation.end("failed");

				requireThat(print(folder), "afterEnd").
					isEqualTo("1|the conversation ended as failed before the harness reported a session ID\n");
			}
		}
	}

	/**
	 * Verifies that a launch without a conversation is answered from its transcript in the same way: the ID once the
	 * transcript holds it, and {@code 75} until then, because a transcript has no end line.
	 *
	 * @throws IOException if the transcript cannot be written
	 */
	@Test(timeOut = 10_000)
	public void readsTranscriptWithoutConversation() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path transcript = cleanup.add(Files.createTempDirectory("cat-transcript-")).resolve("transcript.jsonl");
			Files.writeString(transcript, "{\"type\":\"started\"}\n");
			requireThat(print(transcript), "beforeReport").
				isEqualTo("75|the harness has not reported the session ID yet\n");

			Files.writeString(transcript, "{\"type\":\"started\"}\n" + SESSION_ID_RECORD + "\n" +
				"{\"type\":\"completed\"}\n");

			requireThat(print(transcript), "afterReport").isEqualTo("0|" + SESSION_ID + "\n");
		}
	}

	/**
	 * Verifies that a line that the writer has not finished is not an answer, and that the next check reads it whole.
	 *
	 * @throws IOException if the conversation's files cannot be written
	 */
	@Test(timeOut = 10_000)
	public void ignoresUnfinishedLine() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path folder = cleanup.add(Files.createTempDirectory("cat-conversation-")).resolve("conversation");
			try (Conversation _ = Conversation.open(folder))
			{
				Files.writeString(folder.resolve(Conversation.FROM_CHILD_FILE),
					"{\"type\":\"session_id\",\"session_i");

				requireThat(print(folder), "unfinished").
					isEqualTo("75|the harness has not reported the session ID yet\n");
			}
		}
	}

	/**
	 * Verifies that the command refuses a path that it cannot read and options that it does not define.
	 *
	 * @throws IOException if the test's files cannot be written
	 */
	@Test(timeOut = 10_000)
	public void refusesBadOptions() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path folder = cleanup.add(Files.createTempDirectory("cat-conversation-")).resolve("conversation");
			try (Conversation _ = Conversation.open(folder))
			{
				for (String[] args : new String[][]
					{
						{"--session-id"},
						{"--session-id", folder.toString(), "--session-id", folder.toString()},
						{"--session-id", folder.toString(), "--turn", "1"},
						{"--session-id", folder.toString(), "extra"}
					})
				{
					try
					{
						SessionRequestCli.sessionId(args, new PrintWriter(new StringWriter()));
						throw new AssertionError("Accepted " + String.join(" ", args));
					}
					catch (IllegalArgumentException _)
					{
						// Expected
					}
				}
			}
		}
	}

	/**
	 * Verifies that {@code request-session --session-id} answers outside a harness session and needs no request
	 * server, and that a path that it cannot read is a refusal and not a failure to find the ID.
	 *
	 * @throws IOException if the conversation's files cannot be written
	 */
	@Test(timeOut = 10_000)
	public void launcherAnswersWithoutServer() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path folder = cleanup.add(Files.createTempDirectory("cat-conversation-")).resolve("conversation");
			try (Conversation conversation = Conversation.open(folder))
			{
				conversation.childRecord(SESSION_ID_RECORD);

				StringWriter output = new StringWriter();
				StringWriter errors = new StringWriter();
				int status = SessionRequestCli.run(new String[]{"--session-id", folder.toString()},
					Map.of(), cleanup.add(Files.createTempDirectory("cat-plugin-")),
					Yielding.waiting(), new PrintWriter(output, true), new PrintWriter(errors, true));
				requireThat(status, "status").isEqualTo(0);
				requireThat(output.toString().strip(), "output").isEqualTo(SESSION_ID);

				StringWriter missingErrors = new StringWriter();
				int missing = SessionRequestCli.run(new String[]{"--session-id", folder.resolve("absent").toString()},
					Map.of(), cleanup.add(Files.createTempDirectory("cat-plugin-")),
					Yielding.waiting(), new PrintWriter(new StringWriter(), true), new PrintWriter(missingErrors, true));
				requireThat(missing, "missingStatus").isEqualTo(2);
				requireThat(missingErrors.toString(), "missingErrors").contains("Cannot read the session record");
			}
		}
	}

	/**
	 * Runs the session ID command.
	 *
	 * @param source the conversation's folder or a transcript
	 * @return the exit status, a bar and the command's output
	 * @throws IOException if the source cannot be read
	 */
	private static String print(Path source) throws IOException
	{
		StringWriter output = new StringWriter();
		int status = SessionRequestCli.sessionId(new String[]{"--session-id", source.toString()},
			new PrintWriter(output));
		return status + "|" + output.toString().replace("\r\n", "\n");
	}
}
