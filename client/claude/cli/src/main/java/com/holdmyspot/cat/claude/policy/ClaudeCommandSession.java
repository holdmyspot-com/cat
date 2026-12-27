package com.holdmyspot.cat.claude.policy;

import com.holdmyspot.cat.claude.ClaudeSessionHarness;
import com.holdmyspot.cat.claude.installer.ClaudeReleaseFacts;
import com.holdmyspot.cat.common.SessionProject;
import com.holdmyspot.cat.common.SessionRecordException;
import com.holdmyspot.cat.common.facts.HarnessRelease;
import com.holdmyspot.cat.common.runner.policy.PolicyRefusal;
import com.holdmyspot.cat.common.runner.policy.ProcessDescription;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

/**
 * The Claude Code session that runs a command, which a runner launcher identifies from sources that the session's
 * commands cannot change: the Claude Code process among the launcher's ancestors, which {@code CLAUDE_PID} names, and
 * the session's transcript, which {@value #SESSION_VARIABLE} names. The transcript's first record that names a working
 * directory gives the session's project folder, and its latest record that names a version gives the release of Claude
 * Code that runs the session.
 *
 * @param session    the session
 * @param transcript the absolute path of the session's transcript
 */
public record ClaudeCommandSession(ClaudeSession session, Path transcript)
{
	/**
	 * The variable in which Claude Code gives a command the identifier of the session that runs it.
	 */
	public static final String SESSION_VARIABLE = "CLAUDE_CODE_SESSION_ID";
	/**
	 * The variable in which Claude Code gives a command the identifier of its process.
	 */
	private static final String PROCESS_VARIABLE = "CLAUDE_PID";
	/**
	 * The form of a session identifier, which names the session's transcript file.
	 */
	private static final Pattern SESSION_ID = Pattern.compile("[A-Za-z0-9-]+");
	/**
	 * The fix of a refusal whose sources a newer Claude Code gives.
	 */
	private static final String UPDATE_FIX = "Run the launcher from a session of Claude Code " +
		ClaudeReleaseFacts.SCANNED.oldest() + " or later";

	/**
	 * Creates a session that runs a command.
	 *
	 * @param session    the session
	 * @param transcript the absolute path of the session's transcript
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code transcript} is not absolute
	 */
	public ClaudeCommandSession
	{
		requireThat(session, "session").isNotNull();
		requireThat(transcript, "transcript").isNotNull().isAbsolute();
	}

	/**
	 * Finds the session that runs a command.
	 *
	 * @param environment the command's environment variables
	 * @param userHome    the user's absolute home folder
	 * @param userName    the user's login name
	 * @param ancestors   the processes that run the command, from its parent up
	 * @param json        parses the transcript's records
	 * @return the session
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code userHome} is not absolute
	 * @throws IOException              if the session's transcripts cannot be listed or read
	 * @throws PolicyRefusal            if the sources do not identify exactly one session: the environment names no
	 *                                  Claude Code process among {@code ancestors} or no session, no transcript or
	 *                                  more than one has the session's identifier, or the transcript names no project
	 *                                  folder
	 */
	public static ClaudeCommandSession find(Map<String, String> environment, Path userHome, String userName,
		List<ProcessDescription> ancestors, JsonMapper json) throws IOException, PolicyRefusal
	{
		requireThat(environment, "environment").isNotNull();
		requireThat(userHome, "userHome").isNotNull().isAbsolute();
		requireThat(userName, "userName").isNotNull();
		requireThat(ancestors, "ancestors").isNotNull();
		requireThat(json, "json").isNotNull();
		long processId = processId(environment.get(PROCESS_VARIABLE), ancestors);
		String sessionId = environment.get(SESSION_VARIABLE);
		if (sessionId == null || sessionId.isBlank())
		{
			throw new PolicyRefusal("the command's environment does not name the session in " + SESSION_VARIABLE,
				UPDATE_FIX);
		}
		if (!SESSION_ID.matcher(sessionId).matches())
		{
			throw new PolicyRefusal("the command's " + SESSION_VARIABLE + " \"" + sessionId + "\" is not a " +
				"session identifier", UPDATE_FIX);
		}
		Path configuration = ClaudeSession.configurationDirectory(environment, userHome);
		SessionProject record = record(configuration, sessionId, json);
		return new ClaudeCommandSession(ClaudeSession.of(environment, processId, release(record.transcript(), json),
			record.project(), configuration, userHome, userName), record.transcript());
	}

	/**
	 * Returns the Claude Code process that runs the command.
	 *
	 * @param value     the value of {@value #PROCESS_VARIABLE}, or null
	 * @param ancestors the processes that run the command
	 * @return the process's identifier
	 * @throws PolicyRefusal if the value names no process among {@code ancestors}
	 */
	private static long processId(String value, List<ProcessDescription> ancestors) throws PolicyRefusal
	{
		if (value == null || value.isBlank())
		{
			throw new PolicyRefusal("the command's environment does not name its Claude Code process in " +
				PROCESS_VARIABLE, UPDATE_FIX);
		}
		long processId;
		try
		{
			processId = Long.parseLong(value.strip());
		}
		catch (NumberFormatException _)
		{
			processId = 0;
		}
		long id = processId;
		if (id <= 0 || ancestors.stream().noneMatch(ancestor -> ancestor.processId() == id))
		{
			throw new PolicyRefusal("the Claude Code process \"" + value + "\" that the command's " +
				PROCESS_VARIABLE + " names does not run the launcher", "Run the launcher from a Claude Code session");
		}
		return id;
	}

	/**
	 * Finds the project folder and the transcript of a session in Claude Code's own record.
	 *
	 * @param configuration the Claude Code configuration directory
	 * @param sessionId     the session's identifier
	 * @param json          parses the transcript's records
	 * @return the project and the transcript that names it
	 * @throws IOException   if the transcript cannot be read
	 * @throws PolicyRefusal if the record is missing, is not the only one, or names no project folder
	 */
	private static SessionProject record(Path configuration, String sessionId, JsonMapper json)
		throws IOException, PolicyRefusal
	{
		try
		{
			return SessionProject.resolve(ClaudeSessionHarness.HARNESS, sessionId, configuration, json);
		}
		catch (SessionRecordException e)
		{
			throw new PolicyRefusal(e.getMessage(), "Run the launcher from a Claude Code session that keeps its " +
				"transcript, and remove any transcript that does not belong to the session");
		}
	}

	/**
	 * Finds the release of Claude Code that runs a session: the one that the latest record of its transcript to name a
	 * version names, because the earlier records of a resumed session may name the releases that ran it before.
	 *
	 * @param transcript the session's transcript
	 * @param json       parses the transcript's records
	 * @return the release, or null if no record names one
	 * @throws IOException if the transcript cannot be read
	 */
	private static HarnessRelease release(Path transcript, JsonMapper json) throws IOException
	{
		HarnessRelease latest = null;
		// Claude Code may be writing the last record, so a character that it has written only in part must not end the read
		try (BufferedReader reader = new BufferedReader(new InputStreamReader(Files.newInputStream(transcript),
			StandardCharsets.UTF_8)))
		{
			for (String line = reader.readLine(); line != null; line = reader.readLine())
			{
				if (!line.contains("\"version\""))
					continue;
				try
				{
					JsonNode version = json.readTree(line).path("version");
					if (version.isString())
						latest = HarnessRelease.parse(version.stringValue()).orElse(latest);
				}
				catch (JacksonException _)
				{
					// A record that is not JSON, such as one that is still being written, names no release
				}
			}
		}
		return latest;
	}
}
