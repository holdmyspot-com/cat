package com.holdmyspot.cat.common.runner.login.test;

import static com.holdmyspot.cat.common.runner.login.test.LoginFixtures.ACCOUNT_ID;
import static com.holdmyspot.cat.common.runner.login.test.LoginFixtures.REFRESH_TOKEN;
import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.testng.Assert.expectThrows;

import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.runner.login.CodexLoginClient;
import com.holdmyspot.cat.common.runner.login.CodexLoginPlan;
import com.holdmyspot.cat.common.runner.login.CodexLoginService;
import com.holdmyspot.cat.common.runner.login.CodexLoginSource;
import com.holdmyspot.cat.common.runner.login.LoginFolderRefusal;
import com.holdmyspot.cat.common.runner.login.LoginRefusal;
import com.holdmyspot.cat.common.runner.policy.HostAccess;
import com.holdmyspot.cat.common.runner.policy.ParentPolicy;
import com.holdmyspot.cat.common.test.WindowsShares;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.InstantSource;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;
import org.testng.SkipException;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;

/**
 * Tests that the login service of a request server serves each nested session a token of the source's login, and
 * nothing else: it reads a sign-in read-only and never serves its refresh token, runs a token command once per
 * interval with the source home as its home, refuses a request without a session's credential, and opens a keyring
 * login only when the top-level session can itself reach the keyring.
 */
public final class CodexLoginServiceTest
{
	private static final Instant NOW = Instant.parse("2026-11-26T12:00:00Z");
	private static final ParentPolicy NO_LOCAL_SERVICES = new ParentPolicy(true, List.of(), List.of(), List.of(),
		List.of(), HostAccess.ALL, false, false, List.of());

	/**
	 * Creates the test.
	 */
	public CodexLoginServiceTest()
	{
	}

	/**
	 * A source home and its Codex folder.
	 *
	 * @param home  the source home
	 * @param codex the source's Codex folder
	 */
	private record Source(Path home, Path codex)
	{
		/**
		 * Returns the plan that reads the source's stored login.
		 *
		 * @param store where the source keeps its login
		 * @return the plan
		 */
		CodexLoginPlan.Stored stored(CodexLoginPlan.Store store)
		{
			return new CodexLoginPlan.Stored(home, codex, store);
		}
	}

	/**
	 * Creates a source home.
	 *
	 * @param cleanup deletes the fixture
	 * @return the source
	 * @throws IOException if it cannot be created
	 */
	private static Source source(TemporaryDirectories cleanup) throws IOException
	{
		Path home = cleanup.add(Files.createTempDirectory("login-source-")).toRealPath();
		return new Source(home, Files.createDirectory(home.resolve(".codex")));
	}

	/**
	 * Creates a folder whose path is short enough to hold a login service's socket, in the place that a short folder
	 * exists on the platform. A test that starts a service below a deep folder passes it as the fallback, so that the
	 * service reads and sweeps no folder that the machine's user owns.
	 *
	 * @param cleanup deletes the folder
	 * @return the folder
	 * @throws IOException if it cannot be created
	 */
	private static Path shortFolder(TemporaryDirectories cleanup) throws IOException
	{
		return cleanup.add(LoginFixtures.shortFolder("login-short-"));
	}

	/**
	 * Starts a service in a folder of a fixture.
	 *
	 * @param cleanup  deletes the fixture
	 * @param topLevel reads the top-level session's policy
	 * @param source   reads the source's stored login
	 * @param clock    the service's clock
	 * @return the service
	 * @throws IOException if it cannot start
	 */
	private static CodexLoginService start(TemporaryDirectories cleanup, CodexLoginService.TopLevelPolicy topLevel,
		CodexLoginSource source, InstantSource clock) throws IOException
	{
		Path server = cleanup.add(Files.createTempDirectory("login-server-"));
		return CodexLoginService.start(List.of(server, shortFolder(cleanup)), topLevel, source, Platform.current(),
			Map.of(), clock);
	}

	/**
	 * Opens a session's login.
	 *
	 * @param service the service
	 * @param plan    the login
	 * @return the answer
	 * @throws IOException if the login is refused
	 */
	private static CodexLoginClient.Opened open(CodexLoginService service, CodexLoginPlan plan) throws IOException
	{
		Map<String, String> variables = service.runnerVariables(List.of(ParentPolicy.UNSANDBOXED));
		return CodexLoginClient.open(service.socket(), variables.get(CodexLoginService.KEY_VARIABLE), plan);
	}

	/**
	 * Verifies that a ChatGPT sign-in in a read-only {@code auth.json} serves its access token and never its refresh
	 * token, leaves the file byte-identical, and serves a changed token at the next request.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void servesSignInAccessToken() throws IOException
	{
		// Requirement: R-I15, R-I19
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Source source = source(cleanup);
			Path login = source.codex().resolve(CodexLoginSource.LOGIN_FILE);
			String first = LoginFixtures.accessToken("first", NOW.plus(Duration.ofDays(1)));
			LoginFixtures.writeReadOnly(login, LoginFixtures.signIn(first));
			byte[] before = Files.readAllBytes(login);
			try (CodexLoginService service = start(cleanup, () -> ParentPolicy.UNSANDBOXED,
				new CodexLoginSource(new LoginFixtures.Keyring(null)), () -> NOW))
			{
				CodexLoginClient.Opened opened = open(service, source.stored(CodexLoginPlan.Store.FILE));
				requireThat(opened.signIn(), "signIn").isTrue();
				requireThat(opened.accountId(), "accountId").isEqualTo(Optional.of(ACCOUNT_ID));
				requireThat(opened.inKeyring(), "inKeyring").isFalse();

				String token = CodexLoginClient.token(service.socket(), opened.credential());
				requireThat(token, "token").isEqualTo(first);
				requireThat(token, "token").doesNotContain(REFRESH_TOKEN);
				requireThat(Arrays.equals(Files.readAllBytes(login), before), "unchanged").isTrue();

				String second = LoginFixtures.accessToken("second", NOW.plus(Duration.ofDays(1)));
				LoginFixtures.writeReadOnly(login, LoginFixtures.signIn(second));
				requireThat(CodexLoginClient.token(service.socket(), opened.credential()), "renewed").
					isEqualTo(second);
			}
		}
	}

	/**
	 * Verifies that a request with no session's credential, a wrong one or an ended session's gets no token, and that
	 * a login opens only with the key of the server's runners.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void refusesWithoutCredential() throws IOException
	{
		// Requirement: R-I15, R-I19
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Source source = source(cleanup);
			String key = "sk-fixture-service-key";
			LoginFixtures.writeReadOnly(source.codex().resolve(CodexLoginSource.LOGIN_FILE), LoginFixtures.apiKey(key));
			try (CodexLoginService service = start(cleanup, () -> ParentPolicy.UNSANDBOXED,
				new CodexLoginSource(new LoginFixtures.Keyring(null)), () -> NOW))
			{
				CodexLoginClient.Opened opened = open(service, source.stored(CodexLoginPlan.Store.FILE));
				requireThat(opened.signIn(), "signIn").isFalse();
				requireThat(CodexLoginClient.token(service.socket(), opened.credential()), "token").isEqualTo(key);

				for (String credential : List.of("", "wrong-credential", opened.credential() + "x"))
				{
					LoginRefusal refusal = expectThrows(LoginRefusal.class,
						() -> CodexLoginClient.token(service.socket(), credential));
					requireThat(refusal.getMessage(), "refusal").doesNotContain(key);
				}
				LoginRefusal wrongKey = expectThrows(LoginRefusal.class, () -> CodexLoginClient.open(service.socket(),
					"wrong-key", source.stored(CodexLoginPlan.Store.FILE)));
				requireThat(wrongKey.getMessage(), "wrongKey").doesNotContain(key);

				CodexLoginClient.close(service.socket(), opened.credential());
				LoginRefusal ended = expectThrows(LoginRefusal.class,
					() -> CodexLoginClient.token(service.socket(), opened.credential()));
				requireThat(ended.getMessage(), "ended").doesNotContain(key);
			}
		}
	}

	/**
	 * Verifies that the socket is in a folder that its owner alone may use, which the service removes when it closes.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void socketFolderIsOwnerOnly() throws IOException
	{
		// Requirement: R-I15, R-I19
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path folder;
			try (CodexLoginService service = start(cleanup, () -> ParentPolicy.UNSANDBOXED,
				new CodexLoginSource(new LoginFixtures.Keyring(null)), () -> NOW))
			{
				folder = service.folder();
				requireThat(service.socket().getParent(), "socketFolder").isEqualTo(folder);
				requireThat(LoginFixtures.ownerOnly(folder), "ownerOnly").isTrue();
				requireThat(service.runnerVariables(List.of(ParentPolicy.UNSANDBOXED)).keySet(), "runnerVariables").
					containsExactly(List.of(CodexLoginService.SOCKET_VARIABLE, CodexLoginService.KEY_VARIABLE,
						CodexLoginService.FOLDER_VARIABLE));
			}
			requireThat(Files.exists(folder), "folderExists").isFalse();
		}
	}

	/**
	 * Verifies that a service whose folder's parent has a path too long for a socket's address, as a project's session
	 * directory can, still starts and serves, with its socket in an owner-only folder whose path a socket's address
	 * holds.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void startsBelowLongParent() throws IOException
	{
		// Requirement: R-I15
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Source source = source(cleanup);
			String key = "sk-fixture-long-parent";
			LoginFixtures.writeReadOnly(source.codex().resolve(CodexLoginSource.LOGIN_FILE), LoginFixtures.apiKey(key));
			Path parent = cleanup.add(Files.createTempDirectory("login-server-"));
			while (parent.toAbsolutePath().toString().getBytes(UTF_8).length <= 120)
				parent = Files.createDirectory(parent.resolve("a-folder-of-a-project"));
			try (CodexLoginService service = CodexLoginService.start(List.of(parent, shortFolder(cleanup)),
				() -> ParentPolicy.UNSANDBOXED, new CodexLoginSource(new LoginFixtures.Keyring(null)),
				Platform.current(), Map.of(), () -> NOW))
			{
				requireThat(service.socket().toString().getBytes(UTF_8).length, "socketPathBytes").
					isLessThanOrEqualTo(100);
				requireThat(LoginFixtures.ownerOnly(service.folder()), "ownerOnly").isTrue();
				CodexLoginClient.Opened opened = open(service, source.stored(CodexLoginPlan.Store.FILE));
				requireThat(CodexLoginClient.token(service.socket(), opened.credential()), "token").isEqualTo(key);
			}
		}
	}

	/**
	 * Returns how a server's process ends without closing its login service.
	 *
	 * @return the ways, each as an argument of the fixture process and whether the test stops the process
	 */
	@DataProvider(name = "unclosedEnds")
	public Object[][] unclosedEnds()
	{
		return new Object[][]
			{
				{"exit", false},
				{"wait", true}
			};
	}

	/**
	 * Verifies that a server's process that ends without closing its login service, because the process exits or is
	 * stopped by a signal, leaves neither the service's socket nor its folder behind.
	 *
	 * @param argument whether the process exits by itself, or waits
	 * @param stop     whether the test stops the process
	 * @throws IOException          if the fixture cannot be created or the process cannot start
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(dataProvider = "unclosedEnds", timeOut = 120_000)
	public void removesFolderWhenProcessEndsUnclosed(String argument, boolean stop)
		throws IOException, InterruptedException
	{
		// Requirement: R-I15
		if (Platform.current().isWindows() && stop)
			throw new SkipException("A stopped process on Windows runs no shutdown hooks");
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path server = cleanup.add(LoginFixtures.shortFolder("login-server-"));
			try (Process process = UnclosedLoginServiceProcess.launch(server, argument))
			{
				Path folder = Path.of(new BufferedReader(new InputStreamReader(process.getInputStream(), UTF_8)).
					readLine());
				requireThat(folder, "folder").isDirectory();
				if (stop)
					process.destroy();
				else
				{
					// Lets an exiting process proceed now that the folder has been seen
					process.getOutputStream().close();
				}
				process.waitFor();
				requireThat(Files.exists(folder), "folderExists").isFalse();
			}
		}
	}

	/**
	 * Verifies that a service whose folder's parent has the longest path that a server's folder may have, one byte
	 * longer than the socket's address leaves room for when the service's folder name has the most digits that it can,
	 * starts and serves each time, whatever digits the folder's name takes.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void startsBelowParentAtTheLimit() throws IOException
	{
		// Requirement: R-I15
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Source source = source(cleanup);
			String key = "sk-fixture-limit-parent";
			LoginFixtures.writeReadOnly(source.codex().resolve(CodexLoginSource.LOGIN_FILE), LoginFixtures.apiKey(key));
			Path parent = folderOfPathBytes(cleanup, 72);
			// A folder's name has up to 20 digits, and about half of the names have fewer, so many starts meet the
			// longest name
			Path fallback = shortFolder(cleanup);
			for (int attempt = 0; attempt < 40; ++attempt)
			{
				try (CodexLoginService service = CodexLoginService.start(List.of(parent, fallback),
					() -> ParentPolicy.UNSANDBOXED, new CodexLoginSource(new LoginFixtures.Keyring(null)),
					Platform.current(), Map.of(), () -> NOW))
				{
					requireThat(service.socket().toString().getBytes(UTF_8).length, "socketPathBytes").
						isLessThanOrEqualTo(100);
					CodexLoginClient.Opened opened = open(service, source.stored(CodexLoginPlan.Store.FILE));
					requireThat(CodexLoginClient.token(service.socket(), opened.credential()), "token").isEqualTo(key);
				}
			}
		}
	}

	/**
	 * Verifies that a service that no folder's path leaves room for refuses before it creates anything, naming each
	 * path that it tried and the number of bytes that a socket's address holds.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void refusesWhenNoFolderLeavesRoom() throws IOException
	{
		// Requirement: R-I15
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path parent = cleanup.add(Files.createTempDirectory("login-server-"));
			Path temporary = cleanup.add(Files.createTempDirectory("login-temporary-"));
			while (parent.toAbsolutePath().toString().getBytes(UTF_8).length <= 120)
				parent = Files.createDirectory(parent.resolve("a-folder-of-a-project"));
			while (temporary.toAbsolutePath().toString().getBytes(UTF_8).length <= 120)
				temporary = Files.createDirectory(temporary.resolve("a-temporary-folder"));
			Path longParent = parent;
			Path longTemporary = temporary;
			IOException refusal = expectThrows(IOException.class, () -> CodexLoginService.start(
				List.of(longParent, longTemporary), () -> ParentPolicy.UNSANDBOXED,
				new CodexLoginSource(new LoginFixtures.Keyring(null)), Platform.WINDOWS_X64, Map.of(), () -> NOW));
			requireThat(refusal.getMessage(), "refusal").contains(longParent.toString()).
				contains(longTemporary.toString()).contains("100 bytes");
			try (Stream<Path> entries = Files.list(longParent))
			{
				requireThat(entries.count(), "entriesCreated").isEqualTo(0L);
			}
		}
	}

	/**
	 * Creates a folder whose absolute path has a number of bytes, in the first of the temporary folder and, on
	 * platforms other than Windows, {@code /tmp} whose path leaves room for it.
	 *
	 * @param cleanup deletes the folder
	 * @param bytes   the number of bytes of the folder's path
	 * @return the folder
	 * @throws IOException   if the folder cannot be created
	 * @throws SkipException if no such root has a path short enough
	 */
	private static Path folderOfPathBytes(TemporaryDirectories cleanup, int bytes) throws IOException
	{
		List<Path> roots = new ArrayList<>(List.of(Path.of(System.getProperty("java.io.tmpdir")).
			toAbsolutePath()));
		if (!Platform.current().isWindows())
			roots.add(Path.of("/tmp"));
		for (Path root : roots)
		{
			int rootBytes = root.toString().getBytes(UTF_8).length;
			if (rootBytes < bytes - 1 && Files.isDirectory(root))
				return cleanup.add(Files.createDirectory(root.resolve("p".repeat(bytes - rootBytes - 1))));
		}
		throw new SkipException("No temporary folder has a path short enough to hold a folder of " + bytes + " bytes");
	}

	/**
	 * Verifies that a service creates no folder in a candidate that the session's commands may write, and creates it in
	 * the next one.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void skipsParentThatSessionMayWrite() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path writable = shortFolder(cleanup);
			Path fallback = shortFolder(cleanup);
			try (CodexLoginService service = startBelow(List.of(writable, fallback), () -> writing(writable)))
			{
				requireThat(service.folder().getParent(), "parent").isEqualTo(fallback);
			}
		}
	}

	/**
	 * Returns a sandboxed policy whose commands may write folders.
	 *
	 * @param folders the folders
	 * @return the policy
	 */
	private static ParentPolicy writing(Path... folders)
	{
		return new ParentPolicy(true, List.of(folders), List.of(), List.of(), List.of(), HostAccess.ALL, false, false,
			List.of());
	}

	/**
	 * Starts a service that may create its folder in candidates.
	 *
	 * @param candidates the candidates, in the order of preference
	 * @param topLevel   reads the top-level session's policy
	 * @return the service
	 * @throws IOException if it cannot start
	 */
	private static CodexLoginService startBelow(List<Path> candidates, CodexLoginService.TopLevelPolicy topLevel)
		throws IOException
	{
		return CodexLoginService.start(candidates, topLevel, new CodexLoginSource(new LoginFixtures.Keyring(null)),
			Platform.current(), Map.of(), () -> NOW);
	}

	/**
	 * Verifies that a service creates no folder in a candidate that one reading of the session's policy lets its
	 * commands write, even when the readings' intersection lets them write nothing.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void skipsParentThatAnyReadingMayWrite() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path writable = shortFolder(cleanup);
			Path fallback = shortFolder(cleanup);
			CodexLoginService.TopLevelPolicy widenedEarlier = new CodexLoginService.TopLevelPolicy()
			{
				@Override
				public ParentPolicy read()
				{
					return writing();
				}

				@Override
				public List<ParentPolicy> readings()
				{
					return List.of(writing(writable), writing());
				}
			};
			try (CodexLoginService service = startBelow(List.of(writable, fallback), widenedEarlier))
			{
				requireThat(service.folder().getParent(), "parent").isEqualTo(fallback);
			}
		}
	}

	/**
	 * Verifies that a service creates no folder in a candidate that a symbolic link in a folder that the session's
	 * commands may write leads to, since they could point the link elsewhere.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void skipsParentReachedThroughWritableLink() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path writable = shortFolder(cleanup);
			Path link = Files.createSymbolicLink(writable.resolve("l"), shortFolder(cleanup));
			Path fallback = shortFolder(cleanup);
			try (CodexLoginService service = startBelow(List.of(link, fallback), () -> writing(writable)))
			{
				requireThat(service.folder().getParent(), "parent").isEqualTo(fallback);
			}
		}
	}

	/**
	 * Verifies that a service creates no folder in a candidate that the session's commands may not write but whose
	 * containing folder they may write, since they could move the candidate away and put a socket at its path.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void skipsParentBelowWritableFolder() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path writable = shortFolder(cleanup);
			Path denied = Files.createDirectory(writable.resolve("p"));
			Path fallback = shortFolder(cleanup);
			ParentPolicy policy = new ParentPolicy(true, List.of(writable), List.of(denied), List.of(), List.of(),
				HostAccess.ALL, false, false, List.of());
			try (CodexLoginService service = startBelow(List.of(denied, fallback), () -> policy))
			{
				requireThat(service.folder().getParent(), "parent").isEqualTo(fallback);
			}
		}
	}

	/**
	 * Verifies that on Windows, a candidate that is a symbolic link to a folder on a share does not qualify when the
	 * top-level session is sandboxed, although its commands may write no folder, so that no login service starts.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test(expectedExceptions = LoginFolderRefusal.class, expectedExceptionsMessageRegExp =
		".*starts with two separators.*")
	public void refusesParentLinkedToShare() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			// The path of a share can be too long to hold the socket, so the candidate is a short link that leads to one
			Path link = Files.createSymbolicLink(shortFolder(cleanup).resolve("l"),
				WindowsShares.adminShare(shortFolder(cleanup)));

			startBelow(List.of(link), CodexLoginServiceTest::writing).close();
		}
	}

	/**
	 * Verifies that an expired sign-in with no newer one is refused, naming the top login and holding no token.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void refusesExpiredSignIn() throws IOException
	{
		// Requirement: R-I15, R-I19
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Source source = source(cleanup);
			Path login = source.codex().resolve(CodexLoginSource.LOGIN_FILE);
			String expired = LoginFixtures.accessToken("expired", NOW.minus(Duration.ofMinutes(1)));
			LoginFixtures.writeReadOnly(login, LoginFixtures.signIn(expired));
			try (CodexLoginService service = start(cleanup, () -> ParentPolicy.UNSANDBOXED,
				new CodexLoginSource(new LoginFixtures.Keyring(null)), () -> NOW))
			{
				CodexLoginClient.Opened opened = open(service, source.stored(CodexLoginPlan.Store.FILE));
				LoginRefusal refusal = expectThrows(LoginRefusal.class,
					() -> CodexLoginClient.token(service.socket(), opened.credential()));
				requireThat(refusal.getMessage(), "refusal").contains(login.toString()).contains("expired").
					contains("top Codex login").doesNotContain(expired).doesNotContain(REFRESH_TOKEN);
			}
		}
	}

	/**
	 * Returns a token command that counts its runs in a file, writes its home folder into another and prints a token
	 * that names the run.
	 *
	 * @param source        the source
	 * @param counter       the file that counts the runs
	 * @param homeRecord    the file that records the command's home folder
	 * @param interval      how long the command's output serves, in milliseconds
	 * @param timeoutMillis how long the command may run
	 * @param body          the shell commands that end the script
	 * @return the command
	 */
	private static CodexLoginPlan.Command counting(Source source, Path counter, Path homeRecord, long interval,
		long timeoutMillis, String body)
	{
		String script = "printf x >> \"$1\"; printf '%s' \"$HOME\" > \"$2\"; " + body;
		return new CodexLoginPlan.Command("model_providers.fixture.auth", "sh",
			List.of("-c", script, "sh", counter.toString(), homeRecord.toString()), Optional.empty(), timeoutMillis,
			interval, source.home());
	}

	/**
	 * Returns how many times a counting command ran.
	 *
	 * @param counter the command's counter file
	 * @return the count
	 * @throws IOException if the file cannot be read
	 */
	private static int runs(Path counter) throws IOException
	{
		if (Files.notExists(counter))
			return 0;
		return Files.readString(counter).length();
	}

	/**
	 * Verifies that a provider's token command runs once for several sessions within its interval, with the source
	 * home as its home folder, and again once the interval has passed on the service's clock.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void commandRunsOncePerInterval() throws IOException
	{
		// Requirement: R-I15, R-I19
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Source source = source(cleanup);
			Path counter = source.home().resolve("runs");
			Path homeRecord = source.home().resolve("home");
			CodexLoginPlan.Command command = counting(source, counter, homeRecord, 300_000, 30_000,
				"printf 'token-%s\\n' \"$(wc -c < \"$1\" | tr -d ' ')\"");
			AtomicReference<Instant> now = new AtomicReference<>(NOW);
			try (CodexLoginService service = start(cleanup, () -> ParentPolicy.UNSANDBOXED,
				new CodexLoginSource(new LoginFixtures.Keyring(null)), now::get))
			{
				CodexLoginClient.Opened first = open(service, command);
				CodexLoginClient.Opened second = open(service, command);
				requireThat(runs(counter), "runsAtOpen").isEqualTo(0);
				for (CodexLoginClient.Opened opened : List.of(first, second, first, second))
				{
					requireThat(CodexLoginClient.token(service.socket(), opened.credential()), "token").
						isEqualTo("token-1");
				}
				requireThat(runs(counter), "runs").isEqualTo(1);
				requireThat(Files.readString(homeRecord), "home").isEqualTo(LoginFixtures.shellPath(source.home()));

				now.set(NOW.plusMillis(299_999));
				requireThat(CodexLoginClient.token(service.socket(), second.credential()), "withinInterval").
					isEqualTo("token-1");
				now.set(NOW.plusMillis(300_000));
				requireThat(CodexLoginClient.token(service.socket(), second.credential()), "afterInterval").
					isEqualTo("token-2");
				requireThat(runs(counter), "runsAfterInterval").isEqualTo(2);
			}
		}
	}

	/**
	 * Verifies that a token command whose interval is {@code 0} runs for each request.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void commandWithoutIntervalRunsPerRequest() throws IOException
	{
		// Requirement: R-I15, R-I19
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Source source = source(cleanup);
			Path counter = source.home().resolve("runs");
			CodexLoginPlan.Command command = counting(source, counter, source.home().resolve("home"), 0, 30_000,
				"printf 'token-%s' \"$(wc -c < \"$1\" | tr -d ' ')\"");
			try (CodexLoginService service = start(cleanup, () -> ParentPolicy.UNSANDBOXED,
				new CodexLoginSource(new LoginFixtures.Keyring(null)), () -> NOW))
			{
				CodexLoginClient.Opened opened = open(service, command);
				for (int run = 1; run <= 3; ++run)
				{
					requireThat(CodexLoginClient.token(service.socket(), opened.credential()), "token").
						isEqualTo("token-" + run);
				}
				requireThat(runs(counter), "runs").isEqualTo(3);
			}
		}
	}

	/**
	 * Verifies that a token command that fails or times out is a refusal that holds nothing of what it printed.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void commandFailureIsRefused() throws IOException
	{
		// Requirement: R-I15, R-I19
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Source source = source(cleanup);
			String printed = "fixture-printed-token";
			CodexLoginPlan.Command failing = counting(source, source.home().resolve("failing-runs"),
				source.home().resolve("home"), 300_000, 30_000, "printf '" + printed + "'; exit 3");
			CodexLoginPlan.Command slow = counting(source, source.home().resolve("slow-runs"),
				source.home().resolve("home"), 300_000, 500, "printf '" + printed + "'; sleep 30");
			try (CodexLoginService service = start(cleanup, () -> ParentPolicy.UNSANDBOXED,
				new CodexLoginSource(new LoginFixtures.Keyring(null)), () -> NOW))
			{
				for (CodexLoginPlan.Command command : List.of(failing, slow))
				{
					CodexLoginClient.Opened opened = open(service, command);
					LoginRefusal refusal = expectThrows(LoginRefusal.class,
						() -> CodexLoginClient.token(service.socket(), opened.credential()));
					requireThat(refusal.getMessage(), "refusal").doesNotContain(printed).
						contains(source.home().toString());
				}
			}
		}
	}

	/**
	 * Verifies that on Windows the service refuses a session's token request when the token command is a batch file with
	 * an argument that {@code cmd.exe} would interpret.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void batchArgumentIsRefused() throws IOException
	{
		// Requirement: R-I19
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Source source = source(cleanup);
			Path file = Files.writeString(source.home().resolve("token.cmd"), "@echo off\r\n");
			CodexLoginPlan.Command command = new CodexLoginPlan.Command("model_providers.fixture.auth", file.toString(),
				List.of("%hidden%"), Optional.empty(), 30_000, 300_000, source.home());
			Path server = cleanup.add(Files.createTempDirectory("login-server-"));
			try (CodexLoginService service = CodexLoginService.start(List.of(server, shortFolder(cleanup)),
				() -> ParentPolicy.UNSANDBOXED, new CodexLoginSource(new LoginFixtures.Keyring(null)),
				Platform.WINDOWS_X64, Map.of(), () -> NOW))
			{
				CodexLoginClient.Opened opened = open(service, command);

				LoginRefusal refusal = expectThrows(LoginRefusal.class,
					() -> CodexLoginClient.token(service.socket(), opened.credential()));
				requireThat(refusal.getMessage(), "refusal").contains("'%'").contains("argument 1").
					contains("model_providers.fixture.auth.args").doesNotContain("hidden");
			}
		}
	}

	/**
	 * Verifies that on Windows a batch file in a folder whose name holds spaces and parentheses runs as a token command
	 * and receives its arguments.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void batchCommandReceivesArguments() throws IOException
	{
		// Requirement: R-I19
		if (!Platform.current().isWindows())
			throw new SkipException("Only Windows runs a batch file");
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Source source = source(cleanup);
			Path folder = Files.createDirectory(source.home().resolve("Program Files (x86)"));
			Path file = Files.writeString(folder.resolve("token.cmd"), "@echo off\r\necho [%~1][%~2][%~3]\r\n");
			CodexLoginPlan.Command command = new CodexLoginPlan.Command("model_providers.fixture.auth", file.toString(),
				List.of("a b", "", "(c)"), Optional.empty(), 30_000, 300_000, source.home());
			try (CodexLoginService service = start(cleanup, () -> ParentPolicy.UNSANDBOXED,
				new CodexLoginSource(new LoginFixtures.Keyring(null)), () -> NOW))
			{
				CodexLoginClient.Opened opened = open(service, command);

				requireThat(CodexLoginClient.token(service.socket(), opened.credential()), "token").
					withContext(file, "file").isEqualTo("[a b][][(c)]");
			}
		}
	}

	/**
	 * Verifies that a keyring login opens only when the top-level session can reach the keyring, that the refusal
	 * names the keyring and holds no secret, and that the policy is read once per opening, so that a later change ends
	 * no open session.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void keyringLoginNeedsTopLevelReach() throws IOException
	{
		// Requirement: R-I19
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Source source = source(cleanup);
			String token = LoginFixtures.accessToken("keyring", NOW.plus(Duration.ofDays(1)));
			LoginFixtures.Keyring keyring = new LoginFixtures.Keyring(LoginFixtures.signIn(token));
			AtomicReference<ParentPolicy> policy = new AtomicReference<>(NO_LOCAL_SERVICES);
			AtomicInteger readings = new AtomicInteger();
			try (CodexLoginService service = start(cleanup, () ->
			{
				readings.incrementAndGet();
				return policy.get();
			}, new CodexLoginSource(keyring), () -> NOW))
			{
				// The service read the policy to choose its folder's parent; count the readings that logins cause
				readings.set(0);
				for (CodexLoginPlan.Store store : List.of(CodexLoginPlan.Store.KEYRING, CodexLoginPlan.Store.AUTO))
				{
					LoginRefusal refusal = expectThrows(LoginRefusal.class, () -> open(service, source.stored(store)));
					requireThat(refusal.getMessage(), "refusal").contains(keyring.name()).
						contains("the top-level session cannot reach that keyring").doesNotContain(token).
						doesNotContain(REFRESH_TOKEN);
				}
				requireThat(readings.get(), "readingsWhenRefused").isEqualTo(2);
				requireThat(keyring.reads(), "keyringReadsWhenRefused").isEqualTo(0);

				policy.set(ParentPolicy.UNSANDBOXED);
				CodexLoginClient.Opened opened = open(service, source.stored(CodexLoginPlan.Store.KEYRING));
				requireThat(readings.get(), "readings").isEqualTo(3);
				requireThat(opened.inKeyring(), "inKeyring").isTrue();
				requireThat(opened.accountId(), "accountId").isEqualTo(Optional.of(ACCOUNT_ID));

				policy.set(NO_LOCAL_SERVICES);
				requireThat(CodexLoginClient.token(service.socket(), opened.credential()), "token").isEqualTo(token);
				requireThat(readings.get(), "readingsAfterToken").isEqualTo(3);
			}
		}
	}

	/**
	 * Verifies that an {@code auth.json} login opens without the keyring check, whatever the top-level policy, and
	 * that {@code auto} reads {@code auth.json} when the keyring holds no item.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void fileLoginSkipsReachCheck() throws IOException
	{
		// Requirement: R-I19
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Source source = source(cleanup);
			String key = "sk-fixture-file-key";
			LoginFixtures.writeReadOnly(source.codex().resolve(CodexLoginSource.LOGIN_FILE), LoginFixtures.apiKey(key));
			AtomicInteger readings = new AtomicInteger();
			try (CodexLoginService service = start(cleanup, () ->
			{
				readings.incrementAndGet();
				return NO_LOCAL_SERVICES;
			}, new CodexLoginSource(new LoginFixtures.Keyring(null)), () -> NOW))
			{
				// The service read the policy to choose its folder's parent; count the readings that logins cause
				readings.set(0);
				for (CodexLoginPlan.Store store : List.of(CodexLoginPlan.Store.FILE, CodexLoginPlan.Store.AUTO))
				{
					CodexLoginClient.Opened opened = open(service, source.stored(store));
					requireThat(opened.inKeyring(), "inKeyring").isFalse();
					requireThat(CodexLoginClient.token(service.socket(), opened.credential()), "token").isEqualTo(key);
				}
				requireThat(readings.get(), "readings").isEqualTo(0);
			}
		}
	}

	/**
	 * Verifies that an environment that names no login folder, or names it with an empty string, gives no folder, so
	 * that a runner denies its session nothing for it. A path made from the empty string would name the runner's working
	 * directory.
	 */
	@Test
	public void findsNoFolderWithoutName()
	{
		Map<String, String> unnamed = CodexLoginService.unavailableVariables("No login service.");
		requireThat(CodexLoginService.findFolder(unnamed), "unnamed").isEqualTo(Optional.empty());

		Map<String, String> empty = Map.of(CodexLoginService.FOLDER_VARIABLE, "");
		requireThat(CodexLoginService.findFolder(empty), "empty").isEqualTo(Optional.empty());
	}
}
