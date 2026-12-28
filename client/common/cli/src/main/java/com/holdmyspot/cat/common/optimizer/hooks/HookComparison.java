package com.holdmyspot.cat.common.optimizer.hooks;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.proposal.HookReport;
import com.holdmyspot.cat.common.runner.HookRead;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Evaluates the hooks that run before the model acts from how each one ended in the user's sessions and in a trial's
 * workspace. A hook that succeeds in the user's sessions and fails in trials fails the check. Of the other hooks, the
 * proposal lists those whose output differs and those whose output could not be compared because part of it was not
 * read. A slow read of an output is recorded and does not change how the hook is evaluated.
 */
public final class HookComparison
{
	/**
	 * The number of lines that a difference or a failure shows.
	 */
	private static final int SHOWN_LINES = 3;

	/**
	 * Prevents instantiation.
	 */
	private HookComparison()
	{
	}

	/**
	 * Compares how each hook ended in the user's sessions and in a trial's workspace. A difference shows at most three
	 * lines of each output from the first line that differs; a failure names how the hook ended in trials and the last
	 * three lines of its error output. A hook that does not fail the check, and whose output was not read whole in either
	 * place, is reported as not compared.
	 *
	 * @param runs how each hook ended in both places, in the order that the hooks ran
	 * @return the hooks that succeed in the user's sessions and fail in trials and the hooks whose output is
	 *   unfinished, each as a sentence fragment that follows the hook's name, and the report of the hooks that ran
	 * @throws NullPointerException if {@code runs} is null
	 */
	public static Verdict compare(List<Run> runs)
	{
		requireThat(runs, "runs").isNotNull();
		List<String> failures = new ArrayList<>();
		List<HookReport.HookDifference> differences = new ArrayList<>();
		List<String> uncompared = new ArrayList<>();
		List<HookReport.SlowRead> slowReads = new ArrayList<>();
		for (Run run : runs)
		{
			boolean refused = run.session().succeeded() && !run.trial().succeeded();
			boolean compared = !refused && run.session().isOutputRead() && run.trial().isOutputRead();
			slowReads.addAll(slowReadsOf(run, compared));
			if (refused)
			{
				failures.add(run.hook() + " " + run.trial().describeFailure());
				continue;
			}
			if (!compared)
			{
				uncompared.add(run.hook());
				continue;
			}
			List<String> sessionLines = run.session().output().lines().toList();
			List<String> trialLines = run.trial().output().lines().toList();
			int first = 0;
			while (first < sessionLines.size() && first < trialLines.size() &&
				sessionLines.get(first).equals(trialLines.get(first)))
			{
				++first;
			}
			if (first < sessionLines.size() || first < trialLines.size())
			{
				differences.add(new HookReport.HookDifference(run.hook(), from(trialLines, first),
					from(sessionLines, first)));
			}
		}
		return new Verdict(failures, List.of(), new HookReport(runs.size(), differences, uncompared, slowReads));
	}

	/**
	 * Returns the slow reads of a hook's outputs.
	 *
	 * @param run      how the hook ended in both places
	 * @param compared whether the hook's outputs are compared
	 * @return the slow reads, those of the user's sessions first, each run's standard output before its error output
	 */
	private static List<HookReport.SlowRead> slowReadsOf(Run run, boolean compared)
	{
		List<HookReport.SlowRead> reads = new ArrayList<>();
		for (HookReport.RunKind kind : List.of(HookReport.RunKind.SESSION, HookReport.RunKind.TRIAL))
		{
			Outcome outcome = switch (kind)
			{
				case SESSION -> run.session();
				case TRIAL -> run.trial();
			};
			for (HookReport.StreamKind stream : HookReport.StreamKind.values())
			{
				HookRead times = switch (stream)
				{
					case OUTPUT -> outcome.outputTimes();
					case ERROR -> outcome.errorTimes();
				};
				if (times.isSlow())
					reads.add(new HookReport.SlowRead(run.hook(), compared, kind, stream, outcome.timeout(), times));
			}
		}
		return reads;
	}

	/**
	 * Returns the lines that a difference shows.
	 *
	 * @param lines the hook's output
	 * @param first the index of the first line that differs
	 * @return at most {@link #SHOWN_LINES} lines from {@code first}
	 */
	private static List<String> from(List<String> lines, int first)
	{
		if (first >= lines.size())
			return List.of();
		return lines.subList(first, Math.min(lines.size(), first + SHOWN_LINES));
	}

	/**
	 * How a hook ended.
	 *
	 * @param exitStatus  the hook's exit status, or empty if it did not end before its timeout
	 * @param output      the hook's standard output
	 * @param error       the hook's error output
	 * @param timeout     how long the harness lets the hook run
	 * @param outputTimes when the steps of the read of the standard output happened
	 * @param errorTimes  when the steps of the read of the error output happened
	 */
	public record Outcome(Optional<Integer> exitStatus, String output, String error, Duration timeout,
		HookRead outputTimes, HookRead errorTimes)
	{
		/**
		 * Creates an outcome.
		 *
		 * @param exitStatus  the hook's exit status, or empty if it did not end before its timeout
		 * @param output      the hook's standard output
		 * @param error       the hook's error output
		 * @param timeout     how long the harness lets the hook run
		 * @param outputTimes when the steps of the read of the standard output happened
		 * @param errorTimes  when the steps of the read of the error output happened
		 * @throws NullPointerException if any of the arguments are null
		 */
		public Outcome
		{
			requireThat(exitStatus, "exitStatus").isNotNull();
			requireThat(output, "output").isNotNull();
			requireThat(error, "error").isNotNull();
			requireThat(timeout, "timeout").isNotNull();
			requireThat(outputTimes, "outputTimes").isNotNull();
			requireThat(errorTimes, "errorTimes").isNotNull();
		}

		/**
		 * Returns whether the hook succeeded.
		 *
		 * @return {@code true} if it exited with status 0
		 */
		private boolean succeeded()
		{
			return exitStatus.isPresent() && exitStatus.get() == 0;
		}

		/**
		 * Indicates whether all of the hook's standard output was read.
		 *
		 * @return {@code true} unless the read ended without its reader while the reader was not waiting for output
		 */
		private boolean isOutputRead()
		{
			// A read of an empty pipe returns as soon as output arrives, so a reader that was still in one had nothing
			// to deliver. A reader that was held up anywhere else may not have got at the output yet.
			return outputTimes.endedBy() != HookRead.EndedBy.ABANDONED ||
				outputTimes.waitingFor().equals(Optional.of(HookRead.WaitingFor.OUTPUT));
		}

		/**
		 * Describes how the hook failed, with the end of its error output.
		 *
		 * @return the end of a sentence that starts with the hook's name
		 */
		private String describeFailure()
		{
			String failure;
			if (exitStatus.isEmpty())
				failure = "does not end within " + timeout.toSeconds() + " seconds in a trial's workspace";
			else
				failure = "exits with status " + exitStatus.get() + " in a trial's workspace";
			List<String> lines = error.strip().lines().toList();
			if (lines.isEmpty())
				return failure + ", with no error output";
			List<String> end = lines.subList(Math.max(0, lines.size() - SHOWN_LINES), lines.size());
			return failure + ", and its error output ends with: " + String.join(" / ", end);
		}
	}

	/**
	 * How one hook ended in the user's sessions and in a trial's workspace.
	 *
	 * @param hook    a sentence fragment that names the hook, its event and the file that declares it
	 * @param session how the hook ended as the user's sessions run it
	 * @param trial   how the hook ended in a trial's workspace
	 */
	public record Run(String hook, Outcome session, Outcome trial)
	{
		/**
		 * Creates a run.
		 *
		 * @param hook    a sentence fragment that names the hook, its event and the file that declares it
		 * @param session how the hook ended as the user's sessions run it
		 * @param trial   how the hook ended in a trial's workspace
		 * @throws NullPointerException     if any of the arguments are null
		 * @throws IllegalArgumentException if {@code hook} is blank
		 */
		public Run
		{
			requireThat(hook, "hook").isNotBlank();
			requireThat(session, "session").isNotNull();
			requireThat(trial, "trial").isNotNull();
		}
	}

	/**
	 * What the comparison found.
	 *
	 * @param failures   each hook that succeeds in the user's sessions and fails in trials, as a sentence fragment
	 * @param unfinished each hook whose output is unfinished, as a sentence fragment
	 * @param report     the number of hooks that ran, those whose output differs and those not compared
	 */
	public record Verdict(List<String> failures, List<String> unfinished, HookReport report)
	{
		/**
		 * Creates a verdict.
		 *
		 * @param failures   each hook that succeeds in the user's sessions and fails in trials, as a sentence fragment
		 * @param unfinished each hook whose output is unfinished, as a sentence fragment
		 * @param report     the number of hooks that ran, those whose output differs and those not compared
		 * @throws NullPointerException if any of the arguments are null
		 */
		public Verdict
		{
			requireThat(failures, "failures").isNotNull();
			requireThat(unfinished, "unfinished").isNotNull();
			requireThat(report, "report").isNotNull();
			failures = List.copyOf(failures);
			unfinished = List.copyOf(unfinished);
		}
	}
}
