package com.holdmyspot.cat.codex.runner;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.common.runner.AuthenticationEvidence;
import com.holdmyspot.cat.common.runner.SecretFile;
import com.holdmyspot.cat.common.runner.login.CodexLoginClient;
import com.holdmyspot.cat.common.runner.policy.ParentPolicy;
import com.holdmyspot.cat.common.runner.policy.SessionRefusedException;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;
import tools.jackson.dataformat.toml.TomlMapper;

/**
 * The opened login of one nested Codex session: what its Codex folder receives and what states its class. The
 * session's {@code config.toml} stores no login and selects a provider whose token command is CAT's; its key file holds
 * the key that cannot change, or its credential for the request server's login service, which the token command
 * presents. Closing the login ends the credential, so that the service serves the session no more tokens.
 * <p>
 * The description of an instance holds no secret.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 */
public final class CodexSessionLogin implements AutoCloseable
{
	/**
	 * How long Codex waits for CAT's token command when the login service runs no source command, in milliseconds. A
	 * Java program starts slower than Codex's default timeout allows on a loaded machine.
	 */
	static final long TOKEN_COMMAND_TIMEOUT_MS = 30_000;
	/**
	 * How long Codex keeps the token that CAT's token command printed, in milliseconds, which is Codex's default.
	 */
	private static final long REFRESH_INTERVAL_MS = 300_000;

	private final String providerId;
	private final ObjectNode provider;
	private final String webSearch;
	private final String key;
	private final Path socket;
	private final String credential;
	private final long commandTimeout;
	private final String modelHost;
	private final Set<String> modelHosts;
	private final AuthenticationEvidence evidence;
	private final List<Path> secretFiles;
	/**
	 * The key files that the source's token command names only by absolute paths or paths under {@code ~/}.
	 */
	private final List<Path> absoluteKeys;
	/**
	 * The files of the source's or the harness home's Codex folder that hold the login, which the session takes from
	 * that folder, so that its project needs no copy of them.
	 */
	private final List<Path> folderLoginFiles;
	/**
	 * The check of the source's token command that the login service runs, or {@code null} if it runs none.
	 */
	private final SourceCommandCheck commandCheck;
	/**
	 * The settings that a session in a harness home receives, as TOML dotted keys, or empty text.
	 */
	private final String harnessSettings;
	private final AtomicBoolean closed = new AtomicBoolean();

	/**
	 * Creates a login.
	 *
	 * @param providerId      the identifier of the session's provider
	 * @param provider        the table of the session's provider, without its token command
	 * @param webSearch       the session's {@code web_search} value
	 * @param key             the key that the key file holds, or {@code null} for a login that the service serves
	 * @param socket          the login service's socket, or {@code null} for a key
	 * @param credential      the session's credential for the login service, or {@code null} for a key
	 * @param commandTimeout  how long Codex waits for the token command, in milliseconds
	 * @param modelHosts      the hosts of the session's model requests, which are not empty
	 * @param evidence        the record of the session's authentication
	 * @param secretFiles     the files that hold a secret of the login
	 * @param commandCheck    the check of the source's token command, or {@code null} if CAT checked none
	 * @param harnessSettings the settings that a session in a harness home receives, or empty text
	 */
	@SuppressWarnings("checkstyle:ParameterNumber")
	private CodexSessionLogin(String providerId, ObjectNode provider, String webSearch, String key, Path socket,
		String credential, long commandTimeout, Set<String> modelHosts, AuthenticationEvidence evidence,
		List<Path> secretFiles, SourceCommandCheck commandCheck, String harnessSettings)
	{
		this.providerId = providerId;
		this.provider = provider;
		this.webSearch = webSearch;
		this.key = key;
		this.socket = socket;
		this.credential = credential;
		this.commandTimeout = commandTimeout;
		this.modelHosts = Set.copyOf(modelHosts);
		this.modelHost = this.modelHosts.stream().sorted().findFirst().orElseThrow();
		this.evidence = evidence;
		this.secretFiles = List.copyOf(secretFiles);
		this.absoluteKeys = List.of();
		this.folderLoginFiles = List.of();
		this.commandCheck = commandCheck;
		this.harnessSettings = harnessSettings;
	}

	/**
	 * Creates a copy of a login that names the files of which the session's project needs no copy.
	 *
	 * @param login            the login, which is not closed and which the copy replaces
	 * @param absoluteKeys     the key files that the token command names only by absolute paths
	 * @param folderLoginFiles the files of the source home or the harness home that can hold a login
	 */
	private CodexSessionLogin(CodexSessionLogin login, List<Path> absoluteKeys, List<Path> folderLoginFiles)
	{
		this.providerId = login.providerId;
		this.provider = login.provider;
		this.webSearch = login.webSearch;
		this.key = login.key;
		this.socket = login.socket;
		this.credential = login.credential;
		this.commandTimeout = login.commandTimeout;
		this.modelHosts = login.modelHosts;
		this.modelHost = login.modelHost;
		this.evidence = login.evidence;
		this.secretFiles = login.secretFiles;
		this.absoluteKeys = List.copyOf(absoluteKeys);
		this.folderLoginFiles = List.copyOf(folderLoginFiles);
		this.commandCheck = login.commandCheck;
		this.harnessSettings = login.harnessSettings;
	}

	/**
	 * Returns the login of a key that cannot change, which the session's key file holds.
	 *
	 * @param providerId  the identifier of the session's provider
	 * @param provider    the table of the session's provider, without its token command
	 * @param webSearch   the session's {@code web_search} value
	 * @param key         the key
	 * @param modelHost   the host of the session's model requests
	 * @param evidence    the record of the session's authentication
	 * @param secretFiles the files that hold a secret of the login
	 * @return the login
	 */
	@SuppressWarnings("checkstyle:ParameterNumber")
	static CodexSessionLogin ofKey(String providerId, ObjectNode provider, String webSearch, String key,
		String modelHost, AuthenticationEvidence evidence, List<Path> secretFiles)
	{
		return new CodexSessionLogin(providerId, provider, webSearch, key, null, null, TOKEN_COMMAND_TIMEOUT_MS,
			Set.of(modelHost), evidence, secretFiles, null, "");
	}

	/**
	 * Returns a login that the request server's login service serves.
	 *
	 * @param providerId     the identifier of the session's provider
	 * @param provider       the table of the session's provider, without its token command
	 * @param webSearch      the session's {@code web_search} value
	 * @param socket         the service's socket
	 * @param credential     the session's credential for the service
	 * @param commandTimeout how long Codex waits for the token command, in milliseconds
	 * @param modelHost      the host of the session's model requests
	 * @param evidence       the record of the session's authentication
	 * @param secretFiles    the files that hold a secret of the login
	 * @param commandCheck   the check of the source's token command, or {@code null} if the service runs none
	 * @return the login
	 */
	@SuppressWarnings("checkstyle:ParameterNumber")
	static CodexSessionLogin ofService(String providerId, ObjectNode provider, String webSearch, Path socket,
		String credential, long commandTimeout, String modelHost, AuthenticationEvidence evidence,
		List<Path> secretFiles, SourceCommandCheck commandCheck)
	{
		return new CodexSessionLogin(providerId, provider, webSearch, null, socket, credential, commandTimeout,
			Set.of(modelHost), evidence, secretFiles, commandCheck, "");
	}

	/**
	 * Returns the login of a session that runs in a harness home of the caller's choice. The folder holds the login, and
	 * the session's Codex reads it as the user's own Codex does, so the session's settings name no provider, token
	 * command or credential store, apart from the program and folder of a token command that CAT checked, and the runner
	 * writes no key file.
	 *
	 * @param modelHosts   the hosts that the folder's configuration lets the session's Codex send model requests to,
	 *                     which are not empty
	 * @param evidence     the record of the session's authentication
	 * @param secretFiles  the files that hold a secret of the login
	 * @param commandCheck the check of the folder's token command, or {@code null} if CAT checked none
	 * @param settings     the settings that the session receives, as TOML dotted keys, or empty text
	 * @return the login
	 */
	static CodexSessionLogin ofHarnessHome(Set<String> modelHosts, AuthenticationEvidence evidence,
		List<Path> secretFiles, SourceCommandCheck commandCheck, String settings)
	{
		return new CodexSessionLogin(null, null, null, null, null, null, TOKEN_COMMAND_TIMEOUT_MS, modelHosts,
			evidence, secretFiles, commandCheck, settings);
	}

	/**
	 * Refuses a session whose commands may change what the source's token command runs or reads, which runs outside every
	 * sandbox: its program, a folder of the runner's {@code PATH}, or a file that it names by an
	 * absolute path or a path under {@code ~/}. A login with no checked command passes, and so does a session without a
	 * sandbox.
	 *
	 * @param child what the commands of the session that the login is for may write
	 * @throws NullPointerException    if {@code child} is null
	 * @throws SessionRefusedException if the session's commands may change what the command uses
	 * @throws IOException             if a path cannot be read
	 */
	public void requireUnchangeableBy(ParentPolicy child) throws IOException
	{
		requireThat(child, "child").isNotNull();
		if (commandCheck != null)
			commandCheck.requireUnchangeable(List.of(child));
	}

	/**
	 * Indicates whether the login is the one that a harness home of the caller's choice holds.
	 *
	 * @return {@code true} for a harness home
	 */
	public boolean isHarnessHome()
	{
		return providerId == null;
	}

	/**
	 * Returns the host that the session's Codex sends its model requests to, or that CAT's forwarder passes them on to.
	 *
	 * @return the host, in lower case
	 */
	public String modelHost()
	{
		return modelHost;
	}

	/**
	 * Returns the hosts that the session's commands may reach for the session's model requests: the one host of
	 * {@link #modelHost()}, or every host that a harness home's configuration may send them to.
	 *
	 * @return the hosts, in lower case
	 */
	public Set<String> modelHosts()
	{
		return modelHosts;
	}

	/**
	 * Returns the record of the session's authentication: the source home, the names of the source settings that
	 * chose the login and of the logins that CAT read.
	 *
	 * @return the evidence
	 */
	public AuthenticationEvidence evidence()
	{
		return evidence;
	}

	/**
	 * Returns the files that hold a secret of the login, which the session must not read, nor any copy of them that it
	 * receives.
	 *
	 * @return the files
	 */
	List<Path> secretFiles()
	{
		return secretFiles;
	}

	/**
	 * Returns this login with the files of which the session's project needs no copy.
	 *
	 * @param absoluteKeys     the key files that its token command names only by absolute paths or paths under
	 *                         {@code ~/}
	 * @param folderLoginFiles the files of the source home or the harness home that can hold a login
	 * @return the login that replaces this one
	 * @throws NullPointerException if any argument is null
	 */
	CodexSessionLogin withSourceFiles(List<Path> absoluteKeys, List<Path> folderLoginFiles)
	{
		return new CodexSessionLogin(this, absoluteKeys, folderLoginFiles);
	}

	/**
	 * Returns the key files that the source's token command names only by absolute paths or paths under {@code ~/},
	 * which the command reads where the paths lead, so that a session's project needs no copy of them.
	 *
	 * @return the files, empty if CAT checked no command
	 */
	List<Path> absoluteKeys()
	{
		return absoluteKeys;
	}

	/**
	 * Returns the files that can hold a login, whatever they hold, of which the session's project needs no copy: of a
	 * harness home, Codex's login and configuration files; of a source home, the files of both harnesses, as
	 * {@code SessionCommandLimits.sourceHomeLoginFiles} names them. A file need not exist.
	 *
	 * @return the files, empty for a login that no authentication opened
	 */
	List<Path> folderLoginFiles()
	{
		return folderLoginFiles;
	}

	/**
	 * Returns the settings that the session's {@code config.toml} receives, as TOML dotted keys that belong at the
	 * file's root, before any table header: {@code model_provider}, {@code cli_auth_credentials_store = "ephemeral"},
	 * the source's {@code web_search} value and the session's provider, whose {@code supports_websockets} is
	 * {@code false} and whose {@code auth} token command is CAT's, which prints the key file for a key and otherwise
	 * asks the login service. A session in a harness home receives only the program and folder of the folder's token
	 * command that CAT checked, or empty text.
	 *
	 * @param codexFolder the session's Codex folder, which holds the key file
	 * @return the TOML text
	 * @throws NullPointerException if {@code codexFolder} is null
	 */
	public String settings(Path codexFolder)
	{
		requireThat(codexFolder, "codexFolder").isNotNull();
		if (isHarnessHome())
			return harnessSettings;
		TomlMapper mapper = TomlMapper.builder().build();
		ObjectNode session = mapper.createObjectNode();
		session.put("model_provider", providerId);
		session.put("cli_auth_credentials_store", "ephemeral");
		session.put("web_search", webSearch);
		ObjectNode table = provider.deepCopy();
		table.put("supports_websockets", false);
		Path keyFile = CodexAuthentication.keyFile(codexFolder).toAbsolutePath();
		CodexKeyFileCommand.Invocation invocation;
		if (key != null)
			invocation = CodexKeyFileCommand.invocation(keyFile);
		else
			invocation = CodexTokenCommand.invocation(keyFile);
		ObjectNode tokenCommand = table.putObject("auth");
		tokenCommand.put("command", invocation.program());
		ArrayNode arguments = tokenCommand.putArray("args");
		for (String argument : invocation.arguments())
			arguments.add(argument);
		tokenCommand.put("timeout_ms", commandTimeout);
		tokenCommand.put("refresh_interval_ms", REFRESH_INTERVAL_MS);
		session.putObject("model_providers").set(providerId, table);
		String text = mapper.writeValueAsString(session);
		if (!text.endsWith("\n"))
			text += System.lineSeparator();
		return text;
	}

	/**
	 * Writes the session's key file before its app-server starts or resumes. The file is created new with access for its
	 * owner alone, set as it is created, and receives the key, or the login service's socket and the session's
	 * credential, from memory. A key file that an earlier launch left is removed first.
	 *
	 * @param codexFolder the session's Codex folder, which exists
	 * @throws NullPointerException if {@code codexFolder} is null
	 * @throws IOException          if the file cannot be removed, created or written; a file that was created is then
	 *                              removed
	 */
	public void writeKeyFile(Path codexFolder) throws IOException
	{
		if (isHarnessHome())
			return;
		Path file = CodexAuthentication.keyFile(codexFolder);
		CodexAuthentication.removeKeyFile(codexFolder);
		byte[] bytes;
		if (key != null)
			bytes = key.getBytes(UTF_8);
		else
			bytes = CodexTokenCommand.keyFileContent(socket, credential);
		try
		{
			SecretFile.create(file, bytes);
		}
		finally
		{
			Arrays.fill(bytes, (byte) 0);
		}
	}

	/**
	 * Ends the session's credential at the login service, so that it serves the session no more tokens. Closing again
	 * has no effect.
	 *
	 * @throws IOException if the service cannot be reached; the credential then ends with the service
	 */
	@Override
	public void close() throws IOException
	{
		if (socket == null || !closed.compareAndSet(false, true))
			return;
		CodexLoginClient.close(socket, credential);
	}

	@Override
	public String toString()
	{
		String route;
		if (isHarnessHome())
			route = "harness home";
		else if (key != null)
			route = "key";
		else
			route = "service at " + socket;
		return "CodexSessionLogin{provider=" + providerId + ", route=" + route + ", modelHost=" + modelHost +
			", parts=" + evidence.parts() + "}";
	}
}
