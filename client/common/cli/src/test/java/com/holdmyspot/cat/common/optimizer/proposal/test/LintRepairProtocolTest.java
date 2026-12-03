package com.holdmyspot.cat.common.optimizer.proposal.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.optimizer.campaign.PendingDecision.TestRevisionBlocked;
import com.holdmyspot.cat.common.optimizer.contract.InvalidProposalException;
import com.holdmyspot.cat.common.optimizer.contract.ProposalSchema;
import com.holdmyspot.cat.common.optimizer.contract.test.ContractFixtures;
import com.holdmyspot.cat.common.optimizer.lint.LintCheck;
import com.holdmyspot.cat.common.optimizer.lint.LintFailure;
import com.holdmyspot.cat.common.optimizer.lint.LintFinding;
import com.holdmyspot.cat.common.optimizer.lint.LintRole;
import com.holdmyspot.cat.common.optimizer.lint.LintRound;
import com.holdmyspot.cat.common.optimizer.port.FollowUp;
import com.holdmyspot.cat.common.optimizer.port.SessionResult;
import com.holdmyspot.cat.common.optimizer.proposal.ContractAuthorProtocol;
import com.holdmyspot.cat.common.optimizer.proposal.ContractContext;
import com.holdmyspot.cat.common.optimizer.proposal.DerivedProposal;
import com.holdmyspot.cat.common.optimizer.proposal.LintRepairProtocol;
import com.holdmyspot.cat.common.optimizer.proposal.LintRepairProtocol.FindingEvidence;
import com.holdmyspot.cat.common.optimizer.proposal.LintRepairProtocol.Repair;
import com.holdmyspot.cat.common.optimizer.proposal.LintRepairProtocol.TrialEvidence;
import com.holdmyspot.cat.common.optimizer.proposal.ProfileEvidence;
import com.holdmyspot.cat.common.optimizer.proposal.TestRevisionProtocol.Result;
import com.holdmyspot.cat.common.optimizer.proposal.test.ContractToolSessions.Report;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;
import java.util.function.Consumer;

import org.testng.annotations.AfterClass;
import org.testng.annotations.Test;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Tests a lint repair round's request, the validation of its result when the session ends, and
 * {@code contract check} in the round's session.
 */
public final class LintRepairProtocolTest
{
	private static final ProfileEvidence PROFILES = new ProfileEvidence(ContractFixtures.ONE_PROFILE,
		ContractFixtures.ranking(ContractFixtures.ONE_PROFILE), Map.of());
	private static final LintFailure FAILURE = new LintFailure("formatting", LintCheck.SUFFICIENCY,
		"Boundary class `stern_tone` has too few test cases for a verdict.");
	private static final LintFinding FLAG = new LintFinding(LintFinding.Kind.NEVER_PASSES, "keeps_requested_tone",
		List.of(0, 1), "never passed (0 of 2 lint trials that decided it)");
	private static final FindingEvidence FLAG_EVIDENCE = new FindingEvidence(FLAG, List.of(
		new TrialEvidence(0, "an upbeat summary for a manager", LintRole.INCUMBENT, List.of("Here is the summary."),
			"read notes.md", "The reply has no tone."),
		new TrialEvidence(0, "an upbeat summary for a manager", LintRole.CONTROL, List.of("Summary follows."), "",
			"The reply has no tone.")));
	private final TemporaryDirectories directories = new TemporaryDirectories();
	private final JsonMapper json = JsonMapper.builder().build();
	private final ContractAuthorProtocol contractAuthor = ContractToolSessions.contractAuthor(json,
		_ -> OptionalLong.empty());
	private final LintRepairProtocol protocol = new LintRepairProtocol(json, new ProposalSchema(json),
		contractAuthor);

	/**
	 * Creates the test.
	 */
	public LintRepairProtocolTest()
	{
	}

	/**
	 * Removes the directories of the sessions that the tests created.
	 *
	 * @throws IOException if a directory cannot be removed
	 */
	@AfterClass
	public void removeDirectories() throws IOException
	{
		directories.close();
	}

	/**
	 * Returns a proposal of {@code derivation.json}, whose draft directory lies in a session's project.
	 *
	 * @return the proposal
	 * @throws IOException              if a file cannot be read or written
	 * @throws InvalidProposalException if the proposal is refused
	 */
	private DerivedProposal proposal() throws IOException, InvalidProposalException
	{
		Path project = directories.add(Files.createTempDirectory("contract-author-"));
		ContractToolSessions.write(json, contractAuthor, PROFILES, ContractToolSessions.derivation(json, _ ->
		{
		}), project);
		return contractAuthor.proposal(ContractToolSessions.completed(project,
			directories.add(Files.createTempDirectory("contract-author-initial-"))),
			ContractToolSessions.PROMPT_SYSTEM, PROFILES, ContractFixtures.SALT);
	}

	/**
	 * Returns a repair of the test {@code formatting}.
	 *
	 * @param failures the test's check failures
	 * @param findings the test's findings
	 * @return the repair
	 * @throws IOException              if a file cannot be read or written
	 * @throws InvalidProposalException if the proposal is refused
	 */
	private Repair repair(List<LintFailure> failures, List<FindingEvidence> findings)
		throws IOException, InvalidProposalException
	{
		return new Repair(proposal(), PROFILES, "formatting", failures, findings, List.of(), "");
	}

	/**
	 * Writes a round's project: the files that CAT writes when the session starts, then the session's result file and
	 * the corrected test's files.
	 *
	 * @param repair what the round repairs
	 * @param output the session's result, whose corrected test holds its scenario inline
	 * @return the session's project
	 * @throws IOException if a file cannot be written
	 */
	private Path roundProject(Repair repair, String output) throws IOException
	{
		Path project = directories.add(Files.createTempDirectory("lint-repair-"));
		protocol.request(ContractToolSessions.PROMPT_SYSTEM, repair).files().write(project);
		ContractContext context = ContractContext.read(json, contextFile(project));
		String result = DraftFixtures.writeRevision(json, output, project.resolve(context.draft()),
			Path.of("CLAUDE.md"), Map.of());
		Files.writeString(project.resolve(context.proposalFile()), result, UTF_8);
		return project;
	}

	/**
	 * Returns the context file of a session's project.
	 *
	 * @param project the session's project
	 * @return the context file
	 */
	private static Path contextFile(Path project)
	{
		return project.resolve(ContractContext.name(ContractToolSessions.PROMPT_SYSTEM));
	}

	/**
	 * Returns the completed session of a project.
	 *
	 * @param project the session's project
	 * @return the completed session
	 * @throws IOException if a directory cannot be created
	 */
	private SessionResult.Completed completed(Path project) throws IOException
	{
		return ContractToolSessions.completed(project, directories.add(Files.createTempDirectory("lint-repair-init-")));
	}

	/**
	 * Returns a round's result that rewrites the prompt test {@code formatting} with test cases whose boundary class
	 * is their tone.
	 *
	 * @param change edits the corrected test
	 * @return the result as JSON text
	 */
	private String revisedFormatting(Consumer<ObjectNode> change)
	{
		ObjectNode test = (ObjectNode) json.readTree(ContractToolSessions.derivation(json, _ ->
		{
		})).get("tests").get(0);
		ArrayNode testCases = test.putArray("test_cases");
		for (String tone : List.of("an upbeat", "a somber", "a neutral", "a playful", "a stern", "a warm"))
		{
			for (String audience : List.of("a manager", "an intern"))
			{
				ObjectNode testCase = testCases.addObject();
				ArrayNode values = testCase.putArray("values");
				values.addObject().put("variable", "tone").put("text", tone);
				values.addObject().put("variable", "audience").put("text", audience);
				testCase.put("expected_outcome", tone + " summary shortened for " + audience + " reader");
				testCase.put("boundary_class", tone.substring(tone.indexOf(' ') + 1) + "_tone");
			}
		}
		change.accept(test);
		return result("revised", "Each tone class now has enough test cases.", test, null);
	}

	/**
	 * Returns a round's result.
	 *
	 * @param kind           the result's kind
	 * @param reasons        the reasons
	 * @param test           the corrected test, or {@code null}
	 * @param proposedChange the proposed requirement change, or {@code null}
	 * @return the result as JSON text
	 */
	private String result(String kind, String reasons, ObjectNode test, String proposedChange)
	{
		ObjectNode output = json.createObjectNode();
		output.put("result", kind);
		output.put("reasons", reasons);
		if (test == null)
			output.putNull("test");
		else
			output.set("test", test);
		if (proposedChange == null)
			output.putNull("proposed_change");
		else
			output.put("proposed_change", proposedChange);
		return json.writeValueAsString(output);
	}

	/**
	 * Verifies that a round's request holds each check failure and each finding with its evidence, the earlier rounds
	 * and the user's feedback, names each test case by its position and expected outcome, and names no part.
	 *
	 * @throws IOException              if a file cannot be read or written
	 * @throws InvalidProposalException if the proposal is refused
	 */
	@Test
	public void requestHoldsEachFailureAndFinding() throws IOException, InvalidProposalException
	{
		// Requirement: R-I96
		Repair repair = new Repair(proposal(), PROFILES, "formatting", List.of(FAILURE), List.of(FLAG_EVIDENCE),
			List.of(new LintRound(1, LintRound.Outcome.REFUSED, "The round changed requirement r1.")),
			"Keep the audience variable.");
		String turn = protocol.request(ContractToolSessions.PROMPT_SYSTEM, repair).turns().getFirst();

		requireThat(turn, "turn").contains("\"check\" : \"sufficiency\"").
			contains("Boundary class `stern_tone` has too few test cases for a verdict.").
			contains("\"kind\" : \"never_passes\"").contains("\"assertion\" : \"keeps_requested_tone\"").
			contains("never passed (0 of 2 lint trials that decided it)").contains("\"test_case\" : 0").
			contains("\"expected_outcome\" : \"an upbeat summary for a manager\"").
			contains("\"source\" : \"control\"").contains("Here is the summary.").contains("read notes.md").
			contains("The reply has no tone.").contains("The round changed requirement r1.").
			contains("Keep the audience variable.").doesNotContain("\"part\"").doesNotContain("held_out\"");
	}

	/**
	 * Verifies that a round may keep a test case of the test that it repairs, which a test revision may not, both
	 * when the session ends and in {@code contract check}.
	 *
	 * @throws IOException              if a file cannot be read or written
	 * @throws InvalidProposalException if a proposal is refused
	 */
	@Test
	public void roundMayKeepTestCases() throws IOException, InvalidProposalException
	{
		// Requirement: R-I96
		Repair repair = repair(List.of(FAILURE), List.of());
		Path project = roundProject(repair, revisedFormatting(test ->
		{
			ObjectNode kept = ((ArrayNode) test.get("test_cases")).addObject();
			ArrayNode values = kept.putArray("values");
			values.addObject().put("variable", "tone").put("text", "a formal");
			values.addObject().put("variable", "audience").put("text", "an expert");
			kept.put("expected_outcome", "a formal summary shortened for an expert reader");
			kept.put("boundary_class", "upbeat_tone");
		}));

		Report report = ContractToolSessions.check(json, contextFile(project));
		requireThat(report.exitCode(), "exitCode").isEqualTo(0);
		Result outcome = protocol.result(completed(project), ContractToolSessions.PROMPT_SYSTEM, repair, _ ->
		{
		});
		requireThat(outcome, "outcome").isInstanceOf(Result.Revised.class);
	}

	/**
	 * Verifies that a round that changes a requirement gets one correction turn naming the problem, and is refused if
	 * it ends that way.
	 *
	 * @throws IOException              if a file cannot be read or written
	 * @throws InvalidProposalException if the proposal is refused
	 */
	@Test
	public void refusesRoundThatChangesRequirement() throws IOException, InvalidProposalException
	{
		// Requirement: R-I96
		Repair repair = repair(List.of(FAILURE), List.of());
		Path project = roundProject(repair, revisedFormatting(test ->
		{
			test.putArray("requirement_ids").add("r2");
			((ObjectNode) test.get("assertions").get(0)).put("requirement_id", "r2");
		}));
		FollowUp followUp = protocol.request(ContractToolSessions.PROMPT_SYSTEM, repair).followUp().orElseThrow();

		requireThat(followUp.next(completed(project)).orElseThrow(), "correction").contains("requirement_ids").
			contains("r1");
		try
		{
			protocol.result(completed(project), ContractToolSessions.PROMPT_SYSTEM, repair, _ ->
			{
			});
			throw new AssertionError("The round that changed a requirement was accepted");
		}
		catch (InvalidProposalException e)
		{
			requireThat(e.problems().toString(), "problems").contains("requirement_ids");
		}
	}

	/**
	 * Verifies that a sound report clears a flag and is refused for a check failure.
	 *
	 * @throws IOException              if a file cannot be read or written
	 * @throws InvalidProposalException if a proposal is refused
	 */
	@Test
	public void soundReportClearsOnlyAFlag() throws IOException, InvalidProposalException
	{
		// Requirement: R-I96
		String sound = result("sound", "The prompt really omits the tone; the test is organic.", null, null);
		Repair flagged = repair(List.of(), List.of(FLAG_EVIDENCE));
		Result outcome = protocol.result(completed(roundProject(flagged, sound)), ContractToolSessions.PROMPT_SYSTEM,
			flagged, _ ->
			{
			});
		requireThat(outcome, "outcome").isEqualTo(new Result.Sound(
			"The prompt really omits the tone; the test is organic."));

		Repair failed = repair(List.of(FAILURE), List.of(FLAG_EVIDENCE));
		Path project = roundProject(failed, sound);
		FollowUp followUp = protocol.request(ContractToolSessions.PROMPT_SYSTEM, failed).followUp().orElseThrow();
		requireThat(followUp.next(completed(project)).orElseThrow(), "correction").contains("cannot be reported sound");
		try
		{
			protocol.result(completed(project), ContractToolSessions.PROMPT_SYSTEM, failed, _ ->
			{
			});
			throw new AssertionError("The sound report on a failure was accepted");
		}
		catch (InvalidProposalException e)
		{
			requireThat(e.problems().toString(), "problems").contains("cannot be reported sound");
		}
	}

	/**
	 * Verifies that a round that reports that a requirement must change ends with the proposed change, which pauses
	 * the loop as a test revision does.
	 *
	 * @throws IOException              if a file cannot be read or written
	 * @throws InvalidProposalException if a proposal is refused
	 */
	@Test
	public void reportsRequirementChange() throws IOException, InvalidProposalException
	{
		// Requirement: R-I96
		Repair repair = repair(List.of(FAILURE), List.of());
		String output = result("requirement_change", "No organic turn makes the tone observable.", null,
			"Let r1 name the tone in the reply's first sentence.");
		Result outcome = protocol.result(completed(roundProject(repair, output)), ContractToolSessions.PROMPT_SYSTEM,
			repair, _ ->
			{
			});
		requireThat(outcome, "outcome").isEqualTo(new Result.Blocked(TestRevisionBlocked.Reason.REQUIREMENT_CHANGE,
			"No organic turn makes the tone observable.", "Let r1 name the tone in the reply's first sentence."));
	}
}
