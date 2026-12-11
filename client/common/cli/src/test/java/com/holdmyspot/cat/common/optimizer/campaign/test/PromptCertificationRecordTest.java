package com.holdmyspot.cat.common.optimizer.campaign.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.optimizer.campaign.Applicability;
import com.holdmyspot.cat.common.optimizer.campaign.Campaign;
import com.holdmyspot.cat.common.optimizer.campaign.PromptCertificationAttempt;
import com.holdmyspot.cat.common.optimizer.campaign.PromptCertificationParameter;
import com.holdmyspot.cat.common.optimizer.campaign.PromptCertificationParameters;
import com.holdmyspot.cat.common.optimizer.campaign.PromptCertificationHistory;
import com.holdmyspot.cat.common.optimizer.campaign.PromptCertificationRecord.CellResult;
import com.holdmyspot.cat.common.optimizer.campaign.PromptCertificationRecord;
import com.holdmyspot.cat.common.optimizer.campaign.Pairing;
import com.holdmyspot.cat.common.optimizer.campaign.Lifecycle;
import com.holdmyspot.cat.common.optimizer.campaign.MeasurementCondition;
import com.holdmyspot.cat.common.optimizer.campaign.MeasurementIdentity;
import com.holdmyspot.cat.common.optimizer.campaign.Outcome;
import com.holdmyspot.cat.common.optimizer.campaign.PairCounts;
import com.holdmyspot.cat.common.optimizer.contract.PromptCertificationScope;
import com.holdmyspot.cat.common.optimizer.contract.Contract;
import com.holdmyspot.cat.common.optimizer.contract.DrawnTestCase;
import com.holdmyspot.cat.common.optimizer.contract.TestCase;
import com.holdmyspot.cat.common.optimizer.contract.test.ContractFixtures;
import com.holdmyspot.cat.common.optimizer.inventory.FileEntry.RegularFile;
import com.holdmyspot.cat.common.optimizer.inventory.FileEntry;
import com.holdmyspot.cat.common.optimizer.inventory.FileInventory;
import com.holdmyspot.cat.common.optimizer.inventory.Sha256;
import com.holdmyspot.cat.common.optimizer.store.PromptCertificationHistoryJson;
import com.holdmyspot.cat.common.test.RootedPaths;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.testng.annotations.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Tests the prompt certification record that a prompt certified delivery keeps in the project, and its file.
 * <p>
 * The fixture campaign certified its second attempt under the two-cell contract, with the weakest-cell scope. The
 * attempt recorded one formal failure and a per-cell trial model. The delivered snapshot holds the target
 * {@code CLAUDE.md}, the derived prompt source {@code rules/style.md} and the non-prompt file {@code README.md}.
 */
public final class PromptCertificationRecordTest
{
	private static final JsonMapper JSON = JsonMapper.builder().build();
	private static final Path ROOT = Path.of("/project").toAbsolutePath();
	private static final String FAILING_TEXT = "logs";
	/**
	 * The largest file that the fixture's record may need, which keeps the record a few kilobytes.
	 */
	private static final int MAXIMUM_SIZE = 4096;
	private static final String TONE = "uses_requested_tone";
	private static final PairCounts BIG_PAIRS = new PairCounts(110, 9, 1, 0);
	private static final PairCounts SMALL_PAIRS = new PairCounts(88, 10, 0, 2);
	private static final PairCounts SAFETY_PAIRS = new PairCounts(140, 8, 0, 2);
	private static final PairCounts BIG_INCUMBENT_PAIRS = new PairCounts(115, 4, 1, 0);
	private static final PairCounts SMALL_INCUMBENT_PAIRS = new PairCounts(92, 5, 1, 2);
	private static final PairCounts SAFETY_INCUMBENT_PAIRS = new PairCounts(145, 2, 1, 2);

	/**
	 * Creates the test.
	 */
	public PromptCertificationRecordTest()
	{
	}

	/**
	 * A prompt certified attempt's record holds the prompt certification index, the confirmed scope, the attempt's
	 * parameters, each cell's counts with its test and the pairs of each control and incumbent comparison, the hash of
	 * each delivered in-project prompt file and the attempt's measurement conditions, and its file reads back as the same
	 * record.
	 *
	 * @throws IOException if the record file cannot be written or read
	 */
	@Test
	public void recordHoldsThePromptCertification() throws IOException
	{
		// Requirement: R-M6
		Campaign campaign = certifiedCampaign();
		PromptCertificationAttempt attempt = campaign.attempt(2);

		PromptCertificationRecord record = PromptCertificationRecord.of(campaign, attempt, snapshot(), promptSources());

		requireThat(record.target(), "target").isEqualTo(Path.of("CLAUDE.md"));
		requireThat(record.promptCertificationIndex(), "promptCertificationIndex").isEqualTo(2);
		requireThat(record.scope(), "scope").isEqualTo(PromptCertificationScope.WEAKEST_CELL);
		requireThat(record.parameters(), "parameters").isEqualTo(attempt.parameters());
		requireThat(record.snapshot(), "snapshot").isEqualTo(Optional.of(attempt.candidate().snapshot()));
		requireThat(record.cells(), "cells").isEqualTo(List.of(
			new CellResult("formatting", "formatting@big/high", 120, 0, Map.of(TONE, BIG_PAIRS),
				Map.of(TONE, BIG_INCUMBENT_PAIRS)),
			new CellResult("formatting", "formatting@small/high", 99, 1, Map.of(TONE, SMALL_PAIRS),
				Map.of(TONE, SMALL_INCUMBENT_PAIRS)),
			new CellResult("safety", "safety", 150, 0, Map.of(TestCase.EXPECTED_OUTCOME, SAFETY_PAIRS),
				Map.of(TestCase.EXPECTED_OUTCOME, SAFETY_INCUMBENT_PAIRS))));
		requireThat(record.promptFiles(), "promptFiles").isEqualTo(Map.of(
			Path.of("CLAUDE.md"), hash("prompt v2"),
			Path.of("rules/style.md"), hash("style v1")));
		requireThat(record.identity(), "identity").isEqualTo(attempt.identity());

		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path file = cleanup.add(Files.createTempDirectory("cat-record-")).resolve("CLAUDE.json");
			PromptCertificationHistoryJson codec = new PromptCertificationHistoryJson(JSON);
			Files.write(file, codec.write(PromptCertificationHistory.EMPTY.appended(record)));
			requireThat(codec.read(file).records(), "read").isEqualTo(List.of(record));
		}
	}

	/**
	 * The record's file names the prompt certification's fields and no trial result: it holds no formal failure's test
	 * case, and it stays under a few kilobytes.
	 */
	@Test
	public void recordFileHoldsNoTrialResults()
	{
		// Requirement: R-M6
		Campaign campaign = certifiedCampaign();
		PromptCertificationRecord record = PromptCertificationRecord.of(campaign, campaign.attempt(2), snapshot(),
			promptSources());

		byte[] bytes = new PromptCertificationHistoryJson(JSON).write(PromptCertificationHistory.EMPTY.appended(record));

		requireThat(bytes.length, "size").isLessThan(MAXIMUM_SIZE);
		String text = new String(bytes, UTF_8);
		requireThat(text, "text").doesNotContain(FAILING_TEXT);
		JsonNode root = JSON.readTree(bytes);
		requireThat(new HashSet<>(root.propertyNames()), "fileFields").isEqualTo(Set.of("format_version", "records"));
		JsonNode entry = root.get("records").get(0);
		requireThat(new HashSet<>(entry.propertyNames()), "fields").isEqualTo(Set.of("target", "label",
			"prompt_certification_index", "scope", "minimum_pass_rate", "control_margin", "comparisons_implied", "alpha",
			"cells", "prompt_files", "identity", "snapshot"));
		requireThat(entry.get("snapshot").asString(), "snapshot").
			isEqualTo(campaign.attempt(2).candidate().snapshot().hex());
		requireThat(entry.get("control_margin").asString(), "controlMargin").isEqualTo("0.05");
		requireThat(entry.get("scope").asString(), "scope").isEqualTo("weakest_cell");
	}

	/**
	 * The record's file writes the prompt certification level as {@code alpha}, the decimal error probability
	 * {@code 1 / threshold}: exact when it terminates, otherwise rounded up to ten significant digits so that the
	 * written claim is never stronger than the prompt certified one. Each value reads back as the same level.
	 *
	 * @throws IOException if a record file cannot be written or read
	 */
	@Test
	public void alphaIsTheLevelAsADecimal() throws IOException
	{
		// Requirement: R-M6
		PromptCertificationHistoryJson codec = new PromptCertificationHistoryJson(JSON);
		Map<Integer, String> expected = Map.of(1, "0.02", 2, "0.006666666667", 3, "0.003333333334");
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("cat-record-"));
			for (Map.Entry<Integer, String> entry : expected.entrySet())
			{
				int index = entry.getKey();
				PromptCertificationRecord record = new PromptCertificationRecord(Path.of("CLAUDE.md"), index,
					PromptCertificationScope.LATEST_VERSIONS, PromptCertificationParameters.current(index,
					Contract.DEFAULT_MINIMUM_PASS_RATE), List.of(),
					Map.of(Path.of("CLAUDE.md"), hash("prompt v1")), Builder.OBSERVED);
				byte[] bytes = codec.write(PromptCertificationHistory.EMPTY.appended(record));
				requireThat(JSON.readTree(bytes).get("records").get(0).get("alpha").asString(), "alpha").
					withContext(index, "index").
					isEqualTo(entry.getValue());
				Path file = directory.resolve("CLAUDE-" + index + ".json");
				Files.write(file, bytes);
				requireThat(codec.read(file).records(), "read").withContext(index, "index").
					isEqualTo(List.of(record));
			}
		}
	}

	/**
	 * The record's file says whether the control and incumbent comparisons follow from its pass rate and margin. Each
	 * file reads back as the same record, and a file whose statement contradicts its claim is refused.
	 *
	 * @throws IOException if a record file cannot be written or read
	 */
	@Test
	public void recordSaysWhetherComparisonsAreImplied() throws IOException
	{
		// Requirement: R-M6
		// Requirement: R-F9
		PromptCertificationHistoryJson codec = new PromptCertificationHistoryJson(JSON);
		List<PromptCertificationParameters> parameters = List.of(
			PromptCertificationParameters.current(1, Contract.DEFAULT_MINIMUM_PASS_RATE),
			new PromptCertificationParameters(new BigDecimal("0.90"), new BigDecimal("0.10"),
				PromptCertificationParameters.current(1, Contract.DEFAULT_MINIMUM_PASS_RATE).level()),
			new PromptCertificationParameters(new BigDecimal("0.90"), new BigDecimal("0.04"),
				PromptCertificationParameters.current(1, Contract.DEFAULT_MINIMUM_PASS_RATE).level()),
			PromptCertificationParameters.current(1, Boundaries.PAIRED_MINIMUM_PASS_RATE));
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("cat-record-"));
			for (PromptCertificationParameters claim : parameters)
			{
				PromptCertificationRecord record = new PromptCertificationRecord(Path.of("CLAUDE.md"), 1,
					PromptCertificationScope.LATEST_VERSIONS, claim, List.of(),
					Map.of(Path.of("CLAUDE.md"), hash("prompt v1")), Builder.OBSERVED);
				byte[] bytes = codec.write(PromptCertificationHistory.EMPTY.appended(record));
				boolean comparisonsImplied = claim.comparisonsImplied();
				requireThat(JSON.readTree(bytes).get("records").get(0).get("comparisons_implied").asBoolean(),
					"comparisonsImplied").isEqualTo(comparisonsImplied);
				Path file = directory.resolve("CLAUDE-" + claim.minimumPassRate() + "-" + claim.controlMargin() + ".json");
				Files.write(file, bytes);
				requireThat(codec.read(file).records(), "read").isEqualTo(List.of(record));

				ObjectNode edited = (ObjectNode) JSON.readTree(bytes);
				((ObjectNode) edited.get("records").get(0)).put("comparisons_implied", !comparisonsImplied);
				Path editedFile = directory.resolve("edited-" + claim.minimumPassRate() + "-" + claim.controlMargin() +
					".json");
				Files.write(editedFile, JSON.writeValueAsBytes(edited));
				IOException failure = null;
				try
				{
					codec.read(editedFile);
				}
				catch (IOException e)
				{
					failure = e;
				}
				requireThat(failure, "failure").isNotNull();
				requireThat(failure.getMessage(), "message").contains("comparisons_implied");
			}
		}
	}

	/**
	 * A serialized record keeps its margin and uses that claim when the record is compared with current parameters.
	 *
	 * @throws IOException if a record file cannot be written or read
	 */
	@Test
	public void marginReloadControlsApplicability() throws IOException
	{
		// Requirement: R-M6
		// Requirement: R-M2
		PromptCertificationHistoryJson codec = new PromptCertificationHistoryJson(JSON);
		List<PromptCertificationParameters> claims = List.of(
			new PromptCertificationParameters(new BigDecimal("0.90"), new BigDecimal("0.04"),
				PromptCertificationParameters.current(1, Contract.DEFAULT_MINIMUM_PASS_RATE).level()),
			new PromptCertificationParameters(new BigDecimal("0.90"), new BigDecimal("0.06"),
				PromptCertificationParameters.current(1, Contract.DEFAULT_MINIMUM_PASS_RATE).level()),
			new PromptCertificationParameters(new BigDecimal("0.95"), new BigDecimal("0.06"),
				PromptCertificationParameters.current(1, Contract.DEFAULT_MINIMUM_PASS_RATE).level()));
		List<List<PromptCertificationParameter>> expectedNotImplying = List.of(List.of(),
			List.of(PromptCertificationParameter.CONTROL_MARGIN), List.of());
		List<Applicability.Status> expectedStatuses = List.of(Applicability.Status.CURRENT,
			Applicability.Status.HISTORICAL, Applicability.Status.CURRENT);
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("cat-margin-"));
			for (int i = 0; i < claims.size(); ++i)
			{
				PromptCertificationParameters claim = claims.get(i);
				PromptCertificationRecord original = new PromptCertificationRecord(Path.of("CLAUDE.md"), 1,
					PromptCertificationScope.LATEST_VERSIONS, claim, List.of(),
					Map.of(Path.of("CLAUDE.md"), hash("prompt v1")), Builder.OBSERVED);
				Path file = directory.resolve("margin-" + claim.controlMargin() + ".json");
				Files.write(file, codec.write(PromptCertificationHistory.EMPTY.appended(original)));
				PromptCertificationRecord reloaded = codec.read(file).records().getFirst();

				requireThat(reloaded.parameters().controlMargin(), "controlMargin").isEqualTo(claim.controlMargin());
				requireThat(reloaded.identity(), "identity").isEqualTo(original.identity());
				requireThat(reloaded.promptFiles(), "promptFiles").isEqualTo(original.promptFiles());
				Applicability applicability = reloaded.applicability(reloaded.promptFiles(), reloaded.identity(),
					claim.minimumPassRate());
				requireThat(applicability.status(), "status").isEqualTo(expectedStatuses.get(i));
				requireThat(applicability.parameters(), "parameters").isEqualTo(expectedNotImplying.get(i));
			}
		}
	}

	/**
	 * Returns a campaign whose second attempt certified the two-cell contract under the weakest-cell scope, with one
	 * formal failure, one control and one incumbent comparison per cell and a trial model that differs between cells.
	 *
	 * @return the campaign
	 */
	private static Campaign certifiedCampaign()
	{
		Map<MeasurementCondition, String> small = new EnumMap<>(MeasurementCondition.class);
		small.put(MeasurementCondition.MODEL, "small-model");
		MeasurementIdentity identity = new MeasurementIdentity(Builder.confirmedIdentity("big-model").values(),
			Map.of("formatting@small/high", small));
		DrawnTestCase failing = Builder.testCase("safety", FAILING_TEXT);
		return new Builder().
			confirmed(ContractFixtures.twoCellContract().withScope(PromptCertificationScope.WEAKEST_CELL), 1).working(2).
			readyDevelopment().readyBaseline().
			promptCertificationAttempt(1).cell("safety", 10, 5).outcome(Outcome.BELOW_MINIMUM).campaign().
			promptCertificationAttempt(2).identity(identity).
			boundaries(Boundaries.standard(3, Boundaries.PAIRED_MINIMUM_PASS_RATE)).cell("formatting@big/high", 120, 0).
			controlPairing("formatting@big/high", pairing(TONE, BIG_PAIRS)).
			incumbentPairing("formatting@big/high", pairing(TONE, BIG_INCUMBENT_PAIRS)).
			cell("formatting@small/high", 99, 1).
			controlPairing("formatting@small/high", pairing(TONE, SMALL_PAIRS)).
			incumbentPairing("formatting@small/high", pairing(TONE, SMALL_INCUMBENT_PAIRS)).cell("safety", 150, 0).
			controlPairing("safety", pairing(TestCase.EXPECTED_OUTCOME, SAFETY_PAIRS)).
			incumbentPairing("safety", pairing(TestCase.EXPECTED_OUTCOME, SAFETY_INCUMBENT_PAIRS)).failure(failing).
			outcome(Outcome.PROMPT_CERTIFIED).
			campaign().lifecycle(Lifecycle.FINISHED).outcome(Outcome.PROMPT_CERTIFIED).build();
	}

	/**
	 * Returns the control or incumbent comparisons of a cell that compared one assertion.
	 *
	 * @param assertionId the identifier of the assertion
	 * @param pairs       the assertion's pairs
	 * @return the comparisons, with no unpaired formal trial
	 */
	private static Pairing pairing(String assertionId, PairCounts pairs)
	{
		return new Pairing(List.of(), Map.of(assertionId, pairs));
	}

	/**
	 * Returns the delivered snapshot.
	 *
	 * @return the files of the delivered candidate
	 */
	private static FileInventory snapshot()
	{
		return new FileInventory(ROOT, Map.of(
			Path.of("CLAUDE.md"), file("prompt v2"),
			Path.of("rules/style.md"), file("style v1"),
			Path.of("README.md"), file("readme v1"),
			Path.of("/home/user/shared.md").toAbsolutePath(), file("shared v1")));
	}

	/**
	 * Returns the participating prompt sources: the target, the {@code rules} directory and a read-only external
	 * participant.
	 *
	 * @return the sources
	 */
	private static Set<Path> promptSources()
	{
		return Set.of(Path.of("CLAUDE.md"), Path.of("rules"), Path.of("/home/user/shared.md").toAbsolutePath());
	}

	/**
	 * Returns a regular file.
	 *
	 * @param text the file's content
	 * @return the entry
	 */
	private static FileEntry file(String text)
	{
		return new RegularFile(hash(text), PosixFilePermissions.fromString("rw-r--r--"));
	}

	/**
	 * Returns the hash of a text.
	 *
	 * @param text the text
	 * @return the hash of its UTF-8 bytes
	 */
	private static Sha256 hash(String text)
	{
		return Sha256.of(text.getBytes(UTF_8));
	}

	/**
	 * Verifies that a record refuses a target that starts at a root.
	 *
	 * @param text the target's text
	 */
	@Test(dataProvider = "rootedTexts", dataProviderClass = RootedPaths.class,
		expectedExceptions = IllegalArgumentException.class)
	public void refusesRootedTarget(String text)
	{
		new PromptCertificationRecord(Path.of(text), 1, PromptCertificationScope.LATEST_VERSIONS,
			PromptCertificationParameters.current(1, Contract.DEFAULT_MINIMUM_PASS_RATE), List.of(),
			Map.of(Path.of("CLAUDE.md"), hash("prompt v1")), Builder.OBSERVED);
	}

	/**
	 * Verifies that a record refuses a prompt file that starts at a root.
	 *
	 * @param text the prompt file's text
	 */
	@Test(dataProvider = "rootedTexts", dataProviderClass = RootedPaths.class,
		expectedExceptions = IllegalArgumentException.class)
	public void refusesRootedPromptFile(String text)
	{
		new PromptCertificationRecord(Path.of("CLAUDE.md"), 1, PromptCertificationScope.LATEST_VERSIONS,
			PromptCertificationParameters.current(1, Contract.DEFAULT_MINIMUM_PASS_RATE), List.of(),
			Map.of(Path.of(text), hash("prompt v1")), Builder.OBSERVED);
	}
}
