package com.holdmyspot.cat.codex.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.codex.secrets.CodexSessionStartHookSecrets;
import com.holdmyspot.cat.codex.secrets.CodexSubagentStartHookSecrets;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.ProjectRuleLoader;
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
 * Tests what the Codex hooks {@link com.holdmyspot.cat.codex.CodexSessionStartHook} and
 * {@link com.holdmyspot.cat.codex.CodexSubagentStartHook} do when a link stands where one of the files or folders
 * that they write belongs.
 */
public final class CodexSessionStartLinkTest
{
	private static final String SESSION_ID = "019a2b3c-4d5e-7f60-8a1b-2c3d4e5f6a7b";
	private static final String AGENT_ID = "019a2b3c-9a8b-7c6d-8e5f-0a1b2c3d4e5f";

	/**
	 * Creates a test instance.
	 */
	public CodexSessionStartLinkTest()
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
	 * Returns the events that write an agent's rules file.
	 *
	 * @return one case for each event
	 */
	@DataProvider
	public Object[][] events()
	{
		return new Object[][]{{"SessionStart"}, {"SubagentStart"}};
	}

	/**
	 * Returns each event with each folder whose link is refused.
	 *
	 * @return the event, and the folder relative to the project
	 */
	@DataProvider
	public Object[][] eventsAndKeptFolders()
	{
		return new Object[][]
		{
			{"SessionStart", ".cat"},
			{"SessionStart", ".cat/sessions"},
			{"SubagentStart", ".cat"},
			{"SubagentStart", ".cat/sessions"}
		};
	}

	/**
	 * Verifies that an event writes its agent's rules file in place of a link at the file's path, and leaves what the
	 * link led to as it was.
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
			Path rulesFile = Files.createDirectories(agentFolder(project, eventName)).resolve("rules.md");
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
	 * Verifies that an event in a session whose temporary folder is a link creates a real folder, creates nothing where
	 * the link led, and tells the user about the link.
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
			Path temp = Files.createDirectories(agentFolder(project, eventName)).resolve("temp");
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
			Path folder = Files.createDirectories(agentFolder(project, eventName));
			Path temp = Files.createSymbolicLink(folder.resolve("temp"), Files.createDirectory(root.resolve("outside")));
			// A folder that holds a file cannot be replaced by the rules file
			Files.createDirectories(folder.resolve("rules.md/kept"));

			HookResult result = invoke(eventName, root, project);

			JsonNode response = scope.json().readTree(result.output());
			requireThat(response.path("continue").asBoolean(true), "continue").isFalse();
			requireThat(response.path("systemMessage").asString(), "systemMessage").
				contains("CAT " + eventName + " failed: ").contains(temp.toString());
		}
	}

	/**
	 * Verifies that an event in a project whose {@code .cat} or {@code .cat/sessions} is a link creates nothing where
	 * the link leads, and answers with {@code continue} false and a message that names the link.
	 *
	 * @param eventName the hook event
	 * @param kept      the folder that is a link, relative to the project
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test(dataProvider = "eventsAndKeptFolders")
	public void refusesLinkedKeptFolder(String eventName, String kept) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories(); ToolScope scope = new TestToolScope())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-hook-link-")).toRealPath();
			Path project = Files.createDirectory(root.resolve("project"));
			Path outside = Files.createDirectory(root.resolve("outside"));
			Path linked = project.resolve(kept);
			Files.createDirectories(linked.getParent());
			Files.createSymbolicLink(linked, outside);

			HookResult result = invoke(eventName, root, project);

			requireEmpty(outside);
			JsonNode response = scope.json().readTree(result.output());
			requireThat(response.path("continue").asBoolean(true), "continue").isFalse();
			requireThat(response.path("systemMessage").asString(), "systemMessage").contains(linked + " is a link");
		}
	}

	/**
	 * Returns the CAT session directory of the agent whose rules an event writes: the session's at SessionStart, and the
	 * subagent's own at SubagentStart.
	 *
	 * @param project   the project
	 * @param eventName the hook event
	 * @return the directory
	 */
	private static Path agentFolder(Path project, String eventName)
	{
		String threadId = SESSION_ID;
		if (eventName.equals("SubagentStart"))
			threadId = AGENT_ID;
		return project.resolve(".cat/sessions").resolve(threadId);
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
	 * Runs the hook of an event in a project whose Git ignores the CAT session directories, after writing what Codex
	 * writes before it runs a hook: the session's rollout, which names the project.
	 *
	 * @param eventName the hook event
	 * @param root      the folder in which the method creates the plugin folder, the Codex home folder and the user's
	 *   home folder
	 * @param project   the folder that the session started in
	 * @return the captured standard streams
	 * @throws IOException if a folder or file cannot be created
	 */
	private static HookResult invoke(String eventName, Path root, Path project) throws IOException
	{
		Path plugin = root.resolve("plugin");
		// The guidance on reading a file whole, without which a session keeps no rules file
		Files.writeString(Files.createDirectories(plugin.resolve("rules/codex")).resolve("read-file.md"),
			"# Reading Command Output\n\nRun `" + ProjectRuleLoader.PLUGIN_ROOT_DIRECTIVE + "/bin/run-part`.\n", UTF_8);
		Path codexHome = Files.createDirectories(root.resolve("codex-home"));
		CodexRollouts.write(codexHome, SESSION_ID, SESSION_ID, project, project);
		Map<String, String> environment = Map.of("PLUGIN_ROOT", plugin.toString(), "CODEX_HOME", codexHome.toString(),
			Platform.current().homeVariable(), Files.createDirectories(root.resolve("home")).toString());
		String agentFields = "";
		if (eventName.equals("SubagentStart"))
			agentFields = ",\"agent_id\":\"" + AGENT_ID + "\",\"agent_type\":\"cat:worker\"";
		String input = "{\"session_id\":\"" + SESSION_ID + "\",\"cwd\":\"" + project.toString().replace("\\", "\\\\") +
			"\"" + agentFields + "}";
		ByteArrayOutputStream output = new ByteArrayOutputStream();
		ByteArrayOutputStream error = new ByteArrayOutputStream();
		ByteArrayInputStream stdin = new ByteArrayInputStream(input.getBytes(UTF_8));
		PrintStream stderr = new PrintStream(error, true, UTF_8);
		if (eventName.equals("SubagentStart"))
		{
			CodexSubagentStartHookSecrets.getCodexSubagentStartHookAccess().run(new String[0], stdin, output, stderr,
				environment, Yielding.waiting(), GitProjects.IGNORING);
		}
		else
		{
			CodexSessionStartHookSecrets.getCodexSessionStartHookAccess().run(new String[0], stdin, output, stderr,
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
