package com.holdmyspot.cat.common.optimizer.workspace.test;

import static com.holdmyspot.cat.common.optimizer.workspace.test.ProjectFixtures.READ_WRITE;
import static com.holdmyspot.cat.common.optimizer.workspace.test.ProjectFixtures.content;
import static com.holdmyspot.cat.common.optimizer.workspace.test.ProjectFixtures.file;
import static com.holdmyspot.cat.common.optimizer.workspace.test.ProjectFixtures.writeFile;
import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.optimizer.inventory.AttemptReview;
import com.holdmyspot.cat.common.optimizer.inventory.EditableFiles;
import com.holdmyspot.cat.common.optimizer.inventory.FileEntry.SymbolicLink;
import com.holdmyspot.cat.common.optimizer.inventory.FileInventory;
import com.holdmyspot.cat.common.optimizer.inventory.InventoryDiff;
import com.holdmyspot.cat.common.optimizer.inventory.Overlay;
import com.holdmyspot.cat.common.optimizer.inventory.PathChange;
import com.holdmyspot.cat.common.optimizer.inventory.TargetChange;
import com.holdmyspot.cat.common.optimizer.port.WorkspacePort;
import com.holdmyspot.cat.common.optimizer.workspace.AuthoringCopies;
import com.holdmyspot.cat.common.optimizer.workspace.ForkTree;
import com.holdmyspot.cat.common.optimizer.workspace.Workspace;
import com.holdmyspot.cat.common.optimizer.workspace.WorkspaceException;
import com.holdmyspot.cat.common.optimizer.workspace.test.ProjectFixtures.LinkedProject;
import com.holdmyspot.cat.common.test.FileTrees;

import java.io.IOException;
import java.nio.file.AccessDeniedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;

import org.testng.annotations.Test;

/**
 * Verifies that an authoring copy holds the working candidate with links replaced by copies, and that scanning it
 * before and after a prompt author session captures the session's delta.
 */
public final class AuthoringCopyTest
{
	/**
	 * Creates the test.
	 */
	public AuthoringCopyTest()
	{
	}

	/**
	 * Verifies that a prepared copy holds the working candidate, including its overlay, with every link replaced by a
	 * regular copy, and that each copy is a separate directory under the campaign's authoring storage.
	 *
	 * @throws IOException if the fixture cannot be created or prepared
	 */
	@Test
	public void preparesCopyOfWorkingCandidate() throws IOException
	{
		// Requirement: R-W5
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			LinkedProject project = ProjectFixtures.linkedProject(cleanup.add(Files.createTempDirectory("cat-authoring-")));
			AuthoringCopies copies = new AuthoringCopies(project.tree(), project.campaign().resolve("authoring"));
			Overlay working = Overlay.of(project.tree().inventory()).
				write(Path.of("prompt.md"), content("edited"), READ_WRITE);

			Path first = copies.prepare(working);
			Path second = copies.prepare(working);

			requireThat(first, "first").isNotEqualTo(second);
			requireThat(first.getParent(), "parent").isEqualTo(project.campaign().resolve("authoring"));
			FileInventory scan = copies.scan(first);
			requireThat(scan.root(), "root").isEqualTo(first);
			requireThat(scan.entries().get(Path.of("prompt.md")), "prompt").isEqualTo(file("edited"));
			// Each link stays a link, and the external targets lie in read-only copies beside the authoring copy
			requireThat(scan.entries().get(Path.of("alias.md")), "fileLink").
				isEqualTo(new SymbolicLink(Path.of("prompt.md")));
			requireThat(scan.entries().get(Path.of("docs")), "directoryLink").isEqualTo(new SymbolicLink(Path.of("rules")));
			requireThat(scan.entries().get(Path.of("shared.md")) instanceof SymbolicLink, "externalFileLink").isTrue();
			requireThat(Files.readString(first.resolve("alias.md"), UTF_8), "throughFileLink").isEqualTo("edited");
			requireThat(Files.readString(first.resolve("docs/a.md"), UTF_8), "throughDirectoryLink").isEqualTo("rule a");
			requireThat(Files.readString(first.resolve("ext-dir/x.md"), UTF_8), "throughExternalLink").
				isEqualTo("external x");
			Path copied = first.resolve("ext-dir/x.md").toRealPath();
			requireThat(copied.startsWith(first.resolveSibling(first.getFileName() + "-copies").toRealPath()), "inCopies").
				isTrue();
			try
			{
				Files.writeString(first.resolve("shared.md"), "prompt author edit", UTF_8);
				throw new AssertionError("A write to the copy of an external file succeeded");
			}
			catch (AccessDeniedException _)
			{
				// The copy is read-only
			}
			requireThat(scan.entries().containsKey(Path.of(".cat/sessions/state.json")), "sessionDirectories").isFalse();
		}
	}

	/**
	 * Verifies that scanning a copy before and after an edit captures the edit, and that an edit made at a link path
	 * is an edit of the link's target inside the project.
	 *
	 * @throws IOException if the fixture cannot be created, prepared or scanned
	 */
	@Test
	public void capturesDeltaOfPromptAuthorSession() throws IOException
	{
		// Requirement: R-W5
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			LinkedProject project = ProjectFixtures.linkedProject(cleanup.add(Files.createTempDirectory("cat-authoring-")));
			AuthoringCopies copies = new AuthoringCopies(project.tree(), project.campaign().resolve("authoring"));
			Path copy = copies.prepare(Overlay.of(project.tree().inventory()));
			FileInventory before = copies.scan(copy);

			Files.writeString(copy.resolve("docs/a.md"), "prompt author edit", UTF_8);
			writeFile(copy.resolve("rules/c.md"), "created", READ_WRITE);
			FileInventory after = copies.scan(copy);

			InventoryDiff diff = InventoryDiff.between(before, after);
			requireThat(diff.changes().stream().map(PathChange::path).toList(), "changedPaths").
				isEqualTo(List.of(Path.of("rules/a.md"), Path.of("rules/c.md")));
			EditableFiles editableFiles = new EditableFiles(Set.of(Path.of("rules"), Path.of("prompt.md")), Set.of(),
				project.tree().inventory());
			AttemptReview review = diff.review(project.tree().inventory(), editableFiles);
			requireThat(review.isPermitted(), "isPermitted").isTrue();
			requireThat(review.changes().stream().map(TargetChange::target).toList(), "reviewed").
				isEqualTo(List.of(Path.of("rules/a.md"), Path.of("rules/c.md")));
		}
	}

	/**
	 * Verifies that scanning the effects of a prompt author session that ran on a copy captures the session's edit,
	 * creation and deletion, and omits CAT's session directories and Git metadata as scanning the copy does.
	 *
	 * @throws IOException if the fixture cannot be created, prepared or scanned
	 */
	@Test
	public void capturesEffectsOfPromptAuthorSession() throws IOException
	{
		// Requirement: R-W5
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			LinkedProject project = ProjectFixtures.linkedProject(cleanup.add(Files.createTempDirectory("cat-authoring-")));
			WorkspacePort port = new Workspace(project.tree(), project.campaign(), project.campaign().resolve("worktree"),
				PlainWorktreeLinks.INSTANCE);
			Path copy = port.prepareAuthoringCopy(Overlay.of(project.tree().inventory()));
			FileInventory before = port.scanAuthoringCopy(copy);
			// The session's runner copies the project source into a session folder, whose state is the effects
			Path effects = project.campaign().resolve("results/session-1/project");
			FileTrees.copy(copy, effects);

			Files.writeString(effects.resolve("prompt.md"), "prompt author edit", UTF_8);
			writeFile(effects.resolve("rules/c.md"), "created", READ_WRITE);
			Files.delete(effects.resolve("rules/b.md"));
			writeFile(effects.resolve(".cat/sessions/session.json"), "{}", READ_WRITE);
			writeFile(effects.resolve(".git/HEAD"), "ref: refs/heads/main", READ_WRITE);
			FileInventory after = port.scanPromptAuthorEffects(copy, effects);

			requireThat(after.root(), "root").isEqualTo(effects);
			requireThat(after.entries().get(Path.of("prompt.md")), "edited").isEqualTo(file("prompt author edit"));
			requireThat(after.entries().get(Path.of("rules/c.md")), "created").isEqualTo(file("created"));
			requireThat(after.entries().containsKey(Path.of(".cat/sessions/session.json")), "sessionDirectories").isFalse();
			requireThat(after.entries().containsKey(Path.of(".git/HEAD")), "gitMetadata").isFalse();
			requireThat(InventoryDiff.between(before, after).changes().stream().map(PathChange::path).toList(),
				"changedPaths").isEqualTo(List.of(Path.of("prompt.md"), Path.of("rules/b.md"), Path.of("rules/c.md")));
		}
	}

	/**
	 * Verifies that the effects of a session are scanned only for a copy that the workspace prepared.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test(expectedExceptions = IllegalArgumentException.class, expectedExceptionsMessageRegExp = ".*authoring.*")
	public void rejectsEffectsOfForeignCopy() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			LinkedProject project = ProjectFixtures.linkedProject(cleanup.add(Files.createTempDirectory("cat-authoring-")));
			WorkspacePort port = new Workspace(project.tree(), project.campaign(), project.campaign().resolve("worktree"),
				PlainWorktreeLinks.INSTANCE);

			port.scanPromptAuthorEffects(project.base(), project.base());
		}
	}

	/**
	 * Verifies that copies stay until the workspace deletes all of them together, that deleting when no copy exists does
	 * nothing, that a copy prepared next to the leftovers of an earlier slice gets a directory of its own, and that the
	 * workspace routes preparation, scanning and deletion through the port.
	 *
	 * @throws IOException if the fixture cannot be created or prepared
	 */
	@Test
	public void deletesCopiesTogetherThroughPort() throws IOException
	{
		// Requirement: R-W5
		// Requirement: R-I116
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			LinkedProject project = ProjectFixtures.linkedProject(cleanup.add(Files.createTempDirectory("cat-authoring-")));
			WorkspacePort port = new Workspace(project.tree(), project.campaign(), project.campaign().resolve("worktree"),
				PlainWorktreeLinks.INSTANCE);

			Path copy = port.prepareAuthoringCopy(Overlay.of(project.tree().inventory()));
			requireThat(port.scanAuthoringCopy(copy).entries().get(Path.of("prompt.md")), "prompt").
				isEqualTo(file("prompt"));
			Path other = port.prepareAuthoringCopy(Overlay.of(project.tree().inventory()));
			requireThat(other, "other").isNotEqualTo(copy);
			requireThat(Files.isDirectory(copy), "copyBeforeDeletion").isTrue();
			requireThat(Files.isDirectory(other), "otherBeforeDeletion").isTrue();
			port.deleteAuthoringCopies();
			port.deleteAuthoringCopies();

			requireThat(Files.exists(copy), "copyExists").isFalse();
			requireThat(Files.exists(other), "otherExists").isFalse();
			Path later = port.prepareAuthoringCopy(Overlay.of(project.tree().inventory()));
			requireThat(Files.isDirectory(later), "later").isTrue();
		}
	}

	/**
	 * Verifies that scanning a directory that the workspace did not prepare is rejected.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test(expectedExceptions = IllegalArgumentException.class, expectedExceptionsMessageRegExp = ".*authoring.*")
	public void rejectsScanOfForeignDirectory() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			LinkedProject project = ProjectFixtures.linkedProject(cleanup.add(Files.createTempDirectory("cat-authoring-")));
			AuthoringCopies copies = new AuthoringCopies(project.tree(), project.campaign().resolve("authoring"));

			copies.scan(project.base());
		}
	}

	/**
	 * Verifies that a working candidate whose links cannot be copied is rejected and leaves no copy behind.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void linkCycleBlocksPreparation() throws IOException
	{
		// Requirement: R-W5
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-authoring-"));
			Path base = Files.createDirectories(root.resolve("project"));
			Files.createSymbolicLink(base.resolve("loop"), Path.of("loop"));
			ForkTree tree = ForkTree.record(base, root.resolve("campaign"), Set.of(Path.of("loop")));
			Path storage = root.resolve("campaign/authoring");
			AuthoringCopies copies = new AuthoringCopies(tree, storage);

			try
			{
				copies.prepare(Overlay.of(tree.inventory()));
				throw new AssertionError("Preparing a copy with a link cycle must fail");
			}
			catch (WorkspaceException e)
			{
				requireThat(e.getMessage(), "message").contains("loop").contains("cycle");
			}
			requireThat(Files.notExists(storage), "storageCreated").isTrue();
		}
	}
}
