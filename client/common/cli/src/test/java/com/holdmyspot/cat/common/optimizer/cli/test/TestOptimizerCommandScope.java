package com.holdmyspot.cat.common.optimizer.cli.test;

import java.util.function.Consumer;
import com.holdmyspot.cat.common.Waiting;
import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.ExecutableFiles;
import com.holdmyspot.cat.common.FileLocks;
import com.holdmyspot.cat.common.FileReplacer;
import com.holdmyspot.cat.common.SessionDirectory;
import com.holdmyspot.cat.common.fakes.test.GitProjects;
import com.holdmyspot.cat.common.fakes.test.Yielding;
import com.holdmyspot.cat.common.fakes.test.ManualClock;
import com.holdmyspot.cat.common.optimizer.cli.HookCheck;
import com.holdmyspot.cat.common.optimizer.campaign.Harness;
import com.holdmyspot.cat.common.optimizer.contract.AgentTier;
import com.holdmyspot.cat.common.optimizer.contract.RoleAgent;
import com.holdmyspot.cat.common.optimizer.contract.RoleAgentResolution;
import com.holdmyspot.cat.common.optimizer.contract.TierProblemType;
import com.holdmyspot.cat.common.optimizer.contract.TrialProfile;
import com.holdmyspot.cat.common.optimizer.contract.test.ContractFixtures;
import com.holdmyspot.cat.common.optimizer.inventory.Sha256;
import com.holdmyspot.cat.common.optimizer.store.BundledTierMapping;
import com.holdmyspot.cat.common.optimizer.store.ResolvedModel;
import com.holdmyspot.cat.common.optimizer.cli.HarnessVersion;
import com.holdmyspot.cat.common.optimizer.cli.OptimizerCommandScope;
import com.holdmyspot.cat.common.optimizer.cli.OwnerSandbox;
import com.holdmyspot.cat.common.optimizer.cli.AbstractOptimizerCommandScope;
import com.holdmyspot.cat.common.optimizer.cli.HarnessMetadata;
import com.holdmyspot.cat.common.fakes.test.TestJvmScope;
import com.holdmyspot.cat.common.optimizer.execution.CapCalibrator;
import com.holdmyspot.cat.common.optimizer.execution.TierJournal;
import com.holdmyspot.cat.common.optimizer.execution.TierMeasurement;
import com.holdmyspot.cat.common.optimizer.execution.TierSessions;
import com.holdmyspot.cat.common.optimizer.execution.test.FixedCalibrator;
import com.holdmyspot.cat.common.optimizer.port.HookInspection;
import com.holdmyspot.cat.common.optimizer.port.SessionPort;
import com.holdmyspot.cat.common.optimizer.port.test.FakeAssertionEvaluatorTiers;
import com.holdmyspot.cat.common.optimizer.port.test.FakeHostInterruptSignal;
import com.holdmyspot.cat.common.optimizer.port.test.FakeProfileInventory;
import com.holdmyspot.cat.common.optimizer.port.test.FakeRoleAgents;
import com.holdmyspot.cat.common.optimizer.port.test.FakeSessionPort;
import com.holdmyspot.cat.common.optimizer.proposal.SymbolicLinkProbe;
import com.holdmyspot.cat.common.runner.AuthenticationOptions;
import com.holdmyspot.cat.common.runner.HarnessSandbox;
import com.holdmyspot.cat.common.runner.RetainedTrialResponse;
import com.holdmyspot.cat.common.secrets.ExecutableFilesSecrets;
import com.holdmyspot.cat.common.test.SessionHarnesses;
import io.github.cowwoc.pouch10.core.WrappedCheckedException;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import java.util.function.LongSupplier;
import java.util.random.RandomGenerator;

/**
 * The {@link OptimizerCommandScope} of a test: fake sessions and host interrupts, forks, a fixed cap
 * calibration, a manual clock, a fake version launcher and the campaign store of a project directory that the test
 * creates.
 * <p>
 * The command runs in the host session {@link #SESSION_ID} unless the test names another one. Opening its CAT session
 * directory gets the answers of {@link GitProjects} about the project, which is a work tree that ignores the CAT
 * session directories unless the test names another kind.
 * <p>
 * The launcher reports version {@code 1.0} and counts how often it runs. The clock starts at
 * {@code 2026-10-01T00:00:00Z}, and campaign identifiers, split salts and draw seeds come from a seeded generator.
 *
 * @param <S> the type of the session port
 */
final class TestOptimizerCommandScope<S extends SessionPort> extends AbstractOptimizerCommandScope
{
	/**
	 * The ID of the host session that runs a command unless the test names another one.
	 */
	static final String SESSION_ID = "0f8e2c4a-7b1d-4e6f-9a3c-5d2b8e1f4a7c";
	private static final Instant START = Instant.parse("2026-10-01T00:00:00Z");
	/**
	 * A seed whose first salts give every test of the fixture derivation at least 2 outcome-changing combinations in each
	 * part.
	 */
	private static final long SEED = 432_969;
	private final Harness harness;
	private final String sessionId;
	private final Path directory;
	private final ManualClock clock = new ManualClock(START);
	private final RandomGenerator random = new Random(SEED);
	private final FakeHostInterruptSignal interrupts = new FakeHostInterruptSignal();
	private volatile CapCalibrator calibrator = new FixedCalibrator(FixedCalibrator.STANDARD_CAP);
	private final AtomicInteger versionReads = new AtomicInteger();
	private final GitlessForks forks;
	private final S sessions;
	private final FakeProfileInventory profiles = new FakeProfileInventory();
	private final FakeAssertionEvaluatorTiers evaluatorTiers = new FakeAssertionEvaluatorTiers();
	private final FakeRoleAgents roleAgents = new FakeRoleAgents();
	private Map<TierProblemType, AgentTier> bundledTiers;
	private Map<String, ResolvedModel> bundledModels = Map.of();
	private TierMeasurements tierMeasurements;
	private Path agentsFolder;
	private String userLoaderSettings;
	private String launchRefusal;
	String nestedQuotaRefusal;
	String buildRefusal;
	Boolean buildRefusalForNewCampaign;
	String sandboxRefusal;
	/**
	 * Why the check of the programs that a command starts refuses, or null when it accepts them.
	 */
	String programRefusal;
	Optional<List<String>> nativeUnapprovedHooks = Optional.empty();
	TrialStatusResponder retainedTrialLookup;

	/**
	 * Supplies the broker's response to a preflight status request.
	 */
	@FunctionalInterface
	interface TrialStatusResponder
	{
		/**
		 * Answers a lookup for a persisted trial.
		 *
		 * @param requestId the original launch's identifier
		 * @return the broker's status
		 * @throws IOException if the broker does not answer
		 */
		RetainedTrialResponse status(UUID requestId) throws IOException;
	}

	/**
	 * Creates what measures the tier of a problem type for the release command.
	 */
	@FunctionalInterface
	interface TierMeasurements
	{
		/**
		 * Creates the measurement.
		 *
		 * @param sessions runs one session of the measurement and waits for its result
		 * @param work     the folder that the sessions work in
		 * @param journal  remembers what the measurement finished
		 * @param limit    the most sessions of one tier that run at once
		 * @return the measurement
		 * @throws IOException if the measurement cannot be created
		 */
		TierMeasurement create(TierSessions sessions, Path work, TierJournal journal, int limit) throws IOException;
	}

	/**
	 * Does what another process does to this scope's project while a command of this scope runs.
	 */
	@FunctionalInterface
	interface OtherProcess
	{
		/**
		 * Does the other process's work.
		 *
		 * @throws IOException if the work cannot read or write a file
		 */
		void act() throws IOException;
	}
	private String worktreeRefusal;
	/**
	 * Starts the processes of the startup-hook comparison in place of real ones.
	 */
	Optional<HookCheck.Launcher> hookLauncher = Optional.empty();
	/**
	 * Times the reads of the startup hooks' output in place of the system's monotonic clock.
	 */
	Optional<LongSupplier> hookClock = Optional.empty();
	/**
	 * Selects where the startup-hook comparison reads output from in place of the production choice, as a launcher
	 * that starts fake processes needs.
	 */
	Optional<HookCheck.OutputSource> hookOutputs = Optional.empty();
	Consumer<String> backgroundNotice = _ ->
	{
	};
	String backgroundNoticeFailure;
	Waiting controlledWaiting = Yielding.waiting();
	private OtherProcess beforeCampaignLock;
	private int lockRequestsBeforeOtherProcess;

	@Override
	protected Optional<HookPairResolver> nativeHookComparison(Harness harness, Path project, String prompt)
	{
		return nativeUnapprovedHooks.map(unapproved -> (_, _, _, _) ->
			new HookInspection(List.of(), Optional.of(unapproved)));
	}

	@Override
	protected Process startHookProcess(ProcessBuilder builder, Path scratch, Optional<Path> trialHome)
		throws IOException
	{
		if (hookLauncher.isPresent())
			return hookLauncher.get().start(builder, scratch, trialHome);
		return super.startHookProcess(builder, scratch, trialHome);
	}

	@Override
	protected LongSupplier hookNanoTime()
	{
		return hookClock.orElseGet(super::hookNanoTime);
	}

	@Override
	protected HookCheck.OutputSource hookOutputSource()
	{
		return hookOutputs.orElseGet(super::hookOutputSource);
	}

	@Override
	public Waiting waiting()
	{
		return controlledWaiting;
	}

	@Override
	protected void backgroundEnded(String campaign) throws IOException
	{
		backgroundNotice.accept(campaign);
		if (backgroundNoticeFailure != null)
			throw new IOException(backgroundNoticeFailure);
	}

	/**
	 * Returns the lock service. When {@link #actBeforeCampaignLock(OtherProcess)} armed the work of another process
	 * and this request is the one with which the command takes the campaign's write lock, the other process does its
	 * work before the lock service is returned.
	 */
	@Override
	public FileLocks fileLocks()
	{
		if (beforeCampaignLock != null)
		{
			lockRequestsBeforeOtherProcess -= 1;
			if (lockRequestsBeforeOtherProcess == 0)
			{
				// Cleared before the work runs: the other process's commands request the lock service of this scope too,
				// and would otherwise start the work again
				OtherProcess work = beforeCampaignLock;
				this.beforeCampaignLock = null;
				try
				{
					work.act();
				}
				catch (IOException e)
				{
					throw WrappedCheckedException.wrap(e);
				}
			}
		}
		return super.fileLocks();
	}
	private SymbolicLinkProbe symbolicLinkProbe = () ->
	{
	};
	private volatile ExecutableFiles.ProcessLauncher processes = ProcessBuilder::start;
	private volatile GitProjects git = GitProjects.IGNORING;
	private Path home;
	/**
	 * The home folder that no test creates, which belongs to this scope alone and lies outside every project.
	 */
	private final Path absentHome = Path.of(System.getProperty("java.io.tmpdir"),
		"cat-absent-home-" + UUID.randomUUID());
	private Path peerArtifact;
	private AuthenticationOptions authentication = AuthenticationOptions.DEFAULT;
	private SessionPort peerTrials;
	private final ExecutableFiles executableFiles = ExecutableFilesSecrets.getExecutableFilesAccess().create(
		Thread::yield, Clock.systemUTC(), this::startProcess);

	/**
	 * Creates a scope whose sessions end only when the test ends them.
	 *
	 * @param harness   the harness that runs the launcher
	 * @param directory the project directory, which the test creates and deletes
	 * @return the scope
	 * @throws NullPointerException if any argument is null
	 */
	static TestOptimizerCommandScope<FakeSessionPort> of(Harness harness, Path directory)
	{
		return of(harness, SESSION_ID, directory);
	}

	/**
	 * Creates a fresh command scope backed by the forks that earlier commands used.
	 *
	 * @param harness the harness that runs the launcher
	 * @param directory the project directory, which the test creates and deletes
	 * @param forks the existing fork store
	 * @return the scope
	 * @throws NullPointerException if any argument is null
	 */
	static TestOptimizerCommandScope<FakeSessionPort> of(Harness harness, Path directory, GitlessForks forks)
	{
		return new TestOptimizerCommandScope<>(harness, SESSION_ID, directory, forks, _ -> new FakeSessionPort());
	}

	/**
	 * Creates a scope whose command runs in a named host session, and whose sessions end only when the test ends
	 * them.
	 *
	 * @param harness   the harness that runs the launcher
	 * @param sessionId the ID of the host session that runs the command
	 * @param directory the project directory, which the test creates and deletes
	 * @return the scope
	 * @throws NullPointerException if any argument is null
	 */
	static TestOptimizerCommandScope<FakeSessionPort> of(Harness harness, String sessionId, Path directory)
	{
		return new TestOptimizerCommandScope<>(harness, sessionId, directory, Set.of(), _ -> new FakeSessionPort());
	}

	/**
	 * Creates a scope.
	 *
	 * @param harness   the harness that runs the launcher
	 * @param directory the project directory, which the test creates and deletes
	 * @param tracked   the files, relative to the project, that the forks treat as tracked by Git
	 * @param sessions  creates the session port from the scope's clock
	 * @throws NullPointerException if any argument is null
	 */
	TestOptimizerCommandScope(Harness harness, Path directory, Set<Path> tracked,
		Function<ManualClock, S> sessions)
	{
		this(harness, SESSION_ID, directory, tracked, sessions);
	}

	/**
	 * Creates a scope whose command runs in a named host session.
	 *
	 * @param harness   the harness that runs the launcher
	 * @param sessionId the ID of the host session that runs the command
	 * @param directory the project directory, which the test creates and deletes
	 * @param tracked   the files, relative to the project, that the forks treat as tracked by Git
	 * @param sessions  creates the session port from the scope's clock
	 * @throws NullPointerException if any argument is null
	 */
	TestOptimizerCommandScope(Harness harness, String sessionId, Path directory, Set<Path> tracked,
		Function<ManualClock, S> sessions)
	{
		this(harness, sessionId, directory, new GitlessForks(tracked, Yielding.fileReplacer()), sessions);
	}

	/**
	 * Creates a scope with an existing fork store.
	 *
	 * @param harness the harness that runs the launcher
	 * @param sessionId the ID of the host session that runs the command
	 * @param directory the project directory, which the test creates and deletes
	 * @param forks the existing fork store
	 * @param sessions creates the session port from the scope's clock
	 * @throws NullPointerException if any argument is null
	 */
	private TestOptimizerCommandScope(Harness harness, String sessionId, Path directory, GitlessForks forks,
		Function<ManualClock, S> sessions)
	{
		super(new TestJvmScope());
		requireThat(harness, "harness").isNotNull();
		requireThat(sessionId, "sessionId").isNotNull();
		requireThat(directory, "directory").isNotNull();
		requireThat(forks, "forks").isNotNull();
		requireThat(sessions, "sessions").isNotNull();
		this.harness = harness;
		this.sessionId = sessionId;
		this.directory = directory;
		this.forks = forks;
		this.sessions = sessions.apply(clock);
		// A model name that carries a version does not move, so a campaign of a fixture does not carry the notice that
		// the tier agents bind a model alias
		TrialProfile versioned = ContractFixtures.evaluator().profile();
		for (RoleAgent role : RoleAgent.values())
		{
			if (role.defaultTier().isEmpty())
				continue;
			for (AgentTier tier : AgentTier.values())
			{
				roleAgents.define(new RoleAgentResolution(role.agentName(tier), versioned.model() + "-1",
					versioned.effort()));
			}
		}
		// The project holds the CAT session directory and the held-out results folder, so a launch that denies it keeps
		// every held-out file secret
		if (this.sessions instanceof FakeSessionPort fake)
		{
			fake.deniedReads(List.of(directory));
			fake.heldOutResultsFolder(directory.resolve("held-out-results"));
		}
	}


	@Override
	public S sessions()
	{
		ensureOpen();
		return sessions;
	}

	@Override
	protected SymbolicLinkProbe symbolicLinkProbe()
	{
		return symbolicLinkProbe;
	}

	/**
	 * Supplies the result of attempting symbolic-link creation without using the host filesystem's permission.
	 *
	 * @param symbolicLinkProbe the supplied filesystem probe
	 */
	void supplySymbolicLinkProbe(SymbolicLinkProbe symbolicLinkProbe)
	{
		this.symbolicLinkProbe = symbolicLinkProbe;
	}

	@Override
	public ExecutableFiles executableFiles()
	{
		ensureOpen();
		return executableFiles;
	}

	/**
	 * Supplies the installed artifact selected for a test peer.
	 *
	 * @param artifact the artifact selected by the fake resolver
	 */
	void usePeerArtifact(Path artifact)
	{
		peerArtifact = artifact;
	}

	/**
	 * Gives the command the source home that its command line named.
	 *
	 * @param authentication the command's choice
	 * @throws NullPointerException if {@code authentication} is null
	 */
	void authentication(AuthenticationOptions authentication)
	{
		requireThat(authentication, "authentication").isNotNull();
		this.authentication = authentication;
	}

	@Override
	protected AuthenticationOptions authentication()
	{
		return authentication;
	}

	/**
	 * Supplies a model-free trial port for the selected peer.
	 *
	 * @param sessions the peer's trial sessions
	 */
	void usePeerTrials(SessionPort sessions)
	{
		peerTrials = sessions;
	}

	@Override
	protected SessionPort peerTrialSessions(Harness peer, HarnessMetadata metadata) throws IOException
	{
		if (peerTrials == null)
			return super.peerTrialSessions(peer, metadata);
		requireThat(metadata.harness(), "harness").isEqualTo(peer);
		return peerTrials;
	}

	@Override
	protected Path peerHarnessArtifact(Harness peer) throws IOException
	{
		if (peerArtifact == null)
			return super.peerHarnessArtifact(peer);
		return peerArtifact;
	}

	/**
	 * Starts the command's executable files through a test's launcher instead of the operating system. Until a test
	 * calls this, they start as real processes.
	 *
	 * @param processes starts each configured process
	 * @throws NullPointerException if {@code processes} is null
	 */
	void launchProcesses(ExecutableFiles.ProcessLauncher processes)
	{
		requireThat(processes, "processes").isNotNull();
		this.processes = processes;
	}

	/**
	 * Starts a process through the launcher that the test chose last.
	 *
	 * @param builder the configured process
	 * @return the started process
	 * @throws IOException if the process cannot be started
	 */
	private Process startProcess(ProcessBuilder builder) throws IOException
	{
		return processes.start(builder);
	}

	/**
	 * Sets the kind of Git work tree that the project is when a command opens the session's CAT session directory and
	 * {@link GitProjects} answers whether Git ignores the CAT session directories.
	 *
	 * @param git the kind of work tree
	 * @throws NullPointerException if {@code git} is null
	 */
	void useGit(GitProjects git)
	{
		requireThat(git, "git").isNotNull();
		this.git = git;
	}

	@Override
	public FakeProfileInventory profiles()
	{
		ensureOpen();
		return profiles;
	}

	@Override
	public FakeAssertionEvaluatorTiers evaluatorTiers()
	{
		ensureOpen();
		return evaluatorTiers;
	}

	@Override
	public FakeRoleAgents roleAgents()
	{
		ensureOpen();
		return roleAgents;
	}

	@Override
	public FakeHostInterruptSignal interrupts()
	{
		ensureOpen();
		return interrupts;
	}

	@Override
	public ManualClock clock()
	{
		ensureOpen();
		return clock;
	}

	@Override
	public FileReplacer fileReplacer()
	{
		ensureOpen();
		return Yielding.fileReplacer();
	}

	@Override
	public Path directory()
	{
		ensureOpen();
		return directory;
	}

	@Override
	public Path home()
	{
		ensureOpen();
		if (home == null)
			return absentHome;
		return home;
	}

	/**
	 * Sets the tiers that the bundled tier mapping gives, instead of the default tier of each problem type's role.
	 *
	 * @param tiers the tier of each problem type that the mapping has an entry for; a problem type without one runs at
	 *   {@code high}
	 */
	void bundledTiers(Map<TierProblemType, AgentTier> tiers)
	{
		ensureOpen();
		this.bundledTiers = new EnumMap<>(TierProblemType.class);
		this.bundledTiers.putAll(tiers);
	}

	/**
	 * Sets the models that the bundled tier mapping records for its tier agents.
	 *
	 * @param models the model of each recorded tier agent, by the agent's name
	 * @throws NullPointerException if {@code models} is null
	 */
	void bundledModels(Map<String, ResolvedModel> models)
	{
		requireThat(models, "models").isNotNull();
		ensureOpen();
		this.bundledModels = Map.copyOf(models);
	}

	@Override
	protected BundledTierMapping bundledTierMapping()
	{
		ensureOpen();
		Map<TierProblemType, AgentTier> tiers = bundledTiers;
		if (tiers == null)
		{
			tiers = new EnumMap<>(TierProblemType.class);
			for (TierProblemType problemType : TierProblemType.values())
				tiers.put(problemType, problemType.role().defaultTier().orElseThrow());
		}
		Map<String, Sha256> definitions = new TreeMap<>();
		Map<RoleAgent, Sha256> prompts = new EnumMap<>(RoleAgent.class);
		for (TierProblemType problemType : tiers.keySet())
		{
			RoleAgent role = problemType.role();
			prompts.put(role, Sha256.of(role.name().getBytes(StandardCharsets.UTF_8)));
			for (AgentTier tier : AgentTier.values())
				definitions.put(role.agentName(tier), Sha256.of(role.agentName(tier).getBytes(StandardCharsets.UTF_8)));
		}
		return new BundledTierMapping(harness.commandName(), tiers, definitions, prompts, bundledModels);
	}

	/**
	 * Replaces the contract author and the probes that measure the tier of a problem type for the release command, which
	 * otherwise run live sessions through the scope's session port.
	 *
	 * @param measurements creates the measurement
	 * @throws NullPointerException if {@code measurements} is null
	 */
	void tierMeasurements(TierMeasurements measurements)
	{
		requireThat(measurements, "measurements").isNotNull();
		this.tierMeasurements = measurements;
	}

	/**
	 * Sets the folder of the agent definitions whose digests the release command records.
	 *
	 * @param agentsFolder the folder
	 * @throws NullPointerException if {@code agentsFolder} is null
	 */
	void agentsFolder(Path agentsFolder)
	{
		requireThat(agentsFolder, "agentsFolder").isNotNull();
		this.agentsFolder = agentsFolder;
	}

	@Override
	protected Path agentsFolder() throws IOException
	{
		ensureOpen();
		if (agentsFolder == null)
			return super.agentsFolder();
		return agentsFolder;
	}

	@Override
	protected TierMeasurement tierMeasurement(TierSessions sessions, Path work, TierJournal journal, int limit)
		throws IOException
	{
		ensureOpen();
		if (tierMeasurements == null)
			return super.tierMeasurement(sessions, work, journal, limit);
		return tierMeasurements.create(sessions, work, journal, limit);
	}

	/**
	 * Sets the user's home folder, which is otherwise a folder in the temporary folder that belongs to this scope alone
	 * and that no test creates, outside every project directory, because a project directory that contains the home
	 * folder is refused.
	 *
	 * @param home the home folder
	 * @throws NullPointerException if {@code home} is null
	 */
	void useHome(Path home)
	{
		requireThat(home, "home").isNotNull();
		this.home = home;
	}

	@Override
	public Path launcher()
	{
		ensureOpen();
		return directory.toAbsolutePath().resolve("bin/prompt-optimizer");
	}

	/**
	 * Returns the folder that this scope's commands pass to the runner as {@code --results}.
	 *
	 * @return the folder, which may not exist
	 * @throws IOException if the session's directory cannot be created
	 */
	Path nestedResultsFolder() throws IOException
	{
		return resultsFolder();
	}

	@Override
	protected SessionDirectory resolveSessionDirectory() throws IOException
	{
		return SessionDirectory.resolve(sessionProject(), sessionId, json(), waiting());
	}

	/**
	 * Returns the project that this fake's record of the session names: the nearest folder, at or above the working
	 * directory, that holds {@code .git}, as the project of the tests' sessions is the repository that they run in.
	 *
	 * @return the project
	 */
	private Path sessionProject()
	{
		for (Path candidate = directory; candidate != null; candidate = candidate.getParent())
			if (Files.exists(candidate.resolve(".git")))
				return candidate;
		return directory;
	}

	@Override
	protected SessionDirectory openSessionDirectory() throws IOException
	{
		return git.open(sessionProject(), sessionId, SessionHarnesses.HARNESS_A,
			directory.resolve("configuration"), clock().instant(), json());
	}

	@Override
	protected Harness harness()
	{
		ensureOpen();
		return harness;
	}

	@Override
	protected HarnessSandbox trialSandbox()
	{
		ensureOpen();
		return _ -> Optional.ofNullable(sandboxRefusal);
	}

	@Override
	protected OwnerSandbox ownerSandbox()
	{
		ensureOpen();
		return Optional::empty;
	}

	@Override
	protected Optional<String> noHarnessRefusal()
	{
		ensureOpen();
		return Optional.empty();
	}

	@Override
	protected Optional<String> nestedSessionRefusal()
	{
		ensureOpen();
		return Optional.ofNullable(nestedQuotaRefusal);
	}

	@Override
	protected Optional<String> runnerBuildRefusal(boolean startsCampaign)
	{
		ensureOpen();
		buildRefusalForNewCampaign = startsCampaign;
		return Optional.ofNullable(buildRefusal);
	}

	@Override
	protected Optional<RetainedTrialLookup> retainedTrialPreflight()
	{
		return Optional.ofNullable(retainedTrialLookup).map(lookup -> lookup::status);
	}

	@Override
	protected void validatePrograms() throws IOException
	{
		if (programRefusal != null)
			throw new IOException(programRefusal);
	}

	@Override
	protected Optional<String> launchRefusal()
	{
		ensureOpen();
		return Optional.ofNullable(launchRefusal);
	}

	@Override
	protected Optional<String> worktreeRefusal()
	{
		ensureOpen();
		return Optional.ofNullable(worktreeRefusal);
	}

	/**
	 * Makes this scope's commands find no receiver for their worktree operations.
	 *
	 * @param refusal why the operations are refused and how the user fixes it
	 * @throws NullPointerException if {@code refusal} is null
	 */
	void refuseWorktrees(String refusal)
	{
		requireThat(refusal, "refusal").isNotNull();
		this.worktreeRefusal = refusal;
	}

	/**
	 * Makes every session of this scope's host session before any session starts.
	 *
	 * @param refusal why the sessions are refused and how the user fixes it
	 * @throws NullPointerException if {@code refusal} is null
	 */
	void refuseLaunches(String refusal)
	{
		requireThat(refusal, "refusal").isNotNull();
		this.launchRefusal = refusal;
	}

	/**
	 * Lets this scope's host session start sessions again, as when the user has started the request server that the
	 * refusal named.
	 */
	void allowLaunches()
	{
		this.launchRefusal = null;
	}

	/**
	 * Makes another process act on this scope's project while the next command that changes a campaign runs: after
	 * the command read the campaign and before it holds the campaign's write lock. Such a command requests the lock
	 * service twice before it holds the lock. The first request finishes the removals that earlier commands started,
	 * and comes before the command reads the campaign; the second takes the lock. The other process therefore does
	 * its work once, at the second request for the lock service after this call.
	 *
	 * @param work what the other process does
	 * @throws NullPointerException if {@code work} is null
	 */
	void actBeforeCampaignLock(OtherProcess work)
	{
		requireThat(work, "work").isNotNull();
		this.beforeCampaignLock = work;
		this.lockRequestsBeforeOtherProcess = 2;
	}

	/**
	 * Sets how this scope's commands calibrate a prompt certification attempt's cap.
	 *
	 * @param calibrator the calibrator
	 * @throws NullPointerException if {@code calibrator} is null
	 */
	void useCalibrator(CapCalibrator calibrator)
	{
		requireThat(calibrator, "calibrator").isNotNull();
		this.calibrator = calibrator;
	}

	@Override
	protected RandomGenerator random()
	{
		ensureOpen();
		return random;
	}

	@Override
	protected HarnessVersion.Launcher harnessVersionLauncher()
	{
		ensureOpen();
		return _ ->
		{
			versionReads.incrementAndGet();
			return new HarnessVersion.Output("1.0", "");
		};
	}

	@Override
	protected List<Path> loaderConfiguration()
	{
		ensureOpen();
		return List.of(Path.of(".claude/settings.json"));
	}

	@Override
	protected Optional<String> userLoaderSettings()
	{
		ensureOpen();
		return Optional.ofNullable(userLoaderSettings);
	}

	/**
	 * Sets the user's settings that decide which prompt files the harness loads.
	 *
	 * @param userLoaderSettings the settings
	 * @throws NullPointerException if {@code userLoaderSettings} is null
	 */
	void userLoaderSettings(String userLoaderSettings)
	{
		requireThat(userLoaderSettings, "userLoaderSettings").isNotNull();
		this.userLoaderSettings = userLoaderSettings;
	}

	@Override
	protected GitlessForks forks()
	{
		ensureOpen();
		return forks;
	}

	@Override
	protected CapCalibrator calibrator()
	{
		ensureOpen();
		return calibrator;
	}

	/**
	 * Returns how often the version launcher ran.
	 *
	 * @return the count
	 */
	int versionReads()
	{
		return versionReads.get();
	}
}
