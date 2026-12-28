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
}
