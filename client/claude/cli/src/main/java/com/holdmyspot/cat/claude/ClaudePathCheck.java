package com.holdmyspot.cat.claude;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.claude.installer.ClaudeWriteGrants;
import com.holdmyspot.cat.claude.policy.ClaudePolicyReader;
import com.holdmyspot.cat.claude.policy.ClaudePolicyReading;
import com.holdmyspot.cat.claude.policy.ClaudeSession;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.SandboxWrites;
import com.holdmyspot.cat.common.WritabilityProbe;
import com.holdmyspot.cat.common.WritablePathEntries;
import com.holdmyspot.cat.common.WritablePathEntries.Finding;
import com.holdmyspot.cat.common.runner.RequestedRunner;
import com.holdmyspot.cat.common.runner.launcher.CommandProbe;
import com.holdmyspot.cat.common.runner.policy.HarnessProcesses;
import com.holdmyspot.cat.common.runner.policy.ParentPolicy;
import com.holdmyspot.cat.common.runner.policy.PolicyRefusal;
import com.holdmyspot.cat.common.runner.policy.ProcessDescription;
import com.holdmyspot.cat.common.runner.policy.WriteUncertainty;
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
 * request server gives the {@code sandbox-status} command.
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
	 * Returns the report of what the session's sandbox lets its commands do with each folder on {@code PATH}. The probe
	 * of the {@code sandbox-status} command decides whether a sandbox confines the session's commands: a command that
	 * wrote its probe file runs without one, and one that could not runs in the sandbox, whatever {@code sandbox.enabled}
	 * says. The probe proves nothing where the session's sandbox would let commands write the probe's folder; the
	 * session's settings then decide, as they do where the command wrote its file and the policy of the sandbox cannot be
	 * read or may leave out folders that commands may write. With a sandbox, the check reads the session's settings and
	 * command line, and settles each folder that the reading leaves uncertain with a write test in the session's sandbox.
	 * It runs no test when no folder is uncertain, and none on native Windows, where CAT cannot reproduce Claude Code's
	 * sandbox and reports only whether it is on. The test runs the {@code claude} program of the session's process
	 * outside the sandbox, so it does not start where the session's commands may change that program or a symbolic link
	 * on the way to it, or where CAT cannot read the policy that says whether they may. A folder whose test cannot start,
	 * for one of those reasons or because CAT cannot read the session's command line or program, stays "may be writable"
	 * and names the cause. The report ends with what {@link ClaudePolicyReader#versionNotice(ClaudeSession)} tells about
	 * the session's release of Claude Code, if anything.
	 *
	 * @param environment the environment of the session's commands, whose {@code PATH} holds the folders
	 * @param session     the session
	 * @param processes   describes the session's Claude Code process
	 * @param platform    the platform that runs the session
	 * @param probe       the outcome of the probe that the {@code sandbox-status} command ran
	 * @param tester      starts the write test
	 * @return the report
	 * @throws NullPointerException if any argument is null
	 */
	public static String report(Map<String, String> environment, ClaudeSession session, HarnessProcesses processes,
		Platform platform, CommandProbe probe, Tester tester)
	{
		requireThat(environment, "environment").isNotNull();
		requireThat(session, "session").isNotNull();
		requireThat(processes, "processes").isNotNull();
		requireThat(platform, "platform").isNotNull();
		requireThat(probe, "probe").isNotNull();
		requireThat(tester, "tester").isNotNull();
		String folders = folderReport(environment, session, processes, platform, probe, tester);
		return new ClaudePolicyReader(processes, platform).versionNotice(session).
			map(notice -> folders + "\n" + notice).orElse(folders);
	}

	/**
	 * Returns the part of the report that says what the session's sandbox lets its commands do with each folder on
	 * {@code PATH}.
	 *
	 * @param environment the environment of the session's commands
	 * @param session     the session
	 * @param processes   describes the session's Claude Code process
	 * @param platform    the platform that runs the session
	 * @param probe       the outcome of the probe that the {@code sandbox-status} command ran
	 * @param tester      starts the write test
	 * @return the report on the folders
	 */
	private static String folderReport(Map<String, String> environment, ClaudeSession session,
		HarnessProcesses processes, Platform platform, CommandProbe probe, Tester tester)
	{
		Optional<Boolean> confined = confinement(session, processes, platform, probe);
		if (confined.isPresent() && !confined.get())
			return WritablePathEntries.unconfinedReport(ClaudePolicyReader.HARNESS_NAME);
		if (platform.isWindows())
		{
			if (confined.isPresent())
			{
				return "CAT: Claude Code's Windows sandbox confines the commands of this " +
					ClaudePolicyReader.HARNESS_NAME + " session, and CAT cannot read which folders it lets commands " +
					"write, so CAT checks no folder on PATH.\n" + WritablePathEntries.COVERAGE;
			}
			return windowsReport(environment, session, processes, platform);
		}
		boolean sandboxOn = confined.isPresent();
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
			ClaudeWriteGrants.Session reading = writeSession(environment, session, launch, platform);
			SandboxWrites writes;
			if (sandboxOn)
				writes = ClaudeWriteGrants.readConfined(reading);
			else
				writes = ClaudeWriteGrants.read(reading);
			problems.addAll(writes.problems());
			WritabilityProbe writeTest;
			if (untested.isEmpty())
			{
				writeTest = sessionTest(claude.orElseThrow(), launch.orElseThrow(), environment, session, processes,
					platform, tester);
			}
			else
				writeTest = untestable(untested);
			findings = WritablePathEntries.check(WritablePathEntries.searchPath(environment),
				session.projectDirectory(), writes, writeTest);
		}
		catch (IOException | IllegalArgumentException e)
		{
			problems.add(UNREAD + e.getMessage());
		}
		return WritablePathEntries.report(ClaudePolicyReader.HARNESS_NAME, findings, problems);
	}

	/**
	 * Returns the write test of a session, which runs a {@code claude} program outside the session's sandbox.
	 *
	 * @param claude      the absolute path of the program that the session's process runs
	 * @param launch      the options of the session's command line that decide which settings apply
	 * @param environment the environment of the session's commands
	 * @param session     the session
	 * @param processes   describes the session's Claude Code process
	 * @param platform    the platform that runs the session
	 * @param tester      starts the write test
	 * @return the test, which reports of every folder why it did not run if the session's commands may change the
	 *   program or a symbolic link on the way to it, or CAT cannot tell whether they may
	 */
	private static WritabilityProbe sessionTest(Path claude, ClaudeWriteGrants.Launch launch,
		Map<String, String> environment, ClaudeSession session, HarnessProcesses processes, Platform platform,
		Tester tester)
	{
		String refused = "CAT does not run claude with the program " + claude + ", because ";
		// The program is checked only when a folder is uncertain, which is when the test is asked for
		return folders ->
		{
			Path program;
			try
			{
				program = checkedClaude(claude, environment, session, processes, platform);
			}
			catch (IOException e)
			{
				return untestable(refused + "it could not check whether the session's commands can write it: " +
					e.getMessage()).test(folders);
			}
			catch (PolicyRefusal e)
			{
				return untestable(refused + e.reason()).test(folders);
			}
			return tester.probe(program, launch, session.projectDirectory()).test(folders);
		};
	}

	/**
	 * Returns the program that a write test of a session runs. Under a sandbox, that is the real file that the path of
	 * the session's program leads to, so that a link that changes afterwards cannot lead the test to another file.
	 *
	 * @param claude      the absolute path of the program that the session's process runs
	 * @param environment the environment of the session's commands
	 * @param session     the session
	 * @param processes   describes the session's Claude Code process
	 * @param platform    the platform that runs the session
	 * @return the program
	 * @throws IOException   if the policy or the program cannot be read
	 * @throws PolicyRefusal if the session's commands may change the program or a symbolic link on the way to it, or
	 *                       CAT cannot read the session's policy
	 */
	private static Path checkedClaude(Path claude, Map<String, String> environment, ClaudeSession session,
		HarnessProcesses processes, Platform platform) throws IOException, PolicyRefusal
	{
		ClaudePolicyReader reader = new ClaudePolicyReader(processes, platform);
		ParentPolicy policy = reader.confinedPolicy(session, reader.read(session));
		// Managed settings can keep the sandbox from running, and then no command of the session is confined
		if (!policy.sandboxed())
			return claude;
		RequestedRunner.requireTrustedProgram(claude, environment, List.of(policy));
		return claude.toRealPath();
	}

	/**
	 * Returns what the probe of the {@code sandbox-status} command shows of the session's sandbox. The probe counts only
	 * where the policy of the session's sandbox, once it runs, keeps commands from writing the probe's folder and every
	 * folder that holds a symbolic link on the way to it. A written file also shows nothing where that policy may leave
	 * out folders that commands may write.
	 *
	 * @param session   the session
	 * @param processes describes the session's Claude Code process
	 * @param platform  the platform that runs the session
	 * @param probe     the outcome of the probe
	 * @return {@code true} if a sandbox confines the command, {@code false} if none does, or empty if the probe proves
	 *   nothing, so that the session's settings decide
	 */
	private static Optional<Boolean> confinement(ClaudeSession session, HarnessProcesses processes, Platform platform,
		CommandProbe probe)
	{
		try
		{
			ClaudePolicyReader reader = new ClaudePolicyReader(processes, platform);
			ClaudePolicyReading snapshot = reader.read(session);
			ParentPolicy policy = ParentPolicy.UNSANDBOXED.intersect(reader.confinedPolicy(session, snapshot));
			boolean writtenFolderMayBeLeftOut = probe.written() &&
				policy.writeUncertainties().contains(WriteUncertainty.MAY_WRITE_MORE);
			// A policy without a sandbox, where the managed settings keep it from running, lets commands write every folder.
			// Commands that can redirect the folder's path can make the probe file be read from another folder
			if (policy.mayWrite(probe.folder()) || policy.mayRedirect(probe.folder()) || writtenFolderMayBeLeftOut)
				return Optional.empty();
		}
		catch (IOException | PolicyRefusal _)
		{
			// Without the sandbox's policy, a written file does not show that the command ran outside a sandbox
			if (probe.written())
				return Optional.empty();
		}
		return Optional.of(!probe.written());
	}

	/**
	 * Returns the report of a session on native Windows whose sandbox the probe leaves undecided. Its commands have no
	 * sandbox unless its settings may turn on Claude Code's Windows sandbox, whose folders CAT cannot read, so the report
	 * names no folder.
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
			propertyLists, launch, session.version(), platform);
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
