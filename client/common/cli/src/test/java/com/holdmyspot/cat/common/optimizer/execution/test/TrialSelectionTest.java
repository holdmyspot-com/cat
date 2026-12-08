package com.holdmyspot.cat.common.optimizer.execution.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.campaign.Harness;
import com.holdmyspot.cat.common.optimizer.contract.Contract;
import com.holdmyspot.cat.common.optimizer.contract.Dependent;
import com.holdmyspot.cat.common.optimizer.contract.TrialPlugin;
import com.holdmyspot.cat.common.optimizer.contract.test.ContractFixtures;
import com.holdmyspot.cat.common.optimizer.execution.TrialSelection;
import com.holdmyspot.cat.common.optimizer.port.SourceSelection;
import com.holdmyspot.cat.common.test.RootedPaths;

import java.nio.file.Path;
import java.util.List;
import java.util.Set;

import org.testng.annotations.Test;

/**
 * Verifies that a trial's base selection holds the files that load the prompt system and nothing else of the project.
 */
public final class TrialSelectionTest
{
	/**
	 * Creates the test.
	 */
	public TrialSelectionTest()
	{
	}

	/**
	 * Verifies that the base selection holds the prompt sources, the harness's project files, the in-project loader
	 * configuration, the project rules, the files that plugin mappings cover and the in-project dependents, and leaves
	 * out the project's other files, including CAT's other project files.
	 */
	@Test
	public void baseHoldsOnlyThePromptSystem()
	{
		// Requirement: R-W15
		Contract base = ContractFixtures.contract();
		Contract contract = ContractFixtures.withDependents(new Contract(base.requirements(), base.tests(),
				base.profiles(), base.evaluator(), base.limitations(),
				base.minimumPassRate(), base.salt(), base.dependents()),
			List.of(new Dependent(Dependent.Location.PROJECT, "", Path.of("scripts/repair.sh"),
				new Dependent.WholeFile(), "Repairs a file.")));
		TrialPlugin plugin = new TrialPlugin("cat", "a".repeat(64),
			new TrialPlugin.Build(List.of("build"), Path.of("out")),
			List.of(new TrialPlugin.Mapping(Path.of("plugin/rules"), Path.of("rules"))), null);

		SourceSelection selection = TrialSelection.base(Harness.CODEX, Set.of(Path.of("docs/prompt.md")),
			Set.of(Path.of(".codex/config.toml"), Path.of("/home/user/.codex/config.toml")), contract,
			List.of(plugin));

		for (String selected : List.of("docs/prompt.md", "module/AGENTS.md", "AGENTS.override.md",
			".agents/skills/a/SKILL.md", ".codex/config.toml", ".cat/rules/r.md", "plugin/rules/x.md",
			"scripts/repair.sh"))
		{
			requireThat(selection.selects(Path.of(selected)), selected).isTrue();
		}
		for (String left : List.of("docs/other.md", "src/Main.java", "plugin/other.md", "module/CLAUDE.md",
			"build/generated.md", ".cat/tests/t/scenario.md", ".cat/config.json"))
		{
			requireThat(selection.selects(Path.of(left)), left).isFalse();
		}
	}

	/**
	 * Verifies that a loader configuration path that starts at a root without a drive is external, so the base selection
	 * accepts it rather than refusing it as a rooted project-relative source.
	 *
	 * @param text the path text
	 */
	@Test(dataProvider = "rootedTexts", dataProviderClass = RootedPaths.class)
	public void rootedLoaderConfigurationIsExternal(String text)
	{
		SourceSelection selection = TrialSelection.base(Harness.CODEX, Set.of(Path.of("docs/prompt.md")),
			Set.of(Path.of(text)), List.of());
		requireThat(selection.selects(Path.of(text)), text).isFalse();
	}

	/**
	 * Verifies that before a contract exists, the base selection holds the prompt sources, the harness's project files,
	 * the in-project loader configuration, the project rules and the files that plugin mappings cover.
	 */
	@Test
	public void baseBeforeContractHoldsThePromptSystem()
	{
		// Requirement: R-W15
		TrialPlugin plugin = new TrialPlugin("cat", "a".repeat(64),
			new TrialPlugin.Build(List.of("build"), Path.of("out")),
			List.of(new TrialPlugin.Mapping(Path.of("plugin/rules"), Path.of("rules"))), null);

		SourceSelection selection = TrialSelection.base(Harness.CLAUDE, Set.of(Path.of("docs/prompt.md")),
			Set.of(Path.of(".claude/settings.json")), List.of(plugin));

		for (String selected : List.of("docs/prompt.md", "module/CLAUDE.md", "CLAUDE.local.md",
			".claude/skills/a/SKILL.md", ".cat/rules/r.md", "plugin/rules/x.md"))
		{
			requireThat(selection.selects(Path.of(selected)), selected).isTrue();
		}
		for (String left : List.of("docs/other.md", "src/Main.java", "module/AGENTS.md", ".codex/config.toml"))
			requireThat(selection.selects(Path.of(left)), left).isFalse();
	}

	/**
	 * Verifies that the base selection holds each file that the contract declares its target refers to, whether or not
	 * a loader loads it, and leaves out a project file that the target mentions without declaring it.
	 */
	@Test
	public void baseHoldsDeclaredReferencedFilesOnly()
	{
		Contract contract = ContractFixtures.withReferencedFiles(ContractFixtures.contract(),
			List.of(Path.of("docs/reply-rules.md"), Path.of("docs/style/tone.md")));

		SourceSelection selection = TrialSelection.base(Harness.CLAUDE, Set.of(Path.of("docs/prompt.md")),
			Set.of(Path.of(".claude/settings.json")), contract, List.of());

		requireThat(selection.selects(Path.of("docs/reply-rules.md")), "declaredLink").isTrue();
		requireThat(selection.selects(Path.of("docs/style/tone.md")), "declaredNested").isTrue();
		requireThat(selection.selects(Path.of("docs/other-rules.md")), "undeclared").isFalse();
		requireThat(selection.selects(Path.of("docs/style/other.md")), "undeclaredNested").isFalse();
	}

	/**
	 * Verifies that a source selection refuses a root that starts at a root.
	 *
	 * @param text the root's text
	 */
	@Test(dataProvider = "rootedTexts", dataProviderClass = RootedPaths.class,
		expectedExceptions = IllegalArgumentException.class)
	public void refusesRootedSelectionRoot(String text)
	{
		new SourceSelection(Set.of(Path.of(text)), Set.of(), List.of());
	}
}
