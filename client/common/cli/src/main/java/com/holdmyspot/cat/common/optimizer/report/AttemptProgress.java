package com.holdmyspot.cat.common.optimizer.report;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.campaign.AttemptResult;
import com.holdmyspot.cat.common.optimizer.campaign.ApproachAssignment;
import com.holdmyspot.cat.common.optimizer.campaign.AttemptSelection;
import com.holdmyspot.cat.common.optimizer.campaign.PromptAuthorAttempt;
import com.holdmyspot.cat.common.optimizer.campaign.Campaign;
import com.holdmyspot.cat.common.optimizer.campaign.Promotion;
import com.holdmyspot.cat.common.optimizer.campaign.Round;
import com.holdmyspot.cat.common.optimizer.inventory.Sha256;

import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * One reserved prompt author's original promotion progress, retained after winner minimality.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 *
 * @param round the round's position in the campaign, starting at one
 * @param number the prompt author's launch-order attempt number
 * @param working the starting working snapshot
 * @param cell the representative addressed cell
 * @param snapshot the original prompt author snapshot, or {@code null} before the prompt author submits
 * @param passingReplays the attempt's own passing promotion replays, excluding the working candidate's replays
 * @param totalReplays the attempt's own planned promotion replays while it is pending, or its own replays that ran once
 *   it is decided, excluding the working candidate's replays
 * @param accepted indicates whether promotion accepted the attempt, or {@code null} while pending
 * @param rejectedEarly indicates whether the attempt was rejected before all of its planned replays ran
 * @param winner indicates whether this attempt was selected for minimality
 * @param assignment the editing approach and the origin of its round's order
 */
public record AttemptProgress(int round, int number, Sha256 working, String cell, Sha256 snapshot,
	long passingReplays, long totalReplays, Boolean accepted, boolean rejectedEarly, boolean winner,
	ApproachAssignment assignment)
{
	/**
	 * Creates an attempt's status.
	 *
	 * @param round the round's position in the campaign
	 * @param number the attempt identity
	 * @param working the starting snapshot
	 * @param cell the addressed cell
	 * @param snapshot the original snapshot, or {@code null} before submission
	 * @param passingReplays passing promotion replays
	 * @param totalReplays planned or run promotion replays
	 * @param accepted the promotion decision, or {@code null} while pending
	 * @param rejectedEarly whether the attempt was rejected before all of its planned replays ran
	 * @param winner whether this attempt won
	 * @param assignment the durable editing approach and order origin
	 * @throws NullPointerException if working or cell is null
	 * @throws IllegalArgumentException if a position, number or count is invalid, a winner is not accepted, or an
	 *   attempt rejected early is not rejected
	 */
	public AttemptProgress
	{
		requireThat(round, "round").isPositive();
		requireThat(number, "number").isGreaterThanOrEqualTo(round);
		requireThat(working, "working").isNotNull();
		requireThat(cell, "cell").isNotBlank();
		requireThat(assignment, "assignment").isNotNull();
		requireThat(passingReplays, "passingReplays").isNotNegative();
		requireThat(totalReplays, "totalReplays").isGreaterThanOrEqualTo(passingReplays);
		if (winner)
			requireThat(Boolean.TRUE.equals(accepted), "accepted").isTrue();
		if (rejectedEarly)
			requireThat(Boolean.FALSE.equals(accepted), "accepted").isTrue();
	}

	/**
	 * Collects retained results and unfinished reservations in launch order. Retained results take precedence over
	 * reductions so minimality cannot replace an original attempt's promotion totals.
	 *
	 * @param campaign the campaign
	 * @return the attempt statuses
	 * @throws NullPointerException if campaign is null
	 */
	public static List<AttemptProgress> of(Campaign campaign)
	{
		requireThat(campaign, "campaign").isNotNull();
		Map<Integer, Integer> roundPositions = roundPositions(campaign);
		Map<Integer, AttemptProgress> progress = new TreeMap<>();
		for (AttemptResult result : campaign.optimization().attempts())
		{
			progress.put(result.number(), new AttemptProgress(roundPositions.get(result.round()), result.number(),
				result.working(), result.cell(), result.snapshot(), result.passingReplays(), result.totalReplays(),
				result.accepted(), result.rejectedEarly(), result.winner(),
				campaign.optimization().approach(result.number(), result.cell())));
		}
		Round round = campaign.development().round();
		if (round != null)
		{
			for (Map.Entry<Integer, String> entry : round.reservations().entrySet())
			{
				if (progress.containsKey(entry.getKey()))
					continue;
				PromptAuthorAttempt attempt = findAttempt(campaign, entry.getKey());
				Sha256 working = campaign.development().working().snapshot();
				if (attempt == null)
				{
					progress.put(entry.getKey(), new AttemptProgress(roundPositions.get(round.number()), entry.getKey(),
						working, entry.getValue(), null, 0, 0, null, false, false,
						assignment(campaign, entry.getKey(), entry.getValue())));
					continue;
				}
				Boolean accepted;
				if (attempt.snapshot().equals(working))
					accepted = false;
				else
				{
					accepted = switch (Promotion.decide(attempt, campaign))
					{
						case PENDING -> null;
						case PROMOTE -> true;
						case REJECT -> false;
					};
				}
				long totalReplays = AttemptSelection.plannedReplays(attempt.replays());
				if (accepted != null)
					totalReplays = AttemptSelection.evaluatedReplays(attempt.replays());
				boolean rejectedEarly = Boolean.FALSE.equals(accepted) && totalReplays < AttemptSelection.plannedReplays(
					attempt.replays());
				progress.put(entry.getKey(), new AttemptProgress(roundPositions.get(round.number()), entry.getKey(), working,
					entry.getValue(), attempt.snapshot(), AttemptSelection.passingReplays(attempt.replays()), totalReplays,
					accepted, rejectedEarly, false,
					assignment(campaign, entry.getKey(), entry.getValue())));
			}
		}
		return List.copyOf(progress.values());
	}

	/**
	 * Returns the current round's durable assignment, including an unfinished saved rotation.
	 *
	 * @param campaign the campaign
	 * @param number   the reserved attempt
	 * @param cell     the addressed cell
	 * @return the assignment and its order's origin
	 */
	private static ApproachAssignment assignment(Campaign campaign, int number, String cell)
	{
		ApproachAssignment saved = campaign.optimization().approaches().get(number);
		if (saved != null)
			return saved;
		Round round = campaign.development().round();
		return new ApproachAssignment(round.approach(number,
			campaign.optimization().promptAuthorAttempts(cell, round.number())), ApproachAssignment.Source.DECLARATION);
	}

	/**
	 * Ranks the distinct stored round identities, including the current round before any result is retained.
	 *
	 * @param campaign the campaign
	 * @return each round identity's position
	 */
	private static Map<Integer, Integer> roundPositions(Campaign campaign)
	{
		Map<Integer, Integer> positions = new TreeMap<>();
		for (AttemptResult result : campaign.optimization().attempts())
			positions.put(result.round(), 0);
		Round round = campaign.development().round();
		if (round != null && round.number() > 0)
			positions.put(round.number(), 0);
		int position = 0;
		for (Map.Entry<Integer, Integer> entry : positions.entrySet())
		{
			++position;
			entry.setValue(position);
		}
		return positions;
	}

	/**
	 * Finds the current sequential validation or the received weak contender.
	 *
	 * @param campaign the campaign
	 * @param number the reserved identity
	 * @return the validation attempt, or {@code null} while authoring
	 */
	private static PromptAuthorAttempt findAttempt(Campaign campaign, int number)
	{
		PromptAuthorAttempt selected = campaign.development().promptAuthor();
		if (selected != null && selected.number() == number)
			return selected;
		return campaign.development().round().validationAttempts().stream().
			filter(attempt -> attempt.number() == number).findFirst().orElse(null);
	}
}
