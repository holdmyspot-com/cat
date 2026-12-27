package com.holdmyspot.cat.common.runner.login.test;

import static com.holdmyspot.cat.common.runner.login.test.LoginFixtures.ACCOUNT_ID;
import static com.holdmyspot.cat.common.runner.login.test.LoginFixtures.REFRESH_TOKEN;
import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_16LE;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.testng.Assert.expectThrows;

import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.runner.login.AgeFile;
import com.holdmyspot.cat.common.runner.login.CodexKeyring;
import com.holdmyspot.cat.common.runner.login.CodexLoginPlan;
import com.holdmyspot.cat.common.runner.login.CodexLoginService;
import com.holdmyspot.cat.common.runner.login.CodexLoginSource;
import com.holdmyspot.cat.common.runner.login.CodexStoredLogin;
import com.holdmyspot.cat.common.runner.login.LinuxSecretService;
import com.holdmyspot.cat.common.runner.login.LoginRefusal;
import com.holdmyspot.cat.common.runner.login.MacosKeychain;
import com.holdmyspot.cat.common.runner.login.WindowsCredentials;
import com.holdmyspot.cat.common.runner.policy.HostAccess;
import com.holdmyspot.cat.common.runner.policy.ParentPolicy;
import com.holdmyspot.cat.common.test.NpmInstalls;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import org.testng.annotations.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Tests that {@link CodexLoginSource} and the keyrings read the login that Codex keeps for a source's Codex folder,
 * read-only: the item of the Linux Secret Service, the Windows credential and age file, and the macOS Keychain through
 * the user's own {@code codex}, and that {@code auto} prefers the item and falls back to {@code auth.json}.
 */
public final class CodexLoginSourceTest
{
	private static final Platform LINUX = Platform.detect("Linux", "amd64");
	private static final Platform MACOS = Platform.detect("Mac OS X", "aarch64");
	private static final Platform WINDOWS = Platform.detect("Windows 11", "amd64");
	private static final Instant LATER = Instant.parse("2030-01-01T00:00:00Z");
	private static final JsonMapper JSON = JsonMapper.builder().build();

	/**
	 * Creates the test.
	 */
	public CodexLoginSourceTest()
	{
	}

	/**
	 * Verifies that the account of a Codex folder's item is {@code cli|} and the first 16 hexadecimal digits of the
	 * SHA-256 of its canonical path, against a value computed by hand with {@code sha256sum}.
	 */
	@Test
	public void accountHashesCanonicalHome()
	{
		// Requirement: R-I15, R-I19
		// printf '%s' /home/user/.codex | sha256sum
		requireThat(CodexLoginSource.account("/home/user/.codex"), "account").isEqualTo("cli|59448a44901f7128");
		requireThat(LinuxSecretService.attributes("/home/user/.codex"), "attributes").
			isEqualTo(Map.of("service", "Codex Auth", "username", "cli|59448a44901f7128"));
		requireThat(WindowsCredentials.target("/home/user/.codex"), "target").
			isEqualTo("secrets|59448a44901f7128.codex");
	}

	/**
	 * Verifies that a Codex folder's canonical path is its real path, with Windows's {@code \\?\} prefix there.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void canonicalHomeIsRealPath() throws IOException
	{
		// Requirement: R-I15, R-I19
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(Files.createTempDirectory("login-canonical-"));
			String real = home.toRealPath().toString();
			requireThat(CodexLoginSource.canonical(home, LINUX), "linux").isEqualTo(real);
			requireThat(CodexLoginSource.canonical(home, WINDOWS), "windows").isEqualTo("\\\\?\\" + real);
		}
	}

	/**
	 * A Secret Service double that holds one item and records the attributes that it is asked for.
	 */
	private static final class Items implements LinuxSecretService.SecretItems
	{
		private final String value;
		private final boolean locked;
		private final List<Map<String, String>> searches = new ArrayList<>();

		/**
		 * Creates a double.
		 *
		 * @param value  the item's value, or null if it holds no item
		 * @param locked {@code true} if the item is locked
		 */
		Items(String value, boolean locked)
		{
			this.value = value;
			this.locked = locked;
		}

		@Override
		public LinuxSecretService.Found search(Map<String, String> attributes)
		{
			searches.add(attributes);
			if (value == null)
				return new LinuxSecretService.Found(List.of(), List.of());
			if (locked)
				return new LinuxSecretService.Found(List.of(), List.of("/org/freedesktop/secrets/collection/login/1"));
			return new LinuxSecretService.Found(List.of("/org/freedesktop/secrets/collection/login/1"), List.of());
		}

		@Override
		public byte[] secret(String item)
		{
			return value.getBytes(UTF_8);
		}
	}

	/**
	 * Verifies that the Linux keyring searches the item by Codex's service and account and parses its value, and that
	 * a locked item or a failing service is a refusal naming the keyring and the folder.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void linuxItemParses() throws IOException
	{
		// Requirement: R-I15, R-I19
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path codex = cleanup.add(Files.createTempDirectory("login-linux-"));
			String token = LoginFixtures.accessToken("linux", LATER);
			Items items = new Items(LoginFixtures.signIn(token), false);
			LinuxSecretService keyring = new LinuxSecretService(LINUX, items);

			requireThat(keyring.holds(codex), "holds").isTrue();
			CodexStoredLogin login = keyring.read(codex);
			requireThat(login.signIn(), "signIn").isTrue();
			requireThat(login.secret(), "secret").isEqualTo(token);
			requireThat(login.accountId(), "accountId").isEqualTo(Optional.of(ACCOUNT_ID));
			requireThat(items.searches.getFirst(), "attributes").
				isEqualTo(LinuxSecretService.attributes(codex.toRealPath().toString()));

			LoginRefusal locked = expectThrows(LoginRefusal.class,
				() -> new LinuxSecretService(LINUX, new Items(LoginFixtures.signIn(token), true)).read(codex));
			requireThat(locked.getMessage(), "locked").contains(keyring.name()).contains(codex.toString()).
				contains("locked").doesNotContain(token);

			LinuxSecretService failing = new LinuxSecretService(LINUX, new LinuxSecretService.SecretItems()
			{
				@Override
				public LinuxSecretService.Found search(Map<String, String> attributes) throws IOException
				{
					throw new IOException("org.freedesktop.DBus.Error.ServiceUnknown");
				}

				@Override
				public byte[] secret(String item) throws IOException
				{
					throw new IOException("unused");
				}
			});
			LoginRefusal failure = expectThrows(LoginRefusal.class, () -> failing.read(codex));
			requireThat(failure.getMessage(), "failure").contains(failing.name()).contains(codex.toString());
		}
	}

	/**
	 * Verifies that age decryption matches the scrypt vector of the C2SP "CCTV" age test suite.
	 *
	 * @throws IOException              if the vector cannot be read
	 * @throws NoSuchAlgorithmException if SHA-256 is unavailable
	 */
	@Test
	public void ageMatchesVector() throws IOException, NoSuchAlgorithmException
	{
		// Requirement: R-I15, R-I19
		byte[] file = LoginFixtures.resource("cctv-scrypt.age");
		byte[] plaintext = AgeFile.decrypt(file, "password".getBytes(UTF_8));
		requireThat(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(plaintext)), "payload").
			isEqualTo("013f54400c82da08037759ada907a8b864e97de81c088a182062c4b5622fd2ab");

		LoginRefusal wrong = expectThrows(LoginRefusal.class,
			() -> AgeFile.decrypt(file, "wrong".getBytes(UTF_8)));
		requireThat(wrong.getMessage(), "wrong").doesNotContain("password");
	}

	/**
	 * Verifies that the Windows keyring reads the passphrase from the credential of Codex's target name, decrypts the
	 * age file with it and reads the login from the secrets file that the age file holds, as Codex writes it, that a
	 * secrets file of a newer version is a refusal, and that a failing store is a refusal naming the keyring and the
	 * folder.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void windowsCredentialDecryptsAgeFile() throws IOException
	{
		// Requirement: R-I15, R-I19
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path codex = cleanup.add(Files.createTempDirectory("login-windows-"));
			Path age = Files.createDirectories(codex.resolve("secrets")).resolve("codex_auth.age");
			Files.write(age, LoginFixtures.resource("windows-login.age"));
			byte[] before = Files.readAllBytes(age);
			List<String> targets = new ArrayList<>();
			WindowsCredentials keyring = new WindowsCredentials(WINDOWS, target ->
			{
				targets.add(target);
				return Optional.of("fixture-windows-passphrase".getBytes(UTF_16LE));
			});

			requireThat(keyring.holds(codex), "holds").isTrue();
			CodexStoredLogin login = keyring.read(codex);
			requireThat(login.secret(), "secret").isEqualTo("fixture-windows-access");
			requireThat(login.accountId(), "accountId").isEqualTo(Optional.of("windows-account"));
			requireThat(targets.getFirst(), "target").
				isEqualTo(WindowsCredentials.target("\\\\?\\" + codex.toRealPath()));
			requireThat(Arrays.equals(Files.readAllBytes(age), before), "unchanged").isTrue();

			WindowsCredentials empty = new WindowsCredentials(WINDOWS, _ -> Optional.empty());
			requireThat(empty.holds(codex), "emptyHolds").isFalse();

			WindowsCredentials failing = new WindowsCredentials(WINDOWS, _ ->
			{
				throw new IOException("CredReadW failed with error 5");
			});
			LoginRefusal failure = expectThrows(LoginRefusal.class, () -> failing.read(codex));
			requireThat(failure.getMessage(), "failure").contains(failing.name()).contains(codex.toString());

			WindowsCredentials wrong = new WindowsCredentials(WINDOWS,
				_ -> Optional.of("other".getBytes(UTF_16LE)));
			LoginRefusal wrongPassphrase = expectThrows(LoginRefusal.class, () -> wrong.read(codex));
			requireThat(wrongPassphrase.getMessage(), "wrongPassphrase").contains(age.toString()).
				doesNotContain("fixture-windows");

			Files.write(age, LoginFixtures.resource("windows-login-newer.age"));
			LoginRefusal newer = expectThrows(LoginRefusal.class, () -> keyring.read(codex));
			requireThat(newer.getMessage(), "newer").contains(age.toString()).contains("version 2").
				doesNotContain("fixture-windows");
		}
	}

	/**
	 * Verifies that {@code auto} reads the keyring's item when it exists and {@code auth.json} otherwise.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void autoPrefersItem() throws IOException
	{
		// Requirement: R-I15, R-I19
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(Files.createTempDirectory("login-auto-"));
			Path codex = Files.createDirectory(home.resolve(".codex"));
			LoginFixtures.writeReadOnly(codex.resolve(CodexLoginSource.LOGIN_FILE),
				LoginFixtures.apiKey("sk-fixture-file"));
			CodexLoginPlan.Stored plan = new CodexLoginPlan.Stored(home, codex, CodexLoginPlan.Store.AUTO);

			LoginFixtures.Keyring keyring = new LoginFixtures.Keyring(null);
			CodexLoginSource source = new CodexLoginSource(keyring);
			requireThat(source.inKeyring(plan), "inKeyringWithoutItem").isFalse();
			requireThat(source.read(plan, false).secret(), "fileSecret").isEqualTo("sk-fixture-file");

			keyring.set(LoginFixtures.apiKey("sk-fixture-item"));
			boolean inKeyring = source.inKeyring(plan);
			requireThat(inKeyring, "inKeyringWithItem").isTrue();
			requireThat(source.read(plan, inKeyring).secret(), "itemSecret").isEqualTo("sk-fixture-item");
		}
	}

	/**
	 * A process double whose output is fixed and whose input is recorded.
	 */
	private static final class FixedProcess extends Process
	{
		private final ByteArrayOutputStream input = new ByteArrayOutputStream();
		private final InputStream output;
		private final int status;

		/**
		 * Creates a process.
		 *
		 * @param output what the process prints
		 * @param status the process's exit status
		 */
		FixedProcess(String output, int status)
		{
			this.output = new ByteArrayInputStream(output.getBytes(UTF_8));
			this.status = status;
		}

		@Override
		public OutputStream getOutputStream()
		{
			return input;
		}

		@Override
		public InputStream getInputStream()
		{
			return output;
		}

		@Override
		public InputStream getErrorStream()
		{
			return InputStream.nullInputStream();
		}

		@Override
		public int waitFor()
		{
			return status;
		}

		@Override
		public boolean waitFor(long timeout, TimeUnit unit)
		{
			return true;
		}

		@Override
		public int exitValue()
		{
			return status;
		}

		@Override
		public void destroy()
		{
		}
	}

	/**
	 * Verifies that the macOS keyring asks {@code security} whether the item exists and asks the user's
	 * {@code codex} app-server for the token with {@code includeToken} true and {@code refreshToken} false, and that a
	 * failing {@code security} is a refusal naming the keyring and the folder.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void macosAsksAppServer() throws IOException
	{
		// Requirement: R-I15, R-I19
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path codex = cleanup.add(Files.createTempDirectory("login-macos-"));
			Path program = codex.resolve("codex");
			String token = LoginFixtures.accessToken("macos", LATER);
			List<List<String>> commands = new ArrayList<>();
			List<Map<String, String>> environments = new ArrayList<>();
			List<FixedProcess> processes = new ArrayList<>();
			MacosKeychain keychain = new MacosKeychain(Optional.of(program), Map.of("PATH", "/usr/bin"), MACOS,
				(command, environment) ->
				{
					commands.add(command);
					environments.add(environment);
					FixedProcess process;
					if (command.getFirst().equals(MacosKeychain.SECURITY))
						process = new FixedProcess("keychain: \"login.keychain-db\"\n", 0);
					else
					{
						process = new FixedProcess("""
							{"id":1,"result":{"userAgent":"codex"}}
							{"method":"account/updated","params":{}}
							{"id":2,"result":{"authMethod":"chatgpt","authToken":"%s","requiresOpenaiAuth":true}}
							""".formatted(token), 0);
					}
					processes.add(process);
					return process;
				}, () -> ParentPolicy.UNSANDBOXED);

			requireThat(keychain.holds(codex), "holds").isTrue();
			requireThat(commands.getFirst(), "security").isEqualTo(List.of(MacosKeychain.SECURITY,
				"find-generic-password", "-s", CodexKeyring.SERVICE, "-a",
				CodexLoginSource.account(codex.toRealPath().toString())));

			CodexStoredLogin login = keychain.read(codex);
			requireThat(login.secret(), "secret").isEqualTo(token);
			requireThat(login.signIn(), "signIn").isTrue();
			requireThat(commands.get(1), "appServer").isEqualTo(List.of(program.toString(), "app-server"));
			requireThat(environments.get(1).get("CODEX_HOME"), "codexHome").isEqualTo(codex.toString());
			JsonNode request = null;
			for (String line : processes.get(1).input.toString(UTF_8).split("\n"))
			{
				JsonNode message = JSON.readTree(line);
				if (message.path("method").asString("").equals("getAuthStatus"))
					request = message;
			}
			requireThat(request, "getAuthStatus").isNotNull();
			requireThat(request.path("params").path("includeToken").asBoolean(false), "includeToken").isTrue();
			requireThat(request.path("params").path("refreshToken").asBoolean(true), "refreshToken").isFalse();
			requireThat(login.toString(), "login").doesNotContain(token).doesNotContain(REFRESH_TOKEN);

			MacosKeychain failing = new MacosKeychain(Optional.of(program), Map.of(), MACOS,
				(_, _) -> new FixedProcess("", 51), () -> ParentPolicy.UNSANDBOXED);
			LoginRefusal failure = expectThrows(LoginRefusal.class, () -> failing.holds(codex));
			requireThat(failure.getMessage(), "failure").contains(failing.name()).contains(codex.toString());

			MacosKeychain absent = new MacosKeychain(Optional.of(program), Map.of(), MACOS,
				(_, _) -> new FixedProcess("", 44), () -> ParentPolicy.UNSANDBOXED);
			requireThat(absent.holds(codex), "absentHolds").isFalse();
			LoginRefusal noCodex = expectThrows(LoginRefusal.class,
				() -> new MacosKeychain(Optional.empty(), Map.of(), MACOS, (_, _) -> new FixedProcess("", 0),
					() -> ParentPolicy.UNSANDBOXED).read(codex));
			requireThat(noCodex.getMessage(), "noCodex").contains(codex.toString());
		}
	}

	/**
	 * Verifies that on macOS the Keychain is read through the native program of a {@code codex} that npm installed,
	 * with the variables that npm's launcher sets, and that a missing platform package is a refusal that says how to
	 * reinstall Codex.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void macosAsksAppServerOfNpmCodex() throws IOException
	{
		// Requirement: R-I62
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("login-macos-npm-")).toRealPath();
			Path codex = Files.createDirectory(root.resolve("codex-home"));
			NpmInstalls.Codex npm = NpmInstalls.codex(root.resolve("bin"), root.resolve("lib/node_modules"), MACOS);
			String token = LoginFixtures.accessToken("macos", LATER);
			List<List<String>> commands = new ArrayList<>();
			List<Map<String, String>> environments = new ArrayList<>();
			MacosKeychain keychain = new MacosKeychain(Optional.of(npm.command()), Map.of("PATH", "/usr/bin"), MACOS,
				(command, environment) ->
				{
					commands.add(command);
					environments.add(environment);
					return new FixedProcess("""
						{"id":1,"result":{"userAgent":"codex"}}
						{"id":2,"result":{"authMethod":"chatgpt","authToken":"%s","requiresOpenaiAuth":true}}
						""".formatted(token), 0);
				}, () -> ParentPolicy.UNSANDBOXED);

			requireThat(keychain.read(codex).secret(), "secret").isEqualTo(token);
			requireThat(commands.getFirst(), "appServer").isEqualTo(List.of(npm.program().toString(), "app-server"));
			requireThat(environments.getFirst().get("CODEX_MANAGED_PACKAGE_ROOT"), "root").
				isEqualTo(npm.root().toString());
			requireThat(environments.getFirst().get("CODEX_MANAGED_BY_NPM"), "npm").isEqualTo("1");
			requireThat(environments.getFirst().get("CODEX_HOME"), "codexHome").isEqualTo(codex.toString());

			Files.delete(npm.program());
			LoginRefusal missing = expectThrows(LoginRefusal.class, () -> keychain.read(codex));
			requireThat(missing.getMessage(), "missing").contains("Missing optional dependency @openai/codex-darwin-arm64").
				contains("npm install -g @openai/codex@latest");
		}
	}

	/**
	 * Verifies that on macOS a {@code codex} that the sandboxed top-level session's commands may change, itself or the
	 * file behind a link to it, is never started, and that one they cannot change is.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void macosRefusesWritableCodex() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("login-macos-trust-")).toRealPath();
			Path writable = Files.createDirectory(root.resolve("writable"));
			Path bin = Files.createDirectory(root.resolve("bin"));
			Path writableCodex = executable(writable.resolve("codex"), "#!/bin/sh\n");
			Path link = Files.createSymbolicLink(bin.resolve("codex"), writableCodex);
			Path fixedCodex = executable(Files.createDirectory(root.resolve("fixed")).resolve("codex"), "#!/bin/sh\n");
			List<List<String>> commands = new ArrayList<>();
			ParentPolicy policy = writing(writable);

			for (Path codex : List.of(writableCodex, link))
			{
				LoginRefusal refusal = expectThrows(LoginRefusal.class,
					() -> recordingKeychain(codex, () -> policy, commands).read(root));
				requireThat(refusal.getMessage(), "message").contains("will not start " + codex + " outside the sandbox");
				requireThat(commands, "commands").isEmpty();
			}

			recordingKeychain(fixedCodex, () -> policy, commands).read(root);
			requireThat(commands, "commands").isEqualTo(List.of(List.of(fixedCodex.toString(), "app-server")));
		}
	}

	/**
	 * Verifies that on macOS a {@code codex} named by a relative path is never started for a sandboxed top-level
	 * session, since the folder that it is run from decides which file it names.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void macosRefusesRelativeCodex() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("login-macos-relative-")).toRealPath();
			List<List<String>> commands = new ArrayList<>();
			MacosKeychain keychain = recordingKeychain(Path.of("tools/codex"), () -> writing(root), commands);

			LoginRefusal refusal = expectThrows(LoginRefusal.class, () -> keychain.read(root));

			requireThat(refusal.getMessage(), "message").contains(Path.of("tools/codex").toString()).
				contains("relative");
			requireThat(commands, "commands").isEmpty();
		}
	}

	/**
	 * Verifies that on macOS no {@code codex} is started when the top-level session's policy cannot be read, since CAT
	 * then cannot tell whether that session's commands may have changed it.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void macosRefusesUnreadPolicy() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("login-macos-unread-")).toRealPath();
			Path codex = executable(root.resolve("codex"), "#!/bin/sh\n");
			List<List<String>> commands = new ArrayList<>();
			MacosKeychain keychain = recordingKeychain(codex, () ->
			{
				throw new IOException("settings are unreadable");
			}, commands);

			LoginRefusal refusal = expectThrows(LoginRefusal.class, () -> keychain.read(root));

			requireThat(refusal.getMessage(), "message").contains(codex.toString()).contains("settings are unreadable");
			requireThat(commands, "commands").isEmpty();
		}
	}

	/**
	 * Verifies that on macOS a {@code codex} that an earlier reading of the top-level session's policy let its commands
	 * change is not started, although the readings' intersection no longer lets them.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void macosChecksEachPolicyReading() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("login-macos-readings-")).toRealPath();
			Path writable = Files.createDirectory(root.resolve("writable"));
			Path codex = executable(writable.resolve("codex"), "#!/bin/sh\n");
			ParentPolicy current = writing(Files.createDirectory(root.resolve("session")));
			CodexLoginService.TopLevelPolicy topLevel = new CodexLoginService.TopLevelPolicy()
			{
				@Override
				public ParentPolicy read()
				{
					return current;
				}

				@Override
				public List<ParentPolicy> readings()
				{
					return List.of(writing(writable), current);
				}
			};
			List<List<String>> commands = new ArrayList<>();

			expectThrows(LoginRefusal.class, () -> recordingKeychain(codex, topLevel, commands).read(root));

			requireThat(commands, "commands").isEmpty();
		}
	}

	/**
	 * Verifies that the macOS source of the system applies the top-level session's policy to the {@code codex} that it
	 * finds on {@code PATH}, and starts nothing that the session's commands may change.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void macosSystemRefusesWritableCodex() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("login-macos-path-")).toRealPath();
			Path writable = Files.createDirectory(root.resolve("writable"));
			Path marker = root.resolve("started");
			Path codex = executable(writable.resolve("codex"), "#!/bin/sh\n: > '" + marker + "'\n");
			CodexLoginSource source = CodexLoginSource.system(MACOS, Map.of("PATH", writable.toString()),
				() -> writing(writable));

			LoginRefusal refusal = expectThrows(LoginRefusal.class, () -> source.keyring().read(root));

			requireThat(refusal.getMessage(), "message").contains("will not start " + codex + " outside the sandbox");
			requireThat(Files.exists(marker), "started").isFalse();
		}
	}

	/**
	 * Returns a macOS keyring that records the commands that it would start, each of which answers with a sign-in.
	 *
	 * @param codex    the {@code codex} that the keyring runs
	 * @param topLevel reads the top-level session's policy
	 * @param commands receives each command
	 * @return the keyring
	 */
	private static MacosKeychain recordingKeychain(Path codex, CodexLoginService.TopLevelPolicy topLevel,
		List<List<String>> commands)
	{
		return new MacosKeychain(Optional.of(codex), Map.of("PATH", "/usr/bin"), MACOS, (command, _) ->
		{
			commands.add(command);
			return new FixedProcess("""
				{"id":1,"result":{"userAgent":"codex"}}
				{"id":2,"result":{"authMethod":"chatgpt","authToken":"%s","requiresOpenaiAuth":true}}
				""".formatted(LoginFixtures.accessToken("macos", LATER)), 0);
		}, topLevel);
	}

	/**
	 * Returns the policy of a sandboxed session whose commands may write one folder.
	 *
	 * @param folder the absolute folder
	 * @return the policy
	 */
	private static ParentPolicy writing(Path folder)
	{
		return new ParentPolicy(true, List.of(folder), List.of(), List.of(), List.of(), HostAccess.NONE, false, false,
			List.of());
	}

	/**
	 * Creates an executable file.
	 *
	 * @param file    the file
	 * @param content the file's text
	 * @return the file
	 * @throws IOException if the file cannot be created
	 */
	private static Path executable(Path file, String content) throws IOException
	{
		Files.writeString(file, content);
		if (!file.toFile().setExecutable(true))
			throw new IOException("Cannot make " + file + " executable");
		return file;
	}

	/**
	 * Verifies that a stored sign-in whose token states an expiry in the past is expired.
	 *
	 * @throws IOException if the login cannot be parsed
	 */
	@Test
	public void signInExpiry() throws IOException
	{
		// Requirement: R-I15, R-I19
		Instant now = Instant.parse("2026-11-26T12:00:00Z");
		CodexStoredLogin expired = CodexStoredLogin.parse(LoginFixtures.signIn(LoginFixtures.accessToken("old",
			now.minus(Duration.ofSeconds(1)))), "fixture");
		requireThat(expired.expired(now), "expired").isTrue();
		CodexStoredLogin current = CodexStoredLogin.parse(LoginFixtures.signIn(LoginFixtures.accessToken("new",
			now.plus(Duration.ofHours(1)))), "fixture");
		requireThat(current.expired(now), "current").isFalse();
	}
}
