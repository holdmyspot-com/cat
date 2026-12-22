package com.holdmyspot.cat.codex;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.SessionDirectory;
import com.holdmyspot.cat.common.TemporaryDirectories;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.PrintStream;
import java.io.UncheckedIOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.MatchResult;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Replaces a {@code run-part} or {@code read-part} result that Codex cut with the command that prints the same part
 * again, and deletes a {@code run-part} output once the agent has seen its last part and every part that Codex cut.
 * <p>
 * Both programs print parts that Codex shows whole unless the agent sets {@code max_output_tokens}, in which case Codex
 * removes lines from the middle of the part. Codex shows this hook the result after its cut but not the call's
 * {@code max_output_tokens}, so the hook recognizes a cut by Codex's markers. It returns a blocking decision, whose
 * reason Codex shows the model in place of the whole result: a line that says the output was cut off because the
 * agent set {@code max_output_tokens}, and names the {@code read-part} command that prints the same part again from
 * the saved output. A cut result that does not end with a part's closing line names the agent's command instead. The
 * hook deletes nothing after a cut, so that the command still finds the saved output.
 * <p>
 * When a cut result ends with a part's closing line that names a file that {@code run-part} saved, the hook also
 * records the position at which the part starts, as an empty file in the output's folder. A {@code read-part} result
 * that Codex did not cut, that ends with a part's closing line and whose command starts at a recorded position of the
 * file that the line names, clears that record. A cut result without a closing line names no part, so the hook records
 * nothing for it.
 * <p>
 * A command does not tell where the cut part started when it runs {@code read-part} more than once, or when the word in
 * the position's place is not a literal position, such as a variable. After such a cut, the hook records that a part at
 * an unknown position was cut. No result clears that record, so the output stays. An uncut result of a command that
 * runs {@code read-part} more than once clears nothing. The words of a call end at an unquoted line break, at a
 * redirection or at a character that ends a command, and a call that names no position among them starts at {@code 1}.
 * Text in the here-document of a {@code run-part} command, or in PowerShell in the here-string that is piped to it, is
 * not a call.
 * <p>
 * A result that ends with a line that starts with {@code [End of output. Not saved:} and ends with {@code ]}, or with
 * the line {@code [End of output]}, comes from a {@code run-part} that could not save the output. Codex cuts such a
 * result when it is longer than Codex's own limit, whether or not the agent set
 * {@code max_output_tokens}, and no saved file holds the lines that it removed, so the hook passes the result
 * unchanged, cut or not, and deletes nothing.
 * <p>
 * A result that Codex did not cut and that ends with {@code [End of <path>. The file was deleted]} shows the agent the
 * whole last part of a saved output. When {@code <path>} is a file that {@code run-part} saved and no cut part of it is
 * recorded, the hook deletes the files of its folder and leaves the result unchanged, since that line already tells the
 * agent that the file is gone. In a CAT session directory, it keeps the folder and creates the empty file
 * {@code <path>.deleted} in it, from which {@code read-part} knows why the output is gone; the folder is removed with
 * the session directory. Elsewhere, where no CAT session removes it, the hook removes the folder too and keeps no
 * record of the deletion. While a cut part is recorded, the output stays; a part that more parts follow never deletes
 * it, even when it clears the last record, so the output stays until its last part is read again. Output whose last
 * part the agent never sees uncut, or one of whose cut parts it never reads again uncut, stays, as does all output
 * while Codex runs no hooks: in a CAT session directory until that directory is removed, and elsewhere until something
 * else cleans the temporary folder. Every other result passes unchanged.
 * <p>
 * The hooks of commands that run at once may run at once, on the same saved output too: none of them loses another's
 * record, and each of those that delete the output succeeds. A cut part whose hook runs while or after another hook
 * deletes the output cannot be read again, and {@code read-part} then reports that the output is gone.
 */
public final class CodexPostToolUseHook
{
	private static final String EVENT_NAME = "PostToolUse";
	private static final int MAXIMUM_EVENT_BYTES = 1_048_576;
	/**
	 * Codex's markers of a result whose middle it removed.
	 */
	private static final Pattern CUT = Pattern.compile("\\A\\s*Warning: truncated output|…\\d+ tokens truncated…");
	/**
	 * The line that ends a part that more parts follow: the command that prints the next part, then its position.
	 */
	private static final Pattern NEXT_PART = Pattern.compile("\n\\[(?:The last line continues at the start of " +
		"the next part\\. )?More output follows: [0-9]+ of the output's [0-9]+ bytes remain, in at least [0-9]+ more " +
		"parts?\\. To read the next part, run: (?<command>.+) \\S+]\\s*\\z");
	/**
	 * The line that ends the last part, which is the only line of an empty output: the saved file's path.
	 */
	private static final Pattern LAST_PART = Pattern.compile("(?:\\A|\n)\\[End of (?<path>[^\n]+)\\. The file was " +
		"deleted]\\s*\\z");
	/**
	 * The line that ends the output of a {@code run-part} that could not save the output:
	 * {@code [End of output. Not saved: <reasons>]}, or {@code [End of output]}, which earlier releases printed and
	 * which a result can still end with while a session's {@code run-part} is from such a release.
	 */
	private static final Pattern UNSAVED_END = Pattern.compile("(?:\\A|\n)(?:" + Pattern.quote("[End of output]") +
		"|" + Pattern.quote(CodexRunPart.UNSAVED_END_START) + "[^\n]*])\\s*\\z");
	/**
	 * The program that a command runs, and the folder that holds both programs. The program's path may be quoted, in
	 * which case it may hold spaces, and on Windows it ends with {@code .cmd}.
	 */
	private static final Pattern SCRIPT = Pattern.compile("['\"](?<quotedFolder>[^'\"\n]*[/\\\\]bin[/\\\\])" +
		"(?<quotedName>run-part|read-part)(?:\\.cmd)?['\"]|(?<folder>[^\\s'\"]*[/\\\\]bin[/\\\\])" +
		"(?<name>run-part|read-part)(?:\\.cmd)?(?=\\s|$)");
	/**
	 * A position that {@code read-part} prints: {@code <line>} or {@code <line>:<byte>}.
	 */
	private static final Pattern POSITION = Pattern.compile("[1-9][0-9]*(?::[1-9][0-9]*)?");
	/**
	 * The number of a file descriptor that starts a redirection, such as the {@code 2} of {@code 2>&1}, which a shell
	 * does not pass to the program as an argument.
	 */
	private static final Pattern REDIRECTED_DESCRIPTOR = Pattern.compile("(?<=\\s)[0-9]+(?=[<>])");
	/**
	 * In PowerShell, the number or {@code *} of a stream that starts a redirection, such as the {@code *} of
	 * {@code *>&1}.
	 */
	private static final Pattern REDIRECTED_STREAM = Pattern.compile("(?<=\\s)[1-6*](?=>)");
	/**
	 * A backslash and line break with which a POSIX shell continues a line: the backslash is not itself escaped.
	 */
	private static final Pattern POSIX_CONTINUATION = Pattern.compile("(?<!\\\\)((?:\\\\\\\\)*+)\\\\\r?\n");
	/**
	 * A backtick and line break with which PowerShell continues a line: the backtick is not itself escaped.
	 */
	private static final Pattern POWERSHELL_CONTINUATION = Pattern.compile("(?<!`)((?:``)*+)`\r?\n");
	/**
	 * The start of a here-document of a {@code run-part} command in a POSIX shell: the program, its arguments and the
	 * {@code <<} operator through the end of that line. The group {@code end} is the word that alone on a line ends the
	 * here-document.
	 */
	private static final Pattern POSIX_HERE_DOCUMENT = Pattern.compile("[/\\\\]bin[/\\\\]run-part['\"]?" +
		"(?:[^\n;&|'\"<>]++|>&?|'[^'\n]*+'|\"[^\"\n]*+\")*+<<-?[ \t]*+['\"\\\\]?" +
		"(?<end>[^\\s'\"\\\\;&|<>()]++)['\"]?[^\n]*+\n");
	/**
	 * The start of a PowerShell here-string. The group {@code end} is its quote, which with {@code @} starts the line
	 * that ends the here-string.
	 */
	private static final Pattern POWERSHELL_HERE_STRING = Pattern.compile("@(?<end>['\"])[ \t]*+\r?\n");
	/**
	 * What follows a PowerShell here-string that is piped to {@code run-part}.
	 */
	private static final Pattern PIPED_TO_RUN_PART = Pattern.compile("[ \t]*+\\|[^\n]*[/\\\\]bin[/\\\\]run-part");
	/**
	 * The number of times that the deletion of a saved output is tried while file system operations fail. Each failure
	 * that another hook causes, by removing or adding an entry of the output's folder, needs another attempt, and a
	 * failure that lasts through all of them is reported.
	 */
	private static final int MAXIMUM_DELETION_ATTEMPTS = 100;

	/**
	 * Deletes everything in the folder of a saved output and keeps the folder, such as
	 * {@link TemporaryDirectories#deleteContents(Path)}.
	 */
	@FunctionalInterface
	public interface FolderEmptying
	{
		/**
		 * Deletes everything in a folder and keeps the folder.
		 *
		 * @param folder the folder
		 * @throws IOException if an entry cannot be deleted
		 */
		void empty(Path folder) throws IOException;
	}

	/**
	 * Runs the harness PostToolUse hook.
	 *
	 * @param args a non-null empty command-line argument array
	 * @throws NullPointerException if {@code args} is null
	 */
	public static void main(String[] args)
	{
		requireThat(args, "args").isNotNull();
		run(args, CommandShell.current(), Platform.current().environment(System.getenv()),
			TemporaryDirectories::deleteContents, System.in, System.out, System.err);
	}

	/**
	 * Processes one Codex PostToolUse event. A failure is reported on {@code error} without stopping the session, which
	 * would lose more output than the cut did. A cut part that cannot be recorded is still replaced by the command that
	 * prints it again. Every other failure leaves the result unchanged, and the hook writes no response: a saved output
	 * whose record of a cut part cannot be cleared stays, and so does one that cannot be deleted, for which
	 * {@code <path>.deleted} is not created.
	 *
	 * @param args a non-null empty command-line argument array
	 * @param shell the shell that ran the agent's command, and that runs the command that the repaired result names
	 * @param environment the hook's environment, whose {@code TMPDIR} or {@code TEMP} names the folder in which
	 *   {@code run-part} saves output outside a session (see {@link CodexRunPart#fallbackFolder(Map)})
	 * @param emptying deletes the files of a saved output's folder once the agent has seen the last part uncut
	 * @param input non-null harness hook input
	 * @param output non-null harness hook output
	 * @param error non-null diagnostic output
	 * @throws NullPointerException if any argument is null
	 */
	public static void run(String[] args, CommandShell shell, Map<String, String> environment, FolderEmptying emptying,
		InputStream input, OutputStream output, PrintStream error)
	{
		requireThat(args, "args").isNotNull();
		requireThat(shell, "shell").isNotNull();
		requireThat(environment, "environment").isNotNull();
		requireThat(emptying, "emptying").isNotNull();
		requireThat(input, "input").isNotNull();
		requireThat(output, "output").isNotNull();
		requireThat(error, "error").isNotNull();
		JsonMapper json = JsonMapper.builder().build();
		try
		{
			if (args.length != 0)
				throw new IllegalArgumentException(EVENT_NAME + " accepts no arguments");
			byte[] bytes = input.readNBytes(MAXIMUM_EVENT_BYTES + 1);
			if (bytes.length > MAXIMUM_EVENT_BYTES)
				throw new IOException(EVENT_NAME + " input is too large");
			JsonNode event = json.readTree(bytes);
			JsonNode command = event.path("tool_input").path("command");
			JsonNode result = event.path("tool_response");
			if (!command.isString() || !result.isString())
				return;
			// The command without the input of run-part, whose text runs no program in this call
			String calls = withoutRunPartInput(shell, command.stringValue());
			Matcher script = SCRIPT.matcher(calls);
			if (!script.find() || UNSAVED_END.matcher(result.stringValue()).find())
				return;
			boolean runsReadPart = group(script, "name", "quotedName").equals("read-part");
			List<String> readParts = readPartCalls(calls);
			if (CUT.matcher(result.stringValue()).find())
			{
				// run-part prints the first part
				String start = "1";
				if (runsReadPart)
					start = namedPosition(shell, readParts.getFirst()).orElse("1");
				// Empty if the command does not tell which part was cut
				Optional<String> cutStart = Optional.of(start);
				if (isStartUnknown(shell, readParts))
					cutStart = Optional.empty();
				try
				{
					recordCutPart(shell, result.stringValue(), cutStart, environment);
				}
				catch (IOException e)
				{
					error.println("CAT " + EVENT_NAME + ": Cannot record the cut part, so the saved output can be deleted " +
						"before the part is read again: " + e);
				}
				String reason = instruction(repeatCommand(shell, command.stringValue(), result.stringValue(), script,
					start));
				output.write(json.writeValueAsBytes(Map.of("decision", "block", "reason", reason)));
				output.write('\n');
				return;
			}
			Optional<Path> saved = savedFile(shell, result.stringValue(), environment);
			if (saved.isEmpty())
				return;
			if (runsReadPart && readParts.size() == 1)
				clearCutPart(saved.get(), shell, readParts.getFirst());
			if (LAST_PART.matcher(result.stringValue()).find() && !hasCutParts(saved.get()))
				delete(saved.get(), emptying);
		}
		catch (IOException | IllegalArgumentException | JacksonException e)
		{
			error.println("CAT " + EVENT_NAME + ": " + e.getMessage());
		}
	}

	/**
	 * Returns a command without the input that it gives {@code run-part}: the body of a here-document in a POSIX shell,
	 * and of a here-string that is piped to {@code run-part} in PowerShell. A body without an end runs to the end of the
	 * command.
	 *
	 * @param shell the shell that runs the command
	 * @param command the command
	 * @return the command without those bodies
	 */
	private static String withoutRunPartInput(CommandShell shell, String command)
	{
		Pattern startOfInput = POSIX_HERE_DOCUMENT;
		String endPrefix = "(?m)^\t*+";
		String endSuffix = "\r?$";
		if (shell == CommandShell.POWERSHELL)
		{
			startOfInput = POWERSHELL_HERE_STRING;
			endPrefix = "(?m)^";
			endSuffix = "@";
		}
		Matcher input = startOfInput.matcher(command);
		StringBuilder outside = new StringBuilder();
		int kept = 0;
		int from = 0;
		while (input.find(from))
		{
			Matcher end = Pattern.compile(endPrefix + Pattern.quote(input.group("end")) + endSuffix).matcher(command);
			int bodyEnd = command.length();
			from = command.length();
			if (end.find(input.end()))
			{
				bodyEnd = end.start();
				from = end.end();
			}
			// A here-string is run-part's input only when it is piped to run-part
			if (shell == CommandShell.POSIX || PIPED_TO_RUN_PART.matcher(command).region(from, command.length()).lookingAt())
			{
				outside.append(command, kept, input.end());
				kept = bodyEnd;
			}
		}
		return outside.append(command.substring(kept)).toString();
	}

	/**
	 * Returns a command from each of its {@code read-part} calls on.
	 *
	 * @param command the command
	 * @return for each call, the command from the program's path on
	 */
	private static List<String> readPartCalls(String command)
	{
		return SCRIPT.matcher(command).results().
			filter(script -> group(script, "name", "quotedName").equals("read-part")).
			map(script -> command.substring(script.start())).
			toList();
	}

	/**
	 * Indicates whether a command does not tell at which position the part that it printed started.
	 *
	 * @param shell the shell that runs the command
	 * @param readParts the command from each of its {@code read-part} calls on
	 * @return {@code true} if the command runs {@code read-part} more than once, or runs it once with a word in the
	 *   position's place that is not a literal position
	 */
	private static boolean isStartUnknown(CommandShell shell, List<String> readParts)
	{
		if (readParts.size() == 1)
			return namedPosition(shell, readParts.getFirst()).isEmpty();
		return readParts.size() > 1;
	}

	/**
	 * Returns the words of a call: the program's path, then its arguments, up to the first unquoted line break,
	 * redirection or character that ends a command.
	 *
	 * @param shell the shell that runs the call
	 * @param call the command from the program's path on
	 * @return the words, or an empty list if a quote is not closed
	 */
	private static List<String> callWords(CommandShell shell, String call)
	{
		Pattern continuation = POSIX_CONTINUATION;
		String joinedBy = "$1";
		if (shell == CommandShell.POWERSHELL)
		{
			continuation = POWERSHELL_CONTINUATION;
			joinedBy = "$1 ";
		}
		String joined = continuation.matcher(call).replaceAll(joinedBy);
		// A line break inside a quote leaves the quote open in the text before it
		for (int end = joined.indexOf('\n'); end >= 0; end = joined.indexOf('\n', end + 1))
		{
			Optional<List<String>> line = shell.words(joined.substring(0, end));
			if (line.isPresent())
				return line.get();
		}
		return shell.words(joined).orElse(List.of());
	}

	/**
	 * Returns the position that a {@code read-part} call names.
	 *
	 * @param shell the shell that runs the call
	 * @param call the command from the program's path on
	 * @return the position, {@code 1} for a call that names none, or empty if the word in the position's place is not a
	 *   literal position, such as a variable, or a quote is not closed
	 */
	private static Optional<String> namedPosition(CommandShell shell, String call)
	{
		Pattern redirected = REDIRECTED_DESCRIPTOR;
		if (shell == CommandShell.POWERSHELL)
			redirected = REDIRECTED_STREAM;
		List<String> words = callWords(shell, redirected.matcher(call).replaceAll(""));
		if (words.isEmpty())
			return Optional.empty();
		if (words.size() <= 2)
			return Optional.of("1");
		String position = words.get(2);
		if (POSITION.matcher(position).matches())
			return Optional.of(position);
		return Optional.empty();
	}

	/**
	 * Returns the file that a {@code read-part} call names.
	 *
	 * @param shell the shell that runs the call
	 * @param call the command from the program's path on
	 * @return the file, or empty if the call names no valid absolute path
	 */
	private static Optional<Path> namedFile(CommandShell shell, String call)
	{
		List<String> words = callWords(shell, call);
		if (words.size() < 2)
			return Optional.empty();
		String argument = words.get(1);
		// A PowerShell command for a .cmd launcher holds double quotes around the path inside its single-quoted string
		if (argument.length() > 1 && argument.startsWith("\"") && argument.endsWith("\""))
			argument = argument.substring(1, argument.length() - 1);
		return absolutePath(argument);
	}

	/**
	 * Returns a path that text names.
	 *
	 * @param text the text
	 * @return the normalized path, or empty if the text is not a valid absolute path
	 */
	private static Optional<Path> absolutePath(String text)
	{
		try
		{
			Path path = Path.of(text);
			if (!path.isAbsolute())
				return Optional.empty();
			return Optional.of(path.normalize());
		}
		catch (InvalidPathException _)
		{
			return Optional.empty();
		}
	}

	/**
	 * Returns the command that prints a cut part of a {@code run-part} or {@code read-part} command again. The saved
	 * file already holds every line, so the command prints it from the position at which the cut part started, without
	 * running the agent's command a second time. For a result without a part's closing line, it is the agent's command.
	 *
	 * @param shell the shell that ran the command
	 * @param command the shell command that the agent ran
	 * @param result the command's result as Codex showed it
	 * @param script the match of the program that the command runs
	 * @param start the position at which the agent's command started the part that it printed
	 * @return the command
	 */
	private static String repeatCommand(CommandShell shell, String command, String result, Matcher script,
		String start)
	{
		Matcher nextPart = NEXT_PART.matcher(result);
		if (nextPart.find())
			return nextPart.group("command") + " " + start;
		Matcher lastPart = LAST_PART.matcher(result);
		if (lastPart.find())
		{
			String readPart = group(script, "folder", "quotedFolder") + shell.launcher("read-part");
			return shell.command(readPart, lastPart.group("path"), start);
		}
		return command;
	}

	/**
	 * Returns the saved output whose part a result printed, as the part's closing line names it: the line that ends the
	 * last part holds the file's path, and the line that ends any other part holds the {@code read-part} command of the
	 * file.
	 *
	 * @param shell the shell that runs the command that the closing line names
	 * @param result the command's result as Codex showed it
	 * @param environment the hook's environment
	 * @return the saved output, or empty when the result does not end with a part's closing line, or that line does not
	 *   name a file that {@code run-part} saved
	 * @throws IOException if the process temporary directory cannot be created
	 */
	private static Optional<Path> savedFile(CommandShell shell, String result, Map<String, String> environment)
		throws IOException
	{
		Optional<Path> named = Optional.empty();
		Matcher nextPart = NEXT_PART.matcher(result);
		Matcher lastPart = LAST_PART.matcher(result);
		if (nextPart.find())
		{
			String command = nextPart.group("command");
			Matcher script = SCRIPT.matcher(command);
			if (script.find())
				named = namedFile(shell, command.substring(script.start()));
		}
		else if (lastPart.find())
			named = absolutePath(lastPart.group("path"));
		if (named.isEmpty() || !CodexRunPart.isSavedOutput(named.get(), environment))
			return Optional.empty();
		return named;
	}

	/**
	 * Records that Codex cut a part of a saved output, when the cut result's closing line names a file that
	 * {@code run-part} saved. Each position has a file of its own, so that hooks that run at once keep each other's
	 * records.
	 *
	 * @param shell the shell that runs the command that the closing line names
	 * @param result the command's result as Codex showed it
	 * @param start the position at which the cut part starts, or empty if it is unknown
	 * @param environment the hook's environment
	 * @throws IOException if the record cannot be created
	 */
	private static void recordCutPart(CommandShell shell, String result, Optional<String> start,
		Map<String, String> environment) throws IOException
	{
		Optional<Path> saved = savedFile(shell, result, environment);
		if (saved.isEmpty())
			return;
		try
		{
			Files.createFile(cutPartRecord(saved.get(), start));
		}
		catch (FileAlreadyExistsException _)
		{
			// The part was cut before
		}
	}

	/**
	 * Clears the record of a cut part that a {@code read-part} call showed uncut.
	 *
	 * @param saved the saved output whose part the result printed
	 * @param shell the shell that runs the call
	 * @param call the command from the program's path on
	 * @throws IOException if the record cannot be deleted
	 */
	private static void clearCutPart(Path saved, CommandShell shell, String call) throws IOException
	{
		Optional<String> position = namedPosition(shell, call);
		// A call that names another file, or whose position is unknown, does not show which part of this file was read
		if (position.isEmpty() || !namedFile(shell, call).equals(Optional.of(saved)))
			return;
		try
		{
			Files.deleteIfExists(cutPartRecord(saved, position));
		}
		catch (IOException e)
		{
			throw new IOException("Cannot clear the record of a cut part that was read uncut, so the saved output stays: " +
				e, e);
		}
	}

	/**
	 * Returns the file that records that Codex cut a part of a saved output.
	 *
	 * @param saved the saved output
	 * @param position the position at which the part starts, {@code <line>} or {@code <line>:<byte>}, or empty if it is
	 *   unknown
	 * @return the record's path
	 */
	private static Path cutPartRecord(Path saved, Optional<String> position)
	{
		String name = position.map(CodexPostToolUseHook::lineAndByte).orElse("unknown");
		return saved.resolveSibling(CodexRunPart.SAVED_OUTPUT + CodexRunPart.CUT_PART_SUFFIX + name);
	}

	/**
	 * Returns a position as the name of its record holds it.
	 *
	 * @param position the position: {@code <line>} or {@code <line>:<byte>}
	 * @return {@code <line>-<byte>}
	 */
	private static String lineAndByte(String position)
	{
		// <line> is the position <line>:1, and Windows allows no ':' in a file name
		if (position.indexOf(':') < 0)
			return position + "-1";
		return position.replace(':', '-');
	}

	/**
	 * Indicates whether a cut part of a saved output is recorded.
	 *
	 * @param saved the saved output
	 * @return {@code true} if the output's folder holds a record of a cut part; {@code false} if it holds none or no
	 *   longer exists
	 * @throws IOException if the folder cannot be listed
	 */
	private static boolean hasCutParts(Path saved) throws IOException
	{
		String recordStart = CodexRunPart.SAVED_OUTPUT + CodexRunPart.CUT_PART_SUFFIX;
		try (Stream<Path> files = Files.list(saved.getParent()))
		{
			return files.anyMatch(file -> file.getFileName().toString().startsWith(recordStart));
		}
		catch (NoSuchFileException _)
		{
			// Another hook removed the folder
			return false;
		}
		catch (UncheckedIOException e)
		{
			throw e.getCause();
		}
	}

	/**
	 * Deletes a saved output whose last part the agent has seen. In a CAT session directory, it then records the
	 * deletion in the output's folder; elsewhere, it removes that folder. Another hook may delete the same output, or
	 * record a cut part of it, at the same time.
	 *
	 * @param saved the saved output
	 * @param emptying deletes the files of the output's folder
	 * @throws IOException if a file or the folder cannot be deleted, or the record of the deletion cannot be created; a
	 *   deletion that fails is not recorded
	 */
	private static void delete(Path saved, FolderEmptying emptying) throws IOException
	{
		Path folder = saved.getParent();
		// A record outside a session directory would stay after every session, one folder for each output
		boolean keepsFolder = SessionDirectory.isTemporaryDirectory(folder.getParent());
		for (int attempt = 1; ; ++attempt)
		{
			try
			{
				emptying.empty(folder);
				if (keepsFolder)
					Files.createFile(saved.resolveSibling(CodexRunPart.SAVED_OUTPUT + CodexRunPart.DELETED_SUFFIX));
				else
					Files.delete(folder);
				return;
			}
			catch (FileAlreadyExistsException _)
			{
				// Another hook recorded the deletion
				return;
			}
			catch (FileSystemException e)
			{
				if (Files.notExists(folder, LinkOption.NOFOLLOW_LINKS))
					return;
				if (attempt == MAXIMUM_DELETION_ATTEMPTS)
					throw e;
			}
		}
	}

	/**
	 * Returns the line that tells the model to run a command that shows the cut lines again.
	 *
	 * @param command the command
	 * @return the line
	 */
	private static String instruction(String command)
	{
		return "[The output was cut off because you set max_output_tokens. Run the following command without " +
			"max_output_tokens to see it: " + command + "]\n";
	}

	/**
	 * Returns a part of the match of the program that a command runs, whether or not the program's path is quoted.
	 *
	 * @param script the match
	 * @param unquoted the name of the part in a match of an unquoted path
	 * @param quoted the name of the part in a match of a quoted path
	 * @return the part
	 */
	private static String group(MatchResult script, String unquoted, String quoted)
	{
		String part = script.group(unquoted);
		if (part != null)
			return part;
		return script.group(quoted);
	}

	/**
	 * Prevents instantiation.
	 */
	private CodexPostToolUseHook()
	{
	}
}
