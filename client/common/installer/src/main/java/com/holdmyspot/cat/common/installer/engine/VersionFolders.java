package com.holdmyspot.cat.common.installer.engine;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

import com.holdmyspot.cat.common.Waiting;
import com.holdmyspot.cat.common.installation.HarnessInstallation;
import com.holdmyspot.cat.common.installation.PluginVersion;
import com.holdmyspot.cat.common.installer.activation.HarnessIntegration;
import com.holdmyspot.cat.common.installer.engine.internal.FailureText;
import java.io.IOException;
import java.nio.file.AccessDeniedException;
import java.nio.file.DirectoryNotEmptyException;
import java.nio.file.DirectoryStream;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Deletes the version folders of CAT's plugin that an install replaced, and the copies of them that the harness keeps
 * elsewhere, in every folder that the installation's layout declares, once the install's release has passed its check.
 * Every version folder and copy except the active version's is deleted without following links, and so is every other
 * file or folder in a folder of version folders that lies inside CAT's marketplace folder, which only the installer
 * writes, such as the plugin that an earlier layout put in that folder itself. The folder that the running installer
 * belongs to stays while the installer runs. A harness that selects the folder it runs by the folder's name would run
 * the running installer's folder instead of the active one's when the name selects it, so then the running installer's
 * folder is left for deletion once the installer no longer needs its own files. A folder that cannot be deleted, such
 * as one whose file a process still has open on Windows, is left for a later install.
 * <p>
 * A running program that started from a folder that is deleted loses its runtime and can start no new process, so
 * before it deletes a folder the install asks the {@link ReleaseProbe} which programs run from it and reports them.
 * <p>
 * <b>Thread Safety:</b> This class is immutable, but it reads and deletes files that other processes may change; its
 * callers hold the harness lock.
 */
final class VersionFolders
{
	/**
	 * The most running programs that a sentence names.
	 */
	private static final int MAXIMUM_NAMED_PROGRAMS = 5;
	private final HarnessIntegration integration;
	private final HarnessInstallation installation;
	private final Waiting waiting;
	private final ReleaseProbe probe;

	/**
	 * Creates the version folders of a harness installation.
	 *
	 * @param integration  the harness's integration, which tells which version folder the harness runs
	 * @param installation the harness installation, whose home bounds every deletion
	 * @param waiting      creates the pauses between the retries of a deletion
	 * @param probe        lists the running programs, so that a deletion reports the ones that run from the folder
	 * @throws NullPointerException if any of the arguments are null
	 */
	VersionFolders(HarnessIntegration integration, HarnessInstallation installation, Waiting waiting,
		ReleaseProbe probe)
	{
		requireThat(integration, "integration").isNotNull();
		requireThat(installation, "installation").isNotNull();
		requireThat(waiting, "waiting").isNotNull();
		requireThat(probe, "probe").isNotNull();
		this.integration = integration;
		this.installation = installation;
		this.waiting = waiting;
		this.probe = probe;
	}

	/**
	 * Deletes every version folder other than the active version's and the running installer's, and also the running
	 * installer's when the harness would run it instead of the active one's. Before it deletes anything it asks which
	 * running programs run from a folder that it deletes, and reports each such folder with its programs.
	 *
	 * @param active  the version that the harness runs after the install
	 * @param running the plugin folder that the running installer belongs to
	 * @return the folders that were left, the programs that run from the folders that were deleted, and the running
	 * 	installer's folder when it is to be deleted
	 * @throws NullPointerException if any of the arguments are null
	 */
	FolderRetention retain(PluginVersion active, Path running)
	{
		requireThat(active, "active").isNotNull();
		requireThat(running, "running").isNotNull();
		List<String> warnings = new ArrayList<>();
		List<Path> deletions = new ArrayList<>();
		List<Path> exitDeletions = new ArrayList<>();
		Path runningFolder = real(running);
		for (Path folder : installation.versionCopyFolders())
		{
			if (!Files.isDirectory(folder, NOFOLLOW_LINKS))
				continue;
			try (DirectoryStream<Path> children = Files.newDirectoryStream(folder))
			{
				for (Path child : children)
				{
					if (!isUnneeded(folder, child, active, runningFolder))
						continue;
					if (child.equals(runningFolder))
						exitDeletions.add(child);
					else
						deletions.add(child);
				}
			}
			catch (IOException e)
			{
				warnings.add("The version folders in " + folder + " could not be listed (" + describe(e) + "); the " +
					"next install tries again.");
			}
		}
		warnings.addAll(runningFrom(deletions));
		for (Path child : deletions)
			delete(child, warnings);
		return new FolderRetention(warnings, exitDeletions);
	}

	/**
	 * Returns a sentence for each folder that a running program runs from.
	 *
	 * @param folders the folders that are about to be deleted
	 * @return the sentences, which tell what a program that started from the folder can no longer do and how to restart
	 * 	it; empty when no running program runs from any of the folders
	 */
	private List<String> runningFrom(List<Path> folders)
	{
		if (folders.isEmpty())
			return List.of();
		List<ReleaseProbe.RunningProgram> programs = probe.runningPrograms();
		List<String> sentences = new ArrayList<>();
		for (Path folder : folders)
		{
			Path absolute = folder.toAbsolutePath().normalize();
			Path actual = real(folder);
			List<String> users = new ArrayList<>();
			for (ReleaseProbe.RunningProgram program : programs)
			{
				Path executable = program.executable().toAbsolutePath().normalize();
				if (executable.startsWith(actual) || executable.startsWith(absolute))
					users.add(executable + " (process " + program.id() + ")");
			}
			if (users.isEmpty())
				continue;
			List<String> named = users;
			String more = "";
			if (users.size() > MAXIMUM_NAMED_PROGRAMS)
			{
				named = users.subList(0, MAXIMUM_NAMED_PROGRAMS);
				more = " and " + (users.size() - MAXIMUM_NAMED_PROGRAMS) + " more";
			}
			sentences.add("Programs still ran from the old version folder " + folder + " while CAT deleted it: " +
				String.join(", ", named) + more + ". A request server or runner that started from it can start no new " +
				"process; end the harness session that started it and start a new session, whose agent starts a new " +
				"request server.");
		}
		return sentences;
	}

	/**
	 * Indicates whether an entry of a folder that holds copies of the plugin versions is the copy of a version that
	 * the harness no longer needs, which is every version but the active one. A link is never one of CAT's copies.
	 * In a folder inside CAT's marketplace folder, which only the installer writes, every other entry is CAT's own, so a
	 * file, or a folder whose name names no plugin version, is what an earlier layout of the plugin left there.
	 * Elsewhere, an entry that is not a real directory, or whose name names no plugin version in that folder, is not one
	 * of CAT's copies.
	 *
	 * @param folder        the folder, one that the installation's layout declares
	 * @param child         the entry
	 * @param active        the version that the harness runs
	 * @param runningFolder the real path of the plugin folder that the running installer belongs to
	 * @return true if the entry is to be deleted
	 * @throws IOException if the entry's attributes cannot be read
	 */
	private boolean isUnneeded(Path folder, Path child, PluginVersion active, Path runningFolder) throws IOException
	{
		BasicFileAttributes attributes = Files.readAttributes(child, BasicFileAttributes.class, NOFOLLOW_LINKS);
		// Windows reports a junction as both a directory and "other"
		if (attributes.isSymbolicLink() || attributes.isOther())
			return false;
		boolean catOwned = folder.startsWith(installation.marketplaceRoot());
		if (!attributes.isDirectory())
			return catOwned;
		Optional<PluginVersion> version = installation.copiedVersion(folder, child.getFileName().toString());
		if (version.isEmpty())
			return catOwned;
		if (version.get().equals(active))
			return false;
		// The running installer's folder stays unless the harness would run it instead of the active version's
		return !child.equals(runningFolder) || integration.runsInstead(version.get(), active);
	}

	/**
	 * Deletes a version folder without following links, or notes that it was left.
	 *
	 * @param folder  the version folder
	 * @param warnings the sentences to which a note of a folder that was left is added
	 */
	private void delete(Path folder, List<String> warnings)
	{
		try
		{
			LinkSafeDeletion.delete(folder, installation.home(), waiting);
		}
		catch (IOException e)
		{
			warnings.add("The old version folder " + folder + " could not be deleted (" + describe(e) + "); the next " +
				"install tries again.");
		}
	}

	/**
	 * Describes why a file operation failed.
	 *
	 * @param failure the failure
	 * @return the description
	 */
	private static String describe(IOException failure)
	{
		if (failure instanceof AccessDeniedException denied)
			return "access to " + denied.getFile() + " was denied; a running CAT session may be using it";
		if (failure instanceof DirectoryNotEmptyException)
			return failure.getMessage() + " still holds files that are in use, perhaps by a running CAT session";
		if (failure instanceof FileSystemException system && system.getReason() != null)
			return system.getFile() + ": " + system.getReason();
		return FailureText.describe(failure);
	}

	/**
	 * Returns the real path of a file, or its absolute, normalized path when it does not exist.
	 *
	 * @param path the path
	 * @return the path to compare
	 */
	private static Path real(Path path)
	{
		try
		{
			return path.toRealPath();
		}
		catch (IOException _)
		{
			return path.toAbsolutePath().normalize();
		}
	}
}
