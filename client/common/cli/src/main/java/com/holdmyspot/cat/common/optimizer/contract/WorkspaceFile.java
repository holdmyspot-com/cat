package com.holdmyspot.cat.common.optimizer.contract;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.common.PortableFiles;
import com.holdmyspot.cat.common.git.GitDirectoryName;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Base64;
import java.util.Collection;
import java.util.Deque;
import java.util.List;

/**
 * A file or link that a prompt test places in each trial's workspace: a text file that the contract author wrote, or
 * a file or link of a recorded scenario that the test cites, which CAT copies from the scenario's file.
 * <p>
 * No segment of a workspace file's path, or of the path of the entry that a link leads to, may be a Git directory name:
 * a name by which a file system can open {@code .git}, Git's own directory. These are {@code .git} and {@code git~1} in
 * any letter case, also with trailing dots or spaces, or with characters that HFS+ ignores (U+200C to U+200F, U+202A to
 * U+202E, U+206A to U+206F and U+FEFF).
 *
 * @param path       the path relative to the workspace root, with {@code /} separators, which may contain
 *                   {@code {{name}}} placeholders
 * @param content    the UTF-8 content of a text file, the bytes of a file that is not text in Base64, or the target
 *                   of a link relative to the link's directory with {@code /} separators; a text file's content and a
 *                   link's target may contain {@code {{name}}} placeholders
 * @param source     the recorded file or link that CAT copied the content from, relative to the project when it lies
 *                   inside it, or empty if the contract author wrote the workspace file
 * @param link       {@code true} if the workspace file is a link to another entry of the workspace
 * @param binary     {@code true} if the workspace file is a file that is not UTF-8 text, which trials receive unchanged
 * @param executable {@code true} if the workspace file is an executable file, which stays executable in a trial's
 *                   workspace
 * @param executableRemoved {@code true} if the author's file is not executable although the recorded file that CAT
 *                          copied it from is, so that delivery removes the recorded file's execute bits
 */
public record WorkspaceFile(String path, String content, String source, boolean link, boolean binary,
	boolean executable, boolean executableRemoved)
{
	/**
	 * Creates a workspace file that the contract author wrote.
	 *
	 * @param path    the path relative to the workspace root, with {@code /} separators, which may contain
	 *                {@code {{name}}} placeholders
	 * @param content the UTF-8 content, which may contain {@code {{name}}} placeholders
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code path} is blank, starts or ends with {@code /}, contains {@code \},
	 *                                  or has a segment that is empty, {@code .}, {@code ..} or a Git directory name
	 */
	public WorkspaceFile(String path, String content)
	{
		this(path, content, "", false);
	}

	/**
	 * Creates a workspace file that is not a link.
	 *
	 * @param path    the path relative to the workspace root, with {@code /} separators, which may contain
	 *                {@code {{name}}} placeholders
	 * @param content the UTF-8 content, which may contain {@code {{name}}} placeholders
	 * @param source  the recorded file that CAT copied the content from, relative to the project when it lies inside it,
	 *                or empty if the contract author wrote the workspace file
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code path} is blank, starts or ends with {@code /}, contains {@code \},
	 *                                  or has a segment that is empty, {@code .}, {@code ..} or a Git directory name
	 */
	public WorkspaceFile(String path, String content, String source)
	{
		this(path, content, source, false);
	}

	/**
	 * Creates a text file or link.
	 *
	 * @param path    the path relative to the workspace root, with {@code /} separators, which may contain
	 *                {@code {{name}}} placeholders
	 * @param content the UTF-8 content of a file, or the target of a link relative to the link's directory with {@code /}
	 *                separators; either may contain {@code {{name}}} placeholders
	 * @param source  the recorded file or link that CAT copied the content from, relative to the project when it lies
	 *                inside it, or empty if the contract author wrote the workspace file
	 * @param link    {@code true} if the workspace file is a link to another entry of the workspace
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code path} is blank, starts or ends with {@code /}, contains {@code \},
	 *                                  or has a segment that is empty, {@code .}, {@code ..} or a Git directory name, or
	 *                                  a link's target contains {@code \}, has an empty or {@code .} segment, has
	 *                                  {@code ..} after a name, or names the workspace root, a place outside the
	 *                                  workspace, or an entry whose path has a Git directory name as a segment
	 */
	public WorkspaceFile(String path, String content, String source, boolean link)
	{
		this(path, content, source, link, false, false);
	}

	/**
	 * Creates a workspace file or link whose execute bit no author removed.
	 *
	 * @param path       the path relative to the workspace root, with {@code /} separators, which may contain
	 *                   {@code {{name}}} placeholders
	 * @param content    the UTF-8 content of a text file, the bytes of a file that is not text in Base64, or the target
	 *                   of a link relative to the link's directory
	 * @param source     the recorded file or link that CAT copied the content from, or empty if the contract author
	 *                   wrote the workspace file
	 * @param link       {@code true} if the workspace file is a link to another entry of the workspace
	 * @param binary     {@code true} if the workspace file is a file that is not UTF-8 text
	 * @param executable {@code true} if the workspace file is an executable file
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if the canonical constructor rejects a value
	 */
	public WorkspaceFile(String path, String content, String source, boolean link, boolean binary,
		boolean executable)
	{
		this(path, content, source, link, binary, executable, false);
	}

	/**
	 * Returns a workspace file that is not UTF-8 text, which trials receive unchanged.
	 *
	 * @param path   the path relative to the workspace root, with {@code /} separators, which may contain
	 *               {@code {{name}}} placeholders
	 * @param bytes  the file's content
	 * @param source the recorded file that CAT copied the content from, relative to the project when it lies inside it
	 * @return the workspace file
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code path} is blank, starts or ends with {@code /}, contains {@code \},
	 *                                  or has a segment that is empty, {@code .}, {@code ..} or a Git directory name
	 */
	public static WorkspaceFile binary(String path, byte[] bytes, String source)
	{
		requireThat(bytes, "bytes").isNotNull();
		return new WorkspaceFile(path, Base64.getEncoder().encodeToString(bytes), source, false, true, false);
	}

	/**
	 * Returns a workspace file copied from a file: a text file if its content is UTF-8 text, as reading a prompt
	 * test's {@value PromptTestFiles#WORKSPACE} directory takes it, and otherwise a file that trials receive unchanged.
	 * It is executable if {@code file} is.
	 *
	 * @param path   the path relative to the workspace root, with {@code /} separators
	 * @param file   the file, which is not a link
	 * @param source the file that CAT copied the content from, as the contract names it
	 * @param budget the room that is left for reading workspaces, which the file's size reduces
	 * @return the workspace file
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code path} is blank, starts or ends with {@code /}, contains {@code \},
	 *                                  or has a segment that is empty, {@code .}, {@code ..} or a Git directory name
	 * @throws IOException              if {@code file} cannot be read
	 * @throws WorkspaceLimitException  if {@code file} holds more bytes than the budget has left
	 */
	public static WorkspaceFile copied(String path, Path file, String source, WorkspaceReadBudget budget)
		throws IOException, WorkspaceLimitException
	{
		requireThat(path, "path").isNotNull();
		requireThat(file, "file").isNotNull();
		requireThat(source, "source").isNotNull();
		requireThat(budget, "budget").isNotNull();
		String location = source;
		if (location.isEmpty())
			location = path;
		byte[] bytes = budget.read(file, location);
		boolean executable = PortableFiles.isExecutable(file);
		String text = PromptTestFiles.utf8(bytes);
		if (text == null)
			return new WorkspaceFile(path, Base64.getEncoder().encodeToString(bytes), source, false, true, executable);
		return new WorkspaceFile(path, text, source, false, false, executable);
	}

	/**
	 * Creates a workspace file or link.
	 *
	 * @param path       the path relative to the workspace root, with {@code /} separators, which may contain
	 *                   {@code {{name}}} placeholders
	 * @param content    the UTF-8 content of a text file, the bytes of a file that is not text in Base64, or the target
	 *                   of a link relative to the link's directory with {@code /} separators; a text file's content and a
	 *                   link's target may contain {@code {{name}}} placeholders
	 * @param source     the recorded file or link that CAT copied the content from, relative to the project when it lies
	 *                   inside it, or empty if the contract author wrote the workspace file
	 * @param link       {@code true} if the workspace file is a link to another entry of the workspace
	 * @param binary     {@code true} if the workspace file is a file that is not UTF-8 text
	 * @param executable {@code true} if the workspace file is an executable file
	 * @param executableRemoved {@code true} if the author's file is not executable although the recorded file that CAT
	 *                          copied it from is, so that delivery removes the recorded file's execute bits
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code path} is blank, starts or ends with {@code /}, contains {@code \},
	 *                                  or has a segment that is empty, {@code .}, {@code ..} or a Git directory name, or
	 *                                  a link's target contains {@code \}, has an empty or {@code .} segment, has
	 *                                  {@code ..} after a name, or names the workspace root, a place outside the
	 *                                  workspace, or an entry whose path has a Git directory name as a segment, or the
	 *                                  workspace file is both a link and not text or executable, or the content of a file
	 *                                  that is not text is not Base64, or a link or an executable file is said to have
	 *                                  had its execute bit removed
	 */
	public WorkspaceFile
	{
		requireThat(path, "path").isNotBlank();
		requireThat(content, "content").isNotNull();
		requireThat(source, "source").isNotNull();
		if (path.indexOf('\\') != -1)
		{
			throw new IllegalArgumentException("The workspace file path '" + path + "' contains '\\'. Separate directories " +
				"with '/'.");
		}
		List<String> segments = List.of(path.split("/", -1));
		for (String segment : segments)
		{
			if (segment.isEmpty() || segment.equals(".") || segment.equals(".."))
			{
				throw new IllegalArgumentException("The workspace file path '" + path + "' must be relative to the workspace " +
					"root, with no empty, '.' or '..' segment");
			}
		}
		if (hasGitSegment(segments))
		{
			throw new IllegalArgumentException("The workspace file path '" + path + "' has a segment that a file system " +
				"can open as '.git', the directory that Git reserves. Rename that segment.");
		}
		if (link)
			requireLinkTarget(path, content);
		if (link && executable)
			throw new IllegalArgumentException("The workspace link '" + path + "' cannot also be an executable file");
		if (executableRemoved && (link || executable))
		{
			throw new IllegalArgumentException("The workspace entry '" + path + "' is not a file that lost its execute " +
				"bit");
		}
		if (binary)
		{
			if (link)
				throw new IllegalArgumentException("The workspace link '" + path + "' cannot also be a file that is not text");
			try
			{
				Base64.getDecoder().decode(content);
			}
			catch (IllegalArgumentException e)
			{
				throw new IllegalArgumentException("The content of the workspace file '" + path + "', which is not text, " +
					"is not Base64", e);
			}
		}
	}

	/**
	 * Returns this file saying whether its author removed the execute bit of the recorded file that delivery writes it
	 * to: whether that file is executable and this one is not. A file system without POSIX permissions records no
	 * execute bits.
	 *
	 * @param recorded the recorded file, which need not exist
	 * @return this file, or a copy that says that its execute bit was removed
	 * @throws NullPointerException if {@code recorded} is null
	 * @throws IOException          if the recorded file's mode cannot be read
	 */
	public WorkspaceFile comparedWithRecorded(Path recorded) throws IOException
	{
		requireThat(recorded, "recorded").isNotNull();
		if (link || executable || !Files.isRegularFile(recorded, LinkOption.NOFOLLOW_LINKS) ||
			!PortableFiles.isExecutable(recorded))
		{
			return this;
		}
		return new WorkspaceFile(path, content, source, false, binary, false, true);
	}

	/**
	 * Returns the content of a file as the trial's workspace receives it before placeholders are replaced.
	 *
	 * @return the bytes of a file that is not text, or the UTF-8 encoding of a text file's content or a link's target
	 */
	public byte[] bytes()
	{
		if (binary)
			return Base64.getDecoder().decode(content);
		return content.getBytes(UTF_8);
	}

	/**
	 * Rejects a link's target that does not name an entry of the workspace, names one whose path has a Git directory
	 * name as a segment, or has {@code ..} after a name. The target may start with any number of {@code ..} segments
	 * that stay inside the workspace.
	 *
	 * @param path   the link's path relative to the workspace root, with {@code /} separators
	 * @param target the link's target relative to the link's directory
	 * @throws IllegalArgumentException if {@code target} contains {@code \}, has an empty or {@code .} segment, has
	 *                                  {@code ..} after a name, or names the workspace root, a place outside the
	 *                                  workspace, or an entry whose path has a Git directory name as a segment
	 */
	static void requireLinkTarget(String path, String target)
	{
		if (target.indexOf('\\') != -1)
		{
			throw new IllegalArgumentException("The target '" + target + "' of the workspace link '" + path +
				"' contains '\\'. Separate directories with '/'.");
		}
		Deque<String> resolved = new ArrayDeque<>(List.of(path.split("/", -1)));
		resolved.removeLast();
		boolean followsName = false;
		for (String segment : target.split("/", -1))
		{
			if (segment.isEmpty() || segment.equals("."))
			{
				throw new IllegalArgumentException("The target '" + target + "' of the workspace link '" + path +
					"' must be relative to the link's directory, with no empty or '.' segment");
			}
			if (!segment.equals(".."))
			{
				resolved.addLast(segment);
				followsName = true;
			}
			else if (followsName)
			{
				// The system resolves ".." from the directory that the preceding name leads to. A workspace link can make
				// that a different directory than the text names, and the target can then leave the workspace.
				throw new IllegalArgumentException("The target '" + target + "' of the workspace link '" + path +
					"' has '..' after a name. Write '..' only at the start of the target.");
			}
			else if (resolved.pollLast() == null)
			{
				throw new IllegalArgumentException("The target '" + target + "' of the workspace link '" + path +
					"' lies outside the workspace");
			}
		}
		if (resolved.isEmpty())
		{
			throw new IllegalArgumentException("The target '" + target + "' of the workspace link '" + path +
				"' is the workspace root");
		}
		if (hasGitSegment(resolved))
		{
			throw new IllegalArgumentException("The target '" + target + "' of the workspace link '" + path +
				"' leads to an entry whose path has a segment that a file system can open as '.git', the directory that " +
				"Git reserves. Link to another entry.");
		}
	}

	/**
	 * Indicates whether a segment of a path is a Git directory name.
	 *
	 * @param segments the names that make up the path
	 * @return {@code true} if a file system can open {@code .git} by the name of one of the segments
	 */
	private static boolean hasGitSegment(Collection<String> segments)
	{
		return segments.stream().anyMatch(GitDirectoryName::matches);
	}
}
