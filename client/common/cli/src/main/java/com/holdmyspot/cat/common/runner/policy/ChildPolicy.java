package com.holdmyspot.cat.common.runner.policy;

import com.holdmyspot.cat.common.installation.NestedSessionFolders;

import java.io.IOException;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

/**
 * The sandbox policy that a child session's harness enforces on the child's commands: its needs, which its parent's
 * policy allows. Its paths are resolved as {@link ParentPolicy} describes, and the commands may write, read and
 * reach what {@link ParentPolicy} describes for the same components.
 * <p>
 * The child gets the same type of sandbox as its parent: none when the parent has none, in which case the other
 * components say what the child's harness is configured to allow but no sandbox enforces them, and otherwise its
 * harness's sandbox, in the implementation that {@code sandboxSelection} names where the harness has more than one on
 * the platform.
 *
 * @param sandboxed               {@code true} if the child's commands run in its harness's sandbox, {@code false} if
 *                                they run without one, as its parent's do
 * @param writeRoots              the folders that the commands may write; the first is the child's session folder
 * @param writeDenials            the paths inside the write roots that the commands may not write
 * @param readDenials             the paths that the commands may not read
 * @param readReallowances        the paths inside read denials that the commands may read nonetheless
 * @param hosts                   the network hosts that the commands may reach, as host names or literal IP addresses
 * @param allowLocalBinding       {@code true} if the commands may listen on local network addresses
 * @param sandboxSelection        the parent's settings that select which of its harness's sandbox implementations runs
 *                                the commands, by dotted setting name, which the child's harness applies as they are;
 *                                empty if the parent's harness has a single sandbox on the platform, or selects none,
 *                                and always empty when the child has no sandbox
 * @param parentReadDenials       the paths that the parent's own policy denies reading, which {@code readDenials} holds
 *                                together with the denials that the child's launch sets itself; the parent's commands
 *                                may read what lies outside them, so a file that holds the child's credential must lie
 *                                outside them, whatever the launch denies; each is also one of {@code readDenials}
 * @param parentReadReallowances  the paths inside the parent's read denials that the parent's own policy lets it read,
 *                                before the child's launch narrowed them into {@code readReallowances}; the child's
 *                                launch sets denials that its parent does not, and {@code readReallowances} leaves out
 *                                a re-allowance that would re-open one of them, which the parent's commands may still
 *                                read
 * @param parentWrites            what the commands of the sandboxed sessions above this one may write, one entry for
 *                                each reading of their policies; empty if no session above this one has a sandbox
 * @param confiningSessionFolders the absolute session folders that confine the child's reads, not resolved: the child's
 *                                own, or those that confine its parent, as {@link #intersect} says; empty if none does
 */
public record ChildPolicy(boolean sandboxed, List<Path> writeRoots, List<Path> writeDenials, List<Path> readDenials,
	List<Path> readReallowances, Set<String> hosts, boolean allowLocalBinding, Map<String, String> sandboxSelection,
	List<Path> parentReadDenials, List<Path> parentReadReallowances, List<ParentWrites> parentWrites,
	List<Path> confiningSessionFolders)
{
	/**
	 * Creates a policy.
	 *
	 * @param sandboxed               {@code true} if the child's commands run in its harness's sandbox
	 * @param writeRoots              the folders that the commands may write; the first is the child's session folder
	 * @param writeDenials            the paths inside the write roots that the commands may not write
	 * @param readDenials             the paths that the commands may not read
	 * @param readReallowances        the paths inside read denials that the commands may read nonetheless
	 * @param hosts                   the network hosts that the commands may reach, as host names or literal IP addresses
	 * @param allowLocalBinding       {@code true} if the commands may listen on local network addresses
	 * @param sandboxSelection        the parent's settings that select its harness's sandbox implementation
	 * @param parentReadDenials       the paths that the parent's own policy denies reading, as the record's description
	 *                                says
	 * @param parentReadReallowances  the paths that the parent's own policy lets it read inside its read denials, as the
	 *                                record's description says
	 * @param parentWrites            what the commands of the sandboxed sessions above this one may write
	 * @param confiningSessionFolders the absolute session folders that confine the child's reads, not resolved; empty if
	 *                                none does
	 * @throws NullPointerException     if any of the arguments are null, or a collection contains null
	 * @throws IllegalArgumentException if a path is not absolute, {@code writeRoots} is empty, a policy without a
	 *                                  sandbox has a selection, or a parent read denial is not a read denial
	 */
	public ChildPolicy
	{
		writeRoots = ParentPolicy.absolutePaths(writeRoots, "writeRoots");
		requireThat(writeRoots, "writeRoots").isNotEmpty();
		writeDenials = ParentPolicy.absolutePaths(writeDenials, "writeDenials");
		readDenials = ParentPolicy.absolutePaths(readDenials, "readDenials");
		readReallowances = ParentPolicy.absolutePaths(readReallowances, "readReallowances");
		parentReadDenials = ParentPolicy.absolutePaths(parentReadDenials, "parentReadDenials");
		parentReadReallowances = ParentPolicy.absolutePaths(parentReadReallowances, "parentReadReallowances");
		for (Path denial : parentReadDenials)
		{
			if (!readDenials.contains(denial))
			{
				throw new IllegalArgumentException("parentReadDenials must be read denials, but " + denial +
					" is not one of readDenials");
			}
		}
		requireThat(hosts, "hosts").isNotNull();
		hosts = Set.copyOf(hosts);
		requireThat(sandboxSelection, "sandboxSelection").isNotNull();
		sandboxSelection = Map.copyOf(sandboxSelection);
		if (!sandboxed)
			requireThat(sandboxSelection, "sandboxSelection").isEmpty();
		requireThat(parentWrites, "parentWrites").isNotNull();
		parentWrites = List.copyOf(parentWrites);
		confiningSessionFolders = ParentPolicy.absolutePaths(confiningSessionFolders, "confiningSessionFolders");
	}

	/**
	 * Creates a policy whose commands' reads no session folder confines.
	 *
	 * @param sandboxed              {@code true} if the child's commands run in its harness's sandbox
	 * @param writeRoots             the folders that the commands may write; the first is the child's session folder
	 * @param writeDenials           the paths inside the write roots that the commands may not write
	 * @param readDenials            the paths that the commands may not read
	 * @param readReallowances       the paths inside read denials that the commands may read nonetheless
	 * @param hosts                  the network hosts that the commands may reach, as host names or literal IP addresses
	 * @param allowLocalBinding      {@code true} if the commands may listen on local network addresses
	 * @param sandboxSelection       the parent's settings that select its harness's sandbox implementation
	 * @param parentReadDenials      the paths that the parent's own policy denies reading
	 * @param parentReadReallowances the paths that the parent's own policy lets it read inside its read denials
	 * @param parentWrites           what the commands of the sandboxed sessions above this one may write
	 * @throws NullPointerException     if any of the arguments are null, or a collection contains null
	 * @throws IllegalArgumentException if a path is not absolute, {@code writeRoots} is empty, a policy without a
	 *                                  sandbox has a selection, or a parent read denial is not a read denial
	 */
	public ChildPolicy(boolean sandboxed, List<Path> writeRoots, List<Path> writeDenials, List<Path> readDenials,
		List<Path> readReallowances, Set<String> hosts, boolean allowLocalBinding, Map<String, String> sandboxSelection,
		List<Path> parentReadDenials, List<Path> parentReadReallowances, List<ParentWrites> parentWrites)
	{
		this(sandboxed, writeRoots, writeDenials, readDenials, readReallowances, hosts, allowLocalBinding,
			sandboxSelection, parentReadDenials, parentReadReallowances, parentWrites, List.of());
	}

	/**
	 * Creates a policy that records no writes of the sessions above its session.
	 *
	 * @param sandboxed              {@code true} if the child's commands run in its harness's sandbox
	 * @param writeRoots             the folders that the commands may write; the first is the child's session folder
	 * @param writeDenials           the paths inside the write roots that the commands may not write
	 * @param readDenials            the paths that the commands may not read
	 * @param readReallowances       the paths inside read denials that the commands may read nonetheless
	 * @param hosts                  the network hosts that the commands may reach, as host names or literal IP addresses
	 * @param allowLocalBinding      {@code true} if the commands may listen on local network addresses
	 * @param sandboxSelection       the parent's settings that select its harness's sandbox implementation
	 * @param parentReadDenials      the paths that the parent's own policy denies reading
	 * @param parentReadReallowances the paths that the parent's own policy lets it read inside its read denials
	 * @throws NullPointerException     if any of the arguments are null, or a collection contains null
	 * @throws IllegalArgumentException if a path is not absolute, {@code writeRoots} is empty, a policy without a
	 *                                  sandbox has a selection, or a parent read denial is not a read denial
	 */
	public ChildPolicy(boolean sandboxed, List<Path> writeRoots, List<Path> writeDenials, List<Path> readDenials,
		List<Path> readReallowances, Set<String> hosts, boolean allowLocalBinding, Map<String, String> sandboxSelection,
		List<Path> parentReadDenials, List<Path> parentReadReallowances)
	{
		this(sandboxed, writeRoots, writeDenials, readDenials, readReallowances, hosts, allowLocalBinding,
			sandboxSelection, parentReadDenials, parentReadReallowances, List.of());
	}

	/**
	 * Creates a sandboxed policy that selects no implementation, and whose read denials all come from the parent's own
	 * policy.
	 *
	 * @param writeRoots        the folders that the commands may write; the first is the child's session folder
	 * @param writeDenials      the paths inside the write roots that the commands may not write
	 * @param readDenials       the paths that the commands may not read
	 * @param readReallowances  the paths inside read denials that the commands may read nonetheless
	 * @param hosts             the network hosts that the commands may reach, as host names or literal IP addresses
	 * @param allowLocalBinding {@code true} if the commands may listen on local network addresses
	 * @throws NullPointerException     if any of the arguments are null, or a collection contains null
	 * @throws IllegalArgumentException if a path is not absolute, or {@code writeRoots} is empty
	 */
	public ChildPolicy(List<Path> writeRoots, List<Path> writeDenials, List<Path> readDenials,
		List<Path> readReallowances, Set<String> hosts, boolean allowLocalBinding)
	{
		this(true, writeRoots, writeDenials, readDenials, readReallowances, hosts, allowLocalBinding, Map.of(),
			readDenials, readReallowances);
	}

	/**
	 * Returns this policy for a child whose parent has no sandbox, so that the child's commands run without one too.
	 *
	 * @return a policy with the same components, no sandbox and no selection
	 */
	public ChildPolicy unsandboxed()
	{
		if (!sandboxed)
			return this;
		return new ChildPolicy(false, writeRoots, writeDenials, readDenials, readReallowances, hosts,
			allowLocalBinding, Map.of(), parentReadDenials, parentReadReallowances, parentWrites);
	}

	/**
	 * Returns this policy with the parent's settings that select its harness's sandbox implementation.
	 *
	 * @param selection the settings, by dotted setting name
	 * @return a policy that differs from this one only in its selection
	 * @throws NullPointerException  if {@code selection} is null
	 * @throws IllegalStateException if this policy has no sandbox and {@code selection} is not empty
	 */
	public ChildPolicy withSandboxSelection(Map<String, String> selection)
	{
		requireThat(selection, "selection").isNotNull();
		if (!sandboxed && !selection.isEmpty())
			throw new IllegalStateException("A policy without a sandbox selects no sandbox implementation");
		return new ChildPolicy(sandboxed, writeRoots, writeDenials, readDenials, readReallowances, hosts,
			allowLocalBinding, selection, parentReadDenials, parentReadReallowances, parentWrites,
			confiningSessionFolders);
	}

	/**
	 * Returns this policy with its commands' reads confined to the child session's own folders.
	 *
	 * @param sessionFolders the absolute folders of the session, which replace the ones that confine this policy
	 * @return a policy that differs from this one only in the folders that confine its reads
	 * @throws NullPointerException     if {@code sessionFolders} is null or contains null
	 * @throws IllegalArgumentException if a path is not absolute
	 */
	public ChildPolicy confinedTo(List<Path> sessionFolders)
	{
		return new ChildPolicy(sandboxed, writeRoots, writeDenials, readDenials, readReallowances, hosts,
			allowLocalBinding, sandboxSelection, parentReadDenials, parentReadReallowances, parentWrites,
			sessionFolders);
	}

	/**
	 * Returns this policy with what the commands of the sandboxed sessions above this one may write.
	 *
	 * @param writes the writes, one entry for each reading of a policy
	 * @return a policy that differs from this one only in its parent writes
	 * @throws NullPointerException if {@code writes} is null or contains null
	 */
	public ChildPolicy withParentWrites(List<ParentWrites> writes)
	{
		return new ChildPolicy(sandboxed, writeRoots, writeDenials, readDenials, readReallowances, hosts,
			allowLocalBinding, sandboxSelection, parentReadDenials, parentReadReallowances, writes,
			confiningSessionFolders);
	}

	/**
	 * Returns this policy as the policy of the session that a launch bounded by another policy starts: with that
	 * policy's type of sandbox, the implementation that it selects and its parent writes.
	 *
	 * @param bound the policy that bounds the launch
	 * @return the session's policy
	 * @throws NullPointerException if {@code bound} is null
	 */
	public ChildPolicy inheriting(ChildPolicy bound)
	{
		requireThat(bound, "bound").isNotNull();
		ChildPolicy session;
		if (bound.sandboxed())
			session = withSandboxSelection(bound.sandboxSelection());
		else
			session = unsandboxed();
		return session.withParentWrites(bound.parentWrites());
	}

	/**
	 * Returns the policy that bounds a session which this policy's session requests: this policy, whose parent writes
	 * also record what this session's commands may write, so that the requested session's launch trusts no program
	 * that they could have replaced.
	 *
	 * @return the policy, which is this one if this policy has no sandbox
	 */
	public ChildPolicy boundForRequestedSession()
	{
		if (!sandboxed)
			return this;
		List<ParentWrites> writes = new ArrayList<>(parentWrites);
		writes.add(new ParentWrites(writeRoots, writeDenials, List.of(), Set.of()));
		return withParentWrites(writes);
	}

	/**
	 * Checks that the commands of no session above this policy's session can have changed a program that CAT runs
	 * outside this session's sandbox. Every program passes when no session above has a sandbox. Otherwise a relative
	 * path is refused, since the folder that the program is run from decides which file it names.
	 *
	 * @param program the program's path
	 * @throws NullPointerException if {@code program} is null
	 * @throws IOException          if a symbolic link in a path cannot be read, or a path follows more than 40 links
	 * @throws PolicyRefusal        if those commands may have changed the program
	 */
	public void requireParentCannotChange(Path program) throws IOException, PolicyRefusal
	{
		requireThat(program, "program").isNotNull();
		if (parentWrites.isEmpty())
			return;
		String refused = "CAT will not run " + program + " outside the sandbox, because ";
		if (!program.isAbsolute())
		{
			throw new PolicyRefusal(refused + "it is a relative path, so the folder that it is run from decides which " +
				"file it names", "Put the folder that holds it on PATH by its absolute path, or name it by its absolute " +
				"path in the setting that names it, then start a new session");
		}
		for (ParentWrites writes : parentWrites)
		{
			try
			{
				writes.requireUnchangeable(program);
			}
			catch (PolicyRefusal e)
			{
				throw e.withReason(refused + e.reason());
			}
		}
	}

	/**
	 * Returns this policy for a child whose harness's sandbox implementation cannot deny reads, so the commands may
	 * read every path that this policy denies.
	 *
	 * @return a policy without read denials and read reallowances, which are only meaningful inside a denial, that is
	 *   otherwise the same as this one
	 */
	public ChildPolicy withoutReadDenials()
	{
		return new ChildPolicy(sandboxed, writeRoots, writeDenials, List.of(), List.of(), hosts, allowLocalBinding,
			sandboxSelection, List.of(), List.of(), parentWrites, confiningSessionFolders);
	}

	/**
	 * Returns the policy of a child: its needs, which its parent's policy must allow. The child's session folder is
	 * always allowed. Read denials only narrow the child's reads, so the parent's are added to the child's, and the
	 * policy records which of them are the parent's. A child of a confined parent is confined too: to its own session
	 * folder where that lies in the folder of all requested sessions, and to the parent's confining folders otherwise.
	 *
	 * @param parent the parent's policy
	 * @param needs  the child's needs
	 * @return the child's policy, whose paths are resolved
	 * @throws NullPointerException        if any of the arguments are null
	 * @throws MissingPermissionsException if the parent is sandboxed and does not allow a write outside the child's
	 *                                     session folder, or a host, that the child needs
	 * @throws IOException                 if a symbolic link in a path cannot be read, or a path follows more than 40
	 *                                     links
	 */
	public static ChildPolicy intersect(ParentPolicy parent, ChildNeeds needs) throws IOException
	{
		requireThat(parent, "parent").isNotNull();
		requireThat(needs, "needs").isNotNull();
		Path sessionFolder = RealPaths.resolve(needs.sessionFolder());
		List<Path> extraWrites = RealPaths.resolveAll(needs.extraWrites());
		List<Path> childReadDenials = RealPaths.resolveAll(needs.readDenials());
		Set<Path> writeRoots = new LinkedHashSet<>();
		writeRoots.add(sessionFolder);
		if (!parent.sandboxed())
		{
			writeRoots.addAll(extraWrites);
			return new ChildPolicy(true, List.copyOf(writeRoots), List.of(), childReadDenials, List.of(), needs.hosts(),
				anyNeedsLocalBinding(needs.hosts()), Map.of(), List.of(), List.of());
		}

		// A root that the parent may be unable to write does not show that the child may write it
		List<Path> parentWriteRoots = List.of();
		if (!parent.writeUncertainties().contains(WriteUncertainty.MAY_WRITE_LESS))
			parentWriteRoots = RealPaths.resolveAll(parent.writeRoots());
		List<Path> parentWriteDenials = RealPaths.resolveAll(parent.writeDenials());
		List<Path> missingWrites = new ArrayList<>();
		Map<Path, Path> deniedWrites = new LinkedHashMap<>();
		for (Path write : extraWrites)
		{
			if (write.startsWith(sessionFolder))
				writeRoots.add(write);
			else if (!RealPaths.isInsideAny(write, parentWriteRoots))
				missingWrites.add(write);
			else
			{
				Path denial = deniedBy(write, parentWriteDenials);
				if (denial == null)
					writeRoots.add(write);
				else
					deniedWrites.put(write, denial);
			}
		}
		List<Path> writeDenials = new ArrayList<>();
		for (Path denial : parentWriteDenials)
		{
			if (RealPaths.isInsideAny(denial, writeRoots))
				writeDenials.add(denial);
		}

		List<Path> parentReadDenials = RealPaths.resolveAll(parent.readDenials());
		Set<Path> readDenials = new LinkedHashSet<>(parentReadDenials);
		readDenials.addAll(childReadDenials);
		// A parent re-allowance would re-open the child's own denials inside it or around it
		List<Path> parentReadReallowances = RealPaths.resolveAll(parent.readReallowances());
		List<Path> readReallowances = findReallowancesClearOf(parentReadReallowances, childReadDenials);

		Set<String> missingHosts = new TreeSet<>();
		for (String host : needs.hosts())
		{
			if (!parent.hosts().allows(host))
				missingHosts.add(host);
		}
		if (!missingWrites.isEmpty() || !deniedWrites.isEmpty() || !missingHosts.isEmpty())
			throw new MissingPermissionsException(missingWrites, deniedWrites, missingHosts);
		Set<String> hosts = needs.hosts();
		return new ChildPolicy(true, List.copyOf(writeRoots), writeDenials, List.copyOf(readDenials), readReallowances,
			hosts, parent.allowLocalBinding() && anyNeedsLocalBinding(hosts), Map.of(), parentReadDenials,
			parentReadReallowances).confinedTo(childConfinement(parent, needs.sessionFolder().toAbsolutePath()));
	}

	/**
	 * Returns the read re-allowances that neither hold a read denial of a list nor lie inside one, so that none of them
	 * re-opens what the list denies.
	 *
	 * @param reallowances the resolved read re-allowances
	 * @param denials      the resolved read denials
	 * @return the re-allowances that hold none of {@code denials} and lie inside none of them
	 */
	private static List<Path> findReallowancesClearOf(List<Path> reallowances, List<Path> denials)
	{
		List<Path> clear = new ArrayList<>();
		for (Path reallowance : reallowances)
		{
			if (ParentPolicy.readsWhole(reallowance, denials, List.of()))
				clear.add(reallowance);
		}
		return clear;
	}

	/**
	 * Returns the folders that confine the reads of the child of a sandboxed parent: the child's own session folder where
	 * the parent is confined and the child's folder lies in the folder of all requested sessions, and the parent's
	 * folders otherwise.
	 *
	 * @param parent        the parent's sandboxed policy
	 * @param sessionFolder the child's absolute session folder
	 * @return the folders, empty if the parent is not confined
	 * @throws IOException if a symbolic link in the path cannot be read, or the path follows more than 40 links
	 */
	private static List<Path> childConfinement(ParentPolicy parent, Path sessionFolder) throws IOException
	{
		if (parent.confiningSessionFolders().isEmpty() || NestedSessionFolders.rootsAbove(sessionFolder).isEmpty())
			return parent.confiningSessionFolders();
		return List.of(sessionFolder);
	}

	/**
	 * Returns this policy with each read denial that holds one of the paths replaced by the denial of everything else
	 * in it, so that the commands may read those paths while they stay denied the rest of what the denial held. The
	 * policy's write roots inside such a denial stay out of the replacement, as the commands may write them, and a
	 * file or folder that is created later beside the paths is not denied.
	 * <p>
	 * A session that another session requests needs this: its requester's policy denies the folder that holds all of
	 * the requester's requested sessions, and the session's own responses folder lies inside it.
	 *
	 * @param readable the paths that the commands must be able to read
	 * @return a policy that differs from this one only in its read denials and its parent's read denials
	 * @throws NullPointerException if {@code readable} is null
	 * @throws IOException          if a symbolic link in a path cannot be read, a path follows more than 40 links, or
	 *                              a folder of a denial cannot be listed
	 */
	public ChildPolicy leavingReadable(List<Path> readable) throws IOException
	{
		requireThat(readable, "readable").isNotNull();
		List<Path> resolved = RealPaths.resolveAll(readable);
		return new ChildPolicy(sandboxed, writeRoots, writeDenials, carve(readDenials, resolved), readReallowances,
			hosts, allowLocalBinding, sandboxSelection, carve(parentReadDenials, resolved), parentReadReallowances,
			parentWrites, confiningSessionFolders);
	}

	/**
	 * Returns some read denials with each one that holds one of the paths replaced by the denial of everything else in
	 * it, as {@link #leavingReadable(List)} describes.
	 *
	 * @param denials  the read denials
	 * @param readable the resolved paths that the commands must be able to read
	 * @return the denials after the replacement
	 * @throws IOException if a folder of a denial cannot be listed
	 */
	private List<Path> carve(List<Path> denials, List<Path> readable) throws IOException
	{
		Set<Path> carved = new LinkedHashSet<>();
		for (Path denial : denials)
		{
			List<Path> inside = new ArrayList<>();
			for (Path path : readable)
			{
				if (path.startsWith(denial) && !path.equals(denial))
					inside.add(path);
			}
			if (inside.isEmpty())
			{
				carved.add(denial);
				continue;
			}
			for (Path root : writeRoots)
			{
				if (root.startsWith(denial))
					inside.add(root);
			}
			carveAround(denial, inside, carved);
		}
		return List.copyOf(carved);
	}

	/**
	 * Adds each entry of a folder that is not one of the paths and does not hold one, descending into each entry that
	 * holds one.
	 *
	 * @param folder the folder that holds a path
	 * @param paths  the paths that stay readable
	 * @param denied the denials to which the entries are added
	 * @throws IOException if the folder cannot be listed
	 */
	private static void carveAround(Path folder, List<Path> paths, Set<Path> denied) throws IOException
	{
		List<Path> entries;
		try (Stream<Path> listing = Files.list(folder))
		{
			entries = listing.sorted().toList();
		}
		for (Path entry : entries)
		{
			if (paths.contains(entry))
				continue;
			boolean holdsPath = false;
			for (Path path : paths)
			{
				if (path.startsWith(entry))
				{
					holdsPath = true;
					break;
				}
			}
			if (holdsPath && Files.isDirectory(entry, LinkOption.NOFOLLOW_LINKS))
				carveAround(entry, paths, denied);
			else
				denied.add(entry);
		}
	}

	/**
	 * Returns the first of some resolved paths that contains a resolved path.
	 *
	 * @param path    a resolved path
	 * @param folders resolved paths
	 * @return the first of {@code folders} that is {@code path} or lies above it, or {@code null} if there is none
	 */
	private static Path deniedBy(Path path, List<Path> folders)
	{
		for (Path folder : folders)
		{
			if (path.startsWith(folder))
				return folder;
		}
		return null;
	}

	/**
	 * Returns this policy with some paths that its session's harness already keeps from the session's commands added to
	 * its write denials, so that the policy reports the paths that the commands cannot write. A path that lies outside
	 * the write roots is already unwritable and is left out.
	 *
	 * @param paths the absolute paths that the commands may not write
	 * @return a policy that differs from this one only in its write denials, or this policy if no path lies inside a
	 *         write root
	 * @throws NullPointerException     if {@code paths} is null or contains null
	 * @throws IllegalArgumentException if a path is not absolute
	 * @throws IOException              if a symbolic link in a path cannot be read, or a path follows more than 40
	 *                                  links
	 */
	public ChildPolicy denyingWrites(List<Path> paths) throws IOException
	{
		List<Path> resolved = RealPaths.resolveAll(ParentPolicy.absolutePaths(paths, "paths"));
		Set<Path> denials = new LinkedHashSet<>(writeDenials);
		for (Path path : resolved)
		{
			if (RealPaths.isInsideAny(path, writeRoots))
				denials.add(path);
		}
		if (denials.size() == writeDenials.size())
			return this;
		return new ChildPolicy(sandboxed, writeRoots, List.copyOf(denials), readDenials, readReallowances, hosts,
			allowLocalBinding, sandboxSelection, parentReadDenials, parentReadReallowances, parentWrites,
			confiningSessionFolders);
	}

	/**
	 * Returns this policy with some paths that its session's launch keeps from the session's commands added to its read
	 * denials, so that the policy reports those paths as unreadable. A read re-allowance that holds one of the paths, or
	 * lies inside one, is left out, because the policy would report the path as readable through it. The parent's read
	 * denials and re-allowances stay as they are.
	 *
	 * @param paths the absolute paths that the commands may not read
	 * @return a policy that differs from this one only in its read denials and read re-allowances
	 * @throws NullPointerException     if {@code paths} is null or contains null
	 * @throws IllegalArgumentException if a path is not absolute
	 * @throws IOException              if a symbolic link in a path cannot be read, or a path follows more than 40
	 *                                  links
	 */
	public ChildPolicy denyingReads(List<Path> paths) throws IOException
	{
		List<Path> added = RealPaths.resolveAll(ParentPolicy.absolutePaths(paths, "paths"));
		Set<Path> denials = new LinkedHashSet<>(readDenials);
		denials.addAll(added);
		return new ChildPolicy(sandboxed, writeRoots, writeDenials, List.copyOf(denials),
			findReallowancesClearOf(readReallowances, added), hosts, allowLocalBinding, sandboxSelection,
			parentReadDenials, parentReadReallowances, parentWrites, confiningSessionFolders);
	}

	/**
	 * Refuses a requested session whose commands may write a folder that holds the folders of all requested sessions, or
	 * a folder among them outside its own, since they could then write other sessions' folders. Does nothing unless
	 * {@code sessionFolder} lies in a requested session's folder. A session whose parent has no sandbox is not limited,
	 * so its caller does not call this method.
	 *
	 * @param sessionFolder the session's own folder
	 * @throws NullPointerException    if {@code sessionFolder} is null
	 * @throws SessionRefusedException if a write root is, holds or lies inside the folder of all requested sessions
	 *                                 above {@code sessionFolder}, unless it is or lies inside {@code sessionFolder}
	 * @throws IOException             if a symbolic link in a path cannot be read, or a path follows more than 40 links
	 */
	public void requireNoWriteHoldingNestedRoot(Path sessionFolder) throws IOException
	{
		requireThat(sessionFolder, "sessionFolder").isNotNull();
		Path ownFolder = sessionFolder.toAbsolutePath();
		for (Path write : writeRoots)
		{
			Optional<Path> openedRoot = NestedSessionFolders.findRootOpenedBy(write, ownFolder);
			if (openedRoot.isEmpty())
				continue;
			Path root = openedRoot.get();
			String relation = "lies in ";
			if (RealPaths.resolve(root).startsWith(write))
				relation = "holds ";
			throw new SessionRefusedException("The session's commands may write " + write + ", which " + relation + root +
				", where requested sessions keep their folders, so CAT does not start the session. Give the session only " +
				"writes outside that folder that do not hold it.");
		}
	}

	/**
	 * Returns this policy as the policy of a parent, so that a session that the child requests in turn gets nothing
	 * that this policy does not give: {@link #intersect(ParentPolicy, ChildNeeds) intersecting} the requested
	 * session's needs with it refuses a need that this policy does not allow.
	 *
	 * @return a sandboxed parent policy with exactly this policy's accesses, which protects no source of its own, or
	 *         {@link ParentPolicy#UNSANDBOXED} if this policy has no sandbox
	 */
	public ParentPolicy asParentPolicy()
	{
		if (!sandboxed)
			return ParentPolicy.UNSANDBOXED;
		return asParentPolicy(readDenials, readReallowances);
	}

	/**
	 * Returns this policy as the policy of a sandboxed parent whose reads differ from this policy's.
	 *
	 * @param deniedReads    the paths that the parent's commands may not read
	 * @param reallowedReads the paths inside the denials that the parent's commands may read nonetheless
	 * @return a sandboxed parent policy with this policy's other accesses
	 */
	private ParentPolicy asParentPolicy(List<Path> deniedReads, List<Path> reallowedReads)
	{
		HostAccess access;
		if (hosts.isEmpty())
			access = HostAccess.NONE;
		else
			access = HostAccess.listed(hosts);
		return new ParentPolicy(true, writeRoots, writeDenials, deniedReads, reallowedReads, access,
			allowLocalBinding, List.of()).confinedTo(confiningSessionFolders);
	}

	/**
	 * Returns the read denial of the child's parent that keeps the parent's commands from reading a file, so that a
	 * refusal can name the parent's setting. A denial that the child's launch sets itself is not the parent's and is
	 * never returned.
	 *
	 * @param file the absolute path of the file
	 * @return the parent's resolved read denial that holds {@code file}, or that {@code file} holds, when no
	 *   re-allowance holds the file; for a path outside the folders that confine the child's reads, the folder of all
	 *   requested sessions, as {@link ParentPolicy#readDenial(Path)} says; empty if the parent's commands may read the
	 *   file, which they always may when the child has no sandbox
	 * @throws NullPointerException     if {@code file} is null
	 * @throws IllegalArgumentException if {@code file} is not absolute
	 * @throws IOException              if a symbolic link in a path cannot be read, or a path follows more than 40 links
	 */
	public Optional<Path> parentReadDenial(Path file) throws IOException
	{
		requireThat(file, "file").isNotNull();
		if (!sandboxed)
			return Optional.empty();
		return asParentPolicy(parentReadDenials, parentReadReallowances).readDenial(file);
	}

	/**
	 * Indicates whether a command reaches a host only if it may bind local addresses: {@code localhost}, or a literal
	 * loopback, private (site-local or IPv6 unique local, {@code fc00::/7}), link-local or unspecified address. Codex's
	 * managed network proxy blocks every such host unless the commands may bind local addresses, even when its domain
	 * list allows the host. No host is looked up, so a host name that resolves to such an address does not count.
	 *
	 * @param host a host name or literal IP address, the latter for IPv6 optionally in brackets
	 * @return {@code true} if reaching {@code host} needs local binding
	 * @throws NullPointerException if {@code host} is null
	 */
	public static boolean needsLocalBinding(String host)
	{
		requireThat(host, "host").isNotNull();
		if (host.equalsIgnoreCase("localhost"))
			return true;
		String literal = host;
		if (literal.startsWith("[") && literal.endsWith("]"))
			literal = literal.substring(1, literal.length() - 1);
		InetAddress address;
		try
		{
			address = InetAddress.ofLiteral(literal);
		}
		catch (IllegalArgumentException _)
		{
			// A host name rather than a literal address
			return false;
		}
		if (address.isLoopbackAddress() || address.isSiteLocalAddress() || address.isLinkLocalAddress() ||
			address.isAnyLocalAddress())
		{
			return true;
		}
		// InetAddress counts only the deprecated fec0::/10 as site-local, but fc00::/7 holds IPv6's private addresses
		return address instanceof Inet6Address && (address.getAddress()[0] & 0xFE) == 0xFC;
	}

	/**
	 * Indicates whether one of some hosts {@link #needsLocalBinding(String) needs local binding}.
	 *
	 * @param hosts host names or literal IP addresses
	 * @return {@code true} if reaching one of {@code hosts} needs local binding
	 */
	private static boolean anyNeedsLocalBinding(Set<String> hosts)
	{
		for (String host : hosts)
		{
			if (needsLocalBinding(host))
				return true;
		}
		return false;
	}
}
