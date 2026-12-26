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
import com.holdmyspot.cat.common.optimizer.execution.RefusedSessionException;
import com.holdmyspot.cat.common.optimizer.execution.SelectionHarness;
import com.holdmyspot.cat.common.optimizer.execution.SelectionSessions;
import com.holdmyspot.cat.common.optimizer.execution.TunedAssertionCache;
import com.holdmyspot.cat.common.optimizer.execution.TuningIdentity;
import com.holdmyspot.cat.common.optimizer.execution.WindowStoppedException;
import com.holdmyspot.cat.common.optimizer.port.SessionResult;
import com.holdmyspot.cat.common.optimizer.store.CampaignStore;
import com.holdmyspot.cat.common.optimizer.store.FileCampaignStore;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.IdentityHashMap;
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
 * Each assertion works in its own staging directories below the campaign, and each of its sessions that completes
 * is recorded as soon as it ends, so a command that stopped part-way through an assertion reads each session that
 * already ran again instead of repeating it, as long as the session's whole request, with the same assertion,
 * rubric, prompt, evidence and model, is identical. The records, which hold the trials of assertion certification
 * and the verdicts on them, and the files that the evaluator sessions read lie below the campaign's held-out
 * directory; the records of a finished selection stay there, under a name that no later selection reads, and go
 * with the campaign. An assertion's selection and its tuned-assertion cache are stored in the campaign when the
 * assertion finishes. The project's tuning store keeps the assertion's tuning trials and each tier's tuned entry as
 * they are reached, so an assertion that does not finish loses none of it. An assertion that the campaign's store
 * holds no cache for starts from the project's tuning store or from the cache that the project delivered, whichever
 * holds the entry that a campaign used later, if either holds its current tuning identity. A command that resumes an
 * assertion's selection, in which a session of the stopped command completed under the same tuning identity, starts
 * from the cache that the selection started from before for each pair that the stopped command tried, so it takes the
 * steps that the stopped command took and counts what that command counted; for every other pair it takes the entry
 * that the campaign's store, the tuning store or the delivered cache holds now. What the tuning store holds for other
 * pairs stays there. An assertion whose selection cannot finish stays without a valid selection, so it is not evaluated
 * until a later run selects its evaluator, and the result says why. A harness that lacks any of the four assertion
 * evaluator agents fails the assertion's selection with a notice that names the agent, before any session starts.
 * <p>
 * The sessions that do not depend on one another run side by side, at most the run's window of them at once across
 * every assertion: the assertions' selections, the two verdicts of each trial, the verdicts of different trials and
 * the verdicts on each altered text. The steps of one assertion's selection that need an earlier step's result still
 * run in order. Unless a refusal stops the run, the selections, the notices and the recorded sessions are the ones that
 * running one assertion and one session at a time records.
 * <p>
 * CAT asks an assertion evaluator whose verdict it refuses once more. When it refuses the second verdict as well, or
 * refuses many verdicts on one tuned text, an analyst looks for the cause and CAT keeps the analysis in the campaign's
 * {@code refusal-analyses} directory, or in that directory below the held-out directory when the analysis holds a
 * trial of assertion certification. A cause in the assertion's tuned text is repaired by the contract author and
 * checked before the selection goes on.
 * <p>
 * When the selection of one assertion cannot finish because the provider or the request server refused or ended one of
 * its sessions, or because the analysis of refused verdicts led to no repaired text, no further session of any
 * assertion starts: the sessions that run at that moment finish and are recorded, and every other assertion that has
 * not finished is reported as stopped, naming the assertion that could not finish. A later run resumes a stopped
 * assertion at its first session that is not recorded. Any other failure, such as output of the contract author that
 * CAT refuses, ends only the selection of its own assertion.
 * <p>
 * <b>Thread Safety:</b> This class is not thread-safe: one thread runs it at a time, and that run uses threads of its
 * own.
 */
public final class SelectionRun
{
	private static final String STAGING = "selection";
	/**
	 * The directory of the campaign that keeps the analyses of refused verdicts, one directory for each prompt test and
	 * assertion.
	 */
	private static final String ANALYSES = "refusal-analyses";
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
		private static final int SHOWN = 3;
		private static final int CAUSE_LENGTH = 120;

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
		 * Returns one notice for each assertion whose selection could not finish, then one for each assertion whose
		 * selection stopped, then one for each assertion whose tuning store could not be read.
		 *
		 * @return the notices
		 */
		public List<String> notices()
		{
			List<String> notices = new ArrayList<>();
			for (Unfinished item : unfinished)
				notices.add(item.notice());
			for (Stopped item : stopped)
				notices.add(item.notice());
			notices.addAll(ignored);
			return notices;
		}

		/**
		 * Summarizes in a few lines the selections that could not finish and those that stopped: the first three that
		 * could not finish, each with the start of its cause, and the number of the others; then the selection that the
		 * others stopped for, with the first three of them and the number of the rest.
		 *
		 * @return the summary, or {@code null} if every selection finished
		 */
		public String summary()
		{
			if (unfinished.isEmpty())
				return null;
			StringJoiner shown = new StringJoiner("; ");
			for (Unfinished item : unfinished.subList(0, Math.min(SHOWN, unfinished.size())))
			{
				String cause = item.cause().strip();
				if (cause.length() > CAUSE_LENGTH)
					cause = cause.substring(0, CAUSE_LENGTH) + "...";
				shown.add(item.name() + ": " + cause);
			}
			StringBuilder summary = new StringBuilder(1024).append(unfinished.size()).append(" evaluator selection checks " +
				"could not finish, so the proposal cannot be confirmed and waits for the user's feedback: ").append(shown);
			if (unfinished.size() > SHOWN)
				summary.append("; and ").append(unfinished.size() - SHOWN).append(" more");
			if (!stopped.isEmpty())
			{
				StringJoiner names = new StringJoiner(", ");
				for (Stopped item : stopped.subList(0, Math.min(SHOWN, stopped.size())))
					names.add(item.name());
				summary.append("; these evaluator selection checks stopped when ").append(stopped.getFirst().endedBy().
					name()).append(" could not finish, and a later `start` resumes each at its first session that is " +
					"not recorded: ").append(names);
				if (stopped.size() > SHOWN)
					summary.append(", and ").append(stopped.size() - SHOWN).append(" more");
			}
			return summary.toString();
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

		/**
		 * Returns the assertion as {@code `test` / `assertion`}.
		 *
		 * @return the name
		 */
		private String name()
		{
			return "`" + testId + "` / `" + assertionId + "`";
		}

		/**
		 * Returns the notice that says why the selection stopped.
		 *
		 * @return the notice
		 */
		public String notice()
		{
			return "Evaluator selection for " + name() + " stopped because evaluator selection for " + endedBy.name() +
				" could not finish, and no further session of any assertion started after that. The assertion is not " +
				"evaluated until a later `start` selects its evaluator; that run resumes it at its first session that is " +
				"not recorded.";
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
		 * Returns the assertion as {@code `test` / `assertion`}.
		 *
		 * @return the name
		 */
		private String name()
		{
			return "`" + testId + "` / `" + assertionId + "`";
		}

		/**
		 * Returns the notice that says why the selection could not finish.
		 *
		 * @return the notice
		 */
		public String notice()
		{
			return "Evaluator selection for " + name() + " could not finish: " + cause + " The assertion is not " +
				"evaluated until a later `start` selects its evaluator; the sessions that already completed are kept, and " +
				"that run reads each one again only when its whole request is identical (the same assertion, rubric, " +
				"prompt, evidence and model).";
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
		// A refused session or verdict stops the sessions of every assertion, and other failures end only their own
		retireWritten(recorded);
		Pass pass = new Pass(contract, author, harnesses, project, file, recorded,
			new ParallelWindow(window, RefusedSessionException.class::isInstance));
		List<ParallelWindow.Work<Optional<IOException>>> work = new ArrayList<>(targets.size());
		for (int i = 0; i < targets.size(); ++i)
		{
			int index = i;
			work.add(() -> () -> pass.select(index, targets.get(index)));
		}
		List<Optional<IOException>> ends = new ParallelWindow(window).runAll(work);
		return result(pass.kept(), targets, ends, pass.ignored());
	}

	/**
	 * Retires the records of the sessions of each selection that a command wrote and that stopped before it retired
	 * them.
	 *
	 * @param recorded the selections that the campaign has recorded
	 * @throws IOException if the records cannot be read or retired
	 */
	private void retireWritten(List<RecordedSelection> recorded) throws IOException
	{
		Set<Path> assertions = new LinkedHashSet<>();
		for (RecordedSelection selection : recorded)
			assertions.add(Path.of(STAGING, selection.testId(), selection.assertionId()));
		for (Path part : assertions)
		{
			List<RecordedSelection> written = new SelectionFile(journal(part), json, replacer).read();
			// The records name the selections that a command was about to write, which it may have failed to write
			if (!written.isEmpty() && recorded.containsAll(written))
				clear(part);
		}
	}

	/**
	 * Returns the directory of the records of one assertion's sessions.
	 *
	 * @param part the assertion's directory below the campaign
	 * @return the directory, which may not exist
	 */
	private Path journal(Path part)
	{
		return heldStaging(part).resolve("sessions");
	}

	/**
	 * Returns the directory in which the selection of one assertion works on what no session of the development part may
	 * read.
	 *
	 * @param part the assertion's directory below the campaign
	 * @return the directory
	 */
	private Path heldStaging(Path part)
	{
		// Sessions of the development part are denied the held-out directory, so none of them can read the trials of
		// assertion certification that the records, the evidence files and the analyses of refused verdicts hold
		return FileCampaignStore.heldOutDirectory(directory.getParent(), campaignId).resolve(part);
	}

	/**
	 * Removes what the selection of one assertion left and retires the records of its sessions.
	 *
	 * @param part the assertion's directory below the campaign
	 * @throws IOException if a directory cannot be removed or renamed
	 */
	private void clear(Path part) throws IOException
	{
		TemporaryDirectories.deleteRecursively(heldStaging(part).resolve("scratch"));
		TemporaryDirectories.deleteRecursively(directory.resolve(part));
		retire(journal(part));
	}

	/**
	 * Tells the assertions whose selection could not finish from those that stopped because another one could not.
	 *
	 * @param selections every selection that the campaign has recorded after the run
	 * @param targets    the assertions that needed selection, in the order of the plan
	 * @param ends       why the selection of each target ended without finishing, or empty if it finished
	 * @param ignored    one notice for each assertion whose tuning store could not be read
	 * @return the result
	 */
	private static Result result(List<RecordedSelection> selections, List<Target> targets,
		List<Optional<IOException>> ends, List<String> ignored)
	{
		List<Unfinished> unfinished = new ArrayList<>();
		Map<IOException, Unfinished> byFailure = new IdentityHashMap<>();
		Map<Target, WindowStoppedException> halted = new LinkedHashMap<>();
		for (int i = 0; i < targets.size(); ++i)
		{
			Target target = targets.get(i);
			Optional<IOException> end = ends.get(i);
			if (end.isEmpty())
				continue;
			if (end.get() instanceof WindowStoppedException stop)
			{
				halted.put(target, stop);
				continue;
			}
			Unfinished item = new Unfinished(target.test().id(), target.assertion().id(), causeOf(end.get()));
			unfinished.add(item);
			byFailure.put(end.get(), item);
		}
		List<Stopped> stopped = new ArrayList<>();
		for (Map.Entry<Target, WindowStoppedException> entry : halted.entrySet())
		{
			Target target = entry.getKey();
			// The assertion whose refusal stopped the others threw it, unless a failure of its own came first
			Unfinished endedBy = byFailure.get(entry.getValue().getCause());
			if (endedBy == null && !unfinished.isEmpty())
				endedBy = unfinished.getFirst();
			if (endedBy == null)
			{
				unfinished.add(new Unfinished(target.test().id(), target.assertion().id(), causeOf(entry.getValue())));
				continue;
			}
			stopped.add(new Stopped(target.test().id(), target.assertion().id(), endedBy));
		}
		return new Result(selections, unfinished, stopped, ignored);
	}

	/**
	 * Returns why a selection could not finish.
	 *
	 * @param failure the failure that ended it
	 * @return the failure's message, or the name of its class if it has none
	 */
	private static String causeOf(IOException failure)
	{
		String cause = failure.getMessage();
		if (cause == null || cause.isBlank())
			return failure.getClass().getSimpleName();
		return cause;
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
		 * @return the failure that ended the selection before it finished, or empty if it finished
		 * @throws InterruptedException if the operation is interrupted
		 */
		private Optional<IOException> select(int index, Target target) throws InterruptedException
		{
			PromptTest test = target.test();
			Assertion assertion = target.assertion();
			try
			{
				Path stagedProject = staged();
				Path part = Path.of(STAGING, test.id(), assertion.id());
				List<RecordedSelection> selected = select(index, test, assertion, target.needed(), stagedProject, part);
				synchronized (lock)
				{
					finished.put(index, new Finished(target, selected));
					// A command that stops before it retires the records learns from them that the selection was written
					new SelectionFile(journal(part), json, replacer).write(selected);
					file.write(kept());
				}
				clear(part);
				return Optional.empty();
			}
			catch (IOException e)
			{
				return Optional.of(e);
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
		 * @param part      the assertion's directory below the campaign
		 * @return the selection of each harness in {@code needed}
		 * @throws IOException          if a session does not complete or the staging or the cache cannot be used
		 * @throws InterruptedException if the operation is interrupted
		 */
		private List<RecordedSelection> select(int index, PromptTest test, Assertion assertion, List<Harness> needed,
			Path project, Path part) throws IOException, InterruptedException
		{
			Path authorDirectory = recreate(directory.resolve(part).resolve("author"));
			Path scratch = recreate(heldStaging(part).resolve("scratch"));
			Path journal = journal(part);
			String requirementId = test.requirementId(assertion.id());
			Requirement requirement = contract.requirements().stream().filter(candidate -> candidate.id().equals(
				requirementId)).findFirst().orElseThrow();
			EvaluatedAssertion evaluated = new EvaluatedAssertion(assertion, requirement);
			List<TestCase> cases = contract.split().testCases(test, Part.DEVELOPMENT);
			// Without development test cases the assertion has no tuning identity, and no session of its selection can run
			if (cases.isEmpty())
				throw new IOException("The prompt test '" + test.id() + "' has no development test case");
			TuningIdentity tuning = TuningIdentity.of(test, evaluated, cases);
			SelectionStart start = new SelectionStart(json, replacer, journal, assertion.id(), tuning);
			Optional<TunedAssertionCache> stored = start.resolve(() -> currentCache(index, test, assertion.id(), tuning));
			List<SelectionHarness> requested = new ArrayList<>();
			Map<String, Harness> byName = new LinkedHashMap<>();
			for (Harness harness : needed)
			{
				SelectionHarness raw = harnesses.get(harness);
				requested.add(new SelectionHarness(raw.name(), raw.protocol(), raw.evaluator(), raw.tiers(),
					recorded(journal.resolve(raw.name()), start, raw.sessions()), raw.expander()));
				byName.put(raw.name(), harness);
			}
			TrialProfile authoring = contract.evaluator().profile();
			EvaluatorSelection selection = new EvaluatorSelection(json, authoring, contract.split(),
				recorded(journal.resolve("author"), start, author), requested, clock, sessions);
			Path analysed = Path.of(ANALYSES, test.id(), assertion.id());
			EvaluatorSelectionResult result = selection.select(test, evaluated, project, authorDirectory, scratch,
				stored, update ->
				{
					synchronized (lock)
					{
						start.tried(update.tried());
						tuningStore.write(test.id(), update, start.resumed());
					}
				}, directory.resolve(analysed), heldStaging(analysed));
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
			return selected;
		}

		/**
		 * Returns sessions that are recorded in a directory and that tell the selection's start when one of them completes,
		 * from which on a later command resumes the selection.
		 *
		 * @param records  the directory of the records
		 * @param start    the selection's start
		 * @param delegate runs the sessions that have no record
		 * @return the sessions
		 */
		private SelectionSessions recorded(Path records, SelectionStart start, SelectionSessions delegate)
		{
			return new RecordedSelectionSessions(json, replacer, records, request ->
			{
				SessionResult result = delegate.run(request);
				if (result instanceof SessionResult.Completed)
					start.used();
				return result;
			});
		}

		/**
		 * Returns the cache that a selection which starts now takes: the campaign's own cache, or else an earlier
		 * campaign's.
		 *
		 * @param index       the assertion's place in the plan
		 * @param test        the assertion's prompt test
		 * @param assertionId the assertion's identifier
		 * @param current     the assertion's current tuning identity
		 * @return empty if there is none
		 * @throws IOException if a cache cannot be used
		 */
		private Optional<TunedAssertionCache> currentCache(int index, PromptTest test, String assertionId,
			TuningIdentity current) throws IOException
		{
			Optional<TunedAssertionCache> stored = campaignCache(test, assertionId);
			if (stored.isEmpty())
				return earlierTuning(index, test, assertionId, current);
			return stored;
		}

		/**
		 * Returns the cache that the campaign's own store holds for an assertion.
		 *
		 * @param test        the assertion's prompt test
		 * @param assertionId the assertion's identifier
		 * @return empty if the store holds none
		 * @throws IOException if the store cannot be read
		 */
		private Optional<TunedAssertionCache> campaignCache(PromptTest test, String assertionId) throws IOException
		{
			synchronized (lock)
			{
				return Optional.ofNullable(store.readTunedAssertionCaches(campaignId, test.id()).get(assertionId));
			}
		}

		/**
		 * Returns the cache that an earlier campaign of the project left for an assertion that the campaign's own store has
		 * no cache for: of the project's tuning store and the calibration that the project delivered, the one that holds
		 * the assertion's current tuning identity, and when both do, the one whose entries were used later, whole and not
		 * merged. The tuning store wins a tie. A tuning store that cannot be read is ignored and said so in a notice.
		 *
		 * @param index       the assertion's place in the plan
		 * @param test        the assertion's prompt test
		 * @param assertionId the assertion's identifier
		 * @param current     the assertion's current tuning identity
		 * @return empty if neither holds the current identity
		 * @throws IOException if the delivered calibration cannot be read
		 */
		private Optional<TunedAssertionCache> earlierTuning(int index, PromptTest test, String assertionId,
			TuningIdentity current) throws IOException
		{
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

	/**
	 * Renames the records of a finished selection's sessions to a name that no later selection reads: the records stay
	 * for as long as the campaign does, and a later run for a changed assertion must not replay them.
	 *
	 * @param journal the directory of the records, which may not exist
	 * @throws IOException if the directory cannot be renamed
	 */
	private static void retire(Path journal) throws IOException
	{
		if (Files.notExists(journal))
			return;
		int number = 1;
		while (Files.exists(journal.resolveSibling("finished-" + number)))
			++number;
		Files.move(journal, journal.resolveSibling("finished-" + number), StandardCopyOption.ATOMIC_MOVE);
	}
}
