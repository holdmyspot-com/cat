package com.holdmyspot.cat.common.optimizer.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.testng.annotations.Test;

/**
 * Audits the optimizer's sources for a check that tells a project path from an external one with
 * {@code isAbsolute()}.
 * <p>
 * On Windows a path with a root and no drive, such as {@code \external\x}, is not absolute, and on Linux the same text
 * is, so a check that asks {@code isAbsolute()} takes it for a project file only on Windows. Every such check asks
 * {@code PortablePaths.isRooted} instead. A test on Linux cannot tell the two apart, so this scan fails when a source
 * calls {@code isAbsolute} more often than the allowlist below says. The scan reads the code of each source with its
 * comments removed, and counts every {@code isAbsolute(} in it, including one in the text of a validation message.
 */
public final class RootedPathAuditTest
{
	/**
	 * The directories, relative to the {@code client} directory, whose sources the scan reads.
	 */
	private static final Map<String, String> SCANNED = Map.of(
		"common/cli/src/main/java/com/holdmyspot/cat/common/optimizer", "common",
		"claude/cli/src/main/java/com/holdmyspot/cat/claude/optimizer", "claude",
		"codex/cli/src/main/java/com/holdmyspot/cat/codex/optimizer", "codex");
	/**
	 * The calls that stay, as the number of occurrences of {@code isAbsolute(} in each source, relative to the
	 * {@code client} directory. Each of them concerns a path on the machine's own file system, which has a drive on
	 * Windows, or follows the call with a test of the root:
	 * <ul>
	 *   <li>the project root, a slot, a staged directory or file, an installation directory, a launcher, a runner
	 *   folder and a results folder that a validator requires to be absolute (the occurrences in
	 *   {@code StuckSlots}, {@code StagedTarget}, {@code SnapshotMismatchException}, {@code FileInventory},
	 *   {@code InventoryScanner}, {@code EvaluatorInfo}, {@code EvaluatorPluginBases}, {@code RunnerSessions},
	 *   {@code RegressionScenarios}, {@code ContractAuthorProtocol}, {@code InstalledPlugins}, {@code CodexExitNotice},
	 *   {@code CodexOptimizerBoundary} and {@code CodexHookProcess});</li>
	 *   <li>text that a person or a protocol supplies and that must name a path on this machine, which is refused
	 *   otherwise: {@code Cleanup}, {@code PeerTrialProtocol} and {@code PeerEvaluator};</li>
	 *   <li>{@code WorkspaceReader}, which tests the root of the same path next to the call;</li>
	 *   <li>{@code OptimizerCore}, whose stored campaign target is a path on this machine that is relativized against
	 *   the project root.</li>
	 * </ul>
	 * A call that decides whether a path is inside the project does not belong here: it asks
	 * {@code PortablePaths.isRooted}.
	 */
	private static final Map<String, Integer> ALLOWED = Map.ofEntries(
		Map.entry("common/cli/src/main/java/com/holdmyspot/cat/common/optimizer/execution/StuckSlots.java", 1),
		Map.entry("common/cli/src/main/java/com/holdmyspot/cat/common/optimizer/execution/StagedTarget.java", 2),
		Map.entry("common/cli/src/main/java/com/holdmyspot/cat/common/optimizer/execution/Cleanup.java", 1),
		Map.entry("common/cli/src/main/java/com/holdmyspot/cat/common/optimizer/execution/" +
			"SnapshotMismatchException.java", 1),
		Map.entry("common/cli/src/main/java/com/holdmyspot/cat/common/optimizer/contract/WorkspaceReader.java", 2),
		Map.entry("common/cli/src/main/java/com/holdmyspot/cat/common/optimizer/cli/PeerTrialProtocol.java", 1),
		Map.entry("common/cli/src/main/java/com/holdmyspot/cat/common/optimizer/cli/PeerEvaluator.java", 1),
		Map.entry("common/cli/src/main/java/com/holdmyspot/cat/common/optimizer/cli/OptimizerCore.java", 1),
		Map.entry("common/cli/src/main/java/com/holdmyspot/cat/common/optimizer/cli/EvaluatorPluginBases.java", 3),
		Map.entry("common/cli/src/main/java/com/holdmyspot/cat/common/optimizer/cli/EvaluatorInfo.java", 4),
		Map.entry("common/cli/src/main/java/com/holdmyspot/cat/common/optimizer/inventory/InventoryScanner.java", 1),
		Map.entry("common/cli/src/main/java/com/holdmyspot/cat/common/optimizer/inventory/FileInventory.java", 1),
		Map.entry("common/cli/src/main/java/com/holdmyspot/cat/common/optimizer/proposal/RegressionScenarios.java",
			2),
		Map.entry("common/cli/src/main/java/com/holdmyspot/cat/common/optimizer/proposal/" +
			"ContractAuthorProtocol.java", 4),
		Map.entry("common/cli/src/main/java/com/holdmyspot/cat/common/optimizer/adapter/RunnerSessions.java", 3),
		Map.entry("claude/cli/src/main/java/com/holdmyspot/cat/claude/optimizer/InstalledPlugins.java", 1),
		Map.entry("codex/cli/src/main/java/com/holdmyspot/cat/codex/optimizer/CodexExitNotice.java", 1),
		Map.entry("codex/cli/src/main/java/com/holdmyspot/cat/codex/optimizer/CodexOptimizerBoundary.java", 2),
		Map.entry("codex/cli/src/main/java/com/holdmyspot/cat/codex/optimizer/CodexHookProcess.java", 1));
	private static final Pattern BLOCK_COMMENT = Pattern.compile("/\\*.*?\\*/", Pattern.DOTALL);
	private static final Pattern LINE_COMMENT = Pattern.compile("//[^\\n]*");
	private static final Pattern CALL = Pattern.compile("isAbsolute\\(");

	/**
	 * Creates the test.
	 */
	public RootedPathAuditTest()
	{
	}

	/**
	 * Verifies that no optimizer source calls {@code isAbsolute} beyond the allowlist, so that a check that tells a
	 * project path from an external one cannot go back to it unnoticed.
	 */
	@Test
	public void projectChecksAskIfPathHasRoot()
	{
		// Requirement: R-I117
		Path client = clientDirectory();
		Map<String, Integer> found = new TreeMap<>();
		for (String directory : SCANNED.keySet())
		{
			Path root = client.resolve(directory);
			try (Stream<Path> files = Files.walk(root))
			{
				files.filter(file -> file.toString().endsWith(".java")).forEach(file ->
				{
					int count = calls(file);
					if (count > 0)
						found.put(client.relativize(file).toString().replace('\\', '/'), count);
				});
			}
			catch (IOException e)
			{
				throw new UncheckedIOException(e);
			}
		}
		requireThat(found, "isAbsoluteCalls").isEqualTo(new TreeMap<>(ALLOWED), "allowlist");
	}

	/**
	 * Counts the calls to {@code isAbsolute} in the code of a source.
	 *
	 * @param file the source
	 * @return the number of occurrences outside comments
	 * @throws UncheckedIOException if the source cannot be read
	 */
	private static int calls(Path file)
	{
		String code;
		try
		{
			code = Files.readString(file);
		}
		catch (IOException e)
		{
			throw new UncheckedIOException(e);
		}
		code = BLOCK_COMMENT.matcher(code).replaceAll("");
		code = LINE_COMMENT.matcher(code).replaceAll("");
		int count = 0;
		Matcher matcher = CALL.matcher(code);
		while (matcher.find())
			++count;
		return count;
	}

	/**
	 * Returns the {@code client} directory.
	 *
	 * @return the directory
	 */
	private static Path clientDirectory()
	{
		String value = System.getProperty("cat.client.directory");
		requireThat(value, "clientDirectory").isNotNull();
		return Path.of(value).toAbsolutePath().normalize();
	}
}
