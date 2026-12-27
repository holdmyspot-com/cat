package com.holdmyspot.cat.codex.policy.test;

import com.holdmyspot.cat.codex.policy.CodexPolicyReader;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.runner.policy.ParentPolicy;
import com.holdmyspot.cat.common.runner.policy.PolicyRefusal;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;

import static com.holdmyspot.cat.codex.policy.test.CodexParentSession.codexReporting;
import static com.holdmyspot.cat.codex.policy.test.CodexParentSession.toml;
import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

/**
 * Tests that CAT reads a Codex session with the facts of the version of Codex that runs it. CAT scanned Codex 0.160.0:
 * a session of that version, or of an unknown version, is refused for what the facts do not cover, and a session of
 * another version is read and the difference is reported. A sandbox mode or built-in profile that CAT does not know
 * refuses a session of any version.
 */
public final class CodexVersionTest
{
	/**
	 * What the refusal and the notice of a session say when CAT cannot tell the version of Codex that runs it.
	 */
	private static final String UNKNOWN = "CAT cannot tell which version of Codex runs this session";

	/**
	 * Creates the test.
	 */
	public CodexVersionTest()
	{
	}

	/**
	 * Returns versions that CAT has not scanned.
	 *
	 * @return a version below the scanned version and one above it
	 */
	@DataProvider
	public Object[][] unscannedVersions()
	{
		return new Object[][]{{"0.141.0"}, {"0.172.0"}};
	}

	/**
	 * Verifies that a session of a version that CAT has not scanned, started with an option that no fact covers, is
	 * read, and that the notice names the version, the scanned version, the version whose facts were used and the
	 * option.
	 *
	 * @param version a version that CAT has not scanned
	 * @throws IOException   if the session cannot be created
	 * @throws PolicyRefusal if the policy is refused
	 */
	@Test(dataProvider = "unscannedVersions")
	public void unlistedOptionOfUnscannedVersionIsNoted(String version) throws IOException, PolicyRefusal
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			CodexParentSession session = session(cleanup, version);

			ParentPolicy policy = session.read("--mystery-option", "exec", "task");

			requireThat(policy.writeRoots(), "writeRoots").contains(session.project());
			requireThat(session.versionNotice("--mystery-option", "exec", "task"), "notice").
				contains("CAT has not scanned Codex " + version + ", only Codex 0.160.0").
				contains("the facts of 0.160.0").contains("--mystery-option");
		}
	}

	/**
	 * Verifies that a session of the scanned version, started with an option that its facts do not list, is refused,
	 * and that no notice about its version is given.
	 *
	 * @throws IOException if the session cannot be created
	 */
	@Test
	public void unlistedOptionOfScannedVersionIsRefused() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			CodexParentSession session = session(cleanup, "0.160.0");

			requireThat(refusal(session, "--mystery-option"), "refusal").contains("--mystery-option").
				contains("which CAT does not know").doesNotContain(UNKNOWN);
			requireThat(session.versionNotice("--mystery-option"), "notice").isEmpty();
		}
	}

	/**
	 * Verifies that a session whose version CAT cannot tell is refused as one of the scanned version is, and that the
	 * refusal and the notice say that the version is unknown.
	 *
	 * @throws IOException if the session cannot be created
	 */
	@Test
	public void unknownVersionKeepsRefusals() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			CodexParentSession session = session(cleanup, "0.160.0");
			session.runs(_ ->
			{
				throw new IOException("Cannot run program");
			});

			requireThat(refusal(session, "--mystery-option"), "refusal").contains("--mystery-option").contains(UNKNOWN);
			requireThat(session.versionNotice("--mystery-option"), "notice").contains(UNKNOWN).
				contains("the facts of 0.160.0");
		}
	}

	/**
	 * Verifies that the version is that of the program of the session's Codex process.
	 *
	 * @throws IOException   if the session cannot be created
	 * @throws PolicyRefusal if the policy is refused
	 */
	@Test
	public void versionComesFromSessionsProgram() throws IOException, PolicyRefusal
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			CodexParentSession session = session(cleanup, "0.160.0");
			session.runs(command ->
			{
				if (command.getFirst().equals(CodexParentSession.CODEX_PROGRAM.toString()))
					return codexReporting("0.172.0").run(command);
				return codexReporting("0.160.0").run(command);
			});

			requireThat(session.read("--mystery-option").sandboxed(), "sandboxed").isTrue();
			requireThat(session.versionNotice("--mystery-option"), "notice").contains("Codex 0.172.0");
		}
	}

	/**
	 * Verifies that CAT does not run the session's Codex program when the session's sandbox lets its commands write it,
	 * and reads the session as one of an unknown version, which keeps the refusals.
	 *
	 * @throws IOException if the session cannot be created
	 */
	@Test
	public void writableProgramIsNotRun() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			CodexParentSession session = session(cleanup, "0.172.0");
			AtomicBoolean ran = new AtomicBoolean();
			session.runs(command ->
			{
				ran.set(true);
				return codexReporting("0.172.0").run(command);
			});
			session.write("home/.codex/config.toml", """
				sandbox_mode = "workspace-write"
				[sandbox_workspace_write]
				network_access = true
				writable_roots = [%s]
				""".formatted(toml(CodexParentSession.CODEX_PROGRAM.getParent())));

			String notice = session.versionNotice("--mystery-option");

			requireThat(ran.get(), "ran").isFalse();
			requireThat(notice, "notice").contains(UNKNOWN);
			requireThat(refusal(session, "--mystery-option"), "refusal").contains("--mystery-option").contains(UNKNOWN);
			requireThat(ran.get(), "ran").isFalse();
		}
	}

	/**
	 * Verifies that the readings of one Codex process's session go by the version that its program reported first.
	 *
	 * @throws IOException   if the session cannot be created
	 * @throws PolicyRefusal if the policy is refused
	 */
	@Test
	public void versionIsReadOncePerProcess() throws IOException, PolicyRefusal
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			CodexParentSession session = session(cleanup, "0.160.0");
			AtomicReference<String> installed = new AtomicReference<>("0.172.0");
			session.runs(command -> codexReporting(installed.get()).run(command));
			CodexPolicyReader reader = session.reader();
			reader.read(session.session("--mystery-option"), Optional.empty());

			installed.set("0.160.0");
			ParentPolicy policy = reader.read(session.session("--mystery-option"), Optional.empty());

			requireThat(policy.sandboxed(), "sandboxed").isTrue();
			requireThat(reader.versionNotice(session.session("--mystery-option"), Optional.empty()).orElse(""), "notice").
				contains("Codex 0.172.0");
		}
	}

	/**
	 * Verifies that an option that no fact covers takes no value in a session of a version that CAT has not scanned,
	 * so that the option after it is read.
	 *
	 * @throws IOException   if the session cannot be created
	 * @throws PolicyRefusal if the policy is refused
	 */
	@Test
	public void unlistedOptionTakesNoValue() throws IOException, PolicyRefusal
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			CodexParentSession session = session(cleanup, "0.172.0");

			ParentPolicy policy = session.read("--mystery-option", "--sandbox", "danger-full-access");

			requireThat(policy, "policy").isEqualTo(ParentPolicy.UNSANDBOXED);
		}
	}

	/**
	 * Returns forms of command line that the facts do not cover.
	 *
	 * @return the arguments and what the notice names of them
	 */
	@DataProvider
	public Object[][] uncoveredArguments()
	{
		return new Object[][]
		{
			{new String[]{"--mystery-option=fast"}, "--mystery-option=fast"},
			{new String[]{"--search=fast"}, "--search=fast"},
			{new String[]{"--model"}, "\"--model\" without its value"},
			{new String[]{"-c", "novalue"}, "-c novalue"}
		};
	}

	/**
	 * Verifies that a form of command line that the facts do not cover refuses a session of the scanned version, and
	 * is noted for a session of an unscanned one, which is read by the rest of its sources.
	 *
	 * @param arguments the arguments
	 * @param named     what the refusal and the notice name
	 * @throws IOException   if the session cannot be created
	 * @throws PolicyRefusal if the policy of the unscanned version is refused
	 */
	@Test(dataProvider = "uncoveredArguments")
	public void uncoveredArgumentsFollowVersion(String[] arguments, String named) throws IOException, PolicyRefusal
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			CodexParentSession session = session(cleanup, "0.160.0");

			requireThat(refusal(session, arguments), "scanned").contains(named);

			session.runs(codexReporting("0.172.0"));

			requireThat(session.read(arguments).writeRoots(), "writeRoots").contains(session.project());
			requireThat(session.versionNotice(arguments), "notice").contains(named);
		}
	}

	/**
	 * Verifies that a sandbox mode that CAT does not know refuses a session of an unscanned version as it does one of
	 * the scanned version: the commands may write what CAT reads, the program included, so CAT does not run it.
	 *
	 * @throws IOException if the session cannot be created
	 */
	@Test
	public void unknownSandboxModeRefused() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			CodexParentSession session = session(cleanup, "0.160.0");
			AtomicBoolean ran = new AtomicBoolean();
			session.runs(command ->
			{
				ran.set(true);
				return codexReporting("0.172.0").run(command);
			});

			requireThat(refusal(session, "--sandbox", "isolated"), "refusal").
				contains("the sandbox mode \"isolated\"").contains(UNKNOWN);
			requireThat(ran.get(), "ran").isFalse();
		}
	}

	/**
	 * Verifies that a sandbox mode that CAT does not know keeps the program from being run where no file holds the
	 * configuration, so that the version stays unknown.
	 *
	 * @throws IOException if the session cannot be created
	 */
	@Test
	public void unknownSandboxModeKeepsProgramUnrun() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			CodexParentSession session = new CodexParentSession(cleanup.add(Files.createTempDirectory("codex-version")));
			AtomicBoolean ran = new AtomicBoolean();
			session.runs(command ->
			{
				ran.set(true);
				return codexReporting("0.172.0").run(command);
			});

			requireThat(refusal(session, "--sandbox", "isolated"), "refusal").contains(UNKNOWN);
			requireThat(ran.get(), "ran").isFalse();
		}
	}

	/**
	 * Returns configurations that select a sandbox mode or built-in profile that CAT does not know.
	 *
	 * @return the configuration and what the refusal names of it
	 */
	@DataProvider
	public Object[][] unknownSelections()
	{
		return new Object[][]
		{
			{"sandbox_mode = \"isolated\"\n", "sandbox_mode = \"isolated\""},
			{"""
				default_permissions = ":isolated"
				[sandbox_workspace_write]
				network_access = true
				""", "default_permissions = \":isolated\""},
			{"""
				default_permissions = "dev"
				[permissions.dev.network]
				enabled = true
				[permissions.dev]
				extends = ":isolated"
				""", "\":isolated\""}
		};
	}

	/**
	 * Verifies that a configuration that comes to select a sandbox mode or built-in profile that CAT does not know,
	 * after CAT learned that the session's version is not scanned, refuses the session and names it.
	 *
	 * @param configuration the configuration
	 * @param named         what the refusal names
	 * @throws IOException   if the session cannot be created
	 * @throws PolicyRefusal if the first policy is refused
	 */
	@Test(dataProvider = "unknownSelections")
	public void unknownSelectionOfUnscannedRefused(String configuration, String named)
		throws IOException, PolicyRefusal
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			CodexParentSession session = session(cleanup, "0.172.0");
			CodexPolicyReader reader = session.reader();
			reader.read(session.session(), Optional.empty());
			session.write("home/.codex/config.toml", configuration);

			try
			{
				ParentPolicy policy = reader.read(session.session(), Optional.empty());
				throw new AssertionError("CAT read the policy " + policy);
			}
			catch (PolicyRefusal e)
			{
				requireThat(e.reason(), "reason").contains(named).doesNotContain(UNKNOWN);
			}
		}
	}

	/**
	 * Verifies that a configuration that selects a sandbox mode or built-in profile that CAT does not know from the
	 * start refuses the session without running its program.
	 *
	 * @param configuration the configuration
	 * @param named         what the refusal names
	 * @throws IOException if the session cannot be created
	 */
	@Test(dataProvider = "unknownSelections")
	public void unknownSelectionKeepsProgramUnrun(String configuration, String named) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			CodexParentSession session = session(cleanup, "0.172.0");
			session.write("home/.codex/config.toml", configuration);
			AtomicBoolean ran = new AtomicBoolean();
			session.runs(command ->
			{
				ran.set(true);
				return codexReporting("0.172.0").run(command);
			});

			requireThat(refusal(session), "refusal").contains(named).contains(UNKNOWN);
			requireThat(ran.get(), "ran").isFalse();
		}
	}

	/**
	 * Verifies that a permissions profile of the command line, under which the commands may write folders that the
	 * reader cannot name, keeps the program from being run where no file holds the configuration.
	 *
	 * @throws IOException if the session cannot be created
	 */
	@Test
	public void widenedOptionKeepsProgramUnrun() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			CodexParentSession session = new CodexParentSession(cleanup.add(Files.createTempDirectory("codex-version")));
			AtomicBoolean ran = new AtomicBoolean();
			session.runs(command ->
			{
				ran.set(true);
				return codexReporting("0.172.0").run(command);
			});

			requireThat(refusal(session, "-c", "default_permissions=\"dev\"", "-c", "permissions.dev.network.enabled=true",
				"-c", "permissions.dev.filesystem={\"/srv\"=\"append\"}"), "refusal").contains("append").contains(UNKNOWN);
			requireThat(ran.get(), "ran").isFalse();
		}
	}

	/**
	 * Returns options that decide the sandbox, given in a form that CAT cannot read.
	 *
	 * @return the option
	 */
	@DataProvider
	public Object[][] unreadWriteOptions()
	{
		return new Object[][]
		{
			{"--add-dir"},
			{"--dangerously-bypass-approvals-and-sandbox=no"}
		};
	}

	/**
	 * Verifies that an option that decides what commands may write, given in a form that CAT cannot read, keeps the
	 * program from being run, so that a session of an unscanned version is refused for it.
	 *
	 * @param option the option
	 * @throws IOException if the session cannot be created
	 */
	@Test(dataProvider = "unreadWriteOptions")
	public void unreadWriteOptionRefused(String option) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			CodexParentSession session = session(cleanup, "0.172.0");
			AtomicBoolean ran = new AtomicBoolean();
			session.runs(command ->
			{
				ran.set(true);
				return codexReporting("0.172.0").run(command);
			});

			requireThat(refusal(session, option), "refusal").contains(option).contains(UNKNOWN);
			requireThat(ran.get(), "ran").isFalse();
		}
	}

	/**
	 * Verifies that a refusal that a recorded fact gives applies to a session of a version that CAT has not scanned.
	 *
	 * @throws IOException if the session cannot be created
	 */
	@Test
	public void recordedRefusalAppliesToUnscannedVersion() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			CodexParentSession session = session(cleanup, "0.172.0");

			requireThat(refusal(session, "--remote", "ws://build.example"), "refusal").
				contains("a remote server (--remote)");
		}
	}

	/**
	 * Verifies that an access that the reader does not know refuses a session of the scanned version and one of an
	 * unscanned version, whose commands it may let write.
	 *
	 * @throws IOException if the session cannot be created
	 */
	@Test
	public void unknownAccessRefuses() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			CodexParentSession session = session(cleanup, "0.160.0");
			Path secret = session.folder("project/secret");
			configureProfile(session, """
				extends = ":workspace"
				[permissions.dev.filesystem]
				%s = "append"
				""".formatted(toml(secret)));

			requireThat(refusal(session), "scanned").contains("append");

			session.runs(codexReporting("0.172.0"));

			requireThat(refusal(session), "unscanned").contains("append");
		}
	}

	/**
	 * Verifies that a write entry with a relative path, which CAT cannot resolve, refuses a session of the scanned
	 * version and one of an unscanned version, whose commands may write a folder that CAT cannot name.
	 *
	 * @throws IOException if the session cannot be created
	 */
	@Test
	public void relativeWritePathRefuses() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			CodexParentSession session = session(cleanup, "0.160.0");
			configureProfile(session, """
				extends = ":workspace"
				[permissions.dev.filesystem]
				"relative/folder" = "write"
				""");

			requireThat(refusal(session), "scanned").contains("relative/folder");

			session.runs(codexReporting("0.172.0"));

			requireThat(refusal(session), "unscanned").contains("relative/folder");
		}
	}

	/**
	 * Returns additions to a profile after which the commands may write folders that the reader cannot name.
	 *
	 * @return the addition, with {@code %s} for a path in the project
	 */
	@DataProvider
	public Object[][] profilesThatMayWriteMore()
	{
		return new Object[][]
		{
			{"[permissions.dev.filesystem]\n%s = \"append\""},
			{"[permissions.dev.filesystem]\n\":vault\" = \"write\""},
			{"[permissions.dev.workspace_roots]\n\"work\" = true"}
		};
	}

	/**
	 * Verifies that a profile of an unscanned version which gets such an addition, after CAT learned the version,
	 * refuses the session, because its commands may change the configuration that CAT reads.
	 *
	 * @param addition the addition
	 * @throws IOException   if the session cannot be created
	 * @throws PolicyRefusal if the first policy is refused
	 */
	@Test(dataProvider = "profilesThatMayWriteMore")
	public void widenedProfileLosesTrust(String addition) throws IOException, PolicyRefusal
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			CodexParentSession session = session(cleanup, "0.172.0");
			configureProfile(session, "extends = \":workspace\"\n");
			CodexPolicyReader reader = session.reader();
			reader.read(session.session(), Optional.empty());
			configureProfile(session, "extends = \":workspace\"\n" +
				addition.formatted(toml(session.folder("project/secret"))) + "\n");

			try
			{
				ParentPolicy policy = reader.read(session.session(), Optional.empty());
				throw new AssertionError("CAT read the policy " + policy);
			}
			catch (PolicyRefusal e)
			{
				requireThat(e.reason(), "reason").
					contains("cannot read all of what the session's sandbox lets its commands write").
					contains("config.toml");
			}
		}
	}

	/**
	 * Returns profiles that deny a path which CAT cannot read.
	 *
	 * @return the profile and what the notice names
	 */
	@DataProvider
	public Object[][] unreadableProfileDenials()
	{
		return new Object[][]
		{
			{"""
				extends = ":workspace"
				[permissions.dev.filesystem]
				"relative/keys" = "none"
				""", "relative/keys"},
			{"""
				extends = ":workspace"
				[permissions.dev.filesystem]
				":vault" = "none"
				""", ":vault"},
			{"""
				extends = ":read-only"
				[permissions.dev.workspace_roots]
				"work" = true
				[permissions.dev.filesystem.":workspace_roots"]
				".env" = "none"
				""", "work"},
			{"""
				extends = ":read-only"
				workspace_roots = ["/work"]
				[permissions.dev.filesystem.":workspace_roots"]
				".env" = "none"
				""", "workspace_roots"},
			{"""
				extends = ":read-only"
				[permissions.dev.workspace_roots]
				"/work" = "on"
				[permissions.dev.filesystem.":workspace_roots"]
				".env" = "none"
				""", "workspace_roots"}
		};
	}

	/**
	 * Verifies that a profile which denies a path that CAT cannot read lets the commands of an unscanned version neither
	 * read nor write anything, since any grant could contain that path.
	 *
	 * @param profile the profile
	 * @param named   what the notice names
	 * @throws IOException   if the session cannot be created
	 * @throws PolicyRefusal if the policy of the unscanned version is refused
	 */
	@Test(dataProvider = "unreadableProfileDenials")
	public void unreadableProfileDenialWithholds(String profile, String named) throws IOException, PolicyRefusal
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			CodexParentSession session = session(cleanup, "0.172.0");
			configureProfile(session, profile);

			ParentPolicy policy = session.read();

			requireThat(session.childMayWrite(policy, session.project()), "childMayWrite").isFalse();
			requireThat(policy.readDenials(), "readDenials").contains(session.project().getRoot());
			requireThat(session.versionNotice(), "notice").contains(named);
		}
	}

	/**
	 * Verifies that a profile with a read entry whose path CAT cannot read lets the commands of an unscanned version
	 * write nothing, since the entry could protect a folder that they write.
	 *
	 * @throws IOException   if the session cannot be created
	 * @throws PolicyRefusal if the policy of the unscanned version is refused
	 */
	@Test
	public void unreadableProfileReadWithholdsWrites() throws IOException, PolicyRefusal
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			CodexParentSession session = session(cleanup, "0.172.0");
			configureProfile(session, """
				extends = ":workspace"
				[permissions.dev.filesystem]
				"relative/keys" = "read"
				""");

			ParentPolicy policy = session.read();

			requireThat(session.childMayWrite(policy, session.project()), "childMayWrite").isFalse();
			requireThat(policy.readDenials(), "readDenials").isEmpty();
		}
	}

	/**
	 * Returns accesses of a profile entry that limit what the profile's other entries grant.
	 *
	 * @return the access
	 */
	@DataProvider
	public Object[][] limitingAccesses()
	{
		return new Object[][]
		{
			{"none"},
			{"read"}
		};
	}

	/**
	 * Verifies that a profile entry whose path CAT cannot read hides no write of the profile from the trust check of
	 * the Codex program: a session whose profile lets the commands write its rollout is refused, since CAT then does
	 * not run Codex and refuses what it does not know.
	 *
	 * @param access the access of the entry
	 * @throws IOException   if the session cannot be created
	 * @throws PolicyRefusal if the policy is refused
	 */
	@Test(dataProvider = "limitingAccesses", expectedExceptions = PolicyRefusal.class,
		expectedExceptionsMessageRegExp = ".*cannot tell which version of Codex runs this session.*")
	public void unreadableProfileEntryKeepsTrust(String access) throws IOException, PolicyRefusal
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			CodexParentSession session = session(cleanup, "0.172.0");
			configureProfile(session, """
				extends = ":workspace"
				[permissions.dev.filesystem]
				"relative/keys" = "%s"
				""".formatted(access));
			session.transcript(session.write("project/rollout.jsonl", ""));

			session.read();
		}
	}

	/**
	 * Verifies that a {@code default_permissions} that names a built-in profile that the reader does not know refuses
	 * the session even where its Codex would report an unscanned version: the commands may write the program, so CAT
	 * does not run it.
	 *
	 * @throws IOException if the session cannot be created
	 */
	@Test
	public void unknownBuiltInDefaultRefused() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			CodexParentSession session = session(cleanup, "0.160.0");
			session.write("home/.codex/config.toml", """
				default_permissions = ":isolated"
				[sandbox_workspace_write]
				network_access = true
				[projects.%s]
				trust_level = "trusted"
				""".formatted(toml(session.project())));

			session.runs(codexReporting("0.172.0"));

			requireThat(refusal(session), "refusal").contains(":isolated").contains(UNKNOWN);
		}
	}

	/**
	 * Verifies that the notice of an unscanned version whose policy CAT cannot read names the differences that CAT
	 * detected and says why the reading failed, rather than that CAT detected no difference.
	 *
	 * @throws IOException   if the session cannot be created
	 * @throws PolicyRefusal if the policy is refused while the configuration can be read
	 */
	@Test
	public void noticeOfUnreadableSessionSaysSo() throws IOException, PolicyRefusal
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			CodexParentSession session = session(cleanup, "0.172.0");
			CodexPolicyReader reader = session.reader();
			reader.read(session.session("--mystery-option"), Optional.empty());
			session.write("home/.codex/config.toml", "[");

			String notice = reader.versionNotice(session.session("--mystery-option"), Optional.empty()).orElse("");

			requireThat(notice, "notice").contains("--mystery-option").contains("CAT could not read the whole session").
				contains("config.toml").doesNotContain("CAT detected no difference");
		}
	}

	/**
	 * Verifies that CAT does not run the program of a session whose configuration it cannot read, so that it cannot
	 * tell where the session's commands may write.
	 *
	 * @throws IOException if the session cannot be created
	 */
	@Test
	public void unreadableConfigurationRunsNothing() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			CodexParentSession session = session(cleanup, "0.172.0");
			AtomicBoolean ran = new AtomicBoolean();
			session.runs(command ->
			{
				ran.set(true);
				return codexReporting("0.172.0").run(command);
			});
			session.write("home/.codex/config.toml", "[");

			String notice = session.versionNotice("--mystery-option");

			requireThat(ran.get(), "ran").isFalse();
			requireThat(notice, "notice").contains(UNKNOWN);
		}
	}

	/**
	 * Returns a session of a version whose configuration lets its commands write the project and reach the network.
	 *
	 * @param cleanup removes the session's files
	 * @param version the version of Codex that runs the session
	 * @return the session
	 * @throws IOException if the session cannot be created
	 */
	private static CodexParentSession session(TemporaryDirectories cleanup, String version) throws IOException
	{
		CodexParentSession session = new CodexParentSession(cleanup.add(Files.createTempDirectory("codex-version")));
		session.write("home/.codex/config.toml", """
			sandbox_mode = "workspace-write"
			[sandbox_workspace_write]
			network_access = true
			""");
		session.runs(codexReporting(version));
		return session;
	}

	/**
	 * Configures a session to select a permissions profile named {@code dev} that has network access.
	 *
	 * @param session the session
	 * @param profile the body of the profile's table, followed by its subtables
	 * @throws IOException if the file cannot be written
	 */
	private static void configureProfile(CodexParentSession session, String profile) throws IOException
	{
		session.write("home/.codex/config.toml", """
			default_permissions = "dev"
			[permissions.dev.network]
			enabled = true
			[permissions.dev]
			""" + profile);
	}

	/**
	 * Returns the refusal of a session, which the test expects.
	 *
	 * @param session   the session
	 * @param arguments the arguments of the session's Codex process
	 * @return the refusal's reason
	 * @throws IOException if a file cannot be read
	 */
	private static String refusal(CodexParentSession session, String... arguments) throws IOException
	{
		try
		{
			ParentPolicy policy = session.read(arguments);
			throw new AssertionError("CAT read the policy " + policy);
		}
		catch (PolicyRefusal e)
		{
			return e.reason();
		}
	}
}
