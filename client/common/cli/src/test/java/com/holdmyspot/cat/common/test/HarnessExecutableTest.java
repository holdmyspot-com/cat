package com.holdmyspot.cat.common.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static org.testng.Assert.expectThrows;

import com.holdmyspot.cat.common.HarnessExecutable;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.TemporaryDirectories;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import org.testng.SkipException;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;

/**
 * Tests {@link HarnessExecutable} against the files that native and npm installs of Codex and Claude Code leave.
 */
public final class HarnessExecutableTest
{
	/**
	 * Creates the test.
	 */
	public HarnessExecutableTest()
	{
	}

	/**
	 * Returns the platforms on which npm links a command to its package's program.
	 *
	 * @return the platforms
	 */
	@DataProvider
	public static Object[][] linkingPlatforms()
	{
		return new Object[][]
		{
			{Platform.LINUX_X64},
			{Platform.LINUX_ARM64},
			{Platform.MACOS_X64},
			{Platform.MACOS_ARM64}
		};
	}

	/**
	 * Returns every platform.
	 *
	 * @return the platforms
	 */
	@DataProvider
	public static Object[][] platforms()
	{
		Platform[] values = Platform.values();
		Object[][] rows = new Object[values.length][];
		for (int i = 0; i < values.length; ++i)
			rows[i] = new Object[]{values[i]};
		return rows;
	}

	/**
	 * Returns the shims that npm writes on Windows for a command, and the Windows platforms.
	 *
	 * @return the shim's name and the platform
	 */
	@DataProvider
	public static Object[][] windowsShims()
	{
		return new Object[][]
		{
			{"codex.cmd", Platform.WINDOWS_X64},
			{"codex.ps1", Platform.WINDOWS_X64},
			{"codex", Platform.WINDOWS_X64},
			{"codex.cmd", Platform.WINDOWS_ARM64}
		};
	}

	/**
	 * Verifies that a native Codex or Claude Code starts as it is found, without variables and with its environment
	 * unchanged.
	 *
	 * @param platform the platform that runs the program
	 * @throws IOException if the fixture cannot be created
	 */
	@Test(dataProvider = "platforms")
	public void startsNativeInstallAsFound(Platform platform) throws IOException
	{
		// Requirement: R-I62
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("harness-executable-")).toRealPath();
			for (String name : new String[]{"codex", "claude"})
			{
				Path program = NpmInstalls.writeNative(root.resolve("bin").resolve(name));
				Map<String, String> environment = new HashMap<>(Map.of("CODEX_MANAGED_BY_BUN", "1"));

				HarnessExecutable resolved = HarnessExecutable.resolve(program, platform, environment);

				requireThat(resolved.program(), "program").isEqualTo(program);
				requireThat(resolved.isNative(), "isNative").isTrue();
				requireThat(resolved.packageFolder(), "packageFolder").isEmpty();
				requireThat(resolved.variables(), "variables").isEmpty();
				resolved.applyTo(environment);
				requireThat(environment, "environment").isEqualTo(Map.of("CODEX_MANAGED_BY_BUN", "1"));
			}
		}
	}

	/**
	 * Verifies that a name that the search does not find, a relative path and a missing file start as they are.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void startsUnknownProgramAsGiven() throws IOException
	{
		// Requirement: R-I62
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("harness-executable-")).toRealPath();
			Map<String, String> environment = Map.of("PATH", root.toString());

			HarnessExecutable named = HarnessExecutable.find("codex", Platform.current(), environment);
			HarnessExecutable relative = HarnessExecutable.resolve(Path.of("codex"), Platform.LINUX_X64, environment);
			HarnessExecutable missing = HarnessExecutable.resolve(root.resolve("codex"), Platform.LINUX_X64,
				environment);

			requireThat(named.program(), "named").isEqualTo(Path.of("codex"));
			requireThat(named.isNative(), "namedIsNative").isTrue();
			requireThat(relative.program(), "relative").isEqualTo(Path.of("codex"));
			requireThat(missing.program(), "missing").isEqualTo(root.resolve("codex"));
			requireThat(missing.variables(), "missingVariables").isEmpty();
		}
	}

	/**
	 * Verifies that a program that the user may run but not read starts as it was found, as it did before CAT read
	 * programs to recognize npm's launchers.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void startsUnreadableProgramAsFound() throws IOException
	{
		// Requirement: R-I62
		if (Platform.current().isWindows())
			throw new SkipException("Windows has no permission that allows running a file but not reading it");
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("harness-executable-")).toRealPath();
			Path program = NpmInstalls.writeNative(root.resolve("codex"));
			Files.setPosixFilePermissions(program, PosixFilePermissions.fromString("--x------"));
			if (Files.isReadable(program))
				throw new SkipException("The user reads every file, as root does");

			HarnessExecutable resolved = HarnessExecutable.resolve(program, Platform.LINUX_X64, Map.of());

			requireThat(resolved.program(), "program").isEqualTo(program);
			requireThat(resolved.isNative(), "isNative").isTrue();
			requireThat(resolved.variables(), "variables").isEmpty();
		}
	}

	/**
	 * Verifies that Codex's npm link resolves to the native program of the platform package, with the variables that
	 * {@code codex.js} sets for a package that npm installed.
	 *
	 * @param platform the platform that runs the program
	 * @throws IOException if the fixture cannot be created
	 */
	@Test(dataProvider = "linkingPlatforms")
	public void resolvesNpmCodexLink(Platform platform) throws IOException
	{
		// Requirement: R-I62
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("harness-executable-")).toRealPath();
			NpmInstalls.Codex codex = NpmInstalls.codex(root.resolve("bin"), root.resolve("lib/node_modules"),
				platform);

			HarnessExecutable resolved = HarnessExecutable.resolve(codex.command(), platform, Map.of());

			requireThat(resolved.program(), "program").isEqualTo(codex.program());
			requireThat(resolved.isNative(), "isNative").isFalse();
			requireThat(resolved.packageFolder(), "packageFolder").isEqualTo(Optional.of(codex.platform()));
			requireThat(resolved.variables(), "variables").isEqualTo(Map.of(
				"CODEX_MANAGED_PACKAGE_ROOT", codex.root().toString(),
				"CODEX_MANAGED_BY_NPM", "1"));
		}
	}

	/**
	 * Verifies that {@link HarnessExecutable#find} finds Codex's npm command on {@code PATH} and resolves it.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void findsNpmCodexOnPath() throws IOException
	{
		// Requirement: R-I62
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("harness-executable-")).toRealPath();
			Platform platform = Platform.current();
			Path commands = root.resolve("npm");
			Path packages = root.resolve("lib/node_modules");
			if (platform.isWindows())
				packages = commands.resolve("node_modules");
			NpmInstalls.Codex codex = NpmInstalls.codex(commands, packages, platform);
			String pathVariable = "PATH";
			if (platform.isWindows())
				pathVariable = "Path";
			Map<String, String> environment = new HashMap<>(Map.of(pathVariable, commands.toString()));
			if (platform.isWindows())
				environment.put("PATHEXT", ".COM;.EXE;.BAT;.CMD");

			HarnessExecutable resolved = HarnessExecutable.find("codex", platform, environment);

			requireThat(resolved.program(), "program").isEqualTo(codex.program());
			requireThat(resolved.variables().get("CODEX_MANAGED_PACKAGE_ROOT"), "root").
				isEqualTo(codex.root().toString());
		}
	}

	/**
	 * Verifies that the variables replace every inherited package-manager variable, as {@code codex.js} does, and leave
	 * the other variables alone.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void replacesInheritedPackageManagerVariables() throws IOException
	{
		// Requirement: R-I62
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("harness-executable-")).toRealPath();
			NpmInstalls.Codex codex = NpmInstalls.codex(root.resolve("bin"), root.resolve("lib/node_modules"),
				Platform.LINUX_X64);
			Map<String, String> environment = new HashMap<>(Map.of("CODEX_MANAGED_BY_BUN", "1",
				"CODEX_MANAGED_BY_PNPM", "1", "CODEX_MANAGED_BY_VITE_PLUS", "1",
				"CODEX_MANAGED_PACKAGE_ROOT", "/elsewhere", "HOME", "/home/user"));

			HarnessExecutable resolved = HarnessExecutable.resolve(codex.command(), Platform.LINUX_X64, environment);
			Map<String, String> copy = resolved.environment(environment);
			resolved.applyTo(environment);

			Map<String, String> expected = Map.of("CODEX_MANAGED_BY_NPM", "1",
				"CODEX_MANAGED_PACKAGE_ROOT", codex.root().toString(), "HOME", "/home/user");
			requireThat(environment, "environment").isEqualTo(expected);
			requireThat(copy, "copy").isEqualTo(expected);
		}
	}

	/**
	 * Verifies that on Windows an inherited package-manager variable is removed whatever the case of its name.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void replacesWindowsVariablesRegardlessOfCase() throws IOException
	{
		// Requirement: R-I62
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("harness-executable-")).toRealPath();
			Path commands = root.resolve("npm");
			NpmInstalls.Codex codex = NpmInstalls.codex(commands, commands.resolve("node_modules"),
				Platform.WINDOWS_X64);
			Map<String, String> environment = new HashMap<>(Map.of("codex_managed_by_bun", "1",
				"Codex_Managed_Package_Root", "C:\\elsewhere"));

			HarnessExecutable.resolve(codex.command(), Platform.WINDOWS_X64, environment).applyTo(environment);

			requireThat(environment, "environment").isEqualTo(Map.of("CODEX_MANAGED_BY_NPM", "1",
				"CODEX_MANAGED_PACKAGE_ROOT", codex.root().toString()));
		}
	}

	/**
	 * Verifies that each shim that npm writes for Codex on Windows resolves to the native program of the platform
	 * package.
	 *
	 * @param shim     the shim's name
	 * @param platform the platform that runs the program
	 * @throws IOException if the fixture cannot be created
	 */
	@Test(dataProvider = "windowsShims")
	public void resolvesNpmCodexWindowsShim(String shim, Platform platform) throws IOException
	{
		// Requirement: R-I62
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("harness-executable-")).toRealPath();
			Path commands = root.resolve("npm");
			NpmInstalls.Codex codex = NpmInstalls.codex(commands, commands.resolve("node_modules"), platform);
			requireThat(codex.program().getFileName().toString(), "native").isEqualTo("codex.exe");

			HarnessExecutable resolved = HarnessExecutable.resolve(commands.resolve(shim), platform, Map.of());

			requireThat(resolved.program(), "program").isEqualTo(codex.program());
			requireThat(resolved.packageFolder(), "packageFolder").isEqualTo(Optional.of(codex.platform()));
			requireThat(resolved.variables(), "variables").isEqualTo(Map.of(
				"CODEX_MANAGED_PACKAGE_ROOT", codex.root().toString(),
				"CODEX_MANAGED_BY_NPM", "1"));
		}
	}

	/**
	 * Verifies that a package without a platform package starts the native program of its own {@code vendor} folder,
	 * as {@code codex.js} does.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void resolvesVendorFolderOfPackage() throws IOException
	{
		// Requirement: R-I62
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("harness-executable-")).toRealPath();
			Path codexRoot = NpmInstalls.codexPackage(root.resolve("lib/node_modules"));
			Path program = NpmInstalls.writeNative(NpmInstalls.codexProgram(codexRoot.resolve("vendor"),
				Platform.LINUX_X64));
			Path command = NpmInstalls.commands(root.resolve("bin"), "codex", codexRoot.resolve("bin/codex.js"),
				Platform.LINUX_X64);

			HarnessExecutable resolved = HarnessExecutable.resolve(command, Platform.LINUX_X64, Map.of());

			requireThat(resolved.program(), "program").isEqualTo(program);
			requireThat(resolved.packageFolder(), "packageFolder").isEqualTo(Optional.of(codexRoot));
		}
	}

	/**
	 * Verifies that a platform package that an ancestor's {@code node_modules} folder holds is found, as Node.js finds
	 * it.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void resolvesHoistedPlatformPackage() throws IOException
	{
		// Requirement: R-I62
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("harness-executable-")).toRealPath();
			Path modules = root.resolve("lib/node_modules");
			Path codexRoot = NpmInstalls.codexPackage(modules);
			Path program = NpmInstalls.codexPlatformPackage(modules, Platform.MACOS_ARM64);
			Path command = NpmInstalls.commands(root.resolve("bin"), "codex", codexRoot.resolve("bin/codex.js"),
				Platform.MACOS_ARM64);

			HarnessExecutable resolved = HarnessExecutable.resolve(command, Platform.MACOS_ARM64, Map.of());

			requireThat(resolved.program(), "program").isEqualTo(program);
		}
	}

	/**
	 * Verifies that a package without its platform's native program is refused with Codex's own message.
	 *
	 * @param platform the platform that runs the program
	 * @throws IOException if the fixture cannot be created
	 */
	@Test(dataProvider = "linkingPlatforms")
	public void refusesMissingPlatformPackage(Platform platform) throws IOException
	{
		// Requirement: R-I62
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("harness-executable-")).toRealPath();
			Path codexRoot = NpmInstalls.codexPackage(root.resolve("lib/node_modules"));
			// The platform package of another platform does not count
			NpmInstalls.codexPlatformPackage(codexRoot.resolve("node_modules"), Platform.WINDOWS_X64);
			Path command = NpmInstalls.commands(root.resolve("bin"), "codex", codexRoot.resolve("bin/codex.js"),
				platform);

			IOException refused = expectThrows(IOException.class,
				() -> HarnessExecutable.resolve(command, platform, Map.of()));

			requireThat(refused.getMessage(), "message").isEqualTo("Missing optional dependency @openai/codex-" +
				NpmInstalls.npmPlatform(platform) + ". Reinstall Codex: npm install -g @openai/codex@latest");
		}
	}

	/**
	 * Verifies that a package that pnpm installed is recorded as pnpm's, and that its refusal names pnpm's command.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void detectsPnpmInstall() throws IOException
	{
		// Requirement: R-I62
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("harness-executable-")).toRealPath();
			Path global = root.resolve("pnpm/global/5");
			Path store = global.resolve("node_modules/.pnpm/@openai+codex@0.172.0/node_modules");
			Path codexRoot = NpmInstalls.codexPackage(store);
			Path link = global.resolve("node_modules/@openai/codex");
			Files.createDirectories(link.getParent());
			Files.createSymbolicLink(link, link.getParent().relativize(codexRoot));
			Files.writeString(global.resolve("node_modules/.modules.yaml"), "layoutVersion: 5\n");
			Path command = NpmInstalls.commands(root.resolve("pnpm"), "codex", link.resolve("bin/codex.js"),
				Platform.LINUX_X64);

			IOException refused = expectThrows(IOException.class,
				() -> HarnessExecutable.resolve(command, Platform.LINUX_X64, Map.of()));
			requireThat(refused.getMessage(), "message").endsWith("Reinstall Codex: pnpm add -g @openai/codex@latest");

			Path program = NpmInstalls.codexPlatformPackage(store, Platform.LINUX_X64);
			HarnessExecutable resolved = HarnessExecutable.resolve(command, Platform.LINUX_X64, Map.of());

			requireThat(resolved.program(), "program").isEqualTo(program);
			requireThat(resolved.variables(), "variables").isEqualTo(Map.of(
				"CODEX_MANAGED_PACKAGE_ROOT", codexRoot.toRealPath().toString(),
				"CODEX_MANAGED_BY_PNPM", "1"));
		}
	}

	/**
	 * Verifies that a package that Vite+ installed is recorded as Vite+'s.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void detectsVitePlusInstall() throws IOException
	{
		// Requirement: R-I62
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("harness-executable-")).toRealPath();
			Path packages = root.resolve("vite-plus/packages");
			Path codexRoot = NpmInstalls.codexPackage(packages.resolve("@openai/codex/7f3a/lib/node_modules"));
			Files.writeString(packages.resolve("@openai/codex.json"),
				"{\"name\": \"@openai/codex\", \"installId\": \"7f3a\"}\n");
			NpmInstalls.codexPlatformPackage(codexRoot.resolve("node_modules"), Platform.LINUX_X64);
			Path command = NpmInstalls.commands(root.resolve("vite-plus/bin"), "codex",
				codexRoot.resolve("bin/codex.js"), Platform.LINUX_X64);

			HarnessExecutable resolved = HarnessExecutable.resolve(command, Platform.LINUX_X64, Map.of());

			requireThat(resolved.variables().get("CODEX_MANAGED_BY_VITE_PLUS"), "vitePlus").isEqualTo("1");
			requireThat(resolved.variables().size(), "size").isEqualTo(2);
		}
	}

	/**
	 * Returns environments and folders from which {@code codex.js} infers that Bun installed Codex.
	 *
	 * @return the variable's name and value, or {@code null}, and the folder of global packages
	 */
	@DataProvider
	public static Object[][] bunInstalls()
	{
		return new Object[][]
		{
			{"npm_config_user_agent", "bun/1.2.0 npm/? node/v22.0.0 linux x64", "lib/node_modules"},
			{"npm_execpath", "/home/user/.bun/bin/bun", "lib/node_modules"},
			{null, null, ".bun/install/global/node_modules"}
		};
	}

	/**
	 * Verifies that a package that Bun installed is recorded as Bun's.
	 *
	 * @param name     the name of the variable that names Bun, or {@code null} if none does
	 * @param value    the variable's value, or {@code null} if none does
	 * @param packages the folder of global packages, relative to the test's folder
	 * @throws IOException if the fixture cannot be created
	 */
	@Test(dataProvider = "bunInstalls")
	public void detectsBunInstall(String name, String value, String packages) throws IOException
	{
		// Requirement: R-I62
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("harness-executable-")).toRealPath();
			NpmInstalls.Codex codex = NpmInstalls.codex(root.resolve("bin"), root.resolve(packages),
				Platform.LINUX_X64);
			Map<String, String> environment = new HashMap<>();
			if (name != null)
				environment.put(name, value);

			HarnessExecutable resolved = HarnessExecutable.resolve(codex.command(), Platform.LINUX_X64, environment);

			requireThat(resolved.variables().get("CODEX_MANAGED_BY_BUN"), "bun").isEqualTo("1");
			requireThat(resolved.variables().size(), "size").isEqualTo(2);
		}
	}

	/**
	 * Verifies that a {@code codex.js} of a package that is not Codex's starts as it is found.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void startsOtherPackageScriptAsFound() throws IOException
	{
		// Requirement: R-I62
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("harness-executable-")).toRealPath();
			Path codexRoot = NpmInstalls.codexPackage(root.resolve("lib/node_modules"));
			Files.writeString(codexRoot.resolve("package.json"), "{\"name\": \"codex-wrapper\"}\n");
			Path command = NpmInstalls.commands(root.resolve("bin"), "codex", codexRoot.resolve("bin/codex.js"),
				Platform.LINUX_X64);

			HarnessExecutable resolved = HarnessExecutable.resolve(command, Platform.LINUX_X64, Map.of());

			requireThat(resolved.program(), "program").isEqualTo(command);
			requireThat(resolved.isNative(), "isNative").isTrue();
		}
	}

	/**
	 * Verifies that Claude Code's npm link, whose program the package's install script made native, starts as it is
	 * found.
	 *
	 * @param platform the platform that runs the program
	 * @throws IOException if the fixture cannot be created
	 */
	@Test(dataProvider = "linkingPlatforms")
	public void startsNpmClaudeLinkAsFound(Platform platform) throws IOException
	{
		// Requirement: R-I62
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("harness-executable-")).toRealPath();
			NpmInstalls.Claude claude = NpmInstalls.claude(root.resolve("bin"), root.resolve("lib/node_modules"),
				platform, true);

			HarnessExecutable resolved = HarnessExecutable.resolve(claude.command(), platform, Map.of());

			requireThat(resolved.program(), "program").isEqualTo(claude.command());
			requireThat(resolved.isNative(), "isNative").isTrue();
			requireThat(resolved.variables(), "variables").isEmpty();
		}
	}

	/**
	 * Verifies that each shim that npm writes for Claude Code on Windows resolves to the package's native program.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void resolvesNpmClaudeWindowsShim() throws IOException
	{
		// Requirement: R-I62
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("harness-executable-")).toRealPath();
			Path commands = root.resolve("npm");
			NpmInstalls.Claude claude = NpmInstalls.claude(commands, commands.resolve("node_modules"),
				Platform.WINDOWS_X64, true);

			for (String shim : new String[]{"claude.cmd", "claude.ps1", "claude"})
			{
				HarnessExecutable resolved = HarnessExecutable.resolve(commands.resolve(shim), Platform.WINDOWS_X64,
					Map.of());

				requireThat(resolved.program(), "program").isEqualTo(claude.program());
				requireThat(resolved.isNative(), "isNative").isFalse();
				requireThat(resolved.packageFolder(), "packageFolder").isEqualTo(Optional.of(claude.root()));
				requireThat(resolved.variables(), "variables").isEmpty();
			}
		}
	}

	/**
	 * Verifies that Claude Code's placeholder, which is left when the package's install script did not run, is refused
	 * through its link or its Windows shim, naming the file and how to reinstall.
	 *
	 * @param platform the platform that runs the program
	 * @throws IOException if the fixture cannot be created
	 */
	@Test(dataProvider = "platforms")
	public void refusesClaudePlaceholder(Platform platform) throws IOException
	{
		// Requirement: R-I62
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("harness-executable-")).toRealPath();
			Path commands = root.resolve("npm");
			NpmInstalls.Claude claude = NpmInstalls.claude(commands, commands.resolve("node_modules"), platform,
				false);

			IOException refused = expectThrows(IOException.class,
				() -> HarnessExecutable.resolve(claude.command(), platform, Map.of()));

			requireThat(refused.getMessage(), "message").contains(claude.program().toRealPath().toString()).
				contains("install script").contains("npm install -g @anthropic-ai/claude-code");
		}
	}
}
