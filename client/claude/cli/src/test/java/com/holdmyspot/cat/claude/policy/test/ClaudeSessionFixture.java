package com.holdmyspot.cat.claude.policy.test;

import com.holdmyspot.cat.claude.policy.ClaudePolicyReader;
import com.holdmyspot.cat.claude.policy.ClaudePolicyReading;
import com.holdmyspot.cat.claude.policy.ClaudeSession;
import com.holdmyspot.cat.claude.runner.ClaudeConnectionSettings;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.runner.policy.HarnessProcesses;
import com.holdmyspot.cat.common.runner.policy.ProcessDescription;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.runner.policy.ParentPolicy;
import com.holdmyspot.cat.common.runner.policy.PolicyRefusal;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * A Claude Code session whose files lie in a temporary folder that stands for the user's file system, and whose
 * process is a fake that reports a command line that the test chooses.
 */
final class ClaudeSessionFixture implements AutoCloseable
{
	/**
	 * The ID of the fake Claude Code process.
	 */
	static final long PROCESS_ID = 4242;
	/**
	 * The instant that the fake process started.
	 */
	static final String START = "0f1e2d3c4b5a69788796a5b4c3d2e1f0t4200000";
	/**
	 * The temporary folders.
	 */
	private final TemporaryDirectories cleanup = new TemporaryDirectories();
	/**
	 * The folder that stands for the file system's root.
	 */
	final Path root;
	/**
	 * The project folder.
	 */
	final Path project;
	/**
	 * The user's home folder.
	 */
	final Path home;
	/**
	 * Claude Code's configuration folder.
	 */
	final Path configuration;
	/**
	 * The folder of the managed settings.
	 */
	final Path managed;
	/**
	 * The folder of the managed settings that Claude Code reads only in some configurations.
	 */
	final Path otherManaged;
	/**
	 * A file that may hold managed settings in a form that CAT cannot read.
	 */
	final Path unreadableManaged;
	/**
	 * The arguments of the fake process.
	 */
	final List<String> arguments = new ArrayList<>();
	/**
	 * The instant that the fake process reports as its start.
	 */
	String reportedStart = START;
	/**
	 * Whether the fake process is running.
	 */
	boolean running = true;
	/**
	 * The environment that the fake process started with, or {@code null} if the system does not report it.
	 */
	Map<String, String> environment = Map.of();
	/**
	 * The names of the variables that readers asked the fake process's environment for.
	 */
	final Set<String> requestedVariables = new LinkedHashSet<>();

	/**
	 * Creates a fixture.
	 *
	 * @throws IOException if the folders cannot be created
	 */
	ClaudeSessionFixture() throws IOException
	{
		root = cleanup.add(Files.createTempDirectory("cat-policy-")).toRealPath();
		project = Files.createDirectories(root.resolve("project"));
		home = Files.createDirectories(root.resolve("home"));
		configuration = Files.createDirectories(home.resolve(".claude"));
		managed = root.resolve("etc/claude-code");
		otherManaged = root.resolve("mnt/c/Program Files/ClaudeCode");
		unreadableManaged = root.resolve("Library/Managed Preferences/com.anthropic.claudecode.plist");
	}

	/**
	 * Returns a path as the text of a JSON string spells it. A Windows path holds backslashes, which a JSON string
	 * spells with another backslash each.
	 *
	 * @param path the path
	 * @return the text between the quotes of the JSON string
	 */
	static String json(Path path)
	{
		return path.toString().replace("\\", "\\\\");
	}

	/**
	 * Returns the absolute path that a permission rule names as {@code //} and the path's form on a POSIX file system,
	 * which is the form that Claude Code gives a Windows path, such as {@code //c/Users/alice} for
	 * {@code C:\Users\alice}.
	 *
	 * @param path an absolute path
	 * @return the text that follows {@code Read(} or {@code Edit(} in a rule that names {@code path}
	 */
	static String rule(Path path)
	{
		return "/" + ClaudeConnectionSettings.rulePath(path);
	}

	/**
	 * Writes a file, creating its folder.
	 *
	 * @param file    the file
	 * @param content the content
	 * @return {@code file}
	 * @throws IOException if the file cannot be written
	 */
	static Path write(Path file, String content) throws IOException
	{
		Files.createDirectories(file.getParent());
		return Files.writeString(file, content);
	}

	/**
	 * Writes the user's settings.
	 *
	 * @param json the settings
	 * @throws IOException if the file cannot be written
	 */
	void userSettings(String json) throws IOException
	{
		write(configuration.resolve("settings.json"), json);
	}

	/**
	 * Writes the project's shared settings.
	 *
	 * @param json the settings
	 * @throws IOException if the file cannot be written
	 */
	void projectSettings(String json) throws IOException
	{
		write(project.resolve(".claude/settings.json"), json);
	}

	/**
	 * Writes the project's local settings.
	 *
	 * @param json the settings
	 * @throws IOException if the file cannot be written
	 */
	void localSettings(String json) throws IOException
	{
		write(project.resolve(".claude/settings.local.json"), json);
	}

	/**
	 * Returns the session.
	 *
	 * @return the session
	 */
	ClaudeSession session()
	{
		return new ClaudeSession(PROCESS_ID, project, home, configuration, Optional.empty(), managed,
			List.of(otherManaged), List.of(unreadableManaged));
	}

	/**
	 * Returns a reader whose processes are the fake process, on Linux, so that a test reads the same policy on every
	 * platform that runs it.
	 *
	 * @return the reader
	 */
	ClaudePolicyReader reader()
	{
		return reader(Platform.LINUX_X64);
	}

	/**
	 * Returns a reader that finds the session's process while it runs, on a platform.
	 *
	 * @param platform the platform that the session runs on
	 * @return the reader
	 */
	ClaudePolicyReader reader(Platform platform)
	{
		return new ClaudePolicyReader(new FakeProcesses(), platform);
	}

	/**
	 * Reads the session's policy.
	 *
	 * @return the reading
	 * @throws IOException   if a file cannot be read
	 * @throws PolicyRefusal if the policy is refused
	 */
	ClaudePolicyReading read() throws IOException, PolicyRefusal
	{
		return reader().read(session());
	}

	/**
	 * Reads the session's policy.
	 *
	 * @return the policy
	 * @throws IOException   if a file cannot be read
	 * @throws PolicyRefusal if the policy is refused
	 */
	ParentPolicy policy() throws IOException, PolicyRefusal
	{
		return read().policy();
	}

	/**
	 * Reads the session's policy, which the test expects to be refused.
	 *
	 * @return the message that the user sees
	 * @throws IOException if a file cannot be read
	 */
	String refusal() throws IOException
	{
		try
		{
			ParentPolicy policy = policy();
			throw new AssertionError("The policy was not refused: " + policy);
		}
		catch (PolicyRefusal e)
		{
			return e.messageFor(ClaudePolicyReader.HARNESS_NAME);
		}
	}

	@Override
	public void close() throws IOException
	{
		cleanup.close();
	}

	/**
	 * The fake process, as the system reports it.
	 */
	private final class FakeProcesses implements HarnessProcesses
	{
		@Override
		public Optional<ProcessDescription> find(long processId)
		{
			if (processId != PROCESS_ID || !running)
				return Optional.empty();
			return Optional.of(new ProcessDescription(processId, Optional.of(reportedStart),
				Optional.of("/usr/local/bin/claude"), Optional.empty(), Optional.of(arguments)));
		}

		@Override
		public Optional<Map<String, String>> startingEnvironment(long processId, Set<String> names)
		{
			requestedVariables.addAll(names);
			if (processId != PROCESS_ID || !running || environment == null)
				return Optional.empty();
			Map<String, String> variables = new HashMap<>(environment);
			variables.keySet().retainAll(names);
			return Optional.of(Map.copyOf(variables));
		}
	}
}
