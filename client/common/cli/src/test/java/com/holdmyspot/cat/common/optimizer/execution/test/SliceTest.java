package com.holdmyspot.cat.common.optimizer.execution.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.optimizer.campaign.Campaign;
import com.holdmyspot.cat.common.optimizer.campaign.LogicalTrial;
import com.holdmyspot.cat.common.optimizer.campaign.TrialKey;
import com.holdmyspot.cat.common.optimizer.campaign.TrialState;
import com.holdmyspot.cat.common.optimizer.campaign.test.Builder;
import com.holdmyspot.cat.common.optimizer.contract.Contract;
import com.holdmyspot.cat.common.optimizer.contract.PromptTest;
import com.holdmyspot.cat.common.optimizer.contract.test.ContractFixtures;
import com.holdmyspot.cat.common.optimizer.evidence.SessionEvidence;
import com.holdmyspot.cat.common.optimizer.execution.Driver;
import com.holdmyspot.cat.common.optimizer.execution.DriverContext;
import com.holdmyspot.cat.common.optimizer.execution.SliceEvidence;
import com.holdmyspot.cat.common.optimizer.execution.SliceResult;
import com.holdmyspot.cat.common.optimizer.execution.SliceRunner;
import com.holdmyspot.cat.common.optimizer.execution.SliceSettings;
import com.holdmyspot.cat.common.optimizer.execution.Step;
import com.holdmyspot.cat.common.optimizer.execution.story.IdentifiedStory;
import com.holdmyspot.cat.common.optimizer.execution.story.StoryExpansion;
import com.holdmyspot.cat.common.optimizer.port.HookInvocation;
import com.holdmyspot.cat.common.optimizer.port.HookRegistration;
import com.holdmyspot.cat.common.optimizer.port.LoadedSources;
import com.holdmyspot.cat.common.optimizer.port.PluginBase;
import com.holdmyspot.cat.common.optimizer.port.SessionHandle;
import com.holdmyspot.cat.common.optimizer.port.SessionPort;
import com.holdmyspot.cat.common.optimizer.port.SessionRequest;
import com.holdmyspot.cat.common.optimizer.port.SessionRole;
import com.holdmyspot.cat.common.optimizer.port.test.FakeSessionPort.FakeSession;
import com.holdmyspot.cat.common.optimizer.port.test.FakeSessionPort;
import com.holdmyspot.cat.common.optimizer.report.ReportStatus;
import com.holdmyspot.cat.common.optimizer.report.Status;
import com.holdmyspot.cat.common.runner.AuthenticationEvidence;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.LockSupport;

/**
 * Covers a slice's admission cutoff, its grace period and the runner that waits between steps.
 * <p>
 * Tests that advance a driver use a contract with a 2-minute trial limit and a 3-minute slice with a 1-minute grace
 * period.
 * Until five trial durations are measured, another trial is admitted only within the first minute of the slice.
 */
public final class SliceTest
{
	/**
	 * The time limit of every test of the contract.
	 */
	private static final Duration TIME_LIMIT = Duration.ofMinutes(2);
	/**
	 * The slices' settings.
	 */
	private static final SliceSettings SETTINGS = new SliceSettings(Duration.ofMinutes(3), Duration.ofMinutes(1),
		Duration.ofSeconds(1));
	/**
	 * The slices' deadline.
	 */
	private static final Instant DEADLINE = DriverHarness.START.plus(SETTINGS.budget());
	/**
	 * The end of the slices' grace period.
	 */
	private static final Instant GRACE_END = DEADLINE.plus(SETTINGS.grace());
	/**
	 * How long a test waits for the runner's thread.
	 */
	private static final long WAIT_SECONDS = 10;

	/**
	 * Creates the test.
	 */
	public SliceTest()
	{
	}

	/**
	 * Returns the fixture contract with the same time limit on every test.
	 *
	 * @param timeLimit the time limit
	 * @return the contract
	 */
	private static Contract withTimeLimit(Duration timeLimit)
	{
		Contract contract = ContractFixtures.contract();
		List<PromptTest> tests = new ArrayList<>();
		for (PromptTest test : contract.tests())
		{
			tests.add(new PromptTest(test.id(), test.riskRank(), test.requirementIds(), test.absentTriggers(),
				test.applicability(), test.turns(), timeLimit, test.expectedBehaviour(), test.uncoveredInteractions(),
				test.variables(), test.committedTestCases(), test.testCases(), test.assertions(),
				test.regressionScenarios(), List.of()));
		}
		return new Contract(contract.requirements(), tests,
			ContractFixtures.profiles(contract.requirements(), tests), contract.evaluator(),
			contract.limitations(), contract.minimumPassRate(), contract.salt());
	}

	/**
	 * Returns a harness whose campaign develops its working candidate under {@link #SETTINGS}.
	 *
	 * @param cleanup the test's temporary directories
	 * @return the harness
	 * @throws IOException if the test directory cannot be created
	 */
	private static DriverHarness developing(TemporaryDirectories cleanup) throws IOException
	{
		return developing(cleanup, 1);
	}

	/**
	 * Returns a harness whose campaign develops its working candidate under {@link #SETTINGS}.
	 *
	 * @param cleanup the test's temporary directories
	 * @param window the number of trials that the campaign runs at once
	 * @return the harness
	 * @throws IOException if the test directory cannot be created
	 */
	private static DriverHarness developing(TemporaryDirectories cleanup, int window) throws IOException
	{
		DriverHarness harness = new DriverHarness(cleanup.add(Files.createTempDirectory("slice")),
			new Builder().confirmed(withTimeLimit(TIME_LIMIT), 1).working(1).readyBaseline().
				development("formatting", 50, 0).development("safety", 50, 0).window(window).build());
		harness.settings(SETTINGS);
		return harness;
	}

	/**
	 * Returns the number of trial sessions that started.
	 *
	 * @param harness the harness
	 * @return the number of sessions
	 */
	private static int trialSessions(DriverHarness harness)
	{
		int count = 0;
		for (FakeSession session : harness.sessions().sessions())
		{
			if (session.request().role() == SessionRole.TRIAL)
				++count;
		}
		return count;
	}

	/**
	 * Returns the keys of the persisted trials in a state.
	 *
	 * @param campaign the campaign
	 * @param state the state
	 * @return the keys, in assignment order
	 */
	private static List<TrialKey> keys(Campaign campaign, TrialState state)
	{
		return campaign.trials().stream().filter(trial -> trial.state() == state).map(LogicalTrial::key).toList();
	}

	/**
	 * Returns how far into the slice the first trial ends, and whether another trial is admitted then. Until five
	 * trial durations are measured, a trial is admitted only if its time limit ends by the slice's deadline.
	 *
	 * @return the cases
	 */
	@DataProvider
	public static Object[][] cutoff()
	{
		return new Object[][]
			{
				{Duration.ofSeconds(60), true},
				{Duration.ofSeconds(61), false}
			};
	}

	/**
	 * Verifies that, before the slice has measured how long trials take, a trial is admitted only if its time limit
	 * ends by the slice's deadline.
	 *
	 * @param elapsed how far into the slice the trial would start
	 * @param admitted whether the trial is admitted then
	 */
	@Test(dataProvider = "cutoff")
	public void timeLimitCutsOffAdmission(Duration elapsed, boolean admitted)
	{
		// Requirement: R-E9
		SliceEvidence evidence = new SliceEvidence();
		requireThat(evidence.admits(DriverHarness.START.plus(elapsed), DEADLINE, TIME_LIMIT), "admits").
			isEqualTo(admitted);
	}

	/**
	 * Verifies that once the slice has measured five trials, admission uses the 90th percentile of their durations
	 * instead of the time limit, so that short trials keep being admitted past the time limit's cutoff.
	 */
	@Test
	public void measuredDurationsExtendAdmission()
	{
		// Requirement: R-E9
		Instant late = DriverHarness.START.plusSeconds(70);
		SliceEvidence evidence = new SliceEvidence();
		for (int count = 0; count < 4; ++count)
			evidence.recordDuration(Duration.ofSeconds(10));
		requireThat(evidence.admits(late, DEADLINE, TIME_LIMIT), "admitsBeforeFifthDuration").isFalse();
		evidence.recordDuration(Duration.ofSeconds(10));
		requireThat(evidence.admits(late, DEADLINE, TIME_LIMIT), "admitsAfterFifthDuration").isTrue();
		// The 90th percentile of the measured durations ends after the deadline
		evidence.recordDuration(Duration.ofSeconds(111));
		evidence.recordDuration(Duration.ofSeconds(111));
		requireThat(evidence.admits(late, DEADLINE, TIME_LIMIT), "admitsLongDurations").isFalse();
	}

	/**
	 * Verifies that a slice that reaches the admission cutoff stops without admitting another trial and reports that
	 * the host should run again. A slice that has measured nothing stops at the cutoff when the time limit does not fit.
	 *
	 * @throws IOException if the test directory cannot be used
	 */
	@Test
	public void sliceStopsAtAdmissionCutoff() throws IOException
	{
		// Requirement: R-E9
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			DriverHarness harness = developing(cleanup);
			try (Driver driver = harness.open())
			{
				driver.step();
				requireThat(trialSessions(harness), "trialSessions").isEqualTo(1);
				harness.clock().set(DriverHarness.START.plusSeconds(61));
				harness.endSessions();
				SliceResult result = harness.runSlice(driver);
				requireThat(trialSessions(harness), "trialSessions").isEqualTo(1);
				requireThat(harness.campaign().trials(), "trials").isEmpty();
				requireThat(result.status().status(), "status").isEqualTo(new ReportStatus.Active(Status.RUNNING));
			}
		}
	}

	/**
	 * Verifies that the driver measures each trial session's duration, so that the admission cutoff uses the
	 * measured durations. Five trials that each take 70 seconds leave a sixth trial admitted at 70 seconds, though its
	 * 2-minute time limit would end after the deadline.
	 *
	 * @throws IOException if the test directory cannot be used
	 */
	@Test
	public void driverMeasuresTrialDurations() throws IOException
	{
		// Requirement: R-E9
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			DriverHarness harness = developing(cleanup, 5);
			try (Driver driver = harness.open())
			{
				driver.step();
				requireThat(trialSessions(harness), "trialSessions").isEqualTo(5);
				harness.clock().set(DriverHarness.START.plusSeconds(70));
				harness.endSessions();
				harness.settle(driver);
				requireThat(trialSessions(harness), "trialSessions").isGreaterThan(5);
			}
		}
	}

	/**
	 * Verifies that sessions that still run at the slice's deadline get the grace period to end, and that at its end
	 * they are interrupted and their trials return to the queue as the same logical trials.
	 *
	 * @throws IOException if the test directory cannot be used
	 */
	@Test
	public void graceCancelsRemainder() throws IOException
	{
		// Requirement: R-E9
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			DriverHarness harness = developing(cleanup);
			try (Driver driver = harness.open())
			{
				requireThat(driver.step(), "step").isEqualTo(new Step.Continue(DEADLINE));
				List<FakeSession> started = harness.runningTrials();
				requireThat(started, "started").isNotEmpty();
				List<TrialKey> running = keys(harness.campaign(), TrialState.RUNNING);

				harness.clock().set(DEADLINE);
				requireThat(driver.step(), "step").isEqualTo(new Step.Continue(GRACE_END));
				harness.clock().set(GRACE_END.minusSeconds(1));
				requireThat(driver.step(), "step").isEqualTo(new Step.Continue(GRACE_END));
				for (FakeSession session : started)
					requireThat(session.isInterruptRequested(), "isInterruptRequested").isFalse();

				harness.clock().set(GRACE_END);
				Step step = driver.step();
				requireThat(step, "step").isInstanceOf(Step.Stopped.class);
				for (FakeSession session : started)
					requireThat(session.isInterruptRequested(), "isInterruptRequested").isTrue();
				Campaign campaign = harness.campaign();
				requireThat(keys(campaign, TrialState.ASSIGNED), "assigned").isEqualTo(running);
				requireThat(keys(campaign, TrialState.RUNNING), "running").isEmpty();
				requireThat(((Step.Stopped) step).result().status().status(), "status").
					isEqualTo(new ReportStatus.Active(Status.RUNNING));
			}
		}
	}

	/**
	 * Verifies that completing a session wakes the runner and lets it return after the grace period ended.
	 * <p>
	 * The runner runs on its own thread. Its next timed wake is at the slice's 3-minute deadline; advancing the fixture
	 * clock does not wake that wait. Completing the session lets it return within {@value #WAIT_SECONDS} real seconds.
	 *
	 * @throws IOException if the test directory cannot be used
	 * @throws InterruptedException if the test is interrupted
	 * @throws ExecutionException if the runner fails
	 * @throws TimeoutException if the runner does not start a session or return in time
	 */
	@Test
	public void runnerWakesWhenSessionEnds()
		throws IOException, InterruptedException, ExecutionException, TimeoutException
	{
		// Requirement: R-E9
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			DriverHarness harness = developing(cleanup);
			harness.settings(new SliceSettings(SETTINGS.budget(), SETTINGS.grace(), Duration.ofHours(1)));
			DriverContext context = harness.context();
			BlockingQueue<FakeSession> started = new LinkedBlockingQueue<>();
			SessionPort sessions = new QueueingSessions(harness.sessions(), started);
			DriverContext observed = new DriverContext(context.fileLocks(), context.store(), sessions, context.workspace(),
				context.interrupts(), context.clock(), context.overlays(), context.evaluator(), context.classifier(),
					context.ranking(),
				context.promptAuthor(), context.values(), context.deliverer(), context.calibrator(),
				context.terminator(), context.leftoverSessions(), context.editableFiles(), context.promptSources(),
				context.environment(), context.lockFile(), context.random(), context.settings(), context.json(),
				context.temporaryDirectory(), context.evaluatorTiers());
			AtomicReference<Thread> worker = new AtomicReference<>();
			ThreadFactory threadFactory = task ->
			{
				Thread thread = new Thread(task);
				worker.set(thread);
				return thread;
			};
			try (ExecutorService executor = Executors.newSingleThreadExecutor(threadFactory))
			{
				Future<SliceResult> slice = executor.submit(() ->
					SliceRunner.run(observed, DriverHarness.CAMPAIGN, List.of()));
				try
				{
					FakeSession first = started.poll(WAIT_SECONDS, TimeUnit.SECONDS);
					if (first == null)
						throw new TimeoutException("The runner did not start a session");
					requireThat(first.request().role(), "role").isEqualTo(SessionRole.TRIAL);

					long observationStartedAt = System.nanoTime();
					long observationTimeoutNanos = TimeUnit.SECONDS.toNanos(WAIT_SECONDS);
					boolean waiterObserved = false;
					while (System.nanoTime() - observationStartedAt < observationTimeoutNanos)
					{
						Thread runner = worker.get();
						if (runner != null)
						{
							boolean isTimedWaiting = runner.getState() == Thread.State.TIMED_WAITING;
							if (isTimedWaiting)
							{
								boolean isAwaitingEvent = Arrays.stream(runner.getStackTrace()).anyMatch(frame ->
									frame.getClassName().equals(Driver.class.getName()) &&
									frame.getMethodName().equals("awaitEvent"));
								if (isAwaitingEvent)
								{
									waiterObserved = true;
									break;
								}
							}
						}
						LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(1));
					}
					if (!waiterObserved)
						throw new TimeoutException("The runner did not wait for a session event");

					harness.clock().set(GRACE_END);
					first.end(harness.passed());
					SliceResult result = slice.get(WAIT_SECONDS, TimeUnit.SECONDS);
					requireThat(result.status().status(), "status").isEqualTo(new ReportStatus.Active(Status.RUNNING));
					requireThat(keys(harness.campaign(), TrialState.ASSIGNED), "assigned").isNotEmpty();
					requireThat(keys(harness.campaign(), TrialState.RUNNING), "running").isEmpty();
				}
				finally
				{
					slice.cancel(true);
				}
			}
		}
	}

	/**
	 * Starts sessions through a fake port and queues each started session for the test's thread.
	 * <p>
	 * <b>Thread Safety:</b> This class is thread-safe.
	 */
	private static final class QueueingSessions implements SessionPort
	{
		private final FakeSessionPort delegate;
		private final BlockingQueue<FakeSession> started;

		/**
		 * Creates the port.
		 *
		 * @param delegate the port that starts the sessions
		 * @param started the queue that receives each started session
		 */
		QueueingSessions(FakeSessionPort delegate, BlockingQueue<FakeSession> started)
		{
			this.delegate = delegate;
			this.started = started;
		}

		@Override
		public int sessionEnvironmentVersion()
		{
			return delegate.sessionEnvironmentVersion();
		}

		@Override
		public String sessionEnvironmentRelease()
		{
			return delegate.sessionEnvironmentRelease();
		}

		@Override
		public int evaluatorVersion()
		{
			return delegate.evaluatorVersion();
		}

		@Override
		public SessionEvidence readEvidence(Path transcript)
		{
			return delegate.readEvidence(transcript);
		}

		@Override
		public StoryExpansion expandStories(List<IdentifiedStory> stories) throws IOException
		{
			return delegate.expandStories(stories);
		}

		@Override
		public String storyForm()
		{
			return delegate.storyForm();
		}

		@Override
		public boolean reportsExitStatus()
		{
			return delegate.reportsExitStatus();
		}

		@Override
		public SessionHandle start(SessionRequest request) throws IOException
		{
			FakeSession session = (FakeSession) delegate.start(request);
			started.add(session);
			return session;
		}

		@Override
		public List<Path> resultsFolders()
		{
			return delegate.resultsFolders();
		}

		@Override
		public Path heldOutResultsFolder()
		{
			return delegate.heldOutResultsFolder();
		}

		@Override
		public LoadedSources loadedSources(Path project, List<PluginBase> plugins) throws IOException
		{
			return delegate.loadedSources(project, plugins);
		}

		@Override
		public List<HookRegistration> hookRegistrations(Path project, List<PluginBase> plugins)
			throws IOException
		{
			return delegate.hookRegistrations(project, plugins);
		}

		@Override
		public List<Path> unloadedSettingsFiles()
		{
			return delegate.unloadedSettingsFiles();
		}

		@Override
		public List<String> unloadedSettings(Path project) throws IOException
		{
			return delegate.unloadedSettings(project);
		}

		@Override
		public List<HookInvocation> earlyHooks(Path project, List<PluginBase> plugins, Optional<Path> home,
			String prompt) throws IOException
		{
			return delegate.earlyHooks(project, plugins, home, prompt);
		}

		@Override
		public List<Path> installedPlugins(String name) throws IOException
		{
			return delegate.installedPlugins(name);
		}

		@Override
		public List<String> installedPluginNames() throws IOException
		{
			return delegate.installedPluginNames();
		}

		@Override
		public Optional<AuthenticationEvidence> authentication() throws IOException
		{
			return delegate.authentication();
		}

		@Override
		public List<String> unapprovedHooks(Path plugin) throws IOException
		{
			return delegate.unapprovedHooks(plugin);
		}

		@Override
		public Optional<String> findHeldOutExposure(Path project) throws IOException
		{
			return delegate.findHeldOutExposure(project);
		}
	}

	/**
	 * Verifies that the expected duration of a trial is its time limit until five trials were measured, then the
	 * 90th percentile of the measured durations.
	 */
	@Test
	public void expectedDuration()
	{
		// Requirement: R-E9
		SliceEvidence evidence = new SliceEvidence();
		for (int seconds = 1; seconds <= 4; ++seconds)
			evidence.recordDuration(Duration.ofSeconds(seconds));
		requireThat(evidence.expectedDuration(TIME_LIMIT), "expectedDuration").isEqualTo(TIME_LIMIT);

		evidence.recordDuration(Duration.ofSeconds(50));
		requireThat(evidence.expectedDuration(TIME_LIMIT), "expectedDuration").isEqualTo(Duration.ofSeconds(50));

		for (int seconds = 9; seconds >= 5; --seconds)
			evidence.recordDuration(Duration.ofSeconds(seconds));
		// Ten durations: 1..9 and 50 seconds; the 90th percentile is the ninth smallest
		requireThat(evidence.expectedDuration(TIME_LIMIT), "expectedDuration").isEqualTo(Duration.ofSeconds(9));
	}
}
