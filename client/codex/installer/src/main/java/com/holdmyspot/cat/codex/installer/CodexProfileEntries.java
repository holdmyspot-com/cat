package com.holdmyspot.cat.codex.installer;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.nio.file.FileSystems;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Optional;
import java.util.function.UnaryOperator;
import tools.jackson.databind.JsonNode;

/**
 * Reads the {@code filesystem} table of a Codex permissions profile the way Codex 0.172.0 does.
 * <p>
 * A key is a special path that starts with {@code :}, a path below the user's home that starts with {@code ~/} or is
 * {@code ~}, or an absolute path; Codex ignores a special path that it does not know and rejects any other key,
 * including {@code ~user} and a path with a variable. A value is an access, {@code read}, {@code write}, {@code deny}
 * or {@code none}, or a table of subpaths to accesses, each subpath {@code .} or a descendant without
 * {@code ..} components. A pattern, which holds {@code *}, {@code ?} or {@code [}, may only be denied, except that a
 * pattern whose only wildcard is a trailing {@code /**} may be written, and then names the folder before it. Codex
 * rejects anything else when it loads a profile that a session selects.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 */
final class CodexProfileEntries
{
	/**
	 * The key of the filesystem table that sets how deep a pattern scans, which is not a path.
	 */
	private static final String GLOB_SCAN_MAX_DEPTH = "glob_scan_max_depth";
	/**
	 * The characters that make a path of a profile a pattern.
	 */
	private static final String PATTERN_CHARACTERS = "*?[";
	/**
	 * The ending that makes a pattern the subtree of the folder before it.
	 */
	private static final String SUBTREE = "/**";

	/**
	 * Prevents instantiation.
	 */
	private CodexProfileEntries()
	{
	}

	/**
	 * What a profile's entries give.
	 *
	 * @param writes  the folders that the profile lets commands write, each with the setting that grants it
	 * @param denials the folders that the profile denies
	 */
	record Result(Map<Path, String> writes, List<Path> denials)
	{
		/**
		 * Creates the result.
		 *
		 * @param writes  the folders that the profile lets commands write, each with the setting that grants it
		 * @param denials the folders that the profile denies
		 * @throws NullPointerException if any argument is null
		 */
		Result
		{
			writes = Map.copyOf(writes);
			denials = List.copyOf(denials);
		}
	}

	/**
	 * A profile that Codex rejects when it loads it.
	 */
	static final class Rejected extends Exception
	{
		private static final long serialVersionUID = 0L;

		/**
		 * Creates the rejection.
		 *
		 * @param message why Codex rejects the profile
		 */
		Rejected(String message)
		{
			super(message);
		}
	}

	/**
	 * The access that an entry gives.
	 */
	private enum Access
	{
		READ,
		WRITE,
		DENY
	}

	/**
	 * Reads the entries of a profile's {@code filesystem} table.
	 *
	 * @param filesystem     the table
	 * @param userHome       the user's home folder
	 * @param workspaceRoots the folders that {@code :workspace_roots} names
	 * @param slashTmp       the folder that {@code :slash_tmp} names, if any
	 * @param tmpdir         the folder that {@code :tmpdir} names, if any
	 * @param setting        gives the setting that grants a folder, from the key of the entry that does
	 * @return what the entries give
	 * @throws NullPointerException if any argument is null
	 * @throws Rejected             if Codex rejects the table
	 */
	static Result read(JsonNode filesystem, Path userHome, List<Path> workspaceRoots, Optional<Path> slashTmp,
		Optional<Path> tmpdir, UnaryOperator<String> setting) throws Rejected
	{
		requireThat(filesystem, "filesystem").isNotNull();
		requireThat(userHome, "userHome").isNotNull();
		requireThat(workspaceRoots, "workspaceRoots").isNotNull();
		requireThat(slashTmp, "slashTmp").isNotNull();
		requireThat(tmpdir, "tmpdir").isNotNull();
		requireThat(setting, "setting").isNotNull();
		if (!filesystem.isObject())
			throw new Rejected("filesystem is not a table");
		Map<Path, String> writes = new LinkedHashMap<>();
		List<Path> denials = new ArrayList<>();
		for (Entry<String, JsonNode> entry : filesystem.properties())
		{
			String key = entry.getKey();
			if (key.equals(GLOB_SCAN_MAX_DEPTH))
				continue;
			Map<String, Access> subpaths = subpaths(key, entry.getValue());
			List<String> bases = bases(key, userHome, workspaceRoots, slashTmp, tmpdir);
			for (String base : bases)
			{
				for (Entry<String, Access> subpath : subpaths.entrySet())
				{
					String target = target(base, subpath.getKey());
					if (!isPattern(target))
					{
						Path path = path(target);
						if (subpath.getValue() == Access.WRITE)
							writes.putIfAbsent(path, setting.apply(key));
						else if (subpath.getValue() == Access.DENY)
							denials.add(path);
					}
					else if (subpath.getValue() == Access.WRITE)
					{
						if (!target.endsWith(SUBTREE) || isPattern(target.substring(0, target.length() - SUBTREE.length())))
						{
							throw new Rejected("the pattern " + target + " is given the access write, which only a " +
								"pattern that ends in " + SUBTREE + " may have");
						}
						writes.putIfAbsent(path(target.substring(0, target.length() - SUBTREE.length())),
							setting.apply(key));
					}
				}
			}
		}
		return new Result(writes, denials);
	}

	/**
	 * Reads the subpaths and accesses of an entry's value.
	 *
	 * @param key   the entry's key
	 * @param value the entry's value
	 * @return each subpath, {@code .} for the key itself, and its access
	 * @throws Rejected if the value is not an access or a table of subpaths to accesses, or a subpath is not a
	 *                  descendant
	 */
	private static Map<String, Access> subpaths(String key, JsonNode value) throws Rejected
	{
		Map<String, Access> subpaths = new LinkedHashMap<>();
		if (value.isString())
			subpaths.put(".", access(key, value));
		else if (value.isObject())
		{
			for (Entry<String, JsonNode> subpath : value.properties())
			{
				String name = subpath.getKey();
				if (!isDescendant(name))
					throw new Rejected("the subpath " + name + " of " + key + " is not a descendant path");
				subpaths.put(name, access(key, subpath.getValue()));
			}
		}
		else
			throw new Rejected("the entry " + key + " is neither an access nor a table of subpaths");
		return subpaths;
	}

	/**
	 * Indicates whether a subpath is a descendant path: {@code .} for the entry's own folder, or else relative, not empty
	 * and without a {@code ..} component.
	 *
	 * @param subpath the subpath
	 * @return {@code true} if it is
	 */
	private static boolean isDescendant(String subpath)
	{
		if (subpath.equals("."))
			return true;
		if (subpath.isEmpty() || subpath.startsWith("/") || subpath.startsWith("\\") || subpath.startsWith("~") ||
			subpath.matches("^[A-Za-z]:.*"))
		{
			return false;
		}
		for (String component : subpath.split("[/\\\\]", -1))
		{
			if (component.isEmpty() || component.equals(".."))
				return false;
		}
		return true;
	}

	/**
	 * Reads an access.
	 *
	 * @param key   the key of the entry that holds it
	 * @param value the value
	 * @return the access
	 * @throws Rejected if the value is not {@code read}, {@code write}, {@code deny} or {@code none}
	 */
	private static Access access(String key, JsonNode value) throws Rejected
	{
		if (value.isString())
		{
			switch (value.stringValue())
			{
				case "read" ->
				{
					return Access.READ;
				}
				case "write" ->
				{
					return Access.WRITE;
				}
				case "deny", "none" ->
				{
					return Access.DENY;
				}
				default ->
				{
					// Rejected below
				}
			}
		}
		throw new Rejected("the entry " + key + " has the access " + value + ", which is none of read, write, deny " +
			"and none");
	}

	/**
	 * Returns the folders that a key names, as text, because a pattern is not a path on every file system.
	 *
	 * @param key            the key
	 * @param userHome       the user's home folder
	 * @param workspaceRoots the folders that {@code :workspace_roots} names
	 * @param slashTmp       the folder that {@code :slash_tmp} names, if any
	 * @param tmpdir         the folder that {@code :tmpdir} names, if any
	 * @return the folders, none for a special path that Codex ignores
	 * @throws Rejected if the key is relative, or is {@code ~user} or a path with a variable
	 */
	private static List<String> bases(String key, Path userHome, List<Path> workspaceRoots, Optional<Path> slashTmp,
		Optional<Path> tmpdir) throws Rejected
	{
		List<String> bases = new ArrayList<>();
		if (key.startsWith(":"))
		{
			switch (key)
			{
				case ":root" -> FileSystems.getDefault().getRootDirectories().forEach(root -> bases.add(root.toString()));
				case ":workspace_roots", ":project_roots" -> workspaceRoots.forEach(root -> bases.add(root.toString()));
				case ":slash_tmp" -> slashTmp.ifPresent(folder -> bases.add(folder.toString()));
				case ":tmpdir" -> tmpdir.ifPresent(folder -> bases.add(folder.toString()));
				default ->
				{
					// Codex ignores a special path that it does not know
				}
			}
			return bases;
		}
		if (key.equals("~") || key.startsWith("~/"))
		{
			bases.add(userHome.resolve(key.substring(1).replaceAll("^/+", "")).normalize().toString());
			return bases;
		}
		if (!isAbsolute(key))
			throw new Rejected("the path " + key + " is not absolute, does not start with ~/ and is not a special path");
		bases.add(key);
		return bases;
	}

	/**
	 * Indicates whether a path of a profile is absolute, whether or not it holds a pattern.
	 *
	 * @param text the path
	 * @return {@code true} if it is
	 */
	private static boolean isAbsolute(String text)
	{
		String literal = text;
		for (int i = 0; i < text.length(); ++i)
		{
			if (PATTERN_CHARACTERS.indexOf(text.charAt(i)) >= 0)
			{
				literal = text.substring(0, i);
				break;
			}
		}
		if (literal.isEmpty())
			return false;
		try
		{
			return Path.of(literal).isAbsolute();
		}
		catch (InvalidPathException _)
		{
			return false;
		}
	}

	/**
	 * Joins a subpath to the folder that its key names.
	 *
	 * @param base    the folder
	 * @param subpath the subpath, or {@code .} for the folder itself
	 * @return the path
	 */
	private static String target(String base, String subpath)
	{
		if (subpath.equals("."))
			return base;
		return base.replaceAll("[/\\\\]+$", "") + "/" + subpath;
	}

	/**
	 * Indicates whether a path is a pattern.
	 *
	 * @param text the path
	 * @return {@code true} if it holds {@code *}, {@code ?} or {@code [}
	 */
	private static boolean isPattern(String text)
	{
		for (int i = 0; i < text.length(); ++i)
		{
			if (PATTERN_CHARACTERS.indexOf(text.charAt(i)) >= 0)
				return true;
		}
		return false;
	}

	/**
	 * Converts the text of a path.
	 *
	 * @param text the text
	 * @return the normalized path
	 * @throws Rejected if the text is not a path
	 */
	private static Path path(String text) throws Rejected
	{
		try
		{
			return Path.of(text).normalize();
		}
		catch (InvalidPathException e)
		{
			throw new Rejected("the path " + text + " is not a path: " + e.getReason());
		}
	}
}
