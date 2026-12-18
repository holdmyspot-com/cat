package com.holdmyspot.cat.common.optimizer.measurement.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.execution.EvaluatorTrialsJob;
import com.holdmyspot.cat.common.optimizer.execution.EvaluatorTrialsProtocol;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The format in which a contract author writes what the agent did in an evaluator trial: the arm of the measurement
 * that a session belongs to.
 */
public enum TrialFormat
{
	/**
	 * The trial carries the agent's activity as records ({@code trial_activity}).
	 */
	ACTIVITY("activity", "trial_activity"),
	/**
	 * The trial carries the agent's activity as a story that the harness expands ({@code trial_story}).
	 */
	STORY("story", "trial_story");

	private final String arm;
	private final String field;

	/**
	 * Creates a format.
	 *
	 * @param arm   the arm's name
	 * @param field the trial's property that carries the activity
	 */
	TrialFormat(String arm, String field)
	{
		this.arm = arm;
		this.field = field;
	}

	/**
	 * Returns the arm's name.
	 *
	 * @return {@code activity} or {@code story}
	 */
	public String arm()
	{
		return arm;
	}

	/**
	 * Returns the format by its arm's name.
	 *
	 * @param arm the arm's name
	 * @return the format
	 * @throws NullPointerException     if {@code arm} is null
	 * @throws IllegalArgumentException if no format has the name
	 */
	public static TrialFormat fromArm(String arm)
	{
		requireThat(arm, "arm").isNotNull();
		for (TrialFormat format : values())
		{
			if (format.arm.equals(arm))
				return format;
		}
		throw new IllegalArgumentException("No arm is named " + arm);
	}

	/**
	 * Returns the format that the evaluator trials protocol of the running code asks for, read from the schema of its
	 * tuning trials.
	 *
	 * @return the format
	 * @throws IllegalStateException if the schema names neither format's property, or both
	 */
	public static TrialFormat ofProtocol()
	{
		JsonNode schema = JsonMapper.builder().build().readTree(EvaluatorTrialsProtocol.resultSchema(
			EvaluatorTrialsJob.TUNING));
		JsonNode properties = schema.path("properties").path("trials").path("items").path("properties");
		boolean activity = properties.has(ACTIVITY.field);
		boolean story = properties.has(STORY.field);
		if (activity == story)
		{
			throw new IllegalStateException("The schema of evaluator trials names " + ACTIVITY.field + ": " + activity +
				", " + STORY.field + ": " + story);
		}
		if (story)
			return STORY;
		return ACTIVITY;
	}
}
