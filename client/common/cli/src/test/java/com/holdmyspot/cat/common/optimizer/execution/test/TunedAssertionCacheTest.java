package com.holdmyspot.cat.common.optimizer.execution.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static org.testng.Assert.expectThrows;

import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.optimizer.contract.AssertionEvaluatorTierResolution;
import com.holdmyspot.cat.common.optimizer.contract.EvaluatedAssertion;
import com.holdmyspot.cat.common.optimizer.contract.EvidenceScope;
import com.holdmyspot.cat.common.optimizer.contract.PromptTest;
import com.holdmyspot.cat.common.optimizer.contract.Requirement;
import com.holdmyspot.cat.common.optimizer.contract.ScenarioFormatException;
import com.holdmyspot.cat.common.optimizer.contract.TestCase;
import com.holdmyspot.cat.common.optimizer.contract.TestValue;
import com.holdmyspot.cat.common.optimizer.contract.WorkspaceFile;
import com.holdmyspot.cat.common.optimizer.execution.WordingSensitivityCheckResult;
import com.holdmyspot.cat.common.optimizer.execution.CacheEntry;
import com.holdmyspot.cat.common.optimizer.execution.EvaluatorSelection;
import com.holdmyspot.cat.common.optimizer.execution.EvaluatorSelectionResult;
import com.holdmyspot.cat.common.optimizer.execution.EvaluatorTrial;
import com.holdmyspot.cat.common.optimizer.execution.ParallelWindow;
import com.holdmyspot.cat.common.optimizer.execution.SelectionHarness;
import com.holdmyspot.cat.common.optimizer.execution.TunedAssertionCache;
import com.holdmyspot.cat.common.optimizer.execution.TunedAssertionCacheFiles;
import com.holdmyspot.cat.common.optimizer.execution.TuningIdentity;
import com.holdmyspot.cat.common.optimizer.port.AssertionEvaluatorTiers;
import com.holdmyspot.cat.common.optimizer.port.SessionRequest;
import com.holdmyspot.cat.common.optimizer.port.SessionRole;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Tests that evaluator selection reuses the tuned assertion texts of earlier campaigns from a cache that is keyed by
 * the tuning identity and the pair of model and effort, and that a higher tier gets an entry that is tuned from the
 * cheaper tier's text, with fake sessions.
 */
public final class TunedAssertionCacheTest
{
	private static final String CLAUDE = "claude";
	private static final String CODEX = "codex";
	private static final String LOW = "claude-low";
	private static final String MEDIUM = "claude-medium";
	private static final String HIGH = "claude-high";
	private static final String ORIGINAL = SelectionFixture.ORIGINAL_TEXT;
	private final ThreadLocal<SelectionFixture> fixtures = new ThreadLocal<>();

	/**
	 * Creates the test.
	 */
	public TunedAssertionCacheTest()
	{
	}

	/**
	 * Gives the test method that is about to run on this thread its own fixture, so that a test that advances the clock
	 * does not change the time that a test running in parallel reads.
	 */
	@BeforeMethod
	public void createFixture()
	{
		fixtures.set(new SelectionFixture());
	}

	/**
	 * Releases the fixture of the test method that ran on this thread.
	 */
	@AfterMethod
	public void releaseFixture()
	{
		fixtures.remove();
	}

	/**
	 * Returns the fixture of the test method that runs on this thread.
	 *
	 * @return the fixture
	 */
	private SelectionFixture fixture()
	{
		return fixtures.get();
	}

	/**
	 * Verifies that a second campaign with the same tuning identity and the same pair reuses the entry: no session
	 * writes assertion tuning trials, no rewrite session runs, the tier evaluates only the 59 assertion certification
	 * trials, and the entry's text is the one that the evaluator reads.
	 *
	 * @throws IOException          if a session or a directory fails
	 * @throws InterruptedException if the operation is interrupted
	 */
	@Test
	public void secondCampaignReusesTheEntry() throws IOException, InterruptedException
	{
		// Requirement: R-L34
		// Claude's cheapest tier reads trial 0 wrongly under the original text only, so the first campaign tunes a text
		SelectionScript first = script(evaluation ->
		{
			String expected = SelectionFixture.expectedOf(evaluation.trial());
			if (evaluation.trial() == 0 && evaluation.version() == 0)
				return opposite(expected);
			return expected;
		}, new ArrayList<>());
		EvaluatorSelectionResult tuned = run(first, fixture().evaluated(), Optional.empty(), claude(first));
		String text = only(tuned).assertionText();
		requireThat(text, "tunedText").contains("version 1");
		requireThat(only(tuned).cacheUses().getFirst().reused(), "firstReused").isFalse();

		fixture().clock.advance(Duration.ofHours(1));
		SelectionScript second = script(evaluation -> SelectionFixture.expectedOf(evaluation.trial()), new ArrayList<>());
		EvaluatorSelectionResult reused = run(second, fixture().evaluated(), Optional.of(tuned.cache()), claude(second));

		requireThat(second.requests(SessionRole.ASSERTION_REWRITER), "rewriteSessions").isEmpty();
		requireThat(tuningSessions(second), "tuningSessions").isEqualTo(0);
		requireThat(second.requests(SessionRole.EVALUATOR_TRIALS_AUTHOR).size(), "authorSessions").isEqualTo(1);
		requireThat(second.requests(SessionRole.EVALUATOR).size(), "evaluatorSessions").isEqualTo(59);
		EvaluatorSelectionResult.HarnessSelection selection = only(reused);
		requireThat(selection.cacheUses().getFirst().reused(), "reused").isTrue();
		requireThat(selection.assertionText(), "assertionText").isEqualTo(text);
		requireThat(selection.evaluator().model(), "evaluator").isEqualTo(LOW);
		requireThat(selection.reason(), "reason").isNull();
		requireThat(reused.trials(), "trials").isEqualTo(tuned.trials());
		CacheEntry entry = entry(reused.cache(), CLAUDE, LOW);
		requireThat(entry.text(), "entryText").isEqualTo(text);
		requireThat(entry.lastUse(), "lastUse").isEqualTo(fixture().clock.instant());
		for (SessionRequest request : second.requests(SessionRole.EVALUATOR))
			requireThat(request.turns().getFirst(), "evaluatorRequest").contains(text);
	}

	/**
	 * Verifies that a tier reuses the entry of exactly its own pair: two tiers that share a model but not an effort
	 * each reuse their own entry, whose text is left as it stands, and a tier without an entry is tuned from the text
	 * of the entry that the nearest cheaper tier ended on.
	 *
	 * @throws IOException          if a session or a directory fails
	 * @throws InterruptedException if the operation is interrupted
	 */
	@Test
	public void tierReusesTheEntryOfExactlyItsPair() throws IOException, InterruptedException
	{
		// Requirement: R-L34
		AssertionEvaluatorTiers tiers = agent -> Optional.of(switch (agent)
		{
			case "assertion-evaluator-low" -> new AssertionEvaluatorTierResolution(agent, LOW, "high");
			case "assertion-evaluator-medium" -> new AssertionEvaluatorTierResolution(agent, LOW, "medium");
			case "assertion-evaluator-high" -> new AssertionEvaluatorTierResolution(agent, HIGH, "high");
			default -> new AssertionEvaluatorTierResolution(agent, "claude-xhigh", "high");
		});
		TunedAssertionCache base = baseline();
		Instant before = fixture().clock.instant().minus(Duration.ofDays(1));
		CacheEntry first = new CacheEntry(CLAUDE, LOW, "high", "Tuned for the first pair, version 10.", List.of(),
			WordingSensitivityCheckResult.PASSED, 2, false, ids(base), before, 1, "fake-story-1");
		CacheEntry second = new CacheEntry(CLAUDE, LOW, "medium", "Tuned for the second pair, version 20.", List.of(),
			WordingSensitivityCheckResult.PASSED, 2, false, ids(base), before, 1, "fake-story-1");
		TunedAssertionCache stored = new TunedAssertionCache(base.assertionId(), base.identity(), base.trials(),
			List.of(first, second));
		// The model that two tiers share disagrees on trial 3, and the model of the third tier agrees
		SelectionScript script = script(evaluation ->
		{
			String expected = SelectionFixture.expectedOf(evaluation.trial());
			if (evaluation.model().equals(LOW) && evaluation.trial() == 3)
				return opposite(expected);
			return expected;
		}, new ArrayList<>());
		EvaluatorSelectionResult result = run(script, fixture().evaluated(), Optional.of(stored),
			root -> List.of(fixture().harness(CLAUDE, tiers, script, root)));

		EvaluatorSelectionResult.HarnessSelection selection = only(result);
		List<Boolean> reused = selection.cacheUses().stream().map(EvaluatorSelectionResult.CacheUse::reused).toList();
		requireThat(reused, "reused").isEqualTo(List.of(true, true, false));
		requireThat(script.requests(SessionRole.ASSERTION_REWRITER), "rewriteSessions").isEmpty();
		requireThat(entry(result.cache(), CLAUDE, LOW, "high").text(), "firstText").isEqualTo(first.text());
		requireThat(entry(result.cache(), CLAUDE, LOW, "medium").text(), "secondText").isEqualTo(second.text());
		requireThat(entry(result.cache(), CLAUDE, HIGH, "high").text(), "thirdText").isEqualTo(second.text());
		requireThat(selection.evaluator().model(), "evaluator").isEqualTo(HIGH);
		requireThat(selection.assertionText(), "assertionText").isEqualTo(second.text());
		requireThat(result.cache().entries().size(), "entries").isEqualTo(3);
	}

	/**
	 * Verifies that a user's edit of the assertion text changes the tuning identity: the entries of the old identity
	 * are deleted and the assertion tuning trials are written again.
	 *
	 * @throws IOException          if a session or a directory fails
	 * @throws InterruptedException if the operation is interrupted
	 */
	@Test
	public void editedTextDeletesTheOldEntries() throws IOException, InterruptedException
	{
		// Requirement: R-L34
		TunedAssertionCache old = baseline();
		SelectionScript script = script(evaluation -> SelectionFixture.expectedOf(evaluation.trial()), new ArrayList<>());
		EvaluatorSelectionResult result = run(script, fixture().evaluated("The answer fits in a paragraph.",
			EvidenceScope.RESPONSE), Optional.of(old), claude(script));

		requireThat(result.cache().identity(), "identity").isNotEqualTo(old.identity());
		requireThat(tuningSessions(script), "tuningSessions").isEqualTo(1);
		requireThat(only(result).cacheUses().getFirst().reused(), "reused").isFalse();
		requireThat(result.cache().entries().size(), "entries").isEqualTo(1);
		requireThat(entry(result.cache(), CLAUDE, LOW).text(), "text").isEqualTo("The answer fits in a paragraph.");
		requireThat(script.requests(SessionRole.EVALUATOR).size(), "evaluatorSessions").
			isEqualTo(2 * SelectionFixture.TRIALS + 59);
	}

	/**
	 * Verifies that the tuning identity differs when the requirement, the evidence scope, a boundary class or a
	 * fixture value differs, that campaigns with another identity do not reuse an entry, and that a cache of another
	 * assertion is ignored.
	 *
	 * @throws IOException          if a session or a directory fails
	 * @throws InterruptedException if the operation is interrupted
	 */
	@Test
	public void identityCoversWhatTheTuningReads() throws IOException, InterruptedException
	{
		// Requirement: R-L34
		List<TestCase> cases = fixture().developmentCases();
		TuningIdentity base = TuningIdentity.of(fixture().test, fixture().evaluated(), cases);
		requireThat(TuningIdentity.of(fixture().test, fixture().evaluated(), cases), "same").isEqualTo(base);

		TestCase first = cases.getFirst();
		List<TestCase> otherClass = new ArrayList<>(cases);
		otherClass.set(0, new TestCase(first.values(), first.expectedOutcome(), "another_class"));
		requireThat(TuningIdentity.of(fixture().test, fixture().evaluated(), otherClass), "boundaryClass").
			isNotEqualTo(base);
		List<TestCase> otherValue = new ArrayList<>(cases);
		otherValue.set(0, new TestCase(Map.of("topic", new TestValue.Text("another subject")), first.expectedOutcome(),
			first.boundaryClass()));
		requireThat(TuningIdentity.of(fixture().test, fixture().evaluated(), otherValue), "fixtureValue").
			isNotEqualTo(base);
		EvaluatedAssertion otherScope = fixture().evaluated(ORIGINAL, EvidenceScope.ACTIONS);
		requireThat(TuningIdentity.of(fixture().test, otherScope, cases), "scope").isNotEqualTo(base);
		EvaluatedAssertion otherRequirement = changedRequirement();
		requireThat(TuningIdentity.of(fixture().test, otherRequirement, cases), "requirement").isNotEqualTo(base);

		// A changed requirement deletes the entries of the earlier campaign
		TunedAssertionCache old = baseline();
		SelectionScript changed = script(evaluation -> SelectionFixture.expectedOf(evaluation.trial()), new ArrayList<>());
		EvaluatorSelectionResult result = run(changed, otherRequirement, Optional.of(old), claude(changed));
		requireThat(only(result).cacheUses().getFirst().reused(), "changedReused").isFalse();
		requireThat(tuningSessions(changed), "changedTuningSessions").isEqualTo(1);
		requireThat(result.cache().identity(), "changedIdentity").isNotEqualTo(old.identity());

		// A cache that another assertion stored is ignored, although its identity matches
		TunedAssertionCache other = new TunedAssertionCache("another_assertion", old.identity(), old.trials(),
			old.entries());
		SelectionScript ignoring = script(evaluation -> SelectionFixture.expectedOf(evaluation.trial()), new ArrayList<>());
		EvaluatorSelectionResult ignored = run(ignoring, fixture().evaluated(), Optional.of(other), claude(ignoring));
		requireThat(only(ignored).cacheUses().getFirst().reused(), "otherReused").isFalse();
		requireThat(tuningSessions(ignoring), "otherTuningSessions").isEqualTo(1);
		requireThat(ignored.cache().assertionId(), "assertionId").isEqualTo(SelectionFixture.ASSERTION_ID);
	}

	/**
	 * Verifies that the tuning identity covers a workspace file only when the assertion's evidence scope reads it: an
	 * assertion that reads the actions has an identity that a changed workspace file changes, an assertion that reads
	 * the response has one that it leaves unchanged, and an assertion that declares no scope is read as one that reads
	 * the actions.
	 */
	@Test
	public void identityDigestsOnlyFilesTheScopeReads()
	{
		// Requirement: R-L34
		PromptTest test = fixture().test;
		PromptTest first = withWorkspace(test, new WorkspaceFile("data/input.txt", "first content"));
		PromptTest second = withWorkspace(test, new WorkspaceFile("data/input.txt", "second content"));
		List<TestCase> cases = fixture().developmentCases();
		EvaluatedAssertion response = fixture().evaluated(ORIGINAL, EvidenceScope.RESPONSE);
		EvaluatedAssertion actions = fixture().evaluated(ORIGINAL, EvidenceScope.ACTIONS);
		EvaluatedAssertion unset = fixture().evaluated(ORIGINAL, null);

		requireThat(TuningIdentity.of(second, response, cases), "responseIdentity").
			isEqualTo(TuningIdentity.of(first, response, cases));
		requireThat(TuningIdentity.of(second, actions, cases), "actionsIdentity").
			isNotEqualTo(TuningIdentity.of(first, actions, cases));
		requireThat(TuningIdentity.of(second, unset, cases), "unsetIdentity").
			isNotEqualTo(TuningIdentity.of(first, unset, cases));
		requireThat(TuningIdentity.of(first, unset, cases).fixtureDigests(), "unsetFixtures").
			isEqualTo(TuningIdentity.of(first, actions, cases).fixtureDigests());
	}

	/**
	 * Returns a test with other workspace files.
	 *
	 * @param test  the test
	 * @param files the files
	 * @return the test
	 */
	private static PromptTest withWorkspace(PromptTest test, WorkspaceFile... files)
	{
		return new PromptTest(test.id(), test.riskRank(), test.requirementIds(), test.absentTriggers(),
			test.applicability(), test.turns(), test.timeLimit(), test.expectedBehaviour(), test.uncoveredInteractions(),
			test.variables(), test.committedTestCases(), test.testCases(), test.assertions(), test.regressionScenarios(),
			List.of(files), test.draft());
	}

	/**
	 * Verifies that an entry of a requested harness whose pair resolves from none of that harness's tiers is deleted,
	 * and that an entry of a harness that is not requested stays.
	 *
	 * @throws IOException          if a session or a directory fails
	 * @throws InterruptedException if the operation is interrupted
	 */
	@Test
	public void entryOfAnUnresolvedPairIsDeleted() throws IOException, InterruptedException
	{
		// Requirement: R-L34
		TunedAssertionCache base = baseline();
		Instant before = fixture().clock.instant().minus(Duration.ofDays(1));
		CacheEntry gone = new CacheEntry(CLAUDE, "claude-retired", "high", "Tuned for a retired model.", List.of(),
			WordingSensitivityCheckResult.NOT_RUN, 0, true, ids(base), before, 1, "fake-story-1");
		CacheEntry foreign = new CacheEntry(CODEX, "codex-low", "high", "Tuned for another harness.", List.of(),
			WordingSensitivityCheckResult.NOT_RUN, 0, true, ids(base), before, 1, "fake-story-1");
		List<CacheEntry> entries = new ArrayList<>(base.entries());
		entries.add(gone);
		entries.add(foreign);
		TunedAssertionCache stored = new TunedAssertionCache(base.assertionId(), base.identity(), base.trials(),
			entries);
		SelectionScript script = script(evaluation -> SelectionFixture.expectedOf(evaluation.trial()), new ArrayList<>());
		EvaluatorSelectionResult result = run(script, fixture().evaluated(), Optional.of(stored), claude(script));

		List<String> models = result.cache().entries().stream().map(CacheEntry::model).toList();
		requireThat(models.contains("claude-retired"), "retired").isFalse();
		requireThat(models.contains("codex-low"), "foreignHarness").isTrue();
		requireThat(models.contains(LOW), "requested").isTrue();
		requireThat(only(result).cacheUses().getFirst().reused(), "reused").isTrue();
	}

	/**
	 * Verifies that an assertion keeps at most eight entries and that the one used least recently is deleted, whatever
	 * its position.
	 *
	 * @throws IOException          if a session or a directory fails
	 * @throws InterruptedException if the operation is interrupted
	 */
	@Test
	public void ninthEntryDeletesTheLeastRecentlyUsed() throws IOException, InterruptedException
	{
		// Requirement: R-L34
		TunedAssertionCache base = baseline();
		List<CacheEntry> entries = new ArrayList<>();
		// The entry that was used longest ago is the last of the list
		for (int i = 0; i < TunedAssertionCache.MAXIMUM_ENTRIES; ++i)
		{
			entries.add(new CacheEntry(CODEX, "codex-model-" + i, "high", "Tuned for codex model " + i + ".", List.of(),
				WordingSensitivityCheckResult.NOT_RUN, 0, true, ids(base),
				fixture().clock.instant().minus(Duration.ofHours(1 + i)), 1, "fake-story-1"));
		}
		TunedAssertionCache stored = new TunedAssertionCache(base.assertionId(), base.identity(), base.trials(),
			entries);
		SelectionScript script = script(evaluation -> SelectionFixture.expectedOf(evaluation.trial()), new ArrayList<>());
		EvaluatorSelectionResult result = run(script, fixture().evaluated(), Optional.of(stored), claude(script));

		List<String> models = result.cache().entries().stream().map(CacheEntry::model).toList();
		requireThat(models.size(), "entries").isEqualTo(TunedAssertionCache.MAXIMUM_ENTRIES);
		requireThat(models.contains("codex-model-" + (TunedAssertionCache.MAXIMUM_ENTRIES - 1)), "leastRecent").isFalse();
		requireThat(models.contains("codex-model-0"), "mostRecent").isTrue();
		requireThat(models.contains(LOW), "new").isTrue();
		requireThat(only(result).cacheUses().getFirst().reused(), "reused").isFalse();
	}

	/**
	 * Verifies that a higher tier starts from the nearest cheaper tier's text, that only its own disagreements drive its
	 * rewrites, that the assertion tuning trials are written once for every harness, and that &	 * evaluator setting is
	 * unaffected.
	 *
	 * @throws IOException          if a session or a directory fails
	 * @throws InterruptedException if the operation is interrupted
	 */
	@Test
	public void higherTierIsTunedFromTheCheaperText() throws IOException, InterruptedException
	{
		// Requirement: R-L34
		// Claude's cheapest tier never agrees: it disagrees on trial 0 under every text and on trials 1 and 2 under the
		// original one. Claude's medium tier disagrees only on trial 5, under a text before version 3.
		List<SelectionScript.Rewriting> rewritings = new ArrayList<>();
		SelectionScript script = script(evaluation ->
		{
			String expected = SelectionFixture.expectedOf(evaluation.trial());
			boolean wrong = false;
			if (evaluation.model().equals(LOW))
				wrong = evaluation.trial() == 0 || evaluation.version() == 0 && evaluation.trial() < 3;
			else if (evaluation.model().equals(MEDIUM))
				wrong = evaluation.trial() == 5 && evaluation.version() < 3;
			if (wrong)
				return opposite(expected);
			return expected;
		}, rewritings);
		EvaluatorSelectionResult result = run(script, fixture().evaluated(), Optional.empty(), root -> List.of(
			fixture().harness(CLAUDE, SelectionFixture.tiersOf(CLAUDE), script, root),
			fixture().harness(CODEX, SelectionFixture.tiersOf(CODEX), script, root)));

		List<String> rewrites = rewritings.stream().map(rewriting -> rewriting.version() + ":" +
			rewriting.disagreements()).toList();
		// The cheapest tier rewrites from version 0 and from version 1, and the medium tier from the cheapest tier's last
		// text, driven by its own disagreement alone
		requireThat(rewrites, "rewrites").isEqualTo(List.of("0:[0, 1, 2]", "1:[0]", "2:[5]"));
		requireThat(tuningSessions(script), "tuningSessions").isEqualTo(1);
		TunedAssertionCache cache = result.cache();
		CacheEntry low = entry(cache, CLAUDE, LOW);
		requireThat(low.text(), "lowText").contains("version 2");
		requireThat(low.agreed(), "lowAgreed").isFalse();
		requireThat(low.firstRoundDisagreements(), "lowFirstRound").isEqualTo(3);
		CacheEntry medium = entry(cache, CLAUDE, MEDIUM);
		requireThat(medium.text(), "mediumText").contains("version 3");
		requireThat(medium.agreed(), "mediumAgreed").isTrue();
		requireThat(medium.firstRoundDisagreements(), "mediumFirstRound").isEqualTo(1);
		requireThat(only(result, CLAUDE).evaluator().model(), "claudeEvaluator").isEqualTo(MEDIUM);
		requireThat(only(result, CLAUDE).assertionText(), "claudeText").isEqualTo(medium.text());
		EvaluatorSelectionResult.HarnessSelection codex = only(result, CODEX);
		requireThat(codex.evaluator().model(), "codexEvaluator").isEqualTo("codex-low");
		requireThat(codex.assertionText(), "codexText").isEqualTo(ORIGINAL);
		requireThat(entry(cache, CODEX, "codex-low").text(), "codexEntry").isEqualTo(ORIGINAL);
		requireThat(codex.validation().trialCount(), "codexN").isEqualTo(59);
		requireThat(cache.entries().size(), "entries").isEqualTo(3);
	}

	/**
	 * Verifies that the cheapest tier is tuned from the text that the user wrote even when an entry of a higher tier
	 * holds a tuned text.
	 *
	 * @throws IOException          if a session or a directory fails
	 * @throws InterruptedException if the operation is interrupted
	 */
	@Test
	public void cheapestTierStartsFromTheUsersText() throws IOException, InterruptedException
	{
		// Requirement: R-L34
		TunedAssertionCache base = baseline();
		CacheEntry medium = new CacheEntry(CLAUDE, MEDIUM, "high", "Tuned for medium, version 4.", List.of(),
			WordingSensitivityCheckResult.NOT_RUN, 0, true, ids(base), fixture().clock.instant().minus(Duration.ofDays(1)), 1,
			"fake-story-1");
		TunedAssertionCache stored = new TunedAssertionCache(base.assertionId(), base.identity(), base.trials(),
			List.of(medium));
		List<SelectionScript.Rewriting> rewritings = new ArrayList<>();
		SelectionScript script = script(evaluation ->
		{
			String expected = SelectionFixture.expectedOf(evaluation.trial());
			if (evaluation.model().equals(LOW) && evaluation.trial() == 0 && evaluation.version() == 0)
				return opposite(expected);
			return expected;
		}, rewritings);
		EvaluatorSelectionResult result = run(script, fixture().evaluated(), Optional.of(stored), claude(script));

		requireThat(rewritings.size(), "rewrites").isEqualTo(1);
		requireThat(rewritings.getFirst().version(), "startVersion").isEqualTo(0);
		requireThat(rewritings.getFirst().disagreements(), "disagreements").isEqualTo(List.of(0));
		requireThat(only(result).evaluator().model(), "evaluator").isEqualTo(LOW);
		requireThat(only(result).assertionText(), "assertionText").contains("version 1");
		requireThat(only(result).cacheUses().getFirst().reused(), "reused").isFalse();
		requireThat(entry(result.cache(), CLAUDE, MEDIUM).text(), "mediumText").isEqualTo(medium.text());
	}

	/**
	 * Verifies that an entry whose wording sensitivity check failed is not reused: the pair is tuned again from the
	 * user's text, and the new entry replaces the old one.
	 *
	 * @throws IOException          if a session or a directory fails
	 * @throws InterruptedException if the operation is interrupted
	 */
	@Test
	public void failedCheckEntryIsTunedAgain() throws IOException, InterruptedException
	{
		// Requirement: R-L34
		TunedAssertionCache base = baseline();
		CacheEntry failed = new CacheEntry(CLAUDE, LOW, "high", "Tuned before the check failed, version 5.",
			List.of("An altered text."), WordingSensitivityCheckResult.FAILED, 0, true, ids(base),
			fixture().clock.instant().minus(Duration.ofDays(1)), 1,
			"fake-story-1");
		TunedAssertionCache stored = new TunedAssertionCache(base.assertionId(), base.identity(), base.trials(),
			List.of(failed));
		List<SelectionScript.Rewriting> rewritings = new ArrayList<>();
		SelectionScript script = script(evaluation ->
		{
			String expected = SelectionFixture.expectedOf(evaluation.trial());
			if (evaluation.model().equals(LOW) && evaluation.trial() == 0 && evaluation.version() == 0)
				return opposite(expected);
			return expected;
		}, rewritings);
		EvaluatorSelectionResult result = run(script, fixture().evaluated(), Optional.of(stored), claude(script));

		requireThat(only(result).cacheUses().getFirst().reused(), "reused").isFalse();
		requireThat(rewritings.size(), "rewrites").isEqualTo(1);
		requireThat(rewritings.getFirst().version(), "startVersion").isEqualTo(0);
		requireThat(tuningSessions(script), "tuningSessions").isEqualTo(0);
		for (SessionRequest request : script.requests(SessionRole.EVALUATOR))
			requireThat(request.turns().getFirst(), "evaluatorRequest").doesNotContain("version 5");
		requireThat(result.cache().entries().size(), "entries").isEqualTo(1);
		CacheEntry replaced = entry(result.cache(), CLAUDE, LOW);
		requireThat(replaced.text(), "text").contains("version 1");
		// The old entry's altered texts are dropped, and the new entry's text gets its own check and altered texts
		requireThat(replaced.check(), "check").isEqualTo(WordingSensitivityCheckResult.PASSED);
		requireThat(replaced.alteredTexts(), "alteredTexts").isEqualTo(List.of("Altered condition 1 of version 1.",
			"Altered condition 2 of version 1."));
	}

	/**
	 * Verifies that an entry whose wording sensitivity check never ran is not reused: the pair is tuned again from the
	 * user's text and checked, and the new entry replaces the old one.
	 *
	 * @throws IOException          if a session or a directory fails
	 * @throws InterruptedException if the operation is interrupted
	 */
	@Test
	public void entryWithoutAPassedCheckIsTunedAgain() throws IOException, InterruptedException
	{
		// Requirement: R-L34
		TunedAssertionCache base = baseline();
		CacheEntry unchecked = new CacheEntry(CLAUDE, LOW, "high", "Tuned before any check ran, version 5.", List.of(),
			WordingSensitivityCheckResult.NOT_RUN, 0, true, ids(base), fixture().clock.instant().minus(Duration.ofDays(1)), 1,
			"fake-story-1");
		TunedAssertionCache stored = new TunedAssertionCache(base.assertionId(), base.identity(), base.trials(),
			List.of(unchecked));
		SelectionScript script = script(evaluation -> SelectionFixture.expectedOf(evaluation.trial()), new ArrayList<>());
		EvaluatorSelectionResult result = run(script, fixture().evaluated(), Optional.of(stored), claude(script));

		requireThat(only(result).cacheUses().getFirst().reused(), "reused").isFalse();
		for (SessionRequest request : script.requests(SessionRole.EVALUATOR))
			requireThat(request.turns().getFirst(), "evaluatorRequest").doesNotContain("version 5");
		CacheEntry replaced = entry(result.cache(), CLAUDE, LOW);
		requireThat(replaced.text(), "text").isEqualTo(ORIGINAL);
		requireThat(replaced.check(), "check").isEqualTo(WordingSensitivityCheckResult.PASSED);
		requireThat(result.cache().entries().size(), "entries").isEqualTo(1);
	}

	/**
	 * Verifies that tuning and reuse never change the text that the user wrote, and that each harness reads the text of
	 * its own entry.
	 *
	 * @throws IOException          if a session or a directory fails
	 * @throws InterruptedException if the operation is interrupted
	 */
	@Test
	public void userTextIsNeverOverwritten() throws IOException, InterruptedException
	{
		// Requirement: R-L34
		EvaluatedAssertion assertion = fixture().evaluated();
		// Under the original text, claude's cheapest tier reads trial 0 wrongly and codex's reads it rightly
		SelectionScript first = script(evaluation ->
		{
			String expected = SelectionFixture.expectedOf(evaluation.trial());
			if (evaluation.model().startsWith(CLAUDE) && evaluation.trial() == 0 && evaluation.version() == 0)
				return opposite(expected);
			return expected;
		}, new ArrayList<>());
		EvaluatorSelectionResult tuned = run(first, assertion, Optional.empty(), both(first));
		requireThat(assertion.assertion().statement(), "statementAfterTuning").isEqualTo(ORIGINAL);
		requireThat(only(tuned, CLAUDE).assertionText(), "claudeTuned").contains("version 1");
		requireThat(only(tuned, CODEX).assertionText(), "codexTuned").isEqualTo(ORIGINAL);
		requireThat(entry(tuned.cache(), CLAUDE, LOW).text(), "claudeEntry").isEqualTo(only(tuned, CLAUDE).assertionText());
		requireThat(entry(tuned.cache(), CODEX, "codex-low").text(), "codexEntry").isEqualTo(ORIGINAL);

		SelectionScript second = script(evaluation -> SelectionFixture.expectedOf(evaluation.trial()), new ArrayList<>());
		EvaluatorSelectionResult reused = run(second, assertion, Optional.of(tuned.cache()), both(second));
		requireThat(assertion.assertion().statement(), "statementAfterReuse").isEqualTo(ORIGINAL);
		requireThat(reused.cache().identity(), "identity").isEqualTo(tuned.cache().identity());
		requireThat(only(reused, CLAUDE).assertionText(), "claudeReused").isEqualTo(only(tuned, CLAUDE).assertionText());
		requireThat(only(reused, CODEX).assertionText(), "codexReused").isEqualTo(ORIGINAL);
		requireThat(second.requests(SessionRole.ASSERTION_REWRITER), "rewriteSessions").isEmpty();
	}

	/**
	 * Verifies that when no tier before the xhigh tier is certified, the xhigh-tier evaluator reads the text that the
	 * user wrote, never a tuned one, with either reason, while the entries of the tiers that were tried hold their
	 * tuned texts.
	 *
	 * @throws IOException          if a session or a directory fails
	 * @throws InterruptedException if the operation is interrupted
	 */
	@Test
	public void xhighFallbackReadsTheUsersText() throws IOException, InterruptedException
	{
		// Requirement: R-L34
		// The three tiers read trial 0 wrongly under every text
		SelectionScript exhausted = script(evaluation ->
		{
			String expected = SelectionFixture.expectedOf(evaluation.trial());
			if (evaluation.model().startsWith(CLAUDE) && evaluation.trial() == 0)
				return opposite(expected);
			return expected;
		}, new ArrayList<>());
		EvaluatorSelectionResult result = run(exhausted, fixture().evaluated(), Optional.empty(), claude(exhausted));

		EvaluatorSelectionResult.HarnessSelection selection = only(result);
		requireThat(selection.evaluator().agent(), "agent").isEqualTo(AssertionEvaluatorTiers.XHIGH_AGENT);
		requireThat(selection.reason(), "reason").isEqualTo(EvaluatorSelection.NO_CHEAPER_TIER_PASSED);
		requireThat(selection.assertionText(), "assertionText").isEqualTo(ORIGINAL);
		requireThat(result.cache().entries().size(), "entries").isEqualTo(3);
		for (CacheEntry entry : result.cache().entries())
		{
			requireThat(entry.text(), "entryText").contains("version").isNotEqualTo(ORIGINAL);
			requireThat(entry.agreed(), "agreed").isFalse();
		}

		// Every tier agrees with the tuning trials and reads one assertion certification trial of each attempt wrongly
		SelectionScript failing = script(evaluation ->
		{
			String expected = SelectionFixture.expectedOf(evaluation.trial());
			if (evaluation.model().startsWith(CLAUDE) && !evaluation.model().endsWith("xhigh") &&
				evaluation.trial() >= 100 && evaluation.trial() % 100 == 5 && evaluation.session() == 0)
			{
				return opposite(expected);
			}
			return expected;
		}, new ArrayList<>());
		EvaluatorSelectionResult failed = run(failing, fixture().evaluated(), Optional.empty(), claude(failing));
		requireThat(only(failed).evaluator().agent(), "failedAgent").isEqualTo(AssertionEvaluatorTiers.XHIGH_AGENT);
		requireThat(only(failed).reason(), "failedReason").isEqualTo(EvaluatorSelection.ASSERTION_CERTIFICATION_FAILED);
		requireThat(only(failed).assertionText(), "failedText").isEqualTo(ORIGINAL);
	}

	/**
	 * Verifies that a mismatched trial of assertion certification joins the shared assertion tuning trials after a failed
	 * attempt, that entries record the identifiers of the trials that they were tuned on, and that an entry that was
	 * tuned on fewer trials stays valid and keeps its identifiers when a later campaign reuses it.
	 *
	 * @throws IOException          if a session or a directory fails
	 * @throws InterruptedException if the operation is interrupted
	 */
	@Test
	public void joinedTrialsLeaveEarlierEntriesValid() throws IOException, InterruptedException
	{
		// Requirement: R-L34
		// Claude's cheapest tier reads trial 105 wrongly under the original text, and the xhigh tiers uphold the author
		SelectionScript first = script(evaluation ->
		{
			String expected = SelectionFixture.expectedOf(evaluation.trial());
			if (evaluation.model().equals(LOW) && evaluation.trial() == 105 && evaluation.version() == 0)
				return opposite(expected);
			return expected;
		}, new ArrayList<>());
		EvaluatorSelectionResult tuned = run(first, fixture().evaluated(), Optional.empty(), both(first));

		requireThat(tuned.trials().size(), "sharedTrials").isEqualTo(SelectionFixture.TRIALS + 1);
		requireThat(tuned.trials().stream().map(EvaluatorTrial::id).toList().contains("c1-t105"), "joined").isTrue();
		requireThat(tuned.cache().trials(), "cachedTrials").isEqualTo(tuned.trials());
		CacheEntry codex = entry(tuned.cache(), CODEX, "codex-low");
		requireThat(codex.trialIds().size(), "codexIds").isEqualTo(SelectionFixture.TRIALS + 1);
		requireThat(codex.trialIds().contains("c1-t105"), "codexJoined").isTrue();
		CacheEntry claude = entry(tuned.cache(), CLAUDE, LOW);
		requireThat(claude.trialIds().size(), "claudeIds").isEqualTo(SelectionFixture.TRIALS + 1);
		requireThat(claude.check(), "claudeCheck").isEqualTo(WordingSensitivityCheckResult.PASSED);

		// The claude entry stays valid with the identifiers of the trials that it was tuned on before the trial joined
		List<String> earlier = claude.trialIds().stream().filter(id -> !id.equals("c1-t105")).toList();
		CacheEntry kept = new CacheEntry(CLAUDE, LOW, claude.effort(), claude.text(), claude.alteredTexts(),
			claude.check(), claude.firstRoundDisagreements(), true, earlier, claude.lastUse(), 1, "fake-story-1");
		List<CacheEntry> entries = new ArrayList<>();
		for (CacheEntry entry : tuned.cache().entries())
		{
			if (entry.harness().equals(CLAUDE))
				entries.add(kept);
			else
				entries.add(entry);
		}
		TunedAssertionCache stored = new TunedAssertionCache(tuned.cache().assertionId(), tuned.cache().identity(),
			tuned.cache().trials(), entries);
		fixture().clock.advance(Duration.ofHours(1));
		SelectionScript second = script(evaluation -> SelectionFixture.expectedOf(evaluation.trial()), new ArrayList<>());
		EvaluatorSelectionResult reused = run(second, fixture().evaluated(), Optional.of(stored), both(second));

		requireThat(second.requests(SessionRole.ASSERTION_REWRITER), "rewriteSessions").isEmpty();
		requireThat(only(reused, CLAUDE).cacheUses().getFirst().reused(), "claudeReused").isTrue();
		requireThat(entry(reused.cache(), CLAUDE, LOW).trialIds(), "keptIds").isEqualTo(earlier);
		requireThat(reused.trials().size(), "trials").isEqualTo(SelectionFixture.TRIALS + 1);
	}

	/**
	 * Verifies that the files of a cache read back as the cache that they were written from, and that a file that does
	 * not follow the format is refused.
	 *
	 * @throws IOException               if a session or a directory fails
	 * @throws InterruptedException      if the operation is interrupted
	 * @throws ScenarioFormatException   if the files that this test wrote are refused
	 */
	@Test
	public void filesRoundTripAndRefuseWhatIsInvalid() throws IOException, InterruptedException, ScenarioFormatException
	{
		// Requirement: R-L34
		SelectionScript script = script(evaluation ->
		{
			String expected = SelectionFixture.expectedOf(evaluation.trial());
			if (evaluation.model().equals(LOW) && evaluation.trial() == 0 && evaluation.version() == 0)
				return opposite(expected);
			return expected;
		}, new ArrayList<>());
		TunedAssertionCache cache = run(script, fixture().evaluated(), Optional.empty(), both(script)).cache();

		Map<String, byte[]> files = TunedAssertionCacheFiles.write(fixture().json, cache);
		requireThat(files.keySet().contains(TunedAssertionCacheFiles.TUNING), "tuning").isTrue();
		requireThat(files.size(), "files").isEqualTo(1 + cache.entries().size());
		for (String path : files.keySet())
		{
			if (!path.equals(TunedAssertionCacheFiles.TUNING))
				requireThat(path, "entryPath").startsWith(TunedAssertionCacheFiles.ENTRIES + "/").endsWith(".json");
		}
		TunedAssertionCache read = TunedAssertionCacheFiles.read(fixture().json, cache.assertionId(), files);
		requireThat(read, "read").isEqualTo(cache);

		Map<String, byte[]> unknown = new HashMap<>(files);
		String tuning = new String(files.get(TunedAssertionCacheFiles.TUNING), StandardCharsets.UTF_8);
		unknown.put(TunedAssertionCacheFiles.TUNING,
			tuning.replaceFirst("\\{", "{\"surprise\":1,").getBytes(StandardCharsets.UTF_8));
		expectThrows(ScenarioFormatException.class,
			() -> TunedAssertionCacheFiles.read(fixture().json, cache.assertionId(), unknown));

		Map<String, byte[]> missing = new HashMap<>(files);
		missing.remove(TunedAssertionCacheFiles.TUNING);
		expectThrows(ScenarioFormatException.class,
			() -> TunedAssertionCacheFiles.read(fixture().json, cache.assertionId(), missing));

		Map<String, byte[]> renamed = new HashMap<>(files);
		String entryPath = TunedAssertionCacheFiles.entryPath(cache.entries().getFirst());
		renamed.put(TunedAssertionCacheFiles.ENTRIES + "/wrong-name.json", renamed.remove(entryPath));
		expectThrows(ScenarioFormatException.class,
			() -> TunedAssertionCacheFiles.read(fixture().json, cache.assertionId(), renamed));
	}

	/**
	 * Verifies that the files of an actions assertion's cache hold each trial's story and not an activity, are of format
	 * version 2, hold the evaluator version and story form of each entry, and read back as the cache that they were
	 * written from.
	 *
	 * @throws IOException             if a session or a directory fails
	 * @throws InterruptedException    if the operation is interrupted
	 * @throws ScenarioFormatException if the files that this test wrote are refused
	 */
	@Test
	public void filesStoreTheStoryAndEvaluatorIdentity() throws IOException, InterruptedException,
		ScenarioFormatException
	{
		// Requirement: R-I209
		TunedAssertionCache cache = actionsCache();

		Map<String, byte[]> files = TunedAssertionCacheFiles.write(fixture().json, cache);

		JsonNode tuning = fixture().json.readTree(new String(files.get(TunedAssertionCacheFiles.TUNING),
			StandardCharsets.UTF_8));
		requireThat(tuning.get("format_version").asInt(), "formatVersion").isEqualTo(2);
		JsonNode trial = tuning.get("trials").get(0);
		requireThat(trial.has("story"), "hasStory").isTrue();
		requireThat(trial.has("activity"), "hasActivity").isFalse();
		requireThat(trial.get("story").get(0).get(0).get("step").asString(), "firstStep").isEqualTo("run_command");
		JsonNode entry = fixture().json.readTree(new String(files.get(TunedAssertionCacheFiles.entryPath(
			cache.entries().getFirst())), StandardCharsets.UTF_8));
		requireThat(entry.get("format_version").asInt(), "entryVersion").isEqualTo(2);
		requireThat(entry.get("evaluator_version").asInt(), "evaluatorVersion").isEqualTo(1);
		requireThat(entry.get("story_form").asString(), "storyForm").isEqualTo("fake-story-1");
		requireThat(TunedAssertionCacheFiles.read(fixture().json, cache.assertionId(), files), "read").isEqualTo(cache);
	}

	/**
	 * Verifies that files of format version 1 that hold an activity are read as no cache, with a notice that names the
	 * assertion, because the story that an activity came from cannot be recovered.
	 *
	 * @throws IOException             if a session or a directory fails
	 * @throws InterruptedException    if the operation is interrupted
	 * @throws ScenarioFormatException if the files are refused
	 */
	@Test
	public void versionOneActionsCacheIsReadAsAbsent() throws IOException, InterruptedException, ScenarioFormatException
	{
		// Requirement: R-I209
		TunedAssertionCache cache = actionsCache();
		Map<String, byte[]> files = versionOne(TunedAssertionCacheFiles.write(fixture().json, cache), true);

		TunedAssertionCacheFiles.Stored stored = TunedAssertionCacheFiles.readStored(fixture().json, cache.assertionId(),
			files);

		requireThat(stored.cache().isPresent(), "cachePresent").isFalse();
		requireThat(stored.notice().orElseThrow(), "notice").contains(cache.assertionId()).contains("activity");
	}

	/**
	 * Verifies that files of format version 1 whose trials have no activity are migrated in memory: the trials are the
	 * same, each entry is reused without a tuning session, and the entry that a campaign used records the harness's
	 * evaluator version and story form.
	 *
	 * @throws IOException             if a session or a directory fails
	 * @throws InterruptedException    if the operation is interrupted
	 * @throws ScenarioFormatException if the files are refused
	 */
	@Test
	public void versionOneResponseCacheIsMigrated() throws IOException, InterruptedException, ScenarioFormatException
	{
		// Requirement: R-I209
		TunedAssertionCache base = baseline();
		Map<String, byte[]> files = versionOne(TunedAssertionCacheFiles.write(fixture().json, base), false);

		TunedAssertionCacheFiles.Stored stored = TunedAssertionCacheFiles.readStored(fixture().json, base.assertionId(),
			files);

		requireThat(stored.notice().isPresent(), "notice").isFalse();
		TunedAssertionCache migrated = stored.cache().orElseThrow();
		requireThat(migrated.trials(), "trials").isEqualTo(base.trials());
		requireThat(migrated.entries().getFirst().evaluatorVersion(), "version").isEqualTo(CacheEntry.UNRECORDED_VERSION);
		fixture().clock.advance(Duration.ofHours(1));
		SelectionScript second = script(evaluation -> SelectionFixture.expectedOf(evaluation.trial()), new ArrayList<>());
		EvaluatorSelectionResult reused = run(second, fixture().evaluated(), Optional.of(migrated), claude(second));
		requireThat(only(reused).cacheUses().getFirst().reused(), "reused").isTrue();
		requireThat(second.requests(SessionRole.EVALUATOR).size(), "evaluatorSessions").isEqualTo(59);
		CacheEntry used = entry(reused.cache(), CLAUDE, LOW);
		requireThat(used.evaluatorVersion(), "usedVersion").isEqualTo(1);
		requireThat(used.storyForm(), "usedForm").isEqualTo("fake-story-1");
	}

	/**
	 * Verifies that an entry tuned under another evaluator version or story form is found but not agreed: the tier
	 * evaluates the assertion tuning trials again under the entry's text, and the entry then records the current
	 * evaluator version and story form.
	 *
	 * @throws IOException          if a session or a directory fails
	 * @throws InterruptedException if the operation is interrupted
	 */
	@Test
	public void entryOfAnotherVersionOrFormRunsAgain() throws IOException, InterruptedException
	{
		// Requirement: R-I209
		TunedAssertionCache base = baseline();
		CacheEntry current = entry(base, CLAUDE, LOW);
		requireThat(current.evaluatorVersion(), "recordedVersion").isEqualTo(1);
		requireThat(current.storyForm(), "recordedForm").isEqualTo("fake-story-1");
		for (CacheEntry other : List.of(current.withIdentity(2, "fake-story-1"), current.withIdentity(1, "old-story-0")))
		{
			TunedAssertionCache stored = new TunedAssertionCache(base.assertionId(), base.identity(), base.trials(),
				List.of(other));
			SelectionScript script = script(evaluation -> SelectionFixture.expectedOf(evaluation.trial()),
				new ArrayList<>());

			EvaluatorSelectionResult result = run(script, fixture().evaluated(), Optional.of(stored), claude(script));

			requireThat(script.requests(SessionRole.EVALUATOR).size(), "evaluatorSessions").
				isEqualTo(2 * SelectionFixture.TRIALS + 59);
			requireThat(script.requests(SessionRole.ASSERTION_REWRITER), "rewriteSessions").isEmpty();
			requireThat(only(result).cacheUses().getFirst().reused(), "reused").isTrue();
			CacheEntry used = entry(result.cache(), CLAUDE, LOW);
			requireThat(used.text(), "text").isEqualTo(current.text());
			requireThat(used.evaluatorVersion(), "usedVersion").isEqualTo(1);
			requireThat(used.storyForm(), "usedForm").isEqualTo("fake-story-1");
		}
	}

	/**
	 * Returns the cache of an actions assertion that a first campaign stores when the tier agrees.
	 *
	 * @return the cache
	 * @throws IOException          if a session or a directory fails
	 * @throws InterruptedException if the operation is interrupted
	 */
	private TunedAssertionCache actionsCache() throws IOException, InterruptedException
	{
		SelectionScript script = script(evaluation -> SelectionFixture.expectedOf(evaluation.trial()), new ArrayList<>()).
			authoring(fixture()::withStory).certifying(fixture()::withStory);
		return run(script, fixture().evaluated(SelectionFixture.ORIGINAL_TEXT, EvidenceScope.ACTIONS), Optional.empty(),
			claude(script)).cache();
	}

	/**
	 * Returns the files of a cache as the previous release wrote them: format version 1, an activity where a trial
	 * has a story, and no evaluator version or story form on an entry.
	 *
	 * @param files        the files of this release
	 * @param withActivity {@code true} to give each trial that has a story an activity in its place
	 * @return the files
	 */
	private Map<String, byte[]> versionOne(Map<String, byte[]> files, boolean withActivity)
	{
		Map<String, byte[]> older = new HashMap<>();
		for (Map.Entry<String, byte[]> file : files.entrySet())
		{
			ObjectNode node = (ObjectNode) fixture().json.readTree(new String(file.getValue(), StandardCharsets.UTF_8));
			node.put("format_version", 1);
			if (file.getKey().equals(TunedAssertionCacheFiles.TUNING))
			{
				for (JsonNode trial : node.get("trials"))
				{
					ObjectNode object = (ObjectNode) trial;
					if (object.remove("story") != null && withActivity)
						object.putObject("activity").put("format_version", 1);
				}
			}
			else
				node.remove(List.of("evaluator_version", "story_form"));
			older.put(file.getKey(), fixture().json.writeValueAsBytes(node));
		}
		return older;
	}

	/**
	 * Returns the cache that a first campaign stores when every tier agrees.
	 *
	 * @return the cache, with the cheapest tier's entry
	 * @throws IOException          if a session or a directory fails
	 * @throws InterruptedException if the operation is interrupted
	 */
	private TunedAssertionCache baseline() throws IOException, InterruptedException
	{
		SelectionScript script = script(evaluation -> SelectionFixture.expectedOf(evaluation.trial()), new ArrayList<>());
		return run(script, fixture().evaluated(), Optional.empty(), claude(script)).cache();
	}

	/**
	 * Returns the evaluated assertion with a requirement whose description changed.
	 *
	 * @return the assertion
	 */
	private EvaluatedAssertion changedRequirement()
	{
		Requirement requirement = fixture().requirement;
		return new EvaluatedAssertion(fixture().evaluated().assertion(), new Requirement(requirement.id(),
			"Explain the topic in depth.", requirement.source(), requirement.trigger(), requirement.behaviors()));
	}

	/**
	 * Returns the identifiers of an assertion's tuning trials.
	 *
	 * @param cache the cache
	 * @return the identifiers
	 */
	private static List<String> ids(TunedAssertionCache cache)
	{
		return cache.trials().stream().map(EvaluatorTrial::id).toList();
	}

	/**
	 * Returns the entry of a pair of the harness whose effort is {@code high}.
	 *
	 * @param cache   the cache
	 * @param harness the harness's name
	 * @param model   the pair's model
	 * @return the entry
	 */
	private static CacheEntry entry(TunedAssertionCache cache, String harness, String model)
	{
		return entry(cache, harness, model, "high");
	}

	/**
	 * Returns the entry of a pair of a harness.
	 *
	 * @param cache   the cache
	 * @param harness the harness's name
	 * @param model   the pair's model
	 * @param effort  the pair's effort
	 * @return the entry
	 */
	private static CacheEntry entry(TunedAssertionCache cache, String harness, String model, String effort)
	{
		return cache.entries().stream().filter(entry -> entry.harness().equals(harness) &&
			entry.model().equals(model) && entry.effort().equals(effort)).findFirst().orElseThrow();
	}

	/**
	 * Returns the number of sessions that wrote assertion tuning trials.
	 *
	 * @param script the script
	 * @return the number
	 */
	private static int tuningSessions(SelectionScript script)
	{
		return (int) script.requests(SessionRole.EVALUATOR_TRIALS_AUTHOR).stream().
			filter(request -> !request.turns().getFirst().contains("Write exactly")).count();
	}

	/**
	 * Returns the other verdict.
	 *
	 * @param verdict {@code pass} or {@code fail}
	 * @return the other one
	 */
	private static String opposite(String verdict)
	{
		if (verdict.equals("pass"))
			return "fail";
		return "pass";
	}

	/**
	 * Returns the selection of the only harness of a result.
	 *
	 * @param result the result
	 * @return the harness's selection
	 */
	private static EvaluatorSelectionResult.HarnessSelection only(EvaluatorSelectionResult result)
	{
		requireThat(result.harnesses().size(), "harnesses").isEqualTo(1);
		return result.harnesses().getFirst();
	}

	/**
	 * Returns the selection of a harness.
	 *
	 * @param result  the result
	 * @param harness the harness's name
	 * @return the harness's selection
	 */
	private static EvaluatorSelectionResult.HarnessSelection only(EvaluatorSelectionResult result, String harness)
	{
		return result.harnesses().stream().filter(selection -> selection.harness().equals(harness)).findFirst().
			orElseThrow();
	}

	/**
	 * Returns a script that rewrites the text for every disagreement and records what each rewrite is asked.
	 *
	 * @param evaluator  decides each assertion evaluator verdict
	 * @param rewritings receives what each rewrite session is asked
	 * @return the script
	 */
	private SelectionScript script(SelectionScript.Evaluator evaluator, List<SelectionScript.Rewriting> rewritings)
	{
		SelectionFixture current = fixture();
		return new SelectionScript(current, evaluator, rewriting ->
		{
			rewritings.add(rewriting);
			return SelectionScript.rewriteAll(current, rewriting);
		});
	}

	/**
	 * Returns the factory of a run with the harness {@code claude}.
	 *
	 * @param script the fake sessions
	 * @return the factory
	 */
	private HarnessFactory claude(SelectionScript script)
	{
		return root -> List.of(fixture().harness(CLAUDE, SelectionFixture.tiersOf(CLAUDE), script, root));
	}

	/**
	 * Returns the factory of a run with the harnesses {@code claude} and {@code codex}.
	 *
	 * @param script the fake sessions
	 * @return the factory
	 */
	private HarnessFactory both(SelectionScript script)
	{
		return root -> List.of(fixture().harness(CLAUDE, SelectionFixture.tiersOf(CLAUDE), script, root),
			fixture().harness(CODEX, SelectionFixture.tiersOf(CODEX), script, root));
	}

	/**
	 * Runs evaluator selection against a script.
	 *
	 * @param script    the fake sessions of the contract author
	 * @param assertion the evaluated assertion
	 * @param stored    the cache that an earlier campaign stored
	 * @param harnesses creates the harnesses, given an existing directory for their evaluator directories
	 * @return the result
	 * @throws IOException          if a session or a directory fails
	 * @throws InterruptedException if the operation is interrupted
	 */
	private EvaluatorSelectionResult run(SelectionScript script, EvaluatedAssertion assertion,
		Optional<TunedAssertionCache> stored, HarnessFactory harnesses) throws IOException, InterruptedException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("tuned-assertion-cache"));
			Path project = Files.createDirectory(root.resolve("project"));
			Path authorDirectory = Files.createDirectory(root.resolve("author"));
			Path scratch = Files.createDirectory(root.resolve("scratch"));
			List<SelectionHarness> created = harnesses.create(root);
			EvaluatorSelection selection = new EvaluatorSelection(fixture().json, SelectionFixture.AUTHORING, fixture().split,
				script, created, fixture().clock, ParallelWindow.serial());
			return selection.select(fixture().test, assertion, project, authorDirectory, scratch, stored);
		}
	}

	/**
	 * Creates the harnesses of a run.
	 */
	@FunctionalInterface
	private interface HarnessFactory
	{
		/**
		 * Creates the harnesses.
		 *
		 * @param root an existing directory for the harnesses' evaluator directories
		 * @return the harnesses
		 * @throws IOException if a directory cannot be created
		 */
		List<SelectionHarness> create(Path root) throws IOException;
	}
}
