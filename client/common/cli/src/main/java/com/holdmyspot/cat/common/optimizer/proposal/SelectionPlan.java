package com.holdmyspot.cat.common.optimizer.proposal;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.common.optimizer.campaign.Applicability;
import com.holdmyspot.cat.common.optimizer.campaign.Harness;
import com.holdmyspot.cat.common.optimizer.contract.Assertion;
import com.holdmyspot.cat.common.optimizer.contract.AssertionEvaluatorTierResolution;
import com.holdmyspot.cat.common.optimizer.contract.Contract;
import com.holdmyspot.cat.common.optimizer.contract.EvaluatedAssertion;
import com.holdmyspot.cat.common.optimizer.contract.PromptTest;
import com.holdmyspot.cat.common.optimizer.contract.Part;
import com.holdmyspot.cat.common.optimizer.contract.Requirement;
import com.holdmyspot.cat.common.optimizer.contract.TestCase;
import com.holdmyspot.cat.common.optimizer.execution.PilotCheck;
import com.holdmyspot.cat.common.optimizer.execution.PilotChecks;
import com.holdmyspot.cat.common.optimizer.execution.TuningIdentity;
import com.holdmyspot.cat.common.optimizer.inventory.Sha256;
import com.holdmyspot.cat.common.optimizer.report.EnumNames;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;

/**
 * Which evaluated assertions of a proposal's contract keep the evaluator selection that earlier work recorded, and
 * which have none that is valid.
 * <p>
 * A selection is valid while the assertion's identity is the one that the selection recorded and the agent that it
 * certified still resolves to the recorded model and effort. An assertion whose selection is not valid gets selection
 * at the next confirmation, and nothing else starts selection for it.
 * <p>
 * <b>Thread Safety:</b> This class is immutable and thread-safe.
 *
 * @param valid   the selections that the contract records
 * @param stale   the recorded selections whose certification no longer holds because the assertion's identity changed
 *                or the certified agent resolves to another model or effort
 * @param pending the assertions that have no valid selection
 */
public record SelectionPlan(List<RecordedSelection> valid, List<RecordedSelection> stale, List<Pending> pending)
{
	/**
	 * The plan of a campaign that has no selection and no assertion to select for.
	 */
	public static final SelectionPlan NONE = new SelectionPlan(List.of(), List.of(), List.of());

	/**
	 * Resolves an assertion evaluator agent to the model and effort that its definition names.
	 */
	@FunctionalInterface
	public interface CurrentTiers
	{
		/**
		 * Resolves an agent.
		 *
		 * @param harness the harness whose agent to resolve
		 * @param agent   the agent's name
		 * @return the resolution, or empty if the harness defines no such agent or this cannot resolve it
		 * @throws IOException if the agent cannot be resolved
		 */
		Optional<AssertionEvaluatorTierResolution> resolve(Harness harness, String agent) throws IOException;
	}

	/**
	 * An evaluated assertion of one harness that has no valid selection.
	 *
	 * @param harness     the harness
	 * @param testId      the test's identifier
	 * @param assertionId the assertion's identifier
	 * @param reason      why the assertion has no valid selection
	 */
	public record Pending(Harness harness, String testId, String assertionId, String reason)
	{
		/**
		 * Creates a pending assertion.
		 *
		 * @param harness     the harness
		 * @param testId      the test's identifier
		 * @param assertionId the assertion's identifier
		 * @param reason      why the assertion has no valid selection
		 * @throws NullPointerException     if an argument is null
		 * @throws IllegalArgumentException if a text is blank
		 */
		public Pending
		{
			requireThat(harness, "harness").isNotNull();
			requireThat(testId, "testId").isNotBlank();
			requireThat(assertionId, "assertionId").isNotBlank();
			requireThat(reason, "reason").isNotBlank();
		}
	}

	/**
	 * Creates a plan.
	 *
	 * @param valid   the selections that the contract records
	 * @param stale   the recorded selections whose certification no longer holds
	 * @param pending the assertions that have no valid selection
	 * @throws NullPointerException if an argument is null
	 */
	public SelectionPlan
	{
		valid = List.copyOf(valid);
		stale = List.copyOf(stale);
		pending = List.copyOf(pending);
	}

	/**
	 * Returns the identity of an evaluated assertion: what a recorded selection must still match for its certification
	 * to hold. The identity covers the assertion's wording, its built-in tool with what a tool failure means, its
	 * evaluator reason, the requirement that it checks and its evidence scope, and what the tuning identity covers of the
	 * test's development test cases: their boundary classes and fixtures, with the workspace files when the evidence
	 * scope reads them.
	 *
	 * @param contract  the contract that holds the requirement
	 * @param test      the assertion's test
	 * @param assertion the assertion
	 * @return the identity
	 * @throws NullPointerException     if an argument is null
	 * @throws IllegalArgumentException if the test does not map the assertion to a requirement of the contract
	 */
	public static String identity(Contract contract, PromptTest test, Assertion assertion)
	{
		requireThat(contract, "contract").isNotNull();
		requireThat(test, "test").isNotNull();
		requireThat(assertion, "assertion").isNotNull();
		String requirementId = test.requirementId(assertion.id());
		Requirement requirement = contract.requirements().stream().
			filter(candidate -> candidate.id().equals(requirementId)).findFirst().orElseThrow(() ->
				new IllegalArgumentException("The contract has no requirement '" + requirementId + "'"));
		StringBuilder text = new StringBuilder().append(requirement.id()).append('\0').
			append(requirement.description()).append('\0').append(requirement.source()).append('\0').
			append(requirement.trigger());
		for (String behavior : requirement.behaviors())
			text.append('\0').append(behavior);
		EvaluatedAssertion evaluated = new EvaluatedAssertion(assertion, requirement);
		text.append('\0').append(EnumNames.lowerCase(evaluated.scope())).append('\0').append(assertion.statement());
		if (assertion.tool() != null)
		{
			text.append('\0').append(assertion.tool()).append('\0').
				append(EnumNames.lowerCase(assertion.onToolFailure()));
		}
		if (assertion.evaluatorReason() != null)
			text.append('\0').append(assertion.evaluatorReason());
		List<TestCase> cases = contract.split().testCases(test, Part.DEVELOPMENT);
		if (!cases.isEmpty())
		{
			// What the assertion tuning trials depend on besides the assertion itself
			TuningIdentity tuning = TuningIdentity.of(test, evaluated, cases);
			for (String boundaryClass : tuning.boundaryClasses())
				text.append('\0').append(boundaryClass);
			for (String fixture : tuning.fixtureDigests())
				text.append('\0').append(fixture);
		}
		return Sha256.of(text.toString().getBytes(UTF_8)).hex();
	}

	/**
	 * Decides, for each evaluated assertion of each harness, whether a recorded selection is still valid.
	 *
	 * @param contract the proposed contract
	 * @param harnesses the harnesses that evaluate the campaign's trials
	 * @param recorded the selections that earlier work recorded
	 * @param tiers resolves each agent now
	 * @return the plan
	 * @throws NullPointerException if an argument is null
	 * @throws IOException if an agent cannot be resolved
	 */
	public static SelectionPlan of(Contract contract, Collection<Harness> harnesses, List<RecordedSelection> recorded,
		CurrentTiers tiers) throws IOException
	{
		requireThat(contract, "contract").isNotNull();
		requireThat(harnesses, "harnesses").isNotNull();
		requireThat(recorded, "recorded").isNotNull();
		requireThat(tiers, "tiers").isNotNull();
		List<RecordedSelection> valid = new ArrayList<>();
		List<RecordedSelection> stale = new ArrayList<>();
		List<Pending> pending = new ArrayList<>();
		for (Harness harness : new LinkedHashSet<>(harnesses))
		{
			for (PromptTest test : contract.tests())
			{
				for (Assertion assertion : test.evaluatedAssertions())
				{
					Optional<RecordedSelection> recordedSelection = recorded.stream().
						filter(candidate -> candidate.harness() == harness && candidate.testId().equals(test.id()) &&
							candidate.assertionId().equals(assertion.id())).findFirst();
					if (recordedSelection.isEmpty())
					{
						pending.add(new Pending(harness, test.id(), assertion.id(),
							"no evaluator selection has run for it"));
						continue;
					}
					RecordedSelection selection = recordedSelection.get();
					if (!selection.identity().equals(identity(contract, test, assertion)))
					{
						stale.add(selection);
						pending.add(new Pending(harness, test.id(), assertion.id(),
							"the assertion changed since its evaluator selection ran"));
						continue;
					}
					if (Applicability.certificationStale(selection.resolution(),
						tiers.resolve(harness, selection.resolution().agent())))
					{
						stale.add(selection);
						pending.add(new Pending(harness, test.id(), assertion.id(), "the certified agent " +
							selection.resolution().agent() + " no longer resolves to the model and effort that it " +
							"was certified under"));
						continue;
					}
					valid.add(selection);
				}
			}
		}
		return new SelectionPlan(valid, stale, pending);
	}

	/**
	 * Returns the consistency checks that the guard pilot runs: for each valid selection whose certified evaluator is
	 * not the xhigh tier, the tier and the tuned text that it evaluates the assertion with. An assertion that the
	 * xhigh-tier evaluator decides has no check, because the pilot's own evaluator is that evaluator.
	 *
	 * @return the checks
	 */
	public PilotChecks pilotChecks()
	{
		List<PilotChecks.Entry> entries = new ArrayList<>();
		for (RecordedSelection selection : valid)
		{
			if (selection.isXhigh())
				continue;
			entries.add(new PilotChecks.Entry(selection.harness(), selection.testId(), selection.assertionId(),
				new PilotCheck(selection.resolution(), selection.tunedText())));
		}
		return PilotChecks.of(entries);
	}
}
