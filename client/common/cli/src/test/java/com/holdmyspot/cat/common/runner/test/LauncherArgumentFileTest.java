package com.holdmyspot.cat.common.runner.test;

import java.nio.file.FileSystems;
import java.nio.file.Path;

import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.runner.LauncherArgumentFile;
import org.testng.SkipException;
import org.testng.annotations.Test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

/**
 * Tests {@link LauncherArgumentFile}.
 */
public final class LauncherArgumentFileTest
{
	/**
	 * A root directory of the default file system, so that the paths of a test are absolute on every platform.
	 */
	private static final Path ROOT = FileSystems.getDefault().getRootDirectories().iterator().next();
	/**
	 * A release's template with the argument file's header line and one path that lies in the plugin's {@code bin/}
	 * folder.
	 */
	private static final String TEMPLATE = """
		# options for {bin}
		-Dfirst
		--module-path "{bin}/runtime/modules"
		""";

	/**
	 * Creates the test fixture.
	 */
	public LauncherArgumentFileTest()
	{
	}

	/**
	 * Verifies that the first line names the folder as it is, that every path in an option is escaped as Java reads a
	 * quoted argument, and that the startup cache's option follows the first line.
	 *
	 * @throws SkipException if the platform is Windows, whose folder names cannot hold these characters
	 */
	@Test
	public void escapesFolderInOptions()
	{
		if (Platform.current().isWindows())
			throw new SkipException("A Windows folder name cannot hold a quote");
		Path bin = Path.of("/plugins/a \"b\" \\c #é 'd' $e/bin");

		String content = LauncherArgumentFile.content(TEMPLATE, bin, true, Platform.LINUX_X64).orElseThrow();

		requireThat(content, "content").isEqualTo("""
			# options for /plugins/a "b" \\c #é 'd' $e/bin
			-XX:AOTCache="/plugins/a \\"b\\" \\\\c #é 'd' $e/bin/aot/session-start.aot"
			-Dfirst
			--module-path "/plugins/a \\"b\\" \\\\c #é 'd' $e/bin/runtime/modules"
			""");
	}

	/**
	 * Verifies that the file passes Java no startup cache when the plugin holds none.
	 */
	@Test
	public void leavesOutAbsentStartupCache()
	{
		Path bin = ROOT.resolve("plugins/cat/bin");

		String content = LauncherArgumentFile.content(TEMPLATE, bin, false, Platform.current()).orElseThrow();

		requireThat(content, "content").doesNotContain("AOTCache");
	}

	/**
	 * Verifies that no file is written for a folder whose name would end the line that names it.
	 *
	 * @throws SkipException if the platform is Windows, whose folder names cannot hold a line break
	 */
	@Test
	public void refusesFolderWithLineBreak()
	{
		if (Platform.current().isWindows())
			throw new SkipException("A Windows folder name cannot hold a line break");
		Path bin = Path.of("/plugins/two\nlines/bin");

		requireThat(LauncherArgumentFile.content(TEMPLATE, bin, false, Platform.LINUX_X64).isPresent(),
			"isPresent").isFalse();
	}

	/**
	 * Verifies that a Windows plugin's first line separates the folder's names with {@code /}, the form that both its
	 * launchers compare, while an option escapes each backslash of the folder.
	 */
	@Test
	public void namesWindowsFolderWithForwardSlashes()
	{
		// On Linux and macOS the backslash is a character of one name, and on Windows it separates two names
		Path bin = ROOT.resolve("plugins/a\\b/bin");

		String content = LauncherArgumentFile.content(TEMPLATE, bin, false, Platform.WINDOWS_X64).orElseThrow();

		requireThat(content, "content").startsWith("# options for " + ROOT.toString().replace('\\', '/') +
			"plugins/a/b/bin\n").
			contains("--module-path \"" + bin.toString().replace("\\", "\\\\") + "/runtime/modules\"\n");
	}

	/**
	 * Verifies that no file is written for a Windows folder whose name is not ASCII, because Java and {@code cmd.exe}
	 * read the file in the system's and the console's code pages.
	 */
	@Test
	public void refusesNonAsciiWindowsFolder()
	{
		Path bin = ROOT.resolve("plugins/é/bin");

		requireThat(LauncherArgumentFile.content(TEMPLATE, bin, false, Platform.WINDOWS_X64).isPresent(),
			"isPresent").isFalse();
	}
}
