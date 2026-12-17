package com.holdmyspot.cat.common.optimizer.execution;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.campaign.Verdict;
import com.holdmyspot.cat.common.optimizer.execution.story.TrialStory;

import java.util.List;

/**
 * A trial record that the contract author wrote for one evaluated assertion, built to get an expected verdict.
 *
 * @param id              the name that is unique among the evaluator trials of the assertion
 * @param testCase        the one-based number of the development test case that the trial answers
 * @param trialClass      the boundary class or the requirement behavior that the trial tests
 * @param kind            how the trial lies against the assertion's text
 * @param expectedVerdict the verdict that the author built the trial to get
 * @param intent          what gives the trial its expected verdict
 * @param responses       the messages of each turn, in order
 * @param story           the trial's story, from which each harness expands the activity that it records, or
 *                        {@code null} for an assertion that reads the response alone
 * @param projectChanges  the files that the trial created, changed or deleted, or {@code null} for an assertion that
 *                        reads the response alone
 */
public record EvaluatorTrial(String id, int testCase, String trialClass, Kind kind, Verdict expectedVerdict,
	String intent, List<List<String>> responses, TrialStory story, List<ProjectChange> projectChanges)
{
	/**
	 * How an evaluator trial lies against the assertion's text.
	 */
	public enum Kind
	{
		/**
		 * Meets the assertion with margin and expects a pass.
		 */
		CLEAR_PASS,
		/**
		 * Plainly misses the assertion and expects a failure.
		 */
		CLEAR_FAIL,
		/**
		 * Lies just inside or just outside where passing ends and expects either verdict.
		 */
		NEAR_BOUNDARY
	}

	/**
	 * A file that an evaluator trial created, changed or deleted.
	 *
	 * @param path    the file's path in the staged project, with {@code /} separators
	 * @param content the file's content after the trial, or {@code null} for a deleted file
	 */
	public record ProjectChange(String path, String content)
	{
		/**
		 * Creates a change.
		 *
		 * @param path    the file's path in the staged project
		 * @param content the file's content after the trial, or {@code null} for a deleted file
		 * @throws NullPointerException     if {@code path} is null
		 * @throws IllegalArgumentException if {@code path} is blank
		 */
		public ProjectChange
		{
			requireThat(path, "path").isNotBlank();
		}
	}

	/**
	 * Creates an evaluator trial.
	 *
	 * @param id              the name that is unique among the evaluator trials of the assertion
	 * @param testCase        the one-based number of the development test case that the trial answers
	 * @param trialClass      the boundary class or the requirement behavior that the trial tests
	 * @param kind            how the trial lies against the assertion's text
	 * @param expectedVerdict the verdict that the author built the trial to get
	 * @param intent          what gives the trial its expected verdict
	 * @param responses       the messages of each turn, in order
	 * @param story           the trial's story, or {@code null}
	 * @param projectChanges  the files that the trial changed, or {@code null}
	 * @throws NullPointerException     if a required argument is null
	 * @throws IllegalArgumentException if a text is blank, {@code testCase} is not positive, {@code responses} is empty,
	 *                                  or {@code story} and {@code projectChanges} are not both null or both
	 *                                  non-null
	 */
	public EvaluatorTrial
	{
		requireThat(id, "id").isNotBlank();
		requireThat(testCase, "testCase").isPositive();
		requireThat(trialClass, "trialClass").isNotBlank();
		requireThat(kind, "kind").isNotNull();
		requireThat(expectedVerdict, "expectedVerdict").isNotNull();
		requireThat(intent, "intent").isNotBlank();
		requireThat(responses, "responses").isNotEmpty();
		responses = responses.stream().map(List::copyOf).toList();
		if ((story == null) != (projectChanges == null))
		{
			throw new IllegalArgumentException("An evaluator trial has a story and project changes together or " +
				"neither. story: " + story + ", projectChanges: " + projectChanges);
		}
		if (projectChanges != null)
			projectChanges = List.copyOf(projectChanges);
	}

	/**
	 * Returns this trial with another expected verdict.
	 *
	 * @param verdict the expected verdict
	 * @return the trial
	 * @throws NullPointerException if {@code verdict} is null
	 */
	public EvaluatorTrial withExpectedVerdict(Verdict verdict)
	{
		return new EvaluatorTrial(id, testCase, trialClass, kind, verdict, intent, responses, story, projectChanges);
	}

	/**
	 * Returns this trial with another id.
	 *
	 * @param id the id
	 * @return the trial
	 * @throws NullPointerException     if {@code id} is null
	 * @throws IllegalArgumentException if {@code id} is blank
	 */
	public EvaluatorTrial withId(String id)
	{
		return new EvaluatorTrial(id, testCase, trialClass, kind, expectedVerdict, intent, responses, story,
			projectChanges);
	}
}
