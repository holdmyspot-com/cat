package com.holdmyspot.cat.codex.runner;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.common.CommandLineArguments;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.runner.policy.SessionRefusedException;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * The token command of a model provider that runs another command with a given command search path.
 * <p>
 * Codex starts a provider's token command with its own environment, and the provider's settings name no variable to
 * change. Except on Windows, {@code env} therefore sets {@code PATH} and becomes the command. Windows has no
 * {@code env}, so this program, which the Java program of the runtime that runs the runner runs, starts the command
 * with that {@code PATH} and exits with its status.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 */
public final class CodexSearchPathCommand
{
	/**
	 * The characters that {@code cmd.exe} can change in an argument of a batch file.
	 */
	private static final String BATCH_METACHARACTERS = "%\"&|<>^";
	/**
	 * The characters that each word of this program's arguments starts with, so that an empty word is still an
	 * argument.
	 */
	private static final String WORD_PREFIX = ".";

	/**
	 * Prevents construction.
	 */
	private CodexSearchPathCommand()
	{
	}

	/**
	 * Returns the command that runs a command with a command search path.
	 * <p>
	 * On Windows, the words reach this program encoded, so that neither Windows nor the Java launcher changes them.
	 *
	 * @param named      the words with which a refusal names the command
	 * @param env        the absolute path of {@code env}, or {@code null} on Windows
	 * @param searchPath the {@code PATH} that the command receives
	 * @param command    the absolute path of the command's program, followed by its arguments
	 * @param platform   the platform that the command runs on
	 * @param javaHome   the home folder of the runtime that runs the runner
	 * @param modulePath the module path that the runner's program was started with, or {@code null} if its modules
	 *                   are in the runtime
	 * @return the invocation, whose program is {@code env} or, on Windows, the runtime's Java program
	 * @throws NullPointerException     if any of the arguments other than {@code env} and {@code modulePath} are null
	 * @throws IllegalArgumentException if {@code command} is empty
	 * @throws IllegalArgumentException if the platform is not Windows and {@code env} is null
	 * @throws SessionRefusedException  if the platform is not Windows and the program's path holds {@code =}, which
	 *                                  {@code env} reads as a variable
	 * @throws SessionRefusedException  if the platform is Windows, the program is a batch file and an argument holds a
	 *                                  character that {@code cmd.exe} can change: {@code % " & | < > ^}
	 */
	public static CodexKeyFileCommand.Invocation invocation(String named, Path env, String searchPath,
		List<String> command, Platform platform, Path javaHome, String modulePath) throws SessionRefusedException
	{
		requireThat(named, "named").isNotNull();
		requireThat(searchPath, "searchPath").isNotNull();
		requireThat(command, "command").isNotEmpty();
		requireThat(platform, "platform").isNotNull();
		requireThat(javaHome, "javaHome").isNotNull();
		String program = command.getFirst();
		if (!platform.isWindows())
		{
			requireThat(env, "env").isNotNull();
			if (program.contains("="))
			{
				throw new SessionRefusedException("CAT does not start the session: " + named + " runs " + program +
					", a path that holds =. Move the program to a folder whose path holds no =, then start the session " +
					"again.");
			}
			List<String> arguments = new ArrayList<>(List.of("PATH=" + searchPath));
			arguments.addAll(command);
			return new CodexKeyFileCommand.Invocation(env.toString(), arguments);
		}
		requireUnchangedBatchArguments(named, command);
		List<String> words = new ArrayList<>(List.of(encode(searchPath)));
		for (String word : command)
			words.add(encode(word));
		return CodexKeyFileCommand.bundled(CodexSearchPathCommand.class, words, platform, javaHome, modulePath);
	}

	/**
	 * Requires that a batch file receives its arguments as they are written.
	 *
	 * @param named   the words with which a refusal names the command
	 * @param command the command's program, followed by its arguments
	 * @throws SessionRefusedException if the program is a batch file and an argument holds a character that
	 *                                 {@code cmd.exe} can change
	 */
	private static void requireUnchangedBatchArguments(String named, List<String> command)
		throws SessionRefusedException
	{
		String program = command.getFirst();
		String lowerCase = program.toLowerCase(Locale.ROOT);
		if (!(lowerCase.endsWith(".cmd") || lowerCase.endsWith(".bat")))
			return;
		for (String argument : command.subList(1, command.size()))
		{
			if (argument.chars().anyMatch(character -> BATCH_METACHARACTERS.indexOf(character) >= 0))
			{
				throw new SessionRefusedException("CAT does not start the session: " + named + " runs the batch file " +
					program + " with the argument " + argument + ", which cmd.exe can change. Remove the characters % \" " +
					"& | < > ^ from the arguments, then start the session again.");
			}
		}
	}

	/**
	 * Encodes a word of this program's arguments in characters that a Windows command line passes unchanged.
	 *
	 * @param word the word
	 * @return the encoded word
	 */
	private static String encode(String word)
	{
		return WORD_PREFIX + Base64.getUrlEncoder().encodeToString(word.getBytes(UTF_8));
	}

	/**
	 * Runs a command with a command search path, with this process's standard streams, and exits with its status.
	 * Exits with status 1 and a message on standard error if the arguments are not as {@link #invocation} writes them
	 * or the command cannot be run.
	 *
	 * @param args the search path, the command's program and its arguments, each as {@link #invocation} encodes it
	 */
	public static void main(String[] args)
	{
		args = CommandLineArguments.recover(args);
		if (args.length < 2)
			System.exit(refuseArguments("Too few arguments: it takes a search path and a program."));
		System.exit(run(args, Platform.current()));
	}

	/**
	 * Reports arguments that {@link #invocation} does not write.
	 *
	 * @param problem what is wrong with the arguments
	 * @return the exit status of the refusal
	 */
	private static int refuseArguments(String problem)
	{
		System.err.println(problem);
		System.err.println("Usage: " + CodexSearchPathCommand.class.getName() + " <search path> <program> " +
			"[argument]..., each argument as CAT encodes it");
		return 1;
	}

	/**
	 * Runs the command that this program's arguments name.
	 *
	 * @param args     the encoded search path, program and arguments
	 * @param platform the platform that this program runs on
	 * @return the command's exit status, or 1 if it cannot be run
	 */
	private static int run(String[] args, Platform platform)
	{
		List<String> words = new ArrayList<>();
		for (String argument : args)
		{
			Optional<String> decoded = decode(argument);
			if (decoded.isEmpty())
				return refuseArguments("Unsupported argument: " + argument + " is not an encoded word.");
			String word = decoded.get();
			// Java quotes no double quote inside an argument that it passes to a Windows program
			boolean needsQuotes = platform.isWindows() && !words.isEmpty() &&
				(word.isEmpty() || word.contains(" ") || word.contains("\t") || word.contains("\""));
			if (needsQuotes)
				word = CommandLineArguments.quote(word);
			words.add(word);
		}
		ProcessBuilder builder = new ProcessBuilder(words.subList(1, words.size())).inheritIO();
		builder.environment().put("PATH", words.getFirst());

		try (Process process = builder.start())
		{
			return process.waitFor();
		}
		catch (IOException e)
		{
			System.err.println("Cannot run " + words.get(1) + ": " + e.getMessage());
			return 1;
		}
		catch (InterruptedException _)
		{
			Thread.currentThread().interrupt();
			return 1;
		}
	}

	/**
	 * Decodes a word of this program's arguments.
	 *
	 * @param argument the argument
	 * @return the word, or an empty value if {@link #encode} does not write the argument
	 */
	private static Optional<String> decode(String argument)
	{
		if (!argument.startsWith(WORD_PREFIX))
			return Optional.empty();
		try
		{
			return Optional.of(new String(Base64.getUrlDecoder().decode(argument.substring(WORD_PREFIX.length())), UTF_8));
		}
		catch (IllegalArgumentException _)
		{
			return Optional.empty();
		}
	}
}
