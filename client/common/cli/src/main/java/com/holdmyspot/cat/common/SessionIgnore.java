package com.holdmyspot.cat.common;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

import com.holdmyspot.cat.common.git.Git;
import com.holdmyspot.cat.common.secrets.SessionIgnoreAccess;
import com.holdmyspot.cat.common.secrets.SessionIgnoreSecrets;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.function.BooleanSupplier;

/**
 * Keeps the CAT session directories out of Git by adding them to the {@code .gitignore} of the project's root
 * directory.
 * <p>
 * CAT appends {@link #BLOCK}, a comment that names the plugin and the entry {@link #ENTRY}, when the project is in a
 * Git work tree whose ignore sources do not already ignore the CAT session directories. It never stages or commits the
 * change: the user commits it. Outside a Git work tree it writes nothing.
 * <p>
 * CAT never writes into {@code .gitignore}: it moves a new file over it. The new file holds the old content and CAT's
 * lines, and has the old file's permissions less those that the process's umask takes away. A reader in any process
 * sees the previous or the new content, never part of it.
 * A change that another program makes to the file while CAT replaces it is lost. Additions that several processes make
 * at once leave one entry, and each of those processes can tell its user that it added the entry.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe. Of the additions that the threads of one process make at once, one
 * adds the entry.
 */
public final class SessionIgnore
{
	static
	{
		SessionIgnoreSecrets.setSessionIgnoreAccess(new SessionIgnoreAccess()
		{
			@Override
			public GitQueries gitProcess(ExecutableFiles.ProcessLauncher launcher)
			{
				return SessionIgnore.gitProcess(launcher);
			}

			@Override
			public Optional<IgnoreNotice> ensure(Path projectRoot, GitQueries git, FileReplacer replacer,
				Runnable afterCheck)
			{
				return SessionIgnore.ensure(projectRoot, git, replacer, afterCheck);
			}
		});
	}

	/**
	 * The {@code .gitignore} entry that ignores the CAT session directories of the project.
	 */
	public static final String ENTRY = "/" + SessionDirectory.ROOT + "/";
	/**
	 * The lines that CAT appends to {@code .gitignore}, each ending with a line feed.
	 */
	public static final String BLOCK = "# Per-session files of the CAT plugin for Claude Code and Codex " +
		"(https://github.com/holdmyspot-com/cat)\n" + ENTRY + "\n";
	/**
	 * The file name of the ignore file that CAT changes.
	 */
	public static final String FILE_NAME = ".gitignore";
	/**
	 * Serializes this process's additions, so that a thread reads the {@code .gitignore} that another thread replaced,
	 * and one addition reports that it added the entry.
	 */
	private static final Object MONITOR = new Object();
	/**
	 * Answers {@link #ensure(Path, FileReplacer)}'s questions by running Git in the project, as every CAT session
	 * directory that a harness's hook or tool opens asks them.
	 */
	public static final GitQueries GIT_PROCESS = gitProcess(CodeLoadingVariables::start);

	/**
	 * Prevents instantiation.
	 */
	private SessionIgnore()
	{
	}

	/**
	 * Returns questions that run Git in the project, starting each Git process through a launcher.
	 *
	 * @param launcher starts the configured Git process
	 * @return the questions
	 * @throws NullPointerException if {@code launcher} is null
	 */
	private static GitQueries gitProcess(ExecutableFiles.ProcessLauncher launcher)
	{
		requireThat(launcher, "launcher").isNotNull();
		return new GitQueries()
		{
			@Override
			public int checkIgnore(Path directory, String path) throws IOException
			{
				return new Git(directory, launcher).status("check-ignore", "--quiet", "--no-index", path);
			}

			@Override
			public List<String> isInsideWorkTree(Path directory) throws IOException
			{
				return new Git(directory, launcher).lines("rev-parse", "--is-inside-work-tree");
			}
		};
	}

	/**
	 * Adds {@link #BLOCK} to the {@code .gitignore} of a project's root directory unless Git already ignores the CAT
	 * session directories there, or the project is not in a Git work tree.
	 *
	 * A project on a file system other than the default one, where Git cannot run, counts as outside a Git work tree. A
	 * {@code .gitignore} that is a link, one of several names of a file, or read-only stays unchanged, and the notice
	 * gives the line to add.
	 *
	 * @param projectRoot the project's root directory
	 * @param replacer    moves the new file over {@code .gitignore}
	 * @return the notice that CAT added the lines, or that it could not add them and why; empty if CAT changed nothing
	 *   because nothing needed to change
	 * @throws NullPointerException if any argument is null
	 */
	public static Optional<IgnoreNotice> ensure(Path projectRoot, FileReplacer replacer)
	{
		return ensure(projectRoot, GIT_PROCESS, replacer);
	}

	/**
	 * Adds {@link #BLOCK} to the {@code .gitignore} of a project's root directory, as
	 * {@link #ensure(Path, FileReplacer)} does, deciding from the answers that a given Git gives.
	 *
	 * @param projectRoot the project's root directory
	 * @param git         answers what Git ignores in the project and whether the project is in a work tree
	 * @param replacer    moves the new file over {@code .gitignore}
	 * @return the notice that CAT added the lines, or that it could not add them and why; empty if CAT changed nothing
	 *   because nothing needed to change
	 * @throws NullPointerException if any argument is null
	 */
	static Optional<IgnoreNotice> ensure(Path projectRoot, GitQueries git, FileReplacer replacer)
	{
		return ensure(projectRoot, git, replacer, () -> {});
	}

	/**
	 * Adds {@link #BLOCK} as {@link #ensure(Path, GitQueries, FileReplacer)} does.
	 *
	 * @param projectRoot the project's root directory
	 * @param git         answers about the project
	 * @param replacer    moves the new file over {@code .gitignore}
	 * @param afterCheck  runs after the check of {@code .gitignore} and before its change
	 * @return the notice, or empty if CAT changed nothing because nothing needed to change
	 * @throws NullPointerException if any argument is null
	 */
	private static Optional<IgnoreNotice> ensure(Path projectRoot, GitQueries git, FileReplacer replacer,
		Runnable afterCheck)
	{
		requireThat(projectRoot, "projectRoot").isNotNull();
		requireThat(git, "git").isNotNull();
		requireThat(replacer, "replacer").isNotNull();
		// Git runs in a directory of the default file system only
		if (!projectRoot.getFileSystem().equals(FileSystems.getDefault()))
			return Optional.empty();
		Path project = projectRoot.toAbsolutePath().normalize();
		Path file = project.resolve(FILE_NAME);
		Integer status;
		try
		{
			status = git.checkIgnore(project, SessionDirectory.ROOT + "/probe");
		}
		catch (IOException _)
		{
			// Git cannot start, so the project is not in a Git work tree that CAT can inspect
			status = null;
		}
		Action action = decide(status, () -> isInsideWorkTree(git, project));
		if (action == Action.NOTHING)
			return Optional.empty();
		if (action == Action.REPORT_UNKNOWN)
		{
			return Optional.of(failure(file, "Git could not tell whether it ignores " + SessionDirectory.ROOT +
				" (git check-ignore exited with status " + status + ")"));
		}
		try
		{
			if (!append(project, replacer, afterCheck))
				return Optional.empty();
		}
		catch (IOException e)
		{
			return Optional.of(failure(file, describe(e)));
		}
		String added = "CAT added " + ENTRY + " to " + file + " so that its per-session files stay out of Git.";
		return Optional.of(new IgnoreNotice(added + " Commit the change when convenient.",
			added + " Tell the user that this change is theirs to commit; do not stage or commit it."));
	}

	/**
	 * Decides what CAT does about a project's {@code .gitignore} from what Git said about the project.
	 *
	 * @param checkIgnoreStatus the exit status of {@code git check-ignore --quiet --no-index} for a path in the CAT
	 *   session directories, or {@code null} if Git cannot start
	 * @param insideWorkTree    tells whether Git reports that the project is inside a work tree; it is consulted only
	 *   when {@code checkIgnoreStatus} is neither {@code 0} nor {@code 1}
	 * @return what CAT does
	 * @throws NullPointerException if {@code insideWorkTree} is null
	 */
	public static Action decide(Integer checkIgnoreStatus, BooleanSupplier insideWorkTree)
	{
		requireThat(insideWorkTree, "insideWorkTree").isNotNull();
		if (checkIgnoreStatus == null || checkIgnoreStatus == 0)
			return Action.NOTHING;
		if (checkIgnoreStatus == 1)
			return Action.ADD_ENTRY;
		if (insideWorkTree.getAsBoolean())
			return Action.REPORT_UNKNOWN;
		return Action.NOTHING;
	}

	/**
	 * Indicates whether a text is a {@code .gitignore} content followed by {@link #BLOCK}, as
	 * {@link #ensure(Path, FileReplacer)} appends it.
	 *
	 * @param before the content before CAT appended the lines, empty if the file did not exist
	 * @param after the current content
	 * @return {@code true} if {@code after} is {@code before}, ended with a line feed if it was not empty, followed by
	 *   {@link #BLOCK}, ignoring the difference between CRLF and LF line endings
	 * @throws NullPointerException if any argument is null
	 */
	public static boolean isAppended(String before, String after)
	{
		requireThat(before, "before").isNotNull();
		requireThat(after, "after").isNotNull();
		String original = before.replace("\r\n", "\n");
		if (!original.isEmpty() && !original.endsWith("\n"))
			original += "\n";
		return after.replace("\r\n", "\n").equals(original + BLOCK);
	}

	/**
	 * Indicates whether a directory is in a Git work tree.
	 *
	 * @param git       answers whether the directory is in a work tree
	 * @param directory the directory
	 * @return {@code true} if Git reports that the directory is inside a work tree
	 */
	private static boolean isInsideWorkTree(GitQueries git, Path directory)
	{
		try
		{
			List<String> lines = git.isInsideWorkTree(directory);
			return lines.equals(List.of("true"));
		}
		catch (IOException _)
		{
			return false;
		}
	}

	/**
	 * Appends {@link #BLOCK} to a project's {@code .gitignore} unless one of its lines is {@link #ENTRY}.
	 *
	 * @param project    the project's root directory
	 * @param replacer   moves the new file over {@code .gitignore}
	 * @param afterCheck runs after the check of the file and before its change
	 * @return {@code true} if this call appended the lines
	 * @throws IOException if the file is not a regular file, is one of several names of a file, is read-only, or cannot
	 *                     be inspected, read or replaced
	 */
	private static boolean append(Path project, FileReplacer replacer, Runnable afterCheck) throws IOException
	{
		Path file = project.resolve(FILE_NAME);
		synchronized (MONITOR)
		{
			return new LinkFreeFolder(project, replacer).rewrite(file, content ->
			{
				// Checked after the read: a second name of another file that the read met is then still in place, so that
				// file's content is not copied into the project
				requireOwnContent(file);
				afterCheck.run();
				return withBlock(content);
			});
		}
	}

	/**
	 * Refuses an ignore file that is not the project's to change: a sandboxed session can make {@code .gitignore} a
	 * second name of a file that the session may not write, and its user can make it read-only.
	 *
	 * @param file the ignore file, which may be missing
	 * @throws IOException if the file is one of several names of a file, is read-only, or cannot be inspected
	 */
	private static void requireOwnContent(Path file) throws IOException
	{
		if (!Files.isRegularFile(file, NOFOLLOW_LINKS))
			return;
		if (FileLinks.linkCount(file) != 1)
			throw new IOException("the file has another name (a hard link), and CAT does not change it");
		// Replacing a file needs no permission to write it, so this keeps a file that its user protected
		if (!Files.isWritable(file))
			throw new IOException("the file is read-only, and CAT does not change it");
	}

	/**
	 * Returns an ignore file's content followed by {@link #BLOCK}.
	 *
	 * @param content the file's content
	 * @return the new content, or empty if a line of the content is {@link #ENTRY}
	 */
	private static Optional<byte[]> withBlock(byte[] content)
	{
		for (String line : new String(content, UTF_8).split("\n", -1))
		{
			if (line.strip().equals(ENTRY))
				return Optional.empty();
		}
		// The old content is kept byte for byte, whatever its encoding
		ByteArrayOutputStream changed = new ByteArrayOutputStream();
		changed.writeBytes(content);
		if (content.length > 0 && content[content.length - 1] != '\n')
			changed.write('\n');
		changed.writeBytes(BLOCK.getBytes(UTF_8));
		return Optional.of(changed.toByteArray());
	}

	/**
	 * Returns the notice that CAT could not add the lines.
	 *
	 * @param file the ignore file
	 * @param cause why CAT could not add them
	 * @return the notice
	 */
	private static IgnoreNotice failure(Path file, String cause)
	{
		String failed = "CAT could not add " + ENTRY + " to " + file + ": " + cause + ". Until that file holds the " +
			"line " + ENTRY + ", Git lists CAT's per-session files as untracked.";
		return new IgnoreNotice(failed, failed + " Tell the user; do not change that file yourself.");
	}

	/**
	 * Describes a failure in one line.
	 *
	 * @param failure the failure
	 * @return the failure's type and message, without line breaks
	 */
	private static String describe(IOException failure)
	{
		String description = failure.getClass().getSimpleName();
		String message = failure.getMessage();
		if (message != null)
			description += ": " + message;
		return description.replaceAll("\\R", " ");
	}

	/**
	 * The questions that {@link #ensure(Path, FileReplacer)} asks Git about a project, each answered as Git answers it.
	 */
	public interface GitQueries
	{
		/**
		 * Returns how {@code git check-ignore --quiet --no-index <path>} exits in a directory: {@code 0} if Git ignores
		 * the path, {@code 1} if it does not, and another status if Git fails.
		 *
		 * @param directory the directory that Git runs in
		 * @param path      the path, relative to {@code directory}, to check
		 * @return Git's exit status
		 * @throws IOException if Git cannot start
		 */
		int checkIgnore(Path directory, String path) throws IOException;

		/**
		 * Returns what {@code git rev-parse --is-inside-work-tree} prints in a directory: {@code true} inside a work
		 * tree and {@code false} elsewhere in a repository.
		 *
		 * @param directory the directory that Git runs in
		 * @return the lines of Git's output
		 * @throws IOException if Git cannot start or fails, such as outside any repository
		 */
		List<String> isInsideWorkTree(Path directory) throws IOException;
	}

	/**
	 * What CAT does about a project's {@code .gitignore}.
	 */
	public enum Action
	{
		/**
		 * CAT leaves {@code .gitignore} alone and tells nothing: Git already ignores the CAT session directories, or
		 * the project is not in a Git work tree that CAT can inspect.
		 */
		NOTHING,
		/**
		 * CAT adds {@link #BLOCK} to {@code .gitignore}, unless a line of the file is already {@link #ENTRY}.
		 */
		ADD_ENTRY,
		/**
		 * CAT leaves {@code .gitignore} alone and tells that Git could not say whether it ignores the CAT session
		 * directories in a work tree.
		 */
		REPORT_UNKNOWN
	}

	/**
	 * What CAT tells about the lines that it added to a project's {@code .gitignore}, or could not add, in the form for
	 * each reader.
	 *
	 * @param forUser the text for a channel that only the user sees, such as a hook's {@code systemMessage}
	 * @param forAgent the text for a channel that an agent reads, such as a command's output; it tells the agent that
	 *   the change is the user's to commit and not the agent's
	 */
	public record IgnoreNotice(String forUser, String forAgent)
	{
		/**
		 * Creates a notice.
		 *
		 * @param forUser the text for a channel that only the user sees
		 * @param forAgent the text for a channel that an agent reads
		 * @throws NullPointerException if any argument is null
		 */
		public IgnoreNotice
		{
			requireThat(forUser, "forUser").isNotNull();
			requireThat(forAgent, "forAgent").isNotNull();
		}
	}
}
