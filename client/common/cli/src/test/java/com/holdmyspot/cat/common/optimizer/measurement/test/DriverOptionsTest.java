package com.holdmyspot.cat.common.optimizer.measurement.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.testng.annotations.Test;

/**
 * Tests {@link DriverOptions}, which keeps a driver from starting more real sessions than a numeric limit, and from
 * starting any session when it replays recorded answers.
 */
public final class DriverOptionsTest
{
	/**
	 * Creates the test.
	 */
	public DriverOptionsTest()
	{
	}

	/**
	 * Returns the options that every run of the driver names, for pairs 1 to 2.
	 *
	 * @return the options
	 */
	private static List<String> base()
	{
		return new ArrayList<>(List.of("--held-out", "held_out", "--project", "project", "--test", "a_test",
			"--assertion", "an_assertion", "--work", "work", "--pairs", "1-2", "--tree-commit", "abc123", "--artifact",
			"artifact", "--home", "home"));
	}

	/**
	 * Returns the error message of options that the parser refuses.
	 *
	 * @param arguments the options
	 * @return the message
	 */
	private static String refusal(List<String> arguments)
	{
		try
		{
			DriverOptions.parse(arguments);
		}
		catch (IllegalArgumentException e)
		{
			return e.getMessage();
		}
		throw new AssertionError("The options were accepted: " + arguments);
	}

	/**
	 * Verifies that a run starts real sessions by default, bounded by its limit.
	 */
	@Test
	public void realSessionsByDefault()
	{
		// Requirement: R-I217
		List<String> arguments = base();
		arguments.addAll(List.of("--max-sessions", "2"));
		DriverOptions options = DriverOptions.parse(arguments);
		requireThat(options.paid(), "paid").isTrue();
		requireThat(options.sessions(), "sessions").isEqualTo(2);
	}

	/**
	 * Verifies that a run with recorded answers replays them and starts no session.
	 */
	@Test
	public void replayStartsNoSession()
	{
		// Requirement: R-I217
		List<String> arguments = base();
		arguments.addAll(List.of("--replay", "answer.json"));
		DriverOptions options = DriverOptions.parse(arguments);
		requireThat(options.paid(), "paid").isFalse();
		requireThat(options.sessions(), "sessions").isEqualTo(2);
	}

	/**
	 * Verifies that a run of real sessions without a limit is refused.
	 */
	@Test
	public void realSessionsNeedLimit()
	{
		// Requirement: R-I217
		requireThat(refusal(base()), "message").contains("--max-sessions");
	}

	/**
	 * Verifies that a limit that is not a whole number is refused.
	 */
	@Test
	public void limitIsNumeric()
	{
		// Requirement: R-I217
		List<String> arguments = base();
		arguments.addAll(List.of("--max-sessions", "ten"));
		requireThat(refusal(arguments), "message").contains("--max-sessions");
	}

	/**
	 * Verifies that a limit below one is refused.
	 */
	@Test
	public void limitIsPositive()
	{
		// Requirement: R-I217
		List<String> arguments = base();
		arguments.addAll(List.of("--max-sessions", "0"));
		requireThat(refusal(arguments), "message").contains("--max-sessions");
	}

	/**
	 * Verifies that a limit is refused with recorded answers, so that no run mixes real and replayed sessions.
	 */
	@Test
	public void replayRefusesLimit()
	{
		// Requirement: R-I217
		List<String> arguments = base();
		arguments.addAll(List.of("--max-sessions", "4", "--replay", "answer.json"));
		requireThat(refusal(arguments), "message").contains("--replay");
	}

	/**
	 * Verifies that a run of more sessions than its limit is refused before any session starts.
	 */
	@Test
	public void runWithinLimit()
	{
		// Requirement: R-I217
		List<String> arguments = base();
		arguments.addAll(List.of("--max-sessions", "1"));
		requireThat(refusal(arguments), "message").contains("--max-sessions");
	}

	/**
	 * Verifies that the real sessions that the work folder already records count against the limit.
	 */
	@Test
	public void earlierSessionsCount()
	{
		// Requirement: R-I217
		List<String> arguments = base();
		arguments.addAll(List.of("--max-sessions", "4"));
		DriverOptions options = DriverOptions.parse(arguments);
		options.requireBudget(2);
		try
		{
			options.requireBudget(3);
		}
		catch (IllegalArgumentException e)
		{
			requireThat(e.getMessage(), "message").contains("--max-sessions");
			return;
		}
		throw new AssertionError("Five sessions were allowed under a limit of four");
	}

	/**
	 * Verifies that {@code --paid} is refused as an unknown option, because real sessions need no flag.
	 */
	@Test
	public void paidFlagIsUnknown()
	{
		// Requirement: R-I217
		List<String> arguments = base();
		arguments.addAll(List.of("--paid", "--max-sessions", "4"));
		requireThat(refusal(arguments), "message").contains("--paid");
	}

	/**
	 * Verifies that a login check needs only the artifact, the home folder and the project that sessions would start
	 * in, and starts no session.
	 */
	@Test
	public void loginCheckNeedsNoContract()
	{
		// Requirement: R-I217
		DriverOptions options = DriverOptions.parse(List.of("--check-login", "--artifact", "artifact", "--home",
			"home", "--project", "project"));
		requireThat(options.checkLogin(), "checkLogin").isTrue();
		requireThat(options.paid(), "paid").isFalse();
		requireThat(options.sessions(), "sessions").isEqualTo(0);
	}

	/**
	 * Verifies that a login check is refused without the project, because the home folder cannot be the folder that
	 * the harness's scope opens.
	 */
	@Test
	public void loginCheckNeedsProject()
	{
		// Requirement: R-I217
		requireThat(refusal(List.of("--check-login", "--artifact", "artifact", "--home", "home")), "message").
			contains("--project");
	}

	/**
	 * Verifies that a run may name the request directory of the session whose request server starts its sessions, and
	 * that a run that names none has none.
	 */
	@Test
	public void requestDirectoryIsOptional()
	{
		// Requirement: R-I220
		List<String> arguments = base();
		arguments.addAll(List.of("--max-sessions", "2"));
		requireThat(DriverOptions.parse(arguments).requests(), "requests").isEmpty();
		arguments.addAll(List.of("--requests", "requests"));
		requireThat(DriverOptions.parse(arguments).requests().map(Path::getFileName), "requests").
			isEqualTo(Optional.of(Path.of("requests")));
	}

	/**
	 * Verifies that an unknown option is refused, so that a misspelled limit does not run unlimited.
	 */
	@Test
	public void unknownOptionIsRefused()
	{
		List<String> arguments = base();
		arguments.addAll(List.of("--max-session", "4"));
		requireThat(refusal(arguments), "message").contains("--max-session");
	}
}
