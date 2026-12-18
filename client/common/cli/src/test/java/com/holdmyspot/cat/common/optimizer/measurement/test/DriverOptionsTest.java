package com.holdmyspot.cat.common.optimizer.measurement.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.util.ArrayList;
import java.util.List;
import org.testng.annotations.Test;

/**
 * Tests {@link DriverOptions}, which keeps a driver from starting a paid session without an explicit flag and a
 * numeric limit.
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
	 * Verifies that a run without {@code --paid} is a dry run that needs recorded answers to replay.
	 */
	@Test
	public void dryRunNeedsReplay()
	{
		// Requirement: R-I217
		requireThat(refusal(base()), "message").contains("--replay");
		List<String> arguments = base();
		arguments.addAll(List.of("--replay", "answer.json"));
		DriverOptions options = DriverOptions.parse(arguments);
		requireThat(options.paid(), "paid").isFalse();
		requireThat(options.sessions(), "sessions").isEqualTo(2);
	}

	/**
	 * Verifies that {@code --paid} without a limit is refused.
	 */
	@Test
	public void paidNeedsLimit()
	{
		// Requirement: R-I217
		List<String> arguments = base();
		arguments.add("--paid");
		requireThat(refusal(arguments), "message").contains("--max-sessions");
	}

	/**
	 * Verifies that a limit that is not a whole number is refused.
	 */
	@Test
	public void paidLimitIsNumeric()
	{
		// Requirement: R-I217
		List<String> arguments = base();
		arguments.addAll(List.of("--paid", "--max-sessions", "ten"));
		requireThat(refusal(arguments), "message").contains("--max-sessions");
	}

	/**
	 * Verifies that a limit below one is refused.
	 */
	@Test
	public void paidLimitIsPositive()
	{
		// Requirement: R-I217
		List<String> arguments = base();
		arguments.addAll(List.of("--paid", "--max-sessions", "0"));
		requireThat(refusal(arguments), "message").contains("--max-sessions");
	}

	/**
	 * Verifies that a paid run refuses recorded answers, so that no run mixes real and replayed sessions.
	 */
	@Test
	public void paidRefusesReplay()
	{
		// Requirement: R-I217
		List<String> arguments = base();
		arguments.addAll(List.of("--paid", "--max-sessions", "4", "--replay", "answer.json"));
		requireThat(refusal(arguments), "message").contains("--replay");
	}

	/**
	 * Verifies that a paid run of more sessions than its limit is refused before any session starts.
	 */
	@Test
	public void paidRunWithinLimit()
	{
		// Requirement: R-I217
		List<String> arguments = base();
		arguments.addAll(List.of("--paid", "--max-sessions", "1"));
		requireThat(refusal(arguments), "message").contains("--max-sessions");
	}

	/**
	 * Verifies that the paid sessions that the work folder already records count against the limit.
	 */
	@Test
	public void earlierSessionsCount()
	{
		// Requirement: R-I217
		List<String> arguments = base();
		arguments.addAll(List.of("--paid", "--max-sessions", "4"));
		DriverOptions options = DriverOptions.parse(arguments);
		requireThat(options.paid(), "paid").isTrue();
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
