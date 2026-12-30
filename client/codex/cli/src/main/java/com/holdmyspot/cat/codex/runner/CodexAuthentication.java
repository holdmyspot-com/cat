package com.holdmyspot.cat.codex.runner;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

import com.holdmyspot.cat.common.BoundedInput;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.optimizer.adapter.CredentialFile;
import com.holdmyspot.cat.common.runner.AuthenticationEvidence;
import com.holdmyspot.cat.common.runner.AuthenticationOptions;
import com.holdmyspot.cat.common.runner.HarnessRunnerOptions;
import com.holdmyspot.cat.common.runner.SecretFile;
import com.holdmyspot.cat.common.runner.SessionCommandLimits;
import com.holdmyspot.cat.common.runner.SourceHome;
import com.holdmyspot.cat.common.runner.login.CodexKeyring;
import com.holdmyspot.cat.common.runner.login.CodexLoginClient;
import com.holdmyspot.cat.common.runner.login.CodexLoginPlan;
import com.holdmyspot.cat.common.runner.login.CodexLoginService;
import com.holdmyspot.cat.common.runner.login.CodexLoginSource;
import com.holdmyspot.cat.common.runner.login.LoginRefusal;
import com.holdmyspot.cat.common.runner.login.WindowsCredentials;
import com.holdmyspot.cat.common.runner.policy.ApprovedKeyHelperPrograms;
import com.holdmyspot.cat.common.runner.launcher.RunnerArguments;
import com.holdmyspot.cat.common.runner.policy.ChildPolicy;
import com.holdmyspot.cat.common.runner.policy.CommandPaths;
import com.holdmyspot.cat.common.runner.policy.ParentPolicy;
import com.holdmyspot.cat.common.runner.policy.PolicyRefusal;
import com.holdmyspot.cat.common.runner.policy.SessionRefusedException;
import com.holdmyspot.cat.common.runner.policy.WildcardNames;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import tools.jackson.core.JacksonException;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;
import tools.jackson.dataformat.toml.TomlMapper;

/**
 * The Codex login that a nested session takes from its launch's source home, chosen as the user's own Codex chooses
 * it from the source's {@code config.toml}, {@code auth.json}, the operating system's keyring and the runner's
 * environment.
 * <p>
 * A nested session never holds a login that can change. A key that cannot change (an API key, the value that a
 * provider's {@code env_key} names, or an inline {@code experimental_bearer_token}) reaches the session through its key
 * file. Every other login (a ChatGPT sign-in in {@code auth.json} or in the keyring, a provider's own token command,
 * a {@code gateway_oauth} provider's {@code credential_export} command, and a provider whose secret travels in
 * headers) is served by the login service of the request server that serves the top-level session, which alone reads
 * the source login and runs the source's commands; the session's key file then holds a per-session credential for that
 * service.
 * In either case the session's provider runs CAT's token command, which prints the key or asks the service.
 * <p>
 * {@link #read} decides the route from the source's files without reading a sign-in; {@link #open} opens the
 * session's login, through the service when the route needs it, and returns what the session's Codex folder receives.
 * <p>
 * The description of an instance holds no secret.
 * <p>
 * <b>Thread Safety:</b> This class is immutable and thread-safe.
 */
public final class CodexAuthentication
{
	/**
	 * The name of the Codex folder in a home folder.
	 */
	public static final String FOLDER = ".codex";
	/**
	 * The variable with which Codex moves its folder.
	 */
	public static final String FOLDER_VARIABLE = "CODEX_HOME";
	/**
	 * The name of Codex's login file in its folder.
	 */
	public static final String LOGIN = CodexLoginSource.LOGIN_FILE;
	/**
	 * The name of Codex's configuration file in its folder.
	 */
	private static final String CONFIGURATION = "config.toml";
	/**
	 * The most bytes of a source file that the runner reads.
	 */
	private static final int MAXIMUM_FILE_BYTES = 1_048_576;
	/**
	 * The built-in provider that Codex selects when {@code model_provider} is not set.
	 */
	private static final String DEFAULT_PROVIDER = "openai";
	/**
	 * The identifier of the custom provider that stands for the built-in one in a session's configuration.
	 */
	private static final String SESSION_PROVIDER = "cat-openai";
	/**
	 * The base URL of the OpenAI API, which the built-in provider reaches with a key.
	 */
	private static final String API_BASE_URL = "https://api.openai.com/v1";
	/**
	 * The base URL that the built-in provider reaches with a ChatGPT sign-in.
	 */
	private static final String CHATGPT_BASE_URL = "https://chatgpt.com/backend-api/codex";
	/**
	 * The header that names a ChatGPT sign-in's account.
	 */
	static final String ACCOUNT_HEADER = "ChatGPT-Account-ID";
	/**
	 * The top-level settings of {@code config.toml} that choose the session's login or its model host.
	 */
	private static final List<String> LOGIN_SETTINGS = List.of("model_provider", "openai_base_url",
		"forced_login_method", "cli_auth_credentials_store");
	/**
	 * The variables of the runner's environment that hold an API key, in the order in which they are read.
	 */
	private static final List<String> KEY_VARIABLES = List.of("CODEX_API_KEY", "OPENAI_API_KEY");
	/**
	 * The name of the key file in a session's Codex folder.
	 */
	private static final String KEY_FILE = "cat-api-key";
	/**
	 * How long Codex runs a source provider's token command when the provider sets no timeout, in milliseconds.
	 */
	private static final long DEFAULT_COMMAND_TIMEOUT_MS = 5000;
	/**
	 * How long a source provider's token output serves when the provider sets no interval, in milliseconds.
	 */
	private static final long DEFAULT_REFRESH_INTERVAL_MS = 300_000;
	/**
	 * The top-level setting that gates the hosted web search tool.
	 */
	private static final String WEB_SEARCH = "web_search";
	/**
	 * The {@code web_search} value that Codex uses when a configuration sets none.
	 */
	private static final String DEFAULT_WEB_SEARCH = "cached";
	/**
	 * The part of the evidence of a harness home's authentication, the login that the folder holds.
	 */
	private static final String HARNESS_HOME_PART = "harness-home";
	/**
	 * The keyring item's part of the evidence.
	 */
	private static final String KEYRING_PART = "keyring:" + CodexKeyring.SERVICE;

	/**
	 * How the session receives its login.
	 */
	private sealed interface Route
	{
	}

	/**
	 * A key that cannot change, which the session's key file holds.
	 *
	 * @param key  the key
	 * @param part the evidence's name of where the key came from
	 */
	private record Key(String key, String part) implements Route
	{
		@Override
		public String toString()
		{
			return "Key{part=" + part + "}";
		}
	}

	/**
	 * A login that the request server's login service serves.
	 *
	 * @param plan the plan that the service opens
	 */
	private record Served(CodexLoginPlan plan) implements Route
	{
		@Override
		public String toString()
		{
			return "Served{plan=" + plan.getClass().getSimpleName() + "}";
		}
	}

	/**
	 * The login that a harness home of the caller's choice holds, which the session's Codex reads itself.
	 *
	 * @param commandSettings the TOML dotted keys that make the session's Codex run the folder's token command as CAT
	 *                        checked it, or empty text if the folder sets no command or CAT did not check it
	 * @param launcher        the program that starts the command so that it looks up programs on the runner's
	 *                        {@code PATH}, which the sessions' commands must be unable to change, or {@code null} if
	 *                        {@code commandSettings} names none
	 */
	private record HarnessHome(String commandSettings, Path launcher) implements Route
	{
		@Override
		public String toString()
		{
			return "HarnessHome";
		}
	}

	private final SourceHome source;
	/**
	 * The platform that the runner runs on.
	 */
	private final Platform platform;
	private final Path folder;
	private final Path configuration;
	private final String providerId;
	private final ObjectNode provider;
	private final boolean openaiLogin;
	private final Optional<String> openaiBaseUrl;
	private final String forcedLoginMethod;
	private final Route route;
	/**
	 * The command of the source's configuration that the login service runs for the session's token, or {@code null} if
	 * it runs none.
	 */
	private final CodexLoginPlan.Command sourceCommand;
	private final List<String> settingNames;
	private final List<String> loginParts;
	private final List<Path> secretFiles;
	private final List<Path> sourceFiles;
	/**
	 * The files that the runner or the login service reads from a home that the launch names, whether or not they exist.
	 */
	private final List<Path> sourceHomeFiles;
	private final String webSearch;
	/**
	 * The files of the source home or the harness home that can hold a login, of which the session's project needs no
	 * copy: of a source home, those of both harnesses. A file that does not exist is listed too.
	 */
	private final List<Path> loginFiles;

	/**
	 * Creates an authentication.
	 *
	 * @param source            the source home
	 * @param platform          the platform that the runner runs on
	 * @param folder            the source's Codex folder
	 * @param configuration     the source's {@code config.toml}, which may not exist
	 * @param providerId        the identifier of the selected provider
	 * @param provider          the selected custom provider's table, or {@code null} for the built-in provider
	 * @param openaiLogin       {@code true} if the session uses the source's OpenAI login: a stored login, an API key
	 *                          or a key in the runner's environment
	 * @param openaiBaseUrl     the source's {@code openai_base_url}, or empty
	 * @param forcedLoginMethod the source's {@code forced_login_method}, or empty text
	 * @param route             how the session receives its login
	 * @param sourceCommand     the command that the login service runs for the session's token, or {@code null}
	 * @param settingNames      the names of the source's settings that chose the login, in order
	 * @param loginParts        the evidence's names of the logins that the runner or the service reads
	 * @param secretFiles       the source files that hold a secret
	 * @param sourceFiles       the source files that the runner or the service reads for the session's credential
	 * @param sourceHomeFiles   the files that the runner or the service reads from a home that the launch names
	 * @param webSearch         the source's {@code web_search} value
	 * @param loginFiles        the files of the source home or the harness home, and of the runner's own home and
	 *                          harness folders, that can hold a login
	 */
	@SuppressWarnings("checkstyle:ParameterNumber")
	private CodexAuthentication(SourceHome source, Platform platform, Path folder, Path configuration,
		String providerId, ObjectNode provider, boolean openaiLogin, Optional<String> openaiBaseUrl,
		String forcedLoginMethod, Route route, CodexLoginPlan.Command sourceCommand, List<String> settingNames,
		List<String> loginParts, List<Path> secretFiles, List<Path> sourceFiles, List<Path> sourceHomeFiles,
		String webSearch, List<Path> loginFiles)
	{
		this.source = source;
		this.platform = platform;
		this.folder = folder;
		this.configuration = configuration;
		this.providerId = providerId;
		this.provider = provider;
		this.openaiLogin = openaiLogin;
		this.openaiBaseUrl = openaiBaseUrl;
		this.forcedLoginMethod = forcedLoginMethod;
		this.route = route;
		this.sourceCommand = sourceCommand;
		this.settingNames = settingNames;
		this.loginParts = loginParts;
		this.secretFiles = secretFiles;
		this.sourceFiles = sourceFiles;
		this.sourceHomeFiles = sourceHomeFiles;
		this.webSearch = webSearch;
		this.loginFiles = loginFiles;
	}

	/**
	 * Reads the login of a launch's source home. The source's Codex folder is {@code .codex} in a home that the launch
	 * names; otherwise it is the folder that the runner's {@code CODEX_HOME} names, or else {@code .codex} in the
	 * runner's home folder.
	 * <p>
	 * The selected provider decides: a custom provider's header secrets, {@code gateway_oauth} with
	 * {@code credential_export}, own {@code auth} command, {@code experimental_bearer_token} or {@code env_key}, in that
	 * order, or else the source's OpenAI login, which is also the built-in provider's. The OpenAI login is the login that
	 * {@code cli_auth_credentials_store} keeps: the keyring for {@code keyring} and {@code auto}, which the login service
	 * reads; otherwise {@code auth.json}, which holds a ChatGPT sign-in that the service serves or an API key; and
	 * without it the runner's {@code CODEX_API_KEY} or else {@code OPENAI_API_KEY}. The runner tells a sign-in from an
	 * API key by the types of the file's top-level values and reads only an API key.
	 * <p>
	 * A source file holds a secret when it is {@code auth.json}, the keyring's age-encrypted file, a file that the
	 * selected provider's token or {@code credential_export} command names in its arguments by an absolute path, a path
	 * under {@code ~/} or a path relative to the command's working folder, unless it is a program that the command runs
	 * and that other users may use, or a file that another user owns and every user may read, as
	 * {@link SecretFile#isPublicFileOfAnotherUser(Path)} finds, or
	 * {@code config.toml} when the selected provider holds {@code experimental_bearer_token} or {@code http_headers}.
	 * On Windows, a command's path such as {@code /c/keys/key} names {@code C:/keys/key}. A file at
	 * {@code \c\keys\key} on the drive of the command's working folder, which a native program opens for that path,
	 * holds a secret too when an argument of the program names it and it exists. Also on Windows, {@code ~\} names the
	 * home folder as {@code ~/} does, and a drive-relative path of the working folder's drive, such as
	 * {@code C:keys\key}, is a path relative to that folder.
	 * <p>
	 * Each of these files must hold its secret safely, as {@link SecretFile} decides from its metadata, so that other
	 * users may not read it. A program or script file that the command runs need not, unless the runner or the login
	 * service reads it for the credential itself.
	 *
	 * @param options     the launch's choice of source home
	 * @param environment the runner's environment, which holds the variable that the selected provider's
	 *                    {@code env_key} names and the API key variables
	 * @param platform    the platform whose home variable names the runner's home folder
	 * @return the authentication
	 * @throws NullPointerException    if any of the arguments are null
	 * @throws SessionRefusedException if the source home does not exist; if its {@code config.toml} or
	 *                                 {@code auth.json} cannot be parsed; if the selected provider has no table, signs
	 *                                 in through {@code gateway_oauth} without {@code credential_export}, names in
	 *                                 {@code env_key} or {@code env_http_headers} a variable that {@code environment}
	 *                                 does not set, or sends header secrets without a base URL or with the OpenAI
	 *                                 login; if {@code cli_auth_credentials_store} names no store; if the source holds
	 *                                 no login; if a base URL names no host; if a file that must hold its secret safely
	 *                                 does not; or if on Windows the command names a drive-relative path of another
	 *                                 drive than its working folder, or a name that {@link CommandPaths#toOpenedName} or
	 *                                 {@link WildcardNames#requireNoMatchingFile} refuses. The reason names the files or
	 *                                 the setting and never quotes a secret.
	 * @throws IOException             if a source file cannot be read
	 */
	public static CodexAuthentication read(AuthenticationOptions options, Map<String, String> environment,
		Platform platform) throws IOException
	{
		requireThat(options, "options").isNotNull();
		requireThat(environment, "environment").isNotNull();
		requireThat(platform, "platform").isNotNull();
		SourceHome source = options.sourceHome(environment, platform);
		Path folder = source.folder(FOLDER, FOLDER_VARIABLE, environment);
		Path configuration = folder.resolve(CONFIGURATION);
		JsonNode values = readConfiguration(configuration);
		String providerId = values.path("model_provider").asString(DEFAULT_PROVIDER);
		JsonNode table = values.path("model_providers").path(providerId);
		boolean builtin = providerId.equals(DEFAULT_PROVIDER);
		if (!builtin && !table.isObject())
		{
			throw new SessionRefusedException("CAT does not start the session: " + configuration + " sets " +
				"model_provider to a provider without a [model_providers." + providerId + "] table, so CAT cannot " +
				"tell where the session's requests go or which credential they use. Add the provider's table, or name " +
				"another source home with " + AuthenticationOptions.HOME_OPTION + ".");
		}
		ObjectNode provider = null;
		if (!builtin)
			provider = (ObjectNode) table;
		Optional<String> openaiBaseUrl = Optional.ofNullable(values.path("openai_base_url").asString(null));
		ReadState state = new ReadState(source, folder, configuration, providerId, environment, platform,
			source.directory(),
			null);
		Route route;
		boolean openaiLogin = false;
		if (provider == null)
		{
			route = state.openaiLogin(values);
			openaiLogin = true;
		}
		else
		{
			Optional<Route> own = state.providerLogin(provider);
			if (own.isPresent())
				route = own.get();
			else
			{
				route = state.openaiLogin(values);
				openaiLogin = true;
			}
		}

		Optional<String> baseUrl = Optional.empty();
		String baseUrlSetting = "";
		if (provider != null && provider.path("base_url").isString())
		{
			baseUrl = Optional.of(provider.path("base_url").asString());
			baseUrlSetting = "model_providers." + providerId + ".base_url";
		}
		else if (provider == null && route instanceof Key && openaiBaseUrl.isPresent())
		{
			baseUrl = openaiBaseUrl;
			baseUrlSetting = "openai_base_url";
		}
		if (baseUrl.isPresent())
		{
			urlHost(configuration, baseUrlSetting, baseUrl.get());
		}
		if (provider == null && openaiBaseUrl.isPresent())
			urlHost(configuration, "openai_base_url", openaiBaseUrl.get());
		Set<Path> credentialSources = state.credentialSources();
		List<Path> secretFiles = state.findSecretFiles();
		Set<Path> sourceFiles = new LinkedHashSet<>();
		if (Files.exists(configuration))
			sourceFiles.add(configuration);
		sourceFiles.addAll(credentialSources);
		List<Path> sourceHomeFiles = List.of();
		if (source.named())
		{
			// The configuration and the login files are listed even when absent: creating one chooses the credential
			Set<Path> named = new LinkedHashSet<>(List.of(configuration, folder.resolve(LOGIN)));
			if (state.keyringFile != null)
				named.add(state.keyringFile);
			named.addAll(credentialSources);
			sourceHomeFiles = List.copyOf(named);
		}
		List<String> settingNames = new ArrayList<>();
		for (String name : LOGIN_SETTINGS)
		{
			if (values.has(name))
				settingNames.add(name);
		}
		if (provider != null)
			settingNames.add("model_providers." + providerId);
		return new CodexAuthentication(source, platform, folder, configuration, providerId, provider, openaiLogin,
			openaiBaseUrl, values.path("forced_login_method").asString(""), route, state.sourceCommand,
			List.copyOf(settingNames), List.copyOf(state.loginParts), secretFiles,
			List.copyOf(sourceFiles), sourceHomeFiles, values.path(WEB_SEARCH).asString(DEFAULT_WEB_SEARCH),
			SessionCommandLimits.withRunnerLoginFiles(
				SessionCommandLimits.sourceHomeLoginFiles(source, environment, platform), environment, platform));
	}

	/**
	 * Returns the authentication of a session that runs in a harness home of the caller's choice. The session's Codex
	 * takes its login from that folder, as the user's own Codex does, so the runner reads no login, copies none and
	 * writes no key file. The folder's
	 * {@code config.toml} decides the hosts that the session's commands may reach for the session's model requests.
	 * Neither the session's commands nor its project get the login files of that folder, or of the runner's own home and
	 * harness folders, as {@link SessionCommandLimits#withRunnerLoginFiles} names them.
	 *
	 * @param harnessHome the absolute folder that the session uses as its Codex home
	 * @param environment the runner's environment
	 * @return the authentication
	 * @throws NullPointerException    if any of the arguments are null
	 * @throws SessionRefusedException if the folder's configuration cannot be parsed, names a provider without a table
	 *                                 or has entries in a permission profile that CAT gives the session
	 * @throws IOException             if the folder's configuration cannot be read
	 */
	public static CodexAuthentication ofHarnessHome(Path harnessHome, Map<String, String> environment)
		throws IOException
	{
		requireThat(harnessHome, "harnessHome").isNotNull();
		requireThat(environment, "environment").isNotNull();
		SourceHome source = new SourceHome(harnessHome, true);
		Path configuration = harnessHome.resolve(CONFIGURATION);
		JsonNode values = readConfiguration(configuration);
		CodexConnectionConfiguration.requireNoProfileEntries(configuration, values);
		String providerId = values.path("model_provider").asString(DEFAULT_PROVIDER);
		JsonNode table = values.path("model_providers").path(providerId);
		ObjectNode provider = null;
		if (!providerId.equals(DEFAULT_PROVIDER))
		{
			if (!table.isObject())
			{
				throw new SessionRefusedException("CAT does not start the session: " + configuration + " sets " +
					"model_provider to a provider without a [model_providers." + providerId + "] table, so CAT cannot " +
					"tell where the session's requests go. Add the provider's table.");
			}
			provider = (ObjectNode) table;
		}
		Optional<String> openaiBaseUrl = Optional.ofNullable(values.path("openai_base_url").asString(null));
		List<Path> loginFiles = new ArrayList<>(SessionCommandLimits.harnessFiles(
			Map.of(FOLDER_VARIABLE, harnessHome.toString()), Platform.current()));
		loginFiles.add(keyringFile(harnessHome));
		return new CodexAuthentication(source, Platform.current(), harnessHome, configuration, providerId, provider, false,
			openaiBaseUrl, "", new HarnessHome("", null), null, List.of(), List.of(HARNESS_HOME_PART), List.of(), List.of(),
			List.of(), values.path(WEB_SEARCH).asString(DEFAULT_WEB_SEARCH),
			SessionCommandLimits.withRunnerLoginFiles(loginFiles, environment, Platform.current()));
	}

	/**
	 * Returns the file in which Codex keeps a keyring login of a Codex folder, encrypted with a key that the keyring
	 * holds.
	 *
	 * @param folder the Codex folder
	 * @return the file
	 */
	private static Path keyringFile(Path folder)
	{
		return folder.resolve(WindowsCredentials.AGE_FILE);
	}

	/**
	 * Indicates whether this is the authentication of a harness home of the caller's choice.
	 *
	 * @return {@code true} for a harness home
	 */
	public boolean isHarnessHome()
	{
		return route instanceof HarnessHome;
	}

	/**
	 * Reads a source's configuration.
	 *
	 * @param configuration the file
	 * @return the file's values, or an empty object if the file does not exist
	 * @throws SessionRefusedException if the file cannot be parsed
	 * @throws IOException             if the file cannot be read
	 */
	private static JsonNode readConfiguration(Path configuration) throws IOException
	{
		TomlMapper mapper = TomlMapper.builder().build();
		if (!Files.exists(configuration))
			return mapper.createObjectNode();
		try
		{
			return mapper.readTree(BoundedInput.readUtf8(configuration, MAXIMUM_FILE_BYTES, "Codex configuration"));
		}
		catch (JacksonException _)
		{
			throw new SessionRefusedException("CAT does not start the session: the source's Codex configuration " +
				configuration + " cannot be parsed, so CAT cannot tell which credential it selects. Correct the file.");
		}
	}

	/**
	 * Returns the host of a base URL.
	 *
	 * @param configuration the configuration that names the URL
	 * @param setting       the setting that names the URL
	 * @param baseUrl       the URL
	 * @return the host, in lower case
	 * @throws SessionRefusedException if the URL is malformed or names no host
	 */
	private static String urlHost(Path configuration, String setting, String baseUrl) throws SessionRefusedException
	{
		String host;
		try
		{
			host = URI.create(baseUrl.strip()).getHost();
		}
		catch (IllegalArgumentException e)
		{
			throw new SessionRefusedException("CAT does not start the session: " + configuration + " sets " + setting +
				" to a malformed URL: " + baseUrl + ". Name the gateway's URL there.", e);
		}
		if (host == null || host.isBlank())
		{
			throw new SessionRefusedException("CAT does not start the session: " + configuration + " sets " + setting +
				" to a URL without a host: " + baseUrl + ". Name the gateway's URL there.");
		}
		return host.toLowerCase(Locale.ROOT);
	}

	/**
	 * What {@link #read} collects while it decides the route.
	 */
	private static final class ReadState
	{
		private final SourceHome source;
		private final Path folder;
		private final Path configuration;
		private final String providerId;
		private final String settingPrefix;
		private final Map<String, String> environment;
		/**
		 * The platform that the runner runs on.
		 */
		private final Platform platform;
		/**
		 * The folder that {@code ~/} names in a command.
		 */
		private final Path commandHome;
		/**
		 * The folder that a command runs in if its table names none, or {@code null} to leave it to the program that runs
		 * the command.
		 */
		private final Path defaultDirectory;
		/**
		 * The files that hold a secret and that the runner or the login service reads for the session's credential.
		 */
		private final Set<Path> loginFiles = new LinkedHashSet<>();
		/**
		 * The files that hold a secret that the token or {@code credential_export} command names.
		 */
		private final Set<Path> commandFiles = new LinkedHashSet<>();
		/**
		 * The programs and script files that the token or {@code credential_export} command runs and names by their paths.
		 * Other users may read one that holds no credential that the runner or the login service reads.
		 */
		private final Set<Path> runFiles = new HashSet<>();
		private final List<String> loginParts = new ArrayList<>();
		/**
		 * The age-encrypted file that the keyring's login is read from, or {@code null} if the login is not in the
		 * keyring.
		 */
		private Path keyringFile;
		/**
		 * The selected provider's token or {@code credential_export} command, or {@code null} if it has none.
		 */
		private CodexLoginPlan.Command sourceCommand;

		/**
		 * Creates a state.
		 *
		 * @param source           the source home
		 * @param folder           the source's Codex folder
		 * @param configuration    the source's {@code config.toml}
		 * @param providerId       the identifier of the selected provider
		 * @param environment      the runner's environment
		 * @param platform         the platform that the runner runs on
		 * @param commandHome      the folder that {@code ~/} names in a command
		 * @param defaultDirectory the folder that a command runs in if its table names none, or {@code null} to leave it
		 *                         to the program that runs the command
		 */
		@SuppressWarnings("checkstyle:ParameterNumber")
		ReadState(SourceHome source, Path folder, Path configuration, String providerId,
			Map<String, String> environment, Platform platform, Path commandHome, Path defaultDirectory)
		{
			this.source = source;
			this.folder = folder;
			this.configuration = configuration;
			this.providerId = providerId;
			this.settingPrefix = "model_providers." + providerId + ".";
			this.environment = environment;
			this.platform = platform;
			this.commandHome = commandHome;
			this.defaultDirectory = defaultDirectory;
		}

		/**
		 * Returns the route of a custom provider's own credential.
		 *
		 * @param provider the provider's table
		 * @return the route, or empty if the provider has no credential of its own
		 * @throws SessionRefusedException if the provider signs in through {@code gateway_oauth} without
		 *                                 {@code credential_export}, names a variable that the environment does not
		 *                                 set, or sends header secrets without a base URL or with the OpenAI login
		 * @throws IOException             if the metadata of a program that the command names cannot be read
		 */
		Optional<Route> providerLogin(ObjectNode provider) throws IOException
		{
			JsonNode gatewaySignIn = provider.path("gateway_oauth");
			JsonNode export = gatewaySignIn.path("credential_export");
			if (!gatewaySignIn.isMissingNode() && !export.isObject())
			{
				throw new SessionRefusedException("CAT does not start the session: " + configuration + " sets " +
					settingPrefix + "gateway_oauth without credential_export for the selected provider " + providerId +
					", so the provider's sign-in is stored where CAT cannot serve it to the session. Give it a " +
					"credential_export command or a token command, or name another source home with " +
					AuthenticationOptions.HOME_OPTION + ".");
			}
			Optional<CodexLoginPlan.Command> command = providerCommand(provider);
			Optional<String> key = providerKey(provider);
			Map<String, String> headers = headers(provider);
			if (!headers.isEmpty())
			{
				JsonNode baseUrl = provider.path("base_url");
				if (!baseUrl.isString())
				{
					throw new SessionRefusedException("CAT does not start the session: " + configuration + " sets " +
						"header secrets for the selected provider " + providerId + " and no " + settingPrefix +
						"base_url, so CAT's forwarder cannot tell where to pass the session's requests on. Name the " +
						"provider's base_url.");
				}
				if (key.isEmpty() && command.isEmpty() && provider.path("requires_openai_auth").asBoolean(false))
				{
					throw new SessionRefusedException("CAT does not start the session: " + configuration + " sets " +
						"header secrets and requires_openai_auth for the selected provider " + providerId + ", and CAT's " +
						"forwarder does not add the OpenAI login to the headers. Give the provider env_key, an " +
						"experimental_bearer_token or a token command, or name another source home with " +
						AuthenticationOptions.HOME_OPTION + ".");
				}
				URI target;
				try
				{
					target = URI.create(baseUrl.asString().strip());
					return Optional.of(new Served(new CodexLoginPlan.Forward(target, headers, key, command)));
				}
				catch (IllegalArgumentException e)
				{
					throw new SessionRefusedException("CAT does not start the session: " + configuration + " sets " +
						settingPrefix + "base_url to a URL that CAT's forwarder cannot reach: " + baseUrl.asString() +
						". Name the provider's HTTP or HTTPS URL there.", e);
				}
			}
			if (command.isPresent())
				return Optional.of(new Served(command.get()));
			return key.map(value -> new Key(value, settingPrefix.substring(0, settingPrefix.length() - 1)));
		}

		/**
		 * Returns the command that prints a custom provider's token: its {@code gateway_oauth} table's
		 * {@code credential_export} command, or else its {@code auth} command.
		 *
		 * @param provider the provider's table
		 * @return the command, or empty if the provider has neither
		 * @throws SessionRefusedException if the command's table names no program or a negative interval
		 * @throws IOException             if the metadata of a program that the command names cannot be read
		 */
		Optional<CodexLoginPlan.Command> providerCommand(ObjectNode provider) throws IOException
		{
			JsonNode gatewaySignIn = provider.path("gateway_oauth");
			JsonNode export = gatewaySignIn.path("credential_export");
			if (export.isObject())
			{
				String setting = settingPrefix + "gateway_oauth.credential_export";
				sourceCommand = command(export, setting, export.path("refresh_interval_ms").
					asLong(gatewaySignIn.path("refresh_interval_ms").asLong(DEFAULT_REFRESH_INTERVAL_MS)));
				loginParts.add(setting);
				return Optional.of(sourceCommand);
			}
			JsonNode auth = provider.path("auth");
			if (!(auth.isObject() && auth.path("command").isString()))
				return Optional.empty();
			String setting = settingPrefix + "auth";
			sourceCommand = command(auth, setting,
				auth.path("refresh_interval_ms").asLong(DEFAULT_REFRESH_INTERVAL_MS));
			loginParts.add(setting);
			return Optional.of(sourceCommand);
		}

		/**
		 * Returns the files that hold a secret and that the session's credential comes from.
		 *
		 * @return the files, each once
		 */
		Set<Path> credentialSources()
		{
			Set<Path> files = new LinkedHashSet<>(loginFiles);
			files.addAll(commandFiles);
			return files;
		}

		/**
		 * Returns the files of {@link #credentialSources()} that the session's commands are denied, after it checks that
		 * each holds its secret safely.
		 *
		 * @return the files
		 * @throws SessionRefusedException if other users may read a file's secret
		 * @throws IOException             if a file or its metadata cannot be read
		 */
		List<Path> findSecretFiles() throws IOException
		{
			List<Path> secretFiles = new ArrayList<>();
			for (Path file : credentialSources())
			{
				Optional<String> problem = Optional.empty();
				if (loginFiles.contains(file))
					problem = SecretFile.problem(file, SecretFile.read(file));
				else if (!runFiles.contains(file))
					problem = SecretFile.problemAllowingOtherOwners(file);
				if (problem.isPresent())
					throw new SessionRefusedException("CAT does not start the session: " + problem.get());
				// Denying the session's commands a public file, such as a CA bundle, keeps no secret and breaks their TLS
				if (!SecretFile.isPublicFileOfAnotherUser(file))
					secretFiles.add(file);
			}
			return List.copyOf(secretFiles);
		}

		/**
		 * Returns the plan of a source command that the login service runs.
		 *
		 * @param table           the command's table, with {@code command}, {@code args}, {@code cwd} and
		 *                        {@code timeout_ms}
		 * @param setting         the table's setting, which a refusal here or in the login service names
		 * @param refreshInterval how long the command's output serves, in milliseconds
		 * @return the plan
		 * @throws SessionRefusedException if the table names no program or a negative interval
		 * @throws IOException             if the metadata of a program that the command names cannot be read
		 */
		private CodexLoginPlan.Command command(JsonNode table, String setting, long refreshInterval) throws IOException
		{
			String program = table.path("command").asString("");
			if (program.isBlank() || refreshInterval < 0)
			{
				throw new SessionRefusedException("CAT does not start the session: " + configuration + " sets " +
					setting + " without a command or with a negative refresh_interval_ms. Correct the setting.");
			}
			List<String> arguments = new ArrayList<>();
			for (JsonNode argument : table.path("args"))
				arguments.add(argument.asString());
			Optional<Path> directory = Optional.ofNullable(defaultDirectory);
			String cwd = table.path("cwd").asString("");
			if (!cwd.isBlank())
			{
				try
				{
					// A share's path is whole by itself, and only as it stands does it show that it leads to a share
					if (platform.isWindows() && CommandPaths.isUncPath(cwd))
						directory = Optional.of(Path.of(cwd));
					else
						directory = Optional.of(source.directory().resolve(cwd));
				}
				catch (InvalidPathException e)
				{
					throw new SessionRefusedException("CAT does not start the session: " + configuration + " sets " +
						setting + ".cwd to a path that this platform cannot name: " + cwd + ". Correct the setting.", e);
				}
			}
			long timeout = table.path("timeout_ms").asLong(DEFAULT_COMMAND_TIMEOUT_MS);
			if (timeout <= 0)
				timeout = DEFAULT_COMMAND_TIMEOUT_MS;
			CodexLoginPlan.Command command = new CodexLoginPlan.Command(setting, program, arguments, directory, timeout,
				refreshInterval, commandHome);
			commandFiles.addAll(SourceCommandCheck.findCommandSources(command, environment, platform));
			runFiles.addAll(SourceCommandCheck.findRunFiles(command, platform));
			return command;
		}

		/**
		 * Returns a provider's key: its inline {@code experimental_bearer_token}, or else the value of the variable
		 * that its {@code env_key} names. The source's {@code config.toml} holds a secret when the token is inline.
		 *
		 * @param provider the provider's table
		 * @return the key, or empty if the provider sets neither setting
		 * @throws SessionRefusedException if {@code env_key} names a variable that the environment does not set or sets
		 *                                 to blank text
		 */
		private Optional<String> providerKey(JsonNode provider) throws SessionRefusedException
		{
			String name = provider.path("env_key").asString("");
			String fromEnvironment = null;
			if (!name.isBlank())
			{
				fromEnvironment = environment.get(name);
				if (fromEnvironment == null || fromEnvironment.isBlank())
				{
					throw new SessionRefusedException("CAT does not start the session: " + configuration + " sets " +
						settingPrefix + "env_key to " + name + " for the selected provider " + providerId + ", and the " +
						"runner's environment does not set " + name + ". Set it where the runner starts, or name " +
						"another source home with " + AuthenticationOptions.HOME_OPTION + ".");
				}
			}
			String inline = provider.path("experimental_bearer_token").asString("");
			if (!inline.isBlank())
			{
				loginFiles.add(configuration);
				return Optional.of(inline);
			}
			return Optional.ofNullable(fromEnvironment);
		}

		/**
		 * Returns the secret headers that a provider sends: its inline {@code http_headers}, and the values of the
		 * variables that its {@code env_http_headers} names. The source's {@code config.toml} holds a secret when the
		 * headers are inline.
		 *
		 * @param provider the provider's table
		 * @return the headers and their values
		 * @throws SessionRefusedException if {@code env_http_headers} names a variable that the environment does not set
		 */
		private Map<String, String> headers(JsonNode provider) throws SessionRefusedException
		{
			Map<String, String> headers = new LinkedHashMap<>();
			JsonNode inline = provider.path("http_headers");
			if (inline.isObject() && !inline.isEmpty())
			{
				loginFiles.add(configuration);
				for (Map.Entry<String, JsonNode> header : inline.properties())
					headers.put(header.getKey(), header.getValue().asString(""));
			}
			JsonNode variables = provider.path("env_http_headers");
			if (variables.isObject())
			{
				for (Map.Entry<String, JsonNode> header : variables.properties())
				{
					String variable = header.getValue().asString("");
					String value = environment.get(variable);
					if (value == null || value.isBlank())
					{
						throw new SessionRefusedException("CAT does not start the session: " + configuration + " sets " +
							settingPrefix + "env_http_headers." + header.getKey() + " to " + variable + " for the " +
							"selected provider " + providerId + ", and the runner's environment does not set " +
							variable + ". Set it where the runner starts, or name another source home with " +
							AuthenticationOptions.HOME_OPTION + ".");
					}
					headers.put(header.getKey(), value);
				}
			}
			return headers;
		}

		/**
		 * Returns the route of the source's OpenAI login.
		 *
		 * @param values the source's configuration
		 * @return the route
		 * @throws SessionRefusedException if {@code cli_auth_credentials_store} names no store, {@code auth.json} cannot
		 *                                 be parsed or holds no login, or the source holds no login
		 * @throws IOException             if {@code auth.json} cannot be read
		 */
		Route openaiLogin(JsonNode values) throws IOException
		{
			String storeSetting = values.path("cli_auth_credentials_store").asString("");
			Path loginFile = folder.resolve(LOGIN);
			if (storeSetting.equals("keyring") || storeSetting.equals("auto"))
			{
				CodexLoginPlan.Store store = CodexLoginPlan.Store.of(storeSetting);
				loginParts.add(KEYRING_PART);
				keyringFile = keyringFile(folder);
				if (Files.isRegularFile(keyringFile))
					loginFiles.add(keyringFile);
				if (store == CodexLoginPlan.Store.AUTO && Files.exists(loginFile))
				{
					loginFiles.add(loginFile);
					loginParts.add(relative(loginFile));
				}
				return new Served(new CodexLoginPlan.Stored(source.directory(), folder, store));
			}
			if (!storeSetting.isEmpty() && !storeSetting.equals("file") && !storeSetting.equals("ephemeral"))
			{
				throw new SessionRefusedException("CAT does not start the session: " + configuration + " sets " +
					"cli_auth_credentials_store to " + storeSetting + ", which names no store that CAT reads. Set it " +
					"to file, keyring or auto.");
			}
			if (storeSetting.isEmpty() || storeSetting.equals("file"))
			{
				Optional<Route> stored = fileLogin(loginFile);
				if (stored.isPresent())
					return stored.get();
			}
			for (String variable : KEY_VARIABLES)
			{
				String value = environment.get(variable);
				if (value != null && !value.isBlank())
				{
					loginParts.add("environment:" + variable);
					return new Key(value, "environment:" + variable);
				}
			}
			String store = "file";
			if (!storeSetting.isEmpty())
				store = storeSetting;
			throw new SessionRefusedException("CAT does not start the session: the source home " +
				source.directory() + " holds no Codex login that CAT can serve. The runner read " + configuration +
				", whose selected provider " + providerId + " has no token command, env_key or " +
				"experimental_bearer_token and whose cli_auth_credentials_store is " + store + ", so the keyring item " +
				"\"" + CodexKeyring.SERVICE + "\" was not read; found no " + loginFile + "; and found neither " +
				String.join(" nor ", KEY_VARIABLES) + " in its environment. Sign in to Codex on that source home, " +
				"log in with an API key as codex login --with-api-key does, or name another source home with " +
				AuthenticationOptions.HOME_OPTION + ".");
		}

		/**
		 * Returns the route of the login in the source's {@code auth.json}: a ChatGPT sign-in, which the login service
		 * serves, or an API key, which the runner reads.
		 *
		 * @param loginFile the source's {@code auth.json}
		 * @return the route, or empty if the file does not exist
		 * @throws SessionRefusedException if the file cannot be parsed or holds no login
		 * @throws IOException             if the file cannot be read
		 */
		private Optional<Route> fileLogin(Path loginFile) throws IOException
		{
			if (!Files.exists(loginFile))
				return Optional.empty();
			loginFiles.add(loginFile);
			loginParts.add(relative(loginFile));
			Map<String, JsonToken> types;
			try
			{
				types = CredentialFile.topLevelTypes(loginFile, JsonMapper.builder().build());
			}
			catch (JacksonException _)
			{
				throw new SessionRefusedException("CAT does not start the session: the source's Codex login " +
					loginFile + " cannot be parsed, so CAT cannot tell which login it holds. Sign in to Codex again.");
			}
			if (types.get("tokens") == JsonToken.START_OBJECT)
			{
				return Optional.of(new Served(new CodexLoginPlan.Stored(source.directory(), folder,
					CodexLoginPlan.Store.FILE)));
			}
			if (types.get("OPENAI_API_KEY") != JsonToken.VALUE_STRING)
			{
				throw new SessionRefusedException("CAT does not start the session: the source's Codex login " +
					loginFile + " holds neither a ChatGPT sign-in nor an API key. Sign in to Codex again, or name " +
					"another source home with " + AuthenticationOptions.HOME_OPTION + ".");
			}
			try
			{
				return Optional.of(new Key(CodexLoginSource.readFile(loginFile).secret(), relative(loginFile)));
			}
			catch (LoginRefusal e)
			{
				throw new SessionRefusedException("CAT does not start the session: " + e.getMessage(), e);
			}
		}

		/**
		 * Returns the evidence's name of a source file: its path relative to the source home, or its absolute path.
		 *
		 * @param file the file
		 * @return the name
		 */
		private String relative(Path file)
		{
			Path absolute = file.toAbsolutePath().normalize();
			if (absolute.startsWith(source.directory()))
				return source.directory().relativize(absolute).toString().replace('\\', '/');
			return absolute.toString();
		}
	}

	/**
	 * Returns the source home.
	 *
	 * @return the source home
	 */
	public SourceHome source()
	{
		return source;
	}

	/**
	 * Returns the hosts that the session's Codex may send its model requests to: the host of the selected provider's
	 * base URL; otherwise, for a key, the host of {@code openai_base_url} or the OpenAI API's; for a ChatGPT sign-in,
	 * the ChatGPT host; and for a keyring login, whose kind only the login service reads, both.
	 *
	 * @return the hosts, in lower case
	 * @throws SessionRefusedException if a base URL names no host
	 */
	public Set<String> modelHosts() throws SessionRefusedException
	{
		if (provider != null && provider.path("base_url").isString())
		{
			return Set.of(urlHost(configuration, "model_providers." + providerId + ".base_url",
				provider.path("base_url").asString()));
		}
		Set<String> hosts = new LinkedHashSet<>();
		boolean signIn = route instanceof Served(CodexLoginPlan.Stored stored) &&
			stored.store() == CodexLoginPlan.Store.FILE;
		boolean unknown = route instanceof HarnessHome || route instanceof Served(CodexLoginPlan.Stored stored) &&
			stored.store() != CodexLoginPlan.Store.FILE;
		if (!signIn)
			hosts.add(keyHost());
		if (signIn || unknown)
			hosts.add(URI.create(CHATGPT_BASE_URL).getHost());
		return Set.copyOf(hosts);
	}

	/**
	 * Returns the host that the built-in provider reaches with a key.
	 *
	 * @return the host
	 * @throws SessionRefusedException if {@code openai_base_url} names no host
	 */
	private String keyHost() throws SessionRefusedException
	{
		if (provider == null && openaiBaseUrl.isPresent())
			return urlHost(configuration, "openai_base_url", openaiBaseUrl.get());
		return URI.create(API_BASE_URL).getHost();
	}

	/**
	 * Returns the source files that hold a secret.
	 *
	 * @return the files
	 */
	public List<Path> secretFiles()
	{
		return secretFiles;
	}

	/**
	 * Returns the source files that the runner or the login service reads for the session's credential: the source's
	 * {@code config.toml} when it exists, the files that hold a secret, and each file that another user owns and every
	 * user may read that the selected provider's command names.
	 *
	 * @return the files
	 */
	public List<Path> sourceFiles()
	{
		return sourceFiles;
	}

	/**
	 * Returns the files that the runner or the login service reads from a home that the launch names, whether or not they
	 * exist: the home's {@code config.toml} and {@code auth.json}, the keyring's age-encrypted file when
	 * {@code cli_auth_credentials_store} selects the keyring, each file that holds a secret, and each file that another
	 * user owns and every user may read that the selected provider's command names. A session that requests this one must
	 * not be able to change them.
	 *
	 * @return the files, or an empty list when the launch names no home, or a harness home
	 */
	public List<Path> sourceHomeFiles()
	{
		return sourceHomeFiles;
	}

	/**
	 * Adds the source files that hold a secret to the reads that a launch's options deny, and every file of the source
	 * home or the harness home, and of the runner's own home and harness folders, that can hold a login, whatever it
	 * holds, and exists, as {@link SessionCommandLimits#withRunnerLoginFiles} adds them, so that neither the session nor
	 * any session that it requests may read them. The session's own Codex process reads its login outside these denials.
	 *
	 * @param options the launch's options
	 * @return the options with the files denied
	 * @throws NullPointerException if {@code options} is null
	 */
	public HarnessRunnerOptions withDeniedReads(HarnessRunnerOptions options)
	{
		requireThat(options, "options").isNotNull();
		List<Path> denied = new ArrayList<>(secretFiles);
		for (Path file : loginFiles)
		{
			if (Files.exists(file, NOFOLLOW_LINKS))
				denied.add(file);
		}
		return options.withDeniedReads(denied);
	}

	/**
	 * Refuses a launch whose requesting session's own sandbox denies reading a file of {@link #sourceFiles()}, which the
	 * source home or the harness home supplies: a session may use only a credential that it may read, and a launch never
	 * extends its requester's reach. A denial that only the launch itself sets, such as the one of the project folder
	 * that the optimizer adds to every session, does not refuse the launch, because the requester may read the file and
	 * the session that is measured never reads it. A keyring item is no file; the login service checks the top-level
	 * session's reach of the keyring instead.
	 *
	 * @param bound the policy that bounds the session, which records the denials that the requesting session sets
	 * @throws NullPointerException    if {@code bound} is null
	 * @throws SessionRefusedException if the requesting session's sandbox denies reading a source file; the reason
	 *                                 names the file and the denial
	 * @throws IOException             if a symbolic link in a path cannot be read
	 */
	public void requireReadable(ChildPolicy bound) throws IOException
	{
		requireThat(bound, "bound").isNotNull();
		String homeKind = "source home";
		String homeOption = AuthenticationOptions.HOME_OPTION;
		if (isHarnessHome())
		{
			homeKind = "harness home";
			homeOption = RunnerArguments.HARNESS_HOME_OPTION;
		}
		for (Path file : sourceFiles)
		{
			Optional<Path> denial = bound.parentReadDenial(file.toAbsolutePath());
			if (denial.isPresent())
			{
				throw new SessionRefusedException("CAT does not start the session: the sandbox of the session that " +
					"requests it denies reading " + denial.get() + ", which holds " + file + ", a file that CAT " +
					"reads from the " + homeKind + " " + source.directory() + " for the session's credential. A launch " +
					"never uses a credential that its requester may not read. Let the requesting session's sandbox " +
					"read " + file + ", or name another " + homeKind + " with " + homeOption + ".");
			}
		}
	}

	/**
	 * Returns the record of the session's authentication before its login opens: the source home and the names of the
	 * source settings that chose the login and of the logins that CAT reads.
	 *
	 * @return the evidence
	 */
	public AuthenticationEvidence evidence()
	{
		List<String> parts = new ArrayList<>(settingNames);
		parts.addAll(loginParts);
		return new AuthenticationEvidence(source.directory(), parts);
	}

	/**
	 * Opens the session's login. A key needs no service. Every other login is opened by the request server's login
	 * service that the runner's environment names, which checks it, reads it and returns the session's credential; a
	 * login that the keyring holds is served only while the top-level session can reach the keyring.
	 *
	 * @param environment the runner's environment, which names the login service
	 * @return the session's login, which the caller closes when the session's app-server ends
	 * @throws NullPointerException    if {@code environment} is null
	 * @throws SessionRefusedException if the login needs the login service and the environment names none, or the
	 *                                 service is gone or refuses the login; if {@code forced_login_method} names
	 *                                 another kind of login; or if the launch declares no class for a key that the
	 *                                 source sends to its {@code openai_base_url}. The reason holds no secret.
	 * @throws IOException             if a file that the source's token command names cannot be read
	 */
	public CodexSessionLogin open(Map<String, String> environment) throws IOException
	{
		requireThat(environment, "environment").isNotNull();
		// Before the login opens, so that a failure to read a file leaves no login open
		List<Path> absoluteKeys = List.of();
		if (sourceCommand != null)
			absoluteKeys = SourceCommandCheck.findAbsoluteKeys(sourceCommand, environment, platform);
		return openRoute(environment).withSourceFiles(absoluteKeys, loginFiles);
	}

	/**
	 * Opens the login of the route that the session's configuration selects.
	 *
	 * @param environment the runner's environment, which names the login service
	 * @return the session's login
	 * @throws SessionRefusedException as {@link #open(Map)} throws it
	 */
	private CodexSessionLogin openRoute(Map<String, String> environment) throws SessionRefusedException
	{
		String sessionProvider = providerId;
		if (provider == null)
			sessionProvider = SESSION_PROVIDER;
		return switch (route)
		{
			case Key key ->
			{
				requireLoginMethod(false);
				yield CodexSessionLogin.ofKey(sessionProvider, sessionProvider(false, Optional.empty(),
					Optional.empty()), webSearch, key.key(), modelHost(false), evidence(), secretFiles);
			}
			case Served served -> openServed(served.plan(), environment, sessionProvider);
			case HarnessHome harness ->
			{
				SourceCommandCheck check = null;
				if (sourceCommand != null)
					check = commandCheck(environment);
				if (check != null && harness.launcher() != null)
					check = check.startedThrough(harness.launcher());
				yield CodexSessionLogin.ofHarnessHome(modelHosts(), evidence(), secretFiles, check,
					harness.commandSettings());
			}
		};
	}

	/**
	 * Returns the authentication whose login a launch opens, after it checks the source's token command: the selected
	 * provider's own {@code auth} command or its {@code gateway_oauth} provider's {@code credential_export} command. The
	 * login service runs a source home's command outside every sandbox, and the session's Codex a harness home's.
	 * <p>
	 * For every launch, the command must name its program, and each script file that CAT finds in its words, by an
	 * absolute path or by a name without a folder, and every folder of the launch's {@code PATH} must be absolute.
	 * <p>
	 * When a requesting session has a sandbox, the program must also be one that {@link ApprovedKeyHelperPrograms}
	 * passes, such as {@code cat} or a script file that the command names by its path, and the sessions' commands must be
	 * unable to change, replace or create the program, a folder of {@code PATH}, or a file that the arguments name by an
	 * absolute path or a path under {@code ~/}. {@code PATH} must lead a bare name of the program to a file, and no word
	 * that names a program or script file may hold an expansion, such as {@code $PWD} or a {@code ~} prefix other than
	 * {@code ~/}.
	 * When a requesting session has a sandbox, the login service starts the program's file that {@code PATH} leads to,
	 * by its absolute path; otherwise it starts the program as the command names it.
	 * <p>
	 * A harness home's command runs in the session's Codex, whose {@code PATH} can start with a folder of stand-ins for
	 * programs. When the session or a requesting session has a sandbox, the session's Codex therefore starts the file
	 * that the runner's {@code PATH} leads to from the program's name, and the command looks up every other program on
	 * the runner's {@code PATH}. Except on Windows, {@code env} of the runner's {@code PATH} starts the command: the
	 * sessions' commands must be unable to change {@code env} too, and the program's path must hold no {@code =}. On
	 * Windows, {@link CodexSearchPathCommand} starts it.
	 * <p>
	 * A sandbox hides a file by its path, which renaming a folder above the file changes. When the session or a
	 * requesting session has a sandbox, the command therefore names by a relative path no file in a subfolder of
	 * {@code projectFolders}.
	 * <p>
	 * Who may read the files that the command names does not count.
	 * <p>
	 * When the session or a requesting session has a sandbox, a source home on a share or a device is refused, whether or
	 * not it sets a command, because the sandbox's rules do not cover its files: one whose path starts with two
	 * separators, or that a symbolic link leads to such a path. A source home that sets no command otherwise passes.
	 * <p>
	 * For a harness home, the command is the one in the folder's configuration. The returned authentication also records
	 * the files that hold the command's secrets in {@link #secretFiles()}, and its login's
	 * {@link CodexSessionLogin#settings} name the checked program and the folder that it runs in, which is the harness
	 * home if the command's table names none. Call this for a harness home only for a launch whose session or a
	 * requesting session has a sandbox, because a launch without one uses the folder as it is.
	 *
	 * @param json             the parser of the file in which the user adds programs that a token command may run
	 * @param readings         what the commands of each session above the launched one may write
	 * @param sandboxedSession {@code true} if the launched session has a sandbox
	 * @param projectFolders   the absolute paths of the folders whose files the session's project holds, and of the
	 *                         folders that they are copies of
	 * @param environment      the runner's environment, whose {@code PATH} leads to a program that the command names
	 *                         without a folder
	 * @return this authentication if the home sets no command, or if a source home's command has no requesting session
	 *   with a sandbox; otherwise one that starts the checked program
	 * @throws NullPointerException    if any of the arguments are null
	 * @throws SessionRefusedException if the source home, the command or {@code PATH} breaks one of the rules above, or
	 *                                 the platform cannot name the program. The reason names the source home, or the
	 *                                 setting and its file, and how to recover.
	 * @throws IOException             if a path cannot be read
	 */
	public CodexAuthentication withTrustedCommand(JsonMapper json, List<ParentPolicy> readings,
		boolean sandboxedSession, List<Path> projectFolders, Map<String, String> environment) throws IOException
	{
		requireThat(json, "json").isNotNull();
		requireThat(readings, "readings").isNotNull();
		requireThat(projectFolders, "projectFolders").isNotNull();
		requireThat(environment, "environment").isNotNull();
		if (route instanceof HarnessHome)
			return withTrustedHarnessCommand(json, readings, sandboxedSession, projectFolders, environment);

		boolean sandboxedRequester = readings.stream().anyMatch(ParentPolicy::sandboxed);
		boolean confined = sandboxedSession || sandboxedRequester;
		if (confined)
			requireNoShareSourceHome();
		if (sourceCommand == null)
			return this;

		SourceCommandCheck check = commandCheck(environment);
		if (sandboxedRequester)
			check.requireApprovedProgram(json, readings);
		if (confined)
			check.requireNoSubfolderFile(projectFolders);
		return check.requireUnchangeable(readings).map(this::withCommandProgram).orElse(this);
	}

	/**
	 * Refuses a source home on a share or a device, as a launch with a sandbox requires.
	 *
	 * @throws SessionRefusedException if the source home is on a share or a device
	 * @throws IOException             if a symbolic link in its path cannot be read
	 */
	private void requireNoShareSourceHome() throws IOException
	{
		try
		{
			CommandPaths.requireNoShare(source.directory(),
				"CAT does not start the session with the source home " + source.directory());
		}
		catch (PolicyRefusal e)
		{
			throw new SessionRefusedException(e.reason() + ". Name a source home on a drive instead, then start a new " +
				"session and launch again.", e);
		}
	}

	/**
	 * Returns the authentication of a harness home whose token or {@code credential_export} command passed the checks of
	 * a source home's command: the session's Codex starts the checked program in the checked folder, and the files that
	 * hold the command's secrets are recorded, so that the session is denied reading them.
	 *
	 * @param json             the parser of the file of added programs
	 * @param readings         what the commands of each session above the launched one may write
	 * @param sandboxedSession {@code true} if the launched session has a sandbox
	 * @param projectFolders   as {@link #withTrustedCommand} takes them
	 * @param environment      the runner's environment
	 * @return the authentication; this one if the folder sets no command
	 * @throws SessionRefusedException if the command or {@code PATH} breaks a rule of {@link #withTrustedCommand}, or a
	 *                                 file that holds the command's secret is not safe from other users
	 * @throws IOException             if a path cannot be read
	 */
	private CodexAuthentication withTrustedHarnessCommand(JsonMapper json, List<ParentPolicy> readings,
		boolean sandboxedSession, List<Path> projectFolders, Map<String, String> environment) throws IOException
	{
		if (provider == null)
			return this;
		// Codex runs the command with the runner's home folder as ~, and CAT names the harness home as its working
		// folder where the configuration names none, so that both read the same files by a relative path
		ReadState state = new ReadState(source, folder, configuration, providerId, environment, platform,
			platform.homeDirectory(environment), folder);
		Optional<CodexLoginPlan.Command> found = state.providerCommand(provider);
		if (found.isEmpty())
			return this;
		CodexLoginPlan.Command command = found.get();
		SourceCommandCheck check = new SourceCommandCheck(commandName(command), command, environment, platform);
		boolean sandboxedRequester = readings.stream().anyMatch(ParentPolicy::sandboxed);
		boolean confined = sandboxedSession || sandboxedRequester;
		Path env = null;
		if (confined && !platform.isWindows())
		{
			env = check.findExecutable("env");
			check = check.startedThrough(env);
		}
		if (sandboxedRequester)
			check.requireApprovedProgram(json, readings);
		if (confined)
			check.requireNoSubfolderFile(projectFolders);
		check.requireUnchangeable(readings);
		CodexLoginPlan.Command checked = command;
		if (confined)
			checked = withProgram(command, check.findExecutable(command.program()).toString());

		TomlMapper mapper = TomlMapper.builder().build();
		ObjectNode settings = mapper.createObjectNode();
		ObjectNode table = settings.putObject("model_providers").putObject(providerId);
		if (provider.path("gateway_oauth").path("credential_export").isObject())
			table = table.putObject("gateway_oauth").putObject("credential_export");
		else
			table = table.putObject("auth");
		if (confined)
		{
			List<String> words = new ArrayList<>(List.of(checked.program()));
			words.addAll(checked.arguments());
			CodexKeyFileCommand.Invocation invocation = CodexSearchPathCommand.invocation(commandName(command), env,
				platform.environment(environment).getOrDefault("PATH", ""), words, platform,
				Path.of(System.getProperty("java.home")), System.getProperty("jdk.module.path"));
			table.put("command", invocation.program());
			ArrayNode arguments = table.putArray("args");
			for (String argument : invocation.arguments())
				arguments.add(argument);
		}
		else
			table.put("command", checked.program());
		table.put("cwd", checked.directory().orElseThrow().toString());

		Set<Path> files = new LinkedHashSet<>(sourceFiles);
		files.add(configuration);
		files.addAll(state.credentialSources());
		return new CodexAuthentication(source, platform, folder, configuration, providerId, provider, openaiLogin,
			openaiBaseUrl, forcedLoginMethod, new HarnessHome(mapper.writeValueAsString(settings), env), checked,
			settingNames, loginParts, state.findSecretFiles(), List.copyOf(files), sourceHomeFiles, webSearch, loginFiles);
	}

	/**
	 * Returns the words with which a refusal names a command of the folder's configuration.
	 *
	 * @param command the command
	 * @return the words
	 */
	private String commandName(CodexLoginPlan.Command command)
	{
		return "the token command of " + command.setting() + " in " + configuration;
	}

	/**
	 * Returns a command with another program.
	 *
	 * @param command the command
	 * @param program the program that the returned command runs
	 * @return the command
	 */
	private static CodexLoginPlan.Command withProgram(CodexLoginPlan.Command command, String program)
	{
		return new CodexLoginPlan.Command(command.setting(), program, command.arguments(), command.directory(),
			command.timeoutMillis(), command.refreshInterval(), command.home());
	}

	/**
	 * Returns the check of the source's token command, which the source sets.
	 *
	 * @param environment the runner's environment
	 * @return the check
	 */
	private SourceCommandCheck commandCheck(Map<String, String> environment)
	{
		return new SourceCommandCheck(commandName(sourceCommand), sourceCommand, environment, platform);
	}

	/**
	 * Returns this authentication with another file as the program of the source's token command, which the login
	 * service must run.
	 *
	 * @param file the file that the login service starts
	 * @return the authentication
	 */
	private CodexAuthentication withCommandProgram(Path file)
	{
		CodexLoginPlan.Command command = withProgram(sourceCommand, file.toString());
		// A source that runs a token command is served, directly or through CAT's forwarder
		CodexLoginPlan plan = switch (((Served) route).plan())
		{
			case CodexLoginPlan.Command _ -> command;
			case CodexLoginPlan.Forward forward -> new CodexLoginPlan.Forward(forward.baseUrl(), forward.headers(),
				forward.bearer(), Optional.of(command));
			case CodexLoginPlan.Stored _ -> throw new AssertionError("A stored login runs no token command");
		};
		return new CodexAuthentication(source, platform, folder, configuration, providerId, provider, openaiLogin,
			openaiBaseUrl, forcedLoginMethod, new Served(plan), command, settingNames,
			loginParts, secretFiles, sourceFiles, sourceHomeFiles, webSearch, loginFiles);
	}

	/**
	 * Opens a login that the login service serves.
	 *
	 * @param plan            the login's plan
	 * @param environment     the runner's environment
	 * @param sessionProvider the identifier of the session's provider
	 * @return the session's login
	 * @throws SessionRefusedException if the environment names no service, with the reason that the server gave if it
	 *                                 holds one, or the service is gone or refuses, or the opened login does not suit
	 *                                 the source's settings
	 */
	private CodexSessionLogin openServed(CodexLoginPlan plan, Map<String, String> environment,
		String sessionProvider) throws SessionRefusedException
	{
		String socketText = environment.getOrDefault(CodexLoginService.SOCKET_VARIABLE, "");
		String serviceKey = environment.getOrDefault(CodexLoginService.KEY_VARIABLE, "");
		if (socketText.isBlank() || serviceKey.isBlank())
		{
			String needed = "CAT does not start the session: the source home " + source.directory() +
				" keeps a Codex login that only the request server's login service reads and serves (" +
				String.join(", ", loginParts) + "), and ";
			String unavailable = environment.getOrDefault(CodexLoginService.UNAVAILABLE_VARIABLE, "");
			if (!unavailable.isBlank())
			{
				throw new SessionRefusedException(needed + "the request server gives this launch none. " + unavailable +
					" Or name a source home that holds an API key with " + AuthenticationOptions.HOME_OPTION + ".");
			}
			throw new SessionRefusedException(needed + "the runner was started without one: " +
				CodexLoginService.SOCKET_VARIABLE + " is not set. Start the session through the request server of a " +
				"CAT session, or name a source home that holds an API key with " + AuthenticationOptions.HOME_OPTION +
				".");
		}
		Path socket = Path.of(socketText);
		CodexLoginClient.Opened opened;
		try
		{
			opened = CodexLoginClient.open(socket, serviceKey, plan);
		}
		catch (LoginRefusal e)
		{
			String reason = e.getMessage();
			if (!reason.startsWith("CAT does not start the session: "))
				reason = "CAT does not start the session: " + reason;
			throw new SessionRefusedException(reason, e);
		}
		catch (IOException e)
		{
			throw new SessionRefusedException("CAT does not start the session: the request server's login service at " +
				socket + " cannot be reached (" + e.getClass().getSimpleName() + "), so the session's login cannot " +
				"be served. The request server that started the runner has ended; start the session again.", e);
		}
		try
		{
			boolean storedLogin = plan instanceof CodexLoginPlan.Stored;
			if (storedLogin)
				requireLoginMethod(opened.signIn());
			boolean signIn = storedLogin && opened.signIn();
			List<String> parts = new ArrayList<>(settingNames);
			if (plan instanceof CodexLoginPlan.Stored stored && stored.store() == CodexLoginPlan.Store.AUTO)
			{
				if (opened.inKeyring())
					parts.add(KEYRING_PART);
				else
					parts.addAll(loginParts.stream().filter(part -> !part.equals(KEYRING_PART)).toList());
			}
			else
				parts.addAll(loginParts);
			AuthenticationEvidence evidence = new AuthenticationEvidence(source.directory(), parts);
			Optional<String> accountId = Optional.empty();
			if (signIn)
				accountId = opened.accountId();
			Optional<SourceCommandCheck> commandCheck = Optional.empty();
			if (sourceCommand != null)
				commandCheck = Optional.of(commandCheck(environment));
			return CodexSessionLogin.ofService(sessionProvider, sessionProvider(signIn, accountId,
				opened.forwarder()), webSearch, socket, opened.credential(), commandTimeout(plan), modelHost(signIn),
				evidence, secretFiles, commandCheck.orElse(null));
		}
		catch (SessionRefusedException e)
		{
			try
			{
				CodexLoginClient.close(socket, opened.credential());
			}
			catch (IOException closing)
			{
				e.addSuppressed(closing);
			}
			throw e;
		}
	}

	/**
	 * Refuses an OpenAI login of the kind that the source's {@code forced_login_method} excludes.
	 *
	 * @param signIn {@code true} for a ChatGPT sign-in, {@code false} for a key
	 * @throws SessionRefusedException if {@code forced_login_method} names the other kind
	 */
	private void requireLoginMethod(boolean signIn) throws SessionRefusedException
	{
		if (!openaiLogin)
			return;
		String required;
		if (signIn)
			required = "chatgpt";
		else
			required = "api";
		if (forcedLoginMethod.isEmpty() || forcedLoginMethod.equals(required))
			return;
		String kind;
		if (signIn)
			kind = "a ChatGPT sign-in";
		else
			kind = "an API key";
		throw new SessionRefusedException("CAT does not start the session: " + configuration + " sets " +
			"forced_login_method to " + forcedLoginMethod + ", and the source home's login is " + kind + ", which the " +
			"user's own Codex would refuse. Sign in to Codex on that source home with the forced method, or name " +
			"another source home with " + AuthenticationOptions.HOME_OPTION + ".");
	}

	/**
	 * Returns the table of the session's provider, without its token command: the source's own table without its
	 * secrets and commands, or the custom provider that stands for the built-in one.
	 *
	 * @param signIn    {@code true} if the session reaches the built-in provider with a ChatGPT sign-in
	 * @param accountId the sign-in's account ID, or empty
	 * @param forwarder the base URL of the forwarder that the session reaches, or empty
	 * @return the table
	 */
	private ObjectNode sessionProvider(boolean signIn, Optional<String> accountId, Optional<URI> forwarder)
	{
		ObjectNode table;
		if (provider == null)
		{
			table = TomlMapper.builder().build().createObjectNode();
			table.put("name", "OpenAI");
			if (signIn)
				table.put("base_url", CHATGPT_BASE_URL);
			else
				table.put("base_url", openaiBaseUrl.orElse(API_BASE_URL));
			table.put("wire_api", "responses");
		}
		else
		{
			table = provider.deepCopy();
			for (String setting : List.of("env_key", "experimental_bearer_token", "requires_openai_auth",
				"gateway_oauth", "auth", "env_key_instructions"))
			{
				table.remove(setting);
			}
			if (forwarder.isPresent())
			{
				table.remove("http_headers");
				table.remove("env_http_headers");
				table.put("base_url", forwarder.get().toString());
			}
		}
		if (accountId.isPresent())
			table.withObjectProperty("http_headers").put(ACCOUNT_HEADER, accountId.get());
		return table;
	}

	/**
	 * Returns the host that the session's Codex sends its model requests to.
	 *
	 * @param signIn {@code true} if the session reaches the built-in provider with a ChatGPT sign-in
	 * @return the host
	 * @throws SessionRefusedException if a base URL names no host
	 */
	private String modelHost(boolean signIn) throws SessionRefusedException
	{
		if (provider != null && provider.path("base_url").isString())
		{
			return urlHost(configuration, "model_providers." + providerId + ".base_url",
				provider.path("base_url").asString());
		}
		if (signIn)
			return URI.create(CHATGPT_BASE_URL).getHost();
		return keyHost();
	}

	/**
	 * Returns how long the session's token command may wait for the login service, which may run a source command
	 * first.
	 *
	 * @param plan the login's plan
	 * @return the timeout, in milliseconds
	 */
	private static long commandTimeout(CodexLoginPlan plan)
	{
		return switch (plan)
		{
			case CodexLoginPlan.Command command -> CodexSessionLogin.TOKEN_COMMAND_TIMEOUT_MS + command.timeoutMillis();
			case CodexLoginPlan.Forward forward -> CodexSessionLogin.TOKEN_COMMAND_TIMEOUT_MS +
				forward.bearerCommand().map(CodexLoginPlan.Command::timeoutMillis).orElse(0L);
			case CodexLoginPlan.Stored _ -> CodexSessionLogin.TOKEN_COMMAND_TIMEOUT_MS;
		};
	}

	/**
	 * Returns the key file of a session's Codex folder, which holds the session's key or its credential for the login
	 * service while the session's app-server runs.
	 *
	 * @param codexFolder the session's Codex folder
	 * @return the key file
	 * @throws NullPointerException if {@code codexFolder} is null
	 */
	public static Path keyFile(Path codexFolder)
	{
		requireThat(codexFolder, "codexFolder").isNotNull();
		return codexFolder.resolve(KEY_FILE);
	}

	/**
	 * Removes the session's key file, if any.
	 *
	 * @param codexFolder the session's Codex folder
	 * @throws NullPointerException if {@code codexFolder} is null
	 * @throws IOException          if the file cannot be removed
	 */
	public static void removeKeyFile(Path codexFolder) throws IOException
	{
		Files.deleteIfExists(keyFile(codexFolder));
	}

	@Override
	public String toString()
	{
		return "CodexAuthentication{source=" + source.directory() + ", folder=" + folder + ", configuration=" +
			configuration + ", provider=" + providerId + ", route=" + route + ", parts=" + evidence().parts() + "}";
	}
}
