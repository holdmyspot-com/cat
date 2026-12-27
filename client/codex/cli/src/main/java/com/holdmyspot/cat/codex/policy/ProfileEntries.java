package com.holdmyspot.cat.codex.policy;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.codex.policy.PermissionEntry.Access;
import com.holdmyspot.cat.common.runner.policy.HostAccess;
import com.holdmyspot.cat.common.runner.policy.WriteUncertainty;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * Collects the file system entries of one {@link CodexSandbox}, together with what a reader cannot read of the
 * profile or record that holds them.
 * <p>
 * <b>Thread Safety:</b> This class is not thread-safe.
 */
final class ProfileEntries
{
	private final List<PermissionEntry> entries = new ArrayList<>();
	/**
	 * How the folders that the commands may write can differ from the {@code write} entries, because of what the reader
	 * cannot read.
	 */
	private final Set<WriteUncertainty> uncertainties = EnumSet.noneOf(WriteUncertainty.class);
	/**
	 * Indicates whether the profile has a {@code deny} entry whose path the reader cannot read. That path could be any
	 * path, so the sandbox lets the commands read nothing.
	 */
	private boolean unreadableDenial;
	/**
	 * Indicates whether the reader cannot read the path of one of the folders that the profile calls its workspace
	 * roots.
	 */
	private boolean unreadableWorkspaceRoot;
	/**
	 * Creates an empty set of entries.
	 */
	ProfileEntries()
	{
	}

	/**
	 * Adds an entry.
	 *
	 * @param path   the absolute path that the entry governs
	 * @param access what the commands may do with the path
	 * @throws NullPointerException     if any argument is null
	 * @throws IllegalArgumentException if {@code path} is relative
	 */
	void add(Path path, Access access)
	{
		entries.add(new PermissionEntry(path, access));
	}

	/**
	 * Records an entry whose path the reader cannot read, which could be any path.
	 * <p>
	 * A {@code deny} entry lets the commands read nothing. A {@code deny} or {@code read} entry may keep the commands
	 * from writing a folder that another entry grants. A {@code write} entry may let them write a folder that no other
	 * entry grants.
	 *
	 * @param access the access of the entry
	 * @throws NullPointerException if {@code access} is null
	 */
	void addUnreadablePath(Access access)
	{
		requireThat(access, "access").isNotNull();
		switch (access)
		{
			case DENY ->
			{
				unreadableDenial = true;
				uncertainties.add(WriteUncertainty.MAY_WRITE_LESS);
			}
			case READ -> uncertainties.add(WriteUncertainty.MAY_WRITE_LESS);
			case WRITE -> uncertainties.add(WriteUncertainty.MAY_WRITE_MORE);
		}
	}

	/**
	 * Records that the folders that the commands may write can differ from the {@code write} entries.
	 *
	 * @param uncertainty how they can differ
	 * @throws NullPointerException if {@code uncertainty} is null
	 */
	void addUncertainty(WriteUncertainty uncertainty)
	{
		requireThat(uncertainty, "uncertainty").isNotNull();
		uncertainties.add(uncertainty);
	}

	/**
	 * Records a workspace root whose path the reader cannot read.
	 */
	void addUnreadableWorkspaceRoot()
	{
		unreadableWorkspaceRoot = true;
	}

	/**
	 * Records an entry that names a path below each workspace root. Where the reader cannot read a workspace root, the
	 * entry is also one whose path it cannot read.
	 *
	 * @param access the access of the entry
	 * @throws NullPointerException if {@code access} is null
	 */
	void addWorkspaceRootEntry(Access access)
	{
		if (unreadableWorkspaceRoot)
			addUnreadablePath(access);
	}

	/**
	 * Returns the sandbox of the entries.
	 *
	 * @param hosts             the hosts that the commands may reach
	 * @param allowLocalBinding {@code true} if the commands may listen on local network addresses
	 * @return the sandbox
	 * @throws NullPointerException if {@code hosts} is null
	 */
	CodexSandbox toSandbox(HostAccess hosts, boolean allowLocalBinding)
	{
		return new CodexSandbox(true, entries, hosts, allowLocalBinding, unreadableDenial, uncertainties);
	}
}
