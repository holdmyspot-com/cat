package com.holdmyspot.cat.codex;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.codex.policy.CodexHookSandbox;
import com.holdmyspot.cat.codex.policy.CodexPolicyReader;
import com.holdmyspot.cat.codex.policy.CodexSession;
import com.holdmyspot.cat.codex.runner.CodexWriteTest;
import com.holdmyspot.cat.codex.runner.CodexWriteTest.Selection;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.SandboxWrites;
import com.holdmyspot.cat.common.WritabilityProbe;
import com.holdmyspot.cat.common.WritablePathEntries;
import com.holdmyspot.cat.common.WritablePathEntries.Finding;
import com.holdmyspot.cat.common.WritablePathEntries.Writable;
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
import tools.jackson.databind.JsonNode;

/**
 * Checks the folders on {@code PATH} against the sandbox of a Codex session: for the session-start hook, and for the
 * report that the session's request server gives the {@code sandbox-status} skill.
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
	 * Returns the notice that names the folders on {@code PATH} that the session's sandbox lets, or may let, its
	 * commands write. The reading overestimates: a grant that CAT cannot rule out is reported as possible. A part of the
	 * policy that CAT cannot read becomes a line of the notice that names what failed, and goes to {@code error} too,
	 * because the session's rules do not depend on it.
	 *
	 * @param event       the SessionStart input
	 * @param environment the hook's environment variables
	 * @param projectDir  the session's working directory
	 * @param sandbox     reads the session's sandbox
	 * @param error       the hook's diagnostic output
	 * @return the notice, or empty if no folder on {@code PATH} is writable and nothing could not be read
	 * @throws NullPointerException if any argument is null
	 */
	static Optional<String> notice(JsonNode event, Map<String, String> environment, Path projectDir,
		CodexHookSandbox sandbox, PrintStream error)
	{
		requireThat(event, "event").isNotNull();
		requireThat(environment, "environment").isNotNull();
		requireThat(projectDir, "projectDir").isNotNull();
		requireThat(sandbox, "sandbox").isNotNull();
		requireThat(error, "error").isNotNull();
		Optional<Path> transcript = transcript(event);
		List<String> problems = new ArrayList<>();
		SandboxWrites writes;
		try
		{
			CodexSession session = new CodexSession(sandbox.ancestors(), environment, sandbox.accountHome(),
				projectDir, transcript, event.path("session_id").asString(""));
			writes = sandbox.reader().readWideWrites(session, Optional.empty());
		}
		catch (IllegalArgumentException e)
		{
			problems.add("CAT could not describe this session: " + e.getMessage());
			writes = SandboxWrites.NONE;
		}
		return pathNotice(environment, projectDir, writes, problems, error);
	}

	/**
	 * Returns the report of what the session's sandbox lets its commands do with each folder on {@code PATH}: it reads
	 * the session's configuration, command line and recorded policy as the session-start check does, and settles each
	 * folder that the reading leaves uncertain with {@code codex sandbox}, which applies the permissions profile that
	 * the session selects. It runs no test when no folder is uncertain. A session that selects its sandbox with the
	 * legacy {@code sandbox_mode}, or whose launch or program CAT cannot read, is not tested, and its uncertain folders
	 * stay "may be writable" and name the cause. On native Windows the report ends with the recommendation of Codex's
	 * {@code mxc} sandbox implementation when Codex applies another one to the session.
	 *
	 * @param session      the session, whose environment holds the {@code PATH} of its commands
	 * @param reader       reads the session's sandbox
	 * @param askingThread the thread that asks, or empty for the session's main thread
	 * @param platform     the platform that runs the session
	 * @param tester       starts the write test
	 * @return the report
	 * @throws NullPointerException if any argument is null
	 */
	public static String report(CodexSession session, CodexPolicyReader reader, Optional<String> askingThread,
		Platform platform, Tester tester)
	{
		requireThat(session, "session").isNotNull();
		requireThat(reader, "reader").isNotNull();
		requireThat(askingThread, "askingThread").isNotNull();
		requireThat(platform, "platform").isNotNull();
		requireThat(tester, "tester").isNotNull();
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
		Optional<Path> codex = CodexPolicyReader.codexProcess(session.ancestors()).
			flatMap(ProcessDescription::command).flatMap(CodexPathCheck::path);
		if (untested.isEmpty() && codex.isEmpty())
		{
			untested = "CAT cannot find the program of the Codex process that runs this session among the processes " +
				"that run the request server";
		}
		WritabilityProbe probe;
		if (untested.isEmpty())
		{
			Path program = codex.orElseThrow();
			CodexPolicyReader.WriteTestLaunch read = launch.orElseThrow();
			Selection selection = read.permissionsProfile().<Selection>map(Selection.Profile::new).
				orElseGet(() -> new Selection.Legacy(read.selectingSetting()));
			CodexWriteTest.Session replayed = new CodexWriteTest.Session(selection, session.cwd(), read.overrides(),
				read.configProfile());
			// The test starts only when a folder is uncertain
			probe = folders -> tester.probe(program, replayed).test(folders);
		}
		else
			probe = untestable(untested);
		List<Finding> findings = List.of();
		try
		{
			findings = WritablePathEntries.check(WritablePathEntries.searchPath(session.environment()), session.cwd(),
				writes, probe);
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
	 * Returns the recommendation of Codex's {@code mxc} Windows sandbox implementation for the session, which the
	 * session-start hook shows the user, when the implementation that Codex applies to the session on native Windows
	 * is another one, none, or one that CAT cannot tell.
	 *
	 * @param event       the SessionStart input
	 * @param environment the hook's environment variables
	 * @param projectDir  the session's working directory
	 * @param sandbox     reads the session's sandbox
	 * @return the recommendation, or empty off native Windows, when Codex applies {@code mxc}, or when CAT cannot
	 *   describe the session or resolve its Codex home, which the notice of the folders on {@code PATH} reports
	 * @throws NullPointerException if any argument is null
	 */
	static Optional<String> sandboxRecommendation(JsonNode event, Map<String, String> environment, Path projectDir,
		CodexHookSandbox sandbox)
	{
		requireThat(event, "event").isNotNull();
		requireThat(environment, "environment").isNotNull();
		requireThat(projectDir, "projectDir").isNotNull();
		requireThat(sandbox, "sandbox").isNotNull();
		CodexSession session;
		try
		{
			session = new CodexSession(sandbox.ancestors(), environment, sandbox.accountHome(), projectDir,
				transcript(event), event.path("session_id").asString(""));
		}
		catch (IllegalArgumentException _)
		{
			// The notice of the folders on PATH already names what CAT could not describe
			return Optional.empty();
		}
		try
		{
			return sandbox.reader().sandboxRecommendation(session, sandbox.platform());
		}
		catch (IOException _)
		{
			// The notice of the folders on PATH already names Codex's home that CAT could not resolve
			return Optional.empty();
		}
	}

	/**
	 * Returns the session's rollout that the SessionStart input names.
	 *
	 * @param event the SessionStart input
	 * @return the rollout, or empty if the input names none or names it by a path that is not valid
	 */
	private static Optional<Path> transcript(JsonNode event)
	{
		Optional<Path> transcript = Optional.empty();
		String transcriptPath = event.path("transcript_path").asString("");
		if (!transcriptPath.isBlank())
		{
			try
			{
				transcript = Optional.of(Path.of(transcriptPath));
			}
			catch (InvalidPathException _)
			{
				// The session's rollout is then unknown, which the reading treats as no recorded policy
			}
		}
		return transcript;
	}

	/**
	 * Returns the notice that names the folders on {@code PATH} that the session's sandbox lets, or may let, its
	 * commands write, and what CAT could not read.
	 *
	 * @param environment the hook's environment variables
	 * @param projectDir  the session's working directory
	 * @param writes      where the session's sandbox may let its commands write
	 * @param problems    what CAT could not read so far
	 * @param error       the hook's diagnostic output
	 * @return the notice, or empty if no folder on {@code PATH} is writable and nothing could not be read
	 */
	private static Optional<String> pathNotice(Map<String, String> environment, Path projectDir, SandboxWrites writes,
		List<String> problems, PrintStream error)
	{
		problems.addAll(writes.problems());
		List<Writable> writable;
		try
		{
			writable = WritablePathEntries.find(WritablePathEntries.searchPath(environment), projectDir, writes);
		}
		catch (IOException e)
		{
			problems.add("CAT could not resolve the folders on PATH: " + e.getMessage());
			writable = List.of();
		}
		if (writable.isEmpty() && problems.isEmpty())
			return Optional.empty();
		for (String problem : problems)
			error.println("CAT SessionStart: could not check the folders on PATH against the sandbox: " + problem);
		return Optional.of(WritablePathEntries.notice(HARNESS_NAME, writable, problems));
	}
}
