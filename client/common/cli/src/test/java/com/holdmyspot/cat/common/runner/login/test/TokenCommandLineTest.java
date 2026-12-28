package com.holdmyspot.cat.common.runner.login.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static org.testng.Assert.expectThrows;

import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.runner.login.CodexLoginPlan;
import com.holdmyspot.cat.common.runner.login.LoginRefusal;
import com.holdmyspot.cat.common.runner.login.TokenCommandLine;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;

/**
 * Tests the command line that starts a source's token command: on Windows, a batch file is started through
 * {@code cmd.exe} and refused when its path or an argument holds a character that {@code cmd.exe} interprets, and
 * every other program receives its arguments whatever they hold.
 */
public final class TokenCommandLineTest
{
	private static final String SETTING = "model_providers.fixture.auth";

	/**
	 * Creates the test.
	 */
	public TokenCommandLineTest()
	{
	}

	/**
	 * Returns the characters that a batch file's command line must not hold.
	 *
	 * @return one row per character: the character, the text that a refusal names it with, and the text that a refusal
	 *   shows in its place inside a path
	 */
	@DataProvider(name = "refusedCharacters")
	public Object[][] refusedCharacters()
	{
		return new Object[][]
			{
				{'%', "'%'", "%"},
				{'"', "'\"'", "\""},
				{'&', "'&'", "&"},
				{'|', "'|'", "|"},
				{'<', "'<'", "<"},
				{'>', "'>'", ">"},
				{'^', "'^'", "^"},
				{',', "','", ","},
				{'\r', "a carriage return", "<carriage return>"},
				{'\n', "a line feed", "<line feed>"}
			};
	}

	/**
	 * Verifies that a batch file with an argument that holds an interpreted character is refused, naming the character,
	 * the argument's position and the setting that holds it, but not the argument's value. The refusal holds no line
	 * break.
	 *
	 * @param character the character
	 * @param named     the text that the refusal names the character with
	 * @param shown     the text that the refusal shows in the character's place inside a path
	 * @throws IOException if the fixture cannot be created
	 */
	@Test(dataProvider = "refusedCharacters")
	public void refusesCharacterInArgument(char character, String named, String shown)
		throws IOException
	{
		// Requirement: R-I19
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(Files.createTempDirectory("token-line-"));
			Path file = batchFile(home, "token.cmd");
			CodexLoginPlan.Command command = command(home, file.toString(),
				List.of("--scope", "hidden-start" + character + "hidden-end"), Optional.empty());

			LoginRefusal refusal = expectThrows(LoginRefusal.class,
				() -> TokenCommandLine.words(command, Platform.WINDOWS_X64, Map.of()));
			requireThat(refusal.getMessage(), "refusal").contains(named).contains("argument 2").
				contains(SETTING + ".args").contains(home.toString()).doesNotContain("hidden").doesNotContain("\r").
				doesNotContain("\n");
		}
	}

	/**
	 * Verifies that a batch file whose path holds an interpreted character is refused, naming the character, the path
	 * and the setting that names the file. The refusal holds no line break, so it shows a line break of the path in
	 * words.
	 *
	 * @param character the character
	 * @param named     the text that the refusal names the character with
	 * @param shown     the text that the refusal shows in the character's place inside the path
	 * @throws IOException if the fixture cannot be created
	 */
	@Test(dataProvider = "refusedCharacters")
	public void refusesCharacterInPath(char character, String named, String shown)
		throws IOException
	{
		// Requirement: R-I19
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(Files.createTempDirectory("token-line-"));
			String program = "tools" + character + "bin/token.cmd";
			CodexLoginPlan.Command command = command(home, program, List.of(), Optional.empty());

			LoginRefusal refusal = expectThrows(LoginRefusal.class,
				() -> TokenCommandLine.words(command, Platform.WINDOWS_X64, Map.of()));
			requireThat(refusal.getMessage(), "refusal").contains(named).contains("path").
				contains("tools" + shown + "bin/token.cmd").contains(SETTING + ".command").doesNotContain("\r").
				doesNotContain("\n");
		}
	}

	/**
	 * Verifies that a batch file is refused when the folder that completes its path, rather than the text that names it,
	 * holds an interpreted character: the command's working directory, or a folder of {@code PATH}.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void refusesCharacterInFolder() throws IOException
	{
		// Requirement: R-I19
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(Files.createTempDirectory("token-line-"));
			Path folder = Files.createDirectory(home.resolve("r&d"));
			Path file = batchFile(folder, "token.cmd");
			CodexLoginPlan.Command relative = command(home, "./token.cmd", List.of(), Optional.of(folder));
			CodexLoginPlan.Command searched = command(home, "token.cmd", List.of(), Optional.empty());

			for (CodexLoginPlan.Command command : List.of(relative, searched))
			{
				LoginRefusal refusal = expectThrows(LoginRefusal.class,
					() -> TokenCommandLine.words(command, Platform.WINDOWS_X64, Map.of("Path", folder.toString())));
				requireThat(refusal.getMessage(), command.program()).contains("'&'").contains("r&d").
					contains(file.getFileName().toString()).contains(SETTING + ".command");
			}
		}
	}

	/**
	 * Returns the names of batch files, each with the name of the file that Windows opens for it.
	 *
	 * @return the program's name and the file's name, one pair per row
	 */
	@DataProvider(name = "batchNames")
	public Object[][] batchNames()
	{
		return new Object[][]
			{
				{"token.cmd", "token.cmd"},
				{"token.bat", "token.bat"},
				{"TOKEN.CMD", "TOKEN.CMD"},
				{"token.Bat", "token.Bat"},
				// Windows drops the dots and spaces that end a file's name
				{"token.cmd.", "token.cmd"},
				{"token.bat . ", "token.bat"}
			};
	}

	/**
	 * Verifies that each form of a batch file's name is treated as a batch file.
	 *
	 * @param program the program that the command names
	 * @param name    the file that Windows opens for it
	 * @throws IOException if the fixture cannot be created
	 */
	@Test(dataProvider = "batchNames")
	public void refusesEveryBatchName(String program, String name) throws IOException
	{
		// Requirement: R-I19
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(Files.createTempDirectory("token-line-"));
			batchFile(home, name);
			CodexLoginPlan.Command command = command(home, home + "/" + program, List.of("a&b"), Optional.empty());

			LoginRefusal refusal = expectThrows(LoginRefusal.class,
				() -> TokenCommandLine.words(command, Platform.WINDOWS_X64, Map.of()));
			requireThat(refusal.getMessage(), "refusal").withContext(program, "program").contains("'&'").
				contains("argument 1");
		}
	}

	/**
	 * Verifies that an allowed batch file in a folder whose name holds spaces and parentheses is started through
	 * {@code cmd.exe}, with the file and each argument quoted inside the outer quotes that {@code /s} removes.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void startsBatchFileThroughCommandInterpreter() throws IOException
	{
		// Requirement: R-I19
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(Files.createTempDirectory("token-line-"));
			Path folder = Files.createDirectory(home.resolve("Program Files (x86)"));
			Path file = batchFile(folder, "token.cmd").toAbsolutePath();
			CodexLoginPlan.Command command = command(home, file.toString(),
				List.of("a b", "", "--scope=(x)!", "folder\\"), Optional.empty());

			List<String> words = TokenCommandLine.words(command, Platform.WINDOWS_X64,
				Map.of("systemroot", "D:/Windows"));
			requireThat(words, "words").isEqualTo(List.of(Path.of("D:/Windows/System32/cmd.exe").toString(), "/d",
				"/v:off", "/s", "/c", "\"\"" + file + "\" \"a b\" \"\" \"--scope=(x)!\" \"folder\\\\\"\""));
		}
	}

	/**
	 * Verifies that a relative path of a batch file starts at the command's working directory, and that a bare name is
	 * found in the folders of {@code PATH}.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void startsBatchFileByItsFullPath() throws IOException
	{
		// Requirement: R-I19
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(Files.createTempDirectory("token-line-")).toAbsolutePath();
			Path working = Files.createDirectory(home.resolve("working"));
			Path tools = Files.createDirectory(working.resolve("tools"));
			Path file = batchFile(tools, "token.cmd");
			Map<String, String> environment = Map.of("Path", home.resolve("absent") + ";" + tools,
				"PathExt", ".EXE");
			CodexLoginPlan.Command relative = command(home, "tools/token.cmd", List.of(), Optional.of(working));
			CodexLoginPlan.Command bare = command(home, "token.cmd", List.of(), Optional.empty());

			for (CodexLoginPlan.Command command : List.of(relative, bare))
			{
				List<String> words = TokenCommandLine.words(command, Platform.WINDOWS_X64, environment);
				requireThat(words.getLast(), command.program()).isEqualTo("\"\"" + file + "\"\"");
				requireThat(words.getFirst(), "interpreter").isEqualTo(Path.of("C:\\Windows").
					resolve("System32/cmd.exe").toString());
			}
		}
	}

	/**
	 * Verifies that a batch file that does not exist is refused as a command that cannot run.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void refusesMissingBatchFile() throws IOException
	{
		// Requirement: R-I19
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(Files.createTempDirectory("token-line-"));
			// The last program is a path that no platform can name
			for (String program : List.of("missing.cmd", "tools/missing.cmd", "tools/\0.cmd"))
			{
				CodexLoginPlan.Command command = command(home, program, List.of(), Optional.empty());

				LoginRefusal refusal = expectThrows(LoginRefusal.class,
					() -> TokenCommandLine.words(command, Platform.WINDOWS_X64, Map.of()));
				requireThat(refusal.getMessage(), program).contains(program).contains("cannot run").
					contains(SETTING + ".command");
			}
		}
	}

	/**
	 * Verifies that a program that Windows starts without {@code cmd.exe} receives arguments and a path that hold every
	 * character that a batch file is refused for.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void otherProgramsTakeEveryCharacter() throws IOException
	{
		// Requirement: R-I19
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(Files.createTempDirectory("token-line-"));
			for (String program : List.of("token.exe", "token", "token.cmd.exe", "C:/a&b^c%d,e/token.exe"))
			{
				CodexLoginPlan.Command command = command(home, program, List.of("%\"&|<>^,\r\n"),
					Optional.empty());

				requireThat(TokenCommandLine.words(command, Platform.WINDOWS_X64, Map.of()), program).
					isEqualTo(List.of(program, "\"%\\\"&|<>^,\r\n\""));
			}
		}
	}

	/**
	 * Verifies that outside Windows a program whose name ends like a batch file's receives its arguments unchanged.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void passesArgumentsUnchangedOutsideWindows() throws IOException
	{
		// Requirement: R-I19
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(Files.createTempDirectory("token-line-"));
			CodexLoginPlan.Command command = command(home, "a&b/token.cmd", List.of("%\"&|<>^,\r\n"),
				Optional.empty());

			requireThat(TokenCommandLine.words(command, Platform.LINUX_X64, Map.of()), "words").
				isEqualTo(List.of("a&b/token.cmd", "%\"&|<>^,\r\n"));
		}
	}

	/**
	 * Writes a batch file.
	 *
	 * @param folder the folder
	 * @param name   the file's name
	 * @return the file
	 * @throws IOException if the file cannot be written
	 */
	private static Path batchFile(Path folder, String name) throws IOException
	{
		return Files.writeString(folder.resolve(name), "@echo off\r\n");
	}

	/**
	 * Returns a token command.
	 *
	 * @param home      the source home
	 * @param program   the program's name or path
	 * @param arguments the program's arguments
	 * @param directory the command's working directory
	 * @return the command
	 */
	private static CodexLoginPlan.Command command(Path home, String program, List<String> arguments,
		Optional<Path> directory)
	{
		return new CodexLoginPlan.Command(SETTING, program, arguments, directory, 30_000, 300_000, home);
	}
}
