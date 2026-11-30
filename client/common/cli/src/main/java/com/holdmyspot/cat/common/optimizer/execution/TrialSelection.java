package com.holdmyspot.cat.common.optimizer.execution;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.PortablePaths;
import com.holdmyspot.cat.common.ProjectRuleLoader;
import com.holdmyspot.cat.common.optimizer.campaign.Harness;
import com.holdmyspot.cat.common.optimizer.contract.Contract;
import com.holdmyspot.cat.common.optimizer.contract.Dependent;
import com.holdmyspot.cat.common.optimizer.contract.TrialPlugin;
import com.holdmyspot.cat.common.optimizer.port.SourceSelection;

import java.nio.file.Path;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Chooses the files of a candidate that every trial's project holds.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 */
public final class TrialSelection
{
	/**
	 * Prevents construction.
	 */
	private TrialSelection()
	{
	}

	/**
	 * Returns a campaign's in-project prompt sources. When CAT is one of the trial plugins, its rule loader loads the
	 * project rules from the staged project in trials, as it does for the prompt's users, so the project rules
	 * directory is a prompt source too; without CAT, no project rule loads.
	 *
	 * @param sources the target and the in-project derived sources, relative to the project
	 * @param plugins the campaign's trial plugins
	 * @return {@code sources}, with the project rules directory when CAT is a trial plugin
	 * @throws NullPointerException if any of the arguments are null or contain null
	 */
	public static Set<Path> promptSources(Set<Path> sources, List<TrialPlugin> plugins)
	{
		requireThat(sources, "sources").isNotNull();
		requireThat(plugins, "plugins").isNotNull();
		Set<Path> promptSources = new LinkedHashSet<>(sources);
		for (TrialPlugin plugin : plugins)
		{
			if (plugin.isCat())
			{
				promptSources.add(ProjectRuleLoader.rulesDirectory(Path.of("")));
				break;
			}
		}
		return promptSources;
	}

	/**
	 * Returns the files that load the prompt system into a trial: the prompt sources, the in-project loader
	 * configuration, the project rules, the harness's instruction files in any directory and its top-level project
	 * directories, the project files that plugin mappings write into trial plugins, the in-project dependents and the
	 * files that the contract declares the target refers to, which a session receives as read-only copies. A trial's
 * project holds no other file of the candidate; a
	 * prompt test links any other file that its trials need, such as an ignored file.
	 *
	 * @param harness the harness that runs the trials
	 * @param promptSources the in-project prompt files and directories, relative to the project
	 * @param loaderConfiguration the files and directories that decide which prompt files load, relative to the project
	 *   or absolute; an absolute path lies outside the project and selects nothing
	 * @param contract the contract
	 * @param plugins the campaign's trial plugins
	 * @return the selection
	 * @throws NullPointerException if any of the arguments are null
	 * @throws IllegalArgumentException if a prompt source is absolute
	 */
	public static SourceSelection base(Harness harness, Set<Path> promptSources, Set<Path> loaderConfiguration,
		Contract contract, List<TrialPlugin> plugins)
	{
		requireThat(contract, "contract").isNotNull();
		Set<Path> roots = roots(harness, promptSources, loaderConfiguration, plugins);
		roots.addAll(contract.referencedFiles());
		for (Dependent dependent : contract.dependents())
		{
			if (dependent.location() == Dependent.Location.PROJECT)
				roots.add(dependent.path());
		}
		return new SourceSelection(roots, Set.copyOf(harness.instructionFiles()), List.of(),
			Set.copyOf(contract.referencedFiles()));
	}

	/**
	 * Returns the union of input files that the selected trial evaluators can load on the same snapshot.
	 *
	 * @param evaluators the selected harnesses
	 * @param promptSources the project's prompt files and directories
	 * @param loaderConfiguration the files that configure loading for the selected harnesses
	 * @param contract the proposal or confirmed contract
	 * @param plugins the campaign's trial plugins
	 * @return the selection
	 * @throws NullPointerException if an argument or evaluator is null
	 * @throws IllegalArgumentException if no evaluator is selected or a prompt source is absolute
	 */
	public static SourceSelection base(Set<Harness> evaluators, Set<Path> promptSources, Set<Path> loaderConfiguration,
		Contract contract, List<TrialPlugin> plugins)
	{
		requireThat(contract, "contract").isNotNull();
		SourceSelection initial = base(evaluators, promptSources, loaderConfiguration, plugins);
		Set<Path> roots = new HashSet<>(initial.roots());
		roots.addAll(contract.referencedFiles());
		for (Dependent dependent : contract.dependents())
		{
			if (dependent.location() == Dependent.Location.PROJECT)
				roots.add(dependent.path());
		}
		return new SourceSelection(roots, initial.names(), List.of(), Set.copyOf(contract.referencedFiles()));
	}

	/**
	 * Returns the files that load the shared prompt system before a contract exists.
	 *
	 * @param evaluators the selected harnesses
	 * @param promptSources the project's prompt files and directories, relative to the project
	 * @param loaderConfiguration the files that configure loading for the selected harnesses
	 * @param plugins the campaign's configured trial plugins
	 * @return the union of the selected harnesses' base sources
	 * @throws NullPointerException if an argument or evaluator is null
	 * @throws IllegalArgumentException if no evaluator is selected or a prompt source is absolute
	 */
	public static SourceSelection base(Set<Harness> evaluators, Set<Path> promptSources, Set<Path> loaderConfiguration,
		List<TrialPlugin> plugins)
	{
		requireThat(evaluators, "evaluators").isNotEmpty();
		Set<Path> roots = new HashSet<>();
		Set<String> names = new HashSet<>();
		for (Harness evaluator : evaluators)
		{
			SourceSelection local = base(evaluator, promptSources, loaderConfiguration, plugins);
			roots.addAll(local.roots());
			names.addAll(local.names());
		}
		return new SourceSelection(roots, names, List.of());
	}

	/**
	 * Returns the files that load the prompt system into a session before a contract exists: the prompt sources, the
	 * in-project loader configuration, the project rules, the harness's instruction files in any directory and its
	 * top-level project directories, and the project files that plugin mappings write into trial plugins.
	 *
	 * @param harness the harness that runs the sessions
	 * @param promptSources the in-project prompt files and directories, relative to the project
	 * @param loaderConfiguration the files and directories that decide which prompt files load, relative to the project
	 *   or absolute; an absolute path lies outside the project and selects nothing
	 * @param plugins the campaign's trial plugins
	 * @return the selection
	 * @throws NullPointerException if any of the arguments are null
	 * @throws IllegalArgumentException if a prompt source is absolute
	 */
	public static SourceSelection base(Harness harness, Set<Path> promptSources, Set<Path> loaderConfiguration,
		List<TrialPlugin> plugins)
	{
		return new SourceSelection(roots(harness, promptSources, loaderConfiguration, plugins),
			Set.copyOf(harness.instructionFiles()), List.of());
	}

	/**
	 * Returns the directories and files that every base selection holds.
	 *
	 * @param harness the harness that runs the sessions
	 * @param promptSources the in-project prompt files and directories, relative to the project
	 * @param loaderConfiguration the files and directories that decide which prompt files load, relative to the project
	 *   or absolute
	 * @param plugins the campaign's trial plugins
	 * @return a modifiable set of paths relative to the project
	 * @throws NullPointerException if any of the arguments are null
	 */
	private static Set<Path> roots(Harness harness, Set<Path> promptSources, Set<Path> loaderConfiguration,
		List<TrialPlugin> plugins)
	{
		requireThat(harness, "harness").isNotNull();
		requireThat(promptSources, "promptSources").isNotNull();
		requireThat(loaderConfiguration, "loaderConfiguration").isNotNull();
		requireThat(plugins, "plugins").isNotNull();

		Set<Path> roots = new HashSet<>(promptSources);
		for (Path path : loaderConfiguration)
		{
			if (!PortablePaths.isRooted(path))
				roots.add(path);
		}
		roots.add(ProjectRuleLoader.rulesDirectory(Path.of("")));
		for (String directory : harness.projectDirectories())
			roots.add(Path.of(directory));
		for (TrialPlugin plugin : plugins)
		{
			for (TrialPlugin.Mapping mapping : plugin.mappings())
				roots.add(mapping.source());
		}
		return roots;
	}
}

