package com.holdmyspot.cat.common.optimizer.cli.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.campaign.Campaign;
import com.holdmyspot.cat.common.runner.policy.ExtraPermissions;
import com.holdmyspot.cat.common.optimizer.campaign.Harness;
import com.holdmyspot.cat.common.optimizer.campaign.Header;
import com.holdmyspot.cat.common.optimizer.campaign.Lifecycle;
import com.holdmyspot.cat.common.optimizer.campaign.test.Builder;
import com.holdmyspot.cat.common.optimizer.cli.EvaluatorSettingRefusal;
import com.holdmyspot.cat.common.optimizer.contract.Assertion;
import com.holdmyspot.cat.common.optimizer.contract.AssertionEvaluatorSetting;
import com.holdmyspot.cat.common.optimizer.contract.AssertionEvaluatorTierResolution;
import com.holdmyspot.cat.common.optimizer.contract.Contract;
import com.holdmyspot.cat.common.optimizer.contract.PromptTest;
import com.holdmyspot.cat.common.optimizer.contract.test.ContractFixtures;
import com.holdmyspot.cat.common.optimizer.port.AssertionEvaluatorTiers;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.testng.annotations.Test;

/**
 * Tests {@link EvaluatorSettingRefusal}.
 */
public final class EvaluatorSettingRefusalTest
{
	private static final AssertionEvaluatorTierResolution XHIGH =
		new AssertionEvaluatorTierResolution(AssertionEvaluatorTiers.XHIGH_AGENT, "xhigh-model", "high");
	private static final AssertionEvaluatorTierResolution LOW =
		new AssertionEvaluatorTierResolution("assertion-evaluator-low", "low-model", "low");

	/**
	 * Verifies that a campaign whose every evaluated assertion has a setting that still holds is not refused.
	 */
	@Test
	public void noProblemWhenEverySettingHolds()
	{
		// Requirement: R-L32
		Campaign campaign = campaign(Set.of(Harness.CLAUDE), settings(Set.of(Harness.CLAUDE), XHIGH));

		Optional<String> message = EvaluatorSettingRefusal.message(campaign,
			Map.of(Harness.CLAUDE, Map.of(XHIGH.agent(), XHIGH)));

		requireThat(message, "message").isEqualTo(Optional.empty());
	}

	/**
	 * Verifies that an assertion with no recorded setting is named with its test, its harness and the fact that
	 * evaluator selection has not run for it, and that the message never says that evaluator selection runs again.
	 */
	@Test
	public void missingSettingIsNamed()
	{
		// Requirement: R-L32
		List<AssertionEvaluatorSetting> all = settings(Set.of(Harness.CLAUDE), XHIGH);
		AssertionEvaluatorSetting dropped = all.getFirst();
		Campaign campaign = campaign(Set.of(Harness.CLAUDE), all.subList(1, all.size()));

		String message = EvaluatorSettingRefusal.message(campaign,
			Map.of(Harness.CLAUDE, Map.of(XHIGH.agent(), XHIGH))).orElseThrow();

		requireThat(message, "message").contains("campaign-1").
			contains(dropped.testId() + " / " + dropped.assertionId() + " in claude: no evaluator setting is " +
				"recorded for it, so evaluator selection has not run for it").
			doesNotContain("again").doesNotContain("more");
	}

	/**
	 * Verifies that the message names the choices that CAT offers for a confirmed campaign: {@code request-changes},
	 * whose revision runs evaluator selection and after which {@code approve} records it, and {@code stop}.
	 */
	@Test
	public void messageNamesTheChoicesThatCatOffers()
	{
		// Requirement: R-L32
		Campaign campaign = campaign(Set.of(Harness.CLAUDE), List.of());

		String message = EvaluatorSettingRefusal.message(campaign, Map.of()).orElseThrow();

		requireThat(message, "message").contains("CAT does not evaluate an assertion that has no valid evaluator " +
			"setting").
			contains("`request-changes campaign-1 <feedback>`").contains("runs evaluator selection").
			contains("`approve campaign-1 <proposal ID>`").contains("`stop campaign-1`").doesNotContain("confirmed again");
	}

	/**
	 * Verifies that the message to a session that does not own the campaign offers the same choices, says that this
	 * session cannot run them, and gives the sentences that say where the owner runs them.
	 */
	@Test
	public void messageToNonOwnerSaysWhereToRun()
	{
		// Requirement: R-L25
		Campaign campaign = campaign(Set.of(Harness.CLAUDE), List.of());

		String message = EvaluatorSettingRefusal.message(campaign, Map.of(),
			"Resume claude session 1234 with `claude --resume 1234`.").orElseThrow();

		requireThat(message, "message").contains("no valid evaluator setting").
			contains("The campaign's owner can run `request-changes campaign-1 <feedback>`").
			contains("`approve campaign-1 <proposal ID>`").contains("`stop campaign-1`").
			contains("This session cannot run them. Resume claude session 1234 with `claude --resume 1234`.").
			doesNotContain("Either run");
	}

	/**
	 * Verifies that a setting whose agent now resolves to another model or effort is named with that cause.
	 */
	@Test
	public void changedAgentIsNamed()
	{
		// Requirement: R-L32
		Campaign campaign = campaign(Set.of(Harness.CLAUDE), settings(Set.of(Harness.CLAUDE), LOW));
		AssertionEvaluatorTierResolution now = new AssertionEvaluatorTierResolution(LOW.agent(), "low-model-2", "low");

		String message = EvaluatorSettingRefusal.message(campaign,
			Map.of(Harness.CLAUDE, Map.of(LOW.agent(), now))).orElseThrow();

		requireThat(message, "message").contains("in claude: the setting is stale, because assertion-evaluator-low " +
			"now resolves to low-model-2 at low effort, not low-model at low effort, so evaluator selection must run " +
			"again for it");
	}

	/**
	 * Verifies that a setting whose agent no longer exists is named with that cause.
	 */
	@Test
	public void goneAgentIsNamed()
	{
		// Requirement: R-L32
		Campaign campaign = campaign(Set.of(Harness.CLAUDE), settings(Set.of(Harness.CLAUDE), LOW));

		String message = EvaluatorSettingRefusal.message(campaign, Map.of(Harness.CLAUDE, Map.of())).orElseThrow();

		requireThat(message, "message").contains("in claude: the setting is stale, because " +
			"assertion-evaluator-low no longer exists in claude, so evaluator selection must run again for it");
	}

	/**
	 * Verifies that the message names the first three assertions and counts the others.
	 */
	@Test
	public void namesTheFirstThreeAndCountsTheOthers()
	{
		// Requirement: R-L32
		Set<Harness> harnesses = Set.of(Harness.CLAUDE, Harness.CODEX);
		Campaign campaign = campaign(harnesses, List.of());
		int evaluated = 0;
		for (PromptTest test : campaign.contract().tests())
			evaluated += test.evaluatedAssertions().size();
		int problems = evaluated * harnesses.size();
		requireThat(problems, "problems").isGreaterThan(3);

		String message = EvaluatorSettingRefusal.message(campaign, Map.of()).orElseThrow();

		int listed = 0;
		for (PromptTest test : campaign.contract().tests())
		{
			for (Assertion assertion : test.evaluatedAssertions())
			{
				for (Harness harness : harnesses)
				{
					if (message.contains(test.id() + " / " + assertion.id() + " in " + harness.commandName() + ": "))
						++listed;
				}
			}
		}
		requireThat(listed, "listed").isEqualTo(3);
		requireThat(message, "message").contains(problems + " evaluated assertions have no valid evaluator setting").
			contains("and " + (problems - 3) + " more");
	}

	/**
	 * Verifies that a harness whose agents cannot be resolved is not judged stale, while an assertion that records no
	 * setting in it is still named.
	 */
	@Test
	public void unresolvedHarnessHasNoStaleSetting()
	{
		// Requirement: R-L32
		Set<Harness> harnesses = Set.of(Harness.CLAUDE, Harness.CODEX);
		List<AssertionEvaluatorSetting> all = settings(harnesses, XHIGH);
		Campaign recorded = campaign(harnesses, all);

		requireThat(EvaluatorSettingRefusal.message(recorded, Map.of(Harness.CLAUDE, Map.of(XHIGH.agent(), XHIGH))),
			"recorded").isEqualTo(Optional.empty());

		List<AssertionEvaluatorSetting> withoutCodex = new ArrayList<>(all);
		withoutCodex.removeIf(setting -> setting.harness() == Harness.CODEX);
		Campaign missing = campaign(harnesses, withoutCodex);

		String message = EvaluatorSettingRefusal.message(missing,
			Map.of(Harness.CLAUDE, Map.of(XHIGH.agent(), XHIGH))).orElseThrow();

		requireThat(message, "message").contains("in codex: no evaluator setting is recorded for it").
			doesNotContain("in claude:");
	}

	/**
	 * Returns a confirmed, active campaign.
	 *
	 * @param harnesses the harnesses that evaluate the target
	 * @param settings the evaluator settings that its contract records
	 * @return the campaign
	 */
	private static Campaign campaign(Set<Harness> harnesses, List<AssertionEvaluatorSetting> settings)
	{
		Header header = new Header("campaign-1", Path.of("/project").toAbsolutePath(),
			Path.of("/project/CLAUDE.md").toAbsolutePath(), Harness.CLAUDE, Lifecycle.ACTIVE, null,
			ExtraPermissions.NONE, harnesses);
		Contract contract = ContractFixtures.withEvaluatorSettings(ContractFixtures.contract(), settings);
		return new Builder().withoutEvaluatorSettings().header(header).confirmed(contract, 1).build();
	}

	/**
	 * Returns a setting for every evaluated assertion of the fixture contract in each harness.
	 *
	 * @param harnesses the harnesses
	 * @param resolution the evaluator that each setting records
	 * @return the settings
	 */
	private static List<AssertionEvaluatorSetting> settings(Set<Harness> harnesses,
		AssertionEvaluatorTierResolution resolution)
	{
		String reason = null;
		if (resolution.agent().equals(AssertionEvaluatorTiers.XHIGH_AGENT))
			reason = "no_cheaper_tier_passed";
		List<AssertionEvaluatorSetting> settings = new ArrayList<>();
		for (Harness harness : List.of(Harness.CLAUDE, Harness.CODEX))
		{
			if (!harnesses.contains(harness))
				continue;
			for (PromptTest test : ContractFixtures.contract().tests())
			{
				for (Assertion assertion : test.evaluatedAssertions())
				{
					settings.add(new AssertionEvaluatorSetting(harness, test.id(), assertion.id(), resolution, reason));
				}
			}
		}
		return settings;
	}
}
