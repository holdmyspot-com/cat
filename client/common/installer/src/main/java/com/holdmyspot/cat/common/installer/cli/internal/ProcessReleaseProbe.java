package com.holdmyspot.cat.common.installer.cli.internal;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.installation.PluginVersion;
import com.holdmyspot.cat.common.installer.activation.CommandResult;
import com.holdmyspot.cat.common.installer.engine.PluginInstall;
import com.holdmyspot.cat.common.installer.engine.ReleaseProbe;
import com.holdmyspot.cat.common.installer.engine.internal.FailureText;
import java.io.IOException;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Checks an installed release by running its own installer, and lists the running programs through the operating
 * system's process table.
 * <p>
 * The check runs the release's installer launcher by its absolute path from the release's version folder with the
 * {@code status} operation, which writes nothing and finds the installation by the folder that it runs from. The
 * launcher starts the release's own Java runtime and code, so a release whose launcher, runtime or installer cannot
 * start fails the check; the release passes when the installer exits with status 0 and its result names the release as
 * the version that the harness has, installed consistently.
 * <p>
 * <b>Thread Safety:</b> This class is immutable and thread-safe if its runner is.
 */
public final class ProcessReleaseProbe implements ReleaseProbe
{
	private final InstallerProcess installers;
	private final Platform platform;
	private final JsonMapper mapper = JsonMapper.builder().build();

	/**
	 * Creates a probe.
	 *
	 * @param installers runs the installer of a version folder
	 * @param platform   the running platform
	 * @throws NullPointerException if any of the arguments are null
	 */
	public ProcessReleaseProbe(InstallerProcess installers, Platform platform)
	{
		requireThat(installers, "installers").isNotNull();
		requireThat(platform, "platform").isNotNull();
		this.installers = installers;
		this.platform = platform;
	}

	@Override
	public Optional<String> check(Path versionFolder, PluginVersion version)
	{
		requireThat(versionFolder, "versionFolder").isNotNull();
		requireThat(version, "version").isNotNull();
		Path launcher = PluginInstall.installer(versionFolder, platform.isWindows());
		CommandResult run;
		try
		{
			run = installers.run(launcher, List.of("--json", "status"));
		}
		catch (IOException e)
		{
			return Optional.of("its installer " + launcher + " could not run: " + FailureText.describe(e));
		}
		if (run.exitCode() != 0)
		{
			return Optional.of("its installer " + launcher + " exited with status " + run.exitCode() +
				" and reported: " + reported(run.output()));
		}
		JsonNode result;
		try
		{
			result = mapper.readTree(run.output().strip());
		}
		catch (JacksonException _)
		{
			return Optional.of("its installer " + launcher + " reported no result: " + reported(run.output()));
		}
		if (!result.isObject())
			return Optional.of("its installer " + launcher + " reported no result: " + reported(run.output()));
		String reported = result.path("version").stringValue("");
		if (!reported.equals(version.toString()))
		{
			String instead = "no CAT version";
			if (!reported.isEmpty())
				instead = "CAT " + reported;
			return Optional.of("its installer reports that the harness has " + instead + " instead of CAT " + version);
		}
		if (!result.path("consistent").booleanValue(false))
			return Optional.of("its installer reports that CAT " + version + " is installed incompletely");
		return Optional.empty();
	}

	@Override
	public List<RunningProgram> runningPrograms()
	{
		return ProcessHandle.allProcesses().flatMap(process ->
		{
			Optional<String> command = process.info().command();
			if (command.isEmpty())
				return Stream.<RunningProgram>empty();
			try
			{
				Path executable = Path.of(command.get());
				if (!executable.isAbsolute())
					return Stream.<RunningProgram>empty();
				return Stream.of(new RunningProgram(process.pid(), executable));
			}
			catch (InvalidPathException _)
			{
				return Stream.<RunningProgram>empty();
			}
		}).toList();
	}

	/**
	 * Returns what an installer printed, to quote it in a sentence.
	 *
	 * @param output the installer's standard output
	 * @return the result's message when the output is a result, otherwise the output itself, or {@code nothing}
	 */
	private String reported(String output)
	{
		String text = output.strip();
		try
		{
			String message = mapper.readTree(text).path("message").stringValue("");
			if (!message.isEmpty())
				text = message;
		}
		catch (JacksonException _)
		{
			// The output is no result, so it is quoted as it is
		}
		if (text.isEmpty())
			return "nothing";
		return text;
	}
}
