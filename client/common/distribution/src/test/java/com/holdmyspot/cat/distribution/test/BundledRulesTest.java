package com.holdmyspot.cat.distribution.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import com.holdmyspot.cat.common.TemporaryDirectories;
import org.testng.annotations.Test;

/**
 * Tests {@link BundledRules}.
 */
public final class BundledRulesTest
{
	/**
	 * The path, relative to a plugin's {@code rules} directory, of a rule that the common rule tree supplies.
	 */
	private static final String COMMON_RULE = "include/common/delegation.md";

	/**
	 * Creates the test.
	 */
	public BundledRulesTest()
	{
	}

	/**
	 * Verifies that copying the rule trees fails, naming the path, when a rule's path already holds different content,
	 * so that two trees that supply one path with different text cannot leave a test reading whichever came first.
	 *
	 * @throws IOException        if the folder cannot be created or written
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	@Test
	public void differingDuplicateFails() throws IOException, URISyntaxException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path rules = cleanup.add(Files.createTempDirectory("cat-bundled-rules-")).resolve("rules");
			Path rule = rules.resolve(COMMON_RULE);
			Files.createDirectories(rule.getParent());
			Files.writeString(rule, "Different text.\n");
			IOException failure = null;
			try
			{
				BundledRules.copy(rules);
			}
			catch (IOException e)
			{
				failure = e;
			}
			requireThat(failure, "failure").isNotNull();
			requireThat(failure.getMessage(), "message").contains(COMMON_RULE);
		}
	}

	/**
	 * Verifies that copying every rule tree leaves out the tier rules and the harness companions, which each harness
	 * supplies with its own content at one path, and that copying one harness's rules includes them, so that a test
	 * copying every tree neither fails on them nor reads one harness's rule as the other's.
	 *
	 * @throws IOException        if the folder cannot be created or written
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	@Test
	public void everyTreeOmitsHarnessRules() throws IOException, URISyntaxException
	{
		String tierRule = "include/common/delegation/executor-agents.md";
		String companion = "include/common/cat-update/harness.md";
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path every = cleanup.add(Files.createTempDirectory("cat-bundled-rules-")).resolve("rules");
			BundledRules.copy(every);
			requireThat(every.resolve(COMMON_RULE), "commonRule").isRegularFile();
			requireThat(Files.exists(every.resolve(tierRule)), "tierRuleCopied").isFalse();
			requireThat(Files.exists(every.resolve(companion)), "companionCopied").isFalse();
			for (String harness : List.of("claude", "codex"))
			{
				Path one = cleanup.add(Files.createTempDirectory("cat-bundled-rules-")).resolve("rules");
				BundledRules.copy(one, harness);
				requireThat(one.resolve(tierRule), harness + ".tierRule").isRegularFile();
				requireThat(one.resolve(companion), harness + ".companion").isRegularFile();
			}
		}
	}

	/**
	 * Verifies that copying the rule trees keeps a rule whose path already holds the same content, so that two trees
	 * that supply one path with the same text copy without failing.
	 *
	 * @throws IOException        if the folder cannot be created, written or read
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	@Test
	public void identicalDuplicateIsKept() throws IOException, URISyntaxException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path first = cleanup.add(Files.createTempDirectory("cat-bundled-rules-")).resolve("rules");
			BundledRules.copy(first, "claude");
			Path rules = cleanup.add(Files.createTempDirectory("cat-bundled-rules-")).resolve("rules");
			Path rule = rules.resolve(COMMON_RULE);
			Files.createDirectories(rule.getParent());
			Files.copy(first.resolve(COMMON_RULE), rule);
			BundledRules.copy(rules);
			requireThat(Files.mismatch(first.resolve(COMMON_RULE), rule), "mismatch").isEqualTo(-1L);
		}
	}
}
