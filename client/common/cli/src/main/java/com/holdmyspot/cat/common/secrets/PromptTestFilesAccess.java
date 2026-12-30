package com.holdmyspot.cat.common.secrets;

import com.holdmyspot.cat.common.optimizer.contract.PromptTestFiles;
import com.holdmyspot.cat.common.optimizer.contract.ScenarioFormatException;
import com.holdmyspot.cat.common.optimizer.contract.WorkspaceLimitException;
import com.holdmyspot.cat.common.optimizer.contract.WorkspaceReadBudget;

import java.io.IOException;
import java.nio.file.Path;

import tools.jackson.databind.json.JsonMapper;

/**
 * Exposes reading a {@link PromptTestFiles} within a caller's limits to the module's tests.
 */
@FunctionalInterface
public interface PromptTestFilesAccess
{
	/**
	 * Reads a prompt test and its committed values, as
	 * {@link PromptTestFiles#read(JsonMapper, Path, Path, Path)} does, within the limits of a budget.
	 *
	 * @param json      the JSON mapper that reads the files
	 * @param project   the project, which problems name files relative to
	 * @param root      the test root, which holds the prompt test directory or is that directory
	 * @param directory the prompt test directory
	 * @param budget    the budget that limits each file and folder that the read holds, and the workspace
	 * @return the prompt test's files and committed cases
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code directory} does not lie at or below {@code root}, or {@code root}
	 *                                  does not lie at or below {@code project}
	 * @throws IOException              if a file cannot be read
	 * @throws ScenarioFormatException  if the scenario, workspace, examples or committed values are invalid
	 * @throws WorkspaceLimitException  if a file or folder exceeds a limit of the budget
	 */
	PromptTestFiles read(JsonMapper json, Path project, Path root, Path directory, WorkspaceReadBudget budget)
		throws IOException, ScenarioFormatException;
}
