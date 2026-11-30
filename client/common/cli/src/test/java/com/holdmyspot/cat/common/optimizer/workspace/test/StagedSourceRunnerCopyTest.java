package com.holdmyspot.cat.common.optimizer.workspace.test;

import com.holdmyspot.cat.common.fakes.test.TestJvmScope;

import com.holdmyspot.cat.common.fakes.test.Yielding;
import static com.holdmyspot.cat.common.optimizer.workspace.test.ProjectFixtures.READ_WRITE;
import static com.holdmyspot.cat.common.optimizer.workspace.test.ProjectFixtures.content;
import static com.holdmyspot.cat.common.optimizer.workspace.test.ProjectFixtures.file;
import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.optimizer.inventory.FileEntry;
import com.holdmyspot.cat.common.optimizer.inventory.FileEntry.SymbolicLink;
import com.holdmyspot.cat.common.optimizer.inventory.InventoryScanner;
import com.holdmyspot.cat.common.optimizer.inventory.Overlay;
import com.holdmyspot.cat.common.optimizer.workspace.StagedSources;
import com.holdmyspot.cat.common.optimizer.workspace.test.ProjectFixtures.LinkedProject;
import com.holdmyspot.cat.common.runner.NestedSession;
import com.holdmyspot.cat.common.runner.NestedSessionManager;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.Map;
import java.util.Set;

import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;

/**
 * Verifies that the runner's project copy accepts a staged source that is built from a project with links.
 * <p>
 * Both harness runners copy their project through {@link NestedSessionManager#copyProject(Path, NestedSession)}, so the
 * test registers a nested session for each harness and copies into it. It starts no model and no harness process.
 */
public final class StagedSourceRunnerCopyTest
{
	/**
	 * Creates the test.
	 */
	public StagedSourceRunnerCopyTest()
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
	 * Trial project writes and harness-home state stay private to that trial, and optimizer records never reach
	 * either trial's project copy.
	 *
	 * @param harness the harness whose runs receive the copies
	 * @throws IOException if the fixture cannot be created or copied
	 */
	@Test(dataProvider = "harnesses")
	public void trialsKeepProjectsAndHomesPrivate(String harness) throws IOException
	{
		// Requirement: R-P2
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path fixture = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "isolated-trials-"));
			LinkedProject project = ProjectFixtures.linkedProject(fixture);
			Path records = Files.createDirectories(project.base().resolve(".cat/sessions/campaign/optimizer"));
			Files.writeString(records.resolve("assignments.jsonl"), "private assignment", UTF_8);
			Files.writeString(records.resolve("results.jsonl"), "other trial result", UTF_8);
			Files.writeString(records.resolve("campaign.json"), "private campaign record", UTF_8);
			Overlay candidate = Overlay.of(project.tree().inventory()).
				write(Path.of(".cat/sessions/campaign/optimizer/assignments.jsonl"), content("private assignment"), READ_WRITE).
				write(Path.of(".cat/sessions/campaign/optimizer/results.jsonl"), content("other trial result"), READ_WRITE).
				write(Path.of(".cat/sessions/campaign/optimizer/campaign.json"), content("campaign record"), READ_WRITE);
			Path staged = new StagedSources(project.tree(), fixture.resolve("staged")).stage(candidate, Set.of());
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), fixture.resolve("results"),
				Clock.systemUTC(), Yielding.fileReplacer());
			NestedSession first = manager.create(harness);
			manager.copyProject(staged, first);
			Path firstProject = first.directory().resolve("project");
			Files.writeString(firstProject.resolve("prompt.md"), "first trial edit", UTF_8);
			Files.writeString(first.directory().resolve("home/memory.txt"), "first trial memory", UTF_8);

			NestedSession second = manager.create(harness);
			manager.copyProject(staged, second);
			Path secondProject = second.directory().resolve("project");
			requireThat(Files.readString(secondProject.resolve("prompt.md"), UTF_8), "secondPrompt").isEqualTo("prompt");
			requireThat(Files.exists(second.directory().resolve("home/memory.txt")), "inheritedMemory").isFalse();
			Files.writeString(second.directory().resolve("home/memory.txt"), "second trial memory", UTF_8);
			requireThat(Files.readString(first.directory().resolve("home/memory.txt"), UTF_8), "firstMemory").
				isEqualTo("first trial memory");
			requireThat(Files.readString(firstProject.resolve("prompt.md"), UTF_8), "firstPrompt").
				isEqualTo("first trial edit");
			requireThat(Files.readString(staged.resolve("prompt.md"), UTF_8), "stagedPrompt").isEqualTo("prompt");
			for (Path copy : Set.of(firstProject, secondProject))
				requireThat(Files.exists(copy.resolve(".cat/sessions")), "optimizerState").isFalse();
		}
	}

	/**
	 * Verifies that the runner accepts the staged source of a project that contains links, and copies it with every
	 * link replaced by a regular copy of its target.
	 *
	 * @param harness the harness whose run receives the copy
	 * @throws IOException if the fixture cannot be created or copied
	 */
	@Test(dataProvider = "harnesses")
	public void runnerAcceptsStagedSourceWithLinks(String harness) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope())
		{
			// Requirement: R-W5
			try (TemporaryDirectories cleanup = new TemporaryDirectories())
			{
				Path fixture = cleanup.add(Files.createTempDirectory(
					jvm.temporaryDirectory(),
					"staged-runner-copy-"));
				LinkedProject project = ProjectFixtures.linkedProject(fixture);
				Path staged = new StagedSources(project.tree(), fixture.resolve("staged")).
					stage(Overlay.of(project.tree().inventory()), Set.of());
				NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(),
					fixture.resolve("results"), Clock.systemUTC(),
					Yielding.fileReplacer());

				NestedSession accepted = manager.create(harness);
				manager.copyProject(staged, accepted);

				Path copy = accepted.directory().resolve("project");
				Map<Path, FileEntry> entries = InventoryScanner.scan(copy, Set.of()).entries();
				// Links stay links: the runner leaves a link to the staged source's read-only copy as it is
				requireThat(entries.get(Path.of("alias.md")) instanceof SymbolicLink, "fileLink").isTrue();
				requireThat(Files.readString(copy.resolve("alias.md")), "throughFileLink").isEqualTo("prompt");
				requireThat(Files.readString(copy.resolve("docs/a.md")), "directoryLink").isEqualTo("rule a");
				requireThat(Files.readString(copy.resolve("shared.md")), "externalLink").isEqualTo("shared");
				requireThat(Files.readString(copy.resolve("ext-dir/x.md")), "externalDirectoryLink").
					isEqualTo("external x");
				requireThat(entries.get(Path.of("fixtures/data.txt")), "fixture").isEqualTo(file("fixture data"));
				requireThat(Files.exists(copy.resolve(".cat/sessions")), "sessionDirectories").isFalse();
			}
		}
	}
}
