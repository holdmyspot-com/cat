package com.holdmyspot.cat.common.optimizer.measurement.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * The options of an evaluator trials author driver, and the guard that bounds the real, paid sessions that it starts.
 * <p>
 * A run starts real sessions, and needs {@code --max-sessions <n>}, a whole number of at least 1 that bounds the real
 * sessions that the work folder records, this run's included. A run with at least one {@code --replay} record is a dry
 * run: it replays the recorded answers through a fake session port and starts no session. A run may name with
 * {@code --requests <dir>} the request directory of the harness session whose request server starts its real sessions,
 * which a harness that the driver's own session does not run needs.
 * <p>
 * <b>Thread Safety:</b> This class is immutable.
 */
public final class DriverOptions
{
	private static final String CHECK_LOGIN = "--check-login";
	private static final String REPORTS_EXIT_STATUS = "--reports-exit-status";
	private static final String TARGET = "--target";
	private static final String REPLAY = "--replay";
	private static final String MAX_SESSIONS = "--max-sessions";
	private static final String PAIRS = "--pairs";
	private static final String CONCURRENCY = "--concurrency";
	private static final String ARTIFACT = "--artifact";
	private static final String HOME = "--home";
	private static final String REQUESTS = "--requests";
	private static final List<String> RUN_OPTIONS = List.of("--held-out", "--project", "--test", "--assertion",
		"--work", PAIRS, "--tree-commit", ARTIFACT, HOME);
	private static final Set<String> VALUED = Set.of("--held-out", "--project", "--test", "--assertion", "--work",
		PAIRS, CONCURRENCY, "--tree-commit", ARTIFACT, HOME, MAX_SESSIONS, TARGET, REQUESTS);
	private final Map<String, String> values;
	private final List<Path> replay;
	private final boolean paid;
	private final boolean checkLogin;
	private final boolean reportsExitStatus;
	private final int firstPair;
	private final int lastPair;
	private final int maxSessions;

	/**
	 * Creates options that {@link #parse(List)} validated.
	 *
	 * @param values     the value of each option that takes one
	 * @param replay     the recorded answers to replay
	 * @param flags      the flags that the arguments name
	 * @param pairs      the first and last pair numbers, or zeros for a login check
	 * @param maxSessions the limit of real sessions, or 0 for a dry run or a login check
	 */
	private DriverOptions(Map<String, String> values, List<Path> replay, Set<String> flags, int[] pairs,
		int maxSessions)
	{
		this.values = Map.copyOf(values);
		this.replay = List.copyOf(replay);
		this.paid = replay.isEmpty() && !flags.contains(CHECK_LOGIN);
		this.checkLogin = flags.contains(CHECK_LOGIN);
		this.reportsExitStatus = flags.contains(REPORTS_EXIT_STATUS);
		this.firstPair = pairs[0];
		this.lastPair = pairs[1];
		this.maxSessions = maxSessions;
	}

	/**
	 * Parses and checks a driver's arguments.
	 *
	 * @param arguments the arguments
	 * @return the options
	 * @throws NullPointerException     if {@code arguments} is null
	 * @throws IllegalArgumentException if an option is unknown, lacks its value or is missing, if a run of real
	 *                                  sessions lacks a valid {@code --max-sessions} or asks for more sessions than
	 *                                  its limit, or if a dry run names {@code --max-sessions}
	 */
	public static DriverOptions parse(List<String> arguments)
	{
		requireThat(arguments, "arguments").isNotNull();
		Map<String, String> values = new HashMap<>();
		List<Path> replay = new ArrayList<>();
		Set<String> flags = new HashSet<>();
		for (int i = 0; i < arguments.size(); ++i)
		{
			String option = arguments.get(i);
			if (option.equals(CHECK_LOGIN) || option.equals(REPORTS_EXIT_STATUS))
			{
				flags.add(option);
				continue;
			}
			if (!VALUED.contains(option) && !option.equals(REPLAY))
				throw new IllegalArgumentException("Unknown option: " + option);
			if (i + 1 >= arguments.size())
				throw new IllegalArgumentException(option + " needs a value");
			++i;
			String value = arguments.get(i);
			if (option.equals(REPLAY))
				replay.add(Path.of(value));
			else if (values.putIfAbsent(option, value) != null)
				throw new IllegalArgumentException(option + " is given twice");
		}
		if (flags.contains(CHECK_LOGIN))
		{
			// The scope opens in the project, because the home folder cannot be a CAT project
			requireValues(values, List.of(ARTIFACT, HOME, "--project"));
			return new DriverOptions(values, replay, flags, new int[]{0, 0}, 0);
		}
		requireValues(values, RUN_OPTIONS);
		int[] pairs = pairs(values.get(PAIRS));
		positive(values.getOrDefault(CONCURRENCY, "1"), CONCURRENCY);
		int sessions = pairs[1] - pairs[0] + 1;
		int maxSessions = 0;
		if (replay.isEmpty())
		{
			String limit = values.get(MAX_SESSIONS);
			if (limit == null)
			{
				throw new IllegalArgumentException("Real sessions need " + MAX_SESSIONS + " <n>, a whole number of at " +
					"least 1 that bounds the real sessions of the work folder; a dry run needs " + REPLAY + " <record>");
			}
			maxSessions = positive(limit, MAX_SESSIONS);
			if (sessions > maxSessions)
			{
				throw new IllegalArgumentException("The run asks for " + sessions + " real sessions, more than " +
					MAX_SESSIONS + " " + maxSessions);
			}
		}
		else if (values.containsKey(MAX_SESSIONS))
		{
			throw new IllegalArgumentException(REPLAY + " replays records and starts no session, so it cannot be " +
				"combined with " + MAX_SESSIONS);
		}
		return new DriverOptions(values, replay, flags, pairs, maxSessions);
	}

	/**
	 * Requires options to have values.
	 *
	 * @param values  the values
	 * @param options the options that need one
	 * @throws IllegalArgumentException if an option has none
	 */
	private static void requireValues(Map<String, String> values, List<String> options)
	{
		List<String> missing = new ArrayList<>();
		for (String option : options)
		{
			if (!values.containsKey(option))
				missing.add(option);
		}
		if (!missing.isEmpty())
			throw new IllegalArgumentException("Missing options: " + String.join(", ", missing));
	}

	/**
	 * Parses a range of pair numbers, {@code <first>-<last>} or {@code <number>}.
	 *
	 * @param range the range
	 * @return the first and last numbers
	 * @throws IllegalArgumentException if the range is invalid
	 */
	private static int[] pairs(String range)
	{
		int dash = range.indexOf('-');
		int first;
		int last;
		if (dash < 0)
		{
			first = positive(range, PAIRS);
			last = first;
		}
		else
		{
			first = positive(range.substring(0, dash), PAIRS);
			last = positive(range.substring(dash + 1), PAIRS);
		}
		if (last < first)
			throw new IllegalArgumentException(PAIRS + " ends before it starts: " + range);
		return new int[]{first, last};
	}

	/**
	 * Parses a whole number of at least 1.
	 *
	 * @param value  the text
	 * @param option the option that gave it
	 * @return the number
	 * @throws IllegalArgumentException if the text is not such a number
	 */
	private static int positive(String value, String option)
	{
		int number;
		try
		{
			number = Integer.parseInt(value);
		}
		catch (NumberFormatException _)
		{
			throw new IllegalArgumentException(option + " needs a whole number of at least 1, not " + value);
		}
		if (number < 1)
			throw new IllegalArgumentException(option + " needs a whole number of at least 1, not " + value);
		return number;
	}

	/**
	 * Requires the real sessions that the work folder records and this run's sessions to stay within the limit.
	 *
	 * @param earlier the real sessions that the work folder records
	 * @throws IllegalArgumentException if the run starts real sessions and the total exceeds {@code --max-sessions}
	 */
	public void requireBudget(int earlier)
	{
		if (paid && earlier + sessions() > maxSessions)
		{
			throw new IllegalArgumentException("The work folder records " + earlier + " real sessions; " +
				sessions() + " more exceed " + MAX_SESSIONS + " " + maxSessions);
		}
	}

	/**
	 * Indicates whether the run starts real sessions.
	 *
	 * @return {@code true} unless the run replays recorded answers or only checks the login
	 */
	public boolean paid()
	{
		return paid;
	}

	/**
	 * Indicates whether the run only checks whether the harness is logged in.
	 *
	 * @return {@code true} for a login check
	 */
	public boolean checkLogin()
	{
		return checkLogin;
	}

	/**
	 * Returns the number of sessions that the run starts.
	 *
	 * @return the number of pairs, or 0 for a login check
	 */
	public int sessions()
	{
		if (checkLogin)
			return 0;
		return lastPair - firstPair + 1;
	}

	/**
	 * Returns the number of the first pair.
	 *
	 * @return the number
	 */
	public int firstPair()
	{
		return firstPair;
	}

	/**
	 * Returns the number of the last pair.
	 *
	 * @return the number
	 */
	public int lastPair()
	{
		return lastPair;
	}

	/**
	 * Returns the most sessions that the run starts at once.
	 *
	 * @return the concurrency
	 */
	public int concurrency()
	{
		return Integer.parseInt(values.getOrDefault(CONCURRENCY, "1"));
	}

	/**
	 * Returns the contract's target prompt file, relative to the project.
	 *
	 * @return the target, {@code CLAUDE.md} unless {@code --target} names another
	 */
	public Path target()
	{
		return Path.of(values.getOrDefault(TARGET, "CLAUDE.md"));
	}

	/**
	 * Indicates whether the harnesses of the campaign that wrote the contract report the exit status of commands,
	 * which the restore of the contract checks evidence against. Claude Code does not, so the flag is absent for a
	 * contract of a campaign that evaluated on Claude Code alone.
	 *
	 * @return {@code true} if {@code --reports-exit-status} is given
	 */
	public boolean reportsExitStatus()
	{
		return reportsExitStatus;
	}

	/**
	 * Returns the recorded answers that a dry run replays.
	 *
	 * @return the records
	 */
	public List<Path> replay()
	{
		return replay;
	}

	/**
	 * Returns the request directory of the harness session whose request server starts the run's real sessions.
	 *
	 * @return the absolute, normalized directory, or empty if the run names none
	 */
	public Optional<Path> requests()
	{
		if (!values.containsKey(REQUESTS))
			return Optional.empty();
		return Optional.of(path(REQUESTS));
	}

	/**
	 * Returns the value of an option that takes one.
	 *
	 * @param option the option, such as {@code --work}
	 * @return the value
	 * @throws IllegalArgumentException if the option has no value
	 */
	public String value(String option)
	{
		String value = values.get(option);
		if (value == null)
			throw new IllegalArgumentException("Missing option: " + option);
		return value;
	}

	/**
	 * Returns the path that an option names.
	 *
	 * @param option the option, such as {@code --work}
	 * @return the absolute, normalized path
	 * @throws IllegalArgumentException if the option has no value
	 */
	public Path path(String option)
	{
		return Path.of(value(option)).toAbsolutePath().normalize();
	}
}
