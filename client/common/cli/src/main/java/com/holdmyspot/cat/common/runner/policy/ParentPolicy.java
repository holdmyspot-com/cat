package com.holdmyspot.cat.common.runner.policy;

import com.holdmyspot.cat.common.HarnessExecutable;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

/**
 * The sandbox policy of a parent session's commands, independent of the harness that enforces it. It bounds every
 * child session that CAT starts for the parent: a child never gets an access that this policy does not give.
 * <p>
 * Where CAT cannot read all that decides which paths a harness's sandbox lets commands write, the write roots and write
 * denials hold what CAT read, and {@code writeUncertainties} says how the commands' writes may differ from them. Checks
 * that keep commands from changing what CAT trusts use the write roots as they are, except
 * {@link #requireTrustedDespiteUnreadWrites(Path)}, which also refuses where the commands may write more; a child gets
 * no write from write roots that the commands may be unable to write; and a command's probe proves nothing where they
 * may write more.
 * <p>
 * A command may write a path that lies inside a write root unless the path also lies inside a write denial. It may
 * read a path that lies inside a read re-allowance, and every other path that lies inside no read denial; a
 * re-allowance thus re-opens every read denial inside it or around it. Paths compare by the files that they reach,
 * after symbolic links and {@code ..} names resolve.
 * <p>
 * A command that may write a folder that holds a symbolic link can point the link at another file. The
 * {@code requireTrusted} checks therefore refuse a path that passes such a link, even where the commands cannot write
 * the file that the path reaches now.
 *
 * @param sandboxed         {@code true} if the harness limits the commands; {@code false} if the commands are
 *                          unrestricted, in which case every other component is ignored
 * @param writeRoots        the absolute folders that the commands may write
 * @param writeDenials      the absolute paths inside the write roots that the commands may not write
 * @param readDenials       the absolute paths that the commands may not read
 * @param readReallowances  the absolute paths inside read denials that the commands may read nonetheless
 * @param hosts             the network hosts that the commands may reach
 * @param allowLocalBinding  {@code true} if the commands may listen on local network addresses
 * @param allowLocalServices {@code true} if the commands may reach the operating system's local services, such as the
 *                           session bus on Linux and the Keychain's service on macOS
 * @param protectedSources   the absolute files or folders, possibly inside the write roots, that the harness keeps
 *                           the commands from changing, such as its own settings files
 * @param writeUncertainties how the paths that the commands may write can differ from {@code writeRoots} and
 *                           {@code writeDenials}; empty if CAT read all that decides them
 */
public record ParentPolicy(boolean sandboxed, List<Path> writeRoots, List<Path> writeDenials, List<Path> readDenials,
	List<Path> readReallowances, HostAccess hosts, boolean allowLocalBinding, boolean allowLocalServices,
	List<Path> protectedSources, Set<WriteUncertainty> writeUncertainties)
{
	/**
	 * The policy of a parent whose commands are unrestricted.
	 */
	public static final ParentPolicy UNSANDBOXED = new ParentPolicy(false, List.of(), List.of(), List.of(), List.of(),
		HostAccess.ALL, true, true, List.of());

	/**
	 * Creates a policy.
	 *
	 * @param sandboxed         {@code true} if the harness limits the commands; {@code false} if the commands are
	 *                          unrestricted, in which case every other component is ignored
	 * @param writeRoots        the absolute folders that the commands may write
	 * @param writeDenials      the absolute paths inside the write roots that the commands may not write
	 * @param readDenials       the absolute paths that the commands may not read
	 * @param readReallowances  the absolute paths inside read denials that the commands may read nonetheless
	 * @param hosts             the network hosts that the commands may reach
	 * @param allowLocalBinding  {@code true} if the commands may listen on local network addresses
	 * @param allowLocalServices {@code true} if the commands may reach the operating system's local services
	 * @param protectedSources   the absolute files or folders, possibly inside the write roots, that the harness keeps
	 *                           the commands from changing, such as its own settings files
	 * @param writeUncertainties how the paths that the commands may write can differ from {@code writeRoots} and
	 *                           {@code writeDenials}; empty if CAT read all that decides them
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
			union(first.writeUncertainties, second.writeUncertainties));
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
			allowLocalServices, RealPaths.resolveAll(protectedSources), writeUncertainties);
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
			allowLocalServices, protectedSources, union(writeUncertainties, added));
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
	 *   the file; empty if the parent's commands may read the file, which they always may when the parent is not
	 *   sandboxed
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
	 * Checks both a trusted directory and write grants below it. The directory may itself be read-only even when
	 * the parent's commands can write a descendant.
	 *
	 * @param directory the absolute path of the trusted directory
	 * @throws NullPointerException     if {@code directory} is null
	 * @throws IllegalArgumentException if {@code directory} is relative
	 * @throws IOException              if a path cannot be resolved
	 * @throws PolicyRefusal            if the parent's commands may write the directory, a descendant write root, or a
	 *                                  folder that holds a symbolic link on the way to the directory
	 */
	public void requireTrustedTree(Path directory) throws IOException, PolicyRefusal
	{
		requireTrusted(directory);
		if (!sandboxed)
			return;
		Path root = RealPaths.resolve(directory);
		for (Path writable : RealPaths.resolveAll(writeRoots))
			if (!writable.equals(root) && writable.startsWith(root))
				requireTrusted(writable);
	}

	/**
	 * Checks that the parent's commands cannot have changed the harness program that CAT starts: the native program
	 * and, for a harness that npm installed, every file of the package that holds it, from which the program starts
	 * its helpers. npm's launcher, which CAT does not start, is not checked.
	 *
	 * @param program the harness program
	 * @throws NullPointerException if {@code program} is null
	 * @throws IOException          if a symbolic link in a path cannot be read, or a path follows more than 40 links
	 * @throws PolicyRefusal        if the parent's commands may write the program, a file of its package, or a folder
	 *                              that holds a symbolic link on the way to either
	 */
	public void requireTrustedProgram(HarnessExecutable program) throws IOException, PolicyRefusal
	{
		requireThat(program, "program").isNotNull();
		requireTrusted(program.program());
		if (program.packageFolder().isPresent())
			requireTrustedTree(program.packageFolder().orElseThrow());
	}

	/**
	 * Checks that the parent's commands cannot have changed the harness program that CAT starts, as
	 * {@link #requireTrustedProgram} does, and, when the policy says that the commands may write more than its write
	 * roots and write denials, refuses every program that lies outside the protected sources or is reached through a
	 * symbolic link in a folder outside them.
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
		requireTrustedProgram(program);
		requireTrustedDespiteUnreadWrites(program.program());
		if (program.packageFolder().isPresent())
			requireTrustedDespiteUnreadWrites(program.packageFolder().orElseThrow());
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
		if (!sandboxed || !writeUncertainties.contains(WriteUncertainty.MAY_WRITE_MORE))
			return;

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
		if (!sandboxed)
			return;

		if (mayChange(source))
		{
			throw new PolicyRefusal("the session's sandbox lets its commands write " + source + ", so they could " +
				"change what CAT reads there", fixFor.apply(source), source);
		}
		for (Path folder : RealPaths.findLinkFolders(source))
		{
			if (mayChange(folder))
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
	 * Indicates whether a sandboxed parent's commands may change a file or folder: they may write it, and the harness
	 * does not protect it.
	 *
	 * @param path the absolute path
	 * @return {@code true} if the commands may change {@code path}
	 * @throws IOException if a symbolic link in a path cannot be read, or a path follows more than 40 links
	 */
	private boolean mayChange(Path path) throws IOException
	{
		return mayWrite(path) && !isProtected(path);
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
}
