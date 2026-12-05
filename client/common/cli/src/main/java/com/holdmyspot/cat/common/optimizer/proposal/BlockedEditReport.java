package com.holdmyspot.cat.common.optimizer.proposal;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.PortablePaths;
import com.holdmyspot.cat.common.optimizer.inventory.EditableFiles;
import com.holdmyspot.cat.common.optimizer.inventory.FileInventory;
import com.holdmyspot.cat.common.optimizer.inventory.Limit;
import com.holdmyspot.cat.common.optimizer.inventory.Operation;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * The blocked edits of a contract author's proposal with the resolved target and the limit that CAT's inventory
 * gives each one. A blocked edit names only its path: the inventory decides where the path's symbolic links lead and
 * why the campaign may not edit the file there, and a path that the project does not hold, whose links form a cycle
 * or that the campaign optimizes blocks confirmation.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 */
public final class BlockedEditReport
{
	/**
	 * The report of a proposal that lists no blocked edit.
	 */
	public static final BlockedEditReport NONE = new BlockedEditReport(List.of(), List.of());
	private final List<Entry> entries;
	private final List<String> refusals;

	/**
	 * Creates a report.
	 *
	 * @param entries the blocked edits that the inventory confirms, in the order that the proposal lists them
	 * @param refusals the reasons why a blocked edit blocks confirmation
	 */
	private BlockedEditReport(List<Entry> entries, List<String> refusals)
	{
		this.entries = List.copyOf(entries);
		this.refusals = List.copyOf(refusals);
	}

	/**
	 * Reports the blocked edits of a proposal.
	 *
	 * @param edits the blocked edits
	 * @param inventory the fork's inventory
	 * @param editableFiles the editable files that decide each file's limit
	 * @return the report
	 * @throws NullPointerException if any of the arguments are null
	 */
	public static BlockedEditReport of(List<BlockedEditFinding> edits, FileInventory inventory,
		EditableFiles editableFiles)
	{
		requireThat(edits, "edits").isNotNull();
		requireThat(inventory, "inventory").isNotNull();
		requireThat(editableFiles, "editableFiles").isNotNull();
		List<Entry> entries = new ArrayList<>();
		List<String> refusals = new ArrayList<>();
		for (BlockedEditFinding edit : edits)
		{
			String path = "`" + PortablePaths.text(edit.path()) + "`";
			if (!inventory.holds(edit.path()))
			{
				refusals.add("The project no longer holds the file " + path + " of a blocked edit.");
				continue;
			}
			Optional<Path> target = inventory.resolve(edit.path());
			if (target.isEmpty())
			{
				refusals.add("The symbolic links of " + path + " form a cycle.");
				continue;
			}
			Optional<Limit> limit = editableFiles.limitOf(Operation.EDIT_CONTENT, target.get());
			if (limit.isEmpty())
			{
				refusals.add("The blocked edit at " + path + " changes a prompt source that the campaign " +
					"optimizes, so the campaign can make it.");
				continue;
			}
			entries.add(new Entry(edit, target.get(), limit.get()));
		}
		if (refusals.isEmpty())
			return new BlockedEditReport(entries, refusals);
		List<String> reasons = new ArrayList<>(refusals);
		reasons.add("Run `request-changes` with feedback that corrects the blocked edits.");
		return new BlockedEditReport(entries, List.of(String.join(" ", reasons)));
	}

	/**
	 * Returns the blocked edits that the inventory confirms.
	 *
	 * @return the blocked edits, in the order that the proposal lists them
	 */
	public List<Entry> entries()
	{
		return entries;
	}

	/**
	 * Indicates whether a confirmed blocked edit is a resolution of a conflict.
	 *
	 * @param conflict the 1-based position of the conflict in the proposal's conflicts
	 * @param resolution the 1-based position of the resolution in the conflict's resolutions
	 * @return {@code true} if the inventory confirms a blocked edit that is that resolution
	 */
	public boolean isResolution(int conflict, int resolution)
	{
		return entries.stream().map(entry -> entry.finding().resolves()).
			anyMatch(resolves -> resolves != null && resolves.conflict() == conflict &&
				resolves.resolution() == resolution);
	}

	/**
	 * Returns the reasons why a blocked edit blocks confirmation.
	 *
	 * @return at most one reason, which lists every blocked edit that the inventory contradicts; empty if it
	 *   contradicts none
	 */
	public List<String> refusals()
	{
		return refusals;
	}

	@Override
	public String toString()
	{
		return "BlockedEditReport" + entries;
	}

	/**
	 * One blocked edit with what CAT's inventory says about its file.
	 *
	 * @param finding the contract author's blocked edit
	 * @param target the file's path after symbolic links are resolved: relative to the project for a file inside it,
	 *   absolute for an external file
	 * @param limit why the campaign may not edit the file
	 */
	public record Entry(BlockedEditFinding finding, Path target, Limit limit)
	{
		/**
		 * Creates an entry.
		 *
		 * @param finding the contract author's blocked edit
		 * @param target the file's resolved path
		 * @param limit why the campaign may not edit the file
		 * @throws NullPointerException if any of the arguments are null
		 */
		public Entry
		{
			requireThat(finding, "finding").isNotNull();
			requireThat(target, "target").isNotNull();
			requireThat(limit, "limit").isNotNull();
		}
	}
}
