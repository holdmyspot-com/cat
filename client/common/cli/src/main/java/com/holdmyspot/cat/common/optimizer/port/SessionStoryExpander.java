package com.holdmyspot.cat.common.optimizer.port;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.execution.story.IdentifiedStory;
import com.holdmyspot.cat.common.optimizer.execution.story.StoryExpander;
import com.holdmyspot.cat.common.optimizer.execution.story.StoryExpansion;

import java.io.IOException;
import java.util.List;

/**
 * Expands trial stories with a harness's session port.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe if the port is.
 */
public final class SessionStoryExpander implements StoryExpander
{
	private final SessionPort port;

	/**
	 * Creates an expander.
	 *
	 * @param port the harness's session port
	 * @throws NullPointerException if {@code port} is null
	 */
	public SessionStoryExpander(SessionPort port)
	{
		requireThat(port, "port").isNotNull();
		this.port = port;
	}

	@Override
	public String form()
	{
		return port.storyForm();
	}

	@Override
	public int evaluatorVersion()
	{
		return port.evaluatorVersion();
	}

	@Override
	public StoryExpansion expand(List<IdentifiedStory> stories) throws IOException
	{
		return port.expandStories(stories);
	}
}
