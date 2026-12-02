package com.holdmyspot.cat.common.optimizer.execution;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.inventory.FileInventory;
import com.holdmyspot.cat.common.runner.TrialPluginInput;

import java.nio.file.Path;
import java.util.List;

/**
 * The staged source that a {@link TrialBatch}'s trial runs on.
 *
 * @param directory the staged source
 * @param inventory the snapshot that the staged source was staged from
 * @param control   {@code true} if the source is a control source
 * @param plugins   the plugin directories that the trial installs, in installation order
 */
public record TrialSource(Path directory, FileInventory inventory, boolean control, List<TrialPluginInput> plugins)
{
	/**
	 * Creates a source.
	 *
	 * @param directory the staged source
	 * @param inventory the snapshot that the staged source was staged from
	 * @param control   {@code true} if the source is a control source
	 * @param plugins   the plugin directories that the trial installs, in installation order
	 * @throws NullPointerException if any of the arguments are null
	 */
	public TrialSource
	{
		requireThat(directory, "directory").isNotNull();
		requireThat(inventory, "inventory").isNotNull();
		requireThat(plugins, "plugins").isNotNull();
		plugins = List.copyOf(plugins);
	}
}
