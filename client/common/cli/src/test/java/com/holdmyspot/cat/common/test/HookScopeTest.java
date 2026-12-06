package com.holdmyspot.cat.common.test;

import static com.holdmyspot.cat.common.test.SessionHarnesses.HARNESS_A;
import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.common.HookScope;
import com.holdmyspot.cat.common.fakes.test.RetiredNames;
import com.holdmyspot.cat.common.fakes.test.TestHookScope;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.runner.HarnessEnvironment;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.testng.annotations.Test;
import tools.jackson.databind.JsonNode;
import com.holdmyspot.cat.common.fakes.test.Yielding;

/**
 * Tests {@link HookScope}.
 */
public final class HookScopeTest
{
	private static final String SESSION_ID = "ff46b68a-55dd-4224-89aa-065d419b8827";

	/**
	 * Creates a test instance.
	 */
	public HookScopeTest()
	{
	}

	/**
	 * Verifies the scope returns the normalized CAT installation directory for its hook invocation.
	 */
	@Test
	public void returnsNormalizedPluginRoot() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("cat-plugin-"));
			try (HookScope scope = scope(directory, directory))
			{
				requireThat(scope.pluginRoot(), "pluginRoot").isEqualTo(directory.toAbsolutePath().normalize());
			}
		}
	}

	/**
	 * Verifies a hook scope rejects a plugin root that is not a directory.
	 */
	@Test(expectedExceptions = IOException.class,
		expectedExceptionsMessageRegExp = "CAT installation directory is not a directory")
	public void rejectsInvalidPluginRoot() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("cat-plugin-"));
			try (HookScope scope = scope(directory.resolve("missing-plugin-root"), directory))
			{
				scope.pluginRoot();
			}
		}
	}

	/**
	 * Verifies that the project of a hook event is the folder that the harness's record of the event's session names,
	 * and not the event's {@code cwd}, which follows each {@code cd} that the agent runs. The same session's later
	 * event names the same project as its first, though its {@code cwd} is a folder below the project.
	 */
	@Test
	public void projectDirIsTheRecordedProject() throws IOException
	{
		// Requirement: R-W13
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-"));
			Path project = cleanup.add(Files.createTempDirectory("cat-project-"));
			Path module = Files.createDirectories(project.resolve("client/common/cli"));
			Path elsewhere = cleanup.add(Files.createTempDirectory("cat-elsewhere-"));
			SessionRecords.write(HARNESS_A, plugin, SESSION_ID, project);
			try (HookScope scope = scope(plugin, plugin))
			{
				JsonNode started = scope.json().createObjectNode().put("cwd", elsewhere.toString()).
					put("session_id", SESSION_ID);
				JsonNode later = scope.json().createObjectNode().put("cwd", module.toString()).
					put("session_id", SESSION_ID);

				requireThat(scope.projectDir(started), "started").isEqualTo(project.toAbsolutePath().normalize());
				requireThat(scope.projectDir(later), "later").isEqualTo(project.toAbsolutePath().normalize());
			}
		}
	}

	/**
	 * Verifies that a hook event whose session has no record is refused, naming the session's ID and the folder that
	 * was searched, and that the event's {@code cwd} is not used instead.
	 */
	@Test
	public void projectDirRefusesSessionWithoutRecord() throws IOException
	{
		// Requirement: R-W13
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-"));
			Path eventDirectory = cleanup.add(Files.createTempDirectory("cat-event-"));
			try (HookScope scope = scope(plugin, plugin))
			{
				JsonNode event = scope.json().createObjectNode().put("cwd", eventDirectory.toString()).
					put("session_id", SESSION_ID);
				scope.projectDir(event);
				throw new AssertionError("Took a project from the event's cwd");
			}
			catch (IOException e)
			{
				requireThat(e.getMessage(), "message").contains(SESSION_ID).contains(plugin.toString());
			}
		}
	}

	/**
	 * Verifies that a hook event without a session ID is refused, because the record cannot be looked up.
	 */
	@Test(expectedExceptions = IOException.class, expectedExceptionsMessageRegExp = ".*lacks session_id.*")
	public void projectDirRefusesEventWithoutSessionId() throws IOException
	{
		// Requirement: R-W13
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-"));
			try (HookScope scope = scope(plugin, plugin))
			{
				scope.projectDir(scope.json().createObjectNode().put("cwd", plugin.toString()));
			}
		}
	}

	/**
	 * Verifies a scope created from a hook environment resolves the plugin root and the user's rule directory, and
	 * accepts a {@code CAT_INSTALL_DIR} that names the plugin root.
	 */
	@Test
	public void resolvesTheHookEnvironment() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-"));
			Path home = cleanup.add(Files.createTempDirectory("cat-home-"));
			Map<String, String> environment = Map.of("ROOT", plugin + " ", "USER_HOME", home.toString(),
				"CAT_INSTALL_DIR", plugin.toString(), "OTHER", "value");
			try (HookScope scope = HookScope.fromEnvironment(environment, "Harness", "ROOT", "USER_HOME", HARNESS_A,
				Yielding.waiting()))
			{
				requireThat(scope.pluginRoot(), "pluginRoot").isEqualTo(plugin.toAbsolutePath().normalize());
				requireThat(scope.userRulesRoot(), "userRulesRoot").
					isEqualTo(home.toAbsolutePath().normalize().resolve(".cat/rules"));
			}
		}
	}

	/**
	 * Verifies that a scope accepts the variables in which a jlink launcher saves the caller's locale, which it sets
	 * whenever the caller's locale is not UTF-8.
	 */
	@Test
	public void acceptsTheCallersSavedLocale() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-"));
			Map<String, String> environment = Map.of("ROOT", plugin.toString(), "USER_HOME", plugin.toString(),
				"CAT_CALLER_LC_ALL", "+C", "CAT_CALLER_LC_CTYPE", "-");
			try (HookScope scope = HookScope.fromEnvironment(environment, "Harness", "ROOT", "USER_HOME", HARNESS_A,
				Yielding.waiting()))
			{
				requireThat(scope.pluginRoot(), "pluginRoot").isEqualTo(plugin.toAbsolutePath().normalize());
			}
		}
	}

	/**
	 * Verifies a hook in a harness launched through run-part accepts its inherited output-file variable.
	 *
	 * @throws IOException if the fixture cannot be created or the hook environment is rejected
	 */
	@Test
	public void acceptsTheRunPartOutput() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-"));
			Map<String, String> environment = Map.of("ROOT", plugin.toString(), "USER_HOME", plugin.toString(),
				"CAT_RUN_PART_OUTPUT", plugin.resolve("output.txt").toString());
			try (HookScope scope = HookScope.fromEnvironment(environment, "Harness", "ROOT", "USER_HOME", HARNESS_A,
				Yielding.waiting()))
			{
				requireThat(scope.pluginRoot(), "pluginRoot").isEqualTo(plugin.toAbsolutePath().normalize());
			}
		}
	}

	/**
	 * Verifies that a scope accepts the variable that marks a nested session, which a runner sets in every
	 * session that it starts, so that CAT's hooks run in those sessions.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void acceptsTheRunMarker() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-plugin-"));
			Map<String, String> environment = Map.of("ROOT", plugin.toString(), "USER_HOME", plugin.toString(),
				HarnessEnvironment.NESTED_SESSION_VARIABLE, HarnessEnvironment.NESTED_SESSION_VALUE);
			try (HookScope scope = HookScope.fromEnvironment(environment, "Harness", "ROOT", "USER_HOME", HARNESS_A,
				Yielding.waiting()))
			{
				requireThat(scope.pluginRoot(), "pluginRoot").isEqualTo(plugin.toAbsolutePath().normalize());
			}
		}
	}

	/**
	 * Verifies a hook environment without the plugin root is rejected with the harness and the variable's name.
	 */
	@Test(expectedExceptions = IOException.class, expectedExceptionsMessageRegExp = "Harness ROOT is not set")
	public void rejectsAnEnvironmentWithoutTheRoot() throws IOException
	{
		HookScope.fromEnvironment(Map.of("ROOT", " ", "USER_HOME", "home"), "Harness", "ROOT", "USER_HOME",
			HARNESS_A, Yielding.waiting());
	}

	/**
	 * Verifies a hook environment without the home directory is rejected with the harness and the variable's name.
	 */
	@Test(expectedExceptions = IOException.class, expectedExceptionsMessageRegExp = "Harness USER_HOME is not set")
	public void rejectsAnEnvironmentWithoutTheHome() throws IOException
	{
		HookScope.fromEnvironment(Map.of("ROOT", "plugin"), "Harness", "ROOT", "USER_HOME", HARNESS_A, Yielding.waiting());
	}

	/**
	 * Verifies a hook environment that sets a CAT variable other than a matching {@code CAT_INSTALL_DIR} is rejected.
	 */
	@Test(expectedExceptions = IOException.class,
		expectedExceptionsMessageRegExp = "CAT_INSTALL_DIR conflicts with Harness ROOT")
	public void rejectsAConflictingCatVariable() throws IOException
	{
		HookScope.fromEnvironment(Map.of("ROOT", "plugin", "USER_HOME", "home", "CAT_INSTALL_DIR", "other"), "Harness",
			"ROOT", "USER_HOME", HARNESS_A, Yielding.waiting());
	}

	/**
	 * Verifies a hook environment that still sets the retired variable of an earlier runner is accepted, because the
	 * variable carries nothing that a hook reads.
	 *
	 * @throws IOException if the environment is rejected
	 */
	@Test
	public void toleratesRetiredHostVariable() throws IOException
	{
		// Requirement: R-I118
		HookScope.fromEnvironment(Map.of("ROOT", "plugin", "USER_HOME", "home", RetiredNames.HOST_VARIABLE,
			"subscription"), "Harness", "ROOT", "USER_HOME", HARNESS_A, Yielding.waiting());
	}

	/**
	 * Verifies accepting known launcher variables does not allow an unrelated CAT variable.
	 *
	 * @throws IOException always
	 */
	@Test(expectedExceptions = IOException.class,
		expectedExceptionsMessageRegExp = "CAT_UNEXPECTED conflicts with Harness ROOT")
	public void rejectsAnUnknownCatVariable() throws IOException
	{
		HookScope.fromEnvironment(Map.of("ROOT", "plugin", "USER_HOME", "home", "CAT_UNEXPECTED", "value"), "Harness",
			"ROOT", "USER_HOME", HARNESS_A, Yielding.waiting());
	}

	/**
	 * Verifies an empty hook input is read as an empty event.
	 */
	@Test
	public void readsAnEmptyInputAsAnEmptyEvent() throws IOException
	{
		try (HookScope scope = scope(Path.of("plugin"), Path.of("home")))
		{
			requireThat(scope.readEvent("Event", new ByteArrayInputStream(new byte[0])).isEmpty(), "isEmpty").isTrue();
		}
	}

	/**
	 * Verifies a hook input larger than 1 MiB is rejected with the event's name.
	 */
	@Test(expectedExceptions = IOException.class, expectedExceptionsMessageRegExp = "Event input is too large")
	public void rejectsAnOversizedInput() throws IOException
	{
		try (HookScope scope = scope(Path.of("plugin"), Path.of("home")))
		{
			scope.readEvent("Event", new ByteArrayInputStream(new byte[1_048_577]));
		}
	}

	/**
	 * Verifies a hook input that is not a JSON object is rejected with the event's name.
	 */
	@Test(expectedExceptions = IOException.class, expectedExceptionsMessageRegExp = "Event input must be a JSON object")
	public void rejectsAnInputThatIsNotAnObject() throws IOException
	{
		try (HookScope scope = scope(Path.of("plugin"), Path.of("home")))
		{
			scope.readEvent("Event", new ByteArrayInputStream("[]".getBytes(UTF_8)));
		}
	}

	/**
	 * Verifies the subagent type is blank unless the event names it as text.
	 */
	@Test
	public void returnsTheSubagentTypeOnlyWhenItIsText() throws IOException
	{
		try (HookScope scope = scope(Path.of("plugin"), Path.of("home")))
		{
			String named = scope.subagentType(scope.json().readTree("{\"agent_type\":\"reviewer\"}"));
			String numeric = scope.subagentType(scope.json().readTree("{\"agent_type\":1}"));
			String absent = scope.subagentType(scope.json().createObjectNode());

			requireThat(named, "named").isEqualTo("reviewer");
			requireThat(numeric, "numeric").isEmpty();
			requireThat(absent, "absent").isEmpty();
		}
	}

	/**
	 * Opens a hook scope whose harness keeps its configuration in the user's home directory.
	 *
	 * @param pluginRoot the CAT plugin root
	 * @param userHome the user's home directory
	 * @return the scope
	 */
	private static HookScope scope(Path pluginRoot, Path userHome)
	{
		return new TestHookScope(pluginRoot, userHome, HARNESS_A, userHome);
	}
}
