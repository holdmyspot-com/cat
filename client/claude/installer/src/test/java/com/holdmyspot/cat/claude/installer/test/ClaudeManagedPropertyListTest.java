package com.holdmyspot.cat.claude.installer.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.claude.installer.ClaudeWriteGrants;
import com.holdmyspot.cat.claude.installer.ClaudeWriteGrants.Launch;
import com.holdmyspot.cat.claude.installer.ClaudeWriteGrants.Session;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.facts.HarnessRelease;
import com.holdmyspot.cat.common.SandboxWrites;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.WriteGrant;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import org.testng.annotations.Test;

/**
 * Verifies that {@link ClaudeWriteGrants} reads the managed settings that Claude Code keeps in a macOS property list
 * as Claude Code 2.1.337 reads them: the per-user list before the device-level one, the first list that can be read
 * deciding, and the list ranking above the managed settings file.
 */
public final class ClaudeManagedPropertyListTest
{
	/**
	 * A property list in the XML form that macOS writes, with an integer, a real, a string that is not ASCII and the
	 * grants of two folders below the home folder.
	 */
	private static final String RECORDED_XML = """
		<?xml version="1.0" encoding="UTF-8"?>
		<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
		<plist version="1.0">
		<dict>
			<key>cleanupPeriodDays</key>
			<integer>30</integer>
			<key>env</key>
			<dict>
				<key>CAT_NOTE</key>
				<string>Ünïcode ✓</string>
			</dict>
			<key>sandbox</key>
			<dict>
				<key>enabled</key>
				<true/>
				<key>filesystem</key>
				<dict>
					<key>allowWrite</key>
					<array>
						<string>~/managed-tools</string>
						<string>~/Ünïcode-tools</string>
					</array>
				</dict>
			</dict>
			<key>x-real</key>
			<real>2.5</real>
		</dict>
		</plist>
		""";
	/**
	 * The same property list in the binary form, as Python's {@code plistlib} writes it.
	 */
	private static final String RECORDED_BINARY = "YnBsaXN0MDDUAQIDBAUGCRJfEBFjbGVhbnVwUGVyaW9kRGF5c1NlbnZXc2FuZGJveF" +
		"Z4LXJlYWwQHtEHCFhDQVRfTk9URWkA3ABuAO8AYwBvAGQAZQAgJxPSCgsMDVdlbmFibGVkWmZpbGVzeXN0ZW0J0Q4PWmFsbG93V3JpdGWi" +
		"EBFfEA9+L21hbmFnZWQtdG9vbHNvEA8AfgAvANwAbgDvAGMAbwBkAGUALQB0AG8AbwBsAHMjQAQAAAAAAAAIESUpMTg6PUZZXmZxcnWA" +
		"g5W2AAAAAAAAAQEAAAAAAAAAEwAAAAAAAAAAAAAAAAAAAL8=";

	/**
	 * Creates the test.
	 */
	public ClaudeManagedPropertyListTest()
	{
	}

	/**
	 * A property list in the XML form that macOS writes gives certain grants that name the list.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void readsXmlPropertyList() throws IOException
	{
		// Requirement: R-I55
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			Path list = fixture.write(fixture.deviceList, RECORDED_XML);

			SandboxWrites writes = ClaudeWriteGrants.read(fixture.session(List.of(fixture.userList, fixture.deviceList)));

			WriteGrant managed = fixture.grantAt(writes, fixture.userHome.resolve("managed-tools"));
			requireThat(managed.possible(), "possible").isFalse();
			requireThat(managed.setting(), "setting").contains("sandbox.filesystem.allowWrite").contains(list.toString());
			requireThat(fixture.grantAt(writes, fixture.userHome.resolve("Ünïcode-tools")).possible(),
				"nonAscii").isFalse();
			requireThat(writes.problems(), "problems").isEmpty();
		}
	}

	/**
	 * A property list in the binary form gives the same grants as the XML form.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void readsBinaryPropertyList() throws IOException
	{
		// Requirement: R-I55
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			Files.createDirectories(fixture.deviceList.getParent());
			Path list = Files.write(fixture.deviceList, Base64.getDecoder().decode(RECORDED_BINARY));

			SandboxWrites writes = ClaudeWriteGrants.read(fixture.session(List.of(fixture.userList, fixture.deviceList)));

			WriteGrant managed = fixture.grantAt(writes, fixture.userHome.resolve("managed-tools"));
			requireThat(managed.possible(), "possible").isFalse();
			requireThat(managed.setting(), "setting").contains(list.toString());
			requireThat(fixture.grantAt(writes, fixture.userHome.resolve("Ünïcode-tools")).possible(),
				"nonAscii").isFalse();
			requireThat(writes.problems(), "problems").isEmpty();
		}
	}

	/**
	 * The property list ranks above the managed settings file, so the grants of the file do not apply.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void propertyListOutranksManagedSettingsFile() throws IOException
	{
		// Requirement: R-I55
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			fixture.write(fixture.deviceList, Fixture.plist(true, "~/from-list", ""));
			fixture.write(fixture.managed.resolve("managed-settings.json"), "{\"sandbox\":{\"enabled\":true," +
				"\"filesystem\":{\"allowWrite\":[\"~/from-file\"]}}}");

			SandboxWrites writes = ClaudeWriteGrants.read(fixture.session(List.of(fixture.userList, fixture.deviceList)));

			requireThat(fixture.grantAt(writes, fixture.userHome.resolve("from-list")).possible(), "list").isFalse();
			requireThat(fixture.grants(writes, fixture.userHome.resolve("from-file")), "file").isEmpty();
			requireThat(writes.problems(), "problems").isEmpty();
		}
	}

	/**
	 * A property list whose settings may be only the restrictive values that Claude Code puts in place of values it
	 * cannot read does not displace the managed settings file, so the file's grants are possible.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void substitutedListLeavesFileGrants() throws IOException
	{
		// Requirement: R-I112
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			fixture.write(fixture.deviceList, Fixture.XML_HEADER + "<plist version=\"1.0\"><dict><key>sandbox</key>" +
				"<string>on</string></dict></plist>");
			fixture.write(fixture.managed.resolve("managed-settings.json"), "{\"sandbox\":{\"enabled\":true," +
				"\"filesystem\":{\"allowWrite\":[\"~/from-file\"]}}}");

			SandboxWrites writes = ClaudeWriteGrants.read(fixture.session(List.of(fixture.userList, fixture.deviceList)));

			requireThat(fixture.grants(writes, fixture.userHome.resolve("from-file")), "file").isNotEmpty();
			requireThat(fixture.grantAt(writes, fixture.userHome.resolve("from-file")).possible(), "possible").isTrue();
			requireThat(writes.problems(), "problems").isEmpty();
		}
	}

	/**
	 * A property list that holds only a substituted value displaces the managed settings file before 2.1.337, and binds
	 * beside it from 2.1.337 on.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void substitutedListFollowsRelease() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			fixture.write(fixture.deviceList, Fixture.XML_HEADER + "<plist version=\"1.0\"><dict><key>sandbox</key>" +
				"<dict><key>enabled</key><string>on</string></dict></dict></plist>");
			fixture.write(fixture.managed.resolve("managed-settings.json"), "{\"sandbox\":{\"filesystem\":" +
				"{\"allowWrite\":[\"~/from-file\"]}}}");
			List<Path> lists = List.of(fixture.userList, fixture.deviceList);
			Path fromFile = fixture.userHome.resolve("from-file");

			SandboxWrites old = ClaudeWriteGrants.read(fixture.released("2.1.318", lists));
			SandboxWrites current = ClaudeWriteGrants.read(fixture.released("2.1.337", lists));

			requireThat(fixture.grants(old, fixture.project), "oldProject").isNotEmpty();
			requireThat(fixture.grants(old, fromFile), "oldFile").isEmpty();
			requireThat(fixture.grants(current, fromFile), "newFile").isNotEmpty();
		}
	}

	/**
	 * A property list with {@code managedSourcesBehavior} {@code merge} applies together with the managed settings
	 * file.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void mergeBehaviorAppliesBothSources() throws IOException
	{
		// Requirement: R-I55
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			fixture.write(fixture.deviceList, Fixture.plist(true, "~/from-list",
				"<key>managedSourcesBehavior</key><string>merge</string>"));
			fixture.write(fixture.managed.resolve("managed-settings.json"), "{\"sandbox\":{\"filesystem\":" +
				"{\"allowWrite\":[\"~/from-file\"]}}}");

			SandboxWrites writes = ClaudeWriteGrants.read(fixture.session(List.of(fixture.userList, fixture.deviceList)));

			requireThat(fixture.grantAt(writes, fixture.userHome.resolve("from-list")).possible(), "list").isFalse();
			requireThat(fixture.grantAt(writes, fixture.userHome.resolve("from-file")).possible(), "file").isFalse();
		}
	}

	/**
	 * A {@code managedSourcesBehavior} that CAT does not know leaves the grants of both sources possible, because CAT
	 * does not know which of them applies.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void unknownBehaviorLeavesGrantsPossible() throws IOException
	{
		// Requirement: R-I55
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			fixture.write(fixture.deviceList, Fixture.plist(true, "~/from-list",
				"<key>managedSourcesBehavior</key><string>sometimes</string>"));
			fixture.write(fixture.managed.resolve("managed-settings.json"), "{\"sandbox\":{\"filesystem\":" +
				"{\"allowWrite\":[\"~/from-file\"]}}}");

			SandboxWrites writes = ClaudeWriteGrants.read(fixture.session(List.of(fixture.userList, fixture.deviceList)));

			requireThat(fixture.grantAt(writes, fixture.userHome.resolve("from-list")).possible(), "list").isTrue();
			requireThat(fixture.grantAt(writes, fixture.userHome.resolve("from-file")).possible(), "file").isTrue();
		}
	}

	/**
	 * The settings that the organization manages from its server rank above the property list, and CAT does not read
	 * which of them Claude Code takes, so their grants are possible.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void remoteSettingsLeaveListGrantsPossible() throws IOException
	{
		// Requirement: R-I55
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			fixture.write(fixture.deviceList, Fixture.plist(true, "~/from-list", ""));
			fixture.write(fixture.config.resolve("remote-settings.json"), "{\"sandbox\":{\"filesystem\":" +
				"{\"allowWrite\":[\"~/from-remote\"]}}}");

			SandboxWrites writes = ClaudeWriteGrants.read(fixture.session(List.of(fixture.userList, fixture.deviceList)));

			requireThat(fixture.grantAt(writes, fixture.userHome.resolve("from-list")).possible(), "list").isTrue();
			requireThat(fixture.grantAt(writes, fixture.userHome.resolve("from-remote")).possible(), "remote").isTrue();
		}
	}

	/**
	 * A rule restriction of a managed source that does not apply still binds, because Claude Code applies a managed
	 * source's {@code allowManagedPermissionRulesOnly} whichever source supplies the rest.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void rulesOnlyOfIgnoredSourceStillBinds() throws IOException
	{
		// Requirement: R-I55
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			fixture.write(fixture.deviceList, Fixture.plist(true, "~/from-list", ""));
			fixture.write(fixture.config.resolve("settings.json"), "{\"permissions\":{\"additionalDirectories\":" +
				"[\"~/from-user\"]}}");

			SandboxWrites before = ClaudeWriteGrants.read(fixture.session(List.of(fixture.userList, fixture.deviceList)));
			fixture.write(fixture.managed.resolve("managed-settings.json"),
				"{\"allowManagedPermissionRulesOnly\":true}");
			SandboxWrites after = ClaudeWriteGrants.read(fixture.session(List.of(fixture.userList, fixture.deviceList)));

			requireThat(fixture.grantAt(before, fixture.userHome.resolve("from-user")).possible(), "before").isFalse();
			requireThat(fixture.grantAt(after, fixture.userHome.resolve("from-user")).possible(), "after").isTrue();
			requireThat(fixture.grantAt(after, fixture.userHome.resolve("from-list")).possible(), "list").isFalse();
		}
	}

	/**
	 * The per-user list is read before the device-level list, and when it can be read the device-level list is not
	 * read at all.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void perUserListShadowsDeviceList() throws IOException
	{
		// Requirement: R-I55
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			fixture.write(fixture.userList, Fixture.plist(true, "~/per-user", ""));
			fixture.write(fixture.deviceList, Fixture.plist(true, "~/device", ""));

			SandboxWrites writes = ClaudeWriteGrants.read(fixture.session(List.of(fixture.userList, fixture.deviceList)));

			requireThat(fixture.grantAt(writes, fixture.userHome.resolve("per-user")).possible(), "perUser").isFalse();
			requireThat(fixture.grants(writes, fixture.userHome.resolve("device")), "device").isEmpty();
		}
	}

	/**
	 * A per-user list that holds a value that cannot become JSON is a problem that names it, and the device-level list
	 * still applies, as Claude Code goes on to the next list when one cannot be converted.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void unconvertibleListFallsThroughToNextList() throws IOException
	{
		// Requirement: R-I55
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			Path user = fixture.write(fixture.userList, Fixture.plist(true, "~/per-user",
				"<key>when</key><date>2026-11-29T12:00:00Z</date>"));
			fixture.write(fixture.deviceList, Fixture.plist(true, "~/device", ""));

			SandboxWrites writes = ClaudeWriteGrants.read(fixture.session(List.of(fixture.userList, fixture.deviceList)));

			requireThat(fixture.grantAt(writes, fixture.userHome.resolve("device")).possible(), "device").isFalse();
			requireThat(fixture.grants(writes, fixture.userHome.resolve("per-user")), "perUser").isEmpty();
			requireThat(String.join("\n", writes.problems()), "problems").contains(user.toString());
		}
	}

	/**
	 * A list that is not a valid property list is a problem that names it, and it ends the search, so the device-level
	 * list is not read.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void malformedListIsAProblemAndEndsSearch() throws IOException
	{
		// Requirement: R-I55
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			Path user = fixture.write(fixture.userList, "<plist version=\"1.0\"><dict><key>sandbox</key>");
			fixture.write(fixture.deviceList, Fixture.plist(true, "~/device", ""));

			SandboxWrites writes = ClaudeWriteGrants.read(fixture.session(List.of(fixture.userList, fixture.deviceList)));

			requireThat(fixture.grants(writes, fixture.userHome.resolve("device")), "device").isEmpty();
			requireThat(String.join("\n", writes.problems()), "problems").contains(user.toString());
		}
	}

	/**
	 * A list whose top-level value is not a dictionary is a problem that names it.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void listThatIsNotADictionaryIsAProblem() throws IOException
	{
		// Requirement: R-I55
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			Path device = fixture.write(fixture.deviceList, Fixture.XML_HEADER + "<plist version=\"1.0\"><array/></plist>");

			SandboxWrites writes = ClaudeWriteGrants.read(fixture.session(List.of(fixture.userList, fixture.deviceList)));

			requireThat(writes.grants(), "grants").isEmpty();
			requireThat(String.join("\n", writes.problems()), "problems").contains(device.toString());
		}
	}

	/**
	 * A list that holds only {@code managedSourcesBehavior} gives no settings, so the managed settings file applies.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void emptyListLeavesManagedSettingsFile() throws IOException
	{
		// Requirement: R-I55
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			fixture.write(fixture.deviceList, Fixture.XML_HEADER + "<plist version=\"1.0\"><dict>" +
				"<key>managedSourcesBehavior</key><string>first-wins</string></dict></plist>");
			fixture.write(fixture.managed.resolve("managed-settings.json"), "{\"sandbox\":{\"enabled\":true," +
				"\"filesystem\":{\"allowWrite\":[\"~/from-file\"]}}}");

			SandboxWrites writes = ClaudeWriteGrants.read(fixture.session(List.of(fixture.userList, fixture.deviceList)));

			requireThat(fixture.grantAt(writes, fixture.userHome.resolve("from-file")).possible(), "file").isFalse();
			requireThat(writes.problems(), "problems").isEmpty();
		}
	}

	/**
	 * A binary list that is cut short or points outside itself is a problem that names it, and CAT does not fail.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void corruptBinaryListIsAProblem() throws IOException
	{
		// Requirement: R-I55
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			byte[] whole = Base64.getDecoder().decode(RECORDED_BINARY);
			byte[] cut = Arrays.copyOf(whole, whole.length - 20);
			byte[] outside = whole.clone();
			// The index of the top object, in the trailer, is past the end of the table of objects
			outside[outside.length - 9] = 0x7F;
			Path user = fixture.userList;
			Path device = fixture.deviceList;
			Files.createDirectories(user.getParent());
			Files.write(user, cut);

			SandboxWrites truncated = ClaudeWriteGrants.read(fixture.session(List.of(user, device)));
			Files.write(user, outside);
			SandboxWrites pointing = ClaudeWriteGrants.read(fixture.session(List.of(user, device)));

			requireThat(truncated.grants(), "truncatedGrants").isEmpty();
			requireThat(String.join("\n", truncated.problems()), "truncated").contains(user.toString());
			requireThat(pointing.grants(), "pointingGrants").isEmpty();
			requireThat(String.join("\n", pointing.problems()), "pointing").contains(user.toString());
		}
	}

	/**
	 * A list that names an external entity does not make CAT read that file or fetch the document type: the list is a
	 * problem that names it.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void externalEntityIsNotRead() throws IOException
	{
		// Requirement: R-I55
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			Path secret = fixture.write(fixture.root.resolve("secret.txt"), "~/leaked");
			Path list = fixture.write(fixture.deviceList, "<?xml version=\"1.0\"?><!DOCTYPE plist [<!ENTITY leak " +
				"SYSTEM \"" + secret.toUri() + "\">]><plist version=\"1.0\"><dict><key>sandbox</key><dict>" +
				"<key>enabled</key><true/><key>filesystem</key><dict><key>allowWrite</key><array><string>&leak;" +
				"</string></array></dict></dict></dict></plist>");

			SandboxWrites writes = ClaudeWriteGrants.read(fixture.session(List.of(fixture.userList, list)));

			requireThat(fixture.grants(writes, fixture.userHome.resolve("leaked")), "leaked").isEmpty();
			requireThat(String.join("\n", writes.problems()), "problems").contains(list.toString());
		}
	}

	/**
	 * A list that does not exist is not a problem, and a session with no list reads only the settings files.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void missingListsAreNotProblems() throws IOException
	{
		// Requirement: R-I55
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			fixture.write(fixture.config.resolve("settings.json"), "{\"sandbox\":{\"enabled\":true,\"filesystem\":" +
				"{\"allowWrite\":[\"~/from-user\"]}}}");

			SandboxWrites writes = ClaudeWriteGrants.read(fixture.session(List.of(fixture.userList, fixture.deviceList)));

			requireThat(fixture.grantAt(writes, fixture.userHome.resolve("from-user")).possible(), "user").isFalse();
			requireThat(writes.problems(), "problems").isEmpty();
		}
	}

	/**
	 * Claude Code reads the per-user list, named after the user, and then the device-level list, on macOS only, and
	 * reads the device-level list alone when it has no user name.
	 */
	@Test
	public void listsAreTheOnesClaudeCodeReadsOnMacos()
	{
		// Requirement: R-I55
		List<Path> macos = ClaudeWriteGrants.managedPropertyLists(Platform.MACOS_ARM64, "alice");
		requireThat(macos, "macos").isEqualTo(List.of(
			Path.of("/Library/Managed Preferences/alice/com.anthropic.claudecode.plist"),
			Path.of("/Library/Managed Preferences/com.anthropic.claudecode.plist")));
		requireThat(ClaudeWriteGrants.managedPropertyLists(Platform.MACOS_X64, ""), "noUser").isEqualTo(List.of(
			Path.of("/Library/Managed Preferences/com.anthropic.claudecode.plist")));
		requireThat(ClaudeWriteGrants.managedPropertyLists(Platform.LINUX_X64, "alice"), "linux").isEmpty();
		requireThat(ClaudeWriteGrants.managedPropertyLists(Platform.WINDOWS_X64, "alice"), "windows").isEmpty();
	}

	/**
	 * Claude Code reads the device-level list alone when the user's name cannot name a folder of its own: when it is
	 * {@code .} or {@code ..}, or holds a slash or a control character.
	 */
	@Test
	public void oddUserNameReadsDeviceListOnly()
	{
		// Requirement: R-I112
		List<Path> deviceOnly = List.of(Path.of("/Library/Managed Preferences/com.anthropic.claudecode.plist"));
		for (String userName : List.of(".", "..", "a/b", "a\tb", "a\u007Fb"))
		{
			requireThat(ClaudeWriteGrants.managedPropertyLists(Platform.MACOS_ARM64, userName), "lists").
				withContext(userName, "userName").isEqualTo(deviceOnly);
		}
	}

	/**
	 * A managed property list stays in effect when it holds a value of the wrong type, and Claude Code reads the value
	 * as a managed setting: a {@code sandbox.enabled} that is not a Boolean is true, so the sandbox is in effect, and a
	 * {@code denyWrite} that is not a list withholds the {@code allowWrite} of its block.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void normalizesManagedPropertyList() throws IOException
	{
		// Requirement: R-I55
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			fixture.write(fixture.deviceList, Fixture.XML_HEADER + "<plist version=\"1.0\"><dict><key>sandbox</key>" +
				"<dict><key>enabled</key><string>yes</string><key>filesystem</key><dict><key>allowWrite</key><array>" +
				"<string>~/enabled-by-text</string></array></dict></dict></dict></plist>");

			SandboxWrites enabled = ClaudeWriteGrants.read(fixture.session(List.of(fixture.userList,
				fixture.deviceList)));

			requireThat(fixture.grantAt(enabled, fixture.userHome.resolve("enabled-by-text")).possible(), "enabled").
				isFalse();
			requireThat(enabled.problems(), "enabledProblems").isEmpty();

			fixture.write(fixture.deviceList, Fixture.XML_HEADER + "<plist version=\"1.0\"><dict><key>sandbox</key>" +
				"<dict><key>enabled</key><true/><key>filesystem</key><dict><key>allowWrite</key><array>" +
				"<string>~/withheld</string></array><key>denyWrite</key><string>~/denied</string></dict></dict>" +
				"</dict></plist>");

			SandboxWrites withheld = ClaudeWriteGrants.read(fixture.session(List.of(fixture.userList,
				fixture.deviceList)));

			requireThat(fixture.grants(withheld, fixture.userHome.resolve("withheld")), "withheld").isEmpty();
			requireThat(withheld.problems(), "withheldProblems").isEmpty();
		}
	}

	/**
	 * The folders and the session of one test.
	 */
	private static final class Fixture
	{
		private static final String XML_HEADER = """
			<?xml version="1.0" encoding="UTF-8"?>
			<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
			""";
		private static final Launch NO_OPTIONS = new Launch(List.of(), Optional.empty(), Optional.empty(), List.of(),
			false);
		private final Path root;
		private final Path userHome;
		private final Path config;
		private final Path project;
		private final Path managed;
		private final Path userList;
		private final Path deviceList;

		/**
		 * Creates the folders.
		 *
		 * @param cleanup removes the temporary folder
		 * @throws IOException if the folders cannot be created
		 */
		private Fixture(TemporaryDirectories cleanup) throws IOException
		{
			this.root = cleanup.add(Files.createTempDirectory("claude-property-list-")).toRealPath();
			this.userHome = Files.createDirectories(root.resolve("home/user"));
			this.config = Files.createDirectories(userHome.resolve(".claude"));
			this.project = Files.createDirectories(root.resolve("project"));
			this.managed = Files.createDirectories(root.resolve("managed"));
			Path preferences = root.resolve("Managed Preferences");
			this.userList = preferences.resolve("user/com.anthropic.claudecode.plist");
			this.deviceList = preferences.resolve("com.anthropic.claudecode.plist");
		}

		/**
		 * Writes a file, creating its folder.
		 *
		 * @param file    the file
		 * @param content the content
		 * @return the file
		 * @throws IOException if the file cannot be written
		 */
		private Path write(Path file, String content) throws IOException
		{
			Files.createDirectories(file.getParent());
			Files.writeString(file, content);
			return file;
		}

		/**
		 * Returns a session on macOS whose project folder and command line are known.
		 *
		 * @param propertyLists the property lists that may hold managed settings
		 * @return the session
		 */
		private Session session(List<Path> propertyLists)
		{
			return new Session(userHome, config, List.of(project), true, Optional.empty(), Optional.empty(),
				List.of(managed), propertyLists, Optional.of(NO_OPTIONS), Optional.empty(),
				Platform.MACOS_ARM64);
		}

		/**
		 * Returns a session of one release of Claude Code on macOS, whose project folder and command line are known.
		 *
		 * @param release       the release of Claude Code
		 * @param propertyLists the property lists that may hold managed settings
		 * @return the session
		 */
		private Session released(String release, List<Path> propertyLists)
		{
			return new Session(userHome, config, List.of(project), true, Optional.empty(), Optional.empty(),
				List.of(managed), propertyLists, Optional.of(NO_OPTIONS), Optional.of(HarnessRelease.of(release)),
				Platform.MACOS_ARM64);
		}

		/**
		 * Returns a property list in the XML form.
		 *
		 * @param enabled   the value of {@code sandbox.enabled}
		 * @param allowWrite the one {@code sandbox.filesystem.allowWrite} entry
		 * @param extra     further keys of the top-level dictionary
		 * @return the XML
		 */
		private static String plist(boolean enabled, String allowWrite, String extra)
		{
			return XML_HEADER + "<plist version=\"1.0\"><dict><key>sandbox</key><dict><key>enabled</key><" + enabled +
				"/><key>filesystem</key><dict><key>allowWrite</key><array><string>" + allowWrite +
				"</string></array></dict></dict>" + extra + "</dict></plist>";
		}

		/**
		 * Returns the grants of a folder.
		 *
		 * @param writes the reading
		 * @param folder the folder
		 * @return the grants of the folder
		 */
		private List<WriteGrant> grants(SandboxWrites writes, Path folder)
		{
			return writes.grants().stream().filter(grant -> grant.path().equals(folder)).toList();
		}

		/**
		 * Returns the grant of a folder, preferring a certain grant over a possible one.
		 *
		 * @param writes the reading
		 * @param folder the folder
		 * @return the grant
		 */
		private WriteGrant grantAt(SandboxWrites writes, Path folder)
		{
			List<WriteGrant> grants = grants(writes, folder);
			requireThat(grants, "grants").withContext(folder, "folder").withContext(writes, "writes").isNotEmpty();
			for (WriteGrant grant : grants)
			{
				if (!grant.possible())
					return grant;
			}
			return grants.getFirst();
		}
	}
}
