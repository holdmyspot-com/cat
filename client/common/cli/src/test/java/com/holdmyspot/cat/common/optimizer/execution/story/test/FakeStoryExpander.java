package com.holdmyspot.cat.common.optimizer.execution.story.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.evidence.SessionEvidence;
import com.holdmyspot.cat.common.optimizer.execution.story.IdentifiedStory;
import com.holdmyspot.cat.common.optimizer.execution.story.StoryExpander;
import com.holdmyspot.cat.common.optimizer.execution.story.StoryExpansion;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Stands for a harness's story expansion. Each story becomes one read of {@code notes.md} by the main agent, and the
 * read's output names the expander's form, so that a test can tell whose expansion an evaluator read.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 */
public final class FakeStoryExpander implements StoryExpander
{
	private final String form;
	private final int evaluatorVersion;
	private final List<List<IdentifiedStory>> calls = new CopyOnWriteArrayList<>();
	private final Map<String, String> refusals = new LinkedHashMap<>();
	private volatile boolean defective;

	/**
	 * Creates an expander.
	 *
	 * @param form             the form of its expansions
	 * @param evaluatorVersion the version of the evaluator that reads its expansions
	 * @throws NullPointerException     if {@code form} is null
	 * @throws IllegalArgumentException if {@code form} is blank
	 */
	public FakeStoryExpander(String form, int evaluatorVersion)
	{
		requireThat(form, "form").isNotBlank();
		this.form = form;
		this.evaluatorVersion = evaluatorVersion;
	}

	/**
	 * Returns what an expansion of this expander makes the evaluator read.
	 *
	 * @return the output of the read in each expansion
	 */
	public String marker()
	{
		return "expanded as " + form;
	}

	/**
	 * Makes the expander refuse the story of a trial.
	 *
	 * @param trialId the trial's identifier
	 * @param reason  why
	 * @return this
	 */
	public FakeStoryExpander refusing(String trialId, String reason)
	{
		refusals.put(trialId, reason);
		return this;
	}

	/**
	 * Makes the expander return an activity that is not in CAT's activity form, as a defect of the expander does.
	 *
	 * @return this
	 */
	public FakeStoryExpander defective()
	{
		defective = true;
		return this;
	}

	/**
	 * Returns the batches that were expanded, in order.
	 *
	 * @return the batches
	 */
	public List<List<IdentifiedStory>> calls()
	{
		return List.copyOf(calls);
	}

	@Override
	public String form()
	{
		return form;
	}

	@Override
	public int evaluatorVersion()
	{
		return evaluatorVersion;
	}

	@Override
	public StoryExpansion expand(List<IdentifiedStory> stories) throws IOException
	{
		requireThat(stories, "stories").isNotNull();
		calls.add(List.copyOf(stories));
		Map<String, SessionEvidence> activities = new LinkedHashMap<>();
		List<StoryExpansion.Refusal> refused = new ArrayList<>();
		for (IdentifiedStory story : stories)
		{
			String reason = refusals.get(story.trialId());
			if (reason != null)
			{
				refused.add(new StoryExpansion.Refusal(story.trialId(), 1, 1, reason));
				continue;
			}
			String agent = "root";
			if (defective)
				agent = "stranger";
			activities.put(story.trialId(), new SessionEvidence(List.of(
				new SessionEvidence.Tool(1, agent, "Read", "notes.md", false, null, marker())), List.of(marker())));
		}
		return new StoryExpansion(form, activities, refused);
	}
}
