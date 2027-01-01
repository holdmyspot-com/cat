package com.holdmyspot.cat.claude;

import static com.holdmyspot.cat.claude.ClaudePluginInfo.HARNESS_ID;

import com.holdmyspot.cat.claude.optimizer.ClaudeRuleVariables;
import com.holdmyspot.cat.common.HomeProject;
import com.holdmyspot.cat.common.HookFailure;
import com.holdmyspot.cat.common.HookScope;
import com.holdmyspot.cat.common.LinkRefusedException;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.ProjectRuleLoader;
import com.holdmyspot.cat.common.RelativeRuleReference;
import com.holdmyspot.cat.common.SessionDirectory;
import com.holdmyspot.cat.common.SessionIgnore;
import com.holdmyspot.cat.common.SessionRules;
import com.holdmyspot.cat.common.Waiting;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.PrintStream;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Implements the shared JSON boundary for Claude rule-injection hooks.
 */
final class ClaudeRuleInjectionHook
{
	private static final String CONTEXT_FILE_INSTRUCTION = """
		# CAT %s Context

		Read the whole file `%s` with the Read tool before planning, using a project tool, or responding, then apply every
		instruction in it for the rest of this conversation. Do not search it, list its headings, or read only part of it:
		guidance that you skip still applies. Read it in a message of its own: make no other tool call in that message,
		and start no other work until the file's content has returned, because a call made in the same message runs
		before you have seen the rules.
		""" + SessionRules.EXACT_PATH_INSTRUCTION + "\n";

	/**
	 * Tells an agent whose conversation Claude Code just compacted to read its rules file again before it continues.
	 * The compaction summary does not hold the rules, and Claude Code's note that the file was read before the
	 * compaction does not restore its contents, so an agent that continues with the summary's next step works without
	 * the rules.
	 */
	private static final String COMPACTED_CONTEXT_FILE_INSTRUCTION = """
		# CAT Rules After Compaction

		This conversation was just compacted, which removed CAT's rules from it. They are in `%s`; neither the summary
		nor a note that this file was read before holds them. Before any other tool call or reply, including the next
		step that the summary names, read that whole file with the Read tool, then apply every instruction in it. Do not
		search it or read only part of it. Read it in a message of its own: make no other tool call in that message, and
		start no other work until the file's content has returned, because a call made in the same message runs before
		you have seen the rules.
		""" + SessionRules.EXACT_PATH_INSTRUCTION + "\n";

	/**
	 * Prevents instantiation.
	 */
	private ClaudeRuleInjectionHook()
	{
	}

	/**
	 * Loads rules for one Claude hook event and emits its harness JSON response.
	 * <p>
	 * The response tells the agent to read the whole rules file that the hook writes, with no other tool call in the
	 * same message, so that no call starts before the agent has seen the rules. When the SessionStart input's
	 * {@code source} is {@code compact}, the instruction instead says that the compaction removed the rules from the
	 * conversation and that the agent must read them again before it continues. When that input also carries
	 * {@code agent_id}, the compaction was a subagent's: the hook writes and names that subagent's rules file, as at
	 * SubagentStart, and leaves the main agent's rules file unchanged. Every such instruction also holds
	 * {@link SessionRules#EXACT_PATH_INSTRUCTION}.
	 * <p>
	 * The rules file sends the agent to lazy load project and user rules, and the hook writes a post-processed copy of
	 * each of them to the {@link SessionDirectory#ruleCopies() rule-copies folder} of the session, which the main agent
	 * and its subagents share, and names the copies in the rules file in place of the rule files. The hook never clears
	 * the folder while the session runs, and the session's SessionEnd deletes it. A rule whose copy cannot be written
	 * stays on its own path in the rules file, and the hook reports the rule and the cause on {@code error}; the rules
	 * file is written regardless.
	 * <p>
	 * At the main agent's SessionStart, the response's {@code systemMessage}, which Claude Code shows the user rather
	 * than the agent, warns about each project or user rule reference that names a file relative to the rule's own
	 * directory and tells the user how to fix it, and the session's
	 * {@link SessionDirectory#relativeRuleReferencesFile()} lists every such reference. When the event created the
	 * session's CAT session directory, the {@code systemMessage} also tells the user that CAT added the CAT session
	 * directories to the project's {@code .gitignore}, or could not and why. At either event, the
	 * {@code systemMessage} names the links that {@link SessionDirectory#linkNotice()} names.
	 * <p>
	 * When the hook fails for any other reason than the refusals below, its {@code systemMessage} states the cause, and
	 * the links that the notice names if the hook had opened the session's directory, and its
	 * {@code additionalContext} tells the agent that CAT's rules were not loaded.
	 * <p>
	 * A session whose project directory is the user's home folder or contains it, which {@link HomeProject} refuses as
	 * a CAT project, gets no rules and no CAT session directory. Because the hook cannot stop the session, it reports
	 * the refusal on {@code error} as it reports every other failure, shows the user the reason through the response's
	 * {@code systemMessage}, and tells the agent through its {@code additionalContext} that CAT is not active in this
	 * session, why, and that the user should open a folder below the home folder. A project whose {@code .cat} or
	 * {@code .cat/sessions} is a link gets no rules either, and the hook reports the link in the same three places.
	 *
	 * @param eventName the Claude hook event name
	 * @param args the hook command-line arguments
	 * @param input the harness hook input
	 * @param output the harness hook output
	 * @param error diagnostics for the host
	 * @param environment the hook environment
	 * @param waiting how the hook waits between the attempts of a retried operation
	 * @param git answers what Git ignores in the project when the event creates a CAT session directory
	 */
	static void run(String eventName, String[] args, InputStream input, OutputStream output, PrintStream error,
		Map<String, String> environment, Waiting waiting, SessionIgnore.GitQueries git)
	{
		try (HookScope scope = ClaudeHookScope.open(environment, waiting, git))
		{
			// Null until the directory is open; the report of a later failure names the links removed from it
			SessionDirectory session = null;
			try
			{
				if (args.length != 0)
					throw new IllegalArgumentException(eventName + " accepts no arguments");
				JsonNode event = scope.readEvent(eventName, input);
				Path projectDir = ClaudeHookScope.projectDir(scope, event, environment);
				Optional<SessionDirectory> opened =
					openSession(scope, eventName, event, projectDir, environment, output, error);
				if (opened.isEmpty())
					return;
				session = opened.get();
				loadRules(scope, eventName, event, projectDir, session, output, error);
			}
			catch (IOException | RuntimeException e)
			{
				reportFailure(scope.json(), eventName, session, e, output, error);
			}
		}
		catch (IOException | RuntimeException e)
		{
			// No scope exists to supply the mapper
			reportFailure(JsonMapper.builder().build(), eventName, null, e, output, error);
		}
	}

	/**
	 * Writes the rules of an event's agent to its rules file and writes the response that tells the agent to read it.
	 *
	 * @param scope      the hook scope
	 * @param eventName  the Claude hook event name
	 * @param event      the event's input
	 * @param projectDir the session's project folder
	 * @param session    the session's CAT session directory
	 * @param output     receives the response
	 * @param error      receives diagnostics
	 * @throws IOException if the rules cannot be read or written, the input lacks what the event needs, or the response
	 *   cannot be written
	 */
	private static void loadRules(HookScope scope, String eventName, JsonNode event, Path projectDir,
		SessionDirectory session, OutputStream output, PrintStream error) throws IOException
	{
		boolean compacted = event.path("source").asString("").equals("compact");
		// Claude Code runs SessionStart inside a subagent after compacting the subagent's conversation, with the
		// subagent's agent_id in the input. Treating it as the main agent's SessionStart would rewrite the main
		// agent's rules file and point the subagent at rules addressed to the main agent.
		boolean subagentCompacted = compacted && event.path("agent_id").isString();
		boolean inSubagent = eventName.equals("SubagentStart") || subagentCompacted;
		Path rulesFile;
		if (inSubagent)
			rulesFile = session.subagentRulesFile(agentId(event));
		else
		{
			session.sweep(Instant.now(), error);
			rulesFile = session.rulesFile();
		}
		Path pluginRoot = scope.pluginRoot();
		Path userRulesRoot = scope.userRulesRoot();
		ProjectRuleLoader loader = new ProjectRuleLoader(scope.yaml(), Platform.current(),
			ClaudeRuleVariables.of(pluginRoot), error);
		String rules;
		if (inSubagent)
		{
			rules = loader.loadForSubagent(pluginRoot, userRulesRoot, projectDir, HARNESS_ID, scope.subagentType(event),
				session);
			rules = SessionRules.withTimezone(rules, ZoneId.systemDefault());
		}
		else
			rules = loader.loadForMainAgent(pluginRoot, userRulesRoot, projectDir, HARNESS_ID, session);
		if (inSubagent)
			session.writeSubagentRulesFile(agentId(event), session.insertSessionId(rules));
		else
			session.writeRulesFile(session.insertSessionId(rules));
		String context;
		if (compacted)
			context = COMPACTED_CONTEXT_FILE_INSTRUCTION.formatted(rulesFile);
		else
			context = CONTEXT_FILE_INSTRUCTION.formatted(eventName, rulesFile);
		Map<String, Object> response = new LinkedHashMap<>();
		response.put("hookSpecificOutput", Map.of("hookEventName", eventName, "additionalContext", context));
		List<String> notices = userNotices(session, inSubagent, userRulesRoot, projectDir, error);
		if (!notices.isEmpty())
			response.put("systemMessage", String.join("\n\n", notices));
		output.write(scope.json().writeValueAsBytes(response));
		output.write('\n');
	}

	/**
	 * Reports a failure of an event: to the host; to the agent, through the response's {@code additionalContext}, that
	 * CAT's rules were not loaded; and to the user, through the response's {@code systemMessage}, the cause and the
	 * links that {@link SessionDirectory#linkNotice()} names. A response that cannot be written is reported to the host.
	 *
	 * @param json      the JSON mapper that writes the response
	 * @param eventName the Claude hook event name
	 * @param session   the session's CAT session directory, or {@code null} if the hook had not opened it
	 * @param failure   why the event failed
	 * @param output    receives the response
	 * @param error     receives the failure
	 */
	private static void reportFailure(JsonMapper json, String eventName, SessionDirectory session, Exception failure,
		OutputStream output, PrintStream error)
	{
		String cause = HookFailure.describe(failure);
		error.println("CAT " + eventName + ": " + cause);
		List<String> notices = new ArrayList<>();
		notices.add("CAT " + eventName + " failed: " + cause);
		if (session != null)
			session.linkNotice().ifPresent(notices::add);
		Map<String, Object> response = new LinkedHashMap<>();
		response.put("hookSpecificOutput", Map.of("hookEventName", eventName, "additionalContext",
			"CAT's rules were not loaded into this conversation, so none of them apply. CAT showed the user why."));
		response.put("systemMessage", String.join("\n\n", notices));
		try
		{
			output.write(json.writeValueAsBytes(response));
			output.write('\n');
		}
		catch (IOException e)
		{
			// The host owns the output stream, so only standard error can still say what failed
			error.println("CAT " + eventName + ": could not write the response: " + e.getMessage());
		}
	}

	/**
	 * Opens the CAT session directory of an event's session, or reports why CAT is not active in the session.
	 *
	 * @param scope       the hook scope
	 * @param eventName   the Claude hook event name
	 * @param event       the event's input
	 * @param projectDir  the session's project folder
	 * @param environment the hook environment
	 * @param output      receives the response if CAT is not active
	 * @param error       receives the reason if CAT is not active
	 * @return the directory, or empty if CAT is not active and the response has been written
	 * @throws IOException if the directory cannot be opened, or the response cannot be written
	 */
	private static Optional<SessionDirectory> openSession(HookScope scope, String eventName, JsonNode event,
		Path projectDir, Map<String, String> environment, OutputStream output, PrintStream error) throws IOException
	{
		Optional<String> homeRefusal = HomeProject.refusal(projectDir,
			Platform.current().homeDirectory(environment));
		if (homeRefusal.isPresent())
		{
			reportRefusal(scope.json(), eventName, homeRefusal.get(),
				" The user should open a folder below the home folder to use CAT.", output, error);
			return Optional.empty();
		}
		try
		{
			// A Claude Code subagent's input carries its parent's session_id, and its shells the parent's
			// CLAUDE_CODE_SESSION_ID, so the subagent shares its parent's CAT session directory
			return Optional.of(scope.sessionDirectory(projectDir, event, "session_id"));
		}
		catch (LinkRefusedException e)
		{
			reportRefusal(scope.json(), eventName, e.getMessage(), "", output, error);
			return Optional.empty();
		}
	}

	/**
	 * Reports that CAT is not active in a session: to the host, and through the response to the user and the agent.
	 *
	 * @param json      the JSON mapper that writes the response
	 * @param eventName the Claude hook event name
	 * @param refusal   why the project folder cannot be a CAT project, as stated to the user
	 * @param remedy    what the agent is told the user should do, beyond what {@code refusal} says
	 * @param output    receives the response
	 * @param error     receives {@code refusal}
	 * @throws IOException if the response cannot be written
	 */
	private static void reportRefusal(JsonMapper json, String eventName, String refusal, String remedy,
		OutputStream output, PrintStream error) throws IOException
	{
		error.println("CAT " + eventName + ": " + refusal);
		Map<String, Object> response = new LinkedHashMap<>();
		response.put("hookSpecificOutput", Map.of("hookEventName", eventName, "additionalContext",
			"CAT is not active in this session, so no CAT rules apply. CAT showed the user why: " + refusal + remedy));
		response.put("systemMessage", "CAT is not active in this session. " + refusal);
		output.write(json.writeValueAsBytes(response));
		output.write('\n');
	}

	/**
	 * Returns what the response to an event that wrote its rules tells the user.
	 *
	 * @param session       the session's CAT session directory, after every write of the event
	 * @param inSubagent    indicates whether the event is a subagent's
	 * @param userRulesRoot the folder that holds the user's rules
	 * @param projectDir    the session's project folder
	 * @param error         receives diagnostics
	 * @return the notices, which may be none
	 */
	private static List<String> userNotices(SessionDirectory session, boolean inSubagent, Path userRulesRoot,
		Path projectDir, PrintStream error)
	{
		String warning = "";
		if (!inSubagent)
			warning = RelativeRuleReference.sessionWarning(userRulesRoot, projectDir, session, error);
		List<String> notices = new ArrayList<>();
		session.ignoreNotice().ifPresent(notice -> notices.add(notice.forUser()));
		// Read after the warning, whose list of references is the event's last write
		session.linkNotice().ifPresent(notices::add);
		if (!warning.isEmpty())
			notices.add(warning);
		return notices;
	}

	/**
	 * Returns the harness's ID of the subagent that a SubagentStart input names.
	 *
	 * @param event the SubagentStart input
	 * @return the subagent's ID
	 * @throws IOException if the input lacks {@code agent_id}
	 */
	private static String agentId(JsonNode event) throws IOException
	{
		JsonNode value = event.path("agent_id");
		if (!value.isString())
			throw new IOException("The SubagentStart input lacks agent_id");
		return value.stringValue();
	}
}
