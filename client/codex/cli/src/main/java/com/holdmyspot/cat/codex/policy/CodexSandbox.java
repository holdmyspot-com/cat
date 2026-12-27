package com.holdmyspot.cat.codex.policy;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.codex.installer.CodexReleaseFacts;
import com.holdmyspot.cat.codex.policy.PermissionEntry.Access;
import com.holdmyspot.cat.common.facts.FactSelection;
import com.holdmyspot.cat.common.runner.policy.HostAccess;
import com.holdmyspot.cat.common.runner.policy.ParentPolicy;
import com.holdmyspot.cat.common.runner.policy.WriteUncertainty;
import java.io.IOException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Set;

/**
 * A Codex session's sandbox, as Codex resolves it from a permissions profile: file system entries and network access.
 *
 * @param sandboxed          {@code false} if Codex runs the commands without a sandbox
 * @param entries            the file system entries
 * @param hosts              the hosts that the commands may reach
 * @param allowLocalBinding  {@code true} if the commands may listen on local network addresses
 * @param deniesEveryRead    {@code true} if the commands may read nothing, whatever the entries grant
 * @param writeUncertainties how the folders that the commands may write can differ from the {@code write} entries
 */
public record CodexSandbox(boolean sandboxed, List<PermissionEntry> entries, HostAccess hosts,
	boolean allowLocalBinding, boolean deniesEveryRead, Set<WriteUncertainty> writeUncertainties)
{
	/**
	 * A session without a sandbox.
	 */
	public static final CodexSandbox UNSANDBOXED = new CodexSandbox(false, List.of(), HostAccess.ALL, true);

	/**
	 * Creates a sandbox.
	 *
	 * @param sandboxed          {@code false} if Codex runs the commands without a sandbox
	 * @param entries            the file system entries
	 * @param hosts              the hosts that the commands may reach
	 * @param allowLocalBinding  {@code true} if the commands may listen on local network addresses
	 * @param deniesEveryRead    {@code true} if the commands may read nothing, whatever the entries grant
	 * @param writeUncertainties how the folders that the commands may write can differ from the {@code write} entries
	 * @throws NullPointerException if any argument is null, or a collection contains null
	 */
	public CodexSandbox
	{
		entries = List.copyOf(entries);
		requireThat(hosts, "hosts").isNotNull();
		writeUncertainties = Set.copyOf(writeUncertainties);
	}

	/**
	 * Creates a sandbox whose entries say what the commands may read and write.
	 *
	 * @param sandboxed         {@code false} if Codex runs the commands without a sandbox
	 * @param entries           the file system entries
	 * @param hosts             the hosts that the commands may reach
	 * @param allowLocalBinding {@code true} if the commands may listen on local network addresses
	 * @throws NullPointerException if any argument is null, or {@code entries} contains null
	 */
	public CodexSandbox(boolean sandboxed, List<PermissionEntry> entries, HostAccess hosts, boolean allowLocalBinding)
	{
		this(sandboxed, entries, hosts, allowLocalBinding, false, Set.of());
	}

	/**
	 * Returns the policy in CAT's terms. Where Codex's rules cannot be expressed exactly, the policy is narrower.
	 * <p>
	 * The commands may reach the operating system's local services, such as the session bus, only when their network
	 * access is full: Codex's Linux sandbox denies the socket connection under a restricted network, and its macOS
	 * profile denies the Keychain's service without network access.
	 * <p>
	 * The most specific entry decides a path, and of two entries for the same path {@code deny} wins over
	 * {@code write}, and {@code write} over {@code read}. A path that no entry covers can be neither read nor written.
	 * The policy also denies writes to the folders that the sandbox of the session's release protects inside each
	 * writable root, so that commands cannot change the checkout's history or agents' project configuration. A sandbox
	 * that denies every read denies the file system's roots and re-allows no path. The policy carries the sandbox's
	 * write uncertainties.
	 *
	 * @param selection the facts to read the session by
	 * @return the policy
	 * @throws NullPointerException if {@code selection} is null
	 * @throws IOException          if a symbolic link in a path cannot be read
	 */
	public ParentPolicy toParentPolicy(FactSelection selection) throws IOException
	{
		requireThat(selection, "selection").isNotNull();
		if (!sandboxed)
			return ParentPolicy.UNSANDBOXED;
		Map<Path, Access> accessByPath = new LinkedHashMap<>();
		for (PermissionEntry entry : entries)
			accessByPath.merge(realPath(entry.path()), entry.access(), Access::winner);

		List<Path> writeRoots = new ArrayList<>();
		Set<Path> writeDenials = new LinkedHashSet<>();
		Set<Path> readDenials = new LinkedHashSet<>();
		boolean rootReadable = false;
		for (Entry<Path, Access> entry : accessByPath.entrySet())
		{
			Path path = entry.getKey();
			switch (entry.getValue())
			{
				case WRITE ->
				{
					writeRoots.add(path);
					for (String name : selection.values(CodexReleaseFacts.FOLDER_WRITE_DENIALS))
						writeDenials.add(path.resolve(name));
				}
				case DENY -> readDenials.add(path);
				case READ ->
				{
					// Only the entries inside a write root and outside every denial matter
				}
			}
			if (entry.getValue() != Access.DENY && path.getNameCount() == 0)
				rootReadable = true;
		}
		if (!rootReadable || deniesEveryRead)
		{
			for (Path root : FileSystems.getDefault().getRootDirectories())
				readDenials.add(root);
		}
		for (Path root : writeRoots)
		{
			for (Entry<Path, Access> entry : accessByPath.entrySet())
			{
				Path path = entry.getKey();
				if (entry.getValue() != Access.WRITE && path.startsWith(root) && !path.equals(root))
					writeDenials.add(path);
			}
		}
		List<Path> readReallowances = new ArrayList<>();
		for (Entry<Path, Access> entry : accessByPath.entrySet())
		{
			Path path = entry.getKey();
			boolean readableInsideDenial = entry.getValue() != Access.DENY && isStrictlyInsideAny(path, readDenials);
			if (readableInsideDenial && !deniesEveryRead && !holdsDenial(path, accessByPath))
				readReallowances.add(path);
		}
		return new ParentPolicy(true, writeRoots, List.copyOf(writeDenials), List.copyOf(readDenials),
			readReallowances, hosts, allowLocalBinding, hosts instanceof HostAccess.AllHosts, List.of(),
			writeUncertainties);
	}

	/**
	 * Indicates whether a path lies strictly inside one of some folders.
	 *
	 * @param path    the path
	 * @param folders the folders
	 * @return {@code true} if {@code path} lies below one of {@code folders}
	 */
	private static boolean isStrictlyInsideAny(Path path, Set<Path> folders)
	{
		for (Path folder : folders)
		{
			if (path.startsWith(folder) && !path.equals(folder))
				return true;
		}
		return false;
	}

	/**
	 * Indicates whether a {@code deny} entry lies below a path. A re-allowance of the path would re-open it.
	 *
	 * @param path         the path
	 * @param accessByPath the access of each entry's path
	 * @return {@code true} if a {@code deny} entry lies below {@code path}
	 */
	private static boolean holdsDenial(Path path, Map<Path, Access> accessByPath)
	{
		for (Entry<Path, Access> entry : accessByPath.entrySet())
		{
			if (entry.getValue() == Access.DENY && entry.getKey().startsWith(path) && !entry.getKey().equals(path))
				return true;
		}
		return false;
	}

	/**
	 * Returns the real path of the nearest existing ancestor of a path, followed by the rest of the path's names, so
	 * that two entries that reach the same file through different links compare equal.
	 *
	 * @param path an absolute path
	 * @return the resolved path
	 * @throws IOException if a symbolic link cannot be read
	 */
	private static Path realPath(Path path) throws IOException
	{
		Path normalized = path.normalize();
		Path existing = normalized;
		while (existing != null && !Files.exists(existing, LinkOption.NOFOLLOW_LINKS))
			existing = existing.getParent();
		if (existing == null || !Files.exists(existing))
			return normalized;
		return existing.toRealPath().resolve(existing.relativize(normalized)).normalize();
	}
}
