package com.holdmyspot.cat.common.runner.launcher.test;

import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.runner.RequestedSessionStarter;
import com.holdmyspot.cat.common.runner.launcher.RunnerChildNeeds;
import com.holdmyspot.cat.common.runner.policy.ChildNeeds;
import com.holdmyspot.cat.common.runner.policy.ChildNeedsReport;
import com.holdmyspot.cat.common.runner.policy.HostAccess;
import com.holdmyspot.cat.common.runner.policy.ParentPolicy;
import com.holdmyspot.cat.common.runner.policy.PolicyRefusal;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import org.testng.annotations.Test;
import tools.jackson.databind.json.JsonMapper;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static org.testng.Assert.expectThrows;

/**
 * Tests that a request server learns a child's needs from the runner of the child's harness, and refuses a child
 * whose isolated home would copy a login that the requesting session may not read.
 */
public final class RunnerChildNeedsTest
{
	private final JsonMapper json = JsonMapper.builder().build();

	/**
	 * Creates the test.
	 */
	public RunnerChildNeedsTest()
	{
	}

	/**
	 * Verifies that a child needs its session folder, the request's denied reads, and the writes and hosts that the
	 * runner of the child's harness reports, which the launcher asks it for in the request's directory.
	 *
	 * @throws IOException   if the fixture cannot be created
	 * @throws PolicyRefusal if the child is refused
	 */
	@Test
	public void needsWhatRunnerReports() throws IOException, PolicyRefusal
	{
		// Requirement: R-I11
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path request = cleanup.add(Files.createTempDirectory("cat-request-")).toRealPath();
			Path sessionFolder = request.resolve("session");
			Path cache = request.resolveSibling("cache");
			Path denied = request.resolveSibling("denied");
			List<List<String>> started = new ArrayList<>();
			RequestedSessionStarter starter = (harness, arguments, directory) ->
			{
				started.add(List.of(harness, directory.toString(), String.join(" ", arguments)));
				new ChildNeedsReport(List.of(cache), Set.of("model.example"), List.of(), List.of()).write(json,
					Path.of(arguments.get(1)));
				return new ExitedProcess(0);
			};

			ChildNeeds needs = new RunnerChildNeeds(starter).needs("codex", sessionFolder, List.of(denied),
				ParentPolicy.UNSANDBOXED, List.of(ParentPolicy.UNSANDBOXED));

			requireThat(needs, "needs").isEqualTo(new ChildNeeds(sessionFolder, List.of(cache), List.of(denied),
				Set.of("model.example")));
			requireThat(started, "started").isEqualTo(List.of(List.of("codex", request.toString(),
				ChildNeedsReport.OPTION + " " + request.resolve(ChildNeedsReport.FILE_NAME))));
		}
	}

	/**
	 * Verifies that a child whose runner reads a source file that the requesting session's sandbox denies it reading is
	 * refused, naming the file and the read denial that covers it, so that a launch never uses a credential that its
	 * requester may not read; and that a source file outside every read denial is accepted.
	 *
	 * @throws IOException   if the fixture cannot be created
	 * @throws PolicyRefusal if the readable source file is refused
	 */
	@Test
	public void refusesSourceFileThatRequesterMayNotRead() throws IOException, PolicyRefusal
	{
		// Requirement: R-I14
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-request-")).toRealPath();
			Path request = Files.createDirectory(root.resolve("request"));
			Path secrets = Files.createDirectories(root.resolve("source/secrets"));
			Path denied = Files.writeString(secrets.resolve("key"), "key");
			Path readable = Files.writeString(root.resolve("source/settings.json"), "{}");
			ParentPolicy bound = new ParentPolicy(true, List.of(root), List.of(), List.of(secrets), List.of(),
				HostAccess.listed(Set.of("model.example")), false, List.of());

			PolicyRefusal refusal = expectThrows(PolicyRefusal.class, () -> RunnerChildNeeds.needs("harness-a",
				new ChildNeedsReport(List.of(), Set.of("model.example"), List.of(readable, denied), List.of()),
				request.resolve("session"), List.of(), bound, List.of(bound)));
			requireThat(refusal.reason(), "reason").contains(denied.toString());
			// The denied folder's path begins the file's, so the denial is named only if it remains without the file's
			requireThat(refusal.reason().replace(denied.toString(), ""), "denial").contains(secrets.toString());

			RunnerChildNeeds.needs("harness-a", new ChildNeedsReport(List.of(), Set.of("model.example"),
				List.of(readable), List.of()), request.resolve("session"), List.of(), bound, List.of(bound));
		}
	}

	/**
	 * Verifies that a child whose runner reads a file of a named source home, which the requesting session's commands
	 * may change, is refused with the file's name, although the file does not exist: the commands may write the home at
	 * one reading of the policy, and not at the reading that bounds the child. A reading that lets the commands write
	 * no part of the home accepts the child.
	 *
	 * @throws IOException   if the fixture cannot be created
	 * @throws PolicyRefusal if the child of the unwritable home is refused
	 */
	@Test
	public void refusesHomeFileThatRequesterMayChange() throws IOException, PolicyRefusal
	{
		// Requirement: R-I14
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-request-")).toRealPath();
			Path home = Files.createDirectory(root.resolve("home"));
			Path settings = home.resolve("settings.json");
			ChildNeedsReport report = new ChildNeedsReport(List.of(), Set.of("model.example"), List.of(),
				List.of(settings));
			Path sessionFolder = root.resolve("request/session");
			ParentPolicy bound = new ParentPolicy(true, List.of(), List.of(), List.of(), List.of(),
				HostAccess.listed(Set.of("model.example")), false, List.of());
			ParentPolicy earlier = new ParentPolicy(true, List.of(home), List.of(), List.of(), List.of(),
				HostAccess.listed(Set.of("model.example")), false, List.of());

			PolicyRefusal refusal = expectThrows(PolicyRefusal.class, () -> RunnerChildNeeds.needs("harness-a",
				report, sessionFolder, List.of(), bound, List.of(earlier, bound)));
			requireThat(refusal.reason(), "reason").contains(settings.toString());

			RunnerChildNeeds.needs("harness-a", report, sessionFolder, List.of(), bound, List.of(bound));
		}
	}

	/**
	 * Verifies that a named source home is checked file by file, not as a whole folder: a requesting session whose
	 * commands may write another folder of the home, but neither a file that the child's runner reads nor a folder
	 * above it, gets its child. The same session is refused a file in the folder that its commands may write.
	 *
	 * @throws IOException   if the fixture cannot be written
	 * @throws PolicyRefusal if the child is refused, which fails the test
	 */
	@Test
	public void acceptsRequesterWritingElsewhereInHome() throws IOException, PolicyRefusal
	{
		// Requirement: R-I14
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-request-")).toRealPath();
			Path home = Files.createDirectory(root.resolve("home"));
			Path project = Files.createDirectory(home.resolve("project"));
			Path settings = home.resolve("harness-settings/settings.json");
			Path inProject = project.resolve("settings.json");
			Path sessionFolder = root.resolve("request/session");
			ParentPolicy parent = new ParentPolicy(true, List.of(project), List.of(), List.of(), List.of(),
				HostAccess.ALL, false, List.of());

			RunnerChildNeeds.needs("harness-a", new ChildNeedsReport(List.of(), Set.of(), List.of(), List.of(settings)),
				sessionFolder, List.of(), parent, List.of(parent));

			PolicyRefusal refusal = expectThrows(PolicyRefusal.class, () -> RunnerChildNeeds.needs("harness-a",
				new ChildNeedsReport(List.of(), Set.of(), List.of(), List.of(inProject)), sessionFolder, List.of(),
				parent, List.of(parent)));
			requireThat(refusal.reason(), "reason").contains(inProject.toString());
		}
	}

	/**
	 * Verifies that a child whose isolated home would copy a login file that the requesting session's sandbox denies
	 * it reading is refused with the file's name, since the session could read the copy in the child's session folder.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void refusesLoginThatRequesterMayNotRead() throws IOException
	{
		// Requirement: R-I11
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-request-")).toRealPath();
			Path request = Files.createDirectory(root.resolve("request"));
			Path home = Files.createDirectory(root.resolve("home"));
			Path login = Files.writeString(home.resolve("auth.json"), "{}");
			RequestedSessionStarter starter = (_, arguments, _) ->
			{
				new ChildNeedsReport(List.of(), Set.of("model.example"), List.of(login), List.of()).write(json,
					Path.of(arguments.get(1)));
				return new ExitedProcess(0);
			};
			ParentPolicy bound = new ParentPolicy(true, List.of(root), List.of(), List.of(home), List.of(),
				HostAccess.listed(Set.of("model.example")), false, List.of());
			try
			{
				new RunnerChildNeeds(starter).needs("codex",
					request.resolve("session"), List.of(), bound, List.of(bound));
				throw new AssertionError("The child was not refused");
			}
			catch (PolicyRefusal e)
			{
				requireThat(e.reason(), "reason").contains(login.toString());
			}
		}
	}

	/**
	 * Verifies that a runner that cannot report its harness's needs fails the request with the runner's own error.
	 *
	 * @throws IOException   if the fixture cannot be created
	 * @throws PolicyRefusal if the child is refused
	 */
	@Test
	public void failsWithRunnerError() throws IOException, PolicyRefusal
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path request = cleanup.add(Files.createTempDirectory("cat-request-")).toRealPath();
			RequestedSessionStarter starter = (_, _, directory) ->
			{
				Files.writeString(directory.resolve(RequestedSessionStarter.ERROR_FILE),
					"Codex has no CAT plugin of this release\n");
				return new ExitedProcess(1);
			};
			try
			{
				new RunnerChildNeeds(starter).needs("codex", request.resolve("session"),
					List.of(), ParentPolicy.UNSANDBOXED, List.of(ParentPolicy.UNSANDBOXED));
				throw new AssertionError("The needs were read");
			}
			catch (IOException e)
			{
				requireThat(e.getMessage(), "message").contains("Codex has no CAT plugin of this release");
			}
		}
	}

	/**
	 * A runner process that has already exited.
	 */
	private static final class ExitedProcess extends Process
	{
		private final int status;

		/**
		 * Creates a process.
		 *
		 * @param status the exit status
		 */
		ExitedProcess(int status)
		{
			this.status = status;
		}

		@Override
		public OutputStream getOutputStream()
		{
			return new ByteArrayOutputStream();
		}

		@Override
		public InputStream getInputStream()
		{
			return new ByteArrayInputStream(new byte[0]);
		}

		@Override
		public InputStream getErrorStream()
		{
			return new ByteArrayInputStream(new byte[0]);
		}

		@Override
		public int waitFor()
		{
			return status;
		}

		@Override
		public boolean waitFor(long timeout, TimeUnit unit)
		{
			return true;
		}

		@Override
		public int exitValue()
		{
			return status;
		}

		@Override
		public boolean isAlive()
		{
			return false;
		}

		@Override
		public void destroy()
		{
		}
	}
}
