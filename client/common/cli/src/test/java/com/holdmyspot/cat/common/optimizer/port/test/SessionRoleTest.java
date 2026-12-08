package com.holdmyspot.cat.common.optimizer.port.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.port.SessionRole;
import org.testng.annotations.Test;

/**
 * Tests how a role is named in the token usage profile.
 */
public final class SessionRoleTest
{
	/**
	 * Creates the test.
	 */
	public SessionRoleTest()
	{
	}

	/**
	 * Verifies that a role is named in lower case with a space between words.
	 */
	@Test
	public void labelsAreLowerCaseWords()
	{
		// Requirement: R-E17
		requireThat(SessionRole.TRIAL.label(), "trial").isEqualTo("trial");
		requireThat(SessionRole.JUDGE.label(), "judge").isEqualTo("judge");
		requireThat(SessionRole.TRIAGE.label(), "triage").isEqualTo("triage");
		requireThat(SessionRole.APPROACH_RANKER.label(), "approachRanker").isEqualTo("approach ranker");
		requireThat(SessionRole.PROMPT_AUTHOR.label(), "promptAuthor").isEqualTo("prompt author");
		requireThat(SessionRole.CONTRACT_AUTHOR.label(), "contractAuthor").isEqualTo("contract author");
	}
}
