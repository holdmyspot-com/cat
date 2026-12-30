package com.holdmyspot.cat.common.optimizer.contract;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.TreeMap;

/**
 * Finds the workspace files of one prompt test that land where another of them lands, or where another needs a
 * directory, for each of its test cases. When no workspace path has a placeholder, every test case's files land at the
 * same paths, so the first search serves all of them.
 */
final class TargetConflicts
{
	/**
	 * Indicates whether the workspace files land at the same paths for every test case, because none of their paths has
	 * a placeholder.
	 */
	private final boolean sharedByAllCases;
	/**
	 * The problems that every test case has when {@link #sharedByAllCases} is true, or {@code null} while no search has
	 * shown them.
	 */
	private List<String> sharedProblems;

	/**
	 * Creates the search for one prompt test.
	 *
	 * @param workspaceFiles the prompt test's workspace files
	 * @throws NullPointerException if {@code workspaceFiles} is null
	 */
	TargetConflicts(List<PromptTestFiles.WorkspaceEntry> workspaceFiles)
	{
		requireThat(workspaceFiles, "workspaceFiles").isNotNull();
		this.sharedByAllCases = workspaceFiles.stream().allMatch(
			workspaceFile -> Placeholders.scenarioNames(workspaceFile.path()).isEmpty());
	}

	/**
	 * Records that the caller already searched where these workspace files land for one of the prompt test's test cases
	 * and found no problem. When no workspace path has a placeholder, no test case has a problem, so
	 * {@link #problems} searches no more.
	 */
	void recordNoConflicts()
	{
		if (sharedByAllCases)
			sharedProblems = List.of();
	}

	/**
	 * Returns why the workspace files cannot all be placed where they land for a test case.
	 *
	 * @param targets where each workspace file lands for the test case, relative to the workspace root, with {@code /}
	 *                separators
	 * @return the files that land at one path, followed by the files that land where another needs a directory, or an
	 *   empty list if there are none
	 * @throws NullPointerException if {@code targets} is null
	 */
	List<String> problems(Map<PromptTestFiles.WorkspaceEntry, String> targets)
	{
		requireThat(targets, "targets").isNotNull();
		if (!sharedByAllCases)
			return find(targets);
		if (sharedProblems == null)
			sharedProblems = find(targets);
		return sharedProblems;
	}

	/**
	 * Searches where the workspace files land.
	 *
	 * @param targets where each workspace file lands, with {@code /} separators
	 * @return the problems
	 */
	private static List<String> find(Map<PromptTestFiles.WorkspaceEntry, String> targets)
	{
		List<String> problems = new ArrayList<>();
		NavigableMap<String, String> workspaceFileByTarget = new TreeMap<>();
		for (Map.Entry<PromptTestFiles.WorkspaceEntry, String> entry : targets.entrySet())
		{
			String earlier = workspaceFileByTarget.putIfAbsent(entry.getValue(), entry.getKey().path());
			if (earlier != null)
			{
				problems.add("the workspace files " + earlier + " and " + entry.getKey().path() + " both land at " +
					entry.getValue());
			}
		}
		for (Map.Entry<String, String> entry : workspaceFileByTarget.entrySet())
		{
			String parent = entry.getKey();
			// '0' follows '/', so this range holds exactly the targets that need the parent as a directory. Looking each of
			// their directories up instead would cost a path's length for every directory of every path
			for (String below : workspaceFileByTarget.subMap(parent + "/", parent + "0").values())
			{
				problems.add("the workspace file " + entry.getValue() + " lands at " + parent + ", which the workspace file " +
					below + " needs as a directory");
			}
		}
		return List.copyOf(problems);
	}
}
