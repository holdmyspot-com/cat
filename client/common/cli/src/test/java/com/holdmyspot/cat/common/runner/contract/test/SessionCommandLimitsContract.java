package com.holdmyspot.cat.common.runner.contract.test;

import com.holdmyspot.cat.common.FileLocks;
import com.holdmyspot.cat.common.fakes.test.TestJvmScope;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.Yielding;
import com.holdmyspot.cat.common.runner.NestedSession;
import com.holdmyspot.cat.common.runner.NestedSessionManager;
import com.holdmyspot.cat.common.runner.ProcessHandleLiveness;
import com.holdmyspot.cat.common.runner.SessionCommandLimits;
import com.holdmyspot.cat.common.runner.SessionRequestAccess;
import com.holdmyspot.cat.common.runner.SessionSlots;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.testng.annotations.Test;

/**
 * The limits that every runner must give the commands of a session, as {@link SessionCommandLimits} defines them. A
 * test class of each runner extends this class and starts a session of a test-owned nested session the way its runner
 * does, without starting a harness, and returns the environment that the session's commands receive and the paths that
 * they may not read. Each test fails if the runner drops a limit.
 */
public abstract class SessionCommandLimitsContract
{
	/**
	 * The value of each credential variable in the user's environment.
	 */
	private static final String CREDENTIAL = "credential";
	/**
	 * The names of the files that hold a harness's login: Claude Code's and Codex's.
	 */
	private static final Set<String> LOGINS = Set.of(".credentials.json", "auth.json");

	/**
	 * Creates the contract.
	 */
	protected SessionCommandLimitsContract()
	{
	}

	/**
	 * The user and run that a session starts from: a user's home holding every harness's login, configuration and an
	 * installed plugin, and a results folder holding the session's nested session and another nested session.
	 *
	 * @param userEnvironment the environment of the process that starts the runner, which names the user's home, a
	 *                        separate Codex home, and every credential variable
	 * @param userHome        the user's home directory
	 * @param manager         the nested-session manager of the results folder
	 * @param nestedSession   the session's nested session, whose project is snapshotted
	 * @param otherSession    another nested session under the same results folder
	 * @param artifact        the harness artifact that the session's runner uses
	 * @param deniedReads     additional directories that the caller denies reading
	 */
	public record Fixture(Map<String, String> userEnvironment, Path userHome, NestedSessionManager manager,
		NestedSession nestedSession, NestedSession otherSession, Path artifact, List<Path> deniedReads)
	{
		/**
		 * Returns the nested session's isolated home.
		 *
		 * @return the home
		 */
		public Path sessionHome()
		{
			return nestedSession.directory().resolve("home");
		}
	}

	/**
	 * What a runner gives the commands of a session.
	 *
	 * @param commandEnvironment the environment that the session's commands receive
	 * @param deniedReads        the files and directories that the session's commands may not read
	 * @param writable           the files and directories outside the session's project that the session's commands
	 *                           may write
	 * @param readable           the files and directories that the sandbox lets the session's commands read, without
	 *                           writing them, even inside a denied directory
	 * @param readOnly           the files and directories that the sandbox keeps the session's commands from writing,
	 *                           even inside a writable directory
	 */
	public record Limits(Map<String, String> commandEnvironment, List<Path> deniedReads, List<Path> writable,
		List<Path> readable, List<Path> readOnly)
	{
		/**
		 * Creates the limits.
		 *
		 * @param commandEnvironment the environment that the session's commands receive
		 * @param deniedReads        the files and directories that the session's commands may not read
		 * @param writable           the files and directories outside the session's project that the session's
		 *                           commands may write
		 * @param readable           the files and directories that the sandbox lets the session's commands read,
		 *                           without writing them, even inside a denied directory
		 * @param readOnly           the files and directories that the sandbox keeps the session's commands from
		 *                           writing, even inside a writable directory
		 */
		public Limits
		{
			commandEnvironment = Map.copyOf(commandEnvironment);
			deniedReads = List.copyOf(deniedReads);
			writable = List.copyOf(writable);
			readable = List.copyOf(readable);
			readOnly = List.copyOf(readOnly);
		}
	}

	/**
	 * Prepares a session of the fixture's nested session as the runner under test does, without starting a harness, and
	 * returns what its commands receive.
	 *
	 * @param fixture         the user and run
	 * @param sessionRequests how many sessions the session may request, as {@code --session-requests} sets it
	 * @return the limits of the session's commands
	 * @throws IOException if the runner's configuration cannot be written or read
	 */
	protected abstract Limits limits(Fixture fixture, int sessionRequests) throws IOException;

	/**
	 * Returns the harness files in the nested session's home that the runner under test leaves readable to the session's
	 * commands, because a tool that the session runs reads them. None of them may hold a login.
	 *
	 * @param fixture the user and run
	 * @return the files; empty unless a subclass returns others
	 */
	protected List<Path> readableHarnessFiles(Fixture fixture)
	{
		return List.of();
	}

	/**
	 * Returns the session's own login in the nested session's home: the copy of the user's login that the runner under
	 * test puts there for its harness, and leaves readable to the session's commands, because a harness that the session
	 * starts from a command, such as the prompt optimizer's sessions, reads it.
	 *
	 * @param fixture the user and run
	 * @return the login file, or empty if the runner under test copies no login, so that the session's commands may
	 *   read no login file
	 */
	protected abstract Optional<Path> ownLogin(Fixture fixture);

	/**
	 * Returns the harness credential variables that the runner under test lets the session's commands receive, because
	 * its harness passes them to every command it starts.
	 *
	 * @return the variables; empty unless a subclass returns others
	 */
	protected Set<String> credentialsGivenToCommands()
	{
		return Set.of();
	}

	/**
	 * Verifies that the session's commands run with the nested session's isolated home as their home directory, in every
	 * variable that names it on the platform.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void commandsRunInSessionHome() throws IOException
	{
		// Requirement: R-I8
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = fixture(cleanup);
			Limits limits = limits(fixture, 0);
			for (Map.Entry<String, String> variable : SessionCommandLimits.homeEnvironment(fixture.sessionHome(),
				Platform.current()).entrySet())
			{
				requireThat(limits.commandEnvironment().get(variable.getKey()), variable.getKey()).
					isEqualTo(variable.getValue());
			}
		}
	}

	/**
	 * Verifies that the session's commands receive none of the harness credential variables that the user's
	 * environment sets, other than those that the runner under test lets them receive.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void commandsReceiveNoCredential() throws IOException
	{
		// Requirement: R-I8, R-I11
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Limits limits = limits(fixture(cleanup), 0);
			Set<String> received = new LinkedHashSet<>(limits.commandEnvironment().keySet());
			received.retainAll(SessionCommandLimits.CREDENTIAL_VARIABLES);
			received.removeAll(credentialsGivenToCommands());
			requireThat(received, "received").isEmpty();
		}
	}

	/**
	 * Verifies that the session's commands may not read any harness's login or configuration files, in the user's
	 * home, in the Codex home that the user names, or in the nested session's home, except the session's own login in the
	 * nested session's home, while the rest of the user's harness directories, where installed plugins live, stay
	 * readable.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void commandsCannotReadHarnessFiles() throws IOException
	{
		// Requirement: R-I8, R-I11
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = fixture(cleanup);
			Limits limits = limits(fixture, 0);
			Platform platform = Platform.current();
			// A harness that a command starts finds its files through the command's environment, or else through the
			// user's environment if the command names the user's directories
			Map<String, String> commandEnvironment = new HashMap<>(limits.commandEnvironment());
			commandEnvironment.putAll(SessionCommandLimits.homeEnvironment(fixture.sessionHome(), platform));
			Set<Path> expected = new LinkedHashSet<>();
			for (Path file : SessionCommandLimits.harnessFiles(fixture.userEnvironment(), platform))
			{
				if (Files.exists(file))
					expected.add(file.toRealPath());
			}
			// The fixture gives the user every login and configuration file of both harnesses
			requireThat(expected.size(), "expected.size()").isEqualTo(8);
			for (Path file : SessionCommandLimits.harnessFiles(commandEnvironment, platform))
			{
				if (Files.exists(file))
					expected.add(file.toRealPath());
			}
			expected.removeAll(realPaths(readableHarnessFiles(fixture)));
			expected.removeAll(realPaths(ownLogin(fixture).stream().toList()));

			Set<Path> denied = realPaths(limits.deniedReads());
			for (Path file : expected)
				requireThat(denied, "deniedReads").contains(file);
			for (Path directory : List.of(fixture.userHome().resolve(".claude"), fixture.userHome().resolve(".codex"),
				fixture.userHome().resolve(".claude/plugins/cache/example")))
			{
				for (Path path : denied)
				{
					requireThat(directory.toRealPath().startsWith(path), "coversDirectory").
						withContext(directory, "directory").withContext(path, "deniedRead").isFalse();
				}
			}
		}
	}

	/**
	 * Verifies that the session's commands may read the session's own login in the nested session's home, if the runner
	 * copies one for a harness that they start, while every other login that a harness started from a command could find
	 * stays unreadable: the user's logins of both harnesses, in the user's home and in the Codex home that the user
	 * names, and the other harness's login in the nested session's home. A runner that copies no login leaves every login
	 * unreadable.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void commandsReadOwnLogin() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = fixture(cleanup);
			Limits limits = limits(fixture, 0);
			Platform platform = Platform.current();
			Optional<Path> ownLogin = ownLogin(fixture).map(login -> login.toAbsolutePath().normalize());
			Map<String, String> commandEnvironment = new HashMap<>(limits.commandEnvironment());
			commandEnvironment.putAll(SessionCommandLimits.homeEnvironment(fixture.sessionHome(), platform));
			Set<Path> otherLogins = new LinkedHashSet<>();
			for (Map<String, String> environment : List.of(fixture.userEnvironment(), commandEnvironment))
			{
				for (Path file : SessionCommandLimits.harnessFiles(environment, platform))
				{
					if (LOGINS.contains(file.getFileName().toString()) && Files.exists(file))
						otherLogins.add(file.toAbsolutePath().normalize());
				}
			}
			ownLogin.ifPresent(otherLogins::remove);
			// The fixture gives the user both harnesses' logins and the nested session's home both harnesses' logins
			Path codexHome = Path.of(fixture.userEnvironment().get("CODEX_HOME")).toAbsolutePath().normalize();
			Path userHome = fixture.userHome().toAbsolutePath().normalize();
			Path sessionHome = fixture.sessionHome().toAbsolutePath().normalize();
			requireThat(otherLogins, "otherLogins").containsAll(List.of(userHome.resolve(".claude/.credentials.json"),
				userHome.resolve(".codex/auth.json"), codexHome.resolve("auth.json")));
			requireThat(otherLogins.stream().anyMatch(login -> login.startsWith(sessionHome)), "runHomeLogin").isTrue();

			if (ownLogin.isPresent())
			{
				requireThat(ownLogin.get(), "ownLogin").isRegularFile();
				requireThat(readable(limits, ownLogin.get()), "ownLoginReadable").isTrue();
			}
			for (Path login : otherLogins)
				requireThat(readable(limits, login), "readable").withContext(login, "login").isFalse();
		}
	}

	/**
	 * Verifies that the session's commands may not read another nested session under the results folder.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void commandsCannotReadOtherSessions() throws IOException
	{
		// Requirement: R-I8
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = fixture(cleanup);
			Limits limits = limits(fixture, 0);
			Path other = fixture.otherSession().directory().toRealPath();
			requireThat(realPaths(limits.deniedReads()).stream().anyMatch(other::startsWith), "otherSessionDenied").
				withContext(limits.deniedReads(), "deniedReads").isTrue();
		}
	}

	/**
	 * Verifies that the session's commands may read the real file that the session's project links to outside it, through
	 * the link and by its real path. Whether they may also write it follows the caller's permissions and the launch's
	 * choice of read-only links, which the runners' own tests cover.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void commandsReadLinkedFiles() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = fixture(cleanup);
			Limits limits = limits(fixture, 0);
			Path link = fixture.nestedSession().directory().resolve("project/notes.md");
			requireThat(Files.isSymbolicLink(link), "linkIsLink").isTrue();
			Path real = link.toRealPath();
			requireThat(real.startsWith(fixture.nestedSession().directory().toRealPath()), "targetIsReal").isFalse();
			requireThat(readable(limits, real), "targetReadable").withContext(limits, "limits").isTrue();
			requireThat(readable(limits, link), "linkReadable").withContext(limits, "limits").isTrue();
		}
	}

	/**
	 * Verifies that a session that may request sessions can write the nested session's requests directory, and read but
	 * not write its responses directory, that its commands are told where requests go and which launcher makes one, and
	 * that they cannot read the directory that holds the session folders of the sessions it requests.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void commandsCanRequestSessions() throws IOException
	{
		// Requirement: R-I9
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = fixture(cleanup);
			Limits limits = limits(fixture, 2);
			Path requests = fixture.nestedSession().directory().resolve("requests");
			Path responses = SessionRequestAccess.responsesDirectory(fixture.nestedSession());
			String launcher = "request-session";
			if (Platform.current().isWindows())
				launcher += ".cmd";

			requireThat(requests, "requests").isDirectory();
			requireThat(responses, "responses").isDirectory();
			requireThat(limits.commandEnvironment().get("CAT_SESSION_REQUESTS"), "CAT_SESSION_REQUESTS").
				isEqualTo(requests.toString());
			requireThat(limits.commandEnvironment().get("CAT_REQUEST_SESSION"), "CAT_REQUEST_SESSION").
				isEqualTo(fixture.artifact().resolve("bin").resolve(launcher).toString());
			Set<Path> writable = realPaths(limits.writable());
			requireThat(writable, "writable").contains(requests.toRealPath());
			requireThat(writable(limits, responses), "responsesWritable").isFalse();
			requireThat(readable(limits, requests), "requestsReadable").isTrue();
			requireThat(readable(limits, responses), "responsesReadable").isTrue();
			// The session folders of requested sessions hold their logins while they run
			Path requestedSlots = SessionRequestAccess.requestedSlotsDirectory(fixture.nestedSession());
			requireThat(requestedSlots, "requestedSlots").isDirectory();
			requireThat(readable(limits, requestedSlots), "requestedSlotsReadable").isFalse();
			requireThat(SessionRequestAccess.requestedResultsFolder(requestedSlots, 1),
				"firstRequestedResultsFolder").isDirectory();
			requireThat(SessionRequestAccess.requestedResultsFolder(requestedSlots, 2), "secondRequestedResultsFolder").
				isDirectory();
		}
	}

	/**
	 * Verifies that a requested session can read its own project while the parent's results folder denies parent and
	 * sibling nested sessions, including credentials created after the sibling results folders were allocated.
	 *
	 * @throws IOException if fixture or configuration I/O fails
	 */
	@Test
	public void childCannotReadParentOrSibling() throws IOException
	{
		FileLocks fileLocks = new FileLocks();
		// Requirement: R-I9
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture parent = fixture(cleanup);
			limits(parent, 2);
			Path requested = SessionRequestAccess.requestedSlotsDirectory(parent.nestedSession());
			Path ownRoot = SessionRequestAccess.requestedResultsFolder(requested, 1);
			Path siblingRoot = SessionRequestAccess.requestedResultsFolder(requested, 2);
			NestedSessionManager manager = new NestedSessionManager(fileLocks, ownRoot, Clock.systemUTC(),
				Yielding.fileReplacer());
			NestedSession childSession = manager.create("harness");
			manager.snapshotProject(childSession);
			Fixture child = new Fixture(parent.userEnvironment(), parent.userHome(), manager, childSession,
				parent.nestedSession(), parent.artifact(), List.of(parent.manager().root()));
			write(siblingRoot.resolve("future/home/login"));

			Limits childLimits = limits(child, 0);

			requireThat(readable(childLimits, childSession.directory().resolve("project")), "ownProject").isTrue();
			requireThat(readable(childLimits, parent.sessionHome()), "parentHome").isFalse();
			requireThat(readable(childLimits, siblingRoot.resolve("future/home/login")), "siblingLogin").isFalse();
		}
	}

	/**
	 * Verifies that a session requested in a slot of its requester's nested session is denied the directories that stand
	 * for the requester's requested sessions with one covering denial, however many groups there are, while its own
	 * project and home remain readable through the sandbox's grants.
	 * <p>
	 * Creates the requested roots through the first group boundary so that the single denial must cover two groups.
	 * The child occupies a separate broker slot: constructing both nested sessions and their command limits lets the same
	 * check require every requested root to be unreadable while the child's own project and home remain readable.
	 *
	 * @throws IOException          if fixture or configuration I/O fails
	 * @throws InterruptedException if the test is interrupted while it takes the slot
	 */
	@Test
	public void childDeniesRequestedResultsAsOnePath() throws IOException, InterruptedException
	{
		FileLocks fileLocks = new FileLocks();
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture parent = fixture(cleanup);
			int sessionRequests = SessionRequestAccess.GROUP_SIZE;
			limits(parent, sessionRequests);
			Path requested = SessionRequestAccess.requestedSlotsDirectory(parent.nestedSession());
			SessionSlots.Slot slot = new SessionSlots(requested, 1, new ProcessHandleLiveness()).acquire(false);
			NestedSessionManager manager = new NestedSessionManager(fileLocks, slot.root(), Clock.systemUTC(),
				Yielding.fileReplacer()).withFixedSlotId(slot.slotId());
			NestedSession childSession = manager.create("harness");
			manager.snapshotProject(childSession);
			Fixture child = new Fixture(parent.userEnvironment(), parent.userHome(), manager, childSession,
				parent.nestedSession(), parent.artifact(), List.of(parent.manager().root()));

			Limits childLimits = limits(child, 0);

			Path roots = SessionRequestAccess.requestedResultsFolders(requested).toRealPath();
			List<Path> covering = new ArrayList<>();
			for (Path denied : realPaths(childLimits.deniedReads()))
			{
				if (denied.startsWith(roots) || roots.startsWith(denied))
					covering.add(denied);
			}
			requireThat(covering.size(), "coveringCount").withContext(childLimits.deniedReads(), "deniedReads").
				isEqualTo(1);
			requireThat(roots.startsWith(covering.getFirst()), "coveringContainsAllRequestedRoots").isTrue();
			for (int ordinal = 1; ordinal <= sessionRequests; ++ordinal)
			{
				Path root = SessionRequestAccess.requestedResultsFolder(requested, ordinal);
				requireThat(readable(childLimits, root), "readable").withContext(root, "root").isFalse();
			}
			// The denied directory holds only the groups of the directories that stand for requested sessions
			try (Stream<Path> entries = Files.list(roots))
			{
				Set<String> groups = new HashSet<>();
				for (int group = 0; group <= sessionRequests / SessionRequestAccess.GROUP_SIZE; ++group)
					groups.add(String.valueOf(group));
				requireThat(entries.map(entry -> entry.getFileName().toString()).collect(Collectors.toSet()),
					"entries").isEqualTo(groups);
			}
			requireThat(readable(childLimits, childSession.directory().resolve("project")), "ownProject").isTrue();
			requireThat(readable(childLimits, childSession.directory().resolve("home")), "ownHome").isTrue();
		}
	}

	/**
	 * Verifies that a session that may request no session still has the nested session's requests and responses
	 * directories and the variables that name them, so that a runner launch that its commands make goes to its runner,
	 * which refuses it, instead of starting a harness inside the session's sandbox; and that no directory for a requested
	 * session exists.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void launchesGoToRunnerWithoutRequests() throws IOException
	{
		// Requirement: R-I9, R-I11
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = fixture(cleanup);
			Limits limits = limits(fixture, 0);
			Path requests = fixture.nestedSession().directory().resolve("requests");
			Path responses = SessionRequestAccess.responsesDirectory(fixture.nestedSession());

			requireThat(requests, "requests").isDirectory();
			requireThat(responses, "responses").isDirectory();
			requireThat(limits.commandEnvironment().get("CAT_SESSION_REQUESTS"), "CAT_SESSION_REQUESTS").
				isEqualTo(requests.toString());
			requireThat(realPaths(limits.writable()), "writable").contains(requests.toRealPath());
			requireThat(readable(limits, responses), "responsesReadable").isTrue();
			Path requestedSlots = SessionRequestAccess.requestedSlotsDirectory(fixture.nestedSession());
			try (Stream<Path> roots = Files.list(requestedSlots))
			{
				requireThat(roots.toList(), "requestedResultsFolders").isEmpty();
			}
		}
	}

	/**
	 * Indicates whether the session's commands may read a file or directory: no denied path covers it, or the sandbox
	 * grants it, as writable or readable, by a path deeper than every denied path that covers it.
	 *
	 * @param limits the limits of the session's commands
	 * @param path   an existing file or directory
	 * @return {@code true} if the commands may read it
	 * @throws IOException if a real path cannot be read
	 */
	private static boolean readable(Limits limits, Path path) throws IOException
	{
		Path real = path.toRealPath();
		int deepestDenial = -1;
		for (Path denied : realPaths(limits.deniedReads()))
		{
			if (real.startsWith(denied))
				deepestDenial = Math.max(deepestDenial, denied.getNameCount());
		}
		if (deepestDenial < 0)
			return true;
		Set<Path> grants = realPaths(limits.writable());
		grants.addAll(realPaths(limits.readable()));
		for (Path grant : grants)
		{
			if (real.startsWith(grant) && grant.getNameCount() > deepestDenial)
				return true;
		}
		return false;
	}

	/**
	 * Indicates whether the session's commands may write a file or directory: a writable path covers it, and no path
	 * that the sandbox keeps read-only covers it as deeply.
	 *
	 * @param limits the limits of the session's commands
	 * @param path   an existing file or directory
	 * @return {@code true} if the commands may write it
	 * @throws IOException if a real path cannot be read
	 */
	private static boolean writable(Limits limits, Path path) throws IOException
	{
		Path real = path.toRealPath();
		int deepestGrant = -1;
		for (Path grant : realPaths(limits.writable()))
		{
			if (real.startsWith(grant))
				deepestGrant = Math.max(deepestGrant, grant.getNameCount());
		}
		if (deepestGrant < 0)
			return false;
		for (Path kept : realPaths(limits.readOnly()))
		{
			if (real.startsWith(kept) && kept.getNameCount() >= deepestGrant)
				return false;
		}
		return true;
	}

	/**
	 * Creates a user with every harness's login and configuration and an installed plugin, and a results folder with
	 * the session's nested session and another nested session.
	 *
	 * @param cleanup removes the fixture's directories
	 * @return the fixture
	 * @throws IOException if the fixture cannot be created
	 */
	private Fixture fixture(TemporaryDirectories cleanup) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope())
		{
			Path temporary = jvm.temporaryDirectory();
			Path root = cleanup.add(Files.createTempDirectory(temporary, "cat-session-command-limits-")).toRealPath();
			Path userHome = Files.createDirectories(root.resolve("user"));
			Path codexHome = Files.createDirectories(root.resolve("codex-home"));
			for (String file : List.of(".claude/.credentials.json", ".claude/settings.json", ".claude/settings.local.json",
				".claude.json", ".codex/auth.json", ".codex/config.toml", ".claude/plugins/cache/example/plugin.json"))
			{
				write(userHome.resolve(file));
			}
			write(codexHome.resolve("auth.json"));
			write(codexHome.resolve("config.toml"));
			Files.createDirectories(userHome.resolve(".npm"));
			Files.createDirectories(userHome.resolve(".m2"));

			Map<String, String> userEnvironment = new HashMap<>();
			userEnvironment.put("PATH", "");
			userEnvironment.put(Platform.current().homeVariable(), userHome.toString());
			userEnvironment.putAll(SessionCommandLimits.homeEnvironment(userHome, Platform.current()));
			userEnvironment.put("CODEX_HOME", codexHome.toString());
			for (String variable : SessionCommandLimits.CREDENTIAL_VARIABLES)
				userEnvironment.put(variable, CREDENTIAL);

			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(),
				root.resolve("results"), Clock.systemUTC(),
				Yielding.fileReplacer());
			NestedSession nestedSession = manager.create("harness");
			// The session's project links to a file outside it, which the session reads and may not write
			Path source = Files.createDirectories(root.resolve("source"));
			Files.writeString(root.resolve("notes.md"), "notes");
			Files.createSymbolicLink(source.resolve("notes.md"), Path.of("../notes.md"));
			manager.copyProject(source, nestedSession);
			manager.snapshotProject(nestedSession);
			Path sessionHome = nestedSession.directory().resolve("home");
			// The logins and configuration that a runner may have put in the nested session's home for its harness
			for (String file : List.of(".claude/.credentials.json", ".claude/settings.json", ".claude.json",
				".codex/auth.json", "auth.json", "config.toml"))
			{
				write(sessionHome.resolve(file));
			}
			NestedSession otherSession = manager.create("harness");
			write(otherSession.directory().resolve("project/notes.txt"));
			Path artifact = Files.createDirectories(root.resolve("artifact"));
			return new Fixture(Map.copyOf(userEnvironment), userHome, manager, nestedSession, otherSession, artifact,
				List.of());
		}
	}

	/**
	 * Writes a placeholder file and the directories above it. TOML files receive an empty document; other files
	 * receive a JSON object.
	 *
	 * @param file the file
	 * @throws IOException if the file cannot be written
	 */
	private static void write(Path file) throws IOException
	{
		Files.createDirectories(file.getParent());
		String content = "{}";
		if (file.getFileName().toString().endsWith(".toml"))
			content = "";
		Files.writeString(file, content);
	}

	/**
	 * Returns the real paths of paths that exist and the normalized absolute paths of the others.
	 *
	 * @param paths the paths
	 * @return the paths, each once
	 * @throws IOException if a real path cannot be read
	 */
	private static Set<Path> realPaths(List<Path> paths) throws IOException
	{
		Set<Path> result = new LinkedHashSet<>();
		for (Path path : paths)
		{
			if (Files.exists(path))
				result.add(path.toRealPath());
			else
				result.add(path.toAbsolutePath().normalize());
		}
		return result;
	}
}
