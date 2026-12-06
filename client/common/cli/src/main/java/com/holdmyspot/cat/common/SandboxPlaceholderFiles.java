package com.holdmyspot.cat.common;

import com.holdmyspot.cat.common.git.Git;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFilePermission;
import java.util.EnumSet;
import java.util.Set;

/**
 * Recognizes the empty files that Claude Code's sandbox leaves in a project, which CAT treats as absent.
 * <p>
 * While a sandboxed command runs, Claude Code's Linux sandbox keeps the command from writing each path that it
 * protects, such as {@code .claude/settings.json}, {@code .mcp.json} or {@code .bashrc}. For each such path that does
 * not exist, it creates an empty file that nobody may write, and it deletes the file only when the command ends, so a
 * command that outlives its turn, such as one that runs in the background, leaves the files in the project while the
 * session goes on. A placeholder file is a regular file that Git does not track, that is empty, and that nobody may
 * write. A Git checkout never creates such a file, so CAT counts it as absent, as it counts the character devices that
 * the sandbox shows the command itself.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 */
public final class SandboxPlaceholderFiles
{
	private static final Set<PosixFilePermission> WRITE_PERMISSIONS = EnumSet.of(PosixFilePermission.OWNER_WRITE,
		PosixFilePermission.GROUP_WRITE, PosixFilePermission.OTHERS_WRITE);
	/**
	 * The exit status of {@code git ls-files --error-unmatch} for a file that Git tracks.
	 */
	private static final int TRACKED = 0;
	/**
	 * The exit status of {@code git ls-files --error-unmatch} for a file that Git does not track.
	 */
	private static final int UNTRACKED = 1;
	/**
	 * The exit status of Git for every fatal error, including that no repository holds the directory.
	 */
	private static final int FATAL = 128;
	/**
	 * The start of the line that Git prints when no repository holds the directory. Git may print warning lines before
	 * it. Git's other fatal errors, such as a corrupt index or a repository that it refuses to read for its owner,
	 * print another line.
	 */
	private static final String NO_REPOSITORY_MESSAGE = "fatal: not a git repository";

	/**
	 * Prevents instantiation.
	 */
	private SandboxPlaceholderFiles()
	{
	}

	/**
	 * Indicates whether a file is a sandbox placeholder file, without following symbolic links.
	 *
	 * @param file a file
	 * @return {@code true} if {@code file} is a regular file that Git does not track, that is empty, and that nobody may
	 *   write; {@code false} if it is not, if it does not exist, or if its file system has no POSIX permissions, as on
	 *   Windows, where no such sandbox runs
	 * @throws NullPointerException if {@code file} is null
	 * @throws IOException          if the file's attributes cannot be read or Git fails
	 */
	public static boolean isPlaceholder(Path file) throws IOException
	{
		BasicFileAttributes attributes;
		try
		{
			attributes = Files.readAttributes(file, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
		}
		catch (NoSuchFileException _)
		{
			return false;
		}
		return isPlaceholder(file, attributes);
	}

	/**
	 * Indicates whether a file is a sandbox placeholder file.
	 *
	 * @param file       a file
	 * @param attributes the file's attributes, read without following symbolic links
	 * @return {@code true} if {@code file} is a regular file that Git does not track, that is empty, and that nobody may
	 *   write; {@code false} if it is not, or if its file system has no POSIX permissions, as on Windows, where no such
	 *   sandbox runs
	 * @throws NullPointerException if any of the arguments are null
	 * @throws IOException          if the file's mode cannot be read or Git fails
	 */
	public static boolean isPlaceholder(Path file, BasicFileAttributes attributes) throws IOException
	{
		return isPlaceholder(file, attributes, CodeLoadingVariables::start);
	}

	/**
	 * Indicates whether a file is a sandbox placeholder file, starting each Git process through a launcher.
	 *
	 * @param file       a file
	 * @param attributes the file's attributes, read without following symbolic links
	 * @param launcher   starts the configured Git process
	 * @return {@code true} if {@code file} is a regular file that Git does not track, that is empty, and that nobody may
	 *   write; {@code false} if it is not, or if its file system has no POSIX permissions, as on Windows, where no such
	 *   sandbox runs
	 * @throws NullPointerException if any of the arguments are null
	 * @throws IOException          if the file's mode cannot be read or Git fails
	 */
	public static boolean isPlaceholder(Path file, BasicFileAttributes attributes,
		ExecutableFiles.ProcessLauncher launcher) throws IOException
	{
		if (!attributes.isRegularFile() || attributes.size() != 0)
			return false;
		PosixFileAttributeView view = Files.getFileAttributeView(file, PosixFileAttributeView.class,
			LinkOption.NOFOLLOW_LINKS);
		if (view == null)
			return false;
		Set<PosixFilePermission> mode = view.readAttributes().permissions();
		// Only the few files that pass the checks before it cost a Git process
		return mode.stream().noneMatch(WRITE_PERMISSIONS::contains) && !isTracked(file, launcher);
	}

	/**
	 * Indicates whether Git tracks a file.
	 *
	 * @param file     a file
	 * @param launcher starts the configured Git process
	 * @return {@code true} if the repository that holds {@code file} tracks it; {@code false} if it does not, or if no
	 *   repository holds the file
	 * @throws IOException if Git fails for any other reason, such as a corrupt index or a repository that it refuses to
	 *                     read, because the file may then be tracked
	 */
	private static boolean isTracked(Path file, ExecutableFiles.ProcessLauncher launcher) throws IOException
	{
		Path absolute = file.toAbsolutePath();
		Git git = new Git(absolute.getParent(), launcher);
		Git.Outcome outcome = git.outcome("--literal-pathspecs", "ls-files", "--error-unmatch", "--",
			absolute.getFileName().toString());
		return switch (outcome.status())
		{
			case TRACKED -> true;
			case UNTRACKED -> false;
			case FATAL ->
			{
				if (outcome.output().lines().anyMatch(line -> line.startsWith(NO_REPOSITORY_MESSAGE)))
					yield false;
				throw new IOException("Git could not tell whether it tracks " + absolute + ": " +
					outcome.output().strip());
			}
			default -> throw new IOException("Git could not tell whether it tracks " + absolute + ": git ls-files " +
				"exited with status " + outcome.status() + ": " + outcome.output().strip());
		};
	}
}
