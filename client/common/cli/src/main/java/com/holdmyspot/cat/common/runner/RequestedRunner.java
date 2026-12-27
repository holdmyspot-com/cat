package com.holdmyspot.cat.common.runner;

import com.holdmyspot.cat.common.JvmScope;
import com.holdmyspot.cat.common.BoundedInput;
import com.holdmyspot.cat.common.HarnessExecutable;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.runner.policy.ParentPolicy;
import com.holdmyspot.cat.common.runner.policy.PolicyRefusal;
import com.holdmyspot.cat.common.runner.policy.RealPaths;
import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

/**
 * Starts the runner launcher of a resolved artifact, which runs the artifact that holds it, and writes its
 * diagnostics into the broker's private response directory.
 *
 * @param scope    the borrowed process scope, which the caller closes
 * @param artifact the root of the selected artifact
 * @param launcher the runner launcher in the artifact's {@code bin} directory
 * @param prefix   command arguments preceding runner options
 */
public record RequestedRunner(JvmScope scope, Path artifact, Path launcher, List<String> prefix)
{
	private static final String OUTPUT_FILE = "runner.stdout";
	/**
	 * Creates a runner target.
	 *
	 * @param scope    the borrowed process scope, which the caller closes
	 * @param artifact the root of the selected artifact
	 * @param launcher the runner launcher in the artifact's {@code bin} directory
	 * @param prefix   command arguments preceding runner options
	 */
	public RequestedRunner
	{
		requireThat(scope, "scope").isNotNull();
		requireThat(artifact, "artifact").isNotNull();
		requireThat(launcher, "launcher").isNotNull();
		prefix = List.copyOf(prefix);
	}

	/**
	 * A runner selected by the host, with its launch environment fixed.
	 *
	 * @param artifact     the selected artifact
	 * @param launcher     the runner launcher
	 * @param start        starts the selected runner
	 * @param programCheck checks the harness program that the runner starts
	 */
	public record Selection(Path artifact, Path launcher, Start start, ProgramCheck programCheck)
	{
		/**
		 * Creates a selected runner.
		 *
		 * @param artifact     the absolute artifact path
		 * @param launcher     the absolute launcher path
		 * @param start        starts the selected runner
		 * @param programCheck checks the harness program that the runner starts
		 * @throws NullPointerException     if any argument is null
		 * @throws IllegalArgumentException if a path is relative
		 */
		public Selection
		{
			requireThat(artifact, "artifact").isNotNull().isAbsolute();
			requireThat(launcher, "launcher").isNotNull().isAbsolute();
			requireThat(start, "start").isNotNull();
			requireThat(programCheck, "programCheck").isNotNull();
		}

		/**
		 * Checks the installation and the runtime its launcher will execute against the owner's sandbox.
		 *
		 * @param readings the individual owner policies, before intersection
		 * @throws IOException if the installation or its runtime cannot be validated
		 * @throws PolicyRefusal if an owner policy may let the owner's commands change the installation or its runtime
		 */
		public void requireTrusted(List<ParentPolicy> readings) throws IOException, PolicyRefusal
		{
			List<ParentPolicy> policies = readings.stream().filter(ParentPolicy::sandboxed).distinct().toList();
			if (policies.isEmpty())
				return;

			requireTrustedTree(artifact, policies);
			Path bin = artifact.resolve(PluginDirectory.BIN);
			requireTrustedTree(bin, policies);
			Path realBin = bin.toRealPath();
			Path realLauncher = launcher.toRealPath();
			if (!realLauncher.getParent().equals(realBin))
				throw new IOException("The selected runner " + launcher + " does not run from " + bin);
			Platform platform = Platform.current();
			Path runtime = RuntimeBinding.readUsable(artifact, platform);
			requireTrustedTree(runtime, policies);
			String java = "java";
			if (platform.isWindows())
				java += ".exe";
			requireTrustedTree(runtime.resolve(PluginDirectory.BIN).resolve(java), policies);

			requireTrustedLinks(realBin, policies);
			Path realRuntime = runtime.toRealPath();
			if (!realRuntime.startsWith(realBin))
				requireTrustedLinks(realRuntime, policies);
		}

		/**
		 * Starts the fixed comparison operation after the broker has authenticated the selected installation and
		 * supplied the owner policy. The launch is sent through the private child pipe.
		 *
		 * @param launch the broker-authorized comparison
		 * @param directory the broker-owned response directory
		 * @return the native observations
		 * @throws IOException if startup, the native comparison or result validation fails
		 * @throws InterruptedException if the owner broker interrupts the comparison
		 */
		public HookComparisonResult compareHooks(HookComparisonLaunch launch, Path directory)
			throws IOException, InterruptedException
		{
			JsonMapper json = JsonMapper.builder().build();
			try (TemporaryDirectories cleanup = new TemporaryDirectories())
			{
				Path output = cleanup.add(Files.createTempDirectory(directory, "hook-runner-"));
				try (Process process = start.run(List.of(HookComparisonLaunch.OPTION), output))
				{
					try
					{
						try (OutputStream stream = process.getOutputStream())
						{
							launch.write(json, stream);
						}
						if (process.waitFor() != 0)
						{
							String reason = BoundedInput.readUtf8(output.resolve(RequestedSessionStarter.ERROR_FILE),
								65_536, "Codex comparison error").strip();
							throw new IOException("Codex could not compare the hooks. " + reason);
						}
						try
						{
							return HookComparisonResult.parse(json.readTree(BoundedInput.readUtf8(output.resolve(OUTPUT_FILE),
								HookComparisonResult.MAXIMUM_BYTES, "Codex comparison result")));
						}
						catch (JacksonException e)
						{
							throw new IOException("The Codex comparison runner returned invalid JSON", e);
						}
					}
					finally
					{
						if (process.isAlive())
							HarnessProcessTermination.stopRunner(process);
					}
				}
			}
		}

		/**
		 * Checks a path as reached, and the directories that control any symbolic links in its name.
		 *
		 * @param path the path used by the launcher
		 * @param policies the owner's sandbox policies
		 * @throws IOException if a path cannot be resolved
		 * @throws PolicyRefusal if any of the policies lets the owner write the path or a directory that holds one of its
		 *   links, or may let the owner write more than CAT read while its protected sources hold neither
		 */
		private static void requireTrustedTree(Path path, List<ParentPolicy> policies)
			throws IOException, PolicyRefusal
		{
			for (ParentPolicy policy : policies)
			{
				policy.requireTrustedTree(path);
				policy.requireTrustedDespiteUnreadWrites(path);
			}
			for (Path folder : RealPaths.findLinkFolders(path))
			{
				for (ParentPolicy policy : policies)
					policy.requireTrustedDespiteUnreadWrites(folder);
			}
		}

		/**
		 * Checks targets of links below a real installation directory. Packaged Java or application files can be
		 * reached through a link even when the containing installation is read-only.
		 *
		 * @param root the canonical directory
		 * @param policies the owner's sandbox policies
		 * @throws IOException if a path cannot be resolved
		 * @throws PolicyRefusal if any of the policies may let the owner change a link target
		 */
		private static void requireTrustedLinks(Path root, List<ParentPolicy> policies) throws IOException, PolicyRefusal
		{
			try (Stream<Path> files = Files.walk(root))
			{
				for (Path link : files.filter(Files::isSymbolicLink).toList())
				{
					// A link that returns into the directory through a link outside it can be pointed elsewhere there
					boolean staysInside = RealPaths.resolve(link).startsWith(root) &&
						RealPaths.findLinkFolders(link).stream().allMatch(folder -> folder.startsWith(root));
					if (!staysInside)
						requireTrustedTree(link, policies);
				}
			}
			catch (UncheckedIOException e)
			{
				throw e.getCause();
			}
		}

		/**
		 * Checks a native comparison source and any links it uses against all owner policy readings.
		 *
		 * @param source the native source selected by the broker
		 * @param readings the individual authenticated owner policies
		 * @throws IOException if a path or link cannot be checked
		 * @throws PolicyRefusal if the owner could modify the source
		 */
		public static void requireTrustedSource(Path source, List<ParentPolicy> readings)
			throws IOException, PolicyRefusal
		{
			requireTrustedTree(source, readings);
			if (Files.isDirectory(source))
				requireTrustedLinks(source.toRealPath(), readings);
		}
	}

	/**
	 * Starts an already selected runner.
	 */
	@FunctionalInterface
	public interface Start
	{
		/**
		 * Starts the runner.
		 *
		 * @param arguments the runner options
		 * @param directory the response directory
		 * @return the runner's process
		 * @throws IOException if the process cannot start
		 */
		Process run(List<String> arguments, Path directory) throws IOException;
	}

	/**
	 * Checks the harness program that a selected runner starts against the owner's sandbox.
	 */
	@FunctionalInterface
	public interface ProgramCheck
	{
		/**
		 * The check of a harness whose program CAT does not check.
		 */
		ProgramCheck UNCHECKED = _ -> Optional.empty();

		/**
		 * Checks the program.
		 *
		 * @param readings the individual owner policies, before intersection
		 * @return the real path of the file that the check accepted, which the caller has the runner start without
		 *   searching its path again, or empty if nothing was checked
		 * @throws IOException   if the program cannot be resolved
		 * @throws PolicyRefusal if an owner policy may let the owner's commands change the program
		 */
		Optional<Path> requireTrusted(List<ParentPolicy> readings) throws IOException, PolicyRefusal;

		/**
		 * Returns the check of the program that a server has a runner start, which it finds on the runner's search path.
		 * When an owner policy has a sandbox, the check refuses a name of which the search finds no file by an absolute
		 * path, since the runner would then resolve the name in a folder of its own.
		 *
		 * @param program     the program's name
		 * @param environment the environment of the runner
		 * @return the check, which refuses as {@link RequestedRunner#requireTrustedProgram} does
		 * @throws NullPointerException if any of the arguments are null
		 */
		static ProgramCheck onSearchPath(String program, Map<String, String> environment)
		{
			requireThat(program, "program").isNotNull();
			Map<String, String> copy = Map.copyOf(environment);
			return readings ->
			{
				if (readings.stream().noneMatch(ParentPolicy::sandboxed))
					return Optional.empty();

				Path found = Path.of(Platform.current().findProgram(program, copy));
				if (!found.isAbsolute())
				{
					throw new PolicyRefusal("CAT cannot tell which file " + program + " names, because no folder that " +
						"PATH names by an absolute path holds it", "Put the folder that holds " + program + " on PATH by its " +
						"absolute path, then start a new session");
				}
				requireTrustedProgram(found, copy, readings);
				return Optional.of(found.toRealPath());
			};
		}
	}

	/**
	 * Checks that the owner's commands cannot have changed a harness program that CAT starts: the path by which it is
	 * reached, the folders that control the symbolic links in that path, and the files that the program runs from. A
	 * policy under which the commands may write more than CAT read shows nothing, so it refuses too.
	 *
	 * @param program     the absolute path by which the program is reached
	 * @param environment the environment of the process that starts the program
	 * @param readings    the individual owner policies, before intersection
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code program} is relative and an owner policy has a sandbox
	 * @throws IOException              if the program cannot be resolved
	 * @throws PolicyRefusal            if an owner policy may let the owner's commands change the program
	 */
	public static void requireTrustedProgram(Path program, Map<String, String> environment,
		List<ParentPolicy> readings) throws IOException, PolicyRefusal
	{
		requireThat(program, "program").isNotNull();
		List<ParentPolicy> policies = readings.stream().filter(ParentPolicy::sandboxed).distinct().toList();
		if (policies.isEmpty())
			return;

		Selection.requireTrustedTree(program, policies);
		HarnessExecutable executable = HarnessExecutable.resolve(program, Platform.current(), environment);
		for (ParentPolicy policy : policies)
			policy.requireTrustedProgramDespiteUnreadWrites(executable);
	}

	/**
	 * Selects the installed runner for a harness.
	 */
	@FunctionalInterface
	public interface Resolver extends RequestedSessionStarter
	{
		/**
		 * Selects the runner without starting it.
		 *
		 * @param harness the requested harness
		 * @return the selected runner
		 * @throws IOException if the runner cannot be resolved
		 */
		Selection select(String harness) throws IOException;

		@Override
		default Process start(String harness, List<String> arguments, Path directory) throws IOException
		{
			return select(harness).start().run(arguments, directory);
		}
	}

	/**
	 * Binds this runner's host environment so the broker can reuse the same selected runner.
	 *
	 * @param environment  the host environment
	 * @param programCheck checks the harness program that the runner starts
	 * @return the selected runner
	 */
	public Selection select(Map<String, String> environment, ProgramCheck programCheck)
	{
		Map<String, String> copy = Map.copyOf(environment);
		return new Selection(artifact, launcher, (arguments, directory) -> start(arguments, directory, copy),
			programCheck);
	}

	/**
	 * Reads a target from an artifact resolver's scalar result.
	 *
	 * @param scope the borrowed process scope
	 * @param result the resolver's {@code artifact=} and {@code runner=} lines
	 * @param prefix command arguments preceding runner options
	 * @return the target
	 * @throws IOException if either required location is missing
	 */
	public static RequestedRunner resolved(JvmScope scope, String result, List<String> prefix) throws IOException
	{
		List<Path> paths = locations(result);
		return new RequestedRunner(scope, paths.get(0), paths.get(1), prefix);
	}

	/**
	 * Reads the locations in an artifact resolver's scalar result.
	 *
	 * @param result the resolver's {@code artifact=} and {@code runner=} lines
	 * @return the artifact, then its runner launcher
	 * @throws NullPointerException if {@code result} is null
	 * @throws IOException          if either required location is missing
	 */
	static List<Path> locations(String result) throws IOException
	{
		requireThat(result, "result").isNotNull();
		Path artifact = null;
		Path runner = null;
		for (String line : result.lines().toList())
		{
			if (line.startsWith("artifact="))
				artifact = Path.of(line.substring("artifact=".length()));
			if (line.startsWith("runner="))
				runner = Path.of(line.substring("runner=".length()));
		}
		if (artifact == null || runner == null)
			throw new IOException("Artifact resolver returned no artifact or runner location");
		return List.of(artifact, runner);
	}

	/**
	 * Starts the child runner with a host environment and file-backed diagnostics. The runner's stdout and stderr are
	 * written to two new files in the response directory, so they are not read from the returned process, whose
	 * {@code waitFor} methods return once the files hold the runner's output. This process writes the files, so they
	 * stop growing if it ends.
	 *
	 * @param arguments   runner options selected by the broker
	 * @param directory   the response directory
	 * @param environment the host environment, never the session command environment
	 * @return the child runner
	 * @throws NullPointerException       if {@code arguments}, {@code directory} or {@code environment} is null
	 * @throws IllegalArgumentException   if {@code directory} is not a directory
	 * @throws FileAlreadyExistsException if something, such as a symbolic link, exists at one of the two files, in
	 *                                    which case the runner does not start
	 * @throws IOException                if a file cannot be created or the runner cannot start
	 */
	public Process start(List<String> arguments, Path directory, Map<String, String> environment) throws IOException
	{
		requireThat(arguments, "arguments").isNotNull();
		requireThat(directory, "directory").isDirectory();
		requireThat(environment, "environment").isNotNull();
		List<String> command = new ArrayList<>();
		command.add(launcher.toString());
		command.addAll(prefix);
		command.addAll(arguments);
		ProcessBuilder builder = new ProcessBuilder(command).directory(directory.toFile());
		builder.environment().clear();
		builder.environment().putAll(environment);
		return LoggedProcess.start(scope.executableFiles(), builder, directory.resolve(OUTPUT_FILE),
			directory.resolve(RequestedSessionStarter.ERROR_FILE));
	}
}
