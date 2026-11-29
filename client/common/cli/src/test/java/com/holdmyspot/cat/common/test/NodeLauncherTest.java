package com.holdmyspot.cat.common.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.testng.Assert.expectThrows;

import com.holdmyspot.cat.common.NodeLauncher;
import com.holdmyspot.cat.common.TemporaryDirectories;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;

/**
 * Tests {@link NodeLauncher}.
 */
public final class NodeLauncherTest
{
	/**
	 * Creates the test.
	 */
	public NodeLauncherTest()
	{
	}

	/**
	 * Returns the first lines of scripts that Node.js runs.
	 *
	 * @return the first lines
	 */
	@DataProvider
	public static Object[][] nodeScripts()
	{
		return new Object[][]
		{
			{"#!/usr/bin/env node"},
			{"#!/usr/bin/env -S node --no-warnings"},
			{"#!/usr/bin/env NODE_ENV=production node"},
			{"#!/usr/local/bin/node"},
			{"#!/usr/bin/nodejs"}
		};
	}

	/**
	 * Verifies that the launcher is recognized through the link that {@code PATH} finds, whichever way its script names
	 * Node.js, and that the refusal names the real path, the script's first line and the fix.
	 *
	 * @param shebang the script's first line
	 * @throws IOException if the fixture cannot be created
	 */
	@Test(dataProvider = "nodeScripts")
	public void refusesScriptThatNodeRuns(String shebang) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("node-launcher-")).toRealPath();
			Path script = Files.writeString(root.resolve("codex.js"), shebang + "\nconsole.log(1);\n");
			Path link = Files.createSymbolicLink(root.resolve("codex"), script.getFileName());

			IOException refused = expectThrows(IOException.class, () -> NodeLauncher.requireNative(link));

			requireThat(refused.getMessage(), "message").contains("npm's Node.js launcher").contains(script.toString()).
				contains(shebang).contains("native Codex").contains("Homebrew").contains("first on PATH");
			requireThat(NodeLauncher.refusal(link).orElseThrow(), "refusal").isEqualTo(refused.getMessage());
		}
	}

	/**
	 * Returns the contents of programs that start without {@code node}.
	 *
	 * @return the contents
	 */
	@DataProvider
	public static Object[][] programs()
	{
		return new Object[][]
		{
			{new byte[]{0x7f, 'E', 'L', 'F', 2, 1, 1}},
			{new byte[]{}},
			{"#!/bin/sh\nexec codex-native \"$@\"\n".getBytes(UTF_8)},
			{"#!/usr/bin/env python3\n".getBytes(UTF_8)},
			{"#!/usr/bin/env\n".getBytes(UTF_8)},
			{"// node\n".getBytes(UTF_8)}
		};
	}

	/**
	 * Verifies that a native executable, an empty file and a script of another interpreter are accepted.
	 *
	 * @param content the program's content
	 * @throws IOException if the fixture cannot be created
	 */
	@Test(dataProvider = "programs")
	public void acceptsProgramThatStartsWithoutNode(byte[] content) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("node-launcher-")).toRealPath();
			Path program = Files.write(root.resolve("codex"), content);

			NodeLauncher.requireNative(program);

			requireThat(NodeLauncher.refusal(program), "refusal").isEmpty();
		}
	}
}
