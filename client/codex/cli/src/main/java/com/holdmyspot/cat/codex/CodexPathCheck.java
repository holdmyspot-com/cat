package com.holdmyspot.cat.codex;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.codex.installer.CodexParentProcess;
import com.holdmyspot.cat.codex.policy.CodexPolicyReader;
import com.holdmyspot.cat.codex.policy.CodexSession;
import com.holdmyspot.cat.codex.runner.CodexWriteTest;
import com.holdmyspot.cat.codex.runner.CodexWriteTest.Selection;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.SandboxWrites;
import com.holdmyspot.cat.common.WritabilityProbe;
import com.holdmyspot.cat.common.WritablePathEntries;
import com.holdmyspot.cat.common.WritablePathEntries.Finding;
import com.holdmyspot.cat.common.runner.RequestedRunner;
import com.holdmyspot.cat.common.runner.launcher.CommandProbe;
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
 * Checks the folders on {@code PATH} against the sandbox of a Codex session, for the report that the session's request
 * server gives the {@code sandbox-status} command.
 */
public final class CodexPathCheck
{
	/**
	 * Starts the write test of a Codex session, which runs {@code codex sandbox} with the session's configuration.
	 */
	@FunctionalInterface
	public interface Tester
	{
		/**
		 * Returns the write test of the session.
		 *
		 * @param codex   the Codex program that the session's process runs
		 * @param session what the test replays of the session
		 * @return the test
		 */
		WritabilityProbe probe(Path codex, CodexWriteTest.Session session);
	}

	/**
	 * The name of the harness, as the user knows it.
	 */
	private static final String HARNESS_NAME = "Codex";

	/**
	 * Prevents instantiation.
	 */
	private CodexPathCheck()
	{
	}

	/**
	 * Indicates whether the probe of the {@code sandbox-status} command shows that the command ran without a sandbox:
	 * it wrote its probe file, and the policy that Codex applies to the asking thread, read whole enough to name every
	 * folder that its commands may write, keeps commands from writing the probe's folder and every folder that holds a
	 * symbolic link on the way to it.
	 *
	 * @param session      the session
	 * @param reader       reads the session's sandbox
	 * @param askingThread the thread that asks, or empty for the session's main thread
	 * @param probe        the outcome of the probe
	 * @return {@code true} if the command ran without a sandbox, or {@code false} if it ran in one or the probe proves
	 *   nothing
	 */
	private static boolean ranUnconfined(CodexSession session, CodexPolicyReader reader, Optional<String> askingThread,
		CommandProbe probe)
	{
		if (!probe.written())
			return false;
		try
		{
			ParentPolicy policy = ParentPolicy.UNSANDBOXED.intersect(reader.readForCommand(session, askingThread));
			boolean mayLeaveFolderOut = policy.writeUncertainties().contains(WriteUncertainty.MAY_WRITE_MORE);
			// A policy without a sandbox lets commands write every folder. Commands that can redirect the folder's path can
			// make the probe file be read from another folder
			return !mayLeaveFolderOut && !policy.mayWrite(probe.folder()) && !policy.mayRedirect(probe.folder());
		}
		catch (IOException | PolicyRefusal _)
		{
			// Without the policy, a written file does not show that the command ran outside a sandbox
			return false;
		}
	}

	/**
	 * Returns the report of what the session's sandbox lets its commands do with each folder on {@code PATH}: it reads
	 * the session's configuration, command line and recorded policy, and settles each folder that the reading leaves
	 * uncertain with {@code codex sandbox}, which applies the permissions profile that the session selects. It runs no
	 * test when no folder is uncertain. A session that selects its sandbox with the legacy {@code sandbox_mode}, whose
	 * launch or program CAT cannot read, or whose commands may be able to write that program, is not tested, and its
	 * uncertain folders stay "may be writable" and name the cause. On native Windows the report ends with the
	 * recommendation of Codex's {@code mxc} sandbox implementation when Codex applies another one to the session.
	 * <p>
	 * The probe of the {@code sandbox-status} command decides first, as it decides the sandbox of a child that the same
	 * command would ask for: a command that wrote its probe file, where the policy that Codex applies to the asking
	 * thread keeps commands from writing the probe's folder, ran without a sandbox, and the report says so and checks no
	 * folder. A command that could not write its file gets the report of the policy that Codex applies, as does one
	 * whose probe proves nothing because that policy lets commands write the folder, may leave out folders that they
	 * may write, or cannot be read.
	 * <p>
	 * The report ends with what {@link CodexPolicyReader#versionNotice(CodexSession, Optional)} tells about the
	 * session's release of Codex, if anything.
	 *
	 * @param session      the session, whose environment holds the {@code PATH} of its commands
	 * @param reader       reads the session's sandbox
	 * @param askingThread the thread that asks, or empty for the session's main thread
	 * @param platform     the platform that runs the session
	 * @param probe        the outcome of the probe that the {@code sandbox-status} command ran
	 * @param tester       starts the write test
	 * @return the report
	 * @throws NullPointerException if any argument is null
	 */
	public static String report(CodexSession session, CodexPolicyReader reader, Optional<String> askingThread,
		Platform platform, CommandProbe probe, Tester tester)
	{
		requireThat(session, "session").isNotNull();
		requireThat(reader, "reader").isNotNull();
		requireThat(askingThread, "askingThread").isNotNull();
		requireThat(platform, "platform").isNotNull();
		requireThat(probe, "probe").isNotNull();
		requireThat(tester, "tester").isNotNull();
		String folders = folderReport(session, reader, askingThread, platform, probe, tester);
		return reader.versionNotice(session, askingThread).map(notice -> folders + "\n" + notice).orElse(folders);
	}

	/**
	 * Returns the part of the report that says what the session's sandbox lets its commands do with each folder on
	 * {@code PATH}.
	 *
	 * @param session      the session
	 * @param reader       reads the session's sandbox
	 * @param askingThread the thread that asks, or empty for the session's main thread
	 * @param platform     the platform that runs the session
	 * @param probe        the outcome of the probe that the {@code sandbox-status} command ran
	 * @param tester       starts the write test
	 * @return the report on the folders
	 */
	private static String folderReport(CodexSession session, CodexPolicyReader reader, Optional<String> askingThread,
		Platform platform, CommandProbe probe, Tester tester)
	{
		if (ranUnconfined(session, reader, askingThread, probe))
			return WritablePathEntries.unconfinedReport(HARNESS_NAME);
		SandboxWrites writes = reader.readWideWrites(session, askingThread);
		List<String> problems = new ArrayList<>(writes.problems());
		String untested = "";
		Optional<CodexPolicyReader.WriteTestLaunch> launch = Optional.empty();
		try
		{
			launch = Optional.of(reader.readWriteTestLaunch(session));
		}
		catch (IOException e)
		{
			untested = "CAT could not read the session's launch, so it cannot start codex sandbox the way the " +
				"session was started: " + e.getMessage();
		}
		catch (PolicyRefusal e)
		{
			untested = "CAT could not read the session's launch, so it cannot start codex sandbox the way the " +
				"session was started: " + e.reason();
		}
		Optional<Path> codex = CodexParentProcess.nearest(session.ancestors()).
			flatMap(ProcessDescription::command).flatMap(CodexPathCheck::path);
		if (untested.isEmpty() && codex.isEmpty())
		{
			untested = "CAT cannot find the program of the Codex process that runs this session among the processes " +
				"that run the request server";
		}
		if (untested.isEmpty())
			untested = untrustedProgram(session, reader, askingThread, codex.orElseThrow());
		WritabilityProbe writeTest;
		if (untested.isEmpty())
		{
			Path program = codex.orElseThrow();
			CodexPolicyReader.WriteTestLaunch read = launch.orElseThrow();
			Selection selection = read.permissionsProfile().<Selection>map(Selection.Profile::new).
				orElseGet(() -> new Selection.Legacy(read.selectingSetting()));
			CodexWriteTest.Session replayed = new CodexWriteTest.Session(selection, session.cwd(), read.overrides(),
				read.configProfile());
			// The test starts only when a folder is uncertain
			writeTest = folders -> tester.probe(program, replayed).test(folders);
		}
		else
			writeTest = untestable(untested);
		List<Finding> findings = List.of();
		try
		{
			findings = WritablePathEntries.check(WritablePathEntries.searchPath(session.environment()), session.cwd(),
				writes, writeTest);
		}
		catch (IOException e)
		{
			problems.add("CAT could not resolve the folders on PATH: " + e.getMessage());
		}
		String report = WritablePathEntries.report(HARNESS_NAME, findings, problems);
		String recommendation;
		try
		{
			recommendation = reader.sandboxRecommendation(session, platform).map(text -> "\n" + text).orElse("");
		}
		catch (IOException e)
		{
			recommendation = "\nCAT could not tell which Windows sandbox implementation Codex applies to this " +
				"session: " + e.getMessage();
		}
		return report + recommendation;
	}

	/**
	 * Returns why the write test must not start the program of the session's Codex process, which the test runs
	 * outside the session's sandbox.
	 *
	 * @param session      the session
	 * @param reader       reads the session's sandbox
	 * @param askingThread the thread that asks, or empty for the session's main thread
	 * @param program      the program
	 * @return the reason, or an empty string if the session's commands cannot have changed the program
	 */
	private static String untrustedProgram(CodexSession session, CodexPolicyReader reader,
		Optional<String> askingThread, Path program)
	{
		String refused = "CAT does not run codex sandbox with the program " + program + ", because ";
		try
		{
			RequestedRunner.requireTrustedProgram(program, session.environment(),
				reader.readClaims(session, askingThread));
			return "";
		}
		catch (IOException e)
		{
			return refused + "it could not check whether the session's commands can write it: " + e.getMessage();
		}
		catch (PolicyRefusal e)
		{
			return refused + e.reason();
		}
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
