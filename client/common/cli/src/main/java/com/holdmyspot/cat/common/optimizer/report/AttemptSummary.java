package com.holdmyspot.cat.common.optimizer.report;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.campaign.Applicability;
import com.holdmyspot.cat.common.optimizer.campaign.PromptCertificationParameter;
import com.holdmyspot.cat.common.optimizer.campaign.MeasurementCondition;

import java.util.ArrayList;
import java.util.List;

/**
 * One prompt certification attempt's outcome and whether it still describes the current prompt system and conditions.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 *
 * @param index the prompt certification index
 * @param outcome the attempt's outcome label, or {@code null} while it runs
 * @param historical {@code true} if CAT knows of a material change since the attempt measured its candidate
 * @param changed the names of the changed conditions, including {@code PROMPT_CONTENT} if the snapshot differs,
 *   followed by the names of the prompt certification parameters whose recorded value does not imply their current
 *   value
 * @param unchecked the conditions that the attempt recorded but the current conditions do not
 * @param undecided the cells that ended an inconclusive attempt, each out of reach or at its cap with its counts,
 *   empty for any other attempt
 */
public record AttemptSummary(int index, String outcome, boolean historical, List<String> changed,
	List<MeasurementCondition> unchecked, List<String> undecided)
{
	/**
	 * Creates a summary.
	 *
	 * @param index the prompt certification index
	 * @param outcome the attempt's outcome label, or {@code null} while it runs
	 * @param historical {@code true} if CAT knows of a material change since the attempt measured its candidate
	 * @param changed the names of the changed conditions and prompt certification parameters
	 * @param unchecked the conditions that the attempt recorded but the current conditions do not
	 * @param undecided the cells that ended an inconclusive attempt, each out of reach or at its cap with its counts,
	 *   empty for any other attempt
	 * @throws NullPointerException if {@code changed}, {@code unchecked} or {@code undecided} are null
	 * @throws IllegalArgumentException if {@code index} is not positive
	 */
	public AttemptSummary
	{
		requireThat(index, "index").isPositive();
		requireThat(changed, "changed").isNotNull();
		requireThat(unchecked, "unchecked").isNotNull();
		requireThat(undecided, "undecided").isNotNull();
		changed = List.copyOf(changed);
		unchecked = List.copyOf(unchecked);
		undecided = List.copyOf(undecided);
	}

	/**
	 * Summarizes a prompt certification attempt.
	 *
	 * @param index the prompt certification index
	 * @param outcome the attempt's outcome label, or {@code null} while it runs
	 * @param applicability whether the attempt applies to the current prompt system and conditions
	 * @param undecided the cells that ended an inconclusive attempt, each out of reach or at its cap with its counts,
	 *   empty for any other attempt
	 * @return the summary
	 * @throws NullPointerException if {@code applicability} or {@code undecided} are null
	 * @throws IllegalArgumentException if {@code index} is not positive
	 */
	public static AttemptSummary of(int index, String outcome, Applicability applicability, List<String> undecided)
	{
		requireThat(applicability, "applicability").isNotNull();
		List<String> changed = new ArrayList<>();
		if (applicability.promptContentChanged())
			changed.add("prompt_content");
		for (MeasurementCondition condition : applicability.changed())
			changed.add(EnumNames.lowerCase(condition));
		for (PromptCertificationParameter parameter : applicability.parameters())
			changed.add(EnumNames.lowerCase(parameter));
		return new AttemptSummary(index, outcome, applicability.status() == Applicability.Status.HISTORICAL, changed,
			applicability.unchecked(), undecided);
	}
}
