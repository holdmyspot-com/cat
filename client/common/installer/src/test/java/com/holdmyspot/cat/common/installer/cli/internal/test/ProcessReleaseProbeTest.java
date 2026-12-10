package com.holdmyspot.cat.common.installer.cli.internal.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.installation.PluginVersion;
import com.holdmyspot.cat.common.installer.activation.CommandResult;
import com.holdmyspot.cat.common.installer.cli.internal.InstallerProcess;
import com.holdmyspot.cat.common.installer.cli.internal.ProcessReleaseProbe;
import com.holdmyspot.cat.common.installer.engine.ReleaseProbe;
import com.holdmyspot.cat.common.installer.engine.ReleaseProbe.RunningProgram;
import com.holdmyspot.cat.common.installer.fakes.test.ExitedProgram;
import com.holdmyspot.cat.common.installer.secrets.InstallerProcessSecrets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.testng.annotations.Test;

/**
 * Tests the check that decides whether a newly installed release may replace the older ones: what it runs, and which
 * answers of the release's installer pass it.
 */
public final class ProcessReleaseProbeTest
{
	/**
	 * The plugin version that the harness is expected to have.
	 */
	private static final PluginVersion VERSION = PluginVersion.parse("1.1+b0123456789ab");
	/**
	 * The version folder of that plugin version. On Windows a path that starts with a slash has no drive, so it is made
	 * absolute there.
	 */
	private static final Path FOLDER = Path.of("/harness/plugins/cache/cat/cat").toAbsolutePath().
		resolve(VERSION.toString());

	/**
	 * Creates the test.
	 */
	public ProcessReleaseProbeTest()
	{
	}

	/**
	 * The check runs the release's own launcher by its absolute path with the read-only {@code status} operation, and
	 * passes when the installer exits with status 0 and reports the release, installed
	 * consistently.
	 */
	@Test
	public void passesWhenInstallerReportsRelease()
	{
		List<ProcessBuilder> started = new ArrayList<>();
		ReleaseProbe probe = probe(started, 0, "{\"result\":\"installed\",\"version\":\"" + VERSION +
			"\",\"consistent\":true}\n");

		Optional<String> failure = probe.check(FOLDER, VERSION);

		requireThat(failure, "failure").isEqualTo(Optional.empty());
		requireThat(started, "started").size().isEqualTo(1);
		requireThat(started.getFirst().command(), "command").isEqualTo(List.of(
			FOLDER.resolve("bin/installer").toString(), "--json", "status"));
	}

	/**
	 * An installer that exits with a failure status fails the check, and the reason names the status and what the
	 * installer reported.
	 */
	@Test
	public void failsWhenInstallerExitsWithFailure()
	{
		ReleaseProbe probe = probe(new ArrayList<>(), 126, "{\"message\":\"no runtime\"}\n");

		Optional<String> failure = probe.check(FOLDER, VERSION);

		requireThat(failure.orElseThrow(), "failure").contains("exited with status 126").contains("no runtime");
	}

	/**
	 * An installer that prints no result fails the check even when it exits with status 0.
	 */
	@Test
	public void failsWhenInstallerReportsNoResult()
	{
		ReleaseProbe probe = probe(new ArrayList<>(), 0, "");

		Optional<String> failure = probe.check(FOLDER, VERSION);

		requireThat(failure.orElseThrow(), "failure").contains("reported no result");
	}

	/**
	 * An installer that reports another version than the release fails the check, naming both.
	 */
	@Test
	public void failsWhenInstallerReportsOtherVersion()
	{
		ReleaseProbe probe = probe(new ArrayList<>(), 0,
			"{\"version\":\"1.0+b0123456789ab\",\"consistent\":true}\n");

		Optional<String> failure = probe.check(FOLDER, VERSION);

		requireThat(failure.orElseThrow(), "failure").contains("CAT 1.0+b0123456789ab instead of CAT " + VERSION);
	}

	/**
	 * An installer that reports the release as installed incompletely fails the check.
	 */
	@Test
	public void failsWhenReleaseIsInconsistent()
	{
		ReleaseProbe probe = probe(new ArrayList<>(), 0, "{\"version\":\"" + VERSION + "\",\"consistent\":false}\n");

		Optional<String> failure = probe.check(FOLDER, VERSION);

		requireThat(failure.orElseThrow(), "failure").contains("installed incompletely");
	}

	/**
	 * The operating system's process table lists the running test process with its absolute executable.
	 */
	@Test
	public void listsRunningProgramsFromProcessTable()
	{
		ReleaseProbe probe = probe(new ArrayList<>(), 0, "");

		List<RunningProgram> programs = probe.runningPrograms();

		requireThat(programs.stream().map(RunningProgram::id).toList(), "ids").contains(ProcessHandle.current().pid());
		for (RunningProgram program : programs)
			requireThat(program.executable().isAbsolute(), "absolute").isTrue();
	}

	/**
	 * Creates a probe whose installer launcher exits as given.
	 *
	 * @param started  receives the process that each run starts
	 * @param exitCode the installer's exit status
	 * @param output   the installer's standard output
	 * @return the probe
	 */
	private static ReleaseProbe probe(List<ProcessBuilder> started, int exitCode, String output)
	{
		InstallerProcess installers = InstallerProcessSecrets.getInstallerProcessAccess().create(Platform.LINUX_X64,
			Map.of(), builder ->
			{
				started.add(builder);
				return new ExitedProgram(new CommandResult(exitCode, output));
			});
		return new ProcessReleaseProbe(installers, Platform.LINUX_X64);
	}
}
