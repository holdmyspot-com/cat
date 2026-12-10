package com.holdmyspot.cat.common.installer.engine.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.installation.PluginVersion;
import com.holdmyspot.cat.common.installer.engine.ReleaseProbe;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;

/**
 * A probe that stands for the operating system: it records each check of an installed release with the folders that
 * lay beside the release's folder at that moment, passes the check unless a test names a failure, and lists the
 * running programs that a test names. It starts no process, because a harness's installer is a third-party program
 * in these tests.
 */
final class RecordingProbe implements ReleaseProbe
{
	/**
	 * The checks, in the order that they ran.
	 */
	final List<Checked> checks = new ArrayList<>();
	private String failure;
	private final List<RunningProgram> running = new ArrayList<>();

	/**
	 * Makes every later check fail.
	 *
	 * @param reason the reason that the check gives
	 */
	void failWith(String reason)
	{
		requireThat(reason, "reason").isNotBlank();
		this.failure = reason;
	}

	/**
	 * Makes a program run from now on.
	 *
	 * @param program the running program
	 */
	void run(RunningProgram program)
	{
		running.add(program);
	}

	@Override
	public Optional<String> check(Path versionFolder, PluginVersion version)
	{
		Set<String> beside = new TreeSet<>();
		try (DirectoryStream<Path> siblings = Files.newDirectoryStream(versionFolder.getParent()))
		{
			for (Path sibling : siblings)
				beside.add(sibling.getFileName().toString());
		}
		catch (IOException e)
		{
			throw new UncheckedIOException(e);
		}
		checks.add(new Checked(versionFolder, version, beside));
		return Optional.ofNullable(failure);
	}

	@Override
	public List<RunningProgram> runningPrograms()
	{
		return List.copyOf(running);
	}

	/**
	 * One check of an installed release.
	 *
	 * @param versionFolder the release's version folder
	 * @param version       the release's plugin version
	 * @param beside        the names of the folders that lay in the same folder as the release's, including its own
	 */
	record Checked(Path versionFolder, PluginVersion version, Set<String> beside)
	{
	}
}
