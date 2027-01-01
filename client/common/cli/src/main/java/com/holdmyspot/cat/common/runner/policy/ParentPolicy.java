package com.holdmyspot.cat.common.runner.policy;

import com.holdmyspot.cat.common.HarnessExecutable;
import com.holdmyspot.cat.common.installation.NestedSessionFolders;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Stream;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

/**
 * The sandbox policy of a parent session's commands, independent of the harness that enforces it. It bounds every
 * child session that CAT starts for the parent: a child never gets an access that this policy does not give.
 * <p>
 * Where CAT cannot read all that decides which paths a harness's sandbox lets commands write, the write roots and write
 * denials hold what CAT read, and {@code writeUncertainties} says how the commands' writes may differ from them. Checks
 * that keep commands from changing what CAT trusts use the write roots as they are, except those whose names end in
 * {@code DespiteUnreadWrites}, which also refuse where the commands may write more; a child gets no write from write
 * roots that the commands may be unable to write; and a command's probe proves nothing where they may write more.
 * <p>
 * A command may write a path that lies inside a write root unless the path also lies inside a write denial. It may
 * read a path that lies inside a read re-allowance, and every other path that lies inside no read denial; a
 * re-allowance thus re-opens every read denial inside it or around it. Paths compare by the files that they reach,
 * after symbolic links and {@code ..} names resolve.
 * <p>
 * The folders of all requested sessions lie in one folder, {@code .cat/nested} below a home directory. When a
 * confining session folder lies in that folder, the policy refuses to let a file be read if the file is, holds or
 * lies inside that folder and does not lie inside the session folder, whatever the policy re-allows and whenever the
 * file was created.
 * <p>
 * A command that may write a folder that holds a symbolic link can point the link at another file. The
 * {@code requireTrusted} checks therefore refuse a path that passes such a link, even where the commands cannot write
 * the file that the path reaches now.
 *
 * @param sandboxed               {@code true} if the harness limits the commands; {@code false} if the commands are
 *                                unrestricted, in which case every other component is ignored
 * @param writeRoots              the absolute folders that the commands may write
 * @param writeDenials            the absolute paths inside the write roots that the commands may not write
 * @param readDenials             the absolute paths that the commands may not read
 * @param readReallowances        the absolute paths inside read denials that the commands may read nonetheless
 * @param hosts                   the network hosts that the commands may reach
 * @param allowLocalBinding       {@code true} if the commands may listen on local network addresses
 * @param allowLocalServices      {@code true} if the commands may reach the operating system's local services, such as
 *                                the session bus on Linux and the Keychain's service on macOS
 * @param protectedSources        the absolute files or folders, possibly inside the write roots, that the harness keeps
 *                                the commands from changing, such as its own settings files
 * @param writeUncertainties      how the paths that the commands may write can differ from {@code writeRoots} and
 *                                {@code writeDenials}; empty if CAT read all that decides them
 * @param confiningSessionFolders the absolute session folders that confine the commands' reads, as given, not resolved,
 *                                each of which a read must satisfy; empty if none does
 */
public record ParentPolicy(boolean sandboxed, List<Path> writeRoots, List<Path> writeDenials, List<Path> readDenials,
	List<Path> readReallowances, HostAccess hosts, boolean allowLocalBinding, boolean allowLocalServices,
	List<Path> protectedSources, Set<WriteUncertainty> writeUncertainties, List<Path> confiningSessionFolders)
{
	/**
	 * The policy of a parent whose commands are unrestricted.
	 */
	public static final ParentPolicy UNSANDBOXED = new ParentPolicy(false, List.of(), List.of(), List.of(), List.of(),
		HostAccess.ALL, true, true, List.of());

	/**
	 * Creates a policy.
	 *
	 * @param sandboxed               {@code true} if the harness limits the commands; {@code false} if the commands are
	 *                                unrestricted, in which case every other component is ignored
	 * @param writeRoots              the absolute folders that the commands may write
	 * @param writeDenials            the absolute paths inside the write roots that the commands may not write
	 * @param readDenials             the absolute paths that the commands may not read
	 * @param readReallowances        the absolute paths inside read denials that the commands may read nonetheless
	 * @param hosts                   the network hosts that the commands may reach
	 * @param allowLocalBinding       {@code true} if the commands may listen on local network addresses
	 * @param allowLocalServices      {@code true} if the commands may reach the operating system's local services
	 * @param protectedSources        the absolute files or folders, possibly inside the write roots, that the harness
	 *                                keeps the commands from changing, such as its own settings files
	 * @param writeUncertainties      how the paths that the commands may write can differ from {@code writeRoots} and
	 *                                {@code writeDenials}; empty if CAT read all that decides them
	 * @param confiningSessionFolders the absolute session folders that confine the commands' reads, not resolved; empty
	 *                                if none does
	 * @throws NullPointerException     if any of the arguments are null, or a collection contains null
	 * @throws IllegalArgumentException if a path is not absolute
	 */
	public ParentPolicy
	{
		writeRoots = absolutePaths(writeRoots, "writeRoots");
		writeDenials = absolutePaths(writeDenials, "writeDenials");
		readDenials = absolutePaths(readDenials, "readDenials");
		readReallowances = absolutePaths(readReallowances, "readReallowances");
		requireThat(hosts, "hosts").isNotNull();
		protectedSources = absolutePaths(protectedSources, "protectedSources");
		requireThat(writeUncertainties, "writeUncertainties").isNotNull();
		writeUncertainties = Set.copyOf(writeUncertainties);
		confiningSessionFolders = absolutePaths(confiningSessionFolders, "confiningSessionFolders");
	}

	/**
	 * Creates a policy whose commands' reads no session folder confines.
	 *
	 * @param sandboxed          {@code true} if the harness limits the commands; {@code false} if the commands are
	 *                           unrestricted, in which case every other component is ignored
	 * @param writeRoots         the absolute folders that the commands may write
	 * @param writeDenials       the absolute paths inside the write roots that the commands may not write
	 * @param readDenials        the absolute paths that the commands may not read
	 * @param readReallowances   the absolute paths inside read denials that the commands may read nonetheless
	 * @param hosts              the network hosts that the commands may reach
	 * @param allowLocalBinding  {@code true} if the commands may listen on local network addresses
	 * @param allowLocalServices {@code true} if the commands may reach the operating system's local services
	 * @param protectedSources   the absolute files or folders, possibly inside the write roots, that the harness keeps
	 *                           the commands from changing, such as its own settings files
	 * @param writeUncertainties how the paths that the commands may write can differ from {@code writeRoots} and
	 *                           {@code writeDenials}; empty if CAT read all that decides them
	 * @throws NullPointerException     if any of the arguments are null, or a collection contains null
	 * @throws IllegalArgumentException if a path is not absolute
	 */
	public ParentPolicy(boolean sandboxed, List<Path> writeRoots, List<Path> writeDenials, List<Path> readDenials,
		List<Path> readReallowances, HostAccess hosts, boolean allowLocalBinding, boolean allowLocalServices,
		List<Path> protectedSources, Set<WriteUncertainty> writeUncertainties)
	{
		this(sandboxed, writeRoots, writeDenials, readDenials, readReallowances, hosts, allowLocalBinding,
			allowLocalServices, protectedSources, writeUncertainties, List.of());
	}

	/**
	 * Creates a policy whose write roots and write denials CAT read whole.
	 *
	 * @param sandboxed          {@code true} if the harness limits the commands; {@code false} if the commands are
	 *                           unrestricted, in which case every other component is ignored
	 * @param writeRoots         the absolute folders that the commands may write
	 * @param writeDenials       the absolute paths inside the write roots that the commands may not write
	 * @param readDenials        the absolute paths that the commands may not read
	 * @param readReallowances   the absolute paths inside read denials that the commands may read nonetheless
	 * @param hosts              the network hosts that the commands may reach
	 * @param allowLocalBinding  {@code true} if the commands may listen on local network addresses
	 * @param allowLocalServices {@code true} if the commands may reach the operating system's local services
	 * @param protectedSources   the absolute files or folders, possibly inside the write roots, that the harness keeps
	 *                           the commands from changing, such as its own settings files
	 * @throws NullPointerException     if any of the arguments are null, or a list contains null
	 * @throws IllegalArgumentException if a path is not absolute
	 */
	public ParentPolicy(boolean sandboxed, List<Path> writeRoots, List<Path> writeDenials, List<Path> readDenials,
		List<Path> readReallowances, HostAccess hosts, boolean allowLocalBinding, boolean allowLocalServices,
		List<Path> protectedSources)
	{
		this(sandboxed, writeRoots, writeDenials, readDenials, readReallowances, hosts, allowLocalBinding,
			allowLocalServices, protectedSources, Set.of());
	}

	/**
	 * Creates a policy whose commands may not reach the operating system's local services.
	 *
	 * @param sandboxed         {@code true} if the harness limits the commands; {@code false} if the commands are
	 *                          unrestricted, in which case every other component is ignored
	 * @param writeRoots        the absolute folders that the commands may write
	 * @param writeDenials      the absolute paths inside the write roots that the commands may not write
	 * @param readDenials       the absolute paths that the commands may not read
	 * @param readReallowances  the absolute paths inside read denials that the commands may read nonetheless
	 * @param hosts             the network hosts that the commands may reach
	 * @param allowLocalBinding {@code true} if the commands may listen on local network addresses
	 * @param protectedSources  the absolute files or folders, possibly inside the write roots, that the harness keeps
	 *                          the commands from changing, such as its own settings files
	 * @throws NullPointerException     if any of the arguments are null, or a list contains null
	 * @throws IllegalArgumentException if a path is not absolute
	 */
	public ParentPolicy(boolean sandboxed, List<Path> writeRoots, List<Path> writeDenials, List<Path> readDenials,
		List<Path> readReallowances, HostAccess hosts, boolean allowLocalBinding, List<Path> protectedSources)
	{
		this(sandboxed, writeRoots, writeDenials, readDenials, readReallowances, hosts, allowLocalBinding, false,
			protectedSources);
	}

	/**
	 * Returns this policy with its commands' reads confined to a session's own folders.
	 *
	 * @param sessionFolders the absolute folders of the session, which replace the ones that confine this policy
	 * @return a policy that differs from this one only in the folders that confine its reads
	 * @throws NullPointerException     if {@code sessionFolders} is null or contains null
	 * @throws IllegalArgumentException if a path is not absolute
	 */
	public ParentPolicy confinedTo(List<Path> sessionFolders)
	{
		return new ParentPolicy(sandboxed, writeRoots, writeDenials, readDenials, readReallowances, hosts,
			allowLocalBinding, allowLocalServices, protectedSources, writeUncertainties, sessionFolders);
	}

	/**
	 * Checks that a list holds absolute paths, and copies it.
	 *
	 * @param paths the list
	 * @param name  the name of the list
	 * @return an unmodifiable copy of {@code paths}
	 * @throws NullPointerException     if {@code paths} is null or contains null
	 * @throws IllegalArgumentException if a path is not absolute
	 */
	static List<Path> absolutePaths(List<Path> paths, String name)
	{
		requireThat(paths, name).isNotNull();
		for (int index = 0; index < paths.size(); ++index)
		{
			Path path = paths.get(index);
			requireThat(path, name + "[" + index + "]").isNotNull();
			if (!path.isAbsolute())
				throw new IllegalArgumentException(name + " must hold absolute paths: " + path);
		}
		return List.copyOf(paths);
	}

	/**
	 * Returns the policy that gives only the accesses that both this policy and another one give. The launcher uses it
	 * to combine the policy that it read when the parent started with the one that it reads for a request, so that a
	 * change to the parent's settings during the session can narrow a child but never widen it. A reader also uses it
	 * to combine the policy without a source whose effect on the parent is uncertain with the policy that includes the
	 * source, so that the source contributes only the entries that narrow the policy.
	 *
	 * @param other the other policy of the same parent
	 * @return the combined policy, whose paths are resolved
	 * @throws NullPointerException if {@code other} is null
	 * @throws IOException          if a symbolic link in a path cannot be read, or a path follows more than 40 links
	 */
	public ParentPolicy intersect(ParentPolicy other) throws IOException
	{
		requireThat(other, "other").isNotNull();
		if (!sandboxed)
			return other.resolved();
		if (!other.sandboxed)
			return resolved();
		ParentPolicy first = resolved();
		ParentPolicy second = other.resolved();

		// Two write roots give a common write only where one lies inside the other
		Set<Path> commonWriteRoots = new LinkedHashSet<>();
		for (Path firstRoot : first.writeRoots)
		{
			for (Path secondRoot : second.writeRoots)
			{
				if (firstRoot.startsWith(secondRoot))
					commonWriteRoots.add(firstRoot);
				else if (secondRoot.startsWith(firstRoot))
					commonWriteRoots.add(secondRoot);
			}
		}
		Set<Path> commonReallowances = new LinkedHashSet<>();
		for (Path reallowance : first.readReallowances)
		{
			if (readsWhole(reallowance, second.readDenials, second.readReallowances))
				commonReallowances.add(reallowance);
		}
		for (Path reallowance : second.readReallowances)
		{
			if (readsWhole(reallowance, first.readDenials, first.readReallowances))
				commonReallowances.add(reallowance);
		}
		return new ParentPolicy(true, List.copyOf(commonWriteRoots), union(first.writeDenials, second.writeDenials),
			union(first.readDenials, second.readDenials), List.copyOf(commonReallowances),
			commonHosts(first.hosts, second.hosts), first.allowLocalBinding && second.allowLocalBinding,
			first.allowLocalServices && second.allowLocalServices, union(first.protectedSources, second.protectedSources),
			union(first.writeUncertainties, second.writeUncertainties),
			union(first.confiningSessionFolders, second.confiningSessionFolders));
	}

	/**
	 * Returns this policy with its paths resolved.
	 *
	 * @return the policy
	 * @throws IOException if a symbolic link in a path cannot be read, or a path follows more than 40 links
	 */
	private ParentPolicy resolved() throws IOException
	{
		return new ParentPolicy(sandboxed, RealPaths.resolveAll(writeRoots), RealPaths.resolveAll(writeDenials),
			RealPaths.resolveAll(readDenials), RealPaths.resolveAll(readReallowances), hosts, allowLocalBinding,
			allowLocalServices, RealPaths.resolveAll(protectedSources), writeUncertainties, confiningSessionFolders);
	}

	/**
	 * Returns this policy with the writes of its commands uncertain in further ways.
	 *
	 * @param added the further ways that the commands' writes may differ from the write roots and write denials
	 * @return the policy; a sandboxed policy with no write roots and no other limits if this one is not sandboxed,
	 *   because an unrestricted policy holds no uncertainty
	 * @throws NullPointerException if {@code added} is null or contains null
	 */
	public ParentPolicy withWriteUncertainties(Set<WriteUncertainty> added)
	{
		requireThat(added, "added").isNotNull();
		if (!sandboxed)
		{
			return new ParentPolicy(true, List.of(), List.of(), List.of(), List.of(), HostAccess.ALL, true, true,
				List.of(), added);
		}
		return new ParentPolicy(true, writeRoots, writeDenials, readDenials, readReallowances, hosts, allowLocalBinding,
			allowLocalServices, protectedSources, union(writeUncertainties, added), confiningSessionFolders);
	}

	/**
	 * Returns the paths of two lists.
	 *
	 * @param first  the first list
	 * @param second the second list
	 * @return each path once, those of {@code first} first
	 */
	private static List<Path> union(List<Path> first, List<Path> second)
	{
		Set<Path> union = new LinkedHashSet<>(first);
		union.addAll(second);
		return List.copyOf(union);
	}

	/**
	 * Returns the ways of two sets in which writes are uncertain.
	 *
	 * @param first  the first set
	 * @param second the second set
	 * @return the ways of both
	 */
	private static Set<WriteUncertainty> union(Set<WriteUncertainty> first, Set<WriteUncertainty> second)
	{
		Set<WriteUncertainty> union = EnumSet.noneOf(WriteUncertainty.class);
		union.addAll(first);
		union.addAll(second);
		return Set.copyOf(union);
	}

	/**
	 * Returns the hosts that two accesses both let the commands reach.
	 *
	 * @param first  the first access
	 * @param second the second access
	 * @return the common access
	 */
	private static HostAccess commonHosts(HostAccess first, HostAccess second)
	{
		return switch (first)
		{
			case HostAccess.NoHosts _ -> HostAccess.NONE;
			case HostAccess.AllHosts _ -> second;
			case HostAccess.ListedHosts firstListed -> switch (second)
			{
				case HostAccess.NoHosts _ -> HostAccess.NONE;
				case HostAccess.AllHosts _ -> first;
				case HostAccess.ListedHosts secondListed ->
				{
					// A pattern stays when the other access lets the commands reach every host that it matches
					Set<String> common = new LinkedHashSet<>();
					for (String pattern : firstListed.patterns())
					{
						if (second.covers(pattern))
							common.add(pattern);
					}
					for (String pattern : secondListed.patterns())
					{
						if (first.covers(pattern))
							common.add(pattern);
					}
					yield HostAccess.listed(common);
				}
			};
		};
	}

	/**
	 * Indicates whether commands may read every path inside a folder.
	 *
	 * @param folder           a resolved folder
	 * @param readDenials      the resolved paths that the commands may not read
	 * @param readReallowances the resolved paths inside read denials that the commands may read nonetheless
	 * @return {@code true} if {@code folder} lies inside a re-allowance, or no read denial lies inside it or around
	 *   it
	 */
	static boolean readsWhole(Path folder, List<Path> readDenials, List<Path> readReallowances)
	{
		if (RealPaths.isInsideAny(folder, readReallowances))
			return true;
		for (Path denial : readDenials)
		{
			if (denial.startsWith(folder) || folder.startsWith(denial))
				return false;
		}
		return true;
	}

	/**
	 * Indicates whether the parent's commands may read a file: it lies outside every read denial, or inside a
	 * re-allowance. Every file is readable when the parent is not sandboxed.
	 *
	 * @param file the absolute path of the file
	 * @return {@code true} if the parent's commands may read {@code file}
	 * @throws NullPointerException     if {@code file} is null
	 * @throws IllegalArgumentException if {@code file} is not absolute
	 * @throws IOException              if a symbolic link in a path cannot be read, or a path follows more than 40 links
	 */
	public boolean mayRead(Path file) throws IOException
	{
		return readDenial(file).isEmpty();
	}

	/**
	 * Returns the read denial that keeps the parent's commands from reading a file, so that a refusal can name the
	 * setting that the user must change.
	 *
	 * @param file the absolute path of the file
	 * @return the resolved read denial that holds {@code file}, or that {@code file} holds, when no re-allowance holds
	 *   the file; the resolved folder of all requested sessions above a confining session folder, whatever is re-allowed,
	 *   when {@code file} is, holds or lies inside that folder and does not lie inside the session folder; empty if the
	 *   parent's commands may read the file, which they always may when the parent is not sandboxed
	 * @throws NullPointerException     if {@code file} is null
	 * @throws IllegalArgumentException if {@code file} is not absolute
	 * @throws IOException              if a symbolic link in a path cannot be read, or a path follows more than 40 links
	 */
	public Optional<Path> readDenial(Path file) throws IOException
	{
		requireThat(file, "file").isNotNull();
		if (!file.isAbsolute())
			throw new IllegalArgumentException("file must be absolute: " + file);
		if (!sandboxed)
			return Optional.empty();
		Path resolved = RealPaths.resolve(file);

		// Before the re-allowances, so that none of them opens the folder of another requested session
		for (Path sessionFolder : confiningSessionFolders)
		{
			Optional<Path> openedRoot = NestedSessionFolders.findRootOpenedBy(resolved, sessionFolder);
			if (openedRoot.isPresent())
				return Optional.of(RealPaths.resolve(openedRoot.get()));
		}

		if (RealPaths.isInsideAny(resolved, RealPaths.resolveAll(readReallowances)))
			return Optional.empty();
		for (Path denial : RealPaths.resolveAll(readDenials))
		{
			if (denial.startsWith(resolved) || resolved.startsWith(denial))
				return Optional.of(denial);
		}
		return Optional.empty();
	}

	/**
	 * Returns a test of which files and folders the parent's commands are denied reading themselves: those that a read
	 * denial holds and no re-allowance holds, and those that lie in the folder of all requested sessions above a
	 * confining session folder and not in the session folder. Unlike {@link #readDenial(Path)}, a folder that only holds
	 * what is denied does not pass the test. The denials are resolved once, by this call.
	 *
	 * @return a test of a path that is absolute and reaches its file through no symbolic link, which holds for no path
	 *   when the parent is not sandboxed
	 * @throws IOException if a symbolic link in a path cannot be read, or a path follows more than 40 links
	 */
	public Predicate<Path> readCoverage() throws IOException
	{
		return readCoverage(List.of());
	}

	/**
	 * Returns a test of which files and folders the parent's commands are denied reading themselves, as
	 * {@link #readCoverage()} does, for a parent whose sandbox opens its confining session folders. The policy of such a
	 * parent can list a read denial that holds a confining session folder, and that denial does not apply inside the
	 * folder. A denial inside a session folder applies.
	 *
	 * @return a test of a path that is absolute and reaches its file through no symbolic link, which holds for no path
	 *   when the parent is not sandboxed
	 * @throws IOException if a symbolic link in a path cannot be read, or a path follows more than 40 links
	 */
	public Predicate<Path> readCoverageWithSessionFoldersOpen() throws IOException
	{
		return readCoverage(confiningSessionFolders);
	}

	/**
	 * Returns a test of which files and folders the parent's commands are denied reading themselves.
	 *
	 * @param openFolders the folders inside which a read denial that holds the folder does not apply
	 * @return the test, as {@link #readCoverage()} describes it
	 * @throws IOException if a symbolic link in a path cannot be read, or a path follows more than 40 links
	 */
	private Predicate<Path> readCoverage(List<Path> openFolders) throws IOException
	{
		if (!sandboxed)
			return _ -> false;
		List<Predicate<Path>> confinements = new ArrayList<>();
		for (Path sessionFolder : confiningSessionFolders)
		{
			Path own = RealPaths.resolve(sessionFolder);
			List<Path> roots = RealPaths.resolveAll(NestedSessionFolders.rootsAbove(sessionFolder));
			confinements.add(path -> !path.startsWith(own) && RealPaths.isInsideAny(path, roots));
		}
		List<Path> reallowed = RealPaths.resolveAll(readReallowances);
		List<Path> denied = RealPaths.resolveAll(readDenials);
		List<Path> open = RealPaths.resolveAll(openFolders);
		return path ->
		{
			// A re-allowance opens no folder of another requested session
			boolean isAnotherSessions = confinements.stream().anyMatch(confinement -> confinement.test(path));
			return isAnotherSessions || (!RealPaths.isInsideAny(path, reallowed) &&
				denied.stream().anyMatch(denial -> path.startsWith(denial) && !isOpened(path, denial, open)));
		};
	}

	/**
	 * Indicates whether a folder that the parent's sandbox opens keeps a read denial from a path.
	 *
	 * @param path   a real path
	 * @param denial a real denied path
	 * @param open   the real paths of the folders that the sandbox opens
	 * @return {@code true} if a folder of {@code open} holds {@code path} and {@code denial} holds that folder
	 */
	private static boolean isOpened(Path path, Path denial, List<Path> open)
	{
		return open.stream().anyMatch(folder -> path.startsWith(folder) && folder.startsWith(denial));
	}

	/**
	 * Indicates whether the parent's commands may write a file or folder: it lies inside a write root and outside every
	 * write denial. Every path is writable when the parent is not sandboxed.
	 *
	 * @param path the absolute path, which need not exist
	 * @return {@code true} if the parent's commands may write {@code path}
	 * @throws NullPointerException     if {@code path} is null
	 * @throws IllegalArgumentException if {@code path} is not absolute
	 * @throws IOException              if a symbolic link in a path cannot be read, or a path follows more than 40 links
	 */
	public boolean mayWrite(Path path) throws IOException
	{
		requireThat(path, "path").isNotNull();
		if (!path.isAbsolute())
			throw new IllegalArgumentException("path must be absolute: " + path);
		if (!sandboxed)
			return true;
		Path file = RealPaths.resolve(path);
		return RealPaths.isInsideAny(file, RealPaths.resolveAll(writeRoots)) &&
			!RealPaths.isInsideAny(file, RealPaths.resolveAll(writeDenials));
	}

	/**
	 * Indicates whether the parent's commands may change which file a path leads to by writing a folder that holds a
	 * symbolic link on the way to it. Whether they may write the file that the path reaches now does not matter. A
	 * folder inside one of {@link #protectedSources()} is one that they may not write, and they may write every other
	 * folder when the parent is not sandboxed.
	 *
	 * @param path the absolute path, which need not exist
	 * @return {@code true} if the commands may write a folder that holds a symbolic link on the way to {@code path}
	 * @throws NullPointerException     if {@code path} is null
	 * @throws IllegalArgumentException if {@code path} is not absolute
	 * @throws IOException              if a symbolic link in a path cannot be read, or a path follows more than 40 links
	 */
	public boolean mayRedirect(Path path) throws IOException
	{
		requireThat(path, "path").isNotNull();
		if (!path.isAbsolute())
			throw new IllegalArgumentException("path must be absolute: " + path);
		List<Path> linkFolders = RealPaths.findLinkFolders(path);
		if (!sandboxed)
			return !linkFolders.isEmpty();
		ResolvedWrites writes = resolveWrites();
		for (Path folder : linkFolders)
		{
			if (writes.mayChange(folder))
				return true;
		}
		return false;
	}

	/**
	 * Checks a trusted directory, the write grants below it and the symbolic links in it. The directory may itself be
	 * read-only even when the parent's commands can write a descendant, or can change where a link in it leads. A link
	 * whose way stays inside the directory needs no check of its own. Every other link is checked as
	 * {@link #requireTrusted(Path)} checks a path, and a folder that such a link leads to is checked as the directory
	 * is.
	 *
	 * @param directory the absolute path of the trusted directory, or of a file, which holds no grant and no link
	 * @throws NullPointerException     if {@code directory} is null
	 * @throws IllegalArgumentException if {@code directory} is relative
	 * @throws IOException              if a path cannot be resolved, or a folder of the directory cannot be listed
	 * @throws PolicyRefusal            if the parent's commands may write the directory, a descendant write root, what a
	 *                                  link in the directory leads to, or a folder that holds a symbolic link on the way
	 *                                  to any of them
	 */
	public void requireTrustedTree(Path directory) throws IOException, PolicyRefusal
	{
		requireTrustedTree(directory, false);
	}

	/**
	 * Checks a trusted directory as {@link #requireTrustedTree(Path)} does and, when the policy says that the commands
	 * may write more than its write roots and write denials, refuses a directory that lies outside the protected
	 * sources, or holds a link that leads outside them, or is reached through a symbolic link in a folder outside them.
	 *
	 * @param directory the absolute path of the trusted directory, or of a file
	 * @throws NullPointerException     if {@code directory} is null
	 * @throws IllegalArgumentException if {@code directory} is relative
	 * @throws IOException              if a path cannot be resolved, or a folder of the directory cannot be listed
	 * @throws PolicyRefusal            if {@link #requireTrustedTree(Path)} refuses the directory, or the commands may
	 *                                  write more than the policy holds and the directory, what a link in it leads to,
	 *                                  or a symbolic link on the way to either is not protected
	 */
	public void requireTrustedTreeDespiteUnreadWrites(Path directory) throws IOException, PolicyRefusal
	{
		requireTrustedTree(directory, true);
	}

	/**
	 * Checks a trusted directory, the write grants below it and the symbolic links in it.
	 *
	 * @param directory           the absolute path of the directory
	 * @param despiteUnreadWrites {@code true} to also refuse what commands that may write more than the policy holds
	 *                            could change
	 * @throws IOException   if a path cannot be resolved, or a folder of the directory cannot be listed
	 * @throws PolicyRefusal if the parent's commands may change what the directory holds
	 */
	private void requireTrustedTree(Path directory, boolean despiteUnreadWrites) throws IOException, PolicyRefusal
	{
		if (despiteUnreadWrites)
			requireTrustedDespiteUnreadWrites(directory);
		else
			requireTrusted(directory);
		if (!sandboxed)
			return;

		ResolvedWrites writes = resolveWrites();
		boolean unreadWrites = despiteUnreadWrites && writeUncertainties.contains(WriteUncertainty.MAY_WRITE_MORE);
		Set<Path> visited = new HashSet<>();
		Deque<Path> reached = new ArrayDeque<>();
		reached.add(RealPaths.resolve(directory));
		while (!reached.isEmpty())
		{
			Path folder = reached.removeFirst();
			// Links may lead to one folder by several ways, or back to a folder that was examined
			if (!visited.add(folder))
				continue;
			for (Path writable : writes.writeRoots())
			{
				if (!writable.equals(folder) && writable.startsWith(folder))
					requireUnchangeable(writable, ParentPolicy::removalFix, writes);
			}
			if (!Files.isDirectory(folder))
				continue;
			for (Path link : findLeavingLinks(folder))
			{
				requireUnchangeable(link, ParentPolicy::removalFix, writes);
				if (unreadWrites)
					requireProtected(link);
				reached.add(RealPaths.resolve(link));
			}
		}
	}

	/**
	 * Returns the symbolic links below a folder whose way to what they reach leaves the folder. A link that returns
	 * into the folder through a link outside it leaves it too.
	 *
	 * @param folder the resolved folder
	 * @return the links
	 * @throws IOException if a folder cannot be listed or a link cannot be read
	 */
	private static List<Path> findLeavingLinks(Path folder) throws IOException
	{
		try (Stream<Path> files = Files.walk(folder))
		{
			List<Path> leaving = new ArrayList<>();
			for (Path link : files.filter(Files::isSymbolicLink).toList())
			{
				boolean staysInside = RealPaths.resolve(link).startsWith(folder) &&
					RealPaths.findLinkFolders(link).stream().allMatch(holder -> holder.startsWith(folder));
				if (!staysInside)
					leaving.add(link);
			}
			return leaving;
		}
		catch (UncheckedIOException e)
		{
			throw e.getCause();
		}
	}

	/**
	 * Checks that the parent's commands cannot have changed the harness program that CAT starts: the native program,
	 * the symbolic links on the way from npm's command or shim to it and, for a harness that npm installed, every file
	 * of the package that holds it, from which the program starts its helpers. The contents of npm's launcher or shim,
	 * which CAT does not start, are not checked.
	 *
	 * @param program the harness program
	 * @throws NullPointerException if {@code program} is null
	 * @throws IOException          if a symbolic link in a path cannot be read, or a path follows more than 40 links
	 * @throws PolicyRefusal        if the parent's commands may write the program, a file of its package, or a folder
	 *                              that holds a symbolic link on the way to either or to one of the program's
	 *                              {@link HarnessExecutable#resolutionPaths()}
	 */
	public void requireTrustedProgram(HarnessExecutable program) throws IOException, PolicyRefusal
	{
		requireThat(program, "program").isNotNull();
		requireTrusted(program.program());
		requireUnchangeableResolution(program);
		if (program.packageFolder().isPresent())
			requireTrustedTree(program.packageFolder().orElseThrow());
	}

	/**
	 * Checks that the parent's commands cannot have changed the harness program that CAT starts, as
	 * {@link #requireTrustedProgram} does, and, when the policy says that the commands may write more than its write
	 * roots and write denials, refuses every program that lies outside the protected sources, whose package holds a
	 * link that leads outside them, or that is reached through a symbolic link in a folder outside them, the links from
	 * npm's command or shim included.
	 *
	 * @param program the harness program
	 * @throws NullPointerException if {@code program} is null
	 * @throws IOException          if a symbolic link in a path cannot be read, or a path follows more than 40 links
	 * @throws PolicyRefusal        if {@link #requireTrustedProgram} refuses the program, or the commands may write more
	 *                              than the policy holds and the program, or a symbolic link on the way to it, is not
	 *                              protected
	 */
	public void requireTrustedProgramDespiteUnreadWrites(HarnessExecutable program) throws IOException, PolicyRefusal
	{
		requireThat(program, "program").isNotNull();
		requireTrustedDespiteUnreadWrites(program.program());
		requireUnchangeableResolution(program);
		if (sandboxed && writeUncertainties.contains(WriteUncertainty.MAY_WRITE_MORE))
		{
			for (Path path : program.resolutionPaths())
			{
				for (Path folder : RealPaths.findLinkFolders(path))
					requireProtected(folder);
			}
		}
		if (program.packageFolder().isPresent())
			requireTrustedTreeDespiteUnreadWrites(program.packageFolder().orElseThrow());
	}

	/**
	 * Checks that the parent's commands cannot retarget a symbolic link that resolution followed to a harness program.
	 * The files that those links lead to are not checked.
	 *
	 * @param program the harness program
	 * @throws IOException   if a symbolic link in a path cannot be read, or a path follows more than 40 links
	 * @throws PolicyRefusal if the commands may write a folder that holds such a link
	 */
	private void requireUnchangeableResolution(HarnessExecutable program) throws IOException, PolicyRefusal
	{
		if (!sandboxed)
			return;
		ResolvedWrites writes = resolveWrites();
		for (Path path : program.resolutionPaths())
			requireUnchangeableLinks(path, ParentPolicy::removalFix, writes);
	}

	/**
	 * Checks that the parent's commands cannot have changed a file that CAT reads to establish the parent's policy or
	 * to exchange data with it, such as a settings file or a state folder. The file is trusted when the file that the
	 * path reaches, and each folder that holds a symbolic link on the way to it, lies outside the parent's writable
	 * paths or inside one of {@link #protectedSources()}; every file is trusted when the parent is not sandboxed.
	 *
	 * @param source the absolute path of the file or folder
	 * @throws NullPointerException     if {@code source} is null
	 * @throws IllegalArgumentException if {@code source} is not absolute
	 * @throws IOException              if a symbolic link in a path cannot be read, or a path follows more than 40 links
	 * @throws PolicyRefusal            if the parent's commands may write {@code source}, or a folder that holds a
	 *                                  symbolic link on the way to it
	 */
	public void requireTrusted(Path source) throws IOException, PolicyRefusal
	{
		requireUnchangeable(source, ParentPolicy::removalFix);
	}

	/**
	 * Checks that the parent's commands cannot have changed a file that CAT reads, for a reader that cannot tell all
	 * that they may write: as {@link #requireTrusted(Path)} does, and, when the policy says that the commands may write
	 * more than its write roots and write denials, refuses every file that lies outside the protected sources or is
	 * reached through a symbolic link in a folder outside them.
	 *
	 * @param source the absolute path of the file or folder
	 * @throws NullPointerException     if {@code source} is null
	 * @throws IllegalArgumentException if {@code source} is not absolute
	 * @throws IOException              if a symbolic link in a path cannot be read, or a path follows more than 40 links
	 * @throws PolicyRefusal            if {@link #requireTrusted(Path)} refuses {@code source}, or the commands may write
	 *                                  more than the policy holds and {@code source}, or a symbolic link on the way to
	 *                                  it, is not protected
	 */
	public void requireTrustedDespiteUnreadWrites(Path source) throws IOException, PolicyRefusal
	{
		requireTrusted(source);
		if (sandboxed && writeUncertainties.contains(WriteUncertainty.MAY_WRITE_MORE))
			requireProtected(source);
	}

	/**
	 * Checks that a file, and each symbolic link on the way to it, lies inside a protected source, which commands that
	 * may write more than the policy holds cannot change either.
	 *
	 * @param source the absolute path of the file or folder
	 * @throws IOException   if a symbolic link in a path cannot be read, or a path follows more than 40 links
	 * @throws PolicyRefusal if the file or a link is not protected
	 */
	private void requireProtected(Path source) throws IOException, PolicyRefusal
	{
		List<Path> sources = new ArrayList<>(List.of(source));
		sources.addAll(RealPaths.findLinkFolders(source));
		for (Path path : sources)
		{
			if (!isProtected(path))
			{
				throw new PolicyRefusal("CAT cannot read all of what the session's sandbox lets its commands write, so " +
					"they may change what CAT reads in " + path, "Start the session with sandbox settings and options " +
					"that CAT knows, then start a new session", path);
			}
		}
	}

	/**
	 * Checks that the parent's commands cannot have changed a file that CAT reads, as {@link #requireTrusted(Path)}
	 * does, but refuses with a fix of the caller's choosing.
	 *
	 * @param source the absolute path of the file or folder
	 * @param fix    what the user does to fix the refusal, as one or more sentences without the last one's final period
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code source} is not absolute or {@code fix} is blank
	 * @throws IOException              if a symbolic link in a path cannot be read, or a path follows more than 40
	 *                                  links
	 * @throws PolicyRefusal            if the parent's commands may write {@code source}, or a folder that holds a
	 *                                  symbolic link on the way to it
	 */
	public void requireTrusted(Path source, String fix) throws IOException, PolicyRefusal
	{
		requireUnchangeable(source, _ -> fix);
	}

	/**
	 * Checks that the parent's commands cannot change or replace a file that another process reads outside the parent's
	 * sandbox: as {@link #requireTrusted(Path, String)} does and, when the policy says that the commands may write more
	 * than its write roots and write denials, refusing a file that is not protected as
	 * {@link #requireTrustedDespiteUnreadWrites(Path)} does. It also refuses a file when the commands may write a folder
	 * above the file, above what its path reaches or above a symbolic link on the way to it: they could move that
	 * folder's entry away and put another file in the file's place, even where a write denial covers the file itself. The
	 * file need not exist.
	 * <p>
	 * A sandboxed policy also refuses a file on a share or a device, whose files the policy's paths do not cover: one
	 * whose path, what that path reaches, or a folder that holds a symbolic link on the way to it starts with two
	 * separators. That refusal has no {@link PolicyRefusal#source()} and a fix of its own.
	 *
	 * @param file the absolute path of the file
	 * @param fix  what the user does to fix the refusal of a file that the commands may change or replace, as one or more
	 *             sentences without the last one's final period
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code file} is not absolute or {@code fix} is blank
	 * @throws IOException              if a symbolic link in a path cannot be read, or a path follows more than 40
	 *                                  links
	 * @throws PolicyRefusal            if the parent's commands may change or replace the file, or a sandboxed policy
	 *                                  refuses it as one on a share or a device
	 */
	public void requireTrustedWithParents(Path file, String fix) throws IOException, PolicyRefusal
	{
		requireThat(file, "file").isNotNull();
		requireThat(fix, "fix").isNotBlank();
		// Ahead of the write checks: a path of a share matches no write root by its text, so they would pass it
		if (sandboxed)
			CommandPaths.requireNoTwoSeparators(file.toString(), "CAT reads " + file);
		requireTrusted(file, fix);
		if (!sandboxed)
			return;
		if (writeUncertainties.contains(WriteUncertainty.MAY_WRITE_MORE))
			requireProtected(file);

		ResolvedWrites writes = resolveWrites();
		Set<Path> reached = new LinkedHashSet<>(List.of(file, RealPaths.resolve(file)));
		reached.addAll(RealPaths.findLinkFolders(file));
		for (Path path : reached)
		{
			CommandPaths.requireNoTwoSeparators(path.toString(), "CAT reads " + file + " through " + path);
			for (Path folder = path.getParent(); folder != null; folder = folder.getParent())
			{
				if (writes.mayChange(folder))
				{
					throw new PolicyRefusal("the session's sandbox lets its commands write " + folder + ", so they could " +
						"move " + file + " or a folder that holds it, and put another file in its place", fix, folder);
				}
			}
		}
	}

	/**
	 * Checks that the parent's commands cannot change what a path leads to: neither the file that it reaches nor, by
	 * writing the folder that holds it, a symbolic link on the way to that file.
	 *
	 * @param source the absolute path of the file or folder
	 * @param fixFor returns what the user does to fix a refusal, given the path that the commands may write
	 * @throws NullPointerException     if {@code source} is null
	 * @throws IllegalArgumentException if {@code source} is not absolute
	 * @throws IOException              if a symbolic link in a path cannot be read, or a path follows more than 40 links
	 * @throws PolicyRefusal            if the commands may change what {@code source} leads to
	 */
	private void requireUnchangeable(Path source, Function<Path, String> fixFor) throws IOException, PolicyRefusal
	{
		requireThat(source, "source").isNotNull();
		if (!source.isAbsolute())
			throw new IllegalArgumentException("source must be absolute: " + source);
		if (sandboxed)
			requireUnchangeable(source, fixFor, resolveWrites());
	}

	/**
	 * Checks that a sandboxed parent's commands cannot change what a path leads to.
	 *
	 * @param source the absolute path of the file or folder
	 * @param fixFor returns what the user does to fix a refusal, given the path that the commands may write
	 * @param writes the policy's paths that decide which files the commands may change
	 * @throws IOException   if a symbolic link in a path cannot be read, or a path follows more than 40 links
	 * @throws PolicyRefusal if the commands may change what {@code source} leads to
	 */
	private void requireUnchangeable(Path source, Function<Path, String> fixFor, ResolvedWrites writes)
		throws IOException, PolicyRefusal
	{
		if (writes.mayChange(source))
		{
			throw new PolicyRefusal("the session's sandbox lets its commands write " + source + ", so they could " +
				"change what CAT reads there", fixFor.apply(source), source);
		}
		requireUnchangeableLinks(source, fixFor, writes);
	}

	/**
	 * Checks that a sandboxed parent's commands cannot write a folder that holds a symbolic link on the way to a path.
	 *
	 * @param source the absolute path of the file or folder
	 * @param fixFor returns what the user does to fix a refusal, given the path that the commands may write
	 * @param writes the policy's paths that decide which files the commands may change
	 * @throws IOException   if a symbolic link in a path cannot be read, or a path follows more than 40 links
	 * @throws PolicyRefusal if the commands may write such a folder
	 */
	private void requireUnchangeableLinks(Path source, Function<Path, String> fixFor, ResolvedWrites writes)
		throws IOException, PolicyRefusal
	{
		for (Path folder : RealPaths.findLinkFolders(source))
		{
			if (writes.mayChange(folder))
			{
				throw new PolicyRefusal("the session's sandbox lets its commands write " + folder + ", which holds a " +
					"symbolic link on the way to " + source + ", so they could change which file that path leads to",
					fixFor.apply(folder), folder);
			}
		}
	}

	/**
	 * Returns the fix that keeps the parent's commands from writing a path.
	 *
	 * @param writable the path that the commands may write
	 * @return what the user does, without the final period
	 */
	private static String removalFix(Path writable)
	{
		return "Remove " + writable + " from the paths that the session's sandbox lets its commands write, then start " +
			"a new session";
	}

	/**
	 * Resolves the paths that decide which files the commands may change.
	 *
	 * @return the resolved paths
	 * @throws IOException if a symbolic link in a path cannot be read, or a path follows more than 40 links
	 */
	private ResolvedWrites resolveWrites() throws IOException
	{
		return new ResolvedWrites(RealPaths.resolveAll(writeRoots), RealPaths.resolveAll(writeDenials),
			RealPaths.resolveAll(protectedSources));
	}

	/**
	 * Indicates whether the file that a path reaches lies inside, or is, one of the protected sources.
	 *
	 * @param path the absolute path
	 * @return {@code true} if the harness keeps the commands from changing that file
	 * @throws IOException if a symbolic link in a path cannot be read, or a path follows more than 40 links
	 */
	private boolean isProtected(Path path) throws IOException
	{
		return RealPaths.isInsideAny(RealPaths.resolve(path), RealPaths.resolveAll(protectedSources));
	}

	/**
	 * The resolved paths that decide which files a sandboxed parent's commands may change, so that a check of many
	 * paths resolves them once.
	 *
	 * @param writeRoots       the folders that the commands may write
	 * @param writeDenials     the paths inside the write roots that the commands may not write
	 * @param protectedSources the paths that the harness keeps the commands from changing
	 */
	private record ResolvedWrites(List<Path> writeRoots, List<Path> writeDenials, List<Path> protectedSources)
	{
		/**
		 * Indicates whether the commands may change a file or folder: they may write it, and the harness does not protect
		 * it.
		 *
		 * @param path the absolute path
		 * @return {@code true} if the commands may change {@code path}
		 * @throws IOException if a symbolic link in a path cannot be read, or a path follows more than 40 links
		 */
		private boolean mayChange(Path path) throws IOException
		{
			Path file = RealPaths.resolve(path);
			return RealPaths.isInsideAny(file, writeRoots) && !RealPaths.isInsideAny(file, writeDenials) &&
				!RealPaths.isInsideAny(file, protectedSources);
		}
	}
}
