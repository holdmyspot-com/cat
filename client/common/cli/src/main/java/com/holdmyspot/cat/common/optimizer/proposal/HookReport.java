package com.holdmyspot.cat.common.optimizer.proposal;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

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
 */
public record HookReport(int checked, List<HookDifference> differences, List<String> uncompared)
{
	/**
	 * The report of a campaign whose hooks were not run.
	 */
	public static final HookReport NONE = new HookReport(0, List.of(), List.of());

	/**
	 * Creates a report of hooks whose outputs were all compared.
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
	 * Creates a hook report.
	 *
	 * @param checked     the number of hooks that ran
	 * @param differences the hooks whose output differs between the two runs, in the order that they ran
	 * @param uncompared  the hooks whose outputs could not be compared, in the order that they ran
	 * @throws NullPointerException     if {@code differences} or {@code uncompared} are null
	 * @throws IllegalArgumentException if {@code checked} is less than the number of differences and uncompared hooks
	 */
	public HookReport
	{
		requireThat(differences, "differences").isNotNull();
		requireThat(uncompared, "uncompared").isNotNull();
		int listed = differences.size() + uncompared.size();
		requireThat(checked, "checked").isGreaterThanOrEqualTo(listed, "listed");
		differences = List.copyOf(differences);
		uncompared = List.copyOf(uncompared);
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
