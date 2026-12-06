package com.holdmyspot.cat.common.optimizer.inventory.test;

import static com.holdmyspot.cat.common.optimizer.inventory.test.Inventories.content;
import static com.holdmyspot.cat.common.optimizer.inventory.test.Inventories.file;
import static com.holdmyspot.cat.common.optimizer.inventory.test.Inventories.inventory;
import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.inventory.DeliveryPlan;
import com.holdmyspot.cat.common.optimizer.inventory.EditableFiles;
import com.holdmyspot.cat.common.optimizer.inventory.FileInventory;
import com.holdmyspot.cat.common.optimizer.inventory.Limit;
import com.holdmyspot.cat.common.optimizer.inventory.Operation;
import com.holdmyspot.cat.common.optimizer.inventory.Overlay;
import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.testng.annotations.Test;

/**
 * Verifies that every check that tells a project path from an external one treats a path with a root and no drive,
 * such as {@code \external\x} on Windows, as external. {@link Path#isAbsolute()} is {@code false} for such a path
 * there, and it is {@code true} for the same text on Linux, so these tests give each check a path that reports itself
 * as rooted and not absolute.
 */
public final class RootedPathTest
{
	/**
	 * Creates the test.
	 */
	public RootedPathTest()
	{
	}

	/**
	 * Verifies that a rooted path that is not absolute is external.
	 */
	@Test
	public void rootedPathIsExternal()
	{
		// Requirement: R-I117
		requireThat(EditableFiles.isExternal(RootedPath.of("/external/x.md")), "external").isTrue();
		requireThat(EditableFiles.isExternal(Path.of("prompts/a.md")), "projectFile").isFalse();
	}

	/**
	 * Verifies that no operation on a rooted path that is not absolute is allowed, whatever the prompt sources.
	 */
	@Test
	public void rootedTargetIsReadOnly()
	{
		// Requirement: R-I117
		EditableFiles editableFiles = new EditableFiles(Set.of(Path.of("prompts")), Set.of(), inventory(Map.of()));

		requireThat(editableFiles.limitOf(Operation.EDIT_CONTENT, RootedPath.of("/external/x.md")), "limit").
			isEqualTo(Optional.of(Limit.EXTERNAL_TARGET_READ_ONLY));
	}

	/**
	 * Verifies that the root of a path, which has no name, is a valid inventory path when it has a root.
	 */
	@Test
	public void rootIsInventoryPath()
	{
		// Requirement: R-I117
		FileInventory.requireInventoryPath(RootedPath.of("/"), "path");
	}

	/**
	 * Verifies that an inventory that records a rooted path that is not absolute has no editable path for it or for
	 * its parents, and that finding the editable paths does not fail on the root that the parents end at.
	 */
	@Test
	public void rootedKeyHasNoEditablePath()
	{
		// Requirement: R-I117
		FileInventory fork = new FileInventory(Inventories.ROOT, Map.of(RootedPath.of("/external/shared.md"),
			file("shared")));
		EditableFiles editableFiles = new EditableFiles(Set.of(Path.of("prompts")), Set.of(), fork);

		requireThat(editableFiles.editablePaths(fork), "editable").isEmpty();
	}

	/**
	 * Verifies that a candidate that changes a rooted path that is not absolute is refused as a change outside the
	 * project.
	 */
	@Test
	public void rootedChangeIsRefused()
	{
		// Requirement: R-I117
		FileInventory fork = inventory(Map.of());
		Overlay candidate = Overlay.of(fork).write(RootedPath.of("/external/x.md"), content("changed"),
			Inventories.READ_WRITE);

		try
		{
			DeliveryPlan.requireProjectChanges(candidate);
			throw new AssertionError("A change outside the project was accepted");
		}
		catch (IllegalArgumentException e)
		{
			requireThat(e.getMessage(), "message").contains("outside the project");
		}
	}
}
