package com.holdmyspot.cat.common.optimizer.execution;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.campaign.Applicability;
import com.holdmyspot.cat.common.optimizer.campaign.MeasurementCondition;
import com.holdmyspot.cat.common.optimizer.delivery.DeliveryResult;
import com.holdmyspot.cat.common.optimizer.inventory.DeliveryConflict;
import com.holdmyspot.cat.common.optimizer.inventory.PathChange;
import com.holdmyspot.cat.common.optimizer.report.Continuation;
import com.holdmyspot.cat.common.optimizer.report.ReportStatus;
import com.holdmyspot.cat.common.optimizer.report.Status;
import com.holdmyspot.cat.common.optimizer.report.StatusReport;

import java.nio.file.Path;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.StringJoiner;

/**
 * Adds the {@link Driver}'s run results to a {@link StatusReport}: a revision awaiting confirmation, a delivery that
 * stopped, and whether a delivered candidate's result still applies to the current prompt and measurement conditions.
 */
public final class SliceReports
{
	/**
	 * Prevents instantiation.
	 */
	private SliceReports()
	{
	}

	/**
	 * Returns a report with a different status and pending decision. The report's continuation follows the status and
	 * never the words of {@code pending}. It is unchanged while the status is, and while the new status is
	 * {@code running}, because only the campaign's stored state says which command advances it. Otherwise a status that
	 * waits for the user asks the user, a busy campaign waits, and a campaign that ended is reported.
	 *
	 * @param report the report
	 * @param status the status
	 * @param pending the decision that the campaign waits for
	 * @return the report
	 */
	public static StatusReport awaiting(StatusReport report, ReportStatus status, String pending)
	{
		return new StatusReport(status, report.campaignId(), report.lifecycle(), report.phase(), report.attempt(),
			report.candidate(), report.snapshot(), report.outcome(), report.outcomeDetail(), report.delivery(),
			report.deliveryAttempt(), pending, report.choices(), report.blockedEdits(), report.cells(),
			report.allocation(), report.benchmark(), report.trialProfiles(), report.cellTier(), report.remaining(),
			report.tokens(),
			report.concurrency(), report.earlyEndShare(), report.assumptions(), report.attempts(), report.keepOffers(),
			report.claim(),
			report.limitations(), report.conditions(), report.optimization(), report.reverts(), report.addedTestCases(),
			report.certifiedEnvironment(), report.lint(), report.tokenUsage(), report.auditQueue(),
			report.evaluators(), report.removal(), continuation(report, status));
	}

	/**
	 * Returns the continuation of a report whose status a slice's result replaces.
	 *
	 * @param report the report
	 * @param status the status that replaces the report's
	 * @return the report's own continuation if the status is unchanged or the new status is {@code running},
	 *   otherwise the continuation of the new status
	 */
	private static Continuation continuation(StatusReport report, ReportStatus status)
	{
		if (status.equals(report.status()))
			return report.continuation();
		return switch (status)
		{
			case ReportStatus.Active active -> switch (active.status())
			{
				case RUNNING -> report.continuation();
				case AWAITING_USER -> Continuation.ask(Continuation.decision(report.choices()));
				case BUSY -> Continuation.WAIT;
			};
			case ReportStatus.Ended _, ReportStatus.Interrupted _ -> Continuation.REPORT;
		};
	}

	/**
	 * Returns the report of a slice that ended while trials of a confirmed campaign were still ending, although the
	 * campaign's revised contract waits for confirmation. The report is {@code running} and waits for no decision, and
	 * it continues through {@code continue}: the next slice lets those trials end, and only then does the proposal wait
	 * for the user. The stored campaign does not record that trials are still ending, so its own continuation would
	 * present the proposal too early.
	 *
	 * @param report the campaign's report
	 * @return the report
	 * @throws NullPointerException if {@code report} is null
	 */
	public static StatusReport draining(StatusReport report)
	{
		requireThat(report, "report").isNotNull();
		return awaiting(report, new ReportStatus.Active(Status.RUNNING), null).
			withContinuation(Continuation.continueCampaign(report.campaignId()));
	}

	/**
	 * Returns the report of a slice, which waits for the user if its delivery stopped before it completed, or else if
	 * a contract revision waits for confirmation.
	 *
	 * @param report the campaign's report
	 * @param delivery the slice's delivery result, or {@code null} if the slice delivered nothing
	 * @param revisionPending {@code true} if an active campaign's revised proposal waits for confirmation, no pending
	 *   decision remains and no trial runs
	 * @return the report
	 * @throws NullPointerException if {@code report} is null
	 */
	public static StatusReport ofSlice(StatusReport report, DeliveryResult delivery, boolean revisionPending)
	{
		requireThat(report, "report").isNotNull();
		ReportStatus awaiting = new ReportStatus.Active(Status.AWAITING_USER);
		if (delivery != null && !(delivery instanceof DeliveryResult.Delivered))
			return awaiting(report, awaiting, describe(delivery));
		if (revisionPending)
			return awaiting(report, awaiting, StatusReport.REVISION_PENDING);
		return report;
	}

	/**
	 * Describes why a delivery stopped before it completed.
	 *
	 * @param result the delivery's result, which is not {@link DeliveryResult.Delivered}
	 * @return the description
	 */
	public static String describe(DeliveryResult result)
	{
		return switch (result)
		{
			case DeliveryResult.Delivered _ -> throw new AssertionError("The delivery completed: " + result);
			case DeliveryResult.UnownedChange unowned ->
				"The optimization worktree has changes that CAT did not make, so the delivery stopped: " +
					changedPaths(unowned.changes());
			case DeliveryResult.Conflicted conflicted ->
			{
				StringJoiner targets = new StringJoiner(", ");
				for (DeliveryConflict conflict : conflicted.conflicts())
				{
					if (conflict.forkHash() == null)
						targets.add(conflict.target().toString());
					else
						targets.add(conflict.target() + " (fork hash " + conflict.forkHash() + ", base hash " +
							conflict.baseHash() + ")");
				}
				yield "The base worktree changed the measured target or conflicts with the candidate, so delivery stopped: " +
					targets + ". Delivery is pending; ask the user for direction.";
			}
			case DeliveryResult.ConcurrentEdit edit -> "A file changed while CAT delivered the candidate, so the " +
				"delivery stopped after " + edit.applied() + " changes: " + edit.change().target();
			case DeliveryResult.VerificationFailed failed ->
			{
				StringJoiner paths = new StringJoiner(", ");
				for (Path path : failed.mismatched())
					paths.add(path.toString());
				yield "The delivered files do not match the candidate, so the delivery is incomplete: " + paths;
			}
		};
	}

	/**
	 * Combines the prompt-content side of a delivered candidate's applicability with its measurement side.
	 *
	 * @param content the delivery's applicability, which covers base-only changes to prompt sources and loader files
	 * @param measurement the applicability of the delivered result's measurement conditions
	 * @return the combined applicability
	 */
	static Applicability combine(Applicability content, Applicability measurement)
	{
		Applicability.Status status = Applicability.Status.CURRENT;
		if (content.status() == Applicability.Status.HISTORICAL ||
			measurement.status() == Applicability.Status.HISTORICAL)
		{
			status = Applicability.Status.HISTORICAL;
		}
		Set<MeasurementCondition> changed = EnumSet.noneOf(MeasurementCondition.class);
		changed.addAll(content.changed());
		changed.addAll(measurement.changed());
		return new Applicability(status, content.promptContentChanged() || measurement.promptContentChanged(),
			List.copyOf(changed), measurement.parameters(),
			measurement.unchecked().stream().filter(condition -> !changed.contains(condition)).toList());
	}

	/**
	 * Lists the paths of inventory changes.
	 *
	 * @param changes the changes
	 * @return the comma-separated paths
	 */
	private static String changedPaths(List<PathChange> changes)
	{
		StringJoiner paths = new StringJoiner(", ");
		for (PathChange change : changes)
			paths.add(change.path().toString());
		return paths.toString();
	}
}
