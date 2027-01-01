package com.holdmyspot.cat.codex;

import static com.holdmyspot.cat.codex.CodexPluginInfo.HARNESS_ID;

import com.holdmyspot.cat.codex.optimizer.CodexRuleVariables;
import com.holdmyspot.cat.common.HomeProject;
import com.holdmyspot.cat.common.HookScope;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.ProjectRuleLoader;
import com.holdmyspot.cat.common.RelativeRuleReference;
import com.holdmyspot.cat.common.SessionRules;
import com.holdmyspot.cat.common.SessionDirectory;
import com.holdmyspot.cat.common.SessionIgnore;
import com.holdmyspot.cat.common.Waiting;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.StringJoiner;
import java.util.function.Function;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Implements the shared JSON boundary for Codex rule-injection hooks.
 */
final class CodexRuleInjectionHook
{
	/**
	 * Tells the primary agent to read the session's rules file whole, as the reading guidance before it describes.
	 */
	private static final String RULES_FILE_POINTER = "CAT's rules for this session are in `%s`. Read that whole " +
		"file, as described above, before you plan, run another command, or respond, even when you could answer the " +
		"request without it, then apply every instruction in it for the rest of this conversation. Do not search it, " +
		"list its headings, or read only part of it: guidance that you skip still applies. " +
		SessionRules.EXACT_PATH_INSTRUCTION;

	/**
	 * Heading of the context section that holds the instruction to read the rules file, except after a compaction.
	 */
	private static final String RULES_HEADING = "CAT Rules";

	/**
	 * Tells the primary agent, whose conversation Codex just compacted, to read the session's rules file whole again
	 * before it continues. The compaction removes the hook's earlier context and the rules file's contents that the agent
	 * read, and the summary does not hold the rules, so an agent that continues with the summary's next step works
	 * without them.
	 */
	private static final String COMPACTED_RULES_FILE_POINTER = "This conversation was just compacted, which removed " +
		"CAT's rules from it. They are in `%s`; the summary does not hold them, even when it says that you read this " +
		"file. Before any other tool call or reply, including the next step that the summary names, read that whole " +
		"file, as described above, then apply every instruction in it for the rest of this conversation. Do not search " +
		"it, list its headings, or read only part of it: guidance that you skip still applies. " +
		SessionRules.EXACT_PATH_INSTRUCTION;

	/**
	 * Tells a subagent to read its own rules file whole, given the rules file of the agent that started it and then its
	 * own twice. A subagent that receives the conversation of the agent that started it also receives that agent's
	 * pointer to its rules file, whose rules can differ, such as in the directory that {@code CAT_TEMP} names; Codex
	 * places this pointer after the copied one. The pointer names the other file, since the subagent cannot see whether
	 * its conversation was copied. It ends by naming the subagent's own file again for after a compaction, since Codex
	 * runs no hook in a subagent's thread after it compacts the subagent's conversation; the compaction drops this text,
	 * so that instruction then reaches the subagent only as far as the compaction's summary keeps it.
	 */
	private static final String SUBAGENT_RULES_FILE_POINTER = "`%s` belongs to the agent that started you: do not " +
		"read it. " + RULES_FILE_POINTER + " If this conversation is compacted, read `%s` whole again before any other " +
		"tool call or reply, even when the summary says that you read it.";

	/**
	 * Prevents instantiation.
	 */
	private CodexRuleInjectionHook()
	{
	}

	/**
	 * Loads rules for one Codex hook event and emits its harness JSON response.
	 * <p>
	 * The response holds only the guidance on reading a file whole and a pointer to the rules file of the agent's CAT
	 * session directory, which holds the agent's other rules; a plugin without that guidance sends every rule in the
	 * response, because the agent would have no instruction on how to read the file whole. SessionStart removes the CAT
	 * session directories of sessions that their harness no longer keeps. Its response's {@code systemMessage}, which
	 * Codex shows the user as a warning rather than giving it to the agent, warns about each project or user rule
	 * reference that names a file relative to the rule's own directory and tells the user how to fix it, and the
	 * session's {@link SessionDirectory#relativeRuleReferencesFile()} lists every such reference. When an event created
	 * its agent's CAT session directory, the {@code systemMessage} also tells the user that CAT added the CAT session
	 * directories to the project's {@code .gitignore}, or could not and why. At every event, the
	 * {@code systemMessage} names each link that the hook removed from the agent's CAT session directory, also when the
	 * hook fails after it opened that directory.
	 * <p>
	 * When the SessionStart input's {@code source} is {@code compact}, the pointer instead says that the compaction
	 * removed the rules from the conversation and that the agent must read the whole file again before any other tool
	 * call or reply. That context ends with a section that lists, for each user message that the compaction kept, when
	 * it was sent and whether a later turn answered it, as the session log that the input's {@code transcript_path}
	 * names records it; a missing or unreadable log omits the section. Every pointer to a rules file also holds
	 * {@link SessionRules#EXACT_PATH_INSTRUCTION}.
	 * <p>
	 * A Codex subagent is a thread whose shells receive its own thread ID, the input's {@code agent_id}, so its rules
	 * file lies in the CAT session directory of that ID rather than its parent's, and its pointer tells it not to read
	 * the parent's rules file, which the parent's copied messages may name, and to read its own file whole again if its
	 * conversation is compacted, since Codex runs no hook in a subagent's thread after a compaction. An input without
	 * {@code agent_id} leaves the subagent sharing its parent's CAT session directory, so the subagent receives every
	 * rule in the response, leaving the parent's rules file unchanged.
	 * <p>
	 * The rules send the agent to lazy load project and user rules, and the hook writes a post-processed copy of each of
	 * them to the {@linkplain SessionDirectory#ruleCopies() rule-copies folder} of the CAT session directory that holds
	 * the agent's rules, and names the copies in the rules in place of the rule files. A subagent without
	 * {@code agent_id} shares its parent's folder. Codex has no SessionEnd event, so the copies stay until the sweep
	 * removes the CAT session directory. A rule whose copy cannot be written stays on its own path in the rules, and the
	 * hook reports the rule and the cause on {@code error}; the rules are returned regardless.
	 * <p>
	 * A session whose project directory is the user's home folder or contains it, which {@link HomeProject} refuses as
	 * a CAT project, gets no rules and no CAT session directory; the hook reports the refusal as it reports every other
	 * failure. So does a project whose {@code .cat} or {@code .cat/sessions} is a link.
	 *
	 * @param eventName   the Codex hook event name
	 * @param args        the hook command-line arguments
	 * @param input       the harness hook input
	 * @param output      the harness hook output
	 * @param error       diagnostics for the host
	 * @param environment the hook environment
	 * @param waiting     how the hook waits between the attempts of a retried operation
	 * @param git         answers what Git ignores in the project when the event creates a CAT session directory
	 */
	static void run(String eventName, String[] args, InputStream input, OutputStream output, PrintStream error,
		Map<String, String> environment, Waiting waiting, SessionIgnore.GitQueries git)
	{
		try (HookScope scope = CodexHookScope.open(environment, waiting, git))
		{
			// Null until the event opens it, so that a later failure can still name the links that were removed from it
			SessionDirectory directory = null;
			try
			{
				JsonMapper json = scope.json();
				if (args.length != 0)
					throw new IllegalArgumentException(eventName + " accepts no arguments");
				JsonNode event = scope.readEvent(eventName, input);
				Path projectDir = scope.projectDir(event);
				Optional<String> homeRefusal = HomeProject.refusal(projectDir,
					Platform.current().homeDirectory(environment));
				if (homeRefusal.isPresent())
					throw new IOException(homeRefusal.get());
				Path pluginRoot = scope.pluginRoot();
				Path userRulesRoot = scope.userRulesRoot();
				ProjectRuleLoader loader = new ProjectRuleLoader(scope.yaml(), Platform.current(),
					CodexRuleVariables.of(pluginRoot), error);
				String context;
				String warning = "";
				if (!eventName.equals("SubagentStart"))
				{
					directory = scope.sessionDirectory(projectDir, event, "session_id");
					directory.sweep(Instant.now(), error);
					SessionRules session = loader.loadSessionForMainAgent(pluginRoot, userRulesRoot, projectDir,
						HARNESS_ID, directory);
					if (event.path("source").asString("").equals("compact"))
					{
						context = context(directory, session, "CAT Rules After Compaction",
							COMPACTED_RULES_FILE_POINTER::formatted) + keptMessagesSection(json, event, error);
					}
					else
						context = context(directory, session, RULES_HEADING, RULES_FILE_POINTER::formatted);
					warning = RelativeRuleReference.sessionWarning(userRulesRoot, projectDir,
						directory, error);
				}
				else if (event.path("agent_id").isString())
				{
					directory = scope.sessionDirectory(projectDir, event, "agent_id");
					Path parentRulesFile = directory.rulesFileOf(event.path("session_id").asString());
					SessionRules session = loader.loadSessionForSubagent(pluginRoot, userRulesRoot, projectDir,
						HARNESS_ID, scope.subagentType(event), directory);
					session = new SessionRules(session.readingGuidance(),
						SessionRules.withTimezone(session.rules(), ZoneId.systemDefault()));
					context = context(directory, session, RULES_HEADING,
						rulesFile -> SUBAGENT_RULES_FILE_POINTER.formatted(parentRulesFile, rulesFile, rulesFile));
				}
				else
				{
					directory = scope.sessionDirectory(projectDir, event, "session_id");
					String rules = loader.loadForSubagent(pluginRoot, userRulesRoot, projectDir,
						HARNESS_ID, scope.subagentType(event), directory);
					context = directory.insertSessionId(SessionRules.withTimezone(rules, ZoneId.systemDefault()));
				}
				Map<String, Object> response = new LinkedHashMap<>();
				response.put("hookSpecificOutput", Map.of("hookEventName", eventName, "additionalContext", context));
				List<String> notices = new ArrayList<>();
				directory.ignoreNotice().ifPresent(notice -> notices.add(notice.forUser()));
				// Read after every write of the event, so that it names each link that they removed
				directory.linkNotice().ifPresent(notices::add);
				if (!warning.isEmpty())
					notices.add(warning);
				if (!notices.isEmpty())
					response.put("systemMessage", String.join("\n\n", notices));
				output.write(json.writeValueAsBytes(response));
				output.write('\n');
			}
			catch (IOException | IllegalArgumentException | JacksonException e)
			{
				writeFailure(scope.json(), eventName, directory, output, error, e);
			}
		}
		catch (IOException e)
		{
			writeScopeFailure(eventName, output, error, e);
		}
	}

	/**
	 * Writes an agent's rules, other than the guidance on reading a file whole, to the rules file of its CAT session
	 * directory and returns that guidance followed by a section that holds a pointer to the file. Without that guidance,
	 * writes no file and returns every rule, because the agent would have no instruction on how to read the file whole.
	 *
	 * @param directory the agent's CAT session directory
	 * @param session   the agent's rules
	 * @param heading   the heading of the section that holds the pointer
	 * @param pointer   returns the instruction to read a rules file whole, given the file
	 * @return the agent's additional context
	 * @throws IOException if the rules file cannot be written
	 */
	private static String context(SessionDirectory directory, SessionRules session, String heading,
		Function<Path, String> pointer) throws IOException
	{
		if (session.readingGuidance().isEmpty())
			return directory.insertSessionId(session.rules());
		Path rulesFile = directory.rulesFile();
		directory.writeRulesFile(directory.insertSessionId(session.rules()));
		return directory.insertSessionId(session.readingGuidance()) + "\n\n# " + heading + "\n\n" +
			pointer.apply(rulesFile);
	}

	/**
	 * Returns the context section that lists the outcomes of the user messages that a compaction kept, when Codex
	 * starts the session again after compacting it.
	 *
	 * @param json  the invocation-owned JSON mapper
	 * @param event the SessionStart input
	 * @param error diagnostics for the host
	 * @return the section after a blank line, or an empty string if the input names no session log or the log cannot
	 *   be read
	 */
	private static String keptMessagesSection(JsonMapper json, JsonNode event, PrintStream error)
	{
		// WORKAROUND: https://github.com/openai/codex/issues/42611
		String transcript = event.path("transcript_path").asString("");
		if (transcript.isBlank())
			return "";
		try
		{
			String section = RolloutRequestStatus.read(json, Path.of(transcript)).keptSection();
			if (section.isEmpty())
				return "";
			return "\n\n" + section;
		}
		catch (IOException | InvalidPathException e)
		{
			// The kept messages' outcomes are an aid; the rules still reach the agent without them
			error.println("CAT SessionStart: Unable to read the session log " + transcript + ": " + e.getMessage());
			return "";
		}
	}

	/**
	 * Reports a hook failure and writes the harness failure response through the invocation-owned mapper.
	 *
	 * @param json      the invocation-owned JSON mapper
	 * @param eventName the Codex hook event name
	 * @param directory the event's CAT session directory, whose removed links the response names, or {@code null} if the
	 *   event failed before it opened one
	 * @param output    the harness hook output
	 * @param error     diagnostics for the host
	 * @param failure   the hook failure
	 */
	private static void writeFailure(JsonMapper json, String eventName, SessionDirectory directory, OutputStream output,
		PrintStream error, Exception failure)
	{
		error.println("CAT " + eventName + ": " + failure.getMessage());
		StringJoiner message = new StringJoiner("\n\n");
		message.add("CAT " + eventName + " failed: " + failure.getMessage());
		if (directory != null)
			directory.linkNotice().ifPresent(message::add);
		try
		{
			output.write(json.writeValueAsBytes(Map.of("continue", false, "stopReason",
				"CAT could not load its " + eventName + " rules.", "systemMessage", message.toString())));
			output.write('\n');
		}
		catch (IOException responseFailure)
		{
			error.println("CAT " + eventName + ": Unable to return the failure response: " +
				responseFailure.getMessage());
		}
	}

	/**
	 * Reports a failure that prevented hook-scope construction and writes Codex's mandatory stop response.
	 *
	 * @param eventName the Codex hook event name
	 * @param output the harness hook output
	 * @param error diagnostics for the host
	 * @param failure the scope-construction failure
	 */
	private static void writeScopeFailure(String eventName, OutputStream output, PrintStream error, IOException failure)
	{
		error.println("CAT " + eventName + ": " + failure.getMessage());
		try
		{
			String response = "{\"continue\":false,\"stopReason\":\"CAT could not load its rules.\"," +
				"\"systemMessage\":\"CAT hook scope failed.\"}\n";
			output.write(response.getBytes(StandardCharsets.UTF_8));
		}
		catch (IOException responseFailure)
		{
			error.println("CAT " + eventName + ": Unable to return the failure response: " +
				responseFailure.getMessage());
		}
	}
}
