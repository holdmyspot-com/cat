package com.holdmyspot.cat.codex.installer.test;

import com.holdmyspot.cat.codex.installer.CodexReleaseFacts;
import com.holdmyspot.cat.codex.installer.CodexReleaseFacts.ConfigurationLayout;
import com.holdmyspot.cat.codex.installer.CodexReleaseFacts.WorkspaceWrite;
import com.holdmyspot.cat.common.facts.FactSelection;
import com.holdmyspot.cat.common.facts.HarnessRelease;
import java.nio.file.Path;
import java.util.List;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

/**
 * Tests which of its recorded facts CAT reads a Codex session by, given the version of Codex that runs it. CAT scanned
 * Codex 0.160.0 alone.
 */
public final class CodexReleaseFactsTest
{
	/**
	 * Creates the test.
	 */
	public CodexReleaseFactsTest()
	{
	}

	/**
	 * Returns versions of Codex, and whether CAT keeps refusing what its facts do not cover for each.
	 *
	 * @return a version below the scanned one, the scanned one, one above it and an unknown one
	 */
	@DataProvider
	public Object[][] versions()
	{
		return new Object[][]{{"0.141.0", false}, {"0.160.0", true}, {"0.172.0", false}, {"", true}};
	}

	/**
	 * Verifies that a session of any version, or of an unknown one, is read by the facts of the scanned version, and
	 * that only a session of the scanned or an unknown version keeps the refusals of what no fact covers.
	 *
	 * @param version       the version, or an empty string if it is unknown
	 * @param keepsRefusals {@code true} if the refusals apply
	 */
	@Test(dataProvider = "versions")
	public void everyVersionReadsScannedFacts(String version, boolean keepsRefusals)
	{
		FactSelection selection = CodexReleaseFacts.select(HarnessRelease.parse(version).orElse(null));

		requireThat(selection.factsRelease(), "factsRelease").isEqualTo(HarnessRelease.of("0.160.0"));
		requireThat(selection.keepsRefusals(), "keepsRefusals").isEqualTo(keepsRefusals);

		ConfigurationLayout layout = CodexReleaseFacts.layout(selection);
		requireThat(layout.userConfiguration(), "userConfiguration").isEqualTo("config.toml");
		requireThat(layout.projectConfiguration(), "projectConfiguration").isEqualTo(Path.of(".codex/config.toml"));
		requireThat(selection.values(CodexReleaseFacts.WORKSPACE_WRITES), "workspaceWrites").
			containsExactly(List.of(WorkspaceWrite.values()));
		requireThat(selection.values(CodexReleaseFacts.FOLDER_WRITE_DENIALS), "denials").
			containsExactly(List.of(".git", ".codex", ".agents", ".aws"));
	}

	/**
	 * Verifies that the version is read from the line that {@code codex --version} prints, and from no other text.
	 */
	@Test
	public void versionIsReadFromVersionLine()
	{
		requireThat(CodexReleaseFacts.release("codex-cli 0.172.0").orElseThrow(), "release").
			isEqualTo(HarnessRelease.of("0.172.0"));
		requireThat(CodexReleaseFacts.release("unknown").isEmpty(), "unreadable").isTrue();
		requireThat(CodexReleaseFacts.release("0.172.0").isEmpty(), "withoutName").isTrue();
	}
}
