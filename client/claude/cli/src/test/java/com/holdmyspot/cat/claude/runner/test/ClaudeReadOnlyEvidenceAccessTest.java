package com.holdmyspot.cat.claude.runner.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.claude.runner.ClaudeConnectionSettings;
import com.holdmyspot.cat.claude.runner.ClaudeRunner;
import com.holdmyspot.cat.claude.runner.ClaudeSessionRole;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.TestJvmScope;
import com.holdmyspot.cat.common.fakes.test.Yielding;
import com.holdmyspot.cat.common.runner.CatDenials;
import com.holdmyspot.cat.common.runner.HarnessRunnerScope;
import com.holdmyspot.cat.common.runner.NestedSession;
import com.holdmyspot.cat.common.runner.NestedSessionManager;
import com.holdmyspot.cat.common.runner.SessionRequestAccess;
import com.holdmyspot.cat.common.runner.fakes.test.TestHarnessRunnerScope;
import com.holdmyspot.cat.common.runner.policy.ChildPolicy;
import com.holdmyspot.cat.common.runner.policy.ExtraPermissions;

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

/**
 * Verifies that a session that the optimizer starts with {@code --read-only-evidence} paths and a denied host project
 * can read that evidence and its own nested session, while the rest of the host project stays denied. The host project
 * holds the optimizer's owner session, whose responses directory holds the evidence. The sandbox of the session that
 * asks for the launch hides the host project, and the launch also carries the denial of the responses directory that
 * the request server chose, so neither denial may cover the evidence.
 */
public final class ClaudeReadOnlyEvidenceAccessTest
{
	/**
	 * Creates the test.
	 */
	public ClaudeReadOnlyEvidenceAccessTest()
	{
	}

	/**
	 * Verifies that an evaluator's settings deny its file tools none of its read-only evidence, and every other file of
	 * the host project that holds the evidence, including the other responses beside the evidence and the runner's
	 * records of its own nested session.
	 *
	 * @throws IOException if a fixture cannot be created or read
	 */
	@Test
	public void evaluatorReadsEvidenceInDeniedProject() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			HarnessRunnerScope scope = new TestHarnessRunnerScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(scope, cleanup, jvm.temporaryDirectory(), false);

			List<String> denials = fixture.denials(scope, ClaudeSessionRole.EVALUATOR.sandboxed(),
				ClaudeSessionRole.EVALUATOR.tools());

			fixture.requireEvidenceReadable(denials);
			fixture.requireRestOfHostProjectDenied(denials);
		}
	}

	/**
	 * Verifies that the settings of a session that runs in a sandbox, such as a prompt author, deny its file tools none
	 * of its read-only evidence, and every other file of the host project that holds the evidence.
	 *
	 * @throws IOException if a fixture cannot be created or read
	 */
	@Test
	public void sandboxedSessionReadsEvidence() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			HarnessRunnerScope scope = new TestHarnessRunnerScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(scope, cleanup, jvm.temporaryDirectory(), false);

			List<String> denials = fixture.denials(scope, true, List.of());

			fixture.requireEvidenceReadable(denials);
			fixture.requireRestOfHostProjectDenied(denials);
		}
	}

	/**
	 * Verifies that the settings of a session that may request sessions deny its file tools neither its read-only
	 * evidence, nor its responses directory and the read-only copies that its project's links lead to, which its own
	 * settings let it read, while the runner's records of its nested session and the rest of the host project stay
	 * denied.
	 *
	 * @throws IOException if a fixture cannot be created or read
	 */
	@Test
	public void sessionReadsItsNestedSession() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			HarnessRunnerScope scope = new TestHarnessRunnerScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(scope, cleanup, jvm.temporaryDirectory(), true);

			List<String> denials = fixture.denials(scope, true, List.of());

			fixture.requireNestedSessionReadable(denials);
			fixture.requireRestOfHostProjectDenied(denials);
		}
	}

	/**
	 * Verifies that evidence inside a folder that the launch hides from a session, here Claude Code's folder of
	 * configuration copies, stays denied to its file tools and commands, also where {@code --cat-deny-read} names that
	 * folder too, while evidence outside it stays readable, also evidence in the results folder and in a folder that only
	 * {@code --cat-deny-read} names.
	 *
	 * @param catDeniesHidden whether {@code --cat-deny-read} names the hidden folder as well
	 * @throws IOException if a fixture cannot be created or read
	 */
	@Test(dataProvider = "whetherCatDeniesHiddenFolder")
	public void grantsNoEvidenceInHiddenFolder(boolean catDeniesHidden) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			HarnessRunnerScope scope = new TestHarnessRunnerScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path temporary = jvm.temporaryDirectory();
			Path root = cleanup.add(Files.createTempDirectory(temporary, "cat-results-")).toRealPath();
			NestedSessionManager manager = new NestedSessionManager(scope.fileLocks(), root, Clock.systemUTC(),
				Yielding.fileReplacer());
			Path claudeFolder = cleanup.add(Files.createTempDirectory(temporary, "cat-claude-")).toRealPath();
			Path backups = Files.createDirectory(claudeFolder.resolve("backups"));
			Path backup = Files.writeString(backups.resolve("claude.json"), "{}");
			Path held = cleanup.add(Files.createTempDirectory(temporary, "cat-held-out-")).toRealPath();
			Path report = Files.writeString(held.resolve("report.md"), "report");
			Path earlierResult = Files.createDirectories(root.resolve("claude/earlier/artifacts"));
			Path catDenied = cleanup.add(Files.createTempDirectory(temporary, "cat-denied-")).toRealPath();
			Path ownRecord = Files.writeString(catDenied.resolve("record.md"), "record");
			List<Path> catReads = new ArrayList<>(List.of(catDenied));
			if (catDeniesHidden)
				catReads.add(backups);

			Launch launch = launch(scope, manager, claudeFolder, held, catReads, new CatDenials(catReads, List.of()),
				List.of(backup, report, earlierResult, ownRecord));

			requireDenied(launch, backup);
			for (Path path : List.of(report, earlierResult, ownRecord))
				requireReadable(launch, path);
		}
	}

	/**
	 * Returns whether {@code --cat-deny-read} names a folder that the launch hides anyway.
	 *
	 * @return one row per case
	 */
	@DataProvider
	public Object[][] whetherCatDeniesHiddenFolder()
	{
		return new Object[][]{{false}, {true}};
	}

	/**
	 * Verifies that evidence whose path reaches a hidden folder, or a folder that the caller denies the session reading,
	 * through {@code ..} after a symbolic link stays denied, although removing {@code ..} with the name before it would
	 * give a path outside both.
	 *
	 * @throws IOException if a fixture cannot be created or read
	 */
	@Test
	public void grantsNoEvidencePastLinkIntoDenial() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			HarnessRunnerScope scope = new TestHarnessRunnerScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path temporary = jvm.temporaryDirectory();
			Path root = cleanup.add(Files.createTempDirectory(temporary, "cat-results-")).toRealPath();
			NestedSessionManager manager = new NestedSessionManager(scope.fileLocks(), root, Clock.systemUTC(),
				Yielding.fileReplacer());
			Path claudeFolder = cleanup.add(Files.createTempDirectory(temporary, "cat-claude-")).toRealPath();
			Path backup = Files.writeString(Files.createDirectory(claudeFolder.resolve("backups")).resolve("claude.json"),
				"{}");
			Path held = cleanup.add(Files.createTempDirectory(temporary, "cat-held-out-")).toRealPath();
			Path report = Files.writeString(held.resolve("report.md"), "report");
			Path base = cleanup.add(Files.createTempDirectory(temporary, "cat-caller-")).toRealPath();
			Path denied = Files.createDirectory(base.resolve("private"));
			Path secret = Files.writeString(denied.resolve("secret.md"), "secret");
			Path toClaude = Files.createSymbolicLink(held.resolve("to-claude"),
				Files.createDirectory(claudeFolder.resolve("below")));
			Path toBase = Files.createSymbolicLink(held.resolve("to-base"), Files.createDirectory(base.resolve("below")));

			Launch launch = launch(scope, manager, claudeFolder, held, List.of(denied), CatDenials.NONE,
				List.of(toClaude.resolve("../backups/claude.json"), toBase.resolve("../private/secret.md"), report));

			requireDenied(launch, backup);
			requireDenied(launch, secret);
			requireReadable(launch, report);
		}
	}

	/**
	 * Verifies that evidence whose path reaches a file that the session may read through {@code ..} after a symbolic
	 * link is readable, although removing {@code ..} with the name before it would name a file that the caller denies
	 * the session or that the launch hides, which stays denied.
	 *
	 * @throws IOException if a fixture cannot be created or read
	 */
	@Test
	public void grantsEvidenceReachedPastLink() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			HarnessRunnerScope scope = new TestHarnessRunnerScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path temporary = jvm.temporaryDirectory();
			Path root = cleanup.add(Files.createTempDirectory(temporary, "cat-results-")).toRealPath();
			NestedSessionManager manager = new NestedSessionManager(scope.fileLocks(), root, Clock.systemUTC(),
				Yielding.fileReplacer());
			Path claudeFolder = cleanup.add(Files.createTempDirectory(temporary, "cat-claude-")).toRealPath();
			Path backup = Files.writeString(Files.createDirectory(claudeFolder.resolve("backups")).resolve("claude.json"),
				"{}");
			Path held = cleanup.add(Files.createTempDirectory(temporary, "cat-held-out-")).toRealPath();
			Path heldReport = Files.writeString(Files.createDirectory(held.resolve("artifacts")).resolve("report.json"),
				"{}");
			// The results folder is denied to the session, so only a grant of the evidence lets it read these files
			Path earlier = root.resolve("claude/earlier");
			Path below = Files.createDirectories(earlier.resolve("below"));
			Path report = Files.writeString(Files.createDirectory(earlier.resolve("artifacts")).resolve("report.json"),
				"{}");
			Path copy = Files.writeString(Files.createDirectory(earlier.resolve("backups")).resolve("claude.json"), "{}");
			Path pastToReport = Files.createSymbolicLink(held.resolve("to-earlier"), below).
				resolve("../artifacts/report.json");
			Path pastToCopy = Files.createSymbolicLink(claudeFolder.resolve("to-earlier"), below).
				resolve("../backups/claude.json");

			Launch launch = launch(scope, manager, claudeFolder, held, List.of(heldReport.getParent()), CatDenials.NONE,
				List.of(pastToReport, pastToCopy));

			requireDenied(launch, heldReport);
			requireDenied(launch, backup);
			requireThat(launch.policy().readReallowances(), "readReallowances").doesNotContain(heldReport).
				doesNotContain(backup);
			// Windows removes ".." before it follows the link, so there the evidence names the files denied above
			if (pastToReport.toRealPath().equals(report))
				requireReadable(launch, report);
			if (pastToCopy.toRealPath().equals(copy))
				requireReadable(launch, copy);
		}
	}

	/**
	 * Writes the settings of a new nested session of a sandboxed launch.
	 *
	 * @param scope        the runner's scope
	 * @param manager      the nested-session manager of the launch's results folder
	 * @param claudeFolder the caller's Claude Code configuration folder
	 * @param folder       the folder to write the settings in
	 * @param deniedReads  the paths that the launch's options deny reading
	 * @param catDenials   the paths of {@code deniedReads} that only CAT denies
	 * @param evidence     the launch's read-only evidence
	 * @return what the settings and the session's policy deny
	 * @throws IOException if the settings cannot be written or read
	 */
	private static Launch launch(HarnessRunnerScope scope, NestedSessionManager manager, Path claudeFolder, Path folder,
		List<Path> deniedReads, CatDenials catDenials, List<Path> evidence) throws IOException
	{
		NestedSession nestedSession = manager.create("claude");
		manager.snapshotProject(nestedSession);
		Path directory = nestedSession.directory();
		Files.createDirectories(directory.resolve("project"));
		Path destination = folder.resolve("settings.json");
		// The runner passes what the launch itself hides, and the caller's denied reads separately
		List<Path> launchDeniedReads = ClaudeRunner.sessionDeniedReads(manager, nestedSession, List.of(),
			Map.of("CLAUDE_CONFIG_DIR", claudeFolder.toString()));
		ChildPolicy policy = ClaudeConnectionSettings.writeIsolatedSettings(scope, folder.resolve("missing.json"),
			destination, directory.resolve("claude"), directory.resolve("home"), List.of(), directory, deniedReads,
			catDenials, launchDeniedReads, NestedSessionManager.findSessionRoots(manager.root()), List.of(), evidence, "",
			null, directory.resolve("project"), directory, null, ExtraPermissions.NONE, "api.anthropic.com", "", true,
			List.of(), null, false, false);
		List<String> rules = strings(scope.json().readTree(Files.readString(destination)).path("permissions").
			path("deny"));
		return new Launch(rules, policy);
	}

	/**
	 * Requires that neither a session's file tools nor its commands read a file.
	 *
	 * @param launch the session's launch
	 * @param path   the file
	 * @throws IOException if a symbolic link in a path cannot be read
	 */
	private static void requireDenied(Launch launch, Path path) throws IOException
	{
		requireThat(ReadRules.denies(launch.rules(), path), "toolsDenied").withContext(path, "path").isTrue();
		requireThat(launch.policy().readDenials().stream().anyMatch(path::startsWith), "commandsDenied").
			withContext(path, "path").isTrue();
	}

	/**
	 * Requires that a session's file tools and commands read a path.
	 *
	 * @param launch the session's launch
	 * @param path   the file or folder
	 * @throws IOException if a symbolic link in a path cannot be read
	 */
	private static void requireReadable(Launch launch, Path path) throws IOException
	{
		requireThat(ReadRules.denies(launch.rules(), path), "toolsDenied").withContext(path, "path").isFalse();
		requireThat(launch.policy().readDenials().stream().anyMatch(path::startsWith), "commandsDenied").
			withContext(path, "path").isFalse();
	}

	/**
	 * What a session's launch denies it reading.
	 *
	 * @param rules  the deny rules of its settings, which confine its file tools
	 * @param policy the policy that confines its commands
	 */
	private record Launch(List<String> rules, ChildPolicy policy)
	{
	}

	/**
	 * Returns the strings of a JSON array.
	 *
	 * @param array the array
	 * @return the strings, in order
	 */
	private static List<String> strings(JsonNode array)
	{
		List<String> result = new ArrayList<>();
		for (JsonNode entry : array)
			result.add(entry.asString());
		return result;
	}

	/**
	 * A host project that holds an optimizer owner session, which holds the evidence of the session under test and of
	 * another session, and the nested session under test.
	 */
	private static final class Fixture
	{
		private final Path root;
		private final Path hostProject;
		private final Path owner;
		private final Path responses;
		private final List<Path> evidence = new ArrayList<>();
		private final List<Path> evidenceFiles = new ArrayList<>();
		private final List<Path> deniedAround = new ArrayList<>();
		private final List<Path> deniedRecords = new ArrayList<>();
		private final NestedSessionManager manager;
		private final NestedSession nestedSession;
		private final SessionRequestAccess requestAccess;
		private final ChildPolicy bound;

		/**
		 * Creates the host project and the nested session.
		 *
		 * @param scope           the scope
		 * @param cleanup         removes the fixture's directories
		 * @param temporary       the directory that holds the fixture's directories
		 * @param mayRequest      {@code true} if the nested session may request sessions, and its project has a link to
		 *                        a read-only copy
		 * @throws IOException if a fixture cannot be created
		 */
		Fixture(HarnessRunnerScope scope, TemporaryDirectories cleanup, Path temporary, boolean mayRequest)
			throws IOException
		{
			root = cleanup.add(Files.createTempDirectory(temporary, "cat-evidence-read-")).toRealPath();
			hostProject = Files.createDirectories(root.resolve("project"));
			owner = Files.createDirectories(hostProject.resolve(".cat/sessions/owner"));
			responses = owner.resolve("responses");
			Path response = Files.createDirectories(responses.resolve("evaluator-response"));
			for (String name : List.of("0", "1"))
			{
				Path directory = Files.createDirectories(response.resolve("inputs/read_only_evidence").resolve(name));
				evidence.add(directory);
				evidenceFiles.add(Files.writeString(directory.resolve("transcript.jsonl"), "{}"));
			}
			deniedAround.add(Files.createDirectories(response.resolve("inputs/project")));
			deniedAround.add(Files.writeString(response.resolve("inputs/request.json"), "{}"));
			deniedAround.add(Files.writeString(response.resolve("runner.stdout"), ""));
			Path sibling = Files.createDirectories(responses.resolve("sibling-response"));
			deniedAround.add(Files.writeString(Files.createDirectories(sibling.resolve("inputs/read_only_evidence/0")).
				resolve("transcript.jsonl"), "{}"));
			deniedAround.add(Files.writeString(Files.createDirectories(owner.resolve("requests")).resolve("request.json"),
				"{}"));
			deniedAround.add(Files.writeString(Files.createDirectories(owner.resolve("optimizer/held_out")).
				resolve("expected.json"), "{}"));
			deniedAround.add(Files.writeString(hostProject.resolve("README.md"), "Read me"));
			deniedAround.add(Files.writeString(Files.createDirectories(hostProject.resolve("client")).resolve("pom.xml"),
				"<project/>"));
			deniedAround.add(Files.writeString(Files.createDirectories(hostProject.resolve(".cat/sessions/other")).
				resolve("session.json"), "{}"));

			manager = new NestedSessionManager(scope.fileLocks(), owner.resolve("slots/h4"), Clock.systemUTC(),
				Yielding.fileReplacer());
			nestedSession = manager.create("claude");
			manager.snapshotProject(nestedSession);
			Path directory = nestedSession.directory();
			Files.createDirectories(directory.resolve("home/.claude"));
			Files.createDirectories(directory.resolve("claude"));
			Files.createDirectories(directory.resolve("project"));
			deniedRecords.addAll(List.of(directory.resolve("artifacts"), directory.resolve("control"),
				directory.resolve("initial-project")));
			if (mayRequest)
			{
				requestAccess = SessionRequestAccess.allowing(nestedSession, root.resolve("artifact"), 1,
					Platform.LINUX_X64, SessionRequestAccess.Shell.POSIX).orElseThrow();
				Files.writeString(requestAccess.responses().resolve("limits.json"), "{}");
			}
			else
			{
				requestAccess = null;
			}
			// The sandbox of the session that asks for this one hides the host project, so the policy that the request
			// server bounds this session by carries that denial
			bound = new ChildPolicy(List.of(owner.resolve("slots/h4")), List.of(), List.of(hostProject),
				List.of(), Set.of("api.anthropic.com"), false);
		}

		/**
		 * Writes the settings of the session under test and returns the rules that deny its file tools a read.
		 *
		 * @param scope     the scope
		 * @param sandboxed {@code true} if the session runs in a sandbox
		 * @param tools     the tools that the session's model is offered, or none for every tool
		 * @return the rules of {@code permissions.deny} that name a path
		 * @throws IOException if settings I/O fails
		 */
		List<String> denials(HarnessRunnerScope scope, boolean sandboxed, List<String> tools) throws IOException
		{
			Path destination = root.resolve("settings.json");
			// The optimizer denies the host project as a read that CAT adds to the caller's, and the request server denies
			// the responses directory, which it chose itself, so that the evidence under it stays readable
			List<Path> deniedReads = List.of(hostProject, responses);
			// The runner passes what the launch itself hides, and the caller's denied reads separately
			List<Path> launchDeniedReads = ClaudeRunner.sessionDeniedReads(manager, nestedSession, List.of(), Map.of());
			ClaudeConnectionSettings.writeIsolatedSettings(scope, root.resolve("missing.json"), destination,
				nestedSession.directory().resolve("claude"), nestedSession.directory().resolve("home"), List.of(),
				nestedSession.directory(), deniedReads, new CatDenials(deniedReads, List.of(responses)),
				launchDeniedReads, NestedSessionManager.findSessionRoots(manager.root()), List.of(), evidence, "",
				requestAccess, nestedSession.directory().resolve("project"), nestedSession.directory(), bound,
				ExtraPermissions.NONE, "api.anthropic.com", "", sandboxed, tools, null, false, false);
			return strings(scope.json().readTree(Files.readString(destination)).path("permissions").path("deny"));
		}

		/**
		 * Requires that no rule denies reading the read-only evidence, a directory or a file in it.
		 *
		 * @param denials the rules that deny a read
		 */
		void requireEvidenceReadable(List<String> denials)
		{
			for (Path path : evidence)
				requireThat(ReadRules.denies(denials, path), "denied").withContext(path, "path").isFalse();
			for (Path path : evidenceFiles)
				requireThat(ReadRules.denies(denials, path), "denied").withContext(path, "path").isFalse();
		}

		/**
		 * Requires that no rule denies reading what the nested session's own settings let it read beyond its project and
		 * home: its responses directory.
		 *
		 * @param denials the rules that deny a read
		 */
		void requireNestedSessionReadable(List<String> denials)
		{
			Path responses = requestAccess.responses();
			for (Path path : List.of(responses, responses.resolve("limits.json")))
			{
				requireThat(ReadRules.denies(denials, path), "denied").withContext(path, "path").isFalse();
			}
		}

		/**
		 * Requires that rules deny reading the rest of the host project that the evidence lies in: the files around the
		 * evidence, the other responses beside it, the owner session's other records and the runner's records of the
		 * nested session.
		 *
		 * @param denials the rules that deny a read
		 */
		void requireRestOfHostProjectDenied(List<String> denials)
		{
			List<Path> denied = new ArrayList<>(deniedAround);
			denied.addAll(deniedRecords);
			for (Path path : denied)
				requireThat(ReadRules.denies(denials, path), "denied").withContext(path, "path").isTrue();
		}
	}
}
