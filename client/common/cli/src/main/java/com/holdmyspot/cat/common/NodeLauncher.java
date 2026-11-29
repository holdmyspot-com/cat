package com.holdmyspot.cat.common;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.ISO_8859_1;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.Set;

/**
 * Recognizes the launcher that {@code npm install --global @openai/codex} puts on {@code PATH}: a script, such as
 * {@code node_modules/@openai/codex/bin/codex.js}, whose first line is {@code #!/usr/bin/env node}. It starts Codex's
 * native executable through {@code node}, which CAT's confined launches do not find, because they search only
 * {@code /usr/bin:/bin}. Such a launch fails late, with {@code env: node: No such file or directory} or a failure to
 * spawn the program, so CAT recognizes the launcher before it launches it and explains what to install instead.
 * <p>
 * A program is the launcher if, once its links are resolved, it is a script whose interpreter is {@code node}, named
 * directly or through {@code env}. A native executable and a script of another interpreter, such as a shell, are not.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 */
public final class NodeLauncher
{
	/**
	 * The most that is read of a script to find its interpreter.
	 */
	private static final int MAXIMUM_LINE_BYTES = 256;
	/**
	 * The names of the interpreters that run Node.js scripts.
	 */
	private static final Set<String> NODE_NAMES = Set.of("node", "nodejs");

	/**
	 * Prevents instantiation.
	 */
	private NodeLauncher()
	{
	}

	/**
	 * Requires that a program is not npm's Node.js launcher.
	 *
	 * @param program the program that CAT's confined launch would start, such as the {@code codex} that {@code PATH}
	 *                finds
	 * @throws NullPointerException if {@code program} is null
	 * @throws IOException          if {@code program} cannot be resolved or read, or is the launcher; the message says
	 *                              that the program is npm's Node.js launcher, that CAT's confined launch cannot run it,
	 *                              and how to fix it
	 */
	public static void requireNative(Path program) throws IOException
	{
		requireThat(program, "program").isNotNull();
		Path real = program.toRealPath();
		Optional<String> shebang = shebang(real);
		if (shebang.isPresent())
			throw new IOException(refusal(real, shebang.orElseThrow()));
	}

	/**
	 * Returns the refusal that explains that a program is npm's Node.js launcher, if it is.
	 *
	 * @param program the program that CAT starts, such as the {@code codex} that {@code PATH} finds
	 * @return the refusal, or empty if {@code program} cannot be resolved or read, or is not the launcher
	 * @throws NullPointerException if {@code program} is null
	 */
	public static Optional<String> refusal(Path program)
	{
		requireThat(program, "program").isNotNull();
		try
		{
			Path real = program.toRealPath();
			Optional<String> shebang = shebang(real);
			if (shebang.isEmpty())
				return Optional.empty();
			return Optional.of(refusal(real, shebang.orElseThrow()));
		}
		catch (IOException _)
		{
			return Optional.empty();
		}
	}

	/**
	 * Returns the sentence that explains that a program is npm's Node.js launcher.
	 *
	 * @param real     the real path of the program
	 * @param shebang  the program's first line
	 * @return the sentence
	 */
	private static String refusal(Path real, String shebang)
	{
		return "The codex on PATH, " + real + ", is npm's Node.js launcher, a script that starts with " + shebang +
			", and CAT's confined launch cannot run it: CAT starts Codex with the search path /usr/bin:/bin, where " +
			"node is missing. Install a native Codex (a release archive or Homebrew), or put the native Codex first on " +
			"PATH, then run the command again.";
	}

	/**
	 * Returns the first line of a script that Node.js runs.
	 *
	 * @param file the real path of a program
	 * @return the first line, or empty if {@code file} is not a script that Node.js runs
	 * @throws IOException if {@code file} cannot be read
	 */
	private static Optional<String> shebang(Path file) throws IOException
	{
		if (!Files.isRegularFile(file))
			return Optional.empty();
		byte[] start;
		try (InputStream input = Files.newInputStream(file))
		{
			start = input.readNBytes(MAXIMUM_LINE_BYTES);
		}
		String text = new String(start, ISO_8859_1);
		if (!text.startsWith("#!"))
			return Optional.empty();
		int end = 0;
		while (end < text.length() && text.charAt(end) != '\n' && text.charAt(end) != '\r')
			++end;
		String line = text.substring(0, end).strip();
		String[] words = line.substring(2).strip().split("\\s+");
		if (words.length == 0)
			return Optional.empty();
		String interpreter = name(words[0]);
		if (interpreter.equals("env"))
		{
			// Skip env's options and the variables that it sets
			int program = 1;
			while (program < words.length && (words[program].startsWith("-") || words[program].contains("=")))
				++program;
			if (program < words.length)
				interpreter = name(words[program]);
			else
				interpreter = "";
		}
		if (NODE_NAMES.contains(interpreter))
			return Optional.of(line);
		return Optional.empty();
	}

	/**
	 * Returns the last name of a program's path.
	 *
	 * @param program the program's path as a script spells it
	 * @return the name after the last slash
	 */
	private static String name(String program)
	{
		return program.substring(program.lastIndexOf('/') + 1);
	}
}
