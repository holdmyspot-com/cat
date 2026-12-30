package com.holdmyspot.cat.common.optimizer.execution.test;

import com.holdmyspot.cat.common.FileLocks;
import com.holdmyspot.cat.common.fakes.test.GitProjects;
import com.holdmyspot.cat.common.fakes.test.Yielding;
import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.common.SessionDirectory;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.optimizer.campaign.Applicability;
import com.holdmyspot.cat.common.optimizer.campaign.Campaign;
import com.holdmyspot.cat.common.optimizer.campaign.Candidate;
import com.holdmyspot.cat.common.optimizer.campaign.DeliveryRequest;
import com.holdmyspot.cat.common.optimizer.campaign.Harness;
import com.holdmyspot.cat.common.optimizer.campaign.Header;
import com.holdmyspot.cat.common.optimizer.campaign.Lifecycle;
import com.holdmyspot.cat.common.optimizer.campaign.Outcome;
import com.holdmyspot.cat.common.optimizer.campaign.test.Builder;
import com.holdmyspot.cat.common.optimizer.cli.test.GitlessForks;
import com.holdmyspot.cat.common.optimizer.delivery.DeliveryResult.Conflicted;
import com.holdmyspot.cat.common.optimizer.delivery.DeliveryResult.Delivered;
import com.holdmyspot.cat.common.optimizer.delivery.DeliveryResult;
import com.holdmyspot.cat.common.optimizer.execution.Cleanup;
import com.holdmyspot.cat.common.optimizer.execution.StuckSlots;
import com.holdmyspot.cat.common.optimizer.campaign.Purpose;
import com.holdmyspot.cat.common.optimizer.campaign.TrialKey;
import com.holdmyspot.cat.common.optimizer.inventory.Sha256;
import com.holdmyspot.cat.common.optimizer.port.SessionPort;
import com.holdmyspot.cat.common.optimizer.store.FileCampaignStore;
import com.holdmyspot.cat.common.optimizer.store.TrialRecovery;
import com.holdmyspot.cat.common.runner.RetainedTrialRequest;
import com.holdmyspot.cat.common.runner.RetainedTrialResponse;
import com.holdmyspot.cat.common.runner.RetainedTrialResponse.Identity;
import com.holdmyspot.cat.common.optimizer.workspace.ForkTree;
import com.holdmyspot.cat.common.optimizer.workspace.Forks;
import com.holdmyspot.cat.common.test.SessionHarnesses;

import java.io.IOException;
import java.nio.file.AccessDeniedException;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.stream.Stream;

import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import tools.jackson.databind.json.JsonMapper;

/**
 * Tests {@link Cleanup} against a test-owned base worktree whose campaigns hold optimization worktrees, and the two
 * results folders of the CAT session directory that holds the campaigns. The campaigns are removed through {@link
 * GitlessForks}, which supplies what Git would answer, since {@code ForkTest} covers removing a Git worktree.
 * <p>
 * Every test stores two campaigns in the base: the campaign under test and another campaign. Each results folder holds
 * a nested session of each campaign, identified by a project path below that campaign's directory, and a nested session
 * whose manifest is malformed.
 */
public final class CleanupTest
{
	private static final JsonMapper JSON = JsonMapper.builder().build();
	private static final String CAMPAIGN = "campaign-1";
	private static final String OTHER = "campaign-2";
	private static final String SESSION_ID = "6b1f7c1e-5d0a-4c55-9a8e-2f6c0f1d2e3a";

	private static final Candidate CANDIDATE = new Candidate(2, Builder.snapshot("candidate-2"));
	private static final Consumer<Cleanup.Step> NO_HOOK = _ ->
	{
	};

	/**
	 * Creates the test.
	 */
	public CleanupTest()
	{
	}

	/**
	 * After a prompt certified delivery's final verification, cleanup removes the campaign's optimization worktree, its
	 * runs in both results folders and its campaign directory, and keeps the other campaign's files and the
	 * unattributable run.
	 *
	 * @throws IOException if the fixture or cleanup fails
	 */
	@Test
	public void certifiedDeliveryRemovesEverything() throws IOException
	{
		// Requirement: R-W9
		// Requirement: R-I13
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = Fixture.create(cleanup);
			Campaign campaign = fixture.store(certified(new DeliveryRequest(CANDIDATE, 1, Outcome.PROMPT_CERTIFIED)));

			Cleanup.Removal removal = fixture.cleanup(NO_HOOK).end(campaign,
				delivered(Outcome.PROMPT_CERTIFIED));

			requireThat(removal, "removal").isEqualTo(new Cleanup.Removal.Removed());
			fixture.requireRemoved();
		}
	}

	/**
	 * Returns the names of the harness folders that a results folder can hold as a link.
	 *
	 * @return the harnesses' command names
	 */
	@DataProvider
	public static Object[][] linkedHarnessFolders()
	{
		return new Object[][]{{"claude"}, {"codex"}};
	}

	/**
	 * Verifies that removing a campaign deletes its runs below a harness folder that is a link, keeps the other
	 * campaign's runs there, and follows no link that is not named after a harness.
	 *
	 * @param harness the name of the harness folder that is a link
	 * @throws IOException if the fixture or cleanup fails
	 */
	@Test(dataProvider = "linkedHarnessFolders")
	public void removesRunsBelowLinkedHarnessFolder(String harness) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = Fixture.create(cleanup);
			Campaign campaign = fixture.store(certified(new DeliveryRequest(CANDIDATE, 1, Outcome.PROMPT_CERTIFIED)));
			Path results = fixture.resultsFolders().getFirst();
			Path outside = cleanup.add(Files.createTempDirectory("cat-cleanup-stored-")).toRealPath();
			Path stored = Files.move(results.resolve("claude"), outside.resolve("sessions"));
			Files.createSymbolicLink(results.resolve(harness), stored);
			// A copy of the campaign's run that only a link under another name leads to
			Path unrelated = Files.createDirectory(outside.resolve("unrelated"));
			Path manifest = Path.of("session-" + CAMPAIGN, "control", "session.json");
			Files.createDirectories(unrelated.resolve(manifest).getParent());
			Files.copy(stored.resolve(manifest), unrelated.resolve(manifest));
			Files.createSymbolicLink(results.resolve("latest"), unrelated);

			fixture.cleanup(NO_HOOK).end(campaign, delivered(Outcome.PROMPT_CERTIFIED));

			requireThat(Files.notExists(stored.resolve("session-" + CAMPAIGN)), "sessionIsAbsent").isTrue();
			requireThat(stored.resolve("session-" + OTHER), "otherSession").isDirectory();
			requireThat(unrelated.resolve(manifest), "unrelatedManifest").isRegularFile();
		}
	}

	/**
	 * Verifies that removing a campaign deletes its runs below a results folder that is a link, such as a held-out
	 * results folder that keeps its runs elsewhere.
	 *
	 * @throws IOException if the fixture or cleanup fails
	 */
	@Test
	public void removesRunsBelowLinkedResultsFolder() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = Fixture.create(cleanup);
			Campaign campaign = fixture.store(certified(new DeliveryRequest(CANDIDATE, 1, Outcome.PROMPT_CERTIFIED)));
			Path heldOut = fixture.resultsFolders().getLast();
			Path outside = cleanup.add(Files.createTempDirectory("cat-cleanup-stored-")).toRealPath();
			Path stored = Files.move(heldOut, outside.resolve("held_out"));
			Files.createSymbolicLink(heldOut, stored);

			fixture.cleanup(NO_HOOK).end(campaign, delivered(Outcome.PROMPT_CERTIFIED));

			requireThat(Files.notExists(stored.resolve("claude/session-" + CAMPAIGN)), "sessionIsAbsent").isTrue();
			requireThat(stored.resolve("claude/session-" + OTHER), "otherSession").isDirectory();
		}
	}

	/**
	 * A removable campaign discards each retained trial before its first destructive cleanup step.
	 *
	 * @throws IOException if cleanup fails
	 */
	@Test
	public void discardsTrialsBeforeCleanup() throws IOException
	{
		// Requirement: R-I12
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = Fixture.create(cleanup);
			Campaign campaign = fixture.store(certified(new DeliveryRequest(CANDIDATE, 1, Outcome.PROMPT_CERTIFIED)));
			UUID requestId = UUID.randomUUID();
			UUID pilotRequestId = UUID.randomUUID();
			UUID generation = UUID.randomUUID();
			TrialKey key = new TrialKey(Purpose.DEVELOPMENT, 1, Sha256.of("snapshot".getBytes(UTF_8)), "test", 1);
			new FileCampaignStore(fixture.campaigns, JSON, Yielding.fileReplacer()).writeTrialRecovery(CAMPAIGN,
				new TrialRecovery(key, 1, requestId, 0, Map.of(), false));
			List<String> events = new ArrayList<>();
			SessionPort sessions = (SessionPort) java.lang.reflect.Proxy.newProxyInstance(SessionPort.class.getClassLoader(),
				new Class<?>[] {SessionPort.class}, (proxy, method, args) ->
				{
					if (method.getName().equals("recoversTrials"))
						return true;
					if (method.getName().equals("retainedTrial"))
					{
						RetainedTrialRequest request = (RetainedTrialRequest) args[0];
						events.add(request.operation().name() + ":" + request.requestId());
						// The original launch may stop between writing its binding and issuing its startup permit.
						Optional<Identity> observedIdentity = Optional.of(new Identity(generation, Optional.empty())).
							filter(_ -> request.requestId().equals(pilotRequestId));
						if (request.operation() == RetainedTrialRequest.Operation.STATUS)
							return new RetainedTrialResponse(request.requestId(), RetainedTrialResponse.Status.UNSAFE,
								observedIdentity, OptionalInt.empty());
						requireThat(request.identity(), "discardIdentity").isEqualTo(observedIdentity);
						return new RetainedTrialResponse(request.requestId(), RetainedTrialResponse.Status.DISCARDED,
							Optional.empty(), OptionalInt.empty());
					}
					throw new UnsupportedOperationException(method.getName());
				});
			Cleanup guarded = fixture.cleanup(step -> events.add("STEP:" + step), sessions, _ -> List.of(pilotRequestId));

			Cleanup.Removal removal = guarded.end(campaign, delivered(Outcome.PROMPT_CERTIFIED));

			requireThat(removal, "removal").isEqualTo(new Cleanup.Removal.Removed());
			requireThat(events.stream().limit(4).toList(), "retainedTrialOperations").isEqualTo(List.of("STATUS:" + requestId,
				"DISCARD:" + requestId, "STATUS:" + pilotRequestId, "DISCARD:" + pilotRequestId));
			requireThat(events.indexOf("STEP:WORKTREE") > 3, "requestsResolvedBeforeDestruction").isTrue();
			fixture.requireRemoved();
		}
	}

	/**
	 * A retained trial whose slot is stuck does not block the removal. The slot stays for the user, and the removal
	 * names it even though the campaign's files are deleted.
	 *
	 * @throws IOException if cleanup fails
	 */
	@Test
	public void stuckSlotDoesNotBlockCleanup() throws IOException
	{
		// Requirement: R-I12
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = Fixture.create(cleanup);
			Campaign campaign = fixture.store(certified(new DeliveryRequest(CANDIDATE, 1, Outcome.PROMPT_CERTIFIED)));
			UUID requestId = storeRecovery(fixture);
			Path slot = Files.createDirectories(cleanup.add(Files.createTempDirectory("stuck-")).resolve("d1"));
			List<String> events = new ArrayList<>();

			Cleanup.Removal removal = fixture.cleanup(NO_HOOK, stuckSessions(requestId, slot, events), _ -> List.of()).
				end(campaign, delivered(Outcome.PROMPT_CERTIFIED));

			requireThat(removal, "removal").isEqualTo(new Cleanup.Removal.Removed(List.of(slot.toAbsolutePath())));
			requireThat(events, "operations").isEqualTo(List.of("STATUS"));
			requireThat(Files.isDirectory(slot), "slotLeftForTheUser").isTrue();
			fixture.requireRemoved();
		}
	}

	/**
	 * A removal that an earlier command did not finish names the stuck slot that it finds when a later command resumes
	 * it.
	 *
	 * @throws IOException if cleanup fails
	 */
	@Test
	public void resumedRemovalNamesStuckSlot() throws IOException
	{
		// Requirement: R-I12
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = Fixture.create(cleanup);
			Campaign campaign = fixture.store(certified(new DeliveryRequest(CANDIDATE, 1, Outcome.PROMPT_CERTIFIED)));
			UUID requestId = storeRecovery(fixture);
			Path slot = Files.createDirectories(cleanup.add(Files.createTempDirectory("stuck-")).resolve("d1"));
			SessionPort sessions = stuckSessions(requestId, slot, new ArrayList<>());
			Consumer<Cleanup.Step> crashing = step ->
			{
				if (step == Cleanup.Step.WORKTREE)
					throw new SimulatedCrash(step);
			};
			boolean crashed = false;
			try
			{
				fixture.cleanup(crashing, sessions, _ -> List.of()).end(campaign, delivered(Outcome.PROMPT_CERTIFIED));
			}
			catch (SimulatedCrash _)
			{
				crashed = true;
			}
			requireThat(crashed, "crashed").isTrue();

			List<String> warnings = fixture.cleanup(NO_HOOK, sessions, _ -> List.of()).resume();

			requireThat(warnings, "warnings").isEqualTo(List.of(StuckSlots.notice(slot.toAbsolutePath())));
			requireThat(warnings.getFirst(), "warning").contains(slot.toString()).contains("by hand");
			requireThat(Files.isDirectory(slot), "slotLeftForTheUser").isTrue();
			fixture.requireRemoved();
		}
	}

	/**
	 * Stores the recovery of a trial in the fixture's campaign.
	 *
	 * @param fixture the fixture
	 * @return the recovery's request identifier
	 * @throws IOException if the recovery cannot be stored
	 */
	private static UUID storeRecovery(Fixture fixture) throws IOException
	{
		UUID requestId = UUID.randomUUID();
		TrialKey key = new TrialKey(Purpose.DEVELOPMENT, 1, Sha256.of("snapshot".getBytes(UTF_8)), "test", 1);
		new FileCampaignStore(fixture.campaigns, JSON, Yielding.fileReplacer()).writeTrialRecovery(CAMPAIGN,
			new TrialRecovery(key, 1, requestId, 0, Map.of(), false));
		return requestId;
	}

	/**
	 * Returns a session port whose retained trial is in a stuck slot.
	 *
	 * @param requestId the retained trial's request identifier
	 * @param slot the stuck slot
	 * @param events receives the name of each retained-trial operation that it is asked for
	 * @return the session port
	 */
	private static SessionPort stuckSessions(UUID requestId, Path slot, List<String> events)
	{
		return (SessionPort) java.lang.reflect.Proxy.newProxyInstance(SessionPort.class.getClassLoader(),
			new Class<?>[] {SessionPort.class}, (proxy, method, args) ->
			{
				if (method.getName().equals("recoversTrials"))
					return true;
				if (method.getName().equals("retainedTrial"))
				{
					RetainedTrialRequest request = (RetainedTrialRequest) args[0];
					events.add(request.operation().name());
					return new RetainedTrialResponse(requestId, RetainedTrialResponse.Status.STUCK, Optional.empty(),
						OptionalInt.empty(), Optional.of(slot.toAbsolutePath()));
				}
				throw new UnsupportedOperationException(method.getName());
			});
	}

	/**
	 * A busy retained request defers cleanup without removing files, and the recorded removal retries later.
	 *
	 * @throws IOException if cleanup fails
	 */
	@Test
	public void busyTrialDefersCleanupThenRetries() throws IOException
	{
		// Requirement: R-I12
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = Fixture.create(cleanup);
			Campaign campaign = fixture.store(certified(new DeliveryRequest(CANDIDATE, 1, Outcome.PROMPT_CERTIFIED)));
			UUID requestId = UUID.randomUUID();
			TrialKey key = new TrialKey(Purpose.DEVELOPMENT, 1, Sha256.of("snapshot".getBytes(UTF_8)), "test", 1);
			new FileCampaignStore(fixture.campaigns, JSON, Yielding.fileReplacer()).writeTrialRecovery(CAMPAIGN,
				new TrialRecovery(key, 1, requestId, 0, Map.of(), false));
			java.util.concurrent.atomic.AtomicInteger attempts = new java.util.concurrent.atomic.AtomicInteger();
			SessionPort sessions = (SessionPort) java.lang.reflect.Proxy.newProxyInstance(SessionPort.class.getClassLoader(),
				new Class<?>[] {SessionPort.class}, (proxy, method, args) ->
				{
					if (method.getName().equals("recoversTrials"))
						return true;
					if (method.getName().equals("retainedTrial"))
					{
						RetainedTrialRequest request = (RetainedTrialRequest) args[0];
						requireThat(request.operation(), "operation").isEqualTo(RetainedTrialRequest.Operation.STATUS);
						RetainedTrialResponse.Status status;
						if (attempts.getAndIncrement() == 0)
							status = RetainedTrialResponse.Status.BUSY;
						else
							status = RetainedTrialResponse.Status.ABSENT;
						return new RetainedTrialResponse(requestId, status, Optional.empty(), OptionalInt.empty());
					}
					throw new UnsupportedOperationException(method.getName());
				});
			Cleanup guarded = fixture.cleanup(NO_HOOK, sessions, _ -> List.of());

			Cleanup.Removal removal = guarded.end(campaign, delivered(Outcome.PROMPT_CERTIFIED));

			requireThat(removal instanceof Cleanup.Removal.Failed, "removalFailedWhileBusy").isTrue();
			requireThat(Files.exists(fixture.directory(CAMPAIGN)), "campaignRetainedWhileBusy").isTrue();
			requireThat(guarded.resume(), "retryWarnings").isEmpty();
			requireThat(attempts.get(), "statusAttempts").isEqualTo(2);
			fixture.requireRemoved();
		}
	}

	/**
	 * When the user retains the incumbent, cleanup removes every file of the campaign once the incumbent's prompt tests
	 * are delivered, as after a prompt certified delivery.
	 *
	 * @throws IOException if the fixture or cleanup fails
	 */
	@Test
	public void retainedIncumbentRemovesEverything() throws IOException
	{
		// Requirement: R-W9
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = Fixture.create(cleanup);
			Campaign campaign = fixture.store(certified(null));

			Cleanup.Removal removal = fixture.cleanup(NO_HOOK).end(campaign, delivered(null));

			requireThat(removal, "removal").isEqualTo(new Cleanup.Removal.Removed());
			fixture.requireRemoved();
		}
	}

	/**
	 * Every other ending keeps the campaign's files: a prompt-uncertified delivery, an accepted prompt-uncertified
	 * candidate, a cancelled campaign, a prompt certified delivery that stopped on a conflict, a prompt certified
	 * campaign whose delivery has not run, and a retained incumbent whose prompt tests are not delivered yet. The endings
	 * share one fixture, because an ending that keeps every file leaves the fixture as it found it; each ending replaces
	 * the campaign's snapshot.
	 *
	 * @throws IOException if the fixture or cleanup fails
	 */
	@Test
	public void otherEndingsKeepFiles() throws IOException
	{
		// Requirement: R-W9
		DeliveryRequest certifiedRequest = new DeliveryRequest(CANDIDATE, 1, Outcome.PROMPT_CERTIFIED);
		List<Ending> endings = List.of(
			new Ending("improved", new Builder().lifecycle(Lifecycle.FINISHED).outcome(Outcome.IMPROVED_PROMPT_NOT_CERTIFIED).
				delivery(new DeliveryRequest(CANDIDATE, 1, Outcome.IMPROVED_PROMPT_NOT_CERTIFIED)),
				delivered(Outcome.IMPROVED_PROMPT_NOT_CERTIFIED)),
			new Ending("accepted", new Builder().lifecycle(Lifecycle.FINISHED).outcome(Outcome.PROMPT_NOT_CERTIFIED).
				delivery(new DeliveryRequest(CANDIDATE, 0, Outcome.PROMPT_NOT_CERTIFIED)),
				delivered(Outcome.PROMPT_NOT_CERTIFIED)),
			new Ending("cancelled", new Builder().lifecycle(Lifecycle.CANCELLED), null),
			new Ending("conflicted", certified(certifiedRequest), new Conflicted(List.of())),
			new Ending("undelivered", certified(certifiedRequest), null),
			new Ending("retained, undelivered", certified(null), null));
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = Fixture.create(cleanup);
			fixture.store(endings.getFirst().campaign());
			for (Ending ending : endings)
			{
				Campaign campaign = fixture.snapshot(ending.campaign());

				Cleanup.Removal removal = fixture.cleanup(NO_HOOK).end(campaign, ending.delivery());

				requireThat(removal, "removal").withContext(ending.name(), "ending").
					isEqualTo(new Cleanup.Removal.Kept());
				fixture.requireKept(ending.name());
			}
		}
	}

	/**
	 * A fault before any removal step leaves the removal recorded, and the next command's {@link Cleanup#resume()}
	 * completes it without touching the other campaign. Resuming again changes nothing. The steps share one fixture,
	 * whose campaign is stored again for each step after the previous step's removal. A fault after the worktree step
	 * finds the optimization worktree removed, so only the fault before that step needs a campaign that has one.
	 *
	 * @throws IOException if the fixture or cleanup fails
	 */
	@Test
	public void nextCommandCompletesInterruptedStep() throws IOException
	{
		// Requirement: R-W9
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = Fixture.create(cleanup);
			for (Cleanup.Step failing : Cleanup.Step.values())
			{
				Campaign campaign = fixture.store(certified(new DeliveryRequest(CANDIDATE, 1, Outcome.PROMPT_CERTIFIED)),
					failing == Cleanup.Step.WORKTREE);
				Consumer<Cleanup.Step> crashing = step ->
				{
					if (step == failing)
						throw new SimulatedCrash(step);
				};
				boolean crashed = false;
				try
				{
					fixture.cleanup(crashing).end(campaign, delivered(Outcome.PROMPT_CERTIFIED));
				}
				catch (SimulatedCrash _)
				{
					crashed = true;
				}
				requireThat(crashed, "crashed").withContext(failing, "failing").isTrue();
				requireThat(Files.isDirectory(fixture.directory(CAMPAIGN)), "directoryAfterCrash").
					withContext(failing, "failing").isTrue();

				// The next command runs in a new process
				fixture.cleanup(NO_HOOK).resume();

				fixture.requireRemoved();
			}
			// Every step ends in the same state, which another resume leaves unchanged
			fixture.cleanup(NO_HOOK).resume();
			fixture.requireRemoved();
		}
	}

	/**
	 * A removal step that fails returns a warning that names the path and the cause instead of failing, and keeps the
	 * removal recorded, so each later command retries it and warns again until a retry succeeds.
	 *
	 * @throws IOException if the fixture or cleanup fails
	 */
	@Test
	public void failingRemovalWarnsAndIsRetried() throws IOException
	{
		// Requirement: R-W9
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = Fixture.create(cleanup);
			Campaign campaign = fixture.store(certified(new DeliveryRequest(CANDIDATE, 1, Outcome.PROMPT_CERTIFIED)));
			// Git refuses the removal in a base whose ".git" is not a Git file, and the optimization worktree stays
			String gitFailure = "Git command failed: git worktree remove: fatal: not a git repository: .git";
			fixture.forks().failRemovalWith(new IOException(gitFailure));

			Cleanup.Removal removal = fixture.cleanup(NO_HOOK).end(campaign, delivered(Outcome.PROMPT_CERTIFIED));

			requireThat(removal, "removal").isInstanceOf(Cleanup.Removal.Failed.class);
			String warning = ((Cleanup.Removal.Failed) removal).warning();
			requireThat(warning, "warning").startsWith("Could not remove the files of campaign " + CAMPAIGN + ": ").
				contains(fixture.directory(CAMPAIGN).toString()).contains(gitFailure).
				endsWith(". The next command retries the removal.");
			requireThat(FileCampaignStore.removals(fixture.campaigns()), "removals").isEqualTo(List.of(CAMPAIGN));
			requireThat(fixture.cleanup(NO_HOOK).resume(), "retryWarnings").isEqualTo(List.of(warning));
			requireThat(FileCampaignStore.removals(fixture.campaigns()), "removalsAfterRetry").
				isEqualTo(List.of(CAMPAIGN));

			fixture.forks().stopFailingRemoval();
			requireThat(fixture.cleanup(NO_HOOK).resume(), "warnings").isEmpty();
			fixture.requireRemoved();
		}
	}

	/**
	 * A failure of a removal step is worded with the file it names and the system's reason when it is a file system
	 * failure, and otherwise with the fallback path and the failure's message; a class name stands in for what the
	 * failure lacks.
	 */
	@Test
	public void failureNamesFileAndReason()
	{
		Path fallback = Path.of("campaigns/campaign-1");

		requireThat(Cleanup.describe(fallback, new AccessDeniedException("worktree/CLAUDE.md", null,
			"Permission denied")), "denied").isEqualTo("worktree/CLAUDE.md: Permission denied");
		requireThat(Cleanup.describe(fallback, new AccessDeniedException("worktree/CLAUDE.md")), "noReason").
			isEqualTo("worktree/CLAUDE.md: AccessDeniedException");
		requireThat(Cleanup.describe(fallback, new FileSystemException(null, null, "Read-only file system")),
			"noFile").isEqualTo(fallback + ": Read-only file system");
		requireThat(Cleanup.describe(fallback, new IOException("Git command failed")), "other").
			isEqualTo(fallback + ": Git command failed");
		requireThat(Cleanup.describe(fallback, new IOException()), "noMessage").
			isEqualTo(fallback + ": IOException");
	}

	/**
	 * When the removal cannot be recorded, ending the campaign returns a warning that names the path and the cause
	 * and says that the files stay, instead of failing, and removes nothing.
	 *
	 * @throws IOException if the fixture or cleanup fails
	 */
	@Test
	public void unrecordedRemovalWarns() throws IOException
	{
		// Requirement: R-W9
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = Fixture.create(cleanup);
			Campaign campaign = fixture.store(certified(new DeliveryRequest(CANDIDATE, 1, Outcome.PROMPT_CERTIFIED)));
			// A directory where the record's temporary file belongs cannot be opened for writing
			Path blocker = Files.createDirectory(fixture.directory(CAMPAIGN).resolve("removal.tmp"));
			Files.writeString(blocker.resolve("child"), "x", UTF_8);

			Cleanup.Removal removal = fixture.cleanup(NO_HOOK).end(campaign,
				delivered(Outcome.PROMPT_CERTIFIED));

			requireThat(removal, "removal").isInstanceOf(Cleanup.Removal.Failed.class);
			String warning = ((Cleanup.Removal.Failed) removal).warning();
			requireThat(warning, "warning").startsWith("Could not record the removal of the files of campaign " +
				CAMPAIGN + ": " + blocker + ": ").endsWith(". The files stay in .cat/sessions/.");
			requireThat(FileCampaignStore.removals(fixture.campaigns()), "removals").isEmpty();
			Files.delete(blocker.resolve("child"));
			Files.delete(blocker);
			fixture.requireKept("unrecorded");
		}
	}

	/**
	 * Resuming when no removal was recorded changes nothing.
	 *
	 * @throws IOException if the fixture or cleanup fails
	 */
	@Test
	public void resumeWithoutRemovalKeepsFiles() throws IOException
	{
		// Requirement: R-W9
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = Fixture.create(cleanup);
			fixture.store(certified(new DeliveryRequest(CANDIDATE, 1, Outcome.PROMPT_CERTIFIED)));

			requireThat(fixture.cleanup(NO_HOOK).resume(), "warnings").isEmpty();

			fixture.requireKept("resume");
		}
	}

	/**
	 * Returns the builder of a finished campaign whose outcome is {@code prompt certified}.
	 *
	 * @param request the delivery request, or {@code null} if the user retained the incumbent
	 * @return the builder
	 */
	private static Builder certified(DeliveryRequest request)
	{
		return new Builder().lifecycle(Lifecycle.FINISHED).outcome(Outcome.PROMPT_CERTIFIED).delivery(request);
	}

	/**
	 * Returns a delivery that passed its final verification.
	 *
	 * @param label the label of the delivered candidate, or {@code null} if the user retained the incumbent
	 * @return the result
	 */
	private static DeliveryResult delivered(Outcome label)
	{
		return new Delivered(label, new Applicability(Applicability.Status.CURRENT, false, List.of()), List.of(),
			List.of(), List.of(), "");
	}

	/**
	 * One way that a campaign ends without removing its files.
	 *
	 * @param name the ending's name
	 * @param campaign the builder of the ended campaign
	 * @param delivery the result of the delivery that the last command ran, or null if it ran none
	 */
	private record Ending(String name, Builder campaign, DeliveryResult delivery)
	{
	}

	/**
	 * A base worktree with a CAT session directory that holds two campaigns and two results folders.
	 *
	 * @param fileLocks the process-owned lock coordinator
	 * @param base the base worktree
	 * @param campaigns the session's directory that holds the campaigns
	 * @param resultsFolders the session's results folder and held-out results folder
	 * @param forks the campaigns' optimization worktrees
	 */
	private record Fixture(FileLocks fileLocks, Path base, Path campaigns, List<Path> resultsFolders, GitlessForks forks)
	{
		/**
		 * Creates the base worktree, the other campaign with its worktree and runs, and the results folders.
		 *
		 * @param cleanup the scope that deletes the fixture
		 * @return the fixture
		 * @throws IOException if the fixture cannot be created
		 */
		static Fixture create(TemporaryDirectories cleanup) throws IOException
		{
			// The optimizer resolves the base worktree to its real path, so the fixture does too; the temporary folder can
			// be a symbolic link, as on macOS
			Path root = cleanup.add(Files.createTempDirectory("cat-cleanup-")).toRealPath();
			Path base = Files.createDirectory(root.resolve("base"));
			Files.writeString(base.resolve("CLAUDE.md"), "prompt v1\n", UTF_8);
			SessionDirectory session = GitProjects.openSession(base, SESSION_ID, SessionHarnesses.HARNESS_A,
				root.resolve("configuration"), Instant.parse("2026-10-16T12:00:00Z"), JSON);
			Path sessionRuns = Files.createDirectories(session.resultsFolder("claude"));
			Fixture fixture = new Fixture(new FileLocks(), base, session.campaigns(), List.of(sessionRuns,
				Files.createDirectories(sessionRuns.resolveSibling("claude-held_out"))),
				new GitlessForks(Set.of(Path.of("CLAUDE.md")), Yielding.fileReplacer()));
			fixture.store(new Builder().header(fixture.header(OTHER, Lifecycle.ACTIVE)));
			for (Path resultsFolder : fixture.resultsFolders())
			{
				Path malformed = Files.createDirectories(resultsFolder.resolve("claude/session-malformed"));
				Files.createDirectories(malformed.resolve("control"));
				Files.writeString(malformed.resolve("control/session.json"), "{ not json", UTF_8);
			}
			return fixture;
		}

		/**
		 * Returns the header of a campaign of the base worktree.
		 *
		 * @param id the campaign's identifier
		 * @param lifecycle the campaign's lifecycle
		 * @return the header
		 */
		Header header(String id, Lifecycle lifecycle)
		{
			return new Header(id, base, base.resolve("CLAUDE.md"), Harness.CLAUDE, lifecycle);
		}

		/**
		 * Stores a campaign, forks the base for it, and adds one of its runs to each results folder.
		 *
		 * @param builder the campaign's builder, whose identifier becomes {@link #CAMPAIGN} unless it is {@link #OTHER}
		 * @return the stored campaign
		 * @throws IOException if the campaign cannot be stored
		 */
		Campaign store(Builder builder) throws IOException
		{
			return store(builder, true);
		}

		/**
		 * Stores a campaign and adds one of its runs to each results folder.
		 *
		 * @param builder the campaign's builder, whose identifier becomes {@link #CAMPAIGN} unless it is {@link #OTHER}
		 * @param forked {@code true} to fork the base for the campaign, or {@code false} for a campaign whose
		 *               optimization worktree a removal already deleted
		 * @return the stored campaign
		 * @throws IOException if the campaign cannot be stored
		 */
		Campaign store(Builder builder, boolean forked) throws IOException
		{
			Campaign built = snapshot(builder);
			String id = built.header().id();
			Path directory = directory(id);
			if (forked)
			{
				ForkTree.record(base, directory, Set.of(Path.of("CLAUDE.md")));
				Files.createDirectories(directory.resolve("worktree"));
				Files.writeString(directory.resolve("worktree/CLAUDE.md"), "prompt v1\n", UTF_8);
			}
			for (Path resultsFolder : resultsFolders)
			{
				Path sessionFolder = Files.createDirectories(resultsFolder.resolve("claude/session-" + id));
				Files.createDirectories(sessionFolder.resolve("control"));
				Files.writeString(sessionFolder.resolve("control/session.json"), JSON.writeValueAsString(Map.of(
					"project_path", directory.resolve("staged/project").toString(), "state", "completed")), UTF_8);
				Files.createDirectories(sessionFolder.resolve("project"));
				Files.writeString(sessionFolder.resolve("project/CLAUDE.md"), "prompt v1\n", UTF_8);
			}
			return built;
		}

		/**
		 * Stores a campaign's snapshot, replacing any earlier snapshot of the campaign.
		 *
		 * @param builder the campaign's builder, whose identifier becomes {@link #CAMPAIGN} unless it is {@link #OTHER}
		 * @return the stored campaign
		 * @throws IOException if the campaign cannot be stored
		 */
		Campaign snapshot(Builder builder) throws IOException
		{
			Campaign built = builder.build();
			Header header = built.header();
			if (!header.id().equals(OTHER))
				built = builder.header(header(CAMPAIGN, header.lifecycle())).build();
			new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer()).replaceSnapshot(built);
			return built;
		}

		/**
		 * Returns a campaign's directory.
		 *
		 * @param id the campaign's identifier
		 * @return the directory
		 */
		Path directory(String id)
		{
			return FileCampaignStore.directory(campaigns, id);
		}

		/**
		 * Returns a cleanup of the base worktree.
		 *
		 * @param beforeStep receives each step before it runs
		 * @return the cleanup
		 */
		Cleanup cleanup(Consumer<Cleanup.Step> beforeStep)
		{
			return new Cleanup(fileLocks, base, campaigns, forks, resultsFolders, JSON, Yielding.fileReplacer(), beforeStep);
		}

		/**
		 * Returns a cleanup of the base worktree that removes optimization worktrees through other forks.
		 *
		 * @param forks removes the campaigns' optimization worktrees
		 * @return the cleanup
		 */
		Cleanup cleanup(Forks forks)
		{
			return new Cleanup(fileLocks, base, campaigns, forks, resultsFolders, JSON, Yielding.fileReplacer(), NO_HOOK);
		}

		/**
		 * Returns cleanup with retained trial recovery enabled.
		 *
		 * @param beforeStep receives each cleanup step
		 * @param sessions inspects and discards retained trials
		 * @param pendingPilotRequests lists retained pilot request IDs
		 * @return cleanup
		 */
		Cleanup cleanup(Consumer<Cleanup.Step> beforeStep, SessionPort sessions,
			Cleanup.PendingPilotRequests pendingPilotRequests)
		{
			return new Cleanup(fileLocks, base, campaigns, forks, resultsFolders, JSON, Yielding.fileReplacer(),
				beforeStep, sessions, pendingPilotRequests);
		}

		/**
		 * Requires every file of {@link #CAMPAIGN} to be removed, and every file of {@link #OTHER} and the malformed
		 * nested sessions to remain.
		 *
		 * @throws IOException if a directory cannot be listed
		 */
		void requireRemoved() throws IOException
		{
			requireThat(Files.notExists(directory(CAMPAIGN)), "campaignDirectoryIsAbsent").isTrue();
			for (Path resultsFolder : resultsFolders)
			{
				requireThat(Files.notExists(resultsFolder.resolve("claude/session-" + CAMPAIGN)), "sessionIsAbsent").
					withContext(resultsFolder, "resultsFolder").isTrue();
			}
			requireThat(forks.exists(directory(CAMPAIGN)), "campaignWorktreeExists").isFalse();
			try (Stream<Path> entries = Files.list(directory(CAMPAIGN).getParent()))
			{
				requireThat(entries.map(path -> path.getFileName().toString()).toList(), "campaigns").
					isEqualTo(List.of(OTHER));
			}
			requireOtherKept("removed");
		}

		/**
		 * Requires every file of both campaigns and the malformed nested sessions to remain.
		 *
		 * @param context the case that the check belongs to
		 * @throws IOException if a file's type cannot be read
		 */
		void requireKept(String context) throws IOException
		{
			requireThat(directory(CAMPAIGN).resolve("held_out/campaign.json"), "snapshot").
				withContext(context, "context").isRegularFile();
			requireThat(directory(CAMPAIGN).resolve("worktree/CLAUDE.md"), "worktree").
				withContext(context, "context").isRegularFile();
			for (Path resultsFolder : resultsFolders)
			{
				requireThat(resultsFolder.resolve("claude/session-" + CAMPAIGN + "/control/session.json"), "session").
					withContext(context, "context").withContext(resultsFolder, "resultsFolder").isRegularFile();
			}
			requireOtherKept(context);
		}

		/**
		 * Requires every file of {@link #OTHER} and the malformed nested sessions to remain.
		 *
		 * @param context the case that the check belongs to
		 * @throws IOException if a file's type cannot be read
		 */
		void requireOtherKept(String context) throws IOException
		{
			requireThat(directory(OTHER).resolve("held_out/campaign.json"), "otherSnapshot").
				withContext(context, "context").isRegularFile();
			requireThat(directory(OTHER).resolve("worktree/CLAUDE.md"), "otherWorktree").
				withContext(context, "context").isRegularFile();
			requireThat(forks.exists(directory(OTHER)), "otherWorktreeExists").withContext(context, "context").isTrue();
			for (Path resultsFolder : resultsFolders)
			{
				requireThat(resultsFolder.resolve("claude/session-" + OTHER + "/control/session.json"), "otherSession").
					withContext(context, "context").withContext(resultsFolder, "resultsFolder").isRegularFile();
				requireThat(resultsFolder.resolve("claude/session-malformed/control/session.json"), "malformedSession").
					withContext(context, "context").withContext(resultsFolder, "resultsFolder").isRegularFile();
			}
		}
	}

	/**
	 * Simulates a process that stops before a removal step.
	 */
	private static final class SimulatedCrash extends RuntimeException
	{
		private static final long serialVersionUID = 0L;

		/**
		 * Creates the exception.
		 *
		 * @param step the step that did not run
		 */
		SimulatedCrash(Cleanup.Step step)
		{
			super("Crashed before " + step);
		}
	}
}
