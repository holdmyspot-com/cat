package com.holdmyspot.cat.common.optimizer.campaign;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.PortablePaths;
import com.holdmyspot.cat.common.optimizer.contract.Cell;
import com.holdmyspot.cat.common.optimizer.contract.PromptCertificationScope;
import com.holdmyspot.cat.common.optimizer.contract.Contract;
import com.holdmyspot.cat.common.optimizer.inventory.FileEntry;
import com.holdmyspot.cat.common.optimizer.inventory.FileEntry.RegularFile;
import com.holdmyspot.cat.common.optimizer.inventory.FileInventory;
import com.holdmyspot.cat.common.optimizer.inventory.Sha256;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;

/**
 * What a delivered prompt certification claims and the conditions it was measured under, kept in the project after the
 * campaign's files are removed.
 * <p>
 * The record holds the prompt certification's index, scope, parameters, per-cell counts, per-assertion control and
 * incumbent pairs, the content hash of each delivered prompt file, and every measurement condition that the attempt
 * recorded, which names the prompt sources and the contract by hash. It holds no trial, so its size depends only on the
 * number of cells, assertions, prompt files and conditions.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 *
 * @param target the campaign's target, relative to the project
 * @param promptCertificationIndex the prompt certification index {@code i} of the prompt certified attempt
 * @param scope the prompt certification scope that the user confirmed
 * @param parameters the minimum pass rate, comparison margin and significance level of the prompt certification's claim
 * @param cells the prompt certified attempt's counts of each cell, in cell order
 * @param promptFiles the content hash of each delivered prompt file, keyed by its path relative to the project
 * @param identity the measurement conditions that the attempt was measured under
 * @param snapshot the frozen candidate's snapshot digest, or empty for a record predating it
 */
public record PromptCertificationRecord(Path target, int promptCertificationIndex, PromptCertificationScope scope,
	PromptCertificationParameters parameters, List<CellResult> cells, Map<Path, Sha256> promptFiles,
	MeasurementIdentity identity, Optional<Sha256> snapshot) implements HistoryEntry
{
	/**
	 * Creates a record.
	 *
	 * @param target the campaign's target, relative to the project
	 * @param promptCertificationIndex the prompt certification index {@code i} of the prompt certified attempt
	 * @param scope the prompt certification scope that the user confirmed
	 * @param parameters the minimum pass rate, comparison margin and significance level of the prompt certification's
	 *   claim
	 * @param cells the prompt certified attempt's counts of each cell, in cell order
	 * @param promptFiles the content hash of each delivered prompt file, keyed by its path relative to the project
	 * @param identity the measurement conditions that the attempt was measured under
	 * @param snapshot the frozen candidate's snapshot digest, or empty for a record predating it
	 * @throws NullPointerException if any of the arguments are null, or {@code cells} or {@code promptFiles} contain
	 *   null
	 * @throws IllegalArgumentException if {@code target} or a prompt file's path is absolute or empty, or if
	 *   {@code promptCertificationIndex} is not positive
	 */
	public PromptCertificationRecord
	{
		requireThat(target, "target").isNotNull();
		requireThat(PortablePaths.isRooted(target), "isRooted(target)").isFalse();
		requireThat(target.toString(), "target").isNotEmpty();
		requireThat(promptCertificationIndex, "promptCertificationIndex").isPositive();
		requireThat(scope, "scope").isNotNull();
		requireThat(parameters, "parameters").isNotNull();
		requireThat(cells, "cells").isNotNull();
		requireThat(promptFiles, "promptFiles").isNotNull();
		requireThat(identity, "identity").isNotNull();
		requireThat(snapshot, "snapshot").isNotNull();
		for (Path file : promptFiles.keySet())
		{
			requireThat(PortablePaths.isRooted(file), "promptFiles.isRooted(file)").withContext(file, "file").isFalse();
			requireThat(file.toString(), "promptFiles").isNotEmpty();
		}
		cells = List.copyOf(cells);
		promptFiles = Collections.unmodifiableMap(new TreeMap<>(promptFiles));
	}

	/**
	 * Creates a record without a frozen snapshot digest.
	 *
	 * @param target the campaign's target, relative to the project
	 * @param promptCertificationIndex the prompt certification index of the prompt certified attempt
	 * @param scope the prompt certification scope that the user confirmed
	 * @param parameters the prompt certification claim's parameters
	 * @param cells the prompt certified attempt's counts of each cell, in cell order
	 * @param promptFiles the content hash of each delivered prompt file, keyed by its path relative to the project
	 * @param identity the measurement conditions that the attempt was measured under
	 */
	public PromptCertificationRecord(Path target, int promptCertificationIndex, PromptCertificationScope scope,
		PromptCertificationParameters parameters, List<CellResult> cells, Map<Path, Sha256> promptFiles,
		MeasurementIdentity identity)
	{
		this(target, promptCertificationIndex, scope, parameters, cells, promptFiles, identity, Optional.empty());
	}

	/**
	 * Returns the record of a prompt certified attempt.
	 *
	 * @param campaign the campaign
	 * @param attempt the prompt certified attempt
	 * @param snapshot the files of the delivered candidate
	 * @param promptSources the participating prompt sources: paths relative to the project, or absolute paths of
	 *   read-only external participants, which the record omits
	 * @return the record
	 * @throws NullPointerException if any of the arguments are null
	 * @throws IllegalArgumentException if the campaign has no lineage of the attempt, or that lineage's contract has
	 *   no cell that the attempt counted
	 */
	public static PromptCertificationRecord of(Campaign campaign, PromptCertificationAttempt attempt,
		FileInventory snapshot,
		Set<Path> promptSources)
	{
		requireThat(campaign, "campaign").isNotNull();
		requireThat(attempt, "attempt").isNotNull();
		requireThat(snapshot, "snapshot").isNotNull();
		requireThat(promptSources, "promptSources").isNotNull();
		Header header = campaign.header();
		Path target = header.root().relativize(header.target());
		Contract contract = contractOf(campaign, attempt);

		List<CellResult> cells = new ArrayList<>();
		for (Entry<String, CellCounts> entry : new TreeMap<>(attempt.counts()).entrySet())
		{
			String cell = entry.getKey();
			String test = contract.findCell(cell).map(Cell::testId).orElseThrow(() ->
				new IllegalArgumentException("The contract of lineage " + attempt.lineage() + " has no cell " + cell));
			CellCounts counts = entry.getValue();
			cells.add(new CellResult(test, cell, counts.passes(), counts.failures(),
				attempt.pairing(Reference.CONTROL, cell).comparisons(),
				attempt.pairing(Reference.INCUMBENT, cell).comparisons()));
		}

		return new PromptCertificationRecord(target, attempt.index(), contract.profiles().scope(), attempt.parameters(),
			cells, promptFilesOf(snapshot, promptSources), attempt.identity(), Optional.of(attempt.candidate().snapshot()));
	}

	/**
	 * Returns the measured cells of each harness recorded for this attempt.
	 *
	 * @return the cell identifiers in cell order, keyed by recorded harness in name order. An older record that
	 *   names only a campaign-wide harness and has no cell results lists that harness with no cells.
	 */
	public Map<String, List<String>> harnessCells()
	{
		Map<String, List<String>> harnesses = new TreeMap<>();
		for (CellResult result : cells)
		{
			String cell = result.cell();
			String harness = identity.valueOf(cell, MeasurementCondition.PROVIDER);
			if (harness != null)
				harnesses.computeIfAbsent(harness, _ -> new ArrayList<>()).add(cell);
		}
		if (cells.isEmpty())
			HistoryEntry.super.harness().ifPresent(harness -> harnesses.put(harness, List.of()));
		harnesses.replaceAll((_, result) -> List.copyOf(result));
		return Collections.unmodifiableMap(harnesses);
	}

	@Override
	public Optional<String> harness()
	{
		Set<String> harnesses = harnessCells().keySet();
		if (harnesses.size() == 1)
			return Optional.of(harnesses.iterator().next());
		return Optional.empty();
	}

	/**
	 * Returns the content hash of each delivered prompt file.
	 *
	 * @param snapshot the files of the delivered snapshot
	 * @param promptSources the participating prompt sources: paths relative to the project, or absolute paths of
	 *   read-only external participants, which are omitted
	 * @return the hashes, keyed by the file's path relative to the project
	 */
	static Map<Path, Sha256> promptFilesOf(FileInventory snapshot, Set<Path> promptSources)
	{
		Map<Path, Sha256> promptFiles = new TreeMap<>();
		for (Entry<Path, FileEntry> entry : snapshot.entries().entrySet())
		{
			Path path = entry.getKey();
			if (!PortablePaths.isRooted(path) && entry.getValue() instanceof RegularFile file &&
				promptSources.stream().anyMatch(path::startsWith))
			{
				promptFiles.put(path, file.contentHash());
			}
		}
		return promptFiles;
	}

	@Override
	public DeliveryLabel label()
	{
		return DeliveryLabel.PROMPT_CERTIFIED;
	}

	/**
	 * Returns the contract that an attempt was prompt certified under.
	 *
	 * @param campaign the campaign
	 * @param attempt the attempt
	 * @return the contract of the attempt's lineage
	 */
	private static Contract contractOf(Campaign campaign, PromptCertificationAttempt attempt)
	{
		for (Lineage lineage : campaign.lineages())
		{
			if (lineage.number() == attempt.lineage())
				return lineage.contract();
		}
		throw new IllegalArgumentException("The campaign has no lineage " + attempt.lineage());
	}

	/**
	 * Decides whether the prompt certification applies to the current prompt files and conditions.
	 *
	 * @param currentPromptFiles the content hash of each recorded prompt file that exists now, keyed by its path
	 *   relative to the project
	 * @param known the conditions that CAT knows now
	 * @param minimumPassRate the minimum pass rate {@code p_min} that a prompt certification must prove now
	 * @return the applicability, naming each known change and each recorded condition that {@code known} lacks. If
	 *   {@code known} records another provider than the record, the harness-specific conditions are unchecked rather
	 *   than changed.
	 * @throws NullPointerException if any of the arguments are null
	 */
	public Applicability applicability(Map<Path, Sha256> currentPromptFiles, MeasurementIdentity known,
		BigDecimal minimumPassRate)
	{
		List<PromptCertificationParameter> notImplied = parameters.notImplying(
			PromptCertificationParameters.current(promptCertificationIndex, minimumPassRate));
		return applicability(this, currentPromptFiles, known, notImplied);
	}

	/**
	 * Decides whether an entry of the prompt certification history applies to the current prompt files and conditions.
	 *
	 * @param entry the entry
	 * @param currentPromptFiles the content hash of each recorded prompt file that exists now, keyed by its path
	 *   relative to the project
	 * @param known the conditions that CAT knows now
	 * @param notImplied the prompt certification parameters whose recorded value does not imply their current value
	 * @return the applicability, naming each known change and each recorded condition that {@code known} lacks. If
	 *   {@code known} records another provider than the entry, the harness-specific conditions are unchecked rather
	 *   than changed.
	 * @throws NullPointerException if any of the arguments are null
	 */
	static Applicability applicability(HistoryEntry entry, Map<Path, Sha256> currentPromptFiles,
		MeasurementIdentity known, List<PromptCertificationParameter> notImplied)
	{
		requireThat(currentPromptFiles, "currentPromptFiles").isNotNull();
		requireThat(known, "known").isNotNull();
		MeasurementIdentity identity = entry.identity();
		boolean promptContentChanged = !entry.promptFiles().equals(currentPromptFiles);
		known = observationsFor(entry, known);
		List<MeasurementCondition> changed = identity.differences(known);
		List<MeasurementCondition> unchecked = identity.unobservedBy(known);
		Applicability.Status status = Applicability.Status.CURRENT;
		if (promptContentChanged || !changed.isEmpty() || !notImplied.isEmpty())
			status = Applicability.Status.HISTORICAL;
		return new Applicability(status, promptContentChanged, changed, notImplied, unchecked);
	}

	/**
	 * Scopes observations from one live provider to the conditions it can verify in a recorded delivery.
	 *
	 * @param entry the delivery
	 * @param known the current observations
	 * @return the applicable observations
	 */
	private static MeasurementIdentity observationsFor(HistoryEntry entry, MeasurementIdentity known)
	{
		String knownProvider = known.values().get(MeasurementCondition.PROVIDER);
		if (knownProvider == null)
			return known;
		String recordedProvider = entry.identity().values().get(MeasurementCondition.PROVIDER);
		if (entry instanceof PromptCertificationRecord record)
		{
			Map<String, List<String>> harnessCells = record.harnessCells();
			if (harnessCells.size() > 1 || recordedProvider == null && !harnessCells.isEmpty())
			{
				return observationsInCells(known, harnessCells.getOrDefault(knownProvider, List.of()),
					entry.identity().values().get(MeasurementCondition.EVALUATOR_HARNESS));
			}
		}
		if (recordedProvider != null && !recordedProvider.equals(knownProvider))
			return known.withoutHarnessSpecific();
		return known;
	}

	/**
	 * Assigns a single live harness's environment observations only to its own measured cells.
	 *
	 * @param known the observations from one live harness
	 * @param matchingCells the measured cells for that harness
	 * @param evaluatorHarness the owning evaluator harness, or null for an earlier record without one
	 * @return the shared observations and the matched harness's local observations
	 */
	private static MeasurementIdentity observationsInCells(MeasurementIdentity known, List<String> matchingCells,
		String evaluatorHarness)
	{
		Map<MeasurementCondition, String> shared = new EnumMap<>(MeasurementCondition.class);
		shared.putAll(known.withoutHarnessSpecific().values());
		shared.remove(MeasurementCondition.LOADER_CONFIGURATION);
		shared.remove(MeasurementCondition.LOADER_FILES);
		if (evaluatorHarness != null && evaluatorHarness.equals(known.values().get(MeasurementCondition.PROVIDER)))
		{
			String evaluatorVersion = known.values().get(MeasurementCondition.EVALUATOR);
			if (evaluatorVersion != null)
			{
				shared.put(MeasurementCondition.EVALUATOR_HARNESS, evaluatorHarness);
				shared.put(MeasurementCondition.EVALUATOR, evaluatorVersion);
			}
		}
		Map<String, Map<MeasurementCondition, String>> local = new HashMap<>();
		for (String cell : matchingCells)
		{
			Map<MeasurementCondition, String> conditions = new EnumMap<>(MeasurementCondition.class);
			conditions.putAll(known.values());
			conditions.putAll(known.cells().getOrDefault(cell, Map.of()));
			if (evaluatorHarness != null)
				conditions.remove(MeasurementCondition.EVALUATOR);
			local.put(cell, conditions);
		}
		List<MeasurementIdentity> accepted = known.acceptedChanges().stream().
			map(identity -> observationsInCells(identity, matchingCells, evaluatorHarness)).toList();
		return new MeasurementIdentity(shared, local, accepted);
	}

	/**
	 * The prompt certified attempt's counts of one cell.
	 * <p>
	 * <b>Thread Safety:</b> This class is thread-safe.
	 *
	 * @param test the cell's prompt test
	 * @param cell the cell's identifier
	 * @param passes the passing outcomes in prompt certification evidence
	 * @param failures the failing outcomes in prompt certification evidence
	 * @param controlComparisons the pairs of each assertion's control comparison, keyed by the assertion's identifier
	 *   in contract order
	 * @param incumbentComparisons the pairs of each assertion's incumbent comparison, keyed by the assertion's
	 *   identifier in contract order, or empty if the prompt certified candidate is the incumbent
	 */
	public record CellResult(String test, String cell, int passes, int failures,
		Map<String, PairCounts> controlComparisons, Map<String, PairCounts> incumbentComparisons)
	{
		/**
		 * Creates a cell's counts.
		 *
		 * @param test the cell's prompt test
		 * @param cell the cell's identifier
		 * @param passes the passing outcomes in prompt certification evidence
		 * @param failures the failing outcomes in prompt certification evidence
		 * @param controlComparisons the pairs of each assertion's control comparison, keyed by the assertion's
		 *   identifier in contract order
		 * @param incumbentComparisons the pairs of each assertion's incumbent comparison, keyed by the assertion's
		 *   identifier in contract order, or empty if the prompt certified candidate is the incumbent
		 * @throws NullPointerException if any of the arguments are null, or {@code controlComparisons} or
		 *   {@code incumbentComparisons} contain null
		 * @throws IllegalArgumentException if {@code test} or {@code cell} are blank, or {@code passes} or
		 *   {@code failures} are negative
		 */
		public CellResult
		{
			requireThat(test, "test").isNotBlank();
			requireThat(cell, "cell").isNotBlank();
			requireThat(passes, "passes").isNotNegative();
			requireThat(failures, "failures").isNotNegative();
			controlComparisons = copyOf(controlComparisons, "controlComparisons");
			incumbentComparisons = copyOf(incumbentComparisons, "incumbentComparisons");
		}

		/**
		 * Returns an unmodifiable copy of the pairs of each assertion's comparison.
		 *
		 * @param comparisons the pairs, keyed by the assertion's identifier
		 * @param name the name of the parameter
		 * @return the copy, in the same order
		 * @throws NullPointerException if {@code comparisons} is null or contains null
		 */
		private static Map<String, PairCounts> copyOf(Map<String, PairCounts> comparisons, String name)
		{
			requireThat(comparisons, name).isNotNull();
			for (Entry<String, PairCounts> comparison : comparisons.entrySet())
			{
				requireThat(comparison.getKey(), name + ".key").isNotNull();
				requireThat(comparison.getValue(), name + ".value").isNotNull();
			}
			return Collections.unmodifiableMap(new LinkedHashMap<>(comparisons));
		}
	}
}
