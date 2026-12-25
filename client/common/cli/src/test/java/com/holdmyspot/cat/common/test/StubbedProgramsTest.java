package com.holdmyspot.cat.common.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.StubbedPrograms;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.secrets.StubbedProgramsAccess;
import com.holdmyspot.cat.common.secrets.StubbedProgramsSecrets;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.testng.SkipException;
import org.testng.annotations.DataProvider;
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
	 * Returns each form in which a script on Windows names a program by its absolute path, with the path that the form
	 * names.
	 *
	 * @return the script's text and the path
	 */
	@DataProvider
	public static Object[][] windowsPathForms()
	{
		return new Object[][]
		{
			// A drive letter with backslashes
			{"program=C:\\dir\\cat-fixture-tool\n", "C:/dir/cat-fixture-tool"},
			{"@\"C:\\cat-fixture-tool\" %*\r\n", "C:/cat-fixture-tool"},
			{"set X=C:\\Users\\RUNNER~1\\cat-fixture-tool\r\n", "C:/Users/RUNNER~1/cat-fixture-tool"},
			// A drive letter with forward slashes, also of a drive other than the current one
			{"exec C:/dir/cat-fixture-tool \"$@\"\n", "C:/dir/cat-fixture-tool"},
			{"exec q:/dir/cat-fixture-tool \"$@\"\n", "q:/dir/cat-fixture-tool"},
			// The form of Git Bash, whose first directory is the drive letter
			{"exec /c/dir/cat-fixture-tool \"$@\"\n", "C:/dir/cat-fixture-tool"},
			{"exec /c/cat-fixture-tool \"$@\"\n", "C:/cat-fixture-tool"},
			// Each of those forms with an extension that Windows runs, in any case
			{"C:\\dir\\cat-fixture-tool.exe %*\r\n", "C:/dir/cat-fixture-tool.exe"},
			{"exec C:/dir/CAT-Fixture-Tool.CMD\n", "C:/dir/CAT-Fixture-Tool.CMD"},
			{"exec /c/dir/cat-fixture-tool.bat\n", "C:/dir/cat-fixture-tool.bat"},
			// Each of those forms in quotes, with directories that hold spaces
			{"\"C:\\Program Files\\x\\cat-fixture-tool\" %*\r\n", "C:/Program Files/x/cat-fixture-tool"},
			{"set \"X=C:\\Program Files (x86)\\cat-fixture-tool.exe\"\r\n",
				"C:/Program Files (x86)/cat-fixture-tool.exe"},
			{"& 'D:/My Tools/cat-fixture-tool.ps1' @args\n", "D:/My Tools/cat-fixture-tool.ps1"},
			{"exec \"/c/Program Files/x/cat-fixture-tool\" \"$@\"\n", "C:/Program Files/x/cat-fixture-tool"},
			{"exec '/c/Program Files/cat-fixture-tool.exe'\n", "C:/Program Files/cat-fixture-tool.exe"},
			// A path after a command or another path, none of which is part of it
			{"sh -c \"/c/tools/env /c/dir/cat-fixture-tool\"\n", "C:/dir/cat-fixture-tool"},
			{"exec '/c/Program Files/nodejs/node' '/c/Program Files/x/cat-fixture-tool'\n",
				"C:/Program Files/x/cat-fixture-tool"},
			{"/usr/bin/env '/c/Program Files/x/cat-fixture-tool'\n", "C:/Program Files/x/cat-fixture-tool"},
			{"@('/c/Program Files/nodejs/node','/c/Program Files/x/cat-fixture-tool')\n",
				"C:/Program Files/x/cat-fixture-tool"},
			{"sh -c \"/c/tools/env '/c/Program Files/x/cat-fixture-tool'\"\n",
				"C:/Program Files/x/cat-fixture-tool"},
			{"sh -c \"/c/tools/env --exec='/c/Program Files/x/cat-fixture-tool'\"\n",
				"C:/Program Files/x/cat-fixture-tool"},
			// A directory whose name holds an apostrophe
			{"\"C:\\Users\\O'Brien\\cat-fixture-tool\" %*\r\n", "C:/Users/O'Brien/cat-fixture-tool"},
			{"set \"X=C:\\James' Files\\cat-fixture-tool.exe\"\r\n", "C:/James' Files/cat-fixture-tool.exe"}};
	}

	/**
	 * Returns texts of a Windows script that name no program of the tool's name by an absolute path.
	 *
	 * @return the texts
	 */
	@DataProvider
	public static Object[][] windowsOtherTexts()
	{
		return new Object[][]
		{
			// Paths relative to a directory or a drive's current directory
			{"tools\\cat-fixture-tool"}, {"tools/cat-fixture-tool"}, {".\\bin\\cat-fixture-tool"},
			{"C:cat-fixture-tool"}, {"$HOME/bin/cat-fixture-tool"}, {"${DIR}/bin/cat-fixture-tool"},
			{"%USERPROFILE%/bin/cat-fixture-tool"}, {"%dp0%/bin/cat-fixture-tool"}, {"~/bin/cat-fixture-tool"},
			// Paths to another file, or to a directory of the tool's name
			{"C:\\dir\\cat-fixture-tool-2"}, {"C:\\dir\\cat-fixture-tool.txt"}, {"C:\\dir\\cat-fixture-tool.exe.bak"},
			{"C:\\dir\\cat-fixture-tool\\data"}, {"/c/dir/cat-fixture-tool/data"}, {"C:\\dir\\my-cat-fixture-tool"},
			{"\"C:\\Program Files\\cat-fixture-tool\\data\""},
			// An address, and a switch of a command
			{"https://host/c/cat-fixture-tool"}, {"tasklist /cat-fixture-tool"}};
	}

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
		return find(root, "claude", executable, false, folders);
	}

	/**
	 * Returns the real programs of a stub directory, by the rules of the platform that runs the test. Only that
	 * platform's search path can name the fixtures' directories on every host: the colon that separates the directories
	 * of a Linux search path also ends the drive letter of a Windows directory.
	 *
	 * @param root         the fixture's root, whose {@code stubs} directory holds the stubs
	 * @param harness      the command name of the session's harness
	 * @param executable   the program that the session's harness starts from
	 * @param runsCommands {@code true} if the harness starts each command through its own program
	 * @param folders      the directories of the command search path
	 * @return the programs
	 * @throws IOException if a directory cannot be read
	 */
	private static List<Path> find(Path root, String harness, String executable, boolean runsCommands, Path... folders)
		throws IOException
	{
		Platform platform = Platform.current();
		String path = String.join(File.pathSeparator, List.of(folders).stream().map(Path::toString).toList());
		return StubbedPrograms.find(root.resolve("stubs"), harness, executable, runsCommands, platform,
			Map.of("PATH", path, platform.homeVariable(), root.resolve("home").toString()));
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
	 * Verifies that a program is left out when its file is also {@code env} although it is no shell, because a script
	 * that starts its interpreter through {@code env} would not run without that file.
	 *
	 * @throws IOException if a fixture cannot be written
	 */
	@Test
	public void leavesFileOfEnvOut() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("stubbed-programs-")).toRealPath();
			write(root.resolve("stubs").resolve(TOOL), "stub");
			Path box = write(root.resolve("tools/one-program"), "real");
			Files.createSymbolicLink(root.resolve("tools/env"), box);
			Files.createSymbolicLink(root.resolve("tools").resolve(TOOL), box);

			requireThat(find(root, root.resolve("tools")), "programs").isEmpty();
		}
	}

	/**
	 * Verifies that a stub is refused when its program is a link to a program that other command names run too, because
	 * denying that program would break those commands: a program that two command names link to, and a program that is
	 * a command of its own.
	 *
	 * @throws IOException if a fixture cannot be written
	 */
	@Test
	public void refusesLinkToSharedProgram() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("stubbed-programs-")).toRealPath();
			write(root.resolve("stubs").resolve(TOOL), "stub");
			Path shared = write(root.resolve("package/dispatcher"), "native\0");
			Path command = write(root.resolve("commands/cat-fixture-dispatcher"), "native\0");
			Files.createDirectories(root.resolve("linked"));
			Files.createSymbolicLink(root.resolve("linked").resolve(TOOL), shared);
			Files.createSymbolicLink(root.resolve("linked/cat-fixture-other"), shared);
			Files.createSymbolicLink(root.resolve("commands").resolve(TOOL), command);

			requireThat(refusal(root, root.resolve("linked")), "linked").contains("stub " + TOOL).
				contains(shared.toString()).contains("cat-fixture-other");
			requireThat(refusal(root, root.resolve("commands")), "commands").contains("stub " + TOOL).
				contains(command.toString()).contains("cat-fixture-dispatcher");
		}
	}

	/**
	 * Verifies that a stub under a known dispatcher's own name is refused when other command names link to the
	 * dispatcher, although the stub's program is no link, because a dispatcher picks what it does from the name that it
	 * is run by.
	 *
	 * @throws IOException if a fixture cannot be written
	 */
	@Test
	public void refusesDispatcherStubbedByItsName() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("stubbed-programs-")).toRealPath();
			write(root.resolve("stubs/rustup"), "stub");
			Path dispatcher = write(root.resolve("tools/rustup"), "native\0");
			Files.createSymbolicLink(root.resolve("tools/cargo"), dispatcher);

			requireThat(refusal(root, root.resolve("tools")), "message").contains("stub rustup").
				contains(dispatcher.toString()).contains("which also runs as cargo.");
		}
	}

	/**
	 * Verifies that each known dispatcher is refused under its own name when another command links to it, also when the
	 * dispatcher's file has an extension that Windows runs. The search follows the rules of Windows, which has no fixed
	 * directories of programs, so that the search for each dispatcher reads its fixture alone.
	 *
	 * @throws IOException if a fixture cannot be written
	 */
	@Test
	public void refusesEveryKnownDispatcher() throws IOException
	{
		// Each known dispatcher with one of the commands that it runs as
		Map<String, String> commandsByDispatcher = Map.of("rustup", "cargo", "snap", "lxc", "mise", "node", "asdf",
			"ruby", "busybox", "ls");
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path fixtures = cleanup.add(Files.createTempDirectory("stubbed-programs-")).toRealPath();
			for (Map.Entry<String, String> entry : commandsByDispatcher.entrySet())
			{
				String name = entry.getKey();
				String command = entry.getValue();
				Path root = fixtures.resolve(name);
				write(root.resolve("stubs").resolve(name + ".cmd"), "stub");
				Path dispatcher = write(root.resolve("tools").resolve(name + ".exe"), "native\0");
				Files.createSymbolicLink(root.resolve("tools").resolve(command + ".exe"), dispatcher);

				requireThat(windowsRefusal(root), "message").contains("stub " + name).contains(dispatcher.toString()).
					contains("which also runs as " + command + ".");
			}
		}
	}

	/**
	 * Returns the message with which a stub directory is refused by the rules of Windows.
	 *
	 * @param root the fixture's root, whose {@code stubs} directory holds the stubs and whose {@code tools} directory is
	 *             the command search path
	 * @return the message
	 * @throws AssertionError if the directory is not refused
	 */
	private static String windowsRefusal(Path root)
	{
		try
		{
			List<Path> programs = StubbedPrograms.find(root.resolve("stubs"), "claude", "claude", false,
				Platform.WINDOWS_X64, Map.of("Path", root.resolve("tools").toString()));
			throw new AssertionError("Not refused: " + programs);
		}
		catch (IOException e)
		{
			return e.getMessage();
		}
	}

	/**
	 * Verifies that a stub is accepted when its program, which is no link and no known dispatcher, also runs under a
	 * second name, as {@code make} does as {@code gmake} and {@code ssh} as {@code slogin}. The program is denied, so
	 * the session cannot run it by the second name either.
	 *
	 * @throws IOException if a fixture cannot be written
	 */
	@Test
	public void acceptsSecondNameOfPlainProgram() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("stubbed-programs-")).toRealPath();
			write(root.resolve("stubs/make"), "stub");
			write(root.resolve("stubs/ssh"), "stub");
			Path make = write(root.resolve("tools/make"), "native\0");
			Files.createSymbolicLink(root.resolve("tools/gmake"), make);
			Path ssh = write(root.resolve("tools/ssh"), "native\0");
			Files.createSymbolicLink(root.resolve("tools/slogin"), ssh);

			requireThat(find(root, root.resolve("tools")), "programs").contains(make).contains(ssh);
		}
	}

	/**
	 * Verifies that a command name that holds a stub's name counts as the stubbed command, so a stub is accepted when
	 * its program is a link to a program that only such names also run, as {@code awk} is beside {@code gawk} and
	 * {@code nawk}.
	 *
	 * @throws IOException if a fixture cannot be written
	 */
	@Test
	public void countsNameHoldingStubAsStubbed() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("stubbed-programs-")).toRealPath();
			write(root.resolve("stubs/awk"), "stub");
			Path target = write(root.resolve("tools/gawk"), "native\0");
			Path link = Files.createSymbolicLink(root.resolve("tools/awk"), target);
			Files.createSymbolicLink(root.resolve("tools/nawk"), target);

			requireThat(find(root, root.resolve("tools")), "programs").contains(link).contains(target);
		}
	}

	/**
	 * Returns why the real programs of a stub directory are refused.
	 *
	 * @param root    the fixture's root, whose {@code stubs} directory holds the stubs
	 * @param folders the directories of the command search path
	 * @return the message of the refusal
	 * @throws AssertionError if the directory is not refused
	 */
	private static String refusal(Path root, Path... folders)
	{
		try
		{
			List<Path> programs = find(root, folders);
			throw new AssertionError("Not refused: " + programs);
		}
		catch (IOException e)
		{
			return e.getMessage();
		}
	}

	/**
	 * Verifies that a link is not refused when its target serves only the stub's command: a program whose file has the
	 * version in its name and also an unversioned link, the script of a Node package, and a program that only stubbed
	 * names link to.
	 *
	 * @throws IOException if a fixture cannot be written
	 */
	@Test
	public void findsLinkToProgramOfOneCommand() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("stubbed-programs-")).toRealPath();
			write(root.resolve("stubs/cat-fixture-tool3"), "stub");
			write(root.resolve("stubs/cat-fixture-node"), "stub");
			write(root.resolve("stubs/cat-fixture-first"), "stub");
			write(root.resolve("stubs/cat-fixture-second"), "stub");
			Path bin = Files.createDirectories(root.resolve("bin"));
			Path versioned = write(bin.resolve("cat-fixture-tool3.13"), "native\0");
			Path major = Files.createSymbolicLink(bin.resolve("cat-fixture-tool3"), versioned.getFileName());
			Files.createSymbolicLink(bin.resolve("cat-fixture-tool"), major.getFileName());
			Path script = write(root.resolve("lib/node_modules/package/cli.js"), "#!/usr/bin/env node\n");
			Path node = Files.createSymbolicLink(bin.resolve("cat-fixture-node"), script);
			Path both = write(root.resolve("package/both"), "native\0");
			Path first = Files.createSymbolicLink(bin.resolve("cat-fixture-first"), both);
			Path second = Files.createSymbolicLink(bin.resolve("cat-fixture-second"), both);

			requireThat(find(root, bin), "programs").
				containsExactly(List.of(first, both, node, script, second, major, versioned));
		}
	}

	/**
	 * Verifies that the programs of a stub that holds the line that lets its real program run are left out, whatever
	 * the comment syntax around the line's text, also for a stub of the harness, while the program of a stub without the
	 * line is found.
	 *
	 * @throws IOException if a fixture cannot be written
	 */
	@Test
	public void leavesAllowedProgramOut() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("stubbed-programs-")).toRealPath();
			write(root.resolve("stubs").resolve(TOOL), "#!/bin/sh\n# cat:real-program-allowed\necho \"$*\"\n");
			write(root.resolve("stubs/claude"), "#!/usr/bin/env node\n// cat:real-program-allowed\n");
			write(root.resolve("stubs/cat-fixture-other"), "#!/bin/sh\n");
			write(root.resolve("tools").resolve(TOOL), "real");
			Path other = write(root.resolve("tools/cat-fixture-other"), "real");
			Path harness = write(root.resolve("elsewhere/claude-2"), "native\0");

			requireThat(find(root, harness.toString(), root.resolve("tools")), "programs").
				containsExactly(List.of(other));
		}
	}

	/**
	 * Verifies that a stub that lets its real program run does not refuse the directory although its program is a link
	 * to a program that other command names run too, while the program of a stub without the line beside it is found.
	 *
	 * @throws IOException if a fixture cannot be written
	 */
	@Test
	public void findsStubsBesideAllowedSharedLink() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("stubbed-programs-")).toRealPath();
			write(root.resolve("stubs").resolve(TOOL), "#!/bin/sh\n# cat:real-program-allowed\n");
			write(root.resolve("stubs/cat-fixture-plain"), "stub");
			Path shared = write(root.resolve("package/dispatcher"), "native\0");
			Files.createDirectories(root.resolve("linked"));
			Files.createSymbolicLink(root.resolve("linked").resolve(TOOL), shared);
			Files.createSymbolicLink(root.resolve("linked/cat-fixture-other"), shared);
			Path plain = write(root.resolve("linked/cat-fixture-plain"), "real");

			requireThat(find(root, root.resolve("linked")), "programs").containsExactly(List.of(plain));
		}
	}

	/**
	 * Verifies that the program of a name with several stubs is found unless every one of those stubs holds the line that
	 * lets it run.
	 *
	 * @throws IOException if a fixture cannot be written
	 */
	@Test
	public void allowsProgramOnlyIfEveryStubDoes() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("stubbed-programs-")).toRealPath();
			write(root.resolve("stubs").resolve(TOOL + ".cmd"), "@echo off\r\nrem cat:real-program-allowed\r\n");
			Path second = write(root.resolve("stubs").resolve(TOOL + ".bat"), "@echo off\r\n");
			Path program = write(root.resolve("tools").resolve(TOOL + ".exe"), "real");
			Map<String, String> environment = Map.of("Path", root.resolve("tools").toString());

			requireThat(StubbedPrograms.find(root.resolve("stubs"), "claude", "claude", false, Platform.WINDOWS_X64,
				environment), "oneStubHasLine").containsExactly(List.of(program));

			write(second, "@echo off\r\nrem cat:real-program-allowed\r\n");
			requireThat(StubbedPrograms.find(root.resolve("stubs"), "claude", "claude", false, Platform.WINDOWS_X64,
				environment), "everyStubHasLine").isEmpty();
		}
	}

	/**
	 * Verifies that the directory is refused when the program of a stub is also the one that another stub lets run,
	 * because the session can neither deny that file nor leave it readable and keep both promises.
	 *
	 * @throws IOException if a fixture cannot be written
	 */
	@Test
	public void refusesProgramThatAllowedStubRuns() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("stubbed-programs-")).toRealPath();
			write(root.resolve("stubs").resolve(TOOL), "stub");
			write(root.resolve("stubs/cat-fixture-alias"), "#!/bin/sh\n# cat:real-program-allowed\n");
			Path program = write(root.resolve("tools").resolve(TOOL), "native\0");
			Files.createSymbolicLink(root.resolve("tools/cat-fixture-alias"), program);

			requireThat(refusal(root, root.resolve("tools")), "message").contains("stub " + TOOL).
				contains(program.toString()).contains("stub cat-fixture-alias").contains("cat:real-program-allowed");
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
			// A script is read as one character for each byte, so a path beyond ASCII would not be found in it
			requireThat(root.toString(), "temporaryDirectory").matches("\\p{ASCII}*");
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
			Path launcher = write(root.resolve("tools").resolve(TOOL), "#!/bin/sh\nprogram=\"" + pnpm +
				"\"\nexec \"$program\" \"$@\"\n");

			requireThat(find(root, root.resolve("npm")), "npm").containsExactly(List.of(npm, npmProgram));
			requireThat(find(root, root.resolve("tools")), "launcher").
				containsExactly(List.of(launcher, pnpm, pnpmProgram));
		}
	}

	/**
	 * Verifies that a script on Windows names a program by its absolute path in each of the forms that Windows and Git
	 * Bash write, and names no other path of the tool's name.
	 *
	 * @param script the script's text
	 * @param path   the path that the script names
	 */
	@Test(dataProvider = "windowsPathForms")
	public void findsWindowsPathForm(String script, String path)
	{
		StubbedProgramsAccess access = StubbedProgramsSecrets.getStubbedProgramsAccess();

		requireThat(access.findNamedPaths(script, TOOL, Platform.WINDOWS_X64), "paths").
			withContext(script, "script").containsExactly(List.of(path));
	}

	/**
	 * Verifies that a text of a Windows script which is no absolute path to a program of the tool's name names none.
	 *
	 * @param script the script's text
	 */
	@Test(dataProvider = "windowsOtherTexts")
	public void leavesOtherWindowsTextOut(String script)
	{
		StubbedProgramsAccess access = StubbedProgramsSecrets.getStubbedProgramsAccess();

		requireThat(access.findNamedPaths(script, TOOL, Platform.WINDOWS_X64), "paths").
			withContext(script, "script").isEmpty();
	}

	/**
	 * Verifies that a script outside Windows names a program only by a path from the root directory without spaces,
	 * which is taken as it is written: a drive letter and backslashes mean nothing there.
	 */
	@Test
	public void keepsPathsOfOtherPlatforms()
	{
		String script = """
			exec /c/dir/cat-fixture-tool
			C:\\dir\\cat-fixture-tool
			"/opt/my tools/cat-fixture-tool"
			/opt/cat-fixture-tool.exe
			""";

		StubbedProgramsAccess access = StubbedProgramsSecrets.getStubbedProgramsAccess();

		requireThat(access.findNamedPaths(script, TOOL, Platform.LINUX_X64), "paths").
			withContext(script, "script").containsExactly(List.of("/c/dir/cat-fixture-tool"));
	}

	/**
	 * Verifies that the program is found behind a script on Windows that names it in quotes, without its extension or
	 * with a directory that holds a space. The paths are written with forward slashes, which every host can read.
	 *
	 * @throws IOException if a fixture cannot be written
	 */
	@Test
	public void findsProgramBehindWindowsScript() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("stubbed-programs-")).toRealPath();
			// A script is read as one character for each byte, so a path beyond ASCII would not be found in it
			requireThat(root.toString(), "temporaryDirectory").matches("\\p{ASCII}*");
			write(root.resolve("stubs").resolve(TOOL), "stub");
			Path unnamed = write(root.resolve("programs").resolve(TOOL + ".exe"), "native\0");
			Path spaced = write(root.resolve("Program Files").resolve(TOOL + ".cmd"), "native\0");
			String text = "exec \"" + root.resolve("programs").resolve(TOOL).toString().replace('\\', '/') + "\"\n\"" +
				spaced.toString().replace('\\', '/') + "\" %*\n";
			Path script = write(root.resolve("tools").resolve(TOOL), text);

			requireThat(StubbedPrograms.find(root.resolve("stubs"), "claude", "claude", false, Platform.WINDOWS_X64,
				Map.of("Path", root.resolve("tools").toString())), "programs").withContext(text, "script").
				containsExactly(List.of(script, unnamed, spaced));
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

			requireThat(find(root, TOOL, script.toString(), true, root.resolve("first"), root.resolve("second")),
				"programs").containsExactly(List.of(script, other));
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

	/**
	 * Verifies that the command names of a directory's stubs are those that the search for real programs stands in for:
	 * each name once, without an extension that Windows runs by the rules of Windows and with it by other rules, and
	 * none for a directory inside the stub directory.
	 *
	 * @throws IOException if a fixture cannot be written
	 */
	@Test
	public void namesStubbedCommands() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path stubs = cleanup.add(Files.createTempDirectory("stubbed-programs-")).toRealPath();
			for (String file : List.of("Find.CMD", "find.exe", "grep", "my tool.sh"))
				write(stubs.resolve(file), "stub");
			write(stubs.resolve("data/sed"), "data");

			requireThat(StubbedPrograms.commandNames(stubs, Platform.WINDOWS_X64), "windows").
				isEqualTo(List.of("find", "grep", "my tool.sh"));
			requireThat(StubbedPrograms.commandNames(stubs, Platform.LINUX_X64), "linux").
				isEqualTo(List.of("Find.CMD", "find.exe", "grep", "my tool.sh"));
		}
	}
}
