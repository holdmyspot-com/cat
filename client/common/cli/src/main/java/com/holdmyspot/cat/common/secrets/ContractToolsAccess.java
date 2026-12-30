package com.holdmyspot.cat.common.secrets;

import com.holdmyspot.cat.common.optimizer.contract.WorkspaceReadBudget;
import com.holdmyspot.cat.common.optimizer.proposal.ContractTools;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Path;

/**
 * Exposes running a tool of {@link ContractTools} within a caller's limits to the module's tests.
 */
@FunctionalInterface
public interface ContractToolsAccess
{
	/**
	 * Writes one test case's workspace files, as
	 * {@link ContractTools#workspace(Path, Path, int, Path, PrintStream)} does, reading the prompt test within the
	 * limits of a budget.
	 *
	 * @param tools         the tools
	 * @param contextFile   the context file that CAT wrote into the session's project
	 * @param testDirectory the prompt test's directory, relative to the draft directory
	 * @param testCase      the test case's number, counted from 1
	 * @param output        the directory to write to
	 * @param budget        the budget that limits the files of the prompt test that are read
	 * @param out           receives the report
	 * @return 0 if the files were written, otherwise 1
	 * @throws NullPointerException if any of the arguments are null
	 * @throws IOException          if the context file cannot be read or is not a context file, or a file cannot be
	 *                              read or written
	 */
	int workspace(ContractTools tools, Path contextFile, Path testDirectory, int testCase, Path output,
		WorkspaceReadBudget budget, PrintStream out) throws IOException;
}
