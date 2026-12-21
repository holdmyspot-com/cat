package com.holdmyspot.cat.claude.runner.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.testng.annotations.Test;

/**
 * Tests the executor agent definitions that the Claude Code plugin ships.
 */
public final class ExecutorAgentsTest
{
	private static final Path ARTIFACT = Path.of("../plugin/src/main/resources");
	/**
	 * The frontmatter of an agent definition.
	 */
	private static final Pattern FRONTMATTER = Pattern.compile("(?s)\\A---\\R(.*?)\\R---");
	/**
	 * The {@code tools} entry of an agent's frontmatter.
	 */
	private static final Pattern TOOLS = Pattern.compile("(?m)^tools:[ \\t]*(.*?)[ \\t]*$");

	/**
	 * Creates the test.
	 */
	public ExecutorAgentsTest()
	{
	}

	/**
	 * Verifies that every executor agent can call {@code Monitor}, so that it waits for a condition without sleeping in
	 * the foreground, and {@code TaskStop}, so that it stops a background task or monitor that it started before it
	 * reports.
	 *
	 * @throws IOException if the agents folder or a definition cannot be read
	 */
	@Test
	public void executorsListMonitorAndTaskStop() throws IOException
	{
		List<Path> executors;
		try (Stream<Path> files = Files.list(ARTIFACT.resolve("agents")))
		{
			executors = files.filter(file -> file.getFileName().toString().startsWith("executor-")).sorted().toList();
		}
		List<String> names = executors.stream().map(file -> file.getFileName().toString()).toList();
		requireThat(names, "names").isEqualTo(
			List.of("executor-high.md", "executor-low.md", "executor-medium.md", "executor-xhigh.md"));
		for (Path executor : executors)
		{
			String name = executor.getFileName().toString();
			Matcher frontmatter = FRONTMATTER.matcher(Files.readString(executor));
			requireThat(frontmatter.find(), name + ".hasFrontmatter").isTrue();
			Matcher toolsEntry = TOOLS.matcher(frontmatter.group(1));
			requireThat(toolsEntry.find(), name + ".hasTools").isTrue();
			List<String> tools = Arrays.stream(toolsEntry.group(1).split(",")).map(String::trim).toList();
			requireThat(tools, name + ".tools").contains("Monitor").contains("TaskStop");
		}
	}
}
