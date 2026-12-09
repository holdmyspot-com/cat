package com.holdmyspot.cat.common.runner.fakes.test;

import com.holdmyspot.cat.common.FileLocks;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.Yielding;
import com.holdmyspot.cat.common.runner.Conversation;
import com.holdmyspot.cat.common.runner.HarnessProcess;
import com.holdmyspot.cat.common.runner.HarnessRunnerBridge;
import com.holdmyspot.cat.common.runner.HarnessRunnerOptions;
import com.holdmyspot.cat.common.runner.HarnessTemporaryRoot;
import com.holdmyspot.cat.common.runner.LiveNestedSession;
import com.holdmyspot.cat.common.runner.NestedSession;
import com.holdmyspot.cat.common.runner.NestedSessionManager;
import com.holdmyspot.cat.common.runner.SessionRequestCli;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringReader;
import java.io.StringWriter;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Clock;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.locks.LockSupport;
import tools.jackson.databind.json.JsonMapper;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

/**
 * A conversation that a runner serves in the test's process over a harness process that the test supplies, as a runner
 * that a request server starts does, and that the test drives as an asking session does: it appends messages to the
 * conversation's {@code to-child.jsonl} and runs {@code request-session --session-id} on its folder.
 */
public final class ServedConversation implements AutoCloseable
{
	private static final long WAIT_SECONDS = 20;
	private final Path folder;
	private final CompletableFuture<NestedSession> serving;
	private boolean ended;

	/**
	 * Starts serving a conversation and returns once its launcher has written its first record.
	 *
	 * @param cleanup removes the nested session and the conversation's folder
	 * @param process the harness process that the session runs
	 * @return the served conversation
	 * @throws IOException if the conversation cannot be prepared
	 */
	public static ServedConversation start(TemporaryDirectories cleanup, HarnessProcess process)
		throws IOException
	{
		Path root = cleanup.add(Files.createTempDirectory("cat-results-"));
		NestedSessionManager manager = new NestedSessionManager(new FileLocks(), root, Clock.systemUTC(),
			Yielding.fileReplacer());
		NestedSession nestedSession = manager.create("harness");
		Files.createDirectories(nestedSession.directory().resolve("project"));
		Path folder = Files.createDirectory(cleanup.add(Files.createTempDirectory("cat-asking-")).
			resolve("conversation"));
		HarnessRunnerOptions options = HarnessRunnerOptions.parse(new String[]{"--artifact",
			root.resolve("artifact").toString(), "--results", root.toString(), "--model", "model-a",
			"--effort", "effort-a", "--conversation", folder.toString()}, "harness", HarnessTemporaryRoot.of(root));
		CompletableFuture<NestedSession> serving = CompletableFuture.supplyAsync(() ->
		{
			try (StringReader standardInput = new StringReader(""))
			{
				return HarnessRunnerBridge.serve(() -> new LiveNestedSession(nestedSession, process,
					new TestHarnessRunnerScope()), manager, options, JsonMapper.builder().build(),
					Yielding.fileReplacer(), standardInput, new StringWriter());
			}
			catch (IOException e)
			{
				throw new UncheckedIOException(e);
			}
		});
		ServedConversation result = new ServedConversation(folder, serving);
		Path fromChild = folder.resolve(Conversation.FROM_CHILD_FILE);
		long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(WAIT_SECONDS);
		while (!Files.exists(fromChild) || Files.size(fromChild) == 0)
		{
			if (serving.isDone() || System.nanoTime() > deadline)
				throw new AssertionError("The conversation wrote no record: " + serving);
			pause();
		}
		return result;
	}

	/**
	 * Creates a served conversation.
	 *
	 * @param folder  the conversation's folder
	 * @param serving the runner's result
	 */
	private ServedConversation(Path folder, CompletableFuture<NestedSession> serving)
	{
		this.folder = folder;
		this.serving = serving;
	}

	/**
	 * Appends one message of the asking session.
	 *
	 * @param message the message, as one JSON object
	 * @throws IOException if the message cannot be written
	 */
	public void send(String message) throws IOException
	{
		Files.writeString(folder.resolve(Conversation.TO_CHILD_FILE), message + "\n", StandardOpenOption.CREATE,
			StandardOpenOption.APPEND);
	}

	/**
	 * Runs {@code request-session --session-id} on the conversation's folder.
	 *
	 * @return the exit status, a bar and the command's output
	 * @throws IOException if the conversation cannot be read
	 */
	public String sessionId() throws IOException
	{
		StringWriter output = new StringWriter();
		int status = SessionRequestCli.sessionId(new String[]{"--session-id", folder.toString()},
			new PrintWriter(output));
		return status + "|" + output.toString().replace("\r\n", "\n");
	}

	/**
	 * Runs {@code request-session --session-id} again until the answer differs from one that the session gives while
	 * its harness has not reported the ID, or the wait runs out.
	 *
	 * @param unwanted the answer that the caller expects to leave
	 * @return the first other answer
	 * @throws IOException if the conversation cannot be read
	 */
	public String awaitSessionIdOtherThan(String unwanted) throws IOException
	{
		long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(WAIT_SECONDS);
		String answer = sessionId();
		while (answer.equals(unwanted) && System.nanoTime() < deadline)
		{
			pause();
			answer = sessionId();
		}
		return answer;
	}

	/**
	 * Pauses briefly between two checks of the conversation.
	 */
	private static void pause()
	{
		LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(5));
	}

	/**
	 * Ends the conversation as the asking session does and waits for the runner to finish.
	 *
	 * @throws IOException if the end message cannot be written or the runner fails
	 */
	@Override
	public void close() throws IOException
	{
		if (!ended)
		{
			ended = true;
			send("{\"end\": true}");
		}
		try
		{
			requireThat(serving.get(WAIT_SECONDS, TimeUnit.SECONDS), "nestedSession").isNotNull();
		}
		catch (InterruptedException e)
		{
			Thread.currentThread().interrupt();
			throw new IOException("Interrupted while the conversation ended", e);
		}
		catch (ExecutionException | TimeoutException e)
		{
			throw new IOException("The conversation did not end", e);
		}
	}
}
