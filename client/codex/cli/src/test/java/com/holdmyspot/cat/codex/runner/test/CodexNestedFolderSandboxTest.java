package com.holdmyspot.cat.codex.runner.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.codex.runner.CodexConnectionConfiguration;
import com.holdmyspot.cat.codex.runner.CodexParentMultiAgentState;
import com.holdmyspot.cat.codex.runner.CodexRunner.SessionSandbox;
import com.holdmyspot.cat.codex.runner.CodexRunner;
import com.holdmyspot.cat.codex.runner.CodexSessionSandbox.ReadDenials;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.TestJvmScope;
import com.holdmyspot.cat.common.fakes.test.Yielding;
import com.holdmyspot.cat.common.runner.CatDenials;
import com.holdmyspot.cat.common.runner.HarnessDependencyCaches;
import com.holdmyspot.cat.common.runner.NestedSession;
import com.holdmyspot.cat.common.runner.NestedSessionManager;
import com.holdmyspot.cat.common.runner.SessionRequestAccess;
import com.holdmyspot.cat.common.runner.login.CodexLoginService;
import com.holdmyspot.cat.common.runner.policy.ChildNeeds;
import com.holdmyspot.cat.common.runner.policy.ChildPolicy;
import com.holdmyspot.cat.common.runner.policy.ExtraPermissions;
import com.holdmyspot.cat.common.runner.policy.HostAccess;
import com.holdmyspot.cat.common.runner.policy.ParentPolicy;
import com.holdmyspot.cat.common.runner.policy.RealPaths;
import java.io.IOException;
import java.nio.file.AccessDeniedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import org.testng.SkipException;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.dataformat.toml.TomlMapper;

/**
 * Tests what a Codex session reads whose folder lies below the user's {@code .cat/nested} folder, what it reads in its
 * project that its launch hides from it, and what a link of its project opens.
 */
public final class CodexNestedFolderSandboxTest
{
	/**
	 * How the user's home folder and its folder of requested sessions are reached.
	 */
	public enum HomeLayout
	{
		/**
		 * Both are reached without symbolic links.
		 */
		DIRECT,
		/**
		 * {@code .cat/nested} is a symbolic link to a folder outside the home folder.
		 */
		NESTED_IS_LINK,
		/**
		 * The home folder is reached through a symbolic link.
		 */
		HOME_THROUGH_LINK
	}

	/**
	 * Verifies that the policy that CAT reports for a session below the folder of requested sessions refuses reading a
	 * folder that another session gets after the session starts.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void policyDeniesLaterSibling() throws IOException
	{
		// Requirement: R-I261
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path userHome = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-codex-nested-")).
				toRealPath();
			Path folder = requesterSlots(jvm, userHome).create("codex").directory();
			ParentPolicy parent = new ParentPolicy(true, List.of(userHome), List.of(userHome.resolve(".cat/nested")),
				List.of(), List.of(), HostAccess.ALL, false, List.of());

			ChildPolicy policy = CodexRunner.sessionPolicy(parent, new ChildNeeds(folder, List.of(), List.of(), Set.of()),
				null, folder.resolve("home/.codex"));
			Path later = write(folder.resolveSibling("later/project/notes.md"));

			requireThat(policy.asParentPolicy().mayRead(later), "laterMayRead").isFalse();
			requireThat(policy.asParentPolicy().mayRead(write(folder.resolve("project/notes.md"))), "ownMayRead").
				isTrue();
		}
	}

	/**
	 * Returns links to what a launch hides from its session: the link's target and a file that it would open, each
	 * relative to the session's own folder for the records that CAT keeps there, and to the user's home folder otherwise.
	 *
	 * @return whether the paths are relative to the session's folder, the link's target and the file
	 */
	@DataProvider
	public static Object[][] linksToHiddenFiles()
	{
		return new Object[][]
		{
			// A file of a login folder, a harness's login file and a copy of a secret
			{false, "login/token", "login/token"},
			{false, ".codex/auth.json", ".codex/auth.json"},
			{false, "secrets/copy.txt", "secrets/copy.txt"},
			// The runner's records in the session's own folder, which lies in the results folder of its launch
			{true, "control/record.json", "control/record.json"},
			{true, "artifacts", "artifacts/events.log"},
			{true, "slots", "slots/d0/codex/child/home/.codex/cat-api-key"},
			{true, ".", "control/record.json"}
		};
	}

	/**
	 * Verifies that a link in the session's project to what the launch hides from the session is no target that the
	 * session is granted, and that the thread's profile keeps the file denied.
	 *
	 * @param inSessionFolder {@code true} if the paths are relative to the session's folder
	 * @param linked          the link's target
	 * @param hidden          a file that the link would open
	 * @throws IOException if fixture I/O fails
	 */
	@Test(dataProvider = "linksToHiddenFiles")
	public void linkOpensNothingTheLaunchHides(boolean inSessionFolder, String linked, String hidden) throws IOException
	{
		// Requirement: R-I261
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path userHome = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-codex-links-")).
				toRealPath();
			NestedSessionManager manager = requesterSlots(jvm, userHome);
			NestedSession nestedSession = manager.create("codex");
			manager.snapshotProject(nestedSession);
			Path folder = nestedSession.directory();
			Path base = userHome;
			if (inSessionFolder)
				base = folder;
			Path token = write(userHome.resolve("login/token"));
			Path copy = write(userHome.resolve("secrets/copy.txt"));
			Path file = write(base.resolve(hidden));
			Path shared = write(userHome.resolve("shared/notes.md"));
			Path project = Files.createDirectories(folder.resolve("project"));
			Path target = base.resolve(linked).normalize();
			Files.createSymbolicLink(project.resolve("peer"), target);
			Files.createSymbolicLink(project.resolve("shared"), shared.getParent());
			Map<String, String> environment = Map.of("HOME", userHome.toString(), "PATH", "",
				CodexLoginService.FOLDER_VARIABLE, token.getParent().toString());

			List<Path> granted = CodexRunner.grantedLinkTargets(manager, nestedSession, List.of(), CatDenials.NONE,
				List.of(copy), Platform.LINUX_X64,
				environment, null, ParentPolicy.UNSANDBOXED, null);

			requireThat(granted, "granted").isEqualTo(List.of(shared.getParent()));

			Path configuration = folder.resolve("home/config.toml");
			CodexConnectionConfiguration.copy(folder.resolve("missing.toml"), configuration, project);
			ChildPolicy policy = new ChildPolicy(List.of(folder), List.of(), List.of(), List.of(), Set.of(), false);
			SessionSandbox sandbox = CodexRunner.sessionSandbox(configuration, manager, nestedSession, List.of(), List.of(),
				CatDenials.NONE, List.of(copy), Platform.LINUX_X64, environment, null,
					CodexRunner.appServerCommand("codex", false), policy,
				ReadDenials.WHOLE_FOLDERS, null);

			requireThat(access(configuration, sandbox.profile(), project, file), "hiddenAccess").isEqualTo("deny");
			requireThat(access(configuration, sandbox.profile(), project, shared), "sharedAccess").isEqualTo("read");
		}
	}

	/**
	 * Verifies that a link in the session's project to a target that the parent is denied reading is no target that the
	 * session is granted, while a re-allowed folder inside the denial is one.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void linkToDeniedTargetIsNotGranted() throws IOException
	{
		// Requirement: R-I261
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path userHome = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-codex-denied-")).
				toRealPath();
			NestedSessionManager manager = requesterSlots(jvm, userHome);
			NestedSession nestedSession = manager.create("codex");
			Path notes = write(userHome.resolve("private/notes.md"));
			Path open = write(userHome.resolve("private/open/notes.md"));
			Path project = Files.createDirectories(nestedSession.directory().resolve("project"));
			Files.createSymbolicLink(project.resolve("notes.md"), notes);
			Files.createSymbolicLink(project.resolve("open"), open.getParent());
			ParentPolicy bound = new ParentPolicy(true, List.of(userHome), List.of(),
				List.of(userHome.resolve("private")), List.of(userHome.resolve("private/open")), HostAccess.ALL, false,
				List.of());

			List<Path> granted = CodexRunner.grantedLinkTargets(manager, nestedSession, List.of(), CatDenials.NONE,
				List.of(), Platform.LINUX_X64,
				Map.of("HOME", userHome.toString()), null, bound, null);

			requireThat(granted, "granted").isEqualTo(List.of(open.getParent()));
		}
	}

	/**
	 * Verifies that a session whose folder lies below the folder of requested sessions is denied reading the runner's
	 * records in that folder and the keys of the sessions that it requests, including one that is requested after it
	 * starts.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void ownRecordsAreDenied() throws IOException
	{
		// Requirement: R-I261
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path userHome = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-codex-records-")).
				toRealPath();
			NestedSessionManager manager = requesterSlots(jvm, userHome);
			NestedSession nestedSession = manager.create("codex");
			Path folder = nestedSession.directory();
			Path project = Files.createDirectories(folder.resolve("project"));
			Path record = write(folder.resolve("control/record.json"));
			Path events = write(folder.resolve("artifacts/events.log"));
			Path configuration = folder.resolve("home/config.toml");
			Files.createDirectories(configuration.getParent());
			CodexConnectionConfiguration.copy(folder.resolve("missing.toml"), configuration, project);
			ChildPolicy policy = new ChildPolicy(List.of(folder), List.of(), List.of(), List.of(), Set.of(), false);

			SessionSandbox sandbox = CodexRunner.sessionSandbox(configuration, manager, nestedSession, List.of(), List.of(),
				CatDenials.NONE, List.of(), Platform.LINUX_X64, Map.of("HOME", userHome.toString(), "PATH", ""), null,
				CodexRunner.appServerCommand("codex", false), policy, ReadDenials.WHOLE_FOLDERS, null);
			Path laterKey = write(folder.resolve("slots/d0/codex/child/home/.codex/cat-api-key"));

			for (Path file : List.of(record, events, laterKey))
				requireThat(access(configuration, sandbox.profile(), project, file), "access").isEqualTo("deny");
		}
	}

	/**
	 * Returns the ways in which Codex denies a session reading: the platform, how Codex denies reads there, whether the
	 * caller's {@code PATH} has bubblewrap, how many sessions the session may request, empty for a session that has no
	 * access to requested sessions, and whether the denial also holds for folders that are created after the session
	 * starts.
	 *
	 * @return the combinations, each with every layout of the user's home folder
	 */
	@DataProvider
	public static Object[][] readDenialMethods()
	{
		Object[][] methods =
		{
			// A whole folder is denied, which also covers what is created in it later
			{Platform.LINUX_X64, ReadDenials.WHOLE_FOLDERS, false, OptionalInt.empty(), true},
			{Platform.MACOS_ARM64, ReadDenials.WHOLE_FOLDERS, false, OptionalInt.of(1), true},
			// The mounts of bubblewrap hide the folder
			{Platform.LINUX_X64, ReadDenials.WHOLE_FOLDERS, true, OptionalInt.of(1), true},
			// The session reads its responses in a folder that it may write, which Codex shows inside the denied folder
			{Platform.LINUX_X64, ReadDenials.WHOLE_FOLDERS, false, OptionalInt.of(0), true},
			{Platform.LINUX_X64, ReadDenials.WHOLE_FOLDERS, false, OptionalInt.of(1), true},
			{Platform.WINDOWS_X64, ReadDenials.BESIDE_THE_CHAIN, false, OptionalInt.of(1), false}
		};
		List<Object[]> rows = new ArrayList<>();
		for (Object[] method : methods)
		{
			for (HomeLayout layout : HomeLayout.values())
			{
				Object[] row = Arrays.copyOf(method, method.length + 1);
				row[method.length] = layout;
				rows.add(row);
			}
		}
		return rows.toArray(Object[][]::new);
	}

	/**
	 * Verifies that a sandboxed session is denied reading what other sessions keep below the folder of requested
	 * sessions, and its own session's records, while it reads its project, its home folder and the responses to its
	 * requests.
	 *
	 * @param platform           the session's platform
	 * @param denials            how Codex denies reads there
	 * @param hasBubblewrap      {@code true} if the caller's {@code PATH} has bubblewrap
	 * @param sessionRequests    how many sessions the session may request, or empty if it has no access to requested
	 *                           sessions
	 * @param coversLaterFolders {@code true} if folders created after the session starts are denied too
	 * @param layout             how the user's home folder and its folder of requested sessions are reached
	 * @throws IOException if fixture I/O fails
	 */
	@Test(dataProvider = "readDenialMethods")
	public void nestedFolderOfOtherSessionsIsDenied(Platform platform, ReadDenials denials, boolean hasBubblewrap,
		OptionalInt sessionRequests, boolean coversLaterFolders, HomeLayout layout) throws IOException
	{
		// Requirement: R-I261
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path userHome = userHome(cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(),
				"cat-codex-siblings-")).toRealPath(), layout);
			NestedSessionManager manager = requesterSlots(jvm, userHome).withFixedSlotId("slot-1");
			NestedSession nestedSession = manager.create("codex");
			manager.snapshotProject(nestedSession);
			Path folder = nestedSession.directory();
			Path project = Files.createDirectories(folder.resolve("project"));
			Path nested = userHome.resolve(".cat/nested");
			List<Path> denied = new ArrayList<>(List.of(write(nested.resolve("codex/requester/control/record.json")),
				write(nested.resolve("codex/requester/slots/sibling/project/notes.md")),
				write(nested.resolve("claude/other/slots/d0/project/notes.md")), write(folder.resolve("control/record.json")),
				write(folder.resolve("slots/d0/codex/child/home/.codex/cat-api-key"))));
			List<Path> readable = new ArrayList<>(List.of(write(project.resolve("notes.md")),
				write(folder.resolve("home/notes.md"))));
			SessionRequestAccess requestAccess = null;
			if (sessionRequests.isPresent())
			{
				requestAccess = SessionRequestAccess.allowing(nestedSession, userHome.resolve("artifact"),
					sessionRequests.getAsInt(), platform, SessionRequestAccess.Shell.POSIX).orElseThrow();
				readable.add(write(requestAccess.responses().resolve("response.json")));
			}
			Path programs = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-codex-programs-")).
				toRealPath();
			if (hasBubblewrap)
			{
				Path bubblewrap = Files.writeString(programs.resolve("bwrap"), "");
				requireThat(bubblewrap.toFile().setExecutable(true), "setExecutable").isTrue();
			}
			Path configuration = folder.resolve("home/config.toml");
			ParentPolicy parent = new ParentPolicy(true, List.of(userHome), List.of(nested), List.of(), List.of(),
				HostAccess.ALL, false, List.of());
			ChildPolicy policy = CodexRunner.sessionPolicy(parent, new ChildNeeds(folder, List.of(), List.of(), Set.of()),
				requestAccess, folder.resolve("home/.codex"));
			configure(configuration, project, requestAccess, platform, policy);

			SessionSandbox sandbox = CodexRunner.sessionSandbox(configuration, manager, nestedSession, List.of(), List.of(),
				CatDenials.NONE, List.of(), platform, environment(userHome, programs), requestAccess,
				CodexRunner.appServerCommand("codex", false), policy, denials, null);

			if (coversLaterFolders)
			{
				denied.add(write(nested.resolve("codex/requester/slots/later/project/notes.md")));
				denied.add(write(nested.resolve("claude/later/slots/d0/project/notes.md")));
			}
			// The sandbox decides by the file that a path reaches
			Path reachedProject = project.toRealPath();
			for (Path file : denied)
			{
				requireThat(isDenied(platform, configuration, sandbox, reachedProject, file.toRealPath()), "denied").
					withContext(file, "file").isTrue();
			}
			for (Path file : readable)
			{
				requireThat(isDenied(platform, configuration, sandbox, reachedProject, file.toRealPath()), "denied").
					withContext(file, "file").isFalse();
			}
			if (requestAccess != null)
			{
				// Codex starts no command when a folder that the thread's profile lets commands write is read-only around it
				for (Path written : List.of(requestAccess.requests(), requestAccess.responseArea()))
				{
					requireThat(isReadOnlyByMounts(sandbox, written.toRealPath()), "readOnly").
						withContext(written, "written").isFalse();
				}
				Path response = requestAccess.responses().resolve("response.json").toRealPath();
				requireThat(access(configuration, sandbox.profile(), reachedProject, response), "responseAccess").
					isEqualTo("read");
			}
		}
	}

	/**
	 * Verifies that a session on Linux without bubblewrap whose project links to its own folder and to its home folder
	 * is denied what another session creates after it starts or resumes, gets no permission for its own folder and keeps
	 * writing its home folder.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void linkToOwnFolderKeepsSiblingsDenied() throws IOException
	{
		// Requirement: R-I323
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path userHome = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-codex-own-link-")).
				toRealPath();
			NestedSessionManager manager = requesterSlots(jvm, userHome).withFixedSlotId("slot-1");
			NestedSession nestedSession = manager.create("codex");
			manager.snapshotProject(nestedSession);
			Path folder = nestedSession.directory();
			Path project = Files.createDirectories(folder.resolve("project"));
			Path notes = write(folder.resolve("home/notes.md"));
			Path record = write(folder.resolve("control/record.json"));
			Files.createSymbolicLink(project.resolve("own"), folder);
			Files.createSymbolicLink(project.resolve("session-home"), folder.resolve("home"));
			SessionRequestAccess requestAccess = SessionRequestAccess.allowing(nestedSession, userHome.resolve("artifact"),
				1, Platform.LINUX_X64, SessionRequestAccess.Shell.POSIX).orElseThrow();
			ParentPolicy parent = new ParentPolicy(true, List.of(userHome), List.of(userHome.resolve(".cat/nested")),
				List.of(), List.of(), HostAccess.ALL, false, List.of());
			ChildPolicy policy = CodexRunner.sessionPolicy(parent, new ChildNeeds(folder, List.of(), List.of(), Set.of()),
				requestAccess, folder.resolve("home/.codex"));
			Map<String, String> environment = environment(userHome, userHome.resolve("programs"));
			Path configuration = folder.resolve("home/config.toml");

			for (String turn : List.of("start", "resume"))
			{
				configure(configuration, project, requestAccess, Platform.LINUX_X64, policy);
				List<Path> granted = CodexRunner.grantedLinkTargets(manager, nestedSession, List.of(), CatDenials.NONE,
					List.of(), Platform.LINUX_X64, environment, requestAccess, policy.asParentPolicy(), null);
				SessionSandbox sandbox = CodexRunner.sessionSandbox(configuration, manager, nestedSession, List.of(),
					List.of(), CatDenials.NONE, List.of(), Platform.LINUX_X64, environment, requestAccess,
					CodexRunner.appServerCommand("codex", false), policy, ReadDenials.WHOLE_FOLDERS, null);
				Path later = write(userHome.resolve(".cat/nested/codex/requester/slots/later-" + turn +
					"/project/notes.md"));

				requireThat(granted, "granted").withContext(turn, "turn").doesNotContain(folder);
				for (Path file : List.of(later, record))
				{
					requireThat(isDenied(Platform.LINUX_X64, configuration, sandbox, project, file), "denied").
						withContext(file, "file").isTrue();
				}
				requireThat(isDenied(Platform.LINUX_X64, configuration, sandbox, project, notes), "homeDenied").
					withContext(turn, "turn").isFalse();
				requireThat(access(configuration, sandbox.profile(), project, notes), "homeAccess").
					withContext(turn, "turn").isEqualTo("write");
			}
		}
	}

	/**
	 * Returns whether a session reaches the folders of its responses through a write that its launch names, which holds
	 * them, or through a link of its project into its response area.
	 *
	 * @return {@code true} for the named write, {@code false} for the project link
	 */
	@DataProvider
	public static Object[][] waysToReachResponses()
	{
		return new Object[][]{{true}, {false}};
	}

	/**
	 * Verifies that a session that starts and resumes with a write that holds the folders of its responses, or with a
	 * link of its project into its response area, reads the responses, and that neither its permission profile nor the
	 * mounts of bubblewrap let it write them.
	 *
	 * @param isNamedWrite {@code true} for a write that the launch names, {@code false} for a project link
	 * @throws IOException if fixture I/O fails
	 */
	@Test(dataProvider = "waysToReachResponses")
	public void responsesStayReadOnly(boolean isNamedWrite) throws IOException
	{
		// Requirement: R-I9
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path userHome = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-codex-read-only-")).
				toRealPath();
			NestedSessionManager manager = requesterSlots(jvm, userHome).withFixedSlotId("slot-1");
			NestedSession nestedSession = manager.create("codex");
			manager.snapshotProject(nestedSession);
			Path folder = nestedSession.directory();
			Path project = Files.createDirectories(folder.resolve("project"));
			SessionRequestAccess requestAccess = SessionRequestAccess.allowing(nestedSession, userHome.resolve("artifact"),
				1, Platform.LINUX_X64, SessionRequestAccess.Shell.POSIX).orElseThrow();
			Path response = write(requestAccess.responses().resolve("response.json"));
			ExtraPermissions extraPermissions = ExtraPermissions.NONE;
			if (isNamedWrite)
				extraPermissions = new ExtraPermissions(List.of(requestAccess.responseArea()), Set.of());
			else
				Files.createSymbolicLink(project.resolve("area"), requestAccess.responseArea());
			Path programs = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-codex-programs-")).
				toRealPath();
			Path bubblewrap = Files.writeString(programs.resolve("bwrap"), "");
			requireThat(bubblewrap.toFile().setExecutable(true), "setExecutable").isTrue();
			ParentPolicy parent = new ParentPolicy(true, List.of(userHome), List.of(userHome.resolve(".cat/nested")),
				List.of(), List.of(), HostAccess.ALL, false, List.of());
			ChildPolicy policy = CodexRunner.sessionPolicy(parent,
				new ChildNeeds(folder, List.of(), List.of(), Set.of()).with(extraPermissions), requestAccess,
				folder.resolve("home/.codex"));
			Map<String, String> environment = environment(userHome, programs);
			Path configuration = folder.resolve("home/config.toml");
			Files.createDirectories(configuration.getParent());

			Path retained = null;
			for (String turn : List.of("start", "resume"))
			{
				CodexConnectionConfiguration.copy(folder.resolve("missing.toml"), configuration, project,
					HarnessDependencyCaches.NONE, folder.resolve("home/tmp"), 0, requestAccess, Platform.LINUX_X64,
					CodexParentMultiAgentState.NONE, policy, extraPermissions, retained);
				retained = configuration;
				SessionSandbox sandbox = CodexRunner.sessionSandbox(configuration, manager, nestedSession, List.of(),
					List.of(), CatDenials.NONE, List.of(), Platform.LINUX_X64, environment, requestAccess,
					CodexRunner.appServerCommand("codex", false), policy, ReadDenials.WHOLE_FOLDERS, null);

				for (Path path : List.of(requestAccess.responses(), response))
				{
					Path reached = path.toRealPath();
					requireThat(access(configuration, sandbox.profile(), project, reached), "access").
						withContext(turn, "turn").withContext(reached, "path").isEqualTo("read");
					requireThat(isReadOnlyByMounts(sandbox, reached), "readOnlyByMounts").
						withContext(turn, "turn").withContext(reached, "path").isTrue();
				}
				requireThat(isDenied(Platform.LINUX_X64, configuration, sandbox, project, response.toRealPath()), "denied").
					withContext(turn, "turn").isFalse();
			}
		}
	}

	/**
	 * Returns the folders that a requester may be denied reading that hold the folder of requested sessions, relative to
	 * the user's home folder.
	 *
	 * @return the home folder itself and the user's {@code .cat} folder
	 */
	@DataProvider
	public static Object[][] requesterDenials()
	{
		return new Object[][]{{""}, {".cat"}};
	}

	/**
	 * Verifies that a session on Linux without bubblewrap whose requester is denied reading a folder that holds the
	 * folder of requested sessions reads nothing of another session inside it, while it reads its responses.
	 *
	 * @param denial the folder that the requester is denied reading, relative to the user's home folder
	 * @throws IOException if fixture I/O fails
	 */
	@Test(dataProvider = "requesterDenials")
	public void requesterDenialHidesOtherSessions(String denial) throws IOException
	{
		// Requirement: R-I323
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path userHome = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-codex-parent-deny-")).
				toRealPath();
			NestedSessionManager manager = requesterSlots(jvm, userHome).withFixedSlotId("slot-1");
			NestedSession nestedSession = manager.create("codex");
			manager.snapshotProject(nestedSession);
			Path folder = nestedSession.directory();
			Path project = Files.createDirectories(folder.resolve("project"));
			Path denied = userHome.resolve(denial);
			Path existing = write(userHome.resolve(".cat/nested/claude/other/slots/d0/project/notes.md"));
			Path outside = write(denied.resolve("other-project/.cat/sessions/other/events.log"));
			SessionRequestAccess requestAccess = SessionRequestAccess.allowing(nestedSession, userHome.resolve("artifact"),
				1, Platform.LINUX_X64, SessionRequestAccess.Shell.POSIX).orElseThrow();
			Path response = write(requestAccess.responses().resolve("response.json"));
			ParentPolicy parent = new ParentPolicy(true, List.of(userHome), List.of(), List.of(denied), List.of(),
				HostAccess.ALL, false, List.of());
			ChildPolicy policy = CodexRunner.sessionPolicy(parent, new ChildNeeds(folder, List.of(), List.of(), Set.of()),
				requestAccess, folder.resolve("home/.codex"));
			Path configuration = folder.resolve("home/config.toml");
			configure(configuration, project, requestAccess, Platform.LINUX_X64, policy);

			SessionSandbox sandbox = CodexRunner.sessionSandbox(configuration, manager, nestedSession, List.of(), List.of(),
				CatDenials.NONE, List.of(), Platform.LINUX_X64, environment(userHome, userHome.resolve("programs")),
				requestAccess, CodexRunner.appServerCommand("codex", false), policy, ReadDenials.WHOLE_FOLDERS, null);
			Path later = write(userHome.resolve(".cat/nested/codex/requester/slots/later/project/notes.md"));
			Path laterKey = write(userHome.resolve(".cat/nested/codex/requester/slots/later/home/.codex/cat-api-key"));

			for (Path file : List.of(existing, outside, later, laterKey))
			{
				requireThat(isDenied(Platform.LINUX_X64, configuration, sandbox, project, file), "denied").
					withContext(file, "file").isTrue();
			}
			requireThat(isDenied(Platform.LINUX_X64, configuration, sandbox, project, response), "responseDenied").
				isFalse();
		}
	}

	/**
	 * Returns each operating system with how Codex denies reads there and whether a session there that may request
	 * sessions may write its response area.
	 *
	 * @return the combinations
	 */
	@DataProvider
	public static Object[][] responseAreaWrites()
	{
		return new Object[][]
		{
			{Platform.LINUX_X64, ReadDenials.WHOLE_FOLDERS, true},
			{Platform.MACOS_ARM64, ReadDenials.WHOLE_FOLDERS, false},
			{Platform.WINDOWS_X64, ReadDenials.BESIDE_THE_CHAIN, false}
		};
	}

	/**
	 * Verifies that the permission profile of a session that may request sessions lets its commands write the response
	 * area only on Linux, and lets them read but not write the responses on every operating system.
	 *
	 * @param platform       the session's platform
	 * @param denials        how Codex denies reads there
	 * @param isAreaWritable {@code true} if the profile lets the commands write the response area
	 * @throws IOException if fixture I/O fails
	 */
	@Test(dataProvider = "responseAreaWrites")
	public void responseAreaIsWritableOnlyOnLinux(Platform platform, ReadDenials denials, boolean isAreaWritable)
		throws IOException
	{
		// Requirement: R-I9
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path userHome = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-codex-area-")).
				toRealPath();
			NestedSessionManager manager = requesterSlots(jvm, userHome).withFixedSlotId("slot-1");
			NestedSession nestedSession = manager.create("codex");
			manager.snapshotProject(nestedSession);
			Path folder = nestedSession.directory();
			Path project = Files.createDirectories(folder.resolve("project"));
			SessionRequestAccess requestAccess = SessionRequestAccess.allowing(nestedSession, userHome.resolve("artifact"),
				1, platform, SessionRequestAccess.Shell.POSIX).orElseThrow();
			Path response = write(requestAccess.responses().resolve("response.json"));
			ParentPolicy parent = new ParentPolicy(true, List.of(userHome), List.of(userHome.resolve(".cat/nested")),
				List.of(), List.of(), HostAccess.ALL, false, List.of());
			ChildPolicy policy = CodexRunner.sessionPolicy(parent, new ChildNeeds(folder, List.of(), List.of(), Set.of()),
				requestAccess, folder.resolve("home/.codex"));
			Path configuration = folder.resolve("home/config.toml");
			configure(configuration, project, requestAccess, platform, policy);

			SessionSandbox sandbox = CodexRunner.sessionSandbox(configuration, manager, nestedSession, List.of(), List.of(),
				CatDenials.NONE, List.of(), platform, environment(userHome, userHome.resolve("programs")), requestAccess,
				CodexRunner.appServerCommand("codex", false), policy, denials, null);

			Path reachedProject = project.toRealPath();
			String areaAccess = access(configuration, sandbox.profile(), reachedProject,
				requestAccess.responseArea().toRealPath());
			requireThat(areaAccess.equals("write"), "isAreaWritable").withContext(areaAccess, "areaAccess").
				isEqualTo(isAreaWritable);
			for (Path path : List.of(requestAccess.responses(), response))
			{
				requireThat(access(configuration, sandbox.profile(), reachedProject, path.toRealPath()), "access").
					withContext(path, "path").isEqualTo("read");
			}
			requireThat(isDenied(platform, configuration, sandbox, reachedProject, response.toRealPath()), "denied").
				isFalse();
		}
	}

	/**
	 * Writes a session's configuration as a runner does before it computes the session's sandbox.
	 *
	 * @param configuration the configuration to write
	 * @param project       the session's project
	 * @param requestAccess the session's access to requested sessions, or {@code null} if it may request none
	 * @param platform      the session's platform
	 * @param policy        the session's policy
	 * @throws IOException if the configuration cannot be written
	 */
	private static void configure(Path configuration, Path project, SessionRequestAccess requestAccess,
		Platform platform, ChildPolicy policy) throws IOException
	{
		Files.createDirectories(configuration.getParent());
		CodexConnectionConfiguration.copy(project.resolveSibling("missing.toml"), configuration, project,
			HarnessDependencyCaches.NONE, project.resolveSibling("home/tmp"), 0, requestAccess, platform,
			CodexParentMultiAgentState.NONE, policy);
	}

	/**
	 * Verifies that a session that Codex runs in its {@code elevated} implementation on Windows, which CAT denies
	 * the folder of requested sessions entry by entry, is refused when that folder, which lies behind a symbolic link,
	 * cannot be listed.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test(expectedExceptions = AccessDeniedException.class)
	public void unlistableNestedFolderRefusesLaunch() throws IOException
	{
		// Requirement: R-I261
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path userHome = userHome(cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(),
				"cat-codex-unlistable-")).toRealPath(), HomeLayout.NESTED_IS_LINK);
			NestedSessionManager manager = requesterSlots(jvm, userHome).withFixedSlotId("slot-1");
			NestedSession nestedSession = manager.create("codex");
			manager.snapshotProject(nestedSession);
			Path folder = nestedSession.directory();
			Path project = Files.createDirectories(folder.resolve("project"));
			SessionRequestAccess requestAccess = SessionRequestAccess.allowing(nestedSession,
				userHome.resolve("artifact"), 0, Platform.WINDOWS_X64, SessionRequestAccess.Shell.POSIX).orElseThrow();
			Path configuration = folder.resolve("home/config.toml");
			Files.createDirectories(configuration.getParent());
			CodexConnectionConfiguration.copy(folder.resolve("missing.toml"), configuration, project);
			Path nested = userHome.resolve(".cat/nested").toRealPath();
			ChildPolicy policy = new ChildPolicy(List.of(folder), List.of(), List.of(), List.of(), Set.of(), false);
			if (!Files.getFileStore(nested).supportsFileAttributeView("posix"))
				throw new SkipException("The file system of " + nested + " has no permissions that forbid listing it");

			Files.setPosixFilePermissions(nested, PosixFilePermissions.fromString("-wx------"));
			try
			{
				if (Files.isReadable(nested))
					throw new SkipException("The test runs with a privilege that lists " + nested + " whatever it permits");
				CodexRunner.sessionSandbox(configuration, manager, nestedSession, List.of(), List.of(),
					CatDenials.NONE, List.of(), Platform.WINDOWS_X64, environment(userHome, userHome.resolve("programs")),
					requestAccess,
					CodexRunner.appServerCommand("codex", false), policy, ReadDenials.BESIDE_THE_CHAIN, null);
			}
			finally
			{
				Files.setPosixFilePermissions(nested, PosixFilePermissions.fromString("rwx------"));
			}
		}
	}

	/**
	 * Returns the user's home folder of a test, laid out as requested.
	 *
	 * @param folder an empty folder, reached without symbolic links, in which to create the home folder
	 * @param layout how the home folder and its folder of requested sessions are reached
	 * @return the path by which the home folder is reached, which holds a symbolic link for
	 *   {@link HomeLayout#HOME_THROUGH_LINK}
	 * @throws IOException if a folder or a link cannot be created
	 */
	private static Path userHome(Path folder, HomeLayout layout) throws IOException
	{
		Path home = Files.createDirectories(folder.resolve("home"));
		return switch (layout)
		{
			case DIRECT -> home;
			case NESTED_IS_LINK ->
			{
				Path settings = Files.createDirectories(home.resolve(".cat"));
				Files.createSymbolicLink(settings.resolve("nested"), Files.createDirectories(folder.resolve("data")));
				yield home;
			}
			case HOME_THROUGH_LINK -> Files.createSymbolicLink(folder.resolve("home-link"), home);
		};
	}

	/**
	 * Verifies that a file in the session's project that the launch hides from the session, such as a copy of a secret,
	 * stays denied although the project lies inside a folder that the session is denied as a whole.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void hiddenProjectFileIsDenied() throws IOException
	{
		// Requirement: R-I261
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path userHome = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-codex-copy-")).
				toRealPath();
			NestedSessionManager manager = requesterSlots(jvm, userHome);
			NestedSession nestedSession = manager.create("codex");
			Path folder = nestedSession.directory();
			Path project = Files.createDirectories(folder.resolve("project"));
			Path copy = write(project.resolve("secret.txt"));
			Path configuration = folder.resolve("home/config.toml");
			CodexConnectionConfiguration.copy(folder.resolve("missing.toml"), configuration, project);
			ChildPolicy policy = new ChildPolicy(List.of(folder), List.of(), List.of(), List.of(), Set.of(), false);

			SessionSandbox sandbox = CodexRunner.sessionSandbox(configuration, manager, nestedSession, List.of(), List.of(),
				CatDenials.NONE, List.of(copy), Platform.MACOS_ARM64, environment(userHome, userHome.resolve("programs")), null,
				CodexRunner.appServerCommand("codex", false), policy, ReadDenials.WHOLE_FOLDERS, null);

			requireThat(access(configuration, sandbox.profile(), project, copy), "access").isEqualTo("deny");
		}
	}

	/**
	 * Returns the manager that keeps the folders of the sessions that one requester below the user's
	 * {@code .cat/nested} folder requests.
	 *
	 * @param jvm      the services of the test
	 * @param userHome the user's home folder
	 * @return the manager
	 * @throws IOException if the folder of the sessions cannot be created
	 */
	private static NestedSessionManager requesterSlots(TestJvmScope jvm, Path userHome) throws IOException
	{
		return new NestedSessionManager(jvm.fileLocks(), userHome.resolve(".cat/nested/codex/requester/slots"),
			Clock.systemUTC(), Yielding.fileReplacer());
	}

	/**
	 * Returns the environment of a session's caller.
	 *
	 * @param userHome the user's home folder
	 * @param programs the only folder of the {@code PATH}
	 * @return the environment, which names the home folder for every platform
	 */
	private static Map<String, String> environment(Path userHome, Path programs)
	{
		return Map.of("HOME", userHome.toString(), "USERPROFILE", userHome.toString(), "PATH", programs.toString());
	}

	/**
	 * Indicates whether a session's commands cannot read a file: the thread's profile denies it, or a mount of the
	 * bubblewrap around the app-server hides it. A profile entry and a mount act on the file that their path reaches
	 * through symbolic links. The Linux sandbox of Codex also hides a read-only path inside a folder that the profile
	 * denies, unless the read-only path lies inside a folder below the denial that the profile lets the commands write.
	 *
	 * @param platform      the session's platform
	 * @param configuration the configuration that holds the profiles
	 * @param sandbox       the session's sandbox
	 * @param project       the session's working folder, a real path
	 * @param file          a real path
	 * @return {@code true} if the commands cannot read the file
	 * @throws IOException if the configuration cannot be read
	 */
	private static boolean isDenied(Platform platform, Path configuration, SessionSandbox sandbox, Path project,
		Path file) throws IOException
	{
		String access = access(configuration, sandbox.profile(), project, file);
		if (access.equals("deny"))
			return true;
		if (platform.isLinux() && access.equals("read") && isHiddenByDenial(configuration, sandbox.profile(), file))
			return true;
		// A later mount shows again what an earlier empty folder hid
		Optional<Path> hiding = Optional.empty();
		List<String> command = sandbox.command();
		for (int i = 0; i < command.size(); ++i)
		{
			String option = command.get(i);
			if (option.equals("--tmpfs"))
			{
				Path hidden = reached(command.get(i + 1));
				if (file.startsWith(hidden))
					hiding = Optional.of(hidden);
			}
			boolean binds = option.equals("--bind") || option.equals("--ro-bind");
			if (binds && hiding.isPresent())
			{
				Path shown = reached(command.get(i + 2));
				if (file.startsWith(shown) && shown.startsWith(hiding.get()))
					hiding = Optional.empty();
			}
		}
		return hiding.isPresent();
	}

	/**
	 * Indicates whether the mounts of the bubblewrap around the app-server keep a session's commands from writing a
	 * path: the last mount that holds it is an empty folder or a read-only one.
	 *
	 * @param sandbox the session's sandbox
	 * @param path    a real path
	 * @return {@code true} if the mounts keep the path read-only
	 * @throws IOException if a mounted path cannot be read
	 */
	private static boolean isReadOnlyByMounts(SessionSandbox sandbox, Path path) throws IOException
	{
		boolean readOnly = false;
		List<String> command = sandbox.command();
		for (int i = 0; i < command.size(); ++i)
		{
			// The number of arguments from a mount option to the folder that it mounts on
			int destination = switch (command.get(i))
			{
				case "--tmpfs" -> 1;
				case "--bind", "--ro-bind" -> 2;
				default -> 0;
			};
			if (destination > 0 && path.startsWith(reached(command.get(i + destination))))
				readOnly = !command.get(i).equals("--bind");
		}
		return readOnly;
	}

	/**
	 * Indicates whether the Linux sandbox of Codex hides a read-only file: a profile, or a profile that it extends,
	 * denies a folder that holds it, and no folder between the two is one that the profile lets the commands write.
	 *
	 * @param configuration the configuration that holds the profiles
	 * @param profile       the profile's name
	 * @param file          a real path
	 * @return {@code true} if the file is hidden
	 * @throws IOException if the configuration cannot be read
	 */
	private static boolean isHiddenByDenial(Path configuration, String profile, Path file) throws IOException
	{
		JsonNode permissions = TomlMapper.builder().build().readTree(Files.readString(configuration)).
			path("permissions");
		List<Path> denials = new ArrayList<>();
		List<Path> writes = new ArrayList<>();
		for (String name = profile; permissions.has(name);
			name = permissions.path(name).path("extends").stringValue(""))
		{
			JsonNode filesystem = permissions.path(name).path("filesystem");
			for (String path : filesystem.propertyNames())
			{
				if (path.startsWith(":") || !file.startsWith(reached(path)))
					continue;
				String entry = filesystem.get(path).stringValue();
				if (entry.equals("deny"))
					denials.add(reached(path));
				if (entry.equals("write"))
					writes.add(reached(path));
			}
		}
		return denials.stream().anyMatch(denial ->
			writes.stream().noneMatch(write -> !write.equals(denial) && write.startsWith(denial)));
	}

	/**
	 * Returns the file or folder that a path of a sandbox's configuration reaches.
	 *
	 * @param path an absolute path
	 * @return the real path
	 * @throws IOException if a symbolic link in the path cannot be read
	 */
	private static Path reached(String path) throws IOException
	{
		return RealPaths.resolve(Path.of(path).toAbsolutePath());
	}

	/**
	 * Writes a file, creating the folders that hold it.
	 *
	 * @param file the file
	 * @return the file
	 * @throws IOException if the file cannot be written
	 */
	private static Path write(Path file) throws IOException
	{
		Files.createDirectories(file.getParent());
		return Files.writeString(file, "content");
	}

	/**
	 * Returns how a profile, together with the profiles that it extends, lets a command reach a file: the access of the
	 * most specific entry that holds the file, where a denial wins over another entry for the same path. The built-in
	 * {@code :workspace} profile, which the chain ends in, lets the session write its working folder.
	 *
	 * @param configuration the configuration that holds the profiles
	 * @param profile       the profile's name
	 * @param project       the session's working folder
	 * @param file          an absolute path
	 * @return {@code deny}, {@code read}, {@code write}, or an empty string if no entry holds the file
	 * @throws IOException if the configuration cannot be read
	 */
	private static String access(Path configuration, String profile, Path project, Path file) throws IOException
	{
		JsonNode permissions = TomlMapper.builder().build().readTree(Files.readString(configuration)).
			path("permissions");
		int depth = -1;
		List<String> accesses = new ArrayList<>();
		if (file.startsWith(project))
		{
			depth = project.getNameCount();
			accesses.add("write");
		}
		for (String name = profile; permissions.has(name);
			name = permissions.path(name).path("extends").stringValue(""))
		{
			JsonNode filesystem = permissions.path(name).path("filesystem");
			for (String path : filesystem.propertyNames())
			{
				if (path.startsWith(":"))
					continue;
				Path entry = reached(path);
				if (!file.startsWith(entry))
					continue;
				int count = entry.getNameCount();
				if (count < depth)
					continue;
				if (count > depth)
					accesses.clear();
				depth = count;
				accesses.add(filesystem.get(path).stringValue());
			}
		}
		for (String access : List.of("deny", "write", "read"))
		{
			if (accesses.contains(access))
				return access;
		}
		return "";
	}
}
