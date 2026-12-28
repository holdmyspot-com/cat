package com.holdmyspot.cat.common.optimizer.report.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.campaign.PromptCertificationParameters;
import com.holdmyspot.cat.common.optimizer.campaign.PromptCertificationRecord;
import com.holdmyspot.cat.common.optimizer.campaign.PromptCertificationRecord.CellResult;
import com.holdmyspot.cat.common.optimizer.campaign.MeasurementCondition;
import com.holdmyspot.cat.common.optimizer.campaign.MeasurementIdentity;
import com.holdmyspot.cat.common.optimizer.contract.PromptCertificationScope;
import com.holdmyspot.cat.common.optimizer.contract.Contract;
import com.holdmyspot.cat.common.optimizer.contract.TrialPlugin;
import com.holdmyspot.cat.common.optimizer.inventory.Sha256;
import com.holdmyspot.cat.common.optimizer.report.PromptCertifiedEnvironment;

import java.nio.file.Path;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.testng.annotations.Test;

/**
 * Tests {@link PromptCertifiedEnvironment}.
 */
public final class PromptCertifiedEnvironmentTest
{
	/**
	 * Creates the test.
	 */
	public PromptCertifiedEnvironmentTest()
	{
	}

	/**
	 * Prompt certification discloses the user's accepted changes and the earlier measurements that remain included.
	 */
	@Test
	public void disclosesAcceptedChanges()
	{
		// Requirement: R-M7
		MeasurementIdentity original = new MeasurementIdentity(Map.of(MeasurementCondition.EVALUATOR,
			"evaluator-original"));
		MeasurementIdentity accepted = original.acceptChanges(new MeasurementIdentity(
			Map.of(MeasurementCondition.EVALUATOR, "evaluator-accepted")));
		PromptCertifiedEnvironment environment = new PromptCertifiedEnvironment(accepted, List.of(), List.of(), List.of());

		String text = String.join("\n", environment.lines());

		requireThat(text, "disclosure").contains("retained earlier results").contains("did not verify equivalence").
			contains("evaluator-original").contains("evaluator-accepted");
	}

	/**
	 * A shared prompt certification names the loader and model evidence of both measured harnesses.
	 */
	@Test
	public void namesBothMeasuredHarnesses()
	{
		// Requirement: R-M7, R-L9
		MeasurementIdentity identity = new MeasurementIdentity(Map.of(), Map.of(
			"claude:example", Map.of(MeasurementCondition.PROVIDER, "claude", MeasurementCondition.HARNESS_VERSION,
				"2.1.286 (Claude Code)", MeasurementCondition.LOADER_FILES, ".claude/settings.json",
				MeasurementCondition.MODEL, "claude-haiku-4-5", MeasurementCondition.REASONING, "low"),
			"codex:example", Map.of(MeasurementCondition.PROVIDER, "codex", MeasurementCondition.HARNESS_VERSION,
				"codex-cli 0.160.0+41", MeasurementCondition.LOADER_FILES, "none",
				MeasurementCondition.MODEL, "gpt-6-luna", MeasurementCondition.REASONING, "low")));
		List<CellResult> cells = List.of(new CellResult("example", "claude:example", 100, 0, Map.of(), Map.of()),
			new CellResult("example", "codex:example", 100, 0, Map.of(), Map.of()));
		Sha256 snapshot = new Sha256("1".repeat(64));
		PromptCertificationRecord record = new PromptCertificationRecord(Path.of("rules/common.md"), 1,
			PromptCertificationScope.LATEST_VERSIONS, PromptCertificationParameters.current(1,
			Contract.DEFAULT_MINIMUM_PASS_RATE),
			cells, Map.of(), identity, Optional.of(snapshot));

		String lines = String.join("\n", PromptCertifiedEnvironment.of(record, List.of()).lines());

		requireThat(lines, "report").contains("Prompt certified snapshot " + snapshot.hex()).
			contains("Claude Code 2.1.286").contains("Codex 0.160.0+41").
			contains("Harness settings: the project's .claude/settings.json").contains("Harness settings: defaults").
			contains("claude-haiku-4-5, reasoning low").contains("gpt-6-luna, reasoning low");
	}

	/**
	 * A prompt certification measured by one peer reports the harness, loader and plugins recorded on its cell.
	 */
	@Test
	public void namesSolePeerHarness()
	{
		// Requirement: R-M7, R-L9
		MeasurementIdentity identity = new MeasurementIdentity(Map.of(), Map.of("example", Map.of(
			MeasurementCondition.PROVIDER, "claude", MeasurementCondition.HARNESS_VERSION, "2.1.286 (Claude Code)",
			MeasurementCondition.LOADER_FILES, ".claude/settings.json", MeasurementCondition.MODEL, "claude-haiku-4-5",
			MeasurementCondition.TRIAL_PLUGINS, "peer-tools@market", MeasurementCondition.PLUGIN_VERSIONS,
			"peer-tools@market 2.3.1", MeasurementCondition.SESSION_ENVIRONMENT_RELEASE, "1.0")));
		PromptCertificationRecord record = new PromptCertificationRecord(Path.of("rules/common.md"), 1,
			PromptCertificationScope.LATEST_VERSIONS, PromptCertificationParameters.current(1,
			Contract.DEFAULT_MINIMUM_PASS_RATE),
			List.of(new CellResult("example", "example", 100, 0, Map.of(), Map.of())), Map.of(), identity);

		String lines = String.join("\n", PromptCertifiedEnvironment.of(record, List.of()).lines());

		requireThat(lines, "report").contains("Claude Code 2.1.286").contains("Plugins: peer-tools@market 2.3.1").
			contains("Harness settings: the project's .claude/settings.json").contains("Model: claude-haiku-4-5").
			contains("Trial setup: as introduced in CAT 1.0");
	}

	/**
	 * A Claude Code prompt certification with a project-built and an installed trial plugin, one cell and a settings file
	 * of the project reads as the block that names each of them, followed by the limitation that trials ran with the
	 * machine's programs and outside sources, which CAT neither records nor controls.
	 */
	@Test
	public void namesTheProjectSettingsFiles()
	{
		// Requirement: R-M7, R-M8
		List<TrialPlugin> plugins = List.of(
			new TrialPlugin("cat", "a".repeat(64), new TrialPlugin.Build(List.of("./build"), Path.of("out")),
				List.of(), null),
			new TrialPlugin("formatter@acme-tools", "b".repeat(64), new TrialPlugin.Installed(), List.of(),
				null));
		Map<MeasurementCondition, String> values = new EnumMap<>(MeasurementCondition.class);
		values.putAll(MeasurementIdentity.ofPlugins(plugins, Map.of("cat", "1.0", "formatter@acme-tools", "2.3.1")).
			values());
		values.put(MeasurementCondition.PROVIDER, "claude");
		values.put(MeasurementCondition.HARNESS_VERSION, "2.1.286 (Claude Code)");
		values.put(MeasurementCondition.LOADER_FILES, ".claude/settings.json");
		values.put(MeasurementCondition.SESSION_ENVIRONMENT_RELEASE, "1.0");
		MeasurementIdentity identity = new MeasurementIdentity(values, Map.of("read-file/haiku-low", Map.of(
			MeasurementCondition.MODEL, "claude-haiku-4-5", MeasurementCondition.REASONING, "low")));

		PromptCertifiedEnvironment environment = new PromptCertifiedEnvironment(identity, List.of("read-file/haiku-low"),
			List.of(Path.of("CLAUDE.md"), Path.of(".cat/rules/common/support.md")), List.of());

		requireThat(String.join("\n", environment.lines()), "lines").isEqualTo("""
			Prompt certified for the following environment:

			Claude Code 2.1.286
			Plugins: cat 1.0 (built from the project), formatter@acme-tools 2.3.1
			Model: claude-haiku-4-5, reasoning low
			Prompt files loaded: CLAUDE.md, .cat/rules/common/support.md
			Harness settings: the project's .claude/settings.json, with your connection settings and tool restrictions \
			carried over
			Trial setup: as introduced in CAT 1.0

			Trials ran with this machine's programs and outside sources, such as MCP servers and websites, which CAT \
			neither records nor controls. To limit changes to them, run the campaign, and the sessions that later use \
			the prompt, in the same container image.""");
	}

	/**
	 * A Claude Code prompt certification without trial plugins or project settings files gives a model line for each
	 * cell, reads {@code defaults} for the settings, and marks each line whose condition the reporting session could not
	 * check.
	 */
	@Test
	public void readsDefaultsWithoutSettingsFiles()
	{
		// Requirement: R-M7, R-M8
		Map<MeasurementCondition, String> values = new EnumMap<>(MeasurementCondition.class);
		values.putAll(MeasurementIdentity.ofPlugins(List.of(), Map.of()).values());
		values.put(MeasurementCondition.PROVIDER, "claude");
		values.put(MeasurementCondition.HARNESS_VERSION, "2.1.286 (Claude Code)");
		values.put(MeasurementCondition.LOADER_FILES, "none");
		values.put(MeasurementCondition.SESSION_ENVIRONMENT_RELEASE, "1.0");
		MeasurementIdentity identity = new MeasurementIdentity(values, Map.of(
			"read-file/haiku-low", Map.of(MeasurementCondition.MODEL, "claude-haiku-4-5",
				MeasurementCondition.REASONING, "low"),
			"read-file/sonnet-high", Map.of(MeasurementCondition.MODEL, "claude-sonnet-5",
				MeasurementCondition.REASONING, "high")));

		PromptCertifiedEnvironment environment = new PromptCertifiedEnvironment(identity,
			List.of("read-file/haiku-low", "read-file/sonnet-high"), List.of(Path.of("CLAUDE.md")),
			List.of(MeasurementCondition.HARNESS_VERSION, MeasurementCondition.MODEL));

		requireThat(environment.lines(), "lines").isEqualTo(List.of(
			"Prompt certified for the following environment:",
			"",
			"Claude Code 2.1.286 (not checked)",
			"Plugins: none",
			"Model: claude-haiku-4-5, reasoning low (not checked)",
			"Model: claude-sonnet-5, reasoning high (not checked)",
			"Prompt files loaded: CLAUDE.md",
			"Harness settings: defaults, with your connection settings and tool restrictions carried over",
			"Trial setup: as introduced in CAT 1.0",
			"",
			"Trials ran with this machine's programs and outside sources, such as MCP servers and websites, which " +
				"CAT neither records nor controls. To limit changes to them, run the campaign, and the sessions that " +
				"later use the prompt, in the same container image."));
	}
}
