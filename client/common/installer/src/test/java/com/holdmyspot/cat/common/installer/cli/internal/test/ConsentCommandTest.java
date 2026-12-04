package com.holdmyspot.cat.common.installer.cli.internal.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.installer.cli.internal.Arguments;
import com.holdmyspot.cat.common.installer.cli.internal.ConsentCommand;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Set;
import org.testng.annotations.Test;

/**
 * Tests the command with which the user allows the change that an install asked for.
 */
public final class ConsentCommandTest
{
	/**
	 * The command runs the same install with the version folder's installer launcher and gives the permission before
	 * the operation, so that it does not start like the install that permission entries allow without asking, and the
	 * installer accepts it.
	 */
	@Test
	public void repeatsInstallWithPermission()
	{
		Path root = Path.of(System.getProperty("cat.installer.test.directory")).toAbsolutePath();
		Path plugin = root.resolve("home/plugins/cache/cat/cat/1.0+b0123456789ab");
		Path home = root.resolve("home");
		Arguments asked = Arguments.parse(new String[]{"--home", home.toString(), "install", "--harness", "harness-a",
			"v1.2"}, Set.of("harness-a"));

		String command = ConsentCommand.of(plugin, Platform.LINUX_X64, asked);

		String launcher = posixWord(plugin.resolve("bin/installer").toString());
		String homeWord = posixWord(home.toString());
		requireThat(command, "command").startsWith(launcher + " --home " + homeWord + " ").
			doesNotStartWith(launcher + " install");
		String[] rest = command.substring(launcher.length() + 1 + "--home ".length() + homeWord.length() + 1).
			split(" ");
		String[] words = new String[rest.length + 2];
		words[0] = "--home";
		words[1] = home.toString();
		System.arraycopy(rest, 0, words, 2, rest.length);
		Arguments allowed = Arguments.parse(words, Set.of("harness-a"));
		requireThat(allowed.createProfile(), "createProfile").isTrue();
		requireThat(allowed.harness(), "harness").isEqualTo("harness-a");
		requireThat(allowed.home(), "home").isEqualTo(home);
		requireThat(allowed.tag(), "tag").isEqualTo("v1.2");
		requireThat(Arrays.asList(words), "words").doesNotContain("");
	}

	/**
	 * A harness home whose path holds a space stays one word for the shell.
	 */
	@Test
	public void quotesHomeWithSpace()
	{
		Path plugin = Path.of("/data/plugins/cache/cat/cat/1.0+b0123456789ab");
		Path home = Path.of("/data/my home");
		Arguments asked = Arguments.parse(new String[]{"--home", home.toString(), "install", "--harness",
			"harness-a"}, Set.of("harness-a"));

		requireThat(ConsentCommand.of(plugin, Platform.LINUX_X64, asked), "command").
			endsWith(" --home '" + home + "' --create-profile install --harness harness-a");
	}

	/**
	 * On Windows, the command runs the launcher as the installer's permission entries name it.
	 */
	@Test
	public void runsWindowsLauncherThroughPowerShell()
	{
		Path plugin = Path.of(System.getProperty("cat.installer.test.directory")).toAbsolutePath().
			resolve("plugin");
		Arguments asked = Arguments.parse(new String[]{"install", "--harness", "harness-a"}, Set.of("harness-a"));

		requireThat(ConsentCommand.of(plugin, Platform.WINDOWS_X64, asked), "command").
			isEqualTo("powershell.exe -NoProfile -NonInteractive -ExecutionPolicy Bypass -File \"" +
				plugin.resolve("bin/installer.ps1") + "\" --create-profile install --harness harness-a");
	}

	/**
	 * The command that allows a change keeps the request to switch the environment, which the install that asked
	 * for the change was given, before the operation, and the installer accepts the command.
	 */
	@Test
	public void keepsSwitchEnvironment()
	{
		// Requirement: R-I106
		Path plugin = Path.of(System.getProperty("cat.installer.test.directory")).toAbsolutePath().
			resolve("plugin");
		Set<String> harnesses = Set.of("harness-a");
		Arguments asked = Arguments.parse(new String[]{"--switch-environment", "install", "--harness", "harness-a"},
			harnesses);

		String command = ConsentCommand.of(plugin, Platform.LINUX_X64, asked);

		String launcher = posixWord(plugin.resolve("bin/installer").toString());
		requireThat(command, "command").
			isEqualTo(launcher + " --create-profile --switch-environment install --harness harness-a");
		Arguments allowed = Arguments.parse(command.substring(launcher.length() + 1).split(" "), harnesses);
		requireThat(allowed.switchEnvironment(), "switchEnvironment").isTrue();
		requireThat(allowed.createProfile(), "createProfile").isTrue();
	}

	/**
	 * The commands that fix a refusal for another environment run the same install, with the options that it was given
	 * before the operation, and the second adds the request to switch the environment. Neither asks for the JSON
	 * result, which is for a program and not for the person that runs the command.
	 */
	@Test
	public void rerunsInstallWithoutAndWithSwitch()
	{
		// Requirement: R-I106
		Path root = Path.of(System.getProperty("cat.installer.test.directory")).toAbsolutePath();
		Path plugin = root.resolve("plugin");
		Path home = root.resolve("harness-home");
		Set<String> harnesses = Set.of("harness-a");
		Arguments asked = Arguments.parse(new String[]{"--home", home.toString(), "--create-profile", "install",
			"--harness", "harness-a", "v1.2", "--json"}, harnesses);

		String same = ConsentCommand.rerun(plugin, Platform.LINUX_X64, asked, false);
		String switched = ConsentCommand.rerun(plugin, Platform.LINUX_X64, asked, true);

		String launcher = posixWord(plugin.resolve("bin/installer").toString());
		String homeWord = posixWord(home.toString());
		requireThat(same, "same").isEqualTo(launcher + " --home " + homeWord +
			" --create-profile install --harness harness-a v1.2");
		requireThat(switched, "switched").isEqualTo(launcher + " --home " + homeWord +
			" --create-profile --switch-environment install --harness harness-a v1.2");
		requireThat(ConsentCommand.rerun(plugin, Platform.WINDOWS_X64, asked, true), "windows").
			startsWith("powershell.exe -NoProfile -NonInteractive -ExecutionPolicy Bypass -File \"" +
				plugin.resolve("bin/installer.ps1") + "\" --home \"" + home + "\" --create-profile " +
				"--switch-environment install ");
	}

	/**
	 * An install that asked for {@code --json} gets a command that asks for it as its last argument, so that a program
	 * that parses the install's result parses the command's, and the command still does not start like the install
	 * that permission entries allow without asking. An install that did not ask gets a command that does not.
	 */
	@Test
	public void keepsJsonRequestLast()
	{
		Path plugin = Path.of(System.getProperty("cat.installer.test.directory")).toAbsolutePath().
			resolve("plugin");
		Set<String> harnesses = Set.of("harness-a");
		Arguments asked = Arguments.parse(new String[]{"install", "--harness", "harness-a", "v1.2", "--json"},
			harnesses);
		Arguments askedFirst = Arguments.parse(new String[]{"--json", "install", "--harness", "harness-a"}, harnesses);
		Arguments person = Arguments.parse(new String[]{"install", "--harness", "harness-a", "v1.2"}, harnesses);

		String command = ConsentCommand.of(plugin, Platform.LINUX_X64, asked);

		String launcher = posixWord(plugin.resolve("bin/installer").toString());
		requireThat(command, "command").isEqualTo(launcher + " --create-profile install --harness harness-a v1.2 --json");
		requireThat(ConsentCommand.of(plugin, Platform.LINUX_X64, askedFirst), "commandOfLeadingJson").
			isEqualTo(launcher + " --create-profile install --harness harness-a --json");
		requireThat(ConsentCommand.of(plugin, Platform.LINUX_X64, person), "commandForPerson").
			doesNotContain("--json");
		Arguments allowed = Arguments.parse(command.substring(launcher.length() + 1).split(" "), harnesses);
		requireThat(allowed.json(), "json").isTrue();
		requireThat(allowed.createProfile(), "createProfile").isTrue();
	}

	/**
	 * Returns the word that a POSIX shell reads as a path: the path itself, or, when it holds the backslashes of a
	 * Windows path that the shell would take as escapes, the path in single quotes.
	 *
	 * @param path a path that holds no space or single quote
	 * @return the word
	 */
	private static String posixWord(String path)
	{
		if (path.indexOf('\\') >= 0)
			return "'" + path + "'";
		return path;
	}
}
