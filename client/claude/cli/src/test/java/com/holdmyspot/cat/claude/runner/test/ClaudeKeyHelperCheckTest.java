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
import java.io.PrintWriter;
import java.io.StringReader;
import java.io.StringWriter;
import java.io.Writer;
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
 * Tests the checks that {@link ClaudeRunnerCli} makes of the programs and files of the session's
 * {@code apiKeyHelper}, which Claude Code runs outside every sandbox: the form of the command and the files that it
 * names for a launch under a sandboxed requesting session, and relative paths for every launch. No test runs a
 * helper: a launch that passes the checks ends when it asks for a capacity slot.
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
	 * How a refusal of a helper's command tells the user to recover. A user who moves a command into a script passes it
	 * each file that holds a secret, because CAT checks no file that only a script names.
	 */
	private static final String SCRIPT_RECOVERY = "Move the logic into one script file, name that file by its absolute " +
		"path, and pass it each file that holds a secret as an argument";
	/**
	 * What a refusal says of a program that CAT does not approve.
	 */
	private static final String NOT_APPROVED =
		", which is neither an approved program nor a script file named by its absolute path";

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
				useHelper(folders.home(), "cat key");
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
	 * Returns whether the requesting session is sandboxed.
	 *
	 * @return each answer
	 */
	@DataProvider
	public static Object[][] requesterSandboxes()
	{
		return new Object[][]{{false}, {true}};
	}

	/**
	 * Returns whether the requesting session is sandboxed, with whether a token selects the helper that prints the
	 * session's key file.
	 *
	 * @return each combination
	 */
	@DataProvider
	public static Object[][] relativePathLaunches()
	{
		return new Object[][]{{false, false}, {true, false}, {false, true}, {true, true}};
	}

	/**
	 * Verifies that every launch is refused when the helper's {@code PATH} names a folder by a relative path, under
	 * which a bare program name could lead to a file of the session's project.
	 *
	 * @param sandboxed whether the requesting session is sandboxed
	 * @param token     whether a token selects the helper that prints the session's key file
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(dataProvider = "relativePathLaunches")
	public void refusesKeyHelperOnRelativePath(boolean sandboxed, boolean token) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Folders folders = Folders.create(cleanup, jvm);
			if (token)
				SourceHomes.catCredential(folders.home(), SourceHomes.SETUP_TOKEN);
			else
				useHelper(folders.home(), "print-key");
			ClaudeRunnerCliTest.installProgram(folders.programs(), "print-key");
			Map<String, String> environment = folders.environment();
			environment.put("PATH", folders.programs() + File.pathSeparator + ".");

			SessionRefusedException refusal = refusal(jvm, folders, environment, folders.writable(sandboxed));

			requireThat(refusal.getMessage(), "message").contains("PATH names . by a relative path").
				contains(folders.settings().toString());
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
			useHelper(folders.home(), "cat key");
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
			Path program = ClaudeRunnerCliTest.installProgram(writable, "print-key");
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
			approve(folders.home(), "missing");
			String word = word(missing);
			if (underHome)
				word = "~/bin/missing";
			useHelper(folders.home(), word);

			SessionRefusedException refusal = refusal(jvm, folders, folders.environment(), List.of(writable));

			requireThat(refusal.getMessage(), "message").contains(missing.toString());
		}
	}

	/**
	 * Returns program words that name a file relative to the folder in which the helper runs, each with and without a
	 * sandbox around the requesting session.
	 *
	 * @return each word, and whether the requesting session is sandboxed
	 */
	@DataProvider
	public static Object[][] relativeWords()
	{
		return new Object[][]{{"bin/print-key", false}, {"bin/print-key", true}, {"./print-key", false},
			{"./print-key", true}};
	}

	/**
	 * Verifies that every launch is refused when its helper runs a program by a path relative to the session's
	 * project, naming the settings file, the word and how to recover.
	 *
	 * @param word      the program word
	 * @param sandboxed whether the requesting session is sandboxed
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(dataProvider = "relativeWords")
	public void refusesKeyHelperRelativeToProject(String word, boolean sandboxed) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Folders folders = Folders.create(cleanup, jvm);
			useHelper(folders.home(), word + " --key");

			SessionRefusedException refusal = refusal(jvm, folders, folders.environment(),
				folders.writable(sandboxed));

			requireThat(refusal.getMessage(), "message").contains(folders.settings().toString()).
				contains(" runs " + word + ", a path relative to").contains(SCRIPT_RECOVERY);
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
			{"true\n%s"}, {"KEY=1 OTHER='a b' %s"}, {"true && KEY=1 %s"}, {"(%s)"}, {"2>/dev/null %s"},
			{"if %s; then true; fi"}, {"if true; then %s; fi"}, {"for i in 1; do %s; done"}, {"! %s"}, {"{ %s; }"},
			// After a here-document, and on the line that starts one
			{"cat <<EOF\nbody\nEOF\n%s"}, {"cat <<EOF && %s\nbody\nEOF"},
			// A here-document that no line ends is read as commands
			{"cat <<EOF\n%s"},
			// A here-document that a shell reads as its script holds commands
			{"sh <<EOF\n%s\nEOF"}, {"env sh <<EOF\n%s\nEOF"}, {"bash -s arg <<EOF\n%s\nEOF"}, {"cat <<EOF | sh\n%s\nEOF"},
			{"sh -c sh <<EOF\n%s\nEOF"}, {". /dev/stdin <<EOF\n%s\nEOF"}, {"sh /dev/stdin <<EOF\n%s\nEOF"},
			// The commands of a case command, and what follows it
			{"case x in a) %s ;; esac"}, {"case x in a) true;; (b) %s;; esac"}, {"case x in a) true\n;;\nesac\n%s"},
			{"case x in a) true;; esac; %s"}, {"case x in a) case y in b) true;; esac;; c) %s;; esac"}};
	}

	/**
	 * Verifies that a relative path of each program of a helper's command is refused: one after an operator that joins
	 * commands, after a variable assignment, in a subshell, after a redirection, after a word of a compound command,
	 * in or after a {@code case} command, after a here-document, and in a here-document that a shell reads as its
	 * script.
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
			useHelper(folders.home(), command.formatted("./print-key"));

			SessionRefusedException refusal = refusal(jvm, folders, folders.environment(), List.of());

			requireThat(refusal.getMessage(), "message").contains(" runs ./print-key, a path relative to");
		}
	}

	/**
	 * Returns helper commands that run a program through a word of the shell, or through {@code time}, which starts
	 * it.
	 *
	 * @return each command, with {@code %s} in place of the program
	 */
	@DataProvider
	public static Object[][] wrappedPrograms()
	{
		return new Object[][]{{"exec %s"}, {"exec -a name %s"}, {"exec -cl %s"}, {"command %s"}, {"command -p %s"},
			{"command -- %s"}, {"time %s"}, {"time -p %s"}, {"time -o /dev/null %s"}, {". %s"}, {"source %s"},
			{"true && exec %s"}, {"exec command %s"}, {"if true; then exec %s; fi"}};
	}

	/**
	 * Verifies that a relative path of the program or script named after {@code exec}, {@code command}, {@code time},
	 * {@code .} or {@code source} is refused, past the options of those words.
	 *
	 * @param command the command, with {@code %s} in place of the program
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(dataProvider = "wrappedPrograms")
	public void refusesKeyHelperProgramAfterWrapper(String command) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Folders folders = Folders.create(cleanup, jvm);
			useHelper(folders.home(), command.formatted("./print-key"));

			SessionRefusedException refusal = refusal(jvm, folders, folders.environment(), List.of());

			requireThat(refusal.getMessage(), "message").contains(" runs ./print-key, a path relative to");
		}
	}

	/**
	 * Returns helper commands that run, through another word, a program by a path relative to the session's project.
	 *
	 * @return each command, with the relative path that it runs
	 */
	@DataProvider
	public static Object[][] wrappedRelativePrograms()
	{
		return new Object[][]{{"exec ./print-key", "./print-key"}, {"command bin/print-key", "bin/print-key"},
			{"time ./print-key", "./print-key"}, {". ./env.sh", "./env.sh"}, {"source bin/env", "bin/env"}};
	}

	/**
	 * Verifies that a relative path named after {@code exec}, {@code command}, {@code time}, {@code .} or
	 * {@code source} is refused.
	 *
	 * @param command the command
	 * @param word    the relative path that the command runs
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(dataProvider = "wrappedRelativePrograms")
	public void refusesRelativeProgramAfterWrapper(String command, String word) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Folders folders = Folders.create(cleanup, jvm);
			useHelper(folders.home(), command);

			SessionRefusedException refusal = refusal(jvm, folders, folders.environment(), List.of());

			requireThat(refusal.getMessage(), "message").contains(" runs " + word + ", a path relative to");
		}
	}

	/**
	 * Returns helper commands in which zsh reads the commands of {@code env.sh} with {@code source}.
	 *
	 * @return the commands
	 */
	@DataProvider
	public static Object[][] zshSourcedNames()
	{
		return new Object[][]{{"zsh -c 'source env.sh'"}, {"env zsh -c 'true && source env.sh'"},
			{"zsh <<EOF\nsource env.sh\nEOF"}, {"bash -c zsh <<EOF\nsource env.sh\nEOF"},
			{"bash <<A\nzsh <<B\nsource env.sh\nB\nA"}};
	}

	/**
	 * Verifies that {@code source} of a bare name in zsh code is refused even when a folder of {@code PATH} holds the
	 * name, because zsh reads the file of that name in the session's project first.
	 *
	 * @param command the command
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(dataProvider = "zshSourcedNames")
	public void refusesNameThatZshSources(String command) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Folders folders = Folders.create(cleanup, jvm);
			useHelper(folders.home(), command);
			Files.writeString(folders.programs().resolve("env.sh"), "true\n");

			SessionRefusedException refusal = refusal(jvm, folders, folders.environment(), List.of());

			requireThat(refusal.getMessage(), "message").contains(" runs env.sh, a path relative to");
		}
	}

	/**
	 * Returns helper commands that have an interpreter run a script that the requesting session's commands may change.
	 *
	 * @return each command, with {@code %1$s} in place of the script and {@code %2$s} in place of the path of
	 *         {@code env}
	 */
	@DataProvider
	public static Object[][] interpretedScripts()
	{
		return new Object[][]{{"sh %s"}, {"bash %s"}, {"dash %s"}, {"zsh %s"}, {"python %s"}, {"python3 %s"},
			{"node %s"}, {"perl %s"}, {"ruby %s"}, {"bash.exe %s"}, {"sh -eu %s"}, {"sh -- %s"},
			{"bash -o pipefail %s"}, {"bash --rcfile /dev/null %s"}, {"python3 -W ignore -u %s"},
			{"python3 -Wignore %s"}, {"node -r dotenv/config %s"}, {"node --require dotenv/config %s"},
			{"perl -I lib -w %s"}, {"ruby -I lib %s"}, {"env %s"}, {"env -i KEY=1 %s"}, {"env -u HOME %s"},
			{"env -- %s"}, {"env python3 %s"}, {"env -S 'python3 -u' %s"}, {"%2$s python3 %1$s"}, {"exec python3 %s"},
			{"sh -c %s"}, {"bash -c 'true && %s'"}, {"sh -ec 'exec %s'"}, {"bash -lc %s"}, {"env sh -c %s"}};
	}

	/**
	 * Verifies that a relative path of the script that an interpreter runs is refused, past the interpreter's options,
	 * and so is one of the program that {@code env} runs and of each program of the inline code of a shell.
	 *
	 * @param command the command, with {@code %1$s} in place of the script and {@code %2$s} in place of the path of
	 *                {@code env}
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(dataProvider = "interpretedScripts")
	public void refusesChangeableKeyHelperScript(String command) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Folders folders = Folders.create(cleanup, jvm);
			Path env = ClaudeRunnerCliTest.installProgram(folders.programs(), "env");
			useHelper(folders.home(), command.formatted("./helper-script", word(env)));

			SessionRefusedException refusal = refusal(jvm, folders, folders.environment(), List.of());

			requireThat(refusal.getMessage(), "message").contains(" runs ./helper-script, a path relative to");
		}
	}

	/**
	 * Returns helper commands that have an interpreter run a script, or the inline code of a shell run a program, by a
	 * path relative to the session's project.
	 *
	 * @return each command, with the relative path that it runs
	 */
	@DataProvider
	public static Object[][] relativeScripts()
	{
		return new Object[][]{{"python3 gen.py", "gen.py"}, {"sh ./key.sh", "./key.sh"}, {"node key.js", "key.js"},
			{"env python3 gen.py", "gen.py"}, {"sh -c './print-key'", "./print-key"},
			{"bash -c 'exec ./print-key'", "./print-key"}, {"eval ./print-key", "./print-key"},
			{"nohup ./print-key", "./print-key"}, {"timeout 5 ./print-key", "./print-key"},
			{"python3.12 gen.py", "gen.py"}, {"php gen.php", "gen.php"}, {"ksh x.sh", "x.sh"},
			{"awk -f x.awk", "x.awk"}, {"sh < ./key.sh", "./key.sh"}};
	}

	/**
	 * Verifies that a relative path of a script, or of a program in the inline code of a shell, is refused.
	 *
	 * @param command the command
	 * @param word    the relative path that the command runs
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(dataProvider = "relativeScripts")
	public void refusesRelativeKeyHelperScript(String command, String word) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Folders folders = Folders.create(cleanup, jvm);
			useHelper(folders.home(), command);

			SessionRefusedException refusal = refusal(jvm, folders, folders.environment(), List.of());

			requireThat(refusal.getMessage(), "message").contains(" runs " + word + ", a path relative to");
		}
	}

	/**
	 * Returns helper commands whose words that look like relative paths name no file that runs.
	 *
	 * @return the commands
	 */
	@DataProvider
	public static Object[][] commandsWithoutScript()
	{
		return new Object[][]{
			// Inline code of an interpreter other than a shell, and its arguments, are left unchecked
			{"python3 -c 'pass' ./x"}, {"perl -e 'print 1' ./x"}, {"node -e x ./y"}, {"ruby -e x ./y"},
			{"python3 -W ignore -c pass"}, {"node --require dotenv/config -e 1"},
			// A module, standard input or an argument of inline code is no script file
			{"python3 -m keyring get service name"}, {"python3 - a ./b"}, {"sh -c true ./name"}, {"bash -s ./arg"},
			// Options that take a word, and options or assignments after which nothing runs
			{"sh -o errexit -c true"}, {"bash -o pipefail -c true"}, {"env"}, {"env KEY=./x"}, {"python3 -V"},
			{"command -v ./x"},
			// The lines of a here-document that no shell reads as its script are data
			{"cat <<EOF\n./x\nEOF\ntrue"}, {"cat <<-'END'\n\t./x\n\tEND\ntrue"}, {"cat <<A <<B\n./x\nA\n./y\nB\ntrue"},
			{"cat <<\\EOF >/dev/null\n./x\nEOF"}, {"cat <<EOF\na \\\n./x\nEOF"}, {"python3 - <<EOF\n./x\nEOF"},
			{"python3 /dev/stdin <<EOF\n./x\nEOF"},
			// The patterns of a case command are no commands
			{"case $X in\n a) true ;;\n ./x|y) true ;;\nesac"}, {"case a in (b/c) true;; esac"},
			{"case a in b/c) true\n;;\nd/e) true;& f/g) true;;& h/i) true; esac"}};
	}

	/**
	 * Verifies that a launch goes on with a helper whose words after a program name no file that runs.
	 *
	 * @param command the command
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(dataProvider = "commandsWithoutScript")
	public void startsKeyHelperThatRunsNoScript(String command) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Folders folders = Folders.create(cleanup, jvm);
			useHelper(folders.home(), command);

			requireReachesCapacity(jvm, folders, folders.environment(), List.of());
		}
	}

	/**
	 * Returns helper commands that use the shell's syntax, or name files that a sandboxed requesting session could
	 * change.
	 *
	 * @return each command, with {@code %s} in place of the path of a program
	 */
	@DataProvider
	public static Object[][] unsandboxedShellHelpers()
	{
		return new Object[][]{{"$TOOL --key"}, {"${TOOL} --key"}, {"$(cat ~/name) --key"}, {"`cat ~/name` --key"},
			{"%s --key"}, {"exec %s"}, {"sh %s"}, {"print-key | cat ~/key && %s; true"},
			{"KEY=1 %s >/dev/null 2>&1"}};
	}

	/**
	 * Verifies that a launch with no sandboxed requesting session goes on with a helper that uses the shell's syntax
	 * and names files that are in a folder that a sandbox could let commands write.
	 *
	 * @param command the command, with {@code %s} in place of the program's path
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(dataProvider = "unsandboxedShellHelpers")
	public void startsUnsandboxedShellKeyHelper(String command) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Folders folders = Folders.create(cleanup, jvm);
			Path program = ClaudeRunnerCliTest.installProgram(folders.written(), "print-key");
			useHelper(folders.home(), command.formatted(word(program)));

			requireReachesCapacity(jvm, folders, folders.environment(), List.of());
		}
	}

	/**
	 * Returns helper commands that hold a construct of the shell, with the words by which the refusal names it.
	 *
	 * @return each command and the construct
	 */
	@DataProvider
	public static Object[][] shellConstructs()
	{
		return new Object[][]{
			// Operators that join and group commands
			{"print-key | print-key", "the operator |"}, {"print-key; print-key", "the operator ;"},
			{"print-key && print-key", "the operator &"}, {"(print-key)", "the operator ("},
			{"print-key\nprint-key", "a line break"},
			// Redirections and here-documents
			{"print-key >/dev/null", "a redirection"}, {"print-key 2>&1", "a redirection"},
			{"print-key <<EOF\nkey\nEOF", "a redirection"},
			// Expansions and substitutions
			{"print-key $KEY", "an expansion"}, {"print-key \"${KEY}\"", "an expansion"},
			{"print-key $(print-key)", "a command substitution"}, {"print-key `print-key`", "a command substitution"},
			{"print-key ~", "a ~ that does not start a path under ~/"},
			{"print-key *", "the unquoted pattern character *"}, {"print-key {a,b}", "the unquoted pattern character {"},
			// Assignments, comments and the words of compound commands
			{"KEY=1 print-key", "a variable assignment"}, {"print-key # key", "a comment"},
			{"if print-key", "the shell's word if"}, {"case print-key", "the shell's word case"}};
	}

	/**
	 * Verifies that a launch under a sandboxed requesting session is refused when its helper holds a construct of the
	 * shell, naming the settings file, the construct and how to recover.
	 *
	 * @param command   the command
	 * @param construct the words that name the construct
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(dataProvider = "shellConstructs")
	public void refusesKeyHelperWithShellConstruct(String command, String construct) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Folders folders = Folders.create(cleanup, jvm);
			ClaudeRunnerCliTest.installProgram(folders.programs(), "print-key");
			useHelper(folders.home(), command);

			SessionRefusedException refusal = refusal(jvm, folders, folders.environment(), folders.writable(true));

			requireThat(refusal.getMessage(), "message").contains(folders.settings().toString()).contains(construct).
				contains(SCRIPT_RECOVERY);
		}
	}

	/**
	 * Returns words that name a wrapper, a builtin of the shell, an interpreter or a tool that runs the commands that
	 * its arguments or its configuration give it, each of which runs other code.
	 *
	 * @return the words
	 */
	@DataProvider
	public static Object[][] codeRunningPrograms()
	{
		return new Object[][]{{"sh"}, {"bash"}, {"env"}, {"nohup"}, {"timeout"}, {"xargs"}, {"eval"}, {"node"},
			{"python"}, {"ruby"}, {"perl"}, {"python3.12"}, {"/usr/bin/env"}, {"bash.exe"}, {"exec"}, {"command"},
			{"source"}, {"."}, {"setarch"}, {"prlimit"}, {"systemd-run"}, {"go"}, {"git"}, {"ssh"}, {"docker"}};
	}

	/**
	 * Verifies that a launch under a sandboxed requesting session is refused when the program of its helper runs other
	 * code and the user did not add it to the approved programs, naming the settings file, the program and how to
	 * recover.
	 *
	 * @param program the word that names the program
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(dataProvider = "codeRunningPrograms")
	public void refusesKeyHelperThatRunsCode(String program) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Folders folders = Folders.create(cleanup, jvm);
			useHelper(folders.home(), program + " print-key");

			SessionRefusedException refusal = refusal(jvm, folders, folders.environment(), folders.writable(true));

			requireThat(refusal.getMessage(), "message").contains(folders.settings().toString()).
				contains(" runs " + program + NOT_APPROVED).contains(SCRIPT_RECOVERY);
		}
	}

	/**
	 * Returns helper commands that run one program with its arguments, named by its absolute path, by a path under
	 * {@code ~/} and by its bare name.
	 *
	 * @return each command, with {@code %s} in place of the program's absolute path
	 */
	@DataProvider
	public static Object[][] plainHelpers()
	{
		return new Object[][]{{"%s"}, {"%s --name 'Jane Doe' \"two words\" a=b '*' '$x' \\;"}, {"~/bin/print-key --key"},
			{"print-key --key"}, {"print-key --key\n"}};
	}

	/**
	 * Verifies that a launch under a sandboxed requesting session goes on with a helper that runs one program with its
	 * arguments, whatever quoted text they hold.
	 *
	 * @param command the command, with {@code %s} in place of the program's absolute path
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(dataProvider = "plainHelpers")
	public void startsPlainKeyHelper(String command) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Folders folders = Folders.create(cleanup, jvm);
			Path program = ClaudeRunnerCliTest.installProgram(folders.programs(), "print-key");
			ClaudeRunnerCliTest.installProgram(Files.createDirectories(folders.home().resolve("bin")), "print-key");
			useHelper(folders.home(), command.formatted(word(program)));

			requireReachesCapacity(jvm, folders, folders.environment(), folders.writable(true));
		}
	}

	/**
	 * Verifies that a launch goes on with a helper whose program other users may read and run, as a system's own
	 * programs are, and whose key file only its owner may read.
	 *
	 * @param sandboxed whether the requesting session is sandboxed
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(dataProvider = "requesterSandboxes")
	public void startsKeyHelperWithPublicProgram(boolean sandboxed) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Folders folders = Folders.create(cleanup, jvm);
			Path program = ClaudeRunnerCliTest.installProgram(folders.programs(), "print-key");
			PortableFiles.setMode(program, PosixFilePermissions.fromString("rwxr-xr-x"));
			SourceHomes.secret(folders.home().resolve("key"));
			useHelper(folders.home(), word(program) + " ~/key");

			requireReachesCapacity(jvm, folders, folders.environment(), folders.writable(sandboxed));
		}
	}

	/**
	 * Verifies that a launch under a sandboxed requesting session goes on with a helper that is a script file that the
	 * command names by its full path, although the script runs {@code git}.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void startsScriptFileKeyHelper() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Folders folders = Folders.create(cleanup, jvm);
			Path script = Files.writeString(folders.programs().resolve("print-key.sh"), "#!/bin/sh\ngit credential fill\n");
			PortableFiles.setMode(script, PosixFilePermissions.fromString("rwxr-xr-x"));
			useHelper(folders.home(), word(script));

			requireReachesCapacity(jvm, folders, folders.environment(), folders.writable(true));
		}
	}

	/**
	 * Returns the tools that run the commands that their arguments or their configuration give them, and whose other
	 * words name no script.
	 *
	 * @return the tools' names
	 */
	@DataProvider
	public static Object[][] commandRunningTools()
	{
		return new Object[][]{{"git"}, {"ssh"}, {"docker"}};
	}

	/**
	 * Verifies that a launch with no sandboxed requesting session goes on with a helper whose program is such a tool.
	 *
	 * @param tool the tool's name
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(dataProvider = "commandRunningTools")
	public void startsUnsandboxedToolKeyHelper(String tool) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Folders folders = Folders.create(cleanup, jvm);
			ClaudeRunnerCliTest.installProgram(folders.programs(), tool);
			useHelper(folders.home(), tool + " print-key");

			requireReachesCapacity(jvm, folders, folders.environment(), List.of());
		}
	}

	/**
	 * How the requesting session's commands may change a key file.
	 */
	private enum Change
	{
		/**
		 * They may write the file.
		 */
		FILE,
		/**
		 * They may write the folder that holds the file.
		 */
		FOLDER,
		/**
		 * The name is a link to a folder that they may write.
		 */
		LINK,
		/**
		 * No file exists under the name, and they may create one.
		 */
		MISSING
	}

	/**
	 * Returns each way in which the requesting session's commands may change a key file, with the text of the command
	 * that names the file.
	 *
	 * @return the way, and the command with {@code %s} in place of the file
	 */
	@DataProvider
	public static Object[][] changeableKeys()
	{
		return new Object[][]{{Change.FILE, "print-key %s"}, {Change.FOLDER, "print-key %s"},
			{Change.LINK, "print-key %s"}, {Change.MISSING, "print-key %s"}, {Change.FOLDER, "print-key '%s'"},
			{Change.FOLDER, "print-key --key=%s"}};
	}

	/**
	 * Verifies that a launch under a sandboxed requesting session is refused when its commands may change a file that
	 * the helper names, although only the file's owner may read it.
	 *
	 * @param change  how the commands may change the file
	 * @param command the command, with {@code %s} in place of the file
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(dataProvider = "changeableKeys")
	public void refusesChangeableKeyFile(Change change, String command) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Folders folders = Folders.create(cleanup, jvm);
			ClaudeRunnerCliTest.installProgram(folders.programs(), "print-key");
			Path keys = Files.createDirectories(folders.root().resolve("keys"));
			Path key = keys.resolve("key file");
			// Only the quoted command names a file with a blank; the other commands take the name as one word
			if (!command.contains("'"))
				key = keys.resolve("key");
			Path writable = keys;
			switch (change)
			{
				case FILE -> writable = SourceHomes.secret(key);
				case FOLDER -> SourceHomes.secret(key);
				case LINK ->
				{
					// Every launch refuses a link to a key file, so only a link to a folder reaches this check
					writable = folders.written();
					Files.createSymbolicLink(key, Files.createDirectory(writable.resolve("target")));
				}
				case MISSING ->
				{
					// The helper reads whatever the commands create under the name
				}
			}
			useHelper(folders.home(), command.formatted(word(key)));

			SessionRefusedException refusal = refusal(jvm, folders, folders.environment(), List.of(writable));

			requireThat(refusal.getMessage(), "message").contains(folders.settings().toString()).contains(key.toString());
		}
	}

	/**
	 * Returns helper commands whose arguments name an entry of the project, the folder that the helper runs in: by a
	 * relative name, or by a path that is attached to a short option.
	 *
	 * @return each command, with {@code %s} in place of the entry's absolute path, and the entry's name
	 */
	@DataProvider
	public static Object[][] argumentsNamingProjectEntries()
	{
		return new Object[][]{{"print-key key", "key"}, {"print-key --file=key", "key"}, {"print-key -Fkey", "key"},
			{"print-key conf", "conf"}, {"print-key print-key", "print-key"}};
	}

	/**
	 * Verifies that a launch under a sandboxed requesting session is refused when an argument of the helper names a file
	 * or folder of the project that the session's commands may write.
	 *
	 * @param command the command, with {@code %s} in place of the entry's absolute path
	 * @param name    the entry's name, which is a folder's if it is {@code conf}
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(dataProvider = "argumentsNamingProjectEntries")
	public void refusesArgumentNamingProjectEntry(String command, String name) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Folders folders = Folders.create(cleanup, jvm);
			ClaudeRunnerCliTest.installProgram(folders.programs(), "print-key");
			Path project = Files.createDirectories(folders.root().resolve("project"));
			Path entry = createEntry(project, name);
			useHelper(folders.home(), command.formatted(word(entry)));

			SessionRefusedException refusal = refusal(jvm, folders, folders.environment(), List.of(project));

			requireThat(refusal.getMessage(), "message").contains(folders.settings().toString()).
				contains(entry.toString()).contains(SCRIPT_RECOVERY);
		}
	}

	/**
	 * Verifies that a launch under a sandboxed requesting session is refused when an argument of the helper names a file
	 * of the workspace, whose files the runner copies into the project, and the session's commands may write it.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void refusesArgumentNamingWorkspaceFile() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Folders folders = Folders.create(cleanup, jvm);
			ClaudeRunnerCliTest.installProgram(folders.programs(), "print-key");
			Path workspace = Files.createDirectories(folders.root().resolve("workspace"));
			Path key = Files.writeString(workspace.resolve("key"), "key\n");
			useHelper(folders.home(), "print-key key");

			SessionRefusedException refusal = refusal(jvm, folders, folders.environment(), List.of(workspace),
				"--workspace", workspace.toString());

			requireThat(refusal.getMessage(), "message").contains(folders.settings().toString()).contains(key.toString());
		}
	}

	/**
	 * Returns helper commands that pass the program a path that starts with a {@code ~} that the shell leaves unchanged,
	 * as a whole argument or attached to a short option.
	 *
	 * @return the commands
	 */
	@DataProvider
	public static Object[][] literalTildeArguments()
	{
		return new Object[][]{{"print-key \"~/key\""}, {"print-key '~/key'"}, {"print-key \\~/key"},
			{"print-key -F~/key"}};
	}

	/**
	 * Verifies that a launch under a sandboxed requesting session is refused when the shell passes an argument that
	 * starts with {@code ~} to the program unchanged and the file of that name in the project, which the program reads,
	 * exists: it lies in the project's subfolder {@code ~}.
	 *
	 * @param command the command
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(dataProvider = "literalTildeArguments")
	public void refusesLiteralTildeArgumentOfProject(String command) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Folders folders = Folders.create(cleanup, jvm);
			ClaudeRunnerCliTest.installProgram(folders.programs(), "print-key");
			Path project = Files.createDirectories(folders.root().resolve("project"));
			createEntry(Files.createDirectories(project.resolve("~")), "key");
			useHelper(folders.home(), command);

			SessionRefusedException refusal = refusal(jvm, folders, folders.environment(), List.of(project));

			requireThat(refusal.getMessage(), "message").contains(folders.settings().toString()).
				contains("names ./~/key, a file in a subfolder of the project or workspace");
		}
	}

	/**
	 * Verifies that a launch under a sandboxed requesting session is refused when the shell passes a path that starts
	 * with {@code ~} to the program unchanged and the session's commands may create the file of that name in the
	 * project, which the program reads and which does not exist yet.
	 *
	 * @param command the command
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(dataProvider = "literalTildeArguments")
	public void refusesLiteralTildeArgumentOfNewFile(String command) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Folders folders = Folders.create(cleanup, jvm);
			ClaudeRunnerCliTest.installProgram(folders.programs(), "print-key");
			Path project = Files.createDirectories(folders.root().resolve("project"));
			useHelper(folders.home(), command);

			SessionRefusedException refusal = refusal(jvm, folders, folders.environment(), List.of(project));

			requireThat(refusal.getMessage(), "message").contains(folders.settings().toString()).
				contains("The argument ./~/key names ").contains(SCRIPT_RECOVERY);
		}
	}

	/**
	 * Returns helper commands that name an entry under the source home or a folder outside the project.
	 *
	 * @return each command, with {@code %s} in place of the entry's absolute path, and the entry's path below the source
	 *         home
	 */
	@DataProvider
	public static Object[][] argumentsNamingHomeEntries()
	{
		return new Object[][]{{"print-key -F~/key", "key"}, {"print-key \"~/key\"", "key"}, {"print-key %s", "conf"}};
	}

	/**
	 * Verifies that a launch under a sandboxed requesting session is refused when its commands may write a file that a
	 * short option or a quoted argument names under {@code ~/}, or a folder that an argument names.
	 *
	 * @param command the command, with {@code %s} in place of the entry's absolute path
	 * @param name    the entry's name, which is a folder's if it is {@code conf}
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(dataProvider = "argumentsNamingHomeEntries")
	public void refusesArgumentNamingHomeEntry(String command, String name) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Folders folders = Folders.create(cleanup, jvm);
			ClaudeRunnerCliTest.installProgram(folders.programs(), "print-key");
			Path entry = createEntry(folders.home(), name);
			useHelper(folders.home(), command.formatted(word(entry)));

			SessionRefusedException refusal = refusal(jvm, folders, folders.environment(), List.of(entry));

			requireThat(refusal.getMessage(), "message").contains(folders.settings().toString()).
				contains(entry.toString());
		}
	}

	/**
	 * Returns helper commands whose arguments name nothing that the requesting session's commands may write.
	 *
	 * @return each command, with {@code %s} in place of the project, and whether the session's commands may write the
	 *         project, whose entries then exist only under other names
	 */
	@DataProvider
	public static Object[][] argumentsNamingNothingWritable()
	{
		// The shell reads the unquoted ~ as the home folder, so the program reads no folder of the project for it
		return new Object[][]{{"print-key missing", true}, {"print-key op://vault/item", true},
			{"print-key ~/key", true}, {"print-key key conf", false}, {"print-key", true}};
	}

	/**
	 * Verifies that a launch under a sandboxed requesting session goes on when no argument of the helper names a file or
	 * folder that the session's commands may write, although the project holds a file of the program's name, which the
	 * helper's program is not.
	 *
	 * @param command         the command, with {@code %s} in place of the project
	 * @param projectWritable whether the session's commands may write the project
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(dataProvider = "argumentsNamingNothingWritable")
	public void startsArgumentsNamingNothingWritable(String command, boolean projectWritable) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Folders folders = Folders.create(cleanup, jvm);
			ClaudeRunnerCliTest.installProgram(folders.programs(), "print-key");
			Path project = Files.createDirectories(folders.root().resolve("project"));
			createEntry(project, "print-key");
			if (!projectWritable)
			{
				createEntry(project, "key");
				createEntry(project, "conf");
			}
			useHelper(folders.home(), command.formatted(word(project)));
			List<Path> writable = folders.writable(true);
			if (projectWritable)
				writable = List.of(project);

			requireReachesCapacity(jvm, folders, folders.environment(), writable);
		}
	}

	/**
	 * Returns how a helper can name a program that is a link to a program that runs other code.
	 *
	 * @return each command, with {@code %s} in place of the link's absolute path; whether the link is below the source
	 *         home rather than in a folder of {@code PATH}; and the name of the link's target
	 */
	@DataProvider
	public static Object[][] linkedPrograms()
	{
		return new Object[][]{{"print-key", false, "python3"}, {"%s", false, "python3"},
			{"~/bin/print-key", true, "python3"}, {"print-key", false, "git"}, {"%s", false, "ssh"},
			{"~/bin/print-key", true, "docker"}};
	}

	/**
	 * Verifies that a launch under a sandboxed requesting session is refused when the program of the helper is a link
	 * whose final target runs other code.
	 *
	 * @param command   the command, with {@code %s} in place of the link's absolute path
	 * @param underHome whether the link is below the source home
	 * @param name      the name of the link's target
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(dataProvider = "linkedPrograms")
	public void refusesKeyHelperLinkedToCodeRunner(String command, boolean underHome, String name) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Folders folders = Folders.create(cleanup, jvm);
			Path target = ClaudeRunnerCliTest.installProgram(folders.programs(), name);
			Path linkFolder = folders.programs();
			if (underHome)
				linkFolder = Files.createDirectories(folders.home().resolve("bin"));
			// Windows names the link with the program's extension, as it does the target
			Path link = Files.createSymbolicLink(linkFolder.resolve(target.getFileName().toString().
				replace(name, "print-key")), target);
			useHelper(folders.home(), command.formatted(word(link)));

			SessionRefusedException refusal = refusal(jvm, folders, folders.environment(), folders.writable(true));

			requireThat(refusal.getMessage(), "message").contains(folders.settings().toString()).
				contains(", which links to " + target + ", and " + name + " is not an approved program").
				contains(SCRIPT_RECOVERY);
		}
	}

	/**
	 * Returns commands that a sandboxed requester's helper may run without the user adding their programs.
	 *
	 * @return the commands
	 */
	@DataProvider
	public static Object[][] builtInPrograms()
	{
		return new Object[][]{{"cat --key"}, {"security find-generic-password -w"}, {"security find-internet-password -w"},
			{"secret-tool lookup service key"}, {"op read op://vault/key"}, {"op item get key"}};
	}

	/**
	 * Verifies that a launch under a sandboxed requesting session goes on with a helper that CAT approves, although the
	 * user added no program.
	 *
	 * @param command the helper's command
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(dataProvider = "builtInPrograms")
	public void startsBuiltInKeyHelper(String command) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Folders folders = Folders.create(cleanup, jvm);
			Files.delete(additions(folders.home()));
			String name = command.split(" ")[0];
			if (!name.equals("cat"))
				ClaudeRunnerCliTest.installProgram(folders.programs(), name);
			useHelper(folders.home(), command);

			requireReachesCapacity(jvm, folders, folders.environment(), folders.writable(true));
		}
	}

	/**
	 * Returns helper commands that run a program which can run other programs in a form other than reading a value.
	 *
	 * @return each command, with the forms of the program that CAT accepts
	 */
	@DataProvider
	public static Object[][] unacceptedForms()
	{
		String op = "`op read ...` or `op item get ...`";
		String security = "`security find-generic-password ...` or `security find-internet-password ...`";
		return new Object[][]{{"op run -- sh", op}, {"op plugin run -- sh", op}, {"op", op}, {"op item delete key", op},
			{"op --account x read op://vault/key", op}, {"security delete-generic-password", security},
			{"security", security}, {"security -i", security}};
	}

	/**
	 * Verifies that a launch under a sandboxed requesting session is refused when the helper runs a program that can run
	 * other programs in a form other than reading a value, naming the forms that CAT accepts.
	 *
	 * @param command the helper's command
	 * @param forms   the forms that CAT accepts
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(dataProvider = "unacceptedForms")
	public void refusesUnacceptedForm(String command, String forms) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Folders folders = Folders.create(cleanup, jvm);
			String name = command.split(" ")[0];
			ClaudeRunnerCliTest.installProgram(folders.programs(), name);
			useHelper(folders.home(), command);

			SessionRefusedException refusal = refusal(jvm, folders, folders.environment(), folders.writable(true));

			requireThat(refusal.getMessage(), "message").contains(folders.settings().toString()).contains(forms).
				contains("add \"" + name + "\" to \"programs\" in " + additions(folders.home())).
				contains(SCRIPT_RECOVERY);
		}
	}

	/**
	 * Verifies that a launch under a sandboxed requesting session goes on with any command of a program that passes only
	 * to read a value, when the user added that program.
	 *
	 * @param name the program's name
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(dataProvider = "limitedPrograms")
	public void startsAddedProgramInAnyForm(String name) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Folders folders = Folders.create(cleanup, jvm);
			ClaudeRunnerCliTest.installProgram(folders.programs(), name);
			approve(folders.home(), name);
			useHelper(folders.home(), name + " run");

			requireReachesCapacity(jvm, folders, folders.environment(), folders.writable(true));
		}
	}

	/**
	 * Returns the approved programs that a sandboxed requester's helper may run only to read a value.
	 *
	 * @return the programs' names
	 */
	@DataProvider
	public static Object[][] limitedPrograms()
	{
		return new Object[][]{{"op"}, {"secret-tool"}, {"security"}};
	}

	/**
	 * Verifies that a launch under a sandboxed requesting session goes on with a script file that the helper names by its
	 * full path, whatever command the helper gives it, when the script has the name of a program that passes only to
	 * read a value.
	 *
	 * @param name the script's name
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(dataProvider = "limitedPrograms")
	public void startsScriptNamedLikeLimitedProgram(String name) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Folders folders = Folders.create(cleanup, jvm);
			Path script = Files.writeString(folders.programs().resolve(name), "#!/bin/sh\n");
			requireThat(script.toFile().setExecutable(true), "executable").isTrue();
			useHelper(folders.home(), word(script) + " run");

			requireReachesCapacity(jvm, folders, folders.environment(), folders.writable(true));
		}
	}

	/**
	 * Verifies that a launch under a sandboxed requesting session is refused when the session's commands may write a
	 * script file that has the name of a program that passes only to read a value, and that the refusal is about that
	 * file rather than about the command's form.
	 *
	 * @param name the script's name
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(dataProvider = "limitedPrograms")
	public void refusesChangeableLimitedNameScript(String name) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Folders folders = Folders.create(cleanup, jvm);
			Path script = Files.writeString(folders.written().resolve(name), "#!/bin/sh\n");
			requireThat(script.toFile().setExecutable(true), "executable").isTrue();
			useHelper(folders.home(), word(script) + " run");

			SessionRefusedException refusal = refusal(jvm, folders, folders.environment(), folders.writable(true));

			requireThat(refusal.getMessage(), "message").contains(folders.settings().toString()).
				contains(script.toString()).doesNotContain(" only as ");
		}
	}

	/**
	 * Returns helper commands whose program CAT does not approve and which is no script file.
	 *
	 * @return each command, with {@code %s} in place of the program's absolute path
	 */
	@DataProvider
	public static Object[][] unapprovedPrograms()
	{
		return new Object[][]{{"print-other --key"}, {"%s"}, {"~/bin/print-other"}};
	}

	/**
	 * Verifies that a launch under a sandboxed requesting session is refused when the program of its helper is neither
	 * approved nor a script file, naming the program, the file that approves programs and that a program there runs
	 * outside the sandbox.
	 *
	 * @param command the command, with {@code %s} in place of the program's absolute path
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(dataProvider = "unapprovedPrograms")
	public void refusesUnapprovedKeyHelper(String command) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Folders folders = Folders.create(cleanup, jvm);
			Path program = ClaudeRunnerCliTest.installProgram(folders.programs(), "print-other");
			ClaudeRunnerCliTest.installProgram(Files.createDirectories(folders.home().resolve("bin")), "print-other");
			String helper = command.formatted(word(program));
			useHelper(folders.home(), helper);
			String named = helper.split(" ")[0];

			SessionRefusedException refusal = refusal(jvm, folders, folders.environment(), folders.writable(true));

			requireThat(refusal.getMessage(), "message").contains(folders.settings().toString()).
				contains(" runs " + named + NOT_APPROVED).contains(SCRIPT_RECOVERY).
				contains("add \"print-other\" to \"programs\" in " + additions(folders.home())).
				contains("which lets " + named + " run outside every sandbox");
		}
	}

	/**
	 * Verifies that a launch under a sandboxed requesting session treats an empty file of added programs as a missing
	 * one, because a sandbox that protects a missing path can leave an empty file there while a command runs: the refusal
	 * says how to add the program and that the program then runs outside the sandbox.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void refusesKeyHelperBesideEmptyFile() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Folders folders = Folders.create(cleanup, jvm);
			ClaudeRunnerCliTest.installProgram(folders.programs(), "print-other");
			Path file = additions(folders.home());
			Files.writeString(file, "");
			useHelper(folders.home(), "print-other");

			SessionRefusedException refusal = refusal(jvm, folders, folders.environment(), folders.writable(true));

			requireThat(refusal.getMessage(), "message").contains(" runs print-other" + NOT_APPROVED).
				contains("add \"print-other\" to \"programs\" in " + file).
				contains("which lets print-other run outside every sandbox").
				contains("{\"format_version\": 1, \"programs\": [\"print-other\"]}");
		}
	}

	/**
	 * Returns programs that CAT approves only when the user adds them, tools and interpreters included.
	 *
	 * @return the programs' names
	 */
	@DataProvider
	public static Object[][] addablePrograms()
	{
		return new Object[][]{{"git"}, {"ssh"}, {"docker"}, {"python3"}, {"print-other"}};
	}

	/**
	 * Verifies that a launch under a sandboxed requesting session goes on with a helper whose program the user added to
	 * the approved programs.
	 *
	 * @param name the program's name
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(dataProvider = "addablePrograms")
	public void startsAddedKeyHelper(String name) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Folders folders = Folders.create(cleanup, jvm);
			ClaudeRunnerCliTest.installProgram(folders.programs(), name);
			approve(folders.home(), name);
			useHelper(folders.home(), name + " --key");

			requireReachesCapacity(jvm, folders, folders.environment(), folders.writable(true));
		}
	}

	/**
	 * Returns what a requesting session's commands may write that would let them change the file of added programs.
	 *
	 * @return the file or folder, relative to the runner's home folder, which the empty path names
	 */
	@DataProvider
	public static Object[][] changeableAdditions()
	{
		return new Object[][]{{".cat/key_helper_programs.json"}, {".cat"}, {""}};
	}

	/**
	 * Verifies that a launch under a sandboxed requesting session is refused when only an added program approves the
	 * helper and the session's commands may change the file that adds it.
	 *
	 * @param writable what the commands may write, relative to the runner's home folder
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(dataProvider = "changeableAdditions")
	public void refusesKeyHelperAddedInChangeableFile(String writable) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Folders folders = Folders.create(cleanup, jvm);
			ClaudeRunnerCliTest.installProgram(folders.programs(), "print-key");
			useHelper(folders.home(), "print-key");

			SessionRefusedException refusal = refusal(jvm, folders, folders.environment(),
				List.of(folders.written(), folders.home().resolve(writable)));

			requireThat(refusal.getMessage(), "message").contains(folders.settings().toString()).
				contains(" runs print-key").contains(additions(folders.home()).toString()).
				contains("CAT does not read that file");
		}
	}

	/**
	 * Verifies that a launch with no sandboxed requesting session goes on with a helper whose program CAT does not
	 * approve.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void startsUnsandboxedUnapprovedKeyHelper() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Folders folders = Folders.create(cleanup, jvm);
			ClaudeRunnerCliTest.installProgram(folders.programs(), "print-other");
			useHelper(folders.home(), "print-other");

			requireReachesCapacity(jvm, folders, folders.environment(), List.of());
		}
	}

	/**
	 * Verifies that a launch in a harness home under a sandboxed requesting session is refused, naming the folder's
	 * settings file, when the folder's own helper runs a program that CAT does not approve.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void refusesHarnessHomeKeyHelper() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Folders folders = Folders.create(cleanup, jvm);
			ClaudeRunnerCliTest.installProgram(folders.programs(), "print-other");
			Path harnessHome = harnessHome(folders, "print-other");

			SessionRefusedException refusal = refusal(jvm, folders, folders.environment(), folders.writable(true),
				"--harness-home", harnessHome.toString());

			requireThat(refusal.getMessage(), "message").
				contains(harnessHome.resolve("settings.json").toString()).
				contains(" runs print-other" + NOT_APPROVED);
		}
	}

	/**
	 * Verifies that a launch in a harness home goes on with the folder's own helper when its program is approved and the
	 * requesting session has a sandbox, and with any program when no requesting session has one.
	 *
	 * @param helper    the helper's command
	 * @param sandboxed whether the requesting session is sandboxed
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(dataProvider = "acceptedHarnessHelpers")
	public void startsHarnessHomeKeyHelper(String helper, boolean sandboxed) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Folders folders = Folders.create(cleanup, jvm);
			ClaudeRunnerCliTest.installProgram(folders.programs(), helper);
			Path harnessHome = harnessHome(folders, helper);
			String[] args = folders.arguments(folders.writable(sandboxed), "--harness-home", harnessHome.toString());

			IllegalStateException reached = expectThrows(IllegalStateException.class,
				() -> serve(jvm, args, folders.environment()));

			requireThat(reached.getMessage(), "message").isEqualTo(CAPACITY_REQUESTED);
		}
	}

	/**
	 * Returns the helper of a harness home with which a launch goes on, and whether its requesting session is sandboxed.
	 *
	 * @return the helpers and the sandbox of each requesting session
	 */
	@DataProvider
	public static Object[][] acceptedHarnessHelpers()
	{
		return new Object[][]{{"print-key", true}, {"print-other", false}};
	}

	/**
	 * Creates a harness home whose own settings name a helper.
	 *
	 * @param folders the launch's folders
	 * @param helper  the helper's command
	 * @return the harness home
	 * @throws IOException if the folder cannot be written
	 */
	private static Path harnessHome(Folders folders, String helper) throws IOException
	{
		Path harnessHome = Files.createDirectories(folders.root().resolve("harness-home"));
		Files.writeString(harnessHome.resolve("settings.json"), JSON.writeValueAsString(Map.of("apiKeyHelper", helper)));
		return harnessHome;
	}

	/**
	 * Returns names under which a script file runs other code.
	 *
	 * @return the names
	 */
	@DataProvider
	public static Object[][] codeRunningScripts()
	{
		return new Object[][]{{"npx"}, {"git"}};
	}

	/**
	 * Verifies that a launch under a sandboxed requesting session is refused when the helper names by its full path a
	 * script file under the name of a program that runs other code, such as the script of a package runner.
	 *
	 * @param name the script's name
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(dataProvider = "codeRunningScripts")
	public void refusesKeyHelperScriptOfCodeRunner(String name) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Folders folders = Folders.create(cleanup, jvm);
			Path script = Files.writeString(folders.programs().resolve(name), "#!/bin/sh\n");
			requireThat(script.toFile().setExecutable(true), "executable").isTrue();
			useHelper(folders.home(), word(script));

			SessionRefusedException refusal = refusal(jvm, folders, folders.environment(), folders.writable(true));

			requireThat(refusal.getMessage(), "message").contains(folders.settings().toString()).
				contains(" runs " + word(script) + NOT_APPROVED).contains(SCRIPT_RECOVERY);
		}
	}

	/**
	 * Verifies that a launch under a sandboxed requesting session is refused when the helper's program is a link that
	 * has an approved name and leads to a program that does not.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void refusesApprovedLinkToUnapprovedProgram() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Folders folders = Folders.create(cleanup, jvm);
			Path bin = Files.createDirectories(folders.home().resolve("bin"));
			Path target = ClaudeRunnerCliTest.installProgram(bin, "coreutils");
			// Windows names the link with the program's extension, as it does the target
			Path link = Files.createSymbolicLink(bin.resolve(target.getFileName().toString().replace("coreutils", "cat")),
				target);
			useHelper(folders.home(), word(link));

			SessionRefusedException refusal = refusal(jvm, folders, folders.environment(), folders.writable(true));

			requireThat(refusal.getMessage(), "message").contains(folders.settings().toString()).
				contains(", which links to " + target + ", and coreutils is not an approved program");
		}
	}

	/**
	 * Returns contents of the file of added programs that CAT cannot use.
	 *
	 * @return the contents
	 */
	@DataProvider
	public static Object[][] unusableAdditions()
	{
		return new Object[][]{{"print-key"}, {"[\"print-key\"]"}, {"{\"programs\": [\"print-key\"]}"},
			{"{\"format_version\": 2, \"programs\": [\"print-key\"]}"},
			{"{\"format_version\": 1, \"programs\": [\"print-key\"], \"more\": []}"},
			{"{\"format_version\": 1, \"programs\": \"print-key\"}"},
			{"{\"format_version\": 1, \"programs\": [1]}"},
			{"{\"format_version\": 1, \"programs\": [\"bin/print-key\"]}"},
			{"{\"format_version\": 1, \"programs\": [\"\"]}"}};
	}

	/**
	 * Verifies that a launch under a sandboxed requesting session is refused, naming the file of added programs, when the
	 * helper needs that file and CAT cannot use its contents.
	 *
	 * @param contents the file's contents
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(dataProvider = "unusableAdditions")
	public void refusesUnusableAdditions(String contents) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Folders folders = Folders.create(cleanup, jvm);
			ClaudeRunnerCliTest.installProgram(folders.programs(), "print-key");
			Files.writeString(additions(folders.home()), contents);
			useHelper(folders.home(), "print-key");

			SessionRefusedException refusal = refusal(jvm, folders, folders.environment(), folders.writable(true));

			requireThat(refusal.getMessage(), "message").contains(folders.settings().toString()).
				contains(additions(folders.home()) + " is not a list of programs");
		}
	}

	/**
	 * Returns the file in which a user adds approved programs.
	 *
	 * @param home the runner's home folder
	 * @return the file
	 */
	private static Path additions(Path home)
	{
		return home.resolve(".cat").resolve("key_helper_programs.json");
	}

	/**
	 * Adds programs to the approved ones.
	 *
	 * @param home     the runner's home folder
	 * @param programs the programs' names, which replace those that the user added before
	 * @throws IOException if the file cannot be written
	 */
	private static void approve(Path home, String... programs) throws IOException
	{
		Path file = additions(home);
		Files.createDirectories(file.getParent());
		Files.writeString(file, JSON.writeValueAsString(Map.of("format_version", 1, "programs", List.of(programs))));
	}

	/**
	 * Creates the file or folder of an argument. A file is one that its owner alone may use, so that the check of a key
	 * file's mode passes it.
	 *
	 * @param folder the folder that holds it
	 * @param name   its name, which is a folder's if it is {@code conf}
	 * @return its path
	 * @throws IOException if it cannot be written
	 */
	private static Path createEntry(Path folder, String name) throws IOException
	{
		if (name.equals("conf"))
			return Files.createDirectories(folder.resolve(name));
		Path file = Files.writeString(folder.resolve(name), "key\n");
		PortableFiles.setMode(file, PosixFilePermissions.fromString("rw-------"));
		return file;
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
			Path bin = Files.createDirectories(folders.home().resolve("bin"));
			Path underHome = ClaudeRunnerCliTest.installProgram(bin, "print-key");
			if (token)
				SourceHomes.catCredential(folders.home(), SourceHomes.SETUP_TOKEN);
			else
				useHelper(folders.home(), "~/bin/" + underHome.getFileName() + " ~/key");
			List<Path> writable = List.of(folders.written(), folders.home().resolve(folder));

			requireReachesCapacity(jvm, folders, folders.environment(), writable);
		}
	}

	/**
	 * Returns the folders of a launch in which the helper names a file in a subfolder.
	 *
	 * @return the folder that holds the file, with the option that names it
	 */
	@DataProvider
	public static Object[][] launchedFolders()
	{
		return new Object[][]{{"project", "--project"}, {"workspace", "--workspace"}};
	}

	/**
	 * Verifies that a launch under a sandboxed requesting session is refused when the helper names by a relative path a
	 * file in a subfolder of the project or workspace, also when that session's commands may not change the file.
	 *
	 * @param folder the folder of the launch that holds the file
	 * @param option the option that names the folder
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(dataProvider = "launchedFolders")
	public void refusesKeyHelperOfSubfolderFile(String folder, String option) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Folders folders = Folders.create(cleanup, jvm);
			Path launched = folders.root().resolve(folder);
			SourceHomes.secret(launched.resolve("keys/token"));
			useHelper(folders.home(), "cat keys/token");
			String[] options = {};
			if (folder.equals("workspace"))
				options = new String[]{option, launched.toString()};

			SessionRefusedException refusal = refusal(jvm, folders, folders.environment(), folders.writable(true),
				options);

			requireThat(refusal.getMessage(), "message").
				contains("the apiKeyHelper of " + folders.settings() + " names keys/token,").
				contains("Move the key outside the project and name it by its full path");
		}
	}

	/**
	 * Returns helpers that name a file by a relative path and still start.
	 *
	 * @return whether the requesting session is sandboxed, with the name of the project's file
	 */
	@DataProvider
	public static Object[][] acceptedRelativeFiles()
	{
		return new Object[][]{{true, "token"}, {false, "keys/token"}};
	}

	/**
	 * Verifies that a launch goes on when the helper names by a relative path a file in the top folder of the project,
	 * and, without a sandboxed requesting session, a file in a subfolder.
	 *
	 * @param sandboxed whether the requesting session is sandboxed
	 * @param file      the file, relative to the project
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(dataProvider = "acceptedRelativeFiles")
	public void startsKeyHelperOfRelativeFile(boolean sandboxed, String file) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Folders folders = Folders.create(cleanup, jvm);
			SourceHomes.secret(folders.root().resolve("project").resolve(file));
			useHelper(folders.home(), "cat " + file);

			requireReachesCapacity(jvm, folders, folders.environment(), folders.writable(sandboxed));
		}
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
		ClaudeRunnerCli.serve(jvm, args, new StringReader(""), new StringWriter(), new PrintWriter(Writer.nullWriter()),
			environment, _ ->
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
			Path home = SourceHomes.create(root, "runner-home");
			approve(home, "print-key");
			return new Folders(root, home, programs, Files.createDirectories(root.resolve("written")));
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
		 * Returns the default source home's settings file.
		 *
		 * @return the file
		 */
		private Path settings()
		{
			return home.resolve(".claude/settings.json");
		}

		/**
		 * Returns the folders and files that the requesting session's commands may write.
		 *
		 * @param sandboxed whether the requesting session is sandboxed
		 * @return the folder that a sandboxed session's commands may write, or an empty list if it has no sandbox
		 */
		private List<Path> writable(boolean sandboxed)
		{
			if (sandboxed)
				return List.of(written);
			return List.of();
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
