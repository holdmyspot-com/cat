package com.holdmyspot.cat.common;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.workspace.GitWorktreeRegistrar;
import com.holdmyspot.cat.common.secrets.SessionDirectoryAccess;
import com.holdmyspot.cat.common.secrets.SessionDirectorySecrets;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryNotEmptyException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.SortedMap;
import java.util.StringJoiner;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The CAT session directory of one harness session, {@code .cat/sessions/<session-id>/} in the session's project, which
 * holds the files that CAT writes for the session. Its {@code temp/} directory is the session's {@code CAT_TEMP}.
 * <p>
 * This class is the only code that names the directory that holds the CAT session directories or builds a CAT session
 * directory's path. Its first use creates
 * the directory, {@code temp/} and the marker {@code session.json}, which records the harness, the harness's
 * configuration directory, the creation time in UTC and where that configuration directory keeps the session's
 * transcript. A later use keeps the marker. The sweep removes the directories of sessions that their harness no longer
 * keeps.
 * <p>
 * A session that runs in a sandbox can put a link in the place of any file or folder below its project. This class
 * creates the directory, writes its files and deletes what it removes below the project through {@link LinkFreeFolder},
 * which writes and deletes through no such link.
 * <p>
 * The session's prompt-optimizer campaigns live in {@code optimizer/<campaign-id>/}, and the session folders of
 * the nested sessions that they start live below {@code optimizer-nested-sessions/}.
 */
public final class SessionDirectory
{
	static
	{
		SessionDirectorySecrets.setSessionDirectoryAccess(new SessionDirectoryAccess()
		{
			@Override
			public SessionDirectory open(Path projectRoot, String sessionId, SessionHarness harness,
				Path configurationDirectory, Instant now, JsonMapper json, Waiting waiting, SessionIgnore.GitQueries git)
				throws IOException
			{
				return SessionDirectory.open(projectRoot, sessionId, harness, configurationDirectory, now, json, waiting,
					git);
			}

			@Override
			public SessionDirectory open(Path projectRoot, String sessionId, SessionHarness harness,
				Path configurationDirectory, Instant now, JsonMapper json, Waiting waiting, SessionIgnore.GitQueries git,
				Consumer<Path> afterMarkerCreate) throws IOException
			{
				return SessionDirectory.open(projectRoot, sessionId, harness, configurationDirectory, now, json, waiting,
					git, afterMarkerCreate);
			}

			@Override
			public void writeRulesFile(SessionDirectory session, String rules, Runnable afterCheck, Runnable afterCreate)
				throws IOException
			{
				session.writeRulesFile(rules, afterCheck, afterCreate);
			}
		});
	}

	/**
	 * The directory, relative to a project, that holds the CAT session directories. Code that excludes them from a copy,
	 * a listing or a Git operation takes the directory from this constant.
	 */
	public static final String ROOT = ".cat/sessions";
	/**
	 * The stand-in that a rule text writes for the session's ID, which {@link #insertSessionId(String)} replaces.
	 */
	public static final String SESSION_ID_DIRECTIVE = "<!-- cat:session-id -->";
	/**
	 * How long a session directory is kept, from its marker's creation time, before the sweep may remove it.
	 */
	public static final Duration RETENTION = Duration.ofHours(24);
	private static final String MARKER = "session.json";
	private static final String TEMP = "temp";
	/**
	 * The name of the folder, in a CAT session directory, that holds the copies of the rules that the session's rules
	 * send an agent to lazy load.
	 */
	private static final String RULE_COPIES = "rule-copies";
	/**
	 * The name of the directory, in a CAT session directory, that holds the session's prompt-optimizer campaigns.
	 */
	public static final String CAMPAIGNS = "optimizer";
	/**
	 * The folder, relative to a harness's configuration directory, that holds a folder for each of the harness's
	 * sessions in which the session's commands create the files of their sandbox probes: the folder of CAT's plugin
	 * data, which the harness's sandbox keeps its commands from writing.
	 */
	public static final Path SANDBOX_PROBES = Path.of("plugins", "data", "cat-cat", "sandbox-probes");
	private static final Pattern AGENT_ID = Pattern.compile("[A-Za-z0-9-]+");
	/**
	 * The name of the directory, beside the CAT session directories, that holds the project's tuning store.
	 */
	private static final String TUNING_STORE = "calibration";
	private final Path projectRoot;
	private final Path directory;
	private final String sessionId;
	private final JsonMapper json;
	/**
	 * How a write waits between its attempts to replace a file that another process holds open, and how the removal of a
	 * worktree waits.
	 */
	private final Waiting waiting;
	private final LinkFreeFolder files;
	private final Optional<SessionIgnore.IgnoreNotice> ignoreNotice;
	/**
	 * The message of each refusal to write through a link that stopped a write whose failure the caller reports only on
	 * standard error. {@link #linkNotice()} shows them to the user.
	 */
	private final Set<String> refusals = new LinkedHashSet<>();

	/**
	 * Creates a CAT session directory value.
	 *
	 * @param projectRoot the session's project, absolute and normalized
	 * @param directory the session's directory
	 * @param sessionId the session's ID
	 * @param json the JSON mapper that reads markers
	 * @param waiting how an operation waits between its attempts
	 * @param files the access that writes and deletes the directory's files
	 * @param ignoreNotice the notice for the user about the project's {@code .gitignore}, if opening the directory
	 *   changed it or failed to
	 */
	private SessionDirectory(Path projectRoot, Path directory, String sessionId, JsonMapper json, Waiting waiting,
		LinkFreeFolder files, Optional<SessionIgnore.IgnoreNotice> ignoreNotice)
	{
		this.projectRoot = projectRoot;
		this.directory = directory;
		this.sessionId = sessionId;
		this.json = json;
		this.waiting = waiting;
		this.files = files;
		this.ignoreNotice = ignoreNotice;
	}

	/**
	 * Returns a session's CAT session directory, creating the directory, its {@code temp/} directory and its marker when
	 * they are missing. The marker is created as {@link LinkFreeFolder#createIfMissing(Path, byte[])} describes: only its
	 * owner may read or write it on a POSIX file system, concurrent first uses leave one complete marker, and an existing
	 * marker is not overwritten, except that first uses at the same moment may replace each other's.
	 * <p>
	 * A link where the directory, {@code temp/} or the marker belongs is removed, and {@link #linkNotice()} names it.
	 * A call that removes a link and then fails names the link in the failure's message.
	 * <p>
	 * When this call creates the directory, it also adds the CAT session directories to the project's
	 * {@code .gitignore} through {@link SessionIgnore#ensure(Path, FileReplacer)}, and {@link #ignoreNotice()}
	 * returns what the user must be told about that.
	 *
	 * @param projectRoot the session's project
	 * @param sessionId the harness's session ID, a UUID in canonical form
	 * @param harness the harness whose session owns the directory
	 * @param configurationDirectory the harness's configuration directory
	 * @param now the current time, which a new marker records
	 * @param json the JSON mapper that writes and reads markers
	 * @param waiting how a write waits between its attempts to replace a file that another process holds open
	 * @return the CAT session directory
	 * @throws NullPointerException         if any argument is null
	 * @throws IOException                  if {@code sessionId} is not a UUID in canonical form, or if the directory or
	 *                                      marker cannot be created
	 * @throws LinkedSessionFolderException if {@code .cat} or {@code .cat/sessions} are links
	 */
	public static SessionDirectory open(Path projectRoot, String sessionId, SessionHarness harness,
		Path configurationDirectory, Instant now, JsonMapper json, Waiting waiting) throws IOException
	{
		return open(projectRoot, sessionId, harness, configurationDirectory, now, json, waiting,
			SessionIgnore.GIT_PROCESS);
	}

	/**
	 * Returns a session's CAT session directory, as
	 * {@link #open(Path, String, SessionHarness, Path, Instant, JsonMapper, Waiting)} does, deciding whether to add the
	 * CAT session directories to the project's {@code .gitignore} from the answers that a given Git gives.
	 *
	 * @param projectRoot            the session's project
	 * @param sessionId              the harness's session ID, a UUID in canonical form
	 * @param harness                the harness whose session owns the directory
	 * @param configurationDirectory the harness's configuration directory
	 * @param now                    the current time, which a new marker records
	 * @param json                   the JSON mapper that writes and reads markers
	 * @param waiting                how a write waits between its attempts to replace a file that another process holds
	 *                               open
	 * @param git                    answers what Git ignores in the project, asked only when this call creates the
	 *                               directory
	 * @return the CAT session directory
	 * @throws NullPointerException         if any argument is null
	 * @throws IOException                  if {@code sessionId} is not a UUID in canonical form, or if the directory or
	 *                                      marker cannot be created
	 * @throws LinkedSessionFolderException if {@code .cat} or {@code .cat/sessions} are links
	 */
	static SessionDirectory open(Path projectRoot, String sessionId, SessionHarness harness,
		Path configurationDirectory, Instant now, JsonMapper json, Waiting waiting, SessionIgnore.GitQueries git)
		throws IOException
	{
		return open(projectRoot, sessionId, harness, configurationDirectory, now, json, waiting, git, _ -> {});
	}

	/**
	 * Returns a session's CAT session directory, as
	 * {@link #open(Path, String, SessionHarness, Path, Instant, JsonMapper, Waiting, SessionIgnore.GitQueries)} does,
	 * running an action after it creates the empty marker.
	 *
	 * @param projectRoot            the session's project
	 * @param sessionId              the harness's session ID, a UUID in canonical form
	 * @param harness                the harness whose session owns the directory
	 * @param configurationDirectory the harness's configuration directory
	 * @param now                    the current time, which a new marker records
	 * @param json                   the JSON mapper that writes and reads markers
	 * @param waiting                how a write waits between its attempts to replace a file that another process holds
	 *                               open
	 * @param git                    answers what Git ignores in the project, asked only when this call creates the
	 *                               directory
	 * @param afterMarkerCreate      receives the path of the empty marker that was created
	 * @return the CAT session directory
	 * @throws NullPointerException         if any argument is null
	 * @throws IOException                  if {@code sessionId} is not a UUID in canonical form, or if the directory or
	 *                                      marker cannot be created
	 * @throws LinkedSessionFolderException if {@code .cat} or {@code .cat/sessions} are links
	 */
	static SessionDirectory open(Path projectRoot, String sessionId, SessionHarness harness,
		Path configurationDirectory, Instant now, JsonMapper json, Waiting waiting, SessionIgnore.GitQueries git,
		Consumer<Path> afterMarkerCreate) throws IOException
	{
		requireThat(projectRoot, "projectRoot").isNotNull();
		requireThat(sessionId, "sessionId").isNotNull();
		requireThat(harness, "harness").isNotNull();
		requireThat(configurationDirectory, "configurationDirectory").isNotNull();
		requireThat(now, "now").isNotNull();
		requireThat(json, "json").isNotNull();
		requireThat(waiting, "waiting").isNotNull();
		requireThat(git, "git").isNotNull();
		requireThat(afterMarkerCreate, "afterMarkerCreate").isNotNull();
		if (!isSessionId(sessionId))
			throw new IOException("The session ID is not a UUID in canonical form: " + sessionId);
		Path project = projectRoot.toAbsolutePath().normalize();
		Path directory = root(project).resolve(sessionId);
		boolean created = Files.notExists(directory, LinkOption.NOFOLLOW_LINKS);
		LinkFreeFolder files = new LinkFreeFolder(project, waiting);
		try
		{
			files.createFolder(directory.resolve(TEMP));
			files.createIfMissing(directory.resolve(MARKER),
				json.writeValueAsBytes(markerContent(sessionId, harness, configurationDirectory, now)), afterMarkerCreate,
				_ -> {});
		}
		catch (IOException e)
		{
			// The caller receives no session to ask for the removed links, so the failure names them
			throw withLinkNotice(e, files);
		}
		Optional<SessionIgnore.IgnoreNotice> ignoreNotice;
		if (created)
			ignoreNotice = SessionIgnore.ensure(project, git, FileReplacer.retrying(waiting));
		else
			ignoreNotice = Optional.empty();
		return new SessionDirectory(project, directory, sessionId, json, waiting, files, ignoreNotice);
	}

	/**
	 * Returns the failure of an open, naming in its message the links that the open removed before it failed.
	 *
	 * @param failure why the open failed
	 * @param files   the access that removed the links
	 * @return {@code failure} if no link was removed, and otherwise a failure that keeps {@code failure} as its cause
	 *   and stays a {@link LinkRefusedException} if {@code failure} is one
	 */
	private static IOException withLinkNotice(IOException failure, LinkFreeFolder files)
	{
		Optional<String> notice = linkNotice(files);
		if (notice.isEmpty())
			return failure;
		if (failure instanceof LinkRefusedException)
			return new LinkRefusedException(failure.getMessage() + "\n" + notice.get(), failure);
		// A file system's failure message can be a path alone, and an interrupted write's is null, so its type is named
		return new IOException(failure + "\n" + notice.get(), failure);
	}

	/**
	 * Returns a session's CAT session directory without creating anything: no directory, no marker and no entry in
	 * the project's {@code .gitignore}. The value names the paths that {@link #open open} would create, so a command
	 * that is refused leaves the project as it found it. Its {@link #ignoreNotice()} is empty.
	 *
	 * @param projectRoot the session's project
	 * @param sessionId the harness's session ID, a UUID in canonical form
	 * @param json the JSON mapper that reads markers
	 * @param waiting how a write waits between its attempts to replace a file that another process holds open
	 * @return the CAT session directory, which may not exist
	 * @throws NullPointerException if any argument is null
	 * @throws IOException if {@code sessionId} is not a UUID in canonical form
	 */
	public static SessionDirectory resolve(Path projectRoot, String sessionId, JsonMapper json, Waiting waiting)
		throws IOException
	{
		requireThat(projectRoot, "projectRoot").isNotNull();
		requireThat(sessionId, "sessionId").isNotNull();
		requireThat(json, "json").isNotNull();
		requireThat(waiting, "waiting").isNotNull();
		if (!isSessionId(sessionId))
			throw new IOException("The session ID is not a UUID in canonical form: " + sessionId);
		Path project = projectRoot.toAbsolutePath().normalize();
		return new SessionDirectory(project, root(project).resolve(sessionId), sessionId, json, waiting,
			new LinkFreeFolder(project, waiting), Optional.empty());
	}

	/**
	 * Returns the directory that holds the CAT session directories of a project.
	 *
	 * @param projectRoot the project
	 * @return the absolute, normalized directory
	 */
	private static Path root(Path projectRoot)
	{
		return projectRoot.toAbsolutePath().normalize().resolve(ROOT);
	}

	/**
	 * Indicates whether a name is a session ID: a UUID in canonical form.
	 *
	 * @param name the name
	 * @return {@code true} if {@code name} is a lower-case UUID in its 8-4-4-4-12 form
	 */
	static boolean isSessionId(String name)
	{
		try
		{
			return UUID.fromString(name).toString().equals(name);
		}
		catch (IllegalArgumentException _)
		{
			return false;
		}
	}

	/**
	 * Returns the content of a new marker.
	 *
	 * @param sessionId the session's ID
	 * @param harness the harness whose session owns the directory
	 * @param configurationDirectory the harness's configuration directory
	 * @param now the creation time
	 * @return the marker's properties
	 */
	private static Map<String, Object> markerContent(String sessionId, SessionHarness harness,
		Path configurationDirectory, Instant now)
	{
		List<String> transcripts = new ArrayList<>();
		for (String pattern : harness.transcripts())
			transcripts.add(pattern.replace(SessionHarness.SESSION_ID, sessionId));
		Map<String, Object> content = new LinkedHashMap<>();
		content.put("harness", harness.id());
		content.put("configuration_directory", configurationDirectory.toAbsolutePath().normalize().toString());
		content.put("created_at", now.toString());
		content.put("transcripts", transcripts);
		return content;
	}

	/**
	 * Returns the notice for the user about the project's {@code .gitignore}: that the {@link #open open} that created
	 * this directory added the CAT session directories to it, or could not and why.
	 *
	 * @return the notice, or empty if the open did not create the directory or left {@code .gitignore} as it was
	 */
	public Optional<SessionIgnore.IgnoreNotice> ignoreNotice()
	{
		return ignoreNotice;
	}

	/**
	 * Returns the notice for the user about links that stood where CAT keeps the session's files: each link that was
	 * removed so that a file could be written, and each refusal to write through a link that stopped the copy of a rule
	 * or the list of relative rule references.
	 *
	 * @return the notice, which names each of those links, or empty if there was none
	 */
	public Optional<String> linkNotice()
	{
		StringJoiner notice = new StringJoiner("\n");
		linkNotice(files).ifPresent(notice::add);
		refusals.forEach(notice::add);
		if (notice.length() == 0)
			return Optional.empty();
		return Optional.of(notice.toString());
	}

	/**
	 * Adds the failure of a write to {@link #linkNotice()} if it is a refusal to write through a link. A caller that
	 * reports the failure only on standard error, which the user does not see, passes it here, so that the user learns of
	 * the link.
	 *
	 * @param failure the failure of the write
	 */
	void noteRefusedLink(Exception failure)
	{
		if (failure instanceof LinkRefusedException)
			refusals.add(failure.getMessage());
	}

	/**
	 * Returns the notice for the user about the links that an access to a project's files removed.
	 *
	 * @param files the access
	 * @return the notice, which names each removed link, or empty if none was removed
	 */
	private static Optional<String> linkNotice(LinkFreeFolder files)
	{
		List<Path> removedLinks = files.removedLinks();
		if (removedLinks.isEmpty())
			return Optional.empty();
		StringJoiner notice = new StringJoiner("\n");
		for (Path link : removedLinks)
			notice.add("CAT removed a link at " + link + " and left what it led to unchanged.");
		return Optional.of(notice.toString());
	}

	/**
	 * Returns the session's project.
	 *
	 * @return the absolute, normalized project
	 */
	public Path projectRoot()
	{
		return projectRoot;
	}

	/**
	 * Returns the session's ID.
	 *
	 * @return the session's ID
	 */
	public String sessionId()
	{
		return sessionId;
	}

	/**
	 * Returns the session's directory.
	 *
	 * @return the absolute, normalized directory
	 */
	public Path directory()
	{
		return directory;
	}

	/**
	 * Returns the session's temporary directory, its {@code CAT_TEMP}.
	 *
	 * @return the directory, which exists
	 */
	public Path temp()
	{
		return directory.resolve(TEMP);
	}

	/**
	 * Returns the session's marker.
	 *
	 * @return the marker's path
	 */
	public Path marker()
	{
		return directory.resolve(MARKER);
	}

	/**
	 * Returns the directory that holds the session's prompt-optimizer campaigns, one directory per campaign. This method
	 * does not create it.
	 *
	 * @return the directory's path
	 */
	public Path campaigns()
	{
		return directory.resolve(CAMPAIGNS);
	}

	/**
	 * Returns the project's tuning store, the directory beside the CAT session directories that keeps what evaluator
	 * selection tuned for each prompt-test assertion. It belongs to the project, outlives every session and campaign,
	 * and is never a session directory, so the sweep leaves it. This method does not create it.
	 *
	 * @return the directory's path
	 */
	public Path tuningStore()
	{
		return directory.resolveSibling(TUNING_STORE);
	}

	/**
	 * Returns the directory that holds the session folders of the nested sessions that the session's campaigns start
	 * through a harness's runner. This method does not create it.
	 *
	 * @param harnessId the runner's harness, such as {@code claude}
	 * @return the directory's path
	 * @throws NullPointerException if {@code harnessId} is null
	 * @throws IllegalArgumentException if {@code harnessId} is blank
	 */
	public Path resultsFolder(String harnessId)
	{
		requireThat(harnessId, "harnessId").isNotBlank();
		return directory.resolve("optimizer-nested-sessions").resolve(harnessId);
	}

	/**
	 * Lists the campaign directory of every session of the project, this session's included, without creating any.
	 * Only a campaign's own session changes it, so a session uses another session's directory only to read it.
	 *
	 * @return the {@link #campaigns()} directory of each CAT session directory of the project, by session ID in
	 *   ascending order, whether or not it exists
	 * @throws IOException if the directory that holds the CAT session directories cannot be listed
	 */
	public SortedMap<String, Path> campaignsBySession() throws IOException
	{
		SortedMap<String, Path> campaigns = new TreeMap<>();
		for (Path session : sessionDirectories())
			campaigns.put(session.getFileName().toString(), session.resolve(CAMPAIGNS));
		return campaigns;
	}

	/**
	 * Lists the CAT session directories of the project, this session's included.
	 *
	 * @return the directories that a session ID names
	 * @throws IOException if the directory that holds the CAT session directories cannot be listed
	 */
	private List<Path> sessionDirectories() throws IOException
	{
		List<Path> sessions = new ArrayList<>();
		if (Files.notExists(directory.getParent()))
			return sessions;
		try (DirectoryStream<Path> entries = Files.newDirectoryStream(directory.getParent()))
		{
			for (Path entry : entries)
			{
				if (isSessionId(entry.getFileName().toString()) && Files.isDirectory(entry, LinkOption.NOFOLLOW_LINKS))
					sessions.add(entry);
			}
		}
		return sessions;
	}

	/**
	 * Returns the file that holds the rules that the session's main agent reads.
	 *
	 * @return the file's path
	 */
	public Path rulesFile()
	{
		return directory.resolve("rules.md");
	}

	/**
	 * Returns the file that holds the rules that the main agent of another session of the same project reads, without
	 * creating that session's CAT session directory.
	 *
	 * @param sessionId the harness's ID of the other session, a UUID in canonical form
	 * @return the file's path
	 * @throws NullPointerException if {@code sessionId} is null
	 * @throws IOException if {@code sessionId} is not a UUID in canonical form
	 */
	public Path rulesFileOf(String sessionId) throws IOException
	{
		requireThat(sessionId, "sessionId").isNotNull();
		if (!isSessionId(sessionId))
			throw new IOException("The session ID is not a UUID in canonical form: " + sessionId);
		return directory.resolveSibling(sessionId).resolve("rules.md");
	}

	/**
	 * Returns the file that holds the rules that one of the session's subagents reads.
	 *
	 * @param agentId the harness's ID of the subagent
	 * @return the file's path
	 * @throws NullPointerException if {@code agentId} is null
	 * @throws IOException if {@code agentId} holds a character other than an ASCII letter, a digit or {@code -}
	 */
	public Path subagentRulesFile(String agentId) throws IOException
	{
		requireThat(agentId, "agentId").isNotNull();
		if (!AGENT_ID.matcher(agentId).matches())
			throw new IOException("The subagent ID cannot name a file: " + agentId);
		return subagentRulesDirectory().resolve(agentId + ".md");
	}

	/**
	 * Returns the directory of the subagents' rules files.
	 *
	 * @return the directory's path
	 */
	private Path subagentRulesDirectory()
	{
		return directory.resolve("subagents");
	}

	/**
	 * Returns the folder that holds the copies of the project and user rules that the session's rules send an agent to
	 * lazy load. The agents of the session, its subagents included, share it, and it lies in the session directory
	 * itself, not in {@code temp/}.
	 *
	 * @return the folder's path
	 */
	public Path ruleCopies()
	{
		return directory.resolve(RULE_COPIES);
	}

	/**
	 * Deletes the session's rules files, those of its main agent and of its subagents, and the session's
	 * {@linkplain #ruleCopies() rule-copies folder} with every copy in it, and nothing else. Its {@code temp/} directory
	 * stays. A link where a rules file or the rule-copies folder belongs is deleted itself, and what it leads to stays
	 * unchanged.
	 *
	 * @throws LinkedSessionFolderException if {@code .cat} or {@code .cat/sessions} are links
	 * @throws LinkRefusedException         if a folder between the sessions folder and a file to delete is a link
	 * @throws IOException                  if a rules file or the rule-copies folder cannot be deleted
	 */
	public void deleteRulesFiles() throws IOException
	{
		files.deleteRecursively(ruleCopies());
		files.delete(rulesFile());
		Path subagents = subagentRulesDirectory();
		if (!Files.isDirectory(subagents, LinkOption.NOFOLLOW_LINKS))
			return;
		try (DirectoryStream<Path> rulesFiles = Files.newDirectoryStream(subagents, "*.md"))
		{
			for (Path file : rulesFiles)
				files.delete(file);
		}
		try
		{
			files.delete(subagents);
		}
		catch (DirectoryNotEmptyException _)
		{
			// A file that CAT did not name stays where its owner put it
		}
	}

	/**
	 * Returns the file that lists every reference in the project's or the user's rules that names a file relative to the
	 * rule's own directory, with the form to write instead, for the user or their agent to fix.
	 *
	 * @return the file's path
	 */
	public Path relativeRuleReferencesFile()
	{
		return directory.resolve("relative-rule-references.md");
	}

	/**
	 * Writes {@link #rulesFile()}, the file that holds the rules that the session's main agent reads, replacing what it
	 * holds.
	 *
	 * @param rules the rules
	 * @throws NullPointerException if {@code rules} is null
	 * @throws IOException          if the file cannot be written
	 */
	public void writeRulesFile(String rules) throws IOException
	{
		writeRulesFile(rules, () -> {}, () -> {});
	}

	/**
	 * Writes {@link #rulesFile()}, running the actions that
	 * {@link SessionDirectoryAccess#writeRulesFile(SessionDirectory, String, Runnable, Runnable)} describes.
	 *
	 * @param rules       the rules
	 * @param afterCheck  the action that runs after the folders are checked
	 * @param afterCreate the action that runs after the empty file is created
	 * @throws NullPointerException if any argument is null
	 * @throws IOException          if the file cannot be written
	 */
	private void writeRulesFile(String rules, Runnable afterCheck, Runnable afterCreate) throws IOException
	{
		requireThat(rules, "rules").isNotNull();
		files.write(rulesFile(), rules.getBytes(StandardCharsets.UTF_8), afterCheck, afterCreate);
	}

	/**
	 * Writes the file that holds the rules that one of the session's subagents reads,
	 * {@link #subagentRulesFile(String)}, replacing what it holds.
	 *
	 * @param agentId the harness's ID of the subagent
	 * @param rules   the rules
	 * @throws NullPointerException if any argument is null
	 * @throws IOException          if {@code agentId} holds a character other than an ASCII letter, a digit or
	 *                              {@code -}, or if the file cannot be written
	 */
	public void writeSubagentRulesFile(String agentId, String rules) throws IOException
	{
		requireThat(rules, "rules").isNotNull();
		files.write(subagentRulesFile(agentId), rules.getBytes(StandardCharsets.UTF_8));
	}

	/**
	 * Creates the {@linkplain #ruleCopies() rule-copies folder} if it is missing, and checks that a file can be created
	 * in it.
	 *
	 * @throws IOException if the folder cannot be created or written
	 */
	void prepareRuleCopies() throws IOException
	{
		Path probe = ruleCopies().resolve("probe-" + UUID.randomUUID() + ".tmp");
		files.write(probe, new byte[0]);
		files.delete(probe);
	}

	/**
	 * Writes a copy of a rule, so that an agent that reads the copy during the write reads the old content or the new
	 * content, never a part of it. A copy that already holds the content stays as it is.
	 *
	 * @param copy    the copy's file, below {@link #ruleCopies()}
	 * @param content the rendered rule
	 * @throws IOException if the copy cannot be written
	 */
	void writeRuleCopy(Path copy, String content) throws IOException
	{
		assert copy.startsWith(ruleCopies()) : copy;
		files.writeIfDifferent(copy, content.getBytes(StandardCharsets.UTF_8));
	}

	/**
	 * Writes {@link #relativeRuleReferencesFile()}, replacing what it holds.
	 *
	 * @param list the list of relative rule references
	 * @throws NullPointerException if {@code list} is null
	 * @throws IOException          if the file cannot be written
	 */
	void writeRelativeRuleReferences(String list) throws IOException
	{
		requireThat(list, "list").isNotNull();
		files.write(relativeRuleReferencesFile(), list.getBytes(StandardCharsets.UTF_8));
	}

	/**
	 * Deletes {@link #relativeRuleReferencesFile()} if it exists.
	 *
	 * @throws IOException if the file cannot be deleted
	 */
	void deleteRelativeRuleReferences() throws IOException
	{
		files.delete(relativeRuleReferencesFile());
	}

	/**
	 * Creates an empty file in a session's temporary directory, or in another folder, unless one exists, and creates the
	 * folders above it that are missing. A link at the file's path is removed and does not count as a file.
	 * <p>
	 * In a session's temporary directory, or in a folder directly in it, the file is created through no link below the
	 * project, as {@link LinkFreeFolder} describes. In another folder, a link on the way to the folder is refused if this
	 * user can write the folder that holds the link, and passed otherwise, as {@code /tmp} of macOS is.
	 *
	 * @param file    the file
	 * @param waiting how a write waits between its attempts to replace a file that another process holds open
	 * @return the notice for the user about the links that this call removed, or empty if it removed none
	 * @throws NullPointerException         if any argument is null
	 * @throws LinkedSessionFolderException if {@code .cat} or {@code .cat/sessions} above the temporary directory are
	 *                                      links
	 * @throws LinkRefusedException         if a link on the way to another folder is refused
	 * @throws IOException                  if the file cannot be created
	 */
	public static Optional<String> createEmptyFile(Path file, Waiting waiting) throws IOException
	{
		requireThat(file, "file").isNotNull();
		requireThat(waiting, "waiting").isNotNull();
		Path normalized = file.toAbsolutePath().normalize();
		LinkFreeFolder.Reached reached = reachFolderOf(normalized, waiting, "writes");
		reached.files().createEmptyIfMissing(reached.folder().resolve(normalized.getFileName()));
		return linkNotice(reached.files());
	}

	/**
	 * Returns the access to the folder that holds an entry. For a session's temporary directory, an entry directly in
	 * it and an entry in a folder directly in it, which are where CAT keeps its temporary files, the access reaches
	 * everything below the session's project through no link, as {@link LinkFreeFolder} describes. For another entry, a
	 * link on the way to the folder is refused if this user can write the folder that holds the link, and passed
	 * otherwise, as {@code /tmp} of macOS is.
	 *
	 * @param entry     an absolute, normalized path
	 * @param waiting   how an operation waits between its attempts
	 * @param operation what CAT is about to do below the folder, which completes "and CAT ... nothing through it" in the
	 *                  message of a refused link, such as {@code writes}
	 * @return the access, and the entry's folder as the access reaches it
	 * @throws LinkRefusedException if a link on the way to a folder outside a temporary directory is refused
	 * @throws IOException          if the links on the way to such a folder cannot be read
	 */
	private static LinkFreeFolder.Reached reachFolderOf(Path entry, Waiting waiting, String operation)
		throws IOException
	{
		// The entry, its folder and the folder above that one. A test's folder can lie deeper in the temporary directory
		// of the session that runs the test, and is not one of that session's files.
		Stream<Path> nearest = Stream.iterate(entry, Objects::nonNull, Path::getParent).limit(3);
		Optional<Path> temporary = nearest.filter(SessionDirectory::isTemporaryDirectory).findFirst();
		if (temporary.isEmpty())
			return LinkFreeFolder.reachOutsideProject(entry.getParent(), waiting, operation);
		// The temporary directory is <project>/.cat/sessions/<session-id>/temp
		Path project = temporary.get().getParent().getParent().getParent().getParent();
		return new LinkFreeFolder.Reached(new LinkFreeFolder(project, waiting), entry.getParent());
	}

	/**
	 * Deletes everything in a folder and keeps the folder. A link in the folder is deleted itself, and what it leads to
	 * stays unchanged. A file or a link that stands where the folder is expected is deleted. Does nothing if nothing is
	 * there.
	 * <p>
	 * A session's temporary directory, a folder directly in it and a folder in one of those are reached through no
	 * link below the project, as {@link LinkFreeFolder} describes. For another folder, a link on the way to it is
	 * refused if this user can write the folder that holds the link, and passed otherwise, as {@code /tmp} of macOS is.
	 *
	 * @param folder  the folder
	 * @param waiting how a retried operation waits between its attempts
	 * @throws NullPointerException         if any argument is null
	 * @throws LinkedSessionFolderException if {@code .cat} or {@code .cat/sessions} above the temporary directory are
	 *                                      links
	 * @throws LinkRefusedException         if a link on the way to the folder is refused, or another process swaps a
	 *                                      link in during the deletion
	 * @throws IOException                  if an entry cannot be deleted
	 */
	public static void emptyFolder(Path folder, Waiting waiting) throws IOException
	{
		requireThat(folder, "folder").isNotNull();
		requireThat(waiting, "waiting").isNotNull();
		Path normalized = folder.toAbsolutePath().normalize();
		LinkFreeFolder.Reached reached = reachFolderOf(normalized, waiting, "deletes");
		reached.files().deleteContents(reached.folder().resolve(normalized.getFileName()));
	}

	/**
	 * Deletes an empty folder, reaching it as {@link #emptyFolder(Path, Waiting)} does. A link that stands where the
	 * folder is expected is deleted itself, and what it leads to stays unchanged. Does nothing if nothing is there.
	 *
	 * @param folder  the folder
	 * @param waiting how a retried operation waits between its attempts
	 * @throws NullPointerException         if any argument is null
	 * @throws LinkedSessionFolderException if {@code .cat} or {@code .cat/sessions} above the temporary directory are
	 *                                      links
	 * @throws LinkRefusedException         if a link on the way to the folder is refused
	 * @throws IOException                  if the folder is not empty or cannot be deleted
	 */
	public static void deleteEmptyFolder(Path folder, Waiting waiting) throws IOException
	{
		requireThat(folder, "folder").isNotNull();
		requireThat(waiting, "waiting").isNotNull();
		Path normalized = folder.toAbsolutePath().normalize();
		LinkFreeFolder.Reached reached = reachFolderOf(normalized, waiting, "deletes");
		reached.files().delete(reached.folder().resolve(normalized.getFileName()));
	}

	/**
	 * Replaces each {@link #SESSION_ID_DIRECTIVE} in a text with the session's ID.
	 *
	 * @param text the text
	 * @return the text with the session's ID in place of each stand-in
	 * @throws NullPointerException if {@code text} is null
	 */
	public String insertSessionId(String text)
	{
		requireThat(text, "text").isNotNull();
		return text.replace(SESSION_ID_DIRECTIVE, sessionId);
	}

	/**
	 * Returns the folder in which a session's commands create the files of their sandbox probes.
	 *
	 * @param configurationDirectory the absolute configuration directory of the session's harness
	 * @param sessionId              the harness's session ID, a UUID in canonical form
	 * @return the folder
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code configurationDirectory} is not absolute, or {@code sessionId} is not
	 *                                  a UUID in canonical form
	 */
	public static Path sandboxProbes(Path configurationDirectory, String sessionId)
	{
		requireThat(configurationDirectory, "configurationDirectory").isNotNull().isAbsolute();
		requireThat(sessionId, "sessionId").isNotNull();
		if (!isSessionId(sessionId))
			throw new IllegalArgumentException("The session ID is not a UUID in canonical form: " + sessionId);
		return configurationDirectory.normalize().resolve(SANDBOX_PROBES).resolve(sessionId);
	}

	/**
	 * The harness session that owns a CAT session directory, as the directory's marker records it.
	 *
	 * @param harness                the identifier of the session's harness
	 * @param configurationDirectory the absolute configuration directory of the session's harness
	 * @param sandboxProbes          the folder in which the session's commands create the files of their sandbox
	 *                               probes
	 */
	public record Owner(String harness, Path configurationDirectory, Path sandboxProbes)
	{
		/**
		 * Creates an owner.
		 *
		 * @param harness                the identifier of the session's harness
		 * @param configurationDirectory the absolute configuration directory of the session's harness
		 * @param sandboxProbes          the folder in which the session's commands create the files of their sandbox
		 *                               probes
		 * @throws NullPointerException     if any of the arguments are null
		 * @throws IllegalArgumentException if {@code harness} is blank, or {@code configurationDirectory} or
		 *                                  {@code sandboxProbes} are not absolute
		 */
		public Owner
		{
			requireThat(harness, "harness").isNotBlank();
			requireThat(configurationDirectory, "configurationDirectory").isNotNull().isAbsolute();
			requireThat(sandboxProbes, "sandboxProbes").isNotNull().isAbsolute();
		}
	}

	/**
	 * Reads the harness session that owns a CAT session directory from the directory's marker.
	 *
	 * @param session the CAT session directory, named by the harness's session ID
	 * @param json    the JSON mapper that reads the marker
	 * @return the owner, or empty if the directory is not named by a session ID, or its marker is missing, unreadable,
	 *   or does not name the harness and an absolute configuration directory
	 * @throws NullPointerException if any of the arguments are null
	 */
	public static Optional<Owner> owner(Path session, JsonMapper json)
	{
		requireThat(session, "session").isNotNull();
		requireThat(json, "json").isNotNull();
		Path name = session.toAbsolutePath().normalize().getFileName();
		if (name == null || !isSessionId(name.toString()))
			return Optional.empty();
		JsonNode content;
		try
		{
			content = json.readTree(Files.readAllBytes(session.resolve(MARKER)));
		}
		catch (IOException | JacksonException _)
		{
			return Optional.empty();
		}
		JsonNode harness = content.path("harness");
		JsonNode configuration = content.path("configuration_directory");
		if (!harness.isString() || harness.stringValue().isBlank() || !configuration.isString())
			return Optional.empty();
		Path configurationDirectory;
		try
		{
			configurationDirectory = Path.of(configuration.stringValue());
		}
		catch (InvalidPathException _)
		{
			return Optional.empty();
		}
		if (!configurationDirectory.isAbsolute())
			return Optional.empty();
		return Optional.of(new Owner(harness.stringValue(), configurationDirectory,
			sandboxProbes(configurationDirectory, name.toString())));
	}

	/**
	 * Indicates whether a directory is the temporary directory of a CAT session directory.
	 *
	 * @param candidate the directory
	 * @return {@code true} if {@code candidate} is {@code temp} directly inside a CAT session directory, a directory
	 *   named by a session ID in the directory that holds a project's CAT session directories
	 * @throws NullPointerException if {@code candidate} is null
	 */
	public static boolean isTemporaryDirectory(Path candidate)
	{
		requireThat(candidate, "candidate").isNotNull();
		Path normalized = candidate.toAbsolutePath().normalize();
		Path session = normalized.getParent();
		if (session == null || !normalized.getFileName().toString().equals(TEMP))
			return false;
		Path root = session.getParent();
		Path sessionName = session.getFileName();
		if (root == null || sessionName == null || !isSessionId(sessionName.toString()))
			return false;
		Path cat = root.getParent();
		if (cat == null || cat.getParent() == null)
			return false;
		return root(cat.getParent()).equals(root);
	}

	/**
	 * Removes the directory of every other session of the project whose marker is older than {@link #RETENTION} and
	 * whose transcript the marker's configuration directory no longer holds. Before it removes a directory, it removes
	 * the optimization worktree of each campaign in the directory's {@code optimizer/} through Git, which this process
	 * runs itself, so the repository keeps no record of a worktree that is gone, and after it removes a directory, it
	 * removes the session's sandbox probe folder from the configuration directory that the marker names. A directory
	 * without a readable marker
	 * is kept, and so is a directory whose campaign worktree cannot be removed, which includes one that a link on the way
	 * to the worktree leads to. That failure, a directory that cannot be removed, and a transcript location that cannot
	 * be read, are reported on {@code error}; the sweep then continues with the next directory. A link inside a removed
	 * directory is deleted itself, so what it leads to stays unchanged.
	 *
	 * @param now the current time
	 * @param error receives the failures
	 * @throws NullPointerException if any argument is null
	 */
	public void sweep(Instant now, PrintStream error)
	{
		GitWorktreeRegistrar registrar = new GitWorktreeRegistrar(FileReplacer.retrying(waiting));
		sweep(now, error, registrar::removeWithoutRepair, this::removeDirectory);
	}

	/**
	 * Removes a directory that CAT wrote for a session, and everything in it. A directory below the project is reached
	 * through no link below the project; a directory elsewhere, such as a sandbox probe folder, is removed without
	 * following a link inside it.
	 *
	 * @param removed the directory
	 * @throws IOException if the directory cannot be removed
	 */
	private void removeDirectory(Path removed) throws IOException
	{
		if (removed.toAbsolutePath().normalize().startsWith(projectRoot))
			files.deleteRecursively(removed);
		else
			TemporaryDirectories.deleteRecursively(removed);
	}

	/**
	 * Removes the directory of every other session of the project whose marker is older than {@link #RETENTION} and
	 * whose transcript the marker's configuration directory no longer holds, as {@link #sweep(Instant, PrintStream)}
	 * does, through given removals.
	 *
	 * @param now the current time
	 * @param error receives the failures
	 * @param worktrees removes the optimization worktree of one campaign in a session directory that the sweep removes
	 * @param removal removes one session directory
	 * @throws NullPointerException if any argument is null
	 */
	public void sweep(Instant now, PrintStream error, WorktreeRemoval worktrees, Removal removal)
	{
		requireThat(now, "now").isNotNull();
		requireThat(error, "error").isNotNull();
		requireThat(worktrees, "worktrees").isNotNull();
		requireThat(removal, "removal").isNotNull();
		List<Path> sessions = new ArrayList<>();
		try
		{
			for (Path session : sessionDirectories())
			{
				if (!session.getFileName().toString().equals(sessionId))
					sessions.add(session);
			}
		}
		catch (IOException e)
		{
			error.println("CAT could not list " + directory.getParent() + ": " + e.getMessage());
			return;
		}
		for (Path session : sessions)
		{
			boolean gone;
			try
			{
				gone = isGone(session, now);
			}
			// A session can write any content into its marker, so a failure to read one keeps only that directory
			catch (IOException | RuntimeException e)
			{
				error.println("CAT kept the CAT session directory " + session + " because it could not look for the " +
					"session's transcript: " + e);
				continue;
			}
			if (!gone || !removeWorktrees(session, worktrees, error))
				continue;
			Optional<Owner> owner = owner(session, json);
			try
			{
				removal.remove(session);
			}
			catch (IOException e)
			{
				error.println("CAT could not remove the CAT session directory " + session + ": " + e.getMessage());
				continue;
			}
			if (owner.isPresent())
				removeProbes(owner.get(), removal, error);
		}
	}

	/**
	 * Removes the sandbox probe folder of a session whose directory the sweep removed. A folder that a link inside the
	 * configuration directory leads to is kept, so the sweep removes nothing outside the configuration directory that
	 * the session's marker names.
	 *
	 * @param owner   the session
	 * @param removal removes the folder
	 * @param error   receives the failure
	 */
	private static void removeProbes(Owner owner, Removal removal, PrintStream error)
	{
		Path probes = owner.sandboxProbes();
		try
		{
			if (Files.notExists(probes, LinkOption.NOFOLLOW_LINKS))
				return;
			Path expected = owner.configurationDirectory().toRealPath().resolve(SANDBOX_PROBES).
				resolve(probes.getFileName());
			if (!probes.toRealPath().equals(expected))
				return;
			removal.remove(probes);
		}
		catch (IOException e)
		{
			error.println("CAT could not remove the sandbox probe folder " + probes + ": " + e.getMessage());
		}
	}

	/**
	 * Removes the optimization worktree of each campaign in another session's directory.
	 *
	 * @param session another session's directory
	 * @param worktrees removes one campaign's worktree
	 * @param error receives the failures
	 * @return {@code false} if the campaigns could not be listed or a campaign's worktree could not be removed
	 */
	private boolean removeWorktrees(Path session, WorktreeRemoval worktrees, PrintStream error)
	{
		List<Path> campaigns = new ArrayList<>();
		try
		{
			for (Path child : TranscriptFiles.children(session.resolve(CAMPAIGNS)))
			{
				if (Files.isDirectory(child, LinkOption.NOFOLLOW_LINKS))
					campaigns.add(child);
			}
		}
		catch (IOException e)
		{
			error.println("CAT kept the CAT session directory " + session + " because it could not list the " +
				"session's campaigns: " + e.getMessage());
			return false;
		}
		for (Path campaign : campaigns)
		{
			try
			{
				worktrees.remove(projectRoot, campaign);
			}
			catch (IOException e)
			{
				error.println("CAT kept the CAT session directory " + session + " because it could not remove the " +
					"optimization worktree of campaign " + campaign.getFileName() + ": " + e.getMessage());
				return false;
			}
		}
		return true;
	}

	/**
	 * Indicates whether a session's directory may be removed.
	 *
	 * @param session another session's directory
	 * @param now the current time
	 * @return {@code true} if its marker is older than {@link #RETENTION} and no transcript that the marker names
	 *   exists
	 * @throws IOException if the marker or a transcript location cannot be read
	 */
	private boolean isGone(Path session, Instant now) throws IOException
	{
		Path marker = session.resolve(MARKER);
		JsonNode content;
		try
		{
			content = json.readTree(Files.readAllBytes(marker));
		}
		catch (NoSuchFileException | JacksonException _)
		{
			return false;
		}
		JsonNode configuration = content.path("configuration_directory");
		JsonNode created = content.path("created_at");
		JsonNode transcripts = content.path("transcripts");
		if (!configuration.isString() || !created.isString() || !transcripts.isArray() || transcripts.isEmpty())
			return false;
		try
		{
			if (Instant.parse(created.stringValue()).plus(RETENTION).isAfter(now))
				return false;
		}
		catch (DateTimeException _)
		{
			return false;
		}
		Path configurationDirectory = Path.of(configuration.stringValue());
		if (!configurationDirectory.isAbsolute())
			return false;
		for (JsonNode transcript : transcripts)
		{
			if (!transcript.isString())
				return false;
			if (!TranscriptFiles.matching(configurationDirectory, transcript.stringValue()).isEmpty())
				return false;
		}
		return true;
	}

	/**
	 * Removes the optimization worktree of a campaign, and Git's record of it, as
	 * {@link #sweep(Instant, PrintStream, WorktreeRemoval, Removal)} does before it removes the campaign's session
	 * directory.
	 */
	@FunctionalInterface
	public interface WorktreeRemoval
	{
		/**
		 * Removes the optimization worktree that a campaign directory holds, if any, and Git's record of it.
		 *
		 * @param project the project, whose repository records the worktree
		 * @param campaign the campaign directory
		 * @throws IOException if Git fails or the worktree cannot be deleted
		 */
		void remove(Path project, Path campaign) throws IOException;
	}

	/**
	 * Removes a directory that CAT wrote for a session, such as a session directory that
	 * {@link #sweep(Instant, PrintStream, WorktreeRemoval, Removal)} removes.
	 */
	@FunctionalInterface
	public interface Removal
	{
		/**
		 * Removes a directory and everything in it.
		 *
		 * @param directory the directory
		 * @throws IOException if the directory cannot be removed
		 */
		void remove(Path directory) throws IOException;
	}
}
