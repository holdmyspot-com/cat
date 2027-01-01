package com.holdmyspot.cat.common;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;

/**
 * Owns values and services shared while one CLI tool operation runs, including the CAT session directory of the session
 * whose tool shell runs the tool. The session is the one that a harness's session variable names. Its directory is in
 * the project that the harness's own record of the session names ({@link SessionProject}), whatever folder the tool
 * runs in, so a tool run in a folder below the project creates no CAT session directory there. When that project is
 * the user's home folder or contains it, which {@link HomeProject} refuses as a CAT project, the scope refuses to open
 * the session's directory. When the harness has no usable record of the session, the scope refuses and names the
 * session and the store that it checked.
 * <p>
 * A tool's caller may name the project instead ({@link #acceptProject(Path)}). The scope takes that project, without
 * reading the record, only when it already holds the session's CAT session directory, which the harness's session
 * start creates, and is not refused as a CAT project.
 */
public abstract class AbstractToolScope extends AbstractJvmScope implements ToolScope
{
	private final Map<String, String> environment;
	private final List<SessionHarness> harnesses;
	private final SessionIgnore.GitQueries git;
	private final Consumer<String> linkNotices;
	private SessionDirectory sessionDirectory;

	/**
	 * Creates an open tool scope for the session whose tool shell runs a tool.
	 *
	 * @param environment the tool's environment
	 * @param harnesses the harnesses whose session variables may name the session, in the order in which they are
	 *   consulted
	 * @param waiting how the tool waits between the attempts of a retried operation
	 * @param linkNotices receives what opening the session directory says about the links that it removed there
	 * @return an open tool scope
	 * @throws NullPointerException if any argument is null
	 */
	public static ToolScope forSession(Map<String, String> environment, List<SessionHarness> harnesses,
		Waiting waiting, Consumer<String> linkNotices)
	{
		requireThat(environment, "environment").isNotNull();
		requireThat(harnesses, "harnesses").isNotNull();
		requireThat(waiting, "waiting").isNotNull();
		return forSession(environment, harnesses, waiting, SessionIgnore.GIT_PROCESS, linkNotices);
	}

	/**
	 * Creates an open tool scope for the session whose tool shell runs a tool, whose session directory decides what to
	 * add to the project's {@code .gitignore} from the answers that a given Git gives.
	 *
	 * @param environment      the tool's environment
	 * @param harnesses        the harnesses whose session variables may name the session, in the order in which they
	 *                         are consulted
	 * @param waiting          how the tool waits between the attempts of a retried operation
	 * @param git              answers what Git ignores in the project
	 * @param linkNotices      receives what opening the session directory says about the links that it removed there
	 * @return an open tool scope
	 * @throws NullPointerException if any argument is null
	 */
	public static ToolScope forSession(Map<String, String> environment, List<SessionHarness> harnesses,
		Waiting waiting, SessionIgnore.GitQueries git, Consumer<String> linkNotices)
	{
		requireThat(environment, "environment").isNotNull();
		requireThat(harnesses, "harnesses").isNotNull();
		requireThat(waiting, "waiting").isNotNull();
		requireThat(git, "git").isNotNull();
		return new MainToolScope(new MainJvmScope(environment, waiting), environment, harnesses, git, linkNotices);
	}

	/**
	 * Creates an open tool scope.
	 *
	 * @param parent the owned process scope
	 * @param environment the tool's environment
	 * @param harnesses the harnesses whose session variables may name the session
	 * @param git answers what Git ignores in the project, which the session directory asks when this scope creates it
	 * @param linkNotices receives what opening the session directory says about the links that it removed there
	 */
	protected AbstractToolScope(JvmScope parent, Map<String, String> environment, List<SessionHarness> harnesses,
		SessionIgnore.GitQueries git, Consumer<String> linkNotices)
	{
		super(parent);
		requireThat(git, "git").isNotNull();
		requireThat(linkNotices, "linkNotices").isNotNull();
		this.git = git;
		this.linkNotices = linkNotices;
		this.environment = Map.copyOf(environment);
		this.harnesses = List.copyOf(harnesses);
	}

	@Override
	public Optional<SessionDirectory> sessionDirectory() throws IOException
	{
		ensureOpen();
		if (sessionDirectory != null)
			return Optional.of(sessionDirectory);
		SessionHarness harness = namingHarness();
		if (harness == null)
			return Optional.empty();
		String sessionId = environment.get(harness.sessionVariable()).strip();
		Path configurationDirectory = harness.configurationDirectory(environment, Platform.current().homeVariable());
		SessionProject session = SessionProject.resolve(harness, sessionId, configurationDirectory, json());
		requireUsableProject(session.project());
		sessionDirectory = SessionDirectory.open(session.project(), sessionId, harness, configurationDirectory,
			clock().instant(), json(), waiting(), git);
		sessionDirectory.linkNotice().ifPresent(linkNotices);
		return Optional.of(sessionDirectory);
	}

	@Override
	public Optional<String> acceptProject(Path project) throws IOException
	{
		requireThat(project, "project").isNotNull();
		ensureOpen();
		if (sessionDirectory != null)
			throw new IllegalStateException("The session directory was already found: " + sessionDirectory.directory());
		SessionHarness harness = namingHarness();
		if (harness == null)
			return Optional.empty();
		String sessionId = environment.get(harness.sessionVariable()).strip();
		Path absoluteProject = project.toAbsolutePath().normalize();
		Optional<String> notFolder = notFolder(absoluteProject);
		if (notFolder.isPresent())
			return notFolder;
		Path directory = SessionDirectory.resolve(absoluteProject, sessionId, json(), waiting()).directory();
		notFolder = notFolder(directory);
		if (notFolder.isPresent())
			return notFolder;
		String home = environment.get(Platform.current().homeVariable());
		if (home != null && !home.isBlank())
		{
			Optional<String> refusal = HomeProject.refusal(absoluteProject, Path.of(home));
			if (refusal.isPresent())
				return refusal;
		}
		Path configurationDirectory = harness.configurationDirectory(environment, Platform.current().homeVariable());
		sessionDirectory = SessionDirectory.open(absoluteProject, sessionId, harness, configurationDirectory,
			clock().instant(), json(), waiting(), git);
		sessionDirectory.linkNotice().ifPresent(linkNotices);
		return Optional.empty();
	}

	/**
	 * Returns the first harness whose session variable is set.
	 *
	 * @return the harness, or null if no harness's session variable is set to text that is not blank
	 */
	private SessionHarness namingHarness()
	{
		for (SessionHarness harness : harnesses)
		{
			String sessionId = environment.get(harness.sessionVariable());
			if (sessionId != null && !sessionId.isBlank())
				return harness;
		}
		return null;
	}

	/**
	 * Returns why a path is not an existing folder.
	 *
	 * @param path an absolute path
	 * @return {@code <path> does not exist} or {@code <path> is not a folder}; or empty if the path is an existing
	 *   folder
	 */
	private static Optional<String> notFolder(Path path)
	{
		if (Files.isDirectory(path))
			return Optional.empty();
		if (Files.notExists(path))
			return Optional.of(path + " does not exist");
		return Optional.of(path + " is not a folder");
	}

	@Override
	public SessionDirectory requireSessionDirectory() throws IOException
	{
		Optional<SessionDirectory> session = sessionDirectory();
		if (session.isEmpty())
			throw new IOException(missingSession());
		return session.get();
	}

	@Override
	public String missingSession()
	{
		ensureOpen();
		List<String> variables = new ArrayList<>();
		for (SessionHarness harness : harnesses)
			variables.add(harness.sessionVariable());
		return switch (variables.size())
		{
			case 0 -> "No harness session variable is known";
			case 1 -> variables.getFirst() + " is not set";
			case 2 -> "Neither " + variables.getFirst() + " nor " + variables.getLast() + " is set";
			default -> "None of " + String.join(", ", variables) + " is set";
		};
	}

	/**
	 * Refuses a project that cannot be a CAT project. Without a home folder in the tool's environment, every folder is
	 * accepted.
	 *
	 * @param project the project that the session's record names
	 * @throws IOException if the folder is the user's home folder or contains it, with a message that names the folder
	 *   and tells the user to open a folder below the home folder
	 */
	private void requireUsableProject(Path project) throws IOException
	{
		String home = environment.get(Platform.current().homeVariable());
		if (home == null || home.isBlank())
			return;
		Optional<String> refusal = HomeProject.refusal(project, Path.of(home));
		if (refusal.isPresent())
			throw new IOException("A tool takes the project that its harness's record of the session names as its CAT " +
				"project. " + refusal.get());
	}
}
