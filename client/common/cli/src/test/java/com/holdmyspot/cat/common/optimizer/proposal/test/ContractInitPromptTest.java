package com.holdmyspot.cat.common.optimizer.proposal.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.contract.test.ContractFixtures;
import com.holdmyspot.cat.common.optimizer.proposal.ContractAuthorProtocol;
import com.holdmyspot.cat.common.optimizer.proposal.ContractContext;
import com.holdmyspot.cat.common.optimizer.proposal.ProfileEvidence;

import java.util.List;
import java.util.Map;
import java.util.OptionalLong;
import java.util.Set;

import org.testng.annotations.Test;
import tools.jackson.databind.json.JsonMapper;

/**
 * Tests what the contract author's prompt says about {@code contract init}.
 */
public final class ContractInitPromptTest
{
	/**
	 * The profile evidence of the session.
	 */
	private static final ProfileEvidence PROFILES = new ProfileEvidence(ContractFixtures.ONE_PROFILE,
		ContractFixtures.ranking(ContractFixtures.ONE_PROFILE), Map.of());
	private final ContractAuthorProtocol contractAuthor = ContractToolSessions.contractAuthor(
		JsonMapper.builder().build(), _ -> OptionalLong.empty());

	/**
	 * Creates the test.
	 */
	public ContractInitPromptTest()
	{
	}

	/**
	 * Verifies that the contract author's first turn names {@code contract init} with the launcher and the context
	 * file, tells the author to run it for each new prompt test before it writes any of the test's files, says what
	 * the command creates so that the author writes only the rest, and lists it among the commands that the author may
	 * run although it changes the draft directory.
	 */
	@Test
	public void promptNamesContractInitAsTheFirstStep()
	{
		// Requirement: R-C27
		String prompt = contractAuthor.request(ContractToolSessions.PROMPT_SYSTEM, PROFILES, List.of(), List.of(),
			Set.of(), 0).turns().getFirst().replaceAll("\\s+", " ");
		String command = "`" + ContractToolSessions.LAUNCHER + " contract init " +
			ContractContext.name(ContractToolSessions.PROMPT_SYSTEM) +
			" <test directory> [--link <workspace path> <target>]...`";

		requireThat(prompt, "prompt").
			contains("For each new prompt test, run " + command + " before you write any of its files. It creates the " +
				"test's directory with `workspace/` and `examples/` and one symbolic link in `workspace/` for each " +
				"`--link`, so write only the test's `scenario.md`, its `values.json`, its workspace files that are not " +
				"links, and its examples.").
			contains("- " + command + " creates a new prompt test's directory in the draft directory").
			contains("- `contract init` is the one command that changes state, and it writes only in the draft " +
				"directory.");
	}
}
