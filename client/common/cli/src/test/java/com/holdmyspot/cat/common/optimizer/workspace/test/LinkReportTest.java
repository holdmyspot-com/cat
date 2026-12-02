package com.holdmyspot.cat.common.optimizer.workspace.test;

import static com.holdmyspot.cat.common.optimizer.workspace.test.ProjectFixtures.file;
import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.TestJvmScope;
import com.holdmyspot.cat.common.fakes.test.Yielding;
import com.holdmyspot.cat.common.optimizer.inventory.EditableFiles;
import com.holdmyspot.cat.common.optimizer.inventory.FileEntry;
import com.holdmyspot.cat.common.optimizer.inventory.FileEntry.SymbolicLink;
import com.holdmyspot.cat.common.optimizer.inventory.FileInventory;
import com.holdmyspot.cat.common.optimizer.inventory.InventoryScanner;
import com.holdmyspot.cat.common.optimizer.inventory.Limit;
import com.holdmyspot.cat.common.optimizer.workspace.LinkReport;
import com.holdmyspot.cat.common.optimizer.workspace.LinkReport.Entry;
import com.holdmyspot.cat.common.optimizer.workspace.LinkReport.Status;
import com.holdmyspot.cat.common.runner.NestedSession;
import com.holdmyspot.cat.common.runner.NestedSessionManager;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.testng.annotations.Test;

/**
 * Verifies the symbolic-link report that a proposal shows before confirmation, using in-memory inventories.
 */
public final class LinkReportTest
{
	private static final Path ROOT = Path.of("/project").toAbsolutePath();
	private static final Path EXTERNAL = Path.of("/shared/rules.md").toAbsolutePath();

	/**
	 * Creates the test.
	 */
	public LinkReportTest()
	{
	}

	/**
	 * Verifies that a link to a file inside the project reports its link path, its resolved target, that the target
	 * lies inside the project, and the target's editable files.
	 */
	@Test
	public void reportsLinkInsideProject()
	{
		// Requirement: R-W6
		FileInventory inventory = inventory(Map.of(
			Path.of("prompts/main.md"), file("main"),
			Path.of("alias.md"), new SymbolicLink(Path.of("prompts/main.md"))));
		EditableFiles editableFiles = new EditableFiles(Set.of(Path.of("prompts")), Set.of(), inventory);

		LinkReport report = LinkReport.of(inventory, editableFiles);

		requireThat(report.entries(), "entries").isEqualTo(List.of(
			new Entry(Path.of("alias.md"), Optional.of(Path.of("prompts/main.md")), Status.RESOLVED, Optional.empty())));
		requireThat(report.entries().getFirst().isInsideProject(), "isInsideProject").isTrue();
		requireThat(report.blocking(), "blocking").isEmpty();
	}

	/**
	 * Verifies that a link at a prompt source whose target lies inside the project but outside the prompt sources
	 * reports no limit, because the target is a prompt file too, while a link outside every prompt source to the same
	 * target reports that the target is outside the prompt sources.
	 */
	@Test
	public void promptSourceLinkReportsNoLimit()
	{
		// Requirement: R-W6
		FileInventory prompt = inventory(Map.of(
			Path.of("prompts/handbook.md"), new SymbolicLink(Path.of("../shared/handbook.md")),
			Path.of("shared/handbook.md"), file("handbook")));
		FileInventory unrelated = inventory(Map.of(
			Path.of("docs/handbook.md"), new SymbolicLink(Path.of("../shared/handbook.md")),
			Path.of("shared/handbook.md"), file("handbook")));
		Set<Path> sources = Set.of(Path.of("prompts"));

		LinkReport promptReport = LinkReport.of(prompt, new EditableFiles(sources, Set.of(), prompt));
		LinkReport unrelatedReport = LinkReport.of(unrelated, new EditableFiles(sources, Set.of(), unrelated));

		requireThat(promptReport.entries(), "promptEntries").isEqualTo(List.of(new Entry(
			Path.of("prompts/handbook.md"), Optional.of(Path.of("shared/handbook.md")), Status.RESOLVED,
			Optional.empty())));
		requireThat(unrelatedReport.entries(), "unrelatedEntries").isEqualTo(List.of(new Entry(
			Path.of("docs/handbook.md"), Optional.of(Path.of("shared/handbook.md")), Status.RESOLVED,
			Optional.of(Limit.OUTSIDE_PROMPT_SOURCES))));
	}

	/**
	 * Verifies that a link to an external file reports that the target lies outside the project and is read-only.
	 */
	@Test
	public void reportsExternalTargetAsReadOnly()
	{
		// Requirement: R-W6
		FileInventory inventory = inventory(Map.of(
			Path.of("rules.md"), new SymbolicLink(EXTERNAL),
			EXTERNAL, file("rules")));

		LinkReport report = LinkReport.of(inventory, new EditableFiles(Set.of(Path.of("prompts")), Set.of(), inventory));

		Entry entry = report.entries().getFirst();
		requireThat(entry.target(), "target").isEqualTo(Optional.of(EXTERNAL));
		requireThat(entry.isInsideProject(), "isInsideProject").isFalse();
		requireThat(entry.status(), "status").isEqualTo(Status.RESOLVED);
		requireThat(entry.editLimit(), "editLimit").isEqualTo(Optional.of(Limit.EXTERNAL_TARGET_READ_ONLY));
	}

	/**
	 * Verifies that the report over a nested session's project copy lists a link to a file outside the project, as the
	 * original project's does. The nested session keeps the link to the real file, so the report names the link, the
	 * real file as its target outside the project, and the read-only limit.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void reportsOutsideLinkOfSessionProject() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-link-report-")).toRealPath();
			Files.writeString(root.resolve("rules.md"), "rules");
			Path source = Files.createDirectories(root.resolve("source/docs"));
			Files.createSymbolicLink(source.resolve("rules.md"), Path.of("../../rules.md"));
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root.resolve("results"),
				Clock.systemUTC(), Yielding.fileReplacer());
			NestedSession nestedSession = manager.create("harness");
			manager.copyProject(source.getParent(), nestedSession);
			Path project = nestedSession.directory().toRealPath().resolve("project");
			Path copy = project.resolve("docs/rules.md").toRealPath();
			requireThat(copy, "target").isEqualTo(root.resolve("rules.md"));

			FileInventory inventory = InventoryScanner.scan(project, Set.of(copy));
			LinkReport report = LinkReport.of(inventory,
				new EditableFiles(Set.of(Path.of("prompts")), Set.of(), inventory));

			requireThat(report.entries(), "entries").isEqualTo(List.of(new Entry(Path.of("docs/rules.md"),
				Optional.of(copy), Status.RESOLVED, Optional.of(Limit.EXTERNAL_TARGET_READ_ONLY))));
			requireThat(report.entries().getFirst().isInsideProject(), "isInsideProject").isFalse();
			requireThat(report.blocking(), "blocking").isEmpty();
		}
	}

	/**
	 * Verifies that a link to a project file outside the prompt sources reports that limit.
	 */
	@Test
	public void reportsTargetOutsidePromptSources()
	{
		// Requirement: R-W6
		FileInventory inventory = inventory(Map.of(
			Path.of("notes/n.md"), file("notes"),
			Path.of("alias.md"), new SymbolicLink(Path.of("notes/n.md"))));

		LinkReport report = LinkReport.of(inventory, new EditableFiles(Set.of(Path.of("prompts")), Set.of(), inventory));

		requireThat(report.entries().getFirst().editLimit(), "editLimit").
			isEqualTo(Optional.of(Limit.OUTSIDE_PROMPT_SOURCES));
	}

	/**
	 * Verifies that a chain of links reports the final target.
	 */
	@Test
	public void reportsFinalTargetOfLinkChain()
	{
		// Requirement: R-W6
		FileInventory inventory = inventory(Map.of(
			Path.of("final.md"), file("final"),
			Path.of("middle.md"), new SymbolicLink(Path.of("final.md")),
			Path.of("first.md"), new SymbolicLink(Path.of("middle.md"))));

		LinkReport report = LinkReport.of(inventory, new EditableFiles(Set.of(Path.of("final.md")), Set.of(), inventory));

		requireThat(report.entries().stream().map(Entry::link).toList(), "links").
			isEqualTo(List.of(Path.of("first.md"), Path.of("middle.md")));
		requireThat(report.entries().stream().map(Entry::target).toList(), "targets").
			isEqualTo(List.of(Optional.of(Path.of("final.md")), Optional.of(Path.of("final.md"))));
	}

	/**
	 * Verifies that links that form a cycle report no target and block confirmation.
	 */
	@Test
	public void blocksLinkCycle()
	{
		// Requirement: R-W6
		FileInventory inventory = inventory(Map.of(
			Path.of("a"), new SymbolicLink(Path.of("b")),
			Path.of("b"), new SymbolicLink(Path.of("a"))));

		LinkReport report = LinkReport.of(inventory, new EditableFiles(Set.of(), Set.of(), inventory));

		requireThat(report.blocking().stream().map(Entry::link).toList(), "blockingLinks").
			isEqualTo(List.of(Path.of("a"), Path.of("b")));
		Entry entry = report.entries().getFirst();
		requireThat(entry.status(), "status").isEqualTo(Status.CYCLE);
		requireThat(entry.target(), "target").isEqualTo(Optional.empty());
		requireThat(entry.isInsideProject(), "isInsideProject").isFalse();
		requireThat(entry.editLimit(), "editLimit").isEqualTo(Optional.of(Limit.LINK_CYCLE));
	}

	/**
	 * Verifies that a directory link whose target contains the link itself is a cycle, because copying the target
	 * would copy the link again.
	 */
	@Test
	public void blocksDirectoryLinkToItsOwnAncestor()
	{
		// Requirement: R-W6
		FileInventory inventory = inventory(Map.of(
			Path.of("docs/a.md"), file("a"),
			Path.of("docs/self"), new SymbolicLink(Path.of("."))));

		LinkReport report = LinkReport.of(inventory, new EditableFiles(Set.of(), Set.of(), inventory));

		Entry entry = report.entries().getFirst();
		requireThat(entry.link(), "link").isEqualTo(Path.of("docs/self"));
		requireThat(entry.status(), "status").isEqualTo(Status.CYCLE);
		requireThat(report.blocking(), "blocking").isEqualTo(List.of(entry));
	}

	/**
	 * Verifies that two directory links that contain each other are a cycle.
	 */
	@Test
	public void blocksMutuallyContainingDirectoryLinks()
	{
		// Requirement: R-W6
		FileInventory inventory = inventory(Map.of(
			Path.of("left/l.md"), file("l"),
			Path.of("left/to-right"), new SymbolicLink(Path.of("../right")),
			Path.of("right/r.md"), file("r"),
			Path.of("right/to-left"), new SymbolicLink(Path.of("../left"))));

		LinkReport report = LinkReport.of(inventory, new EditableFiles(Set.of(), Set.of(), inventory));

		requireThat(report.blocking(), "blocking").isNotEmpty();
		requireThat(report.blocking().stream().map(Entry::status).distinct().toList(), "statuses").
			isEqualTo(List.of(Status.CYCLE));
	}

	/**
	 * Verifies that a link to a path that the inventory does not record is reported as a missing target and blocks
	 * confirmation.
	 */
	@Test
	public void blocksMissingTarget()
	{
		// Requirement: R-W6
		FileInventory inventory = inventory(Map.of(
			Path.of("gone.md"), new SymbolicLink(Path.of("nowhere.md")),
			Path.of("outside.md"), new SymbolicLink(Path.of("/not/recorded.md").toAbsolutePath())));

		LinkReport report = LinkReport.of(inventory, new EditableFiles(Set.of(), Set.of(), inventory));

		requireThat(report.blocking().stream().map(Entry::status).toList(), "statuses").
			isEqualTo(List.of(Status.MISSING_TARGET, Status.MISSING_TARGET));
		requireThat(report.entries().getFirst().target(), "target").isEqualTo(Optional.of(Path.of("nowhere.md")));
		requireThat(report.entries().get(1).target(), "externalTarget").
			isEqualTo(Optional.of(Path.of("/not/recorded.md").toAbsolutePath()));
	}

	/**
	 * Verifies that an inventory without links yields an empty report, and that the staging consequence that every
	 * result records says that trials hold each link as a link to a read-only copy of a target outside the project.
	 */
	@Test
	public void recordsStagingConsequence()
	{
		// Requirement: R-W6
		FileInventory inventory = inventory(Map.of(Path.of("main.md"), file("main")));

		LinkReport report = LinkReport.of(inventory, new EditableFiles(Set.of(), Set.of(), inventory));

		requireThat(report.entries(), "entries").isEmpty();
		requireThat(LinkReport.STAGING_CONSEQUENCE, "consequence").contains("each link as a link").
			contains("read-only copy of its target").contains("resolved path").doesNotContain("regular copy");
	}

	/**
	 * Returns an inventory of the project at {@link #ROOT}.
	 *
	 * @param entries the recorded entries
	 * @return the inventory
	 */
	private static FileInventory inventory(Map<Path, FileEntry> entries)
	{
		return new FileInventory(ROOT, new HashMap<>(entries));
	}
}
