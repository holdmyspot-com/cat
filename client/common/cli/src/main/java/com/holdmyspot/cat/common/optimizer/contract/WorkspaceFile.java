package com.holdmyspot.cat.common.optimizer.contract;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import static java.nio.charset.StandardCharsets.UTF_8;

import java.util.ArrayDeque;
import java.util.Base64;
import java.util.Deque;
import java.util.List;

/**
 * A file or link that a prompt test places in each trial's workspace: a text file that the contract author wrote, or
 * a file or link of a recorded scenario that the test cites, which CAT copies from the scenario's file.
 *
 * @param path    the path relative to the workspace root, with {@code /} separators, which may contain {@code {{name}}}
 *                placeholders
 * @param content the UTF-8 content of a text file, the bytes of a file that is not text in Base64, or the target of a
 *                link relative to the link's directory with {@code /} separators; a text file's content and a link's
 *                target may contain {@code {{name}}} placeholders
 * @param source  the recorded file or link that CAT copied the content from, relative to the project when it lies
 *                inside it, or empty if the contract author wrote the workspace file
 * @param link    {@code true} if the workspace file is a link to another entry of the workspace
 * @param binary  {@code true} if the workspace file is a file that is not UTF-8 text, which trials receive unchanged
 */
public record WorkspaceFile(String path, String content, String source, boolean link, boolean binary)
{
	/**
	 * Creates a workspace file that the contract author wrote.
	 *
	 * @param path    the path relative to the workspace root, with {@code /} separators, which may contain
	 *                {@code {{name}}} placeholders
	 * @param content the UTF-8 content, which may contain {@code {{name}}} placeholders
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code path} is blank, starts or ends with {@code /}, contains {@code \},
	 *                                  has an empty, {@code .} or {@code ..} segment, or lies in the workspace's
	 *                                  {@code .git} directory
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
	 *                                  has an empty, {@code .} or {@code ..} segment, or lies in the workspace's
	 *                                  {@code .git} directory
	 */
	public WorkspaceFile(String path, String content, String source)
	{
		this(path, content, source, false, false);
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
	 *                                  has an empty, {@code .} or {@code ..} segment, or lies in the workspace's
	 *                                  {@code .git} directory, or a link's target contains {@code \}, has an empty
	 *                                  or {@code .} segment, or does not name an entry of the workspace outside its
	 *                                  {@code .git} directory
	 */
	public WorkspaceFile(String path, String content, String source, boolean link)
	{
		this(path, content, source, link, false);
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
	 *                                  has an empty, {@code .} or {@code ..} segment, or lies in the workspace's
	 *                                  {@code .git} directory
	 */
	public static WorkspaceFile binary(String path, byte[] bytes, String source)
	{
		requireThat(bytes, "bytes").isNotNull();
		return new WorkspaceFile(path, Base64.getEncoder().encodeToString(bytes), source, false, true);
	}

	/**
	 * Returns a workspace file copied from a file: a text file if its content is UTF-8 text, as reading a prompt
	 * test's {@value PromptTestFiles#WORKSPACE} directory takes it, and otherwise a file that trials receive unchanged.
	 *
	 * @param path   the path relative to the workspace root, with {@code /} separators
	 * @param bytes  the file's content
	 * @param source the file that CAT copied the content from
	 * @return the workspace file
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code path} is blank, starts or ends with {@code /}, contains {@code \},
	 *                                  has an empty, {@code .} or {@code ..} segment, or lies in the workspace's
	 *                                  {@code .git} directory
	 */
	public static WorkspaceFile copied(String path, byte[] bytes, String source)
	{
		requireThat(bytes, "bytes").isNotNull();
		String text = PromptTestFiles.utf8(bytes);
		if (text == null)
			return binary(path, bytes, source);
		return new WorkspaceFile(path, text, source);
	}

	/**
	 * Creates a workspace file or link.
	 *
	 * @param path    the path relative to the workspace root, with {@code /} separators, which may contain
	 *                {@code {{name}}} placeholders
	 * @param content the UTF-8 content of a text file, the bytes of a file that is not text in Base64, or the target of
	 *                a link relative to the link's directory with {@code /} separators; a text file's content and a
	 *                link's target may contain {@code {{name}}} placeholders
	 * @param source  the recorded file or link that CAT copied the content from, relative to the project when it lies
	 *                inside it, or empty if the contract author wrote the workspace file
	 * @param link    {@code true} if the workspace file is a link to another entry of the workspace
	 * @param binary  {@code true} if the workspace file is a file that is not UTF-8 text
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code path} is blank, starts or ends with {@code /}, contains {@code \},
	 *                                  has an empty, {@code .} or {@code ..} segment, or lies in the workspace's
	 *                                  {@code .git} directory, or a link's target contains {@code \}, has an empty
	 *                                  or {@code .} segment, or does not name an entry of the workspace outside its
	 *                                  {@code .git} directory, or the workspace file is both a link and not text,
	 *                                  or the content of a file that is not text is not Base64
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
		for (String segment : path.split("/", -1))
		{
			if (segment.isEmpty() || segment.equals(".") || segment.equals(".."))
			{
				throw new IllegalArgumentException("The workspace file path '" + path + "' must be relative to the workspace " +
					"root, with no empty, '.' or '..' segment");
			}
		}
		if (path.equals(".git") || path.startsWith(".git/"))
		{
			throw new IllegalArgumentException("The workspace file path '" + path + "' lies in the workspace's .git " +
				"directory, which CAT creates");
		}
		if (link)
			requireLinkTarget(path, content);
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
	 * Rejects a link's target that does not name an entry of the workspace outside its {@code .git} directory.
	 *
	 * @param path   the link's path relative to the workspace root, with {@code /} separators
	 * @param target the link's target relative to the link's directory
	 * @throws IllegalArgumentException if {@code target} contains {@code \}, has an empty or {@code .} segment, or
	 *                                  does not name an entry of the workspace outside its {@code .git} directory
	 */
	private static void requireLinkTarget(String path, String target)
	{
		if (target.indexOf('\\') != -1)
		{
			throw new IllegalArgumentException("The target '" + target + "' of the workspace link '" + path +
				"' contains '\\'. Separate directories with '/'.");
		}
		Deque<String> resolved = new ArrayDeque<>(List.of(path.split("/", -1)));
		resolved.removeLast();
		for (String segment : target.split("/", -1))
		{
			if (segment.isEmpty() || segment.equals("."))
			{
				throw new IllegalArgumentException("The target '" + target + "' of the workspace link '" + path +
					"' must be relative to the link's directory, with no empty or '.' segment");
			}
			if (!segment.equals(".."))
				resolved.addLast(segment);
			else if (resolved.pollLast() == null)
			{
				throw new IllegalArgumentException("The target '" + target + "' of the workspace link '" + path +
					"' lies outside the workspace");
			}
		}
		if (resolved.isEmpty() || resolved.getFirst().equals(".git"))
		{
			throw new IllegalArgumentException("The target '" + target + "' of the workspace link '" + path +
				"' is the workspace root or lies in its .git directory");
		}
	}
}
