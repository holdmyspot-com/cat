package com.holdmyspot.cat.common.optimizer.hooks.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.hooks.HookComparison;
import com.holdmyspot.cat.common.optimizer.hooks.HookComparison.Outcome;
import com.holdmyspot.cat.common.optimizer.hooks.HookComparison.Run;
import com.holdmyspot.cat.common.optimizer.hooks.HookComparison.Verdict;
import com.holdmyspot.cat.common.optimizer.proposal.HookReport;
import com.holdmyspot.cat.common.optimizer.proposal.HookReport.RunKind;
import com.holdmyspot.cat.common.optimizer.proposal.HookReport.StreamKind;
import com.holdmyspot.cat.common.runner.HookRead;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import org.testng.annotations.Test;

/**
 * Verifies how the hook check evaluates the hooks that it ran, from how each hook ended in the user's sessions and in a
 * trial's workspace. The outcomes are given, in place of the processes that the check starts.
 */
public final class HookComparisonTest
{
	private static final String HOOK = "the SessionStart hook `start.sh` of `.claude/settings.json`";
	private static final Duration TIMEOUT = Duration.ofSeconds(30);
	/**
	 * A read that ended right after the hook did.
	 */
	private static final HookRead QUICK = closedAt(Duration.ofMillis(20));
	/**
	 * A read that ended well after the hook did.
	 */
	private static final HookRead SLOW = closedAt(Duration.ofSeconds(2));
	/**
	 * A read that ended right after the hook did, without its reader, while the reader was held up in a call on the
	 * pipe.
	 */
	private static final HookRead CUT_OFF = abandonedAt(Duration.ofMillis(20));

	/**
	 * Creates a test instance.
	 */
	public HookComparisonTest()
	{
	}

	/**
	 * Verifies that a hook that succeeds in the user's sessions and exits with another status in a trial's workspace
	 * fails the check, named with its exit status and the last three lines of its error output, and is not also listed
	 * as a difference.
	 */
	@Test
	public void hookThatFailsInTrialsFails()
	{
		Run run = new Run(HOOK, ended(0, "context\n", ""),
			ended(1, "", "first\nsecond\nthird\ndocs/conventions.md: No such file or directory\n"));

		Verdict result = HookComparison.compare(List.of(run));

		requireThat(result.failures(), "failures").isEqualTo(List.of(HOOK + " exits with status 1 in a trial's " +
			"workspace, and its error output ends with: second / third / docs/conventions.md: No such file or " +
			"directory"));
		requireThat(result.report(), "report").isEqualTo(new HookReport(1, List.of()));
	}

	/**
	 * Verifies that a hook that does not end within its timeout in a trial's workspace, and writes no error output,
	 * fails the check, named with its timeout.
	 */
	@Test
	public void hookThatTimesOutInTrialsFails()
	{
		Run run = new Run(HOOK, ended(0, "", ""),
			new Outcome(Optional.empty(), "", "  \n", TIMEOUT, QUICK, QUICK));

		Verdict result = HookComparison.compare(List.of(run));

		requireThat(result.failures(), "failures").isEqualTo(List.of(HOOK + " does not end within 30 seconds in a " +
			"trial's workspace, with no error output"));
	}

	/**
	 * Verifies that a hook that also fails in the user's sessions does not fail the check, so that only a hook that
	 * trials break is refused, and that its output is still compared.
	 */
	@Test
	public void hookThatFailsInSessionsIsCompared()
	{
		Run run = new Run(HOOK, ended(1, "session\n", "error\n"), ended(2, "trial\n", "error\n"));

		Verdict result = HookComparison.compare(List.of(run));

		requireThat(result.failures(), "failures").isEmpty();
		requireThat(result.report().differences(), "differences").isEqualTo(List.of(
			new HookReport.HookDifference(HOOK, List.of("trial"), List.of("session"))));
	}

	/**
	 * Verifies that a hook whose output differs is listed with at most three lines of each output, from the first
	 * line that differs, so that the lines that both outputs share are not shown.
	 */
	@Test
	public void differenceStartsAtFirstDifferingLine()
	{
		Run run = new Run(HOOK, ended(0, "same\n/session/project\na\nb\nc\n", ""),
			ended(0, "same\n/trial/project\n", ""));

		Verdict result = HookComparison.compare(List.of(run));

		requireThat(result.failures(), "failures").isEmpty();
		requireThat(result.report(), "report").isEqualTo(new HookReport(1, List.of(new HookReport.HookDifference(HOOK,
			List.of("/trial/project"), List.of("/session/project", "a", "b")))));
	}

	/**
	 * Verifies that a hook whose output in a trial's workspace stops before its output in the user's sessions is listed
	 * with no output in trials.
	 */
	@Test
	public void shorterTrialOutputIsListed()
	{
		Run run = new Run(HOOK, ended(0, "same\nmore\n", ""), ended(0, "same\n", ""));

		Verdict result = HookComparison.compare(List.of(run));

		requireThat(result.report().differences(), "differences").isEqualTo(List.of(
			new HookReport.HookDifference(HOOK, List.of(), List.of("more"))));
	}

	/**
	 * Verifies that a hook that prints the same output in both places, such as a hook that reads only its plugin's
	 * files, passes the check and is not listed, while it still counts as a hook that ran.
	 */
	@Test
	public void identicalOutputIsNotListed()
	{
		Run plugin = new Run(HOOK, ended(0, "Plugin context.\n", ""),
			ended(0, "Plugin context.\n", ""));
		Run other = new Run("the SessionStart hook `other.sh` of `.claude/settings.json`",
			ended(0, "", ""), ended(0, "", ""));

		Verdict result = HookComparison.compare(List.of(plugin, other));

		requireThat(result.failures(), "failures").isEmpty();
		requireThat(result.report(), "report").isEqualTo(new HookReport(2, List.of()));
	}

	/**
	 * Verifies that a hook whose output was not read whole, in either place, is listed as not compared, and is listed
	 * neither as different nor left out as equal, whether the parts that were read differ or match.
	 */
	@Test
	public void unreadOutputIsNotCompared()
	{
		Run trialUnread = new Run("first", ended(0, "same\n", ""), partlyRead("other\n"));
		Run sessionUnread = new Run("second", partlyRead("same\n"), ended(0, "same\n", ""));

		Verdict result = HookComparison.compare(List.of(trialUnread, sessionUnread));

		requireThat(result.failures(), "failures").isEmpty();
		requireThat(result.report(), "report").isEqualTo(new HookReport(2, List.of(), List.of("first", "second")));
	}

	/**
	 * Verifies that equal and differing outputs compare as they do after quick reads when a read was slow, and that
	 * each slow read is recorded with its hook, run and stream, while a quick read is not.
	 */
	@Test
	public void slowReadLeavesComparisonUnchanged()
	{
		// Requirement: R-I254
		List<Run> quick = List.of(
			new Run("equal", ended(0, "same\n", ""), ended(0, "same\n", "")),
			new Run("differing", ended(0, "session\n", ""), ended(0, "trial\n", "")));
		List<Run> slow = List.of(
			new Run("equal", ended(0, "same\n", ""), readAs(ended(0, "same\n", ""), SLOW, QUICK)),
			new Run("differing", readAs(ended(0, "session\n", ""), QUICK, SLOW), ended(0, "trial\n", "")));

		Verdict expected = HookComparison.compare(quick);
		Verdict result = HookComparison.compare(slow);

		requireThat(expected.report().slowReads(), "quickSlowReads").isEmpty();
		requireThat(result.failures(), "failures").isEqualTo(expected.failures());
		requireThat(result.report().differences(), "differences").isEqualTo(expected.report().differences());
		requireThat(result.report().uncompared(), "uncompared").isEqualTo(expected.report().uncompared());
		requireThat(result.report().slowReads(), "slowReads").isEqualTo(List.of(
			new HookReport.SlowRead("equal", true, RunKind.TRIAL, StreamKind.OUTPUT, TIMEOUT, SLOW),
			new HookReport.SlowRead("differing", true, RunKind.SESSION, StreamKind.ERROR, TIMEOUT, SLOW)));
	}

	/**
	 * Verifies that a slow read of a hook whose outputs could not be compared, or that fails the check, is recorded as
	 * not compared, and that the hook stays listed as before.
	 */
	@Test
	public void uncomparedSlowReadIsRecordedAsUncompared()
	{
		// Requirement: R-I254
		HookRead slowCutOff = abandonedAt(Duration.ofSeconds(2));
		Run unread = new Run("unread", ended(0, "same\n", ""), readAs(partlyRead("other\n"), slowCutOff, QUICK));
		Run failing = new Run("failing", ended(0, "", ""), readAs(ended(1, "", ""), QUICK, SLOW));

		Verdict result = HookComparison.compare(List.of(unread, failing));

		requireThat(result.report().uncompared(), "uncompared").isEqualTo(List.of("unread"));
		requireThat(result.failures().size(), "failures.size()").isEqualTo(1);
		requireThat(result.report().slowReads(), "slowReads").isEqualTo(List.of(
			new HookReport.SlowRead("unread", false, RunKind.TRIAL, StreamKind.OUTPUT, TIMEOUT, slowCutOff),
			new HookReport.SlowRead("failing", false, RunKind.TRIAL, StreamKind.ERROR, TIMEOUT, SLOW)));
	}

	/**
	 * Returns a read of a pipe that every process closed, of a hook that ended 10 ms after it started.
	 *
	 * @param end when the read ended
	 * @return the read
	 */
	private static HookRead closedAt(Duration end)
	{
		return new HookRead(Optional.of(Duration.ZERO), Duration.ofMillis(10), Optional.empty(), Optional.empty(), end,
			HookRead.EndedBy.CLOSED, Optional.empty(), Optional.empty());
	}

	/**
	 * Returns a read that ended without its reader while the reader was held up in a call on the pipe, of a hook that
	 * ended 10 ms after it started.
	 *
	 * @param end when the read ended
	 * @return the read
	 */
	private static HookRead abandonedAt(Duration end)
	{
		return new HookRead(Optional.of(Duration.ZERO), Duration.ofMillis(10), Optional.empty(), Optional.of(end), end,
			HookRead.EndedBy.ABANDONED, Optional.of(HookRead.WaitingFor.CALL), Optional.empty());
	}

	/**
	 * Returns an outcome with other times of its reads.
	 *
	 * @param outcome the outcome
	 * @param output  the read of the standard output
	 * @param error   the read of the error output
	 * @return the outcome with those reads
	 */
	private static Outcome readAs(Outcome outcome, HookRead output, HookRead error)
	{
		return new Outcome(outcome.exitStatus(), outcome.output(), outcome.error(), outcome.timeout(), output, error);
	}

	/**
	 * Returns how a hook ended when it succeeded and part of its output was not read.
	 *
	 * @param output the part that was read
	 * @return the outcome
	 */
	private static Outcome partlyRead(String output)
	{
		return new Outcome(Optional.of(0), output, "", TIMEOUT, CUT_OFF, QUICK);
	}

	/**
	 * Returns how a hook ended when it exited.
	 *
	 * @param status the hook's exit status
	 * @param output the hook's standard output
	 * @param error  the hook's error output
	 * @return the outcome
	 */
	private static Outcome ended(int status, String output, String error)
	{
		return new Outcome(Optional.of(status), output, error, TIMEOUT, QUICK, QUICK);
	}
}
