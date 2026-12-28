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
	 * Verifies that each program of a helper's command is checked: one after an operator that joins commands, after a
	 * variable assignment, in a subshell, after a redirection, after a word of a compound command, in or after a
	 * {@code case} command, after a here-document, and in a here-document that a shell reads as its script.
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
	 * Verifies that the program or script named after {@code exec}, {@code command}, {@code time}, {@code .} or
	 * {@code source} is checked, past the options of those words.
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
			Path program = installOwnedProgram(folders.written(), "print-key");
			useHelper(folders.home(), command.formatted(word(program)));

			SessionRefusedException refusal = refusal(jvm, folders, folders.environment(), List.of(folders.written()));

			requireThat(refusal.getMessage(), "message").contains(program.toString());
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

			SessionRefusedException refusal = refusal(jvm, folders, folders.environment(), List.of(folders.written()));

			requireThat(refusal.getMessage(), "message").contains(" runs " + word + ", a path relative to");
		}
	}

	/**
	 * Returns helper commands that run a bare program name through another word.
	 *
	 * @return the commands, which all name {@code print-key}
	 */
	@DataProvider
	public static Object[][] wrappedBarePrograms()
	{
		return new Object[][]{{"exec print-key"}, {"command -p print-key"}, {"time -p print-key"}, {". print-key"},
			{"source print-key"}};
	}

	/**
	 * Verifies that a bare name after {@code exec}, {@code command}, {@code time}, {@code .} or {@code source} is
	 * refused when the requesting session's commands may create a file under it in a folder that {@code PATH} names.
	 *
	 * @param command the command
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(dataProvider = "wrappedBarePrograms")
	public void refusesBareProgramAfterWrapper(String command) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Folders folders = Folders.create(cleanup, jvm);
			useHelper(folders.home(), command);
			Path earlier = Files.createDirectories(folders.root().resolve("earlier"));
			ClaudeRunnerCliTest.installProgram(folders.programs(), "print-key");
			Path creatable = earlier.resolve("print-key");
			Map<String, String> environment = folders.environment();
			environment.put("PATH", earlier + File.pathSeparator + folders.programs());

			SessionRefusedException refusal = refusal(jvm, folders, environment, List.of(creatable));

			requireThat(refusal.getMessage(), "message").contains(creatable.toString());
		}
	}

	/**
	 * Returns helper commands that have a shell read the commands of {@code env.sh} with {@code .} or {@code source}.
	 *
	 * @return the commands
	 */
	@DataProvider
	public static Object[][] unheldSourcedNames()
	{
		return new Object[][]{{". env.sh"}, {"source env.sh"}, {"bash -c '. env.sh'"}, {"bash -c 'source env.sh'"},
			{"zsh -c '. env.sh'"}, {"command . env.sh"}, {"bash <<EOF\nsource env.sh\nEOF"}};
	}

	/**
	 * Verifies that {@code .} and {@code source} of a bare name that no folder of {@code PATH} holds are refused, because
	 * a shell such as bash then reads the file of that name in the session's project.
	 *
	 * @param command the command
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(dataProvider = "unheldSourcedNames")
	public void refusesSourcedNameThatNoFolderHolds(String command) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Folders folders = Folders.create(cleanup, jvm);
			useHelper(folders.home(), command);

			SessionRefusedException refusal = refusal(jvm, folders, folders.environment(), List.of(folders.written()));

			requireThat(refusal.getMessage(), "message").contains("cannot tell which file env.sh names");
		}
	}

	/**
	 * Returns helper commands that have a shell read the commands of a file that {@code PATH} holds: with {@code .} in
	 * any shell, or with {@code source} in a shell other than zsh.
	 *
	 * @return the commands, which all name {@code env.sh}
	 */
	@DataProvider
	public static Object[][] heldSourcedNames()
	{
		return new Object[][]{{". env.sh"}, {"source env.sh"}, {"bash -c 'source env.sh'"}, {"zsh -c '. env.sh'"},
			{"zsh <<EOF\n. env.sh\nEOF"}, {"zsh -c \"bash -c 'source env.sh'\""}, {"zsh -c true; source env.sh"}};
	}

	/**
	 * Verifies that a launch goes on with a helper that reads, by a bare name, a file that an unchangeable folder of
	 * {@code PATH} holds, whether or not the file is executable.
	 *
	 * @param command the command
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(dataProvider = "heldSourcedNames")
	public void startsKeyHelperThatSourcesHeldName(String command) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Folders folders = Folders.create(cleanup, jvm);
			useHelper(folders.home(), command);
			Files.writeString(folders.programs().resolve("env.sh"), "true\n");

			requireReachesCapacity(jvm, folders, folders.environment(), List.of(folders.written()));
		}
	}

	/**
	 * Verifies that a file that {@code .} reads by a bare name is refused when the requesting session's commands may
	 * change it, although it is not executable.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void refusesChangeableSourcedName() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Folders folders = Folders.create(cleanup, jvm);
			useHelper(folders.home(), ". env.sh");
			Path file = Files.writeString(folders.programs().resolve("env.sh"), "true\n");

			SessionRefusedException refusal = refusal(jvm, folders, folders.environment(), List.of(file));

			requireThat(refusal.getMessage(), "message").contains(file.toString());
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

			SessionRefusedException refusal = refusal(jvm, folders, folders.environment(), List.of(folders.written()));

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
	 * Verifies that the script that an interpreter runs is checked, past the interpreter's options, and so is the
	 * program that {@code env} runs and each program of the inline code of a shell.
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
			Path script = installOwnedProgram(folders.written(), "helper-script");
			// The helper names env by its path, which makes it a file whose secret CAT requires to be owner-only
			Path env = installOwnedProgram(folders.programs(), "env");
			useHelper(folders.home(), command.formatted(word(script), word(env)));

			SessionRefusedException refusal = refusal(jvm, folders, folders.environment(), List.of(folders.written()));

			requireThat(refusal.getMessage(), "message").contains(script.toString());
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
			{"bash -c 'exec ./print-key'", "./print-key"}};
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

			SessionRefusedException refusal = refusal(jvm, folders, folders.environment(), List.of(folders.written()));

			requireThat(refusal.getMessage(), "message").contains(" runs " + word + ", a path relative to");
		}
	}

	/**
	 * Returns helper commands that name a script or a program under {@code ~/} after another word.
	 *
	 * @return each command, with {@code %s} in place of the word
	 */
	@DataProvider
	public static Object[][] commandsWithHomePath()
	{
		return new Object[][]{{"sh %s"}, {"python3 %s"}, {"env %s"}, {"exec %s"}, {". %s"}, {"sh -c '%s'"}};
	}

	/**
	 * Verifies that a path under {@code ~/} of a script or of a wrapped program is checked in the source home.
	 *
	 * @param command the command, with {@code %s} in place of the word
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(dataProvider = "commandsWithHomePath")
	public void refusesKeyHelperScriptUnderHome(String command) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Folders folders = Folders.create(cleanup, jvm);
			Path bin = Files.createDirectories(folders.home().resolve("bin"));
			Path script = installOwnedProgram(bin, "helper-script");
			useHelper(folders.home(), command.formatted("~/bin/" + script.getFileName()));

			SessionRefusedException refusal = refusal(jvm, folders, folders.environment(), List.of(bin));

			requireThat(refusal.getMessage(), "message").contains(script.toString());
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

			requireReachesCapacity(jvm, folders, folders.environment(), List.of(folders.written()));
		}
	}

	/**
	 * Returns helper commands whose program the checks leave alone, or find unchangeable.
	 *
	 * @return each command, with {@code %s} in place of the path of a program that the requesting session's commands
	 *         may not change
	 */
	@DataProvider
	public static Object[][] uncheckedPrograms()
	{
		return new Object[][]{{"$TOOL --key"}, {"${TOOL} --key"}, {"$(cat ~/name) --key"}, {"`cat ~/name` --key"},
			{"eval ./print-key"}, {"%s --key"}, {"exec %s"}, {"sh %s"}};
	}

	/**
	 * Verifies that a launch goes on with a program word that holds an expansion, with a program that {@code eval}
	 * runs, and with an absolute path of a program that the requesting session's commands may not change.
	 *
	 * @param command the command, with {@code %s} in place of the program's path
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(dataProvider = "uncheckedPrograms")
	public void startsKeyHelperWithUncheckedProgram(String command) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Folders folders = Folders.create(cleanup, jvm);
			Path program = installOwnedProgram(folders.programs(), "print-key");
			useHelper(folders.home(), command.formatted(word(program)));

			requireReachesCapacity(jvm, folders, folders.environment(), List.of(folders.written()));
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
