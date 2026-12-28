package com.holdmyspot.cat.claude.runner.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static org.testng.Assert.expectThrows;

import com.holdmyspot.cat.claude.runner.ClaudeRunnerCli;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.PortableFiles;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.TestJvmScope;
import com.holdmyspot.cat.common.runner.policy.SessionRefusedException;
import java.io.File;
import java.io.IOException;
import java.io.StringReader;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import tools.jackson.databind.json.JsonMapper;

/**
 * Tests the checks that {@link ClaudeRunnerCli} makes, for a launch under a sandboxed requesting session, of the
 * programs that Claude Code runs outside every sandbox for the session's {@code apiKeyHelper}. No test runs a helper:
 * a launch that passes the checks ends when it asks for a capacity slot.
 */
public final class ClaudeKeyHelperCheckTest
{
	/**
	 * Writes the fixtures' settings files.
	 */
	private static final JsonMapper JSON = JsonMapper.builder().build();
	/**
	 * The failure with which a launch that passed the checks ends.
	 */
	private static final String CAPACITY_REQUESTED = "Capacity requested";

	/**
	 * Creates the test.
	 */
	public ClaudeKeyHelperCheckTest()
	{
	}

	/**
	 * Returns each program that the helper that CAT writes runs, with the credential whose helper runs it.
	 *
	 * @return the program's name, and whether a token selects the helper that prints the session's key file
	 */
	@DataProvider
	public static Object[][] wrapperPrograms()
	{
		return new Object[][]{{"env", false}, {"sh", false}, {"cat", true}};
	}

	/**
	 * Verifies that a launch is refused when the requesting session's commands may change an {@code env}, {@code sh} or
	 * {@code cat} that the helper that CAT writes would run.
	 *
	 * @param name  the program's name
	 * @param token whether a token selects the helper that prints the session's key file
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(dataProvider = "wrapperPrograms")
	public void keyHelperNamesCheckedPrograms(String name, boolean token) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Folders folders = Folders.create(cleanup, jvm);
			if (token)
				SourceHomes.catCredential(folders.home(), SourceHomes.SETUP_TOKEN);
			else
				useHelper(folders.home(), "printf key");
			Path changeable = ClaudeRunnerCliTest.installProgram(folders.written(), name);
			Path onPath = folders.programs().resolve(changeable.getFileName());
			Files.delete(onPath);
			Files.createSymbolicLink(onPath, changeable);

			SessionRefusedException refusal = refusal(jvm, folders, folders.environment(), List.of(folders.written()));

			// The message names the path on PATH, whose link leads into the folder that the commands may write
			requireThat(refusal.getMessage(), "message").contains(onPath.toString());
		}
	}

	/**
	 * Verifies that a launch is refused when the helper's {@code PATH} names a folder by a relative path, under which a
	 * bare program name could lead to a file of the session's project.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void refusesKeyHelperOnRelativePath() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Folders folders = Folders.create(cleanup, jvm);
			useHelper(folders.home(), "printf key");
			Map<String, String> environment = folders.environment();
			environment.put("PATH", folders.programs() + File.pathSeparator + ".");

			SessionRefusedException refusal = refusal(jvm, folders, environment, List.of(folders.written()));

			requireThat(refusal.getMessage(), "message").contains("PATH names . by a relative path");
		}
	}

	/**
	 * Verifies that a launch is refused when the helper's {@code PATH} names a folder that the requesting session's
	 * commands may write, into which they could put a program that the helper names.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void refusesKeyHelperInWritablePathFolder() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Folders folders = Folders.create(cleanup, jvm);
			useHelper(folders.home(), "printf key");
			Path changeable = Files.createDirectories(folders.written().resolve("bin"));
			Map<String, String> environment = folders.environment();
			environment.put("PATH", folders.programs() + File.pathSeparator + changeable);

			SessionRefusedException refusal = refusal(jvm, folders, environment, List.of(folders.written()));

			requireThat(refusal.getMessage(), "message").contains(changeable.toString());
		}
	}

	/**
	 * Returns the ways in which the requesting session's commands may change the program that a bare name leads to.
	 *
	 * @return whether {@code PATH} leads to the changeable file through a link
	 */
	@DataProvider
	public static Object[][] changeablePrograms()
	{
		return new Object[][]{{false}, {true}};
	}

	/**
	 * Verifies that a launch that names a source home is refused when the requesting session's commands may change the
	 * file that a bare program name of its helper leads to, directly or through a link.
	 *
	 * @param linked whether {@code PATH} leads to the changeable file through a link
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(dataProvider = "changeablePrograms")
	public void refusesChangeableKeyHelperProgram(boolean linked) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Folders folders = Folders.create(cleanup, jvm);
			Path named = SourceHomes.create(folders.root(), "named");
			useHelper(named, "print-key");
			Path onPath;
			Path writable;
			if (linked)
			{
				Path target = ClaudeRunnerCliTest.installProgram(folders.written(), "print-key");
				onPath = Files.createSymbolicLink(folders.programs().resolve(target.getFileName()), target);
				writable = folders.written();
			}
			else
			{
				onPath = ClaudeRunnerCliTest.installProgram(folders.programs(), "print-key");
				writable = onPath;
			}

			SessionRefusedException refusal = refusal(jvm, folders, folders.environment(), List.of(writable),
				"--home", named.toString());

			requireThat(refusal.getMessage(), "message").contains(onPath.toString());
		}
	}

	/**
	 * Returns whether a folder that {@code PATH} names later already holds the program that a bare name names.
	 *
	 * @return whether the program exists
	 */
	@DataProvider
	public static Object[][] laterPrograms()
	{
		return new Object[][]{{false}, {true}};
	}

	/**
	 * Verifies that a launch is refused when the requesting session's commands may create a file under a bare program
	 * name of its helper in a folder that {@code PATH} names, ahead of any program of that name in a later folder.
	 *
	 * @param exists whether a later folder holds a program of the name
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(dataProvider = "laterPrograms")
	public void refusesKeyHelperProgramThatMayAppear(boolean exists) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Folders folders = Folders.create(cleanup, jvm);
			useHelper(folders.home(), "print-key");
			Path earlier = Files.createDirectories(folders.root().resolve("earlier"));
			if (exists)
				ClaudeRunnerCliTest.installProgram(folders.programs(), "print-key");
			Path creatable = earlier.resolve("print-key");
			Map<String, String> environment = folders.environment();
			environment.put("PATH", earlier + File.pathSeparator + folders.programs());

			SessionRefusedException refusal = refusal(jvm, folders, environment, List.of(creatable));

			requireThat(refusal.getMessage(), "message").contains(creatable.toString());
		}
	}

	/**
	 * Returns how a helper's command can name a program by its path.
	 *
	 * @return whether the command names the program by a path under {@code ~/}
	 */
	@DataProvider
	public static Object[][] programPaths()
	{
		return new Object[][]{{false}, {true}};
	}

	/**
	 * Verifies that a launch that takes the default source home is refused when the requesting session's commands may
	 * change a program that the helper names by its path.
	 *
	 * @param underHome whether the command names the program by a path under {@code ~/}
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(dataProvider = "programPaths")
	public void checksKeyHelperOfDefaultHome(boolean underHome) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Folders folders = Folders.create(cleanup, jvm);
			Path writable = folders.written();
			if (underHome)
				writable = Files.createDirectories(folders.home().resolve("bin"));
			Path program = installOwnedProgram(writable, "print-key");
			String word = word(program);
			if (underHome)
				word = "~/bin/" + program.getFileName();
			useHelper(folders.home(), word);

			SessionRefusedException refusal = refusal(jvm, folders, folders.environment(), List.of(writable));

			requireThat(refusal.getMessage(), "message").contains(program.toString());
		}
	}

	/**
	 * Verifies that a launch is refused when the helper names by its path a program that does not exist and that the
	 * requesting session's commands could create.
	 *
	 * @param underHome whether the command names the program by a path under {@code ~/}
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(dataProvider = "programPaths")
	public void refusesMissingKeyHelperProgram(boolean underHome) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Folders folders = Folders.create(cleanup, jvm);
			Path writable = folders.written();
			if (underHome)
				writable = Files.createDirectories(folders.home().resolve("bin"));
			Path missing = writable.resolve("missing");
			String word = word(missing);
			if (underHome)
				word = "~/bin/missing";
			useHelper(folders.home(), word);

			SessionRefusedException refusal = refusal(jvm, folders, folders.environment(), List.of(writable));

			requireThat(refusal.getMessage(), "message").contains(missing.toString());
		}
	}

	/**
	 * Returns program words that name a file relative to the folder in which the helper runs.
	 *
	 * @return the words
	 */
	@DataProvider
	public static Object[][] relativeWords()
	{
		return new Object[][]{{"bin/print-key"}, {"./print-key"}};
	}

	/**
	 * Verifies that a launch under a sandboxed requesting session is refused when its helper runs a program by a path
	 * relative to the session's project, naming the settings file and the word.
	 *
	 * @param word the program word
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(dataProvider = "relativeWords")
	public void refusesKeyHelperRelativeToProject(String word) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Folders folders = Folders.create(cleanup, jvm);
			useHelper(folders.home(), word + " --key");

			SessionRefusedException refusal = refusal(jvm, folders, folders.environment(), List.of(folders.written()));

			requireThat(refusal.getMessage(), "message").isEqualTo("CAT does not start the session: the apiKeyHelper " +
				"of " + folders.home().resolve(".claude/settings.json") + " runs " + word + ", a path relative to the " +
				"session's project, which the requesting session's commands may change. Name the program by its " +
				"absolute path or a path under ~/, then start the session again.");
		}
	}

	/**
	 * Returns helper commands whose program that the requesting session may change is not the command's first word.
	 *
	 * @return each command, with {@code %s} in place of the program
	 */
	@DataProvider
	public static Object[][] commandsWithLaterProgram()
	{
		return new Object[][]{{"true|%s"}, {"true | %s"}, {"true || %s"}, {"true&%s"}, {"true && %s"}, {"true;%s"},
			{"true\n%s"}, {"KEY=1 OTHER='a b' %s"}, {"true && KEY=1 %s"}, {"(%s)"}, {"2>/dev/null %s"}};
	}

	/**
	 * Verifies that each program of a helper's command is checked: one after an operator that joins commands, after a
	 * variable assignment, in a subshell or after a redirection.
	 *
	 * @param command the command, with {@code %s} in place of the program
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(dataProvider = "commandsWithLaterProgram")
	public void refusesKeyHelperProgramAfterOperator(String command) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Folders folders = Folders.create(cleanup, jvm);
			Path program = installOwnedProgram(folders.written(), "print-key");
			useHelper(folders.home(), command.formatted(word(program)));

			SessionRefusedException refusal = refusal(jvm, folders, folders.environment(), List.of(folders.written()));

			requireThat(refusal.getMessage(), "message").contains(program.toString());
		}
	}

	/**
	 * Returns the credentials of a default source home, each with the folder of the home that holds it.
	 *
	 * @return whether the credential is a token, and the folder
	 */
	@DataProvider
	public static Object[][] credentialFolders()
	{
		return new Object[][]{{false, ".claude"}, {true, ".cat"}};
	}

	/**
	 * Verifies that a launch whose helper runs only programs that the requesting session's commands may not change goes
	 * on, although they may write the file of the default source home that holds its credential, which the checks of the
	 * helper's programs leave alone.
	 *
	 * @param token  whether the credential is a token in CAT's credential file rather than a helper in the settings
	 * @param folder the folder of the source home that holds the credential
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(dataProvider = "credentialFolders")
	public void startsKeyHelperOnTrustedPath(boolean token, String folder) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Folders folders = Folders.create(cleanup, jvm);
			ClaudeRunnerCliTest.installProgram(folders.programs(), "print-key");
			Path bin = Files.createDirectories(folders.home().resolve("bin"));
			Path underHome = installOwnedProgram(bin, "print-key");
			if (token)
				SourceHomes.catCredential(folders.home(), SourceHomes.SETUP_TOKEN);
			else
				useHelper(folders.home(), "print-key | cat ~/key && ~/bin/" + underHome.getFileName() + "; true");
			List<Path> writable = List.of(folders.written(), folders.home().resolve(folder));

			requireReachesCapacity(jvm, folders, folders.environment(), writable);
		}
	}

	/**
	 * Verifies that a launch with no sandboxed requesting session goes on with a helper that names a program relative to
	 * the project and a {@code PATH} that names a folder by a relative path.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void startsUnsandboxedLaunchWithKeyHelper() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Folders folders = Folders.create(cleanup, jvm);
			useHelper(folders.home(), "./print-key | print-key");
			Map<String, String> environment = folders.environment();
			environment.put("PATH", folders.programs() + File.pathSeparator + ".");

			requireReachesCapacity(jvm, folders, environment, List.of());
		}
	}

	/**
	 * Writes a stand-in for a program that a helper names by its path, which only its owner may read: the runner also
	 * checks each such file as one that may hold a secret, and that check must pass for the launch to reach the checks
	 * of the helper's programs.
	 *
	 * @param folder the folder
	 * @param name   the program's name
	 * @return the program's path
	 * @throws IOException if the program cannot be written
	 */
	private static Path installOwnedProgram(Path folder, String name) throws IOException
	{
		Path program = ClaudeRunnerCliTest.installProgram(folder, name);
		PortableFiles.setMode(program, PosixFilePermissions.fromString("rwx------"));
		return program;
	}

	/**
	 * Sets a source home's {@code apiKeyHelper}.
	 *
	 * @param home    the source home
	 * @param command the helper's command
	 * @throws IOException if the settings cannot be written
	 */
	private static void useHelper(Path home, String command) throws IOException
	{
		SourceHomes.settings(home, """
			{"apiKeyHelper": %s}
			""".formatted(JSON.writeValueAsString(command)));
	}

	/**
	 * Returns a path as a word of a helper's command, which a POSIX shell reads.
	 *
	 * @param path the path
	 * @return the path with {@code /} as its separator
	 */
	private static String word(Path path)
	{
		return path.toString().replace('\\', '/');
	}

	/**
	 * Runs a launch that must be refused before it asks for a capacity slot.
	 *
	 * @param jvm              the launch's process scope
	 * @param folders          the launch's folders
	 * @param environment      the runner's environment
	 * @param parentWriteRoots the folders and files that the requesting session's commands may write, or an empty list if
	 *                         it has no sandbox
	 * @param options          the launch's further options
	 * @return the refusal
	 * @throws IOException if the fixture cannot be written
	 */
	private static SessionRefusedException refusal(TestJvmScope jvm, Folders folders, Map<String, String> environment,
		List<Path> parentWriteRoots, String... options) throws IOException
	{
		String[] args = folders.arguments(parentWriteRoots, options);
		return expectThrows(SessionRefusedException.class, () -> serve(jvm, args, environment));
	}

	/**
	 * Requires a launch to pass every check and ask for a capacity slot.
	 *
	 * @param jvm              the launch's process scope
	 * @param folders          the launch's folders
	 * @param environment      the runner's environment
	 * @param parentWriteRoots the folders and files that the requesting session's commands may write, or an empty list if
	 *                         it has no sandbox
	 * @throws IOException if the fixture cannot be written
	 */
	private static void requireReachesCapacity(TestJvmScope jvm, Folders folders, Map<String, String> environment,
		List<Path> parentWriteRoots) throws IOException
	{
		String[] args = folders.arguments(parentWriteRoots);
		IllegalStateException reached = expectThrows(IllegalStateException.class,
			() -> serve(jvm, args, environment));
		requireThat(reached.getMessage(), "message").isEqualTo(CAPACITY_REQUESTED);
	}

	/**
	 * Runs a launch whose capacity slot cannot be taken.
	 *
	 * @param jvm         the launch's process scope
	 * @param args        the launch's arguments
	 * @param environment the runner's environment
	 * @throws IOException if the launch fails
	 */
	private static void serve(TestJvmScope jvm, String[] args, Map<String, String> environment) throws IOException
	{
		ClaudeRunnerCli.serve(jvm, args, new StringReader(""), new StringWriter(), environment, _ ->
		{
			throw new IllegalStateException(CAPACITY_REQUESTED);
		});
	}

	/**
	 * The folders of one test's launch.
	 *
	 * @param root     the test's directory
	 * @param home     the runner's home folder, which is the default source home
	 * @param programs the folder that {@code PATH} names, which holds stand-ins for {@code claude}, {@code env},
	 *                 {@code sh} and {@code cat}
	 * @param written  a folder that the requesting session's commands may write
	 */
	private record Folders(Path root, Path home, Path programs, Path written)
	{
		/**
		 * Creates the folders.
		 *
		 * @param cleanup removes the test's directory
		 * @param jvm     the test's process scope
		 * @return the folders
		 * @throws IOException if a folder or a program cannot be written
		 */
		private static Folders create(TemporaryDirectories cleanup, TestJvmScope jvm) throws IOException
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "key-helper-")).toRealPath();
			Path programs = Files.createDirectories(root.resolve("programs"));
			for (String name : List.of("claude", "env", "sh", "cat"))
				ClaudeRunnerCliTest.installProgram(programs, name);
			return new Folders(root, SourceHomes.create(root, "runner-home"), programs,
				Files.createDirectories(root.resolve("written")));
		}

		/**
		 * Returns the runner's environment.
		 *
		 * @return the variables, which the caller may change
		 */
		private Map<String, String> environment()
		{
			return new HashMap<>(Map.of("PATH", programs.toString(), Platform.current().homeVariable(), home.toString()));
		}

		/**
		 * Returns a launch's arguments.
		 *
		 * @param parentWriteRoots the folders and files that the requesting session's commands may write, or an empty list
		 *                         if it has no sandbox
		 * @param options          the launch's further options
		 * @return the arguments
		 * @throws IOException if the policy bound cannot be written
		 */
		private String[] arguments(List<Path> parentWriteRoots, String... options) throws IOException
		{
			List<String> arguments = new ArrayList<>(List.of("--artifact", root.resolve("artifact").toString(),
				"--project", root.resolve("project").toString(), "--results", root.resolve("results").toString(), "--model",
				"sonnet", "--effort", "low", "--policy-bound",
				ClaudeRunnerCliTest.policyBound(root, parentWriteRoots).toString()));
			arguments.addAll(List.of(options));
			return ClaudeRunnerCliTest.withDigests(arguments.toArray(String[]::new));
		}
	}
}
