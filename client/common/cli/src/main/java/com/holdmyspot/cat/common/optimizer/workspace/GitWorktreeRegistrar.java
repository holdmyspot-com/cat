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
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.Optional;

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
 * No operation deletes or writes through a link on the way to a campaign's worktree. CAT checks every part of that way
 * below the project, or below the campaign directory of a campaign outside the project. It also deletes a worktree's
 * files itself, without following any link among them, and then has Git prune the registration, because
 * {@code git worktree remove} opens the worktree again by its path. {@code git worktree add} opens that path by name
 * too, so Git follows a link that another process puts there after CAT's check.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 */
public final class GitWorktreeRegistrar implements WorktreeRegistrar
{
	/**
	 * The text that precedes the registration's path in a worktree's {@code .git} file.
	 */
	private static final String GIT_FILE_PREFIX = "gitdir:";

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
		Git git = new Git(normalizedProject);
		// A worktree that sandboxed code deleted leaves a registration that makes Git refuse to add it again
		git.run("worktree", "prune");
		Files.createDirectories(commonDirectory(normalizedProject).resolve("worktrees"));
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
				removeWithoutRepair(normalizedProject, normalizedCampaign);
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
		requireDeletable(normalizedProject, normalizedCampaign);
		deleteWorktree(normalizedProject, normalizedCampaign);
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
		// In a copied project, the registration names the original project's worktree, so Git's prune keeps it until the
		// links name this worktree
		if (Files.isRegularFile(worktreeOf(normalizedCampaign).resolve(".git"), LinkOption.NOFOLLOW_LINKS))
			repair(normalizedProject, normalizedCampaign);
		deleteAndPrune(normalizedProject, normalizedCampaign);
	}

	/**
	 * Removes a campaign's worktree as {@link #remove(Path, Path)} does, but writes into neither the worktree nor a
	 * registration to repair their links first: for a removal that no command asked for, such as that of an old
	 * session. Git keeps a registration of the project's repository that names another worktree that exists, such as
	 * that of the original project in a copied one.
	 *
	 * @param project  the project, which is the top-level directory of its repository
	 * @param campaign the campaign directory
	 * @throws NullPointerException     if any argument is null
	 * @throws WorktreeRefusedException if a link stands on the way to the worktree or its registration is locked, in
	 *                                  which case nothing is changed
	 * @throws IOException              if the worktree cannot be deleted or Git fails
	 */
	public void removeWithoutRepair(Path project, Path campaign) throws IOException
	{
		requireThat(project, "project").isNotNull();
		requireThat(campaign, "campaign").isNotNull();
		Path normalizedProject = project.toAbsolutePath().normalize();
		Path normalizedCampaign = campaign.toAbsolutePath().normalize();
		requireDeletable(normalizedProject, normalizedCampaign);
		deleteAndPrune(normalizedProject, normalizedCampaign);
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
	 * Refuses to delete a campaign's worktree through a link, or while the worktree's registration is locked, which
	 * tells Git to keep the worktree.
	 *
	 * @param project  the normalized absolute project
	 * @param campaign the normalized absolute campaign directory
	 * @throws WorktreeRefusedException if a link stands on the way to the worktree or its registration is locked
	 * @throws IOException              if Git fails or a link cannot be read
	 */
	private static void requireDeletable(Path project, Path campaign) throws IOException
	{
		Path worktree = worktreeOf(campaign);
		requireNoLinks(linkFreeRoot(project, campaign), worktree);
		Optional<Links> read = Links.read(project, campaign);
		if (read.isEmpty())
			return;
		Links links = read.get();
		Path lock = links.registration().resolve("locked");
		// A registration that names another worktree is not this worktree's, so its lock does not keep this one
		boolean isLocked = Files.exists(lock, LinkOption.NOFOLLOW_LINKS) &&
			(links.isIntact() || links.isRepairable(project));
		if (isLocked)
		{
			throw new WorktreeRefusedException("Git's registration of " + worktree + " is locked, so CAT leaves the " +
				"worktree in place. Delete " + lock + " to unlock it, then try again.");
		}
	}

	/**
	 * Deletes a campaign's worktree, then prunes the registrations of worktrees that are gone.
	 *
	 * @param project  the normalized absolute project
	 * @param campaign the normalized absolute campaign directory
	 * @throws IOException if the worktree cannot be deleted or Git fails
	 */
	private void deleteAndPrune(Path project, Path campaign) throws IOException
	{
		deleteWorktree(project, campaign);
		new Git(project).run("worktree", "prune");
	}

	/**
	 * Deletes a campaign's worktree, following no link among its files.
	 *
	 * @param project  the normalized absolute project
	 * @param campaign the normalized absolute campaign directory
	 * @throws IOException if the worktree cannot be deleted, or another process puts a link in the way
	 */
	private void deleteWorktree(Path project, Path campaign) throws IOException
	{
		new LinkFreeFolder(linkFreeRoot(project, campaign), replacer).deleteRecursively(worktreeOf(campaign));
	}

	/**
	 * Repairs the links of a campaign's worktree as {@link #repair(Path, Path)} does.
	 *
	 * @param project   the project, which is the top-level directory of its repository
	 * @param campaign  the campaign directory
	 * @param afterRead runs after the links are read, when they name a registration of the project's repository
	 * @return {@code true} if the worktree's links are intact on return
	 * @throws NullPointerException     if any argument is null
	 * @throws WorktreeRefusedException if a link stands on the way to the worktree's {@code .git} file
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
		if (links.isIntact())
			return true;
		if (!links.isRepairable(normalizedProject))
			return false;
		String registrationLink = GIT_FILE_PREFIX + " " + gitText(links.registration().toRealPath()) + "\n";
		new LinkFreeFolder(root, replacer).write(dotGit, registrationLink.getBytes(UTF_8));
		String backlink = gitText(dotGit.toRealPath()) + "\n";
		new LinkFreeFolder(links.common(), replacer).write(links.registration().resolve("gitdir"),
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
			Path registration = common.resolve("worktrees").resolve(name.toString());
			if (!Files.isRegularFile(registration.resolve("HEAD"), LinkOption.NOFOLLOW_LINKS))
				return Optional.empty();
			return Optional.of(new Links(dotGit, named.get(), common, registration,
				linkedPath(registration.resolve("gitdir"), "", registration)));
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
