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
import com.holdmyspot.cat.common.optimizer.lint.TestLint;
import com.holdmyspot.cat.common.optimizer.lint.TrialCheckFailure;
import com.holdmyspot.cat.common.optimizer.port.FollowUp;
import com.holdmyspot.cat.common.optimizer.port.SessionRequest;
import com.holdmyspot.cat.common.optimizer.port.SessionResult;
import com.holdmyspot.cat.common.optimizer.port.SessionRole;
import com.holdmyspot.cat.common.optimizer.proposal.ContractContext.Revision.Kind;
import com.holdmyspot.cat.common.optimizer.report.EnumNames;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.StringJoiner;
import java.util.function.Consumer;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Creates requests for a lint repair round, and validates the round's result.
 * <p>
 * A round is one contract author session for every prompt test that lint failed, with the contract tools in a new
 * draft directory. It receives the goal, the contract, each failing test's files, each lint check failure and lint
 * trial finding with its evidence, each test's earlier rounds and the user's feedback. It may change the failing
 * tests' directories, which hold their test cases, rubric and decision rule; it keeps the requirements, the
 * requirement that each assertion proves, the minimum pass rate and every other test. For each failing test it gives
 * one result: a revised test, a sound report for a test that lint trials only flagged, or a requirement that must
 * change. CAT validates the result as it validates a test revision, and returns the problems of a refused result to
 * the session once.
 * <p>
 * When the proposal's lint trials cannot run, because a scope condition makes a required trial path write outside the
 * trial copy or control trials cannot remove a dependent, the round also receives those failures, which concern the
 * whole proposal and no test, with every test's files. It then gives one result for the proposal: repaired, when it
 * corrects the dependents or removes a scope condition whose required trial paths a disposable fixture that it adds
 * to a test's workspace keeps inside the trial copy, or no safe path, when no test can take a required trial path
 * without a persistent write.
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
		this.outputSchema = outputSchema(json, schema);
		this.correction = PromptTemplate.load(CORRECTION_RESOURCE);
	}

	/**
	 * Returns the JSON schema of a round's result file.
	 *
	 * @param json   the JSON mapper
	 * @param schema the proposal schema, whose prompt test items a revised entry holds
	 * @return the schema, as JSON text
	 */
	private static String outputSchema(JsonMapper json, ProposalSchema schema)
	{
		ObjectNode proposalFile = schema.proposalFileSchema();
		ObjectNode root = json.createObjectNode();
		root.set("$schema", proposalFile.get("$schema"));
		root.put("title", "Lint repair round result");
		root.put("type", "object");
		root.put("additionalProperties", false);
		root.putArray("required").add("tests");
		ObjectNode definitions = (ObjectNode) proposalFile.get("$defs");
		definitions.set("prompt_test", proposalFile.get("properties").get("tests").get("items"));
		root.set("$defs", definitions);

		ObjectNode tests = root.putObject("properties").putObject("tests");
		tests.put("description", "One entry for each test that the round repairs.");
		tests.put("type", "array");
		ObjectNode entry = tests.putObject("items");
		entry.put("type", "object");
		entry.put("additionalProperties", false);
		entry.putArray("required").add("id").add("result").add("reasons").add("test").add("proposed_change");
		ObjectNode properties = entry.putObject("properties");
		properties.putObject("id").put("description", "The identifier of the repaired test.").put("type", "string");
		properties.putObject("result").put("type", "string").putArray("enum").add(TestRevisionCheck.REVISED).
			add(TestRevisionCheck.SOUND).add(TestRevisionCheck.REQUIREMENT_CHANGE);
		properties.putObject("reasons").put("description", "What lint found, the cause in the test, and how the " +
			"result addresses it.").put("type", "string").put("pattern", "\\S");
		ObjectNode test = properties.putObject("test");
		test.put("description", "The corrected test's item, as the proposal file's tests hold it, when the result " +
			"is revised; otherwise null.");
		ArrayNode testTypes = test.putArray("oneOf");
		testTypes.addObject().put("$ref", "#/$defs/prompt_test");
		testTypes.addObject().put("type", "null");
		ObjectNode proposedChange = properties.putObject("proposed_change");
		proposedChange.put("description", "The requirement change that would let a test prove the claim, as " +
			"feedback on the contract, when the result is requirement_change; otherwise null.");
		ArrayNode changeTypes = proposedChange.putArray("oneOf");
		changeTypes.addObject().put("type", "string").put("pattern", "\\S");
		changeTypes.addObject().put("type", "null");

		ObjectNode proposal = ((ObjectNode) root.get("properties")).putObject("proposal");
		proposal.put("description", "The round's result for the whole proposal when the evidence lists failures " +
			"for the proposal; otherwise null.");
		ArrayNode proposalTypes = proposal.putArray("oneOf");
		ObjectNode section = proposalTypes.addObject();
		proposalTypes.addObject().put("type", "null");
		section.put("type", "object");
		section.put("additionalProperties", false);
		section.putArray("required").add("result").add("reasons").add("dependents").add("removed_scope_conditions");
		ObjectNode sectionProperties = section.putObject("properties");
		sectionProperties.putObject("result").put("type", "string").putArray("enum").add(TestRevisionCheck.REPAIRED).
			add(TestRevisionCheck.NO_SAFE_PATH);
		sectionProperties.putObject("reasons").put("description", "Why the lint trials cannot run, and how the " +
			"result addresses it.").put("type", "string").put("pattern", "\\S");
		ObjectNode dependents = sectionProperties.putObject("dependents");
		dependents.put("description", "The corrected list of every dependent, as the proposal file's dependents " +
			"hold it, or null to keep the dependents.");
		ArrayNode dependentTypes = dependents.putArray("oneOf");
		dependentTypes.addObject().put("$ref", "#/$defs/dependents");
		dependentTypes.addObject().put("type", "null");
		definitions.set("dependents", proposalFile.get("properties").get("dependents"));
		ObjectNode removals = sectionProperties.putObject("removed_scope_conditions");
		removals.put("description", "Each scope condition that a disposable fixture that the round adds resolves.");
		removals.put("type", "array");
		ObjectNode removal = removals.putObject("items");
		removal.put("type", "object");
		removal.put("additionalProperties", false);
		removal.putArray("required").add("scope_condition").add("fixtures");
		ObjectNode removalProperties = removal.putObject("properties");
		removalProperties.putObject("scope_condition").put("description", "The condition's position in the " +
			"proposal file's scope_conditions, from 0.").put("type", "integer").put("minimum", 0);
		ObjectNode fixtures = removalProperties.putObject("fixtures");
		fixtures.put("description", "Each disposable fixture that the round adds for the condition, relative to " +
			"the draft directory, in a prompt test's workspace directory.");
		fixtures.put("type", "array").put("minItems", 1);
		fixtures.putObject("items").put("type", "string").put("pattern", "\\S");
		return json.writerWithDefaultPrettyPrinter().writeValueAsString(root);
	}

	/**
	 * Returns the request of a repair round. The session's draft directory starts with a copy of each failing test's
	 * files.
	 *
	 * @param promptSystem the directory that holds the prompt system, which the session works in so that the harness
	 *                     loads it as it would in a trial
	 * @param repair       what the round repairs
	 * @return a request whose role is {@link SessionRole#CONTRACT_AUTHOR} and whose part is
	 *   {@link Part#DEVELOPMENT}, which returns the problems of a refused result to the session once
	 * @throws NullPointerException if any of the arguments are null
	 * @throws UncheckedIOException if a file cannot be read
	 */
	public SessionRequest request(Path promptSystem, Repair repair)
	{
		requireThat(promptSystem, "promptSystem").isNotNull();
		requireThat(repair, "repair").isNotNull();
		DerivedProposal current = repair.current();
		TestRevisionCheck check = check(repair);
		List<Path> directories = check.received();
		Path currentDraft = current.draft();
		Map<Path, Sha256> receivedFiles;
		try
		{
			receivedFiles = DraftDirectory.receivedFiles(currentDraft, directories);
		}
		catch (IOException e)
		{
			throw new UncheckedIOException(e);
		}
		ContractAuthorFiles files = contractAuthor.files(promptSystem, repair.profiles(), Set.of(), draft ->
		{
			for (Path directory : directories)
				DraftDirectory.copyTestForRevision(currentDraft, directory, draft);
		}, Optional.of(revision(repair, receivedFiles)));
		String feedback = repair.feedback();
		if (feedback.isBlank())
			feedback = "none";
		StringJoiner tests = new StringJoiner("\n").setEmptyValue("none");
		for (TestRepair test : repair.tests())
		{
			tests.add("- `" + test.test() + "`, in the directory `" +
				PortablePaths.text(check.directory(test.test())) + "`");
		}
		String turn = prompt.fill(Map.ofEntries(Map.entry("target_prompt_file", contractAuthor.targetPromptFile()),
			Map.entry("goal", contractAuthor.goal()), Map.entry("contract", current.derivation()),
			Map.entry("round", String.valueOf(repair.round())), Map.entry("tests", tests.toString()),
			Map.entry("evidence", json.writerWithDefaultPrettyPrinter().writeValueAsString(evidence(repair))),
			Map.entry("feedback", feedback),
			Map.entry("generators", ValueGenerators.describeAll()), Map.entry("output_schema", outputSchema),
			Map.entry("output_file", files.context().proposalFile()), Map.entry("draft_directory", files.draft()),
			Map.entry("launcher", contractAuthor.launcher()), Map.entry("context_file", files.contextFile())));
		FollowUp correct = result -> correction(result, promptSystem, repair, files);
		return new SessionRequest(SessionRole.CONTRACT_AUTHOR, Part.DEVELOPMENT, promptSystem, List.of(turn),
			List.of(), TIME_LIMIT, contractAuthor.role(), files, List.of(), Optional.of(correct));
	}

	/**
	 * Returns what lint found about each test that the round repairs, with the test's earlier rounds, as the round's
	 * request holds it.
	 *
	 * @param repair what the round repairs
	 * @return the failures, findings and earlier rounds of each test, each with its evidence, and the failures that
	 *   keep the proposal's lint trials from running with the proposal's earlier rounds, or null if there are none. A
	 *   test case is named by its position in the values file and its expected outcome, never by part.
	 */
	private ObjectNode evidence(Repair repair)
	{
		ObjectNode root = json.createObjectNode();
		ArrayNode tests = root.putArray("tests");
		for (TestRepair test : repair.tests())
		{
			ObjectNode testNode = tests.addObject();
			testNode.put("id", test.test());
			ArrayNode failures = testNode.putArray("failures");
			for (LintFailure failure : test.failures())
				failures.addObject().put("check", failure.check().toString()).put("evidence", failure.evidence());
			ArrayNode findings = testNode.putArray("findings");
			for (FindingEvidence evidence : test.findings())
				findings.add(finding(evidence));
			ArrayNode rounds = testNode.putArray("earlier_rounds");
			for (LintRound round : repair.earlier())
			{
				if (round.test().equals(test.test()))
				{
					rounds.addObject().put("round", round.number()).
						put("outcome", EnumNames.lowerCase(round.outcome())).put("detail", round.detail());
				}
			}
		}
		if (repair.failures().isEmpty())
			root.putNull("proposal");
		else
		{
			ObjectNode proposal = root.putObject("proposal");
			ArrayNode failures = proposal.putArray("failures");
			for (TrialCheckFailure failure : repair.failures())
			{
				ObjectNode failureNode = failures.addObject();
				if (failure.scopeCondition().isPresent())
					failureNode.put("scope_condition", failure.scopeCondition().getAsInt());
				else
					failureNode.putNull("scope_condition");
				failureNode.put("evidence", failure.evidence());
			}
			ArrayNode rounds = proposal.putArray("earlier_rounds");
			for (LintRound round : repair.earlier())
			{
				if (round.test().equals(LintRound.PROPOSAL))
				{
					rounds.addObject().put("round", round.number()).
						put("outcome", EnumNames.lowerCase(round.outcome())).put("detail", round.detail());
				}
			}
		}
		return root;
	}

	/**
	 * Returns a lint trial finding with its evidence, as the round's request holds it.
	 *
	 * @param evidence the finding with the trials that show it
	 * @return the finding
	 */
	private ObjectNode finding(FindingEvidence evidence)
	{
		LintFinding finding = evidence.finding();
		ObjectNode node = json.createObjectNode();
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
		return node;
	}

	/**
	 * Returns the contract that a round's session receives in its context file.
	 *
	 * @param repair        what the round repairs
	 * @param receivedFiles the hash of each file that the session's draft directory receives, by its path relative to
	 *                      the draft directory
	 * @return the proposal file, the prompt tests in the form that a completed proposal holds them, and the files that
	 *   the draft directory receives
	 */
	private ContractContext.Revision revision(Repair repair, Map<Path, Sha256> receivedFiles)
	{
		ArrayNode tests = tests(repair.current());
		for (JsonNode test : tests)
			ProposalSchema.omitExamples((ObjectNode) test);
		return new ContractContext.Revision(Kind.LINT_REPAIR, repair.testIds(), proposalFile(repair.current()), tests,
			receivedFiles, repair.failures());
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
		return new TestRevisionCheck(contractAuthor.check(), proposalFile(current), tests(current), Kind.LINT_REPAIR,
			repair.testIds(), repair.failures());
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
	 * Validates a round's result and hands the mechanically valid corrected contract to an observer, which takes no
	 * part in validation. A round that revised a test or repaired the proposal receives a new draft directory beside
	 * the current one, which holds the current draft with each revised test's files and each disposable fixture that
	 * the round added.
	 *
	 * @param result       the round's session
	 * @param promptSystem the directory that holds the prompt system, which the request named
	 * @param repair       what the round repaired
	 * @param accepted     receives the assessment of a corrected contract that has no problems
	 * @return the round's outcome for each test and for the proposal; if the round revised a test or repaired the
	 *   proposal, its proposal has the new draft directory, each prompt test's change from the recorded one and the
	 *   current proposal's derived sources
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws InvalidProposalException if the result is invalid: it lacks a test's entry or has another, gives a
	 *                                  result other than a revised test, a sound report or a requirement change,
	 *                                  reports sound a test that failed a check or has a failure among its findings,
	 *                                  changes a file outside the directories of the tests that it revises, or
	 *                                  revises a test so that it changes its requirements, its absent triggers or
	 *                                  the requirement of an assertion that it keeps, has fewer than 2 distinct
	 *                                  expected outcomes in a part of the split, or makes the contract invalid
	 * @throws UncheckedIOException     if a file cannot be read or written
	 */
	public Round result(SessionResult.Completed result, Path promptSystem, Repair repair,
		Consumer<ProposalCheck.Assessment> accepted) throws InvalidProposalException
	{
		requireThat(accepted, "accepted").isNotNull();
		Round round = validate(result, promptSystem, repair, accepted);
		if (round.proposal().isEmpty())
			return round;
		DerivedProposal current = repair.current();
		DerivedProposal proposal = round.proposal().get();
		TestRevisionCheck check = check(repair);
		List<Path> revised = new ArrayList<>();
		for (TestResult test : round.results())
		{
			if (test.outcome() == LintRound.Outcome.REVISED)
				revised.add(check.directory(test.test()));
		}
		List<Path> fixtures = round.proposalResult().map(ProposalResult::fixtures).orElse(List.of());
		ProposalCheck proposalCheck = contractAuthor.check();
		Path draft;
		try
		{
			draft = DraftDirectory.revise(current.draft(), revised, proposal.draft(), fixtures);
			proposalCheck.writeSeeds(proposal.contract(), draft);
		}
		catch (IOException e)
		{
			throw new UncheckedIOException(e);
		}
		proposal = proposal.withDraft(draft, proposalCheck.changes(proposal.contract(), draft,
			contractAuthor.scenarios().project())).withDerivedSources(current.derivedSources()).
			withReplaced(current.replaced());
		return new Round(Optional.of(proposal), round.results(), round.proposalResult());
	}

	/**
	 * Validates a round's result without changing a file.
	 *
	 * @param result       the round's session
	 * @param promptSystem the directory that holds the prompt system, which the request named
	 * @param repair       what the round repaired
	 * @param accepted     receives the assessment of a corrected contract that has no problems
	 * @return the round's outcome for each test and for the proposal; if the round revised a test or repaired the
	 *   proposal, its proposal has the session's draft directory, which holds only the tests that the session received
	 * @throws InvalidProposalException if the result is invalid
	 * @throws UncheckedIOException     if a file cannot be read
	 */
	private Round validate(SessionResult.Completed result, Path promptSystem, Repair repair,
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
		Set<String> unsound = new HashSet<>();
		for (TestRepair test : repair.tests())
		{
			if (test.hasFailure())
				unsound.add(test.test());
		}
		return check.validateRound(output, effects, promptSystem, draft, current.observedSources(),
			repair.profiles(), current.contract().salt(), true, unsound, (files, assessment) ->
			{
				List<String> outside = outsideProblems(check, draft, draftName, current.draft(), files);
				if (!outside.isEmpty())
					return outside;
				assessment.ifPresent(accepted);
				return List.of();
			});
	}

	/**
	 * Returns the problems of the files that a round changed outside the directories of the tests that it revised.
	 *
	 * @param check        the round's validator
	 * @param draft        the session's draft directory
	 * @param draftName    the draft directory's name
	 * @param currentDraft the current proposal's draft directory
	 * @param files        the directories of the tests that the round revised and the disposable fixtures that it
	 *                     added, relative to the draft directory
	 * @return a problem for each changed file other than a fixture, and for each fixture that the session received
	 * @throws UncheckedIOException if a file cannot be read
	 */
	private static List<String> outsideProblems(TestRevisionCheck check, Path draft, String draftName,
		Path currentDraft, TestRevisionCheck.RoundFiles files)
	{
		List<Path> changed;
		Map<Path, Sha256> received;
		try
		{
			received = DraftDirectory.receivedFiles(currentDraft, check.received());
			changed = DraftDirectory.changedOutside(draft, files.corrected(), received);
		}
		catch (IOException e)
		{
			throw new UncheckedIOException(e);
		}
		return check.outsideProblems(draftName, changed, received, files);
	}

	/**
	 * What a lint repair round repairs.
	 *
	 * @param current  the current proposal, or the confirmed one, whose proposal file the session receives, whose draft
	 *                 directory holds the tests' files, and which a corrected test changes
	 * @param profiles the profile evidence that the proposal was derived with, which validating a corrected contract
	 *                 reuses so that its trial profiles stay unchanged
	 * @param round    the round's number among the loop's rounds, from 1
	 * @param tests    what lint found about each failing prompt test, in order
	 * @param earlier  the loop's earlier rounds, in order; the session receives those of the failing tests and of the
	 *                 proposal
	 * @param feedback the user's feedback for the round, or an empty string if there is none
	 * @param failures why the proposal's lint trials cannot run, in order, which the round repairs in its section for
	 *                 the whole proposal; empty if they can run
	 */
	public record Repair(DerivedProposal current, ProfileEvidence profiles, int round, List<TestRepair> tests,
		List<LintRound> earlier, String feedback, List<TrialCheckFailure> failures)
	{
		/**
		 * Creates a repair whose proposal's lint trials can run.
		 *
		 * @param current  the current proposal
		 * @param profiles the profile evidence that the proposal was derived with
		 * @param round    the round's number among the loop's rounds, from 1
		 * @param tests    what lint found about each failing prompt test, in order
		 * @param earlier  the loop's earlier rounds, in order
		 * @param feedback the user's feedback for the round, or an empty string if there is none
		 * @throws NullPointerException     if any of the arguments are null
		 * @throws IllegalArgumentException if {@code round} is not positive, {@code tests} is empty or repeats a test,
		 *                                  or the proposal lacks one of the tests
		 */
		public Repair(DerivedProposal current, ProfileEvidence profiles, int round, List<TestRepair> tests,
			List<LintRound> earlier, String feedback)
		{
			this(current, profiles, round, tests, earlier, feedback, List.of());
		}

		/**
		 * Creates a repair.
		 *
		 * @param current  the current proposal
		 * @param profiles the profile evidence that the proposal was derived with
		 * @param round    the round's number among the loop's rounds, from 1
		 * @param tests    what lint found about each failing prompt test, in order
		 * @param earlier  the loop's earlier rounds, in order
		 * @param feedback the user's feedback for the round, or an empty string if there is none
		 * @param failures why the proposal's lint trials cannot run, in order; empty if they can run
		 * @throws NullPointerException     if any of the arguments are null
		 * @throws IllegalArgumentException if {@code round} is not positive, {@code tests} repeats a test or is empty
		 *                                  although {@code failures} is empty, or the proposal lacks one of the tests
		 */
		public Repair
		{
			requireThat(current, "current").isNotNull();
			requireThat(profiles, "profiles").isNotNull();
			requireThat(round, "round").isPositive();
			tests = List.copyOf(tests);
			failures = List.copyOf(failures);
			if (failures.isEmpty())
				requireThat(tests, "tests").isNotEmpty();
			List<String> ids = tests.stream().map(TestRepair::test).toList();
			requireThat(ids, "testIds").doesNotContainDuplicates();
			for (String id : ids)
			{
				if (current.contract().findTest(id).isEmpty())
					throw new IllegalArgumentException("The proposal has no test `" + id + "`");
			}
			earlier = List.copyOf(earlier);
			requireThat(feedback, "feedback").isNotNull();
		}

		/**
		 * Returns the identifiers of the tests that the round repairs.
		 *
		 * @return the identifiers, in order
		 */
		public List<String> testIds()
		{
			return tests.stream().map(TestRepair::test).toList();
		}

		/**
		 * Returns how the round ended for each test and for the proposal when CAT refused its result after the
		 * correction turn, which leaves each test failing and the proposal's lint trials unable to run.
		 *
		 * @param refusal the refusal
		 * @return the round's ending for each test, in order, then for the proposal if its lint trials cannot run; each
		 *   detail lists the problems
		 * @throws NullPointerException if {@code refusal} is null
		 */
		public List<LintRound> refused(InvalidProposalException refusal)
		{
			requireThat(refusal, "refusal").isNotNull();
			String problems = String.join("; ", refusal.problems());
			if (problems.isBlank())
				problems = "CAT refused the round's result";
			List<LintRound> endings = new ArrayList<>();
			for (TestRepair test : tests)
				endings.add(new LintRound(round, test.test(), LintRound.Outcome.REFUSED, problems));
			if (!failures.isEmpty())
				endings.add(new LintRound(round, LintRound.PROPOSAL, LintRound.Outcome.REFUSED, problems));
			return endings;
		}
	}

	/**
	 * What lint found about one prompt test that a round repairs.
	 *
	 * @param test     the failing prompt test
	 * @param failures the test's lint check failures
	 * @param findings the test's lint trial findings, each with the trials that show it
	 */
	public record TestRepair(String test, List<LintFailure> failures, List<FindingEvidence> findings)
	{
		/**
		 * Creates what lint found about a test.
		 *
		 * @param test     the failing prompt test
		 * @param failures the test's lint check failures
		 * @param findings the test's lint trial findings, each with the trials that show it
		 * @throws NullPointerException     if any of the arguments are null
		 * @throws IllegalArgumentException if {@code test} is blank, a failure concerns another test, or the test has no
		 *                                  failure and no finding
		 */
		public TestRepair
		{
			requireThat(test, "test").isNotBlank();
			failures = List.copyOf(failures);
			for (LintFailure failure : failures)
				requireThat(failure.testId(), "failure.testId()").isEqualTo(test, "test");
			findings = List.copyOf(findings);
			if (failures.isEmpty() && findings.isEmpty())
				throw new IllegalArgumentException("Test `" + test + "` has no lint failure or finding to repair");
		}

		/**
		 * Returns what lint found about the test without the trials' evidence, as the notice before the round names
		 * it.
		 *
		 * @return the failures and findings
		 */
		public TestLint lint()
		{
			return new TestLint(test, failures, findings.stream().map(FindingEvidence::finding).toList());
		}

		/**
		 * Indicates whether the test failed a check or has a failure among its findings, which only a correction
		 * repairs.
		 *
		 * @return {@code true} if a sound report of the test is refused
		 */
		public boolean hasFailure()
		{
			return lint().hasFailure();
		}
	}

	/**
	 * How a round's valid result ended for each test and for the proposal.
	 *
	 * @param proposal       the proposal with each revised test and the repaired proposal, or empty if the round
	 *                       revised no test and did not repair the proposal
	 * @param results        the round's result for each test that it repaired, in order
	 * @param proposalResult the round's result for the whole proposal, or empty if the proposal's lint trials could
	 *                       run
	 */
	public record Round(Optional<DerivedProposal> proposal, List<TestResult> results,
		Optional<ProposalResult> proposalResult)
	{
		/**
		 * Creates the outcome of a round whose proposal's lint trials could run.
		 *
		 * @param proposal the proposal with each revised test, or empty if the round revised no test
		 * @param results  the round's result for each test that it repaired, in order
		 * @throws NullPointerException     if any of the arguments are null
		 * @throws IllegalArgumentException if {@code results} is empty, or {@code proposal} is empty although a test was
		 *                                  revised or present although none was
		 */
		public Round(Optional<DerivedProposal> proposal, List<TestResult> results)
		{
			this(proposal, results, Optional.empty());
		}

		/**
		 * Creates a round's outcome.
		 *
		 * @param proposal       the proposal with each revised test and the repaired proposal, or empty if the round
		 *                       revised no test and did not repair the proposal
		 * @param results        the round's result for each test that it repaired, in order
		 * @param proposalResult the round's result for the whole proposal, or empty if the proposal's lint trials
		 *                       could run
		 * @throws NullPointerException     if any of the arguments are null
		 * @throws IllegalArgumentException if {@code results} and {@code proposalResult} are both empty, or
		 *                                  {@code proposal} is empty although a test was revised or the proposal
		 *                                  repaired, or present although neither was
		 */
		public Round
		{
			requireThat(proposal, "proposal").isNotNull();
			results = List.copyOf(results);
			requireThat(proposalResult, "proposalResult").isNotNull();
			if (proposalResult.isEmpty())
				requireThat(results, "results").isNotEmpty();
			boolean revised = results.stream().anyMatch(result -> result.outcome() == LintRound.Outcome.REVISED) ||
				proposalResult.map(result -> result.outcome() == ProposalResult.Outcome.REPAIRED).orElse(false);
			requireThat(proposal.isPresent(), "proposal.isPresent()").isEqualTo(revised, "revised");
		}

		/**
		 * Returns how the round ended for each test and for a repaired proposal, as the loop records it.
		 *
		 * @param number the round's number among the loop's rounds, from 1
		 * @return the ending of each test, in order, then {@link LintRound#PROPOSAL}'s if the round repaired the
		 *   proposal; a requirement change's detail holds the proposed change
		 * @throws IllegalArgumentException if {@code number} is not positive
		 */
		public List<LintRound> endings(int number)
		{
			List<LintRound> endings = new ArrayList<>();
			for (TestResult result : results)
			{
				String detail;
				if (result.proposedChange().isEmpty())
					detail = result.reasons();
				else
					detail = result.reasons() + " Proposed change: " + result.proposedChange();
				endings.add(new LintRound(number, result.test(), result.outcome(), detail));
			}
			if (proposalResult.isPresent() && proposalResult.get().outcome() == ProposalResult.Outcome.REPAIRED)
			{
				endings.add(new LintRound(number, LintRound.PROPOSAL, LintRound.Outcome.REVISED,
					proposalResult.get().reasons()));
			}
			return endings;
		}
	}

	/**
	 * A round's result for the whole proposal, which it gives when the proposal's lint trials cannot run.
	 *
	 * @param outcome      the result
	 * @param reasons      the contract author's reasons
	 * @param fixtures     the disposable fixtures that the round added, relative to the draft directory, in order
	 * @param fixtureTests the tests to whose workspace the round added a disposable fixture, in contract order
	 * @param dependents   the round's change to the proposal file's dependents as a unified diff, empty if it kept
	 *                     them
	 * @param removed      the disposable fixtures that resolve each scope condition that the round removed, by the
	 *                     condition's position in the proposal file's {@code scope_conditions}, in the round's order
	 */
	public record ProposalResult(Outcome outcome, String reasons, List<Path> fixtures, List<String> fixtureTests,
		String dependents, Map<Integer, List<Path>> removed)
	{
		/**
		 * Creates the result.
		 *
		 * @param outcome      the result
		 * @param reasons      the contract author's reasons
		 * @param fixtures     the disposable fixtures that the round added, relative to the draft directory, in order
		 * @param fixtureTests the tests to whose workspace the round added a disposable fixture, in contract order
		 * @param dependents   the round's change to the proposal file's dependents as a unified diff, empty if it
		 *                     kept them
		 * @param removed      the disposable fixtures that resolve each scope condition that the round removed, by
		 *                     the condition's position in the proposal file's {@code scope_conditions}
		 * @throws NullPointerException     if any of the arguments are null
		 * @throws IllegalArgumentException if {@code reasons} is blank, {@code fixtures} or {@code fixtureTests}
		 *                                  repeats an element, a fixture is absolute, or {@code fixtures} is empty
		 *                                  although {@code fixtureTests} is not, or not empty although no test can
		 *                                  take a safe path
		 */
		public ProposalResult
		{
			requireThat(outcome, "outcome").isNotNull();
			requireThat(reasons, "reasons").isNotBlank();
			fixtures = List.copyOf(fixtures);
			requireThat(fixtures, "fixtures").doesNotContainDuplicates();
			for (Path fixture : fixtures)
				requireThat(PortablePaths.isRooted(fixture), "isRooted(fixture)").isFalse();
			fixtureTests = List.copyOf(fixtureTests);
			requireThat(fixtureTests, "fixtureTests").doesNotContainDuplicates();
			requireThat(fixtures.isEmpty(), "fixtures.isEmpty()").isEqualTo(fixtureTests.isEmpty(),
				"fixtureTests.isEmpty()");
			requireThat(dependents, "dependents").isNotNull();
			Map<Integer, List<Path>> copy = new LinkedHashMap<>();
			for (Map.Entry<Integer, List<Path>> entry : removed.entrySet())
				copy.put(entry.getKey(), List.copyOf(entry.getValue()));
			removed = Collections.unmodifiableMap(copy);
			if (outcome == Outcome.NO_SAFE_PATH)
				requireThat(fixtures, "fixtures").isEmpty();
		}

		/**
		 * A round's result for the whole proposal.
		 */
		public enum Outcome
		{
			/**
			 * The round corrected the dependents, removed a scope condition with the disposable fixture that resolves
			 * it, or both.
			 */
			REPAIRED,
			/**
			 * No test can take a required trial path without a persistent write.
			 */
			NO_SAFE_PATH
		}
	}

	/**
	 * A round's result for one test.
	 *
	 * @param test           the repaired test
	 * @param outcome        the result: a revised test, a sound report or a requirement change
	 * @param reasons        the contract author's reasons
	 * @param proposedChange the requirement change that the contract author proposes, or an empty string unless the
	 *                       outcome is a requirement change
	 */
	public record TestResult(String test, LintRound.Outcome outcome, String reasons, String proposedChange)
	{
		/**
		 * Creates a test's result.
		 *
		 * @param test           the repaired test
		 * @param outcome        the result
		 * @param reasons        the contract author's reasons
		 * @param proposedChange the proposed requirement change, or an empty string
		 * @throws NullPointerException     if any of the arguments are null
		 * @throws IllegalArgumentException if {@code test} or {@code reasons} are blank, {@code outcome} is
		 *                                  {@link LintRound.Outcome#REFUSED}, or {@code proposedChange} is blank for a
		 *                                  requirement change or not empty for another outcome
		 */
		public TestResult
		{
			requireThat(test, "test").isNotBlank();
			requireThat(outcome, "outcome").isNotEqualTo(LintRound.Outcome.REFUSED);
			requireThat(reasons, "reasons").isNotBlank();
			requireThat(proposedChange, "proposedChange").isNotNull();
			if (outcome == LintRound.Outcome.REQUIREMENT_CHANGE)
				requireThat(proposedChange, "proposedChange").isNotBlank();
			else
				requireThat(proposedChange, "proposedChange").isEmpty();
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
	 * @param rationale       the evaluator's rationale, or an empty string if no evaluator decided the trial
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
		 * @param rationale       the evaluator's rationale, or an empty string if no evaluator decided the trial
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
