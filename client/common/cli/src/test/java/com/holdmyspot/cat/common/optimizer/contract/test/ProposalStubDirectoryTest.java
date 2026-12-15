package com.holdmyspot.cat.common.optimizer.contract.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static org.testng.Assert.expectThrows;

import com.holdmyspot.cat.common.optimizer.contract.Contract;
import com.holdmyspot.cat.common.optimizer.contract.InvalidProposalException;
import com.holdmyspot.cat.common.optimizer.contract.ProposalSchema;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.SplittableRandom;
import org.testng.annotations.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Tests that a proposal's prompt test stores and reads the stub directory of its scenario.
 */
public final class ProposalStubDirectoryTest
{
	private final JsonMapper json = JsonMapper.builder().build();

	/**
	 * Creates the test fixture.
	 */
	public ProposalStubDirectoryTest()
	{
	}

	/**
	 * Returns the valid proposal whose first prompt test has a stub program in its workspace files.
	 *
	 * @param stubDirectory the {@code stub_directory} value, or null for none
	 * @return the proposal
	 */
	private ObjectNode proposal(String stubDirectory)
	{
		ObjectNode proposal = (ObjectNode) json.readTree(ContractFixtures.resource("valid-proposal.json"));
		proposal.remove(List.of("salt", "trial_profiles"));
		for (JsonNode testNode : proposal.get("tests"))
			((ObjectNode) testNode).remove("committed_test_cases");
		ObjectNode test = (ObjectNode) proposal.get("tests").get(0);
		test.withArray("workspace_files").addObject().put("path", "stubs/find").put("content", "exit 0\n");
		if (stubDirectory != null)
			test.put("stub_directory", stubDirectory);
		return proposal;
	}

	/**
	 * Parses a proposal.
	 *
	 * @param proposal the proposal
	 * @return the contract
	 * @throws InvalidProposalException if the proposal is rejected
	 */
	private Contract parse(ObjectNode proposal) throws InvalidProposalException
	{
		return new ProposalSchema(json).parse(json.writeValueAsString(proposal), ContractFixtures::profiles,
			ContractFixtures.SALT, new SplittableRandom(3), Map.of(), Map.of());
	}

	/**
	 * Verifies that a prompt test's stub directory is read, is stored under its own property, and reads back to the
	 * same contract.
	 *
	 * @throws InvalidProposalException if the proposal is rejected
	 */
	@Test
	public void storesAndReadsStubDirectory() throws InvalidProposalException
	{
		// Requirement: R-I186
		Contract contract = parse(proposal("stubs"));
		requireThat(contract.tests().getFirst().stubDirectory(), "stubDirectory").isEqualTo(Optional.of("stubs"));
		requireThat(contract.tests().get(1).stubDirectory(), "other").isEqualTo(Optional.empty());

		ProposalSchema schema = new ProposalSchema(json);
		JsonNode stored = json.readTree(schema.toJson(contract));
		requireThat(stored.get("tests").get(0).get("stub_directory").asString(), "stored").isEqualTo("stubs");
		requireThat(stored.get("tests").get(1).has("stub_directory"), "otherStored").isFalse();
		requireThat(schema.parse(schema.toJson(contract)), "reread").isEqualTo(contract);
	}

	/**
	 * Verifies that a prompt test without a stub directory is stored without the property, so that its identity is
	 * the one that it had before the property existed.
	 *
	 * @throws InvalidProposalException if the proposal is rejected
	 */
	@Test
	public void omitsAbsentStubDirectory() throws InvalidProposalException
	{
		// Requirement: R-I186
		Contract contract = parse(proposal(null));
		requireThat(contract.tests().getFirst().stubDirectory(), "stubDirectory").isEqualTo(Optional.empty());
		requireThat(new ProposalSchema(json).toJson(contract), "stored").doesNotContain("stub_directory");
	}

	/**
	 * Verifies that a stub directory that the prompt test's workspace files do not hold, and one that leaves the
	 * workspace, are rejected with the property's location.
	 */
	@Test
	public void rejectsStubDirectoryWithoutFiles()
	{
		// Requirement: R-I186
		InvalidProposalException missing = expectThrows(InvalidProposalException.class,
			() -> parse(proposal("other")));
		requireThat(String.join(" | ", missing.problems()), "missing").contains("$.tests[0]").contains("other").
			contains("holds no file");
		InvalidProposalException escaping = expectThrows(InvalidProposalException.class,
			() -> parse(proposal("../stubs")));
		requireThat(String.join(" | ", escaping.problems()), "escaping").contains("$.tests[0]").contains("'..'");
	}
}
