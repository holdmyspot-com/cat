package com.holdmyspot.cat.claude.optimizer.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.claude.optimizer.ClaudeOptimizerCommandScope;
import com.holdmyspot.cat.claude.secrets.ClaudeOptimizerCommandScopeSecrets;
import com.holdmyspot.cat.claude.test.ClaudeTranscripts;
import com.holdmyspot.cat.common.FileLocks;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.Yielding;
import com.holdmyspot.cat.common.optimizer.contract.PromptTest;
import com.holdmyspot.cat.common.optimizer.contract.TrialRecord;
import com.holdmyspot.cat.common.optimizer.execution.CheckProgram;
import com.holdmyspot.cat.common.optimizer.execution.contract.test.CheckProgramFixtures;
import com.holdmyspot.cat.common.runner.SessionRequestAccess;
import com.holdmyspot.cat.common.runner.fakes.test.RequestingNestedSession;
import com.holdmyspot.cat.common.runner.policy.ChildPolicy;
import com.holdmyspot.cat.common.runner.policy.ParentPolicy;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.testng.SkipException;
import org.testng.annotations.Test;

/**
 * Tests that the check programs of a campaign that a nested Claude Code session owns run outside the session's sandbox,
 * where the program's own sandbox can start, under the policy that the session's runner applied to the session.
 */
public final class ClaudeCheckProgramOwnerTest
{
	private static final String SESSION_ID = "2c4e6a8b-1d3f-4a5c-9e7b-0f2d4c6e8a1b";

	/**
	 * Creates the test.
	 */
	public ClaudeCheckProgramOwnerTest()
	{
	}

	/**
	 * Verifies that a campaign that a nested session owns runs its check programs under the policy that the nested
	 * session's runner applied to the session, outside the session's sandbox: here the command's own search path leads
	 * only to a Bubblewrap that refuses to start, as the one inside a nested session's sandbox does, and the session's
	 * policy denies reading a folder, which the program cannot read.
	 * The runner starts Bubblewrap and compiles the Java check in its sandbox. The check's output proves that
	 * the runner provided a working sandbox and that the sandbox enforced the read denial.
	 *
	 * @throws IOException          if a file cannot be written or the programs cannot run
	 * @throws InterruptedException if the run is interrupted
	 */
	@Test(timeOut = 120_000)
	public void nestedOwnerRunsProgramsOutsideSandbox() throws IOException, InterruptedException
	{
		// Requirement: R-L21
		if (!Platform.current().isLinux())
			throw new SkipException("The check-program sandbox is Linux's Bubblewrap");
		requireThat(Files.exists(Path.of("/usr/bin/bwrap")), "systemBubblewrapInstalled").isTrue();
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Path root = scope.add(Files.createTempDirectory("claude-owner-project")).toRealPath();
			Files.createDirectory(root.resolve(".git"));
			Path home = scope.add(Files.createTempDirectory("claude-owner-home")).toRealPath();
			Path results = scope.add(Files.createTempDirectory("claude-owner-results")).toRealPath();
			ClaudeTranscripts.write(home.resolve(".claude"), SESSION_ID, root, root);
			Path secret = Files.createDirectory(results.resolve("secret"));
			Path secretFile = Files.writeString(secret.resolve("token.txt"), "do not read\n");
			Path refusingBin = CheckProgramFixtures.refusingBubblewrap(
				scope.add(Files.createTempDirectory("claude-owner-bin")));
			ParentPolicy owner = new ChildPolicy(List.of(results.resolve("session")), List.of(results.resolve("kept")),
				List.of(secret), List.of(), Set.of("api.example.com"), false).asParentPolicy();
			try (RequestingNestedSession parent = new RequestingNestedSession(results.resolve("parent"), new FileLocks(),
				1, owner))
			{
				Map<String, String> environment = new HashMap<>(Map.of("CLAUDE_CODE_SESSION_ID", SESSION_ID,
					"CLAUDECODE", "1", "CLAUDE_PID", "2000000000",
					"CAT_NESTED_SESSION", "1", "PATH", refusingBin.toString()));
				environment.put(SessionRequestAccess.REQUESTS_VARIABLE, parent.requests().toString());
				environment.put(Platform.current().homeVariable(), home.toString());
				PromptTest test = CheckProgramFixtures.promptTest(CheckProgramFixtures.DENIED_READ_PROGRAM);
				TrialRecord record = CheckProgramFixtures.deniedReadRecord(
					scope.add(Files.createTempDirectory("claude-owner-trial")), secretFile);
				try (ClaudeOptimizerCommandScope optimizer = ClaudeOptimizerCommandScopeSecrets.
					getClaudeOptimizerCommandScopeAccess().newClaudeOptimizerCommandScope(environment, home, root,
						home.resolve("artifact"), Yielding.waiting()))
				{
					Map<String, List<CheckProgram.Result>> runs = optimizer.checkPrograms().run(test,
						CheckProgramFixtures.testCase(test), record, 1);

					CheckProgram.Result run = runs.get(CheckProgramFixtures.CHECK).getFirst();
					requireThat(run.outcome(), "outcome").withContext(run.observed(), "observed").
						isEqualTo(CheckProgram.Outcome.PASS);
					requireThat(run.observed(), "observed").contains("service after").contains("secret readable: false");
				}
			}
		}
	}
}
