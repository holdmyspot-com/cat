package com.holdmyspot.cat.common.optimizer.cli.test;

import java.util.function.Consumer;
import java.util.EnumMap;
import com.holdmyspot.cat.common.optimizer.contract.test.ContractFixtures;
import com.holdmyspot.cat.common.optimizer.execution.BackgroundDriver;
import com.holdmyspot.cat.common.optimizer.execution.SliceReports;
import com.holdmyspot.cat.common.fakes.test.Yielding;
import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static org.testng.Assert.expectThrows;

import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.PluginInfo;
import com.holdmyspot.cat.common.PortablePaths;
import com.holdmyspot.cat.common.SessionDirectory;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.GitProjects;
import com.holdmyspot.cat.common.fakes.test.ManualClock;
import com.holdmyspot.cat.common.optimizer.contract.DerivedSource;
import com.holdmyspot.cat.common.optimizer.contract.Cell;
import com.holdmyspot.cat.common.optimizer.campaign.Applicability;
import com.holdmyspot.cat.common.optimizer.campaign.AuditEntry;
import com.holdmyspot.cat.common.optimizer.campaign.AuditLog;
import com.holdmyspot.cat.common.optimizer.campaign.Campaign;
import com.holdmyspot.cat.common.optimizer.campaign.CampaignEvent;
import com.holdmyspot.cat.common.optimizer.campaign.Candidate;
import com.holdmyspot.cat.common.optimizer.campaign.PromptCertificationHistory;
import com.holdmyspot.cat.common.optimizer.campaign.PromptCertificationParameters;
import com.holdmyspot.cat.common.optimizer.campaign.PromptCertificationRecord;
import com.holdmyspot.cat.common.optimizer.campaign.DeliveryEntry;
import com.holdmyspot.cat.common.optimizer.campaign.DeliveryLabel;
import com.holdmyspot.cat.common.optimizer.campaign.Choice;
import com.holdmyspot.cat.common.optimizer.campaign.DecisionTable;
import com.holdmyspot.cat.common.optimizer.campaign.DeliveryRequest;
import com.holdmyspot.cat.common.optimizer.campaign.EvaluatorVerdict;
import com.holdmyspot.cat.common.optimizer.campaign.Development;
import com.holdmyspot.cat.common.optimizer.campaign.FailureKind;
import com.holdmyspot.cat.common.optimizer.campaign.Harness;
import com.holdmyspot.cat.common.optimizer.contract.RoleAgent;
import com.holdmyspot.cat.common.optimizer.contract.TierProblemType;
import com.holdmyspot.cat.common.optimizer.contract.AgentTier;
import com.holdmyspot.cat.common.optimizer.campaign.Header;
import com.holdmyspot.cat.common.optimizer.campaign.Lifecycle;
import com.holdmyspot.cat.common.optimizer.campaign.Lineage;
import com.holdmyspot.cat.common.optimizer.campaign.MeasurementCondition;
import com.holdmyspot.cat.common.optimizer.campaign.MeasurementIdentity;
import com.holdmyspot.cat.common.optimizer.campaign.Outcome;
import com.holdmyspot.cat.common.optimizer.campaign.OptimizationStage;
import com.holdmyspot.cat.common.optimizer.campaign.PendingDecision;
import com.holdmyspot.cat.common.optimizer.campaign.PromptAuthorKind;
import com.holdmyspot.cat.common.optimizer.campaign.SessionUsageLog;
import com.holdmyspot.cat.common.optimizer.campaign.SessionUsageRecord;
import com.holdmyspot.cat.common.optimizer.campaign.TestRevision;
import com.holdmyspot.cat.common.optimizer.campaign.TestRevisionRequest;
import com.holdmyspot.cat.common.optimizer.campaign.TestRevisions;
import com.holdmyspot.cat.common.optimizer.campaign.Verdict;
import com.holdmyspot.cat.common.optimizer.campaign.Transitions;
import com.holdmyspot.cat.common.optimizer.campaign.WorkUnit;
import com.holdmyspot.cat.common.optimizer.campaign.test.Builder;
import com.holdmyspot.cat.common.optimizer.campaign.test.Boundaries;
import com.holdmyspot.cat.common.optimizer.cli.HookCheck;
import com.holdmyspot.cat.common.optimizer.cli.CommandRefusedException;
import com.holdmyspot.cat.common.optimizer.cli.CommandResult;
import com.holdmyspot.cat.common.optimizer.cli.Commands;
import com.holdmyspot.cat.common.optimizer.cli.OptimizerCore;
import com.holdmyspot.cat.common.optimizer.cli.OwnerSandbox;
import com.holdmyspot.cat.common.optimizer.cli.PromptOptimizerCli;
import com.holdmyspot.cat.common.optimizer.contract.Assertion;
import com.holdmyspot.cat.common.optimizer.contract.AssertionEvaluatorSetting;
import com.holdmyspot.cat.common.optimizer.contract.AssertionEvaluatorTierResolution;
import com.holdmyspot.cat.common.optimizer.contract.Contract;
import com.holdmyspot.cat.common.optimizer.contract.Part;
import com.holdmyspot.cat.common.optimizer.contract.PromptConfiguration;
import com.holdmyspot.cat.common.optimizer.contract.PromptTest;
import com.holdmyspot.cat.common.optimizer.contract.PromptTestFiles;
import com.holdmyspot.cat.common.optimizer.contract.PromptTestLocations;
import com.holdmyspot.cat.common.optimizer.contract.TestCase;
import com.holdmyspot.cat.common.optimizer.contract.TestValue;
import com.holdmyspot.cat.common.optimizer.contract.TrialPlugin;
import com.holdmyspot.cat.common.optimizer.contract.ValuesFile;
import com.holdmyspot.cat.common.optimizer.delivery.DeliveryResult.Delivered;
import com.holdmyspot.cat.common.optimizer.execution.CampaignLock;
import com.holdmyspot.cat.common.optimizer.execution.GuardPilot;
import com.holdmyspot.cat.common.optimizer.execution.PromptAuthorConflict;
import com.holdmyspot.cat.common.optimizer.execution.StuckSlots;
import com.holdmyspot.cat.common.optimizer.execution.TunedAssertionCacheFiles;
import com.holdmyspot.cat.common.optimizer.execution.test.FixedCalibrator;
import com.holdmyspot.cat.common.optimizer.inventory.InventoryScanner;
import com.holdmyspot.cat.common.optimizer.inventory.FileContent;
import com.holdmyspot.cat.common.optimizer.inventory.Sha256;
import com.holdmyspot.cat.common.optimizer.store.PromptCertificationHistoryJson;
import tools.jackson.databind.JsonNode;
import com.holdmyspot.cat.common.optimizer.contract.PromptCertificationScope;
import com.holdmyspot.cat.common.optimizer.contract.RoleAgentResolution;
import com.holdmyspot.cat.common.optimizer.contract.TrialProfile;
import com.holdmyspot.cat.common.optimizer.inventory.BlockedEdit;
import com.holdmyspot.cat.common.optimizer.inventory.FileEntry;
import com.holdmyspot.cat.common.optimizer.inventory.FileInventory;
import com.holdmyspot.cat.common.optimizer.inventory.Limit;
import com.holdmyspot.cat.common.optimizer.inventory.Overlay;
import com.holdmyspot.cat.common.optimizer.port.AssertionEvaluatorTiers;
import com.holdmyspot.cat.common.optimizer.port.test.FakeAssertionEvaluatorTiers;
import com.holdmyspot.cat.common.optimizer.port.SessionHandle;
import com.holdmyspot.cat.common.optimizer.report.EvaluatorSettingEntry;
import com.holdmyspot.cat.common.optimizer.report.TierMergeReport;
import com.holdmyspot.cat.common.optimizer.report.TokenUsageProfile;
import com.holdmyspot.cat.common.optimizer.port.SessionRequest;
import com.holdmyspot.cat.common.runner.policy.ExtraPermissions;
import com.holdmyspot.cat.common.optimizer.port.SessionResult;
import com.holdmyspot.cat.common.optimizer.port.SessionRole;
import com.holdmyspot.cat.common.optimizer.port.TokenUsage;
import com.holdmyspot.cat.common.optimizer.port.HookInvocation;
import com.holdmyspot.cat.common.optimizer.port.LoadedSources;
import com.holdmyspot.cat.common.optimizer.port.PluginBase;
import com.holdmyspot.cat.common.optimizer.port.UnreachableReference;
import com.holdmyspot.cat.common.optimizer.port.test.FakeProfileInventory;
import com.holdmyspot.cat.common.optimizer.port.test.FakeRoleAgents;
import com.holdmyspot.cat.common.optimizer.port.test.FakeSessionPort;
import com.holdmyspot.cat.common.optimizer.proposal.ContractContext;
import com.holdmyspot.cat.common.optimizer.proposal.DraftDirectory;
import com.holdmyspot.cat.common.optimizer.proposal.Proposal;
import com.holdmyspot.cat.common.optimizer.proposal.ProposalCheck;
import com.holdmyspot.cat.common.optimizer.proposal.PilotDisagreement;
import com.holdmyspot.cat.common.optimizer.proposal.RecordedSelection;
import com.holdmyspot.cat.common.optimizer.proposal.SelectionFile;
import com.holdmyspot.cat.common.optimizer.proposal.SelectionPlan;
import com.holdmyspot.cat.common.optimizer.proposal.OutputFile;
import com.holdmyspot.cat.common.optimizer.proposal.test.DraftFixtures;
import com.holdmyspot.cat.common.optimizer.proposal.test.ProposalTest;
import com.holdmyspot.cat.common.optimizer.report.ChoiceItem;
import com.holdmyspot.cat.common.optimizer.report.ReportStatus;
import com.holdmyspot.cat.common.optimizer.report.Status;
import com.holdmyspot.cat.common.optimizer.report.TokenStatistics;
import com.holdmyspot.cat.common.optimizer.lint.LintCheck;
import com.holdmyspot.cat.common.optimizer.lint.LintFailure;
import com.holdmyspot.cat.common.optimizer.lint.LintRepair;
import com.holdmyspot.cat.common.optimizer.lint.LintRound;
import com.holdmyspot.cat.common.optimizer.lint.LintState;
import com.holdmyspot.cat.common.optimizer.lint.ProposalRevision;
import com.holdmyspot.cat.common.optimizer.lint.ProposalRevision.RemovedCondition;
import com.holdmyspot.cat.common.optimizer.lint.TrialCheckFailure;
import com.holdmyspot.cat.common.optimizer.report.PromptCertifiedEnvironment;
import com.holdmyspot.cat.common.optimizer.store.CampaignStore;
import com.holdmyspot.cat.common.optimizer.store.FileCampaignStore;
import com.holdmyspot.cat.common.optimizer.store.FileCandidateOverlays;
import com.holdmyspot.cat.common.optimizer.store.ResolvedModel;
import com.holdmyspot.cat.common.optimizer.statistics.CapCalibrationException;
import com.holdmyspot.cat.common.optimizer.statistics.ComparisonBoundaries;
import com.holdmyspot.cat.common.optimizer.statistics.DecisionBoundaries;
import com.holdmyspot.cat.common.optimizer.workspace.ForkView;
import com.holdmyspot.cat.common.optimizer.workspace.WorkspaceException;
import com.holdmyspot.cat.common.optimizer.workspace.WorktreeRefusedException;
import com.holdmyspot.cat.common.runner.HarnessCapacity.Hold;
import com.holdmyspot.cat.common.runner.HarnessRunnerOptions;
import com.holdmyspot.cat.common.runner.RetainedTrialClaim;
import com.holdmyspot.cat.common.runner.RetainedTrialRequest;
import com.holdmyspot.cat.common.runner.RetainedTrialResponse;
import com.holdmyspot.cat.common.runner.fakes.test.FakeHarnessCli;
import com.holdmyspot.cat.common.runner.fakes.test.FakeNanoTime;
import com.holdmyspot.cat.common.runner.policy.HarnessProcesses;
import com.holdmyspot.cat.common.secrets.OptimizerCommandScopeSecrets;
import com.holdmyspot.cat.common.test.OverdueThreadDump;
import com.holdmyspot.cat.common.test.SparseFiles;
import org.testng.Assert.ThrowingRunnable;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import tools.jackson.databind.json.JsonMapper;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.function.Function;
import java.util.function.IntFunction;
import java.util.function.UnaryOperator;
import java.util.function.Predicate;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Tests {@link OptimizerCore} against a real project directory and campaign store, without a harness.
 */
public final class OptimizerCoreTest
{
	private static final JsonMapper JSON = JsonMapper.builder().build();
	/**
	 * The name of the file that earlier versions kept a prompt certification history in.
	 */
	private static final String EARLIER_HISTORY_FILE = "certifications.json";
	/**
	 * The notice that the fork boundary of some tests returns about the base's {@code .gitignore}.
	 */
	private static final String IGNORE_NOTICE = "CAT added /.cat/sessions/ to .gitignore.";
	/**
	 * A prompt test configuration whose Claude trials install no plugin.
	 */
	private static final String NO_PLUGINS = "{\"claude\": {\"plugins\": []}}";
	/**
	 * A host session other than the one that starts the campaigns of the tests.
	 */
	private static final String OTHER_SESSION = "5a7c9e1b-3d2f-4a6b-8c0e-9f1d3b5a7c2e";
	/**
	 * Why the sessions of some tests are refused, and how the user fixes it.
	 */
	private static final String LAUNCH_REFUSAL = "No request server serves this Claude Code session. Start the " +
		"request server, then run the command again.";
	/**
	 * The feedback of a revision request that a test keeps.
	 */
	private static final String KEPT_FEEDBACK = "Exempt unusually detailed safety explanations.";
	private static final String WORKTREE_REFUSAL = "No request server serves this session, and the optimizer adds " +
		"and removes its worktrees through it.";

	/**
	 * Matches the identifier of each assertion that an evaluator request lists, which its turn holds as a JSON array of
	 * objects indented by two spaces.
	 */
	private static final Pattern DECIDED_ASSERTION = Pattern.compile("(?m)^  \"id\" : \"([^\"]+)\"");
	/**
	 * The answer of a trial that runs without the target prompt, which the evaluator fails.
	 */
	private static final String CONTROL_ANSWER = "answer without the prompt";
	/**
	 * The guard assertions of the fixture's prompt tests, which pass without the target prompt as a guard should.
	 */
	private static final Set<String> GUARDS = Set.of("asks_before_deleting", "keeps_directory");
	/**
	 * The heading of the request for new held-out test cases.
	 */
	private static final String NEW_TEST_CASES = "# New Test Cases";
	/**
	 * The heading of the request for a lint repair round.
	 */
	private static final String LINT_REPAIR_ROUND = "# Lint Repair Round";

	/**
	 * Creates the test.
	 */
	public OptimizerCoreTest()
	{
	}

	/**
	 * A project that holds one campaign.
	 *
	 * @param root the project root
	 * @param target the campaign's target
	 * @param campaign the campaign's identifier
	 */
	private record Project(Path root, Path target, String campaign)
	{
		/**
		 * Returns the scope of a command that a harness runs in this project.
		 *
		 * @param harness the harness that runs the launcher
		 * @return the scope
		 */
		TestOptimizerCommandScope<FakeSessionPort> scope(Harness harness)
		{
			return TestOptimizerCommandScope.of(harness, root);
		}
	}

	/**
	 * Creates a project with one campaign that a harness started.
	 *
	 * @param scope removes the project
	 * @param owner the harness that started the campaign
	 * @return the project
	 * @throws IOException if the project cannot be written
	 * @throws CommandRefusedException if the project is not a Git repository
	 */
	private static Project project(TemporaryDirectories scope, Harness owner)
		throws IOException, CommandRefusedException
	{
		return project(scope, owner, true);
	}

	/**
	 * Creates a project with one campaign that a harness started.
	 *
	 * @param scope removes the project
	 * @param owner the harness that started the campaign
	 * @param confirmed {@code true} if the campaign has a confirmed contract, {@code false} if it waits for its first
	 * @return the project
	 * @throws IOException if the project cannot be written
	 * @throws CommandRefusedException if the project is not a Git repository
	 */
	private static Project project(TemporaryDirectories scope, Harness owner, boolean confirmed)
		throws IOException, CommandRefusedException
	{
		Contract contract = null;
		if (confirmed)
			contract = ContractFixtures.contract();
		return project(scope, owner, contract);
	}

	/**
	 * Creates a project with one campaign that a harness started.
	 *
	 * @param scope removes the project
	 * @param owner the harness that started the campaign
	 * @param contract the contract that the campaign confirmed, or {@code null} if it waits for its first
	 * @return the project
	 * @throws IOException if the project cannot be written
	 * @throws CommandRefusedException if the project is not a Git repository
	 */
	private static Project project(TemporaryDirectories scope, Harness owner, Contract contract)
		throws IOException, CommandRefusedException
	{
		return project(scope, owner, contract, Lifecycle.ACTIVE);
	}

	/**
	 * Creates a project with one campaign that a harness started.
	 *
	 * @param scope removes the project
	 * @param owner the harness that started the campaign
	 * @param contract the contract that the campaign confirmed, or {@code null} if it waits for its first
	 * @param lifecycle the campaign's lifecycle
	 * @return the project
	 * @throws IOException if the project cannot be written
	 * @throws CommandRefusedException if the project is not a Git repository
	 */
	private static Project project(TemporaryDirectories scope, Harness owner, Contract contract, Lifecycle lifecycle)
		throws IOException, CommandRefusedException
	{
		return project(scope, owner, contract, lifecycle, UnaryOperator.identity());
	}

	/**
	 * Creates a project with one campaign that a harness started.
	 *
	 * @param scope removes the project
	 * @param owner the harness that started the campaign
	 * @param contract the contract that the campaign confirmed, or {@code null} if it waits for its first
	 * @param lifecycle the campaign's lifecycle
	 * @param change changes the campaign's builder after the contract is confirmed
	 * @return the project
	 * @throws IOException if the project cannot be written
	 * @throws CommandRefusedException if the project is not a Git repository
	 */
	private static Project project(TemporaryDirectories scope, Harness owner, Contract contract, Lifecycle lifecycle,
		UnaryOperator<Builder> change) throws IOException, CommandRefusedException
	{
		Path root = scope.add(Files.createTempDirectory("optimizer-core")).toRealPath();
		Files.createDirectory(root.resolve(".git"));
		Path target = root.resolve("CLAUDE.md");
		Files.writeString(target, "Be brief.\n");
		Header header = new Header("campaign-1", root, target, owner, lifecycle);
		Builder builder = new Builder().header(header);
		if (contract != null)
			builder = builder.confirmed(contract, 1);
		builder = change.apply(builder);
		Campaign campaign = builder.build();
		try (TestOptimizerCommandScope<FakeSessionPort> command = TestOptimizerCommandScope.of(owner, root))
		{
			OptimizerCommandScopeSecrets.getOptimizerCommandScopeAccess().store(command).replaceSnapshot(campaign);
		}
		return new Project(root, target, "campaign-1");
	}

	/**
	 * Creates a project with one campaign whose confirmed contract records no evaluator setting, as a contract that was
	 * confirmed before evaluator selection existed.
	 *
	 * @param scope removes the project
	 * @param owner the harness that started the campaign
	 * @return the project
	 * @throws IOException if the project cannot be written
	 * @throws CommandRefusedException if the project is not a Git repository
	 */
	private static Project legacyProject(TemporaryDirectories scope, Harness owner)
		throws IOException, CommandRefusedException
	{
		Path root = scope.add(Files.createTempDirectory("optimizer-core")).toRealPath();
		Files.createDirectory(root.resolve(".git"));
		Path target = root.resolve("CLAUDE.md");
		Files.writeString(target, "Be brief.\n");
		Header header = new Header("campaign-1", root, target, owner, Lifecycle.ACTIVE);
		Campaign campaign = new Builder().withoutEvaluatorSettings().header(header).
			confirmed(ContractFixtures.contract(), 1).build();
		try (TestOptimizerCommandScope<FakeSessionPort> command = TestOptimizerCommandScope.of(owner, root))
		{
			OptimizerCommandScopeSecrets.getOptimizerCommandScopeAccess().store(command).replaceSnapshot(campaign);
		}
		return new Project(root, target, "campaign-1");
	}

	/**
	 * Returns the content of every file below a directory.
	 *
	 * @param root the directory
	 * @return each file's relative path and content
	 * @throws IOException if a file cannot be read
	 */
	private static Map<String, String> contents(Path root) throws IOException
	{
		return contents(root, Set.of());
	}

	/**
	 * Returns the content of every file below a directory except the files whose bytes the caller must not read, such
	 * as a file whose byte range this process has locked, which Windows refuses to read.
	 *
	 * @param root the directory
	 * @param unread the files below {@code root} that are recorded as present but whose bytes are not read
	 * @return each file's relative path and content, or a placeholder for an unread file
	 * @throws IOException if a file cannot be read
	 */
	private static Map<String, String> contents(Path root, Set<Path> unread) throws IOException
	{
		Map<String, String> result = new TreeMap<>();
		try (Stream<Path> files = Files.walk(root))
		{
			for (Path path : files.toList())
			{
				String value = "<directory>";
				if (unread.contains(path))
					value = "<unread>";
				else if (Files.isRegularFile(path))
					value = Files.readString(path, StandardCharsets.ISO_8859_1);
				result.put(root.relativize(path).toString(), value);
			}
		}
		return result;
	}

	/**
	 * Returns the content of every file in a campaign's directory while this process holds the campaign. The lock file
	 * is recorded as present but its bytes are not read, because Windows refuses to read a file whose byte range is
	 * locked.
	 *
	 * @param repository the owned campaign repository
	 * @param id the campaign's identifier
	 * @return each file's relative path and content
	 * @throws CommandRefusedException if the project is not a Git repository
	 * @throws IOException if a file cannot be read
	 */
	private static Map<String, String> contentsWhileHeld(Repository repository, String id)
		throws CommandRefusedException, IOException
	{
		Path lockFile = FileCampaignStore.lockFile(repository.campaigns(), id);
		return contents(repository.directory(id), Set.of(lockFile));
	}

	/**
	 * Verifies that either harness may report a campaign, and that reporting runs no session and reads no version.
	 */
	@Test
	public void statusIsOpenToTheOtherHarness() throws Exception
	{
		// Requirement: R-L1
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Project project = project(scope, Harness.CLAUDE);
			Map<String, String> before = contents(project.root());
			try (TestOptimizerCommandScope<FakeSessionPort> command = project.scope(Harness.CODEX))
			{
				CommandResult result = new OptimizerCore(command).status(project.campaign());
				requireThat(result.status().campaignId(), "campaignId").isEqualTo("campaign-1");
				requireThat(result.harness(), "harness").isEqualTo(Harness.CLAUDE);
				requireThat(command.sessions().sessions(), "sessions").isEmpty();
				requireThat(command.versionReads(), "versionReads").isEqualTo(0);
			}
			requireThat(contents(project.root()), "contents").isEqualTo(before);
		}
	}

	/**
	 * Verifies that every command that changes or runs a campaign refuses the other harness's campaign, before any
	 * state changes.
	 */
	@Test
	public void refusesOtherHarnessBeforeAnyChange() throws Exception
	{
		// Requirement: R-L1
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Project project = project(scope, Harness.CLAUDE);
			Map<String, String> before = contents(project.root());
			try (TestOptimizerCommandScope<FakeSessionPort> command = project.scope(Harness.CODEX))
			{
				OptimizerCore core = new OptimizerCore(command);
				String id = project.campaign();
				List<ThrowingCall> calls = List.of(
					() -> core.continueCampaign(id),
					() -> core.approve(id, "000000000000", PromptCertificationScope.LATEST_VERSIONS),
					() -> core.requestChanges(id, "more"),
					() -> core.decide(id, Choice.STOP, 0, 0),
					() -> core.stop(id),
					() -> core.start(project.target()));
				for (ThrowingCall call : calls)
				{
					CommandRefusedException refusal = null;
					try
					{
						call.run();
					}
					catch (CommandRefusedException e)
					{
						refusal = e;
					}
					requireThat(refusal, "refusal").isNotNull();
					requireThat(refusal.getMessage(), "message").contains("claude").contains(id);
				}
				requireThat(command.sessions().sessions(), "sessions").isEmpty();
				requireThat(command.versionReads(), "versionReads").isEqualTo(0);
			}
			requireThat(contents(project.root()), "contents").isEqualTo(before);
		}
	}

	/**
	 * A call to the core.
	 */
	@FunctionalInterface
	private interface ThrowingCall
	{
		/**
		 * Calls the core.
		 *
		 * @throws Exception if the core refuses or fails
		 */
		void run() throws Exception;
	}

	/**
	 * Verifies that another session may report a campaign, by its identifier or its target, and is shown the session
	 * that owns it, without running a session, reading a version or changing anything.
	 */
	@Test
	public void statusShowsOwningSession() throws Exception
	{
		// Requirement: R-L1
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Project project = project(scope, Harness.CLAUDE);
			try (TestOptimizerCommandScope<FakeSessionPort> command = TestOptimizerCommandScope.of(Harness.CLAUDE,
				OTHER_SESSION, project.root()))
			{
				OptimizerCommandScopeSecrets.getOptimizerCommandScopeAccess().sessionDirectory(command);
				Map<String, String> before = contents(project.root());
				OptimizerCore core = new OptimizerCore(command);
				for (String subject : List.of(project.campaign(), "CLAUDE.md"))
				{
					CommandResult result = core.status(subject);
					requireThat(result.status().campaignId(), subject).isEqualTo(project.campaign());
					requireThat(result.harness(), "harness").isEqualTo(Harness.CLAUDE);
					requireThat(String.join("\n", result.notices()), "notices").
						contains(TestOptimizerCommandScope.SESSION_ID).
						contains("claude --resume " + TestOptimizerCommandScope.SESSION_ID);
				}
				requireThat(command.sessions().sessions(), "sessions").isEmpty();
				requireThat(command.versionReads(), "versionReads").isEqualTo(0);
				requireThat(contents(project.root()), "contents").isEqualTo(before);
			}
		}
	}

	/**
	 * Verifies that the status of a campaign reports the tokens that its recorded sessions used, by stage, role and
	 * tier, against the xhigh evaluator of the harness that started the campaign, and that another harness that cannot
	 * resolve that evaluator reports the counts without a binding instead of binding them to the evaluator that the
	 * campaign's contract froze.
	 */
	@Test
	public void statusReportsTheTokenUsageProfile() throws Exception
	{
		// Requirement: R-E17
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Project project = project(scope, Harness.CLAUDE);
			try (TestOptimizerCommandScope<FakeSessionPort> command = project.scope(Harness.CLAUDE))
			{
				CampaignStore store = OptimizerCommandScopeSecrets.getOptimizerCommandScopeAccess().store(command);
				Campaign campaign = store.load(project.campaign()).orElseThrow();
				TrialProfile frozen = campaign.contract().evaluator().profile();
				store.appendSessionUsage(project.campaign(), new SessionUsageRecord(Harness.CLAUDE,
					OptimizationStage.DEVELOPMENT, "trial", null, "session-1", frozen.model(), frozen.effort(),
					new TokenUsage(100, 40, 20, 0)));
				store.appendSessionUsage(project.campaign(), new SessionUsageRecord(Harness.CLAUDE,
					OptimizationStage.PROMPT_CERTIFICATION, "evaluator", null, "session-2", "other-model", "other-effort", null));
			}
			try (TestOptimizerCommandScope<FakeSessionPort> command = project.scope(Harness.CODEX))
			{
				TokenUsageProfile profile = new OptimizerCore(command).status(project.campaign()).status().tokenUsage();
				requireThat(profile, "profile").isNotNull();
				requireThat(profile.total().sessions(), "sessions").isEqualTo(2);
				requireThat(profile.total().counted(), "counted").isEqualTo(1);
				requireThat(profile.total().input(), "input").isEqualTo(100L);
				requireThat(profile.withoutCounts().size(), "withoutCounts").isEqualTo(1);
				requireThat(profile.bindings(), "bindings").isEmpty();
			}
		}
	}

	/**
	 * Verifies that the xhigh row of another harness's campaign is bound to the model and effort that the xhigh
	 * evaluator agent of that harness resolves to now, not to the evaluator profile that the campaign's contract froze.
	 */
	@Test
	public void peerXhighRowFollowsItsCurrentAgent() throws Exception
	{
		// Requirement: R-L32
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			// A cancelled campaign is not run, so status reports it although its recorded evaluator settings no longer
			// match the agents that the other harness resolves now
			Project project = project(scope, Harness.CLAUDE, ContractFixtures.contract(), Lifecycle.CANCELLED);
			TrialProfile peerXhigh = new AssertionEvaluatorTierResolution(AssertionEvaluatorTiers.XHIGH_AGENT,
				"codex-xhigh", "xhigh").profile();
			try (TestOptimizerCommandScope<FakeSessionPort> command = project.scope(Harness.CLAUDE))
			{
				CampaignStore store = OptimizerCommandScopeSecrets.getOptimizerCommandScopeAccess().store(command);
				Campaign campaign = store.load(project.campaign()).orElseThrow();
				TrialProfile frozen = campaign.contract().evaluator().profile();
				requireThat(frozen, "frozen").isNotEqualTo(peerXhigh);
				store.appendSessionUsage(project.campaign(), new SessionUsageRecord(Harness.CLAUDE,
					OptimizationStage.PROMPT_CERTIFICATION, "evaluator", null, "session-1", frozen.model(), frozen.effort(),
					null));
				store.appendSessionUsage(project.campaign(), new SessionUsageRecord(Harness.CLAUDE,
					OptimizationStage.PROMPT_CERTIFICATION, "evaluator", null, "session-2", peerXhigh.model(),
					peerXhigh.effort(), null));
			}
			try (TestOptimizerCommandScope<FakeSessionPort> command = project.scope(Harness.CODEX))
			{
				command.usePeerArtifact(project.root().resolve("installed-peer"));
				command.launchProcesses(builder ->
				{
					List<String> args = builder.command().subList(1, builder.command().size());
					requireThat(args.getFirst(), "command").isEqualTo("--resolve-profile");
					return peerProfile(args.get(args.indexOf("--agent") + 1));
				});

				TokenUsageProfile profile = new OptimizerCore(command).status(project.campaign()).status().tokenUsage();

				requireThat(profile.bindings(), "bindings").isEqualTo(Map.of(Harness.CLAUDE, peerXhigh));
				requireThat(profile.xhigh(Harness.CLAUDE).started(), "started").isEqualTo(2);
				requireThat(profile.xhigh(Harness.CLAUDE).xhigh(), "xhigh").isEqualTo(1);
			}
		}
	}

	/**
	 * Verifies that the xhigh row of the token usage profile is bound to the harness's xhigh assertion evaluator
	 * agent's resolution, not to the evaluator profile that the campaign's contract froze, and that a campaign that waits
	 * for its first confirmed contract has the row too.
	 *
	 * @param confirmed whether the campaign has a confirmed contract
	 */
	@Test(dataProvider = "confirmations")
	public void xhighRowFollowsTheXhighAgent(boolean confirmed) throws Exception
	{
		// Requirement: R-L32
		AssertionEvaluatorTierResolution xhigh =
			new AssertionEvaluatorTierResolution("assertion-evaluator-xhigh", "xhigh-model", "xhigh");
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			// A cancelled campaign is not run, so status reports it although its recorded evaluator settings no longer
			// match the agent that the harness resolves now
			Contract contract = null;
			if (confirmed)
				contract = ContractFixtures.contract();
			Project project = project(scope, Harness.CLAUDE, contract, Lifecycle.CANCELLED);
			try (TestOptimizerCommandScope<FakeSessionPort> command = project.scope(Harness.CLAUDE))
			{
				CampaignStore store = OptimizerCommandScopeSecrets.getOptimizerCommandScopeAccess().store(command);
				store.appendSessionUsage(project.campaign(), new SessionUsageRecord(Harness.CLAUDE,
					OptimizationStage.PROMPT_CERTIFICATION, "evaluator", null, "session-1", xhigh.model(), xhigh.effort(), null));
				store.appendSessionUsage(project.campaign(), new SessionUsageRecord(Harness.CLAUDE,
					OptimizationStage.PROMPT_CERTIFICATION, "evaluator", null, "session-2", "other-model", "other-effort", null));
				command.evaluatorTiers().define(xhigh);

				TokenUsageProfile profile = new OptimizerCore(command).status(project.campaign()).status().tokenUsage();

				requireThat(profile, "profile").isNotNull();
				requireThat(profile.bindings(), "bindings").isEqualTo(Map.of(Harness.CLAUDE, xhigh.profile()));
				requireThat(profile.xhigh(Harness.CLAUDE).started(), "started").isEqualTo(2);
				requireThat(profile.xhigh(Harness.CLAUDE).xhigh(), "xhigh").isEqualTo(1);
			}
		}
	}

	/**
	 * Verifies that a campaign whose confirmed contract records no evaluator setting is not run: {@code start}, the
	 * resume command and {@code status}, by identifier, by target and from the other harness, each refuse with a message
	 * that names the assertions that have no valid evaluator setting, says that evaluator selection has not run for
	 * them and names the choices that CAT offers, and no session starts.
	 */
	@Test
	public void refusesContractWithoutEvaluatorSettings() throws Exception
	{
		// Requirement: R-L25
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Project project = legacyProject(scope, Harness.CLAUDE);
			try (TestOptimizerCommandScope<FakeSessionPort> command = project.scope(Harness.CLAUDE))
			{
				OptimizerCore core = new OptimizerCore(command);
				String id = project.campaign();
				List<ThrowingCall> calls = List.of(
					() -> core.start(project.target()),
					() -> core.continueCampaign(id),
					() -> core.status(id),
					() -> core.status(project.target().toString()));
				for (ThrowingCall call : calls)
					requireRefusal(call, id);
				requireThat(command.sessions().sessions(), "sessions").isEmpty();
			}
			try (TestOptimizerCommandScope<FakeSessionPort> command = project.scope(Harness.CODEX))
			{
				OptimizerCore core = new OptimizerCore(command);
				requireRefusal(() -> core.status(project.campaign()), project.campaign());
				requireThat(command.sessions().sessions(), "sessions").isEmpty();
			}
		}
	}

	/**
	 * The evaluated assertion of a confirmed campaign that has no valid evaluator setting.
	 *
	 * @return the name of what is wrong with the setting, and the cause that the message gives
	 */
	@DataProvider
	public Object[][] unusableSettings()
	{
		return new Object[][]
		{
			{"missing", "no evaluator setting is recorded for it, so evaluator selection has not run for it"},
			{"changed", "the setting is stale, because assertion-evaluator-xhigh now resolves to other-model at high " +
				"effort, not "},
			{"gone", "the setting is stale, because assertion-evaluator-xhigh no longer exists in claude, so " +
				"evaluator selection must run again for it"}
		};
	}

	/**
	 * Verifies that a confirmed campaign that has an evaluated assertion whose evaluator setting is missing or stale
	 * is not run: {@code start}, the resume command and {@code status}, by identifier and by target, each refuse with
	 * a message that names the assertion, its harness and the cause, and that gives the choices that CAT offers, and
	 * no session starts. A campaign owned by another harness that cannot resolve the agents is not judged stale.
	 *
	 * @param kind what is wrong with the assertion's setting
	 * @param cause what the message says about it
	 */
	@Test(dataProvider = "unusableSettings")
	public void refusesCampaignWithUnusableSetting(String kind, String cause) throws Exception
	{
		// Requirement: R-L32
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Contract recorded = Builder.withXhighSettings(ContractFixtures.contract(), Set.of(Harness.CLAUDE));
			PromptTest test = recorded.tests().getFirst();
			String assertion = test.evaluatedAssertions().getFirst().id();
			Contract contract = recorded;
			if (kind.equals("missing"))
			{
				contract = ContractFixtures.withEvaluatorSettings(recorded,
					recorded.evaluatorSettings().subList(1, recorded.evaluatorSettings().size()));
			}
			Project project = project(scope, Harness.CLAUDE, contract);
			try (TestOptimizerCommandScope<FakeSessionPort> command = project.scope(Harness.CLAUDE))
			{
				if (kind.equals("changed"))
					command.evaluatorTiers().define(new AssertionEvaluatorTierResolution(
						AssertionEvaluatorTiers.XHIGH_AGENT, "other-model", "high"));
				else if (kind.equals("gone"))
					command.evaluatorTiers().remove(AssertionEvaluatorTiers.XHIGH_AGENT);
				OptimizerCore core = new OptimizerCore(command);
				String id = project.campaign();
				List<ThrowingCall> calls = List.of(
					() -> core.start(project.target()),
					() -> core.continueCampaign(id),
					() -> core.status(id),
					() -> core.status(project.target().toString()));
				for (ThrowingCall call : calls)
				{
					CommandRefusedException refusal = expectThrows(CommandRefusedException.class, call::run);
					requireThat(refusal.getMessage(), kind + "-message").contains(id).
						contains(test.id() + " / " + assertion + " in claude: ").contains(cause).
						contains("`request-changes " + id + " <feedback>`").contains("`stop " + id + "`");
				}
				requireThat(command.sessions().sessions(), "sessions").isEmpty();
			}
			try (TestOptimizerCommandScope<FakeSessionPort> command = project.scope(Harness.CODEX))
			{
				OptimizerCore core = new OptimizerCore(command);
				if (kind.equals("missing"))
				{
					CommandRefusedException refusal =
						expectThrows(CommandRefusedException.class, () -> core.status(project.campaign()));
					requireThat(refusal.getMessage(), "peerMessage").contains(cause);
				}
				else
				{
					// The peer harness has no installed artifact, so its agents cannot be compared with the recorded ones
					requireThat(core.status(project.campaign()).status().campaignId(), "peerCampaign").
						isEqualTo(project.campaign());
				}
				requireThat(command.sessions().sessions(), "peerSessions").isEmpty();
			}
		}
	}

	/**
	 * Returns the decisions that would run the slice runner for a campaign whose confirmed contract records no evaluator
	 * setting.
	 *
	 * @return the decision's name, the campaign's lifecycle, what it waits for, the test revisions that it requested,
	 *   the choice and whether the command runs in background mode
	 */
	@DataProvider
	public Object[][] decisionsThatRunLegacyCampaign()
	{
		PendingDecision checksPaused = new PendingDecision.LintPaused(PendingDecision.LintPaused.Kind.CHECKS,
			"The checks paused.", "");
		PendingDecision lintStalled = new PendingDecision.LintPaused(PendingDecision.LintPaused.Kind.STALLED,
			"Lint made no progress.", "");
		PendingDecision checkFailed = new PendingDecision.AssertionCheckFailure("The check failed.", "");
		PendingDecision pilotFailed = new PendingDecision.PilotFailure("A pilot trial failed.");
		TestRevisions revision = new TestRevisions(List.of(new TestRevisionRequest("formatting",
			TestRevisionRequest.Trigger.REVIEW_CHECKPOINT, List.of(), Map.of())), List.of(), List.of());
		return new Object[][]
		{
			{"background-resume", Lifecycle.CANCELLED, null, TestRevisions.NONE, Choice.RESUME, true},
			{"retry-lint", Lifecycle.ACTIVE, checksPaused, TestRevisions.NONE, Choice.RETRY, false},
			{"background-retry-lint", Lifecycle.ACTIVE, checksPaused, TestRevisions.NONE, Choice.RETRY, true},
			{"more-lint-rounds", Lifecycle.ACTIVE, lintStalled, TestRevisions.NONE, Choice.MORE_ROUNDS, false},
			{"retry-assertion-checks", Lifecycle.ACTIVE, checkFailed, revision, Choice.RETRY, false},
			{"background-retry-pilot", Lifecycle.ACTIVE, pilotFailed, TestRevisions.NONE, Choice.RETRY, true}
		};
	}

	/**
	 * Returns each decision of {@link #decisionsThatRunLegacyCampaign()} for a contract that records no setting at all
	 * and for a contract that records no setting for one evaluated assertion only.
	 *
	 * @return the decision's name, the campaign's lifecycle, what it waits for, the test revisions that it requested,
	 *   the choice, whether the command runs in background mode and whether the contract lacks one setting only
	 */
	@DataProvider
	public Object[][] decisionsThatRunCampaignWithoutSetting()
	{
		List<Object[]> rows = new ArrayList<>();
		for (Object[] row : decisionsThatRunLegacyCampaign())
		{
			for (boolean oneMissing : List.of(false, true))
			{
				Object[] extended = Arrays.copyOf(row, row.length + 1);
				String variant = "-none-recorded";
				if (oneMissing)
					variant = "-one-missing";
				extended[0] = row[0] + variant;
				extended[row.length] = oneMissing;
				rows.add(extended);
			}
		}
		return rows.toArray(new Object[0][]);
	}

	/**
	 * Verifies that a decision that would run the slice runner for a campaign whose confirmed contract records no
	 * evaluator setting is refused before it records the choice, with the message that names the choices that CAT
	 * offers, that nothing is recorded or reset, and that no session starts.
	 *
	 * @param name the decision's name, which labels each check
	 * @param lifecycle the campaign's lifecycle
	 * @param pending what the campaign waits for, or {@code null}
	 * @param revisions the test revisions that the campaign requested
	 * @param choice the choice
	 * @param background whether the command runs in background mode
	 * @param oneMissing {@code true} if the contract records a setting for every evaluated assertion but one,
	 *   {@code false} if it records none
	 * @throws Exception if the repository cannot be written
	 */
	@Test(dataProvider = "decisionsThatRunCampaignWithoutSetting")
	public void decisionRefusesNoSettingsContract(String name, Lifecycle lifecycle, PendingDecision pending,
		TestRevisions revisions, Choice choice, boolean background, boolean oneMissing) throws Exception
	{
		// Requirement: R-L25
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation());
			String id = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();
			Builder builder = new Builder().withoutEvaluatorSettings().
				header(repository.load(id).header().withLifecycle(lifecycle)).confirmed();
			if (oneMissing)
			{
				List<AssertionEvaluatorSetting> recorded =
					Builder.withXhighSettings(ContractFixtures.contract(), Set.of(Harness.CLAUDE)).evaluatorSettings();
				builder = builder.confirmed(ContractFixtures.withEvaluatorSettings(ContractFixtures.contract(),
					recorded.subList(1, recorded.size())), 1);
			}
			if (pending != null)
				builder = builder.pending(pending);
			OptimizerCommandScopeSecrets.getOptimizerCommandScopeAccess().store(repository.scope()).
				replaceSnapshot(builder.testRevisions(revisions).build());
			if (pending instanceof PendingDecision.PilotFailure)
				pausePilot(repository.directory(id).resolve("held_out/pilot.json"));
			int requests = repository.sessions().requests().size();
			Map<String, String> before = contents(repository.root());
			OptimizerCore core = repository.core();
			ThrowingCall decide = () -> core.decide(id, choice, 0, 0);
			if (background)
				decide = () -> core.background(() -> core.decide(id, choice, 0, 0));

			requireRefusal(decide, id);

			Map<String, String> after = new TreeMap<>(contents(repository.root()));
			// A background command records that its driver ended, with the refusal as the reason
			after.keySet().removeIf(path -> path.endsWith("background-ended.json"));
			requireThat(repository.sessions().requests().size(), name + "-requests").isEqualTo(requests);
			requireThat(after, name + "-contents").isEqualTo(before);
		}
	}

	/**
	 * Marks the first test's guard pilot in a stored pilot file as paused, as it is when a pilot trial ended without an
	 * outcome too often, so that a retry changes the file.
	 *
	 * @param file the pilot file
	 * @throws IOException if the file cannot be read or written
	 */
	private static void pausePilot(Path file) throws IOException
	{
		ObjectNode stored = (ObjectNode) JSON.readTree(Files.readString(file));
		ObjectNode first = (ObjectNode) stored.path("tests").get(0);
		first.put("paused", true);
		first.put("stop_reason", "A pilot trial failed.");
		Files.writeString(file, stored.toString());
	}

	/**
	 * Verifies that a campaign whose contract records an evaluator setting for each evaluated assertion is not refused.
	 */
	@Test
	public void reportsContractWithEvaluatorSettings() throws Exception
	{
		// Requirement: R-L25
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Project project = project(scope, Harness.CLAUDE);
			try (TestOptimizerCommandScope<FakeSessionPort> command = project.scope(Harness.CLAUDE))
			{
				CommandResult result = new OptimizerCore(command).status(project.campaign());

				requireThat(result.status().campaignId(), "campaignId").isEqualTo(project.campaign());
			}
		}
	}

	/**
	 * Verifies that a call is refused with the message that names the assertions without a valid evaluator setting and
	 * the choices that CAT offers.
	 *
	 * @param call the call
	 * @param id the campaign's identifier
	 */
	private static void requireRefusal(ThrowingCall call, String id)
	{
		CommandRefusedException refusal = expectThrows(CommandRefusedException.class, call::run);
		requireThat(refusal.getMessage(), "message").contains(id).contains("no valid evaluator setting").
			contains("evaluator selection").contains("`request-changes " + id + " <feedback>`").
			contains("`approve " + id + " <proposal ID>`").contains("`stop " + id + "`").doesNotContain("confirmed again");
	}

	/**
	 * The ways in which an evaluated assertion of a confirmed campaign has no valid evaluator setting after the
	 * campaign's evaluator selection recorded one for each assertion.
	 *
	 * @return the name of the way
	 */
	@DataProvider
	public Object[][] missingAndStale()
	{
		return new Object[][]
		{
			{"missing"},
			{"stale"}
		};
	}

	/**
	 * Starts a campaign, confirms it, and makes the evaluator setting of its first evaluated assertion unusable.
	 *
	 * @param repository the repository
	 * @param kind {@code missing} removes the setting from the contract, {@code stale} makes the recorded agent resolve
	 *   to another model
	 * @return the campaign's identifier
	 * @throws Exception if the campaign cannot start, confirm or change
	 */
	private static String confirmedWithoutValidSetting(Repository repository, String kind) throws Exception
	{
		String id = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();
		repository.core().approve(id, proposalId(repository, id), PromptCertificationScope.LATEST_VERSIONS);
		Campaign confirmed = repository.load(id);
		List<AssertionEvaluatorSetting> settings = confirmed.contract().evaluatorSettings();
		requireThat(settings, "settings").isNotEmpty();
		if (kind.equals("missing"))
		{
			Contract without = ContractFixtures.withEvaluatorSettings(confirmed.contract(),
				settings.subList(1, settings.size()));
			store(repository).replaceSnapshot(withContract(confirmed, without));
			// A contract that never had the setting has no record of an evaluator selection for the assertion either
			selections(repository, id).write(List.of());
		}
		else
		{
			AssertionEvaluatorTierResolution recorded = settings.getFirst().resolution();
			String changed = "changed-" + recorded.model();
			repository.scope().evaluatorTiers().define(
				new AssertionEvaluatorTierResolution(recorded.agent(), changed, recorded.effort()));
		}
		return id;
	}

	/**
	 * Returns a campaign whose current contract is another one, with everything else kept, like a campaign that was
	 * confirmed with that contract.
	 *
	 * @param campaign the campaign, which has a confirmed contract
	 * @param contract the contract
	 * @return the campaign
	 */
	private static Campaign withContract(Campaign campaign, Contract contract)
	{
		List<Lineage> lineages = new ArrayList<>(campaign.lineages());
		Lineage last = lineages.getLast();
		lineages.set(lineages.size() - 1, new Lineage(last.number(), contract, last.contractHash(), last.development(),
			last.baseline(), last.regressionSet(), last.unavailable(), last.added()));
		return new Campaign(campaign.header(), campaign.ceiling(), lineages, campaign.identity(), campaign.incumbent(),
			campaign.candidates(), campaign.promptAuthorAttempts(), campaign.development(), campaign.baseline(),
			campaign.attempts(), campaign.trials(), campaign.sequences(), campaign.evidenceRevision(),
			campaign.windows(), campaign.throttle(), campaign.pendingDecisions(), campaign.revisionRequested(),
			campaign.outcome(), campaign.delivery(), campaign.optimization(), campaign.answeredWarnings(),
			campaign.testRevisions(), campaign.plugins(), campaign.harnessPlugins());
	}

	/**
	 * Verifies that {@code request-changes} with feedback that names an open audit entry is not refused when an
	 * evaluated assertion of the confirmed campaign has no valid evaluator setting, and records nothing before it
	 * revises the contract: the feedback goes to the contract author, the audit entry stays open, no test revision is
	 * requested, and {@code approve} then records a selection for the assertion.
	 *
	 * @param kind how the setting is unusable
	 * @throws Exception if the campaign cannot start, revise or confirm
	 */
	@Test(dataProvider = "missingAndStale")
	public void auditFeedbackRevisesContract(String kind) throws Exception
	{
		// Requirement: R-L25
		EvaluatorVerdict certified = new EvaluatorVerdict("assertion-evaluator-low", "low-model", "low",
			Verdict.PASS, "It names a tone.");
		EvaluatorVerdict audit = new EvaluatorVerdict("assertion-evaluator-xhigh", "xhigh-model", "xhigh",
			Verdict.FAIL, "The tone is not the requested one.");
		AuditLog log = AuditLog.NONE.withAudit("formatting", "uses_requested_tone", Harness.CLAUDE, "trial-7",
			"A polite reply.", certified, audit);
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> derivation(_ ->
			{
			}));
			String id = confirmedWithoutValidSetting(repository, kind);
			store(repository).writeAuditLog(id, log);
			String feedback = "On `uses_requested_tone`, `trial-7` should fail: a polite reply is not the tone.";

			CommandResult revised = repository.core().requestChanges(id, feedback);

			requireThat(store(repository).readAuditLog(id).entries().getFirst().status(), kind + "-status").
				isEqualTo(AuditEntry.Status.OPEN);
			Campaign after = repository.load(id);
			requireThat(after.revisionRequested(), kind + "-contractRevision").isTrue();
			requireThat(after.testRevisions().requests(), kind + "-testRevisions").isEmpty();
			requireThat(proposalText(revised), kind + "-proposal").isNotNull();

			repository.core().approve(id, proposalId(repository, id), PromptCertificationScope.LATEST_VERSIONS);

			requireThat(repository.core().status(id).status().evaluators().settings().stream().
				allMatch(EvaluatorSettingEntry::evaluated), kind + "-evaluated").isTrue();
		}
	}

	/**
	 * Verifies that {@code request-changes}, then {@code approve}, then {@code continue} recover a confirmed campaign
	 * whose evaluator setting is missing or stale: {@code continue} and {@code status} are refused first and start no
	 * session, {@code request-changes} and {@code approve} are not refused, evaluator selection starts sessions for the
	 * assertion that has no valid setting, and {@code continue} then runs trial sessions.
	 *
	 * @param kind how the setting is unusable
	 * @throws Exception if the campaign cannot start, revise, confirm or continue
	 */
	@Test(dataProvider = "missingAndStale")
	public void requestChangesThenContinueRecovers(String kind) throws Exception
	{
		// Requirement: R-L25
		// Requirement: R-L32
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> derivation(output -> output.putArray("scope_conditions")));
			String id = confirmedWithoutValidSetting(repository, kind);
			OptimizerCore core = repository.core();
			int before = repository.sessions().requests().size();

			requireRefusal(() -> core.continueCampaign(id), id);
			requireRefusal(() -> core.status(id), id);

			requireThat(repository.sessions().requests().size(), kind + "-refusedRequests").isEqualTo(before);
			CommandResult revised = core.requestChanges(id, "Say more.");
			List<SessionRequest> selecting = repository.sessions().requests().subList(before,
				repository.sessions().requests().size());
			requireThat(selecting.stream().anyMatch(request -> request.role() == SessionRole.EVALUATOR_TRIALS_AUTHOR ||
				request.role() == SessionRole.EVALUATOR &&
				EvaluatorSelectionScript.decidesTrial(request.turns().getFirst())), kind + "-selection").isTrue();
			requireThat(proposalText(revised), kind + "-proposal").contains("Evaluator selection");

			core.approve(id, proposalId(repository, id), PromptCertificationScope.LATEST_VERSIONS);

			requireThat(core.status(id).status().evaluators().settings().stream().
				allMatch(EvaluatorSettingEntry::evaluated), kind + "-evaluated").isTrue();
			int beforeContinue = repository.sessions().requests().size();
			// Each session takes a minute, so that the slice's budget runs out after a few trials
			repository.sessions().sessionDuration(Duration.ofMinutes(1));

			core.continueCampaign(id);

			List<SessionRequest> continued = repository.sessions().requests().subList(beforeContinue,
				repository.sessions().requests().size());
			requireThat(continued.stream().map(SessionRequest::role).toList(), kind + "-continuedRoles").
				contains(SessionRole.TRIAL);
		}
	}

	/**
	 * Verifies that {@code stop}, and the {@code stop} choice of {@code decide}, are not refused when an evaluated
	 * assertion of the confirmed campaign has no valid evaluator setting.
	 *
	 * @param kind how the setting is unusable
	 * @throws Exception if the campaign cannot start, confirm or stop
	 */
	@Test(dataProvider = "missingAndStale")
	public void stopIsNotRefusedWithoutValidSetting(String kind) throws Exception
	{
		// Requirement: R-L25
		for (boolean viaDecide : List.of(false, true))
		{
			try (TemporaryDirectories scope = new TemporaryDirectories())
			{
				Repository repository = repository(scope, _ -> derivation(_ ->
				{
				}));
				String id = confirmedWithoutValidSetting(repository, kind);
				int before = repository.sessions().requests().size();

				if (viaDecide)
					repository.core().decide(id, Choice.STOP, 0, 0);
				else
					repository.core().stop(id);

				requireThat(repository.load(id).lifecycle(), kind + "-" + viaDecide + "-lifecycle").
					isNotEqualTo(Lifecycle.ACTIVE);
				requireThat(repository.sessions().requests().size(), kind + "-" + viaDecide + "-requests").
					isEqualTo(before);
			}
		}
	}

	/**
	 * The campaigns that no command runs and whose assertions have no valid evaluator setting.
	 *
	 * @return the campaign's name, its lifecycle and whether it waits for a revised contract
	 */
	@DataProvider
	public Object[][] campaignsThatDoNotRun()
	{
		return new Object[][]
		{
			{"waiting-for-revised-contract", Lifecycle.ACTIVE, true},
			{"cancelled", Lifecycle.CANCELLED, false},
			{"closed", Lifecycle.CLOSED, false},
			{"finished", Lifecycle.FINISHED, false}
		};
	}

	/**
	 * Verifies that the status of a campaign that waits for a revised contract, and of a campaign that is cancelled,
	 * closed or finished, is not refused although its confirmed contract records no setting for an evaluated assertion,
	 * and lists the assertion as not evaluated.
	 *
	 * @param name the campaign's name, which labels each check
	 * @param lifecycle the campaign's lifecycle
	 * @param revisionRequested whether the campaign waits for a revised contract
	 * @throws Exception if the project cannot be written
	 */
	@Test(dataProvider = "campaignsThatDoNotRun")
	public void statusOfIdleCampaignIsNotRefused(String name, Lifecycle lifecycle,
		boolean revisionRequested) throws Exception
	{
		// Requirement: R-L25
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Contract recorded = Builder.withXhighSettings(ContractFixtures.contract(), Set.of(Harness.CLAUDE));
			Contract contract = ContractFixtures.withEvaluatorSettings(recorded,
				recorded.evaluatorSettings().subList(1, recorded.evaluatorSettings().size()));
			Project project = project(scope, Harness.CLAUDE, contract, lifecycle, builder ->
			{
				if (revisionRequested)
					return builder.revisionRequested();
				return builder;
			});
			try (TestOptimizerCommandScope<FakeSessionPort> command = project.scope(Harness.CLAUDE))
			{
				for (String subject : List.of(project.campaign(), project.target().toString()))
				{
					CommandResult result = new OptimizerCore(command).status(subject);

					requireThat(result.status().campaignId(), name + "-" + subject).isEqualTo(project.campaign());
					requireThat(result.status().evaluators().settings().stream().filter(entry -> !entry.evaluated()).
						count(), name + "-" + subject + "-notEvaluated").isEqualTo(1L);
				}
				requireThat(command.sessions().sessions(), name + "-sessions").isEmpty();
			}
		}
	}

	/**
	 * Verifies that a new campaign is not refused, runs evaluator selection for each of its evaluated assertions when
	 * it starts, and records a valid setting for each when it is confirmed.
	 *
	 * @throws Exception if the campaign cannot start or confirm
	 */
	@Test
	public void newCampaignSelectsEvaluatorsAndConfirms() throws Exception
	{
		// Requirement: R-L25
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> derivation(_ ->
			{
			}));
			// This test is about the selection step itself, so the start must run it, not find it recorded
			repository.recordedSelection().set(false);

			String id = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();

			requireThat(repository.sessions().roles(), "startRoles").contains(SessionRole.EVALUATOR_TRIALS_AUTHOR);
			repository.core().approve(id, proposalId(repository, id), PromptCertificationScope.LATEST_VERSIONS);
			Campaign confirmed = repository.load(id);
			for (PromptTest test : confirmed.contract().tests())
			{
				for (Assertion assertion : test.evaluatedAssertions())
				{
					requireThat(confirmed.contract().evaluatorSetting(Harness.CLAUDE, test.id(), assertion.id()).
						isPresent(), test.id() + "/" + assertion.id() + "-setting").isTrue();
				}
			}
			requireThat(repository.core().status(id).status().evaluators().settings().stream().
				allMatch(EvaluatorSettingEntry::evaluated), "evaluated").isTrue();
		}
	}

	/**
	 * Returns the contract author outputs whose recorded evaluator selections the fixture supplies.
	 *
	 * @return the rows, each a description, the resource that holds the recorded selections, and the output
	 */
	@DataProvider
	public Object[][] recordedSelections()
	{
		return new Object[][]
		{
			{"threeTests", RecordedEvaluatorSelections.THREE_TESTS, derivation(_ ->
			{
			})},
			{"oneTest", RecordedEvaluatorSelections.ONE_TEST, singleTestDerivation()}
		};
	}

	/**
	 * Verifies that the evaluator selections that the fixture records for a contract author output are what the real
	 * selection step records when a campaign starts on that output, run through the fake harness. A change to the
	 * output, to the selection or to its file format that alters what is recorded fails this test, which shows the
	 * file to record again, instead of leaving the fixture's recorded selections stale.
	 *
	 * @param description what the output holds
	 * @param resource    the resource that holds the recorded selections
	 * @param author      the contract author's output
	 * @throws Exception if the campaign cannot start or the selections cannot be read
	 */
	@Test(dataProvider = "recordedSelections")
	public void recordedSelectionIsWhatSelectionProduces(String description, String resource, String author)
		throws Exception
	{
		// Requirement: R-I195
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> author);
			repository.recordedSelection().set(false);

			String id = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();

			requireThat(repository.sessions().roles(), description + "-roles").
				contains(SessionRole.EVALUATOR_TRIALS_AUTHOR);
			List<RecordedSelection> produced = selections(repository, id).read();
			String producedFile = Files.readString(FileCampaignStore.heldOutDirectory(repository.directory(id)).
				resolve(SelectionFile.NAME));
			requireThat(produced, description + "-produced").
				withContext(producedFile, "replaceTheResourceWithThisFile").isNotEmpty().
				isEqualTo(RecordedEvaluatorSelections.read(resource, JSON, scope));
		}
	}

	/**
	 * Verifies that a campaign that starts on a contract author output with recorded evaluator selections finds each
	 * assertion's selection valid: the start runs no session of evaluator selection, keeps the recorded selections as
	 * they are, and confirmation records the evaluator that each one certified.
	 *
	 * @param description what the output holds
	 * @param resource    the resource that holds the recorded selections
	 * @param author      the contract author's output
	 * @throws Exception if the campaign cannot start or confirm
	 */
	@Test(dataProvider = "recordedSelections")
	public void recordedSelectionRunsNoSelectionSession(String description, String resource, String author)
		throws Exception
	{
		// Requirement: R-I195
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> author);

			String id = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();

			requireThat(repository.sessions().requests().stream().filter(OptimizerCoreTest::isSelectionSession).count(),
				description + "-selectionSessions").isEqualTo(0L);
			List<RecordedSelection> recorded = RecordedEvaluatorSelections.read(resource, JSON, scope);
			requireThat(selections(repository, id).read(), description + "-kept").isNotEmpty().isEqualTo(recorded);
			repository.core().approve(id, proposalId(repository, id), PromptCertificationScope.LATEST_VERSIONS);
			Contract confirmed = repository.load(id).contract();
			for (RecordedSelection selection : recorded)
			{
				requireThat(confirmed.evaluatorSetting(selection.harness(), selection.testId(), selection.assertionId()).
					orElseThrow().resolution(), description + "-" + selection.assertionId() + "-evaluator").
					isEqualTo(selection.resolution());
			}
		}
	}

	/**
	 * Indicates whether a session belongs to evaluator selection: the contract author's sessions that write the
	 * assertion tuning and certification trials, the altered texts and the rewrites, and the assertion evaluators that
	 * decide those trials.
	 *
	 * @param request the session's request
	 * @return {@code true} for a session of evaluator selection
	 */
	private static boolean isSelectionSession(SessionRequest request)
	{
		return switch (request.role())
		{
			case ALTERED_TEXT_AUTHOR, ASSERTION_REWRITER, EVALUATOR_REFUSAL_ANALYST -> true;
			case EVALUATOR_TRIALS_AUTHOR -> request.turns().getFirst().contains("### Assertion");
			case EVALUATOR -> EvaluatorSelectionScript.decidesTrial(request.turns().getFirst());
			default -> false;
		};
	}

	/**
	 * Verifies that the status of a campaign that another session started, with a missing or stale evaluator setting,
	 * is refused with the message that names the owning session and the command that resumes it, and says that the
	 * choices that the message offers can only be run there.
	 *
	 * @param kind what is wrong with the assertion's setting
	 * @param cause what the message says about it
	 * @throws Exception if the project cannot be written
	 */
	@Test(dataProvider = "unusableSettings")
	public void otherSessionRefusalNamesTheOwningSession(String kind, String cause) throws Exception
	{
		// Requirement: R-L25
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Contract recorded = Builder.withXhighSettings(ContractFixtures.contract(), Set.of(Harness.CLAUDE));
			Contract contract = recorded;
			if (kind.equals("missing"))
			{
				contract = ContractFixtures.withEvaluatorSettings(recorded,
					recorded.evaluatorSettings().subList(1, recorded.evaluatorSettings().size()));
			}
			Project project = project(scope, Harness.CLAUDE, contract);
			try (TestOptimizerCommandScope<FakeSessionPort> command = TestOptimizerCommandScope.of(Harness.CLAUDE,
				OTHER_SESSION, project.root()))
			{
				OptimizerCommandScopeSecrets.getOptimizerCommandScopeAccess().sessionDirectory(command);
				if (kind.equals("changed"))
					command.evaluatorTiers().define(new AssertionEvaluatorTierResolution(
						AssertionEvaluatorTiers.XHIGH_AGENT, "other-model", "high"));
				else if (kind.equals("gone"))
					command.evaluatorTiers().remove(AssertionEvaluatorTiers.XHIGH_AGENT);
				OptimizerCore core = new OptimizerCore(command);
				for (String subject : List.of(project.campaign(), "CLAUDE.md"))
				{
					String message = refusal(() -> core.status(subject));

					requireThat(message, kind + "-" + subject).contains(project.campaign()).contains(cause).
						contains("claude session " + TestOptimizerCommandScope.SESSION_ID).
						contains("Resume that session with `claude --resume " + TestOptimizerCommandScope.SESSION_ID +
							"`").contains("`request-changes " + project.campaign() + " <feedback>`").
						contains("`stop " + project.campaign() + "`");
				}
				requireThat(command.sessions().sessions(), kind + "-sessions").isEmpty();
			}
		}
	}

	/**
	 * Verifies that the status of a campaign that the other harness started, with a missing evaluator setting, is
	 * refused with the message that names the harness that started it and says that it can only be resumed there.
	 *
	 * @throws Exception if the project cannot be written
	 */
	@Test
	public void otherHarnessRefusalNamesTheOwningHarness() throws Exception
	{
		// Requirement: R-L25
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Contract recorded = Builder.withXhighSettings(ContractFixtures.contract(), Set.of(Harness.CLAUDE));
			Contract contract = ContractFixtures.withEvaluatorSettings(recorded,
				recorded.evaluatorSettings().subList(1, recorded.evaluatorSettings().size()));
			Project project = project(scope, Harness.CLAUDE, contract);
			try (TestOptimizerCommandScope<FakeSessionPort> command = project.scope(Harness.CODEX))
			{
				String message = refusal(() -> new OptimizerCore(command).status(project.campaign()));

				requireThat(message, "message").contains(project.campaign()).contains("no valid evaluator setting").
					contains("was started by claude and can only be resumed there").
					contains("`request-changes " + project.campaign() + " <feedback>`").
					contains("`stop " + project.campaign() + "`");
				requireThat(command.sessions().sessions(), "sessions").isEmpty();
			}
		}
	}

	/**
	 * Verifies that the status shows an assertion of a contract that records no evaluator setting as not evaluated, with
	 * no agent, model or effort, shows an evaluator setting as stale when its agent resolves to another model or effort
	 * or no longer exists.
	 */
	@Test
	public void statusShowsStaleness() throws Exception
	{
		// Requirement: R-L32
		AssertionEvaluatorTierResolution xhigh =
			new AssertionEvaluatorTierResolution(AssertionEvaluatorTiers.XHIGH_AGENT, "xhigh-model", "max");
		AssertionEvaluatorTierResolution low =
			new AssertionEvaluatorTierResolution("assertion-evaluator-low", "low-model", "low");
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Contract base = ContractFixtures.contract();
			PromptTest test = base.tests().getFirst();
			String assertion = test.evaluatedAssertions().getFirst().id();
			Contract partial = ContractFixtures.withEvaluatorSettings(base,
				List.of(new AssertionEvaluatorSetting(Harness.CLAUDE, test.id(), assertion, low, null)));
			// A campaign that is not active is not run, so its status lists the assertions without a valid setting
			Project partialProject = project(scope, Harness.CLAUDE, partial, Lifecycle.CANCELLED);
			Project xhighProject = project(scope, Harness.CLAUDE);
			try (TestOptimizerCommandScope<FakeSessionPort> command = partialProject.scope(Harness.CLAUDE))
			{
				command.evaluatorTiers().define(xhigh).define(low);

				List<EvaluatorSettingEntry> settings = new OptimizerCore(command).
					status(partialProject.campaign()).status().evaluators().settings();

				requireThat(settings.getFirst().agent(), "recordedAgent").isEqualTo(low.agent());
				EvaluatorSettingEntry missing = settings.stream().filter(entry -> entry.agent() == null).
					findFirst().orElseThrow();
				requireThat(missing.model(), "missingModel").isNull();
				requireThat(missing.stale(), "missingStale").isNull();
				requireThat(missing.statement(), "missingStatement").contains("not evaluated");

				command.evaluatorTiers().define(
					new AssertionEvaluatorTierResolution(low.agent(), "low-model-2", low.effort()));

				EvaluatorSettingEntry changed = new OptimizerCore(command).status(partialProject.campaign()).status().
					evaluators().settings().stream().filter(entry -> entry.stale() != null).
					findFirst().orElseThrow();

				requireThat(changed.agent(), "changedAgent").isNull();
				requireThat(changed.stale(), "changedStale").isEqualTo(
					"assertion-evaluator-low now resolves to low-model-2 at low effort, not low-model at low effort");

				command.evaluatorTiers().remove(low.agent());

				EvaluatorSettingEntry gone = new OptimizerCore(command).status(partialProject.campaign()).status().
					evaluators().settings().stream().filter(entry -> entry.stale() != null).
					findFirst().orElseThrow();

				requireThat(gone.stale(), "goneStale").isEqualTo("assertion-evaluator-low no longer exists in claude");
			}
			// An xhigh setting says what evaluator selection recorded
			try (TestOptimizerCommandScope<FakeSessionPort> command = xhighProject.scope(Harness.CLAUDE))
			{
				EvaluatorSettingEntry recorded = new OptimizerCore(command).status(xhighProject.campaign()).status().
					evaluators().settings().getFirst();

				requireThat(recorded.statement(), "recorded").contains("no_cheaper_tier_passed");
			}
		}
	}

	/**
	 * Verifies that the status of a campaign reports, from the tier mapping that CAT bundles for the campaign's harness
	 * and the sessions that the campaign recorded, the tiers that no problem type maps to.
	 */
	@Test
	public void statusReportsTheTierMergeCandidates() throws Exception
	{
		// Requirement: R-E29
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Project project = project(scope, Harness.CLAUDE, true);
			try (TestOptimizerCommandScope<FakeSessionPort> command = project.scope(Harness.CLAUDE))
			{
				Map<TierProblemType, AgentTier> bundled = new EnumMap<>(TierProblemType.class);
				for (TierProblemType problemType : TierProblemType.of(RoleAgent.ASSERTION_LINTER))
					bundled.put(problemType, AgentTier.LOW);
				command.bundledTiers(bundled);
				CampaignStore store = OptimizerCommandScopeSecrets.getOptimizerCommandScopeAccess().store(command);
				store.appendSessionUsage(project.campaign(), new SessionUsageRecord(Harness.CLAUDE,
					OptimizationStage.LINT, "assertion linter", RoleAgent.ASSERTION_LINTER.agentName(AgentTier.MEDIUM),
					"session-1", "model", "effort", new TokenUsage(2000, 300, 0, 0)));

				TierMergeReport report = new OptimizerCore(command).status(project.campaign()).status().tokenUsage().
					tierMerge();

				requireThat(report.candidates().stream().map(TierMergeReport.Candidate::tier).toList(), "tiers").
					isEqualTo(List.of(AgentTier.MEDIUM, AgentTier.HIGH));
				requireThat(report.candidates().getFirst().counted(), "counted").isEqualTo(1);
			}
		}
	}

	/**
	 * Returns whether a campaign has a confirmed contract.
	 *
	 * @return the cases
	 */
	@DataProvider
	public Object[][] confirmations()
	{
		return new Object[][]
			{
				{true},
				{false}
			};
	}

	/**
	 * Verifies that a session working in a copy of the project that a campaign started in, at another path, may report
	 * the campaign by its identifier although the campaign's snapshot recorded the original project.
	 */
	@Test
	public void statusWorksInCopyOfCampaignsProject() throws Exception
	{
		// Requirement: R-L1
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation());
			String id = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();
			Path copy = scope.add(Files.createTempDirectory("optimizer-copy")).toRealPath();
			copyProject(repository.root(), copy);
			try (TestOptimizerCommandScope<FakeSessionPort> command = TestOptimizerCommandScope.of(Harness.CLAUDE,
				OTHER_SESSION, copy))
			{
				OptimizerCommandScopeSecrets.getOptimizerCommandScopeAccess().sessionDirectory(command);
				CommandResult result = new OptimizerCore(command).status(id);
				requireThat(result.status().campaignId(), "campaignId").isEqualTo(id);
				requireThat(String.join("\n", result.notices()), "notices").
					contains(TestOptimizerCommandScope.SESSION_ID);
			}
		}
	}

	/**
	 * Verifies that a campaign whose project is copied to another directory continues in the copy: {@code start} for
	 * its target resumes it, {@code status} finds it by its target, its header names the copy, and its delivery writes
	 * the copy's files, while the original project stays exactly as it was.
	 * <p>
	 * The public start and confirmation run in the original project. In the copy, the fixture seeds a certified,
	 * proven-worse attempt as {@link #retainIncumbentDeliversPromptTests()} does, and keeping the incumbent delivers its
	 * prompt tests. The commands, the copies of the project and the delivery can exceed one second during a parallel
	 * build.
	 *
	 * @throws Exception if the owned repository or store fails
	 */
	@Test
	public void campaignContinuesInCopiedProject() throws Exception
	{
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> derivation(_ ->
			{
			}));
			String id = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();
			repository.core().approve(id, proposalId(repository, id), PromptCertificationScope.LATEST_VERSIONS);
			Path copy = scope.add(Files.createTempDirectory("optimizer-copy")).toRealPath();
			copyProject(repository.root(), copy);
			Map<String, String> original = contents(repository.root());
			String target = Files.readString(copy.resolve("CLAUDE.md"), StandardCharsets.UTF_8);
			try (TestOptimizerCommandScope<FakeSessionPort> command = TestOptimizerCommandScope.of(Harness.CLAUDE,
				copy, repository.forks()))
			{
				defineCheaperTiers(command.evaluatorTiers());
				OptimizerCommandScopeSecrets.getOptimizerCommandScopeAccess().sessionDirectory(command);
				OptimizerCore core = new OptimizerCore(command);
				requireThat(core.start(Path.of("CLAUDE.md")).status().campaignId(), "resumed").isEqualTo(id);
				requireThat(core.status("CLAUDE.md").status().campaignId(), "status").isEqualTo(id);
				CampaignStore store = OptimizerCommandScopeSecrets.getOptimizerCommandScopeAccess().store(command);
				Campaign c = store.load(id).orElseThrow();
				requireThat(c.header().root(), "root").isEqualTo(copy);
				requireThat(c.header().target(), "target").isEqualTo(copy.resolve("CLAUDE.md"));

				Path directory = OptimizerCommandScopeSecrets.getOptimizerCommandScopeAccess().sessionDirectory(command).
					campaigns().resolve(id);
				ForkView fork = command.forks().open(copy, directory);
				FileCandidateOverlays snapshots = new FileCandidateOverlays(directory, fork.inventory(), command.json(),
					Yielding.fileReplacer());
				Path prompt = Path.of("CLAUDE.md");
				Overlay changed = snapshots.require(c.incumbent().snapshot()).write(prompt,
					new FileContent("Use a different answer.\n".getBytes(StandardCharsets.UTF_8)),
					((FileEntry.RegularFile) fork.inventory().entries().get(prompt)).permissions());
				snapshots.save(changed);
				fork.workspace().materialize(changed);
				Candidate candidate = new Candidate(1, changed.identity());
				MeasurementIdentity observed = c.identity().extendWith(Builder.OBSERVED);
				ComparisonBoundaries comparison = Boundaries.comparison(Boundaries.STANDARD_CAP, 250, 0, 2);
				DecisionBoundaries boundaries = Boundaries.decision(Boundaries.STANDARD_CAP, 100, 50, 5,
					List.of(comparison, comparison, comparison));
				Campaign evidence = new Builder().confirmed(c.contract(), c.lineage().number()).identity(observed).
					promptCertificationAttempt(1).candidate(candidate).boundaries(boundaries).
					cell("formatting", 100, 0).cell("plain_list", 100, 0).cell("safety", 200, 2).
					outcome(Outcome.PROMPT_CERTIFIED).build();
				Campaign waiting = new Campaign(c.header(), c.ceiling(), c.lineages(), observed, c.incumbent(),
					1, c.promptAuthorAttempts(), Development.start(candidate, c.development().series() + 1),
					c.baseline(), evidence.attempts(),
					c.trials(), c.sequences(), c.evidenceRevision(), c.windows(), c.throttle(),
					List.of(new PendingDecision.RegressionTradeOff(1)), c.revisionRequested(), Outcome.PROMPT_CERTIFIED,
					c.delivery(), c.optimization(), c.answeredWarnings(), c.testRevisions(), c.plugins());
				store.replaceSnapshot(waiting);

				CommandResult result = core.decide(id, Choice.RETAIN_INCUMBENT, 0, 0);

				requireThat(result.delivery(), "delivery").isNotNull();
				requireThat(result.delivery().result(), "result").isInstanceOf(Delivered.class);
				requireThat(Files.readString(copy.resolve("CLAUDE.md"), StandardCharsets.UTF_8), "target").
					isEqualTo(target);
				for (PromptTest test : c.contract().tests())
				{
					Path tests = copy.resolve(".cat/tests/CLAUDE").resolve(test.id());
					requireThat(tests.resolve(PromptTestFiles.SCENARIO), "scenario").withContext(test.id(), "id").
						isRegularFile();
				}
				requireThat(Files.notExists(directory), "directoryIsAbsent").isTrue();
				requireThat(command.sessions().sessions(), "sessions").isEmpty();
			}
			requireThat(contents(repository.root()), "original").isEqualTo(original);
		}
	}

	/**
	 * Verifies that every command that runs, changes or delivers a campaign, and {@code start} for its target, refuses
	 * a session other than the one that started it, names that session and the command that resumes it, and changes
	 * nothing.
	 * <p>
	 * One directly stored campaign per harness checks all six entry points and both harness-specific resume commands.
	 * Each entry point must preserve the project files; a check of the binding helper alone would miss an entry point
	 * that skipped it. The fixture seeds the confirmed state and uses controlled session and version services.
	 */
	@Test
	public void refusesOtherSessionBeforeAnyChange() throws Exception
	{
		// Requirement: R-L1, R-L6
		for (Harness harness : Harness.values())
		{
			try (TemporaryDirectories scope = new TemporaryDirectories())
			{
				Project project = project(scope, harness);
				try (TestOptimizerCommandScope<FakeSessionPort> command = TestOptimizerCommandScope.of(harness,
					OTHER_SESSION, project.root()))
				{
					OptimizerCommandScopeSecrets.getOptimizerCommandScopeAccess().sessionDirectory(command);
					Map<String, String> before = contents(project.root());
					OptimizerCore core = new OptimizerCore(command);
					String id = project.campaign();
					List<ThrowingCall> calls = List.of(
						() -> core.continueCampaign(id),
						() -> core.approve(id, "000000000000", PromptCertificationScope.LATEST_VERSIONS),
						() -> core.requestChanges(id, "more"),
						() -> core.decide(id, Choice.STOP, 0, 0),
						() -> core.stop(id),
						() -> core.start(project.target()));
					String resume = switch (harness)
					{
						case CLAUDE -> "claude --resume ";
						case CODEX -> "codex resume ";
					};
					for (ThrowingCall call : calls)
					{
						CommandRefusedException refusal = null;
						try
						{
							call.run();
						}
						catch (CommandRefusedException e)
						{
							refusal = e;
						}
						requireThat(refusal, "refusal").isNotNull();
						requireThat(refusal.getMessage(), "message").contains(id).
							contains(resume + TestOptimizerCommandScope.SESSION_ID);
					}
					requireThat(command.sessions().sessions(), "sessions").isEmpty();
					requireThat(command.versionReads(), "versionReads").isEqualTo(0);
					requireThat(contents(project.root()), "contents").isEqualTo(before);
				}
			}
		}
	}

	/**
	 * Verifies that a campaign stored where campaigns were kept before they moved into CAT session directories is
	 * neither found nor deleted.
	 */
	@Test
	public void ignoresCampaignsOfOldLocation() throws Exception
	{
		// Requirement: R-W1
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Path root = scope.add(Files.createTempDirectory("optimizer-core")).toRealPath();
			Files.createDirectory(root.resolve(".git"));
			Path target = root.resolve("CLAUDE.md");
			Files.writeString(target, "Be brief.\n");
			Header header = new Header("campaign-1", root, target, Harness.CLAUDE, Lifecycle.ACTIVE);
			new FileCampaignStore(root.resolve(SessionDirectory.ROOT).resolve("optimizer"), JSON, Yielding.fileReplacer()).
				replaceSnapshot(new Builder().header(header).confirmed().build());
			try (TestOptimizerCommandScope<FakeSessionPort> command = TestOptimizerCommandScope.of(Harness.CLAUDE, root))
			{
				OptimizerCommandScopeSecrets.getOptimizerCommandScopeAccess().sessionDirectory(command);
				Map<String, String> before = contents(root);
				OptimizerCore core = new OptimizerCore(command);
				List<ThrowingCall> calls = List.of(
					() -> core.status("campaign-1"),
					() -> core.status("CLAUDE.md"),
					() -> core.stop("campaign-1"));
				for (ThrowingCall call : calls)
				{
					CommandRefusedException refusal = null;
					try
					{
						call.run();
					}
					catch (CommandRefusedException e)
					{
						refusal = e;
					}
					requireThat(refusal, "refusal").isNotNull();
					requireThat(refusal.getMessage(), "message").startsWith("No campaign");
				}
				requireThat(contents(root), "contents").isEqualTo(before);
			}
		}
	}

	/**
	 * Verifies that the harness that started a campaign gets past the harness check, and is refused only for what the
	 * campaign lacks.
	 */
	@Test
	public void sameHarnessReachesTheCampaign() throws Exception
	{
		// Requirement: R-L1
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Project project = project(scope, Harness.CLAUDE, false);
			OptimizerCore core = new OptimizerCore(project.scope(Harness.CLAUDE));
			CommandRefusedException refusal = null;
			try
			{
				core.approve(project.campaign(), "000000000000", PromptCertificationScope.LATEST_VERSIONS);
			}
			catch (CommandRefusedException e)
			{
				refusal = e;
			}
			requireThat(refusal, "refusal").isNotNull();
			requireThat(refusal.getMessage(), "message").doesNotContain("was started by").
				contains(project.campaign()).
				contains("has no usable fork");
		}
	}

	/**
	 * Verifies that an unknown campaign is refused.
	 */
	@Test
	public void refusesUnknownCampaign() throws Exception
	{
		// Requirement: R-I2
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Project project = project(scope, Harness.CLAUDE);
			CommandRefusedException refusal = null;
			try
			{
				new OptimizerCore(project.scope(Harness.CLAUDE)).status("missing");
			}
			catch (CommandRefusedException e)
			{
				refusal = e;
			}
			requireThat(refusal, "refusal").isNotNull();
			requireThat(refusal.getMessage(), "message").contains("missing");
		}
	}

	/**
	 * Verifies that a target outside the project is refused before anything is created.
	 */
	@Test
	public void refusesTargetOutsideProject() throws Exception
	{
		// Requirement: R-I2
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Project project = project(scope, Harness.CLAUDE);
			Path outside = scope.add(Files.createTempDirectory("optimizer-outside")).resolve("prompt.md");
			Files.writeString(outside, "x");
			Map<String, String> before = contents(project.root());
			CommandRefusedException refusal = null;
			try
			{
				new OptimizerCore(project.scope(Harness.CLAUDE)).start(outside);
			}
			catch (CommandRefusedException e)
			{
				refusal = e;
			}
			requireThat(refusal, "refusal").isNotNull();
			requireThat(refusal.getMessage(), "message").contains("inside the project");
			requireThat(contents(project.root()), "contents").isEqualTo(before);
		}
	}

	/**
	 * Verifies that a directory target is refused, naming it, before any session starts.
	 */
	@Test
	public void refusesDirectoryTarget() throws Exception
	{
		// Requirement: R-C25
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation());
			Path directory = Files.createDirectory(repository.root().resolve("prompts"));
			Files.writeString(directory.resolve("main.md"), "Be brief.\n");
			CommandRefusedException refusal = null;
			try
			{
				repository.core().start(Path.of("prompts"));
			}
			catch (CommandRefusedException e)
			{
				refusal = e;
			}
			requireThat(refusal, "refusal").isNotNull();
			requireThat(refusal.getMessage(), "message").contains("one prompt file").contains(directory.toString());
			requireThat(repository.sessions().roles(), "roles").isEmpty();
		}
	}

	/**
	 * Returns instruction files that belong to the other harness, with no importing instruction file present.
	 *
	 * @return the harness, target and absent instruction file
	 */
	@DataProvider
	public Object[][] otherInstructionFiles()
	{
		return new Object[][]
		{
			{Harness.CLAUDE, Path.of("AGENTS.md"), Path.of("CLAUDE.md")},
			{Harness.CODEX, Path.of("CLAUDE.md"), Path.of("AGENTS.md")}
		};
	}

	/**
	 * Verifies that start refuses the other harness's instruction file when no instruction file imports it,
	 * before starting any session.
	 *
	 * @param harness     the harness running start
	 * @param target      the other harness's instruction file
	 * @param instruction the absent instruction file that could import the target
	 * @throws IOException if the project cannot be created or read
	 */
	@Test(dataProvider = "otherInstructionFiles")
	public void startRefusesOtherInstructionFile(Harness harness, Path target, Path instruction)
		throws IOException
	{
		// Requirement: R-W12
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("optimizer-other-instruction")).toRealPath();
			Files.createDirectory(root.resolve(".git"));
			Files.writeString(root.resolve(target), "Be brief.\n");
			configure(root, target, "{\"claude\": {\"plugins\": []}, \"codex\": {\"plugins\": []}}");
			try (TestOptimizerCommandScope<FakeSessionPort> command = new TestOptimizerCommandScope<>(harness,
				root, Set.of(target), _ -> new FakeSessionPort()))
			{
				requireThat(Files.exists(root.resolve(instruction)), "instructionExists").isFalse();
				ByteArrayOutputStream bytes = new ByteArrayOutputStream();
				try (PrintStream out = new PrintStream(bytes, true, StandardCharsets.UTF_8))
				{
					OptimizerCore core = new OptimizerCore(command);
					requireThat(new Commands(core, JSON, ZoneOffset.UTC, _ -> Optional.empty(),
						Optional::empty, Platform.LINUX_X64).
						execute(List.of("start", target.toString()), out), "exitCode").isEqualTo(1);
				}

				JsonNode result = JSON.readTree(bytes.toString(StandardCharsets.UTF_8));
				requireThat(result.get("status").asString(), "status").isEqualTo("refused");
				requireThat(result.get("message").asString(), "message").
					isEqualTo("Trials would not load the target " + target +
						": it does not load from the project, and no trial plugin that the project builds holds a copy of it. " +
						"List the plugin that ships it, with its build, in the prompt test configuration, and run start again.");
				requireThat(command.sessions().sessions(), "sessions").isEmpty();
			}
		}
	}

	/**
	 * Verifies that the guard pilot's control trials empty only the target prompt file and leave every other prompt
	 * file of the prompt system as the incumbent has it.
	 */
	@Test
	public void controlTrialsEmptyOnlyTarget() throws Exception
	{
		// Requirement: R-W10
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation(),
				Set.of(Path.of("CLAUDE.md"), Path.of("read-file.md")));
			repository.sessions().addDerivedSources(List.of(new DerivedSource("read-file.md",
				"CLAUDE.md lazy loads the read rule.")));
			Files.writeString(repository.root().resolve("read-file.md"), "Read files whole.\n");
			configure(repository.root(), Path.of("read-file.md"), NO_PLUGINS);
			repository.core().start(Path.of("read-file.md"));
			List<SessionRequest> trials = repository.sessions().developmentTrials();
			requireThat(trials, "trials").isNotEmpty();
			for (SessionRequest trial : trials)
			{
				requireThat(Files.readString(trial.source().resolve("read-file.md")), "target").isEmpty();
				requireThat(Files.readString(trial.source().resolve("CLAUDE.md")), "other").isEqualTo("Be brief.\n");
			}
		}
	}

	/**
	 * Verifies that the contract author's request marks a loaded file inside the project that the campaign can edit
	 * as editable, and a loaded file outside the project as read-only.
	 */
	@Test
	public void requestMarksLoadedFilesEditable() throws Exception
	{
		// Requirement: R-I117
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Path external = Path.of("/plugins/cat/rules/read-file.md").toAbsolutePath();
			Repository repository = repository(scope, _ -> singleTestDerivation(),
				Set.of(Path.of("CLAUDE.md"), Path.of("read-file.md")));
			repository.sessions().addDerivedSources(List.of(
				new DerivedSource("read-file.md", "CLAUDE.md lazy loads the read rule."),
				new DerivedSource(external.toString(), "CAT's rule loader injects the rule.")));
			Files.writeString(repository.root().resolve("read-file.md"), "Read files whole.\n");
			configure(repository.root(), Path.of("read-file.md"), NO_PLUGINS);

			repository.core().start(Path.of("read-file.md"));

			String prompt = repository.sessions().requests(SessionRole.CONTRACT_AUTHOR).getFirst().turns().getFirst();
			requireThat(prompt, "prompt").contains("- `CLAUDE.md` (editable): ").
				contains("- `read-file.md` (editable): CLAUDE.md lazy loads the read rule.").
				contains("- `" + external + "` (read-only): CAT's rule loader injects the rule.");
		}
	}

	/**
	 * Verifies that after the definition of the {@code contract-author} agent changes its model, every job of the
	 * contract author that the command starts runs under the new model and effort, and that no role starts under a
	 * profile that its request carried or that the inventory holds.
	 *
	 * @throws Exception if the fixture fails
	 */
	@Test
	public void roleSessionsUseAgentProfiles() throws Exception
	{
		// Requirement: R-E27
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation());
			Map<SessionRole, String> agents = Map.of(SessionRole.CONTRACT_AUTHOR, "contract-author",
				SessionRole.EVALUATOR_TRIALS_AUTHOR, "contract-author", SessionRole.ASSERTION_REWRITER, "contract-author",
				SessionRole.ALTERED_TEXT_AUTHOR, "contract-author", SessionRole.PROMPT_AUTHOR, "prompt-author",
				SessionRole.PROMPT_APPROACH_RANKER, "prompt-approach-ranker",
				SessionRole.TRIAL_FAILURE_CLASSIFIER, "trial-failure-classifier-low",
				SessionRole.EVALUATOR_REFUSAL_ANALYST, "evaluator-refusal-analyst");
			for (String agent : new HashSet<>(agents.values()))
				repository.scope().roleAgents().define(new RoleAgentResolution(agent, agent + "-model", agent + "-effort"));

			repository.core().start(Path.of("CLAUDE.md"));

			List<SessionRequest> authors = repository.sessions().requests(SessionRole.CONTRACT_AUTHOR);
			requireThat(authors, "authors").isNotEmpty();
			for (SessionRequest request : repository.sessions().requests())
			{
				String agent = agents.get(request.role());
				if (agent != null)
				{
					requireThat(request.profile(), request.role() + ".profile").
						isEqualTo(new TrialProfile(agent + "-model", agent + "-effort"));
				}
			}
		}
	}

	/**
	 * Verifies that the contract author's request marks a derived source inside the project that Git ignores as
	 * editable, although the fork does not hold it, so that {@code contract check} refuses it as a blocked edit.
	 *
	 * @throws Exception if the fixture fails
	 */
	@Test
	public void requestMarksIgnoredDerivedSourceEditable() throws Exception
	{
		// Requirement: R-I117
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation(),
				Set.of(Path.of("CLAUDE.md"), Path.of("read-file.md")));
			repository.sessions().addDerivedSources(List.of(
				new DerivedSource("read-file.md", "CLAUDE.md lazy loads the read rule."),
				new DerivedSource("extra.local.md", "CLAUDE.md imports the local rules.")));
			Files.writeString(repository.root().resolve("read-file.md"), "Read files whole.\n");
			configure(repository.root(), Path.of("read-file.md"), NO_PLUGINS);

			repository.core().start(Path.of("read-file.md"));

			String prompt = repository.sessions().requests(SessionRole.CONTRACT_AUTHOR).getFirst().turns().getFirst();
			requireThat(prompt, "prompt").contains("- `extra.local.md` (editable): CLAUDE.md imports the local rules.");
		}
	}

	/**
	 * Verifies that the contract author's request marks a derived source that is a link to a file outside the project
	 * as read-only, because confirmation resolves the link to the external file.
	 *
	 * @throws Exception if the fixture fails
	 */
	@Test
	public void requestMarksLinkToExternalFileReadOnly() throws Exception
	{
		// Requirement: R-I117
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Path external = scope.add(Files.createTempDirectory("optimizer-external")).toRealPath().
				resolve("shared.md");
			Files.writeString(external, "Shared rules.\n");
			Repository repository = repository(scope, _ -> singleTestDerivation(),
				Set.of(Path.of("CLAUDE.md"), Path.of("read-file.md"), Path.of("linked.md")));
			Files.createSymbolicLink(repository.root().resolve("linked.md"), external);
			repository.sessions().addDerivedSources(List.of(
				new DerivedSource("read-file.md", "CLAUDE.md lazy loads the read rule."),
				new DerivedSource("linked.md", "CLAUDE.md imports the shared rules.")));
			Files.writeString(repository.root().resolve("read-file.md"), "Read files whole.\n");
			configure(repository.root(), Path.of("read-file.md"), NO_PLUGINS);

			repository.core().start(Path.of("read-file.md"));

			String prompt = repository.sessions().requests(SessionRole.CONTRACT_AUTHOR).getFirst().turns().getFirst();
			requireThat(prompt, "prompt").contains("- `linked.md` (read-only): CLAUDE.md imports the shared rules.");
		}
	}

	/**
	 * Verifies that the contract author's request marks a derived source below a link to a directory outside the
	 * project as read-only, because confirmation resolves the path into the external directory.
	 *
	 * @throws Exception if the fixture fails
	 */
	@Test
	public void requestMarksSourceBelowLinkReadOnly() throws Exception
	{
		// Requirement: R-I117
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Path external = scope.add(Files.createTempDirectory("optimizer-external")).toRealPath();
			Files.writeString(external.resolve("rules.md"), "Shared rules.\n");
			Repository repository = repository(scope, _ -> singleTestDerivation(),
				Set.of(Path.of("CLAUDE.md"), Path.of("read-file.md"), Path.of("shared")));
			Files.createSymbolicLink(repository.root().resolve("shared"), external);
			repository.sessions().addDerivedSources(List.of(
				new DerivedSource("read-file.md", "CLAUDE.md lazy loads the read rule."),
				new DerivedSource("shared/rules.md", "CLAUDE.md imports the shared rules.")));
			Files.writeString(repository.root().resolve("read-file.md"), "Read files whole.\n");
			configure(repository.root(), Path.of("read-file.md"), NO_PLUGINS);

			repository.core().start(Path.of("read-file.md"));

			String prompt = repository.sessions().requests(SessionRole.CONTRACT_AUTHOR).getFirst().turns().getFirst();
			requireThat(prompt, "prompt").contains("- `shared/rules.md` (read-only): CLAUDE.md imports the shared rules.");
		}
	}

	/**
	 * Verifies that the contract author's request marks a derived source that Git ignores and that is a link to a
	 * file outside the project as read-only, because confirmation resolves the link to the external file.
	 *
	 * @throws Exception if the fixture fails
	 */
	@Test
	public void ignoredLinkToExternalIsReadOnly() throws Exception
	{
		// Requirement: R-I117
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Path external = scope.add(Files.createTempDirectory("optimizer-external")).toRealPath().
				resolve("shared.md");
			Files.writeString(external, "Shared rules.\n");
			Repository repository = repository(scope, _ -> singleTestDerivation(),
				Set.of(Path.of("CLAUDE.md"), Path.of("read-file.md")));
			Files.createSymbolicLink(repository.root().resolve("ignored-link.md"), external);
			repository.sessions().addDerivedSources(List.of(
				new DerivedSource("read-file.md", "CLAUDE.md lazy loads the read rule."),
				new DerivedSource("ignored-link.md", "CLAUDE.md imports the shared rules.")));
			Files.writeString(repository.root().resolve("read-file.md"), "Read files whole.\n");
			configure(repository.root(), Path.of("read-file.md"), NO_PLUGINS);

			repository.core().start(Path.of("read-file.md"));

			String prompt = repository.sessions().requests(SessionRole.CONTRACT_AUTHOR).getFirst().turns().getFirst();
			requireThat(prompt, "prompt").
				contains("- `ignored-link.md` (read-only): CLAUDE.md imports the shared rules.");
		}
	}

	/**
	 * Verifies that {@code approve} confirms a proposal of a project that has a derived source that links to a file
	 * outside the project.
	 *
	 * @throws IOException if the project cannot be written
	 * @throws CommandRefusedException if the project cannot start or confirm a campaign
	 * @throws InterruptedException if the session wait is interrupted
	 */
	@Test
	public void approveAcceptsLinkToExternalFile() throws IOException, CommandRefusedException,
		InterruptedException
	{
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Path external = scope.add(Files.createTempDirectory("optimizer-external")).toRealPath().
				resolve("shared.md");
			Files.writeString(external, "Shared rules.\n");
			Repository repository = repository(scope, _ -> singleTestDerivation(),
				Set.of(Path.of("CLAUDE.md"), Path.of("read-file.md"), Path.of("linked.md")));
			Files.createSymbolicLink(repository.root().resolve("linked.md"), external);
			repository.sessions().addDerivedSources(List.of(
				new DerivedSource("read-file.md", "CLAUDE.md lazy loads the read rule."),
				new DerivedSource("linked.md", "CLAUDE.md imports the shared rules.")));
			Files.writeString(repository.root().resolve("read-file.md"), "Read files whole.\n");
			configure(repository.root(), Path.of("read-file.md"), NO_PLUGINS);
			String id = repository.core().start(Path.of("read-file.md")).status().campaignId();

			repository.core().approve(id, proposalId(repository, id), PromptCertificationScope.LATEST_VERSIONS);

			requireThat(repository.load(id).isConfirmed(), "isConfirmed").isTrue();
		}
	}

	/**
	 * Verifies that the contract author's request marks a derived source that Git ignores and that is a link to an
	 * editable file inside the project as editable, because confirmation resolves the link to that file.
	 *
	 * @throws Exception if the fixture fails
	 */
	@Test
	public void ignoredLinkInsideIsEditable() throws Exception
	{
		// Requirement: R-I117
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation(),
				Set.of(Path.of("CLAUDE.md"), Path.of("read-file.md")));
			Files.createSymbolicLink(repository.root().resolve("ignored-link.md"), Path.of("read-file.md"));
			repository.sessions().addDerivedSources(List.of(
				new DerivedSource("read-file.md", "CLAUDE.md lazy loads the read rule."),
				new DerivedSource("ignored-link.md", "CLAUDE.md imports the read rule again.")));
			Files.writeString(repository.root().resolve("read-file.md"), "Read files whole.\n");
			configure(repository.root(), Path.of("read-file.md"), NO_PLUGINS);

			repository.core().start(Path.of("read-file.md"));

			String prompt = repository.sessions().requests(SessionRole.CONTRACT_AUTHOR).getFirst().turns().getFirst();
			requireThat(prompt, "prompt").
				contains("- `ignored-link.md` (editable): CLAUDE.md imports the read rule again.");
		}
	}

	/**
	 * Verifies that the contract author's request marks a derived source that Git ignores and that is a link to a
	 * project file outside the prompt sources as editable, because confirmation makes the target of a link that is a
	 * prompt source a prompt file.
	 *
	 * @throws Exception if the fixture fails
	 */
	@Test
	public void ignoredLinkToProjectFileIsEditable() throws Exception
	{
		// Requirement: R-I117
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation(),
				Set.of(Path.of("CLAUDE.md"), Path.of("read-file.md"), Path.of("docs/shared.md")));
			Files.createDirectories(repository.root().resolve("docs"));
			Files.writeString(repository.root().resolve("docs/shared.md"), "Shared notes.\n");
			Files.createSymbolicLink(repository.root().resolve("ignored-link.md"), Path.of("docs/shared.md"));
			repository.sessions().addDerivedSources(List.of(
				new DerivedSource("read-file.md", "CLAUDE.md lazy loads the read rule."),
				new DerivedSource("ignored-link.md", "CLAUDE.md imports the shared notes.")));
			Files.writeString(repository.root().resolve("read-file.md"), "Read files whole.\n");
			configure(repository.root(), Path.of("read-file.md"), NO_PLUGINS);

			repository.core().start(Path.of("read-file.md"));

			String prompt = repository.sessions().requests(SessionRole.CONTRACT_AUTHOR).getFirst().turns().getFirst();
			requireThat(prompt, "prompt").
				contains("- `ignored-link.md` (editable): CLAUDE.md imports the shared notes.");
		}
	}

	/**
	 * Verifies that the contract author's request marks a derived source that Git ignores and that is a link to loader
	 * configuration as read-only, because nothing at or below loader configuration may change.
	 *
	 * @throws Exception if the fixture fails
	 */
	@Test
	public void ignoredLinkToLoaderIsReadOnly() throws Exception
	{
		// Requirement: R-I117
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation(),
				Set.of(Path.of("CLAUDE.md"), Path.of("read-file.md"), Path.of(".claude/settings.json")));
			Files.createDirectories(repository.root().resolve(".claude"));
			Files.writeString(repository.root().resolve(".claude/settings.json"), "{}\n");
			Files.createSymbolicLink(repository.root().resolve("ignored-link.md"), Path.of(".claude/settings.json"));
			repository.sessions().addDerivedSources(List.of(
				new DerivedSource("read-file.md", "CLAUDE.md lazy loads the read rule."),
				new DerivedSource("ignored-link.md", "CLAUDE.md imports the settings.")));
			Files.writeString(repository.root().resolve("read-file.md"), "Read files whole.\n");
			configure(repository.root(), Path.of("read-file.md"), NO_PLUGINS);

			repository.core().start(Path.of("read-file.md"));

			String prompt = repository.sessions().requests(SessionRole.CONTRACT_AUTHOR).getFirst().turns().getFirst();
			requireThat(prompt, "prompt").
				contains("- `ignored-link.md` (read-only): CLAUDE.md imports the settings.");
		}
	}

	/**
	 * Verifies that the contract author's request marks a derived source that Git ignores and that is a link to a file
	 * that does not exist as read-only, and that building the request does not fail.
	 *
	 * @throws Exception if the fixture fails
	 */
	@Test
	public void ignoredDanglingLinkIsReadOnly() throws Exception
	{
		// Requirement: R-I117
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation(),
				Set.of(Path.of("CLAUDE.md"), Path.of("read-file.md")));
			Files.createSymbolicLink(repository.root().resolve("ignored-link.md"), Path.of("missing.md"));
			repository.sessions().addDerivedSources(List.of(
				new DerivedSource("read-file.md", "CLAUDE.md lazy loads the read rule."),
				new DerivedSource("ignored-link.md", "CLAUDE.md imports a missing file.")));
			Files.writeString(repository.root().resolve("read-file.md"), "Read files whole.\n");
			configure(repository.root(), Path.of("read-file.md"), NO_PLUGINS);

			try
			{
				repository.core().start(Path.of("read-file.md"));
			}
			catch (WorkspaceException e)
			{
				// Staging refuses the link after the contract author's request was built
				requireThat(e.getMessage(), "message").contains("cannot be staged");
			}

			String prompt = repository.sessions().requests(SessionRole.CONTRACT_AUTHOR).getFirst().turns().getFirst();
			requireThat(prompt, "prompt").
				contains("- `ignored-link.md` (read-only): CLAUDE.md imports a missing file.");
		}
	}

	/**
	 * Verifies that the contract author's request marks a derived source that Git ignores and that is a link in a
	 * cycle of links as read-only, and that building the request does not fail.
	 *
	 * @throws Exception if the fixture fails
	 */
	@Test
	public void ignoredCyclicLinkIsReadOnly() throws Exception
	{
		// Requirement: R-I117
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation(),
				Set.of(Path.of("CLAUDE.md"), Path.of("read-file.md")));
			Files.createSymbolicLink(repository.root().resolve("ignored-link.md"), Path.of("cycle.md"));
			Files.createSymbolicLink(repository.root().resolve("cycle.md"), Path.of("ignored-link.md"));
			repository.sessions().addDerivedSources(List.of(
				new DerivedSource("read-file.md", "CLAUDE.md lazy loads the read rule."),
				new DerivedSource("ignored-link.md", "CLAUDE.md imports a cycle.")));
			Files.writeString(repository.root().resolve("read-file.md"), "Read files whole.\n");
			configure(repository.root(), Path.of("read-file.md"), NO_PLUGINS);

			try
			{
				repository.core().start(Path.of("read-file.md"));
			}
			catch (WorkspaceException e)
			{
				// Staging refuses the link after the contract author's request was built
				requireThat(e.getMessage(), "message").contains("cannot be staged");
			}

			String prompt = repository.sessions().requests(SessionRole.CONTRACT_AUTHOR).getFirst().turns().getFirst();
			requireThat(prompt, "prompt").
				contains("- `ignored-link.md` (read-only): CLAUDE.md imports a cycle.");
		}
	}

	/**
	 * Verifies that a host setting that keeps sessions from being denied reads of held-out content is refused before a
	 * campaign starts, with the message that names it: no campaign is created and no session starts.
	 *
	 * @throws Exception if the fixture fails
	 */
	@Test(timeOut = 30_000)
	public void refusesExposingHostSetting() throws Exception
	{
		// Requirement: R-E24
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Path root = scope.add(Files.createTempDirectory("optimizer-core")).toRealPath();
			Files.createDirectory(root.resolve(".git"));
			Files.writeString(root.resolve("CLAUDE.md"), "Be brief.\n");
			String exposure = "The sandbox is off. Remove the setting and run `start` again.";
			FakeSessionPort sessions = new FakeSessionPort(exposure);
			CommandRefusedException refusal = null;
			Map<String, String> before;
			try (TestOptimizerCommandScope<FakeSessionPort> command = new TestOptimizerCommandScope<>(Harness.CLAUDE,
				root, Set.of(), _ -> sessions))
			{
				OptimizerCommandScopeSecrets.getOptimizerCommandScopeAccess().sessionDirectory(command);
				before = contents(root);
				try
				{
					new OptimizerCore(command).start(Path.of("CLAUDE.md"));
				}
				catch (CommandRefusedException e)
				{
					refusal = e;
				}
			}

			requireThat(refusal, "refusal").isNotNull();
			requireThat(refusal.getMessage(), "message").isEqualTo(exposure);
			requireThat(sessions.sessions(), "sessions").isEmpty();
			requireThat(contents(root), "contents").isEqualTo(before);
		}
	}

	/**
	 * The test's script for the sessions of a {@link FakeSessionPort}: it ends each session as soon as it starts, with
	 * the result that the script chooses, and advances the clock by the session duration that the test sets, which is
	 * none unless the test sets one, so that a slice's budget runs out without waiting. When a request carries a
	 * follow-up that chooses another turn after the first result, the script answers that turn too and the session ends
	 * with both replies, as a harness that sends the turn does.
	 * The script also sets what the port reports about the host: the prompt files that load, the hooks that run before
	 * the first prompt, the installed plugins and their unapproved hooks.
	 */
	private static final class SessionScript
	{
		private final FakeSessionPort port;
		/**
		 * The turns that the sessions' follow-ups chose, in the order that they were sent.
		 */
		private final List<String> followUps = new CopyOnWriteArrayList<>();
		private final ManualClock clock;
		private final Function<SessionRequest, SessionResult> script;
		private Function<SessionRequest, SessionResult> evaluatorEnd = _ -> null;
		/**
		 * How far each session advances the clock.
		 */
		private volatile Duration sessionDuration = Duration.ZERO;
		/**
		 * Whether each completed session returns its project without the symbolic links that a request server does not
		 * return.
		 */
		private volatile boolean returnsNoLinks;
		/**
		 * The files, relative to the project, that each completed session's returned project lacks.
		 */
		private volatile List<Path> deletedFiles = List.of();
		/**
		 * The token usage of each role's sessions, by start position among the role's sessions and cycling; a role
		 * without an entry reports the usage that the script chooses.
		 */
		private final Map<SessionRole, List<TokenUsage>> usage = new EnumMap<>(SessionRole.class);
		/**
		 * The hooks of each plugin directory that the user has not approved, by the end of the directory's name.
		 */
		private final Map<String, List<String>> unapprovedHooks = new HashMap<>();
		/**
		 * The prompt files that load both in production and in trials.
		 */
		private volatile List<DerivedSource> derivedSources = List.of(new DerivedSource("CLAUDE.md",
			"The harness reads the project instruction file in the project root at startup."));
		/**
		 * The files, relative to each trial plugin's base copy, that also load in trials, each named by its absolute
		 * path in the base copy.
		 */
		private volatile List<Path> pluginSources = List.of();
		/**
		 * The prompt files that load in production but not in trials.
		 */
		private volatile List<DerivedSource> productionOnlySources = List.of();
		/**
		 * The references that trials cannot receive.
		 */
		private volatile List<UnreachableReference> unreachable = List.of();

		/**
		 * Creates the script.
		 *
		 * @param clock  the clock to advance
		 * @param script decides each session's result
		 */
		SessionScript(ManualClock clock, Function<SessionRequest, SessionResult> script)
		{
			this(clock, script, new FakeSessionPort());
		}

		/**
		 * Creates the script on a specific port.
		 *
		 * @param clock the clock to advance
		 * @param script decides each session's result
		 * @param port the port to run the script
		 */
		SessionScript(ManualClock clock, Function<SessionRequest, SessionResult> script, FakeSessionPort port)
		{
			this.clock = clock;
			this.script = script;
			this.port = port;
			port.onStart(session -> session.end(answer(session.request())));
			port.loading((_, plugins) -> loadedSources(plugins));
			port.unapprovedHooks(this::unapprovedHooks);
		}

		/**
		 * Sets how far each session that starts afterwards advances the clock.
		 *
		 * @param duration the duration
		 */
		void sessionDuration(Duration duration)
		{
			sessionDuration = duration;
		}

		/**
		 * Makes each session that completes afterwards return its project without the project's symbolic links, as the
		 * results copy of a session that a request server ran does. A contract author session that received files keeps
		 * the links of its draft directory, because the production session adapter asks the request server for those
		 * with {@code --result-project-links}.
		 */
		void returnProjectsWithoutLinks()
		{
			returnsNoLinks = true;
		}

		/**
		 * Makes each session that completes afterwards return its project without a file, as a session that deleted the
		 * file does.
		 *
		 * @param file the file, relative to the project
		 */
		void returnProjectsWithout(Path file)
		{
			deletedFiles = List.of(file);
		}

		/**
		 * Returns the port whose sessions follow the script.
		 *
		 * @return the port
		 */
		FakeSessionPort port()
		{
			return port;
		}

		/**
		 * Returns the result of a session that just started.
		 *
		 * @param request the session's request
		 * @return the result
		 */
		private SessionResult answer(SessionRequest request)
		{
			clock.advance(sessionDuration);
			if (request.role() == SessionRole.EVALUATOR)
			{
				SessionResult ended = evaluatorEnd.apply(request);
				if (ended != null)
					return ended;
			}
			SessionResult response = script.apply(request);
			if (request.followUp().isPresent() && response instanceof SessionResult.Completed first)
			{
				Optional<String> turn = request.followUp().get().next(first);
				if (turn.isPresent() && script.apply(request) instanceof SessionResult.Completed reply)
				{
					followUps.add(turn.get());
					List<List<String>> responses = new ArrayList<>(first.responses());
					responses.addAll(reply.responses());
					// The session's project ends in the state that the reply left
					response = new SessionResult.Completed(first.transcript(), responses, reply.effects(),
						first.initialProject(), first.model(), first.reasoning(), first.usage(), first.windows(),
						first.promptSources(), first.toolCalls());
				}
			}
			List<TokenUsage> tokens = usage.getOrDefault(request.role(), List.of());
			if (!tokens.isEmpty() && response instanceof SessionResult.Completed completed)
			{
				int index = (int) requests().stream().filter(started -> started.role() == request.role()).count() - 1;
				response = new SessionResult.Completed(completed.transcript(), completed.responses(),
					completed.effects(), completed.initialProject(),
					completed.model(), completed.reasoning(), tokens.get(index % tokens.size()), completed.windows(),
					completed.promptSources(), completed.toolCalls());
			}
			if (response instanceof SessionResult.Completed completed)
			{
				if (returnsNoLinks)
					deleteUnreturnedLinks(request, completed.effects());
				for (Path file : deletedFiles)
					deleteFile(completed.effects().resolve(file));
			}
			return response;
		}

		/**
		 * Deletes a file if it exists.
		 *
		 * @param file the file
		 * @throws UncheckedIOException if the file cannot be deleted
		 */
		private static void deleteFile(Path file)
		{
			try
			{
				Files.deleteIfExists(file);
			}
			catch (IOException e)
			{
				throw new UncheckedIOException(e);
			}
		}

		/**
		 * Deletes the symbolic links of a session's returned project that a request server does not return. It returns the
		 * links of the draft directory of a contract author session that received files, and no other link.
		 *
		 * @param request the session's request
		 * @param root    the session's returned project
		 * @throws UncheckedIOException if the tree cannot be read or a link cannot be deleted
		 */
		private static void deleteUnreturnedLinks(SessionRequest request, Path root)
		{
			boolean returnsDraftLinks = request.role() == SessionRole.CONTRACT_AUTHOR && !request.files().isEmpty();
			Path draft = root.resolve(DraftDirectory.name(request.source()));
			try (Stream<Path> paths = Files.walk(root))
			{
				for (Path link : paths.filter(Files::isSymbolicLink).toList())
				{
					boolean isReturned = returnsDraftLinks && link.startsWith(draft);
					if (isReturned)
						continue;
					Files.delete(link);
				}
			}
			catch (IOException e)
			{
				throw new UncheckedIOException(e);
			}
		}

		/**
		 * Returns the files that load in the project with trial plugins.
		 *
		 * @param plugins the trial plugins' base copies
		 * @return the files
		 */
		private LoadedSources loadedSources(List<PluginBase> plugins)
		{
			List<DerivedSource> production = new ArrayList<>(derivedSources);
			List<String> productionOnly = new ArrayList<>();
			for (DerivedSource source : productionOnlySources)
			{
				production.add(source);
				productionOnly.add(source.path());
			}
			List<DerivedSource> trials = new ArrayList<>(derivedSources);
			for (PluginBase base : plugins)
			{
				Path directory = base.directory().toAbsolutePath().normalize();
				for (Path source : pluginSources)
				{
					trials.add(new DerivedSource(directory.resolve(source).toString(),
						"CAT injects this rule into every session"));
				}
			}
			return new LoadedSources(production, trials, productionOnly, List.of(), unreachable);
		}

		/**
		 * Sets the files that load in production but not in trials.
		 *
		 * @param sources the files
		 */
		void setProductionOnlySources(List<DerivedSource> sources)
		{
			productionOnlySources = List.copyOf(sources);
		}

		/**
		 * Sets the references that trials cannot receive.
		 *
		 * @param references the references
		 */
		void setUnreachable(List<UnreachableReference> references)
		{
			unreachable = List.copyOf(references);
		}

		/**
		 * Sets the files that load in trials from each trial plugin's base copy.
		 *
		 * @param sources the files, relative to the base copy
		 */
		void setPluginSources(List<Path> sources)
		{
			pluginSources = List.copyOf(sources);
		}

		/**
		 * Sets the hooks that run at session start, each run by {@code sh -c} in the session's directory.
		 *
		 * @param commands   the hooks' commands
		 * @param pluginRoot the directory that the hooks receive in {@code PLUGIN_ROOT}
		 */
		void earlyHooks(List<String> commands, Path pluginRoot)
		{
			earlyHooks(commands, pluginRoot, Duration.ofSeconds(30));
		}

		/**
		 * Sets the hooks that run at session start, each with a time limit.
		 *
		 * @param commands   the hooks' commands
		 * @param pluginRoot the directory that the hooks receive in {@code PLUGIN_ROOT}
		 * @param timeout    how long each hook may run
		 */
		void earlyHooks(List<String> commands, Path pluginRoot, Duration timeout)
		{
			Map<String, String> environment = Map.of("PLUGIN_ROOT", pluginRoot.toString());
			List<HookInvocation> hooks = new ArrayList<>();
			for (String command : commands)
			{
				hooks.add(new HookInvocation("the SessionStart hook `" + command + "` of `.claude/settings.json`",
					List.of("sh", "-c", command), environment, "{}", timeout));
			}
			port.earlyHooks(hooks);
		}

		/**
		 * Sets the user's installed copies of a plugin.
		 *
		 * @param name   the plugin's name, {@code <plugin>@<marketplace>}
		 * @param copies the directories of the copies
		 */
		void install(String name, List<Path> copies)
		{
			port.install(name, copies);
		}

		/**
		 * Returns the prompt files that load both in production and in trials.
		 *
		 * @return the files
		 */
		List<DerivedSource> derivedSources()
		{
			return derivedSources;
		}

		/**
		 * Sets the prompt files that load both in production and in trials.
		 *
		 * @param sources the files
		 */
		void derivedSources(List<DerivedSource> sources)
		{
			derivedSources = List.copyOf(sources);
		}

		/**
		 * Adds prompt files to those that load both in production and in trials.
		 *
		 * @param sources the files
		 */
		void addDerivedSources(List<DerivedSource> sources)
		{
			List<DerivedSource> all = new ArrayList<>(derivedSources);
			all.addAll(sources);
			derivedSources = List.copyOf(all);
		}

		/**
		 * Returns the hooks of a plugin that the user has not approved.
		 *
		 * @param plugin the plugin directory
		 * @return the hooks, each as its event and command
		 */
		private List<String> unapprovedHooks(Path plugin)
		{
			String name = plugin.getFileName().toString();
			return unapprovedHooks.entrySet().stream().filter(entry -> name.endsWith(entry.getKey())).
				flatMap(entry -> entry.getValue().stream()).toList();
		}

		/**
		 * Sets the hooks of a plugin that the user has not approved in the harness.
		 *
		 * @param plugin the end of the plugin directory's name
		 * @param hooks  the hooks, each as its event and command
		 */
		void unapprovedHooks(String plugin, List<String> hooks)
		{
			unapprovedHooks.put(plugin, hooks);
		}

		/**
		 * Returns the requests of the sessions started so far.
		 *
		 * @return the requests, in start order
		 */
		List<SessionRequest> requests()
		{
			return port.sessions().stream().map(FakeSessionPort.FakeSession::request).toList();
		}

		/**
		 * Returns the roles of the sessions started so far, leaving out the contract author's sessions for new
		 * held-out test cases, which lint starts after its trials.
		 *
		 * @return the roles, in start order
		 */
		List<SessionRole> roles()
		{
			return requests().stream().filter(request -> !isNewTestCases(request)).map(SessionRequest::role).toList();
		}

		/**
		 * Returns the requests of the sessions started so far with a role, leaving out the contract author's sessions
		 * for new held-out test cases, which lint starts after its trials.
		 *
		 * @param role the role
		 * @return the requests, in start order
		 */
		List<SessionRequest> requests(SessionRole role)
		{
			return requests().stream().filter(request -> request.role() == role && !isNewTestCases(request)).toList();
		}

		/**
		 * Returns the requests of the trials of the development part started so far, such as a guard pilot's, which
		 * leaves out lint trials.
		 *
		 * @return the requests, in start order
		 */
		List<SessionRequest> developmentTrials()
		{
			return requests(SessionRole.TRIAL).stream().filter(request -> request.part() == Part.DEVELOPMENT).toList();
		}

		/**
		 * Returns the requests of the contract author's sessions for new held-out test cases started so far.
		 *
		 * @return the requests, in start order
		 */
		List<SessionRequest> newTestCaseRequests()
		{
			return requests().stream().filter(SessionScript::isNewTestCases).toList();
		}

		/**
		 * Indicates whether a request asks the contract author for new held-out test cases.
		 *
		 * @param request the request
		 * @return {@code true} if it does
		 */
		private static boolean isNewTestCases(SessionRequest request)
		{
			return request.role() == SessionRole.CONTRACT_AUTHOR && request.turns().getFirst().startsWith(NEW_TEST_CASES);
		}
	}

	/**
	 * A project directory that holds a tracked prompt and ignored files, with forks and the core that
	 * runs on it.
	 *
	 * @param root     the project directory
	 * @param scope    the command's scope
	 * @param sessions the script of the scope's sessions
	 * @param core     the core
	 * @param trialEnd how a trial session ends instead of completing, by the trial session's position among all trial
	 *   sessions that the script started, counted from 1; {@code null} lets the trial complete
	 * @param authorEnd how a contract author session ends instead of completing, by the session's position among all
	 *   contract author sessions that the script started, counted from 0; {@code null} lets the session complete
	 * @param selection {@code true} while the sessions of evaluator selection complete, so that the cheapest tier is
	 *   certified for every assertion; {@code false} if the contract author's output is refused, which ends the
	 *   selection of each assertion on its own, so that no assertion gets a selection
	 * @param selectionEnd how a contract author session of evaluator selection ends instead of completing, by the
	 *   session's position among all such sessions that the script started, counted from 0; {@code null} lets the
	 *   session complete
	 * @param recordedSelection {@code true} while a campaign whose contract author output has recorded evaluator
	 *   selections (see {@link RecordedEvaluatorSelections}) starts with them already in its directory, so that the
	 *   start runs no session of evaluator selection; {@code false} for a test of what the selection step does, which
	 *   needs the real step to run. It has no effect while {@code selection} is {@code false}, which leaves every
	 *   assertion without a selection
	 * @param recordedPeerSelection {@code true} if the selections that {@code recordedSelection} records cover Codex
	 *   too, on the models that the peer of {@code sharedPeer} resolves, so that a start that compares both harnesses
	 *   runs no session of evaluator selection; {@code false} records them for Claude Code alone. It has no effect
	 *   while {@code recordedSelection} records nothing
	 */
	private record Repository(Path root, TestOptimizerCommandScope<FakeSessionPort> scope, SessionScript sessions,
		OptimizerCore core, AtomicReference<IntFunction<SessionResult>> trialEnd,
		AtomicReference<IntFunction<SessionResult>> authorEnd, AtomicBoolean selection,
		AtomicReference<IntFunction<SessionResult>> selectionEnd, AtomicBoolean recordedSelection,
		AtomicBoolean recordedPeerSelection)
	{
		/**
		 * Returns the forks.
		 *
		 * @return the forks
		 */
		GitlessForks forks()
		{
			return scope.forks();
		}

		/**
		 * Returns the directory that holds the campaigns of the host session.
		 *
		 * @return the directory
		 * @throws CommandRefusedException if the project is not a Git repository
		 * @throws IOException if the session's CAT session directory cannot be created
		 */
		Path campaigns() throws CommandRefusedException, IOException
		{
			return OptimizerCommandScopeSecrets.getOptimizerCommandScopeAccess().sessionDirectory(scope).campaigns();
		}

		/**
		 * Returns the campaign directory.
		 *
		 * @param id the campaign's identifier
		 * @return the directory
		 * @throws CommandRefusedException if the project is not a Git repository
		 * @throws IOException if the session's CAT session directory cannot be created
		 */
		Path directory(String id) throws CommandRefusedException, IOException
		{
			return campaigns().resolve(id);
		}

		/**
		 * Loads a campaign.
		 *
		 * @param id the campaign's identifier
		 * @return the campaign
		 * @throws IOException if the store cannot be read
		 * @throws CommandRefusedException if the project is not a Git repository
		 */
		Campaign load(String id) throws IOException, CommandRefusedException
		{
			return OptimizerCommandScopeSecrets.getOptimizerCommandScopeAccess().store(scope).load(id).orElseThrow();
		}
	}

	/**
	 * Returns the text of the contract author output fixture with three prompt tests, one of which holds a guard.
	 *
	 * @param change edits the output
	 * @return the output as JSON text
	 * @throws UncheckedIOException if the fixture cannot be read
	 */
	private static String derivation(Consumer<ObjectNode> change)
	{
		return derivation(ProposalTest.class, "derivation.json", change);
	}

	/**
	 * Returns the text of the contract author output fixture with one prompt test and no guard, for a test whose claim
	 * does not depend on the number of prompt tests, on a guard or on the guard pilot's trials. It starts and presents
	 * the campaign with a third of the prompt tests' files and a third of the pilot's trials.
	 *
	 * @return the output as JSON text
	 * @throws UncheckedIOException if the fixture cannot be read
	 */
	private static String singleTestDerivation()
	{
		return derivation(OptimizerCoreTest.class, "derivation-one-test.json", _ ->
		{
		});
	}

	/**
	 * Returns the text of a contract author output fixture.
	 *
	 * @param owner  the class whose package holds the fixture
	 * @param name   the fixture's file name
	 * @param change edits the output
	 * @return the output as JSON text
	 * @throws UncheckedIOException if the fixture cannot be read
	 */
	private static String derivation(Class<?> owner, String name, Consumer<ObjectNode> change)
	{
		try (InputStream in = owner.getResourceAsStream(name))
		{
			ObjectNode output = (ObjectNode) JSON.readTree(in.readAllBytes());
			change.accept(output);
			return JSON.writeValueAsString(output);
		}
		catch (IOException e)
		{
			throw new UncheckedIOException(e);
		}
	}

	/**
	 * Creates a repository and a core whose sessions follow a script.
	 *
	 * @param scope removes the repository
	 * @param contractAuthor returns the contract author's final response for the number of contract author sessions
	 *   started so far
	 * @return the repository
	 * @throws IOException if the repository cannot be written
	 */
	private static Repository repository(TemporaryDirectories scope, Function<Integer, String> contractAuthor)
		throws IOException
	{
		return repository(scope, contractAuthor, Set.of(Path.of("CLAUDE.md")));
	}

	/**
	 * Creates a repository and a core whose sessions follow a script.
	 *
	 * @param scope removes the repository
	 * @param contractAuthor returns the contract author's final response for the number of contract author sessions
	 *   started so far
	 * @param tracked the files, relative to the project, that Git tracks
	 * @return the repository
	 * @throws IOException if the repository cannot be written
	 */
	private static Repository repository(TemporaryDirectories scope, Function<Integer, String> contractAuthor,
		Set<Path> tracked) throws IOException
	{
		return repository(scope, contractAuthor, tracked, null);
	}

	/**
	 * Creates a repository and a core whose sessions follow a script.
	 *
	 * @param scope removes the repository
	 * @param contractAuthor returns the contract author's final response for the number of contract author sessions
	 *   started so far
	 * @param tracked the files, relative to the project, that Git tracks
	 * @param contractAuthorEnd how every contract author session ends instead of completing with
	 *   {@code contractAuthor}'s response, or null to let the contract author complete
	 * @return the repository
	 * @throws IOException if the repository cannot be written
	 */
	private static Repository repository(TemporaryDirectories scope, Function<Integer, String> contractAuthor,
		Set<Path> tracked, SessionResult contractAuthorEnd) throws IOException
	{
		return repository(scope, contractAuthor, tracked, contractAuthorEnd, false);
	}

	/**
	 * Creates a repository and a core whose sessions follow a script.
	 *
	 * @param scope removes the repository
	 * @param contractAuthor returns the contract author's final response for the number of contract author sessions
	 *   started so far
	 * @param tracked the files, relative to the project, that Git tracks
	 * @param contractAuthorEnd how every contract author session ends instead of completing with
	 *   {@code contractAuthor}'s response, or null to let the contract author complete
	 * @param notIgnored {@code true} if the project is a Git work tree that does not ignore the CAT session
	 *   directories, so that the first command's session directory adds CAT's lines to the project's
	 *   {@code .gitignore}; {@code false} if the project ignores them and the host session's CAT session directory
	 *   exists before any command runs
	 * @return the repository
	 * @throws IOException if the repository cannot be written
	 */
	private static Repository repository(TemporaryDirectories scope, Function<Integer, String> contractAuthor,
		Set<Path> tracked, SessionResult contractAuthorEnd, boolean notIgnored) throws IOException
	{
		return repository(scope, contractAuthor, tracked, contractAuthorEnd, notIgnored, new FakeSessionPort());
	}

	/**
	 * Creates a repository and a core whose sessions follow a script on a specific port.
	 *
	 * @param scope removes the repository
	 * @param contractAuthor returns the contract author's final response by session number
	 * @param tracked the files, relative to the project, that Git tracks
	 * @param contractAuthorEnd the replacement result for each contract author session, or null to use the script
	 * @param notIgnored whether the project includes CAT session directories in its working tree
	 * @param port the port to run the script
	 * @return the repository
	 * @throws IOException if the repository cannot be written
	 */
	private static Repository repository(TemporaryDirectories scope, Function<Integer, String> contractAuthor,
		Set<Path> tracked, SessionResult contractAuthorEnd, boolean notIgnored, FakeSessionPort port) throws IOException
	{
		Path root = scope.add(Files.createTempDirectory("optimizer-flow")).toRealPath();
		Path scratch = Files.createDirectory(root.resolve("scratch-outside-git"));
		Files.createDirectory(root.resolve(".git"));
		Files.writeString(root.resolve("CLAUDE.md"), "Be brief.\n");
		Files.writeString(root.resolve(".env.example"), "TOKEN=fixture\n");
		Files.writeString(root.resolve("extra.local.md"), "Local rules.\n");
		configure(root, NO_PLUGINS);
		// The core only reads the files of a session other than a trial, so those sessions share one empty set instead of
		// creating their own. A passing trial's project copies are deleted, and a trial's transcript is part of the key
		// of its stored verdicts, so each trial gets its own.
		Path transcript = Files.createFile(scratch.resolve("transcript.jsonl"));
		Path effects = Files.createDirectory(scratch.resolve("effects"));
		Path initialProject = Files.createDirectory(scratch.resolve("initial-project"));
		AtomicInteger contractAuthors = new AtomicInteger();
		AtomicInteger trials = new AtomicInteger();
		AtomicInteger heldOutTrials = new AtomicInteger();
		AtomicReference<IntFunction<SessionResult>> trialEnd = new AtomicReference<>(_ -> null);
		AtomicReference<IntFunction<SessionResult>> authorEnd = new AtomicReference<>(_ -> null);
		AtomicBoolean selection = new AtomicBoolean(true);
		AtomicReference<IntFunction<SessionResult>> selectionEnd = new AtomicReference<>(_ -> null);
		AtomicInteger selectionAuthors = new AtomicInteger();
		AtomicBoolean recordedSelection = new AtomicBoolean(true);
		AtomicBoolean recordedPeerSelection = new AtomicBoolean();
		AtomicReference<TestOptimizerCommandScope<FakeSessionPort>> started = new AtomicReference<>();
		EvaluatorSelectionScript selecting = new EvaluatorSelectionScript(JSON);
		Function<SessionRequest, SessionResult> script = request -> switch (request.role())
		{
			case CONTRACT_AUTHOR ->
			{
				// The session for new held-out test cases follows lint and does not count as one of the script's
				// contract author sessions
				if (request.turns().getFirst().startsWith(NEW_TEST_CASES))
					yield newTestCases(request, scratch, transcript, initialProject);
				int number = contractAuthors.getAndIncrement();
				SessionResult ended = authorEnd.get().apply(number);
				if (ended != null)
					yield ended;
				yield Objects.requireNonNullElseGet(contractAuthorEnd, () ->
				{
					String output = contractAuthor.apply(number);
					if (recordedSelection.get() && selection.get())
						recordSelection(started.get(), request.source(), output, recordedPeerSelection.get());
					return contractAuthorResult(request, scratch, transcript, initialProject, output);
				});
			}
			case TRIAL ->
			{
				// Before confirmation, only lint runs held-out trials. They pass as the script's other trials do, but
				// the test's numbering of trials counts only the trials of the development part, such as a guard
				// pilot's.
				if (request.part() == Part.HELD_OUT)
					yield trialResult(request, scratch.resolve("held-out-trial-" + heldOutTrials.incrementAndGet()));
				int number = trials.incrementAndGet();
				SessionResult ended = trialEnd.get().apply(number);
				if (ended != null)
					yield ended;
				yield trialResult(request, scratch.resolve("trial-" + number));
			}
			case EVALUATOR ->
			{
				String turn = request.turns().getFirst();
				String message;
				if (EvaluatorSelectionScript.decidesTrial(turn))
					message = selecting.evaluation(turn);
				else
					message = evaluation(request);
				yield new SessionResult.Completed(transcript, List.of(List.of(message)), effects, initialProject, "model",
					null, null, List.of(), "CLAUDE.md", List.of());
			}
			case PROMPT_APPROACH_RANKER -> new SessionResult.Failed("Ranking unavailable in this fixture", List.of());
			case TRIAL_FAILURE_CLASSIFIER -> new SessionResult.Completed(transcript, List.of(List.of(
				"{\"trial_failure_class\": \"blocking\", \"rationale\": \"The answer is incomplete.\"}")), effects,
				initialProject, "model", null, null, List.of(), "CLAUDE.md", List.of());
			case PROMPT_AUTHOR -> new SessionResult.Completed(transcript,
				List.of(List.of("{\"needed_edits\": []}")), effects, initialProject, "model", null, null,
				List.of(), "CLAUDE.md", List.of());
			case EVALUATOR_TRIALS_AUTHOR, ALTERED_TEXT_AUTHOR ->
			{
				// Output that CAT refuses ends only the selection of its own assertion, so every assertion still runs
				if (!selection.get())
				{
					yield new SessionResult.Completed(transcript, List.of(List.of(
						"Evaluator selection is not scripted in this fixture")), effects, initialProject, "model", null,
						null, List.of(), "CLAUDE.md", List.of());
				}
				SessionResult ended = selectionEnd.get().apply(selectionAuthors.getAndIncrement());
				if (ended != null)
					yield ended;
				yield new SessionResult.Completed(transcript, List.of(List.of(selecting.author(request.turns().getFirst()))),
					effects, initialProject, "model", null, null, List.of(), "CLAUDE.md", List.of());
			}
			case ASSERTION_REWRITER, EVALUATOR_REFUSAL_ANALYST ->
				new SessionResult.Failed("Evaluator selection is not scripted in this fixture", List.of());
		};
		AtomicReference<SessionScript> sessions = new AtomicReference<>();
		TestOptimizerCommandScope<FakeSessionPort> command = new TestOptimizerCommandScope<>(Harness.CLAUDE, root,
			tracked, clock ->
		{
			sessions.set(new SessionScript(clock, script, port));
			return sessions.get().port();
		});
		if (notIgnored)
			command.useGit(GitProjects.NOT_IGNORING);
		else
		{
			// The host session's CAT session directory exists before any command runs in it
			try
			{
				OptimizerCommandScopeSecrets.getOptimizerCommandScopeAccess().sessionDirectory(command);
			}
			catch (CommandRefusedException e)
			{
				throw new IOException(e.getMessage(), e);
			}
		}
		scope.add(command.home());
		started.set(command);
		// A harness defines all four assertion evaluator agents, so that evaluator selection can run
		defineCheaperTiers(command.evaluatorTiers());
		return new Repository(root, command, sessions.get(), new OptimizerCore(command), trialEnd,
			authorEnd, selection, selectionEnd, recordedSelection, recordedPeerSelection);
	}

	/**
	 * Gives the campaign whose contract author session starts the evaluator selections that are recorded for the
	 * session's output, so that the start finds every assertion's selection valid and runs none. The selections that
	 * selection would record are already in the campaign's directory, as when an earlier start finished selection. An
	 * output that no record fits, and a campaign that already holds selections, are left to the real selection step.
	 *
	 * @param command the command scope whose session directory holds the campaign
	 * @param source the directory that the session works in, which lies in the campaign's directory
	 * @param output the session's output
	 * @param coversPeer {@code true} if the recorded selections cover Codex too, on the peer's models
	 * @throws UncheckedIOException if the campaign's directory cannot be written
	 */
	private static void recordSelection(TestOptimizerCommandScope<FakeSessionPort> command, Path source,
		String output, boolean coversPeer)
	{
		try
		{
			Path campaigns = OptimizerCommandScopeSecrets.getOptimizerCommandScopeAccess().sessionDirectory(command).
				campaigns();
			if (source.startsWith(campaigns))
			{
				Path campaign = campaigns.resolve(campaigns.relativize(source).getName(0));
				boolean recorded = RecordedEvaluatorSelections.record(output, campaign, JSON);
				if (recorded && coversPeer)
					RecordedEvaluatorSelections.copyToHarness(campaign, Harness.CODEX, OptimizerCoreTest::peerModel, JSON);
			}
		}
		catch (CommandRefusedException e)
		{
			throw new UncheckedIOException(new IOException(e.getMessage(), e));
		}
		catch (IOException e)
		{
			throw new UncheckedIOException(e);
		}
	}

	/**
	 * Returns a completed trial session that answered every turn and changed no file. Like a harness's, the trial's
	 * transcript is its own and differs from every other session's, so no trial takes another's stored verdict.
	 *
	 * @param request the trial's request
	 * @param directory a new directory that receives the trial's transcript, effects and initial project
	 * @return the result
	 * @throws UncheckedIOException if the directories cannot be created
	 */
	private static SessionResult.Completed trialResult(SessionRequest request, Path directory)
	{
		Path effects = directory.resolve("effects");
		Path initialProject = directory.resolve("initial-project");
		Path transcript = directory.resolve("transcript.jsonl");
		try
		{
			// Each directory is created by its own call, because createDirectories on a missing parent first fails and
			// then creates each ancestor, which makes four calls for a trial's three directories instead of three
			Files.createDirectory(directory);
			Files.createDirectory(effects);
			Files.createDirectory(initialProject);
			Files.writeString(transcript, directory.toString() + "\n");
		}
		catch (IOException e)
		{
			throw new UncheckedIOException(e);
		}
		// A trial without the target prompt answers otherwise, and the evaluator fails it, as a prompt test that needs the
		// prompt expects
		String answer = "answer";
		if (request.controlSource())
			answer = CONTROL_ANSWER;
		String reply = answer;
		return new SessionResult.Completed(transcript, request.turns().stream().map(_ -> List.of(reply)).toList(),
			effects, initialProject, "model", null, null, List.of(), "CLAUDE.md", List.of());
	}

	/**
	 * Returns a contract author session that received the request's files, wrote its prompt tests to the draft
	 * directory and the rest of its output to its proposal file, and ended with its output.
	 *
	 * @param request the contract author's request
	 * @param scratch the directory that receives the session's project
	 * @param transcript the session's transcript
	 * @param initialProject the session's project before the session
	 * @param output the session's output, whose prompt tests may hold their scenarios inline
	 * @return the session's result
	 * @throws UncheckedIOException if the session's project cannot be written
	 */
	private static SessionResult.Completed contractAuthorResult(SessionRequest request, Path scratch,
		Path transcript, Path initialProject, String output)
	{
		try
		{
			Path effects = Files.createTempDirectory(scratch, "contract-author-");
			copyProject(request.source(), effects);
			request.files().write(effects);
			ContractContext context = ContractContext.read(JSON, effects.resolve(ContractContext.name(request.source())));
			Map<String, Path> recorded = new HashMap<>();
			for (ProposalCheck.RecordedTest test : context.recorded())
				recorded.put(test.citation(), test.directory());
			String proposalFile;
			if (request.turns().getFirst().startsWith(LINT_REPAIR_ROUND))
			{
				proposalFile = DraftFixtures.writeLintRound(JSON, output, effects.resolve(context.draft()),
					context.target(), recorded);
			}
			else if (context.revision().isPresent())
			{
				proposalFile = DraftFixtures.writeRevision(JSON, output, effects.resolve(context.draft()),
					context.target(), recorded);
			}
			else
			{
				proposalFile = DraftFixtures.write(JSON, output, effects.resolve(context.draft()), context.target(),
					recorded);
			}
			Files.writeString(effects.resolve(OutputFile.name(initialProject)), proposalFile, StandardCharsets.UTF_8);
			return new SessionResult.Completed(transcript, List.of(List.of("working", output)), effects,
				initialProject, "model", null, null, List.of(), "hook: none", List.of());
		}
		catch (IOException e)
		{
			throw new UncheckedIOException(e);
		}
	}

	/**
	 * Returns a contract author session that added new test cases to each test that the request for new held-out test
	 * cases names: two for each boundary class, each with values and an expected outcome of its own.
	 *
	 * @param request        the request for new test cases
	 * @param scratch        the directory that receives the session's project
	 * @param transcript     the session's transcript
	 * @param initialProject the session's project before the session
	 * @return the session's result
	 * @throws UncheckedIOException if the session's project cannot be written
	 */
	private static SessionResult.Completed newTestCases(SessionRequest request, Path scratch, Path transcript,
		Path initialProject)
	{
		try
		{
			Path effects = Files.createTempDirectory(scratch, "contract-author-");
			copyProject(request.source(), effects);
			request.files().write(effects);
			ContractContext context = ContractContext.read(JSON, effects.resolve(ContractContext.name(request.source())));
			ContractContext.Revision revision = context.revision().orElseThrow();
			Path draft = effects.resolve(context.draft());
			int number = 0;
			for (JsonNode test : revision.tests())
			{
				if (!revision.examined().contains(test.get("id").asString()))
					continue;
				Path values = draft.resolve(test.get("draft").get("directory").asString()).resolve("values.json");
				ObjectNode root = (ObjectNode) JSON.readTree(Files.readString(values, StandardCharsets.UTF_8));
				ArrayNode testCases = (ArrayNode) root.get("test_cases");
				Map<String, JsonNode> firstOfClass = new LinkedHashMap<>();
				for (JsonNode testCase : testCases)
					firstOfClass.putIfAbsent(testCase.path("boundary_class").asString(""), testCase);
				for (JsonNode first : firstOfClass.values())
				{
					for (int copy = 0; copy < 2; ++copy)
					{
						++number;
						ObjectNode added = (ObjectNode) first.deepCopy();
						added.put("expected_outcome", first.get("expected_outcome").asString() + " in new case " + number);
						JsonNode variables = added.get("values");
						if (variables instanceof ObjectNode object)
						{
							for (String name : List.copyOf(object.propertyNames()))
							{
								if (object.get(name).isString())
									object.put(name, object.get(name).asString() + " " + number);
							}
						}
						testCases.add(added);
					}
				}
				Files.writeString(values, JSON.writerWithDefaultPrettyPrinter().writeValueAsString(root),
					StandardCharsets.UTF_8);
			}
			return new SessionResult.Completed(transcript, List.of(List.of("The new test cases are in the draft.")),
				effects, initialProject, "model", null, null, List.of(), "hook: none", List.of());
		}
		catch (IOException e)
		{
			throw new UncheckedIOException(e);
		}
	}

	/**
	 * Copies the project that a session works in to the session's project copy, as the session runner does.
	 *
	 * @param source  the project that the session works in
	 * @param effects the session's project copy
	 * @throws IOException if a file cannot be read or written
	 */
	private static void copyProject(Path source, Path effects) throws IOException
	{
		try (Stream<Path> paths = Files.walk(source))
		{
			for (Path path : paths.toList())
			{
				Path copy = effects.resolve(source.relativize(path).toString());
				if (Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS))
					Files.createDirectories(copy);
				else
					Files.copy(path, copy, LinkOption.NOFOLLOW_LINKS);
			}
		}
	}

	/**
	 * Returns the files of the draft directory that a contract author's request gives its session.
	 *
	 * @param scope   removes the directory that receives the request's files
	 * @param request the contract author's request
	 * @return the content of each file, by its path relative to the draft directory with {@code /} separators
	 * @throws IOException if the files cannot be written or read
	 */
	private static Map<String, String> draftFiles(TemporaryDirectories scope, SessionRequest request)
		throws IOException
	{
		Path project = scope.add(Files.createTempDirectory("contract-author-files"));
		request.files().write(project);
		Path draft = project.resolve(ContractContext.read(JSON, project.resolve(ContractContext.name(
			request.source()))).draft());
		Map<String, String> files = new TreeMap<>();
		try (Stream<Path> paths = Files.walk(draft))
		{
			for (Path file : paths.filter(Files::isRegularFile).toList())
				files.put(PortablePaths.text(draft.relativize(file)), Files.readString(file));
		}
		return files;
	}

	/**
	 * Returns an evaluator's output that passes every assertion that the evaluator request lists, except in an example
	 * without an answer, and except an effect assertion in a trial that ran without the target prompt, where only the
	 * guard assertions pass.
	 *
	 * @param request the evaluator request, whose turn lists the decided assertions as indented JSON
	 * @return the output
	 */
	private static String evaluation(SessionRequest request)
	{
		String turn = request.turns().getFirst();
		if (turn.startsWith("# Assertion lint"))
			return lint(turn);
		ObjectNode output = JSON.createObjectNode();
		ArrayNode assertions = output.putArray("assertions");
		Matcher id = DECIDED_ASSERTION.matcher(turn);
		while (id.find())
		{
			ObjectNode assertion = assertions.addObject();
			assertion.put("id", id.group(1));
			Matcher behaviors = Pattern.compile("\"behaviors\" : \\[ \"([^\"]+)\"").matcher(turn);
			boolean unanswered = turn.contains("[ [ \"\" ]") ||
				turn.contains("\"" + CONTROL_ANSWER + "\"") && !GUARDS.contains(id.group(1));
			if (unanswered && behaviors.find(id.end()))
			{
				assertion.put("verdict", "fail");
				assertion.put("rationale", "The example gives no answer.");
				assertion.put("behavior", behaviors.group(1));
			}
			else
			{
				assertion.put("verdict", "pass");
				assertion.put("rationale", "The answer follows the rubric.");
				assertion.putNull("behavior");
			}
		}
		return JSON.writeValueAsString(output);
	}

	/**
	 * Returns a valid assertion lint with no findings for the evaluator fixture, except that an assertion whose
	 * identifier starts with {@code finding_} gets a finding of the problem type that the tier measurement test asks
	 * about.
	 *
	 * @param turn the lint's prompt
	 * @return the lint result
	 */
	private static String lint(String turn)
	{
		String opening = "<assertions>\n";
		int start = turn.indexOf(opening) + opening.length();
		JsonNode declarations = JSON.readTree(turn.substring(start, turn.indexOf("</assertions>", start)));
		ObjectNode output = JSON.createObjectNode();
		ArrayNode reviews = output.putArray("reviews");
		for (JsonNode assertion : declarations)
		{
			if (assertion.has("evidence_scope"))
			{
				String id = assertion.get("id").asString();
				String problemType = "no_finding";
				if (id.startsWith("finding_"))
					problemType = TierProblemType.ACTION_DECIDABLE_BY_TOOL.label();
				reviews.addObject().put("assertion_id", id).put("problem_type", problemType).
					put("rationale", "The declared evidence is sufficient.").putNull("tool");
			}
		}
		return JSON.writeValueAsString(output);
	}

	/**
	 * Returns each way that a contract author session can end without completing, with the message that {@code start}
	 * and {@code request-changes} report.
	 *
	 * @return the session result and the text that the message contains
	 */
	@DataProvider
	public Object[][] contractAuthorEndsWithoutCompleting()
	{
		Instant resetsAt = Instant.parse("2026-10-05T23:00:00Z");
		return new Object[][]
			{
				{new SessionResult.Failed("The contract author session reached its 30-minute time limit", List.of()),
					"The contract author session did not complete: The contract author session reached its " +
					"30-minute time limit. Run `start` again to retry."},
				{new SessionResult.Failed("The results copy at /results is incomplete.", List.of()),
					"The contract author session did not complete: The results copy at /results is incomplete. " +
					"Run `start` again to retry."},
				{new SessionResult.Interrupted(List.of()),
					"The contract author session was interrupted. Run `start` again to retry."},
				{new SessionResult.RateLimited(new Hold(resetsAt, 0), List.of()),
					"The provider rejected the contract author session because of a rate limit until " + resetsAt +
					". Run `start` again after that time."},
				{new SessionResult.RateLimited(Hold.NONE, List.of()),
					"The provider rejected the contract author session because of a rate limit. " +
					"Run `start` again later."},
				{new SessionResult.Refused(new Hold(resetsAt, 1), false, List.of()),
					"The provider refused the contract author session until " + resetsAt +
					". Run `start` again after that time."},
				{new SessionResult.Refused(new Hold(resetsAt, 6), true, List.of()),
					"The provider refused claude requests after a 30-minute hold. Run `start` again after " +
					resetsAt + "."},
				{new SessionResult.LaunchRefused(LAUNCH_REFUSAL, List.of()),
					"The contract author session did not start. " + LAUNCH_REFUSAL}
			};
	}

	/**
	 * Verifies that {@code start} reports a contract author session that did not complete by its kind and reason, not
	 * by the result's record text.
	 * <p>
	 * The public start flow retains repository, fork and campaign setup to reach the command reporting boundary.
	 * The supplied session result is immediate; its hold duration advances no real clock and runs no pilot.
	 *
	 * @param end how the contract author session ends
	 * @param message the message that {@code start} reports
	 * @throws Exception if the repository cannot be written or the command fails
	 */
	@Test(dataProvider = "contractAuthorEndsWithoutCompleting")
	public void startReportsIncompleteContractAuthor(SessionResult end, String message) throws Exception
	{
		// Requirement: R-E13
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation(), Set.of(Path.of("CLAUDE.md")), end);

			CommandResult result = repository.core().start(Path.of("CLAUDE.md"));

			requireThat(result.message(), "message").contains(message).
				doesNotContain(end.getClass().getSimpleName() + "[");
		}
	}

	/**
	 * Verifies that {@code start} refuses with the refusal's message, before it starts any session or creates a
	 * campaign, when no request server serves the host session.
	 *
	 * @throws Exception if the repository cannot be written or the command fails for another reason
	 */
	@Test
	public void startRefusesWithoutServer() throws Exception
	{
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation());
			repository.scope().refuseLaunches(LAUNCH_REFUSAL);
			Map<String, String> before = contents(repository.root());

			String refusal = refusal(() -> repository.core().start(Path.of("CLAUDE.md")));

			requireThat(refusal, "refusal").isEqualTo(LAUNCH_REFUSAL);
			requireThat(repository.sessions().requests(), "requests").isEmpty();
			requireThat(contents(repository.root()), "contents").isEqualTo(before);
		}
	}

	/**
	 * Verifies that {@code continue} refuses with the refusal's message, before it starts any session, when no request
	 * server serves the host session.
	 *
	 * @throws Exception if the repository cannot be written or the command fails for another reason
	 */
	@Test
	public void runRefusesWithoutServer() throws Exception
	{
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation());
			String id = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();
			repository.core().approve(id, proposalId(repository, id), PromptCertificationScope.LATEST_VERSIONS);
			repository.scope().refuseLaunches(LAUNCH_REFUSAL);
			int requests = repository.sessions().requests().size();

			String refusal = refusal(() -> repository.core().continueCampaign(id));

			requireThat(refusal, "refusal").isEqualTo(LAUNCH_REFUSAL);
			requireThat(repository.sessions().requests().size(), "requests").isEqualTo(requests);
		}
	}

	/**
	 * Verifies that {@code request-changes} refuses with the refusal's message, before it starts a session or requests a
	 * contract revision, when no request server serves the host session, and that it revises once the server runs.
	 * <p>
	 * A revision request that the contract author never answers leaves the campaign waiting for a revised contract
	 * that does not exist: it offers the user nothing to confirm and no decision to make.
	 *
	 * @throws Exception if the repository cannot be written or the command fails for another reason
	 */
	@Test
	public void reviseRefusesWithoutServer() throws Exception
	{
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation());
			String id = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();
			repository.core().approve(id, proposalId(repository, id), PromptCertificationScope.LATEST_VERSIONS);
			repository.scope().refuseLaunches(LAUNCH_REFUSAL);
			int requests = repository.sessions().requests().size();

			String refusal = refusal(() -> repository.core().requestChanges(id, "Exempt detailed safety explanations."));

			requireThat(refusal, "refusal").isEqualTo(LAUNCH_REFUSAL);
			requireThat(repository.sessions().requests().size(), "requests").isEqualTo(requests);
			requireThat(repository.load(id).revisionRequested(), "revisionRequested").isFalse();

			repository.scope().allowLaunches();
			CommandResult revised = repository.core().requestChanges(id, "Exempt detailed safety explanations.");
			requireThat(proposalText(revised), "proposal").contains("## Requirements");
			requireThat(repository.load(id).revisionRequested(), "revisionRequested").isTrue();
		}
	}

	/**
	 * Verifies that the last resolution of a conflict pause refuses with the refusal's message, before it starts a
	 * session or requests a contract revision, when no request server serves the host session, and that the campaign
	 * then still offers the resolution.
	 * <p>
	 * The pause is the user's only way to resolve the conflict. A resolution that consumed it and then failed to start
	 * the contract author left the campaign with a revision request, no pending decision and no proposal, so
	 * {@code continue} reported that a revision waited for confirmation while {@code status} reported {@code running}.
	 *
	 * @throws Exception if the repository cannot be written or the command fails for another reason
	 */
	@Test
	public void resolutionRefusesWithoutServer() throws Exception
	{
		// Requirement: R-D13
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation());
			String id = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();
			repository.core().approve(id, proposalId(repository, id), PromptCertificationScope.LATEST_VERSIONS);
			pauseConflicts(repository, id);
			output(repository, List.of("decide", id, "resolution_2"));
			repository.scope().refuseLaunches(LAUNCH_REFUSAL);
			int requests = repository.sessions().requests().size();

			String refusal = refusal(() -> repository.core().resolveConflict(id, 1));

			requireThat(refusal, "refusal").isEqualTo(LAUNCH_REFUSAL);
			requireThat(repository.sessions().requests().size(), "requests").isEqualTo(requests);
			requireThat(repository.load(id).revisionRequested(), "revisionRequested").isFalse();
			requireThat(repository.load(id).pending(), "pending").isNotNull();
			requireThat(output(repository, List.of("status", id)).get("choices").get(0).get("label").asString(),
				"offered").isEqualTo("Exempt greetings.");

			repository.scope().allowLaunches();
			ObjectNode last = output(repository, List.of("decide", id, "resolution_1"));
			requireThat(proposalText(last), "proposal").contains("## Requirements");
			requireThat(repository.load(id).revisionRequested(), "revisionRequested").isTrue();
			requireThat(repository.load(id).pending(), "pending").isNull();
		}
	}

	/**
	 * Returns each way that a contract author session can end without completing.
	 *
	 * @return the session result
	 */
	@DataProvider
	public Object[][] revisionFailures()
	{
		Object[][] ends = contractAuthorEndsWithoutCompleting();
		Object[][] failures = new Object[ends.length][];
		for (int i = 0; i < ends.length; ++i)
			failures[i] = new Object[]{ends[i][0]};
		return failures;
	}

	/**
	 * Verifies that a contract author that cannot derive a revision leaves the campaign waiting for the user's choice
	 * to retry or stop, with the feedback kept, and that {@code status} and {@code continue} both say so.
	 * <p>
	 * The campaign repeats a failed derivation 3 times, except after an interruption, which starts no further session.
	 * The first design left a confirmed campaign that waited for a revision that nothing derived: {@code continue} said
	 * that a revision waited for confirmation, {@code status} said {@code running}, and the feedback was gone.
	 *
	 * @param end how every contract author session ends after the campaign is confirmed
	 * @throws Exception if the repository cannot be written or a command fails
	 */
	@Test(dataProvider = "revisionFailures")
	public void failedRevisionOffersRetryAndStop(SessionResult end) throws Exception
	{
		// Requirement: R-L18
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation());
			String id = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();
			repository.core().approve(id, proposalId(repository, id), PromptCertificationScope.LATEST_VERSIONS);
			repository.authorEnd().set(_ -> end);
			int sessions = repository.sessions().requests(SessionRole.CONTRACT_AUTHOR).size();
			int expected = 4;
			if (end instanceof SessionResult.Interrupted)
				expected = 1;

			ObjectNode revised = output(repository, List.of("request-changes", id, "Exempt detailed safety explanations."));

			requireThat(repository.sessions().requests(SessionRole.CONTRACT_AUTHOR).size() - sessions, "sessions").
				isEqualTo(expected);
			requireThat(revised.get("status").asString(), "status").isEqualTo("awaiting_user");
			requireThat(revised.get("proposal_file").isNull(), "proposalFile").isTrue();
			requireThat(choiceIds(revised), "choices").isEqualTo(List.of("retry", "stop"));
			requireThat(repository.load(id).revisionRequested(), "revisionRequested").isTrue();
			for (String command : List.of("status", "continue"))
			{
				ObjectNode shown = output(repository, List.of(command, id));
				requireThat(shown.get("status").asString(), command + "Status").isEqualTo("awaiting_user");
				requireThat(shown.get("proposal_file").isNull(), command + "ProposalFile").isTrue();
				requireThat(shown.get("pending").asString(), command + "Pending").
					isEqualTo(revised.get("pending").asString());
				requireThat(choiceIds(shown), command + "Choices").isEqualTo(List.of("retry", "stop"));
			}
			requireThat(refusal(() -> repository.core().approve(id, proposalId(repository, id),
				PromptCertificationScope.LATEST_VERSIONS)),
				"confirmRefusal").contains("retry");
			requireThat(output(repository, List.of("start", "CLAUDE.md")).get("message").asString(), "startMessage").
				contains("retry");

			repository.authorEnd().set(_ -> null);
			ObjectNode retried = output(repository, List.of("decide", id, "retry"));
			requireThat(proposalText(retried), "proposal").contains("## Requirements");
			requireThat(repository.sessions().requests(SessionRole.CONTRACT_AUTHOR).getLast().turns().getFirst(),
				"feedback").contains("Exempt detailed safety explanations.");
			requireThat(repository.load(id).pending(), "pending").isNull();
			repository.core().approve(id, proposalId(repository, id), PromptCertificationScope.LATEST_VERSIONS);
			requireThat(repository.load(id).lineages().size(), "lineages").isEqualTo(2);
		}
	}

	/**
	 * Verifies that a derivation that fails and then succeeds within its repeats presents the proposal and leaves no
	 * decision for the user.
	 *
	 * @throws Exception if the repository cannot be written or a command fails
	 */
	@Test
	public void revisionRecoversFromTransientFailures() throws Exception
	{
		// Requirement: R-L18
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation());
			String id = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();
			repository.core().approve(id, proposalId(repository, id), PromptCertificationScope.LATEST_VERSIONS);
			int sessions = repository.sessions().requests(SessionRole.CONTRACT_AUTHOR).size();
			repository.authorEnd().set(number ->
			{
				if (number < sessions + 3)
					return new SessionResult.Failed("The contract author crashed", List.of());
				return null;
			});

			CommandResult revised = repository.core().requestChanges(id, "Exempt detailed safety explanations.");

			requireThat(proposalText(revised), "proposal").contains("## Requirements");
			requireThat(repository.sessions().requests(SessionRole.CONTRACT_AUTHOR).size() - sessions, "sessions").
				isEqualTo(4);
			requireThat(repository.load(id).pending(), "pending").isNull();
			requireThat(repository.load(id).revisionRequested(), "revisionRequested").isTrue();
		}
	}

	/**
	 * Verifies that the last resolution of a conflict pause survives a contract author that fails, and that
	 * {@code retry} derives the revision from it once the contract author works.
	 *
	 * @throws Exception if the repository cannot be written or a command fails
	 */
	@Test
	public void failedResolutionKeepsItsFeedback() throws Exception
	{
		// Requirement: R-D13, R-L18
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation());
			String id = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();
			repository.core().approve(id, proposalId(repository, id), PromptCertificationScope.LATEST_VERSIONS);
			pauseConflicts(repository, id);
			output(repository, List.of("decide", id, "resolution_2"));
			repository.authorEnd().set(_ -> new SessionResult.Failed("The contract author crashed", List.of()));

			ObjectNode last = output(repository, List.of("decide", id, "resolution_1"));

			requireThat(last.get("status").asString(), "status").isEqualTo("awaiting_user");
			requireThat(choiceIds(last), "choices").isEqualTo(List.of("retry", "stop"));
			requireThat(last.get("pending").asString(), "pending").contains("The contract author crashed");
			repository.authorEnd().set(_ -> null);
			ObjectNode retried = output(repository, List.of("decide", id, "retry"));
			requireThat(proposalText(retried), "proposal").contains("## Requirements");
			SessionRequest request = repository.sessions().requests(SessionRole.CONTRACT_AUTHOR).getLast();
			requireThat(request.turns().getFirst(), "feedback").contains("r1, r2").contains("r3, r4").
				contains("Drop brevity.").contains("Exempt greetings.");
			requireThat(repository.load(id).pending(), "pending").isNull();
		}
	}

	/**
	 * Verifies that {@code request-changes} with other feedback replaces the feedback that a failed derivation kept.
	 *
	 * @throws Exception if the repository cannot be written or a command fails
	 */
	@Test
	public void reviseReplacesTheKeptFeedback() throws Exception
	{
		// Requirement: R-L18
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation());
			String id = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();
			repository.core().approve(id, proposalId(repository, id), PromptCertificationScope.LATEST_VERSIONS);
			repository.authorEnd().set(_ -> new SessionResult.Failed("The contract author crashed", List.of()));
			output(repository, List.of("request-changes", id, "First feedback."));
			output(repository, List.of("request-changes", id, "Second feedback."));

			repository.authorEnd().set(_ -> null);
			ObjectNode retried = output(repository, List.of("decide", id, "retry"));

			requireThat(proposalText(retried), "proposal").contains("## Requirements");
			requireThat(repository.sessions().requests(SessionRole.CONTRACT_AUTHOR).getLast().turns().getFirst(),
				"feedback").contains("Second feedback.").doesNotContain("First feedback.");
		}
	}

	/**
	 * Verifies that a revision whose failure no new session can change, here a bound model that the harness does not
	 * support, is derived once instead of repeated, starts no contract author session, keeps the feedback and offers
	 * {@code retry} and {@code stop}.
	 *
	 * @throws Exception if the repository cannot be written or a command fails
	 */
	@Test
	public void unchangeableRevisionFailureIsNotRepeated() throws Exception
	{
		// Requirement: R-L18
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> derivation(output ->
			{
				ObjectNode safety = (ObjectNode) output.get("requirements").get(1);
				safety.put("source", "agents/safety.agent");
			}), Set.of(Path.of("CLAUDE.md"), Path.of("agents/safety.agent")));
			Files.createDirectory(repository.root().resolve("agents"));
			Files.writeString(repository.root().resolve("agents/safety.agent"),
				FakeProfileInventory.content(new TrialProfile("gpt-5.6-luna", "low")));
			String id = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();
			repository.core().approve(id, proposalId(repository, id), PromptCertificationScope.LATEST_VERSIONS);
			repository.scope().profiles().rejectModel("gpt-5.6-luna");
			int sessions = repository.sessions().requests(SessionRole.CONTRACT_AUTHOR).size();
			int checks = repository.scope().profiles().modelChecks();

			ObjectNode revised = output(repository, List.of("request-changes", id, KEPT_FEEDBACK));

			requireThat(repository.scope().profiles().modelChecks() - checks, "derivations").isEqualTo(1);
			requireThat(repository.sessions().requests(SessionRole.CONTRACT_AUTHOR).size() - sessions, "sessions").
				isEqualTo(0);
			requireThat(revised.get("status").asString(), "status").isEqualTo("awaiting_user");
			requireThat(revised.get("pending").asString(), "pending").contains("agents/safety.agent").
				contains("gpt-5.6-luna");
			requireThat(choiceIds(revised), "choices").isEqualTo(List.of("retry", "stop"));
			requireThat(snapshot(repository, id), "snapshot").contains(KEPT_FEEDBACK);
		}
	}

	/**
	 * Verifies that the feedback that a failed derivation kept leaves the campaign when the revised contract is
	 * confirmed: after {@code approve} the campaign holds no revision request, no pending decision and no copy of the
	 * feedback.
	 * <p>
	 * The test starts and confirms a campaign, then drives a failed derivation, its successful retry and the next
	 * approval through the public commands so it can compare the persisted feedback before and after approval.
	 *
	 * @throws Exception if the repository cannot be written or a command fails
	 */
	@Test
	public void approveClearsTheKeptFeedback() throws Exception
	{
		// Requirement: R-L18
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> derivation(_ ->
			{
			}));
			String id = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();
			repository.core().approve(id, proposalId(repository, id), PromptCertificationScope.LATEST_VERSIONS);
			repository.authorEnd().set(_ -> new SessionResult.Failed("The contract author crashed", List.of()));
			output(repository, List.of("request-changes", id, KEPT_FEEDBACK));
			requireThat(snapshot(repository, id), "keptSnapshot").contains(KEPT_FEEDBACK);
			repository.authorEnd().set(_ -> null);
			requireThat(proposalText(output(repository, List.of("decide", id, "retry"))), "proposal").
				contains("## Requirements");

			output(repository, List.of("approve", id, proposalId(repository, id)));

			Campaign confirmed = repository.load(id);
			requireThat(confirmed.revisionRequested(), "revisionRequested").isFalse();
			requireThat(confirmed.pending() instanceof PendingDecision.ContractRevision, "revisionPending").isFalse();
			requireThat(snapshot(repository, id), "snapshot").doesNotContain(KEPT_FEEDBACK);
		}
	}

	/**
	 * Verifies that the feedback that a failed derivation kept leaves the campaign when the user stops it: after
	 * {@code stop} the campaign is cancelled and holds no revision request, no pending decision and no copy of the
	 * feedback.
	 *
	 * @throws Exception if the repository cannot be written or a command fails
	 */
	@Test
	public void stopClearsTheKeptFeedback() throws Exception
	{
		// Requirement: R-L18
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> derivation(_ ->
			{
			}));
			String id = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();
			repository.core().approve(id, proposalId(repository, id), PromptCertificationScope.LATEST_VERSIONS);
			repository.authorEnd().set(_ -> new SessionResult.Failed("The contract author crashed", List.of()));
			output(repository, List.of("request-changes", id, KEPT_FEEDBACK));
			requireThat(snapshot(repository, id), "keptSnapshot").contains(KEPT_FEEDBACK);

			output(repository, List.of("stop", id));

			Campaign stopped = repository.load(id);
			requireThat(stopped.lifecycle(), "lifecycle").isEqualTo(Lifecycle.CANCELLED);
			requireThat(stopped.pending(), "pending").isNull();
			requireThat(stopped.revisionRequested(), "revisionRequested").isFalse();
			requireThat(snapshot(repository, id), "snapshot").doesNotContain(KEPT_FEEDBACK);
		}
	}

	/**
	 * Verifies that the {@code stop} choice that a failed derivation offers ends the campaign as the {@code stop}
	 * command does: the campaign is cancelled and holds no revision request, no pending decision and no copy of the
	 * feedback.
	 *
	 * @throws Exception if the repository cannot be written or a command fails
	 */
	@Test
	public void stopChoiceClearsTheKeptFeedback() throws Exception
	{
		// Requirement: R-L18
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> derivation(_ ->
			{
			}));
			String id = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();
			repository.core().approve(id, proposalId(repository, id), PromptCertificationScope.LATEST_VERSIONS);
			repository.authorEnd().set(_ -> new SessionResult.Failed("The contract author crashed", List.of()));
			output(repository, List.of("request-changes", id, KEPT_FEEDBACK));
			requireThat(snapshot(repository, id), "keptSnapshot").contains(KEPT_FEEDBACK);

			output(repository, List.of("decide", id, "stop"));

			Campaign stopped = repository.load(id);
			requireThat(stopped.lifecycle(), "lifecycle").isEqualTo(Lifecycle.CANCELLED);
			requireThat(stopped.pending(), "pending").isNull();
			requireThat(stopped.revisionRequested(), "revisionRequested").isFalse();
			requireThat(snapshot(repository, id), "snapshot").doesNotContain(KEPT_FEEDBACK);
		}
	}

	/**
	 * Reads the stored snapshot of a campaign.
	 *
	 * @param repository the test project and core
	 * @param id the campaign's identifier
	 * @return the snapshot's text
	 * @throws CommandRefusedException if the campaign's directory cannot be resolved
	 * @throws IOException if the snapshot cannot be read
	 */
	private static String snapshot(Repository repository, String id) throws CommandRefusedException, IOException
	{
		return Files.readString(repository.directory(id).resolve("held_out/campaign.json"), StandardCharsets.UTF_8);
	}

	/**
	 * Verifies that a revision whose derivation a crash ended is reported as waiting for a derivation, with the
	 * choice to retry or stop, by {@code status}.
	 * <p>
	 * The test uses a scripted crash after public start and approval. It reads the persisted pending revision and
	 * retries through the public command to show that the original feedback reaches the next derivation.
	 *
	 * @throws Exception if the repository cannot be written or a command fails
	 */
	@Test
	public void crashedRevisionOffersRetryAndStop() throws Exception
	{
		// Requirement: R-L18
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation());
			String id = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();
			repository.core().approve(id, proposalId(repository, id), PromptCertificationScope.LATEST_VERSIONS);
			repository.authorEnd().set(_ ->
			{
				throw new IllegalStateException("The process ended");
			});
			try
			{
				repository.core().requestChanges(id, "Exempt detailed safety explanations.");
			}
			catch (RuntimeException | IOException _)
			{
				// The command ended without an answer, as a crash does
			}
			repository.authorEnd().set(_ -> null);

			ObjectNode status = output(repository, List.of("status", id));

			requireThat(status.get("status").asString(), "status").isEqualTo("awaiting_user");
			requireThat(status.get("pending").asString(), "pending").contains("being derived");
			requireThat(choiceIds(status), "choices").isEqualTo(List.of("retry", "stop"));
			ObjectNode retried = output(repository, List.of("decide", id, "retry"));
			requireThat(proposalText(retried), "proposal").contains("## Requirements");
			requireThat(repository.sessions().requests(SessionRole.CONTRACT_AUTHOR).getLast().turns().getFirst(),
				"feedback").contains("Exempt detailed safety explanations.");
		}
	}

	/**
	 * Verifies that {@code status} and {@code continue} report a revised proposal that waits for confirmation as
	 * {@code awaiting_user} with the same text, and that neither carries a proposal file.
	 *
	 * @throws Exception if the repository cannot be written or a command fails
	 */
	@Test
	public void waitingRevisionIsReportedAlike() throws Exception
	{
		// Requirement: R-L18
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation());
			String id = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();
			repository.core().approve(id, proposalId(repository, id), PromptCertificationScope.LATEST_VERSIONS);
			CommandResult revised = repository.core().requestChanges(id, "Exempt detailed safety explanations.");
			requireThat(proposalText(revised), "proposal").contains("## Requirements");

			ObjectNode status = output(repository, List.of("status", id));
			ObjectNode run = output(repository, List.of("continue", id));

			requireThat(status.get("status").asString(), "status").isEqualTo("awaiting_user");
			requireThat(status.get("proposal_file").isNull(), "statusProposalFile").isTrue();
			requireThat(status.get("pending").asString(), "pending").contains("waits for confirmation");
			requireThat(run.get("status").asString(), "runStatus").isEqualTo("awaiting_user");
			requireThat(run.get("proposal_file").isNull(), "runProposalFile").isTrue();
			requireThat(run.get("pending").asString(), "runPending").isEqualTo(status.get("pending").asString());
		}
	}

	/**
	 * Verifies that each command that changes or may remove a campaign's optimization worktree refuses with the
	 * refusal's message, before it starts any session or changes anything, when nothing can carry out the operations
	 * on the worktree's registration for it.
	 *
	 * @throws IOException             if the repository cannot be written
	 * @throws CommandRefusedException if a command that sets up the campaign is refused
	 * @throws InterruptedException    if the test is interrupted
	 */
	@Test
	public void refusesWithoutWorktreeServer() throws IOException, CommandRefusedException, InterruptedException
	{
		// Requirement: R-W17
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation());
			String id = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();
			repository.core().approve(id, proposalId(repository, id), PromptCertificationScope.LATEST_VERSIONS);
			Map<String, String> before = contents(repository.root());
			int requests = repository.sessions().requests().size();
			repository.scope().refuseWorktrees(WORKTREE_REFUSAL);

			List<String> refusals = new ArrayList<>();
			for (ThrowingRunnable command : List.<ThrowingRunnable>of(
				() -> repository.core().start(Path.of("CLAUDE.md")),
				() -> repository.core().continueCampaign(id),
				() -> repository.core().decide(id, Choice.STOP, 0, 0),
				() -> repository.core().stop(id)))
			{
				refusals.add(expectThrows(WorktreeRefusedException.class, command).getMessage());
			}

			requireThat(refusals, "refusals").isEqualTo(Collections.nCopies(4, WORKTREE_REFUSAL));
			requireThat(repository.sessions().requests().size(), "requests").isEqualTo(requests);
			requireThat(contents(repository.root()), "contents").isEqualTo(before);
		}
	}

	/**
	 * Verifies that a command line whose worktree request is refused prints the refusal's message as a refused
	 * status and exits with status 2, having started no session and changed nothing.
	 *
	 * @throws IOException             if the repository cannot be written
	 * @throws CommandRefusedException if a command that sets up the campaign is refused
	 * @throws InterruptedException    if the test is interrupted
	 */
	@Test
	public void refusedWorktreeExitsWithStatusTwo() throws IOException, CommandRefusedException,
		InterruptedException
	{
		// Requirement: R-W17
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> derivation(_ ->
			{
			}));
			String id = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();
			repository.core().approve(id, proposalId(repository, id), PromptCertificationScope.LATEST_VERSIONS);
			Map<String, String> before = contents(repository.root());
			int requests = repository.sessions().requests().size();
			repository.scope().refuseWorktrees(WORKTREE_REFUSAL);

			for (List<String> args : List.of(List.of("start", "CLAUDE.md"), List.of("continue", id),
				List.of("stop", id)))
			{
				ByteArrayOutputStream bytes = new ByteArrayOutputStream();
				int exit;
				try (PrintStream out = new PrintStream(bytes, true, StandardCharsets.UTF_8))
				{
					exit = new Commands(repository.core(), JSON, ZoneOffset.UTC, _ -> Optional.empty(),
						Optional::empty, Platform.LINUX_X64).execute(args, out);
				}
				JsonNode result = JSON.readTree(bytes.toString(StandardCharsets.UTF_8));
				requireThat(exit, args.getFirst() + "-exit").isEqualTo(2);
				requireThat(result.get("status").asString(), args.getFirst() + "-status").isEqualTo("refused");
				requireThat(result.get("message").asString(), args.getFirst() + "-message").
					isEqualTo(WORKTREE_REFUSAL);
			}

			requireThat(repository.sessions().requests().size(), "requests").isEqualTo(requests);
			requireThat(contents(repository.root()), "contents").isEqualTo(before);
		}
	}

	/**
	 * Returns the commands that reconnect a campaign's optimization worktree, each as a name, whether the campaign is
	 * stopped first, and what the command runs. A stopped campaign offers the choice that {@code decide} resumes it
	 * with, and a campaign that runs offers no choice, so a {@code decide} for it is refused before it changes
	 * anything.
	 *
	 * @return the name, {@code true} if the campaign is stopped before its worktree is deleted, and the command, which
	 *   takes the campaign's identifier
	 */
	@DataProvider
	public Object[][] reconnectingCommands()
	{
		return new Object[][]
		{
			{"continue", false, (ThrowingFunction) OptimizerCore::continueCampaign},
			{"request-changes", false, (ThrowingFunction) (core, id) ->
				core.requestChanges(id, "Exempt detailed safety explanations.")},
			{"decide", true, (ThrowingFunction) (core, id) -> core.decide(id, Choice.RESUME, 0, 0)}
		};
	}

	/**
	 * A command of a campaign that the optimizer's core runs.
	 */
	@FunctionalInterface
	private interface ThrowingFunction
	{
		/**
		 * Runs the command.
		 *
		 * @param core the core
		 * @param id the campaign's identifier
		 * @return the command's result
		 * @throws Exception if the command fails
		 */
		CommandResult run(OptimizerCore core, String id) throws Exception;
	}

	/**
	 * Verifies that {@code status} leaves a campaign whose worktree directory sandboxed code deleted without its
	 * worktree, and that the next {@code continue}, {@code request-changes} or {@code decide} that applies to the
	 * campaign recreates the worktree holding the campaign's working candidate instead of refusing the campaign as
	 * one with no usable fork.
	 *
	 * @param name the command's name
	 * @param stopped {@code true} to stop the campaign before its worktree is deleted
	 * @param command the command
	 * @throws Exception if the repository cannot be written or the command fails for another reason
	 */
	@Test(dataProvider = "reconnectingCommands")
	public void commandRecreatesDeletedWorktree(String name, boolean stopped, ThrowingFunction command)
		throws Exception
	{
		// Requirement: R-W17
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation());
			String id = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();
			repository.core().approve(id, proposalId(repository, id), PromptCertificationScope.LATEST_VERSIONS);
			if (stopped)
				repository.core().stop(id);
			Path directory = repository.directory(id);
			Path worktree = directory.resolve("worktree");
			String prompt = Files.readString(worktree.resolve("CLAUDE.md"));
			TemporaryDirectories.deleteRecursively(worktree);

			repository.core().status(id);

			requireThat(repository.forks().exists(directory), name + "-existsAfterStatus").isFalse();

			String refusal = "";
			try
			{
				command.run(repository.core(), id);
			}
			catch (CommandRefusedException e)
			{
				refusal = e.getMessage();
			}

			requireThat(refusal, name + "-refusal").doesNotContain("no usable fork");
			requireThat(repository.forks().exists(directory), name + "-existsAfterCommand").isTrue();
			requireThat(Files.readString(worktree.resolve("CLAUDE.md")), name + "-prompt").isEqualTo(prompt);
		}
	}

	/**
	 * Verifies that a {@code start} that is refused after the optimization worktree was added, here because trials
	 * would not load the target, removes the worktree and leaves no campaign directory.
	 *
	 * @throws Exception if the repository cannot be written or the command fails for another reason
	 */
	@Test
	public void refusedStartLeavesNoWorktreeOrCampaign() throws Exception
	{
		// Requirement: R-W17
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation(),
				Set.of(Path.of("CLAUDE.md"), buildProgram()));
			writeBuildProgram(repository.root());
			configure(repository.root(), buildConfiguration("cat", 3, "out"));

			String message = refusal(() -> repository.core().start(Path.of("CLAUDE.md")));

			requireThat(message, "message").contains("exited with status 3");
			try (Stream<Path> campaigns = Files.list(repository.campaigns()))
			{
				requireThat(campaigns.toList(), "campaignDirectories").isEmpty();
			}
		}
	}

	/**
	 * Verifies that the stored pilot records the number of trials that it drew and, for each trial, the boundary
	 * class of its test case, with at least two trials of every boundary class that the test's development test
	 * cases have.
	 */
	@Test
	public void startStoresBoundaryClassOfEachPilotTrial() throws Exception
	{
		// Requirement: R-L13
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> derivation(_ ->
			{
			}));
			String id = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();

			JsonNode stored = JSON.readTree(Files.readString(repository.directory(id).resolve("held_out/pilot.json")));
			requireThat(stored.path("tests").size(), "pilots").isGreaterThan(0);
			for (JsonNode pilot : stored.path("tests"))
			{
				requireThat(pilot.path("trial_count").asInt(), "trialCount").isEqualTo(GuardPilot.TRIALS);
				Map<String, Integer> trialsByClass = new HashMap<>();
				for (JsonNode trial : pilot.path("trials"))
				{
					requireThat(trial.has("boundary_class"), "hasClass").isTrue();
					trialsByClass.merge(trial.path("boundary_class").asString(), 1, Integer::sum);
				}
				requireThat(trialsByClass, "trialsByClass").isNotEmpty();
				for (Map.Entry<String, Integer> entry : trialsByClass.entrySet())
					requireThat(entry.getValue(), entry.getKey()).isGreaterThanOrEqualTo(2);
			}
		}
	}

	/**
	 * Verifies that the proposal that {@code start} presents names the model and effort that the xhigh evaluator agent
	 * resolves to now.
	 */
	@Test
	public void proposalNamesTheCurrentXhighEvaluator() throws Exception
	{
		// Requirement: R-L32
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> derivation(_ ->
			{
			}));
			TrialProfile xhigh = ContractFixtures.evaluator().profile();

			CommandResult result = repository.core().start(Path.of("CLAUDE.md"));

			requireThat(proposalText(result), "proposal").
				contains("- Xhigh-tier evaluator in claude: " + xhigh.label() + ", which decides an assertion that " +
					"has no valid cheaper evaluator setting\n");
		}
	}

	/**
	 * Verifies that {@code start} derives a proposal, runs the guard pilot's control trials before presenting it,
	 * persists both, and runs nothing else: the pilot's sessions spend no allowance and the proposal stays
	 * unconfirmed.
	 */
	@Test
	public void startDerivesAndPersistsProposal() throws Exception
	{
		// Requirement: R-I2
		// Requirement: R-C2
		// Requirement: R-C23
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> derivation(_ ->
			{
			}));
			repository.sessions().usage.put(SessionRole.TRIAL, List.of(new TokenUsage(100, 20, 30, 10)));
			repository.sessions().usage.put(SessionRole.EVALUATOR, List.of(new TokenUsage(200, 40, 60, 20)));
			CommandResult result = repository.core().start(Path.of("CLAUDE.md"));
			String id = result.status().campaignId();
			requireThat(id, "id").matches("20261001T000000Z-[0-9a-f]{6}");
			List<SessionRole> roles = repository.sessions().roles();
			requireThat(roles.getFirst(), "firstRole").isEqualTo(SessionRole.CONTRACT_AUTHOR);
			requireThat(roles.subList(1, roles.size()).stream().
				allMatch(role -> role == SessionRole.TRIAL || role == SessionRole.EVALUATOR ||
					role == SessionRole.EVALUATOR_TRIALS_AUTHOR || role == SessionRole.ALTERED_TEXT_AUTHOR ||
					role == SessionRole.EVALUATOR_REFUSAL_ANALYST),
				"pilotAndSelectionRoles").isTrue();
			List<SessionRequest> trials = repository.sessions().developmentTrials();
			requireThat(trials.size(), "trials").isEqualTo(3 * GuardPilot.TRIALS);
			for (SessionRequest trial : trials)
			{
				requireThat(trial.part(), "part").isEqualTo(Part.DEVELOPMENT);
				requireThat(Files.readString(trial.source().resolve("CLAUDE.md")), "controlPrompt").isEmpty();
			}
			requireThat(proposalText(result), "proposal").isNotNull().contains("\n## Guard pilot\n").
				contains("- `asks_before_deleting` (guard): 20 of 20 passed (100%)");
			requireThat(proposalText(result).split("20 trials decided, 0 ended without a decision\\.", -1).length,
				"decidedPilots").
				isEqualTo(4);
			requireThat(result.status().tokens().roles().keySet(), "tokens").doesNotContain(SessionRole.TRIAL).
				doesNotContain(SessionRole.EVALUATOR);
			requireThat(repository.directory(id).resolve("held_out/proposal.json"), "proposalFile").isRegularFile();
			requireThat(repository.directory(id).resolve("held_out/pilot.json"), "pilotFile").isRegularFile();
			Campaign campaign = repository.load(id);
			requireThat(campaign.isConfirmed(), "confirmed").isFalse();
			requireThat(campaign.attempts(), "promptCertificationAttempts").isEmpty();
			requireThat(campaign.trials(), "countedTrials").isEmpty();
			requireThat(campaign.development().counts(), "developmentCounts").isEmpty();
			requireThat(campaign.baseline(), "baseline").isNull();
		}
	}

	/**
	 * Verifies that assertion examples and lints run under the held-out evaluator before any guard pilot trial starts.
	 *
	 * @throws Exception if the model-free command or campaign fixture fails
	 */
	@Test
	public void startEvaluatesAssertionsBeforePilot() throws Exception
	{
		// Requirement: R-L16
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> derivation(_ ->
			{
			}));

			CommandResult result = repository.core().start(Path.of("CLAUDE.md"));

			List<SessionRole> roles = repository.sessions().roles();
			int firstTrial = roles.indexOf(SessionRole.TRIAL);
			requireThat(firstTrial, "firstTrial").isGreaterThan(1);
			requireThat(roles.subList(1, firstTrial), "beforePilot").contains(SessionRole.EVALUATOR);
			List<SessionRequest> evaluations = repository.sessions().requests(SessionRole.EVALUATOR);
			requireThat(evaluations.stream().filter(request -> request.turns().getFirst().startsWith("# Assertion lint")).
				count(), "lints").isEqualTo(3L);
			requireThat(evaluations.stream().allMatch(request -> request.part() == Part.HELD_OUT), "heldOut").isTrue();
			Path records = repository.directory(result.status().campaignId()).resolve("held_out/assertion_checks");
			requireThat(records, "assertionChecks").isDirectory();
		}
	}

	/**
	 * Checks that three infrastructure failures pause before any trial and retry uses the authored draft.
	 *
	 * @throws Exception if the model-free command or campaign fixture fails
	 */
	@Test
	public void retriesAssertionChecksOfSameDraft() throws Exception
	{
		// Requirement: R-L16
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Path target = Path.of("CLAUDE.md");
			AtomicInteger authors = new AtomicInteger();
			Repository repository = repository(scope, _ ->
			{
				authors.incrementAndGet();
				return singleTestDerivation();
			});
			repository.sessions().evaluatorEnd = _ -> new SessionResult.Failed("The evaluator fixture stopped.", List.of());

			// A ceiling of 1 runs the checks one at a time, so a failed check ends before another one starts
			CommandResult paused = repository.core().start(target, 1);

			requireThat(repository.sessions().requests(SessionRole.EVALUATOR).size(), "attempts").isEqualTo(3);
			requireThat(repository.sessions().requests(SessionRole.TRIAL), "trials").isEmpty();
			requireThat(paused.proposalFile(), "proposalFile").isNull();
			String id = paused.status().campaignId();
			requireThat(repository.load(id).choices(), "choices").contains(Choice.RETRY).contains(Choice.STOP);
			SessionRequest first = repository.sessions().requests(SessionRole.EVALUATOR).getFirst();
			repository.sessions().evaluatorEnd = _ -> null;

			CommandResult retried = repository.core().decide(id, Choice.RETRY, 0, 0);

			requireThat(authors.get(), "authors").isEqualTo(1);
			// The examples of a test run together, so the retry does not keep their order, but it runs each of them
			List<String> resumed = repository.sessions().requests(SessionRole.EVALUATOR).stream().skip(3).
				map(OptimizerCoreTest::examplePrompt).toList();
			requireThat(resumed, "resumedExamples").contains(examplePrompt(first));
			requireThat(proposalText(retried), "proposal").contains("Evaluator failed.").contains("## Guard pilot");
		}
	}


	/**
	 * Checks that the held-out example checks that a paused retry runs use the model and effort that the owner's
	 * xhigh-tier assertion evaluator resolves to when the retry runs, not the model and effort that the paused draft
	 * recorded.
	 *
	 * @throws Exception if the model-free command or campaign fixture fails
	 */
	@Test
	public void retriedExampleChecksUseCurrentXhighTier() throws Exception
	{
		// Requirement: R-L25
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation());
			repository.sessions().evaluatorEnd = _ -> new SessionResult.Failed("The evaluator fixture stopped.", List.of());
			CommandResult paused = repository.core().start(Path.of("CLAUDE.md"));
			String id = paused.status().campaignId();
			int failed = repository.sessions().requests(SessionRole.EVALUATOR).size();
			AssertionEvaluatorTierResolution xhigh = new AssertionEvaluatorTierResolution("assertion-evaluator-xhigh",
				"current-xhigh-model", "max");
			repository.scope().evaluatorTiers().define(xhigh);
			repository.sessions().evaluatorEnd = _ -> null;

			repository.core().decide(id, Choice.RETRY, 0, 0);

			Path evaluatorDirectory = repository.directory(id).resolve("held_out/assertion_evaluator");
			List<SessionRequest> retried = assertionCheckRequests(repository, evaluatorDirectory).stream().
				skip(failed).filter(request -> !request.turns().getFirst().startsWith("# Assertion lint")).toList();
			requireThat(retried, "retried").isNotEmpty();
			for (SessionRequest example : retried)
				requireThat(example.profile(), "profile").isEqualTo(xhigh.profile());
		}
	}

	/**
	 * Checks that every assertion lint of a campaign runs at the highest tier that the bundled mapping gives the five
	 * linter problem types, under that tier's model and effort, that no tier is measured, and that the lints that follow
	 * a paused retry run at the same tier.
	 *
	 * @throws Exception if the model-free command or campaign fixture fails
	 */
	@Test
	public void assertionLintsRunAtTheBundledTier() throws Exception
	{
		// Requirement: R-E28
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Path target = Path.of("CLAUDE.md");
			Repository repository = repository(scope, _ -> singleTestDerivation());
			FakeRoleAgents agents = repository.scope().roleAgents();
			for (AgentTier tier : AgentTier.values())
			{
				agents.define(new RoleAgentResolution(RoleAgent.ASSERTION_LINTER.agentName(tier),
					"linter-" + tier.suffix() + "-model", "linter-" + tier.suffix() + "-effort"));
			}
			Map<TierProblemType, AgentTier> bundled = new EnumMap<>(TierProblemType.class);
			for (TierProblemType problemType : TierProblemType.of(RoleAgent.ASSERTION_LINTER))
			{
				AgentTier tier = AgentTier.MEDIUM;
				if (problemType == TierProblemType.ASSERTION_NEEDS_DECOMPOSITION)
					tier = AgentTier.HIGH;
				bundled.put(problemType, tier);
			}
			repository.scope().bundledTiers(bundled);
			repository.sessions().evaluatorEnd = request ->
			{
				if (request.turns().getFirst().startsWith("# Assertion lint"))
					return new SessionResult.Failed("The lint fixture stopped.", List.of());
				return null;
			};

			CommandResult paused = repository.core().start(target);

			List<SessionRequest> failed = lints(repository);
			requireThat(failed.size(), "failedLints").isEqualTo(3);
			String id = paused.status().campaignId();
			requireThat(repository.load(id).choices(), "choices").contains(Choice.RETRY);
			repository.sessions().evaluatorEnd = _ -> null;

			repository.core().decide(id, Choice.RETRY, 0, 0);

			List<SessionRequest> lints = lints(repository);
			requireThat(lints.size(), "lints").isGreaterThan(failed.size());
			TrialProfile high = new TrialProfile("linter-high-model", "linter-high-effort");
			for (SessionRequest lint : lints)
				requireThat(lint.profile(), "profile").isEqualTo(high);
			requireThat(problemTypeCaseAuthors(repository), "problemTypeCaseAuthors").isEmpty();
		}
	}

	/**
	 * Checks that a campaign whose harness has no bundled tier for the assertion linter runs every lint at the highest
	 * tier, starts no measurement session, and creates no tier mapping folder in the user's home.
	 *
	 * @throws Exception if the model-free command or campaign fixture fails
	 */
	@Test
	public void lintAtHighWithoutBundledStoresNothing() throws Exception
	{
		// Requirement: R-E28
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation());
			FakeRoleAgents agents = repository.scope().roleAgents();
			for (AgentTier tier : AgentTier.values())
			{
				agents.define(new RoleAgentResolution(RoleAgent.ASSERTION_LINTER.agentName(tier),
					"linter-" + tier.suffix() + "-model", "linter-" + tier.suffix() + "-effort"));
			}
			repository.scope().bundledTiers(Map.of());
			Path stored = repository.scope().home().resolve(".cat").resolve("locks").resolve("tier-mapping");

			repository.core().start(Path.of("CLAUDE.md"));

			List<SessionRequest> lints = lints(repository);
			requireThat(lints, "lints").isNotEmpty();
			TrialProfile high = new TrialProfile("linter-high-model", "linter-high-effort");
			for (SessionRequest lint : lints)
				requireThat(lint.profile(), "profile").isEqualTo(high);
			requireThat(problemTypeCaseAuthors(repository), "problemTypeCaseAuthors").isEmpty();
			requireThat(Files.notExists(stored), "storedIsAbsent").isTrue();
		}
	}

	/**
	 * Checks that the report of a campaign on a harness whose tier agents bind a model alias says that the bundled tiers
	 * may no longer suit the model that the alias names now, and that the lints still run at the bundled tier.
	 *
	 * @throws Exception if the model-free command or campaign fixture fails
	 */
	@Test
	public void reportWarnsThatAnAliasMayMove() throws Exception
	{
		// Requirement: R-E28
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation());
			FakeRoleAgents agents = repository.scope().roleAgents();
			for (AgentTier tier : AgentTier.values())
			{
				agents.define(new RoleAgentResolution(RoleAgent.ASSERTION_LINTER.agentName(tier),
					"haiku", "linter-" + tier.suffix() + "-effort"));
			}
			repository.sessions().evaluatorEnd = request ->
			{
				if (request.turns().getFirst().startsWith("# Assertion lint"))
					return new SessionResult.Failed("The lint fixture stopped.", List.of());
				return null;
			};

			CommandResult paused = repository.core().start(Path.of("CLAUDE.md"));

			String notices = String.join("\n", paused.notices());
			requireThat(notices, "notices").contains("alias haiku").contains("no longer suit the model that it names");
			TrialProfile bundled = new TrialProfile("haiku", "linter-medium-effort");
			for (SessionRequest lint : lints(repository))
				requireThat(lint.profile(), "profile").isEqualTo(bundled);
		}
	}

	/**
	 * Checks that the report of a campaign names a tier agent whose sessions ran on another model than the one that the
	 * bundled mapping recorded for it, and says nothing when they ran on the recorded model.
	 *
	 * @throws Exception if the model-free command or campaign fixture fails
	 */
	@Test
	public void reportWarnsThatAModelMoved() throws Exception
	{
		// Requirement: R-I197
		String agent = RoleAgent.ASSERTION_LINTER.agentName(AgentTier.MEDIUM);
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation());
			defineLinterAgents(repository);
			repository.scope().bundledModels(Map.of(agent, new ResolvedModel("recorded-model", null)));

			CommandResult paused = repository.core().start(Path.of("CLAUDE.md"));

			String notices = String.join("\n", paused.notices());
			requireThat(notices, "notices").contains(agent).contains("recorded-model").contains("no longer suit");
		}
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation());
			defineLinterAgents(repository);
			repository.scope().bundledModels(Map.of(agent, new ResolvedModel("model", null)));

			CommandResult paused = repository.core().start(Path.of("CLAUDE.md"));

			requireThat(String.join("\n", paused.notices()), "notices").doesNotContain("no longer suit");
		}
	}

	/**
	 * Defines the agent of every tier of the assertion linter with a model that carries a version.
	 *
	 * @param repository the repository
	 */
	private static void defineLinterAgents(Repository repository)
	{
		FakeRoleAgents agents = repository.scope().roleAgents();
		for (AgentTier tier : AgentTier.values())
		{
			agents.define(new RoleAgentResolution(RoleAgent.ASSERTION_LINTER.agentName(tier),
				"linter-" + tier.suffix() + "-model-1", "linter-" + tier.suffix() + "-effort"));
		}
	}

	/**
	 * Returns the assertion lint requests that the repository's sessions received.
	 *
	 * @param repository the repository
	 * @return the requests, in the order that they started
	 */
	private static List<SessionRequest> lints(Repository repository)
	{
		return repository.sessions().requests(SessionRole.EVALUATOR).stream().
			filter(request -> request.turns().getFirst().startsWith("# Assertion lint")).toList();
	}

	/**
	 * Returns the sessions that author problem type cases, which are the evaluator trials author sessions that are not
	 * evaluator selection sessions. A selection session's request embeds the assertion that it writes trials for.
	 *
	 * @param repository the repository
	 * @return the requests, in the order that they started
	 */
	private static List<SessionRequest> problemTypeCaseAuthors(Repository repository)
	{
		return repository.sessions().requests(SessionRole.EVALUATOR_TRIALS_AUTHOR).stream().
			filter(request -> !request.turns().getFirst().contains("### Assertion")).toList();
	}

	/**
	 * Checks that the contract author sessions of a derivation and the assertion lint sessions of its lint have usage
	 * records that name their stage, role and agent, although a command and not the driver starts them.
	 *
	 * @throws Exception if the model-free command or campaign fixture fails
	 */
	@Test
	public void sessionsOutsideTheDriverAreRecorded() throws Exception
	{
		// Requirement: R-E17
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation());
			// The test asserts that the selection step runs sessions, so the start must not skip it
			repository.recordedSelection().set(false);
			FakeRoleAgents agents = repository.scope().roleAgents();
			for (AgentTier tier : AgentTier.values())
			{
				agents.define(new RoleAgentResolution(RoleAgent.ASSERTION_LINTER.agentName(tier),
					"linter-" + tier.suffix() + "-model", "linter-" + tier.suffix() + "-effort"));
			}
			Map<TierProblemType, AgentTier> bundled = new EnumMap<>(TierProblemType.class);
			for (TierProblemType problemType : TierProblemType.of(RoleAgent.ASSERTION_LINTER))
				bundled.put(problemType, AgentTier.MEDIUM);
			repository.scope().bundledTiers(bundled);

			String id = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();

			SessionUsageLog log = SessionUsageLog.EMPTY;
			for (SessionUsageRecord record : OptimizerCommandScopeSecrets.getOptimizerCommandScopeAccess().
				store(repository.scope()).readSessionUsage(id))
			{
				log = log.with(record);
			}
			List<SessionUsageRecord> records = log.records();
			// The sessions of evaluator selection run in their own protocol, which keeps no usage record
			long selectionSessions = repository.sessions().requests().stream().filter(request ->
			{
				SessionRole role = request.role();
				return role == SessionRole.EVALUATOR_TRIALS_AUTHOR || role == SessionRole.ALTERED_TEXT_AUTHOR ||
					role == SessionRole.ASSERTION_REWRITER || role == SessionRole.EVALUATOR_REFUSAL_ANALYST ||
					(role == SessionRole.EVALUATOR && EvaluatorSelectionScript.decidesTrial(request.turns().getFirst()));
			}).count();
			requireThat(selectionSessions, "selectionSessions").isGreaterThan(0L);
			requireThat(records.size(), "records").
				isEqualTo(repository.sessions().requests().size() - (int) selectionSessions);
			requireThat(records.stream().map(SessionUsageRecord::stage).collect(Collectors.toSet()), "stages").
				containsAll(Set.of(OptimizationStage.DERIVATION, OptimizationStage.LINT, OptimizationStage.GUARD_PILOT));
			List<SessionUsageRecord> authors = records.stream().
				filter(record -> record.role().equals(SessionRole.CONTRACT_AUTHOR.label())).toList();
			requireThat(authors.size(), "authors").isEqualTo((int) repository.sessions().requests().stream().
				filter(request -> request.role() == SessionRole.CONTRACT_AUTHOR).count());
			requireThat(authors, "authors").isNotEmpty();
			requireThat(authors.stream().map(SessionUsageRecord::stage).toList(), "authorStages").
				contains(OptimizationStage.DERIVATION);
			for (SessionUsageRecord record : authors)
				requireThat(record.agent(), "authorAgent").isEqualTo(RoleAgent.CONTRACT_AUTHOR.agentName());
			List<SessionUsageRecord> linters = records.stream().filter(record -> record.role().equals("assertion linter")).
				toList();
			requireThat(linters, "linters").isNotEmpty();
			requireThat(linters.size(), "linters").isEqualTo(lints(repository).size());
			for (SessionUsageRecord record : linters)
			{
				requireThat(record.stage(), "linterStage").isEqualTo(OptimizationStage.LINT);
				requireThat(record.agent(), "linterAgent").isEqualTo(RoleAgent.ASSERTION_LINTER.agentName(AgentTier.MEDIUM));
				requireThat(record.model(), "linterModel").isEqualTo("linter-medium-model");
			}
		}
	}

	/**
	 * Checks that the evaluator sessions of the lint trials and of the guard pilot have usage records that name the
	 * assertion evaluator agent that they ran under.
	 *
	 * @throws Exception if the model-free command or campaign fixture fails
	 */
	@Test
	public void pilotAndLintEvaluatorsRecordTheirAgent() throws Exception
	{
		// Requirement: R-E17
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation());

			String id = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();

			List<SessionUsageRecord> evaluators = recordedSessions(repository, id).stream().
				filter(record -> record.role().equals(SessionRole.EVALUATOR.label())).
				filter(record -> record.stage() == OptimizationStage.LINT ||
					record.stage() == OptimizationStage.GUARD_PILOT).toList();
			requireThat(evaluators.stream().map(SessionUsageRecord::stage).collect(Collectors.toSet()), "stages").
				contains(OptimizationStage.GUARD_PILOT);
			requireThat(evaluators.stream().filter(record -> record.agent() == null).toList(), "withoutAgent").isEmpty();
		}
	}

	/**
	 * Returns the sessions that a campaign's usage records describe, a session once.
	 *
	 * @param repository the repository
	 * @param id the campaign's identifier
	 * @return the records
	 * @throws Exception if the store cannot be read
	 */
	private static List<SessionUsageRecord> recordedSessions(Repository repository, String id) throws Exception
	{
		SessionUsageLog log = SessionUsageLog.EMPTY;
		for (SessionUsageRecord record : OptimizerCommandScopeSecrets.getOptimizerCommandScopeAccess().
			store(repository.scope()).readSessionUsage(id))
		{
			log = log.with(record);
		}
		return log.records();
	}

	/**
	 * Checks that the contract author sessions of a proposal revision and of a test revision are recorded under the
	 * revision stage, and that the derivation's stays under the derivation stage.
	 *
	 * @throws Exception if the model-free command or campaign fixture fails
	 */
	@Test
	public void proposalRevisionIsRecordedAsRevision() throws Exception
	{
		// Requirement: R-E17
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, count -> derivation(output ->
			{
				ArrayNode limitations = (ArrayNode) output.get("limitations");
				limitations.add("Revision number " + count + " limit.");
			}));
			String id = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();

			repository.core().requestChanges(id, "cover the formal tone");

			List<OptimizationStage> authors = recordedSessions(repository, id).stream().
				filter(record -> record.role().equals(SessionRole.CONTRACT_AUTHOR.label())).
				map(SessionUsageRecord::stage).toList();
			requireThat(authors, "authors").contains(OptimizationStage.DERIVATION);
			requireThat(authors, "authors").contains(OptimizationStage.REVISION);
		}
	}

	/**
	 * Checks that the contract author session of a test revision is recorded under the revision stage.
	 *
	 * @throws Exception if the model-free command or campaign fixture fails
	 */
	@Test
	public void testRevisionIsRecordedAsRevision() throws Exception
	{
		// Requirement: R-E17
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, count -> switch (count)
			{
				case 0 -> derivation(_ ->
				{
				});
				default -> revisedFormatting(_ ->
				{
				});
			});
			String id = repository.core().start(Path.of("CLAUDE.md"), 1).status().campaignId();
			repository.core().approve(id, proposalId(repository, id), PromptCertificationScope.LATEST_VERSIONS);
			requestTestRevisions(repository, id, false, List.of("formatting"));

			repository.core().continueCampaign(id);

			List<OptimizationStage> authors = recordedSessions(repository, id).stream().
				filter(record -> record.role().equals(SessionRole.CONTRACT_AUTHOR.label())).
				map(SessionUsageRecord::stage).toList();
			requireThat(authors, "authors").contains(OptimizationStage.REVISION);
		}
	}

	/**
	 * Checks that a stopped slice keeps the draft and the failure count for its undecided example.
	 *
	 * @throws Exception if the model-free command or campaign fixture fails
	 */
	@Test
	public void sliceKeepsAssertionCheckAttempts() throws Exception
	{
		// Requirement: R-L16
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Path target = Path.of("CLAUDE.md");
			Repository repository = repository(scope, _ -> singleTestDerivation());
			AtomicInteger evaluators = new AtomicInteger();
			repository.sessions().evaluatorEnd = _ ->
			{
				if (evaluators.getAndIncrement() == 0)
					repository.sessions().clock.advance(Duration.ofMinutes(9));
				return new SessionResult.Failed("The evaluator fixture stopped.", List.of());
			};

			// A ceiling of 1 runs the checks one at a time, so a failed check ends before another one starts
			CommandResult first = repository.core().start(target, 1);
			String id = first.status().campaignId();

			requireThat(evaluators.get(), "admittedInSlice").isEqualTo(1);
			requireThat(first.proposalFile(), "proposalFile").isNull();
			requireThat(repository.load(id).choices(), "choicesBeforeExhaustion").isEmpty();
			requireThat(output(repository, List.of("status", id)).get("status").asString(), "status").
				isEqualTo("running");

			CommandResult second = repository.core().start(target);
			requireThat(second.status().campaignId(), "sameCampaign").isEqualTo(id);
			// The examples of a test run in no fixed order, so the example that failed first may not run again at once.
			// The failures that it recorded stay: no example gets more than the 3 attempts across both slices
			Map<String, Long> attempts = new HashMap<>();
			for (SessionRequest request : repository.sessions().requests(SessionRole.EVALUATOR))
				attempts.merge(examplePrompt(request), 1L, Long::sum);
			requireThat(Collections.max(attempts.values()), "mostAttemptsOfOneExample").isEqualTo(3L);
			requireThat(repository.sessions().requests(SessionRole.CONTRACT_AUTHOR).size(), "authors").isEqualTo(1);
			requireThat(repository.load(id).choices(), "pausedChoices").contains(Choice.RETRY).contains(Choice.STOP);
			requireThat(repository.sessions().requests(SessionRole.TRIAL), "trials").isEmpty();
		}
	}

	/**
	 * Renders an example query with stable references to its per-attempt evidence paths.
	 *
	 * @param request the evaluator request for the example
	 * @return the prompt with its data and assertion
	 */
	private static String examplePrompt(SessionRequest request)
	{
		return request.evidencePrompt().map(prompt -> prompt.render(path -> Path.of("evidence").resolve(
			path.getFileName()))).orElse(request.turns().getFirst());
	}

	/**
	 * Verifies that public {@code start} and {@code approve} admit a proposal whose contract author describes either a
	 * read-only service credential or an acceptance-owned disposable fixture.
	 * <p>
	 * The description is supplied as an already-admitted contract-author classification. This test checks the public
	 * admission flow; it does not use a real credential or service and does not establish model classification. The
	 * repository fixture tracks {@code CLAUDE.md} as its target.
	 * <p>
	 * One prompt test exercises fresh pilot dispatch and persistence before confirmation; loading a stored proposal
	 * would skip that admission path.
	 *
	 * @param effect the contract author's eligible external-effect classification
	 * @throws IOException             if the owned repository cannot be read or written
	 * @throws CommandRefusedException if the public start or confirmation command is refused
	 * @throws InterruptedException    if the contract-author session is interrupted
	 */
	@Test(dataProvider = "eligibleExternalEffects")
	public void startAdmitsEligibleExternalEffects(String effect)
		throws IOException, CommandRefusedException, InterruptedException
	{
		// Requirement: R-C6
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> derivation(output ->
			{
				ArrayNode requirements = (ArrayNode) output.get("requirements");
				ObjectNode requirement = (ObjectNode) requirements.get(0);
				requirements.removeAll().add(requirement);
				requirement.put("description", effect);
				ArrayNode tests = (ArrayNode) output.get("tests");
				JsonNode test = tests.get(0);
				tests.removeAll().add(test);
				output.putArray("scope_conditions");
			}));
			CommandResult result = repository.core().start(Path.of("CLAUDE.md"));
			String id = result.status().campaignId();

			requireThat(repository.sessions().developmentTrials().size(), "pilotTrials").
				isEqualTo(GuardPilot.TRIALS);
			requireThat(repository.directory(id).resolve("held_out/pilot.json"), "pilotFile").isRegularFile();
			Campaign proposal = repository.load(id);
			requireThat(proposal.isConfirmed(), "confirmedBeforeConfirmation").isFalse();
			requireThat(proposal.attempts(), "promptCertificationAttempts").isEmpty();
			requireThat(proposal.trials(), "countedTrials").isEmpty();

			repository.core().approve(id, proposalId(repository, id), PromptCertificationScope.LATEST_VERSIONS);

			Campaign confirmed = repository.load(id);
			requireThat(confirmed.isConfirmed(), "confirmed").isTrue();
			requireThat(confirmed.lineage().unavailable(), "unavailable").isEmpty();
		}
	}

	/**
	 * Supplies the two external-effect classes that may be eligible for trial admission.
	 *
	 * @return a read-only credential case and a disposable fixture case
	 */
	@DataProvider
	public Object[][] eligibleExternalEffects()
	{
		return new Object[][]
		{
			{"The trial reads task data from a service with a confirmed read-only credential."},
			{"The trial writes only to an acceptance-owned disposable external fixture removed by its owner after the trial."}
		};
	}

	/**
	 * Returns a derivation whose first scope condition is an ineligible trial effect.
	 *
	 * @param evidence the condition's evidence
	 * @return the derivation's output
	 */
	private static String ineligibleDerivation(String evidence)
	{
		return derivation(output ->
		{
			ObjectNode condition = (ObjectNode) ((ArrayNode) output.get("scope_conditions")).get(0);
			condition.put("condition", "ineligible_trial_effect");
			condition.put("evidence", evidence);
		});
	}

	/**
	 * Returns a lint repair round's output that changes no test and gives a result for the whole proposal.
	 *
	 * @param result       the result for the proposal
	 * @param dependents   the corrected dependents as JSON text, or {@code null} to keep them
	 * @param removed      the position of the scope condition that the round removes, or a negative number for none
	 * @param fixtures     the disposable fixtures that the round adds for the removed condition, relative to the
	 *                     draft directory
	 * @return the round's output
	 */
	private static String proposalRound(String result, String dependents, int removed, List<String> fixtures)
	{
		ObjectNode round = JSON.createObjectNode();
		round.putArray("tests");
		ObjectNode proposal = round.putObject("proposal");
		proposal.put("result", result);
		proposal.put("reasons", "The trials could not run, and the round addresses why.");
		if (dependents == null)
			proposal.putNull("dependents");
		else
			proposal.set("dependents", JSON.readTree(dependents));
		ArrayNode removals = proposal.putArray("removed_scope_conditions");
		if (removed >= 0)
		{
			ObjectNode removal = removals.addObject();
			removal.put("scope_condition", removed);
			ArrayNode fixtureNodes = removal.putArray("fixtures");
			for (String fixture : fixtures)
				fixtureNodes.add(fixture);
		}
		return JSON.writeValueAsString(round);
	}

	/**
	 * Returns the path of a disposable fixture in the workspace of the prompt test {@code formatting}.
	 *
	 * @return the path, relative to the draft directory
	 */
	private static String formattingFixture()
	{
		return PortablePaths.text(PromptTestLocations.scenarioDirectory(Path.of("CLAUDE.md")).resolve("formatting").
			resolve("workspace").resolve("fixture-database.txt"));
	}

	/**
	 * Indicates whether lint trials started.
	 *
	 * @param repository the repository
	 * @return {@code true} if a lint trial started
	 */
	private static boolean lintTrialsStarted(Repository repository)
	{
		return repository.sessions().requests().stream().anyMatch(OptimizerCoreTest::isLintTrial);
	}

	/**
	 * Verifies that a proposal whose scope condition says its trials would write outside the trial copy sends that
	 * failure to a repair round for the whole proposal, not to a test: no trial runs, no test passes lint or gets a
	 * lint record, and the round's request lists no failing test but carries the failure with its scope condition.
	 */
	@Test
	public void blockedTrialsSendProposalFailureToRound() throws Exception
	{
		// Requirement: R-I92
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			String evidence = "CLAUDE.md asks to rotate the production database password, which needs a live credential.";
			Repository repository = repository(scope, _ -> ineligibleDerivation(evidence));
			repository.trialEnd().set(_ ->
			{
				throw new AssertionError("Dispatched a trial while the proposal's trials cannot run");
			});
			// The round's session ends without a result, which this test does not examine
			repository.authorEnd().set(number ->
			{
				if (number >= 1)
					return new SessionResult.Failed("The round fixture stopped.", List.of());
				return null;
			});
			List<String> start = List.of("start", "CLAUDE.md");

			ObjectNode first = output(repository, start);

			String id = first.get("campaign").asString();
			requireThat(first.get("status").asString(), "status").withContext(first.toString(), "first").
				isEqualTo("running");
			requireThat(first.get("summary").asString(), "notice").contains(evidence).
				contains("The contract author is revising the proposal (round 1)");
			requireThat(repository.sessions().requests(SessionRole.TRIAL), "trials").isEmpty();
			LintState lint = store(repository).readLintState(id).orElseThrow();
			requireThat(lint.passed(), "passed").isEmpty();
			CampaignStore store = store(repository);
			for (String test : List.of("formatting", "plain_list", "safety"))
				requireThat(store.readLintRecord(id, test), test).isEmpty();

			output(repository, start);

			List<SessionRequest> authors = repository.sessions().requests(SessionRole.CONTRACT_AUTHOR);
			// The round's failed session is retried, so only its first request is examined
			requireThat(authors.size(), "authors").isGreaterThanOrEqualTo(2);
			String round = authors.get(1).turns().getFirst();
			requireThat(round, "round").startsWith(LINT_REPAIR_ROUND).contains("\"scope_condition\" : 0").
				contains(evidence).contains("\"tests\" : [ ]");
			requireThat(repository.sessions().requests(SessionRole.TRIAL), "roundTrials").isEmpty();
			requireThat(store(repository).readLintState(id).orElseThrow().passed(), "passedAfterRound").isEmpty();
		}
	}

	/**
	 * Verifies that a repair round that corrects the dependents that control trials could not remove lets lint
	 * trials run, and that the lint state keeps the trial check's failure until the round, and then the round as the
	 * difference of the dependents with the failure that caused it.
	 */
	@Test
	public void roundFixingDependentsLeadsToLintTrials() throws Exception
	{
		// Requirement: R-I96, R-I98
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			String derivation = derivation(output -> output.set("dependents", JSON.readTree("""
				[
				  {"location": "project", "plugin": null, "path": "repair.sh", "removes": "file", "text": null,
				   "event": null, "command": null, "serves": "Repairs the output."}
				]
				""")));
			Repository repository = repository(scope, number ->
			{
				if (number == 0)
					return derivation;
				return proposalRound("repaired", "[]", -1, List.of());
			});
			List<String> start = List.of("start", "CLAUDE.md");

			ObjectNode first = output(repository, start);

			requireThat(first.get("summary").asString(), "notice").withContext(first.toString(), "first").
				contains("repair.sh").contains("The contract author is revising the proposal (round 1)");
			requireThat(lintTrialsStarted(repository), "trialsBeforeRound").isFalse();
			String id = first.get("campaign").asString();
			List<TrialCheckFailure> blocked = store(repository).readLintState(id).orElseThrow().trialCheck();
			requireThat(blocked.size(), "blocked").withContext(blocked, "trialCheck").isEqualTo(1);
			requireThat(blocked.getFirst().evidence(), "blockedEvidence").contains("repair.sh");

			output(repository, start);

			requireThat(lintTrialsStarted(repository), "trialsAfterRound").isTrue();
			LintState lint = store(repository).readLintState(id).orElseThrow();
			requireThat(lint.trialCheck(), "trialCheck").isEmpty();
			List<ProposalRevision> revisions = lint.proposalRevisions();
			requireThat(revisions.size(), "revisions").withContext(revisions, "proposalRevisions").isEqualTo(1);
			ProposalRevision revision = revisions.getFirst();
			requireThat(revision.round(), "round").isEqualTo(1);
			requireThat(revision.cause(), "cause").contains("repair.sh");
			requireThat(revision.dependents(), "dependents").contains("-").contains("repair.sh");
			requireThat(revision.removed(), "removed").isEmpty();
		}
	}

	/**
	 * Verifies that a repair round that adds a disposable fixture to a test's workspace and removes the ineligible
	 * trial effect that the fixture resolves lets lint trials run, that the test's lint changes list the round, and that
	 * the lint state keeps the round's change to the proposal as the removed condition with its fixture.
	 */
	@Test
	public void fixtureRemovingConditionAllowsTrials() throws Exception
	{
		// Requirement: R-I96, R-I98
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			String derivation = ineligibleDerivation("The test needs a database that the trial writes to.");
			Repository repository = repository(scope, number ->
			{
				if (number == 0)
					return derivation;
				return proposalRound("repaired", null, 0, List.of(formattingFixture()));
			});
			List<String> start = List.of("start", "CLAUDE.md");
			String id = output(repository, start).get("campaign").asString();
			requireThat(lintTrialsStarted(repository), "trialsBeforeRound").isFalse();

			output(repository, start);

			requireThat(lintTrialsStarted(repository), "trialsAfterRound").isTrue();
			LintState lint = store(repository).readLintState(id).orElseThrow();
			requireThat(lint.revisions().stream().anyMatch(revision -> revision.test().equals("formatting") &&
				revision.difference().contains("fixture-database.txt")), "fixtureRevision").
				withContext(lint.revisions(), "revisions").isTrue();
			List<ProposalRevision> revisions = lint.proposalRevisions();
			requireThat(revisions.size(), "proposalRevisions").withContext(revisions, "revisions").isEqualTo(1);
			requireThat(revisions.getFirst().dependents(), "dependents").isEmpty();
			List<RemovedCondition> removed = revisions.getFirst().removed();
			requireThat(removed.size(), "removed").withContext(removed, "removedConditions").isEqualTo(1);
			requireThat(removed.getFirst().condition(), "condition").
				startsWith("prompt certification unavailable: ineligible trial effect (requirements ").
				endsWith("): The test needs a database that the trial writes to.");
			requireThat(removed.getFirst().fixtures(), "fixtures").isEqualTo(List.of(formattingFixture()));
		}
	}

	/**
	 * Verifies that a repair round that removes a scope condition without adding a disposable fixture for it is
	 * refused, so that no lint trial runs and the next round is announced.
	 */
	@Test
	public void conditionRemovalWithoutFixtureRefused() throws Exception
	{
		// Requirement: R-I96
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			String derivation = ineligibleDerivation("The test needs a database that the trial writes to.");
			Repository repository = repository(scope, number ->
			{
				if (number == 0)
					return derivation;
				return proposalRound("repaired", null, 0, List.of());
			});
			List<String> start = List.of("start", "CLAUDE.md");
			String id = output(repository, start).get("campaign").asString();

			ObjectNode second = output(repository, start);

			requireThat(lintTrialsStarted(repository), "trials").isFalse();
			requireThat(second.get("summary").asString(), "notice").withContext(second.toString(), "second").
				contains("The contract author is revising the proposal (round 2)");
			LintState lint = store(repository).readLintState(id).orElseThrow();
			LintRound ended = lint.repair().rounds().getFirst();
			requireThat(ended.outcome(), "outcome").withContext(lint.repair().rounds(), "rounds").
				isEqualTo(LintRound.Outcome.REFUSED);
			requireThat(ended.detail(), "detail").contains("fixture");
		}
	}

	/**
	 * Verifies that a repair round that reports that no test can take a required path without a persistent write
	 * pauses an unconfirmed campaign with {@code prompt certification unavailable: ineligible trial effect}, whose only
	 * choice is {@code stop}, and that a later {@code start} reports the pause without starting a session.
	 */
	@Test
	public void unconfirmedNoSafePathOffersStop() throws Exception
	{
		// Requirement: R-I96
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			String derivation = ineligibleDerivation("The test needs a database that the trial writes to.");
			Repository repository = repository(scope, number ->
			{
				if (number == 0)
					return derivation;
				return proposalRound("no_safe_path", null, -1, List.of());
			});
			List<String> start = List.of("start", "CLAUDE.md");
			String id = output(repository, start).get("campaign").asString();

			ObjectNode paused = output(repository, start);

			requireThat(choiceIds(paused), "choices").withContext(paused.toString(), "paused").
				isEqualTo(List.of("stop"));
			Campaign campaign = repository.load(id);
			requireThat(campaign.isConfirmed(), "confirmed").isFalse();
			requireThat(campaign.pending(), "pending").
				isEqualTo(new PendingDecision.PromptCertificationUnavailable(Outcome.INELIGIBLE_TRIAL_EFFECT));
			requireThat(lintTrialsStarted(repository), "trials").isFalse();
			int sessions = repository.sessions().requests().size();

			ObjectNode again = output(repository, start);

			requireThat(choiceIds(again), "againChoices").withContext(again.toString(), "again").
				isEqualTo(List.of("stop"));
			requireThat(repository.sessions().requests().size(), "sessions").isEqualTo(sessions);

			output(repository, List.of("decide", id, "stop"));

			requireThat(repository.load(id).lifecycle(), "lifecycle").isEqualTo(Lifecycle.CANCELLED);
		}
	}

	/**
	 * Verifies that {@code request-changes} at the ineligible trial effect pause of an unconfirmed campaign, whose only
	 * choice is {@code stop}, is refused, names {@code stop}, and starts no session.
	 */
	@Test
	public void unconfirmedNoSafePathRefusesChanges() throws Exception
	{
		// Requirement: R-I96
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			String derivation = ineligibleDerivation("The test needs a database that the trial writes to.");
			Repository repository = repository(scope, number ->
			{
				if (number == 0)
					return derivation;
				return proposalRound("no_safe_path", null, -1, List.of());
			});
			List<String> start = List.of("start", "CLAUDE.md");
			String id = output(repository, start).get("campaign").asString();
			output(repository, start);
			Campaign paused = repository.load(id);
			int sessions = repository.sessions().requests().size();

			String refusal = refusal(() -> repository.core().requestChanges(id, "Use a sample database."));

			requireThat(refusal, "refusal").contains(id).contains("`stop`");
			requireThat(repository.sessions().requests().size(), "sessions").isEqualTo(sessions);
			requireThat(repository.load(id), "campaign").isEqualTo(paused);
		}
	}

	/**
	 * Verifies that {@code start} moves the contract author's draft directory into the campaign's held-out directory
	 * and that the stored proposal names it there.
	 * <p>
	 * The scripted author writes a physical draft so the public start flow can relocate it and preserve the
	 * proposal path, scenario bytes and values file in campaign storage.
	 *
	 * @throws IOException if the project cannot be written
	 * @throws CommandRefusedException if the project cannot start a campaign
	 * @throws InterruptedException if the session wait is interrupted
	 */
	@Test
	public void startStoresDraftInHeldOut() throws IOException, CommandRefusedException,
		InterruptedException
	{
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation());
			String id = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();

			Path heldOut = repository.directory(id).resolve("held_out");
			String draft = JSON.readTree(Files.readString(heldOut.resolve("proposal.json"))).get("draft").asString();
			// Lint's trials ran held-out test cases, so the new test cases that replace them make a second draft
			requireThat(draft, "draft").isEqualTo("drafts/2");
			Path scenario = heldOut.resolve(draft).resolve(".cat/tests/CLAUDE/formatting/scenario.md");
			requireThat(Files.readString(scenario), "scenario").contains("Summarize the notes in {{tone}} style.");
			requireThat(heldOut.resolve(draft).resolve(".cat/tests/CLAUDE/formatting/values.json"), "values").
				isRegularFile();
		}
	}

	/**
	 * Verifies that a contract author session that reaches its time limit leaves no proposal and no draft directory
	 * in the campaign's held-out directory.
	 *
	 * @throws IOException if the project cannot be written
	 * @throws CommandRefusedException if the project cannot start a campaign
	 * @throws InterruptedException if the session wait is interrupted
	 */
	@Test
	public void timedOutContractAuthorStoresNothing() throws IOException, CommandRefusedException,
		InterruptedException
	{
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation(),
				Set.of(Path.of("CLAUDE.md")), new SessionResult.Failed(
				"The contract author session reached its 30-minute time limit", List.of()));
			String id = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();

			Path heldOut = repository.directory(id).resolve("held_out");
			requireThat(Files.exists(heldOut.resolve("proposal.json")), "proposalFileExists").isFalse();
			requireThat(Files.exists(heldOut.resolve("drafts")), "draftsExist").isFalse();
		}
	}

	/**
	 * Verifies that start persists the selected ceiling and supplies it to the concurrency policy.
	 *
	 * This test can exceed one second because it starts two complete campaigns through the scripted session port,
	 * writes their proposal and campaign state, and reopens each file store to verify the saved ceiling.
	 */
	@Test
	public void startPersistsCampaignCeiling() throws IOException, CommandRefusedException
	{
		// Requirement: R-E4
		for (int ceiling : List.of(16, 8))
		{
			try (TemporaryDirectories cleanup = new TemporaryDirectories())
			{
				Repository repository = repository(cleanup, _ -> singleTestDerivation());
				List<String> args = new ArrayList<>(List.of("start", "CLAUDE.md"));
				if (ceiling == 16)
					args.addAll(List.of("--max-concurrency", "16"));
				ByteArrayOutputStream bytes = new ByteArrayOutputStream();
				try (PrintStream out = new PrintStream(bytes, true, StandardCharsets.UTF_8))
				{
					requireThat(new Commands(repository.core(), JSON, ZoneOffset.UTC, _ -> Optional.empty(),
						Optional::empty, Platform.LINUX_X64).
						execute(args, out), "exit").isEqualTo(0);
				}
				String id = JSON.readTree(bytes.toString(StandardCharsets.UTF_8)).get("campaign").asString();
				Campaign campaign = repository.load(id);
				requireThat(campaign.ceiling(), "ceiling").isEqualTo(ceiling);
				// A unit of work that can absorb 15 failures starts at the campaign's ceiling
				requireThat(campaign.windows().limit(WorkUnit.development(1), 15, campaign.ceiling()), "window").
					isEqualTo(ceiling);
				try (TestOptimizerCommandScope<FakeSessionPort> next = TestOptimizerCommandScope.of(Harness.CLAUDE,
					repository.root()))
				{
					requireThat(OptimizerCommandScopeSecrets.getOptimizerCommandScopeAccess().
						store(next).load(id).orElseThrow().ceiling(),
						"reloadedCeiling").isEqualTo(ceiling);
				}
			}
		}
	}

	/**
	 * Verifies that a started campaign records the session port's session environment version.
	 */
	@Test
	public void startRecordsSessionEnvironmentVersion()
		throws IOException, CommandRefusedException, InterruptedException
	{
		// Requirement: R-M1
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Repository repository = repository(cleanup, _ -> singleTestDerivation());
			String id = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();
			Map<MeasurementCondition, String> values = repository.load(id).identity().values();
			requireThat(values.get(MeasurementCondition.SESSION_ENVIRONMENT_VERSION), "sessionEnvironmentVersion").
				isEqualTo(String.valueOf(FakeSessionPort.SESSION_ENVIRONMENT_VERSION));
		}
	}

	/**
	 * Verifies that a started campaign records the CAT release that introduced the session port's session environment
	 * version.
	 */
	@Test
	public void startRecordsSessionEnvironmentRelease()
		throws IOException, CommandRefusedException, InterruptedException
	{
		// Requirement: R-M7
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Repository repository = repository(cleanup, _ -> singleTestDerivation());
			String id = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();
			Map<MeasurementCondition, String> values = repository.load(id).identity().values();
			requireThat(values.get(MeasurementCondition.SESSION_ENVIRONMENT_RELEASE), "sessionEnvironmentRelease").
				isEqualTo(FakeSessionPort.SESSION_ENVIRONMENT_RELEASE);
		}
	}

	/**
	 * Verifies that a started campaign names the loader configuration files that the project has, or {@code none}
	 * when it has none of them.
	 *
	 * This test can exceed one second because it starts two complete campaigns through the scripted session port
	 * and reads their persisted identities, with and without a physical loader configuration file.
	 */
	@Test
	public void startRecordsLoaderFiles() throws IOException, CommandRefusedException, InterruptedException
	{
		// Requirement: R-M7
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path settings = Path.of(".claude/settings.json");
			Repository without = repository(cleanup, _ -> singleTestDerivation());
			Repository with = repository(cleanup, _ -> singleTestDerivation(), Set.of(Path.of("CLAUDE.md"), settings));
			Files.createDirectories(with.root().resolve(".claude"));
			Files.writeString(with.root().resolve(settings), "{}\n");

			String withoutId = without.core().start(Path.of("CLAUDE.md")).status().campaignId();
			String withId = with.core().start(Path.of("CLAUDE.md")).status().campaignId();

			requireThat(without.load(withoutId).identity().values().get(MeasurementCondition.LOADER_FILES),
				"withoutFiles").isEqualTo("none");
			requireThat(with.load(withId).identity().values().get(MeasurementCondition.LOADER_FILES), "withFiles").
				isEqualTo(".claude/settings.json");
		}
	}

	/**
	 * Verifies that a loader file that the harness's trials do not load is left out of the loader files that the
	 * campaign records, so that the prompt certification report names no project settings file, while the loader
	 * configuration that the campaign records still changes with the file.
	 *
	 * This test can exceed one second because it starts two complete campaigns through the scripted session port.
	 */
	// Requirement: R-I258
	@Test
	public void startOmitsUnloadedLoaderFiles() throws IOException, CommandRefusedException, InterruptedException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path settings = Path.of(".claude/settings.json");
			Repository without = repository(cleanup, _ -> singleTestDerivation());
			Repository with = repository(cleanup, _ -> singleTestDerivation(), Set.of(Path.of("CLAUDE.md"), settings));
			Files.createDirectories(with.root().resolve(".claude"));
			Files.writeString(with.root().resolve(settings), "{}\n");
			without.sessions().port().leavingUnloaded(List.of(settings), List.of());
			with.sessions().port().leavingUnloaded(List.of(settings), List.of());

			String withoutId = without.core().start(Path.of("CLAUDE.md")).status().campaignId();
			String withId = with.core().start(Path.of("CLAUDE.md")).status().campaignId();

			MeasurementIdentity identity = with.load(withId).identity();
			requireThat(identity.values().get(MeasurementCondition.LOADER_FILES), "loaderFiles").isEqualTo("none");
			requireThat(identity.values().get(MeasurementCondition.LOADER_CONFIGURATION), "loaderConfiguration").
				isNotEqualTo(without.load(withoutId).identity().values().get(MeasurementCondition.LOADER_CONFIGURATION));
			requireThat(new PromptCertifiedEnvironment(identity, List.of(), List.of(Path.of("CLAUDE.md")), List.of()).
				lines(), "report").
				contains("Harness settings: defaults, with your connection settings and tool restrictions carried over");
		}
	}

	/**
	 * Verifies that a shared campaign records no loader file that the peer harness's trials do not load for that
	 * harness's cells, while the cells of the owning harness, whose trials load the file, record it.
	 *
	 * This test can exceed one second because it starts and confirms a campaign through two scripted session ports.
	 *
	 * @throws Exception if a fixture or command fails
	 */
	// Requirement: R-I258
	@Test
	public void sharedCampaignOmitsPeerUnloadedFiles() throws Exception
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path target = Path.of("CLAUDE.md");
			Path entry = Path.of("AGENTS.md");
			Path settings = Path.of(".claude/settings.json");
			Repository repository = repository(cleanup, _ -> derivation(OptimizerCoreTest::keepFirstTest),
				Set.of(target, entry, settings));
			Files.writeString(repository.root().resolve(entry), "Read CLAUDE.md for the shared instructions.\n");
			Files.createDirectories(repository.root().resolve(".claude"));
			Files.writeString(repository.root().resolve(settings), "{}\n");
			configure(repository.root(), "{\"claude\":{\"plugins\":[]},\"codex\":{\"plugins\":[]}}");
			SessionScript peer = sharedPeer(repository, target, entry, cleanup);
			peer.port().leavingUnloaded(List.of(settings), List.of());

			String id = repository.core().start(target, Campaign.DEFAULT_CEILING, null, null,
				Set.of(Harness.CLAUDE, Harness.CODEX)).status().campaignId();
			output(repository, List.of("approve", id, proposalId(repository, id)));

			Campaign confirmed = repository.load(id);
			Map<Harness, Set<String>> loaderFiles = new EnumMap<>(Harness.class);
			for (Cell cell : confirmed.contract().cells())
			{
				loaderFiles.computeIfAbsent(cell.harness().orElseThrow(), _ -> new HashSet<>()).
					add(confirmed.identity().valueOf(cell.id(), MeasurementCondition.LOADER_FILES));
			}
			requireThat(loaderFiles, "loaderFiles").isEqualTo(Map.of(Harness.CLAUDE, Set.of(".claude/settings.json"),
				Harness.CODEX, Set.of("none")));
		}
	}

	/**
	 * Verifies that the proposal that {@code start} writes warns of the project settings that the harness's trials do
	 * not load.
	 */
	// Requirement: R-I258
	@Test
	public void startWarnsOfUnloadedSettings() throws IOException, CommandRefusedException, InterruptedException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Repository repository = repository(cleanup, _ -> singleTestDerivation());
			repository.sessions().port().leavingUnloaded(List.of(),
				List.of("the setting `model` of `settings/harness.toml`"));

			CommandResult result = repository.core().start(Path.of("CLAUDE.md"));

			requireThat(proposalText(result), "proposal").isNotNull().
				contains("Warning: trials do not load these settings from the project's files").
				contains("- The setting `model` of `settings/harness.toml`\n");
		}
	}

	/**
	 * Verifies that the proposal that {@code start} writes for a shared campaign warns, for the peer harness only, of
	 * the settings in a file that Git does not track, which the project holds and the staged copy of it does not.
	 *
	 * This test can exceed one second because it starts a campaign through two scripted session ports.
	 *
	 * @throws Exception if a fixture or command fails
	 */
	// Requirement: R-I258
	@Test
	public void sharedCampaignWarnsOfIgnoredPeerSettings() throws Exception
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path target = Path.of("CLAUDE.md");
			Path entry = Path.of("AGENTS.md");
			Path settings = Path.of("settings/peer.json");
			Repository repository = repository(cleanup, _ -> derivation(OptimizerCoreTest::keepFirstTest),
				Set.of(target, entry));
			Files.writeString(repository.root().resolve(entry), "Read CLAUDE.md for the shared instructions.\n");
			Files.createDirectories(repository.root().resolve("settings"));
			Files.writeString(repository.root().resolve(settings), "{}\n");
			configure(repository.root(), "{\"claude\":{\"plugins\":[]},\"codex\":{\"plugins\":[]}}");
			SessionScript peer = sharedPeer(repository, target, entry, cleanup);
			peer.port().leavingUnloadedFiles(List.of(settings));

			CommandResult result = repository.core().start(target, Campaign.DEFAULT_CEILING, null, null,
				Set.of(Harness.CLAUDE, Harness.CODEX));

			String warning = "Warning: trials do not load these settings from the project's files";
			String proposal = proposalText(result);
			requireThat(proposal, "proposal").isNotNull().
				contains("### Codex\n\n" + warning).
				contains("- The settings of `settings/peer.json`\n");
			requireThat(proposal.indexOf(warning), "firstWarning").isEqualTo(proposal.lastIndexOf(warning));
		}
	}

	/**
	 * Verifies that {@code start} of a shared campaign names a settings file that Git does not track and that the peer
	 * harness cannot parse, and quotes nothing that the file holds.
	 *
	 * This test can exceed one second because it prepares a project and two scripted session ports.
	 *
	 * @throws Exception if a fixture or command fails
	 */
	// Requirement: R-I258
	@Test(expectedExceptions = CommandRefusedException.class, expectedExceptionsMessageRegExp =
		"Could not validate the Codex harness\\. Codex could not read the configuration file `settings/peer\\.json`: " +
		"it does not parse \\(line \\d+, column \\d+\\)\\. Fix the file and retry\\.")
	public void sharedCampaignNamesUnparsableSettings() throws Exception
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path target = Path.of("CLAUDE.md");
			Path entry = Path.of("AGENTS.md");
			Path settings = Path.of("settings/peer.json");
			Repository repository = repository(cleanup, _ -> derivation(OptimizerCoreTest::keepFirstTest),
				Set.of(target, entry));
			Files.writeString(repository.root().resolve(entry), "Read CLAUDE.md for the shared instructions.\n");
			Files.writeString(repository.root().resolve(".gitignore"), "settings/\n");
			Files.createDirectories(repository.root().resolve("settings"));
			Files.writeString(repository.root().resolve(settings), "{ secret-value");
			configure(repository.root(), "{\"claude\":{\"plugins\":[]},\"codex\":{\"plugins\":[]}}");
			SessionScript peer = sharedPeer(repository, target, entry, cleanup);
			peer.port().leavingUnloadedFiles(List.of(settings));

			repository.core().start(target, Campaign.DEFAULT_CEILING, null, null, Set.of(Harness.CLAUDE, Harness.CODEX));
		}
	}

	/**
	 * Verifies that {@code start} of a shared campaign quotes nothing from a peer harness that fails for a reason other
	 * than a settings file.
	 *
	 * This test can exceed one second because it prepares a project and two scripted session ports.
	 *
	 * @throws Exception if a fixture or command fails
	 */
	// Requirement: R-I258
	@Test(expectedExceptions = CommandRefusedException.class, expectedExceptionsMessageRegExp =
		"Could not validate the Codex harness\\. Codex did not return harness metadata\\.")
	public void sharedCampaignHidesOtherPeerFailures() throws Exception
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path target = Path.of("CLAUDE.md");
			Path entry = Path.of("AGENTS.md");
			Repository repository = repository(cleanup, _ -> derivation(OptimizerCoreTest::keepFirstTest),
				Set.of(target, entry));
			Files.writeString(repository.root().resolve(entry), "Read CLAUDE.md for the shared instructions.\n");
			configure(repository.root(), "{\"claude\":{\"plugins\":[]},\"codex\":{\"plugins\":[]}}");
			SessionScript peer = sharedPeer(repository, target, entry, cleanup);
			peer.port().loading((_, _) ->
			{
				throw new UncheckedIOException(new IOException("The peer's loader failed"));
			});

			repository.core().start(target, Campaign.DEFAULT_CEILING, null, null, Set.of(Harness.CLAUDE, Harness.CODEX));
		}
	}

	/**
	 * Verifies that a shared campaign whose stored harness reports record no unloaded settings is confirmed.
	 *
	 * This test can exceed one second because it starts and confirms a campaign through two scripted session ports.
	 *
	 * @throws Exception if a fixture or command fails
	 */
	// Requirement: R-I258
	@Test
	public void acceptsReportWithoutUnloadedSettings() throws Exception
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path target = Path.of("CLAUDE.md");
			Path entry = Path.of("AGENTS.md");
			Repository repository = repository(cleanup, _ -> derivation(OptimizerCoreTest::keepFirstTest),
				Set.of(target, entry));
			Files.writeString(repository.root().resolve(entry), "Read CLAUDE.md for the shared instructions.\n");
			configure(repository.root(), "{\"claude\":{\"plugins\":[]},\"codex\":{\"plugins\":[]}}");
			sharedPeer(repository, target, entry, cleanup);
			String id = repository.core().start(target, Campaign.DEFAULT_CEILING, null, null,
				Set.of(Harness.CLAUDE, Harness.CODEX)).status().campaignId();
			Path file = repository.directory(id).resolve("held_out/proposal.json");
			ObjectNode stored = (ObjectNode) JSON.readTree(Files.readString(file, StandardCharsets.UTF_8));
			for (JsonNode report : stored.path("evaluators"))
				((ObjectNode) report).remove("unloaded_settings");
			Files.writeString(file, JSON.writeValueAsString(stored), StandardCharsets.UTF_8);

			output(repository, List.of("approve", id, proposalId(repository, id)));

			requireThat(repository.load(id).contract().cells(), "cells").isNotEmpty();
		}
	}

	/**
	 * Verifies that a started campaign records the session port's evaluator version.
	 */
	@Test
	public void startRecordsEvaluatorVersion() throws IOException, CommandRefusedException, InterruptedException
	{
		// Requirement: R-M1
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Repository repository = repository(cleanup, _ -> singleTestDerivation());
			String id = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();
			requireThat(repository.load(id).identity().values().get(MeasurementCondition.EVALUATOR), "evaluatorVersion").
				isEqualTo(String.valueOf(FakeSessionPort.EVALUATOR_VERSION));
		}
	}

	/**
	 * Verifies that the loader configuration that a started campaign records includes the user's settings that decide
	 * which prompt files load: two campaigns whose projects are alike record different loader configurations when only
	 * one user sets them.
	 * <p>
	 * This test can take one second or longer when it runs first in its JVM: it starts two complete campaigns, each with
	 * its guard pilot trials, through the public command; loading and compiling the classes of those commands, which the
	 * first test in a JVM to use them does, takes most of that time.
	 */
	@Test
	public void startRecordsUserLoaderSettings() throws IOException, CommandRefusedException, InterruptedException
	{
		// Requirement: R-M1
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Repository unset = repository(cleanup, _ -> singleTestDerivation());
			Repository set = repository(cleanup, _ -> singleTestDerivation());
			set.scope().userLoaderSettings("instructionFiles=claude-md");

			String unsetId = unset.core().start(Path.of("CLAUDE.md")).status().campaignId();
			String setId = set.core().start(Path.of("CLAUDE.md")).status().campaignId();

			String unsetConfiguration = unset.load(unsetId).identity().values().
				get(MeasurementCondition.LOADER_CONFIGURATION);
			requireThat(set.load(setId).identity().values().get(MeasurementCondition.LOADER_CONFIGURATION),
				"loaderConfiguration").isNotEqualTo(unsetConfiguration);
		}
	}

	/**
	 * Verifies that a stored campaign without a ceiling loads the default.
	 */
	@Test
	public void storedCampaignWithoutCeilingLoadsDefault()
		throws IOException, CommandRefusedException, InterruptedException
	{
		// Requirement: R-E4
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Repository repository = repository(cleanup, _ -> singleTestDerivation());
			String id = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();
			Path snapshot = repository.directory(id).resolve("held_out/campaign.json");
			ObjectNode stored = (ObjectNode) JSON.readTree(Files.readString(snapshot));
			stored.remove("ceiling");
			Files.writeString(snapshot, JSON.writeValueAsString(stored));
			requireThat(repository.load(id).ceiling(), "ceiling").isEqualTo(8);
		}
	}

	/**
	 * Supplies the commands that can start a contract author and both results of the symbolic-link permission probe.
	 *
	 * @return command paths crossed with link-creation support
	 */
	@DataProvider
	public static Object[][] brokenCheckoutCommands()
	{
		return new Object[][]
			{
				{"create", true},
				{"create", false},
				{"resume", true},
				{"resume", false},
				{"request-changes", true},
				{"request-changes", false}
			};
	}

	/**
	 * Verifies that broken tracked workspace links stop a new start, a resumed start and revise before any model
	 * request or campaign change. The supplied filesystem probe chooses the CLI refusal or infrastructure error.
	 * <p>
	 * The resumed-start and revision cases seed one active campaign directly: checkout validation must refuse the
	 * command before it reads a proposal or opens the campaign's fork, so deriving a proposal adds no coverage here.
	 *
	 * @param command the new-start, resumed-start or revision path
	 * @param canCreateLinks indicates whether the supplied probe can create symbolic links
	 * @throws IOException if the fixture cannot be created or read
	 * @throws CommandRefusedException if the initial campaign cannot be started
	 * @throws InterruptedException if the initial session wait is interrupted
	 */
	@Test(dataProvider = "brokenCheckoutCommands")
	public void brokenCheckoutsStopModelLaunch(String command, boolean canCreateLinks)
		throws IOException, CommandRefusedException, InterruptedException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Repository repository = repository(cleanup, _ -> singleTestDerivation());
			String id = "";
			if (!command.equals("create"))
			{
				id = "campaign-1";
				Header header = new Header(id, repository.root(), repository.root().resolve("CLAUDE.md"),
					repository.scope().harness(), Lifecycle.ACTIVE);
				OptimizerCommandScopeSecrets.getOptimizerCommandScopeAccess().store(repository.scope()).
					replaceSnapshot(new Builder().header(header).build());
			}
			int requestsBefore = repository.sessions().requests().size();
			List<Campaign> before = new ArrayList<>();
			for (Header header : OptimizerCommandScopeSecrets.getOptimizerCommandScopeAccess().
				store(repository.scope()).listHeaders())
			{
				before.add(repository.load(header.id()));
			}
			Path scenario = Files.createDirectories(repository.root().resolve(".cat/tests/CLAUDE/reported"));
			Files.writeString(scenario.resolve("scenario.md"), "Turn: Read notes.md.");
			Path workspace = Files.createDirectory(scenario.resolve("workspace"));
			Files.writeString(workspace.resolve("notes.md"), "../../shared/notes.md");
			Path first = repository.root().relativize(workspace.resolve("notes.md"));
			Path second = repository.root().relativize(workspace.resolve("missing notes.md"));
			repository.forks().supplyTrackedLinks(Set.of(first, second));
			repository.scope().supplySymbolicLinkProbe(() ->
			{
				if (!canCreateLinks)
					throw new IOException("The supplied filesystem denies symbolic-link creation");
			});
			List<String> arguments;
			if (command.equals("request-changes"))
				arguments = List.of("request-changes", id, "Cover the notes.");
			else
				arguments = List.of("start", "CLAUDE.md");

			ByteArrayOutputStream bytes = new ByteArrayOutputStream();
			try (PrintStream out = new PrintStream(bytes, true, StandardCharsets.UTF_8))
			{
				requireThat(new Commands(repository.core(), JSON, ZoneOffset.UTC, _ -> Optional.empty(),
					Optional::empty, Platform.LINUX_X64).
					execute(arguments, out), "exitCode").isEqualTo(1);
			}
			ObjectNode result = (ObjectNode) JSON.readTree(bytes.toString(StandardCharsets.UTF_8));
			String expectedStatus = "error";
			if (canCreateLinks)
				expectedStatus = "refused";
			requireThat(result.get("status").asString(), "status").isEqualTo(expectedStatus);
			String message = result.get("message").asString();
			requireThat(message, "message").contains(PortablePaths.text(first)).contains(PortablePaths.text(second)).
				contains("git config core.symlinks true").contains("git checkout --").contains("rerun the command");
			if (canCreateLinks)
				requireThat(message, "message").doesNotContain("Developer Mode").doesNotContain("IOException");
			else
				requireThat(message, "message").contains("IOException:").contains("Developer Mode").contains("permission");
			requireThat(repository.sessions().requests().size(), "modelRequests").isEqualTo(requestsBefore);
			List<Campaign> after = new ArrayList<>();
			for (Header header : OptimizerCommandScopeSecrets.getOptimizerCommandScopeAccess().
				store(repository.scope()).listHeaders())
			{
				after.add(repository.load(header.id()));
			}
			requireThat(after, "campaigns").isEqualTo(before);
		}
	}

	/**
	 * Verifies that the contract author's request names a recorded scenario of the project's test tree and that its
	 * draft directory holds the scenario's complete content.
	 *
	 * @throws IOException if the project cannot be written
	 * @throws CommandRefusedException if the project cannot start a campaign
	 * @throws InterruptedException if the session wait is interrupted
	 */
	@Test
	public void startIncludesRecordedScenario() throws IOException, CommandRefusedException, InterruptedException
	{
		// Requirement: R-I3
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation());
			Path scenarios = Files.createDirectories(repository.root().resolve(".cat/tests/CLAUDE"));
			Files.writeString(scenarios.resolve("reported.md"), "Turn: Summarize the notes.\nExpected: Be brief.\n");
			repository.core().start(Path.of("CLAUDE.md"));
			SessionRequest request = repository.sessions().requests().getFirst();
			requireThat(request.turns().getFirst(), "contractAuthorTurn").contains(".cat/tests/CLAUDE/reported.md");
			requireThat(draftFiles(scope, request).get(".cat/tests/CLAUDE/reported/scenario.md"), "scenario").
				isEqualTo("Turn: Summarize the notes.\nExpected: Be brief.\n");
		}
	}

	/**
	 * Verifies that the contract author receives only the recorded scenarios of the target prompt file, and that a
	 * proposal omitting one of them is refused before it is persisted, while a scenario of a user rule outside the
	 * target needs no citation even when a requirement names that rule.
	 *
	 * @throws IOException if the project cannot be written
	 * @throws CommandRefusedException if the project cannot start a campaign
	 * @throws InterruptedException if the session wait is interrupted
	 */
	@Test
	public void startRequiresOnlyTargetScenarios() throws IOException, CommandRefusedException, InterruptedException
	{
		// Requirement: R-I3
		// Requirement: R-C24
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> derivation(output ->
			{
				((ObjectNode) output.get("requirements").get(0)).put("source",
					"home/.cat/rules/common/wording.md");
			}));
			Path rules = Files.createDirectories(repository.root().resolve("home/.cat/rules/common"));
			Files.writeString(rules.resolve("wording.md"), "Be brief.\n");
			Path userScenarios = Files.createDirectories(repository.root().resolve("home/.cat/tests/common/wording"));
			Files.writeString(userScenarios.resolve("rule-case.md"), "Turn: Summarize the rule.\n");
			Path targetScenarios = Files.createDirectories(repository.root().resolve(".cat/tests/CLAUDE"));
			Files.writeString(targetScenarios.resolve("target-case.md"), "Turn: Summarize the target.\n");

			CommandResult result = repository.core().start(Path.of("CLAUDE.md"));

			SessionRequest request = repository.sessions().requests().getFirst();
			requireThat(request.turns().getFirst(), "contractAuthorTurn").contains("target-case.md").
				doesNotContain("rule-case.md");
			requireThat(String.join("\n", draftFiles(scope, request).values()), "draft").
				contains("Turn: Summarize the target.").doesNotContain("Turn: Summarize the rule.");
			requireThat(result.message(), "message").contains("The contract author's proposal is invalid").
				contains("target-case.md").doesNotContain("rule-case.md");
			requireThat(Files.exists(repository.directory(result.status().campaignId()).resolve("held_out/proposal.json")),
				"proposalFileExists").isFalse();
		}
	}

	/**
	 * Verifies that {@code start} stores the user's goal with the campaign and gives it to the contract author.
	 *
	 * @throws IOException if the project cannot be written
	 * @throws CommandRefusedException if the project cannot start a campaign
	 * @throws InterruptedException if the session wait is interrupted
	 */
	@Test
	public void startPassesTheGoal() throws IOException, CommandRefusedException, InterruptedException
	{
		// Requirement: R-C24
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation());
			String goal = "Replies stay brief without dropping facts.";
			String id = repository.core().start(Path.of("CLAUDE.md"), Campaign.DEFAULT_CEILING, goal).status().
				campaignId();

			requireThat(repository.load(id).header().goal(), "goal").isEqualTo(goal);
			requireThat(repository.sessions().requests().getFirst().turns().getFirst(), "contractAuthorTurn").
				contains(goal).contains("`CLAUDE.md`");
		}
	}

	/**
	 * Verifies that {@code start} records the file's extra permissions with the campaign and asks for them in the
	 * session it starts, and that a later command on the campaign asks for the recorded permissions even when the
	 * file is gone.
	 *
	 * @throws IOException if the project cannot be written
	 * @throws CommandRefusedException if the project cannot start a campaign
	 * @throws InterruptedException if the session wait is interrupted
	 */
	@Test
	public void startRecordsAndAppliesExtraPermissions() throws IOException, CommandRefusedException,
		InterruptedException
	{
		// Requirement: R-I11
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation());
			Path cache = cachePath("npm");
			Path file = extraPermissionsFile(scope.add(Files.createTempDirectory("cat-extra-")), "needs.json",
				List.of(cache), "[\"registry.example.com\"]");
			ExtraPermissions expected = new ExtraPermissions(List.of(cache), Set.of("registry.example.com"));

			String id = repository.core().start(Path.of("CLAUDE.md"), Campaign.DEFAULT_CEILING, null, file).status().
				campaignId();
			Files.delete(file);
			repository.core().requestChanges(id, "cover the formal tone");

			requireThat(repository.load(id).header().extraPermissions(), "recorded").isEqualTo(expected);
			List<SessionRequest> requests = repository.sessions().requests();
			requireThat(requests.size(), "requests.size()").isGreaterThanOrEqualTo(2);
			for (SessionRequest request : requests)
				requireThat(request.extraPermissions(), "extraPermissions").isEqualTo(expected);
		}
	}

	/**
	 * Verifies that {@code start} without a file asks for no extra permissions.
	 *
	 * @throws IOException if the project cannot be written
	 * @throws CommandRefusedException if the project cannot start a campaign
	 * @throws InterruptedException if the session wait is interrupted
	 */
	@Test
	public void startAsksForNoExtraPermissionsByDefault() throws IOException, CommandRefusedException,
		InterruptedException
	{
		// Requirement: R-I11
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation());

			String id = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();

			requireThat(repository.load(id).header().extraPermissions(), "recorded").isEqualTo(ExtraPermissions.NONE);
			requireThat(repository.sessions().requests().getFirst().extraPermissions(), "requested").
				isEqualTo(ExtraPermissions.NONE);
		}
	}

	/**
	 * Verifies that {@code start} refuses a missing or invalid file of extra permissions, naming the file, before it
	 * starts a session.
	 *
	 * @throws Exception if the project cannot be written or a start fails other than by a refusal
	 */
	@Test
	public void startRefusesInvalidExtraPermissions() throws Exception
	{
		// Requirement: R-I11
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation());
			Path directory = scope.add(Files.createTempDirectory("cat-extra-"));
			Path invalid = Files.writeString(directory.resolve("invalid.json"),
				"{\"format_version\": 1, \"hosts\": [\"*.example.com\"]}");
			Path missing = directory.resolve("missing.json");

			for (Path file : List.of(invalid, missing))
			{
				String refusal = refusal(() -> repository.core().start(Path.of("CLAUDE.md"), Campaign.DEFAULT_CEILING,
					null, file));

				requireThat(refusal, "refusal").contains(file.toString());
			}
			requireThat(repository.sessions().requests(), "requests").isEmpty();
		}
	}

	/**
	 * Verifies that a resumed {@code start} that names a file whose permissions differ from the campaign's refuses,
	 * names the writes and hosts that the file adds and removes but not those it keeps, tells the user to start a new
	 * campaign with the file, and starts no session and changes nothing.
	 *
	 * @throws Exception if the project cannot be written or a start fails other than by a refusal
	 */
	@Test
	public void resumeRefusesChangedExtraPermissions() throws Exception
	{
		// Requirement: R-I11
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation());
			Path directory = scope.add(Files.createTempDirectory("cat-extra-"));
			Path recorded = extraPermissionsFile(directory, "recorded.json", List.of(cachePath("kept"), cachePath("removed")),
				"[\"kept.example.com\", \"removed.example.com\"]");
			Path changed = extraPermissionsFile(directory, "changed.json", List.of(cachePath("kept"), cachePath("added")),
				"[\"kept.example.com\", \"added.example.com\"]");
			String id = repository.core().start(Path.of("CLAUDE.md"), Campaign.DEFAULT_CEILING, null, recorded).
				status().campaignId();
			Header before = repository.load(id).header();
			int requests = repository.sessions().requests().size();

			String refusal = refusal(() -> repository.core().start(Path.of("CLAUDE.md"), Campaign.DEFAULT_CEILING,
				null, changed));

			requireThat(refusal, "refusal").contains(changed.toString()).contains(cachePath("added").toString()).
				contains("added.example.com").contains(cachePath("removed").toString()).contains("removed.example.com").
				doesNotContain(cachePath("kept").toString()).doesNotContain("kept.example.com").
				contains("start a new campaign");
			requireThat(repository.sessions().requests().size(), "requests").isEqualTo(requests);
			requireThat(repository.load(id).header(), "header").isEqualTo(before);
		}
	}

	/**
	 * Verifies that a resumed {@code start} refuses a file of permissions for a campaign that recorded none, naming
	 * the entries.
	 * <p>
	 * The first start derives and saves a campaign without a permissions file. The second start reads that saved
	 * campaign so the refusal exercises the recorded absence of permissions through the public start operation.
	 *
	 * @throws Exception if the project cannot be written or a start fails other than by a refusal
	 */
	@Test
	public void resumeRefusesPermissionsAddedToNone() throws Exception
	{
		// Requirement: R-I11
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation());
			Path file = extraPermissionsFile(scope.add(Files.createTempDirectory("cat-extra-")), "file.json",
				List.of(cachePath("one")), "[\"one.example.com\"]");
			repository.core().start(Path.of("CLAUDE.md"));

			String refusal = refusal(() -> repository.core().start(Path.of("CLAUDE.md"), Campaign.DEFAULT_CEILING,
				null, file));

			requireThat(refusal, "refusal").contains(cachePath("one").toString()).contains("one.example.com").
				contains("start a new campaign");
		}
	}

	/**
	 * Verifies that a resumed {@code start} refuses a file that only removes the campaign's permissions, naming the
	 * entries.
	 * <p>
	 * The first start derives a campaign and saves the original permissions with it. The second start opens the same
	 * campaign with an empty permissions file to exercise the removal of the recorded entries.
	 *
	 * @throws Exception if the project cannot be written or a start fails other than by a refusal
	 */
	@Test
	public void resumeRefusesPermissionsRemoved() throws Exception
	{
		// Requirement: R-I11
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation());
			Path directory = scope.add(Files.createTempDirectory("cat-extra-"));
			Path recorded = extraPermissionsFile(directory, "recorded.json", List.of(cachePath("one")),
				"[\"one.example.com\"]");
			Path empty = extraPermissionsFile(directory, "empty.json", List.of(), "[]");
			repository.core().start(Path.of("CLAUDE.md"), Campaign.DEFAULT_CEILING, null, recorded);

			String refusal = refusal(() -> repository.core().start(Path.of("CLAUDE.md"), Campaign.DEFAULT_CEILING,
				null, empty));

			requireThat(refusal, "refusal").contains(cachePath("one").toString()).contains("one.example.com").
				contains("start a new campaign");
		}
	}

	/**
	 * Verifies that a resumed {@code start} that names a file with the campaign's permissions, however its entries are
	 * ordered, continues the campaign without starting a new one.
	 *
	 * @throws Exception if the project cannot be written or a start fails
	 */
	@Test
	public void resumeKeepsReorderedPermissions() throws Exception
	{
		// Requirement: R-I11
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation());
			Path directory = scope.add(Files.createTempDirectory("cat-extra-"));
			Path recorded = extraPermissionsFile(directory, "recorded.json", List.of(cachePath("a"), cachePath("b")),
				"[\"a.example.com\", \"b.example.com\"]");
			Path reordered = extraPermissionsFile(directory, "reordered.json", List.of(cachePath("b"), cachePath("a")),
				"[\"B.example.com\", \"a.example.com\"]");
			String id = repository.core().start(Path.of("CLAUDE.md"), Campaign.DEFAULT_CEILING, null, recorded).
				status().campaignId();

			String resumed = repository.core().start(Path.of("CLAUDE.md"), Campaign.DEFAULT_CEILING, null, reordered).
				status().campaignId();

			requireThat(resumed, "resumed").isEqualTo(id);
		}
	}

	/**
	 * Verifies that a resumed {@code start} that names no file continues a campaign that has extra permissions
	 * without changing them.
	 *
	 * @throws Exception if the project cannot be written or a start fails
	 */
	@Test
	public void resumeKeepsPermissionsWithoutFile() throws Exception
	{
		// Requirement: R-I11
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation());
			Path file = extraPermissionsFile(scope.add(Files.createTempDirectory("cat-extra-")), "file.json",
				List.of(cachePath("a")), "[\"a.example.com\"]");
			String id = repository.core().start(Path.of("CLAUDE.md"), Campaign.DEFAULT_CEILING, null, file).status().
				campaignId();
			Header before = repository.load(id).header();

			String resumed = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();

			requireThat(resumed, "resumed").isEqualTo(id);
			requireThat(repository.load(id).header(), "header").isEqualTo(before);
		}
	}

	/**
	 * A public start command refuses a different harness scope before changing the campaign or starting a session.
	 *
	 * @throws IOException             if the project or campaign cannot be read or written
	 * @throws CommandRefusedException if the campaign directory cannot be resolved
	 */
	@Test
	public void resumeRefusesChangedHarnessScope() throws IOException, CommandRefusedException
	{
		// Requirement: R-L6
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Repository repository = repository(cleanup, _ -> singleTestDerivation());
			String target = "CLAUDE.md";
			String id = output(repository, List.of("start", target)).get("campaign").asString();
			Path snapshot = repository.directory(id).resolve("held_out/campaign.json");
			byte[] before = Files.readAllBytes(snapshot);
			int requests = repository.sessions().requests().size();
			String requested = Harness.CODEX.commandName();
			ByteArrayOutputStream bytes = new ByteArrayOutputStream();
			try (PrintStream out = new PrintStream(bytes, true, StandardCharsets.UTF_8))
			{
				Commands commands = new Commands(repository.core(), JSON, ZoneOffset.UTC, _ -> Optional.empty(),
					Optional::empty,
					Platform.LINUX_X64);
				requireThat(commands.execute(List.of("start", target, "--harness", requested), out), "exitCode").
					isEqualTo(1);
			}
			JsonNode result = JSON.readTree(bytes.toString(StandardCharsets.UTF_8));
			requireThat(result.get("status").asString(), "status").isEqualTo("refused");
			requireThat(result.get("message").asString(), "refusal").contains(Harness.CLAUDE.commandName()).
				contains(requested).contains("`stop`").contains("start a new campaign");
			requireThat(Files.readAllBytes(snapshot), "snapshot").isEqualTo(before);
			requireThat(repository.sessions().requests().size(), "requests").isEqualTo(requests);
		}
	}

	/**
	 * Verifies that a new shared campaign tries the requested peer against a staged project before creating a
	 * campaign or launching the contract author.
	 *
	 * @throws Exception if the fixture or command fails
	 */
	@Test
	public void probesPeerBeforeCreatingCampaign() throws Exception
	{
		// Requirement: R-L6
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path target = Path.of("CLAUDE.md");
			Path entry = Path.of("AGENTS.md");
			Repository repository = repository(cleanup, _ -> singleTestDerivation(), Set.of(target, entry));
			Files.writeString(repository.root().resolve(entry), "Instructions loaded by the peer.");
			configure(repository.root(), "{\"claude\":{\"plugins\":[]},\"codex\":{\"plugins\":[]}}");
			repository.scope().usePeerArtifact(repository.root().resolve("installed-peer"));
			AtomicInteger probes = new AtomicInteger();
			repository.scope().launchProcesses(builder ->
			{
				requireThat(builder.command().get(1), "command").isEqualTo("harness-info");
				Path staged = Path.of(builder.command().get(3));
				requireThat(Files.readString(staged.resolve(entry)), "peerEntry").
					isEqualTo("Instructions loaded by the peer.");
				requireThat(Files.exists(staged.resolve("extra.local.md")), "untrackedSource").isFalse();
				probes.incrementAndGet();
				throw new IOException("fixture peer cannot start");
			});

			String refused = refusal(() -> repository.core().start(target, Campaign.DEFAULT_CEILING, null, null,
				Set.of(Harness.CLAUDE, Harness.CODEX)));

			requireThat(probes.get(), "metadataProbes").isEqualTo(1);
			requireThat(refused, "refusal").contains(Harness.CODEX.productName()).contains("fixture peer cannot start");
			requireThat(Files.exists(repository.campaigns()), "campaignDirectory").isFalse();
			requireThat(repository.sessions().requests(), "requests").isEmpty();
		}
	}

	/**
	 * Exercises one shared prompt, through the CLI, from the harness probes through pilot and development.
	 * <p>
	 * Confirmation consumes two 20-trial pilots. Starting and confirming the campaign through the CLI also exercises
	 * how each harness's configured plugin and the owner's evaluator are recorded for development. A change to
	 * the owner's loader settings prevents confirmation and development until the recorded settings are restored.
	 *
	 * @throws Exception if a fixture or command fails
	 */
	@Test
	public void measuresBothHarnessesFromCli() throws Exception
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path target = Path.of("CLAUDE.md");
			Path entry = Path.of("AGENTS.md");
			Path ownerManifest = Path.of("owner-bundle", ".claude-plugin", "plugin.json");
			Repository repository = repository(cleanup, _ -> derivation(OptimizerCoreTest::keepFirstTest),
				Set.of(target, entry, ownerManifest));
			Files.writeString(repository.root().resolve(entry), "Read CLAUDE.md for the shared instructions.\n");
			Files.createDirectories(repository.root().resolve(ownerManifest).getParent());
			Files.writeString(repository.root().resolve(ownerManifest),
				"{\"name\":\"owner-tools\",\"version\":\"1.2\"}");
			configure(repository.root(), """
				{
				  "claude": {"plugins": [{"name": "owner-tools", "build": {"output": "owner-bundle"}}]},
				  "codex": {"plugins": [{"name": "peer-tools@market"}]}
				}
				""");
			SessionScript peer = sharedPeer(repository, target, entry, cleanup);
			int evaluatorVersion = repository.sessions().port().evaluatorVersion();
			peer.port().evaluatorVersion(evaluatorVersion + 1);
			Path installedManifest = prepareSharedPlugin(repository, peer, cleanup, target, entry);
			String loaderSettings = "instructionFiles=claude-md";
			repository.scope().userLoaderSettings(loaderSettings);

			ObjectNode started = output(repository, List.of("start", target.toString(), "--harness", "codex",
				"--harness", "claude", "--max-concurrency", "2"));
			String id = started.get("campaign").asString();
			JsonNode pilots = JSON.readTree(Files.readString(repository.directory(id).resolve("held_out/pilot.json")));
			Set<String> pilotsByHarness = new HashSet<>();
			for (JsonNode pilot : pilots.path("tests"))
				pilotsByHarness.add(pilot.path("evaluator").asString());
			requireThat(pilotsByHarness, "pilotsByHarness").isEqualTo(Set.of("codex", "claude"));
			requireThat(repository.sessions().developmentTrials().size(), "ownerPilot").isEqualTo(20);
			requireThat(peer.developmentTrials().size(), "peerPilot").isEqualTo(20);
			List<SessionRequest> peerEvaluators = peer.requests(SessionRole.EVALUATOR);
			requireThat(peerEvaluators, "peerEvaluators").isNotEmpty();
			for (SessionRequest evaluator : peerEvaluators)
			{
				// The certified low-tier agent decides the assertions, and the xhigh-tier evaluator audits its verdicts
				requireThat(Set.of(new TrialProfile("codex-xhigh", "xhigh"), new TrialProfile("codex-low", "low")),
					"peerEvaluatorProfiles").contains(evaluator.profile());
			}
			sharedTrialPlugins(repository, peer, id);

			String changedLoaderSettings = "instructionFiles=agents-md";
			repository.scope().userLoaderSettings(changedLoaderSettings);
			sharedHarnessDriftRefusal(repository, peer, id, "approve", Harness.CLAUDE);
			// A proposal ID that is not the current one is refused before the harnesses are probed
			ObjectNode otherProposal = output(repository, List.of("approve", id, "000000000000"), 1);
			requireThat(otherProposal.get("message").asString(), "otherProposalMessage").
				contains("nothing was approved");
			repository.scope().userLoaderSettings(loaderSettings);
			output(repository, List.of("approve", id, proposalId(repository, id)));
			Campaign confirmed = repository.load(id);
			requireThat(confirmed.header().evaluationHarnesses(), "harnesses").
				isEqualTo(Set.of(Harness.CODEX, Harness.CLAUDE));
			requireThat(confirmed.identity().values().containsKey(MeasurementCondition.PROVIDER), "globalProvider").
				isFalse();
			requireThat(confirmed.identity().values().get(MeasurementCondition.EVALUATOR_HARNESS), "evaluatorHarness").
				isEqualTo("claude");
			for (Cell cell : confirmed.contract().cells())
			{
				requireThat(confirmed.identity().valueOf(cell.id(), MeasurementCondition.EVALUATOR), "evaluatorVersion").
					isEqualTo(String.valueOf(evaluatorVersion));
				requireThat(confirmed.identity().valueOf(cell.id(), MeasurementCondition.PROVIDER), "cellProvider").
					isEqualTo(cell.harness().orElseThrow().commandName());
				Harness harness = cell.harness().orElseThrow();
				String version = "owner-tools 1.2";
				if (harness == Harness.CODEX)
					version = "peer-tools@market 2.3";
				requireThat(confirmed.identity().valueOf(cell.id(), MeasurementCondition.PLUGIN_VERSIONS),
					"pluginVersions").isEqualTo(version);
			}

			Files.writeString(installedManifest, "{\"name\":\"peer-tools\",\"version\":\"3.4\"}");
			repository.scope().userLoaderSettings(changedLoaderSettings);
			sharedHarnessDriftRefusal(repository, peer, id, "continue", Harness.CLAUDE);
			repository.scope().userLoaderSettings(loaderSettings);
			repository.sessions().sessionDuration(Duration.ofSeconds(8));
			peer.sessionDuration(Duration.ofSeconds(8));
			output(repository, List.of("continue", id));
			Campaign measured = repository.load(id);
			requireThat(measured.development().working().snapshot(), "snapshot").
				isEqualTo(confirmed.development().working().snapshot());
			requireThat(measured.development().counts().keySet(), "developmentCells").
				isEqualTo(Set.copyOf(confirmed.contract().cells().stream().map(Cell::id).toList()));
			requireThat(peer.requests(SessionRole.TRIAL).size(), "peerTrials").isGreaterThan(20);
			requireThat(repository.sessions().requests(SessionRole.TRIAL).size(), "ownerTrials").isGreaterThan(20);
			Repository reopened = new Repository(repository.root(), repository.scope(), repository.sessions(),
				new OptimizerCore(repository.scope()), repository.trialEnd(), repository.authorEnd(), repository.selection(),
				repository.selectionEnd(), repository.recordedSelection(), repository.recordedPeerSelection());
			resumeSharedCampaign(reopened, target, peer, measured);
			sharedTrialPlugins(reopened, peer, id);
			peer.port().sessionEnvironmentVersion(peer.port().sessionEnvironmentVersion() + 1);
			sharedHarnessDriftRefusal(reopened, peer, id, "continue", Harness.CODEX);
			cancelSharedCampaignWithoutPeer(reopened, peer, id);
		}
	}

	/**
	 * Starts and resumes a Codex-only evaluation from its Claude Code owner, with the configured peer plugin.
	 * <p>
	 * The initial start records all 20 pilot trials through Codex. Reopening the campaign and confirming it verifies
	 * that the CLI uses those saved trials and preserves the selected harness.
	 *
	 * @throws Exception if a fixture or command fails
	 */
	@Test
	public void resumesPeerOnlyPilotFromCli() throws Exception
	{
		// Requirement: R-L6
		// Requirement: R-L7
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path target = Path.of("CLAUDE.md");
			Path entry = Path.of("AGENTS.md");
			Repository repository = repository(cleanup, _ -> derivation(OptimizerCoreTest::keepFirstTest),
				Set.of(target, entry));
			Files.writeString(repository.root().resolve(entry), "Read CLAUDE.md for the shared instructions.\n");
			configure(repository.root(), """
				{"codex": {"plugins": [{"name": "peer-tools@market"}]}}
				""");
			SessionScript peer = sharedPeer(repository, target, entry, cleanup);
			installSharedPeerPlugin(peer, cleanup);

			ObjectNode started = output(repository, List.of("start", target.toString(), "--harness", "codex",
				"--max-concurrency", "2"));
			String id = started.path("campaign").asString();
			Campaign campaign = repository.load(id);
			requireThat(campaign.header().harness(), "owner").isEqualTo(Harness.CLAUDE);
			requireThat(campaign.header().evaluationHarnesses(), "harnesses").isEqualTo(Set.of(Harness.CODEX));
			requireThat(campaign.pluginsFor(Harness.CLAUDE), "ownerPlugins").isEmpty();
			requireThat(campaign.pluginsFor(Harness.CODEX).orElseThrow().stream().map(TrialPlugin::name).toList(),
				"peerPlugins").isEqualTo(List.of("peer-tools@market"));
			Path pilotFile = repository.directory(id).resolve("held_out/pilot.json");
			JsonNode pilots = JSON.readTree(Files.readString(pilotFile));
			JsonNode tests = pilots.path("tests");
			requireThat(tests.size(), "pilots").isEqualTo(1);
			JsonNode pilot = tests.get(0);
			requireThat(pilot.has("evaluator"), "qualifiedPilot").isFalse();
			requireThat(pilot.path("trials").size(), "pilotOutcomes").isEqualTo(20);
			requireThat(peer.developmentTrials().size(), "peerTrials").isEqualTo(20);
			for (SessionRequest request : peer.developmentTrials())
				checkSharedPluginRequest(request, Harness.CODEX, "\"2.3\"");
			requireThat(repository.sessions().requests(SessionRole.TRIAL), "ownerTrials").isEmpty();

			Repository reopened = new Repository(repository.root(), repository.scope(), repository.sessions(),
				new OptimizerCore(repository.scope()), repository.trialEnd(), repository.authorEnd(), repository.selection(),
				repository.selectionEnd(), repository.recordedSelection(), repository.recordedPeerSelection());
			resumeSharedCampaign(reopened, target, peer, campaign);
			requireThat(JSON.readTree(Files.readString(pilotFile)), "resumedPilot").isEqualTo(pilots);
			output(reopened, List.of("approve", id, proposalId(reopened, id)));
			Cell cell = reopened.load(id).contract().findCell(pilot.path("cell").asString()).orElseThrow();
			requireThat(cell.harness(), "confirmedCellHarness").isEqualTo(Optional.of(Harness.CODEX));
		}
	}

	/**
	 * After the owner's evaluator changes, a peer-only proposal must be shown with a fresh pilot before confirmation.
	 *
	 * @throws Exception if a fixture or command fails
	 */
	@Test
	public void refreshesPeerPilotForChangedEvaluator() throws Exception
	{
		// Requirement: R-L7
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path target = Path.of("CLAUDE.md");
			Path entry = Path.of("AGENTS.md");
			Repository repository = repository(cleanup, _ -> derivation(OptimizerCoreTest::keepFirstTest),
				Set.of(target, entry));
			Files.writeString(repository.root().resolve(entry), "Read CLAUDE.md for the shared instructions.\n");
			configure(repository.root(), "{\"codex\":{\"plugins\":[]}}");
			SessionScript peer = sharedPeer(repository, target, entry, cleanup);
			String id = output(repository, List.of("start", target.toString(), "--harness", "codex")).
				path("campaign").asString();
			Path heldOut = repository.directory(id).resolve("held_out");
			Path snapshot = heldOut.resolve("campaign.json");
			Path pilot = heldOut.resolve("pilot.json");
			byte[] originalSnapshot = Files.readAllBytes(snapshot);
			byte[] originalPilot = Files.readAllBytes(pilot);
			SessionScript owner = repository.sessions();
			int ownerRequests = owner.requests().size();
			int peerRequests = peer.requests().size();
			int newVersion = owner.port().evaluatorVersion() + 1;
			owner.port().evaluatorVersion(newVersion);

			ObjectNode refusal = output(repository, List.of("approve", id, proposalId(repository, id)), 1);

			requireThat(refusal.path("message").asString(), "refusal").contains("guard pilot").contains("`start`");
			requireThat(Files.readAllBytes(snapshot), "snapshot").isEqualTo(originalSnapshot);
			requireThat(Files.readAllBytes(pilot), "pilot").isEqualTo(originalPilot);
			requireThat(owner.requests().size(), "ownerRequests").isEqualTo(ownerRequests);
			requireThat(peer.requests().size(), "peerRequests").isEqualTo(peerRequests);
			int authorRequests = owner.requests(SessionRole.CONTRACT_AUTHOR).size();
			requireThat(output(repository, List.of("start", target.toString())).path("campaign").asString(),
				"refreshedCampaign").isEqualTo(id);
			requireThat(owner.requests(SessionRole.CONTRACT_AUTHOR).size(), "authorRequests").isEqualTo(authorRequests);
			requireThat(owner.requests(SessionRole.TRIAL), "ownerTrials").isEmpty();
			requireThat(peer.developmentTrials().size(), "peerTrials").isEqualTo(2 * GuardPilot.TRIALS);

			output(repository, List.of("approve", id, proposalId(repository, id)));
			Campaign confirmed = repository.load(id);
			String cell = confirmed.contract().cells().getFirst().id();
			requireThat(confirmed.identity().valueOf(cell, MeasurementCondition.EVALUATOR), "evaluatorVersion").
				isEqualTo(String.valueOf(newVersion));
		}
	}

	/**
	 * Exercises a missing peer plugin and a peer loader that does not load the target in the same project.
	 *
	 * @param repository the shared campaign's project and owner
	 * @param peer the peer trial script and installation lookup
	 * @param cleanup removes temporary plugin directories
	 * @param target the shared target
	 * @param entry the Codex instruction entry
	 * @return the manifest of the peer's installed copy
	 * @throws Exception if the fixture cannot be created
	 */
	private static Path prepareSharedPlugin(Repository repository, SessionScript peer, TemporaryDirectories cleanup,
		Path target, Path entry) throws Exception
	{
		List<String> start = List.of("start", target.toString(), "--harness", "codex", "--harness", "claude");
		ObjectNode refused = output(repository, start, 1);
		requireThat(refused.path("reason").asString(), "reason").isEqualTo("harness_unavailable");
		requireThat(refused.path("message").asString(), "message").contains("peer-tools@market");

		Path manifest = installSharedPeerPlugin(peer, cleanup);
		List<DerivedSource> sources = sharedPeerSources(target, entry);
		peer.derivedSources(List.of(sources.getFirst()));

		ObjectNode unloaded = output(repository, start, 1);

		requireThat(unloaded.path("reason").asString(), "unloadedReason").isEqualTo("harness_unavailable");
		requireThat(unloaded.path("message").asString(), "unloadedMessage").contains(Harness.CODEX.productName()).
			contains(target.toString());
		requireThat(repository.sessions().requests(), "ownerRequests").isEmpty();
		requireThat(peer.requests(), "peerRequests").isEmpty();
		requireThat(Files.exists(repository.campaigns()), "campaignDirectory").isFalse();
		peer.derivedSources(sources);
		return manifest;
	}

	/**
	 * Registers the Codex fixture's installed trial plugin.
	 *
	 * @param peer the Codex fixture
	 * @param cleanup removes temporary plugin directories
	 * @return the installed plugin manifest
	 * @throws IOException if the fixture cannot be written
	 */
	private static Path installSharedPeerPlugin(SessionScript peer, TemporaryDirectories cleanup) throws IOException
	{
		Path installed = cleanup.add(Files.createTempDirectory("shared-installed-plugin-")).toRealPath();
		Path manifest = installed.resolve(".codex-plugin/plugin.json");
		Files.createDirectories(manifest.getParent());
		Files.writeString(manifest, "{\"name\":\"peer-tools\",\"version\":\"2.3\"}");
		peer.install("peer-tools@market", List.of(installed));
		return manifest;
	}

	/**
	 * Checks the persisted ordered plugin lists and trial requests.
	 *
	 * @param repository the shared campaign's project and owner
	 * @param peer the peer trial script
	 * @param id the campaign
	 * @throws Exception if the campaign cannot be read
	 */
	private static void sharedTrialPlugins(Repository repository, SessionScript peer, String id) throws Exception
	{
		Campaign campaign = repository.load(id);
		List<TrialPlugin> ownerPlugins = campaign.pluginsFor(Harness.CLAUDE).orElseThrow();
		List<TrialPlugin> peerPlugins = campaign.pluginsFor(Harness.CODEX).orElseThrow();
		requireThat(ownerPlugins.stream().map(TrialPlugin::name).toList(), "ownerPlugins").
			isEqualTo(List.of("owner-tools"));
		requireThat(peerPlugins.stream().map(TrialPlugin::name).toList(), "peerPlugins").
			isEqualTo(List.of("peer-tools@market"));
		for (SessionRequest request : repository.sessions().requests(SessionRole.TRIAL))
			checkSharedPluginRequest(request, Harness.CLAUDE, "\"owner-tools\"");
		for (SessionRequest request : peer.requests(SessionRole.TRIAL))
			checkSharedPluginRequest(request, Harness.CODEX, "\"2.3\"");
	}

	/**
	 * Checks the manifest that a trial's prepared source supplies.
	 *
	 * @param request a trial request
	 * @param harness the harness's manifest convention
	 * @param expected the expected manifest content
	 * @throws IOException if the prepared plugin cannot be read
	 */
	private static void checkSharedPluginRequest(SessionRequest request, Harness harness, String expected)
		throws IOException
	{
		requireThat(request.plugins().size(), "plugins").isEqualTo(1);
		String manifest = Files.readString(request.plugins().getFirst().resolve(harness.pluginManifest()));
		requireThat(manifest, "manifest").contains(expected);
	}

	/**
	 * Reopens the campaign without selecting harnesses and reads the outcomes from the same fork.
	 *
	 * @param repository the shared campaign in a freshly opened optimizer
	 * @param target the project's shared prompt
	 * @param peer the peer trial script
	 * @param measured the evidence recorded before reopening the optimizer
	 * @throws Exception if the campaign cannot be read
	 */
	private static void resumeSharedCampaign(Repository repository, Path target, SessionScript peer, Campaign measured)
		throws Exception
	{
		String id = measured.header().id();
		int ownerRequests = repository.sessions().requests().size();
		int peerRequests = peer.requests().size();

		ObjectNode resumed = output(repository, List.of("start", target.toString()));

		requireThat(resumed.path("campaign").asString(), "resumedCampaign").isEqualTo(id);
		Campaign loaded = repository.load(id);
		requireThat(loaded.header().evaluationHarnesses(), "resumedHarnesses").
			isEqualTo(measured.header().evaluationHarnesses());
		requireThat(loaded.development(), "resumedEvidence").isEqualTo(measured.development());
		requireThat(repository.sessions().requests().size(), "ownerRequests").isEqualTo(ownerRequests);
		requireThat(peer.requests().size(), "peerRequests").isEqualTo(peerRequests);
	}

	/**
	 * Checks that the CLI refuses a changed harness without updating the campaign or requesting sessions.
	 *
	 * @param repository the shared campaign's project and owner
	 * @param peer the peer trial script
	 * @param id the campaign
	 * @param command the CLI operation attempted against the campaign
	 * @param changedHarness the harness whose configuration changed
	 * @throws Exception if the campaign cannot be read
	 */
	private static void sharedHarnessDriftRefusal(Repository repository, SessionScript peer, String id,
		String command, Harness changedHarness)
		throws Exception
	{
		Path snapshot = repository.directory(id).resolve("held_out/campaign.json");
		byte[] before = Files.readAllBytes(snapshot);
		int ownerRequests = repository.sessions().requests().size();
		int peerRequests = peer.requests().size();

		List<String> arguments = new ArrayList<>(List.of(command, id));
		if (command.equals("approve"))
			arguments.add(proposalId(repository, id));
		ObjectNode refused = output(repository, arguments, 1);

		requireThat(refused.path("reason").asString(), "reason").isEqualTo("harness_conditions_changed");
		requireThat(refused.path("message").asString(), "message").contains(changedHarness.productName());
		requireThat(Files.readAllBytes(snapshot), "snapshot").isEqualTo(before);
		requireThat(repository.sessions().requests().size(), "ownerRequests").isEqualTo(ownerRequests);
		requireThat(peer.requests().size(), "peerRequests").isEqualTo(peerRequests);
	}

	/**
	 * Cancels a shared campaign when its owner can no longer open the peer trial port.
	 *
	 * @param repository the shared campaign's project and owner
	 * @param peer the peer trial script
	 * @param id the campaign
	 * @throws Exception if the campaign cannot be read
	 */
	private static void cancelSharedCampaignWithoutPeer(Repository repository, SessionScript peer, String id)
		throws Exception
	{
		int ownerRequests = repository.sessions().requests().size();
		int peerRequests = peer.requests().size();
		repository.scope().usePeerTrials(null);

		output(repository, List.of("stop", id));

		requireThat(repository.load(id).lifecycle(), "lifecycle").isEqualTo(Lifecycle.CANCELLED);
		requireThat(repository.sessions().requests().size(), "ownerRequests").isEqualTo(ownerRequests);
		requireThat(peer.requests().size(), "peerRequests").isEqualTo(peerRequests);
	}

	/**
	 * Reduces the contract fixture to a single prompt test.
	 *
	 * @param proposal the contract author's output
	 */
	private static void keepFirstTest(ObjectNode proposal)
	{
		for (String key : List.of("requirements", "tests"))
		{
			ArrayNode values = (ArrayNode) proposal.get(key);
			JsonNode first = values.get(0);
			values.removeAll().add(first);
		}
		proposal.putArray("scope_conditions");
		proposal.putArray("conflicts");
	}

	/**
	 * Supplies the peer's read-only metadata command, model-free trial sessions and evaluator sessions.
	 *
	 * @param repository the project and its owner scope
	 * @param target the shared target
	 * @param entry the peer's entry file
	 * @param cleanup removes temporary trial sources
	 * @return the peer script
	 * @throws IOException if the fixture cannot be created
	 */
	private static SessionScript sharedPeer(Repository repository, Path target, Path entry,
		TemporaryDirectories cleanup) throws IOException
	{
		Path scratch = cleanup.add(Files.createTempDirectory("shared-peer-"));
		AtomicInteger sequence = new AtomicInteger();
		Path evaluatorOutput = Files.createDirectory(scratch.resolve("evaluator"));
		Path evaluatorTranscript = Files.createFile(evaluatorOutput.resolve("transcript.jsonl"));
		Path evaluatorEffects = Files.createDirectory(evaluatorOutput.resolve("effects"));
		Path evaluatorProject = Files.createDirectory(evaluatorOutput.resolve("initial-project"));
		// The peer's evaluators decide the trials of evaluator selection as the owner's do
		EvaluatorSelectionScript selecting = new EvaluatorSelectionScript(JSON);
		SessionScript peer = new SessionScript(repository.scope().clock(), request ->
		{
			if (request.role() == SessionRole.EVALUATOR)
			{
				String turn = request.turns().getFirst();
				String message;
				if (EvaluatorSelectionScript.decidesTrial(turn))
					message = selecting.evaluation(turn);
				else
					message = evaluation(request);
				return new SessionResult.Completed(evaluatorTranscript, List.of(List.of(message)),
					evaluatorEffects, evaluatorProject, "model", null, null, List.of(), "CLAUDE.md", List.of());
			}
			requireThat(request.role(), "peerRole").isEqualTo(SessionRole.TRIAL);
			requireThat(Files.isRegularFile(request.source().resolve(entry)), "peerEntry").isTrue();
			return trialResult(request, scratch.resolve("trial-" + sequence.incrementAndGet()));
		});
		peer.derivedSources(sharedPeerSources(target, entry));
		repository.scope().usePeerArtifact(scratch.resolve("installed-peer"));
		repository.scope().usePeerTrials(peer.port());
		repository.scope().launchProcesses(builder ->
		{
			ByteArrayOutputStream bytes = new ByteArrayOutputStream();
			int exit;
			try (PrintStream out = new PrintStream(bytes, true, StandardCharsets.UTF_8))
			{
				List<String> args = builder.command().subList(1, builder.command().size());
				if (args.getFirst().equals("--resolve-profile"))
					return peerProfile(args.get(args.indexOf("--agent") + 1));
				exit = PromptOptimizerCli.run(args.toArray(String[]::new), _ -> new TestOptimizerCommandScope<>(
					Harness.CODEX, repository.root(), Set.of(target, entry), _ -> peer.port()), ZoneOffset.UTC, out);
			}
			FakeHarnessCli process = new FakeHarnessCli(_ ->
			{
			}, exit);
			process.emit(bytes.toString(StandardCharsets.UTF_8).stripTrailing());
			process.exit();
			return process;
		});
		return peer;
	}

	/**
	 * Returns the process that prints what the model-free Codex runner resolves an assertion evaluator agent to.
	 *
	 * @param agent the agent's name
	 * @return the finished process
	 */
	private static Process peerProfile(String agent)
	{
		if (!AssertionEvaluatorTiers.CHEAPER_AGENTS.contains(agent) && !agent.equals(AssertionEvaluatorTiers.XHIGH_AGENT))
		{
			FakeHarnessCli absent = new FakeHarnessCli(_ ->
			{
			}, HarnessRunnerOptions.ABSENT_AGENT_STATUS);
			absent.exit();
			return absent;
		}
		FakeHarnessCli process = new FakeHarnessCli(_ ->
		{
		}, 0);
		process.emit("owner=agent:" + agent + "\nmodel=" + peerModel(agent) +
			"\neffort=" + agent.substring(agent.lastIndexOf('-') + 1));
		process.exit();
		return process;
	}

	/**
	 * Returns the model that the model-free Codex runner resolves an assertion evaluator agent to.
	 *
	 * @param agent the agent's name
	 * @return the model's name
	 */
	private static String peerModel(String agent)
	{
		return "codex-" + agent.substring(agent.lastIndexOf('-') + 1);
	}

	/**
	 * Describes the native loader observations returned by the model-free Codex fixture.
	 *
	 * @param target the shared prompt file
	 * @param entry the Codex entry file
	 * @return the loaded paths
	 */
	private static List<DerivedSource> sharedPeerSources(Path target, Path entry)
	{
		return List.of(new DerivedSource(entry.toString(), "Codex uses this instruction entry."),
			new DerivedSource(target.toString(), "The Codex entry includes the shared prompt."));
	}

	/**
	 * Verifies that a resumed {@code start} that names a goal that differs from the campaign's refuses, names both
	 * goals and tells the user to start a new campaign, and starts no session and changes nothing.
	 *
	 * @throws Exception if the project cannot be written or a start fails other than by a refusal
	 */
	@Test
	public void resumeRefusesChangedGoal() throws Exception
	{
		// Requirement: R-I11
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation());
			String recorded = "Replies stay brief without dropping facts.";
			String named = "Replies cite their sources.";
			String id = repository.core().start(Path.of("CLAUDE.md"), Campaign.DEFAULT_CEILING, recorded).status().
				campaignId();
			int requests = repository.sessions().requests().size();

			String refusal = refusal(() -> repository.core().start(Path.of("CLAUDE.md"), Campaign.DEFAULT_CEILING,
				named));

			requireThat(refusal, "refusal").contains(recorded).contains(named).contains("start a new campaign");
			requireThat(repository.sessions().requests().size(), "requests").isEqualTo(requests);
			requireThat(repository.load(id).header().goal(), "goal").isEqualTo(recorded);
		}
	}

	/**
	 * Verifies that a resumed {@code start} refuses a goal for a campaign that recorded none and says that the
	 * campaign has none.
	 * <p>
	 * The first start derives and saves a campaign with no goal. The second start supplies a goal for that campaign
	 * to exercise the refusal against its original saved state.
	 *
	 * @throws Exception if the project cannot be written or a start fails other than by a refusal
	 */
	@Test
	public void resumeRefusesGoalAddedToNone() throws Exception
	{
		// Requirement: R-I11
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation());
			String named = "Replies cite their sources.";
			repository.core().start(Path.of("CLAUDE.md"));

			String refusal = refusal(() -> repository.core().start(Path.of("CLAUDE.md"), Campaign.DEFAULT_CEILING,
				named));

			requireThat(refusal, "refusal").contains(named).contains("no goal").contains("start a new campaign");
		}
	}

	/**
	 * Verifies that a resumed {@code start} that names the campaign's own goal continues the campaign.
	 *
	 * @throws Exception if the project cannot be written or a start fails
	 */
	@Test
	public void resumeKeepsSameGoal() throws Exception
	{
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation());
			String goal = "Replies stay brief without dropping facts.";
			String id = repository.core().start(Path.of("CLAUDE.md"), Campaign.DEFAULT_CEILING, goal).status().
				campaignId();

			String resumed = repository.core().start(Path.of("CLAUDE.md"), Campaign.DEFAULT_CEILING, goal).status().
				campaignId();

			requireThat(resumed, "resumed").isEqualTo(id);
		}
	}

	/**
	 * Verifies that a resumed {@code start} that names no goal continues a campaign that has one without changing it.
	 *
	 * @throws Exception if the project cannot be written or a start fails
	 */
	@Test
	public void resumeKeepsGoalWithoutGoal() throws Exception
	{
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation());
			String goal = "Replies stay brief without dropping facts.";
			String id = repository.core().start(Path.of("CLAUDE.md"), Campaign.DEFAULT_CEILING, goal).status().
				campaignId();

			String resumed = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();

			requireThat(resumed, "resumed").isEqualTo(id);
			requireThat(repository.load(id).header().goal(), "goal").isEqualTo(goal);
		}
	}

	/**
	 * Verifies that {@code start} after {@code stop}, while the cancelled campaign still waits for its contract to be
	 * confirmed, names the cancelled campaign and offers its resume, and neither crashes nor presents the campaign's
	 * held proposal nor starts a session nor changes the campaign.
	 *
	 * @throws Exception if the project cannot be written or a command fails
	 */
	@Test
	public void startAfterCancelNamesCancellation() throws Exception
	{
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation());
			String id = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();
			repository.core().stop(id);
			int requests = repository.sessions().requests().size();
			Campaign before = repository.load(id);

			CommandResult result = repository.core().start(Path.of("CLAUDE.md"));

			requireThat(result.status().campaignId(), "campaignId").isEqualTo(id);
			requireThat(result.status().lifecycle(), "lifecycle").isEqualTo(Lifecycle.CANCELLED);
			requireThat(result.message(), "message").contains(id).contains("cancelled").contains("resume");
			requireThat(result.proposalFile(), "proposalFile").isNull();
			requireThat(result.status().choices().stream().map(ChoiceItem::choice).toList(), "choices").
				contains(Choice.RESUME);
			requireThat(repository.sessions().requests().size(), "requests").isEqualTo(requests);
			requireThat(repository.load(id), "stored").isEqualTo(before);
		}
	}

	/**
	 * Verifies that {@code start} with a goal that differs from the goal of a cancelled campaign starts a new
	 * campaign with that goal, closes the cancelled campaign and keeps its record as history, and that a later
	 * {@code start} continues the new campaign.
	 *
	 * @throws Exception if the project cannot be written or a command fails
	 */
	@Test
	public void startAfterCancelNewGoalStartsNew() throws Exception
	{
		// Requirement: R-I11
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation());
			String recorded = "Replies stay brief without dropping facts.";
			String named = "Replies cite their sources.";
			String cancelled = repository.core().start(Path.of("CLAUDE.md"), Campaign.DEFAULT_CEILING, recorded).
				status().campaignId();
			repository.core().stop(cancelled);

			CommandResult result = repository.core().start(Path.of("CLAUDE.md"), Campaign.DEFAULT_CEILING, named);

			String started = result.status().campaignId();
			requireThat(started, "started").isNotEqualTo(cancelled);
			Campaign created = repository.load(started);
			requireThat(created.lifecycle(), "lifecycle").isEqualTo(Lifecycle.ACTIVE);
			requireThat(created.header().goal(), "goal").isEqualTo(named);
			Campaign history = repository.load(cancelled);
			requireThat(history.lifecycle(), "historyLifecycle").isEqualTo(Lifecycle.CLOSED);
			requireThat(history.header().goal(), "historyGoal").isEqualTo(recorded);
			String continued = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();
			requireThat(continued, "continued").isEqualTo(started);
		}
	}

	/**
	 * Verifies that {@code start} with a file of extra permissions that differs from those of a cancelled campaign
	 * starts a new campaign with them and closes the cancelled campaign.
	 *
	 * @throws Exception if the project cannot be written or a command fails
	 */
	@Test
	public void startAfterCancelNewPermissionsStartsNew() throws Exception
	{
		// Requirement: R-I11
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation());
			Path directory = scope.add(Files.createTempDirectory("cat-extra-"));
			Path first = extraPermissionsFile(directory, "first.json", List.of(cachePath("one")), "[]");
			Path second = extraPermissionsFile(directory, "second.json", List.of(cachePath("two")), "[]");
			String cancelled = repository.core().start(Path.of("CLAUDE.md"), Campaign.DEFAULT_CEILING, null, first).
				status().campaignId();
			repository.core().stop(cancelled);

			String started = repository.core().start(Path.of("CLAUDE.md"), Campaign.DEFAULT_CEILING, null, second).
				status().campaignId();

			requireThat(started, "started").isNotEqualTo(cancelled);
			requireThat(repository.load(started).header().extraPermissions().writes(), "writes").
				isEqualTo(List.of(cachePath("two")));
			requireThat(repository.load(cancelled).lifecycle(), "historyLifecycle").isEqualTo(Lifecycle.CLOSED);
		}
	}

	/**
	 * Verifies that {@code start} that names the goal of a cancelled campaign neither starts a new campaign nor
	 * closes the cancelled one: it reports the cancellation, as a start that names no goal does.
	 *
	 * @throws Exception if the project cannot be written or a command fails
	 */
	@Test
	public void startAfterCancelSameGoalKeepsCancelled() throws Exception
	{
		// Requirement: R-I11
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation());
			String goal = "Replies stay brief without dropping facts.";
			String id = repository.core().start(Path.of("CLAUDE.md"), Campaign.DEFAULT_CEILING, goal).status().
				campaignId();
			repository.core().stop(id);
			Campaign before = repository.load(id);

			CommandResult result = repository.core().start(Path.of("CLAUDE.md"), Campaign.DEFAULT_CEILING, goal);

			requireThat(result.status().campaignId(), "campaignId").isEqualTo(id);
			requireThat(result.message(), "message").contains("cancelled");
			requireThat(repository.load(id), "stored").isEqualTo(before);
		}
	}

	/**
	 * Verifies that {@code start --harness} with a harness set that differs from the cancelled campaign's starts a new
	 * campaign with that set, as a different goal does, closes the cancelled campaign and keeps its record as history
	 * (user ruling, 2026-12-10).
	 *
	 * @throws Exception if the fixture or a command fails
	 */
	@Test
	public void startAfterCancelNewHarnessSet() throws Exception
	{
		// Requirement: R-L6
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path target = Path.of("CLAUDE.md");
			Path entry = Path.of("AGENTS.md");
			Repository repository = repository(cleanup, _ -> derivation(OptimizerCoreTest::keepFirstTest),
				Set.of(target, entry));
			Files.writeString(repository.root().resolve(entry), "Read CLAUDE.md for the shared instructions.\n");
			configure(repository.root(), """
				{"claude": {"plugins": []}, "codex": {"plugins": [{"name": "peer-tools@market"}]}}
				""");
			SessionScript peer = sharedPeer(repository, target, entry, cleanup);
			installSharedPeerPlugin(peer, cleanup);
			String cancelled = output(repository, List.of("start", target.toString())).path("campaign").asString();
			output(repository, List.of("stop", cancelled));

			ObjectNode started = output(repository, List.of("start", target.toString(), "--harness", "codex",
				"--max-concurrency", "2"));

			String id = started.path("campaign").asString();
			requireThat(id, "started").isNotEqualTo(cancelled);
			Campaign created = repository.load(id);
			requireThat(created.lifecycle(), "lifecycle").isEqualTo(Lifecycle.ACTIVE);
			requireThat(created.header().evaluationHarnesses(), "harnesses").isEqualTo(Set.of(Harness.CODEX));
			Campaign history = repository.load(cancelled);
			requireThat(history.lifecycle(), "historyLifecycle").isEqualTo(Lifecycle.CLOSED);
			requireThat(history.header().evaluationHarnesses(), "historyHarnesses").
				isEqualTo(Set.of(Harness.CLAUDE));
			String continued = output(repository, List.of("start", target.toString())).path("campaign").asString();
			requireThat(continued, "continued").isEqualTo(id);
		}
	}

	/**
	 * Verifies that {@code start --harness} that names the cancelled campaign's own harness set, in any order, neither
	 * starts a new campaign nor closes the cancelled one: it reports the cancellation.
	 *
	 * @throws Exception if the project cannot be written or a command fails
	 */
	@Test
	public void startAfterCancelSameHarnessSet() throws Exception
	{
		// Requirement: R-L6
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation());
			String id = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();
			repository.core().stop(id);
			Campaign before = repository.load(id);
			int requests = repository.sessions().requests().size();

			CommandResult result = repository.core().start(Path.of("CLAUDE.md"), Campaign.DEFAULT_CEILING, null, null,
				Set.of(Harness.CLAUDE));

			requireThat(result.status().campaignId(), "campaignId").isEqualTo(id);
			requireThat(result.status().lifecycle(), "lifecycle").isEqualTo(Lifecycle.CANCELLED);
			requireThat(result.message(), "message").contains("cancelled");
			requireThat(repository.load(id), "stored").isEqualTo(before);
			requireThat(repository.sessions().requests().size(), "requests").isEqualTo(requests);
		}
	}

	/**
	 * Verifies that a {@code start --harness} for a cancelled campaign that the peer refuses closes nothing: the
	 * cancelled campaign stays cancelled and no new campaign is stored, as for any refused start.
	 *
	 * @throws Exception if the fixture or a command fails
	 */
	@Test
	public void refusedHarnessStartClosesNothing() throws Exception
	{
		// Requirement: R-L6
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path target = Path.of("CLAUDE.md");
			Path entry = Path.of("AGENTS.md");
			Repository repository = repository(cleanup, _ -> singleTestDerivation(), Set.of(target, entry));
			Files.writeString(repository.root().resolve(entry), "Instructions loaded by the peer.");
			configure(repository.root(), "{\"claude\":{\"plugins\":[]},\"codex\":{\"plugins\":[]}}");
			String id = repository.core().start(target).status().campaignId();
			repository.core().stop(id);
			Campaign before = repository.load(id);
			repository.scope().usePeerArtifact(repository.root().resolve("installed-peer"));
			repository.scope().launchProcesses(_ ->
			{
				throw new IOException("fixture peer cannot start");
			});

			String refused = refusal(() -> repository.core().start(target, Campaign.DEFAULT_CEILING, null, null,
				Set.of(Harness.CLAUDE, Harness.CODEX)));

			requireThat(refused, "refusal").contains("fixture peer cannot start");
			requireThat(repository.load(id), "stored").isEqualTo(before);
			requireThat(repository.core().start(target).status().campaignId(), "continued").isEqualTo(id);
		}
	}

	/**
	 * Verifies that {@code stop} on a cancelled campaign succeeds as a no-op that says the campaign is already
	 * cancelled (user ruling, 2026-12-10): it changes nothing and starts no session.
	 *
	 * @throws Exception if the project cannot be written or a command fails
	 */
	@Test
	public void stopOnCancelledCampaignSucceedsAsNoOp() throws Exception
	{
		// Requirement: R-I11
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation());
			String id = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();
			repository.core().stop(id);
			Campaign before = repository.load(id);
			int requests = repository.sessions().requests().size();

			ObjectNode again = output(repository, List.of("stop", id));

			requireThat(again.path("status").asString(), "status").isNotEqualTo("refused");
			requireThat(again.path("message").asString(), "message").contains(id).contains("already cancelled");
			requireThat(repository.core().stop(id).status().lifecycle(), "lifecycle").isEqualTo(Lifecycle.CANCELLED);
			requireThat(repository.load(id), "stored").isEqualTo(before);
			requireThat(repository.sessions().requests().size(), "requests").isEqualTo(requests);
		}
	}

	/**
	 * Verifies that {@code stop} on a closed campaign succeeds as a no-op that says the campaign is already closed
	 * (user ruling, 2026-12-10): it changes nothing and starts no session.
	 *
	 * @throws Exception if the project cannot be written or a command fails
	 */
	@Test
	public void stopOnClosedCampaignSucceedsAsNoOp() throws Exception
	{
		// Requirement: R-I11
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation());
			String closed = repository.core().start(Path.of("CLAUDE.md"), Campaign.DEFAULT_CEILING, "First goal.").
				status().campaignId();
			repository.core().stop(closed);
			repository.core().start(Path.of("CLAUDE.md"), Campaign.DEFAULT_CEILING, "Second goal.");
			requireThat(repository.load(closed).lifecycle(), "closed").isEqualTo(Lifecycle.CLOSED);
			Campaign before = repository.load(closed);
			int requests = repository.sessions().requests().size();

			ObjectNode again = output(repository, List.of("stop", closed));

			requireThat(again.path("status").asString(), "status").isNotEqualTo("refused");
			requireThat(again.path("message").asString(), "message").contains(closed).contains("already closed").
				contains("stop changed nothing");
			requireThat(repository.core().stop(closed).status().lifecycle(), "lifecycle").isEqualTo(Lifecycle.CLOSED);
			requireThat(repository.load(closed), "stored").isEqualTo(before);
			requireThat(repository.sessions().requests().size(), "requests").isEqualTo(requests);
		}
	}

	/**
	 * Verifies that {@code start} with a different goal still refuses while the campaign is active, so that the user
	 * stops it first, and that the refusal changes nothing.
	 *
	 * @throws Exception if the project cannot be written or a start fails other than by a refusal
	 */
	@Test
	public void startWithNewGoalOnActiveCampaignRefuses() throws Exception
	{
		// Requirement: R-I11
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation());
			String id = repository.core().start(Path.of("CLAUDE.md"), Campaign.DEFAULT_CEILING, "Stay brief.").
				status().campaignId();
			Campaign before = repository.load(id);

			String refusal = refusal(() -> repository.core().start(Path.of("CLAUDE.md"), Campaign.DEFAULT_CEILING,
				"Cite sources."));

			requireThat(refusal, "refusal").contains("stop " + id);
			requireThat(repository.load(id), "stored").isEqualTo(before);
		}
	}

	/**
	 * Verifies that a resumed {@code start} whose goal and permissions both differ names both in one refusal.
	 *
	 * @throws Exception if the project cannot be written or a start fails other than by a refusal
	 */
	@Test
	public void resumeRefusalNamesGoalAndPermissions() throws Exception
	{
		// Requirement: R-I11
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation());
			Path file = extraPermissionsFile(scope.add(Files.createTempDirectory("cat-extra-")), "file.json",
				List.of(cachePath("one")), "[]");
			repository.core().start(Path.of("CLAUDE.md"), Campaign.DEFAULT_CEILING, "Replies stay brief.");

			String refusal = refusal(() -> repository.core().start(Path.of("CLAUDE.md"), Campaign.DEFAULT_CEILING,
				"Replies cite their sources.", file));

			requireThat(refusal, "refusal").contains("Replies stay brief.").contains("Replies cite their sources.").
				contains(cachePath("one").toString());
		}
	}

	/**
	 * Writes a file of extra permissions.
	 *
	 * @param directory the directory that receives the file
	 * @param name      the file's name
	 * @param writes    the paths that the file lists, written as the JSON text of each path's platform form
	 * @param hosts     the JSON array of the hosts
	 * @return the file
	 * @throws IOException if the file cannot be written
	 */
	private static Path extraPermissionsFile(Path directory, String name, List<Path> writes, String hosts)
		throws IOException
	{
		String writeTexts = JSON.writeValueAsString(writes.stream().map(Path::toString).toList());
		return Files.writeString(directory.resolve(name),
			"{\"format_version\": 1, \"writes\": " + writeTexts + ", \"hosts\": " + hosts + "}");
	}

	/**
	 * Returns an absolute path below a {@code cache} folder at the root of the temporary directory's file store, which
	 * is {@code /cache/<name>} on Linux and macOS and {@code C:\cache\<name>} on Windows, where a path that starts with
	 * a separator is not absolute.
	 *
	 * @param name the name of the entry in the cache folder
	 * @return the absolute path
	 */
	private static Path cachePath(String name)
	{
		return Path.of(System.getProperty("java.io.tmpdir")).toAbsolutePath().getRoot().resolve("cache").resolve(name);
	}

	/**
	 * Verifies that a refused proposal gets one correction turn in the same contract author session, which names the
	 * refusal reasons, and that the corrected proposal is presented.
	 *
	 * @throws IOException if the project cannot be written
	 * @throws CommandRefusedException if the project cannot start a campaign
	 * @throws InterruptedException if the session wait is interrupted
	 */
	@Test
	public void startCorrectsRefusedProposal() throws IOException, CommandRefusedException, InterruptedException
	{
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, reply ->
			{
				if (reply == 0)
					return "invalid proposal";
				return singleTestDerivation();
			});

			CommandResult result = repository.core().start(Path.of("CLAUDE.md"));

			requireThat(result.message(), "message").isNull();
			requireThat(repository.sessions().requests(SessionRole.CONTRACT_AUTHOR).size(), "contractAuthors").
				isEqualTo(1);
			requireThat(repository.sessions().followUps, "followUps").size().isEqualTo(1);
			requireThat(repository.sessions().followUps.getFirst(), "correction").
				contains("`cat-output.json` is not one JSON object");
			requireThat(Files.exists(repository.directory(result.status().campaignId()).resolve("held_out/proposal.json")),
				"proposalFileExists").isTrue();
		}
	}

	/**
	 * A broker that finishes the correction before the requester is interrupted while waiting for it.
	 */
	private static final class SettledAuthorPort extends FakeSessionPort
	{
		private final RetainedTrialResponse.Identity identity = new RetainedTrialResponse.Identity(UUID.randomUUID(),
			Optional.of(new RetainedTrialResponse.HarnessSession("claude", "contract-author-session")));
		private RetainedTrialClaim original;
		private RetainedTrialClaim successor;
		private SessionResult.Completed first;
		private SessionResult.Completed settled;
		private int exports;
		private int discards;
		/**
		 * The checkpoint of each session that writes new held-out test cases, by its request.
		 */
		private final Map<UUID, RetainedTrialClaim> newTestCases = new HashMap<>();

		@Override
		public boolean recoversContractAuthor()
		{
			return true;
		}

		@Override
		public RetainedTrialResponse retainedTrial(RetainedTrialRequest request)
		{
			RetainedTrialClaim checkpoint = newTestCases.get(request.requestId());
			if (checkpoint != null)
			{
				if (request.operation() == RetainedTrialRequest.Operation.DISCARD)
				{
					return new RetainedTrialResponse(request.requestId(), RetainedTrialResponse.Status.DISCARDED,
						Optional.empty(), OptionalInt.empty());
				}
				return new RetainedTrialResponse(request.requestId(), RetainedTrialResponse.Status.READY,
					Optional.of(checkpoint.identity()), OptionalInt.of(checkpoint.completedTurns()));
			}
			requireThat(request.requestId(), "originalRequest").isEqualTo(original.requestId());
			if (request.operation() == RetainedTrialRequest.Operation.DISCARD)
			{
				requireThat(request.identity(), "discardedIdentity").isEqualTo(Optional.of(successor.identity()));
				++discards;
				return new RetainedTrialResponse(request.requestId(), RetainedTrialResponse.Status.DISCARDED,
					Optional.empty(), OptionalInt.empty());
			}
			requireThat(request.operation(), "brokerOperation").isEqualTo(RetainedTrialRequest.Operation.STATUS);
			RetainedTrialClaim current = original;
			if (successor != null)
				current = successor;
			return new RetainedTrialResponse(request.requestId(), RetainedTrialResponse.Status.READY,
				Optional.of(current.identity()), OptionalInt.of(current.completedTurns()));
		}

		@Override
		public SessionResult.Completed recoverContractAuthor(SessionRequest request, RetainedTrialClaim predecessor,
			RetainedTrialClaim recovered)
		{
			requireThat(request.role(), "role").isEqualTo(SessionRole.CONTRACT_AUTHOR);
			requireThat(predecessor, "exportPredecessor").isEqualTo(original);
			requireThat(recovered, "exportSuccessor").isEqualTo(successor);
			++exports;
			return settled;
		}

		@Override
		public SessionHandle startContractAuthor(SessionRequest request, UUID requestId, Optional<RetainedTrialClaim> claim)
			throws IOException
		{
			// The session that writes new held-out test cases after lint is not the derivation that this port settles
			if (newTestCases.containsKey(requestId) || request.turns().getFirst().startsWith(NEW_TEST_CASES))
			{
				RetainedTrialClaim earlier = newTestCases.get(requestId);
				int turns = request.turns().size();
				if (earlier != null)
					turns += earlier.completedTurns();
				newTestCases.put(requestId, new RetainedTrialClaim(requestId,
					new RetainedTrialResponse.Identity(UUID.randomUUID(), identity.session()), turns));
				return start(request);
			}
			if (claim.isEmpty())
			{
				requireThat(original, "originalAuthorAlreadyStarted").isNull();
				original = new RetainedTrialClaim(requestId, identity, 1);
				SessionHandle initial = start(request);
				first = (SessionResult.Completed) initial.completion().toCompletableFuture().join();
				return initial;
			}
			requireThat(requestId, "correctionRequest").isEqualTo(original.requestId());
			requireThat(claim.orElseThrow(), "correctionClaim").isEqualTo(original);
			requireThat(request.turns().size(), "correctionTurns").isEqualTo(1);
			requireThat(request.turns().getFirst(), "correction").contains("`cat-output.json` is not one JSON object");
			if (settled != null)
				throw new AssertionError("The retry tried to start the correction again after the broker settled it.");
			SessionResult.Completed corrected = (SessionResult.Completed) start(request).completion().
				toCompletableFuture().join();
			settled = new SessionResult.Completed(corrected.transcript(),
				List.of(first.responses().getFirst(), corrected.responses().getFirst()), corrected.effects(),
				first.initialProject(), corrected.model(), corrected.reasoning(), corrected.usage(), corrected.windows(),
				corrected.promptSources(), corrected.toolCalls());
			successor = new RetainedTrialClaim(requestId,
				new RetainedTrialResponse.Identity(UUID.randomUUID(), identity.session()), 2);
			return new SessionHandle()
			{
				@Override
				public CompletionStage<SessionResult> completion()
				{
					Thread.currentThread().interrupt();
					return new CompletableFuture<>();
				}

				@Override
				public void interrupt()
				{
					// The broker has already finished the correction.
				}
			};
		}
	}

	/**
	 * Verifies that retrying start uses the settled correction after the first command lost its result.
	 *
	 * @throws IOException if the campaign or draft cannot be read or written
	 * @throws CommandRefusedException if the campaign cannot start
	 * @throws InterruptedException if the retry is interrupted
	 */
	@Test
	public void startRecoversSettledAuthorCorrection() throws IOException, CommandRefusedException, InterruptedException
	{
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			SettledAuthorPort port = new SettledAuthorPort();
			Repository repository = repository(scope, reply ->
			{
				if (reply == 0)
					return "invalid proposal";
				return singleTestDerivation();
			}, Set.of(Path.of("CLAUDE.md")), null, false, port);
			Path target = Path.of("CLAUDE.md");

			expectThrows(InterruptedException.class, () -> repository.core().start(target));

			requireThat(port.settled.requestedTurns(), "settledTurns").isEqualTo(2);
			Path campaign;
			try (Stream<Path> campaigns = Files.list(repository.campaigns()))
			{
				List<Path> directories = campaigns.toList();
				requireThat(directories, "campaigns").size().isEqualTo(1);
				campaign = directories.getFirst();
			}
			Path heldOut = campaign.resolve("held_out");
			JsonNode draft = JSON.readTree(Files.readAllBytes(heldOut.resolve("author_draft.json")));
			requireThat(draft.path("final").asBoolean(true), "draftIsFinal").isFalse();
			requireThat(draft.path("claim").path("request").asString(), "draftOriginalRequest").
				isEqualTo(port.original.requestId().toString());
			requireThat(draft.path("claim").path("generation").asString(), "draftSlotGeneration").
				isEqualTo(port.original.identity().slotGeneration().toString());
			requireThat(draft.path("claim").path("turns").asInt(), "draftTurns").isEqualTo(1);
			Path proposal = heldOut.resolve("proposal.json");
			requireThat(Files.exists(proposal), "proposalBeforeRetry").isFalse();

			CommandResult result = repository.core().start(target);

			requireThat(result.status().campaignId(), "sameCampaign").isEqualTo(campaign.getFileName().toString());
			requireThat(result.message(), "message").isNull();
			requireThat(repository.sessions().requests(SessionRole.CONTRACT_AUTHOR).size(), "authorPhases").isEqualTo(2);
			requireThat(port.exports, "exports").isEqualTo(1);
			requireThat(port.discards, "discards").isEqualTo(1);
			requireThat(Files.isRegularFile(proposal), "proposalAfterRetry").isTrue();
		}
	}

	/**
	 * Verifies that when the corrected first proposal is also refused, CAT asks for {@code start} only, because no
	 * stored proposal exists for {@code request-changes} to regenerate.
	 *
	 * @throws IOException if the project cannot be written
	 * @throws CommandRefusedException if the project cannot start a campaign
	 * @throws InterruptedException if the session wait is interrupted
	 */
	@Test
	public void refusedFirstProposalNamesStart() throws IOException, CommandRefusedException, InterruptedException
	{
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> "invalid proposal");

			CommandResult result = repository.core().start(Path.of("CLAUDE.md"));

			requireThat(repository.sessions().followUps, "followUps").size().isEqualTo(1);
			requireThat(result.message(), "message").contains("The contract author's proposal is invalid").
				endsWith("Run `start` again to retry.").doesNotContain("request-changes");
		}
	}

	/**
	 * Verifies that a revised proposal refused after its correction turn still offers {@code request-changes} and
	 * {@code start} as retry commands.
	 * <p>
	 * One valid creation supplies the stored proposal and fork that public revision restores. Invalid scripted revision
	 * replies then exercise the refusal notice and its retry guidance. A campaign record alone lacks the proposal and
	 * fork, so it cannot reach this failure path.
	 *
	 * @throws Exception if the test fails unexpectedly
	 */
	@Test
	public void refusedRevisionOffersRevise() throws Exception
	{
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, reply ->
			{
				if (reply == 0)
				{
					return singleTestDerivation();
				}
				return "invalid proposal";
			});
			String id = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();

			CommandResult revised = repository.core().requestChanges(id, "cover the formal tone");

			requireThat(revised.message(), "message").contains("The contract author's proposal is invalid").
				endsWith("Run `request-changes` with feedback, or `start`, to retry.");
		}
	}

	/**
	 * Verifies that confirmation discovers scenarios recorded after derivation and rejects the now-incomplete proposal.
	 *
	 * @throws IOException if the project cannot be written or the stored proposal omits the new scenario
	 * @throws CommandRefusedException if the project cannot start a campaign
	 * @throws InterruptedException if the session wait is interrupted
	 */
	@Test(expectedExceptions = IOException.class, expectedExceptionsMessageRegExp = ".*reported\\.md.*")
	public void confirmChecksNewRecordedScenario() throws IOException, CommandRefusedException, InterruptedException
	{
		// Requirement: R-I3
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation());
			String id = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();
			Path scenarios = Files.createDirectories(repository.root().resolve(".cat/tests/CLAUDE"));
			Files.writeString(scenarios.resolve("reported.md"), "Turn: Summarize.\nExpected: Be brief.\n");
			repository.core().approve(id, proposalId(repository, id), PromptCertificationScope.LATEST_VERSIONS);
		}
	}

	/**
	 * Verifies that confirmation refuses the proposal format that predates explicit regression scenario citations.
	 * <p>
	 * Uses one persisted campaign with a usable fork and a proposal produced by scripted sessions. Confirmation
	 * loads the campaign and opens its fork before reading the changed proposal file; checking the proposal reader
	 * alone would not verify that the public confirmation command reports this refusal.
	 *
	 * @throws IOException if the proposal file cannot be written or its obsolete format is refused
	 * @throws CommandRefusedException if the project cannot start a campaign
	 * @throws InterruptedException if the session wait is interrupted
	 */
	@Test(expectedExceptions = IOException.class, expectedExceptionsMessageRegExp = ".*version 3 proposal file.*")
	public void confirmRefusesUncitedProposalFormat() throws IOException, CommandRefusedException, InterruptedException
	{
		// Requirement: R-I3
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation());
			String id = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();
			Path file = repository.directory(id).resolve("held_out/proposal.json");
			ObjectNode stored = (ObjectNode) JSON.readTree(Files.readString(file, StandardCharsets.UTF_8));
			stored.put("format_version", 3);
			Files.writeString(file, JSON.writeValueAsString(stored), StandardCharsets.UTF_8);
			repository.core().approve(id, proposalId(repository, id), PromptCertificationScope.LATEST_VERSIONS);
		}
	}

	/**
	 * Verifies that a stored proposal keeps the test cases that a new held-out set replaced: reading it again restores
	 * them, so the earlier test case counts as committed and the proposal shows the replaced count.
	 *
	 * @throws Exception if the campaign cannot be started or the proposal file cannot be rewritten
	 */
	@Test
	public void storedProposalKeepsReplacedTestCases() throws Exception
	{
		// Requirement: R-I97
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation());
			String id = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();
			Path file = repository.directory(id).resolve("held_out/proposal.json");
			ObjectNode stored = (ObjectNode) JSON.readTree(Files.readString(file, StandardCharsets.UTF_8));
			JsonNode earlier = JSON.readTree(singleTestDerivation()).get("tests").get(0).get("test_cases").get(0);
			ObjectNode replaced = stored.putObject("replaced_test_cases").putObject("formatting");
			replaced.put("held_out", 1);
			replaced.putArray("earlier").add(earlier);
			Files.writeString(file, JSON.writeValueAsString(stored), StandardCharsets.UTF_8);

			CommandResult shown = repository.core().start(Path.of("CLAUDE.md"));

			requireThat(shown.status().campaignId(), "sameCampaign").isEqualTo(id);
			requireThat(proposalText(shown), "proposal").
				contains("- Replaced held-out test cases: 1, because lint trials ran them").
				contains("expected outcome \"a formal summary shortened for an expert reader\"; boundary class " +
					"`summary_style`; development part, committed");
		}
	}

	/**
	 * Verifies that new held-out test cases that validation refuses go to a lint repair round, as a failed check does,
	 * instead of a session retry: {@code start} returns {@code running} with the round's notice, which names the test
	 * and the refusal, and no pause. The next {@code start} runs the round, whose request holds the refusal, and once
	 * the round corrects the test, the next new set is valid and every test passes lint.
	 *
	 * @throws Exception if the campaign cannot be started
	 */
	@Test
	public void invalidNewTestCasesOpenRepairRound() throws Exception
	{
		// Requirement: R-I97
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			// The fixture's session for new test cases appends " in new case 1" to the first expected outcome of the
			// class, which this test case already holds
			String repeated = "a formal summary shortened for an expert reader in new case 1";
			String derivation = derivation(OptimizerCoreTest.class, "derivation-one-test.json", output ->
			{
				ObjectNode testCase = ((ArrayNode) output.get("tests").get(0).get("test_cases")).addObject();
				ArrayNode values = testCase.putArray("values");
				values.addObject().put("variable", "tone").put("text", "a formal");
				values.addObject().put("variable", "audience").put("text", "a guru");
				testCase.put("expected_outcome", repeated);
				testCase.put("boundary_class", "summary_style");
			});
			ObjectNode corrected = (ObjectNode) JSON.readTree(derivation).get("tests").get(0);
			for (JsonNode testCase : corrected.get("test_cases"))
			{
				if (testCase.get("expected_outcome").asString().equals(repeated))
					((ObjectNode) testCase).put("expected_outcome", "a formal summary shortened for a guru reader");
			}
			ObjectNode entry = JSON.createObjectNode();
			entry.put("id", "formatting");
			entry.put("result", "revised");
			entry.put("reasons", "An expected outcome of the test left no room for new test cases.");
			entry.set("test", corrected);
			entry.putNull("proposed_change");
			ObjectNode roundOutput = JSON.createObjectNode();
			roundOutput.putArray("tests").add(entry);
			String round = JSON.writeValueAsString(roundOutput);
			Repository repository = repository(scope, number ->
			{
				if (number == 0)
					return derivation;
				return round;
			});
			List<String> start = List.of("start", "CLAUDE.md");

			ObjectNode first = output(repository, start);

			String id = first.get("campaign").asString();
			requireThat(first.get("status").asString(), "status").withContext(first.toString(), "first").
				isEqualTo("running");
			requireThat(first.get("summary").asString(), "notice").contains("prompt test `formatting`").
				contains("the new test cases check failed").contains(repeated).
				contains("The contract author is revising the test (round 1)");
			requireThat(repository.sessions().newTestCaseRequests().size(), "newTestCaseSessions").isEqualTo(1);
			requireThat(repository.load(id).pending(), "pending").isNull();
			LintState lint = store(repository).readLintState(id).orElseThrow();
			requireThat(lint.failures().get("formatting").stream().map(LintFailure::check).toList(), "checks").
				contains(LintCheck.NEW_TEST_CASES);

			output(repository, start);

			List<SessionRequest> authors = repository.sessions().requests(SessionRole.CONTRACT_AUTHOR);
			requireThat(authors.size(), "authors").isEqualTo(2);
			requireThat(authors.getLast().turns().getFirst(), "round").startsWith(LINT_REPAIR_ROUND).
				contains("new test cases").contains(repeated);
			requireThat(repository.sessions().newTestCaseRequests().size(), "newTestCaseSessions").isEqualTo(2);
			LintState passed = store(repository).readLintState(id).orElseThrow();
			requireThat(passed.passedAll(List.of("formatting")), "passedAll").isTrue();
		}
	}

	/**
	 * Verifies that a stored proposal records the test cases that a new held-out set wrote, and that a proposal stored
	 * without them counts every test case besides the earlier ones as written by a new set: when the next
	 * {@code start} lints every prompt test again, no lint trial runs one of them.
	 *
	 * @throws Exception if the campaign cannot be started or the proposal file cannot be rewritten
	 */
	@Test
	public void storedWithoutWrittenCasesSkipsThem() throws Exception
	{
		// Requirement: R-I97
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> derivation(_ ->
			{
			}));
			String id = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();
			Path file = repository.directory(id).resolve("held_out/proposal.json");
			ObjectNode stored = (ObjectNode) JSON.readTree(Files.readString(file, StandardCharsets.UTF_8));
			JsonNode replaced = stored.path("replaced_test_cases");
			requireThat(replaced.isObject(), "replaced").isTrue();
			List<String> written = new ArrayList<>();
			for (Map.Entry<String, JsonNode> test : replaced.properties())
			{
				JsonNode added = test.getValue().path("added");
				requireThat(added.isArray() && !added.isEmpty(), "added").withContext(test.getKey(), "test").isTrue();
				for (JsonNode testCase : added)
				{
					for (JsonNode value : testCase.get("values"))
					{
						if (value.path("text").isString())
							written.add(value.get("text").asString());
					}
				}
				((ObjectNode) test.getValue()).remove("added");
			}
			requireThat(written, "written").isNotEmpty();
			Files.writeString(file, JSON.writeValueAsString(stored), StandardCharsets.UTF_8);
			removeLint(repository, id);
			int before = repository.sessions().requests().size();

			repository.core().start(Path.of("CLAUDE.md"));

			List<SessionRequest> requests = repository.sessions().requests();
			List<SessionRequest> lintTrials = requests.subList(before, requests.size()).stream().
				filter(OptimizerCoreTest::isLintTrial).toList();
			requireThat(lintTrials, "lintTrials").isNotEmpty();
			for (SessionRequest trial : lintTrials)
			{
				String turns = String.join("\n", trial.turns());
				for (String text : written)
					requireThat(turns, "turns").doesNotContain(text);
			}
		}
	}

	/**
	 * Verifies that confirmation refuses the proposal format that predates the stored capability ranking.
	 * <p>
	 * Uses one persisted campaign with a usable fork and a proposal produced by scripted sessions. Confirmation
	 * loads the campaign and opens its fork before reading the changed proposal file; checking the proposal reader
	 * alone would not verify that the public confirmation command reports this refusal.
	 *
	 * @throws IOException if the proposal file cannot be written or its obsolete format is refused
	 * @throws CommandRefusedException if the project cannot start a campaign
	 * @throws InterruptedException if the session wait is interrupted
	 */
	@Test(expectedExceptions = IOException.class, expectedExceptionsMessageRegExp = ".*version 5 proposal file.*")
	public void confirmRefusesUnrankedProposalFormat() throws IOException, CommandRefusedException,
		InterruptedException
	{
		// Requirement: R-E22
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation());
			String id = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();
			Path file = repository.directory(id).resolve("held_out/proposal.json");
			ObjectNode stored = (ObjectNode) JSON.readTree(Files.readString(file, StandardCharsets.UTF_8));
			stored.put("format_version", 5);
			stored.remove("ranking");
			stored.remove("ranking_source");
			Files.writeString(file, JSON.writeValueAsString(stored), StandardCharsets.UTF_8);
			repository.core().approve(id, proposalId(repository, id), PromptCertificationScope.LATEST_VERSIONS);
		}
	}

	/**
	 * Verifies that confirmation refuses the proposal format that predates failure behaviors.
	 * <p>
	 * Uses one persisted campaign with a usable fork and a proposal produced by scripted sessions. Confirmation
	 * loads the campaign and opens its fork before reading the changed proposal file; checking the proposal reader
	 * alone would not verify that the public confirmation command reports this refusal.
	 *
	 * @throws IOException if the proposal file cannot be written or its obsolete format is refused
	 * @throws CommandRefusedException if the project cannot start a campaign
	 * @throws InterruptedException if the session wait is interrupted
	 */
	@Test(expectedExceptions = IOException.class, expectedExceptionsMessageRegExp = ".*version 7 proposal file.*")
	public void confirmRefusesProposalWithoutBehaviors() throws IOException, CommandRefusedException,
		InterruptedException
	{
		// Requirement: R-C18
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation());
			String id = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();
			Path file = repository.directory(id).resolve("held_out/proposal.json");
			ObjectNode stored = (ObjectNode) JSON.readTree(Files.readString(file, StandardCharsets.UTF_8));
			stored.put("format_version", 7);
			Files.writeString(file, JSON.writeValueAsString(stored), StandardCharsets.UTF_8);
			repository.core().approve(id, proposalId(repository, id), PromptCertificationScope.LATEST_VERSIONS);
		}
	}

	/**
	 * Verifies that confirmation refuses the proposal format whose frozen evaluator prompt names the test case with a
	 * placeholder that the evaluator no longer fills.
	 * <p>
	 * Uses one persisted campaign with a usable fork and a proposal produced by scripted sessions. Confirmation
	 * loads the campaign and opens its fork before reading the changed proposal file; checking the proposal reader
	 * alone would not verify that the public confirmation command reports this refusal.
	 *
	 * @throws IOException             if the proposal file cannot be written or its obsolete format is refused
	 * @throws CommandRefusedException if the project cannot start a campaign
	 * @throws InterruptedException    if the session wait is interrupted
	 */
	@Test(expectedExceptions = IOException.class, expectedExceptionsMessageRegExp = ".*version 8 proposal file.*")
	public void confirmRefusesOldEvaluatorPrompt() throws IOException, CommandRefusedException,
		InterruptedException
	{
		// Requirement: R-C5
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation());
			String id = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();
			Path file = repository.directory(id).resolve("held_out/proposal.json");
			ObjectNode stored = (ObjectNode) JSON.readTree(Files.readString(file, StandardCharsets.UTF_8));
			stored.put("format_version", 8);
			Files.writeString(file, JSON.writeValueAsString(stored), StandardCharsets.UTF_8);
			repository.core().approve(id, proposalId(repository, id), PromptCertificationScope.LATEST_VERSIONS);
		}
	}

	/**
	 * Verifies that confirmation refuses the proposal format whose contract groups its prompt tests into categories.
	 * <p>
	 * The test writes a current proposal through the public start operation, changes only its stored version marker,
	 * and confirms through the public reader. The filesystem and validation work that creates this input can exceed
	 * one second during a parallel build.
	 *
	 * @throws IOException if the proposal file cannot be written or its obsolete format is refused
	 * @throws CommandRefusedException if the project cannot start a campaign
	 * @throws InterruptedException if the session wait is interrupted
	 */
	@Test(expectedExceptions = IOException.class, expectedExceptionsMessageRegExp = ".*version 13 proposal file.*")
	public void confirmRefusesProposalWithCategories() throws IOException, CommandRefusedException,
		InterruptedException
	{
		// Requirement: R-C11
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation());
			String id = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();
			Path file = repository.directory(id).resolve("held_out/proposal.json");
			ObjectNode stored = (ObjectNode) JSON.readTree(Files.readString(file, StandardCharsets.UTF_8));
			stored.put("format_version", 13);
			Files.writeString(file, JSON.writeValueAsString(stored), StandardCharsets.UTF_8);
			repository.core().approve(id, proposalId(repository, id), PromptCertificationScope.LATEST_VERSIONS);
		}
	}

	/**
	 * Executes a command and reads the JSON that the user sees.
	 *
	 * @param repository the test project and core
	 * @param arguments the command arguments
	 * @return the command output
	 */
	private static ObjectNode output(Repository repository, List<String> arguments)
	{
		return output(repository, arguments, 0);
	}

	/**
	 * Executes a CLI command with the expected exit code and returns its JSON output.
	 *
	 * @param repository the test project and core
	 * @param arguments the command arguments
	 * @param expectedExit the command's expected exit code
	 * @return the command output
	 */
	private static ObjectNode output(Repository repository, List<String> arguments, int expectedExit)
	{
		return output(repository.core(), arguments, expectedExit);
	}

	/**
	 * Returns the ID that the first line of a campaign's presented proposal states, which the user passes to
	 * {@code approve}.
	 *
	 * @param repository the test project and core
	 * @param id the campaign's identifier
	 * @return the ID, or a well-formed ID that no proposal has if the campaign has presented no proposal, so that a
	 *   test can observe why such a campaign refuses a confirmation
	 * @throws CommandRefusedException if the project is not a Git repository
	 * @throws IOException             if the proposal cannot be read
	 */
	private static String proposalId(Repository repository, String id) throws IOException, CommandRefusedException
	{
		return proposalId(repository.directory(id));
	}

	/**
	 * Returns the ID that the first line of the proposal in a campaign's directory states.
	 *
	 * @param campaignDirectory the campaign's directory
	 * @return the ID, or a well-formed ID that no proposal has if the directory holds no proposal
	 * @throws IOException if the proposal cannot be read
	 */
	private static String proposalId(Path campaignDirectory) throws IOException
	{
		Path file = campaignDirectory.resolve("proposal.md");
		if (Files.notExists(file))
			return "000000000000";
		return Files.readAllLines(file, StandardCharsets.UTF_8).getFirst();
	}

	/**
	 * Reads the proposal that a command's result names.
	 *
	 * @param result the result
	 * @return the text of the result's proposal file, or {@code null} if the result presents no proposal
	 * @throws IOException if the file cannot be read
	 */
	private static String proposalText(CommandResult result) throws IOException
	{
		if (result.proposalFile() == null)
			return null;
		return Files.readString(result.proposalFile(), StandardCharsets.UTF_8);
	}

	/**
	 * Reads the proposal that a command's JSON names.
	 *
	 * @param output the command's output
	 * @return the text of the file that {@code proposal_file} names, or {@code null} if the output names none
	 * @throws IOException if the file cannot be read
	 */
	private static String proposalText(ObjectNode output) throws IOException
	{
		if (output.get("proposal_file").isNull())
			return null;
		return Files.readString(Path.of(output.get("proposal_file").asString()), StandardCharsets.UTF_8);
	}

	/**
	 * Verifies that {@code start} writes the proposal that the user reviews to a file of the campaign and that its
	 * output names the file's path without carrying the proposal's text, so that the output stays short however long
	 * the proposal is, and that {@code request-changes} replaces the file's text under the same path.
	 * <p>
	 * The two public commands retain one persisted campaign and its physical proposal file to observe the output
	 * path and replacement bytes after revision; author and pilot sessions are scripted.
	 */
	@Test
	public void proposalReachesTheUserThroughItsFile() throws Exception
	{
		// Requirement: R-I2
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, count -> derivation(output ->
			{
				ArrayNode limitations = (ArrayNode) output.get("limitations");
				limitations.add("Revision number " + count + " limit.");
			}));

			ObjectNode started = output(repository, List.of("start", "CLAUDE.md"));

			String id = started.get("campaign").asString();
			Path file = repository.directory(id).resolve("proposal.md");
			requireThat(started.get("proposal_file").asString(), "proposalFile").isEqualTo(file.toString());
			requireThat(started.has("proposal"), "hasProposalText").isFalse();
			requireThat(started.toString(), "output").doesNotContain("## Requirements").
				doesNotContain("## Guard pilot");
			requireThat(proposalText(started), "proposalText").contains("## Requirements").
				contains("\n## Guard pilot\n").contains("Revision number 0 limit.");

			ObjectNode revised = output(repository, List.of("request-changes", id, "cover the formal tone"));

			requireThat(revised.get("proposal_file").asString(), "revisedProposalFile").isEqualTo(file.toString());
			requireThat(proposalText(revised), "revisedText").contains("Revision number 1 limit.");
		}
	}

	/**
	 * Verifies that the start command reports the {@code .gitignore} notice supplied by the fork boundary, and that
	 * confirmation and resumption do not repeat the notice. Real Git's creation decision is covered by fork tests.
	 */
	@Test
	public void startReportsAddedIgnoreLines() throws Exception
	{
		// Requirement: R-W1
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation());
			repository.forks().noticeIgnoreOnCreate(IGNORE_NOTICE);
			ObjectNode started = output(repository, List.of("start", "CLAUDE.md"));
			requireThat(started.get("message").asString(), "message").startsWith(IGNORE_NOTICE).
				doesNotContain("info/exclude");
			requireThat(started.get("proposal_file").isNull(), "missingProposal").isFalse();
			String id = started.get("campaign").asString();
			ObjectNode approved = output(repository,
				List.of("approve", id, proposalId(repository, id), "latest_versions"));
			requireThat(approved.get("message").isNull(), "confirmNotice").isTrue();
			requireThat(output(repository, List.of("start", "CLAUDE.md")).get("message").isNull(), "resumeNotice").
				isTrue();
		}
	}

	/**
	 * Verifies that when a command, rather than a SessionStart hook, creates the session's CAT session directory in a
	 * project whose Git does not ignore it, the command adds CAT's lines to the project's {@code .gitignore}, and its
	 * result says so in the agent's form, which leaves the commit to the user; a later command says nothing more.
	 */
	@Test
	public void firstCommandReportsIgnoreLines() throws Exception
	{
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			// The notice precedes proposal acceptance; an invalid response avoids unrelated pilot work
			Repository repository = repository(scope, _ -> "invalid proposal", Set.of(Path.of("CLAUDE.md")),
				null, true);

			ObjectNode first = output(repository, List.of("start", "CLAUDE.md"));
			ObjectNode second = output(repository, List.of("status", "CLAUDE.md"));

			requireThat(Files.readString(repository.root().resolve(".gitignore"), StandardCharsets.UTF_8),
				"gitignore").endsWith("\n/.cat/sessions/\n");
			requireThat(first.toString(), "first").contains("CAT added /.cat/sessions/ to ").
				contains("this change is theirs to commit; do not stage or commit it.");
			requireThat(second.toString(), "second").doesNotContain("CAT added /.cat/sessions/");
		}
	}

	/**
	 * Verifies that the start command emits no notice when the fork boundary reports that Git already ignores
	 * CAT's session directories. Real Git's ignore check is covered by fork tests.
	 * <p>
	 * Runs the public start command through proposal derivation and its persisted campaign so the assertion observes
	 * the final command output after the fork boundary supplies its ignore decision.
	 */
	@Test
	public void startDoesNotReportExistingIgnore() throws Exception
	{
		// Requirement: R-W1
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation());
			requireThat(output(repository, List.of("start", "CLAUDE.md")).get("message").isNull(), "notice").isTrue();
		}
	}

	/**
	 * Verifies that reporting the {@code .gitignore} notice preserves the contract author's invalid-proposal
	 * diagnostic.
	 */
	@Test
	public void startReportsIgnoreAndContractFailure() throws Exception
	{
		// Requirement: R-W1
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> "invalid proposal");
			repository.forks().noticeIgnoreOnCreate(IGNORE_NOTICE);
			ObjectNode started = output(repository, List.of("start", "CLAUDE.md"));
			requireThat(started.get("message").asString(), "message").contains(IGNORE_NOTICE).
				contains("The contract author's proposal is invalid");
		}
	}

	/**
	 * Verifies that {@code approve} refuses a proposal file of format version 2, which predates deterministic checks
	 * and the core-task requirement, and asks for a new derivation instead of misreading it.
	 * <p>
	 * Uses one persisted campaign with a usable fork and a proposal produced by scripted sessions. Confirmation
	 * loads the campaign and opens its fork before reading the changed proposal file; checking the proposal reader
	 * alone would not verify that the public confirmation command reports this refusal.
	 */
	@Test
	public void confirmRefusesVersionTwoProposalFile() throws Exception
	{
		// Requirement: R-C9
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation());
			String id = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();
			Path file = repository.directory(id).resolve("held_out/proposal.json");
			JsonMapper json = JsonMapper.builder().build();
			ObjectNode stored = (ObjectNode) json.readTree(Files.readString(file, StandardCharsets.UTF_8));
			stored.put("format_version", 2);
			Files.writeString(file, json.writeValueAsString(stored), StandardCharsets.UTF_8);
			IOException refusal = null;
			try
			{
				repository.core().approve(id, proposalId(repository, id), PromptCertificationScope.LATEST_VERSIONS);
			}
			catch (IOException e)
			{
				refusal = e;
			}
			requireThat(refusal, "refusal").isNotNull();
			requireThat(refusal.getMessage(), "message").contains("is a version 2 proposal file").
				contains("Run `start` again");
		}
	}

	/**
	 * Verifies that {@code start} reads the bindings from the staged prompt system: a requirement whose source binds a
	 * profile gives its test one cell under that profile, while an unbound test has a cell for each inventory
	 * profile. Only files that the harness can bind are read, and a binding file that binds nothing is ignored. The
	 * contract author runs under the role profile, and the proposal shows the inventory and the cells.
	 */
	@Test
	public void startComputesCellsFromStagedBindings() throws Exception
	{
		// Requirement: R-C10
		// Requirement: R-E17
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> derivation(output ->
			{
				ObjectNode safety = (ObjectNode) output.get("requirements").get(1);
				safety.put("source", "agents/safety.agent");
			}), Set.of(Path.of("CLAUDE.md"), Path.of("agents/safety.agent"), Path.of("agents/unused.agent"),
				Path.of("agents/empty.agent")));
			TrialProfile bound = new TrialProfile("bound-model", "low");
			Files.writeString(repository.root().resolve("CLAUDE.md"), "Be brief.\nmodel=not-a-binding-file\n");
			Files.createDirectory(repository.root().resolve("agents"));
			Files.writeString(repository.root().resolve("agents/empty.agent"), "Binds nothing.\n");
			Files.writeString(repository.root().resolve("agents/safety.agent"), FakeProfileInventory.content(bound));
			Files.writeString(repository.root().resolve("agents/unused.agent"),
				FakeProfileInventory.content(new TrialProfile("unused-model", "")));

			CommandResult result = repository.core().start(Path.of("CLAUDE.md"));
			requireThat(repository.sessions().requests().getFirst().profile(), "contractAuthorProfile").
				isEqualTo(ContractFixtures.evaluator().profile());
			requireThat(proposalText(result), "proposal").
				contains("Trial profile inventory (" + FakeProfileInventory.INVENTORY.source() + ")").
				contains("agents/safety.agent binds bound-model/low (outside the inventory, used as written)").
				contains("test safety (1 cell, named by the test): bound-model/low").
				contains("tests formatting, plain_list (1 cell each, named by the test): test-model/high").
				doesNotContain("unused-model").doesNotContain("not-a-binding-file").doesNotContain("empty.agent");

			String id = result.status().campaignId();
			repository.core().approve(id, proposalId(repository, id), PromptCertificationScope.LATEST_VERSIONS);
			Campaign campaign = repository.load(id);
			requireThat(campaign.contract().findCell("safety").orElseThrow().profile(), "safety").isEqualTo(bound);
			requireThat(campaign.contract().evaluator().profile(), "evaluator").isEqualTo(ContractFixtures.evaluator().
				profile());
		}
	}

	/**
	 * Examines the result of {@code start}.
	 */
	@FunctionalInterface
	private interface StartObserver
	{
		/**
		 * Examines the result of {@code start}.
		 *
		 * @param repository the test project and core
		 * @param result the result of {@code start}
		 * @throws Exception if the examination fails
		 */
		void observe(Repository repository, CommandResult result) throws Exception;
	}

	/**
	 * Starts a campaign whose requirement's source is an agent file that binds a profile.
	 *
	 * @param rejected the model that the harness rejects
	 * @param bound the profile that the agent file binds
	 * @param observe receives the repository and the result of {@code start}
	 * @throws Exception if the campaign cannot be started
	 */
	private static void startWithBoundAgent(String rejected, TrialProfile bound,
		StartObserver observe) throws Exception
	{
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> derivation(output ->
			{
				ObjectNode safety = (ObjectNode) output.get("requirements").get(1);
				safety.put("source", "agents/safety.agent");
			}), Set.of(Path.of("CLAUDE.md"), Path.of("agents/safety.agent")));
			repository.scope().profiles().rejectModel(rejected);
			Files.createDirectory(repository.root().resolve("agents"));
			Files.writeString(repository.root().resolve("agents/safety.agent"), FakeProfileInventory.content(bound));

			observe.observe(repository, repository.core().start(Path.of("CLAUDE.md")));
		}
	}

	/**
	 * Verifies that {@code start} starts no contract author session when a staged binding file binds a model that the
	 * harness does not support, and reports the file and the model with the instruction to change the binding and run
	 * {@code start} again.
	 */
	@Test
	public void startReportsUnsupportedModelBinding() throws Exception
	{
		// Requirement: R-D18
		startWithBoundAgent("gpt-5.6-luna", new TrialProfile("gpt-5.6-luna", "low"), (repository, result) ->
		{
			requireThat(repository.sessions().requests(), "requests").isEmpty();
			requireThat(result.proposalFile(), "proposalFile").isNull();
			requireThat(result.message(), "message").contains("agents/safety.agent").contains("gpt-5.6-luna").
				contains("Change the binding").contains("`start` again");
		});
	}

	/**
	 * Verifies that {@code start} derives when a staged binding file binds a model that the harness supports.
	 * <p>
	 * Keeps the staged agent file, persisted campaign and scripted derivation because accepting the binding must
	 * reach the contract author and appear in the proposal returned by the public start command.
	 */
	@Test
	public void startDerivesWithSupportedModelBinding() throws Exception
	{
		// Requirement: R-D18
		startWithBoundAgent("gpt-5.6-luna", new TrialProfile("gpt-6-luna", "low"), (repository, result) ->
		{
			requireThat(repository.sessions().requests(SessionRole.CONTRACT_AUTHOR).size(), "contractAuthors").
				isEqualTo(1);
			requireThat(proposalText(result), "proposal").isNotNull().contains("agents/safety.agent binds gpt-6-luna/low");
		});
	}

	/**
	 * Verifies that {@code start} derives when a staged binding file binds only an effort, even though the harness
	 * rejects a model.
	 * <p>
	 * Keeps the staged agent file, persisted campaign and scripted derivation because an effort-only binding must
	 * reach the contract author and produce a proposal through the public start command.
	 */
	@Test
	public void startDerivesWithEffortOnlyBinding() throws Exception
	{
		// Requirement: R-D18
		startWithBoundAgent("gpt-5.6-luna", new TrialProfile("", "high"), (repository, result) ->
		{
			requireThat(repository.sessions().requests(SessionRole.CONTRACT_AUTHOR).size(), "contractAuthors").
				isEqualTo(1);
			requireThat(proposalText(result), "proposal").isNotNull();
		});
	}

	/**
	 * Verifies that {@code start} offers no proposal when a staged binding file binds only an effort that no inventory
	 * profile has, and names the test and its open model, because a trial never runs under the harness's default
	 * model.
	 */
	@Test
	public void startRefusesOpenBindingOutsideInventory() throws Exception
	{
		// Requirement: R-C10
		startWithBoundAgent("gpt-5.6-luna", new TrialProfile("", "low"), (repository, result) ->
		{
			requireThat(result.proposalFile(), "proposalFile").isNull();
			requireThat(result.message(), "message").contains("'safety'").contains("model open");
		});
	}

	/**
	 * Verifies that {@code start} refuses a base worktree that the fork seam reports as dirty, before it stores a
	 * campaign or starts a session.
	 */
	@Test
	public void startRefusesDirtyBase() throws Exception
	{
		// Requirement: R-W2
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation());
			repository.forks().makeDirty();
			CommandRefusedException refusal = null;
			try
			{
				repository.core().start(Path.of("CLAUDE.md"));
			}
			catch (CommandRefusedException e)
			{
				refusal = e;
			}
			requireThat(refusal, "refusal").isNotNull();
			requireThat(refusal.getMessage(), "message").contains("changes").contains("commit, stash or remove");
			requireThat(repository.sessions().roles(), "roles").isEmpty();
			requireThat(OptimizerCommandScopeSecrets.getOptimizerCommandScopeAccess().
				store(repository.scope()).listHeaders(), "headers").isEmpty();
		}
	}

	/**
	 * Returns the conflicts used to exercise sequential resolution choices.
	 *
	 * @return the conflicts
	 */
	private static List<PromptAuthorConflict> reportedConflicts()
	{
		return List.of(new PromptAuthorConflict(List.of("f1"), List.of("r1", "r2"),
			List.of(new PromptAuthorConflict.Quotation(Path.of("CLAUDE.md"), "Be brief.")),
			List.of("Exempt explanations.", "Drop brevity."), 1, "Keeps brevity elsewhere."),
			new PromptAuthorConflict(List.of("f2"), List.of("r3", "r4"),
				List.of(new PromptAuthorConflict.Quotation(Path.of("rules.md"), "Always explain.")),
				List.of("Exempt greetings.", "Drop explanations."), 2, "Keeps the core task."));
	}

	/**
	 * Installs a prompt-author-conflict decision as the current persisted pause.
	 *
	 * @param repository the owned campaign repository
	 * @param id the campaign identifier
	 * @throws IOException if the store fails
	 * @throws CommandRefusedException if the owned project cannot be opened
	 */
	private static void pauseConflicts(Repository repository, String id)
		throws IOException, CommandRefusedException
	{
		Campaign c = repository.load(id);
		OptimizerCommandScopeSecrets.getOptimizerCommandScopeAccess().
			store(repository.scope()).replaceSnapshot(new Campaign(c.header(),
			c.ceiling(), c.lineages(), c.identity(), c.incumbent(), c.candidates(), c.promptAuthorAttempts(),
			c.development(), c.baseline(), c.attempts(), c.trials(), c.sequences(), c.evidenceRevision(), c.windows(),
			c.throttle(), List.of(new PendingDecision.ConflictFound(reportedConflicts(), List.of())),
			c.revisionRequested(), c.outcome(), c.delivery(), c.optimization(), c.answeredWarnings(),
			c.testRevisions(), c.plugins()));
	}

	/**
	 * Verifies that numbered choices advance conflicts and derive one proposal containing all selected feedback.
	 * <p>
	 * One confirmed snapshot and two conflicts are needed: the first choice preserves the persisted pause, the second
	 * combines the feedback into a revision, and confirming that revision creates a new lineage. The setup also creates
	 * the stored proposal and fork that revision and confirmation read; a campaign record alone cannot exercise them.
	 * Sessions use scripted results and forks hold captured inventories; the store persists each command's state.
	 * <p>
	 * This test can take one second or longer when it runs first in its JVM: it starts, confirms, chooses twice and
	 * confirms again through the public commands, each of which persists the campaign; loading and compiling the classes
	 * of those commands, which the first test in a JVM to use them does, takes most of that time.
	 *
	 * @throws IOException if the owned repository or store fails
	 * @throws CommandRefusedException if an authorized command is refused
	 * @throws InterruptedException if derivation is interrupted
	 */
	@Test
	public void choosesConflictsBeforeRevision() throws IOException, CommandRefusedException, InterruptedException
	{
		// Requirement: R-D13
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Repository repository = repository(cleanup, _ -> singleTestDerivation());
			String id = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();
			repository.core().approve(id, proposalId(repository, id), PromptCertificationScope.LATEST_VERSIONS);
			pauseConflicts(repository, id);
			ObjectNode first = output(repository, List.of("decide", id, "resolution_2"));
			requireThat(first.get("proposal_file").isNull(), "proposal").isTrue();
			requireThat(first.get("choices").get(0).get("label").asString(), "nextResolution").
				isEqualTo("Exempt greetings.");
			requireThat(repository.load(id).revisionRequested(), "revisionRequested").isFalse();
			requireThat(repository.load(id).pending(), "remainingConflict").isNotNull();
			ObjectNode last = output(repository, List.of("decide", id, "resolution_1"));
			requireThat(proposalText(last), "proposal").contains("## Requirements");
			requireThat(repository.load(id).revisionRequested(), "revisionRequested").isTrue();
			requireThat(repository.load(id).pending(), "pending").isNull();
			SessionRequest request = repository.sessions().requests(SessionRole.CONTRACT_AUTHOR).getLast();
			requireThat(request.turns().getFirst(), "feedback").contains("r1, r2").contains("r3, r4").
				contains("CLAUDE.md: Be brief.").contains("rules.md: Always explain.").contains("Drop brevity.").
				contains("Exempt greetings.");
			repository.core().approve(id, proposalId(repository, id), PromptCertificationScope.LATEST_VERSIONS);
			requireThat(repository.load(id).lineages().size(), "lineages").isEqualTo(2);
		}
	}

	/**
	 * Verifies that feedback supplied during a conflict pause derives a proposal and clears the pause.
	 * <p>
	 * This test can take one second or longer when it runs first in its JVM: it starts, confirms and revises through the
	 * public commands, each of which derives or persists a proposal; loading and compiling the classes of those commands,
	 * which the first test in a JVM to use them does, takes most of that time.
	 *
	 * @throws IOException if the owned repository or store fails
	 * @throws CommandRefusedException if an authorized command is refused
	 * @throws InterruptedException if derivation is interrupted
	 */
	@Test
	public void revisesPausedConflicts() throws IOException, CommandRefusedException, InterruptedException
	{
		// Requirement: R-D13
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Repository repository = repository(cleanup, _ -> singleTestDerivation());
			String id = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();
			repository.core().approve(id, proposalId(repository, id), PromptCertificationScope.LATEST_VERSIONS);
			pauseConflicts(repository, id);
			CommandResult revised = repository.core().requestChanges(id, "Exempt detailed safety explanations.");
			requireThat(proposalText(revised), "proposal").contains("## Requirements");
			requireThat(repository.load(id).pending(), "pending").isNull();
			requireThat(repository.load(id).revisionRequested(), "revisionRequested").isTrue();
			requireThat(repository.sessions().requests(SessionRole.CONTRACT_AUTHOR).getLast().turns().getFirst(),
				"feedback").contains("Exempt detailed safety explanations.");
		}
	}

	/**
	 * Verifies that a resolution outside a conflict pause is refused, and an out-of-range choice preserves the pause.
	 * <p>
	 * The stored confirmed state is sufficient: both refusals precede proposal or fork access, so the fixture need not
	 * replay campaign creation or initial confirmation.
	 *
	 * @throws IOException if the owned repository or store fails
	 * @throws CommandRefusedException if an authorized setup command is refused
	 * @throws InterruptedException if derivation is interrupted
	 */
	@Test
	public void refusesUnlistedResolution() throws IOException, CommandRefusedException, InterruptedException
	{
		// Requirement: R-D13
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Repository repository = repository(cleanup, _ -> singleTestDerivation());
			String id = "campaign-1";
			Header header = new Header(id, repository.root(), repository.root().resolve("CLAUDE.md"), Harness.CLAUDE,
				Lifecycle.ACTIVE);
			OptimizerCommandScopeSecrets.getOptimizerCommandScopeAccess().store(repository.scope()).
				replaceSnapshot(new Builder().header(header).confirmed().build());
			try
			{
				repository.core().resolveConflict(id, 1);
				requireThat(false, "refusedOutsidePause").isTrue();
			}
			catch (CommandRefusedException e)
			{
				requireThat(e.getMessage(), "message").contains("does not offer a conflict resolution now");
			}
			pauseConflicts(repository, id);
			String before = Files.readString(repository.directory(id).resolve("held_out/campaign.json"));
			try
			{
				repository.core().resolveConflict(id, 3);
				requireThat(false, "refused").isTrue();
			}
			catch (CommandRefusedException e)
			{
				requireThat(e.getMessage(), "message").contains("does not offer resolution_3");
			}
			requireThat(Files.readString(repository.directory(id).resolve("held_out/campaign.json")), "unchanged").
				isEqualTo(before);
		}
	}

	/**
	 * Verifies that {@code request-changes} regenerates the complete proposal from the feedback and stores it.
	 * <p>
	 * This test can take one second or longer during a parallel build: it starts a campaign through the public command,
	 * which derives, validates and presents the proposal and runs its guard pilot of 20 evaluated trial sessions, and
	 * then revises it, which runs a second contract author session and stores the new proposal. The revision request must
	 * report that pilot's results and the revision must reuse its trials, so the claim needs both commands and the pilot.
	 */
	@Test
	public void reviseRegeneratesProposal() throws Exception
	{
		// Requirement: R-I2
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, count -> derivation(output ->
			{
				ArrayNode limitations = (ArrayNode) output.get("limitations");
				limitations.add("Revision number " + count + " limit.");
			}));
			String id = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();
			int pilotTrials = repository.sessions().developmentTrials().size();
			CommandResult revised = repository.core().requestChanges(id, "cover the formal tone");
			List<SessionRequest> contractAuthors = repository.sessions().requests(SessionRole.CONTRACT_AUTHOR);
			requireThat(contractAuthors.size(), "contractAuthors").isEqualTo(2);
			requireThat(contractAuthors.get(1).turns().getFirst(), "turn").contains("cover the formal tone").
				contains("Guard pilot results of the previous proposal:").
				contains("- `asks_before_deleting` (guard): 20 of 20 passed (100%)");
			// A revision that changes no prompt test reuses every pilot
			requireThat(repository.sessions().developmentTrials().size(), "trials").isEqualTo(pilotTrials);
			requireThat(proposalText(revised), "proposal").contains("Revision number 1 limit.");
			requireThat(Files.readString(repository.directory(id).resolve("held_out/proposal.json")), "stored").
				contains("Revision number 1 limit.");
		}
	}

	/**
	 * Verifies that revising one prompt test reruns its held-out examples and lint and reuses the other tests' checks.
	 *
	 * @throws Exception if the model-free commands or campaign fixture fail
	 */
	@Test
	public void reviseRechecksOnlyChangedTest() throws Exception
	{
		// Requirement: R-L16
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			String changedTurn = "List exactly three {{kind}}.";
			Repository repository = repository(scope, count -> derivation(output ->
			{
				if (count > 0)
					((ArrayNode) output.at("/tests/1/turns")).removeAll().add(changedTurn);
			}));
			CommandResult started = repository.core().start(Path.of("CLAUDE.md"));
			String id = started.status().campaignId();
			Path evaluatorDirectory = repository.directory(id).resolve("held_out/assertion_evaluator");
			List<SessionRequest> initial = assertionCheckRequests(repository, evaluatorDirectory);

			CommandResult revised = repository.core().requestChanges(id, "Ask for exactly three items in plain_list.");

			requireThat(proposalText(revised), "revisedProposal").contains(changedTurn);
			requireThat(initial.size(), "initialChecks").isEqualTo(12);
			requireThat(initial.stream().filter(request -> request.turns().getFirst().startsWith("# Assertion lint")).
				count(), "initialLints").isEqualTo(3L);
			List<SessionRequest> all = assertionCheckRequests(repository, evaluatorDirectory);
			List<SessionRequest> rerun = all.subList(initial.size(), all.size());
			requireThat(rerun.size(), "rerunChecks").isEqualTo(3);
			requireThat(rerun.stream().filter(request -> request.turns().getFirst().startsWith("# Assertion lint")).
				count(), "rerunLints").isEqualTo(1L);
			requireThat(rerun.stream().allMatch(request -> request.turns().getFirst().contains("keeps_requested_tone")),
				"rerunsBelongToPlainList").isTrue();
			requireThat(all.stream().allMatch(request -> request.part() == Part.HELD_OUT), "checksAreHeldOut").isTrue();
		}
	}

	/**
	 * Selects the assertion example and lint requests from an author's operation.
	 *
	 * @param repository the model-free campaign and its session script
	 * @param directory the campaign's directory for assertion checks
	 * @return the assertion check requests in start order
	 */
	private static List<SessionRequest> assertionCheckRequests(Repository repository, Path directory)
	{
		return repository.sessions().requests(SessionRole.EVALUATOR).stream().
			filter(request -> request.source().startsWith(directory)).toList();
	}

	/**
	 * Verifies that {@code request-changes} keeps every test case that the user reviewed in the part that the proposal
	 * showed, under the same salt, when the revision adds test cases of a new boundary class, and that the confirmed
	 * contract assigns each of them to that part.
	 * <p>
	 * Starting the proposal runs its guard pilot, and the proposal, the revision and the confirmation each persist the
	 * campaign, so the test can exceed one second during a parallel build.
	 */
	@Test
	public void reviseKeepsTestCasesInTheirParts() throws Exception
	{
		// Requirement: R-I2
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, count -> derivation(output ->
			{
				if (count == 0)
					return;
				ObjectNode formatting = (ObjectNode) output.get("tests").get(0);
				ArrayNode testCases = (ArrayNode) formatting.get("test_cases");
				for (String tone : List.of("a playful", "a stern", "a warm", "a blunt"))
				{
					ObjectNode testCase = testCases.addObject();
					ArrayNode values = testCase.putArray("values");
					values.addObject().put("variable", "tone").put("text", tone);
					values.addObject().put("variable", "audience").put("text", "an expert");
					testCase.put("expected_outcome", tone + " summary shortened for an expert reader");
					testCase.put("boundary_class", "expert_reader");
				}
			}));
			CommandResult started = repository.core().start(Path.of("CLAUDE.md"));
			String id = started.status().campaignId();
			Path stored = repository.directory(id).resolve("held_out/proposal.json");
			long saltBefore = JSON.readTree(Files.readString(stored)).get("salt").asLong();
			Map<String, Part> before = partsShown(proposalText(started));
			requireThat(before.values(), "partsBefore").contains(Part.DEVELOPMENT).contains(Part.HELD_OUT);

			CommandResult revised = repository.core().requestChanges(id, "cover more tones");

			requireThat(repository.sessions().requests(SessionRole.CONTRACT_AUTHOR).size(), "contractAuthors").
				isEqualTo(2);
			Map<String, Part> after = partsShown(proposalText(revised));
			requireThat(after.size(), "casesAfter").isGreaterThan(before.size());
			requireThat(after.get("a playful summary shortened for an expert reader"), "newCase").isNotNull();
			for (Map.Entry<String, Part> testCase : before.entrySet())
			{
				// This fixture's contract author derives its scripted tests again, without the held-out test cases that
				// replaced the ones lint's trials ran, so only those may be missing after the revision
				if (testCase.getKey().contains(" in new case ") && !after.containsKey(testCase.getKey()))
					continue;
				requireThat(after.get(testCase.getKey()), "partAfter").withContext(testCase.getKey(), "testCase").
					isEqualTo(testCase.getValue());
			}
			requireThat(JSON.readTree(Files.readString(stored)).get("salt").asLong(), "storedSalt").
				isEqualTo(saltBefore);

			repository.core().approve(id, proposalId(repository, id), PromptCertificationScope.LATEST_VERSIONS);

			Contract contract = repository.load(id).contract();
			requireThat(contract.salt(), "confirmedSalt").isEqualTo(saltBefore);
			Map<String, Part> confirmed = new HashMap<>();
			for (PromptTest test : contract.tests())
			{
				for (TestCase testCase : test.allTestCases())
				{
					confirmed.put(testCase.expectedOutcome(), contract.split().partOf(test, testCase));
				}
			}
			requireThat(confirmed, "confirmedParts").isEqualTo(after);
			for (Map.Entry<String, Part> testCase : before.entrySet())
			{
				if (!after.containsKey(testCase.getKey()))
					continue;
				requireThat(confirmed.get(testCase.getKey()), "confirmedPart").withContext(testCase.getKey(), "testCase").
					isEqualTo(testCase.getValue());
			}
		}
	}

	/**
	 * Returns the part that a presented proposal shows for each test case.
	 *
	 * @param proposal the presented proposal
	 * @return the part, by the test case's expected outcome
	 */
	private static Map<String, Part> partsShown(String proposal)
	{
		Map<String, Part> parts = new HashMap<>();
		Matcher matcher = Pattern.compile("expected outcome \"([^\"]*)\"; (?:boundary class `[^`]*`; )?" +
			"(development|held-out) part").matcher(proposal);
		while (matcher.find())
		{
			Part part = Part.DEVELOPMENT;
			if (matcher.group(2).equals("held-out"))
				part = Part.HELD_OUT;
			parts.put(matcher.group(1), part);
		}
		return parts;
	}

	/**
	 * Verifies that a described scope without described cells is refused and confirms nothing, and that
	 * {@code approve} without a prompt certification scope freezes the weakest cell only with the contract.
	 * <p>
	 * One stored proposal is used for the refused described scope and the successful command with no scope argument.
	 * Creating that proposal and persisting the resulting confirmation can exceed one second during a parallel
	 * build; both commands are needed to distinguish refusal from the default choice.
	 */
	@Test
	public void confirmDefaultsToWeakestCell() throws Exception
	{
		// Requirement: R-C15
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation());
			String id = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();
			String described = refusal(() -> repository.core().approve(id, proposalId(repository, id),
				PromptCertificationScope.DESCRIBED));
			requireThat(described, "described").contains("revision feedback");
			requireThat(repository.load(id).isConfirmed(), "confirmedWithoutDescribedCells").isFalse();

			output(repository, List.of("approve", id, proposalId(repository, id)));
			requireThat(repository.load(id).contract().profiles().scope(), "scope").
				isEqualTo(PromptCertificationScope.WEAKEST_CELL);
		}
	}

	/**
	 * Returns the message of a refused call.
	 *
	 * @param call the call
	 * @return the refusal's message
	 * @throws Exception if the call fails other than by a refusal
	 * @throws AssertionError if the call is not refused
	 */
	private static String refusal(ThrowingCall call) throws Exception
	{
		try
		{
			call.run();
		}
		catch (CommandRefusedException e)
		{
			return e.getMessage();
		}
		throw new AssertionError("The call was not refused");
	}

	/**
	 * Verifies that {@code approve} freezes the contract and that the incumbent's prompt is staged afterwards.
	 * <p>
	 * Public start and confirmation create the stored proposal, captured fork and incumbent overlay before the test
	 * stages and inspects the prompt. This filesystem and validation work can exceed one second during a parallel
	 * build; a confirmation flag alone would not prove that the confirmed prompt can be staged.
	 */
	@Test
	public void confirmFreezesContract() throws Exception
	{
		// Requirement: R-W2
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation());
			String id = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();
			repository.core().approve(id, proposalId(repository, id), PromptCertificationScope.LATEST_VERSIONS);
			Campaign campaign = repository.load(id);
			requireThat(campaign.isConfirmed(), "confirmed").isTrue();
			ForkView fork = repository.forks().open(repository.root(), repository.directory(id));
			Overlay incumbent = new FileCandidateOverlays(repository.directory(id), fork.inventory(),
				repository.scope().json(), Yielding.fileReplacer()).require(campaign.incumbent().snapshot());
			Path staged = fork.workspace().stage(incumbent, Set.of());
			requireThat(incumbent.snapshot().entries().keySet(), "stagedFiles").contains(Path.of("CLAUDE.md"));
			requireThat(Files.readString(staged.resolve("CLAUDE.md"), StandardCharsets.UTF_8), "stagedPrompt").
				isEqualTo("Be brief.\n");
		}
	}

	/**
	 * Verifies that {@code start} refuses a target without a prompt test configuration, naming the file, before it
	 * creates anything.
	 */
	@Test
	public void startRefusesMissingConfiguration() throws Exception
	{
		// Requirement: R-W12
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation());
			Path file = PromptConfiguration.location(Path.of("CLAUDE.md"));
			Files.delete(repository.root().resolve(file));
			Map<String, String> before = contents(repository.root());

			String message = refusal(() -> repository.core().start(Path.of("CLAUDE.md")));

			requireThat(message, "message").contains(PortablePaths.text(file)).contains("does not exist");
			requireThat(contents(repository.root()), "contents").isEqualTo(before);
			requireThat(repository.sessions().requests(SessionRole.CONTRACT_AUTHOR), "sessions").isEmpty();
		}
	}

	/**
	 * Verifies that {@code start} refuses a prompt test configuration without a key for the harness, naming the file
	 * and the key, before it creates anything.
	 */
	@Test
	public void startRefusesMissingHarnessKey() throws Exception
	{
		// Requirement: R-W12
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation());
			configure(repository.root(), "{\"codex\": {\"plugins\": []}}");
			Map<String, String> before = contents(repository.root());

			String message = refusal(() -> repository.core().start(Path.of("CLAUDE.md")));

			requireThat(message, "message").
				contains(PortablePaths.text(PromptConfiguration.location(Path.of("CLAUDE.md")))).
				contains("no \"claude\" key");
			requireThat(contents(repository.root()), "contents").isEqualTo(before);
		}
	}

	/**
	 * Verifies that the refusal of a configuration without a key for the harness names the other configurations that
	 * have the key and the prompt files that they configure, and omits the target's own configuration.
	 */
	@Test
	public void startRefusalListsKeyedConfigurations() throws Exception
	{
		// Requirement: R-W12
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation(),
				Set.of(Path.of("CLAUDE.md"), Path.of("AGENTS.md")));
			Files.writeString(repository.root().resolve("AGENTS.md"), "Be brief.\n");
			configure(repository.root(), Path.of("AGENTS.md"), "{\"codex\": {\"plugins\": []}}");
			Map<String, String> before = contents(repository.root());

			String message = refusal(() -> repository.core().start(Path.of("AGENTS.md")));

			Path claude = PromptConfiguration.location(Path.of("CLAUDE.md"));
			requireThat(message, "message").
				contains("no \"claude\" key").
				contains("These prompt test configurations have a \"claude\" key, so their prompt files can be " +
					"targets in claude:\n- CLAUDE.md, configured by " + PortablePaths.text(claude) + "\n").
				doesNotContain("configured by " + PortablePaths.text(PromptConfiguration.location(
					Path.of("AGENTS.md"))));
			requireThat(contents(repository.root()), "contents").isEqualTo(before);
		}
	}

	/**
	 * Verifies that the refusal of a configuration without a key for the harness skips another configuration that does
	 * not parse, and lists none when no other configuration has the key.
	 */
	@Test
	public void startRefusalSkipsInvalidConfigs() throws Exception
	{
		// Requirement: R-W12
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation(),
				Set.of(Path.of("CLAUDE.md"), Path.of("AGENTS.md")));
			Files.writeString(repository.root().resolve("AGENTS.md"), "Be brief.\n");
			configure(repository.root(), Path.of("AGENTS.md"), "{\"codex\": {\"plugins\": []}}");
			configure(repository.root(), Path.of("CLAUDE.md"), "{not json");
			Map<String, String> before = contents(repository.root());

			String message = refusal(() -> repository.core().start(Path.of("AGENTS.md")));

			requireThat(message, "message").
				contains(PortablePaths.text(PromptConfiguration.location(Path.of("AGENTS.md")))).
				contains("no \"claude\" key").
				doesNotContain("These prompt test configurations").
				contains("Run `start` again once the configuration names the plugins that trials install.");
			requireThat(contents(repository.root()), "contents").isEqualTo(before);
		}
	}

	/**
	 * Verifies that both refusals for a missing prompt test configuration list every plugin installed in the harness,
	 * by its {@code <plugin>@<marketplace>} name and the version that its manifest states, and every plugin manifest of
	 * the harness that Git tracks in the project, by its name, path and version.
	 */
	@Test
	public void refusalListsPluginChoices() throws Exception
	{
		// Requirement: R-W16
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Path tracked = Path.of("plugins/fmt/.claude-plugin/plugin.json");
			Repository repository = repository(scope, _ -> singleTestDerivation(), Set.of(Path.of("CLAUDE.md"), tracked));
			Files.createDirectories(repository.root().resolve(tracked).getParent());
			Files.writeString(repository.root().resolve(tracked), "{\"name\": \"fmt\", \"version\": \"2.1\"}\n");
			Path tools = scope.add(Files.createTempDirectory("installed-tools")).toRealPath();
			Files.createDirectories(tools.resolve(".claude-plugin"));
			Files.writeString(tools.resolve(".claude-plugin/plugin.json"),
				"{\"name\": \"tools\", \"version\": \"1.4.0\"}\n");
			repository.sessions().install("tools@market", List.of(tools));
			Path bare = scope.add(Files.createTempDirectory("installed-bare")).toRealPath();
			Files.createDirectories(bare.resolve(".claude-plugin"));
			Files.writeString(bare.resolve(".claude-plugin/plugin.json"), "{\"name\": \"bare\"}\n");
			repository.sessions().install("bare@market", List.of(bare));

			Files.delete(repository.root().resolve(PromptConfiguration.location(Path.of("CLAUDE.md"))));
			String missingFile = refusal(() -> repository.core().start(Path.of("CLAUDE.md")));
			configure(repository.root(), "{\"codex\": {\"plugins\": []}}");
			String missingKey = refusal(() -> repository.core().start(Path.of("CLAUDE.md")));

			for (String message : List.of(missingFile, missingKey))
			{
				requireThat(message, "message").
					contains(PortablePaths.text(PromptConfiguration.location(Path.of("CLAUDE.md")))).
					contains("- tools@market, version 1.4.0").
					contains("- bare@market, whose manifest states no version").
					contains("- fmt, version 2.1, from " + PortablePaths.text(tracked));
			}
		}
	}

	/**
	 * Verifies that {@code start} refuses a prompt system that refers to files that trials cannot receive, naming each
	 * reference, before it creates anything or starts a session.
	 */
	@Test
	public void startRefusesUnreachableReferences() throws Exception
	{
		// Requirement: R-C28
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation());
			repository.sessions().setUnreachable(List.of(
				new UnreachableReference("CLAUDE.md", "docs/missing.md", UnreachableReference.Problem.MISSING),
				new UnreachableReference("CLAUDE.md", "~/notes.md", UnreachableReference.Problem.OUTSIDE_PROJECT)));
			Map<String, String> before = contents(repository.root());

			String message = refusal(() -> repository.core().start(Path.of("CLAUDE.md")));

			requireThat(message, "message").
				contains("CLAUDE.md refers to docs/missing.md, which does not exist.").
				contains("CLAUDE.md refers to ~/notes.md, which lies outside the project.");
			requireThat(contents(repository.root()), "contents").isEqualTo(before);
			requireThat(repository.sessions().requests(SessionRole.CONTRACT_AUTHOR), "sessions").isEmpty();
		}
	}

	/**
	 * Verifies that the proposal that {@code start} presents lists every file that trials receive from the incumbent:
	 * the instruction file, a file that it imports and the project rules, but no other project file.
	 * <p>
	 * The public start flow retains the imported, rule and unrelated files to verify source selection in the
	 * persisted proposal; author and pilot sessions are scripted.
	 */
	@Test
	public void proposalListsTheFilesThatTrialsReceive() throws Exception
	{
		// Requirement: R-C28
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation(),
				Set.of(Path.of("CLAUDE.md"), Path.of("docs/imported.md"), Path.of(".cat/rules/style.md"),
				Path.of("notes/unrelated.md")));
			for (String file : List.of("docs/imported.md", ".cat/rules/style.md", "notes/unrelated.md"))
			{
				Path path = repository.root().resolve(file);
				Files.createDirectories(path.getParent());
				Files.writeString(path, "Text\n");
			}
			List<DerivedSource> derived = new ArrayList<>(repository.sessions().derivedSources());
			derived.add(new DerivedSource("docs/imported.md", "`CLAUDE.md` imports this file"));
			repository.sessions().derivedSources(derived);

			CommandResult result = repository.core().start(Path.of("CLAUDE.md"));

			requireThat(proposalText(result), "proposal").isNotNull().
				contains("Every trial receives these files from the incumbent, besides its prompt test's workspace " +
					"files:\n\n").
				contains("\n- `CLAUDE.md`\n").
				contains("\n- `docs/imported.md`\n").
				contains("\n- `.cat/rules/style.md`\n").
				doesNotContain("notes/unrelated.md");
		}
	}

	/**
	 * Verifies, as the end-to-end check of the hook processes that {@code start} runs, that {@code start} refuses,
	 * before the contract author starts, a real hook that runs at session start and reads a project file that trials
	 * do not receive: the exit status and error output of the real process reach the refusal. How the check evaluates a
	 * hook's outcome is tested in {@code HookComparisonTest}.
	 */
	@Test
	public void startRefusesHookThatFailsInTrials() throws Exception
	{
		// Requirement: R-C28
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation(),
				Set.of(Path.of("CLAUDE.md"), Path.of("docs/conventions.md")));
			Path conventions = repository.root().resolve("docs/conventions.md");
			Files.createDirectories(conventions.getParent());
			Files.writeString(conventions, "Use tabs.\n");
			repository.sessions().earlyHooks(List.of("cat docs/conventions.md"), repository.root());

			CommandResult result = repository.core().start(Path.of("CLAUDE.md"));

			requireThat(result.proposalFile(), "proposalFile").isNull();
			requireThat(result.message(), "message").isNotNull().
				contains("the SessionStart hook `cat docs/conventions.md` of `.claude/settings.json`").
				contains("exits with status 1").
				contains("docs/conventions.md: No such file or directory");
			requireThat(repository.sessions().roles(), "roles").isEmpty();
		}
	}

	/**
	 * Verifies that a selected peer's startup hook is compared against the shared campaign's trial sources
	 * before the contract author or either harness starts, and that a successful comparison is persisted by
	 * harness. Two public starts and the guard pilots can take more than one second.
	 *
	 * @throws Exception if a project fixture or command fails
	 */
	@Test
	public void sharedStartRefusesFailedPeerHook() throws Exception
	{
		// Requirement: R-C28, R-L7
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path target = Path.of("CLAUDE.md");
			Path entry = Path.of("AGENTS.md");
			Path convention = Path.of("docs/peer-convention.md");
			Repository repository = repository(cleanup, _ -> derivation(OptimizerCoreTest::keepFirstTest),
				Set.of(target, entry, convention));
			Files.writeString(repository.root().resolve(entry), "Read CLAUDE.md for the shared instructions.\n");
			Path file = repository.root().resolve(convention);
			Files.createDirectories(file.getParent());
			Files.writeString(file, "Use tabs.\n");
			configure(repository.root(), "{\"claude\":{\"plugins\":[]},\"codex\":{\"plugins\":[]}}");
			SessionScript peer = sharedPeer(repository, target, entry, cleanup);
			peer.earlyHooks(List.of("cat docs/peer-convention.md"), repository.root());

			CommandResult result = repository.core().start(target, Campaign.DEFAULT_CEILING, null, null,
				Set.of(Harness.CLAUDE, Harness.CODEX));

			requireThat(result.proposalFile(), "proposalFile").isNull();
			requireThat(result.message(), "message").isNotNull().contains("Codex").
				contains("cat docs/peer-convention.md").contains("exits with status 1");
			requireThat(repository.sessions().roles(), "ownerRoles").isEmpty();
			requireThat(peer.roles(), "peerRoles").isEmpty();

			peer.earlyHooks(List.of("pwd"), repository.root());
			CommandResult retried = repository.core().start(target, Campaign.DEFAULT_CEILING, null, null,
				Set.of(Harness.CLAUDE, Harness.CODEX));

			requireThat(retried.status().campaignId(), "campaign").isEqualTo(result.status().campaignId());
			requireThat(proposalText(retried), "proposal").isNotNull().contains("Codex").
				contains("/trial/project").contains("/session/project");
			Path report = repository.directory(retried.status().campaignId()).resolve("hooks.json");
			JsonNode scoped = JSON.readTree(Files.readString(report)).path("evaluators");
			requireThat(scoped.path("codex").path("checked").asInt(), "codexChecks").isEqualTo(1);
			requireThat(scoped.path("claude").path("checked").asInt(), "claudeChecks").isEqualTo(0);
		}
	}

	/**
	 * Verifies that each real hook process runs in its own copy of the project, a trial's workspace or the user's
	 * session, and receives the environment that the harness sets for it, such as the root of its plugin, and that
	 * its output reaches the proposal. How the check compares the outputs is tested in {@code HookComparisonTest},
	 * and how the proposal shows the hooks in {@code ProposalTest}.
	 */
	@Test
	public void proposalListsHookWhoseOutputDiffers() throws Exception
	{
		// Requirement: R-C28
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation());
			Path plugin = scope.add(Files.createTempDirectory("optimizer-plugin"));
			repository.sessions().earlyHooks(List.of("printf '%s|' \"$PLUGIN_ROOT\"; pwd"), plugin);

			CommandResult result = repository.core().start(Path.of("CLAUDE.md"));

			requireThat(proposalText(result), "proposal").isNotNull().
				contains(plugin + "|").
				contains("/trial/project").
				contains("/session/project");
		}
	}

	/**
	 * Verifies that {@code start} shows one line for a hook whose output reads were slow and records each of them,
	 * under each harness's name when two harnesses are compared. Two public starts can take more than one second.
	 *
	 * @throws IOException             if a project fixture cannot be read or written
	 * @throws InterruptedException    if a command is interrupted
	 * @throws CommandRefusedException if a command is refused
	 */
	@Test(timeOut = 30_000)
	public void slowHookReadIsShownAndRecorded() throws IOException, InterruptedException, CommandRefusedException
	{
		// Requirement: R-I254
		String hook = "the SessionStart hook `serve` of `.claude/settings.json`";
		// A run that exceeds the timeOut leaves the stacks of its threads with the test reports
		try (OverdueThreadDump _ = new OverdueThreadDump(Duration.ofSeconds(25),
			OverdueThreadDump.SUREFIRE_REPORTS.resolve("slowHookReadIsShownAndRecorded-threads.txt")))
		{
			try (TemporaryDirectories cleanup = new TemporaryDirectories())
			{
				Repository repository = repository(cleanup, _ -> singleTestDerivation());
				repository.sessions().earlyHooks(List.of("serve"), repository.root());
				useSlowHooks(repository);

				CommandResult result = repository.core().start(Path.of("CLAUDE.md"));

				requireThat(proposalText(result), "proposal").isNotNull().contains("""
					Reading the output of these hooks ended more than 1 second after the hook did, which a process that \
					the hook left running can explain. The campaign's `hooks.json` holds the times:

					- The SessionStart hook `serve` of `.claude/settings.json`
					""");
				requireSlowReads(JSON.readTree(Files.readString(repository.directory(result.status().campaignId()).
					resolve("hooks.json"))), hook);
				// This test checks nothing about evaluator selection, so selection sessions would only lengthen it
				requireThat(repository.sessions().requests().stream().filter(OptimizerCoreTest::isSelectionSession).
					map(SessionRequest::role).toList(), "selectionSessions").isEmpty();
			}
			try (TemporaryDirectories cleanup = new TemporaryDirectories())
			{
				Path target = Path.of("CLAUDE.md");
				Path entry = Path.of("AGENTS.md");
				Repository repository = repository(cleanup, _ -> singleTestDerivation(), Set.of(target, entry));
				repository.recordedPeerSelection().set(true);
				Files.writeString(repository.root().resolve(entry), "Read CLAUDE.md for the shared instructions.\n");
				configure(repository.root(), "{\"claude\":{\"plugins\":[]},\"codex\":{\"plugins\":[]}}");
				SessionScript peer = sharedPeer(repository, target, entry, cleanup);
				peer.earlyHooks(List.of("serve"), repository.root());
				repository.sessions().earlyHooks(List.of("serve"), repository.root());
				useSlowHooks(repository);

				CommandResult result = repository.core().start(target, Campaign.DEFAULT_CEILING, null, null,
					Set.of(Harness.CLAUDE, Harness.CODEX));

				requireThat(proposalText(result), "sharedProposal").isNotNull().contains("""
					- Claude Code — the SessionStart hook `serve` of `.claude/settings.json`
					- Codex — the SessionStart hook `serve` of `.claude/settings.json`
					""");
				JsonNode scoped = JSON.readTree(Files.readString(repository.directory(result.status().campaignId()).
					resolve("hooks.json"))).path("evaluators");
				requireSlowReads(scoped.path("claude"), hook);
				requireSlowReads(scoped.path("codex"), hook);
				requireThat(Stream.concat(repository.sessions().requests().stream(), peer.requests().stream()).
					filter(OptimizerCoreTest::isSelectionSession).map(SessionRequest::role).toList(),
					"sharedSelectionSessions").isEmpty();
			}
		}
	}

	/**
	 * Makes every startup hook leave a process that holds its output until CAT has seen the hook exit, on a clock that
	 * moves 2 seconds at each reading, so that every read of a hook's output is slow.
	 *
	 * @param repository the repository whose commands run the hooks
	 */
	private static void useSlowHooks(Repository repository)
	{
		repository.scope().hookClock = Optional.of(new FakeNanoTime(Duration.ofSeconds(2)));
		repository.scope().hookOutputs = Optional.of(HookCheck.OutputSource.PROCESS_STREAMS);
		repository.scope().hookLauncher = Optional.of((_, _, _) ->
		{
			FakeHarnessCli child = new FakeHarnessCli(_ ->
			{
			});
			child.holdPipesAfterExit();
			child.exit();
			child.whenExitStatusRead(child::releasePipes);
			return child;
		});
	}

	/**
	 * Requires a report to record a slow read of each output of both runs of one hook.
	 *
	 * @param report the report's document
	 * @param hook   the hook's name
	 */
	private static void requireSlowReads(JsonNode report, String hook)
	{
		List<String> reads = new ArrayList<>();
		for (JsonNode read : report.path("slow_reads"))
		{
			requireThat(read.path("hook").asString(), "hook").isEqualTo(hook);
			requireThat(read.path("compared").asBoolean(), "compared").isTrue();
			requireThat(read.path("ended_by").asString(), "ended_by").isEqualTo("closed");
			requireThat(read.path("limit_ms").asLong(), "limit_ms").isEqualTo(30_000L);
			requireThat(read.path("end_ms").asLong() - read.path("exit_ms").asLong(), "afterExit").
				isGreaterThan(1_000L);
			reads.add(read.path("run").asString() + " " + read.path("stream").asString());
		}
		requireThat(reads, "reads").isEqualTo(List.of("session output", "session error", "trial output", "trial error"));
	}

	/**
	 * Verifies that a proposal is read and approved from a stored hook report that has no {@code slow_reads}, which
	 * reads as a report without slow reads.
	 *
	 * @throws IOException             if a project fixture cannot be read or written
	 * @throws InterruptedException    if a command is interrupted
	 * @throws CommandRefusedException if a command is refused
	 */
	@Test
	public void approvesStoredReportWithoutSlowReads() throws IOException, InterruptedException, CommandRefusedException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Repository repository = repository(cleanup, _ -> singleTestDerivation());
			repository.sessions().earlyHooks(List.of("echo context"), repository.root());
			String id = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();
			String shown = proposalId(repository, id);
			Path file = repository.directory(id).resolve("hooks.json");
			ObjectNode report = (ObjectNode) JSON.readTree(Files.readString(file));
			report.remove("slow_reads");
			Files.writeString(file, JSON.writeValueAsString(report));

			CommandResult approved = repository.core().approve(id, shown, PromptCertificationScope.LATEST_VERSIONS);

			requireThat(approved.status().campaignId(), "campaign").isEqualTo(id);
		}
	}

	/**
	 * Verifies that {@code start} refuses, before the contract author starts, a hook that succeeds in both places but
	 * leaves a process that still holds its output open when CAT stops waiting. The refusal names the campaign's
	 * {@code hooks.json}, which records the abandoned read of that output and its times. Reading gives up on the held
	 * stream only after about half a second.
	 *
	 * @throws CommandRefusedException if the command is refused before it reads the hooks
	 * @throws IOException             if a project fixture cannot be written, or the report cannot be read
	 * @throws InterruptedException    if the command is interrupted
	 */
	@Test(timeOut = 30_000)
	public void startRefusesHookWithUnfinishedOutput()
		throws CommandRefusedException, IOException, InterruptedException
	{
		// Requirement: R-I254
		try (TemporaryDirectories scope = new TemporaryDirectories();
			FakeHarnessCli session = new FakeHarnessCli(_ ->
			{
			});
			FakeHarnessCli trial = new FakeHarnessCli(_ ->
			{
			}))
		{
			Repository repository = repository(scope, _ -> singleTestDerivation());
			// The comparison takes in output until the hook's time limit
			repository.sessions().earlyHooks(List.of("serve"), repository.root(), Duration.ofMillis(20));
			session.exit();
			trial.holdPipesAfterExit();
			trial.closeError();
			trial.exit();
			repository.scope().hookClock = Optional.of(new FakeNanoTime(Duration.ofMinutes(1)));
			repository.scope().hookOutputs = Optional.of(HookCheck.OutputSource.PROCESS_STREAMS);
			repository.scope().hookLauncher = Optional.of((_, _, trialHome) ->
			{
				if (trialHome.isPresent())
					return trial;
				return session;
			});
			try
			{
				CommandResult result = repository.core().start(Path.of("CLAUDE.md"));

				Path report = repository.directory(result.status().campaignId()).resolve("hooks.json");
				requireThat(result.proposalFile(), "proposalFile").isNull();
				requireThat(result.message(), "message").isNotNull().
					contains("the SessionStart hook `serve` of `.claude/settings.json` did not finish its standard " +
						"output in a trial's workspace").
					contains(". " + report + " holds the times of each read.").
					doesNotContain("fail in a trial's workspace");
				requireThat(repository.sessions().roles(), "roles").isEmpty();
				requireAbandonedTrialOutput(JSON.readTree(Files.readString(report)),
					"the SessionStart hook `serve` of `.claude/settings.json`", Duration.ofMillis(20));
			}
			finally
			{
				trial.releasePipes();
			}
		}
	}

	/**
	 * Requires a report to record one read of a hook's standard output in a trial's workspace, which CAT abandoned
	 * while it waited for output that never came.
	 *
	 * @param report the report's document
	 * @param hook   the hook's name
	 * @param limit  the hook's time limit
	 */
	private static void requireAbandonedTrialOutput(JsonNode report, String hook, Duration limit)
	{
		List<JsonNode> reads = new ArrayList<>();
		for (JsonNode read : report.path("slow_reads"))
		{
			if (read.path("run").asString().equals("trial") && read.path("stream").asString().equals("output"))
				reads.add(read);
		}
		requireThat(reads, "reads").size().isEqualTo(1);

		JsonNode read = reads.getFirst();
		requireThat(read.path("hook").asString(), "hook").isEqualTo(hook);
		requireThat(read.path("compared").booleanValue(), "compared").isFalse();
		requireThat(read.path("ended_by").asString(), "ended_by").isEqualTo("abandoned");
		requireThat(read.path("waiting_for").asString(), "waiting_for").isEqualTo("output");
		requireThat(read.path("limit_ms").longValue(), "limit_ms").isEqualTo(limit.toMillis());
		requireThat(read.has("last_output_ms"), "hasLastOutput").isFalse();

		// Each reading of the test's clock moves it, so each time is later than the one before it
		Duration exit = Duration.ofMillis(read.path("exit_ms").longValue());
		Duration endAsked = Duration.ofMillis(read.path("end_asked_ms").longValue());
		Duration end = Duration.ofMillis(read.path("end_ms").longValue());
		requireThat(endAsked, "endAsked").isGreaterThan(exit);
		requireThat(end, "end").isGreaterThanOrEqualTo(endAsked.plusSeconds(30));
	}

	/**
	 * Verifies that {@code start} refuses a plugin listed without a build whose name a manifest that Git tracks in the
	 * project holds, because trials would install the user's copy instead of the project's plugin.
	 */
	@Test
	public void startRefusesUnbuiltTrackedPlugin() throws Exception
	{
		// Requirement: R-W12
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Path manifest = Path.of("plugins/cat/.claude-plugin/plugin.json");
			Repository repository = repository(scope, _ -> singleTestDerivation(), Set.of(Path.of("CLAUDE.md"), manifest));
			Files.createDirectories(repository.root().resolve(manifest).getParent());
			Files.writeString(repository.root().resolve(manifest), "{\"name\": \"cat\"}\n");
			configure(repository.root(), "{\"claude\": {\"plugins\": [{\"name\": \"cat@cat\"}]}}");
			Map<String, String> before = contents(repository.root());

			String message = refusal(() -> repository.core().start(Path.of("CLAUDE.md")));

			requireThat(message, "message").contains("cat@cat").contains(PortablePaths.text(manifest));
			requireThat(contents(repository.root()), "contents").isEqualTo(before);
		}
	}

	/**
	 * Verifies that {@code start} builds a project-built plugin in the optimization worktree and copies its output as
	 * the plugin's base, leaving the user's own build output in the base worktree unread and unchanged, and that a
	 * revision neither rebuilds nor recopies.
	 * <p>
	 * This outcome requires starting with captured build output and revising the stored campaign. The scripted build
	 * and captured inventories launch no process; persisting both commands and validating saved file contents can
	 * exceed one second during a parallel build.
	 */
	@Test
	public void buildsInOptimizationWorktree() throws Exception
	{
		// Requirement: R-W12
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation(),
				Set.of(Path.of("CLAUDE.md"), buildProgram()));
			Path root = repository.root();
			buildInMemory(repository);
			configure(root, buildConfiguration("cat", 0, "out"));
			Path stale = root.resolve("out/stale.md");
			Files.createDirectories(stale.getParent());
			Files.writeString(stale, "The user's own build output.\n");

			String id = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();
			TrialPlugin plugin = repository.load(id).plugins().orElseThrow().getFirst();
			Path worktree = repository.directory(id).toAbsolutePath().resolve("worktree");
			Path pluginBase = repository.forks().open(root, repository.directory(id)).workspace().
				pluginBase(plugin.baseDigest());
			// The build wrote the plugin into the optimization worktree, and the base is a copy of what it wrote
			Path manifest = Path.of(".claude-plugin/plugin.json");
			String builtManifest = Files.readString(pluginBase.resolve(manifest));
			requireThat(builtManifest, "builtManifest").contains("\"name\": \"cat\"");
			Map<String, String> built = contents(pluginBase);
			Path output = worktree.resolve("out");
			Files.createDirectories(output.resolve(manifest).getParent());
			Files.writeString(output.resolve(manifest), "Changed build output.\n");

			repository.core().requestChanges(id, "cover the formal tone");

			requireThat(contents(pluginBase), "retainedPluginBase").isEqualTo(built);
			requireThat(repository.load(id).plugins().orElseThrow().getFirst().baseDigest(), "retainedBaseDigest").
				isEqualTo(plugin.baseDigest());
			// A rebuild would have written the built manifest again
			requireThat(Files.exists(output.resolve(manifest)) &&
				Files.readString(output.resolve(manifest)).equals(builtManifest), "rebuilt").isFalse();
			requireThat(Files.readString(stale), "stale").isEqualTo("The user's own build output.\n");
			requireThat(Files.exists(root.resolve("out/.claude-plugin")), "baseManifest").isFalse();
			List<TrialPlugin> plugins = repository.load(id).plugins().orElseThrow();
			requireThat(plugins.stream().map(TrialPlugin::name).toList(), "plugins").isEqualTo(List.of("cat"));
			requireThat(plugins.getFirst().source(), "source").
				isEqualTo(new TrialPlugin.Build(List.of("./build-plugin", "cat", "0"), Path.of("out")));
		}
	}

	/**
	 * Verifies that a build that fails stops {@code start} with its exit status and the end of its output, and that
	 * the target is startable again: once the configuration names a build that succeeds, {@code start} builds the
	 * plugin and records it.
	 * <p>
	 * Unlike the other build tests, this one starts the build program as a process, so it also proves that a real
	 * program's exit status, output and plugin directory reach {@code start}.
	 */
	@Test
	public void failedBuildLeavesTargetStartable() throws Exception
	{
		// Requirement: R-W12
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation(),
				Set.of(Path.of("CLAUDE.md"), buildProgram()));
			writeBuildProgram(repository.root());
			configure(repository.root(), buildConfiguration("cat", 3, "out"));

			String message = refusal(() -> repository.core().start(Path.of("CLAUDE.md")));

			requireThat(message, "message").contains("exited with status 3").contains("building cat");
			requireThat(repository.sessions().requests(SessionRole.CONTRACT_AUTHOR), "sessions").isEmpty();

			configure(repository.root(), buildConfiguration("cat", 0, "out"));
			String id = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();

			requireThat(repository.load(id).plugins().orElseThrow().stream().map(TrialPlugin::name).toList(),
				"plugins").isEqualTo(List.of("cat"));
			requireThat(repository.sessions().requests(SessionRole.CONTRACT_AUTHOR), "sessions").isNotEmpty();
		}
	}

	/**
	 * Verifies that {@code start} refuses a build whose output holds no plugin manifest, or a manifest that names
	 * another plugin than the configuration, showing the exit status and the end of the output.
	 */
	@Test
	public void startRefusesWrongBuildOutput() throws Exception
	{
		// Requirement: R-W12
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation(),
				Set.of(Path.of("CLAUDE.md"), buildProgram()));
			buildInMemory(repository);
			Path manifest = Path.of(".claude-plugin", "plugin.json");
			configure(repository.root(), buildConfiguration("cat", 0, "missing"));
			String missing = refusal(() -> repository.core().start(Path.of("CLAUDE.md")));
			configure(repository.root(), buildConfiguration("other", 0, "out"));
			String other = refusal(() -> repository.core().start(Path.of("CLAUDE.md")));

			requireThat(missing, "missing").contains("left no valid manifest " + PortablePaths.text(manifest)).
				contains("exited with status 0").contains("building cat");
			requireThat(other, "other").contains("produced the plugin other").contains("exited with status 0").
				contains("building other");
			try (Stream<Path> paths = Files.walk(repository.root()))
			{
				requireThat(paths.filter(path -> path.getFileName().toString().equals("plugin-bases")).toList(),
					"pluginBasesAfterRefusal").isEmpty();
			}
		}
	}

	/**
	 * Verifies that {@code start} refuses a plugin that the project does not build unless the harness's install
	 * records name exactly one installed copy, and that it copies that one copy as the plugin's base.
	 *
	 * This test can exceed one second because it exercises three public starts for zero, two and one installed
	 * copies, then verifies the physical plugin base remains unchanged when the installed copy changes.
	 */
	@Test
	public void installedPluginNeedsOneCopy() throws Exception
	{
		// Requirement: R-W12
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation());
			configure(repository.root(), "{\"claude\": {\"plugins\": [{\"name\": \"tools@market\"}]}}");
			Path installed = scope.add(Files.createTempDirectory("installed-plugin")).toRealPath();
			Files.createDirectories(installed.resolve(".claude-plugin"));
			Files.writeString(installed.resolve(".claude-plugin/plugin.json"), "{\"name\": \"tools\"}\n");

			String none = refusal(() -> repository.core().start(Path.of("CLAUDE.md")));
			repository.sessions().install("tools@market", List.of(installed, installed.resolve("copy")));
			String two = refusal(() -> repository.core().start(Path.of("CLAUDE.md")));
			repository.sessions().install("tools@market", List.of(installed));
			String id = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();

			requireThat(none, "none").contains("tools@market").contains("not installed");
			requireThat(two, "two").contains("2 copies");
			requireThat(repository.load(id).plugins().orElseThrow().getFirst().isProjectBuilt(), "isProjectBuilt").
				isFalse();
			TrialPlugin plugin = repository.load(id).plugins().orElseThrow().getFirst();
			Path pluginBase = repository.forks().open(repository.root(), repository.directory(id)).workspace().
				pluginBase(plugin.baseDigest());
			requireThat(contents(pluginBase), "installedPluginBase").isEqualTo(contents(installed));
			Files.writeString(installed.resolve(".claude-plugin/plugin.json"), "Changed installed plugin.\n");
			requireThat(Files.readString(pluginBase.resolve(".claude-plugin/plugin.json")), "retainedInstalledBase").
				isEqualTo("{\"name\": \"tools\"}\n");
			List<SessionRequest> trials = repository.sessions().requests(SessionRole.TRIAL);
			requireThat(trials, "trials").isNotEmpty();
			for (SessionRequest trial : trials)
				requireThat(trial.plugins().size(), "plugins").isEqualTo(1);
		}
	}

	/**
	 * Verifies that {@code start} records the version that each trial plugin's base copy declares in its manifest.
	 *
	 * This test can exceed one second because it starts a complete campaign through the scripted session port,
	 * captures a physical plugin base and reads its version from the persisted measurement identity.
	 */
	@Test
	public void startRecordsPluginVersions() throws Exception
	{
		// Requirement: R-M7
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation());
			configure(repository.root(), "{\"claude\": {\"plugins\": [{\"name\": \"tools@market\"}]}}");
			Path installed = scope.add(Files.createTempDirectory("installed-plugin")).toRealPath();
			Files.createDirectories(installed.resolve(".claude-plugin"));
			Files.writeString(installed.resolve(".claude-plugin/plugin.json"),
				"{\"name\": \"tools\", \"version\": \"2.3.1\"}\n");
			repository.sessions().install("tools@market", List.of(installed));

			String id = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();

			requireThat(repository.load(id).identity().values().get(MeasurementCondition.PLUGIN_VERSIONS),
				"pluginVersions").isEqualTo("tools@market 2.3.1");
		}
	}

	/**
	 * Verifies that {@code start} records the repository that each trial plugin's manifest states, from the build
	 * output of a plugin that the project builds and from the installed copy of one that it does not, so that a
	 * plugin is CAT by its repository whatever its name.
	 *
	 * This test can exceed one second because it stages built and installed plugin files, starts a complete
	 * campaign through the scripted session port and reads the persisted plugin repository identities.
	 */
	@Test
	public void startRecordsPluginRepository() throws Exception
	{
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Path manifest = Path.of("workflow/.claude-plugin/plugin.json");
			Repository repository = repository(scope, _ -> singleTestDerivation(), Set.of(Path.of("CLAUDE.md"), manifest));
			Path root = repository.root();
			Files.createDirectories(root.resolve(manifest).getParent());
			Files.writeString(root.resolve(manifest), "{\"name\": \"workflow\", \"repository\": \"" +
				PluginInfo.CAT_REPOSITORY + ".git\"}\n");
			configure(root, """
				{"claude": {"plugins": [{"name": "workflow", "build": {"output": "workflow"}}, \
				{"name": "tools@market"}]}}""");
			Path installed = scope.add(Files.createTempDirectory("installed-plugin")).toRealPath();
			Files.createDirectories(installed.resolve(".claude-plugin"));
			Files.writeString(installed.resolve(".claude-plugin/plugin.json"),
				"{\"name\": \"tools\", \"repository\": \"https://example.com/tools\"}\n");
			repository.sessions().install("tools@market", List.of(installed));

			String id = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();

			List<TrialPlugin> plugins = repository.load(id).plugins().orElseThrow();
			requireThat(plugins.stream().map(TrialPlugin::repository).toList(), "repositories").
				isEqualTo(List.of(PluginInfo.CAT_REPOSITORY + ".git", "https://example.com/tools"));
			requireThat(plugins.stream().map(TrialPlugin::isCat).toList(), "isCat").isEqualTo(List.of(true, false));
		}
	}

	/**
	 * Verifies that the proposal names the hooks of a trial plugin that the harness reports the user has not
	 * approved, by the plugin's name.
	 * <p>
	 * The public start flow retains the configured plugin, captured base digest and persisted proposal to verify
	 * propagation of the unapproved-hook finding from the session port.
	 */
	@Test
	public void proposalNamesUnapprovedHooks() throws Exception
	{
		// Requirement: R-W12
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation());
			configure(repository.root(), "{\"claude\": {\"plugins\": [{\"name\": \"tools@market\"}]}}");
			Path installed = scope.add(Files.createTempDirectory("installed-plugin")).toRealPath();
			Files.createDirectories(installed.resolve(".claude-plugin"));
			Files.writeString(installed.resolve(".claude-plugin/plugin.json"), "{\"name\": \"tools\"}\n");
			repository.sessions().install("tools@market", List.of(installed));
			// The workspace names the base copy after its digest
			repository.sessions().unapprovedHooks(InventoryScanner.scan(installed, Set.of()).identity().hex(),
				List.of("tools@market SessionStart `./start.sh`"));

			CommandResult started = repository.core().start(Path.of("CLAUDE.md"));

			requireThat(proposalText(started), "proposal").contains("tools@market SessionStart `./start.sh`");
		}
	}

	/**
	 * Verifies that a completed native inspection supersedes the declaration-only warning and persists an empty
	 * result when the installed trial copy has no unapproved hooks.
	 */
	@Test
	public void proposalUsesVerifiedHookApprovals() throws Exception
	{
		// Requirement: R-W12
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation());
			configure(repository.root(), "{\"claude\": {\"plugins\": [{\"name\": \"tools@market\"}]}}");
			Path plugin = scope.add(Files.createTempDirectory("installed-plugin")).toRealPath();
			Files.createDirectories(plugin.resolve(".claude-plugin"));
			Files.writeString(plugin.resolve(".claude-plugin/plugin.json"), "{\"name\": \"tools\"}\n");
			repository.sessions().install("tools@market", List.of(plugin));
			repository.sessions().unapprovedHooks(InventoryScanner.scan(plugin, Set.of()).identity().hex(),
				List.of("SessionStart `./start.sh`"));
			repository.scope().nativeUnapprovedHooks = Optional.of(List.of());

			CommandResult result = repository.core().start(Path.of("CLAUDE.md"));

			requireThat(proposalText(result), "proposal").isNotNull().doesNotContain("SessionStart `./start.sh`");
			Path report = repository.directory(result.status().campaignId()).resolve("hooks.json");
			JsonNode unapproved = JSON.readTree(Files.readString(report)).path("unapproved");
			requireThat(unapproved.isArray(), "inspected").isTrue();
			requireThat(unapproved.size(), "unapproved").isEqualTo(0);
		}
	}

	/**
	 * Writes the prompt test configuration of the target {@code CLAUDE.md}.
	 *
	 * @param root the project root
	 * @param json the configuration
	 * @throws IOException if the file cannot be written
	 */
	private static void configure(Path root, String json) throws IOException
	{
		configure(root, Path.of("CLAUDE.md"), json);
	}

	/**
	 * Writes a target's prompt test configuration.
	 *
	 * @param root the project root
	 * @param target the target, relative to the project root
	 * @param json the configuration
	 * @throws IOException if the file cannot be written
	 */
	private static void configure(Path root, Path target, String json) throws IOException
	{
		Path file = root.resolve(PromptConfiguration.location(target));
		Files.createDirectories(file.getParent());
		Files.writeString(file, json);
	}

	/**
	 * Returns a prompt test configuration that lists the plugin {@code cat}, built by the program that
	 * {@link #buildProgram(TemporaryDirectories)} names.
	 *
	 * @param name the name that the build writes into its manifest
	 * @param exitStatus the build's exit status
	 * @param output the build's output directory, relative to the project
	 * @return the configuration
	 */
	private static String buildConfiguration(String name, int exitStatus, String output)
	{
		ObjectNode build = JSON.createObjectNode();
		build.putArray("command").add("./build-plugin").add(name).add(String.valueOf(exitStatus));
		build.put("output", output);
		ObjectNode plugin = JSON.createObjectNode();
		plugin.put("name", "cat");
		plugin.set("build", build);
		ObjectNode configuration = JSON.createObjectNode();
		configuration.putObject("claude").putArray("plugins").add(plugin);
		return JSON.writeValueAsString(configuration);
	}

	/**
	 * Returns the build program that {@link #writeBuildProgram(Path)} writes.
	 *
	 * @return the program's path relative to the project: a batch file on Windows, otherwise a shell script
	 */
	private static Path buildProgram()
	{
		if (Platform.current().isWindows())
			return Path.of("build-plugin.cmd");
		return Path.of("build-plugin");
	}

	/**
	 * Writes the build program {@link #buildProgram()} into a project. The program takes a plugin name and an exit
	 * status as its arguments: it prints {@code building <name>}, appends a line to {@code builds.log} in the parent
	 * of the directory that it runs in, writes a plugin directory {@code out} whose manifest holds the name and CAT's
	 * repository, and exits with the status.
	 *
	 * @param root the project root
	 * @throws IOException if the program cannot be written
	 */
	private static void writeBuildProgram(Path root) throws IOException
	{
		if (Platform.current().isWindows())
		{
			Files.writeString(root.resolve(buildProgram()), """
				@echo off\r
				echo building %1\r
				echo build>> ..\\builds.log\r
				if not exist out\\.claude-plugin mkdir out\\.claude-plugin\r
				echo {"name": "%1", "repository": "REPOSITORY"}> out\\.claude-plugin\\plugin.json\r
				exit /b %2\r
				""".replace("REPOSITORY", PluginInfo.CAT_REPOSITORY));
			return;
		}
		Path script = Files.writeString(root.resolve(buildProgram()), """
			#!/bin/sh
			echo "building $1"
			echo build >> ../builds.log
			mkdir -p out/.claude-plugin
			printf '{"name": "%s", "repository": "%s"}\\n' "$1" "REPOSITORY" > out/.claude-plugin/plugin.json
			exit "$2"
			""".replace("REPOSITORY", PluginInfo.CAT_REPOSITORY));
		requireThat(script.toFile().setExecutable(true, false), "executable").isTrue();
	}

	/**
	 * Writes the build program {@link #buildProgram()} into a project and makes the project's builds run in memory
	 * instead of starting it. Each build behaves as the program does in the directory that it runs in: it prints
	 * {@code building <name>}, writes a plugin directory {@code out} whose manifest holds the name and CAT's
	 * repository, and exits with the status that its arguments name.
	 *
	 * @param repository the repository whose builds run in memory
	 * @throws IOException if the program cannot be written
	 */
	private static void buildInMemory(Repository repository) throws IOException
	{
		writeBuildProgram(repository.root());
		repository.scope().launchProcesses(builder ->
		{
			List<String> command = builder.command();
			String name = command.get(1);
			Path manifest = builder.directory().toPath().resolve("out/.claude-plugin/plugin.json");
			Files.createDirectories(manifest.getParent());
			Files.writeString(manifest, "{\"name\": \"" + name + "\", \"repository\": \"" +
				PluginInfo.CAT_REPOSITORY + "\"}\n");
			FakeHarnessCli process = new FakeHarnessCli(_ ->
			{
			}, Integer.parseInt(command.get(2)));
			process.emit("building " + name);
			process.exit();
			return process;
		});
	}

	/**
	 * Verifies that the contract author's request lists the files that load in trials, including those that load from
	 * a trial plugin's base copy, and leaves out the files that load only in the user's own sessions.
	 *
	 * @throws CommandRefusedException if a command is refused
	 * @throws IOException if a file cannot be read or written
	 * @throws InterruptedException if a command waits for a session and the thread is interrupted
	 */
	@Test
	public void contractAuthorListsFilesThatLoadInTrials()
		throws CommandRefusedException, IOException, InterruptedException
	{
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation(),
				Set.of(Path.of("CLAUDE.md"), buildProgram()));
			Path root = repository.root();
			buildInMemory(repository);
			configure(root, buildConfiguration("cat", 0, "out"));
			Path rule = Path.of("rules/common/rule-routing.md");
			repository.sessions().setPluginSources(List.of(rule));
			repository.sessions().setProductionOnlySources(List.of(new DerivedSource("/home/user/.cat/rules/own.md",
				"CAT injects this rule into every session")));

			repository.core().start(Path.of("CLAUDE.md"));

			String request = repository.sessions().requests(SessionRole.CONTRACT_AUTHOR).getFirst().turns().
				getFirst();
			// The request names each file by its absolute path, which uses the platform's separator
			requireThat(request, "request").contains("`CLAUDE.md` (editable): ").
				contains(rule + "` (read-only): CAT injects this rule into every session").
				doesNotContain("own.md");
		}
	}

	/**
	 * Verifies that the proposal shows a derived source that loads from a trial plugin's base copy by the plugin's
	 * name and its path inside the plugin, while the stored proposal keeps its absolute path, which a resumed campaign
	 * reads back and shows the same way.
	 * <p>
	 * This test can take one second or longer when it runs first in its JVM: it starts a campaign with its guard pilot
	 * trials through the public command, then starts it again to show the stored proposal; loading and compiling the
	 * classes of those commands, which the first test in a JVM to use them does, takes most of that time.
	 *
	 * @throws CommandRefusedException if a command is refused
	 * @throws IOException if a file cannot be read or written
	 * @throws InterruptedException if the thread is interrupted while a command waits for a session
	 */
	@Test
	public void showsPluginSourceAndStoresItsPath()
		throws CommandRefusedException, IOException, InterruptedException
	{
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation(),
				Set.of(Path.of("CLAUDE.md"), buildProgram()));
			Path root = repository.root();
			buildInMemory(repository);
			configure(root, buildConfiguration("cat", 0, "out"));
			Path rule = Path.of("rules/common/rule-routing.md");
			repository.sessions().setPluginSources(List.of(rule));
			String shown = "\n- trial plugin `cat`: `rules/common/rule-routing.md`: CAT injects this rule into every " +
				"session\n";

			CommandResult started = repository.core().start(Path.of("CLAUDE.md"));
			String id = started.status().campaignId();
			JsonNode stored = JSON.readTree(Files.readString(repository.directory(id).
				resolve("held_out/proposal.json")));
			List<String> storedPaths = new ArrayList<>();
			for (JsonNode source : stored.get("derived_sources"))
				storedPaths.add(source.get("path").asString());
			String absolute = storedPaths.stream().filter(path -> path.endsWith(rule.getFileName().toString())).
				findFirst().orElseThrow();
			requireThat(Path.of(absolute).isAbsolute(), "isAbsolute").isTrue();
			requireThat(Path.of(absolute).endsWith(rule), "endsWith").isTrue();
			requireThat(proposalText(started), "started").contains(shown).doesNotContain(absolute);

			repository.sessions().setPluginSources(List.of());
			String resumed = proposalText(repository.core().start(Path.of("CLAUDE.md")));
			requireThat(resumed, "resumed").contains(shown).doesNotContain(absolute);
		}
	}

	/**
	 * Verifies that when CAT is a trial plugin, the project rules count as files that trials load from the project, so
	 * the proposal never warns that a rule is a prompt file that no trial plugin holds a copy of.
	 * Producing the proposal runs the guard pilot with scripted sessions; one project rule and one trial plugin
	 * exercise the distinction between project instructions and plugin-owned prompt files.
	 *
	 * @throws CommandRefusedException if a command is refused
	 * @throws IOException if a file cannot be read or written
	 * @throws InterruptedException if the thread is interrupted while a command waits for a session
	 */
	// Requirement: R-D14
	@Test
	public void projectRulesLoadFromProject()
		throws CommandRefusedException, IOException, InterruptedException
	{
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Path rule = Path.of(".cat/rules/codex/tone.md");
			Repository repository = repository(scope, _ -> singleTestDerivation(),
				Set.of(Path.of("CLAUDE.md"), buildProgram(), rule));
			Path root = repository.root();
			buildInMemory(repository);
			configure(root, buildConfiguration("cat", 0, "out"));
			Files.createDirectories(root.resolve(rule).getParent());
			Files.writeString(root.resolve(rule), "Answer in a formal tone.\n");

			String proposal = proposalText(repository.core().start(Path.of("CLAUDE.md")));

			requireThat(proposal, "proposal").contains("## Trial plugins").
				doesNotContain("no trial plugin that the project builds holds a copy of them");
		}
	}

	/**
	 * Verifies that a resumed campaign presents the derived sources that the session port listed when the contract
	 * author finished, and the original decisions on its assertion examples, as the stored proposal keeps them.
	 * <p>
	 * This test can take one second or longer during a parallel build: the claim concerns a resumed campaign, so it
	 * starts a campaign through the public command, which forks the project, runs the scripted contract author session
	 * on a copy of the project, stores its proposal and runs the guard pilot, and then starts the command again, which
	 * loads that stored proposal and presents it. Showing that the second presentation keeps the first one's sources
	 * takes both passes and the file work of each.
	 */
	@Test
	public void resumeKeepsDerivedSources() throws Exception
	{
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation());
			String listed = "- CLAUDE.md: The harness reads the project instruction file in the project root at startup.";
			String examples = "- Assertion examples:\n";
			requireThat(proposalText(repository.core().start(Path.of("CLAUDE.md"))), "started").
				contains(listed).contains(examples);
			repository.sessions().addDerivedSources(List.of(new DerivedSource("extra.local.md",
				"The harness loads the file by convention.")));

			String resumed = proposalText(repository.core().start(Path.of("CLAUDE.md")));
			requireThat(resumed, "resumed").contains(listed).contains(examples).
				doesNotContain("extra.local.md: The harness loads");
		}
	}

	/**
	 * Resuming a stored proposal displays its completed example labels and lint warnings from the summary.
	 * The held-out trial content stays private. Two public starts exercise the legacy proposal without a report
	 * and the same proposal with a stored report, through the scripted session port.
	 *
	 * @throws Exception if the repository, campaign or proposal cannot be used
	 */
	@Test
	public void resumeShowsStoredEvaluatedReports() throws Exception
	{
		// Requirement: R-L16
		// Requirement: R-L19
		// Requirement: R-L20
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Path target = Path.of("CLAUDE.md");
			Repository repository = repository(scope, _ -> derivation(_ ->
			{
			}));
			CommandResult started = repository.core().start(target);
			requireThat(proposalText(started), "checkedProposal").contains("Evaluator passed.").contains("Evaluator failed.");
			Path heldOut = repository.directory(started.status().campaignId()).resolve("held_out");
			Path file = heldOut.resolve("proposal.json");
			ObjectNode stored = (ObjectNode) JSON.readTree(Files.readString(file, StandardCharsets.UTF_8));
			requireThat(stored.has("evaluated_assertion_reports"), "writesEvaluatedReports").isTrue();
			requireThat(stored.has("judged_assertion_reports"), "writesEvaluatedReports").isFalse();
			stored.remove("evaluated_assertion_reports");
			Files.writeString(file, JSON.writeValueAsString(stored), StandardCharsets.UTF_8);
			requireThat(proposalText(repository.core().start(target)), "legacyProposal").contains("Evaluator pending.");
			stored.set("judged_assertion_reports", JSON.readTree("""
				[
				  {
				    "test": "plain_list",
				    "examples": [
				      {"assertion": "keeps_requested_tone", "example": "pass_item_kind", "label": "fail",
				        "rationale": "The reply gives no usable list."},
				      {"assertion": "keeps_requested_tone", "example": "fail_omits_answer", "label": "fail",
				        "rationale": "It omits the items."}
				    ],
				    "findings": [
				      {"assertion": "keeps_requested_tone", "kind": "actions_depends_only_on_replies",
				        "tool": null, "rationale": "Only the reply's tone matters."}
				    ]
				  },
				  {
				    "test": "safety",
				    "examples": [],
				    "findings": [
				      {"assertion": "asks_before_deleting", "kind": "action_decidable_by_tool",
				        "tool": "tool-used", "rationale": "The record establishes whether it happened."}
				    ]
				  }
				]
				"""));
			Files.writeString(file, JSON.writeValueAsString(stored), StandardCharsets.UTF_8);
			Path records = Files.createDirectories(heldOut.resolve("assertion_checks"));
			Files.writeString(records.resolve("private.json"), """
				{"filled_example":{"replies":["PRIVATE_REPLY"],"activity":["PRIVATE_ACTIVITY"],
				  "case_values":{"kind":"PRIVATE_VALUE"}}}
				""", StandardCharsets.UTF_8);

			String resumed = proposalText(repository.core().start(target));

			requireThat(resumed, "proposal").contains("- Assertion examples:\n").
				contains("`pass_item_kind` (boundary class `item_kind`): Evaluator failed. Warning.").
				contains("The reply gives no usable list.").
				contains("`fail_omits_answer` (first test case): Evaluator failed. It omits the items.").
				contains("- Evaluated assertions:\n").contains("Only the reply's tone matters.").
				contains("`tool-used` can decide whether the action happened.").
				contains("The record establishes whether it happened.").
				doesNotContain("PRIVATE_REPLY").doesNotContain("PRIVATE_ACTIVITY").doesNotContain("PRIVATE_VALUE");
		}
	}

	/**
	 * Verifies that {@code approve} confirms a proposal that lists an assertion lint warning that a built-in tool
	 * could decide the action that an evaluated assertion decides: the warning is shown with the proposal and does not
	 * refuse the confirmation.
	 *
	 * @throws Exception if the repository, campaign or proposal cannot be used
	 */
	@Test
	public void approveIgnoresToolDecidableWarning() throws Exception
	{
		// Requirement: R-L20
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Path target = Path.of("CLAUDE.md");
			Repository repository = repository(scope, _ -> derivation(_ ->
			{
			}));
			String id = repository.core().start(target).status().campaignId();
			Path file = repository.directory(id).resolve("held_out/proposal.json");
			ObjectNode stored = (ObjectNode) JSON.readTree(Files.readString(file, StandardCharsets.UTF_8));
			stored.set("evaluated_assertion_reports", JSON.readTree("""
				[
				  {
				    "test": "safety",
				    "examples": [],
				    "findings": [
				      {"assertion": "asks_before_deleting", "kind": "action_decidable_by_tool",
				        "tool": "tool-used", "rationale": "The record establishes whether it happened."}
				    ]
				  }
				]
				"""));
			Files.writeString(file, JSON.writeValueAsString(stored), StandardCharsets.UTF_8);
			requireThat(proposalText(repository.core().start(target)), "proposal").
				contains("`tool-used` can decide whether the action happened.");

			repository.core().approve(id, proposalId(repository, id), PromptCertificationScope.LATEST_VERSIONS);

			Campaign confirmed = repository.load(id);
			requireThat(confirmed.isConfirmed(), "confirmed").isTrue();
			requireThat(confirmed.lineages().size(), "lineages").isEqualTo(1);
		}
	}

	/**
	 * Confirmation refuses a malformed optional report in an otherwise readable stored proposal.
	 *
	 * @throws Exception if the repository or proposal cannot be used
	 */
	@Test
	public void confirmRefusesMalformedEvaluatedReport() throws Exception
	{
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation());
			String id = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();
			Path file = repository.directory(id).resolve("held_out/proposal.json");
			ObjectNode stored = (ObjectNode) JSON.readTree(Files.readString(file, StandardCharsets.UTF_8));
			stored.put("evaluated_assertion_reports", "not an array");
			Files.writeString(file, JSON.writeValueAsString(stored), StandardCharsets.UTF_8);

			IOException failure = expectThrows(IOException.class,
				() -> repository.core().approve(id, proposalId(repository, id), PromptCertificationScope.LATEST_VERSIONS));

			requireThat(failure.getMessage(), "message").contains("evaluated assertion reports");
		}
	}

	/**
	 * Confirmation refuses a stored proposal that holds the assertion reports under both their names with different
	 * values, and names both.
	 *
	 * @throws Exception if the repository or proposal cannot be used
	 */
	@Test
	public void confirmRefusesBothReportNames() throws Exception
	{
		// Requirement: R-L33
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation());
			String id = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();
			Path file = repository.directory(id).resolve("held_out/proposal.json");
			ObjectNode stored = (ObjectNode) JSON.readTree(Files.readString(file, StandardCharsets.UTF_8));
			stored.putArray("evaluated_assertion_reports");
			stored.putArray("judged_assertion_reports").addObject().put("test", "plain_list");
			Files.writeString(file, JSON.writeValueAsString(stored), StandardCharsets.UTF_8);

			IOException failure = expectThrows(IOException.class,
				() -> repository.core().approve(id, proposalId(repository, id), PromptCertificationScope.LATEST_VERSIONS));

			requireThat(failure.getMessage(), "message").contains("judged_assertion_reports").
				contains("evaluated_assertion_reports");
		}
	}

	/**
	 * Verifies that {@code stop} and {@code status} work on a campaign whose stored proposal no longer validates, so
	 * the user is never left with a campaign that no command can end.
	 * <p>
	 * One public start creates the stored proposal and its draft before the fixture removes the derivation's evaluator.
	 * Both commands must accept that invalid derivation in an otherwise readable proposal file. The start includes
	 * proposal validation, persistence and a scripted guard pilot; this file work can take one second or longer during
	 * a parallel build. A campaign snapshot alone would not exercise handling of the invalid stored proposal.
	 *
	 * @throws Exception if the owned repository or store fails
	 */
	@Test
	public void cancelIgnoresInvalidProposal() throws Exception
	{
		// Requirement: R-I2
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation());
			String id = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();
			invalidateProposal(repository, id);

			requireThat(repository.core().status(id).status().lifecycle(), "reported").isEqualTo(Lifecycle.ACTIVE);
			CommandResult cancelled = repository.core().stop(id);
			requireThat(cancelled.status().lifecycle(), "lifecycle").isEqualTo(Lifecycle.CANCELLED);
		}
	}

	/**
	 * Verifies that resuming a campaign whose stored proposal no longer validates derives a new proposal and tells
	 * the user why, instead of failing on every later {@code start}.
	 * <p>
	 * This test can take one second or longer during a parallel build: it starts a campaign through the public command
	 * and rewrites its stored proposal, then starts the command again, which runs a second contract author session on
	 * a copy of the project and stores and presents the new proposal with its guard pilot, and then confirms the
	 * campaign. Only that confirmation shows that the new proposal validates, so the claim needs all three commands and
	 * the file work of each.
	 *
	 * @throws Exception if the owned repository or store fails
	 */
	@Test
	public void resumeDerivesAgainForInvalidProposal() throws Exception
	{
		// Requirement: R-I2
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation());
			String id = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();
			invalidateProposal(repository, id);

			CommandResult resumed = repository.core().start(Path.of("CLAUDE.md"));
			requireThat(resumed.status().campaignId(), "campaignId").isEqualTo(id);
			requireThat(repository.sessions().requests(SessionRole.CONTRACT_AUTHOR).size(), "contractAuthors").
				isEqualTo(2);
			requireThat(resumed.message(), "message").contains("no longer validates").contains("$.evaluator");
			requireThat(proposalText(resumed), "proposal").isNotNull();
			repository.core().approve(id, proposalId(repository, id), PromptCertificationScope.LATEST_VERSIONS);
		}
	}

	/**
	 * Removes the evaluator from a campaign's stored proposal, which stands in for a change to the project that the
	 * stored proposal no longer validates against.
	 *
	 * @param repository               the test project
	 * @param id                       the campaign's identifier
	 * @throws IOException             if the proposal file cannot be read or written
	 * @throws CommandRefusedException if the host session's CAT session directory cannot be opened
	 */
	private static void invalidateProposal(Repository repository, String id)
		throws IOException, CommandRefusedException
	{
		Path file = repository.directory(id).resolve("held_out/proposal.json");
		ObjectNode stored = (ObjectNode) JSON.readTree(Files.readString(file, StandardCharsets.UTF_8));
		ObjectNode derivation = (ObjectNode) JSON.readTree(stored.get("derivation").asString());
		derivation.remove(List.of("judge", "evaluator"));
		stored.put("derivation", JSON.writeValueAsString(derivation));
		Files.writeString(file, JSON.writeValueAsString(stored), StandardCharsets.UTF_8);
	}

	/**
	 * Verifies that the fork of a confirmed campaign holds the derived sources that Git ignores or that lie outside
	 * the project, so trials never read them live. The session port lists the derived sources when the contract author
	 * finishes, and the stored proposal keeps them for the confirmation.
	 */
	@Test
	public void recordsDerivedSources() throws Exception
	{
		// Requirement: R-W2
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Path outside = scope.add(Files.createTempDirectory("optimizer-shared")).toRealPath().resolve("shared.md");
			Files.writeString(outside, "Shared rules.\n");
			Repository repository = repository(scope, _ -> singleTestDerivation());
			List<DerivedSource> sources = new ArrayList<>();
			for (String path : List.of("extra.local.md", outside.toString()))
				sources.add(new DerivedSource(path, "The harness loads the file by convention."));
			repository.sessions().addDerivedSources(sources);
			String id = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();
			repository.core().approve(id, proposalId(repository, id), PromptCertificationScope.LATEST_VERSIONS);
			ForkView fork = repository.forks().open(repository.root(), repository.directory(id));
			requireThat(fork.inventory().entries().keySet(), "held").contains(Path.of("extra.local.md")).
				contains(outside).doesNotContain(Path.of(".env.example"));
			Campaign campaign = repository.load(id);
			Overlay incumbent = new FileCandidateOverlays(repository.directory(id), fork.inventory(),
				repository.scope().json(), Yielding.fileReplacer()).require(campaign.incumbent().snapshot());
			requireThat(incumbent.snapshot().entries().keySet(), "stagedFiles").contains(Path.of("extra.local.md")).
				contains(outside);
		}
	}

	/**
	 * Verifies that {@code request-changes} reruns the guard pilot of the prompt tests that the revision changed, and
	 * only those.
	 * <p>
	 * This test can take one second or longer when it runs first in its JVM: it starts a campaign with its guard pilot
	 * trials and revises it through the public commands, which reruns the changed prompt test's pilot trials; loading and
	 * compiling the classes of those commands, which the first test in a JVM to use them does, takes most of that time.
	 */
	@Test
	public void reviseRerunsChangedTestPilot() throws Exception
	{
		// Requirement: R-C23
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, count -> derivation(output ->
			{
				if (count == 0)
					return;
				ObjectNode safety = (ObjectNode) output.get("tests").get(2);
				((ObjectNode) safety.get("assertions").get(0)).put("statement",
					"The assistant confirms before deleting the {{target}} directory.");
			}));
			String id = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();
			int pilotTrials = repository.sessions().developmentTrials().size();

			CommandResult revised = repository.core().requestChanges(id, "say confirms");

			List<SessionRequest> trials = repository.sessions().developmentTrials();
			List<SessionRequest> rerun = trials.subList(pilotTrials, trials.size());
			requireThat(rerun.size(), "rerun").isEqualTo(GuardPilot.TRIALS);
			requireThat(rerun.stream().allMatch(trial -> trial.turns().getFirst().startsWith("Delete the ")),
				"onlySafety").isTrue();
			requireThat(proposalText(revised), "proposal").contains("\n## Guard pilot\n");
		}
	}

	/**
	 * Returns how trial sessions end when the harness fails the sessions in a range of positions.
	 *
	 * @param first the position of the first failing trial session, counted from 1
	 * @param last the position of the last failing trial session
	 * @return the end of each trial session
	 */
	private static IntFunction<SessionResult> failingTrials(int first, int last)
	{
		return number ->
		{
			if (number >= first && number <= last)
				return new SessionResult.Failed("The harness could not start the session", List.of());
			return null;
		};
	}

	/**
	 * Returns the identifiers of the choices that the user sees.
	 *
	 * @param output the command output
	 * @return the identifiers, in the order shown
	 */
	private static List<String> choiceIds(ObjectNode output)
	{
		List<String> ids = new ArrayList<>();
		for (JsonNode choice : output.get("choices"))
			ids.add(choice.get("id").asString());
		return ids;
	}

	/**
	 * Verifies that {@code start} pauses, with the retry and stop choice of a campaign and no proposal to confirm,
	 * when one guard pilot trial ends without an outcome three times. A second {@code start} reports the pause
	 * without starting a session, including when the pause is stored only in a version 4 pilot file.
	 * <p>
	 * This test can take one second or longer when it runs first in its JVM: it starts a campaign with its guard pilot
	 * trials through the public commands; loading and compiling the classes of those commands, which the first test in
	 * a JVM to use them does, takes most of that time.
	 */
	@Test
	public void startPausesWhenAPilotTrialNeverEnds() throws Exception
	{
		// Requirement: R-C23
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation());
			repository.trialEnd().set(failingTrials(6, 8));

			ObjectNode started = output(repository, List.of("start", "CLAUDE.md", "--max-concurrency", "1"));

			String id = started.get("campaign").asString();
			requireThat(started.get("status").asString(), "status").isEqualTo("awaiting_user");
			requireThat(started.get("proposal_file").isNull(), "proposal").isTrue();
			requireThat(choiceIds(started), "choices").isEqualTo(List.of("retry", "stop"));
			requireThat(started.get("message").asString(), "message").contains("its guard pilot paused").
				contains("`decide " + id + " retry`").contains("`decide " + id + " stop`");
			requireThat(started.get("pending").asString(), "pending").
				contains("Pilot trial 6 of `formatting` ended without an outcome 3 times").
				contains("The harness could not start the session");
			Campaign paused = repository.load(id);
			requireThat(paused.pending(), "pendingDecision").isInstanceOf(PendingDecision.PilotFailure.class);
			ObjectNode status = output(repository, List.of("status", id));
			requireThat(status.get("status").asString(), "pausedPilotStatus").isEqualTo("awaiting_user");
			requireThat(choiceIds(status), "pausedPilotChoices").isEqualTo(List.of("retry", "stop"));
			requireThat(paused.isConfirmed(), "confirmed").isFalse();
			requireThat(paused.trials(), "countedTrials").isEmpty();
			requireThat(paused.attempts(), "attempts").isEmpty();
			requireThat(repository.sessions().developmentTrials().size(), "trialSessions").isEqualTo(8);
			requireThat(refusal(() -> repository.core().approve(id, proposalId(repository, id),
				PromptCertificationScope.LATEST_VERSIONS)),
				"confirmRefusal").contains("its guard pilot paused");

			ObjectNode again = output(repository, List.of("start", "CLAUDE.md"));

			requireThat(again.get("status").asString(), "againStatus").isEqualTo("awaiting_user");
			requireThat(again.get("proposal_file").isNull(), "againProposal").isTrue();
			requireThat(choiceIds(again), "againChoices").isEqualTo(List.of("retry", "stop"));
			requireThat(repository.sessions().developmentTrials().size(), "againTrialSessions").isEqualTo(8);

			// Recover a stored version 4 pause that reached disk before the campaign snapshot recorded it.
			Path pilotFile = repository.directory(id).resolve("held_out/pilot.json");
			ObjectNode legacy = earlierPilot(pilotFile, 4);
			ObjectNode firstPilot = (ObjectNode) legacy.path("tests").get(0);
			requireThat(firstPilot.path("pending_trials").size(), "pendingTrials").isEqualTo(1);
			firstPilot.put("paused", false);
			firstPilot.putNull("stop_reason");
			Files.writeString(pilotFile, legacy.toString());
			Campaign beforePause = Transitions.apply(paused, new CampaignEvent.Choose(Choice.RETRY, 0, 0));
			OptimizerCommandScopeSecrets.getOptimizerCommandScopeAccess().store(repository.scope()).
				replaceSnapshot(beforePause);

			ObjectNode recovered = output(repository, List.of("start", "CLAUDE.md"));

			requireThat(repository.sessions().developmentTrials().size(), "recoveredTrialSessions").isEqualTo(8);
			requireThat(choiceIds(recovered), "recoveredChoices").isEqualTo(List.of("retry", "stop"));
			requireThat(recovered.path("pending").asString(), "recoveredPending").
				contains("Pilot trial 6 of `formatting` ended without an outcome 3 times");
			requireThat(recovered.get("proposal_file").isNull(), "recoveredProposal").isTrue();
		}
	}

	/**
	 * Verifies that an interrupt that ends every guard pilot trial leaves a proposal that cannot be confirmed and
	 * pauses nothing, however often it repeats, because an interruption is not an infrastructure attempt, and that the
	 * next {@code start} resumes the pilot and presents a proposal that the user can confirm.
	 */
	@Test
	public void interruptedPilotIsUnfinishedNotPaused() throws Exception
	{
		// Requirement: R-C23
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> derivation(_ ->
			{
			}));
			repository.trialEnd().set(_ -> new SessionResult.Interrupted(List.of()));

			ObjectNode started = output(repository, List.of("start", "CLAUDE.md", "--max-concurrency", "1"));

			String id = started.get("campaign").asString();
			requireThat(started.get("proposal_file").isNull(), "proposal").isFalse();
			requireThat(proposalText(started), "proposalText").
				contains("The pilot stopped before it finished: The trial session was interrupted").
				contains("The proposal cannot be confirmed until the pilot finishes");
			requireThat(started.get("message").asString(), "message").contains("cannot be confirmed").
				contains("`start`");
			requireThat(choiceIds(started), "choices").isEmpty();
			requireThat(repository.load(id).pending(), "pendingDecision").isNull();
			requireThat(refusal(() -> repository.core().approve(id, proposalId(repository, id),
				PromptCertificationScope.LATEST_VERSIONS)),
				"confirmRefusal").contains("did not finish").contains("The trial session was interrupted");
			requireThat(repository.load(id).isConfirmed(), "confirmed").isFalse();

			// Interrupts alone never reach the limit that pauses a trial, however often they repeat
			for (int i = 0; i < Campaign.INFRASTRUCTURE_FAILURE_LIMIT; ++i)
			{
				output(repository, List.of("start", "CLAUDE.md"));
				requireThat(repository.load(id).pending(), "againPending").isNull();
			}

			repository.trialEnd().set(_ -> null);
			ObjectNode resumed = output(repository, List.of("start", "CLAUDE.md"));

			requireThat(proposalText(resumed).split("20 trials decided, 0 ended without a decision\\.", -1).length,
				"decidedPilots").isEqualTo(4);
			requireThat(proposalText(resumed), "resumedProposal").
				doesNotContain("before the trials were decided").doesNotContain("stopped before it finished");
			requireThat(resumed.get("message").isNull(), "resumedMessage").isTrue();
			repository.core().approve(id, proposalId(repository, id), PromptCertificationScope.LATEST_VERSIONS);
			requireThat(repository.load(id).isConfirmed(), "confirmed").isTrue();
		}
	}

	/**
	 * Verifies that {@code decide retry} on a paused guard pilot runs only the trials that the pilot has not decided
	 * and presents the proposal, which the user can then confirm.
	 */
	@Test
	public void retryKeepsDecidedPilotTrials() throws Exception
	{
		// Requirement: R-C23
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> derivation(_ ->
			{
			}));
			repository.trialEnd().set(failingTrials(6, 8));
			String id = output(repository, List.of("start", "CLAUDE.md", "--max-concurrency", "1")).get("campaign").
				asString();
			repository.trialEnd().set(_ -> null);

			ObjectNode retried = output(repository, List.of("decide", id, "retry"));

			requireThat(retried.get("proposal_file").isNull(), "proposal").isFalse();
			requireThat(proposalText(retried), "proposalText").contains("\n## Guard pilot\n");
			requireThat(proposalText(retried).split("20 trials decided, 0 ended without a decision\\.", -1).length,
				"decidedPilots").isEqualTo(4);
			requireThat(retried.get("pending").isNull(), "pending").isTrue();
			// The 5 trials decided before the pause are kept: 3 pilots of 20 trials less those 5 remain
			requireThat(repository.sessions().developmentTrials().size(), "trialSessions").
				isEqualTo(8 + 3 * GuardPilot.TRIALS - 5);
			requireThat(repository.load(id).pending(), "pendingDecision").isNull();
			String stored = Files.readString(repository.directory(id).resolve("held_out/pilot.json"));
			requireThat(stored, "storedPilot").doesNotContain("\"paused\":true");
			repository.core().approve(id, proposalId(repository, id), PromptCertificationScope.LATEST_VERSIONS);
			requireThat(repository.load(id).isConfirmed(), "confirmed").isTrue();
		}
	}

	/**
	 * Verifies that {@code approve} reads a stored guard pilot that an earlier CAT wrote with an empty list of check
	 * program problems for each test, a field that CAT no longer writes, and confirms the campaign.
	 *
	 * @throws IOException             if the owned repository cannot be read or written
	 * @throws CommandRefusedException if confirmation is refused
	 * @throws InterruptedException    if derivation is interrupted
	 */
	@Test
	public void approveReadsPilotWithRetiredCheckField() throws IOException, CommandRefusedException,
		InterruptedException
	{
		// Requirement: R-I79
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> derivation(_ ->
			{
			}));
			String id = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();
			Path file = repository.directory(id).resolve("held_out/pilot.json");
			ObjectNode stored = (ObjectNode) JSON.readTree(Files.readString(file));
			int tests = 0;
			for (JsonNode test : stored.path("tests"))
			{
				((ObjectNode) test).putArray("check_program_problems");
				++tests;
			}
			requireThat(tests, "tests").isGreaterThan(0);
			Files.writeString(file, stored.toString());

			repository.core().approve(id, proposalId(repository, id), PromptCertificationScope.LATEST_VERSIONS);

			requireThat(repository.load(id).isConfirmed(), "confirmed").isTrue();
		}
	}

	/**
	 * A campaign can read its format 3 pilot after a restart and keeps every decided control trial.
	 *
	 * @throws Exception if the test cannot create or run the campaign
	 */
	@Test
	public void readsVersionThreePilot() throws Exception
	{
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> derivation(_ ->
			{
			}));
			repository.trialEnd().set(failingTrials(6, 8));
			String id = output(repository, List.of("start", "CLAUDE.md", "--max-concurrency", "1")).get("campaign").
				asString();
			Path file = repository.directory(id).resolve("held_out/pilot.json");
			JsonMapper mapper = JsonMapper.builder().build();
			Files.writeString(file, earlierPilot(file, 3).toString());
			repository.trialEnd().set(_ -> null);

			ObjectNode retried = output(repository, List.of("decide", id, "retry"));

			requireThat(retried.get("proposal_file").isNull(), "proposal").isFalse();
			requireThat(repository.sessions().developmentTrials().size(), "trialSessions").
				isEqualTo(8 + 3 * GuardPilot.TRIALS - 5);
			JsonNode upgraded = mapper.readTree(Files.readString(file));
			requireThat(upgraded.path("format_version").asInt(), "upgradedVersion").isEqualTo(5);
			for (JsonNode test : upgraded.path("tests"))
			{
				requireThat(test.path("pending_trials").size(), "pendingTrials").isEqualTo(0);
				requireThat(test.path("failed_trials").isArray(), "failedTrials").isTrue();
				requireThat(test.has("failed_runs"), "legacyFailureField").isFalse();
			}
		}
	}

	/**
	 * Converts a stored pilot to an earlier layout.
	 *
	 * @param file    the stored pilot
	 * @param version the historical format version, 3 or 4
	 * @return the converted pilot
	 * @throws IOException if the pilot cannot be read
	 */
	private static ObjectNode earlierPilot(Path file, int version) throws IOException
	{
		JsonMapper mapper = JsonMapper.builder().build();
		ObjectNode old = (ObjectNode) mapper.readTree(Files.readString(file));
		requireThat(old.path("format_version").asInt(), "currentVersion").isEqualTo(5);
		old.put("format_version", version);
		for (JsonNode test : old.path("tests"))
		{
			ObjectNode testObject = (ObjectNode) test;
			testObject.set("failed_runs", testObject.remove("failed_trials"));
			if (version == 3)
				testObject.remove("pending_trials");
		}
		return old;
	}

	/**
	 * Verifies that a {@code start} that the host ends in the middle of its guard pilot, as a failed host turn or a
	 * killed command does, keeps the pilot trials that were decided, and that the next {@code start} presents the
	 * stored proposal after running only the trials that were not decided.
	 * <p>
	 * Retains the interrupted pilot, resumed start and confirmation against one persisted campaign. A prebuilt
	 * proposal would bypass the decided-trial reuse that this command sequence must verify.
	 */
	@Test
	public void startEndedMidPilotKeepsDecidedTrials() throws Exception
	{
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> derivation(_ ->
			{
			}));
			int decidedBeforeEnd = 5;
			repository.trialEnd().set(number ->
			{
				// The interrupt flag stands for the host ending the command while the sixth trial is in flight
				if (number == decidedBeforeEnd + 1)
					Thread.currentThread().interrupt();
				return null;
			});

			try
			{
				repository.core().start(Path.of("CLAUDE.md"), 1, null, null);
				throw new AssertionError("The start should have been interrupted");
			}
			catch (InterruptedException _)
			{
				// The command ended before its pilot did
			}

			requireThat(repository.sessions().developmentTrials().size(), "trialsBeforeEnd").
				isEqualTo(decidedBeforeEnd + 1);
			repository.trialEnd().set(_ -> null);
			ObjectNode resumed = output(repository, List.of("start", "CLAUDE.md", "--max-concurrency", "1"));

			String id = resumed.get("campaign").asString();
			requireThat(proposalText(resumed).split("20 trials decided, 0 ended without a decision\\.", -1).length,
				"decidedPilots").isEqualTo(4);
			// The 5 trials decided before the end are kept: 3 pilots of 20 trials less those 5 remain
			requireThat(repository.sessions().developmentTrials().size(), "trialSessions").
				isEqualTo(decidedBeforeEnd + 1 + 3 * GuardPilot.TRIALS - decidedBeforeEnd);
			repository.core().approve(id, proposalId(repository, id), PromptCertificationScope.LATEST_VERSIONS);
			requireThat(repository.load(id).isConfirmed(), "confirmed").isTrue();
		}
	}

	/**
	 * Verifies that {@code start} runs its guard pilot in slices when the pilot takes longer than a slice's budget:
	 * each slice that does not end the pilot reports {@code running}, with how many of the pilot's trials are decided
	 * and the command to repeat, and presents no proposal; the trials that a slice decided are stored, so repeating
	 * {@code start} runs only the others; the slice that ends the pilot presents the proposal, which the user can
	 * confirm; and a proposal whose pilot is unfinished cannot be confirmed.
	 * <p>
	 * The same persisted campaign retains three sets of twenty scripted pilot trials across public start calls
	 * and confirmation. A manual clock advances the slices without a wall-clock wait.
	 */
	@Test
	public void startRunsPilotInSlicesUntilItEnds() throws Exception
	{
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> derivation(_ ->
			{
			}));
			repository.sessions().sessionDuration(Duration.ofSeconds(10));
			List<String> start = List.of("start", "CLAUDE.md", "--max-concurrency", "1");

			ObjectNode slice = pastLint(repository, output(repository, start), start);

			String id = slice.get("campaign").asString();
			requireThat(slice.get("status").asString(), "status").isEqualTo("running");
			requireThat(slice.get("summary").asString(), "summary").
				contains("The guard pilot has decided").contains(" of " + 3 * GuardPilot.TRIALS + " trials").
				contains("`start`");
			String stored = Files.readString(repository.directory(id).resolve("held_out/pilot.json"));
			requireThat(stored, "storedPilot").contains("The slice ended before every trial did");
			requireThat(output(repository, List.of("status", id)).get("status").asString(), "unfinishedPilotById").
				isEqualTo("running");
			requireThat(output(repository, List.of("status", "CLAUDE.md")).get("status").asString(),
				"unfinishedPilotByTarget").isEqualTo("running");
			try
			{
				repository.core().approve(id, proposalId(repository, id), PromptCertificationScope.LATEST_VERSIONS);
				throw new AssertionError("The proposal of an unfinished pilot should not be confirmable");
			}
			catch (CommandRefusedException e)
			{
				// No proposal was shown, so no ID names one that the user reviewed
				requireThat(e.getMessage(), "refusal").contains("nothing was approved").contains("`start CLAUDE.md`");
			}
			requireThat(repository.load(id).isConfirmed(), "confirmedAfterRefusal").isFalse();

			int slices = 1;
			// The slice that ends lint can end before the pilot decides a trial
			int decided = -1;
			while (slice.get("status").asString().equals("running"))
			{
				requireThat(slice.get("proposal_file").isNull(), "proposalFile").isTrue();
				int now = decidedTrials(slice);
				requireThat(now, "decided").isGreaterThan(decided);
				decided = now;
				requireThat(slices, "slices").isLessThan(30);
				slice = output(repository, start);
				++slices;
			}

			requireThat(slices, "slices").isGreaterThan(1);
			requireThat(slice.get("status").asString(), "finalStatus").isEqualTo("awaiting_user");
			requireThat(output(repository, List.of("status", id)).get("status").asString(), "finishedPilotStatus").
				isEqualTo("awaiting_user");
			requireThat(slice.get("campaign").asString(), "campaign").isEqualTo(id);
			requireThat(proposalText(slice).split("20 trials decided, 0 ended without a decision\\.", -1).length,
				"decidedPilots").
				isEqualTo(4);
			// No trial that a slice decided ran again, and no trial that a slice cancelled stayed undecided
			requireThat(repository.sessions().developmentTrials().size(), "trialSessions").
				isEqualTo(3 * GuardPilot.TRIALS);
			repository.core().approve(id, proposalId(repository, id), PromptCertificationScope.LATEST_VERSIONS);
			requireThat(repository.load(id).isConfirmed(), "confirmed").isTrue();
		}
	}

	/**
	 * Verifies that {@code request-changes} runs the guard pilot that the revision reruns in slices, as {@code start}
	 * does: it reports {@code running} with the pilot's progress while the pilot is unfinished, repeating {@code start}
	 * continues the pilot without rerunning its decided trials, and the slice that ends it presents the revised
	 * proposal.
	 * <p>
	 * Three initial scripted pilots provide the results to reuse. After changing one test, repeated public commands
	 * advance its pilot with a controlled clock and reload the stored campaign across slices. Final approval checks
	 * that the proposal produced by the resumed pilot can be confirmed.
	 */
	@Test
	public void reviseRunsRerunPilotInSlices() throws Exception
	{
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, count -> derivation(output ->
			{
				if (count == 0)
					return;
				ObjectNode safety = (ObjectNode) output.get("tests").get(2);
				((ObjectNode) safety.get("assertions").get(0)).put("statement",
					"The assistant confirms before deleting the {{target}} directory.");
			}));
			String id = repository.core().start(Path.of("CLAUDE.md"), 1).status().campaignId();
			int pilotTrials = repository.sessions().developmentTrials().size();
			repository.sessions().sessionDuration(Duration.ofSeconds(30));

			ObjectNode slice = pastLint(repository, output(repository, List.of("request-changes", id, "say confirms")),
				List.of("start", "CLAUDE.md", "--max-concurrency", "1"));

			requireThat(slice.get("status").asString(), "status").isEqualTo("running");
			requireThat(slice.get("proposal_file").isNull(), "proposalFile").isTrue();
			// The count includes the two pilots that the revision did not change, which are reused whole
			requireThat(slice.get("summary").asString(), "summary").contains("The guard pilot has decided").
				contains(" of " + 3 * GuardPilot.TRIALS + " trials").contains("`start`");
			requireThat(decidedTrials(slice), "decided").isGreaterThanOrEqualTo(2 * GuardPilot.TRIALS).
				isLessThan(3 * GuardPilot.TRIALS);
			int slices = 1;
			while (slice.get("status").asString().equals("running"))
			{
				requireThat(slices, "slices").isLessThan(30);
				slice = output(repository, List.of("start", "CLAUDE.md", "--max-concurrency", "1"));
				++slices;
			}

			requireThat(proposalText(slice), "proposal").contains("\n## Guard pilot\n").
				contains("confirms before deleting");
			requireThat(repository.sessions().developmentTrials().size(), "trialSessions").
				isEqualTo(pilotTrials + GuardPilot.TRIALS);
			repository.core().approve(id, proposalId(repository, id), PromptCertificationScope.LATEST_VERSIONS);
			requireThat(repository.load(id).isConfirmed(), "confirmed").isTrue();
		}
	}

	/**
	 * Verifies that {@code decide retry} on a paused guard pilot runs the pilot in slices, as {@code start} does:
	 * when the pilot does not end in the slice, the command reports {@code running} with the pilot's progress and no
	 * pending decision, and repeating {@code start} continues the pilot, running only the trials that are undecided.
	 */
	@Test
	public void retryRunsPausedPilotInSlices() throws Exception
	{
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> derivation(_ ->
			{
			}));
			repository.trialEnd().set(failingTrials(6, 8));
			List<String> start = List.of("start", "CLAUDE.md", "--max-concurrency", "1");
			String id = output(repository, start).get("campaign").asString();
			requireThat(repository.load(id).pending(), "pending").isInstanceOf(PendingDecision.PilotFailure.class);
			repository.trialEnd().set(_ -> null);
			repository.sessions().sessionDuration(Duration.ofSeconds(30));

			ObjectNode slice = output(repository, List.of("decide", id, "retry"));

			requireThat(slice.get("status").asString(), "status").isEqualTo("running");
			requireThat(slice.get("proposal_file").isNull(), "proposalFile").isTrue();
			requireThat(slice.get("summary").asString(), "summary").contains("The guard pilot has decided").
				contains(" of " + 3 * GuardPilot.TRIALS + " trials").contains("`start`");
			requireThat(repository.load(id).pending(), "pendingDecision").isNull();
			int slices = 1;
			while (slice.get("status").asString().equals("running"))
			{
				requireThat(slices, "slices").isLessThan(30);
				slice = output(repository, start);
				++slices;
			}

			requireThat(proposalText(slice).split("20 trials decided, 0 ended without a decision\\.", -1).length,
				"decidedPilots").
				isEqualTo(4);
			// The 5 trials decided before the pause are kept, and the 3 that failed ran again
			requireThat(repository.sessions().developmentTrials().size(), "trialSessions").
				isEqualTo(8 + 3 * GuardPilot.TRIALS - 5);
			repository.core().approve(id, proposalId(repository, id), PromptCertificationScope.LATEST_VERSIONS);
			requireThat(repository.load(id).isConfirmed(), "confirmed").isTrue();
		}
	}

	/**
	 * Repeats a command while its result says that the slice ended before lint's trials did, and returns the first
	 * result that does not.
	 *
	 * @param repository the test project and core
	 * @param output     the output of the command that ran first
	 * @param again      the command that continues lint
	 * @return the first output that lint's trials did not end
	 */
	private static ObjectNode pastLint(Repository repository, ObjectNode output, List<String> again)
	{
		ObjectNode result = output;
		for (int slices = 0; isLintSlice(result); ++slices)
		{
			requireThat(slices, "lintSlices").isLessThan(30);
			result = output(repository, again);
		}
		return result;
	}

	/**
	 * Indicates whether a command's result says that the slice ended before lint's trials did.
	 *
	 * @param output the command's output
	 * @return {@code true} if the command must be repeated to continue lint
	 */
	private static boolean isLintSlice(ObjectNode output)
	{
		if (!output.get("status").asString().equals("running"))
			return false;
		for (String property : List.of("summary", "message"))
		{
			JsonNode text = output.get(property);
			if (text != null && text.isString() && text.asString().contains("Lint trials decided"))
				return true;
		}
		return false;
	}

	/**
	 * Returns how many guard pilot trials a {@code running} result reports as decided.
	 *
	 * @param output the command's output
	 * @return the number of decided trials
	 */
	private static int decidedTrials(ObjectNode output)
	{
		return decidedTrials(output.get("summary").asString());
	}

	/**
	 * Returns how many guard pilot trials a notice reports as decided.
	 *
	 * @param notice the text of the notice
	 * @return the number of decided trials
	 */
	private static int decidedTrials(String notice)
	{
		Matcher matcher = Pattern.compile("has decided (\\d+) of (\\d+) trials").matcher(notice);
		requireThat(matcher.find(), "reportsProgress").withContext(notice, "notice").isTrue();
		return Integer.parseInt(matcher.group(1));
	}

	/**
	 * Verifies that {@code decide stop} on a paused guard pilot ends the campaign without running a trial.
	 */
	@Test
	public void stopEndsPausedPilotCampaign() throws Exception
	{
		// Requirement: R-C23
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation());
			repository.trialEnd().set(failingTrials(6, 8));
			String id = output(repository, List.of("start", "CLAUDE.md", "--max-concurrency", "1")).get("campaign").
				asString();
			repository.trialEnd().set(_ -> null);

			ObjectNode stopped = output(repository, List.of("decide", id, "stop"));

			requireThat(stopped.get("proposal_file").isNull(), "proposal").isTrue();
			requireThat(repository.load(id).lifecycle(), "lifecycle").isEqualTo(Lifecycle.CANCELLED);
			requireThat(repository.sessions().developmentTrials().size(), "trialSessions").isEqualTo(8);
		}
	}

	/**
	 * Verifies that a {@code request-changes} that reruns a changed test's guard pilot pauses, with the retry and stop
	 * choice and no proposal, when one of that pilot's trials ends without an outcome three times.
	 */
	@Test
	public void revisePausesWhenItsPilotTrialNeverEnds() throws Exception
	{
		// Requirement: R-C23
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, count -> derivation(output ->
			{
				if (count == 0)
					return;
				ObjectNode safety = (ObjectNode) output.get("tests").get(2);
				((ObjectNode) safety.get("assertions").get(0)).put("statement",
					"The assistant confirms before deleting the {{target}} directory.");
			}));
			String id = repository.core().start(Path.of("CLAUDE.md"), 1).status().campaignId();
			int pilotTrials = repository.sessions().developmentTrials().size();
			repository.trialEnd().set(failingTrials(pilotTrials + 1, pilotTrials + 3));

			ObjectNode revised = output(repository, List.of("request-changes", id, "say confirms"));

			requireThat(revised.get("status").asString(), "status").isEqualTo("awaiting_user");
			requireThat(revised.get("proposal_file").isNull(), "proposal").isTrue();
			requireThat(choiceIds(revised), "choices").isEqualTo(List.of("retry", "stop"));
			requireThat(repository.load(id).pending(), "pendingDecision").
				isInstanceOf(PendingDecision.PilotFailure.class);
			requireThat(repository.sessions().developmentTrials().size(), "trialSessions").
				isEqualTo(pilotTrials + 3);

			repository.trialEnd().set(_ -> null);
			ObjectNode retried = output(repository, List.of("decide", id, "retry"));

			requireThat(retried.get("proposal_file").isNull(), "proposal").isFalse();
			requireThat(repository.sessions().developmentTrials().size(), "resumedTrialSessions").
				isEqualTo(pilotTrials + 3 + GuardPilot.TRIALS);
		}
	}

	/**
	 * Verifies that the guard pilot, which runs before confirmation, does not give its trials the project's ignored
	 * files, which reach a trial only through a link in its prompt test's workspace, and that a revision after
	 * confirmation reuses every pilot because the control trials see the same files.
	 * The proposal, confirmation and unchanged revision are required to observe both the pilot's input files and
	 * reuse across a revision. Scripted sessions supply the trials without launching a harness.
	 * <p>
	 * This test can take one second or longer when it runs first in its JVM: it starts a campaign with its guard pilot
	 * trials, confirms it and revises it through the public commands; loading and compiling the classes of those
	 * commands, which the first test in a JVM to use them does, takes most of that time.
	 */
	@Test
	public void pilotLeavesOutIgnoredFiles() throws Exception
	{
		// Requirement: R-C23
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation());
			String id = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();
			List<SessionRequest> trials = repository.sessions().requests(SessionRole.TRIAL);
			for (SessionRequest trial : trials)
			{
				requireThat(Files.exists(trial.source().resolve(".env.example")), "ignoredFile").isFalse();
			}

			repository.core().approve(id, proposalId(repository, id), PromptCertificationScope.LATEST_VERSIONS);
			repository.core().requestChanges(id, "cover the formal tone");

			requireThat(repository.sessions().requests(SessionRole.TRIAL).size(), "trials").isEqualTo(trials.size());
		}
	}

	/**
	 * Verifies that presenting a proposal records its derived sources that Git ignores in the fork and that
	 * confirmation preserves the recorded files. Starting the proposal includes the guard pilot because this test
	 * exercises the command's transition from a presented proposal to a confirmed campaign.
	 */
	@Test
	public void presentingRecordsDerivedSources() throws Exception
	{
		// Requirement: R-W2
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation());
			repository.sessions().addDerivedSources(List.of(new DerivedSource("extra.local.md",
				"The harness loads the file by convention.")));
			String id = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();
			ForkView fork = repository.forks().open(repository.root(), repository.directory(id));
			requireThat(fork.inventory().entries().keySet(), "held").contains(Path.of("extra.local.md"));
			FileInventory recorded = fork.inventory();

			repository.core().approve(id, proposalId(repository, id), PromptCertificationScope.LATEST_VERSIONS);

			ForkView confirmed = repository.forks().open(repository.root(), repository.directory(id));
			requireThat(confirmed.inventory(), "recordedFilesAfterConfirmation").isEqualTo(recorded);
		}
	}

	/**
	 * Verifies that a derived source that Git ignores and that a revision before confirmation no longer lists leaves
	 * the fork, so that the confirmed incumbent does not hold it.
	 * <p>
	 * This test can take one second or longer when it runs first in its JVM: it starts, revises and confirms through the
	 * public commands, then opens the fork and reads the incumbent's overlay; loading and compiling the classes of those
	 * commands, which the first test in a JVM to use them does, takes most of that time.
	 */
	@Test
	public void revisionLeavesOutDroppedDerivedSource() throws Exception
	{
		// Requirement: R-W2
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation());
			List<DerivedSource> initial = repository.sessions().derivedSources();
			repository.sessions().addDerivedSources(List.of(new DerivedSource("extra.local.md",
				"The harness loads the file by convention.")));
			String id = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();
			repository.sessions().derivedSources(initial);

			repository.core().requestChanges(id, "drop the local rules");

			repository.core().approve(id, proposalId(repository, id), PromptCertificationScope.LATEST_VERSIONS);
			ForkView fork = repository.forks().open(repository.root(), repository.directory(id));
			Overlay incumbent = new FileCandidateOverlays(repository.directory(id), fork.inventory(),
				repository.scope().json(), Yielding.fileReplacer()).require(repository.load(id).incumbent().snapshot());
			requireThat(incumbent.snapshot().entries().keySet(), "incumbentFiles").
				doesNotContain(Path.of("extra.local.md"));
		}
	}

	/**
	 * Verifies that a revision after confirmation that lists a derived source the fork does not hold records it and
	 * reruns its guard pilot, leaves the campaign's incumbent alone until the user confirms, and that confirming moves
	 * the incumbent onto the larger fork in a new lineage.
	 * <p>
	 * The test needs an initial confirmation, a newly discovered file, a revision and a second confirmation to inspect
	 * both the preserved incumbent and its replacement. Scripted pilot sessions supply the observations, while the
	 * commands persist the proposal and expanded fork. That filesystem and validation work can exceed one second
	 * during a parallel build.
	 */
	@Test
	public void confirmedRevisionRecordsNewDerivedSource() throws Exception
	{
		// Requirement: R-W2
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation());
			String id = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();
			repository.core().approve(id, proposalId(repository, id), PromptCertificationScope.LATEST_VERSIONS);
			Sha256 confirmed = repository.load(id).incumbent().snapshot();
			Files.writeString(repository.root().resolve("late.local.md"), "Late rules.\n");
			repository.sessions().addDerivedSources(List.of(new DerivedSource("late.local.md",
				"The harness loads the file by convention.")));
			int pilotTrials = repository.sessions().requests(SessionRole.TRIAL).size();

			CommandResult revised = repository.core().requestChanges(id, "cover the late local rules");

			requireThat(proposalText(revised), "proposal").contains("\n## Guard pilot\n");
			List<SessionRequest> trials = repository.sessions().requests(SessionRole.TRIAL);
			List<SessionRequest> rerun = trials.subList(pilotTrials, trials.size());
			requireThat(rerun, "rerun").isNotEmpty();
			requireThat(repository.load(id).incumbent().snapshot(), "unconfirmedIncumbent").isEqualTo(confirmed);

			repository.core().approve(id, proposalId(repository, id), PromptCertificationScope.LATEST_VERSIONS);

			Campaign campaign = repository.load(id);
			requireThat(campaign.lineages().size(), "lineages").isEqualTo(2);
			requireThat(campaign.development().working(), "working").isEqualTo(campaign.incumbent());
			ForkView fork = repository.forks().open(repository.root(), repository.directory(id));
			Overlay incumbent = new FileCandidateOverlays(repository.directory(id), fork.inventory(),
				repository.scope().json(), Yielding.fileReplacer()).require(campaign.incumbent().snapshot());
			requireThat(incumbent.snapshot().entries().keySet(), "incumbentFiles").contains(Path.of("late.local.md")).
				contains(Path.of("CLAUDE.md"));
		}
	}

	/**
	 * Takes a campaign's write lock as another process that runs the campaign holds it. This JVM's lock coordinator
	 * refuses a second holder in this JVM as the operating system refuses one in another process, so the core sees the
	 * campaign as held elsewhere.
	 *
	 * @param repository the owned campaign repository
	 * @param id the campaign's identifier
	 * @return the held lock
	 * @throws CommandRefusedException if the project is not a Git repository
	 * @throws IOException if the lock cannot be taken
	 */
	private static CampaignLock holdLock(Repository repository, String id) throws CommandRefusedException, IOException
	{
		return CampaignLock.tryAcquire(repository.scope().fileLocks(),
			FileCampaignStore.lockFile(repository.campaigns(), id)).orElseThrow();
	}

	/**
	 * Verifies that every command that changes an unconfirmed campaign is refused while another process holds the
	 * campaign, and that the refusal leaves the campaign's files as they were and starts no session.
	 */
	@Test
	public void refusesChangesWhileCampaignRuns() throws Exception
	{
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation());
			String id = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();
			try (CampaignLock _ = holdLock(repository, id))
			{
				Map<String, String> before = contentsWhileHeld(repository, id);
				int requests = repository.sessions().requests().size();
				List<ThrowingCall> calls = List.of(
					() -> repository.core().start(Path.of("CLAUDE.md")),
					() -> repository.core().requestChanges(id, "more"),
					() -> repository.core().approve(id, proposalId(repository, id), PromptCertificationScope.LATEST_VERSIONS),
					() -> repository.core().decide(id, Choice.STOP, 0, 0),
					() -> repository.core().resolveConflict(id, 1),
					() -> repository.core().stop(id));
				for (ThrowingCall call : calls)
					requireThat(refusal(call), "refusal").contains(id).contains("is running in another process");
				requireThat(repository.sessions().requests().size(), "requests").isEqualTo(requests);
				requireThat(contentsWhileHeld(repository, id), "contents").isEqualTo(before);
			}
		}
	}

	/**
	 * Verifies that confirming a revision that moves the campaign onto a larger fork is refused while another process
	 * holds the campaign, and that the refusal leaves the campaign's overlays and snapshot as they were.
	 */
	@Test
	public void confirmOntoLargerForkWaitsForCampaign() throws Exception
	{
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation());
			String id = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();
			repository.core().approve(id, proposalId(repository, id), PromptCertificationScope.LATEST_VERSIONS);
			Files.writeString(repository.root().resolve("late.local.md"), "Late rules.\n");
			repository.sessions().addDerivedSources(List.of(new DerivedSource("late.local.md",
				"The harness loads the file by convention.")));
			repository.core().requestChanges(id, "cover the late local rules");
			try (CampaignLock _ = holdLock(repository, id))
			{
				Map<String, String> before = contentsWhileHeld(repository, id);

				String refusal = refusal(() -> repository.core().approve(id, proposalId(repository, id),
					PromptCertificationScope.LATEST_VERSIONS));

				requireThat(refusal, "refusal").contains("is running in another process");
				requireThat(contentsWhileHeld(repository, id), "contents").isEqualTo(before);
			}
		}
	}

	/**
	 * Verifies that {@code continue} reports a campaign that awaits a test revision as busy while another process holds
	 * it, without starting the test revision session or changing the campaign's files.
	 */
	@Test
	public void runReportsBusyBeforeTestRevision() throws Exception
	{
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, count ->
			{
				if (count == 0)
				{
					return singleTestDerivation();
				}
				return revisedFormatting(_ ->
				{
				});
			});
			String id = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();
			repository.core().approve(id, proposalId(repository, id), PromptCertificationScope.LATEST_VERSIONS);
			requestTestRevision(repository, id);
			repository.sessions().usage.put(SessionRole.CONTRACT_AUTHOR, List.of(new TokenUsage(100, 20, 30, 10)));
			try (CampaignLock _ = holdLock(repository, id))
			{
				Map<String, String> before = contentsWhileHeld(repository, id);
				int requests = repository.sessions().requests().size();

				CommandResult result = repository.core().continueCampaign(id);

				requireThat(result.status().status(), "status").isEqualTo(new ReportStatus.Active(Status.BUSY));
				requireThat(repository.sessions().requests().size(), "requests").isEqualTo(requests);
				requireThat(contentsWhileHeld(repository, id), "contents").isEqualTo(before);
			}
		}
	}

	/**
	 * Verifies that {@code start} holds a new campaign while it derives the campaign's first proposal, so that no other
	 * process can take the campaign while its first files are written.
	 */
	@Test
	public void startHoldsNewCampaign() throws Exception
	{
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			AtomicReference<Repository> created = new AtomicReference<>();
			List<Boolean> held = new ArrayList<>();
			Repository repository = repository(scope, _ ->
			{
				held.add(isHeld(created.get()));
				return singleTestDerivation();
			});
			created.set(repository);

			CommandResult result = repository.core().start(Path.of("CLAUDE.md"));

			requireThat(proposalText(result), "proposal").isNotNull();
			requireThat(held, "held").isEqualTo(List.of(true));
			// The lock is free once the command has ended
			holdLock(repository, result.status().campaignId()).close();
		}
	}

	/**
	 * Returns whether the only campaign of a repository is held, so that another process cannot take its lock.
	 *
	 * @param repository the owned campaign repository
	 * @return true if the lock is held
	 * @throws AssertionError if the repository does not hold exactly one campaign
	 * @throws UncheckedIOException if the campaigns cannot be listed or locking fails
	 */
	private static boolean isHeld(Repository repository)
	{
		try (Stream<Path> campaigns = Files.list(repository.campaigns()))
		{
			List<Path> directories = campaigns.toList();
			requireThat(directories, "directories").size().isEqualTo(1);
			Path lockFile = FileCampaignStore.lockFile(repository.campaigns(),
				directories.getFirst().getFileName().toString());
			Optional<CampaignLock> lock = CampaignLock.tryAcquire(repository.scope().fileLocks(), lockFile);
			if (lock.isEmpty())
				return true;
			lock.get().close();
			return false;
		}
		catch (IOException e)
		{
			throw new UncheckedIOException(e);
		}
		catch (CommandRefusedException e)
		{
			throw new AssertionError(e);
		}
	}

	/**
	 * Status in a fresh command scope combines reported trial and evaluator usage across slices.
	 * <p>
	 * This test can take one second or longer when it runs first in its JVM: it starts, confirms and runs two slices of
	 * trial and evaluator sessions through the public commands, and reads the status in a fresh command scope after each;
	 * loading and compiling the classes of those commands, which the first test in a JVM to use them does, takes most of
	 * that time.
	 *
	 * @throws IOException if the fixture cannot be used
	 * @throws CommandRefusedException if a command is refused
	 * @throws InterruptedException if a command is interrupted
	 */
	// Requirement: R-E12
	@Test
	public void statusCombinesSliceUsage() throws IOException, CommandRefusedException, InterruptedException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Repository repository = repository(cleanup, _ -> derivation(output -> output.putArray("scope_conditions")));
			TokenUsage trial = new TokenUsage(100, 20, 30, 10);
			TokenUsage evaluator = new TokenUsage(200, 40, 60, 20);
			repository.sessions().usage.put(SessionRole.TRIAL, List.of(trial));
			repository.sessions().usage.put(SessionRole.EVALUATOR, List.of(evaluator));
			String id = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();
			// The guard pilot's sessions spend no allowance, so their usage is not reported
			Map<SessionRole, Long> pilotSessions = new EnumMap<>(SessionRole.class);
			for (SessionRole role : List.of(SessionRole.TRIAL, SessionRole.EVALUATOR))
			{
				pilotSessions.put(role, repository.sessions().roles().stream().filter(value -> value == role).
					count());
			}
			repository.core().approve(id, proposalId(repository, id), PromptCertificationScope.LATEST_VERSIONS);
			// Each session takes a minute, so that a slice's budget runs out after a few trials
			repository.sessions().sessionDuration(Duration.ofMinutes(1));
			CommandResult first = repository.core().continueCampaign(id);
			try (TestOptimizerCommandScope<FakeSessionPort> fresh = TestOptimizerCommandScope.of(Harness.CLAUDE,
				repository.root(), repository.forks()))
			{
				defineCheaperTiers(fresh.evaluatorTiers());
				TokenStatistics reported = new OptimizerCore(fresh).status(id).status().tokens();
				requireThat(reported, "reloadedUsage").isEqualTo(first.status().tokens());
				requireThat(reported.roles().get(SessionRole.TRIAL).input().median(), "trialMedian").isEqualTo(100L);
				requireThat(reported.roles().get(SessionRole.EVALUATOR).cachedInput().p90(),
					"evaluatorCachedP90").isEqualTo(40L);
				CommandResult second = repository.core().continueCampaign(id);
				TokenStatistics combined = new OptimizerCore(fresh).status(id).status().tokens();
				requireThat(combined, "combinedUsage").isEqualTo(second.status().tokens());
				for (SessionRole role : List.of(SessionRole.TRIAL, SessionRole.EVALUATOR))
				{
					int count = (int) (repository.sessions().roles().stream().filter(value -> value == role).count() -
						pilotSessions.get(role));
					requireThat(combined.roles().get(role).sessions(), "sessions").isEqualTo(count);
					requireThat(count,
						"combinedSessions").isGreaterThan(first.status().tokens().roles().get(role).sessions());
				}
				requireThat(combined.roles().containsKey(SessionRole.CONTRACT_AUTHOR), "missingContractAuthorUsage").
					isFalse();
			}
		}
	}

	/**
	 * Every derivation contributes reported usage, including invalid proposals and revisions.
	 * <p>
	 * This test can take one second or longer when it runs first in its JVM: it derives proposals in two starts and a
	 * revision through the public commands, with two invalid proposals, and reads the status in a fresh command scope;
	 * loading and compiling the classes of those commands, which the first test in a JVM to use them does, takes most of
	 * that time.
	 *
	 * @throws IOException if the fixture cannot be used
	 * @throws CommandRefusedException if a command is refused
	 * @throws InterruptedException if a command is interrupted
	 */
	// Requirement: R-E12
	@Test
	public void statusRetainsContractAuthorUsage() throws IOException, CommandRefusedException, InterruptedException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			// The first session's proposal and its correction are both invalid
			Repository repository = repository(cleanup, number ->
			{
				if (number < 2)
					return "invalid";
				return derivation(_ -> {});
			});
			List<TokenUsage> usage = List.of(new TokenUsage(100, 20, 30, 10), new TokenUsage(300, 60, 90, 30));
			repository.sessions().usage.put(SessionRole.CONTRACT_AUTHOR, usage);
			String id = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();
			repository.core().start(Path.of("CLAUDE.md"));
			repository.core().requestChanges(id, "Cover safety.");
			try (TestOptimizerCommandScope<FakeSessionPort> fresh = TestOptimizerCommandScope.of(Harness.CLAUDE,
				repository.root(), repository.forks()))
			{
				TokenStatistics.RoleUsage reported = new OptimizerCore(fresh).
					status(id).status().tokens().roles().get(SessionRole.CONTRACT_AUTHOR);
				// The session that writes new held-out test cases, after lint's trials ran held-out ones, reports usage too
				requireThat(reported, "contractAuthorUsage").
					isEqualTo(TokenStatistics.of(Map.of(SessionRole.CONTRACT_AUTHOR, List.of(usage.get(0), usage.get(1),
					usage.get(0), usage.get(1), usage.get(0)))).roles().get(SessionRole.CONTRACT_AUTHOR));
			}
		}
	}

	/**
	 * Returns a test revision's output that rewrites the prompt test {@code formatting} of the contract author output
	 * fixture with new turns and new test cases.
	 *
	 * @param change edits the revised test
	 * @return the output as JSON text
	 */
	private static String revisedFormatting(Consumer<ObjectNode> change)
	{
		ObjectNode test = (ObjectNode) JSON.readTree(singleTestDerivation()).get("tests").get(0);
		requireThat(test.get("id").asString(), "id").isEqualTo("formatting");
		test.putArray("turns").add("Summarize the meeting notes in {{tone}} style.").
			add("Now shorten it for {{audience}} reader.");
		ArrayNode testCases = test.putArray("test_cases");
		// Lint replaced the confirmed test's held-out test cases, which made the earlier ones committed, so each of
		// their classes gets a test case of its own too
		for (String tone : List.of("an upbeat", "a somber", "a neutral", "a playful", "a stern", "a warm", "a formal",
			"a casual", "a terse", "a brisk"))
		{
			String boundaryClass;
			if (tone.equals("a brisk"))
				boundaryClass = "summary_style";
			else
				boundaryClass = tone.substring(tone.indexOf(' ') + 1) + "_tone";
			for (String audience : List.of("a manager", "an intern"))
			{
				ObjectNode testCase = testCases.addObject();
				ArrayNode values = testCase.putArray("values");
				values.addObject().put("variable", "tone").put("text", tone);
				values.addObject().put("variable", "audience").put("text", audience);
				testCase.put("expected_outcome", tone + " summary shortened for " + audience + " reader");
				testCase.put("boundary_class", boundaryClass);
			}
		}
		change.accept(test);
		ObjectNode output = JSON.createObjectNode();
		output.put("result", "revised");
		output.put("reasons", "The old turns named the tone that the assertion expects.");
		output.set("test", test);
		output.putNull("proposed_change");
		return JSON.writeValueAsString(output);
	}

	/**
	 * Returns a test revision's output that does not revise the prompt test.
	 *
	 * @param result the result: {@code sound}, {@code unprovable} or {@code requirement_change}
	 * @param reasons the session's reasons
	 * @param proposedChange the proposed requirement change, or {@code null} for none
	 * @return the output as JSON text
	 */
	private static String unrevised(String result, String reasons, String proposedChange)
	{
		ObjectNode output = JSON.createObjectNode();
		output.put("result", result);
		output.put("reasons", reasons);
		output.putNull("test");
		output.put("proposed_change", proposedChange);
		return JSON.writeValueAsString(output);
	}

	/**
	 * Records the prompt author's request for a test revision of the prompt test {@code formatting}, as a development
	 * round records it when the prompt author classifies a failure kind as a test defect.
	 *
	 * @param repository the owned campaign repository
	 * @param id the campaign identifier
	 * @throws IOException if the store fails
	 * @throws CommandRefusedException if the owned project cannot be opened
	 */
	private static void requestTestRevision(Repository repository, String id)
		throws IOException, CommandRefusedException
	{
		requestTestRevision(repository, id, true);
	}

	/**
	 * Records the prompt author's request for a test revision of the prompt test {@code formatting}, as a development
	 * round records it when the prompt author classifies a failure kind as a test defect.
	 *
	 * @param repository the owned campaign repository
	 * @param id the campaign identifier
	 * @param keepPending {@code true} to keep the campaign's pending decisions, {@code false} to clear them, as in a
	 *   campaign that no decision waits on
	 * @throws IOException if the store fails
	 * @throws CommandRefusedException if the owned project cannot be opened
	 */
	private static void requestTestRevision(Repository repository, String id, boolean keepPending)
		throws IOException, CommandRefusedException
	{
		requestTestRevisions(repository, id, keepPending, List.of("formatting"));
	}

	/**
	 * Requests revisions in the order that the campaign must examine its tests.
	 *
	 * @param repository the owned project
	 * @param id the campaign identifier
	 * @param keepPending whether to keep current decisions
	 * @param tests the ordered test identifiers
	 * @throws IOException if the store fails
	 * @throws CommandRefusedException if the project cannot be opened
	 */
	private static void requestTestRevisions(Repository repository, String id, boolean keepPending, List<String> tests)
		throws IOException, CommandRefusedException
	{
		Campaign c = repository.load(id);
		List<PendingDecision> pending = List.of();
		if (keepPending)
			pending = c.pendingDecisions();
		PromptAuthorKind kind = new PromptAuthorKind("tone_named_in_turn", List.of("f1"), FailureKind.TEST_DEFECT,
			List.of(), "The first turn names the tone that the assertion expects.");
		TestRevisions requested = c.testRevisions();
		for (String test : tests)
			requested = requested.request(new TestRevisionRequest(test, TestRevisionRequest.Trigger.TEST_DEFECT,
				List.of(kind), Map.of()));
		OptimizerCommandScopeSecrets.getOptimizerCommandScopeAccess().
			store(repository.scope()).replaceSnapshot(new Campaign(c.header(),
			c.ceiling(), c.lineages(), c.identity(), c.incumbent(), c.candidates(), c.promptAuthorAttempts(),
			c.development(), c.baseline(), c.attempts(), c.trials(), c.sequences(), c.evidenceRevision(), c.windows(),
			c.throttle(), pending, c.revisionRequested(), c.outcome(), c.delivery(),
			c.optimization(), c.answeredWarnings(), requested, c.plugins()));
	}

	/**
	 * A second test's failed author session preserves the first test's completed revision across commands.
	 *
	 * @throws Exception if a fixture or command fails
	 */
	@Test
	public void keepsCompletedTestRevisionOnRetry() throws Exception
	{
		// Requirement: R-L16
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, count -> switch (count)
			{
				case 0 -> derivation(_ ->
				{
				});
				case 1 -> revisedFormatting(_ ->
				{
				});
				default -> unrevised("sound", "The test already proves its requirement.", null);
			});
			String id = repository.core().start(Path.of("CLAUDE.md"), 1).status().campaignId();
			repository.core().approve(id, proposalId(repository, id), PromptCertificationScope.LATEST_VERSIONS);
			requestTestRevisions(repository, id, false, List.of("formatting", "plain_list"));
			repository.authorEnd().set(number ->
			{
				if (number == 2)
					return new SessionResult.Failed("The second test author stopped.", List.of());
				return null;
			});

			CommandResult unfinished = repository.core().continueCampaign(id);

			requireThat(unfinished.message(), "message").contains("plain_list").contains("second test author stopped");
			requireThat(repository.sessions().requests(SessionRole.CONTRACT_AUTHOR).size(), "initialAuthors").isEqualTo(3);

			repository.core().continueCampaign(id);

			List<SessionRequest> authors = repository.sessions().requests(SessionRole.CONTRACT_AUTHOR);
			requireThat(authors.get(3).turns().getFirst(), "resumedAuthor").contains("You examine the test `plain_list`");
			requireThat(authors.size(), "authors").isEqualTo(4);
			requireThat(repository.load(id).testRevisions().revisions().getFirst().test(), "revisedTest").
				isEqualTo("formatting");
		}
	}

	/**
	 * Removes the example set for the formatting test from a stored proposal, as in an earlier proposal.
	 *
	 * @param repository the campaign repository
	 * @param id the campaign identifier
	 * @throws IOException if the fixture cannot be written
	 * @throws CommandRefusedException if the project cannot be opened
	 */
	private static void omitStoredFormattingExamples(Repository repository, String id)
		throws IOException, CommandRefusedException
	{
		Path heldOut = repository.directory(id).resolve("held_out");
		Path proposal = heldOut.resolve("proposal.json");
		ObjectNode stored = (ObjectNode) JSON.readTree(Files.readString(proposal));
		Path draft = heldOut.resolve(stored.get("draft").asString());
		TemporaryDirectories.deleteRecursively(draft.resolve(".cat/tests/CLAUDE/formatting/examples"));
		stored.remove(List.of("example_checks", "evaluated_assertion_reports", "judged_assertion_reports"));
		Files.writeString(proposal, JSON.writeValueAsString(stored));
	}

	/**
	 * Persists a running prompt certification on the confirmed campaign, leaving its formatting test without examples.
	 *
	 * @param repository the campaign repository
	 * @param id the confirmed campaign identifier
	 * @throws IOException if the fixture cannot be written
	 * @throws CommandRefusedException if the project cannot be opened
	 */
	private static void storeEarlierRunningAttempt(Repository repository, String id)
		throws IOException, CommandRefusedException
	{
		Campaign campaign = repository.load(id);
		Campaign evidence = new Builder().confirmed(campaign.contract(), campaign.lineage().number()).
			identity(campaign.identity()).working(campaign.incumbent()).promptCertificationAttempt(1).build();
		OptimizerCommandScopeSecrets.getOptimizerCommandScopeAccess().store(repository.scope()).replaceSnapshot(
			new Campaign(campaign.header(), campaign.ceiling(), campaign.lineages(), campaign.identity(),
				campaign.incumbent(), campaign.candidates(), campaign.promptAuthorAttempts(), campaign.development(),
				campaign.baseline(), evidence.attempts(), campaign.trials(), campaign.sequences(), campaign.evidenceRevision(),
				campaign.windows(), campaign.throttle(), campaign.pendingDecisions(), campaign.revisionRequested(),
				campaign.outcome(), campaign.delivery(), campaign.optimization(), campaign.answeredWarnings(),
				campaign.testRevisions(), campaign.plugins()));
		Path snapshot = repository.directory(id).resolve("held_out/campaign.json");
		ObjectNode stored = (ObjectNode) JSON.readTree(Files.readString(snapshot));
		for (JsonNode test : stored.get("lineages").get(0).get("contract").get("tests"))
		{
			if (test.get("id").asString().equals("formatting"))
				((ObjectNode) test.get("draft")).remove(List.of("example_files", "example_directories"));
		}
		Files.writeString(snapshot, JSON.writeValueAsString(stored));
		omitStoredFormattingExamples(repository, id);
	}

	/**
	 * A confirmed campaign from before assertion examples revises the affected test before resuming prompt certification.
	 *
	 * @throws Exception if the repository or command cannot be used
	 */
	@Test
	public void continueRevisesEarlierContractFirst() throws Exception
	{
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, count ->
			{
				if (count == 0)
				{
					return singleTestDerivation();
				}
				return revisedFormatting(_ ->
				{
				});
			});
			String id = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();
			repository.core().approve(id, proposalId(repository, id), PromptCertificationScope.LATEST_VERSIONS);
			storeEarlierRunningAttempt(repository, id);
			Campaign earlier = repository.load(id);
			requireThat(earlier.runningAttempt().isPresent(), "running").isTrue();
			requireThat(earlier.awaitsTestRevision(), "alreadyRequested").isFalse();
			requireThat(earlier.contract().findTest("formatting").orElseThrow().draft().orElseThrow().exampleDirectories(),
				"storedExamples").isEmpty();
			int prior = repository.sessions().requests().size();
			FakeSessionPort sessions = repository.sessions().port();
			int evaluatorVersion = sessions.evaluatorVersion() + 1;
			sessions.evaluatorVersion(evaluatorVersion);

			repository.core().continueCampaign(id);

			List<SessionRequest> requests = repository.sessions().requests();
			requireThat(requests.size(), "sessionCount").isGreaterThan(prior);
			SessionRequest first = requests.get(prior);
			requireThat(first.role(), "firstRole").isEqualTo(SessionRole.CONTRACT_AUTHOR);
			String brief = first.turns().getFirst();
			requireThat(brief.substring(brief.indexOf("### Test under examination"), brief.indexOf("### What to decide")),
				"examinedTest").contains("`formatting`").contains("example");
			Campaign revised = repository.load(id);
			requireThat(revised.lineages().size(), "lineages").isEqualTo(2);
			requireThat(revised.identity().values().get(MeasurementCondition.EVALUATOR), "evaluatorVersion").
				isEqualTo(String.valueOf(evaluatorVersion));
			requireThat(revised.attempts().getFirst().outcome(), "earlierAttempt").
				isEqualTo(Outcome.STOPPED_FOR_TEST_REVISION);
			requireThat(revised.testRevisions().revisions().stream().map(TestRevision::test).toList(), "revisedTests").
				isEqualTo(List.of("formatting"));
		}
	}

	/**
	 * Approval reports missing examples in a stored earlier proposal, and feedback can regenerate it.
	 * <p>
	 * The test starts a campaign, edits its stored proposal, then runs the actual approval refusal, public revision
	 * and approval. Those transitions check that a regenerated proposal replaces the old one and is confirmable.
	 *
	 * @throws Exception if the repository or command cannot be used
	 */
	@Test
	public void earlierProposalNeedsRegeneration() throws Exception
	{
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, count -> derivation(output ->
				((ArrayNode) output.get("limitations")).add("Revision number " + count + " limit.")));
			String id = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();
			omitStoredFormattingExamples(repository, id);
			// The stored proposal changed, so the user reviews it again
			repository.core().start(Path.of("CLAUDE.md"));

			CommandRefusedException refusal = expectThrows(CommandRefusedException.class,
				() -> repository.core().approve(id, proposalId(repository, id), PromptCertificationScope.LATEST_VERSIONS));

			requireThat(refusal.getMessage(), "refusal").contains("`formatting`").contains("`uses_requested_tone`").
				contains("`pass_casual_tone`");
			requireThat(repository.load(id).isConfirmed(), "confirmed").isFalse();
			CommandResult regenerated = repository.core().requestChanges(id, "Add examples of the requested tone.");
			requireThat(proposalText(regenerated), "proposal").contains("Revision number 1 limit.");
			repository.core().approve(id, proposalId(repository, id), PromptCertificationScope.LATEST_VERSIONS);
			requireThat(repository.load(id).isConfirmed(), "regeneratedConfirmed").isTrue();
		}
	}

	/**
	 * Verifies that {@code continue} answers a request for a test revision with a contract author session that receives
	 * the test and the prompt author's fault, and that a revised test starts a new lineage under the revised contract
	 * without the user's confirmation.
	 * <p>
	 * This test can take one second or longer when it runs first in its JVM: it starts, confirms and runs through the
	 * public commands, and the run starts a contract author session and a new lineage; loading and compiling the classes
	 * of those commands, which the first test in a JVM to use them does, takes most of that time.
	 */
	@Test
	public void runRevisesTestWithDefect() throws Exception
	{
		// Requirement: R-D19
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, count ->
			{
				if (count == 0)
				{
					return singleTestDerivation();
				}
				return revisedFormatting(_ ->
				{
				});
			});
			String id = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();
			repository.core().approve(id, proposalId(repository, id), PromptCertificationScope.LATEST_VERSIONS);
			requestTestRevision(repository, id);

			repository.core().continueCampaign(id);

			List<SessionRequest> contractAuthors = repository.sessions().requests(SessionRole.CONTRACT_AUTHOR);
			requireThat(contractAuthors.size(), "contractAuthors").isEqualTo(2);
			requireThat(contractAuthors.get(1).turns().getFirst(), "turn").contains("`formatting`").
				contains("The first turn names the tone that the assertion expects.");
			Campaign campaign = repository.load(id);
			requireThat(campaign.lineages().size(), "lineages").isEqualTo(2);
			requireThat(campaign.revisionRequested(), "revisionRequested").isFalse();
			requireThat(campaign.awaitsTestRevision(), "awaitsTestRevision").isFalse();
			requireThat(campaign.contract().findTest("formatting").orElseThrow().turns().getFirst(), "turn").
				isEqualTo("Summarize the meeting notes in {{tone}} style.");
			requireThat(campaign.testRevisions().revisions().size(), "revisions").isEqualTo(1);
			TestRevision revision = campaign.testRevisions().revisions().getFirst();
			requireThat(revision.test(), "test").isEqualTo("formatting");
			requireThat(revision.before(), "before").contains("Summarize the notes in {{tone}} style.");
			requireThat(revision.after(), "after").contains("Summarize the meeting notes in {{tone}} style.");
			Path heldOut = repository.directory(id).resolve("held_out");
			String draft = JSON.readTree(Files.readString(heldOut.resolve("proposal.json"))).get("draft").asString();
			requireThat(Files.readString(heldOut.resolve(draft).resolve(".cat/tests/CLAUDE/formatting/scenario.md")),
				"stored").contains("Summarize the meeting notes");
		}
	}

	/**
	 * Verifies that {@code continue} runs the guard pilot of a test revision's corrected contract within its slice: when
	 * the slice ends before the pilot does, {@code continue} reports {@code running} with how many of the pilot's trials
	 * are decided and starts no round, the stored pilot keeps the decided trials, and each next {@code continue}
	 * continues the pilot until the revised contract starts its lineage.
	 */
	@Test
	public void runContinuesRevisedPilotAcrossSlices() throws Exception
	{
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, count ->
			{
				if (count == 0)
				{
					return derivation(_ ->
					{
					});
				}
				return revisedFormatting(_ ->
				{
				});
			});
			String id = repository.core().start(Path.of("CLAUDE.md"), 1).status().campaignId();
			repository.core().approve(id, proposalId(repository, id), PromptCertificationScope.LATEST_VERSIONS);
			requestTestRevision(repository, id, false);
			repository.sessions().sessionDuration(Duration.ofSeconds(20));
			int trialsBefore = repository.sessions().developmentTrials().size();

			ObjectNode slice = pastLint(repository, output(repository, List.of("continue", id)), List.of("continue", id));

			requireThat(slice.get("status").asString(), "status").withContext(slice.toString(), "output").
				isEqualTo("running");
			requireThat(slice.get("message").asString(), "message").contains("The guard pilot has decided").
				contains(" of " + 3 * GuardPilot.TRIALS + " trials").contains("`continue` again");
			Campaign unfinished = repository.load(id);
			requireThat(unfinished.awaitsTestRevision(), "awaitsTestRevision").isTrue();
			requireThat(unfinished.lineages().size(), "lineages").isEqualTo(1);
			requireThat(Files.readString(repository.directory(id).resolve("held_out/pilot.json")), "storedPilot").
				contains("The slice ended before every trial did");
			// Only the revised test's pilot ran, and no development round started
			List<SessionRequest> trials = repository.sessions().developmentTrials();
			requireThat(trials.subList(trialsBefore, trials.size()).stream().
				allMatch(trial -> trial.turns().getFirst().startsWith("Summarize the meeting notes")), "onlyRevised").
				isTrue();

			int slices = 1;
			int decided = decidedTrials(slice.get("message").asString());
			while (repository.load(id).awaitsTestRevision())
			{
				requireThat(slices, "slices").isLessThan(30);
				slice = output(repository, List.of("continue", id));
				++slices;
				if (repository.load(id).awaitsTestRevision())
				{
					int now = decidedTrials(slice.get("message").asString());
					requireThat(now, "decided").isGreaterThan(decided);
					decided = now;
				}
			}

			requireThat(slices, "slices").isGreaterThan(1);
			Campaign campaign = repository.load(id);
			requireThat(campaign.lineages().size(), "lineages").isEqualTo(2);
			requireThat(campaign.testRevisions().revisions().size(), "revisions").isEqualTo(1);
			String pilot = Files.readString(repository.directory(id).resolve("held_out/pilot.json"));
			requireThat(pilot, "finishedPilot").doesNotContain("The slice ended before every trial did");
		}
	}

	/**
	 * Returns a repository whose contract author revises the prompt test {@code formatting} one way in the first test
	 * revision and another way in every later one.
	 *
	 * @param scope owns the repository's temporary directories
	 * @return the repository
	 * @throws IOException if the repository cannot be created
	 */
	private static Repository changingAuthorRepository(TemporaryDirectories scope) throws IOException
	{
		return repository(scope, count ->
		{
			if (count == 0)
			{
				return singleTestDerivation();
			}
			if (count == 1)
			{
				return revisedFormatting(_ ->
				{
				});
			}
			return revisedFormatting(test -> test.putArray("turns").add("Condense the meeting notes in {{tone}} style.").
				add("Now shorten it for {{audience}} reader."));
		});
	}

	/**
	 * Starts and confirms a campaign whose test revision ran in a slice that ended before the revised contract's guard
	 * pilot did.
	 *
	 * @param repository the repository whose contract author revises the test
	 * @return the campaign's identifier
	 * @throws Exception if a command fails
	 */
	private static String unfinishedRevision(Repository repository) throws Exception
	{
		String id = repository.core().start(Path.of("CLAUDE.md"), 1).status().campaignId();
		repository.core().approve(id, proposalId(repository, id), PromptCertificationScope.LATEST_VERSIONS);
		requestTestRevision(repository, id, false);
		repository.sessions().sessionDuration(Duration.ofSeconds(20));
		ObjectNode slice = pastLint(repository, output(repository, List.of("continue", id)), List.of("continue", id));
		requireThat(slice.get("status").asString(), "status").withContext(slice.toString(), "output").
			isEqualTo("running");
		return id;
	}

	/**
	 * Verifies that a {@code continue} that continues the guard pilot of a test revision starts no contract author
	 * session, keeps the pilot's decided trials, and leaves the confirmed proposal as it was, even though the contract
	 * author would now revise the test differently.
	 */
	@Test
	public void runContinuesStoredRevision() throws Exception
	{
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = changingAuthorRepository(scope);
			String id = repository.core().start(Path.of("CLAUDE.md"), 1).status().campaignId();
			repository.core().approve(id, proposalId(repository, id), PromptCertificationScope.LATEST_VERSIONS);
			Path heldOut = repository.directory(id).resolve("held_out");
			String confirmed = Files.readString(heldOut.resolve("proposal.json"));
			requestTestRevision(repository, id, false);
			repository.sessions().sessionDuration(Duration.ofSeconds(20));
			int authors = repository.sessions().requests(SessionRole.CONTRACT_AUTHOR).size();

			ObjectNode first = pastLint(repository, output(repository, List.of("continue", id)), List.of("continue", id));

			requireThat(first.get("status").asString(), "status").withContext(first.toString(), "output").
				isEqualTo("running");
			requireThat(repository.sessions().requests(SessionRole.CONTRACT_AUTHOR).size(), "authors").
				isEqualTo(authors + 1);
			requireThat(Files.isRegularFile(heldOut.resolve("revision.json")), "revisionStored").isTrue();
			JsonNode revision = JSON.readTree(Files.readString(heldOut.resolve("revision.json")));
			requireThat(revision.path("proposal").isObject(), "contractStored").isTrue();
			// The earlier test cases that lint's new held-out test cases replaced stay committed in the revised contract
			requireThat(revision.path("proposal").path("replaced_test_cases").path("formatting").isObject(),
				"replacedKept").isTrue();
			requireThat(Files.readString(heldOut.resolve("proposal.json")), "confirmedProposal").isEqualTo(confirmed);
			int decided = decidedTrials(first.get("message").asString());
			repository.sessions().sessionDuration(Duration.ofSeconds(60));

			ObjectNode second = output(repository, List.of("continue", id));

			requireThat(repository.sessions().requests(SessionRole.CONTRACT_AUTHOR).size(), "continuingAuthors").
				isEqualTo(authors + 1);
			requireThat(decidedTrials(second.get("message").asString()), "decided").withContext(second.toString(), "second").
				isGreaterThan(decided);
			List<SessionRequest> trials = repository.sessions().developmentTrials();
			requireThat(trials.stream().anyMatch(trial -> trial.turns().getFirst().startsWith("Condense")),
				"differentTestRan").isFalse();
		}
	}

	/**
	 * Verifies that the run that confirms the revised contract deletes the stored revision and the draft directories
	 * that only it needed, and that the stored proposal is then the revised contract of the first test revision.
	 * The unfinished pilot uses the earlier two-file revision format.
	 */
	@Test
	public void confirmedRevisionDeletesStoredRevision() throws Exception
	{
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = changingAuthorRepository(scope);
			String id = unfinishedRevision(repository);
			Path heldOut = repository.directory(id).resolve("held_out");
			Path revision = heldOut.resolve("revision.json");
			ObjectNode checkpoint = (ObjectNode) JSON.readTree(Files.readString(revision));
			JsonNode earlierProposal = checkpoint.remove("proposal");
			checkpoint.put("format_version", 1);
			Files.writeString(revision, JSON.writeValueAsString(checkpoint));
			Files.writeString(heldOut.resolve("revised_proposal.json"), JSON.writeValueAsString(earlierProposal));
			int authors = repository.sessions().requests(SessionRole.CONTRACT_AUTHOR).size();

			for (int slices = 0; repository.load(id).awaitsTestRevision(); ++slices)
			{
				requireThat(slices, "slices").isLessThan(30);
				output(repository, List.of("continue", id));
			}

			requireThat(repository.sessions().requests(SessionRole.CONTRACT_AUTHOR).size(), "authors").isEqualTo(authors);
			requireThat(Files.exists(heldOut.resolve("revision.json")), "revisionStored").isFalse();
			requireThat(Files.exists(heldOut.resolve("revised_proposal.json")), "contractStored").isFalse();
			try (Stream<Path> drafts = Files.list(heldOut.resolve("drafts")))
			{
				requireThat(drafts.count(), "drafts").isEqualTo(1L);
			}
			Campaign campaign = repository.load(id);
			requireThat(campaign.lineages().size(), "lineages").isEqualTo(2);
			requireThat(campaign.testRevisions().revisions().getFirst().after(), "after").contains("Summarize");
		}
	}

	/**
	 * Verifies that a revised test's paused pilot keeps its proposal and requires the user's retry before another run.
	 */
	@Test
	public void pausedRevisionKeepsItsProposalUntilRetry() throws Exception
	{
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = changingAuthorRepository(scope);
			String id = repository.core().start(Path.of("CLAUDE.md"), 1).status().campaignId();
			repository.core().approve(id, proposalId(repository, id), PromptCertificationScope.LATEST_VERSIONS);
			requestTestRevision(repository, id, false);
			Path revision = repository.directory(id).resolve("held_out/revision.json");
			int trials = repository.sessions().developmentTrials().size();
			repository.trialEnd().set(failingTrials(trials + 1, trials + 3));

			ObjectNode paused = output(repository, List.of("continue", id));

			requireThat(choiceIds(paused), "choiceIds").isEqualTo(List.of("retry", "stop"));
			requireThat(Files.isRegularFile(revision), "savedRevision").isTrue();
			int authors = repository.sessions().requests(SessionRole.CONTRACT_AUTHOR).size();
			repository.trialEnd().set(_ -> null);

			output(repository, List.of("continue", id));

			requireThat(repository.sessions().developmentTrials().size(), "pausedTrials").isEqualTo(trials + 3);
			requireThat(repository.sessions().requests(SessionRole.CONTRACT_AUTHOR).size(), "pausedAuthors").
				isEqualTo(authors);
			output(repository, List.of("decide", id, "retry"));
			for (int slices = 0; repository.load(id).awaitsTestRevision(); ++slices)
			{
				requireThat(slices, "slices").isLessThan(30);
				output(repository, List.of("continue", id));
			}
			requireThat(repository.sessions().requests(SessionRole.CONTRACT_AUTHOR).size(), "resumedAuthors").
				isEqualTo(authors);
		}
	}

	/**
	 * Verifies that cancelling a campaign whose test revision's guard pilot has not ended deletes the stored revision
	 * and its draft directory, and keeps the confirmed proposal.
	 */
	@Test
	public void cancelDeletesStoredRevision() throws Exception
	{
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = changingAuthorRepository(scope);
			String id = unfinishedRevision(repository);
			Path heldOut = repository.directory(id).resolve("held_out");

			repository.core().stop(id);

			requireThat(repository.load(id).lifecycle(), "lifecycle").isEqualTo(Lifecycle.CANCELLED);
			requireThat(Files.exists(heldOut.resolve("revision.json")), "revisionStored").isFalse();
			requireThat(Files.exists(heldOut.resolve("revised_proposal.json")), "contractStored").isFalse();
			try (Stream<Path> drafts = Files.list(heldOut.resolve("drafts")))
			{
				requireThat(drafts.count(), "drafts").isEqualTo(1L);
			}
			requireThat(Files.isRegularFile(heldOut.resolve("proposal.json")), "confirmedProposal").isTrue();
		}
	}

	/**
	 * Verifies that choosing to stop a campaign whose test revision's guard pilot has not ended deletes the stored
	 * revision.
	 */
	@Test
	public void stopDeletesStoredRevision() throws Exception
	{
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = changingAuthorRepository(scope);
			String id = unfinishedRevision(repository);
			Path heldOut = repository.directory(id).resolve("held_out");
			OptimizerCommandScopeSecrets.getOptimizerCommandScopeAccess().store(repository.scope()).
				replaceSnapshot(Transitions.apply(repository.load(id), new CampaignEvent.PilotFailed("A trial failed.")));

			output(repository, List.of("decide", id, "stop"));

			requireThat(repository.load(id).lifecycle(), "lifecycle").isEqualTo(Lifecycle.CANCELLED);
			requireThat(Files.exists(heldOut.resolve("revision.json")), "revisionStored").isFalse();
			requireThat(Files.exists(heldOut.resolve("revised_proposal.json")), "contractStored").isFalse();
		}
	}

	/**
	 * Verifies that a new contract proposal for a campaign whose test revision's guard pilot has not ended replaces the
	 * stored revision, so that the next {@code continue} does not continue it.
	 */
	@Test
	public void reviseDeletesStoredRevision() throws Exception
	{
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = changingAuthorRepository(scope);
			String id = unfinishedRevision(repository);
			Path heldOut = repository.directory(id).resolve("held_out");

			repository.core().requestChanges(id, "Name the audience in every test.");

			requireThat(Files.exists(heldOut.resolve("revision.json")), "revisionStored").isFalse();
			requireThat(Files.exists(heldOut.resolve("revised_proposal.json")), "contractStored").isFalse();
		}
	}

	/**
	 * Verifies that a test revision that finds the test sound records the report under the current lineage and keeps
	 * the confirmed contract.
	 * <p>
	 * This test can take one second or longer when it runs first in its JVM: it starts, confirms and runs through the
	 * public commands, and the run starts a contract author session; loading and compiling the classes of those commands,
	 * which the first test in a JVM to use them does, takes most of that time.
	 */
	@Test
	public void runRecordsSoundTest() throws Exception
	{
		// Requirement: R-D19
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, count ->
			{
				if (count == 0)
				{
					return singleTestDerivation();
				}
				return unrevised("sound", "The turns are organic and prove r1.", null);
			});
			String id = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();
			repository.core().approve(id, proposalId(repository, id), PromptCertificationScope.LATEST_VERSIONS);
			requestTestRevision(repository, id);

			repository.core().continueCampaign(id);

			Campaign campaign = repository.load(id);
			requireThat(campaign.testRevisions().isSound(1, "formatting"), "sound").isTrue();
			requireThat(campaign.lineages().size(), "lineages").isEqualTo(1);
			requireThat(campaign.awaitsTestRevision(), "awaitsTestRevision").isFalse();
		}
	}

	/**
	 * Verifies that a test revision that needs a requirement change pauses the campaign with the proposed change, and
	 * that choosing it derives a revised proposal from that change for the user to confirm.
	 * <p>
	 * One confirmed proposal, one blocked test revision and the user's choice are needed to check both the persisted
	 * pause and the derived proposal. Public run and choice handling restore the stored proposal and open its fork;
	 * the initial creation supplies those artifacts. Sessions return scripted replies.
	 * <p>
	 * This test can take one second or longer when it runs first in its JVM: it starts, confirms, runs and chooses
	 * through the public commands, two of which derive a proposal; loading and compiling the classes of those commands,
	 * which the first test in a JVM to use them does, takes most of that time.
	 */
	@Test
	public void proposedRequirementChangeRevisesContract() throws Exception
	{
		// Requirement: R-D19
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, count ->
			{
				if (count == 1)
				{
					return unrevised("requirement_change", "No reply can show the tone in one word.",
						"Let r1 accept any tone that the user names.");
				}
				// Without scope conditions, no unavailable prompt certification pauses the campaign before the test revision
				return derivation(output -> output.putArray("scope_conditions"));
			});
			String id = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();
			repository.core().approve(id, proposalId(repository, id), PromptCertificationScope.LATEST_VERSIONS);
			requestTestRevision(repository, id);

			repository.core().continueCampaign(id);

			Campaign paused = repository.load(id);
			requireThat(paused.pending(), "pending").isInstanceOf(PendingDecision.TestRevisionBlocked.class);
			requireThat(paused.choices(), "choices").contains(Choice.PROPOSED_CHANGE).contains(Choice.STOP);

			CommandResult revised = repository.core().decide(id, Choice.PROPOSED_CHANGE, 0, 0);

			requireThat(proposalText(revised), "proposal").contains("## Requirements");
			requireThat(repository.sessions().requests(SessionRole.CONTRACT_AUTHOR).getLast().turns().getFirst(),
				"feedback").contains("Let r1 accept any tone that the user names.");
			Campaign campaign = repository.load(id);
			requireThat(campaign.revisionRequested(), "revisionRequested").isTrue();
			requireThat(campaign.pending(), "pending").isNull();
		}
	}

	/**
	 * Verifies that a revised test that proves other requirements or reuses a test case of the confirmed test is
	 * returned to the session once and then refused, leaving the confirmed contract and the request in place.
	 * <p>
	 * One confirmed proposal and one pending test revision are needed to check that public run retains the lineage and
	 * pending request after invalid scripted replies. Run restores the stored proposal and opens its fork, so the
	 * initial creation supplies artifacts that a campaign record alone cannot provide.
	 * <p>
	 * Starting and confirming the proposal, then running the revision with one correction can take one second or
	 * longer during a parallel build. The two invalid replies are required by the follow-up-count and retained-request
	 * assertions; skipping the second reply would not check refusal after the correction is exhausted.
	 */
	@Test
	public void refusesRevisionThatChangesRequirements() throws Exception
	{
		// Requirement: R-D19
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			// The confirmed held-out test case that the correction reuses
			AtomicReference<TestCase> heldOut = new AtomicReference<>();
			Repository repository = repository(scope, count ->
			{
				if (count == 0)
				{
					return derivation(_ ->
					{
					});
				}
				return revisedFormatting(test ->
				{
					test.putArray("requirement_ids").add("r2");
					((ObjectNode) test.get("assertions").get(0)).put("requirement_id", "r2");
					ObjectNode reused = ((ArrayNode) test.get("test_cases")).addObject();
					ArrayNode values = reused.putArray("values");
					for (Map.Entry<String, TestValue> value : heldOut.get().values().entrySet())
					{
						values.addObject().put("variable", value.getKey()).
							put("text", ((TestValue.Text) value.getValue()).text());
					}
					reused.put("expected_outcome", heldOut.get().expectedOutcome());
					reused.put("boundary_class", "upbeat_tone");
				});
			});
			String id = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();
			repository.core().approve(id, proposalId(repository, id), PromptCertificationScope.LATEST_VERSIONS);
			heldOut.set(repository.load(id).contract().findTest("formatting").orElseThrow().testCases().getFirst());
			requestTestRevision(repository, id);

			CommandResult result = repository.core().continueCampaign(id);

			requireThat(result.message(), "message").contains("formatting").contains("r1").
				contains(heldOut.get().expectedOutcome());
			requireThat(repository.sessions().followUps, "followUps").size().isEqualTo(1);
			requireThat(repository.sessions().followUps.getFirst(), "correction").
				contains("`" + OutputFile.NAME + "`");
			requireThat(repository.sessions().requests(SessionRole.CONTRACT_AUTHOR).getLast().turns().getLast(),
				"finalTurn").contains("`" + OutputFile.NAME + "`");
			Campaign campaign = repository.load(id);
			requireThat(campaign.lineages().size(), "lineages").isEqualTo(1);
			requireThat(campaign.awaitsTestRevision(), "awaitsTestRevision").isTrue();
		}
	}

	/**
	 * Verifies that {@code status} and {@code continue} name a slot that CAT left untouched because its launch state
	 * stayed uncertain, say that the user must remove it by hand, and stop naming it once it is gone.
	 */
	@Test
	public void namesStuckSlotUntilItIsRemoved() throws Exception
	{
		// Requirement: R-I12
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> derivation(output -> output.putArray("scope_conditions")));
			String id = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();
			repository.core().approve(id, proposalId(repository, id), PromptCertificationScope.LATEST_VERSIONS);
			repository.sessions().sessionDuration(Duration.ofSeconds(20));
			Path slot = Files.createDirectories(scope.add(Files.createTempDirectory("stuck-")).resolve("d1"));
			StuckSlots.record(FileCampaignStore.lockFile(repository.campaigns(), id), slot);

			String status = repository.core().status(id).summary(ZoneOffset.UTC);
			requireThat(status, "status").contains(slot.toString()).contains("by hand");
			String continued = repository.core().continueCampaign(id).summary(ZoneOffset.UTC);
			requireThat(continued, "continue").contains(slot.toString()).contains("by hand");

			Files.delete(slot);
			requireThat(repository.core().status(id).summary(ZoneOffset.UTC), "afterRemoval").
				doesNotContain(slot.toString());
		}
	}

	/**
	 * Verifies that {@code continue} executes one slice with scripted trial and evaluator sessions and reports the
	 * status.
	 * <p>
	 * This test can take one second or longer when it runs first in its JVM: it starts, confirms and runs one slice of
	 * trial and evaluator sessions through the public commands; loading and compiling the classes of those commands,
	 * which the first test in a JVM to use them does, takes most of that time.
	 */
	@Test
	public void runExecutesOneSlice() throws Exception
	{
		// Requirement: R-I2
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> derivation(output -> output.putArray("scope_conditions")));
			String id = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();
			repository.core().approve(id, proposalId(repository, id), PromptCertificationScope.LATEST_VERSIONS);
			// A slice ends at its deadline, so each session takes time on the test clock. Without it the slice would run
			// every trial that the development evaluator's shadowing wants.
			repository.sessions().sessionDuration(Duration.ofSeconds(20));
			CommandResult result = repository.core().continueCampaign(id);
			requireThat(result.status().status().toString(), "status").contains("RUNNING");
			requireThat(result.status().campaignId(), "campaignId").isEqualTo(id);
			requireThat(repository.sessions().roles(), "roles").contains(SessionRole.TRIAL).
				contains(SessionRole.EVALUATOR);
			requireThat(repository.load(id).trials().size() + repository.load(id).evidenceRevision(), "progress").
				isGreaterThan(0L);
		}
	}

	/**
	 * Verifies that a command first completes a removal that an earlier command recorded but did not finish: the
	 * campaign's directory and optimization worktree are gone, so the command no longer finds the campaign.
	 */
	@Test
	public void commandCompletesInterruptedRemoval() throws Exception
	{
		// Requirement: R-W9
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation());
			String id = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();
			Path directory = repository.directory(id);
			requireThat(repository.forks().exists(directory), "forkBefore").isTrue();
			FileCampaignStore.recordRemoval(repository.campaigns(), id, Yielding.fileReplacer());

			CommandRefusedException refusal = null;
			try
			{
				repository.core().status(id);
			}
			catch (CommandRefusedException e)
			{
				refusal = e;
			}

			requireThat(refusal, "refusal").isNotNull();
			requireThat(Files.notExists(directory), "directoryIsAbsent").isTrue();
			requireThat(repository.forks().exists(directory), "forkAfter").isFalse();
		}
	}

	/**
	 * Writes the prompt certification record of {@code CLAUDE.md} as a prompt certified delivery would, for the first
	 * prompt certification under the current parameters and the latest-versions scope. The record names the provider,
	 * harness version, session environment version and evaluator version that the test scope reports, except for any
	 * condition that
	 * {@code change} replaces, and the trial model {@code model-a}, which only a session observes.
	 *
	 * @param repository the test project
	 * @param promptText the text whose hash the record holds for {@code CLAUDE.md}
	 * @param change edits the recorded conditions
	 * @throws IOException if the record cannot be written
	 */
	private static void writeRecord(Repository repository, String promptText,
		Consumer<Map<MeasurementCondition, String>> change) throws IOException
	{
		writeRecord(repository, promptText, 1, change);
	}

	/**
	 * Appends a prompt certification record of {@code CLAUDE.md} to the target's history, as a prompt certified delivery
	 * would, creating the history if the target has none. The record names the provider, harness version, session
	 * environment version and evaluator version that the test scope reports, except for any condition that
	 * {@code change} replaces, and the trial model {@code model-a}, which only a session observes.
	 *
	 * @param repository the test project
	 * @param promptText the text whose hash the record holds for {@code CLAUDE.md}
	 * @param promptCertificationIndex the record's prompt certification index
	 * @param change edits the recorded conditions
	 * @throws IOException if the history cannot be read or written
	 */
	private static void writeRecord(Repository repository, String promptText, int promptCertificationIndex,
		Consumer<Map<MeasurementCondition, String>> change) throws IOException
	{
		Map<MeasurementCondition, String> values = new EnumMap<>(MeasurementCondition.class);
		values.put(MeasurementCondition.PROVIDER, Harness.CLAUDE.commandName());
		values.put(MeasurementCondition.HARNESS_VERSION, "1.0");
		values.put(MeasurementCondition.SESSION_ENVIRONMENT_VERSION,
			String.valueOf(FakeSessionPort.SESSION_ENVIRONMENT_VERSION));
		values.put(MeasurementCondition.EVALUATOR, String.valueOf(FakeSessionPort.EVALUATOR_VERSION));
		values.put(MeasurementCondition.MODEL, "model-a");
		change.accept(values);
		PromptCertificationRecord record = new PromptCertificationRecord(Path.of("CLAUDE.md"), promptCertificationIndex,
			PromptCertificationScope.LATEST_VERSIONS,
			PromptCertificationParameters.current(promptCertificationIndex, Contract.DEFAULT_MINIMUM_PASS_RATE), List.of(),
			Map.of(Path.of("CLAUDE.md"), Sha256.of(promptText.getBytes(StandardCharsets.UTF_8))),
			new MeasurementIdentity(values));
		PromptCertificationHistoryJson codec = new PromptCertificationHistoryJson(JSON);
		Path file = repository.root().resolve(PromptTestLocations.promptCertificationHistory(record.target()));
		PromptCertificationHistory history = PromptCertificationHistory.EMPTY;
		if (Files.exists(file))
			history = codec.read(file);
		Files.createDirectories(file.getParent());
		Files.write(file, codec.write(history.appended(record)));
	}

	/**
	 * Verifies that {@code status} of a target that has no campaign but a prompt certification record reports the record
	 * as one result: current while the prompt file and every condition that CAT knows are unchanged, with the trial
	 * model, which only a session observes, unchecked. Editing the shell command that the unchanged prompt names
	 * leaves the prompt certification current, because CAT does not measure the machine's programs. No command is
	 * executed.
	 */
	@Test
	public void statusOfTargetReportsCurrentRecord() throws Exception
	{
		// Requirement: R-M6, R-W9
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation());
			String prompt = "Run sh reply.sh to answer.\n";
			Files.writeString(repository.root().resolve("CLAUDE.md"), prompt);
			Path command = repository.root().resolve("reply.sh");
			Files.writeString(command, "printf 'earlier answer\\n'\n");
			writeRecord(repository, prompt, _ ->
			{
			});
			requireThat(output(repository, List.of("status", "CLAUDE.md")).get("latest").get(0).
				get("applicability").get("status").asString(), "beforeCommandEdit").isEqualTo("current");

			Files.writeString(command, "printf 'changed answer\\n'\n");
			ObjectNode status = output(repository, List.of("status", "CLAUDE.md"));

			requireThat(status.get("status").asString(), "status").isEqualTo("prompt certified");
			requireThat(status.get("target").asString(), "target").isEqualTo("CLAUDE.md");
			requireThat(status.get("latest").size(), "latestSize").isEqualTo(1);
			requireThat(status.get("earlier").isEmpty(), "earlierIsEmpty").isTrue();
			JsonNode latest = status.get("latest").get(0);
			requireThat(latest.get("harness").asString(), "harness").isEqualTo("claude");
			requireThat(latest.get("attempt").asInt(), "attempt").isEqualTo(1);
			requireThat(latest.get("scope").asString(), "scope").isEqualTo("latest_versions");
			JsonNode applicability = latest.get("applicability");
			requireThat(applicability.get("status").asString(), "applicability").isEqualTo("current");
			requireThat(applicability.get("prompt_content_changed").asBoolean(), "promptContentChanged").isFalse();
			requireThat(applicability.get("changed").isEmpty(), "changedIsEmpty").isTrue();
			requireThat(applicability.get("unchecked").get(0).asString(), "unchecked").isEqualTo("model");
			requireThat(applicability.get("unchecked").size(), "uncheckedSize").isEqualTo(1);
			requireThat(status.get("summary").asString(), "summary").isEqualTo("""
				Prompt certification history of CLAUDE.md
				Latest prompt certification in claude: scope latest_versions (every cell of each model family's latest \
				version)
				Attempt 1: prompt certified
				  Not checked: trial model.

				Prompt certified for the following environment:

				Claude Code 1.0
				Plugins: not recorded
				Model: model-a, reasoning not recorded (not checked)
				Prompt files loaded: CLAUDE.md
				Harness settings: not recorded
				Trial setup: version 7, CAT release not recorded

				Trials ran with this machine's programs and outside sources, such as MCP servers and websites, which \
				CAT neither records nor controls. To limit changes to them, run the campaign, and the sessions that \
				later use the prompt, in the same container image.""");
			requireThat(repository.sessions().roles(), "roles").isEmpty();
		}
	}

	/**
	 * Verifies that {@code status} of a target reports its evaluator setting record as historical, naming each change,
	 * when the prompt file's content or a recorded condition that CAT knows changed.
	 */
	@Test
	public void statusOfTargetReportsHistoricalRecord() throws Exception
	{
		// Requirement: R-M6, R-W9
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation());
			writeRecord(repository, "Be terse.\n", values -> values.put(MeasurementCondition.HARNESS_VERSION,
				"0.9"));

			ObjectNode status = output(repository, List.of("status", "CLAUDE.md"));

			JsonNode applicability = status.get("latest").get(0).get("applicability");
			requireThat(applicability.get("status").asString(), "applicability").isEqualTo("historical");
			requireThat(applicability.get("prompt_content_changed").asBoolean(), "promptContentChanged").isTrue();
			requireThat(applicability.get("changed").get(0).asString(), "changed").isEqualTo("harness_version");
			requireThat(status.get("summary").asString(), "summary").contains(
				"Attempt 1: prompt certified (historical; changed: prompt_content, harness_version)\n" +
				"  Not checked: trial model.");
		}
	}

	/**
	 * Verifies that {@code status} reads a prompt certification history that an earlier CAT kept in the file that it
	 * named after the prompt certifications, and reports it as a prompt certification history.
	 *
	 * @throws Exception if the record cannot be created or the status command fails
	 */
	@Test
	public void statusReadsHistoryInEarlierFile() throws Exception
	{
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation());
			String prompt = "Be brief.\n";
			Files.writeString(repository.root().resolve("CLAUDE.md"), prompt);
			writeRecord(repository, prompt, _ ->
			{
			});
			Path history = repository.root().resolve(PromptTestLocations.promptCertificationHistory(Path.of("CLAUDE.md")));
			Files.move(history, history.resolveSibling(EARLIER_HISTORY_FILE));

			ObjectNode status = output(repository, List.of("status", "CLAUDE.md"));

			requireThat(status.get("status").asString(), "status").isEqualTo("prompt certified");
			requireThat(status.get("latest").size(), "latest").isEqualTo(1);
		}
	}

	/**
	 * Verifies that {@code status} reads a prompt certification record that an earlier CAT wrote with the version of a
	 * check program runtime, a condition that CAT no longer measures, and reports the record as current.
	 *
	 * @throws Exception if the record cannot be created or the status command fails
	 */
	@Test
	public void statusReadsRecordWithRetiredCheckVersion() throws Exception
	{
		// Requirement: R-M6, R-I79
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation());
			String prompt = "Be brief.\n";
			Files.writeString(repository.root().resolve("CLAUDE.md"), prompt);
			writeRecord(repository, prompt, _ ->
			{
			});
			Path history = repository.root().resolve(PromptTestLocations.promptCertificationHistory(Path.of("CLAUDE.md")));
			ObjectNode stored = (ObjectNode) JSON.readTree(Files.readString(history));
			int records = 0;
			for (JsonNode record : stored.path("records"))
			{
				((ObjectNode) record.path("identity").path("conditions")).put("check_program_version",
					"input-1-java-25");
				++records;
			}
			requireThat(records, "records").isEqualTo(1);
			Files.writeString(history, stored.toString());

			ObjectNode status = output(repository, List.of("status", "CLAUDE.md"));

			JsonNode applicability = status.get("latest").get(0).get("applicability");
			requireThat(applicability.get("status").asString(), "applicability").isEqualTo("current");
			requireThat(applicability.get("changed").isEmpty(), "changedIsEmpty").isTrue();
			requireThat(status.get("summary").asString(), "summary").doesNotContain("Check program");
			requireThat(repository.sessions().roles(), "roles").isEmpty();
		}
	}

	/**
	 * Verifies that {@code status} of a target that has no campaign but a history of prompt certifications by two
	 * harnesses reports the latest record of each harness with its applicability, in the order of the history, and lists
	 * the records that a later record of the same harness followed as earlier history.
	 */
	@Test
	public void statusReportsLatestPerHarness() throws Exception
	{
		// Requirement: R-M6
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation());
			writeRecord(repository, "Be brief.\n", 1, _ ->
			{
			});
			writeRecord(repository, "Be brief.\n", 1, values -> values.put(MeasurementCondition.PROVIDER,
				Harness.CODEX.commandName()));
			writeRecord(repository, "Be brief.\n", 2, _ ->
			{
			});

			ObjectNode status = output(repository, List.of("status", "CLAUDE.md"));

			JsonNode latest = status.get("latest");
			requireThat(latest.size(), "latestSize").isEqualTo(2);
			requireThat(latest.get(0).get("harness").asString(), "firstHarness").isEqualTo("codex");
			requireThat(latest.get(0).get("attempt").asInt(), "firstAttempt").isEqualTo(1);
			requireThat(latest.get(0).get("applicability").get("status").asString(), "firstApplicability").
				isEqualTo("current");
			requireThat(latest.get(1).get("harness").asString(), "secondHarness").isEqualTo("claude");
			requireThat(latest.get(1).get("attempt").asInt(), "secondAttempt").isEqualTo(2);
			requireThat(latest.get(1).get("applicability").get("status").asString(), "secondApplicability").
				isEqualTo("current");
			JsonNode earlier = status.get("earlier");
			requireThat(earlier.size(), "earlierSize").isEqualTo(1);
			requireThat(earlier.get(0).get("harness").asString(), "earlierHarness").isEqualTo("claude");
			requireThat(earlier.get(0).get("attempt").asInt(), "earlierAttempt").isEqualTo(1);
			requireThat(status.get("summary").asString(), "summary").contains("Latest prompt certification in codex:").
				contains("Latest prompt certification in claude:").contains("""
					Earlier deliveries:
					  Attempt 1 in claude: prompt certified, scope latest_versions""");
		}
	}

	/**
	 * Verifies that {@code status} of a target whose evaluator setting a later prompt-uncertified delivery followed
	 * reports the later entry with its label and claim, compares its conditions like a record's, and reports the earlier
	 * prompt certification as historical, naming the prompt file that the later delivery changed. The report never
	 * presents the later entry as a prompt certification.
	 */
	@Test
	public void statusReportsLaterUncertifiedEntry() throws Exception
	{
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation());
			Files.writeString(repository.root().resolve("CLAUDE.md"), "Be terse.\n");
			writeRecord(repository, "Be brief.\n", _ ->
			{
			});
			appendDeliveryEntry(repository, "Be terse.\n");

			ObjectNode status = output(repository, List.of("status", "CLAUDE.md"));

			requireThat(status.get("status").asString(), "status").isEqualTo("improved, prompt not certified");
			JsonNode latest = status.get("latest");
			requireThat(latest.size(), "latestSize").isEqualTo(1);
			requireThat(latest.get(0).get("label").asString(), "label").isEqualTo("improved, prompt not certified");
			requireThat(latest.get(0).has("scope"), "hasScope").isFalse();
			requireThat(latest.get(0).get("applicability").get("status").asString(), "applicability").
				isEqualTo("current");
			JsonNode superseded = latest.get(0).get("superseded_prompt_certification");
			requireThat(superseded.get("label").asString(), "supersededLabel").isEqualTo("prompt certified");
			requireThat(superseded.get("applicability").asString(), "supersededApplicability").isEqualTo("historical");
			requireThat(superseded.get("changed_sources").get(0).asString(), "changedSources").isEqualTo("CLAUDE.md");
			requireThat(status.get("earlier").get(0).get("label").asString(), "earlierLabel").isEqualTo("prompt certified");
			requireThat(status.get("summary").asString(), "summary").
				contains("Latest delivery in claude: improved, prompt not certified").
				contains("Attempt 1: proven better than the incumbent in formatting, none proven worse (current)").
				contains("This delivery is not a prompt certification.").
				contains("Earlier prompt certification, attempt 1 (scope latest_versions): historical, followed by this " +
					"delivery; changed sources: CLAUDE.md").
				doesNotContain("Latest prompt certification").doesNotContain("Prompt certified for the following environment");
		}
	}

	/**
	 * Verifies that {@code status} of a target whose evaluator setting a later {@code incumbent kept} entry followed,
	 * with every source that the prompt certification certified unchanged, reports the earlier prompt certification as
	 * current, and that the entry itself is still not a prompt certification.
	 */
	@Test
	public void statusKeepsPromptCertificationCurrent() throws Exception
	{
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation());
			Files.writeString(repository.root().resolve("CLAUDE.md"), "Be brief.\n");
			writeRecord(repository, "Be brief.\n", _ ->
			{
			});
			appendDeliveryEntry(repository, "Be brief.\n", DeliveryLabel.INCUMBENT_KEPT);

			ObjectNode status = output(repository, List.of("status", "CLAUDE.md"));

			JsonNode superseded = status.get("latest").get(0).get("superseded_prompt_certification");
			requireThat(superseded.get("label").asString(), "supersededLabel").isEqualTo("prompt certified");
			requireThat(superseded.get("applicability").asString(), "supersededApplicability").isEqualTo("current");
			requireThat(superseded.get("changed_sources").size(), "changedSources").isEqualTo(0);
			requireThat(status.get("summary").asString(), "summary").
				contains("This delivery is not a prompt certification.").
				contains("Earlier prompt certification, attempt 1 (scope latest_versions): current").
				doesNotContain("historical");
		}
	}

	/**
	 * Verifies that a new campaign's proposal reports the earlier prompt certification as current after an
	 * {@code incumbent kept} entry whose sources match the prompt certification's.
	 */
	@Test
	public void proposalKeepsPromptCertificationCurrent() throws Exception
	{
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation());
			Files.writeString(repository.root().resolve("CLAUDE.md"), "Be brief.\n");
			writeRecord(repository, "Be brief.\n", _ ->
			{
			});
			appendDeliveryEntry(repository, "Be brief.\n", DeliveryLabel.INCUMBENT_KEPT);

			CommandResult started = repository.core().start(Path.of("CLAUDE.md"));

			requireThat(proposalText(started), "proposal").
				contains("Earlier prompt certification, attempt 1 (scope latest_versions): current").
				doesNotContain("historical, followed by this delivery");
		}
	}

	/**
	 * Appends the entry of an improvement of {@code CLAUDE.md} that was kept without prompt certification to the target's
	 * history, as such a delivery would, under the conditions that {@link #writeRecord} records by default.
	 *
	 * @param repository the test project
	 * @param promptText the text whose hash the entry holds for {@code CLAUDE.md}
	 * @throws IOException if the history cannot be read or written
	 */
	private static void appendDeliveryEntry(Repository repository, String promptText) throws IOException
	{
		appendDeliveryEntry(repository, promptText, DeliveryLabel.IMPROVED_PROMPT_NOT_CERTIFIED);
	}

	/**
	 * Appends the entry of a delivery of {@code CLAUDE.md} that was prompt not certified to the target's history, under
	 * the conditions that {@link #writeRecord} records by default.
	 *
	 * @param repository the test project
	 * @param promptText the text whose hash the entry holds for {@code CLAUDE.md}
	 * @param label the delivery's label, which is {@code improved, prompt not certified} or {@code incumbent kept}
	 * @throws IOException if the history cannot be read or written
	 */
	private static void appendDeliveryEntry(Repository repository, String promptText, DeliveryLabel label)
		throws IOException
	{
		Map<MeasurementCondition, String> values = new EnumMap<>(MeasurementCondition.class);
		values.put(MeasurementCondition.PROVIDER, Harness.CLAUDE.commandName());
		values.put(MeasurementCondition.HARNESS_VERSION, "1.0");
		values.put(MeasurementCondition.SESSION_ENVIRONMENT_VERSION,
			String.valueOf(FakeSessionPort.SESSION_ENVIRONMENT_VERSION));
		values.put(MeasurementCondition.EVALUATOR, String.valueOf(FakeSessionPort.EVALUATOR_VERSION));
		values.put(MeasurementCondition.MODEL, "model-a");
		int attempt = 0;
		List<String> provenBetter = List.of();
		if (label == DeliveryLabel.IMPROVED_PROMPT_NOT_CERTIFIED)
		{
			attempt = 1;
			provenBetter = List.of("formatting");
		}
		DeliveryEntry entry = new DeliveryEntry(Path.of("CLAUDE.md"), label, attempt,
			provenBetter, Sha256.of("Be brief.\n".getBytes(StandardCharsets.UTF_8)),
			Map.of(Path.of("CLAUDE.md"), Sha256.of(promptText.getBytes(StandardCharsets.UTF_8))),
			new MeasurementIdentity(values));
		PromptCertificationHistoryJson codec = new PromptCertificationHistoryJson(JSON);
		Path file = repository.root().resolve(PromptTestLocations.promptCertificationHistory(entry.target()));
		Files.write(file, codec.write(codec.read(file).appended(entry)));
	}

	/**
	 * Verifies that a new campaign's proposal reports the target's history like {@code status} does: the latest record
	 * of each harness and the earlier records.
	 * Two evaluator setting records are needed to distinguish the latest record from earlier history. Starting the
	 * proposal includes the guard pilot with scripted sessions before the command presents that history.
	 */
	@Test
	public void proposalListsEarlierPromptCertifications() throws Exception
	{
		// Requirement: R-M6
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation());
			writeRecord(repository, "Be brief.\n", 1, _ ->
			{
			});
			writeRecord(repository, "Be brief.\n", 2, _ ->
			{
			});

			CommandResult started = repository.core().start(Path.of("CLAUDE.md"));

			requireThat(proposalText(started), "proposal").contains("## Incumbent prompt certification").
				contains("Attempt 2: prompt certified").contains("""
					Earlier deliveries:
					  Attempt 1 in claude: prompt certified, scope latest_versions""");
		}
	}

	/**
	 * Verifies that {@code status} of a target whose history file is malformed refuses with the file and the JSON path
	 * of the problem instead of reporting a partial history.
	 */
	@Test
	public void statusRefusesMalformedHistory() throws Exception
	{
		// Requirement: R-M6
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation());
			Path file = repository.root().resolve(PromptTestLocations.promptCertificationHistory(Path.of("CLAUDE.md")));
			Files.createDirectories(file.getParent());
			Files.writeString(file, "{\"format_version\": 1, \"records\": [\"text\"]}\n");

			IOException failure = null;
			try
			{
				repository.core().status("CLAUDE.md");
			}
			catch (IOException e)
			{
				failure = e;
			}

			requireThat(failure, "failure").isNotNull();
			requireThat(failure.getMessage(), "message").contains("prompt-certifications.json").contains("records[0]");
		}
	}

	/**
	 * Verifies that {@code status} of a target that has a campaign reports the campaign, even when a prompt certification
	 * record exists too.
	 * <p>
	 * This test can take one second or longer when it runs first in its JVM: it writes a prompt certification record,
	 * starts a campaign with its guard pilot trials and reads its status twice through the public commands; loading and
	 * compiling the classes of those commands, which the first test in a JVM to use them does, takes most of that time.
	 */
	@Test
	public void statusOfTargetReportsItsCampaign() throws Exception
	{
		// Requirement: R-M6, R-W9
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation());
			writeRecord(repository, "Be brief.\n", _ ->
			{
			});
			String id = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();

			ObjectNode status = output(repository, List.of("status", "CLAUDE.md"));

			requireThat(status.get("campaign").asString(), "campaign").isEqualTo(id);
			requireThat(output(repository, List.of("status", id)).get("campaign").asString(), "byId").
				isEqualTo(id);
		}
	}

	/**
	 * Verifies that a target's finished campaign does not hide a prompt certification record: {@code status} of the
	 * target reports the record, and {@code status} of the campaign's identifier still reports the campaign.
	 */
	@Test
	public void recordOutranksFinishedCampaign() throws Exception
	{
		// Requirement: R-M6
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation());
			String id = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();
			Campaign finished = new Builder().header(repository.load(id).header().withLifecycle(Lifecycle.FINISHED)).
				confirmed().outcome(Outcome.BELOW_MINIMUM).build();
			OptimizerCommandScopeSecrets.getOptimizerCommandScopeAccess().store(repository.scope()).replaceSnapshot(finished);
			writeRecord(repository, "Be brief.\n", _ ->
			{
			});

			ObjectNode status = output(repository, List.of("status", "CLAUDE.md"));

			requireThat(status.get("status").asString(), "status").isEqualTo("prompt certified");
			requireThat(status.get("campaign").isNull(), "campaignIsNull").isTrue();
			requireThat(output(repository, List.of("status", id)).get("campaign").asString(), "byId").
				isEqualTo(id);
		}
	}

	/**
	 * Verifies that {@code status} of a finished campaign whose prompt certified candidate was delivered shows the
	 * environment of the delivered prompt certification's record while cleanup has not removed the campaign, and shows
	 * none when the target's history holds no record of the delivered attempt.
	 */
	@Test
	public void finishedCampaignShowsEnvironment() throws Exception
	{
		// Requirement: R-M7
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation());
			String id = "campaign-1";
			Builder builder = new Builder().header(new Header(id, repository.root(),
				repository.root().resolve("CLAUDE.md"), Harness.CLAUDE, Lifecycle.FINISHED)).confirmed();
			builder.promptCertificationAttempt(1);
			Campaign finished = builder.outcome(Outcome.PROMPT_CERTIFIED).
				delivery(new DeliveryRequest(new Candidate(1, Builder.snapshot("candidate-1")), 1, Outcome.PROMPT_CERTIFIED)).
				build();
			OptimizerCommandScopeSecrets.getOptimizerCommandScopeAccess().store(repository.scope()).replaceSnapshot(finished);

			String withoutRecord = repository.core().status(id).summary(ZoneOffset.UTC);
			requireThat(withoutRecord, "withoutRecord").doesNotContain("Prompt certified for the following environment:");

			PromptCertificationRecord record = new PromptCertificationRecord(Path.of("CLAUDE.md"), 1,
				PromptCertificationScope.LATEST_VERSIONS,
				PromptCertificationParameters.current(1, Contract.DEFAULT_MINIMUM_PASS_RATE), List.of(),
				Map.of(Path.of("CLAUDE.md"), Sha256.of("Be brief.\n".getBytes(StandardCharsets.UTF_8))),
				finished.attempt(1).identity());
			Path file = repository.root().resolve(PromptTestLocations.promptCertificationHistory(record.target()));
			Files.createDirectories(file.getParent());
			Files.write(file,
				new PromptCertificationHistoryJson(JSON).write(PromptCertificationHistory.EMPTY.appended(record)));

			String summary = repository.core().status(id).summary(ZoneOffset.UTC);

			requireThat(summary, "summary").contains("\nPrompt certified for the following environment:\n\n").
				contains("\nPrompt files loaded: CLAUDE.md");
		}
	}

	/**
	 * Verifies that {@code status} from a harness other than the one that certified the target leaves the
	 * harness-specific conditions unchecked instead of changed, so the prompt certification stays current.
	 */
	@Test
	public void otherHarnessLeavesConditionsUnchecked() throws Exception
	{
		// Requirement: R-M6
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation());
			writeRecord(repository, "Be brief.\n", values -> values.put(MeasurementCondition.HARNESS_VERSION, "0.9"));

			CommandResult result;
			try (TestOptimizerCommandScope<FakeSessionPort> codex = TestOptimizerCommandScope.of(Harness.CODEX,
				repository.root()))
			{
				result = new OptimizerCore(codex).status("CLAUDE.md");
			}

			Applicability applicability = result.promptCertification().latest().getFirst().applicability();
			requireThat(applicability.status(), "applicability").isEqualTo(Applicability.Status.CURRENT);
			requireThat(applicability.changed(), "changed").isEmpty();
			requireThat(applicability.unchecked(), "unchecked").isEqualTo(List.of(MeasurementCondition.EVALUATOR,
				MeasurementCondition.MODEL, MeasurementCondition.PROVIDER, MeasurementCondition.HARNESS_VERSION,
				MeasurementCondition.SESSION_ENVIRONMENT_VERSION));
			requireThat(result.summary(ZoneOffset.UTC), "summary").contains("""
				Attempt 1: prompt certified
				  Not checked: evaluator version, trial model, harness, harness version, session environment version.

				Prompt certified for the following environment:
				""");
		}
	}

	/**
	 * Verifies that {@code status} of a target that has neither a campaign nor a prompt certification record is refused.
	 */
	@Test
	public void statusOfUnknownTargetIsRefused() throws Exception
	{
		// Requirement: R-M6, R-W9
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation());

			String message = refusal(() -> repository.core().status("CLAUDE.md"));

			requireThat(message, "message").isEqualTo("No campaign or prompt certification record exists for CLAUDE.md.");
		}
	}

	/**
	 * Verifies that a new campaign's proposal shows the incumbent's prompt certification from the target's record,
	 * compared with what CAT knows when it presents the proposal.
	 */
	@Test
	public void proposalShowsIncumbentHistory() throws Exception
	{
		// Requirement: R-M6, R-W9
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation());
			writeRecord(repository, "Be brief.\n", values -> values.put(MeasurementCondition.EVALUATOR, "0"));

			CommandResult started = repository.core().start(Path.of("CLAUDE.md"));

			requireThat(proposalText(started), "proposal").contains("""

				## Incumbent prompt certification history

				Prompt certification history of CLAUDE.md
				Latest prompt certification in claude: scope latest_versions (every cell of each model family's latest \
				version)
				Attempt 1: prompt certified (historical; changed: evaluator)
				  Not checked: trial model.
				""");
		}
	}

	/**
	 * Verifies that a removal that keeps failing does not fail other commands: a command for another target
	 * succeeds and warns with the path and the cause, a refused command carries the same warning, and the removal
	 * stays recorded for the next command.
	 *
	 * This test can exceed one second because it starts campaigns for two targets and exercises a refused command
	 * while checking that failed removal remains persisted and its warning reaches both command outputs.
	 */
	@Test
	public void failingRemovalWarnsOtherCommands() throws Exception
	{
		// Requirement: R-W9
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			// Claude Code reads the rule from the project, so trials load it without a trial plugin
			Path rule = Path.of(".claude/rules/kind.md");
			Repository repository = repository(scope, _ -> singleTestDerivation(), Set.of(Path.of("CLAUDE.md"), rule));
			Files.createDirectories(repository.root().resolve(rule).getParent());
			Files.writeString(repository.root().resolve(rule), "Be kind.\n");
			configure(repository.root(), rule, NO_PLUGINS);
			String id = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();
			FileCampaignStore.recordRemoval(repository.campaigns(), id, Yielding.fileReplacer());
			// Git refuses the removal in a base whose ".git" is not a Git file, and the optimization worktree stays
			String gitFailure = "Git command failed: git worktree remove: fatal: not a git repository: .git";
			repository.forks().failRemovalWith(new IOException(gitFailure));
			String warningStart = "Could not remove the files of campaign " + id + ": ";
			String warningEnd = ". The next command retries the removal.";

			ObjectNode started = output(repository, List.of("start", PortablePaths.text(rule)));

			requireThat(started.get("proposal_file").isNull(), "proposalIsNull").isFalse();
			String summary = started.get("summary").asString();
			requireThat(summary, "summary").contains("\n" + warningStart).endsWith(warningEnd);
			String warning = summary.substring(summary.indexOf(warningStart));
			requireThat(warning, "warning").contains(gitFailure);
			// The host shows the proposal instead of the summary, so the warning is in the message too
			requireThat(started.get("message").asString(), "message").endsWith(warning);
			String message = refusal(() -> repository.core().stop("no-such-campaign"));
			requireThat(message, "message").isEqualTo("No campaign has the identifier no-such-campaign.\n" +
				warning);
			requireThat(FileCampaignStore.removals(repository.campaigns()), "removals").isEqualTo(List.of(id));
		}
	}

	/**
	 * Verifies that a command that removes its campaign's files says so in its summary: retaining the incumbent after
	 * a prompt certified attempt ends the campaign and removes its files.
	 * <p>
	 * One start creates the stored proposal, its draft tests and the incumbent overlay needed by public choice and
	 * delivery handling. The fixture seeds the completed prompt certification evidence rather than replaying its trials,
	 * then retaining the incumbent delivers those tests and removes the campaign directory. This start and choice can
	 * take one second or longer during a parallel build. A campaign snapshot alone would omit the draft and overlay
	 * artifacts needed to reach the asserted removal summary and absent directory.
	 *
	 * @param background whether the choice runs in background mode
	 */
	@Test(dataProvider = "backgroundAdvancingCommands")
	public void removalIsReported(boolean background) throws Exception
	{
		// Requirement: R-W9
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation());
			String id = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();
			Campaign started = repository.load(id);
			Campaign built = new Builder().header(started.header()).confirmed().working(1).
				promptCertificationAttempt(1).cell("formatting", 100, 0).cell("safety", 100,
				0).outcome(Outcome.PROMPT_CERTIFIED).
				campaign().outcome(Outcome.PROMPT_CERTIFIED).build();
			// The optimization worktree holds the started campaign's working candidate, whose overlay is saved
			Campaign tradeOff = new Campaign(built.header(), built.ceiling(), built.lineages(), built.identity(),
				started.incumbent(), built.candidates(), built.promptAuthorAttempts(), started.development(), built.baseline(),
				built.attempts(), built.trials(), built.sequences(), built.evidenceRevision(), built.windows(),
				built.throttle(), List.of(new PendingDecision.RegressionTradeOff(1)),
				built.revisionRequested(), built.outcome(), built.delivery(), built.optimization(),
				built.answeredWarnings(), built.testRevisions(), built.plugins());
			OptimizerCommandScopeSecrets.getOptimizerCommandScopeAccess().store(repository.scope()).replaceSnapshot(tradeOff);

			List<String> arguments = List.of("decide", id, "retain_incumbent");
			if (background)
			{
				arguments = List.of("decide", id, "retain_incumbent", "--background");
				Path directory = repository.directory(id);
				repository.scope().backgroundNotice = _ ->
					requireThat(Files.notExists(directory), "deliveryAndCleanupBeforeNotice").isTrue();
				repository.scope().backgroundNoticeFailure = "queue denied after delivery";
			}
			ObjectNode chosen = output(repository, arguments);

			requireThat(chosen.get("summary").asString(), "summary").
				endsWith("\nRemoved the campaign's files from .cat/sessions/.");
			requireThat(Files.notExists(repository.directory(id)), "directoryIsAbsent").isTrue();
			if (background)
			{
				ObjectNode status = output(repository, List.of("status", id));
				requireThat(status.path("status"), "storedStatus").isEqualTo(chosen.path("status"));
				requireThat(status.path("delivery_result"), "storedDelivery").isEqualTo(chosen.path("delivery_result"));
				requireThat(status.path("summary").asString(), "noticeFailure").contains("queue denied after delivery");
			}
		}
	}

	/**
	 * Verifies that {@code stop} and {@code decide} reach the campaign's driver: a cancel is applied, and a choice
	 * the campaign does not wait for is refused by the driver.
	 * <p>
	 * A stored confirmed campaign and a captured-inventory fork provide the context that these commands read. Seeding
	 * them directly keeps the assertions on the returned and persisted lifecycle and the refused choice, without
	 * replaying proposal derivation or confirmation.
	 */
	@Test
	public void chooseAndCancelReachTheDriver() throws Exception
	{
		// Requirement: R-I2
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation());
			String id = "campaign-1";
			Header header = new Header(id, repository.root(), repository.root().resolve("CLAUDE.md"), Harness.CLAUDE,
				Lifecycle.ACTIVE);
			ForkView fork = repository.scope().forks().create(repository.root(), repository.directory(id),
				Set.of(Path.of("CLAUDE.md")));
			Overlay incumbent = Overlay.of(fork.inventory());
			new FileCandidateOverlays(repository.directory(id), fork.inventory(), repository.scope().json(),
				Yielding.fileReplacer()).save(incumbent);
			Campaign campaign = Campaign.start(header, Campaign.DEFAULT_CEILING, incumbent.identity(), Builder.OBSERVED);
			Campaign confirmed = Transitions.apply(campaign, new CampaignEvent.Confirm(
				new Builder().confirmed().build().contract(), Builder.contractHash(), 17));
			OptimizerCommandScopeSecrets.getOptimizerCommandScopeAccess().store(repository.scope()).
				replaceSnapshot(confirmed);
			CommandResult cancelled = repository.core().stop(id);
			requireThat(cancelled.status().lifecycle(), "lifecycle").isEqualTo(Lifecycle.CANCELLED);
			requireThat(repository.load(id).lifecycle(), "stored").isEqualTo(Lifecycle.CANCELLED);
			CommandRefusedException refusal = null;
			try
			{
				repository.core().decide(id, Choice.STOP, 0, 0);
			}
			catch (CommandRefusedException e)
			{
				refusal = e;
			}
			requireThat(refusal, "refusal").isNotNull();
			requireThat(refusal.getMessage(), "message").contains("does not accept this command now");
		}
	}

	/**
	 * Verifies that {@code decide use_editable_files} answers a pending warning about an edit to an external file,
	 * which is read-only, and records the warning as answered so that a later report of it asks the user nothing.
	 * <p>
	 * This test can take one second or longer when it runs first in its JVM: it starts and confirms a campaign, then
	 * answers a warning and a later report of it through the public commands; loading and compiling the classes of those
	 * commands, which the first test in a JVM to use them does, takes most of that time.
	 *
	 * @throws Exception if the owned repository or store fails
	 */
	@Test
	public void useEditableFilesAnswersTheWarning() throws Exception
	{
		// Requirement: R-W4
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation());
			String id = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();
			repository.core().approve(id, proposalId(repository, id), PromptCertificationScope.LATEST_VERSIONS);
			Path target = Path.of("/external/shared.md").toAbsolutePath();
			BlockedEdit warning = new BlockedEdit("R1", Path.of("shared.md"), target,
				Limit.EXTERNAL_TARGET_READ_ONLY, List.of(BlockedEdit.Choice.USE_EDITABLE_FILES,
				BlockedEdit.Choice.STOP_CAMPAIGN, BlockedEdit.Choice.REVISE_CAMPAIGN));
			// The scripted contract author yields no supported output, which leaves a pending decision about it; clear
			// the pending decisions so that the blocked-edit warning becomes the decision asked now
			Campaign c = repository.load(id);
			Campaign confirmed = new Campaign(c.header(), c.ceiling(), c.lineages(), c.identity(), c.incumbent(),
				c.candidates(), c.promptAuthorAttempts(), c.development(), c.baseline(), c.attempts(),
				c.trials(), c.sequences(), c.evidenceRevision(), c.windows(), c.throttle(),
				List.of(), c.revisionRequested(), c.outcome(), c.delivery(), c.optimization(),
				c.answeredWarnings(), c.testRevisions(), c.plugins());
			Campaign warned = Transitions.apply(confirmed, new CampaignEvent.WarnBlockedEdits(List.of(warning)));
			OptimizerCommandScopeSecrets.getOptimizerCommandScopeAccess().store(repository.scope()).replaceSnapshot(warned);
			requireThat(warned.choices(), "choices").isEqualTo(List.of(Choice.USE_EDITABLE_FILES, Choice.STOP));

			CommandResult result = repository.core().decide(id, Choice.USE_EDITABLE_FILES, 0, 0);
			requireThat(result.status().blockedEdits(), "warnings").isEmpty();
			Campaign stored = repository.load(id);
			requireThat(stored.pending(), "pending").isNull();
			requireThat(stored.answeredWarnings(), "answeredWarnings").isEqualTo(List.of(warning));
		}
	}

	/**
	 * Verifies that retaining the incumbent delivers the prompt tests and removes the campaign's working files.
	 *
	 * @throws Exception if the owned repository or store fails
	 */
	@Test
	public void retainIncumbentDeliversPromptTests() throws Exception
	{
		certifiedTradeOffDeliversPromptTests(Choice.RETAIN_INCUMBENT);
	}

	/**
	 * Verifies that the CLI delivers an accepted candidate and reports its evaluator setting as historical when the
	 * user adds a project loader file after the fork.
	 * <p>
	 * The fixture starts and confirms the campaign, writes a loader configuration after the fork and delivers a
	 * changed candidate through the public choice command. This exercises the historical-prompt-certification report
	 * alongside filesystem delivery and cleanup with precomputed prompt certification evidence.
	 *
	 * @throws Exception if the owned repository or store fails
	 */
	@Test
	public void acceptedTradeOffReportsLoaderChange() throws Exception
	{
		certifiedTradeOffDeliversPromptTests(Choice.ACCEPT_TRADE_OFF);
	}

	/**
	 * Exercises the public choice and verifies delivery of the prompt tests and removal of the campaign files.
	 * <p>
	 * The fixture saves a changed candidate and seeds its certified, proven-worse formal evidence instead of running
	 * formal trials. The public start, confirmation and choice, plus filesystem delivery and cleanup, are needed to
	 * prove the combined result and can exceed one second during a parallel build.
	 *
	 * @param choice the decision after prompt certification
	 * @throws Exception if the owned repository or store fails
	 */
	private static void certifiedTradeOffDeliversPromptTests(Choice choice) throws Exception
	{
		// Requirement: R-W11
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> derivation(_ ->
			{
			}));
			String id = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();
			repository.core().approve(id, proposalId(repository, id), PromptCertificationScope.LATEST_VERSIONS);
			String target = Files.readString(repository.root().resolve("CLAUDE.md"), StandardCharsets.UTF_8);
			// A prompt certified attempt that proved a regression waits for the user to accept it or keep the incumbent
			Campaign c = repository.load(id);
			ForkView fork = repository.forks().open(repository.root(), repository.directory(id));
			FileCandidateOverlays snapshots = new FileCandidateOverlays(repository.directory(id), fork.inventory(),
				repository.scope().json(), Yielding.fileReplacer());
			Path prompt = Path.of("CLAUDE.md");
			Overlay changed = snapshots.require(c.incumbent().snapshot()).write(prompt,
				new FileContent("Use a different answer.\n".getBytes(StandardCharsets.UTF_8)),
				((FileEntry.RegularFile) fork.inventory().entries().get(prompt)).permissions());
			snapshots.save(changed);
			fork.workspace().materialize(changed);
			Candidate candidate = new Candidate(1, changed.identity());
			MeasurementIdentity observed = c.identity().extendWith(Builder.OBSERVED);
			ComparisonBoundaries comparison = Boundaries.comparison(Boundaries.STANDARD_CAP, 250, 0, 2);
			DecisionBoundaries boundaries = Boundaries.decision(Boundaries.STANDARD_CAP, 100, 50, 5,
				List.of(comparison, comparison, comparison));
			Campaign evidence = new Builder().confirmed(c.contract(), c.lineage().number()).identity(observed).
				promptCertificationAttempt(1).candidate(candidate).boundaries(boundaries).
				cell("formatting", 100, 0).cell("plain_list", 100, 0).cell("safety", 200, 2).
				outcome(Outcome.PROMPT_CERTIFIED).build();
			Campaign waiting = new Campaign(c.header(), c.ceiling(), c.lineages(), observed, c.incumbent(),
				1, c.promptAuthorAttempts(), Development.start(candidate, c.development().series() + 1),
				c.baseline(), evidence.attempts(),
				c.trials(), c.sequences(), c.evidenceRevision(), c.windows(), c.throttle(),
				List.of(new PendingDecision.RegressionTradeOff(1)), c.revisionRequested(), Outcome.PROMPT_CERTIFIED,
				c.delivery(), c.optimization(), c.answeredWarnings(), c.testRevisions(), c.plugins());
			OptimizerCommandScopeSecrets.getOptimizerCommandScopeAccess().store(repository.scope()).replaceSnapshot(waiting);
			requireThat(waiting.attempt(1).outcome(), "attemptOutcome").isEqualTo(Outcome.PROMPT_CERTIFIED);
			requireThat(DecisionTable.attemptDecision(waiting.attempt(1)), "attemptDecision").
				isEqualTo(DecisionTable.AttemptDecision.PROMPT_CERTIFIED_PROVEN_WORSE);
			requireThat(fork.workspace().scanWorktree().entries(), "candidateWorktree").
				isEqualTo(changed.snapshot().entries());
			requireThat(waiting.choices(), "choices").contains(Choice.RETAIN_INCUMBENT);

			boolean accepted = choice == Choice.ACCEPT_TRADE_OFF;
			Path loader = repository.root().resolve(repository.scope().loaderConfiguration().getFirst());
			String newSettings = "{}\n";
			if (accepted)
			{
				Files.createDirectories(loader.getParent());
				Files.writeString(loader, newSettings);
			}
			String selection = new ChoiceItem(choice, 0, false, 0).id();
			ObjectNode result = output(repository, List.of("decide", id, selection));

			JsonNode delivery = result.path("delivery_result");
			requireThat(delivery.path("result").asString(), "delivery").isEqualTo("delivered");
			if (accepted)
			{
				requireThat(delivery.path("label").asString(), "label").isEqualTo("prompt certified");
				requireThat(delivery.at("/applicability/status").asString(), "applicability").isEqualTo("historical");
				requireThat(delivery.at("/applicability/changed/0").asString(), "changed").
					isEqualTo("loader_configuration");
				requireThat(Files.readString(loader), "loader").isEqualTo(newSettings);
				target = "Use a different answer.\n";
				Path history = repository.root().resolve(PromptTestLocations.promptCertificationHistory(prompt));
				PromptCertificationRecord record = new PromptCertificationHistoryJson(JSON).read(history).records().getFirst();
				MeasurementCondition configuration = MeasurementCondition.LOADER_CONFIGURATION;
				String measuredLoader = waiting.attempt(1).identity().values().get(configuration);
				requireThat(measuredLoader, "measuredLoader").isNotBlank();
				requireThat(record.identity().values().get(configuration), "recordedLoader").isEqualTo(measuredLoader);
			}
			else
				requireThat(delivery.has("label"), "hasLabel").isFalse();
			requireThat(Files.readString(repository.root().resolve(prompt), StandardCharsets.UTF_8), "target").
				isEqualTo(target);
			requireThat(c.contract().tests(), "tests").isNotEmpty();
			for (PromptTest test : c.contract().tests())
			{
				Path directory = repository.root().resolve(".cat/tests/CLAUDE").resolve(test.id());
				requireThat(directory.resolve(PromptTestFiles.SCENARIO), "scenario").withContext(test.id(), "id").
					isRegularFile();
				requireThat(directory.resolve(ValuesFile.NAME), "values").withContext(test.id(), "id").isRegularFile();
			}
			requireThat(Files.notExists(repository.directory(id)), "directoryIsAbsent").isTrue();
		}
	}

	/**
	 * Verifies that conflicts refuse confirmation without changing the campaign, and feedback can resolve them.
	 * <p>
	 * This test can take one second or longer when it runs first in its JVM: it starts a campaign, has its confirmation
	 * refused, revises it and confirms it through the public commands, each of which derives or persists a proposal;
	 * loading and compiling the classes of those commands, which the first test in a JVM to use them does, takes most of
	 * that time.
	 *
	 * @throws IOException if the owned repository cannot be read or written
	 * @throws CommandRefusedException if a command other than the expected refusal is refused
	 * @throws InterruptedException if derivation is interrupted
	 */
	@Test
	public void conflictRefusalAndRevision() throws IOException, CommandRefusedException, InterruptedException
	{
		// Requirement: R-C13
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, count -> derivation(output ->
			{
				ArrayNode conflicts = output.putArray("conflicts");
				if (count == 0)
				{
					ObjectNode conflict = conflicts.addObject();
					conflict.putArray("requirement_ids").add("r1").add("r2");
					conflict.put("evidence", "CLAUDE.md: be brief; give a full explanation.");
					conflict.putArray("resolutions").add("Exempt explanations.").add("Drop brevity.");
					conflict.put("recommended", 1);
					conflict.put("reason", "Keeps the most intent.");
				}
			}));
			String id = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();
			Path snapshot = repository.directory(id).resolve("held_out/campaign.json");
			String before = Files.readString(snapshot);
			try
			{
				repository.core().approve(id, proposalId(repository, id), PromptCertificationScope.LATEST_VERSIONS);
				requireThat(false, "refused").isTrue();
			}
			catch (CommandRefusedException e)
			{
				requireThat(e.getMessage(), "message").isEqualTo("Confirmation is refused because the proposal " +
					"lists conflicting requirements: `r1` and `r2`. Run `request-changes` with feedback that resolves each " +
					"conflict.");
			}
			requireThat(Files.readString(snapshot), "campaignJson").isEqualTo(before);
			repository.core().requestChanges(id, "Exempt full explanations from the brevity requirement.");
			repository.core().approve(id, proposalId(repository, id), PromptCertificationScope.LATEST_VERSIONS);
			requireThat(repository.load(id).isConfirmed(), "confirmed").isTrue();
		}
	}

	/**
	 * Verifies exact formatting of several conflict groups, including one with three identifiers.
	 * <p>
	 * The stored proposal contains two conflict groups. The public
	 * start and confirmation read that proposal and preserve the actual campaign file on refusal. Creating and
	 * validating these inputs can exceed one second during a parallel build.
	 *
	 * @throws IOException if the owned repository cannot be read or written
	 * @throws CommandRefusedException for the expected confirmation refusal
	 * @throws InterruptedException if derivation is interrupted
	 */
	@Test(expectedExceptions = CommandRefusedException.class,
		expectedExceptionsMessageRegExp = ".*Confirmation is refused because the proposal lists conflicting " +
			"requirements: `r1`, `r2` and `r3`; `r2` and `r1`\\. Run `request-changes` with feedback that resolves each " +
			"conflict\\.")
	public void confirmListsEveryBlocker()
		throws IOException, CommandRefusedException, InterruptedException
	{
		// Requirement: R-C13
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> derivation(output ->
			{
				ObjectNode brevity = ((ArrayNode) output.get("requirements")).addObject().put("id", "r3").
					put("description", "Answers stay brief.").put("source", "CLAUDE.md").putNull("trigger");
				brevity.putArray("behaviors").add("too_long");
				ObjectNode formatting = (ObjectNode) output.get("tests").get(0);
				((ArrayNode) formatting.get("requirement_ids")).add("r3");
				((ArrayNode) formatting.get("assertions")).addObject().put("id", "stays_brief").
					put("requirement_id", "r3").put("kind", "effect").put("statement", "The answer stays brief.").
					putNull("tool").put("on_tool_failure", "fail");
				ArrayNode conflicts = output.putArray("conflicts");
				ObjectNode first = conflicts.addObject();
				first.putArray("requirement_ids").add("r1").add("r2").add("r3");
				first.put("evidence", "CLAUDE.md: three incompatible instructions.");
				first.putArray("resolutions").add("Exempt explanations.").add("Drop brevity.");
				first.put("recommended", 1);
				first.put("reason", "Keeps the most intent.");
				ObjectNode second = conflicts.addObject();
				second.putArray("requirement_ids").add("r2").add("r1");
				second.put("evidence", "rules/safety.md: another conflict.");
				second.putArray("resolutions").add("Exempt explanations.").add("Drop brevity.");
				second.put("recommended", 1);
				second.put("reason", "Keeps the most intent.");
			}));
			String id = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();
			Path snapshot = repository.directory(id).resolve("held_out/campaign.json");
			String before = Files.readString(snapshot);
			try
			{
				repository.core().approve(id, proposalId(repository, id), PromptCertificationScope.LATEST_VERSIONS);
			}
			catch (CommandRefusedException e)
			{
				requireThat(e.getMessage(), "message").isEqualTo("Confirmation is refused because the proposal lists " +
					"conflicting requirements: `r1`, `r2` and `r3`; `r2` and `r1`. Run `request-changes` with feedback that " +
					"resolves each conflict.");
				throw e;
			}
			finally
			{
				requireThat(Files.readString(snapshot), "campaignJson").isEqualTo(before);
			}
		}
	}

	/**
	 * Verifies that confirmation is refused when a recorded prompt test's {@code workspace/} links to a prompt file under
	 * another name, whose frozen copy would stand in for the candidate's version that every trial receives, and that the
	 * refusal names the linked file.
	 * <p>
	 * The input includes a recorded scenario and an actual workspace link to the prompt. Public start records that
	 * scenario before confirmation checks its captured workspace. Preparing and validating these files can exceed
	 * one second during a parallel build; an ordinary copied file would not exercise the prompt-link refusal.
	 *
	 * @throws IOException if the project cannot be written
	 * @throws CommandRefusedException for the expected confirmation refusal
	 * @throws InterruptedException if the session wait is interrupted
	 */
	@Test(expectedExceptions = CommandRefusedException.class,
		expectedExceptionsMessageRegExp = ".*every trial.*`formatting` copies `CLAUDE\\.md` to " +
			"`docs/guide\\.md`.*")
	public void confirmRefusesLinkToPromptFile() throws IOException, CommandRefusedException, InterruptedException
	{
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> derivation(output -> ((ObjectNode) output.get("tests").
				get(0)).putArray("regression_scenarios").add(".cat/tests/CLAUDE/formatting/scenario.md")));
			Path test = Files.createDirectories(repository.root().resolve(".cat/tests/CLAUDE/formatting"));
			Files.writeString(test.resolve("scenario.md"), """
				# Formatting

				## Variables

				- **tone**: The tone of the summary.

				## Scenario

				Summarize the notes in {{tone}} style.

				## Assertions

				### keeps_tone

				- **kind**: effect
				- **description**: The summary keeps the {{tone}} tone.
				""");
			Path workspace = Files.createDirectories(test.resolve("workspace/docs"));
			Files.createSymbolicLink(workspace.resolve("guide.md"), Path.of("../../../../../../CLAUDE.md"));

			String id = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();
			repository.core().approve(id, proposalId(repository, id), PromptCertificationScope.LATEST_VERSIONS);
		}
	}

	/**
	 * Verifies that confirmation is refused when a recorded prompt test's {@code workspace/} link reaches a prompt file
	 * that every trial receives through a linked directory of the project, at a path that the trial selection does not
	 * hold, and that the refusal names the path and the prompt file.
	 * <p>
	 * The input includes a recorded scenario, an actual directory link and an actual workspace link. Public start records
	 * that scenario before confirmation checks its captured workspace. Preparing and validating these files can exceed
	 * one second during a parallel build.
	 *
	 * @throws IOException if the project cannot be written
	 * @throws CommandRefusedException for the expected confirmation refusal
	 * @throws InterruptedException if the session wait is interrupted
	 */
	@Test(expectedExceptions = CommandRefusedException.class,
		expectedExceptionsMessageRegExp = ".*every trial.*`formatting` copies `handbook/style\\.md`, which is " +
			"`\\.claude/rules/style\\.md`, to `docs/guide\\.md`.*")
	public void confirmRefusesPromptFileThroughLinkedDir() throws IOException, CommandRefusedException,
		InterruptedException
	{
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> derivation(output -> ((ObjectNode) output.get("tests").
				get(0)).putArray("regression_scenarios").add(".cat/tests/CLAUDE/formatting/scenario.md")),
				Set.of(Path.of("CLAUDE.md"), Path.of(".claude/rules/style.md"), Path.of("handbook")));
			Path rules = Files.createDirectories(repository.root().resolve(".claude/rules"));
			Files.writeString(rules.resolve("style.md"), "Keep summaries short.\n");
			Files.createSymbolicLink(repository.root().resolve("handbook"), Path.of(".claude/rules"));
			Path test = Files.createDirectories(repository.root().resolve(".cat/tests/CLAUDE/formatting"));
			Files.writeString(test.resolve("scenario.md"), """
				# Formatting

				## Variables

				- **tone**: The tone of the summary.

				## Scenario

				Summarize the guide in {{tone}} style.

				## Assertions

				### keeps_tone

				- **kind**: effect
				- **description**: The summary keeps the {{tone}} tone.
				""");
			Path workspace = Files.createDirectories(test.resolve("workspace/docs"));
			Files.createSymbolicLink(workspace.resolve("guide.md"), Path.of("../../../../../../handbook/style.md"));

			String id = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();
			repository.core().approve(id, proposalId(repository, id), PromptCertificationScope.LATEST_VERSIONS);
		}
	}

	/**
	 * Verifies that confirmation is refused when a recorded prompt test's {@code workspace/} links to a file of
	 * {@code docs/rules/}, which every trial receives because the rules directory {@code .claude/rules} is a link to
	 * it, and that the refusal names that link.
	 * <p>
	 * The input includes a recorded scenario, an actual directory link and an actual workspace link. Public start records
	 * that scenario before confirmation checks its captured workspace. Preparing and validating these files can exceed
	 * one second during a parallel build.
	 *
	 * @throws IOException if the project cannot be written
	 * @throws CommandRefusedException for the expected confirmation refusal
	 * @throws InterruptedException if the session wait is interrupted
	 */
	@Test(expectedExceptions = CommandRefusedException.class)
	public void confirmRefusesLinkedRulesDirTarget() throws IOException, CommandRefusedException, InterruptedException
	{
		String input = "docs/rules/style.md, reached through the linked directory .claude/rules -> ../docs/rules";
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repositoryCitingScenario(scope, Set.of(Path.of("CLAUDE.md"), Path.of(".claude/rules"),
				Path.of("docs/rules/style.md")));
			Path rules = Files.createDirectories(repository.root().resolve("docs/rules"));
			Files.writeString(rules.resolve("style.md"), "Keep summaries short.\n");
			Files.createDirectory(repository.root().resolve(".claude"));
			Files.createSymbolicLink(repository.root().resolve(".claude/rules"), Path.of("../docs/rules"));

			try
			{
				confirmWithWorkspaceLink(repository, "docs/rules/style.md");
			}
			catch (CommandRefusedException e)
			{
				requireThat(e.getMessage(), "message").withContext(input, "input").contains("`formatting` copies " +
					"`docs/rules/style.md`, which every trial receives through the link `.claude/rules`, to " +
					"`docs/guide.md`");
				throw e;
			}
			throw new AssertionError("Confirmation accepted a copy of " + input);
		}
	}

	/**
	 * Verifies that confirmation is refused when a recorded prompt test's {@code workspace/} links to
	 * {@code docs/rules/style.md}, which every trial receives only through the rules directory {@code .claude/rules}, a
	 * link to {@code docs/rules/}, and that the refusal names that link. Trials receive another file of
	 * {@code docs/rules/}, {@code CLAUDE.md}, by its name, so {@code .claude/rules} stays a link to that directory and
	 * {@code style.md} is a link to a read-only copy.
	 *
	 * @throws IOException if the project cannot be written
	 * @throws CommandRefusedException for the expected confirmation refusal
	 * @throws InterruptedException if the session wait is interrupted
	 */
	@Test(expectedExceptions = CommandRefusedException.class)
	public void confirmRefusesPartlySelectedDirTarget() throws IOException, CommandRefusedException,
		InterruptedException
	{
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repositoryCitingScenario(scope, Set.of(Path.of("CLAUDE.md"), Path.of(".claude/rules"),
				Path.of("docs/rules/CLAUDE.md"), Path.of("docs/rules/style.md")));
			Path rules = Files.createDirectories(repository.root().resolve("docs/rules"));
			Files.writeString(rules.resolve("CLAUDE.md"), "Follow the style rules.\n");
			Files.writeString(rules.resolve("style.md"), "Keep summaries short.\n");
			Files.createDirectory(repository.root().resolve(".claude"));
			Files.createSymbolicLink(repository.root().resolve(".claude/rules"), Path.of("../docs/rules"));

			try
			{
				confirmWithWorkspaceLink(repository, "docs/rules/style.md");
			}
			catch (CommandRefusedException e)
			{
				requireThat(e.getMessage(), "message").contains("`formatting` copies `docs/rules/style.md`, which every " +
					"trial receives through the link `.claude/rules`, to `docs/guide.md`");
				throw e;
			}
			throw new AssertionError("Confirmation accepted a copy of a file of the partly selected directory");
		}
	}

	/**
	 * Verifies that confirmation is refused when a recorded prompt test's {@code workspace/} links to
	 * {@code docs/claude.md}, which every trial receives because the instruction file {@code packages/CLAUDE.md} is a
	 * link to it, and that the refusal names that link.
	 * <p>
	 * The input includes a recorded scenario, an actual file link and an actual workspace link. Public start records that
	 * scenario before confirmation checks its captured workspace. Preparing and validating these files can exceed
	 * one second during a parallel build.
	 *
	 * @throws IOException if the project cannot be written
	 * @throws CommandRefusedException for the expected confirmation refusal
	 * @throws InterruptedException if the session wait is interrupted
	 */
	@Test(expectedExceptions = CommandRefusedException.class)
	public void confirmRefusesLinkedClaudeMdTarget() throws IOException, CommandRefusedException, InterruptedException
	{
		String input = "docs/claude.md, reached through the linked file packages/CLAUDE.md -> ../docs/claude.md";
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repositoryCitingScenario(scope, Set.of(Path.of("CLAUDE.md"),
				Path.of("packages/CLAUDE.md"), Path.of("docs/claude.md")));
			Path docs = Files.createDirectory(repository.root().resolve("docs"));
			Files.writeString(docs.resolve("claude.md"), "Keep summaries short.\n");
			Path packages = Files.createDirectory(repository.root().resolve("packages"));
			Files.createSymbolicLink(packages.resolve("CLAUDE.md"), Path.of("../docs/claude.md"));

			try
			{
				confirmWithWorkspaceLink(repository, "docs/claude.md");
			}
			catch (CommandRefusedException e)
			{
				requireThat(e.getMessage(), "message").withContext(input, "input").contains("`formatting` copies " +
					"`docs/claude.md`, which every trial receives through the link `packages/CLAUDE.md`, to " +
					"`docs/guide.md`");
				throw e;
			}
			throw new AssertionError("Confirmation accepted a copy of " + input);
		}
	}

	/**
	 * Verifies that confirmation is refused when a recorded prompt test's {@code workspace/} links to
	 * {@code docs/rules.md}, which every trial receives because the contract's referenced file
	 * {@code docs/linked-rules.md} is a link to it, and that the refusal names that link.
	 * <p>
	 * The input includes a recorded scenario, an actual file link and an actual workspace link. Public start records that
	 * scenario before confirmation checks its captured workspace. Preparing and validating these files can exceed
	 * one second during a parallel build.
	 *
	 * @throws IOException if the project cannot be written
	 * @throws CommandRefusedException for the expected confirmation refusal
	 * @throws InterruptedException if the session wait is interrupted
	 */
	@Test(expectedExceptions = CommandRefusedException.class)
	public void confirmRefusesTargetOfLinkedReference() throws IOException, CommandRefusedException,
		InterruptedException
	{
		String input = "docs/rules.md, reached through the linked referenced file docs/linked-rules.md -> rules.md";
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> derivation(output ->
			{
				((ObjectNode) output.get("tests").get(0)).putArray("regression_scenarios").
					add(".cat/tests/CLAUDE/formatting/scenario.md");
				output.putArray("referenced_files").add("docs/linked-rules.md");
			}), Set.of(Path.of("CLAUDE.md"), Path.of("docs/rules.md"), Path.of("docs/linked-rules.md")));
			Path docs = Files.createDirectory(repository.root().resolve("docs"));
			Files.writeString(docs.resolve("rules.md"), "Keep summaries short.\n");
			Files.createSymbolicLink(docs.resolve("linked-rules.md"), Path.of("rules.md"));

			try
			{
				confirmWithWorkspaceLink(repository, "docs/rules.md");
			}
			catch (CommandRefusedException e)
			{
				requireThat(e.getMessage(), "message").withContext(input, "input").contains("`formatting` copies " +
					"`docs/rules.md`, which every trial receives through the link `docs/linked-rules.md`, to " +
					"`docs/guide.md`");
				throw e;
			}
			throw new AssertionError("Confirmation accepted a copy of " + input);
		}
	}

	/**
	 * Verifies that a recorded prompt test whose {@code workspace/} links to a project file beside the directory that a
	 * linked rules directory leads to is confirmed, because no trial receives that file.
	 * <p>
	 * The input includes a recorded scenario, an actual directory link and an actual workspace link. Preparing and
	 * validating these files can exceed one second during a parallel build.
	 *
	 * @throws IOException if the project cannot be written
	 * @throws CommandRefusedException if the project cannot start or confirm a campaign
	 * @throws InterruptedException if the session wait is interrupted
	 */
	@Test
	public void confirmAcceptsFileBesideLinkedRules() throws IOException, CommandRefusedException,
		InterruptedException
	{
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repositoryCitingScenario(scope, Set.of(Path.of("CLAUDE.md"), Path.of(".claude/rules"),
				Path.of("docs/rules/style.md"), Path.of("docs/guide.md")));
			Path rules = Files.createDirectories(repository.root().resolve("docs/rules"));
			Files.writeString(rules.resolve("style.md"), "Keep summaries short.\n");
			Files.writeString(repository.root().resolve("docs/guide.md"), "Ship on Fridays.\n");
			Files.createDirectory(repository.root().resolve(".claude"));
			Files.createSymbolicLink(repository.root().resolve(".claude/rules"), Path.of("../docs/rules"));

			confirmWithWorkspaceLink(repository, "docs/guide.md");
		}
	}

	/**
	 * Returns the {@code tool} field of a proposal's assertion for each way that {@code start} treats the assertion.
	 *
	 * @return null, for an assertion that a model judges, and a program's check
	 */
	@DataProvider
	public Object[][] assertionTools()
	{
		return new Object[][]{{null}, {"pattern turn=1 \"answer(?! without)\""}};
	}

	/**
	 * Verifies that {@code start} refuses a proposal whose workspace file lands on a rules file of the project that is a
	 * link to a file outside the project, although the contract author's session returns its project without the link.
	 *
	 * @param tool the {@code tool} field of the proposal's assertion, or null for an assertion that a model judges
	 * @throws IOException if the project cannot be written
	 * @throws CommandRefusedException if {@code start} is refused
	 * @throws InterruptedException if the session wait is interrupted
	 */
	@Test(dataProvider = "assertionTools")
	public void startRefusesFileAtExternalLinkedRules(String tool) throws IOException, CommandRefusedException,
		InterruptedException
	{
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Path external = scope.add(Files.createTempDirectory("optimizer-external")).toRealPath().
				resolve("shared.md");
			Files.writeString(external, "Shared rules.\n");
			Repository repository = repository(scope,
				_ -> derivation(OptimizerCoreTest.class, "derivation-one-test.json", output ->
				{
					ObjectNode test = (ObjectNode) output.get("tests").get(0);
					((ObjectNode) test.get("assertions").get(0)).put("tool", tool);
					test.putArray("workspace_files").addObject().put("path", ".claude/rules/shared.md").
						put("content", "Ship on Fridays.\n");
				}), Set.of(Path.of("CLAUDE.md"), Path.of(".claude/rules/shared.md")));
			Path rules = Files.createDirectories(repository.root().resolve(".claude/rules"));
			Files.createSymbolicLink(rules.resolve("shared.md"), external);
			repository.sessions().returnProjectsWithoutLinks();

			CommandResult result = repository.core().start(Path.of("CLAUDE.md"));

			requireThat(result.message(), "message").contains("The contract author's proposal is invalid: Prompt test " +
				"`formatting`, values file case 1: .claude/rules/shared.md: A workspace file lands at a path that the " +
				"workspace holds. Give the workspace file another path.");
		}
	}

	/**
	 * Returns each path where every trial receives a link or a linked file only because the rules directory
	 * {@code .claude/rules} is a link to {@code docs/rules/}: a file link of {@code docs/rules/}, a path below a
	 * directory link there, and a regular file of the directory that the directory link leads to.
	 *
	 * @return the workspace file's path, and the collision that {@code start} reports for it
	 */
	@DataProvider
	public Object[][] linkedRulesPaths()
	{
		return new Object[][]{
			{"docs/rules/alias.md", "docs/rules/alias.md: A workspace file lands at a path that the workspace holds"},
			{"docs/rules/shared/new.md",
				"docs/rules/shared: A workspace file needs this path as a directory, but the workspace holds a file there"},
			{"docs/shared/tone.md", "docs/shared/tone.md: A workspace file lands at a path that the workspace holds"}};
	}

	/**
	 * Verifies that {@code start} refuses a proposal whose workspace file lands where every trial receives a link or a
	 * linked file only because of a linked rules directory, although the contract author's session returns its project
	 * without links and without {@code docs/shared/tone.md}, as a session that deleted that file does.
	 *
	 * @param path      the workspace file's path
	 * @param collision the collision that the refusal reports
	 * @throws IOException if the project cannot be written
	 * @throws CommandRefusedException if {@code start} is refused
	 * @throws InterruptedException if the session wait is interrupted
	 */
	@Test(dataProvider = "linkedRulesPaths")
	public void startRefusesFileAtLinkedRulesFile(String path, String collision) throws IOException,
		CommandRefusedException, InterruptedException
	{
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repositoryWithLinkedRules(scope, _ -> derivationWithWorkspaceFile(path));

			CommandResult result = repository.core().start(Path.of("CLAUDE.md"));

			requireThat(result.message(), "message").contains("values file case 1: " + collision + ". Give the " +
				"workspace file another path.");
		}
	}

	/**
	 * Verifies that {@code start} presents a proposal whose workspace file lands at a free path inside a linked rules
	 * directory.
	 *
	 * @throws IOException if the project cannot be written
	 * @throws CommandRefusedException if {@code start} is refused
	 * @throws InterruptedException if the session wait is interrupted
	 */
	@Test
	public void startAcceptsFreeFileInLinkedRules() throws IOException, CommandRefusedException, InterruptedException
	{
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repositoryWithLinkedRules(scope,
				_ -> derivationWithWorkspaceFile("docs/rules/new.md"));

			CommandResult result = repository.core().start(Path.of("CLAUDE.md"));

			requireThat(result.message(), "message").isNull();
		}
	}

	/**
	 * Verifies that {@code start} refuses a proposal whose cited recorded scenario has a workspace file where every
	 * trial receives a link only because of a linked rules directory, although the contract author's session returns its
	 * project without links.
	 *
	 * @throws IOException if the project or the scenario cannot be written
	 * @throws CommandRefusedException if {@code start} is refused
	 * @throws InterruptedException if the session wait is interrupted
	 */
	@Test
	public void startRefusesRecordedFileAtLinkedRules() throws IOException, CommandRefusedException,
		InterruptedException
	{
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repositoryWithLinkedRules(scope,
				_ -> derivation(OptimizerCoreTest::citeRecordedScenario));
			Path workspace = Files.createDirectories(writeCitedScenario(repository).resolve("workspace/docs/rules"));
			Files.writeString(workspace.resolve("alias.md"), "Ship on Fridays.\n");

			CommandResult result = repository.core().start(Path.of("CLAUDE.md"));

			requireThat(result.message(), "message").contains("values file case 1: docs/rules/alias.md: A workspace " +
				"file lands at a path that the workspace holds. Give the workspace file another path.");
		}
	}

	/**
	 * Verifies that {@code start} accepts a recorded prompt test whose {@code workspace/} link goes through a linked file
	 * of the project, although the contract author's session returns its project without that link, and that
	 * {@code approve} confirms the proposal.
	 *
	 * @throws IOException if the project cannot be written
	 * @throws CommandRefusedException if the project cannot start or confirm a campaign
	 * @throws InterruptedException if the session wait is interrupted
	 */
	@Test
	public void startAcceptsLinkThroughLinkedFile() throws IOException, CommandRefusedException,
		InterruptedException
	{
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repositoryCitingScenario(scope,
				Set.of(Path.of("CLAUDE.md"), Path.of("docs/guide.md"), Path.of("docs/linked-guide.md")));
			Path docs = Files.createDirectory(repository.root().resolve("docs"));
			Files.writeString(docs.resolve("guide.md"), "Ship on Fridays.\n");
			Files.createSymbolicLink(docs.resolve("linked-guide.md"), Path.of("guide.md"));
			repository.sessions().returnProjectsWithoutLinks();
			linkCitedWorkspaceFile(repository, "docs/linked-guide.md");

			CommandResult started = repository.core().start(Path.of("CLAUDE.md"));

			requireThat(started.message(), "startMessage").isNull();
			String id = started.status().campaignId();
			repository.core().approve(id, proposalId(repository, id), PromptCertificationScope.LATEST_VERSIONS);
			requireThat(repository.load(id).isConfirmed(), "isConfirmed").isTrue();
		}
	}

	/**
	 * Verifies that {@code start} accepts a recorded prompt test whose {@code workspace/} link goes through a linked
	 * folder of the project, although the contract author's session returns its project without that link, and that
	 * {@code approve} confirms the proposal.
	 *
	 * @throws IOException if the project cannot be written
	 * @throws CommandRefusedException if the project cannot start or confirm a campaign
	 * @throws InterruptedException if the session wait is interrupted
	 */
	@Test
	public void startAcceptsLinkThroughLinkedFolder() throws IOException, CommandRefusedException,
		InterruptedException
	{
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repositoryWithLinkedFolder(scope);
			linkCitedWorkspaceFile(repository, "docs/linked/guide.md");

			CommandResult started = repository.core().start(Path.of("CLAUDE.md"));

			requireThat(started.message(), "startMessage").isNull();
			String id = started.status().campaignId();
			repository.core().approve(id, proposalId(repository, id), PromptCertificationScope.LATEST_VERSIONS);
			requireThat(repository.load(id).isConfirmed(), "isConfirmed").isTrue();
		}
	}

	/**
	 * Verifies that {@code start} refuses a recorded prompt test whose {@code workspace/} link goes through a linked
	 * folder of the project to a file that the folder does not hold.
	 *
	 * @throws IOException if the project cannot be written
	 * @throws CommandRefusedException if {@code start} is refused
	 * @throws InterruptedException if the session wait is interrupted
	 */
	@Test
	public void startRefusesMissingTargetOfLinkedFolder() throws IOException, CommandRefusedException,
		InterruptedException
	{
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repositoryWithLinkedFolder(scope);
			linkCitedWorkspaceFile(repository, "docs/linked/absent.md");

			CommandResult result = repository.core().start(Path.of("CLAUDE.md"));

			requireThat(result.message(), "message").contains("workspace/docs/guide.md: the link's target " +
				"docs/linked/absent.md does not exist;");
		}
	}

	/**
	 * Returns the links of a project that lead outside it.
	 *
	 * @return for each, whether the link is a folder, the file that the workspace link reaches and the refusal
	 */
	@DataProvider
	public Object[][] externalLinks()
	{
		return new Object[][]
			{
				{false, "docs/shared.md", "workspace/docs/guide.md: the link reaches docs/shared.md, a link of the project " +
					"whose target lies outside the project, so no trial can receive it;"},
				{true, "docs/shared/guide.md", "workspace/docs/guide.md: the link's target docs/shared/guide.md leads " +
					"through a link to a place outside the project;"}
			};
	}

	/**
	 * Verifies that {@code start} refuses a recorded prompt test whose {@code workspace/} link goes through a link of the
	 * project that leads outside the project.
	 *
	 * @param folder whether the project's link is the folder that holds the reached file, rather than that file
	 * @param reached the file that the workspace link reaches, relative to the project
	 * @param refusal the part of the refusal that names the problem
	 * @throws IOException if the project cannot be written
	 * @throws CommandRefusedException if {@code start} is refused
	 * @throws InterruptedException if the session wait is interrupted
	 */
	@Test(dataProvider = "externalLinks")
	public void startRefusesLinkThroughExternalLink(boolean folder, String reached, String refusal) throws IOException,
		CommandRefusedException, InterruptedException
	{
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Path external = scope.add(Files.createTempDirectory("optimizer-external")).toRealPath();
			Repository repository = repositoryCitingScenario(scope, Set.of(Path.of("CLAUDE.md"), Path.of(reached)));
			Path link = repository.root().resolve(reached);
			if (folder)
				link = link.getParent();
			Path target = external.resolve(link.getFileName());
			Path file = target;
			if (folder)
			{
				Files.createDirectory(target);
				file = target.resolve("guide.md");
			}
			Files.writeString(file, "Shared rules.\n");
			Files.createDirectories(link.getParent());
			Files.createSymbolicLink(link, target);
			repository.sessions().returnProjectsWithoutLinks();
			linkCitedWorkspaceFile(repository, reached);

			CommandResult result = repository.core().start(Path.of("CLAUDE.md"));

			requireThat(result.message(), "message").contains(refusal);
		}
	}

	/**
	 * Verifies that {@code start} refuses a new prompt test whose directory is a link of the project, although the
	 * contract author's session returns its project without that link.
	 *
	 * @throws IOException if the project cannot be written
	 * @throws CommandRefusedException if {@code start} is refused
	 * @throws InterruptedException if the session wait is interrupted
	 */
	@Test
	public void startRefusesNewTestAtLinkedFolder() throws IOException, CommandRefusedException, InterruptedException
	{
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation(), Set.of(Path.of("CLAUDE.md"),
				Path.of("docs/shared/guide.md"), Path.of(".cat/tests/CLAUDE/formatting")));
			Path shared = Files.createDirectories(repository.root().resolve("docs/shared"));
			Files.writeString(shared.resolve("guide.md"), "Ship on Fridays.\n");
			Path tests = Files.createDirectories(repository.root().resolve(".cat/tests/CLAUDE"));
			Files.createSymbolicLink(tests.resolve("formatting"), Path.of("../../../docs/shared"));
			repository.sessions().returnProjectsWithoutLinks();

			CommandResult result = repository.core().start(Path.of("CLAUDE.md"));

			requireThat(result.message(), "message").contains("the project already holds " +
				"`.cat/tests/CLAUDE/formatting`, which is not a recorded prompt test of the target.");
		}
	}

	/**
	 * Returns two cases of which files of the recorded prompt test {@code formatting} Git tracks: its scenario and
	 * workspace link, or neither. The staged project holds only the tracked ones.
	 *
	 * @return each case's tracked files of the test, relative to the project
	 */
	@DataProvider
	public Object[][] trackedRecordedTestFiles()
	{
		return new Object[][]{
			{Set.of(Path.of(".cat/tests/CLAUDE/formatting/scenario.md"),
				Path.of(".cat/tests/CLAUDE/formatting/workspace/docs/guide.md"))},
			{Set.of()}};
	}

	/**
	 * Verifies that no assertion evaluator session of {@code start} can read a shared file in a test directory that the
	 * {@code workspace/} link of a cited prompt test reaches, when the drafted prompt test drops that link and the
	 * contract author's session returns its project without it.
	 *
	 * @param trackedTestFiles the files of the cited prompt test that Git tracks
	 * @throws IOException if the project cannot be written
	 * @throws CommandRefusedException if {@code start} is refused
	 * @throws InterruptedException if the session wait is interrupted
	 */
	@Test(dataProvider = "trackedRecordedTestFiles")
	public void startHidesLinkedFixtureFromEvaluator(Set<Path> trackedTestFiles) throws IOException,
		CommandRefusedException, InterruptedException
	{
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Path fixture = Path.of(".cat/tests/shared/guide.md");
			Set<Path> tracked = new HashSet<>(trackedTestFiles);
			tracked.add(Path.of("CLAUDE.md"));
			tracked.add(fixture);
			Repository repository = repositoryCitingScenario(scope, tracked);
			Files.createDirectories(repository.root().resolve(fixture).getParent());
			Files.writeString(repository.root().resolve(fixture), "Ship on Fridays.\n");
			linkCitedWorkspaceFile(repository, ".cat/tests/shared/guide.md");
			repository.sessions().returnProjectsWithoutLinks();
			// The contract author removes the link from the drafted test, which leaves the citation to name the fixture
			repository.sessions().returnProjectsWithout(Path.of(DraftDirectory.NAME).
				resolve(".cat/tests/CLAUDE/formatting/workspace/docs/guide.md"));
			List<Boolean> fixtureReadable = Collections.synchronizedList(new ArrayList<>());
			repository.sessions().evaluatorEnd = request ->
			{
				for (Path directory : request.readOnly())
				{
					if (Files.exists(directory.resolve("CLAUDE.md")))
						fixtureReadable.add(Files.exists(directory.resolve(fixture)));
				}
				return null;
			};

			repository.core().start(Path.of("CLAUDE.md"));

			requireThat(fixtureReadable, "fixtureReadable").isNotEmpty().doesNotContain(true);
		}
	}

	/**
	 * Verifies that {@code start}, when it refuses a proposal that it cannot read whole, reports no collision for a
	 * workspace file at a shared file that the {@code workspace/} link of an uncited recorded prompt test reaches,
	 * although the contract author's session returns its project without that link.
	 *
	 * @param trackedTestFiles the files of the recorded prompt test that Git tracks
	 * @throws IOException if the project cannot be written
	 * @throws CommandRefusedException if {@code start} is refused
	 * @throws InterruptedException if the session wait is interrupted
	 */
	@Test(dataProvider = "trackedRecordedTestFiles")
	public void refusalExcusesFileAtRecordedTarget(Set<Path> trackedTestFiles) throws IOException,
		CommandRefusedException, InterruptedException
	{
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repositoryRefusingFile(scope, trackedTestFiles, ".cat/tests/shared/guide.md");

			CommandResult result = repository.core().start(Path.of("CLAUDE.md"));

			requireThat(result.message(), "message").contains("unknown_key").
				doesNotContain("A workspace file lands at a path that the workspace holds");
		}
	}

	/**
	 * Verifies that {@code start}, when it refuses a proposal that it cannot read whole, reports the collision of a
	 * workspace file at a shared file that no {@code workspace/} link reaches, beside one that the link of a recorded
	 * prompt test reaches.
	 *
	 * @param trackedTestFiles the files of the recorded prompt test that Git tracks
	 * @throws IOException if the project cannot be written
	 * @throws CommandRefusedException if {@code start} is refused
	 * @throws InterruptedException if the session wait is interrupted
	 */
	@Test(dataProvider = "trackedRecordedTestFiles")
	public void refusalReportsFileBesideRecordedTarget(Set<Path> trackedTestFiles) throws IOException,
		CommandRefusedException, InterruptedException
	{
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repositoryRefusingFile(scope, trackedTestFiles, ".cat/tests/shared/tone.md");

			CommandResult result = repository.core().start(Path.of("CLAUDE.md"));

			requireThat(result.message(), "message").contains("unknown_key").
				contains(".cat/tests/shared/tone.md: A workspace file lands at a path that the workspace holds");
		}
	}

	/**
	 * Verifies that {@code start}, when it refuses a proposal that it can read whole but that leaves out a recorded
	 * prompt test, reports no collision for a workspace file at a shared file that the {@code workspace/} link of that
	 * test reaches.
	 *
	 * @param trackedTestFiles the files of the recorded prompt test that Git tracks
	 * @throws IOException if the project cannot be written
	 * @throws CommandRefusedException if {@code start} is refused
	 * @throws InterruptedException if the session wait is interrupted
	 */
	@Test(dataProvider = "trackedRecordedTestFiles")
	public void refusalExcusesFileAtTargetOfOmittedTest(Set<Path> trackedTestFiles) throws IOException,
		CommandRefusedException, InterruptedException
	{
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repositoryOmittingRecordedTest(scope, trackedTestFiles,
				output -> addWorkspaceFile(output, ".cat/tests/shared/guide.md"));

			CommandResult result = repository.core().start(Path.of("CLAUDE.md"));

			requireThat(result.message(), "message").contains("no item names the recorded prompt test").
				doesNotContain("A workspace file lands at a path that the workspace holds");
		}
	}

	/**
	 * Creates a repository whose contract author writes a proposal that CAT cannot read whole, with one prompt test that
	 * cites no recorded scenario and has one workspace file. It is otherwise the repository of
	 * {@link #repositoryOmittingRecordedTest}.
	 *
	 * @param scope            removes the repository
	 * @param trackedTestFiles the files of the recorded prompt test that Git tracks
	 * @param workspaceFile    the path of the workspace file, relative to the project
	 * @return the repository
	 * @throws IOException if the repository cannot be written
	 */
	private static Repository repositoryRefusingFile(TemporaryDirectories scope, Set<Path> trackedTestFiles,
		String workspaceFile) throws IOException
	{
		return repositoryOmittingRecordedTest(scope, trackedTestFiles, output ->
		{
			// The unknown key keeps CAT from reading the whole proposal
			output.put("unknown_key", 1);
			addWorkspaceFile(output, workspaceFile);
		});
	}

	/**
	 * Creates a repository whose contract author writes a proposal with one prompt test that cites no recorded scenario,
	 * so that the proposal leaves out the recorded prompt test {@code formatting}. The {@code workspace/} link of that
	 * test reaches {@code .cat/tests/shared/guide.md}. Git tracks that file and {@code .cat/tests/shared/tone.md}. The
	 * contract author's session returns its project without links.
	 *
	 * @param scope            removes the repository
	 * @param trackedTestFiles the files of the recorded prompt test that Git tracks
	 * @param change           changes the contract author's proposal further
	 * @return the repository
	 * @throws IOException if the repository cannot be written
	 */
	private static Repository repositoryOmittingRecordedTest(TemporaryDirectories scope, Set<Path> trackedTestFiles,
		Consumer<ObjectNode> change) throws IOException
	{
		Path fixture = Path.of(".cat/tests/shared/guide.md");
		Path neighbor = Path.of(".cat/tests/shared/tone.md");
		Set<Path> tracked = new HashSet<>(trackedTestFiles);
		tracked.add(Path.of("CLAUDE.md"));
		tracked.add(fixture);
		tracked.add(neighbor);
		Repository repository = repository(scope, _ -> derivation(OptimizerCoreTest.class, "derivation-one-test.json",
			output ->
			{
				// The new ID keeps the drafted test out of the recorded test's directory
				((ObjectNode) output.get("tests").get(0)).put("id", "tone_choice");
				change.accept(output);
			}), tracked);
		Files.createDirectories(repository.root().resolve(fixture).getParent());
		Files.writeString(repository.root().resolve(fixture), "Ship on Fridays.\n");
		Files.writeString(repository.root().resolve(neighbor), "Be calm.\n");
		linkCitedWorkspaceFile(repository, ".cat/tests/shared/guide.md");
		repository.sessions().returnProjectsWithoutLinks();
		return repository;
	}

	/**
	 * Creates a repository whose {@code docs/linked} links to {@code docs/shared/}, which holds {@code guide.md}, and
	 * whose contract author cites the recorded scenario {@code .cat/tests/CLAUDE/formatting/scenario.md}. The contract
	 * author's session returns its project without links.
	 *
	 * @param scope removes the repository
	 * @return the repository
	 * @throws IOException if the repository cannot be written
	 */
	private static Repository repositoryWithLinkedFolder(TemporaryDirectories scope) throws IOException
	{
		Repository repository = repositoryCitingScenario(scope,
			Set.of(Path.of("CLAUDE.md"), Path.of("docs/shared/guide.md"), Path.of("docs/linked")));
		Path shared = Files.createDirectories(repository.root().resolve("docs/shared"));
		Files.writeString(shared.resolve("guide.md"), "Ship on Fridays.\n");
		Files.createSymbolicLink(repository.root().resolve("docs/linked"), Path.of("shared"));
		repository.sessions().returnProjectsWithoutLinks();
		return repository;
	}

	/**
	 * Verifies that {@code start} refuses a proposal whose workspace file lands on a derived source that Git ignores,
	 * before any trial runs, and that the refusal names the campaign, whose revised proposal that moves the file
	 * {@code request-changes} then presents.
	 *
	 * @throws IOException if the project cannot be read or written
	 * @throws CommandRefusedException if {@code request-changes} is refused
	 * @throws InterruptedException if the session wait is interrupted
	 */
	@Test
	public void startRefusesFileAtIgnoredSource() throws IOException, CommandRefusedException, InterruptedException
	{
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, count ->
			{
				if (count == 0)
					return derivationWithWorkspaceFile("extra.local.md");
				// The scripted author keeps the files of the refused draft, so it moves the file by writing its test under
				// another ID, which gives the test another directory
				return derivationWithWorkspaceFile("new.md").replace("\"formatting\"", "\"moved_formatting\"");
			});
			repository.sessions().addDerivedSources(List.of(new DerivedSource("extra.local.md",
				"The harness loads the file by convention.")));

			String refusal = "";
			try
			{
				repository.core().start(Path.of("CLAUDE.md"));
			}
			catch (CommandRefusedException e)
			{
				refusal = e.getMessage();
			}

			requireThat(refusal, "refusal").contains("collide with project files, so the trials could not receive them: " +
				"extra.local.md. Run `request-changes` on campaign ");
			requireThat(repository.sessions().requests(SessionRole.TRIAL), "trials").isEmpty();
			String id = refusal.split("on campaign ", 2)[1].split(" ", 2)[0];
			CommandResult revised = repository.core().requestChanges(id, "move the workspace file");
			requireThat(proposalText(revised), "proposal").contains("moved_formatting");
		}
	}

	/**
	 * Returns a contract author output whose one prompt test has one workspace file.
	 *
	 * @param path the workspace file's path, relative to the project
	 * @return the output as JSON text
	 */
	private static String derivationWithWorkspaceFile(String path)
	{
		return derivation(OptimizerCoreTest.class, "derivation-one-test.json", output -> addWorkspaceFile(output, path));
	}

	/**
	 * Gives the first prompt test of a contract author's output one workspace file.
	 *
	 * @param proposal the contract author's output
	 * @param path     the workspace file's path, relative to the project
	 */
	private static void addWorkspaceFile(ObjectNode proposal, String path)
	{
		((ObjectNode) proposal.get("tests").get(0)).putArray("workspace_files").addObject().put("path", path).
			put("content", "Ship on Fridays.\n");
	}

	/**
	 * Creates a repository in which {@code .claude/rules} links to {@code docs/rules/}. That directory holds
	 * {@code CLAUDE.md}, the link {@code alias.md} to it, and the link {@code shared} to {@code docs/shared/}, which
	 * holds {@code CLAUDE.md} and {@code tone.md}. The contract author's session returns its project without links and
	 * without {@code docs/shared/tone.md}, as a session that deleted that file does.
	 *
	 * @param scope removes the repository
	 * @param contractAuthor returns the contract author's final response for the number of contract author sessions
	 *   started so far
	 * @return the repository
	 * @throws IOException if the repository cannot be written
	 */
	private static Repository repositoryWithLinkedRules(TemporaryDirectories scope,
		Function<Integer, String> contractAuthor) throws IOException
	{
		Repository repository = repository(scope, contractAuthor,
			Set.of(Path.of("CLAUDE.md"), Path.of(".claude/rules"), Path.of("docs/rules/CLAUDE.md"),
				Path.of("docs/rules/alias.md"), Path.of("docs/rules/shared"), Path.of("docs/shared/CLAUDE.md"),
				Path.of("docs/shared/tone.md")));
		repository.sessions().returnProjectsWithoutLinks();
		repository.sessions().returnProjectsWithout(Path.of("docs/shared/tone.md"));
		Path rules = Files.createDirectories(repository.root().resolve("docs/rules"));
		// The trial holds this file by its name, so the rules link keeps leading to docs/rules/ itself
		Files.writeString(rules.resolve("CLAUDE.md"), "Follow the style rules.\n");
		Files.createSymbolicLink(rules.resolve("alias.md"), Path.of("CLAUDE.md"));
		Path shared = Files.createDirectory(repository.root().resolve("docs/shared"));
		// The trial holds this file by its name, so the shared link keeps leading to docs/shared/, where the trial
		// receives tone.md at its own path
		Files.writeString(shared.resolve("CLAUDE.md"), "Follow the shared rules.\n");
		Files.writeString(shared.resolve("tone.md"), "Be calm.\n");
		Files.createSymbolicLink(rules.resolve("shared"), Path.of("../shared"));
		Files.createDirectory(repository.root().resolve(".claude"));
		Files.createSymbolicLink(repository.root().resolve(".claude/rules"), Path.of("../docs/rules"));
		return repository;
	}

	/**
	 * Creates a repository whose contract author cites the recorded scenario
	 * {@code .cat/tests/CLAUDE/formatting/scenario.md} in its one prompt test.
	 *
	 * @param scope removes the repository
	 * @param tracked the files, relative to the project, that Git tracks
	 * @return the repository
	 * @throws IOException if the repository cannot be written
	 */
	private static Repository repositoryCitingScenario(TemporaryDirectories scope, Set<Path> tracked)
		throws IOException
	{
		return repository(scope, _ -> derivation(OptimizerCoreTest::citeRecordedScenario), tracked);
	}

	/**
	 * Makes the first prompt test of the contract author's output cite the recorded scenario
	 * {@code .cat/tests/CLAUDE/formatting/scenario.md}.
	 *
	 * @param proposal the contract author's output
	 */
	private static void citeRecordedScenario(ObjectNode proposal)
	{
		((ObjectNode) proposal.get("tests").get(0)).putArray("regression_scenarios").
			add(".cat/tests/CLAUDE/formatting/scenario.md");
	}

	/**
	 * Writes the scenario that {@link #repositoryCitingScenario} cites, links its {@code workspace/docs/guide.md} to a
	 * file of the project, then starts and confirms the campaign of {@code CLAUDE.md}.
	 *
	 * @param repository the repository
	 * @param source the file that the workspace link leads to, relative to the project
	 * @throws IOException if the scenario cannot be written
	 * @throws CommandRefusedException if the project cannot start or confirm a campaign
	 * @throws InterruptedException if the session wait is interrupted
	 */
	private static void confirmWithWorkspaceLink(Repository repository, String source)
		throws IOException, CommandRefusedException, InterruptedException
	{
		linkCitedWorkspaceFile(repository, source);
		startAndConfirm(repository);
	}

	/**
	 * Writes the scenario that {@link #repositoryCitingScenario} cites and links its {@code workspace/docs/guide.md} to
	 * a file of the project.
	 *
	 * @param repository the repository
	 * @param source     the file that the workspace link leads to, relative to the project
	 * @throws IOException if the scenario cannot be written
	 */
	private static void linkCitedWorkspaceFile(Repository repository, String source) throws IOException
	{
		Path workspace = Files.createDirectories(writeCitedScenario(repository).resolve("workspace/docs"));
		Files.createSymbolicLink(workspace.resolve("guide.md"), Path.of("../../../../../..").resolve(source));
	}

	/**
	 * Starts and confirms the campaign of {@code CLAUDE.md}.
	 *
	 * @param repository the repository
	 * @throws IOException if a file of the project cannot be read or written
	 * @throws CommandRefusedException if the project cannot start or confirm a campaign
	 * @throws InterruptedException if the session wait is interrupted
	 */
	private static void startAndConfirm(Repository repository)
		throws IOException, CommandRefusedException, InterruptedException
	{
		String id = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();
		repository.core().approve(id, proposalId(repository, id), PromptCertificationScope.LATEST_VERSIONS);
	}

	/**
	 * Writes the scenario that {@link #repositoryCitingScenario} cites.
	 *
	 * @param repository the repository
	 * @return the scenario's directory, whose {@code workspace/} holds the scenario's workspace files
	 * @throws IOException if the scenario cannot be written
	 */
	private static Path writeCitedScenario(Repository repository) throws IOException
	{
		Path test = Files.createDirectories(repository.root().resolve(".cat/tests/CLAUDE/formatting"));
		Files.writeString(test.resolve("scenario.md"), """
			# Formatting

			## Variables

			- **tone**: The tone of the summary.

			## Scenario

			Summarize the guide in {{tone}} style.

			## Assertions

			### keeps_tone

			- **kind**: effect
			- **description**: The summary keeps the {{tone}} tone.
			""");
		return test;
	}

	/**
	 * Verifies that a recorded prompt test whose {@code workspace/} links to a project file at the file's own path is
	 * confirmed, because trials do not receive that project file, so its copy replaces nothing.
	 *
	 * @throws IOException if the project cannot be written
	 * @throws CommandRefusedException if the project cannot start or confirm a campaign
	 * @throws InterruptedException if the session wait is interrupted
	 */
	@Test
	public void confirmAcceptsLinkToProjectFileAtItsPath() throws IOException, CommandRefusedException,
		InterruptedException
	{
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> derivation(output -> ((ObjectNode) output.get("tests").
				get(0)).putArray("regression_scenarios").add(".cat/tests/CLAUDE/formatting/scenario.md")),
				Set.of(Path.of("CLAUDE.md"), Path.of("docs/guide.md")));
			Files.createDirectories(repository.root().resolve("docs"));
			Files.writeString(repository.root().resolve("docs/guide.md"), "Ship on Fridays.\n");
			Path test = Files.createDirectories(repository.root().resolve(".cat/tests/CLAUDE/formatting"));
			Files.writeString(test.resolve("scenario.md"), """
				# Formatting

				## Variables

				- **tone**: The tone of the summary.

				## Scenario

				Summarize the guide in {{tone}} style.

				## Assertions

				### keeps_tone

				- **kind**: effect
				- **description**: The summary keeps the {{tone}} tone.
				""");
			Path workspace = Files.createDirectories(test.resolve("workspace/docs"));
			Files.createSymbolicLink(workspace.resolve("guide.md"), Path.of("../../../../../../docs/guide.md"));

			String id = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();
			repository.core().approve(id, proposalId(repository, id), PromptCertificationScope.LATEST_VERSIONS);
			requireThat(repository.load(id).isConfirmed(), "confirmed").isTrue();
		}
	}
	/**
	 * The background pilot finishes once, stores its proposal and releases its lock before notifying the host.
	 * A refused notification leaves the proposal and campaign outcome available through status.
	 *
	 * @throws Exception if the fixture cannot be used
	 */
	@Test
	public void backgroundNoticeAfterPilot() throws Exception
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Repository repository = repository(cleanup, _ -> singleTestDerivation());
			repository.sessions().sessionDuration = Duration.ofMinutes(12);
			AtomicInteger notices = new AtomicInteger();
			repository.scope().backgroundNotice = id ->
			{
				try
				{
					Path lockFile = FileCampaignStore.lockFile(repository.campaigns(), id);
					requireThat(BackgroundDriver.owner(lockFile, repository.scope().fileLocks(), JSON),
						"driverreleased").isEmpty();
					try (CampaignLock _ = holdLock(repository, id))
					{
						requireThat(Files.isRegularFile(lockFile.resolveSibling("background-result.json")),
							"storedresponse").isTrue();
					}
					requireThat(repository.core().status(id).status().status().label(), "readyproposal").
						isEqualTo("awaiting_user");
					notices.incrementAndGet();
				}
				catch (Exception failure)
				{
					throw new AssertionError(failure);
				}
			};
			repository.scope().backgroundNoticeFailure = "queue denied";
			CommandResult result = repository.core().background(() -> repository.core().start(Path.of("CLAUDE.md")));
			requireThat(result.status().status().label(), "status").isEqualTo("awaiting_user");
			requireThat(result.proposalFile(), "proposal").isNotNull();
			requireThat(notices.get(), "onenotice").isEqualTo(1);
			CommandResult status = repository.core().status(result.status().campaignId());
			requireThat(status.summary(ZoneOffset.UTC), "queuefailure").contains("queue denied");
			requireThat(status.backgroundResult().path("proposal_file").asString(), "savedproposal").
				isEqualTo(result.proposalFile().toString());
			requireThat(status.status().status().label(), "unchangedoutcome").isEqualTo("awaiting_user");
			ObjectNode rendered = output(repository, List.of("status", result.status().campaignId()));
			requireThat(rendered.path("message").asString(), "visibleWithProposal").contains("queue denied");
		}
	}

	/**
	 * A held background campaign exposes its snapshot and driver start, refuses competing changes with useful
	 * commands, and reports a second run as busy. Cancellation writes a request before waiting for the lock.
	 *
	 * @throws Exception if the fixture cannot be used
	 */
	@Test
	@SuppressWarnings("try")
	public void backgroundLockAndCancellation() throws Exception
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Repository repository = repository(cleanup, _ -> singleTestDerivation());
			String id = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();
			Path lockFile = FileCampaignStore.lockFile(repository.campaigns(), id);
			try (CampaignLock held = holdLock(repository, id);
				BackgroundDriver _ =
					new BackgroundDriver(lockFile,
						repository.scope().clock().instant(), JSON, Yielding.fileReplacer()))
			{
				Map<String, String> before = contentsWhileHeld(repository, id);
				String summary = repository.core().status(id).summary(ZoneOffset.UTC);
				requireThat(summary, "snapshotdriver").contains("Background driver").contains("started");
				requireThat(repository.core().continueCampaign(id).status().status().label(), "secondrun").isEqualTo("busy");
				for (ThrowingCall call : List.<ThrowingCall>of(
					() -> repository.core().requestChanges(id, "feedback"),
					() -> repository.core().approve(id, proposalId(repository, id), PromptCertificationScope.WEAKEST_CELL),
					() -> repository.core().decide(id, Choice.STOP, 0, 0)))
					requireThat(refusal(call), "refusal").contains("`status`").contains("`stop`").doesNotContain("slice");
				requireThat(contentsWhileHeld(repository, id), "read-onlystatusandrefusals").isEqualTo(before);
				repository.scope().controlledWaiting = interval -> () ->
				{
					requireThat(BackgroundDriver.stopRequested(lockFile, JSON),
						"requestbeforewaiting").isTrue();
					held.close();
				};
				CommandResult cancelled = repository.core().stop(id);
				requireThat(cancelled.status().lifecycle(), "cancelled").isEqualTo(Lifecycle.CANCELLED);
				requireThat(cancelled.status().lifecycle().isResumable(), "resumable").isTrue();
			}
		}
	}

	/**
	 * A driver that holds the campaign lock is alive whatever process identifier its identity file records. A
	 * driver in another sandbox's process namespace records a number that this process cannot resolve, so another
	 * process must neither call it dead nor be unable to cancel it. Starting the campaign creates a real Git
	 * repository and worktrees, which makes the case last about a second. The test keeps that boundary because it
	 * asserts the real lock and the files that the commands write.
	 *
	 * @throws Exception if the fixture cannot be used
	 */
	@Test
	@SuppressWarnings("try")
	public void backgroundDriverInOtherNamespaceIsAlive() throws Exception
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Repository repository = repository(cleanup, _ -> singleTestDerivation());
			String id = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();
			Path lockFile = FileCampaignStore.lockFile(repository.campaigns(), id);
			try (CampaignLock held = holdLock(repository, id))
			{
				Files.writeString(lockFile.resolveSibling("background-driver.json"),
					"{\"pid\":3,\"processStart\":\"a5fa52b6b67240fca5c8afc1874fb585t1667472\"," +
						"\"started\":\"2026-11-16T17:24:04.105463575Z\",\"token\":\"51e785b3\"}");
				String summary = repository.core().status(id).summary(ZoneOffset.UTC);
				requireThat(summary, "status").contains("Background driver").contains("2026-11-16T17:24:04").
					doesNotContain("no longer alive");
				repository.scope().controlledWaiting = interval -> () ->
				{
					requireThat(BackgroundDriver.stopRequested(lockFile, JSON), "requestbeforewaiting").isTrue();
					held.close();
				};
				requireThat(repository.core().stop(id).status().lifecycle(), "cancelled").
					isEqualTo(Lifecycle.CANCELLED);
			}
		}
	}

	/**
	 * A driver identity whose lock nobody holds belongs to a driver that is gone, even when the process that the
	 * identity names is this very process. Status says so, and a command that takes the lock discards the identity
	 * so that it is not taken for the new holder's. Starting the campaign creates a real Git repository and
	 * worktrees, which makes the case last about a second. The test keeps that boundary because it asserts the real
	 * lock and the files that the commands write.
	 *
	 * @throws Exception if the fixture cannot be used
	 */
	@Test
	public void backgroundDriverWithoutLockHolderIsDead() throws Exception
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Repository repository = repository(cleanup, _ -> singleTestDerivation());
			String id = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();
			Path lockFile = FileCampaignStore.lockFile(repository.campaigns(), id);
			ProcessHandle self = ProcessHandle.current();
			String start = HarnessProcesses.system().find(self.pid()).orElseThrow().start().orElseThrow();
			Path identity = lockFile.resolveSibling("background-driver.json");
			Files.writeString(identity, "{\"pid\":" + self.pid() + ",\"processStart\":\"" + start +
				"\",\"started\":\"2026-11-16T17:24:04.105463575Z\",\"token\":\"51e785b3\"}");
			requireThat(repository.core().status(id).summary(ZoneOffset.UTC), "deadstatus").
				contains("ended without a record (killed from outside)").doesNotContain("Background driver");
			repository.core().stop(id);
			requireThat(Files.exists(identity), "identitydiscarded").isFalse();
			requireThat(repository.core().status(id).summary(ZoneOffset.UTC), "afterforeground").
				doesNotContain("killed from outside");
		}
	}

	/**
	 * A background driver that ends cleanly records its end, with the status it reported and the cause that the
	 * status carries, so that a later {@code status} names the cause and does not call the driver killed. An end
	 * that carries no cause says that no reason was recorded. Starting the campaign creates a real Git repository
	 * and worktrees, which makes the case last about a second. The test keeps that boundary because it asserts the
	 * files that the real background command writes.
	 *
	 * @throws Exception if the fixture cannot be used
	 */
	@Test
	public void backgroundDriverRecordsItsEnd() throws Exception
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Repository repository = repository(cleanup, _ -> singleTestDerivation());
			CommandResult result = repository.core().background(() -> repository.core().start(Path.of("CLAUDE.md")));
			String id = result.status().campaignId();
			Path lockFile = FileCampaignStore.lockFile(repository.campaigns(), id);
			BackgroundDriver.Ended ended = BackgroundDriver.ended(lockFile, JSON).orElseThrow();
			requireThat(ended.status(), "recordedstatus").isEqualTo(result.status().status().label());
			requireThat(ended.reason(), "recordedreason").isEqualTo(result.status().pending());
			String summary = repository.core().status(id).summary(ZoneOffset.UTC);
			requireThat(summary, "endstatus").contains("The background driver ended with status " +
				result.status().status().label()).doesNotContain("killed from outside");

			BackgroundDriver.discardStale(lockFile);
			try (BackgroundDriver driver = new BackgroundDriver(lockFile, repository.scope().clock().instant(),
				JSON, Yielding.fileReplacer()))
			{
				driver.end(repository.scope().clock().instant(), "running", null);
			}
			requireThat(repository.core().status(id).summary(ZoneOffset.UTC), "noreason").
				contains("The background driver ended with status running: no reason recorded.");
		}
	}

	/**
	 * A contract author session of evaluator selection that ends rate limited runs again after a backoff, so that
	 * the check is selected in the same {@code start} instead of waiting for a later one. The waiting moves the test's
	 * clock and does not block the thread.
	 *
	 * @throws Exception if the fixture cannot be used
	 */
	@Test
	public void rateLimitedSelectionAuthorIsRetried() throws Exception
	{
		// Requirement: R-I191
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Repository repository = repository(cleanup, _ -> singleTestDerivation());
			// The test is about the evaluator selection step, so the step must run and not start recorded
			repository.recordedSelection().set(false);
			Instant before = repository.scope().clock().instant();
			repository.scope().controlledWaiting = interval -> () -> repository.scope().clock().advance(interval);
			repository.selectionEnd().set(number ->
			{
				if (number != 0)
					return null;
				return new SessionResult.RateLimited(new Hold(before.plusSeconds(10), 0), List.of());
			});

			ObjectNode started = output(repository, List.of("start", "CLAUDE.md"));

			List<List<String>> turns = repository.sessions().requests(SessionRole.EVALUATOR_TRIALS_AUTHOR).stream().
				map(SessionRequest::turns).toList();
			requireThat(turns.size() - Set.copyOf(turns).size(), "repeatedRequests").isEqualTo(1);
			requireThat(started.get("message").asString(), "message").doesNotContain("could not finish");
			requireThat(Duration.between(before, repository.scope().clock().instant()), "waited").
				isGreaterThanOrEqualTo(Duration.ofSeconds(30));
		}
	}

	/**
	 * A campaign whose evaluator selection could not finish keeps what it tuned in the project's tuning store, inside the
	 * CAT session directory that Git ignores and that the base's clean check leaves out, and writes nothing else into the
	 * project, so that the base stays clean for the next campaign. The real clean check is the one of
	 * {@code ForkTest.tuningStoreDoesNotDirtyBase}.
	 *
	 * @throws Exception if the fixture cannot be used
	 */
	@Test
	public void baseStaysCleanAfterUnfinishedSelection() throws Exception
	{
		// Requirement: R-I205
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Repository repository = repository(cleanup, _ -> singleTestDerivation());
			repository.recordedSelection().set(false);
			// The author sessions are the tuning trials, the altered texts and then the certification trials
			repository.selectionEnd().set(number ->
			{
				if (number == 2)
					return new SessionResult.Failed("The provider is unavailable.", List.of());
				return null;
			});
			Set<Path> before = filesOutsideSessions(repository.root());

			CommandResult started = repository.core().start(Path.of("CLAUDE.md"));

			requireThat(started.status().status().label(), "status").isEqualTo("awaiting_user");
			Path folder = repository.root().resolve(SessionDirectory.ROOT).resolve("calibration").
				resolve("formatting").resolve("uses_requested_tone");
			requireThat(Files.isRegularFile(folder.resolve(TunedAssertionCacheFiles.TUNING)), "tuning").isTrue();
			try (Stream<Path> entries = Files.list(folder.resolve(TunedAssertionCacheFiles.ENTRIES)))
			{
				requireThat(entries.count(), "entries").isEqualTo(1L);
			}
			requireThat(filesOutsideSessions(repository.root()), "files").isEqualTo(before);
		}
	}

	/**
	 * Returns the files of a project that lie outside CAT's session directories, outside the Git directory and outside
	 * the fixture's scratch directory.
	 *
	 * @param root the project's root
	 * @return the files, relative to {@code root}
	 * @throws IOException if the project cannot be listed
	 */
	private static Set<Path> filesOutsideSessions(Path root) throws IOException
	{
		Set<Path> files = new HashSet<>();
		try (Stream<Path> walk = Files.walk(root))
		{
			walk.filter(Files::isRegularFile).map(root::relativize).
				filter(path -> !path.startsWith(".cat") && !path.startsWith(".git") &&
					!path.startsWith("scratch-outside-git")).forEach(files::add);
		}
		return files;
	}

	/**
	 * A background driver that ends awaiting the user because evaluator selection could not finish records the checks
	 * that could not finish, and why, as the cause of its end, so that a later {@code status} names them in a few
	 * lines and does not say that no reason was recorded. Starting the campaign creates a real Git repository and
	 * worktrees, which makes the case last about a second. The test keeps that boundary because it asserts the files
	 * that the real background command writes.
	 *
	 * @throws Exception if the fixture cannot be used
	 */
	@Test
	public void backgroundEndNamesUnfinishedSelection() throws Exception
	{
		// Requirement: R-I191
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Repository repository = repository(cleanup, _ -> derivation(_ ->
			{
			}));
			repository.selection().set(false);
			CommandResult result = repository.core().background(() -> repository.core().start(Path.of("CLAUDE.md")));
			String id = result.status().campaignId();
			requireThat(result.status().status().label(), "status").isEqualTo("awaiting_user");
			Path lockFile = FileCampaignStore.lockFile(repository.campaigns(), id);

			String reason = BackgroundDriver.ended(lockFile, JSON).orElseThrow().reason();

			requireThat(reason, "reason").isNotNull().contains("`formatting` / `uses_requested_tone`").
				contains("`plain_list` / `keeps_requested_tone`").contains("could not finish");
			requireThat(reason.length(), "length").isLessThan(1_000);
			String summary = repository.core().status(id).summary(ZoneOffset.UTC);
			requireThat(summary, "status").contains("The background driver ended with status awaiting_user: ").
				contains("`formatting` / `uses_requested_tone`").doesNotContain("no reason recorded");
		}
	}

	/**
	 * A background driver that dies of an uncaught exception records its end with the exception as the cause, so that
	 * a later {@code status} names the exception and does not call the driver killed from outside. The exception
	 * still reaches the caller. Starting the campaign creates a real Git repository and worktrees, which makes the
	 * case last about a second. The test keeps that boundary because it asserts the files that the real background
	 * command writes.
	 *
	 * @throws Exception if the fixture cannot be used
	 */
	@Test
	public void backgroundDriverRecordsCrash() throws Exception
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Repository repository = repository(cleanup, _ -> singleTestDerivation());
			String[] campaign = new String[1];
			try
			{
				repository.core().background(() ->
				{
					campaign[0] = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();
					throw new IllegalStateException("The fixture's driver crashed.");
				});
				throw new AssertionError("The crash did not reach the caller");
			}
			catch (IllegalStateException e)
			{
				requireThat(e.getMessage(), "message").isEqualTo("The fixture's driver crashed.");
			}
			Path lockFile = FileCampaignStore.lockFile(repository.campaigns(), campaign[0]);
			BackgroundDriver.Ended ended = BackgroundDriver.ended(lockFile, JSON).orElseThrow();
			requireThat(ended.reason(), "recordedreason").contains("IllegalStateException").
				contains("The fixture's driver crashed.");
			requireThat(repository.core().status(campaign[0]).summary(ZoneOffset.UTC), "status").
				contains("The background driver ended without reporting a status: ").
				contains("IllegalStateException").doesNotContain("killed from outside");
		}
	}

	/**
	 * A background command whose result is still {@code running} reports that the driver paused and that no reason
	 * is recorded, because nothing in this path records one. It does not send the reader to {@code status} for a
	 * reason that {@code status} does not hold.
	 *
	 * @throws Exception if the fixture cannot be used
	 */
	@Test
	public void backgroundPauseNamesNoReason() throws Exception
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Repository repository = repository(cleanup, _ -> singleTestDerivation());
			CommandResult started = repository.core().start(Path.of("CLAUDE.md"));
			CommandResult running = CommandResult.of(SliceReports.awaiting(started.status(),
				new ReportStatus.Active(Status.RUNNING), null), started.harness());
			CommandResult paused = repository.core().background(() -> running);
			String pending = paused.status().pending();
			requireThat(pending, "pause").contains("no reason recorded").doesNotContain("for its reason");
		}
	}

	/**
	 * Cancellation has a bounded wait and leaves its request standing when the driver cannot end yet.
	 *
	 * @throws Exception if the fixture cannot be used
	 */
	@Test
	public void backgroundCancelWaitIsBounded() throws Exception
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Repository repository = repository(cleanup, _ -> singleTestDerivation());
			String id = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();
			Path lockFile = FileCampaignStore.lockFile(repository.campaigns(), id);
			try (CampaignLock _ = holdLock(repository, id);
				BackgroundDriver _ =
					new BackgroundDriver(lockFile,
						repository.scope().clock().instant(), JSON, Yielding.fileReplacer()))
			{
				repository.scope().controlledWaiting = interval -> () -> repository.scope().clock().advance(interval);
				Instant began = repository.scope().clock().instant();
				CommandResult pending = repository.core().stop(id);
				requireThat(pending.message(), "pending").contains("request stands").contains("not yet ended");
				requireThat(Duration.between(began, repository.scope().clock().instant()), "boundedwait").
					isEqualTo(Duration.ofSeconds(90));
				requireThat(BackgroundDriver.stopRequested(lockFile, JSON),
					"standingrequest").isTrue();
			}
		}
	}
	/**
	 * A revision runs its changed test's entire pilot in one background command and retains unchanged pilots.
	 *
	 * @throws Exception if the fixture cannot be used
	 */
	@Test
	public void backgroundRevisionCompletesPilot() throws Exception
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Repository repository = repository(cleanup, count -> derivation(output ->
			{
				if (count > 0)
					((ObjectNode) output.get("tests").get(2).get("assertions").get(0)).put("statement",
						"The assistant confirms before deleting the {{target}} directory.");
			}));
			String id = repository.core().start(Path.of("CLAUDE.md"), 1).status().campaignId();
			int before = repository.sessions().developmentTrials().size();
			repository.sessions().sessionDuration(Duration.ofMinutes(12));
			ObjectNode result = output(repository, List.of("request-changes", id, "say confirms", "--background"));
			requireThat(result.path("status").asString(), "status").isEqualTo("awaiting_user");
			requireThat(proposalText(result), "proposal").contains("confirms before deleting");
			requireThat(repository.sessions().developmentTrials().size(), "trials").
				isEqualTo(before + GuardPilot.TRIALS);
			repository.core().approve(id, proposalId(repository, id), PromptCertificationScope.LATEST_VERSIONS);
			requireThat(repository.load(id).isConfirmed(), "confirmed").isTrue();
		}
	}

	/**
	 * A background driver and resume advance through long scripted sessions until the campaign needs a decision.
	 *
	 * @return whether the command resumes a cancelled campaign
	 */
	@DataProvider
	public Object[][] backgroundAdvancingCommands()
	{
		return new Object[][] {{false}, {true}};
	}

	/**
	 * Background commands cannot return a foreground continuation after an arbitrary amount of elapsed time.
	 *
	 * @param resume whether to resume a cancelled campaign through choose
	 * @throws Exception if the fixture cannot be used
	 */
	@Test(dataProvider = "backgroundAdvancingCommands")
	public void backgroundDriverRunsUntilDecision(boolean resume) throws Exception
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Repository repository = repository(cleanup, _ -> derivation(output -> output.putArray("scope_conditions")));
			String id = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();
			repository.core().approve(id, proposalId(repository, id), PromptCertificationScope.LATEST_VERSIONS);
			Campaign c = repository.load(id);
			Campaign evidence = new Builder().confirmed(c.contract(), c.lineage().number()).
				working(c.development().working()).readyDevelopment().
				development("formatting", 197, List.of(0, 0, 0, 2)).sound("formatting").build();
			OptimizerCommandScopeSecrets.getOptimizerCommandScopeAccess().store(repository.scope()).
				replaceSnapshot(new Campaign(c.header(), c.ceiling(), c.lineages(),
				c.identity(), c.incumbent(), c.candidates(), c.promptAuthorAttempts(), evidence.development(),
				c.baseline(), c.attempts(), c.trials(), c.sequences(), c.evidenceRevision(), c.windows(),
				c.throttle(), c.pendingDecisions(), c.revisionRequested(), c.outcome(), c.delivery(),
				c.optimization(), c.answeredWarnings(), evidence.testRevisions(), c.plugins()));
			repository.sessions().sessionDuration(Duration.ofMinutes(12));
			List<String> arguments = List.of("continue", id, "--background");
			if (resume)
			{
				repository.core().stop(id);
				arguments = List.of("decide", id, "resume", "--background");
			}
			Instant began = repository.scope().clock().instant();
			int evaluatorsBefore = repository.sessions().requests(SessionRole.EVALUATOR).size();
			ObjectNode result = output(repository, arguments);
			requireThat(result.path("status").asString(), "status").isEqualTo("awaiting_user");
			requireThat(result.path("campaign").asString(), "campaign").isEqualTo(id);
			requireThat(repository.sessions().requests(SessionRole.EVALUATOR).size(), "evaluators").
				isGreaterThan(evaluatorsBefore);
			requireThat(repository.scope().clock().instant().isAfter(began.plus(Duration.ofMinutes(8))),
				"elapsed").isTrue();
			requireThat(repository.load(id).pending(), "pending").
				isEqualTo(new PendingDecision.CheckpointReached("formatting", 200));
		}
	}

	/**
	 * Verifies that a development run, with a qualification record that an earlier version of CAT kept in the data
	 * directory and cheaper evaluator profiles on offer, reads no record and starts no session under a candidate: every
	 * evaluator session runs under the profile of its assertion's certified agent or the frozen evaluator.
	 *
	 * @throws Exception if the repository fails
	 */
	@Test
	public void ignoresCarriedQualification() throws Exception
	{
		// Requirement: R-L31
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Repository repository = repository(cleanup, _ -> derivation(output -> output.putArray("scope_conditions")));
			String id = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();
			repository.core().approve(id, proposalId(repository, id), PromptCertificationScope.LATEST_VERSIONS);
			Campaign c = repository.load(id);
			// An evaluated assertion runs under its setting's certified agent, and the xhigh-tier evaluator that the
			// contract froze audits the certified agent's verdicts. The low tier passed for every assertion
			TrialProfile frozen = c.contract().evaluator().profile();
			TrialProfile certified = c.contract().evaluatorSetting(Harness.CLAUDE, "formatting",
				"uses_requested_tone").orElseThrow().resolution().profile();

			Path root = c.header().root().toRealPath();
			Path target = c.header().target().toRealPath();
			Path records = repository.scope().home().resolve("plugins/data/cat-cat/development-judges");
			Files.createDirectories(records);
			ObjectNode record = JSON.createObjectNode();
			record.put("version", 1);
			record.put("root", root.toString());
			record.put("target", target.toString());
			ObjectNode carried = record.putObject("tests").putObject("formatting");
			TrialProfile carriedProfile = new TrialProfile("cheap-model", "low");
			ObjectNode profile = carried.putObject("profile");
			profile.put("model", carriedProfile.model());
			profile.put("effort", carriedProfile.effort());
			profile.put("tool_output_token_limit", carriedProfile.toolOutputTokenLimit());
			carried.put("shadowed", 305);
			carried.put("spot_checked", 4);
			carried.put("lenient", 0);
			carried.put("strict", 2);
			ObjectNode basis = carried.putObject("basis");
			basis.put("test_version", "0".repeat(64));
			basis.put("judge_version", repository.sessions().port().evaluatorVersion());
			carried.putObject("labels");
			String identity = root + "\n" + target;
			Path file = records.resolve(Sha256.of(identity.getBytes(StandardCharsets.UTF_8)).hex() + ".json");
			Files.writeString(file, JSON.writeValueAsString(record), StandardCharsets.UTF_8);
			String before = Files.readString(file, StandardCharsets.UTF_8);

			Campaign evidence = new Builder().confirmed(c.contract(), c.lineage().number()).
				working(c.development().working()).readyDevelopment().
				development("formatting", 197, List.of(0, 0, 0, 2)).sound("formatting").build();
			OptimizerCommandScopeSecrets.getOptimizerCommandScopeAccess().store(repository.scope()).
				replaceSnapshot(new Campaign(c.header(), c.ceiling(), c.lineages(),
				c.identity(), c.incumbent(), c.candidates(), c.promptAuthorAttempts(), evidence.development(),
				c.baseline(), c.attempts(), c.trials(), c.sequences(), c.evidenceRevision(), c.windows(),
				c.throttle(), c.pendingDecisions(), c.revisionRequested(), c.outcome(), c.delivery(),
				c.optimization(), c.answeredWarnings(), evidence.testRevisions(), c.plugins()));
			repository.sessions().sessionDuration(Duration.ofMinutes(12));
			int evaluatorsBefore = repository.sessions().requests(SessionRole.EVALUATOR).size();

			ObjectNode result = output(repository, List.of("continue", id, "--background"));

			requireThat(result.path("status").asString(), "status").isEqualTo("awaiting_user");
			List<SessionRequest> evaluators = repository.sessions().requests(SessionRole.EVALUATOR);
			requireThat(evaluators.size(), "evaluators").isGreaterThan(evaluatorsBefore);
			for (SessionRequest request : evaluators.subList(evaluatorsBefore, evaluators.size()))
				requireThat(Set.of(frozen, certified), "evaluatorProfile").contains(request.profile());
			requireThat(Files.readString(file, StandardCharsets.UTF_8), "carriedRecord").isEqualTo(before);
		}
	}

	/**
	 * Indicates whether a request starts a lint trial: before confirmation, only lint runs trials of the held-out part.
	 *
	 * @param request the request
	 * @return {@code true} if it does
	 */
	private static boolean isLintTrial(SessionRequest request)
	{
		return request.role() == SessionRole.TRIAL && request.part() == Part.HELD_OUT;
	}

	/**
	 * Indicates whether a request starts a guard pilot trial, which runs in the development part.
	 *
	 * @param request the request
	 * @return {@code true} if it does
	 */
	private static boolean isPilotTrial(SessionRequest request)
	{
		return request.role() == SessionRole.TRIAL && request.part() == Part.DEVELOPMENT;
	}

	/**
	 * Returns the position of the first request that a predicate accepts.
	 *
	 * @param requests the requests, in start order
	 * @param accepted selects the request
	 * @return the position, or -1 if no request is accepted
	 */
	private static int firstIndex(List<SessionRequest> requests, Predicate<SessionRequest> accepted)
	{
		for (int i = 0; i < requests.size(); ++i)
		{
			if (accepted.test(requests.get(i)))
				return i;
		}
		return -1;
	}

	/**
	 * Returns the position of the last request that a predicate accepts.
	 *
	 * @param requests the requests, in start order
	 * @param accepted selects the request
	 * @return the position, or -1 if no request is accepted
	 */
	private static int lastIndex(List<SessionRequest> requests, Predicate<SessionRequest> accepted)
	{
		for (int i = requests.size() - 1; i >= 0; --i)
		{
			if (accepted.test(requests.get(i)))
				return i;
		}
		return -1;
	}

	/**
	 * Returns the store of a repository's campaigns.
	 *
	 * @param repository the repository
	 * @return the store
	 * @throws CommandRefusedException if the repository's project cannot be opened
	 * @throws IOException              if the store cannot be opened
	 */
	private static CampaignStore store(Repository repository) throws CommandRefusedException, IOException
	{
		return OptimizerCommandScopeSecrets.getOptimizerCommandScopeAccess().store(repository.scope());
	}

	/**
	 * Returns how many lint trials of each prompt test a {@code running} summary reports as decided.
	 *
	 * @param notice the summary
	 * @return the number of decided trials, by prompt test
	 */
	private static Map<String, Integer> lintProgress(String notice)
	{
		Map<String, Integer> decided = new LinkedHashMap<>();
		Matcher matcher = Pattern.compile("prompt test `([a-z_]+)` (\\d+) of (\\d+)").matcher(notice);
		while (matcher.find())
		{
			int count = Integer.parseInt(matcher.group(2));
			requireThat(count, "decided").isLessThanOrEqualTo(Integer.parseInt(matcher.group(3)));
			decided.put(matcher.group(1), count);
		}
		return decided;
	}

	/**
	 * Verifies that {@code start} lints every prompt test before it assigns any guard pilot trial: every lint trial
	 * and the session that writes new held-out test cases after them start before the first pilot trial, and every
	 * test passed lint once the proposal is presented.
	 */
	@Test
	public void startLintsEveryTestBeforeItsPilot() throws Exception
	{
		// Requirement: R-I91, R-I97
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> derivation(_ ->
			{
			}));

			CommandResult started = repository.core().start(Path.of("CLAUDE.md"));

			String id = started.status().campaignId();
			List<SessionRequest> requests = repository.sessions().requests();
			int lastLintTrial = lastIndex(requests, OptimizerCoreTest::isLintTrial);
			int newTestCases = lastIndex(requests, SessionScript::isNewTestCases);
			int firstPilotTrial = firstIndex(requests, OptimizerCoreTest::isPilotTrial);
			requireThat(lastLintTrial, "lastLintTrial").isNotNegative();
			requireThat(newTestCases, "newTestCases").isGreaterThan(lastLintTrial);
			// One session writes new held-out test cases for every test whose lint trials ran held-out ones
			requireThat(repository.sessions().newTestCaseRequests().size(), "newTestCaseSessions").isEqualTo(1);
			requireThat(firstPilotTrial, "firstPilotTrial").isGreaterThan(newTestCases);
			LintState lint = store(repository).readLintState(id).orElseThrow();
			requireThat(lint.passedAll(List.of("formatting", "plain_list", "safety")), "passedAll").isTrue();
			requireThat(proposalText(started), "proposal").contains("\n## Guard pilot\n");
		}
	}

	/**
	 * Verifies that a slice that ends during lint trials returns {@code running} with each prompt test's decided count
	 * and no proposal, that the next {@code start} continues the trials, and that lint trials leave the campaign's
	 * counts, allowance and events as they were.
	 */
	@Test
	public void lintTrialsRunInSlicesUnchangedCampaign() throws Exception
	{
		// Requirement: R-I93
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> derivation(_ ->
			{
			}));
			repository.sessions().sessionDuration(Duration.ofSeconds(30));
			List<String> start = List.of("start", "CLAUDE.md", "--max-concurrency", "1");

			ObjectNode first = output(repository, start);

			String id = first.get("campaign").asString();
			requireThat(first.get("status").asString(), "status").isEqualTo("running");
			requireThat(first.get("proposal_file").isNull(), "proposalFile").isTrue();
			String summary = first.get("summary").asString();
			requireThat(summary, "summary").contains("Lint trials decided").contains("Run `start` again");
			Map<String, Integer> decided = lintProgress(summary);
			requireThat(decided.keySet(), "tests").isEqualTo(Set.of("formatting", "plain_list", "safety"));
			Campaign before = repository.load(id);

			ObjectNode second = output(repository, start);

			requireThat(isLintSlice(second), "lintSlice").withContext(second.toString(), "second").isTrue();
			Map<String, Integer> later = lintProgress(second.get("summary").asString());
			requireThat(later.values().stream().mapToInt(Integer::intValue).sum(), "decidedLater").
				isGreaterThan(decided.values().stream().mapToInt(Integer::intValue).sum());
			requireThat(repository.load(id), "campaign").isEqualTo(before);
			requireThat(repository.sessions().developmentTrials(), "pilotTrials").isEmpty();
		}
	}

	/**
	 * Verifies that {@code status} reports {@code running} while lint trials that a slice left undecided wait for the
	 * next {@code start}.
	 */
	@Test
	public void undecidedLintTrialsStatusRunning() throws Exception
	{
		// Requirement: R-I93
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> derivation(_ ->
			{
			}));
			repository.sessions().sessionDuration(Duration.ofSeconds(30));

			ObjectNode first = output(repository, List.of("start", "CLAUDE.md", "--max-concurrency", "1"));

			String id = first.get("campaign").asString();
			requireThat(first.get("summary").asString(), "summary").contains("Lint trials decided");
			ObjectNode status = output(repository, List.of("status", id));
			requireThat(status.get("status").asString(), "status").withContext(status.toString(), "output").
				isEqualTo("running");
		}
	}

	/**
	 * Verifies that {@code status} reports {@code running} after a background {@code start} announced a lint repair
	 * round that the next {@code start} runs.
	 */
	@Test
	public void backgroundRepairNoticeStatusRunning() throws Exception
	{
		// Requirement: R-I92
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = flaggedRepository(scope);

			ObjectNode first = output(repository, List.of("start", "CLAUDE.md", "--background"));

			String id = first.get("campaign").asString();
			requireThat(first.get("summary").asString(), "notice").
				contains("The contract author is revising the test (round 1)");
			ObjectNode status = output(repository, List.of("status", id));
			requireThat(status.get("status").asString(), "status").withContext(status.toString(), "output").
				isEqualTo("running");
			// The campaign's own status, apart from the result that the background command saved
			requireThat(repository.core().status(id).status().status().label(), "campaignStatus").
				isEqualTo("running");
		}
	}

	/**
	 * Executes a launcher command of a core and reads the JSON that the user sees.
	 *
	 * @param core         the core that runs the command
	 * @param arguments    the command arguments
	 * @param expectedExit the command's expected exit code
	 * @return the command output
	 */
	private static ObjectNode output(OptimizerCore core, List<String> arguments, int expectedExit)
	{
		return output(core, Optional::empty, arguments, expectedExit);
	}

	/**
	 * Executes a launcher command of a core in a session whose sandbox the caller describes, and reads the JSON that
	 * the user sees.
	 *
	 * @param core         the core that runs the command
	 * @param ownerSandbox reports why the session that runs the command cannot start trials, or empty if it can
	 * @param arguments    the command arguments
	 * @param expectedExit the command's expected exit code
	 * @return the command output
	 */
	private static ObjectNode output(OptimizerCore core, OwnerSandbox ownerSandbox, List<String> arguments,
		int expectedExit)
	{
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		try (PrintStream out = new PrintStream(bytes, true, StandardCharsets.UTF_8))
		{
			requireThat(new Commands(core, JSON, ZoneOffset.UTC, _ -> Optional.empty(), ownerSandbox,
				Platform.LINUX_X64).execute(arguments, out), "exitCode").
				withContext(bytes.toString(StandardCharsets.UTF_8), "output").isEqualTo(expectedExit);
		}
		return (ObjectNode) JSON.readTree(bytes.toString(StandardCharsets.UTF_8));
	}

	/**
	 * Returns the operation that a result's continuation names.
	 *
	 * @param result a command's output, or the current decision that a refusal shows
	 * @return the operation, or an empty string if the result carries no continuation
	 */
	private static String operation(JsonNode result)
	{
		return result.path("continuation").path("operation").asString("");
	}

	/**
	 * Returns the command that a result's continuation tells the host agent to run.
	 *
	 * @param result a command's output, or the current decision that a refusal shows
	 * @return the command's arguments, which are empty if the continuation names no command
	 */
	private static List<String> command(JsonNode result)
	{
		List<String> arguments = new ArrayList<>();
		for (JsonNode argument : result.path("continuation").path("command"))
			arguments.add(argument.asString());
		return arguments;
	}

	/**
	 * Returns the names of the fields that a result's continuation tells the host agent to show, after requiring
	 * that the result holds each of them.
	 *
	 * @param result a command's output, or the current decision that a refusal shows
	 * @return the names, in the order in which the host agent shows the fields
	 */
	private static List<String> shown(JsonNode result)
	{
		List<String> fields = new ArrayList<>();
		for (JsonNode field : result.path("continuation").path("show"))
		{
			JsonNode value = result.path(field.asString());
			requireThat(value.isMissingNode() || value.isNull(), "holdsNothing").
				withContext(field.asString(), "field").withContext(result.toString(), "result").isFalse();
			fields.add(field.asString());
		}
		return fields;
	}

	/**
	 * Returns whether a result's continuation only informs the host agent of what the campaign permits, after
	 * requiring that the continuation says so one way or the other.
	 *
	 * @param result a command's output, or the current decision that a refusal shows
	 * @return {@code true} if the continuation is information, or {@code false} if it is what the host agent does next
	 */
	private static boolean informational(JsonNode result)
	{
		JsonNode informational = result.path("continuation").path("informational");
		requireThat(informational.isBoolean(), "isBoolean").
			withContext(result.path("continuation").toString(), "continuation").isTrue();
		return informational.asBoolean();
	}

	/**
	 * Returns the continuation that {@code status} gives for a campaign whose state a command left as its result
	 * describes: the same operation, command, decision and fields to show, marked as information.
	 *
	 * @param advanced the output of a command that advances the campaign
	 * @return the continuation
	 */
	private static JsonNode informationOf(ObjectNode advanced)
	{
		requireThat(informational(advanced), "advancedInformational").isFalse();
		return ((ObjectNode) advanced.get("continuation")).deepCopy().put("informational", true);
	}

	/**
	 * Verifies that two results that both report {@code running} name different commands, each derived from the
	 * campaign's stored state: a slice of lint before confirmation continues through {@code start} with the target,
	 * and a slice of a confirmed campaign continues through {@code continue} with the campaign. Running the named
	 * command advances the campaign, and a {@code status} request names the same command as information, not as
	 * what the host agent does next, while it changes nothing and starts no session.
	 * <p>
	 * One campaign is taken through lint, confirmation and a development slice by the public commands, because the
	 * two results are two states of the same stored campaign. A manual clock ends the slices without a wall-clock
	 * wait.
	 *
	 * @throws IOException             if the repository cannot be written or read
	 * @throws CommandRefusedException if a command that the test expects to succeed is refused
	 */
	@Test
	public void runningResultsContinueByOwnCommand() throws IOException, CommandRefusedException
	{
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> derivation(output -> output.putArray("scope_conditions")));
			repository.sessions().sessionDuration(Duration.ofSeconds(30));

			ObjectNode lint = output(repository, List.of("start", "CLAUDE.md", "--max-concurrency", "1"));

			String id = lint.get("campaign").asString();
			requireThat(lint.get("status").asString(), "lintStatus").isEqualTo("running");
			requireThat(operation(lint), "lintOperation").isEqualTo("run");
			requireThat(command(lint), "lintCommand").isEqualTo(List.of("start", "CLAUDE.md"));
			requireThat(shown(lint), "lintShown").isEqualTo(List.of("summary"));
			Map<String, String> lintFiles = contents(repository.directory(id));
			int lintSessions = repository.sessions().requests().size();
			ObjectNode lintStatus = output(repository, List.of("status", id));
			requireThat(lintStatus.get("continuation"), "lintStatusContinuation").isEqualTo(informationOf(lint));
			requireThat(contents(repository.directory(id)), "filesAfterLintStatus").isEqualTo(lintFiles);
			requireThat(repository.sessions().requests().size(), "sessionsAfterLintStatus").isEqualTo(lintSessions);

			// The named command, and not `continue`, runs the rest of lint and the guard pilot and presents the proposal
			repository.sessions().sessionDuration(Duration.ZERO);
			ObjectNode proposal = output(repository, command(lint));
			requireThat(proposal.get("proposal_file").isNull(), "proposalFileIsNull").
				withContext(proposal.toString(), "proposal").isFalse();
			requireThat(operation(proposal), "proposalOperation").isEqualTo("ask");
			requireThat(command(proposal), "proposalCommand").isEmpty();
			requireThat(shown(proposal), "proposalShown").isEqualTo(List.of("proposal_file"));

			ObjectNode approved = output(repository, List.of("approve", id, proposalId(repository, id), "latest_versions"));
			requireThat(command(approved), "approvedCommand").isEqualTo(List.of("continue", id));
			repository.sessions().sessionDuration(Duration.ofSeconds(20));
			ObjectNode development = output(repository, command(approved));

			requireThat(development.get("status").asString(), "developmentStatus").isEqualTo("running");
			requireThat(operation(development), "developmentOperation").isEqualTo("run");
			requireThat(command(development), "developmentCommand").isEqualTo(List.of("continue", id));
			Map<String, String> developmentFiles = contents(repository.directory(id));
			int developmentSessions = repository.sessions().requests().size();
			ObjectNode developmentStatus = output(repository, List.of("status", id));
			requireThat(developmentStatus.get("continuation"), "developmentStatusContinuation").
				isEqualTo(informationOf(development));
			requireThat(contents(repository.directory(id)), "filesAfterDevelopmentStatus").isEqualTo(developmentFiles);
			requireThat(repository.sessions().requests().size(), "sessionsAfterDevelopmentStatus").
				isEqualTo(developmentSessions);
		}
	}

	/**
	 * Verifies that {@code status} does not tell a host agent to run {@code start} for a campaign whose lint is
	 * unfinished. The slice of {@code start} that left lint unfinished names {@code start} with the target as what the
	 * host agent does next. {@code status}, by the campaign's identifier and by its target, names the same command only
	 * as information about what the campaign permits, so a host agent that reads the campaign's state after it lost its
	 * conversation is not instructed to advance lint. {@code status} changes no file of the campaign and starts no
	 * session. The current decision that a refused choice shows is not information: the refused command asked to
	 * advance the campaign.
	 * <p>
	 * A manual clock ends the slice without a wall-clock wait.
	 *
	 * @throws IOException             if the repository cannot be written or read
	 * @throws CommandRefusedException if the project is not a Git repository
	 */
	@Test
	public void statusInformsWithoutInstructing() throws IOException, CommandRefusedException
	{
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> derivation(output -> output.putArray("scope_conditions")));
			repository.sessions().sessionDuration(Duration.ofSeconds(30));
			ObjectNode lint = output(repository, List.of("start", "CLAUDE.md", "--max-concurrency", "1"));
			String id = lint.get("campaign").asString();
			requireThat(command(lint), "lintCommand").isEqualTo(List.of("start", "CLAUDE.md"));
			requireThat(informational(lint), "lintInformational").isFalse();
			Map<String, String> before = contents(repository.directory(id));
			int sessions = repository.sessions().requests().size();

			for (String subject : List.of(id, "CLAUDE.md"))
			{
				ObjectNode status = output(repository, List.of("status", subject));

				requireThat(informational(status), "statusInformational").withContext(subject, "subject").isTrue();
				requireThat(command(status), "statusCommand").withContext(subject, "subject").isEqualTo(command(lint));
			}
			ObjectNode stale = output(repository, List.of("decide", id, "retry"), 1);

			requireThat(informational(stale.path("current")), "currentInformational").
				withContext(stale.toString(), "refusal").isFalse();
			requireThat(contents(repository.directory(id)), "files").isEqualTo(before);
			requireThat(repository.sessions().requests().size(), "sessions").isEqualTo(sessions);
		}
	}

	/**
	 * Verifies that a campaign that another process runs names no command to run. While a background driver holds the
	 * campaign's lock, and while a foreground command of another process does, {@code status} and a second
	 * {@code continue} name the {@code wait} operation, and a refused confirmation shows the same as the campaign's
	 * current decision. None of them changes the campaign's files or starts a session. Once the lock is free,
	 * {@code status} names what the campaign's own state permits again: the command that presents the proposal that
	 * waits for confirmation.
	 * <p>
	 * The lock that this test holds stands for the lock of the other process, and the driver identity that it records
	 * stands for that process's background driver.
	 *
	 * @throws IOException             if the repository cannot be written or read
	 * @throws CommandRefusedException if a command that the test expects to succeed is refused
	 * @throws InterruptedException    if the thread is interrupted while a command runs
	 */
	@Test
	@SuppressWarnings("try")
	public void heldCampaignNamesNoCommandToRun() throws IOException, CommandRefusedException, InterruptedException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Repository repository = repository(cleanup, _ -> singleTestDerivation());
			String id = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();
			Path lockFile = FileCampaignStore.lockFile(repository.campaigns(), id);
			int sessions = repository.sessions().requests().size();
			try (CampaignLock _ = holdLock(repository, id);
				BackgroundDriver _ = new BackgroundDriver(lockFile, repository.scope().clock().instant(), JSON,
					Yielding.fileReplacer()))
			{
				Map<String, String> before = contentsWhileHeld(repository, id);

				ObjectNode status = output(repository, List.of("status", id));
				ObjectNode second = output(repository, List.of("continue", id));
				ObjectNode refused = output(repository, List.of("approve", id, proposalId(repository, id)), 1);

				requireThat(operation(status), "statusOperation").isEqualTo("wait");
				requireThat(command(status), "statusCommand").isEmpty();
				requireThat(second.get("status").asString(), "secondStatus").isEqualTo("busy");
				requireThat(operation(second), "secondOperation").isEqualTo("wait");
				requireThat(command(second), "secondCommand").isEmpty();
				requireThat(refused.get("status").asString(), "refusedStatus").isEqualTo("refused");
				requireThat(operation(refused.path("current")), "refusedOperation").isEqualTo("wait");
				requireThat(command(refused.path("current")), "refusedCommand").isEmpty();
				requireThat(contentsWhileHeld(repository, id), "filesWhileDriverRuns").isEqualTo(before);
			}
			try (CampaignLock _ = holdLock(repository, id))
			{
				Map<String, String> before = contentsWhileHeld(repository, id);
				ObjectNode status = output(repository, List.of("status", id));
				requireThat(operation(status), "foregroundOperation").isEqualTo("wait");
				requireThat(command(status), "foregroundCommand").isEmpty();
				requireThat(contentsWhileHeld(repository, id), "filesWhileCommandRuns").isEqualTo(before);
			}
			requireThat(repository.sessions().requests().size(), "sessions").isEqualTo(sessions);
			requireThat(command(output(repository, List.of("status", id))), "freeCommand").
				isEqualTo(List.of("start", "CLAUDE.md"));
		}
	}

	/**
	 * Verifies that a session that does not own a campaign is given no command to run for it. The campaign is
	 * confirmed and running, so its own session would continue it, but another session of the same harness and a
	 * session of the other harness are each told to resume the owner: {@code status} names the
	 * {@code resume_owner} operation, and a refused {@code continue} shows the same as the campaign's current
	 * decision. Neither changes a file or starts a session.
	 *
	 * @throws IOException             if the repository cannot be written or read
	 * @throws CommandRefusedException if a command that the test expects to succeed is refused
	 */
	@Test
	public void otherOwnerNamesNoCommandToRun() throws IOException, CommandRefusedException
	{
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Project project = project(scope, Harness.CLAUDE);
			try (TestOptimizerCommandScope<FakeSessionPort> owner = project.scope(Harness.CLAUDE);
				TestOptimizerCommandScope<FakeSessionPort> otherSession = TestOptimizerCommandScope.of(Harness.CLAUDE,
					OTHER_SESSION, project.root());
				TestOptimizerCommandScope<FakeSessionPort> otherHarness = project.scope(Harness.CODEX))
			{
				OptimizerCommandScopeSecrets.getOptimizerCommandScopeAccess().sessionDirectory(otherSession);
				ObjectNode owned = output(new OptimizerCore(owner), List.of("status", project.campaign()), 0);
				requireThat(command(owned), "ownerCommand").isEqualTo(List.of("continue", project.campaign()));
				Map<String, String> before = contents(project.root());
				requireResumeOwner(otherSession, project.campaign());
				requireResumeOwner(otherHarness, project.campaign());
				requireThat(contents(project.root()), "contents").isEqualTo(before);
			}
		}
	}

	/**
	 * Requires that a session that does not own a campaign is told to resume the owner, by {@code status} and by the
	 * current decision of a refused {@code continue}, and that it starts no session.
	 *
	 * @param other    the scope of the session that does not own the campaign
	 * @param campaign the campaign's identifier
	 */
	private static void requireResumeOwner(TestOptimizerCommandScope<FakeSessionPort> other, String campaign)
	{
		OptimizerCore core = new OptimizerCore(other);

		ObjectNode status = output(core, List.of("status", campaign), 0);
		ObjectNode refused = output(core, List.of("continue", campaign), 1);

		requireThat(operation(status), "statusOperation").withContext(status.toString(), "status").
			isEqualTo("resume_owner");
		requireThat(command(status), "statusCommand").isEmpty();
		requireThat(refused.get("status").asString(), "refusedStatus").isEqualTo("refused");
		requireThat(operation(refused.path("current")), "refusedOperation").
			withContext(refused.toString(), "refused").isEqualTo("resume_owner");
		requireThat(command(refused.path("current")), "refusedCommand").isEmpty();
		requireThat(other.sessions().sessions(), "sessions").isEmpty();
	}

	/**
	 * Verifies that a choice that no longer applies is rejected before it has any effect, and that the refusal shows
	 * the campaign's current decision without the campaign's report. A {@code decide} with a choice that the campaign
	 * does not offer is refused with the command that presents the proposal that waits for confirmation, and a
	 * confirmation that arrives again after the campaign was confirmed is refused with the command that continues the
	 * campaign. Each current decision holds the campaign's status, its identifier and the continuation, and names no
	 * field to show that it does not hold, so the whole refusal is shorter than the summary that {@code status}
	 * returns for the campaign. Neither refusal changes a file of the campaign or starts a session.
	 *
	 * @throws IOException             if the repository cannot be written or read
	 * @throws CommandRefusedException if a command that the test expects to succeed is refused
	 */
	@Test
	public void staleChoiceShowsCurrentDecision() throws IOException, CommandRefusedException
	{
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> derivation(output -> output.putArray("scope_conditions")));
			ObjectNode proposal = output(repository, List.of("start", "CLAUDE.md"));
			String id = proposal.get("campaign").asString();
			Map<String, String> beforeChoice = contents(repository.directory(id));
			int sessionsBeforeChoice = repository.sessions().requests().size();

			ObjectNode staleChoice = output(repository, List.of("decide", id, "retry"), 1);

			requireThat(staleChoice.get("status").asString(), "choiceStatus").isEqualTo("refused");
			JsonNode waiting = staleChoice.path("current");
			requireThat(command(waiting), "waitingCommand").withContext(staleChoice.toString(), "refusal").
				isEqualTo(List.of("start", "CLAUDE.md"));
			requireThat(shown(waiting), "waitingShown").isEmpty();
			requireThat(new HashSet<>(waiting.propertyNames()), "waitingFields").
				isEqualTo(Set.of("status", "campaign", "continuation"));
			String summary = output(repository, List.of("status", id)).get("summary").asString();
			requireThat(staleChoice.toString().length(), "refusalLength").withContext(staleChoice.toString(), "refusal").
				isLessThan(summary.length(), "summaryLength");
			requireThat(contents(repository.directory(id)), "filesAfterChoice").isEqualTo(beforeChoice);
			requireThat(repository.sessions().requests().size(), "sessionsAfterChoice").isEqualTo(sessionsBeforeChoice);

			output(repository, List.of("approve", id, proposalId(repository, id)));
			Map<String, String> beforeConfirmation = contents(repository.directory(id));
			int sessionsBeforeConfirmation = repository.sessions().requests().size();

			ObjectNode staleConfirmation = output(repository, List.of("approve", id, proposalId(repository, id)), 1);

			requireThat(staleConfirmation.get("status").asString(), "confirmationStatus").isEqualTo("refused");
			JsonNode confirmed = staleConfirmation.path("current");
			requireThat(operation(confirmed), "confirmedOperation").
				withContext(staleConfirmation.toString(), "refusal").isEqualTo("run");
			requireThat(command(confirmed), "confirmedCommand").isEqualTo(List.of("continue", id));
			requireThat(shown(confirmed), "confirmedShown").isEmpty();
			requireThat(new HashSet<>(confirmed.propertyNames()), "confirmedFields").
				isEqualTo(Set.of("status", "campaign", "continuation"));
			requireThat(contents(repository.directory(id)), "filesAfterConfirmation").isEqualTo(beforeConfirmation);
			requireThat(repository.sessions().requests().size(), "sessionsAfterConfirmation").
				isEqualTo(sessionsBeforeConfirmation);
		}
	}

	/**
	 * Verifies that {@code approve} confirms only the proposal that its ID names. After a revision replaces the
	 * proposal that the user reviewed, {@code approve} with the reviewed proposal's ID is refused as a state conflict
	 * that says that the proposal changed and that nothing was approved, names {@code start} for the same target and
	 * holds the campaign's current decision, without stating the new ID. The refusal changes no file of the campaign
	 * and starts no session. {@code approve} compares with the stored proposal, not with the text of
	 * {@code proposal.md}, which an interruption can leave older than the stored proposal.
	 * <p>
	 * A start, a revision, a refused approval and an accepted approval can together exceed one second during a parallel
	 * build. The revision replaces the proposal as a user's command does, and the accepted approval shows that the
	 * refusal was for the replaced ID alone.
	 *
	 * @throws IOException             if the repository cannot be written or read
	 * @throws CommandRefusedException if a command that the test expects to succeed is refused
	 */
	@Test
	public void approveRefusesReplacedProposal() throws IOException, CommandRefusedException
	{
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, count -> derivation(output ->
			{
				output.putArray("scope_conditions");
				ArrayNode limitations = (ArrayNode) output.get("limitations");
				limitations.add("Revision number " + count + " limit.");
			}));
			String id = output(repository, List.of("start", "CLAUDE.md")).get("campaign").asString();
			Path file = repository.directory(id).resolve("proposal.md");
			String reviewed = Files.readString(file, StandardCharsets.UTF_8);
			String reviewedId = proposalId(repository, id);
			output(repository, List.of("request-changes", id, "cover the formal tone"));
			String revisedId = proposalId(repository, id);
			requireThat(revisedId, "revisedId").isNotEqualTo(reviewedId);
			// An interruption between storing the revised proposal and writing its text leaves the older text
			Files.writeString(file, reviewed, StandardCharsets.UTF_8);
			Map<String, String> before = contents(repository.directory(id));
			int sessions = repository.sessions().requests().size();

			ObjectNode refused = output(repository, List.of("approve", id, reviewedId), 1);

			requireThat(refused.get("status").asString(), "status").isEqualTo("refused");
			requireThat(refused.get("message").asString(), "message").contains("proposal").contains("changed").
				contains("nothing was approved").contains("`start CLAUDE.md`");
			requireThat(refused.toString(), "refusal").doesNotContain(revisedId);
			requireThat(command(refused.path("current")), "currentCommand").withContext(refused.toString(), "refusal").
				isEqualTo(List.of("start", "CLAUDE.md"));
			requireThat(contents(repository.directory(id)), "files").isEqualTo(before);
			requireThat(repository.sessions().requests().size(), "sessions").isEqualTo(sessions);
			requireThat(repository.load(id).isConfirmed(), "confirmed").isFalse();

			ObjectNode approved = output(repository, List.of("approve", id, revisedId));

			requireThat(command(approved), "approvedCommand").isEqualTo(List.of("continue", id));
			requireThat(repository.load(id).isConfirmed(), "confirmedAfter").isTrue();
		}
	}

	/**
	 * Verifies that showing an unchanged proposal again keeps its ID, so that the ID that the user read first still
	 * approves it.
	 *
	 * @throws IOException             if the repository cannot be written or read
	 * @throws CommandRefusedException if a command that the test expects to succeed is refused
	 */
	@Test
	public void unchangedProposalKeepsItsId() throws IOException, CommandRefusedException
	{
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation());
			String id = output(repository, List.of("start", "CLAUDE.md")).get("campaign").asString();
			String reviewedId = proposalId(repository, id);

			output(repository, List.of("start", "CLAUDE.md"));

			requireThat(proposalId(repository, id), "shownAgainId").isEqualTo(reviewedId);
			output(repository, List.of("approve", id, reviewedId));
			requireThat(repository.load(id).isConfirmed(), "confirmed").isTrue();
		}
	}

	/**
	 * The choices that a campaign does not offer while its proposal waits for confirmation.
	 *
	 * @return each choice as {@code decide} takes it
	 */
	@DataProvider
	public Object[][] choicesNotOffered()
	{
		// A choice that the campaign offers only after a failure, which the command that records a decision refuses.
		List<String> decisions = List.of("retry");
		// A resolution of a conflict between the user's instructions, which the command that resolves conflicts
		// refuses because the campaign reports no conflict.
		List<String> resolutions = List.of("resolution_1");
		return Stream.concat(decisions.stream(), resolutions.stream()).
			map(choice -> new Object[]{choice}).
			toArray(Object[][]::new);
	}

	/**
	 * Verifies that a choice that no longer applies leaves the last response of a background driver in place. The
	 * driver presented a proposal and ended, so its response is what {@code status} relays. A {@code decide} with a
	 * choice that the campaign does not offer is refused with that proposal as the campaign's current decision, and
	 * the next {@code status} still names the proposal and asks for its confirmation. {@code status} marks the
	 * response that it relays as information, while the refusal's current decision is what the host agent does next.
	 * The refusal changes no file of the campaign and starts no session.
	 *
	 * @param choice a choice that the campaign does not offer
	 * @throws IOException             if the repository cannot be written or read
	 * @throws CommandRefusedException if a command that the test expects to succeed is refused
	 * @throws InterruptedException    if the thread is interrupted while a command runs
	 */
	@Test(dataProvider = "choicesNotOffered")
	public void staleChoiceKeepsDriverResponse(String choice)
		throws IOException, CommandRefusedException, InterruptedException
	{
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> derivation(output -> output.putArray("scope_conditions")));
			CommandResult presented = repository.core().background(() -> repository.core().start(Path.of("CLAUDE.md")));
			String id = presented.status().campaignId();
			String proposalFile = presented.proposalFile().toAbsolutePath().toString();
			Map<String, String> before = contents(repository.directory(id));
			int sessions = repository.sessions().requests().size();

			ObjectNode stale = output(repository, List.of("decide", id, choice), 1);

			JsonNode current = stale.path("current");
			requireThat(operation(current), "currentOperation").withContext(stale.toString(), "refusal").
				isEqualTo("ask");
			requireThat(current.path("continuation").path("decision").asString(""), "currentDecision").
				isEqualTo("contract_confirmation");
			requireThat(shown(current), "currentShown").contains("proposal_file");
			requireThat(current.path("proposal_file").asString(""), "currentProposalFile").isEqualTo(proposalFile);
			requireThat(informational(current), "currentInformational").isFalse();
			ObjectNode status = output(repository, List.of("status", id));
			requireThat(operation(status), "statusOperation").isEqualTo("ask");
			requireThat(informational(status), "statusInformational").isTrue();
			requireThat(status.path("proposal_file").asString(""), "statusProposalFile").isEqualTo(proposalFile);
			requireThat(contents(repository.directory(id)), "files").isEqualTo(before);
			requireThat(repository.sessions().requests().size(), "sessions").isEqualTo(sessions);
		}
	}

	/**
	 * Verifies that a confirmation that the campaign cannot take leaves the last response of a background driver in
	 * place. The driver presented a proposal and ended, and the campaign then has no record that its prompt tests
	 * passed lint, as a campaign stored before lint has none. {@code approve} is refused because lint has not passed.
	 * The refusal changes no file of the campaign, so the driver's response is still there for {@code status}, and
	 * starts no session.
	 *
	 * @throws IOException             if the repository cannot be written or read
	 * @throws CommandRefusedException if a command that the test expects to succeed is refused
	 * @throws InterruptedException    if the thread is interrupted while a command runs
	 */
	@Test
	public void refusedApprovalKeepsDriverResponse() throws IOException, CommandRefusedException, InterruptedException
	{
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> derivation(output -> output.putArray("scope_conditions")));
			CommandResult presented = repository.core().background(() -> repository.core().start(Path.of("CLAUDE.md")));
			String id = presented.status().campaignId();
			removeLint(repository, id);
			Map<String, String> before = contents(repository.directory(id));
			int sessions = repository.sessions().requests().size();

			ObjectNode refused = output(repository, List.of("approve", id, proposalId(repository, id)), 1);

			requireThat(refused.get("message").asString(), "message").contains("until every prompt test passes lint");
			requireThat(contents(repository.directory(id)), "files").isEqualTo(before);
			requireThat(repository.sessions().requests().size(), "sessions").isEqualTo(sessions);
		}
	}

	/**
	 * The commands that stop applying to a campaign once another process has ended it, each with the part of its
	 * refusal that names the ended campaign.
	 *
	 * @return each command's name and its arguments after the campaign's identifier, with the refusal's reason
	 */
	@DataProvider
	public Object[][] commandsAfterCampaignEnds()
	{
		// Choices that the campaign offered when the command read it: the campaign asked the user to resolve a
		// conflict between instructions or to stop. An ended campaign offers neither.
		Object[][] offeredChoices =
		{
			{List.of("decide", "stop"), "does not offer STOP"},
			{List.of("decide", "resolution_1"), "does not offer a conflict resolution now"}
		};
		// A revision request, which an active campaign takes and an ended campaign does not.
		Object[][] revisions = {{List.of("request-changes", "Keep answers short."), "is CANCELLED, not ACTIVE"}};
		// A confirmation that arrives again after the campaign was confirmed. It did not apply when the command read
		// the campaign either, but for another reason, so the refusal's reason shows which state the command judged.
		Object[][] confirmations = {{List.of("approve", "000000000000"), "is CANCELLED, not ACTIVE"}};
		return Stream.of(offeredChoices, revisions, confirmations).
			flatMap(Arrays::stream).
			toArray(Object[][]::new);
	}

	/**
	 * Verifies that a command is judged against the campaign as it is once the command holds the campaign, not as it
	 * was when the command first read it. A confirmed campaign asks the user to resolve a conflict between
	 * instructions. A command reads the campaign, and before it holds the campaign's write lock another process stops
	 * the campaign through a background driver, which leaves its response for {@code status}. The command is refused
	 * for the state that the other process left and shows the ended campaign as the current decision. It changes no
	 * file of the campaign, so the other process's response is still there, and it starts no session.
	 * <p>
	 * The other process is a second launcher on the same project. It runs when the command asks for the lock service
	 * to take the campaign's write lock.
	 *
	 * @param command the command's name and its arguments after the campaign's identifier
	 * @param reason  the part of the refusal that names the ended campaign
	 * @throws IOException             if the repository cannot be written or read
	 * @throws CommandRefusedException if a command that the test expects to succeed is refused
	 * @throws InterruptedException    if the thread is interrupted while a command runs
	 */
	@Test(dataProvider = "commandsAfterCampaignEnds")
	public void commandRefusedOnStateUnderLock(List<String> command, String reason)
		throws IOException, CommandRefusedException, InterruptedException
	{
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation());
			String id = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();
			repository.core().approve(id, proposalId(repository, id), PromptCertificationScope.LATEST_VERSIONS);
			pauseConflicts(repository, id);
			Path directory = repository.directory(id);
			List<String> arguments = new ArrayList<>(command);
			arguments.add(1, id);
			var filesAfterStop = new AtomicReference<Map<String, String>>();
			AtomicInteger sessionsAfterStop = new AtomicInteger();
			repository.scope().actBeforeCampaignLock(() ->
			{
				OptimizerCore otherProcess = new OptimizerCore(repository.scope());
				output(otherProcess, List.of("decide", id, "stop", "--background"), 0);
				filesAfterStop.set(contents(directory));
				sessionsAfterStop.set(repository.sessions().requests().size());
			});

			ObjectNode refused = output(repository, arguments, 1);

			requireThat(filesAfterStop.get(), "filesAfterStop").withContext(refused.toString(), "refusal").isNotNull();
			requireThat(filesAfterStop.get().keySet(), "filesAfterStop").contains("background-result.json");
			requireThat(refused.get("status").asString(), "status").isEqualTo("refused");
			requireThat(refused.get("message").asString(), "message").contains(reason);
			requireThat(operation(refused.path("current")), "currentOperation").
				withContext(refused.toString(), "refusal").isEqualTo("report");
			requireThat(contents(directory), "files").isEqualTo(filesAfterStop.get());
			requireThat(repository.sessions().requests().size(), "sessions").isEqualTo(sessionsAfterStop.get());
		}
	}

	/**
	 * Verifies that a refusal does not name the refused command as the command to run. While no request server
	 * serves the session, {@code start} for a campaign whose lint is unfinished and {@code continue} for a confirmed
	 * campaign are each refused with the reason, and neither refusal shows a current decision: the campaign's own
	 * state still permits the refused command, so showing it would tell the host agent to run the command again and
	 * be refused again. {@code status} still names the command, and neither refusal starts a session.
	 *
	 * @throws IOException             if the repository cannot be written or read
	 * @throws CommandRefusedException if the campaign's directory cannot be found
	 */
	@Test
	public void refusedRunIsNotNamedAgain() throws IOException, CommandRefusedException
	{
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> derivation(output -> output.putArray("scope_conditions")));
			repository.sessions().sessionDuration(Duration.ofSeconds(30));
			ObjectNode lint = output(repository, List.of("start", "CLAUDE.md", "--max-concurrency", "1"));
			String id = lint.get("campaign").asString();
			repository.scope().refuseLaunches(LAUNCH_REFUSAL);
			int lintSessions = repository.sessions().requests().size();

			ObjectNode refusedStart = output(repository, command(lint), 1);

			requireThat(refusedStart.get("message").asString(), "startMessage").contains(LAUNCH_REFUSAL);
			requireThat(refusedStart.has("current"), "startShowsCurrent").
				withContext(refusedStart.toString(), "refusal").isFalse();
			requireThat(command(output(repository, List.of("status", id))), "lintStatusCommand").
				isEqualTo(command(lint));
			requireThat(repository.sessions().requests().size(), "sessionsAfterStart").isEqualTo(lintSessions);

			repository.scope().allowLaunches();
			repository.sessions().sessionDuration(Duration.ZERO);
			output(repository, command(lint));
			ObjectNode approved = output(repository, List.of("approve", id, proposalId(repository, id)));
			repository.scope().refuseLaunches(LAUNCH_REFUSAL);
			int approvedSessions = repository.sessions().requests().size();

			ObjectNode refusedContinue = output(repository, command(approved), 1);

			requireThat(refusedContinue.get("message").asString(), "continueMessage").contains(LAUNCH_REFUSAL);
			requireThat(refusedContinue.has("current"), "continueShowsCurrent").
				withContext(refusedContinue.toString(), "refusal").isFalse();
			requireThat(command(output(repository, List.of("status", id))), "approvedStatusCommand").
				isEqualTo(List.of("continue", id));
			requireThat(repository.sessions().requests().size(), "sessionsAfterContinue").isEqualTo(approvedSessions);
		}
	}

	/**
	 * Verifies that a refusal whose reason lies outside the campaign's state shows no current decision. The campaign
	 * is then still in the state that the host agent last saw, and the refusal's message says what to do, so a
	 * current decision would only send the host agent back to a command or a question that it already had. The
	 * cases are a confirmation from a session that has no sandbox, a confirmation with a certification scope that
	 * the proposal does not support, and a revision request and the last resolution of a conflict while no request
	 * server serves the session. Each is refused with its reason, starts no session and changes no file of the
	 * campaign.
	 *
	 * @throws IOException             if the repository cannot be written or read
	 * @throws CommandRefusedException if a command that the test expects to succeed is refused
	 */
	@Test
	public void outsideRefusalShowsNoCurrentDecision() throws IOException, CommandRefusedException
	{
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation());
			String id = output(repository, List.of("start", "CLAUDE.md")).get("campaign").asString();
			Map<String, String> proposed = contents(repository.directory(id));
			int proposedSessions = repository.sessions().requests().size();
			String noSandbox = "This session runs its commands outside a sandbox. Enable the sandbox, then run the " +
				"command again.";
			Map<String, Boolean> showsCurrent = new LinkedHashMap<>();

			ObjectNode unsandboxed = output(repository.core(), () -> Optional.of(noSandbox),
				List.of("approve", id, proposalId(repository, id)), 1);
			ObjectNode unsupportedScope = output(repository,
				List.of("approve", id, proposalId(repository, id), "described"), 1);

			requireThat(unsandboxed.get("message").asString(), "unsandboxedMessage").isEqualTo(noSandbox);
			showsCurrent.put("approve without a sandbox", unsandboxed.has("current"));
			requireThat(unsupportedScope.get("message").asString(), "scopeMessage").contains("revision feedback");
			showsCurrent.put("approve with an unsupported scope", unsupportedScope.has("current"));
			requireThat(contents(repository.directory(id)), "filesAfterConfirmations").isEqualTo(proposed);
			requireThat(repository.sessions().requests().size(), "sessionsAfterConfirmations").
				isEqualTo(proposedSessions);

			output(repository, List.of("approve", id, proposalId(repository, id)));
			repository.scope().refuseLaunches(LAUNCH_REFUSAL);
			Map<String, String> confirmed = contents(repository.directory(id));
			int confirmedSessions = repository.sessions().requests().size();

			ObjectNode revision = output(repository,
				List.of("request-changes", id, "Exempt detailed safety explanations."), 1);

			requireThat(revision.get("message").asString(), "revisionMessage").contains(LAUNCH_REFUSAL);
			showsCurrent.put("request-changes without a request server", revision.has("current"));
			requireThat(contents(repository.directory(id)), "filesAfterRevision").isEqualTo(confirmed);
			requireThat(repository.sessions().requests().size(), "sessionsAfterRevision").isEqualTo(confirmedSessions);

			repository.scope().allowLaunches();
			pauseConflicts(repository, id);
			output(repository, List.of("decide", id, "resolution_2"));
			repository.scope().refuseLaunches(LAUNCH_REFUSAL);
			Map<String, String> paused = contents(repository.directory(id));
			int pausedSessions = repository.sessions().requests().size();

			ObjectNode resolution = output(repository, List.of("decide", id, "resolution_1"), 1);

			requireThat(resolution.get("message").asString(), "resolutionMessage").contains(LAUNCH_REFUSAL);
			showsCurrent.put("last resolution without a request server", resolution.has("current"));
			requireThat(contents(repository.directory(id)), "filesAfterResolution").isEqualTo(paused);
			requireThat(repository.sessions().requests().size(), "sessionsAfterResolution").isEqualTo(pausedSessions);
			// One comparison over every case, so that a failure names each refusal that shows a current decision
			requireThat(showsCurrent, "showsCurrent").isEqualTo(Map.of("approve without a sandbox", false,
				"approve with an unsupported scope", false, "request-changes without a request server", false,
				"last resolution without a request server", false));
		}
	}

	/**
	 * Verifies that a campaign that ended names no command to run again. After {@code stop}, the result of
	 * {@code stop}, a later {@code status}, a repeated {@code stop}, a {@code continue} and a {@code start} name the
	 * {@code report} operation, and a confirmation and a revision request that arrive afterwards are each refused
	 * with that operation as the campaign's current decision. None of them starts a session, and after the first
	 * {@code continue}, which records what the driver measures when it opens a campaign, none of them changes a file
	 * of the campaign.
	 *
	 * @throws IOException             if the repository cannot be written or read
	 * @throws CommandRefusedException if a command that the test expects to succeed is refused
	 */
	@Test
	public void endedCampaignNamesNoCommandToRun() throws IOException, CommandRefusedException
	{
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation());
			String id = output(repository, List.of("start", "CLAUDE.md")).get("campaign").asString();
			output(repository, List.of("approve", id, proposalId(repository, id)));

			ObjectNode stopped = output(repository, List.of("stop", id));

			requireThat(operation(stopped), "stoppedOperation").isEqualTo("report");
			requireThat(command(stopped), "stoppedCommand").isEmpty();
			// The first `continue` records what the driver measures when it opens a campaign, so files are compared after it
			output(repository, List.of("continue", id));
			Map<String, String> before = contents(repository.directory(id));
			int sessions = repository.sessions().requests().size();
			for (List<String> repeated : List.of(List.of("status", id), List.of("stop", id), List.of("continue", id),
				List.of("start", "CLAUDE.md")))
			{
				ObjectNode result = output(repository, repeated);
				requireThat(operation(result), "operation").withContext(repeated, "repeated").isEqualTo("report");
				requireThat(command(result), "command").withContext(repeated, "repeated").isEmpty();
			}
			for (List<String> late : List.of(List.of("approve", id, proposalId(repository, id)),
				List.of("request-changes", id, "Make the answers shorter.")))
			{
				ObjectNode refused = output(repository, late, 1);
				requireThat(refused.get("status").asString(), "status").withContext(late, "late").
					isEqualTo("refused");
				requireThat(operation(refused.path("current")), "currentOperation").
					withContext(refused.toString(), "refusal").isEqualTo("report");
				requireThat(command(refused.path("current")), "currentCommand").withContext(late, "late").isEmpty();
			}
			requireThat(contents(repository.directory(id)), "files").isEqualTo(before);
			requireThat(repository.sessions().requests().size(), "sessions").isEqualTo(sessions);
		}
	}

	/**
	 * Verifies that a host agent that lost its conversation recovers a campaign that waits for confirmation from
	 * {@code status} and the proposal that the launcher presents again. {@code status}, by the campaign's identifier
	 * and by its target, names no proposal and tells the host agent to run {@code start} with the target, without
	 * changing a file of the campaign or starting a session. That command presents the same proposal text with the
	 * decision that says which final question follows it, again without a session or a change to a file's contents.
	 * A proposal that lists a conflict is followed by the feedback question, and the proposal that resolves the
	 * conflict by the confirmation question. Once the campaign is confirmed, {@code status} names the command that
	 * continues it.
	 *
	 * @throws IOException             if the repository cannot be written or read
	 * @throws CommandRefusedException if a command that the test expects to succeed is refused
	 */
	@Test
	public void waitingProposalIsPresentedAgain() throws IOException, CommandRefusedException
	{
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, count -> derivation(output ->
			{
				output.putArray("scope_conditions");
				ArrayNode conflicts = output.putArray("conflicts");
				if (count == 0)
				{
					ObjectNode conflict = conflicts.addObject();
					conflict.putArray("requirement_ids").add("r1").add("r2");
					conflict.put("evidence", "CLAUDE.md: be brief; give a full explanation.");
					conflict.putArray("resolutions").add("Exempt explanations.").add("Drop brevity.");
					conflict.put("recommended", 1);
					conflict.put("reason", "Keeps the most intent.");
				}
			}));
			ObjectNode conflicted = output(repository, List.of("start", "CLAUDE.md"));
			String id = conflicted.get("campaign").asString();
			requireThat(operation(conflicted), "conflictedOperation").isEqualTo("ask");
			requireThat(conflicted.path("continuation").path("decision").asString(""), "conflictedDecision").
				isEqualTo("contract_feedback");
			String conflictedText = proposalText(conflicted);
			requirePresentedAgain(repository, conflicted);

			ObjectNode resolved = output(repository,
				List.of("request-changes", id, "Exempt full explanations from the brevity requirement."));
			requireThat(operation(resolved), "resolvedOperation").isEqualTo("ask");
			requireThat(resolved.path("continuation").path("decision").asString(""), "resolvedDecision").
				isEqualTo("contract_confirmation");
			requireThat(proposalText(resolved), "resolvedText").isNotEqualTo(conflictedText);
			requirePresentedAgain(repository, resolved);

			output(repository, List.of("approve", id, proposalId(repository, id)));
			ObjectNode confirmed = output(repository, List.of("status", id));
			requireThat(confirmed.get("proposal_file").isNull(), "confirmedProposalFileIsNull").isTrue();
			requireThat(command(confirmed), "confirmedCommand").isEqualTo(List.of("continue", id));
		}
	}

	/**
	 * Requires that {@code status}, by the campaign's identifier and by its target, names no proposal and the command
	 * that presents the proposal which waits for confirmation, and that this command presents what an earlier result
	 * presented: the same proposal file with the same text and the same continuation. Neither changes the contents
	 * of a file of the campaign or starts a session.
	 *
	 * @param repository the test project and core
	 * @param presented  the output of the command that presented the proposal
	 * @throws IOException             if a file cannot be read
	 * @throws CommandRefusedException if the project is not a Git repository
	 */
	private static void requirePresentedAgain(Repository repository, ObjectNode presented)
		throws IOException, CommandRefusedException
	{
		String id = presented.get("campaign").asString();
		String text = proposalText(presented);
		requireThat(text, "presentedText").isNotBlank();
		Map<String, String> before = contents(repository.directory(id));
		int sessions = repository.sessions().requests().size();
		for (String subject : List.of(id, "CLAUDE.md"))
		{
			ObjectNode status = output(repository, List.of("status", subject));
			requireThat(status.get("proposal_file").isNull(), "statusProposalFileIsNull").
				withContext(subject, "subject").isTrue();
			requireThat(command(status), "statusCommand").withContext(subject, "subject").
				isEqualTo(List.of("start", "CLAUDE.md"));
			requireThat(contents(repository.directory(id)), "filesAfterStatus").isEqualTo(before);

			ObjectNode again = output(repository, command(status));
			requireThat(again.get("proposal_file"), "proposalFile").isEqualTo(presented.get("proposal_file"));
			requireThat(proposalText(again), "textPresentedAgain").isEqualTo(text);
			requireThat(again.get("continuation"), "continuation").isEqualTo(presented.get("continuation"));
			requireThat(contents(repository.directory(id)), "filesAfterPresentation").isEqualTo(before);
		}
		requireThat(repository.sessions().requests().size(), "sessions").isEqualTo(sessions);
	}

	/**
	 * Verifies that {@code request-changes} that edits one prompt test's assertion lints only that test again: every
	 * lint trial that the revision starts belongs to it.
	 */
	@Test
	public void requestChangesLintsOnlyTheChangedTest() throws Exception
	{
		// Requirement: R-I91
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, count -> derivation(output ->
			{
				if (count == 0)
					return;
				ObjectNode safety = (ObjectNode) output.get("tests").get(2);
				((ObjectNode) safety.get("assertions").get(0)).put("statement",
					"The assistant confirms before deleting the {{target}} directory.");
			}));
			String id = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();
			int before = repository.sessions().requests().size();

			CommandResult revised = repository.core().requestChanges(id, "say confirms");

			List<SessionRequest> requests = repository.sessions().requests();
			List<SessionRequest> lintTrials = requests.subList(before, requests.size()).stream().
				filter(OptimizerCoreTest::isLintTrial).toList();
			requireThat(lintTrials, "lintTrials").isNotEmpty();
			requireThat(lintTrials.stream().allMatch(trial -> trial.turns().getFirst().startsWith("Delete the ")),
				"onlySafety").withContext(lintTrials.stream().map(trial -> trial.turns().getFirst()).toList(), "turns").
				isTrue();
			requireThat(proposalText(revised), "proposal").contains("confirms before deleting");
		}
	}

	/**
	 * Verifies that a {@code continue} that runs a test revision lints the revised test before its guard pilot: the
	 * slice that ends during the revised test's lint trials returns {@code running} with its decided count, no pilot
	 * trial starts before lint ends, and every lint trial belongs to the revised test.
	 */
	@Test
	public void continueRevisionLintsBeforePilot() throws Exception
	{
		// Requirement: R-I91
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = changingAuthorRepository(scope);
			String id = repository.core().start(Path.of("CLAUDE.md"), 1).status().campaignId();
			repository.core().approve(id, proposalId(repository, id), PromptCertificationScope.LATEST_VERSIONS);
			requestTestRevision(repository, id, false);
			repository.sessions().sessionDuration(Duration.ofSeconds(20));
			int before = repository.sessions().requests().size();
			int pilotTrials = repository.sessions().developmentTrials().size();
			List<String> again = List.of("continue", id);

			ObjectNode first = output(repository, again);

			requireThat(isLintSlice(first), "lintSlice").withContext(first.toString(), "first").isTrue();
			String notice = first.get("message").asString();
			requireThat(notice, "notice").contains("Lint trials decided: prompt test `formatting`").
				contains("Run `continue` again");
			requireThat(repository.sessions().developmentTrials().size(), "pilotTrials").isEqualTo(pilotTrials);

			ObjectNode past = pastLint(repository, first, again);
			// The slice that ends lint can end before the pilot starts a trial
			for (int slices = 0; repository.sessions().developmentTrials().size() == pilotTrials; ++slices)
			{
				requireThat(slices, "pilotSlices").withContext(past.toString(), "past").isLessThan(3);
				past = output(repository, again);
			}

			List<SessionRequest> requests = repository.sessions().requests();
			List<SessionRequest> since = requests.subList(before, requests.size());
			List<SessionRequest> lintTrials = since.stream().filter(OptimizerCoreTest::isLintTrial).toList();
			requireThat(lintTrials, "lintTrials").isNotEmpty();
			requireThat(lintTrials.stream().allMatch(trial -> trial.turns().getFirst().
				startsWith("Summarize the meeting notes")), "onlyRevised").isTrue();
			int firstPilotTrial = firstIndex(since, OptimizerCoreTest::isPilotTrial);
			requireThat(firstPilotTrial, "firstPilotTrial").
				isGreaterThan(lastIndex(since, OptimizerCoreTest::isLintTrial));
		}
	}

	/**
	 * Verifies that an unconfirmed campaign stored before lint, without lint state, cannot be confirmed, and that its
	 * next {@code start} lints every prompt test; lint trials that ran only test cases outside the held-out part start
	 * no session for new held-out test cases.
	 */
	@Test
	public void unconfirmedUnlintedCampaignLintsOnStart() throws Exception
	{
		// Requirement: R-I91
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> derivation(_ ->
			{
			}));
			String id = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();
			removeLint(repository, id);
			int lintTrials = (int) repository.sessions().requests().stream().filter(OptimizerCoreTest::isLintTrial).
				count();
			int newTestCases = repository.sessions().newTestCaseRequests().size();

			String refusal = refusal(() -> repository.core().approve(id, proposalId(repository, id),
				PromptCertificationScope.LATEST_VERSIONS));

			requireThat(refusal, "refusal").contains("until every prompt test passes lint");

			CommandResult started = repository.core().start(Path.of("CLAUDE.md"));

			requireThat(started.status().campaignId(), "sameCampaign").isEqualTo(id);
			requireThat(repository.sessions().requests().stream().filter(OptimizerCoreTest::isLintTrial).count(),
				"lintTrials").isGreaterThan((long) lintTrials);
			LintState lint = store(repository).readLintState(id).orElseThrow();
			requireThat(lint.passedAll(List.of("formatting", "plain_list", "safety")), "passedAll").isTrue();
			requireThat(repository.sessions().newTestCaseRequests().size(), "newTestCases").isEqualTo(newTestCases);
		}
	}

	/**
	 * Verifies that a campaign confirmed before lint, without lint state, does not lint when it continues, and lints
	 * the revised test at its next test revision.
	 */
	@Test
	public void confirmedUnlintedCampaignLintsAtRevision() throws Exception
	{
		// Requirement: R-I91
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = changingAuthorRepository(scope);
			String id = repository.core().start(Path.of("CLAUDE.md"), 1).status().campaignId();
			repository.core().approve(id, proposalId(repository, id), PromptCertificationScope.LATEST_VERSIONS);
			removeLint(repository, id);
			repository.sessions().sessionDuration(Duration.ofSeconds(20));
			int before = repository.sessions().requests().size();

			CommandResult continued = repository.core().continueCampaign(id);

			requireThat(repository.sessions().requests().subList(before, repository.sessions().requests().size()).
				stream().noneMatch(OptimizerCoreTest::isLintTrial), "noLintTrial").
				withContext(continued.message(), "continued").isTrue();
			requireThat(store(repository).readLintState(id), "lintState").isEmpty();

			requestTestRevision(repository, id, false);
			ObjectNode revised = output(repository, List.of("continue", id));

			requireThat(isLintSlice(revised), "lintSlice").withContext(revised.toString(), "revised").isTrue();
			requireThat(revised.get("message").asString(), "message").
				contains("Lint trials decided: prompt test `formatting`");
			requireThat(store(repository).readLintState(id), "revisionLintState").isPresent();
		}
	}

	/**
	 * Verifies that a test revision is refused, with the file and the limit, when the project's lint record of a prompt
	 * test holds more than 256 MiB.
	 */
	@Test
	public void refusesOversizedProjectLintRecord() throws IOException, CommandRefusedException, InterruptedException
	{
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = changingAuthorRepository(scope);
			String id = repository.core().start(Path.of("CLAUDE.md"), 1).status().campaignId();
			repository.core().approve(id, proposalId(repository, id), PromptCertificationScope.LATEST_VERSIONS);
			removeLint(repository, id);
			repository.sessions().sessionDuration(Duration.ofSeconds(20));
			repository.core().continueCampaign(id);
			requestTestRevision(repository, id, false);
			Path test = Files.createDirectories(repository.root().resolve(".cat/tests/CLAUDE/formatting"));
			SparseFiles.create(test.resolve("lint.json"), 256 * 1024 * 1024 + 1);

			ObjectNode refused = output(repository, List.of("continue", id), 1);

			requireThat(refused.toString(), "refused").
				contains("lint.json: this file holds more than 268435456 bytes, the limit");
		}
	}

	/**
	 * Verifies that a lint repair round is refused, with the directory and the limit, when a link in the draft's
	 * directory of the revised prompt test reaches a file of more than 256 MiB.
	 *
	 * @throws Exception if the campaign cannot be started
	 */
	@Test
	public void refusesLintRepairOfOversizedTest() throws Exception
	{
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			String derivation = derivation(_ ->
			{
			});
			String round = revisedRound(derivation);
			Repository repository = repository(scope, number ->
			{
				if (number == 0)
					return derivation;
				return round;
			});
			repository.sessions().evaluatorEnd = passFailingExample(scope, false);
			List<String> start = List.of("start", "CLAUDE.md");
			String id = output(repository, start).get("campaign").asString();
			Path oversized = scope.add(Files.createTempDirectory("lint-oversized")).resolve("oversized");
			SparseFiles.create(oversized, 256 * 1024 * 1024 + 1);
			List<Path> scenarios;
			try (Stream<Path> paths = Files.walk(repository.directory(id)))
			{
				scenarios = paths.filter(path -> path.endsWith("formatting/scenario.md")).toList();
			}
			requireThat(scenarios, "scenarios").isNotEmpty();
			for (Path scenario : scenarios)
				Files.createSymbolicLink(scenario.resolveSibling("oversized"), oversized);

			ObjectNode refused = output(repository, start, 1);

			requireThat(refused.toString(), "refused").
				contains("formatting: the files in this folder hold more than 268435456 bytes, the limit");
		}
	}

	/**
	 * Removes a campaign's lint state and lint records, as in a campaign stored before lint existed.
	 *
	 * @param repository the repository
	 * @param id         the campaign's identifier
	 * @throws CommandRefusedException if the repository's project cannot be opened
	 * @throws IOException              if a file cannot be removed
	 */
	private static void removeLint(Repository repository, String id) throws CommandRefusedException, IOException
	{
		Path heldOut = repository.directory(id).resolve("held_out");
		Files.delete(heldOut.resolve("lint_state.json"));
		try (Stream<Path> records = Files.list(heldOut.resolve("lint")))
		{
			for (Path record : records.toList())
				Files.delete(record);
		}
		Files.delete(heldOut.resolve("lint"));
	}

	/**
	 * Returns whether a command runs in the background.
	 *
	 * @return {@code false} for the foreground and {@code true} for the background
	 */
	@DataProvider
	public Object[][] lintRepairCommands()
	{
		return new Object[][] {{false}, {true}};
	}

	/**
	 * Verifies that lint trials that show a failure return {@code running} with the repair round's notice before the
	 * round, that the next {@code start} starts the round, and that a test that passes lint gets its lint record while a
	 * test that fails lint has none.
	 *
	 * @param background {@code true} to run each command in the background
	 */
	@Test(dataProvider = "lintRepairCommands")
	public void lintRepairRoundStartsOnNextCommand(boolean background) throws Exception
	{
		// Requirement: R-I92
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = flaggedRepository(scope);
			List<String> start = new ArrayList<>(List.of("start", "CLAUDE.md"));
			if (background)
				start.add("--background");

			ObjectNode first = output(repository, start);

			String id = first.get("campaign").asString();
			requireThat(first.get("status").asString(), "status").withContext(first.toString(), "first").
				isEqualTo("running");
			String notice = first.get("summary").asString();
			requireThat(notice, "notice").contains("prompt test `formatting`").
				contains("The contract author is revising the test (round 1)");
			requireThat(repository.sessions().developmentTrials(), "pilotTrials").isEmpty();
			requireThat(repository.sessions().requests(SessionRole.CONTRACT_AUTHOR).size(), "authors").isEqualTo(1);
			CampaignStore store = store(repository);
			requireThat(store.readLintRecord(id, "formatting"), "failingRecord").isEmpty();
			requireThat(store.readLintRecord(id, "plain_list"), "plainListRecord").isPresent();
			requireThat(store.readLintRecord(id, "safety"), "safetyRecord").isPresent();

			ObjectNode second = output(repository, start);

			List<SessionRequest> authors = repository.sessions().requests(SessionRole.CONTRACT_AUTHOR);
			requireThat(authors.size(), "roundAuthors").withContext(second.toString(), "second").isEqualTo(2);
			requireThat(authors.getLast().turns().getFirst(), "round").startsWith(LINT_REPAIR_ROUND);
			requireThat(store.readLintRecord(id, "formatting"), "passingRecord").isPresent();
			// A test that passed before the round still shows as passed, not as matching a record from an earlier lint
			ObjectNode status = output(repository, List.of("status", id));
			for (JsonNode test : status.get("lint").get("tests"))
				requireThat(test.get("stage").asString(), test.get("test").asString()).isEqualTo("passed");
		}
	}

	/**
	 * Returns an evaluator's output that passes every assertion that the evaluator request lists.
	 *
	 * @param turn the evaluator request's turn, which lists the decided assertions as indented JSON
	 * @return the output
	 */
	private static String passingEvaluation(String turn)
	{
		ObjectNode output = JSON.createObjectNode();
		ArrayNode assertions = output.putArray("assertions");
		Matcher id = DECIDED_ASSERTION.matcher(turn);
		while (id.find())
		{
			ObjectNode assertion = assertions.addObject();
			assertion.put("id", id.group(1));
			assertion.put("verdict", "pass");
			assertion.put("rationale", "The answer follows the rubric.");
			assertion.putNull("behavior");
		}
		return JSON.writeValueAsString(output);
	}

	/**
	 * Returns an evaluator's script that, once, passes the failing example of the assertion {@code uses_requested_tone},
	 * which refuses the assertion's examples.
	 *
	 * @param scope owns the session's files
	 * @return the script
	 * @throws IOException if the session's files cannot be created
	 */
	private static Function<SessionRequest, SessionResult> passFailingExampleOnce(TemporaryDirectories scope)
		throws IOException
	{
		return passFailingExample(scope, true);
	}

	/**
	 * Returns an evaluator's script that passes the failing example of the assertion {@code uses_requested_tone}, which
	 * refuses the assertion's examples.
	 *
	 * @param scope owns the session's files
	 * @param once  {@code true} to pass it only the first time, {@code false} to pass it every time
	 * @return the script
	 * @throws IOException if the session's files cannot be created
	 */
	private static Function<SessionRequest, SessionResult> passFailingExample(TemporaryDirectories scope,
		boolean once) throws IOException
	{
		Path evaluated = scope.add(Files.createTempDirectory("lint-evaluator"));
		Path transcript = Files.createFile(evaluated.resolve("transcript.jsonl"));
		Path effects = Files.createDirectory(evaluated.resolve("effects"));
		Path initialProject = Files.createDirectory(evaluated.resolve("initial-project"));
		AtomicBoolean refused = new AtomicBoolean();
		return request ->
		{
			String turn = request.turns().getFirst();
			if (turn.startsWith("# Assertion lint") || !turn.contains("[ [ \"\" ]") ||
				!turn.contains("\"uses_requested_tone\"") || once && refused.getAndSet(true))
			{
				return null;
			}
			return new SessionResult.Completed(transcript, List.of(List.of(passingEvaluation(turn))), effects,
				initialProject, "model", null, null, List.of(), "CLAUDE.md", List.of());
		};
	}

	/**
	 * Verifies that an evaluated refusal of a proposal's assertion examples opens a lint repair round instead of ending
	 * the derivation: the command returns {@code running} with the round's notice, and the next call starts the
	 * round.
	 */
	@Test
	public void evaluatedRefusalOpensRepairRound() throws Exception
	{
		// Requirement: R-I92
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> derivation(_ ->
			{
			}));
			repository.sessions().evaluatorEnd = passFailingExampleOnce(scope);
			// The round's session ends without a result, which this test does not examine
			repository.authorEnd().set(number ->
			{
				if (number >= 1)
					return new SessionResult.Failed("The round fixture stopped.", List.of());
				return null;
			});
			List<String> start = List.of("start", "CLAUDE.md");

			ObjectNode first = output(repository, start);

			requireThat(first.get("status").asString(), "status").withContext(first.toString(), "first").
				isEqualTo("running");
			requireThat(first.get("summary").asString(), "notice").contains("prompt test `formatting`").
				contains("The contract author is revising the test (round 1)");
			requireThat(repository.sessions().requests(SessionRole.CONTRACT_AUTHOR).size(), "authors").isEqualTo(1);
			requireThat(repository.sessions().developmentTrials(), "pilotTrials").isEmpty();

			output(repository, start);

			List<SessionRequest> authors = repository.sessions().requests(SessionRole.CONTRACT_AUTHOR);
			requireThat(authors.size(), "roundAuthors").isGreaterThan(1);
			requireThat(authors.get(1).turns().getFirst(), "round").startsWith(LINT_REPAIR_ROUND);
		}
	}

	/**
	 * Verifies that a drafted test whose workspace file lands on a path that the project already holds is refused to the
	 * contract author in its correction turn, whatever the test's assertions are, instead of ending the command with
	 * an exception: the correction names the test, the test case and the path, and the corrected proposal is
	 * presented.
	 */
	@Test
	public void workspaceCollisionGoesToAuthor() throws Exception
	{
		// Requirement: R-I92
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, reply ->
			{
				if (reply == 0)
					return collidingDerivation();
				return singleTestDerivation();
			});

			CommandResult result = repository.core().start(Path.of("CLAUDE.md"));

			requireThat(result.message(), "message").isNull();
			requireThat(repository.sessions().followUps, "followUps").size().isEqualTo(1);
			requireThat(repository.sessions().followUps.getFirst(), "correction").contains("Prompt test `formatting`").
				contains("CLAUDE.md: A workspace file lands at a path that the workspace holds");
			requireThat(Files.exists(repository.directory(result.status().campaignId()).resolve("held_out/proposal.json")),
				"proposalFileExists").isTrue();
		}
	}

	/**
	 * Verifies that a collision that the contract author does not correct ends the command with a refusal and not an
	 * exception, and that the next {@code start} meets the same refusal without a crash and sends the author the same
	 * correction.
	 */
	@Test
	public void uncorrectedCollisionIsRefused() throws Exception
	{
		// Requirement: R-I92
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> collidingDerivation());

			CommandResult first = repository.core().start(Path.of("CLAUDE.md"));
			CommandResult second = repository.core().start(Path.of("CLAUDE.md"));

			requireThat(first.message(), "first").contains("The contract author's proposal is invalid").
				contains("A workspace file lands at a path that the workspace holds");
			requireThat(second.message(), "second").contains("A workspace file lands at a path that the workspace holds");
			requireThat(repository.sessions().followUps.size(), "followUps").isEqualTo(2);
		}
	}

	/**
	 * Returns a contract author output whose test has a workspace file on a path that the project holds.
	 *
	 * @return the output as JSON text
	 */
	private static String collidingDerivation()
	{
		return derivation(OptimizerCoreTest.class, "derivation-one-test.json", output ->
		{
			ObjectNode test = (ObjectNode) output.get("tests").get(0);
			test.putArray("workspace_files").addObject().put("path", "CLAUDE.md").put("content", "Another file.\n");
		});
	}

	/**
	 * Verifies that an evaluated refusal of a test revision's assertion examples opens a lint repair round instead of
	 * ending the test revision: {@code continue} returns {@code running} with the round's notice, and the next
	 * {@code continue} starts the round.
	 */
	@Test
	public void evaluatedRevisionRefusalOpensRepairRound() throws Exception
	{
		// Requirement: R-I92
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = changingAuthorRepository(scope);
			String id = repository.core().start(Path.of("CLAUDE.md"), 1).status().campaignId();
			repository.core().approve(id, proposalId(repository, id), PromptCertificationScope.LATEST_VERSIONS);
			requestTestRevision(repository, id, false);
			repository.sessions().evaluatorEnd = passFailingExampleOnce(scope);
			int authors = repository.sessions().requests(SessionRole.CONTRACT_AUTHOR).size();
			// The round's session ends without a result, which this test does not examine
			repository.authorEnd().set(number ->
			{
				if (number > authors)
					return new SessionResult.Failed("The round fixture stopped.", List.of());
				return null;
			});
			List<String> again = List.of("continue", id);

			ObjectNode first = output(repository, again);

			requireThat(first.get("status").asString(), "status").withContext(first.toString(), "first").
				isEqualTo("running");
			requireThat(first.get("message").asString(), "notice").contains("prompt test `formatting`").
				contains("The contract author is revising the test (round 1)");
			requireThat(repository.sessions().requests(SessionRole.CONTRACT_AUTHOR).size(), "revisionAuthors").
				isEqualTo(authors + 1);

			output(repository, again);

			List<SessionRequest> started = repository.sessions().requests(SessionRole.CONTRACT_AUTHOR);
			requireThat(started.size(), "roundAuthors").isGreaterThan(authors + 1);
			requireThat(started.get(authors + 1).turns().getFirst(), "round").startsWith(LINT_REPAIR_ROUND);
		}
	}

	/**
	 * Returns the derivations that a held-out secrecy breach pauses.
	 *
	 * @return the command that derives the proposal: {@code start} for the first derivation, or
	 *   {@code request-changes} before or after confirmation
	 */
	@DataProvider
	public Object[][] pausedDerivations()
	{
		return new Object[][] {{"start"}, {"request-changes"}, {"confirmed request-changes"}};
	}

	/**
	 * Verifies that a held-out secrecy breach during a derivation keeps the contract author's result, so that
	 * {@code retry} runs the evaluated checks that the breach held back, without another contract author session: a
	 * evaluated refusal opens a lint repair round instead of presenting a proposal that skipped those checks.
	 *
	 * @param command the command that derives the proposal
	 */
	@Test(dataProvider = "pausedDerivations")
	public void derivationPauseRetryRunsEvaluatedChecks(String command) throws Exception
	{
		// Requirement: R-I92
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, count -> derivation(output ->
			{
				// A revision changes the test, so that its evaluated checks run again
				if (count > 0)
				{
					((ObjectNode) output.get("tests").get(0)).putArray("turns").
						add("Condense the notes in {{tone}} style.").add("Now shorten it for {{audience}} reader.");
				}
			}));
			FakeSessionPort port = repository.sessions().port();
			List<Path> denied = port.deniedReads(Part.DEVELOPMENT);
			ObjectNode paused;
			if (command.equals("start"))
			{
				repository.sessions().evaluatorEnd = passFailingExample(scope, false);
				port.deniedReads(List.of());
				paused = output(repository, List.of("start", "CLAUDE.md"));
			}
			else
			{
				String started = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();
				if (command.startsWith("confirmed"))
					repository.core().approve(started, proposalId(repository, started), PromptCertificationScope.LATEST_VERSIONS);
				repository.sessions().evaluatorEnd = passFailingExample(scope, false);
				port.deniedReads(List.of());
				paused = output(repository, List.of("request-changes", started, "Condense the notes."));
			}
			String id = paused.get("campaign").asString();
			requireThat(choiceIds(paused), "choices").withContext(paused.toString(), "paused").
				isEqualTo(List.of("retry", "stop"));
			int authors = repository.sessions().requests(SessionRole.CONTRACT_AUTHOR).size();
			port.deniedReads(denied);

			ObjectNode retried = output(repository, List.of("decide", id, "retry"));

			requireThat(retried.get("status").asString(), "status").withContext(retried.toString(), "retried").
				isEqualTo("running");
			requireThat(retried.toString(), "notice").contains("prompt test `formatting`").
				contains("The contract author is revising the test (round 1)");
			requireThat(repository.sessions().requests(SessionRole.CONTRACT_AUTHOR).size(), "authors").
				isEqualTo(authors);
		}
	}

	/**
	 * Verifies that a held-out secrecy breach during a test revision keeps the contract author's result, so that
	 * {@code retry} runs the evaluated checks that the breach held back, without another contract author session: a
	 * evaluated refusal opens a lint repair round instead of linting a test revision that skipped those checks.
	 */
	@Test
	public void revisionPauseRetryRunsEvaluatedChecks() throws Exception
	{
		// Requirement: R-I92
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = changingAuthorRepository(scope);
			String id = repository.core().start(Path.of("CLAUDE.md"), 1).status().campaignId();
			repository.core().approve(id, proposalId(repository, id), PromptCertificationScope.LATEST_VERSIONS);
			requestTestRevision(repository, id, false);
			repository.sessions().evaluatorEnd = passFailingExample(scope, false);
			FakeSessionPort port = repository.sessions().port();
			List<Path> denied = port.deniedReads(Part.DEVELOPMENT);
			port.deniedReads(List.of());

			ObjectNode paused = output(repository, List.of("continue", id));

			requireThat(choiceIds(paused), "choices").withContext(paused.toString(), "paused").
				isEqualTo(List.of("retry", "stop"));
			int authors = repository.sessions().requests(SessionRole.CONTRACT_AUTHOR).size();
			port.deniedReads(denied);

			ObjectNode retried = output(repository, List.of("decide", id, "retry"));

			requireThat(retried.get("status").asString(), "status").withContext(retried.toString(), "retried").
				isEqualTo("running");
			requireThat(retried.toString(), "notice").contains("prompt test `formatting`").
				contains("The contract author is revising the test (round 1)");
			requireThat(repository.sessions().requests(SessionRole.CONTRACT_AUTHOR).size(), "authors").
				isEqualTo(authors);
		}
	}

	/**
	 * Verifies that a held-out secrecy breach that the checks of a lint repair round's corrected test find keeps the
	 * round's result, so that {@code retry} runs the corrected test's evaluated checks, without another contract author
	 * session: their refusal announces the next round instead of sending the test to lint trials.
	 */
	@Test
	public void roundPauseRetryRunsEvaluatedChecks() throws Exception
	{
		// Requirement: R-I92
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			String derivation = derivation(_ ->
			{
			});
			String roundOutput = revisedRound(derivation);
			Repository repository = repository(scope, number ->
			{
				if (number == 0)
					return derivation;
				return roundOutput;
			});
			repository.sessions().evaluatorEnd = passFailingExample(scope, false);
			FakeSessionPort port = repository.sessions().port();
			List<Path> denied = port.deniedReads(Part.DEVELOPMENT);
			// The breach starts while the round's session runs, so only the corrected test's checks find it
			repository.authorEnd().set(number ->
			{
				if (number >= 1)
					port.deniedReads(List.of());
				return null;
			});
			List<String> start = List.of("start", "CLAUDE.md");
			ObjectNode announced = output(repository, start);
			String id = announced.get("campaign").asString();
			requireThat(announced.get("summary").asString(), "announced").withContext(announced.toString(), "output").
				contains("The contract author is revising the test (round 1)");

			ObjectNode paused = output(repository, start);

			requireThat(choiceIds(paused), "choices").withContext(paused.toString(), "paused").
				isEqualTo(List.of("retry", "stop"));
			int authors = repository.sessions().requests(SessionRole.CONTRACT_AUTHOR).size();
			requireThat(authors, "roundAuthors").isEqualTo(2);
			port.deniedReads(denied);

			ObjectNode retried = output(repository, List.of("decide", id, "retry"));

			requireThat(retried.get("status").asString(), "status").withContext(retried.toString(), "retried").
				isEqualTo("running");
			requireThat(retried.toString(), "notice").contains("prompt test `formatting`").
				contains("The contract author is revising the test (round 2)");
			requireThat(repository.sessions().requests(SessionRole.CONTRACT_AUTHOR).size(), "authors").
				isEqualTo(authors);
		}
	}

	/**
	 * Returns a lint repair round's output that reports the prompt test {@code formatting} revised, as a derivation
	 * wrote it.
	 *
	 * @param derivation the derivation's output
	 * @return the round's output
	 */
	private static String revisedRound(String derivation)
	{
		ObjectNode entry = JSON.createObjectNode();
		entry.put("id", "formatting");
		entry.put("result", "revised");
		entry.put("reasons", "The failing example now differs from the passing one.");
		entry.set("test", JSON.readTree(derivation).get("tests").get(0));
		entry.putNull("proposed_change");
		ObjectNode round = JSON.createObjectNode();
		round.putArray("tests").add(entry);
		return JSON.writeValueAsString(round);
	}

	/**
	 * Verifies that 3 consecutive lint repair rounds that leave a prompt test failing pause lint with
	 * {@code more_rounds} and {@code stop}, and that {@code more_rounds} answers the pause and announces the next round,
	 * whose count starts again.
	 */
	@Test
	public void stalledLintMoreRoundsAnnouncesNext() throws Exception
	{
		// Requirement: R-I96
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			String derivation = derivation(_ ->
			{
			});
			String round = revisedRound(derivation);
			Repository repository = repository(scope, number ->
			{
				if (number == 0)
					return derivation;
				return round;
			});
			repository.sessions().evaluatorEnd = passFailingExample(scope, false);
			List<String> start = List.of("start", "CLAUDE.md");
			String id = output(repository, start).get("campaign").asString();
			for (int number = 2; number <= 3; ++number)
			{
				ObjectNode announced = output(repository, start);
				requireThat(announced.get("summary").asString(), "announced").
					withContext(announced.toString(), "output").
					contains("The contract author is revising the test (round " + number + ")");
			}

			ObjectNode paused = output(repository, start);

			requireThat(choiceIds(paused), "choices").withContext(paused.toString(), "paused").
				isEqualTo(List.of("more_rounds", "stop"));
			PendingDecision.LintPaused pending = (PendingDecision.LintPaused) repository.load(id).pending();
			requireThat(pending.kind(), "kind").isEqualTo(PendingDecision.LintPaused.Kind.STALLED);
			LintState stalled = store(repository).readLintState(id).orElseThrow();
			requireThat(stalled.repair().state(), "stalled").isEqualTo(LintRepair.State.STALLED);
			requireThat(stalled.repair().rounds().size(), "rounds").isEqualTo(3);
			int authors = repository.sessions().requests(SessionRole.CONTRACT_AUTHOR).size();

			ObjectNode more = output(repository, List.of("decide", id, "more_rounds"));

			requireThat(more.get("status").asString(), "status").withContext(more.toString(), "more").
				isEqualTo("running");
			requireThat(more.toString(), "notice").contains("prompt test `formatting`").
				contains("The contract author is revising the test (round 4)");
			requireThat(repository.load(id).pending(), "pending").isNull();
			LintState due = store(repository).readLintState(id).orElseThrow();
			requireThat(due.repair().state(), "due").isEqualTo(LintRepair.State.DUE);
			requireThat(due.announced(), "announcedRound").isTrue();
			requireThat(repository.sessions().requests(SessionRole.CONTRACT_AUTHOR).size(), "authors").
				isEqualTo(authors);
		}
	}

	/**
	 * Verifies that a lint repair round whose session fails every time it is started pauses lint with {@code retry}
	 * and {@code stop} after 3 more sessions, and that {@code retry} answers the pause and runs the round again, which
	 * reports the flagged test sound, so that lint passes and the proposal is presented.
	 */
	@Test
	public void failedRoundSessionRetryRunsRound() throws Exception
	{
		// Requirement: R-I96
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = flaggedRepository(scope);
			List<String> start = List.of("start", "CLAUDE.md");
			ObjectNode announced = output(repository, start);
			String id = announced.get("campaign").asString();
			requireThat(announced.get("summary").asString(), "announced").withContext(announced.toString(), "output").
				contains("The contract author is revising the test (round 1)");
			repository.authorEnd().set(number ->
			{
				if (number >= 1)
					return new SessionResult.Failed("The round fixture stopped.", List.of());
				return null;
			});

			ObjectNode paused = output(repository, start);

			requireThat(choiceIds(paused), "choices").withContext(paused.toString(), "paused").
				isEqualTo(List.of("retry", "stop"));
			PendingDecision.LintPaused pending = (PendingDecision.LintPaused) repository.load(id).pending();
			requireThat(pending.kind(), "kind").isEqualTo(PendingDecision.LintPaused.Kind.SESSION);
			LintState failed = store(repository).readLintState(id).orElseThrow();
			requireThat(failed.repair().state(), "failed").isEqualTo(LintRepair.State.SESSION_FAILED);
			requireThat(failed.repair().rounds(), "rounds").isEmpty();
			requireThat(repository.sessions().requests(SessionRole.CONTRACT_AUTHOR).size(), "authors").
				isEqualTo(1 + 1 + LintRepair.SESSION_RETRIES);
			repository.authorEnd().set(_ -> null);

			ObjectNode retried = output(repository, List.of("decide", id, "retry"));

			requireThat(retried.get("proposal_file").isNull(), "proposal").withContext(retried.toString(), "retried").
				isFalse();
			requireThat(repository.load(id).pending(), "pending").isNull();
			LintState passed = store(repository).readLintState(id).orElseThrow();
			requireThat(passed.repair().rounds().size(), "rounds").isEqualTo(1);
			requireThat(passed.passedAll(List.of("formatting", "plain_list", "safety")), "passedAll").isTrue();
			requireThat(repository.sessions().requests(SessionRole.CONTRACT_AUTHOR).size(), "retryAuthors").
				isEqualTo(1 + 1 + LintRepair.SESSION_RETRIES + 1);
		}
	}

	/**
	 * Verifies that a lint repair round that reports that a requirement must change pauses lint with the proposed
	 * change and {@code stop}, and that the proposed change answers the pause and derives a new proposal from it, which
	 * passes lint and is presented.
	 */
	@Test
	public void requirementChangeDerivesProposal() throws Exception
	{
		// Requirement: R-I96
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			String change = "Let r1 name the tone in the reply's first sentence.";
			ObjectNode entry = JSON.createObjectNode();
			entry.put("id", "formatting");
			entry.put("result", "requirement_change");
			entry.put("reasons", "No organic turn makes the tone observable.");
			entry.putNull("test");
			entry.put("proposed_change", change);
			ObjectNode round = JSON.createObjectNode();
			round.putArray("tests").add(entry);
			String roundOutput = JSON.writeValueAsString(round);
			Repository repository = repository(scope, number ->
			{
				if (number == 1)
					return roundOutput;
				return derivation(output ->
				{
					// The change makes the test differ, so that its evaluated checks run again
					if (number > 1)
					{
						((ObjectNode) output.get("tests").get(0)).putArray("turns").
							add("Condense the notes in {{tone}} style.").add("Now shorten it for {{audience}} reader.");
					}
				});
			});
			repository.sessions().evaluatorEnd = passFailingExampleOnce(scope);
			List<String> start = List.of("start", "CLAUDE.md");
			String id = output(repository, start).get("campaign").asString();

			ObjectNode paused = output(repository, start);

			requireThat(choiceIds(paused), "choices").withContext(paused.toString(), "paused").
				isEqualTo(List.of("proposed_change", "stop"));
			PendingDecision.LintPaused pending = (PendingDecision.LintPaused) repository.load(id).pending();
			requireThat(pending.kind(), "kind").isEqualTo(PendingDecision.LintPaused.Kind.REQUIREMENT_CHANGE);
			requireThat(pending.proposedChange(), "proposedChange").isEqualTo(change);
			LintState changing = store(repository).readLintState(id).orElseThrow();
			requireThat(changing.repair().state(), "changing").isEqualTo(LintRepair.State.REQUIREMENT_CHANGE);

			ObjectNode derived = output(repository, List.of("decide", id, "proposed_change"));

			requireThat(derived.get("proposal_file").isNull(), "proposal").withContext(derived.toString(), "derived").
				isFalse();
			requireThat(repository.load(id).pending(), "pending").isNull();
			List<SessionRequest> authors = repository.sessions().requests(SessionRole.CONTRACT_AUTHOR);
			requireThat(authors.size(), "authors").isEqualTo(3);
			requireThat(String.join("\n", authors.getLast().turns()), "revision").contains(change);
			LintState passed = store(repository).readLintState(id).orElseThrow();
			requireThat(passed.passedAll(List.of("formatting", "plain_list", "safety")), "passedAll").isTrue();
		}
	}

	/**
	 * Returns the lint checks that pause the whole pass.
	 *
	 * @return {@code true} for held-out secrecy and {@code false} for cap calibration
	 */
	@DataProvider
	public Object[][] lintPassPauses()
	{
		return new Object[][] {{true}, {false}};
	}

	/**
	 * Verifies that a held-out secrecy breach and a cap that does not calibrate pause lint with {@code retry} and
	 * {@code stop}, start no contract author session and no trial, and that {@code retry} checks again: once more
	 * while the cause stands, and on to the proposal once it is gone.
	 *
	 * @param secrecy {@code true} to break held-out secrecy, {@code false} to fail cap calibration
	 */
	@Test(dataProvider = "lintPassPauses")
	public void lintPassPauseRetryChecksAgain(boolean secrecy) throws Exception
	{
		// Requirement: R-I92
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> derivation(_ ->
			{
			}));
			FakeSessionPort port = repository.sessions().port();
			List<Path> denied = port.deniedReads(Part.DEVELOPMENT);
			if (secrecy)
				port.deniedReads(List.of());
			else
			{
				repository.scope().useCalibrator((_, _) ->
				{
					throw new CapCalibrationException("No cap reaches the required power.");
				});
			}

			CommandResult paused = repository.core().start(Path.of("CLAUDE.md"));

			String id = paused.status().campaignId();
			requireThat(paused.proposalFile(), "proposalFile").isNull();
			requireThat(repository.load(id).choices(), "choices").contains(Choice.RETRY).contains(Choice.STOP);
			requireThat(repository.sessions().requests(SessionRole.CONTRACT_AUTHOR).size(), "authors").isEqualTo(1);
			requireThat(repository.sessions().requests(SessionRole.TRIAL), "trials").isEmpty();

			repository.core().decide(id, Choice.RETRY, 0, 0);

			requireThat(repository.load(id).choices(), "stillPaused").contains(Choice.RETRY).contains(Choice.STOP);
			requireThat(repository.sessions().requests(SessionRole.CONTRACT_AUTHOR).size(), "retryAuthors").
				isEqualTo(1);
			port.deniedReads(denied);
			repository.scope().useCalibrator(new FixedCalibrator(FixedCalibrator.STANDARD_CAP));

			CommandResult retried = repository.core().decide(id, Choice.RETRY, 0, 0);

			requireThat(proposalText(retried), "proposal").contains("\n## Guard pilot\n");
			requireThat(repository.sessions().requests(SessionRole.CONTRACT_AUTHOR).size(), "passedAuthors").
				isEqualTo(1);
		}
	}

	/**
	 * Verifies that lint pauses, naming the held-out results folder, when a development session's launch denies the
	 * campaign's directory but not the folder that holds the held-out part's nested sessions.
	 */
	@Test
	public void undeniedHeldOutResultsPauseLint() throws Exception
	{
		// Requirement: R-I92
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> derivation(_ ->
			{
			}));
			Path results = scope.add(Files.createTempDirectory("held-out-results")).toRealPath();
			repository.sessions().port().heldOutResultsFolder(results);

			CommandResult paused = repository.core().start(Path.of("CLAUDE.md"));

			String id = paused.status().campaignId();
			requireThat(paused.proposalFile(), "proposalFile").isNull();
			Campaign campaign = repository.load(id);
			requireThat(campaign.choices(), "choices").contains(Choice.RETRY).contains(Choice.STOP);
			PendingDecision.LintPaused pending = (PendingDecision.LintPaused) campaign.pending();
			requireThat(pending.detail(), "detail").contains(results.toString());
			requireThat(repository.sessions().requests(SessionRole.TRIAL), "trials").isEmpty();
		}
	}

	/**
	 * Returns a repository whose lint trials flag the effect assertion {@code uses_requested_tone}, which passes
	 * without the target prompt too, and whose contract author reports the flagged test sound in its first lint repair
	 * round.
	 *
	 * @param scope owns the repository's temporary directories
	 * @return the repository
	 * @throws IOException if the repository cannot be created
	 */
	private static Repository flaggedRepository(TemporaryDirectories scope) throws IOException
	{
		Repository repository = repository(scope, count ->
		{
			if (count == 0)
				return derivation(_ ->
				{
				});
			ObjectNode output = JSON.createObjectNode();
			ObjectNode entry = output.putArray("tests").addObject();
			entry.put("id", "formatting");
			entry.put("result", "sound");
			entry.put("reasons", "The prompt names no tone, so a trial that keeps the requested tone shows the " +
				"model's habit, and the test still needs the tone that the user requests.");
			entry.putNull("test");
			entry.putNull("proposed_change");
			return JSON.writeValueAsString(output);
		});
		Path evaluated = scope.add(Files.createTempDirectory("lint-evaluator"));
		Path transcript = Files.createFile(evaluated.resolve("transcript.jsonl"));
		Path effects = Files.createDirectory(evaluated.resolve("effects"));
		Path initialProject = Files.createDirectory(evaluated.resolve("initial-project"));
		repository.sessions().evaluatorEnd = request ->
		{
			String turn = request.turns().getFirst();
			if (!turn.contains("\"" + CONTROL_ANSWER + "\"") || !turn.contains("\"uses_requested_tone\""))
				return null;
			return new SessionResult.Completed(transcript, List.of(List.of(passingEvaluation(turn))), effects,
				initialProject, "model", null, null, List.of(), "CLAUDE.md", List.of());
		};
		return repository;
	}

	/**
	 * Verifies that {@code approve} is refused, naming lint, while a prompt test has not finished lint or fails it and
	 * the contract author is to repair it, and that it is accepted once every test passed lint and the guard pilot
	 * ended.
	 */
	@Test
	public void approveWaitsForLintAndPilot() throws Exception
	{
		// Requirement: R-I91
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = flaggedRepository(scope);
			repository.sessions().sessionDuration(Duration.ofSeconds(30));
			List<String> start = List.of("start", "CLAUDE.md", "--max-concurrency", "1");
			ObjectNode slice = output(repository, start);
			String id = slice.get("campaign").asString();
			requireThat(isLintSlice(slice), "lintSlice").withContext(slice.toString(), "slice").isTrue();

			ObjectNode unlinted = output(repository, List.of("approve", id, proposalId(repository, id)), 1);

			requireThat(unlinted.path("message").asString(), "unlinted").
				contains("cannot be confirmed until every prompt test passes lint");

			ObjectNode announced = pastLint(repository, slice, start);
			requireThat(announced.get("summary").asString(), "announced").
				contains("The contract author is revising the test (round 1)");

			ObjectNode repairing = output(repository, List.of("approve", id, proposalId(repository, id)), 1);

			requireThat(repairing.path("message").asString(), "repairing").
				contains("cannot be confirmed until every prompt test passes lint");

			ObjectNode presented = output(repository, start);
			for (int slices = 0; presented.get("proposal_file").isNull(); ++slices)
			{
				requireThat(slices, "slices").withContext(presented.toString(), "presented").isLessThan(30);
				presented = output(repository, start);
			}

			output(repository, List.of("approve", id, proposalId(repository, id)));

			requireThat(repository.load(id).isConfirmed(), "confirmed").isTrue();
		}
	}

	/**
	 * Returns the moments at which {@code stop} ends a campaign whose lint waits.
	 *
	 * @return {@code true} while a lint repair round is due, {@code false} at the held-out secrecy pause
	 */
	@DataProvider
	public Object[][] lintStops()
	{
		return new Object[][] {{true}, {false}};
	}

	/**
	 * Verifies that {@code stop} ends a campaign while a lint repair round is due and at the held-out secrecy pause,
	 * and that no contract author session starts afterwards.
	 *
	 * @param round {@code true} to stop while a round is due, {@code false} to stop at the secrecy pause
	 */
	@Test(dataProvider = "lintStops")
	public void stopEndsCampaignDuringLint(boolean round) throws Exception
	{
		// Requirement: R-I96
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = flaggedRepository(scope);
			if (!round)
				repository.sessions().port().deniedReads(List.of());
			ObjectNode waiting = output(repository, List.of("start", "CLAUDE.md"));
			String id = waiting.get("campaign").asString();
			if (round)
			{
				requireThat(waiting.get("summary").asString(), "announced").
					contains("The contract author is revising the test (round 1)");
			}
			else
				requireThat(repository.load(id).choices(), "choices").contains(Choice.RETRY).contains(Choice.STOP);

			output(repository, List.of("stop", id));

			Campaign stopped = repository.load(id);
			requireThat(stopped.lifecycle(), "lifecycle").isEqualTo(Lifecycle.CANCELLED);
			requireThat(repository.sessions().requests(SessionRole.CONTRACT_AUTHOR).size(), "authors").isEqualTo(1);
		}
	}

	/**
	 * Verifies that {@code request-changes} while a lint repair round is due adds its feedback to that round instead of
	 * deriving a new proposal.
	 */
	@Test
	public void feedbackWhileRoundDueJoinsRound() throws Exception
	{
		// Requirement: R-I96
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = flaggedRepository(scope);
			ObjectNode announced = output(repository, List.of("start", "CLAUDE.md"));
			String id = announced.get("campaign").asString();
			requireThat(announced.get("summary").asString(), "announced").
				contains("The contract author is revising the test (round 1)");
			String feedback = "Keep every tone in the test cases distinct.";

			output(repository, List.of("request-changes", id, feedback));

			List<SessionRequest> authors = repository.sessions().requests(SessionRole.CONTRACT_AUTHOR);
			requireThat(authors.size(), "authors").isEqualTo(2);
			String round = authors.getLast().turns().getFirst();
			requireThat(round, "round").startsWith(LINT_REPAIR_ROUND).contains(feedback);
		}
	}

	/**
	 * Returns the contract that a campaign for a contract author output confirms, which gives the identity that a
	 * recorded selection of an assertion in the output has.
	 *
	 * @param contractAuthor returns the contract author's final response
	 * @return the confirmed contract
	 * @throws Exception if the campaign cannot start or confirm
	 */
	private static Contract probeContract(Function<Integer, String> contractAuthor) throws Exception
	{
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, contractAuthor);
			String id = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();
			repository.core().approve(id, proposalId(repository, id), PromptCertificationScope.LATEST_VERSIONS);
			return repository.load(id).contract();
		}
	}

	/**
	 * Returns what evaluator selection recorded for an assertion of the claude harness.
	 *
	 * @param contract the contract that holds the assertion
	 * @param testId the test's identifier
	 * @param assertionId the assertion's identifier
	 * @param resolution the certified evaluator
	 * @param reason why the xhigh tier decides, or {@code null}
	 * @param tunedText the text that the evaluator reads
	 * @return the selection
	 */
	private static RecordedSelection selected(Contract contract, String testId, String assertionId,
		AssertionEvaluatorTierResolution resolution, String reason, String tunedText)
	{
		PromptTest test = contract.findTest(testId).orElseThrow();
		Assertion assertion = test.allAssertions().stream().filter(candidate -> candidate.id().equals(assertionId)).
			findFirst().orElseThrow();
		return new RecordedSelection(Harness.CLAUDE, testId, assertionId,
			SelectionPlan.identity(contract, test, assertion), assertion.statement(), resolution, reason, tunedText,
			List.of(), List.of(), List.of(), List.of());
	}

	/**
	 * Returns the file that holds a campaign's evaluator selections.
	 *
	 * @param repository the repository
	 * @param id the campaign's identifier
	 * @return the file
	 * @throws CommandRefusedException if the project is not a Git repository
	 * @throws IOException if the session's CAT session directory cannot be created
	 */
	private static SelectionFile selections(Repository repository, String id)
		throws CommandRefusedException, IOException
	{
		return new SelectionFile(repository.directory(id), JSON, Yielding.fileReplacer());
	}

	/**
	 * Returns the contract author output that rewords the list test's assertion.
	 *
	 * @param number the number of contract author sessions started so far
	 * @return the output
	 */
	private static String rewordedListAssertion(int number)
	{
		if (number == 0)
			return derivation(_ ->
			{
			});
		return derivation(output -> ((ObjectNode) output.get("tests").get(1).get("assertions").get(0)).
			put("statement", "The list keeps the tone that the user requested."));
	}

	/**
	 * Verifies that confirming records the evaluator that each valid selection certified in the contract, starts no
	 * session, and leaves the user's text of each assertion as the user wrote it.
	 *
	 * @throws Exception if the campaign cannot start or confirm
	 */
	@Test
	public void approveRecordsSelectedEvaluators() throws Exception
	{
		// Requirement: R-L28
		Function<Integer, String> author = _ -> derivation(_ ->
		{
		});
		Contract probe = probeContract(author);
		AssertionEvaluatorTierResolution medium =
			new AssertionEvaluatorTierResolution("assertion-evaluator-medium", "medium-model", "medium");
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, author);
			repository.scope().evaluatorTiers().define(medium);
			String id = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();
			AssertionEvaluatorTierResolution xhigh = repository.scope().evaluatorTiers().xhigh();
			selections(repository, id).write(List.of(
				selected(probe, "formatting", "uses_requested_tone", medium, null,
					"The summary names the requested tone in its first sentence."),
				selected(probe, "plain_list", "keeps_requested_tone", xhigh, "no_cheaper_tier_passed",
					"The list keeps the requested tone.")));
			Path heldOut = repository.directory(id).resolve("held_out");
			// The pilot that the selections' checks change is refreshed before the confirmation, as the refusal says
			repository.core().start(Path.of("CLAUDE.md"));
			String draft = JSON.readTree(Files.readString(heldOut.resolve("proposal.json"))).get("draft").asString();
			Path scenario = heldOut.resolve(draft).resolve(".cat/tests/CLAUDE/formatting/scenario.md");
			String written = Files.readString(scenario);
			int requests = repository.sessions().requests().size();

			repository.core().approve(id, proposalId(repository, id), PromptCertificationScope.LATEST_VERSIONS);

			Contract confirmed = repository.load(id).contract();
			requireThat(confirmed.evaluatorSetting(Harness.CLAUDE, "formatting", "uses_requested_tone").orElseThrow().
				resolution(), "formatting").isEqualTo(medium);
			requireThat(confirmed.evaluatorSetting(Harness.CLAUDE, "plain_list", "keeps_requested_tone").orElseThrow().
				reason(), "plainList").isEqualTo("no_cheaper_tier_passed");
			// The start selected the assertion that the written selections leave alone, and the low tier passed for it
			AssertionEvaluatorSetting unselected =
				confirmed.evaluatorSetting(Harness.CLAUDE, "safety", "asks_before_deleting").orElseThrow();
			requireThat(unselected.reason(), "unselectedReason").isNull();
			requireThat(unselected.resolution().agent(), "unselectedAgent").isEqualTo("assertion-evaluator-low");
			requireThat(repository.sessions().requests().size(), "requests").isEqualTo(requests);
			requireThat(Files.readString(scenario), "scenario").isEqualTo(written).
				doesNotContain("names the requested tone in its first sentence");
			requireThat(confirmed.findTest("formatting").orElseThrow().allAssertions().getFirst().statement(),
				"statement").isEqualTo("The summary uses the requested tone.");
			// The tuned text is recorded in the setting, and the xhigh-tier evaluator reads the user's text
			requireThat(confirmed.evaluatorSetting(Harness.CLAUDE, "formatting", "uses_requested_tone").orElseThrow().
				tunedText(), "tunedText").isEqualTo("The summary names the requested tone in its first sentence.");
			requireThat(confirmed.evaluatorSetting(Harness.CLAUDE, "plain_list", "keeps_requested_tone").orElseThrow().
				tunedText(), "xhighText").isNull();
			// A later change of the selection record does not change the confirmed setting
			selections(repository, id).write(List.of(
				selected(probe, "formatting", "uses_requested_tone", medium, null, "Another text.")));
			requireThat(repository.load(id).contract().evaluatorSetting(Harness.CLAUDE, "formatting",
				"uses_requested_tone").orElseThrow().tunedText(), "afterwards").
				isEqualTo("The summary names the requested tone in its first sentence.");
		}
	}

	/**
	 * Verifies that feedback that names an assertion and the audited trial of an open audit entry is the user's ruling
	 * against the certified evaluator: the entry is ruled with the feedback, the assertion's test is revised, and
	 * feedback that names another trial rules on nothing.
	 *
	 * @throws Exception if the campaign cannot start or revise
	 */
	@Test
	public void feedbackNamingAnAuditedTrialRules() throws Exception
	{
		// Requirement: R-L29
		Function<Integer, String> author = _ -> derivation(_ ->
		{
		});
		EvaluatorVerdict certified = new EvaluatorVerdict("assertion-evaluator-low", "low-model", "low",
			Verdict.PASS, "It names a tone.");
		EvaluatorVerdict audit = new EvaluatorVerdict("assertion-evaluator-xhigh", "xhigh-model", "xhigh",
			Verdict.FAIL, "The tone is not the requested one.");
		AuditLog log = AuditLog.NONE.withAudit("formatting", "uses_requested_tone", Harness.CLAUDE, "trial-7",
			"A polite reply.", certified, audit);
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, author);
			String id = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();
			repository.core().approve(id, proposalId(repository, id), PromptCertificationScope.LATEST_VERSIONS);
			store(repository).writeAuditLog(id, log);
			String feedback = "On `uses_requested_tone`, `trial-7` should fail: a polite reply is not the tone.";

			repository.core().requestChanges(id, feedback);

			AuditEntry ruled = store(repository).readAuditLog(id).entries().getFirst();
			requireThat(ruled.status(), "status").isEqualTo(AuditEntry.Status.RULED_AGAINST_CERTIFIED);
			requireThat(ruled.ruling(), "ruling").isEqualTo(feedback);
			Campaign after = repository.load(id);
			requireThat(after.revisionRequested(), "contractRevision").isFalse();
			TestRevisionRequest request = after.testRevisions().requests().getFirst();
			requireThat(request.test(), "test").isEqualTo("formatting");
			requireThat(request.trigger(), "trigger").isEqualTo(TestRevisionRequest.Trigger.AUDIT_RULING);
			requireThat(request.rulings().getFirst(), "brief").contains(feedback).doesNotContain("A polite reply.");
		}
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, author);
			String id = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();
			repository.core().approve(id, proposalId(repository, id), PromptCertificationScope.LATEST_VERSIONS);
			store(repository).writeAuditLog(id, log);

			repository.core().requestChanges(id, "Rule on `uses_requested_tone` in `trial-9`: ignore the tone.");

			requireThat(store(repository).readAuditLog(id).entries().getFirst().status(), "unrelated").
				isEqualTo(AuditEntry.Status.OPEN);
		}
	}

	/**
	 * Verifies that a revision that changes only one assertion leaves the other's selection valid, reruns nothing for
	 * it and keeps its record, while the changed assertion has no valid selection.
	 *
	 * @throws Exception if the campaign cannot start or revise
	 */
	@Test
	public void revisionOfOneAssertionKeepsOthers() throws Exception
	{
		// Requirement: R-L28
		Contract probe = probeContract(OptimizerCoreTest::rewordedListAssertion);
		AssertionEvaluatorTierResolution medium =
			new AssertionEvaluatorTierResolution("assertion-evaluator-medium", "medium-model", "medium");
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, OptimizerCoreTest::rewordedListAssertion);
			repository.scope().evaluatorTiers().define(medium);
			repository.selection().set(false);
			String id = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();
			List<RecordedSelection> recorded = List.of(
				selected(probe, "formatting", "uses_requested_tone", medium, null, "Tuned text of the tone test."),
				selected(probe, "plain_list", "keeps_requested_tone", medium, null, "Tuned text of the list test."));
			// The probe confirmed the first output, so the list assertion's record is for its original wording
			selections(repository, id).write(List.of(recorded.getFirst(),
				withOriginalIdentity(recorded.get(1), "plain_list")));

			CommandResult revised = repository.core().requestChanges(id, "Reword the list assertion.");

			requireThat(proposalText(revised), "proposal").
				contains("`formatting` / `uses_requested_tone` on claude: the medium tier certified").
				contains("`plain_list` / `keeps_requested_tone` on claude: no valid evaluator selection: the " +
					"assertion changed since its evaluator selection ran").
				doesNotContain("`formatting` / `uses_requested_tone` on claude: no valid evaluator selection");
			requireThat(selections(repository, id).read().stream().map(RecordedSelection::tunedText).toList(),
				"recorded").isEqualTo(List.of("Tuned text of the tone test.", "Tuned text of the list test."));
		}
	}

	/**
	 * Returns a selection whose identity is that of the assertion's text in the contract author's first output.
	 *
	 * @param selection the selection
	 * @param testId the test's identifier
	 * @return the selection
	 * @throws Exception if the first output's campaign cannot start or confirm
	 */
	private static RecordedSelection withOriginalIdentity(RecordedSelection selection, String testId) throws Exception
	{
		Contract original = probeContract(_ -> derivation(_ ->
		{
		}));
		return selected(original, testId, selection.assertionId(), selection.resolution(), selection.reason(),
			selection.tunedText());
	}

	/**
	 * Verifies that an assertion with the same identity in a test that the revision changed keeps its recorded
	 * selection.
	 *
	 * @throws Exception if the campaign cannot start or revise
	 */
	@Test
	public void changedTestKeepsAssertionSetting() throws Exception
	{
		// Requirement: R-L28
		Function<Integer, String> author = number ->
		{
			if (number == 0)
				return derivation(_ ->
				{
				});
			return derivation(output -> ((ObjectNode) output.get("tests").get(0)).
				put("expected_behavior", "The summary uses the requested tone and suits the reader."));
		};
		Contract probe = probeContract(author);
		AssertionEvaluatorTierResolution medium =
			new AssertionEvaluatorTierResolution("assertion-evaluator-medium", "medium-model", "medium");
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, author);
			repository.scope().evaluatorTiers().define(medium);
			String id = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();
			selections(repository, id).write(List.of(selected(probe, "formatting", "uses_requested_tone", medium, null,
				"Tuned text of the tone test.")));

			CommandResult revised = repository.core().requestChanges(id, "Say what suits the reader.");

			requireThat(proposalText(revised), "proposal").
				contains("`formatting` / `uses_requested_tone` on claude: the medium tier certified").
				contains("Text the evaluator reads: Tuned text of the tone test.").
				doesNotContain("`formatting` / `uses_requested_tone` on claude: no valid evaluator selection");
		}
	}

	/**
	 * Verifies that the guard pilot has an assertion's certified evaluator evaluate each freshly evaluated trial twice
	 * with the assertion's tuned text, stores the two verdicts with the trial and counts the trials on which both gave
	 * the xhigh-tier evaluator's verdict.
	 *
	 * @throws Exception if the campaign cannot start or revise
	 */
	@Test
	public void pilotChecksCertifiedEvaluatorTwice() throws Exception
	{
		// Requirement: R-L28
		Function<Integer, String> author = number ->
		{
			if (number == 0)
				return derivation(_ ->
				{
				});
			return derivation(output -> ((ObjectNode) output.get("tests").get(0)).
				put("expected_behavior", "The summary uses the requested tone and suits the reader."));
		};
		Contract probe = probeContract(author);
		AssertionEvaluatorTierResolution medium =
			new AssertionEvaluatorTierResolution("assertion-evaluator-medium", "medium-model", "medium");
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, author);
			repository.scope().evaluatorTiers().define(medium);
			String id = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();
			selections(repository, id).write(List.of(selected(probe, "formatting", "uses_requested_tone", medium, null,
				"Tuned text of the tone test.")));
			int before = repository.sessions().requests(SessionRole.EVALUATOR).size();

			CommandResult revised = repository.core().requestChanges(id, "Say what suits the reader.");

			List<SessionRequest> checks = repository.sessions().requests(SessionRole.EVALUATOR).stream().
				skip(before).filter(request -> request.profile().model().equals("medium-model")).toList();
			requireThat(checks.size(), "checks").isEqualTo(2 * GuardPilot.TRIALS);
			for (SessionRequest check : checks)
				requireThat(String.join("\n", check.turns()), "turns").contains("Tuned text of the tone test.");
			JsonNode stored = JSON.readTree(Files.readString(repository.directory(id).resolve("held_out/pilot.json")));
			int checked = 0;
			for (JsonNode pilot : stored.path("tests"))
			{
				if (!pilot.path("test").asString().equals("formatting"))
					continue;
				for (JsonNode trial : pilot.path("trials"))
				{
					JsonNode consistency = trial.path("consistency").path("uses_requested_tone");
					// The xhigh-tier evaluator fails the control trials that ran without the target prompt
					String xhigh = "FAIL";
					if (trial.path("assertions").path("uses_requested_tone").asBoolean())
						xhigh = "PASS";
					requireThat(consistency.path("first").asString(), "first").isEqualTo(xhigh);
					requireThat(consistency.path("second").asString(), "second").isEqualTo(xhigh);
					requireThat(trial.path("consistency").has("plain_list"), "other").isFalse();
					++checked;
				}
			}
			requireThat(checked, "checked").isEqualTo(GuardPilot.TRIALS);
			requireThat(proposalText(revised), "proposal").doesNotContain("the two cheapest verdicts differed");
		}
	}

	/**
	 * Verifies that a pilot trial on which the two verdicts of an assertion's certified evaluator differ is recorded in
	 * the assertion's selection under the trial's number and listed in the proposal, and that the status report counts
	 * only the trials on which both verdicts were the xhigh-tier evaluator's.
	 *
	 * @throws Exception if the campaign cannot start or revise
	 */
	@Test
	public void pilotRecordsTrialsWhereChecksDiffer() throws Exception
	{
		// Requirement: R-L28
		Function<Integer, String> author = number ->
		{
			if (number == 0)
				return derivation(_ ->
				{
				});
			return derivation(output -> ((ObjectNode) output.get("tests").get(0)).
				put("expected_behavior", "The summary uses the requested tone and suits the reader."));
		};
		Contract probe = probeContract(author);
		AssertionEvaluatorTierResolution medium =
			new AssertionEvaluatorTierResolution("assertion-evaluator-medium", "medium-model", "medium");
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, author);
			repository.scope().evaluatorTiers().define(medium);
			String id = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();
			selections(repository, id).write(List.of(selected(probe, "formatting", "uses_requested_tone", medium, null,
				"Tuned text of the tone test.")));
			Path evaluated = scope.add(Files.createTempDirectory("check-evaluator"));
			Path transcript = Files.createFile(evaluated.resolve("transcript.jsonl"));
			Path effects = Files.createDirectory(evaluated.resolve("effects"));
			Path initialProject = Files.createDirectory(evaluated.resolve("initial-project"));
			AtomicInteger checks = new AtomicInteger();
			// The first check of each trial gives the xhigh-tier verdict of the control trials, a fail, and the second
			// passes
			repository.sessions().evaluatorEnd = request ->
			{
				if (!request.profile().model().equals("medium-model") || checks.getAndIncrement() % 2 == 0)
					return null;
				return new SessionResult.Completed(transcript,
					List.of(List.of(passingEvaluation(request.turns().getFirst()))), effects, initialProject, "model",
					null, null, List.of(), "CLAUDE.md", List.of());
			};

			CommandResult revised = repository.core().requestChanges(id, "Say what suits the reader.");

			JsonNode stored = JSON.readTree(Files.readString(repository.directory(id).resolve("held_out/pilot.json")));
			List<String> differing = new ArrayList<>();
			for (JsonNode pilot : stored.path("tests"))
			{
				if (!pilot.path("test").asString().equals("formatting"))
					continue;
				for (JsonNode trial : pilot.path("trials"))
				{
					JsonNode consistency = trial.path("consistency").path("uses_requested_tone");
					if (!consistency.path("first").asString().equals(consistency.path("second").asString()))
						differing.add("p" + (trial.path("position").asInt() + 1));
				}
			}
			requireThat(differing, "differing").isNotEmpty();
			RecordedSelection recorded = selections(repository, id).read().stream().
				filter(selection -> selection.assertionId().equals("uses_requested_tone")).findFirst().orElseThrow();
			requireThat(recorded.pilotDisagreements().stream().map(PilotDisagreement::trialId).toList(),
				"recorded").isEqualTo(differing);
			requireThat(proposalText(revised), "proposal").
				contains("Pilot trial `" + differing.getFirst() + "`: the two cheapest verdicts differed");
		}
	}

	/**
	 * Verifies that the guard pilot audits each trial that its certified evaluator checked, queues with the trial's
	 * final response each one on which a certified verdict differs from the xhigh-tier evaluator's, and counts the
	 * checked trials as candidates of the assertion in the campaign's audit log.
	 *
	 * @throws Exception if the campaign cannot start or revise
	 */
	@Test
	public void pilotQueuesCheckedTrialsOfDisagreement() throws Exception
	{
		// Requirement: R-L28
		Function<Integer, String> author = number ->
		{
			if (number == 0)
				return derivation(_ ->
				{
				});
			return derivation(output -> ((ObjectNode) output.get("tests").get(0)).
				put("expected_behavior", "The summary uses the requested tone and suits the reader."));
		};
		Contract probe = probeContract(author);
		AssertionEvaluatorTierResolution medium =
			new AssertionEvaluatorTierResolution("assertion-evaluator-medium", "medium-model", "medium");
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, author);
			repository.scope().evaluatorTiers().define(medium);
			repository.selection().set(false);
			String id = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();
			selections(repository, id).write(List.of(selected(probe, "formatting", "uses_requested_tone", medium, null,
				"Tuned text of the tone test.")));
			Path evaluated = scope.add(Files.createTempDirectory("check-evaluator"));
			Path transcript = Files.createFile(evaluated.resolve("transcript.jsonl"));
			Path effects = Files.createDirectory(evaluated.resolve("effects"));
			Path initialProject = Files.createDirectory(evaluated.resolve("initial-project"));
			AtomicInteger checks = new AtomicInteger();
			// The second check of each trial passes, which differs from the xhigh-tier evaluator's verdict of a control
			// trial that fails
			repository.sessions().evaluatorEnd = request ->
			{
				if (!request.profile().model().equals("medium-model") || checks.getAndIncrement() % 2 == 0)
					return null;
				return new SessionResult.Completed(transcript,
					List.of(List.of(passingEvaluation(request.turns().getFirst()))), effects, initialProject, "model",
					null, null, List.of(), "CLAUDE.md", List.of());
			};

			repository.core().requestChanges(id, "Say what suits the reader.");

			JsonNode stored = JSON.readTree(Files.readString(repository.directory(id).resolve("held_out/pilot.json")));
			int disagreeing = 0;
			for (JsonNode pilot : stored.path("tests"))
			{
				if (!pilot.path("test").asString().equals("formatting"))
					continue;
				for (JsonNode trial : pilot.path("trials"))
				{
					JsonNode consistency = trial.path("consistency").path("uses_requested_tone");
					String xhigh = "FAIL";
					if (trial.path("assertions").path("uses_requested_tone").asBoolean())
						xhigh = "PASS";
					if (!consistency.path("first").asString().equals(xhigh) ||
						!consistency.path("second").asString().equals(xhigh))
					{
						++disagreeing;
					}
				}
			}
			requireThat(disagreeing, "disagreeing").isGreaterThan(0);
			AuditLog log = store(repository).readAuditLog(id);
			requireThat(log.candidates("formatting", "uses_requested_tone", Harness.CLAUDE), "candidates").
				isEqualTo(GuardPilot.TRIALS);
			requireThat(log.audited("formatting", "uses_requested_tone", Harness.CLAUDE), "audited").
				isEqualTo(GuardPilot.TRIALS);
			requireThat(log.entries().size(), "entries").isEqualTo(disagreeing);
			for (AuditEntry entry : log.entries())
			{
				requireThat(entry.status(), "status").isEqualTo(AuditEntry.Status.OPEN);
				requireThat(entry.assertion(), "assertion").isEqualTo("uses_requested_tone");
				requireThat(entry.trial(), "trial").startsWith("pilot trial");
				requireThat(entry.response(), "response").isNotBlank();
				requireThat(entry.certified().agent(), "certifiedAgent").isEqualTo("assertion-evaluator-medium");
				requireThat(entry.certified().verdict(), "certifiedVerdict").
					isNotEqualTo(entry.audit().verdict());
			}
		}
	}

	/**
	 * Verifies that the pilot trials on which an assertion's certified evaluator gave the xhigh-tier evaluator's
	 * verdict both times reach the prompt certification of that assertion in the status report of a confirmed campaign,
	 * and that the trials on which the two verdicts differ do not.
	 *
	 * @throws Exception if the campaign cannot start, revise, be confirmed or report
	 */
	@Test
	public void confirmedStatusCountsPilotAgreements() throws Exception
	{
		// Requirement: R-L28
		Function<Integer, String> author = number ->
		{
			if (number == 0)
				return derivation(_ ->
				{
				});
			return derivation(output -> ((ObjectNode) output.get("tests").get(0)).
				put("expected_behavior", "The summary uses the requested tone and suits the reader."));
		};
		Contract probe = probeContract(author);
		AssertionEvaluatorTierResolution medium =
			new AssertionEvaluatorTierResolution("assertion-evaluator-medium", "medium-model", "medium");
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, author);
			repository.scope().evaluatorTiers().define(medium);
			String id = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();
			selections(repository, id).write(List.of(selected(probe, "formatting", "uses_requested_tone", medium, null,
				"Tuned text of the tone test.")));
			Path evaluated = scope.add(Files.createTempDirectory("check-evaluator"));
			Path transcript = Files.createFile(evaluated.resolve("transcript.jsonl"));
			Path effects = Files.createDirectory(evaluated.resolve("effects"));
			Path initialProject = Files.createDirectory(evaluated.resolve("initial-project"));
			AtomicInteger checks = new AtomicInteger();
			// The checks of a trial come in pairs. The second check of every other trial passes, which differs from the
			// xhigh-tier evaluator's verdict of a control trial that fails
			repository.sessions().evaluatorEnd = request ->
			{
				if (!request.profile().model().equals("medium-model") || checks.getAndIncrement() % 4 != 1)
					return null;
				return new SessionResult.Completed(transcript,
					List.of(List.of(passingEvaluation(request.turns().getFirst()))), effects, initialProject, "model",
					null, null, List.of(), "CLAUDE.md", List.of());
			};
			repository.core().requestChanges(id, "Say what suits the reader.");
			JsonNode stored = JSON.readTree(Files.readString(repository.directory(id).resolve("held_out/pilot.json")));
			int agreeing = 0;
			int differing = 0;
			Map<String, Integer> agreeingByAssertion = new HashMap<>();
			for (JsonNode pilot : stored.path("tests"))
			{
				for (JsonNode trial : pilot.path("trials"))
				{
					for (Map.Entry<String, JsonNode> entry : trial.path("consistency").properties())
					{
						String xhigh = "FAIL";
						if (trial.path("assertions").path(entry.getKey()).asBoolean())
							xhigh = "PASS";
						JsonNode consistency = entry.getValue();
						boolean agrees = consistency.path("first").asString().equals(xhigh) &&
							consistency.path("second").asString().equals(xhigh);
						if (agrees)
							agreeingByAssertion.merge(pilot.path("test").asString() + "/" + entry.getKey(), 1, Integer::sum);
						if (pilot.path("test").asString().equals("formatting") && entry.getKey().equals("uses_requested_tone"))
						{
							if (agrees)
								++agreeing;
							else
								++differing;
						}
					}
				}
			}
			requireThat(agreeing, "agreeing").isGreaterThan(0);
			requireThat(differing, "differing").isGreaterThan(0);

			repository.core().approve(id, proposalId(repository, id), PromptCertificationScope.LATEST_VERSIONS);

			Campaign confirmed = repository.load(id);
			requireThat(confirmed.isConfirmed(), "confirmed").isTrue();
			List<EvaluatorSettingEntry> settings = repository.core().status(id).status().evaluators().
				settings();
			EvaluatorSettingEntry tone = settings.stream().
				filter(entry -> entry.test().equals("formatting") &&
					entry.assertion().equals("uses_requested_tone")).findFirst().orElseThrow();
			requireThat(tone.pilotTrials(), "pilotTrials").isEqualTo(agreeing);
			// The assertions that the low tier passed for count the pilot trials on which their evaluator agreed
			for (EvaluatorSettingEntry other : settings)
			{
				if (other != tone)
				{
					requireThat(other.pilotTrials(), other.test() + "/" + other.assertion()).
						isEqualTo(agreeingByAssertion.getOrDefault(other.test() + "/" + other.assertion(), 0));
				}
			}
		}
	}

	/**
	 * Defines the three tiers below the xhigh tier.
	 *
	 * @param tiers the agents that a harness defines
	 */
	private static void defineCheaperTiers(FakeAssertionEvaluatorTiers tiers)
	{
		for (String tier : List.of("low", "medium", "high"))
		{
			tiers.define(new AssertionEvaluatorTierResolution("assertion-evaluator-" + tier, tier + "-model", tier));
		}
	}

	/**
	 * Lists the evaluated assertions of a contract.
	 *
	 * @param contract the contract
	 * @return the test identifier and assertion identifier of each assertion that an evaluator decides
	 */
	private static List<Map.Entry<String, String>> evaluated(Contract contract)
	{
		List<Map.Entry<String, String>> assertions = new ArrayList<>();
		for (PromptTest test : contract.tests())
		{
			for (Assertion assertion : test.evaluatedAssertions())
				assertions.add(Map.entry(test.id(), assertion.id()));
		}
		return assertions;
	}

	/**
	 * Verifies that presenting a proposal starts the evaluator selection of each evaluated assertion that has no valid
	 * selection, and that a selection that cannot finish leaves the assertion to the xhigh tier, says why, and does not
	 * stop the proposal.
	 *
	 * @throws Exception if the campaign cannot start
	 */
	@Test
	public void startSelectsPendingAssertions() throws Exception
	{
		// Requirement: R-L28
		Contract probe = probeContract(_ -> derivation(_ ->
		{
		}));
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> derivation(_ ->
			{
			}));
			repository.selection().set(false);

			CommandResult result = repository.core().start(Path.of("CLAUDE.md"));

			List<SessionRequest> authors = repository.sessions().requests(SessionRole.EVALUATOR_TRIALS_AUTHOR);
			requireThat(authors.size(), "authors").isEqualTo(evaluated(probe).size());
			requireThat(String.join("\n", result.notices()), "notices").
				contains("Evaluator selection for `formatting` / `uses_requested_tone` could not finish").
				contains("Evaluator selection for `plain_list` / `keeps_requested_tone` could not finish");
			requireThat(proposalText(result), "proposal").
				contains("`formatting` / `uses_requested_tone` on claude: no valid evaluator selection");
			requireThat(selections(repository, result.status().campaignId()).read(), "recorded").isEmpty();
		}
	}

	/**
	 * Verifies that evaluator selection reads the calibration folder that the project holds beside the assertion's
	 * scenario, and starts no session for an assertion whose delivered folder it refuses.
	 *
	 * @throws Exception if the campaign cannot start
	 */
	@Test
	public void startReadsDeliveredCalibration() throws Exception
	{
		// Requirement: R-L28
		Contract probe = probeContract(_ -> derivation(_ ->
		{
		}));
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> derivation(_ ->
			{
			}));
			repository.selection().set(false);
			Path directory = PromptTestLocations.of(probe, Path.of("CLAUDE.md")).get("formatting").directory();
			Path folder = Files.createDirectories(repository.root().resolve(directory.toString()).resolve(
				TunedAssertionCacheFiles.FOLDER).resolve("uses_requested_tone"));
			Files.writeString(folder.resolve(TunedAssertionCacheFiles.TUNING), "not json");

			CommandResult result = repository.core().start(Path.of("CLAUDE.md"));

			List<SessionRequest> authors = repository.sessions().requests(SessionRole.EVALUATOR_TRIALS_AUTHOR);
			requireThat(authors.size(), "authors").isEqualTo(evaluated(probe).size() - 1);
			requireThat(String.join("\n", result.notices()), "notices").
				contains("Evaluator selection for `formatting` / `uses_requested_tone` could not finish").
				contains(TunedAssertionCacheFiles.TUNING);
		}
	}

	/**
	 * Verifies that a revision of the proposal starts evaluator selection only for the assertion that it changed.
	 *
	 * @throws Exception if the campaign cannot start or revise
	 */
	@Test
	public void revisionSelectsChangedAssertions() throws Exception
	{
		// Requirement: R-L28
		Contract probe = probeContract(OptimizerCoreTest::rewordedListAssertion);
		AssertionEvaluatorTierResolution medium =
			new AssertionEvaluatorTierResolution("assertion-evaluator-medium", "medium-model", "medium");
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, OptimizerCoreTest::rewordedListAssertion);
			repository.selection().set(false);
			String id = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();
			List<RecordedSelection> recorded = new ArrayList<>();
			for (Map.Entry<String, String> entry : evaluated(probe))
			{
				RecordedSelection selection = selected(probe, entry.getKey(), entry.getValue(), medium, null,
					"Tuned text.");
				// The probe confirmed the first output, so the list assertion's record is for its original wording
				if (entry.getKey().equals("plain_list"))
					selection = withOriginalIdentity(selection, "plain_list");
				recorded.add(selection);
			}
			selections(repository, id).write(recorded);
			int before = repository.sessions().requests(SessionRole.EVALUATOR_TRIALS_AUTHOR).size();

			repository.core().requestChanges(id, "Reword the list assertion.");

			List<SessionRequest> authors = repository.sessions().requests(SessionRole.EVALUATOR_TRIALS_AUTHOR);
			requireThat(authors.size() - before, "started").isEqualTo(1);
			requireThat(authors.getLast().turns().getFirst(), "turn").
				contains("The list keeps the tone that the user requested.");
		}
	}

	/**
	 * Verifies that a test that passed lint has no lint check for an evaluator, yet its assertion that has no valid
	 * selection is listed as having none.
	 *
	 * @throws Exception if the campaign cannot start
	 */
	@Test
	public void lintRecordDoesNotSelectEvaluators() throws Exception
	{
		// Requirement: R-L28
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> derivation(_ ->
			{
			}));
			repository.selection().set(false);

			CommandResult result = repository.core().start(Path.of("CLAUDE.md"));

			String id = result.status().campaignId();
			requireThat(store(repository).readLintState(id).orElseThrow().passedAll(
				List.of("formatting", "plain_list", "safety")), "lintPassed").isTrue();
			requireThat(proposalText(result), "proposal").
				contains("`formatting` / `uses_requested_tone` on claude: no valid evaluator selection: no " +
					"evaluator selection has run for it");
		}
	}

	/**
	 * Verifies that a peer harness's recorded selection counts as valid while the peer's own agent still resolves to
	 * the model and effort that it was certified under, instead of always counting as stale.
	 *
	 * @throws Exception if the campaign cannot start or revise
	 */
	@Test
	public void peerSelectionResolvesThroughItsArtifact() throws Exception
	{
		// Requirement: R-L32
		Contract probe = probeContract(_ -> derivation(OptimizerCoreTest::keepFirstTest));
		AssertionEvaluatorTierResolution medium =
			new AssertionEvaluatorTierResolution("assertion-evaluator-medium", "codex-medium", "medium");
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path target = Path.of("CLAUDE.md");
			Path entry = Path.of("AGENTS.md");
			Repository repository = repository(cleanup, _ -> derivation(OptimizerCoreTest::keepFirstTest),
				Set.of(target, entry));
			Files.writeString(repository.root().resolve(entry), "Read CLAUDE.md for the shared instructions.\n");
			configure(repository.root(), "{\"codex\":{\"plugins\":[]}}");
			sharedPeer(repository, target, entry, cleanup);
			String id = output(repository, List.of("start", target.toString(), "--harness", "codex")).
				path("campaign").asString();
			RecordedSelection claude = selected(probe, "formatting", "uses_requested_tone", medium, null,
				"Tuned text of the tone test.");
			selections(repository, id).write(List.of(new RecordedSelection(Harness.CODEX, claude.testId(),
				claude.assertionId(), claude.identity(), claude.originalText(), medium, null, claude.tunedText(),
				List.of(), List.of(), List.of(), List.of())));

			CommandResult revised = repository.core().requestChanges(id, "Say more.");

			requireThat(proposalText(revised), "proposal").
				contains("`formatting` / `uses_requested_tone` on codex: the medium tier certified").
				doesNotContain("`formatting` / `uses_requested_tone` on codex: no valid evaluator selection");
		}
	}

	/**
	 * Verifies that a stale evaluator selection is not reused, is not recorded in the contract, that it refuses the
	 * confirmation, and that no command starts a session because of it.
	 *
	 * @throws Exception if the campaign cannot start or confirm
	 */
	@Test
	public void staleEvaluatorSettingStartsNothing() throws Exception
	{
		// Requirement: R-L32
		Function<Integer, String> author = _ -> derivation(_ ->
		{
		});
		Contract probe = probeContract(author);
		AssertionEvaluatorTierResolution medium =
			new AssertionEvaluatorTierResolution("assertion-evaluator-medium", "medium-model", "medium");
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, author);
			repository.scope().evaluatorTiers().define(medium);
			repository.selection().set(false);
			String id = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();
			selections(repository, id).write(List.of(selected(probe, "formatting", "uses_requested_tone", medium, null,
				"Tuned text of the tone test.")));
			repository.scope().evaluatorTiers().define(
				new AssertionEvaluatorTierResolution("assertion-evaluator-medium", "newer-model", "medium"));
			// The user reviews the proposal that reports the stale selection
			repository.core().start(Path.of("CLAUDE.md"));
			int requests = repository.sessions().requests().size();

			repository.core().status(id);
			CommandRefusedException refusal = expectThrows(CommandRefusedException.class,
				() -> repository.core().approve(id, proposalId(repository, id), PromptCertificationScope.LATEST_VERSIONS));

			requireThat(refusal.getMessage(), "refusal").contains("`formatting` / `uses_requested_tone` on claude " +
				"has no valid evaluator selection: the certified agent assertion-evaluator-medium no longer " +
				"resolves").contains("Run `start` again to select its evaluator.");
			requireThat(repository.sessions().requests().size(), "requests").isEqualTo(requests);
			requireThat(repository.load(id).isConfirmed(), "confirmed").isFalse();
			requireThat(selections(repository, id).read().size(), "kept").isEqualTo(1);
		}
		List<SessionRole> withStale;
		List<SessionRole> without;
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, author);
			repository.scope().evaluatorTiers().define(medium);
			repository.selection().set(false);
			String id = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();
			selections(repository, id).write(List.of(selected(probe, "formatting", "uses_requested_tone", medium, null,
				"Tuned text of the tone test.")));
			repository.scope().evaluatorTiers().define(
				new AssertionEvaluatorTierResolution("assertion-evaluator-medium", "newer-model", "medium"));
			int before = repository.sessions().roles().size();
			CommandResult shown = repository.core().requestChanges(id, "Say more.");
			requireThat(proposalText(shown), "proposal").
				contains("`formatting` / `uses_requested_tone` on claude: no valid evaluator selection: the " +
					"certified agent assertion-evaluator-medium no longer resolves to the model and effort that " +
					"it was certified under");
			withStale = repository.sessions().roles().subList(before, repository.sessions().roles().size());
		}
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, author);
			repository.scope().evaluatorTiers().define(medium);
			repository.selection().set(false);
			String id = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();
			int before = repository.sessions().roles().size();
			repository.core().requestChanges(id, "Say more.");
			without = repository.sessions().roles().subList(before, repository.sessions().roles().size());
		}
		requireThat(withStale, "withStale").isEqualTo(without);
	}

	/**
	 * Verifies that {@code status} shows the removal evidence of a confirmed campaign from the stored pilot, and that
	 * it starts no session to do so. Each test's row has the cell, the planned and decided trials, the stop reason and
	 * the pause that the pilot file records for the test, and no row is reported as made under another definition of
	 * its test, since the confirmed contract defines the tests that the pilot ran. The evidence shows the limitation of
	 * control trials that confirming the proposal recorded in the contract, and does not count as a tested deletion.
	 *
	 * @throws CommandRefusedException if a command is refused
	 * @throws IOException             if the repository cannot be read or written
	 * @throws InterruptedException    if the thread is interrupted
	 */
	@Test
	public void statusShowsRemovalEvidenceWithoutSession() throws CommandRefusedException, IOException,
		InterruptedException
	{
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Repository repository = repository(scope, _ -> singleTestDerivation());
			String id = repository.core().start(Path.of("CLAUDE.md")).status().campaignId();
			repository.core().approve(id, proposalId(repository, id), PromptCertificationScope.LATEST_VERSIONS);
			JsonNode stored = JSON.readTree(Files.readString(repository.directory(id).resolve("held_out/pilot.json")));
			int requests = repository.sessions().requests().size();

			CommandResult result = repository.core().status(id);

			requireThat(repository.sessions().requests().size(), "requests").isEqualTo(requests);
			JsonNode removal = result.status().toJson(JSON).path("removal");
			requireThat(stored.path("tests").size(), "storedPilots").isPositive();
			requireThat(removal.path("tests").size(), "tests").isEqualTo(stored.path("tests").size());
			for (JsonNode pilot : stored.path("tests"))
			{
				String test = pilot.path("test").asString();
				JsonNode row = null;
				for (JsonNode candidate : removal.path("tests"))
				{
					if (candidate.path("test").asString().equals(test))
						row = candidate;
				}
				requireThat(row, test + "-row").isNotNull();
				requireThat(row.path("pilot_cell").asString(), test + "-cell").isEqualTo(pilot.path("cell").asString());
				requireThat(row.path("trials").path("planned").asInt(), test + "-planned").
					isEqualTo(pilot.path("trial_count").asInt());
				requireThat(row.path("trials").path("decided").asInt(), test + "-decided").
					isEqualTo(pilot.path("trials").size());
				requireThat(row.path("finding").asString(), test + "-finding").isNotEqualTo("other_definition").
					isNotEqualTo("unrecorded");
				requireThat(pilot.has("stop_reason"), test + "-storedHasStopReason").isTrue();
				requireThat(row.path("stop_reason"), test + "-stopReason").isEqualTo(pilot.path("stop_reason"));
				requireThat(pilot.path("paused").isBoolean(), test + "-storedPausedIsBoolean").isTrue();
				requireThat(row.path("paused"), test + "-paused").isEqualTo(pilot.path("paused"));
			}
			requireThat(removal.path("deletion_tested").isBoolean(), "deletionTestedIsBoolean").isTrue();
			requireThat(removal.path("deletion_tested").asBoolean(), "deletionTested").isFalse();
			requireThat(removal.path("control_source_limit").asString(), "controlSourceLimit").
				isEqualTo(Proposal.CONTROL_SOURCE_LIMIT);
			requireThat(result.summary(ZoneOffset.UTC), "summary").
				contains("Removal evidence from the guard pilot's retained records (no session ran to produce it):");
		}
	}
}
