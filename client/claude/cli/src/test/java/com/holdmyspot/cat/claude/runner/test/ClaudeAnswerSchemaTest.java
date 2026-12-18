package com.holdmyspot.cat.claude.runner.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.claude.runner.ClaudeRunner;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.WindowsCommandLine;
import java.util.List;
import org.testng.annotations.Test;

/**
 * Tests that a Claude Code session whose launch names an answer schema asks Claude Code to hold its answers to it.
 */
public final class ClaudeAnswerSchemaTest
{
	private static final String SCHEMA = "{\"type\":\"object\",\"properties\":{\"rationale\":{\"type\":\"string\"," +
		"\"pattern\":\"\\\\S\"}},\"required\":[\"rationale\"],\"additionalProperties\":false}";

	/**
	 * Creates the test.
	 */
	public ClaudeAnswerSchemaTest()
	{
	}

	/**
	 * Verifies that the command passes the schema with {@code --json-schema}, and that a session without a schema
	 * keeps its command.
	 */
	@Test
	public void commandNamesAnswerSchema()
	{
		// Requirement: R-I220
		List<String> command = List.of("claude", "--print");

		requireThat(ClaudeRunner.withAnswerSchema(command, SCHEMA, Platform.LINUX_X64), "with").
			isEqualTo(List.of("claude", "--print", "--json-schema", SCHEMA));
		requireThat(ClaudeRunner.withAnswerSchema(command, null, Platform.LINUX_X64), "without").isEqualTo(command);
	}

	/**
	 * Verifies that on Windows, where Java passes the double quotes inside an argument unescaped, Claude Code reads the
	 * schema from its command line unchanged.
	 */
	@Test
	public void windowsCommandKeepsSchemaQuotes()
	{
		// Requirement: R-I220
		List<String> command = ClaudeRunner.withAnswerSchema(List.of("claude.exe", "--print"), SCHEMA,
			Platform.WINDOWS_X64);

		String commandLine = String.join(" ", command);
		requireThat(WindowsCommandLine.split(commandLine), "arguments").
			isEqualTo(List.of("claude.exe", "--print", "--json-schema", SCHEMA));
	}
}
