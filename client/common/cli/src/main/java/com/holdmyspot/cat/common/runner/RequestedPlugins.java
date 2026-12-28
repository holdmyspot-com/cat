package com.holdmyspot.cat.common.runner;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

import com.holdmyspot.cat.common.SandboxPlaceholderFiles;
import com.holdmyspot.cat.common.runner.RequestArchive.LaunchRequest;
import com.holdmyspot.cat.common.runner.policy.ParentPolicy;
import com.holdmyspot.cat.common.runner.policy.PluginAccess;
import com.holdmyspot.cat.common.runner.policy.SessionRefusedException;

import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Chooses the plugin directories that a requested session loads. The requested session runs a plugin's hooks outside
 * the sandbox of the session that asks, and the copy of a plugin that a request carries is extracted into a directory
 * that the asking session's commands may write. So when the asking session is sandboxed, the requested session loads
 * each plugin's original files instead, which {@link PluginAccess} must accept. A copy that CAT builds for the trials
 * of a plugin that the project builds has no original files, so a sandboxed session's request for one is refused.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 */
final class RequestedPlugins
{
	/**
	 * Prevents instantiation.
	 */
	private RequestedPlugins()
	{
	}

	/**
	 * Returns the plugins that a requested session loads: the request's own copies when no reading of the asking
	 * session's policy is sandboxed, and otherwise the directories of the plugins' original files.
	 *
	 * @param request  the request, whose plugin copies are extracted
	 * @param readings the readings of the policy of the asking session
	 * @return the plugins in the request's order
	 * @throws NullPointerException    if any of the arguments are null
	 * @throws SessionRefusedException if the asking session is sandboxed, and the request carries a plugin that CAT built
	 *                                 for the trials of a plugin that the project builds, does not name the original
	 *                                 files of each plugin, {@link PluginAccess#requireTrusted} refuses a directory of
	 *                                 original files, or a directory does not hold the same files as the request's copy
	 * @throws IOException             if a plugin's files or a path's links cannot be read
	 */
	static List<TrialPluginInput> select(LaunchRequest request, List<ParentPolicy> readings) throws IOException
	{
		requireThat(request, "request").isNotNull();
		requireThat(readings, "readings").isNotNull();

		if (readings.stream().noneMatch(ParentPolicy::sandboxed))
			return request.plugins();
		List<String> projectBuilt = request.projectBuiltPlugins();
		if (!projectBuilt.isEmpty())
		{
			throw new SessionRefusedException("A sandboxed session cannot run trials of a plugin that its project builds: " +
				String.join(", ", projectBuilt) + ". The session's commands can write the copy that CAT builds of such a " +
				"plugin for its trials, and so could choose what the plugin's hooks run outside the sandbox. Run the " +
				"optimization from a session without a sandbox.");
		}
		List<Path> originals = request.pluginOriginals();
		if (originals.size() != request.plugins().size())
		{
			throw new SessionRefusedException("CAT does not run the request's plugins, because the request does not " +
				"name the directory of each plugin's original files. Update the CAT that sends the request to the " +
				"server's version and request again.");
		}
		List<TrialPluginInput> selected = new ArrayList<>();
		for (int index = 0; index < originals.size(); ++index)
		{
			TrialPluginInput copy = request.plugins().get(index);
			Path original = originals.get(index);
			requireSamePlugin(original, copy.path(), readings);
			selected.add(new TrialPluginInput(original, copy.installedId()));
		}
		return selected;
	}

	/**
	 * Refuses a directory of a plugin's original files that the asking session can change or may not read, or that does
	 * not hold the files that the request carries.
	 *
	 * @param original the absolute directory of the original files
	 * @param copy     the extracted copy that the request carries
	 * @param readings the readings of the policy of the asking session
	 * @throws SessionRefusedException if the directory is refused
	 * @throws IOException             if a file or a path's links cannot be read
	 */
	private static void requireSamePlugin(Path original, Path copy, List<ParentPolicy> readings) throws IOException
	{
		if (!Files.isDirectory(original))
		{
			throw new SessionRefusedException("CAT does not run the plugin " + original + ", which is not a directory. " +
				remedyForChangedPlugin());
		}
		PluginAccess.requireTrusted(original, readings);
		// The comparison reads the original files, so it follows the check that lets the asking session read them
		Path realOriginal = original.toRealPath();
		if (!(holdsFilesOf(realOriginal, copy) && holdsFilesOf(copy, realOriginal)))
		{
			throw new SessionRefusedException("CAT does not run the plugin " + original + ", which differs from the " +
				"copy of it that the request carries. " + remedyForChangedPlugin());
		}
	}

	/**
	 * Returns what the user can do when a plugin's original files are not the ones that the request carries.
	 *
	 * @return the sentence that says what to do
	 */
	private static String remedyForChangedPlugin()
	{
		return "Copy the plugin again, such as by running `start` again for an optimizer run, then request again.";
	}

	/**
	 * Indicates whether a directory holds each file of another one with the same content. A sandbox's placeholder files
	 * are not files of the other directory, as a request leaves them out.
	 *
	 * @param files     the directory whose files are looked for
	 * @param directory the directory that should hold them
	 * @return {@code true} if each entry of {@code files} that is not a directory is a regular file, and
	 *   {@code directory} holds a regular file with the same content at the same relative path
	 * @throws IOException if a file cannot be read
	 */
	private static boolean holdsFilesOf(Path files, Path directory) throws IOException
	{
		AtomicBoolean holdsAll = new AtomicBoolean(true);
		Files.walkFileTree(files, new SimpleFileVisitor<>()
		{
			@Override
			public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) throws IOException
			{
				if (SandboxPlaceholderFiles.isPlaceholder(file, attributes))
					return FileVisitResult.CONTINUE;
				Path counterpart = directory.resolve(files.relativize(file));
				if (attributes.isRegularFile() && Files.isRegularFile(counterpart, NOFOLLOW_LINKS) &&
					Files.mismatch(file, counterpart) == -1)
				{
					return FileVisitResult.CONTINUE;
				}
				holdsAll.set(false);
				return FileVisitResult.TERMINATE;
			}
		});
		return holdsAll.get();
	}
}
