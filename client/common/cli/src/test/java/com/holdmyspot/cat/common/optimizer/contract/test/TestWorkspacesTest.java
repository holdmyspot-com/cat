package com.holdmyspot.cat.common.optimizer.contract.test;

import com.holdmyspot.cat.common.fakes.test.TestJvmScope;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.PortableFiles;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.optimizer.contract.TestWorkspace;
import com.holdmyspot.cat.common.optimizer.contract.TestWorkspaces;
import com.holdmyspot.cat.common.optimizer.contract.PromptTestFiles;
import com.holdmyspot.cat.common.optimizer.contract.ScenarioFormatException;
import com.holdmyspot.cat.common.optimizer.contract.TestCase;
import com.holdmyspot.cat.common.optimizer.contract.TestValue;
import com.holdmyspot.cat.common.optimizer.contract.WorkspaceCollisionException;
import com.holdmyspot.cat.common.optimizer.contract.WorkspaceFile;
import com.holdmyspot.cat.common.optimizer.contract.WorkspaceReadBudget;
import com.holdmyspot.cat.common.runner.ResultProjectLinks;
import com.holdmyspot.cat.common.runner.ResultsCopy;
import com.holdmyspot.cat.common.test.RootedPaths;

import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;

import java.io.IOException;
import java.io.StringWriter;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import tools.jackson.databind.json.JsonMapper;

/**
 * Tests reading a prompt test directory and copying its workspace files into a trial's workspace.
 */
public final class TestWorkspacesTest
{
	/**
	 * A scenario whose turn names {@code notes} and whose workspace files may use {@code before}.
	 */
	private static final String SCENARIO = """
		## Variables

		- **notes**: The notes file name
		- **before**: Log text before the entry

		## Scenario

		When was it published? See `docs/{{notes}}`.

		## Assertions

		### answer_given

		- **kind**: guard
		- **description**: The reply states {{expected_outcome}}.
		""";
	private final JsonMapper json = JsonMapper.builder().build();

	/**
	 * Creates the test fixture.
	 */
	public TestWorkspacesTest()
	{
	}

	/**
	 * Creates a prompt test directory with a text workspace file, a binary workspace file and the given extra files.
	 *
	 * @param cleanup removes the directory
	 * @return the prompt test directory
	 * @throws IOException if the directory cannot be written
	 */
	private static Path promptTest(TemporaryDirectories cleanup) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope())
		{
			Path directory = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(),
				"prompt-test"));
			Files.writeString(directory.resolve(PromptTestFiles.SCENARIO), SCENARIO);
			Path docs = Files.createDirectories(directory.resolve("workspace/docs"));
			Files.writeString(docs.resolve("{{notes}}"), """
				{{before}}
				Release 4.2 was published on {{expected_outcome}}.
				Deploy with ${{ github.token }} and {{undeclared}}.
				""");
			Files.write(directory.resolve("workspace/logo.png"), binary());
			return directory;
		}
	}

	/**
	 * Reads a prompt test directory that is its own test root.
	 *
	 * @param directory the prompt test directory
	 * @return the prompt test's files
	 * @throws IOException             if a file cannot be read
	 * @throws ScenarioFormatException if the prompt test is refused
	 */
	private PromptTestFiles read(Path directory) throws IOException, ScenarioFormatException
	{
		return PromptTestFiles.read(json, directory, directory, directory);
	}

	/**
	 * Returns a test case.
	 *
	 * @param notes the value of {@code notes}
	 * @return the test case, whose {@code before} is 3 generated log lines
	 */
	private static TestCase testCase(String notes)
	{
		Map<String, TestValue> values = new LinkedHashMap<>();
		values.put("notes", new TestValue.Text(notes));
		values.put("before", new TestValue.Generated("log_lines", 1, 11, Map.of("count", 3L)));
		return new TestCase(values, "2025-03-04");
	}

	/**
	 * Returns every regular file below a directory.
	 *
	 * @param root the directory
	 * @return the paths relative to {@code root}, with {@code /} separators
	 * @throws IOException if the directory cannot be listed
	 */
	private static Set<String> files(Path root) throws IOException
	{
		try (Stream<Path> paths = Files.walk(root))
		{
			return Set.copyOf(paths.filter(Files::isRegularFile).
				map(path -> root.relativize(path).toString().replace('\\', '/')).toList());
		}
	}

	/**
	 * Returns bytes that are not valid UTF-8 and contain a placeholder's spelling.
	 *
	 * @return a new array that the caller owns
	 */
	private static byte[] binary()
	{
		return new byte[]{(byte) 0xFF, (byte) 0xFE, '{', '{', 'n', 'o', 't', 'e', 's', '}', '}', 0};
	}

	/**
	 * Verifies that reading a prompt test directory lists its workspace files, whether each is text and the declared
	 * variables that its content names.
	 *
	 * @throws IOException             if the directory cannot be written or read
	 * @throws ScenarioFormatException if the prompt test is refused
	 */
	@Test
	public void readsWorkspaceFiles() throws IOException, ScenarioFormatException
	{
		// Requirement: R-C21
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			PromptTestFiles files = read(promptTest(cleanup));
			requireThat(files.workspaceFiles(), "workspaceFiles").isEqualTo(List.of(
				new PromptTestFiles.WorkspaceEntry("docs/{{notes}}", true, Set.of("before")),
				new PromptTestFiles.WorkspaceEntry("logo.png", false, Set.of())));
			requireThat(files.testCases(), "testCases").isEmpty();
		}
	}

	/**
	 * Verifies that copying replaces declared placeholders in names and text contents, expands the generated value,
	 * keeps other braces and copies a binary file unchanged.
	 *
	 * @throws IOException             if a file cannot be written or read
	 * @throws ScenarioFormatException if the prompt test is refused
	 */
	@Test
	public void replacesPlaceholders() throws IOException, ScenarioFormatException
	{
		try (TestJvmScope jvm = new TestJvmScope())
		{
			// Requirement: R-C21
			try (TemporaryDirectories cleanup = new TemporaryDirectories())
			{
				PromptTestFiles files = read(promptTest(cleanup));
				Path workspace = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(),
					"workspace"));
				Files.writeString(workspace.resolve("README.md"), "Project");
				TestCase testCase = testCase("release-notes.md");
				TestWorkspaces.copy(files, testCase, workspace);

				StringWriter logs = new StringWriter();
				((TestValue.Generated) testCase.values().get("before")).write(logs);
				requireThat(files(workspace), "files").isEqualTo(Set.of("README.md", "docs/release-notes.md",
					"logo.png"));
				requireThat(Files.readString(workspace.resolve("docs/release-notes.md")), "notes").isEqualTo(logs + """

					Release 4.2 was published on 2025-03-04.
					Deploy with ${{ github.token }} and {{undeclared}}.
					""");
				requireThat(Files.readAllBytes(workspace.resolve("logo.png")), "logo").isEqualTo(binary());
			}
		}
	}

	/**
	 * Verifies that an executable workspace file, text or not, is executable in the workspace, whether it is copied from
	 * the prompt test's directory or written from a contract that holds it, and that no other file is. The file names
	 * have an extension that Windows runs, because it decides by the name.
	 *
	 * @throws IOException             if a file cannot be written or read
	 * @throws ScenarioFormatException if the prompt test is refused
	 */
	@Test
	public void keepsExecutableFiles() throws IOException, ScenarioFormatException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = promptTest(cleanup);
			Path script = Files.writeString(directory.resolve("workspace/run.cmd"), "echo {{notes}}\n");
			Path program = Files.write(directory.resolve("workspace/tool.cmd"), binary());
			for (Path file : List.of(script, program))
				PortableFiles.setMode(file, PosixFilePermissions.fromString("rwxr-xr-x"));
			PromptTestFiles files = read(directory);
			TestCase testCase = testCase("release-notes.md");
			Path copied = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "copied"));
			TestWorkspaces.copy(files, testCase, copied);

			Map<String, WorkspaceFile> contractFiles = new LinkedHashMap<>();
			for (Map.Entry<PromptTestFiles.WorkspaceEntry, String> target : files.targets(testCase).entrySet())
				contractFiles.put(target.getValue(), files.contractFile(target.getKey(), "recorded"));
			Path written = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "written"));
			new TestWorkspace(contractFiles, testCase.values(), testCase.expectedOutcome(), Optional.empty()).
				write(written);

			for (Path workspace : List.of(copied, written))
			{
				requireThat(files(workspace).stream().filter(file -> isExecutable(workspace.resolve(file))).
					collect(Collectors.toSet()), "executable").isEqualTo(Set.of("run.cmd", "tool.cmd"));
				requireThat(Files.readString(workspace.resolve("run.cmd")), "script").isEqualTo("echo release-notes.md\n");
				requireThat(Files.readAllBytes(workspace.resolve("tool.cmd")), "program").isEqualTo(binary());
			}
		}
	}

	/**
	 * Indicates whether a file's owner may run it.
	 *
	 * @param file the file
	 * @return {@code true} if the owner may run it
	 * @throws UncheckedIOException if the file's mode cannot be read
	 */
	private static boolean isExecutable(Path file)
	{
		try
		{
			return PortableFiles.mode(file).contains(PosixFilePermission.OWNER_EXECUTE);
		}
		catch (IOException e)
		{
			throw new UncheckedIOException(e);
		}
	}

	/**
	 * Creates a project whose test root holds shared files beside a prompt test. The prompt test's {@code workspace/}
	 * holds a file of its own and links to a shared file, a shared directory, a project file and a project directory.
	 *
	 * @param cleanup removes the project
	 * @return the project directory
	 * @throws IOException if a file cannot be written
	 */
	private static Path linkedProject(TemporaryDirectories cleanup) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope())
		{
			Path project = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "project"));
			Files.createDirectories(project.resolve("src"));
			Files.writeString(project.resolve("src/Main.java"), "class Main {}");
			Files.createDirectories(project.resolve("docs/guide"));
			Files.writeString(project.resolve("docs/guide/intro.md"), "Intro to {{notes}}");
			Path logs = Files.createDirectories(project.resolve(".cat/tests/guidance/shared/logs"));
			Files.writeString(logs.resolveSibling("AGENTS.md"), "Published on {{expected_outcome}}");
			Files.writeString(logs.resolve("{{notes}}"), "{{before}}\nShared");
			Path directory = Files.createDirectories(project.resolve(".cat/tests/guidance/case"));
			Files.writeString(directory.resolve(PromptTestFiles.SCENARIO), SCENARIO);
			Path workspace = Files.createDirectories(directory.resolve(PromptTestFiles.WORKSPACE));
			Files.writeString(workspace.resolve("own.md"), "Own");
			link(workspace.resolve("AGENTS.md"), "../../shared/AGENTS.md");
			link(workspace.resolve("logs"), "../../shared/logs");
			Files.createDirectories(workspace.resolve("src"));
			link(workspace.resolve("src/Main.java"), "../../../../../../src/Main.java");
			link(workspace.resolve("guide"), "../../../../../docs/guide");
			return project;
		}
	}

	/**
	 * Creates a symbolic link.
	 *
	 * @param link   the link
	 * @param target the target, relative to the link's directory
	 * @throws IOException if the link cannot be created
	 */
	private static void link(Path link, String target) throws IOException
	{
		Files.createSymbolicLink(link, Path.of(target));
	}

	/**
	 * Returns the directory of the prompt test that {@link #linkedProject(TemporaryDirectories)} creates.
	 *
	 * @param project the project
	 * @return the prompt test directory
	 */
	private static Path linkedTest(Path project)
	{
		return project.resolve(".cat/tests/guidance/case");
	}

	/**
	 * Verifies that a prompt test's {@code workspace/} files and the files that its links reach, inside or outside the
	 * test root, are its workspace files at their paths below {@code workspace/}, and that copying them replaces
	 * placeholders in the linked files.
	 *
	 * @throws IOException             if a file cannot be written or read
	 * @throws ScenarioFormatException if the prompt test is refused
	 */
	@Test
	public void readsWorkspaceLinks() throws IOException, ScenarioFormatException
	{
		try (TestJvmScope jvm = new TestJvmScope())
		{
			// Requirement: R-C21, R-W15
			try (TemporaryDirectories cleanup = new TemporaryDirectories())
			{
				Path project = linkedProject(cleanup);
				Path root = project.resolve(".cat/tests");
				PromptTestFiles files = PromptTestFiles.read(json, project, root, linkedTest(project));
				requireThat(files.workspaceFiles(), "workspaceFiles").isEqualTo(List.of(
					new PromptTestFiles.WorkspaceEntry("AGENTS.md", true, Set.of()),
					new PromptTestFiles.WorkspaceEntry("guide/intro.md", true, Set.of("notes")),
					new PromptTestFiles.WorkspaceEntry("logs/{{notes}}", true, Set.of("before")),
					new PromptTestFiles.WorkspaceEntry("own.md", true, Set.of()),
					new PromptTestFiles.WorkspaceEntry("src/Main.java", true, Set.of())));
				requireThat(files.source(files.workspaceFiles().get(2)), "shared").
					isEqualTo(root.resolve("guidance/shared/logs/{{notes}}"));
				requireThat(files.source(files.workspaceFiles().get(1)), "project").
					isEqualTo(project.resolve("docs/guide/intro.md"));

				Path workspace = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(),
					"workspace"));
				TestWorkspaces.copy(files, testCase("notes.md"), workspace);
				requireThat(files(workspace), "files").isEqualTo(Set.of("AGENTS.md", "guide/intro.md", "logs/notes.md",
					"own.md", "src/Main.java"));
				requireThat(Files.readString(workspace.resolve("AGENTS.md")), "agents").
					isEqualTo("Published on 2025-03-04");
				requireThat(Files.readString(workspace.resolve("guide/intro.md")), "intro").isEqualTo("Intro to notes.md");
				requireThat(Files.readString(workspace.resolve("logs/notes.md")), "notes").endsWith("\nShared");

				Path bare = Files.createDirectories(root.resolve("guidance/bare"));
				Files.writeString(bare.resolve(PromptTestFiles.SCENARIO), SCENARIO);
				PromptTestFiles none = PromptTestFiles.read(json, project, root, bare);
				requireThat(none.workspaceFiles(), "noWorkspaceFiles").isEmpty();
			}
		}
	}

	/**
	 * Verifies that a directory that several links lead to gives its files at each link's path.
	 *
	 * @throws IOException             if a file cannot be written or read
	 * @throws ScenarioFormatException if the prompt test is refused
	 */
	@Test
	public void readsDirectoryLinkedTwice() throws IOException, ScenarioFormatException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = linkedProject(cleanup);
			Path workspace = linkedTest(project).resolve(PromptTestFiles.WORKSPACE);
			link(workspace.resolve("history"), "../../shared/logs");

			PromptTestFiles files = PromptTestFiles.read(json, project, project.resolve(".cat/tests"),
				linkedTest(project));

			requireThat(files.workspaceFiles().stream().map(PromptTestFiles.WorkspaceEntry::path).toList(),
				"workspaceFiles").contains("history/{{notes}}").contains("logs/{{notes}}");
		}
	}

	/**
	 * Verifies that directories whose links double the number of paths at each level are refused once one read expands
	 * more entries than its limit, although no link forms a cycle and the files on disk are few.
	 *
	 * @throws IOException if a file cannot be written or read
	 */
	@Test
	public void refusesLinksThatMultiplyEntries() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = linkedProject(cleanup);
			Path levels = project.resolve(".cat/tests/guidance/shared/levels");
			// 10 levels of two links reach the last directory 1,024 times, whose 100 files then expand 102,400 times
			int depth = 10;
			for (int level = 0; level < depth; ++level)
			{
				Path directory = Files.createDirectories(levels.resolve("d" + level));
				link(directory.resolve("a"), "../d" + (level + 1));
				link(directory.resolve("b"), "../d" + (level + 1));
			}
			Path last = Files.createDirectories(levels.resolve("d" + depth));
			for (int file = 0; file < 100; ++file)
				Files.createFile(last.resolve("f" + file));
			link(linkedTest(project).resolve(PromptTestFiles.WORKSPACE).resolve("levels"), "../../shared/levels/d0");

			requireRefused(project, ".cat/tests/guidance/case/workspace/levels/",
				"reading workspace expands more than 100000 entries");
		}
	}

	/**
	 * Verifies that each link that a chain of links leads through counts toward the limit of the entries that one read
	 * expands, both for links that stay links and for links that are replaced by their targets. Each of the two kinds
	 * alone stays below the limit.
	 *
	 * @throws IOException if a file cannot be written or read
	 */
	@Test
	public void refusesChainsThatMultiplyEntries() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = linkedProject(cleanup);
			Path workspace = linkedTest(project).resolve(PromptTestFiles.WORKSPACE);
			// A chain of 39 links, each leading through all that follow it, reaches 780 links, whose targets have 6 or
			// 7 names each
			for (int index = 0; index < 12; ++index)
				createChain(Files.createDirectory(workspace.resolve("a" + index)), 39);
			createChain(Files.createDirectories(project.resolve(".cat/tests/guidance/shared/chain")), 39);
			for (int index = 0; index < 12; ++index)
				link(workspace.resolve("chain" + index), "../../shared/chain");

			requireRefused(project, ".cat/tests/guidance/case/workspace/chain",
				"reading workspace expands more than 100000 entries");
		}
	}

	/**
	 * Verifies that each link counts the names of its target's path toward the limit of the entries that one read
	 * expands, so that few links to a deeply nested file are refused.
	 *
	 * @throws IOException if a file cannot be written or read
	 */
	@Test
	public void refusesLinksToDeeplyNestedTargets() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = bareProject(cleanup);
			Path deep = Files.createDirectories(project.resolve(".cat/tests/guidance/shared/" + "d/".repeat(200)));
			Files.writeString(deep.resolve("f"), "Deep");
			// 600 targets of more than 200 names each
			for (int index = 0; index < 600; ++index)
				link(workspaceOf(project).resolve("f" + index), "../../shared/" + "d/".repeat(200) + "f");

			requireRefused(project, ".cat/tests/guidance/case/workspace/f",
				"reading workspace expands more than 100000 entries");
		}
	}

	/**
	 * Verifies that a link whose short target leads through a link to a deeply nested file counts the names of the path
	 * of the file that it reaches.
	 *
	 * @throws IOException if a file cannot be written or read
	 */
	@Test
	public void refusesLinksThatReachDeepFiles() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = bareProject(cleanup);
			Path shared = project.resolve(".cat/tests/guidance/shared");
			Path deep = Files.createDirectories(shared.resolve("d/".repeat(200)));
			Files.writeString(deep.resolve("f"), "Deep");
			link(shared.resolve("s"), "d/".repeat(200));
			for (int index = 0; index < 600; ++index)
				link(workspaceOf(project).resolve("f" + index), "../../shared/s/f");

			requireRefused(project, ".cat/tests/guidance/case/workspace/f",
				"reading workspace expands more than 100000 entries");
		}
	}

	/**
	 * Verifies that each link that stays a link counts the names of its target's path toward the limit of the entries
	 * that one read expands.
	 *
	 * @throws IOException if a file cannot be written or read
	 */
	@Test
	public void refusesDeepInternalLinkTargets() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = bareProject(cleanup);
			Path deep = Files.createDirectories(workspaceOf(project).resolve("z/" + "d/".repeat(90)));
			Files.writeString(deep.resolve("f"), "Deep");
			// 1,100 targets of 97 names each
			for (int index = 0; index < 1100; ++index)
				link(workspaceOf(project).resolve("a" + index), "z/" + "d/".repeat(90) + "f");

			requireRefused(project, ".cat/tests/guidance/case/workspace/a",
				"reading workspace expands more than 100000 entries");
		}
	}

	/**
	 * Verifies that each name of the targets of the links that lie among a target's directories counts toward the limit
	 * of the entries that one read expands, so that links that lead through a long detour to a shallow file are refused.
	 *
	 * @throws IOException if a file cannot be written or read
	 */
	@Test
	public void refusesLongDetoursToShallowFiles() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = bareProject(cleanup);
			Path shared = project.resolve(".cat/tests/guidance/shared");
			Path detour = Files.createDirectories(shared.resolve("detour"));
			Files.createDirectories(detour.resolve("d/".repeat(100)));
			Files.writeString(Files.createDirectory(detour.resolve("end")).resolve("f"), "Shallow");
			// 30 links, each leading down 100 directories and up again to the next. Windows needs the target of a link to
			// a directory to exist, so the last link is created first.
			String round = "d/".repeat(100) + "../".repeat(100);
			link(detour.resolve("h29"), round + "end");
			for (int index = 28; index >= 0; --index)
				link(detour.resolve("h" + index), round + "h" + (index + 1));
			Path group = Files.createDirectory(shared.resolve("group"));
			for (int index = 0; index < 5; ++index)
				link(group.resolve("f" + index), "../detour/h0/f");
			for (int index = 0; index < 4; ++index)
				link(workspaceOf(project).resolve("g" + index), "../../shared/group");

			requireRefused(project, ".cat/tests/guidance/case/workspace/g",
				"reading workspace expands more than 100000 entries");
		}
	}

	/**
	 * Verifies that resolving one link follows at most 40 links, counting the link itself and the links among its
	 * target's directories.
	 *
	 * @throws IOException             if a file cannot be written or read
	 * @throws ScenarioFormatException if the link that follows 40 links is refused
	 */
	@Test
	public void refusesLinksThatFollowOver40Links() throws IOException, ScenarioFormatException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = bareProject(cleanup);
			Path shared = project.resolve(".cat/tests/guidance/shared");
			Files.writeString(Files.createDirectories(shared.resolve("end")).resolve("f"), "Chained");
			// l0 leads through 39 links to end/
			link(shared.resolve("l38"), "end");
			for (int index = 37; index >= 0; --index)
				link(shared.resolve("l" + index), "l" + (index + 1));
			link(workspaceOf(project).resolve("f"), "../../shared/l0/f");
			requireThat(PromptTestFiles.read(json, project, project.resolve(".cat/tests"), linkedTest(project)).
				workspaceFiles(), "workspaceFiles").size().isEqualTo(1);

			link(shared.resolve("first"), "l0");
			Files.delete(workspaceOf(project).resolve("f"));
			link(workspaceOf(project).resolve("f"), "../../shared/first/f");

			requireRefused(project, ".cat/tests/guidance/case/workspace/f", "follows more than 40 links");
		}
	}

	/**
	 * Verifies that a link's target of 256 names is accepted and one of 257 names is refused.
	 *
	 * @throws IOException             if a file cannot be written or read
	 * @throws ScenarioFormatException if the target of 256 names is refused
	 */
	@Test
	public void refusesTargetsOfOver256Names() throws IOException, ScenarioFormatException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = bareProject(cleanup);
			Path deep = Files.createDirectories(project.resolve(".cat/tests/guidance/shared/" + "d/".repeat(252)));
			Files.writeString(deep.resolve("f"), "Deep");
			Files.writeString(deep.resolveSibling("f"), "Deep");
			// .cat/tests/guidance/shared, 251 directories and the file are 256 names
			link(workspaceOf(project).resolve("f"), "../../shared/" + "d/".repeat(251) + "f");
			requireThat(PromptTestFiles.read(json, project, project.resolve(".cat/tests"), linkedTest(project)).
				workspaceFiles(), "workspaceFiles").size().isEqualTo(1);

			Files.delete(workspaceOf(project).resolve("f"));
			link(workspaceOf(project).resolve("f"), "../../shared/" + "d/".repeat(252) + "f");

			requireRefused(project, ".cat/tests/guidance/case/workspace/f", "has more than 256 names");
		}
	}

	/**
	 * Verifies that the workspace paths of one source file share one set of the variables that its content names.
	 *
	 * @throws IOException             if a file cannot be written or read
	 * @throws ScenarioFormatException if the prompt test is refused
	 */
	@Test
	public void sharesVariableNamesOfOneSource() throws IOException, ScenarioFormatException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = bareProject(cleanup);
			Path shared = Files.createDirectories(project.resolve(".cat/tests/guidance/shared"));
			Files.writeString(shared.resolve("note.md"), "{{notes}}");
			link(workspaceOf(project).resolve("a.md"), "../../shared/note.md");
			link(workspaceOf(project).resolve("b.md"), "../../shared/note.md");

			PromptTestFiles files = PromptTestFiles.read(json, project, project.resolve(".cat/tests"),
				linkedTest(project));

			requireThat(files.workspaceFiles().get(1).contentNames(), "secondNames").containsExactly(Set.of("notes")).
				isReferenceEqualTo(files.workspaceFiles().get(0).contentNames(), "firstNames");
		}
	}

	/**
	 * Verifies that the variable names that are kept for the source files count toward the limit of the entries that one
	 * read expands, once for each source file however many workspace paths lead to it.
	 *
	 * @throws IOException             if a file cannot be written or read
	 * @throws ScenarioFormatException if the links to one source file are refused
	 */
	@Test
	public void refusesTooManyStoredVariableNames() throws IOException, ScenarioFormatException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = bareProject(cleanup);
			StringBuilder variables = new StringBuilder(8192).append("""
				## Variables

				- **notes**: The notes file name
				""");
			StringBuilder naming = new StringBuilder();
			for (int index = 0; index < 400; ++index)
			{
				variables.append("- **v").append(index).append("**: A value\n");
				naming.append("{{v").append(index).append("}}\n");
			}
			Files.writeString(linkedTest(project).resolve(PromptTestFiles.SCENARIO), variables +
				SCENARIO.substring(SCENARIO.indexOf("\n## Scenario")));
			Path shared = Files.createDirectories(project.resolve(".cat/tests/guidance/shared"));
			Files.writeString(shared.resolve("note.md"), naming);
			for (int index = 0; index < 300; ++index)
				link(workspaceOf(project).resolve("f" + index), "../../shared/note.md");
			requireThat(PromptTestFiles.read(json, project, project.resolve(".cat/tests"), linkedTest(project)).
				workspaceFiles(), "workspaceFiles").size().isEqualTo(300);

			for (int index = 0; index < 300; ++index)
			{
				Files.delete(workspaceOf(project).resolve("f" + index));
				Files.writeString(workspaceOf(project).resolve("f" + index), naming);
			}

			requireRefused(project, ".cat/tests/guidance/case/workspace/f",
				"reading workspace expands more than 100000 entries");
		}
	}

	/**
	 * Verifies that one read accepts 256 MiB of workspace files, counting a file each time that a link reaches it, and
	 * refuses one more byte.
	 *
	 * @throws IOException             if a file cannot be written or read
	 * @throws ScenarioFormatException if the workspace files within the limit are refused
	 */
	@Test
	public void refusesLinkedFilesOverByteLimit() throws IOException, ScenarioFormatException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = bareProject(cleanup);
			Path shared = Files.createDirectories(project.resolve(".cat/tests/guidance/shared"));
			writeBinaryFile(shared.resolve("large.bin"));
			for (int index = 0; index < 64; ++index)
				link(workspaceOf(project).resolve("f" + index), "../../shared/large.bin");
			requireThat(PromptTestFiles.read(json, project, project.resolve(".cat/tests"), linkedTest(project)).
				workspaceFiles(), "workspaceFiles").size().isEqualTo(64);
			Files.writeString(workspaceOf(project).resolve("g"), "x");

			requireRefused(project, ".cat/tests/guidance/case/workspace/g: ",
				"reading workspace reads more than 268435456 bytes");
		}
	}

	/**
	 * Verifies that the copies that share one budget accept 256 MiB of content and refuse one more byte.
	 *
	 * @throws IOException             if a file cannot be written or read
	 * @throws ScenarioFormatException if a copy within the limit is refused
	 */
	@Test
	public void refusesCopiesOverByteLimit() throws IOException, ScenarioFormatException
	{
		try (TestJvmScope jvm = new TestJvmScope(); TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "copies"));
			Path large = directory.resolve("large.bin");
			writeBinaryFile(large);
			Path small = directory.resolve("small.txt");
			Files.writeString(small, "x");
			WorkspaceReadBudget budget = new WorkspaceReadBudget();
			for (int index = 0; index < 64; ++index)
				WorkspaceFile.copied("large.bin", large, "large.bin", budget);

			try
			{
				WorkspaceFile.copied("small.txt", small, "small.txt", budget);
				throw new AssertionError("A copy over the byte limit was accepted");
			}
			catch (ScenarioFormatException e)
			{
				requireThat(e.getMessage(), "message").startsWith("small.txt: ").
					contains("reads more than 268435456 bytes");
			}
		}
	}

	/**
	 * Verifies that a path below {@code workspace/} of 4,096 characters is accepted and a longer one is refused,
	 * although links let such a path exceed the length of every path on disk.
	 *
	 * @throws IOException             if a file cannot be written or read
	 * @throws ScenarioFormatException if the path within the limit is refused
	 */
	@Test
	public void refusesWorkspacePathsOverLimit() throws IOException, ScenarioFormatException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = bareProject(cleanup);
			Path shared = Files.createDirectories(project.resolve(".cat/tests/guidance/shared"));
			String name = "a".repeat(250);
			Path directory = workspaceOf(project);
			String target = "../../shared/p";
			// 16 links, each followed by '/', give a path of 4,016 characters
			for (int level = 1; level <= 16; ++level)
			{
				Path next = Files.createDirectory(shared.resolve("p" + level));
				link(directory.resolve(name), target + level);
				directory = next;
				target = "../p";
			}
			Files.writeString(directory.resolve("b".repeat(80)), "Longest accepted path");
			PromptTestFiles files = PromptTestFiles.read(json, project, project.resolve(".cat/tests"),
				linkedTest(project));
			requireThat(files.workspaceFiles().getFirst().path().length(), "pathLength").isEqualTo(4096);
			Files.writeString(directory.resolve("c".repeat(81)), "One character too long");

			requireRefused(project, ".cat/tests/guidance/case/workspace/" + name,
				"the path below workspace is longer than 4096 characters");
		}
	}

	/**
	 * Verifies that 100 nested directories, those that a link leads to included, are accepted and one more is refused.
	 *
	 * @throws IOException             if a file cannot be written or read
	 * @throws ScenarioFormatException if the directories within the limit are refused
	 */
	@Test
	public void refusesDirectoriesNestedTooDeeply() throws IOException, ScenarioFormatException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = bareProject(cleanup);
			// 60 directories, then a link, which is one level, to a directory that holds 39 more
			Path nested = Files.createDirectories(workspaceOf(project).resolve("n/".repeat(60)));
			Path bottom = Files.createDirectories(project.resolve(".cat/tests/guidance/shared/deep/" +
				"n/".repeat(39)));
			Files.writeString(bottom.resolve("f"), "Deepest accepted file");
			link(nested.resolve("l"), "../".repeat(62) + "shared/deep");
			requireThat(PromptTestFiles.read(json, project, project.resolve(".cat/tests"), linkedTest(project)).
				workspaceFiles(), "workspaceFiles").size().isEqualTo(1);
			Files.createDirectory(bottom.resolve("n"));

			requireRefused(project, ".cat/tests/guidance/case/workspace/n/n/",
				"workspace nests more than 100 directories");
		}
	}

	/**
	 * Creates a project whose prompt test has an empty {@code workspace/}.
	 *
	 * @param cleanup removes the project
	 * @return the project directory
	 * @throws IOException if a file cannot be written
	 */
	private static Path bareProject(TemporaryDirectories cleanup) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope())
		{
			Path project = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "project"));
			Path directory = Files.createDirectories(linkedTest(project));
			Files.writeString(directory.resolve(PromptTestFiles.SCENARIO), SCENARIO);
			Files.createDirectory(workspaceOf(project));
			return project;
		}
	}

	/**
	 * Returns the {@code workspace/} directory of the prompt test of {@link #linkedTest(Path)}.
	 *
	 * @param project the project
	 * @return the directory
	 */
	private static Path workspaceOf(Path project)
	{
		return linkedTest(project).resolve(PromptTestFiles.WORKSPACE);
	}

	/**
	 * Writes a file of 4 MiB that is not UTF-8 text, so that 64 copies of it hold 256 MiB.
	 *
	 * @param file the file
	 * @throws IOException if the file cannot be written
	 */
	private static void writeBinaryFile(Path file) throws IOException
	{
		byte[] content = new byte[4 * 1024 * 1024];
		content[0] = (byte) 0xff;
		Files.write(file, content);
	}

	/**
	 * Creates links {@code c0}, {@code c1} and so on in a directory, each leading to the next and the last to the file
	 * {@code end.md}.
	 *
	 * @param directory the directory
	 * @param links     the number of links
	 * @throws IOException if the file or a link cannot be created
	 */
	private static void createChain(Path directory, int links) throws IOException
	{
		Files.writeString(directory.resolve("end.md"), "End");
		for (int index = 0; index < links - 1; ++index)
			link(directory.resolve("c" + index), "c" + (index + 1));
		link(directory.resolve("c" + (links - 1)), "end.md");
	}

	/**
	 * Verifies that a link of a prompt test in a draft directory resolves at the test's path relative to the project:
	 * a target that the draft directory holds is read from it, and any other target from the project.
	 *
	 * @throws IOException             if a file cannot be written or read
	 * @throws ScenarioFormatException if the prompt test is refused
	 */
	@Test
	public void draftLinksResolveDraftFirst() throws IOException, ScenarioFormatException
	{
		// Requirement: R-W15
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = linkedProject(cleanup);
			Path draft = project.resolve("cat-draft");
			Path directory = Files.createDirectories(draft.resolve(".cat/tests/guidance/case"));
			Files.writeString(directory.resolve(PromptTestFiles.SCENARIO), SCENARIO);
			Path workspace = Files.createDirectories(directory.resolve(PromptTestFiles.WORKSPACE));
			link(workspace.resolve("AGENTS.md"), "../../shared/AGENTS.md");
			link(workspace.resolve("logs"), "../../shared/logs");
			Path drafted = Files.createDirectories(draft.resolve(".cat/tests/guidance/shared")).resolve("AGENTS.md");
			Files.writeString(drafted, "Drafted on {{expected_outcome}}");

			PromptTestFiles files = PromptTestFiles.readScenario(project, draft, draft.resolve(".cat/tests"),
				directory);

			requireThat(files.workspaceFiles().stream().map(PromptTestFiles.WorkspaceEntry::path).toList(), "workspaceFiles").
				isEqualTo(List.of("AGENTS.md", "logs/{{notes}}"));
			requireThat(files.source(files.workspaceFiles().get(0)), "fromDraft").isEqualTo(drafted);
			requireThat(files.source(files.workspaceFiles().get(1)), "fromProject").
				isEqualTo(project.resolve(".cat/tests/guidance/shared/logs/{{notes}}"));
		}
	}

	/**
	 * Verifies that completed authoring keeps the draft's linked project directory through both served result copies.
	 *
	 * @throws IOException if a fixture file cannot be written or read
	 * @throws ScenarioFormatException if the received draft is refused
	 */
	@Test
	public void servedDraftKeepsLinkedDirectory() throws IOException, ScenarioFormatException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path run = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "draft-results"));
			Path author = Files.createDirectory(run.resolve("author"));
			Path draftPath = Path.of("cat-draft");
			Path testPath = Path.of(".cat/tests/guidance/case");
			Path project = Files.createDirectory(author.resolve("project"));
			Path workspace = Files.createDirectories(project.resolve(draftPath).resolve(testPath).resolve("workspace"));
			Files.writeString(workspace.resolveSibling(PromptTestFiles.SCENARIO), SCENARIO);
			Path reports = Files.createDirectory(project.resolve("reports"));
			Files.writeString(reports.resolve("shipping.md"), "Shipping is ready.");
			Files.writeString(workspace.resolve("own.md"), "{{before}}\nDraft file");
			link(workspace.resolve("reports"), "../../../../../reports");
			link(workspace.resolve("latest"), "own.md");
			List<String> expectedPaths = List.of("latest", "own.md", "reports/shipping.md");
			Path authoredDraft = project.resolve(draftPath);
			PromptTestFiles authored = PromptTestFiles.readScenario(project, authoredDraft,
				authoredDraft.resolve(".cat/tests"), authoredDraft.resolve(testPath));
			requireThat(authored.workspaceFiles().stream().map(PromptTestFiles.WorkspaceEntry::path).toList(),
				"authoredWorkspaceFiles").isEqualTo(expectedPaths);

			Path broker = run.resolve("broker");
			Path receiver = run.resolve("requester");
			requireThat(ResultsCopy.copyTurn(author, broker, draftPath), "brokerCopy").isEmpty();
			requireThat(ResultsCopy.copyTurn(broker, receiver), "requesterCopy").isEmpty();

			Path receivedProject = receiver.resolve("project");
			ResultProjectLinks.restore(receivedProject, draftPath.toString());
			Path draft = receivedProject.resolve(draftPath);
			PromptTestFiles files = PromptTestFiles.readScenario(receivedProject, draft, draft.resolve(".cat/tests"),
				draft.resolve(testPath));
			requireThat(files.workspaceFiles().stream().map(PromptTestFiles.WorkspaceEntry::path).toList(),
				"receivedWorkspaceFiles").isEqualTo(expectedPaths);
			Path trial = Files.createDirectory(run.resolve("trial"));
			TestWorkspaces.copy(files, testCase("notes.md"), trial);
			requireThat(Files.readString(trial.resolve("reports/shipping.md")), "report").isEqualTo("Shipping is ready.");
			requireThat(Files.readSymbolicLink(trial.resolve("latest")), "latest").isEqualTo(Path.of("own.md"));
		}
	}

	/**
	 * Verifies that a link of {@code workspace/} whose target lies inside {@code workspace/} reaches each trial as a
	 * link with that target, its placeholders replaced, while a link that it reaches and whose own target lies outside
	 * {@code workspace/} reaches the trial as a copy.
	 *
	 * @throws IOException             if a file cannot be written or read
	 * @throws ScenarioFormatException if the prompt test is refused
	 */
	@Test
	public void keepsLinksInsideTheWorkspace() throws IOException, ScenarioFormatException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = linkedProject(cleanup);
			Path workspace = linkedTest(project).resolve(PromptTestFiles.WORKSPACE);
			link(workspace.resolve("a"), "b");
			link(workspace.resolve("b"), "../../shared/AGENTS.md");
			Files.createDirectories(workspace.resolve("docs"));
			link(workspace.resolve("docs/up.md"), "../own.md");
			link(workspace.resolve("latest"), "logs/{{notes}}");

			PromptTestFiles files = PromptTestFiles.read(json, project, project.resolve(".cat/tests"),
				linkedTest(project));
			requireThat(files.workspaceFiles().stream().filter(file -> file.link().isPresent()).toList(), "links").
				isEqualTo(List.of(
					new PromptTestFiles.WorkspaceEntry("a", false, Set.of(), Optional.of("b")),
					new PromptTestFiles.WorkspaceEntry("docs/up.md", false, Set.of(), Optional.of("../own.md")),
					new PromptTestFiles.WorkspaceEntry("latest", false, Set.of(), Optional.of("logs/{{notes}}"))));
			requireThat(files.copiedLinks(), "copiedLinks").isEqualTo(Map.of(
				"AGENTS.md", "../../shared/AGENTS.md",
				"b", "../../shared/AGENTS.md",
				"guide", "../../../../../docs/guide",
				"logs", "../../shared/logs",
				"src/Main.java", "../../../../../../src/Main.java"));

			Path trial = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(),
				"workspace"));
			TestWorkspaces.copy(files, testCase("notes.md"), trial);
			requireThat(Files.readSymbolicLink(trial.resolve("a")), "a").isEqualTo(Path.of("b"));
			requireThat(Files.isSymbolicLink(trial.resolve("b")), "bIsLink").isFalse();
			requireThat(Files.readString(trial.resolve("b")), "b").isEqualTo("Published on 2025-03-04");
			requireThat(Files.readString(trial.resolve("a")), "throughA").isEqualTo("Published on 2025-03-04");
			requireThat(Files.readSymbolicLink(trial.resolve("docs/up.md")), "up").isEqualTo(Path.of("../own.md"));
			requireThat(Files.readSymbolicLink(trial.resolve("latest")), "latest").
				isEqualTo(Path.of("logs/notes.md"));
			requireThat(Files.readString(trial.resolve("latest")), "throughLatest").endsWith("\nShared");
		}
	}

	/**
	 * Verifies that links inside {@code workspace/} that lead to each other in a cycle are refused.
	 *
	 * @throws IOException if a file cannot be written or read
	 */
	@Test
	public void refusesCycleInsideTheWorkspace() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = linkedProject(cleanup);
			Path workspace = linkedTest(project).resolve(PromptTestFiles.WORKSPACE);
			link(workspace.resolve("c"), "d");
			link(workspace.resolve("d"), "c");
			requireRefused(project, "workspace/c: ", "cycle");
		}
	}

	/**
	 * Verifies that a link is refused when it is absolute, its target is missing or lies outside the project, its
	 * target directory holds it, it forms a cycle, or it reaches a prompt test directory.
	 *
	 * @throws IOException if a file cannot be written or read
	 */
	@Test
	public void refusesBadLinks() throws IOException
	{
		// Requirement: R-W15
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = linkedProject(cleanup);
			Path workspace = linkedTest(project).resolve(PromptTestFiles.WORKSPACE);
			Files.createSymbolicLink(workspace.resolve("absolute"), project.resolve("src/Main.java"));
			requireRefused(project, "workspace/absolute: ", "absolute");
			Files.delete(workspace.resolve("absolute"));

			link(workspace.resolve("missing"), "../../shared/none.md");
			requireRefused(project, "workspace/missing: ", "does not exist");
			Files.delete(workspace.resolve("missing"));

			Files.writeString(project.resolveSibling(project.getFileName() + "-outside.md"), "Outside");
			link(workspace.resolve("outside"), "../../../../../../" + project.getFileName() + "-outside.md");
			requireRefused(project, "workspace/outside: ", "outside the project");
			Files.delete(workspace.resolve("outside"));
			Files.delete(project.resolveSibling(project.getFileName() + "-outside.md"));

			Path shared = project.resolve(".cat/tests/guidance/shared");
			link(shared.resolve("logs/up"), "..");
			requireRefused(project, "shared/logs/up: ", "holds the link");
			Files.delete(shared.resolve("logs/up"));

			Files.createDirectories(shared.resolve("a"));
			Files.createDirectories(shared.resolve("b"));
			link(shared.resolve("a/to-b"), "../b");
			link(shared.resolve("b/to-a"), "../a");
			link(workspace.resolve("a"), "../../shared/a");
			requireRefused(project, "shared/b/to-a: ", "cycle");
			Files.delete(workspace.resolve("a"));

			Path other = Files.createDirectories(project.resolve(".cat/tests/guidance/other"));
			Files.writeString(other.resolve(PromptTestFiles.SCENARIO), SCENARIO);
			Files.writeString(other.resolve("notes.md"), "Another test's file");
			link(workspace.resolve("other.md"), "../../other/notes.md");
			requireRefused(project, "workspace/other.md: ", "prompt test");
			Files.delete(workspace.resolve("other.md"));

			link(workspace.resolve("all"), "../../../guidance");
			requireRefused(project, "workspace/all: ", "holds the link");
			Files.delete(workspace.resolve("all"));

			Path nested = Files.createDirectories(shared.resolve("nested/inner"));
			Files.writeString(nested.resolve(PromptTestFiles.SCENARIO), SCENARIO);
			link(workspace.resolve("nested"), "../../shared/nested");
			requireRefused(project, "workspace/nested: ", "prompt test");
		}
	}

	/**
	 * Verifies that a link to a directory that holds no file is refused with a problem that names the link, so that a
	 * prompt test whose link reaches nothing is not read as a prompt test with no workspace, and that a link to a
	 * directory that holds a file below an empty directory is not refused.
	 *
	 * @throws IOException             if a file cannot be written or read
	 * @throws ScenarioFormatException if a prompt test that has a file is refused
	 */
	@Test
	public void refusesLinkToDirectoryWithoutFiles() throws IOException, ScenarioFormatException
	{
		// Requirement: R-I172
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = linkedProject(cleanup);
			Path workspace = linkedTest(project).resolve(PromptTestFiles.WORKSPACE);
			Files.createDirectories(project.resolve("queues/archive"));
			link(workspace.resolve("queues"), "../../../../../queues");
			requireRefused(project, "workspace/queues: ", "the link's target directory queues holds no file, so " +
				"no trial receives a file through the link");

			Files.writeString(project.resolve("queues/archive/old.md"), "Old report");
			PromptTestFiles files = PromptTestFiles.read(json, project, project.resolve(".cat/tests"),
				linkedTest(project));
			requireThat(files.workspaceFiles().stream().map(PromptTestFiles.WorkspaceEntry::path).toList(),
				"workspaceFiles").contains("queues/archive/old.md");
		}
	}

	/**
	 * Verifies that a link reaching a project file that is itself an absolute link is refused under the prompt test's
	 * link, naming the project's link, because only the prompt test's link is the contract author's to change.
	 *
	 * @throws IOException if a file cannot be written or read
	 */
	@Test
	public void refusesLinkToAbsoluteProjectLink() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope())
		{
			// Requirement: R-W15
			try (TemporaryDirectories cleanup = new TemporaryDirectories())
			{
				Path project = linkedProject(cleanup);
				Path outside = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(),
					"outside"));
				Files.writeString(outside.resolve("rules.md"), "Rules");
				Files.createSymbolicLink(project.resolve("docs/rules.md"), outside.resolve("rules.md"));
				link(linkedTest(project).resolve(PromptTestFiles.WORKSPACE).resolve("rules.md"),
					"../../../../../docs/rules.md");
				requireRefused(project, "workspace/rules.md: ",
					"the link reaches docs/rules.md, a link of the project whose target");
			}
		}
	}

	/**
	 * Verifies that a link reaching a link of a copied project, which holds the absolute path of the copy of an outside
	 * file, is refused as a link whose target lies outside the project, not as an absolute link that the user wrote. A
	 * copied project holds such a path on Windows when the path is long.
	 *
	 * @throws IOException if a file cannot be written or read
	 */
	@Test
	public void refusesCopiedLinkAsOutsideProject() throws IOException
	{
		// Requirement: R-W15
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path run = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "copied-project"));
			Path copy = Files.createDirectory(run.resolve("staged"));
			Path outsideCopy = Files.createDirectories(run.resolve("staged-copies/external")).resolve("rules.md");
			Files.writeString(outsideCopy, "Rules");
			Files.createDirectory(copy.resolve("docs"));
			Files.createSymbolicLink(copy.resolve("docs/rules.md"), outsideCopy);
			Path session = Files.createDirectory(run.resolve("session"));
			Path test = Files.createDirectories(session.resolve(".cat/tests/guidance/case"));
			Files.writeString(test.resolve(PromptTestFiles.SCENARIO), SCENARIO);
			Path workspace = Files.createDirectory(test.resolve(PromptTestFiles.WORKSPACE));
			link(workspace.resolve("rules.md"), "../../../../../docs/rules.md");

			try
			{
				PromptTestFiles.readScenario(session, copy, session, session.resolve(".cat/tests"), test,
					new WorkspaceReadBudget());
				throw new AssertionError("A link to a file outside the project was accepted");
			}
			catch (ScenarioFormatException e)
			{
				requireThat(e.getMessage(), "message").contains("workspace/rules.md: the link reaches docs/rules.md, " +
					"a link of the project whose target lies outside the project, so no trial can receive it");
			}
		}
	}

	/**
	 * Returns links that hold an absolute target in the directory of copies beside a directory, and that are not the
	 * ones that a copy of a project holds there on Windows.
	 *
	 * @return for each case, whether the links are read from a copy of the project, whether the prompt test's own
	 *         workspace link holds the target, and the target relative to the directory of copies
	 */
	@DataProvider
	public Object[][] otherAbsoluteLinks()
	{
		return new Object[][]
			{
				// A copy's link whose target leads back into the copy, which the relative path would accept
				{true, false, "../staged/docs/guide.md"},
				// A link of the user's own project, whose absolute target the user wrote
				{false, false, "external/rules.md"},
				// A prompt test's own workspace link, whose absolute target the prompt test's author wrote
				{true, true, "external/rules.md"}
			};
	}

	/**
	 * Verifies that a link whose absolute target lies in the directory of copies beside a directory is refused as an
	 * absolute link, unless it is a link that a copy of a project holds there on Windows.
	 *
	 * @param readsCopy            indicates whether the links are read from a copy of the project
	 * @param workspaceHoldsTarget indicates whether the prompt test's own workspace link holds the absolute target
	 * @param target               the target, relative to the directory of copies
	 * @throws IOException if a file cannot be written or read
	 */
	@Test(dataProvider = "otherAbsoluteLinks")
	public void refusesOtherAbsoluteLink(boolean readsCopy, boolean workspaceHoldsTarget, String target)
		throws IOException
	{
		// Requirement: R-W15
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path run = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "absolute-link"));
			Path staged = Files.createDirectory(run.resolve("staged"));
			Path copies = run.resolve("staged-copies");
			Files.writeString(Files.createDirectories(copies.resolve("external")).resolve("rules.md"), "Rules");
			Files.writeString(Files.createDirectory(staged.resolve("docs")).resolve("guide.md"), "Guide");
			Path project = staged;
			if (readsCopy)
				project = Files.createDirectory(run.resolve("session"));
			Path test = Files.createDirectories(project.resolve(".cat/tests/guidance/case"));
			Files.writeString(test.resolve(PromptTestFiles.SCENARIO), SCENARIO);
			Path workspaceLink = Files.createDirectory(test.resolve(PromptTestFiles.WORKSPACE)).resolve("rules.md");
			Path absoluteLink;
			if (workspaceHoldsTarget)
				absoluteLink = workspaceLink;
			else
			{
				absoluteLink = staged.resolve("docs/rules.md");
				link(workspaceLink, "../../../../../docs/rules.md");
			}
			Files.createSymbolicLink(absoluteLink, copies.resolve(target));
			// Windows removes ".." names from an absolute target before it stores the link
			Path storedTarget = Files.readSymbolicLink(absoluteLink);

			try
			{
				PromptTestFiles.readScenario(project, staged, project, project.resolve(".cat/tests"), test,
					new WorkspaceReadBudget());
				throw new AssertionError("A link with an absolute target was accepted");
			}
			catch (ScenarioFormatException e)
			{
				requireThat(e.getMessage(), "message").contains("target " + storedTarget + " is absolute");
			}
		}
	}

	/**
	 * Verifies that a link is refused when its target, or the target of a link that it reaches, has a name that a file
	 * system can open as {@code .git}.
	 *
	 * @throws IOException if a file cannot be written or read
	 */
	@Test
	public void refusesLinksIntoGitDirectory() throws IOException
	{
		// Requirement: R-W15
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = linkedProject(cleanup);
			Files.createDirectories(project.resolve(".git"));
			Files.writeString(project.resolve(".git/probe-config"), "[core]");
			Path workspace = linkedTest(project).resolve(PromptTestFiles.WORKSPACE);
			link(workspace.resolve("notes"), "../../../../../.git/probe-config");
			requireRefused(project, "workspace/notes: ", "'.git'");
			Files.delete(workspace.resolve("notes"));

			link(workspace.resolve("repo"), "../../../../../.git");
			requireRefused(project, "workspace/repo: ", "'.git'");
			Files.delete(workspace.resolve("repo"));

			link(project.resolve("docs/config"), "../.git/probe-config");
			link(workspace.resolve("config"), "../../../../../docs/config");
			requireRefused(project, "workspace/config: the link reaches docs/config, a link of the project whose target",
				"'.git'");
		}
	}

	/**
	 * Verifies that a link is refused when its target, or the target of a link that it reaches, has {@code ..} after a
	 * name, also when the link and its target lie inside {@code workspace/}.
	 *
	 * @throws IOException if a file cannot be written or read
	 */
	@Test
	public void refusesParentAfterName() throws IOException
	{
		// Requirement: R-W15
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = linkedProject(cleanup);
			Path workspace = linkedTest(project).resolve(PromptTestFiles.WORKSPACE);
			link(workspace.resolve("intro.md"), "../../../../../docs/guide/../guide/intro.md");
			requireRefused(project, "workspace/intro.md: ", "has '..' after a name");
			Files.delete(workspace.resolve("intro.md"));

			// The system follows the link logs before "..", so it reaches shared/own.md, while the text names
			// workspace/own.md.
			Files.writeString(project.resolve(".cat/tests/guidance/shared/own.md"), "Shared");
			link(workspace.resolve("same.md"), "logs/../own.md");
			requireRefused(project, "workspace/same.md: ", "has '..' after a name");
			Files.delete(workspace.resolve("same.md"));

			link(project.resolve("docs/entry.md"), "guide/../guide/intro.md");
			link(workspace.resolve("entry.md"), "../../../../../docs/entry.md");
			requireRefused(project, "workspace/entry.md: the link reaches docs/entry.md, a link of the project whose target",
				"has '..' after a name");
		}
	}

	/**
	 * Verifies that a link is refused when a link among the directories of its target's path leads it into Git's
	 * directory, outside the project or into a prompt test directory, and is read when that link leads elsewhere in the
	 * project.
	 *
	 * @throws IOException             if a file cannot be written or read
	 * @throws ScenarioFormatException if the prompt test whose link stays in the project is refused
	 */
	@Test
	public void refusesTargetsReachedThroughLinks() throws IOException, ScenarioFormatException
	{
		// Requirement: R-W15
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = linkedProject(cleanup);
			Path workspace = linkedTest(project).resolve(PromptTestFiles.WORKSPACE);
			Files.createDirectories(project.resolve(".git"));
			Files.writeString(project.resolve(".git/probe-config"), "[core]");
			link(project.resolve("alias"), ".git");
			link(workspace.resolve("notes"), "../../../../../alias/probe-config");
			requireRefused(project, "workspace/notes: ", "through a link to a name that a file system can open as '.git'");
			Files.delete(workspace.resolve("notes"));

			Path outside = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "outside"));
			Files.writeString(outside.resolve("secret.md"), "Secret");
			Files.createSymbolicLink(project.resolve("away"), outside);
			link(workspace.resolve("secret.md"), "../../../../../away/secret.md");
			requireRefused(project, "workspace/secret.md: ", "through a link to a place outside the project");
			Files.delete(workspace.resolve("secret.md"));

			Path other = Files.createDirectories(project.resolve(".cat/tests/guidance/other/workspace"));
			Files.writeString(other.resolveSibling(PromptTestFiles.SCENARIO), SCENARIO);
			Files.writeString(other.resolve("notes.md"), "Another test's file");
			link(project.resolve("held"), ".cat/tests/guidance/other/workspace");
			link(workspace.resolve("other.md"), "../../../../../held/notes.md");
			requireRefused(project, "workspace/other.md: ", "the link reaches the prompt test directory");
			Files.delete(workspace.resolve("other.md"));

			link(project.resolve("manual"), "docs");
			link(workspace.resolve("manual.md"), "../../../../../manual/guide/intro.md");
			PromptTestFiles files = PromptTestFiles.read(json, project, project.resolve(".cat/tests"),
				linkedTest(project));
			requireThat(files.workspaceFiles().stream().map(PromptTestFiles.WorkspaceEntry::path).toList(),
				"workspaceFiles").contains("manual.md");
		}
	}

	/**
	 * Verifies that a prompt test whose test root is a link to a directory outside the project reads its links to shared
	 * files of that test root.
	 *
	 * @throws IOException             if a file cannot be written or read
	 * @throws ScenarioFormatException if the prompt test is refused
	 */
	@Test
	public void readsSharedFilesOfLinkedTestRoot() throws IOException, ScenarioFormatException
	{
		// Requirement: R-W15
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = linkedProject(cleanup);
			moveTestRootOutside(cleanup, project);

			PromptTestFiles files = PromptTestFiles.read(json, project, project.resolve(".cat/tests"),
				linkedTest(project));

			requireThat(files.workspaceFiles().stream().map(PromptTestFiles.WorkspaceEntry::path).toList(),
				"workspaceFiles").containsAll(List.of("AGENTS.md", "logs/{{notes}}"));
		}
	}

	/**
	 * Verifies that a link into the test root of another module does not reach a file that the test root leads to
	 * outside the project.
	 *
	 * @throws IOException if a file cannot be written or read
	 */
	@Test
	public void refusesOutsideFileThroughOtherRoot() throws IOException
	{
		// Requirement: R-W15
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = linkedProject(cleanup);
			Path outside = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "outside"));
			Files.writeString(outside.resolve("secret.md"), "Secret");
			linkThroughOtherRoot(project, outside, "secret.md");

			requireRefused(project, "workspace/other.md: ", "through a link to a place outside the project");
		}
	}

	/**
	 * Verifies that a link into the test root of another module does not reach Git's data when the test root leads
	 * into a {@code .git} directory outside the project.
	 *
	 * @throws IOException if a file cannot be written or read
	 */
	@Test
	public void refusesGitDataThroughOtherRoot() throws IOException
	{
		// Requirement: R-W15
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = linkedProject(cleanup);
			Path outside = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "outside"));
			Path git = Files.createDirectory(outside.resolve(".git"));
			Files.writeString(git.resolve("config"), "[core]");
			linkThroughOtherRoot(project, git, "config");

			requireRefused(project, "workspace/other.md: ", "through a link to a place outside the project");
		}
	}

	/**
	 * Verifies that a link into the test root of another module does not reach the files of a prompt test whose test
	 * root is a link to a directory outside the project.
	 *
	 * @throws IOException if a file cannot be written or read
	 */
	@Test
	public void refusesOtherTestThroughOtherRoot() throws IOException
	{
		// Requirement: R-W15
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = linkedProject(cleanup);
			Path moved = moveTestRootOutside(cleanup, project);
			Path other = Files.createDirectories(moved.resolve("guidance/other/workspace"));
			Files.writeString(other.resolveSibling(PromptTestFiles.SCENARIO), SCENARIO);
			Files.writeString(other.resolve("notes.md"), "Another test's file");
			linkThroughOtherRoot(project, other, "notes.md");

			requireRefused(project, "workspace/other.md: ", "through a link to a place outside the project");
		}
	}

	/**
	 * Verifies that a prompt test whose test root is a link into a {@code .git} directory outside the project does not
	 * read its links to files of that test root.
	 *
	 * @throws IOException if a file cannot be written or read
	 */
	@Test
	public void refusesOwnRootLinkedIntoGit() throws IOException
	{
		// Requirement: R-W15
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = linkedProject(cleanup);
			Path outside = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "outside"));
			Path git = Files.createDirectory(outside.resolve(".git"));
			Path moved = Files.move(project.resolve(".cat/tests"), git.resolve("tests"));
			Files.createSymbolicLink(project.resolve(".cat/tests"), moved);

			requireRefused(project, "workspace/AGENTS.md: ",
				"through a link to a name that a file system can open as '.git'");
		}
	}

	/**
	 * Verifies that a drafted prompt test does not read a file that the draft directory does not hold through the
	 * project's test root when that root is a link to a directory outside the project.
	 *
	 * @throws IOException             if a file cannot be written or read
	 * @throws ScenarioFormatException if the prompt test is refused, as this test expects
	 */
	@Test(expectedExceptions = ScenarioFormatException.class,
		expectedExceptionsMessageRegExp =
			".*workspace[/\\\\]AGENTS\\.md: .*through a link to a place outside the project.*")
	public void refusesDraftReadingLinkedRoot() throws IOException, ScenarioFormatException
	{
		// Requirement: R-W15
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = linkedProject(cleanup);
			moveTestRootOutside(cleanup, project);
			Path draft = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "draft"));
			Path directory = Files.createDirectories(draft.resolve(".cat/tests/guidance/case"));
			Files.writeString(directory.resolve(PromptTestFiles.SCENARIO), SCENARIO);
			Path workspace = Files.createDirectory(directory.resolve(PromptTestFiles.WORKSPACE));
			link(workspace.resolve("AGENTS.md"), "../../shared/AGENTS.md");

			PromptTestFiles.readScenario(project, draft, draft.resolve(".cat/tests"), directory);
		}
	}

	/**
	 * Verifies that a directory link of a linked test root does not reach a directory outside that root.
	 *
	 * @throws IOException if a file cannot be written or read
	 */
	@Test
	public void refusesDirectoryOutsideLinkedRoot() throws IOException
	{
		// Requirement: R-W15
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = linkedProject(cleanup);
			Path outside = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "outside"));
			Files.writeString(outside.resolve("secret.md"), "Secret");
			linkFromLinkedRoot(cleanup, project, outside, "secret.md");

			requireRefused(project, "workspace/other.md: ", "through a link to a place outside the project");
		}
	}

	/**
	 * Verifies that a directory link of a linked test root does not reach a {@code .git} directory outside that root.
	 *
	 * @throws IOException if a file cannot be written or read
	 */
	@Test
	public void refusesGitDirectoryOutsideLinkedRoot() throws IOException
	{
		// Requirement: R-W15
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = linkedProject(cleanup);
			Path outside = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "outside"));
			Path git = Files.createDirectory(outside.resolve(".git"));
			Files.writeString(git.resolve("config"), "[core]");
			linkFromLinkedRoot(cleanup, project, git, "config");

			requireRefused(project, "workspace/other.md: ", "through a link to a place outside the project");
		}
	}

	/**
	 * Verifies that a directory link of a linked test root does not reach the {@code workspace/} of a prompt test
	 * outside that root.
	 *
	 * @throws IOException if a file cannot be written or read
	 */
	@Test
	public void refusesWorkspaceOutsideLinkedRoot() throws IOException
	{
		// Requirement: R-W15
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = linkedProject(cleanup);
			Path outside = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "other"));
			Path workspace = Files.createDirectories(outside.resolve(".cat/tests/guidance/other/workspace"));
			Files.writeString(workspace.resolveSibling(PromptTestFiles.SCENARIO), SCENARIO);
			Files.writeString(workspace.resolve("notes.md"), "Another test's file");
			linkFromLinkedRoot(cleanup, project, workspace, "notes.md");

			requireRefused(project, "workspace/other.md: ", "through a link to a place outside the project");
		}
	}

	/**
	 * Links the {@code src/test/resources} directory of a module, which is a test root other than the one of the
	 * prompt test of {@link #linkedProject(TemporaryDirectories)}, to a directory, and links the prompt test's
	 * {@code workspace/other.md} to a file below that test root.
	 *
	 * @param project   the project
	 * @param directory the directory that the test root leads to
	 * @param file      the name of the file in {@code directory}
	 * @throws IOException if a link cannot be created
	 */
	private static void linkThroughOtherRoot(Path project, Path directory, String file) throws IOException
	{
		Path tests = Files.createDirectories(project.resolve("module/src/test"));
		Files.createSymbolicLink(tests.resolve("resources"), directory);
		link(linkedTest(project).resolve(PromptTestFiles.WORKSPACE).resolve("other.md"),
			"../../../../../module/src/test/resources/" + file);
	}

	/**
	 * Moves the test root of the prompt test of {@link #linkedProject(TemporaryDirectories)} outside the project, links
	 * a shared directory of that test root to a directory, and links the prompt test's {@code workspace/other.md} to a
	 * file below that shared link.
	 *
	 * @param cleanup   receives the directory that the test root moves into
	 * @param project   the project
	 * @param directory the directory that the shared link leads to
	 * @param file      the name of the file in {@code directory}
	 * @throws IOException if a file cannot be moved or a link cannot be created
	 */
	private static void linkFromLinkedRoot(TemporaryDirectories cleanup, Path project, Path directory, String file)
		throws IOException
	{
		Path moved = moveTestRootOutside(cleanup, project);
		Files.createSymbolicLink(moved.resolve("guidance/shared/away"), directory);
		link(linkedTest(project).resolve(PromptTestFiles.WORKSPACE).resolve("other.md"), "../../shared/away/" + file);
	}

	/**
	 * Moves the {@code .cat/tests} directory of a project outside the project and links {@code .cat/tests} to it.
	 *
	 * @param cleanup receives the directory that the test root moves into
	 * @param project the project
	 * @return the directory that holds the files of the test root
	 * @throws IOException if the directory cannot be moved or the link cannot be created
	 */
	private static Path moveTestRootOutside(TemporaryDirectories cleanup, Path project) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope())
		{
			Path outside = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "tests"));
			Path moved = Files.move(project.resolve(".cat/tests"), outside.resolve("tests"));
			Files.createSymbolicLink(project.resolve(".cat/tests"), moved);
			return moved;
		}
	}

	/**
	 * Requires that reading the prompt test of {@link #linkedProject(TemporaryDirectories)} is refused.
	 *
	 * @param project  the project
	 * @param path     text that the message names the refused file with
	 * @param reason   text that the message gives as the reason
	 * @throws IOException if a file cannot be read
	 */
	private void requireRefused(Path project, String path, String reason) throws IOException
	{
		try
		{
			PromptTestFiles.read(json, project, project.resolve(".cat/tests"), linkedTest(project));
			throw new AssertionError("A bad link was accepted: " + path);
		}
		catch (ScenarioFormatException e)
		{
			requireThat(e.getMessage(), "message").contains(path).contains(reason);
		}
	}

	/**
	 * Verifies that a workspace file whose path exists in the workspace as a file is refused before any workspace file
	 * is written.
	 *
	 * @throws IOException             if a file cannot be written or read
	 * @throws ScenarioFormatException if the prompt test is refused
	 */
	@Test
	public void refusesCollisionWithStagedSource() throws IOException, ScenarioFormatException
	{
		try (TestJvmScope jvm = new TestJvmScope())
		{
			// Requirement: R-C21
			try (TemporaryDirectories cleanup = new TemporaryDirectories())
			{
				PromptTestFiles files = read(promptTest(cleanup));
				Path workspace = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(),
					"workspace"));
				Files.createDirectories(workspace.resolve("docs"));
				Files.writeString(workspace.resolve("docs/notes.md"), "Project notes");
				try
				{
					TestWorkspaces.copy(files, testCase("notes.md"), workspace);
					throw new AssertionError("A colliding workspace file was copied");
				}
				catch (WorkspaceCollisionException e)
				{
					requireThat(e.getMessage(), "message").contains("docs/notes.md");
				}
				requireThat(files(workspace), "files").isEqualTo(Set.of("docs/notes.md"));
				requireThat(Files.readString(workspace.resolve("docs/notes.md")), "notes").isEqualTo("Project notes");

				Files.delete(workspace.resolve("docs/notes.md"));
				Files.delete(workspace.resolve("docs"));
				Files.writeString(workspace.resolve("docs"), "A file named like the workspace file's directory");
				try
				{
					TestWorkspaces.copy(files, testCase("notes.md"), workspace);
					throw new AssertionError("A workspace file below a file was copied");
				}
				catch (WorkspaceCollisionException e)
				{
					requireThat(e.getMessage(), "message").contains("docs");
				}
				requireThat(files(workspace), "afterParent").isEqualTo(Set.of("docs"));
			}
		}
	}

	/**
	 * Verifies that a test case whose value is not a valid file name is refused before any workspace file is written.
	 *
	 * @throws IOException             if a file cannot be written or read
	 * @throws ScenarioFormatException if the prompt test is refused
	 */
	@Test
	public void refusesInvalidName() throws IOException, ScenarioFormatException
	{
		try (TestJvmScope jvm = new TestJvmScope())
		{
			// Requirement: R-C21
			try (TemporaryDirectories cleanup = new TemporaryDirectories())
			{
				PromptTestFiles files = read(promptTest(cleanup));
				Path workspace = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(),
					"workspace"));
				try
				{
					TestWorkspaces.copy(files, testCase("../escape.md"), workspace);
					throw new AssertionError("An invalid file name was accepted");
				}
				catch (IllegalArgumentException e)
				{
					requireThat(e.getMessage(), "message").contains("../escape.md");
				}
				requireThat(files(workspace), "files").isEmpty();
			}
		}
	}

	/**
	 * Verifies that a values file beside the scenario is read and its test cases validated, and that a malformed
	 * scenario is refused with its path.
	 *
	 * @throws IOException             if a file cannot be written or read
	 * @throws ScenarioFormatException if the prompt test is refused
	 */
	@Test
	public void readsValuesFile() throws IOException, ScenarioFormatException
	{
		// Requirement: R-C21, R-C22
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = promptTest(cleanup);
			Files.writeString(directory.resolve("values.json"), """
				{
				  "format_version": 1,
				  "test_cases": [
				    {
				      "values": {
				        "notes": "notes.md",
				        "before": {"generator": "log_lines", "version": 1, "seed": 11, "count": 3}
				      },
				      "expected_outcome": "2025-03-04"
				    }
				  ]
				}
				""");
			requireThat(read(directory).testCases(), "testCases").
				isEqualTo(List.of(testCase("notes.md")));

			Files.writeString(directory.resolve("values.json"), """
				{"format_version": 1, "test_cases": [{"values": {"notes": "a/b"}, "expected_outcome": "x"}]}
				""");
			try
			{
				read(directory);
				throw new AssertionError("An invalid committed test case was accepted");
			}
			catch (ScenarioFormatException e)
			{
				requireThat(e.getMessage(), "message").contains("values.json");
			}

			Files.delete(directory.resolve("values.json"));
			Files.writeString(directory.resolve(PromptTestFiles.SCENARIO), "## Scenario\n\nHello.\n");
			try
			{
				read(directory);
				throw new AssertionError("A malformed scenario was accepted");
			}
			catch (ScenarioFormatException e)
			{
				requireThat(e.getMessage(), "message").contains(PromptTestFiles.SCENARIO);
			}
		}
	}

	/**
	 * Verifies that a problem names the prompt test's files relative to the project, with {@code /} between names.
	 *
	 * @throws IOException if a file cannot be written or read
	 */
	@Test
	public void problemNamesFilesRelativeToProject() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory("cat-workspace-"));
			Path root = Files.createDirectories(project.resolve(".cat/tests"));
			Path directory = Files.createDirectories(root.resolve("guidance/case"));
			Files.writeString(directory.resolve(PromptTestFiles.SCENARIO), "not a scenario\n");
			try
			{
				PromptTestFiles.readScenario(project, root, directory);
				throw new AssertionError("A malformed scenario was accepted");
			}
			catch (ScenarioFormatException e)
			{
				requireThat(e.getMessage(), "malformed").startsWith(".cat/tests/guidance/case/scenario.md: ");
			}

			Files.writeString(directory.resolve(PromptTestFiles.SCENARIO), SCENARIO);
			Files.createDirectories(directory.resolve(PromptTestFiles.WORKSPACE));
			link(directory.resolve("workspace/missing.md"), "../../missing.md");
			try
			{
				PromptTestFiles.readScenario(project, root, directory);
				throw new AssertionError("A link to a missing file was accepted");
			}
			catch (ScenarioFormatException e)
			{
				requireThat(e.getMessage(), "missing").
					startsWith(".cat/tests/guidance/case/workspace/missing.md: ");
			}
		}
	}

	/**
	 * Verifies that the linked targets of a prompt test directory that starts at a root are refused.
	 *
	 * @param text the directory's text
	 * @throws IOException if the arguments cannot be created
	 * @throws ScenarioFormatException if a workspace file is refused
	 */
	@Test(dataProvider = "rootedTexts", dataProviderClass = RootedPaths.class,
		expectedExceptions = IllegalArgumentException.class)
	public void refusesRootedLinkedTargetsDirectory(String text) throws IOException, ScenarioFormatException
	{
		PromptTestFiles.linkedTargets(Path.of("project"), Path.of("tree"), Path.of(text));
	}
}
