package com.holdmyspot.cat.common.optimizer.execution;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.campaign.Verdict;
import com.holdmyspot.cat.common.optimizer.contract.Assertion;
import com.holdmyspot.cat.common.optimizer.contract.AssertionEvaluatorProfile;
import com.holdmyspot.cat.common.optimizer.contract.AssertionEvaluatorTierResolution;
import com.holdmyspot.cat.common.optimizer.contract.DrawStream;
import com.holdmyspot.cat.common.optimizer.contract.DrawnTestCase;
import com.holdmyspot.cat.common.optimizer.contract.EvaluatedAssertion;
import com.holdmyspot.cat.common.optimizer.contract.Part;
import com.holdmyspot.cat.common.optimizer.contract.PromptTest;
import com.holdmyspot.cat.common.optimizer.contract.RecordedTrial;
import com.holdmyspot.cat.common.optimizer.contract.Split;
import com.holdmyspot.cat.common.optimizer.contract.TestCase;
import com.holdmyspot.cat.common.optimizer.contract.TrialProfile;
import com.holdmyspot.cat.common.optimizer.evidence.SessionEvidence;
import com.holdmyspot.cat.common.optimizer.execution.prompt.RefusalAnalysisPrompt;
import com.holdmyspot.cat.common.optimizer.execution.story.StoryExpander;
import com.holdmyspot.cat.common.optimizer.port.AssertionEvaluatorTiers;
import com.holdmyspot.cat.common.optimizer.port.SessionRequest;
import com.holdmyspot.cat.common.optimizer.port.SessionResult;
import com.holdmyspot.cat.common.optimizer.proposal.JsonResponse;
import com.holdmyspot.cat.common.optimizer.report.EnumNames;
import com.holdmyspot.cat.common.optimizer.workspace.FileTree;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Chooses the certified assertion evaluator of one evaluated assertion in each requested harness, and tunes the
 * assertion's text for each pair that a harness's tier resolves to, on the assertion tuning trials that the contract
 * author wrote once and on trials of assertion certification.
 * <p>
 * A pair is the model and effort that an assertion evaluator tier resolves to. Each harness tries its tiers, cheapest
 * first, and needs the tuned-assertion cache entry for the pair of the tier that it tries. It reuses the entry of
 * exactly that pair, with the assertion's current tuning identity, unless its wording sensitivity check failed, and
 * otherwise tunes a new entry. No entry serves another pair. The cache that the caller passes holds the entries of
 * earlier campaigns, and the result holds the cache to store: an entry is deleted when its tuning identity changed,
 * when it is for a harness that is requested and its pair resolves from none of that harness's tiers, and, beyond
 * {@value TunedAssertionCache#MAXIMUM_ENTRIES} entries, from the least recently used.
 * <p>
 * Tuning an entry evaluates each assertion tuning trial twice with the entry's pair, in two fresh sessions and without
 * the expected verdict. A trial on which a verdict differs from its expected verdict is a disagreement, and the count
 * of them in the first round is recorded. While disagreements remain, one rewrite session of the contract author
 * receives the pair's verdicts and settles each disagreement by rewriting the assertion's text, changing the expected
 * verdict or marking the trial faulty. A rewrite is requested only if the previous one strictly reduced the number of
 * disagreements, and at most {@value #MAXIMUM_REWRITES} are requested for an entry. The tuning of a harness's
 * cheapest tier starts from the text that the user wrote, and the tuning of a higher tier starts from the text of the
 * entry of the tier before it, in the same harness. The assertion tuning trials are written only when the cache holds
 * none for the current tuning identity, and they are shared by every entry. Settling a disagreement changes the
 * shared trials, and the entries that were tuned earlier stay valid.
 * <p>
 * A tier that agrees with every assertion tuning trial is validated on trials of assertion certification. A separate
 * session of the contract author writes 59 of them from the frozen text, a trial that repeats another counts once and
 * is replaced, and the tier evaluates each once. The tier is certified when it matches every expected verdict. A
 * mismatch is checked by two xhigh-tier evaluators of different harnesses, or by two sessions of the one harness's
 * xhigh-tier evaluator when only one harness is requested. A trial on which both side with the tier against the
 * expected verdict is faulty and replaced by a trial of the same class and kind that a session writes without seeing
 * a verdict, and that the tier evaluates. The evaluations of a faulty trial are not counted among the 59. At most
 * {@value #MAXIMUM_FAULTY_TRIALS} trials of an attempt are faulty and replaced: the next faulty evaluator-trial is not
 * replaced and fails the attempt. Any other mismatch fails the attempt. The mismatched trials then join the
 * shared assertion tuning trials, one rewrite session rewrites the entry's text against them without counting toward
 * the limit of {@value #MAXIMUM_REWRITES}, and the tier is validated on 59 new trials of assertion certification.
 * <p>
 * The wording sensitivity check shows that each set of evaluator trials depends on the assertion's wording. One session
 * of the contract author writes, from an entry's text with its requirement and evidence scope alone, one altered text
 * for each condition of the text, and the entry stores them. The harness's cheapest tier evaluates each evaluator trial
 * once under each altered text, and the set passes only if every altered text draws at least one verdict that differs
 * from an expected verdict. The check runs once on the entry's assertion tuning trials, when the tier agrees with all
 * of them and the entry's check has not run, and the entry stores the result, and it runs on each set of 59 trials of
 * assertion certification before the tier evaluates the first of them. An entry whose check failed is not reused. A set
 * that fails the check is not used: a fresh session of the contract author writes a replacement set, and sees the
 * altered texts that drew no differing verdict and no verdict, and the check runs on the replacement. A replacement
 * of the assertion tuning trials replaces the shared set, and the tier is tuned to it again. At most
 * {@value #MAXIMUM_REPLACEMENT_SETS} replacement sets are written for one entry, of both kinds of trials together, over
 * all its validation attempts and runs of its check, and over every run of the command that shares the record of the
 * contract author's sessions. When a set fails and its entry can get no other replacement set, the entry keeps the
 * failed result and the harness's xhigh-tier evaluator is its certified evaluator, with the reason
 * {@value #TRIALS_IGNORE_WORDING} and the text that the user wrote. A set of assertion certification that fails the
 * check after the replacement of a faulty trial changed it keeps each mismatch that was not faulty: it fails the
 * attempt as it does when the check passes.
 * <p>
 * After {@value #MAXIMUM_ATTEMPTS} failed attempts, and for a tier that does not agree with every assertion tuning
 * trial, the harness tries its next tier, {@code medium} and then {@code high}, with an entry of its own. When no tier
 * of a harness before the xhigh tier passes, the harness's xhigh-tier evaluator is its certified evaluator, which reads
 * the text that the user wrote, with the reason {@value #ASSERTION_CERTIFICATION_FAILED} if a tier agreed with every
 * assertion tuning trial and failed validation, or {@value #TOO_MANY_FAULTY_TRIALS} if the last validation attempt
 * ended at the cap on faulty evaluator-trials, otherwise {@value #NO_CHEAPER_TIER_PASSED}. No verdict of any evaluator
 * sets or changes an expected verdict.
 * <p>
 * CAT asks an assertion evaluator once more when it refuses the evaluator's answer, and analyses the refused answers
 * when the second answer is refused too, or when at least {@value #RATE_MINIMUM} of the first answers that one
 * harness gave for one text, and at least {@value #RATE_PERCENT}% of them, were refused. A cause in the tuned text of
 * the tier's entry is repaired, at most {@value #MAXIMUM_REPAIRS} times for an entry, and the tier starts again from
 * the repaired text once {@value #PRE_CHECK_SESSIONS} evaluator sessions answered it without a refusal. Any other
 * cause stops the selection. An analysis that holds a trial of assertion certification is kept apart from the others,
 * and the message that stops the selection after it repeats nothing that could hold the trial.
 * <p>
 * <b>Thread Safety:</b> This class is not thread-safe.
 */
public final class EvaluatorSelection
{
	/**
	 * The most rewrites that the shared text is given.
	 */
	public static final int MAXIMUM_REWRITES = 6;
	/**
	 * The reason that records that no tier before the xhigh tier agreed with every expected verdict.
	 */
	public static final String NO_CHEAPER_TIER_PASSED = "no_cheaper_tier_passed";
	/**
	 * The reason that records that a tier agreed with every assertion tuning trial but no tier before the xhigh tier
	 * passed validation.
	 */
	public static final String ASSERTION_CERTIFICATION_FAILED = "assertion_certification_failed";
	/**
	 * The reason that records that the wording sensitivity check failed on a set of evaluator trials of a tier's entry
	 * when the entry could get no other replacement set.
	 */
	public static final String TRIALS_IGNORE_WORDING = "trials_ignore_wording";
	/**
	 * The most replacement sets of evaluator trials that the contract author writes for one entry after a set failed the
	 * wording sensitivity check.
	 */
	public static final int MAXIMUM_REPLACEMENT_SETS = 2;
	/**
	 * The most trials of assertion certification of one validation attempt that are faulty and replaced. The next
	 * faulty evaluator-trial of the attempt fails it.
	 */
	public static final int MAXIMUM_FAULTY_TRIALS = 10;
	/**
	 * The reason that records that a validation attempt ended because a faulty evaluator-trial followed the
	 * {@value #MAXIMUM_FAULTY_TRIALS} trials of the attempt that were faulty and replaced.
	 */
	public static final String TOO_MANY_FAULTY_TRIALS = "too_many_faulty_trials";
	/**
	 * The most validation attempts that one tier gets.
	 */
	public static final int MAXIMUM_ATTEMPTS = 2;
	/**
	 * The fewest refused first answers that one harness gave for one text that lead to an analysis.
	 */
	public static final int RATE_MINIMUM = 5;
	/**
	 * The smallest share, in percent, of refused first answers that one harness gave for one text that leads to an
	 * analysis.
	 */
	public static final int RATE_PERCENT = 5;
	/**
	 * The number of evaluator sessions that check a repaired text before the selection resumes.
	 */
	public static final int PRE_CHECK_SESSIONS = 10;
	/**
	 * The most repairs of the text of one entry.
	 */
	public static final int MAXIMUM_REPAIRS = 2;
	private static final int SESSIONS_PER_TRIAL = 2;
	private static final int MAXIMUM_REPLACEMENT_SESSIONS = 3;
	private static final String ANALYSES = "refusal-analyses";
	/**
	 * The id that {@link #named} gives a trial of assertion certification.
	 */
	private static final Pattern CERTIFICATION_ID = Pattern.compile("c\\d+-.*", Pattern.DOTALL);
	private static final String SECOND_REFUSAL = "second_refusal";
	private static final String REFUSAL_RATE = "refusal_rate";
	private static final String PRE_CHECK = "pre_check";
	private final JsonMapper json;
	private final TrialProfile authoring;
	private final Split split;
	private final SelectionSessions sessions;
	private final List<SelectionHarness> harnesses;
	private final Clock clock;
	private final ParallelWindow window;
	private final EvaluatorTrialsProtocol evaluatorTrials;
	private final AssertionRewriteProtocol rewriting;
	private final AlteredTextsProtocol altering;
	private final RefusalAnalysisProtocol analyzing;
	private final AssertionRepairProtocol repairing;

	/**
	 * Creates the selection.
	 *
	 * @param json      the operation-owned JSON mapper
	 * @param authoring the profile that the contract author's sessions run in
	 * @param split     the split of test cases into the development and held-out parts
	 * @param sessions  runs the contract author's sessions
	 * @param harnesses the requested harnesses, each with what runs its assertion evaluator sessions
	 * @param clock     the clock that stamps each use of a cache entry
	 * @param window    the sessions of this selection that run at once. When it admits more than one, the
	 *                  {@code sessions} and the harnesses' sessions and protocols are called from several threads at the
	 *                  same time
	 * @throws NullPointerException     if any argument is null
	 * @throws IllegalArgumentException if {@code harnesses} is empty or two harnesses share a name
	 */
	public EvaluatorSelection(JsonMapper json, TrialProfile authoring, Split split, SelectionSessions sessions,
		List<SelectionHarness> harnesses, Clock clock, ParallelWindow window)
	{
		requireThat(json, "json").isNotNull();
		requireThat(authoring, "authoring").isNotNull();
		requireThat(split, "split").isNotNull();
		requireThat(sessions, "sessions").isNotNull();
		requireThat(harnesses, "harnesses").isNotEmpty();
		requireThat(clock, "clock").isNotNull();
		requireThat(window, "window").isNotNull();
		Set<String> names = new HashSet<>();
		for (SelectionHarness harness : harnesses)
		{
			if (!names.add(harness.name()))
				throw new IllegalArgumentException("Two harnesses are named '" + harness.name() + "'");
		}
		this.json = json;
		this.authoring = authoring;
		this.split = split;
		this.sessions = sessions;
		this.harnesses = List.copyOf(harnesses);
		this.clock = clock;
		this.window = window;
		Map<String, StoryExpander> expanders = new LinkedHashMap<>();
		for (SelectionHarness harness : harnesses)
			expanders.put(harness.name(), harness.expander());
		this.evaluatorTrials = new EvaluatorTrialsProtocol(json, expanders);
		this.rewriting = new AssertionRewriteProtocol(json);
		this.altering = new AlteredTextsProtocol(json);
		this.analyzing = new RefusalAnalysisProtocol(json);
		this.repairing = new AssertionRepairProtocol(json);
	}

	/**
	 * Selects the certified evaluator of an evaluated assertion in each harness, and reuses or tunes the assertion's text
	 * for the pair of each tier that a harness tries.
	 *
	 * @param test            the assertion's prompt test
	 * @param assertion       the evaluated assertion, with the text that the user wrote
	 * @param project         the staged project that the evaluator trials of an actions assertion change
	 * @param authorDirectory the existing, empty directory that the contract author's sessions work in
	 * @param scratch         an existing, private directory for the files that the evaluator sessions read
	 * @param stored          the tuned-assertion cache of the assertion that earlier campaigns stored, or empty if
	 *                        there is none
	 * @return the assertion tuning trials that remain, each harness's certified evaluator, the text that it reads and the
	 *   cache entries that it used, and the cache to store
	 * @throws NullPointerException if any argument is null
	 * @throws IOException          if a session does not complete, the contract author's output or an evaluator's
	 *                              verdict is invalid, an evaluator trial cannot be staged, or a harness defines no agent
	 *                              for one of the four tiers
	 * @throws InterruptedException if the operation is interrupted
	 */
	public EvaluatorSelectionResult select(PromptTest test, EvaluatedAssertion assertion, Path project,
		Path authorDirectory, Path scratch, Optional<TunedAssertionCache> stored) throws IOException, InterruptedException
	{
		return select(test, assertion, project, authorDirectory, scratch, stored, TunedAssertionCacheSink.discarding());
	}

	/**
	 * Selects the certified evaluator of an evaluated assertion in each harness, as {@link #select(PromptTest,
	 * EvaluatedAssertion, Path, Path, Path, Optional)} does, and hands the assertion's cache to a sink each time what the
	 * cache holds changes, so that the tuning survives a selection that does not finish. The sink receives the cache once
	 * the assertion tuning trials are checked and before any evaluator session reads them, and again after each of these:
	 * a tier's tuning ends and its wording sensitivity check result is recorded, a replacement set of assertion tuning
	 * trials replaces the set, mismatched trials of assertion certification join the set, a reused entry's last use
	 * changes, and a validation attempt fails an entry's wording sensitivity check. The trials of assertion
	 * certification that are in progress are never handed over, except the mismatched trials that joined the assertion
	 * tuning trials.
	 *
	 * @param test            the assertion's prompt test
	 * @param assertion       the evaluated assertion, with the text that the user wrote
	 * @param project         the staged project that the evaluator trials of an actions assertion change
	 * @param authorDirectory the existing, empty directory that the contract author's sessions work in
	 * @param scratch         an existing, private directory for the files that the evaluator sessions read
	 * @param stored          the tuned-assertion cache of the assertion that earlier campaigns stored, or empty if
	 *                        there is none
	 * @param sink            receives the cache each time it changes
	 * @return the assertion tuning trials that remain, each harness's certified evaluator, the text that it reads and the
	 *   cache entries that it used, and the cache to store
	 * @throws NullPointerException if any argument is null
	 * @throws IOException          if a session does not complete, the contract author's output or an evaluator's
	 *                              verdict is invalid, an evaluator trial cannot be staged, a harness defines no agent
	 *                              for one of the four tiers, or the sink cannot keep the cache
	 * @throws InterruptedException if the operation is interrupted
	 */
	public EvaluatorSelectionResult select(PromptTest test, EvaluatedAssertion assertion, Path project,
		Path authorDirectory, Path scratch, Optional<TunedAssertionCache> stored, TunedAssertionCacheSink sink)
		throws IOException, InterruptedException
	{
		requireThat(scratch, "scratch").isNotNull();
		Path analyses = scratch.resolve(ANALYSES);
		return select(test, assertion, project, authorDirectory, scratch, stored, sink, analyses, analyses);
	}

	/**
	 * Selects the certified evaluator of an evaluated assertion in each harness, as {@link #select(PromptTest,
	 * EvaluatedAssertion, Path, Path, Path, Optional, TunedAssertionCacheSink)} does, and keeps the analysis of each
	 * refused verdict in a directory.
	 * <p>
	 * CAT asks an assertion evaluator once more when it refuses the evaluator's answer, and uses the second answer when
	 * it accepts it. The evaluator refusal analyst analyses the refused answers when the second answer is also refused,
	 * or when at least {@value #RATE_MINIMUM} of the first answers that one harness gave for one text, and at least
	 * {@value #RATE_PERCENT}% of them, were refused. When the analysis places the cause in the tuned text of the tier's
	 * entry, the contract author repairs the text, {@value #PRE_CHECK_SESSIONS} evaluator sessions on the repaired text
	 * must give no refused answer, and the tier is tuned again from the repaired text; a refused answer in those
	 * sessions is analysed again. An entry is repaired at most {@value #MAXIMUM_REPAIRS} times. Any other analysis stops
	 * the selection with a {@link RefusedSessionException} whose message names the analysis file first.
	 *
	 * @param test            the assertion's prompt test
	 * @param assertion       the evaluated assertion, with the text that the user wrote
	 * @param project         the staged project that the evaluator trials of an actions assertion change
	 * @param authorDirectory the existing, empty directory that the contract author's sessions work in
	 * @param scratch         an existing, private directory for the files that the evaluator sessions read
	 * @param stored          the tuned-assertion cache of the assertion that earlier campaigns stored, or empty if
	 *                        there is none
	 * @param sink            receives the cache each time it changes
	 * @param analyses        the directory that receives the analysis of each refused verdict and the repair that
	 *                        followed it; it is created when the first analysis is kept
	 * @param heldOutAnalyses the directory that receives them instead when a refused verdict is on a trial of assertion
	 *                        certification, which no session that shapes a candidate may read
	 * @return the assertion tuning trials that remain, each harness's certified evaluator, the text that it reads and the
	 *   cache entries that it used, and the cache to store
	 * @throws NullPointerException    if any argument is null
	 * @throws RefusedSessionException if the provider or the request server refused or ended a session, or an analysis
	 *                                 of refused verdicts did not lead to a repaired text that evaluators answer
	 * @throws IOException             if a session does not complete, the contract author's output is invalid, an
	 *                                 evaluator trial cannot be staged, a harness defines no agent for one of the four
	 *                                 tiers, or the sink or the analyses directory cannot be written
	 * @throws InterruptedException    if the operation is interrupted
	 */
	public EvaluatorSelectionResult select(PromptTest test, EvaluatedAssertion assertion, Path project,
		Path authorDirectory, Path scratch, Optional<TunedAssertionCache> stored, TunedAssertionCacheSink sink,
		Path analyses, Path heldOutAnalyses) throws IOException, InterruptedException
	{
		requireThat(test, "test").isNotNull();
		requireThat(assertion, "assertion").isNotNull();
		requireThat(project, "project").isNotNull();
		requireThat(authorDirectory, "authorDirectory").isNotNull();
		requireThat(scratch, "scratch").isNotNull();
		requireThat(stored, "stored").isNotNull();
		requireThat(sink, "sink").isNotNull();
		requireThat(analyses, "analyses").isNotNull();
		requireThat(heldOutAnalyses, "heldOutAnalyses").isNotNull();
		List<Member> members = new ArrayList<>(harnesses.size());
		for (SelectionHarness harness : harnesses)
			members.add(new Member(harness, new AssertionExampleEvidence(json, harness.protocol()), resolveTiers(harness)));
		List<TestCase> cases = split.testCases(test, Part.DEVELOPMENT);
		if (cases.isEmpty())
			throw new IOException("The prompt test '" + test.id() + "' has no development test case");
		String id = assertion.assertion().id();
		TuningIdentity identity = TuningIdentity.of(test, assertion, cases);
		State state = new State(test, cases, project, scratch, assertion, identity, sink,
			entry -> !resolvesFromATier(entry, members), analyses, heldOutAnalyses);
		if (stored.isPresent() && stored.get().assertionId().equals(id) && stored.get().identity().equals(identity))
		{
			requireStoredTurns(test, stored.get());
			state.live.addAll(stored.get().trials());
			evaluatorTrials.expand(state.live);
			for (CacheEntry entry : stored.get().entries())
			{
				if (resolvesFromATier(entry, members))
					state.entries.put(State.key(entry), entry);
			}
			state.authorSessions.set(highestSession(state.live));
		}
		if (state.live.isEmpty())
			state.live.addAll(writeTrials(state, assertion, authorDirectory));
		// The trials are checked, so a selection that stops from here on keeps them
		state.keep();

		List<EvaluatorSelectionResult.HarnessSelection> selections = new ArrayList<>(members.size());
		for (Member member : members)
			selections.add(certify(state.fork(), member, members, authorDirectory));
		return new EvaluatorSelectionResult(state.live, selections, state.cache());
	}

	/**
	 * Indicates whether an entry stays in the cache with respect to the tiers of its harness: it is for a harness that is
	 * not requested, or for a pair that one of the harness's tiers resolves to.
	 *
	 * @param entry   the entry
	 * @param members every requested harness
	 * @return {@code false} if the harness is requested and none of its tiers resolves to the entry's pair
	 */
	private static boolean resolvesFromATier(CacheEntry entry, List<Member> members)
	{
		for (Member member : members)
		{
			if (!member.harness().name().equals(entry.harness()))
				continue;
			for (AssertionEvaluatorTierResolution tier : member.ladder())
			{
				if (entry.isFor(entry.harness(), tier))
					return true;
			}
			return false;
		}
		return true;
	}

	/**
	 * Returns the number of the last session of the contract author that wrote a trial of assertion certification that
	 * joined the assertion tuning trials.
	 *
	 * @param trials the assertion tuning trials
	 * @return the number, or 0 if no assertion certification trial joined them
	 */
	private static int highestSession(List<EvaluatorTrial> trials)
	{
		Pattern joined = Pattern.compile("[cr](\\d{1,9})-.*");
		int highest = 0;
		for (EvaluatorTrial trial : trials)
		{
			Matcher matcher = joined.matcher(trial.id());
			if (matcher.matches())
				highest = Math.max(highest, Integer.parseInt(matcher.group(1)));
		}
		return highest;
	}

	/**
	 * Resolves the tiers that a harness tries before its xhigh tier, in order. A harness must define all four assertion
	 * evaluator agents, so the xhigh agent is checked here too, before any session starts.
	 *
	 * @param harness the harness
	 * @return the resolutions of the tiers before the xhigh tier
	 * @throws IOException          if the harness defines no agent for a tier, or an agent cannot be resolved
	 * @throws InterruptedException if the operation is interrupted
	 */
	private static List<AssertionEvaluatorTierResolution> resolveTiers(SelectionHarness harness)
		throws IOException, InterruptedException
	{
		List<AssertionEvaluatorTierResolution> ladder = new ArrayList<>(AssertionEvaluatorTiers.CHEAPER_AGENTS.size());
		for (String agent : AssertionEvaluatorTiers.CHEAPER_AGENTS)
			ladder.add(resolveAgent(harness, agent));
		resolveAgent(harness, AssertionEvaluatorTiers.XHIGH_AGENT);
		return ladder;
	}

	/**
	 * Resolves one assertion evaluator agent of a harness.
	 *
	 * @param harness the harness
	 * @param agent   the agent's name
	 * @return the agent's resolution
	 * @throws IOException          if the harness defines no such agent, or the agent cannot be resolved
	 * @throws InterruptedException if the operation is interrupted
	 */
	private static AssertionEvaluatorTierResolution resolveAgent(SelectionHarness harness, String agent)
		throws IOException, InterruptedException
	{
		Optional<AssertionEvaluatorTierResolution> resolution = harness.tiers().resolve(agent);
		if (resolution.isEmpty())
		{
			throw new IOException("The harness '" + harness.name() + "' defines no " + agent + " agent, and every " +
				"assertion evaluator agent (" + String.join(", ", AssertionEvaluatorTiers.CHEAPER_AGENTS) + ", " +
				AssertionEvaluatorTiers.XHIGH_AGENT + ") must be defined to select an evaluator");
		}
		return resolution.get();
	}

	/**
	 * Runs the contract author's session that writes the assertion tuning trials, and checks every trial before any
	 * evaluator session reads one: the trial's turns, then its staging, in the order of the trials.
	 *
	 * @param state           the state of the selection
	 * @param assertion       the evaluated assertion
	 * @param authorDirectory the author's directory
	 * @return the trials
	 * @throws IOException          if the session does not complete, its output is invalid, or a trial cannot be staged
	 * @throws InterruptedException if the operation is interrupted
	 */
	private List<EvaluatorTrial> writeTrials(State state, EvaluatedAssertion assertion, Path authorDirectory)
		throws IOException, InterruptedException
	{
		SessionRequest request = evaluatorTrials.request(authorDirectory, authoring, EvaluatorTrialsJob.TUNING, assertion,
			state.test, state.cases);
		SessionResult.Completed completed = authorSession(request, "The evaluator trials session");
		List<EvaluatorTrial> trials = evaluatorTrials.read(completed, EvaluatorTrialsJob.TUNING, assertion, state.cases);
		for (EvaluatorTrial trial : trials)
			requireTurns(state.test, trial);
		stageAll(state, trials);
		return trials;
	}

	/**
	 * Stages every trial of a set that a session of the contract author wrote, in order, so that a trial that cannot be
	 * staged is refused before any evaluator session of the set starts. A trial that was staged is staged once, and each
	 * evaluator session reads that staging.
	 *
	 * @param state  the state that holds the staged records
	 * @param trials the trials
	 * @throws IOException if a trial's activity is not in CAT's form or a project change leaves the project
	 */
	private void stageAll(State state, List<EvaluatorTrial> trials) throws IOException
	{
		for (EvaluatorTrial trial : trials)
		{
			for (SelectionHarness harness : harnesses)
				state.recorded(harness.name(), trial);
		}
	}

	/**
	 * Requires each trial of a stored cache to answer every turn of the prompt test, as a trial that a session wrote
	 * does.
	 *
	 * @param test   the prompt test
	 * @param stored the cache of an earlier campaign
	 * @throws IOException if a stored trial's turns of trial_response are not the test's turns
	 */
	private static void requireStoredTurns(PromptTest test, TunedAssertionCache stored) throws IOException
	{
		for (EvaluatorTrial trial : stored.trials())
			requireTurns(test, trial);
	}

	/**
	 * Requires an evaluator trial to answer every turn of the prompt test.
	 *
	 * @param test  the prompt test
	 * @param trial the trial
	 * @throws IOException if the trial's turns of trial_response are not the test's turns
	 */
	private static void requireTurns(PromptTest test, EvaluatorTrial trial) throws IOException
	{
		EvaluatorTrialsProtocol.requireTurns(test, List.of(trial));
	}

	/**
	 * Tunes the lane's text against one tier of its harness, until the tier agrees with every expected verdict or no
	 * further rewrite is allowed.
	 *
	 * @param lane      the harness's own copy of the state, which this call changes
	 * @param member    the harness
	 * @param tier      the tier whose verdicts the text is tuned to
	 * @param directory the contract author's directory
	 * @param free      {@code true} if the first rewrite is not counted toward the limit, because it follows a failed
	 *                  validation attempt
	 * @return each assertion tuning trial that remains with the tier's verdicts under the final text, and the number of
	 *   trials that the tier disagreed with in the first round
	 * @throws IOException          if a session does not complete or its output is invalid
	 * @throws InterruptedException if the operation is interrupted
	 */
	private Tuned tune(State lane, Member member, AssertionEvaluatorTierResolution tier, Path directory, boolean free)
		throws IOException, InterruptedException
	{
		int previous = Integer.MAX_VALUE;
		int firstRound = -1;
		boolean rewritten = false;
		while (true)
		{
			EvaluatedAssertion current = lane.current();
			List<TuningRecord> records = new ArrayList<>(lane.live.size());
			List<List<AssertionVerdict>> verdicts = verdicts(lane, member, tier, current, lane.live);
			for (int i = 0; i < lane.live.size(); ++i)
			{
				Map<String, List<AssertionVerdict>> given = Map.of(member.harness().name(), verdicts.get(i));
				records.add(new TuningRecord(lane.live.get(i), given));
			}
			int disagreements = disagreeing(records).size();
			if (firstRound < 0)
				firstRound = disagreements;
			if (disagreements == 0)
				return new Tuned(records, firstRound);
			boolean counted = !free || rewritten;
			if (counted && (lane.counted == MAXIMUM_REWRITES || rewritten && disagreements >= previous))
				return new Tuned(records, firstRound);
			previous = disagreements;
			rewritten = true;
			if (counted)
				++lane.counted;
			SessionRequest request = rewriting.request(directory, authoring, current, records, lane.test, lane.cases);
			SessionResult.Completed completed = authorSession(request, "The rewrite session");
			AssertionRewrite rewrite = rewriting.read(completed, lane.text, records);
			lane.apply(tier.agent(), rewrite);
		}
	}

	/**
	 * Returns the records on which a verdict differs from the expected verdict.
	 *
	 * @param records the records
	 * @return the disagreements
	 */
	private static List<TuningRecord> disagreeing(List<TuningRecord> records)
	{
		return records.stream().filter(TuningRecord::disagrees).toList();
	}

	/**
	 * Selects the certified evaluator of one harness: the first of its tiers, cheapest first, that agrees with every
	 * assertion tuning trial and passes validation on trials of assertion certification, otherwise its xhigh tier. Each
	 * tier that it tries uses the cache entry of its pair, which the tier reuses or tunes. A tier whose evaluators'
	 * refused answers lead to a repair of the entry's text starts again from the repaired text.
	 *
	 * @param lane      the harness's own copy of the state, which this call changes
	 * @param member    the harness
	 * @param members   every requested harness
	 * @param directory the contract author's directory
	 * @return the harness's selection
	 * @throws RefusedSessionException if a session was refused, or an analysis of refused answers stopped the selection
	 * @throws IOException             if a session does not complete or its output is invalid
	 * @throws InterruptedException    if the operation is interrupted
	 */
	private EvaluatorSelectionResult.HarnessSelection certify(State lane, Member member, List<Member> members,
		Path directory) throws IOException, InterruptedException
	{
		String name = member.harness().name();
		List<EvaluatorSelectionResult.Attempt> attempts = new ArrayList<>();
		List<EvaluatorSelectionResult.CacheUse> uses = new ArrayList<>();
		String start = lane.declared.assertion().statement();
		List<TuningRecord> remaining = new ArrayList<>();
		boolean failedValidation = false;
		List<AssertionEvaluatorTierResolution> ladder = member.ladder();
		for (AssertionEvaluatorTierResolution tier : ladder)
		{
			int usesBefore = uses.size();
			int attemptsBefore = attempts.size();
			TierOutcome outcome;
			while (true)
			{
				try
				{
					outcome = certifyTier(lane, member, members, tier, directory, start, attempts, uses);
					break;
				}
				catch (RefusedVerdictsException e)
				{
					start = recover(lane, member, tier, directory, e);
					// The tier starts again from the repaired text, so what it did on the refused text is not a use
					uses.subList(usesBefore, uses.size()).clear();
					attempts.subList(attemptsBefore, attempts.size()).clear();
				}
			}
			if (outcome.selection() != null)
				return outcome.selection();
			remaining = outcome.remaining();
			if (outcome.failedValidation())
				failedValidation = true;
			// The next tier starts from the text of this tier's entry as tuning or validation left it
			start = lane.text;
		}
		String reason = NO_CHEAPER_TIER_PASSED;
		if (failedValidation)
		{
			reason = ASSERTION_CERTIFICATION_FAILED;
			if (TOO_MANY_FAULTY_TRIALS.equals(attempts.getLast().reason()))
				reason = TOO_MANY_FAULTY_TRIALS;
		}
		return harnessSelection(lane, name, member.harness().tiers().xhigh(), reason, remaining,
			lane.declared.assertion().statement(), attempts, 0, uses);
	}

	/**
	 * What trying one tier of a harness led to.
	 *
	 * @param selection        the harness's selection, or {@code null} if the harness tries its next tier
	 * @param remaining        the assertion tuning trials on which the tier disagrees, or an empty list
	 * @param failedValidation {@code true} if the tier agreed with every assertion tuning trial and failed validation
	 */
	private record TierOutcome(EvaluatorSelectionResult.HarnessSelection selection, List<TuningRecord> remaining,
		boolean failedValidation)
	{
		/**
		 * Returns the outcome that ends the harness's selection.
		 *
		 * @param selection the harness's selection
		 * @return the outcome
		 */
		static TierOutcome selected(EvaluatorSelectionResult.HarnessSelection selection)
		{
			return new TierOutcome(selection, List.of(), false);
		}
	}

	/**
	 * Tries one tier of a harness: reuses or tunes the entry of its pair from a text, checks the entry, and validates
	 * the tier when it agrees with every assertion tuning trial.
	 *
	 * @param lane      the harness's own copy of the state, which this call changes
	 * @param member    the harness
	 * @param members   every requested harness
	 * @param tier      the tier
	 * @param directory the contract author's directory
	 * @param start     the text that the tier's entry starts from when it is tuned
	 * @param attempts  receives each validation attempt
	 * @param uses      receives the use of the tier's entry
	 * @return what trying the tier led to
	 * @throws RefusedVerdictsException if refused answers of an assertion evaluator are to be analysed
	 * @throws IOException              if a session does not complete or its output is invalid
	 * @throws InterruptedException     if the operation is interrupted
	 */
	private TierOutcome certifyTier(State lane, Member member, List<Member> members,
		AssertionEvaluatorTierResolution tier, Path directory, String start,
		List<EvaluatorSelectionResult.Attempt> attempts, List<EvaluatorSelectionResult.CacheUse> uses)
		throws IOException, InterruptedException
	{
		String name = member.harness().name();
		// The sink learns of the pair before any of its sessions, so that a resumed selection knows that this one tried it
		if (lane.tried.add(new CacheEntry.Pair(name, tier.model(), tier.effort())))
			lane.keep();
		CacheEntry found = lane.entries.get(State.key(name, tier));
		if (found != null && !found.check().allowsReuse())
			found = null;
		boolean reused = found != null;
		lane.begin(start);
		List<TuningRecord> remaining;
		if (reused)
		{
			StoryExpander expander = member.harness().expander();
			boolean current = found.agreesWith(expander.evaluatorVersion(), expander.form());
			lane.text = found.text();
			lane.firstRound = found.firstRoundDisagreements();
			lane.put(found.withLastUse(clock.instant()));
			if (found.agreed() && current)
				remaining = List.of();
			else
				remaining = evaluateTuningTrials(lane, member, tier);
			// The entry records the evaluator version and story form that it now stands for
			if (!current || found.evaluatorVersion() == CacheEntry.UNRECORDED_VERSION)
				lane.store(member, tier, remaining.isEmpty(), clock.instant());
		}
		else
		{
			Tuned tuned = tune(lane, member, tier, directory, false);
			lane.firstRound = tuned.firstRound();
			remaining = disagreeing(tuned.records());
			lane.store(member, tier, remaining.isEmpty(), clock.instant());
		}
		if (remaining.isEmpty())
			remaining = checkEntry(lane, member, tier, directory);
		// The tier's tuning ended and its check result is recorded, or the entry's last use changed
		lane.keep();
		CacheEntry used = lane.entries.get(State.key(name, tier));
		uses.add(new EvaluatorSelectionResult.CacheUse(tier, reused, used.firstRoundDisagreements(), used.check()));
		if (!remaining.isEmpty())
			return new TierOutcome(null, remaining, false);
		if (used.check() == WordingSensitivityCheckResult.FAILED)
			return TierOutcome.selected(trialsIgnoreWording(lane, member, attempts, uses));
		remaining = validate(lane, member, members, tier, directory, attempts);
		CacheEntry validated = lane.entries.get(State.key(name, tier));
		if (validated.check() == WordingSensitivityCheckResult.FAILED)
		{
			uses.set(uses.size() - 1, new EvaluatorSelectionResult.CacheUse(tier, reused,
				validated.firstRoundDisagreements(), validated.check()));
			return TierOutcome.selected(trialsIgnoreWording(lane, member, attempts, uses));
		}
		if (attempts.getLast().passed())
		{
			return TierOutcome.selected(harnessSelection(lane, name, tier, null, List.of(), lane.text, attempts,
				EvaluatorTrialsJob.ASSERTION_CERTIFICATION.minimum(), uses));
		}
		return new TierOutcome(null, remaining, true);
	}

	/**
	 * Returns the selection of a harness whose tier's entry failed the wording sensitivity check on a set of evaluator
	 * trials when it could get no other replacement set: the harness's xhigh-tier evaluator, which reads the text that
	 * the user wrote.
	 *
	 * @param lane     the harness's own copy of the state
	 * @param member   the harness
	 * @param attempts the validation attempts
	 * @param uses     the cache entries that the harness used
	 * @return the harness's selection
	 * @throws IOException if the harness defines no xhigh-tier agent
	 */
	private static EvaluatorSelectionResult.HarnessSelection trialsIgnoreWording(State lane, Member member,
		List<EvaluatorSelectionResult.Attempt> attempts, List<EvaluatorSelectionResult.CacheUse> uses)
		throws IOException
	{
		return harnessSelection(lane, member.harness().name(), member.harness().tiers().xhigh(), TRIALS_IGNORE_WORDING,
			List.of(), lane.declared.assertion().statement(), attempts, 0, uses);
	}

	/**
	 * Evaluates every assertion tuning trial that remains with one tier of a harness, by itself, under the lane's text.
	 *
	 * @param lane   the harness's own copy of the state
	 * @param member the harness
	 * @param tier   the tier
	 * @return the trials on which the tier disagrees, with its verdicts alone
	 * @throws IOException          if a session does not complete or its verdict is invalid
	 * @throws InterruptedException if the operation is interrupted
	 */
	private List<TuningRecord> evaluateTuningTrials(State lane, Member member, AssertionEvaluatorTierResolution tier)
		throws IOException, InterruptedException
	{
		EvaluatedAssertion current = lane.current();
		List<TuningRecord> remaining = new ArrayList<>();
		List<List<AssertionVerdict>> verdicts = verdicts(lane, member, tier, current, lane.live);
		for (int i = 0; i < lane.live.size(); ++i)
		{
			TuningRecord own = new TuningRecord(lane.live.get(i), Map.of(member.harness().name(), verdicts.get(i)));
			if (own.disagrees())
				remaining.add(own);
		}
		return remaining;
	}

	/**
	 * Validates a tier that agrees with every assertion tuning trial: runs up to {@value #MAXIMUM_ATTEMPTS} attempts,
	 * and between them joins the mismatched trials of assertion certification to the assertion tuning trials and rewrites
	 * the text against them.
	 *
	 * @param lane      the harness's own copy of the state, which this call changes
	 * @param member    the harness
	 * @param members   every requested harness
	 * @param tier      the tier
	 * @param directory the contract author's directory
	 * @param attempts  receives each attempt
	 * @return the assertion tuning trials on which the tier disagrees when the text could not be tuned to the joined
	 *   trials, otherwise an empty list
	 * @throws IOException          if a session does not complete or its output is invalid
	 * @throws InterruptedException if the operation is interrupted
	 */
	private List<TuningRecord> validate(State lane, Member member, List<Member> members,
		AssertionEvaluatorTierResolution tier, Path directory, List<EvaluatorSelectionResult.Attempt> attempts)
		throws IOException, InterruptedException
	{
		for (int number = 1; number <= MAXIMUM_ATTEMPTS; ++number)
		{
			EvaluatorSelectionResult.Attempt attempt = attempt(lane, member, members, tier, directory);
			attempts.add(attempt);
			CacheEntry attempted = lane.entries.get(State.key(member.harness().name(), tier));
			if (attempted.check() == WordingSensitivityCheckResult.FAILED || attempt.passed())
				return List.of();
			for (EvaluatorSelectionResult.Mismatch mismatch : attempt.mismatches())
			{
				if (!mismatch.faulty())
					lane.live.add(mismatch.trial());
			}
			// The mismatched trials joined the assertion tuning trials, which the entries stay valid for
			lane.keep();
			if (number == MAXIMUM_ATTEMPTS)
				break;
			List<TuningRecord> remaining = disagreeing(tune(lane, member, tier, directory, true).records());
			lane.store(member, tier, remaining.isEmpty(), clock.instant());
			if (!remaining.isEmpty())
			{
				lane.keep();
				return remaining;
			}
			// A rewritten text is checked again, because the altered texts are altered versions of the text before it
			remaining = checkEntry(lane, member, tier, directory);
			lane.keep();
			if (!remaining.isEmpty())
				return remaining;
			WordingSensitivityCheckResult rechecked = lane.entries.get(State.key(member.harness().name(), tier)).check();
			if (rechecked == WordingSensitivityCheckResult.FAILED)
			{
				attempts.add(new EvaluatorSelectionResult.Attempt(tier, List.of(), List.of(), rechecked, null));
				return List.of();
			}
		}
		return List.of();
	}

	/**
	 * Runs one validation attempt: a separate session of the contract author writes the assertion certification
	 * trials from the frozen text, the tier evaluates each once, and each mismatch is cross-checked.
	 *
	 * @param lane      the harness's own copy of the state, which this call changes
	 * @param member    the harness
	 * @param members   every requested harness
	 * @param tier      the tier
	 * @param directory the contract author's directory
	 * @return the attempt
	 * @throws IOException          if a session does not complete or its output is invalid
	 * @throws InterruptedException if the operation is interrupted
	 */
	private EvaluatorSelectionResult.Attempt attempt(State lane, Member member, List<Member> members,
		AssertionEvaluatorTierResolution tier, Path directory) throws IOException, InterruptedException
	{
		EvaluatedAssertion frozen = lane.current();
		String key = State.key(member.harness().name(), tier);
		List<String> texts = lane.entries.get(key).alteredTexts();
		SelectionSessions.Series replacementSets = lane.replacementSets(key);
		AssertionCertificationSet set = assertionCertificationSet(lane, frozen, directory);
		Check altered = wordingSensitivityCheck(lane, member, texts, set.trials(), Check.NONE);
		List<EvaluatorTrial> evaluated = List.of();
		List<EvaluatorSelectionResult.Mismatch> mismatches = List.of();
		int faultyTrials = 0;
		while (true)
		{
			while (altered.result() == WordingSensitivityCheckResult.FAILED)
			{
				Optional<AssertionCertificationSet> replacement = replacementCertificationSet(lane, frozen, directory,
					altered.unmoved(), replacementSets);
				if (replacement.isEmpty())
					return withoutReplacementSet(lane, tier, key, texts, evaluated, mismatches);
				set = replacement.get();
				evaluated = List.of();
				mismatches = List.of();
				altered = wordingSensitivityCheck(lane, member, texts, set.trials(), Check.NONE);
			}
			evaluated = new ArrayList<>(set.trials().size());
			mismatches = new ArrayList<>();
			boolean capped = evaluateSet(lane, member, members, tier, frozen, set, directory, faultyTrials, evaluated,
				mismatches);
			if (capped)
			{
				return new EvaluatorSelectionResult.Attempt(tier, evaluated, mismatches, altered.result(),
					TOO_MANY_FAULTY_TRIALS);
			}
			if (mismatches.stream().noneMatch(EvaluatorSelectionResult.Mismatch::faulty))
				return new EvaluatorSelectionResult.Attempt(tier, evaluated, mismatches, altered.result(), null);
			faultyTrials += (int) mismatches.stream().filter(EvaluatorSelectionResult.Mismatch::faulty).count();

			// A faulty trial's replacement changed the set, so the check runs again on the set that the tier evaluated
			altered = wordingSensitivityCheck(lane, member, texts, evaluated, altered);
			if (altered.result() == WordingSensitivityCheckResult.PASSED)
				return new EvaluatorSelectionResult.Attempt(tier, evaluated, mismatches, altered.result(), null);
			// Replacing the failed set would drop a mismatch that was not faulty, and the next set could then certify the
			// tier despite it, so such a mismatch ends the attempt
			if (mismatches.stream().anyMatch(mismatch -> !mismatch.faulty()))
			{
				// A resumed command can reach this point after later replacement sets were recorded, and counting them would
				// end the entry's selection where the command that first got here went on. The point is named without the
				// trials' ids, which hold session numbers that a resumed command can assign otherwise
				String point = frozen.assertion().statement() + evaluated.stream().map(trial -> trial.withId("-")).toList();
				if (replacementSets.wasFull(point))
					return withoutReplacementSet(lane, tier, key, texts, evaluated, mismatches);
				return new EvaluatorSelectionResult.Attempt(tier, evaluated, mismatches, altered.result(), null);
			}
		}
	}

	/**
	 * Ends an attempt whose set failed the wording sensitivity check when its entry can get no other replacement set:
	 * the entry keeps the failed result.
	 *
	 * @param lane       the harness's own copy of the state, which this call changes
	 * @param tier       the tier
	 * @param key        the key of the tier's entry
	 * @param texts      the altered texts that the set was checked under
	 * @param evaluated  the trials of the set that the tier evaluated and that were not faulty
	 * @param mismatches the mismatches of the set
	 * @return the attempt
	 * @throws IOException if the cache cannot be kept
	 */
	private static EvaluatorSelectionResult.Attempt withoutReplacementSet(State lane,
		AssertionEvaluatorTierResolution tier, String key, List<String> texts, List<EvaluatorTrial> evaluated,
		List<EvaluatorSelectionResult.Mismatch> mismatches) throws IOException
	{
		lane.put(lane.entries.get(key).withWordingSensitivityCheck(texts,
			WordingSensitivityCheckResult.FAILED));
		lane.keep();
		return new EvaluatorSelectionResult.Attempt(tier, evaluated, mismatches, WordingSensitivityCheckResult.FAILED,
			null);
	}

	/**
	 * Has a tier evaluate each trial of a set of trials of assertion certification once, cross-checks each mismatch, and
	 * evaluates the replacement of each faulty trial after the trials that are already waiting. The faulty
	 * evaluator-trial that follows the {@value #MAXIMUM_FAULTY_TRIALS} faulty trials of the attempt is not replaced and
	 * counts as any other mismatch does, and so does each faulty evaluator-trial after it.
	 *
	 * @param lane       the harness's own copy of the state, which this call changes
	 * @param member     the harness
	 * @param members    every requested harness
	 * @param tier       the tier
	 * @param frozen     the assertion with its frozen text
	 * @param set        the set
	 * @param directory  the contract author's directory
	 * @param faultyTrials how many trials of the attempt were faulty before this set
	 * @param evaluated  receives each trial that the tier evaluated and that was not faulty
	 * @param mismatches receives each mismatch
	 * @return {@code true} if a faulty evaluator-trial followed the {@value #MAXIMUM_FAULTY_TRIALS} faulty trials of the
	 *   attempt, so that the attempt failed
	 * @throws IOException          if a session does not complete or its output is invalid
	 * @throws InterruptedException if the operation is interrupted
	 */
	private boolean evaluateSet(State lane, Member member, List<Member> members, AssertionEvaluatorTierResolution tier,
		EvaluatedAssertion frozen, AssertionCertificationSet set, Path directory, int faultyTrials,
		List<EvaluatorTrial> evaluated,
		List<EvaluatorSelectionResult.Mismatch> mismatches) throws IOException, InterruptedException
	{
		int faulty = faultyTrials;
		boolean capped = false;
		List<EvaluatorTrial> seen = set.seen();
		Map<String, AssertionVerdict> early = preflight(lane, member, tier, frozen, set.trials());
		// A faulty trial's replacement is evaluated after the trials that are already waiting
		Deque<EvaluatorTrial> waiting = new ArrayDeque<>(set.trials());
		while (!waiting.isEmpty())
		{
			EvaluatorTrial trial = waiting.removeFirst();
			AssertionVerdict given;
			if (early.containsKey(trial.id()))
				given = early.get(trial.id());
			else
				given = evaluate(lane, member, tier, frozen, trial);
			if (given.verdict() == trial.expectedVerdict())
			{
				evaluated.add(trial);
				continue;
			}
			List<AssertionVerdict> check = crossCheck(lane, members, frozen, trial);
			boolean sidesWithTier = check.stream().allMatch(verdict -> verdict.verdict() == given.verdict());
			EvaluatorTrial replacement = null;
			if (sidesWithTier && faulty < MAXIMUM_FAULTY_TRIALS)
			{
				++faulty;
				List<EvaluatorTrial> others = new ArrayList<>(evaluated);
				others.addAll(waiting);
				replacement = replacement(lane, frozen, trial, others, seen, directory);
				waiting.addLast(replacement);
			}
			else
			{
				if (sidesWithTier)
					capped = true;
				evaluated.add(trial);
			}
			mismatches.add(new EvaluatorSelectionResult.Mismatch(trial, given, check, replacement != null, replacement));
		}
		return capped;
	}

	/**
	 * Returns the trials in the order in which their evaluator sessions start: the first trial of each class, in the
	 * order in which the classes first appear, and then every other trial in its own order. A failure that every trial
	 * of a class shares, such as a verdict that the next stage cannot read, then surfaces after the sessions of one trial
	 * of each class and not after the sessions of every trial that comes before that class. The order decides only when
	 * a session starts: the sessions are the same, and so is the place of each among the recorded sessions of the same
	 * request.
	 *
	 * @param trials the trials
	 * @return the same trials, in the order in which their sessions start
	 */
	private static List<EvaluatorTrial> preflightOrder(List<EvaluatorTrial> trials)
	{
		Set<String> classes = new HashSet<>();
		List<EvaluatorTrial> ordered = new ArrayList<>(trials.size());
		List<EvaluatorTrial> rest = new ArrayList<>(trials.size());
		for (EvaluatorTrial trial : trials)
		{
			if (classes.add(trial.trialClass()))
				ordered.add(trial);
			else
				rest.add(trial);
		}
		ordered.addAll(rest);
		return ordered;
	}

	/**
	 * Has a tier evaluate the first trial of each class of a set of trials of assertion certification before the set is
	 * evaluated one trial at a time, and returns the verdicts. The set's evaluation uses these verdicts in place of
	 * evaluating the same trials again, so no session is added and the set's mismatches, cross checks and replacement
	 * sessions come in the order of the set.
	 *
	 * @param lane   the harness's own copy of the state
	 * @param member the harness
	 * @param tier   the tier
	 * @param frozen the assertion with its frozen text
	 * @param trials the set's trials, in order
	 * @return the verdict of each trial that was evaluated, by trial id
	 * @throws IOException          if a session does not complete or its verdict is invalid, or a trial cannot be staged
	 * @throws InterruptedException if the operation is interrupted
	 */
	private Map<String, AssertionVerdict> preflight(State lane, Member member, AssertionEvaluatorTierResolution tier,
		EvaluatedAssertion frozen, List<EvaluatorTrial> trials) throws IOException, InterruptedException
	{
		int classes = (int) trials.stream().map(EvaluatorTrial::trialClass).distinct().count();
		List<EvaluatorTrial> first = preflightOrder(trials).subList(0, classes);
		List<ParallelWindow.Work<AssertionVerdict>> work = new ArrayList<>(first.size());
		for (EvaluatorTrial trial : first)
			work.add(() -> evaluation(lane, member, tier, frozen, trial));
		List<AssertionVerdict> decided = window.runAll(work);
		lane.requireFewRefusals();
		Map<String, AssertionVerdict> verdicts = new HashMap<>();
		for (int i = 0; i < first.size(); ++i)
			verdicts.put(first.get(i).id(), decided.get(i));
		return verdicts;
	}

	/**
	 * A set of trials of assertion certification that a session of the contract author wrote.
	 *
	 * @param trials the 59 trials of the set, with a replacement in place of each trial that repeated another
	 * @param seen   every trial of the set, which a replacement for a faulty trial must not repeat
	 */
	private record AssertionCertificationSet(List<EvaluatorTrial> trials, List<EvaluatorTrial> seen)
	{
	}

	/**
	 * Has a fresh session of the contract author write a set of trials of assertion certification from the frozen text.
	 *
	 * @param lane      the harness's own copy of the state, which this call changes
	 * @param frozen    the assertion with its frozen text
	 * @param directory the contract author's directory
	 * @return the set
	 * @throws IOException          if a session does not complete or its output is invalid
	 * @throws InterruptedException if the operation is interrupted
	 */
	private AssertionCertificationSet assertionCertificationSet(State lane, EvaluatedAssertion frozen, Path directory)
		throws IOException, InterruptedException
	{
		SessionRequest request = evaluatorTrials.request(directory, authoring, EvaluatorTrialsJob.ASSERTION_CERTIFICATION,
			frozen, lane.test, lane.cases);
		SessionResult.Completed completed = authorSession(request.withHeldOutResults(),
			"The evaluator trials session of assertion certification");
		return certificationSet(lane, frozen, directory, completed);
	}

	/**
	 * Has a fresh session of the contract author write a set of trials of assertion certification in place of one that
	 * failed the wording sensitivity check, if the entry can get another replacement set.
	 *
	 * @param lane            the harness's own copy of the state, which this call changes
	 * @param frozen          the assertion with its frozen text
	 * @param directory       the contract author's directory
	 * @param unmoved         the altered texts that drew no differing verdict on the failed set
	 * @param replacementSets the replacement sets of the entry
	 * @return the set, or empty if the entry can get no other replacement set
	 * @throws IOException          if a session does not complete or its output is invalid
	 * @throws InterruptedException if the operation is interrupted
	 */
	private Optional<AssertionCertificationSet> replacementCertificationSet(State lane, EvaluatedAssertion frozen,
		Path directory, List<String> unmoved, SelectionSessions.Series replacementSets)
		throws IOException, InterruptedException
	{
		SessionRequest request = evaluatorTrials.requestReplacementSet(directory, authoring,
			EvaluatorTrialsJob.ASSERTION_CERTIFICATION, frozen, lane.test, lane.cases, unmoved);
		Optional<SessionResult.Completed> completed = replacementSession(replacementSets, request.withHeldOutResults(),
			"The evaluator trials session of assertion certification");
		if (completed.isEmpty())
			return Optional.empty();
		return Optional.of(certificationSet(lane, frozen, directory, completed.get()));
	}

	/**
	 * Returns the set of trials of assertion certification that a session of the contract author wrote, with a
	 * replacement in place of each trial that repeats another.
	 *
	 * @param lane      the harness's own copy of the state, which this call changes
	 * @param frozen    the assertion with its frozen text
	 * @param directory the contract author's directory
	 * @param completed the session
	 * @return the set
	 * @throws IOException          if a session does not complete or its output is invalid
	 * @throws InterruptedException if the operation is interrupted
	 */
	private AssertionCertificationSet certificationSet(State lane, EvaluatedAssertion frozen, Path directory,
		SessionResult.Completed completed) throws IOException, InterruptedException
	{
		int session = lane.authorSessions.incrementAndGet();
		EvaluatorTrialsProtocol.Written written = evaluatorTrials.readRepeating(completed,
			EvaluatorTrialsJob.ASSERTION_CERTIFICATION,
			frozen, lane.cases, List.of());
		List<EvaluatorTrial> trials = new ArrayList<>(EvaluatorTrialsJob.ASSERTION_CERTIFICATION.minimum());
		List<EvaluatorTrial> seen = new ArrayList<>();
		for (EvaluatorTrial trial : written.trials())
		{
			EvaluatorTrial named = named(trial, session);
			requireTurns(lane.test, named);
			trials.add(named);
			seen.add(named);
		}
		stageAll(lane, trials);
		List<EvaluatorTrial> repeats = written.repeats().stream().map(repeat -> named(repeat, session)).toList();
		seen.addAll(repeats);
		for (int i = 0; i < repeats.size(); ++i)
		{
			// The set as it stands: the trials so far, and the repeats that are not replaced yet
			List<EvaluatorTrial> others = new ArrayList<>(trials);
			others.addAll(repeats.subList(i + 1, repeats.size()));
			trials.add(replacement(lane, frozen, repeats.get(i), others, seen, directory));
		}
		return new AssertionCertificationSet(trials, seen);
	}

	/**
	 * Runs the wording sensitivity check on the assertion tuning trials for an entry whose check has not run, and stores
	 * the altered texts and the result in the entry. A contract author session writes the altered texts unless the entry
	 * holds them.
	 * <p>
	 * A set that fails the check is not used: a fresh session writes a replacement set, which replaces the shared
	 * assertion tuning trials, the tier is tuned to it again, and the check runs on it. The entry gets at most
	 * {@value #MAXIMUM_REPLACEMENT_SETS} replacement sets in all, and keeps the result of the last check.
	 *
	 * @param lane      the harness's own copy of the state, which this call changes
	 * @param member    the harness
	 * @param tier      the tier whose entry is checked
	 * @param directory the contract author's directory
	 * @return the assertion tuning trials on which the tier disagrees under the text after the last replacement set was
	 *   tuned to, or an empty list if the tier agrees with every trial of the set that remains
	 * @throws IOException          if a session does not complete or its output is invalid
	 * @throws InterruptedException if the operation is interrupted
	 */
	private List<TuningRecord> checkEntry(State lane, Member member, AssertionEvaluatorTierResolution tier,
		Path directory) throws IOException, InterruptedException
	{
		String name = member.harness().name();
		String key = State.key(name, tier);
		CacheEntry entry = lane.entries.get(key);
		if (entry.check() != WordingSensitivityCheckResult.NOT_RUN)
			return List.of();
		List<String> texts = entry.alteredTexts();
		if (texts.isEmpty())
			texts = writeAlteredTexts(lane, directory);
		Check check = wordingSensitivityCheck(lane, member, texts, lane.live, Check.NONE);
		lane.put(entry.withWordingSensitivityCheck(texts, check.result()));
		SelectionSessions.Series replacementSets = lane.replacementSets(key);
		while (check.result() == WordingSensitivityCheckResult.FAILED)
		{
			String tuned = lane.text;
			if (!replaceTuningTrials(lane, directory, check.unmoved(), replacementSets))
				break;
			Tuned retuned = tune(lane, member, tier, directory, false);
			lane.firstRound = retuned.firstRound();
			List<TuningRecord> remaining = disagreeing(retuned.records());
			lane.store(member, tier, remaining.isEmpty(), clock.instant());
			if (!remaining.isEmpty())
				return remaining;
			if (!lane.text.equals(tuned))
				texts = writeAlteredTexts(lane, directory);
			check = wordingSensitivityCheck(lane, member, texts, lane.live, Check.NONE);
			lane.put(lane.entries.get(key).withWordingSensitivityCheck(texts, check.result()));
		}
		return List.of();
	}

	/**
	 * Has a fresh session of the contract author write a set of assertion tuning trials in place of a set that failed
	 * the wording sensitivity check, and makes it the shared assertion tuning trials, if the entry can get another
	 * replacement set. The verdicts that the lane cached for the discarded set are dropped.
	 *
	 * @param lane            the harness's own copy of the state, which this call changes
	 * @param directory       the contract author's directory
	 * @param unmoved         the altered texts that drew no differing verdict on the discarded set
	 * @param replacementSets the replacement sets of the entry
	 * @return {@code false} if the entry can get no other replacement set, and the trials are as they were
	 * @throws IOException          if the session does not complete or its output is invalid
	 * @throws InterruptedException if the operation is interrupted
	 */
	private boolean replaceTuningTrials(State lane, Path directory, List<String> unmoved,
		SelectionSessions.Series replacementSets) throws IOException, InterruptedException
	{
		SessionRequest request = evaluatorTrials.requestReplacementSet(directory, authoring, EvaluatorTrialsJob.TUNING,
			lane.declared, lane.test, lane.cases, unmoved);
		Optional<SessionResult.Completed> completed = replacementSession(replacementSets, request,
			"The evaluator trials session");
		if (completed.isEmpty())
			return false;
		int session = lane.authorSessions.incrementAndGet();
		List<EvaluatorTrial> trials = evaluatorTrials.read(completed.get(), EvaluatorTrialsJob.TUNING, lane.declared,
			lane.cases);
		List<EvaluatorTrial> named = new ArrayList<>(trials.size());
		for (EvaluatorTrial trial : trials)
		{
			EvaluatorTrial renamed = trial.withId("r" + session + "-" + trial.id());
			requireTurns(lane.test, renamed);
			named.add(renamed);
		}
		stageAll(lane, named);
		lane.removed.addAll(lane.live);
		lane.live.clear();
		lane.live.addAll(named);
		lane.cached.clear();
		// The replacement set is the assertion tuning trials from here on, and no entry was tuned on it
		lane.keep();
		return true;
	}

	/**
	 * Has the contract author write one altered text for each condition of the lane's current text, from the text with
	 * its requirement and evidence scope alone.
	 *
	 * @param lane      the harness's own copy of the state
	 * @param directory the contract author's directory
	 * @return the altered texts
	 * @throws IOException          if the session does not complete or its output is invalid
	 * @throws InterruptedException if the operation is interrupted
	 */
	private List<String> writeAlteredTexts(State lane, Path directory) throws IOException, InterruptedException
	{
		SessionRequest request = altering.request(directory, authoring, lane.current());
		SessionResult.Completed completed = authorSession(request, "The altered texts session");
		return altering.read(completed, lane.text).stream().map(AlteredText::text).toList();
	}

	/**
	 * What the wording sensitivity check decided for a set of evaluator trials.
	 *
	 * @param result    {@code PASSED} or {@code FAILED}
	 * @param unmoved   the altered texts that drew no verdict that differs from an expected verdict, in order
	 * @param differing the identifiers of the trials on which each altered text drew a verdict that differs from the
	 *                  expected verdict, by altered text
	 * @param read      the identifiers of the trials that the check read
	 */
	private record Check(WordingSensitivityCheckResult result, List<String> unmoved, Map<String, Set<String>> differing,
		Set<String> read)
	{
		/**
		 * The check that read no trial.
		 */
		private static final Check NONE = new Check(WordingSensitivityCheckResult.PASSED, List.of(), Map.of(), Set.of());
	}

	/**
	 * Runs the wording sensitivity check: the harness's cheapest tier evaluates each trial once under each altered text.
	 * The check passes if every altered text draws at least one verdict that differs from an expected verdict. A trial
	 * that an earlier check of the same altered texts read is not evaluated again. Under each altered text the sessions
	 * start in the order of {@link #preflightOrder}.
	 *
	 * @param lane    the harness's own copy of the state, which this call changes
	 * @param member  the harness
	 * @param texts   the altered texts
	 * @param trials  the evaluator trials, each with its expected verdict
	 * @param earlier the earlier check of the same altered texts, which {@code Check.NONE} stands for when there is none
	 * @return what the check decided
	 * @throws IOException          if a session does not complete or its verdict is invalid
	 * @throws InterruptedException if the operation is interrupted
	 */
	private Check wordingSensitivityCheck(State lane, Member member, List<String> texts, List<EvaluatorTrial> trials,
		Check earlier)
		throws IOException, InterruptedException
	{
		AssertionEvaluatorTierResolution cheapest = member.ladder().getFirst();
		List<String> unmoved = new ArrayList<>();
		Map<String, Set<String>> differing = new HashMap<>();
		Set<String> read = new HashSet<>();
		for (EvaluatorTrial trial : trials)
			read.add(trial.id());
		List<EvaluatorTrial> ordered = preflightOrder(trials);
		List<ParallelWindow.Work<AssertionVerdict>> work = new ArrayList<>();
		for (String text : texts)
		{
			EvaluatedAssertion altered = lane.current(text);
			for (EvaluatorTrial trial : ordered)
			{
				if (!earlier.read().contains(trial.id()))
					work.add(() -> evaluation(lane, member, cheapest, altered, trial));
			}
		}
		List<AssertionVerdict> decided = window.runAll(work);
		lane.requireFewRefusals();
		int next = 0;
		for (String text : texts)
		{
			Set<String> moved = new HashSet<>();
			for (EvaluatorTrial trial : ordered)
			{
				boolean differs;
				if (earlier.read().contains(trial.id()))
					differs = earlier.differing().getOrDefault(text, Set.of()).contains(trial.id());
				else
				{
					differs = decided.get(next).verdict() != trial.expectedVerdict();
					++next;
				}
				if (differs)
					moved.add(trial.id());
			}
			differing.put(text, moved);
			if (moved.isEmpty())
				unmoved.add(text);
		}
		WordingSensitivityCheckResult result = WordingSensitivityCheckResult.PASSED;
		if (!unmoved.isEmpty())
			result = WordingSensitivityCheckResult.FAILED;
		return new Check(result, unmoved, differing, read);
	}

	/**
	 * Returns the trial of a session of the contract author under an id that no trial of another session has.
	 *
	 * @param trial   the trial
	 * @param session the number of the session among the sessions that wrote trials of assertion certification for the
	 *                harness
	 * @return the trial
	 */
	private static EvaluatorTrial named(EvaluatorTrial trial, int session)
	{
		return trial.withId("c" + session + "-" + trial.id());
	}

	/**
	 * Has a session that sees no verdict write the one trial that takes the place of a faulty or repeated assertion
	 * assertion certification trial, in the same class and of the same kind. If no other trial of the set in that class
	 * expects the replaced trial's verdict, the replacement must expect it, so that the class keeps a trial of each
	 * expected verdict.
	 *
	 * @param lane      the harness's own copy of the state, which this call changes
	 * @param frozen    the assertion with its frozen text
	 * @param replaced  the faulty or repeated trial
	 * @param others    the other trials of the set
	 * @param seen      every trial of the attempt, which the replacement must not repeat, and which this call extends
	 * @param directory the contract author's directory
	 * @return the replacement
	 * @throws IOException          if a session does not complete, its output is invalid, or it repeats a trial of the
	 *                              attempt in each of {@value #MAXIMUM_REPLACEMENT_SESSIONS} sessions
	 * @throws InterruptedException if the operation is interrupted
	 */
	private EvaluatorTrial replacement(State lane, EvaluatedAssertion frozen, EvaluatorTrial replaced,
		List<EvaluatorTrial> others, List<EvaluatorTrial> seen, Path directory) throws IOException, InterruptedException
	{
		// A clear kind fixes the expected verdict, so only a near_boundary replacement needs to be told it
		Optional<Verdict> required = Optional.empty();
		if (replaced.kind() == EvaluatorTrial.Kind.NEAR_BOUNDARY && others.stream().noneMatch(other ->
			other.trialClass().equals(replaced.trialClass()) && other.expectedVerdict() == replaced.expectedVerdict()))
		{
			required = Optional.of(replaced.expectedVerdict());
		}
		for (int i = 0; i < MAXIMUM_REPLACEMENT_SESSIONS; ++i)
		{
			SessionRequest request = evaluatorTrials.requestReplacement(directory, authoring, frozen, lane.test, lane.cases,
				replaced.trialClass(), replaced.kind(), required);
			int session = lane.authorSessions.incrementAndGet();
			SessionResult.Completed completed = authorSession(request.withHeldOutResults(), "The replacement session");
			EvaluatorTrialsProtocol.Written written = evaluatorTrials.readRepeating(completed, EvaluatorTrialsJob.REPLACEMENT,
				frozen, lane.cases, seen);
			if (written.trials().isEmpty())
			{
				seen.add(named(written.repeats().getFirst(), session));
				continue;
			}
			EvaluatorTrial replacement = named(written.trials().getFirst(), session);
			if (!replacement.trialClass().equals(replaced.trialClass()) || replacement.kind() != replaced.kind())
			{
				throw new IOException("The replacement '" + replacement.id() + "' has the class '" +
					replacement.trialClass() + "' and the kind " + EnumNames.lowerCase(replacement.kind()) + ", but " +
					"it must have the class '" + replaced.trialClass() + "' and the kind " +
					EnumNames.lowerCase(replaced.kind()));
			}
			EvaluatorTrialsProtocol.requireVerdict(replacement, required);
			requireTurns(lane.test, replacement);
			stageAll(lane, List.of(replacement));
			seen.add(replacement);
			return replacement;
		}
		throw new IOException("The replacement sessions for the evaluator trial '" + replaced.id() + "' repeated a " +
			"evaluator trial of the attempt " + MAXIMUM_REPLACEMENT_SESSIONS + " times");
	}

	/**
	 * Has two xhigh-tier evaluators evaluate a trial that a tier's verdict differs from, to decide whether the author's
	 * expected verdict was wrong. The evaluators are those of the first two requested harnesses, or two sessions of the
	 * evaluator of the only requested harness.
	 *
	 * @param lane    the harness's own copy of the state, which this call changes
	 * @param members every requested harness
	 * @param frozen  the assertion with its frozen text
	 * @param trial   the trial
	 * @return the two verdicts
	 * @throws IOException          if a session does not complete or its verdict is invalid
	 * @throws InterruptedException if the operation is interrupted
	 */
	private List<AssertionVerdict> crossCheck(State lane, List<Member> members, EvaluatedAssertion frozen,
		EvaluatorTrial trial) throws IOException, InterruptedException
	{
		Member second = members.getFirst();
		if (members.size() > 1)
			second = members.get(1);
		else
			lane.weakerCheck = true;
		List<AssertionVerdict> verdicts = new ArrayList<>(2);
		for (Member checker : List.of(members.getFirst(), second))
			verdicts.add(evaluate(lane, checker, checker.harness().tiers().xhigh(), frozen, trial));
		return verdicts;
	}

	/**
	 * Returns the two verdicts that a tier of a harness gives each assertion tuning trial under the current text. A
	 * trial that the lane's cache holds verdicts for is not evaluated again; each other trial is evaluated twice, and the
	 * evaluations of every such trial run side by side. The sessions start in the order of {@link #preflightOrder}, and
	 * the verdicts are returned in the order of {@code trials}.
	 *
	 * @param state      the state that the harness reads
	 * @param member     the harness
	 * @param resolution the tier's agent, model and effort
	 * @param current    the assertion with its current text
	 * @param trials     the trials
	 * @return the two verdicts of each trial, in the order of {@code trials}
	 * @throws IOException          if a session does not complete or its verdict is invalid
	 * @throws InterruptedException if the operation is interrupted
	 */
	private List<List<AssertionVerdict>> verdicts(State state, Member member, AssertionEvaluatorTierResolution resolution,
		EvaluatedAssertion current, List<EvaluatorTrial> trials) throws IOException, InterruptedException
	{
		Map<String, List<AssertionVerdict>> cache = state.cache(member, resolution);
		List<EvaluatorTrial> absent = new ArrayList<>();
		Set<String> ids = new HashSet<>();
		for (EvaluatorTrial trial : trials)
		{
			if (!cache.containsKey(trial.id()) && ids.add(trial.id()))
				absent.add(trial);
		}
		List<EvaluatorTrial> missing = preflightOrder(absent);
		List<ParallelWindow.Work<AssertionVerdict>> work = new ArrayList<>(missing.size() * SESSIONS_PER_TRIAL);
		for (EvaluatorTrial trial : missing)
		{
			for (int i = 0; i < SESSIONS_PER_TRIAL; ++i)
				work.add(() -> evaluation(state, member, resolution, current, trial));
		}
		List<AssertionVerdict> decided = window.runAll(work);
		state.requireFewRefusals();
		for (int i = 0; i < missing.size(); ++i)
		{
			int first = i * SESSIONS_PER_TRIAL;
			cache.put(missing.get(i).id(), new ArrayList<>(decided.subList(first, first + SESSIONS_PER_TRIAL)));
		}
		List<List<AssertionVerdict>> given = new ArrayList<>(trials.size());
		for (EvaluatorTrial trial : trials)
			given.add(cache.get(trial.id()));
		return given;
	}

	/**
	 * Evaluates a trial once, in a fresh session of a tier of a harness, without its expected verdict.
	 *
	 * @param state      the state that holds the trial's record
	 * @param member     the harness
	 * @param resolution the tier's agent, model and effort
	 * @param current    the assertion with the text to evaluate
	 * @param trial      the trial
	 * @return the verdict
	 * @throws IOException          if the session does not complete or its verdict is invalid
	 * @throws InterruptedException if the operation is interrupted
	 */
	private AssertionVerdict evaluate(State state, Member member, AssertionEvaluatorTierResolution resolution,
		EvaluatedAssertion current, EvaluatorTrial trial) throws IOException, InterruptedException
	{
		AssertionVerdict verdict = window.run(evaluation(state, member, resolution, current, trial));
		state.requireFewRefusals();
		return verdict;
	}

	/**
	 * Prepares the evaluation of a trial in a fresh session of a tier of a harness, without its expected verdict. The
	 * preparation stages the trial, builds the request, decides the session's place among the sessions of the same
	 * request and counts the session among the first answers that the harness gave for the text, so the caller prepares
	 * evaluations in the order that it wants them recorded. The prepared work reads nothing from {@code state} but the
	 * count of refused answers, which it updates under that count's own lock.
	 * <p>
	 * When CAT refuses the session's answer, the work asks once more in a session that takes no place among the
	 * sessions of the same request, and uses the second answer when CAT accepts it.
	 *
	 * @param state      the state that holds the trial's record
	 * @param member     the harness
	 * @param resolution the tier's agent, model and effort
	 * @param current    the assertion with the text to evaluate
	 * @param trial      the trial
	 * @return the evaluation that remains to run. It throws {@link RefusedVerdictsException} when CAT refuses the
	 *   answer that it asked for once more, and {@link RefusedSessionException} when a session was refused.
	 * @throws IOException if the trial cannot be staged or the request cannot be built
	 */
	private ParallelWindow.Prepared<AssertionVerdict> evaluation(State state, Member member,
		AssertionEvaluatorTierResolution resolution, EvaluatedAssertion current, EvaluatorTrial trial) throws IOException
	{
		Asking asking = asking(state, member, resolution, current, trial);
		Tally tally = state.tally(member.harness().name(), current.assertion().statement());
		int sequence = tally.ask();
		return () ->
		{
			Answer first = answer(asking, asking.reserved(), sequence);
			if (first.refusal() == null)
				return first.verdict();
			tally.refuse(first.refusal());
			Answer second = answer(asking, asking.reserved().again(), sequence);
			if (second.refusal() == null)
				return second.verdict();
			throw tally.secondRefusal(first.refusal(), second.refusal());
		};
	}

	/**
	 * An assertion evaluator session whose place among the sessions of the same request is decided.
	 *
	 * @param member     the harness
	 * @param resolution the tier's agent, model and effort
	 * @param evaluated  the assertion with the text that the session evaluates
	 * @param trial      the trial that the session evaluates
	 * @param request    the session's request
	 * @param reserved   the session
	 */
	private record Asking(Member member, AssertionEvaluatorTierResolution resolution, EvaluatedAssertion evaluated,
		EvaluatorTrial trial, SessionRequest request, SelectionSessions.Reserved reserved)
	{
	}

	/**
	 * Stages a trial, builds the request of an assertion evaluator session that evaluates it, and decides the session's
	 * place among the sessions of the same request.
	 *
	 * @param state      the state that holds the trial's record
	 * @param member     the harness
	 * @param resolution the tier's agent, model and effort
	 * @param current    the assertion with the text to evaluate
	 * @param trial      the trial
	 * @return the session, which has not run
	 * @throws IOException if the trial cannot be staged or the request cannot be built
	 */
	private static Asking asking(State state, Member member, AssertionEvaluatorTierResolution resolution,
		EvaluatedAssertion current, EvaluatorTrial trial) throws IOException
	{
		AssertionEvaluatorProfile profile = member.harness().evaluator().withResolution(resolution);
		RecordedTrial recorded = state.recorded(member.harness().name(), trial);
		TestCase testCase = state.cases.get(trial.testCase() - 1);
		DrawnTestCase drawn = new DrawnTestCase(state.test.id(), state.test.id(), testCase,
			state.test.expandTurns(testCase), state.test.expectedBehaviour(), "evaluator-trial", DrawStream.Kind.DEVELOPMENT,
			0, true);
		SessionRequest request = member.evidence().request(profile, drawn, recorded, current, state.scratch);
		SelectionSessions.Reserved reserved = member.harness().sessions().reserve(request);
		return new Asking(member, resolution, current, trial, request, reserved);
	}

	/**
	 * What one assertion evaluator session answered: a verdict that CAT accepts, or CAT's refusal of the answer.
	 *
	 * @param verdict the verdict, or {@code null} if CAT refused the answer
	 * @param refusal the refusal, or {@code null} if CAT accepted the answer
	 */
	private record Answer(AssertionVerdict verdict, Refusal refusal)
	{
	}

	/**
	 * An answer of an assertion evaluator that CAT refused.
	 *
	 * @param sequence the place of the session among the first answers that the harness gave for the text, from one
	 * @param asking   the session
	 * @param answer   the session's result
	 * @param reason   why CAT refused the answer
	 * @param refusal  the refusal, without the record that holds the answer
	 * @param record   the file that records the session, or empty if it is not recorded
	 * @param message  the refusal with the record that holds the answer
	 */
	private record Refusal(int sequence, Asking asking, SessionResult.Completed answer, RefusalReason reason,
		String refusal, Optional<Path> record, String message)
	{
	}

	/**
	 * Runs an assertion evaluator session and reads its verdict.
	 *
	 * @param asking   the session's request
	 * @param session  the session to run: the reserved one, or the one that asks it again
	 * @param sequence the place of the session among the first answers that the harness gave for the text
	 * @return the verdict, or CAT's refusal of the answer
	 * @throws RefusedSessionException if the provider or the request server refused or ended the session
	 * @throws IOException             if CAT interrupted the session
	 * @throws InterruptedException    if the operation is interrupted
	 */
	private Answer answer(Asking asking, SelectionSessions.Reserved session, int sequence)
		throws IOException, InterruptedException
	{
		Member member = asking.member();
		EvaluatedAssertion current = asking.evaluated();
		EvaluatorTrial trial = asking.trial();
		SessionResult.Completed completed = completed(session.run(),
			"The assertion evaluator session of the harness '" + member.harness().name() + "' for the evaluator trial '" +
			trial.id() + "'");
		Optional<List<AssertionVerdict>> decided = member.harness().protocol().verdicts(completed, List.of(current));
		if (decided.isPresent() && decided.get().size() == 1)
			return new Answer(decided.get().getFirst(), null);
		// A refusal that the reasons do not name is one of the protocol's own checks of the answer's form
		RefusalReason reason = RefusalReason.of(json, completed, current).orElse(RefusalReason.SCHEMA);
		String refusal = "the verdict of the harness '" + member.harness().name() + "' for the evaluator trial '" +
			trial.id() + "' does not decide the assertion '" + current.assertion().id() + "' exactly once (reason: " +
			EnumNames.lowerCase(reason) + "): " + defect(completed, current.assertion().id());
		Optional<Path> record = session.record();
		String message;
		if (record.isEmpty())
			message = Character.toUpperCase(refusal.charAt(0)) + refusal.substring(1) + ".";
		else
		{
			// The record's name comes first, so that a summary that shortens the message still names it
			Path file = record.get();
			message = file.getFileName() + ": " + refusal + ". A later run reads this verdict again from " + file +
				" only when its whole request is identical (the same assertion, rubric, prompt, evidence and model), and " +
				"asks again when any of them changed or when that file is deleted.";
		}
		return new Answer(null, new Refusal(sequence, asking, completed, reason, refusal, record, message));
	}

	/**
	 * Signals that refused answers of assertion evaluators are to be analysed. It does not stop the window that the
	 * selection shares, because the analysis may repair the text and let the selection go on.
	 */
	private static final class RefusedVerdictsException extends IOException
	{
		private static final long serialVersionUID = 1L;
		private final String trigger;
		private final transient List<Refusal> refusals;
		private final int asked;
		private final int refused;

		/**
		 * Creates the signal.
		 *
		 * @param trigger  {@code second_refusal}, {@code refusal_rate} or {@code pre_check}
		 * @param refusals the refused answers to analyse, in the order of their sessions
		 * @param asked    the number of first answers that the harness gave for the text, or of the sessions that
		 *                 checked a repaired text
		 * @param refused  the number of them that CAT refused
		 */
		RefusedVerdictsException(String trigger, List<Refusal> refusals, int asked, int refused)
		{
			super(refusals.getLast().message());
			this.trigger = trigger;
			this.refusals = List.copyOf(refusals);
			this.asked = asked;
			this.refused = refused;
		}
	}

	/**
	 * Counts the first answers that one harness gave for one text, and the refused ones among them. A first answer is
	 * the answer of a session that a caller prepared; the answer that CAT asks for once more is not counted.
	 * <p>
	 * <b>Thread Safety:</b> This class is thread-safe.
	 */
	private static final class Tally
	{
		private final Object lock = new Object();
		private final List<Refusal> refusals = new ArrayList<>();
		private int asked;
		private int refused;
		private boolean analyzed;

		/**
		 * Counts one more first answer.
		 *
		 * @return the answer's place among the first answers, from one
		 */
		int ask()
		{
			synchronized (lock)
			{
				asked += 1;
				return asked;
			}
		}

		/**
		 * Counts a refused first answer.
		 *
		 * @param refusal the refusal
		 */
		void refuse(Refusal refusal)
		{
			synchronized (lock)
			{
				refused += 1;
				refusals.add(refusal);
			}
		}

		/**
		 * Returns the signal that a first answer and the answer that CAT asked for once more were both refused.
		 *
		 * @param first  the refusal of the first answer
		 * @param second the refusal of the second answer
		 * @return the signal
		 */
		RefusedVerdictsException secondRefusal(Refusal first, Refusal second)
		{
			synchronized (lock)
			{
				return new RefusedVerdictsException(SECOND_REFUSAL, List.of(first, second), asked, refused);
			}
		}

		/**
		 * Returns the signal that the refused first answers are frequent, once: at least
		 * {@value EvaluatorSelection#RATE_MINIMUM} of them, and at least {@value EvaluatorSelection#RATE_PERCENT}% of the
		 * first answers. The signal holds the first {@value EvaluatorSelection#RATE_MINIMUM} refused answers.
		 *
		 * @return the signal, or empty if the refused answers are not frequent or were already signalled
		 */
		Optional<RefusedVerdictsException> due()
		{
			synchronized (lock)
			{
				if (analyzed || refused < RATE_MINIMUM || refused * 100 < asked * RATE_PERCENT)
					return Optional.empty();
				analyzed = true;
				List<Refusal> ordered = new ArrayList<>(refusals);
				ordered.sort(Comparator.comparingInt(Refusal::sequence));
				return Optional.of(new RefusedVerdictsException(REFUSAL_RATE, ordered.subList(0, RATE_MINIMUM), asked,
					refused));
			}
		}
	}

	/**
	 * Has the evaluator refusal analyst analyse refused answers of assertion evaluators, and has the contract author
	 * repair the text of the tier's entry when the analysis places the cause there. {@value #PRE_CHECK_SESSIONS}
	 * evaluator sessions then check the repaired text, and a refused answer among them is analysed in turn. Each
	 * analysis is kept in the selection's analyses directory, and each repair next to it.
	 *
	 * @param lane      the harness's own copy of the state, which this call changes
	 * @param member    the harness
	 * @param tier      the tier whose entry's text is repaired
	 * @param directory the contract author's directory
	 * @param refused   the refused answers
	 * @return the repaired text, which evaluators answered without a refusal
	 * @throws RefusedSessionException if an analysis places the cause outside the tuned text, the refused answers
	 *                                 decided an altered text, the entry's text was already repaired
	 *                                 {@value #MAXIMUM_REPAIRS} times, CAT refuses the analysis or the repaired text, or
	 *                                 a session was refused
	 * @throws IOException             if a session does not complete, or an analysis cannot be kept
	 * @throws InterruptedException    if the operation is interrupted
	 */
	private String recover(State lane, Member member, AssertionEvaluatorTierResolution tier, Path directory,
		RefusedVerdictsException refused) throws IOException, InterruptedException
	{
		String key = State.key(member.harness().name(), tier);
		RefusedVerdictsException pending = refused;
		while (true)
		{
			Refusal first = pending.refusals.getFirst();
			String harness = first.asking().member().harness().name();
			boolean isHeldOut = holdsCertificationTrial(pending);
			Path folder = lane.analyses;
			if (isHeldOut)
				folder = lane.heldOutAnalyses;
			Path file = folder.resolve("refusal-analysis-" + harness + "-" + lane.nextAnalysis(harness) + ".json");
			ObjectNode kept = analysisRecord(pending);
			SessionResult.Completed analyst = analysisSession(lane, pending, directory);
			RefusalAnalysisProtocol.RefusalAnalysis analysis;
			try
			{
				analysis = analyzing.read(analyst);
			}
			catch (IOException e)
			{
				kept.put("outcome", "analysis_failed").put("error", e.getMessage());
				write(file, kept);
				throw halt(stop(file, pending, "CAT refused the analysis of " + answers(pending) + detail(isHeldOut,
					e.getMessage()), "the selection stops"));
			}
			kept.set("analysis", analysis.toJson(json));
			String finding = "the analysis of " + answers(pending) + " places their cause at " +
				EnumNames.lowerCase(analysis.location()) + detail(isHeldOut, analysis.cause());
			String text = first.asking().evaluated().assertion().statement();
			String outcome = null;
			String action = null;
			if (analysis.location() != RefusalAnalysisProtocol.CauseLocation.TUNED_TEXT)
			{
				outcome = "cause_not_in_tuned_text";
				action = "CAT repairs only the assertion's tuned text, so the selection stops until the cause is removed";
			}
			else if (!text.equals(lane.text))
			{
				outcome = "altered_text_refused";
				action = "the refused answers decided an altered text of the wording sensitivity check, which CAT does " +
					"not repair, so the selection stops";
			}
			else if (lane.repairs.getOrDefault(key, 0) >= MAXIMUM_REPAIRS)
			{
				outcome = "repair_limit_reached";
				action = "the entry's text was already repaired " + MAXIMUM_REPAIRS + " times, so the selection stops";
			}
			if (outcome != null)
			{
				kept.put("outcome", outcome);
				write(file, kept);
				throw halt(stop(file, pending, finding, action));
			}
			String before = lane.text;
			SessionRequest request = repairing.request(directory, authoring, lane.current(before), analysis.toJson(json),
				lane.test, lane.cases);
			// The repair session reads the analysis, which quotes the refused trials
			if (isHeldOut)
				request = request.withHeldOutResults();
			SessionResult.Completed author = authorSession(request, "The assertion repair session");
			AssertionRepairProtocol.AssertionRepair repair;
			try
			{
				repair = repairing.read(author, before);
			}
			catch (IOException e)
			{
				kept.put("outcome", "repair_failed").put("error", e.getMessage());
				write(file, kept);
				throw halt(stop(file, pending, finding, "CAT refused the repaired text, so the selection stops" +
					detail(isHeldOut, e.getMessage())));
			}
			lane.repairs.merge(key, 1, Integer::sum);
			kept.put("outcome", "repaired");
			write(file, kept);
			String name = file.getFileName().toString();
			write(file.resolveSibling(name.substring(0, name.length() - ".json".length()) + "-repair.json"),
				json.createObjectNode().put("before", before).put("assertion_text", repair.assertionText()).
					put("reason", repair.reason()));
			lane.rewrites.add(new EvaluatorSelectionResult.Rewrite(tier.agent(), before, repair.assertionText(),
				List.of()));
			lane.text = repair.assertionText();
			// What was counted and tuned on the refused text no longer stands for the tier
			lane.tallies.clear();
			lane.remove(new CacheEntry.Pair(member.harness().name(), tier.model(), tier.effort()));
			lane.keep();
			Optional<RefusedVerdictsException> check = preCheck(lane, pending, repair.assertionText());
			if (check.isEmpty())
				return repair.assertionText();
			pending = check.get();
		}
	}

	/**
	 * Indicates whether any refused answer is on a trial of assertion certification, including one that joined the
	 * assertion tuning trials after its mismatch.
	 *
	 * @param refused the refused answers
	 * @return {@code true} if one of them is
	 */
	private static boolean holdsCertificationTrial(RefusedVerdictsException refused)
	{
		return refused.refusals.stream().anyMatch(refusal ->
			CERTIFICATION_ID.matcher(refusal.asking().trial().id()).matches());
	}

	/**
	 * Returns a detail for the message that stops the selection, which leaves held-out content out: the callers keep
	 * that message where sessions that shape a candidate may read it.
	 *
	 * @param isHeldOut whether the detail may hold a trial of assertion certification
	 * @param detail    the detail
	 * @return the detail after a colon, or nothing
	 */
	private static String detail(boolean isHeldOut, String detail)
	{
		if (isHeldOut)
			return "";
		return ": " + detail;
	}

	/**
	 * Names how many refused answers an analysis read, and why.
	 *
	 * @param refused the refused answers
	 * @return the description
	 */
	private static String answers(RefusedVerdictsException refused)
	{
		String count = refused.refusals.size() + " refused answers";
		if (refused.refusals.size() == 1)
			count = "1 refused answer";
		return count + " (" + refused.trigger + ")";
	}

	/**
	 * Returns what an analysis file holds before the analysis: why CAT asked for it, the text that the refused answers
	 * decided, the counts and each refused answer.
	 *
	 * @param refused the refused answers
	 * @return the file's content
	 */
	private ObjectNode analysisRecord(RefusedVerdictsException refused)
	{
		Refusal first = refused.refusals.getFirst();
		ObjectNode node = json.createObjectNode().
			put("trigger", refused.trigger).
			put("harness", first.asking().member().harness().name()).
			put("assertion_id", first.asking().evaluated().assertion().id()).
			put("assertion_text", first.asking().evaluated().assertion().statement()).
			put("asked", refused.asked).
			put("refused", refused.refused);
		ArrayNode list = node.putArray("refusals");
		for (Refusal refusal : refused.refusals)
		{
			Asking asking = refusal.asking();
			list.addObject().
				put("record", refusal.record().map(path -> path.getFileName().toString()).orElse(null)).
				put("harness", asking.member().harness().name()).
				put("model", asking.resolution().model()).
				put("effort", asking.resolution().effort()).
				put("trial", asking.trial().id()).
				put("reason", EnumNames.lowerCase(refusal.reason())).
				put("refusal", refusal.refusal()).
				put("answer", finalMessage(refusal.answer()));
		}
		return node;
	}

	/**
	 * Runs the evaluator refusal analyst's session on refused answers.
	 *
	 * @param lane      the harness's own copy of the state
	 * @param refused   the refused answers
	 * @param directory the contract author's directory, which the analyst's session works in
	 * @return the completed session
	 * @throws IOException          if the session does not complete
	 * @throws InterruptedException if the operation is interrupted
	 */
	private SessionResult.Completed analysisSession(State lane, RefusedVerdictsException refused, Path directory)
		throws IOException, InterruptedException
	{
		Refusal first = refused.refusals.getFirst();
		EvaluatedAssertion evaluated = first.asking().evaluated();
		AssertionEvaluatorProfile evaluator = first.asking().member().harness().evaluator();
		List<Assertion> decided = List.of(evaluated.assertion());
		List<RefusalAnalysisPrompt.RefusedAnswer> answers = new ArrayList<>(refused.refusals.size());
		for (Refusal refusal : refused.refusals)
		{
			Asking asking = refusal.asking();
			SessionRequest request = asking.request();
			// The evidence's places differ in each run, so the analyst's request names them by position, as records do
			String prompt = RecordedSelectionSessions.withoutLocations(String.join("\n\n", request.turns()),
				RecordedSelectionSessions.locations(request));
			answers.add(new RefusalAnalysisPrompt.RefusedAnswer(
				refusal.record().map(path -> path.getFileName().toString()).orElse("none"),
				asking.member().harness().name(), asking.resolution().model(), asking.resolution().effort(),
				asking.trial().id(), asking.trial().testCase(), EnumNames.lowerCase(refusal.reason()), refusal.refusal(),
				prompt, finalMessage(refusal.answer())));
		}
		SessionRequest request = analyzing.request(directory, authoring, evaluated, evaluator.rubric(decided),
			evaluator.decisionRule(decided), lane.test, lane.cases,
			new RefusalAnalysisPrompt.RefusalEvidence(refused.trigger, refused.asked, refused.refused, answers));
		if (holdsCertificationTrial(refused))
			request = request.withHeldOutResults();
		return authorSession(request, "The refusal analysis session");
	}

	/**
	 * Has {@value #PRE_CHECK_SESSIONS} sessions of the evaluator whose answer was refused first evaluate trials under a
	 * repaired text, each once and without asking again: first each trial whose answer was refused, then the assertion
	 * tuning trials in the order of {@link #preflightOrder}, from the first again when every trial was read.
	 *
	 * @param lane    the harness's own copy of the state
	 * @param refused the refused answers that led to the repair
	 * @param text    the repaired text
	 * @return the signal that holds the refused answers among the sessions, or empty if CAT refused none
	 * @throws RefusedSessionException if a session was refused
	 * @throws IOException             if a session does not complete or a trial cannot be staged
	 * @throws InterruptedException    if the operation is interrupted
	 */
	private Optional<RefusedVerdictsException> preCheck(State lane, RefusedVerdictsException refused, String text)
		throws IOException, InterruptedException
	{
		Refusal first = refused.refusals.getFirst();
		Member member = first.asking().member();
		AssertionEvaluatorTierResolution resolution = first.asking().resolution();
		EvaluatedAssertion repaired = lane.current(text);
		List<EvaluatorTrial> order = new ArrayList<>();
		Set<String> ids = new HashSet<>();
		for (Refusal refusal : refused.refusals)
		{
			if (ids.add(refusal.asking().trial().id()))
				order.add(refusal.asking().trial());
		}
		for (EvaluatorTrial trial : preflightOrder(lane.live))
		{
			if (ids.add(trial.id()))
				order.add(trial);
		}
		List<ParallelWindow.Work<Optional<Refusal>>> work = new ArrayList<>(PRE_CHECK_SESSIONS);
		for (int i = 0; i < PRE_CHECK_SESSIONS; ++i)
		{
			EvaluatorTrial trial = order.get(i % order.size());
			int sequence = i + 1;
			work.add(() ->
			{
				Asking asking = asking(lane, member, resolution, repaired, trial);
				return () -> Optional.ofNullable(answer(asking, asking.reserved(), sequence).refusal());
			});
		}
		List<Refusal> found = new ArrayList<>();
		for (Optional<Refusal> answered : window.runAll(work))
			answered.ifPresent(found::add);
		if (found.isEmpty())
			return Optional.empty();
		return Optional.of(new RefusedVerdictsException(PRE_CHECK, found.subList(0, Math.min(RATE_MINIMUM,
			found.size())), PRE_CHECK_SESSIONS, found.size()));
	}

	/**
	 * Returns the refusal that stops the selection after an analysis.
	 *
	 * @param file    the analysis file
	 * @param refused the refused answers that the analysis read
	 * @param finding what the analysis found
	 * @param action  what CAT does about it
	 * @return the refusal, whose message names the analysis file first
	 */
	private static RefusedSessionException stop(Path file, RefusedVerdictsException refused, String finding,
		String action)
	{
		// The refusal's own message names the trial, so it is repeated only for a trial that is not held out
		String last = " The last refused answer: " + refused.getMessage();
		if (holdsCertificationTrial(refused))
		{
			last = refused.refusals.getLast().record().map(record -> " The last refused answer is recorded in " + record +
				".").orElse("");
		}
		// The file's name comes first, so that a summary that shortens the message still names it
		return new RefusedSessionException(file.getFileName() + ": " + finding + "; " + action + ". The analysis is " +
			"in " + file + "." + last);
	}

	/**
	 * Stops the window that the selection shares with a refusal, so that no further session of any selection that
	 * shares it starts.
	 *
	 * @param stop the refusal
	 * @return the refusal, which this call throws first
	 * @throws IOException          the refusal, or {@link WindowStoppedException} if the window already stopped
	 * @throws InterruptedException if the operation is interrupted
	 */
	private RefusedSessionException halt(RefusedSessionException stop) throws IOException, InterruptedException
	{
		window.run(() ->
		{
			throw stop;
		});
		return stop;
	}

	/**
	 * Keeps a JSON file.
	 *
	 * @param file the file
	 * @param node its content
	 * @throws IOException if the file cannot be written
	 */
	private void write(Path file, JsonNode node) throws IOException
	{
		Files.createDirectories(file.getParent());
		Files.writeString(file, json.writerWithDefaultPrettyPrinter().writeValueAsString(node), StandardCharsets.UTF_8);
	}

	/**
	 * Returns the final message of a session.
	 *
	 * @param completed the session
	 * @return the last message of the last turn that has one, or an empty string if no turn has one
	 */
	private static String finalMessage(SessionResult.Completed completed)
	{
		List<List<String>> responses = completed.responses();
		for (int i = responses.size() - 1; i >= 0; --i)
		{
			if (!responses.get(i).isEmpty())
				return responses.get(i).getLast();
		}
		return "";
	}

	/**
	 * Describes what is wrong with an answer that does not decide an assertion exactly once, naming the identifiers
	 * that the answer used and the identifier that it had to use.
	 *
	 * @param completed the session's result
	 * @param expected  the identifier of the assertion that the session had to decide
	 * @return the description
	 */
	private String defect(SessionResult.Completed completed, String expected)
	{
		Optional<ObjectNode> answer = new JsonResponse(json).parseFinalResponse(completed);
		if (answer.isEmpty())
			return "the answer is not one JSON object; expected: one object that lists the assertion '" + expected + "'";
		JsonNode items = answer.get().path("assertions");
		if (!items.isArray())
			return "the answer has no 'assertions' list; expected: a list with the assertion '" + expected + "'";
		List<String> used = new ArrayList<>();
		for (JsonNode item : items)
		{
			JsonNode id = item.path("id");
			if (id.isString())
				used.add("'" + id.asString() + "'");
			else
				used.add("no id");
		}
		if (used.isEmpty())
			return "the answer's list has no item; expected: '" + expected + "'";
		if (used.size() == 1)
		{
			if (used.getFirst().equals("'" + expected + "'"))
			{
				return "the answer's item for '" + expected + "' does not match the result schema or names a behavior " +
					"that the assertion does not admit";
			}
			return "the answer's item has id " + used.getFirst() + ", which is not an assertion decided in this " +
				"session; expected: '" + expected + "'";
		}
		return "the answer's " + used.size() + " items have ids " + String.join(", ", used) + "; expected: one item, " +
			"with id '" + expected + "'";
	}

	/**
	 * Runs a session of the contract author.
	 *
	 * @param request the session's request
	 * @param name    names the session
	 * @return the completed session
	 * @throws IOException          if the session does not complete
	 * @throws InterruptedException if the operation is interrupted
	 */
	private SessionResult.Completed authorSession(SessionRequest request, String name)
		throws IOException, InterruptedException
	{
		return window.run(() -> completed(sessions.run(request), name));
	}

	/**
	 * Runs the session of the contract author that writes a replacement set of evaluator trials, if the entry can get
	 * another one.
	 *
	 * @param replacementSets the replacement sets of the entry
	 * @param request         the session's request
	 * @param name            names the session
	 * @return the completed session, or empty if the entry can get no other replacement set
	 * @throws IOException          if the session does not complete
	 * @throws InterruptedException if the operation is interrupted
	 */
	private Optional<SessionResult.Completed> replacementSession(SelectionSessions.Series replacementSets,
		SessionRequest request, String name) throws IOException, InterruptedException
	{
		Optional<SelectionSessions.Reserved> reserved = replacementSets.reserve(request);
		if (reserved.isEmpty())
			return Optional.empty();
		SelectionSessions.Reserved session = reserved.get();
		return Optional.of(window.run(() -> completed(session.run(), name)));
	}

	/**
	 * Returns a completed session.
	 *
	 * @param result the session's result
	 * @param name   names the session
	 * @return the completed session
	 * @throws RefusedSessionException if the provider or the request server refused or ended the session
	 * @throws IOException             if CAT interrupted the session
	 */
	private static SessionResult.Completed completed(SessionResult result, String name) throws IOException
	{
		if (result instanceof SessionResult.Completed completed)
			return completed;
		StringBuilder detail = new StringBuilder(result.getClass().getSimpleName());
		if (result instanceof SessionResult.Failed failed)
			detail.append(": ").append(failed.reason());
		else if (result instanceof SessionResult.LaunchRefused refused)
			detail.append(": ").append(refused.reason());
		String message = name + " did not complete (" + detail + ")";
		// CAT interrupts a session only when it stops on its own, so nothing refused the session
		if (result instanceof SessionResult.Interrupted)
			throw new IOException(message);
		throw new RefusedSessionException(message);
	}

	/**
	 * A harness with what selection derived from it.
	 *
	 * @param harness  the harness
	 * @param evidence builds the evidence of an assertion evaluator session of the harness
	 * @param ladder   the harness's agents before its xhigh tier, from the cheapest, resolved
	 */
	private record Member(SelectionHarness harness, AssertionExampleEvidence evidence,
		List<AssertionEvaluatorTierResolution> ladder)
	{
	}

	/**
	 * The outcome of tuning an entry.
	 *
	 * @param records    each assertion tuning trial that remains, with the tier's verdicts under the final text
	 * @param firstRound the number of trials that the tier disagreed with in the first round
	 */
	private record Tuned(List<TuningRecord> records, int firstRound)
	{
	}

	/**
	 * The state of one selection. The state that {@link #fork()} gives a harness shares the assertion tuning trials, the
	 * cache entries, what the selection changed in them, the records of the staged trials, the count of the contract
	 * author's sessions and each entry's replacement sets with the state that it was forked from, and holds the harness's
	 * own text, rewrites and verdicts.
	 */
	private final class State
	{
		private final PromptTest test;
		private final List<TestCase> cases;
		private final Path project;
		private final Path scratch;
		private final EvaluatedAssertion declared;
		private final TuningIdentity identity;
		private final TunedAssertionCacheSink sink;
		private final List<EvaluatorTrial> live;
		private final Map<String, CacheEntry> entries;
		/**
		 * The pairs whose entry the selection wrote or removed.
		 */
		private final Set<CacheEntry.Pair> changed;
		/**
		 * The pairs whose entry the selection looked up to try their tier.
		 */
		private final Set<CacheEntry.Pair> tried;
		/**
		 * The assertion tuning trials that the selection removed.
		 */
		private final List<EvaluatorTrial> removed;
		/**
		 * Tells an entry that no tier of its requested harness resolves to.
		 */
		private final Predicate<CacheEntry> prunes;
		private final AtomicInteger authorSessions;
		private final Map<String, RecordedTrial> recorded;
		private final Map<String, Path> changedProjects;
		private final Path analyses;
		private final Path heldOutAnalyses;
		private final Map<String, Integer> analysisNumbers;
		private final Map<String, SelectionSessions.Series> replacementSets;
		private final Map<String, Tally> tallies = new LinkedHashMap<>();
		private final Map<String, Integer> repairs = new HashMap<>();
		private final List<EvaluatorSelectionResult.Rewrite> rewrites = new ArrayList<>();
		private final List<EvaluatorSelectionResult.Change> changes = new ArrayList<>();
		private final Map<String, Map<String, List<AssertionVerdict>>> cached = new HashMap<>();
		private String text;
		private int counted;
		private int firstRound;
		private boolean weakerCheck;

		/**
		 * Creates the state.
		 *
		 * @param test      the prompt test
		 * @param cases     the development test cases
		 * @param project   the staged project
		 * @param scratch   the scratch directory
		 * @param declared  the evaluated assertion with the text that the user wrote
		 * @param identity  the assertion's tuning identity
		 * @param sink      receives the cache each time it changes
		 * @param prunes    tells an entry that the cache drops because no tier resolves to it
		 * @param analyses  the directory that receives the analyses of refused answers
		 * @param heldOutAnalyses the directory that receives those of answers on trials of assertion certification
		 */
		State(PromptTest test, List<TestCase> cases, Path project, Path scratch, EvaluatedAssertion declared,
			TuningIdentity identity, TunedAssertionCacheSink sink, Predicate<CacheEntry> prunes, Path analyses,
			Path heldOutAnalyses)
		{
			this.test = test;
			this.cases = cases;
			this.project = project;
			this.scratch = scratch;
			this.declared = declared;
			this.identity = identity;
			this.sink = sink;
			this.live = new ArrayList<>();
			this.entries = new LinkedHashMap<>();
			this.changed = new LinkedHashSet<>();
			this.tried = new LinkedHashSet<>();
			this.removed = new ArrayList<>();
			this.prunes = prunes;
			this.authorSessions = new AtomicInteger();
			this.recorded = new HashMap<>();
			this.changedProjects = new HashMap<>();
			this.analyses = analyses;
			this.heldOutAnalyses = heldOutAnalyses;
			this.analysisNumbers = new HashMap<>();
			this.replacementSets = new HashMap<>();
			this.text = declared.assertion().statement();
		}

		/**
		 * Creates the state of one harness from another state.
		 *
		 * @param other the state to share the trials, the entries and the staged records with
		 */
		private State(State other)
		{
			this.test = other.test;
			this.cases = other.cases;
			this.project = other.project;
			this.scratch = other.scratch;
			this.declared = other.declared;
			this.identity = other.identity;
			this.sink = other.sink;
			this.live = other.live;
			this.entries = other.entries;
			this.changed = other.changed;
			this.tried = other.tried;
			this.removed = other.removed;
			this.prunes = other.prunes;
			this.authorSessions = other.authorSessions;
			this.recorded = other.recorded;
			this.changedProjects = other.changedProjects;
			this.analyses = other.analyses;
			this.heldOutAnalyses = other.heldOutAnalyses;
			this.analysisNumbers = other.analysisNumbers;
			this.replacementSets = other.replacementSets;
			this.text = other.declared.assertion().statement();
		}

		/**
		 * Returns the state of one harness, which shares the trials and the entries with this state.
		 *
		 * @return the state
		 */
		State fork()
		{
			return new State(this);
		}

		/**
		 * Returns the assertion's cache as the selection has it now: the shared assertion tuning trials and the entries,
		 * without the least recently used entries beyond the {@value TunedAssertionCache#MAXIMUM_ENTRIES} that a cache
		 * keeps.
		 *
		 * @return the cache
		 */
		TunedAssertionCache cache()
		{
			List<CacheEntry> kept = new ArrayList<>(entries.values());
			while (kept.size() > TunedAssertionCache.MAXIMUM_ENTRIES)
			{
				CacheEntry oldest = kept.getFirst();
				for (CacheEntry entry : kept)
				{
					if (entry.lastUse().isBefore(oldest.lastUse()))
						oldest = entry;
				}
				kept.remove(oldest);
			}
			return new TunedAssertionCache(declared.assertion().id(), identity, live, kept);
		}

		/**
		 * Hands the assertion's cache as the selection has it now, and what the selection changed, to the sink.
		 *
		 * @throws IOException if the sink cannot keep the cache
		 */
		void keep() throws IOException
		{
			sink.write(new TunedAssertionCacheSink.Update(cache(), changed, tried, removed, prunes));
		}

		/**
		 * Writes an entry, replacing an entry of the same pair.
		 *
		 * @param entry the entry
		 */
		void put(CacheEntry entry)
		{
			entries.put(key(entry), entry);
			changed.add(entry.pair());
		}

		/**
		 * Removes the entry of a pair.
		 *
		 * @param pair the pair
		 */
		void remove(CacheEntry.Pair pair)
		{
			entries.remove(pair.harness() + "/" + pair.model() + "/" + pair.effort());
			changed.add(pair);
		}

		/**
		 * Returns the key of the entry for a pair of a harness.
		 *
		 * @param harness the harness's name
		 * @param tier    the tier that resolved to the pair
		 * @return the key
		 */
		static String key(String harness, AssertionEvaluatorTierResolution tier)
		{
			return harness + "/" + tier.model() + "/" + tier.effort();
		}

		/**
		 * Returns the key of an entry.
		 *
		 * @param entry the entry
		 * @return the key
		 */
		static String key(CacheEntry entry)
		{
			return entry.harness() + "/" + entry.model() + "/" + entry.effort();
		}

		/**
		 * Returns the replacement sets of evaluator trials of an entry: the sessions of the contract author that write
		 * them, counted under the entry and the tuning identity.
		 *
		 * @param entry the entry's key
		 * @return the replacement sets
		 */
		SelectionSessions.Series replacementSets(String entry)
		{
			return replacementSets.computeIfAbsent(entry, key -> sessions.series(String.join("\n", identity.requirement(),
				identity.requirementDigest(), identity.evidenceScope(), identity.boundaryClasses().toString(),
				identity.fixtureDigests().toString(), identity.assertionDigest(), key), MAXIMUM_REPLACEMENT_SETS));
		}

		/**
		 * Starts the harness's work on the next tier: the text to tune from, no rewrite counted and no verdict cached.
		 *
		 * @param start the text that the tier's entry starts from
		 */
		void begin(String start)
		{
			text = start;
			counted = 0;
			cached.clear();
		}

		/**
		 * Writes the entry of a tier's pair with the lane's current text, replacing an entry of the same pair. The entry
		 * keeps its altered texts and check result only when it replaces an entry that did not fail the check and that has
		 * the same text.
		 *
		 * @param member the harness
		 * @param tier   the tier that resolved to the pair
		 * @param agreed whether the tier agrees with every assertion tuning trial under the text
		 * @param now    the time of the campaign's use
		 */
		void store(Member member, AssertionEvaluatorTierResolution tier, boolean agreed, Instant now)
		{
			String harness = member.harness().name();
			StoryExpander expander = member.harness().expander();
			CacheEntry previous = entries.get(key(harness, tier));
			List<String> alteredTexts = List.of();
			WordingSensitivityCheckResult check = WordingSensitivityCheckResult.NOT_RUN;
			if (previous != null && previous.check().allowsReuse() && previous.text().equals(text))
			{
				alteredTexts = previous.alteredTexts();
				check = previous.check();
			}
			List<String> ids = new ArrayList<>(live.size());
			for (EvaluatorTrial trial : live)
				ids.add(trial.id());
			put(new CacheEntry(harness, tier.model(), tier.effort(), text, alteredTexts, check, firstRound, agreed, ids, now,
				expander.evaluatorVersion(), expander.form()));
		}

		/**
		 * Returns the verdicts that a tier of a harness gave the trials under the current text, by trial id, which the
		 * caller updates.
		 *
		 * @param member     the harness
		 * @param resolution the tier
		 * @return the verdicts
		 */
		Map<String, List<AssertionVerdict>> cache(Member member, AssertionEvaluatorTierResolution resolution)
		{
			return cached.computeIfAbsent(member.harness().name() + "/" + resolution.agent(), _ -> new HashMap<>());
		}

		/**
		 * Returns the count of the first answers that a harness gave for a text, which this harness's state keeps.
		 *
		 * @param harness the name of the harness that gave the answers
		 * @param other   the text
		 * @return the count
		 */
		Tally tally(String harness, String other)
		{
			return tallies.computeIfAbsent(harness + '\u0000' + other, _ -> new Tally());
		}

		/**
		 * Requires that the refused first answers of each count are not frequent.
		 *
		 * @throws RefusedVerdictsException if a count holds at least {@value EvaluatorSelection#RATE_MINIMUM} refused
		 *                                  first answers that are at least {@value EvaluatorSelection#RATE_PERCENT}% of
		 *                                  its first answers, and was not signalled before
		 */
		void requireFewRefusals() throws RefusedVerdictsException
		{
			for (Tally tally : tallies.values())
			{
				Optional<RefusedVerdictsException> due = tally.due();
				if (due.isPresent())
					throw due.get();
			}
		}

		/**
		 * Returns the number of the next analysis of a harness's refused answers in the selection, from one.
		 *
		 * @param harness the name of the harness
		 * @return the number
		 */
		int nextAnalysis(String harness)
		{
			return analysisNumbers.merge(harness, 1, Integer::sum);
		}

		/**
		 * Returns the evaluated assertion with its current text.
		 *
		 * @return the assertion
		 */
		EvaluatedAssertion current()
		{
			return current(text);
		}

		/**
		 * Returns the evaluated assertion with another text.
		 *
		 * @param other the text
		 * @return the assertion
		 */
		EvaluatedAssertion current(String other)
		{
			return new EvaluatedAssertion(declared.assertion().withStatement(other), declared.requirement());
		}

		/**
		 * Applies the settlements of a rewrite, in order.
		 *
		 * @param agent   the assertion evaluator agent whose disagreements the rewrite settled
		 * @param rewrite the rewrite
		 * @return {@code true} if the rewrite changed the text
		 */
		boolean apply(String agent, AssertionRewrite rewrite)
		{
			for (AssertionRewrite.Settlement settlement : rewrite.settlements())
			{
				changes.add(new EvaluatorSelectionResult.Change(agent, settlement));
				int index = indexOf(settlement.trialId());
				switch (settlement.kind())
				{
					case REWRITE ->
					{
					}
					case CHANGE_EXPECTED_VERDICT -> live.set(index, live.get(index).
						withExpectedVerdict(opposite(live.get(index))));
					case FAULTY -> removed.add(live.remove(index));
				}
			}
			if (rewrite.assertionText() == null)
				return false;
			rewrites.add(new EvaluatorSelectionResult.Rewrite(agent, text, rewrite.assertionText(),
				rewrite.measurableConditions()));
			text = rewrite.assertionText();
			cached.clear();
			return true;
		}

		/**
		 * Returns the position of a trial that remains.
		 *
		 * @param id the trial's id
		 * @return the position
		 * @throws IllegalStateException if no such trial remains
		 */
		private int indexOf(String id)
		{
			for (int i = 0; i < live.size(); ++i)
			{
				if (live.get(i).id().equals(id))
					return i;
			}
			throw new IllegalStateException("The settled trial '" + id + "' does not remain");
		}

		/**
		 * Returns the record of an evaluator trial for a harness, staging its files on first use.
		 *
		 * @param harness the harness's name
		 * @param trial   the trial
		 * @return the record
		 * @throws IOException          if the project changes cannot be staged, or the harness refuses the trial's story
		 * @throws UncheckedIOException if the harness cannot expand the story
		 */
		RecordedTrial recorded(String harness, EvaluatorTrial trial) throws IOException
		{
			String key = harness + '\u0000' + trial.id();
			RecordedTrial found = recorded.get(key);
			if (found == null)
			{
				found = stage(harness, trial, project, scratch);
				recorded.put(key, found);
			}
			return found;
		}

		/**
		 * Returns the project that has the changes of an evaluator trial, staging it on first use. A harness's records of
		 * the trial share it.
		 *
		 * @param trial the trial
		 * @return the directory of the changed project
		 * @throws IOException if the project changes cannot be staged
		 */
		Path changedProject(EvaluatorTrial trial) throws IOException
		{
			Path found = changedProjects.get(trial.id());
			if (found == null)
			{
				found = stageProject(trial, project, scratch);
				changedProjects.put(trial.id(), found);
			}
			return found;
		}
	}

	/**
	 * Returns a harness's selection.
	 *
	 * @param lane          the state that the harness read
	 * @param name          the harness's name
	 * @param evaluator     the certified evaluator
	 * @param reason        the reason for the xhigh-tier evaluator, or {@code null}
	 * @param disagreements the remaining disagreements
	 * @param text          the text that the evaluator reads
	 * @param attempts      the validation attempts
	 * @param trialCount    N
	 * @param uses          the cache entries that the harness used
	 * @return the selection
	 */
	private static EvaluatorSelectionResult.HarnessSelection harnessSelection(State lane, String name,
		AssertionEvaluatorTierResolution evaluator, String reason, List<TuningRecord> disagreements, String text,
		List<EvaluatorSelectionResult.Attempt> attempts, int trialCount, List<EvaluatorSelectionResult.CacheUse> uses)
	{
		return new EvaluatorSelectionResult.HarnessSelection(name, evaluator, reason, disagreements, text, lane.live,
			lane.rewrites, lane.changes, new EvaluatorSelectionResult.Validation(attempts, trialCount, lane.weakerCheck),
			uses);
	}

	/**
	 * Returns the other verdict.
	 *
	 * @param trial the trial
	 * @return the verdict that the trial does not expect
	 */
	private static Verdict opposite(EvaluatorTrial trial)
	{
		if (trial.expectedVerdict() == Verdict.PASS)
			return Verdict.FAIL;
		return Verdict.PASS;
	}

	/**
	 * Stages an evaluator trial as the record that an assertion evaluator of a harness reads: for a response assertion
	 * its replies alone, and for an actions assertion also the activity that the harness expands from the trial's story
	 * and a project that has its changes.
	 *
	 * @param harness the harness's name
	 * @param trial   the trial
	 * @param project the staged project that the trial changes
	 * @param scratch the scratch directory
	 * @return the record
	 * @throws IOException          if the project changes cannot be staged, or the harness refuses the trial's story
	 * @throws UncheckedIOException if the harness cannot expand the story
	 */
	private RecordedTrial stage(String harness, EvaluatorTrial trial, Path project, Path scratch) throws IOException
	{
		if (trial.story() == null)
			return RecordedTrial.of(trial.responses(), new SessionEvidence(List.of()), project, project);
		SessionEvidence activity = evaluatorTrials.activity(harness, trial);
		return RecordedTrial.of(trial.responses(), activity, project, stageProject(trial, project, scratch));
	}

	/**
	 * Stages a copy of the project that has the changes of an evaluator trial.
	 *
	 * @param trial   the trial
	 * @param project the staged project that the trial changes
	 * @param scratch the scratch directory
	 * @return the directory of the changed project
	 * @throws IOException if a project change cannot be staged
	 */
	private static Path stageProject(EvaluatorTrial trial, Path project, Path scratch) throws IOException
	{
		Path directory = Files.createTempDirectory(scratch, "evaluator-trial-");
		Path effects = Files.createDirectory(directory.resolve("project"));
		FileTree.copy(project, effects, _ -> false);
		Path root = effects.toRealPath();
		for (EvaluatorTrial.ProjectChange change : trial.projectChanges())
		{
			Path target = effects.resolve(change.path());
			Files.deleteIfExists(target);
			if (change.content() == null)
				continue;
			Files.createDirectories(target.getParent());
			if (!target.getParent().toRealPath().startsWith(root) || Files.isSymbolicLink(target))
			{
				throw new IOException("The evaluator trial '" + trial.id() + "' changes '" + change.path() + "', which " +
					"leaves the project");
			}
			Files.writeString(target, change.content());
		}
		return effects;
	}
}
