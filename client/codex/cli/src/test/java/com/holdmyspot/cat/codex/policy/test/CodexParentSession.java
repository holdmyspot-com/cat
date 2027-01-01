package com.holdmyspot.cat.codex.policy.test;

import com.holdmyspot.cat.codex.CodexPathCheck;
import com.holdmyspot.cat.codex.layout.CodexSystemFolder;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.SessionDirectory;
import com.holdmyspot.cat.codex.policy.CodexPolicyReader;
import com.holdmyspot.cat.codex.policy.CodexSession;
import com.holdmyspot.cat.codex.policy.CodexSystemFiles;
import com.holdmyspot.cat.common.SandboxWrites;
import com.holdmyspot.cat.common.optimizer.cli.HarnessVersion;
import com.holdmyspot.cat.common.WindowsCommandLine;
import com.holdmyspot.cat.common.runner.launcher.CommandProbe;
import com.holdmyspot.cat.common.runner.policy.ChildNeeds;
import com.holdmyspot.cat.common.runner.policy.ChildPolicy;
import com.holdmyspot.cat.common.runner.policy.MissingPermissionsException;
import com.holdmyspot.cat.common.runner.policy.ProcessDescription;
import com.holdmyspot.cat.common.runner.policy.ParentPolicy;
import com.holdmyspot.cat.common.runner.policy.PolicyRefusal;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * The files and processes of a Codex session whose hook asks {@link CodexPolicyReader} for the session's policy.
 * <p>
 * The session runs in {@code project}, a Git checkout, with its home in {@code home} and Codex's home in
 * {@code home/.codex}. Its temporary folder, {@code tmp}, the folder {@code other} and the folder {@code slash-tmp},
 * which stands for the machine's {@code /tmp}, exist beside them.
 */
public final class CodexParentSession
{
	/**
	 * The session's identifier.
	 */
	public static final String SESSION_ID = "01a1a8eb-3d83-7d73-b243-c636c2041ee1";
	/**
	 * The program of the session's Codex process. A path that starts at the root of the filesystem names no program on
	 * Windows until it gets a drive, so the path is made absolute on the machine that runs the test.
	 */
	public static final Path CODEX_PROGRAM = Path.of("/opt/codex/vendor/bin/codex").toAbsolutePath();
	private final Path root;
	private final Path home;
	private final Path codexHome;
	private final Path project;
	private CodexSystemFolder systemFolder;
	private Path system;
	private Path slashTmp;
	/**
	 * The platform of the session's machine, which is not Windows unless {@link #onWindows} or
	 * {@link #onWindowsWithoutProgramData} makes it so, whatever machine runs the test.
	 */
	private Platform platform = Platform.LINUX_X64;
	private Optional<Path> transcript = Optional.empty();
	/**
	 * Answers {@code --version} of the session's Codex program.
	 */
	private HarnessVersion.Launcher codex = codexReporting("0.160.0");

	/**
	 * Creates the session's folders.
	 *
	 * @param folder an empty folder
	 * @throws IOException if the folders cannot be created
	 */
	public CodexParentSession(Path folder) throws IOException
	{
		this.root = folder.toRealPath();
		this.home = Files.createDirectories(root.resolve("home"));
		this.codexHome = Files.createDirectories(home.resolve(".codex"));
		this.project = Files.createDirectories(root.resolve("project"));
		Files.createDirectories(project.resolve(".git"));
		this.system = Files.createDirectories(root.resolve("etc-codex"));
		this.systemFolder = CodexSystemFolder.at(system);
		Files.createDirectories(root.resolve("tmp"));
		Files.createDirectories(root.resolve("other"));
		this.slashTmp = Files.createDirectories(root.resolve("slash-tmp"));
	}

	/**
	 * Returns a stand-in for {@code codex --version}, which answers as Codex 0.180.0 and 0.161.0 print it:
	 * {@code codex-cli} and the release number on the first line.
	 *
	 * @param version the release number that the stand-in reports
	 * @return the stand-in
	 */
	public static HarnessVersion.Launcher codexReporting(String version)
	{
		return _ -> new HarnessVersion.Output("codex-cli " + version + "\n", "");
	}

	/**
	 * Indicates whether a child that needs to write a folder gets a policy from a parent's policy.
	 *
	 * @param parent the parent's policy
	 * @param folder the folder that the child needs to write
	 * @return {@code false} if the parent's policy does not let a child write {@code folder}
	 * @throws IOException if the child's folders cannot be resolved
	 */
	public boolean childMayWrite(ParentPolicy parent, Path folder) throws IOException
	{
		try
		{
			ChildPolicy.intersect(parent, new ChildNeeds(folder("child"), List.of(folder), List.of(), Set.of()));
			return true;
		}
		catch (MissingPermissionsException _)
		{
			return false;
		}
	}

	/**
	 * Returns a folder of the session's files.
	 *
	 * @param name the folder's name below the session's files, such as {@code other/extra}
	 * @return the folder, which this method creates
	 * @throws IOException if the folder cannot be created
	 */
	public Path folder(String name) throws IOException
	{
		return Files.createDirectories(root.resolve(name));
	}

	/**
	 * Returns the session's working directory.
	 *
	 * @return the project folder
	 */
	public Path project()
	{
		return project;
	}

	/**
	 * Returns Codex's home.
	 *
	 * @return the folder
	 */
	public Path codexHome()
	{
		return codexHome;
	}

	/**
	 * Writes a file of the session's files.
	 *
	 * @param name the file's name below the session's files, such as {@code home/.codex/config.toml}
	 * @param text the file's content
	 * @return the file
	 * @throws IOException if the file cannot be written
	 */
	public Path write(String name, String text) throws IOException
	{
		Path file = root.resolve(name);
		Files.createDirectories(file.getParent());
		return Files.writeString(file, text);
	}

	/**
	 * Writes a file of the machine-wide Codex folder.
	 *
	 * @param name the file's name, such as {@code requirements.toml}
	 * @param text the file's content
	 * @throws IOException if the file cannot be written
	 */
	public void writeSystem(String name, String text) throws IOException
	{
		Files.writeString(system.resolve(name), text);
	}

	/**
	 * Makes the session's machine a Windows machine, whose Codex reads its machine-wide files from the program data
	 * folder that the {@code ProgramData} variable names, which here is a folder of the session's files.
	 *
	 * @param registry reads the registry of the machine
	 * @throws IOException if the folder cannot be created
	 */
	public void onWindows(CodexSystemFolder.RegistryLookup registry) throws IOException
	{
		Path programData = root.resolve("ProgramData");
		systemFolder = CodexSystemFolder.of(Platform.WINDOWS_X64, Map.of("ProgramData", programData.toString()), registry);
		system = Files.createDirectories(systemFolder.folder());
		platform = Platform.WINDOWS_X64;
	}

	/**
	 * Makes the session's machine a Windows machine whose environment has no {@code ProgramData} variable, so that the
	 * machine-wide files are in the folder that Codex falls back to, which is not one of the session's files.
	 */
	public void onWindowsWithoutProgramData()
	{
		systemFolder = CodexSystemFolder.of(Platform.WINDOWS_X64, Map.of(), (key, name) -> Optional.empty());
		platform = Platform.WINDOWS_X64;
	}

	/**
	 * Names the folder that stands for the machine's {@code /tmp}.
	 *
	 * @param folder the folder
	 */
	public void slashTmp(Path folder)
	{
		this.slashTmp = folder;
	}

	/**
	 * Names the rollout file that the hook's input names.
	 *
	 * @param file the rollout file
	 */
	public void transcript(Path file)
	{
		this.transcript = Optional.of(file);
	}

	/**
	 * Replaces what answers {@code --version} of the session's Codex program.
	 *
	 * @param launcher the replacement
	 */
	public void runs(HarnessVersion.Launcher launcher)
	{
		this.codex = launcher;
	}

	/**
	 * Returns what CAT tells the user about the version of the Codex that runs the session.
	 *
	 * @param arguments the arguments of the Codex process after its executable
	 * @return the notice, or an empty string if there is nothing to tell
	 * @throws IOException if Codex's home cannot be resolved
	 */
	public String versionNotice(String... arguments) throws IOException
	{
		return reader().versionNotice(session(arguments), Optional.empty()).orElse("");
	}

	/**
	 * Returns a path as a TOML literal string.
	 *
	 * @param path a path
	 * @return the literal
	 */
	public static String toml(Path path)
	{
		return toml(path.toString());
	}

	/**
	 * Returns a path or pattern held as text as a TOML literal string. A pattern holds characters that a path cannot,
	 * so it is joined to its folder as text.
	 *
	 * @param text the path or pattern text
	 * @return the literal
	 */
	public static String toml(String text)
	{
		return "'" + text + "'";
	}

	/**
	 * Reads the policy of the session's main thread when Codex runs with some arguments.
	 *
	 * @param arguments the arguments of the Codex process after its executable
	 * @return the policy
	 * @throws IOException   if a file cannot be read
	 * @throws PolicyRefusal if the reader refuses
	 */
	public ParentPolicy read(String... arguments) throws IOException, PolicyRefusal
	{
		return readThread(Optional.empty(), arguments);
	}

	/**
	 * Reads the Windows sandbox selection that wins for the session's launch.
	 *
	 * @param arguments the arguments of the Codex process after its executable
	 * @return each selecting key, such as {@code windows.sandbox}, and its value
	 * @throws IOException   if a file cannot be read
	 * @throws PolicyRefusal if the reader refuses
	 */
	public Map<String, String> readSandboxSelection(String... arguments) throws IOException, PolicyRefusal
	{
		return reader().readSandboxSelection(session(arguments), Optional.empty(), platform, List.of());
	}

	/**
	 * Reads the policy of the session's main thread when Codex runs on Windows, whose system reports the whole command
	 * line of the Codex process as one string.
	 *
	 * @param commandLine the Codex process's command line, which begins with its executable
	 * @return the policy
	 * @throws IOException   if a file cannot be read
	 * @throws PolicyRefusal if the reader refuses
	 */
	public ParentPolicy readWindowsLaunch(String commandLine) throws IOException, PolicyRefusal
	{
		List<String> words = WindowsCommandLine.split(commandLine);
		List<ProcessDescription> ancestors = List.of(
			new ProcessDescription(101, Optional.empty(), Optional.of("C:\\Windows\\System32\\cmd.exe"),
				Optional.empty(), Optional.of(List.of("/c", "hook"))),
			new ProcessDescription(102, Optional.empty(), Optional.of(words.get(0)), Optional.of(words.get(0)),
				Optional.of(words.subList(1, words.size()))));
		Map<String, String> environment = Map.of("HOME", home.toString(), "TMPDIR", root.resolve("tmp").toString());
		return reader().read(new CodexSession(ancestors, environment, home, project, transcript, SESSION_ID),
			Optional.empty());
	}

	/**
	 * Reads the policy of the session's main thread when the system reports no arguments for the Codex process, as it
	 * does for a process that it cannot open or read.
	 *
	 * @return the policy
	 * @throws IOException   if a file cannot be read
	 * @throws PolicyRefusal if the reader refuses
	 */
	public ParentPolicy readWithoutArguments() throws IOException, PolicyRefusal
	{
		List<ProcessDescription> ancestors = List.of(
			new ProcessDescription(101, Optional.empty(), Optional.of("C:\\Windows\\System32\\cmd.exe"),
				Optional.empty(), Optional.of(List.of("/c", "hook"))),
			new ProcessDescription(102, Optional.empty(), Optional.of("C:\\Codex\\codex.exe"), Optional.empty(),
				Optional.empty()));
		Map<String, String> environment = Map.of("HOME", home.toString(), "TMPDIR", root.resolve("tmp").toString());
		return reader().read(new CodexSession(ancestors, environment, home, project, transcript, SESSION_ID),
			Optional.empty());
	}

	/**
	 * Reads the policy of one of the session's threads when Codex runs with some arguments.
	 *
	 * @param threadId  the thread that asks, or empty for the main thread
	 * @param arguments the arguments of the Codex process after its executable
	 * @return the policy
	 * @throws IOException   if a file cannot be read
	 * @throws PolicyRefusal if the reader refuses
	 */
	public ParentPolicy readThread(Optional<String> threadId, String... arguments) throws IOException, PolicyRefusal
	{
		return reader().read(session(arguments), threadId);
	}

	/**
	 * Reads the policy of one of the session's threads for a command that the thread runs, when Codex runs with some
	 * arguments, as a runner launcher that the thread runs reads it.
	 *
	 * @param threadId  the thread that runs the command, or empty for the main thread
	 * @param arguments the arguments of the Codex process after its executable
	 * @return the policy
	 * @throws IOException   if a file cannot be read
	 * @throws PolicyRefusal if the reader refuses
	 */
	public ParentPolicy readForCommand(Optional<String> threadId, String... arguments) throws IOException,
		PolicyRefusal
	{
		return reader().readForCommand(session(arguments), threadId);
	}

	/**
	 * Reads the policy when a Codex sandbox helper precedes the outer Codex process.
	 *
	 * @param arguments the arguments of the outer Codex process after its executable
	 * @return the policy
	 * @throws IOException   if a file cannot be read
	 * @throws PolicyRefusal if the reader refuses
	 */
	public ParentPolicy readForCommandWithSandboxHelper(String... arguments) throws IOException, PolicyRefusal
	{
		return reader().readForCommand(sessionWithSandboxHelper(arguments), Optional.empty());
	}

	/**
	 * Reads where the session's sandbox may let commands write, with the overestimating reading, when Codex runs with
	 * some arguments.
	 *
	 * @param arguments the arguments of the Codex process after its executable
	 * @return the writes
	 */
	public SandboxWrites readWideWrites(String... arguments)
	{
		return reader().readWideWrites(session(arguments), Optional.empty());
	}

	/**
	 * Returns the recommendation of Codex's {@code mxc} Windows sandbox implementation for the session, when Codex
	 * runs with some arguments.
	 *
	 * @param arguments the arguments of the Codex process after its executable
	 * @return the recommendation, or empty off native Windows or when Codex applies {@code mxc}
	 * @throws IOException if Codex's home cannot be resolved
	 */
	public Optional<String> sandboxRecommendation(String... arguments) throws IOException
	{
		return reader().sandboxRecommendation(session(arguments), platform);
	}

	/**
	 * Returns the report that the session's request server gives the {@code sandbox-status} command, for a session
	 * whose commands have a given {@code PATH}.
	 *
	 * @param searchPath the {@code PATH} of the session's commands
	 * @param tester     starts the write test
	 * @param arguments  the arguments of the session's Codex process
	 * @return the report
	 */
	public String sandboxStatus(String searchPath, CodexPathCheck.Tester tester, String... arguments)
	{
		return sandboxStatus(searchPath, tester, new CommandProbe(probes(), false), arguments);
	}

	/**
	 * Returns the report that the session's request server gives the {@code sandbox-status} command, as
	 * {@link #sandboxStatus(String, CodexPathCheck.Tester, String...)} does, for a command whose sandbox probe had an
	 * outcome.
	 *
	 * @param searchPath the {@code PATH} of the session's commands
	 * @param tester     starts the write test
	 * @param probe      the outcome of the sandbox probe that the {@code sandbox-status} command ran
	 * @param arguments  the arguments of the session's Codex process
	 * @return the report
	 */
	public String sandboxStatus(String searchPath, CodexPathCheck.Tester tester, CommandProbe probe,
		String... arguments)
	{
		CodexSession base = session(arguments);
		Map<String, String> environment = new HashMap<>(base.environment());
		environment.put("PATH", searchPath);
		CodexSession session = new CodexSession(base.ancestors(), environment, home, project, transcript, SESSION_ID);
		return CodexPathCheck.report(session, reader(), Optional.empty(), platform, probe, tester);
	}

	/**
	 * Returns the folder in which the session's commands create the files of their sandbox probes.
	 *
	 * @return the folder
	 */
	public Path probes()
	{
		return SessionDirectory.sandboxProbes(codexHome(), SESSION_ID);
	}

	/**
	 * Returns the home folder of the session's user.
	 *
	 * @return the folder
	 */
	public Path home()
	{
		return home;
	}

	/**
	 * Returns the session when Codex runs with some arguments.
	 *
	 * @param arguments the arguments of the Codex process after its executable
	 * @return the session
	 */
	public CodexSession session(String... arguments)
	{
		List<ProcessDescription> ancestors = List.of(
			new ProcessDescription(101, Optional.empty(), Optional.of("/bin/sh"),
				Optional.empty(), Optional.of(List.of("-c", "hook"))),
			new ProcessDescription(102, Optional.empty(), Optional.of(CODEX_PROGRAM.toString()),
				Optional.empty(), Optional.of(List.of(arguments))),
			new ProcessDescription(103, Optional.empty(), Optional.of("/usr/bin/node"),
				Optional.empty(), Optional.of(List.of("/opt/codex/bin/codex.js"))));
		Map<String, String> environment = Map.of("HOME", home.toString(), "TMPDIR", root.resolve("tmp").toString());
		return new CodexSession(ancestors, environment, home, project, transcript, SESSION_ID);
	}

	/**
	 * Returns a session whose nearest Codex executable uses the sandbox helper as argv[0], followed by the outer Codex
	 * process that owns the command line.
	 *
	 * @param arguments the arguments of the outer Codex process after its executable
	 * @return the session
	 */
	private CodexSession sessionWithSandboxHelper(String... arguments)
	{
		List<ProcessDescription> ancestors = List.of(
			new ProcessDescription(101, Optional.empty(), Optional.of("/bin/sh"), Optional.empty(),
				Optional.of(List.of("-c", "hook"))),
			new ProcessDescription(102, Optional.empty(), Optional.of(CODEX_PROGRAM.toString()),
				Optional.of("/usr/libexec/codex-linux-sandbox"), Optional.of(List.of("--sandbox-helper-option"))),
			new ProcessDescription(103, Optional.empty(), Optional.of(CODEX_PROGRAM.toString()),
				Optional.of("codex"), Optional.of(List.of(arguments))),
			new ProcessDescription(104, Optional.empty(), Optional.of("/usr/bin/node"), Optional.empty(),
				Optional.of(List.of("/opt/codex/bin/codex.js"))));
		Map<String, String> environment = Map.of("HOME", home.toString(), "TMPDIR", root.resolve("tmp").toString());
		return new CodexSession(ancestors, environment, home, project, transcript, SESSION_ID);
	}

	/**
	 * Returns the reader of the session's policy, which reads the machine-wide files of this session's machine.
	 *
	 * @return a new reader
	 */
	public CodexPolicyReader reader()
	{
		return new CodexPolicyReader(new CodexSystemFiles(systemFolder, List.of(root.resolve("managed.plist")), slashTmp),
			codex);
	}
}
