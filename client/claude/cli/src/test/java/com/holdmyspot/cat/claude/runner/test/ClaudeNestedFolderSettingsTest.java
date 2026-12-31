package com.holdmyspot.cat.claude.runner.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static org.testng.Assert.expectThrows;

import com.holdmyspot.cat.claude.runner.ClaudeConnectionSettings;
import com.holdmyspot.cat.claude.runner.ClaudeRunner;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.TestJvmScope;
import com.holdmyspot.cat.common.fakes.test.Yielding;
import com.holdmyspot.cat.common.runner.ArchiveLinkTarget;
import com.holdmyspot.cat.common.runner.CatDenials;
import com.holdmyspot.cat.common.runner.HarnessRunnerOptions;
import com.holdmyspot.cat.common.runner.HarnessRunnerScope;
import com.holdmyspot.cat.common.runner.HarnessTemporaryRoot;
import com.holdmyspot.cat.common.runner.NestedSession;
import com.holdmyspot.cat.common.runner.NestedSessionManager;
import com.holdmyspot.cat.common.runner.SessionRequestAccess;
import com.holdmyspot.cat.common.runner.SessionRequestBroker;
import com.holdmyspot.cat.common.runner.SessionRequestCli;
import com.holdmyspot.cat.common.runner.fakes.test.TestHarnessRunnerScope;
import com.holdmyspot.cat.common.runner.policy.ChildNeeds;
import com.holdmyspot.cat.common.runner.policy.ChildPolicy;
import com.holdmyspot.cat.common.runner.policy.ExtraPermissions;
import com.holdmyspot.cat.common.runner.policy.HostAccess;
import com.holdmyspot.cat.common.runner.policy.ParentPolicy;
import com.holdmyspot.cat.common.runner.policy.PluginAccess;
import com.holdmyspot.cat.common.runner.policy.SessionRefusedException;
import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream;
import org.apache.commons.compress.archivers.tar.TarConstants;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Tests the settings that {@link ClaudeConnectionSettings} writes for a session whose folder lies below the user's
 * {@code .cat/nested} folder, where the installer's settings deny the parent's file tools every write.
 */
public final class ClaudeNestedFolderSettingsTest
{
	/**
	 * Verifies that a session whose parent's settings deny editing the folder of requested sessions may write its own
	 * folder with its file tools and its commands, while the parent's other rules still apply to it.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void ownFolderStaysWritable() throws IOException
	{
		// Requirement: R-I261
		try (NestedHome home = new NestedHome())
		{
			JsonNode settings = home.writeSettings(home.sandboxedParent(), ExtraPermissions.NONE);

			List<String> denials = strings(settings.path("permissions").path("deny"));
			for (Path own : home.ownFiles())
			{
				requireThat(editDenied(denials, own), "editDenied").withContext(own, "path").isFalse();
				requireThat(ReadRules.denies(denials, own), "readDenied").withContext(own, "path").isFalse();
				for (String denied : strings(settings.path("sandbox").path("filesystem").path("denyWrite")))
					requireThat(own.startsWith(Path.of(denied)), "writeDenied").withContext(denied, "denyWrite").isFalse();
			}
			requireThat(denials, "denials").contains(home.otherRule());
		}
	}

	/**
	 * Verifies that a session is denied, also to its file tools, the folders that requested sessions keep beside its
	 * own, those that appear after its settings are written included.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void siblingFoldersAreDenied() throws IOException
	{
		// Requirement: R-I261
		try (NestedHome home = new NestedHome())
		{
			JsonNode settings = home.writeSettings(home.sandboxedParent(), ExtraPermissions.NONE);

			List<String> denials = strings(settings.path("permissions").path("deny"));
			Path later = Files.createDirectories(home.ownFolder.resolveSibling("later/project"));
			for (Path other : List.of(home.sibling.resolve("project/notes.md"), later.resolve("notes.md"),
				home.nested.resolve("claude/requester/requester.json"),
				home.nested.resolve("claude/other-requester/slots/child/project/notes.md"),
				home.nested.resolve("codex/requester/slots/child/project/notes.md")))
			{
				requireThat(ReadRules.denies(denials, other), "readDenied").withContext(other, "path").isTrue();
			}
		}
	}

	/**
	 * Verifies that a session whose parent has no sandbox may edit its own folder, whatever its parent's settings deny
	 * of the folder of requested sessions, and is not limited to it.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void unsandboxedSessionIsNotLimited() throws IOException
	{
		// Requirement: R-I261
		try (NestedHome home = new NestedHome())
		{
			JsonNode settings = home.writeSettings(home.sandboxedParent().unsandboxed(), ExtraPermissions.NONE);

			List<String> denials = strings(settings.path("permissions").path("deny"));
			for (Path own : home.ownFiles())
				requireThat(editDenied(denials, own), "editDenied").withContext(own, "path").isFalse();
			requireThat(ReadRules.denies(denials, home.sibling.resolve("project/notes.md")), "siblingDenied").isFalse();

			// A write that holds the folder of requested sessions is not refused either
			home.writeSettings(home.sandboxedParent().unsandboxed(),
				new ExtraPermissions(List.of(home.userHome), Set.of()));
		}
	}

	/**
	 * Returns folders that hold, or lie inside, other requested sessions' folders, each named relative to the user's home
	 * folder, at a session's start and at its resume.
	 *
	 * @return each folder, and whether the link to it appears only before the resume
	 */
	@DataProvider
	public static Object[][] linksIntoOtherSessions()
	{
		List<String> targets = List.of(".cat/nested/claude/requester/slots/sibling", ".cat/nested/claude",
			".cat/nested/claude/requester/responses", ".cat");
		List<Object[]> cases = new ArrayList<>();
		for (String target : targets)
		{
			cases.add(new Object[]{target, false});
			cases.add(new Object[]{target, true});
		}
		return cases.toArray(Object[][]::new);
	}

	/**
	 * Verifies that a link in the session's project to a folder that holds, or lies inside, another session's folder
	 * gives the session neither a permission rule for it nor an exception from the read denial, and that the session
	 * still starts and resumes, although its parent lets its commands write the folder.
	 *
	 * @param folder  the folder that the link leads to, relative to the user's home folder
	 * @param resumes {@code true} if the link appears after the session's first settings are written
	 * @throws IOException if fixture I/O fails
	 */
	@Test(dataProvider = "linksIntoOtherSessions")
	public void linkOpensNoOtherSession(String folder, boolean resumes) throws IOException
	{
		// Requirement: R-I261
		try (NestedHome home = new NestedHome())
		{
			Path target = home.userHome.resolve(folder);
			if (resumes)
				home.writeSession(home.ownFolder, home.openParent(), ExtraPermissions.NONE);
			Files.createSymbolicLink(home.ownFolder.resolve("project/peer"), target);

			Session session = home.writeSession(home.ownFolder, home.openParent(), ExtraPermissions.NONE);

			List<String> allowed = strings(session.settings().path("permissions").path("allow"));
			List<String> denials = strings(session.settings().path("permissions").path("deny"));
			for (Path other : home.otherFiles())
			{
				if (!other.startsWith(target))
					continue;
				requireThat(covers(allowed, "Read", other), "readAllowed").withContext(other, "path").isFalse();
				requireThat(covers(allowed, "Edit", other), "editAllowed").withContext(other, "path").isFalse();
				requireThat(ReadRules.denies(denials, other), "readDenied").withContext(other, "path").isTrue();
				requireThat(session.policy().asParentPolicy().mayRead(other), "mayRead").withContext(other, "path").isFalse();
			}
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
			{true, "slots", "slots/d0/claude/child/home/.claude/cat-api-key"},
			{true, ".", "control/record.json"}
		};
	}

	/**
	 * Verifies that a link in the session's project to what the launch hides from the session gives it no permission rule
	 * for it and no exception from the read denial.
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
		try (NestedHome home = new NestedHome();
			TestJvmScope jvm = new TestJvmScope())
		{
			NestedSessionManager manager = home.requesterSlots(jvm);
			NestedSession nestedSession = manager.create("claude");
			Path folder = nestedSession.directory();
			Path base = home.userHome;
			if (inSessionFolder)
				base = folder;
			Path token = write(home.userHome.resolve("login/token"));
			Path copy = write(home.userHome.resolve("secrets/copy.txt"));
			Path file = write(base.resolve(hidden));
			Files.createSymbolicLink(Files.createDirectories(folder.resolve("project")).resolve("peer"),
				base.resolve(linked).normalize());

			Session session = home.writeSession(folder, home.openParent(), ClaudeRunner.sessionDeniedReads(manager,
				nestedSession, List.of(token.getParent(), copy),
				Map.of(Platform.current().homeVariable(), home.userHome.toString())), null);

			List<String> allowed = strings(session.settings().path("permissions").path("allow"));
			List<String> denials = strings(session.settings().path("permissions").path("deny"));
			List<String> denyRead = strings(session.settings().path("sandbox").path("filesystem").path("denyRead"));
			requireThat(covers(allowed, "Read", file), "readAllowed").isFalse();
			requireThat(covers(allowed, "Edit", file), "editAllowed").isFalse();
			requireThat(ReadRules.denies(denials, file), "readDenied").isTrue();
			requireThat(denyRead.stream().anyMatch(denied -> file.startsWith(Path.of(denied))), "commandDenied").isTrue();
		}
	}

	/**
	 * Verifies that a session below the folder of requested sessions, whose folder also holds the sessions that it
	 * requests, reads what it uses in its folder but neither CAT's records there nor the key of a requested session,
	 * one that starts after it included.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void ownRecordsAreDenied() throws IOException
	{
		// Requirement: R-I261
		try (NestedHome home = new NestedHome();
			TestJvmScope jvm = new TestJvmScope())
		{
			NestedSessionManager manager = home.requesterSlots(jvm);
			NestedSession nestedSession = manager.create("claude");
			Path folder = nestedSession.directory();
			SessionRequestAccess requestAccess = SessionRequestAccess.allowing(nestedSession, home.userHome, 1,
				Platform.current(), SessionRequestAccess.Shell.POSIX).orElseThrow();
			List<Path> records = new ArrayList<>();
			for (String record : List.of("control/record.json", "artifacts/events.log", "initial-project/notes.md",
				".lock", "slots/d0/claude/earlier/home/.claude/cat-api-key"))
			{
				records.add(write(folder.resolve(record)));
			}
			List<Path> used = List.of(write(folder.resolve("project/notes.md")), write(folder.resolve("home/notes.md")),
				write(folder.resolve("claude/output.txt")), write(requestAccess.requests().resolve("request.json")),
				write(requestAccess.responses().resolve("request/response.json")));

			Session session = home.writeSession(folder, home.openParent(), ClaudeRunner.sessionDeniedReads(manager,
				nestedSession, List.of(), Map.of("HOME", home.userHome.toString())), requestAccess);
			records.add(write(folder.resolve("slots/d1/claude/later/home/.claude/cat-api-key")));

			List<String> denials = strings(session.settings().path("permissions").path("deny"));
			List<String> denyRead = strings(session.settings().path("sandbox").path("filesystem").path("denyRead"));
			for (Path record : records)
			{
				requireThat(ReadRules.denies(denials, record), "readDenied").withContext(record, "path").isTrue();
				requireThat(denyRead.stream().anyMatch(denied -> record.startsWith(Path.of(denied))), "commandDenied").
					withContext(record, "path").isTrue();
				requireThat(session.policy().asParentPolicy().mayRead(record), "mayRead").withContext(record, "path").
					isFalse();
			}
			for (Path file : used)
			{
				requireThat(ReadRules.denies(denials, file), "readDenied").withContext(file, "path").isFalse();
				requireThat(denyRead.stream().anyMatch(denied -> file.startsWith(Path.of(denied))), "commandDenied").
					withContext(file, "path").isFalse();
				requireThat(session.policy().asParentPolicy().mayRead(file), "mayRead").withContext(file, "path").isTrue();
			}
		}
	}

	/**
	 * Returns whether a session's settings are written for its start or for its resume.
	 *
	 * @return {@code false} for the start and {@code true} for the resume
	 */
	@DataProvider
	public static Object[][] startAndResume()
	{
		return new Object[][]{{false}, {true}};
	}

	/**
	 * Returns targets that the parent is denied reading, each named relative to the user's home folder, at a session's
	 * start and at its resume: a denied folder, a folder inside it and a file inside it.
	 *
	 * @return each target, and whether the link to it appears only before the resume
	 */
	@DataProvider
	public static Object[][] linksToDeniedTargets()
	{
		List<String> targets = List.of("private", "private/folder", "private/folder/notes.md");
		List<Object[]> cases = new ArrayList<>();
		for (String target : targets)
		{
			cases.add(new Object[]{target, false});
			cases.add(new Object[]{target, true});
		}
		return cases.toArray(Object[][]::new);
	}

	/**
	 * Verifies that a link in the session's project to a target that the parent is denied reading gives the session
	 * neither a permission rule for it nor an exception from the denial, and that the session still starts and resumes.
	 *
	 * @param linked  the target that the link leads to, relative to the user's home folder
	 * @param resumes {@code true} if the link appears after the session's first settings are written
	 * @throws IOException if fixture I/O fails
	 */
	@Test(dataProvider = "linksToDeniedTargets")
	public void linkToDeniedTargetStaysDenied(String linked, boolean resumes) throws IOException
	{
		// Requirement: R-I261
		try (NestedHome home = new NestedHome())
		{
			Path file = Files.createDirectories(home.userHome.resolve("private/folder")).resolve("notes.md");
			Files.writeString(file, "private");
			if (resumes)
				home.writeSession(home.ownFolder, home.denyingParent(), ExtraPermissions.NONE);
			Files.createSymbolicLink(home.ownFolder.resolve("project/peer"), home.userHome.resolve(linked));

			Session session = home.writeSession(home.ownFolder, home.denyingParent(), ExtraPermissions.NONE);

			List<String> allowed = strings(session.settings().path("permissions").path("allow"));
			List<String> denials = strings(session.settings().path("permissions").path("deny"));
			List<String> denyRead = strings(session.settings().path("sandbox").path("filesystem").path("denyRead"));
			requireThat(covers(allowed, "Read", file), "readAllowed").isFalse();
			requireThat(covers(allowed, "Edit", file), "editAllowed").isFalse();
			requireThat(ReadRules.denies(denials, file), "readDenied").isTrue();
			requireThat(denyRead.stream().anyMatch(denied -> file.startsWith(Path.of(denied))), "commandDenied").isTrue();
			requireThat(session.policy().asParentPolicy().mayRead(file), "mayRead").isFalse();
		}
	}

	/**
	 * Verifies that a link in the session's project to a target that the parent may read gives the session its rules and
	 * leaves it readable, both where the parent re-allows the target inside a denial and where the target holds a path
	 * that the parent is denied, which stays denied.
	 *
	 * @param resumes {@code true} if the session's settings are written again, as a resume writes them
	 * @throws IOException if fixture I/O fails
	 */
	@Test(dataProvider = "startAndResume")
	public void linkToReadableTargetStaysGranted(boolean resumes) throws IOException
	{
		// Requirement: R-I261
		try (NestedHome home = new NestedHome())
		{
			Path reallowed = Files.createDirectories(home.userHome.resolve("private/open")).resolve("notes.md");
			Path shared = Files.createDirectories(home.userHome.resolve("shared")).resolve("notes.md");
			Path secret = Files.writeString(shared.resolveSibling("secret.md"), "secret");
			Files.writeString(reallowed, "re-allowed");
			Files.writeString(shared, "shared");
			Files.createSymbolicLink(home.ownFolder.resolve("project/open"), reallowed.getParent());
			Files.createSymbolicLink(home.ownFolder.resolve("project/shared"), shared.getParent());
			if (resumes)
				home.writeSession(home.ownFolder, home.denyingParent(), ExtraPermissions.NONE);

			Session session = home.writeSession(home.ownFolder, home.denyingParent(), ExtraPermissions.NONE);

			List<String> allowed = strings(session.settings().path("permissions").path("allow"));
			List<String> denials = strings(session.settings().path("permissions").path("deny"));
			for (Path file : List.of(reallowed, shared))
			{
				requireThat(covers(allowed, "Read", file), "readAllowed").withContext(file, "path").isTrue();
				requireThat(covers(allowed, "Edit", file), "editAllowed").withContext(file, "path").isTrue();
				requireThat(ReadRules.denies(denials, file), "readDenied").withContext(file, "path").isFalse();
				requireThat(session.policy().asParentPolicy().mayRead(file), "mayRead").withContext(file, "path").isTrue();
			}
			requireThat(ReadRules.denies(denials, secret), "secretDenied").isTrue();
			requireThat(session.policy().asParentPolicy().mayRead(secret), "secretMayRead").isFalse();
		}
	}

	/**
	 * Verifies that the policy that CAT reports for a session, and its commands' sandbox, deny the folders of other
	 * sessions and leave the session's own folder readable.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void policyDeniesOtherSessions() throws IOException
	{
		// Requirement: R-I261
		try (NestedHome home = new NestedHome())
		{
			Session session = home.writeSession(home.ownFolder, home.openParent(), ExtraPermissions.NONE);

			List<String> denyRead = strings(session.settings().path("sandbox").path("filesystem").path("denyRead"));
			for (Path other : home.otherFiles())
			{
				requireThat(session.policy().asParentPolicy().mayRead(other), "mayRead").withContext(other, "path").isFalse();
				requireThat(denyRead.stream().anyMatch(denied -> other.startsWith(Path.of(denied))), "commandDenied").
					withContext(other, "path").isTrue();
			}
			for (Path own : home.ownFiles())
			{
				requireThat(session.policy().asParentPolicy().mayRead(own), "mayRead").withContext(own, "path").isTrue();
				requireThat(denyRead.stream().anyMatch(denied -> own.startsWith(Path.of(denied))), "commandDenied").
					withContext(own, "path").isFalse();
			}
		}
	}

	/**
	 * Verifies that the policy that CAT reports for a session refuses, also to a plugin selection, a folder that another
	 * session gets after the session's settings are written.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void policyDeniesLaterSibling() throws IOException
	{
		// Requirement: R-I261
		try (NestedHome home = new NestedHome())
		{
			ParentPolicy policy = home.writeSession(home.ownFolder, home.openParent(), ExtraPermissions.NONE).policy().
				asParentPolicy();
			Path later = Files.createDirectories(home.ownFolder.resolveSibling("later/plugin"));
			Path notes = Files.writeString(later.resolve("notes.md"), "another session's");

			requireThat(policy.mayRead(notes), "mayRead").isFalse();
			requireThat(policy.mayRead(home.ownFolder.resolve("project/notes.md")), "ownMayRead").isTrue();
			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> PluginAccess.requireTrusted(later, List.of(policy)));
			requireThat(refusal.getMessage(), "message").contains("may not read");
		}
	}

	/**
	 * Returns other sessions' folders, each named relative to the user's home folder: one that another requester's
	 * session holds, and a sibling that exists only once the session has started.
	 *
	 * @return the folders
	 */
	@DataProvider
	public static Object[][] foldersOfOtherSessions()
	{
		return new Object[][]
		{
			{".cat/nested/claude/other-requester/slots/child"},
			{".cat/nested/claude/requester/slots/later"}
		};
	}

	/**
	 * Verifies that a session that a requested session requests in turn is refused when its project links to another
	 * session's folder, whenever that folder was created.
	 *
	 * @param folder the other session's folder, relative to the user's home folder
	 * @throws IOException if fixture or broker I/O fails
	 */
	@Test(dataProvider = "foldersOfOtherSessions", timeOut = 30_000)
	public void refusesNestedLinkToOtherSession(String folder) throws IOException
	{
		// Requirement: R-I261
		try (NestedHome home = new NestedHome();
			TestJvmScope jvm = new TestJvmScope())
		{
			NestedSessionManager manager = home.requesterSlots(jvm);
			NestedSession nestedSession = manager.create("claude");
			ChildPolicy policy = home.writeSession(nestedSession.directory(), home.openParent(), ExtraPermissions.NONE).
				policy();
			SessionRequestAccess.allowing(nestedSession, home.userHome, 1, Platform.current(),
				SessionRequestAccess.Shell.POSIX);
			Path requests = SessionRequestAccess.requestsDirectory(nestedSession);
			Path target = Files.createDirectories(home.userHome.resolve(folder));
			writeLinkRequest(requests.resolve("peer.tar"), target);
			HarnessRunnerOptions options = HarnessRunnerOptions.parse(new String[]{"--artifact", home.userHome.toString(),
				"--project", nestedSession.directory().resolve("project").toString(), "--model", "model-a", "--effort",
				"effort-a", "--session-requests", "1"}, "harness", HarnessTemporaryRoot.of(home.userHome));

			try (SessionRequestBroker broker = new SessionRequestBroker(nestedSession, manager, options, null,
				policy.asParentPolicy(), (_, _, _) ->
				{
					throw new IOException("A link to another session's folder must not start a session");
				}))
			{
				broker.scan();
				int status = SessionRequestCli.execute(new String[]{"--await", "peer", "--wait", "10"}, requests,
					Clock.systemUTC(), Thread::yield, new PrintWriter(new StringWriter()));

				requireThat(status, "waitStatus").isNotEqualTo(3);
				JsonNode response = JsonMapper.builder().build().readTree(
					SessionRequestAccess.responsesDirectory(nestedSession).resolve("peer/response.json").toFile());
				requireThat(response.path("status").asString(), "status").isEqualTo("refused");
				requireThat(response.path("reason").asString(), "reason").contains("may not read").
					contains(target.toString());
			}
		}
	}

	/**
	 * Writes a session request whose project holds one symbolic link.
	 *
	 * @param file   the request archive to write
	 * @param target the link's absolute target
	 * @throws IOException if the archive cannot be written
	 */
	private static void writeLinkRequest(Path file, Path target) throws IOException
	{
		JsonMapper json = JsonMapper.builder().build();
		ObjectNode request = json.createObjectNode().put("format_version", 3).put("harness", "claude").
			put("project", "project").put("model", "haiku").put("effort", "low").put("session_transcripts", true);
		request.putArray("prompts").add("prompts/0");
		request.putArray("plugins");
		try (OutputStream bytes = Files.newOutputStream(file);
			TarArchiveOutputStream archive = new TarArchiveOutputStream(bytes))
		{
			archive.setLongFileMode(TarArchiveOutputStream.LONGFILE_GNU);
			addEntry(archive, "request.json", json.writeValueAsBytes(request));
			TarArchiveEntry link = new TarArchiveEntry("project/peer", TarConstants.LF_SYMLINK, true);
			link.setLinkName(ArchiveLinkTarget.text(target));
			archive.putArchiveEntry(link);
			archive.closeArchiveEntry();
			addEntry(archive, "project/", new byte[0]);
			addEntry(archive, "prompts/0", "read the notes".getBytes(StandardCharsets.UTF_8));
		}
	}

	/**
	 * Adds a file, or an empty directory, to an archive.
	 *
	 * @param archive the archive
	 * @param name    the entry's name, which ends with {@code /} for a directory
	 * @param content the file's bytes
	 * @throws IOException if the entry cannot be written
	 */
	private static void addEntry(TarArchiveOutputStream archive, String name, byte[] content) throws IOException
	{
		TarArchiveEntry entry = new TarArchiveEntry(name, true);
		entry.setSize(content.length);
		archive.putArchiveEntry(entry);
		archive.write(content);
		archive.closeArchiveEntry();
	}

	/**
	 * Returns folders inside the folder of requested sessions that are not the session's own, each named relative to the
	 * user's home folder.
	 *
	 * @return the folders
	 */
	@DataProvider
	public static Object[][] foldersInsideNestedFolder()
	{
		return new Object[][]
		{
			{".cat/nested/claude/requester/slots/sibling"},
			{".cat/nested/claude"}
		};
	}

	/**
	 * Verifies that an extra write of a folder inside the folder of requested sessions that is not the session's own is
	 * refused, with a reason that names both folders.
	 *
	 * @param extraWrite the folder that the session asks to write, relative to the user's home folder
	 * @throws IOException if fixture I/O fails
	 */
	@Test(dataProvider = "foldersInsideNestedFolder")
	public void refusesExtraWriteInsideNestedFolder(String extraWrite) throws IOException
	{
		// Requirement: R-I261
		try (NestedHome home = new NestedHome())
		{
			Path write = home.userHome.resolve(extraWrite);

			SessionRefusedException refusal = expectThrows(SessionRefusedException.class, () ->
				home.writeSettings(home.openParent(), new ExtraPermissions(List.of(write), Set.of())));

			requireThat(refusal.getMessage(), "message").contains("may write " + write + ",").
				contains("lies in " + home.nested);
		}
	}

	/**
	 * Verifies that an extra write of a folder inside the session's own folder is granted.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void grantsExtraWriteInsideOwnFolder() throws IOException
	{
		// Requirement: R-I261
		try (NestedHome home = new NestedHome())
		{
			Path write = Files.createDirectories(home.ownFolder.resolve("data"));

			Session session = home.writeSession(home.ownFolder, home.openParent(),
				new ExtraPermissions(List.of(write), Set.of()));

			requireThat(session.policy().writeRoots(), "writeRoots").contains(write);
		}
	}

	/**
	 * Returns the folders that hold the folder of requested sessions, each named relative to the user's home folder.
	 *
	 * @return the folders
	 */
	@DataProvider
	public static Object[][] foldersHoldingNestedFolder()
	{
		return new Object[][]
		{
			{""},
			{".cat"},
			{".cat/nested"}
		};
	}

	/**
	 * Verifies that an extra write of a folder that holds the folder of requested sessions is refused, with a reason
	 * that names both folders.
	 *
	 * @param extraWrite the folder that the session asks to write, relative to the user's home folder
	 * @throws IOException if fixture I/O fails
	 */
	@Test(dataProvider = "foldersHoldingNestedFolder")
	public void refusesExtraWriteHoldingNestedFolder(String extraWrite) throws IOException
	{
		// Requirement: R-I261
		try (NestedHome home = new NestedHome())
		{
			Path write = home.userHome.resolve(extraWrite).normalize();
			ChildPolicy parent = new ChildPolicy(List.of(home.userHome), List.of(), List.of(), List.of(),
				Set.of("api.anthropic.com"), false);

			SessionRefusedException refusal = expectThrows(SessionRefusedException.class, () ->
				home.writeSettings(parent, new ExtraPermissions(List.of(write), Set.of())));

			requireThat(refusal.getMessage(), "message").contains("may write " + write + ",").
				contains("holds " + home.nested);
		}
	}

	/**
	 * Verifies that an extra write of a folder that does not hold the folder of requested sessions is granted.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void grantsExtraWriteBesideNestedFolder() throws IOException
	{
		// Requirement: R-I261
		try (NestedHome home = new NestedHome())
		{
			Path write = Files.createDirectories(home.userHome.resolve("data"));
			ChildPolicy parent = new ChildPolicy(List.of(home.userHome), List.of(), List.of(), List.of(),
				Set.of("api.anthropic.com"), false);

			JsonNode settings = home.writeSettings(parent, new ExtraPermissions(List.of(write), Set.of()));

			requireThat(strings(settings.path("sandbox").path("filesystem").path("allowWrite")), "allowWrite").
				contains(write.toString());
		}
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
	 * Indicates whether any {@code Edit} deny rule covers a path.
	 *
	 * @param rules the permission rules of a session's settings
	 * @param path  an absolute path
	 * @return {@code true} if an {@code Edit} rule covers {@code path}
	 */
	private static boolean editDenied(List<String> rules, Path path)
	{
		List<String> patterns = new ArrayList<>();
		for (String rule : rules)
		{
			if (rule.startsWith("Edit(") && rule.endsWith(")"))
				patterns.add(rule.substring("Edit(".length(), rule.length() - 1));
		}
		return ReadRules.coveredPaths(patterns).test(path);
	}

	/**
	 * Indicates whether any of a tool's rules with an absolute pattern covers a path.
	 *
	 * @param rules the permission rules of a session's settings
	 * @param tool  the tool that the rules name
	 * @param path  an absolute path
	 * @return {@code true} if such a rule of {@code tool} covers {@code path}
	 */
	private static boolean covers(List<String> rules, String tool, Path path)
	{
		List<String> patterns = new ArrayList<>();
		for (String rule : rules)
		{
			if (rule.startsWith(tool + "(//") && rule.endsWith(")"))
				patterns.add(rule.substring(tool.length() + 1, rule.length() - 1));
		}
		return ReadRules.coveredPaths(patterns).test(path);
	}

	/**
	 * Returns the strings of a JSON array.
	 *
	 * @param array the array, or a missing node
	 * @return the strings
	 */
	private static List<String> strings(JsonNode array)
	{
		List<String> result = new ArrayList<>();
		for (JsonNode entry : array)
			result.add(entry.asString());
		return result;
	}

	/**
	 * What the launch of a session writes and reports.
	 *
	 * @param policy   the policy that CAT reports for the session
	 * @param settings the session's settings
	 */
	private record Session(ChildPolicy policy, JsonNode settings)
	{
	}

	/**
	 * A user's home folder that holds the folders of two sessions that one session requested, and the parent settings
	 * that deny editing the folder of requested sessions.
	 */
	private static final class NestedHome implements AutoCloseable
	{
		private final TemporaryDirectories cleanup = new TemporaryDirectories();
		private final Path userHome;
		private final Path nested;
		private final Path ownFolder;
		private final Path sibling;

		/**
		 * Creates the folders and the parent's settings.
		 *
		 * @throws IOException if a folder or the settings cannot be created
		 */
		private NestedHome() throws IOException
		{
			userHome = cleanup.add(Files.createTempDirectory("cat-nested-settings-")).toRealPath();
			nested = userHome.resolve(".cat/nested");
			ownFolder = Files.createDirectories(nested.resolve("claude/requester/slots/own"));
			sibling = Files.createDirectories(nested.resolve("claude/requester/slots/sibling"));
			Files.createDirectories(ownFolder.resolve("project"));
			Files.createDirectories(sibling.resolve("project"));
			for (Path other : otherFiles())
			{
				Files.createDirectories(other.getParent());
				Files.writeString(other, "another session's");
			}
			Files.writeString(userHome.resolve("settings.json"), """
				{"permissions": {"deny": ["Edit(/%s/**)", "%s"]}}""".formatted(ClaudeConnectionSettings.rulePath(nested),
				otherRule()));
		}

		/**
		 * Returns the manager that keeps the folders of the sessions that {@code requester} requests.
		 *
		 * @param jvm the services of the test
		 * @return the manager
		 * @throws IOException if the folder of the sessions cannot be created
		 */
		private NestedSessionManager requesterSlots(TestJvmScope jvm) throws IOException
		{
			return new NestedSessionManager(jvm.fileLocks(), nested.resolve("claude/requester/slots"), Clock.systemUTC(),
				Yielding.fileReplacer());
		}

		/**
		 * Returns a rule of the parent's settings that is not one of CAT's.
		 *
		 * @return the rule
		 */
		private String otherRule()
		{
			return "Edit(/" + ClaudeConnectionSettings.rulePath(userHome.resolve("documents")) + "/**)";
		}

		/**
		 * Returns the policy that bounds a session whose parent has a sandbox, may write the user's home folder and has
		 * CAT's block, computed as the request server computes it.
		 *
		 * @return the policy
		 * @throws IOException if a path cannot be resolved
		 */
		private ChildPolicy sandboxedParent() throws IOException
		{
			Set<String> hosts = Set.of("api.anthropic.com");
			ParentPolicy parent = new ParentPolicy(true, List.of(userHome), List.of(userHome.resolve(".cat"), nested),
				List.of(), List.of(), HostAccess.listed(hosts), false, List.of());
			return ChildPolicy.intersect(parent, new ChildNeeds(ownFolder, List.of(), List.of(), hosts));
		}

		/**
		 * Returns files in the session's own folder that a session uses when it may request no session.
		 *
		 * @return the files
		 */
		private List<Path> ownFiles()
		{
			return List.of(ownFolder.resolve("project/notes.md"), ownFolder.resolve("claude/output.txt"),
				ownFolder.resolve("home/notes.md"));
		}

		/**
		 * Returns the policy that bounds a session whose parent has a sandbox, may write the user's home folder and denies
		 * nothing, so that only CAT keeps the session from other sessions' folders.
		 *
		 * @return the policy
		 */
		private ChildPolicy openParent()
		{
			return new ChildPolicy(List.of(userHome), List.of(), List.of(), List.of(), Set.of("api.anthropic.com"), false);
		}

		/**
		 * Returns the policy that bounds a session whose parent has a sandbox and may write the user's home folder, but is
		 * denied reading {@code private}, apart from {@code private/open}, and {@code shared/secret.md}.
		 *
		 * @return the policy
		 */
		private ChildPolicy denyingParent()
		{
			return new ChildPolicy(List.of(userHome), List.of(),
				List.of(userHome.resolve("private"), userHome.resolve("shared/secret.md")),
				List.of(userHome.resolve("private/open")), Set.of("api.anthropic.com"), false);
		}

		/**
		 * Returns files in folders of requested sessions that are not the session's own.
		 *
		 * @return the files
		 */
		private List<Path> otherFiles()
		{
			return List.of(sibling.resolve("project/notes.md"),
				nested.resolve("claude/requester/responses/request/response.json"),
				nested.resolve("claude/other-requester/slots/child/project/notes.md"));
		}

		/**
		 * Writes the settings of the session whose folder is {@code ownFolder}.
		 *
		 * @param parent the policy that bounds the session
		 * @param extra  what the session needs beyond what Claude Code needs
		 * @return the settings
		 * @throws IOException if the settings cannot be written or are refused
		 */
		private JsonNode writeSettings(ChildPolicy parent, ExtraPermissions extra) throws IOException
		{
			return writeSession(ownFolder, parent, extra).settings();
		}

		/**
		 * Writes the settings of a session.
		 *
		 * @param sessionFolder the session's own folder
		 * @param parent        the policy that bounds the session
		 * @param extra         what the session needs beyond what Claude Code needs
		 * @return the settings and the reported policy
		 * @throws IOException if the settings cannot be written or are refused
		 */
		private Session writeSession(Path sessionFolder, ChildPolicy parent, ExtraPermissions extra) throws IOException
		{
			return writeSession(sessionFolder, parent, extra, List.of(), null);
		}

		/**
		 * Writes the settings of a session that needs nothing beyond what Claude Code needs.
		 *
		 * @param sessionFolder the session's own folder
		 * @param parent        the policy that bounds the session
		 * @param hidden        what the launch hides from the session
		 * @param requestAccess the session's access to requested sessions, or {@code null} if it may request none
		 * @return the settings and the reported policy
		 * @throws IOException if the settings cannot be written or are refused
		 */
		private Session writeSession(Path sessionFolder, ChildPolicy parent, List<Path> hidden,
			SessionRequestAccess requestAccess) throws IOException
		{
			return writeSession(sessionFolder, parent, ExtraPermissions.NONE, hidden, requestAccess);
		}

		/**
		 * Writes the settings of a session.
		 *
		 * @param sessionFolder the session's own folder
		 * @param parent        the policy that bounds the session
		 * @param extra         what the session needs beyond what Claude Code needs
		 * @param hidden        what the launch hides from the session
		 * @param requestAccess the session's access to requested sessions, or {@code null} if it may request none
		 * @return the settings and the reported policy
		 * @throws IOException if the settings cannot be written or are refused
		 */
		private Session writeSession(Path sessionFolder, ChildPolicy parent, ExtraPermissions extra, List<Path> hidden,
			SessionRequestAccess requestAccess) throws IOException
		{
			Path destination = sessionFolder.resolve("home/.claude/settings.json");
			try (HarnessRunnerScope scope = new TestHarnessRunnerScope())
			{
				ChildPolicy policy = ClaudeConnectionSettings.writeIsolatedSettings(scope,
					userHome.resolve("settings.json"), destination, sessionFolder.resolve("claude"),
					sessionFolder.resolve("home"), List.of(), sessionFolder, List.of(), CatDenials.NONE, hidden, List.of(),
					List.of(), List.of(), "", requestAccess, sessionFolder.resolve("project"), sessionFolder, parent, extra,
					"api.anthropic.com", "", true, List.of(), null, false, false);
				return new Session(policy, scope.json().readTree(Files.readString(destination)));
			}
		}

		@Override
		public void close() throws IOException
		{
			cleanup.close();
		}
	}
}
