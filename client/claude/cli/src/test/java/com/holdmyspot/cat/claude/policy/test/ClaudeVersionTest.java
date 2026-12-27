package com.holdmyspot.cat.claude.policy.test;

import com.holdmyspot.cat.common.facts.HarnessRelease;
import com.holdmyspot.cat.common.runner.policy.ChildNeeds;
import com.holdmyspot.cat.common.runner.policy.ChildPolicy;
import com.holdmyspot.cat.common.runner.policy.MissingPermissionsException;
import com.holdmyspot.cat.common.runner.policy.ParentPolicy;
import com.holdmyspot.cat.common.runner.policy.PolicyRefusal;
import com.holdmyspot.cat.common.runner.policy.WriteUncertainty;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;

import static com.holdmyspot.cat.claude.policy.test.ClaudeSessionFixture.json;
import static com.holdmyspot.cat.claude.policy.test.ClaudeSessionFixture.write;
import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

/**
 * Tests that CAT reads a Claude Code session with the facts of the version of Claude Code that runs it. CAT scanned
 * Claude Code 2.1.318 and 2.1.337: a session of one of them, or of an unknown version, is refused for what the facts
 * do not cover, and a session of another version is read and the difference is reported.
 */
public final class ClaudeVersionTest
{
	/**
	 * User settings that enable the sandbox and nothing else.
	 */
	private static final String ENABLED = """
		{"sandbox": {"enabled": true}}""";

	/**
	 * Creates the test.
	 */
	public ClaudeVersionTest()
	{
	}

	/**
	 * Verifies that a session of a version that CAT has not scanned, started with an option that no fact covers, is
	 * read, and that the notice names the version, the scanned range, the version whose facts were used and the
	 * option.
	 *
	 * @throws IOException   if the fixture cannot be created
	 * @throws PolicyRefusal if the policy is refused
	 */
	@Test
	public void unlistedOptionOfUnscannedVersionIsNoted() throws IOException, PolicyRefusal
	{
		try (ClaudeSessionFixture fixture = session("2.1.358", "--bg-spare", "-p"))
		{
			requireThat(fixture.policy().sandboxed(), "sandboxed").isTrue();
			requireThat(notice(fixture), "notice").
				contains("CAT has not scanned Claude Code 2.1.358, only Claude Code 2.1.318 to 2.1.337").
				contains("the facts of 2.1.337").contains("--bg-spare");
		}
	}

	/**
	 * Returns the scanned versions.
	 *
	 * @return each version
	 */
	@DataProvider
	public Object[][] scannedVersions()
	{
		return new Object[][]{{"2.1.318"}, {"2.1.337"}};
	}

	/**
	 * Verifies that a session of a scanned version, started with an option that its facts do not list, is refused,
	 * and that no notice about its version is given.
	 *
	 * @param version a scanned version
	 * @throws IOException if the fixture cannot be created
	 */
	@Test(dataProvider = "scannedVersions")
	public void unlistedOptionOfScannedVersionIsRefused(String version) throws IOException
	{
		try (ClaudeSessionFixture fixture = session(version, "--bg-spare"))
		{
			requireThat(fixture.refusal(), "refusal").contains("--bg-spare").
				contains("Claude Code " + version + " does not list");
			requireThat(fixture.reader().versionNotice(fixture.session()), "notice").isEqualTo(Optional.empty());
		}
	}

	/**
	 * Verifies that a session whose version CAT cannot tell is refused as one of a scanned version is, and that the
	 * refusal and the notice say that the version is unknown.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void unknownVersionKeepsRefusals() throws IOException
	{
		try (ClaudeSessionFixture fixture = session(null, "--bg-spare"))
		{
			requireThat(fixture.refusal(), "refusal").contains("--bg-spare").
				contains("CAT cannot tell which version of Claude Code runs this session");
			requireThat(notice(fixture), "notice").
				contains("CAT cannot tell which version of Claude Code runs this session").contains("the facts of 2.1.337");
		}
	}

	/**
	 * Returns versions that CAT has not scanned and do not have the {@code --reply-on-resume} option that 2.1.337
	 * lists.
	 *
	 * @return a version below the scanned versions and one between them
	 */
	@DataProvider
	public Object[][] versionsReadAsOldest()
	{
		return new Object[][]{{"2.1.300"}, {"2.1.325"}};
	}

	/**
	 * Verifies that a version below the scanned versions, or between them, is read with the facts of 2.1.318.
	 *
	 * @param version the version
	 * @throws IOException   if the fixture cannot be created
	 * @throws PolicyRefusal if the policy is refused
	 */
	@Test(dataProvider = "versionsReadAsOldest")
	public void olderVersionIsReadWithOldestFacts(String version) throws IOException, PolicyRefusal
	{
		try (ClaudeSessionFixture fixture = session(version, "--reply-on-resume"))
		{
			requireThat(fixture.policy().sandboxed(), "sandboxed").isTrue();
			requireThat(notice(fixture), "notice").contains("the facts of 2.1.318").contains("--reply-on-resume");
		}
	}

	/**
	 * Verifies that a version above the scanned versions is read with the facts of 2.1.337, and that the notice says
	 * that CAT detected no difference from them.
	 *
	 * @throws IOException   if the fixture cannot be created
	 * @throws PolicyRefusal if the policy is refused
	 */
	@Test
	public void newerVersionIsReadWithNewestFacts() throws IOException, PolicyRefusal
	{
		try (ClaudeSessionFixture fixture = session("2.1.358", "--reply-on-resume"))
		{
			requireThat(fixture.policy().sandboxed(), "sandboxed").isTrue();
			requireThat(notice(fixture), "notice").contains("the facts of 2.1.337").
				contains("CAT detected no difference").doesNotContain("--reply-on-resume");
		}
	}

	/**
	 * Verifies that a session of 2.1.318 is refused for an option that only 2.1.337 lists.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void oldestVersionRefusesLaterOption() throws IOException
	{
		try (ClaudeSessionFixture fixture = session("2.1.318", "--reply-on-resume"))
		{
			requireThat(fixture.refusal(), "refusal").contains("Claude Code 2.1.318 does not list");
		}
	}

	/**
	 * Verifies that the protections of the project folder's ancestors and of a linked work tree's shared git folder
	 * apply to a session of 2.1.337 and not to one of 2.1.318.
	 *
	 * @throws IOException   if the fixture cannot be created
	 * @throws PolicyRefusal if the policy is refused
	 */
	@Test
	public void protectionsFollowVersion() throws IOException, PolicyRefusal
	{
		try (ClaudeSessionFixture fixture = session("2.1.318"))
		{
			Path common = Files.createDirectories(fixture.root.resolve("repository/.git/hooks")).getParent();
			Path gitDirectory = write(common.resolve("worktrees/project/commondir"), "../..\n").getParent();
			write(gitDirectory.resolve("gitdir"), fixture.project.resolve(".git") + "\n");
			write(fixture.project.resolve(".git"), "gitdir: " + gitDirectory + "\n");

			ParentPolicy older = fixture.policy();

			fixture.version = HarnessRelease.of("2.1.337");

			ParentPolicy newer = fixture.policy();

			requireThat(older.writeDenials(), "older").contains(fixture.project.resolve(".claude")).
				doesNotContain(fixture.root.resolve(".claude")).doesNotContain(fixture.root.resolve(".mcp.json")).
				doesNotContain(fixture.project.resolve(".mcp.json")).doesNotContain(common.resolve("hooks"));
			requireThat(newer.writeDenials(), "newer").contains(fixture.root.resolve(".claude")).
				contains(fixture.root.resolve(".mcp.json")).contains(fixture.project.resolve(".mcp.json")).
				contains(common.resolve("hooks"));
		}
	}

	/**
	 * Verifies that the user's {@code sandbox.enabled} outranks the local settings' while {@code --settings} forbids
	 * unsandboxed commands in a session of 2.1.337, and not in one of 2.1.318.
	 *
	 * @throws IOException   if the fixture cannot be created
	 * @throws PolicyRefusal if the policy is refused
	 */
	@Test
	public void sandboxSwitchFollowsVersion() throws IOException, PolicyRefusal
	{
		try (ClaudeSessionFixture fixture = session("2.1.318", "--settings",
			"{\"sandbox\": {\"allowUnsandboxedCommands\": false}}"))
		{
			fixture.localSettings("""
				{"sandbox": {"enabled": false}}""");

			ParentPolicy older = fixture.policy();

			fixture.version = HarnessRelease.of("2.1.337");

			requireThat(older, "older").isEqualTo(ParentPolicy.UNSANDBOXED);
			requireThat(fixture.policy().sandboxed(), "newer").isTrue();
		}
	}

	/**
	 * Verifies that a setting of the wrong type refuses a session of a scanned version and is noted for a session of
	 * an unscanned one, which is read without the setting.
	 *
	 * @throws IOException   if the fixture cannot be created
	 * @throws PolicyRefusal if the policy is refused
	 */
	@Test
	public void unknownSettingFormFollowsVersion() throws IOException, PolicyRefusal
	{
		try (ClaudeSessionFixture fixture = session("2.1.337"))
		{
			Path allowed = fixture.root.resolve("allowed");
			fixture.projectSettings("""
				{"sandbox": {"filesystem": {"allowWrite": ["%s"]}, "network": {"allowLocalBinding": "ask"}}}""".
				formatted(json(allowed)));

			requireThat(fixture.refusal(), "scanned").contains("sandbox.network.allowLocalBinding");

			fixture.version = HarnessRelease.of("2.1.358");

			requireThat(fixture.policy().writeRoots(), "writeRoots").contains(allowed);
			requireThat(fixture.policy().allowLocalBinding(), "allowLocalBinding").isFalse();
			requireThat(notice(fixture), "notice").contains("sandbox.network.allowLocalBinding");
		}
	}

	/**
	 * Returns lists of denied hosts that CAT cannot read.
	 *
	 * @return project settings that hold an object in the list, and ones that hold text instead of the list
	 */
	@DataProvider
	public Object[][] unreadableDeniedHosts()
	{
		return new Object[][]{
			{"""
				{"sandbox": {"network": {"deniedDomains": [{"domain": "bad.example.com"}]}}}"""},
			{"""
				{"sandbox": {"network": {"deniedDomains": "bad.example.com"}}}"""}};
	}

	/**
	 * Verifies that a list of denied hosts that CAT cannot read refuses a session of a scanned version, and leaves a
	 * child of a session of an unscanned one no host, while it may still write and read what the other settings give.
	 *
	 * @param settings the project settings that hold the list
	 * @throws IOException   if the fixture cannot be created
	 * @throws PolicyRefusal if the policy is refused
	 */
	@Test(dataProvider = "unreadableDeniedHosts")
	public void unreadableDeniedHostsLeaveNoHost(String settings) throws IOException, PolicyRefusal
	{
		try (ClaudeSessionFixture fixture = grantingSession(settings))
		{
			requireThat(fixture.refusal(), "scanned").contains("sandbox.network.deniedDomains");

			fixture.version = HarnessRelease.of("2.1.358");
			ParentPolicy policy = fixture.policy();

			requireThat(childMayReach(policy, fixture), "childMayReach").isFalse();
			requireThat(childMayWrite(policy, fixture), "childMayWrite").isTrue();
			requireThat(policy.mayRead(fixture.home.resolve("notes")), "mayRead").isTrue();
		}
	}

	/**
	 * Returns lists of denied writes that CAT cannot read.
	 *
	 * @return project settings that hold an object in the list, and ones that hold text instead of the list
	 */
	@DataProvider
	public Object[][] unreadableDeniedWrites()
	{
		return new Object[][]{
			{"""
				{"sandbox": {"filesystem": {"denyWrite": [{"folder": "/srv"}]}}}"""},
			{"""
				{"sandbox": {"filesystem": {"denyWrite": "/srv"}}}"""}};
	}

	/**
	 * Verifies that a list of denied writes that CAT cannot read refuses a session of a scanned version, and leaves a
	 * child of a session of an unscanned one no write grant outside its own folder, while it may still reach the hosts
	 * that the settings give.
	 *
	 * @param settings the project settings that hold the list
	 * @throws IOException   if the fixture cannot be created
	 * @throws PolicyRefusal if the policy is refused
	 */
	@Test(dataProvider = "unreadableDeniedWrites")
	public void unreadableDeniedWritesWithholdGrants(String settings) throws IOException, PolicyRefusal
	{
		try (ClaudeSessionFixture fixture = grantingSession(settings))
		{
			requireThat(fixture.refusal(), "scanned").contains("sandbox.filesystem.denyWrite");

			fixture.version = HarnessRelease.of("2.1.358");
			ParentPolicy policy = fixture.policy();

			requireThat(childMayWrite(policy, fixture), "childMayWrite").isFalse();
			requireThat(childMayReach(policy, fixture), "childMayReach").isTrue();
		}
	}

	/**
	 * Returns the settings files that CAT reads and that the harness's own protection of settings does not name.
	 *
	 * @return the file under the fixture's root
	 */
	@DataProvider
	public Object[][] unprotectedSettingsFiles()
	{
		return new Object[][]{{"etc/claude-code/managed-settings.json"}, {"home/.claude/remote-settings.json"}};
	}

	/**
	 * Verifies that a session of an unscanned version whose list of write grants CAT cannot read is read while CAT
	 * reads only protected settings files, and refused once it reads another, since its commands may be able to
	 * change that file.
	 *
	 * @param file the settings file, under the fixture's root
	 * @throws IOException   if the fixture cannot be created
	 * @throws PolicyRefusal if the policy is refused before the file exists
	 */
	@Test(dataProvider = "unprotectedSettingsFiles")
	public void unreadableWriteGrantsRefuseSettings(String file) throws IOException, PolicyRefusal
	{
		try (ClaudeSessionFixture fixture = session("2.1.358"))
		{
			fixture.projectSettings("""
				{"sandbox": {"filesystem": {"allowWrite": [{"folder": "/srv"}]}}}""");
			requireThat(fixture.policy().writeUncertainties(), "writeUncertainties").
				isEqualTo(Set.of(WriteUncertainty.MAY_WRITE_MORE));

			Path settings = write(fixture.root.resolve(file), "{}");

			requireThat(fixture.refusal(), "refusal").
				contains("CAT cannot read all of what the session's sandbox lets its commands write").
				contains(settings.toString());
		}
	}

	/**
	 * Returns lists of denied reads that CAT cannot read all of.
	 *
	 * @return project settings that hold an element without a path in the list, ones that hold text or an object
	 *   instead of the list, and ones that hold another value instead of a setting that holds the list, for
	 *   {@code denyRead} and for the credential files, and the name of the list
	 */
	@DataProvider
	public Object[][] unreadableDeniedReads()
	{
		return new Object[][]{
			{"""
				{"sandbox": {"filesystem": {"denyRead": [{"folder": "/srv"}]}}}""", "sandbox.filesystem.denyRead"},
			{"""
				{"sandbox": {"filesystem": {"denyRead": ["/srv/secret", 1]}}}""", "sandbox.filesystem.denyRead"},
			{"""
				{"sandbox": {"filesystem": {"denyRead": "/srv"}}}""", "sandbox.filesystem.denyRead"},
			{"""
				{"sandbox": {"filesystem": "/srv"}}""", "sandbox.filesystem.denyRead"},
			{"""
				{"sandbox": {"credentials": {"files": [{"folder": "/srv"}]}}}""", "sandbox.credentials.files"},
			{"""
				{"sandbox": {"credentials": {"files": {"folder": "/srv"}}}}""", "sandbox.credentials.files"},
			{"""
				{"sandbox": {"credentials": "none"}}""", "sandbox.credentials.files"}};
	}

	/**
	 * Verifies that a list of denied reads that CAT cannot read all of refuses a session of a scanned version and one of
	 * an unscanned version, and that the refusal names the list.
	 *
	 * @param settings the project settings that hold the list
	 * @param list     the name of the list
	 * @throws IOException if the fixture cannot be created
	 */
	@Test(dataProvider = "unreadableDeniedReads")
	public void unreadableDeniedReadsRefuse(String settings, String list) throws IOException
	{
		try (ClaudeSessionFixture fixture = grantingSession(settings))
		{
			requireThat(fixture.refusal(), "scanned").contains("sandbox");

			fixture.version = HarnessRelease.of("2.1.358");

			requireThat(fixture.refusal(), "unscanned").
				contains("CAT cannot read all of the setting " + list + " in ").
				contains("settings.json");
		}
	}

	/**
	 * Verifies that an object of {@code denyRead} that names a path denies reading that path, in a session of an
	 * unscanned version.
	 *
	 * @throws IOException   if the fixture cannot be created
	 * @throws PolicyRefusal if the policy is refused
	 */
	@Test
	public void deniedReadObjectDeniesItsPath() throws IOException, PolicyRefusal
	{
		try (ClaudeSessionFixture fixture = session("2.1.358"))
		{
			Path secret = fixture.home.resolve("secret");
			fixture.projectSettings("""
				{"sandbox": {"filesystem": {"denyRead": [{"path": "%s"}]}}}""".formatted(json(secret)));

			ParentPolicy policy = fixture.policy();

			requireThat(policy.mayRead(secret), "secret").isFalse();
			requireThat(policy.mayRead(fixture.home.resolve("notes")), "notes").isTrue();
		}
	}

	/**
	 * Returns lists of deny rules that CAT cannot read.
	 *
	 * @return project settings that hold an object in the list, ones that hold text instead of the list, and ones that
	 *   hold text instead of the setting that holds the list
	 */
	@DataProvider
	public Object[][] unreadableDenyRules()
	{
		return new Object[][]{
			{"""
				{"permissions": {"deny": [{"tool": "Read"}]}}"""},
			{"""
				{"permissions": {"deny": "Read"}}"""},
			{"""
				{"permissions": "Read"}"""}};
	}

	/**
	 * Verifies that a list of deny rules that CAT cannot read all of refuses a session of a scanned version and one of
	 * an unscanned version, and that the refusal names the list.
	 *
	 * @param settings the project settings that hold the list
	 * @throws IOException if the fixture cannot be created
	 */
	@Test(dataProvider = "unreadableDenyRules")
	public void unreadableDenyRuleRefuses(String settings) throws IOException
	{
		try (ClaudeSessionFixture fixture = grantingSession(settings))
		{
			requireThat(fixture.refusal(), "scanned").contains("permissions");

			fixture.version = HarnessRelease.of("2.1.358");

			requireThat(fixture.refusal(), "unscanned").
				contains("CAT cannot read all of the setting permissions.deny in ").
				contains("settings.json");
		}
	}

	/**
	 * Verifies that the notice of an unscanned version whose policy CAT cannot read names the differences that CAT
	 * detected and says why the reading failed, rather than that CAT detected no difference.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void noticeOfUnreadableSessionSaysSo() throws IOException
	{
		try (ClaudeSessionFixture fixture = session("2.1.358", "--bg-spare"))
		{
			fixture.projectSettings("{");

			requireThat(notice(fixture), "notice").contains("--bg-spare").
				contains("CAT could not read the whole session").contains("settings.json").
				doesNotContain("CAT detected no difference");
		}
	}

	/**
	 * Returns a session of a version whose user settings enable the sandbox.
	 *
	 * @param version   the version of Claude Code that runs the session, or null if CAT cannot tell it
	 * @param arguments the arguments of the session's process
	 * @return the session
	 * @throws IOException if the fixture cannot be created
	 */
	private static ClaudeSessionFixture session(String version, String... arguments) throws IOException
	{
		ClaudeSessionFixture fixture = new ClaudeSessionFixture();
		if (version != null)
			fixture.version = HarnessRelease.of(version);
		fixture.arguments.addAll(List.of(arguments));
		fixture.userSettings(ENABLED);
		return fixture;
	}

	/**
	 * Returns a session of 2.1.337 whose user settings let commands write a folder outside the project and reach a
	 * host.
	 *
	 * @param projectSettings the settings of the project
	 * @return the session
	 * @throws IOException if the fixture cannot be created
	 */
	private static ClaudeSessionFixture grantingSession(String projectSettings) throws IOException
	{
		ClaudeSessionFixture fixture = session("2.1.337");
		fixture.userSettings("""
			{"sandbox": {"enabled": true, "filesystem": {"allowWrite": ["%s"]},
				"network": {"allowedDomains": ["api.example.com"]}}}""".
			formatted(json(fixture.root.resolve("allowed"))));
		fixture.projectSettings(projectSettings);
		return fixture;
	}

	/**
	 * Indicates whether a child of a session of {@link #grantingSession(String)} may write the folder that the user
	 * settings let commands write.
	 *
	 * @param parent  the policy of the session
	 * @param fixture the session
	 * @return {@code true} if the child may
	 * @throws IOException if a path cannot be resolved
	 */
	private static boolean childMayWrite(ParentPolicy parent, ClaudeSessionFixture fixture) throws IOException
	{
		return allows(parent, fixture, List.of(fixture.root.resolve("allowed")), Set.of());
	}

	/**
	 * Indicates whether a child of a session of {@link #grantingSession(String)} may reach the host that the user
	 * settings let commands reach.
	 *
	 * @param parent  the policy of the session
	 * @param fixture the session
	 * @return {@code true} if the child may
	 * @throws IOException if a path cannot be resolved
	 */
	private static boolean childMayReach(ParentPolicy parent, ClaudeSessionFixture fixture) throws IOException
	{
		return allows(parent, fixture, List.of(), Set.of("api.example.com"));
	}

	/**
	 * Indicates whether a session's policy allows a child what it needs.
	 *
	 * @param parent  the policy of the session
	 * @param fixture the session
	 * @param writes  the folders that the child needs to write besides its own
	 * @param hosts   the hosts that the child needs to reach
	 * @return {@code true} if it does
	 * @throws IOException if a path cannot be resolved
	 */
	private static boolean allows(ParentPolicy parent, ClaudeSessionFixture fixture, List<Path> writes,
		Set<String> hosts) throws IOException
	{
		try
		{
			ChildPolicy.intersect(parent, new ChildNeeds(fixture.root.resolve("child"), writes, List.of(), hosts));
			return true;
		}
		catch (MissingPermissionsException _)
		{
			return false;
		}
	}

	/**
	 * Returns the notice of a session, which the test expects to exist.
	 *
	 * @param fixture the session
	 * @return the notice
	 */
	private static String notice(ClaudeSessionFixture fixture)
	{
		return fixture.reader().versionNotice(fixture.session()).orElse("");
	}
}
