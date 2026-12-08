package com.holdmyspot.cat.common.optimizer.port.contract.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.TemporaryDirectories;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.testng.annotations.Test;

/**
 * Tests {@link OldWordScan}.
 */
public final class OldWordScanTest
{
	/**
	 * Creates the test.
	 */
	public OldWordScanTest()
	{
	}

	/**
	 * Verifies that identifiers and file names are found, while comments, string literals, character literals and text
	 * blocks are not.
	 *
	 * @throws IOException if the module cannot be written
	 */
	@Test
	public void findsIdentifiersAndFileNamesOnly() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path module = cleanup.add(Files.createTempDirectory("old-word-scan-"));
			Path java = Files.createDirectories(module.resolve("src/main/java"));
			Files.writeString(java.resolve("Sample.java"), """
				class Sample
				{
					// The judge in a comment
					/** The judge in a Javadoc. */
					String text = "judge" + 'j' + \"""
						judge
						\""";
					int oldJudgeCount;
				}
				""");
			Files.createFile(Files.createDirectories(module.resolve("src/test/resources")).resolve("judge-versions.txt"));
			List<String> findings = OldWordScan.findings(module);
			requireThat(findings, "findings").containsExactly(List.of(
				"src/main/java/Sample.java: oldJudgeCount", "src/test/resources/judge-versions.txt: file name"));
		}
	}
}
