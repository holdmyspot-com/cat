package com.holdmyspot.cat.common.optimizer.cli.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.fakes.test.RetiredNames;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.optimizer.campaign.Admission;
import com.holdmyspot.cat.common.optimizer.campaign.Allocation;
import com.holdmyspot.cat.common.optimizer.campaign.AllocationRule;
import com.holdmyspot.cat.common.optimizer.campaign.Campaign;
import com.holdmyspot.cat.common.optimizer.campaign.CampaignEvent;
import com.holdmyspot.cat.common.optimizer.campaign.Harness;
import com.holdmyspot.cat.common.optimizer.campaign.Header;
import com.holdmyspot.cat.common.optimizer.campaign.Lifecycle;
import com.holdmyspot.cat.common.optimizer.campaign.LogicalTrial;
import com.holdmyspot.cat.common.optimizer.campaign.Purpose;
import com.holdmyspot.cat.common.optimizer.campaign.Transitions;
import com.holdmyspot.cat.common.optimizer.campaign.test.Builder;
import com.holdmyspot.cat.common.optimizer.cli.CommandRefusedException;
import com.holdmyspot.cat.common.optimizer.cli.HarnessMetadata;
import com.holdmyspot.cat.common.optimizer.cli.HarnessObservations;
import com.holdmyspot.cat.common.optimizer.cli.PromptOptimizerCli;
import com.holdmyspot.cat.common.optimizer.contract.DerivedSource;
import com.holdmyspot.cat.common.optimizer.contract.PromptConfiguration;
import com.holdmyspot.cat.common.optimizer.contract.TrialPlugin;
import com.holdmyspot.cat.common.optimizer.contract.test.ContractFixtures;
import com.holdmyspot.cat.common.optimizer.inventory.InventoryScanner;
import com.holdmyspot.cat.common.optimizer.port.HookRegistration;
import com.holdmyspot.cat.common.optimizer.port.LoadedSources;
import com.holdmyspot.cat.common.optimizer.port.PluginBase;
import com.holdmyspot.cat.common.optimizer.port.UnreachableReference;
import com.holdmyspot.cat.common.optimizer.port.test.FakeProfileInventory;
import com.holdmyspot.cat.common.optimizer.port.test.FakeSessionPort;
import com.holdmyspot.cat.common.optimizer.store.CampaignStore;
import com.holdmyspot.cat.common.optimizer.store.TrialRecovery;
import com.holdmyspot.cat.common.runner.AuthenticationOptions;
import com.holdmyspot.cat.common.runner.RetainedTrialResponse;
import com.holdmyspot.cat.common.runner.RetainedTrialResponse.HarnessSession;
import com.holdmyspot.cat.common.runner.RetainedTrialResponse.Identity;
import com.holdmyspot.cat.common.runner.RetainedTrialResponse.Status;
import com.holdmyspot.cat.common.runner.SessionRequestAccess;
import com.holdmyspot.cat.common.secrets.OptimizerCommandScopeSecrets;
import com.holdmyspot.cat.common.test.ExitedProcess;
import java.util.concurrent.atomic.AtomicReference;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

/**
 * Tests shared optimizer command scope ownership and failure output.
 */
public final class PromptOptimizerCliTest
{
	/**
	 * Creates the test.
	 */
	public PromptOptimizerCliTest()
	{
	}

	/**
	 * Verifies that the metadata command inspects the staged target without initializing an optimizer campaign.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void reportsStagedHarnessMetadata() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory("prompt-optimizer-harness-"));
			Path staged = Files.createDirectory(project.resolve("staged"));
			String target = "rules.md";
			Files.writeString(project.resolve(target), "Working tree contents");
			Files.writeString(staged.resolve(target), "Staged contents");
			Harness harness = Harness.values()[0];
			ByteArrayOutputStream bytes = new ByteArrayOutputStream();
			try (TestOptimizerCommandScope<FakeSessionPort> scope = TestOptimizerCommandScope.of(harness, project);
				PrintStream out = new PrintStream(bytes, true, StandardCharsets.UTF_8))
			{
				scope.userLoaderSettings("private fixture setting");
				scope.sessions().loading((root, plugins) ->
				{
					requireThat(root, "root").isEqualTo(staged);
					requireThat(plugins, "plugins").isEmpty();
					return new LoadedSources(List.of(), List.of(new DerivedSource(target, "Imported project rule")),
						List.of(), List.of(), List.of());
				});

				int exit = PromptOptimizerCli.run(new String[]{"harness-info", project.toString(), staged.toString(),
					target}, _ -> scope, ZoneOffset.UTC, out);

				requireThat(exit, "exit").isEqualTo(0);
				String report = bytes.toString(StandardCharsets.UTF_8);
				requireThat(report, "report").doesNotContain("private fixture setting");
				HarnessMetadata result = HarnessMetadata.read(JsonMapper.builder().build(),
					new ByteArrayInputStream(bytes.toByteArray()));
				requireThat(result.harness(), "harness").isEqualTo(harness);
				requireThat(result.roleProfile(), "roleProfile").isEqualTo(ContractFixtures.evaluator().profile());
				requireThat(result.profiles().inventory(), "inventory").isEqualTo(FakeProfileInventory.INVENTORY);
				requireThat(result.loaderFiles(), "stagedLoaderFiles").isEmpty();
				requireThat(result.loaderPaths().orElseThrow(), "configuredLoaderPaths").size().isEqualTo(1);
				requireThat(result.loadedSources(), "loadedSources").
					isEqualTo(List.of(new DerivedSource(target, "Imported project rule")));
				requireThat(result.refusal().isEmpty(), "refusal").isTrue();
			}
			requireThat(Files.exists(project.resolve(".cat/sessions")), "sessionsRootExists").isFalse();
		}
	}

	/**
	 * Verifies that the metadata command's report carries the project settings files that the harness's trials do not
	 * load and the settings that those files hold.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	// Requirement: R-I258
	@Test
	public void harnessReportCarriesUnloadedSettings() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory("prompt-optimizer-unloaded-"));
			String target = "rules.md";
			Files.writeString(project.resolve(target), "Fixture instructions");
			List<Path> files = List.of(Path.of("settings/harness.toml"));
			List<String> settings = List.of("the setting `model` of `settings/harness.toml`");
			ByteArrayOutputStream bytes = new ByteArrayOutputStream();
			try (TestOptimizerCommandScope<FakeSessionPort> scope = TestOptimizerCommandScope.of(Harness.values()[0],
				project);
				PrintStream out = new PrintStream(bytes, true, StandardCharsets.UTF_8))
			{
				scope.sessions().leavingUnloaded(files, settings);

				int exit = PromptOptimizerCli.run(new String[]{"harness-info", project.toString(), project.toString(),
					target}, _ -> scope, ZoneOffset.UTC, out);

				requireThat(exit, "exit").isEqualTo(0);
			}
			HarnessMetadata result = HarnessMetadata.read(JsonMapper.builder().build(),
				new ByteArrayInputStream(bytes.toByteArray()));
			requireThat(result.unloadedSettings(), "unloadedSettings").
				isEqualTo(Optional.of(new HarnessMetadata.UnloadedSettings(files, settings)));
		}
	}

	/**
	 * Verifies that the metadata command names, by its path in the project, a settings file that the project holds,
	 * that the staged copy does not, and that does not parse, and quotes nothing that the file holds.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	// Requirement: R-I258
	@Test
	public void namesUnparsableProjectSettingsFile() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory("prompt-optimizer-unparsable-"));
			Path staged = cleanup.add(Files.createTempDirectory("prompt-optimizer-unparsable-staged-"));
			Path settings = Path.of("settings/peer.json");
			Files.createDirectory(project.resolve("settings"));
			Files.writeString(project.resolve(settings), "{\"key\": private_fixture_value}");

			String message = refusedHarnessInfo(project, staged, settings);

			requireThat(message, "message").startsWith(Harness.values()[0].productName() + " ").
				contains("`settings/peer.json`").contains("(line 1, column ").doesNotContain("private_fixture_value").
				doesNotContain(project.getFileName().toString());
		}
	}

	/**
	 * Verifies that the metadata command names, by its path in the project, a settings file that cannot be read.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	// Requirement: R-I258
	@Test
	public void namesUnreadableProjectSettingsFile() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory("prompt-optimizer-unreadable-"));
			Path staged = cleanup.add(Files.createTempDirectory("prompt-optimizer-unreadable-staged-"));
			Path settings = Path.of("settings/peer.json");
			// A directory at the file's path is present, and no account can read it as a file
			Files.createDirectories(project.resolve(settings));

			String message = refusedHarnessInfo(project, staged, settings);

			requireThat(message, "message").startsWith(Harness.values()[0].productName() + " ").
				contains("`settings/peer.json`").contains("it cannot be read").
				doesNotContain(project.getFileName().toString());
		}
	}

	/**
	 * Verifies that the metadata command names a settings file of the staged copy that does not parse by its path in
	 * the project, when the staged copy lies inside the project, as a campaign's staged copy does.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	// Requirement: R-I258
	@Test
	public void namesStagedSettingsFileByProjectPath() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory("prompt-optimizer-unparsable-"));
			Path staged = Files.createDirectories(project.resolve("exchange/staged"));
			Path settings = Path.of("settings/peer.json");
			Files.createDirectory(staged.resolve("settings"));
			Files.writeString(staged.resolve(settings), "{\"key\": private_fixture_value}");

			String message = refusedHarnessInfo(project, staged, settings);

			requireThat(message, "message").contains("`settings/peer.json`").
				doesNotContain("private_fixture_value").doesNotContain("staged");
		}
	}

	/**
	 * Verifies that the metadata command names no path for a settings file outside the project that does not parse.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	// Requirement: R-I258
	@Test
	public void omitsPathOfSettingsFileOutsideProject() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory("prompt-optimizer-unparsable-"));
			Path home = cleanup.add(Files.createTempDirectory("prompt-optimizer-unparsable-home-"));
			Path settings = home.resolve("peer.json");
			Files.writeString(settings, "{\"key\": private_fixture_value}");

			String message = refusedHarnessInfo(project, project, settings);

			requireThat(message, "message").
				endsWith("could not read the harness's profiles or prompt sources.").
				doesNotContain("peer.json").doesNotContain("private_fixture_value");
		}
	}

	/**
	 * Verifies that the metadata command, which starts the harness's version and Git, reports why the check of those
	 * programs refuses, and reads nothing from them.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void refusesMetadataWithUncheckedPrograms() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory("prompt-optimizer-programs-"));
			String target = "rules.md";
			Files.writeString(project.resolve(target), "Fixture instructions");
			ByteArrayOutputStream bytes = new ByteArrayOutputStream();
			try (TestOptimizerCommandScope<?> scope = TestOptimizerCommandScope.of(Harness.CODEX, project);
				PrintStream out = new PrintStream(bytes, true, StandardCharsets.UTF_8))
			{
				scope.programRefusal = "fixture program refusal";

				int exit = PromptOptimizerCli.run(new String[]{"harness-info", project.toString(), project.toString(),
					target}, _ -> scope, ZoneOffset.UTC, out);

				requireThat(exit, "exit").isEqualTo(1);
			}
			requireThat(JsonMapper.builder().build().readTree(bytes.toByteArray()).path("message").asString(),
				"message").isEqualTo("fixture program refusal");
		}
	}

	/**
	 * Verifies that the report identifies a harness whose trial sources omit the target.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void reportsUnloadedHarnessTarget() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory("prompt-optimizer-harness-"));
			String target = "other.md";
			Files.writeString(project.resolve(target), "Existing file the harness does not load");
			Harness harness = Harness.values()[0];
			ByteArrayOutputStream bytes = new ByteArrayOutputStream();
			try (TestOptimizerCommandScope<?> scope = TestOptimizerCommandScope.of(harness, project);
				PrintStream out = new PrintStream(bytes, true, StandardCharsets.UTF_8))
			{
				int exit = PromptOptimizerCli.run(new String[]{"harness-info", project.toString(), project.toString(),
					target}, _ -> scope, ZoneOffset.UTC, out);

				requireThat(exit, "exit").isEqualTo(0);
				HarnessMetadata result = HarnessMetadata.read(JsonMapper.builder().build(),
					new ByteArrayInputStream(bytes.toByteArray()));
				requireThat(result.refusal().orElseThrow(), "refusal").contains(harness.productName()).contains(target).
					contains("trial loaders do not load that file");
			}
		}
	}

	/**
	 * Verifies that oversized harness output is rejected before JSON parsing.
	 *
	 * @throws IOException if the bounded reader refuses the report
	 */
	@Test(expectedExceptions = IOException.class, expectedExceptionsMessageRegExp = ".*exceeds the maximum.*")
	public void rejectsOversizedHarnessOutput() throws IOException
	{
		HarnessMetadata.read(JsonMapper.builder().build(), new ByteArrayInputStream(new byte[1_048_577]));
	}

	/**
	 * Verifies that the owner sends the selected frozen plugin base to the peer's loader inspection.
	 *
	 * @throws IOException if the fixture or peer report cannot be read
	 * @throws InterruptedException if waiting for the peer is interrupted
	 */
	@Test
	public void inspectsSelectedPeerPluginBase() throws IOException, InterruptedException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory("prompt-optimizer-peer-plugin-")).toRealPath();
			Path target = Path.of("guide.md");
			Path base = Files.createDirectory(project.resolve("plugin base"));
			Files.writeString(project.resolve(target), "Fixture instructions");
			Files.writeString(base.resolve("README.md"), "Fixture plugin");
			String digest = InventoryScanner.scan(base, Set.of()).identity().hex();
			List<TrialPlugin.Mapping> mappings = List.of(new TrialPlugin.Mapping(target, Path.of("rules/common/guide.md")));
			TrialPlugin plugin = new TrialPlugin("docs", digest, new TrialPlugin.Build(List.of(), project.relativize(base)),
				mappings, null);
			PluginBase selected = new PluginBase(plugin, base);
			HookRegistration hook = new HookRegistration(plugin.name(), "hooks/hooks.json", "PostToolUse", "", "check");
			UnreachableReference reference = new UnreachableReference(target.toString(), "missing.md",
				UnreachableReference.Problem.MISSING);
			DerivedSource trial = new DerivedSource(target.toString(), "Loaded by the Codex fixture plugin");
			DerivedSource direct = new DerivedSource("AGENTS.md", "Loaded by the Codex project loader");
			HarnessObservations expected = new HarnessObservations(List.of(direct), List.of("user-sources.md"),
				List.of("the MCP server `fixture`"), List.of(reference), List.of(hook),
				List.of(plugin.name() + " PostToolUse check"));
			try (TestOptimizerCommandScope<?> owner = TestOptimizerCommandScope.of(Harness.CLAUDE, project))
			{
				owner.usePeerArtifact(project.resolve("codex-artifact"));
				owner.launchProcesses(builder ->
				{
					List<String> command = builder.command();
					requireThat(command.size(), "commandSize").isEqualTo(6);
					requireThat(command.get(1), "command").isEqualTo("harness-info");
					requireThat(command.getFirst(), "launcher").contains("codex-artifact");
					ByteArrayOutputStream bytes = new ByteArrayOutputStream();
					FakeSessionPort nativePeer = new FakeSessionPort()
					{
						@Override
						public List<HookRegistration> hookRegistrations(Path staged, List<PluginBase> bases)
						{
							requireThat(staged, "staged").isEqualTo(project);
							requireThat(bases.size(), "baseCount").isEqualTo(1);
							requireThat(bases.getFirst().plugin().mappings(), "hookMappings").isEqualTo(mappings);
							return List.of(hook);
						}
					};
					try (TestOptimizerCommandScope<FakeSessionPort> peer =
							new TestOptimizerCommandScope<>(Harness.CODEX, project, Set.of(), _ -> nativePeer);
						PrintStream out = new PrintStream(bytes, true, StandardCharsets.UTF_8))
					{
						peer.sessions().loading((root, bases) ->
						{
							requireThat(root, "stagedRoot").isEqualTo(project);
							requireThat(bases.size(), "baseCount").isEqualTo(1);
							PluginBase inspected = bases.getFirst();
							requireThat(inspected.directory(), "inspectedDirectory").isEqualTo(base);
							requireThat(inspected.plugin().baseDigest(), "inspectedDigest").isEqualTo(digest);
							if (inspected.plugin().mappings().isEmpty())
								return new LoadedSources(List.of(), List.of(direct), List.of(), List.of(), List.of());
							requireThat(inspected.plugin().name(), "pluginName").isEqualTo(plugin.name());
							requireThat(inspected.plugin().isProjectBuilt(), "projectBuilt").isTrue();
							requireThat(inspected.plugin().mappings(), "loaderMappings").isEqualTo(mappings);
							return new LoadedSources(List.of(), List.of(trial), expected.productionOnly(), expected.homeOnly(),
								List.of(reference));
						});
						nativePeer.unapprovedHooks(directory ->
						{
							requireThat(directory, "base").isEqualTo(base);
							return List.of("PostToolUse check");
						});
						String[] args = command.subList(1, command.size()).toArray(String[]::new);
						int exit = PromptOptimizerCli.run(args, _ -> peer, ZoneOffset.UTC, out);
						return new ExitedProcess(builder, exit, bytes.toString(StandardCharsets.UTF_8), "");
					}
				});
				HarnessMetadata report = owner.peerHarnessMetadata(Harness.CODEX, project, project, target,
					List.of(selected));
				requireThat(report.harness(), "peerHarness").isEqualTo(Harness.CODEX);
				requireThat(report.refusal().isEmpty(), "targetLoads").isTrue();
				requireThat(report.loadedSources().getFirst().rule(), "rule").contains("Codex fixture plugin");
				requireThat(report.observations(), "observations").isEqualTo(Optional.of(expected));
			}
		}
	}

	/**
	 * Verifies that the metadata command takes the source home of the command that runs it, so that it reads the same
	 * source home as the sessions that the command starts.
	 *
	 * @throws IOException if the fixture or report cannot be read
	 */
	@Test
	public void metadataCommandTakesSourceHomeOptions() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory("prompt-optimizer-harness-"));
			Path sourceHome = Files.createDirectory(project.resolve("source-home"));
			String target = "rules.md";
			Files.writeString(project.resolve(target), "Fixture instructions");
			AtomicReference<AuthenticationOptions> received = new AtomicReference<>();
			ByteArrayOutputStream bytes = new ByteArrayOutputStream();
			try (PrintStream out = new PrintStream(bytes, true, StandardCharsets.UTF_8))
			{
				int exit = PromptOptimizerCli.run(new String[]{"harness-info", project.toString(), project.toString(),
					target, AuthenticationOptions.HOME_OPTION, sourceHome.toString()}, authentication ->
				{
					received.set(authentication);
					return TestOptimizerCommandScope.of(Harness.CODEX, project);
				}, ZoneOffset.UTC, out);

				requireThat(exit, "exit").isEqualTo(0);
			}
			requireThat(received.get(), "authentication").isEqualTo(new AuthenticationOptions(Optional.of(sourceHome),
				false));
			HarnessMetadata report = HarnessMetadata.read(JsonMapper.builder().build(),
				new ByteArrayInputStream(bytes.toByteArray()));
			requireThat(report.harness(), "harness").isEqualTo(Harness.CODEX);
		}
	}

	/**
	 * Verifies that a peer harness whose source home sends requests to a gateway reports its metadata when the owner
	 * names no class of login, and that the peer receives the owner's source home.
	 *
	 * @throws IOException if the fixture or report cannot be read
	 * @throws InterruptedException if waiting for the peer is interrupted
	 */
	@Test
	public void peerMetadataGetsSourceHomeChoice() throws IOException, InterruptedException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory("prompt-optimizer-peer-gateway-")).toRealPath();
			Path sourceHome = Files.createDirectory(project.resolve("source-home"));
			Path target = Path.of("rules.md");
			Files.writeString(project.resolve(target), "Fixture instructions");
			AuthenticationOptions choice = new AuthenticationOptions(Optional.of(sourceHome), false);
			AtomicReference<AuthenticationOptions> received = new AtomicReference<>();
			try (TestOptimizerCommandScope<?> owner = TestOptimizerCommandScope.of(Harness.CLAUDE, project))
			{
				owner.authentication(choice);
				owner.usePeerArtifact(project.resolve("codex-artifact"));
				owner.launchProcesses(builder ->
				{
					List<String> command = builder.command();
					ByteArrayOutputStream bytes = new ByteArrayOutputStream();
					try (PrintStream out = new PrintStream(bytes, true, StandardCharsets.UTF_8))
					{
						String[] args = command.subList(1, command.size()).toArray(String[]::new);
						int exit = PromptOptimizerCli.run(args, authentication ->
						{
							received.set(authentication);
							FakeSessionPort gateway = new FakeSessionPort();
							return new TestOptimizerCommandScope<>(Harness.CODEX, project, Set.of(), _ -> gateway);
						}, ZoneOffset.UTC, out);
						return new ExitedProcess(builder, exit, bytes.toString(StandardCharsets.UTF_8), "");
					}
				});

				HarnessMetadata report = owner.peerHarnessMetadata(Harness.CODEX, project, project, target);

				requireThat(report.harness(), "peerHarness").isEqualTo(Harness.CODEX);
				requireThat(received.get(), "peerAuthentication").isEqualTo(choice);
			}
		}
	}

	/**
	 * Verifies that a report naming a different harness is rejected after launching the selected peer artifact.
	 *
	 * @throws IOException          when the report fails harness validation
	 * @throws InterruptedException if interrupted while waiting for the report
	 */
	@Test(expectedExceptions = IOException.class, expectedExceptionsMessageRegExp = ".*reported harness.*")
	public void refusesMismatchedPeerHarness() throws IOException, InterruptedException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory("prompt-optimizer-peer-"));
			Path target = Path.of("rules.md");
			Files.writeString(project.resolve(target), "Fixture instructions");
			Harness owner = Harness.values()[0];
			Harness requested = Harness.values()[1];
			ByteArrayOutputStream bytes = new ByteArrayOutputStream();
			try (PrintStream out = new PrintStream(bytes, true, StandardCharsets.UTF_8))
			{
				int exit = PromptOptimizerCli.run(new String[]{"harness-info", project.toString(), project.toString(),
					target.toString()}, _ -> TestOptimizerCommandScope.of(owner, project), ZoneOffset.UTC, out);
				requireThat(exit, "exit").isEqualTo(0);
			}

			try (TestOptimizerCommandScope<?> scope = TestOptimizerCommandScope.of(owner, project))
			{
				Path artifact = project.resolve("installed-peer");
				scope.usePeerArtifact(artifact);
				scope.launchProcesses(builder ->
				{
					String launcher = "prompt-optimizer";
					if (Platform.current().isWindows())
						launcher += ".cmd";
					requireThat(builder.command(), "command").isEqualTo(List.of(
						artifact.resolve("bin").resolve(launcher).toString(), "harness-info",
						project.toString(), project.toString(), target.toString()));
					requireThat(builder.directory().toPath(), "directory").isEqualTo(project);
					requireThat(builder.environment().containsKey(SessionRequestAccess.REQUESTS_VARIABLE), "requests").
						isFalse();
					return new ExitedProcess(builder, 0, bytes.toString(StandardCharsets.UTF_8), "private fixture setting");
				});

				scope.peerHarnessMetadata(requested, project, project, target);
			}
		}
	}

	/**
	 * Verifies a command closes its supplied scope and retains the invalid-input exit code.
	 */
	@Test
	public void closesScopeAfterInvalidCommand() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory("prompt-optimizer-cli-"));
			try (TestOptimizerCommandScope<?> scope = TestOptimizerCommandScope.of(Harness.CLAUDE, project);
				PrintStream out = new PrintStream(new ByteArrayOutputStream(), true, StandardCharsets.UTF_8))
			{
				int exit = PromptOptimizerCli.run(new String[]{"frobnicate"}, _ -> scope, ZoneOffset.UTC, out);

				requireThat(exit, "exit").isEqualTo(2);
				requireThat(scope.isClosed(), "closed").isTrue();
			}
		}
	}

	/**
	 * Verifies that a command whose project is the user's home folder is refused, with a message that says the home
	 * folder cannot be a CAT project, before it creates a CAT session directory there.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void refusesHomeFolderProject() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(Files.createTempDirectory("prompt-optimizer-cli-"));
			Files.createDirectory(home.resolve(".git"));
			ByteArrayOutputStream bytes = new ByteArrayOutputStream();
			try (TestOptimizerCommandScope<?> scope = TestOptimizerCommandScope.of(Harness.CLAUDE, home);
				PrintStream out = new PrintStream(bytes, true, StandardCharsets.UTF_8))
			{
				scope.useHome(home);

				int exit = PromptOptimizerCli.run(new String[]{"status", "AGENTS.md"}, _ -> scope, ZoneOffset.UTC,
					out);

				requireThat(exit, "exit").isEqualTo(1);
				JsonNode result = JsonMapper.builder().build().readTree(bytes.toString(StandardCharsets.UTF_8));
				requireThat(result.get("status").asString(), "status").isEqualTo("refused");
				requireThat(result.get("message").asString(), "message").contains("cannot be a CAT project").
					contains("Open a folder below the home folder");
			}
			requireThat(Files.exists(home.resolve(".cat/sessions")), "sessionsRootExists").isFalse();
		}
	}

	/**
	 * Verifies scope-creation failures produce the same failure JSON and exit code as command failures.
	 */
	@Test
	public void rendersScopeCreationFailure()
	{
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		try (PrintStream out = new PrintStream(bytes, true, StandardCharsets.UTF_8))
		{
			int exit = PromptOptimizerCli.run(new String[]{"status"}, _ ->
			{
				throw new IOException("configuration unavailable");
			}, ZoneOffset.UTC, out);

			requireThat(exit, "exit").isEqualTo(1);
			JsonNode result = JsonMapper.builder().build().readTree(bytes.toString(StandardCharsets.UTF_8));
			requireThat(result.get("status").asString(), "status").isEqualTo("error");
			requireThat(result.get("message").asString(), "message").isEqualTo("configuration unavailable");
		}
	}

	/**
	 * Verifies that a contract tool runs without opening a command scope, so that it needs nothing of the harness
	 * inside a contract author session's sandbox.
	 */
	@Test
	public void contractToolOpensNoScope()
	{
		// Requirement: R-C27
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		try (PrintStream out = new PrintStream(bytes, true, StandardCharsets.UTF_8))
		{
			int exit = PromptOptimizerCli.run(new String[]{"contract", "check", "missing-cat-contract.json"}, _ ->
			{
				throw new AssertionError("A contract tool opened a command scope");
			}, ZoneOffset.UTC, out);

			requireThat(exit, "exit").isEqualTo(1);
			requireThat(bytes.toString(StandardCharsets.UTF_8), "output").contains("missing-cat-contract.json");
		}
	}

	/**
	 * Verifies that {@code start} refuses a prompt test configuration that has no key for the harness, through the
	 * command entry point, without changing the project: no CAT session directory and no {@code .gitignore}, which
	 * creating the session directory would add, and the refusal does not mention a {@code .gitignore}.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void refusedStartLeavesProjectUnchanged() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory("prompt-optimizer-cli-"));
			Files.createDirectory(project.resolve(".git"));
			Files.writeString(project.resolve("AGENTS.md"), "Be brief.\n");
			Path configuration = project.resolve(PromptConfiguration.location(Path.of("AGENTS.md")));
			Files.createDirectories(configuration.getParent());
			Files.writeString(configuration, "{\"codex\": {\"plugins\": []}}");
			Map<String, String> before = contents(project);
			ByteArrayOutputStream bytes = new ByteArrayOutputStream();
			try (TestOptimizerCommandScope<?> scope = TestOptimizerCommandScope.of(Harness.CLAUDE, project);
				PrintStream out = new PrintStream(bytes, true, StandardCharsets.UTF_8))
			{
				int exit = PromptOptimizerCli.run(new String[]{"start", "AGENTS.md"}, _ -> scope, ZoneOffset.UTC, out);

				requireThat(exit, "exit").isEqualTo(1);
			}
			JsonNode result = JsonMapper.builder().build().readTree(bytes.toString(StandardCharsets.UTF_8));
			requireThat(result.get("status").asString(), "status").isEqualTo("refused");
			requireThat(result.has("reason"), "hasReason").isFalse();
			requireThat(result.get("message").asString(), "message").contains("no \"claude\" key").
				doesNotContain(".gitignore");
			requireThat(contents(project), "contents").isEqualTo(before);
		}
	}

	/**
	 * Verifies that the caller can distinguish a target without a campaign or prompt certification from other refusals.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void statusReportsNoCampaignOrRecord() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory("prompt-optimizer-cli-"));
			Files.createDirectory(project.resolve(".git"));
			Files.writeString(project.resolve("AGENTS.md"), "Be brief.\n");
			Map<String, String> before = contents(project);
			ByteArrayOutputStream bytes = new ByteArrayOutputStream();
			try (TestOptimizerCommandScope<?> scope = TestOptimizerCommandScope.of(Harness.CODEX, project);
				PrintStream out = new PrintStream(bytes, true, StandardCharsets.UTF_8))
			{
				int exit = PromptOptimizerCli.run(new String[]{"status", "AGENTS.md"}, _ -> scope, ZoneOffset.UTC, out);

				requireThat(exit, "exit").isEqualTo(1);
			}
			JsonNode result = JsonMapper.builder().build().readTree(bytes.toString(StandardCharsets.UTF_8));
			requireThat(result.get("status").asString(), "status").isEqualTo("refused");
			requireThat(result.path("reason").asString(""), "reason").isEqualTo("no_campaign_or_certification_record");
			requireThat(result.get("message").asString(), "message").
				isEqualTo("No campaign or prompt certification record exists for AGENTS.md.");
			requireThat(contents(project), "contents").isEqualTo(before);
		}
	}

	/**
	 * Verifies that {@code run}, the former name of {@code continue}, is refused through the launcher's entry point on a
	 * stored campaign with the invalid-input status and a message that names {@code continue}, leaving every file of
	 * the campaign byte for byte unchanged, while {@code continue} reaches the core.
	 * <p>
	 * The scope's trial sandbox refuses every command that reaches the core, so that {@code continue} stops there with
	 * that refusal instead of starting a session; a former name that reached the core would print the same refusal.
	 *
	 * @throws IOException             if the test filesystem cannot be used
	 * @throws CommandRefusedException if the test store cannot be opened
	 */
	@Test
	public void refusesFormerNameWithoutChangingCampaign() throws IOException, CommandRefusedException
	{
		// Requirement: R-I17
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory("prompt-optimizer-cli-"));
			Files.createDirectory(project.resolve(".git"));
			String campaign = "campaign-1";
			ByteArrayOutputStream former = new ByteArrayOutputStream();
			ByteArrayOutputStream current = new ByteArrayOutputStream();
			// The launcher closes the scope of each command, so each command gets its own scope over the same project
			try (TestOptimizerCommandScope<?> scope = TestOptimizerCommandScope.of(Harness.CLAUDE, project);
				PrintStream out = new PrintStream(former, true, StandardCharsets.UTF_8))
			{
				storeRunningTrial(scope, project, campaign, UUID.fromString("d031fc97-6965-4106-ab81-1ea2a0588ba1"),
					true);
				scope.sandboxRefusal = "The command reached the core.";
				Map<String, String> before = contents(project);

				int exit = PromptOptimizerCli.run(new String[]{"run", campaign}, _ -> scope, ZoneOffset.UTC, out);

				requireThat(exit, "formerExit").isEqualTo(2);
				requireThat(contents(project), "contents").isEqualTo(before);
			}
			try (TestOptimizerCommandScope<?> scope = TestOptimizerCommandScope.of(Harness.CLAUDE, project);
				PrintStream out = new PrintStream(current, true, StandardCharsets.UTF_8))
			{
				scope.sandboxRefusal = "The command reached the core.";

				int exit = PromptOptimizerCli.run(new String[]{"continue", campaign}, _ -> scope, ZoneOffset.UTC, out);

				requireThat(exit, "currentExit").isEqualTo(1);
			}
			JsonMapper json = JsonMapper.builder().build();
			JsonNode refusal = json.readTree(former.toString(StandardCharsets.UTF_8));
			requireThat(refusal.get("status").asString(), "formerStatus").isEqualTo("invalid_input");
			requireThat(refusal.get("message").asString(), "formerMessage").
				startsWith("run is now continue: prompt-optimizer continue <campaign>").
				doesNotContain("The command reached the core.");
			requireThat(json.readTree(current.toString(StandardCharsets.UTF_8)).get("message").asString(),
				"currentMessage").isEqualTo("The command reached the core.");
		}
	}

	/**
	 * Verifies that a command that starts sessions passes its source home to the scope that
	 * starts the sessions, so that every session that the command starts takes its credential from that source home,
	 * while a command that starts no session refuses them with the invalid-input status, naming the option, before it
	 * opens a scope.
	 *
	 * @throws IOException if the test project cannot be created
	 */
	@Test
	public void passesSourceHomeToSessionStartingCommand() throws IOException
	{
		// Requirement: R-I14
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory("prompt-optimizer-cli-"));
			Files.createDirectory(project.resolve(".git"));
			Files.writeString(project.resolve("AGENTS.md"), "Be brief.\n");
			Path home = Files.createDirectories(project.resolve("source-home"));
			AtomicReference<AuthenticationOptions> received = new AtomicReference<>();
			try (TestOptimizerCommandScope<?> scope = TestOptimizerCommandScope.of(Harness.CODEX, project);
				PrintStream out = new PrintStream(new ByteArrayOutputStream(), true, StandardCharsets.UTF_8))
			{
				PromptOptimizerCli.run(new String[]{"start", "AGENTS.md", "--home", home.toString()}, authentication ->
				{
					received.set(authentication);
					return scope;
				}, ZoneOffset.UTC, out);
			}
			requireThat(received.get(), "received").isEqualTo(new AuthenticationOptions(Optional.of(home),
				false));

			ByteArrayOutputStream bytes = new ByteArrayOutputStream();
			try (PrintStream out = new PrintStream(bytes, true, StandardCharsets.UTF_8))
			{
				int exit = PromptOptimizerCli.run(new String[]{"status", "AGENTS.md", "--home", home.toString()}, _ ->
				{
					throw new AssertionError("A command that starts no session opened a scope");
				}, ZoneOffset.UTC, out);

				requireThat(exit, "exit").isEqualTo(2);
			}
			requireThat(bytes.toString(StandardCharsets.UTF_8), "output").contains("--home");
		}
	}

	/**
	 * Verifies that the option that earlier releases used to declare a gateway's class of login is an unknown option of
	 * a command that starts sessions and of the metadata command, which refuse it with status 2 before they open a
	 * scope that starts a session.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void refusesGatewayLoginClassAsUnknownOption() throws IOException
	{
		// Requirement: R-I118
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory("prompt-optimizer-cli-"));
			Files.createDirectory(project.resolve(".git"));
			Files.writeString(project.resolve("AGENTS.md"), "Be brief.\n");
			List<List<String>> commands = List.of(List.of("start", "AGENTS.md"),
				List.of("harness-info", project.toString(), project.toString(), "AGENTS.md"));
			for (List<String> command : commands)
			{
				List<String> arguments = new ArrayList<>(command);
				arguments.addAll(List.of(RetiredNames.OPTION, "subscription"));
				ByteArrayOutputStream bytes = new ByteArrayOutputStream();
				try (PrintStream out = new PrintStream(bytes, true, StandardCharsets.UTF_8))
				{
					int exit = PromptOptimizerCli.run(arguments.toArray(String[]::new),
						_ -> TestOptimizerCommandScope.of(Harness.CODEX, project), ZoneOffset.UTC, out);

					requireThat(exit, "exit").withContext(command, "command").isEqualTo(2);
				}
				requireThat(bytes.toString(StandardCharsets.UTF_8), "output").withContext(command, "command").
					contains(RetiredNames.OPTION);
			}
		}
	}

	private enum Preflight
	{
		READY, BACKGROUND_READY, WRONG_HARNESS, WRONG_REQUEST, BAD_PREFIX, BUSY,
		LEGACY, MISSING, NO_LOOKUP, TIMEOUT, APPROVE
	}

	/**
	 * Returns the outcomes of a preflight at spent allowance.
	 *
	 * @return the outcomes
	 */
	@DataProvider
	public Object[][] retainedPreflights()
	{
		return Stream.of(Preflight.values()).map(value -> new Object[]{value}).toArray(Object[][]::new);
	}

	/**
	 * A checked retained session reaches the next command guard. Other runs keep the original allowance refusal.
	 *
	 * @param preflight the local trial state and broker answer
	 * @throws IOException if the test filesystem cannot be used
	 * @throws CommandRefusedException if the test store cannot be opened
	 */
	@Test(dataProvider = "retainedPreflights")
	public void runWithSpentAllowance(Preflight preflight) throws IOException, CommandRefusedException
	{
		// Requirement: R-I12
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory("prompt-optimizer-cli-"));
			Files.createDirectory(project.resolve(".git"));
			ByteArrayOutputStream bytes = new ByteArrayOutputStream();
			try (TestOptimizerCommandScope<?> scope = TestOptimizerCommandScope.of(Harness.CLAUDE, project);
				PrintStream out = new PrintStream(bytes, true, StandardCharsets.UTF_8))
			{
				UUID original = UUID.fromString("d031fc97-6965-4106-ab81-1ea2a0588ba1");
				String campaign = "campaign-1";
				if (preflight != Preflight.MISSING)
					storeRunningTrial(scope, project, campaign, original, preflight != Preflight.LEGACY);
				scope.nestedQuotaRefusal = "The nested session has spent its allowance.";
				scope.sandboxRefusal = "The next command guard was reached.";
				AtomicInteger probes = new AtomicInteger();
				if (preflight != Preflight.NO_LOOKUP)
				{
					scope.retainedTrialLookup = requestId ->
					{
						requireThat(requestId, "originalRequest").isEqualTo(original);
						probes.incrementAndGet();
						return preflightResponse(preflight, original);
					};
				}
				String[] args = switch (preflight)
				{
					case BACKGROUND_READY -> new String[]{"continue", campaign, "--background"};
					case APPROVE -> new String[]{"approve", campaign, "000000000000"};
					default -> new String[]{"continue", campaign};
				};
				Map<String, String> before = contents(project);
				int exit = PromptOptimizerCli.run(args, _ -> scope, ZoneOffset.UTC, out);

				int expectedProbes = switch (preflight)
				{
					case READY, BACKGROUND_READY, WRONG_HARNESS, WRONG_REQUEST, BAD_PREFIX, BUSY, TIMEOUT -> 1;
					case LEGACY, MISSING, NO_LOOKUP, APPROVE -> 0;
				};
				int expectedExit = 2;
				String expectedMessage = scope.nestedQuotaRefusal;
				if (preflight == Preflight.READY || preflight == Preflight.BACKGROUND_READY)
				{
					expectedExit = 1;
					expectedMessage = scope.sandboxRefusal;
				}
				requireThat(exit, "exit").isEqualTo(expectedExit);
				JsonNode result = JsonMapper.builder().build().readTree(bytes.toString(StandardCharsets.UTF_8));
				requireThat(result.get("status").asString(), "status").isEqualTo("refused");
				requireThat(result.get("message").asString(), "message").isEqualTo(expectedMessage);
				requireThat(probes.get(), "probes").isEqualTo(expectedProbes);
				requireThat(contents(project), "contents").isEqualTo(before);
			}
		}
	}

	/**
	 * A run from a copy of CAT whose build differs from its nested session's runner is refused before anything changes,
	 * also when the nested session still allows sessions and also for a continuation that could resume a retained trial,
	 * and the refusal names the build and not the allowance. A command that starts no session is not refused.
	 *
	 * @param preflight the local trial state and broker answer
	 * @throws IOException if the test filesystem cannot be used
	 * @throws CommandRefusedException if the test store cannot be opened
	 */
	@Test(dataProvider = "retainedPreflights")
	public void runFromOtherBuildThanRunner(Preflight preflight) throws IOException, CommandRefusedException
	{
		// Requirement: R-I125
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory("prompt-optimizer-cli-"));
			Files.createDirectory(project.resolve(".git"));
			ByteArrayOutputStream bytes = new ByteArrayOutputStream();
			try (TestOptimizerCommandScope<?> scope = TestOptimizerCommandScope.of(Harness.CLAUDE, project);
				PrintStream out = new PrintStream(bytes, true, StandardCharsets.UTF_8))
			{
				UUID original = UUID.fromString("d031fc97-6965-4106-ab81-1ea2a0588ba1");
				String campaign = "campaign-1";
				if (preflight != Preflight.MISSING)
					storeRunningTrial(scope, project, campaign, original, preflight != Preflight.LEGACY);
				scope.buildRefusal = SessionRequestAccess.buildRefusalMessage("The prompt optimizer",
					"1.0+b111111111111", "1.0+b222222222222", false);
				scope.sandboxRefusal = "The next command guard was reached.";
				if (preflight != Preflight.NO_LOOKUP)
					scope.retainedTrialLookup = requestId -> preflightResponse(preflight, original);
				String[] args = switch (preflight)
				{
					case BACKGROUND_READY -> new String[]{"continue", campaign, "--background"};
					case APPROVE -> new String[]{"approve", campaign, "000000000000"};
					default -> new String[]{"continue", campaign};
				};
				Map<String, String> before = contents(project);
				int exit = PromptOptimizerCli.run(args, _ -> scope, ZoneOffset.UTC, out);

				requireThat(exit, "exit").isEqualTo(2);
				JsonNode result = JsonMapper.builder().build().readTree(bytes.toString(StandardCharsets.UTF_8));
				requireThat(result.get("status").asString(), "status").isEqualTo("refused");
				requireThat(result.get("message").asString(), "message").isEqualTo(scope.buildRefusal);
				requireThat(scope.buildRefusalForNewCampaign, "startsCampaign").isFalse();
				requireThat(contents(project), "contents").isEqualTo(before);
			}
		}
	}

	/**
	 * Returns each command that starts sessions, its refusal when the copy of CAT is not the runner's build, and whether
	 * the command starts a campaign, which a new nested session runs, as opposed to advancing one, which only the session
	 * that started the campaign runs.
	 *
	 * @return the arguments and whether the command starts a campaign
	 */
	@DataProvider
	public Object[][] commandsByCampaignUse()
	{
		return new Object[][]
		{
			{new String[]{"start", "prompts/a.md"}, true},
			{new String[]{"start", "prompts/a.md", "--background"}, true},
			{new String[]{"continue", "campaign-1"}, false},
			{new String[]{"continue", "campaign-1", "--background"}, false},
			{new String[]{"request-changes", "campaign-1", "feedback"}, false},
			{new String[]{"approve", "campaign-1", "000000000000"}, false},
			{new String[]{"decide", "campaign-1", "stop"}, false},
			{new String[]{"decide", "campaign-1", "resolution_2"}, false}
		};
	}

	/**
	 * A command that starts a campaign is refused for the build of its copy of CAT as one that a new nested session runs,
	 * and every command that advances a campaign, each form of {@code decide} included, as one that a new nested session
	 * cannot run.
	 *
	 * @param args           the command and its arguments
	 * @param startsCampaign whether the command starts a campaign
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test(dataProvider = "commandsByCampaignUse")
	public void refusalNamesWhatTheCommandCanDo(String[] args, boolean startsCampaign) throws IOException
	{
		// Requirement: R-I125
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory("prompt-optimizer-cli-"));
			Files.createDirectory(project.resolve(".git"));
			ByteArrayOutputStream bytes = new ByteArrayOutputStream();
			try (TestOptimizerCommandScope<?> scope = TestOptimizerCommandScope.of(Harness.CLAUDE, project);
				PrintStream out = new PrintStream(bytes, true, StandardCharsets.UTF_8))
			{
				scope.buildRefusal = "refused as the build differs";

				int exit = PromptOptimizerCli.run(args, _ -> scope, ZoneOffset.UTC, out);

				requireThat(exit, "exit").isEqualTo(2);
				requireThat(bytes.toString(StandardCharsets.UTF_8), "output").contains(scope.buildRefusal);
				requireThat(scope.buildRefusalForNewCampaign, "startsCampaign").isEqualTo(startsCampaign);
			}
		}
	}

	/**
	 * The commands that start no session, which are not refused for the build of their copy of CAT, whatever the
	 * campaign.
	 *
	 * @return the arguments
	 */
	@DataProvider
	public Object[][] commandsThatStartNoSession()
	{
		return new Object[][]{{new String[]{"status", "campaign-1"}}, {new String[]{"status"}},
			{new String[]{"stop", "campaign-1"}}};
	}

	/**
	 * {@code status} and {@code stop} do not ask for the build refusal, so a campaign of a nested session whose copy of
	 * CAT is not the runner's build can still be inspected and stopped.
	 *
	 * @param args the command and its arguments
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test(dataProvider = "commandsThatStartNoSession")
	public void noSessionCommandIsNotRefusedForBuild(String[] args) throws IOException
	{
		// Requirement: R-I125
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory("prompt-optimizer-cli-"));
			Files.createDirectory(project.resolve(".git"));
			ByteArrayOutputStream bytes = new ByteArrayOutputStream();
			try (TestOptimizerCommandScope<?> scope = TestOptimizerCommandScope.of(Harness.CLAUDE, project);
				PrintStream out = new PrintStream(bytes, true, StandardCharsets.UTF_8))
			{
				scope.buildRefusal = "refused as the build differs";

				PromptOptimizerCli.run(args, _ -> scope, ZoneOffset.UTC, out);

				requireThat(bytes.toString(StandardCharsets.UTF_8), "output").doesNotContain(scope.buildRefusal);
				requireThat(scope.buildRefusalForNewCampaign, "buildRefusalAsked").isNull();
			}
		}
	}

	/**
	 * A command that starts no session is not refused for the build of its copy of CAT, since it changes no session.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void statusFromOtherBuildThanRunner() throws IOException
	{
		// Requirement: R-I125
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory("prompt-optimizer-cli-"));
			Files.createDirectory(project.resolve(".git"));
			ByteArrayOutputStream bytes = new ByteArrayOutputStream();
			try (TestOptimizerCommandScope<?> scope = TestOptimizerCommandScope.of(Harness.CLAUDE, project);
				PrintStream out = new PrintStream(bytes, true, StandardCharsets.UTF_8))
			{
				scope.buildRefusal = SessionRequestAccess.buildRefusalMessage("The prompt optimizer",
					"1.0+b111111111111", "1.0+b222222222222", false);

				PromptOptimizerCli.run(new String[]{"status", "campaign-1"}, _ -> scope, ZoneOffset.UTC, out);

				requireThat(bytes.toString(StandardCharsets.UTF_8), "output").doesNotContain(scope.buildRefusal);
				requireThat(scope.buildRefusalForNewCampaign, "buildRefusalAsked").isNull();
			}
		}
	}

	/**
	 * Stores a running development trial and, when requested, its original launch binding.
	 *
	 * @param scope the command scope
	 * @param project the project root
	 * @param id the campaign identifier
	 * @param original the original launch identifier
	 * @param recoverable whether the trial has recovery state
	 * @throws IOException if the campaign cannot be written
	 * @throws CommandRefusedException if the store cannot be opened
	 */
	private static void storeRunningTrial(TestOptimizerCommandScope<?> scope, Path project, String id, UUID original,
		boolean recoverable) throws IOException, CommandRefusedException
	{
		CampaignStore store = OptimizerCommandScopeSecrets.getOptimizerCommandScopeAccess().store(scope);
		Header header = new Header(id, project, project.resolve("CLAUDE.md"), Harness.CLAUDE, Lifecycle.ACTIVE);
		Campaign campaign = new Builder().header(header).confirmed().build();
		Campaign assigned = Transitions.apply(campaign, new CampaignEvent.Assign(new Admission.Assign(
			Purpose.DEVELOPMENT, campaign.development().series(), campaign.development().working().snapshot(),
			"safety", null, new Allocation(AllocationRule.LOWEST_EXPLORATORY_BOUND, campaign.evidenceRevision(),
				scope.clock().instant()))));
		LogicalTrial trial = assigned.trials().getLast();
		store.writeAssignment(id, trial);
		store.replaceSnapshot(Transitions.apply(assigned, new CampaignEvent.Start(trial.key())));
		if (recoverable)
			store.writeTrialRecovery(id, new TrialRecovery(trial.key(), TrialRecovery.attemptOrdinal(trial), original,
				0, Map.of(), false));
	}

	/**
	 * Returns the broker answer for a preflight that reaches the original launch.
	 *
	 * @param preflight the case under test
	 * @param original the original launch identifier
	 * @return the status
	 * @throws IOException if a response does not arrive
	 */
	private static RetainedTrialResponse preflightResponse(Preflight preflight, UUID original) throws IOException
	{
		if (preflight == Preflight.TIMEOUT)
			throw new IOException("Retained trial status timed out");
		if (preflight == Preflight.BUSY)
			return new RetainedTrialResponse(original, Status.BUSY, Optional.empty(), OptionalInt.empty());
		String harness = "claude";
		if (preflight == Preflight.WRONG_HARNESS)
			harness = "codex";
		UUID slot = UUID.fromString("4aaba386-e766-49fd-85d0-9ed548740596");
		HarnessSession session = new HarnessSession(harness, slot.toString());
		int completed = 1;
		if (preflight == Preflight.BAD_PREFIX)
			completed = 2;
		UUID request = original;
		if (preflight == Preflight.WRONG_REQUEST)
			request = slot;
		return new RetainedTrialResponse(request, Status.READY, Optional.of(new Identity(slot, Optional.of(session))),
			OptionalInt.of(completed));
	}

	/**
	 * Runs the metadata command on a project whose harness reads a settings file, and requires that the command fail.
	 *
	 * @param project  the project
	 * @param staged   the staged copy of the project
	 * @param settings the settings file that the harness reads, relative to a project or absolute
	 * @return the message of the command's failure
	 * @throws IOException if the target cannot be written
	 */
	private static String refusedHarnessInfo(Path project, Path staged, Path settings) throws IOException
	{
		String target = "rules.md";
		Files.writeString(staged.resolve(target), "Fixture instructions");
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		try (TestOptimizerCommandScope<FakeSessionPort> scope = TestOptimizerCommandScope.of(Harness.values()[0],
			project);
			PrintStream out = new PrintStream(bytes, true, StandardCharsets.UTF_8))
		{
			scope.sessions().leavingUnloadedFiles(List.of(settings));

			int exit = PromptOptimizerCli.run(new String[]{"harness-info", project.toString(), staged.toString(),
				target}, _ -> scope, ZoneOffset.UTC, out);

			requireThat(exit, "exit").isEqualTo(1);
		}
		return JsonMapper.builder().build().readTree(bytes.toByteArray()).path("message").asString();
	}

	/**
	 * Returns the content of every file below a directory.
	 *
	 * @param root the directory
	 * @return each path relative to the directory, with the file's content or a marker for a directory
	 * @throws IOException if a file cannot be read
	 */
	private static Map<String, String> contents(Path root) throws IOException
	{
		Map<String, String> result = new TreeMap<>();
		try (Stream<Path> files = Files.walk(root))
		{
			for (Path path : files.toList())
			{
				String value = "<directory>";
				if (Files.isRegularFile(path))
					value = Files.readString(path, StandardCharsets.ISO_8859_1);
				result.put(root.relativize(path).toString(), value);
			}
		}
		return result;
	}
}
