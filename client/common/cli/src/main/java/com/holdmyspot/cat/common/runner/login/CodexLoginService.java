package com.holdmyspot.cat.common.runner.login;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

import com.holdmyspot.cat.common.CommandLineArguments;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.runner.HarnessProcessTermination;
import com.holdmyspot.cat.common.runner.SecretFile;
import com.holdmyspot.cat.common.runner.policy.ParentPolicy;
import com.holdmyspot.cat.common.runner.policy.PolicyRefusal;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.StandardProtocolFamily;
import java.net.UnixDomainSocketAddress;
import java.nio.channels.Channels;
import java.nio.channels.ServerSocketChannel;
import java.nio.channels.SocketChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.UserPrincipal;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.InstantSource;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.locks.ReentrantLock;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * The login service of a request server: it holds the source home's Codex login, outside every session's sandbox,
 * and serves each nested session a bearer token, and nothing else, over an owner-only local socket.
 * <p>
 * The socket is in a folder that no reading of the policy of the session that runs the server lets that session's
 * commands change, neither through the folder that holds it, nor through a folder above that one or above a symbolic
 * link on the way to it. A command that could change it could put its own socket in the service's place and receive the
 * key that the next runner presents. The service therefore does not start, and gives a launch no address or key, when
 * the commands may change every folder that could hold its socket.
 * <p>
 * A runner opens a session's login before it starts the session's harness, presenting the key that the server gave
 * its runners, and receives the session's credential, which it writes into the session's key file and which the
 * session's token command presents for each token. A login that the operating system's keyring holds opens only when
 * the top-level session, at the root of the runner chain, can itself reach the keyring from its own sandbox, as
 * {@link KeyringReach} decides from that session's policy, read once per opening.
 * <p>
 * The service reads a ChatGPT sign-in read-only at each request and serves its access token, never its refresh
 * token; it runs a source provider's own token command, or a {@code gateway_oauth} provider's
 * {@code credential_export} command, with the source home as its home folder, and keeps its output for the
 * provider's refresh interval, so that the sessions share one run per interval; and it registers a provider whose
 * secret travels in headers with its {@link CodexHeaderForwarder}. No log, refusal or answer other than a token holds
 * a secret.
 * <p>
 * Claude has no counterpart of this service. The {@code .credentials.json} that Claude Code's {@code /login} stores
 * held an empty access token and an expiry of 0 and kept only the refresh token (observed once, on one file, with
 * Claude Code 2.1.337 installed; not tested for any other store, such as the macOS Keychain), so no access token can
 * be read from it. A nested Claude session could take a {@code /login} access token only at its launch, through
 * {@code CLAUDE_CODE_OAUTH_TOKEN}, and could not renew it during a run, because Claude Code's documentation says that
 * an expired token in that variable needs a restart. A Claude session therefore keeps using CAT's credential file,
 * which holds a {@code claude setup-token} token, a token that the user's Claude account issued for sessions or an
 * API key.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 */
public final class CodexLoginService implements AutoCloseable
{
	/**
	 * The variable through which the server gives each runner, and each runner its child runners, the service's socket.
	 */
	public static final String SOCKET_VARIABLE = "CAT_CODEX_LOGIN_SOCKET";
	/**
	 * The variable through which the server gives each runner, and each runner its child runners, the key with which
	 * a runner opens a session's login.
	 */
	public static final String KEY_VARIABLE = "CAT_CODEX_LOGIN_KEY";
	/**
	 * The variable through which the server gives each runner, and each runner its child runners, the folder that holds
	 * the service's socket. A runner denies that folder to the commands of the session that it starts, also when it gets
	 * no socket and no key.
	 */
	public static final String FOLDER_VARIABLE = "CAT_CODEX_LOGIN_FOLDER";
	/**
	 * The variable through which the server tells each runner why it gives it no socket and no key, so that the runner
	 * can name the reason when it refuses a session that needs the service.
	 */
	public static final String UNAVAILABLE_VARIABLE = "CAT_CODEX_LOGIN_UNAVAILABLE";
	/**
	 * The name of the service's socket in its folder.
	 */
	static final String SOCKET_NAME = "s";
	/**
	 * The longest socket path, in bytes, that every platform's socket address holds.
	 */
	private static final int MAXIMUM_SOCKET_PATH = 100;
	/**
	 * The prefix of the name of the service's folder, to which the folder's creation adds up to
	 * {@value #FOLDER_NAME_DIGITS} digits.
	 */
	static final String FOLDER_PREFIX = "login-";
	/**
	 * The most digits that the folder's creation adds to its name: those of the largest unsigned 64-bit number.
	 */
	private static final int FOLDER_NAME_DIGITS = 20;
	/**
	 * The most bytes that the service's folder and its socket add to the path of the folder that holds them: the
	 * separators before and between them, the folder's longest name and the socket's name.
	 */
	private static final int MAXIMUM_ADDED_BYTES = 1 + FOLDER_PREFIX.length() + FOLDER_NAME_DIGITS + 1 +
		SOCKET_NAME.length();
	/**
	 * The most bytes that the path of the folder that holds the service's folder may have, so that the socket's path
	 * stays within {@value #MAXIMUM_SOCKET_PATH} bytes.
	 */
	private static final int MAXIMUM_PARENT_BYTES = MAXIMUM_SOCKET_PATH - MAXIMUM_ADDED_BYTES;
	private static final int CREDENTIAL_BYTES = 32;
	/**
	 * The most bytes of a token command's output that the service reads.
	 */
	private static final int MAXIMUM_TOKEN_BYTES = 65_536;

	/**
	 * Reads the top-level session's policy for its main thread, as the server reads it for a launch.
	 */
	@FunctionalInterface
	public interface TopLevelPolicy
	{
		/**
		 * Reads the policy now.
		 *
		 * @return the policy, with the earlier readings that bound a child intersected
		 * @throws IOException if the policy cannot be read safely
		 */
		ParentPolicy read() throws IOException;

		/**
		 * Reads the policy now, as {@link #read()} does, but returns each reading separately, for a check that must
		 * refuse what any one of them lets the session's commands do.
		 *
		 * @return the readings, before intersection; one reading, the one that {@link #read()} returns, unless
		 *         overridden
		 * @throws IOException if the policy cannot be read safely
		 */
		default List<ParentPolicy> readings() throws IOException
		{
			return List.of(read());
		}
	}

	private final Path folder;
	private final Path socket;
	private final ServerSocketChannel channel;
	private final String key;
	private final TopLevelPolicy topLevel;
	private final CodexLoginSource source;
	private final Platform platform;
	private final Map<String, String> environment;
	private final InstantSource clock;
	private final SecureRandom random = new SecureRandom();
	private final Map<String, Session> sessions = new ConcurrentHashMap<>();
	private final Map<CodexLoginPlan.Command, CachedToken> tokens = new ConcurrentHashMap<>();
	private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
	private final Thread acceptor;
	private final Thread shutdownHook;
	private final LoginFolderLock lock;
	private final List<LoginFolderSweep.Result> swept;
	private final ReentrantLock forwarderLock = new ReentrantLock();
	private CodexHeaderForwarder forwarder;
	private volatile boolean closed;

	/**
	 * A session whose login the service opened.
	 *
	 * @param plan           the session's login
	 * @param inKeyring      {@code true} if the keyring holds the login
	 * @param forwarderToken the token that the forwarder issued to the session, or empty
	 */
	private record Session(CodexLoginPlan plan, boolean inKeyring, Optional<String> forwarderToken)
	{
		@Override
		public String toString()
		{
			return "Session{plan=" + plan + ", inKeyring=" + inKeyring + "}";
		}
	}

	/**
	 * A token command's latest output.
	 */
	private static final class CachedToken
	{
		private final ReentrantLock lock = new ReentrantLock();
		private String token;
		private Instant fetched;

		@Override
		public String toString()
		{
			return "CachedToken{fetched=" + fetched + "}";
		}
	}

	/**
	 * Creates a service.
	 *
	 * @param folder      the socket's owner-only folder
	 * @param lock        the lock that the service holds on its folder's lock file
	 * @param swept       what the sweep of the folders that earlier servers left found
	 * @param channel     the listening channel
	 * @param topLevel    reads the top-level session's policy
	 * @param source      reads the source home's stored login
	 * @param platform    the platform that the server runs on
	 * @param environment the server's environment
	 * @param clock       the clock that ages a command's output and a sign-in's expiry
	 */
	private CodexLoginService(Path folder, LoginFolderLock lock, List<LoginFolderSweep.Result> swept,
		ServerSocketChannel channel, TopLevelPolicy topLevel, CodexLoginSource source, Platform platform,
		Map<String, String> environment, InstantSource clock)
	{
		this.folder = folder;
		this.lock = lock;
		this.swept = swept;
		this.socket = folder.resolve(SOCKET_NAME);
		this.channel = channel;
		this.topLevel = topLevel;
		this.source = source;
		this.platform = platform;
		this.environment = Map.copyOf(environment);
		this.clock = clock;
		this.key = newSecret();
		this.acceptor = Thread.ofVirtual().name("codex-login-service").unstarted(this::accept);
		// A process that ends without unwinding its stack, such as one that a signal stops, never closes the service
		this.shutdownHook = new Thread(this::removeFolder, "codex-login-service-cleanup");
	}

	/**
	 * Returns the folders in which a server's service may create its folder and which it sweeps, in the order of
	 * preference: the given folder, the temporary folder of the process and, on platforms other than Windows,
	 * {@code /tmp}. The given folder, and a temporary folder that a session chose, can be too deep, while {@code /tmp}
	 * exists on every such platform with a short path.
	 *
	 * @param parent   the folder that the server prefers
	 * @param platform the platform that the server runs on
	 * @return the folders
	 * @throws NullPointerException if any of the arguments are null
	 */
	public static List<Path> candidateFolders(Path parent, Platform platform)
	{
		requireThat(parent, "parent").isNotNull();
		requireThat(platform, "platform").isNotNull();
		List<Path> candidates = new ArrayList<>(List.of(parent, Path.of(System.getProperty("java.io.tmpdir"))));
		if (!platform.isWindows())
			candidates.add(Path.of("/tmp"));
		return candidates;
	}

	/**
	 * Starts a service whose socket is in an owner-only folder that it creates in the first of the candidate folders
	 * that qualifies: its path leaves room for the socket within the length that a socket's address holds, and no
	 * reading of {@code topLevel} lets the session's commands change it, a folder above it, or a folder above a symbolic
	 * link on the way to it. Once the service runs, it removes the folders that earlier servers of the same user left in
	 * any of the candidate folders, as {@link LoginFolderSweep} decides, and keeps what it found in {@link #swept()}. It
	 * looks for login folders in the candidates alone, so a caller that must not touch the machine's temporary folders
	 * names only its own.
	 *
	 * @param candidates  the folders that may hold the service's folder, in the order of preference, which are also the
	 *                    folders that the service sweeps; {@link #candidateFolders(Path, Platform)} returns the server's
	 * @param topLevel    reads the top-level session's policy
	 * @param source      reads the source home's stored login
	 * @param platform    the platform that the server runs on
	 * @param environment the server's environment, which a source command and the keyring check receive
	 * @param clock       the clock that ages a command's output and a sign-in's expiry
	 * @return the service
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code candidates} is empty
	 * @throws LoginFolderRefusal       if a candidate has room for the socket, but the session's commands may change
	 *                                  every candidate that has, or {@code topLevel} cannot be read; no folder is
	 *                                  created
	 * @throws IOException              if the folder or the socket cannot be created, or no candidate is a folder whose
	 *                                  path leaves room for the socket within the 100 bytes that every platform's socket
	 *                                  address holds
	 */
	// The service's close() closes the channel
	@SuppressWarnings("PMD.CloseResource")
	public static CodexLoginService start(List<Path> candidates, TopLevelPolicy topLevel, CodexLoginSource source,
		Platform platform, Map<String, String> environment, InstantSource clock) throws IOException
	{
		requireThat(candidates, "candidates").isNotEmpty();
		requireThat(topLevel, "topLevel").isNotNull();
		requireThat(source, "source").isNotNull();
		requireThat(platform, "platform").isNotNull();
		requireThat(environment, "environment").isNotNull();
		requireThat(clock, "clock").isNotNull();
		List<Path> absolute = candidates.stream().map(Path::toAbsolutePath).toList();
		Path folderParent = socketParent(absolute, topLevel);
		Path folder = Files.createTempDirectory(folderParent, FOLDER_PREFIX, SecretFile.ownerOnlyFolder(folderParent));
		Path socket = folder.resolve(SOCKET_NAME);
		int socketBytes = socket.toString().getBytes(UTF_8).length;
		if (socketBytes > MAXIMUM_SOCKET_PATH)
		{
			Files.delete(folder);
			throw new IOException("The login service's socket " + socket + " is " + socketBytes + " bytes long, " +
				"longer than the " + MAXIMUM_SOCKET_PATH + " bytes that a socket's address holds on every " +
				"platform. Run the session in a project, or with a temporary folder, whose path is shorter.");
		}
		LoginFolderLock lock;
		try
		{
			lock = LoginFolderLock.acquire(folder);
		}
		catch (IOException | RuntimeException e)
		{
			Files.deleteIfExists(folder);
			throw e;
		}
		ServerSocketChannel channel = ServerSocketChannel.open(StandardProtocolFamily.UNIX);
		try
		{
			channel.bind(UnixDomainSocketAddress.of(socket));
		}
		catch (IOException | RuntimeException e)
		{
			channel.close();
			lock.close();
			Files.deleteIfExists(folder.resolve(LoginFolderLock.NAME));
			Files.deleteIfExists(folder);
			throw e;
		}
		List<LoginFolderSweep.Result> swept = sweepEarlierFolders(absolute, folder, clock);
		CodexLoginService service = new CodexLoginService(folder, lock, swept, channel, topLevel, source, platform,
			environment, clock);
		service.acceptor.start();
		Runtime.getRuntime().addShutdownHook(service.shutdownHook);
		return service;
	}

	/**
	 * Removes the folders that earlier servers left, as {@link LoginFolderSweep#sweep(List, UserPrincipal, Instant)}
	 * does, for the user who owns the service's own folder. A failure to read that owner does not stop the service.
	 *
	 * @param candidates the folders that may hold login folders
	 * @param own        the service's own folder, which the sweep leaves alone
	 * @param clock      the clock that ages the folders
	 * @return what the sweep found of each of the other folders
	 */
	private static List<LoginFolderSweep.Result> sweepEarlierFolders(List<Path> candidates, Path own,
		InstantSource clock)
	{
		try
		{
			return LoginFolderSweep.sweep(candidates, Files.getOwner(own), clock.instant()).stream().
				filter(result -> !result.folder().equals(own)).toList();
		}
		catch (IOException e)
		{
			return List.of(new LoginFolderSweep.Result(own, LoginFolderSweep.Outcome.UNREADABLE,
				"Cannot read who owns the service's folder, so no earlier folder is swept: " + e));
		}
	}

	/**
	 * Returns the folder in which the service creates its own folder: the first of the candidates that has room in a
	 * socket's address for the service's folder and its socket, and that no reading of the policy lets the session's
	 * commands change.
	 *
	 * @param candidates the folders in which the service may create its own folder, in the order of preference
	 * @param topLevel   reads the policy of the session that runs the server
	 * @return the folder
	 * @throws LoginFolderRefusal if a candidate has room, but the session's commands may change every candidate that
	 *                            has, or the policy cannot be read
	 * @throws IOException        if no candidate has room
	 */
	private static Path socketParent(List<Path> candidates, TopLevelPolicy topLevel) throws IOException
	{
		if (candidates.stream().allMatch(candidate -> roomRefusal(candidate).isPresent()))
		{
			StringBuilder tried = new StringBuilder();
			for (Path candidate : candidates)
			{
				if (!tried.isEmpty())
					tried.append(", ");
				tried.append(candidate).append(" (").append(candidate.toString().getBytes(UTF_8).length).append(" bytes)");
			}
			throw new IOException("The login service cannot create its socket: a folder that holds it may have at most " +
				MAXIMUM_PARENT_BYTES + " bytes in its path, so that the socket's path stays within the " +
				MAXIMUM_SOCKET_PATH + " bytes that a socket's address holds on every platform, and no folder that it " +
				"tried is one: " + tried + ". Run the session in a project, or with a temporary folder, whose path is " +
				"shorter.");
		}

		List<ParentPolicy> readings;
		try
		{
			readings = topLevel.readings();
		}
		catch (IOException e)
		{
			throw new LoginFolderRefusal("The request server has no login service, because CAT cannot read the sandbox " +
				"policy of the session that runs it, which says whether that session's commands could replace the " +
				"service's socket: " + e.getMessage(), e);
		}
		List<String> refused = new ArrayList<>();
		for (Path candidate : candidates)
		{
			Optional<String> refusal = roomRefusal(candidate).or(() -> writeRefusal(candidate, readings));
			if (refusal.isEmpty())
				return candidate;
			refused.add(candidate + ": " + refusal.get());
		}
		throw new LoginFolderRefusal("The request server has no login service, because no folder that it tried can " +
			"hold the service's socket where the session's commands cannot replace it: " + String.join("; ", refused) +
			". Deny the session's commands writes to one of these folders and to each folder that holds it, then start " +
			"a new session and launch again.");
	}

	/**
	 * Returns why the service cannot create its folder in a candidate, whatever the session's policy.
	 *
	 * @param candidate the folder
	 * @return the reason, without a final period, or empty if the candidate is a folder whose path leaves room for the
	 *   socket
	 */
	private static Optional<String> roomRefusal(Path candidate)
	{
		int bytes = candidate.toString().getBytes(UTF_8).length;
		if (bytes > MAXIMUM_PARENT_BYTES)
		{
			return Optional.of("its path has " + bytes + " bytes, more than the " + MAXIMUM_PARENT_BYTES + " that leave " +
				"room for the socket");
		}
		if (!Files.isDirectory(candidate))
			return Optional.of("it is not a folder");
		return Optional.empty();
	}

	/**
	 * Returns why the session's commands could put another socket in place of one below a folder.
	 *
	 * @param parent   the folder that holds the service's folder
	 * @param readings the readings of the policy of the session that runs the server
	 * @return the reason, without a final period, from the first reading that lets the commands change the folder, a
	 *   folder above it, or a folder above a symbolic link on the way to it, or that cannot be checked; empty if no
	 *   reading does
	 */
	private static Optional<String> writeRefusal(Path parent, List<ParentPolicy> readings)
	{
		for (ParentPolicy reading : readings)
		{
			try
			{
				reading.requireTrustedWithParents(parent, "Deny the session's commands writes to " + parent);
			}
			catch (PolicyRefusal e)
			{
				return Optional.of(e.reason());
			}
			catch (IOException e)
			{
				return Optional.of("CAT cannot tell whether the session's commands can change it: " + e);
			}
		}
		return Optional.empty();
	}

	/**
	 * Returns the folder that holds the socket, which each runner denies the commands of the session that it starts.
	 *
	 * @return the folder
	 */
	public Path folder()
	{
		return folder;
	}

	/**
	 * Returns the socket.
	 *
	 * @return the socket
	 */
	public Path socket()
	{
		return socket;
	}

	/**
	 * Returns the variables that the server adds to the environment of a launch's runner, which passes them on to its
	 * child runners and never to a harness: the service's folder, and the service's socket and key, or, when a reading
	 * of the policy lets the session's commands change the folder that holds the service's folder, what
	 * {@link #unavailableVariables(String)} returns for that reason.
	 *
	 * @param readings the readings of the policy of the session that runs the server
	 * @return the variables
	 * @throws NullPointerException if {@code readings} is null
	 */
	public Map<String, String> runnerVariables(List<ParentPolicy> readings)
	{
		requireThat(readings, "readings").isNotNull();
		Path parent = folder.getParent();
		Optional<String> refusal = writeRefusal(parent, readings);
		if (refusal.isPresent())
		{
			Map<String, String> variables = new HashMap<>(unavailableVariables("The request server gives this launch no " +
				"login service, because the service's socket is below " + parent + ", and " + refusal.get() + ". Deny the " +
				"session's commands writes to " + parent + " and to each folder that holds it, then launch again."));
			variables.put(FOLDER_VARIABLE, folder.toString());
			return Map.copyOf(variables);
		}
		return Map.of(SOCKET_VARIABLE, socket.toString(), KEY_VARIABLE, key, FOLDER_VARIABLE, folder.toString());
	}

	/**
	 * Returns the variables of a runner that gets no login service: a blank socket and key, which replace any that the
	 * server's own environment holds, and the reason. They name no folder; {@link #runnerVariables(List)} adds that of a
	 * service that runs.
	 *
	 * @param reason why the runner gets no login service, as complete sentences
	 * @return the variables
	 * @throws NullPointerException     if {@code reason} is null
	 * @throws IllegalArgumentException if {@code reason} is blank
	 */
	public static Map<String, String> unavailableVariables(String reason)
	{
		requireThat(reason, "reason").isNotBlank();
		return Map.of(SOCKET_VARIABLE, "", KEY_VARIABLE, "", UNAVAILABLE_VARIABLE, reason);
	}

	/**
	 * Returns the folder of a request server's login service that a runner's environment names in
	 * {@link #FOLDER_VARIABLE}.
	 *
	 * @param environment the runner's environment
	 * @return the folder's absolute path, or an empty value if the environment names no folder, or the path that it
	 *   names is not a directory, a symbolic link to a directory included
	 * @throws NullPointerException if {@code environment} is null
	 */
	public static Optional<Path> findFolder(Map<String, String> environment)
	{
		requireThat(environment, "environment").isNotNull();
		String folderName = environment.getOrDefault(FOLDER_VARIABLE, "");
		// A blank name would give the path of the runner's working directory
		if (folderName.isBlank())
			return Optional.empty();
		Path serviceFolder = Path.of(folderName).toAbsolutePath();
		if (!Files.isDirectory(serviceFolder, NOFOLLOW_LINKS))
			return Optional.empty();
		return Optional.of(serviceFolder);
	}

	/**
	 * Returns a new random secret.
	 *
	 * @return the secret, as unpadded URL-safe base64
	 */
	private String newSecret()
	{
		byte[] bytes = new byte[CREDENTIAL_BYTES];
		random.nextBytes(bytes);
		return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
	}

	/**
	 * Accepts connections until the service closes.
	 */
	// serve() closes each connection
	@SuppressWarnings("PMD.CloseResource")
	private void accept()
	{
		while (!closed)
		{
			SocketChannel connection;
			try
			{
				connection = channel.accept();
			}
			catch (IOException _)
			{
				// The channel closed with the service
				return;
			}
			executor.submit(() -> serve(connection));
		}
	}

	/**
	 * Answers a connection's request.
	 *
	 * @param connection the connection
	 */
	private void serve(SocketChannel connection)
	{
		JsonMapper json = JsonMapper.builder().build();
		try (connection)
		{
			// Closing either stream would close the connection before the answer
			InputStream input = Channels.newInputStream(connection);
			byte[] request = input.readNBytes(CodexLoginClient.MAXIMUM_MESSAGE_BYTES + 1);
			ObjectNode answer;
			try
			{
				if (request.length > CodexLoginClient.MAXIMUM_MESSAGE_BYTES)
					throw new LoginRefusal("The login service received a request that is larger than it reads");
				answer = answer(json, json.readTree(new String(request, UTF_8)));
			}
			catch (IOException e)
			{
				// A refusal, or a request that is malformed; neither message holds a secret
				answer = json.createObjectNode();
				answer.put("status", "refused");
				answer.put("reason", e.getMessage());
			}
			catch (JacksonException _)
			{
				answer = json.createObjectNode();
				answer.put("status", "refused");
				answer.put("reason", "The login service received a request that is not JSON");
			}
			catch (RuntimeException e)
			{
				// The reason names the failure's class alone, since its message could quote a request
				answer = json.createObjectNode();
				answer.put("status", "refused");
				answer.put("reason", "The login service failed to answer: " + e.getClass().getName());
			}
			OutputStream output = Channels.newOutputStream(connection);
			output.write((json.writeValueAsString(answer) + "\n").getBytes(UTF_8));
			output.flush();
		}
		catch (IOException _)
		{
			// The client ended the connection; it receives no answer
		}
	}

	/**
	 * Answers a request.
	 *
	 * @param json    the mapper
	 * @param request the request
	 * @return the answer
	 * @throws LoginRefusal if the request is refused
	 * @throws IOException  if the request is malformed
	 */
	private ObjectNode answer(JsonMapper json, JsonNode request) throws IOException
	{
		String operation = request.path("op").asString("");
		return switch (operation)
		{
			case "open" -> open(json, request);
			case "token" ->
			{
				ObjectNode answer = json.createObjectNode();
				answer.put("status", "token");
				answer.put("token", token(session(request)));
				yield answer;
			}
			case "close" ->
			{
				String credential = request.path("credential").asString("");
				Session session = sessions.remove(credential);
				if (session != null && session.forwarderToken().isPresent())
					forwarder().unregister(session.forwarderToken().get());
				ObjectNode answer = json.createObjectNode();
				answer.put("status", "closed");
				yield answer;
			}
			default -> throw new LoginRefusal("The login service does not know the operation " + operation);
		};
	}

	/**
	 * Returns the session whose credential a request presents.
	 *
	 * @param request the request
	 * @return the session
	 * @throws LoginRefusal if the request presents no credential of an open session
	 */
	private Session session(JsonNode request) throws LoginRefusal
	{
		Session session = sessions.get(request.path("credential").asString(""));
		if (session == null)
		{
			throw new LoginRefusal("The login service serves no session with that credential: the session has ended " +
				"or its key file is not the one that its runner wrote");
		}
		return session;
	}

	/**
	 * Opens a session's login.
	 *
	 * @param json    the mapper
	 * @param request the request
	 * @return the answer
	 * @throws LoginRefusal if the login is refused
	 * @throws IOException  if the request is malformed
	 */
	// The service's close() closes the forwarder
	@SuppressWarnings("PMD.CloseResource")
	private ObjectNode open(JsonMapper json, JsonNode request) throws IOException
	{
		if (!MessageDigest.isEqual(request.path("key").asString("").getBytes(UTF_8), key.getBytes(UTF_8)))
			throw new LoginRefusal("The login service opens a login only for a runner that its server started");
		CodexLoginPlan plan = CodexLoginPlan.fromJson(request.path("plan"));
		ObjectNode answer = json.createObjectNode();
		answer.put("status", "open");
		boolean inKeyring = false;
		Optional<String> forwarderToken = Optional.empty();
		switch (plan)
		{
			case CodexLoginPlan.Stored stored ->
			{
				inKeyring = source.inKeyring(stored);
				if (inKeyring)
					requireKeyringReach(stored);
				CodexStoredLogin login = source.read(stored, inKeyring);
				answer.put("sign_in", login.signIn());
				login.accountId().ifPresent(id -> answer.put("account_id", id));
			}
			case CodexLoginPlan.Command _ ->
			{
				// The command runs when the session first asks for a token
			}
			case CodexLoginPlan.Forward forward ->
			{
				String token = newSecret();
				Optional<CodexHeaderForwarder.Bearer> bearer = Optional.empty();
				if (forward.bearer().isPresent())
				{
					String value = forward.bearer().get();
					bearer = Optional.of(() -> value);
				}
				else if (forward.bearerCommand().isPresent())
				{
					CodexLoginPlan.Command command = forward.bearerCommand().get();
					bearer = Optional.of(() -> commandToken(command));
				}
				CodexHeaderForwarder started = forwarder();
				started.register(token, forward.baseUrl(), forward.headers(), bearer);
				forwarderToken = Optional.of(token);
				answer.put("forwarder", started.address().toString());
			}
		}
		answer.put("in_keyring", inKeyring);
		String credential = newSecret();
		sessions.put(credential, new Session(plan, inKeyring, forwarderToken));
		answer.put("credential", credential);
		return answer;
	}

	/**
	 * Refuses a keyring login when the top-level session cannot reach the keyring.
	 *
	 * @param stored the plan
	 * @throws LoginRefusal if the top-level session cannot reach the keyring, or its policy cannot be read
	 */
	private void requireKeyringReach(CodexLoginPlan.Stored stored) throws LoginRefusal
	{
		Optional<String> unreachable;
		try
		{
			unreachable = KeyringReach.unreachable(topLevel.read(), platform, environment);
		}
		catch (LoginRefusal e)
		{
			throw e;
		}
		catch (IOException e)
		{
			throw new LoginRefusal("CAT does not start the session: the source home " + stored.sourceHome() + " keeps " +
				"its Codex login in " + source.keyring().name() + ", and the request server cannot read the top-level " +
				"session's sandbox policy to tell whether that session can reach it: " + e.getMessage(), e);
		}
		if (unreachable.isEmpty())
			return;
		throw new LoginRefusal("CAT does not start the session: the source home " + stored.sourceHome() + " keeps its " +
			"Codex login in " + source.keyring().name() + ", and the top-level session cannot reach that keyring: " +
			unreachable.get() + ". No nested session uses a keyring that the top-level session cannot reach. Start " +
			"the top-level session with that access, or set cli_auth_credentials_store = \"file\" in " +
			stored.codexHome().resolve("config.toml") + " and sign in to Codex again, or name another source home " +
			"with --home.");
	}

	/**
	 * Returns a session's current token.
	 *
	 * @param session the session
	 * @return the token
	 * @throws LoginRefusal if no token can be served
	 */
	private String token(Session session) throws LoginRefusal
	{
		return switch (session.plan())
		{
			case CodexLoginPlan.Stored stored ->
			{
				CodexStoredLogin login = source.read(stored, session.inKeyring());
				if (login.expired(clock.instant()))
				{
					String where;
					if (session.inKeyring())
						where = source.keyring().name() + " of " + stored.codexHome();
					else
						where = stored.codexHome().resolve(CodexLoginSource.LOGIN_FILE).toString();
					throw new LoginRefusal("The ChatGPT sign-in that " + where + " holds, the top Codex login of the " +
						"source home " + stored.sourceHome() + ", has expired, and the source holds no newer one. Open " +
						"Codex on that source home, or sign in to it again, so that it renews the sign-in.");
				}
				yield login.secret();
			}
			case CodexLoginPlan.Command command -> commandToken(command);
			case CodexLoginPlan.Forward _ -> session.forwarderToken().orElseThrow();
		};
	}

	/**
	 * Returns a command's output, running the command when its last output is older than its refresh interval or when
	 * the interval is {@code 0}.
	 *
	 * @param command the command
	 * @return the output, stripped of surrounding white space
	 * @throws LoginRefusal if the command fails, times out or prints nothing
	 */
	private String commandToken(CodexLoginPlan.Command command) throws LoginRefusal
	{
		CachedToken cached = tokens.computeIfAbsent(command, _ -> new CachedToken());
		cached.lock.lock();
		try
		{
			Instant now = clock.instant();
			if (cached.token != null && command.refreshInterval() > 0 &&
				now.isBefore(cached.fetched.plusMillis(command.refreshInterval())))
			{
				return cached.token;
			}
			String token = run(command);
			cached.token = token;
			cached.fetched = now;
			return token;
		}
		finally
		{
			cached.lock.unlock();
		}
	}

	/**
	 * Runs a command with the source home as its home folder.
	 *
	 * @param command the command
	 * @return its output, stripped of surrounding white space
	 * @throws LoginRefusal if the command fails, times out or prints nothing
	 */
	private String run(CodexLoginPlan.Command command) throws LoginRefusal
	{
		List<String> line = new ArrayList<>();
		line.add(command.program());
		for (String argument : command.arguments())
		{
			// Java would pass an argument that holds a space or a quote to a Windows program without escaping its
			// quotes, and an empty one as nothing
			if (platform.isWindows())
				line.add(CommandLineArguments.quote(argument));
			else
				line.add(argument);
		}
		ProcessBuilder builder = new ProcessBuilder(line).redirectError(ProcessBuilder.Redirect.DISCARD).
			directory(command.directory().orElse(command.home()).toFile());
		Map<String, String> variables = new HashMap<>(environment);
		variables.put("HOME", command.home().toString());
		if (platform.isWindows())
			variables.put("USERPROFILE", command.home().toString());
		builder.environment().clear();
		builder.environment().putAll(variables);
		String described = "The token command " + command.program() + " of the source home " + command.home();
		Process process;
		try
		{
			process = builder.start();
		}
		catch (IOException e)
		{
			throw new LoginRefusal(described + " cannot run: " + e.getClass().getSimpleName() + ". Correct the " +
				"command in the source's config.toml.", e);
		}
		try
		{
			process.getOutputStream().close();
			Future<byte[]> output = executor.submit(() ->
			{
				try (InputStream stream = process.getInputStream())
				{
					return stream.readNBytes(MAXIMUM_TOKEN_BYTES);
				}
			});
			if (!process.waitFor(command.timeoutMillis(), TimeUnit.MILLISECONDS))
			{
				throw new LoginRefusal(described + " did not finish within " + command.timeoutMillis() + " ms. " +
					"Correct the command, or give it a longer timeout_ms.");
			}
			if (process.exitValue() != 0)
			{
				throw new LoginRefusal(described + " ended with status " + process.exitValue() + ". Run it yourself on " +
					"that source home to see why.");
			}
			byte[] bytes = output.get(command.timeoutMillis(), TimeUnit.MILLISECONDS);
			String token = new String(bytes, UTF_8).strip();
			if (token.isEmpty())
				throw new LoginRefusal(described + " printed no token.");
			return token;
		}
		catch (IOException | ExecutionException | TimeoutException e)
		{
			throw new LoginRefusal(described + " failed: " + e.getClass().getSimpleName(), e);
		}
		catch (InterruptedException e)
		{
			Thread.currentThread().interrupt();
			throw new LoginRefusal(described + " was interrupted", e);
		}
		finally
		{
			stop(process, described);
		}
	}

	/**
	 * Stops a token command and what it started, and returns once they have exited, so that none of them still holds the
	 * command's working directory.
	 *
	 * @param process   the command's process
	 * @param described what the command is, for the refusal
	 * @throws LoginRefusal if the command cannot be stopped
	 */
	private static void stop(Process process, String described) throws LoginRefusal
	{
		try
		{
			HarnessProcessTermination.terminateForcibly(process, described);
		}
		catch (IOException e)
		{
			throw new LoginRefusal(e.getMessage(), e);
		}
	}

	/**
	 * Returns the forwarder, starting it on first use.
	 *
	 * @return the forwarder
	 * @throws IOException if it cannot start
	 */
	private CodexHeaderForwarder forwarder() throws IOException
	{
		forwarderLock.lock();
		try
		{
			if (forwarder == null)
				forwarder = CodexHeaderForwarder.start();
			return forwarder;
		}
		finally
		{
			forwarderLock.unlock();
		}
	}

	@Override
	public void close() throws IOException
	{
		closed = true;
		try (lock)
		{
			try
			{
				Runtime.getRuntime().removeShutdownHook(shutdownHook);
			}
			catch (IllegalStateException _)
			{
				// The process is already shutting down, and the hook is removing the folder
			}
			sessions.clear();
			tokens.clear();
			channel.close();
			executor.shutdownNow();
			forwarderLock.lock();
			try
			{
				if (forwarder != null)
					forwarder.close();
			}
			finally
			{
				forwarderLock.unlock();
			}
		}
		finally
		{
			Files.deleteIfExists(socket);
			Files.deleteIfExists(folder.resolve(LoginFolderLock.NAME));
			Files.deleteIfExists(folder);
		}
	}

	/**
	 * Removes the socket and its folder, ignoring a failure because the process is ending.
	 */
	private void removeFolder()
	{
		try
		{
			Files.deleteIfExists(socket);
			Files.deleteIfExists(folder.resolve(LoginFolderLock.NAME));
			Files.deleteIfExists(folder);
		}
		catch (IOException _)
		{
			// Nothing more can be done as the process ends
		}
	}

	/**
	 * Returns what the sweep at the service's start found of the folders that earlier servers left.
	 *
	 * @return what it found of each folder, in the order that it examined them
	 */
	public List<LoginFolderSweep.Result> swept()
	{
		return swept;
	}

	@Override
	public String toString()
	{
		return "CodexLoginService{socket=" + socket + ", sessions=" + sessions.size() + "}";
	}
}
