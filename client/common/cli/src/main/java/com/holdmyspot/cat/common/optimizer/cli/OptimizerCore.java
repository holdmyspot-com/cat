package com.holdmyspot.cat.common.optimizer.cli;

import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.optimizer.execution.SliceReports;
import com.holdmyspot.cat.common.optimizer.report.Continuation;
import com.holdmyspot.cat.common.optimizer.report.ReportStatus;
import com.holdmyspot.cat.common.optimizer.report.Status;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import tools.jackson.databind.node.ObjectNode;

import com.holdmyspot.cat.common.BoundedInput;
import com.holdmyspot.cat.common.ExecutableFiles;
import com.holdmyspot.cat.common.PluginInfo;
import com.holdmyspot.cat.common.Pause;
import com.holdmyspot.cat.common.PortablePaths;
import com.holdmyspot.cat.common.SessionIgnore;
import com.holdmyspot.cat.common.ProjectRuleLoader;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.SessionDirectory;
import com.holdmyspot.cat.common.optimizer.campaign.AuditEntry;
import com.holdmyspot.cat.common.optimizer.campaign.AuditLog;
import com.holdmyspot.cat.common.optimizer.campaign.Campaign;
import com.holdmyspot.cat.common.optimizer.campaign.CampaignEvent;
import com.holdmyspot.cat.common.optimizer.campaign.OptimizationStage;
import com.holdmyspot.cat.common.optimizer.campaign.CellTier;
import com.holdmyspot.cat.common.optimizer.campaign.PromptCertificationHistory;
import com.holdmyspot.cat.common.optimizer.campaign.PromptCertificationRecord;
import com.holdmyspot.cat.common.optimizer.campaign.Choice;
import com.holdmyspot.cat.common.optimizer.campaign.ConcurrencyPolicy;
import com.holdmyspot.cat.common.optimizer.campaign.DeliveryRequest;
import com.holdmyspot.cat.common.optimizer.campaign.Failure;
import com.holdmyspot.cat.common.optimizer.campaign.Harness;
import com.holdmyspot.cat.common.optimizer.campaign.Header;
import com.holdmyspot.cat.common.optimizer.campaign.HistoryEntry;
import com.holdmyspot.cat.common.optimizer.campaign.Lifecycle;
import com.holdmyspot.cat.common.optimizer.campaign.MeasurementCondition;
import com.holdmyspot.cat.common.optimizer.campaign.MeasurementIdentity;
import com.holdmyspot.cat.common.optimizer.campaign.Outcome;
import com.holdmyspot.cat.common.optimizer.campaign.PendingDecision;
import com.holdmyspot.cat.common.optimizer.campaign.Registry;
import com.holdmyspot.cat.common.optimizer.campaign.TestRevision;
import com.holdmyspot.cat.common.optimizer.campaign.TestRevisionRequest;
import com.holdmyspot.cat.common.optimizer.campaign.Transitions;
import com.holdmyspot.cat.common.optimizer.campaign.TrialFiles;
import com.holdmyspot.cat.common.optimizer.contract.AgentTier;
import com.holdmyspot.cat.common.optimizer.contract.AssertionEvaluatorProfile;
import com.holdmyspot.cat.common.optimizer.contract.AssertionEvaluatorSetting;
import com.holdmyspot.cat.common.optimizer.contract.AssertionEvaluatorTierResolution;
import com.holdmyspot.cat.common.optimizer.contract.PromptCertificationScope;
import com.holdmyspot.cat.common.optimizer.contract.Contract;
import com.holdmyspot.cat.common.optimizer.contract.Dependent;
import com.holdmyspot.cat.common.optimizer.contract.DerivedSource;
import com.holdmyspot.cat.common.optimizer.contract.Cell;
import com.holdmyspot.cat.common.optimizer.contract.InvalidProposalException;
import com.holdmyspot.cat.common.optimizer.contract.ProfileCatalog;
import com.holdmyspot.cat.common.optimizer.contract.PromptConfiguration;
import com.holdmyspot.cat.common.optimizer.contract.PromptConfigurationException;
import com.holdmyspot.cat.common.optimizer.contract.PromptTest;
import com.holdmyspot.cat.common.optimizer.contract.PromptTestFiles;
import com.holdmyspot.cat.common.optimizer.contract.PromptTestLocations;
import com.holdmyspot.cat.common.optimizer.contract.Replaced;
import com.holdmyspot.cat.common.optimizer.contract.RoleAgent;
import com.holdmyspot.cat.common.optimizer.contract.TierProblemType;
import com.holdmyspot.cat.common.optimizer.contract.ProposalSchema;
import com.holdmyspot.cat.common.optimizer.contract.TestCase;
import com.holdmyspot.cat.common.optimizer.contract.TrialPlugin;
import com.holdmyspot.cat.common.optimizer.contract.TrialProfile;
import com.holdmyspot.cat.common.optimizer.contract.WorkspaceFile;
import com.holdmyspot.cat.common.optimizer.delivery.Delivery;
import com.holdmyspot.cat.common.optimizer.delivery.DeliveryResult;
import com.holdmyspot.cat.common.optimizer.evidence.EvidenceSection;
import com.holdmyspot.cat.common.optimizer.evidence.SessionEvidence;
import com.holdmyspot.cat.common.optimizer.execution.CampaignLock;
import com.holdmyspot.cat.common.optimizer.execution.CampaignTiers;
import com.holdmyspot.cat.common.optimizer.execution.ModelDrift;
import com.holdmyspot.cat.common.optimizer.execution.RateLimitRetries;
import com.holdmyspot.cat.common.optimizer.execution.RecordedSessions;
import com.holdmyspot.cat.common.optimizer.execution.SessionUsageRecorder;
import com.holdmyspot.cat.common.optimizer.execution.Cleanup;
import com.holdmyspot.cat.common.optimizer.execution.DeliveryReport;
import com.holdmyspot.cat.common.optimizer.execution.Driver;
import com.holdmyspot.cat.common.optimizer.execution.SelectionHarness;
import com.holdmyspot.cat.common.optimizer.execution.SelectionSessions;
import com.holdmyspot.cat.common.optimizer.execution.TokenUsageBindings;
import com.holdmyspot.cat.common.optimizer.execution.DriverContext;
import com.holdmyspot.cat.common.optimizer.execution.GuardPilot;
import com.holdmyspot.cat.common.optimizer.execution.LeftoverNestedSessions;
import com.holdmyspot.cat.common.optimizer.execution.PilotAuditLog;
import com.holdmyspot.cat.common.optimizer.execution.PilotEvaluator;
import com.holdmyspot.cat.common.optimizer.execution.PilotConsistency;
import com.holdmyspot.cat.common.optimizer.execution.PilotResult;
import com.holdmyspot.cat.common.optimizer.execution.PilotSlice;
import com.holdmyspot.cat.common.optimizer.execution.PilotTrial;
import com.holdmyspot.cat.common.optimizer.execution.ProcessHandleTerminator;
import com.holdmyspot.cat.common.optimizer.execution.SliceResult;
import com.holdmyspot.cat.common.optimizer.execution.SliceRunner;
import com.holdmyspot.cat.common.optimizer.execution.StuckSlots;
import com.holdmyspot.cat.common.optimizer.execution.TrialSelection;
import com.holdmyspot.cat.common.optimizer.execution.TrialTasks;
import com.holdmyspot.cat.common.optimizer.execution.LintSources;
import com.holdmyspot.cat.common.optimizer.execution.LintTrials;
import com.holdmyspot.cat.common.optimizer.execution.VerdictRecords;
import com.holdmyspot.cat.common.optimizer.execution.prompt.ApproachRankingPrompt;
import com.holdmyspot.cat.common.optimizer.execution.prompt.EvaluatorPrompt;
import com.holdmyspot.cat.common.optimizer.execution.prompt.PromptAuthorPrompt;
import com.holdmyspot.cat.common.optimizer.execution.prompt.TrialFailureClassifierPrompt;
import com.holdmyspot.cat.common.optimizer.execution.prompt.ValuesPrompt;
import com.holdmyspot.cat.common.optimizer.inventory.EditableFiles;
import com.holdmyspot.cat.common.optimizer.inventory.FileEntry;
import com.holdmyspot.cat.common.optimizer.inventory.FileInventory;
import com.holdmyspot.cat.common.optimizer.inventory.InventoryScanner;
import com.holdmyspot.cat.common.optimizer.inventory.Overlay;
import com.holdmyspot.cat.common.optimizer.inventory.Sha256;
import com.holdmyspot.cat.common.optimizer.lint.HeldOutLayout;
import com.holdmyspot.cat.common.optimizer.lint.HeldOutSecrecy;
import com.holdmyspot.cat.common.optimizer.lint.LaunchDenials;
import com.holdmyspot.cat.common.optimizer.lint.LintChecks;
import com.holdmyspot.cat.common.optimizer.lint.LintRepair;
import com.holdmyspot.cat.common.optimizer.lint.LintState;
import com.holdmyspot.cat.common.optimizer.lint.LintStatus;
import com.holdmyspot.cat.common.optimizer.lint.TrialCheckFailure;
import com.holdmyspot.cat.common.optimizer.port.ExtraPermissionSessions;
import com.holdmyspot.cat.common.optimizer.port.FollowUp;
import com.holdmyspot.cat.common.optimizer.port.HookRegistration;
import com.holdmyspot.cat.common.optimizer.port.LoadedSources;
import com.holdmyspot.cat.common.optimizer.port.PluginBase;
import com.holdmyspot.cat.common.optimizer.port.PluginRemovals;
import com.holdmyspot.cat.common.optimizer.port.ProfileInventory;
import com.holdmyspot.cat.common.optimizer.port.SessionHandle;
import com.holdmyspot.cat.common.optimizer.port.AssertionEvaluatorTiers;
import com.holdmyspot.cat.common.optimizer.port.BundledTiers;
import com.holdmyspot.cat.common.optimizer.port.SessionPort;
import com.holdmyspot.cat.common.optimizer.port.SessionRequest;
import com.holdmyspot.cat.common.optimizer.port.SessionResult;
import com.holdmyspot.cat.common.optimizer.port.SessionRole;
import com.holdmyspot.cat.common.optimizer.port.SourceSelection;
import com.holdmyspot.cat.common.optimizer.port.SessionStoryExpander;
import com.holdmyspot.cat.common.optimizer.port.UnreachableReference;
import com.holdmyspot.cat.common.optimizer.port.WorkspacePort;
import com.holdmyspot.cat.common.runner.TrialPluginInput;
import com.holdmyspot.cat.common.optimizer.proposal.AssertionChecks;
import com.holdmyspot.cat.common.optimizer.proposal.BlockedEditReport;
import com.holdmyspot.cat.common.optimizer.proposal.ContractAuthorProtocol;
import com.holdmyspot.cat.common.optimizer.proposal.DeliveredCalibration;
import com.holdmyspot.cat.common.optimizer.proposal.DerivedProposal;
import com.holdmyspot.cat.common.optimizer.proposal.DraftDirectory;
import com.holdmyspot.cat.common.optimizer.proposal.HookReport;
import com.holdmyspot.cat.common.optimizer.proposal.EvaluatorTemplate;
import com.holdmyspot.cat.common.optimizer.proposal.EvaluatedAssertionChecks;
import com.holdmyspot.cat.common.optimizer.proposal.PilotDisagreement;
import com.holdmyspot.cat.common.optimizer.proposal.PluginCheck;
import com.holdmyspot.cat.common.optimizer.proposal.PluginMapping;
import com.holdmyspot.cat.common.optimizer.proposal.ProfileEvidence;
import com.holdmyspot.cat.common.optimizer.proposal.Proposal;
import com.holdmyspot.cat.common.optimizer.proposal.RecordedSelection;
import com.holdmyspot.cat.common.optimizer.proposal.RegressionScenarios;
import com.holdmyspot.cat.common.optimizer.proposal.ScopeCondition;
import com.holdmyspot.cat.common.optimizer.proposal.SelectionFile;
import com.holdmyspot.cat.common.optimizer.proposal.SelectionPlan;
import com.holdmyspot.cat.common.optimizer.proposal.SelectionRun;
import com.holdmyspot.cat.common.optimizer.proposal.TestRevisionProtocol;
import com.holdmyspot.cat.common.optimizer.report.PromptCertificationStatus;
import com.holdmyspot.cat.common.optimizer.report.PromptCertifiedEnvironment;
import com.holdmyspot.cat.common.optimizer.report.ChoiceItem;
import com.holdmyspot.cat.common.optimizer.report.LintReport;
import com.holdmyspot.cat.common.optimizer.report.PilotAgreement;
import com.holdmyspot.cat.common.optimizer.report.ReportEvidence;
import com.holdmyspot.cat.common.optimizer.report.TokenUsageProfile;
import com.holdmyspot.cat.common.optimizer.report.StatusReport;
import com.holdmyspot.cat.common.optimizer.store.CampaignStore;
import com.holdmyspot.cat.common.optimizer.store.PromptCertificationHistoryJson;
import com.holdmyspot.cat.common.optimizer.store.FileCampaignStore;
import com.holdmyspot.cat.common.optimizer.store.FileCandidateOverlays;
import com.holdmyspot.cat.common.optimizer.workspace.ControlSource;
import com.holdmyspot.cat.common.optimizer.workspace.ForkTree;
import com.holdmyspot.cat.common.optimizer.workspace.ForkView;
import com.holdmyspot.cat.common.optimizer.workspace.LinkReport;
import com.holdmyspot.cat.common.optimizer.workspace.PluginBuild;
import com.holdmyspot.cat.common.optimizer.workspace.ReferencedFiles;
import com.holdmyspot.cat.common.optimizer.workspace.StagedSources;
import com.holdmyspot.cat.common.optimizer.workspace.WorkspaceException;
import com.holdmyspot.cat.common.optimizer.workspace.WorktreeRefusedException;
import com.holdmyspot.cat.common.secrets.StagedSourcesSecrets;
import com.holdmyspot.cat.common.runner.PluginManifest;
import com.holdmyspot.cat.common.runner.RetainedTrialClaim;
import com.holdmyspot.cat.common.runner.RetainedTrialRequest;
import com.holdmyspot.cat.common.runner.RetainedTrialResponse;
import com.holdmyspot.cat.common.runner.SessionRequestForwarder;
import com.holdmyspot.cat.common.runner.policy.ExtraPermissions;

import com.holdmyspot.cat.common.optimizer.execution.BackgroundDriver;
import com.holdmyspot.cat.common.optimizer.execution.SliceSettings;
import com.holdmyspot.cat.common.optimizer.port.HostInterruptSignal;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.UUID;
import java.util.SortedSet;
import java.util.SplittableRandom;
import java.util.StringJoiner;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.ExecutionException;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Implements the commands on the real store, fork, driver and sessions of one project.
 * <p>
 * The campaigns of a command are those of the host session that runs it. Every command that runs, changes or delivers
 * a campaign first checks that the host session started the campaign in the harness that runs the command, and
 * refuses before it changes anything otherwise, naming the session that owns the campaign and the command that
 * resumes it. {@code start} refuses a target whose resumable campaign another session owns in the same way.
 * {@code status} is the exception: any session in either harness may report any campaign, and is told which session
 * owns a campaign that it did not start.
 * <p>
 * Every command first completes the removal of any campaign's files that an earlier command started.
 * {@code continue} removes the files of a campaign whose prompt certified delivery it completed, and {@code decide}
 * those of a campaign whose user retained the incumbent. A removal that fails adds a warning to the command's summary,
 * or to its refusal, and the command continues; the next command retries the removal.
 * <p>
 * A command that changes a campaign holds the campaign's {@link CampaignLock} from before its first change until its
 * last, so it never writes the campaign while another process runs it. While another process holds the lock, such a
 * command is refused before it changes anything, and {@code continue} reports the campaign as busy instead.
 */
public final class OptimizerCore implements Core
{
	private static final DateTimeFormatter ID_TIME = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'").
		withZone(ZoneOffset.UTC);
	private static final int RANDOM_ID_DIGITS = 6;
	/**
	 * The largest prompt test configuration that CAT reads.
	 */
	private static final int MAXIMUM_CONFIGURATION_BYTES = 1_048_576;
	/**
	 * The deepest level below {@code .cat/tests} at which a refusal looks for other prompt test configurations.
	 */
	private static final int MAXIMUM_CONFIGURATION_DEPTH = 8;
	/**
	 * The most prompt test configuration files that a refusal examines.
	 */
	private static final int MAXIMUM_CONFIGURATIONS_EXAMINED = 200;
	/**
	 * The most prompt test configurations that a refusal lists.
	 */
	private static final int MAXIMUM_CONFIGURATIONS_LISTED = 20;
	private final AbstractOptimizerCommandScope scope;
	private final ExecutableFiles executables;
	private final ProposalSchema schema;
	@Override
	public void validate(Command command) throws CommandRefusedException, IOException
	{
		try
		{
			scope.validateLauncher(command);
		}
		catch (IOException e)
		{
			throw new CommandRefusedException(e.getMessage(), e);
		}
	}

	private boolean background;
	/**
	 * {@code true} if lint returned {@code running} during the background command, such as before a repair round,
	 * which the command reports as {@code running} instead of as a paused driver. Only a background command sets it.
	 */
	private boolean lintRunning;
	private Instant backgroundStart;
	/**
	 * The summary of the assertions whose evaluator selection could not finish or stopped in the latest selection that
	 * this command ran, which the background driver records as the reason that it ends awaiting the user; {@code null}
	 * if every selection finished.
	 */
	private String selectionSummary;
	private final Map<String, BackgroundDriver> backgroundDrivers = new HashMap<>();
	private final Map<String, CampaignLock> backgroundLocks = new HashMap<>();
	private final Map<String, DeliveryResult> backgroundDeliveries = new HashMap<>();

	@Override
	public CommandResult background(Core.Operation operation)
		throws CommandRefusedException, IOException, InterruptedException
	{
		Optional<String> refusal = scope.backgroundRefusal();
		if (refusal.isPresent())
			throw new CommandRefusedException(refusal.get());
		background = true;
		backgroundStart = scope.clock().instant();
		selectionSummary = null;
		try
		{
			CommandResult result = runBackground(operation);
			// The user sees why the contract author revises a test, and the same command starts the round
			if (result.status() != null && result.status().status().label().equals("running") && !lintRunning)
				result = new CommandResult(SliceReports.awaiting(
					result.status(), new ReportStatus.Active(
						Status.AWAITING_USER),
					"The background driver paused with no reason recorded. Use `status` or `stop`."),
					result.promptCertification(), result.harness(), result.proposalFile(), result.delivery(), result.message(),
					result.notices());
			for (String id : backgroundDrivers.keySet())
			{
				String text = new Commands(this, scope.json(), ZoneOffset.UTC, scope.trialSandbox(),
					scope.ownerSandbox(), Platform.current()).render(result);
				BackgroundDriver.write(lockFile(id).resolveSibling("background-result.json"), text, scope.fileReplacer());
				if (Cleanup.isRemovable(require(scope.store(), id, true), backgroundDeliveries.get(id)))
					BackgroundDriver.write(backgroundArchive(id), text, scope.fileReplacer());
			}
			recordBackgroundEnds(result);
			closeBackgroundOwners();
			releaseBackgroundLocks();
			List<String> notices = new ArrayList<>();
			for (Map.Entry<String, DeliveryResult> delivery : backgroundDeliveries.entrySet())
				noticeOf(cleanup().end(require(scope.store(), delivery.getKey(), true), delivery.getValue()), notices);
			return result.withNotices(notices);
		}
		finally
		{
			try
			{
				closeBackgroundOwners();
			}
			finally
			{
				releaseBackgroundLocks();
			}
			backgroundDeliveries.clear();
			background = false;
			lintRunning = false;
			for (Map.Entry<String, BackgroundDriver> driver : backgroundDrivers.entrySet())
			{
				String id = driver.getKey();
				// State, the final response and delivery are stored, and all campaign locks are released before here.
				try
				{
					scope.backgroundEnded(id);
				}
				catch (InterruptedException e)
				{
					Thread.currentThread().interrupt();
					noticeFailed(id, e);
				}
				catch (IOException e)
				{
					noticeFailed(id, e);
				}
			}
			backgroundDrivers.clear();
		}
	}

	/**
	 * Runs the background operation. A driver that ends with an exception records its end, with the exception as the
	 * cause, before the exception reaches the caller, so that a later {@code status} names the cause and does not
	 * call the driver killed from outside.
	 *
	 * @param operation the operation that the driver runs
	 * @return the operation's result
	 * @throws CommandRefusedException if the operation is refused
	 * @throws IOException if the operation fails
	 * @throws InterruptedException if the operation is interrupted
	 */
	private CommandResult runBackground(Core.Operation operation)
		throws CommandRefusedException, IOException, InterruptedException
	{
		try
		{
			return operation.run();
		}
		catch (CommandRefusedException | IOException | InterruptedException | RuntimeException | Error e)
		{
			try
			{
				recordBackgroundCrash(e);
			}
			catch (IOException | RuntimeException storageFailure)
			{
				e.addSuppressed(storageFailure);
			}
			throw e;
		}
	}

	/**
	 * Records that each background driver of this command ended with an exception, which is the cause that a later
	 * {@code status} reports.
	 *
	 * @param cause the exception that ended the command
	 * @throws IOException if an end record cannot be stored
	 */
	@SuppressWarnings("PMD.CloseResource")
	private void recordBackgroundCrash(Throwable cause) throws IOException
	{
		String reason = cause.getClass().getSimpleName();
		if (cause.getMessage() != null)
			reason += ": " + cause.getMessage();
		Instant ended = scope.clock().instant();
		for (BackgroundDriver driver : backgroundDrivers.values())
			driver.end(ended, null, reason);
	}

	/**
	 * Records that each background driver of this command exited on its own, with the status that the command reports
	 * and the cause that its report gives, so that a later {@code status} tells the exit from a stop that came from
	 * outside. A driver that ends awaiting the user without a pending decision gives the evaluator selection checks that
	 * could not finish, and those that stopped because of them, as its cause, when there are any.
	 *
	 * @param result the command's final result
	 * @throws IOException if an end record cannot be stored
	 */
	@SuppressWarnings("PMD.CloseResource")
	private void recordBackgroundEnds(CommandResult result) throws IOException
	{
		String status = null;
		String reason = null;
		if (result.status() != null)
		{
			status = result.status().status().label();
			reason = result.status().pending();
			if (reason == null && result.status().status().equals(new ReportStatus.Active(Status.AWAITING_USER)))
				reason = selectionSummary;
		}
		Instant ended = scope.clock().instant();
		for (BackgroundDriver driver : backgroundDrivers.values())
			driver.end(ended, status, reason);
	}

	/**
	 * Removes driver identities before releasing their locks, so a new driver cannot race their removal.
	 *
	 * @throws IOException if an identity cannot be removed
	 */
	@SuppressWarnings("PMD.CloseResource")
	private void closeBackgroundOwners() throws IOException
	{
		for (BackgroundDriver driver : backgroundDrivers.values())
			driver.close();
	}

	/**
	 * Releases the locks retained through persistence of the final background response.
	 *
	 * @throws IOException if a lock cannot be released
	 */
	@SuppressWarnings("PMD.CloseResource")
	private void releaseBackgroundLocks() throws IOException
	{
		IOException failure = null;
		for (CampaignLock lock : backgroundLocks.values())
		{
			try
			{
				lock.close();
			}
			catch (IOException e)
			{
				if (failure == null)
					failure = e;
				else
					failure.addSuppressed(e);
			}
		}
		backgroundLocks.clear();
		if (failure != null)
			throw failure;
	}

	/**
	 * Retains the driver's lock until its final response is stored.
	 *
	 * @param id the campaign identifier
	 * @param lock the acquired lock
	 * @return the lock to use in the command body
	 * @throws IOException if the driver identity cannot be stored
	 */
	private CampaignLock retainBackgroundLock(String id, CampaignLock lock) throws IOException
	{
		try
		{
			recordBackground(id);
			if (!background)
				return lock;
			backgroundLocks.put(id, lock);
			return lock.lend();
		}
		catch (IOException failure)
		{
			lock.close();
			throw failure;
		}
	}

	/**
	 * Records notification trouble without replacing a measured outcome.
	 *
	 * @param id the campaign identifier
	 * @param failure the queue failure
	 */
	private void noticeFailed(String id, Exception failure)
	{
		try
		{
			BackgroundDriver.write(noticeFailureFile(id), "The background exit notice could not be queued: " +
				failure.getMessage(), scope.fileReplacer());
		}
		catch (IOException storageFailure)
		{
			failure.addSuppressed(storageFailure);
		}
	}

	/**
	 * Records a background driver after taking its lock. A command that is not a background driver discards the
	 * identity that an earlier driver left, so that it is not taken for this holder's.
	 *
	 * @param id the campaign identifier
	 * @throws IOException if its identity cannot be stored
	 */
	private void recordBackground(String id) throws IOException
	{
		Files.deleteIfExists(lockFile(id).resolveSibling("background-result.json"));
		if (!background)
			BackgroundDriver.discardStale(lockFile(id));
		else if (!backgroundDrivers.containsKey(id))
			backgroundDrivers.put(id, new BackgroundDriver(lockFile(id), backgroundStart, scope.json(),
				scope.fileReplacer()));
	}

	/**
	 * Returns the mode's admission settings.
	 *
	 * @return the settings
	 */
	private SliceSettings runSettings()
	{
		if (background)
			return scope.sliceSettings().withoutDeadline();
		return scope.sliceSettings();
	}

	/**
	 * Returns the host interrupt signal for a foreground run, or the cancellation mailbox for a background pilot.
	 *
	 * @return the signal
	 */
	private HostInterruptSignal runInterrupts()
	{
		if (!background)
			return scope.interrupts();
		return _ -> stopRequested();
	}

	/**
	 * Returns whether this command's driver was asked to stop.
	 *
	 * @return whether cancellation was requested
	 * @throws IOException if a cancellation mailbox cannot be read
	 */
	private boolean stopRequested() throws IOException
	{
		for (String id : backgroundDrivers.keySet())
			if (BackgroundDriver.stopRequested(lockFile(id), scope.json()))
				return true;
		return false;
	}

	/**
	 * Returns the notice for a background driver that no process holds the campaign lock for. The driver recorded its
	 * end if it exited on its own, and left no end record if it was stopped from outside, such as by the host's limit
	 * on how long a background command runs.
	 *
	 * @param lockFile the campaign lock file, which no process holds
	 * @return the notice, or empty if no driver is recorded
	 * @throws IOException if the driver's records cannot be read
	 */
	private Optional<String> deadDriverNotice(Path lockFile) throws IOException
	{
		Optional<BackgroundDriver.Owner> recorded = BackgroundDriver.recorded(lockFile, scope.json());
		Optional<BackgroundDriver.Ended> ended = BackgroundDriver.ended(lockFile, scope.json());
		boolean sameDriver = recorded.isEmpty() ||
			(ended.isPresent() && recorded.get().token().equals(ended.get().token()));
		if (ended.isPresent() && sameDriver)
		{
			String cause = ended.get().reason();
			if (cause == null)
				cause = "no reason recorded";
			if (!cause.endsWith("."))
				cause += ".";
			if (ended.get().status() == null)
				return Optional.of("The background driver ended without reporting a status: " + cause);
			return Optional.of("The background driver ended with status " + ended.get().status() + ": " + cause);
		}
		if (recorded.isEmpty())
			return Optional.empty();
		return Optional.of("The background driver ended without a record (killed from outside). Its lock has no " +
			"live holder; use `continue` to resume.");
	}

	/**
	 * Returns the stored failure of a host exit notice.
	 *
	 * @param id the campaign identifier
	 * @return the failure file
	 * @throws IOException if the campaign directory cannot be resolved
	 */
	private Path noticeFailureFile(String id) throws IOException
	{
		return backgroundArchive(id).resolveSibling(id + ".notice-failure.txt");
	}

	/**
	 * Returns the final response retained after successful delivery removes the campaign's working files.
	 *
	 * @param id the campaign identifier
	 * @return the response archive file
	 * @throws IOException if the session state cannot be located
	 */
	private Path backgroundArchive(String id) throws IOException
	{
		Path directory = campaignsOf(id).resolve(".background-results");
		return directory.resolve(id + ".json");
	}

	/**
	 * The directory that holds each campaign of another session that this command reads, by the campaign's
	 * identifier. Every other campaign is the host session's.
	 */
	private final Map<String, Path> otherSessionCampaigns = new HashMap<>();

	/**
	 * Creates the core.
	 *
	 * @param scope the command's scope, including its executable-file runner
	 * @throws NullPointerException if any of the arguments are null
	 */
	public OptimizerCore(AbstractOptimizerCommandScope scope)
	{
		requireThat(scope, "scope").isNotNull();
		this.scope = scope;
		this.executables = scope.executableFiles();
		this.schema = new ProposalSchema(scope.json());
	}

	/**
	 * Returns a contract author protocol for a campaign, with the target's current recorded scenarios, the
	 * harness's role profile, the campaign's trial plugins, the launcher that provides the contract tools and the
	 * harness's tool-output limits.
	 *
	 * @param root the original project root, where scenarios are recorded
	 * @param campaign the campaign, whose header holds the target and the user's goal, and whose trial plugins are
	 *   recorded
	 * @return the protocol
	 * @throws IOException if recorded scenarios or the installed role profile cannot be read, or Git fails
	 */
	private ContractAuthorProtocol contractAuthor(Path root, Campaign campaign) throws IOException
	{
		return contractAuthor(root, campaign, reports(campaign));
	}

	/**
	 * Returns a protocol that validates exit-status evidence against every selected harness.
	 *
	 * @param root the project root
	 * @param campaign the campaign
	 * @param harnesses the staged harness reports
	 * @return the owner's contract-author protocol
	 * @throws IOException if an installed role profile or recorded scenario cannot be read
	 */
	private ContractAuthorProtocol contractAuthor(Path root, Campaign campaign,
		Map<Harness, HarnessMetadata> harnesses) throws IOException
	{
		Header header = campaign.header();
		boolean reportsExitStatus = scope.sessions().reportsExitStatus();
		if (!harnesses.isEmpty())
			reportsExitStatus = harnesses.values().stream().allMatch(harness -> harness.runtime().reportsExitStatus());
		EvaluatorTemplate evaluator = new EvaluatorTemplate(scope.json(), scope.evaluatorTiers().xhigh().profile());
		RegressionScenarios scenarios = regressionScenarios(root);
		if (!harnesses.isEmpty())
		{
			return new ContractAuthorProtocol(scope.json(), schema, evaluator, scenarios, header.target(), header.goal(),
				reportsExitStatus, harnessPlugins(campaign), scope.launcher(), scope.profiles()::toolOutputBytes);
		}
		return new ContractAuthorProtocol(scope.json(), schema, evaluator, scenarios, header.target(), header.goal(),
			reportsExitStatus, campaign.plugins().orElseThrow(), scope.launcher(), scope.profiles()::toolOutputBytes);
	}

	/**
	 * Reads recorded scenarios and refuses broken workspace links before campaign changes or model launch.
	 *
	 * @param root the original project root
	 * @return the recorded scenarios
	 * @throws IOException if discovery or the symbolic-link probe fails, or a workspace link needs checkout repair
	 */
	private RegressionScenarios regressionScenarios(Path root) throws IOException
	{
		RegressionScenarios scenarios = RegressionScenarios.read(scope.json(), root, scope.home());
		scenarios.requireLinkCheckouts(scope.symbolicLinkProbe(), scope.forks().trackedLinks(root));
		return scenarios;
	}

	/**
	 * Reads what the trial profiles depend on: the harness's profile inventory, its capability ranking and the profile
	 * that each binding file of a staged source binds.
	 *
	 * @param staged the staged source of the prompt system
	 * @return the evidence
	 * @throws IOException if the inventory or a binding file cannot be read
	 */
	private ProfileEvidence profileEvidence(Path staged) throws IOException
	{
		ProfileInventory profiles = scope.profiles();
		ProfileCatalog inventory = profiles.inventory();
		Map<String, TrialProfile> bindings = new TreeMap<>();
		List<Path> files;
		try (Stream<Path> walk = Files.walk(staged))
		{
			files = walk.filter(Files::isRegularFile).map(staged::relativize).filter(profiles::canBind).toList();
		}
		for (Path file : files)
		{
			TrialProfile binding = profiles.binding(Files.readString(staged.resolve(file), StandardCharsets.UTF_8));
			if (binding.isBound())
				bindings.put(PortablePaths.text(file), binding);
		}
		return new ProfileEvidence(inventory, profiles.ranking(), bindings);
	}

	/**
	 * Describes the staged binding files whose model the harness does not support.
	 *
	 * @param profiles the profile that each staged binding file binds
	 * @return the notice that names each such file with its model and asks the user to change the binding and run
	 *   {@code start} again, or an empty string if the harness supports every bound model
	 */
	private String unsupportedBindings(ProfileEvidence profiles)
	{
		List<String> unsupported = new ArrayList<>();
		for (Map.Entry<String, TrialProfile> binding : new TreeMap<>(profiles.bindings()).entrySet())
		{
			String model = binding.getValue().model();
			if (!model.isEmpty() && !scope.profiles().supportsModel(model))
				unsupported.add(binding.getKey() + " binds the model " + model);
		}
		if (unsupported.isEmpty())
			return "";
		return "The contract author session did not start because the harness does not support a bound model: " +
			String.join("; ", unsupported) + ". Change the binding and run `start` again.";
	}

	@Override
	public CommandResult start(Path target, int ceiling, String goal, Path extraPermissions,
		Set<Harness> evaluationHarnesses) throws CommandRefusedException, IOException, InterruptedException
	{
		requireThat(target, "target").isNotNull();
		requireThat(ceiling, "ceiling").isBetween(1, true, Campaign.MAXIMUM_CEILING, true);
		if (goal != null)
			requireThat(goal, "goal").isNotBlank();
		Set<Harness> requested = Set.copyOf(evaluationHarnesses);
		Instant sliceStart = scope.clock().instant();
		refuseWithoutWorktrees();
		return withCurrentDecision(target.toString(), () ->
		{
			refuseUnlaunchable();
			return startBody(target, ceiling, goal, extraPermissions, requested, sliceStart);
		});
	}

	/**
	 * Refuses a command that can end by adding or removing a campaign's optimization worktree before its first change,
	 * if nothing would carry out those operations because no request server serves the host session. A delivery then
	 * never writes the base and cannot remove the campaign afterwards.
	 *
	 * @throws WorktreeRefusedException with the refusal's message, which names the command that starts the request
	 *   server, if no request server serves the host session
	 * @throws IOException if the host session's CAT session directory cannot be opened
	 */
	private void refuseWithoutWorktrees() throws IOException
	{
		Optional<String> refusal = scope.worktreeRefusal();
		if (refusal.isPresent())
			throw new WorktreeRefusedException(refusal.get());
	}

	/**
	 * Refuses the command before it starts a session if every session would be refused because no request server
	 * serves the host session.
	 *
	 * @throws CommandRefusedException with the refusal's message, which names the reason and the user's remedy, if
	 *   every session would be refused
	 * @throws IOException if the host session's CAT session directory cannot be opened
	 */
	private void refuseUnlaunchable() throws CommandRefusedException, IOException
	{
		Optional<String> refusal = scope.launchRefusal();
		if (refusal.isPresent())
			throw new CommandRefusedException(refusal.get());
	}

	/**
	 * Starts or resumes the campaign of a target.
	 *
	 * @param target the target, relative to the working directory
	 * @param ceiling the maximum simultaneous nested sessions of a new campaign
	 * @param goal the user's goal for a new campaign, or {@code null} if the user stated none. A resumed campaign
	 *   keeps the goal it was started with, so a goal that differs from it is refused.
	 * @param extraPermissions the file of extra permissions for a new campaign, or {@code null} if the user named
	 *   none. A resumed campaign keeps the permissions it was started with, so a file whose permissions differ from
	 *   them is refused.
	 * @param requested the explicit harness set, or empty to use the default for a new or resumed campaign
	 * @param sliceStart when the command started, which bounds the guard pilot that the command runs
	 * @return the result
	 * @throws CommandRefusedException if the command is refused
	 * @throws IOException if the store, the workspace or a session fails
	 * @throws InterruptedException if the thread is interrupted while it waits for a session
	 */
	private CommandResult startBody(Path target, int ceiling, String goal, Path extraPermissions,
		Set<Harness> requested, Instant sliceStart) throws CommandRefusedException, IOException, InterruptedException
	{
		Path root = scope.projectRoot();
		String ownerSession = scope.sessionDirectory().sessionId();
		Path named = scope.directory().toRealPath().resolve(target).normalize();
		if (!Files.exists(named))
			throw new CommandRefusedException("The target does not exist: " + named);
		Path absolute = named.toRealPath();
		requireInsideProject(root, absolute);
		if (!Files.isRegularFile(absolute))
		{
			throw new CommandRefusedException("A campaign optimizes one prompt file, so the target must be a file, but " +
				absolute + " is not. Run start with the prompt file to optimize.");
		}
		CampaignStore store = scope.store();
		Registry.Opening found = Registry.open(headers(), ownerSession, root, absolute, scope.harness());
		Header superseded = supersededCampaign(found, goal, extraPermissions, requested);
		Registry.Opening opening;
		if (superseded == null)
			opening = found;
		else
			opening = new Registry.Opening.Create();
		Set<Harness> harnesses = switch (opening)
		{
			case Registry.Opening.Refuse refuse -> throw refused(refuse.owner());
			case Registry.Opening.Resume resume ->
			{
				Header header = resume.header();
				Set<Harness> recorded = header.evaluationHarnesses();
				if (!requested.isEmpty() && !requested.equals(recorded))
				{
					throw new CommandRefusedException("Campaign " + header.id() + " evaluates with " +
						harnessNames(recorded) + ". The start command requests " + harnessNames(requested) +
						". To change evaluation harnesses, run `stop` and then `start` again to start a new " +
							"campaign.");
				}
				yield recorded;
			}
			case Registry.Opening.Create _ ->
			{
				if (requested.isEmpty())
					yield Set.of(scope.harness());
				yield requested;
			}
		};
		return withCleanup(_ ->
		{
			Optional<String> exposure = scope.sessions().findHeldOutExposure(root);
			if (exposure.isPresent())
				throw new CommandRefusedException(exposure.get());
			regressionScenarios(root);
			if (opening instanceof Registry.Opening.Resume resume)
			{
				requireUnchangedInputs(resume.header(), goal, extraPermissions);
				return resume(root, store, resume.header(), sliceStart);
			}
			return create(root, store, absolute, ceiling, goal, extraPermissions, harnesses, sliceStart, superseded);
		});
	}

	/**
	 * Returns the cancelled campaign that a {@code start} replaces. {@code start} never resumes a cancelled campaign,
	 * so a goal, a file of extra permissions or a set of evaluation harnesses that differs from the cancelled
	 * campaign's is a request for a new campaign, not for a resume that the campaign would refuse.
	 *
	 * @param opening what the registry decided for the target
	 * @param goal the goal that the command names, or {@code null} if it names none
	 * @param extraPermissions the file of extra permissions that the command names, or {@code null} if it names none
	 * @param requested the evaluation harnesses that the command names, or empty if it names none
	 * @return the header of the cancelled campaign that the command replaces, or {@code null} if the command replaces
	 *   none: the campaign is not cancelled, or the command names nothing that differs from it
	 * @throws CommandRefusedException if the file of extra permissions is missing or invalid
	 */
	private Header supersededCampaign(Registry.Opening opening, String goal, Path extraPermissions,
		Set<Harness> requested) throws CommandRefusedException
	{
		if (!(opening instanceof Registry.Opening.Resume resume))
			return null;
		Header header = resume.header();
		if (header.lifecycle() != Lifecycle.CANCELLED)
			return null;
		boolean otherHarnesses = !requested.isEmpty() && !requested.equals(header.evaluationHarnesses());
		if (!otherHarnesses && inputDifferences(header, goal, extraPermissions).isEmpty())
			return null;
		return header;
	}

	/**
	 * Closes the cancelled campaign that a new campaign replaces, so that its record stays as history and the target
	 * has one resumable campaign again.
	 *
	 * @param id the identifier of the cancelled campaign
	 * @throws CommandRefusedException if another process holds the campaign or the campaign no longer exists
	 * @throws IOException if the store cannot be written
	 */
	private void closeSuperseded(String id) throws CommandRefusedException, IOException
	{
		try (CampaignLock _ = lock(id))
		{
			Campaign closed = Transitions.apply(require(scope.store(), id, true), new CampaignEvent.Close());
			scope.store().replaceSnapshot(closed);
			discardRevision(id);
		}
	}

	/**
	 * Verifies that each selected harness can read the initial target before creating an optimizer campaign.
	 *
	 * @param root the project root
	 * @param target the project-relative target
	 * @param selected the requested evaluation harnesses
	 * @param cleanup the owner of any temporary source and frozen bases
	 * @return the preflight fork and frozen plugins, if a new shared campaign needs plugins
	 * @throws CommandRefusedException if the shared configuration or a harness cannot be used
	 * @throws IOException if the command cannot prepare the temporary source
	 * @throws InterruptedException if the command is interrupted waiting for a harness
	 */
	private Optional<ForkInputs> prepareStart(Path root, Path target, Set<Harness> selected,
		TemporaryDirectories cleanup)
		throws CommandRefusedException, IOException, InterruptedException
	{
		if (selected.equals(Set.of(scope.harness())))
			return Optional.empty();
		Map<Harness, List<PromptConfiguration.ConfiguredPlugin>> configured = new EnumMap<>(Harness.class);
		for (Harness harness : new TreeSet<>(selected))
		{
			try
			{
				configured.put(harness, configuredPlugins(root, target, harness));
			}
			catch (CommandRefusedException e)
			{
				throw harnessUnavailable(harness, e.getMessage(), e);
			}
		}
		Path scratch = cleanup.add(Files.createTempDirectory(scope.temporaryDirectory(), "harness-preflight-"));
		if (configured.values().stream().anyMatch(plugins -> !plugins.isEmpty()))
			return Optional.of(prepareSharedPlugins(root, target, scratch, configured));
		Set<Path> paths = new HashSet<>();
		paths.add(target);
		for (Path path : scope.forks().tracked(root))
		{
			if (!InventoryScanner.isOmitted(path))
				paths.add(path);
		}
		ForkTree tree = ForkTree.record(root, scratch, paths);
		Path staged = new StagedSources(tree, scratch.resolve("stage")).stage(Overlay.of(tree.inventory()), Set.of());
		verifyTrialRoutes(harnessReports(root, staged, target, selected, Map.of()));
		return Optional.empty();
	}

	/**
	 * A fork and the ordered plugin lists frozen in its workspace.
	 *
	 * @param fork the verified project files and base copies
	 * @param plugins the plugins prepared for each selected harness in configuration order
	 */
	private record ForkInputs(ForkView fork, Map<Harness, List<TrialPlugin>> plugins)
	{
	}

	/**
	 * Why the contract author's derivation produced no proposal.
	 * <p>
	 * <b>Thread Safety:</b> This class is thread-safe.
	 *
	 * @param reason what went wrong, as a sentence
	 * @param advice what the user does next when the failure ends a first derivation, or empty
	 * @param repeatable {@code true} if another contract author session may succeed: a failed, refused or
	 *   rate-limited session, or an invalid proposal. An interruption, and a failure before any session can start,
	 *   are not repeated.
	 */
	private record DerivationFailure(String reason, String advice, boolean repeatable)
	{
		/**
		 * Returns a failure that another session may not repeat.
		 *
		 * @param reason what went wrong
		 * @param advice what the user does next, or empty
		 * @return the failure
		 */
		static DerivationFailure unrepeatable(String reason, String advice)
		{
			return new DerivationFailure(reason, advice, false);
		}

		/**
		 * Returns a failure that another session may repeat.
		 *
		 * @param reason what went wrong
		 * @param advice what the user does next, or empty
		 * @return the failure
		 */
		static DerivationFailure repeatable(String reason, String advice)
		{
			return new DerivationFailure(reason, advice, true);
		}

		/**
		 * Returns the notice for a derivation that no revision waits for.
		 *
		 * @return the reason, followed by the advice if any
		 */
		String message()
		{
			if (advice.isEmpty())
				return reason;
			return reason + " " + advice;
		}
	}

	/**
	 * Signals that the contract author's derivation produced no proposal.
	 */
	private static final class DerivationFailed extends Exception
	{
		private static final long serialVersionUID = 1L;
		private final transient DerivationFailure failure;

		/**
		 * Creates the exception.
		 *
		 * @param failure why the derivation failed
		 */
		DerivationFailed(DerivationFailure failure)
		{
			super(failure.reason());
			this.failure = failure;
		}

		/**
		 * Returns why the derivation failed.
		 *
		 * @return the failure
		 */
		DerivationFailure failure()
		{
			return failure;
		}
	}

	/**
	 * Builds or copies the selected trial plugins in a provisional worktree and verifies their native loader inputs.
	 *
	 * @param root the project root
	 * @param target the project-relative target
	 * @param scratch the temporary directory to own this worktree and its pinned copies
	 * @param configured the ordered trial plugin configurations by harness
	 * @return the frozen inputs
	 * @throws CommandRefusedException if the fork, a plugin or a harness is unavailable
	 * @throws IOException if the source or plugin bases cannot be created or removed
	 * @throws InterruptedException if a build or a peer process is interrupted
	 */
	private ForkInputs prepareSharedPlugins(Path root, Path target, Path scratch,
		Map<Harness, List<PromptConfiguration.ConfiguredPlugin>> configured)
		throws CommandRefusedException, IOException, InterruptedException
	{
		ForkView fork;
		try
		{
			fork = scope.forks().prepare(root, scratch, Set.of(target));
		}
		catch (WorkspaceException e)
		{
			throw new CommandRefusedException(e.getMessage(), e);
		}
		try
		{
			Map<Harness, List<TrialPlugin>> prepared = new EnumMap<>(Harness.class);
			for (Map.Entry<Harness, List<PromptConfiguration.ConfiguredPlugin>> entry : configured.entrySet())
			{
				Harness harness = entry.getKey();
				try
				{
					SortedSet<Path> prompts = new TreeSet<>(Set.of(target));
					prepared.put(harness, prepareTrialPlugins(root, fork, target, prompts, entry.getValue(), harness));
				}
				catch (CommandRefusedException | IOException e)
				{
					throw harnessUnavailable(harness, e.getMessage(), e);
				}
			}
			verifyPreparedHarnesses(root, target, fork, prepared);
			return new ForkInputs(fork, Map.copyOf(prepared));
		}
		finally
		{
			scope.forks().remove(root, scratch);
		}
	}

	/**
	 * Checks that every selected harness loads the target with its own frozen plugin copies.
	 *
	 * @param root the project root
	 * @param target the project-relative target
	 * @param fork the project files and frozen bases
	 * @param plugins the trial plugins of each harness
	 * @throws CommandRefusedException if a harness cannot load the target or start trials
	 * @throws IOException if the source cannot be staged
	 * @throws InterruptedException if a harness probe is interrupted
	 */
	private void verifyPreparedHarnesses(Path root, Path target, ForkView fork,
		Map<Harness, List<TrialPlugin>> plugins) throws CommandRefusedException, IOException, InterruptedException
	{
		WorkspacePort workspace = fork.workspace();
		Path staged = workspace.stage(Overlay.of(fork.inventory()), Set.of());
		verifyTrialRoutes(harnessReports(root, staged, target, plugins.keySet(), harnessBases(plugins, workspace)));
	}

	/**
	 * Checks whether the serving owner can launch each peer that successfully probed its loader.
	 *
	 * @param observed the harness evidence
	 * @throws CommandRefusedException if a peer cannot launch through the owner
	 */
	private void verifyTrialRoutes(Map<Harness, HarnessMetadata> observed) throws CommandRefusedException
	{
		for (HarnessMetadata metadata : observed.values())
		{
			if (metadata.harness() != scope.harness())
				requirePeerPort(metadata);
		}
	}

	/**
	 * Observes loader and profile evidence for each selected harness, or names the harness that cannot run.
	 *
	 * @param root the project root
	 * @param staged the existing staged source
	 * @param target the project-relative target
	 * @param selected the requested evaluation harnesses
	 * @param plugins the pinned plugin bases the harness will install, with absent keys meaning no plugins
	 * @return the harness reports
	 * @throws CommandRefusedException if a report cannot be read or its harness does not load the target
	 * @throws InterruptedException if the command is interrupted waiting for a harness
	 */
	private Map<Harness, HarnessMetadata> harnessReports(Path root, Path staged, Path target, Set<Harness> selected,
		Map<Harness, List<PluginBase>> plugins)
		throws CommandRefusedException, InterruptedException
	{
		Map<Harness, HarnessMetadata> observed = new EnumMap<>(Harness.class);
		for (Harness harness : new TreeSet<>(selected))
		{
			HarnessMetadata metadata;
			try
			{
				List<PluginBase> bases = plugins.getOrDefault(harness, List.of());
				if (harness == scope.harness())
					metadata = HarnessInfo.inspect(scope, root, staged, target, bases);
				else
					metadata = scope.peerHarnessMetadata(harness, root, staged, target, bases);
			}
			catch (IOException e)
			{
				throw harnessUnavailable(harness, e.getMessage(), e);
			}
			if (metadata.refusal().isPresent())
				throw new CommandRefusedException(metadata.refusal().get(), null,
					CommandRefusedException.Reason.HARNESS_UNAVAILABLE);
			List<UnreachableReference> unreachable = metadata.observations().map(HarnessObservations::unreachable).
				orElse(List.of());
			if (!unreachable.isEmpty())
				throw harnessUnavailable(harness, unreachableNotice(unreachable), null);
			observed.put(harness, metadata);
		}
		return observed;
	}

	/**
	 * Returns the peer's installed trial route without launching a session.
	 *
	 * @param metadata the peer observation
	 * @return the trial port
	 * @throws CommandRefusedException if the owner cannot dispatch to this harness
	 */
	private SessionPort requirePeerPort(HarnessMetadata metadata) throws CommandRefusedException
	{
		Harness harness = metadata.harness();
		try
		{
			return scope.peerTrialSessions(harness, metadata);
		}
		catch (IOException e)
		{
			throw harnessUnavailable(harness, e.getMessage(), e);
		}
	}

	/**
	 * Reports why a particular harness cannot participate.
	 *
	 * @param harness the unavailable harness
	 * @param reason what prevented evaluation
	 * @param cause the underlying exception
	 * @return the typed refusal
	 */
	private static CommandRefusedException harnessUnavailable(Harness harness, String reason, Exception cause)
	{
		return new CommandRefusedException("Could not validate the " + harness.productName() + " harness. " +
			reason, cause, CommandRefusedException.Reason.HARNESS_UNAVAILABLE);
	}

	/**
	 * Lists the selected harnesses in command-name order.
	 *
	 * @param harnesses the selected harnesses
	 * @return their command names
	 */
	private static String harnessNames(Set<Harness> harnesses)
	{
		return harnesses.stream().map(Harness::commandName).sorted().collect(Collectors.joining(", "));
	}

	/**
	 * Refuses a resume that names a goal or a file of extra permissions that differs from what the campaign recorded.
	 *
	 * @param header the campaign's header
	 * @param goal the goal that the command names, or {@code null} if it names none
	 * @param extraPermissions the file of extra permissions that the command names, or {@code null} if it names none
	 * @throws CommandRefusedException if the goal differs from the campaign's, or the file is missing or invalid, or
	 *   holds permissions that differ from the campaign's; the message names the goals and the added and removed
	 *   writes and hosts, and says to stop the campaign and start a new one
	 */
	private void requireUnchangedInputs(Header header, String goal, Path extraPermissions)
		throws CommandRefusedException
	{
		List<String> differences = inputDifferences(header, goal, extraPermissions);
		if (differences.isEmpty())
			return;
		throw new CommandRefusedException(String.join("\n", differences) + "\nA campaign keeps the goal and the " +
			"extra permissions it started with. To use these instead, run `stop " + header.id() + "`, then run " +
			"`start` again to start a new campaign with them. To continue this campaign, run `start` without them.");
	}

	/**
	 * Describes how the goal and the file of extra permissions that a command names differ from what a campaign
	 * recorded.
	 *
	 * @param header the campaign's header
	 * @param goal the goal that the command names, or {@code null} if it names none
	 * @param extraPermissions the file of extra permissions that the command names, or {@code null} if it names none
	 * @return a sentence for each difference, which names the goals or the added and removed writes and hosts, or an
	 *   empty list if the command names nothing that differs
	 * @throws CommandRefusedException if the file is missing or invalid
	 */
	private List<String> inputDifferences(Header header, String goal, Path extraPermissions)
		throws CommandRefusedException
	{
		List<String> differences = new ArrayList<>();
		if (goal != null && !goal.equals(header.goal()))
		{
			String recorded = "no goal";
			if (header.goal() != null)
				recorded = "the goal \"" + header.goal() + "\"";
			differences.add("Campaign " + header.id() + " was started with " + recorded + ", but `start` names the " +
				"goal \"" + goal + "\".");
		}
		if (extraPermissions != null)
		{
			ExtraPermissions recorded = header.extraPermissions();
			ExtraPermissions named = readExtraPermissions(extraPermissions);
			Set<Path> addedWrites = new TreeSet<>(named.writes());
			addedWrites.removeAll(recorded.writes());
			Set<Path> removedWrites = new TreeSet<>(recorded.writes());
			removedWrites.removeAll(named.writes());
			Set<String> addedHosts = new TreeSet<>(named.hosts());
			addedHosts.removeAll(recorded.hosts());
			Set<String> removedHosts = new TreeSet<>(recorded.hosts());
			removedHosts.removeAll(named.hosts());
			if (!addedWrites.isEmpty() || !removedWrites.isEmpty() || !addedHosts.isEmpty() || !removedHosts.isEmpty())
			{
				StringBuilder difference = new StringBuilder("The file ").append(extraPermissions).
					append(" names extra permissions that differ from those of campaign ").append(header.id()).append('.');
				if (!addedWrites.isEmpty() || !addedHosts.isEmpty())
					difference.append(" It adds ").append(describeEntries(addedWrites, addedHosts)).append('.');
				if (!removedWrites.isEmpty() || !removedHosts.isEmpty())
					difference.append(" It removes ").append(describeEntries(removedWrites, removedHosts)).append('.');
				differences.add(difference.toString());
			}
		}
		return differences;
	}

	/**
	 * Describes writes and hosts for a message.
	 *
	 * @param writes the writes
	 * @param hosts the hosts
	 * @return the writes and then the hosts, each kind introduced by its name and omitted when empty
	 */
	private static String describeEntries(Set<Path> writes, Set<String> hosts)
	{
		List<String> parts = new ArrayList<>();
		if (!writes.isEmpty())
			parts.add("the writes " + writes.stream().map(Path::toString).collect(Collectors.joining(", ")));
		if (!hosts.isEmpty())
			parts.add("the hosts " + String.join(", ", hosts));
		return String.join(" and ", parts);
	}

	/**
	 * Returns the header of every campaign of every session of the project.
	 *
	 * @return each header with the session that started its campaign
	 * @throws CommandRefusedException if the environment names no host session
	 * @throws IOException if the campaigns cannot be listed
	 */
	private List<Registry.OwnedHeader> headers() throws CommandRefusedException, IOException
	{
		SessionDirectory host = scope.sessionDirectory();
		List<Registry.OwnedHeader> headers = new ArrayList<>();
		for (Header header : scope.store().listHeaders())
			headers.add(new Registry.OwnedHeader(host.sessionId(), header));
		for (Map.Entry<String, Path> session : host.campaignsBySession().entrySet())
		{
			if (session.getKey().equals(host.sessionId()))
				continue;
			for (Header header : new FileCampaignStore(session.getValue(), scope.projectRoot(), scope.json(),
				scope.fileReplacer()).listHeaders())
			{
				headers.add(new Registry.OwnedHeader(session.getKey(), header));
			}
		}
		return headers;
	}

	/**
	 * Refuses a prompt system that refers to a file that trials cannot receive, such as an import of a missing file,
	 * because its trials would silently run without that file.
	 *
	 * @param root the project root
	 * @throws CommandRefusedException if the prompt system refers to such a file; the message names each reference
	 * @throws IOException if a prompt file cannot be read
	 */
	private void requireReachableReferences(Path root) throws CommandRefusedException, IOException
	{
		List<UnreachableReference> unreachable = scope.sessions().loadedSources(root, List.of()).unreachable();
		if (!unreachable.isEmpty())
			throw new CommandRefusedException(unreachableNotice(unreachable));
	}

	/**
	 * Describes the source references that would disappear from trials.
	 *
	 * @param unreachable the unsupported references
	 * @return the refusal text
	 */
	private static String unreachableNotice(List<UnreachableReference> unreachable)
	{
		StringJoiner message = new StringJoiner("\n", "Trials receive only the project's files, so they cannot " +
			"receive these files that the prompt system refers to:\n",
			"\nMove each file into the project, or remove the reference, then run `start` again.");
		for (UnreachableReference reference : unreachable)
			message.add("- " + reference.describe());
		return message.toString();
	}

	/**
	 * Refuses a target that lies outside the project or is the project itself.
	 *
	 * @param root the project root
	 * @param target the absolute target
	 * @throws CommandRefusedException if the target does not lie inside the project
	 */
	private static void requireInsideProject(Path root, Path target) throws CommandRefusedException
	{
		if (!target.startsWith(root) || target.equals(root))
			throw new CommandRefusedException("The target must be inside the project " + root + ": " + target);
	}

	/**
	 * Runs a command's body after completing the removals that earlier commands started, and adds a warning for each
	 * removal that fails to the body's result or refusal, after the notice about the project's {@code .gitignore}
	 * when opening the session's CAT session directory created it and changed that file or could not.
	 *
	 * @param <E> the exception that the body throws besides refusals and I/O failures
	 * @param body the command's body
	 * @return the body's result, with the notices that the removals and the body added
	 * @throws CommandRefusedException if the body refuses the command; its message ends with the warnings
	 * @throws IOException if the campaigns cannot be listed or the body fails
	 * @throws E if the body throws it
	 */
	private <E extends Exception> CommandResult withCleanup(Body<E> body) throws CommandRefusedException, IOException, E
	{
		List<String> notices = new ArrayList<>(cleanup().resume());
		CommandResult result;
		try
		{
			result = body.run(notices);
		}
		catch (RegressionScenarios.CheckoutRepairException e)
		{
			scope.takeIgnoreNotice().ifPresent(notice -> notices.add(0, notice));
			String message = e.getMessage();
			if (!notices.isEmpty())
				message += "\n" + String.join("\n", notices);
			throw new CommandRefusedException(message, e);
		}
		catch (CommandRefusedException e)
		{
			scope.takeIgnoreNotice().ifPresent(notice -> notices.add(0, notice));
			if (notices.isEmpty())
				throw e;
			throw e.withNotices(notices);
		}
		scope.takeIgnoreNotice().ifPresent(notice -> notices.add(0, notice));
		return result.withNotices(notices);
	}

	/**
	 * Runs a command that changes a campaign, and adds the campaign's current decision to a refusal that is a state
	 * conflict, so that the host agent that sent a command which no longer applies follows what the campaign permits
	 * now instead of an earlier result. The decision is read as {@code status} reads it, after the command released
	 * the campaign.
	 *
	 * @param <E> the exception that the command throws besides refusals and I/O failures
	 * @param subject the campaign's identifier, or the target of {@code start}
	 * @param command the command
	 * @return the command's result
	 * @throws CommandRefusedException if the command is refused; the refusal carries the current decision of the
	 *   campaign if it is a state conflict and the subject names a campaign that this session can read
	 * @throws IOException if the command fails
	 * @throws E if the command throws it
	 */
	private <E extends Exception> CommandResult withCurrentDecision(String subject, Refusable<E> command)
		throws CommandRefusedException, IOException, E
	{
		try
		{
			return command.run();
		}
		catch (CommandRefusedException e)
		{
			// After any other refusal, such as a request server that does not run, the campaign is as the host agent
			// last saw it and still permits the refused command; its decision would send the host agent back to a
			// command that is refused again for the same reason
			if (!e.isStateConflict())
				throw e;
			Optional<CommandResult> current = currentDecision(subject, e);
			if (current.isEmpty())
				throw e;
			throw e.withCurrent(current.get());
		}
	}

	/**
	 * Reads the current decision of the campaign that a refused command named.
	 *
	 * @param subject the campaign's identifier, or the target of {@code start}
	 * @param refusal the refusal, which receives the reason if the campaign cannot be read
	 * @return the campaign's status, or empty if the subject names no campaign that this session can read
	 */
	private Optional<CommandResult> currentDecision(String subject, CommandRefusedException refusal)
	{
		try
		{
			CommandResult current = statusBody(subject);
			if (current.status() == null && current.backgroundResult() == null)
				return Optional.empty();
			return Optional.of(current);
		}
		catch (CommandRefusedException | IOException | InvalidPathException unreadable)
		{
			refusal.addSuppressed(unreadable);
			return Optional.empty();
		}
	}

	/**
	 * A command that may be refused.
	 *
	 * @param <E> the exception that the command throws besides refusals and I/O failures
	 */
	@FunctionalInterface
	private interface Refusable<E extends Exception>
	{
		/**
		 * Runs the command.
		 *
		 * @return the result
		 * @throws CommandRefusedException if the command is refused
		 * @throws IOException if the command fails
		 * @throws E if the command throws it
		 */
		CommandResult run() throws CommandRefusedException, IOException, E;
	}

	/**
	 * The body of a command, which runs after the removals that earlier commands started.
	 *
	 * @param <E> the exception that the body throws besides refusals and I/O failures
	 */
	@FunctionalInterface
	private interface Body<E extends Exception>
	{
		/**
		 * Runs the body.
		 *
		 * @param notices receives the lines that follow the result's summary
		 * @return the result
		 * @throws CommandRefusedException if the command is refused
		 * @throws IOException if the command fails
		 * @throws E if the command throws it
		 */
		CommandResult run(List<String> notices) throws CommandRefusedException, IOException, E;
	}

	/**
	 * Adds the notice that describes what ending a campaign did to its files.
	 *
	 * @param removal what the ending did
	 * @param notices receives the notice
	 */
	private static void noticeOf(Cleanup.Removal removal, List<String> notices)
	{
		switch (removal)
		{
			case Cleanup.Removal.Removed removed ->
			{
				notices.add("Removed the campaign's files from " + SessionDirectory.ROOT + "/.");
				for (Path slot : removed.stuckSlots())
				{
					String stuck = StuckSlots.notice(slot);
					if (!notices.contains(stuck))
						notices.add(stuck);
				}
			}
			case Cleanup.Removal.Failed failed -> notices.add(failed.warning());
			case Cleanup.Removal.Kept _, Cleanup.Removal.Deferred _ ->
			{
				// The files stay, or another process holds the lock and a later command removes them silently
			}
		}
	}

	/**
	 * Returns the refusal for a campaign that another session or the other harness started.
	 *
	 * @param owner the campaign and the session that started it
	 * @return the exception to throw
	 * @throws CommandRefusedException if the environment names no host session
	 * @throws IOException if the host session's CAT session directory cannot be opened
	 */
	private CommandRefusedException refused(Registry.OwnedHeader owner) throws CommandRefusedException, IOException
	{
		Header header = owner.header();
		if (!owner.sessionId().equals(scope.sessionDirectory().sessionId()))
		{
			return CommandRefusedException.stateConflict("Campaign " + header.id() + " for " + header.target() + " " +
				ownership(owner) + " Use `status " + header.id() + "` to read it from here.");
		}
		String harness = header.harness().commandName();
		return CommandRefusedException.stateConflict("Campaign " + header.id() + " for " + header.target() +
			" was started by " + harness + " and can only be resumed there. Use `status " + header.id() +
			"` to read it from here.");
	}

	/**
	 * Describes which session owns a campaign and how to resume it.
	 *
	 * @param owner the campaign and the session that started it
	 * @return the sentences that name the session and the command that resumes it
	 */
	private static String ownership(Registry.OwnedHeader owner)
	{
		Harness harness = owner.header().harness();
		return "belongs to " + harness.commandName() + " session " + owner.sessionId() +
			", and only that session can run, change or deliver it. Resume that session with `" +
			harness.resumeCommand(owner.sessionId()) + "` to continue the campaign.";
	}

	/**
	 * Refuses a campaign that is active, confirmed and not waiting for a revised contract, when an evaluated assertion
	 * of a requested harness has no valid evaluator setting, because the contract records none for it or the setting is
	 * stale. CAT does not evaluate such an assertion, so no command runs or reports the campaign until the user asks for
	 * a revision, which runs evaluator selection for it, or stops the campaign. A new campaign never has this state,
	 * because confirmation runs evaluator selection. When the campaign was started by the other harness, the message
	 * says where the user can run the choices that it offers.
	 *
	 * @param campaign the campaign
	 * @throws CommandRefusedException if the campaign is active, confirmed, not waiting for a revised contract, and an
	 *   evaluated assertion of a requested harness has no valid evaluator setting
	 * @throws IOException if the thread is interrupted while an evaluator agent is resolved
	 */
	private void requireEvaluatorSettings(Campaign campaign) throws CommandRefusedException, IOException
	{
		requireEvaluatorSettings(campaign, startedByOtherHarness(campaign));
	}

	/**
	 * Refuses a campaign that is active, confirmed and not waiting for a revised contract, when an evaluated assertion
	 * of a requested harness has no valid evaluator setting.
	 *
	 * @param campaign the campaign
	 * @param owner the sentences that say who owns the campaign and where to run the choices that the message offers,
	 *   or empty if this session owns the campaign
	 * @throws CommandRefusedException if the campaign is active, confirmed, not waiting for a revised contract, and an
	 *   evaluated assertion of a requested harness has no valid evaluator setting
	 * @throws IOException if the thread is interrupted while an evaluator agent is resolved
	 */
	private void requireEvaluatorSettings(Campaign campaign, Optional<String> owner)
		throws CommandRefusedException, IOException
	{
		Optional<String> refusal = evaluatorSettingRefusal(campaign, owner);
		if (refusal.isPresent())
			throw new CommandRefusedException(refusal.get());
	}

	/**
	 * Returns the refusal of a campaign that is active, confirmed and not waiting for a revised contract, when an
	 * evaluated assertion of a requested harness has no valid evaluator setting.
	 *
	 * @param campaign the campaign
	 * @param owner the sentences that say who owns the campaign and where to run the choices that the message offers,
	 *   or empty if this session owns the campaign
	 * @return the message, or empty if the campaign is not refused
	 * @throws IOException if the thread is interrupted while an evaluator agent is resolved
	 */
	private Optional<String> evaluatorSettingRefusal(Campaign campaign, Optional<String> owner) throws IOException
	{
		if (campaign.lifecycle() != Lifecycle.ACTIVE || !campaign.isConfirmed() || campaign.revisionRequested())
			return Optional.empty();
		boolean evaluates = campaign.contract().tests().stream().anyMatch(test -> !test.evaluatedAssertions().isEmpty());
		if (!evaluates)
			return Optional.empty();
		Map<Harness, Map<String, AssertionEvaluatorTierResolution>> current = currentEvaluators(campaign);
		if (owner.isEmpty())
			return EvaluatorSettingRefusal.message(campaign, current);
		return EvaluatorSettingRefusal.message(campaign, current, owner.get());
	}

	/**
	 * Describes where the choices of a campaign that the other harness started can be run.
	 *
	 * @param campaign the campaign
	 * @return the sentence that names the harness that started the campaign, or empty if this command's harness did
	 */
	private Optional<String> startedByOtherHarness(Campaign campaign)
	{
		Harness started = campaign.header().harness();
		if (started == scope.harness())
			return Optional.empty();
		return Optional.of("Campaign " + campaign.header().id() + " was started by " + started.commandName() +
			" and can only be resumed there.");
	}

	/**
	 * Refuses a choice that would let a command run a confirmed campaign that has an evaluated assertion with no valid
	 * evaluator setting, before the choice is recorded.
	 *
	 * @param campaign the campaign before the choice
	 * @param choice the choice
	 * @throws CommandRefusedException if the campaign after the choice is active, confirmed, not waiting for a revised
	 *   contract, and an evaluated assertion of a requested harness has no valid evaluator setting
	 * @throws IOException if the thread is interrupted while an evaluator agent is resolved
	 */
	private void requireSettingsAfterChoice(Campaign campaign, CampaignEvent.Choose choice)
		throws CommandRefusedException, IOException
	{
		Campaign chosen;
		try
		{
			chosen = Transitions.apply(campaign, choice);
		}
		catch (IllegalStateException | IllegalArgumentException _)
		{
			// The command refuses a choice that the campaign does not offer when it applies the choice
			return;
		}
		requireEvaluatorSettings(chosen);
	}

	/**
	 * Resumes a campaign that this harness started. A cancelled campaign stays cancelled: the result reports it, names
	 * it and tells the user to choose its resume, and nothing is presented or started.
	 *
	 * @param root the project root
	 * @param store the store
	 * @param header the campaign's header
	 * @param sliceStart when the command started, which bounds the guard pilot that the command runs
	 * @return the result
	 * @throws CommandRefusedException if the campaign cannot be shown, or its trial plugins are unrecorded and cannot
	 *   be built, copied or mapped
	 * @throws IOException if the store or the workspace fails
	 * @throws InterruptedException if the thread is interrupted while it waits for a session or a build
	 */
	private CommandResult resume(Path root, CampaignStore store, Header header, Instant sliceStart)
		throws CommandRefusedException, IOException, InterruptedException
	{
		Campaign campaign = require(store, header.id(), true);
		if (campaign.lifecycle() == Lifecycle.CANCELLED)
		{
			String id = header.id();
			return report(root, campaign, null, "The campaign " + id + " was cancelled, so start did not continue " +
				"it. To continue it, run `decide " + id + " " + new ChoiceItem(Choice.RESUME, 0, false, 0).id() + "`.");
		}
		requireEvaluatorSettings(campaign);
		if (campaign.pending() instanceof PendingDecision.AssertionCheckFailure)
			return report(root, campaign, null, assertionChecksPaused(campaign.header().id()));
		if (campaign.pending() instanceof PendingDecision.PilotFailure)
			return report(root, campaign, null, pilotPausedNotice(campaign));
		if (campaign.pending() instanceof PendingDecision.LintPaused)
			return report(root, campaign, null, lintPausedNotice(campaign));
		if (campaign.pending() instanceof PendingDecision.PromptCertificationUnavailable && !campaign.isConfirmed())
			return report(root, campaign, null, unavailableNotice(campaign));
		if (campaign.pending() instanceof PendingDecision.ContractRevision revision &&
			(!revision.failure().isEmpty() || authorDraft(campaign).read().isEmpty()))
		{
			return report(root, campaign, null, revisionPausedNotice(campaign));
		}
		if (campaign.isConfirmed() && !campaign.revisionRequested())
			return report(root, campaign, null, null);
		try (CampaignLock _ = lock(header.id()))
		{
			return resumeHeld(root, store, require(store, header.id(), true), sliceStart);
		}
	}

	/**
	 * Resumes a campaign whose write lock this command holds and that waits for a confirmed contract.
	 *
	 * @param root the project root
	 * @param store the store
	 * @param campaign the campaign
	 * @param sliceStart when the command started, which bounds the guard pilot that the command runs
	 * @return the result
	 * @throws CommandRefusedException if the campaign cannot be shown, or its trial plugins are unrecorded and cannot
	 *   be built, copied or mapped
	 * @throws IOException if the store or the workspace fails
	 * @throws InterruptedException if the thread is interrupted while it waits for a session or a build
	 */
	private CommandResult resumeHeld(Path root, CampaignStore store, Campaign campaign, Instant sliceStart)
		throws CommandRefusedException, IOException, InterruptedException
	{
		if (campaign.pending() instanceof PendingDecision.AssertionCheckFailure)
			return report(root, campaign, null, assertionChecksPaused(campaign.header().id()));
		ForkView fork = openFork(root, campaign);
		verifyHarnessConditions(root, campaign, fork);
		// A build that failed left the trial plugins unrecorded, so start builds them again
		if (campaign.plugins().isEmpty() && campaign.harnessPlugins().isEmpty())
		{
			List<PromptConfiguration.ConfiguredPlugin> configured = List.of();
			if (campaign.header().evaluationHarnesses().equals(Set.of(scope.harness())))
				configured = configuredPlugins(root, relativeTarget(campaign));
			campaign = withTrialPlugins(root, store, campaign, fork, configured);
		}
		Optional<DerivedProposal> stored;
		try
		{
			stored = validatedProposal(root, campaign);
		}
		catch (InvalidProposalException e)
		{
			// A proposal that no longer validates against the project cannot be confirmed or revised, so only a new
			// derivation lets the campaign continue
			CommandResult derived = derive(root, store, campaign, fork, null, null, sliceStart);
			String message = "The stored proposal no longer validates against the project, so the contract author " +
				"derived a new one. The stored proposal's problems: " + String.join("; ", e.problems());
			if (derived.message() != null)
				message += "\n" + derived.message();
			return new CommandResult(derived.status(), derived.harness(), derived.proposalFile(), derived.delivery(),
				message);
		}
		if (stored.isPresent())
		{
			DerivedProposal previous = stored.orElseThrow();
			AuthorDraftFile.Saved saved = authorDraft(campaign).read().orElse(null);
			if (saved != null && !saved.feedback().isEmpty() &&
				saved.operation().equals(authorOperation(campaign, previous, "derive", saved.feedback())))
			{
				if (campaign.pending() instanceof PendingDecision.ContractRevision)
					return deriveRevision(root, store, campaign.header().id(), fork, previous, saved.feedback(), sliceStart);
				return derive(root, store, campaign, fork, previous, saved.feedback(), sliceStart);
			}
			// A kept result of the repair round that is due stays, so that the round replays it
			if (saved != null && saved.claim().isEmpty() && !campaign.isConfirmed() &&
				!isDueRound(store, campaign, previous, saved))
			{
				authorDraft(campaign).delete();
			}
			return present(root, store, campaign, fork, previous, sliceStart);
		}
		return derive(root, store, campaign, fork, null, null, sliceStart);
	}

	/**
	 * Returns whether a kept contract author result belongs to the lint repair round that is due for a proposal.
	 *
	 * @param store    the store
	 * @param campaign the campaign
	 * @param proposal the stored proposal
	 * @param saved    the kept result
	 * @return {@code true} if the round's session kept it
	 * @throws IOException if the lint state cannot be read
	 */
	private boolean isDueRound(CampaignStore store, Campaign campaign, DerivedProposal proposal,
		AuthorDraftFile.Saved saved) throws IOException
	{
		Optional<LintState> lint = store.readLintState(campaign.header().id());
		if (lint.isEmpty())
			return false;
		String round = Integer.toString(lint.get().repair().nextRound());
		return saved.operation().equals(authorOperation(campaign, proposal, LintFlow.REPAIR_SESSION, round));
	}

	/**
	 * Creates a campaign and derives its first proposal.
	 *
	 * @param root the project root
	 * @param store the store
	 * @param target the canonical target
	 * @param ceiling the maximum simultaneous nested sessions of the new campaign
	 * @param goal what the user wants the target to achieve, or {@code null} if the user stated no goal
	 * @param extraPermissions the file that lists the writes and hosts that the campaign's sessions need beyond their
	 *   own, or {@code null} if the user named none
	 * @param harnesses the validated evaluation harnesses
	 * @param sliceStart when the command started, which bounds the guard pilot that the command runs
	 * @param superseded the cancelled campaign that the new campaign replaces, which is closed before the new
	 *   campaign is stored, or {@code null} if it replaces none
	 * @return the result
	 * @throws CommandRefusedException if the file of extra permissions is missing or invalid, the prompt test
	 *   configuration is missing or invalid, the base worktree has uncommitted changes, or the trial plugins cannot be
	 *   built, copied or mapped
	 * @throws IOException if the store, the workspace or a session fails
	 * @throws InterruptedException if the thread is interrupted while it waits for a session or a build
	 */
	private CommandResult create(Path root, CampaignStore store, Path target, int ceiling, String goal,
		Path extraPermissions, Set<Harness> harnesses, Instant sliceStart, Header superseded)
		throws CommandRefusedException, IOException, InterruptedException
	{
		ExtraPermissions extra = readExtraPermissions(extraPermissions);
		String id = ID_TIME.format(scope.clock().instant()) + "-" +
			HexFormat.of().toHexDigits(scope.random().nextInt()).substring(Integer.BYTES * 2 - RANDOM_ID_DIGITS);
		Path directory = campaignDirectory(id);
		Path relative = root.relativize(target);
		// The configuration and the prompt system's references are checked before anything is created, so a refusal
		// leaves nothing behind
		List<PromptConfiguration.ConfiguredPlugin> configured = List.of();
		if (harnesses.equals(Set.of(scope.harness())))
		{
			configured = configuredPlugins(root, relative);
			requireReachableReferences(root);
		}
		ForkInputs inputs = prepareFork(root, directory, relative, harnesses);
		ForkView fork = inputs.fork();
		CommandResult result;
		boolean recorded = false;
		try
		{
			// The fork creates the campaign's directory, which holds the lock file
			try (CampaignLock _ = lock(id))
			{
				FileInventory inventory = fork.inventory();
				Overlay incumbent = Overlay.of(inventory);
				new FileCandidateOverlays(directory, inventory, scope.json(), scope.fileReplacer()).save(incumbent);
				Header header = new Header(id, root, target, scope.harness(), Lifecycle.ACTIVE, goal, extra, harnesses);
				MeasurementIdentity identity = campaignEnvironment();
				if (harnesses.equals(Set.of(scope.harness())))
					identity = environment(inventory::entry);
				// The new campaign is stored next, so the target never holds two resumable campaigns
				if (superseded != null)
					closeSuperseded(superseded.id());
				Campaign campaign = Campaign.start(header, ceiling, incumbent.identity(), identity);
				if (inputs.plugins().isEmpty())
				{
					store.replaceSnapshot(campaign);
					campaign = withTrialPlugins(root, store, campaign, fork, configured);
				}
				else
				{
					campaign = withPreparedPlugins(campaign, fork.workspace(), inputs.plugins());
					store.replaceSnapshot(campaign);
				}
				recorded = true;
				result = derive(root, store, campaign, fork, null, null, sliceStart);
			}
		}
		catch (CommandRefusedException | IOException | InterruptedException e)
		{
			// The lock is released, so the campaign's directory can go. A campaign whose plugins are recorded stays.
			if (!recorded)
				undoStart(root, directory, e);
			throw e;
		}
		if (fork.ignoreNotice().isEmpty())
			return result;
		String message = fork.ignoreNotice().get();
		if (result.message() != null)
			message += "\n" + result.message();
		return new CommandResult(result.status(), result.harness(), result.proposalFile(), result.delivery(), message);
	}

	/**
	 * Validates shared inputs in a disposable workspace, then creates the campaign fork and verifies its copies.
	 *
	 * @param root the project root
	 * @param directory the intended campaign directory
	 * @param target the project-relative target
	 * @param harnesses the selected scope
	 * @return the prepared fork and any harness-specific plugins
	 * @throws CommandRefusedException if the fork or a shared harness is unavailable
	 * @throws IOException if a worktree or a plugin base cannot be created or read
	 * @throws InterruptedException if a plugin build or a peer probe is interrupted
	 */
	private ForkInputs prepareFork(Path root, Path directory, Path target, Set<Harness> harnesses)
		throws CommandRefusedException, IOException, InterruptedException
	{
		try (TemporaryDirectories temporary = new TemporaryDirectories())
		{
			Optional<ForkInputs> prepared = prepareStart(root, target, harnesses, temporary);
			scope.createdSessionDirectory();
			ForkView fork;
			try
			{
				fork = scope.forks().create(root, directory, Set.of(target));
			}
			catch (WorkspaceException e)
			{
				throw new CommandRefusedException(e.getMessage(), e);
			}
			if (harnesses.equals(Set.of(scope.harness())))
				return new ForkInputs(fork, Map.of());
			try
			{
				return new ForkInputs(fork, installPreparedPlugins(root, target, prepared, fork, harnesses));
			}
			catch (CommandRefusedException | IOException | InterruptedException e)
			{
				undoStart(root, directory, e);
				throw e;
			}
		}
	}

	/**
	 * Undoes a start that failed after it created its fork: removes the optimization worktree and its registration, and
	 * deletes the campaign's directory.
	 *
	 * @param root the project root
	 * @param directory the campaign's directory
	 * @param failure the failure that ended the start, which receives a failure of the undo as a suppressed one
	 */
	private void undoStart(Path root, Path directory, Exception failure)
	{
		try
		{
			scope.forks().remove(root, directory);
			TemporaryDirectories.deleteRecursively(directory);
		}
		catch (IOException cleanup)
		{
			failure.addSuppressed(cleanup);
		}
	}

	/**
	 * Transfers the validated frozen bases into the final campaign and checks them against its staged project.
	 *
	 * @param root the project root
	 * @param target the project-relative target
	 * @param prepared the provisional fork and its pinned bases, empty for plugin-free evaluation
	 * @param fork the final fork
	 * @param harnesses the selected scope
	 * @return the ordered, frozen plugins for each selected harness
	 * @throws CommandRefusedException if the project changed or the final sources do not load the target
	 * @throws IOException if the bases or staged sources cannot be read or written
	 * @throws InterruptedException if a harness probe is interrupted
	 */
	private Map<Harness, List<TrialPlugin>> installPreparedPlugins(Path root, Path target,
		Optional<ForkInputs> prepared, ForkView fork, Set<Harness> harnesses)
		throws CommandRefusedException, IOException, InterruptedException
	{
		if (prepared.isEmpty())
		{
			Map<Harness, List<TrialPlugin>> empty = new EnumMap<>(Harness.class);
			for (Harness harness : harnesses)
				empty.put(harness, List.of());
			verifyPreparedHarnesses(root, target, fork, empty);
			return empty;
		}
		ForkInputs inputs = prepared.get();
		verifyPublicationInventory(inputs.fork(), fork);
		WorkspacePort workspace = fork.workspace();
		for (List<TrialPlugin> plugins : inputs.plugins().values())
		{
			for (TrialPlugin plugin : plugins)
			{
				String digest = plugin.baseDigest();
				String copied = workspace.copyPluginBase(inputs.fork().workspace().pluginBase(digest));
				if (!copied.equals(digest))
					throw new IOException("The prepared trial plugin " + plugin.name() + " changed while it was copied");
			}
		}
		verifyPreparedHarnesses(root, target, fork, inputs.plugins());
		return inputs.plugins();
	}

	/**
	 * Requires the production fork to match the provisional source that built the plugins, allowing exactly the
	 * generated session ignore entry that creation may append.
	 *
	 * @param prepared the verified source
	 * @param created the production fork
	 * @throws IOException if the original ignore file cannot be read
	 * @throws CommandRefusedException if the fork now contains different user files
	 */
	private static void verifyPublicationInventory(ForkView prepared, ForkView created)
		throws IOException, CommandRefusedException
	{
		FileInventory inventory = prepared.inventory();
		if (inventory.equals(created.inventory()))
			return;
		Map<Path, FileEntry> expected = new HashMap<>(inventory.entries());
		Path ignore = Path.of(SessionIgnore.FILE_NAME);
		if (expected.get(ignore) instanceof FileEntry.RegularFile original)
		{
			byte[] content = prepared.workspace().readFile(Overlay.of(inventory), ignore).orElseThrow().bytes();
			String suffix = SessionIgnore.BLOCK;
			if (content.length > 0 && content[content.length - 1] != '\n')
				suffix = "\n" + suffix;
			byte[] addition = suffix.getBytes(StandardCharsets.UTF_8);
			byte[] combined = Arrays.copyOf(content, content.length + addition.length);
			System.arraycopy(addition, 0, combined, content.length, addition.length);
			expected.put(ignore, new FileEntry.RegularFile(Sha256.of(combined), original.permissions()));
		}
		if (!expected.equals(created.inventory().entries()))
			throw new CommandRefusedException("The project changed while CAT prepared the trial plugins. Run start again.");
	}

	/**
	 * Reads the file of extra permissions that a new campaign's user named.
	 *
	 * @param file the file, relative to the working directory, or {@code null} if the user named none
	 * @return the permissions, or {@link ExtraPermissions#NONE} if the user named no file
	 * @throws CommandRefusedException if the file does not exist, cannot be read or is not valid; the message names the
	 *   file and the problem
	 */
	private ExtraPermissions readExtraPermissions(Path file) throws CommandRefusedException
	{
		if (file == null)
			return ExtraPermissions.NONE;
		try
		{
			return ExtraPermissions.read(scope.json(), scope.directory().resolve(file));
		}
		catch (IOException e)
		{
			throw new CommandRefusedException(e.getMessage() + ". Fix the file named by " + ExtraPermissions.OPTION +
				", or leave the option out, then run `start` again.", e);
		}
	}

	/**
	 * Returns the session port that starts a campaign's sessions with the permissions that its user asked for.
	 *
	 * @param campaign the campaign
	 * @return the port
	 * @throws IOException if the port cannot be created
	 */
	private SessionPort sessions(Campaign campaign) throws IOException
	{
		return new ExtraPermissionSessions(scope.sessions(), campaign.header().extraPermissions(), scope.roleAgents(),
			tiers(campaign));
	}

	/**
	 * Returns the session port that starts a campaign's sessions like {@link #sessions(Campaign)} and writes a usage
	 * record for each session that it starts, for a command that starts sessions outside the driver.
	 *
	 * @param campaign the campaign
	 * @param store the store that holds the campaign's usage records
	 * @param stage the stage that the sessions belong to
	 * @return the port
	 * @throws IOException if the port cannot be created
	 */
	private RecordedSessions recordedSessions(Campaign campaign, CampaignStore store, OptimizationStage stage)
		throws IOException
	{
		return new RecordedSessions(sessions(campaign), new SessionUsageRecorder(store, campaign.header().id()),
			campaign.header().harness(), stage);
	}

	/**
	 * Returns the tiers that a campaign's assertion linter and trial failure classifier run at: the tiers that the
	 * bundled tier mapping gives to their problem types, and {@code high} for a problem type that it lacks.
	 *
	 * @param campaign the campaign
	 * @return the tiers
	 * @throws IOException if the campaign's store cannot be opened or the bundled tier mapping cannot be read
	 */
	private CampaignTiers tiers(Campaign campaign) throws IOException
	{
		CampaignStore store;
		try
		{
			store = scope.store();
		}
		catch (CommandRefusedException e)
		{
			throw new IOException(e.getMessage(), e);
		}
		return new CampaignTiers(scope.json(), scope.harness().commandName(), campaign.header().id(),
			scope.roleAgents(), scope.bundledTierMapping(), store);
	}

	/**
	 * Returns the directory that holds a campaign's files.
	 *
	 * @param id the campaign's identifier
	 * @return the directory, in the CAT session directory of the session that started the campaign
	 * @throws IOException if the host session's CAT session directory cannot be opened
	 */
	private Path campaignDirectory(String id) throws IOException
	{
		return FileCampaignStore.directory(campaignsOf(id), id);
	}

	/**
	 * Returns the directory that holds the campaigns of the session that started a campaign.
	 *
	 * @param id the campaign's identifier
	 * @return the directory
	 * @throws IOException if the host session's CAT session directory cannot be opened
	 */
	private Path campaignsOf(String id) throws IOException
	{
		Path other = otherSessionCampaigns.get(id);
		if (other != null)
			return other;
		try
		{
			return scope.sessionDirectory().campaigns();
		}
		catch (CommandRefusedException e)
		{
			throw new IOException(e.getMessage(), e);
		}
	}

	/**
	 * Returns the project's tuning store.
	 *
	 * @return the directory, which may not exist
	 * @throws IOException if the session's CAT session directory cannot be opened
	 */
	private Path tuningStore() throws IOException
	{
		try
		{
			return scope.sessionDirectory().tuningStore();
		}
		catch (CommandRefusedException e)
		{
			throw new IOException(e.getMessage(), e);
		}
	}

	/**
	 * Returns the directory that holds a campaign's held-out content.
	 *
	 * @param id the campaign's identifier
	 * @return the directory, in the CAT session directory of the session that started the campaign
	 * @throws IOException if the host session's CAT session directory cannot be opened
	 */
	private Path heldOutDirectory(String id) throws IOException
	{
		return FileCampaignStore.heldOutDirectory(campaignsOf(id), id);
	}

	/**
	 * Returns the file whose lock gives one process at a time the right to write a campaign.
	 *
	 * @param id the campaign's identifier
	 * @return the file, in the CAT session directory of the session that started the campaign
	 * @throws IOException if the host session's CAT session directory cannot be opened
	 */
	private Path lockFile(String id) throws IOException
	{
		return FileCampaignStore.lockFile(campaignsOf(id), id);
	}

	/**
	 * Takes a campaign's write lock for a command that changes the campaign.
	 *
	 * @param id the campaign's identifier
	 * @return the lock, which the caller releases
	 * @throws CommandRefusedException if another process holds the lock
	 * @throws IOException if the lock file cannot be created or locking fails
	 */
	private CampaignLock lock(String id) throws CommandRefusedException, IOException
	{
		return lock(id, () ->
		{
		});
	}

	/**
	 * Takes a campaign's write lock for a command that applies only to some states of the campaign. The check runs
	 * once the lock is held, so no other process changes the campaign after it, and before the command leaves any
	 * trace: a command that no longer applies is refused with the campaign, its files and what an earlier background
	 * driver left for {@code status} as they were.
	 *
	 * @param id the campaign's identifier
	 * @param arrival refuses the command if it does not apply to the campaign's stored state
	 * @return the lock, which the caller releases
	 * @throws CommandRefusedException if another process holds the lock, or the command does not apply
	 * @throws IOException if the lock file cannot be created, locking fails or the campaign cannot be read
	 */
	private CampaignLock lock(String id, ArrivalCheck arrival) throws CommandRefusedException, IOException
	{
		Optional<CampaignLock> lock = CampaignLock.tryAcquire(scope.fileLocks(), lockFile(id));
		if (lock.isEmpty())
		{
			if (BackgroundDriver.owner(lockFile(id), scope.fileLocks(), scope.json()).isPresent())
			{
				throw CommandRefusedException.stateConflict("A background driver holds campaign " + id +
					". Use `status` to see progress or `stop` to end it.");
			}
			throw CommandRefusedException.stateConflict("Campaign " + id + " is running in another process. Wait for " +
				"its slice to end, then try again, or use `status` and `stop`.");
		}
		try
		{
			arrival.check();
			return retainBackgroundLock(id, lock.get());
		}
		catch (CommandRefusedException | IOException e)
		{
			lock.get().close();
			throw e;
		}
	}

	/**
	 * A check that a command still applies to its campaign, made when the command arrives.
	 */
	@FunctionalInterface
	private interface ArrivalCheck
	{
		/**
		 * Refuses the command if it does not apply.
		 *
		 * @throws CommandRefusedException if the command does not apply to the campaign's stored state
		 * @throws IOException if the campaign cannot be read
		 */
		void check() throws CommandRefusedException, IOException;
	}

	/**
	 * Reads the trial plugins that a target's prompt test configuration lists for the harness.
	 *
	 * @param root the project root
	 * @param target the target, relative to the project
	 * @return the plugins, in configuration order
	 * @throws CommandRefusedException if the configuration does not exist, is invalid, has no key for the harness, or
	 *   lists without a build a plugin whose name a manifest that Git tracks in the project holds
	 * @throws IOException if the configuration, a tracked manifest or Git cannot be read
	 */
	private List<PromptConfiguration.ConfiguredPlugin> configuredPlugins(Path root, Path target)
		throws CommandRefusedException, IOException
	{
		return configuredPlugins(root, target, scope.harness());
	}

	/**
	 * Reads the trial plugins that the target configures for one harness.
	 *
	 * @param root the project root
	 * @param target the target, relative to the project
	 * @param harness the harness whose configuration is required
	 * @return the plugins, in configuration order
	 * @throws CommandRefusedException if the configuration for this harness is invalid or missing
	 * @throws IOException if the configuration or tracked files cannot be read
	 */
	private List<PromptConfiguration.ConfiguredPlugin> configuredPlugins(Path root, Path target, Harness harness)
		throws CommandRefusedException, IOException
	{
		Path file = PromptConfiguration.location(target);
		Path absolute = root.resolve(file);
		String harnessName = harness.commandName();
		String retry = "Run `start` again once the configuration names the plugins that trials install.";
		if (!Files.isRegularFile(absolute))
		{
			throw new CommandRefusedException("The prompt test configuration " + PortablePaths.text(file) + " does " +
				"not exist. It lists the plugins that trials install, such as {\"" + harnessName + "\": {\"plugins\": " +
				"[]}} for trials that install none.\n" + pluginChoices(root) + retry);
		}
		PromptConfiguration configuration;
		try
		{
			configuration = PromptConfiguration.parse(scope.json(), BoundedInput.readUtf8(absolute,
				MAXIMUM_CONFIGURATION_BYTES, "Prompt test configuration"));
		}
		catch (PromptConfigurationException e)
		{
			throw new CommandRefusedException("The prompt test configuration " + PortablePaths.text(file) + " is " +
				"invalid: " + String.join("; ", e.problems()) + ". Correct it and run `start` again.", e);
		}
		Optional<List<PromptConfiguration.ConfiguredPlugin>> plugins = configuration.plugins(harnessName);
		if (plugins.isEmpty())
		{
			throw new CommandRefusedException("The prompt test configuration " + PortablePaths.text(file) + " has " +
				"no \"" + harnessName + "\" key, so it does not say which plugins trials in " + harnessName +
				" install. Add the key, with an empty plugin list if trials install none.\n" +
				configurationsWithKey(root, file, harnessName) +
				pluginChoices(root) + retry);
		}
		requireBuiltWhenTracked(root, file, plugins.get(), harness);
		return plugins.get();
	}

	/**
	 * Lists the other prompt test configurations in the project that have a key for the harness, with the prompt files
	 * that they configure, so that a refusal can point to the targets that the harness can run. The search does not
	 * follow symbolic links, descends at most {@value #MAXIMUM_CONFIGURATION_DEPTH} levels below {@code .cat/tests},
	 * examines at most {@value #MAXIMUM_CONFIGURATIONS_EXAMINED} files named {@value PromptConfiguration#FILE_NAME} and
	 * lists at most {@value #MAXIMUM_CONFIGURATIONS_LISTED} configurations. A configuration that cannot be read, exceeds
	 * {@code MAXIMUM_CONFIGURATION_BYTES} or does not parse is skipped.
	 *
	 * @param root the project root
	 * @param excluded the configuration that the refusal is about, relative to the project
	 * @param harness the harness's command name
	 * @return the heading and one line per configuration, in order of configuration path, each ending with a line
	 *   break, or an empty string if no other configuration has the key
	 */
	private String configurationsWithKey(Path root, Path excluded, String harness)
	{
		Path tests = root.resolve(".cat").resolve("tests");
		List<Path> files;
		try (Stream<Path> walk = Files.walk(tests, MAXIMUM_CONFIGURATION_DEPTH))
		{
			files = walk.filter(path -> path.getFileName() != null &&
					path.getFileName().toString().equals(PromptConfiguration.FILE_NAME) &&
					Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)).
				map(root::relativize).
				filter(path -> !path.equals(excluded)).
				limit(MAXIMUM_CONFIGURATIONS_EXAMINED).
				sorted(Comparator.comparing(PortablePaths::text)).
				toList();
		}
		catch (IOException | UncheckedIOException _)
		{
			return "";
		}
		StringBuilder entries = new StringBuilder(256);
		int listed = 0;
		for (Path file : files)
		{
			if (listed == MAXIMUM_CONFIGURATIONS_LISTED)
				break;
			try
			{
				PromptConfiguration configuration = PromptConfiguration.parse(scope.json(),
					BoundedInput.readUtf8(root.resolve(file), MAXIMUM_CONFIGURATION_BYTES,
						"Prompt test configuration"));
				if (configuration.plugins(harness).isEmpty())
					continue;
			}
			catch (IOException | PromptConfigurationException | UncheckedIOException _)
			{
				continue;
			}
			Path directory = file.getParent();
			Path relative = Path.of(".cat", "tests").relativize(directory);
			StringBuilder entry = new StringBuilder(128);
			for (Path candidate : List.of(Path.of(relative + ".md"), Path.of(".cat", "rules", relative + ".md")))
			{
				if (Files.isRegularFile(root.resolve(candidate), LinkOption.NOFOLLOW_LINKS) &&
					PromptTestLocations.scenarioDirectory(candidate).equals(directory))
				{
					entry.append(PortablePaths.text(candidate)).append(", configured by ");
					break;
				}
			}
			entry.append(PortablePaths.text(file));
			entries.append("- ").append(entry).append('\n');
			++listed;
		}
		if (listed == 0)
			return "";
		return "These prompt test configurations have a \"" + harness + "\" key, so their prompt files can be " +
			"targets in " + harness + ":\n" + entries;
	}

	/**
	 * Lists the plugins that a prompt test configuration can name for the harness: every plugin that the harness's
	 * install records name in the user's harness home, by the name that the configuration uses for it, and every
	 * plugin manifest of the harness that Git tracks in the project, which the configuration lists with a build.
	 *
	 * @param root the project root
	 * @return the lines of both lists, each list headed by a line that says what it holds, ending with a line break
	 */
	private String pluginChoices(Path root)
	{
		String harness = scope.harness().commandName();
		Path manifest = scope.harness().pluginManifest();
		StringBuilder choices = new StringBuilder(1024);
		choices.append("Plugins installed in ").append(harness).append(", by the name that the configuration uses:\n");
		try
		{
			List<String> names = scope.sessions().installedPluginNames();
			if (names.isEmpty())
				choices.append("- none\n");
			for (String name : names)
			{
				choices.append("- ").append(name).append(", ").
					append(installedVersions(scope.sessions().installedPlugins(name), manifest)).append('\n');
			}
		}
		catch (IOException e)
		{
			choices.append("- they cannot be listed: ").append(e.getMessage()).append('\n');
		}

		choices.append("Plugins that the project builds, whose manifest ").append(PortablePaths.text(manifest)).
			append(" Git tracks; the configuration lists such a plugin by its name, with a build:\n");
		try
		{
			List<Path> tracked = trackedManifests(root);
			if (tracked.isEmpty())
				choices.append("- none\n");
			for (Path path : tracked)
			{
				Path directory = pluginDirectory(root, path, manifest);
				String name;
				try
				{
					name = PluginManifest.name(directory, manifest);
				}
				catch (IOException _)
				{
					// The configuration cannot name a plugin whose manifest holds no valid name
					name = "a plugin whose manifest holds no valid name";
				}
				choices.append("- ").append(name).append(", ").append(manifestVersion(directory, manifest)).
					append(", from ").append(PortablePaths.text(path)).append('\n');
			}
		}
		catch (IOException e)
		{
			choices.append("- they cannot be listed: ").append(e.getMessage()).append('\n');
		}
		return choices.toString();
	}

	/**
	 * Describes the versions of a plugin's installed copies.
	 *
	 * @param copies   the installed copies
	 * @param manifest the harness's plugin manifest path, relative to a copy
	 * @return the version of each copy, such as {@code version 1.0}, joined by commas
	 */
	private static String installedVersions(List<Path> copies, Path manifest)
	{
		if (copies.isEmpty())
			return "but no installed copy holds its manifest";
		StringJoiner versions = new StringJoiner(", ");
		for (Path copy : copies)
			versions.add(manifestVersion(copy, manifest));
		return versions.toString();
	}

	/**
	 * Describes the version that a plugin's manifest states.
	 *
	 * @param directory the plugin directory
	 * @param manifest  the harness's plugin manifest path, relative to {@code directory}
	 * @return {@code version <version>}, or a phrase that says why no version can be shown
	 */
	private static String manifestVersion(Path directory, Path manifest)
	{
		try
		{
			return PluginManifest.version(directory, manifest).map(version -> "version " + version).
				orElse("whose manifest states no version");
		}
		catch (IOException _)
		{
			// The listing only informs the user's choice, so an unreadable manifest is described instead of refused
			return "whose manifest cannot be read";
		}
	}

	/**
	 * Returns the harness's plugin manifests that Git tracks in the project.
	 *
	 * @param root the project root
	 * @return each manifest's path, relative to the project, in path order
	 * @throws IOException if Git cannot list the tracked files
	 */
	private List<Path> trackedManifests(Path root) throws IOException
	{
		return trackedManifests(root, scope.harness());
	}

	/**
	 * Returns the selected harness's plugin manifests that Git tracks.
	 *
	 * @param root the project root
	 * @param harness the harness whose manifests to look for
	 * @return the project-relative manifests in path order
	 * @throws IOException if Git cannot list the tracked files
	 */
	private List<Path> trackedManifests(Path root, Harness harness) throws IOException
	{
		Path manifest = harness.pluginManifest();
		List<Path> manifests = new ArrayList<>();
		for (Path tracked : new TreeSet<>(scope.forks().tracked(root)))
		{
			if (tracked.endsWith(manifest))
				manifests.add(tracked);
		}
		return manifests;
	}

	/**
	 * Returns the plugin directory that holds a tracked manifest.
	 *
	 * @param root     the project root
	 * @param tracked  the manifest, relative to the project
	 * @param manifest the harness's plugin manifest path, relative to a plugin directory
	 * @return the absolute plugin directory
	 */
	private static Path pluginDirectory(Path root, Path tracked, Path manifest)
	{
		if (tracked.getNameCount() > manifest.getNameCount())
			return root.resolve(tracked.subpath(0, tracked.getNameCount() - manifest.getNameCount()));
		return root;
	}

	/**
	 * Refuses a configured plugin without a build whose name the manifest of a plugin that the project tracks holds,
	 * because trials would install the user's installed copy instead of the project's plugin.
	 *
	 * @param root the project root
	 * @param file the configuration, relative to the project
	 * @param plugins the configured plugins
	 * @param harness the harness that installs the plugins
	 * @throws CommandRefusedException if such a plugin exists
	 * @throws IOException if Git cannot list the tracked files
	 */
	private void requireBuiltWhenTracked(Path root, Path file, List<PromptConfiguration.ConfiguredPlugin> plugins,
		Harness harness)
		throws CommandRefusedException, IOException
	{
		Map<String, String> unbuilt = new HashMap<>();
		for (PromptConfiguration.ConfiguredPlugin plugin : plugins)
		{
			if (plugin.build().isEmpty())
				unbuilt.put(plugin.name().substring(0, plugin.name().indexOf('@')), plugin.name());
		}
		if (unbuilt.isEmpty())
			return;
		Path manifest = harness.pluginManifest();
		for (Path tracked : trackedManifests(root, harness))
		{
			Path directory = pluginDirectory(root, tracked, manifest);
			String name;
			try
			{
				name = PluginManifest.name(directory, manifest);
			}
			catch (IOException _)
			{
				// A manifest without a valid name cannot be installed under the configured plugin's name
				continue;
			}
			String configured = unbuilt.get(name);
			if (configured != null)
			{
				throw new CommandRefusedException("The prompt test configuration " + PortablePaths.text(file) +
					" lists the plugin " + configured + " without a build, but the project tracks the manifest " +
					PortablePaths.text(tracked) + " of a plugin with that name, so trials would install the user's " +
					"installed copy instead of the project's plugin. Give the plugin a build that builds it from the " +
					"project, and run `start` again.");
			}
		}
	}

	/**
	 * Builds the trial plugins that the project builds in the campaign's optimization worktree, copies the base of
	 * each trial plugin once, maps the prompt files onto each project-built plugin and records the plugins, with the
	 * version that each base copy's manifest declares, in the campaign. The worktree returns to the fork's files
	 * afterwards, so the build output never takes part in trials. A failure leaves the plugins unrecorded, so that
	 * {@code start} builds them again.
	 * <p>
	 * The caller holds the campaign's write lock, so no other process writes the campaign meanwhile.
	 *
	 * @param root the project root
	 * @param store the store
	 * @param campaign the campaign, which has no recorded trial plugins
	 * @param fork the campaign's fork
	 * @param configured the plugins that the prompt test configuration lists for the harness
	 * @return the campaign with its trial plugins recorded
	 * @throws CommandRefusedException if a build fails or produces no plugin of its name, an installed plugin does not
	 *   have exactly one installed copy, or the target would not load in trials
	 * @throws IOException if a plugin cannot be copied, a base copy's manifest cannot be read, the worktree cannot be
	 *   restored or the campaign cannot be stored
	 * @throws InterruptedException if the thread is interrupted while it waits for a build
	 */
	private Campaign withTrialPlugins(Path root, CampaignStore store, Campaign campaign, ForkView fork,
		List<PromptConfiguration.ConfiguredPlugin> configured)
		throws CommandRefusedException, IOException, InterruptedException
	{
		if (!campaign.header().evaluationHarnesses().equals(Set.of(scope.harness())))
		{
			if (!configured.isEmpty())
				throw new IllegalArgumentException("Shared evaluation requires its harness-specific configurations");
			Map<Harness, List<TrialPlugin>> empty = new EnumMap<>(Harness.class);
			campaign.header().evaluationHarnesses().forEach(harness -> empty.put(harness, List.of()));
			Campaign withoutPlugins = withPreparedPlugins(campaign, fork.workspace(), empty);
			store.replaceSnapshot(withoutPlugins);
			return withoutPlugins;
		}
		SortedSet<Path> promptFiles = editableFiles(root, campaign, fork.inventory()).promptFiles(fork.inventory());
		List<TrialPlugin> mapped = prepareTrialPlugins(root, fork, relativeTarget(campaign), promptFiles, configured,
			scope.harness());
		Map<String, String> versions = pluginVersions(fork.workspace(), scope.harness(), mapped);
		Campaign built = campaign.withPlugins(mapped, versions);
		store.replaceSnapshot(built);
		return built;
	}

	/**
	 * Records frozen plugin lists, using the single list when the campaign evaluates in just one harness.
	 *
	 * @param campaign the campaign's recorded evaluation scope
	 * @param workspace the workspace holding the frozen plugin bases
	 * @param plugins the prepared plugin list for every selected harness
	 * @return the campaign with the prepared plugin lists recorded
	 * @throws IOException if a base's manifest cannot be read
	 */
	private static Campaign withPreparedPlugins(Campaign campaign, WorkspacePort workspace,
		Map<Harness, List<TrialPlugin>> plugins) throws IOException
	{
		if (plugins.size() == 1)
		{
			Map.Entry<Harness, List<TrialPlugin>> harness = plugins.entrySet().iterator().next();
			return campaign.withPlugins(harness.getValue(),
				pluginVersions(workspace, harness.getKey(), harness.getValue()));
		}
		return campaign.withHarnessPlugins(plugins);
	}

	/**
	 * Builds or copies and maps one harness's plugins, restoring the worktree after the build.
	 *
	 * @param root the project root
	 * @param fork the source and temporary build worktree
	 * @param target the project-relative target
	 * @param promptFiles the project prompt files that may require mapping
	 * @param configured the ordered plugins of the harness
	 * @param harness the harness that installs the plugins
	 * @return the mapped plugins backed by frozen copies
	 * @throws CommandRefusedException if a plugin cannot be built, installed or mapped
	 * @throws IOException if the source or a plugin base cannot be read or written
	 * @throws InterruptedException if a build or harness probe is interrupted
	 */
	private List<TrialPlugin> prepareTrialPlugins(Path root, ForkView fork, Path target, SortedSet<Path> promptFiles,
		List<PromptConfiguration.ConfiguredPlugin> configured, Harness harness)
		throws CommandRefusedException, IOException, InterruptedException
	{
		WorkspacePort workspace = fork.workspace();
		FileInventory inventory = fork.inventory();
		// A build that runs Git in the worktree needs the worktree's links to name the project where it is now
		workspace.reconnectWorktree(Overlay.of(fork.inventory()));
		List<TrialPlugin> copied = new ArrayList<>();
		try
		{
			for (PromptConfiguration.ConfiguredPlugin plugin : configured)
			{
				if (plugin.build().isPresent())
					copied.add(builtPlugin(workspace, plugin.name(), plugin.build().get(), harness));
				else
					copied.add(installedPlugin(root, workspace, plugin.name(), harness));
			}
		}
		finally
		{
			// The build output is not one of the fork's files, so it must not reach the trials' staged sources
			workspace.materialize(Overlay.of(inventory));
		}
		List<PluginBase> bases = bases(copied, workspace);
		Set<Path> fromProject;
		if (harness == scope.harness())
			fromProject = loadsFromProject(root, bases, promptFiles);
		else
		{
			Path staged = workspace.stage(Overlay.of(inventory), Set.of());
			HarnessMetadata report = scope.peerHarnessMetadata(harness, root, staged, target, unmappedBases(bases));
			fromProject = projectSources(harness, report.loadedSources(), promptFiles);
		}
		List<TrialPlugin> mapped = new ArrayList<>();
		Map<String, FileInventory> baseFiles = new HashMap<>();
		for (TrialPlugin plugin : copied)
		{
			if (!plugin.isProjectBuilt())
			{
				mapped.add(plugin);
				continue;
			}
			FileInventory base = InventoryScanner.scan(workspace.pluginBase(plugin.baseDigest()), Set.of());
			baseFiles.put(plugin.name(), base);
			mapped.add(new TrialPlugin(plugin.name(), plugin.baseDigest(), plugin.source(),
				PluginMapping.map(inventory, promptFiles, fromProject, base), plugin.repository()));
		}
		PluginMapping.Coverage coverage = PluginMapping.check(inventory, promptFiles, fromProject, mapped, baseFiles);
		Optional<String> refusal = coverage.targetRefusal(target);
		if (refusal.isPresent())
			throw new CommandRefusedException(refusal.get());
		return List.copyOf(mapped);
	}

	/**
	 * Reads the versions recorded by the harness's exact plugin bases.
	 *
	 * @param workspace the workspace that holds the frozen bases
	 * @param harness the harness that installs the listed plugins
	 * @param plugins the harness's ordered frozen plugins
	 * @return the versions by plugin name
	 * @throws IOException if a base's manifest cannot be read
	 */
	private static Map<String, String> pluginVersions(WorkspacePort workspace, Harness harness,
		List<TrialPlugin> plugins) throws IOException
	{
		Map<String, String> versions = new HashMap<>();
		Path manifest = harness.pluginManifest();
		for (TrialPlugin plugin : plugins)
		{
			PluginManifest.version(workspace.pluginBase(plugin.baseDigest()), manifest).
				ifPresent(version -> versions.put(plugin.name(), version));
		}
		return versions;
	}

	/**
	 * Builds a trial plugin that the project builds and copies its base.
	 *
	 * @param workspace the campaign's workspace, whose optimization worktree the build runs in
	 * @param name the plugin's name
	 * @param build the plugin's build
	 * @param harness the harness that installs the plugin
	 * @return the plugin, without mappings, with the repository that the output's manifest states
	 * @throws CommandRefusedException if the build cannot start, exits with a status other than zero, or its output
	 *   holds no harness manifest or one of another name
	 * @throws IOException if the base cannot be copied or its manifest cannot be read
	 * @throws InterruptedException if the thread is interrupted while it waits for the build
	 */
	private TrialPlugin builtPlugin(WorkspacePort workspace, String name, TrialPlugin.Build build, Harness harness)
		throws CommandRefusedException, IOException, InterruptedException
	{
		String command = "`" + String.join(" ", build.command()) + "`";
		String outcome = " Correct the build and run `start` again.";
		// A build without a command names a directory that the fork commit holds as it is
		if (!build.command().isEmpty())
		{
			PluginBuild.Result result;
			try
			{
				result = PluginBuild.run(executables, workspace.worktree(), build);
			}
			catch (IOException e)
			{
				throw new CommandRefusedException("The build " + command + " of the trial plugin " + name + " did " +
					"not start: " + e.getMessage() + ". Correct the build in the prompt test configuration and run " +
					"`start` again.", e);
			}
			outcome = " The build exited with status " + result.exitStatus() + ", and its output ended with:\n" +
				result.tail() + "\n" + outcome.strip();
			if (result.exitStatus() != 0)
			{
				throw new CommandRefusedException("The build " + command + " of the trial plugin " + name +
					" failed." + outcome);
			}
		}
		Path manifest = harness.pluginManifest();
		Path output = workspace.worktree().resolve(build.output());
		String built;
		try
		{
			built = PluginManifest.name(output, manifest);
		}
		catch (IOException e)
		{
			String reason = e.getMessage();
			if (!reason.endsWith("."))
				reason += ".";
			throw new CommandRefusedException("The build " + command + " of the trial plugin " + name + " left no " +
				"valid manifest " + PortablePaths.text(manifest) + " in its output " + PortablePaths.text(build.output()) +
				": " + reason + outcome, e);
		}
		if (!built.equals(name))
		{
			throw new CommandRefusedException("The build " + command + " of the trial plugin " + name + " produced " +
				"the plugin " + built + " in " + PortablePaths.text(build.output()) + ". Name the plugin as its " +
				"manifest does in the prompt test configuration." + outcome);
		}
		String digest = workspace.copyPluginBase(output);
		return new TrialPlugin(name, digest, build, List.of(),
			PluginManifest.repository(workspace.pluginBase(digest), manifest).orElse(null));
	}

	/**
	 * Copies the base of a trial plugin that the project does not build from the user's installed copy.
	 *
	 * @param root the project root
	 * @param workspace the campaign's workspace
	 * @param name the plugin's name, {@code <plugin>@<marketplace>}
	 * @param harness the harness that installs the plugin
	 * @return the plugin, with the repository that the installed copy's manifest states
	 * @throws CommandRefusedException if the harness's install records do not name exactly one installed copy
	 * @throws IOException if the install records cannot be read, or the copy cannot be copied or its manifest read
	 * @throws InterruptedException if the harness's install lookup is interrupted
	 */
	private TrialPlugin installedPlugin(Path root, WorkspacePort workspace, String name, Harness harness)
		throws CommandRefusedException, IOException, InterruptedException
	{
		String harnessName = harness.commandName();
		List<Path> copies;
		if (harness == scope.harness())
			copies = scope.sessions().installedPlugins(name);
		else
			copies = scope.peerInstalledPlugins(harness, root, name);
		if (copies.isEmpty())
		{
			throw new CommandRefusedException("The trial plugin " + name + " is not installed in " + harnessName + ": its " +
				"install records name no copy that holds the plugin's manifest. Install the plugin, or give it a build " +
				"in the prompt test configuration, and run `start` again.");
		}
		if (copies.size() > 1)
		{
			throw new CommandRefusedException("The install records of " + harnessName + " name " + copies.size() +
				" copies of the trial plugin " + name + ": " + copies.stream().map(Path::toString).
				collect(Collectors.joining(", ")) + ". Trials install one, so keep one installed copy and run " +
				"`start` again.");
		}
		Path copy = copies.getFirst();
		String digest = workspace.copyPluginBase(copy);
		return new TrialPlugin(name, digest, new TrialPlugin.Installed(), List.of(),
			PluginManifest.repository(workspace.pluginBase(digest), harness.pluginManifest()).orElse(null));
	}

	/**
	 * Returns the base copy of each trial plugin.
	 *
	 * @param plugins the trial plugins
	 * @param workspace the campaign's workspace, which holds the base copies
	 * @return each plugin with its base copy, in plugin order
	 */
	private static List<PluginBase> bases(List<TrialPlugin> plugins, WorkspacePort workspace)
	{
		List<PluginBase> bases = new ArrayList<>();
		for (TrialPlugin plugin : plugins)
			bases.add(new PluginBase(plugin, workspace.pluginBase(plugin.baseDigest())));
		return bases;
	}

	/**
	 * Returns the exact base directories of each harness's ordered plugin list.
	 *
	 * @param plugins the harness's plugins
	 * @param workspace the workspace that holds their bases
	 * @return the bases by harness
	 */
	private static Map<Harness, List<PluginBase>> harnessBases(Map<Harness, List<TrialPlugin>> plugins,
		WorkspacePort workspace)
	{
		Map<Harness, List<PluginBase>> result = new EnumMap<>(Harness.class);
		plugins.forEach((harness, configured) -> result.put(harness, bases(configured, workspace)));
		return result;
	}

	/**
	 * Returns all ordered plugin lists of a shared campaign, including empty lists stored by its old schema.
	 *
	 * @param campaign the shared campaign
	 * @return the prepared plugins by harness
	 */
	private static Map<Harness, List<TrialPlugin>> harnessPlugins(Campaign campaign)
	{
		if (!campaign.harnessPlugins().isEmpty())
			return campaign.harnessPlugins();
		Map<Harness, List<TrialPlugin>> result = new EnumMap<>(Harness.class);
		for (Harness harness : campaign.header().evaluationHarnesses())
			result.put(harness, campaign.pluginsFor(harness).orElse(List.of()));
		return result;
	}

	/**
	 * Returns the plugins for the purpose of including every mapped source in the common staged project.
	 *
	 * @param campaign the campaign
	 * @return the relevant mappings across its selected harness lists
	 */
	private static List<TrialPlugin> sourcePlugins(Campaign campaign)
	{
		return harnessPlugins(campaign).values().stream().flatMap(List::stream).distinct().toList();
	}

	/**
	 * Returns the prompt files that trials load from the staged project itself rather than from a trial plugin.
	 *
	 * @param root the project root
	 * @param bases the trial plugins with their base copies
	 * @param promptFiles the in-project prompt files, relative to the project
	 * @return the prompt files that the harness reads from the project, the prompt files below the project rules
	 *   directory, which CAT's rule loader reads from the staged project, and the project files that the trial
	 *   plugins' rules give the agent from the project, relative to the project
	 * @throws IOException if a file that loads cannot be read
	 */
	private Set<Path> loadsFromProject(Path root, List<PluginBase> bases, Set<Path> promptFiles) throws IOException
	{
		return projectSources(scope.harness(), scope.sessions().loadedSources(root, unmappedBases(bases)).trials(),
			promptFiles);
	}

	/**
	 * Hides the project mappings so the native loader reports files of a plugin's base as plugin sources.
	 *
	 * @param bases the harness's frozen bases and mappings
	 * @return the same bases without mappings
	 */
	private static List<PluginBase> unmappedBases(List<PluginBase> bases)
	{
		// Without mappings, a file that loads from a plugin's base is named by its absolute path, never as a project
		// file
		List<PluginBase> unmapped = new ArrayList<>();
		for (PluginBase base : bases)
		{
			TrialPlugin plugin = base.plugin();
			unmapped.add(new PluginBase(new TrialPlugin(plugin.name(), plugin.baseDigest(), plugin.source(), List.of(),
				plugin.repository()), base.directory()));
		}
		return unmapped;
	}

	/**
	 * Returns the project sources that were discovered directly or that the harness's loader recognizes.
	 *
	 * @param harness the harness whose loader is used
	 * @param loaded the native loader observations with unmapped bases
	 * @param promptFiles the editable prompt files from the project
	 * @return the project-relative source paths
	 */
	private static Set<Path> projectSources(Harness harness, List<DerivedSource> loaded, Set<Path> promptFiles)
	{
		Set<Path> paths = new HashSet<>();
		for (DerivedSource source : loaded)
		{
			Path path = Path.of(source.path());
			if (!EditableFiles.isExternal(path))
				paths.add(path);
		}
		Path projectRules = ProjectRuleLoader.rulesDirectory(Path.of(""));
		for (Path promptFile : promptFiles)
		{
			if (harness.readsFromProject(promptFile) || promptFile.startsWith(projectRules))
				paths.add(promptFile);
		}
		return paths;
	}

	@Override
	public CommandResult continueCampaign(String campaign)
		throws CommandRefusedException, IOException, InterruptedException
	{
		Instant sliceStart = scope.clock().instant();
		refuseWithoutWorktrees();
		return withCurrentDecision(campaign, () -> continueBody(campaign, sliceStart));
	}

	/**
	 * Runs the next slice of a confirmed campaign.
	 *
	 * @param campaign the campaign's identifier
	 * @param sliceStart when the command started
	 * @return the result, which is {@code busy} if another process runs the campaign
	 * @throws CommandRefusedException if the campaign cannot advance
	 * @throws IOException if the store, the workspace or a session fails
	 * @throws InterruptedException if the thread is interrupted while it waits for a session
	 */
	private CommandResult continueBody(String campaign, Instant sliceStart)
		throws CommandRefusedException, IOException, InterruptedException
	{
		refuseUnlaunchable();
		return withCleanup(notices ->
		{
			Path root = scope.projectRoot();
			Campaign loaded = require(scope.store(), campaign, true);
			requireEvaluatorSettings(loaded);
			Optional<CampaignLock> held = CampaignLock.tryAcquire(scope.fileLocks(), lockFile(campaign));
			if (held.isEmpty())
			{
				CommandResult snapshot = report(root, loaded, null, null);
				StatusReport busy = SliceReports.awaiting(snapshot.status(), new ReportStatus.Active(Status.BUSY),
					snapshot.status().pending());
				return new CommandResult(busy, scope.harness(), null, null, null).withNotices(snapshot.notices());
			}
			CommandResult result;
			try (CampaignLock lock = retainBackgroundLock(campaign, held.get()))
			{
				result = runHeld(root, campaign, lock, sliceStart);
			}
			for (String stuck : StuckSlots.notices(lockFile(campaign)))
			{
				if (!result.notices().contains(stuck))
					notices.add(stuck);
			}
			// The cleanup takes the lock itself, so the command releases it first
			DeliveryResult delivery = Optional.ofNullable(result.delivery()).map(DeliveryReport::result).orElse(null);
			if (background)
				backgroundDeliveries.put(campaign, delivery);
			else
				noticeOf(cleanup().end(require(scope.store(), campaign, true), delivery), notices);
			return result;
		});
	}

	/**
	 * Advances a held campaign, including automatic test revisions that require another driver pass.
	 *
	 * @param root the project root
	 * @param id the campaign identifier
	 * @param lock the held campaign lock
	 * @param started the command start
	 * @return the result at a decision, outcome or foreground slice boundary
	 * @throws CommandRefusedException if the campaign cannot advance
	 * @throws IOException if state cannot be read or written
	 * @throws InterruptedException if waiting is interrupted
	 */
	private CommandResult runHeld(Path root, String id, CampaignLock lock, Instant started)
		throws CommandRefusedException, IOException, InterruptedException
	{
		while (true)
		{
			Campaign loaded = require(scope.store(), id, true);
			requireEvaluatorSettings(loaded);
			if (loaded.pending() instanceof PendingDecision.AssertionCheckFailure)
				return report(root, loaded, null, assertionChecksPaused(loaded.header().id()));
			Optional<PromptTest> missingExamples = testMissingExamples(loaded);
			if (missingExamples.isPresent() && loaded.pendingDecisions().stream().
				anyMatch(PendingDecision.TestRevisionBlocked.class::isInstance))
				return report(root, loaded, null, null);
			Map<Harness, HarnessMetadata> harnesses = Map.of();
			if (loaded.lifecycle() == Lifecycle.ACTIVE && !reports(loaded).isEmpty())
				harnesses = verifyHarnessConditions(root, loaded, openFork(root, loaded), missingExamples.isPresent());
			if (missingExamples.isPresent())
				loaded = requestExampleRevision(root, loaded, missingExamples.get(), lock);
			if (loaded.lifecycle() == Lifecycle.ACTIVE && loaded.awaitsTestRevision() && !loaded.revisionRequested())
			{
				if (loaded.pending() instanceof PendingDecision.PilotFailure)
					return report(root, loaded, null, pilotPausedNotice(loaded));
				if (loaded.pending() instanceof PendingDecision.LintPaused)
					return report(root, loaded, null, lintPausedNotice(loaded));
				Optional<String> unfinished = reviseTests(root, loaded, harnesses, lock, started);
				loaded = require(scope.store(), id, true);
				if (unfinished.isPresent())
					return report(root, loaded, null, unfinished.get());
				if (missingExamples.isPresent())
					continue;
			}
			SliceResult result = SliceRunner.run(context(root, loaded, true), id, List.of(), lock.lend(), started);
			loaded = require(scope.store(), id, true);
			if (!background || loaded.lifecycle() != Lifecycle.ACTIVE || !loaded.awaitsTestRevision() ||
				loaded.revisionRequested() || loaded.pending() instanceof PendingDecision.TestRevisionBlocked)
				return new CommandResult(result.status(), scope.harness(), null, result.delivery(), null);
		}
	}

	/**
	 * Returns the first earlier confirmed test that still needs assertion examples.
	 *
	 * @param campaign the campaign about to continue
	 * @return the first test to migrate, or empty when regular work can continue
	 */
	private static Optional<PromptTest> testMissingExamples(Campaign campaign)
	{
		if (campaign.lifecycle() != Lifecycle.ACTIVE || !campaign.isConfirmed() || campaign.revisionRequested())
			return Optional.empty();
		return campaign.contract().tests().stream().
			filter(test -> test.draft().isPresent() && !AssertionChecks.missingExamples(test).isEmpty()).findFirst();
	}

	/**
	 * Queues one required revision, unless an earlier examination is already recovering.
	 *
	 * @param root the project root
	 * @param campaign the confirmed campaign
	 * @param test the first test missing its examples
	 * @param lock the campaign write lock
	 * @return the campaign with the request queued
	 * @throws CommandRefusedException if the campaign cannot accept the request
	 * @throws IOException if the request or an earlier progress record cannot be accessed
	 */
	private Campaign requestExampleRevision(Path root, Campaign campaign, PromptTest test, CampaignLock lock)
		throws CommandRefusedException, IOException
	{
		String id = campaign.header().id();
		if (campaign.awaitsTestRevision() && (exampleRevision(campaign).isPresent() ||
			revisionFile(id).read().isPresent() || authorDraft(campaign).read().isPresent()))
		{
			return campaign;
		}
		if (!campaign.awaitsTestRevision())
			discardRevision(id);
		TestRevisionRequest request = new TestRevisionRequest(test.id(),
			TestRevisionRequest.Trigger.MISSING_ASSERTION_EXAMPLES, List.of(), Map.of());
		apply(root, campaign, List.of(new CampaignEvent.RequestTestRevision(request)), lock);
		return require(scope.store(), id, true);
	}

	/**
	 * Returns the single required example revision queued for the next lineage.
	 *
	 * @param campaign the campaign
	 * @return the migration request if one is queued
	 */
	private static Optional<TestRevisionRequest> exampleRevision(Campaign campaign)
	{
		return campaign.testRevisions().requests().stream().
			filter(request -> request.trigger() == TestRevisionRequest.Trigger.MISSING_ASSERTION_EXAMPLES).findFirst();
	}

	/**
	 * Runs a test revision session for each prompt test whose revision the campaign awaits. A sound test is recorded
	 * at once. Once every session has ended, the corrected tests replace the confirmed tests, their guard pilot runs,
	 * and the revised contract starts a new lineage under the confirmed prompt certification scope; then each test whose
	 * revision cannot proceed pauses the campaign.
	 * <p>
	 * The corrected contract and what the sessions decided are stored before the pilot runs, so that when the slice
	 * ends before the pilot does, the next call continues the pilot without any session. The stored revision is deleted
	 * once the pilot has ended.
	 *
	 * @param root the project root
	 * @param campaign the campaign, which awaits a test revision and no contract revision
	 * @param harnesses the verified harness reports, including any evaluator upgrade for example migration
	 * @param lock the campaign's write lock, which the caller holds
	 * @param sliceStart when the command started, which bounds the guard pilot of the revised contract
	 * @return a notice for the user if a session failed or its result is invalid, so that the remaining requests stay
	 *   pending until {@code continue} retries them, or if the slice ended before the revised contract's guard pilot did,
	 *   so that the next {@code continue} continues it; otherwise empty
	 * @throws CommandRefusedException if the campaign does not accept a test revision, or the fork does not hold the
	 *   revised contract's files
	 * @throws IOException if the store, the workspace, the stored proposal or a session fails
	 * @throws InterruptedException if the thread is interrupted while it waits for a session
	 */
	private Optional<String> reviseTests(Path root, Campaign campaign, Map<Harness, HarnessMetadata> harnesses,
		CampaignLock lock, Instant sliceStart)
		throws CommandRefusedException, IOException, InterruptedException
	{
		String id = campaign.header().id();
		ProposalFile.Stored stored = new ProposalFile(heldOutDirectory(id), scope.json(), scope.fileReplacer()).read().
			orElseThrow(() -> new IOException("Campaign " + id + " has no stored confirmed proposal"));
		ContractAuthorProtocol contractAuthor = contractAuthor(root, campaign);
		RevisionFile revisionFile = revisionFile(id);
		Optional<RevisionFile.Stored> pending = revisionFile.read();
		ForkView fork = openFork(root, campaign);
		Examined examined;
		if (pending.isPresent())
		{
			RevisionFile.Stored saved = pending.orElseThrow();
			examined = new Examined(restore(contractAuthor, saved.proposal()), saved.revisions(), saved.blocked(), null);
		}
		else
			examined = new Examined(restore(contractAuthor, stored), List.of(), List.of(), null);
		Set<String> completed = examined.completedTests();
		Optional<TestRevisionRequest> migration = exampleRevision(campaign);
		List<TestRevisionRequest> requests = migration.map(List::of).orElseGet(campaign.testRevisions()::requests);
		if (requests.stream().anyMatch(request -> !completed.contains(request.test())))
		{
			examined = examineTests(root, campaign, lock, contractAuthor, fork, stored, examined, sliceStart);
			if (examined.notice() != null)
				return Optional.of(examined.notice());
		}

		campaign = require(scope.store(), id, true);
		List<CampaignEvent> events = new ArrayList<>();
		if (!examined.revisions().isEmpty())
		{
			Map<Harness, HarnessMetadata> revisedHarnesses = harnesses;
			if (revisedHarnesses.isEmpty())
				revisedHarnesses = stored.harnesses();
			List<TestRevision> corrections = examined.revisions();
			List<CampaignEvent.BlockTestRevision> blockedTests = examined.blocked();
			RevisedContract revised = revisedContract(root, campaign, fork, examined.current(), stored.profiles(),
				revisedHarnesses, examined.revisions(), sliceStart,
				linted -> revisionFile.write(linted, stored, corrections, blockedTests));
			// A blocked revision is examined again with the next run, which also continues the pilot
			if (revised.unfinished() != null)
				return Optional.of(revised.unfinished());
			if (revised.events().getFirst() instanceof CampaignEvent.LintPaused paused)
			{
				Campaign pausedCampaign = Transitions.apply(require(scope.store(), id, true), paused);
				scope.store().replaceSnapshot(pausedCampaign);
				return Optional.of(lintPausedNotice(pausedCampaign));
			}
			if (revised.events().getFirst() instanceof CampaignEvent.PilotFailed failure)
			{
				apply(root, campaign, List.of(failure), lock);
				return Optional.of(pilotPausedNotice(campaign));
			}
			events.addAll(revised.events());
			if (migration.isPresent() && revised.events().getFirst() instanceof CampaignEvent.ReviseTests)
			{
				String revisedTest = migration.orElseThrow().test();
				for (TestRevisionRequest request : campaign.testRevisions().requests())
				{
					if (!request.test().equals(revisedTest))
						events.add(new CampaignEvent.RequestTestRevision(request));
				}
			}
		}
		// Confirming the revised contract clears pending decisions, so a blocked revision pauses the campaign after it
		events.addAll(examined.blocked());
		if (!events.isEmpty())
			apply(root, campaign, events, lock);
		discardRevision(id);
		return Optional.empty();
	}

	/**
	 * Runs a test revision session for each prompt test whose revision the campaign awaits.
	 *
	 * @param root the project root
	 * @param campaign the campaign
	 * @param lock the campaign's write lock, which the caller holds
	 * @param contractAuthor the contract author's protocol
	 * @param fork the campaign's fork
	 * @param stored the confirmed contract's saved proposal and harness evidence
	 * @param examined the decisions kept from previous sessions
	 * @param sliceStart when the command started
	 * @return what the sessions decided, or a notice that a session failed or its result is invalid
	 * @throws CommandRefusedException if the campaign does not accept a test revision
	 * @throws IOException if the store, the workspace or a session fails
	 * @throws InterruptedException if the thread is interrupted while it waits for a session
	 */
	private Examined examineTests(Path root, Campaign campaign, CampaignLock lock,
		ContractAuthorProtocol contractAuthor, ForkView fork, ProposalFile.Stored stored, Examined examined,
		Instant sliceStart) throws CommandRefusedException, IOException, InterruptedException
	{
		String id = campaign.header().id();
		TestRevisionProtocol protocol = new TestRevisionProtocol(scope.json(), schema, contractAuthor);
		Overlay incumbent = new FileCandidateOverlays(campaignDirectory(id), fork.inventory(), fork::version,
			scope.json(), scope.fileReplacer()).require(campaign.incumbent().snapshot());
		Path staged = fork.workspace().stage(incumbent, Set.of());

		DerivedProposal current = examined.current();
		List<TestRevision> revisions = new ArrayList<>(examined.revisions());
		List<CampaignEvent.BlockTestRevision> blocked = new ArrayList<>(examined.blocked());
		Set<String> completedTests = examined.completedTests();
		RevisionFile revisionFile = revisionFile(id);
		List<TestRevisionRequest> requests = exampleRevision(campaign).map(List::of).
			orElseGet(campaign.testRevisions()::requests);
		for (TestRevisionRequest request : requests)
		{
			if (completedTests.contains(request.test()))
				continue;
			TestRevisionProtocol.Examination examination = new TestRevisionProtocol.Examination(current, stored.profiles(),
				request, evidenceSections(request));
			String session = "The test revision of `" + request.test() + "`";
			CampaignStore store = scope.store();
			RecordedSessions port = recordedSessions(campaign, store, OptimizationStage.REVISION);
			AssertionCheckRun checks = assertionChecks(store, campaign, staged, port, sliceStart);
			AuthorDraftFile draft = authorDraft(campaign);
			long salt = current.contract().salt();
			Sha256 operation = authorOperation(campaign, current, "test revision", request.test());
			SessionResult result;
			try
			{
				result = author(port, protocol.request(staged, examination), draft, operation, salt, "");
			}
			catch (AssertionCheckRun.Deferred e)
			{
				return Examined.notice(e.getMessage() + " Run `continue` to resume the assertion checks.");
			}
			catch (AssertionCheckRun.Unavailable e)
			{
				pauseAssertionChecks(store, campaign, e.getMessage(), "");
				return Examined.notice(assertionChecksPaused(campaign.header().id()));
			}
			if (!(result instanceof SessionResult.Completed completed))
				return Examined.notice(session + " " + describe(result) + " Run `continue` again to retry.");
			TestRevisionProtocol.Result outcome;
			LintFlow.Checked linted = null;
			try
			{
				outcome = protocol.result(completed, staged, examination, checks);
				if (outcome instanceof TestRevisionProtocol.Result.Revised revised)
				{
					// The evaluated checks run while this call holds the session's assessment; a refusal opens a lint
					// repair round instead of ending the test revision
					LintState earlier = store.readLintState(id).orElseGet(LintState::start);
					if (revisions.isEmpty())
					{
						// The tests that the revision leaves as confirmed keep their pass
						Set<String> kept = new HashSet<>();
						for (PromptTest test : current.contract().tests())
							kept.add(test.id());
						kept.remove(request.test());
						earlier = earlier.renewed(kept);
					}
					else
						earlier = earlier.restarted(request.test());
					linted = lintFlow(root, store, campaign, fork, staged, stored.profiles(),
						stored.harnesses(), null, sliceStart, "Run `continue` again", null).
						check(revised.proposal(), earlier, checks, Set.of(request.test()));
				}
			}
			catch (AssertionCheckRun.Deferred e)
			{
				return Examined.notice(e.getMessage() + " Run `continue` to resume the assertion checks.");
			}
			catch (AssertionCheckRun.Unavailable e)
			{
				pauseAssertionChecks(store, campaign, e.getMessage(), "");
				return Examined.notice(assertionChecksPaused(campaign.header().id()));
			}
			catch (AssertionCheckRun.Interrupted e)
			{
				throw (InterruptedException) e.getCause();
			}
			catch (InvalidProposalException e)
			{
				draft.delete();
				recordAuthorUsage(store, campaign, completed);
				return Examined.notice(session + " is invalid: " + String.join("; ", e.problems()) +
					". Run `continue` again to retry.");
			}
			if (linted != null && linted.pause() instanceof LintFlow.Outcome.Paused paused)
			{
				// The session's result stays kept and the revision is not stored, so that `retry` examines the test
				// again from that result and runs the evaluated checks that the pause held back
				Campaign pausedCampaign = Transitions.apply(require(store, id, true),
					new CampaignEvent.LintPaused(paused.decision()));
				store.replaceSnapshot(pausedCampaign);
				return Examined.notice(lintPausedNotice(pausedCampaign));
			}
			campaign = recordAuthorUsage(store, require(store, id, true), completed);
			switch (outcome)
			{
				case TestRevisionProtocol.Result.Revised revised ->
				{
					PromptTest before = current.contract().findTest(request.test()).orElseThrow();
					PromptTest after = revised.proposal().contract().findTest(request.test()).orElseThrow();
					revisions.add(new TestRevision(campaign.lineage().number(), request.test(), before.scenario().render(),
						after.scenario().render(), revised.reasons()));
					current = revised.proposal().withEvaluatedReports(current.evaluatedReports()).withEvaluatedReport(
						request.test(), checks.reports().getOrDefault(request.test(), DerivedProposal.TestReport.EMPTY));
					revisionFile.write(current, stored, revisions, blocked);
					store.writeLintState(id, Objects.requireNonNull(linted).state());
				}
				// A sound test is recorded at once, so a later failed session does not examine it again
				case TestRevisionProtocol.Result.Sound sound -> apply(root, campaign,
					List.of(new CampaignEvent.ReportTestSound(request.test(), sound.reasons())), lock);
				case TestRevisionProtocol.Result.Blocked block ->
				{
					blocked.add(new CampaignEvent.BlockTestRevision(request.test(), block.reason(), block.reasons(),
						block.proposedChange()));
					revisionFile.write(current, stored, revisions, blocked);
				}
			}
			draft.delete();
		}
		return new Examined(current, revisions, blocked, null);
	}

	/**
	 * What the test revision sessions decided.
	 *
	 * @param current the confirmed contract with every corrected test
	 * @param revisions the corrections, one per corrected test
	 * @param blocked the test revisions that cannot proceed
	 * @param notice a notice that a session failed or its result is invalid, or {@code null} if every session ended
	 */
	private record Examined(DerivedProposal current, List<TestRevision> revisions,
		List<CampaignEvent.BlockTestRevision> blocked, String notice)
	{
		/**
		 * Identifies decisions that the revision checkpoint already holds.
		 *
		 * @return the tests with a correction or a reason they cannot be corrected
		 */
		Set<String> completedTests()
		{
			Set<String> completed = new HashSet<>();
			for (TestRevision revision : revisions)
				completed.add(revision.test());
			for (CampaignEvent.BlockTestRevision block : blocked)
				completed.add(block.test());
			return completed;
		}

		/**
		 * Returns the outcome of sessions that did not all end.
		 *
		 * @param notice the notice
		 * @return the outcome
		 */
		static Examined notice(String notice)
		{
			return new Examined(null, List.of(), List.of(), notice);
		}
	}

	/**
	 * Restores a stored proposal and validates it against the project.
	 *
	 * @param contractAuthor the contract author's protocol
	 * @param stored the stored proposal
	 * @return the proposal
	 * @throws IOException if the stored proposal is invalid
	 */
	private DerivedProposal restore(ContractAuthorProtocol contractAuthor, ProposalFile.Stored stored)
		throws IOException
	{
		try
		{
			return stored.restore(contractAuthor.proposal(stored.derivation(), stored.draft(),
				stored.observedSources(), stored.profiles(), stored.salt(), stored.replaced()));
		}
		catch (InvalidProposalException e)
		{
			throw new IOException("The stored proposal is invalid: " + String.join("; ", e.problems()), e);
		}
	}

	/**
	 * Returns the file that holds a campaign's revised contract while its guard pilot has not ended.
	 *
	 * @param id the campaign's identifier
	 * @return the file
	 * @throws IOException if the host session's CAT session directory cannot be opened
	 */
	private RevisionFile revisionFile(String id) throws IOException
	{
		return new RevisionFile(heldOutDirectory(id), scope.json(), scope.fileReplacer());
	}

	/**
	 * Deletes a campaign's stored test revision, if it has one, and the draft directories that only it needed.
	 *
	 * @param id the campaign's identifier
	 * @throws IOException if a file cannot be deleted
	 */
	private void discardRevision(String id) throws IOException
	{
		if (!revisionFile(id).delete())
			return;
		Path heldOut = heldOutDirectory(id);
		Optional<ProposalFile.Stored> confirmed = new ProposalFile(heldOut, scope.json(), scope.fileReplacer()).read();
		if (confirmed.isPresent())
			DraftDirectory.keepOnly(heldOut, confirmed.get().draft());
	}

	/**
	 * Stores a contract whose tests a test revision corrected, runs its guard pilot and returns the events that
	 * start its lineage under the confirmed prompt certification scope.
	 * <p>
	 * The caller holds the campaign's write lock, so no other process writes the campaign meanwhile.
	 *
	 * @param root the project root
	 * @param campaign the campaign
	 * @param fork the campaign's fork
	 * @param revised the confirmed proposal with the corrected tests
	 * @param profiles the confirmed proposal's profile evidence
	 * @param harnesses the harness reports to persist with the revised contract
	 * @param revisions the changes, one per corrected test
	 * @param sliceStart when the command started, which bounds the pilot
	 * @param proposals keeps the corrected contract when lint repairs it
	 * @return the events that start the lineage, or a notice that the slice ended before lint or the pilot did
	 * @throws CommandRefusedException if the fork does not hold the revised contract's files, or something else blocks
	 *   confirming it
	 * @throws IOException if the proposal, the pilot or the workspace cannot be read or written
	 * @throws InterruptedException if the thread is interrupted while it waits for a pilot session
	 */
	private RevisedContract revisedContract(Path root, Campaign campaign, ForkView fork,
		DerivedProposal revised, ProfileEvidence profiles, Map<Harness, HarnessMetadata> harnesses,
		List<TestRevision> revisions, Instant sliceStart, LintFlow.Proposals proposals)
		throws CommandRefusedException, IOException, InterruptedException
	{
		Set<Path> participants = participants(root, revised);
		if (!unheld(fork, participants).isEmpty())
			fork = fork.extend(root, participants);
		PluginCheck plugin = pluginCheck(root, campaign, fork);
		CampaignStore store = scope.store();
		Optional<LintState> lintState = store.readLintState(campaign.header().id());
		// The corrected tests pass lint before their pilot; a campaign confirmed before lint has no lint state until
		// its next test revision
		if (lintState.isPresent())
		{
			LintFlow.Outcome outcome = lintFlow(root, store, campaign, fork, null, profiles, harnesses, plugin,
				sliceStart, "Run `continue` again", proposals).run(revised, lintState.get());
			if (!(outcome instanceof LintFlow.Outcome.Passed) && background && stopRequested())
				return new RevisedContract(List.of(new CampaignEvent.Cancel()), null);
			switch (outcome)
			{
				case LintFlow.Outcome.Passed passed -> revised = passed.proposal();
				case LintFlow.Outcome.Running running ->
				{
					if (background)
						lintRunning = true;
					return new RevisedContract(List.of(), running.notice());
				}
				case LintFlow.Outcome.Paused paused ->
				{
					return new RevisedContract(List.of(new CampaignEvent.LintPaused(paused.decision())), null);
				}
				case LintFlow.Outcome.Unavailable _ ->
				{
					return new RevisedContract(List.of(
						new CampaignEvent.ReportUnavailable(Outcome.INELIGIBLE_TRIAL_EFFECT)), null);
				}
			}
			campaign = require(store, campaign.header().id(), true);
		}
		selectEvaluators(store, campaign, fork, revised, harnesses);
		if (background && stopRequested())
			return new RevisedContract(List.of(new CampaignEvent.Cancel()), null);
		Map<String, PilotResult> pilots = pilot(root, campaign, fork, revised, plugin,
			new PilotSlice(scope.clock(), runSettings(), runInterrupts(), sliceStart), harnesses);
		if (background && stopRequested())
			return new RevisedContract(List.of(new CampaignEvent.Cancel()), null);
		Optional<String> pause = GuardPilot.pauseReason(pilots);
		// If the pilot paused, the user chooses whether to retry the saved revision's pilot.
		if (pause.isPresent())
			return new RevisedContract(List.of(new CampaignEvent.PilotFailed(pause.get())), null);
		// The slice ended with trials to run, so the host agent repeats `continue`, which continues the pilot before any
		// round
		if (GuardPilot.endedBySlice(pilots))
			return new RevisedContract(List.of(), pilotProgress(pilots, "Run `continue` again"));
		// The proposal previews its confirmation, which needs the campaign that awaits the revised contract
		CampaignEvent.ReviseTests revise = new CampaignEvent.ReviseTests(revisions);
		Proposal proposal = proposal(root, Transitions.apply(campaign, revise), fork, revised, pilots, plugin);
		PromptCertificationScope promptCertificationScope = campaign.contract().profiles().scope();
		if (!proposal.isConfirmable(promptCertificationScope))
			throw new CommandRefusedException(proposal.confirmationRefusal(promptCertificationScope));
		requireParticipantsHeld(root, campaign.header().id(), fork, revised, trialSelection(root, campaign, revised));
		// The stored proposal changes only once nothing blocks confirming it, so it stays the confirmed contract's
		new ProposalFile(heldOutDirectory(campaign.header().id()), scope.json(), scope.fileReplacer()).write(revised,
			profiles, harnesses);

		List<CampaignEvent> events = new ArrayList<>();
		events.add(revise);
		events.addAll(moveOnto(campaign, fork));
		boolean migratingExamples = exampleRevision(campaign).isPresent();
		events.addAll(confirmation(proposal, promptCertificationScope, harnesses, campaign, fork.workspace(),
			migratingExamples));
		return new RevisedContract(events, null);
	}

	/**
	 * The outcome of the guard pilot that a test revision's corrected contract runs.
	 *
	 * @param events the events that start the revised contract's lineage, or that pause the campaign; empty if the
	 *   pilot is unfinished
	 * @param unfinished a notice that says how far the pilot is and how to continue it, or {@code null} if the pilot
	 *   ended
	 */
	private record RevisedContract(List<CampaignEvent> events, String unfinished)
	{
	}

	/**
	 * Renders the evidence section of each failure of a test revision request, as an evaluator receives it, against the
	 * project as the failure's trial started. A failure whose trial's transcript, effects or initial project are no
	 * longer retained has no section.
	 *
	 * @param request the request
	 * @return each rendered section, by failure identifier
	 * @throws IOException if a retained trial's evidence cannot be read
	 */
	private Map<String, String> evidenceSections(TestRevisionRequest request) throws IOException
	{
		Map<String, String> sections = new HashMap<>();
		for (Map.Entry<String, Failure> failure : request.failures().entrySet())
		{
			TrialFiles files = failure.getValue().files();
			if (Files.isRegularFile(files.transcript()) && Files.isDirectory(files.effects()) &&
				Files.isDirectory(files.initialProject()))
			{
				SessionEvidence activity = scope.sessions().readEvidence(files.transcript());
				sections.put(failure.getKey(), EvidenceSection.render(activity, files.transcript(), files.effects(),
					files.initialProject()));
			}
		}
		return sections;
	}

	/**
	 * Ends a failure reason with one period.
	 *
	 * @param reason the reason, which may already end with a period
	 * @return the reason as a sentence
	 */
	private static String sentence(String reason)
	{
		if (reason.endsWith("."))
			return reason;
		return reason + ".";
	}

	/**
	 * Describes why a session did not complete.
	 *
	 * @param result the session's result
	 * @return the description, as a predicate that ends with a period
	 * @throws IllegalArgumentException if the session completed
	 */
	private String describe(SessionResult result)
	{
		return switch (result)
		{
			case SessionResult.Completed _ -> throw new IllegalArgumentException("The session completed");
			case SessionResult.Failed failed -> "did not complete: " + sentence(failed.reason());
			case SessionResult.LaunchRefused refused -> "did not start. " + refused.reason();
			case SessionResult.Interrupted _ -> "was interrupted.";
			case SessionResult.Refused refused ->
			{
				if (refused.afterLongestHold())
				{
					yield "was refused by the provider after a 30-minute hold of " + scope.harness().commandName() +
						" requests.";
				}
				if (refused.hold().endsAt().isAfter(scope.clock().instant()))
					yield "was refused by the provider until " + refused.hold().endsAt() + ".";
				yield "was refused by the provider.";
			}
			case SessionResult.RateLimited limited ->
			{
				if (limited.hold().endsAt().isAfter(scope.clock().instant()))
				{
					yield "was rejected because of a rate limit until " + limited.hold().endsAt() + ".";
				}
				yield "was rejected because of a rate limit.";
			}
		};
	}

	@Override
	public CommandResult status(String subject) throws CommandRefusedException, IOException
	{
		requireThat(subject, "subject").isNotNull();
		return withCleanup(_ -> statusBody(subject));
	}

	/**
	 * Reports a campaign by its identifier or its target, or the prompt certification record of a target without a
	 * campaign.
	 *
	 * @param subject the campaign's identifier, or a target relative to the working directory
	 * @return the result
	 * @throws CommandRefusedException if the subject names neither a campaign nor a prompt certification record, or names
	 *   a target outside the project
	 * @throws IOException if the store, the record or a prompt file cannot be read
	 */
	private CommandResult statusBody(String subject) throws CommandRefusedException, IOException
	{
		Path root = scope.projectRoot();
		CampaignStore store = scope.store();
		boolean isId = Commands.isCampaignId(subject);
		if (isId)
		{
			Optional<Campaign> campaign = store.load(subject);
			if (campaign.isPresent())
				return reportSavedStatus(root, campaign.get());
			Path archived = backgroundArchive(subject);
			if (Files.isRegularFile(archived))
			{
				ObjectNode saved = (ObjectNode) scope.json().readTree(Files.readString(archived));
				List<String> notices = new ArrayList<>();
				if (Files.isRegularFile(noticeFailureFile(subject)))
					notices.add(Files.readString(noticeFailureFile(subject)));
				return new CommandResult(null, null, null, null, null, null, notices, saved);
			}
			Optional<SessionCampaign> other = loadFromOtherSession(subject);
			if (other.isPresent())
				return reportOtherSession(root, other.get());
		}

		Path absolute = scope.directory().toRealPath().resolve(subject).normalize();
		// A target that no longer exists may still have a campaign or a record
		if (Files.exists(absolute))
			absolute = absolute.toRealPath();
		requireInsideProject(root, absolute);
		Optional<Registry.OwnedHeader> header = Registry.ofTarget(headers(), root, absolute);
		if (header.isPresent() && header.get().header().lifecycle().isResumable())
			return report(root, header.get());

		// A finished campaign must not hide a prompt certification that a later campaign delivered
		Path relative = root.relativize(absolute);
		PromptCertificationHistory history = history(root, relative);
		if (history.entries().isEmpty() && header.isPresent())
			return report(root, header.get());
		if (history.entries().isEmpty())
		{
			String absent = "no campaign or prompt certification record exists for " + relative + ".";
			if (isId)
				throw new CommandRefusedException("No campaign has the identifier " + subject + ", and " + absent);
			throw new CommandRefusedException("N" + absent.substring(1), null,
				CommandRefusedException.Reason.NO_CAMPAIGN_OR_CERTIFICATION_RECORD);
		}
		Entries files = path -> InventoryScanner.entry(root, path);
		MeasurementIdentity known = environment(files);
		return CommandResult.of(promptCertificationStatus(history, files, known,
			record -> record.parameters().minimumPassRate()));
	}

	/**
	 * A campaign and the session that started it.
	 *
	 * @param sessionId the ID of the session that started the campaign
	 * @param campaign the campaign
	 */
	private record SessionCampaign(String sessionId, Campaign campaign)
	{
	}

	/**
	 * Loads a campaign that another session of the project started, and reads its files from that session's CAT session
	 * directory for the rest of the command.
	 *
	 * @param id the campaign's identifier
	 * @return the campaign, or empty if no other session has it
	 * @throws CommandRefusedException if the environment names no host session
	 * @throws IOException if the campaigns cannot be read
	 */
	private Optional<SessionCampaign> loadFromOtherSession(String id) throws CommandRefusedException, IOException
	{
		SessionDirectory host = scope.sessionDirectory();
		for (Map.Entry<String, Path> session : host.campaignsBySession().entrySet())
		{
			if (session.getKey().equals(host.sessionId()))
				continue;
			Optional<Campaign> campaign = new FileCampaignStore(session.getValue(), scope.projectRoot(), scope.json(),
				scope.fileReplacer()).load(id);
			if (campaign.isPresent())
			{
				otherSessionCampaigns.put(id, session.getValue());
				return Optional.of(new SessionCampaign(session.getKey(), campaign.get()));
			}
		}
		return Optional.empty();
	}

	/**
	 * Reports a campaign of any session.
	 *
	 * @param root the project root
	 * @param owner the campaign and the session that started it
	 * @return the result
	 * @throws CommandRefusedException if the environment names no host session
	 * @throws IOException if the campaign cannot be read
	 */
	private CommandResult report(Path root, Registry.OwnedHeader owner) throws CommandRefusedException, IOException
	{
		String id = owner.header().id();
		if (owner.sessionId().equals(scope.sessionDirectory().sessionId()))
			return reportSavedStatus(root, require(scope.store(), id, false));
		SessionCampaign other = loadFromOtherSession(id).orElseThrow(() ->
			new IOException("Campaign " + id + " of session " + owner.sessionId() + " was removed while it was read."));
		return reportOtherSession(root, other);
	}

	/**
	 * Reports a campaign that another session started, with a notice that names that session.
	 *
	 * @param root the project root
	 * @param other the campaign and the session that started it
	 * @return the result
	 * @throws CommandRefusedException if an evaluated assertion of the campaign has no valid evaluator setting; the
	 *   refusal names the session that owns the campaign and the command that resumes it, where the user can run the
	 *   choices that it offers
	 * @throws IOException if the campaign's fork cannot be read
	 */
	private CommandResult reportOtherSession(Path root, SessionCampaign other)
		throws CommandRefusedException, IOException
	{
		Registry.OwnedHeader owner = new Registry.OwnedHeader(other.sessionId(), other.campaign().header());
		String ownership = "Campaign " + owner.header().id() + " " + ownership(owner);
		return reportSavedStatus(root, other.campaign(), Optional.of(ownership)).withNotices(List.of(ownership));
	}

	/**
	 * Reports saved progress, including lint or a guard pilot that can continue without a user decision.
	 *
	 * @param root the project root
	 * @param campaign the campaign snapshot
	 * @return the status result
	 * @throws CommandRefusedException if an evaluated assertion of the campaign has no valid evaluator setting
	 * @throws IOException if the lint state, the pilot checkpoint or other status evidence cannot be read
	 */
	private CommandResult reportSavedStatus(Path root, Campaign campaign) throws CommandRefusedException, IOException
	{
		return reportSavedStatus(root, campaign, startedByOtherHarness(campaign));
	}

	/**
	 * Reports saved progress, including lint or a guard pilot that can continue without a user decision.
	 *
	 * @param root the project root
	 * @param campaign the campaign snapshot
	 * @param owner the sentences that say who owns the campaign and where to run the choices that a refusal offers,
	 *   or empty if this session owns the campaign
	 * @return the status result
	 * @throws CommandRefusedException if an evaluated assertion of the campaign has no valid evaluator setting
	 * @throws IOException if the lint state, the pilot checkpoint or other status evidence cannot be read
	 */
	private CommandResult reportSavedStatus(Path root, Campaign campaign, Optional<String> owner)
		throws CommandRefusedException, IOException
	{
		requireEvaluatorSettings(campaign, owner);
		String id = campaign.header().id();
		// A background driver reads its own campaign while it holds the lock
		boolean runsElsewhere = !background && isHeld(id);
		CommandResult result = savedStatus(root, campaign);
		// Only the session that owns a campaign which can continue may run, change or deliver it
		if (owner.isPresent() && campaign.lifecycle().isResumable())
			return result.withContinuation(Continuation.RESUME_OWNER);
		if (runsElsewhere && result.status().continuation().operation() != Continuation.Operation.REPORT)
			return result.withContinuation(Continuation.WAIT);
		return result;
	}

	/**
	 * Indicates whether a process holds a campaign's write lock now. Reads only: a campaign that no command locked
	 * yet has no lock file, and none is created for it.
	 *
	 * @param id the campaign's identifier
	 * @return {@code true} if the lock is held
	 * @throws IOException if the lock cannot be tried
	 */
	private boolean isHeld(String id) throws IOException
	{
		Path file = lockFile(id);
		if (!Files.isRegularFile(file))
			return false;
		Optional<CampaignLock> free = CampaignLock.tryAcquire(scope.fileLocks(), file);
		if (free.isEmpty())
			return true;
		free.get().close();
		return false;
	}

	/**
	 * Reports the saved progress of a campaign from what its files hold.
	 *
	 * @param root the project root
	 * @param campaign the campaign snapshot
	 * @return the status result
	 * @throws IOException if the lint state, the pilot checkpoint or other status evidence cannot be read
	 */
	private CommandResult savedStatus(Path root, Campaign campaign) throws IOException
	{
		if (campaign.lifecycle() == Lifecycle.ACTIVE && (!campaign.isConfirmed() || campaign.revisionRequested()) &&
			campaign.pending() == null)
		{
			if (authorDraft(campaign).read().isPresent())
				return report(root, campaign, null, null, true);
			String id = campaign.header().id();
			// The campaign may belong to another session, whose store holds its lint state
			Optional<LintState> lint = new FileCampaignStore(campaignsOf(id), root, scope.json(),
				scope.fileReplacer()).readLintState(id);
			if (lint.isPresent() && lint.get().unfinished())
				return report(root, campaign, null, null, true);
			Map<String, PilotResult> pilots = pilotFile(campaign).read();
			if (GuardPilot.hasUnfinishedCheckpoint(pilots) && GuardPilot.pauseReason(pilots).isEmpty())
				return report(root, campaign, null, null, true);
		}
		return report(root, campaign, null, null);
	}

	/**
	 * Compares the latest entry of each harness with the prompt files and conditions that exist now.
	 *
	 * @param history the target's prompt certification history, which holds at least one entry
	 * @param files the files that exist now
	 * @param known the conditions that CAT knows now
	 * @param minimumPassRate the minimum pass rate {@code p_min} that a record must prove now
	 * @return the status
	 * @throws IOException if a prompt file cannot be read
	 */
	private static PromptCertificationStatus promptCertificationStatus(PromptCertificationHistory history, Entries files,
		MeasurementIdentity known, Function<PromptCertificationRecord, BigDecimal> minimumPassRate) throws IOException
	{
		Map<Path, Sha256> promptFiles = new TreeMap<>();
		for (HistoryEntry delivered : history.latest())
		{
			for (Path path : delivered.promptFiles().keySet())
			{
				Optional<FileEntry> entry = files.entry(path);
				if (entry.isPresent() && entry.get() instanceof FileEntry.RegularFile file)
					promptFiles.put(path, file.contentHash());
			}
		}
		return PromptCertificationStatus.of(history, promptFiles, known, minimumPassRate);
	}

	/**
	 * Reads the prompt certification history of a target.
	 *
	 * @param root the project root
	 * @param target the target, relative to the project
	 * @return the history, which is empty if the target has never been prompt certified
	 * @throws IOException if the history file exists but cannot be read
	 */
	private PromptCertificationHistory history(Path root, Path target) throws IOException
	{
		Path file = root.resolve(PromptTestLocations.promptCertificationHistory(target));
		if (!Files.exists(file, LinkOption.NOFOLLOW_LINKS))
			file = root.resolve(PromptTestLocations.earlierPromptCertificationHistory(target));
		if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS))
			return PromptCertificationHistory.EMPTY;
		return new PromptCertificationHistoryJson(scope.json()).read(file);
	}

	@Override
	public CommandResult approve(String campaign, String proposalId,
		PromptCertificationScope promptCertificationScope) throws CommandRefusedException, IOException
	{
		requireThat(proposalId, "proposalId").isNotNull();
		requireThat(promptCertificationScope, "promptCertificationScope").isNotNull();
		return withCurrentDecision(campaign, () -> withCleanup(_ ->
		{
			Path root = scope.projectRoot();
			CampaignStore store = scope.store();
			require(store, campaign, true);
			try (CampaignLock lock = lock(campaign, () -> requireConfirmable(root, require(store, campaign, true))))
			{
				return confirmHeld(root, require(store, campaign, true), proposalId, promptCertificationScope, lock);
			}
		}));
	}

	/**
	 * Refuses a confirmation that the campaign cannot take: the campaign waits for none, a failure that the user must
	 * decide on stands before the proposal, the campaign holds no usable fork, no proposal is stored, or its prompt
	 * tests have not all passed lint. A campaign whose optimization worktree directory is gone gets a new worktree
	 * before its stored proposal is read, whether or not the confirmation is then refused.
	 *
	 * @param root   the project root
	 * @param loaded the campaign
	 * @return the proposal that the campaign lets the user confirm
	 * @throws CommandRefusedException if the campaign does not let its proposal be confirmed
	 * @throws IOException             if the fork, the stored proposal, the proposal draft or the lint record cannot
	 *                                 be read, or the fork's worktree cannot be recreated
	 */
	private ConfirmableProposal requireConfirmable(Path root, Campaign loaded)
		throws CommandRefusedException, IOException
	{
		requireAwaitsConfirmation(loaded);
		String campaign = loaded.header().id();
		if (loaded.pending() instanceof PendingDecision.AssertionCheckFailure)
			throw CommandRefusedException.stateConflict(assertionChecksPaused(campaign));
		if ((!loaded.isConfirmed() || loaded.revisionRequested()) && authorDraft(loaded).read().isPresent())
		{
			throw CommandRefusedException.stateConflict("Run `start` to finish the proposal's assertion checks before " +
				"confirming it.");
		}
		if (loaded.pending() instanceof PendingDecision.PilotFailure)
		{
			throw CommandRefusedException.stateConflict("Campaign " + campaign + " has no proposal to confirm yet. " +
				pilotPausedNotice(loaded));
		}
		if (loaded.pending() instanceof PendingDecision.ContractRevision)
		{
			throw CommandRefusedException.stateConflict("Campaign " + campaign + " has no proposal to confirm yet. " +
				revisionPausedNotice(loaded));
		}
		if (loaded.pending() instanceof PendingDecision.LintPaused)
			throw CommandRefusedException.stateConflict(lintPausedNotice(loaded));
		// A campaign that lacks both a fork and a proposal is refused for the fork: the commands that the refusal for
		// the proposal names cannot derive a proposal without the fork
		ForkView fork = openFork(root, loaded);
		DerivedProposal derived = stored(root, loaded).orElseThrow(() -> CommandRefusedException.stateConflict(
			"Campaign " + campaign + " has no proposal to confirm. Run `request-changes` or `start` to derive one."));
		if (!loaded.isConfirmed() || loaded.revisionRequested())
		{
			Optional<LintState> lint = scope.store().readLintState(campaign);
			if (lint.isEmpty() || !lint.get().passedAll(derived.contract().tests().stream().map(PromptTest::id).
				toList()))
			{
				throw CommandRefusedException.stateConflict("Campaign " + campaign + " cannot be confirmed until every " +
					"prompt test passes lint. Run `start` to continue lint, which then runs the guard pilot.");
			}
		}
		return new ConfirmableProposal(fork, derived);
	}

	/**
	 * A proposal that its campaign lets the user confirm.
	 *
	 * @param fork    the campaign's fork, which holds the proposal's frozen sources
	 * @param derived the stored proposal
	 */
	private record ConfirmableProposal(ForkView fork, DerivedProposal derived)
	{
	}

	/**
	 * Refuses a confirmation that arrives for a campaign that waits for none: one that ended, or one whose contract is
	 * confirmed while no revision of it was requested.
	 *
	 * @param campaign the campaign
	 * @throws CommandRefusedException if the campaign waits for no confirmation
	 */
	private static void requireAwaitsConfirmation(Campaign campaign) throws CommandRefusedException
	{
		requireActive(campaign);
		if (campaign.isConfirmed() && !campaign.revisionRequested())
		{
			throw CommandRefusedException.stateConflict("Campaign " + campaign.header().id() + " does not accept this " +
				"command now: A contract is confirmed and no revision was requested");
		}
	}

	/**
	 * Refuses a command that arrives for a campaign that ended.
	 *
	 * @param campaign the campaign
	 * @throws CommandRefusedException if the campaign is not active
	 */
	private static void requireActive(Campaign campaign) throws CommandRefusedException
	{
		if (campaign.lifecycle() != Lifecycle.ACTIVE)
		{
			throw CommandRefusedException.stateConflict("Campaign " + campaign.header().id() + " does not accept this " +
				"command now: The campaign is " + campaign.lifecycle() + ", not ACTIVE");
		}
	}

	/**
	 * Confirms the stored proposal of a campaign whose write lock this command holds.
	 *
	 * @param root the project root
	 * @param loaded the campaign
	 * @param proposalId the ID of the proposal that the user reviewed
	 * @param promptCertificationScope the prompt certification scope that the user confirmed
	 * @param lock the campaign's write lock
	 * @return the result
	 * @throws CommandRefusedException if the campaign has no confirmable proposal, its proposal is not the one that
	 *   {@code proposalId} names, or the campaign does not accept the confirmation
	 * @throws IOException if the store or the workspace fails
	 */
	private CommandResult confirmHeld(Path root, Campaign loaded, String proposalId,
		PromptCertificationScope promptCertificationScope, CampaignLock lock)
		throws CommandRefusedException, IOException
	{
		ConfirmableProposal confirmable = requireConfirmable(root, loaded);
		DerivedProposal derived = confirmable.derived();
		ForkView fork = confirmable.fork();
		// A revision after confirmation runs on the files that its presentation recorded beside the fork's
		ForkView measured = fork;
		if (loaded.isConfirmed())
			measured = fork.including(participants(root, derived));
		PluginCheck plugin = pluginCheck(root, loaded, measured);
		// A presentation shows no stored pilot for a proposal whose trials cannot run a guard pilot
		Map<String, PilotResult> pilots = Map.of();
		if (canPilot(loaded, measured, derived, plugin))
			pilots = pilotFile(loaded).read();
		Proposal proposal = reviewedProposal(root, scope.store(), loaded, measured, derived, pilots, plugin);
		// Another command can replace the proposal after the user reviewed it, and approving the replacement would
		// start work that the user never saw
		if (!proposal.id().equals(proposalId))
		{
			throw CommandRefusedException.stateConflict("The proposal of campaign " + loaded.header().id() +
				" changed, so " + proposalId + " does not name it and nothing was approved. Run `start " +
				PortablePaths.text(relativeTarget(loaded)) + "` to show the current proposal, and approve it only after " +
				"the user reviews it.");
		}
		List<String> missingExamples = derived.contract().tests().stream().
			flatMap(test -> AssertionChecks.missingExamples(test).stream()).toList();
		if (!missingExamples.isEmpty())
		{
			throw new CommandRefusedException(String.join("\n", missingExamples) +
				"\nRun `request-changes` with feedback to regenerate the proposal.");
		}
		try
		{
			verifyHarnessConditions(root, loaded, fork);
		}
		catch (InterruptedException e)
		{
			Thread.currentThread().interrupt();
			InterruptedIOException interrupted = new InterruptedIOException("Interrupted while validating harnesses");
			interrupted.initCause(e);
			throw interrupted;
		}
		if (!proposal.isConfirmable(promptCertificationScope))
			throw new CommandRefusedException(proposal.confirmationRefusal(promptCertificationScope));
		SourceSelection selection = trialSelection(root, loaded, derived);
		requireParticipantsHeld(root, loaded.header().id(), measured, derived, selection);
		requireFreshPilot(loaded, measured, derived, selection, plugin, pilots);
		List<CampaignEvent> events = new ArrayList<>(moveOnto(loaded, measured));
		events.addAll(confirmation(proposal, promptCertificationScope, reports(loaded), loaded, measured.workspace(),
			false));
		return apply(root, loaded, events, lock);
	}

	/**
	 * Verifies that the first proposal's pilot in each harness still matches the current evaluator and trial conditions.
	 * The harness probe alone does not verify the owner evaluator version that a sole harness's pilot used.
	 *
	 * @param campaign the campaign awaiting confirmation
	 * @param fork the proposal's frozen sources
	 * @param derived the proposal
	 * @param selection the sources the trials receive
	 * @param plugin the trial plugin check
	 * @param pilots the displayed pilot results
	 * @throws IOException if the frozen sources or trial ports cannot be read
	 * @throws CommandRefusedException if the pilot's measurement conditions changed
	 */
	private void requireFreshPilot(Campaign campaign, ForkView fork, DerivedProposal derived,
		SourceSelection selection, PluginCheck plugin, Map<String, PilotResult> pilots)
		throws IOException, CommandRefusedException
	{
		if (campaign.isConfirmed() || pilots.isEmpty())
			return;
		Map<Harness, List<TrialPlugin>> plugins = new EnumMap<>(Harness.class);
		for (Harness harness : campaign.header().evaluationHarnesses())
		{
			if (plugin.byHarness().isEmpty())
				plugins.put(harness, plugin.plugins());
			else
				plugins.put(harness, harnessPlugins(campaign).get(harness));
		}
		GuardPilot pilot = guardPilot(campaign, fork).withChecks(selectionPlan(campaign, derived.contract()).pilotChecks());
		if (!pilot.matchesStored(derived.contract(), plugins, pilotControl(campaign, fork, derived), selection, pilots))
		{
			throw new CommandRefusedException("The guard pilot ran under measurement conditions that have changed. " +
				"Run `start` for the same target to see the proposal with a refreshed guard pilot before confirming it.");
		}
	}

	/**
	 * Requires that the fork holds the derived prompt sources of the proposal that the user confirms, which presenting
	 * the proposal recorded, so that trials never read a live file.
	 *
	 * @param root      the project root
	 * @param campaign  the campaign's identifier
	 * @param fork      the fork that the confirmed contract runs on
	 * @param derived   the proposal that the user confirms
	 * @param selection the files of the candidate that every trial receives at their own paths
	 * @throws CommandRefusedException if the fork lacks a file that the proposal needs, a workspace file of a prompt
	 *   test would replace a file of the fork that every trial receives, or a workspace file is a copy of a file that
	 *   every trial receives
	 * @throws IOException             if the file that a workspace file's source leads to cannot be determined, or a link
	 *                                 of the fork cannot be resolved
	 */
	private static void requireParticipantsHeld(Path root, String campaign, ForkView fork, DerivedProposal derived,
		SourceSelection selection) throws IOException, CommandRefusedException
	{
		Set<String> promptCopies = promptFileCopies(root, fork.inventory(), derived.contract(), selection);
		if (!promptCopies.isEmpty())
		{
			throw new CommandRefusedException("These workspace files of the proposal's prompt tests are copies of files " +
				"that every trial already receives from its candidate, so each copy would stand in for the " +
				"candidate's version: " + String.join("; ", promptCopies) + ". Run `request-changes` with feedback that " +
				"removes these links from the tests' " + PromptTestFiles.WORKSPACE + "/ directories.");
		}
		requireFreeWorkspacePaths(campaign, fork.inventory(), derived.contract(), selection);
		String unheld = unheld(fork, participants(root, derived));
		if (unheld.isEmpty())
			return;
		throw new CommandRefusedException("These files appeared after CAT presented the proposal, so its guard pilot " +
			"did not see them: " + unheld + ". Run `start` for the same target again so that CAT presents the " +
			"proposal with them.");
	}

	/**
	 * Refuses a contract whose prompt tests have a workspace file that would replace a file of the fork that every trial
	 * receives, or that needs a directory where every trial receives a file.
	 *
	 * @param campaign  the campaign's identifier
	 * @param inventory the files of the fork
	 * @param contract  the contract
	 * @param selection the files of the candidate that every trial receives
	 * @throws CommandRefusedException if a workspace file collides
	 * @throws IOException             if a link of the fork cannot be resolved
	 */
	private static void requireFreeWorkspacePaths(String campaign, FileInventory inventory, Contract contract,
		SourceSelection selection) throws IOException, CommandRefusedException
	{
		Set<String> collisions = collisionsOf(inventory, contract, selection);
		if (collisions.isEmpty())
			return;
		throw new CommandRefusedException("These workspace files of the proposal's prompt tests collide with project " +
			"files, so the trials could not receive them: " + String.join(", ", collisions) + ". Run `request-changes` " +
			"on campaign " + campaign + " with feedback that asks for other paths.");
	}

	/**
	 * Returns the workspace files of a contract's prompt tests that are copies of a file that every trial receives from
	 * its candidate. A trial receives such a file at the file's own path, or through a symbolic link of the project that
	 * leads to a copy of it, such as a link to the file's directory. The file is found at the source's path, or at the
	 * path that the source leads to through the project's links. A file of a test root is never one, because trials do
	 * not receive the test roots.
	 *
	 * @param root      the project root
	 * @param inventory the files of the fork
	 * @param contract  the contract
	 * @param selection the files of the candidate that every trial receives at their own paths
	 * @return one description of each copy, naming its prompt test, path and source; the file that every trial receives,
	 *   when the source leads elsewhere; and the symbolic link, when trials receive the file only through one
	 * @throws IOException if the file that a source leads to cannot be determined, or a link of the fork cannot be
	 *                     resolved
	 */
	private static Set<String> promptFileCopies(Path root, FileInventory inventory, Contract contract,
		SourceSelection selection) throws IOException
	{
		Path realRoot = root.toRealPath();
		// A trial also receives copies of files that it does not hold at their own paths, behind the links that it holds
		Map<Path, Path> linkedCopies = StagedSourcesSecrets.getStagedSourcesAccess().findLinkedCopies(inventory,
			file -> isReceivedAtItsPath(file, selection), selection.copies());
		Set<String> copies = new TreeSet<>();
		for (PromptTest test : contract.tests())
		{
			for (WorkspaceFile workspaceFile : test.workspaceFiles())
			{
				if (workspaceFile.source().isEmpty())
					continue;
				Path source = Path.of(workspaceFile.source()).normalize();
				if (EditableFiles.isExternal(source))
					continue;
				Optional<Path> received = findReceivedFile(realRoot, source, selection, linkedCopies.keySet());
				if (received.isEmpty())
					continue;
				Path file = received.get();
				StringJoiner howReceived = new StringJoiner(" and ", ", ", ",").setEmptyValue("");
				// A link can lead the source to a file at another path
				if (!file.equals(source))
					howReceived.add("which is `" + PortablePaths.text(file) + "`");
				if (!isReceivedAtItsPath(file, selection))
					howReceived.add("which every trial receives through the link `" +
						PortablePaths.text(linkedCopies.get(file)) + "`");
				copies.add("`" + test.id() + "` copies `" + workspaceFile.source() + "`" + howReceived + " to `" +
					workspaceFile.path() + "`");
			}
		}
		return copies;
	}

	/**
	 * Finds the file that every trial receives from its candidate among a source's path and the path of the project
	 * file that it leads to through links, in that order.
	 *
	 * @param realRoot     the project root's real path
	 * @param source       a normalized path relative to the project root
	 * @param selection    the files of the candidate that every trial receives at their own paths
	 * @param linkedCopies the files of the candidate that every trial receives through a symbolic link
	 * @return the path, relative to the project root, or empty if no trial receives the file at either path
	 * @throws IOException if the file that the source leads to cannot be determined
	 */
	private static Optional<Path> findReceivedFile(Path realRoot, Path source, SourceSelection selection,
		Set<Path> linkedCopies) throws IOException
	{
		if (isReceivedAtItsPath(source, selection))
			return Optional.of(source);
		Path file = realRoot.resolve(source);
		if (!Files.exists(file))
			return Optional.empty();
		Path real = file.toRealPath();
		if (!real.startsWith(realRoot))
			return Optional.empty();
		return Optional.of(realRoot.relativize(real)).filter(path -> isReceivedAtItsPath(path, selection) ||
			(PromptTestLocations.rootOf(path).isEmpty() && linkedCopies.contains(path)));
	}

	/**
	 * Indicates whether every trial receives the file at a path from its candidate at that path.
	 *
	 * @param file      a path relative to the project root
	 * @param selection the files of the candidate that every trial receives at their own paths
	 * @return {@code true} if the selection holds the path and no test root does, because trials do not receive the test
	 *   roots
	 */
	private static boolean isReceivedAtItsPath(Path file, SourceSelection selection)
	{
		return PromptTestLocations.rootOf(file).isEmpty() && selection.selects(file);
	}

	/**
	 * Returns the workspace files of a contract's prompt tests that would replace a file of the fork that every trial
	 * receives, or that need a directory where every trial receives a file. Besides the files of the selection, a trial
	 * receives at their own paths the files and symbolic links that a link among them leads to.
	 *
	 * @param inventory the files of the fork
	 * @param contract  the contract
	 * @param selection the files of the candidate that every trial receives
	 * @return the colliding paths of every test case, relative to the workspace root
	 * @throws IOException if a link of the fork cannot be resolved
	 */
	private static Set<String> collisionsOf(FileInventory inventory, Contract contract, SourceSelection selection)
		throws IOException
	{
		// rootOf() rejects a rooted path, the target of a link that leads outside the project, which no test root holds
		Set<Path> heldPaths = StagedSourcesSecrets.getStagedSourcesAccess().findHeldPaths(inventory,
			file -> PortablePaths.isRooted(file) || PromptTestLocations.rootOf(file).isEmpty(),
			file -> isReceivedAtItsPath(file, selection), selection.copies());
		Set<String> collisions = new TreeSet<>();
		for (PromptTest test : contract.tests())
		{
			for (TestCase testCase : test.allTestCases())
			{
				for (String target : test.workspaceTargets(testCase).keySet())
				{
					Path path = Path.of(target);
					boolean collides = heldPaths.contains(path) || (selection.selects(path) && inventory.holds(path));
					for (Path parent = path.getParent(); parent != null && !collides; parent = parent.getParent())
						collides = heldPaths.contains(parent) || (selection.selects(parent) && inventory.entry(parent).isPresent());
					if (collides)
						collisions.add(target);
				}
			}
		}
		return collisions;
	}

	/**
	 * Moves a confirmed campaign whose revision waits for confirmation onto the fork that holds the files of the
	 * revised contract, if that fork holds more files than the campaign's. The fork becomes the campaign's current
	 * fork, the incumbent and the working candidate keep their edits on it, and the optimization worktree is rewritten
	 * to hold the working candidate. Repeating the move after an interruption repeats each step.
	 * <p>
	 * The caller holds the campaign's write lock, so no other process writes the campaign meanwhile.
	 *
	 * @param campaign the campaign
	 * @param fork the fork that the revised contract runs on
	 * @return the event that moves the campaign, or none if the campaign is not confirmed or is on that fork already
	 * @throws CommandRefusedException if the working candidate's edits do not apply to the larger fork
	 * @throws IOException if the overlays, the fork's selection or the worktree cannot be read or written
	 */
	private List<CampaignEvent> moveOnto(Campaign campaign, ForkView fork)
		throws CommandRefusedException, IOException
	{
		if (!campaign.isConfirmed())
			return List.of();
		FileInventory larger = fork.inventory();
		FileCandidateOverlays overlays = new FileCandidateOverlays(campaignDirectory(campaign.header().id()), larger,
			fork::version, scope.json(), scope.fileReplacer());
		if (overlays.require(campaign.incumbent().snapshot()).fork().equals(larger))
			return List.of();
		Overlay working;
		try
		{
			working = overlays.require(campaign.development().working().snapshot()).onto(larger);
		}
		catch (IllegalArgumentException e)
		{
			throw new CommandRefusedException("The working candidate's edits do not apply beside the files that the " +
				"revised contract needs: " + e.getMessage(), e);
		}
		Overlay incumbent = Overlay.of(larger);
		fork.adopt();
		overlays.save(incumbent);
		overlays.save(working);
		fork.workspace().materialize(working);
		return List.of(new CampaignEvent.ExtendFork(incumbent.identity(), working.identity()));
	}

	/**
	 * Returns the participants of a proposal that the fork does not hold.
	 *
	 * @param fork the campaign's fork
	 * @param participants the proposal's participants
	 * @return the participants, separated by commas, or an empty string if the fork holds them all
	 */
	private static String unheld(ForkView fork, Set<Path> participants)
	{
		FileInventory held = fork.inventory();
		return participants.stream().filter(path -> !held.holds(path)).map(Path::toString).
			collect(Collectors.joining(", "));
	}

	/**
	 * Returns the derived prompt sources and the referenced files of a proposal that exist.
	 *
	 * @param root the project root
	 * @param derived the contract author's proposal
	 * @return the sources and files, named as the fork names participants
	 */
	private static Set<Path> participants(Path root, DerivedProposal derived)
	{
		Set<Path> existing = new LinkedHashSet<>();
		Set<Path> candidates = new LinkedHashSet<>(derivedPaths(root, derived));
		candidates.addAll(derived.contract().referencedFiles());
		for (Path source : candidates)
		{
			if (Files.exists(root.resolve(source), LinkOption.NOFOLLOW_LINKS))
				existing.add(source);
		}
		return existing;
	}

	/**
	 * Returns the derived prompt sources as the fork names them.
	 *
	 * @param root the project root
	 * @param derived the contract author's proposal
	 * @return paths relative to the project for sources inside it, and absolute paths for sources outside it
	 */
	private static Set<Path> derivedPaths(Path root, DerivedProposal derived)
	{
		return derivedPaths(root, derived.derivedSources());
	}

	/**
	 * Returns derived prompt sources as the fork names them.
	 *
	 * @param root    the project root
	 * @param sources the sources
	 * @return paths relative to the project for sources inside it, and absolute paths for sources outside it
	 */
	private static Set<Path> derivedPaths(Path root, List<DerivedSource> sources)
	{
		Set<Path> paths = new LinkedHashSet<>();
		for (DerivedSource source : sources)
		{
			Path absolute;
			try
			{
				absolute = root.resolve(source.path()).normalize();
			}
			catch (InvalidPathException _)
			{
				continue;
			}
			if (!absolute.startsWith(root))
			{
				paths.add(absolute);
				continue;
			}
			Path relative = root.relativize(absolute);
			if (!relative.toString().isEmpty() && !InventoryScanner.isOmitted(relative))
				paths.add(relative);
		}
		return paths;
	}

	@Override
	public CommandResult requestChanges(String campaign, String feedback)
		throws CommandRefusedException, IOException, InterruptedException
	{
		requireThat(feedback, "feedback").isNotBlank();
		Instant sliceStart = scope.clock().instant();
		return withCurrentDecision(campaign, () -> withCleanup(_ ->
		{
			require(scope.store(), campaign, true);
			try (CampaignLock lock = lock(campaign, () -> requireActive(require(scope.store(), campaign, true))))
			{
				return reviseBody(campaign, feedback, lock, sliceStart);
			}
		}));
	}

	/**
	 * Derives a revised proposal from the user's feedback. A confirmed campaign keeps the feedback as an awaited
	 * revision while the contract author derives it. If the contract author fails, is interrupted, is rate-limited, is
	 * refused or returns an invalid proposal, the command derives it again until it made
	 * {@link Campaign#REVISION_RETRIES} retries, then records the failure so that the user chooses {@code retry} or
	 * {@code stop}.
	 *
	 * @param campaign the campaign's identifier
	 * @param feedback the user's feedback
	 * @param lock the campaign's write lock, which the caller holds
	 * @param sliceStart when the command started, which bounds the guard pilot that the command runs
	 * @return the result
	 * @throws CommandRefusedException if the campaign cannot be revised, or every session would be refused because no
	 *   request server serves the host session; the campaign is then unchanged, because a revision request that the
	 *   contract author never answered would leave it waiting for a revised contract that does not exist. Also if a
	 *   workspace file of a prompt test of the proposal to present collides with a file that every trial receives; the
	 *   campaign then keeps that proposal without presenting it
	 * @throws IOException if the store, the workspace or the session fails
	 * @throws InterruptedException if the thread is interrupted while it waits for the session
	 */
	private CommandResult reviseBody(String campaign, String feedback, CampaignLock lock, Instant sliceStart)
		throws CommandRefusedException, IOException, InterruptedException
	{
		refuseUnlaunchable();
		Path root = scope.projectRoot();
		CampaignStore store = scope.store();
		Campaign loaded = require(store, campaign, true);
		if (!loaded.isConfirmed() && loaded.pending() instanceof PendingDecision.PromptCertificationUnavailable)
		{
			// No feedback can make a proposal certifiable that no prompt test can lint without a persistent write
			PendingDecision.PromptCertificationUnavailable unavailable =
				(PendingDecision.PromptCertificationUnavailable) loaded.pending();
			String stop = new ChoiceItem(Choice.STOP, 0, false, 0).id();
			throw CommandRefusedException.stateConflict("Campaign " + campaign + " cannot be revised, because " +
				unavailable.outcome().label() + ", and its only choice is `" + stop + "`. To stop the campaign, run " +
				"`decide " + campaign + " " + stop + "`.");
		}
		regressionScenarios(root);
		ForkView fork = openFork(root, loaded);
		DerivedProposal previous = stored(root, loaded).orElseThrow(() -> CommandRefusedException.stateConflict(
			"Campaign " + campaign + " has no proposal to revise. Run `start` again to derive one."));
		if (!loaded.isConfirmed())
		{
			Optional<LintState> lint = store.readLintState(campaign);
			if (lint.isPresent() && !(loaded.pending() instanceof PendingDecision.AssertionCheckFailure))
			{
				LintRepair repair = lint.get().repair();
				boolean awaitsRound = !lint.get().passedAll(previous.contract().tests().stream().
					map(PromptTest::id).toList()) && (repair.state() == LintRepair.State.STALLED ||
					repair.state() == LintRepair.State.DUE && lint.get().announced());
				if (awaitsRound)
				{
					// The feedback reaches the lint repair round that is due or that the stalled loop waits for
					store.writeLintState(campaign, lint.get().withRepair(repair.revise(feedback)));
					loaded = Transitions.apply(loaded, new CampaignEvent.LintResumed());
					store.replaceSnapshot(loaded);
					return present(root, store, loaded, fork, previous, sliceStart);
				}
			}
			if (loaded.pending() instanceof PendingDecision.AssertionCheckFailure)
			{
				assertionAttempts(loaded).retry();
				loaded = Transitions.apply(loaded, new CampaignEvent.Choose(Choice.RETRY, 0, 0));
				store.replaceSnapshot(loaded);
			}
			return derive(root, store, loaded, fork, previous, feedback, sliceStart);
		}
		Optional<CommandResult> ruled = ruleOnAudits(root, loaded, feedback, lock, sliceStart);
		if (ruled.isPresent())
			return ruled.get();
		// The feedback is kept until the revision's proposal is stored, so that no failure can lose it
		List<CampaignEvent> events = new ArrayList<>();
		if (!loaded.revisionRequested())
			events.add(new CampaignEvent.Revise());
		events.add(new CampaignEvent.AwaitRevision(feedback));
		apply(root, loaded, events, lock);
		return deriveRevision(root, store, campaign, fork, previous, feedback, sliceStart);
	}

	/**
	 * Treats feedback of a confirmed campaign that names an audited assertion and the audited trial of an open audit
	 * entry as the user's ruling against the certified evaluator on that entry. A ruling revises the assertion's test
	 * and not the contract, so it is not also kept as a contract revision.
	 *
	 * @param root the project root
	 * @param campaign the confirmed campaign
	 * @param feedback the user's feedback
	 * @param lock the campaign's write lock, which the caller holds
	 * @param sliceStart when the command started
	 * @return the campaign's result after the ruling, or empty if the feedback rules on no open entry or an evaluated
	 *   assertion of the campaign has no valid evaluator setting
	 * @throws CommandRefusedException if the campaign does not accept a test revision now
	 * @throws IOException if the store or the workspace fails
	 * @throws InterruptedException if the thread is interrupted while it waits for a session
	 */
	private Optional<CommandResult> ruleOnAudits(Path root, Campaign campaign, String feedback, CampaignLock lock,
		Instant sliceStart) throws CommandRefusedException, IOException, InterruptedException
	{
		if (campaign.lifecycle() != Lifecycle.ACTIVE || campaign.revisionRequested())
			return Optional.empty();
		List<Integer> named = auditLog(root, campaign).entries().stream().
			filter(entry -> entry.status() == AuditEntry.Status.OPEN && feedback.contains(entry.assertion()) &&
				feedback.contains(entry.trial())).map(AuditEntry::id).toList();
		if (named.isEmpty())
			return Optional.empty();
		// A ruling is run as a test revision, which a campaign with no valid evaluator setting refuses. Nothing is
		// recorded then: the feedback is a revision of the contract, whose revision runs evaluator selection, and the
		// entry stays open
		if (evaluatorSettingRefusal(campaign, Optional.empty()).isPresent())
			return Optional.empty();
		String id = campaign.header().id();
		try
		{
			Driver.ruleOnAudits(context(root, campaign, false), id, lock.lend(), named, feedback);
		}
		catch (IllegalStateException | IllegalArgumentException e)
		{
			throw CommandRefusedException.stateConflict("Campaign " + id + " does not accept this command now: " +
				e.getMessage(), e);
		}
		return Optional.of(runHeld(root, id, lock, sliceStart));
	}

	@Override
	public CommandResult decide(String campaign, Choice choice, int attempt, int reviewPoint)
		throws CommandRefusedException, IOException, InterruptedException
	{
		Instant sliceStart = scope.clock().instant();
		refuseWithoutWorktrees();
		return withCurrentDecision(campaign, () -> decideBody(campaign, choice, attempt, reviewPoint, sliceStart));
	}

	/**
	 * Refuses a choice that the campaign does not offer now.
	 *
	 * @param campaign the campaign
	 * @param choice   the choice
	 * @throws CommandRefusedException if the campaign does not offer the choice
	 */
	private static void requireOffered(Campaign campaign, Choice choice) throws CommandRefusedException
	{
		if (!campaign.choices().contains(choice))
		{
			throw CommandRefusedException.stateConflict("Campaign " + campaign.header().id() + " does not accept this " +
				"command now: The campaign does not offer " + choice + "; it offers " + campaign.choices());
		}
	}

	/**
	 * Applies a choice of the user to a campaign and runs what the choice starts.
	 *
	 * @param campaign the campaign's identifier
	 * @param choice the choice
	 * @param attempt the attempt that the choice names, or 0
	 * @param reviewPoint the review point that the choice names, or 0
	 * @param sliceStart when the command started
	 * @return the result
	 * @throws CommandRefusedException if the campaign does not offer the choice or cannot apply it
	 * @throws IOException if the store, the workspace or a session fails
	 * @throws InterruptedException if the thread is interrupted while it waits for a session
	 */
	private CommandResult decideBody(String campaign, Choice choice, int attempt, int reviewPoint, Instant sliceStart)
		throws CommandRefusedException, IOException, InterruptedException
	{
		return withCleanup(notices ->
		{
			Path root = scope.projectRoot();
			require(scope.store(), campaign, true);
			CommandResult result;
			DeliveryResult delivery = null;
			try (CampaignLock lock = lock(campaign, () -> requireOffered(require(scope.store(), campaign, true), choice)))
			{
				Campaign loaded = require(scope.store(), campaign, true);
				if (choice == Choice.PROPOSED_CHANGE && loaded.choices().contains(choice) &&
					loaded.pending() instanceof PendingDecision.TestRevisionBlocked blocked)
				{
					// The contract author derives the revised contract from the change, which the user then confirms
					return reviseBody(campaign, blocked.proposedChange(), lock, sliceStart);
				}
				if (choice == Choice.RETRY && loaded.choices().contains(choice) &&
					loaded.pending() instanceof PendingDecision.ContractRevision revision)
				{
					// The contract author derives the revision again from the feedback that the campaign kept
					assertionAttempts(loaded).retry();
					return reviseBody(campaign, revision.feedback(), lock, sliceStart);
				}
				if (loaded.pending() instanceof PendingDecision.LintPaused paused && loaded.choices().contains(choice))
				{
					if (choice == Choice.PROPOSED_CHANGE)
					{
						// The contract author derives the revised contract from the change, which the user then confirms
						return reviseBody(campaign, paused.proposedChange(), lock, sliceStart);
					}
					if (choice == Choice.RETRY || choice == Choice.MORE_ROUNDS)
						return resumeLint(root, loaded, paused, choice, lock, sliceStart);
				}
				CampaignEvent.Choose event = new CampaignEvent.Choose(choice, attempt, reviewPoint);
				PendingDecision.AssertionCheckFailure checkRetry = null;
				if (choice == Choice.RETRY && loaded.choices().contains(choice) &&
					loaded.pending() instanceof PendingDecision.AssertionCheckFailure failed)
				{
					checkRetry = failed;
				}
				// A choice that leads to a run of a confirmed campaign is refused before any state changes
				if (background || checkRetry != null)
					requireSettingsAfterChoice(loaded, event);
				if (checkRetry != null)
				{
					refuseUnlaunchable();
					assertionAttempts(loaded).retry();
				}
				boolean retriesPilot = choice == Choice.RETRY && loaded.pending() instanceof PendingDecision.PilotFailure &&
					loaded.choices().contains(choice);
				if (retriesPilot)
				{
					refuseUnlaunchable();
					PilotFile file = pilotFile(loaded);
					// Keep the pending choice until the renewed budget is durable. Repeating the reset is harmless.
					file.write(GuardPilot.retryPaused(file.read()));
				}
				result = apply(root, loaded, List.of(event), lock);
				Campaign chosen = require(scope.store(), campaign, true);
				if (checkRetry != null && !checkRetry.feedback().isEmpty())
					return reviseBody(campaign, checkRetry.feedback(), lock, sliceStart);
				if (checkRetry != null && !chosen.isConfirmed())
					return resumeHeld(root, scope.store(), chosen, sliceStart);
				if (checkRetry != null && chosen.awaitsTestRevision())
					return runHeld(root, campaign, lock, sliceStart);
				// The retry runs the pilot's remaining trials and presents the proposal. A confirmed campaign's test
				// revision pilot runs again with its test revision, when the user runs the campaign.
				if (retriesPilot && !(chosen.isConfirmed() && !chosen.revisionRequested()))
					return resumeHeld(root, scope.store(), chosen, sliceStart);
				if (background && chosen.lifecycle() == Lifecycle.ACTIVE && chosen.isConfirmed())
				{
					refuseUnlaunchable();
					result = runHeld(root, campaign, lock, sliceStart);
					delivery = Optional.ofNullable(result.delivery()).map(DeliveryReport::result).orElse(null);
				}
				else if (chosen.lifecycle() == Lifecycle.FINISHED && (chosen.delivery() != null || chosen.isIncumbentKept()))
				{
					// A choice that ends the campaign delivers the selected candidate, or the kept incumbent's prompt tests
					SliceResult slice = SliceRunner.run(context(root, chosen, true), campaign, List.of(), lock.lend());
					delivery = Optional.ofNullable(slice.delivery()).map(DeliveryReport::result).orElse(null);
					result = new CommandResult(slice.status(), scope.harness(), null, slice.delivery(), null);
				}
			}
			// The cleanup takes the lock itself, so the command releases it first
			if (background)
				backgroundDeliveries.put(campaign, delivery);
			else
				noticeOf(cleanup().end(require(scope.store(), campaign, true), delivery), notices);
			return result;
		});
	}

	/**
	 * Answers a lint pause with retry or with more repair rounds, and continues lint.
	 * <p>
	 * The caller holds the campaign's write lock.
	 *
	 * @param root the project root
	 * @param loaded the campaign, whose pending decision is the lint pause
	 * @param paused the pause
	 * @param choice {@link Choice#RETRY} or {@link Choice#MORE_ROUNDS}
	 * @param lock the campaign's write lock
	 * @param sliceStart when the command started
	 * @return the result
	 * @throws CommandRefusedException if the campaign cannot continue
	 * @throws IOException if the store or the workspace fails
	 * @throws InterruptedException if the thread is interrupted while it waits for a session
	 */
	private CommandResult resumeLint(Path root, Campaign loaded, PendingDecision.LintPaused paused, Choice choice,
		CampaignLock lock, Instant sliceStart) throws CommandRefusedException, IOException, InterruptedException
	{
		requireEvaluatorSettings(loaded);
		refuseUnlaunchable();
		CampaignStore store = scope.store();
		String id = loaded.header().id();
		LintState state = store.readLintState(id).orElseGet(LintState::start);
		LintRepair repair = state.repair();
		if (choice == Choice.MORE_ROUNDS)
			state = state.withRepair(repair.continueRounds());
		else
		{
			switch (paused.kind())
			{
				case TRIALS -> state = state.withTrials(LintTrials.retryPaused(state.trials()));
				case SESSION ->
				{
					if (repair.state() == LintRepair.State.SESSION_FAILED)
						state = state.withRepair(repair.retry());
				}
				case CHECKS, STALLED, REQUIREMENT_CHANGE ->
				{
				}
			}
			assertionAttempts(loaded).retry();
		}
		// The pause is answered only once lint can go on, so a failure here leaves the choice pending
		store.writeLintState(id, state);
		Campaign chosen = Transitions.apply(loaded, new CampaignEvent.Choose(choice, 0, 0));
		store.replaceSnapshot(chosen);
		if (chosen.isConfirmed() && chosen.revisionRequested())
		{
			// A pause in the checks of a contract revision kept the contract author's result, which the revision
			// derives again from its feedback
			Optional<String> kept = keptRevision(root, chosen);
			if (kept.isPresent())
				return reviseBody(id, kept.get(), lock, sliceStart);
		}
		if (!chosen.isConfirmed() || chosen.revisionRequested())
			return resumeHeld(root, store, chosen, sliceStart);
		return runHeld(root, id, lock, sliceStart);
	}

	/**
	 * Returns the feedback of a contract revision whose contract author result is kept for the stored proposal.
	 *
	 * @param root     the project root
	 * @param campaign the campaign
	 * @return the feedback, or empty if no such result is kept
	 * @throws IOException if the kept result or the proposal cannot be read
	 */
	private Optional<String> keptRevision(Path root, Campaign campaign) throws IOException
	{
		AuthorDraftFile.Saved saved = authorDraft(campaign).read().orElse(null);
		if (saved == null || saved.feedback().isEmpty())
			return Optional.empty();
		DerivedProposal previous = stored(root, campaign).orElse(null);
		if (previous == null ||
			!saved.operation().equals(authorOperation(campaign, previous, "derive", saved.feedback())))
		{
			return Optional.empty();
		}
		return Optional.of(saved.feedback());
	}

	@Override
	public CommandResult resolveConflict(String campaign, int resolution)
		throws CommandRefusedException, IOException, InterruptedException
	{
		Instant sliceStart = scope.clock().instant();
		return withCurrentDecision(campaign, () -> withCleanup(_ ->
		{
			require(scope.store(), campaign, true);
			try (CampaignLock lock = lock(campaign,
				() -> requireResolutionOffered(require(scope.store(), campaign, true), resolution)))
			{
				return resolveConflictBody(campaign, resolution, lock, sliceStart);
			}
		}));
	}

	/**
	 * Refuses a conflict resolution that the campaign does not offer now.
	 *
	 * @param campaign   the campaign
	 * @param resolution the 1-based position among the current conflict's resolutions
	 * @return the conflicts that the campaign asks the user to resolve
	 * @throws CommandRefusedException if the campaign has ended, asks for no conflict resolution, or its current
	 *                                 conflict has no resolution at that position
	 */
	private static PendingDecision.ConflictFound requireResolutionOffered(Campaign campaign, int resolution)
		throws CommandRefusedException
	{
		String id = campaign.header().id();
		if (campaign.lifecycle() != Lifecycle.ACTIVE ||
			!(campaign.pending() instanceof PendingDecision.ConflictFound conflicts))
		{
			throw CommandRefusedException.stateConflict("Campaign " + id + " does not offer a conflict resolution now.");
		}
		try
		{
			conflicts.choose(resolution);
		}
		catch (IllegalArgumentException e)
		{
			throw CommandRefusedException.stateConflict("Campaign " + id + " does not offer resolution_" + resolution +
				": " + e.getMessage(), e);
		}
		return conflicts;
	}

	/**
	 * Records a resolution of the current conflict, revising the proposal after the final conflict's choice.
	 *
	 * @param campaign the campaign's identifier
	 * @param resolution the 1-based position among the current conflict's resolutions
	 * @param lock the campaign's write lock, which the caller holds
	 * @param sliceStart when the command started, which bounds the guard pilot that the command runs
	 * @return the result
	 * @throws CommandRefusedException if the campaign offers no such resolution now
	 * @throws IOException if the store, the workspace or the session fails
	 * @throws InterruptedException if the thread is interrupted while it waits for the session
	 */
	private CommandResult resolveConflictBody(String campaign, int resolution, CampaignLock lock,
		Instant sliceStart)
		throws CommandRefusedException, IOException, InterruptedException
	{
		Path root = scope.projectRoot();
		Campaign loaded = require(scope.store(), campaign, true);
		PendingDecision.ConflictFound conflicts = requireResolutionOffered(loaded, resolution);
		if (conflicts.choose(resolution).size() == conflicts.conflicts().size())
			return reviseBody(campaign, conflicts.feedback(resolution), lock, sliceStart);
		return apply(root, loaded, List.of(new CampaignEvent.ResolveConflict(resolution)), lock);
	}

	@Override
	public CommandResult stop(String campaign) throws CommandRefusedException, IOException
	{
		refuseWithoutWorktrees();
		return withCurrentDecision(campaign, () -> stopBody(campaign));
	}

	/**
	 * Stops a campaign, after asking the background driver that runs it to end.
	 *
	 * @param campaign the campaign's identifier
	 * @return the result
	 * @throws CommandRefusedException if the campaign cannot be stopped from this session
	 * @throws IOException if the store or the workspace fails
	 */
	private CommandResult stopBody(String campaign) throws CommandRefusedException, IOException
	{
		return withCleanup(_ ->
		{
			Path root = scope.projectRoot();
			Campaign existing = require(scope.store(), campaign, true);
			if (isStopped(existing))
				return alreadyStopped(root, existing);
			Optional<BackgroundDriver.Owner> owner =
				BackgroundDriver.owner(lockFile(campaign), scope.fileLocks(), scope.json());
			if (owner.isPresent())
			{
				BackgroundDriver.requestStop(lockFile(campaign), owner.get(), scope.fileReplacer());
				Instant end = scope.clock().instant().plus(scope.sliceSettings().grace()).plusSeconds(30);
				while (true)
				{
					Optional<CampaignLock> acquired = CampaignLock.tryAcquire(scope.fileLocks(), lockFile(campaign));
					if (acquired.isPresent())
					{
						try (CampaignLock lock = acquired.get())
						{
							Campaign loaded = require(scope.store(), campaign, true);
							if (loaded.lifecycle() != Lifecycle.ACTIVE)
								return report(root, loaded, null, null);
							return apply(root, loaded, List.of(new CampaignEvent.Cancel()), lock);
						}
					}
					if (!scope.clock().instant().isBefore(end))
						return report(root, require(scope.store(), campaign, true), null,
							"The stop request stands; the background driver has not yet ended. Use `status`.");
					scope.waiting().every(scope.sliceSettings().pollInterval()).pause();
				}
			}
			try (CampaignLock lock = lock(campaign))
			{
				Campaign loaded = require(scope.store(), campaign, true);
				if (isStopped(loaded))
					return alreadyStopped(root, loaded);
				return apply(root, loaded, List.of(new CampaignEvent.Cancel()), lock);
			}
		});
	}

	/**
	 * Indicates whether a {@code stop} has nothing left to do for a campaign.
	 *
	 * @param campaign the campaign
	 * @return {@code true} if the campaign is cancelled or closed
	 */
	private static boolean isStopped(Campaign campaign)
	{
		return campaign.lifecycle() == Lifecycle.CANCELLED || campaign.lifecycle() == Lifecycle.CLOSED;
	}

	/**
	 * Reports that a campaign is already cancelled or closed, which is the whole of a {@code stop} for it: nothing
	 * changes and no session starts (user rulings, 2026-12-10).
	 *
	 * @param root the project root
	 * @param campaign the cancelled or closed campaign
	 * @return the result, which says that the campaign is already cancelled or already closed
	 * @throws CommandRefusedException if the campaign cannot be shown
	 * @throws IOException if the store or the workspace fails
	 */
	private CommandResult alreadyStopped(Path root, Campaign campaign) throws CommandRefusedException, IOException
	{
		String state = switch (campaign.lifecycle())
		{
			case CLOSED -> "closed";
			default -> "cancelled";
		};
		return report(root, campaign, null, "The campaign " + campaign.header().id() + " is already " + state +
			", so stop changed nothing.");
	}

	/**
	 * Returns the cleanup of the project's campaigns.
	 *
	 * @return the cleanup
	 * @throws CommandRefusedException if the working directory is not inside a Git repository whose root may be a
	 *   CAT project
	 * @throws IOException if the project root cannot be resolved
	 */
	private Cleanup cleanup() throws CommandRefusedException, IOException
	{
		return new Cleanup(scope.fileLocks(), scope.projectRoot(), scope.sessionDirectory().campaigns(), scope.forks(),
			scope.sessions().resultsFolders(), scope.json(), scope.fileReplacer(), _ -> {}, scope.sessions(),
			this::pendingProposalSessions);
	}

	/**
	 * Lists the original broker requests referenced by the campaign's proposal files.
	 *
	 * @param id the campaign that cleanup has locked
	 * @return outstanding author and pilot request IDs
	 * @throws IOException if an owner file is unreadable
	 */
	private List<UUID> pendingProposalSessions(String id) throws IOException
	{
		Path heldOut = heldOutDirectory(id);
		List<UUID> requests = new ArrayList<>(new PilotFile(heldOut, scope.json(), scope.fileReplacer()).read().values().
			stream().flatMap(pilot -> pilot.pendingTrials().values().stream()).
			flatMap(recovery -> recovery.requestId().stream()).toList());
		new AuthorDraftFile(heldOut, scope.json(), scope.fileReplacer()).read().flatMap(AuthorDraftFile.Saved::claim).
			ifPresent(claim -> requests.add(claim.requestId()));
		return List.copyOf(requests);
	}

	/**
	 * Applies the user's events through the campaign's driver, without running a slice.
	 *
	 * @param root the project root
	 * @param campaign the campaign
	 * @param events the events
	 * @param lock the campaign's write lock, which the caller holds and releases
	 * @return the campaign's status after the events
	 * @throws CommandRefusedException if the campaign does not accept an event
	 * @throws IOException if the store or the workspace fails
	 */
	private CommandResult apply(Path root, Campaign campaign, List<CampaignEvent> events, CampaignLock lock)
		throws CommandRefusedException, IOException
	{
		String id = campaign.header().id();
		DriverContext context = context(root, campaign, false);
		try
		{
			Driver.applyEvents(context, id, lock.lend(), events);
		}
		catch (IllegalStateException | IllegalArgumentException e)
		{
			throw CommandRefusedException.stateConflict("Campaign " + id + " does not accept this command now: " +
				e.getMessage(), e);
		}
		Campaign applied = require(scope.store(), id, true);
		// A campaign that no longer awaits its test revision has no use for the revised contract that it stored
		if (applied.lifecycle() != Lifecycle.ACTIVE || !applied.awaitsTestRevision() || applied.revisionRequested())
			discardRevision(id);
		return report(root, applied, null, null);
	}

	/**
	 * Runs the contract author and presents its proposal.
	 * <p>
	 * The caller holds the campaign's write lock, so no other process writes the campaign meanwhile.
	 *
	 * @param root the project root
	 * @param store persists the campaign's observed usage
	 * @param campaign the campaign
	 * @param fork the campaign's fork
	 * @param previous the proposal that the user gave feedback on, or {@code null} for the first derivation
	 * @param feedback the user's feedback, or {@code null} for the first derivation
	 * @param sliceStart when the command started, which bounds the guard pilot that the command runs
	 * @return the result. If the contract author fails, the result carries the reason instead of a proposal.
	 * @throws CommandRefusedException if the campaign no longer exists, or a workspace file of the new proposal's prompt
	 *   tests collides with a file that every trial receives, in which case the campaign stores that proposal without
	 *   presenting it
	 * @throws IOException if the store, the workspace or the session fails
	 * @throws InterruptedException if the thread is interrupted while it waits for the session
	 */
	private CommandResult derive(Path root, CampaignStore store, Campaign campaign, ForkView fork,
		DerivedProposal previous, String feedback, Instant sliceStart)
		throws CommandRefusedException, IOException, InterruptedException
	{
		try
		{
			return deriveOrFail(root, store, campaign, fork, previous, feedback, sliceStart);
		}
		catch (AssertionCheckRun.Deferred e)
		{
			return assertionChecksContinue(root, require(store, campaign.header().id(), true), e.getMessage());
		}
		catch (AssertionCheckRun.Unavailable e)
		{
			Campaign paused = pauseAssertionChecks(store, campaign, e.getMessage(), feedback);
			return report(root, paused, null, assertionChecksPaused(paused.header().id()));
		}
		catch (DerivationFailed e)
		{
			// The failure may follow the contract author's usage, which the campaign stored
			CommandResult failed = report(root, require(store, campaign.header().id(), true), null,
				e.failure().message());
			// Running the command again would repeat the derivation, so the user reads the reason and decides
			if (failed.status().continuation().runs())
				return failed.withContinuation(Continuation.ask(Continuation.Decision.DIRECTION));
			return failed;
		}
	}

	/**
	 * Derives a confirmed campaign's revised proposal from the feedback that the campaign kept. A derivation that
	 * fails is repeated up to {@value Campaign#REVISION_RETRIES} times, except after an interruption or a failure that
	 * another session cannot change. If every derivation fails, the campaign keeps the feedback and asks the user
	 * whether to retry or stop.
	 * <p>
	 * The caller holds the campaign's write lock and has recorded the feedback.
	 *
	 * @param root the project root
	 * @param store persists the campaign
	 * @param id the campaign's identifier
	 * @param fork the campaign's fork
	 * @param previous the proposal that the user gave feedback on
	 * @param feedback the feedback
	 * @param sliceStart when the command started, which bounds the guard pilot that the command runs
	 * @return the result, which presents the proposal or reports the decision that the campaign waits for
	 * @throws CommandRefusedException if the campaign no longer exists, or a workspace file of the new proposal's prompt
	 *   tests collides with a file that every trial receives, in which case the campaign stores that proposal without
	 *   presenting it
	 * @throws IOException if the store, the workspace or the session fails
	 * @throws InterruptedException if the thread is interrupted while it waits for the session
	 */
	private CommandResult deriveRevision(Path root, CampaignStore store, String id, ForkView fork,
		DerivedProposal previous, String feedback, Instant sliceStart)
		throws CommandRefusedException, IOException, InterruptedException
	{
		DerivationFailure failure;
		int attempt = 0;
		while (true)
		{
			++attempt;
			try
			{
				return deriveOrFail(root, store, require(store, id, true), fork, previous, feedback, sliceStart);
			}
			catch (AssertionCheckRun.Deferred e)
			{
				return assertionChecksContinue(root, require(store, id, true), e.getMessage());
			}
			catch (AssertionCheckRun.Unavailable e)
			{
				failure = DerivationFailure.unrepeatable(e.getMessage(), "");
			}
			catch (DerivationFailed e)
			{
				failure = e.failure();
			}
			if (!failure.repeatable() || attempt > Campaign.REVISION_RETRIES)
				break;
		}
		Campaign failed = Transitions.apply(require(store, id, true), new CampaignEvent.FailRevision(failure.reason()));
		store.replaceSnapshot(failed);
		return report(root, failed, null, null);
	}

	/**
	 * Runs the contract author once and presents its proposal.
	 * <p>
	 * The caller holds the campaign's write lock, so no other process writes the campaign meanwhile.
	 *
	 * @param root the project root
	 * @param store persists the campaign's observed usage
	 * @param campaign the campaign
	 * @param fork the campaign's fork
	 * @param previous the proposal that the user gave feedback on, or {@code null} for the first derivation
	 * @param feedback the user's feedback, or {@code null} for the first derivation
	 * @param sliceStart when the command started, which bounds the guard pilot that the command runs
	 * @return the result, which presents the proposal, or reports a lint pause that kept the contract author's result
	 *   and stored no proposal
	 * @throws DerivationFailed if the contract author produced no valid proposal
	 * @throws CommandRefusedException if a workspace file of the new proposal's prompt tests collides with a file that
	 *   every trial receives; the campaign then stores that proposal without presenting it
	 * @throws IOException if the store, the workspace or the session fails
	 * @throws InterruptedException if the thread is interrupted while it waits for the session
	 */
	private CommandResult deriveOrFail(Path root, CampaignStore store, Campaign campaign, ForkView fork,
		DerivedProposal previous, String feedback, Instant sliceStart)
		throws DerivationFailed, CommandRefusedException, IOException, InterruptedException
	{
		Path directory = campaignDirectory(campaign.header().id());
		Overlay incumbent = new FileCandidateOverlays(directory, fork.inventory(), fork::version, scope.json(),
			scope.fileReplacer()).
			require(campaign.incumbent().snapshot());
		// The contract author reads the regression scenarios, so nothing is left out
		Path staged = fork.workspace().stage(incumbent, Set.of());
		ProfileEvidence profiles = profileEvidence(staged);
		String unsupported = unsupportedBindings(profiles);
		if (!unsupported.isEmpty())
			throw new DerivationFailed(DerivationFailure.unrepeatable(unsupported, ""));
		Map<Harness, HarnessMetadata> harnesses = Map.of();
		Set<Harness> selected = campaign.header().evaluationHarnesses();
		if (!selected.equals(Set.of(scope.harness())))
		{
			try
			{
				harnesses = harnessReports(root, staged, relativeTarget(campaign), selected,
					harnessBases(harnessPlugins(campaign), fork.workspace()));
			}
			catch (CommandRefusedException e)
			{
				throw new DerivationFailed(DerivationFailure.unrepeatable(e.getMessage(), ""));
			}
			Map<Harness, ProfileEvidence> observations = new EnumMap<>(Harness.class);
			harnesses.forEach((harness, metadata) -> observations.put(harness, metadata.profiles()));
			profiles = new ProfileEvidence(profiles.inventory(), profiles.ranking(), profiles.bindings(), observations);
		}
		ContractAuthorProtocol protocol = contractAuthor(root, campaign, harnesses);
		List<PluginBase> bases = bases(campaign.pluginsFor(scope.harness()).orElse(List.of()), fork.workspace());
		List<HookRegistration> hooks = List.of();
		if (selected.contains(scope.harness()))
			hooks = scope.sessions().hookRegistrations(staged, bases);
		Map<Harness, List<HookRegistration>> scopedHooks = scopedHooks(harnesses, hooks);
		List<DerivedSource> loaded = proposalSources(root, bases, harnesses);
		Set<Path> editablePaths = editablePaths(root, campaign, fork.inventory(), loaded, harnesses);
		Optional<String> failedHooks = checkHooks(root, campaign, fork, incumbent, staged, loaded, harnesses);
		if (failedHooks.isPresent())
			throw new DerivationFailed(DerivationFailure.unrepeatable(failedHooks.get(), ""));
		OptimizationStage stage = OptimizationStage.DERIVATION;
		if (previous != null)
			stage = OptimizationStage.REVISION;
		RecordedSessions port = recordedSessions(campaign, store, stage);
		AssertionCheckRun checks = assertionChecks(store, campaign, staged, port, sliceStart);
		AuthorDraftFile draft = authorDraft(campaign);
		Sha256 operation = authorOperation(campaign, previous, "derive", feedback);
		SessionRequest request;
		long salt;
		String invalidRetry;
		if (previous == null)
		{
			salt = draft.read().filter(saved -> saved.operation().equals(operation)).map(AuthorDraftFile.Saved::salt).
				orElseGet(() -> scope.random().nextLong());
			if (scopedHooks.isEmpty())
				request = protocol.request(staged, profiles, hooks, loaded, editablePaths, salt);
			else
				request = protocol.request(staged, profiles, scopedHooks, loaded, editablePaths, salt);
			invalidRetry = "Run `start` again to retry.";
		}
		else
		{
			// Revision keeps the salt, so the test cases that the user reviewed keep their parts
			salt = previous.contract().salt();
			Map<String, PilotResult> pilots = pilotFile(campaign).read();
			if (scopedHooks.isEmpty())
				request = protocol.request(staged, profiles, hooks, loaded, editablePaths, previous, feedback, pilots);
			else
				request = protocol.request(staged, profiles, scopedHooks, loaded, editablePaths, previous, feedback,
					pilots);
			// The proposal that the user gave feedback on is still stored, so request-changes can regenerate it again
			invalidRetry = "Run `request-changes` with feedback, or `start`, to retry.";
		}
		SessionResult result = author(port, request, draft, operation, salt, Objects.requireNonNullElse(feedback, ""));
		SessionResult.Completed completed;
		switch (result)
		{
			case SessionResult.Completed ended -> completed = ended;
			case SessionResult.Failed failed ->
			{
				throw new DerivationFailed(DerivationFailure.repeatable("The contract author session did not complete: " +
					sentence(failed.reason()), "Run `start` again to retry."));
			}
			case SessionResult.LaunchRefused refused ->
			{
				throw new DerivationFailed(DerivationFailure.repeatable(
					"The contract author session did not start. " + refused.reason(), ""));
			}
			case SessionResult.Refused refused ->
			{
				Instant end = refused.hold().endsAt();
				boolean held = end.isAfter(scope.clock().instant());
				String retry = "Run `start` again later.";
				if (held)
					retry = "Run `start` again after " + end + ".";
				if (refused.afterLongestHold())
				{
					throw new DerivationFailed(DerivationFailure.repeatable("The provider refused " +
						scope.harness().commandName() + " requests after a 30-minute hold.", retry));
				}
				if (held)
				{
					throw new DerivationFailed(DerivationFailure.repeatable(
						"The provider refused the contract author session until " + end + ".",
						"Run `start` again after that time."));
				}
				throw new DerivationFailed(DerivationFailure.repeatable(
					"The provider refused the contract author session.", retry));
			}
			case SessionResult.Interrupted _ ->
			{
				throw new DerivationFailed(DerivationFailure.unrepeatable(
					"The contract author session was interrupted.", "Run `start` again to retry."));
			}
			case SessionResult.RateLimited limited ->
			{
				String until = "";
				String retry = "Run `start` again later.";
				if (limited.hold().endsAt().isAfter(scope.clock().instant()))
				{
					until = " until " + limited.hold().endsAt();
					retry = "Run `start` again after that time.";
				}
				throw new DerivationFailed(DerivationFailure.repeatable(
					"The provider rejected the contract author session because of a rate limit" + until + ".", retry));
			}
		}

		DerivedProposal derived;
		LintFlow.Checked linted;
		try
		{
			derived = protocol.proposal(completed, staged, profiles, editablePaths, salt, checks);
			// The evaluated checks run while this call holds the contract author's assessment; a refusal opens a lint
			// repair round instead of ending the derivation
			Set<String> tests = new HashSet<>();
			for (PromptTest test : derived.contract().tests())
				tests.add(test.id());
			String id = campaign.header().id();
			LintState earlier = store.readLintState(id).orElseGet(LintState::start);
			linted = lintFlow(root, store, campaign, fork, staged, profiles, harnesses, null, sliceStart,
				"Run `start` again", null).check(derived, earlier.renewed(Set.of()), checks, tests);
			Map<String, DerivedProposal.TestReport> reports = new LinkedHashMap<>();
			if (previous != null)
			{
				// A test whose lint record still matches was not checked again, so it keeps its earlier report
				for (Map.Entry<String, DerivedProposal.TestReport> entry : previous.evaluatedReports().entrySet())
				{
					List<String> changed = linted.state().changed().get(entry.getKey());
					if (changed != null && changed.isEmpty())
						reports.put(entry.getKey(), entry.getValue());
				}
			}
			reports.putAll(checks.reports());
			Contract checked = derived.contract();
			reports.keySet().removeIf(test -> checked.findTest(test).isEmpty());
			derived = derived.withEvaluatedReports(reports);
		}
		catch (AssertionCheckRun.Interrupted e)
		{
			throw (InterruptedException) e.getCause();
		}
		catch (InvalidProposalException e)
		{
			draft.delete();
			recordAuthorUsage(store, campaign, completed);
			throw new DerivationFailed(DerivationFailure.repeatable("The contract author's proposal is invalid: " +
				String.join("; ", e.problems()) + ".", invalidRetry));
		}
		if (linted.pause() instanceof LintFlow.Outcome.Paused paused)
		{
			// The contract author's result stays kept and the proposal is not stored, so that `retry` derives it again
			// from that result and runs the evaluated checks that the pause held back
			if (campaign.pending() instanceof PendingDecision.ContractRevision)
				campaign = Transitions.apply(campaign, new CampaignEvent.ProposeRevision());
			campaign = Transitions.apply(campaign, new CampaignEvent.LintResumed());
			campaign = Transitions.apply(campaign, new CampaignEvent.LintPaused(paused.decision()));
			store.replaceSnapshot(campaign);
			return report(root, campaign, null, lintPausedNotice(campaign));
		}
		campaign = recordAuthorUsage(store, campaign, completed);
		derived = derived.withDerivedSources(proposalSources(root, bases, harnesses));
		// The draft's values files hold the expected outcomes of both parts, so it moves into the held-out directory
		Path heldOut = heldOutDirectory(campaign.header().id());
		derived = derived.withDraft(DraftDirectory.store(derived.draft(), heldOut), derived.changes());
		// A new proposal replaces the revised contract of a test revision, whose draft directory the write removes
		revisionFile(campaign.header().id()).delete();
		new ProposalFile(heldOut, scope.json(), scope.fileReplacer()).write(derived, profiles, harnesses);
		store.writeLintState(campaign.header().id(), linted.state());
		draft.delete();
		if (campaign.pending() instanceof PendingDecision.ContractRevision)
		{
			// The proposal is stored, so the revision no longer waits for a derivation
			campaign = Transitions.apply(campaign, new CampaignEvent.ProposeRevision());
			store.replaceSnapshot(campaign);
		}
		// A new proposal answers an earlier lint pause
		campaign = Transitions.apply(campaign, new CampaignEvent.LintResumed());
		store.replaceSnapshot(campaign);
		return present(root, store, campaign, fork, derived, sliceStart);
	}

	/**
	 * Returns the native hook declarations for the proposal's explicitly scoped harnesses.
	 *
	 * @param harnesses the native harness reports
	 * @param ownerHooks the owner's declarations when its report omitted the optional observations
	 * @return the hook declarations by harness, empty for a legacy singleton
	 */
	private Map<Harness, List<HookRegistration>> scopedHooks(Map<Harness, HarnessMetadata> harnesses,
		List<HookRegistration> ownerHooks)
	{
		Map<Harness, List<HookRegistration>> hooks = new EnumMap<>(Harness.class);
		for (HarnessMetadata harness : harnesses.values())
		{
			List<HookRegistration> fallback = List.of();
			if (harness.harness() == scope.harness())
				fallback = ownerHooks;
			hooks.put(harness.harness(),
				harness.observations().map(HarnessObservations::hookRegistrations).orElse(fallback));
		}
		return hooks;
	}

	/**
	 * Reports the files each harness loads, labeled where a proposal covers multiple harnesses.
	 *
	 * @param root the project root
	 * @param bases the owner's trial plugin bases
	 * @param harnesses the observations of explicitly assigned harnesses
	 * @return the loaded sources of the proposal
	 * @throws IOException if the owner's loading settings cannot be read
	 */
	private List<DerivedSource> proposalSources(Path root, List<PluginBase> bases,
		Map<Harness, HarnessMetadata> harnesses) throws IOException
	{
		if (harnesses.isEmpty())
			return scope.sessions().loadedSources(root, bases).trials();
		List<DerivedSource> sources = new ArrayList<>();
		for (HarnessMetadata harness : new EnumMap<>(harnesses).values())
		{
			for (DerivedSource source : harness.loadedSources())
			{
				sources.add(new DerivedSource(source.path(),
					harness.harness().productName() + " loads this source. " + source.rule()));
			}
		}
		return sources;
	}

	/**
	 * Runs the hooks that run before the model acts, once as a trial runs them and once as the user's sessions run
	 * them, and stores which hooks print different output.
	 *
	 * @param root      the project root
	 * @param campaign  the campaign
	 * @param fork      the campaign's fork
	 * @param incumbent the incumbent's overlay on the fork
	 * @param staged    a staged source that holds every file of the fork
	 * @param loaded    the prompt files that load in trials
	 * @param harnesses the current native observations for explicitly selected harnesses
	 * @return the reason to refuse the campaign if a hook succeeds in the user's sessions and fails in trials, or if a
	 *   hook's standard output or standard error did not reach its end in either place
	 * @throws IOException          if a source cannot be staged or copied, a hook cannot be started or the result
	 *                              cannot be stored
	 * @throws InterruptedException if the thread is interrupted while it waits for a hook
	 */
	private Optional<String> checkHooks(Path root, Campaign campaign, ForkView fork, Overlay incumbent, Path staged,
		List<DerivedSource> loaded, Map<Harness, HarnessMetadata> harnesses) throws IOException, InterruptedException
	{
		Path directory = campaignDirectory(campaign.header().id());
		HookReportFile file = new HookReportFile(directory, scope.json(), scope.fileReplacer());
		Set<Harness> selected = campaign.header().evaluationHarnesses();
		Map<Harness, List<PluginBase>> plugins = harnessBases(harnessPlugins(campaign), fork.workspace());
		Map<Harness, HookReport> reports = new EnumMap<>(Harness.class);
		Map<Harness, List<String>> unapproved = new EnumMap<>(Harness.class);
		List<String> failures = new ArrayList<>();
		List<String> unfinished = new ArrayList<>();
		Path trialSource = null;
		for (Harness harness : new TreeSet<>(selected))
		{
			List<PluginBase> bases = plugins.getOrDefault(harness, List.of());
			HookCheck.InvocationSource hooks = hookInvocations(harness, root, bases);
			Optional<AbstractOptimizerCommandScope.HookPairResolver> nativeComparison =
				scope.nativeHookComparison(harness, root, HookCheck.PROMPT);
			Optional<HookCheck.PeerComparator> peerComparison = scope.peerHookComparison(harness);
			boolean inspectPlugins = (nativeComparison.isPresent() || peerComparison.isPresent()) && !bases.isEmpty();
			if (!inspectPlugins && hooks.read(staged, Optional.empty()).isEmpty())
			{
				reports.put(harness, HookReport.NONE);
				continue;
			}
			if (nativeComparison.isEmpty() && peerComparison.isEmpty())
			{
				Optional<String> refused = scope.hookComparisonRefusal(harness);
				if (refused.isPresent())
					return refused;
			}
			if (trialSource == null)
				trialSource = fork.workspace().stage(incumbent, Set.of(),
					hookSourceSelection(root, campaign, loaded, harnesses));
			List<TrialPluginInput> inputs = new ArrayList<>();
			if (inspectPlugins)
			{
				for (PluginBase base : bases)
				{
					TrialPlugin plugin = base.plugin();
					Optional<String> id = Optional.empty();
					if (plugin.source() instanceof TrialPlugin.Installed)
						id = Optional.of(plugin.name());
					inputs.add(new TrialPluginInput(
						fork.workspace().pluginCopy(plugin, trialSource, PluginRemovals.NONE), id));
				}
			}
			HookCheck.Result result;
			if (peerComparison.isPresent())
				result = HookCheck.runPeer(peerComparison.orElseThrow(), trialSource, staged, inputs, directory);
			else
			{
				AbstractOptimizerCommandScope.HookPairResolver pairs =
					nativeComparison.orElseGet(() -> HookCheck.matchingDeclarations(hooks));
				result = HookCheck.run(pairs, scope::startHookProcess, trialSource, staged, inputs, directory,
					scope.hookNanoTime(), scope.hookOutputSource());
			}
			reports.put(harness, result.report());
			result.unapproved().ifPresent(values -> unapproved.put(harness, values));
			String label;
			if (harnesses.isEmpty())
				label = "";
			else
				label = harness.productName() + ": ";
			for (String failure : result.failures())
				failures.add(label + failure);
			for (String hook : result.unfinished())
				unfinished.add(label + hook);
		}
		if (harnesses.isEmpty())
			file.write(reports.get(scope.harness()), Optional.ofNullable(unapproved.get(scope.harness())));
		else
			file.writeByHarness(reports, unapproved);
		List<String> reasons = new ArrayList<>(2);
		if (!failures.isEmpty())
		{
			reasons.add("These hooks succeed in your sessions but fail in a trial's workspace, which holds only the " +
				"files that trials receive: " + String.join("; ", failures) + ". Change each hook so that it reads only " +
				"files that trials receive, such as the prompt system's files, then run `start` again.");
		}
		if (!unfinished.isEmpty())
		{
			reasons.add("CAT cannot tell what these hooks print, because it did not reach the end of their output within " +
				"30 seconds after their time limit: " + String.join("; ", unfinished) + ". A process that a hook leaves " +
				"running can hold the output open. Make each hook end such a process, or redirect that process's " +
				"output away from the hook's, then run `start` again. " + directory.resolve(HookReportFile.NAME) +
				" holds the times of each read.");
		}
		if (reasons.isEmpty())
			return Optional.empty();
		return Optional.of(String.join(" ", reasons));
	}

	/**
	 * Resolves hook invocations in the selected harness's native configuration.
	 *
	 * @param harness the selected harness
	 * @param root the original project
	 * @param plugins the selected harness's frozen plugin bases
	 * @return a reader for the two copies of the project
	 */
	private HookCheck.InvocationSource hookInvocations(Harness harness, Path root, List<PluginBase> plugins)
	{
		if (harness == scope.harness())
			return (project, home) -> scope.sessions().earlyHooks(project, plugins, home, HookCheck.PROMPT);
		return (project, home) -> PeerHarness.earlyHooks(scope, harness, root, project, plugins, home);
	}

	/**
	 * Returns the common set of trial inputs available before the contract author runs.
	 *
	 * @param root the original project
	 * @param campaign the campaign being prepared
	 * @param loaded the prompt files observed by the selected harnesses
	 * @param harnesses the current native observations for explicitly selected harnesses
	 * @return the trial source selection to compare against the complete staged fork
	 */
	private SourceSelection hookSourceSelection(Path root, Campaign campaign, List<DerivedSource> loaded,
		Map<Harness, HarnessMetadata> harnesses)
	{
		Set<Path> sources = new LinkedHashSet<>();
		sources.add(relativeTarget(campaign));
		for (Path path : derivedPaths(root, loaded))
		{
			if (!EditableFiles.isExternal(path))
				sources.add(path);
		}
		Set<Path> loaders = new HashSet<>(scope.loaderConfiguration());
		for (HarnessMetadata harness : harnesses.values())
			loaders.addAll(harness.loaderFiles());
		return TrialSelection.base(campaign.header().evaluationHarnesses(), sources, loaders, sourcePlugins(campaign));
	}

	/**
	 * Runs the guard pilot of a proposal, reusing the stored pilot of each prompt test that it still describes, then
	 * presents the proposal with the pilot's results. The pilot's control trials install the campaign's trial
	 * plugins. The fork first records the proposal's derived prompt sources, so the pilot's trials see the files that
	 * formal trials will see. Before confirmation, the fork also leaves out those that an earlier proposal needed and
	 * this one does not. After confirmation, nothing leaves the fork, and the campaign stays on its current fork until
	 * the user confirms the revision.
	 * <p>
	 * The caller holds the campaign's write lock, so no other process writes the campaign meanwhile.
	 *
	 * @param root the project root
	 * @param store the store
	 * @param campaign the campaign
	 * @param fork the campaign's fork
	 * @param derived the proposal
	 * @param sliceStart when the command started, which bounds the guard pilot that the command runs
	 * @return the result, which presents no proposal and is {@code running} if the command's slice ended before its
	 *   pilot did
	 * @throws CommandRefusedException if a workspace file of a prompt test collides with a file of the fork that every
	 *   trial receives
	 * @throws IOException if the stored pilot or the workspace cannot be read, or the pilot or the
	 *   campaign cannot be stored
	 * @throws InterruptedException if the thread is interrupted while it waits for a pilot session
	 */
	private CommandResult present(Path root, CampaignStore store, Campaign campaign, ForkView fork,
		DerivedProposal derived, Instant sliceStart)
		throws CommandRefusedException, IOException, InterruptedException
	{
		Set<Path> participants = participants(root, derived);
		if (campaign.isConfirmed())
		{
			// The confirmed campaign keeps its fork until the user confirms the revision that needs a larger one
			if (!unheld(fork, participants).isEmpty())
				fork = fork.extend(root, participants);
		}
		else
		{
			ForkView selected = fork.selectParticipants(root, participants);
			if (!selected.inventory().equals(fork.inventory()))
				campaign = rebind(store, campaign, selected.inventory());
			fork = selected;
		}
		// A derived source that Git ignores joins the fork only here, so neither the contract author nor the checks of
		// its draft saw a workspace file that lands on it
		requireFreeWorkspacePaths(campaign.header().id(), fork.inventory(), derived.contract(),
			trialSelection(root, campaign, derived));

		PluginCheck plugin = pluginCheck(root, campaign, fork);
		if (campaign.pending() instanceof PendingDecision.LintPaused)
			return report(root, campaign, null, lintPausedNotice(campaign));
		if (campaign.pending() instanceof PendingDecision.PromptCertificationUnavailable && !campaign.isConfirmed())
			return report(root, campaign, null, unavailableNotice(campaign));
		String id = campaign.header().id();
		Optional<LintState> stored = store.readLintState(id);
		// A campaign stored before lint has no lint state: one that waits for its first contract lints now, and a
		// confirmed one lints at its next test revision
		if (stored.isPresent() || !campaign.isConfirmed())
		{
			ProposalFile.Stored proposalFile = storedProposal(campaign).orElseThrow(() -> new IOException(
				"Campaign " + id + " has no stored proposal"));
			ProposalFile file = new ProposalFile(heldOutDirectory(id), scope.json(), scope.fileReplacer());
			LintFlow flow = lintFlow(root, store, campaign, fork, null, proposalFile.profiles(),
				proposalFile.harnesses(), plugin, sliceStart, "Run `start` again with the target prompt file",
				linted -> file.write(linted, proposalFile.profiles(), proposalFile.harnesses()));
			LintFlow.Outcome outcome = flow.run(derived, stored.orElseGet(LintState::start));
			campaign = store.load(id).orElseThrow(() -> new IOException("Campaign " + id + " no longer exists"));
			if (!(outcome instanceof LintFlow.Outcome.Passed) && background && stopRequested())
			{
				campaign = Transitions.apply(campaign, new CampaignEvent.Cancel());
				store.replaceSnapshot(campaign);
				return report(root, campaign, null,
					"The background driver was cancelled; its completed lint trials are retained.");
			}
			switch (outcome)
			{
				case LintFlow.Outcome.Passed passed -> derived = passed.proposal();
				case LintFlow.Outcome.Running running ->
				{
					if (background)
						lintRunning = true;
					return report(root, campaign, null, null, true).withNotices(List.of(running.notice() +
						" The proposal is shown once lint and the guard pilot end."));
				}
				case LintFlow.Outcome.Paused paused ->
				{
					campaign = Transitions.apply(campaign, new CampaignEvent.LintPaused(paused.decision()));
					store.replaceSnapshot(campaign);
					return report(root, campaign, null, lintPausedNotice(campaign));
				}
				case LintFlow.Outcome.Unavailable unavailable ->
				{
					campaign = Transitions.apply(campaign,
						new CampaignEvent.ReportUnavailable(Outcome.INELIGIBLE_TRIAL_EFFECT));
					store.replaceSnapshot(campaign);
					return report(root, campaign, null, unavailable.notice() + " " + unavailableNotice(campaign));
				}
			}
		}
		List<String> selectionNotices = selectEvaluators(store, campaign, fork, derived, reports(campaign));
		if (background && stopRequested())
		{
			campaign = Transitions.apply(campaign, new CampaignEvent.Cancel());
			store.replaceSnapshot(campaign);
			return report(root, campaign, null,
				"The background driver was cancelled; its completed selection sessions are retained.");
		}
		Map<String, PilotResult> pilots = pilot(root, campaign, fork, derived, plugin,
			new PilotSlice(scope.clock(), runSettings(), runInterrupts(), sliceStart));
		if (background && stopRequested())
		{
			campaign = Transitions.apply(campaign, new CampaignEvent.Cancel());
			store.replaceSnapshot(campaign);
			return report(root, campaign, null,
				"The background driver was cancelled; its completed pilot trials are retained.");
		}
		Optional<String> pause = GuardPilot.pauseReason(pilots);
		campaign = settlePilotPause(store, campaign, pause);
		// A proposal whose pilot did not finish cannot be confirmed, so the user first chooses to retry or to stop
		if (pause.isPresent())
			return report(root, campaign, null, pilotPausedNotice(campaign));
		// The slice ended with trials to run, so the host agent repeats `start`, which runs them
		if (GuardPilot.endedBySlice(pilots))
			return pilotContinues(root, campaign, pilots);
		Proposal proposal = reviewedProposal(root, store, campaign, fork, derived, pilots, plugin);
		String unfinished = null;
		if (pilots.values().stream().anyMatch(pilot -> pilot.stopReason() != null))
		{
			// An interrupted pilot is unfinished: the next `start` runs the trials that it has not decided
			unfinished = "The proposal cannot be confirmed until its guard pilot finishes. Run `start` again to run " +
				"the pilot's remaining trials, which keeps the trials it decided.";
		}
		List<PromptTest> tests = derived.contract().tests();
		boolean confirmable = proposal.isConfirmable(PromptCertificationScope.WEAKEST_CELL) &&
			tests.stream().allMatch(test -> AssertionChecks.missingExamples(test).isEmpty());
		return report(root, campaign, new Presentation(proposal.render(), confirmable), unfinished).
			withNotices(selectionNotices);
	}

	/**
	 * A proposal that a command presents to the user.
	 *
	 * @param text the rendered proposal
	 * @param confirmable {@code true} if the launcher accepts a confirmation of the proposal now, {@code false} if the
	 *   user can only answer it with feedback
	 */
	private record Presentation(String text, boolean confirmable)
	{
		/**
		 * Creates a presentation.
		 *
		 * @param text the rendered proposal
		 * @param confirmable {@code true} if the launcher accepts a confirmation of the proposal now
		 * @throws NullPointerException if {@code text} is null
		 * @throws IllegalArgumentException if {@code text} is blank
		 */
		private Presentation
		{
			requireThat(text, "text").isNotBlank();
		}
	}

	/**
	 * Returns the lint of a proposal or of a test revision's corrected contract.
	 *
	 * @param root the project root
	 * @param store the store
	 * @param campaign the campaign
	 * @param fork the campaign's fork
	 * @param staged the staged prompt system, or {@code null} to stage it when a contract author session needs it
	 * @param profiles the profile evidence that the proposal was derived with
	 * @param harnesses the verified harness reports
	 * @param plugin the check of the campaign's trial plugins, or {@code null} if the lint only runs its checks
	 * @param sliceStart when the command started, which bounds the lint trials
	 * @param again the instruction that runs the command again, without the final period
	 * @param proposals keeps a proposal that lint changed, or {@code null} if the lint only runs its checks
	 * @return the lint
	 * @throws IOException if the store, the fork or the trial ports cannot be read
	 */
	private LintFlow lintFlow(Path root, CampaignStore store, Campaign campaign, ForkView fork, Path staged,
		ProfileEvidence profiles, Map<Harness, HarnessMetadata> harnesses, PluginCheck plugin, Instant sliceStart,
		String again, LintFlow.Proposals proposals) throws IOException
	{
		String id = campaign.header().id();
		Harness starting = campaign.header().harness();
		RecordedSessions owner = recordedSessions(campaign, store, OptimizationStage.LINT).
			withEvaluatorAgent(scope.evaluatorTiers().xhigh().agent());
		Map<Harness, SessionPort> trialPorts = trialSessions(campaign, owner, harnesses, store, OptimizationStage.LINT);
		EvaluatorPrompt evaluator = evaluatorPrompt(campaign);
		Path relative = relativeTarget(campaign);
		Overlay incumbent = new FileCandidateOverlays(campaignDirectory(id), fork.inventory(), fork::version,
			scope.json(), scope.fileReplacer()).require(campaign.incumbent().snapshot());
		StagedPromptSystem staging = new StagedPromptSystem(fork.workspace(), incumbent, staged);
		LintTrials trials = null;
		LintFlow.TrialCheck trialCheck = null;
		if (plugin != null)
		{
			Map<Harness, List<TrialPlugin>> plugins;
			if (plugin.byHarness().isEmpty())
				plugins = Map.of(starting, plugin.plugins());
			else
				plugins = harnessPlugins(campaign);
			trialCheck = new LintFlow.TrialCheck()
			{
				@Override
				public List<TrialCheckFailure> failures(DerivedProposal proposal) throws IOException
				{
					return trialCheckFailures(campaign, fork, proposal, plugin);
				}

				@Override
				public LintSources sources(DerivedProposal proposal) throws IOException
				{
					return new LintSources(starting, plugins, incumbent, pilotControl(campaign, fork, proposal),
						PromptTestLocations.excluded(proposal.contract(), relative, root),
						trialSelection(root, campaign, proposal));
				}
			};
			VerdictRecords verdicts = new VerdictRecords(store, id, starting, owner.evaluatorVersion());
			trials = new LintTrials(owner, scope.evaluatorTiers().xhigh(), trialPorts, fork.workspace(), relative,
				evaluator, verdicts, scope.json(), campaign.ceiling());
		}
		LintChecks checks = new LintChecks(evaluator, scope.calibrator(), new HeldOutSecrecy(LaunchDenials.of(owner)),
			scope.temporaryDirectory());
		LintFlow.Sessions sessions = new LintFlow.Sessions()
		{
			@Override
			public SessionResult author(SessionRequest request, DerivedProposal current, String kind, String input)
				throws IOException, InterruptedException
			{
				return OptimizerCore.this.author(owner, request, authorDraft(campaign),
					authorOperation(campaign, current, kind, input), current.contract().salt(), "");
			}

			@Override
			public void ended(SessionResult.Completed completed) throws IOException
			{
				Campaign current = store.load(id).orElseThrow(() -> new IOException("Campaign " + id +
					" no longer exists"));
				recordAuthorUsage(store, current, completed);
				authorDraft(campaign).delete();
			}

			@Override
			public AssertionCheckRun checks() throws IOException
			{
				return assertionChecks(store, campaign, staging.stage(), owner, sliceStart);
			}
		};
		LintFlow.EvaluatorVersions evaluatorVersions = (contract, test) ->
		{
			Harness harness = LintTrials.lintHarness(contract, starting, test).orElse(starting);
			return trialPorts.getOrDefault(harness, owner).evaluatorVersion();
		};
		return new LintFlow(new LintFlow.Inputs(scope.json(), schema, contractAuthor(root, campaign, harnesses),
			store, id, root, relative, staging, profiles, checks, heldOutLayout(id, owner), trials, trialCheck,
			new PilotSlice(scope.clock(), runSettings(), runInterrupts(), sliceStart), evaluatorVersions, sessions,
			proposals, again));
	}

	/**
	 * Returns where a campaign keeps held-out content: its held-out directory and every file in it, and the folder
	 * that holds the held-out part's nested sessions.
	 *
	 * @param id    the campaign's identifier
	 * @param owner the port that starts the campaign's sessions
	 * @return the layout
	 * @throws IOException if the directory cannot be listed
	 */
	private HeldOutLayout heldOutLayout(String id, SessionPort owner) throws IOException
	{
		Path heldOut = heldOutDirectory(id).toRealPath();
		Set<Path> files = new HashSet<>();
		try (Stream<Path> paths = Files.walk(heldOut))
		{
			paths.filter(Files::isRegularFile).forEach(files::add);
		}
		Path results = owner.heldOutResultsFolder();
		if (Files.exists(results))
			results = results.toRealPath();
		else
			results = results.toAbsolutePath().normalize();
		return new HeldOutLayout(new HashSet<>(List.of(heldOut, results)), files);
	}

	/**
	 * Returns the notice that tells the user how to answer a lint pause.
	 *
	 * @param campaign the campaign, whose pending decision is a lint pause
	 * @return the notice
	 */
	private static String lintPausedNotice(Campaign campaign)
	{
		String id = campaign.header().id();
		PendingDecision.LintPaused paused = (PendingDecision.LintPaused) campaign.pending();
		StringJoiner notice = new StringJoiner(" ");
		notice.add("The proposal is not shown, and cannot be confirmed, because lint paused: " +
			paused.detail().replaceFirst("^Lint paused: ", ""));
		for (Choice choice : campaign.choices())
		{
			String command = "run `decide " + id + " " + new ChoiceItem(choice, 0, false, 0).id() + "`.";
			switch (choice)
			{
				case RETRY -> notice.add("To retry, " + command);
				case MORE_ROUNDS -> notice.add("To continue for " + LintRepair.ROUNDS_BEFORE_PAUSE +
					" more rounds, " + command);
				case PROPOSED_CHANGE -> notice.add("To revise the contract with the proposed change, " + command);
				case STOP -> notice.add("To stop the campaign, " + command);
				default ->
				{
				}
			}
		}
		if (paused.kind() == PendingDecision.LintPaused.Kind.STALLED)
		{
			notice.add("To describe a change for the next round, run `request-changes " + id + " <feedback>`.");
		}
		return notice.toString();
	}

	/**
	 * Returns the notice of an unconfirmed campaign whose proposal cannot be prompt certified, with the commands of its
	 * choices.
	 *
	 * @param campaign the campaign, which waits for the user's choice about prompt certification being unavailable
	 * @return the notice
	 */
	private static String unavailableNotice(Campaign campaign)
	{
		String id = campaign.header().id();
		PendingDecision.PromptCertificationUnavailable unavailable =
			(PendingDecision.PromptCertificationUnavailable) campaign.pending();
		StringJoiner notice = new StringJoiner(" ");
		notice.add("The proposal is not shown, and cannot be confirmed, because " + unavailable.outcome().label() +
			".");
		for (Choice choice : campaign.choices())
		{
			if (choice == Choice.STOP)
			{
				notice.add("To stop the campaign, run `decide " + id + " " + new ChoiceItem(choice, 0, false, 0).id() +
					"`.");
			}
		}
		return notice.toString();
	}

	/**
	 * Stages the prompt system that the contract author's sessions work in, once, when a session first needs it.
	 */
	private static final class StagedPromptSystem implements LintFlow.Staging
	{
		private final WorkspacePort workspace;
		private final Overlay incumbent;
		private Path staged;

		/**
		 * Creates the stage.
		 *
		 * @param workspace stages the prompt system
		 * @param incumbent the incumbent source
		 * @param staged the staged prompt system, or {@code null} if it is not staged yet
		 */
		StagedPromptSystem(WorkspacePort workspace, Overlay incumbent, Path staged)
		{
			this.workspace = workspace;
			this.incumbent = incumbent;
			this.staged = staged;
		}

		@Override
		public Path stage() throws IOException
		{
			if (staged == null)
				staged = workspace.stage(incumbent, Set.of());
			return staged;
		}
	}

	/**
	 * Reports a campaign whose guard pilot the command's slice left with trials to run. The campaign is
	 * {@code running}, the result presents no proposal, and its summary says how many of the pilot's trials are decided
	 * and that running {@code start} again continues the pilot.
	 *
	 * @param root the project root
	 * @param campaign the campaign
	 * @param pilots the pilot of each prompt test that has one, by prompt test
	 * @return the result
	 * @throws IOException if the fork or the shared capacity hold cannot be read
	 */
	private CommandResult pilotContinues(Path root, Campaign campaign, Map<String, PilotResult> pilots)
		throws IOException
	{
		String progress = pilotProgress(pilots, "Run `start` again with the target prompt file") +
			" The proposal is shown once the pilot ends.";
		return report(root, campaign, null, null, true).withNotices(List.of(progress));
	}

	/**
	 * Returns how far a guard pilot that a slice left unfinished is, and the command that continues it.
	 *
	 * @param pilots the pilot of each prompt test that has one, by prompt test
	 * @param again the instruction to run the command that continues the pilot, without the final period
	 * @return the notice
	 */
	private static String pilotProgress(Map<String, PilotResult> pilots, String again)
	{
		int decided = 0;
		int planned = 0;
		for (PilotResult pilot : pilots.values())
		{
			decided += pilot.trials().size();
			planned += pilot.trialCount();
		}
		return "The guard pilot has decided " + decided + " of " + planned + " trials. " +
			again + " to continue it, which keeps the trials it decided.";
	}

	/**
	 * Records that the guard pilot paused, or that it no longer pauses. The campaign's earlier pilot pause is answered
	 * by this pilot's result, so it is cleared first.
	 * <p>
	 * The caller holds the campaign's write lock, so no other process writes the campaign meanwhile.
	 *
	 * @param store the store
	 * @param campaign the campaign
	 * @param pause why the pilot paused, or empty if no pilot paused
	 * @return the campaign after the pilot's result
	 * @throws IOException if the campaign cannot be stored
	 */
	private Campaign settlePilotPause(CampaignStore store, Campaign campaign, Optional<String> pause)
		throws IOException
	{
		boolean answered = campaign.pending() instanceof PendingDecision.PilotFailure;
		if (!answered && pause.isEmpty())
			return campaign;
		Campaign settled = campaign;
		if (answered)
			settled = Transitions.apply(settled, new CampaignEvent.Choose(Choice.RETRY, 0, 0));
		if (pause.isPresent())
			settled = Transitions.apply(settled, new CampaignEvent.PilotFailed(pause.get()));
		store.replaceSnapshot(settled);
		return settled;
	}

	/**
	 * Returns the notice that tells the user how to answer a paused guard pilot.
	 *
	 * @param campaign the campaign
	 * @return the notice
	 */
	private static String pilotPausedNotice(Campaign campaign)
	{
		String id = campaign.header().id();
		return "The proposal is not shown, and cannot be confirmed, because its guard pilot paused. To run the " +
			"pilot's remaining trials, which keeps the trials it decided, run `decide " + id + " " +
			new ChoiceItem(Choice.RETRY, 0, false, 0).id() + "`. To stop the campaign, run `decide " + id + " " +
			new ChoiceItem(Choice.STOP, 0, false, 0).id() + "`.";
	}

	/**
	 * Returns the notice that tells the user how to answer a contract revision that the contract author has not
	 * derived.
	 *
	 * @param campaign the campaign
	 * @return the notice
	 */
	private static String revisionPausedNotice(Campaign campaign)
	{
		String id = campaign.header().id();
		return "The stored proposal is not shown, and cannot be confirmed, because the contract revision that the " +
			"feedback asked for is not derived. To derive it again from the feedback that the campaign kept, run " +
			"`decide " + id + " " + new ChoiceItem(Choice.RETRY, 0, false, 0).id() + "`. To derive it from other " +
			"feedback, run `request-changes " + id + " <feedback>`. To stop the campaign, run `decide " + id + " " +
			new ChoiceItem(Choice.STOP, 0, false, 0).id() + "`.";
	}

	/**
	 * Runs the guard pilot of a proposal, reusing the stored pilot of each prompt test that it still describes, and
	 * stores the result after every decided trial. The pilot's control trials install the campaign's trial plugins.
	 *
	 * @param root the project root
	 * @param campaign the campaign
	 * @param fork the fork that holds the proposal's derived prompt sources
	 * @param derived the proposal
	 * @param plugin the check of the campaign's trial plugins
	 * @param slice the time bound of the command that runs the pilot, or {@code null} if the pilot runs until every
	 *   trial ends or it stops
	 * @return the pilot of each prompt test, by prompt test, or none when a scope condition identifies an ineligible
	 *   trial effect or control trials cannot remove the dependents
	 * @throws IOException if the stored pilot or the workspace cannot be read, or the pilot cannot be stored
	 * @throws InterruptedException if the thread is interrupted while it waits for a pilot session
	 */
	private Map<String, PilotResult> pilot(Path root, Campaign campaign, ForkView fork, DerivedProposal derived,
		PluginCheck plugin, PilotSlice slice) throws IOException, InterruptedException
	{
		return pilot(root, campaign, fork, derived, plugin, slice, reports(campaign));
	}

	/**
	 * Runs the pilot under the harness reports verified for its proposed lineage.
	 *
	 * @param root the project root
	 * @param campaign the campaign
	 * @param fork the frozen sources
	 * @param derived the proposal
	 * @param plugin the trial plugin check
	 * @param slice the command time bound, or null if unbounded
	 * @param harnesses the verified harness reports
	 * @return the pilot results by test
	 * @throws IOException if the stored pilot or workspace cannot be accessed
	 * @throws InterruptedException if waiting for a pilot session is interrupted
	 */
	private Map<String, PilotResult> pilot(Path root, Campaign campaign, ForkView fork, DerivedProposal derived,
		PluginCheck plugin, PilotSlice slice, Map<Harness, HarnessMetadata> harnesses)
		throws IOException, InterruptedException
	{
		if (!canPilot(campaign, fork, derived, plugin))
			return Map.of();
		PilotFile file = pilotFile(campaign);
		Overlay control = pilotControl(campaign, fork, derived);
		GuardPilot pilot = guardPilot(campaign, fork, harnesses).
			withChecks(selectionPlan(campaign, derived.contract()).pilotChecks());
		Set<Path> excluded = PromptTestLocations.excluded(derived.contract(), relativeTarget(campaign), root);
		// Each decided trial is stored as soon as it is decided, so that a command that ends before the pilot does
		// loses only the trials in flight
		SourceSelection selection = trialSelection(root, campaign, derived);
		Map<String, PilotResult> pilots;
		if (plugin.byHarness().isEmpty())
		{
			pilots = pilot.run(derived.contract(), plugin.plugins(), control, excluded, selection, file.read(),
				scope.random(), file::write, slice);
		}
		else
		{
			pilots = pilot.run(derived.contract(), harnessPlugins(campaign), control, excluded, selection,
				file.read(), scope.random(), file::write, slice);
		}
		file.write(pilots);
		recordPilotDisagreements(campaign, pilots);
		return pilots;
	}

	/**
	 * Indicates whether a proposal's trials can run a guard pilot: no scope condition identifies an ineligible trial
	 * effect, and control trials can remove the dependents that the proposal lists.
	 *
	 * @param campaign the campaign
	 * @param fork     the fork that holds the proposal's derived prompt sources
	 * @param derived  the proposal
	 * @param plugin   the check of the campaign's trial plugins
	 * @return {@code true} if they can
	 * @throws IOException if a file of the fork or of a plugin's base cannot be read
	 */
	private boolean canPilot(Campaign campaign, ForkView fork, DerivedProposal derived, PluginCheck plugin)
		throws IOException
	{
		boolean hasIneligibleTrialEffect = derived.scopeConditions().stream().
			anyMatch(condition -> condition.outcome() == Outcome.INELIGIBLE_TRIAL_EFFECT);
		// Control trials cannot run without dependents that they cannot remove
		return !hasIneligibleTrialEffect && controlRefusals(campaign, fork, derived, plugin).isEmpty();
	}

	/**
	 * Records, for each selection whose certified evaluator the pilot checked, the pilot trials on which the
	 * evaluator's two verdicts differed, so that the proposal lists them.
	 *
	 * @param campaign the campaign
	 * @param pilots   the pilot results
	 * @throws IOException if the recorded selections cannot be read or written
	 */
	private void recordPilotDisagreements(Campaign campaign, Map<String, PilotResult> pilots) throws IOException
	{
		SelectionFile file = new SelectionFile(campaignDirectory(campaign.header().id()), scope.json(),
			scope.fileReplacer());
		List<RecordedSelection> recorded = file.read();
		List<RecordedSelection> updated = new ArrayList<>();
		boolean changed = false;
		for (RecordedSelection selection : recorded)
		{
			RecordedSelection result = selection;
			for (PilotResult pilot : pilots.values())
			{
				if (!pilot.testId().equals(selection.testId()) || !ranIn(campaign, pilot, selection.harness()) ||
					!pilot.checkedAssertions().contains(selection.assertionId()))
				{
					continue;
				}
				List<PilotDisagreement> disagreements = new ArrayList<>();
				for (PilotTrial trial : pilot.trials())
				{
					PilotConsistency check = trial.consistency().get(selection.assertionId());
					if (check != null && !check.isConsistent())
					{
						disagreements.add(new PilotDisagreement("p" + (trial.position() + 1), check.first(),
							check.second()));
					}
				}
				result = selection.withPilotDisagreements(disagreements);
			}
			changed |= !result.equals(selection);
			updated.add(result);
		}
		if (changed)
			file.write(updated);
	}

	/**
	 * Indicates whether a pilot ran in a harness.
	 *
	 * @param campaign the campaign
	 * @param pilot    the pilot
	 * @param harness  the harness
	 * @return {@code true} if the pilot names the harness, or names none and the campaign has no other
	 */
	private static boolean ranIn(Campaign campaign, PilotResult pilot, Harness harness)
	{
		if (pilot.harness() != null)
			return pilot.harness() == harness;
		return campaign.header().evaluationHarnesses().equals(Set.of(harness));
	}

	/**
	 * Counts, for each assertion that a pilot checked, the trials on which its certified evaluator gave the xhigh-tier
	 * evaluator's verdict both times.
	 *
	 * @param campaign the campaign
	 * @param pilots   the campaign's stored pilots
	 * @return the agreements
	 */
	private static List<PilotAgreement> pilotAgreements(Campaign campaign, Collection<PilotResult> pilots)
	{
		List<PilotAgreement> agreements = new ArrayList<>();
		for (PilotResult pilot : pilots)
		{
			for (String assertion : pilot.checkedAssertions())
			{
				for (Harness harness : campaign.header().evaluationHarnesses())
				{
					if (ranIn(campaign, pilot, harness))
					{
						agreements.add(new PilotAgreement(harness, pilot.testId(), assertion,
							pilot.agreements(assertion)));
					}
				}
			}
		}
		return agreements;
	}

	/**
	 * Returns the control overlay of the exact sources the proposal's pilot sees.
	 *
	 * @param campaign the campaign
	 * @param fork the proposal's frozen sources
	 * @param derived the proposal
	 * @return the control overlay
	 * @throws IOException if a frozen source cannot be read
	 */
	private Overlay pilotControl(Campaign campaign, ForkView fork, DerivedProposal derived) throws IOException
	{
		return ControlSource.of(fork.workspace(), fork.inventory(), relativeTarget(campaign),
			derived.contract().projectRemovals(), scope.json());
	}

	/**
	 * Binds the pilot to the owning evaluator and each selected harness's trial port.
	 *
	 * @param campaign the campaign
	 * @param fork the proposal's frozen sources
	 * @return the guard pilot
	 * @throws IOException if the trial ports or evaluator prompt cannot be read
	 */
	private GuardPilot guardPilot(Campaign campaign, ForkView fork) throws IOException
	{
		return guardPilot(campaign, fork, reports(campaign));
	}

	/**
	 * Binds a pilot to the harness reports verified for its proposed lineage.
	 *
	 * @param campaign the campaign
	 * @param fork the frozen sources
	 * @param harnesses the verified harness reports
	 * @return the guard pilot
	 * @throws IOException if the trial ports or evaluator prompt cannot be read
	 */
	private GuardPilot guardPilot(Campaign campaign, ForkView fork, Map<Harness, HarnessMetadata> harnesses)
		throws IOException
	{
		CampaignStore store;
		try
		{
			store = scope.store();
		}
		catch (CommandRefusedException e)
		{
			// The campaign was read from the store, which this scope keeps open once it has opened it
			throw new IllegalStateException("The store of campaign " + campaign.header().id() + " is not open", e);
		}
		SessionPort owner = recordedSessions(campaign, store, OptimizationStage.GUARD_PILOT).
			withEvaluatorAgent(scope.evaluatorTiers().xhigh().agent());
		VerdictRecords verdicts = new VerdictRecords(store, campaign.header().id(), campaign.header().harness(),
			owner.evaluatorVersion());
		Map<Harness, SessionPort> trials = trialSessions(campaign, owner, harnesses, store,
			OptimizationStage.GUARD_PILOT);
		Long auditSeed = null;
		if (campaign.header().auditSeed().isPresent())
			auditSeed = campaign.header().auditSeed().getAsLong();
		PilotAuditLog audits = new PilotAuditLog(store, campaign.header().id(), campaign.header().harness(), auditSeed);
		return new GuardPilot(owner, scope.evaluatorTiers().xhigh(), trials, peerEvaluators(trials), fork.workspace(),
			relativeTarget(campaign), evaluatorPrompt(campaign), verdicts, schema, scope.json(), campaign.ceiling()).
			withAudits(audits);
	}

	/**
	 * Returns the evaluator of each peer harness's pilot trials: the peer's own port under the model and effort of the
	 * peer's xhigh-tier agent. The owner's trials stay with the owner's evaluator.
	 *
	 * @param trials the port of each selected harness
	 * @return the evaluators of the peer harnesses
	 * @throws IOException if a peer's xhigh-tier agent cannot be resolved
	 */
	private Map<Harness, PilotEvaluator> peerEvaluators(Map<Harness, SessionPort> trials) throws IOException
	{
		Map<Harness, PilotEvaluator> evaluators = new EnumMap<>(Harness.class);
		for (Map.Entry<Harness, SessionPort> trial : trials.entrySet())
		{
			if (trial.getKey() == scope.harness())
				continue;
			evaluators.put(trial.getKey(), new PilotEvaluator(trial.getValue(),
				scope.peerEvaluatorTiers(trial.getKey()).xhigh()));
		}
		return evaluators;
	}

	/**
	 * Returns the files of a candidate that every trial of a proposal receives.
	 *
	 * @param root the project root
	 * @param campaign the campaign
	 * @param derived the proposal
	 * @return the selection
	 */
	private SourceSelection trialSelection(Path root, Campaign campaign, DerivedProposal derived)
		throws IOException
	{
		return TrialSelection.base(campaign.header().evaluationHarnesses(), promptSources(root, campaign, derived),
			loaderFiles(campaign), derived.contract(), sourcePlugins(campaign));
	}

	/**
	 * Binds a campaign that waits for its first confirmed contract to the incumbent of its fork's changed files. The
	 * incumbent overlay is saved for the new files before the campaign refers to it.
	 * <p>
	 * The caller holds the campaign's write lock, so no other process writes the campaign meanwhile.
	 *
	 * @param store the store
	 * @param campaign the campaign
	 * @param inventory the fork's files
	 * @return the rebound campaign
	 * @throws IOException if the overlay or the campaign cannot be stored
	 */
	private Campaign rebind(CampaignStore store, Campaign campaign, FileInventory inventory)
		throws IOException
	{
		Overlay incumbent = Overlay.of(inventory);
		new FileCandidateOverlays(campaignDirectory(campaign.header().id()), inventory, scope.json(),
			scope.fileReplacer()).save(incumbent);
		Campaign rebound = campaign.withIncumbent(incumbent.identity());
		store.replaceSnapshot(rebound);
		return rebound;
	}

	/**
	 * Returns the file that holds a campaign's guard pilot.
	 *
	 * @param campaign the campaign
	 * @return the file
	 * @throws IOException if the host session's CAT session directory cannot be opened
	 */
	private PilotFile pilotFile(Campaign campaign) throws IOException
	{
		return new PilotFile(heldOutDirectory(campaign.header().id()), scope.json(), scope.fileReplacer());
	}

	/**
	 * Returns the proposal as the user reviews it, with its lint results and warnings. Presenting a proposal and
	 * confirming it both build it here, so that both render the same text.
	 *
	 * @param root     the project root
	 * @param store    the store
	 * @param campaign the campaign
	 * @param fork     the campaign's fork
	 * @param derived  the proposal
	 * @param pilots   the guard pilot of each prompt test that has one, by prompt test
	 * @param plugin   the check of the campaign's trial plugins
	 * @return the proposal
	 * @throws IOException if the target's prompt certification record or the campaign's lint record cannot be read
	 */
	private Proposal reviewedProposal(Path root, CampaignStore store, Campaign campaign, ForkView fork,
		DerivedProposal derived, Map<String, PilotResult> pilots, PluginCheck plugin) throws IOException
	{
		Proposal proposal = proposal(root, campaign, fork, derived, pilots, plugin);
		Optional<LintState> lint = store.readLintState(campaign.header().id());
		if (lint.isPresent())
			return proposal.withLint(lint.get());
		return proposal;
	}

	/**
	 * Completes a derived proposal for presentation and confirmation.
	 *
	 * @param root the project root
	 * @param campaign the campaign
	 * @param fork the campaign's fork
	 * @param derived the proposal
	 * @param pilots the guard pilot of each prompt test that has one, by prompt test
	 * @param plugin the check of the campaign's trial plugins
	 * @return the proposal
	 * @throws IOException if the target's prompt certification record cannot be read
	 */
	private Proposal proposal(Path root, Campaign campaign, ForkView fork, DerivedProposal derived,
		Map<String, PilotResult> pilots, PluginCheck plugin) throws IOException
	{
		FileInventory inventory = fork.inventory();
		EditableFiles editableFiles = editableFiles(root, campaign, inventory);
		LinkReport links = LinkReport.of(inventory, editableFiles);
		PromptCertificationStatus incumbent = null;
		PromptCertificationHistory history = history(root, relativeTarget(campaign));
		if (!history.entries().isEmpty())
		{
			// Compare each harness's latest entry with the fork's files and the campaign's known conditions
			incumbent = promptCertificationStatus(history, inventory::entry, campaign.identity(),
				record -> derived.contract().minimumPassRate());
		}
		SourceSelection selection = trialSelection(root, campaign, derived);
		List<String> trialFiles = new ArrayList<>();
		for (Path file : inventory.entries().keySet())
		{
			if (!PortablePaths.isRooted(file) && selection.selects(file))
				trialFiles.add(PortablePaths.text(file));
		}
		return Proposal.of(derived, campaign, links, relativeTarget(campaign),
			scope.calibrator(), schema, incumbent, pilots, plugin, controlRefusals(campaign, fork, derived, plugin),
			trialFiles, new HookReportFile(campaignDirectory(campaign.header().id()), scope.json(),
			scope.fileReplacer()).read(), ReferencedFiles.of(derived.contract().referencedFiles(), inventory,
			editableFiles), BlockedEditReport.of(derived.blockedEdits(), inventory, editableFiles),
			selectionPlan(campaign, derived.contract())).withXhighEvaluators(xhighEvaluators(campaign));
	}

	/**
	 * Returns what the xhigh evaluator agent of each harness that evaluates the campaign's target resolves to now.
	 *
	 * @param campaign the campaign
	 * @return the resolution of each harness whose agent can be resolved; a harness that has no installed artifact to
	 *   resolve it through, or no xhigh agent, is absent
	 * @throws InterruptedIOException if the thread is interrupted while an agent is resolved
	 */
	private Map<Harness, AssertionEvaluatorTierResolution> xhighEvaluators(Campaign campaign)
		throws InterruptedIOException
	{
		Map<Harness, AssertionEvaluatorTierResolution> result = new EnumMap<>(Harness.class);
		for (Harness harness : campaign.header().evaluationHarnesses())
		{
			try
			{
				currentTier(harness, AssertionEvaluatorTiers.XHIGH_AGENT).ifPresent(xhigh -> result.put(harness, xhigh));
			}
			catch (InterruptedIOException e)
			{
				throw e;
			}
			catch (IOException _)
			{
				// The harness cannot resolve its agents here, so the proposal does not name its xhigh evaluator
			}
		}
		return result;
	}

	/**
	 * Selects the evaluator of each evaluated assertion of a proposal that has no valid selection. An assertion whose
	 * selection cannot finish stays without one, so it is not evaluated until a later {@code start} selects its
	 * evaluator, and its notice says why. A harness that lacks any of the four evaluator agents fails the selection.
	 * The sessions of a selection that stopped are recorded as they complete, so that running the command again
	 * reads each one again, instead of repeating it, when its whole request is identical.
	 *
	 * @param store the campaign store
	 * @param campaign the campaign
	 * @param fork the campaign's fork
	 * @param derived the proposal
	 * @param harnesses the verified harness reports
	 * @return a notice for each assertion whose selection could not finish or stopped
	 * @throws IOException if the recorded selections cannot be read or written
	 * @throws InterruptedException if the thread is interrupted while it waits for a session
	 */
	private List<String> selectEvaluators(CampaignStore store, Campaign campaign, ForkView fork,
		DerivedProposal derived, Map<Harness, HarnessMetadata> harnesses) throws IOException, InterruptedException
	{
		String id = campaign.header().id();
		SessionPort owner = sessions(campaign);
		Map<Harness, SessionPort> ports = trialSessions(campaign, owner, harnesses);
		EvaluatorPrompt protocol = evaluatorPrompt(campaign);
		Contract contract = derived.contract();
		Map<Harness, SelectionHarness> selecting = new LinkedHashMap<>();
		for (Harness harness : campaign.header().evaluationHarnesses())
		{
			SessionPort port = ports.getOrDefault(harness, owner);
			AssertionEvaluatorTiers tiers;
			if (harness == scope.harness())
				tiers = scope.evaluatorTiers();
			else
				tiers = scope.peerEvaluatorTiers(harness);
			selecting.put(harness, new SelectionHarness(harness.commandName(), protocol, contract.evaluator(), tiers,
				retryingRateLimits(request -> selectionSession(port, request)), new SessionStoryExpander(port)));
		}
		SelectionSessions author = retryingRateLimits(request -> selectionSession(owner, request));
		Overlay incumbent = new FileCandidateOverlays(campaignDirectory(id), fork.inventory(), fork::version,
			scope.json(), scope.fileReplacer()).require(campaign.incumbent().snapshot());
		// An assertion that this campaign has not tuned starts from what the project delivered after an earlier campaign
		Map<String, Path> directories = new HashMap<>();
		PromptTestLocations.of(contract, relativeTarget(campaign)).forEach(
			(testId, location) -> directories.put(testId, location.directory()));
		SelectionRun run = new SelectionRun(scope.json(), scope.fileReplacer(), scope.clock(), store, id,
			campaignDirectory(id), tuningStore(), DeliveredCalibration.ofProject(scope.json(),
			campaign.header().root(), directories), ConcurrencyPolicy.selectionWindow(campaign));
		SelectionRun.Result selected = run.run(contract, author, selecting,
			() -> fork.workspace().stage(incumbent, Set.of()), this::currentTier);
		selectionSummary = selected.summary();
		return selected.notices();
	}

	/**
	 * Returns sessions of evaluator selection that run again, after a backoff, when a session ends rate limited. A
	 * request to stop the background driver ends the wait.
	 *
	 * @param sessions the sessions to run
	 * @return the sessions with retries
	 */
	private SelectionSessions retryingRateLimits(SelectionSessions sessions)
	{
		return new RateLimitRetries(sessions, scope.clock(), scope.waiting(), scope.sliceSettings().pollInterval(),
			scope.random(), () ->
			{
				if (background && stopRequested())
					throw new IOException("The background driver was asked to stop.");
			});
	}

	/**
	 * Runs one session of evaluator selection and waits for its result.
	 *
	 * @param port the session port of the harness that runs the session
	 * @param request the session's request
	 * @return the session's result
	 * @throws IOException if the session cannot start, or the background driver was asked to stop
	 * @throws InterruptedException if the thread is interrupted while it waits, in which case the session is interrupted
	 */
	private SessionResult selectionSession(SessionPort port, SessionRequest request)
		throws IOException, InterruptedException
	{
		if (background && stopRequested())
			throw new IOException("The background driver was asked to stop.");
		SessionRequest started = request;
		// The assertion evaluator runs at the tier that selection is trying, so only the contract author's sessions
		// resolve to the role's agent
		if (request.role() != SessionRole.EVALUATOR)
			started = request.withProfile(port.effectiveProfile(request));
		return await(port.start(started));
	}

	/**
	 * Decides which evaluated assertions of a proposal keep the evaluator selection that is recorded for the campaign,
	 * and which have none that is valid. Deciding starts no session: an assertion whose evaluator setting is stale or
	 * whose identity changed is only listed.
	 *
	 * @param campaign the campaign
	 * @param contract the proposed contract
	 * @return the plan
	 * @throws IOException if the recorded selections or an evaluator agent cannot be read
	 */
	private SelectionPlan selectionPlan(Campaign campaign, Contract contract) throws IOException
	{
		List<RecordedSelection> recorded = new SelectionFile(campaignDirectory(campaign.header().id()), scope.json(),
			scope.fileReplacer()).read();
		return SelectionPlan.of(contract, campaign.header().evaluationHarnesses(), recorded, this::currentTier);
	}

	/**
	 * Resolves an assertion evaluator agent of a harness to the model and effort that its definition names now: the
	 * host session's harness through its own installation, and a peer harness through the peer's installed artifact.
	 *
	 * @param harness the harness whose agent to resolve
	 * @param agent the agent's name
	 * @return the resolution, or empty if the agent is gone
	 * @throws IOException if the agent cannot be resolved, or the peer harness has no installed artifact
	 */
	private Optional<AssertionEvaluatorTierResolution> currentTier(Harness harness, String agent) throws IOException
	{
		AssertionEvaluatorTiers tiers;
		if (harness == scope.harness())
			tiers = scope.evaluatorTiers();
		else
			tiers = scope.peerEvaluatorTiers(harness);
		try
		{
			return tiers.resolve(agent);
		}
		catch (InterruptedException e)
		{
			Thread.currentThread().interrupt();
			InterruptedIOException interrupted = new InterruptedIOException("Interrupted while it resolved " + agent);
			interrupted.initCause(e);
			throw interrupted;
		}
	}

	/**
	 * Checks that control trials can remove the dependents of the target that a proposal lists: from the fork's files,
	 * and from the base of each trial plugin that the project builds.
	 *
	 * @param campaign the campaign
	 * @param fork the campaign's fork
	 * @param derived the proposal
	 * @param plugin the check of the campaign's trial plugins
	 * @return the reasons that block confirmation; empty if control trials can remove every dependent
	 * @throws IOException if a file of the fork or of the plugin's base cannot be read
	 */
	private List<String> controlRefusals(Campaign campaign, ForkView fork, DerivedProposal derived,
		PluginCheck plugin) throws IOException
	{
		List<String> problems = controlProblems(campaign, fork, derived, plugin);
		if (problems.isEmpty())
			return List.of();
		return List.of("Control trials cannot remove the dependents of the target that the proposal lists: " +
			String.join("; ", problems) + ". Run `request-changes` with feedback that corrects the dependents.");
	}

	/**
	 * Returns why a proposal's lint trials cannot run: each scope condition that makes a required trial path write
	 * outside the trial copy, and the dependents that control trials cannot remove.
	 *
	 * @param campaign the campaign
	 * @param fork the campaign's fork
	 * @param derived the proposal
	 * @param plugin the check of the campaign's trial plugins
	 * @return the failures, in order; empty if the lint trials can run
	 * @throws IOException if a file of the fork or of the plugin's base cannot be read
	 */
	private List<TrialCheckFailure> trialCheckFailures(Campaign campaign, ForkView fork, DerivedProposal derived,
		PluginCheck plugin) throws IOException
	{
		List<TrialCheckFailure> failures = new ArrayList<>();
		List<ScopeCondition> conditions = derived.scopeConditions();
		for (int i = 0; i < conditions.size(); ++i)
		{
			ScopeCondition condition = conditions.get(i);
			if (condition.outcome() == Outcome.INELIGIBLE_TRIAL_EFFECT)
			{
				failures.add(new TrialCheckFailure(OptionalInt.of(i), "a required trial path writes outside the " +
					"trial copy: " + condition.evidence()));
			}
		}
		List<String> problems = controlProblems(campaign, fork, derived, plugin);
		if (!problems.isEmpty())
		{
			failures.add(new TrialCheckFailure(OptionalInt.empty(), "control trials cannot remove the dependents " +
				"of the target that the proposal lists: " + String.join("; ", problems)));
		}
		return failures;
	}

	/**
	 * Returns why control trials cannot remove the dependents of the target that a proposal lists: from the fork's
	 * files, and from the base of each trial plugin that the project builds.
	 *
	 * @param campaign the campaign
	 * @param fork the campaign's fork
	 * @param derived the proposal
	 * @param plugin the check of the campaign's trial plugins
	 * @return each problem; empty if control trials can remove every dependent
	 * @throws IOException if a file of the fork or of the plugin's base cannot be read
	 */
	private List<String> controlProblems(Campaign campaign, ForkView fork, DerivedProposal derived,
		PluginCheck plugin) throws IOException
	{
		Contract contract = derived.contract();
		if (contract.dependents().isEmpty())
			return List.of();
		Path target = relativeTarget(campaign);
		List<String> problems = new ArrayList<>(ControlSource.problems(fork.workspace(), fork.inventory(), target,
			contract.projectRemovals(), scope.json()));
		Map<Harness, PluginCheck> checks = plugin.byHarness();
		if (checks.isEmpty())
			checks = Map.of(campaign.header().harness(), plugin);
		for (Map.Entry<Harness, PluginCheck> entry : checks.entrySet())
		{
			for (TrialPlugin trialPlugin : entry.getValue().plugins())
			{
				if (trialPlugin.isProjectBuilt())
				{
					problems.addAll(ControlSource.pluginProblems(trialPlugin,
						fork.workspace().pluginBase(trialPlugin.baseDigest()), target,
						contract.pluginRemovals(trialPlugin, entry.getKey()), scope.json()));
				}
			}
		}
		for (Dependent dependent : contract.dependents())
		{
			if (dependent.location() == Dependent.Location.PLUGIN)
				controlPluginRefusal(dependent, checks).ifPresent(problems::add);
		}
		return problems;
	}

	/**
	 * Validates that a packaged dependent identifies the intended project-built trial plugin.
	 *
	 * @param dependent a packaged dependent
	 * @param checks the selected harnesses' plugin checks
	 * @return why the reference cannot be applied to a control trial, if applicable
	 */
	private static Optional<String> controlPluginRefusal(Dependent dependent, Map<Harness, PluginCheck> checks)
	{
		List<TrialPlugin> built = checks.entrySet().stream().
			filter(entry -> dependent.harness().isEmpty() || dependent.harness().get() == entry.getKey()).
			flatMap(entry -> entry.getValue().plugins().stream()).filter(TrialPlugin::isProjectBuilt).
			filter(plugin -> plugin.name().equals(dependent.plugin())).distinct().toList();
		String subject = "the dependent " + PortablePaths.text(dependent.path()) + " lies in the plugin " +
			dependent.plugin();
		if (dependent.harness().isPresent())
			subject += " for " + dependent.harness().get().productName();
		if (built.isEmpty())
			return Optional.of(subject + ", which is not a trial plugin that the project builds");
		if (built.size() > 1)
			return Optional.of(subject + ", which has different builds across harnesses. Name its harness");
		return Optional.empty();
	}

	/**
	 * Checks a campaign's trial plugins against the fork's files and the plugins' bases: the prompt files that no
	 * mapping covers, the mapped files that differ from the base's, the files that load in production but not in
	 * trials, and the plugins' hooks whose trial approval could not be verified.
	 *
	 * @param root the project root
	 * @param campaign the campaign, whose trial plugins are recorded
	 * @param fork the campaign's fork
	 * @return the check
	 * @throws IOException if a plugin's base, a hook declaration, the stored proposal or a file that loads cannot be
	 *   read
	 */
	private PluginCheck pluginCheck(Path root, Campaign campaign, ForkView fork) throws IOException
	{
		Map<Harness, HarnessMetadata> reports = reports(campaign);
		if (reports.isEmpty())
		{
			return pluginCheck(root, campaign, fork, scope.harness(), campaign.plugins().orElseThrow(),
				Optional.empty());
		}
		Map<Harness, PluginCheck> checks = new EnumMap<>(Harness.class);
		for (Map.Entry<Harness, List<TrialPlugin>> entry : harnessPlugins(campaign).entrySet())
		{
			Harness harness = entry.getKey();
			checks.put(harness, pluginCheck(root, campaign, fork, harness, entry.getValue(),
				Optional.of(reports.get(harness))));
		}
		return PluginCheck.forHarnesses(checks);
	}

	/**
	 * Checks one harness's plugin coverage using only its native loading observations and frozen bases.
	 *
	 * @param root the project root
	 * @param campaign the campaign
	 * @param fork its source and frozen bases
	 * @param harness the harness that uses these plugins
	 * @param plugins the harness's ordered plugins
	 * @param observed the persisted native loader evidence for a shared harness
	 * @return the harness's coverage
	 * @throws IOException if the recorded source, plugin base or loader data cannot be read
	 */
	private PluginCheck pluginCheck(Path root, Campaign campaign, ForkView fork, Harness harness,
		List<TrialPlugin> plugins, Optional<HarnessMetadata> observed) throws IOException
	{
		FileInventory inventory = fork.inventory();
		SortedSet<Path> promptFiles = editableFiles(root, campaign, inventory).promptFiles(inventory);
		List<PluginBase> bases = bases(plugins, fork.workspace());
		Optional<HarnessObservations> observations = observed.flatMap(HarnessMetadata::observations);
		LoadedSources loaded;
		if (observations.isPresent())
		{
			HarnessObservations facts = observations.get();
			loaded = new LoadedSources(List.of(), facts.projectSources(), facts.productionOnly(), facts.homeOnly(),
				facts.unreachable());
		}
		else if (harness == scope.harness())
			loaded = scope.sessions().loadedSources(root, bases);
		else
			loaded = new LoadedSources(List.of(), observed.orElseThrow().loadedSources(), List.of(), List.of(),
				List.of());
		Map<String, FileInventory> baseFiles = new HashMap<>();
		Optional<List<String>> nativeHooks = new HookReportFile(campaignDirectory(campaign.header().id()), scope.json(),
			scope.fileReplacer()).unapproved(harness);
		List<String> hooks = new ArrayList<>(nativeHooks.orElseGet(() ->
			observations.map(HarnessObservations::unapprovedHooks).orElse(List.of())));
		Map<String, Path> baseDirectories = new HashMap<>();
		for (PluginBase base : bases)
		{
			String name = base.plugin().name();
			baseDirectories.put(name, base.directory());
			if (base.plugin().isProjectBuilt())
				baseFiles.put(name, InventoryScanner.scan(base.directory(), Set.of()));
			if (nativeHooks.isEmpty() && observations.isEmpty() && harness == scope.harness())
			{
				for (String hook : scope.sessions().unapprovedHooks(base.directory()))
					hooks.add(name + " " + hook);
			}
		}
		Set<Path> projectSources;
		if (observations.isEmpty() && harness == scope.harness())
			projectSources = loadsFromProject(root, bases, promptFiles);
		else
			projectSources = projectSources(harness, loaded.trials(), promptFiles);
		PluginMapping.Coverage coverage = PluginMapping.check(inventory, promptFiles, projectSources, plugins, baseFiles);
		HarnessMetadata.UnloadedSettings recorded = observed.flatMap(HarnessMetadata::unloadedSettings).orElse(null);
		return new PluginCheck(plugins, coverage.uncovered(), coverage.differing(), loaded.productionOnly(),
			loaded.homeOnly(), hooks, baseDirectories, settingsWarning(root, harness, recorded), Map.of());
	}

	/**
	 * Returns the warning about the project settings that one harness's trials do not load.
	 *
	 * @param root     the project root
	 * @param harness  the harness
	 * @param recorded what the harness's persisted report records about the unloaded settings, or {@code null} if no
	 *                 report records it
	 * @return the warning that lists the recorded settings, or, if {@code recorded} is {@code null} and {@code harness}
	 *   is this scope's harness, the settings that this harness finds in the project; empty if that list is empty, or
	 *   if {@code recorded} is {@code null} and {@code harness} is a peer harness
	 * @throws IOException if a settings file cannot be read or parsed
	 */
	private Optional<PluginCheck.SettingsWarning> settingsWarning(Path root, Harness harness,
		HarnessMetadata.UnloadedSettings recorded) throws IOException
	{
		List<String> settings = List.of();
		if (recorded != null)
			settings = recorded.settings();
		else if (harness == scope.harness())
			settings = scope.sessions().unloadedSettings(root);

		if (settings.isEmpty())
			return Optional.empty();
		return Optional.of(new PluginCheck.SettingsWarning(harness, settings));
	}

	/**
	 * Reads the stored proposal.
	 *
	 * @param root the project root
	 * @param campaign the campaign
	 * @return the proposal, or empty if none is stored
	 * @throws IOException if the stored proposal cannot be read or no longer validates against the project
	 */
	private Optional<DerivedProposal> stored(Path root, Campaign campaign) throws IOException
	{
		try
		{
			return validatedProposal(root, campaign);
		}
		catch (InvalidProposalException e)
		{
			throw new IOException("The stored proposal no longer validates against the project: " +
				String.join("; ", e.problems()) + ". Run `start` to derive a new proposal.", e);
		}
	}

	/**
	 * Reads the stored proposal and validates it against the project.
	 *
	 * @param root     the project root
	 * @param campaign the campaign
	 * @return the proposal, or empty if none is stored
	 * @throws IOException              if the stored proposal cannot be read
	 * @throws InvalidProposalException if the stored proposal no longer validates against the project. The exception
	 *                                  lists every problem found.
	 */
	private Optional<DerivedProposal> validatedProposal(Path root, Campaign campaign)
		throws IOException, InvalidProposalException
	{
		Optional<ProposalFile.Stored> stored = storedProposal(campaign);
		if (stored.isEmpty())
			return Optional.empty();
		ProposalFile.Stored proposal = stored.get();
		return Optional.of(proposal.restore(contractAuthor(root, campaign).proposal(proposal.derivation(),
			proposal.draft(), proposal.observedSources(), proposal.profiles(), proposal.salt(), proposal.replaced())));
	}

	/**
	 * Reads the stored proposal without validating it.
	 *
	 * @param campaign the campaign
	 * @return the proposal, or empty if none is stored
	 * @throws IOException if the stored proposal cannot be read
	 */
	private Optional<ProposalFile.Stored> storedProposal(Campaign campaign) throws IOException
	{
		Optional<ProposalFile.Stored> stored = new ProposalFile(heldOutDirectory(campaign.header().id()), scope.json(),
			scope.fileReplacer()).read();
		if (stored.isPresent())
		{
			Set<Harness> selected = campaign.header().evaluationHarnesses();
			Set<Harness> observed = stored.get().harnesses().keySet();
			if (!selected.equals(observed) && !(observed.isEmpty() && selected.equals(Set.of(campaign.header().harness()))))
				throw new IOException("The stored proposal does not hold evidence for " + harnessNames(selected));
		}
		return stored;
	}

	/**
	 * Returns the staged observations needed by a shared evaluation.
	 *
	 * @param campaign the campaign
	 * @return the harness observations, or none when only the owner evaluates
	 * @throws IOException if the stored evidence cannot be read
	 */
	private Map<Harness, HarnessMetadata> reports(Campaign campaign) throws IOException
	{
		if (campaign.header().evaluationHarnesses().equals(Set.of(campaign.header().harness())))
			return Map.of();
		return storedProposal(campaign).map(ProposalFile.Stored::harnesses).orElse(Map.of());
	}

	/**
	 * Verifies the proposed measurement conditions before launching more work.
	 *
	 * @param root the project root
	 * @param campaign the campaign
	 * @param fork the existing fork
	 * @throws CommandRefusedException if a harness cannot launch or its observations changed
	 * @throws IOException if the stored evidence or staged source cannot be read
	 * @throws InterruptedException if the harness probe is interrupted
	 */
	private void verifyHarnessConditions(Path root, Campaign campaign, ForkView fork)
		throws CommandRefusedException, IOException, InterruptedException
	{
		verifyHarnessConditions(root, campaign, fork, false);
	}

	/**
	 * Verifies the harness pins and allows only a newer evaluator version while migrating assertion examples.
	 *
	 * @param root the project root
	 * @param campaign the campaign
	 * @param fork the existing fork
	 * @param migratingExamples whether the confirmed tests require example migration
	 * @return the verified pins to use for a revised contract
	 * @throws CommandRefusedException if a harness cannot launch or its observations changed
	 * @throws IOException if the stored evidence or staged source cannot be read
	 * @throws InterruptedException if the harness probe is interrupted
	 */
	private Map<Harness, HarnessMetadata> verifyHarnessConditions(Path root, Campaign campaign, ForkView fork,
		boolean migratingExamples) throws CommandRefusedException, IOException, InterruptedException
	{
		Map<Harness, HarnessMetadata> pinned = reports(campaign);
		if (pinned.isEmpty())
			return pinned;
		Path directory = campaignDirectory(campaign.header().id());
		Overlay incumbent = new FileCandidateOverlays(directory, fork.inventory(), fork::version, scope.json(),
			scope.fileReplacer()).require(campaign.incumbent().snapshot());
		Path staged = fork.workspace().stage(incumbent, Set.of());
		Map<Harness, HarnessMetadata> current = harnessReports(root, staged, relativeTarget(campaign), pinned.keySet(),
			harnessBases(harnessPlugins(campaign), fork.workspace()));
		Map<Harness, HarnessMetadata> verified = new EnumMap<>(Harness.class);
		for (Map.Entry<Harness, HarnessMetadata> entry : current.entrySet())
		{
			Harness harness = entry.getKey();
			HarnessMetadata observed = entry.getValue();
			HarnessMetadata expected = pinned.get(harness);
			int evaluatorVersion = observed.runtime().evaluatorVersion();
			if (migratingExamples && evaluatorVersion > expected.runtime().evaluatorVersion())
				expected = expected.withEvaluatorVersion(evaluatorVersion);
			if (!observed.matchesPinned(expected))
			{
				throw new CommandRefusedException(harness.productName() +
					" no longer supplies the loader, profiles or runtime recorded in this proposal. Restore its " +
					"recorded configuration before continuing.", null,
					CommandRefusedException.Reason.HARNESS_CONDITIONS_CHANGED);
			}
			if (harness != scope.harness())
				requirePeerPort(observed);
			verified.put(harness, expected);
		}
		return verified;
	}

	/**
	 * Returns the selected trial ports with the campaign's approved extra permissions.
	 *
	 * @param campaign the campaign
	 * @param owner the owner's session port
	 * @return the harness trial ports, or empty for the ordinary owner-only route
	 * @throws IOException if a required peer port cannot be built
	 */
	private Map<Harness, SessionPort> trialSessions(Campaign campaign, SessionPort owner) throws IOException
	{
		return trialSessions(campaign, owner, reports(campaign));
	}

	/**
	 * Returns trial ports bound to the specified harness metadata.
	 *
	 * @param campaign the campaign
	 * @param owner the owner's session port
	 * @param harnesses the verified harness reports
	 * @return the harness trial ports, or empty for the ordinary owner-only route
	 * @throws IOException if a required peer port cannot be built
	 */
	private Map<Harness, SessionPort> trialSessions(Campaign campaign, SessionPort owner,
		Map<Harness, HarnessMetadata> harnesses) throws IOException
	{
		return trialSessions(campaign, owner, harnesses, null, null);
	}

	/**
	 * Returns trial ports bound to the specified harness metadata, whose peer ports write a usage record for each
	 * session that they start.
	 *
	 * @param campaign the campaign
	 * @param owner the owner's session port, which already writes the records of its own sessions
	 * @param harnesses the verified harness reports
	 * @param store the store that holds the campaign's usage records, or {@code null} to record nothing
	 * @param stage the stage that the peer sessions belong to, or {@code null} to record nothing
	 * @return the harness trial ports, or empty for the ordinary owner-only route
	 * @throws IOException if a required peer port cannot be built
	 */
	private Map<Harness, SessionPort> trialSessions(Campaign campaign, SessionPort owner,
		Map<Harness, HarnessMetadata> harnesses, CampaignStore store, OptimizationStage stage) throws IOException
	{
		Map<Harness, SessionPort> sessions = new EnumMap<>(Harness.class);
		for (HarnessMetadata metadata : harnesses.values())
		{
			Harness harness = metadata.harness();
			SessionPort port = owner;
			if (harness != scope.harness())
			{
				port = new ExtraPermissionSessions(scope.peerTrialSessions(harness, metadata),
					campaign.header().extraPermissions(), scope.roleAgents());
				if (stage != null)
				{
					port = new RecordedSessions(port, new SessionUsageRecorder(store, campaign.header().id()), harness,
						stage);
				}
			}
			sessions.put(harness, port);
		}
		return sessions;
	}

	/**
	 * Returns the loader files that the campaign requires, including those of each selected harness.
	 *
	 * @param campaign the campaign
	 * @return the files that configure loading
	 * @throws IOException if the harness evidence cannot be read
	 */
	private Set<Path> loaderFiles(Campaign campaign) throws IOException
	{
		return loaderFiles(reports(campaign));
	}

	/**
	 * Returns the loader files that the campaign requires, from the evidence of its harnesses.
	 *
	 * @param harnesses the evidence of each selected harness that is not the owner
	 * @return the files that configure loading
	 */
	private Set<Path> loaderFiles(Map<Harness, HarnessMetadata> harnesses)
	{
		Set<Path> files = new HashSet<>(scope.loaderConfiguration());
		for (HarnessMetadata harness : harnesses.values())
			files.addAll(harness.loaderPaths().orElseGet(harness::loaderFiles));
		return files;
	}

	/**
	 * Binds the confirmed contract's cell addresses to the evidence that the user reviewed.
	 *
	 * @param proposal the displayed proposal
	 * @param promptCertificationScope the chosen prompt certification scope
	 * @param harnesses the harness runtime and loader evidence
	 * @param campaign the campaign with pinned trial plugins
	 * @param workspace the frozen plugin bases
	 * @param migratingExamples whether the new lineage incorporates the current evaluator version
	 * @return the confirmation events
	 * @throws IOException if a plugin manifest cannot be read
	 */
	private List<CampaignEvent> confirmation(Proposal proposal, PromptCertificationScope promptCertificationScope,
		Map<Harness, HarnessMetadata> harnesses, Campaign campaign, WorkspacePort workspace,
		boolean migratingExamples) throws IOException
	{
		List<CampaignEvent> events = proposal.confirmation(promptCertificationScope, scope.random().nextLong());
		if (harnesses.isEmpty() && !migratingExamples)
			return events;
		List<CampaignEvent> scoped = new ArrayList<>();
		for (CampaignEvent event : events)
		{
			if (event instanceof CampaignEvent.Confirm confirm)
			{
				MeasurementIdentity environment;
				if (harnesses.isEmpty())
				{
					environment = new MeasurementIdentity(Map.of(MeasurementCondition.EVALUATOR,
						String.valueOf(scope.sessions().evaluatorVersion())));
				}
				else
					environment = harnessEnvironment(confirm.contract(), harnesses, harnessPlugins(campaign), workspace);
				scoped.add(new CampaignEvent.Confirm(confirm.contract(), confirm.contractHash(), confirm.seed(), environment));
			}
			else
				scoped.add(event);
		}
		return scoped;
	}

	/**
	 * Opens the author checkpoint file of a campaign.
	 *
	 * @param campaign the campaign with an author operation
	 * @return the private phase store
	 * @throws IOException if the held-out directory cannot be opened
	 */
	private AuthorDraftFile authorDraft(Campaign campaign) throws IOException
	{
		return new AuthorDraftFile(heldOutDirectory(campaign.header().id()), scope.json(), scope.fileReplacer());
	}

	/**
	 * Binds a retained author to its inputs and the user's feedback.
	 *
	 * @param campaign the current campaign
	 * @param previous the affected proposal, or null for an initial derivation
	 * @param kind the purpose of the author session
	 * @param input the feedback or revised test identifier, or null for an initial derivation
	 * @return the identity of the operation
	 */
	private Sha256 authorOperation(Campaign campaign, DerivedProposal previous, String kind, String input)
	{
		ObjectNode value = scope.json().createObjectNode().put("kind", kind).put("input", input).
			put("base", campaign.incumbent().snapshot().hex());
		if (campaign.isConfirmed())
			value.put("lineage", campaign.lineage().number());
		if (previous != null)
			value.put("previous", previous.derivation()).put("salt", previous.contract().salt());
		return Sha256.of(scope.json().writeValueAsBytes(value));
	}

	/**
	 * Records the completed author's usage once its evaluated validation has finished.
	 *
	 * @param store the campaign store
	 * @param campaign the current campaign
	 * @param completed the completed author phase, with cumulative usage after correction
	 * @return the campaign after the usage observation
	 * @throws IOException if the observation cannot be saved
	 */
	private static Campaign recordAuthorUsage(CampaignStore store, Campaign campaign, SessionResult.Completed completed)
		throws IOException
	{
		if (completed.usage() == null)
			return campaign;
		Campaign updated = Transitions.apply(campaign, new CampaignEvent.ObserveTokenUsage(SessionRole.CONTRACT_AUTHOR,
			completed.usage()));
		store.replaceSnapshot(updated);
		return updated;
	}

	/**
	 * Offers a retry without admitting more checks or pilot trials until the user chooses it.
	 *
	 * @param store the campaign store
	 * @param campaign the current campaign whose draft remains available
	 * @param detail the refused check's infrastructure outcome
	 * @param feedback the revision feedback, or null for an initial proposal
	 * @return the paused campaign
	 * @throws IOException if the retry choice cannot be saved
	 */
	private static Campaign pauseAssertionChecks(CampaignStore store, Campaign campaign, String detail, String feedback)
		throws IOException
	{
		PendingDecision.AssertionCheckFailure pause = new PendingDecision.AssertionCheckFailure(detail,
			Objects.requireNonNullElse(feedback, ""));
		Campaign paused = Transitions.apply(campaign, new CampaignEvent.AssertionCheckFailed(pause));
		store.replaceSnapshot(paused);
		return paused;
	}

	/**
	 * Describes how the campaign continues its held-out checks after an infrastructure pause.
	 *
	 * @param id the campaign identifier
	 * @return the recovery notice
	 */
	private static String assertionChecksPaused(String id)
	{
		return "The proposal's assertion checks paused. To retry the retained draft, run `decide " + id + " " +
			new ChoiceItem(Choice.RETRY, 0, false, 0).id() + "`. To stop the campaign, run `decide " + id + " " +
			new ChoiceItem(Choice.STOP, 0, false, 0).id() + "`.";
	}

	/**
	 * Creates the held-out checks of the author draft and uses the frozen evaluator on the campaign's session port. The
	 * checks are the lint of the evaluated assertions, so their sessions are recorded under the lint stage, whichever
	 * stage the author that they check belongs to.
	 *
	 * @param store the campaign store
	 * @param campaign the campaign whose assertion check records are used
	 * @param project the staged default project
	 * @param port the campaign's session port
	 * @param sliceStart when the command started
	 * @return the check run shared by the first draft and its correction
	 * @throws IOException if the private evaluator directory cannot be created
	 */
	private AssertionCheckRun assertionChecks(CampaignStore store, Campaign campaign, Path project,
		RecordedSessions port, Instant sliceStart) throws IOException
	{
		String id = campaign.header().id();
		Path directory = heldOutDirectory(id).resolve("assertion_evaluator");
		Files.createDirectories(directory);
		PilotSlice slice = new PilotSlice(scope.clock(), runSettings(), runInterrupts(), sliceStart);
		RecordedSessions checkSessions = port.withStage(OptimizationStage.LINT);
		CampaignTiers tiers = tiers(campaign);
		String linter = RoleAgent.ASSERTION_LINTER.agentName(tiers.tier(RoleAgent.ASSERTION_LINTER));
		// The contract's evaluator is the xhigh binding of its harness, and the contract stores no agent for it
		String xhigh = scope.evaluatorTiers().xhigh().agent();
		EvaluatedAssertionChecks.EvaluatorCallback callback = new EvaluatedAssertionChecks.EvaluatorCallback()
		{
			@Override
			public SessionResult run(SessionRequest request) throws IOException, InterruptedException
			{
				return assertionEvaluator(checkSessions, request, slice, request.role().label(), null);
			}

			@Override
			public SessionResult run(SessionRequest request, EvaluatedAssertionChecks.Use use,
				AssertionEvaluatorProfile profile) throws IOException, InterruptedException
			{
				if (use == EvaluatedAssertionChecks.Use.LINT)
					return assertionEvaluator(checkSessions, request, slice, RoleAgent.ASSERTION_LINTER.label(), linter);
				String agent = profile.agent();
				if (agent == null)
					agent = xhigh;
				return assertionEvaluator(checkSessions, request, slice, request.role().label(), agent);
			}
		};
		EvaluatedAssertionChecks checks = new EvaluatedAssertionChecks(scope.json(), new EvaluatorPrompt(scope.json(),
			directory), store, id, callback);
		return new AssertionCheckRun(scope.json(), schema, checks, project, directory, campaign.incumbent().snapshot(),
			assertionAttempts(campaign), tiers.profile(RoleAgent.ASSERTION_LINTER), campaign.ceiling());
	}

	/**
	 * Opens the held-out infrastructure attempt count.
	 *
	 * @param campaign the campaign whose check is running
	 * @return the file that owns its failure count
	 * @throws IOException if the campaign directory cannot be opened
	 */
	private AssertionAttemptFile assertionAttempts(Campaign campaign) throws IOException
	{
		return new AssertionAttemptFile(heldOutDirectory(campaign.header().id()), scope.json(), scope.fileReplacer());
	}

	/**
	 * Presents a slice that retained its draft and ended before all assertion checks finished.
	 *
	 * @param root the project root
	 * @param campaign the current campaign
	 * @param reason why the checks stopped
	 * @return status with the instruction to continue
	 * @throws IOException if campaign status cannot be read
	 */
	private CommandResult assertionChecksContinue(Path root, Campaign campaign, String reason) throws IOException
	{
		return report(root, campaign, null, null, true).withNotices(List.of(reason +
			" Run `start` to continue the proposal's assertion checks."));
	}

	/**
	 * Runs the frozen evaluator once, retrying a provider hold without charging another infrastructure attempt.
	 *
	 * @param port the campaign's session port, which records each session that the evaluator starts
	 * @param request the held-out evaluator request
	 * @param slice the command's admission and grace settings
	 * @param role the role that the evaluator's usage records name
	 * @param agent the agent that the evaluator's usage records name, or {@code null} if no agent ran it
	 * @return a completed or failed infrastructure attempt
	 * @throws IOException if the shared capacity or interrupt signal cannot be read
	 * @throws InterruptedException if the evaluator or the command is interrupted
	 */
	private SessionResult assertionEvaluator(RecordedSessions port, SessionRequest request, PilotSlice slice, String role,
		String agent) throws IOException, InterruptedException
	{
		Instant heldUntil = Instant.MIN;
		Pause poll = scope.waiting().every(slice.settings().pollInterval());
		while (true)
		{
			checkEvaluatorSlice(slice, slice.deadline());
			Instant now = slice.clock().instant();
			Instant sharedHold = port.sharedHoldUntil(now).orElse(now);
			Instant until = heldUntil;
			if (sharedHold.isAfter(until))
				until = sharedHold;
			if (now.isBefore(until))
			{
				if (!until.isBefore(slice.deadline()))
					throw new AssertionCheckRun.Deferred("The assertion evaluator is on hold until " + until + ".");
				poll.pause();
				continue;
			}

			SessionResult result = awaitAssertionEvaluator(port.start(request, role, agent), slice);
			switch (result)
			{
				case SessionResult.RateLimited limited -> heldUntil = limited.hold().endsAt();
				case SessionResult.Refused refused ->
				{
					if (refused.afterLongestHold())
						throw new AssertionCheckRun.Deferred("The provider refused the assertion evaluator after a hold.");
					heldUntil = refused.hold().endsAt();
				}
				case SessionResult.LaunchRefused refused -> throw new AssertionCheckRun.Deferred(refused.reason());
				case SessionResult.Interrupted _ -> throw new InterruptedException("The assertion evaluator was interrupted.");
				case SessionResult.Completed _, SessionResult.Failed _ ->
				{
					return result;
				}
			}
		}
	}

	/**
	 * Waits for an evaluator only through the slice's grace period and cancels on an interrupt.
	 *
	 * @param handle the running evaluator
	 * @param slice the command's slice
	 * @return the session result
	 * @throws IOException if the interrupt signal cannot be read
	 * @throws InterruptedException if the command or the session is interrupted
	 */
	private SessionResult awaitAssertionEvaluator(SessionHandle handle, PilotSlice slice)
		throws IOException, InterruptedException
	{
		try
		{
			while (true)
			{
				try
				{
					return handle.completion().toCompletableFuture().get(slice.settings().pollInterval().toNanos(),
						TimeUnit.NANOSECONDS);
				}
				catch (TimeoutException _)
				{
					checkEvaluatorSlice(slice, slice.graceEnd());
				}
			}
		}
		catch (ExecutionException e)
		{
			return new SessionResult.Failed("The assertion evaluator session failed: " + e.getCause(), List.of());
		}
		catch (IOException | InterruptedException | AssertionCheckRun.Deferred e)
		{
			handle.interrupt();
			throw e;
		}
	}

	/**
	 * Stops assertion checks at a slice boundary or a host interrupt.
	 *
	 * @param slice the command's slice
	 * @param deadline the finish or admission deadline
	 * @throws IOException if the interrupt signal cannot be read
	 * @throws InterruptedException if the host interrupted the command
	 */
	private static void checkEvaluatorSlice(PilotSlice slice, Instant deadline) throws IOException, InterruptedException
	{
		if (slice.interrupts().isInterruptedAfter(slice.start()))
			throw new InterruptedException("The host interrupted the assertion checks.");
		if (!slice.clock().instant().isBefore(deadline))
			throw new AssertionCheckRun.Deferred("The slice ended before all assertion checks finished.");
	}

	/**
	 * Runs an author and keeps the result across retries of its held-out checks.
	 *
	 * @param port the campaign's session port
	 * @param original the author request with its draft validator
	 * @param file the campaign's private author checkpoint
	 * @param operation the logical derivation or test revision
	 * @param salt the fixed generator seed of this operation
	 * @param feedback the user's feedback for a full proposal revision, or empty
	 * @return the latest author result, including the first reply if a correction ran
	 * @throws IOException if the checkpoint or session could not be read or written
	 * @throws InterruptedException if a session or the command is interrupted
	 */
	private SessionResult author(SessionPort port, SessionRequest original, AuthorDraftFile file, Sha256 operation,
		long salt, String feedback) throws IOException, InterruptedException
	{
		SessionRequest request = original.withProfile(port.effectiveProfile(original));
		Sha256 binding = Sha256.of(scope.json().writeValueAsBytes(List.of(request.source(),
			request.turns(), request.profile(), request.timeLimit(), request.readOnly())));
		AuthorDraftFile.Saved previous = file.read().orElse(null);
		if (previous != null && (!previous.operation().equals(operation) || !previous.request().equals(binding)))
		{
			discardAuthorDraft(port, file, previous);
			previous = null;
		}

		try
		{
			if (previous != null && previous.finalPhase())
			{
				if (previous.claim().isPresent())
					discardAuthor(port, previous.claim().orElseThrow());
				return previous.result();
			}
			if (previous != null)
				return continueAuthor(port, request, file, previous);
			if (!port.recoversContractAuthor())
				return localAuthor(port, request, file, operation, salt, binding, feedback);

			UUID id = UUID.randomUUID();
			SessionResult initial = await(port.startContractAuthor(authorTurns(request, request.turns(), Optional.empty()),
				id, Optional.empty()));
			if (!(initial instanceof SessionResult.Completed completed))
				return initial;
			RetainedTrialClaim claim = authorCheckpoint(port, id);
			if (claim.completedTurns() != request.turns().size())
				throw new IOException("The broker has no matching initial contract author checkpoint.");
			AuthorDraftFile.Saved draft = new AuthorDraftFile.Saved(operation, salt, binding, false, completed,
				Optional.of(claim), feedback);
			file.write(draft);
			return continueAuthor(port, request, file, draft);
		}
		catch (AssertionCheckRun.Interrupted e)
		{
			throw (InterruptedException) e.getCause();
		}
	}

	/**
	 * Discards an older operation before a new one is allowed to replace it.
	 *
	 * @param port the campaign's session port
	 * @param file the author checkpoint
	 * @param previous the older draft
	 * @throws IOException if retained evidence cannot be discarded
	 */
	private static void discardAuthorDraft(SessionPort port, AuthorDraftFile file,
		AuthorDraftFile.Saved previous) throws IOException
	{
		if (previous.claim().isPresent())
			discardAuthor(port, previous.claim().orElseThrow());
		file.delete();
	}

	/**
	 * Runs an author on a port that handles its correction inline.
	 *
	 * @param port the campaign's session port
	 * @param request the author request
	 * @param file the author checkpoint
	 * @param operation the operation key
	 * @param salt the fixed generator seed
	 * @param binding the request identity
	 * @param feedback the user's feedback, or empty
	 * @return the most recent author result
	 * @throws IOException if the session or checkpoint fails
	 * @throws InterruptedException if the command or session is interrupted
	 */
	private SessionResult localAuthor(SessionPort port, SessionRequest request, AuthorDraftFile file,
		Sha256 operation, long salt, Sha256 binding, String feedback) throws IOException, InterruptedException
	{
		FollowUp validate = completed ->
		{
			try
			{
				file.write(new AuthorDraftFile.Saved(operation, salt, binding, false, completed, Optional.empty(), feedback));
			}
			catch (IOException e)
			{
				throw new UncheckedIOException(e);
			}
			return request.followUp().orElseThrow().next(completed);
		};
		SessionResult result = await(port.start(authorTurns(request, request.turns(), Optional.of(validate))));
		if (result instanceof SessionResult.Completed completed)
			file.write(new AuthorDraftFile.Saved(operation, salt, binding, true, completed, Optional.empty(), feedback));
		return result;
	}

	/**
	 * Checks a saved draft after the author released native capacity and applies the optional correction once.
	 *
	 * @param port the campaign's session port
	 * @param request the author request
	 * @param file the author checkpoint
	 * @param draft the initial author phase
	 * @return the most recent author result
	 * @throws IOException if the checkpoint or session could not be read or written
	 * @throws InterruptedException if the command or session is interrupted
	 */
	private SessionResult continueAuthor(SessionPort port, SessionRequest request, AuthorDraftFile file,
		AuthorDraftFile.Saved draft) throws IOException, InterruptedException
	{
		RetainedTrialClaim claim = draft.claim().orElse(null);
		if (claim != null)
		{
			RetainedTrialClaim current = authorCheckpoint(port, claim.requestId());
			if (!current.equals(claim))
			{
				requireAuthorSuccessor(claim, current);
				SessionResult.Completed recovered = port.recoverContractAuthor(request, claim, current);
				return saveAuthorPhase(port, file, draft, recovered, Optional.of(current));
			}
		}

		Optional<String> correction = request.followUp().orElseThrow().next(draft.result());
		if (correction.isEmpty())
			return saveAuthorPhase(port, file, draft, draft.result(), draft.claim());
		if (claim == null)
		{
			file.delete();
			return localAuthor(port, request, file, draft.operation(), draft.salt(), draft.request(), draft.feedback());
		}

		SessionResult result = await(port.startContractAuthor(authorTurns(request, List.of(correction.orElseThrow()),
			Optional.empty()), claim.requestId(), Optional.of(claim)));
		if (!(result instanceof SessionResult.Completed completed))
			return result;
		RetainedTrialClaim current = authorCheckpoint(port, claim.requestId());
		requireAuthorSuccessor(claim, current);
		return saveAuthorPhase(port, file, draft, completed, Optional.of(current));
	}

	/**
	 * Confirms that a guarded correction advanced the author by exactly one turn in the same native session.
	 *
	 * @param earlier the initial phase's claim
	 * @param later the corrected phase's claim
	 * @throws IOException if the broker reported an unrelated checkpoint
	 */
	private static void requireAuthorSuccessor(RetainedTrialClaim earlier, RetainedTrialClaim later) throws IOException
	{
		if (later.completedTurns() != (long) earlier.completedTurns() + 1 ||
			!later.identity().session().equals(earlier.identity().session()) ||
			later.identity().slotGeneration().equals(earlier.identity().slotGeneration()))
			throw new IOException("The broker has no matching corrected contract author checkpoint.");
	}

	/**
	 * Saves the final author result before allowing the broker to remove the native session.
	 *
	 * @param port the campaign's session port
	 * @param file the campaign's author checkpoint
	 * @param draft the initial phase, which identifies the operation being completed
	 * @param result the author result ready for final validation
	 * @param claim the slot to discard, or empty if the author ran without the broker
	 * @return the saved result
	 * @throws IOException if saving or releasing the checkpoint fails
	 */
	private static SessionResult.Completed saveAuthorPhase(SessionPort port, AuthorDraftFile file,
		AuthorDraftFile.Saved draft, SessionResult.Completed result, Optional<RetainedTrialClaim> claim)
		throws IOException
	{
		file.write(new AuthorDraftFile.Saved(draft.operation(), draft.salt(), draft.request(), true, result, claim,
			draft.feedback()));
		if (claim.isPresent())
			discardAuthor(port, claim.orElseThrow());
		return result;
	}

	/**
	 * Releases only the suspended slot belonging to the observed author, allowing a prior discard to have finished.
	 *
	 * @param port the session port that owns the slot
	 * @param claim the original author checkpoint
	 * @throws IOException if the broker cannot settle the slot
	 */
	private static void discardAuthor(SessionPort port, RetainedTrialClaim claim) throws IOException
	{
		RetainedTrialResponse discarded = port.retainedTrial(RetainedTrialRequest.discard(claim.requestId(),
			Optional.of(claim.identity())));
		RetainedTrialResponse.Status status = discarded.status();
		if (!claim.requestId().equals(discarded.requestId()) ||
			(status != RetainedTrialResponse.Status.DISCARDED && status != RetainedTrialResponse.Status.ABSENT))
		{
			throw new IOException("The broker could not release the retained contract author session.");
		}
	}

	/**
	 * Waits for the broker to settle the current author checkpoint.
	 *
	 * @param port the session port that owns the author
	 * @param id the original request identity
	 * @return the broker's guarded resumption identity
	 * @throws IOException if no matching checkpoint settles
	 * @throws InterruptedException if the wait is interrupted
	 */
	private RetainedTrialClaim authorCheckpoint(SessionPort port, UUID id)
		throws IOException, InterruptedException
	{
		Instant deadline = scope.clock().instant().plusSeconds(30L);
		Pause poll = scope.waiting().every(SessionRequestForwarder.RESPONSE_POLL);
		while (true)
		{
			RetainedTrialResponse status = port.retainedTrial(RetainedTrialRequest.status(id));
			if (!id.equals(status.requestId()))
				throw new IOException("The broker answered for a different contract author session.");
			if (status.status() == RetainedTrialResponse.Status.READY)
				return new RetainedTrialClaim(id, status.identity().orElseThrow(), status.completedTurns().orElseThrow());
			if (status.status() != RetainedTrialResponse.Status.BUSY || !scope.clock().instant().isBefore(deadline))
				throw new IOException("The broker has no matching contract author checkpoint.");
			poll.pause();
		}
	}

	/**
	 * Keeps the author's launch settings and sends only the listed turns in this phase.
	 *
	 * @param source the original request
	 * @param turns the initial turns or the single correction
	 * @param followUp the inline validator for a local author
	 * @return a request for one phase, with validation performed after it releases capacity
	 */
	private static SessionRequest authorTurns(SessionRequest source, List<String> turns, Optional<FollowUp> followUp)
	{
		return new SessionRequest(source.role(), source.part(), source.source(), turns, source.readOnly(),
			source.timeLimit(), source.profile(), source.files(), followUp, source.controlSource(),
			source.extraPermissions(), source.turnObserver(), source.evidencePrompt(), source.pluginInputs());
	}

	/**
	 * Waits for a session.
	 *
	 * @param handle the session
	 * @return the session's result
	 * @throws IOException if the session fails abnormally
	 * @throws InterruptedException if the thread is interrupted. The session is interrupted too.
	 */
	private SessionResult await(SessionHandle handle) throws IOException, InterruptedException
	{
		try
		{
			if (!background)
				return handle.completion().toCompletableFuture().get();
			Instant stopAt = null;
			while (true)
			{
				try
				{
					return handle.completion().toCompletableFuture().get(runSettings().pollInterval().toNanos(),
						TimeUnit.NANOSECONDS);
				}
				catch (TimeoutException _)
				{
					if (stopAt == null && stopRequested())
						stopAt = scope.clock().instant().plus(runSettings().grace());
					if (stopAt != null && !scope.clock().instant().isBefore(stopAt))
					{
						handle.interrupt();
						return new SessionResult.Interrupted(List.of());
					}
				}
			}
		}
		catch (ExecutionException e)
		{
			throw new IOException("The session failed: " + e.getCause(), e.getCause());
		}
		catch (InterruptedException e)
		{
			handle.interrupt();
			throw e;
		}
	}

	/**
	 * Returns how far lint got with each prompt test of a campaign that waits for its first confirmation.
	 *
	 * @param root the project root
	 * @param campaign the campaign
	 * @return the report, or {@code null} if the campaign is confirmed or has not linted
	 * @throws IOException if the lint state or the stored proposal cannot be read
	 */
	private LintReport lintReport(Path root, Campaign campaign) throws IOException
	{
		if (campaign.isConfirmed())
			return null;
		String id = campaign.header().id();
		// The campaign may belong to another session, whose store holds its lint state
		Optional<LintState> stored = new FileCampaignStore(campaignsOf(id), root, scope.json(),
			scope.fileReplacer()).readLintState(id);
		if (stored.isEmpty())
			return null;
		int replaced = 0;
		Optional<ProposalFile.Stored> proposal = new ProposalFile(heldOutDirectory(id), scope.json(),
			scope.fileReplacer()).read();
		if (proposal.isPresent())
		{
			for (Replaced testCases : proposal.get().replaced().values())
				replaced += testCases.heldOut();
		}
		return LintStatus.of(stored.get(), campaign.pending() instanceof PendingDecision.LintPaused, replaced);
	}

	/**
	 * Builds a status result.
	 *
	 * @param root the project root
	 * @param campaign the campaign
	 * @param presentation the proposal that the command presents, which the result names the file of, or {@code null}
	 * @param message a notice, or {@code null}
	 * @return the result
	 * @throws IOException if the fork or the shared capacity hold cannot be read, or the proposal's file cannot be
	 *   written
	 */
	private CommandResult report(Path root, Campaign campaign, Presentation presentation, String message)
		throws IOException
	{
		return report(root, campaign, presentation, message, false);
	}

	/**
	 * Builds a status result. A result that presents a proposal asks the user to confirm it or to answer it with
	 * feedback, and a result for a campaign that a background driver of another process runs names no command to run.
	 *
	 * @param root the project root
	 * @param campaign the campaign
	 * @param presentation the proposal that the command presents, which the result names the file of, or {@code null}
	 * @param message a notice, or {@code null}
	 * @param pilotUnfinished {@code true} if a command left the campaign's guard pilot with trials to run, which makes
	 *   the campaign {@code running}
	 * @return the result
	 * @throws IOException if the fork or the shared capacity hold cannot be read, or the proposal's file cannot be
	 *   written
	 */
	private CommandResult report(Path root, Campaign campaign, Presentation presentation, String message,
		boolean pilotUnfinished) throws IOException
	{
		boolean links = false;
		Path directory = campaignDirectory(campaign.header().id());
		if (scope.forks().exists(directory))
		{
			ForkView fork = scope.forks().open(root, directory);
			FileInventory inventory = fork.inventory();
			links = !LinkReport.of(inventory, editableFiles(root, campaign, inventory)).entries().isEmpty();
		}
		Instant sharedHoldUntil = scope.sessions().sharedHoldUntil(scope.clock().instant()).orElse(null);
		ReportEvidence evidence = new ReportEvidence(List.of(), links, false, null).
			withSharedHoldUntil(sharedHoldUntil).withCertifiedEnvironment(deliveredEnvironment(root, campaign));
		if (pilotUnfinished)
			evidence = evidence.withUnfinishedPilot();
		Collection<PilotResult> pilots = pilotFile(campaign).read().values();
		evidence = evidence.withLint(lintReport(root, campaign)).withTokenUsage(tokenUsage(root, campaign)).
			withAuditLog(auditLog(root, campaign)).withPilotAgreements(pilotAgreements(campaign, pilots)).
			withCurrentEvaluators(currentEvaluators(campaign)).withPilots(pilots, schema);
		CommandResult result = new CommandResult(StatusReport.of(campaign, evidence), campaign.header().harness(),
			null, null, message);
		if (presentation != null)
		{
			result = presenting(result, new ProposalTextFile(directory, scope.fileReplacer()).write(presentation.text()),
				presentation.confirmable());
		}
		List<String> notices = new ArrayList<>();
		Optional<BackgroundDriver.Owner> owner =
			BackgroundDriver.owner(lockFile(campaign.header().id()), scope.fileLocks(), scope.json());
		if (!background && owner.isPresent())
		{
			notices.add("Background driver holds the campaign; started " + owner.get().started() +
				". Use `status` for progress or `stop` to end it.");
			result = result.withContinuation(Continuation.WAIT);
		}
		if (owner.isEmpty())
		{
			Path ended = lockFile(campaign.header().id()).resolveSibling("background-result.json");
			if (Files.isRegularFile(ended))
			{
				ObjectNode saved = (ObjectNode)
					scope.json().readTree(Files.readString(ended));
				result = new CommandResult(result.status(), null, result.harness(), result.proposalFile(),
					result.delivery(), result.message(), result.notices(), saved);
			}
		}
		if (owner.isEmpty())
			deadDriverNotice(lockFile(campaign.header().id())).ifPresent(notices::add);
		Path failure = noticeFailureFile(campaign.header().id());
		if (Files.isRegularFile(failure))
			notices.add(Files.readString(failure));
		notices.addAll(StuckSlots.notices(lockFile(campaign.header().id())));
		if (campaign.header().harness() == scope.harness())
		{
			CampaignTiers.aliasNotice(scope.bundledTierMapping(), scope.roleAgents()).ifPresent(notices::add);
			String id = campaign.header().id();
			CampaignStore store = new FileCampaignStore(campaignsOf(id), root, scope.json(), scope.fileReplacer());
			ModelDrift.notice(scope.bundledTierMapping(), store.readSessionUsage(id)).ifPresent(notices::add);
		}
		return result.withNotices(notices);
	}

	/**
	 * Returns a result that presents a proposal: it names the proposal's file and asks the user to confirm the
	 * proposal, or to answer it with feedback if the launcher refuses a confirmation of it.
	 *
	 * @param result the campaign's result
	 * @param file the file that holds the proposal's text
	 * @param confirmable {@code true} if the launcher accepts a confirmation of the proposal now
	 * @return the result
	 */
	private static CommandResult presenting(CommandResult result, Path file, boolean confirmable)
	{
		Continuation.Decision decision;
		if (confirmable)
			decision = Continuation.Decision.CONTRACT_CONFIRMATION;
		else
			decision = Continuation.Decision.CONTRACT_FEEDBACK;
		// A result that presents a proposal repeats its notices in its message, which the host agent shows
		return new CommandResult(result.status().withContinuation(Continuation.ask(decision)), null, result.harness(),
			file, result.delivery(), result.message(), List.of(), result.backgroundResult()).
			withNotices(result.notices());
	}

	/**
	 * Returns the tokens that a campaign's nested sessions used, by stage, role and tier.
	 * <p>
	 * The xhigh binding is the model and effort that the xhigh-tier assertion evaluator agent of the harness that
	 * started the campaign resolves to now, whether or not the campaign has a confirmed contract. A command of another
	 * harness resolves the agent through that harness's installed artifact. If it cannot, the campaign has no binding,
	 * because the evaluator profile that the contract froze may no longer be the agent's.
	 *
	 * @param root     the project root
	 * @param campaign the campaign
	 * @return the profile
	 * @throws IOException if the session usage records cannot be read
	 */
	private TokenUsageProfile tokenUsage(Path root, Campaign campaign) throws IOException
	{
		Map<Harness, TrialProfile> bindings;
		if (campaign.header().harness() == scope.harness())
			bindings = TokenUsageBindings.of(scope.harness(), scope.evaluatorTiers());
		else
			bindings = peerBindings(campaign.header().harness());
		String id = campaign.header().id();
		Map<Harness, Map<TierProblemType, AgentTier>> bundled = Map.of();
		if (campaign.header().harness() == scope.harness())
			bundled = bundledTiers().read();
		// The campaign may belong to another session, whose store holds its session usage records and trial records
		CampaignStore store = new FileCampaignStore(campaignsOf(id), root, scope.json(), scope.fileReplacer());
		return TokenUsageProfile.of(bindings, store.readSessionUsage(id), bundled, TrialTasks.read(store, id));
	}

	/**
	 * Returns what the evaluator agents of a confirmed campaign resolve to now: the xhigh agent and each agent that a
	 * setting records, in each harness that evaluates the target.
	 *
	 * @param campaign the campaign
	 * @return each resolvable harness's agents, without an agent that no longer exists, and without a harness that
	 *   cannot be resolved, such as a peer that has no installed artifact; empty if the campaign has no confirmed
	 *   contract
	 * @throws InterruptedIOException if the thread is interrupted while an agent is resolved
	 */
	private Map<Harness, Map<String, AssertionEvaluatorTierResolution>> currentEvaluators(Campaign campaign)
		throws InterruptedIOException
	{
		if (!campaign.isConfirmed())
			return Map.of();
		Map<Harness, Map<String, AssertionEvaluatorTierResolution>> result = new EnumMap<>(Harness.class);
		for (Harness harness : campaign.header().evaluationHarnesses())
		{
			Set<String> agents = new TreeSet<>();
			agents.add(AssertionEvaluatorTiers.XHIGH_AGENT);
			for (AssertionEvaluatorSetting setting : campaign.contract().evaluatorSettings())
			{
				if (setting.harness() == harness)
					agents.add(setting.resolution().agent());
			}
			try
			{
				Map<String, AssertionEvaluatorTierResolution> current = new TreeMap<>();
				for (String agent : agents)
					currentTier(harness, agent).ifPresent(resolution -> current.put(agent, resolution));
				result.put(harness, current);
			}
			catch (InterruptedIOException e)
			{
				throw e;
			}
			catch (IOException _)
			{
				// The harness has no installed artifact to resolve its agents through, so its prompt certifications are not
				// judged stale
			}
		}
		return result;
	}

	/**
	 * Returns the xhigh binding of another harness, resolved through that harness's installed artifact.
	 *
	 * @param harness the other harness
	 * @return the harness's binding, or none if its xhigh agent cannot be resolved
	 * @throws InterruptedIOException if the thread is interrupted while the agent is resolved
	 */
	private Map<Harness, TrialProfile> peerBindings(Harness harness) throws InterruptedIOException
	{
		try
		{
			return TokenUsageBindings.of(harness, scope.peerEvaluatorTiers(harness));
		}
		catch (InterruptedIOException e)
		{
			throw e;
		}
		catch (IOException _)
		{
			return Map.of();
		}
	}

	/**
	 * Returns what reads the tiers that the tier mapping bundled with CAT gives to the problem types of the harness of
	 * this command.
	 *
	 * @return the reader
	 */
	private BundledTiers bundledTiers()
	{
		Harness harness = scope.harness();
		return () -> Map.of(harness, scope.bundledTierMapping().tiers());
	}

	/**
	 * Returns what the audits of a campaign's certified assertion evaluators recorded: the number of audited trials of
	 * each assertion and the disagreements that they queued for the user.
	 *
	 * @param root the project root
	 * @param campaign the campaign
	 * @return the audit log
	 * @throws IOException if the audit log cannot be read
	 */
	private AuditLog auditLog(Path root, Campaign campaign) throws IOException
	{
		String id = campaign.header().id();
		// The campaign may belong to another session, whose store holds its audit log
		return new FileCampaignStore(campaignsOf(id), root, scope.json(), scope.fileReplacer()).
			readAuditLog(id);
	}

	/**
	 * Returns the environment that a campaign's delivered prompt certification was measured in, read from the record that
	 * the delivery wrote to the target's prompt certification history.
	 *
	 * @param root the project root
	 * @param campaign the campaign
	 * @return the environment, or {@code null} if the campaign delivered no prompt certified candidate or the history
	 *   holds no record of the delivered attempt
	 * @throws IOException if the history or a prompt file cannot be read
	 */
	private PromptCertifiedEnvironment deliveredEnvironment(Path root, Campaign campaign) throws IOException
	{
		DeliveryRequest delivery = campaign.delivery();
		if (delivery == null || delivery.label() != Outcome.PROMPT_CERTIFIED)
			return null;
		MeasurementIdentity measured = campaign.attempt(delivery.attempt()).identity();
		PromptCertificationRecord recorded = null;
		for (PromptCertificationRecord record : history(root, relativeTarget(campaign)).records())
		{
			if (record.promptCertificationIndex() != delivery.attempt() || !record.identity().equals(measured))
				continue;
			if (record.snapshot().isEmpty())
				recorded = record;
			else if (record.snapshot().get().equals(delivery.candidate().snapshot()))
			{
				recorded = record;
				break;
			}
		}
		if (recorded == null)
			return null;
		Entries files = path -> InventoryScanner.entry(root, path);
		PromptCertificationStatus status = promptCertificationStatus(new PromptCertificationHistory(List.of(recorded)),
			files,
			environment(files), certified -> certified.parameters().minimumPassRate());
		return PromptCertifiedEnvironment.of(recorded, status.latest().getFirst().applicability().unchecked());
	}

	/**
	 * Loads a campaign.
	 *
	 * @param store the store
	 * @param id the campaign's identifier
	 * @param sameHarness {@code true} to refuse a campaign that the other harness started
	 * @return the campaign
	 * @throws CommandRefusedException if the campaign does not exist or the harness check fails
	 * @throws IOException if the store cannot be read
	 */
	private Campaign require(CampaignStore store, String id, boolean sameHarness)
		throws CommandRefusedException, IOException
	{
		Optional<Campaign> campaign = store.load(id);
		if (campaign.isEmpty())
		{
			Optional<SessionCampaign> other = loadFromOtherSession(id);
			if (other.isPresent())
				throw refused(new Registry.OwnedHeader(other.get().sessionId(), other.get().campaign().header()));
			throw new CommandRefusedException("No campaign has the identifier " + id + ".");
		}
		Header header = campaign.get().header();
		if (sameHarness && header.harness() != scope.harness())
			throw refused(new Registry.OwnedHeader(scope.sessionDirectory().sessionId(), header));
		return campaign.get();
	}

	/**
	 * Opens a campaign's fork. A campaign whose optimization worktree directory is gone, as sandboxed code can leave
	 * it, gets a new worktree that holds the working candidate's files.
	 *
	 * @param root the project root
	 * @param campaign the campaign
	 * @return the fork
	 * @throws CommandRefusedException if the campaign holds no fork
	 * @throws IOException if the fork cannot be read, or its worktree cannot be recreated
	 */
	private ForkView openFork(Path root, Campaign campaign) throws CommandRefusedException, IOException
	{
		try
		{
			Path directory = campaignDirectory(campaign.header().id());
			if (scope.forks().exists(directory))
				return scope.forks().open(root, directory);
			ForkView fork = scope.forks().recreate(root, directory);
			Overlay working = new FileCandidateOverlays(directory, fork.inventory(), fork::version, scope.json(),
				scope.fileReplacer()).require(campaign.development().working().snapshot());
			fork.workspace().materialize(working);
			return fork;
		}
		catch (WorkspaceException e)
		{
			throw new CommandRefusedException("Campaign " + campaign.header().id() + " has no usable fork: " +
				e.getMessage(), e);
		}
	}

	/**
	 * Returns the evaluator protocol of a campaign, which writes each evaluator's evidence under the campaign's
	 * directory.
	 *
	 * @param campaign the campaign
	 * @return the protocol
	 * @throws IOException if the evaluator's directory cannot be created
	 */
	private EvaluatorPrompt evaluatorPrompt(Campaign campaign) throws IOException
	{
		Path evaluatorDirectory = campaignDirectory(campaign.header().id()).resolve("evaluator");
		Files.createDirectories(evaluatorDirectory);
		return new EvaluatorPrompt(scope.json(), evaluatorDirectory);
	}

	/**
	 * Builds the driver's context.
	 *
	 * @param root the project root
	 * @param campaign the campaign
	 * @param runningSlice whether the driver must open harness trial sessions
	 * @return the context
	 * @throws CommandRefusedException if the campaign holds no fork
	 * @throws IOException if the fork cannot be read
	 */
	private DriverContext context(Path root, Campaign campaign, boolean runningSlice)
		throws CommandRefusedException, IOException
	{
		Path directory = campaignDirectory(campaign.header().id());
		ForkView fork = openFork(root, campaign);
		FileInventory inventory = fork.inventory();
		CampaignStore store = scope.store();
		EditableFiles editableFiles = editableFiles(root, campaign, inventory);
		Path classifierDirectory = directory.resolve("trial-failure-classifier");
		Files.createDirectories(classifierDirectory);
		Path valuesDirectory = directory.resolve("values");
		Files.createDirectories(valuesDirectory);
		Set<Path> promptSources = promptSources(root, campaign);
		EvaluatorPrompt evaluator = evaluatorPrompt(campaign);
		TrialFailureClassifierPrompt classifier = new TrialFailureClassifierPrompt(scope.json(), classifierDirectory);
		PromptAuthorPrompt promptAuthor = new PromptAuthorPrompt(scope.json(), schema, promptSources,
			loaderFiles(campaign));
		ValuesPrompt values = new ValuesPrompt(scope.json(), schema, valuesDirectory,
			new SplittableRandom(scope.random().nextLong()));
		MeasurementIdentity known = driverEnvironment(campaign, fork);
		SessionPort owner = sessions(campaign);
		Map<Harness, SessionPort> harnesses = Map.of();
		if (runningSlice)
			harnesses = trialSessions(campaign, owner);
		return new DriverContext(scope.fileLocks(), store, owner, fork.workspace(), runInterrupts(),
			scope.clock(),
			new FileCandidateOverlays(directory, inventory, fork::version, scope.json(), scope.fileReplacer()), evaluator,
				classifier,
			new ApproachRankingPrompt(scope.json(), classifierDirectory), promptAuthor, values,
			new Delivery(store, fork.workspace(), scope.forks(), scope.json(), scope.fileReplacer(),
				editableFiles.loaderConfiguration())::deliver,
			scope.calibrator(),
			new ProcessHandleTerminator(), new LeftoverNestedSessions(scope.sessions(), scope.json()), editableFiles,
			promptSources, known, lockFile(campaign.header().id()), scope.random(),
			runSettings(), scope.json(), harnesses, scope.temporaryDirectory(), scope.evaluatorTiers(),
			bundledTiers());
	}

	/**
	 * Returns the driver's environmental conditions. A shared campaign stores each harness's inputs on its cells.
	 *
	 * @param campaign the campaign
	 * @param fork the fork's file inventory and plugin bases
	 * @return the driver environment
	 * @throws IOException if the loader inputs or the stored harness evidence cannot be read
	 */
	private MeasurementIdentity driverEnvironment(Campaign campaign, ForkView fork) throws IOException
	{
		if (campaign.header().evaluationHarnesses().equals(Set.of(campaign.header().harness())))
			return environment(fork.inventory()::entry);
		if (!campaign.isConfirmed())
			return campaignEnvironment();
		Map<Harness, HarnessMetadata> harnesses = reports(campaign);
		if (harnesses.isEmpty())
			throw new IOException("The confirmed shared campaign has no harness evidence");
		return harnessEnvironment(campaign.contract(), harnesses, harnessPlugins(campaign), fork.workspace());
	}

	/**
	 * Returns conditions that apply equally to each selected harness in the same CAT release.
	 *
	 * @return the common conditions
	 */
	private static MeasurementIdentity campaignEnvironment()
	{
		return new MeasurementIdentity(Map.of(MeasurementCondition.RUNNER_VERSION, PluginInfo.CAT_VERSION,
			MeasurementCondition.CAT_VERSION, PluginInfo.CAT_VERSION));
	}

	/**
	 * Projects proposal observations onto every configured and stress cell of the confirmed contract.
	 *
	 * @param contract the confirmed contract
	 * @param harnesses the harness observations
	 * @param pluginsByHarness the ordered frozen plugins by harness
	 * @param workspace the workspace that holds those bases
	 * @return the common conditions and the conditions assigned to each cell
	 * @throws IOException if a plugin manifest cannot be read
	 */
	private MeasurementIdentity harnessEnvironment(Contract contract, Map<Harness, HarnessMetadata> harnesses,
		Map<Harness, List<TrialPlugin>> pluginsByHarness, WorkspacePort workspace) throws IOException
	{
		Map<Harness, Map<MeasurementCondition, String>> conditions = new EnumMap<>(Harness.class);
		for (Map.Entry<Harness, HarnessMetadata> entry : harnesses.entrySet())
		{
			Harness harness = entry.getKey();
			List<TrialPlugin> plugins = pluginsByHarness.get(harness);
			Map<String, String> versions = pluginVersions(workspace, harness, plugins);
			Map<MeasurementCondition, String> local = new EnumMap<>(harnessConditions(entry.getValue()));
			local.putAll(MeasurementIdentity.ofPlugins(plugins, versions).values());
			conditions.put(harness, local);
		}
		Map<String, Map<MeasurementCondition, String>> cells = new HashMap<>();
		for (Cell cell : contract.cells())
		{
			Harness harness = cell.harness().orElseThrow();
			Map<MeasurementCondition, String> local = conditions.get(harness);
			cells.put(cell.id(), local);
			for (Cell stress : CellTier.stressCells(contract, scope.harness(), cell.id()))
				cells.put(stress.id(), local);
		}
		Map<MeasurementCondition, String> shared = new EnumMap<>(campaignEnvironment().values());
		shared.put(MeasurementCondition.EVALUATOR_HARNESS, scope.harness().commandName());
		shared.put(MeasurementCondition.EVALUATOR, String.valueOf(scope.sessions().evaluatorVersion()));
		return new MeasurementIdentity(shared, cells);
	}

	/**
	 * Returns the installed harness and staged loader conditions that are known before trials run.
	 *
	 * @param report the observation of the harness
	 * @return the conditions for that harness
	 */
	private static Map<MeasurementCondition, String> harnessConditions(HarnessMetadata report)
	{
		HarnessRuntime runtime = report.runtime();
		List<Path> unloaded = report.unloadedSettings().map(HarnessMetadata.UnloadedSettings::files).orElse(List.of());
		return Map.of(MeasurementCondition.PROVIDER, report.harness().commandName(),
			MeasurementCondition.HARNESS_VERSION, runtime.harnessVersion(),
			MeasurementCondition.SESSION_ENVIRONMENT_VERSION, String.valueOf(runtime.environmentVersion()),
			MeasurementCondition.SESSION_ENVIRONMENT_RELEASE, runtime.environmentRelease(),
			MeasurementCondition.LOADER_CONFIGURATION, report.loaderIdentity(),
			MeasurementCondition.LOADER_FILES, listLoadedFiles(report.loaderFiles(), unloaded));
	}

	/**
	 * Lists the loader files of the project that trials load, as a measurement condition records them.
	 *
	 * @param loaderFiles the loader files that the project has, relative to the project
	 * @param unloaded    the project settings files that trials do not load, relative to the project
	 * @return the files of {@code loaderFiles} that are not in {@code unloaded}, one per line, or {@code none}
	 */
	private static String listLoadedFiles(List<Path> loaderFiles, List<Path> unloaded)
	{
		StringJoiner files = new StringJoiner("\n").setEmptyValue("none");
		for (Path path : loaderFiles)
		{
			if (!unloaded.contains(path))
				files.add(PortablePaths.text(path));
		}
		return files.toString();
	}

	/**
	 * Returns the editable files of a campaign.
	 *
	 * @param root the project root
	 * @param campaign the campaign
	 * @param inventory the campaign fork's inventory
	 * @return the editable files
	 * @throws IOException if the stored proposal cannot be read
	 */
	private EditableFiles editableFiles(Path root, Campaign campaign, FileInventory inventory) throws IOException
	{
		return new EditableFiles(promptSources(root, campaign), loaderFiles(campaign), inventory);
	}

	/**
	 * Returns the paths at which the campaign can edit a file, as the proposal that the contract author is about to
	 * write will be checked against: the editable files of the campaign's target, the files that load in trials and
	 * the loader files, over the fork's inventory. The stored proposal does not hold the harnesses' evidence yet, so
	 * the loader files come from the harnesses that this derivation observed, which the proposal stores. The fork
	 * does not hold a Git-ignored derived source yet, so each file that loads in trials is evaluated as confirmation will
	 * evaluate it, at the file that it resolves to: a symbolic link on disk is followed. A link to a file outside the
	 * project stays read-only. A link to a file inside the project is editable, as is its target, unless the target
	 * is loader configuration, because confirmation makes the target of a link that is a prompt source a prompt file.
	 * A link that cannot be resolved, such as a dangling link or a link cycle, stays read-only.
	 *
	 * @param root the project root
	 * @param campaign the campaign
	 * @param inventory the campaign fork's inventory
	 * @param loaded the files that load in trials
	 * @param harnesses the evidence of each selected harness that is not the owner
	 * @return the paths relative to the project
	 */
	private Set<Path> editablePaths(Path root, Campaign campaign, FileInventory inventory, List<DerivedSource> loaded,
		Map<Harness, HarnessMetadata> harnesses)
	{
		Path realRoot;
		try
		{
			realRoot = root.toRealPath();
		}
		catch (IOException _)
		{
			realRoot = root.toAbsolutePath().normalize();
		}
		Set<Path> extra = new HashSet<>();
		Map<Path, Path> targets = new HashMap<>();
		for (Path path : derivedPaths(root, loaded))
		{
			if (EditableFiles.isExternal(path))
				continue;
			Optional<Path> resolved = resolvedOnDisk(realRoot, path);
			if (resolved.isEmpty())
				continue;
			if (resolved.get().equals(path))
				extra.add(path);
			else if (!EditableFiles.isExternal(resolved.get()))
			{
				extra.add(resolved.get());
				targets.put(path, resolved.get());
			}
		}
		Set<Path> promptSources = new HashSet<>(promptSources(root, campaign, loaded));
		promptSources.addAll(targets.values());
		EditableFiles editableFiles = new EditableFiles(promptSources, loaderFiles(harnesses), inventory);
		Set<Path> editable = new LinkedHashSet<>(editableFiles.editablePaths(inventory, extra));
		targets.forEach((path, target) ->
		{
			if (editable.contains(target))
				editable.add(path);
		});
		return editable;
	}

	/**
	 * Returns the file that a path inside the project resolves to on disk.
	 *
	 * @param realRoot the project root with its links resolved
	 * @param path the path relative to the project
	 * @return the path itself if no link lies on it, or it does not exist; otherwise the file that it resolves to,
	 *   relative to the project if the file lies inside it and absolute if outside; empty if a link on the path does
	 *   not resolve, such as a dangling link or a link cycle
	 */
	private static Optional<Path> resolvedOnDisk(Path realRoot, Path path)
	{
		Path onDisk = realRoot.resolve(path);
		boolean linked = false;
		for (Path prefix = path; prefix != null; prefix = prefix.getParent())
		{
			if (Files.isSymbolicLink(realRoot.resolve(prefix)))
			{
				linked = true;
				break;
			}
		}
		if (!linked)
			return Optional.of(path);
		try
		{
			Path real = onDisk.toRealPath();
			if (!real.startsWith(realRoot))
				return Optional.of(real);
			Path relative = realRoot.relativize(real);
			if (relative.toString().isEmpty())
				return Optional.empty();
			return Optional.of(relative);
		}
		catch (IOException _)
		{
			return Optional.empty();
		}
	}

	/**
	 * Returns the in-project prompt sources of a campaign: the target, every in-project derived source of the stored
	 * proposal and, once CAT is a recorded trial plugin, the project rules directory. External derived sources are
	 * participants but never prompt sources, so they stay read-only.
	 *
	 * @param root the project root
	 * @param campaign the campaign
	 * @return the sources, relative to the project
	 * @throws IOException if the stored proposal cannot be read
	 */
	private Set<Path> promptSources(Path root, Campaign campaign) throws IOException
	{
		// Validating the proposal would not change its derived sources, and skipping it lets stop and status work on
		// a proposal that no longer validates
		Optional<ProposalFile.Stored> stored = storedProposal(campaign);
		if (stored.isPresent())
			return promptSources(root, campaign, stored.get().derivedSources());
		return promptSources(root, campaign, List.of());
	}

	/**
	 * Returns the in-project prompt sources of a proposal: the campaign's target, every in-project derived source and,
	 * once CAT is a recorded trial plugin, the project rules directory.
	 *
	 * @param root the project root
	 * @param campaign the campaign
	 * @param derived the proposal
	 * @return the sources, relative to the project
	 */
	private Set<Path> promptSources(Path root, Campaign campaign, DerivedProposal derived)
	{
		return promptSources(root, campaign, derived.derivedSources());
	}

	/**
	 * Returns a campaign's in-project prompt sources: its target, every in-project derived source and, once CAT is a
	 * recorded trial plugin, the project rules directory.
	 *
	 * @param root     the project root
	 * @param campaign the campaign
	 * @param derived  the derived sources
	 * @return the sources, relative to the project
	 */
	private Set<Path> promptSources(Path root, Campaign campaign, List<DerivedSource> derived)
	{
		Set<Path> sources = new LinkedHashSet<>();
		sources.add(relativeTarget(campaign));
		for (Path path : derivedPaths(root, derived))
		{
			if (!EditableFiles.isExternal(path))
				sources.add(path);
		}
		return TrialSelection.promptSources(sources, sourcePlugins(campaign));
	}

	/**
	 * Returns a campaign's target relative to its project. The store reads a campaign in the project that it belongs
	 * to, so a session that works in a moved or copied project gets the target's path in that project.
	 *
	 * @param campaign the campaign
	 * @return the relative path
	 */
	private static Path relativeTarget(Campaign campaign)
	{
		Path target = campaign.header().target();
		// The store records the target as a path on a real file system, so an absolute target has a drive on Windows,
		// and a path with a root and no drive is not a target to relativize against the project root
		if (target.isAbsolute())
			return campaign.header().root().relativize(target);
		return target;
	}

	/**
	 * Returns the measurement conditions that the launcher observes before any session runs. The sessions observe
	 * the model, the reasoning configuration and the prompt sources.
	 *
	 * @param files reads the loader configuration files
	 * @return the conditions
	 * @throws IOException if a loader configuration file cannot be read
	 */
	private MeasurementIdentity environment(Entries files) throws IOException
	{
		Map<MeasurementCondition, String> values = new EnumMap<>(MeasurementCondition.class);
		values.put(MeasurementCondition.PROVIDER, scope.harness().commandName());
		values.put(MeasurementCondition.HARNESS_VERSION, scope.harnessVersion());
		values.put(MeasurementCondition.SESSION_ENVIRONMENT_VERSION,
			String.valueOf(scope.sessions().sessionEnvironmentVersion()));
		values.put(MeasurementCondition.SESSION_ENVIRONMENT_RELEASE, scope.sessions().sessionEnvironmentRelease());
		values.put(MeasurementCondition.EVALUATOR, String.valueOf(scope.sessions().evaluatorVersion()));
		values.put(MeasurementCondition.RUNNER_VERSION, PluginInfo.CAT_VERSION);
		values.put(MeasurementCondition.CAT_VERSION, PluginInfo.CAT_VERSION);
		LoaderIdentity loader = LoaderIdentity.read(scope.loaderConfiguration(), files::entry, scope.userLoaderSettings());
		values.put(MeasurementCondition.LOADER_CONFIGURATION, loader.digest());
		values.put(MeasurementCondition.LOADER_FILES,
			listLoadedFiles(loader.files(), scope.sessions().unloadedSettingsFiles()));
		return new MeasurementIdentity(values);
	}

	/**
	 * Reads the entry of a file, by its path relative to the project.
	 */
	@FunctionalInterface
	private interface Entries
	{
		/**
		 * Returns the entry of a file.
		 *
		 * @param path the file's path relative to the project
		 * @return the entry, or empty if the file does not exist
		 * @throws IOException if the file cannot be read
		 */
		Optional<FileEntry> entry(Path path) throws IOException;
	}
}
