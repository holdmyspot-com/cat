package com.holdmyspot.cat.common.runner;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static java.nio.file.StandardCopyOption.ATOMIC_MOVE;

import com.holdmyspot.cat.common.BoundedInput;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.runner.policy.RealPaths;
import com.holdmyspot.cat.common.runner.policy.SessionRefusedException;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * What every session that a runner starts reaches beyond the limits of {@link SessionCommandLimits}, the same in
 * every harness. The session's commands may write the nested session's requests directory, and may read, but not write,
 * the nested session's responses directory. The responses directory lies in a directory of its own, the response area,
 * which a harness's sandbox may let the commands write: a sandbox that denies the nested sessions root as a whole shows
 * the commands a directory below it that they may only read when that directory lies in one that they may write. The
 * runner writes nothing through a link in place of the response area or of the responses directory. The commands'
 * environment names the requests directory and the {@code request-session} launcher of the artifact that the nested
 * session uses. The session folders of the requested sessions are built below the nested session's slots directory,
 * which exists before the
 * session starts so that its sandbox denies the session's commands every read below it, the logins of those sessions
 * included. The nested session's broker builds each of those session folders in a {@link SessionSlots slot}, a
 * directory that it creates below the slots directory, named for the part of the session and the slot's number, when a
 * requested session takes it, so the sandbox of each requested session denies the nested sessions of the others.
 * <p>
 * Before the session starts, the slots directory also holds one empty directory for each session that the
 * session may request, numbered from 1. No nested session is built in these directories. Each exists before any
 * requested session starts, and the existence of the first shows that the session may request sessions. They all lie in
 * one directory of their own, which holds nothing else, so that the sandbox of each requested session denies them as
 * one path, however many there are, rather than one path for each group of them.
 * <p>
 * A session that may request no session gets the same access with none of these directories. A runner
 * launcher that its commands run then still hands its launch to the session's runner, instead of starting a harness
 * inside the session, and the runner refuses every such request with {@link #NO_REQUESTS_REASON}. When the request
 * server withheld requests that the session's caller allows, the runner refuses them with a <i>withheld requests
 * reason</i> instead, which says that CAT withheld them and why.
 *
 * @param requests  the nested session's requests directory, where the {@code request-session} launcher writes each
 *                  request
 * @param responses the nested session's responses directory, where the runner answers each request, in the response
 *                  area
 * @param requestedSlots the directory below which the session folders of the requested sessions are built
 * @param launcher  the {@code request-session} launcher of the nested session's artifact
 * @param shell the shell of the session's commands, in whose form the launcher prints the command that waits again
 */
public record SessionRequestAccess(Path requests, Path responses, Path requestedSlots, Path launcher, Shell shell)
{
	/**
	 * A shell that can run the request launcher.
	 */
	public enum Shell
	{
		POSIX,
		POWERSHELL
	}

	/**
	 * The variable that names the requests directory to a session's commands.
	 */
	public static final String REQUESTS_VARIABLE = "CAT_SESSION_REQUESTS";
	/**
	 * The variable that names the {@code request-session} launcher to a session's commands.
	 */
	public static final String LAUNCHER_VARIABLE = "CAT_REQUEST_SESSION";
	/**
	 * The variable that tells a session which shell form to use for the request wait command.
	 */
	public static final String SHELL_VARIABLE = "CAT_REQUEST_SESSION_SHELL";
	/**
	 * The name of the launcher that requests a session, without the extension that it has on Windows.
	 */
	public static final String LAUNCHER = "request-session";
	/**
	 * The start of each reason with which a runner refuses a request because its nested session allows no further
	 * session.
	 */
	private static final String NO_FURTHER_SESSIONS = "this nested session allows no further sessions";
	/**
	 * The reason with which a runner refuses each request of a session that may request no session, which names the
	 * options of the nested session's caller that would allow it.
	 */
	public static final String NO_REQUESTS_REASON = NO_FURTHER_SESSIONS + ". Its caller allows them " +
		"with --session-requests <count>, and lets a requested session's commands start sessions too with " +
		"--request-depth <levels>";
	/**
	 * The start of the reason with which a runner refuses each request of a session from which the request server
	 * withheld the session requests that its caller allows. What the server's check found follows it.
	 */
	private static final String WITHHELD_REQUESTS = NO_FURTHER_SESSIONS + ": CAT withheld the session requests that " +
		"its caller allows with --session-requests. A Codex session that this nested session requested would run " +
		"programs outside its caller's sandbox, and the check of those programs for its caller failed: ";

	/**
	 * The file in a nested session's responses directory in which the runner states how many sessions the nested session
	 * allows, how many it has accepted and how many levels below its requested sessions may request sessions in turn:
	 * {@code {"format_version": 1, "requests_allowed": <n>, "requests_used": <n>, "depth_remaining": <n>,
	 * "runner_version": "<build>", "withheld_requests_reason": "<reason>"}}. The runner rewrites it whenever it accepts
	 * a request, so that a command can tell, before it changes anything, whether the nested session allows any further
	 * session, and why not. It leaves out {@code runner_version} when its artifact states no build, and
	 * {@code withheld_requests_reason} unless the request server withheld the session's requests, in which case the
	 * value is the reason with which the runner refuses them.
	 */
	public static final String LIMITS_FILE = "limits.json";
	/**
	 * How many of the directories that stand for the sessions that a session may request share a group directory of the
	 * slots directory.
	 */
	public static final int GROUP_SIZE = 100;
	/**
	 * The directory, in the slots directory, that holds the directories that stand for the sessions that a
	 * session may request.
	 */
	private static final String REQUESTED_RESULTS_FOLDERS = "allowed";
	/**
	 * The slots directory in a nested session's directory. The name is short because the paths of each requested
	 * session's nested session, which every path of its home and project starts with, recur many times in what its
	 * harness sends the model.
	 */
	static final String REQUESTED_SLOTS = "slots";
	/**
	 * The directory, in a nested session's directory, that holds the responses directory.
	 */
	static final String RESPONSE_AREA = "response-area";
	/**
	 * The field of a {@link #LIMITS_FILE} in which the runner states its build.
	 */
	public static final String RUNNER_VERSION_FIELD = "runner_version";
	/**
	 * The field of a {@link #LIMITS_FILE} in which the runner states why the request server withheld the session's
	 * requests.
	 */
	static final String WITHHELD_REQUESTS_REASON_FIELD = "withheld_requests_reason";
	/**
	 * The most bytes of a {@link #LIMITS_FILE} that a reader reads. A withheld requests reason holds at most two paths,
	 * each of at most 98,301 bytes of UTF-8, which JSON at most doubles by escaping a Windows path's separators, so a
	 * larger file is not one that a runner wrote.
	 */
	private static final int MAXIMUM_LIMITS_BYTES = 524_288;

	/**
	 * Returns the reason with which a runner refuses each request after it accepted all that its options allow, which
	 * names the option of the nested session's caller that would allow more.
	 *
	 * @param sessionRequests how many sessions the nested session allows
	 * @return the reason
	 */
	public static String limitReason(int sessionRequests)
	{
		return NO_FURTHER_SESSIONS + ": it has requested all " + sessionRequests + " that its " +
			"caller's --session-requests allows. Its caller allows more with a larger --session-requests";
	}

	/**
	 * Returns the reason with which a runner refuses each request of a session from which the request server withheld
	 * the session requests that its caller allows, because the server did not accept what a Codex session requested by
	 * that session would run outside the caller's sandbox.
	 *
	 * @param cause what the server's check found and, when the check states it, what the user does to fix it, without a
	 *              final period
	 * @return the reason, without a final period
	 * @throws NullPointerException     if {@code cause} is null
	 * @throws IllegalArgumentException if {@code cause} is blank
	 */
	static String withheldRequestsReason(String cause)
	{
		requireThat(cause, "cause").isNotBlank();
		return WITHHELD_REQUESTS + cause;
	}

	/**
	 * Indicates whether a runner's reason says that its nested session may request no session at all.
	 *
	 * @param reason the runner's reason
	 * @return {@code true} if the reason is {@link #NO_REQUESTS_REASON} or a withheld requests reason
	 * @throws NullPointerException if {@code reason} is null
	 */
	public static boolean isNoRequestsReason(String reason)
	{
		requireThat(reason, "reason").isNotNull();
		return reason.equals(NO_REQUESTS_REASON) || reason.startsWith(WITHHELD_REQUESTS);
	}

	/**
	 * Returns the message with which a CAT command that starts sessions refuses to start one inside a nested session
	 * that allows no further session.
	 *
	 * @param command names the command, such as {@code "The prompt optimizer"}
	 * @param reason  the reason of the nested session's runner, {@link #NO_REQUESTS_REASON}, a withheld requests reason
	 *                or {@link #limitReason(int)}
	 * @return the message, which holds {@code reason}
	 * @throws NullPointerException if {@code command} or {@code reason} are null
	 */
	public static String refusalMessage(String command, String reason)
	{
		requireThat(command, "command").isNotNull();
		requireThat(reason, "reason").isNotNull();
		return command + " refuses to start a session: " + reason + ".";
	}

	/**
	 * Returns the message with which a CAT command that starts sessions refuses to run inside a nested session whose
	 * runner is on another build than the copy of CAT that runs the command. The copy differs from the runner's build
	 * when a runner resumed the nested session, which keeps the copy that its start installed, or when the copy is a
	 * candidate that {@code --install-cat} installed. The message names the action for each cause and says what the
	 * command can still do: a command that starts a campaign runs in a new nested session, but a campaign belongs to the
	 * session that started it, so a command that advances one cannot run there.
	 *
	 * @param command         names the command, such as {@code "The prompt optimizer"}
	 * @param ownVersion      the full plugin version of the copy of CAT that runs the command
	 * @param runnerVersion   the full plugin version that the nested session's runner states
	 * @param startsCampaign  {@code true} if the command starts a campaign, {@code false} if it advances a campaign that
	 *   this session started
	 * @return the message, which names both builds, the action for each cause and what the command can still do
	 * @throws NullPointerException if {@code command}, {@code ownVersion} or {@code runnerVersion} is null
	 */
	public static String buildRefusalMessage(String command, String ownVersion, String runnerVersion,
		boolean startsCampaign)
	{
		requireThat(command, "command").isNotNull();
		requireThat(ownVersion, "ownVersion").isNotNull();
		requireThat(runnerVersion, "runnerVersion").isNotNull();
		String ending;
		if (startsCampaign)
			ending = " Run the command in the new nested session.";
		else
		{
			ending = " A campaign belongs to the session that started it, so a new nested session cannot continue it or " +
				"start a second campaign for its target, and can start a campaign for another target. The stop command " +
				"is not refused here and ends this campaign.";
		}
		return command + " refuses to run: it runs from CAT build " + ownVersion + ", but the runner that " +
			"serves this nested session runs CAT build " + runnerVersion + ". The builds differ when a runner resumed " +
			"this nested session, which keeps the copy of CAT that its start installed and which an update does not " +
			"replace, or when the copy is a candidate that --install-cat installed. If a runner resumed the nested " +
			"session, start a new nested session, which installs the runner's build. If the copy is a candidate, " +
			"start the nested session without --install-cat, because a new nested session that --install-cat starts " +
			"installs the candidate again and is refused the same way." + ending + " Nothing was started or changed.";
	}

	/**
	 * Indicates whether a runner refused a request because its nested session allows no further session.
	 *
	 * @param reason the runner's reason
	 * @return {@code true} if {@link #isNoRequestsReason(String)} accepts the reason or it is
	 *   {@link #limitReason(int)}
	 * @throws NullPointerException if {@code reason} is null
	 */
	public static boolean isRequestLimit(String reason)
	{
		requireThat(reason, "reason").isNotNull();
		return reason.startsWith(NO_FURTHER_SESSIONS);
	}

	/**
	 * Returns why the nested session whose requests directory a session's environment names would refuse a further
	 * session request, as its runner's {@link #LIMITS_FILE} states.
	 *
	 * @param requests the nested session's requests directory
	 * @return if the nested session allows no session, the withheld requests reason that the runner states, or
	 *   {@link #NO_REQUESTS_REASON} if it states none; {@link #limitReason(int)} if the nested session has accepted all
	 *   that it allows; or empty if it allows more or its runner has not stated its limits
	 * @throws NullPointerException if {@code requests} is null
	 * @throws IOException          if the limits cannot be read or are malformed
	 */
	public static Optional<String> furtherRequestRefusal(Path requests) throws IOException
	{
		requireThat(requests, "requests").isNotNull();
		Optional<JsonNode> read = readLimits(requests);
		if (read.isEmpty())
			return Optional.empty();
		JsonNode limits = read.get();
		int allowed = limits.path("requests_allowed").intValue();
		if (allowed == 0)
			return Optional.of(limits.path(WITHHELD_REQUESTS_REASON_FIELD).asString(NO_REQUESTS_REASON));
		if (limits.path("requests_used").intValue() >= allowed)
			return Optional.of(limitReason(allowed));
		return Optional.empty();
	}

	/**
	 * Reads the {@link #LIMITS_FILE} of the nested session whose requests directory a session's environment names.
	 *
	 * @param requests the nested session's requests directory
	 * @return the file's content, or empty if the runner has not stated its limits
	 * @throws IOException if the limits cannot be read or are malformed
	 */
	private static Optional<JsonNode> readLimits(Path requests) throws IOException
	{
		Path file = responsesDirectory(requests).resolve(LIMITS_FILE);
		JsonNode limits;
		try
		{
			limits = JsonMapper.builder().build().readTree(BoundedInput.readUtf8(file, MAXIMUM_LIMITS_BYTES,
				"session request limits"));
		}
		catch (NoSuchFileException _)
		{
			return Optional.empty();
		}
		catch (JacksonException e)
		{
			throw new IOException("The nested session's session request limits are malformed: " + file, e);
		}
		JsonNode withheld = limits.path(WITHHELD_REQUESTS_REASON_FIELD);
		if (limits.path("format_version").asInt(0) != 1 || !limits.path("requests_allowed").isInt() ||
			!limits.path("requests_used").isInt() || !(withheld.isMissingNode() || withheld.isString()))
			throw new IOException("The nested session's session request limits are malformed: " + file);
		return Optional.of(limits);
	}

	/**
	 * Returns the build of the runner that serves the nested session whose requests directory a session's environment
	 * names, as the runner's {@link #LIMITS_FILE} states it.
	 *
	 * @param requests the nested session's requests directory
	 * @return the full plugin version that the runner's artifact states, or empty if the runner has not stated its limits
	 *   or states no build
	 * @throws NullPointerException if {@code requests} is null
	 * @throws IOException          if the limits cannot be read or are malformed
	 */
	public static Optional<String> runnerVersion(Path requests) throws IOException
	{
		requireThat(requests, "requests").isNotNull();
		return readLimits(requests).map(limits -> limits.path(RUNNER_VERSION_FIELD)).
			filter(JsonNode::isString).map(JsonNode::stringValue);
	}

	/**
	 * Creates the access.
	 *
	 * @param requests  the nested session's requests directory, where the {@code request-session} launcher writes each
	 *                  request
	 * @param responses the nested session's responses directory, where the runner answers each request
	 * @param requestedSlots the directory below which the session folders of the requested sessions are built
	 * @param launcher  the {@code request-session} launcher of the nested session's artifact
	 * @param shell the shell of the session's commands, in whose form the launcher prints the command that waits again
	 * @throws NullPointerException if any of the arguments are null
	 */
	public SessionRequestAccess
	{
		requireThat(requests, "requests").isNotNull();
		requireThat(responses, "responses").isNotNull();
		requireThat(requestedSlots, "requestedSlots").isNotNull();
		requireThat(launcher, "launcher").isNotNull();
		requireThat(shell, "shell").isNotNull();
	}

	/**
	 * Returns the requests directory of a nested session, which exists once a runner has given the nested session's
	 * harness session its access.
	 *
	 * @param nestedSession the nested session
	 * @return the directory
	 * @throws NullPointerException if {@code nestedSession} is null
	 */
	public static Path requestsDirectory(NestedSession nestedSession)
	{
		requireThat(nestedSession, "nestedSession").isNotNull();
		return nestedSession.directory().resolve("requests");
	}

	/**
	 * Returns the responses directory of a nested session, which exists once a runner has given the nested session's
	 * harness session its access.
	 *
	 * @param nestedSession the nested session
	 * @return the directory
	 * @throws NullPointerException if {@code nestedSession} is null
	 */
	public static Path responsesDirectory(NestedSession nestedSession)
	{
		requireThat(nestedSession, "nestedSession").isNotNull();
		return nestedSession.directory().toAbsolutePath().resolve(RESPONSE_AREA).resolve(RequestServer.RESPONSES);
	}

	/**
	 * Returns the directory in which the request server puts the responses to the requests of a requests directory, one
	 * directory for each request. For the requests directory of a nested session it lies in the response area beside
	 * that directory. For any other requests directory it lies beside it.
	 *
	 * @param requests the requests directory
	 * @return the absolute path of the {@code responses} directory
	 */
	static Path responsesDirectory(Path requests)
	{
		assert requests != null;
		Path inArea = requests.toAbsolutePath().resolveSibling(RESPONSE_AREA).resolve(RequestServer.RESPONSES);
		if (Files.isDirectory(inArea, NOFOLLOW_LINKS))
			return inArea;
		return requests.toAbsolutePath().resolveSibling(RequestServer.RESPONSES);
	}

	/**
	 * Returns the directory below which the session folders of the sessions that a nested session's session requests are
	 * built, which exists once a runner has given the nested session's harness session its access.
	 *
	 * @param nestedSession the nested session
	 * @return the directory
	 * @throws NullPointerException if {@code nestedSession} is null
	 */
	public static Path requestedSlotsDirectory(NestedSession nestedSession)
	{
		requireThat(nestedSession, "nestedSession").isNotNull();
		return nestedSession.directory().resolve(REQUESTED_SLOTS);
	}

	/**
	 * Returns the empty directory that stands for one session that the nested session's harness session may request. The
	 * requested session does not run there: the nested session's broker builds its nested session in a slot.
	 *
	 * @param ordinal the session's place among the sessions that the nested session's harness session may request, from 1
	 * @return the directory
	 * @throws IllegalArgumentException if {@code ordinal} is not positive
	 */
	public Path requestedResultsFolder(int ordinal)
	{
		return requestedResultsFolder(requestedSlots, ordinal);
	}

	/**
	 * Returns the directory that holds the directories that stand for the sessions that a nested session's harness
	 * session may request, and nothing else. No requested session runs below it.
	 *
	 * @param requestedSlots the nested session's slots directory
	 * @return the directory
	 * @throws NullPointerException if {@code requestedSlots} is null
	 */
	public static Path requestedResultsFolders(Path requestedSlots)
	{
		requireThat(requestedSlots, "requestedSlots").isNotNull();
		return requestedSlots.resolve(REQUESTED_RESULTS_FOLDERS);
	}

	/**
	 * Returns the empty directory that stands for one session that a nested session's harness session may request, which
	 * lies in the directory of the {@link #GROUP_SIZE} directories that include it, named by how many whole groups
	 * precede that one, in {@link #requestedResultsFolders(Path)}. The requested session does not run there: the nested
	 * session's broker builds its nested session in a slot.
	 *
	 * @param requestedSlots the nested session's slots directory
	 * @param ordinal        the session's place among the sessions that the nested session's harness session may request,
	 *                       from 1
	 * @return the directory
	 * @throws NullPointerException     if {@code requestedSlots} is null
	 * @throws IllegalArgumentException if {@code ordinal} is not positive
	 */
	public static Path requestedResultsFolder(Path requestedSlots, int ordinal)
	{
		requireThat(requestedSlots, "requestedSlots").isNotNull();
		requireThat(ordinal, "ordinal").isPositive();
		return requestedResultsFolders(requestedSlots).resolve(String.valueOf(ordinal / GROUP_SIZE)).
			resolve(String.valueOf(ordinal));
	}

	/**
	 * Returns the response area, the directory that holds the responses directory and that a harness's sandbox may, on
	 * Linux, let the session's commands write.
	 *
	 * @return the directory
	 */
	public Path responseArea()
	{
		return responses.getParent();
	}

	/**
	 * Indicates whether the session may request a session, which is whether the nested session holds the directory that
	 * stands for a first requested session.
	 *
	 * @return {@code true} if the session may request at least one session
	 */
	public boolean allowsRequests()
	{
		return Files.isDirectory(requestedResultsFolder(1));
	}

	/**
	 * Returns the access of a nested session's harness session, creating the nested session's requests, responses and
	 * slots directories. A runner calls this before it decides what the session may read, so that its sandbox covers all
	 * three directories.
	 *
	 * @param nestedSession   the nested session
	 * @param artifact        the harness artifact that the nested session uses, whose {@code bin} directory holds the
	 *                        launcher
	 * @param sessionRequests how many sessions the session may request, which is the number of directories that
	 *                        stand for a requested session that this creates
	 * @param platform        the platform that the session runs on, which decides the launcher's file name
	 * @param shell           the shell of the session's commands, in whose form the launcher prints the command that
	 *                        waits again
	 * @return the access, which is never empty
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code sessionRequests} is negative
	 * @throws SessionRefusedException  if a link or a file lies where the response area or a responses directory belongs,
	 *                                  or the nested session holds a responses directory both in the response area and
	 *                                  beside its requests directory
	 * @throws IOException              if a directory cannot be created or moved
	 */
	public static Optional<SessionRequestAccess> allowing(NestedSession nestedSession, Path artifact, int sessionRequests,
		Platform platform, Shell shell) throws IOException
	{
		requireThat(nestedSession, "nestedSession").isNotNull();
		requireThat(artifact, "artifact").isNotNull();
		requireThat(sessionRequests, "sessionRequests").isNotNegative();
		requireThat(platform, "platform").isNotNull();
		requireThat(shell, "shell").isNotNull();
		Path requests = Files.createDirectories(requestsDirectory(nestedSession));
		Path responses = createResponsesDirectory(nestedSession);
		Path requestedSlots = Files.createDirectories(requestedSlotsDirectory(nestedSession));
		for (int ordinal = 1; ordinal <= sessionRequests; ++ordinal)
			Files.createDirectories(requestedResultsFolder(requestedSlots, ordinal));
		return Optional.of(new SessionRequestAccess(requests, responses, requestedSlots, launcher(artifact, platform),
			shell));
	}

	/**
	 * Creates a nested session's responses directory, moving one that lies beside its requests directory into the
	 * response area first. A harness session of the nested session may have been able to write these places, so nothing
	 * that lies there is followed.
	 *
	 * @param nestedSession the nested session
	 * @return the directory
	 * @throws SessionRefusedException if a link or a file lies where the response area or a responses directory belongs,
	 *                                 or the nested session holds a responses directory in both places
	 * @throws IOException             if a directory cannot be created or moved
	 */
	private static Path createResponsesDirectory(NestedSession nestedSession) throws IOException
	{
		Path responses = responsesDirectory(nestedSession);
		Path area = responses.getParent();
		Path besideRequests = nestedSession.directory().toAbsolutePath().resolve(RequestServer.RESPONSES);
		requireDirectoryOrNothing(area);
		requireDirectoryOrNothing(responses);
		requireDirectoryOrNothing(besideRequests);
		if (Files.exists(besideRequests, NOFOLLOW_LINKS))
		{
			if (Files.exists(responses, NOFOLLOW_LINKS))
			{
				throw new SessionRefusedException("CAT keeps the responses of a nested session in " + responses +
					", and this nested session holds a second responses folder. Remove one of the two folders: " +
					besideRequests);
			}
			Files.createDirectories(area);
			Files.move(besideRequests, responses, ATOMIC_MOVE);
		}
		return Files.createDirectories(responses);
	}

	/**
	 * Refuses a link or a file that lies where a directory of a nested session's responses belongs.
	 *
	 * @param directory the path of that directory
	 * @throws SessionRefusedException if something other than a directory lies there
	 * @throws IOException             if the attributes of what lies there cannot be read
	 */
	private static void requireDirectoryOrNothing(Path directory) throws IOException
	{
		if (RealPaths.isLink(directory) ||
			Files.exists(directory, NOFOLLOW_LINKS) && !Files.isDirectory(directory, NOFOLLOW_LINKS))
		{
			throw new SessionRefusedException("CAT follows no link and takes no file where it keeps the responses of a " +
				"nested session, so it starts no harness session there. Remove it: " + directory);
		}
	}

	/**
	 * Returns the {@code request-session} launcher of an artifact.
	 *
	 * @param artifact the harness artifact
	 * @param platform the platform that the launcher runs on; on Windows, the launcher is the batch file
	 * @return the launcher's absolute path
	 * @throws NullPointerException if any of the arguments are null
	 */
	public static Path launcher(Path artifact, Platform platform)
	{
		requireThat(artifact, "artifact").isNotNull();
		requireThat(platform, "platform").isNotNull();
		String name = LAUNCHER;
		if (platform.isWindows())
			name += ".cmd";
		return artifact.toAbsolutePath().normalize().resolve("bin").resolve(name);
	}

	/**
	 * Returns the runner launchers beside the request launcher. Inside a nested session, each one requests a session of
	 * its harness as the request launcher does.
	 *
	 * @return the {@code claude-runner} and {@code codex-runner} launchers, in that order, as batch files when the
	 *   request launcher is one
	 */
	public List<Path> runners()
	{
		String suffix = "";
		if (launcher.getFileName().toString().endsWith(".cmd"))
			suffix = ".cmd";
		return List.of(launcher.resolveSibling("claude-runner" + suffix), launcher.resolveSibling("codex-runner" + suffix));
	}

	/**
	 * Returns the variables that tell a session's commands where requests go and which launcher makes one.
	 *
	 * @return each variable's name mapped to its value
	 */
	public Map<String, String> environment()
	{
		return Map.of(REQUESTS_VARIABLE, requests.toString(), LAUNCHER_VARIABLE, launcher.toString(),
			SHELL_VARIABLE, shell.name());
	}
}
