package com.holdmyspot.cat.common.optimizer.proposal;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.runner.HookRead;

import java.time.Duration;
import java.util.List;

/**
 * What running the hooks that run before the model acts showed, once in a trial's workspace and once as the user's
 * sessions run them.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 *
 * @param checked     the number of hooks that ran
 * @param differences the hooks whose output differs between the two runs, in the order that they ran
 * @param uncompared  the hooks whose outputs could not be compared because part of one was not read, each as a
 *                    sentence fragment that names it, in the order that they ran
 * @param slowReads   the reads of a hook's output that ended slowly, in the order that the hooks ran
 */
public record HookReport(int checked, List<HookDifference> differences, List<String> uncompared,
	List<SlowRead> slowReads)
{
	/**
	 * The report of a campaign whose hooks were not run.
	 */
	public static final HookReport NONE = new HookReport(0, List.of(), List.of());

	/**
	 * Creates a report of hooks whose outputs were all compared and read quickly.
	 *
	 * @param checked     the number of hooks that ran
	 * @param differences the hooks whose output differs between the two runs, in the order that they ran
	 * @throws NullPointerException     if {@code differences} is null
	 * @throws IllegalArgumentException if {@code checked} is negative or less than the number of differences
	 */
	public HookReport(int checked, List<HookDifference> differences)
	{
		this(checked, differences, List.of());
	}

	/**
	 * Creates a report of hooks whose outputs were all read quickly.
	 *
	 * @param checked     the number of hooks that ran
	 * @param differences the hooks whose output differs between the two runs, in the order that they ran
	 * @param uncompared  the hooks whose outputs could not be compared, in the order that they ran
	 * @throws NullPointerException     if {@code differences} or {@code uncompared} are null
	 * @throws IllegalArgumentException if {@code checked} is less than the number of differences and uncompared hooks
	 */
	public HookReport(int checked, List<HookDifference> differences, List<String> uncompared)
	{
		this(checked, differences, uncompared, List.of());
	}

	/**
	 * Creates a hook report.
	 *
	 * @param checked     the number of hooks that ran
	 * @param differences the hooks whose output differs between the two runs, in the order that they ran
	 * @param uncompared  the hooks whose outputs could not be compared, in the order that they ran
	 * @param slowReads   the slow reads of the hooks' outputs
	 * @throws NullPointerException     if {@code differences}, {@code uncompared} or {@code slowReads} are null
	 * @throws IllegalArgumentException if {@code checked} is less than the number of differences and uncompared hooks
	 */
	public HookReport
	{
		requireThat(differences, "differences").isNotNull();
		requireThat(uncompared, "uncompared").isNotNull();
		requireThat(slowReads, "slowReads").isNotNull();
		int listed = differences.size() + uncompared.size();
		requireThat(checked, "checked").isGreaterThanOrEqualTo(listed, "listed");
		differences = List.copyOf(differences);
		uncompared = List.copyOf(uncompared);
		slowReads = List.copyOf(slowReads);
	}

	/**
	 * A read of one output of one run of a hook that ended slowly.
	 *
	 * @param hook     a sentence fragment that names the hook, its event and the file that declares it
	 * @param compared whether the hook's outputs were compared
	 * @param run      the run of the hook whose output was read
	 * @param stream   the output that was read
	 * @param limit    the hook's time limit
	 * @param read     the times of the read
	 */
	public record SlowRead(String hook, boolean compared, RunKind run, StreamKind stream, Duration limit,
		HookRead read)
	{
		/**
		 * Creates a slow read.
		 *
		 * @param hook     a sentence fragment that names the hook, its event and the file that declares it
		 * @param compared whether the hook's outputs were compared
		 * @param run      the run of the hook whose output was read
		 * @param stream   the output that was read
		 * @param limit    the hook's time limit
		 * @param read     the times of the read
		 * @throws NullPointerException     if any of the arguments are null
		 * @throws IllegalArgumentException if {@code hook} is blank or {@code limit} is negative
		 */
		public SlowRead
		{
			requireThat(hook, "hook").isNotBlank();
			requireThat(run, "run").isNotNull();
			requireThat(stream, "stream").isNotNull();
			requireThat(limit, "limit").isNotNull();
			requireThat(read, "read").isNotNull();
			if (limit.isNegative())
				throw new IllegalArgumentException("limit is negative: " + limit);
		}
	}

	/**
	 * A run of a hook.
	 * <p>
	 * <b>Thread Safety:</b> This class is thread-safe.
	 */
	public enum RunKind
	{
		/**
		 * The run in a trial's workspace.
		 */
		TRIAL,
		/**
		 * The run as the user's sessions run it.
		 */
		SESSION
	}

	/**
	 * An output of a hook.
	 * <p>
	 * <b>Thread Safety:</b> This class is thread-safe.
	 */
	public enum StreamKind
	{
		/**
		 * The standard output.
		 */
		OUTPUT,
		/**
		 * The standard error.
		 */
		ERROR
	}

	/**
	 * A hook whose output differs between a trial's workspace and the user's sessions.
	 *
	 * @param hook    a sentence fragment that names the hook, its event and the file that declares it
	 * @param trial   the hook's output in a trial's workspace, from its first line that differs
	 * @param session the hook's output in the user's sessions, from its first line that differs
	 */
	public record HookDifference(String hook, List<String> trial, List<String> session)
	{
		/**
		 * Creates a hook difference.
		 *
		 * @param hook    a sentence fragment that names the hook, its event and the file that declares it
		 * @param trial   the hook's output in a trial's workspace, from its first line that differs
		 * @param session the hook's output in the user's sessions, from its first line that differs
		 * @throws NullPointerException     if any of the arguments are null
		 * @throws IllegalArgumentException if {@code hook} is blank
		 */
		public HookDifference
		{
			requireThat(hook, "hook").isNotBlank();
			requireThat(trial, "trial").isNotNull();
			requireThat(session, "session").isNotNull();
			trial = List.copyOf(trial);
			session = List.copyOf(session);
		}
	}
}
