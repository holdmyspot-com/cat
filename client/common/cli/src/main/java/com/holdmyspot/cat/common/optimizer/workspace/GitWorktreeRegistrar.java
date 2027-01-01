package com.holdmyspot.cat.common.optimizer.workspace;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.common.CodeLoadingVariables;
import com.holdmyspot.cat.common.FileReplacer;
import com.holdmyspot.cat.common.LinkFreeFolder;
import com.holdmyspot.cat.common.git.Git;
import com.holdmyspot.cat.common.runner.policy.RealPaths;
import com.holdmyspot.cat.common.secrets.GitWorktreeRegistrarSecrets;

import java.io.File;
import java.io.IOException;
import java.nio.file.DirectoryIteratorException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * The {@link WorktreeRegistrar} that runs Git itself, in place, with the file system access of the process that runs
 * it. Every Git operation runs through {@link Git}: the checkout of a new worktree's files in that worktree, and every
 * other operation in the project. The checkout writes into that worktree, whatever work tree the repository's
 * configuration names.
 * <p>
 * CAT writes the links of a moved worktree itself instead of running {@code git worktree repair}. That command also
 * rewrites the {@code .git} file of every other worktree that the repository registers, and in a copied project those
 * registrations name the original project's worktrees, which the command would then link to the copy.
 * <p>
 * No operation deletes or writes through a link on the way to a campaign's worktree or to its registration. CAT checks
 * every part of the way to the worktree below the project, or below the campaign directory of a campaign outside the
 * project, and every part of the way to the registration below the repository's common directory. It also deletes a
 * worktree's files and its registrations itself, without following any link among them. {@code git worktree remove}
 * would open the worktree again by its path, and {@code git worktree prune} deletes the content of each folder that a
 * link among the registrations leads to. Only a registration of the campaign's own worktree is removed, so a
 * registration of another worktree stays, also while its folder is missing. {@code git worktree add} opens its paths by
 * name, so Git follows a link that another process puts there after CAT's check.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 */
public final class GitWorktreeRegistrar implements WorktreeRegistrar
{
	/**
	 * The text that precedes the registration's path in a worktree's {@code .git} file.
	 */
	private static final String GIT_FILE_PREFIX = "gitdir:";

	/**
	 * The name of Git's file, in a registration of a linked worktree, that holds the path of the worktree's {@code .git}
	 * file.
	 */
	private static final String BACKLINK_FILE = "gitdir";

	/**
	 * The name of Git's file whose presence in a registration of a linked worktree locks it, which tells Git to keep the
	 * worktree and the registration.
	 */
	private static final String LOCK_FILE = "locked";

	static
	{
		GitWorktreeRegistrarSecrets.setGitWorktreeRegistrarAccess(GitWorktreeRegistrar::repair);
	}

	/**
	 * Replaces a link file of a moved worktree.
	 */
	private final FileReplacer replacer;

	/**
	 * Creates the registrar.
	 *
	 * @param replacer replaces a link file of a moved worktree
	 * @throws NullPointerException if {@code replacer} is null
	 */
	public GitWorktreeRegistrar(FileReplacer replacer)
	{
		requireThat(replacer, "replacer").isNotNull();
		this.replacer = replacer;
	}

	/**
	 * Returns where a campaign holds its optimization worktree.
	 *
	 * @param campaign the campaign directory
	 * @return the worktree's directory
	 * @throws NullPointerException if {@code campaign} is null
	 */
	public static Path worktreeOf(Path campaign)
	{
		requireThat(campaign, "campaign").isNotNull();
		return campaign.resolve("worktree");
	}

	/**
	 * Returns the common Git directory of a project's repository, which holds its configuration, its hooks and the
	 * registrations of its linked worktrees.
	 *
	 * @param project the project, which is inside its repository's work tree
	 * @return the directory's absolute path
	 * @throws NullPointerException if {@code project} is null
	 * @throws IOException          if Git fails
	 */
	public static Path commonDirectory(Path project) throws IOException
	{
		requireThat(project, "project").isNotNull();
		Git git = new Git(project.toAbsolutePath().normalize());
		return Path.of(git.run("rev-parse", "--path-format=absolute", "--git-common-dir").strip()).normalize();
	}

	/**
	 * Indicates whether a campaign's worktree and the project's repository name each other: the worktree's
	 * {@code .git} file names a registration of the repository, and that registration's {@code gitdir} file names the
	 * {@code .git} file. Reading the links changes nothing.
	 *
	 * @param project  the project, which is the top-level directory of its repository
	 * @param campaign the campaign directory
	 * @return {@code true} if the links are intact
	 * @throws NullPointerException if any of the arguments are null
	 * @throws IOException          if Git fails or a link cannot be read
	 */
	public static boolean isLinked(Path project, Path campaign) throws IOException
	{
		requireThat(project, "project").isNotNull();
		requireThat(campaign, "campaign").isNotNull();
		Optional<Links> links = Links.read(project.toAbsolutePath().normalize(),
			campaign.toAbsolutePath().normalize());
		return links.isPresent() && links.get().isIntact();
	}

	@Override
	public void add(Path project, Path campaign) throws IOException
	{
		requireThat(project, "project").isNotNull();
		requireThat(campaign, "campaign").isNotNull();
		Path normalizedProject = project.toAbsolutePath().normalize();
		Path normalizedCampaign = campaign.toAbsolutePath().normalize();
		Path worktree = worktreeOf(normalizedCampaign);
		requireNoLinks(linkFreeRoot(normalizedProject, normalizedCampaign), worktree);
		Path common = commonDirectory(normalizedProject);
		requireNoLinks(common, registrationsFolder(common));
		// A worktree that sandboxed code deleted leaves a registration that makes Git refuse to add it again
		if (Files.notExists(worktree.resolve(".git"), LinkOption.NOFOLLOW_LINKS))
			unregister(common, namingRegistrations(common, worktree));
		Files.createDirectories(registrationsFolder(common));
		Git git = new Git(normalizedProject);
		// Git lists a filter that the configuration sets only for linked worktrees inside one of them, so the files are
		// checked out by a command that runs in the new worktree, where that filter is overridden
		git.run("worktree", "add", "--no-checkout", "--detach", worktree.toString(), "HEAD");
		// "git worktree add" leaves "core.worktree" out of the new worktree's own configuration, so a value that the
		// repository sets for its linked worktrees would make the reset write the files into the folder that it names.
		// The variable overrides that value, which "-c core.worktree=" does not.
		Git checkout = new Git(worktree, builder ->
		{
			builder.environment().put("GIT_WORK_TREE", worktree.toString());
			return CodeLoadingVariables.start(builder);
		});
		try
		{
			checkout.run("reset", "--hard", "--quiet", "--no-recurse-submodules");
		}
		catch (IOException e)
		{
			// A worktree without its files must not stay registered, as when "worktree add" fails to check them out
			try
			{
				remove(normalizedProject, normalizedCampaign);
			}
			catch (IOException removalFailure)
			{
				e.addSuppressed(removalFailure);
			}
			throw e;
		}
	}

	@Override
	public void recreate(Path project, Path campaign) throws IOException
	{
		requireThat(project, "project").isNotNull();
		requireThat(campaign, "campaign").isNotNull();
		Path normalizedProject = project.toAbsolutePath().normalize();
		Path normalizedCampaign = campaign.toAbsolutePath().normalize();
		remove(normalizedProject, normalizedCampaign);
		try
		{
			add(normalizedProject, normalizedCampaign);
		}
		catch (WorktreeRefusedException e)
		{
			// The worktree is deleted by now, so this is a failure rather than a refusal that changed nothing
			throw new IOException(e.getMessage(), e);
		}
	}

	@Override
	public void remove(Path project, Path campaign) throws IOException
	{
		requireThat(project, "project").isNotNull();
		requireThat(campaign, "campaign").isNotNull();
		Path normalizedProject = project.toAbsolutePath().normalize();
		Path normalizedCampaign = campaign.toAbsolutePath().normalize();
		requireDeletable(normalizedProject, normalizedCampaign);
		Path common = commonDirectory(normalizedProject);
		// Found before the worktree is deleted, while its ".git" file still tells which registration is its own
		Set<Path> registrations = ownRegistrations(normalizedProject, normalizedCampaign, common);
		new LinkFreeFolder(linkFreeRoot(normalizedProject, normalizedCampaign), replacer).
			deleteRecursively(worktreeOf(normalizedCampaign));
		unregister(common, registrations);
	}

	@Override
	public boolean repair(Path project, Path campaign) throws IOException
	{
		return repair(project, campaign, () ->
		{
		});
	}

	/**
	 * Refuses a path that passes a link, through which a deletion or a write would reach files elsewhere.
	 *
	 * @param root the folder above the parts of the path that are checked
	 * @param path a path below {@code root}
	 * @throws WorktreeRefusedException if a part of the path below {@code root} is a link
	 * @throws IOException              if a part cannot be read
	 */
	private static void requireNoLinks(Path root, Path path) throws IOException
	{
		Optional<Path> link = RealPaths.findPassedLinkBelow(root, path);
		if (link.isPresent())
		{
			throw new WorktreeRefusedException(link.get() + " is a link, and CAT changes no worktree through it. " +
				"Remove the link, then try again.");
		}
	}

	/**
	 * Returns the folder below which no part of the way to a campaign's worktree may be a link.
	 *
	 * @param project  the normalized absolute project
	 * @param campaign the normalized absolute campaign directory
	 * @return the project, or the campaign directory of a campaign outside the project
	 */
	private static Path linkFreeRoot(Path project, Path campaign)
	{
		if (campaign.startsWith(project))
			return project;
		return campaign;
	}

	/**
	 * Returns the folder that holds the registrations of a repository's linked worktrees.
	 *
	 * @param common the repository's common directory
	 * @return the folder
	 */
	private static Path registrationsFolder(Path common)
	{
		return common.resolve("worktrees");
	}

	/**
	 * Returns the registrations that name a campaign's worktree, whether or not the worktree exists. A locked one is left
	 * out, as Git keeps it.
	 *
	 * @param common   the common directory of the project's repository, below which no link stands on the way to the
	 *                 folder of registrations
	 * @param worktree the normalized absolute worktree, on the way to which no link stands below the project
	 * @return the registrations' directories
	 * @throws IOException if the registrations cannot be listed or read
	 */
	private static List<Path> namingRegistrations(Path common, Path worktree) throws IOException
	{
		Path folder = registrationsFolder(common);
		if (!Files.isDirectory(folder, LinkOption.NOFOLLOW_LINKS))
			return List.of();
		List<Path> naming = new ArrayList<>();
		try (DirectoryStream<Path> registrations = Files.newDirectoryStream(folder))
		{
			for (Path registration : registrations)
			{
				if (isNaming(registration, worktree) &&
					Files.notExists(registration.resolve(LOCK_FILE), LinkOption.NOFOLLOW_LINKS))
				{
					naming.add(registration);
				}
			}
		}
		return naming;
	}

	/**
	 * Indicates whether a registration names a worktree: its {@code gitdir} file names the worktree's {@code .git} file,
	 * whether or not that file exists.
	 *
	 * @param registration the registration's directory
	 * @param worktree     the normalized absolute worktree
	 * @return {@code true} if the registration names the worktree
	 * @throws IOException if the {@code gitdir} file cannot be read, or a path cannot be resolved
	 */
	private static boolean isNaming(Path registration, Path worktree) throws IOException
	{
		Optional<Path> backlink = Links.linkedPath(registration.resolve(BACKLINK_FILE), "", registration);
		if (backlink.isEmpty() || !backlink.get().endsWith(".git"))
			return false;
		// The ".git" file is compared by its name, so a link in its place does not stand for another worktree's file
		Path parent = backlink.get().getParent();
		return parent != null && RealPaths.resolve(parent).equals(RealPaths.resolve(worktree));
	}

	/**
	 * Returns the registrations of a campaign's worktree: those that name it, and the one that only its {@code .git}
	 * file names but that a repair would give it, as in a copied project.
	 *
	 * @param project  the normalized absolute project
	 * @param campaign the normalized absolute campaign directory, whose worktree may be deleted
	 * @param common   the common directory of the project's repository
	 * @return the registrations' directories
	 * @throws IOException if Git fails or a registration cannot be read
	 */
	private static Set<Path> ownRegistrations(Path project, Path campaign, Path common) throws IOException
	{
		Set<Path> registrations = new LinkedHashSet<>(namingRegistrations(common, worktreeOf(campaign)));
		Optional<Links> links = Links.read(project, campaign);
		if (links.isPresent() && links.get().isRepairable(project))
			registrations.add(links.get().registration());
		return registrations;
	}

	/**
	 * Refuses to delete a campaign's worktree through a link, while the worktree's registration is locked, which tells
	 * Git to keep the worktree, or when CAT cannot tell from the registrations whether a locked one names it. A locked
	 * registration can name a worktree that has no {@code .git} file.
	 *
	 * @param project  the normalized absolute project
	 * @param campaign the normalized absolute campaign directory
	 * @throws WorktreeRefusedException if a link stands on the way to the worktree or the repository's registrations, the
	 *                                  worktree's registration is locked, or CAT cannot tell whether a locked
	 *                                  registration names the worktree
	 * @throws IOException              if Git fails or a link cannot be read
	 */
	private static void requireDeletable(Path project, Path campaign) throws IOException
	{
		Path worktree = worktreeOf(campaign);
		requireNoLinks(linkFreeRoot(project, campaign), worktree);
		Path common = commonDirectory(project);
		requireNoLinks(common, registrationsFolder(common));
		// Removing a worktree that is gone deletes no locked registration, so no lock stops that removal
		if (!Files.notExists(worktree, LinkOption.NOFOLLOW_LINKS))
		{
			Optional<Path> namingLock = findNamingLock(common, worktree);
			if (namingLock.isPresent())
				throw lockedRefusal(worktree, namingLock.get());
		}

		Optional<Links> read = Links.read(project, campaign);
		if (read.isEmpty())
			return;
		Links links = read.get();
		Path lock = links.registration().resolve(LOCK_FILE);
		// The ".git" file also names a registration that still holds the path of the project before it was copied. A
		// registration that names another worktree is not this worktree's, so its lock does not keep this one.
		boolean isLocked = Files.exists(lock, LinkOption.NOFOLLOW_LINKS) &&
			(links.isIntact() || links.isRepairable(project));
		if (isLocked)
			throw lockedRefusal(worktree, lock);
	}

	/**
	 * Finds the lock file of a locked registration that names a worktree.
	 *
	 * @param common   the common directory of the project's repository, below which no link stands on the way to the
	 *                 folder of registrations
	 * @param worktree the normalized absolute worktree, on the way to which no link stands below the project
	 * @return the lock file, or empty if no locked registration names the worktree
	 * @throws WorktreeRefusedException if the folder of registrations cannot be listed, a registration's lock cannot be
	 *                                  read, or a locked registration's {@code gitdir} file cannot be read or is not a
	 *                                  regular file
	 */
	private static Optional<Path> findNamingLock(Path common, Path worktree) throws WorktreeRefusedException
	{
		Path folder = registrationsFolder(common);
		// Unlike a test for a directory, this lets a folder that cannot be examined reach the listing, which fails
		if (Files.notExists(folder, LinkOption.NOFOLLOW_LINKS))
			return Optional.empty();
		Path examined = folder;
		try (DirectoryStream<Path> registrations = Files.newDirectoryStream(folder))
		{
			for (Path registration : registrations)
			{
				examined = registration;
				// A stray file among the registrations is not one, and has no lock to read
				boolean isFolder = findAttributes(registration).map(BasicFileAttributes::isDirectory).orElse(false);
				if (!isFolder)
					continue;
				Path lock = registration.resolve(LOCK_FILE);
				examined = lock;
				if (findAttributes(lock, LinkOption.NOFOLLOW_LINKS).isEmpty())
					continue;
				Path backlink = registration.resolve(BACKLINK_FILE);
				examined = backlink;
				// isNaming() takes a file that cannot be examined, or that is not a regular file, to name no worktree, so
				// this examines the file first
				Optional<BasicFileAttributes> attributes = findAttributes(backlink, LinkOption.NOFOLLOW_LINKS);
				if (attributes.isEmpty())
					continue;
				if (!attributes.get().isRegularFile())
					throw irregularBacklinkRefusal(worktree, backlink, lock);
				if (isNaming(registration, worktree))
					return Optional.of(lock);
			}
		}
		catch (DirectoryIteratorException e)
		{
			throw unreadableRefusal(worktree, folder, e.getCause());
		}
		catch (WorktreeRefusedException e)
		{
			// The clause below would report this refusal as a failure to read a file, which it is not
			throw e;
		}
		catch (IOException e)
		{
			throw unreadableRefusal(worktree, examined, e);
		}
		return Optional.empty();
	}

	/**
	 * Reads the attributes of a file. Unlike {@link Files#exists}, which reports no file when the file cannot be
	 * examined, this method then fails.
	 *
	 * @param file    the file
	 * @param options how to treat a link
	 * @return the attributes, or empty if there is no such file
	 * @throws IOException if the file cannot be examined
	 */
	private static Optional<BasicFileAttributes> findAttributes(Path file, LinkOption... options) throws IOException
	{
		try
		{
			return Optional.of(Files.readAttributes(file, BasicFileAttributes.class, options));
		}
		catch (NoSuchFileException _)
		{
			return Optional.empty();
		}
	}

	/**
	 * Creates the refusal to delete a worktree when a locked registration's {@code gitdir} file is not a regular file,
	 * so that CAT cannot tell which worktree the registration names.
	 *
	 * @param worktree the worktree
	 * @param backlink the {@code gitdir} file
	 * @param lock     the registration's lock file
	 * @return the refusal, which names the {@code gitdir} file and the lock file
	 */
	private static WorktreeRefusedException irregularBacklinkRefusal(Path worktree, Path backlink, Path lock)
	{
		return new WorktreeRefusedException(backlink + " is not a regular file, so CAT cannot tell whether the locked " +
			"registration that holds it names " + worktree + ", and leaves the worktree in place. Replace it with a " +
			"regular file that holds the path of the .git file of the registration's worktree, or delete " + lock +
			" to unlock the registration, then try again.");
	}

	/**
	 * Creates the refusal to delete a worktree when CAT cannot read what tells whether a locked registration names it.
	 *
	 * @param worktree   the worktree
	 * @param unreadable the file or folder that cannot be read
	 * @param cause      the failure to read it
	 * @return the refusal, which names what cannot be read
	 */
	private static WorktreeRefusedException unreadableRefusal(Path worktree, Path unreadable, IOException cause)
	{
		return new WorktreeRefusedException("CAT cannot read " + unreadable + ", so it cannot tell whether a locked " +
			"registration names " + worktree + ", and leaves the worktree in place (" + cause.getClass().getSimpleName() +
			": " + cause.getMessage() + "). Let CAT read it, then try again.", cause);
	}

	/**
	 * Creates the refusal to delete a worktree whose registration is locked.
	 *
	 * @param worktree the worktree
	 * @param lock     the registration's lock file
	 * @return the refusal, which names the lock file to delete
	 */
	private static WorktreeRefusedException lockedRefusal(Path worktree, Path lock)
	{
		return new WorktreeRefusedException("Git's registration of " + worktree + " is locked, so CAT leaves the " +
			"worktree in place. Delete " + lock + " to unlock it, then try again.");
	}

	/**
	 * Removes registrations of worktrees, following no link.
	 *
	 * @param common        the common directory of the project's repository
	 * @param registrations the registrations' directories, each directly in the folder of registrations
	 * @throws IOException if a registration cannot be deleted, or another process puts a link in the way
	 */
	private void unregister(Path common, Collection<Path> registrations) throws IOException
	{
		LinkFreeFolder folder = new LinkFreeFolder(common, replacer);
		for (Path registration : registrations)
			folder.deleteRecursively(registration);
	}

	/**
	 * Repairs the links of a campaign's worktree as {@link #repair(Path, Path)} does.
	 *
	 * @param project   the project, which is the top-level directory of its repository
	 * @param campaign  the campaign directory
	 * @param afterRead runs after the links are read, when they name a registration of the project's repository
	 * @return {@code true} if the worktree's links are intact on return
	 * @throws NullPointerException     if any argument is null
	 * @throws WorktreeRefusedException if a link stands on the way to the worktree's {@code .git} file or its
	 *                                  registration
	 * @throws IOException              if the links cannot be repaired
	 */
	private boolean repair(Path project, Path campaign, Runnable afterRead) throws IOException
	{
		requireThat(project, "project").isNotNull();
		requireThat(campaign, "campaign").isNotNull();
		requireThat(afterRead, "afterRead").isNotNull();
		Path normalizedProject = project.toAbsolutePath().normalize();
		Path normalizedCampaign = campaign.toAbsolutePath().normalize();
		Path root = linkFreeRoot(normalizedProject, normalizedCampaign);
		Path dotGit = worktreeOf(normalizedCampaign).resolve(".git");
		requireNoLinks(root, dotGit);
		Optional<Links> read = Links.read(normalizedProject, normalizedCampaign);
		if (read.isEmpty())
			return false;
		Links links = read.get();
		afterRead.run();
		// Reading the links runs Git, which gives another process time to put a link in the way
		requireNoLinks(root, dotGit);
		requireNoLinks(links.common(), links.registration());
		if (links.isIntact())
			return true;
		if (!links.isRepairable(normalizedProject))
			return false;
		String registrationLink = GIT_FILE_PREFIX + " " + gitText(links.registration().toRealPath()) + "\n";
		new LinkFreeFolder(root, replacer).write(dotGit, registrationLink.getBytes(UTF_8));
		String backlink = gitText(dotGit.toRealPath()) + "\n";
		new LinkFreeFolder(links.common(), replacer).write(links.registration().resolve(BACKLINK_FILE),
			backlink.getBytes(UTF_8));
		return true;
	}

	/**
	 * Returns a path as Git writes it in a link file, with {@code /} between names on every platform.
	 *
	 * @param path an absolute path
	 * @return the text
	 */
	private static String gitText(Path path)
	{
		return path.toString().replace(File.separatorChar, '/');
	}

	/**
	 * The links between a campaign's worktree and a registration of the project's repository.
	 *
	 * @param dotGit       the worktree's {@code .git} file
	 * @param named        the registration that the {@code .git} file names
	 * @param common       the common Git directory of the project's repository
	 * @param registration the registration of that name in the project's repository
	 * @param backlink     the {@code .git} file that the registration's {@code gitdir} file names, or empty if it names
	 *                     none
	 */
	private record Links(Path dotGit, Path named, Path common, Path registration, Optional<Path> backlink)
	{
		/**
		 * Reads the links of a campaign's worktree.
		 *
		 * @param project  the normalized absolute project
		 * @param campaign the normalized absolute campaign directory
		 * @return the links, or empty if the worktree's {@code .git} file names no registration that the project's
		 *   repository holds
		 * @throws IOException if Git fails or a link cannot be read
		 */
		static Optional<Links> read(Path project, Path campaign) throws IOException
		{
			Path worktree = worktreeOf(campaign);
			Path dotGit = worktree.resolve(".git");
			Optional<Path> named = linkedPath(dotGit, GIT_FILE_PREFIX, worktree);
			if (named.isEmpty())
				return Optional.empty();
			Path name = named.get().getFileName();
			if (name == null)
				return Optional.empty();
			// Git names a registration after the worktree's directory, and the copied registration keeps its name
			Path common = commonDirectory(project);
			Path registration = registrationsFolder(common).resolve(name.toString());
			if (!Files.isRegularFile(registration.resolve("HEAD"), LinkOption.NOFOLLOW_LINKS))
				return Optional.empty();
			return Optional.of(new Links(dotGit, named.get(), common, registration,
				linkedPath(registration.resolve(BACKLINK_FILE), "", registration)));
		}

		/**
		 * Indicates whether the {@code .git} file names the registration and the registration names the
		 * {@code .git} file.
		 *
		 * @return {@code true} if both links are intact
		 * @throws IOException if a file's identity cannot be read
		 */
		boolean isIntact() throws IOException
		{
			return backlink.isPresent() && isSameFile(named, registration) && isSameFile(backlink.get(), dotGit);
		}

		/**
		 * Indicates whether rewriting both links gives the worktree its own registration: the registration's
		 * {@code gitdir} names the {@code .git} file of the same campaign's worktree, below the same session, at
		 * another location of the project, and no other worktree's {@code .git} file there names the registration.
		 *
		 * @param project the normalized absolute project
		 * @return {@code true} if the links may be rewritten
		 * @throws IOException if a link cannot be read
		 */
		boolean isRepairable(Path project) throws IOException
		{
			if (backlink.isEmpty())
				return false;
			Path recorded = backlink.get();
			if (!isSameFile(recorded, dotGit) && isLinkedTo(recorded, registration))
			{
				// Another worktree of the project's repository uses the registration
				return false;
			}
			Path expected = dotGit;
			if (dotGit.startsWith(project))
				expected = project.relativize(dotGit);
			return recorded.endsWith(expected);
		}

		/**
		 * Reads the path that a link file of Git names.
		 *
		 * @param file      the link file
		 * @param prefix    the text that precedes the path
		 * @param directory the directory that a relative path is relative to
		 * @return the path, or empty if the file does not exist or names no path
		 * @throws IOException if the file cannot be read
		 */
		private static Optional<Path> linkedPath(Path file, String prefix, Path directory) throws IOException
		{
			if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS))
				return Optional.empty();
			String content = Files.readString(file, UTF_8);
			if (!content.startsWith(prefix))
				return Optional.empty();
			String path = content.substring(prefix.length()).strip();
			if (path.isEmpty())
				return Optional.empty();
			try
			{
				return Optional.of(directory.resolve(path).normalize());
			}
			catch (InvalidPathException _)
			{
				return Optional.empty();
			}
		}

		/**
		 * Indicates whether a {@code .git} file names a registration.
		 *
		 * @param dotGit       the {@code .git} file
		 * @param registration the registration's directory
		 * @return {@code true} if the file exists and names the registration
		 * @throws IOException if the file cannot be read
		 */
		private static boolean isLinkedTo(Path dotGit, Path registration) throws IOException
		{
			Path parent = dotGit.getParent();
			if (parent == null)
				return false;
			Optional<Path> named = linkedPath(dotGit, GIT_FILE_PREFIX, parent);
			return named.isPresent() && isSameFile(named.get(), registration);
		}

		/**
		 * Indicates whether two paths locate the same file.
		 *
		 * @param first  a path
		 * @param second another path
		 * @return {@code true} if both locate the same existing file, or the paths are equal
		 * @throws IOException if a file's identity cannot be read
		 */
		private static boolean isSameFile(Path first, Path second) throws IOException
		{
			try
			{
				return Files.isSameFile(first, second);
			}
			catch (NoSuchFileException _)
			{
				return false;
			}
		}
	}
}
