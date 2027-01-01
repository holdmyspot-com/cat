package com.holdmyspot.cat.common.runner;

import static java.nio.charset.StandardCharsets.UTF_8;
import static java.nio.file.FileVisitResult.CONTINUE;
import static java.nio.file.FileVisitResult.SKIP_SUBTREE;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

import com.holdmyspot.cat.common.runner.policy.SessionRefusedException;
import java.io.IOException;
import java.nio.file.AccessDeniedException;
import java.nio.file.FileSystemException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Optional;
import java.util.function.Predicate;

/**
 * Decides how each file, directory and symbolic link of a project reaches a copy of the project, which the runner makes
 * in a nested session's directory and a request archive carries to its receiver.
 * <p>
 * A link whose target, resolved one name at a time, never leaves the project reaches the copy as a link with the same
 * target, so that it resolves inside the copy to the copy of its target. Any other link reaches the copy as a link to
 * the real path of its target, so that the copy reaches the same file or directory as the project and nothing is copied
 * out of it. A link whose target does not exist, cannot be read, is hidden by the sandbox, is neither a file nor a
 * directory, or holds the project is refused.
 * <p>
 * <b>Thread Safety:</b> This class is stateless and thread-safe.
 */
final class ProjectTree
{
	/**
	 * The most symbolic links that one resolution of a link's target follows in total, those that the targets of the
	 * followed links pass through included. Without a bound on the total, links that each pass through the next one
	 * twice double the resolution's time with each link. The value is the number that Linux follows in one lookup of a
	 * path. Linux counts the link that is looked up among them and this bound does not, so Linux refuses to open a link
	 * whose target follows exactly this many.
	 */
	private static final int MAXIMUM_LINKS = 40;
	/**
	 * The most bytes that the target of a link that is supplied to be created may take in UTF-8. Linux stores no longer
	 * target.
	 */
	static final int MAXIMUM_TARGET_BYTES = 4095;
	/**
	 * The most names that the targets that one call of {@link #createLinks} or of {@link #validateDeclaredLinks}
	 * resolves may hold in total, counting a target each time that it is resolved, as that of a supplied link or of a
	 * link that another target passes through. All names of a target are counted before it is normalized, which can take
	 * time that grows with the square of their number. A sandboxed session supplies these links, and without this bound,
	 * thousands of them with long targets that pass through one another cost billions of file-status calls.
	 */
	static final int MAXIMUM_TARGET_NAMES = 4_000_000;
	/**
	 * The most lookup steps that the resolutions of one call of {@link #createLinks} or of
	 * {@link #validateDeclaredLinks} may take, where looking up a name takes one step for each folder level below the
	 * directory that the call confines the targets to. A lookup costs time in proportion to the depth of its path, so
	 * the number of names alone does not bound it. The value lets all {@value #MAXIMUM_TARGET_NAMES} names be looked up
	 * {@value #MAXIMUM_LINKS} levels deep, far deeper than a project's folders.
	 */
	static final long MAXIMUM_LOOKUP_STEPS = (long) MAXIMUM_TARGET_NAMES * MAXIMUM_LINKS;

	/**
	 * Passes each entry of a project to a writer: each directory before its contents, each file, and each link, which
	 * stays a link. A Windows junction is no symbolic link: {@code junctionPolicy} decides whether the copy refuses one.
	 *
	 * @param project        the absolute, normalized project directory, which is not a symbolic link
	 * @param nullDevice     the null device, which a sandbox mounts over each file that the session may not read; the
	 *                       copy leaves out each file that is that device. Where it does not exist, as on Windows, the
	 *                       copy leaves out no such file. The copy also leaves out the empty files that a sandbox leaves
	 *                       on the host (see {@link SandboxPlaceholders#isAbsent(Path, BasicFileAttributes, Path)}).
	 * @param excluded       indicates whether the copy leaves out a file or directory, with its contents, given its real
	 *                       path; a link whose target lies at or below such a path is left out too
	 * @param junctionPolicy what the copy does at a junction below {@code project} that it does not leave out
	 * @param writer         writes the copy
	 * @throws SessionRefusedException if {@code junctionPolicy} refuses a junction that the project holds
	 * @throws IOException             if a link's target does not exist, cannot be read, is hidden by the sandbox,
	 *                                 holds the project or is neither a file nor a directory, if resolving a link's
	 *                                 target follows more than {@value #MAXIMUM_LINKS} links in total, or if the
	 *                                 project cannot be read or the writer fails
	 */
	static void copy(Path project, Path nullDevice, Predicate<Path> excluded, JunctionPolicy junctionPolicy,
		Writer writer) throws IOException
	{
		Path realProject = project.toRealPath();
		Files.walkFileTree(project, new SimpleFileVisitor<>()
		{
			@Override
			public FileVisitResult preVisitDirectory(Path directory, BasicFileAttributes attributes)
				throws IOException
			{
				Path relative = project.relativize(directory);
				if (excluded.test(realProject.resolve(relative)))
					return SKIP_SUBTREE;
				junctionPolicy.requireAllowed(project, directory, attributes);
				writer.directory(relative, directory);
				return CONTINUE;
			}

			@Override
			public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) throws IOException
			{
				Path relative = project.relativize(file);
				if (excluded.test(realProject.resolve(relative)))
					return CONTINUE;
				junctionPolicy.requireAllowed(project, file, attributes);
				if (attributes.isSymbolicLink())
					copyLink(project, realProject, relative, nullDevice, excluded, writer);
				else if (!SandboxPlaceholders.isAbsent(file, attributes, nullDevice))
					writer.file(relative, file);
				return CONTINUE;
			}
		});
	}

	/**
	 * Passes one symbolic link of a project to a writer as a link.
	 *
	 * @param project     the absolute, normalized project directory
	 * @param realProject the project directory's real path
	 * @param relative    the link's path relative to the project
	 * @param nullDevice  the null device
	 * @param excluded    indicates whether the copy leaves out a file or directory, given its real path
	 * @param writer      writes the copy
	 * @throws IOException if the link cannot be copied
	 */
	private static void copyLink(Path project, Path realProject, Path relative, Path nullDevice,
		Predicate<Path> excluded, Writer writer) throws IOException
	{
		Path link = project.resolve(relative);
		Path text = Files.readSymbolicLink(link);
		String name = "The project's symbolic link " + relative + " points to ";
		Path target = resolve(link, name + text);
		for (Path ancestor = target; ancestor != null; ancestor = ancestor.getParent())
		{
			if (excluded.test(ancestor))
				return;
		}
		BasicFileAttributes attributes = Files.readAttributes(target, BasicFileAttributes.class, NOFOLLOW_LINKS);
		if (SandboxPlaceholders.isPlaceholder(target, attributes, nullDevice))
			throw new IOException(name + target + ", which the sandbox does not let this session read");
		if (staysInside(project, link.getParent(), text))
		{
			writer.link(relative, text);
			return;
		}
		keepLink(project, realProject, relative, target, name + target, attributes, writer);
	}

	/**
	 * Passes a symbolic link whose target leaves the project as text to a writer as a link.
	 *
	 * @param project     the absolute, normalized project directory
	 * @param realProject the project directory's real path
	 * @param relative    the link's path relative to the project
	 * @param target      the real path of the link's target
	 * @param description the start of a refusal, which names the link and its target
	 * @param attributes  the target's attributes
	 * @param writer      writes the copy
	 * @throws IOException if the target holds the project or is neither a file nor a directory
	 */
	private static void keepLink(Path project, Path realProject, Path relative, Path target, String description,
		BasicFileAttributes attributes, Writer writer) throws IOException
	{
		if (!attributes.isRegularFile() && !attributes.isDirectory())
			throw new IOException(description + ", which is neither a file nor a directory");
		if (realProject.startsWith(target))
			throw new IOException(description + ", which holds the project");
		if (target.startsWith(realProject))
		{
			// The target is a file of the project that the link reaches through a path outside it; the copy has its own
			Path inside = project.resolve(realProject.relativize(target));
			writer.link(relative, project.resolve(relative).getParent().relativize(inside));
			return;
		}
		writer.link(relative, target);
	}

	/**
	 * Returns the real path of the file or directory that a symbolic link leads to, through every link on the way.
	 *
	 * @param link        the link
	 * @param description the start of a refusal, which names the link and its target
	 * @return the real path of the link's target
	 * @throws IOException if the target does not exist, cannot be read, or cannot be resolved
	 */
	private static Path resolve(Path link, String description) throws IOException
	{
		try
		{
			return link.toRealPath();
		}
		catch (NoSuchFileException e)
		{
			throw new IOException(description + ", which does not exist", e);
		}
		catch (AccessDeniedException e)
		{
			throw new IOException(description + ", which cannot be read", e);
		}
		catch (FileSystemException e)
		{
			// Such as a link that leads back to itself
			throw new IOException(description + ", which cannot be resolved: " + e.getReason(), e);
		}
	}

	/**
	 * Indicates whether a symbolic link's target names a path inside a directory both as text and when it is resolved
	 * one name at a time, so that a copy of the directory that holds the link with the same target reaches the copy of
	 * the same file.
	 *
	 * @param root      the absolute, normalized directory
	 * @param directory the directory that holds the link, below {@code root} and reached through no link
	 * @param target    the link's target
	 * @return {@code true} if the target leaves {@code root} neither as text nor through a link that it passes through
	 * @throws FileSystemException if resolving the target follows more than {@value #MAXIMUM_LINKS} links in total
	 * @throws IOException         if a link cannot be read
	 */
	private static boolean staysInside(Path root, Path directory, Path target) throws IOException
	{
		try
		{
			return resolveInside(root, directory, target).isPresent();
		}
		catch (NoSuchFileException _)
		{
			// A name that the resolution one name at a time cannot find, such as a file followed by "..", is one that the
			// copy may resolve differently
			return false;
		}
	}

	/**
	 * Indicates whether a symbolic link's target stays inside a directory both as text and when it is resolved one name
	 * at a time, whether or not the target exists. A link of a draft may lead to a file that the draft lacks and that
	 * the project supplies, so its target is missing where the link is read. A {@code ..} after a missing name counts as
	 * leaving the directory: the name may turn out to be a link, such as one that a file system opens under another
	 * spelling, and {@code ..} would then start from that link's target.
	 *
	 * @param root      the absolute, normalized directory
	 * @param directory the directory that holds the link, below {@code root} and reached through no link
	 * @param target    the link's target
	 * @return {@code true} if the target is relative, leaves {@code root} neither as text nor through a link that it
	 *   passes through, and holds {@code ..} only after names that lead to existing directories
	 * @throws FileSystemException if resolving the target follows more than {@value #MAXIMUM_LINKS} links in total
	 * @throws IOException         if a link cannot be read
	 */
	static boolean staysInsideWhetherOrNotItExists(Path root, Path directory, Path target) throws IOException
	{
		try
		{
			return resolveInside(root, directory, target, new LinkCount(), Map.of(), new ResolutionCost()).isPresent();
		}
		catch (NoSuchFileException _)
		{
			// ".." follows a name that leads to no existing directory, so where it leads is unknown
			return false;
		}
	}

	/**
	 * Resolves a symbolic link's target one name at a time without leaving a directory, as the operating system
	 * resolves it: a link that the target passes through is resolved from the directory that holds it, and {@code ..}
	 * leads to the parent of the directory that the resolution has reached.
	 *
	 * @param root      the absolute, normalized directory that the resolution may not leave
	 * @param directory the directory that holds the link, at or below {@code root} and reached through no link
	 * @param target    the link's target
	 * @return the path that the target leads to, reached through no link, or empty if the target is absolute or leaves
	 *   {@code root} as text or at any name
	 * @throws NoSuchFileException if a name that the target passes through does not exist, or {@code ..} follows a name
	 *                             that leads to no existing directory
	 * @throws FileSystemException if the resolution follows more than {@value #MAXIMUM_LINKS} links in total
	 * @throws IOException         if a link cannot be read
	 */
	private static Optional<Path> resolveInside(Path root, Path directory, Path target) throws IOException
	{
		return resolveInside(root, directory, target, new LinkCount(), null, new ResolutionCost());
	}

	/**
	 * Verifies staged link targets before creating them. A draft can refer to files supplied by the project overlay, so
	 * a target may be missing, but {@code ..} in it must follow only names that lead to existing directories, counting
	 * the declared links.
	 *
	 * @param root the absolute draft directory
	 * @param declarations absolute link paths and their literal relative targets, each of which the caller has limited
	 *                     to {@value #MAXIMUM_TARGET_BYTES} bytes in UTF-8
	 * @throws IOException if resolving any link would leave the draft, reach {@code ..} after a name that leads to no
	 *                     existing directory, follow more than {@value #MAXIMUM_LINKS} links in total or encounter an
	 *                     invalid link, or if the resolved targets hold more than {@value #MAXIMUM_TARGET_NAMES} names in
	 *                     total, counting a target each time that it is resolved, or their lookups take more than
	 *                     {@value #MAXIMUM_LOOKUP_STEPS} steps in total, one for each folder level below {@code root}
	 *                     that a name is looked up at
	 */
	static void validateDeclaredLinks(Path root, Map<Path, Path> declarations) throws IOException
	{
		ResolutionCost cost = new ResolutionCost();
		for (Entry<Path, Path> declaration : declarations.entrySet())
		{
			Path link = declaration.getKey();
			Optional<Path> target;
			try
			{
				target = resolveInside(root, link.getParent(), declaration.getValue(), new LinkCount(), declarations,
					cost);
			}
			catch (NoSuchFileException e)
			{
				throw new IOException("The declared link " + root.relativize(link) + " points to " + declaration.getValue() +
					", whose resolution reaches \"..\" after " + root.relativize(Path.of(e.getFile())) +
					", which is not an existing directory", e);
			}
			if (target.isEmpty())
				throw new IOException("The declared link leaves its draft directory: " + root.relativize(link));
		}
	}

	/**
	 * Resolves a symbolic link's target one name at a time without leaving a directory.
	 *
	 * @param root         the absolute, normalized directory that the resolution may not leave
	 * @param directory    the directory that holds the link, at or below {@code root} and reached through no link
	 * @param target       the link's target
	 * @param linkCount    counts the links that the resolution follows, shared by every call that resolves one target
	 * @param declarations prospective links, or null to require targets already present on disk
	 * @param cost         counts the names and lookup steps of the resolutions, shared by every resolution of one
	 *                     operation
	 * @return the path that the target leads to, reached through no link, or empty if the target is absolute or leaves
	 *   {@code root} as text or at any name
	 * @throws IOException if {@code ..} follows a name that leads to no existing directory, a name that must already be
	 *                     on disk is missing, the resolution follows more than {@value #MAXIMUM_LINKS} links in total,
	 *                     the targets that the operation resolves hold more than {@value #MAXIMUM_TARGET_NAMES} names in
	 *                     total or their lookups take more than {@value #MAXIMUM_LOOKUP_STEPS} steps, or a link cannot be
	 *                     read
	 */
	private static Optional<Path> resolveInside(Path root, Path directory, Path target, LinkCount linkCount,
		Map<Path, Path> declarations, ResolutionCost cost)
		throws IOException
	{
		// Before normalize(), whose time can grow with the square of the number of names
		cost.addTargetNames(target.getNameCount());
		if (target.getRoot() != null || !directory.resolve(target).normalize().startsWith(root))
			return Optional.empty();
		Path current = directory;
		for (Path name : target)
		{
			switch (name.toString())
			{
				case "." ->
				{
				}
				case ".." ->
				{
					if (current.equals(root))
						return Optional.empty();
					cost.addLookup(current.getNameCount() - root.getNameCount());
					if (!Files.isDirectory(current, NOFOLLOW_LINKS))
						throw new NoSuchFileException(current.toString());
					current = current.getParent();
				}
				default ->
				{
					Path next = current.resolve(name);
					cost.addLookup(next.getNameCount() - root.getNameCount());
					Path link = null;
					if (declarations != null)
						link = declarations.get(next);
					if (link != null || Files.isSymbolicLink(next))
					{
						linkCount.add(next);
						if (link == null)
							link = Files.readSymbolicLink(next);
						Optional<Path> resolved = resolveInside(root, current, link, linkCount, declarations, cost);
						if (resolved.isEmpty())
							return resolved;
						next = resolved.get();
					}
					else if (declarations == null && Files.notExists(next, NOFOLLOW_LINKS))
						throw new NoSuchFileException(next.toString());
					current = next;
				}
			}
		}
		return Optional.of(current);
	}

	/**
	 * Creates the symbolic links of a copy of a directory after its files and directories exist, each once every link
	 * that its target passes through exists, so that a link to a directory is created as one on Windows.
	 *
	 * @param project the absolute, normalized directory of the copy, which holds no symbolic link yet
	 * @param owner   what the directory is, such as {@code project} or {@code workspace}, which a refusal names
	 * @param links   the target of each link, by the link's absolute, normalized path below {@code project}; each
	 *                link's directory exists and is reached through no link
	 * @param lenient {@code true} to create a link whose target does not exist, as a draft's link to a file that the
	 *                project supplies, provided that the target is relative and leaves the directory neither as text nor
	 *                through a link
	 * @throws IOException if a link's target is longer than {@value #MAXIMUM_TARGET_BYTES} bytes in UTF-8, if it
	 *                     leaves the directory, as text or through another link, if it does not exist, unless
	 *                     {@code lenient}, or leads back to itself, if, for a link whose target does not exist,
	 *                     {@code ..} in it follows a name that leads to no existing directory, if resolving a link's
	 *                     target follows more than {@value #MAXIMUM_LINKS} links in total, if the targets resolved
	 *                     over all links and attempts hold more than {@value #MAXIMUM_TARGET_NAMES} names in total,
	 *                     counting a target each time that it is resolved, if the lookups of those resolutions take more
	 *                     than {@value #MAXIMUM_LOOKUP_STEPS} steps in total, one for each folder level below
	 *                     {@code project} that a name is looked up at, or if a link cannot be created
	 */
	static void createLinks(Path project, String owner, Map<Path, Path> links, boolean lenient)
		throws IOException
	{
		for (Entry<Path, Path> link : links.entrySet())
			requireTargetWithinLimit(owner, project.relativize(link.getKey()), link.getValue().toString());

		ResolutionCost cost = new ResolutionCost();
		List<Entry<Path, Path>> pending = new ArrayList<>(links.entrySet());
		while (!pending.isEmpty())
		{
			List<Entry<Path, Path>> waiting = new ArrayList<>();
			for (Entry<Path, Path> link : pending)
			{
				Optional<Path> target;
				try
				{
					target = resolveInside(project, link.getKey().getParent(), link.getValue(), new LinkCount(), null,
						cost);
				}
				catch (NoSuchFileException _)
				{
					// The target may pass through a link that is created later
					waiting.add(link);
					continue;
				}
				if (target.isEmpty())
				{
					throw new IOException("The " + owner + "'s symbolic link " + project.relativize(link.getKey()) +
						" points to " + link.getValue() + ", which lies outside the " + owner);
				}
				Files.createSymbolicLink(link.getKey(), link.getValue());
			}
			if (waiting.size() == pending.size())
			{
				if (lenient)
				{
					createMissingTargetLinks(project, owner, links, waiting, cost);
					return;
				}
				Entry<Path, Path> link = waiting.getFirst();
				throw new IOException("The " + owner + "'s symbolic link " + project.relativize(link.getKey()) + " points to " +
					link.getValue() + ", which does not exist or leads back to the link");
			}
			pending = waiting;
		}
	}

	/**
	 * Refuses the target of a link that is supplied to be created if it takes more than
	 * {@value #MAXIMUM_TARGET_BYTES} bytes in UTF-8.
	 *
	 * @param owner    what the link's directory is, such as {@code project} or {@code workspace}, which the refusal names
	 * @param relative the link's path relative to that directory
	 * @param target   the link's target
	 * @throws IOException if the target is longer than that
	 */
	static void requireTargetWithinLimit(String owner, Path relative, String target) throws IOException
	{
		if (target.getBytes(UTF_8).length > MAXIMUM_TARGET_BYTES)
		{
			throw new IOException("The " + owner + "'s symbolic link " + relative + " has a target longer than " +
				MAXIMUM_TARGET_BYTES + " bytes in UTF-8");
		}
	}

	/**
	 * Creates the links of a copy of a directory that no creation order lets resolve to an existing target, after it
	 * checks that each leaves the directory neither as text nor through a link, holds {@code ..} only after names that
	 * lead to existing directories and resolves by following at most {@value #MAXIMUM_LINKS} links in total, which a
	 * link that leads back to itself does not.
	 *
	 * @param project   the absolute, normalized directory of the copy
	 * @param owner     what the directory is, which a refusal names
	 * @param links     the target of each link of the directory, by the link's absolute, normalized path
	 * @param pending   the links to create
	 * @param cost      counts the names and lookup steps of the resolutions that create the directory's links
	 * @throws IOException if a link's target leaves the directory, as text or through another link, reaches {@code ..}
	 *                     after a name that leads to no existing directory or follows more than
	 *                     {@value #MAXIMUM_LINKS} links in total, if the resolved targets hold more than
	 *                     {@value #MAXIMUM_TARGET_NAMES} names in total or their lookups take more than
	 *                     {@value #MAXIMUM_LOOKUP_STEPS} steps, or a link cannot be created
	 */
	private static void createMissingTargetLinks(Path project, String owner, Map<Path, Path> links,
		List<Entry<Path, Path>> pending, ResolutionCost cost) throws IOException
	{
		for (Entry<Path, Path> link : pending)
		{
			Optional<Path> target;
			try
			{
				target = resolveInside(project, link.getKey().getParent(), link.getValue(), new LinkCount(), links,
					cost);
			}
			catch (NoSuchFileException e)
			{
				throw new IOException("The " + owner + "'s symbolic link " + project.relativize(link.getKey()) +
					" points to " + link.getValue() + ", whose resolution reaches \"..\" after " +
					project.relativize(Path.of(e.getFile())) + ", which is not an existing directory", e);
			}
			if (target.isEmpty())
			{
				throw new IOException("The " + owner + "'s symbolic link " + project.relativize(link.getKey()) +
					" points to " + link.getValue() + ", which lies outside the " + owner);
			}
		}
		for (Entry<Path, Path> link : pending)
			Files.createSymbolicLink(link.getKey(), link.getValue());
	}

	/**
	 * The number of symbolic links that one resolution of a target has followed, which may not pass
	 * {@value #MAXIMUM_LINKS}.
	 */
	private static final class LinkCount
	{
		/**
		 * The links followed so far, in the target and in the targets of the followed links.
		 */
		private int followed;

		/**
		 * Counts one more link that the resolution follows.
		 *
		 * @param link the link
		 * @throws FileSystemException if the resolution has already followed {@value #MAXIMUM_LINKS} links
		 */
		void add(Path link) throws FileSystemException
		{
			if (followed == MAXIMUM_LINKS)
				throw new FileSystemException(link.toString(), null, "Too many levels of symbolic links");
			++followed;
		}
	}

	/**
	 * What the resolutions of one operation have cost: the names in the targets that it has resolved, counting a target
	 * each time that it is resolved, which may not pass {@value #MAXIMUM_TARGET_NAMES}, and the lookup steps that it has
	 * taken, which may not pass {@value #MAXIMUM_LOOKUP_STEPS}.
	 */
	private static final class ResolutionCost
	{
		/**
		 * The names counted so far.
		 */
		private int names;
		/**
		 * The lookup steps counted so far.
		 */
		private long steps;

		/**
		 * Counts the names of one more target that is to be resolved.
		 *
		 * @param added the number of names in the target
		 * @throws IOException if the count would pass {@value #MAXIMUM_TARGET_NAMES}
		 */
		void addTargetNames(int added) throws IOException
		{
			// Not a NoSuchFileException, which makes createLinks try the link again
			int remaining = MAXIMUM_TARGET_NAMES - names;
			if (added > remaining)
			{
				throw new IOException("The targets of the symbolic links hold more than " + MAXIMUM_TARGET_NAMES +
					" names in total, counting a target each time that it is resolved");
			}
			names += added;
		}

		/**
		 * Counts the steps of one more lookup of a name.
		 *
		 * @param depth the folder levels below the confining directory at which the name is looked up
		 * @throws IOException if the steps pass {@value #MAXIMUM_LOOKUP_STEPS}
		 */
		void addLookup(int depth) throws IOException
		{
			steps += depth;
			if (steps > MAXIMUM_LOOKUP_STEPS)
			{
				throw new IOException("Resolving the targets of the symbolic links takes more than " +
					MAXIMUM_LOOKUP_STEPS + " lookup steps, one for each folder level that a name is looked up at");
			}
		}
	}

	/**
	 * Writes the entries of a copy of a project.
	 */
	interface Writer
	{
		/**
		 * Writes a directory of the copy.
		 *
		 * @param relative the directory's path relative to the copy, empty for the copy itself
		 * @param source   the directory that the copy stands for
		 * @throws IOException if writing fails
		 */
		void directory(Path relative, Path source) throws IOException;

		/**
		 * Writes a file of the copy.
		 *
		 * @param relative the file's path relative to the copy
		 * @param source   the file whose contents the copy holds
		 * @throws IOException if reading or writing fails
		 */
		void file(Path relative, Path source) throws IOException;

		/**
		 * Writes a symbolic link of the copy.
		 *
		 * @param relative the link's path relative to the copy
		 * @param target   the link's target: relative where it resolves inside the copy, otherwise the absolute real
		 *                 path of the file or directory outside the project that the link leads to
		 * @throws IOException if writing fails
		 */
		void link(Path relative, Path target) throws IOException;
	}

	/**
	 * What a copy does at a Windows junction below the folder that it copies.
	 */
	enum JunctionPolicy
	{
		/**
		 * The copy does not refuse the junction. On Windows the walk passes a junction as a file rather than walking
		 * into it, and copying it as a file fails. This applies to a launch that denies reading no path.
		 */
		FOLLOW,
		/**
		 * The copy is refused, because the junction can lead to a path that the session is denied reading. This applies
		 * to a launch that denies reading a path.
		 */
		REFUSE;

		/**
		 * Checks that a copy may take an entry that its walk has reached.
		 *
		 * @param root       the folder that is copied, as the walk starts at it
		 * @param entry      the directory or file that the walk has reached
		 * @param attributes the attributes of {@code entry}, not following it
		 * @throws SessionRefusedException if this policy is {@link #REFUSE} and {@code entry}, below {@code root}, is
		 *                                 taken for a junction: it is neither a file, a directory nor a symbolic link,
		 *                                 and following it reaches a directory or fails
		 */
		void requireAllowed(Path root, Path entry, BasicFileAttributes attributes) throws SessionRefusedException
		{
			// A walk that does not follow links reaches a Windows junction as "other" and passes it to visitFile. A
			// device, a pipe and a socket are "other" too, but following one of them reaches no directory
			boolean isJunctionBelowRoot = attributes.isOther() && !entry.equals(root) && mayLeadToDirectory(entry);
			if (this == REFUSE && isJunctionBelowRoot)
			{
				throw new SessionRefusedException("CAT cannot copy " + entry + ", because it is a junction, which " +
					"can lead to a path that the session is denied reading. Remove the junction.");
			}
		}

		/**
		 * Indicates whether following an entry may reach a directory: it reaches one, or it fails, as when the entry's
		 * target is missing or may not be read.
		 *
		 * @param entry the entry to follow
		 * @return {@code true} if the entry leads to a directory or cannot be examined
		 */
		private static boolean mayLeadToDirectory(Path entry)
		{
			try
			{
				return Files.readAttributes(entry, BasicFileAttributes.class).isDirectory();
			}
			catch (IOException _)
			{
				return true;
			}
		}
	}

	/**
	 * Prevents construction.
	 */
	private ProjectTree()
	{
	}
}
