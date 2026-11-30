package com.holdmyspot.cat.common.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.Platform;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Writes the files that {@code npm install --global} installs for Codex and Claude Code, without their programs'
 * real contents. On Linux and macOS npm links each command to its package's program; on Windows it writes, for each
 * command, a batch file, a PowerShell script and a POSIX shell script that start the program by its path relative to
 * the command's folder.
 */
public final class NpmInstalls
{
	/**
	 * The first line of Codex's {@code bin/codex.js}.
	 */
	public static final String SHEBANG = "#!/usr/bin/env node";
	/**
	 * How the placeholder that Claude Code's package publishes as {@code bin/claude.exe} starts.
	 */
	public static final String CLAUDE_PLACEHOLDER = """
		echo "Error: claude native binary not installed." >&2
		echo "" >&2
		echo "Either postinstall did not run (--ignore-scripts, some pnpm configs)" >&2
		echo "or the platform-native optional dependency was not downloaded" >&2
		echo "(--omit=optional)." >&2
		echo "" >&2
		echo "Run the postinstall manually (adjust path for local vs global install):" >&2
		echo "  node node_modules/@anthropic-ai/claude-code/install.cjs" >&2
		echo "" >&2
		echo "Or reinstall without --ignore-scripts / --omit=optional." >&2
		exit 1
		""";
	/**
	 * The start of a native executable, which holds bytes that no script holds.
	 */
	private static final byte[] NATIVE = {0x7f, 'E', 'L', 'F', 2, 1, 1, 0, 0, 0, 'M', 'Z', 0};

	/**
	 * Prevents instantiation.
	 */
	private NpmInstalls()
	{
	}

	/**
	 * Codex as npm installs it.
	 *
	 * @param command  the command that {@code PATH} finds: a link named {@code codex}, or on Windows the batch file
	 *                 {@code codex.cmd}
	 * @param root     the real folder of the {@code @openai/codex} package
	 * @param platform the real folder of the platform package, or {@code root} if the native program is in the
	 *                 package's own {@code vendor} folder
	 * @param program  the native program
	 */
	public record Codex(Path command, Path root, Path platform, Path program)
	{
	}

	/**
	 * Claude Code as npm installs it.
	 *
	 * @param command the command that {@code PATH} finds: a link named {@code claude}, or on Windows the batch file
	 *                {@code claude.cmd}
	 * @param root    the real folder of the {@code @anthropic-ai/claude-code} package
	 * @param program the package's {@code bin/claude.exe}
	 */
	public record Claude(Path command, Path root, Path program)
	{
	}

	/**
	 * Writes a native executable.
	 *
	 * @param file the executable's path, whose folder is created if it does not exist
	 * @return {@code file}
	 * @throws NullPointerException if {@code file} is null
	 * @throws IOException          if the file cannot be written
	 */
	public static Path writeNative(Path file) throws IOException
	{
		requireThat(file, "file").isNotNull();
		Files.createDirectories(file.getParent());
		Files.write(file, NATIVE);
		requireThat(file.toFile().setExecutable(true), "setExecutable").isTrue();
		return file;
	}

	/**
	 * Writes Codex's package, its platform package in the package's own {@code node_modules} folder, as npm installs
	 * it, and the command that starts it.
	 *
	 * @param commands the folder of global commands, which is created if it does not exist
	 * @param packages the folder of global packages, which is created if it does not exist; on Windows npm uses the
	 *                 {@code node_modules} folder of {@code commands}
	 * @param platform the platform whose platform package is written
	 * @return the installation
	 * @throws NullPointerException if any of the arguments are null
	 * @throws IOException          if a file cannot be written
	 */
	public static Codex codex(Path commands, Path packages, Platform platform) throws IOException
	{
		Path root = codexPackage(packages);
		Path program = codexPlatformPackage(root.resolve("node_modules"), platform);
		Path command = commands(commands, "codex", root.resolve("bin/codex.js"), platform);
		return new Codex(command, root.toRealPath(), platformFolder(program).toRealPath(), program);
	}

	/**
	 * Writes Codex's package without its platform package or native program.
	 *
	 * @param packages the folder of packages, which is created if it does not exist
	 * @return the package's folder, {@code packages/@openai/codex}
	 * @throws NullPointerException if {@code packages} is null
	 * @throws IOException          if a file cannot be written
	 */
	public static Path codexPackage(Path packages) throws IOException
	{
		requireThat(packages, "packages").isNotNull();
		Path root = Files.createDirectories(packages.resolve("@openai/codex"));
		Files.writeString(root.resolve("package.json"), """
			{
			  "name": "@openai/codex",
			  "version": "0.172.0",
			  "bin": {"codex": "bin/codex.js"},
			  "type": "module"
			}
			""");
		Path script = Files.createDirectories(root.resolve("bin")).resolve("codex.js");
		Files.writeString(script, SHEBANG + "\n// Unified entry point for the Codex CLI.\n");
		requireThat(script.toFile().setExecutable(true), "setExecutable").isTrue();
		return root;
	}

	/**
	 * Writes Codex's platform package with its native program.
	 *
	 * @param modules  the {@code node_modules} folder that holds the package, which is created if it does not exist
	 * @param platform the platform whose package is written
	 * @return the native program
	 * @throws NullPointerException if any of the arguments are null
	 * @throws IOException          if a file cannot be written
	 */
	public static Path codexPlatformPackage(Path modules, Platform platform) throws IOException
	{
		requireThat(modules, "modules").isNotNull();
		requireThat(platform, "platform").isNotNull();
		String name = "@openai/codex-" + npmPlatform(platform);
		Path folder = Files.createDirectories(modules.resolve(name));
		Files.writeString(folder.resolve("package.json"), "{\"name\": \"" + name + "\", \"version\": \"0.172.0\"}\n");
		return writeNative(codexProgram(folder.resolve("vendor"), platform));
	}

	/**
	 * Returns the path of Codex's native program in a {@code vendor} folder.
	 *
	 * @param vendor   the {@code vendor} folder of the platform package or of the {@code @openai/codex} package
	 * @param platform the platform that runs the program
	 * @return {@code vendor/<target>/bin/codex}, or {@code codex.exe} on Windows
	 * @throws NullPointerException if any of the arguments are null
	 */
	public static Path codexProgram(Path vendor, Platform platform)
	{
		requireThat(vendor, "vendor").isNotNull();
		requireThat(platform, "platform").isNotNull();
		String name = "codex";
		if (platform.isWindows())
			name += ".exe";
		return vendor.resolve(target(platform)).resolve("bin").resolve(name);
	}

	/**
	 * Writes Claude Code's package and the command that starts it.
	 *
	 * @param commands             the folder of global commands, which is created if it does not exist
	 * @param packages             the folder of global packages, which is created if it does not exist
	 * @param platform             the platform whose commands are written
	 * @param installScriptsRan    {@code true} to write the native program as the package's install script leaves it,
	 *                             or {@code false} to leave the placeholder that the package publishes
	 * @return the installation
	 * @throws NullPointerException if any of the arguments are null
	 * @throws IOException          if a file cannot be written
	 */
	public static Claude claude(Path commands, Path packages, Platform platform, boolean installScriptsRan)
		throws IOException
	{
		requireThat(packages, "packages").isNotNull();
		Path root = Files.createDirectories(packages.resolve("@anthropic-ai/claude-code"));
		Files.writeString(root.resolve("package.json"), """
			{
			  "name": "@anthropic-ai/claude-code",
			  "version": "2.1.180",
			  "bin": {"claude": "bin/claude.exe"}
			}
			""");
		Path program = root.resolve("bin/claude.exe");
		if (installScriptsRan)
			writeNative(program);
		else
		{
			Files.createDirectories(program.getParent());
			Files.writeString(program, CLAUDE_PLACEHOLDER);
			requireThat(program.toFile().setExecutable(true), "setExecutable").isTrue();
		}
		Path command = commands(commands, "claude", program, platform);
		return new Claude(command, root.toRealPath(), program);
	}

	/**
	 * Writes the commands that npm writes for a package's program.
	 *
	 * @param commands the folder of global commands, which is created if it does not exist
	 * @param name     the command's name
	 * @param target   the program that the command starts
	 * @param platform the platform whose commands are written
	 * @return the command that {@code PATH} finds
	 * @throws NullPointerException if any of the arguments are null
	 * @throws IOException          if a file cannot be written
	 */
	public static Path commands(Path commands, String name, Path target, Platform platform) throws IOException
	{
		requireThat(commands, "commands").isNotNull();
		requireThat(name, "name").isNotBlank();
		requireThat(target, "target").isNotNull();
		requireThat(platform, "platform").isNotNull();
		Files.createDirectories(commands);
		Path relative = commands.toAbsolutePath().relativize(target.toAbsolutePath());
		if (!platform.isWindows())
		{
			Path link = commands.resolve(name);
			Files.deleteIfExists(link);
			return Files.createSymbolicLink(link, relative);
		}
		List<String> components = new ArrayList<>();
		for (Path component : relative)
			components.add(component.toString());
		String windowsPath = String.join("\\", components);
		String posixPath = String.join("/", components);
		boolean isScript = target.getFileName().toString().endsWith(".js");
		Path batch = commands.resolve(name + ".cmd");
		Files.writeString(batch, batchShim(windowsPath, isScript));
		Files.writeString(commands.resolve(name + ".ps1"), powerShellShim(posixPath, isScript));
		Files.writeString(commands.resolve(name), shellShim(posixPath, isScript));
		return batch;
	}

	/**
	 * Returns the batch file that npm writes for a program.
	 *
	 * @param target   the program's path relative to the batch file's folder, with backslashes
	 * @param isScript {@code true} if Node.js runs the program
	 * @return the batch file's text
	 */
	private static String batchShim(String target, boolean isScript)
	{
		String start = """
			@ECHO off\r
			GOTO start\r
			:find_dp0\r
			SET dp0=%~dp0\r
			EXIT /b\r
			:start\r
			SETLOCAL\r
			CALL :find_dp0\r
			""";
		if (!isScript)
			return start + "\"%dp0%\\" + target + "\"   %*\r\n";
		return start + """
			\r
			IF EXIST "%dp0%\\node.exe" (\r
			  SET "_prog=%dp0%\\node.exe"\r
			) ELSE (\r
			  SET "_prog=node"\r
			  SET PATHEXT=%PATHEXT:;.JS;=;%\r
			)\r
			\r
			""" + "endLocal & goto #_undefined_# 2>NUL || title %COMSPEC% & \"%_prog%\"  \"%dp0%\\" + target +
			"\" %*\r\n";
	}

	/**
	 * Returns the PowerShell script that npm writes for a program.
	 *
	 * @param target   the program's path relative to the script's folder, with slashes
	 * @param isScript {@code true} if Node.js runs the program
	 * @return the script's text
	 */
	private static String powerShellShim(String target, boolean isScript)
	{
		String start = """
			#!/usr/bin/env pwsh
			$basedir=Split-Path $MyInvocation.MyCommand.Definition -Parent

			$exe=""
			if ($PSVersionTable.PSVersion -lt "6.0" -or $IsWindows) {
			  $exe=".exe"
			}
			""";
		if (!isScript)
			return start + "& \"$basedir/" + target + "\"   $args\nexit $LASTEXITCODE\n";
		return start + "$ret=0\nif (Test-Path \"$basedir/node$exe\") {\n  & \"$basedir/node$exe\"  \"$basedir/" +
			target + "\" $args\n  $ret=$LASTEXITCODE\n} else {\n  & \"node$exe\"  \"$basedir/" + target +
			"\" $args\n  $ret=$LASTEXITCODE\n}\nexit $ret\n";
	}

	/**
	 * Returns the POSIX shell script that npm writes for a program.
	 *
	 * @param target   the program's path relative to the script's folder, with slashes
	 * @param isScript {@code true} if Node.js runs the program
	 * @return the script's text
	 */
	private static String shellShim(String target, boolean isScript)
	{
		String start = """
			#!/bin/sh
			basedir=$(dirname "$(echo "$0" | sed -e 's,\\\\,/,g')")
			""";
		if (!isScript)
			return start + "exec \"$basedir/" + target + "\"   \"$@\"\n";
		return start + "if [ -x \"$basedir/node\" ]; then\n  exec \"$basedir/node\"  \"$basedir/" + target +
			"\" \"$@\"\nelse\n  exec node  \"$basedir/" + target + "\" \"$@\"\nfi\n";
	}

	/**
	 * Returns the folder of the platform package that holds a native program.
	 *
	 * @param program the native program
	 * @return the folder above {@code vendor}
	 */
	private static Path platformFolder(Path program)
	{
		// vendor/<target>/bin/codex
		return program.getParent().getParent().getParent().getParent();
	}

	/**
	 * Returns how Codex's platform packages name a platform.
	 *
	 * @param platform the platform
	 * @return the name after {@code @openai/codex-}
	 */
	public static String npmPlatform(Platform platform)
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
}
