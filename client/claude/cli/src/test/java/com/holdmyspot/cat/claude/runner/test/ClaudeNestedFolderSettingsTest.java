package com.holdmyspot.cat.claude.runner.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static org.testng.Assert.expectThrows;

import com.holdmyspot.cat.claude.runner.ClaudeConnectionSettings;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.runner.HarnessRunnerScope;
import com.holdmyspot.cat.common.runner.fakes.test.TestHarnessRunnerScope;
import com.holdmyspot.cat.common.runner.policy.ChildNeeds;
import com.holdmyspot.cat.common.runner.policy.ChildPolicy;
import com.holdmyspot.cat.common.runner.policy.ExtraPermissions;
import com.holdmyspot.cat.common.runner.policy.HostAccess;
import com.holdmyspot.cat.common.runner.policy.ParentPolicy;
import com.holdmyspot.cat.common.runner.policy.SessionRefusedException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import tools.jackson.databind.JsonNode;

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
			Files.writeString(userHome.resolve("settings.json"), """
				{"permissions": {"deny": ["Edit(/%s/**)", "%s"]}}""".formatted(ClaudeConnectionSettings.rulePath(nested),
				otherRule()));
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
		 * Returns files in the session's own folder.
		 *
		 * @return the files
		 */
		private List<Path> ownFiles()
		{
			return List.of(ownFolder.resolve("project/notes.md"), ownFolder.resolve("claude/output.txt"),
				ownFolder.resolve("home/notes.md"), ownFolder.resolve("requests/request.json"));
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
			Path destination = ownFolder.resolve("home/.claude/settings.json");
			try (HarnessRunnerScope scope = new TestHarnessRunnerScope())
			{
				ClaudeConnectionSettings.writeIsolatedSettings(scope, userHome.resolve("settings.json"), destination,
					ownFolder.resolve("claude"), ownFolder.resolve("home"), List.of(), ownFolder, List.of(), List.of(), "",
					null, ownFolder.resolve("project"), ownFolder, parent, extra, "api.anthropic.com", "", true, List.of(),
					null);
				return scope.json().readTree(Files.readString(destination));
			}
		}

		@Override
		public void close() throws IOException
		{
			cleanup.close();
		}
	}
}
