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
import com.holdmyspot.cat.common.runner.policy.HarnessProcesses;
import com.holdmyspot.cat.common.runner.policy.PolicyRefusal;
import com.holdmyspot.cat.common.runner.policy.ProcessDescription;
import java.io.IOException;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Checks the folders on {@code PATH} against the sandbox of a Claude Code session, for the report that the session's
 * request server gives the {@code sandbox-status} skill.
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
	 * the session's settings and command line, and settles each folder that the reading leaves uncertain with a write
	 * test in the session's sandbox. It runs no test when no folder is uncertain, and none on native Windows, where
	 * the session's commands have no sandbox unless its settings may turn on Claude Code's Windows sandbox, which CAT
	 * cannot read yet. A folder whose test cannot start, because CAT cannot read the session's command line or program,
	 * stays "may be writable" and names the cause.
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
			return windowsReport(environment, session, processes, platform);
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
			SandboxWrites writes = ClaudeWriteGrants.read(writeSession(environment, session, launch, platform));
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
	 * Returns the report of a session on native Windows. Its commands have no sandbox unless its settings may turn on
	 * Claude Code's Windows sandbox, whose folders CAT cannot read yet, so the report names no folder.
	 *
	 * @param environment the environment of the session's commands
	 * @param session     the session
	 * @param processes   describes the session's Claude Code process
	 * @param platform    the platform that runs the session
	 * @return the report
	 */
	private static String windowsReport(Map<String, String> environment, ClaudeSession session,
		HarnessProcesses processes, Platform platform)
	{
		Optional<ClaudeWriteGrants.Launch> launch;
		try
		{
			launch = Optional.of(new ClaudePolicyReader(processes, platform).readLaunch(session));
		}
		catch (PolicyRefusal _)
		{
			// Without the command line, every settings file that may apply is read
			launch = Optional.empty();
		}
		boolean mayBeOn;
		try
		{
			mayBeOn = ClaudeWriteGrants.mayEnableSandbox(writeSession(environment, session, launch, platform));
		}
		catch (IllegalArgumentException _)
		{
			// Settings that CAT cannot find may turn the sandbox on
			mayBeOn = true;
		}
		if (mayBeOn)
		{
			return "CAT: Claude Code's Windows sandbox may be on for this " + ClaudePolicyReader.HARNESS_NAME +
				" session, and CAT cannot read yet which folders it lets commands write, so CAT checks no folder on " +
				"PATH.\n" + WritablePathEntries.COVERAGE;
		}
		return "CAT: the settings of this " + ClaudePolicyReader.HARNESS_NAME + " session leave its sandbox off, so " +
			"its commands may write any folder that the user can, and CAT checks no folder on PATH.\n" +
			WritablePathEntries.COVERAGE;
	}

	/**
	 * Returns what is known of a session for the reading of where its sandbox lets commands write.
	 *
	 * @param environment the environment of the session's commands
	 * @param session     the session
	 * @param launch      the options of the session's command line, or empty if they are not known
	 * @param platform    the platform that runs the session
	 * @return the session
	 */
	private static ClaudeWriteGrants.Session writeSession(Map<String, String> environment, ClaudeSession session,
		Optional<ClaudeWriteGrants.Launch> launch, Platform platform)
	{
		String userName = System.getProperty("user.name", "");
		// As for the managed settings folders, a list that is not an absolute path on this machine's filesystem, as
		// macOS's lists are not on Windows, names no file here
		List<Path> propertyLists = ClaudeWriteGrants.managedPropertyLists(platform, userName).stream().
			filter(Path::isAbsolute).toList();
		return new ClaudeWriteGrants.Session(session.userHome(), session.configurationDirectory(),
			List.of(session.projectDirectory()), true, session.temporaryDirectory(),
			ClaudeSession.fallbackTemporaryDirectory(environment), ClaudeWriteGrants.managedDirectories(platform),
			propertyLists, launch, platform);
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
}
