package com.holdmyspot.cat.claude.policy.test;

import static com.holdmyspot.cat.claude.policy.test.ClaudeSessionFixture.json;
import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static org.testng.Assert.expectThrows;

import com.holdmyspot.cat.claude.installer.Integration;
import com.holdmyspot.cat.codex.layout.CodexInstallation;
import com.holdmyspot.cat.common.FileReplacer;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.runner.policy.ParentPolicy;
import com.holdmyspot.cat.common.runner.policy.PolicyRefusal;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.testng.annotations.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Tests what install and repair do with user settings whose sandbox lets commands write Codex's CAT folders and lacks
 * the denials that install added for them.
 */
public final class SandboxRepairTest
{
	/**
	 * Creates the test.
	 */
	public SandboxRepairTest()
	{
	}

	/**
	 * Verifies that status finds the lost denials of Codex's CAT folders in settings that grant the whole home and those
	 * folders, and that install and repair add them back without removing the user's grants, after which the session's
	 * sandbox no longer lets its commands write those folders and CAT trusts them again.
	 *
	 * @throws IOException   if the fixture cannot be written or the settings cannot be read
	 * @throws PolicyRefusal if the policy is refused
	 */
	@Test
	public void repairRestoresLostCodexDenials() throws IOException, PolicyRefusal
	{
		// Requirement: R-I22
		try (ClaudeSessionFixture fixture = new ClaudeSessionFixture())
		{
			CodexInstallation codex = CodexInstallation.fromEnvironment(Map.of(), fixture.home);
			Path version = Files.createDirectories(codex.versionFolders().resolve("1.0+b1345051c3811"));
			Files.createDirectories(codex.marketplaceRoot());
			Files.createDirectories(codex.dataDirectory());
			Path catLocks = Files.createDirectories(fixture.home.resolve(".cat/locks"));
			List<Path> granted = List.of(fixture.home, codex.marketplaceRoot().getParent(), codex.marketplaceRoot(),
				codex.versionFolders(), codex.dataDirectory(), catLocks);
			List<String> quoted = new ArrayList<>();
			for (Path path : granted)
				quoted.add("\"" + json(path) + "\"");
			fixture.userSettings("""
				{"sandbox": {"enabled": true, "filesystem": {"allowWrite": [%s], "denyWrite": ["%s"]}}}""".formatted(
				String.join(", ", quoted), json(fixture.home.resolve(".claude.json"))));
			Integration integration = new Integration(Platform.LINUX_X64, List.of());
			Path settings = fixture.configuration.resolve("settings.json");
			List<String> denials = List.of(codex.marketplaceRoot().toString(), codex.versionFolders().toString(),
				codex.dataDirectory().toString());

			Map<String, List<String>> missing = integration.missingEntries(fixture.configuration, List.of(codex),
				catLocks, List.of());
			requireThat(missing, "missing").isEqualTo(Map.of("settings.json#sandbox.filesystem.denyWrite", denials));
			ParentPolicy before = fixture.policy();
			requireThat(before.mayWrite(version), "writableBefore").isTrue();
			expectThrows(PolicyRefusal.class, () -> before.requireTrustedTree(version));

			integration.installSandboxEntries(fixture.configuration, codex, catLocks,
				new FileReplacer(Platform.current(), () ->
				{
				}, Clock.systemUTC()));

			requireThat(integration.missingEntries(fixture.configuration, List.of(codex), catLocks, List.of()),
				"missingAfter").isEmpty();
			JsonNode filesystem = JsonMapper.builder().build().readTree(settings.toFile()).
				path("sandbox").path("filesystem");
			List<String> allowWrite = new ArrayList<>();
			for (JsonNode entry : filesystem.path("allowWrite"))
				allowWrite.add(entry.asString());
			List<String> denyWrite = new ArrayList<>();
			for (JsonNode entry : filesystem.path("denyWrite"))
				denyWrite.add(entry.asString());
			requireThat(allowWrite, "allowWrite").isEqualTo(granted.stream().map(Path::toString).toList());
			requireThat(denyWrite, "denyWrite").containsAll(denials);
			ParentPolicy after = fixture.policy();
			requireThat(after.mayWrite(version), "writableAfter").isFalse();
			requireThat(after.mayWrite(catLocks), "locksWritable").isTrue();
			after.requireTrustedTree(version);
		}
	}
}
