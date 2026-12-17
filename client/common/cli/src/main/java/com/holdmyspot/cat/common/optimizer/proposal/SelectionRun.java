package com.holdmyspot.cat.common.optimizer.proposal;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.FileReplacer;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.optimizer.campaign.Harness;
import com.holdmyspot.cat.common.optimizer.contract.Assertion;
import com.holdmyspot.cat.common.optimizer.contract.Contract;
import com.holdmyspot.cat.common.optimizer.contract.EvaluatedAssertion;
import com.holdmyspot.cat.common.optimizer.contract.Part;
import com.holdmyspot.cat.common.optimizer.contract.PromptTest;
import com.holdmyspot.cat.common.optimizer.contract.Requirement;
import com.holdmyspot.cat.common.optimizer.contract.TestCase;
import com.holdmyspot.cat.common.optimizer.contract.TrialProfile;
import com.holdmyspot.cat.common.optimizer.execution.CacheEntry;
import com.holdmyspot.cat.common.optimizer.execution.EvaluatorSelection;
import com.holdmyspot.cat.common.optimizer.execution.EvaluatorSelectionResult;
import com.holdmyspot.cat.common.optimizer.execution.EvaluatorSelectionResult.HarnessSelection;
import com.holdmyspot.cat.common.optimizer.execution.ParallelWindow;
import com.holdmyspot.cat.common.optimizer.execution.RecordedSelectionSessions;
import com.holdmyspot.cat.common.optimizer.execution.SelectionHarness;
import com.holdmyspot.cat.common.optimizer.execution.SelectionSessions;
import com.holdmyspot.cat.common.optimizer.execution.TunedAssertionCache;
import com.holdmyspot.cat.common.optimizer.execution.TuningIdentity;
import com.holdmyspot.cat.common.optimizer.store.CampaignStore;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.StringJoiner;
import java.util.TreeMap;

/**
 * Runs evaluator selection for the evaluated assertions of a campaign's contract that have no valid recorded selection.
 * An assertion whose recorded selection is valid keeps it and starts no session.
 * <p>
 * Each assertion works in its own staging directories below the campaign, and each of its sessions that completes is
 * recorded as soon as it ends, so a command that stopped part-way through an assertion repeats none of the sessions
 * that already ran. An assertion's selection and its tuned-assertion cache are stored in the campaign when the
 * assertion finishes. The project's tuning store keeps the assertion's tuning trials and each tier's tuned entry as
 * they are reached, so an assertion that does not finish loses none of it. An assertion that the campaign's store holds
 * no cache for starts from the project's tuning store or from the cache that the project delivered, whichever holds the
 * entry that a campaign used later, if either holds its current tuning identity. An assertion whose selection cannot
 * finish stays without a valid selection, so it is not evaluated
 * until a later run selects its evaluator, and the result says why. A harness that lacks any of the four assertion
 * evaluator agents fails the assertion's selection with a notice that names the agent, before any session starts.
 * <p>
 * The sessions that do not depend on one another run side by side, at most the run's window of them at once across
 * every assertion: the assertions' selections, the two verdicts of each trial, the verdicts of different trials and
 * the verdicts on each altered text. The steps of one assertion's selection that need an earlier step's result still
 * run in order. The selections, the notices and the recorded sessions are the ones that running one assertion and one
 * session at a time records.
 * <p>
 * <b>Thread Safety:</b> This class is not thread-safe: one thread runs it at a time, and that run uses threads of its
 * own.
 */
public final class SelectionRun
{
	private static final String STAGING = "selection";
	private final JsonMapper json;
	private final FileReplacer replacer;
	private final Clock clock;
	private final CampaignStore store;
	private final String campaignId;
	private final Path directory;
	private final TuningStore tuningStore;
	private final DeliveredCalibration delivered;
	private final int window;

	/**
	 * What a run recorded.
	 *
	 * @param selections every selection that the campaign has recorded after the run
	 * @param unfinished the assertions whose selection could not finish
	 * @param stopped    the assertions whose selection stopped because the selection of another assertion could not
	 *                   finish
	 * @param ignored    one notice for each assertion whose tuning store could not be read, in the order of the plan
	 */
	public record Result(List<RecordedSelection> selections, List<Unfinished> unfinished, List<Stopped> stopped,
		List<String> ignored)
	{
		/**
		 * Creates a result.
		 *
		 * @param selections every selection that the campaign has recorded after the run
		 * @param unfinished the assertions whose selection could not finish
		 * @param stopped    the assertions whose selection stopped because the selection of another assertion could
		 *                   not finish
		 * @param ignored    one notice for each assertion whose tuning store could not be read
		 * @throws NullPointerException if any argument is null
		 */
		public Result
		{
			requireThat(selections, "selections").isNotNull();
			requireThat(unfinished, "unfinished").isNotNull();
			requireThat(stopped, "stopped").isNotNull();
			requireThat(ignored, "ignored").isNotNull();
			selections = List.copyOf(selections);
			unfinished = List.copyOf(unfinished);
			stopped = List.copyOf(stopped);
			ignored = List.copyOf(ignored);
		}

		/**
		 * Returns one notice for each assertion whose selection could not finish, then one for each assertion whose tuning
		 * store could not be read.
		 *
		 * @return the notices
		 */
		public List<String> notices()
		{
			List<String> notices = new ArrayList<>(unfinished.stream().map(Unfinished::notice).toList());
			notices.addAll(ignored);
			return notices;
		}

		/**
		 * Summarizes the selections that could not finish in a few lines.
		 *
		 * @return the summary, or {@code null} if every selection finished
		 */
		public String summary()
		{
			return Unfinished.summarize(unfinished);
		}
	}

	/**
	 * An assertion whose selection stopped, with no further session started, because the selection of another
	 * assertion could not finish.
	 *
	 * @param testId      the identifier of the assertion's prompt test
	 * @param assertionId the assertion's identifier
	 * @param endedBy     the selection that could not finish
	 */
	public record Stopped(String testId, String assertionId, Unfinished endedBy)
	{
		/**
		 * Creates a stopped selection.
		 *
		 * @param testId      the identifier of the assertion's prompt test
		 * @param assertionId the assertion's identifier
		 * @param endedBy     the selection that could not finish
		 * @throws NullPointerException     if any argument is null
		 * @throws IllegalArgumentException if {@code testId} or {@code assertionId} are blank
		 */
		public Stopped
		{
			requireThat(testId, "testId").isNotBlank();
			requireThat(assertionId, "assertionId").isNotBlank();
			requireThat(endedBy, "endedBy").isNotNull();
		}
	}

	/**
	 * An assertion whose selection could not finish.
	 *
	 * @param testId      the identifier of the assertion's prompt test
	 * @param assertionId the assertion's identifier
	 * @param cause       why the selection could not finish
	 */
	public record Unfinished(String testId, String assertionId, String cause)
	{
		private static final int SHOWN = 3;
		private static final int CAUSE_LENGTH = 120;

		/**
		 * Creates an unfinished selection.
		 *
		 * @param testId      the identifier of the assertion's prompt test
		 * @param assertionId the assertion's identifier
		 * @param cause       why the selection could not finish
		 * @throws NullPointerException     if any argument is null
		 * @throws IllegalArgumentException if any argument is blank
		 */
		public Unfinished
		{
			requireThat(testId, "testId").isNotBlank();
			requireThat(assertionId, "assertionId").isNotBlank();
			requireThat(cause, "cause").isNotBlank();
		}

		/**
		 * Returns the notice that says why the selection could not finish.
		 *
		 * @return the notice
		 */
		public String notice()
		{
			return "Evaluator selection for `" + testId + "` / `" + assertionId + "` could not finish: " + cause +
				" The assertion is not evaluated until a later `start` selects its evaluator; the sessions that " +
				"already completed are kept, so that run repeats none of them.";
		}

		/**
		 * Summarizes unfinished selections in a few lines: the first three, each with the start of its cause, and the
		 * number of the others.
		 *
		 * @param unfinished the unfinished selections
		 * @return the summary, or {@code null} if no selection is unfinished
		 * @throws NullPointerException if {@code unfinished} is null
		 */
		public static String summarize(List<Unfinished> unfinished)
		{
			requireThat(unfinished, "unfinished").isNotNull();
			if (unfinished.isEmpty())
				return null;
			StringJoiner shown = new StringJoiner("; ");
			for (Unfinished item : unfinished.subList(0, Math.min(SHOWN, unfinished.size())))
			{
				String cause = item.cause().strip();
				if (cause.length() > CAUSE_LENGTH)
					cause = cause.substring(0, CAUSE_LENGTH) + "...";
				shown.add("`" + item.testId() + "` / `" + item.assertionId() + "`: " + cause);
			}
			String summary = unfinished.size() + " evaluator selection checks could not finish, so the proposal cannot " +
				"be confirmed and waits for the user's feedback: " + shown;
			if (unfinished.size() > SHOWN)
				summary += "; and " + (unfinished.size() - SHOWN) + " more";
			return summary;
		}
	}

	/**
	 * Stages the project that the evaluator trials of an actions assertion change.
	 */
	@FunctionalInterface
	public interface Staging
	{
		/**
		 * Stages the project.
		 *
		 * @return the staged project
		 * @throws IOException if the project cannot be staged
		 */
		Path stage() throws IOException;
	}

	/**
	 * Creates the run.
	 *
	 * @param json       the JSON mapper
	 * @param replacer   replaces a file with its new version
	 * @param clock      stamps each use of a cache entry
	 * @param store      stores the tuned-assertion caches
	 * @param campaignId the campaign's identifier
	 * @param directory  the campaign's directory, which holds its recorded selections and the staging of each assertion
	 * @param tuningStore the project's tuning store, the directory that keeps what each campaign tuned, which need not
	 *                    exist
	 * @param delivered  the caches that the project delivered, which an assertion starts from when the campaign's
	 *                   store holds none for it
	 * @param window     the most sessions that run at once, across every assertion
	 * @throws NullPointerException     if any argument is null
	 * @throws IllegalArgumentException if {@code window} is not positive
	 */
	public SelectionRun(JsonMapper json, FileReplacer replacer, Clock clock, CampaignStore store, String campaignId,
		Path directory, Path tuningStore, DeliveredCalibration delivered, int window)
	{
		requireThat(json, "json").isNotNull();
		requireThat(replacer, "replacer").isNotNull();
		requireThat(clock, "clock").isNotNull();
		requireThat(store, "store").isNotNull();
		requireThat(campaignId, "campaignId").isNotBlank();
		requireThat(directory, "directory").isNotNull();
		requireThat(tuningStore, "tuningStore").isNotNull();
		requireThat(delivered, "delivered").isNotNull();
		requireThat(window, "window").isPositive();
		this.json = json;
		this.replacer = replacer;
		this.clock = clock;
		this.store = store;
		this.campaignId = campaignId;
		this.directory = directory;
		this.tuningStore = new TuningStore(json, replacer, tuningStore);
		this.delivered = delivered;
		this.window = window;
	}

	/**
	 * Runs evaluator selection for each pending assertion.
	 *
	 * @param contract  the proposed contract
	 * @param author    runs the contract author's sessions
	 * @param harnesses what runs each requested harness's assertion evaluator sessions, in the order that the harnesses
	 *                  are tried
	 * @param project   stages the project that the evaluator trials of an actions assertion change, once, when the first
	 *                  assertion needs it
	 * @param tiers     resolves an agent of a harness to the model and effort that its definition names now
	 * @return what the run recorded
	 * @throws NullPointerException if any argument is null
	 * @throws IOException          if the recorded selections, the staging or a cache cannot be read or written
	 * @throws InterruptedException if the operation is interrupted
	 */
	public Result run(Contract contract, SelectionSessions author, Map<Harness, SelectionHarness> harnesses,
		Staging project, SelectionPlan.CurrentTiers tiers) throws IOException, InterruptedException
	{
		requireThat(contract, "contract").isNotNull();
		requireThat(author, "author").isNotNull();
		requireThat(harnesses, "harnesses").isNotNull();
		requireThat(project, "project").isNotNull();
		requireThat(tiers, "tiers").isNotNull();
		SelectionFile file = new SelectionFile(directory, json, replacer);
		List<RecordedSelection> recorded = file.read();
		SelectionPlan plan = SelectionPlan.of(contract, harnesses.keySet(), recorded, tiers);
		List<Target> targets = targets(contract, plan);
		Pass pass = new Pass(contract, author, harnesses, project, file, recorded, new ParallelWindow(window));
		List<ParallelWindow.Work<Optional<Unfinished>>> work = new ArrayList<>(targets.size());
		for (int i = 0; i < targets.size(); ++i)
		{
			int index = i;
			work.add(() -> () -> pass.select(index, targets.get(index)));
		}
		List<Unfinished> unfinished = new ParallelWindow(window).runAll(work).stream().flatMap(Optional::stream).toList();
		return new Result(pass.kept(), unfinished, List.of(), pass.ignored());
	}

	/**
	 * Lists the assertions that need selection, in the order that the plan first needs each of them.
	 *
	 * @param contract the proposed contract
	 * @param plan     the plan
	 * @return the assertions, each with the harnesses whose selection is not valid
	 */
	private static List<Target> targets(Contract contract, SelectionPlan plan)
	{
		List<Target> targets = new ArrayList<>();
		Set<String> done = new LinkedHashSet<>();
		for (SelectionPlan.Pending pending : plan.pending())
		{
			if (!done.add(pending.testId() + "/" + pending.assertionId()))
				continue;
			List<Harness> needed = plan.pending().stream().filter(candidate -> candidate.testId().equals(
				pending.testId()) && candidate.assertionId().equals(pending.assertionId())).
				map(SelectionPlan.Pending::harness).distinct().toList();
			PromptTest test = contract.findTest(pending.testId()).orElseThrow();
			Assertion assertion = test.evaluatedAssertions().stream().filter(candidate -> candidate.id().equals(
				pending.assertionId())).findFirst().orElseThrow();
			targets.add(new Target(test, assertion, needed));
		}
		return targets;
	}

	/**
	 * An assertion whose selection is pending.
	 *
	 * @param test      the assertion's prompt test
	 * @param assertion the assertion
	 * @param needed    the harnesses whose selection is not valid
	 */
	private record Target(PromptTest test, Assertion assertion, List<Harness> needed)
	{
	}

	/**
	 * The selection of an assertion that finished.
	 *
	 * @param target   the assertion
	 * @param selected the selection of each of the assertion's harnesses that needed one
	 */
	private record Finished(Target target, List<RecordedSelection> selected)
	{
	}

	/**
	 * One run's state, which the threads that select different assertions share.
	 */
	private final class Pass
	{
		private final Contract contract;
		private final SelectionSessions author;
		private final Map<Harness, SelectionHarness> harnesses;
		private final Staging project;
		private final SelectionFile file;
		private final List<RecordedSelection> recorded;
		private final ParallelWindow sessions;
		/**
		 * Guards {@code staged}, {@code finished}, {@code ignored}, the selection file, the store and the tuning store.
		 */
		private final Object lock = new Object();
		private Path staged;
		private final Map<Integer, Finished> finished = new TreeMap<>();
		private final Map<Integer, String> ignored = new TreeMap<>();

		/**
		 * Creates the state.
		 *
		 * @param contract  the proposed contract
		 * @param author    runs the contract author's sessions
		 * @param harnesses what runs each requested harness's evaluator sessions
		 * @param project   stages the project that the evaluator trials of an actions assertion change
		 * @param file      the recorded selections
		 * @param recorded  the selections that the file held when the run started
		 * @param sessions  limits the sessions that run at once
		 */
		private Pass(Contract contract, SelectionSessions author, Map<Harness, SelectionHarness> harnesses,
			Staging project, SelectionFile file, List<RecordedSelection> recorded, ParallelWindow sessions)
		{
			this.contract = contract;
			this.author = author;
			this.harnesses = harnesses;
			this.project = project;
			this.file = file;
			this.recorded = recorded;
			this.sessions = sessions;
		}

		/**
		 * Returns every selection that the campaign has recorded: the selections that the run started with, with those
		 * of the assertions that finished replacing them, in the order of the plan. A selection that is stale stays
		 * recorded until a new one replaces it, so that it still says why it is stale.
		 *
		 * @return the selections
		 */
		private List<RecordedSelection> kept()
		{
			synchronized (lock)
			{
				List<RecordedSelection> kept = new ArrayList<>(recorded);
				for (Finished done : finished.values())
				{
					Target target = done.target();
					kept.removeIf(old -> old.testId().equals(target.test().id()) &&
						old.assertionId().equals(target.assertion().id()) && target.needed().contains(old.harness()));
					kept.addAll(done.selected());
				}
				return kept;
			}
		}

		/**
		 * Returns the notices of the tuning stores that could not be read, in the order of the plan.
		 *
		 * @return the notices
		 */
		private List<String> ignored()
		{
			synchronized (lock)
			{
				return List.copyOf(ignored.values());
			}
		}

		/**
		 * Selects the evaluator of one assertion and records the selection.
		 *
		 * @param index  the assertion's place in the plan
		 * @param target the assertion
		 * @return why the selection could not finish, or empty if it finished
		 * @throws InterruptedException if the operation is interrupted
		 */
		private Optional<Unfinished> select(int index, Target target) throws InterruptedException
		{
			PromptTest test = target.test();
			Assertion assertion = target.assertion();
			try
			{
				Path stagedProject = staged();
				List<RecordedSelection> selected = select(index, test, assertion, target.needed(), stagedProject);
				synchronized (lock)
				{
					finished.put(index, new Finished(target, selected));
					file.write(kept());
				}
				return Optional.empty();
			}
			catch (IOException e)
			{
				String cause = e.getMessage();
				if (cause == null || cause.isBlank())
					cause = e.getClass().getSimpleName();
				return Optional.of(new Unfinished(test.id(), assertion.id(), cause));
			}
		}

		/**
		 * Stages the project, once, when the first assertion needs it. A failure to stage is tried again by the next
		 * assertion that needs the project.
		 *
		 * @return the staged project
		 * @throws IOException if the project cannot be staged
		 */
		private Path staged() throws IOException
		{
			synchronized (lock)
			{
				if (staged == null)
					staged = project.stage();
				return staged;
			}
		}

		/**
		 * Selects the evaluator of one assertion in the harnesses that need it, and stores the assertion's cache.
		 *
		 * @param index     the assertion's place in the plan
		 * @param test      the assertion's prompt test
		 * @param assertion the assertion
		 * @param needed    the harnesses whose selection is not valid
		 * @param project   the staged project
		 * @return the selection of each harness in {@code needed}
		 * @throws IOException          if a session does not complete or the staging or the cache cannot be used
		 * @throws InterruptedException if the operation is interrupted
		 */
		private List<RecordedSelection> select(int index, PromptTest test, Assertion assertion, List<Harness> needed,
			Path project) throws IOException, InterruptedException
		{
			Path staging = directory.resolve(STAGING).resolve(test.id()).resolve(assertion.id());
			Path authorDirectory = recreate(staging.resolve("author"));
			Path scratch = recreate(staging.resolve("scratch"));
			Path journal = staging.resolve("sessions");
			List<SelectionHarness> requested = new ArrayList<>();
			Map<String, Harness> byName = new LinkedHashMap<>();
			for (Harness harness : needed)
			{
				SelectionHarness raw = harnesses.get(harness);
				requested.add(new SelectionHarness(raw.name(), raw.protocol(), raw.evaluator(), raw.tiers(),
					new RecordedSelectionSessions(json, replacer, journal.resolve(raw.name()), raw.sessions())));
				byName.put(raw.name(), harness);
			}
			String requirementId = test.requirementId(assertion.id());
			Requirement requirement = contract.requirements().stream().filter(candidate -> candidate.id().equals(
				requirementId)).findFirst().orElseThrow();
			TrialProfile authoring = contract.evaluator().profile();
			EvaluatorSelection selection = new EvaluatorSelection(json, authoring, contract.split(),
				new RecordedSelectionSessions(json, replacer, journal.resolve("author"), author), requested, clock,
				sessions);
			EvaluatedAssertion evaluated = new EvaluatedAssertion(assertion, requirement);
			Optional<TunedAssertionCache> stored;
			synchronized (lock)
			{
				stored = Optional.ofNullable(store.readTunedAssertionCaches(campaignId, test.id()).get(assertion.id()));
			}
			if (stored.isEmpty())
				stored = earlierTuning(index, test, evaluated);
			EvaluatorSelectionResult result = selection.select(test, evaluated, project, authorDirectory, scratch,
				stored, cache ->
				{
					synchronized (lock)
					{
						tuningStore.write(test.id(), cache);
					}
				});
			String identity = SelectionPlan.identity(contract, test, assertion);
			List<RecordedSelection> selected = new ArrayList<>();
			for (HarnessSelection harnessSelection : result.harnesses())
			{
				selected.add(RecordedSelection.of(test.id(), assertion.id(), identity, assertion.statement(),
					harnessSelection, List.of()));
			}
			synchronized (lock)
			{
				store.writeTunedAssertionCache(campaignId, test.id(), result.cache());
			}
			// The selection is complete, so a later run for a changed assertion must not replay these sessions
			TemporaryDirectories.deleteRecursively(staging);
			return selected;
		}

		/**
		 * Returns the cache that an earlier campaign of the project left for an assertion that the campaign's own store has
		 * no cache for: of the project's tuning store and the calibration that the project delivered, the one that holds
		 * the assertion's current tuning identity, and when both do, the one whose entries were used later, whole and not
		 * merged. The tuning store wins a tie. A tuning store that cannot be read is ignored and said so in a notice.
		 *
		 * @param index     the assertion's place in the plan
		 * @param test      the assertion's prompt test
		 * @param evaluated the evaluated assertion
		 * @return empty if neither holds the current identity
		 * @throws IOException if the delivered calibration cannot be read
		 */
		private Optional<TunedAssertionCache> earlierTuning(int index, PromptTest test, EvaluatedAssertion evaluated)
			throws IOException
		{
			List<TestCase> cases = contract.split().testCases(test, Part.DEVELOPMENT);
			if (cases.isEmpty())
				return Optional.empty();
			TuningIdentity current = TuningIdentity.of(test, evaluated, cases);
			String assertionId = evaluated.assertion().id();
			Optional<TunedAssertionCache> kept = Optional.empty();
			synchronized (lock)
			{
				try
				{
					kept = tuningStore.read(test.id(), assertionId).filter(cache -> cache.identity().equals(current));
				}
				catch (IOException e)
				{
					ignored.put(index, "The tuning store holds a cache for `" + test.id() + "` / `" + assertionId +
						"` that cannot be read, so the campaign ignores it and tunes the assertion again: " +
						e.getMessage());
				}
			}
			Optional<TunedAssertionCache> shipped = delivered.read(test.id(), assertionId).
				filter(cache -> cache.identity().equals(current));
			if (kept.isEmpty())
				return shipped;
			if (shipped.isPresent() && lastUse(shipped.get()).isAfter(lastUse(kept.get())))
				return shipped;
			return kept;
		}

		/**
		 * Returns when a campaign last used an entry of a cache.
		 *
		 * @param cache the cache
		 * @return the latest last use, or the earliest instant if the cache holds no entry
		 */
		private Instant lastUse(TunedAssertionCache cache)
		{
			return cache.entries().stream().map(CacheEntry::lastUse).max(Instant::compareTo).orElse(Instant.MIN);
		}
	}

	/**
	 * Creates an empty directory, replacing what an earlier run left there.
	 *
	 * @param path the directory
	 * @return the directory
	 * @throws IOException if the directory cannot be emptied or created
	 */
	private static Path recreate(Path path) throws IOException
	{
		TemporaryDirectories.deleteRecursively(path);
		return Files.createDirectories(path);
	}
}
