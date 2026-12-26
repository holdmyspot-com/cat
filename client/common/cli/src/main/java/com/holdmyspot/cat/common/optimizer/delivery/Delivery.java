package com.holdmyspot.cat.common.optimizer.delivery;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.common.FileReplacer;
import com.holdmyspot.cat.common.PortableFiles;
import com.holdmyspot.cat.common.PortablePaths;
import com.holdmyspot.cat.common.optimizer.campaign.Applicability;
import com.holdmyspot.cat.common.optimizer.campaign.PromptCertificationHistory;
import com.holdmyspot.cat.common.optimizer.campaign.DeliveryLabel;
import com.holdmyspot.cat.common.optimizer.campaign.HistoryEntry;
import com.holdmyspot.cat.common.optimizer.campaign.DeliveryRequest;
import com.holdmyspot.cat.common.optimizer.campaign.MeasurementCondition;
import com.holdmyspot.cat.common.optimizer.campaign.Outcome;
import com.holdmyspot.cat.common.optimizer.contract.WorkspaceFile;
import com.holdmyspot.cat.common.optimizer.contract.ExamplesFile;
import com.holdmyspot.cat.common.optimizer.contract.PromptTest.Draft;
import com.holdmyspot.cat.common.optimizer.contract.PromptTestFiles;
import com.holdmyspot.cat.common.optimizer.contract.PromptTestLocations;
import com.holdmyspot.cat.common.optimizer.contract.TestWorkspace;
import com.holdmyspot.cat.common.optimizer.contract.ValuesFile;
import com.holdmyspot.cat.common.optimizer.delivery.DeliveryResult.ConcurrentEdit;
import com.holdmyspot.cat.common.optimizer.delivery.DeliveryResult.Conflicted;
import com.holdmyspot.cat.common.optimizer.delivery.DeliveryResult.Delivered;
import com.holdmyspot.cat.common.optimizer.delivery.DeliveryResult.UnownedChange;
import com.holdmyspot.cat.common.optimizer.delivery.DeliveryResult.VerificationFailed;
import com.holdmyspot.cat.common.optimizer.execution.CampaignLock;
import com.holdmyspot.cat.common.optimizer.execution.TunedAssertionCache;
import com.holdmyspot.cat.common.optimizer.execution.TunedAssertionCacheFiles;
import com.holdmyspot.cat.common.optimizer.inventory.DeliveryChange;
import com.holdmyspot.cat.common.optimizer.inventory.DeliveryChange.Create;
import com.holdmyspot.cat.common.optimizer.inventory.DeliveryChange.Delete;
import com.holdmyspot.cat.common.optimizer.inventory.DeliveryChange.Edit;
import com.holdmyspot.cat.common.optimizer.inventory.DeliveryChange.ReplaceLinkWithDirectory;
import com.holdmyspot.cat.common.optimizer.inventory.DeliveryChange.WriteLink;
import com.holdmyspot.cat.common.optimizer.inventory.DeliveryPlan;
import com.holdmyspot.cat.common.optimizer.inventory.DeliveryConflict;
import com.holdmyspot.cat.common.optimizer.inventory.FileContent;
import com.holdmyspot.cat.common.optimizer.inventory.FileEntry;
import com.holdmyspot.cat.common.optimizer.inventory.FileEntry.RegularFile;
import com.holdmyspot.cat.common.optimizer.inventory.FileEntry.SpecialFile;
import com.holdmyspot.cat.common.optimizer.inventory.FileEntry.SymbolicLink;
import com.holdmyspot.cat.common.optimizer.inventory.FileInventory;
import com.holdmyspot.cat.common.optimizer.inventory.InventoryDiff;
import com.holdmyspot.cat.common.optimizer.inventory.InventoryScanner;
import com.holdmyspot.cat.common.optimizer.inventory.Overlay;
import com.holdmyspot.cat.common.optimizer.inventory.PathChange;
import com.holdmyspot.cat.common.optimizer.inventory.PathState;
import com.holdmyspot.cat.common.optimizer.lint.LintRecordFile;
import com.holdmyspot.cat.common.optimizer.inventory.PathState.Directory;
import com.holdmyspot.cat.common.optimizer.inventory.Sha256;
import com.holdmyspot.cat.common.optimizer.inventory.TestFiles;
import com.holdmyspot.cat.common.optimizer.port.WorkspacePort;
import com.holdmyspot.cat.common.optimizer.store.CampaignStore;
import com.holdmyspot.cat.common.optimizer.store.PromptCertificationHistoryJson;
import com.holdmyspot.cat.common.optimizer.store.DeliveryJournal;
import com.holdmyspot.cat.common.optimizer.workspace.Forks;

import java.io.IOException;
import java.io.StringWriter;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.PosixFilePermission;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Consumer;

import tools.jackson.databind.json.JsonMapper;

/**
 * Delivers a selected candidate to the base worktree. Delivery writes only files inside the project; external files
 * are read-only participants.
 * <p>
 * Delivery runs in four steps:
 * <ol>
 *   <li>It checks that the optimization worktree holds only content that CAT recorded, and materializes the selected
 *   candidate there if it is not the working candidate.</li>
 *   <li>It plans the delivery against a fresh scan of the base worktree and the read-only external participants that
 *   the fork recorded, and stops before writing anything if the plan has conflicts. Every delivery's plan also
 *   appends its labelled entry to the target's prompt certification history, after the candidate's changes: a certified
 *   delivery its prompt certification record, any other delivery a delivery entry. A prompt certified delivery, and
 *   keeping the incumbent, also write each confirmed prompt test's regression scenario and values file, after the
 *   candidate's changes and before the entry.</li>
 *   <li>It writes the delivery journal, then applies each change after checking its target's live state, recording
 *   each applied change in the journal. A restarted delivery resumes from the journal and applies each change at most
 *   once.</li>
 *   <li>It checks that every target holds the candidate's state and reports the Git diff of the base worktree, the
 *   paths that changed outside the candidate since the fork, and whether the result is current or historical.</li>
 * </ol>
 * Delivery never commits, stages or moves a branch in the base worktree; the user reviews the uncommitted changes.
 * <p>
 * Only the holder of the campaign's {@link CampaignLock} may deliver it. A reader in any process sees each file or link
 * that delivery creates or replaces with its previous or new content, never part of it. Delivery checks each target's
 * live state just before it writes the target, and returns {@link ConcurrentEdit} without overwriting a target that
 * changed since the delivery was journaled.
 */
public final class Delivery
{
	private static final String TEMPORARY_SUFFIX = ".cat-delivery";
	private final CampaignStore store;
	private final WorkspacePort workspace;
	private final Forks forks;
	private final JsonMapper json;
	private final FileReplacer replacer;
	private final PromptCertificationHistoryJson historyCodec;
	private final Consumer<DeliveryChange> afterWrite;
	private final Set<Path> loaderPaths;

	/**
	 * Creates a delivery.
	 *
	 * @param store the store that holds the campaign's delivery journal
	 * @param workspace the optimization worktree
	 * @param forks compares the delivered paths with the base worktree's {@code HEAD}
	 * @param json the JSON mapper that reads and writes the prompt certification history
	 * @param replacer replaces the delivered files and links
	 * @throws NullPointerException if any of the arguments are null
	 */
	public Delivery(CampaignStore store, WorkspacePort workspace, Forks forks, JsonMapper json,
		FileReplacer replacer)
	{
		this(store, workspace, forks, json, replacer, Set.of());
	}

	/**
	 * Creates a delivery that compares live project loader files with the measured source.
	 *
	 * @param store the store that holds the campaign's delivery journal
	 * @param workspace the optimization worktree
	 * @param forks compares the delivered paths with the base worktree's {@code HEAD}
	 * @param json the JSON mapper that reads and writes the prompt certification history
	 * @param replacer replaces the delivered files and links
	 * @param loaderPaths the project loader paths that can change applicability
	 * @throws NullPointerException if an argument or loader path is null
	 */
	public Delivery(CampaignStore store, WorkspacePort workspace, Forks forks, JsonMapper json,
		FileReplacer replacer, Set<Path> loaderPaths)
	{
		this(store, workspace, forks, json, replacer, loaderPaths, _ ->
		{
		});
	}

	/**
	 * Creates a delivery that reports each written change.
	 *
	 * @param store the store that holds the campaign's delivery journal
	 * @param workspace the optimization worktree
	 * @param forks compares the delivered paths with the base worktree's {@code HEAD}
	 * @param json the JSON mapper that reads and writes the prompt certification history
	 * @param replacer replaces the delivered files and links
	 * @param afterWrite receives each change after its target is written and before the journal records it; an
	 *   exception that it throws stops the delivery at that point, as a crash would
	 * @throws NullPointerException if any of the arguments are null
	 */
	public Delivery(CampaignStore store, WorkspacePort workspace, Forks forks, JsonMapper json,
		FileReplacer replacer, Consumer<DeliveryChange> afterWrite)
	{
		this(store, workspace, forks, json, replacer, Set.of(), afterWrite);
	}

	/**
	 * Creates a delivery with the loader paths and delivery observer supplied by its caller.
	 *
	 * @param store the store that holds the campaign's delivery journal
	 * @param workspace the optimization worktree
	 * @param forks compares the delivered paths with the base worktree's {@code HEAD}
	 * @param json the mapper for the prompt certification history
	 * @param replacer replaces the delivered files and links
	 * @param loaderPaths the project loader paths that can change applicability
	 * @param afterWrite receives each change after it is written and before it is journaled
	 * @throws NullPointerException if an argument or loader path is null
	 */
	private Delivery(CampaignStore store, WorkspacePort workspace, Forks forks, JsonMapper json,
		FileReplacer replacer, Set<Path> loaderPaths, Consumer<DeliveryChange> afterWrite)
	{
		requireThat(store, "store").isNotNull();
		requireThat(workspace, "workspace").isNotNull();
		requireThat(forks, "forks").isNotNull();
		requireThat(json, "json").isNotNull();
		requireThat(replacer, "replacer").isNotNull();
		requireThat(afterWrite, "afterWrite").isNotNull();
		this.store = store;
		this.workspace = workspace;
		this.forks = forks;
		this.json = json;
		this.replacer = replacer;
		this.historyCodec = new PromptCertificationHistoryJson(json);
		this.afterWrite = afterWrite;
		this.loaderPaths = Set.copyOf(loaderPaths);
	}

	/**
	 * Delivers a candidate, or resumes its interrupted delivery. When the user kept the incumbent, delivers its prompt
	 * tests alone.
	 *
	 * @param campaignId the campaign's identity
	 * @param request the user's delivery request, which names the selected candidate and the label it carries, or null
	 *   if the user kept the incumbent
	 * @param selected the selected candidate's overlay, or the incumbent's if the user kept it; its fork's root is the
	 *   base worktree
	 * @param working the working candidate's overlay, which the optimization worktree holds unless the selected
	 *   candidate was already materialized there
	 * @param promptSources the participating prompt sources: paths relative to the base worktree, or absolute paths of
	 *   read-only external participants; a change outside the candidate at or below one of them makes the result
	 *   historical
	 * @param entry the entry to append to the target's prompt certification history in the base worktree: the prompt
	 *   certification record of a prompt certified request, or a delivery entry with the request's label, or labelled
	 *   {@code incumbent kept} if the user kept the incumbent
	 * @param tests the confirmed prompt tests to write, which every delivery writes whatever its label
	 * @return the result; a {@link Delivered} result carries no label when the user kept the incumbent
	 * @throws NullPointerException if {@code campaignId}, {@code selected}, {@code working}, {@code promptSources},
	 *   {@code entry} or {@code tests} are null
	 * @throws IllegalArgumentException if the request's label never delivers a candidate, if {@code selected} changes
	 *   an external file, if the request names a different candidate than {@code selected}, if {@code selected} and
	 *   {@code working} have different forks, if {@code entry}'s label differs from the delivery's, if a kept
	 *   incumbent changes a file, or if a prompt test cannot be written as a regression scenario
	 * @throws IllegalStateException if the campaign already journals the delivery of another candidate
	 * @throws IOException if a file cannot be read or written, if Git fails, or if the target's prompt certification
	 *   history does not describe a valid history
	 */
	public DeliveryResult deliver(String campaignId, DeliveryRequest request, Overlay selected, Overlay working,
		Set<Path> promptSources, HistoryEntry entry, List<DeliveredTest> tests)
		throws IOException
	{
		requireThat(campaignId, "campaignId").isNotNull();
		requireThat(selected, "selected").isNotNull();
		requireThat(working, "working").isNotNull();
		requireThat(promptSources, "promptSources").isNotNull();
		requireThat(tests, "tests").isNotNull();
		requireThat(entry, "entry").isNotNull();
		Outcome label = null;
		if (request != null)
		{
			label = request.label();
			requireDeliverable(label);
			requireThat(request.candidate().snapshot(), "request.candidate().snapshot()").
				isEqualTo(selected.identity(), "selected.identity()");
		}
		else if (!selected.entries().isEmpty())
		{
			throw new IllegalArgumentException("The kept incumbent changes " + selected.entries().keySet() + ", but " +
				"keeping the incumbent delivers its prompt tests alone.");
		}
		requireEntry(label, entry);
		requireThat(working.fork(), "working.fork()").isEqualTo(selected.fork(), "selected.fork()");
		DeliveryPlan.requireProjectChanges(selected);

		Optional<DeliveryJournal> recorded = store.loadJournal(campaignId);
		if (recorded.isPresent() && !recorded.get().candidate().equals(selected.identity()))
		{
			throw new IllegalStateException("Campaign " + campaignId + " already journals the delivery of candidate " +
				recorded.get().candidate().hex() + ", not of " + selected.identity().hex() + ".");
		}

		Optional<UnownedChange> unowned = prepareWorktree(selected, working);
		if (unowned.isPresent())
			return unowned.get();

		Path base = selected.fork().root();
		Set<Path> externalPaths = externalPaths(selected);
		DeliveryJournal journal;
		if (recorded.isPresent())
			journal = recorded.get();
		else
		{
			// The history is read after the scan: a user's edit in between makes the scanned preimage differ from the
			// live file, so delivery stops before overwriting that edit instead of dropping the records it added
			FileInventory current = InventoryScanner.scan(base, externalPaths);
			if (label != null)
			{
				Path target = entry.target();
				Optional<FileEntry> original = selected.fork().entry(target);
				Optional<PathState> live = liveState(base.resolve(target));
				if (!original.equals(live))
					return new Conflicted(List.of(new DeliveryConflict(DeliveryConflict.Kind.TARGET_CHANGED,
						target, target, targetHash(original.orElse(null)), targetHash(live.orElse(null)))));
			}
			Map<Path, FileContent> additionalFiles = new HashMap<>();
			Path historyFile = PromptTestLocations.promptCertificationHistory(entry.target());
			PromptCertificationHistory history = PromptCertificationHistory.EMPTY;
			// Anything else at the path is a conflict that the plan reports
			if (current.entry(historyFile).orElse(null) instanceof RegularFile)
				history = historyCodec.read(base.resolve(historyFile));
			else
			{
				// An earlier version of CAT kept the history in another file, which a delivery leaves in place
				Path earlierFile = PromptTestLocations.earlierPromptCertificationHistory(entry.target());
				if (current.entry(historyFile).isEmpty() && current.entry(earlierFile).orElse(null) instanceof RegularFile)
					history = historyCodec.read(base.resolve(earlierFile));
			}
			additionalFiles.put(historyFile, new FileContent(historyCodec.write(history.appended(entry))));
			DeliveryPlan plan = DeliveryPlan.of(selected, current, testFiles(selected, tests), additionalFiles);
			if (!plan.conflicts().isEmpty())
				return new Conflicted(plan.conflicts());
			journal = new DeliveryJournal(selected.identity(), plan.changes(), 0);
			store.writeJournal(campaignId, journal);
		}

		for (int i = journal.applied(); i < journal.changes().size(); ++i)
		{
			DeliveryChange change = journal.changes().get(i);
			Path file = base.resolve(change.target());
			Optional<PathState> live = liveState(file);
			if (!live.equals(change.postimage()))
			{
				if (!live.equals(change.preimage()))
					return new ConcurrentEdit(change, i);
				apply(change, file);
				afterWrite.accept(change);
			}
			journal = journal.withApplied(i + 1);
			store.writeJournal(campaignId, journal);
		}
		return verify(label, selected, journal, externalPaths, promptSources);
	}

	/**
	 * Describes a target's bytes or its changed identity without reading through links.
	 *
	 * @param state the file state, or null when absent
	 * @return its hash or identity
	 */
	private static String targetHash(PathState state)
	{
		if (state instanceof RegularFile file)
			return file.contentHash().hex();
		if (state == null)
			return "missing";
		return state.toString();
	}

	/**
	 * Rejects a history entry that does not match the delivery's label.
	 *
	 * @param label the label of the delivery request, or {@code null} if the user kept the incumbent
	 * @param entry the history entry to write
	 * @throws IllegalArgumentException if {@code entry}'s label differs from the delivery's
	 */
	private static void requireEntry(Outcome label, HistoryEntry entry)
	{
		DeliveryLabel expected = DeliveryLabel.of(label);
		if (entry.label() != expected)
		{
			throw new IllegalArgumentException("A delivery labelled \"" + expected.label() + "\" requires a history " +
				"entry with that label, not \"" + entry.label().label() + "\".");
		}
	}

	/**
	 * Returns each prompt test's values file, regression scenario, workspace files and links, and example files.
	 * Delivery writes a draft's {@value PromptTestFiles#SCENARIO} and {@value PromptTestFiles#EXAMPLES} files unchanged.
	 * A checkout drops an empty directory, so delivery lists the draft's empty example directories in
	 * {@value ExamplesFile#NAME} when it has any. For an existing test whose confirmed draft records examples, delivery
	 * also removes forked regular example files that the draft omits, and a forked {@value ExamplesFile#NAME} once the
	 * draft has no empty example directory.
	 * It writes each workspace link at the path the draft holds it, and each other workspace file at the path the draft
	 * read it from, which may be the target of a link that leads outside {@value PromptTestFiles#WORKSPACE}.
	 * <p>
	 * Other prompt tests may read the file that such a link reaches, so a draft that changes a file that the fork
	 * records there, or whether trials run it executable, leaves that file alone. Instead, the link becomes a copy that
	 * holds the change, and a link to a directory becomes a directory of copies of every workspace file below it.
	 * <p>
	 * Each test's lint record is written as {@value LintRecordFile#NAME} beside its scenario. A test without one gets
	 * none, and a forked {@value LintRecordFile#NAME} of a recorded test is removed as stale.
	 * <p>
	 * A test that carries tuned-assertion caches gets each as the files of {@code calibration/<assertion id>/} beside its
	 * scenario, and every forked regular file in {@value TunedAssertionCacheFiles#FOLDER} that those caches do not
	 * write is removed as stale, which deletes the folder of an assertion that the test no longer has. A test without
	 * caches keeps its recorded ones.
	 * <p>
	 * A test that the contract author wrote into the proposal itself has its workspace files and links under
	 * {@value PromptTestFiles#WORKSPACE}. A test that delivery creates gets a new scenario titled with its identifier. A
	 * test that edits a recorded scenario keeps that scenario's title and design goals; a recorded scenario that does not
	 * follow the scenario format is replaced as a created one would be. A workspace file whose recorded file holds the
	 * same bytes keeps that content, and recorded files that the test no longer names are kept.
	 * <p>
	 * A delivered workspace file has the execute bits when trials run it executable, so a recorded file that the
	 * candidate does not write gains them, even if its bytes are unchanged. It loses them only if a draft removed them
	 * and trials run it without: otherwise a recorded file keeps its mode, as in a contract that does not say so.
	 *
	 * @param selected the delivered overlay, whose recorded files the edited scenarios start from
	 * @param tests the prompt tests
	 * @return the test files
	 * @throws IOException if a recorded file cannot be read
	 */
	private TestFiles testFiles(Overlay selected, List<DeliveredTest> tests) throws IOException
	{
		Map<Path, FileContent> files = new HashMap<>();
		Map<Path, Path> links = new HashMap<>();
		Set<Path> createdDirectories = new LinkedHashSet<>();
		Set<Path> expandedLinks = new HashSet<>();
		Set<Path> deletedFiles = new HashSet<>();
		Map<Path, Boolean> trialExecutable = new HashMap<>();
		for (DeliveredTest test : tests)
		{
			Path directory = test.location().directory();
			StringWriter values = new StringWriter();
			ValuesFile.write(json, test.testCases(), values);
			files.put(directory.resolve(ValuesFile.NAME), new FileContent(values.toString().getBytes(UTF_8)));

			Path lintFile = directory.resolve(LintRecordFile.NAME);
			if (test.lintRecord().isPresent())
			{
				StringWriter lint = new StringWriter();
				LintRecordFile.write(json, test.lintRecord().get(), lint);
				files.put(lintFile, new FileContent(lint.toString().getBytes(UTF_8)));
			}
			else if (!test.location().created() &&
				selected.fork().entry(lintFile).orElse(null) instanceof RegularFile)
			{
				deletedFiles.add(lintFile);
			}

			if (test.calibration().isPresent())
			{
				Path calibration = directory.resolve(TunedAssertionCacheFiles.FOLDER);
				Set<Path> written = new HashSet<>();
				for (TunedAssertionCache cache : test.calibration().get().values())
				{
					Path folder = calibration.resolve(cache.assertionId());
					for (Entry<String, byte[]> file : TunedAssertionCacheFiles.write(json, cache).entrySet())
					{
						Path path = folder.resolve(file.getKey());
						files.put(path, new FileContent(file.getValue()));
						written.add(path);
					}
				}
				if (!test.location().created())
				{
					for (Entry<Path, FileEntry> recorded : selected.fork().entries().entrySet())
					{
						Path path = recorded.getKey();
						if (recorded.getValue() instanceof RegularFile && path.startsWith(calibration) &&
							!written.contains(path))
						{
							deletedFiles.add(path);
						}
					}
				}
			}

			Path scenarioPath = directory.resolve(PromptTestFiles.SCENARIO);
			Path own = directory.resolve(PromptTestFiles.WORKSPACE);
			if (test.location().created())
				createdDirectories.add(directory);
			Optional<Draft> testDraft = test.draft();
			if (testDraft.isPresent())
			{
				Draft draft = testDraft.get();
				Set<Path> copied = copiedLinksOf(test, draft, selected.fork());
				for (WorkspaceFile workspaceFile : test.workspaceFiles())
				{
					Path path = Path.of(workspaceFile.path());
					Path file;
					if (copied.stream().anyMatch(path::startsWith) || workspaceFile.source().isEmpty())
						file = own.resolve(path);
					else
						file = Path.of(workspaceFile.source());
					if (workspaceFile.link())
						links.put(file, Path.of(workspaceFile.content()));
					else
					{
						files.put(file, new FileContent(workspaceFile.bytes()));
						// A recorded file that stays reached through a link already runs as recorded, so its mode stays. Tests
						// may share a file, which stays executable if any of them runs it
						boolean runs = TestWorkspace.runsExecutable(workspaceFile, test.scenario().stubDirectory(),
							test.testCases());
						if ((runs || workspaceFile.executableRemoved()) &&
							(file.startsWith(own) || !(selected.fork().entry(file).orElse(null) instanceof RegularFile)))
						{
							trialExecutable.merge(file, runs, Boolean::logicalOr);
						}
					}
				}
				for (Entry<String, String> link : draft.copiedLinks().entrySet())
				{
					Path path = Path.of(link.getKey());
					if (!copied.contains(path))
						links.put(own.resolve(path), Path.of(link.getValue()));
					else if (selected.fork().entry(own.resolve(path)).orElse(null) instanceof SymbolicLink &&
						!files.containsKey(own.resolve(path)))
					{
						expandedLinks.add(own.resolve(path));
					}
				}
				Path examples = directory.resolve(PromptTestFiles.EXAMPLES);
				for (Entry<String, FileContent> example : draft.exampleFiles().entrySet())
					files.put(examples.resolve(example.getKey()), example.getValue());
				Set<String> emptyDirectories = ExamplesFile.emptyDirectories(draft.exampleFiles().keySet(),
					draft.exampleDirectories());
				if (!emptyDirectories.isEmpty())
				{
					StringWriter listing = new StringWriter();
					ExamplesFile.write(json, emptyDirectories, listing);
					files.put(directory.resolve(ExamplesFile.NAME), new FileContent(listing.toString().getBytes(UTF_8)));
				}
				if (!test.location().created())
					deletedFiles.addAll(obsoleteExampleFiles(selected.fork(), directory, draft, emptyDirectories));
				files.put(scenarioPath, new FileContent(test.scenarioFile(null).getBytes(UTF_8)));
				continue;
			}

			String recorded = null;
			if (!test.location().created())
			{
				recorded = workspace.readFile(selected, scenarioPath).map(file -> new String(file.bytes(), UTF_8)).
					orElse(null);
			}
			for (WorkspaceFile workspaceFile : test.workspaceFiles())
			{
				Path file = own.resolve(workspaceFile.path());
				if (workspaceFile.link())
				{
					links.put(file, Path.of(workspaceFile.content()));
					continue;
				}
				byte[] content = workspaceFile.bytes();
				boolean executable = TestWorkspace.runsExecutable(workspaceFile, test.scenario().stubDirectory(),
					test.testCases());
				if (recorded != null)
				{
					Optional<FileContent> before = workspace.readFile(selected, file);
					// The plan decides the execute bits of a recorded regular file that the candidate does not write. A file
					// reached through a link is left alone unless it is marked executable
					if (before.isPresent() && Arrays.equals(before.get().bytes(), content) &&
						(selected.entries().containsKey(file) || !executable ||
						!workspaceFile.executable() && !(selected.fork().entry(file).orElse(null) instanceof RegularFile)))
					{
						continue;
					}
				}
				files.put(file, new FileContent(content));
				if (executable)
					trialExecutable.put(file, true);
			}
			String scenario = test.scenarioFile(recorded);
			files.put(scenarioPath, new FileContent(scenario.getBytes(UTF_8)));
		}
		return new TestFiles(files, links, createdDirectories, expandedLinks, deletedFiles, trialExecutable);
	}

	/**
	 * Returns the forked regular example files omitted by a draft that recorded example membership, with the forked
	 * {@value ExamplesFile#NAME} if the draft has no empty example directory.
	 *
	 * @param fork the files recorded at the fork
	 * @param directory the prompt test directory relative to the project
	 * @param draft the confirmed draft
	 * @param emptyDirectories the draft's empty example directories
	 * @return the paths of the obsolete regular files
	 */
	private static List<Path> obsoleteExampleFiles(FileInventory fork, Path directory, Draft draft,
		Set<String> emptyDirectories)
	{
		if (draft.exampleFiles().isEmpty() && draft.exampleDirectories().isEmpty())
			return List.of();
		Path examples = directory.resolve(PromptTestFiles.EXAMPLES);
		List<Path> obsolete = new ArrayList<>(fork.entries().entrySet().stream().
			filter(entry -> entry.getValue() instanceof RegularFile).
			map(Entry::getKey).filter(path -> path.startsWith(examples) && !path.equals(examples)).
			filter(path -> !draft.exampleFiles().containsKey(PortablePaths.text(examples.relativize(path)))).
			toList());
		Path examplesFile = directory.resolve(ExamplesFile.NAME);
		if (emptyDirectories.isEmpty() && fork.entry(examplesFile).orElse(null) instanceof RegularFile)
			obsolete.add(examplesFile);
		return obsolete;
	}

	/**
	 * Returns the links of a draft that delivery writes as copies: each link that leads outside
	 * {@value PromptTestFiles#WORKSPACE} to a file, or to a directory holding a file, that the fork records with other
	 * content than the draft's workspace file, or whose execute bit the draft changed, unless trials run the file as
	 * recorded.
	 *
	 * @param test the prompt test
	 * @param draft the test's draft
	 * @param fork the files recorded at the fork
	 * @return the links' paths, relative to the test's {@value PromptTestFiles#WORKSPACE} directory
	 */
	private static Set<Path> copiedLinksOf(DeliveredTest test, Draft draft, FileInventory fork)
	{
		Set<Path> copied = new HashSet<>();
		boolean hasModes = PortableFiles.hasModes(fork.root());
		for (WorkspaceFile workspaceFile : test.workspaceFiles())
		{
			if (workspaceFile.link() || workspaceFile.source().isEmpty())
				continue;
			if (!(fork.entry(Path.of(workspaceFile.source())).orElse(null) instanceof RegularFile recorded))
				continue;
			boolean modeChanged = false;
			if (hasModes)
			{
				// A stub runs executable whatever its file says, so only the draft's own file shows a change
				if (recorded.permissions().contains(PosixFilePermission.OWNER_EXECUTE))
				{
					modeChanged = workspaceFile.executableRemoved() &&
						!TestWorkspace.runsExecutable(workspaceFile, test.scenario().stubDirectory(), test.testCases());
				}
				else
					modeChanged = workspaceFile.executable();
			}
			if (!modeChanged && recorded.contentHash().equals(Sha256.of(workspaceFile.bytes())))
				continue;
			Path path = Path.of(workspaceFile.path());
			for (String link : draft.copiedLinks().keySet())
			{
				if (path.startsWith(link))
					copied.add(Path.of(link));
			}
		}
		return copied;
	}

	/**
	 * Rejects a label that never accompanies a delivered candidate.
	 *
	 * @param label the label of the delivery request
	 * @throws IllegalArgumentException if {@code label} is not {@code prompt certified},
	 *   {@code improved, prompt not certified} or {@code prompt not certified}
	 */
	private static void requireDeliverable(Outcome label)
	{
		requireThat(label, "label").isNotNull();
		boolean deliverable = switch (label)
		{
			case PROMPT_CERTIFIED, IMPROVED_PROMPT_NOT_CERTIFIED, PROMPT_NOT_CERTIFIED -> true;
			case BELOW_MINIMUM, BELOW_CONTROL, BELOW_INCUMBENT, INCONCLUSIVE, STOPPED_FOR_CONTRACT_REVISION,
				STOPPED_FOR_TEST_REVISION, TESTING_ENVIRONMENT_CHANGED, UNSUPPORTED_INSTRUCTION_SOURCE,
				INELIGIBLE_TRIAL_EFFECT, UNSUPPORTED_OUTPUT, UNSUPPORTED_TEST_INTERACTION,
				INVALID_STATISTICAL_ASSUMPTIONS -> false;
		};
		if (!deliverable)
		{
			throw new IllegalArgumentException("A delivered candidate is labelled \"prompt certified\", \"improved, " +
				"prompt not certified\" or \"prompt not certified\", but the request is labelled \"" + label.label() + "\".");
		}
	}

	/**
	 * Checks that the optimization worktree holds only recorded content, and materializes the selected candidate there
	 * if the worktree holds the working candidate instead.
	 *
	 * @param selected the selected candidate
	 * @param working the working candidate
	 * @return the unrecorded differences between the working candidate and the worktree, or empty if there are none
	 * @throws IOException if the worktree cannot be read or written
	 */
	private Optional<UnownedChange> prepareWorktree(Overlay selected, Overlay working) throws IOException
	{
		workspace.reconnectWorktree(working);
		Map<Path, FileEntry> worktree = projectEntries(workspace.scanWorktree());
		if (worktree.equals(projectEntries(selected.snapshot())))
			return Optional.empty();
		Map<Path, FileEntry> expected = projectEntries(working.snapshot());
		if (!worktree.equals(expected))
		{
			Path root = selected.fork().root();
			List<PathChange> changes = InventoryDiff.between(new FileInventory(root, expected),
				new FileInventory(root, worktree)).changes();
			return Optional.of(new UnownedChange(changes));
		}
		workspace.materialize(selected);
		return Optional.empty();
	}

	/**
	 * Returns the entries of an inventory that lie inside the project. The optimization worktree holds only these; the
	 * read-only external participants exist once, outside every worktree.
	 *
	 * @param inventory the inventory
	 * @return the entries keyed by a relative path
	 */
	private static Map<Path, FileEntry> projectEntries(FileInventory inventory)
	{
		Map<Path, FileEntry> entries = new HashMap<>();
		for (Entry<Path, FileEntry> entry : inventory.entries().entrySet())
		{
			if (!PortablePaths.isRooted(entry.getKey()))
				entries.put(entry.getKey(), entry.getValue());
		}
		return entries;
	}

	/**
	 * Returns the external paths that a scan of the base must cover: every read-only external participant that the
	 * fork recorded, so that a change made to one since the fork is reported.
	 *
	 * @param selected the selected candidate
	 * @return the absolute paths
	 */
	private static Set<Path> externalPaths(Overlay selected)
	{
		Set<Path> paths = new TreeSet<>();
		for (Path path : selected.fork().entries().keySet())
		{
			if (PortablePaths.isRooted(path))
				paths.add(path);
		}
		return paths;
	}

	/**
	 * Returns the live state of a target, read without following symbolic links.
	 *
	 * @param file the target
	 * @return the regular file, symbolic link or directory, a {@link SpecialFile} for any other kind of file, or empty
	 *   if nothing exists there
	 * @throws IOException if the target cannot be read
	 */
	private static Optional<PathState> liveState(Path file) throws IOException
	{
		BasicFileAttributes attributes;
		try
		{
			attributes = Files.readAttributes(file, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
		}
		catch (NoSuchFileException _)
		{
			return Optional.empty();
		}
		if (attributes.isSymbolicLink())
			return Optional.of(new SymbolicLink(Files.readSymbolicLink(file)));
		if (attributes.isDirectory())
			return Optional.of(new Directory());
		if (!attributes.isRegularFile())
			return Optional.of(new SpecialFile());
		return Optional.of(new RegularFile(Sha256.of(Files.readAllBytes(file)), PortableFiles.mode(file)));
	}

	/**
	 * Applies one change to a target whose live state matches the change's preimage.
	 *
	 * @param change the change
	 * @param file the target
	 * @throws IOException if the target cannot be written
	 */
	private void apply(DeliveryChange change, Path file) throws IOException
	{
		switch (change)
		{
			case Create create ->
			{
				Files.createDirectories(file.getParent());
				replace(file, create.content(), create.permissions());
			}
			case Edit edit -> replace(file, edit.content(), edit.permissions());
			case WriteLink link ->
			{
				Files.createDirectories(file.getParent());
				replaceWithLink(file, link.linkTarget());
			}
			case Delete _ ->
			{
				Files.delete(file);
				PortableFiles.forceDirectory(file.getParent());
			}
			case ReplaceLinkWithDirectory _ ->
			{
				Files.delete(file);
				Files.createDirectory(file);
				PortableFiles.forceDirectory(file.getParent());
			}
		}
	}

	/**
	 * Replaces a file atomically: the content is written to a temporary sibling, forced to the storage device, given
	 * its mode, and renamed over the file. A crash leaves either the old or the new file; the next delivery run
	 * replaces a leftover temporary file.
	 *
	 * @param file the file
	 * @param content the file's new bytes
	 * @param permissions the file's new mode
	 * @throws IOException if the file cannot be written
	 */
	private void replace(Path file, FileContent content, Set<PosixFilePermission> permissions)
		throws IOException
	{
		Path temporary = file.resolveSibling("." + file.getFileName() + TEMPORARY_SUFFIX);
		Files.write(temporary, content.bytes(), StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING,
			StandardOpenOption.WRITE);
		force(temporary);
		PortableFiles.setMode(temporary, permissions);
		replacer.replace(temporary, file);
		PortableFiles.forceDirectory(file.getParent());
	}

	/**
	 * Replaces a path with a symbolic link atomically: the link is created as a temporary sibling and renamed over the
	 * path. A crash leaves either the old path or the new link; the next delivery run replaces a leftover temporary
	 * link.
	 *
	 * @param file       the path
	 * @param linkTarget the link's target, relative to the link's directory
	 * @throws IOException if the link cannot be created
	 */
	private void replaceWithLink(Path file, Path linkTarget) throws IOException
	{
		Path temporary = file.resolveSibling("." + file.getFileName() + TEMPORARY_SUFFIX);
		Files.deleteIfExists(temporary);
		Files.createSymbolicLink(temporary, linkTarget);
		replacer.replace(temporary, file);
		PortableFiles.forceDirectory(file.getParent());
	}

	/**
	 * Forces a file to the storage device.
	 *
	 * @param path the file
	 * @throws IOException if it cannot be forced
	 */
	private static void force(Path path) throws IOException
	{
		try (FileChannel channel = FileChannel.open(path, StandardOpenOption.READ))
		{
			channel.force(true);
		}
	}

	/**
	 * Checks that every target holds the candidate's state and reports the delivered result.
	 *
	 * @param label the label that the delivered result carries, or {@code null} if the user kept the incumbent
	 * @param selected the delivered candidate
	 * @param journal the completed journal
	 * @param externalPaths the external paths that a scan of the base covers
	 * @param promptSources the participating prompt sources
	 * @return the delivered result, or {@link VerificationFailed} if a target does not hold the candidate's state
	 * @throws IOException if a file cannot be read or Git fails
	 */
	private DeliveryResult verify(Outcome label, Overlay selected, DeliveryJournal journal,
		Set<Path> externalPaths, Set<Path> promptSources) throws IOException
	{
		Path base = selected.fork().root();
		List<Path> mismatched = new ArrayList<>();
		for (DeliveryChange change : journal.changes())
		{
			if (!liveState(base.resolve(change.target())).equals(change.postimage()))
				mismatched.add(change.target());
		}
		if (!mismatched.isEmpty())
			return new VerificationFailed(mismatched);

		FileInventory current = InventoryScanner.scan(base, externalPaths);
		// The journal's targets hold the delivered state, which includes files written beside the candidate. A prompt
		// source that the candidate edited is therefore not a base-only change; the delivered changes report it.
		Set<Path> delivered = new HashSet<>();
		for (DeliveryChange change : journal.changes())
			delivered.add(change.target());
		List<Path> baseOnlyChanges = InventoryDiff.between(selected.snapshot(), current).changes().stream().
			map(PathChange::path).filter(path -> !delivered.contains(path)).sorted().toList();
		List<Path> baseOnlyPromptSourceChanges = baseOnlyChanges.stream().
			filter(path -> promptSources.stream().anyMatch(path::startsWith)).toList();
		List<MeasurementCondition> changed = List.of();
		if (baseOnlyChanges.stream().anyMatch(loaderPaths::contains))
			changed = List.of(MeasurementCondition.LOADER_CONFIGURATION);
		boolean promptChanged = !baseOnlyPromptSourceChanges.isEmpty();
		Applicability.Status status = Applicability.Status.CURRENT;
		if (promptChanged || !changed.isEmpty())
			status = Applicability.Status.HISTORICAL;
		Applicability applicability = new Applicability(status, promptChanged, changed);
		return new Delivered(label, applicability, baseOnlyPromptSourceChanges, baseOnlyChanges, journal.changes(),
			forks.diff(base, journal.changes().stream().map(DeliveryChange::target).toList()));
	}
}
