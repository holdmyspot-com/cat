package com.holdmyspot.cat.common.optimizer.execution.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.campaign.Lifecycle;
import com.holdmyspot.cat.common.optimizer.campaign.Outcome;
import com.holdmyspot.cat.common.optimizer.campaign.test.Builder;
import com.holdmyspot.cat.common.optimizer.delivery.DeliveryResult;
import com.holdmyspot.cat.common.optimizer.execution.SliceReports;
import com.holdmyspot.cat.common.optimizer.report.Continuation;
import com.holdmyspot.cat.common.optimizer.report.ReportEvidence;
import com.holdmyspot.cat.common.optimizer.report.ReportStatus;
import com.holdmyspot.cat.common.optimizer.report.Status;
import com.holdmyspot.cat.common.optimizer.report.StatusReport;

import java.nio.file.Path;
import java.util.List;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;

/**
 * Tests what a report permits the host agent to do next once a slice's result replaces the report's status.
 */
public final class SliceReportsTest
{
	/**
	 * The command that presents the proposal of the campaigns that {@link #proposalWaits()} returns.
	 */
	private static final List<String> PRESENTS_PROPOSAL = List.of("start", "CLAUDE.md");

	/**
	 * Creates the test.
	 */
	public SliceReportsTest()
	{
	}

	/**
	 * Returns the reports of campaigns whose proposal waits to be presented, which {@code start} does and
	 * {@code continue} never does: a campaign that the user has not confirmed, and a confirmed campaign whose revised
	 * contract waits for confirmation.
	 *
	 * @return the name of each campaign's state and its report
	 */
	@DataProvider
	public static Object[][] proposalWaits()
	{
		return new Object[][]
		{
			{"unconfirmed", StatusReport.of(new Builder().build(), ReportEvidence.NONE)},
			{"revision pending", StatusReport.of(new Builder().confirmed().working(1).readyBaseline().
				revisionRequested().build(), ReportEvidence.NONE)}
		};
	}

	/**
	 * Returns the reports of campaigns that do not wait for the user: a confirmed campaign whose development runs, an
	 * unconfirmed campaign whose guard pilot a command left unfinished, and a campaign that ended.
	 *
	 * @return the name of each campaign's state and its report
	 */
	@DataProvider
	public static Object[][] userIsNotAwaited()
	{
		return new Object[][]
		{
			{"development runs", StatusReport.of(new Builder().confirmed().working(1).readyBaseline().
				readyDevelopment().build(), ReportEvidence.NONE)},
			{"pilot unfinished", StatusReport.of(new Builder().build(), ReportEvidence.NONE.withUnfinishedPilot())},
			{"ended", ended()}
		};
	}

	/**
	 * Returns the report of a campaign that ended without certifying its prompt.
	 *
	 * @return the report
	 */
	private static StatusReport ended()
	{
		return StatusReport.of(new Builder().confirmed().working(1).readyBaseline().lifecycle(Lifecycle.FINISHED).
			outcome(Outcome.INCONCLUSIVE).build(), ReportEvidence.NONE);
	}

	/**
	 * Verifies that a result which reports a campaign as running keeps the command that the campaign's stored state
	 * names: a campaign whose proposal waits to be presented still continues through {@code start}, never through
	 * {@code continue}.
	 *
	 * @param state  the name of the campaign's state
	 * @param report the campaign's report
	 */
	@Test(dataProvider = "proposalWaits")
	public void runningStatusKeepsStoredCommand(String state, StatusReport report)
	{
		StatusReport running = SliceReports.awaiting(report, new ReportStatus.Active(Status.RUNNING), null);

		requireThat(running.status().label(), "status").withContext(state, "state").isEqualTo("running");
		requireThat(running.continuation().operation(), "operation").withContext(state, "state").
			isEqualTo(Continuation.Operation.RUN);
		requireThat(running.continuation().command(), "command").withContext(state, "state").
			isEqualTo(PRESENTS_PROPOSAL);
	}

	/**
	 * Verifies that a slice which ended while trials were still ending continues through {@code continue}, although the
	 * campaign's revised contract waits for confirmation and the stored state alone would present the proposal.
	 */
	@Test
	public void drainingSliceContinues()
	{
		StatusReport revised = StatusReport.of(new Builder().confirmed().working(1).readyBaseline().
			revisionRequested().build(), ReportEvidence.NONE);
		requireThat(revised.continuation().command(), "storedCommand").isEqualTo(PRESENTS_PROPOSAL);

		StatusReport draining = SliceReports.draining(revised);

		requireThat(draining.status(), "status").isEqualTo(new ReportStatus.Active(Status.RUNNING));
		requireThat(draining.pending(), "pending").isNull();
		requireThat(draining.continuation().operation(), "operation").isEqualTo(Continuation.Operation.RUN);
		requireThat(draining.continuation().command(), "command").isEqualTo(List.of("continue", "campaign-1"));
	}

	/**
	 * Verifies that a result which reports a campaign as ended with an outcome names no command, even though the
	 * campaign's stored state names one.
	 *
	 * @param state  the name of the campaign's state
	 * @param report the campaign's report
	 */
	@Test(dataProvider = "proposalWaits")
	public void endedStatusRunsNothing(String state, StatusReport report)
	{
		StatusReport ended = SliceReports.awaiting(report, new ReportStatus.Ended(Outcome.INCONCLUSIVE), null);

		requireThat(ended.continuation(), "continuation").withContext(state, "state").
			isEqualTo(Continuation.REPORT);
		requireThat(ended.continuation().command(), "command").withContext(state, "state").isEmpty();
	}

	/**
	 * Verifies that a result which reports a campaign as ended with neither an outcome nor a delivery names no
	 * command, even though the campaign's stored state names one.
	 *
	 * @param state  the name of the campaign's state
	 * @param report the campaign's report
	 */
	@Test(dataProvider = "proposalWaits")
	public void interruptedStatusRunsNothing(String state, StatusReport report)
	{
		StatusReport interrupted = SliceReports.awaiting(report, new ReportStatus.Interrupted(), null);

		requireThat(interrupted.continuation(), "continuation").withContext(state, "state").
			isEqualTo(Continuation.REPORT);
		requireThat(interrupted.continuation().command(), "command").withContext(state, "state").isEmpty();
	}

	/**
	 * Verifies that a result which reports that another process runs the campaign names no command, even though the
	 * campaign's stored state names one.
	 *
	 * @param state  the name of the campaign's state
	 * @param report the campaign's report
	 */
	@Test(dataProvider = "proposalWaits")
	public void busyStatusWaits(String state, StatusReport report)
	{
		StatusReport busy = SliceReports.awaiting(report, new ReportStatus.Active(Status.BUSY), report.pending());

		requireThat(busy.continuation(), "continuation").withContext(state, "state").isEqualTo(Continuation.WAIT);
		requireThat(busy.continuation().command(), "command").withContext(state, "state").isEmpty();
	}

	/**
	 * Verifies that a result which only replaces the description of what a waiting campaign waits for keeps the
	 * command that the campaign's stored state names, whatever the new description says.
	 *
	 * @param state  the name of the campaign's state
	 * @param report the campaign's report
	 */
	@Test(dataProvider = "proposalWaits")
	public void sameWaitKeepsStoredCommand(String state, StatusReport report)
	{
		ReportStatus awaitingUser = new ReportStatus.Active(Status.AWAITING_USER);
		requireThat(report.status(), "storedStatus").withContext(state, "state").isEqualTo(awaitingUser);

		StatusReport reworded = SliceReports.awaiting(report, awaitingUser,
			"Ask the user what to do next, says a careless message");

		requireThat(reworded.continuation().operation(), "operation").withContext(state, "state").
			isEqualTo(Continuation.Operation.RUN);
		requireThat(reworded.continuation().command(), "command").withContext(state, "state").
			isEqualTo(PRESENTS_PROPOSAL);
	}

	/**
	 * Verifies that a result which makes a campaign wait for the user, when its stored state does not, asks the user
	 * for direction and names no command, whatever the stored state permits.
	 *
	 * @param state  the name of the campaign's state
	 * @param report the campaign's report
	 */
	@Test(dataProvider = "userIsNotAwaited")
	public void newWaitAsksUser(String state, StatusReport report)
	{
		StatusReport waiting = SliceReports.awaiting(report, new ReportStatus.Active(Status.AWAITING_USER),
			"The session service is unavailable. Run the campaign again with `continue` to retry.");

		requireThat(waiting.continuation(), "continuation").withContext(state, "state").
			isEqualTo(Continuation.ask(Continuation.Decision.DIRECTION));
		requireThat(waiting.continuation().command(), "command").withContext(state, "state").isEmpty();
	}

	/**
	 * Verifies that a slice which ends with a revised contract waiting for confirmation names the command that
	 * presents the proposal.
	 */
	@Test
	public void waitingRevisionNamesStart()
	{
		StatusReport revised = StatusReport.of(new Builder().confirmed().working(1).readyBaseline().
			revisionRequested().build(), ReportEvidence.NONE);

		StatusReport slice = SliceReports.ofSlice(revised, null, true);

		requireThat(slice.pending(), "pending").isEqualTo(StatusReport.REVISION_PENDING);
		requireThat(slice.continuation().operation(), "operation").isEqualTo(Continuation.Operation.RUN);
		requireThat(slice.continuation().command(), "command").isEqualTo(PRESENTS_PROPOSAL);
	}

	/**
	 * Verifies that a slice whose delivery stopped after the campaign ended asks the user for direction and names no
	 * command.
	 */
	@Test
	public void stoppedDeliveryAsksUser()
	{
		DeliveryResult stopped = new DeliveryResult.VerificationFailed(List.of(Path.of("CLAUDE.md")));

		StatusReport slice = SliceReports.ofSlice(ended(), stopped, false);

		requireThat(slice.status(), "status").isEqualTo(new ReportStatus.Active(Status.AWAITING_USER));
		requireThat(slice.continuation(), "continuation").
			isEqualTo(Continuation.ask(Continuation.Decision.DIRECTION));
	}
}
