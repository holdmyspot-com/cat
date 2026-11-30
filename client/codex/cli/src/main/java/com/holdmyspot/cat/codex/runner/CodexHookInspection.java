package com.holdmyspot.cat.codex.runner;

import com.holdmyspot.cat.codex.optimizer.CodexHookProcess;
import com.holdmyspot.cat.common.CommandLineArguments;
import com.holdmyspot.cat.common.HarnessExecutable;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.optimizer.workspace.FileTree;
import com.holdmyspot.cat.common.runner.HarnessEnvironment;
import com.holdmyspot.cat.common.runner.HarnessProcessStarter;
import com.holdmyspot.cat.common.runner.HarnessRunnerScope;
import com.holdmyspot.cat.common.runner.policy.BubblewrapReadView;
import com.holdmyspot.cat.common.runner.policy.ParentPolicy;
import com.holdmyspot.cat.common.runner.policy.PolicyRefusal;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

/**
 * Queries native hook state without creating a thread or exposing the network.
 */
final class CodexHookInspection
{
	private static final Duration TIMEOUT = Duration.ofSeconds(15);
	/**
	 * The deadline under Codex's own sandbox, each of whose starts repeats the {@code elevated} Windows
	 * implementation's setup in a new sandbox home before the app-server starts.
	 */
	static final Duration SANDBOX_TIMEOUT = Duration.ofSeconds(60);
	private static final String CODEX_HOME = "CODEX_HOME";
	private static final String INSTALLATION_ID = "installation_id";
	private static final String CONFIGURATION = "config.toml";
	private static final String STAGING = ".tmp";

	/**
	 * Reads protected owner hook state with writable native state in scratch space.
	 *
	 * Under Codex's own sandbox, which cannot put a scratch copy over one file, Codex lists the hooks of a copy of the
	 * owner home's configuration, installation ID and the given plugin roots, without any path that the owner is
	 * denied, and each listed declaration path is named by its path in the owner home.
	 *
	 * @param home the native installation to inspect
	 * @param project the project that determines which hooks Codex lists
	 * @param scratchParent an owned directory that can receive the inspection state
	 * @param confinement the sandbox that confines Codex
	 * @param executable the native Codex program, with the variables that npm's launcher sets if npm installed it
	 * @param policy the authenticated owner's filesystem policy
	 * @param options the feature options used in the inspected run
	 * @param plugins the real roots of the installed plugins whose hooks a copy of the owner home lists
	 * @param environment the launcher environment
	 * @param scope services for the native process
	 * @return the hook records by their exact native keys
	 * @throws IOException if the native hook state cannot be inspected in the sandbox
	 */
	static Map<String, JsonNode> read(Path home, Path project, Path scratchParent, CodexHookConfinement confinement,
		HarnessExecutable executable, ParentPolicy policy, List<String> options, List<Path> plugins,
		Map<String, String> environment, HarnessRunnerScope scope) throws IOException
	{
		return read(home, project, scratchParent, confinement, executable, policy, options, Optional.of(plugins),
			environment, scope);
	}

	/**
	 * Reads hook state in a disposable trial home where Codex can initialize its installation identity.
	 *
	 * @param home the isolated trial installation
	 * @param project the project that determines which hooks Codex lists
	 * @param scratchParent an owned directory that can receive the inspection state
	 * @param confinement the sandbox that confines Codex
	 * @param executable the native Codex program, with the variables that npm's launcher sets if npm installed it
	 * @param policy the authenticated owner's filesystem policy
	 * @param options the feature options used in the inspected run
	 * @param environment the launcher environment
	 * @param scope services for the native process
	 * @return the hook records by their exact native keys
	 * @throws IOException if the native hook state cannot be inspected in the sandbox
	 */
	static Map<String, JsonNode> readTrial(Path home, Path project, Path scratchParent,
		CodexHookConfinement confinement, HarnessExecutable executable, ParentPolicy policy, List<String> options,
		Map<String, String> environment, HarnessRunnerScope scope) throws IOException
	{
		return read(home, project, scratchParent, confinement, executable, policy, options, Optional.empty(),
			environment, scope);
	}

	/**
	 * Reads native records with write access to scratch and, when isolated, the trial home.
	 *
	 * @param home the native installation to inspect
	 * @param project the project that determines which hooks Codex lists
	 * @param scratchParent an owned directory that can receive the inspection state
	 * @param confinement the sandbox that confines Codex
	 * @param executable the native Codex program, with the variables that npm's launcher sets if npm installed it
	 * @param policy the authenticated owner's filesystem policy
	 * @param options the feature options used in the inspected run
	 * @param plugins the real roots of the owner's plugins whose hooks a copy of the owner home lists, or empty for
	 *   an isolated and writable trial home
	 * @param environment the launcher environment
	 * @param scope services for the native process
	 * @return the hook records by their exact native keys
	 * @throws IOException if the native hook state cannot be inspected in the sandbox
	 */
	private static Map<String, JsonNode> read(Path home, Path project, Path scratchParent,
		CodexHookConfinement confinement, HarnessExecutable executable, ParentPolicy policy, List<String> options,
		Optional<List<Path>> plugins, Map<String, String> environment, HarnessRunnerScope scope) throws IOException
	{
		Path nativeHome = home.toRealPath();
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path scratch = cleanup.add(Files.createTempDirectory(scratchParent, "hook-inspection-")).toRealPath();
			Path temporary = Files.createDirectory(scratch.resolve("tmp"));
			Path db = Files.createDirectory(scratch.resolve("state"));
			Path logs = Files.createDirectory(scratch.resolve("logs"));
			List<String> server = new ArrayList<>(List.of(executable.program().toString(), "app-server", "--stdio",
				"-c", "sqlite_home=" + scope.json().writeValueAsString(db.toString()),
				"-c", "log_dir=" + scope.json().writeValueAsString(logs.toString())));
			server.addAll(options);
			Path listed = nativeHome;
			Process raw;
			Duration deadline;
			switch (confinement)
			{
				case CodexHookConfinement.Bubblewrap bubblewrap ->
				{
					List<String> command = BubblewrapReadView.readOnlyView(bubblewrap.launcher());
					if (plugins.isEmpty())
						command.addAll(List.of("--bind", nativeHome.toString(), nativeHome.toString()));
					else
						command.addAll(ownerOverlays(nativeHome, scratch, policy));
					command.addAll(List.of("--bind", scratch.toString(), scratch.toString()));
					BubblewrapReadView.applyReadDenials(command, policy, scratch, "Codex", "hook inspection");
					command.addAll(List.of("--clearenv", "--setenv", "PATH", "/usr/bin:/bin",
						"--setenv", "HOME", scratch.toString(),
						"--setenv", "TMPDIR", temporary.toString(), "--setenv", CODEX_HOME, nativeHome.toString(),
						"--chdir", project.toString()));
					command.addAll(bubblewrapVariables(executable, server));
					raw = HarnessProcessStarter.start(command, project, Map.of(), scope.executableFiles());
					deadline = TIMEOUT;
				}
				case CodexHookConfinement.CodexSandbox codexSandbox ->
				{
					List<Path> writable = new ArrayList<>(List.of(scratch));
					if (plugins.isEmpty())
						writable.add(nativeHome);
					else
						listed = ownerCopy(nativeHome, scratch, plugins.orElseThrow(), policy);
					raw = underCodexSandbox(server, listed, project, scratch, temporary, writable,
						codexSandbox.sandbox(), policy, environment, scope);
					deadline = SANDBOX_TIMEOUT;
				}
			}
			try (CodexProcess process = new CodexProcess(raw, scope, false, null))
			{
				JsonNode result = await(process, raw, project, deadline);
				Map<String, JsonNode> records = CodexPluginHooks.records(result, project);
				if (!listed.equals(nativeHome))
					renameDeclarations(records, listed, nativeHome);
				return records;
			}
		}
	}

	/**
	 * Starts the app-server under Codex's own sandbox, writing only the given paths and with no network.
	 *
	 * @param server the app-server's command
	 * @param listed the Codex home whose hooks the app-server lists
	 * @param project the project that determines which hooks Codex lists
	 * @param scratch the inspection's writable folder, which also becomes the app-server's {@code HOME}
	 * @param temporary the app-server's temporary folder
	 * @param writable the real paths that the app-server may write
	 * @param sandbox the native Codex executable and the settings that choose its Windows implementation
	 * @param policy the authenticated owner's filesystem policy
	 * @param environment the launcher environment
	 * @param scope services for the native process
	 * @return the started app-server
	 * @throws IOException if the sandbox cannot confine the app-server or the app-server cannot start
	 */
	private static Process underCodexSandbox(List<String> server, Path listed, Path project, Path scratch,
		Path temporary, List<Path> writable, CodexHookProcess.Sandbox sandbox, ParentPolicy policy,
		Map<String, String> environment, HarnessRunnerScope scope) throws IOException
	{
		Platform platform = sandbox.platform();
		List<String> command = new ArrayList<>(server);
		// Codex receives the settings' double quotes on Windows only when each argument is quoted for it
		if (platform.isWindows())
			command.replaceAll(CommandLineArguments::quote);
		ProcessBuilder builder = new ProcessBuilder(command).directory(project.toFile());
		Map<String, String> variables = builder.environment();
		variables.clear();
		variables.putAll(HarnessEnvironment.scrub(environment));
		variables.put("HOME", scratch.toString());
		variables.put(CODEX_HOME, listed.toString());
		variables.put("TMPDIR", temporary.toString());
		List<String> passed = new ArrayList<>(List.of("HOME", CODEX_HOME, "TMPDIR"));
		if (platform.isWindows())
		{
			for (String name : List.of("TEMP", "TMP"))
			{
				variables.put(name, temporary.toString());
				passed.add(name);
			}
		}
		else
		{
			variables.put("PATH", "/usr/bin:/bin");
			passed.add("PATH");
		}
		try
		{
			CodexHookProcess.confine(builder, writable, passed, scratch, sandbox, policy, scope.json());
		}
		catch (PolicyRefusal e)
		{
			throw new IOException(e.messageFor("Codex"), e);
		}
		return scope.executableFiles().run(builder);
	}

	/**
	 * Copies into scratch space the parts of the owner home that determine its plugin hooks and their trust: the
	 * configuration, the installation ID and the given plugin roots, leaving out every path that the owner is denied.
	 *
	 * @param home the owner home, which remains unchanged
	 * @param scratch the writable inspection directory
	 * @param plugins the real roots of the installed plugins to copy
	 * @param policy the authenticated owner's filesystem policy
	 * @return the copy's real path
	 * @throws IOException if the owner installation is not initialized, a plugin lies outside it, or a file cannot be
	 *   copied
	 */
	private static Path ownerCopy(Path home, Path scratch, List<Path> plugins, ParentPolicy policy) throws IOException
	{
		Path installationId = home.resolve(INSTALLATION_ID);
		Path configuration = home.resolve(CONFIGURATION);
		if (!Files.isRegularFile(installationId, NOFOLLOW_LINKS) || !Files.isRegularFile(configuration, NOFOLLOW_LINKS))
			throw new IOException("Codex has no initialized installation to inspect at " + home);
		for (Path file : List.of(installationId, configuration))
		{
			if (!policy.mayRead(file))
				throw new IOException("The owner cannot read the Codex installation's " + file.getFileName() + ": " + file);
		}
		Path copy = Files.createDirectory(scratch.resolve("home")).toRealPath();
		for (Path file : List.of(installationId, configuration))
		{
			try (InputStream in = Files.newInputStream(file, NOFOLLOW_LINKS))
			{
				Files.copy(in, copy.resolve(file.getFileName().toString()));
			}
		}
		Files.createDirectory(copy.resolve(STAGING));
		for (Path plugin : plugins)
		{
			if (!plugin.startsWith(home))
				throw new IOException("The Codex plugin used for hook approval lies outside the Codex home: " + plugin);
			FileTree.copy(plugin, copy.resolve(home.relativize(plugin).toString()), path -> denied(policy, path));
		}
		return copy;
	}

	/**
	 * Checks whether the owner is denied a path, counting a path whose policy cannot be resolved as denied, so that a
	 * copy leaves it out.
	 *
	 * @param policy the authenticated owner's filesystem policy
	 * @param path the path
	 * @return {@code true} if the owner may not read the path
	 */
	private static boolean denied(ParentPolicy policy, Path path)
	{
		try
		{
			return !policy.mayRead(path);
		}
		catch (IOException _)
		{
			return true;
		}
	}

	/**
	 * Names each hook declaration that Codex listed in a copy of a home by its path in the home itself.
	 *
	 * @param records the listed hook records by their native keys
	 * @param copy the copy that Codex listed
	 * @param home the home that the copy was made from
	 */
	private static void renameDeclarations(Map<String, JsonNode> records, Path copy, Path home)
	{
		for (JsonNode hook : records.values())
		{
			String declaration = hook.path("sourcePath").asString("");
			if (declaration.isEmpty() || !(hook instanceof ObjectNode object))
				continue;
			Path path = Path.of(declaration);
			if (path.startsWith(copy))
				object.put("sourcePath", home.resolve(copy.relativize(path).toString()).toString());
		}
	}

	/**
	 * Gives Codex scratch overlays for the writable files it expects in an initialized owner home.
	 *
	 * @param home the owner home that remains read-only
	 * @param scratch the writable inspection directory
	 * @param policy the authenticated owner's filesystem policy
	 * @return the sandbox mount arguments
	 * @throws IOException if the owner installation or scratch overlays are unavailable
	 */
	private static List<String> ownerOverlays(Path home, Path scratch, ParentPolicy policy) throws IOException
	{
		Path installationId = home.resolve(INSTALLATION_ID);
		Path staging = home.resolve(STAGING);
		if (!Files.isRegularFile(installationId, NOFOLLOW_LINKS) || !Files.isDirectory(staging))
			throw new IOException("Codex has no initialized installation to inspect at " + home);
		if (!policy.mayRead(installationId))
			throw new IOException("The owner cannot read the Codex installation ID: " + installationId);
		Path idCopy = scratch.resolve(INSTALLATION_ID);
		try (InputStream id = Files.newInputStream(installationId, NOFOLLOW_LINKS))
		{
			Files.copy(id, idCopy);
		}
		Path stagingCopy = Files.createDirectory(scratch.resolve("staging"));
		return List.of("--bind", idCopy.toString(), installationId.toString(),
			"--bind", stagingCopy.toString(), staging.toString());
	}

	/**
	 * Returns the bubblewrap options that set, inside a sandbox that starts with no variables, the variables that npm's
	 * launcher sets for its native program, followed by the given arguments.
	 *
	 * @param executable the native Codex program
	 * @param following  the arguments that follow the options
	 * @return the options, none for a Codex that npm did not install, and then {@code following}
	 */
	static List<String> bubblewrapVariables(HarnessExecutable executable, List<String> following)
	{
		List<String> arguments = new ArrayList<>();
		for (Map.Entry<String, String> variable : new TreeMap<>(executable.variables()).entrySet())
			arguments.addAll(List.of("--setenv", variable.getKey(), variable.getValue()));
		arguments.addAll(following);
		return arguments;
	}

	/**
	 * Checks both native launch executables before either can run.
	 *
	 * @param policy the authenticated owner's filesystem policy
	 * @param launcher the protected native sandbox launcher
	 * @param executable the native Codex executable
	 * @throws IOException if an executable is not readable within the owner's policy
	 */
	static void requireReadableExecutables(ParentPolicy policy, Path launcher, Path executable) throws IOException
	{
		for (Path path : List.of(launcher, executable))
		{
			if (!policy.mayRead(path))
				throw new IOException("The owner cannot read a Codex hook inspection executable: " + path);
		}
	}

	/**
	 * Bounds the native handshake and hook inspection by the same deadline.
	 *
	 * @param process the app-server client
	 * @param raw the underlying process, which must stop at the deadline
	 * @param project the directory to inspect
	 * @param deadline how long the handshake and the inspection may take
	 * @return the native response
	 * @throws IOException if the native call fails, times out or is interrupted
	 */
	private static JsonNode await(CodexProcess process, Process raw, Path project, Duration deadline)
		throws IOException
	{
		FutureTask<JsonNode> call = new FutureTask<>(() -> process.inspectHooks(project));
		Thread.startVirtualThread(call);
		try
		{
			return call.get(deadline.toMillis(), TimeUnit.MILLISECONDS);
		}
		catch (InterruptedException e)
		{
			raw.destroyForcibly();
			Thread.currentThread().interrupt();
			throw new IOException("Interrupted while inspecting Codex hooks", e);
		}
		catch (TimeoutException e)
		{
			raw.destroyForcibly();
			throw new IOException("Codex did not return hook state within the inspection deadline", e);
		}
		catch (ExecutionException e)
		{
			raw.destroyForcibly();
			throw new IOException("Codex hook inspection failed", e.getCause());
		}
		finally
		{
			call.cancel(true);
		}
	}

	/**
	 * Prevents instantiation of this utility class.
	 */
	private CodexHookInspection()
	{
	}
}
