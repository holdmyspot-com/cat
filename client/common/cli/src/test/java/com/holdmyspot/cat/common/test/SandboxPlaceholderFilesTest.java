package com.holdmyspot.cat.common.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static org.testng.Assert.expectThrows;

import com.holdmyspot.cat.common.ExecutableFiles.ProcessLauncher;
import com.holdmyspot.cat.common.PortableFiles;
import com.holdmyspot.cat.common.SandboxPlaceholderFiles;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.git.Git;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;

import org.testng.SkipException;
import org.testng.annotations.Test;

/**
 * Verifies that {@link SandboxPlaceholderFiles} recognizes the empty files that Claude Code's sandbox leaves in a
 * project, and no file that a user or a Git checkout makes.
 */
public final class SandboxPlaceholderFilesTest
{
	/**
	 * Creates the test.
	 */
	public SandboxPlaceholderFilesTest()
	{
	}

	/**
	 * Verifies that an empty file that nobody may write and that Git does not track is a placeholder, inside a
	 * repository and outside any, and that a tracked, a writable, a non-empty, a missing file and a link to a placeholder
	 * are not.
	 *
	 * @throws IOException if the fixture cannot be created or Git fails
	 */
	@Test
	public void recognizesUntrackedEmptyUnwritableFiles() throws IOException
	{
		// Requirement: R-I123
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-placeholder-"));
			if (!PortableFiles.hasModes(root))
				throw new SkipException("The file system has no POSIX modes, and no such sandbox runs on it");
			Path repository = Files.createDirectories(root.resolve("repository"));
			Git git = new Git(repository);
			git.run("init", "--quiet");
			Path untracked = readOnly(repository.resolve(".claude/settings.json"), "");
			Path ignored = readOnly(repository.resolve(".bashrc"), "");
			Files.writeString(repository.resolve(".gitignore"), ".bashrc\n");
			Path tracked = Files.writeString(repository.resolve("tracked.md"), "");
			git.run("add", "tracked.md");
			PortableFiles.setReadOnly(tracked);
			Path writable = Files.writeString(repository.resolve(".mcp.json"), "");
			Path nonEmpty = readOnly(repository.resolve(".gitconfig"), "[user]\n");
			Path outside = readOnly(root.resolve("outside/.bashrc"), "");
			Path link = Files.createSymbolicLink(repository.resolve("link"), untracked);

			requireThat(SandboxPlaceholderFiles.isPlaceholder(untracked), "untracked").isTrue();
			requireThat(SandboxPlaceholderFiles.isPlaceholder(ignored), "ignored").isTrue();
			requireThat(SandboxPlaceholderFiles.isPlaceholder(outside), "outside").isTrue();
			requireThat(SandboxPlaceholderFiles.isPlaceholder(tracked), "tracked").isFalse();
			requireThat(SandboxPlaceholderFiles.isPlaceholder(writable), "writable").isFalse();
			requireThat(SandboxPlaceholderFiles.isPlaceholder(nonEmpty), "nonEmpty").isFalse();
			requireThat(SandboxPlaceholderFiles.isPlaceholder(link), "link").isFalse();
			requireThat(SandboxPlaceholderFiles.isPlaceholder(repository.resolve("missing")), "missing").isFalse();
		}
	}

	/**
	 * Verifies that a failure of Git other than "not a repository" is reported, naming the file and Git's message,
	 * rather than counted as "the file is not tracked", which would hide a tracked empty read-only file. A repository
	 * whose index is corrupt stands in for such a failure.
	 *
	 * @throws IOException if the fixture cannot be created or Git fails
	 */
	@Test
	public void reportsOtherGitFailures() throws IOException
	{
		// Requirement: R-I123
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-placeholder-"));
			if (!PortableFiles.hasModes(root))
				throw new SkipException("The file system has no POSIX modes, and no such sandbox runs on it");
			Path repository = Files.createDirectories(root.resolve("repository"));
			Git git = new Git(repository);
			git.run("init", "--quiet");
			Path tracked = Files.writeString(repository.resolve("tracked.md"), "");
			git.run("add", "tracked.md");
			PortableFiles.setReadOnly(tracked);
			Files.writeString(repository.resolve(".git/index"), "corrupt");

			IOException failure = expectThrows(IOException.class, () -> SandboxPlaceholderFiles.isPlaceholder(tracked));
			requireThat(failure.getMessage(), "message").contains(tracked.toString()).contains("fatal: ").
				contains("index");
		}
	}

	/**
	 * Verifies that Git's status 128 with the message "not a git repository" counts as "no repository" when a warning
	 * line precedes the message, as when Git cannot read a configuration file before it fails to find a repository,
	 * and that a warning before another fatal message is still reported. No real Git setup prints the warning
	 * reliably, so a launcher replaces Git's process with one that prints the messages. The fake answers a configuration
	 * listing with status 1, as Git does outside a repository.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void ignoresWarningBeforeNoRepositoryMessage() throws IOException
	{
		// Requirement: R-I123
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-placeholder-"));
			if (!PortableFiles.hasModes(root))
				throw new SkipException("The file system has no POSIX modes, and no such sandbox runs on it");
			Path file = readOnly(root.resolve(".bashrc"), "");
			BasicFileAttributes attributes = Files.readAttributes(file, BasicFileAttributes.class,
				LinkOption.NOFOLLOW_LINKS);
			String warning = "warning: unable to access '" + root + "/attributes': Permission denied";
			String noRepository = "fatal: not a git repository (or any of the parent directories): .git";

			requireThat(SandboxPlaceholderFiles.isPlaceholder(file, attributes,
				printing(warning + "\n" + noRepository + "\n")), "isPlaceholder").isTrue();
			IOException failure = expectThrows(IOException.class, () -> SandboxPlaceholderFiles.isPlaceholder(file,
				attributes, printing(warning + "\nfatal: index file corrupt\n")));
			requireThat(failure.getMessage(), "message").contains(file.toString()).contains("fatal: index file corrupt");
		}
	}

	/**
	 * Creates a launcher whose Git process prints fixed text. The fake answers a configuration listing with status 1,
	 * as Git does outside a repository.
	 *
	 * @param output the text that the process prints
	 * @return a launcher that starts a process that prints {@code output} and exits with status 128
	 */
	private static ProcessLauncher printing(String output)
	{
		return builder ->
		{
			// Git answers a configuration listing outside a repository, with status 1 when no entry matches
			if (builder.command().contains("--get-regexp"))
				builder.command("sh", "-c", "exit 1");
			else
				builder.command("sh", "-c", "printf '%s' \"$1\"; exit 128", "sh", output);
			return builder.start();
		};
	}

	/**
	 * Writes a UTF-8 file, creating its parent directories, and takes away every write permission.
	 *
	 * @param file the file to write
	 * @param text the file's text
	 * @return {@code file}
	 * @throws IOException if the file cannot be written
	 */
	private static Path readOnly(Path file, String text) throws IOException
	{
		Files.createDirectories(file.getParent());
		Files.writeString(file, text);
		PortableFiles.setReadOnly(file);
		return file;
	}
}
