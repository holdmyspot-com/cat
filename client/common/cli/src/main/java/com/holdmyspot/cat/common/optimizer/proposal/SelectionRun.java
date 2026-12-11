package com.holdmyspot.cat.common.optimizer.proposal;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.FileReplacer;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.optimizer.campaign.Harness;
import com.holdmyspot.cat.common.optimizer.contract.Assertion;
import com.holdmyspot.cat.common.optimizer.contract.Contract;
import com.holdmyspot.cat.common.optimizer.contract.EvaluatedAssertion;
import com.holdmyspot.cat.common.optimizer.contract.PromptTest;
import com.holdmyspot.cat.common.optimizer.contract.Requirement;
import com.holdmyspot.cat.common.optimizer.contract.TrialProfile;
import com.holdmyspot.cat.common.optimizer.execution.EvaluatorSelection;
import com.holdmyspot.cat.common.optimizer.execution.EvaluatorSelectionResult;
import com.holdmyspot.cat.common.optimizer.execution.EvaluatorSelectionResult.HarnessSelection;
import com.holdmyspot.cat.common.optimizer.execution.RecordedSelectionSessions;
import com.holdmyspot.cat.common.optimizer.execution.SelectionHarness;
import com.holdmyspot.cat.common.optimizer.execution.SelectionSessions;
import com.holdmyspot.cat.common.optimizer.execution.TunedAssertionCache;
import com.holdmyspot.cat.common.optimizer.port.AssertionEvaluatorTiers;
import com.holdmyspot.cat.common.optimizer.store.CampaignStore;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Runs evaluator selection for the evaluated assertions of a campaign's contract that have no valid recorded selection.
 * An assertion whose recorded selection is valid keeps it and starts no session.
 * <p>
 * Each assertion works in its own staging directories below the campaign, and each of its sessions that completes is
 * recorded as soon as it ends, so a command that stopped part-way through an assertion repeats none of the sessions
 * that already ran. An assertion's selection and its tuned-assertion cache are stored when the assertion finishes. An
 * assertion that the campaign's store holds no cache for starts from the cache that the project delivered, if it
 * delivered one. An assertion whose selection cannot finish stays without a valid selection, so it is not evaluated
 * until a later run selects its evaluator, and the result says why. A harness that defines no assertion evaluator
 * agent cheaper than the xhigh agent has nothing to select among: its assertions record the xhigh evaluator with the
 * reason that selection exhausted its refinement, and start no session.
 * <p>
 * <b>Thread Safety:</b> This class is not thread-safe.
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
	private final DeliveredCalibration delivered;

	/**
	 * What a run recorded.
	 *
	 * @param selections every selection that the campaign has recorded after the run
	 * @param notices    one notice for each assertion whose selection could not finish
	 */
	public record Result(List<RecordedSelection> selections, List<String> notices)
	{
		/**
		 * Creates a result.
		 *
		 * @param selections every selection that the campaign has recorded after the run
		 * @param notices    one notice for each assertion whose selection could not finish
		 * @throws NullPointerException if any argument is null
		 */
		public Result
		{
			requireThat(selections, "selections").isNotNull();
			requireThat(notices, "notices").isNotNull();
			selections = List.copyOf(selections);
			notices = List.copyOf(notices);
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
	 * @throws NullPointerException if any argument is null
	 */
	public SelectionRun(JsonMapper json, FileReplacer replacer, Clock clock, CampaignStore store, String campaignId,
		Path directory)
	{
		this(json, replacer, clock, store, campaignId, directory, DeliveredCalibration.none());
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
	 * @param delivered  the caches that the project delivered, which an assertion starts from when the campaign's
	 *                   store holds none for it
	 * @throws NullPointerException if any argument is null
	 */
	public SelectionRun(JsonMapper json, FileReplacer replacer, Clock clock, CampaignStore store, String campaignId,
		Path directory, DeliveredCalibration delivered)
	{
		requireThat(json, "json").isNotNull();
		requireThat(replacer, "replacer").isNotNull();
		requireThat(clock, "clock").isNotNull();
		requireThat(store, "store").isNotNull();
		requireThat(campaignId, "campaignId").isNotBlank();
		requireThat(directory, "directory").isNotNull();
		requireThat(delivered, "delivered").isNotNull();
		this.json = json;
		this.replacer = replacer;
		this.clock = clock;
		this.store = store;
		this.campaignId = campaignId;
		this.directory = directory;
		this.delivered = delivered;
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
		// A selection that is stale stays recorded until a new one replaces it, so that it still says why it is stale
		List<RecordedSelection> kept = new ArrayList<>(recorded);
		List<String> notices = new ArrayList<>();
		Set<String> done = new LinkedHashSet<>();
		Path staged = null;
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
			try
			{
				List<Harness> choosing = new ArrayList<>();
				List<RecordedSelection> selected = new ArrayList<>();
				String identity = SelectionPlan.identity(contract, test, assertion);
				for (Harness harness : needed)
				{
					AssertionEvaluatorTiers harnessTiers = harnesses.get(harness).tiers();
					if (harnessTiers.definesCheaperAgents())
						choosing.add(harness);
					else
						selected.add(xhighOnly(harness, test, assertion, identity, harnessTiers));
				}
				if (!choosing.isEmpty())
				{
					if (staged == null)
						staged = project.stage();
					selected.addAll(select(contract, test, assertion, author, harnesses, choosing, staged));
				}
				kept.removeIf(old -> old.testId().equals(test.id()) && old.assertionId().equals(assertion.id()) &&
					needed.contains(old.harness()));
				kept.addAll(selected);
				file.write(kept);
			}
			catch (IOException e)
			{
				notices.add("Evaluator selection for `" + test.id() + "` / `" + assertion.id() + "` could not " +
					"finish: " + e.getMessage() + " The assertion is not evaluated until a later `start` selects " +
					"its evaluator; the sessions that already completed are kept, so that run repeats none of them.");
			}
		}
		return new Result(kept, notices);
	}

	/**
	 * Records the xhigh evaluator for an assertion in a harness that defines no cheaper agent, with the text that the
	 * user wrote, and that no tier was tried. The record keeps that fact when the harness later defines a cheaper
	 * agent.
	 *
	 * @param harness   the harness
	 * @param test      the assertion's prompt test
	 * @param assertion the assertion
	 * @param identity  the assertion's identity
	 * @param tiers     the harness's agents
	 * @return the harness's selection
	 * @throws IOException          if the harness defines no xhigh agent
	 * @throws InterruptedException if the thread is interrupted while the agent resolves
	 */
	private static RecordedSelection xhighOnly(Harness harness, PromptTest test, Assertion assertion, String identity,
		AssertionEvaluatorTiers tiers) throws IOException, InterruptedException
	{
		return new RecordedSelection(harness, test.id(), assertion.id(), identity, assertion.statement(),
			tiers.xhigh(), EvaluatorSelection.NO_CHEAPER_TIER_PASSED, assertion.statement(), List.of(), List.of(),
			List.of(), List.of(), RecordedValidation.NONE, true);
	}

	/**
	 * Selects the evaluator of one assertion in the harnesses that need it, and stores the selection and the
	 * assertion's cache.
	 *
	 * @param contract  the proposed contract
	 * @param test      the assertion's prompt test
	 * @param assertion the assertion
	 * @param author    runs the contract author's sessions
	 * @param harnesses what runs each requested harness's evaluator sessions
	 * @param needed    the harnesses whose selection is not valid
	 * @param project   the staged project
	 * @return the selection of each harness in {@code needed}
	 * @throws IOException          if a session does not complete or the staging or the cache cannot be used
	 * @throws InterruptedException if the operation is interrupted
	 */
	private List<RecordedSelection> select(Contract contract, PromptTest test, Assertion assertion,
		SelectionSessions author, Map<Harness, SelectionHarness> harnesses, List<Harness> needed, Path project)
		throws IOException, InterruptedException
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
			new RecordedSelectionSessions(json, replacer, journal.resolve("author"), author), requested, clock);
		Optional<TunedAssertionCache> stored = Optional.ofNullable(
			store.readTunedAssertionCaches(campaignId, test.id()).get(assertion.id()));
		if (stored.isEmpty())
			stored = delivered.read(test.id(), assertion.id());
		EvaluatorSelectionResult result = selection.select(test, new EvaluatedAssertion(assertion, requirement),
			project, authorDirectory, scratch, stored);
		String identity = SelectionPlan.identity(contract, test, assertion);
		List<RecordedSelection> selected = new ArrayList<>();
		for (HarnessSelection harnessSelection : result.harnesses())
		{
			selected.add(RecordedSelection.of(test.id(), assertion.id(), identity, assertion.statement(),
				harnessSelection, List.of()));
		}
		store.writeTunedAssertionCache(campaignId, test.id(), result.cache());
		// The selection is complete, so a later run for a changed assertion must not replay these sessions
		TemporaryDirectories.deleteRecursively(staging);
		return selected;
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
