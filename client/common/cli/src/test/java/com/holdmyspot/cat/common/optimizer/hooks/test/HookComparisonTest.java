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
	 * A read that CAT ended at what the pipe held, while the pipe was still open.
	 */
	private static final HookRead DRAINED_OPEN = endedOpen(HookRead.EndedBy.DRAINED, Optional.empty());
	/**
	 * A read that CAT gave up on while its reader was held up in a call on the pipe.
	 */
	private static final HookRead CUT_OFF = endedOpen(HookRead.EndedBy.ABANDONED,
		Optional.of(HookRead.WaitingFor.CALL));
	/**
	 * A read that CAT gave up on while its reader was waiting for output, as a silent process that holds the pipe open
	 * leaves it.
	 */
	private static final HookRead WAITING = endedOpen(HookRead.EndedBy.ABANDONED,
		Optional.of(HookRead.WaitingFor.OUTPUT));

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
	 * Verifies that a hook with a read that did not reach the end of its stream fails the check, named with each such
	 * stream and place, and that its output is not compared. A read that was given up while it waited for output does
	 * not reach the end either.
	 */
	@Test
	public void unfinishedOutputFailsCheck()
	{
		// Requirement: R-I254
		Run drained = new Run("first", ended(0, "same\n", ""),
			readAs(ended(0, "other\n", ""), DRAINED_OPEN, QUICK));
		Run silent = new Run("second", readAs(ended(0, "same\n", ""), QUICK, WAITING), ended(0, "same\n", ""));
		Run everyWay = new Run("third", readAs(ended(0, "session\n", ""), CUT_OFF, CUT_OFF),
			readAs(ended(0, "trial\n", ""), DRAINED_OPEN, QUICK));

		Verdict result = HookComparison.compare(List.of(drained, silent, everyWay));

		requireThat(result.unfinished(), "unfinished").isEqualTo(List.of(
			"first did not finish its standard output in a trial's workspace",
			"second did not finish its standard error in your sessions",
			"third did not finish its standard output and standard error in your sessions, and its standard output " +
				"in a trial's workspace"));
		requireThat(result.failures(), "failures").isEmpty();
		requireThat(result.report().differences(), "differences").isEmpty();
	}

	/**
	 * Verifies that a hook that fails only in trials and whose output is unfinished is reported for both, so that its
	 * author learns of both at once.
	 */
	@Test
	public void failingHookWithUnfinishedOutputIsBoth()
	{
		Run run = new Run(HOOK, ended(0, "", ""), readAs(ended(1, "", "missing\n"), QUICK, DRAINED_OPEN));

		Verdict result = HookComparison.compare(List.of(run));

		requireThat(result.failures(), "failures").isEqualTo(List.of(HOOK + " exits with status 1 in a trial's " +
			"workspace, and its error output ends with: missing"));
		requireThat(result.unfinished(), "unfinished").isEqualTo(List.of(
			HOOK + " did not finish its standard error in a trial's workspace"));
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
	 * Verifies that a slow read of a hook that fails the check, because its output is unfinished or because it fails in
	 * trials, is recorded as not compared.
	 */
	@Test
	public void uncomparedSlowReadIsRecordedAsUncompared()
	{
		// Requirement: R-I254
		Run unread = new Run("unread", ended(0, "same\n", ""),
			readAs(ended(0, "other\n", ""), DRAINED_OPEN, QUICK));
		Run failing = new Run("failing", ended(0, "", ""), readAs(ended(1, "", ""), QUICK, SLOW));

		Verdict result = HookComparison.compare(List.of(unread, failing));

		requireThat(result.unfinished().size(), "unfinished.size()").isEqualTo(1);
		requireThat(result.failures().size(), "failures.size()").isEqualTo(1);
		requireThat(result.report().slowReads(), "slowReads").isEqualTo(List.of(
			new HookReport.SlowRead("unread", false, RunKind.TRIAL, StreamKind.OUTPUT, TIMEOUT, DRAINED_OPEN),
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
	 * Returns a read that did not reach the end of its stream: CAT asked for its end 1 second after the hook started and
	 * ended it 30 seconds later, long after the hook ended.
	 *
	 * @param endedBy    how the read ended
	 * @param waitingFor what the reader was waiting for, only for a read that was given up
	 * @return the read
	 */
	private static HookRead endedOpen(HookRead.EndedBy endedBy, Optional<HookRead.WaitingFor> waitingFor)
	{
		return new HookRead(Optional.of(Duration.ZERO), Duration.ofMillis(10), Optional.empty(),
			Optional.of(Duration.ofSeconds(1)), Duration.ofSeconds(31), endedBy, waitingFor, Optional.empty());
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
