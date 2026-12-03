package com.holdmyspot.cat.common.optimizer.execution;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.campaign.Harness;
import com.holdmyspot.cat.common.optimizer.contract.TrialPlugin;
import com.holdmyspot.cat.common.optimizer.inventory.Overlay;
import com.holdmyspot.cat.common.optimizer.port.SourceSelection;

import java.nio.file.Path;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * What lint trials run on: the harness that the campaign starts in, the incumbent and control sources and the trial
 * plugins.
 *
 * @param starting  the harness that the campaign starts in, whose cells the trials of a test run in when it evaluates
 *                  the test
 * @param plugins   the trial plugins of each harness that a test's trials may run in, which every trial in that
 *                  harness installs, in installation order
 * @param incumbent the incumbent source, which incumbent trials run on
 * @param control   the control source: the incumbent with the target prompt file emptied and its dependents in the
 *                  project removed
 * @param excluded  the project-relative paths that the staged sources leave out, so that a trial cannot read the
 *                  prompt tests
 * @param selection the files of each source that its staged source holds
 */
public record LintSources(Harness starting, Map<Harness, List<TrialPlugin>> plugins, Overlay incumbent,
	Overlay control,
	Set<Path> excluded, SourceSelection selection)
{
	/**
	 * Creates the sources.
	 *
	 * @param starting  the harness that the campaign starts in
	 * @param plugins   the trial plugins of each harness that a test's trials may run in, in installation order
	 * @param incumbent the incumbent source
	 * @param control   the control source
	 * @param excluded  the project-relative paths that the staged sources leave out
	 * @param selection the files of each source that its staged source holds
	 * @throws NullPointerException if any of the arguments are null
	 */
	public LintSources
	{
		requireThat(starting, "starting").isNotNull();
		requireThat(incumbent, "incumbent").isNotNull();
		requireThat(control, "control").isNotNull();
		requireThat(selection, "selection").isNotNull();
		Map<Harness, List<TrialPlugin>> copy = new EnumMap<>(Harness.class);
		for (Map.Entry<Harness, List<TrialPlugin>> entry : plugins.entrySet())
			copy.put(entry.getKey(), List.copyOf(entry.getValue()));
		plugins = Collections.unmodifiableMap(copy);
		excluded = Set.copyOf(excluded);
	}
}
