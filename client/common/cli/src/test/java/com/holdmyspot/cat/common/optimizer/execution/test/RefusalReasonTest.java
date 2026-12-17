package com.holdmyspot.cat.common.optimizer.execution.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.execution.RefusalReason;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;

import java.util.Optional;

/**
 * Tests the reason that CAT gives for refusing an assertion evaluator's answer to the assertion {@code short_answer},
 * whose requirement admits the behaviors {@code too_long} and {@code off_topic}.
 */
public final class RefusalReasonTest
{
	private final SelectionFixture fixture = new SelectionFixture();

	/**
	 * Returns answers with the reason that each is refused for, or {@code null} for an accepted answer.
	 *
	 * @return the answers
	 */
	@DataProvider
	public Object[][] answers()
	{
		String pass = "{\"id\": \"short_answer\", \"verdict\": \"pass\", \"rationale\": \"Short.\", \"behavior\": null}";
		return new Object[][]
			{
				{"{\"assertions\": [" + pass + "]}", null},
				{"{\"assertions\": [{\"id\": \"short_answer\", \"verdict\": \"fail\", \"rationale\": \"Long.\", " +
					"\"behavior\": \"too_long\"}]}", null},
				{"This is not a verdict.", RefusalReason.SCHEMA},
				{"{\"verdicts\": [" + pass + "]}", RefusalReason.SCHEMA},
				{"{\"assertions\": [" + pass + "], \"notes\": \"\"}", RefusalReason.SCHEMA},
				{"{\"assertions\": []}", RefusalReason.NOT_DECIDED},
				{"{\"assertions\": [{\"id\": \"short_answer\", \"verdict\": \"maybe\", \"rationale\": \"Unsure.\", " +
					"\"behavior\": null}]}", RefusalReason.SCHEMA},
				{"{\"assertions\": [{\"id\": \"short_answer\", \"verdict\": \"pass\", \"rationale\": \" \", " +
					"\"behavior\": null}]}", RefusalReason.SCHEMA},
				{"{\"assertions\": [{\"id\": \"short_answer\", \"verdict\": \"fail\", \"rationale\": \"Long.\", " +
					"\"behavior\": null}]}", RefusalReason.SCHEMA},
				{"{\"assertions\": [{\"id\": \"explain_briefly\", \"verdict\": \"pass\", \"rationale\": \"Short.\", " +
					"\"behavior\": null}]}", RefusalReason.OTHER_ID},
				{"{\"assertions\": [" + pass + ", " + pass + "]}", RefusalReason.DECIDED_TWICE},
				{"{\"assertions\": [{\"id\": \"short_answer\", \"verdict\": \"fail\", \"rationale\": \"Rude.\", " +
					"\"behavior\": \"rude\"}]}", RefusalReason.BEHAVIOR_NOT_ADMITTED}
			};
	}

	/**
	 * Each refused answer has the reason that names what is wrong with it, and an accepted answer has none.
	 *
	 * @param answer   the evaluator's final message
	 * @param expected the reason, or {@code null} if the answer is accepted
	 */
	@Test(dataProvider = "answers")
	public void reasonNamesTheDefect(String answer, RefusalReason expected)
	{
		// Requirement: R-I212
		Optional<RefusalReason> reason = RefusalReason.of(fixture.json, SelectionFixture.completed(answer),
			fixture.evaluated());
		requireThat(reason, "reason").withContext(answer, "answer").isEqualTo(Optional.ofNullable(expected));
	}
}
