package com.holdmyspot.cat.common.optimizer.delivery.test;

import com.holdmyspot.cat.common.optimizer.inventory.FileEntry;
import com.holdmyspot.cat.common.fakes.test.GitWorkTrees;
import com.holdmyspot.cat.common.fakes.test.Yielding;
import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.common.PortableFiles;
import com.holdmyspot.cat.common.PortablePaths;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.git.Git;
import com.holdmyspot.cat.common.optimizer.campaign.Applicability;
import com.holdmyspot.cat.common.optimizer.campaign.Candidate;
import com.holdmyspot.cat.common.optimizer.campaign.PromptCertificationParameters;
import com.holdmyspot.cat.common.optimizer.campaign.PromptCertificationRecord.CellResult;
import com.holdmyspot.cat.common.optimizer.campaign.PromptCertificationHistory;
import com.holdmyspot.cat.common.optimizer.campaign.PromptCertificationRecord;
import com.holdmyspot.cat.common.optimizer.campaign.DeliveryEntry;
import com.holdmyspot.cat.common.optimizer.campaign.HistoryEntry;
import com.holdmyspot.cat.common.optimizer.campaign.DeliveryLabel;
import com.holdmyspot.cat.common.optimizer.campaign.DeliveryRequest;
import com.holdmyspot.cat.common.optimizer.campaign.MeasurementCondition;
import com.holdmyspot.cat.common.optimizer.campaign.MeasurementIdentity;
import com.holdmyspot.cat.common.optimizer.campaign.Outcome;
import com.holdmyspot.cat.common.optimizer.contract.AddedTestCases;
import com.holdmyspot.cat.common.optimizer.contract.Assertion;
import com.holdmyspot.cat.common.optimizer.contract.AssertionExamples;
import com.holdmyspot.cat.common.optimizer.contract.AssertionKind;
import com.holdmyspot.cat.common.optimizer.contract.PromptCertificationScope;
import com.holdmyspot.cat.common.optimizer.contract.Contract;
import com.holdmyspot.cat.common.optimizer.contract.ExamplesFile;
import com.holdmyspot.cat.common.optimizer.contract.WorkspaceFile;
import com.holdmyspot.cat.common.optimizer.contract.PromptTest;
import com.holdmyspot.cat.common.optimizer.contract.PromptTestFiles;
import com.holdmyspot.cat.common.optimizer.contract.PromptTestLocations;
import com.holdmyspot.cat.common.optimizer.contract.PromptTestLocations.Location;
import com.holdmyspot.cat.common.optimizer.contract.RecordedTrial;
import com.holdmyspot.cat.common.optimizer.contract.Scenario;
import com.holdmyspot.cat.common.optimizer.contract.ScenarioFormatException;
import com.holdmyspot.cat.common.optimizer.contract.TestCase;
import com.holdmyspot.cat.common.optimizer.contract.ValuesFile;
import com.holdmyspot.cat.common.optimizer.contract.VariableDeclaration;
import com.holdmyspot.cat.common.optimizer.contract.test.ContractFixtures;
import com.holdmyspot.cat.common.optimizer.delivery.DeliveredTest;
import com.holdmyspot.cat.common.optimizer.delivery.Delivery;
import com.holdmyspot.cat.common.optimizer.delivery.DeliveryResult.ConcurrentEdit;
import com.holdmyspot.cat.common.optimizer.delivery.DeliveryResult.Conflicted;
import com.holdmyspot.cat.common.optimizer.delivery.DeliveryResult.Delivered;
import com.holdmyspot.cat.common.optimizer.delivery.DeliveryResult.UnownedChange;
import com.holdmyspot.cat.common.optimizer.delivery.DeliveryResult;
import com.holdmyspot.cat.common.optimizer.execution.WordingSensitivityCheckResult;
import com.holdmyspot.cat.common.optimizer.execution.CacheEntry;
import com.holdmyspot.cat.common.optimizer.execution.TunedAssertionCache;
import com.holdmyspot.cat.common.optimizer.execution.TunedAssertionCacheFiles;
import com.holdmyspot.cat.common.optimizer.execution.TuningIdentity;
import com.holdmyspot.cat.common.optimizer.inventory.DeliveryChange.Create;
import com.holdmyspot.cat.common.optimizer.inventory.DeliveryChange.Delete;
import com.holdmyspot.cat.common.optimizer.inventory.DeliveryChange.Edit;
import com.holdmyspot.cat.common.optimizer.inventory.DeliveryChange;
import com.holdmyspot.cat.common.optimizer.inventory.DeliveryConflict;
import com.holdmyspot.cat.common.optimizer.inventory.DeliveryPlan;
import com.holdmyspot.cat.common.optimizer.inventory.FileContent;
import com.holdmyspot.cat.common.optimizer.inventory.FileEntry.RegularFile;
import com.holdmyspot.cat.common.optimizer.inventory.FileInventory;
import com.holdmyspot.cat.common.optimizer.inventory.InventoryScanner;
import com.holdmyspot.cat.common.optimizer.inventory.Overlay;
import com.holdmyspot.cat.common.optimizer.inventory.PathChange;
import com.holdmyspot.cat.common.optimizer.inventory.Sha256;
import com.holdmyspot.cat.common.optimizer.lint.LintRecord;
import com.holdmyspot.cat.common.optimizer.lint.LintRecordFile;
import com.holdmyspot.cat.common.optimizer.port.test.FakeWorkspacePort;
import com.holdmyspot.cat.common.optimizer.store.CampaignStore;
import com.holdmyspot.cat.common.optimizer.store.PromptCertificationHistoryJson;
import com.holdmyspot.cat.common.optimizer.store.DeliveryJournal;
import com.holdmyspot.cat.common.optimizer.store.FileCampaignStore;
import com.holdmyspot.cat.common.optimizer.workspace.Forks;
import com.holdmyspot.cat.common.optimizer.workspace.GitForks;
import com.holdmyspot.cat.common.optimizer.workspace.GitWorktreeRegistrar;
import com.holdmyspot.cat.common.test.FileTrees;

import java.io.IOException;
import java.io.Reader;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.Stream;

import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Tests {@link Delivery} against a test-owned base worktree and a test-owned external directory that holds a read-only
 * external participant. The optimization worktree is the in-memory {@link FakeWorkspacePort}. The base worktree is a
 * real Git repository, copied from one template, and every test reports the delivered diff through {@link GitForks}.
 * The delivery journal is kept by a {@link FileCampaignStore} in the fixture's directory.
 * <p>
 * Every test starts from the same fork: the base holds the prompt sources {@code rules/main.md},
 * {@code rules/style.md} and {@code rules/old.md} and the non-prompt file {@code README.md}, and the external directory
 * holds the read-only prompt source {@code shared.md}. The candidate edits {@code rules/main.md}, creates
 * {@code rules/new.md} and deletes {@code rules/old.md}. A prompt certified delivery also appends the prompt
 * certification record of the target {@code rules/main.md} to {@code .cat/tests/rules/main/prompt-certifications.json}.
 */
public final class DeliveryTest
{
	private static final JsonMapper JSON = JsonMapper.builder().build();
	/**
	 * Marks files completed before restart so that rewriting identical bytes becomes observable without waiting.
	 */
	private static final FileTime COMPLETED_WRITE_MARKER = FileTime.fromMillis(0);
	private static final String CAMPAIGN = "campaign-1";
	private static final Set<PosixFilePermission> READ_WRITE = Set.copyOf(PosixFilePermissions.fromString("rw-r--r--"));
	private static final Consumer<DeliveryChange> NO_HOOK = _ ->
	{
	};
	private static final PromptCertificationRecord RECORD = record(1);
	/**
	 * The name of the file that earlier versions kept the history in.
	 */
	private static final String EARLIER_RECORD_NAME = "certifications.json";
	private static final Path RECORD_FILE = Path.of(".cat/tests/rules/main/prompt-certifications.json");
	/**
	 * The directory that holds the regression scenarios of the target {@code rules/main.md}.
	 */
	private static final Path TESTS = Path.of(".cat/tests/rules/main");
	private static final String DESIGN_GOALS = "The agent summarizes the release notes.";
	/**
	 * The regression scenario that the edited prompt test {@code release_notes} was derived from.
	 */
	private static final Path EDITED_SCENARIO = TESTS.resolve("release_notes").resolve(PromptTestFiles.SCENARIO);
	/**
	 * The content of {@link #EDITED_SCENARIO} at the fork.
	 */
	private static final String RECORDED_SCENARIO = """
		# Release notes

		Written for the 2.0 release.

		## Design Goals

		The agent summarizes the release notes.

		## Variables

		- **file**: The notes file

		## Scenario

		Read `{{file}}`.

		## Assertions

		### read

		- **kind**: effect
		- **description**: The reply reads the file.
		""";
	/**
	 * The scenario of the {@code plain_list} test that a draft creates with assertion examples.
	 */
	private static final String LIST_SCENARIO = """
		# Plain list

		Written for the 2.0 release.

		## Design Goals

		The agent lists three items.

		## Variables

		- **kind**: The kind of item that the list names.

		## Scenario

		List three {{kind}}.

		## Assertions

		### listed

		- **kind**: effect
		- **description**: The reply lists three {{kind}}.
		""";

	/**
	 * The directory that holds the repository and the external directory that every fixture copies.
	 */
	private final Path template;

	/**
	 * Creates the test and the empty directory that will hold the template.
	 *
	 * @throws IOException if the directory cannot be created
	 */
	public DeliveryTest() throws IOException
	{
		template = Files.createTempDirectory("cat-delivery-template-");
	}

	/**
	 * Creates the repository that every fixture copies. Copying it starts no Git process.
	 *
	 * @throws IOException if the repository cannot be created
	 */
	@BeforeClass
	public void createTemplate() throws IOException
	{
		Fixture.writeTemplate(template);
	}

	/**
	 * Deletes the template.
	 *
	 * @throws IOException if the template cannot be deleted
	 */
	@AfterClass(alwaysRun = true)
	public void deleteTemplate() throws IOException
	{
		TemporaryDirectories.deleteRecursively(template);
	}

	/**
	 * A prompt certified candidate is delivered, labelled {@code prompt certified}, while an edit that the user made
	 * after the fork to a file the candidate does not change survives. The result is
	 * current because the surviving edit is not a prompt source, and its diff holds the patches of the delivered
	 * changes but not that of the surviving edit.
	 *
	 * @throws IOException if the fixture or delivery fails
	 */
	@Test
	public void disjointBaseEditSurvives() throws IOException
	{
		// Requirement: R-W8, R-F3
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = Fixture.create(template, cleanup);
			Overlay candidate = fixture.candidate();
			Files.writeString(fixture.base().resolve("README.md"), "readme edited by the user\n", UTF_8);

			DeliveryResult result = fixture.delivery(fixture.store(), candidate, NO_HOOK).
				deliver(CAMPAIGN, request(candidate, Outcome.PROMPT_CERTIFIED), candidate, candidate, fixture.promptSources(),
					RECORD, List.of());

			Delivered delivered = requireDelivered(result);
			requireThat(delivered.label(), "label").isEqualTo(Outcome.PROMPT_CERTIFIED);
			requireThat(delivered.applicability().status(), "status").isEqualTo(Applicability.Status.CURRENT);
			requireThat(delivered.baseOnlyChanges(), "baseOnlyChanges").isEqualTo(List.of(Path.of("README.md")));
			requireThat(delivered.baseOnlyPromptSourceChanges(), "baseOnlyPromptSourceChanges").isEmpty();
			requireThat(read(fixture.base().resolve("README.md")), "README.md").
				isEqualTo("readme edited by the user\n");
			requireCandidateDelivered(fixture);
			requireThat(patchedPaths(delivered), "patchedPaths").isEqualTo(Set.of(Path.of("rules/main.md"),
				Path.of("rules/new.md"), Path.of("rules/old.md"), RECORD_FILE)).isEqualTo(targets(delivered));
		}
	}

	/**
	 * When the user edited a file after the fork that the candidate also changes, delivery stops before writing any
	 * file or journal and reports the conflict.
	 *
	 * @throws IOException if the fixture or delivery fails
	 */
	@Test
	public void sameFileConflictStopsBeforeAnyWrite() throws IOException
	{
		// Requirement: R-W8
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = Fixture.create(template, cleanup);
			Overlay candidate = fixture.candidate();
			Files.writeString(fixture.base().resolve("rules/main.md"), "main edited by the user\n", UTF_8);
			CampaignStore store = fixture.store();
			List<DeliveryChange> writes = new ArrayList<>();

			DeliveryResult result = fixture.delivery(store, candidate, writes::add).
				deliver(CAMPAIGN, request(candidate, Outcome.PROMPT_CERTIFIED), candidate, candidate, fixture.promptSources(),
					RECORD, List.of());

			requireThat(result, "result").isInstanceOf(Conflicted.class);
			requireThat(((Conflicted) result).conflicts(), "conflicts").isEqualTo(List.of(
				new DeliveryConflict(DeliveryConflict.Kind.TARGET_CHANGED, Path.of("rules/main.md"),
					Path.of("rules/main.md"), content("main v1\n").hash().hex(),
					content("main edited by the user\n").hash().hex())));
			requireThat(writes, "writes").isEmpty();
			requireThat(store.loadJournal(CAMPAIGN), "journal").isEmpty();
			requireThat(read(fixture.base().resolve("rules/main.md")), "main.md").isEqualTo("main edited by the user\n");
			requireThat(read(fixture.shared()), "shared.md").isEqualTo("shared v1\n");
			requireThat(Files.notExists(fixture.base().resolve("rules/new.md")), "newIsAbsent").isTrue();
			requireThat(fixture.base().resolve("rules/old.md"), "old.md").isRegularFile();
		}
	}

	/**
	 * A crash after a change's file is written, but before the journal records it, is followed by a restart that
	 * resumes the same delivery: every change, including the prompt certification record's, is written exactly once
	 * across both runs, and the delivery completes. The restart decides whether a change was written from its kind, so
	 * the crash follows each kind once: the prompt certification record's creation, an edit and a deletion. Each crash
	 * point runs its two deliveries in its own copy of one fixture. A controlled modification time on a completed
	 * creation or edit survives restart, so rewriting identical bytes cannot masquerade as resuming an already applied
	 * change. The persisted plan reaches completion, the deleted file stays absent and history holds one record.
	 *
	 * @throws IOException if the fixture or delivery fails
	 */
	@Test
	public void faultBetweenWritesResumesOnce() throws IOException
	{
		// Requirement: R-W8
		try (TemporaryDirectories templateCleanup = new TemporaryDirectories())
		{
			Fixture original = Fixture.create(template, templateCleanup);
			for (Path crashAfter : List.of(RECORD_FILE, Path.of("rules/main.md"), Path.of("rules/old.md")))
			{
				try (TemporaryDirectories cleanup = new TemporaryDirectories())
				{
					Fixture fixture = original.copy(cleanup);
					Overlay candidate = fixture.candidate();
					DeliveryRequest request = request(candidate, Outcome.PROMPT_CERTIFIED);
					Consumer<DeliveryChange> crashing = change ->
					{
						if (change.target().equals(crashAfter))
							throw new SimulatedCrash(change);
					};
					boolean crashed = false;
					try
					{
						fixture.delivery(new FileCampaignStore(fixture.base(), JSON, Yielding.fileReplacer()), candidate, crashing).
							deliver(CAMPAIGN, request, candidate, candidate, fixture.promptSources(), RECORD, List.of());
					}
					catch (SimulatedCrash _)
					{
						crashed = true;
					}
					requireThat(crashed, "crashed").withContext(crashAfter, "crashAfter").isTrue();

					Path completedTarget = fixture.resolve(crashAfter);
					Optional<FileTime> completedTime = Optional.empty();
					if (Files.isRegularFile(completedTarget))
					{
						Files.setLastModifiedTime(completedTarget, COMPLETED_WRITE_MARKER);
						completedTime = Optional.of(Files.getLastModifiedTime(completedTarget));
					}
					FileCampaignStore resumedStore = new FileCampaignStore(fixture.base(), JSON, Yielding.fileReplacer());
					DeliveryJournal interrupted = resumedStore.loadJournal(CAMPAIGN).orElseThrow();
					requireThat(interrupted.changes().get(interrupted.applied()).target(), "interruptedTarget").
						isEqualTo(crashAfter);

					// The restarted process opens a new store and delivery over the same base worktree
					DeliveryResult result = fixture.delivery(resumedStore, candidate, NO_HOOK).
						deliver(CAMPAIGN, request, candidate, candidate, fixture.promptSources(), RECORD, List.of());

					requireDelivered(result);
					if (completedTime.isPresent())
					{
						requireThat(Files.getLastModifiedTime(completedTarget), "completedTime").
							withContext(crashAfter, "crashAfter").isEqualTo(completedTime.get());
					}
					DeliveryJournal completed = resumedStore.loadJournal(CAMPAIGN).orElseThrow();
					requireThat(completed.changes(), "changes").isEqualTo(interrupted.changes());
					requireThat(completed.applied(), "applied").isEqualTo(completed.changes().size());
					requireCandidateDelivered(fixture);
					requireThat(history(fixture).records(), "records").isEqualTo(List.of(RECORD));
				}
			}
		}
	}

	/**
	 * When the user edits a target after the delivery started but before CAT writes it, delivery stops before that
	 * write and keeps the user's edit; running the delivery again still does not overwrite it.
	 *
	 * @throws IOException if the fixture or delivery fails
	 */
	@Test
	public void concurrentEditDetectedBeforeWrite() throws IOException
	{
		// Requirement: R-W8
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = Fixture.create(template, cleanup);
			Overlay candidate = fixture.candidate();
			List<DeliveryChange> planned = DeliveryPlan.of(candidate, fixture.scan()).changes();
			Path editedByUser = fixture.resolve(planned.get(1).target());
			// The user edits the second change's target while CAT is between its first and second writes
			Consumer<DeliveryChange> userEdit = change ->
			{
				if (change.sequence() == 0)
					write(editedByUser, "edited by the user during delivery\n");
			};
			CampaignStore store = fixture.store();
			DeliveryRequest request = request(candidate, Outcome.PROMPT_CERTIFIED);

			DeliveryResult result = fixture.delivery(store, candidate, userEdit).
				deliver(CAMPAIGN, request, candidate, candidate, fixture.promptSources(), RECORD, List.of());

			requireThat(result, "result").isEqualTo(new ConcurrentEdit(planned.get(1), 1));
			requireThat(read(editedByUser), "editedByUser").isEqualTo("edited by the user during delivery\n");
			requireThat(store.loadJournal(CAMPAIGN).map(DeliveryJournal::applied), "applied").
				isEqualTo(Optional.of(1));

			DeliveryResult resumed = fixture.delivery(store, candidate, NO_HOOK).
				deliver(CAMPAIGN, request, candidate, candidate, fixture.promptSources(), RECORD, List.of());
			requireThat(resumed, "resumed").isEqualTo(new ConcurrentEdit(planned.get(1), 1));
			requireThat(read(editedByUser), "editedByUser").isEqualTo("edited by the user during delivery\n");
		}
	}

	/**
	 * When the user edited, after the fork, a prompt source that the candidate does not change, delivery merges the
	 * candidate and keeps the edit, but reports the result as historical and names the changed prompt source.
	 *
	 * @throws IOException if the fixture or delivery fails
	 */
	@Test
	public void baseOnlyPromptEditIsHistorical() throws IOException
	{
		// Requirement: R-W8
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = Fixture.create(template, cleanup);
			Overlay candidate = fixture.candidate();
			Files.writeString(fixture.base().resolve("rules/style.md"), "style edited by the user\n", UTF_8);

			DeliveryResult result = fixture.delivery(fixture.store(), candidate, NO_HOOK).
				deliver(CAMPAIGN, request(candidate, Outcome.PROMPT_CERTIFIED), candidate, candidate, fixture.promptSources(),
					RECORD, List.of());

			Delivered delivered = requireDelivered(result);
			requireThat(delivered.applicability(), "applicability").
				isEqualTo(new Applicability(Applicability.Status.HISTORICAL, true, List.of()));
			requireThat(delivered.baseOnlyPromptSourceChanges(), "baseOnlyPromptSourceChanges").
				isEqualTo(List.of(Path.of("rules/style.md")));
			requireThat(delivered.label(), "label").isEqualTo(Outcome.PROMPT_CERTIFIED);
			requireThat(read(fixture.base().resolve("rules/style.md")), "style.md").
				isEqualTo("style edited by the user\n");
			requireCandidateDelivered(fixture);
		}
	}

	/**
	 * Delivery preserves a loader file that appeared in the live worktree after the fork and reports the measured
	 * result as historical. The added loader file is listed separately from changes to prompt content.
	 *
	 * @throws IOException if the fixture or delivery fails
	 */
	@Test
	public void baseOnlyLoaderAdditionIsHistorical() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = Fixture.create(template, cleanup);
			Overlay candidate = fixture.candidate();
			Path loaderPath = Path.of("loader.conf");
			Path liveLoader = fixture.base().resolve(loaderPath);
			Files.writeString(liveLoader, "load=alternate.md\n", UTF_8);
			FakeWorkspacePort workspace = new FakeWorkspacePort(fixture.root().resolve("workspace"),
				candidate.snapshot());
			Delivery delivery = new Delivery(fixture.store(), workspace, fixture.forks(), JSON,
				Yielding.fileReplacer(), Set.of(loaderPath));

			Delivered delivered = requireDelivered(delivery.deliver(CAMPAIGN, request(candidate, Outcome.PROMPT_CERTIFIED),
				candidate, candidate, fixture.promptSources(), RECORD, List.of()));

			requireThat(delivered.applicability(), "applicability").isEqualTo(
				new Applicability(Applicability.Status.HISTORICAL, false, List.of(MeasurementCondition.LOADER_CONFIGURATION)));
			requireThat(delivered.baseOnlyChanges(), "baseOnlyChanges").isEqualTo(List.of(loaderPath));
			requireThat(delivered.baseOnlyPromptSourceChanges(), "baseOnlyPromptSourceChanges").isEmpty();
			requireThat(read(liveLoader), "liveLoader").isEqualTo("load=alternate.md\n");
			requireThat(history(fixture).records(), "records").isEqualTo(List.of(RECORD));
			requireCandidateDelivered(fixture);
		}
	}

	/**
	 * When the user changed a read-only external participant after the fork, delivery leaves it unchanged, delivers the
	 * candidate, and reports the result as historical, naming the external participant as a changed prompt source.
	 *
	 * @throws IOException if the fixture or delivery fails
	 */
	@Test
	public void externalParticipantChangeIsHistorical() throws IOException
	{
		// Requirement: R-W8
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = Fixture.create(template, cleanup);
			Overlay candidate = fixture.candidate();
			Files.writeString(fixture.shared(), "shared edited by the user\n", UTF_8);

			DeliveryResult result = fixture.delivery(fixture.store(), candidate, NO_HOOK).
				deliver(CAMPAIGN, request(candidate, Outcome.PROMPT_NOT_CERTIFIED), candidate, candidate,
					fixture.promptSources(), entry(DeliveryLabel.PROMPT_NOT_CERTIFIED), List.of());

			Delivered delivered = requireDelivered(result);
			requireThat(delivered.applicability(), "applicability").
				isEqualTo(new Applicability(Applicability.Status.HISTORICAL, true, List.of()));
			requireThat(delivered.baseOnlyPromptSourceChanges(), "baseOnlyPromptSourceChanges").
				isEqualTo(List.of(fixture.shared()));
			requireThat(delivered.baseOnlyChanges(), "baseOnlyChanges").isEqualTo(List.of(fixture.shared()));
			requireThat(read(fixture.shared()), "shared.md").isEqualTo("shared edited by the user\n");
			requireThat(read(fixture.base().resolve("rules/main.md")), "main.md").isEqualTo("main v2\n");
		}
	}

	/**
	 * A candidate that changes an external file is refused before delivery writes any file or journal, because
	 * external files are read-only.
	 *
	 * @throws IOException if the fixture or delivery fails
	 */
	@Test
	public void externalChangeRefusedBeforeAnyWrite() throws IOException
	{
		// Requirement: R-W4, R-W8
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = Fixture.create(template, cleanup);
			Overlay candidate = fixture.candidate().write(fixture.shared(), content("shared v2\n"), READ_WRITE);
			CampaignStore store = fixture.store();
			List<DeliveryChange> writes = new ArrayList<>();

			try
			{
				fixture.delivery(store, candidate, writes::add).
					deliver(CAMPAIGN, request(candidate, Outcome.PROMPT_NOT_CERTIFIED), candidate, candidate,
						fixture.promptSources(), entry(DeliveryLabel.PROMPT_NOT_CERTIFIED), List.of());
				throw new AssertionError("A candidate that changes an external file was delivered");
			}
			catch (IllegalArgumentException e)
			{
				requireThat(e.getMessage(), "message").contains(fixture.shared().toString()).contains("read-only");
			}
			requireThat(writes, "writes").isEmpty();
			requireThat(store.loadJournal(CAMPAIGN), "journal").isEmpty();
			requireThat(read(fixture.shared()), "shared.md").isEqualTo("shared v1\n");
			requireThat(read(fixture.base().resolve("rules/main.md")), "main.md").isEqualTo("main v1\n");
			requireThat(fixture.base().resolve("rules/old.md"), "old.md").isRegularFile();
		}
	}

	/**
	 * Keeping an improvement whose candidate is older than the working candidate first materializes the kept candidate
	 * in the optimization worktree, then delivers that candidate, labelled {@code improved, prompt not certified}.
	 *
	 * @throws IOException if the fixture or delivery fails
	 */
	@Test
	public void keptOlderImprovementIsMaterialized() throws IOException
	{
		// Requirement: R-F6, R-W8
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = Fixture.create(template, cleanup);
			Overlay kept = fixture.candidate();
			Overlay working = kept.write(Path.of("rules/main.md"), content("main v3\n"), READ_WRITE);
			FakeWorkspacePort workspace = new FakeWorkspacePort(fixture.root().resolve("workspace"),
				working.snapshot());
			Delivery delivery = new Delivery(fixture.store(), workspace, fixture.forks(),
				JSON, Yielding.fileReplacer(), NO_HOOK);

			DeliveryResult result = delivery.deliver(CAMPAIGN,
				new DeliveryRequest(new Candidate(1, kept.identity()), 1, Outcome.IMPROVED_PROMPT_NOT_CERTIFIED),
				kept, working, fixture.promptSources(), entry(DeliveryLabel.IMPROVED_PROMPT_NOT_CERTIFIED), List.of());

			Delivered delivered = requireDelivered(result);
			requireThat(workspace.scanWorktree(), "worktree").isEqualTo(kept.snapshot());
			requireThat(delivered.label(), "label").isEqualTo(Outcome.IMPROVED_PROMPT_NOT_CERTIFIED);
			requireThat(delivered.label().label(), "labelText").isEqualTo("improved, prompt not certified");
			requireCandidateDelivered(fixture);
		}
	}

	/**
	 * Delivery leaves the delivered changes for the user to review: it creates no commit, moves no branch and stages
	 * nothing in the base worktree.
	 *
	 * @throws IOException if the fixture or delivery fails
	 */
	@Test
	public void noCommitCreatedInBase() throws IOException
	{
		// Requirement: R-W8
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = Fixture.create(template, cleanup);
			Overlay candidate = fixture.candidate();
			Git git = GitWorkTrees.inTestRepository(fixture.base());
			List<String> commitsBefore = git.lines("rev-list", "--all");
			String headBefore = git.run("rev-parse", "HEAD");

			requireDelivered(fixture.delivery(fixture.store(), candidate, NO_HOOK).
				deliver(CAMPAIGN, request(candidate, Outcome.PROMPT_CERTIFIED), candidate, candidate, fixture.promptSources(),
					RECORD, List.of()));

			requireThat(git.lines("rev-list", "--all"), "commits").isEqualTo(commitsBefore);
			requireThat(git.run("rev-parse", "HEAD"), "head").isEqualTo(headBefore);
			requireThat(git.lines("diff", "--cached", "--name-only"), "staged").isEmpty();
			requireThat(git.lines("status", "--porcelain", "--untracked-files=all"), "status").
				containsAll(List.of(" M rules/main.md", " D rules/old.md", "?? rules/new.md"));
		}
	}

	/**
	 * When the optimization worktree holds a change that CAT did not record, delivery stops before changing the base
	 * worktree and reports the change.
	 *
	 * @throws IOException if the fixture or delivery fails
	 */
	@Test
	public void unownedWorktreeChangeStops() throws IOException
	{
		// Requirement: R-W8
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = Fixture.create(template, cleanup);
			Overlay candidate = fixture.candidate();
			Map<Path, FileEntry> files =
				new HashMap<>(candidate.snapshot().entries());
			RegularFile stray = new RegularFile(content("stray\n").hash(), READ_WRITE);
			files.put(Path.of("rules/stray.md"), stray);
			FakeWorkspacePort workspace = new FakeWorkspacePort(fixture.root().resolve("workspace"),
				new FileInventory(fixture.base(), files));
			CampaignStore store = fixture.store();

			DeliveryResult result = new Delivery(store, workspace, fixture.forks(), JSON,
				Yielding.fileReplacer(), NO_HOOK).deliver(CAMPAIGN,
				request(candidate, Outcome.PROMPT_CERTIFIED), candidate, candidate, fixture.promptSources(), RECORD,
				List.of());

			requireThat(result, "result").isEqualTo(new UnownedChange(List.of(
				new PathChange.Added(Path.of("rules/stray.md"), stray))));
			requireThat(store.loadJournal(CAMPAIGN), "journal").isEmpty();
			requireThat(read(fixture.base().resolve("rules/main.md")), "main.md").isEqualTo("main v1\n");
			requireThat(workspace.scanWorktree(), "worktree").isEqualTo(new FileInventory(fixture.base(), files));
		}
	}

	/**
	 * A candidate that the user explicitly accepted without prompt certification is delivered labelled
	 * {@code prompt not certified}.
	 *
	 * @throws IOException if the fixture or delivery fails
	 */
	@Test
	public void uncertifiedAcceptanceIsLabelled() throws IOException
	{
		// Requirement: R-F3
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = Fixture.create(template, cleanup);
			Overlay candidate = fixture.candidate();

			DeliveryResult result = fixture.delivery(fixture.store(), candidate, NO_HOOK).
				deliver(CAMPAIGN,
					new DeliveryRequest(new Candidate(2, candidate.identity()), 0, Outcome.PROMPT_NOT_CERTIFIED),
					candidate, candidate, fixture.promptSources(), entry(DeliveryLabel.PROMPT_NOT_CERTIFIED), List.of());

			requireThat(requireDelivered(result).label().label(), "label").isEqualTo("prompt not certified");
		}
	}

	/**
	 * A request labelled with an outcome that never delivers a candidate, such as {@code prompt not certified: below
	 * minimum}, is rejected before anything changes.
	 *
	 * @throws IOException if the fixture or delivery fails
	 */
	@Test(expectedExceptions = IllegalArgumentException.class,
		expectedExceptionsMessageRegExp = "(?s).*prompt not certified: below minimum.*")
	public void rejectsUndeliverableLabel() throws IOException
	{
		// Requirement: R-F3
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = Fixture.create(template, cleanup);
			Overlay candidate = fixture.candidate();
			CampaignStore store = fixture.store();
			FileInventory before = fixture.scan();

			try
			{
				fixture.delivery(store, candidate, NO_HOOK).
					deliver(CAMPAIGN, request(candidate, Outcome.BELOW_MINIMUM), candidate, candidate,
						fixture.promptSources(), entry(DeliveryLabel.PROMPT_NOT_CERTIFIED), List.of());
			}
			catch (IllegalArgumentException e)
			{
				requireThat(fixture.scan(), "baseAfterRefusal").isEqualTo(before);
				requireThat(store.loadJournal(CAMPAIGN), "journalAfterRefusal").isEmpty();
				throw e;
			}
		}
	}

	/**
	 * The refusal of an outcome that never delivers a candidate names the three labels that a delivered candidate
	 * carries, each as the report prints it.
	 *
	 * @throws IOException if the fixture or delivery fails
	 */
	@Test(expectedExceptions = IllegalArgumentException.class, expectedExceptionsMessageRegExp =
		"(?s).*\"prompt certified\", \"improved, prompt not certified\" or \"prompt not certified\".*")
	public void refusalNamesDeliverableLabels() throws IOException
	{
		// Requirement: R-F3
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = Fixture.create(template, cleanup);
			Overlay candidate = fixture.candidate();
			CampaignStore store = fixture.store();

			fixture.delivery(store, candidate, NO_HOOK).
				deliver(CAMPAIGN, request(candidate, Outcome.BELOW_MINIMUM), candidate, candidate,
					fixture.promptSources(), entry(DeliveryLabel.PROMPT_NOT_CERTIFIED), List.of());
		}
	}

	/**
	 * Running a completed delivery again writes nothing and reports the same delivered result.
	 *
	 * @throws IOException if the fixture or delivery fails
	 */
	@Test
	public void completedDeliveryIsNotRepeated() throws IOException
	{
		// Requirement: R-W8
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = Fixture.create(template, cleanup);
			Overlay candidate = fixture.candidate();
			CampaignStore store = fixture.store();
			DeliveryRequest request = request(candidate, Outcome.PROMPT_CERTIFIED);
			DeliveryResult first = fixture.delivery(store, candidate, NO_HOOK).
				deliver(CAMPAIGN, request, candidate, candidate, fixture.promptSources(), RECORD, List.of());
			List<DeliveryChange> writes = new ArrayList<>();

			DeliveryResult second = fixture.delivery(store, candidate, writes::add).
				deliver(CAMPAIGN, request, candidate, candidate, fixture.promptSources(), RECORD, List.of());

			requireThat(writes, "writes").isEmpty();
			requireThat(second, "second").isEqualTo(first);
		}
	}

	/**
	 * A campaign whose journal belongs to another candidate's delivery refuses to start a second delivery.
	 *
	 * @throws IOException if the fixture or delivery fails
	 */
	@Test(expectedExceptions = IllegalStateException.class,
		expectedExceptionsMessageRegExp = "(?s).*already journals the delivery of candidate.*")
	public void rejectsSecondDeliveryOfCampaign() throws IOException
	{
		// Requirement: R-W8
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = Fixture.create(template, cleanup);
			Overlay candidate = fixture.candidate();
			Overlay other = Overlay.of(fixture.fork()).write(Path.of("rules/style.md"), content("style v2\n"),
				READ_WRITE);
			CampaignStore store = fixture.store();
			store.writeJournal(CAMPAIGN, new DeliveryJournal(other.identity(), List.of(), 0));

			fixture.delivery(store, candidate, NO_HOOK).
				deliver(CAMPAIGN, request(candidate, Outcome.PROMPT_CERTIFIED), candidate, candidate, fixture.promptSources(),
					RECORD, List.of());
		}
	}

	/**
	 * A prompt certified delivery creates the target's prompt certification record as the last change of the same change
	 * set: the record is in the delivered diff, is not reported as a base-only change, and reads back as the delivered
	 * record.
	 *
	 * @throws IOException if the fixture or delivery fails
	 */
	@Test
	public void certifiedDeliveryCreatesRecord() throws IOException
	{
		// Requirement: R-M6
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = Fixture.create(template, cleanup);
			Overlay candidate = fixture.candidate();

			Delivered delivered = requireDelivered(fixture.delivery(fixture.store(), candidate, NO_HOOK).
				deliver(CAMPAIGN, request(candidate, Outcome.PROMPT_CERTIFIED), candidate, candidate, fixture.promptSources(),
					RECORD, List.of()));

			DeliveryChange last = delivered.changes().getLast();
			requireThat(last, "last").isInstanceOf(Create.class);
			requireThat(last.target(), "target").isEqualTo(RECORD_FILE);
			requireThat(history(fixture).records(), "records").isEqualTo(List.of(RECORD));
			requireThat(history(fixture).records().getFirst().parameters().controlMargin(), "controlMargin").
				isEqualTo(new BigDecimal("0.05"));
			requireThat(patchedPaths(delivered), "patchedPaths").contains(RECORD_FILE).isEqualTo(targets(delivered));
			requireThat(delivered.baseOnlyChanges(), "baseOnlyChanges").isEmpty();
			requireThat(delivered.applicability().status(), "status").isEqualTo(Applicability.Status.CURRENT);
		}
	}

	/**
	 * A prompt certified delivery that finds the history in the file that earlier versions named after the prompt
	 * certifications writes the earlier records and the delivered one to the file that is named after the prompt
	 * certifications.
	 *
	 * @throws IOException if the fixture or delivery fails
	 */
	@Test
	public void certifiedDeliveryMovesEarlierHistoryFile() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			PromptCertificationHistoryJson codec = new PromptCertificationHistoryJson(JSON);
			byte[] earlier = codec.write(PromptCertificationHistory.EMPTY.appended(record(3)));
			Path earlierFile = RECORD_FILE.resolveSibling(EARLIER_RECORD_NAME);
			Fixture fixture = Fixture.create(template, cleanup).recordFile(earlierFile, earlier);
			Overlay candidate = fixture.candidate();

			Delivered delivered = requireDelivered(fixture.delivery(fixture.store(), candidate, NO_HOOK).
				deliver(CAMPAIGN, request(candidate, Outcome.PROMPT_CERTIFIED), candidate, candidate, fixture.promptSources(),
					RECORD, List.of()));

			requireThat(patchedPaths(delivered), "patchedPaths").contains(RECORD_FILE);
			requireThat(history(fixture).records(), "records").isEqualTo(List.of(record(3), RECORD));
			requireThat(Files.readAllBytes(fixture.resolve(earlierFile)), "earlierFile").isEqualTo(earlier);
		}
	}

	/**
	 * A prompt certified delivery appends its record to the history that an earlier prompt certification of the same
	 * target left: the history holds the earlier record unchanged, followed by the delivered one, and the record is in
	 * the delivered diff.
	 *
	 * @throws IOException if the fixture or delivery fails
	 */
	@Test
	public void certifiedDeliveryAppendsToEarlierHistory() throws IOException
	{
		// Requirement: R-M6
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			PromptCertificationHistoryJson codec = new PromptCertificationHistoryJson(JSON);
			ObjectNode earlierRoot = (ObjectNode) JSON.readTree(
			codec.write(PromptCertificationHistory.EMPTY.appended(record(3))));
			((ObjectNode) earlierRoot.get("records").get(0)).remove("control_margin");
			byte[] earlier = JSON.writeValueAsBytes(earlierRoot);
			Fixture fixture = Fixture.create(template, cleanup).recordFile(RECORD_FILE, earlier);
			Overlay candidate = fixture.candidate();

			Delivered delivered = requireDelivered(fixture.delivery(fixture.store(), candidate, NO_HOOK).
				deliver(CAMPAIGN, request(candidate, Outcome.PROMPT_CERTIFIED), candidate, candidate, fixture.promptSources(),
					RECORD, List.of()));

			DeliveryChange last = delivered.changes().getLast();
			requireThat(last, "last").isInstanceOf(Edit.class);
			requireThat(last.target(), "target").isEqualTo(RECORD_FILE);
			PromptCertificationHistory appended = history(fixture);
			requireThat(appended.records(), "records").isEqualTo(List.of(record(3), RECORD));
			requireThat(appended.records().get(0).parameters().controlMargin(), "earlierMargin").
				isEqualTo(new BigDecimal("0.05"));
			requireThat(appended.records().get(1).parameters().controlMargin(), "deliveredMargin").
				isEqualTo(new BigDecimal("0.05"));
			JsonNode storedRecords = JSON.readTree(Files.readAllBytes(fixture.resolve(RECORD_FILE))).get("records");
			requireThat(storedRecords.get(0).get("control_margin").asString(), "storedEarlierMargin").
				isEqualTo("0.05");
			requireThat(storedRecords.get(1).get("control_margin").asString(), "storedDeliveredMargin").
				isEqualTo("0.05");
			requireThat(patchedPaths(delivered), "patchedPaths").contains(RECORD_FILE).isEqualTo(targets(delivered));
			requireThat(delivered.baseOnlyChanges(), "baseOnlyChanges").isEmpty();
		}
	}

	/**
	 * A history file that does not describe a valid history stops delivery before any write, with a failure that names
	 * the file and the JSON path of the problem, and the file keeps its content.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void malformedHistoryStopsDelivery() throws IOException
	{
		// Requirement: R-M6
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			String malformed = "{\"format_version\": 1, \"records\": [\"text\"]}\n";
			Fixture fixture = Fixture.create(template, cleanup).recordFile(RECORD_FILE, malformed.getBytes(UTF_8));
			Overlay candidate = fixture.candidate();
			List<DeliveryChange> writes = new ArrayList<>();

			IOException failure = null;
			try
			{
				fixture.delivery(fixture.store(), candidate, writes::add).
					deliver(CAMPAIGN, request(candidate, Outcome.PROMPT_CERTIFIED), candidate, candidate,
						fixture.promptSources(), RECORD, List.of());
			}
			catch (IOException e)
			{
				failure = e;
			}

			requireThat(failure, "failure").isNotNull();
			requireThat(failure.getMessage(), "message").contains(RECORD_FILE.getFileName().toString()).
				contains("records[0]");
			requireThat(writes, "writes").isEmpty();
			requireThat(read(fixture.resolve(RECORD_FILE)), "history").isEqualTo(malformed);
		}
	}

	/**
	 * Returns the prompt certification history that a delivery left in the fixture.
	 *
	 * @param fixture the fixture
	 * @return the history
	 * @throws IOException if the history cannot be read
	 */
	private static PromptCertificationHistory history(Fixture fixture) throws IOException
	{
		return new PromptCertificationHistoryJson(JSON).read(fixture.resolve(RECORD_FILE));
	}

	/**
	 * Delivery checks the record's target like any other: a directory at the record's path stops delivery before any
	 * write, and a file that appears there after planning stops delivery before the record is written and survives.
	 *
	 * @throws IOException if the fixture or delivery fails
	 */
	@Test
	public void recordTargetIsChecked() throws IOException
	{
		// Requirement: R-M6
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = Fixture.create(template, cleanup);
			Overlay candidate = fixture.candidate();
			Path recordFile = fixture.resolve(RECORD_FILE);
			Files.createDirectories(recordFile.resolve("occupied"));
			Files.writeString(recordFile.resolve("occupied/file.txt"), "user data\n", UTF_8);
			List<DeliveryChange> writes = new ArrayList<>();

			DeliveryResult conflicted = fixture.delivery(fixture.store(), candidate, writes::add).
				deliver(CAMPAIGN, request(candidate, Outcome.PROMPT_CERTIFIED), candidate, candidate, fixture.promptSources(),
					RECORD, List.of());

			requireThat(conflicted, "conflicted").isEqualTo(new Conflicted(List.of(new DeliveryConflict(
				DeliveryConflict.Kind.STRUCTURAL_COLLISION, RECORD_FILE, RECORD_FILE.resolve("occupied/file.txt")))));
			requireThat(writes, "writes").isEmpty();
		}

		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = Fixture.create(template, cleanup);
			Overlay candidate = fixture.candidate();
			Path recordFile = fixture.resolve(RECORD_FILE);
			// The user writes the record's path while CAT is between its first and second writes
			Consumer<DeliveryChange> userEdit = change ->
			{
				if (change.sequence() == 0)
				{
					try
					{
						Files.createDirectories(recordFile.getParent());
					}
					catch (IOException e)
					{
						throw new AssertionError("Could not create " + recordFile.getParent(), e);
					}
					write(recordFile, "written by the user\n");
				}
			};

			DeliveryResult result = fixture.delivery(fixture.store(), candidate, userEdit).
				deliver(CAMPAIGN, request(candidate, Outcome.PROMPT_CERTIFIED), candidate, candidate, fixture.promptSources(),
					RECORD, List.of());

			requireThat(result, "result").isInstanceOf(ConcurrentEdit.class);
			requireThat(((ConcurrentEdit) result).change().target(), "target").isEqualTo(RECORD_FILE);
			requireThat(read(recordFile), "record").isEqualTo("written by the user\n");
		}
	}

	/**
	 * Only a prompt certified delivery carries a prompt certification record, and every other delivery carries the entry
	 * of its own label: a prompt certified request with a delivery entry, a prompt-uncertified request with a record, and
	 * a kept incumbent with another label's entry are rejected before anything changes.
	 *
	 * @throws IOException if the fixture or delivery fails
	 */
	@Test
	public void recordAccompaniesOnlyCertifiedDelivery() throws IOException
	{
		// Requirement: R-M6
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = Fixture.create(template, cleanup);
			Overlay candidate = fixture.candidate();
			CampaignStore store = fixture.store();
			FileInventory before = fixture.scan();
			Delivery delivery = fixture.delivery(store, candidate, NO_HOOK);

			try
			{
				delivery.deliver(CAMPAIGN, request(candidate, Outcome.PROMPT_CERTIFIED), candidate, candidate,
					fixture.promptSources(), entry(DeliveryLabel.PROMPT_NOT_CERTIFIED), List.of());
				throw new AssertionError("A prompt certified delivery without a record was accepted");
			}
			catch (IllegalArgumentException e)
			{
				requireThat(e.getMessage(), "message").contains("history entry");
				requireThat(fixture.scan(), "baseAfterRefusal").isEqualTo(before);
				requireThat(store.loadJournal(CAMPAIGN), "journalAfterRefusal").isEmpty();
			}
			try
			{
				delivery.deliver(CAMPAIGN, null, Overlay.of(fixture.fork()), candidate, fixture.promptSources(),
					entry(DeliveryLabel.PROMPT_NOT_CERTIFIED), List.of());
				throw new AssertionError("A kept incumbent with a \"prompt not certified\" entry was accepted");
			}
			catch (IllegalArgumentException e)
			{
				requireThat(e.getMessage(), "message").contains("incumbent kept");
				requireThat(fixture.scan(), "baseAfterRefusal").isEqualTo(before);
				requireThat(store.loadJournal(CAMPAIGN), "journalAfterRefusal").isEmpty();
			}
			try
			{
				delivery.deliver(CAMPAIGN, request(candidate, Outcome.IMPROVED_PROMPT_NOT_CERTIFIED), candidate, candidate,
					fixture.promptSources(), RECORD, List.of());
				throw new AssertionError("A prompt-uncertified delivery with a record was accepted");
			}
			catch (IllegalArgumentException e)
			{
				requireThat(e.getMessage(), "message").contains("history entry");
				requireThat(fixture.scan(), "baseAfterRefusal").isEqualTo(before);
				requireThat(store.loadJournal(CAMPAIGN), "journalAfterRefusal").isEmpty();
			}
			requireThat(read(fixture.resolve(Path.of("rules/main.md"))), "main.md").isEqualTo("main v1\n");
		}
	}

	/**
	 * A prompt certified delivery writes each prompt test's values file, holding every test case of the campaign, and its
	 * regression scenario. A created prompt test gets a new scenario titled with its identifier; an edited prompt test
	 * keeps the title, preamble and design goals of the scenario that the fork recorded. Each written scenario reads back
	 * as the prompt test's scenario.
	 *
	 * @throws IOException             if the fixture or delivery fails
	 * @throws ScenarioFormatException if a written file cannot be read back
	 */
	@Test
	public void certifiedDeliveryWritesPromptTests() throws IOException, ScenarioFormatException
	{
		// Requirement: R-W11
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = Fixture.create(template, cleanup).
				recordFile(EDITED_SCENARIO, RECORDED_SCENARIO.getBytes(UTF_8));
			Overlay candidate = fixture.candidate();
			DeliveredTest created = promptTest("created_summary", true);
			DeliveredTest edited = promptTest("release_notes", false);

			DeliveryResult result = fixture.delivery(fixture.store(), candidate, NO_HOOK,
				recordedScenario()).
				deliver(CAMPAIGN, request(candidate, Outcome.PROMPT_CERTIFIED), candidate, candidate, fixture.promptSources(),
					RECORD, List.of(created, edited));

			Delivered delivered = requireDelivered(result);
			requireThat(delivered.label(), "label").isEqualTo(Outcome.PROMPT_CERTIFIED);
			requireThat(delivered.baseOnlyChanges(), "baseOnlyChanges").isEmpty();
			requireCandidateDelivered(fixture);
			requirePromptTestDelivered(fixture, created);
			requirePromptTestDelivered(fixture, edited);
			requireThat(read(fixture.resolve(created.location().directory().resolve(PromptTestFiles.SCENARIO))),
				"createdScenario").startsWith("# created_summary\n\n## Design Goals\n\n" + DESIGN_GOALS + "\n");
			requireThat(read(fixture.resolve(EDITED_SCENARIO)), "editedScenario").
				startsWith("# Release notes\n\nWritten for the 2.0 release.\n\n## Design Goals\n\n" +
					"The agent summarizes the release notes.\n").
				doesNotContain("Read `{{file}}`.");
		}
	}

	/**
	 * An edited prompt test's workspace files are written to its own {@code workspace/} directory: a file whose content
	 * differs replaces the recorded file, and one that the recorded file already holds stays as recorded.
	 *
	 * @throws IOException if the fixture or delivery fails
	 */
	@Test
	public void editedTestWritesOwnWorkspace() throws IOException
	{
		// Requirement: R-W11, R-C21
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path workspace = EDITED_SCENARIO.resolveSibling(PromptTestFiles.WORKSPACE);
			Path notesFile = workspace.resolve("docs/{{notes}}");
			Path agentsFile = workspace.resolve("AGENTS.md");
			String notes = "Release {{notes}} fixes the installer.\n";
			Fixture fixture = Fixture.create(template, cleanup).
				recordFile(notesFile, notes.getBytes(UTF_8)).
				recordFile(agentsFile, "Reply briefly.\n".getBytes(UTF_8)).
				recordFile(EDITED_SCENARIO, RECORDED_SCENARIO.getBytes(UTF_8));
			Overlay candidate = fixture.candidate();
			List<WorkspaceFile> workspaceFiles = List.of(new WorkspaceFile("AGENTS.md", "Reply in one sentence.\n"),
				new WorkspaceFile("docs/{{notes}}", notes));
			DeliveredTest test = withWorkspaceFiles(promptTest("release_notes", false), workspaceFiles);

			DeliveryResult result = fixture.delivery(fixture.store(), candidate, NO_HOOK,
				Map.of(notesFile, content(notes), agentsFile, content("Reply briefly.\n"), EDITED_SCENARIO,
					content(RECORDED_SCENARIO))).
				deliver(CAMPAIGN, request(candidate, Outcome.PROMPT_CERTIFIED), candidate, candidate, fixture.promptSources(),
					RECORD, List.of(test));

			requireDelivered(result);
			requireThat(read(fixture.resolve(agentsFile)), "agents").isEqualTo("Reply in one sentence.\n");
			requireThat(read(fixture.resolve(notesFile)), "notes").isEqualTo(notes);
		}
	}

	/**
	 * A recorded workspace file that the contract marks executable becomes executable, whether its content changed or
	 * not. A file system without POSIX permissions records no execute bits, so delivery leaves the modes there.
	 *
	 * @throws IOException if the fixture or delivery fails
	 */
	@Test
	public void recordedFixturesBecomeExecutable() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path workspace = EDITED_SCENARIO.resolveSibling(PromptTestFiles.WORKSPACE);
			Path unchanged = workspace.resolve("unchanged.sh");
			Path changed = workspace.resolve("changed.sh");
			String script = "#!/bin/sh\n";
			Fixture fixture = Fixture.create(template, cleanup).
				recordFile(unchanged, script.getBytes(UTF_8)).
				recordFile(changed, "old\n".getBytes(UTF_8)).
				recordFile(EDITED_SCENARIO, RECORDED_SCENARIO.getBytes(UTF_8));
			Overlay candidate = fixture.candidate();
			List<WorkspaceFile> workspaceFiles = List.of(
				new WorkspaceFile("changed.sh", script, "", false, false, true),
				new WorkspaceFile("unchanged.sh", script, "", false, false, true));
			DeliveredTest test = withWorkspaceFiles(promptTest("release_notes", false), workspaceFiles);

			DeliveryResult result = fixture.delivery(fixture.store(), candidate, NO_HOOK,
				Map.of(unchanged, content(script), changed, content("old\n"), EDITED_SCENARIO, content(RECORDED_SCENARIO))).
				deliver(CAMPAIGN, request(candidate, Outcome.PROMPT_CERTIFIED), candidate, candidate, fixture.promptSources(),
					RECORD, List.of(test));

			requireDelivered(result);
			for (Path file : List.of(unchanged, changed))
			{
				Path delivered = fixture.resolve(file);
				requireThat(read(delivered), "content").withContext(file, "file").isEqualTo(script);
				requireThat(PortableFiles.isExecutable(delivered), "executable").withContext(file, "file").
					isEqualTo(PortableFiles.hasModes(delivered));
			}
		}
	}

	/**
	 * A test without a draft states no file's executability, so a recorded workspace file keeps its mode, whether its
	 * content changed or not. A stub program, which trials run executable, has the execute bits. A file system without
	 * POSIX permissions records no execute bits, so delivery leaves the modes there.
	 *
	 * @throws IOException if the fixture or delivery fails
	 */
	@Test
	public void keepsRecordedModesWithoutDraft() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path workspace = EDITED_SCENARIO.resolveSibling(PromptTestFiles.WORKSPACE);
			Path unchanged = workspace.resolve("unchanged.sh");
			Path changed = workspace.resolve("changed.sh");
			Path runStub = workspace.resolve("bin/run");
			Path plainStub = workspace.resolve("bin/plain");
			Path createdStub = workspace.resolve("bin/{{notes}}");
			String script = "#!/bin/sh\n";
			Fixture fixture = Fixture.create(template, cleanup).
				recordFile(unchanged, script.getBytes(UTF_8)).
				recordFile(changed, "old\n".getBytes(UTF_8)).
				recordFile(runStub, script.getBytes(UTF_8)).
				recordFile(plainStub, script.getBytes(UTF_8));
			for (Path file : List.of(unchanged, changed, runStub))
				PortableFiles.setMode(fixture.resolve(file), PosixFilePermissions.fromString("rwxr-x---"));
			PortableFiles.setMode(fixture.resolve(plainStub), PosixFilePermissions.fromString("rw-r-----"));
			fixture = fixture.recordFile(EDITED_SCENARIO, RECORDED_SCENARIO.getBytes(UTF_8));
			Overlay candidate = fixture.candidate();
			DeliveredTest test = promptTest("release_notes", false);
			Scenario scenario = test.scenario();
			test = new DeliveredTest(test.id(), test.location(), new Scenario(scenario.variables(), scenario.turns(),
				scenario.expectedBehavior(), scenario.assertions(), Optional.of("bin")), test.designGoals(),
				test.testCases(), List.of(new WorkspaceFile("unchanged.sh", script),
				new WorkspaceFile("changed.sh", script), new WorkspaceFile("bin/run", script),
				new WorkspaceFile("bin/plain", script), new WorkspaceFile("bin/{{notes}}", script)));

			DeliveryResult result = fixture.delivery(fixture.store(), candidate, NO_HOOK,
				Map.of(unchanged, content(script), changed, content("old\n"), runStub, content(script), plainStub,
					content(script), EDITED_SCENARIO, content(RECORDED_SCENARIO))).
				deliver(CAMPAIGN, request(candidate, Outcome.PROMPT_CERTIFIED), candidate, candidate, fixture.promptSources(),
					RECORD, List.of(test));

			requireDelivered(result);
			boolean hasModes = PortableFiles.hasModes(fixture.resolve(unchanged));
			for (Path file : List.of(unchanged, changed))
			{
				Path delivered = fixture.resolve(file);
				requireThat(read(delivered), "content").withContext(file, "file").isEqualTo(script);
			}
			if (hasModes)
			{
				for (Path file : List.of(unchanged, changed, runStub, plainStub))
				{
					requireThat(PortableFiles.mode(fixture.resolve(file)), "mode").withContext(file, "file").
						isEqualTo(PosixFilePermissions.fromString("rwxr-x---"));
				}
			}
			requireThat(PortableFiles.isExecutable(fixture.resolve(createdStub)), "createdStubExecutable").
				isEqualTo(hasModes);
		}
	}

	/**
	 * A draft that removes the execute bit from a recorded fixture removes it from the delivered file.
	 *
	 * @throws IOException if the fixture or delivery fails
	 */
	@Test
	public void draftRemovesExecuteBits() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path fixtureFile = EDITED_SCENARIO.resolveSibling(PromptTestFiles.WORKSPACE).resolve("run.sh");
			String script = "#!/bin/sh\n";
			Fixture fixture = Fixture.create(template, cleanup).recordFile(fixtureFile, script.getBytes(UTF_8));
			PortableFiles.makeExecutable(fixture.resolve(fixtureFile));
			fixture = fixture.recordFile(EDITED_SCENARIO, RECORDED_SCENARIO.getBytes(UTF_8));
			Overlay candidate = fixture.candidate();
			DeliveredTest test = promptTest("release_notes", false);
			test = new DeliveredTest(test.id(), test.location(), test.scenario(), test.designGoals(), test.testCases(),
				List.of(new WorkspaceFile("run.sh", script, PortablePaths.text(fixtureFile), false, false, false, true)),
				Optional.of(
				new PromptTest.Draft(EDITED_SCENARIO.getParent(), RECORDED_SCENARIO, Map.of(), Map.of(), Set.of())));

			DeliveryResult result = fixture.delivery(fixture.store(), candidate, NO_HOOK,
				Map.of(fixtureFile, content(script), EDITED_SCENARIO, content(RECORDED_SCENARIO))).
				deliver(CAMPAIGN, request(candidate, Outcome.PROMPT_CERTIFIED), candidate, candidate, fixture.promptSources(),
					RECORD, List.of(test));

			requireDelivered(result);
			requireThat(PortableFiles.isExecutable(fixture.resolve(fixtureFile)), "executable").isFalse();
		}
	}

	/**
	 * Returns a prompt test with other workspace files.
	 *
	 * @param test           the prompt test
	 * @param workspaceFiles the workspace files
	 * @return the prompt test with {@code workspaceFiles}
	 */
	private static DeliveredTest withWorkspaceFiles(DeliveredTest test, List<WorkspaceFile> workspaceFiles)
	{
		return new DeliveredTest(test.id(), test.location(), test.scenario(), test.designGoals(), test.testCases(),
			workspaceFiles);
	}

	/**
	 * A prompt test that the contract author wrote as files in its draft directory is delivered as the draft holds it:
	 * at its directory there, keeping its declared assertions and example files and omitting the retired assertion.
	 * Each workspace fixture stays at its file in the draft, even a new one a link reaches in a shared directory.
	 * An executable fixture that delivery creates is executable.
	 * Delivery edits a recorded test's directory, creates any other directory and deletes omitted regular example files
	 * from the fork. It preserves a base-only example, a link, and a file outside the example tree.
	 *
	 * @throws IOException             if the fixture or delivery fails
	 * @throws ScenarioFormatException if a delivered values file cannot be read back
	 */
	@Test
	public void deliversPromptTestsFromTheDraft() throws IOException, ScenarioFormatException
	{
		// Requirement: R-C26
		// Requirement: R-L15
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			String editedScenario = RECORDED_SCENARIO.replace("Read `{{file}}`.", "Read `{{file}}` twice.");
			String recordedDraft = editedScenario.replace("## Assertions\n", """
				## Assertions

				### expected_outcome
				- tool: `reply-given`

				""");
			String createdScenario = RECORDED_SCENARIO.replace("# Release notes", "# Release dates");
			String repliesPath = "read/pass_same_day/replies.json";
			String evidencePath = "read/fail_missing_notes/project/notes.bin";
			Path editedReplies = EDITED_SCENARIO.resolveSibling(PromptTestFiles.EXAMPLES).resolve(repliesPath);
			Path createdEvidence = TESTS.resolve("release_dates").resolve(PromptTestFiles.EXAMPLES).resolve(evidencePath);
			Path obsoleteExample = editedReplies.resolveSibling("activity.json");
			Path baseOnlyExample = editedReplies.resolveSibling("base-only.txt");
			Path exampleLink = editedReplies.resolveSibling("legacy-link");
			Path otherTestFile = EDITED_SCENARIO.resolveSibling("notes.txt");
			String recordedReplies = "[[\"The agent read the file.\"]]\n";
			String revisedReplies = "[[\"The agent read {{file}} twice.\"]]\n";
			byte[] evidence = {0, -1, 10};
			WorkspaceFile shared = new WorkspaceFile("docs/{{file}}", "Release {{file}} fixes the installer.\n",
				PortablePaths.text(TESTS.resolve("shared/docs/{{file}}")));
			WorkspaceFile own = new WorkspaceFile("AGENTS.md", "Reply in one sentence.\n",
				PortablePaths.text(TESTS.resolve("release_dates/workspace/AGENTS.md")));
			WorkspaceFile script = new WorkspaceFile("run-tests.sh", "#!/bin/sh\n",
				PortablePaths.text(TESTS.resolve("release_dates/workspace/run-tests.sh")), false, false, true);
			Contract fixtureContract = ContractFixtures.contract();
			PromptTest first = fixtureContract.tests().getFirst();
			PromptTest second = fixtureContract.tests().get(1);
			List<PromptTest> promptTests = new ArrayList<>(fixtureContract.tests());
			promptTests.set(0, withDraft(first, List.of(PortablePaths.text(EDITED_SCENARIO)), List.of(shared),
				new PromptTest.Draft(EDITED_SCENARIO.getParent(), recordedDraft, Map.of(),
					Map.of(repliesPath, content(revisedReplies)), Set.of())));
			promptTests.set(1, withDraft(second, List.of(), List.of(own, script),
				new PromptTest.Draft(TESTS.resolve("release_dates"), createdScenario, Map.of(),
					Map.of(evidencePath, new FileContent(evidence)), Set.of())));
			Contract contract = new Contract(fixtureContract.requirements(), promptTests, fixtureContract.profiles(),
				fixtureContract.evaluator(), fixtureContract.limitations(),
				fixtureContract.minimumPassRate(), fixtureContract.salt());

			List<DeliveredTest> tests = DeliveredTest.of(contract, AddedTestCases.NONE, Path.of("rules/main.md")).
				subList(0, 2);
			requireThat(tests.stream().map(DeliveredTest::location).toList(), "locations").isEqualTo(List.of(
				new Location(EDITED_SCENARIO.getParent(), false), new Location(TESTS.resolve("release_dates"), true)));

			Fixture fixture = Fixture.create(template, cleanup).
				recordFile(EDITED_SCENARIO, RECORDED_SCENARIO.getBytes(UTF_8)).
				recordFile(editedReplies, recordedReplies.getBytes(UTF_8)).
				recordFile(obsoleteExample, "[]\n".getBytes(UTF_8)).
				recordFile(otherTestFile, "Keep these notes.\n".getBytes(UTF_8)).
				recordLink(exampleLink, editedReplies.getFileName().toString());
			Overlay candidate = fixture.candidate();
			Files.writeString(fixture.resolve(baseOnlyExample), "Added after the fork.\n", UTF_8);
			DeliveryResult result = fixture.delivery(fixture.store(), candidate, NO_HOOK,
				Map.of(EDITED_SCENARIO, content(RECORDED_SCENARIO), editedReplies, content(recordedReplies))).
				deliver(CAMPAIGN, request(candidate, Outcome.PROMPT_CERTIFIED), candidate, candidate, fixture.promptSources(),
					RECORD, tests);

			Delivered delivered = requireDelivered(result);
			requireThat(Files.notExists(fixture.resolve(obsoleteExample)), "obsoleteExampleRemoved").isTrue();
			requireThat(delivered.changes().stream().filter(Delete.class::isInstance).
				map(DeliveryChange::target).toList(), "deletedFiles").contains(obsoleteExample);
			requireThat(patchedPaths(delivered), "patchedPaths").contains(obsoleteExample);
			requireThat(delivered.baseOnlyChanges(), "baseOnlyChanges").contains(baseOnlyExample).
				doesNotContain(obsoleteExample);
			requireThat(read(fixture.resolve(baseOnlyExample)), "baseOnlyExample").isEqualTo("Added after the fork.\n");
			requireThat(Files.readSymbolicLink(fixture.resolve(exampleLink)), "exampleLink").
				isEqualTo(editedReplies.getFileName());
			requireThat(read(fixture.resolve(otherTestFile)), "otherTestFile").isEqualTo("Keep these notes.\n");
			requireThat(patchedPaths(delivered), "patchedPaths").contains(editedReplies).contains(createdEvidence);
			requireThat(read(fixture.resolve(EDITED_SCENARIO)), "editedScenario").isEqualTo(editedScenario);
			requireThat(read(fixture.resolve(TESTS.resolve("release_dates").resolve(PromptTestFiles.SCENARIO))),
				"createdScenario").isEqualTo(createdScenario);
			requireThat(read(fixture.resolve(editedReplies)), "editedReplies").isEqualTo(revisedReplies);
			requireThat(Files.readAllBytes(fixture.resolve(createdEvidence)), "createdEvidence").isEqualTo(evidence);
			requireThat(read(fixture.resolve(Path.of(shared.source()))), "shared").isEqualTo(shared.content());
			requireThat(Files.notExists(fixture.resolve(EDITED_SCENARIO.resolveSibling(PromptTestFiles.WORKSPACE))),
				"noOwnCopy").isTrue();
			requireThat(read(fixture.resolve(Path.of(own.source()))), "own").isEqualTo(own.content());
			requireThat(PortableFiles.isExecutable(fixture.resolve(Path.of(own.source()))), "ownExecutable").isFalse();
			Path deliveredScript = fixture.resolve(Path.of(script.source()));
			requireThat(read(deliveredScript), "script").isEqualTo(script.content());
			requireThat(PortableFiles.isExecutable(deliveredScript), "scriptExecutable").
				isEqualTo(PortableFiles.hasModes(deliveredScript));
			try (Reader in = Files.newBufferedReader(fixture.resolve(EDITED_SCENARIO.resolveSibling(ValuesFile.NAME)),
				UTF_8))
			{
				requireThat(ValuesFile.read(JSON, in, ValuesFile.NAME), "testCases").isEqualTo(first.allTestCases());
			}
		}
	}

	/**
	 * Delivery records the empty example directories of a draft in {@value ExamplesFile#NAME}, so that a checkout that
	 * holds only the delivered files reads them back. Rendering the reloaded examples keeps an explicitly empty
	 * {@code initial/} or {@code project/} and applies the defaults only to the omitted ones. The file reaches neither
	 * the example evidence nor a staged trial project.
	 *
	 * @throws IOException             if the fixture, delivery or rendering fails
	 * @throws ScenarioFormatException if the delivered prompt test cannot be read back
	 */
	@Test
	public void emptyExampleDirectoriesSurviveCheckout() throws IOException, ScenarioFormatException
	{
		// Requirement: R-L14
		// Requirement: R-L15
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path testDirectory = TESTS.resolve("plain_list");
			Contract fixtureContract = ContractFixtures.contract();
			List<PromptTest> promptTests = new ArrayList<>(fixtureContract.tests());
			promptTests.set(1, withDraft(fixtureContract.tests().get(1), List.of(), List.of(),
				new PromptTest.Draft(testDirectory, LIST_SCENARIO, Map.of(),
					Map.of("listed/pass_colors/replies.json", content("[[\"Three {{kind}}: red, green, blue.\"]]\n")),
					Set.of("listed/pass_colors/initial", "listed/fail_missing_items/project", "listed/pass_fruits"))));
			Contract contract = new Contract(fixtureContract.requirements(), promptTests, fixtureContract.profiles(),
				fixtureContract.evaluator(), fixtureContract.limitations(), fixtureContract.minimumPassRate(),
				fixtureContract.salt());
			List<DeliveredTest> tests = DeliveredTest.of(contract, AddedTestCases.NONE, Path.of("rules/main.md")).
				subList(1, 2);
			requireThat(tests.getFirst().location(), "location").isEqualTo(new Location(testDirectory, true));

			Fixture fixture = Fixture.create(template, cleanup);
			Overlay candidate = fixture.candidate();
			Delivered delivered = requireDelivered(fixture.delivery(fixture.store(), candidate, NO_HOOK).
				deliver(CAMPAIGN, request(candidate, Outcome.PROMPT_CERTIFIED), candidate, candidate, fixture.promptSources(),
					RECORD, tests));
			Path examplesFile = testDirectory.resolve(ExamplesFile.NAME);
			requireThat(patchedPaths(delivered), "patchedPaths").contains(examplesFile);
			requireThat(JSON.readTree(read(fixture.resolve(examplesFile))), "examplesFile").isEqualTo(JSON.readTree("""
				{
				  "format_version": 1,
				  "empty_directories": ["listed/fail_missing_items/project", "listed/pass_colors/initial",
				    "listed/pass_fruits"]
				}"""));

			Path checkout = cleanup.add(Files.createTempDirectory("cat-checkout-"));
			FileTrees.copy(fixture.resolve(testDirectory), checkout);
			deleteEmptyDirectories(checkout);
			requireThat(Files.exists(checkout.resolve("examples/listed/pass_colors/initial")), "checkedOutInitial").
				isFalse();
			PromptTestFiles files = PromptTestFiles.read(JSON, checkout, checkout, checkout);
			requireThat(files.exampleSources().keySet(), "exampleSources").
				isEqualTo(Set.of("listed/pass_colors/replies.json"));

			TestCase testCase = ContractFixtures.plainList("colors");
			Path staged = cleanup.add(Files.createTempDirectory("cat-staged-"));
			Files.writeString(staged.resolve("notes.txt"), "Staged notes.\n", UTF_8);
			RecordedTrial colors = render(files, "listed/pass_colors", testCase, staged, cleanup);
			requireThat(colors.replies(), "colors.replies()").isEqualTo(List.of(List.of("Three colors: red, green, blue.")));
			requireEmptyDirectory(colors.initialProject(), "colors.initialProject()");
			requireThat(colors.effects(), "colors.effects()").isEqualTo(colors.initialProject());

			RecordedTrial missing = render(files, "listed/fail_missing_items", testCase, staged, cleanup);
			requireThat(missing.initialProject(), "missing.initialProject()").isEqualTo(staged);
			requireEmptyDirectory(missing.effects(), "missing.effects()");

			RecordedTrial fruits = render(files, "listed/pass_fruits", testCase, staged, cleanup);
			requireThat(fruits.initialProject(), "fruits.initialProject()").isEqualTo(staged);
			requireThat(fruits.effects(), "fruits.effects()").isEqualTo(staged);

			Set<Path> excluded = PromptTestLocations.excluded(contract, Path.of("rules/main.md"), fixture.base());
			requireThat(excluded.stream().anyMatch(examplesFile::startsWith), "examplesFileExcluded").isTrue();
		}
	}

	/**
	 * Delivery writes {@value ExamplesFile#NAME} only for a draft that has an empty example directory, and a revision
	 * that leaves none removes the recorded file through the delivery journal.
	 *
	 * @throws IOException if the fixture or delivery fails
	 */
	@Test
	public void examplesFileFollowsEmptyDirectories() throws IOException
	{
		// Requirement: R-L14
		// Requirement: R-L15
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path editedDirectory = EDITED_SCENARIO.getParent();
			Path staleFile = editedDirectory.resolve(ExamplesFile.NAME);
			Path createdDirectory = TESTS.resolve("plain_list");
			Contract fixtureContract = ContractFixtures.contract();
			List<PromptTest> promptTests = new ArrayList<>(fixtureContract.tests());
			promptTests.set(0, withDraft(fixtureContract.tests().getFirst(), List.of(PortablePaths.text(EDITED_SCENARIO)),
				List.of(), new PromptTest.Draft(editedDirectory, RECORDED_SCENARIO, Map.of(),
					Map.of("read/pass_same_day/replies.json", content("[[\"The agent read the file.\"]]\n"),
						"read/fail_missing_notes/project/notes.txt", content("Old notes.\n")), Set.of())));
			promptTests.set(1, withDraft(fixtureContract.tests().get(1), List.of(), List.of(),
				new PromptTest.Draft(createdDirectory, LIST_SCENARIO, Map.of(),
					Map.of("listed/pass_colors/replies.json", content("[[\"Red, green and blue.\"]]\n")),
					Set.of("listed/pass_colors"))));
			Contract contract = new Contract(fixtureContract.requirements(), promptTests, fixtureContract.profiles(),
				fixtureContract.evaluator(), fixtureContract.limitations(), fixtureContract.minimumPassRate(),
				fixtureContract.salt());
			List<DeliveredTest> tests = DeliveredTest.of(contract, AddedTestCases.NONE, Path.of("rules/main.md")).
				subList(0, 2);
			requireThat(tests.stream().map(DeliveredTest::location).toList(), "locations").isEqualTo(List.of(
				new Location(editedDirectory, false), new Location(createdDirectory, true)));

			Fixture fixture = Fixture.create(template, cleanup).
				recordFile(EDITED_SCENARIO, RECORDED_SCENARIO.getBytes(UTF_8)).
				recordFile(editedDirectory.resolve("examples/read/pass_same_day/replies.json"),
					"[[\"The agent read the file.\"]]\n".getBytes(UTF_8)).
				recordFile(staleFile, "{\"format_version\": 1, \"empty_directories\": [\"read/fail_missing_notes/project\"]}\n".
					getBytes(UTF_8));
			Overlay candidate = fixture.candidate();
			Delivered delivered = requireDelivered(fixture.delivery(fixture.store(), candidate, NO_HOOK,
				Map.of(EDITED_SCENARIO, content(RECORDED_SCENARIO))).
				deliver(CAMPAIGN, request(candidate, Outcome.PROMPT_CERTIFIED), candidate, candidate, fixture.promptSources(),
					RECORD, tests));

			requireThat(Files.notExists(fixture.resolve(staleFile)), "staleFileRemoved").isTrue();
			requireThat(delivered.changes().stream().filter(Delete.class::isInstance).
				map(DeliveryChange::target).toList(), "deletedFiles").contains(staleFile);
			requireThat(read(fixture.resolve(editedDirectory.resolve("examples/read/fail_missing_notes/project/notes.txt"))),
				"notes").isEqualTo("Old notes.\n");
			requireThat(Files.exists(fixture.resolve(createdDirectory.resolve("examples/listed/pass_colors/replies.json"))),
				"createdReplies").isTrue();
			requireThat(Files.notExists(fixture.resolve(createdDirectory.resolve(ExamplesFile.NAME))),
				"noExamplesFile").isTrue();
		}
	}

	/**
	 * Renders one example of a prompt test as the evaluator would see it.
	 *
	 * @param files    the prompt test's files
	 * @param example  the example's directory relative to {@value PromptTestFiles#EXAMPLES}
	 * @param testCase the case that supplies the placeholder values
	 * @param staged   the default initial project
	 * @param cleanup  removes the scratch directory
	 * @return the rendered example
	 * @throws IOException if the example cannot be rendered
	 */
	private static RecordedTrial render(PromptTestFiles files, String example, TestCase testCase, Path staged,
		TemporaryDirectories cleanup) throws IOException
	{
		String prefix = example + "/";
		Map<String, Path> sources = new HashMap<>();
		for (Entry<String, Path> source : files.exampleSources().entrySet())
		{
			if (source.getKey().startsWith(prefix))
				sources.put(source.getKey().substring(prefix.length()), source.getValue());
		}
		Set<String> directories = new HashSet<>();
		for (String directory : files.exampleDirectories())
		{
			if (directory.startsWith(prefix))
				directories.add(directory.substring(prefix.length()));
		}
		Path scratch = cleanup.add(Files.createTempDirectory("cat-example-"));
		return AssertionExamples.render(JSON, files.scenario().turns().size(), testCase, sources, directories, staged,
			scratch);
	}

	/**
	 * Requires a directory that exists and holds no entry.
	 *
	 * @param directory the directory
	 * @param name      the name of the value in a failure
	 * @throws IOException if the directory cannot be listed
	 */
	private static void requireEmptyDirectory(Path directory, String name) throws IOException
	{
		try (Stream<Path> entries = Files.list(directory))
		{
			requireThat(entries.toList(), name).isEmpty();
		}
	}

	/**
	 * Deletes every empty directory below a directory, as a checkout that holds only files leaves them out.
	 *
	 * @param root the directory
	 * @throws IOException if a directory cannot be listed or deleted
	 */
	private static void deleteEmptyDirectories(Path root) throws IOException
	{
		List<Path> directories;
		try (Stream<Path> paths = Files.walk(root))
		{
			directories = paths.filter(path -> !path.equals(root) && Files.isDirectory(path)).
				sorted(Comparator.reverseOrder()).toList();
		}
		for (Path directory : directories)
		{
			boolean empty;
			try (Stream<Path> entries = Files.list(directory))
			{
				empty = entries.findAny().isEmpty();
			}
			if (empty)
				Files.delete(directory);
		}
	}

	/**
	 * Returns combinations that conflict on an example that the draft updates or removes.
	 *
	 * @return whether the draft removes the file and whether the competing edit is in the base
	 */
	@DataProvider(name = "conflictingExampleEdits")
	public static Object[][] conflictingExampleEdits()
	{
		return new Object[][]
			{
				{false, true},
				{true, true},
				{true, false}
			};
	}

	/**
	 * A competing edit to a file whose draft edits or removes it stops delivery before any file or journal is written.
	 *
	 * @param removeExample whether the draft omits the example
	 * @param editBase      whether the competing edit is in the base or the candidate
	 * @throws IOException if the fixture or delivery fails
	 */
	@Test(dataProvider = "conflictingExampleEdits")
	public void exampleConflictStopsBeforeAnyWrite(boolean removeExample, boolean editBase) throws IOException
	{
		// Requirement: R-L15
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			String repliesPath = "read/pass_same_day/replies.json";
			Path repliesFile = EDITED_SCENARIO.resolveSibling(PromptTestFiles.EXAMPLES).resolve(repliesPath);
			String revisedReplies = "[[\"The agent read {{file}} twice.\"]]\n";
			String editedScenario = RECORDED_SCENARIO.replace("Read `{{file}}`.", "Read `{{file}}` twice.");
			String confirmedPath = repliesPath;
			if (removeExample)
				confirmedPath = "read/pass_crosses_midnight/replies.json";
			PromptTest.Draft draft = new PromptTest.Draft(EDITED_SCENARIO.getParent(), editedScenario, Map.of(),
				Map.of(confirmedPath, content(revisedReplies)), Set.of());
			Contract fixtureContract = ContractFixtures.contract();
			List<PromptTest> promptTests = new ArrayList<>(fixtureContract.tests());
			promptTests.set(0, withDraft(promptTests.getFirst(), List.of(PortablePaths.text(EDITED_SCENARIO)), List.of(),
				draft));
			Contract contract = new Contract(fixtureContract.requirements(), promptTests, fixtureContract.profiles(),
				fixtureContract.evaluator(), fixtureContract.limitations(), fixtureContract.minimumPassRate(),
				fixtureContract.salt());
			DeliveredTest test = DeliveredTest.of(contract, AddedTestCases.NONE, Path.of("rules/main.md")).getFirst();
			String recordedReplies = "[[\"The agent read the file.\"]]\n";
			Fixture fixture = Fixture.create(template, cleanup).
				recordFile(EDITED_SCENARIO, RECORDED_SCENARIO.getBytes(UTF_8)).
				recordFile(repliesFile, recordedReplies.getBytes(UTF_8));
			Overlay candidate = fixture.candidate();
			String userReplies = "[[\"The agent skimmed the file.\"]]\n";
			if (editBase)
				Files.writeString(fixture.resolve(repliesFile), userReplies, UTF_8);
			else
				candidate = candidate.write(repliesFile, content(userReplies), fixture.recordedPermissions(repliesFile));
			CampaignStore store = fixture.store();
			List<DeliveryChange> writes = new ArrayList<>();

			DeliveryResult result = fixture.delivery(store, candidate, writes::add,
				Map.of(EDITED_SCENARIO, content(RECORDED_SCENARIO), repliesFile, content(recordedReplies))).
				deliver(CAMPAIGN, request(candidate, Outcome.PROMPT_CERTIFIED), candidate, candidate, fixture.promptSources(),
					RECORD, List.of(test));

			requireThat(result, "result").isEqualTo(new Conflicted(List.of(
				new DeliveryConflict(DeliveryConflict.Kind.BOTH_CHANGED, repliesFile, repliesFile))));
			requireThat(writes, "writes").isEmpty();
			requireThat(store.loadJournal(CAMPAIGN), "journal").isEmpty();
			String expectedReplies = recordedReplies;
			if (editBase)
				expectedReplies = userReplies;
			requireThat(read(fixture.resolve(repliesFile)), "replies").isEqualTo(expectedReplies);
			requireThat(read(fixture.resolve(EDITED_SCENARIO)), "scenario").isEqualTo(RECORDED_SCENARIO);
		}
	}

	/**
	 * A prompt test that the contract author wrote as files in its draft directory keeps the links of its
	 * {@value PromptTestFiles#WORKSPACE} directory: a link to another entry of the directory and a link to a shared
	 * file are delivered as links with their targets, and a file that the draft holds where the recorded test has a
	 * link replaces the link without changing the link's target. An older draft has no example membership and
	 * leaves the recorded example alone.
	 *
	 * @throws IOException if the fixture or delivery fails
	 */
	@Test
	public void deliversLinksOfDraftTests() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path sharedGuide = TESTS.resolve("shared/docs/guide.md");
			Path editedWorkspace = EDITED_SCENARIO.resolveSibling(PromptTestFiles.WORKSPACE);
			Path createdWorkspace = TESTS.resolve("release_dates").resolve(PromptTestFiles.WORKSPACE);
			Path legacyExample = EDITED_SCENARIO.resolveSibling(PromptTestFiles.EXAMPLES).
				resolve("read/pass_same_day/replies.json");
			Fixture fixture = Fixture.create(template, cleanup).
				recordFile(sharedGuide, "Guide\n".getBytes(UTF_8)).
				recordLink(editedWorkspace.resolve("notes.md"), "../../shared/docs/guide.md").
				recordFile(legacyExample, "[]\n".getBytes(UTF_8)).
				recordFile(EDITED_SCENARIO, RECORDED_SCENARIO.getBytes(UTF_8));
			String editedScenario = RECORDED_SCENARIO.replace("Read `{{file}}`.", "Read `{{file}}` twice.");
			String createdScenario = RECORDED_SCENARIO.replace("# Release notes", "# Release dates");
			WorkspaceFile notes = new WorkspaceFile("notes.md", "Edited guide\n",
				PortablePaths.text(editedWorkspace.resolve("notes.md")));
			WorkspaceFile agents = new WorkspaceFile("AGENTS.md", "Reply briefly.\n",
				PortablePaths.text(createdWorkspace.resolve("AGENTS.md")));
			WorkspaceFile guide = new WorkspaceFile("guide.md", "Guide\n", PortablePaths.text(sharedGuide));
			WorkspaceFile latest = new WorkspaceFile("latest.md", "AGENTS.md",
				PortablePaths.text(createdWorkspace.resolve("latest.md")), true);
			Contract fixtureContract = ContractFixtures.contract();
			List<PromptTest> promptTests = new ArrayList<>(fixtureContract.tests());
			promptTests.set(0, withDraft(fixtureContract.tests().getFirst(), List.of(PortablePaths.text(EDITED_SCENARIO)),
				List.of(notes), new PromptTest.Draft(EDITED_SCENARIO.getParent(), editedScenario, Map.of())));
			promptTests.set(1, withDraft(fixtureContract.tests().get(1), List.of(), List.of(agents, guide, latest),
				new PromptTest.Draft(TESTS.resolve("release_dates"), createdScenario,
					Map.of("guide.md", "../../shared/docs/guide.md"))));
			Contract contract = new Contract(fixtureContract.requirements(), promptTests, fixtureContract.profiles(),
				fixtureContract.evaluator(), fixtureContract.limitations(),
				fixtureContract.minimumPassRate(), fixtureContract.salt());
			List<DeliveredTest> tests = DeliveredTest.of(contract, AddedTestCases.NONE, Path.of("rules/main.md")).
				subList(0, 2);

			Overlay candidate = fixture.candidate();
			DeliveryResult result = fixture.delivery(fixture.store(), candidate, NO_HOOK,
				recordedScenario()).
				deliver(CAMPAIGN, request(candidate, Outcome.PROMPT_CERTIFIED), candidate, candidate, fixture.promptSources(),
					RECORD, tests);

			requireDelivered(result);
			Path ownNotes = fixture.resolve(editedWorkspace.resolve("notes.md"));
			requireThat(Files.isSymbolicLink(ownNotes), "notesIsLink").isFalse();
			requireThat(read(ownNotes), "notes").isEqualTo(notes.content());
			requireThat(read(fixture.resolve(sharedGuide)), "sharedGuide").isEqualTo("Guide\n");
			requireThat(Files.readSymbolicLink(fixture.resolve(createdWorkspace.resolve("latest.md"))), "latest").
				isEqualTo(Path.of("AGENTS.md"));
			requireThat(Files.readSymbolicLink(fixture.resolve(createdWorkspace.resolve("guide.md"))), "guide").
				isEqualTo(Path.of("../../shared/docs/guide.md"));
			requireThat(read(fixture.resolve(createdWorkspace.resolve("guide.md"))), "throughGuide").
				isEqualTo("Guide\n");
			requireThat(Files.notExists(fixture.resolve(createdWorkspace.resolveSibling(PromptTestFiles.EXAMPLES))),
				"examplesAbsent").isTrue();
			requireThat(read(fixture.resolve(legacyExample)), "legacyExample").isEqualTo("[]\n");
		}
	}

	/**
	 * A shared file that the draft of a prompt test changes is delivered as a copy in that test's
	 * {@value PromptTestFiles#WORKSPACE} directory, so the shared file that other prompt tests read stays as it was: a
	 * link to a changed file becomes the changed file, and a link to a directory that holds a changed file becomes a
	 * directory of copies of the files that the test reads through it.
	 *
	 * @throws IOException if the fixture or delivery fails
	 */
	@Test
	public void deliversChangedSharedFilesAsCopies() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path shared = TESTS.resolve("shared");
			Path workspace = EDITED_SCENARIO.resolveSibling(PromptTestFiles.WORKSPACE);
			Fixture fixture = Fixture.create(template, cleanup).
				recordFile(shared.resolve("AGENTS.md"), "Reply in one sentence.\n".getBytes(UTF_8)).
				recordFile(shared.resolve("logs/a.log"), "a1\n".getBytes(UTF_8)).
				recordFile(shared.resolve("logs/b.log"), "b1\n".getBytes(UTF_8)).
				recordLink(workspace.resolve("AGENTS.md"), "../../shared/AGENTS.md").
				recordLink(workspace.resolve("logs"), "../../shared/logs").
				recordFile(EDITED_SCENARIO, RECORDED_SCENARIO.getBytes(UTF_8));
			String editedScenario = RECORDED_SCENARIO.replace("Read `{{file}}`.", "Read `{{file}}` twice.");
			List<WorkspaceFile> workspaceFiles = List.of(
				new WorkspaceFile("AGENTS.md", "Reply in two sentences.\n", PortablePaths.text(shared.resolve("AGENTS.md"))),
				new WorkspaceFile("logs/a.log", "a2\n", PortablePaths.text(shared.resolve("logs/a.log"))),
				new WorkspaceFile("logs/b.log", "b1\n", PortablePaths.text(shared.resolve("logs/b.log"))));
			Contract fixtureContract = ContractFixtures.contract();
			List<PromptTest> promptTests = new ArrayList<>(fixtureContract.tests());
			promptTests.set(0, withDraft(fixtureContract.tests().getFirst(), List.of(PortablePaths.text(EDITED_SCENARIO)),
				workspaceFiles, new PromptTest.Draft(EDITED_SCENARIO.getParent(), editedScenario,
					Map.of("AGENTS.md", "../../shared/AGENTS.md", "logs", "../../shared/logs"))));
			Contract contract = new Contract(fixtureContract.requirements(), promptTests, fixtureContract.profiles(),
				fixtureContract.evaluator(), fixtureContract.limitations(),
				fixtureContract.minimumPassRate(), fixtureContract.salt());
			List<DeliveredTest> tests = DeliveredTest.of(contract, AddedTestCases.NONE, Path.of("rules/main.md")).
				subList(0, 1);

			Overlay candidate = fixture.candidate();
			DeliveryResult result = fixture.delivery(fixture.store(), candidate, NO_HOOK,
				recordedScenario()).
				deliver(CAMPAIGN, request(candidate, Outcome.PROMPT_CERTIFIED), candidate, candidate, fixture.promptSources(),
					RECORD, tests);

			requireDelivered(result);
			requireThat(read(fixture.resolve(shared.resolve("AGENTS.md"))), "sharedAgents").
				isEqualTo("Reply in one sentence.\n");
			requireThat(read(fixture.resolve(shared.resolve("logs/a.log"))), "sharedA").isEqualTo("a1\n");
			Path agents = fixture.resolve(workspace.resolve("AGENTS.md"));
			requireThat(Files.isSymbolicLink(agents), "agentsIsLink").isFalse();
			requireThat(read(agents), "agents").isEqualTo("Reply in two sentences.\n");
			Path logs = fixture.resolve(workspace.resolve("logs"));
			requireThat(Files.isSymbolicLink(logs), "logsIsLink").isFalse();
			requireThat(read(logs.resolve("a.log")), "a").isEqualTo("a2\n");
			requireThat(read(logs.resolve("b.log")), "b").isEqualTo("b1\n");
		}
	}

	/**
	 * A draft that changes only the execute bit of a file that a link outside its {@value PromptTestFiles#WORKSPACE}
	 * reaches leaves the shared file's mode, and gives the workspace a copy with the draft's mode instead. A file system
	 * without POSIX permissions records no execute bits, so the links stay there.
	 *
	 * @throws IOException if the fixture or delivery fails
	 */
	@Test
	public void copiesSharedFilesWithChangedModes() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path shared = TESTS.resolve("shared");
			Path workspace = EDITED_SCENARIO.resolveSibling(PromptTestFiles.WORKSPACE);
			Path stopped = shared.resolve("stopped.sh");
			Path started = shared.resolve("started.sh");
			Path kept = shared.resolve("kept.sh");
			Path tool = shared.resolve("tools/tool.sh");
			String script = "#!/bin/sh\n";
			Fixture fixture = Fixture.create(template, cleanup).
				recordFile(stopped, script.getBytes(UTF_8)).
				recordFile(started, script.getBytes(UTF_8)).
				recordFile(kept, script.getBytes(UTF_8)).
				recordFile(tool, script.getBytes(UTF_8));
			for (Path file : List.of(stopped, tool))
				PortableFiles.makeExecutable(fixture.resolve(file));
			// Only the owner may run this one, although the group and others may read it
			if (PortableFiles.hasModes(fixture.resolve(kept)))
			{
				Set<PosixFilePermission> ownerOnly = EnumSet.copyOf(PortableFiles.mode(fixture.resolve(kept)));
				ownerOnly.add(PosixFilePermission.OWNER_EXECUTE);
				PortableFiles.setMode(fixture.resolve(kept), ownerOnly);
			}
			fixture = fixture.
				recordLink(workspace.resolve("stopped.sh"), "../../shared/stopped.sh").
				recordLink(workspace.resolve("started.sh"), "../../shared/started.sh").
				recordLink(workspace.resolve("kept.sh"), "../../shared/kept.sh").
				recordLink(workspace.resolve("tools"), "../../shared/tools").
				recordFile(EDITED_SCENARIO, RECORDED_SCENARIO.getBytes(UTF_8));
			List<Path> sharedFiles = List.of(stopped, started, kept, tool);
			List<Set<PosixFilePermission>> modes = new ArrayList<>();
			for (Path file : sharedFiles)
				modes.add(PortableFiles.mode(fixture.resolve(file)));
			List<WorkspaceFile> workspaceFiles = List.of(
				new WorkspaceFile("stopped.sh", script, PortablePaths.text(stopped), false, false, false, true),
				new WorkspaceFile("started.sh", script, PortablePaths.text(started), false, false, true),
				new WorkspaceFile("kept.sh", script, PortablePaths.text(kept), false, false, true),
				new WorkspaceFile("tools/tool.sh", script, PortablePaths.text(tool), false, false, false, true));
			DeliveredTest test = promptTest("release_notes", false);
			test = new DeliveredTest(test.id(), test.location(), test.scenario(), test.designGoals(), test.testCases(),
				workspaceFiles, Optional.of(new PromptTest.Draft(EDITED_SCENARIO.getParent(), RECORDED_SCENARIO,
					Map.of("stopped.sh", "../../shared/stopped.sh", "started.sh", "../../shared/started.sh", "kept.sh",
						"../../shared/kept.sh", "tools", "../../shared/tools"),
					Map.of(), Set.of())));
			Overlay candidate = fixture.candidate();

			DeliveryResult result = fixture.delivery(fixture.store(), candidate, NO_HOOK, recordedScenario()).
				deliver(CAMPAIGN, request(candidate, Outcome.PROMPT_CERTIFIED), candidate, candidate, fixture.promptSources(),
					RECORD, List.of(test));

			requireDelivered(result);
			for (int i = 0; i < sharedFiles.size(); ++i)
			{
				requireThat(PortableFiles.mode(fixture.resolve(sharedFiles.get(i))), "sharedMode").
					withContext(sharedFiles.get(i), "file").isEqualTo(modes.get(i));
			}
			boolean hasModes = PortableFiles.hasModes(fixture.resolve(shared));
			requireThat(Files.isSymbolicLink(fixture.resolve(workspace.resolve("kept.sh"))), "keptIsLink").isTrue();
			for (String name : List.of("stopped.sh", "started.sh", "tools"))
			{
				requireThat(Files.isSymbolicLink(fixture.resolve(workspace.resolve(name))), "isLink").
					withContext(name, "name").isEqualTo(!hasModes);
			}
			if (hasModes)
			{
				requireThat(PortableFiles.isExecutable(fixture.resolve(workspace.resolve("stopped.sh"))), "stopped").
					isFalse();
				requireThat(PortableFiles.isExecutable(fixture.resolve(workspace.resolve("started.sh"))), "started").
					isTrue();
				requireThat(PortableFiles.isExecutable(fixture.resolve(workspace.resolve("tools/tool.sh"))), "tool").
					isFalse();
			}
		}
	}

	/**
	 * Trials run a stub program executable whatever its file records, so a draft that changes nothing in a shared stub
	 * that is not executable leaves the link to it in the stub directory, and the shared file's mode.
	 *
	 * @throws IOException if the fixture or delivery fails
	 */
	@Test
	public void keepsUnchangedSharedStubsLinked() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path shared = TESTS.resolve("shared/run");
			Path link = EDITED_SCENARIO.resolveSibling(PromptTestFiles.WORKSPACE).resolve("bin/run");
			String script = "#!/bin/sh\n";
			Fixture fixture = Fixture.create(template, cleanup).
				recordFile(shared, script.getBytes(UTF_8)).
				recordLink(link, "../../../shared/run").
				recordFile(EDITED_SCENARIO, RECORDED_SCENARIO.getBytes(UTF_8));
			boolean executable = PortableFiles.isExecutable(fixture.resolve(shared));
			DeliveredTest test = promptTest("release_notes", false);
			Scenario scenario = test.scenario();
			test = new DeliveredTest(test.id(), test.location(), new Scenario(scenario.variables(), scenario.turns(),
				scenario.expectedBehavior(), scenario.assertions(), Optional.of("bin")), test.designGoals(),
				test.testCases(), List.of(new WorkspaceFile("bin/run", script, PortablePaths.text(shared))), Optional.of(
				new PromptTest.Draft(EDITED_SCENARIO.getParent(), RECORDED_SCENARIO,
					Map.of("bin/run", "../../../shared/run"), Map.of(), Set.of())));
			Overlay candidate = fixture.candidate();

			DeliveryResult result = fixture.delivery(fixture.store(), candidate, NO_HOOK, recordedScenario()).
				deliver(CAMPAIGN, request(candidate, Outcome.PROMPT_CERTIFIED), candidate, candidate, fixture.promptSources(),
					RECORD, List.of(test));

			requireDelivered(result);
			requireThat(Files.isSymbolicLink(fixture.resolve(link)), "isLink").isTrue();
			requireThat(PortableFiles.isExecutable(fixture.resolve(shared)), "executable").isEqualTo(executable);
		}
	}

	/**
	 * A contract stored before contracts stated executability does not say that its draft removed an execute bit, so
	 * delivery leaves a recorded executable file's mode, and a link to a shared one.
	 *
	 * @throws IOException if the fixture or delivery fails
	 */
	@Test
	public void keepsBitsThatNoContractStates() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path workspace = EDITED_SCENARIO.resolveSibling(PromptTestFiles.WORKSPACE);
			Path own = workspace.resolve("run.sh");
			Path shared = TESTS.resolve("shared/tool.sh");
			String script = "#!/bin/sh\n";
			Fixture fixture = Fixture.create(template, cleanup).
				recordFile(own, script.getBytes(UTF_8)).
				recordFile(shared, script.getBytes(UTF_8));
			for (Path file : List.of(own, shared))
				PortableFiles.makeExecutable(fixture.resolve(file));
			fixture = fixture.
				recordLink(workspace.resolve("tool.sh"), "../../shared/tool.sh").
				recordFile(EDITED_SCENARIO, RECORDED_SCENARIO.getBytes(UTF_8));
			Set<PosixFilePermission> ownMode = PortableFiles.mode(fixture.resolve(own));
			DeliveredTest test = promptTest("release_notes", false);
			test = new DeliveredTest(test.id(), test.location(), test.scenario(), test.designGoals(), test.testCases(),
				List.of(new WorkspaceFile("run.sh", script, PortablePaths.text(own)),
					new WorkspaceFile("tool.sh", script, PortablePaths.text(shared))), Optional.of(
				new PromptTest.Draft(EDITED_SCENARIO.getParent(), RECORDED_SCENARIO,
					Map.of("tool.sh", "../../shared/tool.sh"), Map.of(), Set.of())));
			Overlay candidate = fixture.candidate();

			DeliveryResult result = fixture.delivery(fixture.store(), candidate, NO_HOOK, recordedScenario()).
				deliver(CAMPAIGN, request(candidate, Outcome.PROMPT_CERTIFIED), candidate, candidate, fixture.promptSources(),
					RECORD, List.of(test));

			requireDelivered(result);
			requireThat(PortableFiles.mode(fixture.resolve(own)), "ownMode").isEqualTo(ownMode);
			requireThat(Files.isSymbolicLink(fixture.resolve(workspace.resolve("tool.sh"))), "isLink").isTrue();
		}
	}

	/**
	 * Returns a prompt test that the contract author wrote as files in its draft directory.
	 *
	 * @param test                a prompt test
	 * @param regressionScenarios the recorded scenarios that the test keeps
	 * @param workspaceFiles      the test's workspace files, each naming its file in the draft directory
	 * @param draft               the test's directory in the draft directory
	 * @return {@code test} with the draft
	 */
	private static PromptTest withDraft(PromptTest test, List<String> regressionScenarios,
		List<WorkspaceFile> workspaceFiles, PromptTest.Draft draft)
	{
		return new PromptTest(test.id(), test.riskRank(), test.requirementIds(), test.absentTriggers(),
			test.applicability(), test.turns(), test.timeLimit(), test.expectedBehaviour(), test.uncoveredInteractions(),
			test.variables(), test.committedTestCases(), test.testCases(), test.assertions(), regressionScenarios,
			workspaceFiles, Optional.of(draft));
	}

	/**
	 * When the user keeps the incumbent, delivery writes the prompt tests alone, with the history's
	 * {@code incumbent kept} entry: the result carries no label, no prompt source changes, and the files that the
	 * rejected candidate changed keep their forked content.
	 *
	 * @throws IOException             if the fixture or delivery fails
	 * @throws ScenarioFormatException if a written file cannot be read back
	 */
	@Test
	public void keptIncumbentDeliversPromptTestsAlone() throws IOException, ScenarioFormatException
	{
		// Requirement: R-W11
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = Fixture.create(template, cleanup).
				recordFile(EDITED_SCENARIO, RECORDED_SCENARIO.getBytes(UTF_8));
			Overlay candidate = fixture.candidate();
			DeliveredTest created = promptTest("created_summary", true);
			DeliveredTest edited = promptTest("release_notes", false);

			DeliveryResult result = fixture.delivery(fixture.store(), candidate, NO_HOOK, recordedScenario()).
				deliver(CAMPAIGN, null, Overlay.of(fixture.fork()), candidate, fixture.promptSources(),
					entry(DeliveryLabel.INCUMBENT_KEPT), List.of(created, edited));

			Delivered delivered = requireDelivered(result);
			requireThat(delivered.label(), "label").isNull();
			requireThat(delivered.baseOnlyChanges(), "baseOnlyChanges").isEmpty();
			requireThat(delivered.baseOnlyPromptSourceChanges(), "baseOnlyPromptSourceChanges").isEmpty();
			requirePromptTestDelivered(fixture, created);
			requirePromptTestDelivered(fixture, edited);
			requireThat(read(fixture.resolve(Path.of("rules/main.md"))), "main.md").isEqualTo("main v1\n");
			requireThat(fixture.resolve(Path.of("rules/old.md")), "old.md").isRegularFile();
			requireThat(Files.notExists(fixture.resolve(Path.of("rules/new.md"))), "newIsAbsent").isTrue();
			requireThat(history(fixture).entries(), "entries").isEqualTo(List.of(entry(DeliveryLabel.INCUMBENT_KEPT)));
		}
	}

	/**
	 * Returns each delivery that is prompt not certified.
	 *
	 * @return the label of each delivery
	 */
	@DataProvider
	public static Object[][] uncertifiedDeliveries()
	{
		return new Object[][]
			{
				{DeliveryLabel.IMPROVED_PROMPT_NOT_CERTIFIED},
				{DeliveryLabel.PROMPT_NOT_CERTIFIED},
				{DeliveryLabel.INCUMBENT_KEPT}
			};
	}

	/**
	 * An improvement kept without prompt certification, an explicitly accepted prompt-uncertified candidate and a kept
	 * incumbent each append their labelled entry after an earlier prompt certification of the same target: the history
	 * holds the earlier record unchanged, followed by the entry, which reads back with its label, and the history file is
	 * in the delivered diff.
	 *
	 * @param label the label of the delivery
	 * @throws IOException if the fixture or delivery fails
	 */
	@Test(dataProvider = "uncertifiedDeliveries")
	public void uncertifiedDeliveryAppendsLabelledEntry(DeliveryLabel label) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			byte[] earlier = new PromptCertificationHistoryJson(JSON).write(
			PromptCertificationHistory.EMPTY.appended(record(3)));
			Fixture fixture = Fixture.create(template, cleanup).recordFile(RECORD_FILE, earlier);
			Overlay candidate = fixture.candidate();
			DeliveryRequest request = null;
			Overlay selected = Overlay.of(fixture.fork());
			if (label == DeliveryLabel.IMPROVED_PROMPT_NOT_CERTIFIED)
			{
				request = request(candidate, Outcome.IMPROVED_PROMPT_NOT_CERTIFIED);
				selected = candidate;
			}
			else if (label == DeliveryLabel.PROMPT_NOT_CERTIFIED)
			{
				request = new DeliveryRequest(new Candidate(2, candidate.identity()), 0, Outcome.PROMPT_NOT_CERTIFIED);
				selected = candidate;
			}

			Delivered delivered = requireDelivered(fixture.delivery(fixture.store(), candidate, NO_HOOK).
				deliver(CAMPAIGN, request, selected, candidate, fixture.promptSources(), entry(label), List.of()));

			PromptCertificationHistory history = history(fixture);
			requireThat(history.entries(), "entries").isEqualTo(List.of(record(3), entry(label)));
			requireThat(history.entries().getLast().label(), "label").isEqualTo(label);
			requireThat(history.records(), "records").isEqualTo(List.of(record(3)));
			requireThat(delivered.changes().getLast().target(), "lastTarget").isEqualTo(RECORD_FILE);
			requireThat(patchedPaths(delivered), "patchedPaths").contains(RECORD_FILE);
			requireThat(delivered.baseOnlyChanges(), "baseOnlyChanges").isEmpty();
		}
	}

	/**
	 * A prompt test conflicts when the user created a file inside the directory that delivery creates, or edited the
	 * recorded scenario that delivery rewrites; delivery then stops before writing any file or journal.
	 *
	 * @throws IOException if the fixture or delivery fails
	 */
	@Test
	public void promptTestConflictStopsBeforeAnyWrite() throws IOException
	{
		// Requirement: R-W11
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = Fixture.create(template, cleanup).
				recordFile(EDITED_SCENARIO, RECORDED_SCENARIO.getBytes(UTF_8));
			Overlay candidate = fixture.candidate();
			Path createdDirectory = TESTS.resolve("created_summary");
			Path occupant = createdDirectory.resolve("notes.md");
			Files.createDirectories(fixture.resolve(createdDirectory));
			Files.writeString(fixture.resolve(occupant), "written by the user\n", UTF_8);
			Files.writeString(fixture.resolve(EDITED_SCENARIO), "edited by the user\n", UTF_8);
			CampaignStore store = fixture.store();
			List<DeliveryChange> writes = new ArrayList<>();

			DeliveryResult result = fixture.delivery(store, candidate, writes::add, recordedScenario()).
				deliver(CAMPAIGN, request(candidate, Outcome.PROMPT_CERTIFIED), candidate, candidate, fixture.promptSources(),
					RECORD, List.of(promptTest("created_summary", true), promptTest("release_notes", false)));

			requireThat(result, "result").isInstanceOf(Conflicted.class);
			requireThat(((Conflicted) result).conflicts(), "conflicts").containsExactly(List.of(
				new DeliveryConflict(DeliveryConflict.Kind.STRUCTURAL_COLLISION, createdDirectory, occupant),
				new DeliveryConflict(DeliveryConflict.Kind.BOTH_CHANGED, EDITED_SCENARIO, EDITED_SCENARIO)));
			requireThat(writes, "writes").isEmpty();
			requireThat(store.loadJournal(CAMPAIGN), "journal").isEmpty();
			requireThat(read(fixture.resolve(Path.of("rules/main.md"))), "main.md").isEqualTo("main v1\n");
			requireThat(read(fixture.resolve(EDITED_SCENARIO)), "scenario").isEqualTo("edited by the user\n");
		}
	}

	/**
	 * A crash after the first prompt-test file is written, before the journal records it, is followed by a restart
	 * that completes the same delivery. Every previously completed file keeps its physical modification time, the
	 * durable plan completes unchanged, and prompt certification history contains one record. The remaining prompt-test
	 * scenario, values and workspace files must all be present with their intended contents.
	 * <p>
	 * Marking completed files makes an identical-byte rewrite observable without waiting for the filesystem clock.
	 * {@link #faultBetweenWritesResumesOnce()} covers a crash after each kind of candidate change.
	 *
	 * @throws IOException if the fixture or delivery fails
	 * @throws ScenarioFormatException if a written file cannot be read back
	 */
	@Test
	public void promptTestFaultResumesOnce() throws IOException, ScenarioFormatException
	{
		// Requirement: R-W11
		DeliveredTest created = promptTest("created_summary", true);
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = Fixture.create(template, cleanup);
			Overlay candidate = fixture.candidate();
			DeliveryRequest request = request(candidate, Outcome.PROMPT_CERTIFIED);
			Consumer<DeliveryChange> crashing = change ->
			{
				if (change.target().startsWith(created.location().directory()))
					throw new SimulatedCrash(change);
			};
			boolean crashed = false;
			try
			{
				fixture.delivery(new FileCampaignStore(fixture.base(), JSON, Yielding.fileReplacer()), candidate, crashing).
					deliver(CAMPAIGN, request, candidate, candidate, fixture.promptSources(), RECORD, List.of(created));
			}
			catch (SimulatedCrash _)
			{
				crashed = true;
			}
			requireThat(crashed, "crashed").isTrue();

			FileCampaignStore resumedStore = new FileCampaignStore(fixture.base(), JSON, Yielding.fileReplacer());
			DeliveryJournal interrupted = resumedStore.loadJournal(CAMPAIGN).orElseThrow();
			Path interruptedTarget = interrupted.changes().get(interrupted.applied()).target();
			requireThat(interruptedTarget.startsWith(created.location().directory()), "interruptedPromptTest").isTrue();
			Map<Path, FileTime> completedTimes = new HashMap<>();
			for (DeliveryChange change : interrupted.changes().subList(0, interrupted.applied() + 1))
			{
				Path target = fixture.resolve(change.target());
				if (Files.isRegularFile(target))
				{
					Files.setLastModifiedTime(target, COMPLETED_WRITE_MARKER);
					completedTimes.put(change.target(), Files.getLastModifiedTime(target));
				}
			}
			requireThat(completedTimes.containsKey(interruptedTarget), "completedPromptTestFile").isTrue();

			// The restarted process opens a new store and delivery over the same base worktree
			DeliveryResult result = fixture.delivery(resumedStore, candidate, NO_HOOK).
				deliver(CAMPAIGN, request, candidate, candidate, fixture.promptSources(), RECORD, List.of(created));

			requireDelivered(result);
			for (Map.Entry<Path, FileTime> entry : completedTimes.entrySet())
			{
				requireThat(Files.getLastModifiedTime(fixture.resolve(entry.getKey())), "completedFileTime").
					withContext(fixture.resolve(entry.getKey()), "target").isEqualTo(entry.getValue());
			}
			DeliveryJournal completed = resumedStore.loadJournal(CAMPAIGN).orElseThrow();
			requireThat(completed.changes(), "changes").isEqualTo(interrupted.changes());
			requireThat(completed.applied(), "applied").isEqualTo(completed.changes().size());
			requireCandidateDelivered(fixture);
			requirePromptTestDelivered(fixture, created);
			requireThat(history(fixture).records(), "records").isEqualTo(List.of(RECORD));
		}
	}

	/**
	 * Every delivery writes the prompt tests that it carries, whatever its label: an improved but prompt-uncertified
	 * delivery and an accepted prompt-uncertified one each write the values file, the scenario and the fixtures of a
	 * created prompt test and of an edited one. A kept incumbent that changes a file is still rejected before anything
	 * changes.
	 *
	 * @throws IOException             if the fixture or delivery fails
	 * @throws ScenarioFormatException if a written file cannot be read back
	 */
	@Test
	public void everyLabelWritesPromptTests() throws IOException, ScenarioFormatException
	{
		// Requirement: R-W11
		for (Outcome label : List.of(Outcome.IMPROVED_PROMPT_NOT_CERTIFIED, Outcome.PROMPT_NOT_CERTIFIED))
		{
			try (TemporaryDirectories cleanup = new TemporaryDirectories())
			{
				Fixture fixture = Fixture.create(template, cleanup).
					recordFile(EDITED_SCENARIO, RECORDED_SCENARIO.getBytes(UTF_8));
				Overlay candidate = fixture.candidate();
				Delivery delivery = fixture.delivery(fixture.store(), candidate, NO_HOOK, recordedScenario());
				DeliveredTest created = promptTest("created_summary", true);
				DeliveredTest edited = promptTest("release_notes", false);
				DeliveryRequest request;
				DeliveryLabel entryLabel;
				if (label == Outcome.IMPROVED_PROMPT_NOT_CERTIFIED)
				{
					request = request(candidate, Outcome.IMPROVED_PROMPT_NOT_CERTIFIED);
					entryLabel = DeliveryLabel.IMPROVED_PROMPT_NOT_CERTIFIED;
				}
				else
				{
					request = new DeliveryRequest(new Candidate(2, candidate.identity()), 0, Outcome.PROMPT_NOT_CERTIFIED);
					entryLabel = DeliveryLabel.PROMPT_NOT_CERTIFIED;
				}

				DeliveryResult result = delivery.deliver(CAMPAIGN, request, candidate, candidate,
					fixture.promptSources(), entry(entryLabel), List.of(created, edited));

				requireThat(requireDelivered(result).label(), "label").isEqualTo(label);
				requirePromptTestDelivered(fixture, created);
				requirePromptTestDelivered(fixture, edited);
			}
		}
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = Fixture.create(template, cleanup);
			Overlay candidate = fixture.candidate();
			CampaignStore store = fixture.store();
			FileInventory before = fixture.scan();
			Delivery delivery = fixture.delivery(store, candidate, NO_HOOK);
			try
			{
				delivery.deliver(CAMPAIGN, null, candidate, candidate, fixture.promptSources(),
					entry(DeliveryLabel.INCUMBENT_KEPT), List.of(promptTest("created_summary", true)));
				throw new AssertionError("A kept incumbent that changes files was accepted");
			}
			catch (IllegalArgumentException e)
			{
				requireThat(e.getMessage(), "message").contains("kept incumbent");
				requireThat(fixture.scan(), "baseAfterRefusal").isEqualTo(before);
				requireThat(store.loadJournal(CAMPAIGN), "journalAfterRefusal").isEmpty();
			}
			requireThat(read(fixture.resolve(Path.of("rules/main.md"))), "main.md").isEqualTo("main v1\n");
			requireThat(Files.notExists(fixture.resolve(TESTS)), "testsAreAbsent").isTrue();
		}
	}

	/**
	 * Returns a lint record whose scenario component differs by name.
	 *
	 * @param name a name that distinguishes the record
	 * @return the record
	 */
	private static LintRecord lintRecord(String name)
	{
		return new LintRecord(Map.of("scenario", Sha256.of(name.getBytes(UTF_8)),
			"test_case_0", Sha256.of((name + " case").getBytes(UTF_8))));
	}

	/**
	 * Delivery writes each prompt test's lint record as {@code lint.json} beside its scenario under every label: a
	 * prompt certified delivery, an improvement that is prompt not certified, a prompt-uncertified candidate that the
	 * user accepts and a kept incumbent each write the record of a created prompt test and of an edited one, and a prompt
	 * test without a record gets none.
	 *
	 * @throws IOException             if the fixture or delivery fails
	 * @throws ScenarioFormatException if a written file cannot be read back
	 */
	@Test
	public void everyLabelWritesLintRecords() throws IOException, ScenarioFormatException
	{
		// Requirement: R-I95
		// A null label is a kept incumbent
		List<Outcome> labels = new ArrayList<>(List.of(Outcome.PROMPT_CERTIFIED, Outcome.IMPROVED_PROMPT_NOT_CERTIFIED,
			Outcome.PROMPT_NOT_CERTIFIED));
		labels.add(null);
		for (Outcome label : labels)
		{
			try (TemporaryDirectories cleanup = new TemporaryDirectories())
			{
				Fixture fixture = Fixture.create(template, cleanup).
					recordFile(EDITED_SCENARIO, RECORDED_SCENARIO.getBytes(UTF_8));
				Overlay candidate = fixture.candidate();
				Delivery delivery = fixture.delivery(fixture.store(), candidate, NO_HOOK, recordedScenario());
				LintRecord createdRecord = lintRecord("created");
				LintRecord editedRecord = lintRecord("edited");
				DeliveredTest created = promptTest("created_summary", true).withLintRecord(createdRecord);
				DeliveredTest edited = promptTest("release_notes", false).withLintRecord(editedRecord);
				DeliveredTest unlinted = promptTest("unlinted_summary", true);
				DeliveryRequest request = null;
				Overlay selected = Overlay.of(fixture.fork());
				HistoryEntry entry = entry(DeliveryLabel.INCUMBENT_KEPT);
				if (label == Outcome.PROMPT_CERTIFIED)
				{
					request = request(candidate, label);
					selected = candidate;
					entry = RECORD;
				}
				else if (label != null)
				{
					request = new DeliveryRequest(new Candidate(2, candidate.identity()), 0, label);
					selected = candidate;
					entry = entry(DeliveryLabel.valueOf(label.name()));
				}

				requireDelivered(delivery.deliver(CAMPAIGN, request, selected, candidate, fixture.promptSources(), entry,
					List.of(created, edited, unlinted)));

				for (Map.Entry<DeliveredTest, LintRecord> written : Map.of(created, createdRecord,
					edited, editedRecord).entrySet())
				{
					Path file = fixture.resolve(written.getKey().location().directory().resolve(LintRecordFile.NAME));
					requireThat(LintRecordFile.read(JSON, Files.readAllBytes(file), file.toString()), "record").
						withContext(label, "label").isEqualTo(written.getValue());
				}
				requireThat(Files.notExists(fixture.resolve(unlinted.location().directory().
					resolve(LintRecordFile.NAME))), "unlintedHasNone").withContext(label, "label").isTrue();
			}
		}
	}

	/**
	 * A campaign that stops, with any outcome that never delivers a candidate, writes no {@code lint.json}: its
	 * request is refused, the prompt tests' lint records are not written, and a {@code lint.json} that is already in the
	 * base stays as it was.
	 *
	 * @throws IOException if the fixture or delivery fails
	 */
	@Test
	public void stoppedCampaignWritesNoLintRecord() throws IOException
	{
		// Requirement: R-I95
		Set<Outcome> delivering = Set.of(Outcome.PROMPT_CERTIFIED, Outcome.IMPROVED_PROMPT_NOT_CERTIFIED,
			Outcome.PROMPT_NOT_CERTIFIED);
		int stopped = 0;
		for (Outcome label : Outcome.values())
		{
			if (delivering.contains(label))
				continue;
			++stopped;
			try (TemporaryDirectories cleanup = new TemporaryDirectories())
			{
				Path editedFile = TESTS.resolve("release_notes").resolve(LintRecordFile.NAME);
				Fixture fixture = Fixture.create(template, cleanup).
					recordFile(EDITED_SCENARIO, RECORDED_SCENARIO.getBytes(UTF_8)).
					recordFile(editedFile, "earlier".getBytes(UTF_8));
				Overlay candidate = fixture.candidate();
				DeliveredTest created = promptTest("created_summary", true).withLintRecord(lintRecord("created"));
				DeliveredTest edited = promptTest("release_notes", false).withLintRecord(lintRecord("edited"));
				FileInventory before = fixture.scan();

				try
				{
					fixture.delivery(fixture.store(), candidate, NO_HOOK, recordedScenario()).
						deliver(CAMPAIGN, request(candidate, label), candidate, candidate, fixture.promptSources(),
							entry(DeliveryLabel.PROMPT_NOT_CERTIFIED), List.of(created, edited));
					throw new AssertionError("The delivery of " + label + " was not refused.");
				}
				catch (IllegalArgumentException _)
				{
					// The refusal is the stop
				}

				Path createdFile = fixture.resolve(created.location().directory().resolve(LintRecordFile.NAME));
				requireThat(Files.notExists(createdFile), "createdHasNone").withContext(label, "label").isTrue();
				requireThat(read(fixture.resolve(editedFile)), "editedKeepsEarlier").withContext(label, "label").
					isEqualTo("earlier");
				requireThat(fixture.scan(), "baseAfterStop").withContext(label, "label").isEqualTo(before);
			}
		}
		requireThat(stopped, "stoppedOutcomes").isPositive();
	}

	/**
	 * Delivery replaces a recorded {@code lint.json} with the prompt test's current record and removes one that the
	 * prompt test no longer has a record for, even when the prompt test's draft is delivered. A recorded file of a
	 * prompt test that the delivery does not carry stays.
	 *
	 * @throws IOException             if the fixture or delivery fails
	 * @throws ScenarioFormatException if a written file cannot be read back
	 */
	@Test
	public void removesStaleLintRecord() throws IOException, ScenarioFormatException
	{
		// Requirement: R-I95
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path staleFile = TESTS.resolve("release_notes").resolve(LintRecordFile.NAME);
			Path replacedFile = TESTS.resolve("replaced_summary").resolve(LintRecordFile.NAME);
			Path otherFile = TESTS.resolve("other_test").resolve(LintRecordFile.NAME);
			Fixture fixture = Fixture.create(template, cleanup).
				recordFile(EDITED_SCENARIO, RECORDED_SCENARIO.getBytes(UTF_8)).
				recordFile(staleFile, "stale".getBytes(UTF_8)).
				recordFile(replacedFile, "old".getBytes(UTF_8)).
				recordFile(otherFile, "other".getBytes(UTF_8));
			Overlay candidate = fixture.candidate();
			LintRecord current = lintRecord("current");
			DeliveredTest edited = promptTest("release_notes", false);
			DeliveredTest replaced = promptTest("replaced_summary", false).withLintRecord(current);

			requireDelivered(fixture.delivery(fixture.store(), candidate, NO_HOOK, recordedScenario()).
				deliver(CAMPAIGN, request(candidate, Outcome.PROMPT_CERTIFIED), candidate, candidate, fixture.promptSources(),
					RECORD, List.of(edited, replaced)));

			requireThat(Files.notExists(fixture.resolve(staleFile)), "staleIsRemoved").isTrue();
			Path replacement = fixture.resolve(replacedFile);
			requireThat(LintRecordFile.read(JSON, Files.readAllBytes(replacement), replacement.toString()),
				"replacement").isEqualTo(current);
			requireThat(read(fixture.resolve(otherFile)), "other").isEqualTo("other");
		}
	}

	/**
	 * Returns the tuned-assertion cache of the assertion that {@link #promptTest} declares.
	 *
	 * @param tunedText the tuned text of the cache's one entry
	 * @return the cache, keyed by the assertion's identifier
	 */
	private static Map<String, TunedAssertionCache> calibration(String tunedText)
	{
		TuningIdentity identity = new TuningIdentity("summarize_notes", "requirement-digest", "response",
			List.of("short_notes"), List.of("fixture-digest"), "assertion-digest");
		CacheEntry entry = new CacheEntry("claude", "claude-low", "high", tunedText, List.of(),
			WordingSensitivityCheckResult.NOT_RUN, 2, true, List.of(), Instant.parse("2026-12-08T09:00:00Z"), 1,
				"fake-story-1");
		return Map.of("summary_given", new TunedAssertionCache("summary_given", identity, List.of(), List.of(entry)));
	}

	/**
	 * Reads the cache that delivery wrote for the assertion {@code summary_given}.
	 *
	 * @param fixture the fixture
	 * @param test    the prompt test
	 * @return the cache
	 * @throws IOException             if a file cannot be read
	 * @throws ScenarioFormatException if the files do not follow the format
	 */
	private static TunedAssertionCache readCalibration(Fixture fixture, DeliveredTest test)
		throws IOException, ScenarioFormatException
	{
		Path folder = test.location().directory().resolve(TunedAssertionCacheFiles.FOLDER).resolve("summary_given");
		Map<String, byte[]> files = new HashMap<>();
		files.put(TunedAssertionCacheFiles.TUNING, Files.readAllBytes(fixture.resolve(folder.resolve(
			TunedAssertionCacheFiles.TUNING))));
		try (Stream<Path> entries = Files.list(fixture.resolve(folder.resolve(TunedAssertionCacheFiles.ENTRIES))))
		{
			for (Path entry : entries.toList())
				files.put(TunedAssertionCacheFiles.ENTRIES + "/" + entry.getFileName(), Files.readAllBytes(entry));
		}
		return TunedAssertionCacheFiles.read(JSON, "summary_given", files);
	}

	/**
	 * Delivery writes the tuned-assertion cache of each prompt test beside its scenario, under every label: the
	 * shared assertion tuning trials and one file for each entry, in a folder named after the assertion, while the
	 * scenario keeps the text that the user wrote.
	 *
	 * @throws IOException             if the fixture or delivery fails
	 * @throws ScenarioFormatException if a written file cannot be read back
	 */
	@Test
	public void writesTunedAssertionCaches() throws IOException, ScenarioFormatException
	{
		// Requirement: R-L34
		String tuned = "The reply summarizes the notes in at most three sentences.";
		List<Outcome> labels = new ArrayList<>(List.of(Outcome.PROMPT_CERTIFIED, Outcome.IMPROVED_PROMPT_NOT_CERTIFIED,
			Outcome.PROMPT_NOT_CERTIFIED));
		labels.add(null);
		for (Outcome label : labels)
		{
			try (TemporaryDirectories cleanup = new TemporaryDirectories())
			{
				Fixture fixture = Fixture.create(template, cleanup).
					recordFile(EDITED_SCENARIO, RECORDED_SCENARIO.getBytes(UTF_8));
				Overlay candidate = fixture.candidate();
				Delivery delivery = fixture.delivery(fixture.store(), candidate, NO_HOOK, recordedScenario());
				DeliveredTest created = promptTest("created_summary", true).withCalibration(calibration(tuned));
				DeliveredTest edited = promptTest("release_notes", false).withCalibration(calibration(tuned));
				DeliveredTest uncached = promptTest("uncached_summary", true);
				DeliveryRequest request = null;
				Overlay selected = Overlay.of(fixture.fork());
				HistoryEntry entry = entry(DeliveryLabel.INCUMBENT_KEPT);
				if (label == Outcome.PROMPT_CERTIFIED)
				{
					request = request(candidate, label);
					selected = candidate;
					entry = RECORD;
				}
				else if (label != null)
				{
					request = new DeliveryRequest(new Candidate(2, candidate.identity()), 0, label);
					selected = candidate;
					entry = entry(DeliveryLabel.valueOf(label.name()));
				}

				requireDelivered(delivery.deliver(CAMPAIGN, request, selected, candidate, fixture.promptSources(), entry,
					List.of(created, edited, uncached)));

				for (DeliveredTest test : List.of(created, edited))
				{
					TunedAssertionCache written = readCalibration(fixture, test);
					requireThat(written, "cache").withContext(label, "label").
						isEqualTo(test.calibration().get().get("summary_given"));
					requireThat(read(fixture.resolve(test.location().directory().resolve("scenario.md"))), "scenario").
						withContext(label, "label").contains("The reply summarizes the notes.").doesNotContain(tuned);
				}
				requireThat(Files.notExists(fixture.resolve(uncached.location().directory().
					resolve(TunedAssertionCacheFiles.FOLDER))), "uncachedHasNone").withContext(label, "label").isTrue();
			}
		}
	}

	/**
	 * Delivery replaces the recorded files of a prompt test's tuned-assertion caches with the ones that it carries, and
	 * removes the files of an assertion that the prompt test no longer has, while the recorded caches of a prompt test
	 * that carries none, and of one that the delivery does not carry, stay.
	 *
	 * @throws IOException             if the fixture or delivery fails
	 * @throws ScenarioFormatException if a written file cannot be read back
	 */
	@Test
	public void removesStaleTunedAssertionCaches() throws IOException, ScenarioFormatException
	{
		// Requirement: R-L34
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path folder = Path.of(TunedAssertionCacheFiles.FOLDER);
			Path removedFile = TESTS.resolve("release_notes").resolve(folder).resolve("removed_assertion").
				resolve(TunedAssertionCacheFiles.TUNING);
			Path oldEntryFile = TESTS.resolve("release_notes").resolve(folder).resolve("summary_given").
				resolve(TunedAssertionCacheFiles.ENTRIES).resolve("old-pair.json");
			Path keptFile = TESTS.resolve("replaced_summary").resolve(folder).resolve("summary_given").
				resolve(TunedAssertionCacheFiles.TUNING);
			Path otherFile = TESTS.resolve("other_test").resolve(folder).resolve("summary_given").
				resolve(TunedAssertionCacheFiles.TUNING);
			Fixture fixture = Fixture.create(template, cleanup).
				recordFile(EDITED_SCENARIO, RECORDED_SCENARIO.getBytes(UTF_8)).
				recordFile(removedFile, "removed".getBytes(UTF_8)).
				recordFile(oldEntryFile, "old".getBytes(UTF_8)).
				recordFile(keptFile, "kept".getBytes(UTF_8)).
				recordFile(otherFile, "other".getBytes(UTF_8));
			Overlay candidate = fixture.candidate();
			DeliveredTest edited = promptTest("release_notes", false).
				withCalibration(calibration("The reply summarizes the notes briefly."));
			DeliveredTest uncached = promptTest("replaced_summary", false);

			requireDelivered(fixture.delivery(fixture.store(), candidate, NO_HOOK, recordedScenario()).
				deliver(CAMPAIGN, request(candidate, Outcome.PROMPT_CERTIFIED), candidate, candidate, fixture.promptSources(),
					RECORD, List.of(edited, uncached)));

			requireThat(Files.notExists(fixture.resolve(removedFile)), "removedAssertionIsRemoved").isTrue();
			requireThat(Files.notExists(fixture.resolve(oldEntryFile)), "oldEntryIsRemoved").isTrue();
			requireThat(readCalibration(fixture, edited), "replacement").
				isEqualTo(edited.calibration().get().get("summary_given"));
			requireThat(read(fixture.resolve(keptFile)), "kept").isEqualTo("kept");
			requireThat(read(fixture.resolve(otherFile)), "other").isEqualTo("other");
		}
	}

	/**
	 * Returns a prompt test of the target {@code rules/main.md} that has two test cases.
	 *
	 * @param id      the prompt test's identifier, which names its directory
	 * @param created {@code true} if delivery creates the prompt test's directory, or {@code false} if it edits the
	 *                regression scenario recorded there
	 * @return the prompt test
	 */
	private static DeliveredTest promptTest(String id, boolean created)
	{
		Scenario scenario = new Scenario(List.of(new VariableDeclaration("notes", "The release-notes file name")),
			List.of("Summarize `docs/{{notes}}`."),
			List.of(new Assertion("summary_given", AssertionKind.EFFECT, null, "The reply summarizes the notes.")));
		return new DeliveredTest(id, new Location(TESTS.resolve(id), created), scenario, DESIGN_GOALS, List.of(
			ContractFixtures.testCase("summary_given", Map.of("notes", "2.0.md")),
			ContractFixtures.testCase("summary_given", Map.of("notes", "2.1.md"))),
			List.of(new WorkspaceFile("docs/{{notes}}", "Release {{notes}} fixes the installer.\n")));
	}

	/**
	 * Returns the forked content of {@link #EDITED_SCENARIO}, which the optimization worktree supplies.
	 *
	 * @return the content keyed by its path
	 */
	private static Map<Path, FileContent> recordedScenario()
	{
		return Map.of(EDITED_SCENARIO, content(RECORDED_SCENARIO));
	}

	/**
	 * Requires a prompt test's files to be in place: a scenario that reads back as the prompt test's scenario, a
	 * values file that holds its test cases, and each fixture file with its placeholders.
	 *
	 * @param fixture the fixture
	 * @param test    the prompt test
	 * @throws IOException             if a file cannot be read
	 * @throws ScenarioFormatException if a file cannot be read back
	 */
	private static void requirePromptTestDelivered(Fixture fixture, DeliveredTest test)
		throws IOException, ScenarioFormatException
	{
		new DeliveredTestContract(fixture.base(), JSON).delivered(test);
	}

	/**
	 * Returns a request to deliver a candidate.
	 *
	 * @param candidate the candidate
	 * @param label the label that the delivered result carries
	 * @return the request
	 */
	private static DeliveryRequest request(Overlay candidate, Outcome label)
	{
		return new DeliveryRequest(new Candidate(2, candidate.identity()), 1, label);
	}

	/**
	 * Returns the history entry of a delivery of the target {@code rules/main.md} that is prompt not certified.
	 *
	 * @param label the delivery's label
	 * @return the entry
	 */
	private static DeliveryEntry entry(DeliveryLabel label)
	{
		int attempt = 0;
		List<String> provenBetter = List.of();
		if (label == DeliveryLabel.IMPROVED_PROMPT_NOT_CERTIFIED)
		{
			attempt = 1;
			provenBetter = List.of("formatting");
		}
		return new DeliveryEntry(Path.of("rules/main.md"), label, attempt, provenBetter,
			Sha256.of("main v1\n".getBytes(UTF_8)), Map.of(Path.of("rules/main.md"), content("main v2\n").hash()),
			new MeasurementIdentity(Map.of(MeasurementCondition.PROVIDER, "claude"), Map.of()));
	}

	/**
	 * Returns the prompt certification record of the target {@code rules/main.md}.
	 *
	 * @param promptCertificationIndex the prompt certification index
	 * @return the record
	 */
	private static PromptCertificationRecord record(int promptCertificationIndex)
	{
		return new PromptCertificationRecord(Path.of("rules/main.md"), promptCertificationIndex,
			PromptCertificationScope.WEAKEST_CELL,
			PromptCertificationParameters.current(promptCertificationIndex, Contract.DEFAULT_MINIMUM_PASS_RATE),
			List.of(new CellResult("formatting", "formatting",
			120, 0, Map.of(), Map.of())), Map.of(Path.of("rules/main.md"), content("main v2\n").hash()),
			new MeasurementIdentity(Map.of(MeasurementCondition.PROVIDER, "claude"), Map.of()));
	}

	/**
	 * Requires a result to be a complete delivery.
	 *
	 * @param result the result
	 * @return the delivered result
	 */
	private static Delivered requireDelivered(DeliveryResult result)
	{
		requireThat(result, "result").isInstanceOf(Delivered.class);
		return (Delivered) result;
	}

	/**
	 * Returns the paths whose patches a delivered diff holds.
	 *
	 * @param delivered the delivered result
	 * @return the path that each {@code diff --git} header names
	 */
	private static Set<Path> patchedPaths(Delivered delivered)
	{
		Set<Path> paths = new HashSet<>();
		for (String line : delivered.diff().lines().toList())
		{
			if (line.startsWith("diff --git "))
				paths.add(Path.of(line.substring(line.lastIndexOf(" b/") + " b/".length())));
		}
		return paths;
	}

	/**
	 * Returns the paths that a delivery changed.
	 *
	 * @param delivered the delivered result
	 * @return the target of each recorded change
	 */
	private static Set<Path> targets(Delivered delivered)
	{
		Set<Path> paths = new HashSet<>();
		for (DeliveryChange change : delivered.changes())
			paths.add(change.target());
		return paths;
	}

	/**
	 * Requires every change of {@link Fixture#candidate()} to be in place.
	 *
	 * @param fixture the fixture
	 * @throws IOException if a file cannot be read
	 */
	private static void requireCandidateDelivered(Fixture fixture) throws IOException
	{
		Path base = fixture.base();
		requireThat(read(base.resolve("rules/new.md")), "new.md").isEqualTo("new rule\n");
		requireThat(Files.notExists(base.resolve("rules/old.md")), "oldIsAbsent").isTrue();
		requireThat(read(fixture.shared()), "shared.md").isEqualTo("shared v1\n");
		requireThat(PortableFiles.mode(base.resolve("rules/new.md")), "newPermissions").
			isEqualTo(READ_WRITE);
		requireThat(read(base.resolve("rules/main.md")), "main.md").isEqualTo("main v2\n");
	}

	/**
	 * Returns file content holding UTF-8 text.
	 *
	 * @param text the text
	 * @return the content
	 */
	private static FileContent content(String text)
	{
		return new FileContent(text.getBytes(UTF_8));
	}

	/**
	 * Reads a UTF-8 text file.
	 *
	 * @param file the file
	 * @return the text
	 * @throws IOException if the file cannot be read
	 */
	private static String read(Path file) throws IOException
	{
		return Files.readString(file, UTF_8);
	}

	/**
	 * Writes a UTF-8 text file from a callback that cannot throw a checked exception.
	 *
	 * @param file the file
	 * @param text the text
	 */
	private static void write(Path file, String text)
	{
		try
		{
			Files.writeString(file, text, UTF_8);
		}
		catch (IOException e)
		{
			throw new AssertionError("Could not write " + file, e);
		}
	}

	/**
	 * A base worktree and an external directory, as recorded at the fork.
	 *
	 * @param root the test-owned directory that holds both
	 * @param base the base worktree, the directory that holds the fork's files
	 * @param external the directory outside the base that holds the read-only external participant
	 * @param fork the files recorded at the fork
	 */
	private record Fixture(Path root, Path base, Path external, FileInventory fork)
	{
		/**
		 * Writes the repository that every fixture copies: the base files committed, and the external directory.
		 *
		 * @param template the empty directory that will hold the repository
		 * @throws IOException if the repository cannot be created
		 */
		static void writeTemplate(Path template) throws IOException
		{
			Path base = Files.createDirectory(template.resolve("base"));
			Path external = Files.createDirectory(template.resolve("external"));
			Files.createDirectory(base.resolve("rules"));
			Files.writeString(base.resolve("rules/main.md"), "main v1\n", UTF_8);
			Files.writeString(base.resolve("rules/style.md"), "style v1\n", UTF_8);
			Files.writeString(base.resolve("rules/old.md"), "old rule\n", UTF_8);
			Files.writeString(base.resolve("README.md"), "readme v1\n", UTF_8);
			Files.writeString(external.resolve("shared.md"), "shared v1\n", UTF_8);
			new Git(base).run("init", "--quiet");
			// The sample hooks are disabled, so leaving them out only saves copying them
			TemporaryDirectories.deleteRecursively(base.resolve(".git/hooks"));
			commit(base);
		}

		/**
		 * Creates a fixture: a copy of the template, whose base files are committed in a Git repository.
		 *
		 * @param template the directory that {@link #writeTemplate(Path)} wrote
		 * @param cleanup the scope that deletes the fixture
		 * @return the fixture
		 * @throws IOException if the fixture cannot be created
		 */
		static Fixture create(Path template, TemporaryDirectories cleanup) throws IOException
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-delivery-"));
			FileTrees.copy(template, root);
			Path base = root.resolve("base");
			Path external = root.resolve("external");
			return new Fixture(root, base, external, InventoryScanner.scan(base, Set.of(external)));
		}

		/**
		 * Commits the current files of a base worktree.
		 *
		 * @param base the base worktree
		 * @throws IOException if Git fails
		 */
		private static void commit(Path base) throws IOException
		{
			Git git = new Git(base);
			git.run("add", "--all");
			git.run("-c", "user.name=CAT Test", "-c", "user.email=cat-test@example.com", "-c", "commit.gpgsign=false",
				"commit", "--quiet", "--allow-empty", "--no-verify", "--message", "Recorded files");
		}

		/**
		 * Records the current files and commits them.
		 *
		 * @return the fixture with the current files recorded
		 * @throws IOException if recording or committing fails
		 */
		private Fixture recordBase() throws IOException
		{
			commit(base);
			return new Fixture(root, base, external, InventoryScanner.scan(base, Set.of(external)));
		}

		/**
		 * Returns the Git adapter of the fixture's repository. The delivered diff shows which of the files that the
		 * candidate, a prompt certified delivery or a user's edit changes delivery selected.
		 *
		 * @return the forks
		 */
		Forks forks()
		{
			return new GitForks(Yielding.fileReplacer(), new GitWorktreeRegistrar(Yielding.fileReplacer()));
		}

		/**
		 * Copies the fixture, including any Git repository, to a new directory.
		 *
		 * @param cleanup the scope that deletes the copy
		 * @return the copy
		 * @throws IOException if the fixture cannot be copied
		 */
		Fixture copy(TemporaryDirectories cleanup) throws IOException
		{
			Path copy = cleanup.add(Files.createTempDirectory("cat-delivery-"));
			FileTrees.copy(root, copy);
			Path copiedBase = copy.resolve(root.relativize(base).toString());
			Path copiedExternal = copy.resolve(root.relativize(external).toString());
			return new Fixture(copy, copiedBase, copiedExternal, InventoryScanner.scan(copiedBase, Set.of(copiedExternal)));
		}

		/**
		 * Writes a file to the base worktree and records the fork again, committing it in a Git-backed fixture.
		 *
		 * @param path the file's path, relative to the base worktree
		 * @param bytes the file's content
		 * @return the fixture whose fork holds the file
		 * @throws IOException if the file cannot be written or committed
		 */
		Fixture recordFile(Path path, byte[] bytes) throws IOException
		{
			Path file = base.resolve(path);
			Files.createDirectories(file.getParent());
			Files.write(file, bytes);
			return recordBase();
		}

		/**
		 * Creates a symbolic link in the base worktree and records the fork again, committing it in a Git-backed fixture.
		 *
		 * @param path   the link's path, relative to the base worktree
		 * @param target the link's target, relative to the link's directory
		 * @return the fixture whose fork holds the link
		 * @throws IOException if the link cannot be created or committed
		 */
		Fixture recordLink(Path path, String target) throws IOException
		{
			Path file = base.resolve(path);
			Files.createDirectories(file.getParent());
			Files.createSymbolicLink(file, Path.of(target));
			return recordBase();
		}

		/**
		 * Returns the read-only external participant.
		 *
		 * @return the absolute path of {@code shared.md}
		 */
		Path shared()
		{
			return external.resolve("shared.md");
		}

		/**
		 * Returns the prompt sources: the {@code rules} directory and the read-only external participant.
		 *
		 * @return the paths
		 */
		Set<Path> promptSources()
		{
			return Set.of(Path.of("rules"), shared());
		}

		/**
		 * Returns the candidate that edits {@code rules/main.md}, creates {@code rules/new.md} and deletes
		 * {@code rules/old.md}.
		 *
		 * @return the candidate
		 */
		Overlay candidate()
		{
			return Overlay.of(fork).
				write(Path.of("rules/main.md"), content("main v2\n"), recordedPermissions(Path.of("rules/main.md"))).
				write(Path.of("rules/new.md"), content("new rule\n"), READ_WRITE).
				delete(Path.of("rules/old.md"));
		}

		/**
		 * Returns the mode that the fork recorded for a file.
		 *
		 * @param path the file's inventory path
		 * @return the permissions
		 */
		private Set<PosixFilePermission> recordedPermissions(Path path)
		{
			return ((RegularFile) fork.entry(path).orElseThrow()).permissions();
		}

		/**
		 * Returns the campaign store, which keeps its files in the fixture's {@code campaigns} directory.
		 *
		 * @return the store
		 */
		CampaignStore store()
		{
			return new FileCampaignStore(root.resolve("campaigns"), JSON, Yielding.fileReplacer());
		}

		/**
		 * Returns a delivery whose optimization worktree holds the working candidate.
		 *
		 * @param store the store that holds the delivery journal
		 * @param working the working candidate
		 * @param afterWrite receives each change after its file is written
		 * @return the delivery
		 */
		Delivery delivery(CampaignStore store, Overlay working, Consumer<DeliveryChange> afterWrite)
		{
			return delivery(store, working, afterWrite, Map.of());
		}

		/**
		 * Returns a delivery whose optimization worktree holds the working candidate and can read forked files.
		 *
		 * @param store      the store that holds the delivery journal
		 * @param working    the working candidate
		 * @param afterWrite receives each change after its file is written
		 * @param recorded   the forked content of each file that delivery reads, keyed by its path
		 * @return the delivery
		 */
		Delivery delivery(CampaignStore store, Overlay working, Consumer<DeliveryChange> afterWrite,
			Map<Path, FileContent> recorded)
		{
			FakeWorkspacePort workspace = new FakeWorkspacePort(root.resolve("workspace"), working.snapshot());
			for (Map.Entry<Path, FileContent> file : recorded.entrySet())
				workspace.supplyFile(file.getKey(), file.getValue());
			return new Delivery(store, workspace, forks(), JSON, Yielding.fileReplacer(),
				afterWrite);
		}

		/**
		 * Scans the base worktree and the external participant as delivery's preflight does.
		 *
		 * @return the current files
		 * @throws IOException if a file cannot be read
		 */
		FileInventory scan() throws IOException
		{
			return InventoryScanner.scan(base, Set.of(shared()));
		}

		/**
		 * Returns the file that an inventory path names.
		 *
		 * @param path a path relative to the base worktree, or an absolute external path
		 * @return the absolute file
		 */
		Path resolve(Path path)
		{
			return base.resolve(path);
		}
	}

	/**
	 * Simulates a process that stops after writing a change's file.
	 */
	private static final class SimulatedCrash extends RuntimeException
	{
		private static final long serialVersionUID = 0L;

		/**
		 * Creates the exception.
		 *
		 * @param change the change whose file was written last
		 */
		SimulatedCrash(DeliveryChange change)
		{
			super("Crashed after writing " + change.target());
		}
	}
	/**
	 * Even a candidate that leaves the target untouched cannot deliver measurements of an earlier target over a
	 * base edit. Refusal occurs before any base write or journal and names both target hashes.
	 *
	 * @throws IOException if the fixture cannot be used
	 */
	@Test
	public void targetEditRefusesSupportingCandidate() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = Fixture.create(template, cleanup);
			Overlay candidate = Overlay.of(fixture.fork()).write(Path.of("rules/new.md"), content("new rule\n"), READ_WRITE);
			Files.writeString(fixture.base().resolve("rules/main.md"), "changed target\n", UTF_8);
			CampaignStore store = fixture.store();
			List<DeliveryChange> writes = new ArrayList<>();
			DeliveryResult result = fixture.delivery(store, candidate, writes::add).deliver(CAMPAIGN,
				request(candidate, Outcome.IMPROVED_PROMPT_NOT_CERTIFIED), candidate, candidate, fixture.promptSources(),
				entry(DeliveryLabel.IMPROVED_PROMPT_NOT_CERTIFIED), List.of());
			requireThat(result, "result").isInstanceOf(Conflicted.class);
			DeliveryConflict conflict = ((Conflicted) result).conflicts().getFirst();
			requireThat(conflict.kind(), "kind").isEqualTo(DeliveryConflict.Kind.TARGET_CHANGED);
			requireThat(conflict.target(), "target").isEqualTo(Path.of("rules/main.md"));
			requireThat(conflict.baseHash(), "basehash").isEqualTo(Sha256.of("changed target\n".getBytes(UTF_8)).hex());
			requireThat(conflict.forkHash(), "forkhash").isNotEqualTo(conflict.baseHash());
			requireThat(writes, "writes").isEmpty();
			requireThat(store.loadJournal(CAMPAIGN), "journal").isEmpty();
		}
	}
}
