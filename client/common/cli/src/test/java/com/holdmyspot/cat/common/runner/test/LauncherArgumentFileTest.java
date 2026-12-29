package com.holdmyspot.cat.common.runner.test;

import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.Yielding;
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
	 * A release's template as a plugin directory holds it, whose first line is the one that names the folder.
	 */
	private static final String PACKAGED_TEMPLATE = """
		# CAT launcher options for {bin}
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

	/**
	 * Verifies that writing a plugin directory's argument file names its {@code bin/} folder and passes Java the startup
	 * cache that the directory holds.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void writesFileForPluginFolder() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path plugin = pluginDirectory(cleanup.add(Files.createTempDirectory("cat-argument-file-")),
				PACKAGED_TEMPLATE);
			Files.createDirectories(plugin.resolve("bin/aot"));
			Files.writeString(plugin.resolve("bin/aot/session-start.aot"), "cache");

			boolean written = LauncherArgumentFile.write(plugin, Yielding.fileReplacer());

			requireThat(written, "written").isTrue();
			requireThat(Files.readString(plugin.resolve(LauncherArgumentFile.PATH)), "content").isEqualTo(
				LauncherArgumentFile.content(PACKAGED_TEMPLATE, plugin.resolve("bin").toRealPath(), true,
					Platform.current()).orElseThrow());
		}
	}

	/**
	 * Verifies that a plugin directory without a template gets no argument file, and that this counts as success.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void writesNothingWithoutTemplate() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-argument-file-"));
			Files.createDirectories(plugin.resolve("bin"));

			boolean written = LauncherArgumentFile.write(plugin, Yielding.fileReplacer());

			requireThat(written, "written").isTrue();
			requireThat(Files.notExists(plugin.resolve(LauncherArgumentFile.PATH)), "noFile").isTrue();
		}
	}

	/**
	 * Verifies that a symbolic link at the argument file's path is replaced by the file, and that the link's target keeps
	 * its content.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void replacesLinkAndKeepsItsTarget() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-argument-file-"));
			Path plugin = pluginDirectory(root.resolve("plugin"), PACKAGED_TEMPLATE);
			Path target = Files.writeString(root.resolve("target"), "kept");
			Files.createSymbolicLink(plugin.resolve(LauncherArgumentFile.PATH), target);

			LauncherArgumentFile.write(plugin, Yielding.fileReplacer());

			requireThat(Files.isSymbolicLink(plugin.resolve(LauncherArgumentFile.PATH)), "isLink").isFalse();
			requireThat(Files.readString(target), "target").isEqualTo("kept");
		}
	}

	/**
	 * Verifies that nothing is written through a {@code bin/} folder that is a symbolic link, which could lead to the
	 * folder of another installation, and that the reason is reported.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void reportsLinkedFolderWithoutWriting() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-argument-file-"));
			Path other = pluginDirectory(root.resolve("other"), PACKAGED_TEMPLATE);
			Path plugin = Files.createDirectory(root.resolve("plugin"));
			Files.createSymbolicLink(plugin.resolve("bin"), other.resolve("bin"));

			String notices = writeOrReport(plugin);

			requireThat(notices, "notices").contains(plugin.resolve(LauncherArgumentFile.PATH).toString());
			requireThat(Files.notExists(other.resolve(LauncherArgumentFile.PATH)), "noFile").isTrue();
		}
	}

	/**
	 * Verifies that no file is written from a template whose first line names another folder than the one that the file
	 * is written for, and that the reason is reported.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void reportsTemplateNamingAnotherFolder() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path plugin = pluginDirectory(cleanup.add(Files.createTempDirectory("cat-argument-file-")), """
				# CAT launcher options for /elsewhere/bin
				--module-path "{bin}/runtime/modules"
				""");

			String notices = writeOrReport(plugin);

			requireThat(notices, "notices").contains(plugin.resolve(LauncherArgumentFile.PATH).toString());
			requireThat(Files.notExists(plugin.resolve(LauncherArgumentFile.PATH)), "noFile").isTrue();
		}
	}

	/**
	 * Verifies that no file is written from a template that is a symbolic link, and that the reason is reported.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void reportsLinkedTemplate() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-argument-file-"));
			Path plugin = root.resolve("plugin");
			Files.createDirectories(plugin.resolve("bin"));
			Path target = Files.writeString(root.resolve("template"), PACKAGED_TEMPLATE);
			Files.createSymbolicLink(plugin.resolve(LauncherArgumentFile.TEMPLATE), target);

			String notices = writeOrReport(plugin);

			requireThat(notices, "notices").contains(plugin.resolve(LauncherArgumentFile.PATH).toString());
			requireThat(Files.notExists(plugin.resolve(LauncherArgumentFile.PATH)), "noFile").isTrue();
		}
	}

	/**
	 * Verifies that a folder whose path holds a line break gets no argument file, and that the reason is reported.
	 *
	 * @throws IOException   if fixture I/O fails
	 * @throws SkipException if the platform is Windows, whose folder names cannot hold a line break
	 */
	@Test
	public void reportsFolderThatFileCannotName() throws IOException
	{
		if (Platform.current().isWindows())
			throw new SkipException("A Windows folder name cannot hold a line break");
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-argument-file-"));
			Path plugin = pluginDirectory(root.resolve("two\nlines"), PACKAGED_TEMPLATE);

			String notices = writeOrReport(plugin);

			requireThat(notices, "notices").contains("control character");
			requireThat(Files.notExists(plugin.resolve(LauncherArgumentFile.PATH)), "noFile").isTrue();
		}
	}

	/**
	 * Verifies that when the new file cannot take the argument file's place, here because a folder holds that place, the
	 * reason is reported and no partial file stays behind.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void reportsUnreplaceableFileAndLeavesNothing() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path plugin = pluginDirectory(cleanup.add(Files.createTempDirectory("cat-argument-file-")),
				PACKAGED_TEMPLATE);
			Files.createDirectory(plugin.resolve(LauncherArgumentFile.PATH));

			String notices = writeOrReport(plugin);

			requireThat(notices, "notices").contains(plugin.resolve(LauncherArgumentFile.PATH).toString());
			try (Stream<Path> entries = Files.list(plugin.resolve("bin")))
			{
				requireThat(entries.map(entry -> entry.getFileName().toString()).sorted().toList(), "entries").
					isEqualTo(List.of("launcher.args", "launcher.args.template"));
			}
		}
	}

	/**
	 * Creates a plugin directory that holds a {@code bin/} folder with a template.
	 *
	 * @param plugin   the plugin directory to create
	 * @param template the template's content
	 * @return the plugin directory
	 * @throws IOException if the plugin cannot be written
	 */
	private static Path pluginDirectory(Path plugin, String template) throws IOException
	{
		Files.createDirectories(plugin.resolve("bin"));
		Files.writeString(plugin.resolve(LauncherArgumentFile.TEMPLATE), template);
		return plugin;
	}

	/**
	 * Writes a plugin directory's argument file, reporting a failure.
	 *
	 * @param plugin the plugin directory
	 * @return what was reported
	 */
	private static String writeOrReport(Path plugin)
	{
		StringWriter notices = new StringWriter();
		LauncherArgumentFile.writeOrReport(plugin, Yielding.fileReplacer(), new PrintWriter(notices, true));
		return notices.toString();
	}
}
