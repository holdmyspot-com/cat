package com.holdmyspot.cat.common.optimizer.inventory.test;

import static com.holdmyspot.cat.common.optimizer.inventory.test.Inventories.file;
import static com.holdmyspot.cat.common.optimizer.inventory.test.Inventories.inventory;
import static com.holdmyspot.cat.common.optimizer.inventory.test.Inventories.link;
import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.PluginInfo;
import com.holdmyspot.cat.common.optimizer.contract.TrialPlugin;
import com.holdmyspot.cat.common.optimizer.execution.TrialSelection;
import com.holdmyspot.cat.common.optimizer.inventory.AttemptReview;
import com.holdmyspot.cat.common.optimizer.inventory.EditableFiles;
import com.holdmyspot.cat.common.optimizer.inventory.BlockedEdit.Choice;
import com.holdmyspot.cat.common.optimizer.inventory.BlockedEdit;
import com.holdmyspot.cat.common.optimizer.inventory.FileInventory;
import com.holdmyspot.cat.common.optimizer.inventory.ForbiddenOperation;
import com.holdmyspot.cat.common.optimizer.inventory.InventoryDiff;
import com.holdmyspot.cat.common.optimizer.inventory.Limit;
import com.holdmyspot.cat.common.optimizer.inventory.Operation;
import com.holdmyspot.cat.common.optimizer.inventory.TargetChange.TargetWrite;
import com.holdmyspot.cat.common.optimizer.proposal.BlockedEditFinding;
import com.holdmyspot.cat.common.optimizer.proposal.BlockedEditReport;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.SortedSet;

import org.testng.annotations.Test;

/**
 * Verifies the editable files that a confirmed contract grants to prompt author attempts.
 */
public final class EditableFilesTest
{
	private static final FileInventory NO_LINKS = inventory(Map.of());

	/**
	 * Creates the test.
	 */
	public EditableFilesTest()
	{
	}

	/**
	 * Returns the editable files used by most tests: prompt sources {@code prompts} and {@code .claude}, loader
	 * configuration {@code .claude/settings.json}.
	 *
	 * @param fork the files recorded at the fork
	 * @return the editable files
	 */
	private static EditableFiles promptEditableFiles(FileInventory fork)
	{
		return new EditableFiles(Set.of(Path.of("prompts"), Path.of(".claude")), Set.of(Path.of(".claude/settings.json")),
			fork);
	}

	/**
	 * Verifies that in-project prompt files permit content edits, creates and deletes, while their modes and symbolic
	 * links stay fixed.
	 */
	@Test
	public void promptFilesPermitOrdinaryChanges()
	{
		// Requirement: R-W4
		EditableFiles editableFiles = promptEditableFiles(NO_LINKS);
		Path prompt = Path.of("prompts/a.md");

		requireThat(editableFiles.limitOf(Operation.EDIT_CONTENT, prompt), "edit").isEmpty();
		requireThat(editableFiles.limitOf(Operation.CREATE, prompt), "create").isEmpty();
		requireThat(editableFiles.limitOf(Operation.DELETE, prompt), "delete").isEmpty();
		requireThat(editableFiles.limitOf(Operation.CHANGE_MODE, prompt), "mode").isEqualTo(Optional.of(Limit.MODE_FIXED));
		requireThat(editableFiles.limitOf(Operation.CHANGE_LINK, prompt), "link").isEqualTo(Optional.of(Limit.LINK_FIXED));
	}

	/**
	 * Verifies that paths outside the prompt sources and loader configuration inside them reject every edit.
	 */
	@Test
	public void loaderConfigurationAndOtherFilesAreFixed()
	{
		// Requirement: R-W4
		EditableFiles editableFiles = promptEditableFiles(NO_LINKS);

		requireThat(editableFiles.limitOf(Operation.EDIT_CONTENT, Path.of("src/Main.java")), "otherEdit").
			isEqualTo(Optional.of(Limit.OUTSIDE_PROMPT_SOURCES));
		requireThat(editableFiles.limitOf(Operation.CREATE, Path.of("promptsExtra.md")), "siblingCreate").
			isEqualTo(Optional.of(Limit.OUTSIDE_PROMPT_SOURCES));
		requireThat(editableFiles.limitOf(Operation.EDIT_CONTENT, Path.of(".claude/settings.json")), "loaderEdit").
			isEqualTo(Optional.of(Limit.LOADER_CONFIGURATION_FIXED));
		requireThat(editableFiles.limitOf(Operation.DELETE, Path.of(".claude/settings.json")), "loaderDelete").
			isEqualTo(Optional.of(Limit.LOADER_CONFIGURATION_FIXED));
	}

	/**
	 * Verifies that every operation on an external file, whether it is reached through a link or read directly,
	 * returns {@link Limit#EXTERNAL_TARGET_READ_ONLY}.
	 */
	@Test
	public void externalFilesAreReadOnly()
	{
		// Requirement: R-W4
		EditableFiles editableFiles = promptEditableFiles(NO_LINKS);
		Path shared = Path.of("/external/shared.md").toAbsolutePath();
		Optional<Limit> readOnly = Optional.of(Limit.EXTERNAL_TARGET_READ_ONLY);

		requireThat(editableFiles.limitOf(Operation.EDIT_CONTENT, shared), "edit").isEqualTo(readOnly);
		requireThat(editableFiles.limitOf(Operation.CREATE, Path.of("/external/new.md").toAbsolutePath()),
			"create").isEqualTo(readOnly);
		requireThat(editableFiles.limitOf(Operation.DELETE, shared), "delete").isEqualTo(readOnly);
		requireThat(editableFiles.limitOf(Operation.CHANGE_MODE, shared), "mode").isEqualTo(readOnly);
		requireThat(editableFiles.limitOf(Operation.CHANGE_LINK, shared), "retarget").isEqualTo(readOnly);
	}

	/**
	 * Verifies that the warning about each needed operation on an external file, reached through a link or named
	 * directly, offers no choice that edits the file.
	 */
	@Test
	public void externalWarningOffersNoEdit()
	{
		// Requirement: R-W4
		FileInventory fork = inventory(Map.of(
			"prompts/shared.md", link("/external/shared.md"),
			"/external/shared.md", file("shared")));
		EditableFiles editableFiles = promptEditableFiles(fork);
		List<Choice> withoutEdit = List.of(Choice.USE_EDITABLE_FILES, Choice.STOP_CAMPAIGN, Choice.REVISE_CAMPAIGN);

		for (Operation operation : Operation.values())
		{
			Optional<BlockedEdit> throughLink = editableFiles.diagnose("R-3", Path.of("prompts/shared.md"), operation,
				fork);
			requireThat(throughLink, "throughLink." + operation).isEqualTo(Optional.of(new BlockedEdit("R-3",
				Path.of("prompts/shared.md"), Path.of("/external/shared.md").toAbsolutePath(), Limit.EXTERNAL_TARGET_READ_ONLY,
				withoutEdit)));

			Optional<BlockedEdit> direct = editableFiles.diagnose("R-3", Path.of("/external/shared.md").toAbsolutePath(),
				operation, fork);
			requireThat(direct, "direct." + operation).isEqualTo(Optional.of(new BlockedEdit("R-3",
				Path.of("/external/shared.md").toAbsolutePath(), Path.of("/external/shared.md").toAbsolutePath(),
				Limit.EXTERNAL_TARGET_READ_ONLY, withoutEdit)));
		}
	}

	/**
	 * Verifies that the editable files reject a prompt source given as an absolute path, because prompt sources
	 * lie inside the project.
	 */
	@Test(expectedExceptions = IllegalArgumentException.class,
		expectedExceptionsMessageRegExp = ".*[/\\\\]project[/\\\\]prompts.*")
	public void rejectsAbsolutePromptSource()
	{
		new EditableFiles(Set.of(Path.of("/project/prompts").toAbsolutePath()), Set.of(), NO_LINKS);
	}

	/**
	 * Verifies that an attempt that edits one target differently through a link path and the target path is rejected
	 * as ambiguous.
	 */
	@Test
	public void rejectsAmbiguousDualPathEdit()
	{
		// Requirement: R-W4
		FileInventory fork = inventory(Map.of("prompts/a.md", file("a"), "prompts/alias.md", link("a.md")));
		FileInventory before = inventory(Map.of("prompts/a.md", file("a"), "prompts/alias.md", file("a")));
		FileInventory after = inventory(Map.of("prompts/a.md", file("x"), "prompts/alias.md", file("y")));

		AttemptReview review = InventoryDiff.between(before, after).review(fork, promptEditableFiles(fork));

		requireThat(review.isPermitted(), "isPermitted").isFalse();
		requireThat(review.forbidden(), "forbidden").isEqualTo(List.of(
			new ForbiddenOperation(Path.of("prompts/a.md"), Path.of("prompts/a.md"), Operation.EDIT_CONTENT,
				Limit.AMBIGUOUS_EDIT),
			new ForbiddenOperation(Path.of("prompts/alias.md"), Path.of("prompts/a.md"), Operation.EDIT_CONTENT,
				Limit.AMBIGUOUS_EDIT)));
	}

	/**
	 * Verifies that an edit made at a link path applies to the link's resolved target, and that the same edit made
	 * through both paths is not ambiguous.
	 */
	@Test
	public void editAtLinkPathAppliesToTarget()
	{
		// Requirement: R-W4
		FileInventory fork = inventory(Map.of("prompts/a.md", file("a"), "prompts/alias.md", link("a.md")));
		FileInventory before = inventory(Map.of("prompts/a.md", file("a"), "prompts/alias.md", file("a")));
		FileInventory linkEdit = inventory(Map.of("prompts/a.md", file("a"), "prompts/alias.md", file("x")));
		FileInventory sameEdit = inventory(Map.of("prompts/a.md", file("x"), "prompts/alias.md", file("x")));

		AttemptReview linkReview = InventoryDiff.between(before, linkEdit).review(fork, promptEditableFiles(fork));
		AttemptReview sameReview = InventoryDiff.between(before, sameEdit).review(fork, promptEditableFiles(fork));

		requireThat(linkReview.forbidden(), "linkForbidden").isEmpty();
		requireThat(linkReview.changes(), "linkChanges").isEqualTo(List.of(
			new TargetWrite(Path.of("prompts/a.md"), Path.of("prompts/alias.md"), file("x"))));
		requireThat(sameReview.forbidden(), "sameForbidden").isEmpty();
		requireThat(sameReview.changes(), "sameChanges").isEqualTo(List.of(
			new TargetWrite(Path.of("prompts/a.md"), Path.of("prompts/a.md"), file("x"))));
	}

	/**
	 * Verifies that diagnosis produces no warning for an edit inside the editable files.
	 */
	@Test
	public void noWarningWithinEditableFiles()
	{
		// Requirement: R-W4
		FileInventory fork = inventory(Map.of("prompts/a.md", file("a")));

		Optional<BlockedEdit> warning = promptEditableFiles(fork).diagnose("R-5", Path.of("prompts/a.md"),
			Operation.EDIT_CONTENT, fork);

		requireThat(warning, "warning").isEmpty();
	}

	/**
	 * Verifies that the in-project target of a symbolic link at a prompt source is a prompt file: an edit, create or
	 * delete is authorized at the target's own path and at the link's path, while the target's mode and the link
	 * itself stay fixed, and an unrelated file next to the target stays outside the prompt sources.
	 */
	@Test
	public void promptSourceLinkTargetIsEditable()
	{
		// Requirement: R-W4
		FileInventory fork = inventory(Map.of(
			"prompts/handbook.md", link("../shared/handbook.md"),
			"shared/handbook.md", file("handbook"),
			"shared/other.md", file("other")));
		EditableFiles editableFiles = promptEditableFiles(fork);
		Path target = Path.of("shared/handbook.md");

		for (Operation operation : List.of(Operation.EDIT_CONTENT, Operation.CREATE, Operation.DELETE))
		{
			requireThat(editableFiles.limitOf(operation, target), "target." + operation).isEmpty();
			requireThat(editableFiles.diagnose("R-3", Path.of("prompts/handbook.md"), operation, fork),
				"link." + operation).isEmpty();
			requireThat(editableFiles.diagnose("R-3", target, operation, fork), "direct." + operation).isEmpty();
		}
		requireThat(editableFiles.limitOf(Operation.CHANGE_MODE, target), "mode").isEqualTo(Optional.of(Limit.MODE_FIXED));
		requireThat(editableFiles.limitOf(Operation.CHANGE_LINK, target), "retarget").
			isEqualTo(Optional.of(Limit.LINK_FIXED));
		requireThat(editableFiles.limitOf(Operation.EDIT_CONTENT, Path.of("shared/other.md")), "unrelated").
			isEqualTo(Optional.of(Limit.OUTSIDE_PROMPT_SOURCES));
	}

	/**
	 * Verifies that an attempt that edits a prompt-source link's in-project target is permitted, whether the edit is
	 * made at the link path or at the target path.
	 */
	@Test
	public void attemptEditingLinkTargetIsPermitted()
	{
		// Requirement: R-W4
		FileInventory fork = inventory(Map.of(
			"prompts/handbook.md", link("../shared/handbook.md"),
			"shared/handbook.md", file("handbook")));
		FileInventory before = inventory(Map.of(
			"prompts/handbook.md", file("handbook"),
			"shared/handbook.md", file("handbook")));
		FileInventory atLink = inventory(Map.of(
			"prompts/handbook.md", file("edited"),
			"shared/handbook.md", file("handbook")));
		FileInventory atTarget = inventory(Map.of(
			"prompts/handbook.md", file("handbook"),
			"shared/handbook.md", file("edited")));
		EditableFiles editableFiles = promptEditableFiles(fork);

		AttemptReview linkReview = InventoryDiff.between(before, atLink).review(fork, editableFiles);
		AttemptReview targetReview = InventoryDiff.between(before, atTarget).review(fork, editableFiles);

		requireThat(linkReview.forbidden(), "linkForbidden").isEmpty();
		requireThat(linkReview.changes(), "linkChanges").isEqualTo(List.of(
			new TargetWrite(Path.of("shared/handbook.md"), Path.of("prompts/handbook.md"), file("edited"))));
		requireThat(targetReview.forbidden(), "targetForbidden").isEmpty();
		requireThat(targetReview.changes(), "targetChanges").isEqualTo(List.of(
			new TargetWrite(Path.of("shared/handbook.md"), Path.of("shared/handbook.md"), file("edited"))));
	}

	/**
	 * Verifies that the final in-project target of a chain of two links at a prompt source is editable.
	 */
	@Test
	public void promptSourceLinkChainTargetIsEditable()
	{
		// Requirement: R-W4
		FileInventory fork = inventory(Map.of(
			"prompts/first.md", link("../middle.md"),
			"middle.md", link("shared/final.md"),
			"shared/final.md", file("final")));
		EditableFiles editableFiles = promptEditableFiles(fork);

		requireThat(editableFiles.limitOf(Operation.EDIT_CONTENT, Path.of("shared/final.md")), "edit").isEmpty();
		requireThat(editableFiles.diagnose("R-3", Path.of("prompts/first.md"), Operation.EDIT_CONTENT, fork), "atLink").
			isEmpty();
	}

	/**
	 * Verifies that every file below the in-project directory that a prompt-source link reaches is editable.
	 */
	@Test
	public void directoryLinkTargetIsEditable()
	{
		// Requirement: R-W4
		FileInventory fork = inventory(Map.of(
			"prompts/shared", link("../shared/rules"),
			"shared/rules/a.md", file("a"),
			"shared/rules/nested/b.md", file("b"),
			"shared/rulesExtra.md", file("extra")));
		EditableFiles editableFiles = promptEditableFiles(fork);

		requireThat(editableFiles.limitOf(Operation.EDIT_CONTENT, Path.of("shared/rules/a.md")), "child").isEmpty();
		requireThat(editableFiles.limitOf(Operation.CREATE, Path.of("shared/rules/nested/c.md")), "nestedCreate").
			isEmpty();
		requireThat(editableFiles.limitOf(Operation.EDIT_CONTENT, Path.of("shared/rulesExtra.md")), "sibling").
			isEqualTo(Optional.of(Limit.OUTSIDE_PROMPT_SOURCES));
	}

	/**
	 * Verifies that a prompt-source link to an external file keeps that file read-only, at the link path and at the
	 * target path.
	 */
	@Test
	public void externalLinkTargetStaysReadOnly()
	{
		// Requirement: R-W4
		FileInventory fork = inventory(Map.of(
			"prompts/shared.md", link("/external/shared.md"),
			"/external/shared.md", file("shared")));
		EditableFiles editableFiles = promptEditableFiles(fork);
		Optional<Limit> readOnly = Optional.of(Limit.EXTERNAL_TARGET_READ_ONLY);

		requireThat(editableFiles.limitOf(Operation.EDIT_CONTENT, Path.of("/external/shared.md").toAbsolutePath()),
			"target").
			isEqualTo(readOnly);
		requireThat(editableFiles.diagnose("R-3", Path.of("prompts/shared.md"), Operation.EDIT_CONTENT, fork).
			map(BlockedEdit::limit), "atLink").isEqualTo(readOnly);
	}

	/**
	 * Verifies that a prompt-source link to loader configuration leaves that file fixed, even though the link makes it
	 * a prompt file.
	 */
	@Test
	public void loaderLinkTargetStaysFixed()
	{
		// Requirement: R-W4
		FileInventory fork = inventory(Map.of(
			"prompts/loader.md", link("../config/loader.json"),
			"config/loader.json", file("{}")));
		EditableFiles editableFiles = new EditableFiles(Set.of(Path.of("prompts")),
			Set.of(Path.of("config/loader.json")), fork);
		Optional<Limit> fixed = Optional.of(Limit.LOADER_CONFIGURATION_FIXED);

		requireThat(editableFiles.limitOf(Operation.EDIT_CONTENT, Path.of("config/loader.json")), "target").
			isEqualTo(fixed);
		requireThat(editableFiles.diagnose("R-3", Path.of("prompts/loader.md"), Operation.EDIT_CONTENT, fork).
			map(BlockedEdit::limit), "atLink").isEqualTo(fixed);
	}

	/**
	 * Verifies that a link outside every prompt source does not make its in-project target editable, whether the edit
	 * names the link path or the target path.
	 */
	@Test
	public void outsideLinkTargetStaysOutside()
	{
		// Requirement: R-W4
		FileInventory fork = inventory(Map.of(
			"docs/alias.md", link("../shared/handbook.md"),
			"shared/handbook.md", file("handbook")));
		EditableFiles editableFiles = promptEditableFiles(fork);
		Optional<Limit> outside = Optional.of(Limit.OUTSIDE_PROMPT_SOURCES);

		requireThat(editableFiles.limitOf(Operation.EDIT_CONTENT, Path.of("shared/handbook.md")), "target").
			isEqualTo(outside);
		requireThat(editableFiles.diagnose("R-3", Path.of("docs/alias.md"), Operation.EDIT_CONTENT, fork).
			map(BlockedEdit::limit), "atLink").isEqualTo(outside);
	}

	/**
	 * Verifies that a link cycle at a prompt source makes nothing editable and is still reported as a link cycle.
	 */
	@Test
	public void promptSourceLinkCycleStaysCycle()
	{
		// Requirement: R-W4
		FileInventory fork = inventory(Map.of(
			"prompts/a.md", link("b.md"),
			"prompts/b.md", link("a.md")));
		EditableFiles editableFiles = promptEditableFiles(fork);

		requireThat(editableFiles.diagnose("R-3", Path.of("prompts/a.md"), Operation.EDIT_CONTENT, fork).
			map(BlockedEdit::limit), "limit").isEqualTo(Optional.of(Limit.LINK_CYCLE));
	}

	/**
	 * Verifies that a candidate may create, edit and delete a rule under the project rules directory when CAT is a
	 * trial plugin, whether the project builds it or the user installed it, and that without CAT a new rule there lies
	 * outside the prompt sources while a rule that is already a prompt source stays editable.
	 */
	// Requirement: R-D14
	@Test
	public void projectRulesNeedCatTrialPlugin()
	{
		String digest = "a".repeat(64);
		TrialPlugin built = new TrialPlugin("cat", digest, new TrialPlugin.Build(List.of("build"), Path.of("out")),
			List.of(), PluginInfo.CAT_REPOSITORY);
		TrialPlugin installed = new TrialPlugin("cat@cat", digest, new TrialPlugin.Installed(), List.of(),
			PluginInfo.CAT_REPOSITORY);
		TrialPlugin other = new TrialPlugin("tools@market", digest, new TrialPlugin.Installed(), List.of(), null);
		Path loaded = Path.of(".cat/rules/common/loaded.md");
		Set<Path> derived = Set.of(Path.of("CLAUDE.md"), loaded);
		Path rule = Path.of(".cat/rules/claude/tone.md");

		for (List<TrialPlugin> plugins : List.of(List.of(built), List.of(other, installed)))
		{
			EditableFiles editableFiles = new EditableFiles(TrialSelection.promptSources(derived, plugins), Set.of(),
				NO_LINKS);
			for (Operation operation : List.of(Operation.CREATE, Operation.EDIT_CONTENT, Operation.DELETE))
			{
				requireThat(editableFiles.limitOf(operation, rule), "limit").withContext(operation, "operation").
					withContext(plugins, "plugins").isEmpty();
			}
		}
		for (List<TrialPlugin> plugins : List.of(List.<TrialPlugin>of(), List.of(other)))
		{
			EditableFiles editableFiles = new EditableFiles(TrialSelection.promptSources(derived, plugins), Set.of(),
				NO_LINKS);
			requireThat(editableFiles.limitOf(Operation.CREATE, rule), "create").withContext(plugins, "plugins").
				isEqualTo(Optional.of(Limit.OUTSIDE_PROMPT_SOURCES));
			requireThat(editableFiles.limitOf(Operation.EDIT_CONTENT, loaded), "loaded").withContext(plugins, "plugins").
				isEmpty();
		}
	}

	/**
	 * Returns an inventory with a derived source that the target imports, a link to it, a link out of the project,
	 * a project file outside the prompt sources, loader configuration and an external file.
	 *
	 * @return the inventory
	 */
	private static FileInventory derivedSourceInventory()
	{
		return inventory(Map.of(
			"CLAUDE.md", file("claude"),
			"AGENTS.md", file("agents"),
			"alias.md", link("AGENTS.md"),
			"prompts/a.md", file("a"),
			"prompts/external.md", link("/external/shared.md"),
			"docs/notes.md", file("notes"),
			".claude/settings.json", file("settings"),
			"/external/shared.md", file("shared")));
	}

	/**
	 * Returns the editable files of {@link #derivedSourceInventory()}: the instruction file, the file that it imports
	 * and a prompt directory are prompt sources, and one file of loader configuration lies among them.
	 *
	 * @param fork the files recorded at the fork
	 * @return the editable files
	 */
	private static EditableFiles derivedSourceEditableFiles(FileInventory fork)
	{
		return new EditableFiles(Set.of(Path.of("CLAUDE.md"), Path.of("AGENTS.md"), Path.of("prompts"),
			Path.of(".claude")), Set.of(Path.of(".claude/settings.json")), fork);
	}

	/**
	 * Verifies that the editable paths hold a derived source that the target imports and a link to it, and hold no
	 * external file, loader configuration or project file outside the prompt sources.
	 */
	@Test
	public void editablePathsHoldDerivedSources()
	{
		// Requirement: R-I117
		FileInventory fork = derivedSourceInventory();

		SortedSet<Path> editable = derivedSourceEditableFiles(fork).editablePaths(fork);

		requireThat(editable, "editable").contains(Path.of("CLAUDE.md")).contains(Path.of("AGENTS.md")).
			contains(Path.of("alias.md")).contains(Path.of("prompts/a.md")).
			doesNotContain(Path.of("prompts/external.md")).doesNotContain(Path.of("/external/shared.md")).
			doesNotContain(Path.of(".claude/settings.json")).doesNotContain(Path.of("docs/notes.md"));
	}

	/**
	 * Verifies that, for each path that an inventory holds, the editable paths agree with the report of a blocked edit
	 * that refuses the path because the campaign can make the edit.
	 */
	@Test
	public void editablePathsMatchBlockedEdits()
	{
		// Requirement: R-I117
		FileInventory fork = derivedSourceInventory();
		EditableFiles editableFiles = derivedSourceEditableFiles(fork);
		SortedSet<Path> editable = editableFiles.editablePaths(fork);

		for (Path path : fork.entries().keySet())
		{
			if (path.isAbsolute())
				continue;
			BlockedEditReport report = BlockedEditReport.of(
				List.of(new BlockedEditFinding(List.of("r1"), null, path, "Make the edit.")), fork, editableFiles);
			boolean refused = report.refusals().stream().
				anyMatch(reason -> reason.contains("the campaign can make it"));
			requireThat(editable.contains(path), "editable").withContext(path, "path").isEqualTo(refused);
		}
	}

	/**
	 * Verifies that an extra path that is a regular file in a prompt source and that the inventory does not hold is
	 * editable, as it is once the inventory holds it.
	 */
	@Test
	public void extraFileInPromptSourceIsEditable()
	{
		// Requirement: R-I117
		requireExtraAgrees(Path.of("prompts/ignored.md"), true);
	}

	/**
	 * Verifies that an extra path below a link directory in a prompt source that leads out of the project is not
	 * editable, as it is not once the inventory holds it.
	 */
	@Test
	public void extraBelowLinkOutIsReadOnly()
	{
		// Requirement: R-I117
		requireExtraAgrees(Path.of("prompts/linkdir/rules.md"), false);
	}

	/**
	 * Verifies that an extra path below a link cycle in a prompt source is not editable, as it is not once the
	 * inventory holds it.
	 */
	@Test
	public void extraBelowCycleIsReadOnly()
	{
		// Requirement: R-I117
		requireExtraAgrees(Path.of("prompts/c1/x.md"), false);
	}

	/**
	 * Verifies that an absolute extra path is not editable, as it is not once the inventory holds it.
	 */
	@Test
	public void extraAbsolutePathIsReadOnly()
	{
		// Requirement: R-I117
		requireExtraAgrees(Path.of("/external/other.md"), false);
	}

	/**
	 * Requires that the editable paths of an inventory and an extra path agree with the report of a blocked edit at
	 * the path in an inventory that holds it, and with the expected decision.
	 *
	 * @param extra the path that the inventory does not hold
	 * @param expected {@code true} if the campaign can edit the path
	 */
	private static void requireExtraAgrees(Path extra, boolean expected)
	{
		FileInventory before = inventory(Map.of(
			"prompts/a.md", file("a"),
			"prompts/linkdir", link("/external/dir"),
			"prompts/c1", link("c2"),
			"prompts/c2", link("c1")));
		FileInventory after = inventory(Map.of(
			"prompts/a.md", file("a"),
			"prompts/linkdir", link("/external/dir"),
			"prompts/c1", link("c2"),
			"prompts/c2", link("c1"),
			"prompts/ignored.md", file("ignored"),
			"prompts/linkdir/rules.md", file("rules"),
			"prompts/c1/x.md", file("x"),
			"/external/other.md", file("other")));

		SortedSet<Path> editable = promptEditableFiles(before).editablePaths(before, Set.of(extra));

		BlockedEditReport report = BlockedEditReport.of(
			List.of(new BlockedEditFinding(List.of("r1"), null, extra, "Make the edit.")), after,
			promptEditableFiles(after));
		boolean refused = report.refusals().stream().anyMatch(reason -> reason.contains("the campaign can make it"));
		requireThat(refused, "refused").withContext(extra, "extra").isEqualTo(expected);
		requireThat(editable.contains(extra), "editable").withContext(extra, "extra").isEqualTo(expected);
	}
}
