package com.holdmyspot.cat.codex.policy.test;

import static com.holdmyspot.cat.codex.policy.test.CodexParentSession.toml;
import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.codex.policy.CodexPolicyReader;
import com.holdmyspot.cat.common.SandboxWrites;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.WriteGrant;
import com.holdmyspot.cat.common.runner.policy.ParentPolicy;
import com.holdmyspot.cat.common.runner.policy.PolicyRefusal;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;

/**
 * Verifies that {@link CodexPolicyReader} narrows a Codex session's policy by the resolved policy that Codex records
 * in the rollout of the session and of the thread that asks.
 * <p>
 * The rollout records follow those of Codex 0.160.0 ({@code codex exec}, Linux), with the instructions left out.
 */
public final class CodexRolloutPolicyTest
{
	private static final String SUBAGENT_THREAD = "01a1a8f0-1111-7222-8333-444455556666";
	/**
	 * The arguments with which Codex 0.160.0 starts its shared background server.
	 */
	private static final List<String> SHARED_SERVER = List.of("app-server", "--listen", "unix://", "--managed-daemon");

	/**
	 * Creates a test instance.
	 */
	public CodexRolloutPolicyTest()
	{
	}

	/**
	 * Verifies that a rollout {@code turn_context} that grants less than the configuration narrows the policy.
	 */
	@Test
	public void rolloutNarrowerWins() throws IOException, PolicyRefusal
	{
		// Requirement: R-I11
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			CodexParentSession session = new CodexParentSession(cleanup.add(Files.createTempDirectory("codex-policy")));
			Path extra = configureExtraRoot(session);
			session.transcript(writeRollout(session, CodexParentSession.SESSION_ID, CodexParentSession.SESSION_ID,
				projectOnlyEntries(session)));

			ParentPolicy policy = session.read("exec", "summarize");

			requireThat(policy.writeRoots(), "writeRoots").contains(session.project()).doesNotContain(extra);
		}
	}

	/**
	 * Verifies that the overestimating reading reports a folder that the configuration grants and the recorded policy
	 * leaves out as possible, because the intersection of the two might hide a grant, and reports the folders that the
	 * recorded policy grants as certain.
	 */
	@Test
	public void rolloutCannotHideConfiguredGrant() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			CodexParentSession session = new CodexParentSession(cleanup.add(Files.createTempDirectory("codex-policy")));
			Path extra = configureExtraRoot(session);
			session.transcript(writeRollout(session, CodexParentSession.SESSION_ID, CodexParentSession.SESSION_ID,
				projectOnlyEntries(session)));

			SandboxWrites writes = session.readWideWrites("exec", "summarize");

			requireThat(writes.grants().stream().filter(grant -> grant.path().equals(extra)).
				allMatch(WriteGrant::possible), "extraPossible").isTrue();
			requireThat(writes.grants().stream().anyMatch(grant -> grant.path().equals(extra)), "extraReported").
				isTrue();
			requireThat(writes.grants().stream().filter(grant -> grant.path().equals(session.project())).
				anyMatch(grant -> !grant.possible()), "projectCertain").isTrue();
			requireThat(writes.problems(), "problems").isEmpty();
		}
	}

	/**
	 * Returns changes to a turn's record after which its commands may write folders that the reader cannot name.
	 *
	 * @return the value to replace in the record and its replacement
	 */
	@DataProvider
	public Object[][] recordsThatMayWriteMore()
	{
		return new Object[][]
		{
			{"\"type\":\"managed\"", "\"type\":\"hosted\""},
			{"\"kind\":\"root\"}},\"access\":\"read\"}", "\"kind\":\"root\"}},\"access\":\"read\"}," +
				"{\"path\":{\"type\":\"path\",\"path\":\"out\"},\"access\":\"write\"}"}
		};
	}

	/**
	 * Verifies that the overestimating reading names a rollout whose latest turn records a policy that the reader
	 * cannot read in full, because the turn's commands may write folders that the reading leaves out.
	 *
	 * @param known   the text of the record to replace
	 * @param unknown the replacement
	 */
	@Test(dataProvider = "recordsThatMayWriteMore")
	public void unreadableTurnIsAWriteProblem(String known, String unknown) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			CodexParentSession session = new CodexParentSession(cleanup.add(Files.createTempDirectory("codex-policy")));
			configureExtraRoot(session);
			Path rollout = writeRollout(session, CodexParentSession.SESSION_ID, CodexParentSession.SESSION_ID,
				projectOnlyEntries(session));
			Files.writeString(rollout, Files.readString(rollout).replace(known, unknown));
			session.transcript(rollout);
			session.runs(CodexParentSession.codexReporting("0.172.0"));

			requireThat(String.join("\n", session.readWideWrites("exec", "summarize").problems()), "problems").
				contains(rollout.toString());
		}
	}

	/**
	 * Verifies that a rollout entry that Codex records as {@code "access":"deny"}, for a profile path set to
	 * {@code none}, keeps the commands from reading and writing that path.
	 */
	@Test
	public void rolloutDenialApplies() throws IOException, PolicyRefusal
	{
		// Requirement: R-I11
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			CodexParentSession session = new CodexParentSession(cleanup.add(Files.createTempDirectory("codex-policy")));
			configureExtraRoot(session);
			Path secret = session.folder("project/secret");
			session.transcript(writeRollout(session, CodexParentSession.SESSION_ID, CodexParentSession.SESSION_ID,
				projectOnlyEntries(session) + """
					,
					{"path":{"type":"path","path":%s},"access":"deny"}""".formatted(json(secret))));

			ParentPolicy policy = session.read("exec", "summarize");

			requireThat(policy.readDenials(), "readDenials").contains(secret);
			requireThat(policy.writeDenials(), "writeDenials").contains(secret);
		}
	}

	/**
	 * Verifies that a rollout entry of a kind that the reader does not know is refused.
	 */
	@Test(expectedExceptions = PolicyRefusal.class, expectedExceptionsMessageRegExp = ".*home_directory.*")
	public void rolloutUnknownKindRefused() throws IOException, PolicyRefusal
	{
		// Requirement: R-I11
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			CodexParentSession session = new CodexParentSession(cleanup.add(Files.createTempDirectory("codex-policy")));
			configureExtraRoot(session);
			String entries = """
				{"path":{"type":"special","value":{"kind":"root"}},"access":"read"},
				{"path":{"type":"special","value":{"kind":"home_directory"}},"access":"write"}""";
			session.transcript(writeRollout(session, CodexParentSession.SESSION_ID, CodexParentSession.SESSION_ID,
				entries));

			// A launch without a sandbox lets CAT run the program and learn that the version is the scanned one
			session.read("--sandbox", "danger-full-access", "exec", "summarize");
		}
	}

	/**
	 * Verifies that in a session of an unscanned version a read entry of a kind of special path that the reader does
	 * not know is left out, and that the notice names the kind.
	 */
	@Test
	public void unknownReadKindIsNoted() throws IOException, PolicyRefusal
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			CodexParentSession session = new CodexParentSession(cleanup.add(Files.createTempDirectory("codex-policy")));
			configureExtraRoot(session);
			session.transcript(writeRollout(session, CodexParentSession.SESSION_ID, CodexParentSession.SESSION_ID,
				projectOnlyEntries(session) + """
					,
					{"path":{"type":"special","value":{"kind":"home_directory"}},"access":"read"}"""));

			session.runs(CodexParentSession.codexReporting("0.172.0"));
			ParentPolicy policy = session.read("exec", "summarize");

			requireThat(policy.writeRoots(), "writeRoots").contains(session.project());
			requireThat(session.versionNotice("exec", "summarize"), "notice").contains("\"home_directory\"");
		}
	}

	/**
	 * Verifies that a turn whose network state the reader does not know refuses a session of the scanned version, and
	 * that at an unscanned version, whose notice names the state, the commands write what the record lets them write.
	 */
	@Test
	public void unknownNetworkStateFollowsVersion() throws IOException, PolicyRefusal
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			CodexParentSession session = new CodexParentSession(cleanup.add(Files.createTempDirectory("codex-policy")));
			configureExtraRoot(session);
			Path rollout = writeRollout(session, CodexParentSession.SESSION_ID, CodexParentSession.SESSION_ID,
				projectOnlyEntries(session));
			Files.writeString(rollout, Files.readString(rollout).replace("\"network\":\"enabled\"",
				"\"network\":\"filtered\""));
			session.transcript(rollout);

			// A launch without a sandbox lets CAT run the program and learn that the version is the scanned one
			requireThat(refusal(session, "--sandbox", "danger-full-access", "exec", "summarize"), "refusal").
				contains("\"filtered\"");

			session.runs(CodexParentSession.codexReporting("0.172.0"));

			requireThat(session.read("exec", "summarize").writeRoots(), "writeRoots").
				isEqualTo(List.of(session.project()));
			requireThat(session.versionNotice("exec", "summarize"), "notice").contains("\"filtered\"");
		}
	}

	/**
	 * Returns records of a turn's sandbox whose type the reader does not know, with launches that do and do not let
	 * commands write.
	 *
	 * @return the value to replace in the record, its replacement, what the refusal names, and the launch's sandbox
	 *         mode
	 */
	@DataProvider
	public Object[][] unknownSandboxTypes()
	{
		String[][] forms =
		{
			{"\"type\":\"managed\"", "\"type\":\"hosted\"", "\"hosted\""},
			{"\"type\":\"restricted\"", "\"type\":\"virtual\"", "\"virtual\""},
			{"\"permission_profile\":", "\"moved_profile\":", "permission_profile type \"\""}
		};
		List<Object[]> cases = new ArrayList<>();
		for (String[] form : forms)
		{
			for (String mode : new String[]{"danger-full-access", "workspace-write"})
				cases.add(new Object[]{form[0], form[1], form[2], mode});
		}
		return cases.toArray(Object[][]::new);
	}

	/**
	 * Verifies that a turn record whose sandbox type the reader does not know refuses the session and names the type,
	 * and that CAT does not run the session's program.
	 *
	 * @param known   the text of the record to replace
	 * @param unknown the replacement
	 * @param named   what the refusal names
	 * @param mode    the sandbox mode that the launch selects
	 */
	@Test(dataProvider = "unknownSandboxTypes")
	public void unknownSandboxTypeRefused(String known, String unknown, String named, String mode) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			CodexParentSession session = new CodexParentSession(cleanup.add(Files.createTempDirectory("codex-policy")));
			session.write("home/.codex/config.toml", "[sandbox_workspace_write]\nnetwork_access = true\n");
			Path rollout = writeRollout(session, CodexParentSession.SESSION_ID, CodexParentSession.SESSION_ID,
				projectOnlyEntries(session));
			Files.writeString(rollout, Files.readString(rollout).replace(known, unknown));
			session.transcript(rollout);
			AtomicBoolean ran = new AtomicBoolean();
			session.runs(command ->
			{
				ran.set(true);
				return CodexParentSession.codexReporting("0.172.0").run(command);
			});

			requireThat(refusal(session, "--sandbox", mode, "exec", "summarize"), "refusal").contains(named);
			requireThat(ran.get(), "ran").isFalse();
		}
	}

	/**
	 * Verifies that a turn record that comes to hold a sandbox type that the reader does not know, after CAT learned
	 * that the session's version is not scanned, refuses the session and names the type.
	 */
	@Test
	public void unknownSandboxTypeOfUnscannedRefused() throws IOException, PolicyRefusal
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			CodexParentSession session = new CodexParentSession(cleanup.add(Files.createTempDirectory("codex-policy")));
			configureExtraRoot(session);
			session.runs(CodexParentSession.codexReporting("0.172.0"));
			CodexPolicyReader reader = session.reader();
			reader.read(session.session("exec", "summarize"), Optional.empty());
			Path rollout = writeRollout(session, CodexParentSession.SESSION_ID, CodexParentSession.SESSION_ID,
				projectOnlyEntries(session));
			Files.writeString(rollout, Files.readString(rollout).replace("\"type\":\"managed\"", "\"type\":\"hosted\""));
			session.transcript(rollout);

			try
			{
				ParentPolicy policy = reader.read(session.session("exec", "summarize"), Optional.empty());
				throw new AssertionError("CAT read the policy " + policy);
			}
			catch (PolicyRefusal e)
			{
				requireThat(e.reason(), "reason").contains("\"hosted\"").
					doesNotContain("cannot tell which version of Codex");
			}
		}
	}

	/**
	 * Returns deny entries of a turn whose path the reader cannot read.
	 *
	 * @return the entry, the record's field of workspace roots, or an empty string for the project's, and what the
	 *         notice names
	 */
	@DataProvider
	public Object[][] unreadableDenials()
	{
		String underRoots = "{\"path\":{\"type\":\"special\",\"value\":{\"kind\":\"project_roots\"," +
			"\"subpath\":\".env\"}},\"access\":\"deny\"}";
		return new Object[][]
		{
			{"{\"path\":{\"type\":\"file_id\"},\"access\":\"deny\"}", "", "file_id"},
			{"{\"path\":{\"type\":\"path\",\"path\":\"keys\"},\"access\":\"deny\"}", "", "keys"},
			{"{\"path\":{\"type\":\"glob_pattern\",\"pattern\":\"*.pem\"},\"access\":\"deny\"}", "", "*.pem"},
			{"{\"path\":{\"type\":\"special\",\"value\":{\"kind\":\"vault\"}},\"access\":\"deny\"}", "", "vault"},
			{"{\"path\":{\"type\":\"special\",\"value\":{\"kind\":\"project_roots\",\"subpath\":" +
				"{\"name\":\".env\"}}},\"access\":\"deny\"}", "", "subpath"},
			{underRoots, "\"workspace_roots\":[\"work\"]", "work"},
			{"{\"path\":{\"type\":\"glob_pattern\",\"pattern\":\":project_roots/*.pem\"},\"access\":\"deny\"}",
				"\"workspace_roots\":[\"work\"]", "work"},
			{underRoots, "\"workspace_roots\":\"work\"", "workspace_roots"},
			{underRoots, "\"moved_roots\":[\"work\"]", "workspace_roots"}
		};
	}

	/**
	 * Verifies that a turn which denies a path that the reader cannot read lets the commands of an unscanned version
	 * neither read nor write anything, since any grant could contain that path.
	 *
	 * @param entry          the deny entry
	 * @param workspaceRoots the record's field of workspace roots, or an empty string for the project's
	 * @param named          what the notice names
	 */
	@Test(dataProvider = "unreadableDenials")
	public void unreadableDenialWithholdsEverything(String entry, String workspaceRoots, String named)
		throws IOException, PolicyRefusal
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			CodexParentSession session = new CodexParentSession(cleanup.add(Files.createTempDirectory("codex-policy")));
			configureExtraRoot(session);
			Path rollout = writeRollout(session, CodexParentSession.SESSION_ID, CodexParentSession.SESSION_ID,
				projectOnlyEntries(session) + "," + entry);
			if (!workspaceRoots.isEmpty())
			{
				Files.writeString(rollout, Files.readString(rollout).replace("\"workspace_roots\":[" +
					json(session.project()) + "]", workspaceRoots));
			}
			session.transcript(rollout);
			session.runs(CodexParentSession.codexReporting("0.172.0"));

			ParentPolicy policy = session.read("exec", "summarize");

			requireThat(session.childMayWrite(policy, session.project()), "childMayWrite").isFalse();
			requireThat(policy.readDenials(), "readDenials").contains(session.project().getRoot());
			requireThat(policy.readReallowances(), "readReallowances").isEmpty();
			requireThat(session.versionNotice("exec", "summarize"), "notice").contains(named);
		}
	}

	/**
	 * Verifies that a turn with a read entry whose path the reader cannot read lets the commands of an unscanned
	 * version write nothing, since the entry could protect a folder that they write, and read what the turn's other
	 * entries let them read.
	 */
	@Test
	public void unreadableReadWithholdsWrites() throws IOException, PolicyRefusal
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			CodexParentSession session = new CodexParentSession(cleanup.add(Files.createTempDirectory("codex-policy")));
			configureExtraRoot(session);
			session.transcript(writeRollout(session, CodexParentSession.SESSION_ID, CodexParentSession.SESSION_ID,
				projectOnlyEntries(session) + """
					,
					{"path":{"type":"path","path":"keys"},"access":"read"}"""));
			session.runs(CodexParentSession.codexReporting("0.172.0"));

			ParentPolicy policy = session.read("exec", "summarize");

			requireThat(session.childMayWrite(policy, session.project()), "childMayWrite").isFalse();
			requireThat(policy.readDenials(), "readDenials").isEmpty();
		}
	}

	/**
	 * Returns entries of a turn after which its commands may write folders that the reader cannot name, each for a
	 * session that Codex's own process runs and for one that its shared background server runs.
	 *
	 * @return the entry, with {@code %s} for a path in the project, what the refusal names, and {@code true} for the
	 *         shared server
	 */
	@DataProvider
	public Object[][] entriesThatMayWriteMore()
	{
		String[][] entries =
		{
			{"{\"path\":{\"type\":\"path\",\"path\":%s},\"access\":\"append\"}", "append"},
			{"{\"path\":{\"type\":\"file_id\"},\"access\":\"write\"}", "file_id"},
			{"{\"path\":{\"type\":\"path\",\"path\":\"out\"},\"access\":\"write\"}", "out"},
			{"{\"path\":{\"type\":\"special\",\"value\":{\"kind\":\"project_roots\"," +
				"\"subpath\":{\"name\":\"out\"}}},\"access\":\"write\"}", "subpath"},
			{"{\"path\":{\"type\":\"special\",\"value\":{\"kind\":\"home_directory\"}},\"access\":\"write\"}",
				"home_directory"}
		};
		List<Object[]> cases = new ArrayList<>();
		for (String[] entry : entries)
		{
			cases.add(new Object[]{entry[0], entry[1], false});
			cases.add(new Object[]{entry[0], entry[1], true});
		}
		return cases.toArray(Object[][]::new);
	}

	/**
	 * Verifies that a turn of an unscanned version with such an entry refuses the session, because its commands may
	 * change the files that CAT reads the policy from: the refusal says so where CAT learned the version before the
	 * entry appeared, and names the entry, without CAT running the session's program, where it did not.
	 *
	 * @param entry        the entry
	 * @param named        what the refusal names
	 * @param sharedServer {@code true} if Codex's shared background server runs the session
	 */
	@Test(dataProvider = "entriesThatMayWriteMore")
	public void mayWriteMoreTurnRefused(String entry, String named, boolean sharedServer)
		throws IOException, PolicyRefusal
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			CodexParentSession session = new CodexParentSession(cleanup.add(Files.createTempDirectory("codex-policy")));
			configureExtraRoot(session);
			Path secret = session.folder("project/secret");
			String[] arguments = {"exec", "summarize"};
			if (sharedServer)
				arguments = sharedServer();
			session.transcript(writeRollout(session, CodexParentSession.SESSION_ID, CodexParentSession.SESSION_ID,
				projectOnlyEntries(session)));
			AtomicBoolean ran = new AtomicBoolean();
			session.runs(command ->
			{
				ran.set(true);
				return CodexParentSession.codexReporting("0.172.0").run(command);
			});
			CodexPolicyReader reader = session.reader();
			reader.readForCommand(session.session(arguments), Optional.empty());
			writeRollout(session, CodexParentSession.SESSION_ID, CodexParentSession.SESSION_ID,
				projectOnlyEntries(session) + "," + entry.formatted(json(secret)));

			requireThat(commandRefusal(reader, session, arguments), "learned").
				contains("cannot read all of what the session's sandbox lets its commands write");
			ran.set(false);
			requireThat(commandRefusal(session.reader(), session, arguments), "unlearned").contains(named);
			requireThat(ran.get(), "ran").isFalse();
		}
	}

	/**
	 * Returns the refusal of a command of a session, which the test expects.
	 *
	 * @param reader    the reader of the session's policy
	 * @param session   the session
	 * @param arguments the arguments of the session's Codex process
	 * @return the refusal's reason
	 * @throws IOException if a file cannot be read
	 */
	private static String commandRefusal(CodexPolicyReader reader, CodexParentSession session, String[] arguments)
		throws IOException
	{
		try
		{
			ParentPolicy policy = reader.readForCommand(session.session(arguments), Optional.empty());
			throw new AssertionError("CAT read the policy " + policy);
		}
		catch (PolicyRefusal e)
		{
			return e.reason();
		}
	}

	/**
	 * Verifies that a turn whose network state the reader does not know leaves the network off where the
	 * configuration turns it off.
	 */
	@Test(expectedExceptions = PolicyRefusal.class, expectedExceptionsMessageRegExp = ".*network access off.*")
	public void unknownNetworkStateDoesNotWiden() throws IOException, PolicyRefusal
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			CodexParentSession session = new CodexParentSession(cleanup.add(Files.createTempDirectory("codex-policy")));
			session.write("home/.codex/config.toml", """
				sandbox_mode = "workspace-write"
				""");
			Path rollout = writeRollout(session, CodexParentSession.SESSION_ID, CodexParentSession.SESSION_ID,
				projectOnlyEntries(session));
			Files.writeString(rollout, Files.readString(rollout).replace("\"network\":\"enabled\"",
				"\"network\":\"filtered\""));
			session.transcript(rollout);
			session.runs(CodexParentSession.codexReporting("0.172.0"));

			session.read("exec", "summarize");
		}
	}

	/**
	 * Verifies that a subagent thread of a shared background server's session, whose main rollout records a turn with
	 * a sandbox type that the reader does not know, is refused.
	 */
	@Test(expectedExceptions = PolicyRefusal.class, expectedExceptionsMessageRegExp = ".*\"hosted\".*")
	public void sharedServerUnknownMainTypeRefused() throws IOException, PolicyRefusal
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			CodexParentSession session = new CodexParentSession(cleanup.add(Files.createTempDirectory("codex-policy")));
			Path main = writeRollout(session, CodexParentSession.SESSION_ID, CodexParentSession.SESSION_ID,
				projectOnlyEntries(session));
			Files.writeString(main, Files.readString(main).replace("\"type\":\"managed\"", "\"type\":\"hosted\""));
			session.transcript(main);
			writeRollout(session, SUBAGENT_THREAD, CodexParentSession.SESSION_ID, projectOnlyEntries(session));
			session.runs(CodexParentSession.codexReporting("0.172.0"));

			session.readForCommand(Optional.of(SUBAGENT_THREAD), sharedServer());
		}
	}

	/**
	 * Verifies that a session that the shared background server runs, whose latest turn records a network state that
	 * the reader does not know, is refused at an unscanned version too, because nothing else gives its sandbox.
	 */
	@Test(expectedExceptions = PolicyRefusal.class,
		expectedExceptionsMessageRegExp = ".*records no turn policy that CAT can read.*")
	public void sharedServerWithoutReadableTurnRefused() throws IOException, PolicyRefusal
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			CodexParentSession session = new CodexParentSession(cleanup.add(Files.createTempDirectory("codex-policy")));
			Path rollout = writeRollout(session, CodexParentSession.SESSION_ID, CodexParentSession.SESSION_ID,
				projectOnlyEntries(session));
			session.transcript(rollout);
			session.runs(CodexParentSession.codexReporting("0.172.0"));
			CodexPolicyReader reader = session.reader();
			// The first reading learns the version while the sandbox that the rollout records can be read
			reader.readForCommand(session.session(sharedServer()), Optional.empty());
			Files.writeString(rollout, Files.readString(rollout).replace("\"network\":\"enabled\"",
				"\"network\":\"filtered\""));

			reader.readForCommand(session.session(sharedServer()), Optional.empty());
		}
	}

	/**
	 * Returns entries of a turn whose path the reader cannot read.
	 *
	 * @return the entry
	 */
	@DataProvider
	public Object[][] unreadableEntries()
	{
		return new Object[][]
		{
			{"{\"path\":{\"type\":\"file_id\"},\"access\":\"deny\"}"},
			{"{\"path\":{\"type\":\"path\",\"path\":\"keys\"},\"access\":\"read\"}"}
		};
	}

	/**
	 * Verifies that an entry whose path the reader cannot read hides no write of the turn's other entries from the
	 * trust check of the Codex program: a session whose entries let the commands write its rollout is refused, since
	 * CAT then does not run Codex and refuses what it does not know.
	 *
	 * @param entry the entry
	 */
	@Test(dataProvider = "unreadableEntries", expectedExceptions = PolicyRefusal.class,
		expectedExceptionsMessageRegExp = ".*cannot tell which version of Codex runs this session.*")
	public void unreadableEntryKeepsTrustCheck(String entry) throws IOException, PolicyRefusal
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			CodexParentSession session = new CodexParentSession(cleanup.add(Files.createTempDirectory("codex-policy")));
			// The configured sandbox writes nothing, so only the turn's record lets the commands write the rollout
			session.write("home/.codex/config.toml", """
				default_permissions = "p"
				[permissions.p]
				extends = ":read-only"
				[permissions.p.network]
				enabled = true
				""");
			session.transcript(session.write("project/rollout.jsonl",
				turnContext(session, projectOnlyEntries(session) + "," + entry)));
			session.runs(CodexParentSession.codexReporting("0.172.0"));

			session.read("exec", "summarize");
		}
	}

	/**
	 * Verifies that a Windows session of Codex's shared background server that is denied a read gets no sandbox
	 * selection while its commands may write a configuration file that decides it, which the reading of its policy,
	 * from rollouts alone, does not check.
	 *
	 * @throws IOException   if a file cannot be written
	 * @throws PolicyRefusal if the reader refuses, as the test expects
	 */
	@Test(expectedExceptions = PolicyRefusal.class,
		expectedExceptionsMessageRegExp = ".*lets its commands write .*config\\.toml.*")
	public void sharedServerRefusesWritableConfig() throws IOException, PolicyRefusal
	{
		// Requirement: R-I42, R-I49
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			CodexParentSession session = new CodexParentSession(cleanup.add(Files.createTempDirectory("codex-policy")));
			session.onWindows((key, name) -> Optional.empty());
			session.write("home/.codex/config.toml", """
				[windows]
				sandbox = "elevated"
				""");
			String entries = """
				{"path":{"type":"special","value":{"kind":"root"}},"access":"read"},
				{"path":{"type":"path","path":%s},"access":"write"},
				{"path":{"type":"path","path":%s},"access":"deny"}""".formatted(json(session.codexHome()),
				json(session.folder("project/secret")));
			session.transcript(session.write("project/rollout.jsonl", turnContext(session, entries)));

			session.readSandboxSelection(sharedServer());
		}
	}

	/**
	 * Verifies that a rollout that the session's commands may write is refused.
	 */
	@Test(expectedExceptions = PolicyRefusal.class, expectedExceptionsMessageRegExp = ".*lets its commands write.*")
	public void rolloutInsideWritesRefused() throws IOException, PolicyRefusal
	{
		// Requirement: R-I11
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			CodexParentSession session = new CodexParentSession(cleanup.add(Files.createTempDirectory("codex-policy")));
			configureExtraRoot(session);
			Path rollout = session.write("project/rollout.jsonl", turnContext(session, projectOnlyEntries(session)));
			session.transcript(rollout);

			session.read("exec", "summarize");
		}
	}

	/**
	 * Verifies that the narrower policy of the subagent thread that asks applies.
	 */
	@Test
	public void subagentNarrowerApplies() throws IOException, PolicyRefusal
	{
		// Requirement: R-I11
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			CodexParentSession session = new CodexParentSession(cleanup.add(Files.createTempDirectory("codex-policy")));
			Path extra = configureExtraRoot(session);
			writeRollout(session, SUBAGENT_THREAD, CodexParentSession.SESSION_ID, projectOnlyEntries(session));

			ParentPolicy policy = session.readThread(Optional.of(SUBAGENT_THREAD), "exec", "summarize");

			requireThat(policy.writeRoots(), "writeRoots").contains(session.project()).doesNotContain(extra);
		}
	}

	/**
	 * Verifies that a thread identifier that names another session's thread, or no thread, cannot widen the policy.
	 */
	@Test
	public void forgedThreadCannotWiden() throws IOException, PolicyRefusal
	{
		// Requirement: R-I11
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			CodexParentSession session = new CodexParentSession(cleanup.add(Files.createTempDirectory("codex-policy")));
			Path extra = configureExtraRoot(session);
			Path wider = session.folder("other/wider");
			session.transcript(writeRollout(session, CodexParentSession.SESSION_ID, CodexParentSession.SESSION_ID,
				projectOnlyEntries(session)));
			String widerEntries = projectOnlyEntries(session) + """
				,
				{"path":{"type":"path","path":%s},"access":"write"}""".formatted(json(wider));
			writeRollout(session, SUBAGENT_THREAD, "01a1a8f0-9999-7999-8999-999999999999", widerEntries);

			for (String threadId : new String[]{SUBAGENT_THREAD, "../../config", "01a1a8f0-0000-7000-8000-000000000000"})
			{
				ParentPolicy policy = session.readThread(Optional.of(threadId), "exec", "summarize");

				requireThat(policy.writeRoots(), "writeRoots").withContext(threadId, "threadId").
					doesNotContain(extra).doesNotContain(wider);
			}
		}
	}

	/**
	 * Verifies that a command of a session that Codex's shared background server runs, whose command line gives no
	 * session's sandbox, gets the latest turn policy that the session's rollout records.
	 */
	@Test
	public void sharedServerTakesRolloutPolicy() throws IOException, PolicyRefusal
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			CodexParentSession session = new CodexParentSession(cleanup.add(Files.createTempDirectory("codex-policy")));
			Path extra = configureExtraRoot(session);
			session.transcript(writeRollout(session, CodexParentSession.SESSION_ID, CodexParentSession.SESSION_ID,
				projectOnlyEntries(session)));

			ParentPolicy policy = session.readForCommand(Optional.empty(), sharedServer());

			requireThat(policy.sandboxed(), "sandboxed").isTrue();
			requireThat(policy.writeRoots(), "writeRoots").contains(session.project()).doesNotContain(extra);
		}
	}

	/**
	 * Verifies that a command of a shared background server's session whose rollout records no turn policy is
	 * refused, naming the rollout.
	 */
	@Test
	public void sharedServerWithoutTurnRefused() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			CodexParentSession session = new CodexParentSession(cleanup.add(Files.createTempDirectory("codex-policy")));
			configureExtraRoot(session);
			Path rollout = writeRollout(session, CodexParentSession.SESSION_ID, CodexParentSession.SESSION_ID,
				projectOnlyEntries(session));
			String meta = Files.readAllLines(rollout).getFirst();
			Files.writeString(rollout, meta + "\n");
			session.transcript(rollout);

			try
			{
				session.readForCommand(Optional.empty(), sharedServer());
				throw new AssertionError("The session was not refused");
			}
			catch (PolicyRefusal e)
			{
				requireThat(e.reason(), "reason").contains("shared background server").contains(rollout.toString()).
					contains("records no turn policy");
			}
		}
	}

	/**
	 * Verifies that a command of a subagent thread of a shared background server's session gets the policy that the
	 * thread's rollout records, narrowed by the session's.
	 */
	@Test
	public void sharedServerThreadTakesItsRolloutPolicy() throws IOException, PolicyRefusal
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			CodexParentSession session = new CodexParentSession(cleanup.add(Files.createTempDirectory("codex-policy")));
			Path extra = configureExtraRoot(session);
			session.transcript(writeRollout(session, CodexParentSession.SESSION_ID, CodexParentSession.SESSION_ID,
				projectOnlyEntries(session) + """
					,
					{"path":{"type":"path","path":%s},"access":"write"}""".formatted(json(extra))));
			writeRollout(session, SUBAGENT_THREAD, CodexParentSession.SESSION_ID, projectOnlyEntries(session));

			ParentPolicy main = session.readForCommand(Optional.empty(), sharedServer());
			ParentPolicy thread = session.readForCommand(Optional.of(SUBAGENT_THREAD), sharedServer());

			requireThat(main.writeRoots(), "mainWriteRoots").contains(extra);
			requireThat(thread.writeRoots(), "threadWriteRoots").contains(session.project()).doesNotContain(extra);
		}
	}

	/**
	 * Verifies that a hook that the shared background server runs, which reads its session's policy when the session
	 * starts and before any turn, is still refused with the fix that names {@code --no-daemon}, while a command of a
	 * session that Codex's own command line describes reads the policy as a hook does.
	 */
	@Test
	public void hookOfSharedServerStillRefused() throws IOException, PolicyRefusal
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			CodexParentSession session = new CodexParentSession(cleanup.add(Files.createTempDirectory("codex-policy")));
			Path extra = configureExtraRoot(session);
			session.transcript(writeRollout(session, CodexParentSession.SESSION_ID, CodexParentSession.SESSION_ID,
				projectOnlyEntries(session)));

			try
			{
				session.read(sharedServer());
				throw new AssertionError("The hook was not refused");
			}
			catch (PolicyRefusal e)
			{
				requireThat(e.fix(), "fix").contains("--no-daemon");
			}
			requireThat(session.readForCommand(Optional.empty(), "exec", "summarize"), "policy").
				isEqualTo(session.read("exec", "summarize"));
			requireThat(session.read("exec", "summarize").writeRoots(), "writeRoots").doesNotContain(extra);
		}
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

	/**
	 * Configures the session to write the project and another folder, with network access.
	 *
	 * @param session the session
	 * @return the other folder
	 * @throws IOException if a file cannot be written
	 */
	private static Path configureExtraRoot(CodexParentSession session) throws IOException
	{
		Path extra = session.folder("other/extra");
		session.write("home/.codex/config.toml", """
			sandbox_mode = "workspace-write"
			[sandbox_workspace_write]
			network_access = true
			writable_roots = [%s]
			""".formatted(toml(extra)));
		return extra;
	}

	/**
	 * Returns the {@code permission_profile} entries of a turn that may read everything and write the project.
	 *
	 * @param session the session
	 * @return the entries, as JSON array elements
	 */
	private static String projectOnlyEntries(CodexParentSession session)
	{
		return """
			{"path":{"type":"special","value":{"kind":"root"}},"access":"read"},
			{"path":{"type":"path","path":%s},"access":"write"}""".formatted(json(session.project()));
	}

	/**
	 * Writes a thread's rollout in Codex's home.
	 *
	 * @param session   the session
	 * @param threadId  the thread
	 * @param sessionId the session that the rollout's {@code session_meta} names
	 * @param entries   the {@code permission_profile} entries of the rollout's turn, as JSON array elements
	 * @return the rollout
	 * @throws IOException if the file cannot be written
	 */
	private static Path writeRollout(CodexParentSession session, String threadId, String sessionId, String entries)
		throws IOException
	{
		String meta = """
			{"timestamp":"2026-11-05T12:00:00.000Z","type":"session_meta","payload":{"session_id":"%s","id":"%s",\
			"cwd":%s,"originator":"codex_exec","cli_version":"0.160.0","source":"exec"}}
			""".formatted(sessionId, threadId, json(session.project()));
		Path folder = Files.createDirectories(session.codexHome().resolve("sessions/2026/11/05"));
		return Files.writeString(folder.resolve("rollout-2026-11-05T12-00-00-" + threadId + ".jsonl"),
			meta + turnContext(session, entries));
	}

	/**
	 * Returns a rollout's {@code turn_context} record.
	 *
	 * @param session the session
	 * @param entries the {@code permission_profile} entries, as JSON array elements
	 * @return the record and its line terminator
	 */
	private static String turnContext(CodexParentSession session, String entries)
	{
		return """
			{"timestamp":"2026-11-05T12:00:01.000Z","type":"turn_context","payload":{"turn_id":"t1","cwd":%s,\
			"workspace_roots":[%s],"approval_policy":"never","sandbox_policy":{"type":"workspace-write",\
			"network_access":true,"exclude_tmpdir_env_var":false,"exclude_slash_tmp":false},\
			"permission_profile":{"type":"managed","file_system":{"type":"restricted","entries":[%s]},\
			"network":"enabled"},"model":"gpt-6.1-sol"}}
			""".formatted(json(session.project()), json(session.project()), entries.replace("\n", ""));
	}

	/**
	 * Returns the arguments with which Codex starts its shared background server.
	 *
	 * @return a new array of the arguments
	 */
	private static String[] sharedServer()
	{
		return SHARED_SERVER.toArray(String[]::new);
	}

	/**
	 * Returns a path as a JSON string.
	 *
	 * @param path a path
	 * @return the string
	 */
	private static String json(Path path)
	{
		return "\"" + path.toString().replace("\\", "\\\\") + "\"";
	}
}
