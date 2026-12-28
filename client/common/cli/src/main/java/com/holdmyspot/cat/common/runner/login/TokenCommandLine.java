package com.holdmyspot.cat.common.runner.login;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.CommandLineArguments;
import com.holdmyspot.cat.common.Platform;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.StringJoiner;
import java.util.TreeMap;
import java.util.regex.Pattern;

/**
 * The command line that starts a source's token command on a platform.
 * <p>
 * Windows runs a batch file ({@code .cmd} or {@code .bat}) through {@code cmd.exe}, which reads the command line again,
 * so a batch file is refused when its path or an argument holds {@code % " & | < > ^ ,} or a line break. An allowed
 * batch file is started through {@code cmd.exe} by name, with its whole command line inside one more pair of quotes:
 * when a launch names the batch file as its program, {@code cmd.exe} can remove the first and last quote of that
 * launch's command line, which breaks a path that holds a space or parentheses.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 */
public final class TokenCommandLine
{
	/**
	 * The characters that a batch file's path and arguments must not hold, because {@code cmd.exe} can expand
	 * ({@code %}), unquote ({@code "}), run or redirect ({@code & | < >}), escape ({@code ^}), split ({@code ,}) or cut
	 * the command line (carriage return and line feed) at them.
	 */
	private static final String INTERPRETED_CHARACTERS = "%\"&|<>^,\r\n";
	private static final Pattern BATCH_FILE_NAME = Pattern.compile("(?is).*\\.(?:cmd|bat)");
	private static final Pattern TRAILING_DOTS_AND_SPACES = Pattern.compile("[. ]+$");

	/**
	 * Returns the words that a process launch takes to run a token command.
	 * <p>
	 * On Windows, a program whose name ends in {@code .cmd} or {@code .bat}, in any letter case and with or without
	 * trailing dots and spaces, is a batch file. A relative path of a batch file starts at the command's working
	 * directory, or at the source home when the command has none, and a bare name is found in the folders of
	 * {@code PATH}.
	 *
	 * @param command     the command
	 * @param platform    the platform that runs the command
	 * @param environment the environment of the command's process
	 * @return the program followed by its arguments, or, for a batch file on Windows, {@code cmd.exe} followed by its
	 *   options and the batch file's command line
	 * @throws NullPointerException if any of the arguments are null
	 * @throws LoginRefusal         if the program is a batch file on Windows and its path or an argument holds one of
	 *                              {@code % " & | < > ^ ,} or a line break, or no file is found for it
	 */
	public static List<String> words(CodexLoginPlan.Command command, Platform platform,
		Map<String, String> environment) throws LoginRefusal
	{
		requireThat(command, "command").isNotNull();
		requireThat(platform, "platform").isNotNull();
		requireThat(environment, "environment").isNotNull();
		if (platform.isWindows())
		{
			// Windows drops the dots and spaces that end a file's name
			String program = TRAILING_DOTS_AND_SPACES.matcher(command.program()).replaceFirst("");
			if (BATCH_FILE_NAME.matcher(program).matches())
				return batchFileWords(command, program, platform, platform.environment(environment));
		}
		List<String> words = new ArrayList<>();
		words.add(command.program());
		for (String argument : command.arguments())
		{
			// Java would pass an argument that holds a space or a quote to a Windows program without escaping its
			// quotes, and an empty one as nothing
			if (platform.isWindows())
				words.add(CommandLineArguments.quote(argument));
			else
				words.add(argument);
		}
		return words;
	}

	/**
	 * Returns the words that start a batch file.
	 *
	 * @param command     the command
	 * @param program     the batch file's name or path
	 * @param platform    the Windows platform
	 * @param environment the environment of the command's process, whose names match regardless of case
	 * @return the words
	 * @throws LoginRefusal if the file's path or an argument holds an interpreted character, or no file is found
	 */
	private static List<String> batchFileWords(CodexLoginPlan.Command command, String program, Platform platform,
		Map<String, String> environment) throws LoginRefusal
	{
		// Checked before the file is looked up, since Windows cannot name a path that holds some of these characters
		requireNoInterpretedCharacterInPath(command, program);
		requireNoInterpretedCharacterInArguments(command);
		Path file = findBatchFile(command, program, platform, environment);
		// The working directory or PATH can add characters that the program's text lacks
		requireNoInterpretedCharacterInPath(command, file.toString());

		StringJoiner commandLine = new StringJoiner(" ", "\"", "\"");
		commandLine.add(CommandLineArguments.quote(file.toString()));
		for (String argument : command.arguments())
			commandLine.add(CommandLineArguments.quote(argument));
		Path interpreter = Path.of(environment.getOrDefault("SystemRoot", "C:\\Windows")).resolve("System32/cmd.exe");
		// /d runs no AutoRun command first, /v:off keeps ! as it is, and /s removes exactly the outer quotes
		return List.of(interpreter.toString(), "/d", "/v:off", "/s", "/c", commandLine.toString());
	}

	/**
	 * Refuses a batch file whose path holds an interpreted character.
	 *
	 * @param command the command
	 * @param path    the batch file's path
	 * @throws LoginRefusal if the path holds an interpreted character
	 */
	private static void requireNoInterpretedCharacterInPath(CodexLoginPlan.Command command, String path)
		throws LoginRefusal
	{
		OptionalInt character = findInterpretedCharacter(path);
		if (character.isEmpty())
			return;
		throw new LoginRefusal(("CAT does not run the token command of the source home %s: the path of its batch " +
			"file, %s, holds %s. cmd.exe reads a batch file's command line again, so that character " +
			"can change the command or run another one. Move the batch file to a folder whose path holds no line break " +
			"and none of %s and name it in %s.command of the source's config.toml, or name a program that is not a " +
			"batch file there.").formatted(command.home(), showLineBreaks(path), describe(character.getAsInt()),
			String.join(" ", INTERPRETED_CHARACTERS.replace("\r", "").replace("\n", "").split("")), command.setting()));
	}

	/**
	 * Refuses a batch file's arguments that hold an interpreted character. The refusal holds no argument, since an
	 * argument may be a secret.
	 *
	 * @param command the command
	 * @throws LoginRefusal if an argument holds an interpreted character
	 */
	private static void requireNoInterpretedCharacterInArguments(CodexLoginPlan.Command command) throws LoginRefusal
	{
		List<String> arguments = command.arguments();
		for (int i = 0; i < arguments.size(); ++i)
		{
			OptionalInt character = findInterpretedCharacter(arguments.get(i));
			if (character.isPresent())
			{
				int position = i + 1;
				throw new LoginRefusal(("CAT does not run the token command of the source home %s: it is a batch file, " +
					"and argument %d holds %s. cmd.exe reads a batch file's command line again, so that " +
					"character can change the command or run another one. Remove the character from that argument in " +
					"%s.args of the source's config.toml, pass the value in a file that the batch file reads, or name a " +
					"program that is not a batch file in %s.command.").formatted(command.home(), position,
					describe(character.getAsInt()), command.setting(), command.setting()));
			}
		}
	}

	/**
	 * Returns the first character of a text that {@code cmd.exe} interprets.
	 *
	 * @param text the text
	 * @return the character, or empty if the text holds none
	 */
	private static OptionalInt findInterpretedCharacter(String text)
	{
		return text.chars().filter(character -> INTERPRETED_CHARACTERS.indexOf(character) != -1).findFirst();
	}

	/**
	 * Returns the words that name an interpreted character in a refusal, which holds no line break.
	 *
	 * @param character the character
	 * @return the words
	 */
	private static String describe(int character)
	{
		return switch (character)
		{
			case '\r' -> "a carriage return";
			case '\n' -> "a line feed";
			default -> "the character '" + Character.toString(character) + "'";
		};
	}

	/**
	 * Returns a path with each line break written in words, so that a refusal can show it.
	 *
	 * @param path the path
	 * @return the path to show
	 */
	private static String showLineBreaks(String path)
	{
		return path.replace("\r", "<carriage return>").replace("\n", "<line feed>");
	}

	/**
	 * Returns the full path of a batch file.
	 *
	 * @param command     the command
	 * @param program     the batch file's name or path
	 * @param platform    the Windows platform
	 * @param environment the environment of the command's process
	 * @return the path
	 * @throws LoginRefusal if no file is found
	 */
	private static Path findBatchFile(CodexLoginPlan.Command command, String program, Platform platform,
		Map<String, String> environment) throws LoginRefusal
	{
		String refusal = "The token command " + command.program() + " of the source home " + command.home() +
			" cannot run: CAT finds no batch file by that name. Correct " + command.setting() + ".command in the " +
			"source's config.toml.";
		Optional<Path> file = Optional.empty();
		try
		{
			if (program.contains("\\") || program.contains("/"))
				file = Optional.of(command.directory().orElse(command.home()).resolve(program));
			else
			{
				// The search tries only the extensions of PATHEXT, which need not list the one that the program names
				Map<String, String> variables = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
				variables.putAll(environment);
				variables.put("PATHEXT", ".BAT;.CMD");
				String found = platform.findProgram(program, variables);
				// The search returns the name itself when no folder holds it
				if (!found.equals(program))
					file = Optional.of(Path.of(found).toAbsolutePath());
			}
		}
		catch (InvalidPathException e)
		{
			throw new LoginRefusal(refusal, e);
		}
		if (file.isEmpty() || !Files.isRegularFile(file.get()))
			throw new LoginRefusal(refusal);
		return file.get();
	}

	/**
	 * Prevents instantiation.
	 */
	private TokenCommandLine()
	{
	}
}
