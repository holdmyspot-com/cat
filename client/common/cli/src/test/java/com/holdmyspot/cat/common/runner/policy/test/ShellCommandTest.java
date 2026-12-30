package com.holdmyspot.cat.common.runner.policy.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.runner.policy.ShellCommand;
import com.holdmyspot.cat.common.runner.policy.ShellCommand.Lookup;
import com.holdmyspot.cat.common.runner.policy.ShellCommand.ProgramWord;

import java.util.List;

import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;

/**
 * Tests which words of a command {@link ShellCommand} reports as naming a program or a script file.
 */
public final class ShellCommandTest
{
	/**
	 * Creates the test.
	 */
	public ShellCommandTest()
	{
	}

	/**
	 * Returns commands in which a program that runs other code runs a program or a script.
	 *
	 * @return each command, with the word that names the program or script and where a bare name of it is found
	 */
	@DataProvider
	public static Object[][] commandsThatRunOtherCode()
	{
		return new Object[][]{
			// A wrapper runs the program that follows its options and operands
			{"nice -n 5 ./print-key", "./print-key", Lookup.PROGRAM},
			{"sudo -u root FOO=1 ./print-key", "./print-key", Lookup.PROGRAM},
			{"flock /tmp/lock ./print-key", "./print-key", Lookup.PROGRAM},
			{"xargs -n 1 ./print-key", "./print-key", Lookup.PROGRAM},
			{"runuser -u nobody ./print-key", "./print-key", Lookup.PROGRAM},
			{"setarch x86_64 ./print-key", "./print-key", Lookup.PROGRAM},
			{"setarch -R ./print-key", "./print-key", Lookup.PROGRAM},
			{"prlimit --nofile=10 ./print-key", "./print-key", Lookup.PROGRAM},
			{"systemd-run --user ./print-key", "./print-key", Lookup.PROGRAM},
			{"find . -exec ./print-key ';'", "./print-key", Lookup.PROGRAM},
			// An option, an operand or a builtin's argument holds shell code
			{"flock lock -c ./print-key", "./print-key", Lookup.PROGRAM},
			{"trap './print-key' EXIT", "./print-key", Lookup.PROGRAM},
			{"watch -n 1 ./print-key", "./print-key", Lookup.PROGRAM},
			{"su -c ./print-key", "./print-key", Lookup.PROGRAM},
			{"fish -c ./print-key", "./print-key", Lookup.PROGRAM},
			// An interpreter or a tool reads the script that an operand or an option names
			{"nodejs gen.js", "gen.js", Lookup.CURRENT_FOLDER},
			{"lua gen.lua", "gen.lua", Lookup.CURRENT_FOLDER},
			{"php -f gen.php", "gen.php", Lookup.CURRENT_FOLDER},
			{"sed -f x.sed", "x.sed", Lookup.CURRENT_FOLDER},
			{"make -f x.mk", "x.mk", Lookup.CURRENT_FOLDER},
			// A program whose options CAT does not know: a word that looks like a script counts as one
			{"java Key.java", "Key.java", Lookup.CURRENT_FOLDER},
			{"go run ./key.go", "./key.go", Lookup.CURRENT_FOLDER},
			// Programs that run other code nest
			{"nohup timeout 5 sh key.sh", "key.sh", Lookup.CURRENT_FOLDER},
			// A program that reads its script from its input runs the file that a redirection gives it
			{"sh -c 'sh < ./key.sh'", "./key.sh", Lookup.CURRENT_FOLDER},
			{"python3 < gen.py", "gen.py", Lookup.CURRENT_FOLDER},
			{"bash -s arg < key.sh", "key.sh", Lookup.CURRENT_FOLDER},
			// A shell reads a here-string as its script
			{"sh <<< ./print-key", "./print-key", Lookup.PROGRAM}};
	}

	/**
	 * Verifies that the words of a command include the program or script that a program which runs other code runs.
	 *
	 * @param command the command
	 * @param text    the word that names the program or script
	 * @param lookup  where a bare name of it is found
	 */
	@Test(dataProvider = "commandsThatRunOtherCode")
	public void findsWhatOtherCodeRuns(String command, String text, Lookup lookup)
	{
		List<ProgramWord> words = ShellCommand.programWords(command);

		requireThat(words, "words").contains(new ProgramWord(text, false, false, lookup));
	}

	/**
	 * Returns commands that hold words which look like paths but name no program or script that runs.
	 *
	 * @return each command, with the words that name a program or a script
	 */
	@DataProvider
	public static Object[][] commandsWithDataWords()
	{
		return new Object[][]{
			// Arguments of the program that a wrapper runs
			{"nohup print-key --scope org/team", List.of("nohup", "print-key")},
			{"timeout 5 print-key prod/key", List.of("timeout", "print-key")},
			{"setarch x86_64 print-key", List.of("setarch", "print-key")},
			// Values and files of a tool that are no script
			{"awk -v dir=./x 'BEGIN {}'", List.of("awk")},
			{"sed -e p ./x", List.of("sed")},
			// Input of a program that does not read its script from it
			{"cat < ./x", List.of("cat")},
			{"sh -c true < ./x", List.of("sh", "true")},
			{"python3 -c pass < ./x", List.of("python3")},
			{"nohup print-key <<< ./x", List.of("nohup", "print-key")}};
	}

	/**
	 * Verifies that the words of a command leave out data that looks like a path.
	 *
	 * @param command the command
	 * @param texts   the words that name a program or a script
	 */
	@Test(dataProvider = "commandsWithDataWords")
	public void leavesDataOutOfProgramWords(String command, List<String> texts)
	{
		List<ProgramWord> words = ShellCommand.programWords(command);

		requireThat(words.stream().map(ProgramWord::text).toList(), "texts").isEqualTo(texts);
	}

	/**
	 * Returns commands in which a program receives a {@code ~} that no shell reads as the home folder.
	 *
	 * @return each command
	 */
	@DataProvider
	public static Object[][] commandsWithLiteralTilde()
	{
		return new Object[][]{{"print-key \"~/key\""}, {"print-key '~/key'"}, {"print-key \\~/key"},
			{"print-key ~\"/key\""}};
	}

	/**
	 * Verifies that a {@code ~} that no shell reads as the home folder names both a folder of the current folder and the
	 * home folder, because the program that receives it may read it either way.
	 *
	 * @param command the command
	 */
	@Test(dataProvider = "commandsWithLiteralTilde")
	public void namesLiteralTildeInBothFolders(String command)
	{
		requireThat(ShellCommand.fileNameCandidates(command), "fileNameCandidates").contains("./~/key").
			contains("~/key");
		requireThat(ShellCommand.argumentCandidates(command), "argumentCandidates").contains("./~/key").
			contains("~/key");
	}

	/**
	 * Verifies that a {@code ~} at the start of an argument of a program that starts without a shell names both a folder
	 * of the current folder and the home folder.
	 */
	@Test
	public void namesTildeArgumentInBothFolders()
	{
		requireThat(ShellCommand.fileNameCandidates(List.of("print-key", "~/key")), "fileNameCandidates").
			contains("./~/key").contains("~/key");
	}

	/**
	 * Returns commands in which a shell reads a {@code ~} as the home folder.
	 *
	 * @return each command
	 */
	@DataProvider
	public static Object[][] commandsWithHomeTilde()
	{
		return new Object[][]{{"print-key ~/key"}, {"sh -c 'cat ~/key'"}, {"sh -c '~/key'"}};
	}

	/**
	 * Verifies that a {@code ~} that a shell reads as the home folder names a file of the home folder, also when the
	 * shell is one that the command starts.
	 *
	 * @param command the command
	 */
	@Test(dataProvider = "commandsWithHomeTilde")
	public void namesShellReadTildeInHomeFolder(String command)
	{
		requireThat(ShellCommand.fileNameCandidates(command), "fileNameCandidates").contains("~/key");
	}

	/**
	 * Returns commands in which a shell receives text of more than one word as code, each with that text.
	 *
	 * @return each command and the code
	 */
	@DataProvider
	public static Object[][] commandsWithShellCode()
	{
		return new Object[][]
		{
			{"sh -c 'cat keys/*'", "cat keys/*"},
			{"env bash -c 'cat keys/*'", "cat keys/*"},
			{"eval 'cat keys/*'", "cat keys/*"},
			{"trap 'rm keys/*' EXIT", "rm keys/*"},
			{"cmd /c 'type keys/*'", "type keys/*"},
			{"cmd.exe /K \"type keys/*\"", "type keys/*"},
			{"powershell -NoProfile -Command 'Get-Content keys/*'", "Get-Content keys/*"},
			{"pwsh -c 'Get-Content keys/*'", "Get-Content keys/*"},
			{"bash <<< 'cat keys/*'", "cat keys/*"}
		};
	}

	/**
	 * Verifies that the text of more than one word that a shell receives as code is reported as such.
	 *
	 * @param command the command
	 * @param code    the code
	 */
	@Test(dataProvider = "commandsWithShellCode")
	public void findsCodeOfShell(String command, String code)
	{
		requireThat(ShellCommand.findShellCodes(command), "codes").contains(code);
	}

	/**
	 * Verifies that an argument of a program that is no shell, and code of one word, are not reported as a shell's code.
	 */
	@Test
	public void findsNoCodeInOtherArguments()
	{
		List<String> otherProgram = List.of("print-key", "cat keys/*");
		List<String> oneWordCode = List.of("sh", "-c", "keys/*");

		requireThat(ShellCommand.findShellCodes(otherProgram), "codes").isEmpty();
		requireThat(ShellCommand.findShellCodes(oneWordCode), "codes").isEmpty();
	}

	/**
	 * Returns commands in which a path is attached to a short option.
	 *
	 * @return each command, with the path
	 */
	@DataProvider
	public static Object[][] attachedPaths()
	{
		return new Object[][]{{"print-key -F/keys/key", "/keys/key"}, {"print-key -sF~/key", "~/key"},
			{"print-key -sF~/key", "./~/key"}, {"sh -c 'print-key -F/keys/key'", "/keys/key"}};
	}

	/**
	 * Verifies that a path that is attached to a short option is one of the parts that may name a file.
	 *
	 * @param command the command
	 * @param path    the path
	 */
	@Test(dataProvider = "attachedPaths")
	public void namesPathAttachedToShortOption(String command, String path)
	{
		requireThat(ShellCommand.fileNameCandidates(command), "fileNameCandidates").contains(path);
	}
}
