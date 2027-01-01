package com.holdmyspot.cat.common.runner.test;

import static com.holdmyspot.cat.common.test.SessionHarnesses.HARNESS_A;
import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static org.testng.Assert.expectThrows;

import com.holdmyspot.cat.common.AbstractToolScope;
import com.holdmyspot.cat.common.FileLocks;
import com.holdmyspot.cat.common.InstalledCopies;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.test.SessionRecords;
import com.holdmyspot.cat.common.fakes.test.GitProjects;
import com.holdmyspot.cat.common.fakes.test.ManualClock;
import com.holdmyspot.cat.common.fakes.test.TestJvmScope;
import com.holdmyspot.cat.common.runner.HarnessRunnerOptions;
import com.holdmyspot.cat.common.runner.RequestServer;
import com.holdmyspot.cat.common.runner.SessionRequestCli;
import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintWriter;
import java.io.StringReader;
import java.io.StringWriter;
import java.io.UncheckedIOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.file.AccessDeniedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.stream.Stream;
import org.testng.annotations.Test;

/**
 * Tests the requests that {@link SessionRequestCli} writes outside a nested session, for the session's {@link
 * RequestServer}.
 */
public final class SessionRequestCliServedTest
{
	/**
	 * The ID of the session that runs the command.
	 */
	private static final String SESSION_ID = "3b9d7c2e-5f1a-4e8b-a0c6-d4e2f1a3b5c7";

	/**
	 * Creates the test.
	 */
	public SessionRequestCliServedTest()
	{
	}

	/**
	 * Verifies that a request prints to its diagnostics, not to its result, the link that it removed from the session's
	 * directory.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void namesRemovedLinkInErrors() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = project(jvm, cleanup);
			Path plugin = Files.createDirectory(project.resolveSibling("plugin"));
			Path prompt = Files.writeString(project.resolveSibling("prompt"), "prompt bytes");
			Path outside = Files.createDirectory(project.resolveSibling("outside"));
			Path directory = Files.createDirectories(sessionDirectory(project));
			Path link = Files.createSymbolicLink(directory.resolve("temp"), outside);
			StringWriter output = new StringWriter();
			StringWriter errors = new StringWriter();

			SessionRequestCli.executeServed(submission(project, prompt), plugin, () -> List.of(plugin),
				scopes(project), new ManualClock(Instant.EPOCH), () ->
				{
					throw new AssertionError("Nothing waits");
				}, new PrintWriter(output, true), new PrintWriter(errors, true));

			requireThat(output.toString(), "output").isEmpty();
			requireThat(errors.toString(), "errors").contains("CAT removed a link at " + link);
		}
	}

	/**
	 * Verifies that outside a nested session a request that no request server serves is refused with status 2, naming the
	 * command that starts the server, before the command writes a request or creates the requests directory.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void refusesWithoutServer() throws IOException
	{
		// Requirement: R-I255
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = project(jvm, cleanup);
			Path plugin = Files.createDirectory(project.resolveSibling("plugin"));
			Path prompt = Files.writeString(project.resolveSibling("prompt"), "prompt bytes");
			StringWriter output = new StringWriter();
			StringWriter errors = new StringWriter();

			int status = SessionRequestCli.executeServed(submission(project, prompt), plugin, () -> List.of(plugin),
				scopes(project), new ManualClock(Instant.EPOCH), () ->
				{
					throw new AssertionError("Nothing waits");
				}, new PrintWriter(output, true), new PrintWriter(errors, true));

			requireThat(status, "status").isEqualTo(HarnessRunnerOptions.REFUSED_LAUNCH_STATUS);
			requireThat(errors.toString(), "errors").contains("No request server serves this session").
				contains(plugin.resolve("bin/request-server").toString());
			requireThat(output.toString(), "output").isEmpty();
			requireThat(Files.exists(sessionDirectory(project).resolve(RequestServer.REQUESTS)), "requestsExist").
				isFalse();
		}
	}

	/**
	 * Verifies that outside a nested session a request goes to the requests directory of the request server that serves
	 * the session, and that a request that outlasts its wait names the absolute path of the plugin's {@code
	 * request-session} to wait for it again, since outside a nested session no variable names that command.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void submitsToServer() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = project(jvm, cleanup);
			Path plugin = Files.createDirectory(project.resolveSibling("plugin"));
			Path prompt = Files.writeString(project.resolveSibling("prompt"), "prompt bytes");
			Path session = Files.createDirectories(sessionDirectory(project));
			Path requests = Files.createDirectory(session.resolve(RequestServer.REQUESTS));
			Files.createDirectory(session.resolve("responses"));
			ManualClock time = new ManualClock(Instant.EPOCH);
			StringWriter output = new StringWriter();
			int status;
			try (FileChannel channel = FileChannel.open(session.resolve(RequestServer.LOCK_FILE),
				StandardOpenOption.CREATE, StandardOpenOption.WRITE);
				FileLock _ = channel.lock())
			{
				status = SessionRequestCli.executeServed(submission(project, prompt), plugin, () -> List.of(plugin),
					scopes(project), time, () -> time.advance(Duration.ofSeconds(300)),
					new PrintWriter(output, true), new PrintWriter(new StringWriter(), true));
			}

			requireThat(status, "status").isEqualTo(3);
			String id;
			try (Stream<Path> files = Files.list(requests))
			{
				id = files.findFirst().orElseThrow().getFileName().toString().replace(".tar", "");
			}
			requireThat(output.toString(), "output").contains("\"" + plugin.resolve("bin/request-session") +
				"\" --await " + id);
		}
	}

	/**
	 * Verifies that a request whose session's request server ends before it publishes the response fails at its next
	 * check, says to start the server again and launch again, and removes the request, which a later server would
	 * otherwise run although the command has failed.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void requestFailsWhenServerEnds() throws IOException
	{
		// Requirement: R-I255
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = project(jvm, cleanup);
			Path plugin = Files.createDirectory(project.resolveSibling("plugin"));
			Path prompt = Files.writeString(project.resolveSibling("prompt"), "prompt bytes");

			IOException failure = endServerWhileWaiting(project, plugin, submission(project, prompt));

			requireThat(failure.getMessage(), "message").
				contains("The request server ended while this request was waiting").contains("launch again");
			try (Stream<Path> files = Files.list(sessionDirectory(project).resolve(RequestServer.REQUESTS)))
			{
				requireThat(files.map(file -> file.getFileName().toString()).toList(), "requests").isEmpty();
			}
		}
	}

	/**
	 * Verifies that a conversation whose session's request server ends fails as a request does, and writes its ended
	 * line, so that the session that reads its replies learns that no further turn ends.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void conversationFailsWhenServerEnds() throws IOException
	{
		// Requirement: R-I255
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = project(jvm, cleanup);
			Path plugin = Files.createDirectory(project.resolveSibling("plugin"));
			Path conversation = project.resolveSibling("conversation");

			IOException failure = endServerWhileWaiting(project, plugin, new String[]{"--harness", "harness-a",
				"--project", project.toString(), "--conversation", conversation.toString(), "--model", "model-a",
				"--effort", "effort-a"});

			requireThat(failure.getMessage(), "message").
				contains("The request server ended while this request was waiting");
			requireThat(Files.readAllLines(conversation.resolve("from-child.jsonl")), "records").
				contains("{\"ended\":\"failed\"}");
		}
	}

	/**
	 * Verifies that a response that the request server publishes just before it ends is accepted. The server publishes it
	 * and ends when the command, having waited once, next checks that a server serves the session, so a command that
	 * looked for the response before that check would report the server as ended without having seen the response.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void acceptsResponseOfEndedServer() throws IOException
	{
		// Requirement: R-I255
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = project(jvm, cleanup);
			Path plugin = Files.createDirectory(project.resolveSibling("plugin"));
			Path prompt = Files.writeString(project.resolveSibling("prompt"), "prompt bytes");
			Path session = Files.createDirectories(sessionDirectory(project));
			Path requests = Files.createDirectory(session.resolve(RequestServer.REQUESTS));
			Path responses = Files.createDirectory(session.resolve("responses"));
			AtomicBoolean waited = new AtomicBoolean();
			int status;
			try (FileChannel channel = FileChannel.open(session.resolve(RequestServer.LOCK_FILE),
				StandardOpenOption.CREATE, StandardOpenOption.WRITE);
				FileLock server = channel.lock())
			{
				RequestServer.SessionScope scopes = scopes(project, () ->
				{
					if (!waited.compareAndSet(true, false))
						return;
					try (Stream<Path> files = Files.list(requests))
					{
						String id = files.findFirst().orElseThrow().getFileName().toString().replace(".tar", "");
						Path response = Files.createDirectory(responses.resolve(id));
						Files.writeString(response.resolve("response.json"), "{\"status\":\"completed\"}");
						server.release();
					}
					catch (IOException e)
					{
						throw new UncheckedIOException(e);
					}
				});
				status = SessionRequestCli.executeServed(submission(project, prompt), plugin, () -> List.of(plugin),
					scopes, new ManualClock(Instant.EPOCH), () -> waited.set(true),
					new PrintWriter(new StringWriter(), true), new PrintWriter(new StringWriter(), true));
			}

			requireThat(status, "status").isEqualTo(0);
		}
	}

	/**
	 * Verifies that {@code --await} returns a response that the request server published before it ended, although no
	 * request server serves the session.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void awaitReadsResponseWithoutServer() throws IOException
	{
		// Requirement: R-I255
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = project(jvm, cleanup);
			Path plugin = Files.createDirectory(project.resolveSibling("plugin"));
			String id = UUID.randomUUID().toString();
			Path response = Files.createDirectories(sessionDirectory(project).resolve("responses").resolve(id)).
				resolve("response.json");
			Files.writeString(response, "{\"status\":\"completed\"}");
			StringWriter output = new StringWriter();

			int status = SessionRequestCli.executeServed(new String[]{"--await", id}, plugin, () -> List.of(plugin),
				scopes(project), new ManualClock(Instant.EPOCH), () ->
				{
					throw new AssertionError("Nothing waits");
				}, new PrintWriter(output, true), new PrintWriter(new StringWriter(), true));

			requireThat(status, "status").isEqualTo(0);
			requireThat(output.toString().strip(), "output").isEqualTo(response.toString());
		}
	}

	/**
	 * Verifies that {@code --await} of a request that has no response, when no request server serves the session, fails
	 * with status 1, saying that the server ended and to launch again.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void awaitFailsWithoutServerOrResponse() throws IOException
	{
		// Requirement: R-I255
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = project(jvm, cleanup);
			Path plugin = Files.createDirectory(project.resolveSibling("plugin"));
			String id = UUID.randomUUID().toString();
			StringWriter errors = new StringWriter();
			PrintWriter errorWriter = new PrintWriter(errors, true);

			int status = HarnessRunnerOptions.reportingFailures(() -> SessionRequestCli.executeServed(
				new String[]{"--wait", "60", "--await", id}, plugin, () -> List.of(plugin), scopes(project),
				new ManualClock(Instant.EPOCH), () ->
				{
					throw new AssertionError("Nothing waits");
				}, new PrintWriter(new StringWriter(), true), errorWriter), errorWriter);

			requireThat(status, "status").isEqualTo(HarnessRunnerOptions.FAILED_LAUNCH_STATUS);
			requireThat(errors.toString(), "errors").
				contains("The request server ended while this request was waiting").contains("launch again");
		}
	}

	/**
	 * Verifies that a copy of CAT that is not the installed plugin, which finds no request server, is told to start the
	 * installed plugin's request server, because only the installed plugin's has the sandbox exception.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void namesInstalledServerFromCopy() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = project(jvm, cleanup);
			Path plugin = Files.createDirectory(project.resolveSibling("plugin"));
			Path installed = Files.createDirectory(project.resolveSibling("installed"));
			Path prompt = Files.writeString(project.resolveSibling("prompt"), "prompt bytes");

			String errors = refusal(project, plugin, List.of(installed), prompt);

			requireThat(errors, "errors").contains(installed.resolve("bin/request-server").toString()).
				doesNotContain(plugin.resolve("bin/request-server").toString());
		}
	}

	/**
	 * Verifies that a copy of CAT that is not the installed plugin, when no CAT plugin is installed, is told to install
	 * CAT rather than to start its own request server.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void namesInstallCatFromCopy() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = project(jvm, cleanup);
			Path plugin = Files.createDirectory(project.resolveSibling("plugin"));
			Path prompt = Files.writeString(project.resolveSibling("prompt"), "prompt bytes");

			String errors = refusal(project, plugin, List.of(), prompt);

			requireThat(errors, "errors").contains("Install CAT").
				doesNotContain(plugin.resolve("bin/request-server").toString());
		}
	}

	/**
	 * Verifies that when no request server serves a session and the configuration that names the installed plugin cannot
	 * be read, a request outside a nested session and a launch are refused with status 2 and a message that names the
	 * file and says that it is not readable, rather than failing with an exception.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void refusesWhenInstalledPluginCannotBeFound() throws IOException
	{
		// Requirement: R-I15
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = project(jvm, cleanup);
			Path plugin = Files.createDirectory(project.resolveSibling("plugin"));
			Path prompt = Files.writeString(project.resolveSibling("prompt"), "prompt bytes");
			Path configuration = project.resolveSibling("config.toml");
			InstalledCopies unreadable = () ->
			{
				throw new AccessDeniedException(configuration.toString());
			};

			StringWriter requestErrors = new StringWriter();
			int requestStatus = SessionRequestCli.executeServed(submission(project, prompt), plugin, unreadable,
				scopes(project), new ManualClock(Instant.EPOCH), () ->
				{
					throw new AssertionError("Nothing waits");
				}, new PrintWriter(new StringWriter(), true), new PrintWriter(requestErrors, true));
			StringWriter launchErrors = new StringWriter();
			int launchStatus = RequestServer.forward("harness-a", submission(project, prompt), plugin, unreadable,
				scopes(project), new StringReader(""), () ->
				{
					throw new AssertionError("Nothing waits");
				}, OutputStream.nullOutputStream(), new PrintWriter(launchErrors, true));

			requireThat(requestStatus, "requestStatus").isEqualTo(HarnessRunnerOptions.REFUSED_LAUNCH_STATUS);
			requireThat(launchStatus, "launchStatus").isEqualTo(HarnessRunnerOptions.REFUSED_LAUNCH_STATUS);
			for (String errors : List.of(requestErrors.toString(), launchErrors.toString()))
			{
				requireThat(errors, "errors").contains(configuration.toString()).contains("permission denied").
					doesNotContain("\tat ");
			}
		}
	}

	/**
	 * Returns what a command in a plugin folder prints when no request server serves its session.
	 *
	 * @param project   the session's project
	 * @param plugin    the folder of the plugin that holds the command
	 * @param installed the folders of the installed plugin
	 * @param prompt    the session's prompt
	 * @return the command's error output
	 * @throws IOException if fixture I/O fails
	 */
	private static String refusal(Path project, Path plugin, List<Path> installed, Path prompt) throws IOException
	{
		StringWriter errors = new StringWriter();
		int status = SessionRequestCli.executeServed(submission(project, prompt), plugin, () -> installed,
			scopes(project), new ManualClock(Instant.EPOCH), () ->
			{
				throw new AssertionError("Nothing waits");
			}, new PrintWriter(new StringWriter(), true), new PrintWriter(errors, true));
		requireThat(status, "status").isEqualTo(HarnessRunnerOptions.REFUSED_LAUNCH_STATUS);
		return errors.toString();
	}

	/**
	 * Runs a request while a request server serves the session, and ends the server the first time that the command
	 * waits for the response.
	 *
	 * @param project   the session's project
	 * @param plugin    the folder of the plugin that holds the command
	 * @param arguments the command's options
	 * @return the command's failure
	 * @throws IOException if fixture I/O fails
	 */
	private static IOException endServerWhileWaiting(Path project, Path plugin, String[] arguments) throws IOException
	{
		Path session = Files.createDirectories(sessionDirectory(project));
		Files.createDirectory(session.resolve(RequestServer.REQUESTS));
		Files.createDirectory(session.resolve("responses"));
		int[] pauses = {0};
		try (FileChannel channel = FileChannel.open(session.resolve(RequestServer.LOCK_FILE),
			StandardOpenOption.CREATE, StandardOpenOption.WRITE);
			FileLock server = channel.lock())
		{
			return expectThrows(IOException.class, () -> SessionRequestCli.executeServed(arguments, plugin,
				() -> List.of(plugin), scopes(project), new ManualClock(Instant.EPOCH), () ->
				{
					pauses[0] += 1;
					if (pauses[0] > 1)
						throw new AssertionError("The command kept waiting for the server that ended");
					server.release();
				}, new PrintWriter(new StringWriter(), true), new PrintWriter(new StringWriter(), true)));
		}
	}

	/**
	 * Returns the options of a request for a session.
	 *
	 * @param project the session's project
	 * @param prompt  the session's prompt
	 * @return the options
	 */
	private static String[] submission(Path project, Path prompt)
	{
		return new String[]{"--harness", "harness-a", "--project", project.toString(), "--prompt", prompt.toString(),
			"--model", "model-a", "--effort", "effort-a"};
	}

	/**
	 * Creates the project of the session that runs the command.
	 *
	 * @param jvm     the test's JVM scope
	 * @param cleanup removes the project
	 * @return the project
	 * @throws IOException if the project cannot be created
	 */
	private static Path project(TestJvmScope jvm, TemporaryDirectories cleanup) throws IOException
	{
		// The command refuses a link anywhere in an input's path, and macOS reaches its temporary directory through
		// /var, a link to /private/var.
		Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "served-request-")).toRealPath();
		Files.createDirectories(root.resolve("home"));
		Path project = Files.createDirectories(root.resolve("project/.cat")).getParent();
		Files.writeString(project.resolve("marker"), "project bytes");
		return project;
	}

	/**
	 * Returns the CAT session directory of the session that runs the command.
	 *
	 * @param project the session's project
	 * @return the directory
	 */
	private static Path sessionDirectory(Path project)
	{
		return project.resolve(".cat/sessions").resolve(SESSION_ID);
	}

	/**
	 * Returns how the command opens the tool scope of the session that runs it.
	 *
	 * @param project the session's project
	 * @return the scopes
	 */
	private static RequestServer.SessionScope scopes(Path project)
	{
		return scopes(project, () ->
		{
		});
	}

	/**
	 * Returns how the command opens the tool scope of the session that runs it.
	 *
	 * @param project       the session's project
	 * @param atServerCheck runs each time the command checks that a request server serves the session, before the check
	 * @return the scopes
	 */
	private static RequestServer.SessionScope scopes(Path project, Runnable atServerCheck)
	{
		Path home = project.resolveSibling("home");
		Map<String, String> environment = Map.of(HARNESS_A.sessionVariable(), SESSION_ID, "HOME", home.toString(),
			"USERPROFILE", home.toString());
		return linkNotices ->
		{
			SessionRecords.write(HARNESS_A, home.resolve(".harness-a"), SESSION_ID, project);
			return new ObservedToolScope(environment, atServerCheck, linkNotices);
		};
	}

	/**
	 * The tool scope of the session, which runs an action each time the command asks for the coordinator of the session's
	 * file locks, which it does to check that a request server holds the server's lock.
	 */
	private static final class ObservedToolScope extends AbstractToolScope
	{
		private final Runnable atServerCheck;

		/**
		 * Creates an open tool scope.
		 *
		 * @param environment   the command's environment
		 * @param atServerCheck the action
		 * @param linkNotices   receives what opening the session directory says about the links that it removed there
		 */
		private ObservedToolScope(Map<String, String> environment, Runnable atServerCheck, Consumer<String> linkNotices)
		{
			super(new TestJvmScope(), environment, List.of(HARNESS_A), GitProjects.IGNORING, linkNotices);
			this.atServerCheck = atServerCheck;
		}

		@Override
		public FileLocks fileLocks()
		{
			atServerCheck.run();
			return super.fileLocks();
		}
	}
}
