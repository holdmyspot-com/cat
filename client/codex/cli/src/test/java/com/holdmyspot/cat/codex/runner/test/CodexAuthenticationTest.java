package com.holdmyspot.cat.codex.runner.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.testng.Assert.expectThrows;

import com.holdmyspot.cat.codex.runner.CodexAuthentication;
import com.holdmyspot.cat.codex.runner.CodexRunner;
import com.holdmyspot.cat.codex.runner.CodexRunnerCli;
import com.holdmyspot.cat.codex.runner.CodexSessionLogin;
import com.holdmyspot.cat.codex.runner.CodexTokenCommand;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.runner.AuthenticationOptions;
import com.holdmyspot.cat.common.runner.HarnessDependencyCaches;
import com.holdmyspot.cat.common.runner.HarnessRunnerOptions;
import com.holdmyspot.cat.common.runner.HarnessTemporaryRoot;
import com.holdmyspot.cat.common.runner.SecretFile;
import com.holdmyspot.cat.common.runner.login.CodexLoginClient;
import com.holdmyspot.cat.common.runner.login.CodexLoginService;
import com.holdmyspot.cat.common.runner.login.LoginRefusal;
import com.holdmyspot.cat.common.runner.policy.ChildPolicy;
import com.holdmyspot.cat.common.runner.policy.HostAccess;
import com.holdmyspot.cat.common.runner.policy.ParentPolicy;
import com.holdmyspot.cat.common.runner.policy.SessionRefusedException;
import com.holdmyspot.cat.common.test.OtherUsersFiles;
import com.holdmyspot.cat.common.test.WindowsShares;
import com.sun.net.httpserver.HttpServer;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.PrintStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.AccessDeniedException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import org.testng.SkipException;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.dataformat.toml.TomlMapper;

/**
 * Tests the login that a nested Codex session takes from its source home, for each kind of login: the session's
 * Codex folder holds no {@code auth.json}, its {@code config.toml} stores no login and selects a provider whose token
 * command is CAT's, and no fixture secret is in the configuration or in the app-server's environment; only the key
 * file of a key that cannot change holds the key itself.
 */
public final class CodexAuthenticationTest
{
	private static final String ACCESS_TOKEN = CodexLoginServices.ACCESS_TOKEN;
	private static final String REFRESH_TOKEN = CodexLoginServices.REFRESH_TOKEN;
	private static final String ID_TOKEN = CodexLoginServices.ID_TOKEN;
	private static final String ACCOUNT_ID = CodexLoginServices.ACCOUNT_ID;
	private static final String HEADER_SECRET = "fixture-header-secret";
	private static final String COMMAND_TOKEN = "fixture-command-token";
	private static final String ENVIRONMENT_KEY = "fixture-environment-key";
	private static final List<String> SECRETS = List.of(CodexSourceHomes.SECRET, ACCESS_TOKEN, REFRESH_TOKEN,
		ID_TOKEN, HEADER_SECRET, COMMAND_TOKEN, ENVIRONMENT_KEY);

	/**
	 * Creates the test.
	 */
	public CodexAuthenticationTest()
	{
	}

	/**
	 * A source home and the runner environment of its launch.
	 *
	 * @param home        the source home
	 * @param environment the runner's environment, which names the login service when the test starts one
	 */
	private record Launch(Path home, Map<String, String> environment)
	{
	}

	/**
	 * Reads and opens a source home's login.
	 *
	 * @param launch the launch
	 * @return the session's login
	 * @throws IOException if the login is refused
	 */
	private static CodexSessionLogin open(Launch launch) throws IOException
	{
		CodexAuthentication authentication = CodexAuthentication.read(new AuthenticationOptions(
			Optional.of(launch.home()), false), launch.environment(), Platform.current());
		return authentication.open(launch.environment());
	}

	/**
	 * Returns the provider that a session's configuration selects.
	 *
	 * @param settings the session's settings
	 * @return the provider's table
	 */
	private static JsonNode provider(String settings)
	{
		JsonNode configuration = TomlMapper.builder().build().readTree(settings);
		return configuration.path("model_providers").path(configuration.path("model_provider").asString());
	}

	/**
	 * Returns what a session's token command prints, run in this process.
	 *
	 * @param keyFile the session's key file
	 * @return what it printed
	 */
	private static String printedToken(Path keyFile)
	{
		ByteArrayOutputStream output = new ByteArrayOutputStream();
		ByteArrayOutputStream errors = new ByteArrayOutputStream();
		int status = CodexTokenCommand.run(new String[]{keyFile.toString()}, output,
			new PrintStream(errors, true, UTF_8));
		requireThat(status, "status").withContext(errors.toString(UTF_8), "errors").isEqualTo(0);
		return output.toString(UTF_8);
	}

	/**
	 * Checks what every session's login must hold: no {@code auth.json} in its Codex folder; a configuration that
	 * stores no login, keeps model requests off websockets and runs CAT's token command; no fixture secret in the
	 * configuration, the app-server's environment or the login's description and evidence; and no variable of the
	 * login service in the app-server's environment.
	 *
	 * @param root        the test's folder
	 * @param login       the session's login
	 * @param environment the runner's environment
	 * @return the session's settings
	 * @throws IOException if a file cannot be written
	 */
	private static String requireSessionHoldsNoLogin(Path root, CodexSessionLogin login,
		Map<String, String> environment) throws IOException
	{
		Path home = Files.createDirectories(root.resolve("session-" + System.nanoTime()).resolve("home"));
		Path codexFolder = Files.createDirectories(home.resolve(".codex"));
		login.writeKeyFile(codexFolder);
		String settings = login.settings(codexFolder);
		requireThat(Files.exists(codexFolder.resolve("auth.json"), LinkOption.NOFOLLOW_LINKS), "authJson").isFalse();
		JsonNode configuration = TomlMapper.builder().build().readTree(settings);
		requireThat(configuration.path("cli_auth_credentials_store").asString(), "store").isEqualTo("ephemeral");
		JsonNode provider = provider(settings);
		requireThat(provider.path("supports_websockets").asBoolean(true), "websockets").isFalse();
		Path program = Path.of(provider.path("auth").path("command").asString());
		requireThat(program.isAbsolute(), "programIsAbsolute").isTrue();
		requireThat(List.of("java", "java.exe").contains(program.getFileName().toString()), "programIsJava").isTrue();
		List<String> arguments = new ArrayList<>();
		for (JsonNode argument : provider.path("auth").path("args"))
			arguments.add(argument.asString());
		requireThat(arguments.getLast(), "keyFile").isEqualTo(CodexAuthentication.keyFile(codexFolder).toString());
		requireThat(provider.path("auth").path("refresh_interval_ms").asLong(), "interval").isEqualTo(300_000L);
		requireThat(provider.has("env_key"), "envKey").isFalse();
		requireThat(provider.has("experimental_bearer_token"), "inlineToken").isFalse();
		requireThat(provider.has("env_http_headers"), "headerVariables").isFalse();
		requireThat(provider.has("gateway_oauth"), "gatewaySignIn").isFalse();
		Map<String, String> appServer = CodexRunner.processEnvironment(environment, HarnessDependencyCaches.NONE,
			home, home.getParent(), home.resolve("tmp"), Platform.current(), login);
		for (String secret : SECRETS)
		{
			requireThat(settings, "settings").doesNotContain(secret);
			requireThat(appServer.values().toString(), "appServer").doesNotContain(secret);
			requireThat(login.toString(), "description").doesNotContain(secret);
			requireThat(login.evidence().toString(), "evidence").doesNotContain(secret);
		}
		requireThat(appServer.keySet(), "variables").doesNotContain(CodexLoginService.SOCKET_VARIABLE).
			doesNotContain(CodexLoginService.KEY_VARIABLE).doesNotContain("CODEX_API_KEY").
			doesNotContain("OPENAI_API_KEY");
		return settings;
	}

	/**
	 * Returns the content of a session's key file, after {@link #requireSessionHoldsNoLogin} wrote it.
	 *
	 * @param root  the test's folder
	 * @param login the session's login
	 * @return the key file's content
	 * @throws IOException if a file cannot be written or read
	 */
	private static String keyFileContent(Path root, CodexSessionLogin login) throws IOException
	{
		Path codexFolder = Files.createDirectories(root.resolve("key-" + System.nanoTime()).resolve(".codex"));
		login.writeKeyFile(codexFolder);
		return Files.readString(CodexAuthentication.keyFile(codexFolder));
	}

	/**
	 * Verifies that an API key in the source's {@code auth.json}, which also stands for an access token that Codex
	 * takes as a key, reaches the session through its key file and the provider {@code https://api.openai.com/v1},
	 * with no {@code auth.json} copy.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void apiKeyInLoginFile() throws IOException
	{
		// Requirement: R-I15, R-I19
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-login-")).toRealPath();
			Path source = CodexSourceHomes.create(root, "source");
			CodexSourceHomes.apiKeyLogin(source.resolve(".codex"));
			Launch launch = new Launch(source, Map.of("PATH", ""));

			try (CodexSessionLogin login = open(launch))
			{
				String settings = requireSessionHoldsNoLogin(root, login, launch.environment());
				requireThat(provider(settings).path("base_url").asString(), "baseUrl").
					isEqualTo("https://api.openai.com/v1");
				requireThat(keyFileContent(root, login), "keyFile").isEqualTo(CodexSourceHomes.SECRET);
				requireThat(login.evidence().parts(), "parts").isEqualTo(List.of(".codex/auth.json"));
			}
		}
	}

	/**
	 * Returns the variables of the runner's environment that hold an API key.
	 *
	 * @return each variable
	 */
	@DataProvider
	public static Object[][] keyVariables()
	{
		return new Object[][]{{"CODEX_API_KEY"}, {"OPENAI_API_KEY"}};
	}

	/**
	 * Verifies that an API key in the runner's environment, with no stored login, reaches the session through its
	 * key file, never through the app-server's environment.
	 *
	 * @param variable the variable that holds the key
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(dataProvider = "keyVariables")
	public void apiKeyInRunnerEnvironment(String variable) throws IOException
	{
		// Requirement: R-I15, R-I19
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-login-")).toRealPath();
			Path source = CodexSourceHomes.create(root, "source");
			Launch launch = new Launch(source, Map.of("PATH", "", variable, ENVIRONMENT_KEY));

			try (CodexSessionLogin login = open(launch))
			{
				requireSessionHoldsNoLogin(root, login, launch.environment());
				requireThat(keyFileContent(root, login), "keyFile").isEqualTo(ENVIRONMENT_KEY);
				requireThat(login.evidence().parts(), "parts").isEqualTo(List.of("environment:" + variable));
			}
		}
	}

	/**
	 * Verifies that a ChatGPT sign-in in the source's {@code auth.json} is served by the login service: the key file
	 * holds no token, the session's provider is {@code https://chatgpt.com/backend-api/codex} with the account ID in
	 * its headers, its token command prints the access token alone, and the source file is unchanged.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void signInInLoginFile() throws IOException
	{
		// Requirement: R-I15, R-I19
		try (TemporaryDirectories cleanup = new TemporaryDirectories();
			CodexLoginService service = CodexLoginServices.start(cleanup, new CodexLoginServices.Keyring(null)))
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-login-")).toRealPath();
			Path source = CodexSourceHomes.create(root, "source");
			Path loginFile = CodexSourceHomes.ownerOnly(Files.writeString(source.resolve(".codex/auth.json"),
				CodexLoginServices.signIn()));
			byte[] before = Files.readAllBytes(loginFile);
			Launch launch = new Launch(source, CodexLoginServices.runnerEnvironment(service, Map.of()));

			try (CodexSessionLogin login = open(launch))
			{
				String settings = requireSessionHoldsNoLogin(root, login, launch.environment());
				JsonNode provider = provider(settings);
				requireThat(provider.path("base_url").asString(), "baseUrl").
					isEqualTo("https://chatgpt.com/backend-api/codex");
				requireThat(provider.path("http_headers").path("ChatGPT-Account-ID").asString(), "account").
					isEqualTo(ACCOUNT_ID);
				Path codexFolder = Files.createDirectories(root.resolve("served/.codex"));
				login.writeKeyFile(codexFolder);
				Path keyFile = CodexAuthentication.keyFile(codexFolder);
				for (String secret : SECRETS)
					requireThat(Files.readString(keyFile), "keyFile").doesNotContain(secret);
				requireThat(printedToken(keyFile), "token").isEqualTo(ACCESS_TOKEN);
				requireThat(login.modelHost(), "modelHost").isEqualTo("chatgpt.com");
				requireThat(login.evidence().parts(), "parts").isEqualTo(List.of(".codex/auth.json"));
			}
			requireThat(Files.readAllBytes(loginFile), "source").isEqualTo(before);
		}
	}

	/**
	 * Verifies that a ChatGPT sign-in in the operating system's keyring is served by the login service as the
	 * {@code auth.json} one is, and that the evidence names the keyring item.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void signInInKeyring() throws IOException
	{
		// Requirement: R-I15, R-I19
		try (TemporaryDirectories cleanup = new TemporaryDirectories();
			CodexLoginService service = CodexLoginServices.start(cleanup,
				new CodexLoginServices.Keyring(CodexLoginServices.signIn())))
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-login-")).toRealPath();
			Path source = CodexSourceHomes.create(root, "source");
			CodexSourceHomes.configuration(source.resolve(".codex"), "cli_auth_credentials_store = \"keyring\"\n");
			Launch launch = new Launch(source, CodexLoginServices.runnerEnvironment(service, Map.of()));

			try (CodexSessionLogin login = open(launch))
			{
				String settings = requireSessionHoldsNoLogin(root, login, launch.environment());
				requireThat(provider(settings).path("http_headers").path("ChatGPT-Account-ID").asString(), "account").
					isEqualTo(ACCOUNT_ID);
				Path codexFolder = Files.createDirectories(root.resolve("served/.codex"));
				login.writeKeyFile(codexFolder);
				requireThat(printedToken(CodexAuthentication.keyFile(codexFolder)), "token").isEqualTo(ACCESS_TOKEN);
				requireThat(login.evidence().parts(), "parts").contains("keyring:Codex Auth");
			}
		}
	}

	/**
	 * Verifies that a provider's {@code env_key} and inline {@code experimental_bearer_token} reach the session through
	 * its key file, with the source's own table otherwise.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void providerKeyThroughKeyFile() throws IOException
	{
		// Requirement: R-I15, R-I19
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-login-")).toRealPath();
			Map<String, Map<String, String>> lines = Map.of(
				"env_key = \"GATEWAY_KEY\"", Map.of("PATH", "", "GATEWAY_KEY", ENVIRONMENT_KEY),
				"experimental_bearer_token = \"" + ENVIRONMENT_KEY + "\"", Map.of("PATH", ""));
			int index = 0;
			for (Map.Entry<String, Map<String, String>> line : lines.entrySet())
			{
				Path source = CodexSourceHomes.create(root, "source-" + index);
				++index;
				CodexSourceHomes.ownerOnly(CodexSourceHomes.configuration(source.resolve(".codex"), """
					model_provider = "gateway"
					[model_providers.gateway]
					name = "Gateway"
					base_url = "https://gateway.example/v1"
					%s
					""".formatted(line.getKey())));
				Launch launch = new Launch(source, line.getValue());
				try (CodexSessionLogin login = open(launch))
				{
					String settings = requireSessionHoldsNoLogin(root, login, launch.environment());
					requireThat(provider(settings).path("base_url").asString(), "baseUrl").
						isEqualTo("https://gateway.example/v1");
					requireThat(provider(settings).path("name").asString(), "name").isEqualTo("Gateway");
					requireThat(keyFileContent(root, login), "keyFile").isEqualTo(ENVIRONMENT_KEY);
				}
			}
		}
	}

	/**
	 * Verifies that a file that the command's arguments name is one of the files that hold a secret, unless it is a
	 * program that the command runs by its path and that other users may read, which the session's commands may still
	 * run.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void leavesPublicProgramsReadable() throws IOException
	{
		// Requirement: R-I14
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-login-")).toRealPath();
			Path source = CodexSourceHomes.create(root, "source");
			Path publicProgram = CodexSourceHomes.readableByOthers(CodexSourceHomes.secret(root.resolve("public-program")));
			Path privateProgram = CodexSourceHomes.secret(root.resolve("private-program"));
			Path key = CodexSourceHomes.secret(root.resolve("key"));
			Path homeKey = CodexSourceHomes.secret(source.resolve("home-key"));
			String code = "%s %s ~/home-key; %s".formatted(publicProgram, key, privateProgram).replace('\\', '/');
			useShellCommand(source, "-c", code);

			CodexAuthentication authentication = CodexAuthentication.read(new AuthenticationOptions(
				Optional.of(source), false), Map.of(), Platform.current());

			requireThat(authentication.secretFiles(), "secretFiles").isEqualTo(List.of(key, homeKey, privateProgram));
		}
	}

	/**
	 * Verifies that a file that the command's arguments name, that another user owns and that every user may read, here
	 * {@code /etc/passwd}, is accepted and is not denied to the session's reads, while a key file that the user owns is,
	 * and that both stay among the files that the runner reads and that a requesting session must not be able to change.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void leavesAnotherUsersPublicFileReadable() throws IOException
	{
		if (Platform.current().isWindows())
			throw new SkipException("Windows checks the access list of a file whoever owns it");
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-login-")).toRealPath();
			Path systemFile = Path.of("/etc/passwd");
			if (Files.getOwner(systemFile).equals(Files.getOwner(root)))
				throw new SkipException("The user who runs this test owns " + systemFile);
			Path source = CodexSourceHomes.create(root, "source");
			Path key = CodexSourceHomes.secret(root.resolve("key"));
			useTokenCommand(source, "cat", "/etc/passwd", key.toString());

			CodexAuthentication authentication = CodexAuthentication.read(new AuthenticationOptions(
				Optional.of(source), false), Map.of(), Platform.current());

			HarnessRunnerOptions options = authentication.withDeniedReads(CodexRunnerCli.options(new String[]{"serve",
				"--artifact", root.resolve("artifact").toString(), "--results", root.resolve("results").toString(),
				"--model", "gpt-6-luna", "--effort", "low"}, HarnessTemporaryRoot.withoutSession("no session")));
			requireThat(options.deniedReads(), "deniedReads").contains(key).doesNotContain(systemFile);
			requireThat(authentication.secretFiles(), "secretFiles").contains(key).doesNotContain(systemFile);
			requireThat(authentication.sourceFiles(), "sourceFiles").contains(systemFile);
			requireThat(authentication.sourceHomeFiles(), "sourceHomeFiles").contains(systemFile);
		}
	}

	/**
	 * Verifies that a file that the command's arguments name, that another user owns and that not every user may read, is
	 * accepted, although the user cannot change who may read it, and is kept from the session.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void keepsAnotherUsersPrivateFileFromSession() throws IOException
	{
		if (Platform.current().isWindows())
			throw new SkipException("Windows checks the access list of a file whoever owns it");
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-login-")).toRealPath();
			Path privateFile = OtherUsersFiles.findPrivateFile(root).orElseThrow(() ->
				new SkipException("This system has no file of another user that not every user may read"));
			Path source = CodexSourceHomes.create(root, "source");
			useTokenCommand(source, "cat", privateFile.toString());

			CodexAuthentication authentication = CodexAuthentication.read(new AuthenticationOptions(
				Optional.of(source), false), Map.of(), Platform.current());

			HarnessRunnerOptions options = authentication.withDeniedReads(CodexRunnerCli.options(new String[]{"serve",
				"--artifact", root.resolve("artifact").toString(), "--results", root.resolve("results").toString(),
				"--model", "gpt-6-luna", "--effort", "low"}, HarnessTemporaryRoot.withoutSession("no session")));
			requireThat(options.deniedReads(), "deniedReads").contains(privateFile);
			requireThat(authentication.secretFiles(), "secretFiles").contains(privateFile);
		}
	}

	/**
	 * Returns how an argument of a command can name a key file of the source home.
	 *
	 * @return whether the argument names the file under {@code ~/} rather than by its absolute path
	 */
	@DataProvider
	public static Object[][] keyFileNames()
	{
		return new Object[][]{{false}, {true}};
	}

	/**
	 * Verifies that a source home is refused when its group and other users may read a key file that an argument of its
	 * token command names.
	 *
	 * @param underHome whether the argument names the file under {@code ~/}
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(dataProvider = "keyFileNames")
	public void refusesReadableKeyFileThatCommandNames(boolean underHome) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-login-")).toRealPath();
			Path source = CodexSourceHomes.create(root, "source");
			Path key = CodexSourceHomes.readableByOthers(CodexSourceHomes.secret(source.resolve("home-key")));
			String word = key.toString().replace('\\', '/');
			if (underHome)
				word = "~/home-key";
			useShellCommand(source, "-c", "cat " + word);

			SessionRefusedException refusal = expectThrows(SessionRefusedException.class, () ->
				CodexAuthentication.read(new AuthenticationOptions(Optional.of(source), false), Map.of(),
					Platform.current()));

			requireThat(refusal.getMessage(), "refusal").contains(key + ", which a command names, may hold a secret").
				doesNotContain(CodexSourceHomes.SECRET);
		}
	}

	/**
	 * Verifies that a source home is refused when its token command names a symbolic link to a key file, because anyone
	 * who may write the link's folder can change which file holds the key.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void refusesLinkedKeyFileThatCommandNames() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-login-")).toRealPath();
			Path source = CodexSourceHomes.create(root, "source");
			Path link = Files.createSymbolicLink(root.resolve("key-link"),
				CodexSourceHomes.secret(source.resolve("home-key")));
			useShellCommand(source, "-c", "cat " + link.toString().replace('\\', '/'));

			SessionRefusedException refusal = expectThrows(SessionRefusedException.class, () ->
				CodexAuthentication.read(new AuthenticationOptions(Optional.of(source), false), Map.of(),
					Platform.current()));

			requireThat(refusal.getMessage(), "refusal").contains(link + " is a symbolic link").
				doesNotContain(CodexSourceHomes.SECRET);
		}
	}

	/**
	 * Verifies that a source home is refused when its group and other users may read a file under the home folder that
	 * an argument of its token command names with a {@code ~}, which the program receives unchanged and may itself read
	 * as the home folder.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void refusesReadableFileOfTildeArgument() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-login-")).toRealPath();
			Path source = CodexSourceHomes.create(root, "source");
			Path key = CodexSourceHomes.readableByOthers(CodexSourceHomes.secret(source.resolve("home-key")));
			useTokenCommand(source, "cat", "~/home-key");

			SessionRefusedException refusal = expectThrows(SessionRefusedException.class, () ->
				CodexAuthentication.read(new AuthenticationOptions(Optional.of(source), false), Map.of(),
					Platform.current()));

			requireThat(refusal.getMessage(), "refusal").contains(key + ", which a command names, may hold a secret").
				doesNotContain(CodexSourceHomes.SECRET);
		}
	}

	/**
	 * Verifies that a file under the home folder that an argument of the token command names with a {@code ~} is kept
	 * from the session.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void hidesHomeFileOfTildeArgument() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-login-")).toRealPath();
			Path source = CodexSourceHomes.create(root, "source");
			Path key = CodexSourceHomes.secret(source.resolve("home-key"));
			useTokenCommand(source, "cat", "~/home-key");

			CodexAuthentication authentication = CodexAuthentication.read(new AuthenticationOptions(
				Optional.of(source), false), Map.of(), Platform.current());

			requireThat(authentication.secretFiles(), "secretFiles").contains(key);
		}
	}

	/**
	 * Returns token command arguments that name a key file by a relative path, each with the file's path below the folder
	 * that the command runs in.
	 *
	 * @return the arguments and the files
	 */
	@DataProvider
	public static Object[][] relativeKeyArguments()
	{
		return new Object[][]
		{
			// A path below the folder that the command runs in
			{"keys/api.key", "keys/api.key"},
			{"./keys/api.key", "keys/api.key"},
			// A folder literally named ~, which a command that starts without a shell reads as it stands
			{"./~/key", "~/key"},
			{"~/key", "~/key"}
		};
	}

	/**
	 * Verifies that a key file that the token command names by a relative path, in the folder that the command runs in,
	 * is kept from the session when its owner alone may read it, and that the source home is refused when its group and
	 * other users may read it.
	 *
	 * @param argument the command's argument
	 * @param file     the key file's path below the source home, which the command runs in
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(dataProvider = "relativeKeyArguments")
	public void checksKeyFileNamedByRelativePath(String argument, String file) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-login-")).toRealPath();
			Path source = CodexSourceHomes.create(root, "source");
			Path key = source.resolve(file);
			Files.createDirectories(key.getParent());
			CodexSourceHomes.secret(key);
			useTokenCommand(source, "cat", argument);

			CodexAuthentication authentication = CodexAuthentication.read(new AuthenticationOptions(
				Optional.of(source), false), Map.of(), Platform.current());

			requireThat(authentication.secretFiles(), "secretFiles").contains(key);

			CodexSourceHomes.readableByOthers(key);
			SessionRefusedException refusal = expectThrows(SessionRefusedException.class, () ->
				CodexAuthentication.read(new AuthenticationOptions(Optional.of(source), false), Map.of(),
					Platform.current()));

			requireThat(refusal.getMessage(), "refusal").contains(key + ", which a command names, may hold a secret").
				doesNotContain(CodexSourceHomes.SECRET);
		}
	}

	/**
	 * Verifies that a relative path of a token command that declares a {@code cwd} names the file of that folder.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void resolvesRelativeKeyFileInCommandFolder() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-login-")).toRealPath();
			Path source = CodexSourceHomes.create(root, "source");
			Path key = root.resolve("run/keys/api.key");
			Files.createDirectories(key.getParent());
			CodexSourceHomes.secret(key);
			CodexSourceHomes.configuration(source.resolve(".codex"), """
				model_provider = "gateway"
				[model_providers.gateway]
				base_url = "https://gateway.example/v1"
				[model_providers.gateway.auth]
				command = "cat"
				args = ["keys/api.key"]
				cwd = %s
				""".formatted(JsonMapper.builder().build().writeValueAsString(root.resolve("run").toString())));

			CodexAuthentication authentication = CodexAuthentication.read(new AuthenticationOptions(
				Optional.of(source), false), Map.of(), Platform.current());

			requireThat(authentication.secretFiles(), "secretFiles").contains(key);
		}
	}

	/**
	 * Verifies that a relative argument of the token command that names no file, or that names a folder, adds no file
	 * that the session must keep from its commands.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void ignoresRelativeArgumentThatNamesNoFile() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-login-")).toRealPath();
			Path source = CodexSourceHomes.create(root, "source");
			Path folder = Files.createDirectories(source.resolve("keys"));
			useTokenCommand(source, "cat", "keys/missing", "keys");

			CodexAuthentication authentication = CodexAuthentication.read(new AuthenticationOptions(
				Optional.of(source), false), Map.of(), Platform.current());

			requireThat(authentication.secretFiles(), "secretFiles").doesNotContain(folder).
				doesNotContain(folder.resolve("missing"));
		}
	}

	/**
	 * Returns token commands that read a value from a password store, each with a word by which the command names what it
	 * reads.
	 *
	 * @return the commands, without quotes, and the words
	 */
	@DataProvider
	public static Object[][] keyStoreItems()
	{
		return new Object[][]
		{
			{"security find-generic-password -s claude -w", "claude"},
			// A value written together with its option
			{"security find-generic-password -sclaude -w", "claude"},
			{"security find-internet-password -a me -s claude -w", "claude"},
			{"secret-tool lookup service client", "client"},
			{"op item get anthropic", "anthropic"},
			{"op read --account team op://vault/key", "team"}
		};
	}

	/**
	 * Verifies that a word by which a password store's command names what it reads is not read as a relative path, so
	 * that a file of that name in the folder that the command runs in is neither checked nor kept from the session.
	 *
	 * @param command the token command, without quotes
	 * @param item    the word
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(dataProvider = "keyStoreItems")
	public void ignoresItemNameOfKeyStore(String command, String item) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-login-")).toRealPath();
			Path source = CodexSourceHomes.create(root, "source");
			CodexSourceHomes.readableByOthers(CodexSourceHomes.secret(source.resolve(item)));
			useTokenCommandLine(source, command);

			CodexAuthentication authentication = CodexAuthentication.read(new AuthenticationOptions(
				Optional.of(source), false), Map.of(), Platform.current());

			requireThat(authentication.secretFiles(), "secretFiles").doesNotContain(source.resolve(item));
		}
	}

	/**
	 * Verifies that a sandboxed requesting session may write the folder that holds a file named as what a password
	 * store's command reads, because the command does not read that file.
	 *
	 * @param command the token command, without quotes
	 * @param item    the word
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(dataProvider = "keyStoreItems")
	public void acceptsItemNameInWritableFolder(String command, String item) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-login-")).toRealPath();
			Path source = CodexSourceHomes.create(root, "source");
			Path run = Files.createDirectories(root.resolve("run"));
			CodexSourceHomes.secret(run.resolve(item));
			List<String> words = List.of(command.split(" "));
			JsonMapper json = JsonMapper.builder().build();
			CodexSourceHomes.configuration(source.resolve(".codex"), """
				model_provider = "gateway"
				[model_providers.gateway]
				base_url = "https://gateway.example/v1"
				[model_providers.gateway.auth]
				command = %s
				args = %s
				cwd = %s
				""".formatted(json.writeValueAsString(words.getFirst()),
				json.writeValueAsString(words.subList(1, words.size())), json.writeValueAsString(run.toString())));
			Path programs = Files.createDirectories(root.resolve("programs"));
			String program = words.getFirst();
			if (Platform.current().isWindows())
				program += ".exe";
			// The zero byte makes the file read as a native program rather than a script that starts another one
			requireThat(Files.writeString(programs.resolve(program), "native\0").toFile().setExecutable(true),
				"executable").isTrue();
			Map<String, String> environment = Map.of("PATH", programs.toString(), Platform.current().homeVariable(),
				root.resolve("runner").toString());
			CodexAuthentication authentication = CodexAuthentication.read(
				new AuthenticationOptions(Optional.of(source), false), environment, Platform.current());
			ParentPolicy requester = new ParentPolicy(true, List.of(run), List.of(), List.of(), List.of(),
				HostAccess.NONE, false, List.of());

			CodexAuthentication trusted = authentication.withTrustedCommand(json, List.of(requester), false, List.of(),
				environment);

			requireThat(trusted.secretFiles(), "secretFiles").doesNotContain(run.resolve(item));
		}
	}

	/**
	 * Returns password store commands that also name a file by a relative path, each with the file's path below the
	 * folder that the command runs in.
	 *
	 * @return the commands, without quotes, and the files
	 */
	@DataProvider
	public static Object[][] keyStoreFileArguments()
	{
		return new Object[][]
		{
			// The configuration that op reads, as a word of its own and after =
			{"op item get anthropic --config settings", "settings"},
			{"op read --config=settings op://vault/key", "settings"},
			// A keychain that security searches, which it takes after its options
			{"security find-generic-password -s claude -w login.keychain", "login.keychain"},
			{"security find-generic-password -gw -- login.keychain", "login.keychain"},
			// A word with a folder separator
			{"secret-tool lookup service ./client", "client"}
		};
	}

	/**
	 * Verifies that a file that a password store's command names by an option that takes a file, or by a path, is kept
	 * from the session.
	 *
	 * @param command the token command, without quotes
	 * @param file    the file's path below the folder that the command runs in
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(dataProvider = "keyStoreFileArguments")
	public void checksFileThatKeyStoreCommandNames(String command, String file) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-login-")).toRealPath();
			Path source = CodexSourceHomes.create(root, "source");
			Path key = CodexSourceHomes.secret(source.resolve(file));
			useTokenCommandLine(source, command);

			CodexAuthentication authentication = CodexAuthentication.read(new AuthenticationOptions(
				Optional.of(source), false), Map.of(), Platform.current());

			requireThat(authentication.secretFiles(), "secretFiles").contains(key);
		}
	}

	/**
	 * Verifies that a script file under a password store's name, which holds the user's own logic, may read a file that
	 * any of its arguments names, so that the file is kept from the session.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void checksArgumentsOfKeyStoreScript() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-login-")).toRealPath();
			Path source = CodexSourceHomes.create(root, "source");
			Path script = Files.writeString(Files.createDirectories(root.resolve("tools")).resolve("op"), "#!/bin/sh\n");
			Path key = CodexSourceHomes.secret(source.resolve("anthropic"));
			useTokenCommand(source, script.toString(), "item", "get", "anthropic");

			CodexAuthentication authentication = CodexAuthentication.read(new AuthenticationOptions(
				Optional.of(source), false), Map.of(), Platform.current());

			requireThat(authentication.secretFiles(), "secretFiles").contains(key);
		}
	}

	/**
	 * Verifies that a word of shell code that names a program is not read as a relative path, even when a file of that
	 * name lies in the folder that the command runs in.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void ignoresFileNamedLikeProgramOfShellCode() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-login-")).toRealPath();
			Path source = CodexSourceHomes.create(root, "source");
			Path program = source.resolve("cat");
			CodexSourceHomes.secret(program);
			CodexSourceHomes.readableByOthers(program);
			useTokenCommand(source, "sh", "-c", "cat keys/missing");

			CodexAuthentication authentication = CodexAuthentication.read(new AuthenticationOptions(
				Optional.of(source), false), Map.of(), Platform.current());

			requireThat(authentication.secretFiles(), "secretFiles").doesNotContain(program);
		}
	}

	/**
	 * Verifies that a source home is refused when its group and other users may read a key file whose path the token
	 * command attaches to a short option.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void refusesReadableKeyFileAttachedToOption() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-login-")).toRealPath();
			Path source = CodexSourceHomes.create(root, "source");
			Path key = CodexSourceHomes.readableByOthers(CodexSourceHomes.secret(source.resolve("home-key")));
			useTokenCommand(source, "cat", "-F" + key.toString().replace('\\', '/'));

			SessionRefusedException refusal = expectThrows(SessionRefusedException.class, () ->
				CodexAuthentication.read(new AuthenticationOptions(Optional.of(source), false), Map.of(),
					Platform.current()));

			requireThat(refusal.getMessage(), "refusal").contains(key + ", which a command names, may hold a secret").
				doesNotContain(CodexSourceHomes.SECRET);
		}
	}

	/**
	 * Returns arguments of a Windows token command that name a file by a path that starts with {@code /} and names no
	 * drive.
	 *
	 * @return the arguments
	 */
	@DataProvider
	public static Object[][] argumentsNamingPathWithoutDrive()
	{
		return new Object[][]{{"/tmp/key"}, {"-F/tmp/key"}, {"--file=/tmp/key"}};
	}

	/**
	 * Verifies that on Windows, a launch under a sandboxed requesting session is refused when an argument of the token
	 * command names a file by a path that the program maps to a file by its own rules, while a session without a sandbox
	 * goes on.
	 *
	 * @param argument the argument
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(dataProvider = "argumentsNamingPathWithoutDrive")
	public void refusesPathWithoutDriveOnWindows(String argument) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-login-")).toRealPath();
			Path source = CodexSourceHomes.create(root, "source");
			useTokenCommand(source, "cat", argument);
			Path programs = Files.createDirectories(root.resolve("programs"));
			// The .exe name is what Windows starts and the other what this test's platform starts
			for (String name : List.of("cat.exe", "cat"))
				requireThat(Files.writeString(programs.resolve(name), "native\0").toFile().setExecutable(true),
					"executable").isTrue();
			Map<String, String> environment = Map.of("PATH", programs.toString(), Platform.WINDOWS_X64.homeVariable(),
				root.resolve("runner").toString());
			CodexAuthentication authentication = CodexAuthentication.read(
				new AuthenticationOptions(Optional.of(source), false), environment, Platform.WINDOWS_X64);
			JsonMapper json = JsonMapper.builder().build();
			ParentPolicy requester = new ParentPolicy(true, List.of(root.resolve("written")), List.of(), List.of(),
				List.of(), HostAccess.NONE, false, List.of());

			authentication.withTrustedCommand(json, List.of(ParentPolicy.UNSANDBOXED), false, List.of(), environment);
			SessionRefusedException refusal = expectThrows(SessionRefusedException.class, () ->
				authentication.withTrustedCommand(json, List.of(requester), false, List.of(), environment));

			requireThat(refusal.getMessage(), "refusal").contains("/tmp/key").contains("names no drive");
		}
	}

	/**
	 * Verifies that on Windows, a launch under a sandboxed requesting session is refused when the token command names its
	 * program by a path without an extension and the file that Windows runs for it, {@code print-key.exe}, is a link to a
	 * program that runs other code.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void refusesLinkedCommandWithoutExtension() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-login-")).toRealPath();
			Path source = CodexSourceHomes.create(root, "source");
			Path programs = Files.createDirectories(root.resolve("programs"));
			Path target = Files.writeString(programs.resolve("python3.exe"), "native\0");
			requireThat(target.toFile().setExecutable(true), "executable").isTrue();
			Path folder = Files.createDirectories(root.resolve("bin"));
			Files.createSymbolicLink(folder.resolve("print-key.exe"), target);
			useTokenCommand(source, folder.resolve("print-key").toString(), "token");
			Path runner = Files.createDirectories(root.resolve("runner"));
			Files.writeString(Files.createDirectories(runner.resolve(".cat")).resolve("key_helper_programs.json"), """
				{"format_version": 1, "programs": ["print-key"]}
				""");
			Map<String, String> environment = Map.of("PATH", programs.toString(), Platform.WINDOWS_X64.homeVariable(),
				runner.toString());
			CodexAuthentication authentication = CodexAuthentication.read(
				new AuthenticationOptions(Optional.of(source), false), environment, Platform.WINDOWS_X64);
			JsonMapper json = JsonMapper.builder().build();
			ParentPolicy requester = new ParentPolicy(true, List.of(root.resolve("written")), List.of(), List.of(),
				List.of(), HostAccess.NONE, false, List.of());

			authentication.withTrustedCommand(json, List.of(ParentPolicy.UNSANDBOXED), false, List.of(), environment);
			SessionRefusedException refusal = expectThrows(SessionRefusedException.class, () ->
				authentication.withTrustedCommand(json, List.of(requester), false, List.of(), environment));

			requireThat(refusal.getMessage(), "refusal").contains("which links to " + target);
		}
	}

	/**
	 * Verifies that on Windows, a launch under a sandboxed requesting session is refused when the token command gives its
	 * program {@code /dev/null} and the session's commands may create the file that a program reads under that name when
	 * it is not of Git for Windows.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void refusesNullDeviceOfCreatableFile() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-login-")).toRealPath();
			Path source = CodexSourceHomes.create(root, "source");
			useTokenCommand(source, "cat", "/dev/null");
			Path devices = root.getRoot().resolve("dev");

			String refusal = findWriterRefusal(root, source, "cat", devices, Platform.WINDOWS_X64);

			requireThat(refusal, "refusal").contains(devices.resolve("null").toString());
		}
	}

	/**
	 * Returns the shells of Windows and the options after which their words are a command.
	 *
	 * @return each shell and its option
	 */
	@DataProvider
	public static Object[][] windowsShellsWithCodeOption()
	{
		return new Object[][]{{"cmd", "/c"}, {"powershell", "-c"}, {"pwsh", "-Command"}};
	}

	/**
	 * Verifies that on Windows, a launch under a sandboxed requesting session is refused when code of {@code cmd} or
	 * PowerShell names a program by a path without an extension, both {@code print-key} and {@code print-key.exe} exist,
	 * and the session's commands may write only {@code print-key.exe}.
	 *
	 * @param shell  the shell
	 * @param option the option after which the shell's words are a command
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(dataProvider = "windowsShellsWithCodeOption")
	public void refusesWritableExeOfShellCode(String shell, String option) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-login-")).toRealPath();
			Path source = CodexSourceHomes.create(root, "source");
			Path folder = Files.createDirectories(source.resolve("bin"));
			for (String name : List.of("print-key", "print-key.exe"))
			{
				// The exact file is no program word of the shell, so it must not look like a secret that others may read
				Path program = CodexSourceHomes.ownerOnly(Files.writeString(folder.resolve(name), "native\0"));
				requireThat(program.toFile().setExecutable(true), "executable").isTrue();
			}
			useTokenCommand(source, shell, option, "~/bin/print-key");
			Path written = folder.resolve("print-key.exe");

			String refusal = findWriterRefusal(root, source, shell, written, Platform.WINDOWS_X64);

			requireThat(refusal, "refusal").contains(written.toString());
		}
	}

	/**
	 * Returns token commands that name a program by a path without an extension, followed by the files that exist under
	 * that name, the one that links to a program that runs other code and the one that the requesting session's commands
	 * may write.
	 *
	 * @return whether inline shell code names the program, the existing files, the linked file and the writable file, a
	 *   blank name standing for none, and whether the launch is refused
	 */
	@DataProvider
	public static Object[][] programsWithAndWithoutExtension()
	{
		List<String> both = List.of("print-key", "print-key.exe");
		return new Object[][]{
			{false, both, "", "", false},
			{false, both, "print-key", "", true},
			{false, both, "print-key.exe", "", true},
			{false, both, "", "print-key", true},
			{false, both, "", "print-key.exe", true},
			{true, both, "", "", false},
			{true, both, "", "print-key", true},
			{true, both, "", "print-key.exe", true},
			{true, List.of("print-key.exe"), "", "print-key.exe", true}};
	}

	/**
	 * Verifies that on Windows, a launch under a sandboxed requesting session checks both the file under the exact path
	 * of a token command's program and the {@code .exe} file of that path, because Windows runs the {@code .exe} file and
	 * the shell of Git for Windows the exact one.
	 *
	 * @param inShellCode whether inline shell code names the program, rather than the command itself
	 * @param existing    the files that exist under the program's name
	 * @param linked      the file that is a link to a program that runs other code, or blank for none
	 * @param writable    the file that the requesting session's commands may write, or blank for none
	 * @param refused     whether the launch is refused
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(dataProvider = "programsWithAndWithoutExtension")
	public void checksExactAndExtensionFiles(boolean inShellCode, List<String> existing, String linked, String writable,
		boolean refused) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-login-")).toRealPath();
			Path source = CodexSourceHomes.create(root, "source");
			Path programs = Files.createDirectories(root.resolve("programs"));
			Path target = Files.writeString(programs.resolve("python3.exe"), "native\0");
			requireThat(target.toFile().setExecutable(true), "executable").isTrue();
			// The .exe name is what Windows starts
			for (String name : List.of("sh.exe", "sh"))
			{
				requireThat(Files.writeString(programs.resolve(name), "native\0").toFile().setExecutable(true),
					"executable").isTrue();
			}
			// The folder lies in the source home, so that the shell code below can name the program by a ~/ path
			Path runner = Files.createDirectories(root.resolve("runner"));
			Path folder = Files.createDirectories(source.resolve("bin"));
			for (String name : existing)
			{
				if (name.equals(linked))
					Files.createSymbolicLink(folder.resolve(name), target);
				else
				{
					requireThat(Files.writeString(folder.resolve(name), "native\0").toFile().setExecutable(true),
						"executable").isTrue();
				}
			}
			if (inShellCode)
				useTokenCommand(source, "sh", "-c", "~/bin/print-key");
			else
				useTokenCommand(source, folder.resolve("print-key").toString(), "token");
			Files.writeString(Files.createDirectories(runner.resolve(".cat")).resolve("key_helper_programs.json"), """
				{"format_version": 1, "programs": ["print-key", "sh"]}
				""");
			Map<String, String> environment = Map.of("PATH", programs.toString(), Platform.WINDOWS_X64.homeVariable(),
				runner.toString());
			CodexAuthentication authentication = CodexAuthentication.read(
				new AuthenticationOptions(Optional.of(source), false), environment, Platform.WINDOWS_X64);
			JsonMapper json = JsonMapper.builder().build();
			// A blank name leads to a folder that holds none of the command's files
			Path written = root.resolve("written");
			if (!writable.isEmpty())
				written = folder.resolve(writable);
			ParentPolicy requester = new ParentPolicy(true, List.of(written), List.of(), List.of(), List.of(),
				HostAccess.NONE, false, List.of());

			authentication.withTrustedCommand(json, List.of(ParentPolicy.UNSANDBOXED), false, List.of(), environment);
			Optional<String> refusal = Optional.empty();
			try
			{
				authentication.withTrustedCommand(json, List.of(requester), false, List.of(), environment);
			}
			catch (SessionRefusedException e)
			{
				refusal = Optional.of(e.getMessage());
			}

			requireThat(refusal.isPresent(), "refused").withContext(refusal, "refusal").isEqualTo(refused);
			if (!linked.isEmpty())
				requireThat(refusal.orElseThrow(), "refusal").contains("which links to " + target);
			if (!writable.isEmpty())
				requireThat(refusal.orElseThrow().replace('\\', '/'), "refusal").
					contains(written.toString().replace('\\', '/'));
		}
	}

	/**
	 * Returns the words of token commands that name a key file by its path as the shell of Git for Windows writes it,
	 * with {@code %s} where the path stands.
	 *
	 * @return the words of each command
	 */
	@DataProvider
	public static Object[][] commandsNamingKeyByShellPath()
	{
		return new Object[][]{
			{List.of("cat", "%s")},
			{List.of("cat", "--key=%s")},
			{List.of("cat", "-F%s")},
			{List.of("sh", "-c", "cat '%s'")}};
	}

	/**
	 * Verifies that on Windows, a source home is refused when other users may read a key file that its token command
	 * names by a path such as {@code /c/keys/key}.
	 *
	 * @param words the words of the token command, with {@code %s} where the key file's path stands
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(dataProvider = "commandsNamingKeyByShellPath")
	public void refusesReadableKeyAtShellPath(List<String> words) throws IOException
	{
		// Requirement: R-I300
		skipUnlessWindows();
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-login-")).toRealPath();
			Path source = CodexSourceHomes.create(root, "source");
			Path key = CodexSourceHomes.readableByOthers(CodexSourceHomes.secret(root.resolve("key")));
			List<String> command = words.stream().map(word -> word.formatted(toShellPath(key))).toList();
			useTokenCommand(source, command.getFirst(), command.subList(1, command.size()).toArray(String[]::new));

			SessionRefusedException refusal = expectThrows(SessionRefusedException.class, () ->
				CodexAuthentication.read(new AuthenticationOptions(Optional.of(source), false), Map.of(),
					Platform.current()));

			requireThat(refusal.getMessage(), "refusal").contains(key + ", which a command names, may hold a secret").
				doesNotContain(CodexSourceHomes.SECRET);
		}
	}

	/**
	 * Verifies that on Windows, a harness home is refused when other users may read a key file that its token command
	 * names by a path such as {@code /c/keys/key}.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void refusesHarnessHomeKeyAtShellPath() throws IOException
	{
		// Requirement: R-I300
		skipUnlessWindows();
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-login-")).toRealPath();
			Path harnessHome = Files.createDirectories(root.resolve("harness-home"));
			Path key = CodexSourceHomes.readableByOthers(CodexSourceHomes.secret(root.resolve("key")));
			CodexSourceHomes.ownerOnly(CodexSourceHomes.configuration(harnessHome,
				tokenCommandConfiguration("cat", toShellPath(key))));
			Map<String, String> environment = Map.of("PATH", root.toString(), Platform.current().homeVariable(),
				root.resolve("runner").toString());
			CodexAuthentication authentication = CodexAuthentication.ofHarnessHome(harnessHome, environment);
			JsonMapper json = JsonMapper.builder().build();

			SessionRefusedException refusal = expectThrows(SessionRefusedException.class, () ->
				authentication.withTrustedCommand(json, List.of(ParentPolicy.UNSANDBOXED), false, List.of(), environment));

			requireThat(refusal.getMessage(), "refusal").contains(key + ", which a command names, may hold a secret").
				doesNotContain(CodexSourceHomes.SECRET);
		}
	}

	/**
	 * Verifies that on Windows, a session is denied reading a key file that its source home's token command names by a
	 * path such as {@code /c/keys/key}, and that a launch is refused when the requesting session's sandbox denies reading
	 * that file.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void hidesPrivateKeyAtShellPath() throws IOException
	{
		// Requirement: R-I300
		skipUnlessWindows();
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-login-")).toRealPath();
			Path source = CodexSourceHomes.create(root, "source");
			Path key = CodexSourceHomes.secret(root.resolve("key"));
			useTokenCommand(source, "cat", toShellPath(key));

			CodexAuthentication authentication = CodexAuthentication.read(
				new AuthenticationOptions(Optional.of(source), false), Map.of(), Platform.current());

			requireThat(authentication.secretFiles(), "secretFiles").contains(key);
			HarnessRunnerOptions options = authentication.withDeniedReads(CodexRunnerCli.options(new String[]{"serve",
				"--artifact", root.resolve("artifact").toString(), "--results", root.resolve("results").toString(),
				"--model", "gpt-6-luna", "--effort", "low"}, HarnessTemporaryRoot.withoutSession("no session")));
			requireThat(options.deniedReads(), "deniedReads").contains(key);
			ChildPolicy bound = new ChildPolicy(List.of(root), List.of(), List.of(key), List.of(), Set.of(), false);
			SessionRefusedException refusal = expectThrows(SessionRefusedException.class, () ->
				authentication.requireReadable(bound));
			requireThat(refusal.getMessage(), "refusal").contains("denies reading " + key);
		}
	}

	/**
	 * Verifies that on Windows, a launch under a sandboxed requesting session is refused when that session may write a
	 * key file that the token command names by a path such as {@code /c/keys/key}.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void refusesWritableKeyAtShellPath() throws IOException
	{
		// Requirement: R-I300
		skipUnlessWindows();
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-login-")).toRealPath();
			Path source = CodexSourceHomes.create(root, "source");
			Path written = Files.createDirectories(root.resolve("written"));
			Path key = CodexSourceHomes.secret(written.resolve("key"));
			useTokenCommand(source, "cat", toShellPath(key));

			String refusal = findWriterRefusal(root, source, "cat", written, Platform.current());

			requireThat(refusal, "refusal").contains("lets its commands write " + key);
		}
	}

	/**
	 * Verifies that on Windows, a launch under a sandboxed requesting session is refused when that session may write a
	 * script that the token command's shell code runs by a path such as {@code /c/tools/print-key}.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void refusesWritableScriptAtShellPath() throws IOException
	{
		// Requirement: R-I300
		skipUnlessWindows();
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-login-")).toRealPath();
			Path source = CodexSourceHomes.create(root, "source");
			Path written = Files.createDirectories(root.resolve("written"));
			Path script = Files.writeString(written.resolve("print-key"), "echo token\n");
			requireThat(script.toFile().setExecutable(true), "executable").isTrue();
			useShellCommand(source, "-c", "'" + toShellPath(script) + "'");

			String refusal = findWriterRefusal(root, source, "sh", written, Platform.current());

			requireThat(refusal, "refusal").contains("lets its commands write " + script);
		}
	}

	/**
	 * Verifies that on Windows, the file {@code \c\...\key} on the drive of the token command's working folder, which a
	 * native program opens for the argument {@code /c/.../key}, is checked as a key file: a session is denied reading it,
	 * and the source home is refused when a sandboxed requesting session may write it or other users may read it. The
	 * test is skipped when the account may not create a folder in {@code \c} on that drive.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void checksKeyThatNativeProgramOpens() throws IOException
	{
		// Requirement: R-I300
		skipUnlessWindows();
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-login-")).toRealPath();
			Path source = CodexSourceHomes.create(root, "source");
			Path driveFolder = source.getRoot().resolve("c");
			boolean isDriveFolderMissing = Files.notExists(driveFolder);
			try (TemporaryDirectories driveCleanup = new TemporaryDirectories())
			{
				Path folder = driveCleanup.add(createFolderOrSkip(driveFolder));
				// A folder at the drive's root lets every user read its new files, so create the key for its owner alone
				Path key = folder.resolve("key");
				SecretFile.create(key, CodexSourceHomes.SECRET.getBytes(UTF_8));
				useTokenCommand(source, "cat", "/c/" + folder.getFileName() + "/key");

				CodexAuthentication authentication = CodexAuthentication.read(
					new AuthenticationOptions(Optional.of(source), false), Map.of(), Platform.current());
				requireThat(authentication.secretFiles(), "secretFiles").contains(key);

				String writerRefusal = findWriterRefusal(root, source, "cat", folder, Platform.current());
				requireThat(writerRefusal, "writerRefusal").contains("lets its commands write " + key);

				CodexSourceHomes.readableByOthers(key);
				SessionRefusedException readerRefusal = expectThrows(SessionRefusedException.class, () ->
					CodexAuthentication.read(new AuthenticationOptions(Optional.of(source), false), Map.of(),
						Platform.current()));
				requireThat(readerRefusal.getMessage(), "readerRefusal").
					contains(key + ", which a command names, may hold a secret").
					doesNotContain(CodexSourceHomes.SECRET);
			}
			finally
			{
				if (isDriveFolderMissing)
					Files.deleteIfExists(driveFolder);
			}
		}
	}

	/**
	 * Verifies that on Windows, a token command whose own program is a path such as {@code /c/tools/print-key}, which
	 * names no drive to Windows, is refused.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void refusesShellPathAsProgramOnWindows() throws IOException
	{
		skipUnlessWindows();
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-login-")).toRealPath();
			Path source = CodexSourceHomes.create(root, "source");
			useTokenCommand(source, "/c/tools/print-key");
			Map<String, String> environment = Map.of("PATH", root.toString(), Platform.current().homeVariable(),
				root.resolve("runner").toString());
			CodexAuthentication authentication = CodexAuthentication.read(
				new AuthenticationOptions(Optional.of(source), false), environment, Platform.current());
			JsonMapper json = JsonMapper.builder().build();

			SessionRefusedException refusal = expectThrows(SessionRefusedException.class, () ->
				authentication.withTrustedCommand(json, List.of(ParentPolicy.UNSANDBOXED), false, List.of(), environment));

			requireThat(refusal.getMessage(), "refusal").
				contains("/c/tools/print-key, a path relative to the command's working folder");
		}
	}

	/**
	 * Skips a test on a platform other than Windows, where alone a path such as {@code /c/keys/key} names a file of
	 * drive C.
	 *
	 * @throws SkipException if the platform is not Windows
	 */
	private static void skipUnlessWindows()
	{
		if (!Platform.current().isWindows())
			throw new SkipException("Only Windows reads a path such as /c/keys/key as a path of drive C");
	}

	/**
	 * Returns a file's path as the shell of Git for Windows writes it, such as {@code /c/keys/key}.
	 *
	 * @param file the absolute path of a file on a Windows drive
	 * @return the path, which starts with the drive's lowercase letter
	 */
	private static String toShellPath(Path file)
	{
		String path = file.toString();
		return "/" + Character.toLowerCase(path.charAt(0)) + path.substring(2).replace('\\', '/');
	}

	/**
	 * Creates a new folder in a folder, which is created too if it does not exist.
	 *
	 * @param parent the folder that receives the new folder
	 * @return the new folder
	 * @throws SkipException if the account may not create a folder there
	 * @throws IOException   if a folder cannot be created for another reason
	 */
	private static Path createFolderOrSkip(Path parent) throws IOException
	{
		try
		{
			return Files.createTempDirectory(Files.createDirectories(parent), "cat-codex-login-");
		}
		catch (AccessDeniedException e)
		{
			throw new SkipException("This account may not create a folder in " + parent, e);
		}
	}

	/**
	 * Returns the refusal of a source home's token command under a requesting session whose sandbox lets its commands
	 * write one folder, after checking that the command is accepted under a requesting session without a sandbox.
	 *
	 * @param root     the test's directory, which receives the runner home and a folder of stand-in programs for
	 *                 {@code PATH}
	 * @param source   the source home
	 * @param program  the command's program, which the runner home lists among the programs that a key helper may run
	 * @param writable the folder that the requesting session's commands may write
	 * @param platform the platform that the launch runs on
	 * @return the refusal's message
	 * @throws IOException if the fixture cannot be written
	 */
	private static String findWriterRefusal(Path root, Path source, String program, Path writable,
		Platform platform) throws IOException
	{
		Path programs = Files.createDirectories(root.resolve("programs"));
		// The .exe name is what Windows starts
		for (String name : List.of(program + ".exe", program))
			requireThat(Files.writeString(programs.resolve(name), "native\0").toFile().setExecutable(true),
				"executable").isTrue();
		Path runner = Files.createDirectories(root.resolve("runner"));
		Files.writeString(Files.createDirectories(runner.resolve(".cat")).resolve("key_helper_programs.json"), """
			{"format_version": 1, "programs": ["%s"]}
			""".formatted(program));
		Map<String, String> environment = Map.of("PATH", programs.toString(), platform.homeVariable(),
			runner.toString());
		CodexAuthentication authentication = CodexAuthentication.read(
			new AuthenticationOptions(Optional.of(source), false), environment, platform);
		JsonMapper json = JsonMapper.builder().build();
		ParentPolicy requester = new ParentPolicy(true, List.of(writable), List.of(), List.of(), List.of(),
			HostAccess.NONE, false, List.of());

		authentication.withTrustedCommand(json, List.of(ParentPolicy.UNSANDBOXED), false, List.of(), environment);
		SessionRefusedException refusal = expectThrows(SessionRefusedException.class, () ->
			authentication.withTrustedCommand(json, List.of(requester), false, List.of(), environment));
		return refusal.getMessage();
	}

	/**
	 * Returns token commands that name a key file by a drive-relative path of drive {@code Q:}, which no test folder
	 * lies on.
	 *
	 * @return the words of each command
	 */
	@DataProvider
	public static Object[][] commandsNamingKeyOnOtherDrive()
	{
		return new Object[][]{
			{List.of("cat", "Q:key")},
			{List.of("cat", "Q:keys\\key")},
			{List.of("cat", "--key=Q:key")},
			{List.of("cat", "-FQ:key")},
			{List.of("sh", "-c", "cat Q:key")}};
	}

	/**
	 * Verifies that on Windows, a source home is refused when its token command names a key file by a drive-relative
	 * path of another drive than the command's folder.
	 *
	 * @param words the words of the token command
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(dataProvider = "commandsNamingKeyOnOtherDrive")
	public void refusesKeyOnOtherDrive(List<String> words) throws IOException
	{
		// Requirement: R-I300
		SessionRefusedException refusal = refuseReadOnWindows(words);

		requireThat(refusal.getMessage(), "refusal").contains("Q:/Keys/key");
	}

	/**
	 * Returns token commands that name a key file by a name that Java reads as no path while Windows may open it.
	 *
	 * @return the words of each command
	 */
	@DataProvider
	public static Object[][] commandsNamingUnreadableName()
	{
		return new Object[][]{
			{List.of("cat", "\\\\.\\C:\\keys\\key")},
			{List.of("cat", "C:\\keys\\key::$DATA")},
			{List.of("cat", "-Path:C:\\keys\\key::$DATA")},
			{List.of("sh", "-c", "cat 'C:\\keys\\key::$DATA'")}};
	}

	/**
	 * Verifies that on Windows, a source home is refused when its token command names a file by a name that Java reads
	 * as no path while Windows may open it.
	 *
	 * @param words the words of the token command
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(dataProvider = "commandsNamingUnreadableName")
	public void refusesUnreadableNameOnWindows(List<String> words) throws IOException
	{
		// Requirement: R-I300
		SessionRefusedException refusal = refuseReadOnWindows(words);

		requireThat(refusal.getMessage(), "refusal").contains("key").contains("C:/Keys/key");
	}

	/**
	 * Returns arguments that name a file on a share or a device by two separators of which at least one is a backslash.
	 *
	 * @return each argument
	 */
	@DataProvider
	public static Object[][] argumentsNamingUncPath()
	{
		return new Object[][]{
			{"\\\\localhost\\C$\\keys\\key"},
			{"--key=\\\\localhost\\C$\\keys\\key"},
			{"-Path:\\\\localhost\\C$\\keys\\key"}};
	}

	/**
	 * Verifies that on Windows, a launch under a sandboxed requesting session is refused when an argument of the token
	 * command names a file on a share or a device, while a session without a sandbox goes on.
	 *
	 * @param argument the argument
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(dataProvider = "argumentsNamingUncPath")
	public void refusesUncArgumentUnderSandbox(String argument) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-login-")).toRealPath();
			Path source = CodexSourceHomes.create(root, "source");
			useTokenCommand(source, "cat", argument);

			String refusal = findWriterRefusal(root, source, "cat", root.resolve("written"), Platform.WINDOWS_X64);

			requireThat(refusal, "refusal").contains("starts with two separators");
		}
	}

	/**
	 * Returns arguments that name a key file after a parameter's name and a colon.
	 *
	 * @return each argument
	 */
	@DataProvider
	public static Object[][] argumentsNamingKeyAfterParameter()
	{
		return new Object[][]{{"-Path:keys/key"}, {"-P:keys/key"}};
	}

	/**
	 * Verifies that a key file is checked when an argument names it after a parameter's name and a colon. On Windows,
	 * the last letter of a longer name and the colon also read as a drive, as {@code h:keys/key} does of
	 * {@code -Path:keys/key}, so there CAT refuses such an argument for that before it reads the file.
	 *
	 * @param argument the argument
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(dataProvider = "argumentsNamingKeyAfterParameter")
	public void checksKeyNamedAfterParameterName(String argument) throws IOException
	{
		// Requirement: R-I300
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-login-")).toRealPath();
			Path source = CodexSourceHomes.create(root, "source");
			Path key = source.resolve("keys/key");
			Files.createDirectories(key.getParent());
			CodexSourceHomes.readableByOthers(CodexSourceHomes.secret(key));
			useTokenCommand(source, "cat", argument);

			SessionRefusedException refusal = expectThrows(SessionRefusedException.class, () ->
				CodexAuthentication.read(new AuthenticationOptions(Optional.of(source), false), Map.of(),
					Platform.current()));

			String reason = key + ", which a command names, may hold a secret";
			if (Platform.current().isWindows() && argument.startsWith("-Path:"))
				reason = "names h:keys/key, which Windows reads from the current folder of drive H:";
			requireThat(refusal.getMessage(), "refusal").contains(reason).doesNotContain(CodexSourceHomes.SECRET);
		}
	}

	/**
	 * Returns token commands that name a key file below the command's folder by a path that Windows reads from that
	 * folder or under the home folder, with {@code %s} where the letter of the folder's drive stands, each with the
	 * file's path below the folder.
	 *
	 * @return the words of each command and the file's path
	 */
	@DataProvider
	public static Object[][] commandsNamingKeyFromFolder()
	{
		return new Object[][]{
			{List.of("cat", "%s:key"), "key"},
			{List.of("cat", "%s:keys\\key"), "keys/key"},
			{List.of("cat", "--key=%s:key"), "key"},
			{List.of("cat", "-F%s:key"), "key"},
			{List.of("sh", "-c", "cat '%s:key'"), "key"},
			// The command's folder is its home folder
			{List.of("cat", "~\\keys\\key"), "keys/key"}};
	}

	/**
	 * Verifies that on Windows, a key file that the token command names by a drive-relative path of its folder's drive,
	 * or by a path that starts with {@code ~\}, is kept from the session when its owner alone may read it, and that the
	 * source home is refused when other users may read it.
	 *
	 * @param words the words of the token command, with {@code %s} where the drive's letter stands
	 * @param file  the key file's path below the source home, which the command runs in
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(dataProvider = "commandsNamingKeyFromFolder")
	public void checksKeyNamedFromFolderOnWindows(List<String> words, String file) throws IOException
	{
		// Requirement: R-I300
		skipUnlessWindows();
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-login-")).toRealPath();
			Path source = CodexSourceHomes.create(root, "source");
			Path key = source.resolve(file);
			Files.createDirectories(key.getParent());
			CodexSourceHomes.secret(key);
			String drive = source.toString().substring(0, 1);
			List<String> command = words.stream().map(word -> word.formatted(drive)).toList();
			useTokenCommand(source, command.getFirst(), command.subList(1, command.size()).toArray(String[]::new));

			CodexAuthentication authentication = CodexAuthentication.read(
				new AuthenticationOptions(Optional.of(source), false), Map.of(), Platform.current());

			requireThat(authentication.secretFiles(), "secretFiles").contains(key);

			CodexSourceHomes.readableByOthers(key);
			SessionRefusedException refusal = expectThrows(SessionRefusedException.class, () ->
				CodexAuthentication.read(new AuthenticationOptions(Optional.of(source), false), Map.of(),
					Platform.current()));

			requireThat(refusal.getMessage(), "refusal").contains(key + ", which a command names, may hold a secret").
				doesNotContain(CodexSourceHomes.SECRET);
		}
	}

	/**
	 * Returns the forms in which a token command names a file below its folder by a path that is not a relative one.
	 *
	 * @return for each form, whether the path starts at the drive's root; it names the drive without a separator
	 *   otherwise
	 */
	@DataProvider
	public static Object[][] pathsFromFolderDrive()
	{
		return new Object[][]{{true}, {false}};
	}

	/**
	 * Verifies that on Windows, a launch with a sandbox is refused when the token command names a file in a subfolder of
	 * the project by a path such as {@code \proj\keys\key} or {@code C:keys\key}.
	 *
	 * @param startsAtRoot indicates whether the path starts at the drive's root
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(dataProvider = "pathsFromFolderDrive")
	public void refusesSubfolderKeyFromFolderDrive(boolean startsAtRoot) throws IOException
	{
		skipUnlessWindows();
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-login-")).toRealPath();
			Path source = CodexSourceHomes.create(root, "source");
			Path project = Files.createDirectories(root.resolve("project"));
			Path key = Files.createDirectories(project.resolve("keys")).resolve("key");
			CodexSourceHomes.secret(key);
			String path = key.toString();
			String argument = path.substring(0, 2) + "keys\\key";
			if (startsAtRoot)
				argument = path.substring(2);
			JsonMapper json = JsonMapper.builder().build();
			CodexSourceHomes.configuration(source.resolve(".codex"), """
				model_provider = "gateway"
				[model_providers.gateway]
				base_url = "https://gateway.example/v1"
				[model_providers.gateway.auth]
				command = "cat"
				args = [%s]
				cwd = %s
				""".formatted(json.writeValueAsString(argument), json.writeValueAsString(project.toString())));
			Path programs = Files.createDirectories(root.resolve("programs"));
			requireThat(Files.writeString(programs.resolve("cat.exe"), "native\0").toFile().setExecutable(true),
				"executable").isTrue();
			Map<String, String> environment = Map.of("PATH", programs.toString(), Platform.current().homeVariable(),
				root.resolve("runner").toString());
			CodexAuthentication authentication = CodexAuthentication.read(
				new AuthenticationOptions(Optional.of(source), false), environment, Platform.current());

			SessionRefusedException refusal = expectThrows(SessionRefusedException.class, () ->
				authentication.withTrustedCommand(json, List.of(ParentPolicy.UNSANDBOXED), true, List.of(project),
					environment));

			requireThat(refusal.getMessage(), "refusal").contains(argument + ", a file in a subfolder");
		}
	}

	/**
	 * Verifies that on Windows, a token command whose shell code runs a program by a drive-relative path, such as
	 * {@code C:print-key}, is refused.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void refusesDriveRelativeProgramWord() throws IOException
	{
		skipUnlessWindows();
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-login-")).toRealPath();
			Path source = CodexSourceHomes.create(root, "source");
			String program = source.toString().substring(0, 2) + "print-key";
			useShellCommand(source, "-c", program);
			Map<String, String> environment = Map.of("PATH", root.toString(), Platform.current().homeVariable(),
				root.resolve("runner").toString());
			CodexAuthentication authentication = CodexAuthentication.read(
				new AuthenticationOptions(Optional.of(source), false), environment, Platform.current());
			JsonMapper json = JsonMapper.builder().build();

			SessionRefusedException refusal = expectThrows(SessionRefusedException.class, () ->
				authentication.withTrustedCommand(json, List.of(ParentPolicy.UNSANDBOXED), false, List.of(), environment));

			requireThat(refusal.getMessage(), "refusal").contains("runs " + program + ", a path relative");
		}
	}

	/**
	 * Verifies that on Windows, a launch under a sandboxed requesting session is refused when that session may write the
	 * file that a native interpreter opens for a script argument such as {@code /c/tools/print-key}, which is
	 * {@code \c\tools\print-key} on the drive of the command's folder, even while that file does not exist.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void refusesMissingScriptAtNativePath() throws IOException
	{
		// Requirement: R-I300
		skipUnlessWindows();
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-login-")).toRealPath();
			Path source = CodexSourceHomes.create(root, "source");
			// A random name, so that no file of this path exists
			String folder = root.getFileName().toString();
			useTokenCommand(source, "python", "/c/" + folder + "/print-key");
			Path driveFolder = source.getRoot().resolve("c");

			String refusal = findWriterRefusal(root, source, "python", driveFolder, Platform.current());

			requireThat(refusal, "refusal").contains("lets its commands write " +
				driveFolder.resolve(folder).resolve("print-key"));
		}
	}

	/**
	 * Verifies that on Windows, a source home is accepted when other users may read a script that its token command
	 * gives a shell by a path such as {@code /c/tools/print-key}.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void acceptsReadableScriptAtShellPath() throws IOException
	{
		// Requirement: R-I300
		skipUnlessWindows();
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-login-")).toRealPath();
			Path source = CodexSourceHomes.create(root, "source");
			Path script = Files.writeString(root.resolve("print-key"), "echo token\n");
			CodexSourceHomes.readableByOthers(script);
			useShellCommand(source, toShellPath(script));

			CodexAuthentication.read(new AuthenticationOptions(Optional.of(source), false), Map.of(),
				Platform.current());
		}
	}

	/**
	 * Verifies that on Windows, a script that other users may use and that the token command's shell code runs by a path
	 * such as {@code /c/tools/print-key} is no file that the session must keep from its commands.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void leavesPublicScriptAtShellPath() throws IOException
	{
		// Requirement: R-I300
		skipUnlessWindows();
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-login-")).toRealPath();
			Path source = CodexSourceHomes.create(root, "source");
			Path script = Files.writeString(root.resolve("print-key"), "echo token\n");
			requireThat(script.toFile().setExecutable(true), "executable").isTrue();
			CodexSourceHomes.readableByOthers(script);
			useShellCommand(source, "-c", "'" + toShellPath(script) + "'");

			CodexAuthentication authentication = CodexAuthentication.read(
				new AuthenticationOptions(Optional.of(source), false), Map.of(), Platform.current());

			requireThat(authentication.secretFiles(), "secretFiles").doesNotContain(script);
		}
	}

	/**
	 * Returns the refusal of a source home whose token command Windows cannot be trusted to read.
	 *
	 * @param words the words of the token command
	 * @return the refusal
	 * @throws IOException if the fixture cannot be written
	 */
	private static SessionRefusedException refuseReadOnWindows(List<String> words) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-login-")).toRealPath();
			Path source = CodexSourceHomes.create(root, "source");
			useTokenCommand(source, words.getFirst(), words.subList(1, words.size()).toArray(String[]::new));
			Map<String, String> environment = Map.of("PATH", root.toString(), Platform.WINDOWS_X64.homeVariable(),
				root.resolve("runner").toString());

			return expectThrows(SessionRefusedException.class, () ->
				CodexAuthentication.read(new AuthenticationOptions(Optional.of(source), false), environment,
					Platform.WINDOWS_X64));
		}
	}

	/**
	 * Returns names by which Windows opens the file {@code keys\key} although Java reads them as no path.
	 *
	 * @return each name
	 */
	@DataProvider
	public static Object[][] streamsOfKey()
	{
		return new Object[][]{{"keys\\key::$DATA"}, {"keys\\key:token"}};
	}

	/**
	 * Verifies that on Windows, a key file is checked when the token command names one of its streams.
	 *
	 * @param name the name of the stream
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(dataProvider = "streamsOfKey")
	public void checksKeyNamedByStream(String name) throws IOException
	{
		// Requirement: R-I300
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-login-")).toRealPath();
			Path source = CodexSourceHomes.create(root, "source");
			// Windows reads the backslash as a separator, and this test's platform may read it as a letter of the name
			Path key = source.resolve("keys\\key");
			Files.createDirectories(key.getParent());
			CodexSourceHomes.readableByOthers(CodexSourceHomes.secret(key));
			useTokenCommand(source, "cat", name);
			Map<String, String> environment = Map.of("PATH", root.toString(), Platform.WINDOWS_X64.homeVariable(),
				root.resolve("runner").toString());

			SessionRefusedException refusal = expectThrows(SessionRefusedException.class, () ->
				CodexAuthentication.read(new AuthenticationOptions(Optional.of(source), false), environment,
					Platform.WINDOWS_X64));

			requireThat(refusal.getMessage(), "refusal").contains(key + ", which a command names, may hold a secret").
				doesNotContain(CodexSourceHomes.SECRET);
		}
	}

	/**
	 * Returns token commands that name files by a pattern, each with a part of the refusal.
	 *
	 * @return the words of each command and the part
	 */
	@DataProvider
	public static Object[][] commandsNamingPattern()
	{
		return new Object[][]{
			{List.of("cat", "keys/*"), "a pattern of file names that may match"},
			{List.of("cat", "C:/keys/*"), "a pattern of file names on a drive or a share"},
			{List.of("cat", "-Filter:*.txt"), "you can write them as two words"}};
	}

	/**
	 * Verifies that on Windows, a source home is refused when its token command names files by a pattern that CAT cannot
	 * check.
	 *
	 * @param words  the words of the token command
	 * @param reason a part of the refusal
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(dataProvider = "commandsNamingPattern")
	public void refusesKeyNamedByPattern(List<String> words, String reason) throws IOException
	{
		// Requirement: R-I300
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-login-")).toRealPath();
			Path source = CodexSourceHomes.create(root, "source");
			Files.createDirectories(source.resolve("keys"));
			CodexSourceHomes.secret(source.resolve("keys/key"));
			useTokenCommand(source, words.getFirst(), words.subList(1, words.size()).toArray(String[]::new));
			Map<String, String> environment = Map.of("PATH", root.toString(), Platform.WINDOWS_X64.homeVariable(),
				root.resolve("runner").toString());

			SessionRefusedException refusal = expectThrows(SessionRefusedException.class, () ->
				CodexAuthentication.read(new AuthenticationOptions(Optional.of(source), false), environment,
					Platform.WINDOWS_X64));

			requireThat(refusal.getMessage(), "refusal").contains(reason);
		}
	}

	/**
	 * Verifies that on Windows, a launch under a sandboxed requesting session is refused when that session may create a
	 * file that a pattern of the token command matches.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void refusesPatternOfWritableFolder() throws IOException
	{
		// Requirement: R-I300
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-login-")).toRealPath();
			Path source = CodexSourceHomes.create(root, "source");
			useTokenCommand(source, "cat", "../written/*");

			String refusal = findWriterRefusal(root, source, "cat", root.resolve("written"), Platform.WINDOWS_X64);

			requireThat(refusal, "refusal").contains("holds a pattern of file names");
		}
	}

	/**
	 * Verifies that on Windows, a launch under a sandboxed requesting session is refused when the text after the colon of
	 * a short option's drive, such as {@code -FC:/keys/key}, is a path that names no drive.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void refusesDrivePathOfShortOption() throws IOException
	{
		// Requirement: R-I300
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-login-")).toRealPath();
			Path source = CodexSourceHomes.create(root, "source");
			useTokenCommand(source, "cat", "-FC:/keys/key");

			String refusal = findWriterRefusal(root, source, "cat", root.resolve("written"), Platform.WINDOWS_X64);

			requireThat(refusal, "refusal").contains("holds the path /keys/key");
		}
	}

	/**
	 * Verifies that on Windows, a launch under a sandboxed requesting session is refused when the token command runs in a
	 * folder on a share.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void refusesFolderOnShare() throws IOException
	{
		// Requirement: R-I300
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-login-")).toRealPath();
			Path source = CodexSourceHomes.create(root, "source");
			CodexSourceHomes.configuration(source.resolve(".codex"),
				tokenCommandConfiguration("cat") + "cwd = \"\\\\\\\\server\\\\share\"\n");

			String refusal = findWriterRefusal(root, source, "cat", root.resolve("written"), Platform.WINDOWS_X64);

			requireThat(refusal, "refusal").contains("\\\\server\\share").contains("starts with two separators");
		}
	}

	/**
	 * Verifies that on Windows, a launch under a sandboxed requesting session is refused when the source home lies on a
	 * share, although its token command runs in a folder on a drive.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void refusesSourceHomeOnShare() throws IOException
	{
		// Requirement: R-I300
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-login-")).toRealPath();
			Path source = CodexSourceHomes.create(root, "source");
			Path share = WindowsShares.adminShare(source);
			JsonMapper json = JsonMapper.builder().build();
			CodexSourceHomes.configuration(source.resolve(".codex"),
				tokenCommandConfiguration("cat") + "cwd = " + json.writeValueAsString(root.toString()) + "\n");

			String refusal = findWriterRefusal(root, share, "cat", root.resolve("written"), Platform.current());

			requireThat(refusal, "refusal").contains(share.toString()).contains("starts with two separators");
		}
	}

	/**
	 * Verifies that on Windows, a launched session with a sandbox is refused a source home on a share that sets no token
	 * command, although no requesting session has a sandbox, while a launched session without a sandbox goes on.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void refusesShareHomeWithoutCommand() throws IOException
	{
		// Requirement: R-I300
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-login-")).toRealPath();
			Path source = CodexSourceHomes.create(root, "source");
			CodexSourceHomes.apiKeyLogin(source.resolve(".codex"));
			Path share = WindowsShares.adminShare(source);
			Map<String, String> environment = Map.of("PATH", "", Platform.current().homeVariable(),
				Files.createDirectory(root.resolve("runner")).toString());
			CodexAuthentication authentication = CodexAuthentication.read(
				new AuthenticationOptions(Optional.of(share), false), environment, Platform.current());
			JsonMapper json = JsonMapper.builder().build();
			List<ParentPolicy> requesters = List.of(ParentPolicy.UNSANDBOXED);
			authentication.withTrustedCommand(json, requesters, false, List.of(), environment);

			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> authentication.withTrustedCommand(json, requesters, true, List.of(), environment));

			requireThat(refusal.getMessage(), "message").contains(share.toString()).contains("starts with two separators");
		}
	}

	/**
	 * Verifies that on Windows, a launch under a sandboxed requesting session is refused when {@code PATH} names a folder
	 * on a share, while a session without a sandbox goes on.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void refusesSearchPathFolderOnShare() throws IOException
	{
		// Requirement: R-I300
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-login-")).toRealPath();
			Path source = CodexSourceHomes.create(root, "source");
			useTokenCommand(source, "cat");
			Path programs = Files.createDirectories(root.resolve("programs"));
			// The .exe name is what Windows starts
			for (String name : List.of("cat.exe", "cat"))
				requireThat(Files.writeString(programs.resolve(name), "native\0").toFile().setExecutable(true),
					"executable").isTrue();
			Map<String, String> environment = Map.of("PATH", "//server/share" + File.pathSeparator + programs,
				Platform.WINDOWS_X64.homeVariable(), root.resolve("runner").toString());
			CodexAuthentication authentication = CodexAuthentication.read(
				new AuthenticationOptions(Optional.of(source), false), environment, Platform.WINDOWS_X64);
			JsonMapper json = JsonMapper.builder().build();
			ParentPolicy requester = new ParentPolicy(true, List.of(root.resolve("written")), List.of(), List.of(),
				List.of(), HostAccess.NONE, false, List.of());

			authentication.withTrustedCommand(json, List.of(ParentPolicy.UNSANDBOXED), false, List.of(), environment);
			SessionRefusedException refusal = expectThrows(SessionRefusedException.class, () ->
				authentication.withTrustedCommand(json, List.of(requester), false, List.of(), environment));

			requireThat(refusal.getMessage(), "refusal").contains("starts with two separators");
		}
	}

	/**
	 * Verifies that a source home is accepted when other users may read the script file that its token command runs.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void acceptsReadableScriptThatCommandRuns() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-login-")).toRealPath();
			Path source = CodexSourceHomes.create(root, "source");
			Path script = CodexSourceHomes.readableByOthers(CodexSourceHomes.secret(root.resolve("print-key")));
			useShellCommand(source, script.toString().replace('\\', '/'));

			CodexAuthentication.read(new AuthenticationOptions(Optional.of(source), false), Map.of(), Platform.current());
		}
	}

	/**
	 * Writes a source home's {@code config.toml} whose provider's token command is {@code sh}.
	 *
	 * @param source    the source home
	 * @param arguments the arguments of {@code sh}
	 * @throws IOException if the configuration cannot be written
	 */
	private static void useShellCommand(Path source, String... arguments) throws IOException
	{
		useTokenCommand(source, "sh", arguments);
	}

	/**
	 * Writes a source home's {@code config.toml} whose provider has a token command.
	 *
	 * @param source    the source home
	 * @param program   the command's program
	 * @param arguments the command's arguments
	 * @throws IOException if the configuration cannot be written
	 */
	private static void useTokenCommand(Path source, String program, String... arguments) throws IOException
	{
		CodexSourceHomes.configuration(source.resolve(".codex"), tokenCommandConfiguration(program, arguments));
	}

	/**
	 * Returns the text of a {@code config.toml} whose provider has a token command.
	 *
	 * @param program   the command's program
	 * @param arguments the command's arguments
	 * @return the file's TOML text
	 */
	private static String tokenCommandConfiguration(String program, String... arguments)
	{
		JsonMapper json = JsonMapper.builder().build();
		return """
			model_provider = "gateway"
			[model_providers.gateway]
			base_url = "https://gateway.example/v1"
			[model_providers.gateway.auth]
			command = %s
			args = %s
			""".formatted(json.writeValueAsString(program), json.writeValueAsString(arguments));
	}

	/**
	 * Writes a source home's {@code config.toml} whose provider has a token command that is given as one line.
	 *
	 * @param source  the source home
	 * @param command the program followed by its arguments, separated by spaces, without quotes
	 * @throws IOException if the configuration cannot be written
	 */
	private static void useTokenCommandLine(Path source, String command) throws IOException
	{
		List<String> words = List.of(command.split(" "));
		useTokenCommand(source, words.getFirst(), words.subList(1, words.size()).toArray(String[]::new));
	}

	/**
	 * Verifies that a provider's own token command is run by the login service alone: the session's provider names
	 * neither the user's command nor its arguments, and the session's token command prints what the user's command
	 * printed.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(timeOut = 60_000)
	public void providerCommandRunsInService() throws IOException
	{
		// Requirement: R-I15, R-I19
		requireThat(Platform.current().isWindows() && Files.notExists(Path.of("C:/Program Files/Git/bin/sh.exe")),
			"windowsWithoutGitShell").isFalse();
		try (TemporaryDirectories cleanup = new TemporaryDirectories();
			CodexLoginService service = CodexLoginServices.start(cleanup, new CodexLoginServices.Keyring(null)))
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-login-")).toRealPath();
			Path source = CodexSourceHomes.create(root, "source");
			CodexSourceHomes.ownerOnly(Files.writeString(source.resolve("key"), COMMAND_TOKEN));
			CodexSourceHomes.configuration(source.resolve(".codex"), """
				model_provider = "gateway"
				[model_providers.gateway]
				base_url = "https://gateway.example/v1"
				[model_providers.gateway.auth]
				command = "sh"
				args = ["-c", "cat ~/key"]
				refresh_interval_ms = 0
				""");
			Launch launch = new Launch(source, CodexLoginServices.runnerEnvironment(service, Map.of()));

			try (CodexSessionLogin login = open(launch))
			{
				String settings = requireSessionHoldsNoLogin(root, login, launch.environment());
				requireThat(settings, "settings").doesNotContain("cat ~/key");
				Path codexFolder = Files.createDirectories(root.resolve("served/.codex"));
				login.writeKeyFile(codexFolder);
				requireThat(Files.readString(CodexAuthentication.keyFile(codexFolder)), "keyFile").
					doesNotContain(COMMAND_TOKEN);
				requireThat(printedToken(CodexAuthentication.keyFile(codexFolder)), "token").isEqualTo(COMMAND_TOKEN);
			}
		}
	}

	/**
	 * Creates a source home whose provider names its token command by the bare name {@code print-key}, the folder that
	 * holds that program, which only the runner's {@code PATH} names, and a runner home in which the user added that name
	 * to the programs that a key helper may run.
	 *
	 * @param root     the test's directory
	 * @param service  the login service
	 * @param baseUrl  the provider's base URL
	 * @param settings further lines of the provider's table
	 * @return the launch
	 * @throws IOException if the fixture cannot be written
	 */
	private static Launch bareCommandLaunch(Path root, CodexLoginService service, String baseUrl, String settings)
		throws IOException
	{
		// The stand-in is a script file, because CAT refuses a program that links to a shell. Windows starts no script
		// file by itself, so there it is a copy of findstr.exe, which prints the key file's line that holds the token. A
		// copy of cmd.exe would not do: its switch /c is a path that names no drive, which CAT refuses.
		Path programs = Files.createDirectory(root.resolve("programs"));
		String arguments = "[]";
		if (Platform.current().isWindows())
		{
			Files.copy(Path.of("C:/Windows/System32/findstr.exe"), programs.resolve("print-key.exe"));
			arguments = "[\"%s\", \"key\"]".formatted(COMMAND_TOKEN);
		}
		else
		{
			Path program = Files.writeString(programs.resolve("print-key"), "#!/bin/sh\ncat key\n");
			requireThat(program.toFile().setExecutable(true), "executable").isTrue();
		}

		Path source = CodexSourceHomes.create(root, "source");
		CodexSourceHomes.ownerOnly(Files.writeString(source.resolve("key"), COMMAND_TOKEN));
		CodexSourceHomes.ownerOnly(CodexSourceHomes.configuration(source.resolve(".codex"), """
			model_provider = "gateway"
			[model_providers.gateway]
			base_url = "%s"
			%s
			[model_providers.gateway.auth]
			command = "print-key"
			args = %s
			refresh_interval_ms = 0
			""".formatted(baseUrl, settings, arguments)));

		// Without this entry, a sandboxed requesting session would be refused the bare name, which is no approved program
		Path home = Files.createDirectories(root.resolve("runner"));
		Files.writeString(Files.createDirectory(home.resolve(".cat")).resolve("key_helper_programs.json"), """
			{"format_version": 1, "programs": ["print-key"]}
			""");

		Map<String, String> environment = new HashMap<>(CodexLoginServices.runnerEnvironment(service, Map.of()));
		environment.put("PATH", programs.toString());
		environment.put(Platform.current().homeVariable(), home.toString());
		return new Launch(source, environment);
	}

	/**
	 * Reads and opens a source home's login as a launch does for a sandboxed requesting session, whose commands may
	 * write one folder of the test's directory.
	 *
	 * @param root   the test's directory
	 * @param launch the launch
	 * @return the session's login
	 * @throws IOException if the login is refused
	 */
	private static CodexSessionLogin openForSandboxedRequester(Path root, Launch launch) throws IOException
	{
		ParentPolicy requester = new ParentPolicy(true, List.of(root.resolve("written")), List.of(), List.of(),
			List.of(), HostAccess.NONE, false, List.of());
		return CodexAuthentication.read(new AuthenticationOptions(Optional.of(launch.home()), false),
			launch.environment(), Platform.current()).
			withTrustedCommand(JsonMapper.builder().build(), List.of(requester), false, List.of(), launch.environment()).
			open(launch.environment());
	}

	/**
	 * Verifies that, with no sandboxed requesting session, the check leaves the token command as the source's
	 * configuration names it.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(timeOut = 60_000)
	public void unsandboxedCheckKeepsCommand() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories();
			CodexLoginService service = CodexLoginServices.start(cleanup, new CodexLoginServices.Keyring(null)))
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-unchecked-")).toRealPath();
			Launch launch = bareCommandLaunch(root, service, "https://gateway.example/v1", "");
			CodexAuthentication authentication = CodexAuthentication.read(
				new AuthenticationOptions(Optional.of(launch.home()), false), launch.environment(), Platform.current());

			CodexAuthentication checked = authentication.withTrustedCommand(JsonMapper.builder().build(),
				List.of(ParentPolicy.UNSANDBOXED), false, List.of(), launch.environment());

			requireThat(checked, "checked").isReferenceEqualTo(authentication, "authentication");
		}
	}

	/**
	 * Verifies that, for a sandboxed requesting session, the login service starts the file that was checked: the one
	 * that the runner's {@code PATH} leads the command's bare program name to.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(timeOut = 60_000)
	public void serviceStartsCheckedProgram() throws IOException
	{
		// Requirement: R-I19
		try (TemporaryDirectories cleanup = new TemporaryDirectories();
			CodexLoginService service = CodexLoginServices.start(cleanup, new CodexLoginServices.Keyring(null)))
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-checked-")).toRealPath();
			Launch launch = bareCommandLaunch(root, service, "https://gateway.example/v1", "");

			try (CodexSessionLogin login = openForSandboxedRequester(root, launch))
			{
				Path codexFolder = Files.createDirectories(root.resolve("served/.codex"));
				login.writeKeyFile(codexFolder);
				requireThat(printedToken(CodexAuthentication.keyFile(codexFolder)), "token").isEqualTo(COMMAND_TOKEN);
			}
		}
	}

	/**
	 * Verifies that, for a sandboxed requesting session, the login service's forwarder, which runs the token command
	 * of a provider with header secrets for each request it passes on, starts the file that was checked.
	 *
	 * @throws IOException          if the fixture cannot be written
	 * @throws InterruptedException if the request is interrupted
	 */
	@Test(timeOut = 60_000)
	public void forwarderStartsCheckedProgram() throws IOException, InterruptedException
	{
		// Requirement: R-I19
		AtomicReference<String> authorization = new AtomicReference<>();
		HttpServer provider = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
		provider.createContext("/", exchange ->
		{
			try (exchange)
			{
				authorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
				exchange.sendResponseHeaders(200, -1);
			}
		});
		provider.start();
		try (TemporaryDirectories cleanup = new TemporaryDirectories();
			CodexLoginService service = CodexLoginServices.start(cleanup, new CodexLoginServices.Keyring(null));
			HttpClient client = HttpClient.newHttpClient())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-checked-")).toRealPath();
			String baseUrl = "http://" + InetAddress.getLoopbackAddress().getHostAddress() + ":" +
				provider.getAddress().getPort() + "/v1";
			Launch launch = bareCommandLaunch(root, service, baseUrl,
				"http_headers = {\"X-Secret\" = \"" + HEADER_SECRET + "\"}");

			try (CodexSessionLogin login = openForSandboxedRequester(root, launch))
			{
				String settings = requireSessionHoldsNoLogin(root, login, launch.environment());
				Path codexFolder = Files.createDirectories(root.resolve("served/.codex"));
				login.writeKeyFile(codexFolder);
				HttpRequest request = HttpRequest.newBuilder(URI.create(provider(settings).path("base_url").asString() +
					"/responses")).
					header("Authorization", "Bearer " + printedToken(CodexAuthentication.keyFile(codexFolder))).
					POST(HttpRequest.BodyPublishers.ofString("{}")).
					build();
				HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());

				requireThat(response.statusCode(), "status").withContext(response.body(), "body").isEqualTo(200);
				requireThat(authorization.get(), "authorization").isEqualTo("Bearer " + COMMAND_TOKEN);
			}
		}
		finally
		{
			provider.stop(0);
		}
	}

	/**
	 * Verifies that the login service keeps a provider's token for the provider's own {@code refresh_interval_ms}: a
	 * provider that sets {@code 0} has its command run for each request, one that sets none has it run once for the
	 * requests that follow at once, as Codex's default of five minutes does, and the same holds for the
	 * {@code credential_export} command of a {@code gateway_oauth} provider.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(timeOut = 60_000)
	public void providerIntervalSetsTokenCaching() throws IOException
	{
		// Requirement: R-I19
		requireThat(Platform.current().isWindows() && Files.notExists(Path.of("C:/Program Files/Git/bin/sh.exe")),
			"windowsWithoutGitShell").isFalse();
		try (TemporaryDirectories cleanup = new TemporaryDirectories();
			CodexLoginService service = CodexLoginServices.start(cleanup, new CodexLoginServices.Keyring(null)))
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-interval-")).toRealPath();
			String command = """
				command = "sh"
				args = ["-c", "sh ~/count.sh"]
				""";
			String provider = """
				model_provider = "gateway"
				[model_providers.gateway]
				base_url = "https://gateway.example/v1"
				""";
			Map<String, String> configurations = Map.of(
				"everyRequest", provider + "[model_providers.gateway.auth]\n" + command + "refresh_interval_ms = 0\n",
				"defaultInterval", provider + "[model_providers.gateway.auth]\n" + command,
				"longInterval", provider + "[model_providers.gateway.auth]\n" + command +
					"refresh_interval_ms = 3600000\n",
				"exportEveryRequest", provider + "[model_providers.gateway.gateway_oauth]\n" +
					"issuer = \"https://issuer.example\"\n" +
					"[model_providers.gateway.gateway_oauth.credential_export]\n" + command +
					"refresh_interval_ms = 0\n",
				"exportDefaultInterval", provider + "[model_providers.gateway.gateway_oauth]\n" +
					"issuer = \"https://issuer.example\"\n" +
					"[model_providers.gateway.gateway_oauth.credential_export]\n" + command);
			Map<String, Integer> expected = Map.of("everyRequest", 3, "defaultInterval", 1, "longInterval", 1,
				"exportEveryRequest", 3, "exportDefaultInterval", 1);
			for (Map.Entry<String, String> entry : configurations.entrySet())
			{
				Path source = CodexSourceHomes.create(root, entry.getKey());
				CodexSourceHomes.ownerOnly(Files.writeString(source.resolve("count.sh"), """
					printf x >> "$HOME/runs"
					printf 'token-%s' "$(wc -c < "$HOME/runs" | tr -d ' ')"
					"""));
				CodexSourceHomes.configuration(source.resolve(".codex"), entry.getValue());
				Launch launch = new Launch(source, CodexLoginServices.runnerEnvironment(service, Map.of()));
				try (CodexSessionLogin login = open(launch))
				{
					Path codexFolder = Files.createDirectories(root.resolve(entry.getKey() + "-served/.codex"));
					login.writeKeyFile(codexFolder);
					Path keyFile = CodexAuthentication.keyFile(codexFolder);
					for (int request = 0; request < 3; ++request)
						printedToken(keyFile);
					requireThat(Files.readString(source.resolve("runs")).length(), entry.getKey()).
						isEqualTo(expected.get(entry.getKey()));
				}
			}
		}
	}

	/**
	 * Verifies that a provider whose {@code gateway_oauth} has a {@code credential_export} command is served like a
	 * provider's own token command: the session's provider holds neither {@code gateway_oauth} nor the user's command,
	 * and its token command prints what the export printed; and that one without {@code credential_export} is refused,
	 * naming the provider and {@code gateway_oauth}.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(timeOut = 60_000)
	public void gatewaySignInNeedsExport() throws IOException
	{
		// Requirement: R-I15, R-I19
		try (TemporaryDirectories cleanup = new TemporaryDirectories();
			CodexLoginService service = CodexLoginServices.start(cleanup, new CodexLoginServices.Keyring(null)))
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-login-")).toRealPath();
			Path source = CodexSourceHomes.create(root, "exported");
			CodexSourceHomes.ownerOnly(Files.writeString(source.resolve("export"), COMMAND_TOKEN));
			CodexSourceHomes.configuration(source.resolve(".codex"), """
				model_provider = "gateway"
				[model_providers.gateway]
				base_url = "https://gateway.example/v1"
				[model_providers.gateway.gateway_oauth]
				issuer = "https://issuer.example"
				[model_providers.gateway.gateway_oauth.credential_export]
				command = "sh"
				args = ["-c", "cat ~/export"]
				""");
			Launch launch = new Launch(source, CodexLoginServices.runnerEnvironment(service, Map.of()));
			try (CodexSessionLogin login = open(launch))
			{
				String settings = requireSessionHoldsNoLogin(root, login, launch.environment());
				requireThat(settings, "settings").doesNotContain("cat ~/export").doesNotContain("credential_export").
					doesNotContain("issuer.example");
				Path codexFolder = Files.createDirectories(root.resolve("served/.codex"));
				login.writeKeyFile(codexFolder);
				requireThat(printedToken(CodexAuthentication.keyFile(codexFolder)), "token").isEqualTo(COMMAND_TOKEN);
			}

			Path unexported = CodexSourceHomes.create(root, "unexported");
			CodexSourceHomes.configuration(unexported.resolve(".codex"), """
				model_provider = "gateway"
				[model_providers.gateway]
				base_url = "https://gateway.example/v1"
				[model_providers.gateway.gateway_oauth]
				issuer = "https://issuer.example"
				""");
			SessionRefusedException refusal = expectThrows(SessionRefusedException.class, () ->
				open(new Launch(unexported, CodexLoginServices.runnerEnvironment(service, Map.of()))));
			requireThat(refusal.getMessage(), "refusal").contains("gateway").contains("gateway_oauth");
		}
	}

	/**
	 * Verifies that a provider that sends its secret in headers is served through the login service's forwarder:
	 * the session's provider names the forwarder on a loopback address and holds neither the headers nor their
	 * values, and its token command prints a token that is none of the source's secrets.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void headerSecretThroughForwarder() throws IOException
	{
		// Requirement: R-I15, R-I19
		try (TemporaryDirectories cleanup = new TemporaryDirectories();
			CodexLoginService service = CodexLoginServices.start(cleanup, new CodexLoginServices.Keyring(null)))
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-login-")).toRealPath();
			Path source = CodexSourceHomes.create(root, "source");
			CodexSourceHomes.ownerOnly(CodexSourceHomes.configuration(source.resolve(".codex"), """
				model_provider = "gateway"
				[model_providers.gateway]
				base_url = "https://gateway.example/v1"
				http_headers = { "X-Inline-Key" = "%s" }
				env_http_headers = { "X-Variable-Key" = "GATEWAY_HEADER" }
				""".formatted(HEADER_SECRET)));
			Launch launch = new Launch(source, CodexLoginServices.runnerEnvironment(service,
				Map.of("GATEWAY_HEADER", HEADER_SECRET)));

			try (CodexSessionLogin login = open(launch))
			{
				String settings = requireSessionHoldsNoLogin(root, login, launch.environment());
				JsonNode provider = provider(settings);
				String baseUrl = provider.path("base_url").asString();
				requireThat(baseUrl, "baseUrl").startsWith("http://127.").doesNotContain("gateway.example");
				requireThat(settings, "settings").doesNotContain("X-Inline-Key").doesNotContain("X-Variable-Key").
					doesNotContain("GATEWAY_HEADER");
				Path codexFolder = Files.createDirectories(root.resolve("served/.codex"));
				login.writeKeyFile(codexFolder);
				String token = printedToken(CodexAuthentication.keyFile(codexFolder));
				requireThat(SECRETS, "secrets").doesNotContain(token);
				requireThat(login.modelHost(), "modelHost").isEqualTo("gateway.example");
			}
		}
	}

	/**
	 * Verifies that a launch that needs the login service is refused when the runner has none, naming the service.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void servedLoginNeedsService() throws IOException
	{
		// Requirement: R-I15, R-I19
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-login-")).toRealPath();
			Path source = CodexSourceHomes.create(root, "source");
			CodexSourceHomes.ownerOnly(Files.writeString(source.resolve(".codex/auth.json"), CodexLoginServices.signIn()));

			SessionRefusedException refusal = expectThrows(SessionRefusedException.class, () ->
				open(new Launch(source, Map.of("PATH", ""))));
			requireThat(refusal.getMessage(), "refusal").contains("login service");
			for (String secret : SECRETS)
				requireThat(refusal.getMessage(), "refusal").doesNotContain(secret);
		}
	}

	/**
	 * Verifies that a launch that needs the login service is refused with the server's reason when the server says why
	 * it gives its runners none.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void refusalNamesWhyNoService() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-login-")).toRealPath();
			Path source = CodexSourceHomes.create(root, "source");
			CodexSourceHomes.ownerOnly(Files.writeString(source.resolve(".codex/auth.json"), CodexLoginServices.signIn()));
			Map<String, String> environment = Map.of("PATH", "", CodexLoginService.SOCKET_VARIABLE, "",
				CodexLoginService.KEY_VARIABLE, "", CodexLoginService.UNAVAILABLE_VARIABLE,
				"The server rejected each folder");

			SessionRefusedException refusal = expectThrows(SessionRefusedException.class, () ->
				open(new Launch(source, environment)));
			requireThat(refusal.getMessage(), "refusal").contains("The server rejected each folder");
		}
	}

	/**
	 * Verifies that a source with no usable login is refused, naming the files, the keyring item and the variables
	 * that the runner read.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void refusesSourceWithoutLogin() throws IOException
	{
		// Requirement: R-I15, R-I19
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-login-")).toRealPath();
			Path source = CodexSourceHomes.create(root, "source");

			SessionRefusedException refusal = expectThrows(SessionRefusedException.class, () ->
				open(new Launch(source, Map.of("PATH", ""))));
			requireThat(refusal.getMessage(), "refusal").contains(source.resolve(".codex/auth.json").toString()).
				contains(source.resolve(".codex/config.toml").toString()).contains("Codex Auth").
				contains("CODEX_API_KEY").contains("OPENAI_API_KEY");
		}
	}

	/**
	 * Verifies that the session's credential stops serving once the session's login closes.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	// The test closes the login itself, which is what it verifies
	@SuppressWarnings("PMD.CloseResource")
	@Test
	public void closeEndsCredential() throws IOException
	{
		// Requirement: R-I15, R-I19
		try (TemporaryDirectories cleanup = new TemporaryDirectories();
			CodexLoginService service = CodexLoginServices.start(cleanup,
				new CodexLoginServices.Keyring(CodexLoginServices.signIn())))
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-login-")).toRealPath();
			Path source = CodexSourceHomes.create(root, "source");
			CodexSourceHomes.configuration(source.resolve(".codex"), "cli_auth_credentials_store = \"keyring\"\n");
			Path codexFolder = Files.createDirectories(root.resolve("served/.codex"));
			CodexSessionLogin login = open(new Launch(source, CodexLoginServices.runnerEnvironment(service, Map.of())));
			login.writeKeyFile(codexFolder);
			Path keyFile = CodexAuthentication.keyFile(codexFolder);
			requireThat(printedToken(keyFile), "token").isEqualTo(ACCESS_TOKEN);

			login.close();

			ByteArrayOutputStream errors = new ByteArrayOutputStream();
			int status = CodexTokenCommand.run(new String[]{keyFile.toString()}, new ByteArrayOutputStream(),
				new PrintStream(errors, true, UTF_8));
			requireThat(status, "status").isEqualTo(1);
			requireThat(errors.toString(UTF_8), "errors").doesNotContain(ACCESS_TOKEN);
			expectThrows(LoginRefusal.class, () -> CodexLoginClient.token(service.socket(), "unknown-credential"));
		}
	}

	/**
	 * Returns source Codex settings and logins, and the hosts that each lets the session send its model requests to.
	 *
	 * @return the source configuration, the source login file's content or {@code null} when there is none, and the
	 *   hosts
	 */
	@DataProvider
	public static Object[][] modelHosts()
	{
		String apiKey = "{\"auth_mode\": \"apikey\", \"OPENAI_API_KEY\": \"" + CodexSourceHomes.SECRET + "\"}";
		String signIn = CodexLoginServices.signIn();
		return new Object[][]
		{
			{"openai_base_url = \"http://LocalHost:2455/backend-api/codex\"\n", apiKey, Set.of("localhost")},
			{"""
				model_provider = "gateway"
				openai_base_url = "https://ignored.example/v1"
				[model_providers.gateway]
				base_url = "https://Gateway.Example/v1"
				""", apiKey, Set.of("gateway.example")},
			{"", apiKey, Set.of("api.openai.com")},
			{"forced_login_method = \"api\"\n", apiKey, Set.of("api.openai.com")},
			{"", signIn, Set.of("chatgpt.com")},
			{"cli_auth_credentials_store = \"keyring\"\n", null, Set.of("api.openai.com", "chatgpt.com")}
		};
	}

	/**
	 * Verifies that a session's model hosts are the host of the base URL of the source's selected provider,
	 * otherwise of the source's {@code openai_base_url} for a key, otherwise the host that Codex reaches for the
	 * source's login, and both the API and the ChatGPT host for a keyring login, whose kind only the login service
	 * reads.
	 *
	 * @param configuration the source's Codex configuration
	 * @param login         the source's login file, or {@code null} if it has none
	 * @param hosts         the expected model hosts
	 * @throws IOException if fixture I/O fails
	 */
	@Test(dataProvider = "modelHosts")
	public void findsModelHosts(String configuration, String login, Set<String> hosts)
		throws IOException
	{
		// Requirement: R-I15
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-model-host-")).toRealPath();
			Path source = CodexSourceHomes.create(root, "source");
			CodexSourceHomes.configuration(source.resolve(".codex"), configuration);
			if (login != null)
				CodexSourceHomes.ownerOnly(Files.writeString(source.resolve(".codex/auth.json"), login));

			CodexAuthentication authentication = CodexAuthentication.read(new AuthenticationOptions(
				Optional.of(source), false), Map.of("PATH", ""), Platform.current());

			requireThat(authentication.modelHosts(), "modelHosts").isEqualTo(hosts);
		}
	}
}
