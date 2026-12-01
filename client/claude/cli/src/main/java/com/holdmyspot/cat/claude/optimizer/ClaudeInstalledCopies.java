package com.holdmyspot.cat.claude.optimizer;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.claude.layout.ClaudeInstallation;
import com.holdmyspot.cat.common.InstalledCopies;
import com.holdmyspot.cat.common.installation.PluginVersion;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import tools.jackson.databind.json.JsonMapper;

/**
 * Finds the installed CAT plugin of Claude Code. Claude Code runs CAT from its version folder in the marketplace and
 * also copies it into its plugin cache, which it does not run, while its install records name the cache copy. The
 * installed plugin is the copy that Claude Code runs, whose launchers install gives their sandbox exceptions.
 */
public final class ClaudeInstalledCopies
{
	/**
	 * The name under which Claude Code records CAT's plugin.
	 */
	private static final String PLUGIN = "cat@cat";

	/**
	 * Prevents instantiation.
	 */
	private ClaudeInstalledCopies()
	{
	}

	/**
	 * Returns what finds the installed CAT plugin through Claude Code's install records.
	 *
	 * @param configuration Claude Code's configuration directory
	 * @return what finds the installed copies: for each copy that the records name, the marketplace version folder of
	 * 	the same version when the copy is Claude Code's cache copy and that folder holds the plugin, or else the copy
	 * 	itself, each once and in the records' order
	 * @throws NullPointerException if {@code configuration} is null
	 */
	public static InstalledCopies in(Path configuration)
	{
		requireThat(configuration, "configuration").isNotNull();
		return () ->
		{
			ClaudeInstallation installation = new ClaudeInstallation(configuration.toAbsolutePath());
			List<Path> copies = new ArrayList<>();
			for (Path copy : InstalledPlugins.of(configuration, PLUGIN, JsonMapper.builder().build()))
			{
				Path run = runCopy(installation, copy);
				if (!copies.contains(run))
					copies.add(run);
			}
			return List.copyOf(copies);
		};
	}

	/**
	 * Returns the copy of a recorded plugin copy that Claude Code runs.
	 *
	 * @param installation where Claude Code keeps CAT's installation
	 * @param copy         a copy that the install records name
	 * @return the marketplace version folder of the copy's version when {@code copy} is in Claude Code's plugin cache
	 * 	and that folder holds the plugin, or else {@code copy}
	 * @throws IOException if a folder cannot be resolved
	 */
	private static Path runCopy(ClaudeInstallation installation, Path copy) throws IOException
	{
		Path parent = copy.getParent();
		Path name = copy.getFileName();
		if (parent == null || name == null)
			return copy;
		for (Path folder : installation.versionCopyFolders())
		{
			if (folder.equals(installation.versionFolders()) || !sameFolder(folder, parent))
				continue;
			Optional<PluginVersion> version = installation.copiedVersion(folder, name.toString());
			if (version.isEmpty())
				return copy;
			Path run = installation.versionFolder(version.get());
			if (Files.isRegularFile(run.resolve(".claude-plugin/plugin.json")))
				return run;
			return copy;
		}
		return copy;
	}

	/**
	 * Indicates whether two paths name the same folder, as spelled or once links are resolved.
	 *
	 * @param first  a folder
	 * @param second another folder
	 * @return {@code true} if they name the same folder
	 * @throws IOException if an existing folder cannot be resolved
	 */
	private static boolean sameFolder(Path first, Path second) throws IOException
	{
		if (first.normalize().equals(second.normalize()))
			return true;
		if (!Files.exists(first) || !Files.exists(second))
			return false;
		return Files.isSameFile(first, second);
	}
}
