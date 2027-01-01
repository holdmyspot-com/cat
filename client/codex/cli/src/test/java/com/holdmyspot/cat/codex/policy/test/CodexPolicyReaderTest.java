package com.holdmyspot.cat.codex.policy.test;

import static com.holdmyspot.cat.codex.policy.test.CodexParentSession.toml;
import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.codex.installer.CodexParentProcess;
import com.holdmyspot.cat.codex.installer.CodexReleaseFacts;
import com.holdmyspot.cat.codex.policy.CodexPolicyReader;
import com.holdmyspot.cat.codex.policy.CodexSandbox;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.facts.FactSelection;
import com.holdmyspot.cat.common.runner.login.KeyringReach;
import com.holdmyspot.cat.common.runner.policy.HostAccess;
import com.holdmyspot.cat.common.runner.policy.ParentPolicy;
import com.holdmyspot.cat.common.runner.policy.PolicyRefusal;
import com.holdmyspot.cat.common.runner.policy.ProcessDescription;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;

/**
 * Verifies that {@link CodexPolicyReader} rebuilds a Codex session's sandbox policy from Codex's command line and
 * configuration files the way Codex 0.160.0 resolves them.
 */
public final class CodexPolicyReaderTest
{
	private static final String LEGACY_WITH_NETWORK = """
		sandbox_mode = "workspace-write"
		[sandbox_workspace_write]
		network_access = true
		""";

	/**
	 * Creates a test instance.
	 */
	public CodexPolicyReaderTest()
	{
	}

	/**
	 * Verifies that the legacy {@code workspace-write} mode lets the commands write the working directory and the
	 * {@code writable_roots}, keeps them from writing the checkout's {@code .git} folder, and that
	 * {@code network_access} lets them reach every host.
	 */
	@Test
	public void legacyWorkspaceWriteRoots() throws IOException, PolicyRefusal
	{
		// Requirement: R-I11
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			CodexParentSession session = new CodexParentSession(cleanup.add(Files.createTempDirectory("codex-policy")));
			Path extra = session.folder("other/extra");
			session.write("home/.codex/config.toml", LEGACY_WITH_NETWORK + "writable_roots = [" + toml(extra) + "]\n");

			ParentPolicy policy = session.read("exec", "--skip-git-repo-check", "summarize");

			requireThat(policy.sandboxed(), "sandboxed").isTrue();
			requireThat(policy.writeRoots(), "writeRoots").contains(session.project()).contains(extra);
			requireThat(policy.writeDenials(), "writeDenials").contains(session.project().resolve(".git"));
			requireThat(policy.hosts(), "hosts").isEqualTo(HostAccess.ALL);
		}
	}

	/**
	 * Verifies that a permissions profile that extends {@code :workspace} adds its {@code write} entries to the
	 * built-in writes, and that its {@code none} entries keep the commands from reading or writing a path.
	 */
	@Test
	public void profileExtendsWorkspace() throws IOException, PolicyRefusal
	{
		// Requirement: R-I11
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			CodexParentSession session = new CodexParentSession(cleanup.add(Files.createTempDirectory("codex-policy")));
			Path secret = session.folder("project/secret");
			Path extra = session.folder("other/extra");
			session.write("home/.codex/config.toml", """
				default_permissions = "p"
				[permissions.p]
				extends = ":workspace"
				[permissions.p.filesystem]
				%s = "none"
				%s = "write"
				[permissions.p.network]
				enabled = true
				""".formatted(toml(secret), toml(extra)));

			ParentPolicy policy = session.read("exec", "summarize");

			requireThat(policy.writeRoots(), "writeRoots").contains(session.project()).contains(extra);
			requireThat(policy.writeDenials(), "writeDenials").contains(secret);
			requireThat(policy.readDenials(), "readDenials").contains(secret);
			requireThat(policy.hosts(), "hosts").isEqualTo(HostAccess.ALL);
		}
	}

	/**
	 * Verifies that a Codex sandbox whose network access is off keeps its commands from the operating system's local
	 * services, and that one with full network access lets them reach them.
	 *
	 * @throws IOException if a path cannot be resolved
	 */
	@Test
	public void noNetworkNoLocalServices() throws IOException
	{
		// Requirement: R-I19
		FactSelection facts = CodexReleaseFacts.select(null);
		requireThat(new CodexSandbox(true, List.of(), HostAccess.NONE, false).toParentPolicy(facts).
			allowLocalServices(), "off").isFalse();
		requireThat(new CodexSandbox(true, List.of(), HostAccess.ALL, false).toParentPolicy(facts).
			allowLocalServices(), "full").isTrue();
		requireThat(CodexSandbox.UNSANDBOXED.toParentPolicy(facts).allowLocalServices(), "unsandboxed").isTrue();
	}

	/**
	 * Returns Codex configurations and whether each lets the session's commands reach the operating system's local
	 * services: full network access does, and network access that Codex's managed proxy limits to listed hosts does
	 * not. The reader refuses a session whose network access is off, which {@link #noNetworkNoLocalServices()} covers.
	 *
	 * @return the configuration and the expected access
	 */
	@DataProvider
	public Object[][] localServices()
	{
		return new Object[][]
			{
				{LEGACY_WITH_NETWORK, true},
				{"""
					default_permissions = "p"
					[permissions.p]
					extends = ":workspace"
					[permissions.p.network]
					enabled = true
					""", true},
				{"""
					default_permissions = "p"
					[features]
					network_proxy = true
					[permissions.p]
					extends = ":workspace"
					[permissions.p.network]
					enabled = true
					allow_local_binding = true
					domains = { "api.example.com" = "allow" }
					""", false}
			};
	}

	/**
	 * Verifies that a Codex session's commands may reach the operating system's local services, such as the session
	 * bus, exactly when its network access is full, since Codex's sandbox denies the socket connection under a
	 * restricted network.
	 *
	 * @param configuration the session's Codex configuration
	 * @param reaches       {@code true} if the commands reach the local services
	 */
	@Test(dataProvider = "localServices")
	public void localServicesNeedFullNetwork(String configuration, boolean reaches) throws IOException, PolicyRefusal
	{
		// Requirement: R-I19
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			CodexParentSession session = new CodexParentSession(cleanup.add(Files.createTempDirectory("codex-policy")));
			session.write("home/.codex/config.toml", configuration);

			ParentPolicy policy = session.read("exec", "summarize");

			requireThat(policy.sandboxed(), "sandboxed").isTrue();
			requireThat(policy.allowLocalServices(), "allowLocalServices").isEqualTo(reaches);
			Path bus = session.folder("run/user").resolve("bus");
			Optional<String> unreachable = KeyringReach.unreachable(policy, Platform.detect("Linux", "amd64"),
				Map.of(KeyringReach.BUS_ADDRESS_VARIABLE, "unix:path=" + bus));
			requireThat(unreachable.isEmpty(), "reachesKeyring").isEqualTo(reaches);
		}
	}

	/**
	 * Returns whether a proxied profile lets its commands bind local addresses, and whether they then reach a local
	 * host that the profile allows.
	 *
	 * @return the profile's local binding and whether a local host is reachable
	 */
	@DataProvider
	public Object[][] proxiedLocalHosts()
	{
		return new Object[][]
		{
			{true, true},
			{false, false}
		};
	}

	/**
	 * Verifies that Codex's managed network proxy lets the commands reach the profile's allowed public hosts, and its
	 * allowed local hosts only when the profile lets them bind local addresses: otherwise the proxy blocks every local
	 * or private address.
	 *
	 * @param binds      {@code true} if the profile lets the commands bind local addresses
	 * @param reachLocal {@code true} if the commands reach the allowed local hosts
	 */
	@Test(dataProvider = "proxiedLocalHosts")
	public void proxyBlocksLocalHostsWithoutBinding(boolean binds, boolean reachLocal) throws IOException,
		PolicyRefusal
	{
		// Requirement: R-I11
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			CodexParentSession session = new CodexParentSession(cleanup.add(Files.createTempDirectory("codex-policy")));
			// Loopback, private, IPv6 loopback and IPv6 unique local addresses
			String localHosts = """
				"localhost" = "allow", "127.0.0.1" = "allow", "10.1.2.3" = "allow", "[::1]" = "allow", \
				"fd00::1" = "allow"\
				""";
			session.write("home/.codex/config.toml", """
				default_permissions = "p"
				[features]
				network_proxy = true
				[permissions.p]
				extends = ":workspace"
				[permissions.p.network]
				enabled = true
				allow_local_binding = %s
				domains = { "api.example.com" = "allow", %s }
				""".formatted(binds, localHosts));

			ParentPolicy policy = session.read("exec", "summarize");

			requireThat(policy.hosts().allows("api.example.com"), "public").isTrue();
			for (String entry : localHosts.split(", "))
			{
				String local = entry.substring(1, entry.indexOf('"', 1));
				requireThat(policy.hosts().allows(local), local).isEqualTo(reachLocal);
			}
			requireThat(policy.allowLocalBinding(), "allowLocalBinding").isEqualTo(binds);
		}
	}

	/**
	 * Verifies that {@code -c} overrides whose values are inline tables select and define the permissions profile,
	 * in the form that CAT's runners start Codex with.
	 */
	@Test
	public void inlineTableOverride() throws IOException, PolicyRefusal
	{
		// Requirement: R-I11
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			CodexParentSession session = new CodexParentSession(cleanup.add(Files.createTempDirectory("codex-policy")));
			Path hidden = session.folder("other/hidden");
			Path locks = session.folder("other/locks");

			ParentPolicy policy = session.read("exec", "--skip-git-repo-check", "--dangerously-bypass-hook-trust", "-c",
				"default_permissions=\"parent\"", "-c", "permissions.parent={extends=\":workspace\",filesystem={" +
					toml(hidden) + "=\"none\"," + toml(locks) + "=\"write\"},network={enabled=true}}", "summarize");

			requireThat(policy.readDenials(), "readDenials").contains(hidden);
			requireThat(policy.writeRoots(), "writeRoots").contains(locks).contains(session.project());
			requireThat(policy.hosts(), "hosts").isEqualTo(HostAccess.ALL);
		}
	}

	/**
	 * Verifies that a Codex session that selects any Windows sandbox implementation, {@code elevated},
	 * {@code unelevated} or {@code mxc}, is read as sandboxed with the policy that its configuration gives, as on
	 * Linux.
	 */
	@Test
	public void everyWindowsImplementationIsSandboxed() throws IOException, PolicyRefusal
	{
		// Requirement: R-I39, R-I45
		for (String implementation : List.of("elevated", "unelevated", "mxc"))
		{
			try (TemporaryDirectories cleanup = new TemporaryDirectories())
			{
				CodexParentSession session = new CodexParentSession(cleanup.add(Files.createTempDirectory(
					"codex-policy")));
				session.write("home/.codex/config.toml", LEGACY_WITH_NETWORK + """
					[windows]
					sandbox = "%s"
					""".formatted(implementation));

				ParentPolicy policy = session.read("exec", "summarize");

				requireThat(policy.sandboxed(), "sandboxed").withContext(implementation, "implementation").isTrue();
				requireThat(policy.writeRoots(), "writeRoots").withContext(implementation, "implementation").
					contains(session.project());
			}
		}
	}

	/**
	 * Verifies that a Codex session on Windows whose implementation CAT cannot tell, because its configuration sets
	 * {@code [windows] allow_mxc} or {@code features.prefer_mxc}, or the requirements list the implementations that
	 * Codex may choose among, is read as sandboxed with the policy that its configuration gives, and is not refused.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 * @throws PolicyRefusal if the policy is refused
	 */
	@Test
	public void unknownImplementationRefusesNothing() throws IOException, PolicyRefusal
	{
		// Requirement: R-I38
		List<String[]> configurations = List.of(
			new String[]{"[windows]\nsandbox = \"mxc\"\nallow_mxc = true\n", ""},
			new String[]{"[windows]\nsandbox = \"mxc\"\n[features]\nprefer_mxc = true\n", ""},
			new String[]{"[windows]\nsandbox = \"elevated\"\n", "[windows]\nallow_mxc = true\n"},
			new String[]{"[windows]\nsandbox = \"mxc\"\n",
				"[windows]\nallowed_sandbox_implementations = [\"elevated\", \"unelevated\"]\n"});
		for (String[] configuration : configurations)
		{
			try (TemporaryDirectories cleanup = new TemporaryDirectories())
			{
				CodexParentSession session = new CodexParentSession(cleanup.add(Files.createTempDirectory(
					"codex-policy")));
				session.onWindows((key, name) -> Optional.empty());
				session.write("home/.codex/config.toml", LEGACY_WITH_NETWORK + configuration[0]);
				session.writeSystem("requirements.toml", configuration[1]);

				ParentPolicy policy = session.read("exec", "summarize");

				requireThat(policy.sandboxed(), "sandboxed").withContext(configuration[0], "configuration").isTrue();
				requireThat(policy.writeRoots(), "writeRoots").withContext(configuration[0], "configuration").
					contains(session.project());
			}
		}
	}

	/**
	 * Verifies that the Windows sandbox selection of a session is the {@code [windows] sandbox},
	 * {@code [windows] allow_mxc} and {@code features.prefer_mxc} that win for its launch, from its user configuration,
	 * the profile that {@code -p} selects and its {@code -c} overrides, and holds no key that none of them sets.
	 */
	@Test
	public void readsWinningSandboxSelection() throws IOException, PolicyRefusal
	{
		// Requirement: R-I39, R-I42
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			CodexParentSession session = new CodexParentSession(cleanup.add(Files.createTempDirectory("codex-policy")));
			requireThat(session.readSandboxSelection("exec", "summarize"), "none").isEmpty();
			session.write("home/.codex/config.toml", LEGACY_WITH_NETWORK + """
				[windows]
				sandbox = "elevated"
				allow_mxc = true
				sandbox_private_desktop = false
				""");
			session.write("home/.codex/work.config.toml", """
				[windows]
				sandbox = "unelevated"
				""");

			requireThat(session.readSandboxSelection("exec", "summarize"), "home").
				isEqualTo(Map.of("windows.sandbox", "elevated", "windows.allow_mxc", "true"));
			requireThat(session.readSandboxSelection("-p", "work"), "profile").
				isEqualTo(Map.of("windows.sandbox", "unelevated", "windows.allow_mxc", "true"));
			requireThat(session.readSandboxSelection("-p", "work", "-c", "windows.sandbox=\"mxc\"", "-c",
				"features.prefer_mxc=false"), "overrides").isEqualTo(Map.of("windows.sandbox", "mxc",
				"windows.allow_mxc", "true", "features.prefer_mxc", "false"));
		}
	}

	/**
	 * Verifies that a Windows session that is denied a read gets no sandbox selection while its commands could create a
	 * configuration file that decides it.
	 *
	 * @throws IOException   if a file cannot be written
	 * @throws PolicyRefusal if the reader refuses, as the test expects
	 */
	@Test(expectedExceptions = PolicyRefusal.class,
		expectedExceptionsMessageRegExp = ".*lets its commands write .*requirements\\.toml.*")
	public void selectionRefusesCreatableConfiguration() throws IOException, PolicyRefusal
	{
		// Requirement: R-I42, R-I49
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			CodexParentSession session = new CodexParentSession(cleanup.add(Files.createTempDirectory("codex-policy")));
			session.onWindows((key, name) -> Optional.empty());
			Path systemFolder = session.folder("ProgramData/OpenAI/Codex");
			session.write("home/.codex/config.toml", denyingProfile(session.folder("project/secret"), systemFolder));

			session.readSandboxSelection("exec", "summarize");
		}
	}

	/**
	 * Verifies that a Windows session that is denied a read gets no sandbox selection while its commands could move a
	 * folder above a configuration file that they cannot write, and put another file there.
	 *
	 * @throws IOException   if a file cannot be written
	 * @throws PolicyRefusal if the reader refuses, as the test expects
	 */
	@Test(expectedExceptions = PolicyRefusal.class,
		expectedExceptionsMessageRegExp = ".*lets its commands write [^,]*ProgramData, so they could move .*")
	public void selectionRefusesMovableConfiguration() throws IOException, PolicyRefusal
	{
		// Requirement: R-I42, R-I49
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			CodexParentSession session = new CodexParentSession(cleanup.add(Files.createTempDirectory("codex-policy")));
			session.onWindows((key, name) -> Optional.empty());
			session.write("home/.codex/config.toml", """
				default_permissions = "p"
				[permissions.p]
				extends = ":workspace"
				[permissions.p.filesystem]
				%s = "none"
				%s = "write"
				%s = "read"
				[permissions.p.network]
				enabled = true
				""".formatted(toml(session.folder("project/secret")), toml(session.folder("ProgramData")),
				toml(session.folder("ProgramData/OpenAI"))));

			session.readSandboxSelection("exec", "summarize");
		}
	}

	/**
	 * Verifies that a Windows session that is denied a read gets no sandbox selection while its commands could move the
	 * {@code .codex} folder of a trusted project, whose configuration file they cannot write, and put another one there.
	 *
	 * @throws IOException   if a file cannot be written
	 * @throws PolicyRefusal if the reader refuses, as the test expects
	 */
	@Test(expectedExceptions = PolicyRefusal.class,
		expectedExceptionsMessageRegExp = ".*lets its commands write [^,]*project, so they could move [^,]*config\\.toml.*")
	public void selectionRefusesMovableProjectFile() throws IOException, PolicyRefusal
	{
		// Requirement: R-I42, R-I49
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			CodexParentSession session = new CodexParentSession(cleanup.add(Files.createTempDirectory("codex-policy")));
			session.onWindows((key, name) -> Optional.empty());
			session.write("project/.codex/config.toml", "");
			session.write("home/.codex/config.toml", """
				default_permissions = "p"
				[permissions.p]
				extends = ":read-only"
				[permissions.p.filesystem]
				%s = "none"
				%s = "write"
				%s = "read"
				[permissions.p.network]
				enabled = true
				[windows]
				sandbox = "elevated"
				[projects.%s]
				trust_level = "trusted"
				""".formatted(toml(session.folder("project/secret")), toml(session.project()),
				toml(session.project().resolve(".codex")), toml(session.project())));

			session.readSandboxSelection("exec", "summarize");
		}
	}

	/**
	 * Verifies that a Windows session that is denied a read gets no sandbox selection while its commands could create
	 * the configuration file of a trusted project that has no {@code .codex} folder yet.
	 *
	 * @throws IOException   if a file cannot be written
	 * @throws PolicyRefusal if the reader refuses, as the test expects
	 */
	@Test(expectedExceptions = PolicyRefusal.class,
		expectedExceptionsMessageRegExp = ".*lets its commands write .*\\.codex[/\\\\]config\\.toml.*")
	public void selectionRefusesCreatableProjectFile() throws IOException, PolicyRefusal
	{
		// Requirement: R-I42, R-I49
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			CodexParentSession session = new CodexParentSession(cleanup.add(Files.createTempDirectory("codex-policy")));
			session.onWindows((key, name) -> Optional.empty());
			session.write("home/.codex/config.toml", """
				default_permissions = "p"
				[permissions.p]
				extends = ":read-only"
				[permissions.p.filesystem]
				%s = "none"
				%s = "write"
				[permissions.p.network]
				enabled = true
				[windows]
				sandbox = "elevated"
				[projects.%s]
				trust_level = "trusted"
				""".formatted(toml(session.folder("project/secret")), toml(session.project().resolve(".codex")),
				toml(session.project())));

			session.readSandboxSelection("exec", "summarize");
		}
	}

	/**
	 * Returns configuration files that Codex does not read for a session whose working folder, {@code project}, is its
	 * own project root, while the folder that holds {@code project} is trusted. A session can bring that state about by
	 * marking its working folder as a project root or a Git repository.
	 *
	 * @return the files, as names below the session's files
	 */
	@DataProvider
	public Object[][] unreadConfigurationFiles()
	{
		return new Object[][]
		{
			{".codex/config.toml"},
			{"project/.codex/config.toml"}
		};
	}

	/**
	 * Verifies that a Windows session that is denied a read gets no sandbox selection while a configuration file of a
	 * trusted location, which Codex does not read for the session, sets a sandbox setting to another value than the
	 * session's configuration gives it.
	 *
	 * @param file the configuration file, as a name below the session's files
	 * @throws IOException   if a file cannot be written
	 * @throws PolicyRefusal if the reader refuses, as the test expects
	 */
	@Test(dataProvider = "unreadConfigurationFiles", expectedExceptions = PolicyRefusal.class,
		expectedExceptionsMessageRegExp = "(?s).*\\.codex[/\\\\]config\\.toml sets \"windows\\.sandbox\".*")
	public void selectionRefusesUnreadSelection(String file) throws IOException, PolicyRefusal
	{
		// Requirement: R-I42, R-I49
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			CodexParentSession session = new CodexParentSession(cleanup.add(Files.createTempDirectory("codex-policy")));
			session.onWindows((key, name) -> Optional.empty());
			session.write("home/.codex/config.toml", trustedParentConfiguration(session,
				session.folder("other/extra")));
			session.write(file, """
				[windows]
				sandbox = "unelevated"
				""");

			session.readSandboxSelection("exec", "summarize");
		}
	}

	/**
	 * Verifies that a Windows session that is denied a read gets no sandbox selection while a configuration file that
	 * Codex does not read for the session sets a sandbox setting that the session's configuration does not set.
	 *
	 * @throws IOException   if a file cannot be written
	 * @throws PolicyRefusal if the reader refuses, as the test expects
	 */
	@Test(expectedExceptions = PolicyRefusal.class,
		expectedExceptionsMessageRegExp = "(?s).*\\.codex[/\\\\]config\\.toml sets \"windows\\.allow_mxc\".*")
	public void selectionRefusesUnreadUnsetSetting() throws IOException, PolicyRefusal
	{
		// Requirement: R-I42, R-I49
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			CodexParentSession session = new CodexParentSession(cleanup.add(Files.createTempDirectory("codex-policy")));
			session.onWindows((key, name) -> Optional.empty());
			session.write("home/.codex/config.toml", trustedParentConfiguration(session,
				session.folder("other/extra")));
			session.write(".codex/config.toml", """
				[windows]
				allow_mxc = true
				""");

			session.readSandboxSelection("exec", "summarize");
		}
	}

	/**
	 * Verifies that a Windows session that is denied a read gets no sandbox selection while its commands could create
	 * the configuration file of a trusted location that Codex does not read for the session.
	 *
	 * @throws IOException   if a file cannot be written
	 * @throws PolicyRefusal if the reader refuses, as the test expects
	 */
	@Test(expectedExceptions = PolicyRefusal.class,
		expectedExceptionsMessageRegExp = "(?s).*lets its commands write .*\\.codex[/\\\\]config\\.toml.*")
	public void selectionRefusesCreatableUnreadFile() throws IOException, PolicyRefusal
	{
		// Requirement: R-I42, R-I49
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			CodexParentSession session = new CodexParentSession(cleanup.add(Files.createTempDirectory("codex-policy")));
			session.onWindows((key, name) -> Optional.empty());
			session.write("home/.codex/config.toml", trustedParentConfiguration(session, session.folder(".codex")));

			session.readSandboxSelection("exec", "summarize");
		}
	}

	/**
	 * Verifies that a configuration file that Codex does not read for a session leaves the sandbox selection of a
	 * Windows session that is denied a read in place when each sandbox setting that the file sets has the value that
	 * the session's configuration gives it, or when the configuration distrusts the file's folder.
	 *
	 * @throws IOException   if a file cannot be written
	 * @throws PolicyRefusal if the reader refuses
	 */
	@Test
	public void selectionAcceptsHarmlessUnreadFiles() throws IOException, PolicyRefusal
	{
		// Requirement: R-I42, R-I49
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			CodexParentSession session = new CodexParentSession(cleanup.add(Files.createTempDirectory("codex-policy")));
			session.onWindows((key, name) -> Optional.empty());
			session.write("home/.codex/config.toml", trustedParentConfiguration(session,
				session.folder("other/extra")) + """
				[projects.%s]
				trust_level = "untrusted"
				""".formatted(toml(session.project())));
			session.write(".codex/config.toml", """
				model = "gpt-5"
				[windows]
				sandbox = "elevated"
				""");
			session.write("project/.codex/config.toml", """
				[windows]
				sandbox = "unelevated"
				""");

			requireThat(session.readSandboxSelection("exec", "summarize"), "selection").
				isEqualTo(Map.of("windows.sandbox", "elevated"));
		}
	}

	/**
	 * Returns the user configuration of a Windows session that selects the {@code elevated} Windows sandbox, denies
	 * the commands reading {@code project/secret}, lets them write only one folder and trusts the folder that holds
	 * the project.
	 *
	 * @param session  the session
	 * @param writable the folder that the commands may write
	 * @return the configuration
	 * @throws IOException if the denied folder cannot be created
	 */
	private static String trustedParentConfiguration(CodexParentSession session, Path writable) throws IOException
	{
		return """
			default_permissions = "p"
			[permissions.p]
			extends = ":read-only"
			[permissions.p.filesystem]
			%s = "none"
			%s = "write"
			[permissions.p.network]
			enabled = true
			[windows]
			sandbox = "elevated"
			[projects.%s]
			trust_level = "trusted"
			""".formatted(toml(session.folder("project/secret")), toml(writable),
			toml(session.project().getParent()));
	}

	/**
	 * Verifies that a Windows session that is denied a read gets its sandbox selection when its commands can change none
	 * of the configuration files that decide it, also a trusted project's file that does not exist.
	 *
	 * @throws IOException   if a file cannot be written
	 * @throws PolicyRefusal if the reader refuses
	 */
	@Test
	public void selectionAcceptsReadOnlyConfiguration() throws IOException, PolicyRefusal
	{
		// Requirement: R-I42, R-I49
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			CodexParentSession session = new CodexParentSession(cleanup.add(Files.createTempDirectory("codex-policy")));
			session.onWindows((key, name) -> Optional.empty());
			session.write("home/.codex/config.toml", """
				default_permissions = "p"
				[permissions.p]
				extends = ":read-only"
				[permissions.p.filesystem]
				%s = "none"
				%s = "write"
				[permissions.p.network]
				enabled = true
				[windows]
				sandbox = "elevated"
				[projects.%s]
				trust_level = "trusted"
				""".formatted(toml(session.folder("project/secret")), toml(session.folder("other/extra")),
				toml(session.project())));

			requireThat(session.readSandboxSelection("exec", "summarize"), "selection").
				isEqualTo(Map.of("windows.sandbox", "elevated"));
		}
	}

	/**
	 * Verifies that a session whose commands could change a configuration file gets its sandbox selection where the
	 * selection cannot cost it a read denial: on Windows when it is denied no read, and off Windows.
	 *
	 * @throws IOException   if a file cannot be written
	 * @throws PolicyRefusal if the reader refuses
	 */
	@Test
	public void selectionUncheckedWithoutDenialAtStake() throws IOException, PolicyRefusal
	{
		// Requirement: R-I42, R-I49
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			CodexParentSession windows = new CodexParentSession(cleanup.add(Files.createTempDirectory("codex-policy")));
			windows.onWindows((key, name) -> Optional.empty());
			windows.write("home/.codex/config.toml", LEGACY_WITH_NETWORK + "writable_roots = [" +
				toml(windows.folder("ProgramData/OpenAI/Codex")) + "]\n");
			requireThat(windows.readSandboxSelection("exec", "summarize"), "noReadDenial").isEmpty();

			CodexParentSession linux = new CodexParentSession(cleanup.add(Files.createTempDirectory("codex-policy")));
			linux.write("home/.codex/config.toml", denyingProfile(linux.folder("project/secret"),
				linux.folder("etc-codex")));
			requireThat(linux.readSandboxSelection("exec", "summarize"), "offWindows").isEmpty();
		}
	}

	/**
	 * Returns a user configuration whose permissions profile denies the commands reading a path and lets them write a
	 * folder besides the workspace.
	 *
	 * @param denied   the path that the commands may not read
	 * @param writable the folder that the commands may write
	 * @return the configuration
	 */
	private static String denyingProfile(Path denied, Path writable)
	{
		return """
			default_permissions = "p"
			[permissions.p]
			extends = ":workspace"
			[permissions.p.filesystem]
			%s = "none"
			%s = "write"
			[permissions.p.network]
			enabled = true
			""".formatted(toml(denied), toml(writable));
	}

	/**
	 * Verifies that {@code -p} layers the named profile file over the user's configuration.
	 */
	@Test
	public void profileFileSelection() throws IOException, PolicyRefusal
	{
		// Requirement: R-I11
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			CodexParentSession session = new CodexParentSession(cleanup.add(Files.createTempDirectory("codex-policy")));
			Path userRoot = session.folder("other/user");
			Path profileRoot = session.folder("other/profile");
			session.write("home/.codex/config.toml", LEGACY_WITH_NETWORK + "writable_roots = [" + toml(userRoot) +
				"]\n");
			session.write("home/.codex/work.config.toml", "[sandbox_workspace_write]\nwritable_roots = [" +
				toml(profileRoot) + "]\n");

			ParentPolicy policy = session.read("-p", "work");

			requireThat(policy.writeRoots(), "writeRoots").contains(profileRoot).doesNotContain(userRoot);
		}
	}

	/**
	 * Verifies that {@code --add-dir} lets the commands write another folder.
	 */
	@Test
	public void addDirIsWritable() throws IOException, PolicyRefusal
	{
		// Requirement: R-I11
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			CodexParentSession session = new CodexParentSession(cleanup.add(Files.createTempDirectory("codex-policy")));
			Path added = session.folder("other/added");
			session.write("home/.codex/config.toml", LEGACY_WITH_NETWORK);

			ParentPolicy policy = session.read("--add-dir", added.toString());

			requireThat(policy.writeRoots(), "writeRoots").contains(added);
			requireThat(policy.writeDenials(), "writeDenials").contains(added.resolve(".git"));
		}
	}

	/**
	 * Returns command lines that run the session without a sandbox.
	 *
	 * @return the arguments of each command line
	 */
	@DataProvider
	public Object[][] unsandboxedCommandLines()
	{
		return new Object[][]
			{
				{new String[]{"-s", "danger-full-access"}},
				{new String[]{"exec", "--sandbox=danger-full-access", "summarize"}},
				{new String[]{"--dangerously-bypass-approvals-and-sandbox"}},
				{new String[]{"exec", "--yolo", "summarize"}},
				{new String[]{"-c", "default_permissions=\":danger-full-access\""}}
			};
	}

	/**
	 * Verifies that {@code danger-full-access} and the bypass flag make the session unsandboxed.
	 *
	 * @param arguments the arguments of the Codex process
	 */
	@Test(dataProvider = "unsandboxedCommandLines")
	public void dangerFullAccessUnsandboxed(String[] arguments) throws IOException, PolicyRefusal
	{
		// Requirement: R-I11, R-I43
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			CodexParentSession session = new CodexParentSession(cleanup.add(Files.createTempDirectory("codex-policy")));
			session.write("home/.codex/config.toml", LEGACY_WITH_NETWORK);

			ParentPolicy policy = session.read(arguments);

			requireThat(policy.sandboxed(), "sandboxed").isFalse();
		}
	}

	/**
	 * Verifies that a session that runs against a remote server is refused.
	 */
	@Test(expectedExceptions = PolicyRefusal.class, expectedExceptionsMessageRegExp = ".*--remote.*")
	public void remoteRefused() throws IOException, PolicyRefusal
	{
		// Requirement: R-I11
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			CodexParentSession session = new CodexParentSession(cleanup.add(Files.createTempDirectory("codex-policy")));
			session.write("home/.codex/config.toml", LEGACY_WITH_NETWORK);

			session.read("--remote", "ws://127.0.0.1:4500");
		}
	}

	/**
	 * Verifies that a hook that Codex's shared background server runs is refused, and that the fix names
	 * {@code --no-daemon}. The server's command line is the one that Codex 0.160.0 starts it with.
	 */
	@Test(expectedExceptions = PolicyRefusal.class, expectedExceptionsMessageRegExp = ".*shared.*--no-daemon.*")
	public void sharedServerRefused() throws IOException, PolicyRefusal
	{
		// Requirement: R-I11
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			CodexParentSession session = new CodexParentSession(cleanup.add(Files.createTempDirectory("codex-policy")));
			session.write("home/.codex/config.toml", LEGACY_WITH_NETWORK);

			session.read("app-server", "--listen", "unix://", "--managed-daemon");
		}
	}

	/**
	 * Verifies that an option that the reader does not know is refused by name.
	 */
	@Test(expectedExceptions = PolicyRefusal.class, expectedExceptionsMessageRegExp = ".*--frobnicate.*")
	public void unknownOptionRefused() throws IOException, PolicyRefusal
	{
		// Requirement: R-I11
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			CodexParentSession session = new CodexParentSession(cleanup.add(Files.createTempDirectory("codex-policy")));
			session.write("home/.codex/config.toml", LEGACY_WITH_NETWORK);

			session.read("exec", "--frobnicate", "summarize");
		}
	}

	/**
	 * Verifies that a {@code none} entry whose path holds a pattern keeps the commands from reading or writing the
	 * existing paths that the pattern matches, and no others.
	 */
	@Test
	public void denyPatternDeniesMatchingPaths() throws IOException, PolicyRefusal
	{
		// Requirement: R-I11
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			CodexParentSession session = new CodexParentSession(cleanup.add(Files.createTempDirectory("codex-policy")));
			Path secret = Files.createFile(session.project().resolve("secret-1"));
			Path other = Files.createFile(session.project().resolve("public-1"));
			session.write("home/.codex/config.toml", """
				default_permissions = "p"
				[permissions.p]
				extends = ":workspace"
				[permissions.p.filesystem.":workspace_roots"]
				"secret-*" = "none"
				[permissions.p.network]
				enabled = true
				""");

			ParentPolicy policy = session.read("exec", "summarize");

			requireThat(policy.writeDenials(), "writeDenials").contains(secret).doesNotContain(other);
			requireThat(policy.readDenials(), "readDenials").contains(secret).doesNotContain(other);
		}
	}

	/**
	 * Verifies that a deny pattern that the file system cannot match is refused with the pattern named, instead of
	 * stopping the reading with an error that names no setting.
	 */
	@Test(expectedExceptions = PolicyRefusal.class, expectedExceptionsMessageRegExp = ".*name\\[.*cannot match.*")
	public void unmatchableDenyPatternRefused() throws IOException, PolicyRefusal
	{
		// Requirement: R-I11
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			CodexParentSession session = new CodexParentSession(cleanup.add(Files.createTempDirectory("codex-policy")));
			Path pattern = session.folder("project").resolve("name[");
			session.write("home/.codex/config.toml", """
				default_permissions = "p"
				[permissions.p]
				extends = ":workspace"
				[permissions.p.filesystem]
				%s = "none"
				[permissions.p.network]
				enabled = true
				""".formatted(toml(pattern)));

			session.read("exec", "summarize");
		}
	}

	/**
	 * Verifies that a path below a special path that the file system cannot name is refused with the path named, instead
	 * of stopping the reading with an error that names no setting.
	 */
	@Test(expectedExceptions = PolicyRefusal.class, expectedExceptionsMessageRegExp = ".*is not a path.*")
	public void subpathThatIsNotAPathRefused() throws IOException, PolicyRefusal
	{
		// Requirement: R-I11
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			CodexParentSession session = new CodexParentSession(cleanup.add(Files.createTempDirectory("codex-policy")));
			session.write("home/.codex/config.toml", """
				default_permissions = "p"
				[permissions.p]
				extends = ":workspace"
				[permissions.p.filesystem.":workspace_roots"]
				"broken\\u0000name" = "write"
				[permissions.p.network]
				enabled = true
				""");

			session.read("exec", "summarize");
		}
	}

	/**
	 * Returns the bare and absolute argv[0] forms of the Codex Linux sandbox helper.
	 *
	 * @return the helper's argv[0] values
	 */
	@DataProvider
	public Object[][] sandboxHelperArgumentZeros()
	{
		return new Object[][]
		{
			{"codex-linux-sandbox"},
			{"/usr/libexec/codex-linux-sandbox"}
		};
	}

	/**
	 * Verifies that a Codex sandbox helper does not replace the real Codex process as the source of the session's
	 * command line.
	 *
	 * @param argumentZero the helper's argv[0]
	 */
	@Test(dataProvider = "sandboxHelperArgumentZeros")
	public void selectsOuterCodexAfterSandboxHelper(String argumentZero)
	{
		ProcessDescription helper = new ProcessDescription(102, Optional.empty(), Optional.of("/usr/bin/codex"),
			Optional.of(argumentZero), Optional.of(List.of("--sandbox-helper-option")));
		ProcessDescription codex = new ProcessDescription(103, Optional.empty(), Optional.of("/usr/bin/codex"),
			Optional.of("codex"), Optional.of(List.of("exec", "--sandbox=workspace-write", "summarize")));

		Optional<ProcessDescription> selected = CodexParentProcess.nearest(List.of(helper, codex));

		requireThat(selected, "selected").isEqualTo(Optional.of(codex));
	}

	/**
	 * Verifies that the reader parses the outer Codex command line after skipping helper-only options.
	 *
	 * @throws IOException   if the fixture cannot be written
	 * @throws PolicyRefusal if the command line is refused
	 */
	@Test
	public void parsesOuterArgumentsAfterSandboxHelper() throws IOException, PolicyRefusal
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			CodexParentSession session = new CodexParentSession(cleanup.add(Files.createTempDirectory("codex-policy")));
			session.write("home/.codex/config.toml", LEGACY_WITH_NETWORK);

			ParentPolicy policy = session.readForCommandWithSandboxHelper("exec", "--sandbox=workspace-write",
				"summarize");

			requireThat(policy.sandboxed(), "sandboxed").isTrue();
			requireThat(policy.hosts(), "hosts").isEqualTo(HostAccess.ALL);
		}
	}

	/**
	 * Verifies that the policy of a Windows launch, whose command line the system reports as one string with the
	 * executable quoted and an option's value quoted, is the policy of the same arguments given one by one.
	 *
	 * @throws IOException   if the fixture cannot be written
	 * @throws PolicyRefusal if the command line is refused
	 */
	@Test
	public void readsWindowsLaunchArguments() throws IOException, PolicyRefusal
	{
		// Requirement: R-I35
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			CodexParentSession session = new CodexParentSession(cleanup.add(Files.createTempDirectory("codex-policy")));
			session.write("home/.codex/config.toml", "sandbox_mode = \"workspace-write\"\n");

			ParentPolicy launched = session.readWindowsLaunch(
				"\"C:\\Program Files\\Codex\\vendor\\bin\\codex.exe\" exec --sandbox=workspace-write " +
					"-c \"sandbox_workspace_write.network_access=true\" \"summarize this\"");

			ParentPolicy direct = session.read("exec", "--sandbox=workspace-write", "-c",
				"sandbox_workspace_write.network_access=true", "summarize this");
			requireThat(launched, "launched").isEqualTo(direct);
			requireThat(launched.hosts(), "hosts").isEqualTo(HostAccess.ALL);
		}
	}

	/**
	 * Verifies that a session whose Codex process has no arguments that the system can report, as on Windows for a
	 * process that it cannot open or read, is refused with the reason that CAT cannot read the process's command line,
	 * as before.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void refusesCodexWithoutArguments() throws IOException
	{
		// Requirement: R-I35
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			CodexParentSession session = new CodexParentSession(cleanup.add(Files.createTempDirectory("codex-policy")));
			session.write("home/.codex/config.toml", LEGACY_WITH_NETWORK);
			try
			{
				session.readWithoutArguments();
				throw new AssertionError("The policy of a session without readable arguments was read");
			}
			catch (PolicyRefusal e)
			{
				requireThat(e.reason(), "reason").contains("cannot read the command line");
			}
		}
	}

	/**
	 * Verifies that an unknown option on the outer Codex command line is still refused after the helper is skipped.
	 *
	 * @throws IOException   if the fixture cannot be written
	 * @throws PolicyRefusal if the outer command line is refused
	 */
	@Test(expectedExceptions = PolicyRefusal.class, expectedExceptionsMessageRegExp = ".*--frobnicate.*")
	public void refusesUnknownOuterOptionAfterHelper() throws IOException, PolicyRefusal
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			CodexParentSession session = new CodexParentSession(cleanup.add(Files.createTempDirectory("codex-policy")));
			session.write("home/.codex/config.toml", LEGACY_WITH_NETWORK);

			session.readForCommandWithSandboxHelper("exec", "--frobnicate", "summarize");
		}
	}

	/**
	 * Verifies that a Codex executable with another argv[0] remains a host candidate.
	 */
	@Test
	public void unfamiliarArgumentZeroDoesNotSkipCodex()
	{
		ProcessDescription codex = new ProcessDescription(103, Optional.empty(), Optional.of("/usr/bin/codex"),
			Optional.of("codex-next-launcher"), Optional.of(List.of("--frobnicate")));

		Optional<ProcessDescription> selected = CodexParentProcess.nearest(List.of(codex));

		requireThat(selected, "selected").isEqualTo(Optional.of(codex));
	}

	/**
	 * Verifies that a helper without an outer Codex process does not count as the host.
	 *
	 * @param argumentZero the helper's argv[0]
	 */
	@Test(dataProvider = "sandboxHelperArgumentZeros")
	public void noHostAfterSandboxHelper(String argumentZero)
	{
		ProcessDescription helper = new ProcessDescription(102, Optional.empty(), Optional.of("/usr/bin/codex"),
			Optional.of(argumentZero), Optional.of(List.of("--sandbox-helper-option")));

		Optional<ProcessDescription> selected = CodexParentProcess.nearest(List.of(helper));

		requireThat(selected, "selected").isEmpty();
	}

	/**
	 * Verifies that the project's {@code .codex/config.toml} applies when the user trusts the project.
	 */
	@Test
	public void trustedProjectLayerApplies() throws IOException, PolicyRefusal
	{
		// Requirement: R-I11
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			CodexParentSession session = new CodexParentSession(cleanup.add(Files.createTempDirectory("codex-policy")));
			Path projectRoot = session.folder("other/project-root");
			trustProject(session, "trusted", projectRoot);

			ParentPolicy policy = session.read("exec", "summarize");

			requireThat(policy.writeRoots(), "writeRoots").contains(projectRoot);
		}
	}

	/**
	 * Verifies that the project's {@code .codex/config.toml} does not apply when the user does not trust the project.
	 */
	@Test
	public void untrustedProjectLayerIgnored() throws IOException, PolicyRefusal
	{
		// Requirement: R-I11
		// Requirement: R-I27
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			CodexParentSession session = new CodexParentSession(cleanup.add(Files.createTempDirectory("codex-policy")));
			Path projectRoot = session.folder("other/project-root");
			trustProject(session, "untrusted", projectRoot);

			ParentPolicy policy = session.read("exec", "summarize");

			requireThat(policy.writeRoots(), "writeRoots").doesNotContain(projectRoot);
		}
	}

	/**
	 * Writes a user configuration that trusts or distrusts the project, and a project configuration that adds a
	 * writable root.
	 *
	 * @param session    the session
	 * @param trustLevel the project's {@code trust_level}
	 * @param root       the root that the project's configuration adds
	 * @throws IOException if a file cannot be written
	 */
	private static void trustProject(CodexParentSession session, String trustLevel, Path root) throws IOException
	{
		session.write("home/.codex/config.toml", LEGACY_WITH_NETWORK + "\n[projects." + toml(session.project()) +
			"]\ntrust_level = \"" + trustLevel + "\"\n");
		session.write("project/.codex/config.toml", "[sandbox_workspace_write]\nnetwork_access = true\n" +
			"writable_roots = [" + toml(root) + "]\n");
	}

	/**
	 * Returns the machine-wide files that Codex reads as requirements or as managed configuration.
	 *
	 * @return the name of each file
	 */
	@DataProvider
	public Object[][] managedFiles()
	{
		return new Object[][]{{"requirements.toml"}, {"managed_config.toml"}, {"config.toml"}};
	}

	/**
	 * Verifies that a machine-wide file that the reader cannot parse is refused.
	 *
	 * @param name the file's name
	 */
	@Test(dataProvider = "managedFiles", expectedExceptions = PolicyRefusal.class,
		expectedExceptionsMessageRegExp = ".*cannot parse.*")
	public void unparsableManagedFileRefused(String name) throws IOException, PolicyRefusal
	{
		// Requirement: R-I11
		// Requirement: R-I27
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			CodexParentSession session = new CodexParentSession(cleanup.add(Files.createTempDirectory("codex-policy")));
			session.write("home/.codex/config.toml", LEGACY_WITH_NETWORK);
			session.writeSystem(name, "sandbox_mode = [unterminated\n");

			session.read("exec", "summarize");
		}
	}

	/**
	 * Verifies that macOS managed preferences, which the reader cannot parse, are refused.
	 */
	@Test(expectedExceptions = PolicyRefusal.class, expectedExceptionsMessageRegExp = ".*managed preferences.*")
	public void managedPreferencesRefused() throws IOException, PolicyRefusal
	{
		// Requirement: R-I11
		// Requirement: R-I27
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			CodexParentSession session = new CodexParentSession(cleanup.add(Files.createTempDirectory("codex-policy")));
			session.write("home/.codex/config.toml", LEGACY_WITH_NETWORK);
			session.write("managed.plist", "<plist/>");

			session.read("exec", "summarize");
		}
	}

	/**
	 * Verifies that a sandbox whose network is off is refused, and that the fix names both the legacy key and the
	 * permissions profile key that turn it on.
	 */
	@Test(expectedExceptions = PolicyRefusal.class, expectedExceptionsMessageRegExp = ".*network access off.*" +
		"sandbox_workspace_write\\.network_access = true.*\\[permissions\\..*\\.network] enabled = true.*")
	public void networkOffRefused() throws IOException, PolicyRefusal
	{
		// Requirement: R-I11
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			CodexParentSession session = new CodexParentSession(cleanup.add(Files.createTempDirectory("codex-policy")));
			session.write("home/.codex/config.toml", "sandbox_mode = \"workspace-write\"\n");

			session.read("exec", "summarize");
		}
	}

	/**
	 * Verifies that a configuration file below the machine's {@code /tmp}, which the {@code workspace-write} mode lets
	 * the session's commands write, is refused.
	 */
	@Test(expectedExceptions = PolicyRefusal.class, expectedExceptionsMessageRegExp = ".*lets its commands write.*" +
		"config\\.toml.*")
	public void configurationBelowSlashTmpRefused() throws IOException, PolicyRefusal
	{
		// Requirement: R-I11
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			CodexParentSession session = new CodexParentSession(cleanup.add(Files.createTempDirectory("codex-policy")));
			session.write("home/.codex/config.toml", LEGACY_WITH_NETWORK);
			// The folder that holds the session's files, as the machine's temporary folder holds a test's files
			session.slashTmp(session.project().getParent());

			session.read("exec", "summarize");
		}
	}

	/**
	 * Verifies that on Windows the reader takes the machine-wide configuration from the program data folder.
	 */
	@Test
	public void readsWindowsMachineConfiguration() throws IOException, PolicyRefusal
	{
		// Requirement: R-I31
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			CodexParentSession session = new CodexParentSession(cleanup.add(Files.createTempDirectory("codex-policy")));
			Path extra = session.folder("other/extra");
			session.onWindows((key, name) -> Optional.empty());
			session.writeSystem("config.toml", LEGACY_WITH_NETWORK + "writable_roots = [" + toml(extra) + "]\n");

			ParentPolicy policy = session.read("exec", "summarize");

			requireThat(policy.writeRoots(), "writeRoots").contains(extra);
		}
	}

	/**
	 * Verifies that on Windows, which has no machine-wide managed configuration, the reader does not read a file of
	 * that name, as Codex does not.
	 */
	@Test
	public void ignoresWindowsManagedConfig() throws IOException, PolicyRefusal
	{
		// Requirement: R-I31
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			CodexParentSession session = new CodexParentSession(cleanup.add(Files.createTempDirectory("codex-policy")));
			session.write("home/.codex/config.toml", LEGACY_WITH_NETWORK);
			session.onWindows((key, name) -> Optional.empty());
			session.writeSystem("managed_config.toml", "sandbox_mode = [unterminated\n");

			ParentPolicy policy = session.read("exec", "summarize");

			requireThat(policy.sandboxed(), "sandboxed").isTrue();
		}
	}

	/**
	 * Verifies that on Windows the reader refuses requirements that constrain the sandbox when the registry moves the
	 * requirements file, which it reads from where the registry names.
	 */
	@Test(expectedExceptions = PolicyRefusal.class, expectedExceptionsMessageRegExp = ".*allowed_sandbox_modes.*")
	public void readsRequirementsWhereRegistryNamesThem() throws IOException, PolicyRefusal
	{
		// Requirement: R-I31
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			CodexParentSession session = new CodexParentSession(cleanup.add(Files.createTempDirectory("codex-policy")));
			session.write("home/.codex/config.toml", LEGACY_WITH_NETWORK);
			Path relocated = session.write("other/policy/requirements.toml", "allowed_sandbox_modes = [\"read-only\"]\n");
			session.onWindows((key, name) -> Optional.of(relocated.toString()));

			session.read("exec", "summarize");
		}
	}

	/**
	 * Verifies that on Windows the reader refuses a session whose requirements file it cannot locate because the
	 * registry cannot be read, rather than assuming that there are no requirements.
	 */
	@Test(expectedExceptions = PolicyRefusal.class, expectedExceptionsMessageRegExp = ".*error 5.*")
	public void refusesWhenRegistryCannotBeRead() throws IOException, PolicyRefusal
	{
		// Requirement: R-I31
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			CodexParentSession session = new CodexParentSession(cleanup.add(Files.createTempDirectory("codex-policy")));
			session.write("home/.codex/config.toml", LEGACY_WITH_NETWORK);
			session.onWindows((key, name) ->
			{
				throw new IOException("RegGetValueW failed with error 5");
			});

			session.read("exec", "summarize");
		}
	}

	/**
	 * Verifies that on Windows the reader refuses a registry value that names a relative path, which Codex refuses.
	 */
	@Test(expectedExceptions = PolicyRefusal.class, expectedExceptionsMessageRegExp = ".*policy.requirements\\.toml.*")
	public void refusesRelativeRequirementsPath() throws IOException, PolicyRefusal
	{
		// Requirement: R-I31
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			CodexParentSession session = new CodexParentSession(cleanup.add(Files.createTempDirectory("codex-policy")));
			session.write("home/.codex/config.toml", LEGACY_WITH_NETWORK);
			session.onWindows((key, name) -> Optional.of("policy\\requirements.toml"));

			session.read("exec", "summarize");
		}
	}

	/**
	 * Verifies that on Windows the reader refuses a session without a {@code ProgramData} variable, because the
	 * machine-wide files that it reads from the fallback folder may not be the ones that Codex reads.
	 */
	@Test(expectedExceptions = PolicyRefusal.class, expectedExceptionsMessageRegExp =
		"(?s).*ProgramData environment variable is unset.*Set the ProgramData environment variable.*")
	public void refusesWhenProgramDataIsUnknown() throws IOException, PolicyRefusal
	{
		// Requirement: R-I31
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			CodexParentSession session = new CodexParentSession(cleanup.add(Files.createTempDirectory("codex-policy")));
			session.write("home/.codex/config.toml", LEGACY_WITH_NETWORK);
			session.onWindowsWithoutProgramData();

			session.read("exec", "summarize");
		}
	}
}
