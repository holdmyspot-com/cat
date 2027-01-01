package com.holdmyspot.cat.common.fakes.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.common.git.Git;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.List;

/**
 * Programs that a test has a repository's Git configuration name, as sandboxed code that can write the repository
 * might. Each program records its label in one file when Git runs it, so that the test reads which of them ran.
 */
public final class MarkerPrograms
{
	private final Path record;

	/**
	 * Creates programs that record that they ran in a file.
	 *
	 * @param record the file, which no program has written yet; it lies outside the repositories that name the programs
	 */
	public MarkerPrograms(Path record)
	{
		requireThat(Files.notExists(record), "recordAbsent").isTrue();
		this.record = record;
	}

	/**
	 * Returns a shell command, as a Git configuration value names a program, that records a label.
	 *
	 * @param label the label that the command records
	 * @return the command
	 */
	public String command(String label)
	{
		requireThat(label, "label").isNotBlank();
		return "echo " + label + " >> '" + record.toString().replace('\\', '/') + "'";
	}

	/**
	 * Returns a shell command, as a Git configuration value names a filter or a text converter, that records a label and
	 * passes its input on unchanged.
	 *
	 * @param label the label that the command records
	 * @return the command
	 */
	public String copyingCommand(String label)
	{
		return command(label) + " && cat";
	}

	/**
	 * Has a repository name a program that Git runs to ask which files changed. The program fails after it records that
	 * it ran, so that Git looks at the files itself and its output does not differ.
	 *
	 * @param repository the repository's work tree
	 * @throws IOException if the configuration cannot be written
	 */
	public void nameAsMonitor(Path repository) throws IOException
	{
		new Git(repository).run("config", "core.fsmonitor", command("fsmonitor") + " && false");
	}

	/**
	 * Has a repository name a required filter that Git runs on the content of each file that a pattern matches, when it
	 * checks the file out and when it reads it back.
	 *
	 * @param repository the repository's work tree
	 * @param filter     the filter's name, which is also the label that its programs record, followed by {@code -clean}
	 *                   or {@code -smudge}
	 * @param pattern    the attribute pattern that the filtered files match
	 * @throws IOException if the configuration cannot be written
	 */
	public void nameAsFilter(Path repository, String filter, String pattern) throws IOException
	{
		Git git = new Git(repository);
		git.run("config", "filter." + filter + ".clean", copyingCommand(filter + "-clean"));
		git.run("config", "filter." + filter + ".smudge", copyingCommand(filter + "-smudge"));
		git.run("config", "filter." + filter + ".required", "true");
		addAttributes(repository, pattern + " filter=" + filter);
	}

	/**
	 * Adds a line to the attributes that a repository keeps outside its work tree.
	 *
	 * @param repository the repository's work tree
	 * @param line       the pattern and its attributes
	 * @throws IOException if the attributes cannot be written
	 */
	public static void addAttributes(Path repository, String line) throws IOException
	{
		Path attributes = repository.resolve(".git/info/attributes");
		Files.createDirectories(repository.resolve(".git/info"));
		Files.writeString(attributes, line + "\n", UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
	}

	/**
	 * Installs a hook in a repository.
	 *
	 * @param repository the repository's work tree
	 * @param name       the hook's name, which is also the label that it records
	 * @throws IOException if the hook cannot be written
	 */
	public void installHook(Path repository, String name) throws IOException
	{
		Path hooks = Files.createDirectories(repository.resolve(".git/hooks"));
		writeProgram(hooks.resolve(name), name);
	}

	/**
	 * Writes a program that records a label, for Git to start by its path, such as a hook or a signing program.
	 *
	 * @param file  the program's file, which this method creates or overwrites
	 * @param label the label that the program records
	 * @return {@code file}
	 * @throws IOException if the program cannot be written
	 */
	public Path writeProgram(Path file, String label) throws IOException
	{
		Files.writeString(file, "#!/bin/sh\n" + command(label) + "\n", UTF_8);
		requireThat(file.toFile().setExecutable(true), "executable").isTrue();
		return file;
	}

	/**
	 * Returns what the programs recorded.
	 *
	 * @return the label of each program that ran, in the order in which they ran, with any arguments that Git passed to
	 *         it after the label; empty if none ran
	 * @throws IOException if the record cannot be read
	 */
	public List<String> ran() throws IOException
	{
		if (Files.notExists(record))
			return List.of();
		return Files.readAllLines(record, UTF_8);
	}
}
