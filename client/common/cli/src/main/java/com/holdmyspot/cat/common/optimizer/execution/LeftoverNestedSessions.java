package com.holdmyspot.cat.common.optimizer.execution;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.port.SessionPort;
import com.holdmyspot.cat.common.runner.HarnessProcessLiveness;
import com.holdmyspot.cat.common.runner.NestedSessionManager;
import com.holdmyspot.cat.common.runner.ProcessHandleLiveness;
import com.holdmyspot.cat.common.runner.policy.ProcessDescription;
import com.holdmyspot.cat.common.secrets.LeftoverNestedSessionsSecrets;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Finds the harness processes of runner runs that an earlier {@link Driver} left running.
 * <p>
 * The runner records each nested session in {@code <resultsFolder>/<harness>/<id>/control/session.json}, including the
 * nested session's owner process ({@code owner_pid}, {@code owner_started_at}) and its harness process
 * ({@code harness_pid}, {@code harness_started_at}). The session port declares the results folders, which hold the
 * nested sessions of every campaign of the project. A nested session is left over only when it is still marked
 * {@code running} and its owner process no longer exists: a nested session whose owner is alive belongs to a running
 * driver, of this or another campaign.
 * <p>
 * A manifest that cannot be parsed, or that lacks a process's {@link ProcessDescription#start() start} or holds
 * another form of it, identifies no process: without the start, a reused process identifier cannot be told apart
 * from the recorded process. A nested session whose owner process is not identified is therefore not left over, and a
 * leftover nested session whose harness process is not identified yields nothing.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 */
public final class LeftoverNestedSessions
{
	static
	{
		LeftoverNestedSessionsSecrets.setLeftoverNestedSessionsAccess(LeftoverNestedSessions::new);
	}

	private final SessionPort sessions;
	private final JsonMapper json;
	private final HarnessProcessLiveness liveness;

	/**
	 * Creates a finder that asks the operating system's process table whether each owner process is alive.
	 *
	 * @param sessions the session port that declares the results folders
	 * @param json     the JSON mapper that parses session manifests
	 * @throws NullPointerException if any of the arguments are null
	 */
	public LeftoverNestedSessions(SessionPort sessions, JsonMapper json)
	{
		this(sessions, json, new ProcessHandleLiveness());
	}

	/**
	 * Creates a finder that asks a liveness service whether each owner process is alive.
	 *
	 * @param sessions the session port that declares the results folders
	 * @param json     the JSON mapper that parses session manifests
	 * @param liveness answers whether a recorded owner process is alive
	 * @throws NullPointerException if any of the arguments are null
	 */
	private LeftoverNestedSessions(SessionPort sessions, JsonMapper json, HarnessProcessLiveness liveness)
	{
		requireThat(sessions, "sessions").isNotNull();
		requireThat(json, "json").isNotNull();
		requireThat(liveness, "liveness").isNotNull();
		this.sessions = sessions;
		this.json = json;
		this.liveness = liveness;
	}

	/**
	 * Finds the harness processes of the nested sessions, under every results folder that the session port declares, that
	 * are still marked {@code running} although their owner process no longer exists.
	 *
	 * @return the harness processes whose identifiers and starts can be parsed, in results folder and directory
	 *   order; empty if no results folder exists
	 * @throws IOException if the session folders cannot be listed or process identity is uncertain
	 */
	public List<RecordedProcess> find() throws IOException
	{
		List<RecordedProcess> processes = new ArrayList<>();
		for (Path resultsFolder : sessions.resultsFolders())
		{
			if (!Files.isDirectory(resultsFolder, LinkOption.NOFOLLOW_LINKS))
				continue;
			for (Path harness : list(resultsFolder))
			{
				for (Path sessionFolder : list(harness))
				{
					Path manifest = NestedSessionManager.manifestFile(sessionFolder);
					if (Files.isRegularFile(manifest, LinkOption.NOFOLLOW_LINKS))
						parse(Files.readAllBytes(manifest)).ifPresent(processes::add);
				}
			}
		}
		return processes;
	}

	/**
	 * Lists the subdirectories of a directory, without following links.
	 *
	 * @param directory the directory
	 * @return the subdirectories, sorted by name
	 * @throws IOException if the directory cannot be listed
	 */
	static List<Path> list(Path directory) throws IOException
	{
		List<Path> children = new ArrayList<>();
		try (DirectoryStream<Path> stream = Files.newDirectoryStream(directory))
		{
			for (Path child : stream)
			{
				if (Files.isDirectory(child, LinkOption.NOFOLLOW_LINKS))
					children.add(child);
			}
		}
		children.sort(null);
		return children;
	}

	/**
	 * Returns the harness process of a nested session that is marked running although its owner no longer exists.
	 *
	 * @param manifest the manifest's content
	 * @return the harness process; empty if the nested session is not running, the manifest cannot be parsed, the owner
	 *   process is absent or alive, or the harness process is not identified
	 * @throws IOException if owner process identity cannot be established
	 */
	private Optional<RecordedProcess> parse(byte[] manifest) throws IOException
	{
		JsonNode root;
		try
		{
			root = json.readTree(manifest);
		}
		catch (JacksonException _)
		{
			return Optional.empty();
		}
		if (root == null || !root.isObject() || !text(root, "state").equals(Optional.of("running")))
			return Optional.empty();
		Optional<RecordedProcess> owner = process(root, "owner_pid", "owner_started_at");
		if (owner.isEmpty() || liveness.isAlive(owner.get().pid(), owner.get().start()))
			return Optional.empty();
		return process(root, "harness_pid", "harness_started_at");
	}

	/**
	 * Returns a process that a manifest records.
	 *
	 * @param root the manifest
	 * @param pidField the name of the process identifier's field, a number or a string of digits
	 * @param startField the name of the start's field
	 * @return the process, or empty if either field is missing, null or malformed
	 */
	private static Optional<RecordedProcess> process(JsonNode root, String pidField, String startField)
	{
		JsonNode pidNode = root.get(pidField);
		if (pidNode == null)
			return Optional.empty();
		long pid;
		if (pidNode.isIntegralNumber() && pidNode.canConvertToLong())
			pid = pidNode.asLong();
		else if (pidNode.isString() && pidNode.asString().matches("[1-9][0-9]{0,17}"))
			pid = Long.parseLong(pidNode.asString());
		else
			return Optional.empty();
		if (pid <= 0)
			return Optional.empty();
		return text(root, startField).filter(start -> start.matches(ProcessDescription.START_PATTERN)).
			map(start -> new RecordedProcess(pid, start));
	}

	/**
	 * Returns a string field.
	 *
	 * @param root the object that holds the field
	 * @param name the field's name
	 * @return the value, or empty if the field is missing or not a string
	 */
	private static Optional<String> text(JsonNode root, String name)
	{
		JsonNode value = root.get(name);
		if (value == null || !value.isString())
			return Optional.empty();
		return Optional.of(value.asString());
	}

	/**
	 * A process that a session manifest recorded.
	 * <p>
	 * <b>Thread Safety:</b> This class is thread-safe.
	 *
	 * @param pid the process identifier
	 * @param start the process's recorded {@link ProcessDescription#start() start}
	 */
	public record RecordedProcess(long pid, String start)
	{
		/**
		 * Creates a recorded process.
		 *
		 * @param pid the process identifier
		 * @param start the process's recorded start
		 * @throws NullPointerException if {@code start} is null
		 * @throws IllegalArgumentException if {@code pid} is not positive, or {@code start} does not match
		 *   {@link ProcessDescription#START_PATTERN}
		 */
		public RecordedProcess
		{
			requireThat(pid, "pid").isPositive();
			requireThat(start, "start").matches(ProcessDescription.START_PATTERN);
		}
	}
}
