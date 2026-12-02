package com.holdmyspot.cat.codex.optimizer.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.codex.optimizer.CodexProfileInventory;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.optimizer.cli.HarnessVersion;
import com.holdmyspot.cat.common.optimizer.contract.CapabilityRanking;
import com.holdmyspot.cat.common.optimizer.contract.ProfileCatalog;
import com.holdmyspot.cat.common.optimizer.contract.TrialProfile;
import com.holdmyspot.cat.common.optimizer.port.ProfileInventory;
import com.holdmyspot.cat.common.optimizer.port.contract.test.ProfileInventoryContract;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.concurrent.CopyOnWriteArrayList;

import org.testng.annotations.Test;
import tools.jackson.core.JacksonException;

/**
 * Tests {@link CodexProfileInventory} over the recorded output of {@code codex debug models} from codex-cli 0.159.1,
 * trimmed to the fields that the inventory reads, and over agent definitions in a temporary artifact.
 */
public final class CodexProfileInventoryTest
{
	private static final String VERSION = "codex-cli 0.159.1+23";
	private static final List<String> MAX = List.of("low", "medium", "high", "xhigh", "max");

	/**
	 * Creates the test.
	 */
	public CodexProfileInventoryTest()
	{
	}

	/**
	 * Returns the recorded output of {@code codex debug models}.
	 *
	 * @return the output
	 * @throws IOException if the resource cannot be read
	 */
	private static String recorded() throws IOException
	{
		try (InputStream stream = CodexProfileInventoryTest.class.getResourceAsStream(
			"/optimizer/codex-debug-models.json"))
		{
			requireThat(stream, "resource").isNotNull();
			return new String(stream.readAllBytes(), UTF_8);
		}
	}

	/**
	 * Returns a launcher that answers {@code codex --version} and {@code codex debug models}.
	 *
	 * @param models the stdout of {@code codex debug models}
	 * @param commands receives each command that runs
	 * @return the launcher
	 */
	private static HarnessVersion.Launcher launcher(String models, List<List<String>> commands)
	{
		return command ->
		{
			commands.add(command);
			if (command.equals(List.of("codex", "--version")))
				return new HarnessVersion.Output(VERSION + "\n", "");
			if (command.equals(List.of("codex", "debug", "models")))
				return new HarnessVersion.Output(models, "");
			throw new IOException("Unexpected command: " + command);
		};
	}

	/**
	 * Returns the content of a custom agent that binds a profile.
	 *
	 * @param profile the profile; an empty dimension is left out of the file
	 * @return the content
	 */
	private static String agent(TrialProfile profile)
	{
		List<String> lines = new ArrayList<>(List.of("name = \"reviewer\"", "description = \"Reviews a change.\""));
		if (!profile.model().isEmpty())
			lines.add("model = \"" + profile.model() + "\"");
		if (!profile.effort().isEmpty())
			lines.add("model_reasoning_effort = \"" + profile.effort() + "\"");
		lines.add("developer_instructions = '''");
		lines.add("Review the change.");
		lines.add("'''");
		return String.join("\n", lines) + "\n";
	}

	/**
	 * Writes the {@code plan-executor-xhigh} agent definition into an artifact.
	 *
	 * @param artifact the artifact
	 * @param fields the lines that select the model and effort
	 * @throws IOException if the file cannot be written
	 */
	private static void writeAgent(Path artifact, String fields) throws IOException
	{
		writeAgent(artifact, "plan-executor-xhigh", fields);
	}

	/**
	 * Writes an agent definition into an artifact.
	 *
	 * @param artifact the artifact
	 * @param agent the agent's name
	 * @param fields the lines that select the model and effort
	 * @throws IOException if the file cannot be written
	 */
	private static void writeAgent(Path artifact, String agent, String fields) throws IOException
	{
		Path agents = Files.createDirectories(artifact.resolve("agents/codex"));
		Files.writeString(agents.resolve(agent + ".toml"), "name = \"cat-" + agent + "\"\n" + fields +
			"developer_instructions = '''\nImplementer tier.\n'''\n", UTF_8);
	}

	/**
	 * Returns the contract over an inventory whose artifact holds an {@code plan-executor-xhigh} definition.
	 *
	 * @param artifact the artifact
	 * @return the contract
	 * @throws IOException if the artifact or the recording cannot be read
	 */
	private static ProfileInventoryContract contract(Path artifact) throws IOException
	{
		writeAgent(artifact, "model = \"gpt-6.1-sol\"\nmodel_reasoning_effort = \"high\"\n");
		writeAgent(artifact, "plan-executor-low", "model = \"gpt-6-luna\"\nmodel_reasoning_effort = \"low\"\n");
		writeAgent(artifact, "plan-executor-medium", "model = \"gpt-6-luna\"\nmodel_reasoning_effort = \"medium\"\n");
		writeAgent(artifact, "plan-executor-high", "model = \"gpt-6-luna\"\nmodel_reasoning_effort = \"high\"\n");
		CodexProfileInventory port = new CodexProfileInventory(artifact, "codex",
			launcher(recorded(), new CopyOnWriteArrayList<>()));
		return new ProfileInventoryContract(new ProfileInventoryContract.Subject()
		{
			@Override
			public ProfileInventory port()
			{
				return port;
			}

			@Override
			public Path bindingFile()
			{
				return Path.of(".codex/agents/reviewer.toml");
			}

			@Override
			public String content(TrialProfile profile)
			{
				return agent(profile);
			}

			@Override
			public String supportedModel()
			{
				return "gpt-6.1-sol";
			}

			@Override
			public Optional<String> unsupportedModel()
			{
				return Optional.of("gpt-5.2");
			}

			@Override
			public OptionalLong toolOutputBytes(int tokenLimit)
			{
				// Codex keeps at most 10,000 tokens of a tool output, at 4 bytes each
				if (tokenLimit == 0 || tokenLimit > 10_000)
					return OptionalLong.of(40_000);
				return OptionalLong.of(4L * tokenLimit);
			}
		});
	}

	/**
	 * Verifies that the recorded inventory holds the 4 models of version 6 or later that Codex lists, each with every
	 * reasoning effort that it supports except {@code ultra}, leaves out the hidden models and the models of an
	 * earlier version, and names the command and the Codex version as its source.
	 *
	 * @throws IOException if the inventory cannot be read
	 */
	@Test
	public void keepsListedModelsWithTheirEfforts() throws IOException
	{
		// Requirement: R-C10
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path artifact = cleanup.add(Files.createTempDirectory("cat-profiles-"));
			List<List<String>> commands = new CopyOnWriteArrayList<>();
			ProfileCatalog inventory = new CodexProfileInventory(artifact, "codex", launcher(recorded(), commands)).
				inventory();

			Map<String, List<String>> expected = new LinkedHashMap<>();
			expected.put("gpt-6-astra", MAX);
			expected.put("gpt-6.1-sol", MAX);
			expected.put("gpt-6-sol", MAX);
			expected.put("gpt-6-luna", MAX);
			Map<String, List<String>> actual = new LinkedHashMap<>();
			for (TrialProfile profile : inventory.profiles())
				actual.computeIfAbsent(profile.model(), _ -> new ArrayList<>()).add(profile.effort());
			requireThat(actual, "inventory").isEqualTo(expected);
			requireThat(inventory.source(), "source").isEqualTo("`codex debug models` of " + VERSION);
			requireThat(commands, "commands").contains(List.of("codex", "debug", "models"));
		}
	}

	/**
	 * Verifies that the shipped capability ranking puts {@code astra}, {@code sol}, {@code terra} and {@code luna}
	 * in descending order, names the documentation's address and reading date, and ranks the recorded inventory.
	 *
	 * @throws IOException if the inventory or the ranking cannot be read
	 */
	@Test
	public void ranksTheDocumentedFamilies() throws IOException
	{
		// Requirement: R-E22
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path artifact = cleanup.add(Files.createTempDirectory("cat-profiles-"));
			CodexProfileInventory port = new CodexProfileInventory(artifact, "codex",
				launcher(recorded(), new CopyOnWriteArrayList<>()));
			CapabilityRanking ranking = port.ranking();
			requireThat(ranking.families(), "families").isEqualTo(List.of("astra", "sol", "terra", "luna"));
			requireThat(ranking.source(), "source").
				isEqualTo("https://developers.openai.com/api/docs/models, read 2026-11-20");
			requireThat(ranking.unranked(port.inventory()), "unranked").isEmpty();
		}
	}

	/**
	 * Verifies that the recorded inventory lists each model's efforts from the lowest to the highest, so that a
	 * model's first listed effort is its lowest, which the weakest cell uses.
	 *
	 * @throws IOException if the inventory cannot be read
	 */
	@Test
	public void listsEachModelsEffortsLowestFirst() throws IOException
	{
		// Requirement: R-E19
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path artifact = cleanup.add(Files.createTempDirectory("cat-profiles-"));
			ProfileCatalog inventory = new CodexProfileInventory(artifact, "codex",
				launcher(recorded(), new CopyOnWriteArrayList<>())).inventory();
			Map<String, Integer> previous = new HashMap<>();
			for (TrialProfile profile : inventory.profiles())
			{
				int rank = MAX.indexOf(profile.effort());
				requireThat(rank, profile.toString()).isNotNegative();
				Integer lower = previous.put(profile.model(), rank);
				if (lower != null)
					requireThat(rank, profile.toString()).isGreaterThan(lower);
			}
			requireThat(previous.size(), "models").isEqualTo(4);
		}
	}

	/**
	 * Verifies that output that the harness prints before the model list, such as a warning, is skipped.
	 *
	 * @throws IOException if the inventory cannot be read
	 */
	@Test
	public void skipsOutputBeforeTheModelList() throws IOException
	{
		// Requirement: R-C10
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path artifact = cleanup.add(Files.createTempDirectory("cat-profiles-"));
			String output = "WARNING: proceeding, even though we could not update PATH\n" +
				"{\"models\":[{\"slug\":\"gpt-6-sol\",\"visibility\":\"list\"," +
				"\"supported_reasoning_levels\":[{\"effort\":\"low\"}]}]}\nWARNING: trailing\n";
			ProfileCatalog inventory = new CodexProfileInventory(artifact, "codex",
				launcher(output, new CopyOnWriteArrayList<>())).inventory();

			requireThat(inventory.profiles(), "profiles").isEqualTo(List.of(new TrialProfile("gpt-6-sol", "low")));
		}
	}

	/**
	 * Verifies that a listed model that names no reasoning level is offered once, with the effort {@code none}, so
	 * that its trials select no reasoning rather than leaving the effort to Codex's configured default.
	 *
	 * @throws IOException if the inventory cannot be read
	 */
	@Test
	public void modelWithoutLevelsRunsWithoutReasoning() throws IOException
	{
		// Requirement: R-C10
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path artifact = cleanup.add(Files.createTempDirectory("cat-profiles-"));
			String output = "{\"models\":[{\"slug\":\"gpt-6-plain\",\"visibility\":\"list\"}]}\n";
			ProfileCatalog inventory = new CodexProfileInventory(artifact, "codex",
				launcher(output, new CopyOnWriteArrayList<>())).inventory();

			requireThat(inventory.profiles(), "profiles").isEqualTo(List.of(new TrialProfile("gpt-6-plain", "none")));
		}
	}

	/**
	 * Verifies that a model list whose every model is hidden is reported, rather than offering no profile.
	 *
	 * @throws IOException if the artifact cannot be created
	 */
	@Test
	public void rejectsAListWithoutListedModels() throws IOException
	{
		// Requirement: R-C10
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path artifact = cleanup.add(Files.createTempDirectory("cat-profiles-"));
			String output = "{\"models\":[{\"slug\":\"gpt-hidden\",\"visibility\":\"hide\"," +
				"\"supported_reasoning_levels\":[{\"effort\":\"low\"}]}]}\n";
			CodexProfileInventory port = new CodexProfileInventory(artifact, "codex",
				launcher(output, new CopyOnWriteArrayList<>()));
			try
			{
				port.inventory();
			}
			catch (IOException e)
			{
				requireThat(e.getMessage(), "message").contains("no model with visibility list");
				return;
			}
			throw new AssertionError("A model list without a listed model must be reported");
		}
	}

	/**
	 * Verifies that a malformed model list is reported with the parser's failure as the cause, with the size and a
	 * bounded excerpt of the stdout that was read, and with the stderr that the command wrote.
	 *
	 * @throws IOException if the artifact cannot be created
	 */
	@Test
	public void reportsWhatAMalformedModelListRead() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path artifact = cleanup.add(Files.createTempDirectory("cat-profiles-"));
			String stdout = "{\"models\":[{\"slug\":\"" + "x".repeat(200_000) + "-unterminated";
			HarnessVersion.Launcher launcher = command ->
			{
				if (command.equals(List.of("codex", "--version")))
					return new HarnessVersion.Output(VERSION + "\n", "");
				return new HarnessVersion.Output(stdout, "error: the connection was reset\n");
			};
			CodexProfileInventory port = new CodexProfileInventory(artifact, "codex", launcher);
			try
			{
				port.inventory();
			}
			catch (IOException e)
			{
				requireThat(e.getCause(), "cause").isInstanceOf(JacksonException.class);
				String message = e.getMessage();
				requireThat(message, "message").contains("malformed model list");
				requireThat(message, "message").contains(e.getCause().getMessage().lines().findFirst().orElseThrow());
				requireThat(message, "message").contains(stdout.length() + " characters");
				requireThat(message, "message").contains("{\"models\":[{\"slug\":\"xxx");
				requireThat(message, "message").contains("x-unterminated");
				requireThat(message, "message").contains("error: the connection was reset");
				requireThat(message.length(), "message.length()").isLessThan(10_000);
				return;
			}
			throw new AssertionError("A malformed model list must be reported");
		}
	}

	/**
	 * Verifies that output without a model list is reported.
	 *
	 * @throws IOException if the artifact cannot be created
	 */
	@Test
	public void rejectsOutputWithoutModels() throws IOException
	{
		// Requirement: R-C10
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path artifact = cleanup.add(Files.createTempDirectory("cat-profiles-"));
			CodexProfileInventory port = new CodexProfileInventory(artifact, "codex",
				launcher("error: unknown subcommand 'debug'\n", new CopyOnWriteArrayList<>()));
			try
			{
				port.inventory();
			}
			catch (IOException e)
			{
				requireThat(e.getMessage(), "message").contains("codex debug models");
				return;
			}
			throw new AssertionError("Output without a model list must be reported");
		}
	}

	/**
	 * Verifies that the inventory lists profiles with a source.
	 *
	 * @throws IOException if the check fails
	 */
	@Test
	public void listsProfilesWithSource() throws IOException
	{
		// Requirement: R-C10
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			contract(cleanup.add(Files.createTempDirectory("cat-profiles-"))).listsProfilesWithSource();
		}
	}

	/**
	 * Verifies that only custom agents bind a profile.
	 *
	 * @throws IOException if the artifact cannot be written
	 */
	@Test
	public void bindsOnlyBindingFiles() throws IOException
	{
		// Requirement: R-C10
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			contract(cleanup.add(Files.createTempDirectory("cat-profiles-"))).bindsOnlyBindingFiles();
		}
	}

	/**
	 * Verifies that a custom agent binds both dimensions, one dimension, or nothing.
	 *
	 * @throws IOException if the artifact cannot be written
	 */
	@Test
	public void readsCompletePartialAndEmptyBindings() throws IOException
	{
		// Requirement: R-C10
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			contract(cleanup.add(Files.createTempDirectory("cat-profiles-"))).readsCompletePartialAndEmptyBindings();
		}
	}

	/**
	 * Verifies that the ranking names a source and ranks every model that the inventory lists.
	 *
	 * @throws IOException if the check fails
	 */
	@Test
	public void ranksEveryListedModel() throws IOException
	{
		// Requirement: R-C10
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			contract(cleanup.add(Files.createTempDirectory("cat-profiles-"))).ranksEveryListedModel();
		}
	}

	/**
	 * Verifies which models the harness runs.
	 *
	 * @throws IOException if the check fails
	 */
	@Test
	public void supportsTheModelsItLists() throws IOException
	{
		// Requirement: R-C10
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			contract(cleanup.add(Files.createTempDirectory("cat-profiles-"))).supportsTheModelsItLists();
		}
	}

	/**
	 * Verifies the bytes of each tool output that a trial receives whole.
	 *
	 * @throws IOException if the check fails
	 */
	@Test
	public void reportsTheToolOutputBytesOfAProfile() throws IOException
	{
		// Requirement: R-C10
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			contract(cleanup.add(Files.createTempDirectory("cat-profiles-"))).reportsTheToolOutputBytesOfAProfile();
		}
	}

	/**
	 * Verifies that the role profile binds a dimension.
	 *
	 * @throws IOException if the check fails
	 */
	@Test
	public void roleProfileIsBound() throws IOException
	{
		// Requirement: R-E17
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			contract(cleanup.add(Files.createTempDirectory("cat-profiles-"))).roleProfileIsBound();
		}
	}

	/**
	 * Verifies that a custom agent binds only through its top-level fields, and that Codex skills and other TOML
	 * files bind nothing.
	 *
	 * @throws IOException if the artifact cannot be created
	 */
	@Test
	public void readsTopLevelAgentFieldsOnly() throws IOException
	{
		// Requirement: R-C10
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			CodexProfileInventory port = new CodexProfileInventory(
				cleanup.add(Files.createTempDirectory("cat-profiles-")), "codex",
				launcher("", new CopyOnWriteArrayList<>()));
			requireThat(port.canBind(Path.of("plugin/agents/codex/reviewer.toml")), "pluginAgent").isTrue();
			for (String name : List.of(".codex/skills/review/SKILL.md", ".codex/config.toml",
				".codex/agents/reviewer.md"))
			{
				requireThat(port.canBind(Path.of(name)), "canBind(" + name + ")").isFalse();
			}
			String content = """
				name = "reviewer"
				developer_instructions = '''
				model = "gpt-5.5"
				'''
				model_reasoning_effort = 'low'

				[mcp_servers.docs]
				model = "gpt-6-sol"
				""";
			requireThat(port.binding(content), "binding").isEqualTo(new TrialProfile("", "low"));
		}
	}

	/**
	 * Verifies that the role profile is the one that the artifact's {@code plan-executor-xhigh} definition binds.
	 *
	 * @throws IOException if the artifact cannot be written
	 */
	@Test
	public void roleProfileComesFromTheInstalledAgent() throws IOException
	{
		// Requirement: R-E17
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path artifact = cleanup.add(Files.createTempDirectory("cat-profiles-"));
			writeAgent(artifact, "model = \"gpt-6-sol\"\nmodel_reasoning_effort = \"xhigh\"\n");

			requireThat(new CodexProfileInventory(artifact, "codex", launcher("", new CopyOnWriteArrayList<>())).
				roleProfile(), "roleProfile").isEqualTo(new TrialProfile("gpt-6-sol", "xhigh"));
		}
	}

	/**
	 * Verifies that the candidate judge profiles are those that the cheaper agents bind, cheapest first, without the
	 * role profile or a repeated profile.
	 *
	 * @throws IOException if the artifact cannot be written
	 */
	@Test
	public void candidateJudgesComeFromTheCheaperAgents() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path artifact = cleanup.add(Files.createTempDirectory("cat-profiles-"));
			writeAgent(artifact, "model = \"gpt-6.1-sol\"\nmodel_reasoning_effort = \"high\"\n");
			writeAgent(artifact, "plan-executor-low", "model = \"gpt-6-luna\"\nmodel_reasoning_effort = \"low\"\n");
			writeAgent(artifact, "plan-executor-medium", "model = \"gpt-6-luna\"\nmodel_reasoning_effort = \"low\"\n");
			writeAgent(artifact, "plan-executor-high", "model = \"gpt-6.1-sol\"\nmodel_reasoning_effort = \"high\"\n");

			requireThat(new CodexProfileInventory(artifact, "codex", launcher("", new CopyOnWriteArrayList<>())).
				candidateJudgeProfiles(), "candidates").isEqualTo(List.of(new TrialProfile("gpt-6-luna", "low")));
		}
	}

	/**
	 * Verifies that the contract holds for candidate judge profiles.
	 *
	 * @throws IOException if the check fails
	 */
	@Test
	public void candidatesAreDistinctAndCheaper() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			contract(cleanup.add(Files.createTempDirectory("cat-profiles-"))).
				candidatesAreDistinctAndCheaper();
		}
	}

	/**
	 * Returns the output of {@code codex debug models} that lists models without reasoning levels.
	 *
	 * @param visibility the visibility of every model
	 * @param slugs the slugs of the models
	 * @return the output
	 */
	private static String listing(String visibility, String... slugs)
	{
		List<String> models = new ArrayList<>();
		for (String slug : slugs)
			models.add("{\"slug\":\"" + slug + "\",\"visibility\":\"" + visibility + "\"}");
		return "{\"models\":[" + String.join(",", models) + "]}\n";
	}

	/**
	 * Verifies that the inventory keeps only the listed models whose slug is {@code gpt-<version>} or
	 * {@code gpt-<version>-<rest>} with a major version of 6 or later, and leaves out earlier versions and slugs
	 * without that form.
	 *
	 * @throws IOException if the inventory cannot be read
	 */
	@Test
	public void keepsOnlyListedModelsOfVersionSixOrLater() throws IOException
	{
		// Requirement: R-D18
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path artifact = cleanup.add(Files.createTempDirectory("cat-profiles-"));
			String output = listing("list", "gpt-5.5", "gpt-5.6-sol", "gpt-6-luna", "gpt-6.1-sol", "codex-auto-review",
				"gpt-daybreak-blue-latest", "gpt-7", "gpt-10-sol", "gpt-6x", "gpt-6.", "gpt-6.1.2", "gpt-", "gpt-6-");
			ProfileCatalog inventory = new CodexProfileInventory(artifact, "codex",
				launcher(output, new CopyOnWriteArrayList<>())).inventory();

			List<String> models = inventory.profiles().stream().map(TrialProfile::model).toList();
			requireThat(models, "models").isEqualTo(List.of("gpt-6-luna", "gpt-6.1-sol", "gpt-7", "gpt-10-sol"));
		}
	}

	/**
	 * Verifies that a model list whose listed models are all earlier than version 6 is reported with a message that
	 * says that no listed model is of version 6 or later.
	 *
	 * @throws IOException if the artifact cannot be created
	 */
	@Test
	public void rejectsAListWithoutRecentModels() throws IOException
	{
		// Requirement: R-D18
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path artifact = cleanup.add(Files.createTempDirectory("cat-profiles-"));
			CodexProfileInventory port = new CodexProfileInventory(artifact, "codex",
				launcher(listing("list", "gpt-5.5", "gpt-5.6-sol", "codex-auto-review"), new CopyOnWriteArrayList<>()));
			try
			{
				port.inventory();
			}
			catch (IOException e)
			{
				requireThat(e.getMessage(), "message").contains("no listed model is of version 6 or later");
				return;
			}
			throw new AssertionError("A model list without a model of version 6 or later must be reported");
		}
	}

	/**
	 * Verifies that the role profile is refused, naming the agent file and its model, when the {@code plan-executor-xhigh}
	 * definition binds a model earlier than version 6.
	 *
	 * @throws IOException if the artifact cannot be written
	 */
	@Test
	public void refusesRoleProfileOfAnEarlierVersion() throws IOException
	{
		// Requirement: R-D18
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path artifact = cleanup.add(Files.createTempDirectory("cat-profiles-"));
			writeAgent(artifact, "model = \"gpt-5.6-luna\"\nmodel_reasoning_effort = \"xhigh\"\n");
			CodexProfileInventory port = new CodexProfileInventory(artifact, "codex",
				launcher("", new CopyOnWriteArrayList<>()));
			try
			{
				port.roleProfile();
			}
			catch (IOException e)
			{
				requireThat(e.getMessage(), "message").contains("plan-executor-xhigh.toml").contains("gpt-5.6-luna");
				return;
			}
			throw new AssertionError("A role profile of an earlier version must be refused");
		}
	}

	/**
	 * Verifies that a role profile that binds a model of version 6 or later is accepted.
	 *
	 * @throws IOException if the artifact cannot be written
	 */
	@Test
	public void acceptsRoleProfileOfVersionSixOrLater() throws IOException
	{
		// Requirement: R-D18
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path artifact = cleanup.add(Files.createTempDirectory("cat-profiles-"));
			writeAgent(artifact, "model = \"gpt-6-luna\"\nmodel_reasoning_effort = \"high\"\n");

			requireThat(new CodexProfileInventory(artifact, "codex", launcher("", new CopyOnWriteArrayList<>())).
				roleProfile(), "roleProfile").isEqualTo(new TrialProfile("gpt-6-luna", "high"));
		}
	}

	/**
	 * Verifies that Codex supports a model whose slug is {@code gpt-<version>} or {@code gpt-<version>-<rest>} with a
	 * major version of 6 or later, and no other model.
	 *
	 * @throws IOException if the artifact cannot be created
	 */
	@Test
	public void supportsOnlyModelsOfVersionSixOrLater() throws IOException
	{
		// Requirement: R-D18
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			CodexProfileInventory port = new CodexProfileInventory(cleanup.add(Files.createTempDirectory("cat-profiles-")),
				"codex", launcher("", new CopyOnWriteArrayList<>()));
			for (String model : List.of("gpt-6", "gpt-6-luna", "gpt-6.1-sol", "gpt-7", "gpt-10-sol"))
				requireThat(port.supportsModel(model), "supportsModel(" + model + ")").isTrue();
			for (String model : List.of("gpt-5.5", "gpt-5.6-sol", "gpt-5.6-luna", "gpt-6x", "gpt-", "codex-auto-review",
				"gpt-daybreak-blue-latest", ""))
			{
				requireThat(port.supportsModel(model), "supportsModel(" + model + ")").isFalse();
			}
		}
	}

	/**
	 * Verifies that a trial receives each tool output whole up to 4 bytes per token of its token budget: 10,000
	 * tokens, or the profile's tool-output token limit when it is lower.
	 *
	 * @throws IOException if the artifact cannot be created
	 */
	@Test
	public void toolOutputBytesFollowTokenBudget() throws IOException
	{
		// Requirement: R-C27
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			CodexProfileInventory port = new CodexProfileInventory(cleanup.add(Files.createTempDirectory("cat-profiles-")),
				"codex", launcher("", new CopyOnWriteArrayList<>()));
			TrialProfile profile = new TrialProfile("gpt-6-sol", "high");
			requireThat(port.toolOutputBytes(profile), "default").isEqualTo(OptionalLong.of(40_000));
			requireThat(port.toolOutputBytes(profile.withToolOutputTokenLimit(2000)), "limited").
				isEqualTo(OptionalLong.of(8000));
			requireThat(port.toolOutputBytes(profile.withToolOutputTokenLimit(20_000)), "aboveBudget").
				isEqualTo(OptionalLong.of(40_000));
		}
	}
}
