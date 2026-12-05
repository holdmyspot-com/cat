package com.holdmyspot.cat.common.optimizer.proposal;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.inventory.FileInventory;

import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * An edit that would meet requirements or resolve a conflict, as the contract author found it, and that CAT cannot
 * make because it changes a file that the campaign may not edit. The user makes such an edit outside CAT. CAT supplies
 * the file's resolved target and the limit that forbids the edit from its inventory, in {@link BlockedEditReport}.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 *
 * @param requirementIds the identifiers of the requirements that the edit would meet, or whose conflict it resolves
 * @param resolves the resolution of a conflict that the edit is, or {@code null} if the edit resolves no conflict
 * @param path the path at which the edit is needed, as the project spells it, which may be a symbolic link: relative
 *   to the project directory, or absolute for an external file
 * @param edit non-blank text that states the change to make
 */
public record BlockedEditFinding(List<String> requirementIds, ConflictResolution resolves, Path path, String edit)
{
	/**
	 * Creates a blocked edit.
	 *
	 * @param requirementIds the identifiers of the requirements that the edit would meet, or whose conflict it
	 *   resolves
	 * @param resolves the resolution of a conflict that the edit is, or {@code null} if the edit resolves no conflict
	 * @param path the path at which the edit is needed: relative to the project directory, or absolute for an external
	 *   file
	 * @param edit non-blank text that states the change to make
	 * @throws NullPointerException if any argument other than {@code resolves} is null, or {@code requirementIds}
	 *   contains null
	 * @throws IllegalArgumentException if {@code requirementIds} is empty or holds a blank or duplicate identifier
	 * @throws IllegalArgumentException if {@code path} is empty, not normalized or has a leading {@code ..}
	 * @throws IllegalArgumentException if {@code edit} is blank
	 */
	public BlockedEditFinding
	{
		requirementIds = List.copyOf(requirementIds);
		requireThat(requirementIds, "requirementIds").isNotEmpty();
		Set<String> distinct = new HashSet<>();
		for (String id : requirementIds)
		{
			requireThat(id, "requirementId").isNotBlank();
			requireThat(distinct.add(id), "distinct").isTrue();
		}
		FileInventory.requireInventoryPath(path, "path");
		requireThat(edit, "edit").isNotBlank();
	}

	/**
	 * The resolution of a conflict that a blocked edit is.
	 *
	 * @param conflict the 1-based position of the conflict in the proposal's conflicts
	 * @param resolution the 1-based position of the resolution in the conflict's resolutions
	 */
	public record ConflictResolution(int conflict, int resolution)
	{
		/**
		 * Creates a reference to a resolution.
		 *
		 * @param conflict the 1-based position of the conflict in the proposal's conflicts
		 * @param resolution the 1-based position of the resolution in the conflict's resolutions
		 * @throws IllegalArgumentException if {@code conflict} or {@code resolution} are less than 1
		 */
		public ConflictResolution
		{
			requireThat(conflict, "conflict").isGreaterThanOrEqualTo(1);
			requireThat(resolution, "resolution").isGreaterThanOrEqualTo(1);
		}
	}
}
