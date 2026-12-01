package com.holdmyspot.cat.common.optimizer.workspace.test;

import static com.holdmyspot.cat.common.optimizer.workspace.test.ProjectFixtures.READ_WRITE;
import static com.holdmyspot.cat.common.optimizer.workspace.test.ProjectFixtures.writeFile;
import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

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
import com.holdmyspot.cat.common.optimizer.workspace.test.ProjectFixtures.LinkedProject;
import com.holdmyspot.cat.common.runner.NestedSession;
import com.holdmyspot.cat.common.runner.NestedSessionManager;
import com.holdmyspot.cat.common.test.FileTrees;

import java.io.IOException;
import java.nio.file.AccessDeniedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.Set;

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
			copies.delete(copy);
			requireThat(Files.exists(copy), "copyExists").isFalse();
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
