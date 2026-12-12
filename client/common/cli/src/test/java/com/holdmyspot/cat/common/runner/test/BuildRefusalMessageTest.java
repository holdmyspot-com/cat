package com.holdmyspot.cat.common.runner.test;

import com.holdmyspot.cat.common.runner.SessionRequestAccess;
import org.testng.annotations.Test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

/**
 * Tests the message with which a command that starts sessions refuses to run from another build of CAT than the runner
 * that serves its nested session.
 */
public final class BuildRefusalMessageTest
{
	private static final String OWN = "1.0+b2280209e2eb1";
	private static final String RUNNER = "1.0+bbe2ab904e23e";

	/**
	 * Creates the test.
	 */
	public BuildRefusalMessageTest()
	{
	}

	/**
	 * Verifies that the message of a command that starts a campaign names both builds and both causes of the difference,
	 * and says where to run the command, without calling either build the older one, since a candidate that
	 * {@code --install-cat} installed can be the newer.
	 */
	@Test
	public void startMessageNamesBothCausesAndWhereToRun()
	{
		// Requirement: R-I125
		String message = SessionRequestAccess.buildRefusalMessage("The prompt optimizer", OWN, RUNNER, true);

		requireThat(message, "message").startsWith("The prompt optimizer refuses to run: it runs from CAT build " + OWN +
				", but the runner that serves this nested session runs CAT build " + RUNNER + ".").
			contains("a runner resumed this nested session").contains("a candidate that --install-cat installed").
			contains("start a new nested session, which installs the runner's build").
			contains("start the nested session without --install-cat").
			contains("a new nested session that --install-cat starts installs the candidate again").
			contains("Run the command in the new nested session.").endsWith("Nothing was started or changed.").
			doesNotContain("older").doesNotContain("belongs to the session that started it");
	}

	/**
	 * Verifies that the message of a command that advances a campaign says that a new nested session cannot continue
	 * the campaign, which belongs to the session that started it, or start a second campaign for its target, that a
	 * campaign for another target can be started there and that {@code stop} is not refused.
	 */
	@Test
	public void campaignMessageSaysNewSessionCannotRunIt()
	{
		// Requirement: R-I125
		String message = SessionRequestAccess.buildRefusalMessage("The prompt optimizer", OWN, RUNNER, false);

		requireThat(message, "message").contains("CAT build " + OWN).contains("CAT build " + RUNNER).
			contains("a runner resumed this nested session").contains("a candidate that --install-cat installed").
			contains("start the nested session without --install-cat").
			contains("A campaign belongs to the session that started it, so a new nested session cannot continue it or " +
				"start a second campaign for its target, and can start a campaign for another target.").
			contains("The stop command is not refused here and ends this campaign.").
			endsWith("Nothing was started or changed.").doesNotContain("older").
			doesNotContain("Run the command in the new nested session.");
	}
}
