package com.holdmyspot.cat.common.optimizer.workspace.test;

import static com.holdmyspot.cat.common.optimizer.workspace.test.ProjectFixtures.READ_WRITE;
import static com.holdmyspot.cat.common.optimizer.workspace.test.ProjectFixtures.writeFile;
import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.common.PortablePaths;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.TestJvmScope;
import com.holdmyspot.cat.common.fakes.test.Yielding;
import com.holdmyspot.cat.common.optimizer.inventory.FileEntry;
import com.holdmyspot.cat.common.optimizer.inventory.FileEntry.SymbolicLink;
import com.holdmyspot.cat.common.optimizer.inventory.FileInventory;
import com.holdmyspot.cat.common.optimizer.inventory.Overlay;
import com.holdmyspot.cat.common.optimizer.port.SourceSelection;
import com.holdmyspot.cat.common.optimizer.workspace.AuthoringCopies;
import com.holdmyspot.cat.common.optimizer.workspace.ForkTree;
import com.holdmyspot.cat.common.optimizer.workspace.StagedSources;
import com.holdmyspot.cat.common.optimizer.workspace.WorkspaceException;
import com.holdmyspot.cat.common.optimizer.workspace.test.ProjectFixtures.LinkedProject;
import com.holdmyspot.cat.common.runner.NestedSession;
import com.holdmyspot.cat.common.runner.NestedSessionManager;
import com.holdmyspot.cat.common.test.FileTrees;

import java.io.IOException;
import java.nio.file.AccessDeniedException;
import java.nio.file.FileVisitOption;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;

import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;

/**
 * Verifies that every file that a session may not edit reaches the session as a link to a read-only copy, which the
 * session's sandbox lets it read and not write, whichever optimizer session receives it.
 * <p>
 * The sessions copy their project through {@link NestedSessionManager#copyProject(Path, NestedSession)}, so each test
 * copies a staged source or an authoring copy into a nested session of each harness. No test starts a model or a
 * harness process.
 */
public final class ReadOnlyCopiesTest
{
	/**
	 * Creates the test.
	 */
	public ReadOnlyCopiesTest()
	{
	}

	/**
	 * Returns the harnesses whose runs the test copies into.
	 *
	 * @return one row per harness
	 */
	@DataProvider
	public static Object[][] harnesses()
	{
		return new Object[][]
		{
			{"claude"},
			{"codex"}
		};
	}

	/**
	 * A trial's project reaches a file outside the project through a link to a read-only copy of it, so that a write
	 * fails, the sandbox is told to deny writes to the copy, and the file that the fork recorded stays as it was.
	 *
	 * @param harness the harness whose run receives the copy
	 * @throws IOException if the fixture cannot be created or copied
	 */
	@Test(dataProvider = "harnesses")
	public void externalFilesAreReadOnlyInTrials(String harness) throws IOException
	{
		// Requirement: R-I63
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path fixture = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "read-only-copies-"));
			LinkedProject project = ProjectFixtures.linkedProject(fixture);
			Path staged = new StagedSources(project.tree(), fixture.resolve("staged")).
				stage(Overlay.of(project.tree().inventory()), Set.of());
			NestedSessionManager manager = manager(jvm, fixture);
			NestedSession session = manager.create(harness);

			manager.copyProject(staged, session);

			Path trial = session.directory().resolve("project");
			Path copies = staged.resolveSibling(staged.getFileName() + "-copies").toRealPath();
			requireThat(Files.isSymbolicLink(trial.resolve("shared.md")), "fileLink").isTrue();
			requireThat(Files.isSymbolicLink(trial.resolve("ext-dir")), "directoryLink").isTrue();
			requireThat(trial.resolve("shared.md").toRealPath().startsWith(copies), "fileLeadsToCopy").isTrue();
			requireThat(trial.resolve("ext-dir").toRealPath().startsWith(copies), "directoryLeadsToCopy").isTrue();
			requireDenied(trial.resolve("shared.md"));
			requireDenied(trial.resolve("ext-dir/x.md"));
			requireThat(Files.readString(trial.resolve("shared.md"), UTF_8), "shared").isEqualTo("shared");
			requireThat(Files.readString(project.external().resolve("shared.md"), UTF_8), "liveExternal").
				isEqualTo("shared");
			// The sandbox reads the copies and denies writing them, and CAT keeps no record to compare afterwards
			List<Path> sandboxTargets = NestedSessionManager.outsideLinkTargets(trial);
			requireThat(sandboxTargets, "sandboxTargets").contains(trial.resolve("shared.md").toRealPath()).
				contains(trial.resolve("ext-dir").toRealPath());
			for (Path target : sandboxTargets)
				requireThat(target.startsWith(copies), target + "InCopies").isTrue();
			requireThat(Files.exists(session.directory().resolve("link-copies.jsonl")), "record").isFalse();
		}
	}

	/**
	 * A file that the contract declares its target refers to reaches a trial through a link to a read-only copy, and
	 * the sandbox is told to deny writes to that copy only.
	 *
	 * @param harness the harness whose run receives the copy
	 * @throws IOException if the fixture cannot be created or copied
	 */
	@Test(dataProvider = "harnesses")
	public void declaredFilesAreReadOnlyInTrials(String harness) throws IOException
	{
		// Requirement: R-I63
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path fixture = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "read-only-copies-"));
			ForkTree tree = referencedProject(fixture);
			Path declared = Path.of("docs/handbook.md");
			SourceSelection selection = new SourceSelection(Set.of(Path.of("prompt.md"), declared), Set.of(),
				List.of(), Set.of(declared));
			Path staged = new StagedSources(tree, fixture.resolve("staged")).
				stage(Overlay.of(tree.inventory()), Set.of(), selection);
			NestedSessionManager manager = manager(jvm, fixture);
			NestedSession session = manager.create(harness);

			manager.copyProject(staged, session);

			Path trial = session.directory().resolve("project");
			requireThat(Files.readString(trial.resolve("docs/handbook.md"), UTF_8), "handbook").isEqualTo("handbook");
			requireDenied(trial.resolve("docs/handbook.md"));
			// The editable prompt file is the project's own and stays writable
			Files.writeString(trial.resolve("prompt.md"), "edited", UTF_8);
			requireThat(NestedSessionManager.outsideLinkTargets(trial), "sandboxTargets").
				isEqualTo(List.of(trial.resolve("docs/handbook.md").toRealPath()));
			requireThat(Files.readString(fixture.resolve("project/docs/handbook.md"), UTF_8), "source").
				isEqualTo("handbook");
		}
	}

	/**
	 * A link inside the project stays a link in the trial's project, as it is in production.
	 *
	 * @param harness the harness whose run receives the copy
	 * @throws IOException if the fixture cannot be created or copied
	 */
	@Test(dataProvider = "harnesses")
	public void linksInsideTheProjectStayLinks(String harness) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path fixture = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "read-only-copies-"));
			LinkedProject project = ProjectFixtures.linkedProject(fixture);
			Path staged = new StagedSources(project.tree(), fixture.resolve("staged")).
				stage(Overlay.of(project.tree().inventory()), Set.of());
			NestedSessionManager manager = manager(jvm, fixture);
			NestedSession session = manager.create(harness);

			manager.copyProject(staged, session);

			Path trial = session.directory().resolve("project");
			requireThat(Files.isSymbolicLink(trial.resolve("alias.md")), "fileLink").isTrue();
			requireThat(Files.isSymbolicLink(trial.resolve("docs")), "directoryLink").isTrue();
			requireThat(Files.readString(trial.resolve("docs/a.md"), UTF_8), "throughDirectoryLink").isEqualTo("rule a");
			Files.writeString(trial.resolve("alias.md"), "edited", UTF_8);
			requireThat(Files.readString(trial.resolve("prompt.md"), UTF_8), "target").isEqualTo("edited");
		}
	}

	/**
	 * A link whose target the trial's selection does not hold reaches the trial as a link to a read-only copy of the
	 * target, because the trial may not edit a file that is not one of the editable prompt files.
	 *
	 * @param harness the harness whose run receives the copy
	 * @throws IOException if the fixture cannot be created or copied
	 */
	@Test(dataProvider = "harnesses")
	public void unselectedTargetsAreReadOnlyCopies(String harness) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path fixture = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "read-only-copies-"));
			LinkedProject project = ProjectFixtures.linkedProject(fixture);
			SourceSelection selection = new SourceSelection(Set.of(Path.of("alias.md"), Path.of("docs")), Set.of(),
				List.of());
			Path staged = new StagedSources(project.tree(), fixture.resolve("staged")).
				stage(Overlay.of(project.tree().inventory()), Set.of(), selection);
			NestedSessionManager manager = manager(jvm, fixture);
			NestedSession session = manager.create(harness);

			manager.copyProject(staged, session);

			Path trial = session.directory().resolve("project");
			Path copies = staged.resolveSibling(staged.getFileName() + "-copies").toRealPath();
			requireThat(Files.exists(trial.resolve("prompt.md")), "unselectedTargetPath").isFalse();
			requireThat(trial.resolve("alias.md").toRealPath().startsWith(copies), "fileLeadsToCopy").isTrue();
			requireThat(trial.resolve("docs").toRealPath().startsWith(copies), "directoryLeadsToCopy").isTrue();
			requireThat(Files.readString(trial.resolve("alias.md"), UTF_8), "alias").isEqualTo("prompt");
			requireThat(Files.readString(trial.resolve("docs/a.md"), UTF_8), "docsA").isEqualTo("rule a");
			requireDenied(trial.resolve("alias.md"));
			requireDenied(trial.resolve("docs/a.md"));
			List<Path> sandboxTargets = NestedSessionManager.outsideLinkTargets(trial);
			requireThat(sandboxTargets, "sandboxTargets").isNotEmpty();
			for (Path target : sandboxTargets)
				requireThat(target.startsWith(copies), target + "InCopies").isTrue();
		}
	}

	/**
	 * A prompt author's authoring copy reaches the session as a read-only copy of an external file and of a declared
	 * file, and the prompt author's effects, which hold no link, still show the copy's links as they were.
	 *
	 * @param harness the harness whose run receives the copy
	 * @throws IOException if the fixture cannot be created or copied
	 */
	@Test(dataProvider = "harnesses")
	public void authoringCopyHoldsReadOnlyCopies(String harness) throws IOException
	{
		// Requirement: R-I63
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path fixture = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "read-only-copies-"));
			LinkedProject project = ProjectFixtures.linkedProject(fixture);
			writeFile(project.base().resolve("docs-extra/handbook.md"), "handbook", READ_WRITE);
			ForkTree tree = ForkTree.record(project.base(), fixture.resolve("other-campaign"),
				Set.of(Path.of("prompt.md"), Path.of("docs-extra"), Path.of("shared.md"),
					project.external().resolve("shared.md")));
			AuthoringCopies copies = new AuthoringCopies(tree, fixture.resolve("authoring"));
			Path copy = copies.prepare(Overlay.of(tree.inventory()), Set.of(Path.of("docs-extra/handbook.md")));
			FileInventory before = copies.scan(copy);
			NestedSessionManager manager = manager(jvm, fixture);
			NestedSession session = manager.create(harness);

			manager.copyProject(copy, session);

			Path trial = session.directory().resolve("project");
			requireDenied(trial.resolve("shared.md"));
			requireDenied(trial.resolve("docs-extra/handbook.md"));
			Files.writeString(trial.resolve("prompt.md"), "prompt author edit", UTF_8);

			// The runner's copy of the session's project holds no link, so the effects lack them
			Path effects = fixture.resolve("results/session-1/project");
			FileTrees.copy(copy, effects);
			Files.deleteIfExists(effects.resolve("shared.md"));
			Files.deleteIfExists(effects.resolve("docs-extra/handbook.md"));
			FileInventory after = copies.scanEffects(copy, effects);
			for (Path link : new Path[]
				{
					Path.of("shared.md"), Path.of("docs-extra/handbook.md")
				})
			{
				FileEntry entry = before.entries().get(link);
				requireThat(entry instanceof SymbolicLink, link + "WasLink").isTrue();
				requireThat(after.entries().get(link), link + "AfterTheSession").isEqualTo(entry);
			}
			copies.deleteAll();
			requireThat(Files.exists(copy), "copyExists").isFalse();
		}
	}

	/**
	 * A linked rules directory whose target holds files that a trial receives separately, one by its name and one as a
	 * declared file, gives the trial every file of the target through the link. The file selected by name stays
	 * editable, and the declared file and the files that the selection does not hold are read-only.
	 *
	 * @param harness the harness whose run receives the copy
	 * @throws IOException if the fixture cannot be created or copied
	 */
	@Test(dataProvider = "harnesses")
	public void partlySelectedTargetIsWhole(String harness) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path fixture = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "read-only-copies-"));
			Path base = linkedRules(fixture);
			writeFile(base.resolve("shared-rules/CLAUDE.md"), "instructions", READ_WRITE);
			writeFile(base.resolve("shared-rules/handbook.md"), "handbook", READ_WRITE);
			writeFile(base.resolve("shared-rules/nested/deep.md"), "deep", READ_WRITE);
			ForkTree tree = recordLinkedRules(fixture, Set.of());
			SourceSelection selection = new SourceSelection(Set.of(Path.of("prompt.md"), Path.of("rules")),
				Set.of("CLAUDE.md"), List.of(), Set.of(Path.of("shared-rules/handbook.md")));
			Path staged = new StagedSources(tree, fixture.resolve("staged")).
				stage(Overlay.of(tree.inventory()), Set.of(), selection);
			NestedSessionManager manager = manager(jvm, fixture);
			NestedSession session = manager.create(harness);

			manager.copyProject(staged, session);

			Path trial = session.directory().resolve("project");
			requireThat(findFiles(trial.resolve("rules")), "filesThroughLink").
				isEqualTo(Set.of("CLAUDE.md", "a.md", "handbook.md", "nested/deep.md"));
			requireDenied(trial.resolve("rules/a.md"));
			requireDenied(trial.resolve("rules/handbook.md"));
			requireDenied(trial.resolve("rules/nested/deep.md"));
			requireDenied(trial.resolve("shared-rules/a.md"));
			Files.writeString(trial.resolve("rules/CLAUDE.md"), "edited", UTF_8);
			requireThat(Files.readString(trial.resolve("shared-rules/CLAUDE.md"), UTF_8), "editedThroughLink").
				isEqualTo("edited");
			requireInCopies(trial, staged);
			requireThat(Files.readString(base.resolve("shared-rules/a.md"), UTF_8), "source").isEqualTo("rule a");
		}
	}

	/**
	 * A workspace file at the path of a file that a trial receives only through a linked rules directory cannot replace
	 * the read-only copy there, so the launch fails.
	 *
	 * @param harness the harness whose run receives the copy
	 * @throws IOException if the fixture cannot be created, or because the launch refuses the write
	 */
	@Test(dataProvider = "harnesses", expectedExceptions = AccessDeniedException.class,
		expectedExceptionsMessageRegExp = ".*The workspace cannot write this outside link target")
	public void workspaceCannotReplaceLinkedFile(String harness) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path fixture = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "read-only-copies-"));
			Path base = linkedRules(fixture);
			writeFile(base.resolve("shared-rules/CLAUDE.md"), "instructions", READ_WRITE);
			ForkTree tree = recordLinkedRules(fixture, Set.of());
			Path staged = new StagedSources(tree, fixture.resolve("staged")).stage(Overlay.of(tree.inventory()), Set.of(),
				new SourceSelection(Set.of(Path.of("prompt.md"), Path.of("rules")), Set.of("CLAUDE.md"), List.of()));
			NestedSessionManager manager = manager(jvm, fixture);
			NestedSession session = manager.create(harness);
			manager.copyProject(staged, session);
			Path workspace = Files.createDirectory(fixture.resolve("workspace"));
			writeFile(workspace.resolve("shared-rules/a.md"), "workspace rule", READ_WRITE);

			manager.copyWorkspace(workspace, session);
		}
	}

	/**
	 * A linked rules directory that the trial's selection does not hold gives the trial read-only copies of the files
	 * behind each directory link of its target: a link to a directory of the project, a link inside that directory, and
	 * a link to a directory outside the project.
	 *
	 * @param harness the harness whose run receives the copy
	 * @throws IOException if the fixture cannot be created or copied
	 */
	@Test(dataProvider = "harnesses")
	public void directoryLinksInCopiedTargets(String harness) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path fixture = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "read-only-copies-"));
			Path base = linkedRules(fixture);
			Path external = Files.createDirectories(fixture.resolve("external"));
			writeFile(external.resolve("e.md"), "external", READ_WRITE);
			writeFile(base.resolve("library/c.md"), "library", READ_WRITE);
			writeFile(base.resolve("more/d.md"), "more", READ_WRITE);
			Files.createSymbolicLink(base.resolve("shared-rules/library"), Path.of("../library"));
			Files.createSymbolicLink(base.resolve("library/deeper"), Path.of("../more"));
			Files.createSymbolicLink(base.resolve("shared-rules/external"), external);
			ForkTree tree = recordLinkedRules(fixture, Set.of(Path.of("library"), Path.of("more"), external));
			SourceSelection selection = new SourceSelection(Set.of(Path.of("prompt.md"), Path.of("rules")), Set.of(),
				List.of());
			Path staged = new StagedSources(tree, fixture.resolve("staged")).
				stage(Overlay.of(tree.inventory()), Set.of(), selection);
			NestedSessionManager manager = manager(jvm, fixture);
			NestedSession session = manager.create(harness);

			manager.copyProject(staged, session);

			Path trial = session.directory().resolve("project");
			requireThat(findFiles(trial.resolve("rules")), "filesThroughLink").
				isEqualTo(Set.of("a.md", "external/e.md", "library/c.md", "library/deeper/d.md"));
			requireDenied(trial.resolve("rules/library/c.md"));
			requireDenied(trial.resolve("rules/library/deeper/d.md"));
			requireDenied(trial.resolve("rules/external/e.md"));
			requireInCopies(trial, staged);
		}
	}

	/**
	 * A linked rules directory whose target holds a file that a trial receives separately gives the trial read-only
	 * copies of what the target's own file and directory links lead to.
	 *
	 * @param harness the harness whose run receives the copy
	 * @throws IOException if the fixture cannot be created or copied
	 */
	@Test(dataProvider = "harnesses")
	public void linksInPartlySelectedTargets(String harness) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path fixture = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "read-only-copies-"));
			Path base = linkedRules(fixture);
			writeFile(base.resolve("shared-rules/CLAUDE.md"), "instructions", READ_WRITE);
			writeFile(base.resolve("library/c.md"), "library", READ_WRITE);
			Files.createSymbolicLink(base.resolve("shared-rules/library"), Path.of("../library"));
			Files.createSymbolicLink(base.resolve("shared-rules/file.md"), Path.of("../library/c.md"));
			ForkTree tree = recordLinkedRules(fixture, Set.of(Path.of("library")));
			SourceSelection selection = new SourceSelection(Set.of(Path.of("prompt.md"), Path.of("rules")),
				Set.of("CLAUDE.md"), List.of());
			Path staged = new StagedSources(tree, fixture.resolve("staged")).
				stage(Overlay.of(tree.inventory()), Set.of(), selection);
			NestedSessionManager manager = manager(jvm, fixture);
			NestedSession session = manager.create(harness);

			manager.copyProject(staged, session);

			Path trial = session.directory().resolve("project");
			requireThat(findFiles(trial.resolve("rules")), "filesThroughLink").
				isEqualTo(Set.of("CLAUDE.md", "a.md", "file.md", "library/c.md"));
			requireDenied(trial.resolve("rules/file.md"));
			requireDenied(trial.resolve("rules/library/c.md"));
			requireInCopies(trial, staged);
		}
	}

	/**
	 * Returns the selections that reach the same excluded files through links: one that holds no file of the linked
	 * rules directory's target, and one that holds a file of it.
	 *
	 * @return one row per selection, holding the selection's roots
	 */
	@DataProvider
	public static Object[][] selectionsAroundExclusions()
	{
		Set<Path> links = Set.of(Path.of("prompt.md"), Path.of("rules"), Path.of("case.md"), Path.of("cases"));
		Set<Path> linksAndFile = new TreeSet<>(links);
		linksAndFile.add(Path.of("shared-rules/a.md"));
		return new Object[][]
		{
			{links},
			{linksAndFile}
		};
	}

	/**
	 * A trial receives no excluded file through any link: not through a link to an excluded file or directory, and not
	 * through a link to a directory that holds an excluded file or a link to one.
	 *
	 * @param roots the roots of the trial's selection
	 * @throws IOException if the fixture cannot be created or staged
	 */
	@Test(dataProvider = "selectionsAroundExclusions")
	public void linksReachNoExcludedFile(Set<Path> roots) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path fixture = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "read-only-copies-"));
			Path base = linkedRules(fixture);
			writeFile(base.resolve("tests/scenario.md"), "scenario", READ_WRITE);
			writeFile(base.resolve("shared-rules/secret.md"), "secret", READ_WRITE);
			Files.createSymbolicLink(base.resolve("shared-rules/case.md"), Path.of("../tests/scenario.md"));
			Files.createSymbolicLink(base.resolve("shared-rules/cases"), Path.of("../tests"));
			Files.createSymbolicLink(base.resolve("case.md"), Path.of("tests/scenario.md"));
			Files.createSymbolicLink(base.resolve("cases"), Path.of("tests"));
			ForkTree tree = recordLinkedRules(fixture, Set.of(Path.of("tests"), Path.of("case.md"), Path.of("cases")));

			Path staged = new StagedSources(tree, fixture.resolve("staged")).stage(Overlay.of(tree.inventory()),
				Set.of(Path.of("tests"), Path.of("shared-rules/secret.md")),
				new SourceSelection(roots, Set.of(), List.of()));

			requireThat(findFiles(staged.resolve("rules")), "filesThroughLink").isEqualTo(Set.of("a.md"));
			requireThat(Files.exists(staged.resolve("case.md")), "excludedFileThroughLink").isFalse();
			requireThat(Files.exists(staged.resolve("cases/scenario.md")), "excludedDirectoryThroughLink").isFalse();
		}
	}

	/**
	 * A linked rules directory whose target's directory links lead back to it is refused, so that staging it does not
	 * copy without end.
	 *
	 * @throws IOException if the fixture cannot be created or staged
	 */
	@Test(expectedExceptions = WorkspaceException.class, expectedExceptionsMessageRegExp = "(?s).*: link cycle.*")
	public void linkCycleInCopiedTarget() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path fixture = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "read-only-copies-"));
			Path base = linkedRules(fixture);
			Files.createDirectories(base.resolve("library"));
			Files.createSymbolicLink(base.resolve("shared-rules/library"), Path.of("../library"));
			Files.createSymbolicLink(base.resolve("library/back"), Path.of("../shared-rules"));
			ForkTree tree = recordLinkedRules(fixture, Set.of(Path.of("library")));

			new StagedSources(tree, fixture.resolve("staged")).stage(Overlay.of(tree.inventory()), Set.of(),
				new SourceSelection(Set.of(Path.of("prompt.md"), Path.of("rules")), Set.of(), List.of()));
		}
	}

	/**
	 * Creates a project with a prompt file and a handbook, which a prompt test may declare, and records its fork.
	 *
	 * @param root the directory that owns the fixture
	 * @return the fork tree
	 * @throws IOException if the fixture cannot be created
	 */
	private static ForkTree referencedProject(Path root) throws IOException
	{
		Path base = Files.createDirectories(root.resolve("project"));
		writeFile(base.resolve("prompt.md"), "Follow docs/handbook.md.", READ_WRITE);
		writeFile(base.resolve("docs/handbook.md"), "handbook", READ_WRITE);
		return ForkTree.record(base, root.resolve("campaign"), Set.of(Path.of("prompt.md"), Path.of("docs")));
	}

	/**
	 * Creates a project with a prompt file and a rules directory, {@code rules}, that is a link to the directory
	 * {@code shared-rules}, which holds {@code a.md}.
	 *
	 * @param root the directory that owns the fixture
	 * @return the project directory
	 * @throws IOException if the fixture cannot be created
	 */
	private static Path linkedRules(Path root) throws IOException
	{
		Path base = Files.createDirectories(root.resolve("project"));
		writeFile(base.resolve("prompt.md"), "prompt", READ_WRITE);
		writeFile(base.resolve("shared-rules/a.md"), "rule a", READ_WRITE);
		Files.createSymbolicLink(base.resolve("rules"), Path.of("shared-rules"));
		return base;
	}

	/**
	 * Records the fork of a project that {@link #linkedRules(Path)} created.
	 *
	 * @param root  the directory that owns the fixture
	 * @param added the paths to record besides the prompt file, the rules directory link and its target
	 * @return the fork tree
	 * @throws IOException if the fork cannot be recorded
	 */
	private static ForkTree recordLinkedRules(Path root, Set<Path> added) throws IOException
	{
		Set<Path> paths = new HashSet<>(added);
		paths.add(Path.of("prompt.md"));
		paths.add(Path.of("rules"));
		paths.add(Path.of("shared-rules"));
		return ForkTree.record(root.resolve("project"), root.resolve("campaign"), paths);
	}

	/**
	 * Returns the files that a reader of a directory reaches, following every link.
	 *
	 * @param directory the directory, which may be a link
	 * @return each file's path relative to {@code directory}
	 * @throws IOException if the directory cannot be listed
	 */
	private static Set<String> findFiles(Path directory) throws IOException
	{
		try (Stream<Path> paths = Files.walk(directory, FileVisitOption.FOLLOW_LINKS))
		{
			Set<String> files = new TreeSet<>();
			paths.filter(Files::isRegularFile).forEach(file -> files.add(PortablePaths.text(directory.relativize(file))));
			return files;
		}
	}

	/**
	 * Requires that every link of a trial's project that leads outside it leads into the staged source's copies.
	 *
	 * @param trial  the trial's project
	 * @param staged the staged source that the project was copied from
	 * @throws IOException if the project cannot be listed
	 */
	private static void requireInCopies(Path trial, Path staged) throws IOException
	{
		Path copies = staged.resolveSibling(staged.getFileName() + "-copies").toRealPath();
		for (Path target : NestedSessionManager.outsideLinkTargets(trial))
			requireThat(target.startsWith(copies), target + "InCopies").isTrue();
	}

	/**
	 * Creates the manager of the nested sessions that a test copies into.
	 *
	 * @param jvm the test's JVM scope
	 * @param fixture the fixture directory
	 * @return the manager
	 * @throws IOException if the manager cannot be created
	 */
	private static NestedSessionManager manager(TestJvmScope jvm, Path fixture) throws IOException
	{
		return new NestedSessionManager(jvm.fileLocks(), fixture.resolve("results"), Clock.systemUTC(),
			Yielding.fileReplacer());
	}

	/**
	 * Requires that a write to a file of a trial's project is refused.
	 *
	 * @param file the file
	 * @throws IOException if the file cannot be read
	 */
	private static void requireDenied(Path file) throws IOException
	{
		try
		{
			Files.writeString(file, "trial write", UTF_8);
		}
		catch (AccessDeniedException _)
		{
			return;
		}
		throw new AssertionError("A write to " + file + " succeeded");
	}
}
