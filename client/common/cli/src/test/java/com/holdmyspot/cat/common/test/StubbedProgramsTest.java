package com.holdmyspot.cat.common.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.StubbedPrograms;
import com.holdmyspot.cat.common.TemporaryDirectories;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.testng.SkipException;
import org.testng.annotations.Test;

/**
 * Tests {@link StubbedPrograms}, which finds the real programs that a stub directory stands in for.
 */
public final class StubbedProgramsTest
{
	/**
	 * A command name that no machine has a program for, so that only the test's own files match it.
	 */
	private static final String TOOL = "cat-fixture-tool";

	/**
	 * Creates the test fixture.
	 */
	public StubbedProgramsTest()
	{
	}

	/**
	 * Writes a file and the directories that hold it.
	 *
	 * @param file the file
	 * @param text the content
	 * @return the file
	 * @throws IOException if the file cannot be written
	 */
	private static Path write(Path file, String text) throws IOException
	{
		Files.createDirectories(file.getParent());
		return Files.writeString(file, text);
	}

	/**
	 * Returns the real programs of a stub directory whose session's harness is Claude Code, which the directory does
	 * not stand in for unless a test says so.
	 *
	 * @param root    the fixture's root, whose {@code stubs} directory holds the stubs
	 * @param folders the directories of the command search path
	 * @return the programs
	 * @throws IOException if a directory cannot be read
	 */
	private static List<Path> find(Path root, Path... folders) throws IOException
	{
		return find(root, "claude", folders);
	}

	/**
	 * Returns the real programs of a stub directory.
	 *
	 * @param root       the fixture's root, whose {@code stubs} directory holds the stubs
	 * @param executable the program that the session's harness starts from
	 * @param folders    the directories of the command search path
	 * @return the programs
	 * @throws IOException if a directory cannot be read
	 */
	private static List<Path> find(Path root, String executable, Path... folders) throws IOException
	{
		String path = String.join(":", List.of(folders).stream().map(Path::toString).toList());
		return StubbedPrograms.find(root.resolve("stubs"), "claude", executable, false, Platform.LINUX_X64,
			Map.of("PATH", path, "HOME", root.resolve("home").toString()));
	}

	/**
	 * Verifies that every program of a stub's name is found, wherever it is on the command search path or in the home
	 * directory's folders of programs, together with the file that a link leads to, while a program that has no stub
	 * and a stub that has no program add nothing.
	 *
	 * @throws IOException if a fixture cannot be written
	 */
	@Test
	public void findsEveryProgramOfStubName() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("stubbed-programs-")).toRealPath();
			write(root.resolve("stubs").resolve(TOOL), "stub");
			write(root.resolve("stubs/cat-fixture-absent"), "stub");
			Path first = write(root.resolve("first").resolve(TOOL), "real");
			write(root.resolve("first/cat-fixture-other"), "real");
			Path target = write(root.resolve("package/tool-2.0"), "real");
			Files.createDirectories(root.resolve("second"));
			Path link = Files.createSymbolicLink(root.resolve("second").resolve(TOOL), target);
			Path home = write(root.resolve("home/.local/bin").resolve(TOOL), "real");

			requireThat(find(root, root.resolve("first"), root.resolve("missing"), root.resolve("second")), "programs").
				containsExactly(List.of(first, link, target, home));
		}
	}

	/**
	 * Verifies that a program of the operating system is found although the command search path names no directory,
	 * because a command can name the program by its path.
	 *
	 * @throws IOException if a fixture cannot be written
	 */
	@Test
	public void findsSystemProgramOffSearchPath() throws IOException
	{
		if (Platform.current().isWindows())
			throw new SkipException("Windows has no fixed directories of programs");
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("stubbed-programs-")).toRealPath();
			write(root.resolve("stubs/awk"), "stub");

			requireThat(find(root), "programs").contains(Path.of("/usr/bin/awk").toRealPath());
		}
	}

	/**
	 * Verifies that a stub is not taken for a real program when the command search path already names the stub
	 * directory, by its own path or through a link.
	 *
	 * @throws IOException if a fixture cannot be written
	 */
	@Test
	public void leavesStubsOut() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("stubbed-programs-")).toRealPath();
			write(root.resolve("stubs").resolve(TOOL), "stub");
			Path alias = Files.createSymbolicLink(root.resolve("alias"), root.resolve("stubs"));

			requireThat(find(root, root.resolve("stubs"), alias), "programs").isEmpty();
		}
	}

	/**
	 * Verifies that a program is left out when its file is also the shell, as in a system whose commands are links to
	 * one program, because no command of the session would run without that file.
	 *
	 * @throws IOException if a fixture cannot be written
	 */
	@Test
	public void leavesFileOfShellOut() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("stubbed-programs-")).toRealPath();
			write(root.resolve("stubs").resolve(TOOL), "stub");
			Path box = write(root.resolve("tools/one-program"), "real");
			Files.createSymbolicLink(root.resolve("tools/sh"), box);
			Files.createSymbolicLink(root.resolve("tools").resolve(TOOL), box);

			requireThat(find(root, root.resolve("tools")), "programs").isEmpty();
		}
	}

	/**
	 * Verifies that the program is found behind the scripts that start it: a script that names another program of the
	 * same name by its absolute path, and the scripts that the Node package managers npm and pnpm write, which name the
	 * program relative to their own directory. The interpreter that such a script finds beside itself is left out,
	 * because the script starts other programs with it too.
	 *
	 * @throws IOException if a fixture cannot be written
	 */
	@Test
	public void findsProgramBehindScripts() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("stubbed-programs-")).toRealPath();
			write(root.resolve("stubs").resolve(TOOL), "stub");
			Path npmProgram = write(root.resolve("npm/node_modules/tool/cli.js"), "native\0");
			write(root.resolve("npm/node"), "native\0");
			Path npm = write(root.resolve("npm").resolve(TOOL), """
				#!/bin/sh
				basedir=$(dirname "$0")
				exec "$basedir/node" "$basedir/node_modules/tool/cli.js" "$@"
				""");
			Path pnpmProgram = write(root.resolve("pnpm/global/tool/bin/tool.exe"), "native\0");
			Path pnpm = write(root.resolve("pnpm/bin").resolve(TOOL), """
				#!/bin/sh
				basedir_abs=$(CDPATH= cd -P -- "$basedir" && pwd -P)
				exec "$basedir_abs"/'../global/tool/bin/tool.exe'  "$@"
				""");
			Path launcher = write(root.resolve("tools").resolve(TOOL), "#!/bin/sh\nprogram=" + pnpm +
				"\nexec \"$program\" \"$@\"\n");

			requireThat(find(root, root.resolve("npm")), "npm").containsExactly(List.of(npm, npmProgram));
			requireThat(find(root, root.resolve("tools")), "launcher").
				containsExactly(List.of(launcher, pnpm, pnpmProgram));
		}
	}

	/**
	 * Verifies that the program that the session's harness starts from is found when the directory holds a stub of the
	 * harness, although it is not on the command search path, and is left out when the directory holds none.
	 *
	 * @throws IOException if a fixture cannot be written
	 */
	@Test
	public void findsHarnessProgramOnlyForItsStub() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("stubbed-programs-")).toRealPath();
			Path harness = write(root.resolve("elsewhere/claude-2"), "native\0");
			write(root.resolve("stubs").resolve(TOOL), "stub");
			requireThat(find(root, harness.toString()), "withoutStub").isEmpty();

			write(root.resolve("stubs/claude"), "stub");
			requireThat(find(root, harness.toString()), "withStub").contains(harness);
		}
	}

	/**
	 * Verifies that the native program of a harness that starts each command through it is left out, while the script
	 * that starts the harness and another installation of it are found.
	 *
	 * @throws IOException if a fixture cannot be written
	 */
	@Test
	public void leavesProgramThatRunsCommandsOut() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("stubbed-programs-")).toRealPath();
			write(root.resolve("stubs").resolve(TOOL), "stub");
			write(root.resolve("first/package/bin/tool"), "native\0");
			Path script = write(root.resolve("first").resolve(TOOL), "exec \"$basedir/package/bin/tool\" \"$@\"\n");
			Path other = write(root.resolve("second").resolve(TOOL), "native\0");

			requireThat(StubbedPrograms.find(root.resolve("stubs"), TOOL, script.toString(), true, Platform.LINUX_X64,
				Map.of("PATH", root.resolve("first") + ":" + root.resolve("second"))), "programs").
				containsExactly(List.of(script, other));
		}
	}

	/**
	 * Verifies that a stub with an extension that Windows runs stands in for the programs of its name with any such
	 * extension, and for the script without one that a POSIX shell on Windows runs.
	 *
	 * @throws IOException if a fixture cannot be written
	 */
	@Test
	public void ignoresWindowsExtensions() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("stubbed-programs-")).toRealPath();
			write(root.resolve("stubs").resolve(TOOL + ".cmd"), "stub");
			Path script = write(root.resolve("tools").resolve(TOOL), "real");
			Path program = write(root.resolve("tools").resolve(TOOL + ".exe"), "real");
			write(root.resolve("tools").resolve(TOOL + ".txt"), "notes");

			requireThat(StubbedPrograms.find(root.resolve("stubs"), "claude", "claude", false, Platform.WINDOWS_X64,
				Map.of("Path", root.resolve("tools").toString())), "programs").
				containsExactly(List.of(script, program));
		}
	}
}
