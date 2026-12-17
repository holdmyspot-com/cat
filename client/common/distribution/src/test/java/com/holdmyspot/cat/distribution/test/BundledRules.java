package com.holdmyspot.cat.distribution.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.that;

import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Enumeration;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Copies the bundled rule trees on the test class path into a plugin directory that a test owns.
 */
public final class BundledRules
{
	/**
	 * The paths, relative to a plugin's {@code rules} directory, of the rules that each harness supplies with its own
	 * content: the tier rules and the {@code harness.md} companion of a common rule.
	 */
	private static final Pattern HARNESS_RULES = Pattern.compile(
		"include/common/delegation/[a-z]+-agents\\.md|include/common/[a-z-]+/harness\\.md");
	/**
	 * A pattern that matches no path.
	 */
	private static final Pattern NO_PATHS = Pattern.compile("(?!)");

	/**
	 * Prevents instantiation.
	 */
	private BundledRules()
	{
	}

	/**
	 * Copies every bundled rule tree on the test class path into one plugin rule directory, without the tier rules and
	 * the companions that each harness supplies with its own content at one path, so routing leaves a reference to one
	 * of them unresolved; a test that reads one of them, or a resolved reference to one, uses
	 * {@link #copy(Path, String)} for each harness. Any other rule that two trees supply at the same path is copied
	 * once when both supply the same content, and the copy fails when their content differs.
	 *
	 * @param target the plugin's {@code rules} directory
	 * @throws NullPointerException if {@code target} is null
	 * @throws IOException if a rule tree cannot be read or copied, or if two rule trees supply one path with different
	 *                     content
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	public static void copy(Path target) throws IOException, URISyntaxException
	{
		requireThat(target, "target").isNotNull();
		copyRoots(target, ".*", HARNESS_RULES);
	}

	/**
	 * Copies the common rule tree and one harness's rule tree on the test class path into one plugin rule directory,
	 * as that harness's plugin holds them.
	 *
	 * @param target  the plugin's {@code rules} directory
	 * @param harness the harness whose rule tree to copy
	 * @throws NullPointerException if any argument is null
	 * @throws IOException          if a rule tree cannot be read or copied
	 * @throws URISyntaxException   if the class path returns a malformed resource location
	 */
	public static void copy(Path target, String harness) throws IOException, URISyntaxException
	{
		requireThat(target, "target").isNotNull();
		requireThat(harness, "harness").isNotNull();
		copyRoots(target, ".*(common|" + Pattern.quote(harness) + ")[-/]rules.*", NO_PATHS);
	}

	/**
	 * Copies the rule trees on the test class path whose location matches a pattern.
	 *
	 * @param target   the plugin's {@code rules} directory
	 * @param location a pattern that matches the location of each rule tree to copy
	 * @param skipped  a pattern that matches the relative path of each rule not to copy
	 * @throws IOException        if a rule tree cannot be read or copied, or if two rule trees supply one path with
	 *                            different content
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	private static void copyRoots(Path target, String location, Pattern skipped)
		throws IOException, URISyntaxException
	{
		Enumeration<URL> roots = BundledRules.class.getClassLoader().getResources("rules");
		requireThat(roots.hasMoreElements(), "hasBundledRules").isTrue();
		while (roots.hasMoreElements())
		{
			URL url = roots.nextElement();
			if (!url.toString().matches(location))
				continue;
			URI root = url.toURI();
			if (!root.getScheme().equals("jar"))
			{
				copyTree(Path.of(root), target, skipped);
				continue;
			}
			String jarLocation = root.getSchemeSpecificPart();
			Path jar = Path.of(new URI(jarLocation.substring(0, jarLocation.indexOf("!/"))));
			try (FileSystem contents = FileSystems.newFileSystem(jar))
			{
				copyTree(contents.getPath("/rules"), target, skipped);
			}
		}
	}

	/**
	 * Copies the regular files below one directory, preserving their relative paths and leaving a file that the target
	 * already holds with the same content.
	 *
	 * @param source  the directory to copy from
	 * @param target  the directory to copy into
	 * @param skipped a pattern that matches the relative path of each file not to copy
	 * @throws IOException if a file cannot be read or written, or if the target already holds a file at one of the
	 *                     paths with different content
	 */
	private static void copyTree(Path source, Path target, Pattern skipped) throws IOException
	{
		assert that(source, "source").isNotNull().elseThrow();
		assert that(target, "target").isNotNull().elseThrow();
		assert that(skipped, "skipped").isNotNull().elseThrow();
		try (Stream<Path> files = Files.walk(source))
		{
			for (Path file : files.filter(Files::isRegularFile).toList())
			{
				String relative = source.relativize(file).toString().replace('\\', '/');
				if (skipped.matcher(relative).matches())
					continue;
				Path destination = target.resolve(relative);
				if (Files.exists(destination))
				{
					if (Files.mismatch(file, destination) != -1)
						throw new IOException(relative + " is already copied with different content");
					continue;
				}
				Files.createDirectories(destination.getParent());
				Files.copy(file, destination);
			}
		}
	}
}
