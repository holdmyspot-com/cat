package com.holdmyspot.cat.distribution.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.util.Collections;
import java.util.List;
import org.testng.annotations.Test;

/**
 * Tests that the bundled rules make an agent investigate a failure before it chooses a recovery that a tool offers for
 * it, and that the failure routing does not load that guidance for a run that succeeded or a failure that the task
 * expects.
 */
public final class FailureRecoveryChoiceTest
{
	/**
	 * The bundled routing index for failures, relative to the class path.
	 */
	private static final String FAILURES_ROUTING = "rules/include/common/rule-routing/failures.md";
	/**
	 * The bundled rule on failure analysis and prevention, relative to the class path.
	 */
	private static final String FAILURE_PREVENTION = "rules/include/common/failure-prevention.md";

	/** Creates a test instance. */
	public FailureRecoveryChoiceTest()
	{
	}

	/**
	 * Verifies that the failure routing loads the failure analysis rule before an agent chooses, sends or approves a
	 * recovery that a tool, campaign or workflow offers after it reports a failure, or tells another agent to do so.
	 *
	 * @throws IOException if a rule cannot be read
	 */
	@Test
	public void routeFiresForOfferedRecoveryChoice() throws IOException
	{
		String routing = bundled(FAILURES_ROUTING);
		requireThat(routing, FAILURES_ROUTING).
			contains("before you choose, send or approve a retry, resume, continue, restart or rerun that a tool, " +
				"campaign or workflow offers after it reports a failure, or before you tell another agent to do so").
			contains("lazy load `../failure-prevention.md`");
	}

	/**
	 * Verifies that the failure routing does not load the failure analysis rule for a failure that the task expects,
	 * such as a negative test.
	 *
	 * @throws IOException if a rule cannot be read
	 */
	@Test
	public void routeDoesNotFireWithoutUnexpectedFailure() throws IOException
	{
		String routing = bundled(FAILURES_ROUTING);
		requireThat(routing, FAILURES_ROUTING).
			contains("Do not load it for the choice of a retry when the task expects the failure, as a negative test does");
	}

	/**
	 * Verifies that the failure analysis rule treats an offered recovery choice as a retry that needs an established
	 * cause, names the three conditions under which the choice is allowed, and requires a repair before a third
	 * identical attempt.
	 *
	 * @throws IOException if a rule cannot be read
	 */
	@Test
	public void offeredChoiceNeedsEstablishedCause() throws IOException
	{
		String rule = bundled(FAILURE_PREVENTION);
		requireThat(rule, FAILURE_PREVENTION).
			contains("A recovery choice that a tool, campaign or workflow offers after it reports a failure, such as " +
				"retry, resume, continue, restart or rerun, is not an investigation").
			contains("Before you choose it, send it, approve it or tell another agent to choose it").
			contains("establish what failed and why from the retained record").
			contains("Choose it only when the cause is repaired, when evidence shows that the cause is transient, or " +
				"when the cause lies outside the workflow's authority").
			contains("repair its cause before you attempt it a third time").
			contains("This does not apply to a failure that the task expects, such as a negative test written to fail");
	}

	/**
	 * Reads a bundled rule and collapses its whitespace so that a line break does not split an expected phrase.
	 *
	 * @param name the rule's location on the class path
	 * @return the rule's text
	 * @throws IOException if the rule cannot be read
	 */
	private static String bundled(String name) throws IOException
	{
		List<URL> rules = Collections.list(FailureRecoveryChoiceTest.class.getClassLoader().getResources(name));
		requireThat(rules, name).size().isEqualTo(1);
		try (InputStream in = rules.getFirst().openStream())
		{
			return new String(in.readAllBytes(), UTF_8).replaceAll("\\s+", " ");
		}
	}
}
