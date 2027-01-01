package com.holdmyspot.cat.common.test;

import static com.holdmyspot.cat.common.test.SessionHarnesses.HARNESS_A;
import static com.holdmyspot.cat.common.test.SessionHarnesses.HARNESS_B;
import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.SessionHarness;
import com.holdmyspot.cat.common.SessionDirectory;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.ToolScope;
import com.holdmyspot.cat.common.fakes.test.GitProjects;
import com.holdmyspot.cat.common.fakes.test.TestToolScope;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.testng.annotations.Test;
import com.holdmyspot.cat.common.fakes.test.Yielding;

/**
 * Tests {@link ToolScope}.
 */
public final class ToolScopeTest
{
	private static final String SESSION_ID = "ff46b68a-55dd-4224-89aa-065d419b8827";
	private static final String OTHER_SESSION_ID = "01a147d8-bf56-7283-92b4-12dcaeb53738";

	/**
	 * Creates the test fixture.
	 */
	public ToolScopeTest()
	{
	}

	/**
	 * Verifies a scope without a session has no CAT session directory and names no session variable.
	 *
	 * @throws IOException if the CAT session directory cannot be resolved
	 */
	@Test
	public void defaultScopeHasNoSession() throws IOException
	{
		try (ToolScope scope = new TestToolScope())
		{
			requireThat(scope.sessionDirectory(), "sessionDirectory").isEqualTo(Optional.empty());
			requireThat(scope.missingSession(), "missingSession").isEqualTo("No harness session variable is known");
		}
	}

	/**
	 * Verifies the CAT session directory is in the project that the harness's record of the session names, whatever
	 * folders below the project hold their own {@code .cat}, and that nothing is written outside that project.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void sessionDirectoryIsInTheRecordedProject() throws IOException
	{
		// Requirement: R-W13
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory("cat-project-"));
			Path home = cleanup.add(Files.createTempDirectory("cat-home-"));
			Path module = Files.createDirectories(project.resolve("client/common/cli"));
			// What a build whose property for the session's temporary directory stayed unresolved leaves in a module
			Files.createDirectories(module.resolve(".cat/sessions/" + SESSION_ID + "/temp"));
			SessionRecords.write(HARNESS_A, home.resolve(".harness-a"), SESSION_ID, project);

			try (ToolScope scope = ToolScope.forSession(environment(HARNESS_A, SESSION_ID, home),
				List.of(HARNESS_A, HARNESS_B), Yielding.waiting(), GitProjects.IGNORING, _ -> {}))
			{
				SessionDirectory session = scope.requireSessionDirectory();
				requireThat(session.temp(), "temp").isEqualTo(project.toAbsolutePath().normalize().
					resolve(".cat/sessions/" + SESSION_ID + "/temp"));
				requireThat(session.projectRoot(), "projectRoot").isEqualTo(project.toAbsolutePath().normalize());
			}
			requireThat(Files.exists(module.resolve(".cat/sessions/" + SESSION_ID + "/session.json")), "strayMarkerExists").
				isFalse();
		}
	}

	/**
	 * Verifies that a scope that accepts the project a harness's event names reports the link that it removed from the
	 * session's directory.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void namesLinkInAcceptedProject() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory("cat-project-"));
			Path home = cleanup.add(Files.createTempDirectory("cat-home-"));
			Path outside = cleanup.add(Files.createTempDirectory("cat-outside-"));
			Path directory = Files.createDirectories(project.resolve(".cat/sessions/" + SESSION_ID));
			Path link = Files.createSymbolicLink(directory.resolve("temp"), outside);
			List<String> notices = new ArrayList<>();

			try (ToolScope scope = ToolScope.forSession(environment(HARNESS_A, SESSION_ID, home), List.of(HARNESS_A),
				Yielding.waiting(), GitProjects.IGNORING, notices::add))
			{
				requireThat(scope.acceptProject(project), "refusal").isEqualTo(Optional.empty());
			}

			requireThat(notices.toString(), "notices").contains("CAT removed a link at " +
				link.toAbsolutePath().normalize());
		}
	}

	/**
	 * Verifies that a session without a record is refused, naming the session's ID and the folder that was searched,
	 * and that no folder is guessed or written: not the folder that holds a {@code .cat} and not the working directory.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void refusesSessionWithoutRecord() throws IOException
	{
		// Requirement: R-W13
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(Files.createTempDirectory("cat-home-"));
			try (ToolScope scope = ToolScope.forSession(environment(HARNESS_B, SESSION_ID, home),
				List.of(HARNESS_A, HARNESS_B), Yielding.waiting(), GitProjects.IGNORING, _ -> {}))
			{
				scope.requireSessionDirectory();
				throw new AssertionError("Opened a session directory without a record");
			}
			catch (IOException e)
			{
				requireThat(e.getMessage(), "message").contains(SESSION_ID).contains(home.resolve(".harness-b").toString());
			}
		}
	}

	/**
	 * Verifies the harnesses are consulted in the order given when more than one session variable is set, and that
	 * repeated calls return the same directory.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void firstSetVariableNamesSession() throws IOException
	{
		// Requirement: R-W13
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-project-"));
			Path home = cleanup.add(Files.createTempDirectory("cat-home-"));
			SessionRecords.write(HARNESS_A, home.resolve(".harness-a"), SESSION_ID, root);
			SessionRecords.write(HARNESS_B, home.resolve(".harness-b"), OTHER_SESSION_ID, root);
			Map<String, String> environment = Map.of(HARNESS_A.sessionVariable(), SESSION_ID,
				HARNESS_B.sessionVariable(), OTHER_SESSION_ID, "HOME", home.toString(), "USERPROFILE", home.toString());
			try (ToolScope scope = ToolScope.forSession(environment, List.of(HARNESS_B, HARNESS_A), Yielding.waiting(),
				GitProjects.IGNORING, _ -> {}))
			{
				SessionDirectory session = scope.requireSessionDirectory();
				requireThat(session.sessionId(), "sessionId").isEqualTo(OTHER_SESSION_ID);
				requireThat(scope.requireSessionDirectory(), "again").isReferenceEqualTo(session, "session");
			}
		}
	}

	/**
	 * Verifies a session variable that is not a UUID in canonical form is refused.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void refusesInvalidSessionVariable() throws IOException
	{
		// Requirement: R-W13
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(Files.createTempDirectory("cat-home-"));
			try (ToolScope scope = ToolScope.forSession(environment(HARNESS_A, "session", home),
				List.of(HARNESS_A), Yielding.waiting(), GitProjects.IGNORING, _ -> {}))
			{
				scope.sessionDirectory();
				throw new AssertionError("Accepted an invalid session variable");
			}
			catch (IOException e)
			{
				requireThat(e.getMessage(), "message").contains("session");
			}
		}
	}

	/**
	 * Verifies that a tool of a session whose record names the home folder, or a folder that contains it, refuses to
	 * open a CAT session directory, and that it creates nothing in the home folder.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void refusesHomeFolderAsProject() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(Files.createTempDirectory("cat-home-"));
			SessionRecords.write(HARNESS_A, home.resolve(".harness-a"), SESSION_ID, home);
			try (ToolScope scope = ToolScope.forSession(environment(HARNESS_A, SESSION_ID, home),
				List.of(HARNESS_A), Yielding.waiting(), GitProjects.IGNORING, _ -> {}))
			{
				scope.sessionDirectory();
				throw new AssertionError("Opened a CAT session directory in the home folder");
			}
			catch (IOException e)
			{
				requireThat(e.getMessage(), "message").contains(home.toString()).contains("cannot be a CAT project").
					contains("Open a folder below the home folder");
			}
			requireThat(Files.exists(home.resolve(".cat/sessions")), "sessionsRootExists").isFalse();
		}
	}

	/**
	 * Verifies that a tool of a session whose project is below the home folder opens its CAT session directory in that
	 * project, even though the home folder also holds {@code .cat}.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void usesProjectBelowHome() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(Files.createTempDirectory("cat-home-")).toRealPath();
			Files.createDirectories(home.resolve(".cat"));
			Path project = Files.createDirectories(home.resolve("project"));
			SessionRecords.write(HARNESS_A, home.resolve(".harness-a"), SESSION_ID, project);
			try (ToolScope scope = ToolScope.forSession(environment(HARNESS_A, SESSION_ID, home),
				List.of(HARNESS_A), Yielding.waiting(), GitProjects.IGNORING, _ -> {}))
			{
				requireThat(scope.requireSessionDirectory().directory(), "directory").
					isEqualTo(project.resolve(".cat/sessions/" + SESSION_ID));
			}
			requireThat(Files.exists(home.resolve(".cat/sessions")), "homeSessionsRootExists").isFalse();
		}
	}

	/**
	 * Verifies that a project that the caller names and that holds the session's CAT session directory is the session's
	 * project without a record of the session: the directory gets its {@code temp/} folder and its marker, and the
	 * project's {@code .gitignore} is left alone because the directory already existed.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void namedProjectNeedsNoRecord() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory("cat-project-"));
			Path home = cleanup.add(Files.createTempDirectory("cat-home-"));
			Path directory = Files.createDirectories(project.resolve(".cat/sessions/" + SESSION_ID));

			// No record of the session exists, so reading the harness's record would fail
			try (ToolScope scope = ToolScope.forSession(environment(HARNESS_A, SESSION_ID, home), List.of(HARNESS_A),
				Yielding.waiting(), GitProjects.NOT_IGNORING, _ -> {}))
			{
				requireThat(scope.acceptProject(project), "refusal").isEmpty();
				SessionDirectory session = scope.requireSessionDirectory();
				requireThat(session.directory(), "directory").isEqualTo(directory.toAbsolutePath().normalize());
				requireThat(session.temp(), "temp").isDirectory();
				requireThat(session.marker(), "marker").isRegularFile();
			}
			requireThat(Files.exists(project.resolve(".gitignore")), "gitignoreExists").isFalse();
		}
	}

	/**
	 * Verifies that a project that the caller names is refused, with a reason that names the folder that is missing or
	 * is not a folder, when it does not hold the session's CAT session directory, that nothing is created in it, and
	 * that the scope then finds the session's project in the harness's record.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void projectWithoutSessionFolderIsRefused() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path recorded = cleanup.add(Files.createTempDirectory("cat-project-"));
			Path home = cleanup.add(Files.createTempDirectory("cat-home-"));
			Path temporary = cleanup.add(Files.createTempDirectory("cat-named-"));
			SessionRecords.write(HARNESS_A, home.resolve(".harness-a"), SESSION_ID, recorded);
			// A folder that holds no CAT session directory for the session: the reason names the session's folder
			Path withoutSession = Files.createDirectories(temporary.resolve("without-session"));
			Path otherSession = Files.createDirectories(temporary.resolve("other-session"));
			Files.createDirectories(otherSession.resolve(".cat/sessions/" + OTHER_SESSION_ID));
			Path sessionIsFile = Files.createDirectories(temporary.resolve("session-is-file"));
			Files.createDirectories(sessionIsFile.resolve(".cat/sessions"));
			Files.writeString(sessionIsFile.resolve(".cat/sessions/" + SESSION_ID), "");
			Map<Path, String> reasons = new LinkedHashMap<>();
			reasons.put(withoutSession, withoutSession.resolve(".cat/sessions/" + SESSION_ID) + " does not exist");
			reasons.put(otherSession, otherSession.resolve(".cat/sessions/" + SESSION_ID) + " does not exist");
			reasons.put(sessionIsFile, sessionIsFile.resolve(".cat/sessions/" + SESSION_ID) + " is not a folder");
			// A path that is not a folder: the reason names that path
			Path missing = temporary.resolve("missing");
			Path file = Files.writeString(temporary.resolve("file"), "");
			reasons.put(missing, missing + " does not exist");
			reasons.put(file, file + " is not a folder");

			for (Map.Entry<Path, String> entry : reasons.entrySet())
			{
				try (ToolScope scope = ToolScope.forSession(environment(HARNESS_A, SESSION_ID, home), List.of(HARNESS_A),
					Yielding.waiting(), GitProjects.IGNORING, _ -> {}))
				{
					requireThat(scope.acceptProject(entry.getKey()), "refusal").isEqualTo(Optional.of(entry.getValue()));
					requireThat(scope.requireSessionDirectory().projectRoot(), "projectRoot").
						isEqualTo(recorded.toAbsolutePath().normalize());
				}
			}
			requireThat(Files.exists(withoutSession.resolve(".cat")), "createdInRefusedProject").isFalse();
			requireThat(Files.exists(otherSession.resolve(".cat/sessions/" + SESSION_ID)), "createdInOtherProject").
				isFalse();
		}
	}

	/**
	 * Verifies that the home folder that the caller names is refused as the session's project, even when it holds the
	 * session's CAT session directory, and that the scope then finds the session's project in the harness's record.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void namedHomeFolderIsRefused() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(Files.createTempDirectory("cat-home-")).toRealPath();
			Files.createDirectories(home.resolve(".cat/sessions/" + SESSION_ID));
			Path project = Files.createDirectories(home.resolve("project"));
			SessionRecords.write(HARNESS_A, home.resolve(".harness-a"), SESSION_ID, project);
			try (ToolScope scope = ToolScope.forSession(environment(HARNESS_A, SESSION_ID, home), List.of(HARNESS_A),
				Yielding.waiting(), GitProjects.IGNORING, _ -> {}))
			{
				requireThat(scope.acceptProject(home).orElseThrow(), "refusal").contains(home.toString()).
					contains("cannot be a CAT project");
				requireThat(scope.requireSessionDirectory().directory(), "directory").
					isEqualTo(project.resolve(".cat/sessions/" + SESSION_ID));
			}
			requireThat(Files.exists(home.resolve(".cat/sessions/" + SESSION_ID + "/temp")), "tempInHome").isFalse();
		}
	}

	/**
	 * Verifies that a project that the caller names is ignored when no session variable is set, so that the scope has
	 * no CAT session directory.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void namedProjectWithoutSessionIsIgnored() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory("cat-project-"));
			Path home = cleanup.add(Files.createTempDirectory("cat-home-"));
			Files.createDirectories(project.resolve(".cat/sessions/" + SESSION_ID));
			try (ToolScope scope = ToolScope.forSession(Map.of("HOME", home.toString(), "USERPROFILE", home.toString()),
				List.of(HARNESS_A), Yielding.waiting(), GitProjects.IGNORING, _ -> {}))
			{
				requireThat(scope.acceptProject(project), "refusal").isEmpty();
				requireThat(scope.sessionDirectory(), "sessionDirectory").isEmpty();
			}
		}
	}

	/**
	 * Returns an environment that sets one harness's session variable and the user's home directory.
	 *
	 * @param harness the harness
	 * @param sessionId the session variable's value
	 * @param home the user's home directory
	 * @return the environment
	 */
	private static Map<String, String> environment(SessionHarness harness, String sessionId, Path home)
	{
		return Map.of(harness.sessionVariable(), sessionId, "HOME", home.toString(), "USERPROFILE", home.toString());
	}
}
