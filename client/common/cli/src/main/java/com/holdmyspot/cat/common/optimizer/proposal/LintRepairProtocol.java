package com.holdmyspot.cat.common.optimizer.proposal;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.PortablePaths;
import com.holdmyspot.cat.common.optimizer.contract.InvalidProposalException;
import com.holdmyspot.cat.common.optimizer.contract.Part;
import com.holdmyspot.cat.common.optimizer.contract.ProposalSchema;
import com.holdmyspot.cat.common.optimizer.contract.ValueGenerators;
import com.holdmyspot.cat.common.optimizer.inventory.Sha256;
import com.holdmyspot.cat.common.optimizer.lint.LintFailure;
import com.holdmyspot.cat.common.optimizer.lint.LintFinding;
import com.holdmyspot.cat.common.optimizer.lint.LintRole;
import com.holdmyspot.cat.common.optimizer.lint.LintRound;
import com.holdmyspot.cat.common.optimizer.port.FollowUp;
import com.holdmyspot.cat.common.optimizer.port.SessionRequest;
import com.holdmyspot.cat.common.optimizer.port.SessionResult;
import com.holdmyspot.cat.common.optimizer.port.SessionRole;
import com.holdmyspot.cat.common.optimizer.proposal.TestRevisionProtocol.Result;
import com.holdmyspot.cat.common.optimizer.report.EnumNames;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.StringJoiner;
import java.util.function.Consumer;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Creates requests for a lint repair round of one prompt test, and validates the round's result.
 * <p>
 * A round is a contract author session with the contract tools in a new draft directory. It receives the goal, the
 * contract, the test's files, each lint check failure and lint trial finding with its evidence, the test's earlier
 * rounds and the user's feedback. It may change the test's directory, which holds its test cases, rubric and decision
 * rule; it keeps the requirements, the requirement that each assertion proves, the minimum pass rate and every other
 * test. For a test that lint trials only flagged, it may instead report the test sound. CAT validates the result as it
 * validates a test revision, and returns the problems of a refused result to the session once.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 */
public final class LintRepairProtocol
{
	private static final Duration TIME_LIMIT = Duration.ofMinutes(30);
	private static final String PROMPT_RESOURCE = "/optimizer/proposal/lint-repair.md";
	/**
	 * The turn that returns the problems of a refused result to the session, which is the test revision's.
	 */
	private static final String CORRECTION_RESOURCE = "/optimizer/proposal/test-revision-correction.md";
	private static final Consumer<ProposalCheck.Assessment> NOT_OBSERVED = _ ->
	{
	};
	private final JsonMapper json;
	private final ProposalSchema schema;
	private final ContractAuthorProtocol contractAuthor;
	private final OutputFile outputFile;
	private final PromptTemplate prompt;
	private final String outputSchema;
	private final PromptTemplate correction;

	/**
	 * Creates the request builder and result validator.
	 *
	 * @param json           the operation-owned JSON mapper
	 * @param schema         the proposal schema
	 * @param contractAuthor the campaign's contract author protocol, which names the target and the user's goal and
	 *                       validates a corrected contract
	 * @throws NullPointerException if any of the arguments are null
	 * @throws UncheckedIOException if a packaged prompt cannot be read
	 */
	public LintRepairProtocol(JsonMapper json, ProposalSchema schema, ContractAuthorProtocol contractAuthor)
	{
		requireThat(json, "json").isNotNull();
		requireThat(schema, "schema").isNotNull();
		requireThat(contractAuthor, "contractAuthor").isNotNull();
		this.json = json;
		this.schema = schema;
		this.contractAuthor = contractAuthor;
		this.outputFile = new OutputFile(json);
		this.prompt = ContractAuthorProtocol.withPromptTests(PROMPT_RESOURCE);
		this.outputSchema = TestRevisionProtocol.outputSchema(json, schema);
		this.correction = PromptTemplate.load(CORRECTION_RESOURCE);
	}

	/**
	 * Returns the request of a repair round. The session's draft directory starts with a copy of the test's files.
	 *
	 * @param promptSystem the directory that holds the prompt system, which the session works in so that the harness
	 *                     loads it as it would in a trial
	 * @param repair       what the round repairs
	 * @return a request whose role is {@link SessionRole#CONTRACT_AUTHOR}, which returns the problems of a refused
	 *   result to the session once
	 * @throws NullPointerException if any of the arguments are null
	 * @throws UncheckedIOException if a file cannot be read
	 */
	public SessionRequest request(Path promptSystem, Repair repair)
	{
		requireThat(promptSystem, "promptSystem").isNotNull();
		requireThat(repair, "repair").isNotNull();
		DerivedProposal current = repair.current();
		Path directory = check(repair).directory();
		Path currentDraft = current.draft();
		Map<Path, Sha256> sharedFiles;
		try
		{
			sharedFiles = DraftDirectory.sharedFiles(currentDraft, directory);
		}
		catch (IOException e)
		{
			throw new UncheckedIOException(e);
		}
		ContractAuthorFiles files = contractAuthor.files(promptSystem, repair.profiles(),
			draft -> DraftDirectory.copyTestForRevision(currentDraft, directory, draft),
			Optional.of(revision(repair, sharedFiles)));
		String feedback = repair.feedback();
		if (feedback.isBlank())
			feedback = "none";
		String turn = prompt.fill(Map.ofEntries(Map.entry("target_prompt_file", contractAuthor.targetPromptFile()),
			Map.entry("goal", contractAuthor.goal()), Map.entry("contract", current.derivation()),
			Map.entry("test", repair.test()), Map.entry("examined_directory", PortablePaths.text(directory)),
			Map.entry("evidence", json.writerWithDefaultPrettyPrinter().writeValueAsString(evidence(repair))),
			Map.entry("earlier_rounds", json.writerWithDefaultPrettyPrinter().writeValueAsString(
				earlierRounds(repair))),
			Map.entry("feedback", feedback),
			Map.entry("generators", ValueGenerators.describeAll()), Map.entry("output_schema", outputSchema),
			Map.entry("output_file", files.context().proposalFile()), Map.entry("draft_directory", files.draft()),
			Map.entry("launcher", contractAuthor.launcher()), Map.entry("context_file", files.contextFile())));
		FollowUp correct = result -> correction(result, promptSystem, repair, files);
		return new SessionRequest(SessionRole.CONTRACT_AUTHOR, Part.DEVELOPMENT, promptSystem, List.of(turn),
			List.of(), TIME_LIMIT, contractAuthor.role(), files, List.of(), Optional.of(correct));
	}

	/**
	 * Returns what lint found about the test, as the round's request holds it.
	 *
	 * @param repair what the round repairs
	 * @return the failures and findings, each with its evidence. A test case is named by its position in the values
	 *   file and its expected outcome, never by part.
	 */
	private ObjectNode evidence(Repair repair)
	{
		ObjectNode root = json.createObjectNode();
		ArrayNode failures = root.putArray("failures");
		for (LintFailure failure : repair.failures())
			failures.addObject().put("check", failure.check().toString()).put("evidence", failure.evidence());
		ArrayNode findings = root.putArray("findings");
		for (FindingEvidence evidence : repair.findings())
		{
			LintFinding finding = evidence.finding();
			ObjectNode node = findings.addObject();
			node.put("kind", EnumNames.lowerCase(finding.kind()));
			if (finding.assertionId().isEmpty())
				node.putNull("assertion");
			else
				node.put("assertion", finding.assertionId());
			node.put("reason", finding.reason());
			node.put("failure", finding.isFailure());
			ArrayNode trials = node.putArray("trials");
			for (TrialEvidence trial : evidence.trials())
			{
				ObjectNode trialNode = trials.addObject();
				trialNode.put("test_case", trial.testCase());
				trialNode.put("expected_outcome", trial.expectedOutcome());
				trialNode.put("source", EnumNames.lowerCase(trial.role()));
				ArrayNode replies = trialNode.putArray("replies");
				for (String reply : trial.replies())
					replies.add(reply);
				trialNode.put("activity", trial.activity());
				trialNode.put("rationale", trial.rationale());
			}
		}
		return root;
	}

	/**
	 * Returns the test's earlier rounds, as the round's request holds them.
	 *
	 * @param repair what the round repairs
	 * @return the rounds
	 */
	private ArrayNode earlierRounds(Repair repair)
	{
		ArrayNode rounds = json.createArrayNode();
		for (LintRound round : repair.earlier())
		{
			rounds.addObject().put("round", round.number()).put("outcome", EnumNames.lowerCase(round.outcome())).
				put("detail", round.detail());
		}
		return rounds;
	}

	/**
	 * Returns the contract that a round's session receives in its context file.
	 *
	 * @param repair      what the round repairs
	 * @param sharedFiles the hash of each file that the session's draft directory receives outside the test's
	 *                    directory, by its path relative to the draft directory
	 * @return the proposal file, the prompt tests in the form that a completed proposal holds them, and the files that
	 *   the draft directory receives outside the test's directory
	 */
	private ContractContext.Revision revision(Repair repair, Map<Path, Sha256> sharedFiles)
	{
		ArrayNode tests = tests(repair.current());
		for (JsonNode test : tests)
			ProposalSchema.omitExamples((ObjectNode) test);
		return new ContractContext.Revision(repair.test(), proposalFile(repair.current()), tests, sharedFiles, false);
	}

	/**
	 * Returns a proposal's proposal file.
	 *
	 * @param proposal the proposal
	 * @return the proposal file
	 */
	private ObjectNode proposalFile(DerivedProposal proposal)
	{
		return (ObjectNode) json.readTree(proposal.derivation());
	}

	/**
	 * Returns a proposal's prompt tests.
	 *
	 * @param proposal the proposal
	 * @return the prompt tests, each in the form that a completed proposal holds it
	 */
	private ArrayNode tests(DerivedProposal proposal)
	{
		return (ArrayNode) json.readTree(schema.toJson(proposal.contract())).get("tests");
	}

	/**
	 * Returns the validator of a round's result.
	 *
	 * @param repair what the round repairs
	 * @return the validator, which lets a corrected test keep its test cases
	 */
	private TestRevisionCheck check(Repair repair)
	{
		DerivedProposal current = repair.current();
		return new TestRevisionCheck(contractAuthor.check(), proposalFile(current), tests(current), repair.test(),
			false);
	}

	/**
	 * Returns the turn that asks the session to correct its result.
	 *
	 * @param result       the session's result after it sent its answer
	 * @param promptSystem the directory that holds the prompt system, which the request named
	 * @param repair       what the round repairs
	 * @param files        the files that the session's project received
	 * @return the turn that lists the result's problems, or empty if the result is valid
	 */
	private Optional<String> correction(SessionResult.Completed result, Path promptSystem, Repair repair,
		ContractAuthorFiles files)
	{
		try
		{
			validate(result, promptSystem, repair, NOT_OBSERVED);
			return Optional.empty();
		}
		catch (InvalidProposalException e)
		{
			StringJoiner problems = new StringJoiner("\n");
			for (String problem : e.problems())
				problems.add("- " + problem);
			return Optional.of(correction.fill(Map.of("problems", problems.toString(),
				"output_file", files.context().proposalFile(), "draft_directory", files.draft(),
				"launcher", contractAuthor.launcher(), "context_file", files.contextFile())));
		}
	}

	/**
	 * Validates a round's result and hands the mechanically valid corrected test to an observer, which takes no part
	 * in validation. A corrected test receives a new draft directory beside the current one, which holds the current
	 * draft with the corrected test's files.
	 *
	 * @param result       the round's session
	 * @param promptSystem the directory that holds the prompt system, which the request named
	 * @param repair       what the round repaired
	 * @param accepted     receives the assessment of a corrected test that has no problems
	 * @return the round's outcome; a corrected test's proposal has the new draft directory, each prompt test's change
	 *   from the recorded one and the current proposal's derived sources
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws InvalidProposalException if the result is invalid, reports sound a test that failed a check or has a
	 *                                  failure among its findings, or its corrected test changes a file outside its
	 *                                  directory, its requirements or absent triggers, has fewer than 2 distinct
	 *                                  expected outcomes in a part of the split, or makes the contract invalid
	 * @throws UncheckedIOException     if a file cannot be read or written
	 */
	public Result result(SessionResult.Completed result, Path promptSystem, Repair repair,
		Consumer<ProposalCheck.Assessment> accepted) throws InvalidProposalException
	{
		requireThat(accepted, "accepted").isNotNull();
		Result outcome = validate(result, promptSystem, repair, accepted);
		if (!(outcome instanceof Result.Revised revised))
			return outcome;
		DerivedProposal current = repair.current();
		DerivedProposal proposal = revised.proposal();
		ProposalCheck check = contractAuthor.check();
		Path draft;
		try
		{
			draft = DraftDirectory.revise(current.draft(), check(repair).directory(), proposal.draft());
			check.writeSeeds(proposal.contract(), draft);
		}
		catch (IOException e)
		{
			throw new UncheckedIOException(e);
		}
		proposal = proposal.withDraft(draft, check.changes(proposal.contract(), draft,
			contractAuthor.scenarios().project())).withDerivedSources(current.derivedSources());
		return new Result.Revised(proposal, revised.reasons());
	}

	/**
	 * Validates a round's result without changing a file.
	 *
	 * @param result       the round's session
	 * @param promptSystem the directory that holds the prompt system, which the request named
	 * @param repair       what the round repaired
	 * @param accepted     receives the assessment of a corrected test that has no problems
	 * @return the round's outcome; a corrected test's proposal has the session's draft directory, which holds only the
	 *   corrected test
	 * @throws InvalidProposalException if the result is invalid
	 * @throws UncheckedIOException     if a file cannot be read
	 */
	private Result validate(SessionResult.Completed result, Path promptSystem, Repair repair,
		Consumer<ProposalCheck.Assessment> accepted) throws InvalidProposalException
	{
		requireThat(result, "result").isNotNull();
		requireThat(promptSystem, "promptSystem").isNotNull();
		requireThat(repair, "repair").isNotNull();
		ObjectNode output = outputFile.read(result);
		contractAuthor.rewriteProjectPaths(output, result.effects());
		DerivedProposal current = repair.current();
		TestRevisionCheck check = check(repair);
		Path effects = result.effects();
		String draftName = DraftDirectory.name(promptSystem);
		DraftDirectory.restoreReturnedLinks(effects, draftName);
		Path draft = effects.resolve(draftName);
		Result outcome = check.validate(output, effects, promptSystem, draft, current.observedSources(),
			repair.profiles(), current.contract().salt(), true, assessment ->
			{
				List<String> outside = outsideProblems(check, draft, draftName, current.draft());
				if (!outside.isEmpty())
					return outside;
				accepted.accept(assessment);
				return List.of();
			});
		if (outcome instanceof Result.Sound && repair.hasFailure())
		{
			throw new InvalidProposalException(List.of("$.result: test `" + repair.test() + "` failed a lint " +
				"check or a lint trial that only a correction repairs, so it cannot be reported sound. Return a " +
				"revised test that repairs every failure."));
		}
		return outcome;
	}

	/**
	 * Returns the problems of the files that a round changed outside the test's directory.
	 *
	 * @param check        the round's validator
	 * @param draft        the session's draft directory
	 * @param draftName    the draft directory's name
	 * @param currentDraft the current proposal's draft directory
	 * @return a problem for each changed file
	 * @throws UncheckedIOException if a file cannot be read
	 */
	private static List<String> outsideProblems(TestRevisionCheck check, Path draft, String draftName,
		Path currentDraft)
	{
		List<Path> changed;
		try
		{
			changed = DraftDirectory.changedOutside(draft, check.directory(),
				DraftDirectory.sharedFiles(currentDraft, check.directory()));
		}
		catch (IOException e)
		{
			throw new UncheckedIOException(e);
		}
		return check.outsideProblems(draftName, changed);
	}

	/**
	 * What a lint repair round repairs.
	 *
	 * @param current  the current proposal, or the confirmed one, whose proposal file the session receives, whose draft
	 *                 directory holds the test's files, and which a corrected test changes
	 * @param profiles the profile evidence that the proposal was derived with, which validating a corrected contract
	 *                 reuses so that its trial profiles stay unchanged
	 * @param test     the failing prompt test
	 * @param failures the test's lint check failures
	 * @param findings the test's lint trial findings, each with the trials that show it
	 * @param earlier  the test's earlier rounds, in order
	 * @param feedback the user's feedback for the round, or an empty string if there is none
	 */
	public record Repair(DerivedProposal current, ProfileEvidence profiles, String test, List<LintFailure> failures,
		List<FindingEvidence> findings, List<LintRound> earlier, String feedback)
	{
		/**
		 * Creates a repair.
		 *
		 * @param current  the current proposal
		 * @param profiles the profile evidence that the proposal was derived with
		 * @param test     the failing prompt test
		 * @param failures the test's lint check failures
		 * @param findings the test's lint trial findings, each with the trials that show it
		 * @param earlier  the test's earlier rounds, in order
		 * @param feedback the user's feedback for the round, or an empty string if there is none
		 * @throws NullPointerException     if any of the arguments are null
		 * @throws IllegalArgumentException if the proposal has no test {@code test}, a failure concerns another test,
		 *                                  or the test has no failure and no finding
		 */
		public Repair
		{
			requireThat(current, "current").isNotNull();
			requireThat(profiles, "profiles").isNotNull();
			requireThat(test, "test").isNotBlank();
			requireThat(current.contract().findTest(test).isPresent(), "hasTest").isTrue();
			failures = List.copyOf(failures);
			for (LintFailure failure : failures)
				requireThat(failure.testId(), "failure.testId()").isEqualTo(test, "test");
			findings = List.copyOf(findings);
			earlier = List.copyOf(earlier);
			requireThat(feedback, "feedback").isNotNull();
			if (failures.isEmpty() && findings.isEmpty())
				throw new IllegalArgumentException("Test `" + test + "` has no lint failure or finding to repair");
		}

		/**
		 * Indicates whether the test failed a check or has a failure among its findings, which only a correction
		 * repairs.
		 *
		 * @return {@code true} if a sound report is refused
		 */
		public boolean hasFailure()
		{
			return !failures.isEmpty() || findings.stream().anyMatch(evidence -> evidence.finding().isFailure());
		}
	}

	/**
	 * A lint trial finding with the trials that show it.
	 *
	 * @param finding the finding
	 * @param trials  the evidence of each trial that the finding lists, in order
	 */
	public record FindingEvidence(LintFinding finding, List<TrialEvidence> trials)
	{
		/**
		 * Creates the evidence of a finding.
		 *
		 * @param finding the finding
		 * @param trials  the evidence of each trial that the finding lists, in order
		 * @throws NullPointerException if any of the arguments are null
		 */
		public FindingEvidence
		{
			requireThat(finding, "finding").isNotNull();
			trials = List.copyOf(trials);
		}
	}

	/**
	 * What one lint trial shows, as a repair round receives it. It names no part.
	 *
	 * @param testCase        the position of the trial's test case in the test's values file
	 * @param expectedOutcome the test case's expected outcome
	 * @param role            what the trial ran on
	 * @param replies         the agent's replies, by turn
	 * @param activity        what the agent did, such as its tool calls
	 * @param rationale       the judge's rationale, or an empty string if no judge decided the trial
	 */
	public record TrialEvidence(int testCase, String expectedOutcome, LintRole role, List<String> replies,
		String activity, String rationale)
	{
		/**
		 * Creates the evidence of a trial.
		 *
		 * @param testCase        the position of the trial's test case in the test's values file
		 * @param expectedOutcome the test case's expected outcome
		 * @param role            what the trial ran on
		 * @param replies         the agent's replies, by turn
		 * @param activity        what the agent did
		 * @param rationale       the judge's rationale, or an empty string if no judge decided the trial
		 * @throws NullPointerException     if any of the arguments are null
		 * @throws IllegalArgumentException if {@code testCase} is negative
		 */
		public TrialEvidence
		{
			requireThat(testCase, "testCase").isNotNegative();
			requireThat(expectedOutcome, "expectedOutcome").isNotNull();
			requireThat(role, "role").isNotNull();
			replies = List.copyOf(replies);
			requireThat(activity, "activity").isNotNull();
			requireThat(rationale, "rationale").isNotNull();
		}
	}
}
