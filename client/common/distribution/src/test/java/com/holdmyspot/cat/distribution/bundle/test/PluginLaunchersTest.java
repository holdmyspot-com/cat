package com.holdmyspot.cat.distribution.bundle.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.runner.LauncherArgumentFile;
import com.holdmyspot.cat.common.runner.RunnerRuntimeManifest;
import com.holdmyspot.cat.distribution.bundle.Launcher;
import com.holdmyspot.cat.distribution.bundle.PluginLaunchers;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;
import org.testng.annotations.Test;

/**
 * Tests {@link PluginLaunchers}.
 */
public final class PluginLaunchersTest
{
	/**
	 * The options of every launcher's JVM that choose what Java logs: warnings on standard error only, except reports
	 * of a startup cache that Java cannot use.
	 */
	private static final String LOG_OPTIONS = "-Xlog:all=off:stdout -Xlog:all=warning:stderr " +
		"\"-Xlog:aot*=off:stderr\" \"-Xlog:cds*=off:stderr\"";
	/**
	 * The options of every launcher's JVM after the logging options: performance data kept in the process, UTF-8 output
	 * on every platform, Basic proxy logins allowed for HTTPS tunnels, and a native access grant for the common module
	 * only.
	 */
	private static final String OTHER_OPTIONS = "-XX:+PerfDisableSharedMem -Dstdout.encoding=UTF-8 " +
		"-Dstderr.encoding=UTF-8 -Djdk.http.auth.tunneling.disabledSchemes= " +
		"--enable-native-access=com.holdmyspot.cat.common.cli";
	/**
	 * The options of the JVM of every program's launcher.
	 */
	private static final String VM_OPTIONS = LOG_OPTIONS + " " + OTHER_OPTIONS;
	/**
	 * The options of the {@code java} wrapper's JVM: those of a launcher, with the startup cache's log turned on right
	 * after the logging options, so that it holds what Java says about the cache while it reads the later ones.
	 */
	private static final String WRAPPER_OPTIONS = LOG_OPTIONS + " \"-Xlog:aot*=info,cds*=info:stderr\" " +
		OTHER_OPTIONS;
	private static final Launcher READ_PART = new Launcher("read-part", "app", "example.Main");
	private static final Launcher SESSION_START = new Launcher("session-start", "app", "example.Hook");

	/** Creates a test instance. */
	public PluginLaunchersTest()
	{
	}

	/**
	 * Verifies that a plugin on Linux holds a POSIX launcher per program and the {@code java} wrapper, and no batch
	 * launchers.
	 */
	@Test
	public void linuxPluginHoldsPosixLaunchers() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path bin = cleanup.add(Files.createTempDirectory("plugin-launchers-")).resolve("bin");
			PluginLaunchers.write(List.of(READ_PART, SESSION_START), Platform.LINUX_X64, true, bin);

			requireThat(names(bin), "launchers").isEqualTo(Set.of("java", "launcher.args.template", "read-part",
				"session-start"));
			requireThat(Files.readString(bin.resolve("read-part")), "launcher").
				startsWith("#!/bin/sh\n").
				contains("exec \"$cat_launcher_java\" ${cat_launcher_cache:+\"$cat_launcher_cache\"} \\\n" +
					"  ${cat_launcher_tmpdir:+\"$cat_launcher_tmpdir\"} " + VM_OPTIONS +
					" --module-path \"$cat_launcher_bin/runtime/modules\" --add-modules org.slf4j.nop " +
					"-m app/example.Main \"$@\"\n").
				contains("cat_launcher_java=$cat_launcher_runtime/bin/java\n").
				doesNotContain("bwrap");
			requireThat(Files.readString(bin.resolve("java")), "wrapper").
				contains("exec \"$cat_launcher_java\" ${cat_launcher_cache:+\"$cat_launcher_cache\"} \\\n" +
					"  ${cat_launcher_tmpdir:+\"$cat_launcher_tmpdir\"} " + WRAPPER_OPTIONS +
					" --module-path \"$cat_launcher_bin/runtime/modules\" \"$@\"\n");
		}
	}

	/**
	 * Verifies that a plugin on Windows whose harness runs commands in Git Bash holds both forms of each launcher, that
	 * the POSIX form runs {@code java.exe}, and that the batch form gets the same JVM options with Windows line
	 * endings.
	 */
	@Test
	public void windowsPluginHoldsBothForms() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path bin = cleanup.add(Files.createTempDirectory("plugin-launchers-")).resolve("bin");
			PluginLaunchers.write(List.of(READ_PART), Platform.WINDOWS_X64, true, bin);

			requireThat(names(bin), "launchers").isEqualTo(Set.of("java", "java.cmd", "launcher.args.template",
				"read-part", "read-part.cmd"));
			requireThat(Files.readString(bin.resolve("read-part")), "posixLauncher").
				contains("cat_launcher_java=$cat_launcher_runtime/bin/java.exe\n");
			String batch = Files.readString(bin.resolve("read-part.cmd"));
			requireThat(batch, "batchLauncher").
				contains("\r\nendlocal & setlocal & set \"JAVA_TOOL_OPTIONS=\" & set \"JDK_JAVA_OPTIONS=\" & " +
					"set \"_JAVA_OPTIONS=\" & set \"CLASSPATH=\" & set \"JLINK_VM_OPTIONS=\" & " +
					"\"%JAVA%\" %CACHE% " + VM_OPTIONS + " --module-path \"%BIN%\\runtime\\modules\" " +
					"--add-modules org.slf4j.nop -m app/example.Main %*\r\n").
				contains("\r\nexit /b 3\r\n");
			requireThat(Files.readString(bin.resolve("java.cmd")), "batchWrapper").
				contains("\"%JAVA%\" %CACHE% " + WRAPPER_OPTIONS + " --module-path \"%BIN%\\runtime\\modules\" %*\r\n");
			requireThat(batch.replace("\r\n", ""), "lineEndings").doesNotContain("\n");
		}
	}

	/**
	 * Verifies that a plugin on Windows whose harness runs commands in PowerShell holds only the batch launchers, so
	 * that PowerShell never resolves a launcher's extensionless path to a POSIX launcher.
	 */
	@Test
	public void powerShellPluginHoldsOnlyBatchLaunchers() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path bin = cleanup.add(Files.createTempDirectory("plugin-launchers-")).resolve("bin");
			PluginLaunchers.write(List.of(READ_PART), Platform.WINDOWS_X64, false, bin);

			requireThat(names(bin), "launchers").isEqualTo(Set.of("java.cmd", "launcher.args.template",
				"read-part.cmd"));
		}
	}

	/**
	 * Verifies that a plugin on Linux cannot leave out its POSIX launchers.
	 */
	@Test(expectedExceptions = IllegalArgumentException.class)
	public void linuxPluginRequiresPosixLaunchers() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path bin = cleanup.add(Files.createTempDirectory("plugin-launchers-")).resolve("bin");
			PluginLaunchers.write(List.of(READ_PART), Platform.LINUX_X64, false, bin);
		}
	}

	/**
	 * Verifies that a launcher, in both forms, finds the plugin's {@code bin/} folder as its own folder.
	 */
	@Test
	public void launchersFindTheirOwnFolder() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path bin = cleanup.add(Files.createTempDirectory("plugin-launchers-")).resolve("bin");
			PluginLaunchers.write(List.of(READ_PART, SESSION_START), Platform.WINDOWS_X64, true, bin);

			requireThat(Files.readString(bin.resolve("read-part")), "posixLauncher").
				contains("cat_launcher_bin=$(CDPATH= cd -P -- \"$(dirname -- \"$cat_launcher_self\")\" && pwd -P)");
			requireThat(Files.readString(bin.resolve("read-part.cmd")), "batchLauncher").
				contains("for %%I in (\"%~dp0.\") do set \"BIN=%%~fI\"\r\n");
			requireThat(names(bin), "launchers").isEqualTo(Set.of("java", "java.cmd", "launcher.args.template",
				"read-part", "read-part.cmd", "session-start", "session-start.cmd"));
		}
	}

	/**
	 * Verifies that a launcher, in both forms, runs the Java in the {@code runtime} folder of the {@code bin/} folder
	 * that holds it, and reads neither a runtime binding nor the marker of a bundled runtime.
	 * {@code jlink-launchers.bats} runs the POSIX launcher template against stubs in place of Java.
	 *
	 * @throws IOException if the launchers cannot be written or read
	 */
	@Test
	public void launchersRunTheRuntimeOfTheirOwnPlugin() throws IOException
	{
		// Requirement: R-I110
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path bin = cleanup.add(Files.createTempDirectory("plugin-launchers-")).resolve("bin");
			PluginLaunchers.write(List.of(READ_PART), Platform.WINDOWS_X64, true, bin);

			requireThat(Files.readString(bin.resolve("read-part")), "posixLauncher").
				contains("cat_launcher_runtime=$cat_launcher_bin/runtime\n").
				doesNotContain("runtime-binding").doesNotContain("bundled-runtime");
			requireThat(Files.readString(bin.resolve("read-part.cmd")), "batchLauncher").
				contains("set \"RUNTIME=%BIN%\\runtime\"\r\n").
				doesNotContain("runtime-binding").doesNotContain("bundled-runtime");
		}
	}

	/**
	 * Verifies which {@code TMPDIR} lines the POSIX launchers of a plugin hold on each platform: those of a Linux plugin
	 * compare {@code TMPDIR} with {@code /tmp}, those of a macOS plugin with the folder that {@code getconf} names, and
	 * those of a Windows plugin pass nothing. The plugin's Java on Windows follows {@code TEMP} and {@code TMP}, and
	 * cannot use the {@code /c/...} path that Git Bash gives {@code TMPDIR}. {@code jlink-launchers.bats} runs the Linux
	 * and macOS launcher templates against a stub in place of Java.
	 *
	 * @throws IOException if the launchers cannot be written or read
	 */
	@Test
	public void launchersHoldTheirPlatformsTmpdirLines() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("plugin-launchers-"));
			Path windows = directory.resolve("windows");
			Path linux = directory.resolve("linux");
			Path macos = directory.resolve("macos");
			PluginLaunchers.write(List.of(READ_PART), Platform.WINDOWS_X64, true, windows);
			PluginLaunchers.write(List.of(READ_PART), Platform.LINUX_X64, true, linux);
			PluginLaunchers.write(List.of(READ_PART), Platform.MACOS_ARM64, true, macos);

			for (String name : List.of("read-part", PluginLaunchers.JAVA_WRAPPER))
			{
				requireThat(Files.readString(windows.resolve(name)), name).doesNotContain("-Djava.io.tmpdir");
				requireThat(Files.readString(linux.resolve(name)), name).contains("'' | /tmp | /tmp/)").
					doesNotContain("getconf");
				requireThat(Files.readString(macos.resolve(name)), name).contains("$(/usr/bin/getconf DARWIN_USER_TEMP_DIR");
			}
		}
	}

	/**
	 * Verifies that a plugin holds the template of the argument file with the options, module path and added modules of
	 * its program launchers, in which each path follows the placeholder for the plugin's {@code bin/} folder.
	 *
	 * @throws IOException if the launchers cannot be written or read
	 */
	@Test
	public void writesTheArgumentFileTemplate() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path bin = cleanup.add(Files.createTempDirectory("plugin-launchers-")).resolve("bin");
			PluginLaunchers.write(List.of(READ_PART), Platform.LINUX_X64, true, bin);

			requireThat(Files.readString(bin.resolve("launcher.args.template")), "template").isEqualTo(
				"# CAT launcher options for {bin}\n" +
					LOG_OPTIONS + "\n" +
					OTHER_OPTIONS + "\n" +
					"--module-path \"{bin}/runtime/modules\"\n" +
					"--add-modules org.slf4j.nop\n");
		}
	}

	/**
	 * Verifies that the argument file template of a Windows plugin separates the names of the module path as the batch
	 * launchers do, each separator escaped for Java.
	 *
	 * @throws IOException if the launchers cannot be written or read
	 */
	@Test
	public void windowsTemplateEscapesSeparators() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path bin = cleanup.add(Files.createTempDirectory("plugin-launchers-")).resolve("bin");
			PluginLaunchers.write(List.of(READ_PART), Platform.WINDOWS_X64, false, bin);

			requireThat(Files.readString(bin.resolve("launcher.args.template")), "template").
				contains("\n--module-path \"{bin}\\\\runtime\\\\modules\"\n");
		}
	}

	/**
	 * Verifies that each program's launcher, in both forms, can pass Java the argument file in place of its options,
	 * followed by the program's module and main class, and that the {@code java} wrapper, which the startup cache
	 * training runs, passes its own options. The POSIX launcher of a Windows plugin names the folder as Java on Windows
	 * reads it. {@code jlink-launchers.bats} runs the POSIX launcher.
	 *
	 * @throws IOException if the launchers cannot be written or read
	 */
	@Test
	public void onlyProgramLaunchersReadTheFile() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("plugin-launchers-"));
			Path windows = directory.resolve("windows");
			Path linux = directory.resolve("linux");
			PluginLaunchers.write(List.of(READ_PART), Platform.WINDOWS_X64, true, windows);
			PluginLaunchers.write(List.of(READ_PART), Platform.LINUX_X64, true, linux);

			requireThat(Files.readString(linux.resolve("read-part")), "linuxLauncher").
				contains("cat_launcher_java_bin=$cat_launcher_bin\n").
				contains("\"@$cat_launcher_java_bin/launcher.args\" -m app/example.Main \"$@\"\n");
			requireThat(Files.readString(windows.resolve("read-part")), "windowsPosixLauncher").
				contains("cat_launcher_java_bin=$(CDPATH= cd -- \"$cat_launcher_bin\" && pwd -W)\n");
			requireThat(Files.readString(windows.resolve("read-part.cmd")), "batchLauncher").
				contains("\"%JAVA%\" \"@%BIN%\\launcher.args\" -m app/example.Main %*\r\n");
			for (Path wrapper : List.of(linux.resolve("java"), windows.resolve("java"), windows.resolve("java.cmd")))
				requireThat(Files.readString(wrapper), wrapper.toString()).doesNotContain("launcher.args");
		}
	}

	/**
	 * Verifies that the plugin's verification recognizes the first line of the argument file that the template yields,
	 * which the launchers compare, so that it rejects such a file once an option is added to it.
	 *
	 * @throws IOException if the launchers cannot be written or the plugin cannot be read
	 */
	@Test(expectedExceptions = IOException.class, expectedExceptionsMessageRegExp = ".*launcher\\.args.*")
	public void verificationChecksTheTemplatesFile() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("plugin-launchers-"));
			Path bin = plugin.resolve("bin");
			PluginLaunchers.write(List.of(READ_PART), Platform.LINUX_X64, true, bin);
			RunnerRuntimeManifest.write(plugin);
			String written = LauncherArgumentFile.content(Files.readString(bin.resolve("launcher.args.template")),
				bin.toRealPath(), false, Platform.current()).orElseThrow();

			Files.writeString(bin.resolve("launcher.args"), written + "-Dadded\n");

			RunnerRuntimeManifest.packagedFingerprint(plugin);
		}
	}

	/**
	 * Returns the names of a folder's entries.
	 *
	 * @param directory the folder
	 * @return the names
	 * @throws IOException if the folder cannot be read
	 */
	private static Set<String> names(Path directory) throws IOException
	{
		try (Stream<Path> entries = Files.list(directory))
		{
			return new TreeSet<>(entries.map(path -> path.getFileName().toString()).toList());
		}
	}
}
