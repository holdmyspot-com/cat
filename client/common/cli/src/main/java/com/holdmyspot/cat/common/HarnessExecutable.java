package com.holdmyspot.cat.common;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.ISO_8859_1;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.AccessDeniedException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The native program that starts a harness, Codex or Claude Code, whether the harness is installed as a native
 * executable or by npm. CAT starts the native program itself, with the variables that npm's launcher would set, because
 * the launcher needs {@code node}, which CAT's confined launches do not find, and on Windows it is a batch file, to
 * which Java cannot pass quoted arguments.
 * <ul>
 *   <li>A native executable is started as it is found.</li>
 *   <li>Codex's npm package, {@code @openai/codex}, puts on {@code PATH} a link to its {@code bin/codex.js}, or on
 *   Windows a shim that runs it. The native program is {@code vendor/<target>/bin/codex} ({@code codex.exe} on
 *   Windows) of the platform package {@code @openai/codex-<platform>}, which Node.js finds in the
 *   {@code node_modules} folders of the package and its ancestors, or else of the package itself. As
 *   {@code codex.js} does, CAT sets {@code CODEX_MANAGED_PACKAGE_ROOT} to the package's real folder and exactly one
 *   of {@code CODEX_MANAGED_BY_NPM}, {@code CODEX_MANAGED_BY_BUN}, {@code CODEX_MANAGED_BY_PNPM} and
 *   {@code CODEX_MANAGED_BY_VITE_PLUS}, for the package manager that installed the package, to {@code 1}, and removes
 *   the other three.</li>
 *   <li>Claude Code's npm package, {@code @anthropic-ai/claude-code}, replaces its {@code bin/claude.exe} with the
 *   native program when its install script runs, so its link is native on Linux and macOS; on Windows its shim is
 *   replaced with that file. A file that is still the package's placeholder, because install scripts did not run, is
 *   refused.</li>
 * </ul>
 * <b>Thread Safety:</b> This class is immutable.
 */
public final class HarnessExecutable
{
	/**
	 * The variable that names Codex's npm package folder.
	 */
	private static final String PACKAGE_ROOT = "CODEX_MANAGED_PACKAGE_ROOT";
	/**
	 * The variable that says that npm installed Codex, which {@code codex.js} sets when it finds no other package
	 * manager.
	 */
	private static final String MANAGED_BY_NPM = "CODEX_MANAGED_BY_NPM";
	/**
	 * The variables that name the package manager that installed Codex, of which {@code codex.js} sets exactly one.
	 */
	private static final List<String> MANAGED_BY = List.of(MANAGED_BY_NPM, "CODEX_MANAGED_BY_BUN",
		"CODEX_MANAGED_BY_PNPM", "CODEX_MANAGED_BY_VITE_PLUS");
	/**
	 * The name of Codex's npm package.
	 */
	private static final String CODEX_PACKAGE = "@openai/codex";
	/**
	 * The most of a program that is read to tell a launcher or a placeholder from a native executable.
	 */
	private static final int MAXIMUM_HEAD_BYTES = 8192;
	/**
	 * The most of a {@code package.json} that is read.
	 */
	private static final int MAXIMUM_MANIFEST_BYTES = 1024 * 1024;
	/**
	 * How the placeholder that Claude Code's npm package publishes as {@code bin/claude.exe} starts, until its install
	 * script replaces it with the native program.
	 */
	private static final String CLAUDE_PLACEHOLDER = "echo \"Error: claude native binary not installed.\"";
	/**
	 * A path that a shim of npm or pnpm starts, relative to the shim's folder: {@code %dp0%\...} in a batch file, and
	 * {@code $basedir/...} in a PowerShell or POSIX shell script.
	 */
	private static final Pattern SHIM_TARGET = Pattern.compile("(?:%dp0%|%~dp0|\\$basedir)[\\\\/]?([^\"'\\s%*]+)");
	/**
	 * The path components that a shim of Codex's npm package ends its target with.
	 */
	private static final List<String> CODEX_SCRIPT = List.of("@openai", "codex", "bin", "codex.js");
	/**
	 * The path components that a shim of Claude Code's npm package ends its target with.
	 */
	private static final List<String> CLAUDE_PROGRAM = List.of("@anthropic-ai", "claude-code", "bin", "claude.exe");
	/**
	 * How a Bun user agent names Bun, as {@code codex.js} matches it.
	 */
	private static final Pattern BUN_USER_AGENT = Pattern.compile("\\bbun/");
	private static final JsonMapper JSON = JsonMapper.builder().build();

	private final Path program;
	private final boolean isNative;
	private final Optional<Path> packageFolder;
	/**
	 * The paths that resolution followed to {@link #program}, as {@link #resolutionPaths()} returns them.
	 */
	private final List<Path> resolutionPaths;
	private final Map<String, String> variables;
	private final Platform platform;

	/**
	 * Creates the program to start.
	 *
	 * @param program         the program to start
	 * @param isNative        {@code true} if {@code program} is the program as it was found
	 * @param packageFolder   the folder of the npm package whose files run, or empty for a native install
	 * @param resolutionPaths the paths that {@link #resolutionPaths()} returns
	 * @param variables       the variables that npm's launcher would set, or empty if it sets none
	 * @param platform        the platform that runs the program
	 */
	private HarnessExecutable(Path program, boolean isNative, Optional<Path> packageFolder, List<Path> resolutionPaths,
		Map<String, String> variables, Platform platform)
	{
		this.program = program;
		this.isNative = isNative;
		this.packageFolder = packageFolder;
		this.resolutionPaths = List.copyOf(resolutionPaths);
		this.variables = Map.copyOf(variables);
		this.platform = platform;
	}

	/**
	 * Finds a harness's program as {@link Platform#findProgram} does and resolves it as {@link #resolve} does.
	 *
	 * @param program     the program's name or path, such as {@code codex}
	 * @param platform    the platform that runs the program
	 * @param environment the environment of the process that starts the program
	 * @return the program to start; a name that the search does not find is started as it is
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code program} is blank
	 * @throws IOException              if the program is npm's launcher and its native program is missing, or is
	 *                                  Claude Code's placeholder, or cannot be read
	 */
	public static HarnessExecutable find(String program, Platform platform, Map<String, String> environment)
		throws IOException
	{
		requireThat(platform, "platform").isNotNull();
		String found = platform.findProgram(program, environment);
		Path path;
		try
		{
			path = Path.of(found);
		}
		catch (InvalidPathException _)
		{
			// The platform cannot name the program, so it has no file to resolve
			return new HarnessExecutable(Path.of(program.strip()), true, Optional.empty(), List.of(), Map.of(), platform);
		}
		return resolve(path, platform, environment);
	}

	/**
	 * Resolves the program that starts a harness to the native program to start.
	 *
	 * @param program     the program that CAT found, such as the {@code codex} on {@code PATH}, or that it recorded
	 * @param platform    the platform that runs the program
	 * @param environment the environment of the process that starts the program, from which npm's launcher would tell
	 *                    which package manager installed Codex
	 * @return the program to start; a relative path, a path that does not exist, a file that the user may not read and
	 *   a native executable are started as they are
	 * @throws NullPointerException if any of the arguments are null
	 * @throws IOException          if the program is Codex's npm launcher and the native program of its platform
	 *                              package is missing, the message is Codex's own; if it is Claude Code's placeholder,
	 *                              the message names it and says to reinstall Claude Code with install scripts enabled;
	 *                              or if the program cannot be read
	 */
	public static HarnessExecutable resolve(Path program, Platform platform, Map<String, String> environment)
		throws IOException
	{
		requireThat(program, "program").isNotNull();
		requireThat(platform, "platform").isNotNull();
		requireThat(environment, "environment").isNotNull();
		HarnessExecutable asFound = new HarnessExecutable(program, true, Optional.empty(), List.of(), Map.of(), platform);
		if (!program.isAbsolute() || !Files.isRegularFile(program))
			return asFound;

		Path real = program.toRealPath();
		Map<String, String> variables = platform.environment(environment);
		Path folder = program.toAbsolutePath().normalize().getParent();
		if (isCodexScript(real))
			return codex(real.getParent().getParent(), folder, List.of(program), platform, variables);
		String head;
		try
		{
			head = head(real);
		}
		catch (AccessDeniedException _)
		{
			// A program that the user may run but not read is not a script that a launcher starts
			return asFound;
		}
		if (head.startsWith(CLAUDE_PLACEHOLDER))
			throw claudePlaceholder(real);
		// A native executable holds bytes that a script does not
		if (head.indexOf('\0') >= 0)
			return asFound;
		for (Path target : shimTargets(head, folder))
		{
			if (!Files.isRegularFile(target))
				continue;
			Path realTarget = target.toRealPath();
			if (target.getFileName().toString().equals(CODEX_SCRIPT.getLast()))
			{
				if (isCodexScript(realTarget))
				{
					return codex(realTarget.getParent().getParent(), target.getParent(), List.of(program, target), platform,
						variables);
				}
				continue;
			}
			if (head(realTarget).startsWith(CLAUDE_PLACEHOLDER))
				throw claudePlaceholder(realTarget);
			return new HarnessExecutable(target, false, Optional.of(realTarget.getParent().getParent()),
				List.of(program, target), Map.of(), platform);
		}
		return asFound;
	}

	/**
	 * Returns the program to start.
	 *
	 * @return the native program, or the program as it was found if it is native or not recognized
	 */
	public Path program()
	{
		return program;
	}

	/**
	 * Indicates whether the program as it was found is the one to start.
	 *
	 * @return {@code true} for a native install, or a program that is not recognized as npm's; {@code false} if
	 *   {@link #program()} replaces npm's launcher or shim
	 */
	public boolean isNative()
	{
		return isNative;
	}

	/**
	 * Returns the folder of the npm package whose files run: for Codex, the platform package that holds the native
	 * program and the helpers that it starts, and for Claude Code, its package.
	 *
	 * @return the folder's real path, or empty for a native install
	 */
	public Optional<Path> packageFolder()
	{
		return packageFolder;
	}

	/**
	 * Returns the paths that resolution followed from the program as it was found to the program to start, each as it was
	 * named before any symbolic link in it was resolved: npm's command or shim, the program or script that a shim names,
	 * and the {@code node_modules} entry of Codex's platform package. Whoever retargets a link on the way to one of them
	 * changes which program runs.
	 *
	 * @return the absolute paths, or an empty list for a program that is started as it is found
	 */
	public List<Path> resolutionPaths()
	{
		return resolutionPaths;
	}

	/**
	 * Returns the variables that npm's launcher would set for the program.
	 *
	 * @return the variables by name, empty unless the program is Codex's npm install
	 */
	public Map<String, String> variables()
	{
		return variables;
	}

	/**
	 * Sets in a process environment the variables that npm's launcher would set, and removes the variables of the
	 * package managers that it would remove. The environment of a native install is left as it is.
	 *
	 * @param environment the environment of the process that runs {@link #program()}, which is changed
	 * @throws NullPointerException if {@code environment} is null
	 */
	public void applyTo(Map<String, String> environment)
	{
		requireThat(environment, "environment").isNotNull();
		if (variables.isEmpty())
			return;
		// Windows matches a variable's name regardless of case, so an inherited spelling in another case still counts
		if (platform.isWindows())
		{
			environment.keySet().removeIf(name -> MANAGED_BY.stream().anyMatch(name::equalsIgnoreCase) ||
				name.equalsIgnoreCase(PACKAGE_ROOT));
		}
		else
			MANAGED_BY.forEach(environment::remove);
		environment.putAll(variables);
	}

	/**
	 * Returns a process environment with the changes of {@link #applyTo}.
	 *
	 * @param environment the environment of the process that runs {@link #program()}
	 * @return a copy with the changes, or {@code environment} for a native install
	 * @throws NullPointerException if {@code environment} is null
	 */
	public Map<String, String> environment(Map<String, String> environment)
	{
		requireThat(environment, "environment").isNotNull();
		if (variables.isEmpty())
			return environment;
		Map<String, String> copy = new HashMap<>(environment);
		applyTo(copy);
		return copy;
	}

	@Override
	public String toString()
	{
		return program.toString();
	}

	/**
	 * Indicates whether a file is the launcher of Codex's npm package: {@code bin/codex.js} of a package whose
	 * {@code package.json} names {@code @openai/codex}.
	 *
	 * @param file a real path
	 * @return {@code true} if it is the launcher
	 * @throws IOException if the package's {@code package.json} cannot be read
	 */
	private static boolean isCodexScript(Path file) throws IOException
	{
		Path bin = file.getParent();
		if (!file.getFileName().toString().equals(CODEX_SCRIPT.getLast()) || bin == null ||
			bin.getParent() == null || !bin.getFileName().toString().equals("bin"))
		{
			return false;
		}
		return packageName(bin.getParent()).equals(Optional.of(CODEX_PACKAGE));
	}

	/**
	 * Returns the name that a package's {@code package.json} gives it.
	 *
	 * @param folder the package's folder
	 * @return the name, or empty if the folder has no {@code package.json} or it names none
	 * @throws IOException if the file cannot be read
	 */
	private static Optional<String> packageName(Path folder) throws IOException
	{
		Path manifest = folder.resolve("package.json");
		if (!Files.isRegularFile(manifest))
			return Optional.empty();
		try
		{
			JsonNode name = JSON.readTree(BoundedInput.readUtf8(manifest, MAXIMUM_MANIFEST_BYTES, "package.json")).
				path("name");
			if (!name.isString())
				return Optional.empty();
			return Optional.of(name.asString());
		}
		catch (JacksonException _)
		{
			// A manifest that is not JSON names no package
			return Optional.empty();
		}
	}

	/**
	 * Returns the native program that Codex's npm launcher would start, as {@code codex.js} finds it.
	 *
	 * @param root             the real folder of the {@code @openai/codex} package
	 * @param entryFolder      the folder of the path through which the launcher was found, which {@code codex.js}
	 *                         also searches for the package manager's records
	 * @param entryPaths       the paths through which the launcher was found, each before its links are resolved
	 * @param platform         the platform that runs the program
	 * @param environment      the environment of the process that starts the program
	 * @return the native program and its variables
	 * @throws IOException if the native program is missing; the message is Codex's own
	 */
	private static HarnessExecutable codex(Path root, Path entryFolder, List<Path> entryPaths, Platform platform,
		Map<String, String> environment) throws IOException
	{
		String target = target(platform);
		String platformPackage = CODEX_PACKAGE + "-" + npmPlatform(platform);
		List<Path> resolutionPaths = new ArrayList<>(entryPaths);
		Path packageFolder = root;
		Optional<Path> found = nodePackage(root, platformPackage);
		if (found.isPresent())
		{
			resolutionPaths.add(found.orElseThrow());
			packageFolder = found.orElseThrow().toRealPath();
		}
		Path vendor = packageFolder.resolve("vendor");
		String name = "codex";
		if (platform.isWindows())
			name += ".exe";
		Path program = vendor.resolve(target).resolve("bin").resolve(name);
		PackageManager manager = packageManager(root, entryFolder, environment);
		if (!Files.exists(program))
		{
			throw new IOException("Missing optional dependency " + platformPackage + ". Reinstall Codex: " +
				manager.updateCommand);
		}
		Map<String, String> variables = new LinkedHashMap<>();
		variables.put(PACKAGE_ROOT, root.toString());
		variables.put(manager.variable, "1");
		return new HarnessExecutable(program, false, Optional.of(packageFolder), resolutionPaths, variables, platform);
	}

	/**
	 * Returns the target triple of Codex's native program for a platform.
	 *
	 * @param platform the platform
	 * @return the triple
	 */
	private static String target(Platform platform)
	{
		return switch (platform)
		{
			case LINUX_X64 -> "x86_64-unknown-linux-musl";
			case LINUX_ARM64 -> "aarch64-unknown-linux-musl";
			case MACOS_X64 -> "x86_64-apple-darwin";
			case MACOS_ARM64 -> "aarch64-apple-darwin";
			case WINDOWS_X64 -> "x86_64-pc-windows-msvc";
			case WINDOWS_ARM64 -> "aarch64-pc-windows-msvc";
		};
	}

	/**
	 * Returns how Codex's platform packages name a platform.
	 *
	 * @param platform the platform
	 * @return the name after {@code @openai/codex-}
	 */
	private static String npmPlatform(Platform platform)
	{
		return switch (platform)
		{
			case LINUX_X64 -> "linux-x64";
			case LINUX_ARM64 -> "linux-arm64";
			case MACOS_X64 -> "darwin-x64";
			case MACOS_ARM64 -> "darwin-arm64";
			case WINDOWS_X64 -> "win32-x64";
			case WINDOWS_ARM64 -> "win32-arm64";
		};
	}

	/**
	 * Finds a package as Node.js resolves it from a module of another package: in the {@code node_modules} folder of
	 * the module's folder and of each of its ancestors that is not itself a {@code node_modules} folder.
	 *
	 * @param root the real folder of the package whose {@code bin/codex.js} resolves the package
	 * @param name the package's name
	 * @return the folder of the first match that holds a {@code package.json}, as a {@code node_modules} folder names
	 *   it, which may be through a symbolic link, or empty if none does
	 */
	private static Optional<Path> nodePackage(Path root, String name)
	{
		for (Path folder = root.resolve("bin"); folder != null; folder = folder.getParent())
		{
			Path folderName = folder.getFileName();
			if (folderName != null && folderName.toString().equals("node_modules"))
				continue;
			Path candidate = folder.resolve("node_modules").resolve(name);
			if (Files.isRegularFile(candidate.resolve("package.json")))
				return Optional.of(candidate);
		}
		return Optional.empty();
	}

	/**
	 * Returns the package manager that installed Codex, as {@code codex.js} detects it.
	 *
	 * @param root        the real folder of the {@code @openai/codex} package
	 * @param entryFolder the folder of the path through which the launcher was found
	 * @param environment the environment of the process that starts the program
	 * @return the package manager
	 */
	private static PackageManager packageManager(Path root, Path entryFolder, Map<String, String> environment)
	{
		for (Path start : new LinkedHashSet<>(List.of(root, entryFolder)))
		{
			Path filesystemRoot = start.getRoot();
			for (Path folder = start; folder != null && !folder.equals(filesystemRoot); folder = folder.getParent())
			{
				if (isVitePlusInstall(folder, root))
					return PackageManager.VITE_PLUS;
				if (isPnpmInstall(folder.resolve("node_modules"), root))
					return PackageManager.PNPM;
			}
			if (filesystemRoot != null && isPnpmInstall(filesystemRoot.resolve("node_modules"), root))
				return PackageManager.PNPM;
		}
		if (BUN_USER_AGENT.matcher(environment.getOrDefault("npm_config_user_agent", "")).find() ||
			environment.getOrDefault("npm_execpath", "").contains("bun"))
		{
			return PackageManager.BUN;
		}
		String scripts = root.resolve("bin").toString();
		if (scripts.contains(".bun/install/global") || scripts.contains(".bun\\install\\global"))
			return PackageManager.BUN;
		return PackageManager.NPM;
	}

	/**
	 * Indicates whether pnpm installed the Codex package into a {@code node_modules} folder.
	 *
	 * @param modules the {@code node_modules} folder
	 * @param root    the real folder of the {@code @openai/codex} package
	 * @return {@code true} if the folder holds pnpm's records and its {@code @openai/codex} is the package
	 */
	private static boolean isPnpmInstall(Path modules, Path root)
	{
		return Files.exists(modules.resolve(".modules.yaml")) && isPackage(modules.resolve(CODEX_PACKAGE), root);
	}

	/**
	 * Indicates whether Vite+ installed the Codex package: a {@code packages} folder whose
	 * {@code @openai/codex.json} records the active installation of {@code @openai/codex}, whose {@code node_modules}
	 * holds the package.
	 *
	 * @param packages a folder that may be Vite+'s {@code packages} folder
	 * @param root     the real folder of the {@code @openai/codex} package
	 * @return {@code true} if Vite+'s records name the package
	 */
	private static boolean isVitePlusInstall(Path packages, Path root)
	{
		Path packagesName = packages.getFileName();
		if (packagesName == null || !packagesName.toString().equals("packages"))
			return false;
		Path metadata = packages.resolve("@openai/codex.json");
		if (!Files.isRegularFile(metadata))
			return false;
		try
		{
			JsonNode record = JSON.readTree(BoundedInput.readUtf8(metadata, MAXIMUM_MANIFEST_BYTES, "codex.json"));
			if (!record.path("name").asString("").equals(CODEX_PACKAGE))
				return false;
			// Older installations record no ID or append one that starts with # to the package's name, and newer ones
			// put the installation in a folder named after the ID
			String installId = record.path("installId").asString("");
			Path installation;
			if (installId.startsWith("#"))
				installation = packages.resolve(CODEX_PACKAGE + installId);
			else
				installation = packages.resolve(CODEX_PACKAGE).resolve(installId);
			for (Path modules : List.of(installation.resolve("lib/node_modules"), installation.resolve("node_modules")))
			{
				if (isPackage(modules.resolve(CODEX_PACKAGE), root))
					return true;
			}
			return false;
		}
		catch (IOException | JacksonException | InvalidPathException _)
		{
			// Vite+'s records, as Codex reads them, cannot keep Codex from starting
			return false;
		}
	}

	/**
	 * Indicates whether a path leads to a package's folder.
	 *
	 * @param path the path
	 * @param root the real folder of the package
	 * @return {@code true} if the path's real path is {@code root}
	 */
	private static boolean isPackage(Path path, Path root)
	{
		try
		{
			return Files.exists(path) && path.toRealPath().equals(root);
		}
		catch (IOException _)
		{
			return false;
		}
	}

	/**
	 * Returns the start of a program's file.
	 *
	 * @param file the program's real path
	 * @return its first bytes, one character for each byte
	 * @throws IOException if the file cannot be read
	 */
	private static String head(Path file) throws IOException
	{
		try (InputStream input = Files.newInputStream(file))
		{
			return new String(input.readNBytes(MAXIMUM_HEAD_BYTES), ISO_8859_1);
		}
	}

	/**
	 * Returns the programs of npm's packages that a shim starts.
	 *
	 * @param text   the shim's text
	 * @param folder the shim's folder, against which its targets are resolved
	 * @return the target of each path that ends as Codex's launcher or Claude Code's program, in the shim's order
	 */
	private static List<Path> shimTargets(String text, Path folder)
	{
		List<Path> targets = new ArrayList<>();
		Matcher matcher = SHIM_TARGET.matcher(text);
		while (matcher.find())
		{
			List<String> components = List.of(matcher.group(1).split("[\\\\/]+"));
			if (!endsWith(components, CODEX_SCRIPT) && !endsWith(components, CLAUDE_PROGRAM))
				continue;
			Path target = folder;
			try
			{
				for (String component : components)
				{
					if (!component.isEmpty())
						target = target.resolve(component);
				}
			}
			catch (InvalidPathException _)
			{
				continue;
			}
			targets.add(target.normalize());
		}
		return targets;
	}

	/**
	 * Indicates whether a path's components end with others.
	 *
	 * @param components the path's components
	 * @param end        the components that it may end with
	 * @return {@code true} if it does
	 */
	private static boolean endsWith(List<String> components, List<String> end)
	{
		return components.size() >= end.size() &&
			components.subList(components.size() - end.size(), components.size()).equals(end);
	}

	/**
	 * Returns the refusal of Claude Code's placeholder.
	 *
	 * @param file the placeholder's real path
	 * @return the refusal
	 */
	private static IOException claudePlaceholder(Path file)
	{
		return new IOException("Claude Code's program " + file + " is the placeholder that its npm package installs " +
			"until the package's install script replaces it with the native program. Reinstall Claude Code with install " +
			"scripts enabled: npm install -g @anthropic-ai/claude-code");
	}

	/**
	 * A package manager that installs Codex, as {@code codex.js} names it.
	 */
	private enum PackageManager
	{
		NPM(MANAGED_BY_NPM, "npm install -g @openai/codex@latest"),
		BUN("CODEX_MANAGED_BY_BUN", "bun install -g @openai/codex@latest"),
		PNPM("CODEX_MANAGED_BY_PNPM", "pnpm add -g @openai/codex@latest"),
		VITE_PLUS("CODEX_MANAGED_BY_VITE_PLUS", "vp install -g @openai/codex@latest");

		/**
		 * The variable that says that this package manager installed Codex.
		 */
		private final String variable;
		/**
		 * The command that reinstalls Codex with this package manager.
		 */
		private final String updateCommand;

		/**
		 * Creates a package manager.
		 *
		 * @param variable      the variable that says that this package manager installed Codex
		 * @param updateCommand the command that reinstalls Codex with this package manager
		 */
		PackageManager(String variable, String updateCommand)
		{
			this.variable = variable;
			this.updateCommand = updateCommand;
		}
	}
}
