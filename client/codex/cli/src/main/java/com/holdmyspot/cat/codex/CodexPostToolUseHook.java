package com.holdmyspot.cat.codex;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.codex.secrets.CodexPostToolUseHookSecrets;
import com.holdmyspot.cat.common.LinkRefusedException;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.SessionDirectory;
import com.holdmyspot.cat.common.SessionIgnore;
import com.holdmyspot.cat.common.Pause;
import com.holdmyspot.cat.common.ToolScope;
import com.holdmyspot.cat.common.Waiting;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.PrintStream;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.MatchResult;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Replaces a {@code run-part} or {@code read-part} result that Codex cut with the command that prints the same part
 * again, and deletes each {@code run-part} output once the agent has seen its last part, until Codex cuts any result
 * of the session.
 * <p>
 * Both programs print parts that Codex shows whole unless the agent sets {@code max_output_tokens}, in which case Codex
 * removes lines from the middle of the part. Codex shows this hook the result after its cut but not the call's
 * {@code max_output_tokens}, so the hook recognizes a cut by Codex's markers. It returns a blocking decision, whose
 * reason Codex shows the model in place of the whole result: a line that says the output was cut off because the
 * agent set {@code max_output_tokens}, and names the {@code read-part} command that prints the same part again from
 * the saved output. A cut result that does not end with a part's closing line names the agent's command instead.
 * <p>
 * After a cut of any command's result, the hook deletes no saved output for the rest of the session, and it does not
 * determine which output lost lines. It records the cut once, as an empty file that names the thread, in the
 * temporary folder of the thread's CAT session directory, where {@code run-part} saves the thread's output, and in
 * the temporary folder in which {@code run-part} saves output outside a session, whose outputs the thread may also
 * read: the folder that {@code TMPDIR} or {@code TEMP} names, and otherwise Java's temporary folder. The thread is the
 * subagent that the event's {@code agent_id} names, and otherwise the session that {@code session_id} names. The thread
 * then deletes no output, its own or another's, and no other session of the project deletes the thread's output. The
 * kept outputs stay until their CAT session directory is removed, and outside a session until something else cleans
 * the temporary folder.
 * <p>
 * The record in the temporary folder is not created, and the hook reports that, when a link on the way to that folder
 * lies in a folder that this user can write.
 * <p>
 * When recording a cut or deleting a saved output removes a link, or refuses to write or delete through one, the
 * response names the link in its {@code systemMessage}, which Codex shows the user as a warning rather than giving it
 * to the agent. When recording a cut creates the thread's CAT session directory and CAT adds its lines to the project's
 * {@code .gitignore}, or cannot, that message says so too.
 * <p>
 * The position at which the repeated part starts is the one that the first {@code read-part} call of the command names.
 * The words of a call end at an unquoted line break, at a redirection or at a character that ends a command, and a call
 * that names no position among them starts at {@code 1}, as does a command whose first program is {@code run-part}.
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
 * whole last part of a saved output. When {@code <path>} is a file that {@code run-part} saved and marked as one to
 * delete, and no cut is recorded, the hook deletes the files of its folder and leaves the result unchanged, since that
 * line already tells the agent that the file is gone. In a CAT session directory, it keeps the folder and creates the
 * empty file {@code <path>.deleted} in it, from which {@code read-part} knows why the output is gone; the folder is
 * removed with the session directory. Elsewhere, where no CAT session removes it, the hook removes the folder too and
 * keeps no record of the deletion. The hook deletes the output's files as {@link SessionDirectory#emptyFolder} does,
 * which deletes nothing behind a link, and creates {@code <path>.deleted} as {@link SessionDirectory#createEmptyFile}
 * does. Output whose last part the agent never sees uncut stays, as does all output while Codex runs no hooks. Every
 * other result passes unchanged.
 * <p>
 * The hooks of commands that run at once may run at once, on the same saved output too: each of those that delete the
 * output succeeds. A deletion that is retried stops when a cut has been recorded in the meantime. An output whose cut
 * result reaches this hook while or after another hook deletes it cannot be read again, and {@code read-part} then
 * reports that the output is gone.
 */
public final class CodexPostToolUseHook
{
	private static final String EVENT_NAME = "PostToolUse";
	/**
	 * The largest event that the hook reads. A cut result is as long as the agent's {@code max_output_tokens} allows,
	 * and JSON escapes make its event longer, so the limit is several mebibytes: a rejected event records no cut.
	 */
	private static final int MAXIMUM_EVENT_BYTES = 16 * 1_048_576;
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
	 * The line that ends the last part, which is the only line of an empty output: the saved file's path, then whether
	 * the file was deleted or is kept.
	 */
	private static final String CLOSING = "\\[End of (?<path>[^\n]+)\\. The file (?:was deleted|is kept)]";
	/**
	 * {@link #CLOSING} at the end of a result.
	 */
	private static final Pattern LAST_PART = Pattern.compile("(?:\\A|\n)" + CLOSING + "\\s*\\z");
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
	 * {@link SessionDirectory#emptyFolder}.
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

	static
	{
		CodexPostToolUseHookSecrets.setCodexPostToolUseHookAccess((args, shell, environment, emptying, input, output,
			error, waiting, git) ->
		{
			requireThat(args, "args").isNotNull();
			requireThat(shell, "shell").isNotNull();
			requireThat(environment, "environment").isNotNull();
			requireThat(emptying, "emptying").isNotNull();
			requireThat(input, "input").isNotNull();
			requireThat(output, "output").isNotNull();
			requireThat(error, "error").isNotNull();
			requireThat(waiting, "waiting").isNotNull();
			requireThat(git, "git").isNotNull();
			process(args, shell, environment, emptying, input, output, error, waiting, git);
		});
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
		Waiting waiting = Pause::sleeping;
		run(args, CommandShell.current(), Platform.current().environment(System.getenv()),
			folder -> SessionDirectory.emptyFolder(folder, waiting), System.in, System.out, System.err, waiting);
	}

	/**
	 * Processes one Codex PostToolUse event. A failure is reported on {@code error} without stopping the session, which
	 * would lose more output than the cut did. A result whose cut cannot be recorded is still replaced by the command
	 * that prints it again. Every other failure leaves the result unchanged: a saved output that cannot be deleted
	 * stays, and {@code <path>.deleted} is not created for it.
	 * <p>
	 * The hook writes a response only to replace a cut result, through {@code decision} and {@code reason}, or to tell
	 * the user through {@code systemMessage} about the links that it removed or refused to write or delete through, and
	 * about the project's {@code .gitignore} when it creates the thread's CAT session directory. One response holds both
	 * when both apply, and a response that holds only {@code systemMessage} leaves the result unchanged.
	 *
	 * @param args a non-null empty command-line argument array
	 * @param shell the shell that ran the agent's command, and that runs the command that the repaired result names
	 * @param environment the hook's environment, whose {@code TMPDIR} or {@code TEMP} names the folder in which
	 *   {@code run-part} saves output outside a session, and whose {@code CODEX_HOME}, or else the user's home folder,
	 *   locates the thread's rollout, which names the project
	 * @param emptying deletes the files of a saved output's folder once the agent has seen the last part uncut
	 * @param input non-null harness hook input
	 * @param output non-null harness hook output
	 * @param error non-null diagnostic output
	 * @param waiting how the hook waits between the attempts of a retried operation
	 * @throws NullPointerException if any argument is null
	 */
	public static void run(String[] args, CommandShell shell, Map<String, String> environment, FolderEmptying emptying,
		InputStream input, OutputStream output, PrintStream error, Waiting waiting)
	{
		requireThat(args, "args").isNotNull();
		requireThat(shell, "shell").isNotNull();
		requireThat(environment, "environment").isNotNull();
		requireThat(emptying, "emptying").isNotNull();
		requireThat(input, "input").isNotNull();
		requireThat(output, "output").isNotNull();
		requireThat(error, "error").isNotNull();
		requireThat(waiting, "waiting").isNotNull();
		process(args, shell, environment, emptying, input, output, error, waiting, SessionIgnore.GIT_PROCESS);
	}

	/**
	 * Processes one event as {@link #run} does, asking a given Git what it ignores in the project.
	 *
	 * @param args        a non-null empty command-line argument array
	 * @param shell       the shell that ran the agent's command
	 * @param environment the hook's environment
	 * @param emptying    deletes the files of a saved output's folder
	 * @param input       the hook input
	 * @param output      the hook output
	 * @param error       the diagnostic output
	 * @param waiting     how the hook waits between the attempts of a retried operation
	 * @param git         answers what Git ignores in the project
	 */
	private static void process(String[] args, CommandShell shell, Map<String, String> environment,
		FolderEmptying emptying, InputStream input, OutputStream output, PrintStream error, Waiting waiting,
		SessionIgnore.GitQueries git)
	{
		JsonMapper json = JsonMapper.builder().build();
		String reason = "";
		List<String> notices = new ArrayList<>();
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
			boolean wasCut = CUT.matcher(result.stringValue()).find();
			// Any command can read a saved output, so this does not depend on the program that the command runs
			if (wasCut)
				recordCut(event, environment, notices, error, waiting, git);
			// The command without the input of run-part, whose text runs no program in this call
			String calls = withoutRunPartInput(shell, command.stringValue());
			Matcher script = SCRIPT.matcher(calls);
			if (!script.find() || UNSAVED_END.matcher(result.stringValue()).find())
				return;
			if (wasCut)
			{
				// run-part prints the first part
				String start = "1";
				if (group(script, "name", "quotedName").equals("read-part"))
					start = namedPosition(shell, calls.substring(script.start()));
				reason = instruction(repeatCommand(shell, command.stringValue(), result.stringValue(), script, start));
				return;
			}
			Matcher lastPart = LAST_PART.matcher(result.stringValue());
			if (!lastPart.find())
				return;
			Optional<Path> saved = absolutePath(lastPart.group("path"));
			if (saved.isPresent() && CodexRunPart.isSavedOutput(saved.get(), environment))
				delete(saved.get(), threadId(event), environment, emptying, notices, error, waiting);
		}
		catch (LinkRefusedException e)
		{
			notices.add(e.getMessage());
			error.println("CAT " + EVENT_NAME + ": " + e.getMessage());
		}
		catch (IOException | IllegalArgumentException | JacksonException e)
		{
			error.println("CAT " + EVENT_NAME + ": " + e.getMessage());
		}
		finally
		{
			// Every path ends here, since a failed or unrepaired call can still have something to tell the user
			writeResponse(json, reason, notices, output, error);
		}
	}

	/**
	 * Writes the hook's response, if it has anything to say.
	 *
	 * @param json    writes the response
	 * @param reason  what Codex shows the model in place of the result, or an empty string to leave the result
	 *   unchanged
	 * @param notices what the user is told, which may be nothing
	 * @param output  receives the response
	 * @param error   receives why the response could not be written
	 */
	private static void writeResponse(JsonMapper json, String reason, List<String> notices, OutputStream output,
		PrintStream error)
	{
		Map<String, Object> response = new LinkedHashMap<>();
		if (!reason.isEmpty())
		{
			response.put("decision", "block");
			response.put("reason", reason);
		}
		if (!notices.isEmpty())
			response.put("systemMessage", String.join("\n\n", notices));
		if (response.isEmpty())
			return;
		try
		{
			output.write(json.writeValueAsBytes(response));
			output.write('\n');
		}
		catch (IOException e)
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
	 * @return the position, or {@code 1} for a call that names none, whose word in the position's place is not a literal
	 *   position, such as a variable, or whose quote is not closed
	 */
	private static String namedPosition(CommandShell shell, String call)
	{
		Pattern redirected = REDIRECTED_DESCRIPTOR;
		if (shell == CommandShell.POWERSHELL)
			redirected = REDIRECTED_STREAM;
		List<String> words = callWords(shell, redirected.matcher(call).replaceAll(""));
		if (words.size() > 2 && POSITION.matcher(words.get(2)).matches())
			return words.get(2);
		return "1";
	}

	/**
	 * Returns the ID of the thread that ran an event's command: the subagent's, and otherwise the session's.
	 *
	 * @param event the event
	 * @return the ID, or an empty string if the event names neither
	 */
	private static String threadId(JsonNode event)
	{
		JsonNode agent = event.path("agent_id");
		if (agent.isString())
			return agent.stringValue();
		return event.path("session_id").asString("");
	}

	/**
	 * Records that Codex cut a result of the event's thread, in the temporary folder in which {@code run-part} saves
	 * output outside a session, whose outputs the thread may also read, and in the temporary folder of the thread's CAT
	 * session directory, if it has one. A record that cannot be created is reported.
	 *
	 * @param event the event
	 * @param environment the hook's environment
	 * @param notices receives what the user is to be told about each link that this call removes or refuses, and about
	 *   the project's {@code .gitignore} if this call creates the thread's CAT session directory
	 * @param error receives the reports, the notice about the project's {@code .gitignore} if this call creates the
	 *   thread's CAT session directory, and the name of each link that this call removes
	 * @param waiting how the hook waits between the attempts of a retried operation
	 * @param git answers what Git ignores in the project
	 */
	private static void recordCut(JsonNode event, Map<String, String> environment, List<String> notices,
		PrintStream error, Waiting waiting, SessionIgnore.GitQueries git)
	{
		String threadId = threadId(event);
		Map<String, String> variables = new HashMap<>(environment);
		variables.put("CODEX_THREAD_ID", threadId);
		try
		{
			Path record = CodexRunPart.cutRecord(CodexRunPart.fallbackFolder(environment), threadId);
			createRecord(record, notices, error, waiting);
		}
		catch (IOException | InvalidPathException e)
		{
			reportUnrecorded(e, notices, error);
		}
		try (ToolScope scope = ToolScope.forSession(variables, List.of(CodexSessionHarness.HARNESS), waiting, git,
			_ -> {}))
		{
			// A thread without a CAT session directory saves its output in the folder that has its record already
			Optional<SessionDirectory> session = CodexRunPart.openSessionDirectory(scope, error);
			if (session.isPresent())
			{
				session.get().ignoreNotice().ifPresent(notice -> notices.add(notice.forUser()));
				session.get().linkNotice().ifPresent(notices::add);
				createRecord(CodexRunPart.cutRecord(session.get().temp(), threadId), notices, error, waiting);
			}
		}
		catch (IOException | InvalidPathException e)
		{
			reportUnrecorded(e, notices, error);
		}
	}

	/**
	 * Creates the empty file that records a thread's cut or the deletion of a saved output, unless it exists.
	 *
	 * @param record the file
	 * @param notices receives what the user is to be told about each link that this call removes
	 * @param error receives the name of each link that this call removes
	 * @param waiting how the hook waits between the attempts of a retried operation
	 * @throws IOException if the record cannot be created
	 */
	private static void createRecord(Path record, List<String> notices, PrintStream error, Waiting waiting)
		throws IOException
	{
		Optional<String> notice = SessionDirectory.createEmptyFile(record, waiting);
		notice.ifPresent(links ->
		{
			error.println("CAT " + EVENT_NAME + ": " + links);
			notices.add(links);
		});
	}

	/**
	 * Reports a cut that could not be recorded.
	 *
	 * @param cause why it could not
	 * @param notices receives the cause if it is a link that CAT refused to write through
	 * @param error receives the report
	 */
	private static void reportUnrecorded(Exception cause, List<String> notices, PrintStream error)
	{
		if (cause instanceof LinkRefusedException)
			notices.add(cause.getMessage());
		error.println("CAT " + EVENT_NAME + ": Cannot record that Codex cut a result, so saved outputs may still be " +
			"deleted: " + cause);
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
	 * Deletes a saved output whose last part the agent has seen, unless the output is kept. In a CAT session directory,
	 * it then records the deletion in the output's folder; elsewhere, it removes that folder. Another hook may delete the
	 * same output, or record a cut, at the same time.
	 *
	 * @param saved the saved output
	 * @param threadId the ID of the thread that has seen the last part
	 * @param environment the hook's environment
	 * @param emptying deletes the files of the output's folder
	 * @param notices receives what the user is to be told about each link that this call removes
	 * @param error receives the name of each link that this call removes
	 * @param waiting how the hook waits between the attempts of a retried operation
	 * @throws LinkRefusedException if a link on the way to the output's folder is refused
	 * @throws IOException          if a file or the folder cannot be deleted, or the record of the deletion cannot be
	 *   created; a deletion that fails is not recorded
	 */
	private static void delete(Path saved, String threadId, Map<String, String> environment, FolderEmptying emptying,
		List<String> notices, PrintStream error, Waiting waiting) throws IOException
	{
		// Looked up only once, since the deletion itself removes the mark
		if (!CodexRunPart.hasDeletionMark(saved))
			return;
		Path folder = saved.getParent();
		// A record outside a session directory would stay after every session, one folder for each output
		boolean keepsFolder = SessionDirectory.isTemporaryDirectory(folder.getParent());
		for (int attempt = 1; ; ++attempt)
		{
			// Looked up before each attempt, since another hook may record a cut while this one retries
			if (CodexRunPart.isCutRecorded(saved, threadId, environment))
				return;
			try
			{
				emptying.empty(folder);
				if (keepsFolder)
				{
					Path record = saved.resolveSibling(CodexRunPart.SAVED_OUTPUT + CodexRunPart.DELETED_SUFFIX);
					createRecord(record, notices, error, waiting);
				}
				else
					SessionDirectory.deleteEmptyFolder(folder, waiting);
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
