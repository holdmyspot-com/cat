package com.holdmyspot.cat.common.optimizer.cli;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.campaign.Campaign;
import com.holdmyspot.cat.common.optimizer.campaign.Harness;
import com.holdmyspot.cat.common.optimizer.contract.AssertionEvaluatorTierResolution;
import com.holdmyspot.cat.common.optimizer.report.EvaluatorReport;
import com.holdmyspot.cat.common.optimizer.report.EvaluatorSettingEntry;
import com.holdmyspot.cat.common.optimizer.report.ReportEvidence;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Builds the refusal of a confirmed campaign that has an evaluated assertion with no valid evaluator setting.
 * <p>
 * <b>Thread Safety:</b> This class is immutable and thread-safe.
 */
public final class EvaluatorSettingRefusal
{
	/**
	 * The number of assertions that the message names. It counts the others.
	 */
	private static final int NAMED_ASSERTIONS = 3;

	/**
	 * Prevents instantiation.
	 */
	private EvaluatorSettingRefusal()
	{
	}

	/**
	 * Returns the message that refuses a confirmed campaign whose evaluated assertion of a requested harness has no
	 * valid evaluator setting, to the session that owns the campaign, which can run the choices that it offers.
	 *
	 * @param campaign the campaign, which has a confirmed contract
	 * @param current what each evaluator agent resolves to now, by harness and agent name, without an agent that no
	 *   longer exists; a harness that cannot be resolved, such as a peer that has no installed artifact, is absent and
	 *   its settings are not judged stale
	 * @return the message, or empty if every evaluated assertion of every requested harness has a setting that holds
	 * @throws NullPointerException if any argument is null
	 */
	public static Optional<String> message(Campaign campaign,
		Map<Harness, Map<String, AssertionEvaluatorTierResolution>> current)
	{
		return refusal(campaign, current, "Either run");
	}

	/**
	 * Returns the message that refuses a confirmed campaign whose evaluated assertion of a requested harness has no
	 * valid evaluator setting, to a session that does not own the campaign. It offers the same choices and says that
	 * only the owner can run them.
	 *
	 * @param campaign the campaign, which has a confirmed contract
	 * @param current what each evaluator agent resolves to now, by harness and agent name, without an agent that no
	 *   longer exists; a harness that cannot be resolved, such as a peer that has no installed artifact, is absent and
	 *   its settings are not judged stale
	 * @param owner the sentences that say who owns the campaign and where to run its choices
	 * @return the message, or empty if every evaluated assertion of every requested harness has a setting that holds
	 * @throws NullPointerException if any argument is null
	 * @throws IllegalArgumentException if {@code owner} is blank
	 */
	public static Optional<String> message(Campaign campaign,
		Map<Harness, Map<String, AssertionEvaluatorTierResolution>> current, String owner)
	{
		requireThat(owner, "owner").isNotBlank();
		return refusal(campaign, current, "The campaign's owner can run").map(message -> message +
			" This session cannot run them. " + owner);
	}

	/**
	 * Returns the message that refuses a campaign.
	 *
	 * @param campaign the campaign, which has a confirmed contract
	 * @param current what each evaluator agent resolves to now
	 * @param offer the words that introduce the choices
	 * @return the message, or empty if every evaluated assertion of every requested harness has a setting that holds
	 * @throws NullPointerException if any argument is null
	 */
	private static Optional<String> refusal(Campaign campaign,
		Map<Harness, Map<String, AssertionEvaluatorTierResolution>> current, String offer)
	{
		requireThat(campaign, "campaign").isNotNull();
		requireThat(current, "current").isNotNull();
		EvaluatorReport report = EvaluatorReport.of(campaign, ReportEvidence.NONE.withCurrentEvaluators(current));
		List<EvaluatorSettingEntry> unevaluated = report.settings().stream().filter(entry -> !entry.evaluated()).
			toList();
		if (unevaluated.isEmpty())
			return Optional.empty();
		String id = campaign.header().id();
		List<String> named = new ArrayList<>();
		for (EvaluatorSettingEntry entry : unevaluated.stream().limit(NAMED_ASSERTIONS).toList())
		{
			named.add(entry.test() + " / " + entry.assertion() + " in " + entry.harness().commandName() + ": " +
				cause(entry));
		}
		int others = unevaluated.size() - named.size();
		if (others > 0)
			named.add("and " + others + " more");
		String count;
		if (unevaluated.size() == 1)
			count = "1 evaluated assertion has";
		else
			count = unevaluated.size() + " evaluated assertions have";
		return Optional.of("Campaign " + id + " cannot run, because " + count + " no valid evaluator setting: " +
			String.join("; ", named) + ". CAT does not evaluate an assertion that has no valid evaluator setting. " +
			offer + " `request-changes " + id + " <feedback>`, whose revision runs evaluator selection for each " +
			"assertion that has no valid setting, and then `approve " + id + " <proposal ID>` with the ID on the " +
			"revised proposal's first line, which records the selection; or " +
			"`stop " + id + "` to end the campaign. After `stop`, `start` begins a new campaign only for another " +
			"goal, other extra permissions or another set of harnesses.");
	}

	/**
	 * Returns why an assertion has no valid evaluator setting.
	 *
	 * @param entry the assertion's entry in the evaluator report
	 * @return the cause
	 */
	private static String cause(EvaluatorSettingEntry entry)
	{
		if (entry.stale() != null)
			return "the setting is stale, because " + entry.stale() + ", so evaluator selection must run again for it";
		return "no evaluator setting is recorded for it, so evaluator selection has not run for it";
	}
}
