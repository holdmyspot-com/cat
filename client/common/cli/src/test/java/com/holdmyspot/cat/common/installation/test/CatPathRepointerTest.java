package com.holdmyspot.cat.common.installation.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.ISO_8859_1;
import static java.nio.charset.StandardCharsets.UTF_16BE;
import static java.nio.charset.StandardCharsets.UTF_16LE;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.common.FileReplacer;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.PortableFiles;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.installation.CatPathRepointer;
import com.holdmyspot.cat.common.installation.HarnessInstallation;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.testng.SkipException;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;

/**
 * Tests {@link CatPathRepointer} on an installation that keeps its version folders in {@code plugins/cat} and copies of
 * them, whose names have {@code -} in place of {@code +}, in {@code cache/cat}.
 */
public final class CatPathRepointerTest
{
	/**
	 * The version of the command under test.
	 */
	private static final String OWN = "1.0+b0123456789ab";
	/**
	 * A replaced version.
	 */
	private static final String OLD = "1.0+bfedcba987654";
	/**
	 * {@link #OWN} as a copy folder names it.
	 */
	private static final String OWN_COPY = "1.0-b0123456789ab";
	/**
	 * {@link #OLD} as a copy folder names it.
	 */
	private static final String OLD_COPY = "1.0-bfedcba987654";
	/**
	 * The environment variable that names the harness's configuration directory.
	 */
	private static final String HOME_VARIABLE = "HARNESS_HOME";
	/**
	 * The environment variable that names another harness's configuration directory.
	 */
	private static final String OTHER_HOME_VARIABLE = "OTHER_HOME";
	/**
	 * The default configuration directory of each of the two harnesses, relative to the user's home, as a caller of the
	 * command supplies them. The command's own differs from the directory that holds the fixture's installation.
	 */
	private static final Map<String, Path> DEFAULT_HOMES = Map.of(HOME_VARIABLE, Path.of(".harness-default"),
		OTHER_HOME_VARIABLE, Path.of(".other"));
	/**
	 * The report of a run that found nothing to repair.
	 */
	private static final String NOTHING = "No file names a replaced CAT version folder.\n";

	/**
	 * Creates a test instance.
	 */
	public CatPathRepointerTest()
	{
	}

	/**
	 * Verifies that a path into a replaced version folder that no longer exists is changed to lead into the folder of
	 * the command's own version.
	 *
	 * @throws IOException if the fixture cannot be used
	 */
	@Test
	public void repointsReplacedFolder() throws IOException
	{
		// Requirement: R-I278
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = fixture(cleanup);
			Path script = fixture.write("build.sh", "#!/bin/sh\n" + fixture.oldTool() + " && $HOME/.harness/plugins/cat/" +
				OLD + "/bin/tool\n");

			Result result = fixture.repoint();

			requireThat(Files.readString(script, UTF_8), "script").isEqualTo("#!/bin/sh\n" + fixture.ownTool() +
				" && $HOME/.harness/plugins/cat/" + OWN + "/bin/tool\n");
			requireThat(result.out(), "out").isEqualTo("changed build.sh: 2\n");
			requireThat(result.status(), "status").isEqualTo(0);
		}
	}

	/**
	 * Verifies that a path is changed however it spells the installation's folder and its separators, in either form of
	 * the version folder's name.
	 *
	 * @throws IOException if the fixture cannot be used
	 */
	@Test
	public void repointsEachSpelling() throws IOException
	{
		// Requirement: R-I278
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = fixture(cleanup);
			Path linkedHome = Files.createSymbolicLink(fixture.root().resolve("linked-home"), fixture.home());
			String absolute = fixture.home().toString();
			List<String> lines = List.of(
				"#!/bin/sh",
				absolute + "/plugins/cat/{}/bin/tool",
				linkedHome + "/plugins/cat/{}/bin/tool",
				"~/.harness/plugins/cat/{}/bin/tool",
				"$HOME/.harness/plugins/cat/{}/bin/tool",
				"${HOME}/.harness/plugins/cat/{}/bin/tool",
				"\"$HOME\"/.harness/plugins/cat/{}/bin/tool",
				"\"${HOME}/.harness/plugins/cat/{}/bin/tool\"",
				"%USERPROFILE%\\.harness\\plugins\\cat\\{}\\bin\\tool",
				"$env:USERPROFILE\\.harness\\plugins\\cat\\{}\\bin\\tool",
				"$HARNESS_HOME/plugins/cat/{}/bin/tool",
				"${HARNESS_HOME}/plugins/cat/{}/bin/tool",
				"%HARNESS_HOME%/plugins/cat/{}/bin/tool",
				"$env:HARNESS_HOME/plugins/cat/{}/bin/tool",
				"\"~\\\\.harness\\\\plugins\\\\cat\\\\{}\\\\bin\\\\tool\"",
				"PATH=/usr/bin:" + absolute + "/plugins/cat/{}/bin:$PATH",
				"{\"command\": \"" + absolute + "/plugins/cat/{}/bin/tool --flag\"}",
				"run(--plugin=" + absolute + "/plugins/cat/{}, \"" + absolute + "/plugins/cat/{}/rules\")",
				absolute + "/plugins/cat/{}/bin/tool-$ARCH " + absolute + "/plugins/cat/{}/rules/*.md",
				"See " + absolute + "/plugins/cat/{}/bin/tool.");
			String content = String.join("\n", lines) + "\n";
			String copies = absolute + "/cache/cat/{}/bin/tool\n";
			Path script = fixture.write("deploy.sh", content.replace("{}", OLD) + copies.replace("{}", OLD_COPY));

			Result result = fixture.repoint();

			requireThat(Files.readString(script, UTF_8), "script").
				isEqualTo(content.replace("{}", OWN) + copies.replace("{}", OWN_COPY));
			requireThat(result.out(), "out").isEqualTo("changed deploy.sh: 22\n");
		}
	}

	/**
	 * Verifies that on Windows a program that a path names without its extension counts as present when its file with an
	 * extension that Windows runs, or its PowerShell file, is, and that elsewhere it does not.
	 *
	 * @param platform  the platform
	 * @param extension the extension of the program's file
	 * @param changed   whether the path is changed
	 * @throws IOException if the fixture cannot be used
	 */
	@Test(dataProvider = "programExtensions")
	public void repointsWindowsProgramWithoutExtension(Platform platform, String extension, boolean changed)
		throws IOException
	{
		// Requirement: R-I278
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = fixture(cleanup);
			fixture.addOwnFile("bin/probe" + extension);
			fixture.addOwnFile("bin/named.sh" + extension);
			String program = fixture.home() + "/plugins/cat/{}/bin/probe\n";
			// A program that the path names with an extension does not stand for a file with one more
			String named = fixture.home() + "/plugins/cat/" + OLD + "/bin/named.sh\n";
			String content = "#!/bin/sh\n" + program + named;
			Path script = fixture.write("build.sh", content.replace("{}", OLD));

			fixture.repoint(platform, fixture.environment(), Optional.of(OWN), List.of(fixture.project().toString()));

			String expectedVersion = OLD;
			if (changed)
				expectedVersion = OWN;
			requireThat(Files.readString(script, UTF_8), "script").isEqualTo(content.replace("{}", expectedVersion));
		}
	}

	/**
	 * Supplies platforms and the files that a program named without an extension can stand for.
	 *
	 * @return the platform, the file's extension and whether the path is changed
	 */
	@DataProvider
	public Object[][] programExtensions()
	{
		return new Object[][]{{Platform.WINDOWS_X64, ".com", true}, {Platform.WINDOWS_X64, ".exe", true},
			{Platform.WINDOWS_X64, ".bat", true}, {Platform.WINDOWS_X64, ".cmd", true},
			{Platform.WINDOWS_X64, ".vbs", true}, {Platform.WINDOWS_X64, ".vbe", true},
			{Platform.WINDOWS_X64, ".js", true}, {Platform.WINDOWS_X64, ".jse", true},
			{Platform.WINDOWS_X64, ".wsf", true}, {Platform.WINDOWS_X64, ".wsh", true},
			{Platform.WINDOWS_X64, ".msc", true}, {Platform.WINDOWS_X64, ".ps1", true},
			{Platform.WINDOWS_X64, ".exe1", false}, {Platform.LINUX_X64, ".cmd", false}};
	}

	/**
	 * Verifies that a path into a replaced version folder that still exists is changed too.
	 *
	 * @throws IOException if the fixture cannot be used
	 */
	@Test
	public void repointsFolderThatStillExists() throws IOException
	{
		// Requirement: R-I278
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = fixture(cleanup);
			Path oldBin = Files.createDirectories(fixture.home().resolve("plugins/cat/" + OLD + "/bin"));
			Files.writeString(oldBin.resolve("tool"), "old", UTF_8);
			Path script = fixture.write("build.sh", "#!/bin/sh\n" + fixture.oldTool() + "\n");

			fixture.repoint();

			requireThat(Files.readString(script, UTF_8), "script").isEqualTo("#!/bin/sh\n" + fixture.ownTool() + "\n");
		}
	}

	/**
	 * Verifies that only the version folder's name changes: line endings, bytes that are not UTF-8, the absence of a
	 * final newline, the file's permissions and a path that a large file holds across two reads are all kept.
	 *
	 * @throws IOException if the fixture cannot be used
	 */
	@Test
	public void keepsRestOfFile() throws IOException
	{
		// Requirement: R-I278
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = fixture(cleanup);
			String bytes = "#!/bin/sh\r\necho ÿ é\r\n" + fixture.oldTool() + "\r\nlast";
			Path script = Files.write(fixture.project().resolve("build.sh"), bytes.getBytes(ISO_8859_1));
			boolean hasModes = PortableFiles.hasModes(script);
			Set<PosixFilePermission> permissions = PosixFilePermissions.fromString("rwxr-x---");
			if (hasModes)
				Files.setPosixFilePermissions(script, permissions);
			// The reads are 65,536 characters long, so each of these paths starts before a boundary and ends after it
			Map<Path, String> large = new HashMap<>();
			for (int before : List.of(1, 20, 45, 70, 4_100, 8_200))
			{
				String content = "#!/bin/sh\n" + "#".repeat(65_536 - 10 - before) + "\n" + fixture.oldTool() + "\n" +
					("x".repeat(99) + "\n").repeat(2_000) + fixture.oldTool() + "\n";
				large.put(fixture.write("large-" + before + ".sh", content), content);
			}

			Result result = fixture.repoint();

			requireThat(new String(Files.readAllBytes(script), ISO_8859_1), "script").
				isEqualTo(bytes.replace(OLD, OWN));
			if (hasModes)
				requireThat(Files.getPosixFilePermissions(script), "permissions").isEqualTo(permissions);
			for (Map.Entry<Path, String> entry : large.entrySet())
			{
				requireThat(Files.readString(entry.getKey(), UTF_8), "large").
					isEqualTo(entry.getValue().replace(OLD, OWN));
			}
			requireThat(result.out(), "out").contains("changed large-1.sh: 2\n").contains("changed large-45.sh: 2\n");
			try (Stream<Path> entries = Files.list(fixture.project()))
			{
				requireThat(entries.count(), "fileCount").isEqualTo(7L);
			}
		}
	}

	/**
	 * Verifies that a second run changes no file and finds nothing to repair.
	 *
	 * @throws IOException if the fixture cannot be used
	 */
	@Test
	public void changesNothingOnSecondRun() throws IOException
	{
		// Requirement: R-I278
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = fixture(cleanup);
			Path script = fixture.write("build.sh", "#!/bin/sh\n" + fixture.oldTool() + "\n");
			fixture.repoint();
			FileTime written = FileTime.from(Instant.parse("2000-01-01T00:00:00Z"));
			Files.setLastModifiedTime(script, written);

			Result result = fixture.repoint();

			requireThat(result.out(), "out").isEqualTo(NOTHING);
			requireThat(Files.getLastModifiedTime(script), "lastModified").isEqualTo(written);
		}
	}

	/**
	 * Verifies that paths into the active version are left without a word.
	 *
	 * @throws IOException if the fixture cannot be used
	 */
	@Test
	public void leavesActiveVersion() throws IOException
	{
		// Requirement: R-I278
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = fixture(cleanup);
			String content = "#!/bin/sh\n" + fixture.ownTool() + "\n" + fixture.home() + "/cache/cat/" + OWN_COPY +
				"/bin/tool\n" + fixture.home() + "/plugins/cat/" + OWN + "/bin/gone\n$UNKNOWN/cat/" + OWN + "/bin/tool\n";
			Path script = fixture.write("build.sh", content);

			Result result = fixture.repoint();

			requireThat(Files.readString(script, UTF_8), "script").isEqualTo(content);
			requireThat(result.out(), "out").isEqualTo(NOTHING);
		}
	}

	/**
	 * Verifies that a path into another installation is never changed: one whose folder exists is left without a word,
	 * and one whose folder is missing is reported.
	 *
	 * @throws IOException if the fixture cannot be used
	 */
	@Test
	public void leavesOtherInstallation() throws IOException
	{
		// Requirement: R-I278
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = fixture(cleanup);
			Path other = fixture.root().resolve("other/.harness");
			Files.createDirectories(other.resolve("plugins/cat/" + OLD + "/bin"));
			String content = "#!/bin/sh\n" + other + "/plugins/cat/" + OLD + "/bin/tool\n" +
				other + "/cache/cat/" + OLD_COPY + "/bin/tool\n" +
				fixture.root().resolve("backup/user/.harness") + "/plugins/cat/" + OLD + "/bin/tool\n";
			Path script = fixture.write("build.sh", content);

			Result result = fixture.repoint();

			requireThat(Files.readString(script, UTF_8), "script").isEqualTo(content);
			requireThat(result.out(), "out").
				isEqualTo("left build.sh: 2, another CAT installation's folder, which does not exist\n");
			requireThat(result.status(), "status").isEqualTo(0);
		}
	}

	/**
	 * Verifies that a path whose file the active version does not have is left and reported.
	 *
	 * @throws IOException if the fixture cannot be used
	 */
	@Test
	public void leavesPathMissingInActiveVersion() throws IOException
	{
		// Requirement: R-I278
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = fixture(cleanup);
			// The copy folder names versions with "-", so the last path has no counterpart in the "+" form that it uses
			String content = "#!/bin/sh\n" + fixture.home() + "/plugins/cat/" + OLD + "/bin/gone\n" +
				fixture.home() + "/plugins/cat/" + OLD + "/bin/gone/x-$ARCH\n" +
				fixture.home() + "/cache/cat/" + OLD + "/bin/tool\n";
			Path script = fixture.write("build.sh", content);

			Result result = fixture.repoint();

			requireThat(Files.readString(script, UTF_8), "script").isEqualTo(content);
			requireThat(result.out(), "out").isEqualTo("left build.sh: 3, no counterpart in the active version\n");
		}
	}

	/**
	 * Verifies that a path whose start the command cannot resolve is left and reported.
	 *
	 * @throws IOException if the fixture cannot be used
	 */
	@Test
	public void leavesUnresolvedStart() throws IOException
	{
		// Requirement: R-I278
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = fixture(cleanup);
			String content = "#!/bin/sh\n" +
				"../plugins/cat/{}/bin/tool\n" +
				"cat/{}/bin/tool\n" +
				"$PLUGINS/cat/{}/bin/tool\n" +
				"\"$PLUGINS\"/plugins/cat/{}/bin/tool\n" +
				"$(dirname \"$0\")/plugins/cat/{}/bin/tool\n" +
				"~other/.harness/plugins/cat/{}/bin/tool\n" +
				"$HARNESS_HOME/plugins/cat/{}/bin/tool\n" +
				"/usr/bin/env bash ../cat/{}/bin/tool\n";
			Path script = fixture.write("build.sh", content.replace("{}", OLD));
			Map<String, String> environment = fixture.environment();
			environment.remove(HOME_VARIABLE);

			Result result = fixture.repoint(Platform.current(), environment, Optional.of(OWN),
				List.of(fixture.project().toString()));

			requireThat(Files.readString(script, UTF_8), "script").isEqualTo(content.replace("{}", OLD));
			requireThat(result.out(), "out").isEqualTo("left build.sh: 8, its start cannot be resolved\n");
		}
	}

	/**
	 * Verifies that a name that only starts like a version folder's name is not one.
	 *
	 * @throws IOException if the fixture cannot be used
	 */
	@Test
	public void leavesLongerPath() throws IOException
	{
		// Requirement: R-I278
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = fixture(cleanup);
			String prefix = fixture.home() + "/plugins/cat/" + OLD;
			String content = "#!/bin/sh\n" + prefix + "-backup/bin/tool\n" + prefix + ".bak/bin/tool\n" +
				prefix + "0/bin/tool\n" + prefix + "_1/bin/tool\n" + fixture.home() + "/plugins/bobcat/" + OLD +
				"/bin/tool\n";
			Path script = fixture.write("build.sh", content);

			Result result = fixture.repoint();

			requireThat(Files.readString(script, UTF_8), "script").isEqualTo(content);
			requireThat(result.out(), "out").isEqualTo(NOTHING);
		}
	}

	/**
	 * Verifies that a script that is a log or lies in a folder of logs, reports or results is left and reported.
	 *
	 * @throws IOException if the fixture cannot be used
	 */
	@Test
	public void leavesScriptsInRecordFolders() throws IOException
	{
		// Requirement: R-I278
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = fixture(cleanup);
			String content = "#!/bin/sh\n" + fixture.oldTool() + "\n";
			List<String> records = List.of("log/a.sh", "logs/a.sh", "report/a.sh", "reports/a.sh", "result/a.sh",
				"sub/results/deep/a.sh", "trace.log");
			List<Path> files = new ArrayList<>();
			for (String record : records)
				files.add(fixture.write(record, content));

			Result result = fixture.repoint();

			for (Path file : files)
				requireThat(Files.readString(file, UTF_8), "content").isEqualTo(content);
			String expected = records.stream().sorted().
				map(record -> "left " + record + ": 1, in a log, report or result\n").
				collect(Collectors.joining());
			requireThat(result.out(), "out").isEqualTo(expected);
		}
	}

	/**
	 * Verifies that a script below a folder whose name ends in {@code -reports} or {@code -results}, in any letter case,
	 * is left and reported, while a script that only resembles one by its own name or its folder's name changes.
	 *
	 * @throws IOException if the fixture cannot be used
	 */
	@Test
	public void leavesOnlyFoldersEndingInRecordSuffixes() throws IOException
	{
		// Requirement: R-I278
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = fixture(cleanup);
			String content = "#!/bin/sh\n" + fixture.oldTool() + "\n";
			// The files of a folder whose name ends in -reports or -results, at any depth, are records
			List<String> records = List.of("surefire-reports/a.sh", "test-results/a.sh", "sub/Failsafe-Reports/deep/a.sh",
				"JMH-RESULTS/a.sh");
			// Not records: a file's own name does not count, and a folder's name must end in the hyphen and the plural
			List<String> others = List.of("print-reports", "check-results", "reports-tool/a.sh", "myresults/a.sh");
			SortedMap<String, String> lines = new TreeMap<>();
			List<Path> recordFiles = new ArrayList<>();
			for (String record : records)
			{
				recordFiles.add(fixture.write(record, content));
				lines.put(record, "left " + record + ": 1, in a log, report or result\n");
			}
			List<Path> otherFiles = new ArrayList<>();
			for (String other : others)
			{
				otherFiles.add(fixture.write(other, content));
				lines.put(other, "changed " + other + ": 1\n");
			}

			Result result = fixture.repoint();

			for (Path file : recordFiles)
				requireThat(Files.readString(file, UTF_8), "record").isEqualTo(content);
			for (Path file : otherFiles)
				requireThat(Files.readString(file, UTF_8), "other").isEqualTo("#!/bin/sh\n" + fixture.ownTool() + "\n");
			requireThat(result.out(), "out").isEqualTo(String.join("", lines.values()));
		}
	}

	/**
	 * Verifies that files that Git does not track, or ignores, are repaired too.
	 *
	 * @throws IOException if the fixture cannot be used
	 */
	@Test
	public void coversUntrackedAndIgnoredFiles() throws IOException
	{
		// Requirement: R-I278
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = fixture(cleanup);
			fixture.write(".git/HEAD", "ref: refs/heads/main\n");
			fixture.write(".gitignore", "ignored.sh\nbuild/\n");
			String content = "#!/bin/sh\n" + fixture.oldTool() + "\n";
			List<Path> files = List.of(fixture.write("ignored.sh", content), fixture.write("build/a.sh", content),
				fixture.write(".hidden/a.sh", content), fixture.write(".cat/work/a.sh", content),
				fixture.write("sessions/a.sh", content));

			fixture.repoint();

			for (Path file : files)
				requireThat(Files.readString(file, UTF_8), "content").isEqualTo(content.replace(OLD, OWN));
		}
	}

	/**
	 * Verifies that the command searches neither Git's folder, a checkout nested in the project, the session folders nor
	 * a harness's configuration directory inside the project, whether it holds the command, a variable names it or it is
	 * a default one in the user's home, while it searches another folder that has a default one's name.
	 *
	 * @throws IOException if the fixture cannot be used
	 */
	@Test
	public void skipsFoldersOutsideProject() throws IOException
	{
		// Requirement: R-I278
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = fixture(cleanup);
			// The project is the user's home, which holds the harnesses' configuration directories
			Path project = fixture.home().getParent();
			String content = "#!/bin/sh\n" + fixture.oldTool() + "\n";
			fixture.writeTo(project.resolve("nested/.git"), "gitdir: elsewhere\n");
			fixture.writeTo(project.resolve("clone/.git/HEAD"), "ref: refs/heads/main\n");
			List<Path> skipped = List.of(fixture.writeTo(project.resolve(".git/hooks/pre-commit"), content),
				fixture.writeTo(project.resolve("nested/a.sh"), content),
				fixture.writeTo(project.resolve("clone/sub/a.sh"), content),
				fixture.writeTo(project.resolve(".cat/sessions/1/temp/a.sh"), content),
				fixture.writeTo(fixture.home().resolve("hooks/a.sh"), content),
				fixture.writeTo(project.resolve(".harness-default/a.sh"), content),
				fixture.writeTo(project.resolve(".other/a.sh"), content),
				fixture.writeTo(project.resolve("named-own/a.sh"), content),
				fixture.writeTo(project.resolve("moved-other/a.sh"), content));
			List<Path> searched = List.of(fixture.writeTo(project.resolve("a.sh"), content),
				fixture.writeTo(project.resolve("sub/.harness-default/a.sh"), content),
				fixture.writeTo(project.resolve("sub/.other/a.sh"), content));
			Map<String, String> environment = fixture.environment();
			environment.put(HOME_VARIABLE, project.resolve("named-own").toString());
			// A variable may name the folder through a link
			Path link = Files.createSymbolicLink(fixture.root().resolve("other-link"), project.resolve("moved-other"));
			environment.put(OTHER_HOME_VARIABLE, link.toString());

			Result result = fixture.repoint(Platform.current(), environment, Optional.of(OWN),
				List.of(project.toString()));

			for (Path file : skipped)
				requireThat(Files.readString(file, UTF_8), "content").isEqualTo(content);
			for (Path file : searched)
				requireThat(Files.readString(file, UTF_8), "searched").isEqualTo(content.replace(OLD, OWN));
			requireThat(result.out(), "out").isEqualTo("""
				changed a.sh: 1
				changed sub/.harness-default/a.sh: 1
				changed sub/.other/a.sh: 1
				""");
		}
	}

	/**
	 * Verifies that on Windows the command looks for a harness's default configuration directory in the folder that
	 * {@code USERPROFILE} names, not in the one that {@code HOME} names.
	 *
	 * @throws IOException if the fixture cannot be used
	 */
	@Test
	public void skipsHomesOfWindowsProfile() throws IOException
	{
		// Requirement: R-I278
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = fixture(cleanup);
			String content = "#!/bin/sh\n" + fixture.oldTool() + "\n";
			Path skipped = fixture.write("profile/.other/a.sh", content);
			Path searched = fixture.write("shell-home/.other/a.sh", content);
			Map<String, String> environment = fixture.environment();
			environment.put("USERPROFILE", fixture.project().resolve("profile").toString());
			environment.put("HOME", fixture.project().resolve("shell-home").toString());

			Result result = fixture.repoint(Platform.WINDOWS_X64, environment, Optional.of(OWN),
				List.of(fixture.project().toString()));

			requireThat(Files.readString(skipped, UTF_8), "skipped").isEqualTo(content);
			requireThat(Files.readString(searched, UTF_8), "searched").isEqualTo(content.replace(OLD, OWN));
			requireThat(result.out(), "out").isEqualTo("changed shell-home/.other/a.sh: 1\n");
		}
	}

	/**
	 * Verifies that the command repairs a project when an environment variable holds text that is not a path, and that
	 * without a variable that names the user's home it searches a folder that has a default one's name.
	 *
	 * @throws IOException if the fixture cannot be used
	 */
	@Test
	public void ignoresVariableThatNamesNoFolder() throws IOException
	{
		// Requirement: R-I278
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = fixture(cleanup);
			String content = "#!/bin/sh\n" + fixture.oldTool() + "\n";
			Path searched = fixture.write(".other/a.sh", content);
			Map<String, String> environment = fixture.environment();
			environment.remove("HOME");
			environment.remove("USERPROFILE");
			environment.put(OTHER_HOME_VARIABLE, "not\0a-path");

			Result result = fixture.repoint(Platform.current(), environment, Optional.of(OWN),
				List.of(fixture.project().toString()));

			requireThat(Files.readString(searched, UTF_8), "searched").isEqualTo(content.replace(OLD, OWN));
			requireThat(result.out(), "out").isEqualTo("changed .other/a.sh: 1\n");
			requireThat(result.status(), "status").isEqualTo(0);
		}
	}

	/**
	 * Supplies the two byte orders of UTF-16.
	 *
	 * @return the encoding and its byte order
	 */
	@DataProvider
	public Object[][] utf16ByteOrders()
	{
		return new Object[][]{{UTF_16LE, ByteOrder.LITTLE_ENDIAN}, {UTF_16BE, ByteOrder.BIG_ENDIAN}};
	}

	/**
	 * Verifies that the command reads a file that starts with a UTF-16 byte-order mark as text and writes a changed
	 * script back in the same encoding with the mark, while it leaves alone, without listing them, a file that holds NUL
	 * bytes and no mark, a marked file that holds a NUL character and a marked file that is not valid UTF-16.
	 *
	 * @param encoding the encoding
	 * @param order    the encoding's byte order
	 * @throws IOException if the fixture cannot be used
	 */
	@Test(dataProvider = "utf16ByteOrders")
	public void repointsMarkedUtf16Script(Charset encoding, ByteOrder order) throws IOException
	{
		// Requirement: R-I278
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = fixture(cleanup);
			// A path through this link resolves only if the command decodes the link's name
			Path link = Files.createSymbolicLink(fixture.root().resolve("b\u00fcro-\u4e8b\u52d9"), fixture.home());
			String linkedTool = fixture.oldTool().replace(fixture.home().toString(), link.toString());
			// Text outside Latin-1, with one character that UTF-16 stores as two units
			String program = "\uFEFF#!/bin/sh\n# \u8aac\u660e \ud83d\udd1e\n" +
				fixture.oldTool() + "\n" + linkedTool + "\n";
			String pathFirst = "\uFEFF" + fixture.oldTool() + "\n";
			Path shebang = Files.writeString(fixture.project().resolve("build"), program, encoding);
			Path pathAfterMark = Files.writeString(fixture.project().resolve("first.ps1"), pathFirst, encoding);
			Path notes = Files.writeString(fixture.project().resolve("notes.txt"), pathFirst, encoding);
			Path unmarked = Files.writeString(fixture.project().resolve("unmarked.sh"), fixture.oldTool() + "\n",
				encoding);
			Path withNul = Files.writeString(fixture.project().resolve("nul.sh"), pathFirst + "\0", encoding);
			byte[] text = pathFirst.getBytes(encoding);
			byte[] unpaired = ByteBuffer.allocate(text.length + Character.BYTES).order(order).put(text).
				putChar('\ud800').array();
			Path malformed = Files.write(fixture.project().resolve("malformed.sh"), unpaired);

			Result result = fixture.repoint();

			requireThat(Files.readAllBytes(shebang), "shebang").isEqualTo(program.replace(OLD, OWN).getBytes(encoding));
			requireThat(Files.readAllBytes(pathAfterMark), "pathAfterMark").
				isEqualTo(pathFirst.replace(OLD, OWN).getBytes(encoding));
			requireThat(Files.readAllBytes(notes), "notes").isEqualTo(text);
			requireThat(Files.readAllBytes(unmarked), "unmarked").
				isEqualTo((fixture.oldTool() + "\n").getBytes(encoding));
			requireThat(Files.readAllBytes(withNul), "withNul").isEqualTo((pathFirst + "\0").getBytes(encoding));
			requireThat(Files.readAllBytes(malformed), "malformed").isEqualTo(unpaired);
			requireThat(result.out(), "out").isEqualTo("""
				changed build: 2
				changed first.ps1: 1
				left notes.txt: 1, in a file that is not a script, executable or configuration file
				""");
			requireThat(result.err(), "err").isEmpty();
			requireThat(result.status(), "status").isEqualTo(0);
		}
	}

	/**
	 * Verifies that the command follows no symbolic link and leaves binary files alone, without reporting a failure.
	 *
	 * @throws IOException if the fixture cannot be used
	 */
	@Test
	public void skipsLinksAndBinaryFiles() throws IOException
	{
		// Requirement: R-I278
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = fixture(cleanup);
			String content = "#!/bin/sh\n" + fixture.oldTool() + "\n";
			Path outside = fixture.writeTo(fixture.root().resolve("outside/a.sh"), content);
			Files.createSymbolicLink(fixture.project().resolve("file-link.sh"), outside);
			Files.createSymbolicLink(fixture.project().resolve("folder-link"), outside.getParent());
			Path binary = fixture.write("binary.sh", content + "\0");
			Path lateBinary = fixture.write("late.sh", content + "#".repeat(200_000) + "\n\0");
			Path text = fixture.write("text.sh", content);

			Result result = fixture.repoint();

			requireThat(Files.readString(outside, UTF_8), "outside").isEqualTo(content);
			requireThat(Files.isSymbolicLink(fixture.project().resolve("file-link.sh")), "linkKept").isTrue();
			requireThat(Files.readString(binary, UTF_8), "binary").isEqualTo(content + "\0");
			requireThat(Files.readString(lateBinary, UTF_8), "lateBinary").
				isEqualTo(content + "#".repeat(200_000) + "\n\0");
			requireThat(Files.readString(text, UTF_8), "text").isEqualTo(content.replace(OLD, OWN));
			requireThat(result.out(), "out").isEqualTo("changed text.sh: 1\n");
			requireThat(result.err(), "err").isEmpty();
			requireThat(result.status(), "status").isEqualTo(0);
		}
	}

	/**
	 * Verifies that the command changes files that are scripts by their first line, their permissions, their extension
	 * or their name.
	 *
	 * @throws IOException if the fixture cannot be used
	 */
	@Test
	public void changesEachKindOfScript() throws IOException
	{
		// Requirement: R-I278
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = fixture(cleanup);
			String content = fixture.oldTool() + "\n";
			List<Path> scripts = new ArrayList<>();
			scripts.add(fixture.write("shebang", "#!/usr/bin/env bash\n" + content));
			for (String name : List.of("a.sh", "a.bash", "a.zsh", "a.ps1", "a.cmd", "a.BAT", "a.py", "a.mjs", "a.ts",
				"a.rb", "a.pl", "Makefile", "rules.mk", "justfile", "Dockerfile", "CMakeLists.txt"))
			{
				scripts.add(fixture.write(name, content));
			}
			Path executable = fixture.write("executable", content);
			if (PortableFiles.hasModes(executable))
			{
				Files.setPosixFilePermissions(executable, PosixFilePermissions.fromString("rwx------"));
				scripts.add(executable);
			}

			fixture.repoint();

			for (Path script : scripts)
			{
				requireThat(Files.readString(script, UTF_8), script.getFileName().toString()).
					contains(fixture.ownTool());
			}
		}
	}

	/**
	 * Verifies that the command changes a path in a configuration file of each extension, in any letter case, and in a
	 * file that is named {@code .env} or ends in {@code .env}.
	 *
	 * @throws IOException if the fixture cannot be used
	 */
	@Test
	public void repointsEachConfigurationFile() throws IOException
	{
		// Requirement: R-I278
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = fixture(cleanup);
			List<String> names = List.of("a.json", "a.jsonc", "a.toml", "a.yaml", "a.yml", "a.ini", "a.cfg", "a.conf",
				"a.properties", "a.xml", ".env", "prod.env", "upper/B.JSON", "upper/.ENV");
			List<Path> files = new ArrayList<>();
			for (String name : names)
				files.add(fixture.write(name, "tool=\"" + fixture.oldTool() + "\"\n"));

			Result result = fixture.repoint();

			for (Path file : files)
			{
				requireThat(Files.readString(file, UTF_8), file.getFileName().toString()).
					isEqualTo("tool=\"" + fixture.ownTool() + "\"\n");
			}
			requireThat(result.out(), "out").isEqualTo(names.stream().sorted().
				map(name -> "changed " + name + ": 1\n").collect(Collectors.joining()));
		}
	}

	/**
	 * Verifies that a configuration file that lies in a folder of logs, reports or results is left and reported, and that
	 * the command does not search a harness's configuration directory inside the project for configuration files.
	 *
	 * @throws IOException if the fixture cannot be used
	 */
	@Test
	public void leavesExcludedConfiguration() throws IOException
	{
		// Requirement: R-I278
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = fixture(cleanup);
			String content = "{\"command\": \"" + fixture.oldTool() + "\"}\n";
			List<String> records = List.of("logs/a.json", "reports/a.xml", "results/a.env");
			List<Path> files = new ArrayList<>();
			for (String record : records)
				files.add(fixture.write(record, content));
			files.add(fixture.write(".harness-default/settings.json", content));
			files.add(fixture.write(".other/config.toml", content));

			// The project is the user's home, which holds the harnesses' default configuration directories
			Map<String, String> environment = fixture.environment();
			environment.put("HOME", fixture.project().toString());
			environment.put("USERPROFILE", fixture.project().toString());
			Result result = fixture.repoint(Platform.current(), environment, Optional.of(OWN),
				List.of(fixture.project().toString()));

			for (Path file : files)
				requireThat(Files.readString(file, UTF_8), "content").isEqualTo(content);
			requireThat(result.out(), "out").isEqualTo(records.stream().
				map(record -> "left " + record + ": 1, in a log, report or result\n").collect(Collectors.joining()));
		}
	}

	/**
	 * Verifies that on Windows the command changes a path in a text file with each extension that Windows runs as a
	 * program, in any letter case, and that on Linux it changes only those files without permission to execute them whose
	 * extension is a script's on every platform, and reports the others as left.
	 *
	 * @param platform the platform
	 * @throws IOException if the fixture cannot be used
	 */
	@Test(dataProvider = "platforms")
	public void repointsEachExecutableExtension(Platform platform) throws IOException
	{
		// Requirement: R-I278
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = fixture(cleanup);
			List<String> names = List.of("a.com", "a.exe", "a.bat", "a.cmd", "a.vbs", "a.vbe", "a.js", "a.jse", "a.wsf",
				"a.wsh", "a.msc", "a.ps1", "upper/B.EXE");
			List<Path> files = new ArrayList<>();
			for (String name : names)
				files.add(fixture.write(name, "run " + fixture.oldTool() + "\n"));
			List<String> changed = names;
			if (platform == Platform.LINUX_X64)
				changed = List.of("a.bat", "a.cmd", "a.js", "a.ps1");

			Result result = fixture.repoint(platform, fixture.environment(), Optional.of(OWN),
				List.of(fixture.project().toString()));

			for (int i = 0; i < names.size(); ++i)
			{
				String name = names.get(i);
				String expectedTool = fixture.oldTool();
				if (changed.contains(name))
					expectedTool = fixture.ownTool();
				requireThat(Files.readString(files.get(i), UTF_8), name).isEqualTo("run " + expectedTool + "\n");
			}
			List<String> reported = new ArrayList<>();
			for (String name : names.stream().sorted().toList())
			{
				String line = "left " + name + ": 1, in a file that is not a script, executable or configuration file\n";
				if (changed.contains(name))
					line = "changed " + name + ": 1\n";
				reported.add(line);
			}
			requireThat(result.out(), "out").isEqualTo(String.join("", reported));
		}
	}

	/**
	 * Supplies a platform that runs programs by their extension and one that runs them by their permissions.
	 *
	 * @return the platform
	 */
	@DataProvider
	public Object[][] platforms()
	{
		return new Object[][]{{Platform.WINDOWS_X64}, {Platform.LINUX_X64}};
	}

	/**
	 * Verifies that a program or configuration file that holds a NUL byte is not changed, whatever makes it one, even if
	 * it holds a path into a replaced version folder.
	 *
	 * @throws IOException if the fixture cannot be used
	 */
	@Test
	public void leavesBinaryPrograms() throws IOException
	{
		// Requirement: R-I278
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = fixture(cleanup);
			String content = "MZ\0\0\n" + fixture.oldTool() + "\n";
			List<Path> files = new ArrayList<>();
			for (String name : List.of("tool.exe", "tool.com", "settings.json"))
				files.add(fixture.write(name, content));
			Path executable = fixture.write("tool", content);
			if (PortableFiles.hasModes(executable))
				Files.setPosixFilePermissions(executable, PosixFilePermissions.fromString("rwxr-xr-x"));
			files.add(executable);

			Result result = fixture.repoint();

			for (Path file : files)
				requireThat(Files.readString(file, UTF_8), file.getFileName().toString()).isEqualTo(content);
			requireThat(result.out(), "out").isEqualTo(NOTHING);
		}
	}

	/**
	 * Verifies that a text file that is neither a script, an executable nor a configuration file is left and reported,
	 * including one whose name only resembles a configuration file's.
	 *
	 * @throws IOException if the fixture cannot be used
	 */
	@Test
	public void leavesOtherText() throws IOException
	{
		// Requirement: R-I278
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = fixture(cleanup);
			String content = "See " + fixture.oldTool() + "\n";
			List<String> names = List.of(".env.local", "env", "exe", "json", "notes.md", "notes.txt", "settings.json.bak");
			List<Path> files = new ArrayList<>();
			for (String name : names)
				files.add(fixture.write(name, content));

			Result result = fixture.repoint();

			for (Path file : files)
				requireThat(Files.readString(file, UTF_8), file.getFileName().toString()).isEqualTo(content);
			requireThat(result.out(), "out").isEqualTo(names.stream().
				map(name -> "left " + name + ": 1, in a file that is not a script, executable or configuration file\n").
				collect(Collectors.joining()));
		}
	}

	/**
	 * Verifies that a file that starts with a UTF-8 byte-order mark is a script when {@code #!} follows the mark, and
	 * that its paths are changed while the mark stays.
	 *
	 * @throws IOException if the fixture cannot be used
	 */
	@Test
	public void repointsScriptAfterUtf8Mark() throws IOException
	{
		// Requirement: R-I278
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = fixture(cleanup);
			String content = "\uFEFF#!/bin/sh\n" + fixture.oldTool() + "\n";
			Path script = fixture.write("build", content);

			Result result = fixture.repoint();

			requireThat(Files.readString(script, UTF_8), "script").isEqualTo(content.replace(OLD, OWN));
			requireThat(result.out(), "out").isEqualTo("changed build: 1\n");
		}
	}

	/**
	 * Verifies that a path that the file's text starts with is changed, with or without a UTF-8 byte-order mark before
	 * the text.
	 *
	 * @param mark the mark, or an empty string
	 * @throws IOException if the fixture cannot be used
	 */
	@Test(dataProvider = "utf8Marks")
	public void repointsPathAtStartOfFile(String mark) throws IOException
	{
		// Requirement: R-I278
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = fixture(cleanup);
			Path script = fixture.write("build.sh", mark + fixture.oldTool() + "\n");

			Result result = fixture.repoint();

			requireThat(Files.readString(script, UTF_8), "script").isEqualTo(mark + fixture.ownTool() + "\n");
			requireThat(result.out(), "out").isEqualTo("changed build.sh: 1\n");
		}
	}

	/**
	 * Supplies the texts that may precede a file's text: none, and the UTF-8 byte-order mark.
	 *
	 * @return the text
	 */
	@DataProvider
	public Object[][] utf8Marks()
	{
		return new Object[][]{{""}, {"\uFEFF"}};
	}

	/**
	 * Verifies that the report names each changed file and each path that was left, with the reason, sorted by file.
	 *
	 * @throws IOException if the fixture cannot be used
	 */
	@Test
	public void reportsChangedAndLeftPaths() throws IOException
	{
		// Requirement: R-I279
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = fixture(cleanup);
			String gone = fixture.home() + "/plugins/cat/" + OLD + "/bin/gone";
			fixture.write("z.sh", "#!/bin/sh\n" + fixture.oldTool() + "\n");
			fixture.write("a/b.sh", "#!/bin/sh\n" + fixture.oldTool() + "\n" + gone + "\n../cat/" + OLD + "\n" + gone +
				"\n");
			fixture.write("m.sh", "#!/bin/sh\nrm -r " + fixture.root().resolve("nowhere") + "/cat/" + OLD + "\n");

			Result result = fixture.repoint();

			requireThat(result.out(), "out").isEqualTo("""
				changed a/b.sh: 1
				left a/b.sh: 2, no counterpart in the active version
				left a/b.sh: 1, its start cannot be resolved
				left m.sh: 1, another CAT installation's folder, which does not exist
				changed z.sh: 1
				""");
			requireThat(result.err(), "err").isEmpty();
			requireThat(result.status(), "status").isEqualTo(0);
		}
	}

	/**
	 * Verifies that a project without an old path gets one line that says so.
	 *
	 * @throws IOException if the fixture cannot be used
	 */
	@Test
	public void reportsNothingToRepair() throws IOException
	{
		// Requirement: R-I279
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = fixture(cleanup);
			fixture.write("build.sh", "#!/bin/sh\necho build\n");

			Result result = fixture.repoint();

			requireThat(result.out(), "out").isEqualTo(NOTHING);
			requireThat(result.err(), "err").isEmpty();
			requireThat(result.status(), "status").isEqualTo(0);
		}
	}

	/**
	 * Verifies that wrong arguments are named, followed by the usage, and change nothing.
	 *
	 * @param arguments the arguments, where {@code {project}} stands for the project folder
	 * @param problem   the line that names what is wrong
	 * @throws IOException if the fixture cannot be used
	 */
	@Test(dataProvider = "wrongArguments")
	public void refusesWrongArguments(List<String> arguments, String problem) throws IOException
	{
		// Requirement: R-I279
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = fixture(cleanup);
			String content = "#!/bin/sh\n" + fixture.oldTool() + "\n";
			Path script = fixture.write("build.sh", content);
			String project = fixture.project().toString();

			Result result = fixture.repoint(Platform.current(), fixture.environment(), Optional.of(OWN),
				arguments.stream().map(argument -> argument.replace("{project}", project)).toList());

			requireThat(result.status(), "status").isEqualTo(2);
			requireThat(result.err(), "err").startsWith(problem.replace("{project}", project) + "\n").
				contains("Usage: repoint-cat-paths <project>");
			requireThat(result.out(), "out").isEmpty();
			requireThat(Files.readString(script, UTF_8), "script").isEqualTo(content);
		}
	}

	/**
	 * Supplies wrong arguments.
	 *
	 * @return the arguments and the line that names what is wrong with them
	 */
	@DataProvider
	public Object[][] wrongArguments()
	{
		return new Object[][]{{List.of(), "Missing the project folder"},
			{List.of("{project}", "second"), "Unexpected argument: second"},
			{List.of("--force"), "Unknown option: --force"},
			{List.of("--force", "{project}"), "Unknown option: --force"},
			{List.of("{project}", "--help"), "Unexpected argument: --help"},
			{List.of("relative"), "The project folder is not absolute: relative"},
			{List.of("{project}/missing"), "The project folder is not a folder: {project}/missing"},
			{List.of("{project}/build.sh"), "The project folder is not a folder: {project}/build.sh"}};
	}

	/**
	 * Verifies that {@code --help} prints the usage and changes nothing.
	 *
	 * @throws IOException if the fixture cannot be used
	 */
	@Test
	public void printsHelp() throws IOException
	{
		// Requirement: R-I279
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = fixture(cleanup);

			Result result = fixture.repoint(Platform.current(), fixture.environment(), Optional.of(OWN),
				List.of("--help"));

			requireThat(result.out(), "out").startsWith("Usage: repoint-cat-paths <project>\n").contains("--help");
			requireThat(result.out(), "out").contains("com exe bat cmd vbs vbe js jse wsf wsh msc").
				contains("json jsonc toml yaml yml ini cfg conf properties xml env");
			requireThat(result.status(), "status").isEqualTo(0);
		}
	}

	/**
	 * Verifies that a file that cannot be read or written is named on standard error and that the other files are still
	 * repaired.
	 *
	 * @throws IOException if the fixture cannot be used
	 */
	@Test
	public void continuesAfterUnwritableFile() throws IOException
	{
		// Requirement: R-I279
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = fixture(cleanup);
			String content = "#!/bin/sh\n" + fixture.oldTool() + "\n";
			List<Path> writable = new ArrayList<>();
			for (String name : List.of("a.sh", "c.sh", "e.sh", "g.sh"))
				writable.add(fixture.write(name, content));
			Path readOnlyFile = fixture.write("b.sh", content);
			requireThat(readOnlyFile.toFile().setWritable(false), "setWritable").isTrue();
			if (Files.isWritable(readOnlyFile))
				throw new SkipException("The process may write a file that grants nobody write access: it is privileged");
			Path readOnlyFolder = null;
			Path fileInReadOnlyFolder = null;
			if (PortableFiles.hasModes(fixture.project()))
			{
				// The file is writable, but its folder cannot take the file that replaces it
				fileInReadOnlyFolder = fixture.write("d/d.sh", content);
				readOnlyFolder = fileInReadOnlyFolder.getParent();
				Files.setPosixFilePermissions(readOnlyFolder, PosixFilePermissions.fromString("r-xr-xr-x"));
			}
			try
			{
				Result result = fixture.repoint();

				for (Path file : writable)
					requireThat(Files.readString(file, UTF_8), "content").isEqualTo(content.replace(OLD, OWN));
				requireThat(Files.readString(readOnlyFile, UTF_8), "readOnlyFile").isEqualTo(content);
				requireThat(result.err(), "err").contains("Cannot write b.sh: ");
				requireThat(result.out(), "out").isEqualTo("""
					changed a.sh: 1
					changed c.sh: 1
					changed e.sh: 1
					changed g.sh: 1
					""");
				requireThat(result.status(), "status").isEqualTo(1);
				if (fileInReadOnlyFolder != null)
				{
					requireThat(Files.readString(fileInReadOnlyFolder, UTF_8), "fileInReadOnlyFolder").isEqualTo(content);
					requireThat(result.err(), "err").contains("Cannot write d/d.sh: ");
				}
			}
			finally
			{
				if (readOnlyFolder != null)
					Files.setPosixFilePermissions(readOnlyFolder, PosixFilePermissions.fromString("rwx------"));
				requireThat(readOnlyFile.toFile().setWritable(true), "setWritable").isTrue();
			}
		}
	}

	/**
	 * Verifies that a file that cannot be read is named on standard error, and that the run does not claim that no file
	 * names a replaced folder.
	 *
	 * @throws IOException if the fixture cannot be used
	 */
	@Test
	public void reportsUnreadableFile() throws IOException
	{
		// Requirement: R-I279
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = fixture(cleanup);
			Path unreadable = fixture.write("a.sh", "#!/bin/sh\n");
			if (!PortableFiles.hasModes(unreadable))
				throw new SkipException("This file system cannot take read access away through a file's mode");
			Files.setPosixFilePermissions(unreadable, PosixFilePermissions.fromString("---------"));
			if (Files.isReadable(unreadable))
				throw new SkipException("The process may read a file that grants nobody read access: it is privileged");

			Result result = fixture.repoint();

			requireThat(result.err(), "err").startsWith("Cannot read a.sh: ");
			requireThat(result.out(), "out").isEmpty();
			requireThat(result.status(), "status").isEqualTo(1);
		}
	}

	/**
	 * Verifies that the command changes nothing when the installed version is not its own.
	 *
	 * @throws IOException if the fixture cannot be used
	 */
	@Test
	public void refusesInactiveVersion() throws IOException
	{
		// Requirement: R-I279
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = fixture(cleanup);
			String content = "#!/bin/sh\n" + fixture.oldTool() + "\n";
			Path script = fixture.write("build.sh", content);

			Result result = fixture.repoint(Platform.current(), fixture.environment(), Optional.of(OLD),
				List.of(fixture.project().toString()));

			requireThat(result.status(), "status").isEqualTo(1);
			requireThat(result.err(), "err").contains(OWN).contains(OLD);
			requireThat(result.out(), "out").isEmpty();
			requireThat(Files.readString(script, UTF_8), "script").isEqualTo(content);
		}
	}

	/**
	 * Verifies that the command changes nothing when CAT is not installed, or when its folder is not a version folder of
	 * an installation, such as a trial copy.
	 *
	 * @throws IOException if the fixture cannot be used
	 */
	@Test
	public void refusesUninstalledPlugin() throws IOException
	{
		// Requirement: R-I279
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = fixture(cleanup);
			String content = "#!/bin/sh\n" + fixture.oldTool() + "\n";
			Path script = fixture.write("build.sh", content);
			List<String> arguments = List.of(fixture.project().toString());

			Result absent = fixture.repoint(Platform.current(), fixture.environment(), Optional.empty(), arguments);

			requireThat(absent.status(), "absentStatus").isEqualTo(1);
			requireThat(absent.err(), "absentErr").contains("not installed");

			for (String folder : List.of("plugins/cat/trial", "cache/cat/" + OWN_COPY, "elsewhere/" + OWN))
			{
				Path plugin = fixture.home().resolve(folder);
				fixture.writeTo(plugin.resolve("bin/VERSION"), OWN + "\n");

				Result copy = fixture.withPlugin(plugin).repoint();

				requireThat(copy.status(), "status").withContext(folder, "folder").isEqualTo(1);
				requireThat(copy.err(), "err").withContext(folder, "folder").contains("not installed");
				requireThat(Files.readString(script, UTF_8), "script").isEqualTo(content);
			}
		}
	}

	/**
	 * Creates an installation with the command's own version and an empty project.
	 *
	 * @param cleanup removes the fixture
	 * @return the fixture
	 * @throws IOException if the fixture cannot be created
	 */
	private static Fixture fixture(TemporaryDirectories cleanup) throws IOException
	{
		Path root = cleanup.add(Files.createTempDirectory("cat-repoint-")).toRealPath();
		Path home = root.resolve("user/.harness");
		Path plugin = home.resolve("plugins/cat/" + OWN);
		Fixture fixture = new Fixture(root, home, plugin, Files.createDirectory(root.resolve("project")));
		fixture.writeTo(plugin.resolve("bin/VERSION"), OWN + "\n");
		fixture.addOwnFile("bin/tool");
		fixture.addOwnFile("rules/common.md");
		fixture.writeTo(home.resolve("cache/cat/" + OWN_COPY + "/bin/tool"), "tool");
		return fixture;
	}

	/**
	 * One run's exit status and output.
	 *
	 * @param status the exit status
	 * @param out    the standard output, with {@code \n} line endings
	 * @param err    the standard error, with {@code \n} line endings
	 */
	private record Result(int status, String out, String err)
	{
	}

	/**
	 * An installation and a project.
	 *
	 * @param root    the folder that holds both
	 * @param home    the harness's configuration directory, inside the user's home directory
	 * @param plugin  the folder of the plugin that the command runs from
	 * @param project the project folder
	 */
	private record Fixture(Path root, Path home, Path plugin, Path project)
	{
		/**
		 * Returns this fixture with the command in another folder.
		 *
		 * @param other the folder
		 * @return the fixture
		 */
		private Fixture withPlugin(Path other)
		{
			return new Fixture(root, home, other, project);
		}

		/**
		 * Returns the path of the replaced version's tool.
		 *
		 * @return the path
		 */
		private String oldTool()
		{
			return home + "/plugins/cat/" + OLD + "/bin/tool";
		}

		/**
		 * Returns the path of the command's own version's tool.
		 *
		 * @return the path
		 */
		private String ownTool()
		{
			return home + "/plugins/cat/" + OWN + "/bin/tool";
		}

		/**
		 * Adds a file to the command's own version folder.
		 *
		 * @param name the file, relative to the version folder
		 * @throws IOException if the file cannot be written
		 */
		private void addOwnFile(String name) throws IOException
		{
			writeTo(home.resolve("plugins/cat/" + OWN).resolve(name), "content");
		}

		/**
		 * Writes a file of the project.
		 *
		 * @param name    the file, relative to the project
		 * @param content the file's content
		 * @return the file
		 * @throws IOException if the file cannot be written
		 */
		private Path write(String name, String content) throws IOException
		{
			return writeTo(project.resolve(name), content);
		}

		/**
		 * Writes a file, creating its folders.
		 *
		 * @param file    the file
		 * @param content the file's content
		 * @return the file
		 * @throws IOException if the file cannot be written
		 */
		private Path writeTo(Path file, String content) throws IOException
		{
			Files.createDirectories(file.getParent());
			return Files.writeString(file, content, UTF_8);
		}

		/**
		 * Returns the environment of a user whose home holds the harness's configuration directory.
		 *
		 * @return a mutable copy of the environment
		 */
		private Map<String, String> environment()
		{
			String user = home.getParent().toString();
			return new HashMap<>(Map.of("HOME", user, "USERPROFILE", user, HOME_VARIABLE, home.toString()));
		}

		/**
		 * Runs the command on the project with its own version active.
		 *
		 * @return the run's result
		 */
		private Result repoint()
		{
			return repoint(Platform.current(), environment(), Optional.of(OWN), List.of(project.toString()));
		}

		/**
		 * Runs the command.
		 *
		 * @param platform    the platform
		 * @param environment the environment variables
		 * @param active      the installed version
		 * @param arguments   the command-line arguments
		 * @return the run's result
		 */
		private Result repoint(Platform platform, Map<String, String> environment, Optional<String> active,
			List<String> arguments)
		{
			requireThat(Files.isDirectory(plugin, LinkOption.NOFOLLOW_LINKS), "pluginExists").isTrue();
			ByteArrayOutputStream out = new ByteArrayOutputStream();
			ByteArrayOutputStream err = new ByteArrayOutputStream();
			FileReplacer replacer = FileReplacer.withoutForcing(Platform.current(), Thread::yield, Clock.systemUTC());
			CatPathRepointer repointer = new CatPathRepointer(plugin, Installation::new, _ -> active, HOME_VARIABLE,
				DEFAULT_HOMES, environment, platform, replacer, new PrintStream(out, true, UTF_8),
				new PrintStream(err, true, UTF_8));
			int status = repointer.run(arguments);
			return new Result(status, out.toString(UTF_8).replace("\r\n", "\n"),
				err.toString(UTF_8).replace("\r\n", "\n"));
		}
	}

	/**
	 * The installation that the tests run on.
	 *
	 * @param home the configuration directory
	 */
	private record Installation(Path home) implements HarnessInstallation
	{
		@Override
		public Path marketplaceRoot()
		{
			return home.resolve("plugins");
		}

		@Override
		public Path marketplacePlugin()
		{
			return versionFolders();
		}

		@Override
		public Path cacheRoot()
		{
			return home.resolve("cache");
		}

		@Override
		public Path versionFolders()
		{
			return home.resolve("plugins/cat");
		}

		@Override
		public List<Path> versionCopyFolders()
		{
			return List.of(versionFolders(), home.resolve("cache/cat"));
		}

		@Override
		public Path dataDirectory()
		{
			return home.resolve("data");
		}
	}
}
