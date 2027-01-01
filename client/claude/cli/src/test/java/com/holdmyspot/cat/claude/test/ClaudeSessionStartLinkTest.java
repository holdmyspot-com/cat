package com.holdmyspot.cat.claude.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.claude.secrets.ClaudeSessionStartHookSecrets;
import com.holdmyspot.cat.claude.secrets.ClaudeSubagentStartHookSecrets;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.ToolScope;
import com.holdmyspot.cat.common.fakes.test.GitProjects;
import com.holdmyspot.cat.common.fakes.test.TestToolScope;
import com.holdmyspot.cat.common.fakes.test.Yielding;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Map;
import java.util.stream.Stream;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import tools.jackson.databind.JsonNode;

/**
 * Tests what the Claude hooks {@link com.holdmyspot.cat.claude.ClaudeSessionStartHook} and
 * {@link com.holdmyspot.cat.claude.ClaudeSubagentStartHook} do when a link stands where one of the files or folders
 * that they write belongs.
 */
public final class ClaudeSessionStartLinkTest
{
	private static final String SESSION_ID = "6b1f7c1e-5d0a-4c55-9a8e-2f6c0f1d2e3a";
	private static final String AGENT_ID = "a1b2c3";

	/**
	 * Creates a test instance.
	 */
	public ClaudeSessionStartLinkTest()
	{
	}

	/**
	 * Returns each event with each state of the file that a linked rules file leads to.
	 *
	 * @return the event, and whether the file exists
	 */
	@DataProvider
	public Object[][] eventsAndTargets()
	{
		return new Object[][]
		{
			{"SessionStart", true},
			{"SessionStart", false},
			{"SubagentStart", true},
			{"SubagentStart", false}
		};
	}

	/**
	 * Returns the events that write the session's rules.
	 *
	 * @return one case for each event
	 */
	@DataProvider
	public Object[][] events()
	{
		return new Object[][]{{"SessionStart"}, {"SubagentStart"}};
	}

	/**
	 * Returns the folders whose links are refused.
	 *
	 * @return each folder, relative to the project
	 */
	@DataProvider
	public Object[][] keptFolders()
	{
		return new Object[][]{{".cat"}, {".cat/sessions"}};
	}

	/**
	 * Verifies that an event writes its rules file in place of a link at the file's path, and leaves what the link led
	 * to as it was.
	 *
	 * @param eventName    the hook event
	 * @param targetExists {@code true} if the link leads to an existing file
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test(dataProvider = "eventsAndTargets")
	public void writesRulesInPlaceOfLink(String eventName, boolean targetExists) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-hook-link-")).toRealPath();
			Path project = createProject(root);
			Path session = Files.createDirectories(project.resolve(".cat/sessions").resolve(SESSION_ID));
			Path rulesFile = session.resolve("rules.md");
			if (eventName.equals("SubagentStart"))
				rulesFile = Files.createDirectory(session.resolve("subagents")).resolve(AGENT_ID + ".md");
			Path outside = root.resolve("outside.md");
			if (targetExists)
				Files.writeString(outside, "theirs", UTF_8);
			Files.createSymbolicLink(rulesFile, outside);

			HookResult result = invoke(eventName, root, project);

			if (targetExists)
				requireThat(Files.readString(outside, UTF_8), "outside").isEqualTo("theirs");
			else
				requireThat(Files.notExists(outside), "outsideMissing").isTrue();
			requireThat(Files.isRegularFile(rulesFile, LinkOption.NOFOLLOW_LINKS), "rulesIsFile").
				withContext(result.error(), "error").isTrue();
			requireThat(Files.readString(rulesFile, UTF_8), "rules").contains("Team guidance");
		}
	}

	/**
	 * Verifies that an event whose session's temporary folder is a link creates a real folder, creates nothing where the
	 * link led, and tells the user about the link.
	 *
	 * @param eventName the hook event
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test(dataProvider = "events")
	public void tellsUserAboutReplacedLink(String eventName) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories(); ToolScope scope = new TestToolScope())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-hook-link-")).toRealPath();
			Path project = createProject(root);
			Path temp = Files.createDirectories(project.resolve(".cat/sessions").resolve(SESSION_ID)).resolve("temp");
			Path outside = Files.createDirectory(root.resolve("outside"));
			Files.createSymbolicLink(temp, outside);

			HookResult result = invoke(eventName, root, project);

			requireEmpty(outside);
			requireThat(Files.isDirectory(temp, LinkOption.NOFOLLOW_LINKS), "tempIsFolder").
				withContext(result.error(), "error").isTrue();
			requireThat(scope.json().readTree(result.output()).path("systemMessage").asString(), "systemMessage").
				contains(temp.toString());
		}
	}

	/**
	 * Verifies that an event that removes a link and then cannot write its rules file still tells the user about the
	 * link.
	 *
	 * @param eventName the hook event
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test(dataProvider = "events")
	public void tellsUserAboutReplacedLinkAfterFailure(String eventName) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories(); ToolScope scope = new TestToolScope())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-hook-link-")).toRealPath();
			Path project = createProject(root);
			Path session = Files.createDirectories(project.resolve(".cat/sessions").resolve(SESSION_ID));
			Path temp = Files.createSymbolicLink(session.resolve("temp"), Files.createDirectory(root.resolve("outside")));
			Path rulesFile = session.resolve("rules.md");
			if (eventName.equals("SubagentStart"))
				rulesFile = session.resolve("subagents").resolve(AGENT_ID + ".md");
			// A folder that holds a file cannot be replaced by the rules file
			Files.createDirectories(rulesFile.resolve("kept"));

			HookResult result = invoke(eventName, root, project);

			requireThat(result.error(), "error").contains("CAT " + eventName + ": ");
			requireThat(scope.json().readTree(result.output()).path("systemMessage").asString(), "systemMessage").
				contains(temp.toString());
		}
	}

	/**
	 * Verifies that an event in a project whose {@code .cat} or {@code .cat/sessions} is a link creates nothing where
	 * the link leads, and tells the user and the agent that CAT is not active in the session because of that link.
	 *
	 * @param kept the folder that is a link, relative to the project
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test(dataProvider = "keptFolders")
	public void refusesLinkedKeptFolder(String kept) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories(); ToolScope scope = new TestToolScope())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-hook-link-")).toRealPath();
			Path project = Files.createDirectory(root.resolve("project"));
			Path outside = Files.createDirectory(root.resolve("outside"));
			Path linked = project.resolve(kept);
			Files.createDirectories(linked.getParent());
			Files.createSymbolicLink(linked, outside);

			for (String eventName : new String[]{"SessionStart", "SubagentStart"})
			{
				HookResult result = invoke(eventName, root, project);

				requireEmpty(outside);
				requireThat(result.error(), "error").contains("CAT " + eventName + ": ").contains(linked + " is a link");
				JsonNode response = scope.json().readTree(result.output());
				requireThat(response.path("systemMessage").asString(), "systemMessage").
					contains("CAT is not active in this session").contains(linked + " is a link");
				requireThat(response.at("/hookSpecificOutput/additionalContext").asString(), "additionalContext").
					contains("CAT is not active in this session").contains(linked + " is a link");
			}
		}
	}

	/**
	 * Verifies that a session whose project folder is reached through a link gets its rules.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void writesRulesOfProjectReachedByLink() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-hook-link-")).toRealPath();
			Path project = createProject(root);
			Path link = Files.createSymbolicLink(root.resolve("link"), project);

			HookResult result = invoke("SessionStart", root, link);

			Path rulesFile = project.resolve(".cat/sessions").resolve(SESSION_ID).resolve("rules.md");
			requireThat(result.error(), "error").isEmpty();
			requireThat(Files.readString(rulesFile, UTF_8), "rules").contains("Team guidance");
		}
	}

	/**
	 * Creates a project that holds one rule.
	 *
	 * @param root the folder to create the project in
	 * @return the project
	 * @throws IOException if the project cannot be created
	 */
	private static Path createProject(Path root) throws IOException
	{
		Path project = root.resolve("project");
		Path rules = Files.createDirectories(project.resolve(".cat/rules/common"));
		Files.writeString(rules.resolve("team.md"), "Team guidance", UTF_8);
		return project;
	}

	/**
	 * Runs the hook of an event in a project whose Git ignores the CAT session directories.
	 *
	 * @param eventName the hook event
	 * @param root      the folder in which the method creates the plugin folder and the user's home folder
	 * @param project   the folder that Claude Code started in
	 * @return the captured standard streams
	 * @throws IOException if a folder cannot be created
	 */
	private static HookResult invoke(String eventName, Path root, Path project) throws IOException
	{
		Map<String, String> environment = Map.of("CLAUDE_PLUGIN_ROOT",
			Files.createDirectories(root.resolve("plugin")).toString(), "CLAUDE_PROJECT_DIR", project.toString(),
			Platform.current().homeVariable(), Files.createDirectories(root.resolve("home")).toString());
		String agentField = "";
		if (eventName.equals("SubagentStart"))
			agentField = ",\"agent_id\":\"" + AGENT_ID + "\"";
		String input = "{\"cwd\":\"" + project.toString().replace("\\", "\\\\") + "\",\"session_id\":\"" + SESSION_ID +
			"\"" + agentField + "}";
		ByteArrayOutputStream output = new ByteArrayOutputStream();
		ByteArrayOutputStream error = new ByteArrayOutputStream();
		ByteArrayInputStream stdin = new ByteArrayInputStream(input.getBytes(UTF_8));
		PrintStream stderr = new PrintStream(error, true, UTF_8);
		if (eventName.equals("SubagentStart"))
		{
			ClaudeSubagentStartHookSecrets.getClaudeSubagentStartHookAccess().run(new String[0], stdin, output, stderr,
				environment, Yielding.waiting(), GitProjects.IGNORING);
		}
		else
		{
			ClaudeSessionStartHookSecrets.getClaudeSessionStartHookAccess().run(new String[0], stdin, output, stderr,
				environment, Yielding.waiting(), GitProjects.IGNORING);
		}
		return new HookResult(output.toString(UTF_8), error.toString(UTF_8));
	}

	/**
	 * Checks that a folder holds nothing.
	 *
	 * @param folder the folder
	 * @throws IOException if the folder cannot be listed
	 */
	private static void requireEmpty(Path folder) throws IOException
	{
		try (Stream<Path> entries = Files.list(folder))
		{
			requireThat(entries.toList(), "entries").isEmpty();
		}
	}

	/**
	 * Captures the hook's standard streams.
	 *
	 * @param output the standard output
	 * @param error  the standard error
	 */
	private record HookResult(String output, String error)
	{
	}
}
