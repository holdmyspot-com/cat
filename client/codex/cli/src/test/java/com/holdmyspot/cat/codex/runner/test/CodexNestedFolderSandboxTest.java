package com.holdmyspot.cat.codex.runner.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.codex.runner.CodexConnectionConfiguration;
import com.holdmyspot.cat.codex.runner.CodexRunner.SessionSandbox;
import com.holdmyspot.cat.codex.runner.CodexRunner;
import com.holdmyspot.cat.codex.runner.CodexSessionSandbox.ReadDenials;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.TestJvmScope;
import com.holdmyspot.cat.common.fakes.test.Yielding;
import com.holdmyspot.cat.common.runner.NestedSession;
import com.holdmyspot.cat.common.runner.NestedSessionManager;
import com.holdmyspot.cat.common.runner.login.CodexLoginService;
import com.holdmyspot.cat.common.runner.policy.ChildNeeds;
import com.holdmyspot.cat.common.runner.policy.ChildPolicy;
import com.holdmyspot.cat.common.runner.policy.HostAccess;
import com.holdmyspot.cat.common.runner.policy.ParentPolicy;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.dataformat.toml.TomlMapper;

/**
 * Tests what a Codex session reads whose folder lies below the user's {@code .cat/nested} folder, and whose project
 * links to what its launch hides from it.
 */
public final class CodexNestedFolderSandboxTest
{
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

			List<Path> granted = CodexRunner.grantedLinkTargets(manager, nestedSession, List.of(copy), Platform.LINUX_X64,
				environment, null, ParentPolicy.UNSANDBOXED, null);

			requireThat(granted, "granted").isEqualTo(List.of(shared.getParent()));

			Path configuration = folder.resolve("home/config.toml");
			CodexConnectionConfiguration.copy(folder.resolve("missing.toml"), configuration, project);
			ChildPolicy policy = new ChildPolicy(List.of(folder), List.of(), List.of(), List.of(), Set.of(), false);
			SessionSandbox sandbox = CodexRunner.sessionSandbox(configuration, manager, nestedSession, List.of(), List.of(),
				List.of(copy), Platform.LINUX_X64, environment, null, CodexRunner.appServerCommand("codex", false), policy,
				ReadDenials.WHOLE_FOLDERS, null);

			requireThat(access(configuration, sandbox.profile(), file), "hiddenAccess").isEqualTo("deny");
			requireThat(access(configuration, sandbox.profile(), shared), "sharedAccess").isEqualTo("read");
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

			List<Path> granted = CodexRunner.grantedLinkTargets(manager, nestedSession, List.of(), Platform.LINUX_X64,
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
				List.of(), Platform.LINUX_X64, Map.of("HOME", userHome.toString(), "PATH", ""), null,
				CodexRunner.appServerCommand("codex", false), policy, ReadDenials.WHOLE_FOLDERS, null);
			Path laterKey = write(folder.resolve("slots/d0/codex/child/home/.codex/cat-api-key"));

			for (Path file : List.of(record, events, laterKey))
				requireThat(access(configuration, sandbox.profile(), file), "access").isEqualTo("deny");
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
	 * most specific entry that holds the file, where a denial wins over another entry for the same path.
	 *
	 * @param configuration the configuration that holds the profiles
	 * @param profile       the profile's name
	 * @param file          an absolute path
	 * @return {@code deny}, {@code read}, {@code write}, or an empty string if no entry holds the file
	 * @throws IOException if the configuration cannot be read
	 */
	private static String access(Path configuration, String profile, Path file) throws IOException
	{
		JsonNode permissions = TomlMapper.builder().build().readTree(Files.readString(configuration)).
			path("permissions");
		int depth = -1;
		List<String> accesses = new ArrayList<>();
		for (String name = profile; permissions.has(name);
			name = permissions.path(name).path("extends").stringValue(""))
		{
			JsonNode filesystem = permissions.path(name).path("filesystem");
			for (String path : filesystem.propertyNames())
			{
				if (path.startsWith(":") || !file.startsWith(Path.of(path)))
					continue;
				int count = Path.of(path).getNameCount();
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
