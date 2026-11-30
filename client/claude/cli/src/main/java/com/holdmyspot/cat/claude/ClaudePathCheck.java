package com.holdmyspot.cat.claude;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.claude.installer.ClaudeWriteGrants;
import com.holdmyspot.cat.claude.policy.ClaudePolicyReader;
import com.holdmyspot.cat.claude.policy.ClaudeSession;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.SandboxWrites;
import com.holdmyspot.cat.common.WritabilityProbe;
import com.holdmyspot.cat.common.WritablePathEntries;
import com.holdmyspot.cat.common.WritablePathEntries.Finding;
import com.holdmyspot.cat.common.WritablePathEntries.Writable;
import com.holdmyspot.cat.common.runner.policy.HarnessProcesses;
import com.holdmyspot.cat.common.runner.policy.PolicyRefusal;
import com.holdmyspot.cat.common.runner.policy.ProcessDescription;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Checks the folders on {@code PATH} against the sandbox of a Claude Code session: for the session-start hook, and for
 * the report that the session's request server gives the {@code sandbox-status} skill.
 * <p>
 * The check overestimates: it reads every setting that may apply to the session, reports a grant that it cannot
 * interpret for certain as possibly writable, and tells the user what it could not read.
 */
public final class ClaudePathCheck
{
	/**
	 * Starts the write test of a Claude Code session, which runs {@code claude} in the session's sandbox.
	 */
	@FunctionalInterface
	public interface Tester
	{
		/**
		 * Returns the write test of the session.
		 *
		 * @param claude           the {@code claude} program that the session's process runs
		 * @param launch           the options of the session's command line that decide which settings apply
		 * @param projectDirectory the session's project folder
		 * @return the test
		 */
		WritabilityProbe probe(Path claude, ClaudeWriteGrants.Launch launch, Path projectDirectory);
	}

	/**
	 * The start of every line that tells the user what the check could not read.
	 */
	private static final String UNREAD = "CAT could not read the sandbox of this session exactly, so it checked every " +
		"setting that may apply: ";

	/**
	 * Prevents instantiation.
	 */
	private ClaudePathCheck()
	{
	}

	/**
	 * Returns the report of what the session's sandbox lets its commands do with each folder on {@code PATH}: it reads
	 * the session's settings and command line as the session-start check does, and settles each folder that the
	 * reading leaves uncertain with a write test in the session's sandbox. It runs no test when no folder is uncertain,
	 * and none on native Windows, where Claude Code has no sandbox. A folder whose test cannot start, because CAT
	 * cannot read the session's command line or program, stays "may be writable" and names the cause.
	 *
	 * @param environment the environment of the session's commands, whose {@code PATH} holds the folders
	 * @param session     the session
	 * @param processes   describes the session's Claude Code process
	 * @param platform    the platform that runs the session
	 * @param tester      starts the write test
	 * @return the report
	 * @throws NullPointerException if any argument is null
	 */
	public static String report(Map<String, String> environment, ClaudeSession session, HarnessProcesses processes,
		Platform platform, Tester tester)
	{
		requireThat(environment, "environment").isNotNull();
		requireThat(session, "session").isNotNull();
		requireThat(processes, "processes").isNotNull();
		requireThat(platform, "platform").isNotNull();
		requireThat(tester, "tester").isNotNull();
		if (platform.isWindows())
		{
			return "CAT: Claude Code has no sandbox on native Windows, so the commands of this " +
				ClaudePolicyReader.HARNESS_NAME + " session may write any folder that the user can, and CAT checks no " +
				"folder on PATH.\n" + WritablePathEntries.COVERAGE;
		}
		List<String> problems = new ArrayList<>();
		List<Finding> findings = List.of();
		try
		{
			Optional<ClaudeWriteGrants.Launch> launch = Optional.empty();
			String untested = "";
			try
			{
				launch = Optional.of(new ClaudePolicyReader(processes, platform).readLaunch(session));
			}
			catch (PolicyRefusal e)
			{
				String cause = e.messageFor(ClaudePolicyReader.HARNESS_NAME);
				problems.add(UNREAD + cause);
				untested = "CAT could not read the session's command line, so it cannot start claude the way the " +
					"session was started: " + cause;
			}
			Optional<Path> claude = processes.find(session.processId()).flatMap(ProcessDescription::command).
				flatMap(ClaudePathCheck::path);
			if (untested.isEmpty() && claude.isEmpty())
			{
				untested = "the operating system does not report the program of the session's Claude Code process " +
					session.processId();
			}
			String userName = System.getProperty("user.name", "");
			SandboxWrites writes = ClaudeWriteGrants.read(new ClaudeWriteGrants.Session(session.userHome(),
				session.configurationDirectory(), List.of(session.projectDirectory()), true,
				session.temporaryDirectory(), ClaudeWriteGrants.managedDirectories(platform),
				ClaudeWriteGrants.managedPropertyLists(platform, userName), launch, platform));
			problems.addAll(writes.problems());
			WritabilityProbe probe;
			if (untested.isEmpty())
			{
				Path program = claude.orElseThrow();
				ClaudeWriteGrants.Launch options = launch.orElseThrow();
				// The test starts only when a folder is uncertain
				probe = folders -> tester.probe(program, options, session.projectDirectory()).test(folders);
			}
			else
				probe = untestable(untested);
			findings = WritablePathEntries.check(WritablePathEntries.searchPath(environment),
				session.projectDirectory(), writes, probe);
		}
		catch (IOException | IllegalArgumentException e)
		{
			problems.add(UNREAD + e.getMessage());
		}
		return WritablePathEntries.report(ClaudePolicyReader.HARNESS_NAME, findings, problems);
	}

	/**
	 * Returns a write test that cannot run.
	 *
	 * @param cause why it cannot run
	 * @return a test that answers every folder with {@code cause}
	 */
	private static WritabilityProbe untestable(String cause)
	{
		return folders ->
		{
			Map<Path, WritabilityProbe.Result> answers = new LinkedHashMap<>();
			for (Path folder : folders)
				answers.put(folder, new WritabilityProbe.Result.CouldNotRun(cause));
			return answers;
		};
	}

	/**
	 * Returns the absolute path that a process's program names.
	 *
	 * @param program the program, as the operating system reports it
	 * @return the path, or empty if it is not an absolute path
	 */
	private static Optional<Path> path(String program)
	{
		try
		{
			Path path = Path.of(program);
			if (path.isAbsolute())
				return Optional.of(path);
		}
		catch (InvalidPathException _)
		{
			// The program is then unknown
		}
		return Optional.empty();
	}

	/**
	 * Returns the notice that names the folders on {@code PATH} that the session's sandbox lets, or may let, its
	 * commands write, and the sandbox settings that the check could not read. Each such failure also goes to
	 * {@code error}.
	 *
	 * @param environment the hook's environment variables
	 * @param projectDir  the session's project folder
	 * @param processes   describes the session's Claude Code process
	 * @param error       the hook's diagnostic output
	 * @return the notice, or empty if no folder on {@code PATH} is writable or possibly writable, nothing could not be
	 *   read, and the session has no sandbox
	 * @throws NullPointerException if any argument is null
	 */
	static Optional<String> notice(Map<String, String> environment, Path projectDir, HarnessProcesses processes,
		PrintStream error)
	{
		requireThat(environment, "environment").isNotNull();
		requireThat(projectDir, "projectDir").isNotNull();
		requireThat(processes, "processes").isNotNull();
		requireThat(error, "error").isNotNull();
		List<String> problems = new ArrayList<>();
		List<Writable> writable = List.of();
		try
		{
			Platform platform = Platform.current();
			Path userHome = platform.homeDirectory(environment);
			Path configuration = userHome.resolve(".claude");
			try
			{
				configuration = ClaudeSession.configurationDirectory(environment, userHome);
			}
			catch (PolicyRefusal e)
			{
				problems.add(UNREAD + e.messageFor(ClaudePolicyReader.HARNESS_NAME));
			}
			Optional<ClaudeWriteGrants.Launch> launch = Optional.empty();
			try
			{
				ClaudeSession session = ClaudeSession.fromHookEnvironment(environment, userHome,
					System.getProperty("user.name", ""));
				launch = Optional.of(new ClaudePolicyReader(processes, Platform.current()).readLaunch(session));
			}
			catch (PolicyRefusal e)
			{
				problems.add(UNREAD + e.messageFor(ClaudePolicyReader.HARNESS_NAME));
			}
			Optional<Path> temporary = Optional.empty();
			String named = environment.get(ClaudeWriteGrants.TEMPORARY_DIRECTORY_VARIABLE);
			if (named != null && !named.isBlank())
			{
				try
				{
					Path path = Path.of(named);
					if (path.isAbsolute())
						temporary = Optional.of(path);
				}
				catch (InvalidPathException _)
				{
					// The release does not use a value that is not a path
				}
			}
			SandboxWrites writes = ClaudeWriteGrants.read(new ClaudeWriteGrants.Session(userHome, configuration,
				List.of(projectDir), true, temporary, ClaudeWriteGrants.managedDirectories(platform),
				ClaudeWriteGrants.managedPropertyLists(platform, System.getProperty("user.name", "")), launch,
				platform));
			problems.addAll(writes.problems());
			writable = WritablePathEntries.find(WritablePathEntries.searchPath(environment), projectDir, writes);
		}
		catch (IOException | IllegalArgumentException e)
		{
			problems.add(UNREAD + e.getMessage());
		}
		for (String problem : problems)
			error.println("CAT SessionStart: could not check the folders on PATH against the sandbox: " + problem);
		if (writable.isEmpty() && problems.isEmpty())
			return Optional.empty();
		return Optional.of(WritablePathEntries.notice(ClaudePolicyReader.HARNESS_NAME, writable, problems));
	}
}
