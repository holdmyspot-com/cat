package com.holdmyspot.cat.common.runner;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static java.nio.file.StandardCopyOption.ATOMIC_MOVE;
import static java.nio.file.StandardCopyOption.REPLACE_EXISTING;

import com.holdmyspot.cat.common.PortablePaths;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.runner.policy.RealPaths;
import com.holdmyspot.cat.common.runner.policy.SessionRefusedException;
import java.io.IOException;
import java.nio.file.AccessDeniedException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.FileSystemException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Copies or moves a session folder to where its requester reads it, leaving out links, private session storage, and
 * the project files that the child's sandbox kept it from changing.
 */
public final class ResultsCopy
{
	/**
	 * The directory of a session folder that holds the child's isolated home, which is never copied.
	 */
	private static final String SESSION_HOME = "home";
	/**
	 * The directory of a session folder that holds the copy of the project that the child worked in.
	 */
	private static final String SESSION_PROJECT = "project";
	/**
	 * The directory of a session folder that holds the copy of the project as it was before the child's first turn.
	 */
	private static final String SESSION_INITIAL_PROJECT = "initial-project";
	/**
	 * The manifest of a nested session, which {@link #copy(Path, Path, String, Path)} writes after the rest of the nested
	 * session.
	 */
	private static final Path MANIFEST = Path.of(NestedSessionManager.CONTROL_DIRECTORY,
		NestedSessionManager.MANIFEST_FILE);
	private static final String SESSION_ARTIFACTS = "artifacts";
	private static final String SESSION_TRANSCRIPTS = "session-transcripts";
	private static final Path CHECKPOINT = Path.of(NestedSessionManager.CONTROL_DIRECTORY,
		NestedSessionManager.TURN_CHECKPOINT_FILE);
	private static final Path BRIDGE_TRANSCRIPT = Path.of(NestedSessionReceipt.BRIDGE_TRANSCRIPT);
	private static final Set<Path> IMMUTABLE_METADATA = Set.of(Path.of(".lock"), Path.of(NestedSessionLaunch.FILE_NAME));
	private static final Pattern TURN_EVIDENCE =
		Pattern.compile("turn-([1-9][0-9]{0,9})[.](?:events|stderr|reply[.]json)");
	/**
	 * The runner-owned slots relative to the session folder.
	 */
	private static final Path PRIVATE_SLOTS = Path.of(SessionRequestAccess.REQUESTED_SLOTS);
	/**
	 * The directories of a nested session that {@link #copyTurn(Path, Path)} replaces.
	 */
	private static final Set<String> TURN_COPIES = Set.of(SESSION_PROJECT, SESSION_INITIAL_PROJECT);

	/**
	 * How the copy of a session folder ended.
	 *
	 * @param incomplete the message that names each file that could not be copied with the failure that stopped it and
	 *                   says that the results copy is incomplete, or empty if the nested session was copied in full,
	 *                   apart from what the copier's sandbox protects
	 * @param skipped    the paths, relative to the nested session, that the copier's sandbox refused to let the copy
	 *                   write
	 */
	public record Result(Optional<String> incomplete, List<String> skipped)
	{
		/**
		 * Creates a result.
		 *
		 * @param incomplete the message that names each file that could not be copied, or empty
		 * @param skipped    the paths, relative to the nested session, that the copy skipped
		 * @throws NullPointerException if {@code incomplete} or {@code skipped} are null
		 */
		public Result
		{
			requireThat(incomplete, "incomplete").isNotNull();
			skipped = List.copyOf(skipped);
		}
	}

	/**
	 * Renames a file or a directory to a path that does not exist yet, in one step of the file system.
	 */
	@FunctionalInterface
	public interface Mover
	{
		/**
		 * Renames a file or a directory to a path that does not exist yet. A rename that fails leaves the file or directory
		 * where it was.
		 *
		 * @param source the file or directory
		 * @param target its new path, whose parent exists
		 * @throws AtomicMoveNotSupportedException if {@code source} and {@code target} are on different file systems
		 * @throws IOException                     if the file or directory cannot be renamed
		 */
		void move(Path source, Path target) throws IOException;

		/**
		 * Returns the mover that renames with the file system's atomic rename.
		 *
		 * @return the mover
		 */
		static Mover rename()
		{
			return (source, target) -> Files.move(source, target, ATOMIC_MOVE);
		}
	}

	/**
	 * Copies a session folder into {@code target}, leaving out links, the isolated home, private slots and project files
	 * that the child's sandbox kept it from changing. A file or folder that the copier's sandbox refuses to write is
	 * skipped without a message and listed in the result. Any other file or folder that cannot be copied is left out and
	 * reported with the failure that stopped it, and the copy goes on with the rest of the nested session, so that one
	 * such file costs the requester neither the nested session's project nor its other evidence. The failure is reported,
	 * not thrown, so that it does not hide the session's outcome. Only a session folder whose own folder cannot be read,
	 * or a copy whose own folder cannot be created, ends the copy at once.
	 * <p>
	 * The session that the copy is for can write the folder that receives it, so the copy creates each folder below
	 * {@code target} itself and writes no file where something already lies: a file, folder or link that lies where the
	 * copy would create a folder or file is left as it is and reported like any other failure. A link in place of
	 * {@code target} ends the copy at once.
	 *
	 * @param source the session folder
	 * @param target the copy, which need not exist
	 * @return how the copy ended
	 * @throws NullPointerException if {@code source} or {@code target} are null
	 */
	public static Result copy(Path source, Path target)
	{
		return copy(source, target, CopyProgress.silent());
	}

	/**
	 * Copies a session folder as {@link #copy(Path, Path)} does and counts each file that it copies in a progress.
	 *
	 * @param source   the session folder
	 * @param target   the copy, which need not exist
	 * @param progress counts each file that the copy writes
	 * @return how the copy ended
	 * @throws NullPointerException if any of the arguments are null
	 */
	public static Result copy(Path source, Path target, CopyProgress progress)
	{
		requireThat(source, "source").isNotNull();
		requireThat(target, "target").isNotNull();
		requireThat(progress, "progress").isNotNull();
		return transfer(source, target, _ -> true, true, -1, Optional.empty(), progress);
	}

	/**
	 * Moves a session folder into {@code target}: it takes what {@link #copy(Path, Path)} would copy and leaves the rest,
	 * such as the isolated home, the links and the nested session's manifest, in the session folder. The manifest is
	 * copied, so that the session folder keeps the record of its processes until it is deleted. Each directory whose
	 * contents all move, and whose place in {@code target} does not exist yet, is renamed whole in one step; the other
	 * directories are created in {@code target}, and each of their files and directories is renamed on its own. A rename
	 * that fails, such as one between two file systems, leaves its file or directory where it was, and the move copies
	 * it instead, counting each copied file in a progress, as {@link #copy(Path, Path)} does, so that what the move
	 * renamed and what it copied together hold the whole copy. As {@link #copy(Path, Path)} does, the move creates each
	 * folder below {@code target} itself and replaces nothing that already lies there. The caller makes sure that no
	 * process changes the session folder while the move runs.
	 *
	 * @param source   the session folder
	 * @param target   the place of its contents, which need not exist
	 * @param mover    renames a file or directory
	 * @param progress counts each file that the move copies instead of renaming
	 * @return how the move ended
	 * @throws NullPointerException if any of the arguments are null
	 */
	public static Result move(Path source, Path target, Mover mover, CopyProgress progress)
	{
		requireThat(source, "source").isNotNull();
		requireThat(target, "target").isNotNull();
		requireThat(mover, "mover").isNotNull();
		requireThat(progress, "progress").isNotNull();
		return transfer(source, target, _ -> true, true, -1, Optional.of(mover), progress);
	}

	/**
	 * Copies a session folder as {@link #copy(Path, Path)} does and gives the copy the identifier under which it is kept
	 * and the project that its requester named. The nested session's runner ran the session in the copy of that project
	 * that the request carried, so the copy's manifest names the requester's project instead, as the manifest of a nested
	 * session that the requester started itself would, and a removal of the requester's nested sessions by their project
	 * finds it. The copy's manifest appears last and whole, already naming {@code id}, so that a process that lists the
	 * results folder while the copy is under way never reads a manifest that is partial or names the nested session's
	 * slot.
	 *
	 * @param source  the session folder
	 * @param target  the copy, which need not exist
	 * @param id      the identifier under which the copy is kept
	 * @param project the project that the requester named
	 * @return how the copy ended
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code id} is not a slot ID
	 * @throws IOException              if the nested session's manifest is malformed or cannot be written
	 */
	public static Result copy(Path source, Path target, String id, Path project) throws IOException
	{
		return copy(source, target, id, project, CopyProgress.silent());
	}

	/**
	 * Copies a session folder as {@link #copy(Path, Path, String, Path)} does and counts each file that it copies in a
	 * progress.
	 *
	 * @param source   the session folder
	 * @param target   the copy, which need not exist
	 * @param id       the identifier under which the copy is kept
	 * @param project  the project that the requester named
	 * @param progress counts each file that the copy writes
	 * @return how the copy ended
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code id} is not a slot ID
	 * @throws IOException              if the nested session's manifest is malformed or cannot be written
	 */
	public static Result copy(Path source, Path target, String id, Path project, CopyProgress progress)
		throws IOException
	{
		requireThat(progress, "progress").isNotNull();
		return transferResumed(source, target, id, project, -1, Optional.empty(), progress);
	}

	/**
	 * Moves a session folder as {@link #move(Path, Path, Mover, CopyProgress)} does, and writes the manifest that
	 * {@link #copy(Path, Path, String, Path)} writes, naming {@code id} and {@code project}, after everything else.
	 *
	 * @param source   the session folder
	 * @param target   the place of its contents, which need not exist
	 * @param id       the identifier under which the session's results are kept
	 * @param project  the project that the requester named
	 * @param mover    renames a file or directory
	 * @param progress counts each file that the move copies instead of renaming
	 * @return how the move ended
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code id} is not a slot ID
	 * @throws IOException              if the nested session's manifest is malformed or cannot be written
	 */
	public static Result move(Path source, Path target, String id, Path project, Mover mover, CopyProgress progress)
		throws IOException
	{
		requireThat(mover, "mover").isNotNull();
		requireThat(progress, "progress").isNotNull();
		return transferResumed(source, target, id, project, -1, Optional.of(mover), progress);
	}

	/**
	 * Publishes a session's results under the identifier and project of its requester. A guarded resume's completed
	 * prefix's immutable evidence can already be present, and the turn checkpoint and bridge transcript advance to the
	 * resumed phase.
	 *
	 * @param source        the broker's settled results copy
	 * @param target        the copy in the requester's results directory
	 * @param id            the original harness session identifier
	 * @param project       the project named by the request
	 * @param previousTurns the number of turns in the validated claim, or -1 for an ordinary copy
	 * @param mover         renames each file or directory that moves, or empty to copy them
	 * @param progress      counts each file that the copy writes
	 * @return how the copy ended
	 * @throws IOException if the manifest is malformed or cannot be written
	 */
	static Result transferResumed(Path source, Path target, String id, Path project, int previousTurns,
		Optional<Mover> mover, CopyProgress progress) throws IOException
	{
		requireThat(source, "source").isNotNull();
		requireThat(target, "target").isNotNull();
		requireThat(id, "id").isNotNull();
		requireThat(project, "project").isNotNull();
		Result result = transfer(source, target, relative -> !relative.equals(MANIFEST), false, previousTurns, mover,
			progress);
		NestedSessionManager.copyManifest(source, target, id, project);
		return result;
	}

	/**
	 * Replaces a nested session's project, initial project and native session transcripts with those of another nested
	 * session, which the requester reads while the other nested session's harness session is still working. Other
	 * artifacts remain untouched. A link in place of one of the replaced folders is removed, as
	 * {@link #deleteTurnCopies(Path)} removes it.
	 *
	 * @param source the nested session whose turn evidence is copied
	 * @param target the nested session that receives it, which need not exist
	 * @return the immutable list of relative project paths the copier skipped because its sandbox refused the writes
	 * @throws NullPointerException if {@code source} or {@code target} are null
	 * @throws IOException          if a link lies in place of the target or of its artifacts folder, the target's
	 *                              earlier copy cannot be removed, or a file cannot be copied
	 */
	public static List<String> copyTurn(Path source, Path target) throws IOException
	{
		requireThat(source, "source").isNotNull();
		requireThat(target, "target").isNotNull();
		deleteTurnCopies(target);
		ResultsCopier copier = new ResultsCopier(source, target, ResultsCopy::includesTurnPath,
			ResultsCopy::isRequiredTurnPath, false, false, new HashSet<>(), -1, Optional.empty(), CopyProgress.silent());
		Files.walkFileTree(source, copier);
		return List.copyOf(copier.skipped);
	}

	/**
	 * Publishes a completed turn and the selected project directory's symbolic-link declarations.
	 *
	 * @param source the nested session whose turn completed
	 * @param target the session result directory
	 * @param name the selected directory name relative to the nested session's project
	 * @return the relative project paths whose copy the sandbox refused
	 * @throws IOException if turn evidence or its link declarations cannot be published
	 */
	public static List<String> copyTurn(Path source, Path target, Path name) throws IOException
	{
		requireThat(name, "name").isNotNull();
		if (!ResultProjectLinks.isDirectoryName(name.toString()))
			throw new IllegalArgumentException("Expected a single project directory name: " + name);
		List<String> skipped = copyTurn(source, target);
		ResultProjectLinks.capture(source, target, name);
		return skipped;
	}

	/**
	 * Removes the project, initial project, session transcript and project link declaration copies from a nested
	 * session's copy, so that a copy of the whole nested session can follow. A link that lies in place of one of them is
	 * removed itself, and what it leads to is left as it is. It removes nothing while a link, one to nothing included,
	 * lies in place of the nested session's copy or of its artifacts folder: whoever can write the copy could otherwise
	 * lead the removal, or the copy that follows it, outside it.
	 *
	 * @param sessionFolder the nested session's copy
	 * @throws NullPointerException    if {@code sessionFolder} is null
	 * @throws SessionRefusedException if a link lies in place of the nested session's copy or of its artifacts folder
	 * @throws IOException             if a file cannot be removed or inspected
	 */
	public static void deleteTurnCopies(Path sessionFolder) throws IOException
	{
		requireThat(sessionFolder, "sessionFolder").isNotNull();
		requireNoLinks(List.of(sessionFolder, sessionFolder.resolve(SESSION_ARTIFACTS)));
		for (Path folder : replacedTurnFolders(sessionFolder))
		{
			// A link, a Windows junction included, is removed itself, and what it leads to is left as it is
			if (RealPaths.isLink(folder))
				Files.delete(folder);
			else
				TemporaryDirectories.deleteRecursively(folder);
		}
	}

	/**
	 * Refuses a turn copy in which a link takes the place of the copy or of any folder of it that holds a turn's
	 * evidence, including a folder whose link {@link #deleteTurnCopies(Path)} would remove.
	 *
	 * @param sessionFolder the nested session's copy
	 * @throws SessionRefusedException if a link lies in place of the copy or of such a folder of it
	 * @throws IOException             if a folder cannot be inspected
	 */
	static void requireNoLinkedTurnFolder(Path sessionFolder) throws IOException
	{
		List<Path> folders = new ArrayList<>(List.of(sessionFolder, sessionFolder.resolve(SESSION_ARTIFACTS)));
		folders.addAll(replacedTurnFolders(sessionFolder));
		requireNoLinks(folders);
	}

	/**
	 * Lists the folders of a nested session's copy that a copy of a turn replaces.
	 *
	 * @param sessionFolder the nested session's copy
	 * @return the folders
	 */
	private static List<Path> replacedTurnFolders(Path sessionFolder)
	{
		return List.of(sessionFolder.resolve(SESSION_PROJECT), sessionFolder.resolve(SESSION_INITIAL_PROJECT),
			sessionFolder.resolve(SESSION_ARTIFACTS).resolve(SESSION_TRANSCRIPTS),
			sessionFolder.resolve(ResultProjectLinks.DIRECTORY));
	}

	/**
	 * Refuses links in place of folders of a turn copy.
	 *
	 * @param folders the folders, each after the folders of the list that hold it
	 * @throws SessionRefusedException if a link lies in place of one of them
	 * @throws IOException             if a folder cannot be inspected
	 */
	private static void requireNoLinks(List<Path> folders) throws IOException
	{
		for (Path folder : folders)
		{
			if (RealPaths.isLink(folder))
			{
				throw new SessionRefusedException("CAT follows no link in place of a folder of a turn copy, so it neither " +
					"removes nor writes anything through this one: " + folder);
			}
		}
	}

	/**
	 * Indicates whether a path belongs to the evidence that changes during a turn.
	 *
	 * @param relative the path relative to the nested session
	 * @return whether the path is a project, initial project, artifacts directory or session transcript
	 */
	private static boolean includesTurnPath(Path relative)
	{
		if (relative.toString().isEmpty())
			return true;
		String first = relative.getName(0).toString();
		return relative.startsWith(ResultProjectLinks.DIRECTORY) || TURN_COPIES.contains(first) ||
			first.equals(SESSION_ARTIFACTS) &&
			(relative.getNameCount() == 1 || relative.getName(1).toString().equals(SESSION_TRANSCRIPTS));
	}

	/**
	 * Indicates whether a copy failure must abort turn evidence publication.
	 *
	 * @param relative the path relative to the nested session
	 * @return whether the path holds a native session transcript or a draft link declaration
	 */
	private static boolean isRequiredTurnPath(Path relative)
	{
		return relative.startsWith(ResultProjectLinks.DIRECTORY) ||
			relative.getNameCount() == 1 && relative.getName(0).toString().equals(SESSION_ARTIFACTS) ||
			relative.getNameCount() >= 2 && relative.getName(0).toString().equals(SESSION_ARTIFACTS) &&
				relative.getName(1).toString().equals(SESSION_TRANSCRIPTS);
	}

	/**
	 * Copies or moves the directories of a session folder that a filter accepts.
	 *
	 * @param source        the session folder
	 * @param target        the copy, which need not exist
	 * @param included      accepts the name of each directory directly below the nested session that the copy includes
	 * @param intoNewFolders indicates whether the copy creates each folder below {@code target} itself, rather than
	 *                       accepting folders that exist already
	 * @param previousTurns the turn count of a guarded resume, or -1 for an ordinary copy
	 * @param mover         renames each file or directory that moves, or empty to copy them
	 * @param progress      counts each file that the copy writes
	 * @return how the copy ended
	 */
	private static Result transfer(Path source, Path target, Predicate<Path> included, boolean intoNewFolders,
		int previousTurns, Optional<Mover> mover, CopyProgress progress)
	{
		ResultsCopier copier = new ResultsCopier(source, target, included,
			relative -> relative.startsWith(ResultProjectLinks.DIRECTORY), true, intoNewFolders, new HashSet<>(),
			previousTurns, mover, progress);
		try
		{
			Files.walkFileTree(source, copier);
		}
		catch (IOException e)
		{
			copier.failures.add(failure(copier.attempted, e));
		}
		if (copier.failures.isEmpty())
			return new Result(Optional.empty(), copier.skipped);
		return new Result(Optional.of(incompleteCopy(copier.failures, target)), copier.skipped);
	}

	/**
	 * Creates a folder below the folder that receives results, with each folder between the two, and accepts none that
	 * the caller did not create: the session that the results are for can write there, so a folder or link that already
	 * lies there could lead a later write to a place that this session may not write.
	 *
	 * @param root    the folder that receives the results
	 * @param folder  a folder below {@code root}
	 * @param created the folders below {@code root} that the caller created so far, to which this method adds
	 * @throws IOException if something that the caller did not create lies where a folder goes, or a folder cannot be
	 *                     created
	 */
	static void createNewFolders(Path root, Path folder, Set<Path> created) throws IOException
	{
		if (folder.equals(root) || created.contains(folder))
			return;
		createNewFolders(root, folder.getParent(), created);
		try
		{
			Files.createDirectory(folder);
		}
		catch (FileAlreadyExistsException e)
		{
			throw new IOException("CAT creates each folder of a results copy itself, and something already lies there: " +
				folder, e);
		}
		created.add(folder);
	}

	/**
	 * Indicates whether a failure is the sandbox of the process that copies refusing to let it write.
	 *
	 * @param failure the failure
	 * @return {@code true} if the operating system refused the operation for lack of permission
	 */
	private static boolean isPermissionRefusal(IOException failure)
	{
		return failure instanceof AccessDeniedException ||
			failure instanceof FileSystemException e && "Operation not permitted".equals(e.getReason());
	}

	/**
	 * Describes a file that could not be copied.
	 *
	 * @param file    the file or folder of the copy that could not be written
	 * @param failure the failure that stopped it, which names the file that it concerns, the copy's or the session
	 *                folder's, and the system's reason
	 * @return the description
	 */
	private static String failure(Path file, IOException failure)
	{
		return "The file " + file + " could not be copied: " + failure + ".";
	}

	/**
	 * Returns the message that says a results copy is incomplete.
	 *
	 * @param failures the description of each file that could not be copied
	 * @param target   the results copy
	 * @return the message
	 */
	private static String incompleteCopy(List<String> failures, Path target)
	{
		return String.join("\n", failures) + "\nThe results copy at " + target + " is incomplete.";
	}

	/**
	 * Copies or moves a session folder's directories and regular files, skips what the copier's sandbox refuses to
	 * write, and remembers which copy it attempted last. A copier that goes on past failures leaves out each other file
	 * or folder that cannot be copied and remembers why; any other copier stops at the first.
	 * <p>
	 * A copier that moves visits each directory before it acts on it: it learns whether anything in the directory stays
	 * in the session folder, and only then renames the directory whole or creates it in the copy and moves its contents
	 * one by one.
	 * <p>
	 * <b>Thread Safety:</b> This class is not thread-safe.
	 */
	private static final class ResultsCopier extends SimpleFileVisitor<Path>
	{
		/**
		 * The files and folders of the nested session, relative to it, that the child's sandbox kept it from changing, so
		 * that they equal the initial project's and nothing reads them from a session folder. The copy leaves them out
		 * because the requester's own sandbox can refuse to write them, as Claude Code's does for its settings and a
		 * project's Git configuration and hooks, and a child is never allowed more than its parent: it would otherwise
		 * change a file that the parent cannot. A copier outside that sandbox must not write them where the requester reads
		 * the nested session either, which would let the child write where the requester's sandbox forbids it.
		 */
		private static final Set<Path> UNCHANGED = ProtectedProjectFiles.paths().stream().
			map(path -> Path.of(SESSION_PROJECT).resolve(path)).collect(Collectors.toUnmodifiableSet());
		/**
		 * The session folder that is copied.
		 */
		private final Path source;
		/**
		 * The results copy.
		 */
		private final Path target;
		/**
		 * Accepts the name of each directory directly below the nested session that the copy includes.
		 */
		private final Predicate<Path> included;
		private final Predicate<Path> required;
		/**
		 * Indicates whether a file or folder that cannot be copied is left out, rather than ending the copy, unless
		 * {@link #required} accepts it.
		 */
		private final boolean goesOnPastFailures;
		/**
		 * Indicates whether the copier creates each folder below the copy's own folder itself, rather than accepting
		 * folders that exist already.
		 */
		private final boolean intoNewFolders;
		/**
		 * The folders below the copy's own folder that the copier and the copiers that replace its renames created.
		 */
		private final Set<Path> createdFolders;
		private final int previousTurns;
		/**
		 * Renames each file or directory that moves, or empty if the copier copies.
		 */
		private final Optional<Mover> mover;
		/**
		 * Counts each file that the copy writes.
		 */
		private final CopyProgress progress;
		/**
		 * The paths, relative to the nested session, that the copier's sandbox refused to let the copy write.
		 */
		private final List<String> skipped = new ArrayList<>();
		/**
		 * The description of each file or folder that was left out because it could not be copied.
		 */
		private final List<String> failures = new ArrayList<>();
		/**
		 * The directories that a copier that moves has entered and not yet left, the innermost first.
		 */
		private final Deque<VisitedDirectory> visiting = new ArrayDeque<>();
		/**
		 * The file or directory of the copy that the visitor last tried to write.
		 */
		private Path attempted;

		/**
		 * Creates a copier.
		 *
		 * @param source the session folder that is copied
		 * @param target the results copy
		 * @param included accepts the paths relative to the nested session that the copy includes
		 * @param required accepts the paths whose copy failures must be thrown
		 * @param goesOnPastFailures indicates whether a file or folder that cannot be copied is left out, rather than
		 *                           ending the copy, unless {@code required} accepts it
		 * @param intoNewFolders indicates whether the copier creates each folder below {@code target} itself, rather than
		 *                       accepting folders that exist already
		 * @param createdFolders the folders below {@code target} that the copy created so far, to which the copier adds
		 * @param previousTurns the turn count of a guarded resume, or -1 for an ordinary copy
		 * @param mover renames each file or directory that moves, or empty to copy them
		 * @param progress counts each file that the copy writes
		 */
		ResultsCopier(Path source, Path target, Predicate<Path> included, Predicate<Path> required,
			boolean goesOnPastFailures, boolean intoNewFolders, Set<Path> createdFolders, int previousTurns,
			Optional<Mover> mover, CopyProgress progress)
		{
			this.source = source;
			this.target = target;
			this.included = included;
			this.required = required;
			this.goesOnPastFailures = goesOnPastFailures;
			this.intoNewFolders = intoNewFolders;
			this.createdFolders = createdFolders;
			this.previousTurns = previousTurns;
			this.mover = mover;
			this.progress = progress;
			this.attempted = target;
		}

		/**
		 * Indicates whether the copy includes a path of the session folder.
		 *
		 * @param relative the path, relative to the nested session
		 * @return {@code true} for the nested session itself and for every path whose first name the filter accepts
		 */
		private boolean includes(Path relative)
		{
			return relative.toString().isEmpty() ||
				!relative.equals(PRIVATE_SLOTS) &&
					!RetainedTrialPrefix.isPrivateSnapshot(relative) && included.test(relative);
		}

		/**
		 * Returns where a file of the session folder goes in the copy.
		 *
		 * @param file the file that is copied
		 * @return its place in the copy
		 */
		private Path copyOf(Path file)
		{
			return target.resolve(source.relativize(file).toString());
		}

		/**
		 * Indicates whether a failure to write a file or folder of the copy is the copier's sandbox refusing
		 * it, and if so, remembers that the copy skips it. A refusal to read the session folder's file is not one.
		 *
		 * @param file    the file or folder that is copied
		 * @param failure the failure
		 * @return {@code true} if the copy skips the file or folder
		 */
		private boolean skips(Path file, IOException failure)
		{
			if (required.test(source.relativize(file)) || !isPermissionRefusal(failure) || !Files.isReadable(file))
				return false;
			skipped.add(PortablePaths.text(source.relativize(file)));
			return true;
		}

		/**
		 * Leaves out a file or folder that could not be copied, if this copier goes on past failures.
		 *
		 * @param file    the file or folder of the session folder
		 * @param failure the failure that stopped its copy
		 * @throws IOException {@code failure} if this copier stops at failures or the file's copy is required
		 */
		private void leaveOut(Path file, IOException failure) throws IOException
		{
			if (!goesOnPastFailures || required.test(source.relativize(file)))
				throw failure;
			failures.add(failure(copyOf(file), failure));
		}

		/**
		 * Records that something in the directory that a copier that moves visits stays in the session folder, so that
		 * the directory is not renamed whole.
		 */
		private void keepInSource()
		{
			VisitedDirectory directory = visiting.peek();
			if (directory != null)
				directory.keepsContents = true;
		}

		@Override
		public FileVisitResult preVisitDirectory(Path directory, BasicFileAttributes attributes) throws IOException
		{
			Path relative = source.relativize(directory);
			if (relative.equals(Path.of(SESSION_HOME)) || UNCHANGED.contains(relative) || !includes(relative))
			{
				keepInSource();
				return FileVisitResult.SKIP_SUBTREE;
			}
			// A copier that moves creates the copy's own folder before anything moves into it, so that a move whose folder
			// cannot be created ends at once
			if ((mover.isEmpty() || relative.toString().isEmpty()) && !createDirectory(directory))
				return FileVisitResult.SKIP_SUBTREE;
			if (mover.isPresent())
				visiting.push(new VisitedDirectory());
			return FileVisitResult.CONTINUE;
		}

		/**
		 * Creates a directory of the session folder in the copy.
		 *
		 * @param directory the directory of the session folder
		 * @return {@code true} if the directory exists in the copy, or {@code false} if the copy leaves it out
		 * @throws IOException if the copy's own folder cannot be created, or the directory cannot be created and the copier
		 *                     stops at failures
		 */
		private boolean createDirectory(Path directory) throws IOException
		{
			Path relative = source.relativize(directory);
			attempted = copyOf(directory);
			try
			{
				if (intoNewFolders && !relative.toString().isEmpty())
					createNewFolders(target, attempted, createdFolders);
				else
				{
					// createDirectories accepts a link to a folder, through which the copy would write
					Files.createDirectories(attempted);
					if ((intoNewFolders || previousTurns >= 0) && !Files.isDirectory(attempted, NOFOLLOW_LINKS))
						throw new IOException("Results directory is a link: " + attempted);
				}
			}
			catch (IOException e)
			{
				if (relative.toString().isEmpty())
					throw e;
				if (!skips(directory, e))
					leaveOut(directory, e);
				return false;
			}
			return true;
		}

		@Override
		public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) throws IOException
		{
			Path relative = source.relativize(file);
			if (!attributes.isRegularFile() || UNCHANGED.contains(relative) || !includes(relative))
			{
				keepInSource();
				return FileVisitResult.CONTINUE;
			}
			VisitedDirectory directory = visiting.peek();
			if (directory == null)
			{
				if (copyRegularFile(file))
					progress.copied(attributes.size());
			}
			else if (relative.equals(MANIFEST))
			{
				// The session folder keeps the record of its processes until it is deleted. This one small file is not a
				// copy that replaces a move, so its progress is not reported.
				directory.keepsContents = true;
				directory.copied.add(new Entry(file, false, attributes.size()));
			}
			else
				directory.moved.add(new Entry(file, false, attributes.size()));
			return FileVisitResult.CONTINUE;
		}

		/**
		 * Copies a regular file of the session folder into the copy.
		 *
		 * @param file the file
		 * @return {@code true} if the file was copied, or {@code false} if the copy leaves it out
		 * @throws IOException if the file cannot be copied and the copier stops at failures
		 */
		private boolean copyRegularFile(Path file) throws IOException
		{
			attempted = copyOf(file);
			try
			{
				copyFile(file, source.relativize(file));
				return true;
			}
			catch (IOException e)
			{
				if (!skips(file, e))
					leaveOut(file, e);
				return false;
			}
		}

		/**
		 * Moves a file or directory of the session folder into the copy. A file whose place in the copy is taken, or a
		 * file or directory that cannot be renamed, is copied instead.
		 *
		 * @param entry the file or directory
		 * @throws IOException if the copy that replaces the rename fails and the copier stops at failures
		 */
		private void move(Entry entry) throws IOException
		{
			attempted = copyOf(entry.path());
			if (Files.notExists(attempted, NOFOLLOW_LINKS))
			{
				try
				{
					mover.orElseThrow().move(entry.path(), attempted);
					return;
				}
				catch (IOException _)
				{
					// A rename that fails, such as one between two file systems, leaves the entry where it was, so the entry
					// is copied instead
				}
			}
			if (!entry.directory())
			{
				if (copyRegularFile(entry.path()))
					progress.copied(entry.size());
				return;
			}
			ResultsCopier copier = new ResultsCopier(source, target, included, required, goesOnPastFailures,
				intoNewFolders, createdFolders, previousTurns, Optional.empty(), progress);
			try
			{
				Files.walkFileTree(entry.path(), copier);
			}
			finally
			{
				skipped.addAll(copier.skipped);
				failures.addAll(copier.failures);
				attempted = copier.attempted;
			}
		}

		/**
		 * Copies one regular broker artifact, settling collisions for evidence of the exact resumed session.
		 *
		 * @param file the source file
		 * @param relative its path inside the session
		 * @throws IOException if the file cannot be copied or if an existing file conflicts with the copy
		 */
		private void copyFile(Path file, Path relative) throws IOException
		{
			try
			{
				Files.copy(file, attempted, NOFOLLOW_LINKS);
			}
			catch (FileAlreadyExistsException collision)
			{
				if (previousTurns < 0 || !Files.isRegularFile(attempted, NOFOLLOW_LINKS))
					throw collision;
				if (relative.equals(CHECKPOINT) || relative.equals(BRIDGE_TRANSCRIPT))
					replacePhaseFile(file, attempted);
				else if (isEarlierEvidence(relative))
				{
					if (Files.mismatch(file, attempted) != -1)
						throw collision;
				}
				else if (isTurnEvidence(relative))
					throw collision;
				else
				{
					// The settled copy is the resumed session's own, and holds each file that a launch records again, such
					// as its limits or link copies, as that session left it
					replacePhaseFile(file, attempted);
				}
			}
		}

		/**
		 * Identifies a turn's evidence file.
		 *
		 * @param relative the path inside the session
		 * @return whether the path is a turn's events, errors or reply
		 */
		private static boolean isTurnEvidence(Path relative)
		{
			return relative.getNameCount() == 2 && relative.startsWith(SESSION_ARTIFACTS) &&
				TURN_EVIDENCE.matcher(relative.getFileName().toString()).matches();
		}

		/**
		 * Identifies immutable session metadata and evidence from turns in the guarded claim.
		 *
		 * @param relative the path inside the session
		 * @return whether the existing file can be reused if its bytes agree
		 */
		private boolean isEarlierEvidence(Path relative)
		{
			if (IMMUTABLE_METADATA.contains(relative))
				return true;
			if (relative.getNameCount() != 2 || !relative.startsWith(SESSION_ARTIFACTS))
				return false;
			Matcher turn = TURN_EVIDENCE.matcher(relative.getFileName().toString());
			return turn.matches() && Long.parseLong(turn.group(1)) <= previousTurns;
		}

		/**
		 * Replaces one phase file with a complete copy from the settled broker directory.
		 *
		 * @param file the broker's file
		 * @param target the regular phase file in the requester's copy
		 * @throws IOException if the replacement cannot be published
		 */
		private static void replacePhaseFile(Path file, Path target) throws IOException
		{
			Path staged = Files.createTempFile(target.getParent(), ".resumed-result-", ".tmp");
			try
			{
				Files.copy(file, staged, NOFOLLOW_LINKS, REPLACE_EXISTING);
				Files.move(staged, target, ATOMIC_MOVE, REPLACE_EXISTING);
			}
			finally
			{
				Files.deleteIfExists(staged);
			}
		}

		@Override
		public FileVisitResult visitFileFailed(Path file, IOException failure) throws IOException
		{
			keepInSource();
			// A directory can be rejected before preVisitDirectory has a chance to prune it.
			if (source.relativize(file).equals(PRIVATE_SLOTS))
				return FileVisitResult.CONTINUE;
			attempted = copyOf(file);
			if (file.equals(source))
				throw failure;
			leaveOut(file, failure);
			return FileVisitResult.CONTINUE;
		}

		@Override
		public FileVisitResult postVisitDirectory(Path directory, IOException failure) throws IOException
		{
			if (mover.isPresent())
			{
				VisitedDirectory visited = visiting.pop();
				boolean root = directory.equals(source);
				if (failure != null)
					visited.keepsContents = true;
				if (!root && !visited.keepsContents && Files.notExists(copyOf(directory), NOFOLLOW_LINKS))
				{
					// The directory moves whole with its parent's other contents
					visiting.element().moved.add(new Entry(directory, true, 0));
					return FileVisitResult.CONTINUE;
				}
				keepInSource();
				if (root || createDirectory(directory))
				{
					for (Entry entry : visited.moved)
						move(entry);
					for (Entry entry : visited.copied)
						copyRegularFile(entry.path());
				}
			}
			if (failure != null)
			{
				attempted = copyOf(directory);
				if (directory.equals(source))
					throw failure;
				leaveOut(directory, failure);
			}
			return FileVisitResult.CONTINUE;
		}
	}

	/**
	 * A file or directory of a session folder that a copier that moves acts on once it has visited the directory that
	 * holds it.
	 *
	 * @param path      the file or directory
	 * @param directory {@code true} for a directory, {@code false} for a regular file
	 * @param size      the size of a file in bytes, or 0 for a directory
	 */
	private record Entry(Path path, boolean directory, long size)
	{
	}

	/**
	 * What a copier that moves learned about a directory of the session folder while it visited the directory.
	 * <p>
	 * <b>Thread Safety:</b> This class is not thread-safe.
	 */
	private static final class VisitedDirectory
	{
		/**
		 * The files, and the directories that move whole, that the directory holds and that move.
		 */
		private final List<Entry> moved = new ArrayList<>();
		/**
		 * The files that the directory holds and that are copied, so that the session folder keeps them.
		 */
		private final List<Entry> copied = new ArrayList<>();
		/**
		 * Indicates whether anything in the directory stays in the session folder, so that the directory is not renamed
		 * whole.
		 */
		private boolean keepsContents;
	}

	/**
	 * Prevents construction.
	 */
	private ResultsCopy()
	{
	}
}
