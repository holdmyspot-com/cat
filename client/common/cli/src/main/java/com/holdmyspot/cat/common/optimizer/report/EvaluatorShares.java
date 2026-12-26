package com.holdmyspot.cat.common.optimizer.report;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.campaign.Harness;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

/**
 * How much of one harness's evaluation the xhigh-tier evaluator does, by reason.
 * <p>
 * A harness in which the xhigh-tier evaluator decides any evaluated assertion gets a warning. Neither a share nor the
 * warning pauses or stops a campaign.
 * <p>
 * <b>Thread Safety:</b> This class is immutable and thread-safe.
 *
 * @param harness the harness
 * @param assertions the evaluated assertions
 * @param xhighAssertions the evaluated assertions that the xhigh-tier evaluator decides
 * @param assertionReasons the xhigh-tier evaluator's assertions by the reason that they fell back to it
 * @param sessions the evaluator sessions that the harness started
 * @param xhighSessions the evaluator sessions that ran under the xhigh-tier evaluator agent
 * @param sessionsWithoutAgent the evaluator sessions whose records name no agent
 * @param sessionStages the xhigh-tier evaluator's sessions by the label of the stage that started each, because a
 *   session's record names a stage and no reason
 */
public record EvaluatorShares(Harness harness, int assertions, int xhighAssertions,
	Map<String, Integer> assertionReasons, int sessions, int xhighSessions, int sessionsWithoutAgent,
	Map<String, Integer> sessionStages)
{
	/**
	 * Creates the shares of a harness.
	 *
	 * @param harness the harness
	 * @param assertions the evaluated assertions
	 * @param xhighAssertions the evaluated assertions that the xhigh-tier evaluator decides
	 * @param assertionReasons the xhigh-tier evaluator's assertions by reason
	 * @param sessions the evaluator sessions that the harness started
	 * @param xhighSessions the evaluator sessions that ran under the xhigh-tier evaluator agent
	 * @param sessionsWithoutAgent the evaluator sessions whose records name no agent
	 * @param sessionStages the xhigh-tier evaluator's sessions by the label of the stage that started each, because a
 *   session's record names a stage and no reason
	 * @throws NullPointerException if any argument is null
	 * @throws IllegalArgumentException if a count is negative or exceeds the count that contains it
	 */
	public EvaluatorShares
	{
		requireThat(harness, "harness").isNotNull();
		requireThat(assertions, "assertions").isNotNegative();
		requireThat(xhighAssertions, "xhighAssertions").isNotNegative().isLessThanOrEqualTo(assertions);
		requireThat(assertionReasons, "assertionReasons").isNotNull();
		requireThat(sessions, "sessions").isNotNegative();
		requireThat(xhighSessions, "xhighSessions").isNotNegative();
		requireThat(sessionsWithoutAgent, "sessionsWithoutAgent").isNotNegative();
		requireThat(xhighSessions + sessionsWithoutAgent, "classifiedSessions").isLessThanOrEqualTo(sessions);
		requireThat(sessionStages, "sessionStages").isNotNull();
		assertionReasons = Collections.unmodifiableMap(new TreeMap<>(assertionReasons));
		sessionStages = Collections.unmodifiableMap(new TreeMap<>(sessionStages));
	}

	/**
	 * Returns the line that states the share of assertions.
	 *
	 * @return the line, without indentation
	 */
	String assertionLine()
	{
		String line = harness.commandName() + ": " + xhighAssertions + " of " + assertions +
			" evaluated assertions (" + percent(xhighAssertions, assertions) + ") use the xhigh-tier evaluator";
		return line + counts(xhighAssertions, assertionReasons, "");
	}

	/**
	 * Returns the warning about the evaluated assertions of the harness that the xhigh-tier evaluator decides, which
	 * names the harness and their number.
	 *
	 * @return the warning, or empty if the xhigh-tier evaluator decides none of them
	 */
	Optional<String> warning()
	{
		if (xhighAssertions == 0)
			return Optional.empty();
		String subject = xhighAssertions + " evaluated assertions in " + harness.commandName() + " use";
		if (xhighAssertions == 1)
			subject = "1 evaluated assertion in " + harness.commandName() + " uses";
		return Optional.of(subject + " the xhigh-tier evaluator");
	}

	/**
	 * Returns the line that states the share of sessions.
	 *
	 * @return the line, without indentation
	 */
	String sessionLine()
	{
		StringBuilder line = new StringBuilder(harness.commandName());
		line.append(": ").append(xhighSessions).append(" of ").append(sessions).append(" evaluator sessions (").
			append(percent(xhighSessions, sessions)).append(") ran on the xhigh-tier evaluator").
			append(counts(xhighSessions, sessionStages, " (by the stage that started them)"));
		if (sessionsWithoutAgent == 1)
			line.append("; 1 session without an agent");
		else if (sessionsWithoutAgent > 1)
			line.append("; ").append(sessionsWithoutAgent).append(" sessions without an agent");
		return line.toString();
	}

	/**
	 * Returns the text that divides a count by reason or stage.
	 *
	 * @param count the count that the parts divide
	 * @param parts the count of each reason or stage, in the order to show them
	 * @param note the text that says what the parts are, which follows the count and precedes the colon
	 * @return the empty text if the count is zero, otherwise the note, a colon and the parts
	 */
	private static String counts(int count, Map<String, Integer> parts, String note)
	{
		if (count == 0)
			return "";
		List<String> texts = new ArrayList<>();
		for (Map.Entry<String, Integer> entry : parts.entrySet())
			texts.add(entry.getKey() + " " + entry.getValue());
		return note + ": " + String.join(", ", texts);
	}

	/**
	 * Formats a share.
	 *
	 * @param part the part
	 * @param whole the whole
	 * @return the percentage of the whole, with one decimal
	 */
	private static String percent(int part, int whole)
	{
		return String.format(Locale.ROOT, "%.1f%%", 100.0 * part / whole);
	}
}
