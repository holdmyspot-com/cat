package com.holdmyspot.cat.codex.runner.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.codex.policy.test.CodexParentSession;
import com.holdmyspot.cat.codex.layout.CodexSystemFolder;
import com.holdmyspot.cat.codex.policy.CodexPolicyReader;
import com.holdmyspot.cat.codex.policy.CodexSystemFiles;
import com.holdmyspot.cat.codex.policy.CodexSession;
import com.holdmyspot.cat.codex.runner.CodexServedSession;
import com.holdmyspot.cat.codex.runner.TomlStrings;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.SessionDirectory;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.runner.SandboxProbes;
import com.holdmyspot.cat.common.runner.contract.test.ParentPolicySourceContract;
import com.holdmyspot.cat.common.runner.launcher.ChildBound;
import com.holdmyspot.cat.common.runner.launcher.CommandProbe;
import com.holdmyspot.cat.common.runner.launcher.ParentPolicySource;
import com.holdmyspot.cat.common.runner.launcher.ProcessIdentity;
import com.holdmyspot.cat.common.runner.policy.HarnessProcesses;
import com.holdmyspot.cat.common.runner.policy.HostAccess;
import com.holdmyspot.cat.common.runner.policy.ParentPolicy;
import com.holdmyspot.cat.common.runner.policy.PolicyRefusal;
import com.holdmyspot.cat.common.runner.policy.ProcessDescription;
import com.holdmyspot.cat.common.runner.policy.SessionRefusedException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Supplier;
import java.util.stream.Stream;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;
import tools.jackson.dataformat.toml.TomlMapper;

/**
 * Tests the sandbox policy that the Codex request server serves its session with: the policy that the command line
 * of the session's Codex process and the session's configuration give, narrowed by the policy that Codex
 * records for the subagent thread that asks.
 * <p>
 * The rollout records follow those of Codex 0.160.0 ({@code codex exec}, Linux), with the instructions left out. The
 * {@link ParentPolicySource} contract runs against the same source, over the session's configuration and a stand-in
 * for the Codex process.
 */
public final class CodexServerPolicyTest extends ParentPolicySourceContract
{
	private static final long CODEX_PID = 5151;
	private static final String CODEX_START = "0f1e2d3c4b5a69788796a5b4c3d2e1f0t6000000";
	/**
	 * The session that the server serves, which is also the identifier of its main thread.
	 */
	private static final String SESSION_ID = "01a1a8eb-3d83-7d73-b243-c636c2041ee1";
	/**
	 * A subagent thread.
	 */
	private static final String SUBAGENT_THREAD = "01a1a8f0-1111-7222-8333-444455556666";

	/**
	 * Creates the test.
	 */
	public CodexServerPolicyTest()
	{
	}

	@Override
	protected String harnessName()
	{
		return "Codex";
	}

	@Override
	protected String quoted(String value)
	{
		return "\"" + TomlStrings.escape(value) + "\"";
	}

	@Override
	protected boolean followsWidenedSettings()
	{
		return true;
	}

	@Override
	protected Session session() throws IOException
	{
		return new CodexContractSession();
	}

	/**
	 * Verifies that the server reads the policy of the session that it serves, from the command line of the
	 * session's Codex process.
	 *
	 * @throws IOException   if the fixture cannot be created
	 * @throws PolicyRefusal if the policy is refused
	 */
	@Test
	public void readsPolicyOfRecordedSession() throws IOException, PolicyRefusal
	{
		// Requirement: R-I11
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup.add(Files.createTempDirectory("codex-server-policy")));
			ParentPolicySource source = fixture.source(Optional.of(CODEX_START));

			ParentPolicy policy = source.read(Optional.empty());

			requireThat(source.harnessName(), "harnessName").isEqualTo("Codex");
			requireThat(policy.sandboxed(), "sandboxed").isTrue();
			requireThat(policy.writeRoots(), "writeRoots").contains(fixture.project);
			requireThat(policy.hosts(), "hosts").isEqualTo(HostAccess.ALL);

			Path extra = Files.createDirectory(fixture.project.resolveSibling("live-extra"));
			ParentPolicySource liveSource = fixture.source(() -> Optional.of(CODEX_START),
				List.of("--add-dir", extra.toString()));
			ParentPolicy livePolicy = liveSource.read(Optional.empty());

			requireThat(livePolicy.writeRoots(), "liveWriteRoots").contains(extra);
			requireThat(livePolicy.writeRoots(), "liveWriteRoots").contains(fixture.project);
		}
	}

	/**
	 * Verifies that the notice of a session that a version of Codex that CAT has not scanned runs names the version
	 * and the option that no fact covers, and that a session of the scanned version has no notice.
	 *
	 * @throws IOException   if the fixture cannot be created
	 * @throws PolicyRefusal if the policy is refused
	 */
	@Test
	public void noticeNamesUnscannedVersion() throws IOException, PolicyRefusal
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup.add(Files.createTempDirectory("codex-server-policy")));
			ParentPolicySource unscanned = fixture.source(() -> Optional.of(CODEX_START),
				List.of("--mystery-option"), "0.172.0");
			ParentPolicySource scanned = fixture.source(Optional.of(CODEX_START));

			requireThat(unscanned.read(Optional.empty()).writeRoots(), "writeRoots").contains(fixture.project);
			requireThat(unscanned.versionNotice().orElse(""), "unscanned").contains("Codex 0.172.0").
				contains("--mystery-option");
			requireThat(scanned.versionNotice(), "scanned").isEmpty();
		}
	}

	/**
	 * Verifies that a difference that a settings edit brings to a session of a version that CAT has not scanned, after
	 * the notice about the version, is told once, and that what the notice named is not told again.
	 *
	 * @throws IOException   if the fixture cannot be created
	 * @throws PolicyRefusal if the policy is refused
	 */
	@Test
	public void tellsLaterDifferenceOnce() throws IOException, PolicyRefusal
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup.add(Files.createTempDirectory("codex-server-policy")));
			ParentPolicySource source = fixture.source(() -> Optional.of(CODEX_START), List.of("--mystery-option"),
				"0.172.0");
			source.versionNotice();
			source.read(Optional.empty());
			requireThat(source.laterVersionDifferences(), "beforeEdit").isEmpty();

			fixture.unknownProfilePath();
			source.read(Optional.empty());
			List<String> told = source.laterVersionDifferences();
			source.read(Optional.empty());

			requireThat(told, "told").size().isEqualTo(1);
			requireThat(told.getFirst(), "message").contains("Codex 0.172.0").contains("the facts of 0.160.0").
				contains(":vault").doesNotContain("--mystery-option");
			requireThat(source.laterVersionDifferences(), "again").isEmpty();
		}
	}

	/**
	 * Verifies that the probe of the command that asks decides whether a Codex parent's sandbox confines it: each of
	 * three concurrent requests reads its own file in the probe folder under Codex's home, so that the one whose file
	 * holds its value, as a command that Codex ran outside its sandbox after an escalation approval creates it, gets
	 * a child without a sandbox, while the ones whose file is absent or holds another value get the sandbox that the
	 * configuration gives.
	 *
	 * @throws IOException          if the fixture cannot be created or the policy cannot be read
	 * @throws InterruptedException if the test is interrupted
	 * @throws ExecutionException   if a request cannot be taken
	 */
	@Test
	public void probeDecidesCodexSandbox() throws IOException, InterruptedException, ExecutionException
	{
		// Requirement: R-I115
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup.add(Files.createTempDirectory("codex-server-policy")));
			Path requests = fixture.sessionDirectory();
			Path probes = SessionDirectory.sandboxProbes(fixture.home.resolve(".codex"), SESSION_ID);
			SandboxProbes.recreate(probes);
			JsonMapper json = JsonMapper.builder().build();
			Map<String, ObjectNode> manifests = new LinkedHashMap<>();
			for (String name : List.of("present", "mismatched", "absent"))
			{
				ObjectNode manifest = json.createObjectNode();
				SandboxProbes.stamp(manifest, requests, name, false, json);
				manifests.put(name, manifest);
			}
			Files.writeString(probes.resolve("mismatched"), "0".repeat(64));
			Files.delete(probes.resolve("absent"));

			Map<String, CommandProbe> outcomes = new LinkedHashMap<>();
			try (ExecutorService executor = Executors.newFixedThreadPool(manifests.size()))
			{
				Map<String, Future<CommandProbe>> taken = new LinkedHashMap<>();
				for (Map.Entry<String, ObjectNode> entry : manifests.entrySet())
				{
					Optional<String> value = SandboxProbes.value(entry.getValue());
					Callable<CommandProbe> take = () -> SandboxProbes.take(probes, entry.getKey(), value);
					taken.put(entry.getKey(), executor.submit(take));
				}
				for (Map.Entry<String, Future<CommandProbe>> entry : taken.entrySet())
					outcomes.put(entry.getKey(), entry.getValue().get());
			}
			requireThat(outcomes.get("present").written(), "presentWritten").isTrue();
			requireThat(outcomes.get("mismatched").written(), "mismatchedWritten").isFalse();
			requireThat(outcomes.get("absent").written(), "absentWritten").isFalse();
			try (Stream<Path> left = Files.list(probes))
			{
				requireThat(left.toList(), "left").isEmpty();
			}

			ChildBound bound = new ChildBound(fixture.source(Optional.of(CODEX_START)));
			requireThat(bound.parentPolicy(Optional.empty(), Optional.of(outcomes.get("present"))), "present").
				isEqualTo(ParentPolicy.UNSANDBOXED);
			for (String name : List.of("mismatched", "absent"))
			{
				ParentPolicy policy = bound.parentPolicy(Optional.empty(), Optional.of(outcomes.get(name)));
				requireThat(policy.sandboxed(), "sandboxed").withContext(name, "name").isTrue();
				requireThat(policy.writeRoots(), "writeRoots").withContext(name, "name").contains(fixture.project);
			}
		}
	}

	/**
	 * Verifies that a written probe file proves nothing where the configuration lets the parent's commands write the
	 * probe folder, as {@code writable_roots} that names CAT's plugin data folder in Codex's home does, so that the
	 * configuration decides.
	 *
	 * @throws IOException if the fixture cannot be created or the policy cannot be read
	 */
	@Test
	public void probeFolderGrantLeavesSandboxToReader() throws IOException
	{
		// Requirement: R-I115
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup.add(Files.createTempDirectory("codex-server-policy")));
			fixture.writableRoots(List.of(Files.createDirectories(fixture.home.resolve(".codex/plugins/data/cat-cat"))));
			Path probes = SessionDirectory.sandboxProbes(fixture.home.resolve(".codex"), SESSION_ID);
			ChildBound bound = new ChildBound(fixture.source(Optional.of(CODEX_START)));

			ParentPolicy policy = bound.parentPolicy(Optional.empty(), Optional.of(new CommandProbe(probes, true)));
			requireThat(policy.sandboxed(), "sandboxed").isTrue();
		}
	}

	/**
	 * Verifies that the Codex prompt optimizer, whose launcher runs outside Codex's sandbox, sends its requests without a
	 * probe, so that the configuration decides its trials' sandbox: a request that carries no value creates no file, and
	 * the server, which counts it as one whose file is absent, gives it the sandbox that the configuration gives, and no
	 * sandbox where the configuration gives none.
	 *
	 * @throws IOException if the fixture cannot be created or the policy cannot be read
	 */
	@Test
	public void codexOptimizerKeepsReader() throws IOException
	{
		// Requirement: R-I115
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup.add(Files.createTempDirectory("codex-server-policy")));
			Path requests = fixture.sessionDirectory();
			Path probes = SessionDirectory.sandboxProbes(fixture.home.resolve(".codex"), SESSION_ID);
			SandboxProbes.recreate(probes);
			JsonMapper json = JsonMapper.builder().build();
			ObjectNode manifest = json.createObjectNode();
			SandboxProbes.stamp(manifest, requests, "trial", true, json);
			requireThat(SandboxProbes.value(manifest), "value").isEmpty();
			requireThat(Files.exists(probes.resolve("trial")), "fileExists").isFalse();

			Optional<CommandProbe> probe = Optional.of(SandboxProbes.take(probes, "trial",
				SandboxProbes.value(manifest)));
			requireThat(probe.orElseThrow().written(), "written").isFalse();
			ChildBound bound = new ChildBound(fixture.source(Optional.of(CODEX_START)));
			requireThat(bound.sandboxRefusal(Optional.empty(), probe), "refusal").isEmpty();
			requireThat(bound.parentPolicy(Optional.empty(), probe).sandboxed(), "sandboxed").isTrue();

			Files.writeString(fixture.home.resolve(".codex/config.toml"), "sandbox_mode = \"danger-full-access\"\n");
			requireThat(bound.parentPolicy(Optional.empty(), probe), "fullAccess").isEqualTo(ParentPolicy.UNSANDBOXED);
			requireThat(bound.sandboxRefusal(Optional.empty(), probe), "fullAccessRefusal").isPresent();
		}
	}

	/**
	 * Verifies that a Windows session gets no new session while its commands could put another configuration file in
	 * the place of its trusted project's one, when only an earlier reading of its policy, which the server's bound
	 * still holds, denies a read.
	 *
	 * @throws IOException             if the fixture cannot be created
	 * @throws SessionRefusedException if the server refuses, as the test expects
	 */
	@Test(expectedExceptions = SessionRefusedException.class,
		expectedExceptionsMessageRegExp = "(?s).*so they could move [^\\n]*config\\.toml.*")
	public void snapshotDenialKeepsFilesChecked() throws IOException, SessionRefusedException
	{
		// Requirement: R-I42, R-I49
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup.add(Files.createTempDirectory("codex-server-policy")));
			fixture.onWindows();
			fixture.deniedRead();
			ChildBound bound = new ChildBound(fixture.source(Optional.of(CODEX_START))).
				snapshot(fixture.project.resolveSibling("codex-plugin"));
			fixture.writableTrustedProject();

			bound.sandboxRefusal(Optional.empty(), Optional.empty());
		}
	}

	/**
	 * Verifies that the server refuses to read a policy once the session's Codex process has ended, even
	 * when another process has taken its identifier.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void refusesReplacedProcess() throws IOException
	{
		// Requirement: R-I11
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup.add(Files.createTempDirectory("codex-server-policy")));
			String laterStart = "0f1e2d3c4b5a69788796a5b4c3d2e1f0t6006000";
			for (Optional<String> start : List.of(Optional.of(laterStart), Optional.<String>empty()))
			{
				ParentPolicySource source = fixture.source(start);
				try
				{
					ParentPolicy policy = source.read(Optional.empty());
					throw new AssertionError("The reading was not refused: " + policy);
				}
				catch (PolicyRefusal e)
				{
					requireThat(e.getMessage(), "refusal").contains(String.valueOf(CODEX_PID));
				}
			}
		}
	}

	/**
	 * Verifies that a launch that a subagent thread asks for, whose latest turn Codex records as read-only, gets a
	 * policy without the writes that the session's main thread may make.
	 *
	 * @throws IOException   if the fixture cannot be created
	 * @throws PolicyRefusal if the policy is refused
	 */
	@Test
	public void readOnlySubagentNarrowsPolicy() throws IOException, PolicyRefusal
	{
		// Requirement: R-I11
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup.add(Files.createTempDirectory("codex-server-policy")));
			fixture.readOnlyRollout(SUBAGENT_THREAD, SESSION_ID);
			ParentPolicySource source = fixture.source(Optional.of(CODEX_START));

			ParentPolicy policy = source.read(Optional.of(SUBAGENT_THREAD));

			requireThat(policy.sandboxed(), "sandboxed").isTrue();
			requireThat(policy.writeRoots(), "writeRoots").doesNotContain(fixture.project);
		}
	}

	/**
	 * Verifies that a launch that names a thread of another session gets the policy of the session that the server
	 * serves, even when that thread's latest turn is read-only.
	 *
	 * @throws IOException   if the fixture cannot be created
	 * @throws PolicyRefusal if the policy is refused
	 */
	@Test
	public void threadOfOtherSessionKeepsSessionPolicy() throws IOException, PolicyRefusal
	{
		// Requirement: R-I11
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup.add(Files.createTempDirectory("codex-server-policy")));
			fixture.readOnlyRollout(SUBAGENT_THREAD, "01a1a8f0-9999-7999-8999-999999999999");
			ParentPolicySource source = fixture.source(Optional.of(CODEX_START));

			ParentPolicy policy = source.read(Optional.of(SUBAGENT_THREAD));

			requireThat(policy.writeRoots(), "writeRoots").contains(fixture.project);
		}
	}

	/**
	 * Verifies that a launch that names a thread in a form that Codex never gives a thread gets the session's policy,
	 * even when a read-only rollout of the session carries that name.
	 *
	 * @throws IOException   if the fixture cannot be created
	 * @throws PolicyRefusal if the policy is refused
	 */
	@Test
	public void malformedThreadIsIgnored() throws IOException, PolicyRefusal
	{
		// Requirement: R-I11
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup.add(Files.createTempDirectory("codex-server-policy")));
			String malformed = "thread-a";
			fixture.readOnlyRollout(malformed, SESSION_ID);
			ParentPolicySource source = fixture.source(Optional.of(CODEX_START));

			ParentPolicy policy = source.read(Optional.of(malformed));

			requireThat(policy.writeRoots(), "writeRoots").contains(fixture.project);
		}
	}

	/**
	 * Supplies the writes and hosts that a child's sandbox lacks and the instruction that names the Codex settings
	 * which allow them.
	 *
	 * @return the missing writes, the missing hosts and the instruction
	 */
	@DataProvider
	public Object[][] grantInstructions()
	{
		String where = " in Codex's config.toml, where <profile> is the permissions profile that default_permissions " +
			"names";
		String legacy = "; a session that sets sandbox_mode instead lists the paths in " +
			"sandbox_workspace_write.writable_roots";
		Path m2 = Path.of("/data/m2");
		Path gradle = Path.of("/data/gradle");
		String quotedM2 = quoted(m2);
		String quotedGradle = quoted(gradle);
		return new Object[][]
			{
				{List.of(m2, gradle), Set.of("a.example.com", "b.example.com"),
					"add " + quotedM2 + " = \"write\" and " + quotedGradle + " = \"write\" under " +
						"[permissions.<profile>.filesystem] and \"a.example.com\" = \"allow\" and " +
						"\"b.example.com\" = \"allow\" under [permissions.<profile>.network.domains]" + where + legacy},
				{List.of(m2), Set.of(),
					"add " + quotedM2 + " = \"write\" under [permissions.<profile>.filesystem]" + where + legacy},
				{List.of(), Set.of("api.example.com"),
					"add \"api.example.com\" = \"allow\" under [permissions.<profile>.network.domains]" + where},
				{List.of(), Set.of("localhost"),
					"add \"localhost\" = \"allow\" under [permissions.<profile>.network.domains] and " +
						"allow_local_binding = true under [permissions.<profile>.network]" + where},
				{List.of(), Set.of("api.example.com", "localhost"),
					"add \"api.example.com\" = \"allow\" and \"localhost\" = \"allow\" under " +
						"[permissions.<profile>.network.domains] and allow_local_binding = true under " +
						"[permissions.<profile>.network]" + where}
			};
	}

	/**
	 * Verifies that the server tells the user which Codex settings to add a missing write and host to.
	 *
	 * @param writes   the paths that the session's sandbox lacks
	 * @param hosts    the hosts that the session's sandbox lacks
	 * @param expected the instruction
	 * @throws IOException if the fixture cannot be created
	 */
	@Test(dataProvider = "grantInstructions")
	public void namesSettingsThatAllowMissingAccess(List<Path> writes, Set<String> hosts, String expected)
		throws IOException
	{
		// Requirement: R-I11
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup.add(Files.createTempDirectory("codex-server-policy")));
			ParentPolicySource source = fixture.source(Optional.of(CODEX_START));

			requireThat(source.permissionEntries(writes, hosts), "entries").isEqualTo(expected);
		}
	}

	/**
	 * Returns a path as the TOML basic string that names it in the instruction, for a path whose only characters that
	 * TOML escapes are the separators of a Windows path.
	 *
	 * @param path a path
	 * @return the string, with its quotes
	 */
	private static String quoted(Path path)
	{
		return "\"" + path.toString().replace("\\", "\\\\") + "\"";
	}

	/**
	 * Supplies paths whose text is not a valid TOML basic string until it is escaped. A path may contain only the
	 * characters that its platform's file system accepts: Windows rejects {@code "} and control characters in a path
	 * and treats a backslash as a separator, whereas a POSIX path may contain all of them.
	 *
	 * @return the paths
	 */
	@DataProvider
	public Object[][] pathsThatTomlEscapes()
	{
		if (Platform.current().isWindows())
		{
			return new Object[][]
				{
					{Path.of("C:\\Users\\gili\\.m2\\repository")},
					{Path.of("C:\\data\\say 'hi'\\back\\slash")},
					{Path.of("C:\\data\\a#b=c[d]\\\177")}
				};
		}
		return new Object[][]
			{
				{Path.of("C:\\Users\\gili\\.m2\\repository")},
				{Path.of("/data/say \"hi\"/back\\slash")},
				{Path.of("/data/two\nlines\tand\ttabs\001\177")}
			};
	}

	/**
	 * Verifies that the instruction names a missing write as a TOML string that Codex reads back as the path, so a
	 * user who pastes it into config.toml gets a configuration that Codex accepts.
	 *
	 * @param write a path that the session's sandbox lacks
	 * @throws IOException if the fixture cannot be created
	 */
	@Test(dataProvider = "pathsThatTomlEscapes")
	public void namesMissingWriteAsTomlString(Path write) throws IOException
	{
		// Requirement: R-I11
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup.add(Files.createTempDirectory("codex-server-policy")));
			ParentPolicySource source = fixture.source(Optional.of(CODEX_START));

			String instruction = source.permissionEntries(List.of(write), Set.of());

			JsonNode filesystem = TomlMapper.builder().build().
				readTree(entriesUnder("permissions.<profile>.filesystem", instruction));
			requireThat(filesystem.propertyNames(), "paths").containsExactly(Set.of(write.toString()));
			requireThat(filesystem.path(write.toString()).asString(), "access").isEqualTo("write");
		}
	}

	/**
	 * Verifies that the instruction names a missing host as a TOML string that Codex reads back as the host.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void namesMissingHostAsTomlString() throws IOException
	{
		// Requirement: R-I11
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup.add(Files.createTempDirectory("codex-server-policy")));
			ParentPolicySource source = fixture.source(Optional.of(CODEX_START));
			String host = "odd\"host\\name";

			String instruction = source.permissionEntries(List.of(), Set.of(host));

			JsonNode domains = TomlMapper.builder().build().
				readTree(entriesUnder("permissions.<profile>.network.domains", instruction));
			requireThat(domains.propertyNames(), "hosts").containsExactly(Set.of(host));
			requireThat(domains.path(host).asString(), "access").isEqualTo("allow");
		}
	}

	/**
	 * Returns the entries that an instruction tells the user to add under one table.
	 *
	 * @param table       the name of the table
	 * @param instruction the instruction
	 * @return the entries, as the lines of a TOML document
	 */
	private static String entriesUnder(String table, String instruction)
	{
		String suffix = " under [" + table + "]";
		int end = instruction.indexOf(suffix);
		requireThat(end, "end").isNotNegative();
		int start = instruction.lastIndexOf("add ", end) + "add ".length();
		return instruction.substring(start, end).replace(" and ", System.lineSeparator());
	}

	/**
	 * The files of a Codex session whose configuration lets its commands write the working directory and reach every
	 * host, and the folder that stands for the machine's {@code /tmp}.
	 */
	private static final class Fixture
	{
		private final Path home;
		private final Path project;
		private final Path system;
		private final Path slashTmp;
		/**
		 * The platform of the session's machine, which decides whether the policy source checks the session's
		 * configuration files for a sandbox selection. It is the platform of the machine that runs the test unless
		 * {@link #onWindows} makes it Windows.
		 */
		private Platform platform = Platform.current();

		/**
		 * Creates the files.
		 *
		 * @param folder an empty folder
		 * @throws IOException if the files cannot be created
		 */
		Fixture(Path folder) throws IOException
		{
			Path root = folder.toRealPath();
			home = Files.createDirectories(root.resolve("home"));
			Files.createDirectories(home.resolve(".codex"));
			Files.writeString(home.resolve(".codex/config.toml"), """
				sandbox_mode = "workspace-write"
				[sandbox_workspace_write]
				network_access = true
				""");
			project = Files.createDirectories(root.resolve("project"));
			Files.createDirectories(project.resolve(".git"));
			system = Files.createDirectories(root.resolve("etc-codex"));
			slashTmp = Files.createDirectories(root.resolve("slash-tmp"));
		}

		/**
		 * Creates the CAT session directory of the session in its project, whose marker names Codex and its home, and
		 * returns the folder into which the session's commands publish their requests.
		 *
		 * @return the requests folder
		 * @throws IOException if the files cannot be created
		 */
		Path sessionDirectory() throws IOException
		{
			Path directory = Files.createDirectories(project.resolve(SessionDirectory.ROOT).resolve(SESSION_ID));
			JsonMapper json = JsonMapper.builder().build();
			ObjectNode marker = json.createObjectNode().put("harness", "codex").
				put("configuration_directory", home.resolve(".codex").toString()).
				put("created_at", "2026-11-05T12:00:00Z");
			marker.putArray("transcripts");
			Files.write(directory.resolve("session.json"), json.writeValueAsBytes(marker));
			return Files.createDirectories(directory.resolve("requests"));
		}

		/**
		 * Rewrites the session's configuration so that it lets the commands write some folders besides the working
		 * directory.
		 *
		 * @param roots the folders
		 * @throws IOException if the file cannot be written
		 */
		void writableRoots(List<Path> roots) throws IOException
		{
			List<String> quoted = new ArrayList<>();
			for (Path root : roots)
				quoted.add("\"" + TomlStrings.escape(root.toString()) + "\"");
			Files.writeString(home.resolve(".codex/config.toml"), """
				sandbox_mode = "workspace-write"
				[sandbox_workspace_write]
				network_access = true
				writable_roots = [%s]
				""".formatted(String.join(", ", quoted)));
		}

		/**
		 * Makes the session run on Windows.
		 */
		void onWindows()
		{
			platform = Platform.WINDOWS_X64;
		}

		/**
		 * Rewrites the session's configuration so that it trusts the project and lets the commands read every file
		 * except those of the project's {@code secret} folder, and write none.
		 *
		 * @throws IOException if the folder or the file cannot be written
		 */
		void deniedRead() throws IOException
		{
			Path secret = Files.createDirectories(project.resolve("secret"));
			Files.writeString(home.resolve(".codex/config.toml"), """
				default_permissions = "dev"
				[permissions.dev]
				extends = ":read-only"
				[permissions.dev.filesystem]
				"%s" = "none"
				[permissions.dev.network]
				enabled = true
				[projects."%s"]
				trust_level = "trusted"
				""".formatted(TomlStrings.escape(secret.toString()), TomlStrings.escape(project.toString())));
		}

		/**
		 * Rewrites the session's configuration so that it trusts the project, lets the commands write it and denies no
		 * read.
		 *
		 * @throws IOException if the file cannot be written
		 */
		void writableTrustedProject() throws IOException
		{
			Files.writeString(home.resolve(".codex/config.toml"), """
				sandbox_mode = "workspace-write"
				[sandbox_workspace_write]
				network_access = true
				[projects."%s"]
				trust_level = "trusted"
				""".formatted(TomlStrings.escape(project.toString())));
		}

		/**
		 * Rewrites the session's configuration with a permissions profile whose entry has a special path that no fact
		 * covers.
		 *
		 * @throws IOException if the file cannot be written
		 */
		void unknownProfilePath() throws IOException
		{
			Files.writeString(home.resolve(".codex/config.toml"), """
				default_permissions = "dev"
				[permissions.dev]
				extends = ":workspace"
				[permissions.dev.filesystem]
				":vault" = "read"
				[permissions.dev.network]
				enabled = true
				""");
		}

		/**
		 * Replaces the session's configuration file with a folder, which cannot be read as a file.
		 *
		 * @throws IOException if the file cannot be replaced
		 */
		void unreadableConfiguration() throws IOException
		{
			Path configuration = home.resolve(".codex/config.toml");
			Files.delete(configuration);
			Files.createDirectory(configuration);
		}

		/**
		 * Rewrites the session's configuration file with text that is not valid TOML.
		 *
		 * @throws IOException if the file cannot be written
		 */
		void unparsableConfiguration() throws IOException
		{
			Files.writeString(home.resolve(".codex/config.toml"), "sandbox_mode = \n");
		}

		/**
		 * Writes, in Codex's home, the rollout of a thread whose latest turn may read every file and write none.
		 *
		 * @param threadId  the thread
		 * @param sessionId the session that the rollout's {@code session_meta} names
		 * @throws IOException if the file cannot be written
		 */
		void readOnlyRollout(String threadId, String sessionId) throws IOException
		{
			String project = JsonMapper.builder().build().writeValueAsString(this.project.toString());
			String records = """
				{"timestamp":"2026-11-05T12:00:00.000Z","type":"session_meta","payload":{"session_id":"%s","id":"%s",\
				"cwd":%s,"originator":"codex_exec","cli_version":"0.160.0","source":"exec"}}
				{"timestamp":"2026-11-05T12:00:01.000Z","type":"turn_context","payload":{"turn_id":"t1","cwd":%s,\
				"workspace_roots":[%s],"approval_policy":"never","sandbox_policy":{"type":"read-only",\
				"network_access":true},"permission_profile":{"type":"managed","file_system":{"type":"restricted",\
				"entries":[{"path":{"type":"special","value":{"kind":"root"}},"access":"read"}]},\
				"network":"enabled"},"model":"gpt-6.1-sol"}}
				""".formatted(sessionId, threadId, project, project, project);
			Path folder = Files.createDirectories(home.resolve(".codex/sessions/2026/11/05"));
			Files.writeString(folder.resolve("rollout-2026-11-05T12-00-00-" + threadId + ".jsonl"), records);
		}

		/**
		 * Returns the server's policy source.
		 *
		 * @param reportedStart the start of the process with the Codex process's identifier, or empty if none runs
		 * @return the source
		 */
		ParentPolicySource source(Optional<String> reportedStart)
		{
			return source(() -> reportedStart);
		}

		/**
		 * Returns the server's policy source.
		 *
		 * @param reportedStart returns the start of the process with the Codex process's identifier at each reading, or
		 *                      empty if none runs
		 * @return the source
		 */
		ParentPolicySource source(Supplier<Optional<String>> reportedStart)
		{
			return source(reportedStart, List.of());
		}

		/**
		 * Returns the policy source of a session of the scanned version of Codex with the supplied running-process
		 * arguments.
		 *
		 * @param reportedStart returns the process start at each reading, or empty if it is no longer running
		 * @param liveArguments arguments reported by the running Codex process
		 * @return the source that reads the recorded session's live process policy
		 */
		private ParentPolicySource source(Supplier<Optional<String>> reportedStart, List<String> liveArguments)
		{
			return source(reportedStart, liveArguments, "0.160.0");
		}

		/**
		 * Returns the policy source with the supplied running-process arguments, independently of saved session ancestry.
		 *
		 * @param reportedStart returns the process start at each reading, or empty if it is no longer running
		 * @param liveArguments arguments reported by the running Codex process
		 * @param version       the version that the session's Codex program reports
		 * @return the source that reads the recorded session's live process policy
		 */
		private ParentPolicySource source(Supplier<Optional<String>> reportedStart, List<String> liveArguments,
			String version)
		{
			HarnessProcesses processes = pid ->
			{
				Optional<String> start = reportedStart.get();
				if (pid != CODEX_PID || start.isEmpty())
					return Optional.empty();
				// CAT asks only a program with an absolute path for its version
				return Optional.of(new ProcessDescription(pid, start,
					Optional.of(CodexParentSession.CODEX_PROGRAM.toString()),
					Optional.empty(), Optional.of(liveArguments)));
			};
			CodexSession session = new CodexSession(List.of(), Map.of("HOME", home.toString()), home, project,
				Optional.empty(), SESSION_ID);
			CodexPolicyReader reader = new CodexPolicyReader(new CodexSystemFiles(CodexSystemFolder.at(system),
				List.of(system.resolve("managed.plist")), slashTmp), CodexParentSession.codexReporting(version));
			return CodexServedSession.policySource(reader, processes, new ProcessIdentity(CODEX_PID, CODEX_START),
				session, project.resolveSibling("codex-plugin"), platform);
		}
	}

	/**
	 * A Codex session for the {@link ParentPolicySource} contract, whose Codex process runs until the contract ends
	 * it.
	 */
	private static final class CodexContractSession implements Session
	{
		private final TemporaryDirectories cleanup = new TemporaryDirectories();
		private final Fixture fixture;
		private final Path folder;
		private final ParentPolicySource source;
		private volatile boolean running = true;

		/**
		 * Creates the session.
		 *
		 * @throws IOException if the session's files cannot be created
		 */
		CodexContractSession() throws IOException
		{
			Path root = cleanup.add(Files.createTempDirectory("codex-server-policy")).toRealPath();
			this.fixture = new Fixture(root);
			this.folder = Files.createDirectory(root.resolve("outside"));
			this.source = fixture.source(() ->
			{
				if (running)
					return Optional.of(CODEX_START);
				return Optional.empty();
			});
		}

		@Override
		public ParentPolicySource source()
		{
			return source;
		}

		@Override
		public Path folder()
		{
			return folder;
		}

		@Override
		public void allowWrites(List<Path> writes) throws IOException
		{
			fixture.writableRoots(writes);
		}

		@Override
		public Optional<String> readOnlyThread() throws IOException
		{
			fixture.readOnlyRollout(SUBAGENT_THREAD, SESSION_ID);
			return Optional.of(SUBAGENT_THREAD);
		}

		@Override
		public void unreadableSettings() throws IOException
		{
			fixture.unreadableConfiguration();
		}

		@Override
		public void unparsableSettings() throws IOException
		{
			fixture.unparsableConfiguration();
		}

		@Override
		public void end()
		{
			running = false;
		}

		@Override
		public void close() throws IOException
		{
			cleanup.close();
		}
	}
}
