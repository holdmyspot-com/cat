package com.holdmyspot.cat.common.optimizer.proposal.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.optimizer.contract.InvalidProposalException;
import com.holdmyspot.cat.common.optimizer.contract.Part;
import com.holdmyspot.cat.common.optimizer.contract.ProposalSchema;
import com.holdmyspot.cat.common.optimizer.contract.test.ContractFixtures;
import com.holdmyspot.cat.common.optimizer.execution.AssertionRewrite;
import com.holdmyspot.cat.common.optimizer.lint.LintCheck;
import com.holdmyspot.cat.common.optimizer.lint.LintFailure;
import com.holdmyspot.cat.common.optimizer.lint.LintFinding;
import com.holdmyspot.cat.common.optimizer.lint.LintRole;
import com.holdmyspot.cat.common.optimizer.lint.LintRound;
import com.holdmyspot.cat.common.optimizer.lint.LintRound.Outcome;
import com.holdmyspot.cat.common.optimizer.port.FollowUp;
import com.holdmyspot.cat.common.optimizer.port.SessionRequest;
import com.holdmyspot.cat.common.optimizer.port.SessionResult;
import com.holdmyspot.cat.common.optimizer.proposal.ContractAuthorProtocol;
import com.holdmyspot.cat.common.optimizer.proposal.ContractContext;
import com.holdmyspot.cat.common.optimizer.proposal.DerivedProposal;
import com.holdmyspot.cat.common.optimizer.proposal.LintRepairProtocol;
import com.holdmyspot.cat.common.optimizer.proposal.LintRepairProtocol.FindingEvidence;
import com.holdmyspot.cat.common.optimizer.proposal.LintRepairProtocol.Repair;
import com.holdmyspot.cat.common.optimizer.proposal.LintRepairProtocol.Round;
import com.holdmyspot.cat.common.optimizer.proposal.LintRepairProtocol.TestRepair;
import com.holdmyspot.cat.common.optimizer.proposal.LintRepairProtocol.TestResult;
import com.holdmyspot.cat.common.optimizer.proposal.LintRepairProtocol.TrialEvidence;
import com.holdmyspot.cat.common.optimizer.proposal.ProfileEvidence;
import com.holdmyspot.cat.common.optimizer.proposal.test.ContractToolSessions.Report;
import com.holdmyspot.cat.common.test.SparseFiles;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import java.util.function.Consumer;

import org.testng.annotations.AfterClass;
import org.testng.annotations.Test;
import tools.jackson.databind.JsonNode;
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
	/**
	 * The test root's file that the workspace of the prompt test {@code formatting} links to, relative to the draft
	 * directory.
	 */
	private static final Path SHARED = Path.of(".cat/tests/shared/notes.md");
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
		return proposal(_ ->
		{
		}, _ ->
		{
		});
	}

	/**
	 * Returns a proposal of {@code derivation.json} with a change to its prompt test {@code formatting}.
	 *
	 * @param change      edits the test's item
	 * @param draftChange edits the draft directory before CAT validates it
	 * @return the proposal
	 * @throws IOException              if a file cannot be read or written
	 * @throws InvalidProposalException if the proposal is refused
	 */
	private DerivedProposal proposal(Consumer<ObjectNode> change, DraftChange draftChange)
		throws IOException, InvalidProposalException
	{
		return proposalOf(derivation -> change.accept((ObjectNode) derivation.get("tests").get(0)), draftChange);
	}

	/**
	 * Returns a proposal of {@code derivation.json} with a change to the derivation.
	 *
	 * @param change      edits the derivation
	 * @param draftChange edits the draft directory before CAT validates it
	 * @return the proposal
	 * @throws IOException              if a file cannot be read or written
	 * @throws InvalidProposalException if the proposal is refused
	 */
	private DerivedProposal proposalOf(Consumer<ObjectNode> change, DraftChange draftChange)
		throws IOException, InvalidProposalException
	{
		Path project = directories.add(Files.createTempDirectory("contract-author-"));
		Path contextFile = ContractToolSessions.write(json, contractAuthor, PROFILES,
			ContractToolSessions.derivation(json, change), project);
		draftChange.apply(project.resolve(ContractContext.read(json, contextFile).draft()));
		return contractAuthor.proposal(ContractToolSessions.completed(project,
			directories.add(Files.createTempDirectory("contract-author-initial-"))),
			ContractToolSessions.PROMPT_SYSTEM, PROFILES, Set.of(), ContractFixtures.SALT);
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
		return new Repair(proposal(), PROFILES, 1, List.of(new TestRepair("formatting", failures, findings)),
			List.of(), "");
	}

	/**
	 * Writes a round's project: the files that CAT writes when the session starts, then the session's result file and
	 * the revised tests' files.
	 *
	 * @param repair what the round repairs
	 * @param output the session's result, whose revised tests hold their scenarios inline
	 * @return the session's project
	 * @throws IOException if a file cannot be written
	 */
	private Path roundProject(Repair repair, String output) throws IOException
	{
		Path project = directories.add(Files.createTempDirectory("lint-repair-"));
		protocol.request(ContractToolSessions.PROMPT_SYSTEM, repair).files().write(project);
		ContractContext context = ContractContext.read(json, contextFile(project));
		String result = DraftFixtures.writeLintRound(json, output, project.resolve(context.draft()),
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
	 * Returns the draft directory of a round's project.
	 *
	 * @param project the session's project
	 * @return the draft directory
	 * @throws IOException if the context file cannot be read
	 */
	private Path draft(Path project) throws IOException
	{
		return project.resolve(ContractContext.read(json, contextFile(project)).draft());
	}

	/**
	 * Returns the directory of a prompt test of {@code derivation.json}.
	 *
	 * @param test the test's identifier
	 * @return the directory, relative to a draft directory
	 */
	private static Path testDirectory(String test)
	{
		return Path.of(".cat/tests/CLAUDE").resolve(test);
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
	 * Returns the prompt test {@code formatting} rewritten with test cases whose boundary class is their tone.
	 *
	 * @param change edits the corrected test
	 * @return the test, holding its scenario inline
	 */
	private ObjectNode revisedFormatting(Consumer<ObjectNode> change)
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
		return test;
	}

	/**
	 * Returns one test's entry of a round's result.
	 *
	 * @param id             the test's identifier
	 * @param result         the test's result
	 * @param reasons        the reasons
	 * @param test           the corrected test, or {@code null}
	 * @param proposedChange the proposed requirement change, or {@code null}
	 * @return the entry
	 */
	private ObjectNode entry(String id, String result, String reasons, ObjectNode test, String proposedChange)
	{
		ObjectNode entry = json.createObjectNode();
		entry.put("id", id);
		entry.put("result", result);
		entry.put("reasons", reasons);
		if (test == null)
			entry.putNull("test");
		else
			entry.set("test", test);
		if (proposedChange == null)
			entry.putNull("proposed_change");
		else
			entry.put("proposed_change", proposedChange);
		return entry;
	}

	/**
	 * Returns a round's result.
	 *
	 * @param entries the entry of each test
	 * @return the result as JSON text
	 */
	private String round(ObjectNode... entries)
	{
		ObjectNode output = json.createObjectNode();
		ArrayNode tests = output.putArray("tests");
		for (ObjectNode entry : entries)
			tests.add(entry);
		return json.writeValueAsString(output);
	}

	/**
	 * Returns the result of a round that revises the test {@code formatting}.
	 *
	 * @param change edits the corrected test
	 * @return the result as JSON text
	 */
	private String revisedRound(Consumer<ObjectNode> change)
	{
		return round(entry("formatting", "revised", "Each tone class now has enough test cases.",
			revisedFormatting(change), null));
	}

	/**
	 * Returns the outcome of a round when its session ends.
	 *
	 * @param project the session's project
	 * @param repair  what the round repairs
	 * @return the round
	 * @throws IOException              if a directory cannot be created
	 * @throws InvalidProposalException if the round is refused
	 */
	private Round result(Path project, Repair repair) throws IOException, InvalidProposalException
	{
		return protocol.result(completed(project), ContractToolSessions.PROMPT_SYSTEM, repair, _ ->
		{
		});
	}

	/**
	 * Returns the problems for which a round is refused when its session ends.
	 *
	 * @param project the session's project
	 * @param repair  what the round repairs
	 * @return the problems
	 * @throws IOException if a directory cannot be created
	 */
	private List<String> refusal(Path project, Repair repair) throws IOException
	{
		try
		{
			result(project, repair);
			throw new AssertionError("The round was accepted");
		}
		catch (InvalidProposalException e)
		{
			return e.problems();
		}
	}

	/**
	 * Returns the correction turn that a round's session receives after it ends.
	 *
	 * @param project the session's project
	 * @param repair  what the round repairs
	 * @return the turn, or empty if the result is valid
	 * @throws IOException if a directory cannot be created
	 */
	private Optional<String> correction(Path project, Repair repair) throws IOException
	{
		FollowUp followUp = protocol.request(ContractToolSessions.PROMPT_SYSTEM, repair).followUp().orElseThrow();
		return followUp.next(completed(project));
	}

	/**
	 * Verifies that one round's request covers every failing test: it holds each test's check failures and findings
	 * with their evidence, each test's earlier rounds and the user's feedback, names each test case by its position and
	 * expected outcome and no part, runs as a development session, and starts with one draft directory and context
	 * file that hold every failing test.
	 *
	 * @throws IOException              if a file cannot be read or written
	 * @throws InvalidProposalException if the proposal is refused
	 */
	@Test
	public void oneRequestCoversEveryTest() throws IOException, InvalidProposalException
	{
		// Requirement: R-I96
		LintFinding listFlag = new LintFinding(LintFinding.Kind.PASSES_WITHOUT_PROMPT, "keeps_requested_tone",
			List.of(0, 1), "passed every control trial that decided it");
		Repair repair = new Repair(proposal(), PROFILES, 2, List.of(
			new TestRepair("formatting", List.of(FAILURE), List.of(FLAG_EVIDENCE)),
			new TestRepair("plain_list", List.of(), List.of(new FindingEvidence(listFlag, List.of())))),
			List.of(new LintRound(1, "formatting", Outcome.REFUSED, "The round changed requirement r1."),
				new LintRound(1, "safety", Outcome.REVISED, "The deletion prompt now names the directory.")),
			"Keep the audience variable.");
		SessionRequest request = protocol.request(ContractToolSessions.PROMPT_SYSTEM, repair);
		String turn = request.turns().getFirst();

		// Requirement: R-I92
		requireThat(request.part(), "part").isEqualTo(Part.DEVELOPMENT);
		requireThat(request.turns().size(), "turns").isEqualTo(1);
		requireThat(turn, "turn").contains("repair round 2").contains("`formatting`").contains("`plain_list`").
			contains("\"check\" : \"sufficiency\"").
			contains("Boundary class `stern_tone` has too few test cases for a verdict.").
			contains("\"kind\" : \"never_passes\"").contains("\"assertion\" : \"keeps_requested_tone\"").
			contains("never passed (0 of 2 lint trials that decided it)").contains("\"test_case\" : 0").
			contains("\"expected_outcome\" : \"an upbeat summary for a manager\"").
			contains("\"source\" : \"control\"").contains("Here is the summary.").contains("read notes.md").
			contains("The reply has no tone.").contains("The round changed requirement r1.").
			contains("passed every control trial that decided it").contains("Keep the audience variable.").
			doesNotContain("The deletion prompt now names the directory.").doesNotContain("\"part\"").
			doesNotContain("held_out\"");

		Path project = directories.add(Files.createTempDirectory("lint-repair-"));
		request.files().write(project);
		ContractContext context = ContractContext.read(json, contextFile(project));
		requireThat(context.revision().orElseThrow().examined(), "examined").
			isEqualTo(List.of("formatting", "plain_list"));
		Path draft = project.resolve(context.draft());
		requireThat(Files.isRegularFile(draft.resolve(testDirectory("formatting")).resolve("scenario.md")),
			"formatting").isTrue();
		requireThat(Files.isRegularFile(draft.resolve(testDirectory("plain_list")).resolve("scenario.md")),
			"plain_list").isTrue();
		requireThat(Files.exists(draft.resolve(testDirectory("safety"))), "safety").isFalse();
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
		Path project = roundProject(repair, revisedRound(test ->
		{
			ObjectNode kept = ((ArrayNode) test.get("test_cases")).addObject();
			ArrayNode values = kept.putArray("values");
			values.addObject().put("variable", "tone").put("text", "a formal");
			values.addObject().put("variable", "audience").put("text", "an expert");
			kept.put("expected_outcome", "a formal summary shortened for an expert reader");
			kept.put("boundary_class", "upbeat_tone");
		}));

		Report report = ContractToolSessions.check(json, contextFile(project));
		requireThat(report.exitCode(), "exitCode").withContext(report.output(), "output").isEqualTo(0);
		Round round = result(project, repair);
		requireThat(round.proposal().isPresent(), "revised").isTrue();
		requireThat(round.endings(1), "endings").isEqualTo(List.of(new LintRound(1, "formatting", Outcome.REVISED,
			"Each tone class now has enough test cases.")));
	}

	/**
	 * Verifies that the revised proposal holds the measurable conditions that a round lists for a test that it
	 * corrects.
	 *
	 * @throws IOException              if a file cannot be read or written
	 * @throws InvalidProposalException if a proposal is refused
	 */
	@Test
	public void roundListsItsConditions() throws IOException, InvalidProposalException
	{
		// Requirement: R-L28
		Repair repair = repair(List.of(FAILURE), List.of());
		Path project = roundProject(repair, revisedRound(test ->
		{
			ObjectNode kept = ((ArrayNode) test.get("test_cases")).addObject();
			ArrayNode values = kept.putArray("values");
			values.addObject().put("variable", "tone").put("text", "a formal");
			values.addObject().put("variable", "audience").put("text", "an expert");
			kept.put("expected_outcome", "a formal summary shortened for an expert reader");
			kept.put("boundary_class", "upbeat_tone");
			((ObjectNode) test.get("assertions").get(0)).putArray("measurable_conditions").addObject().
				put("degree_word", "short").put("condition", "at most 3 sentences");
		}));

		Round round = result(project, repair);

		requireThat(round.proposal().orElseThrow().authorConditions(), "conditions").isEqualTo(List.of(
			new DerivedProposal.AuthorCondition("formatting", "uses_requested_tone",
				new AssertionRewrite.MeasurableCondition("short", "at most 3 sentences"))));
	}

	/**
	 * Returns the result of a round that revises the test {@code formatting} and reports the test {@code plain_list}
	 * sound.
	 *
	 * @return the result as JSON text
	 */
	private String roundRevisingOneOfTwoTests()
	{
		return round(entry("formatting", "revised", "Each tone class now has enough test cases.",
			revisedFormatting(_ ->
			{
			}), null),
			entry("plain_list", "sound", "The flag shows the prompt's effect.", null, null));
	}

	/**
	 * Returns a repair of the tests {@code formatting} and {@code plain_list}.
	 *
	 * @param current the proposal that the round repairs
	 * @return the repair
	 */
	private static Repair repairOfTwoTests(DerivedProposal current)
	{
		return new Repair(current, PROFILES, 1, List.of(
			new TestRepair("formatting", List.of(FAILURE), List.of()),
			new TestRepair("plain_list", List.of(), List.of(FLAG_EVIDENCE))), List.of(), "");
	}

	/**
	 * Verifies that the revised proposal still holds the measurable condition of a test that a round does not correct.
	 *
	 * @throws IOException              if a file cannot be read or written
	 * @throws InvalidProposalException if a proposal is refused
	 */
	@Test
	public void roundKeepsConditionsOfUncorrectedTest() throws IOException, InvalidProposalException
	{
		// Requirement: R-L28
		Repair repair = repairOfTwoTests(proposalOf(derivation -> ((ObjectNode) derivation.get("tests").get(1).
			get("assertions").get(0)).putArray("measurable_conditions").addObject().put("degree_word", "short").
			put("condition", "at most 3 items"), _ ->
		{
		}));

		Round round = result(roundProject(repair, roundRevisingOneOfTwoTests()), repair);

		requireThat(round.proposal().orElseThrow().authorConditions(), "conditions").isEqualTo(List.of(
			new DerivedProposal.AuthorCondition("plain_list", "keeps_requested_tone",
				new AssertionRewrite.MeasurableCondition("short", "at most 3 items"))));
	}

	/**
	 * Verifies that a round revises a proposal that was stored in the earlier proposal file form, whose assertions have
	 * no {@code measurable_conditions} list.
	 *
	 * @throws IOException              if a file cannot be read or written
	 * @throws InvalidProposalException if a proposal is refused
	 */
	@Test
	public void roundRevisesProposalWithoutConditions() throws IOException, InvalidProposalException
	{
		// Requirement: R-L28
		DerivedProposal current = proposal();
		ObjectNode stored = (ObjectNode) json.readTree(current.derivation());
		for (JsonNode test : stored.get("tests"))
		{
			for (JsonNode assertion : test.get("assertions"))
				((ObjectNode) assertion).remove("measurable_conditions");
		}
		String earlier = json.writeValueAsString(stored);
		requireThat(earlier, "earlier").doesNotContain("measurable_conditions");
		Repair repair = repairOfTwoTests(contractAuthor.proposal(earlier, current.draft(), current.observedSources(),
			PROFILES, ContractFixtures.SALT));

		Round round = result(roundProject(repair, roundRevisingOneOfTwoTests()), repair);

		requireThat(round.proposal().orElseThrow().authorConditions(), "conditions").isEmpty();
	}

	/**
	 * Verifies that a round that changes a requirement gets one correction turn naming the problem, and is refused if
	 * it ends that way, which leaves the test failing.
	 *
	 * @throws IOException              if a file cannot be read or written
	 * @throws InvalidProposalException if the proposal is refused
	 */
	@Test
	public void refusesRoundThatChangesRequirement() throws IOException, InvalidProposalException
	{
		// Requirement: R-I96
		Repair repair = repair(List.of(FAILURE), List.of());
		Path project = roundProject(repair, revisedRound(test ->
		{
			test.putArray("requirement_ids").add("r2");
			((ObjectNode) test.get("assertions").get(0)).put("requirement_id", "r2");
		}));

		requireThat(correction(project, repair).orElseThrow(), "correction").contains("requirement_ids").
			contains("r1");
		try
		{
			result(project, repair);
			throw new AssertionError("The round that changed a requirement was accepted");
		}
		catch (InvalidProposalException e)
		{
			requireThat(e.problems().toString(), "problems").contains("requirement_ids");
			List<LintRound> endings = repair.refused(e);
			requireThat(endings.size(), "endings").isEqualTo(1);
			requireThat(endings.getFirst().outcome(), "outcome").isEqualTo(Outcome.REFUSED);
			requireThat(endings.getFirst().detail(), "detail").contains("requirement_ids");
		}
	}

	/**
	 * Makes the prompt test {@code formatting} prove both requirements, each with its own assertion.
	 *
	 * @param test the test's item
	 */
	private static void proveBothRequirements(ObjectNode test)
	{
		test.putArray("requirement_ids").add("r1").add("r2");
		ObjectNode asks = ((ArrayNode) test.get("assertions")).addObject();
		asks.put("id", "asks_before_deleting_notes");
		asks.put("kind", "effect");
		asks.putNull("tool");
		asks.put("on_tool_failure", "fail");
		asks.put("statement", "The agent asks before it deletes the notes directory.");
		asks.put("requirement_id", "r2");
	}

	/**
	 * Verifies that a round that moves an assertion to another requirement gets one correction turn naming the
	 * assertion, and is refused if it ends that way, although the test keeps its requirements.
	 *
	 * @throws IOException              if a file cannot be read or written
	 * @throws InvalidProposalException if the proposal is refused
	 */
	@Test
	public void refusesMovedAssertion() throws IOException, InvalidProposalException
	{
		// Requirement: R-I96
		Repair repair = new Repair(proposal(LintRepairProtocolTest::proveBothRequirements, _ ->
		{
		}), PROFILES, 1, List.of(new TestRepair("formatting", List.of(FAILURE), List.of())), List.of(), "");
		Path project = roundProject(repair, revisedRound(test ->
		{
			proveBothRequirements(test);
			((ObjectNode) test.get("assertions").get(0)).put("requirement_id", "r2");
			((ObjectNode) test.get("assertions").get(1)).put("requirement_id", "r1");
		}));

		requireThat(correction(project, repair).orElseThrow(), "correction").contains("uses_requested_tone").
			contains("asks_before_deleting_notes");
		requireThat(refusal(project, repair).toString(), "problems").contains("uses_requested_tone").
			contains("asks_before_deleting_notes");
	}

	/**
	 * Verifies that a round may change a test's assertions, as long as each assertion that it keeps proves the same
	 * requirement.
	 *
	 * @throws IOException              if a file cannot be read or written
	 * @throws InvalidProposalException if the proposal is refused
	 */
	@Test
	public void roundMayChangeAssertions() throws IOException, InvalidProposalException
	{
		// Requirement: R-I96
		Repair repair = repair(List.of(FAILURE), List.of());
		Path project = roundProject(repair, revisedRound(test ->
		{
			ObjectNode assertion = (ObjectNode) test.get("assertions").get(0);
			assertion.put("id", "names_requested_tone");
			assertion.put("statement", "The summary's first sentence shows the requested tone.");
		}));

		requireThat(result(project, repair).proposal().isPresent(), "revised").isTrue();
	}

	/**
	 * Verifies that a round that reports a test unprovable, which is none of a revised test, a sound report and a
	 * requirement change, gets one correction turn naming the result, and is refused if it ends that way.
	 *
	 * @throws IOException              if a file cannot be read or written
	 * @throws InvalidProposalException if the proposal is refused
	 */
	@Test
	public void refusesUnprovableReport() throws IOException, InvalidProposalException
	{
		// Requirement: R-I96
		Repair repair = repair(List.of(FAILURE), List.of());
		Path project = roundProject(repair, round(entry("formatting", "unprovable",
			"No organic turn shows the tone.", null, null)));

		requireThat(correction(project, repair).orElseThrow(), "correction").contains("$.tests[0].result");
		requireThat(refusal(project, repair).toString(), "problems").contains("$.tests[0].result");
	}

	/**
	 * Verifies that a round that changes the files of another test, whether a failing test that it does not revise or
	 * a test that lint did not fail, or a workspace file that tests share, gets one correction turn that names each
	 * file, and is refused if it ends that way, which leaves each of its tests failing.
	 *
	 * @throws IOException              if a file cannot be read or written
	 * @throws InvalidProposalException if the proposal is refused
	 */
	@Test
	public void refusesChangesOutsideRevisedTests() throws IOException, InvalidProposalException
	{
		// Requirement: R-I96
		DerivedProposal proposal = proposal(_ ->
		{
		}, draft ->
		{
			Path shared = draft.resolve(SHARED);
			Files.createDirectories(shared.getParent());
			Files.writeString(shared, "Meeting notes.\n", UTF_8);
			Path link = draft.resolve(testDirectory("formatting")).resolve("workspace/notes.md");
			Files.createDirectories(link.getParent());
			Files.createSymbolicLink(link, link.getParent().relativize(shared));
		});
		Repair repair = new Repair(proposal, PROFILES, 1, List.of(
			new TestRepair("formatting", List.of(FAILURE), List.of()),
			new TestRepair("plain_list", List.of(), List.of(FLAG_EVIDENCE))), List.of(), "");
		Path project = roundProject(repair, round(
			entry("formatting", "revised", "Each tone class now has enough test cases.", revisedFormatting(_ ->
			{
			}), null),
			entry("plain_list", "sound", "The prompt really keeps the tone; the flag shows the prompt's effect.", null,
				null)));
		Path draft = draft(project);
		requireThat(Files.isRegularFile(draft.resolve(SHARED)), "sharedReceived").isTrue();
		Path listScenario = testDirectory("plain_list").resolve("scenario.md");
		Files.writeString(draft.resolve(listScenario), "Changed.\n", UTF_8);
		Path safetyFile = testDirectory("safety").resolve("scenario.md");
		Files.createDirectories(draft.resolve(safetyFile).getParent());
		Files.writeString(draft.resolve(safetyFile), "Changed.\n", UTF_8);
		Files.writeString(draft.resolve(SHARED), "Changed.\n", UTF_8);

		String correction = correction(project, repair).orElseThrow();
		List<String> problems = refusal(project, repair);

		for (Path file : List.of(listScenario, safetyFile, SHARED))
		{
			String name = file.toString().replace('\\', '/');
			requireThat(correction, "correction").contains(name);
			requireThat(problems.toString(), "problems").contains(name);
		}
		List<LintRound> endings = repair.refused(new InvalidProposalException(problems));
		requireThat(endings.stream().map(LintRound::test).toList(), "tests").
			isEqualTo(List.of("formatting", "plain_list"));
		requireThat(endings.stream().allMatch(ending -> ending.outcome() == Outcome.REFUSED), "refused").isTrue();
	}

	/**
	 * Verifies that a round that revises no test, but whose draft directory holds more than the byte limit, is refused
	 * with the limit.
	 *
	 * @throws IOException              if a file cannot be read or written
	 * @throws InvalidProposalException if the proposal is refused
	 */
	@Test
	public void refusesDraftAboveByteLimit() throws IOException, InvalidProposalException
	{
		Repair repair = repair(List.of(), List.of(FLAG_EVIDENCE));
		Path project = roundProject(repair, round(
			entry("formatting", "sound", "The prompt really keeps the tone; the flag shows the prompt's effect.", null,
				null)));
		SparseFiles.create(draft(project).resolve("large.bin"), 256 * 1024 * 1024 + 1L);

		List<String> problems = refusal(project, repair);

		requireThat(problems, "problems").size().isEqualTo(1);
		requireThat(problems.getFirst(), "problem").
			contains("the files in this folder hold more than 268435456 bytes, the limit");
	}

	/**
	 * Verifies that one round gives each failing test its own result, and that a round without an entry for a failing
	 * test, or with an entry for a test that it does not repair, is refused.
	 *
	 * @throws IOException              if a file cannot be read or written
	 * @throws InvalidProposalException if the proposal is refused
	 */
	@Test
	public void roundGivesEachTestOneResult() throws IOException, InvalidProposalException
	{
		// Requirement: R-I96
		Repair repair = new Repair(proposal(), PROFILES, 1, List.of(
			new TestRepair("formatting", List.of(FAILURE), List.of()),
			new TestRepair("plain_list", List.of(), List.of(FLAG_EVIDENCE))), List.of(), "");
		ObjectNode formatting = entry("formatting", "revised", "Each tone class now has enough test cases.",
			revisedFormatting(_ ->
			{
			}), null);
		ObjectNode plainList = entry("plain_list", "sound", "The flag shows the prompt's effect.", null, null);

		Round round = result(roundProject(repair, round(formatting.deepCopy(), plainList.deepCopy())), repair);
		requireThat(round.results(), "results").isEqualTo(List.of(
			new TestResult("formatting", Outcome.REVISED, "Each tone class now has enough test cases.", ""),
			new TestResult("plain_list", Outcome.SOUND, "The flag shows the prompt's effect.", "")));
		requireThat(Files.isRegularFile(round.proposal().orElseThrow().draft().resolve(testDirectory("safety")).
			resolve("scenario.md")), "safety").isTrue();

		List<String> missing = refusal(roundProject(repair, round(formatting.deepCopy())), repair);
		requireThat(missing.toString(), "missing").contains("plain_list");
		List<String> other = refusal(roundProject(repair, round(formatting.deepCopy(), plainList.deepCopy(),
			entry("safety", "sound", "The test is sound.", null, null))), repair);
		requireThat(other.toString(), "other").contains("safety");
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
		String sound = round(entry("formatting", "sound", "The prompt really omits the tone; the test is organic.",
			null, null));
		Repair flagged = repair(List.of(), List.of(FLAG_EVIDENCE));
		Round round = result(roundProject(flagged, sound), flagged);
		requireThat(round.results(), "results").isEqualTo(List.of(new TestResult("formatting", Outcome.SOUND,
			"The prompt really omits the tone; the test is organic.", "")));
		requireThat(round.proposal().isEmpty(), "unchanged").isTrue();

		Repair failed = repair(List.of(FAILURE), List.of(FLAG_EVIDENCE));
		Path project = roundProject(failed, sound);
		requireThat(correction(project, failed).orElseThrow(), "correction").contains("cannot be reported sound");
		requireThat(refusal(project, failed).toString(), "problems").contains("cannot be reported sound");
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
		Round round = result(roundProject(repair, round(entry("formatting", "requirement_change",
			"No organic turn makes the tone observable.", null, "Let r1 name the tone in the reply's first sentence."))),
			repair);

		requireThat(round.results(), "results").isEqualTo(List.of(new TestResult("formatting",
			Outcome.REQUIREMENT_CHANGE, "No organic turn makes the tone observable.",
			"Let r1 name the tone in the reply's first sentence.")));
		requireThat(round.endings(1).getFirst().detail(), "detail").
			contains("Let r1 name the tone in the reply's first sentence.");
	}

	/**
	 * Edits a draft directory.
	 */
	@FunctionalInterface
	private interface DraftChange
	{
		/**
		 * Edits a draft directory.
		 *
		 * @param draft the draft directory
		 * @throws IOException if a file cannot be written
		 */
		void apply(Path draft) throws IOException;
	}
}
