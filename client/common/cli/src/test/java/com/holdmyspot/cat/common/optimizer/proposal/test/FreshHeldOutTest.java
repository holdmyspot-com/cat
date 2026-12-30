package com.holdmyspot.cat.common.optimizer.proposal.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.optimizer.campaign.FailureKind;
import com.holdmyspot.cat.common.optimizer.campaign.Harness;
import com.holdmyspot.cat.common.optimizer.campaign.PromptAuthorKind;
import com.holdmyspot.cat.common.optimizer.campaign.TestRevisionRequest;
import com.holdmyspot.cat.common.optimizer.contract.Contract;
import com.holdmyspot.cat.common.optimizer.contract.InvalidProposalException;
import com.holdmyspot.cat.common.optimizer.contract.Part;
import com.holdmyspot.cat.common.optimizer.contract.PromptTest;
import com.holdmyspot.cat.common.optimizer.contract.ProposalSchema;
import com.holdmyspot.cat.common.optimizer.contract.Replaced;
import com.holdmyspot.cat.common.optimizer.contract.Split;
import com.holdmyspot.cat.common.optimizer.contract.TestCase;
import com.holdmyspot.cat.common.optimizer.contract.test.ContractFixtures;
import com.holdmyspot.cat.common.optimizer.execution.LintResult;
import com.holdmyspot.cat.common.optimizer.execution.LintTrial;
import com.holdmyspot.cat.common.optimizer.execution.prompt.EvaluatorPrompt;
import com.holdmyspot.cat.common.optimizer.execution.test.FixedCalibrator;
import com.holdmyspot.cat.common.optimizer.inventory.Sha256;
import com.holdmyspot.cat.common.optimizer.lint.FreshHeldOut;
import com.holdmyspot.cat.common.optimizer.lint.HeldOutLayout;
import com.holdmyspot.cat.common.optimizer.lint.HeldOutSecrecy;
import com.holdmyspot.cat.common.optimizer.lint.LintCheck;
import com.holdmyspot.cat.common.optimizer.lint.LintChecks;
import com.holdmyspot.cat.common.optimizer.lint.LintFailure;
import com.holdmyspot.cat.common.optimizer.lint.LintOutcome;
import com.holdmyspot.cat.common.optimizer.lint.LintPlan;
import com.holdmyspot.cat.common.optimizer.lint.LintRepair;
import com.holdmyspot.cat.common.optimizer.lint.LintReport;
import com.holdmyspot.cat.common.optimizer.lint.LintRole;
import com.holdmyspot.cat.common.optimizer.port.FollowUp;
import com.holdmyspot.cat.common.optimizer.port.SessionRequest;
import com.holdmyspot.cat.common.optimizer.port.SessionResult;
import com.holdmyspot.cat.common.optimizer.proposal.ContractAuthorProtocol;
import com.holdmyspot.cat.common.optimizer.proposal.ContractContext;
import com.holdmyspot.cat.common.optimizer.proposal.DerivedProposal;
import com.holdmyspot.cat.common.optimizer.proposal.FreshHeldOutProtocol;
import com.holdmyspot.cat.common.optimizer.proposal.FreshHeldOutProtocol.Fresh;
import com.holdmyspot.cat.common.optimizer.proposal.FreshHeldOutProtocol.Result;
import com.holdmyspot.cat.common.optimizer.proposal.LintRepairProtocol;
import com.holdmyspot.cat.common.optimizer.proposal.LintRepairProtocol.Repair;
import com.holdmyspot.cat.common.optimizer.proposal.LintRepairProtocol.Round;
import com.holdmyspot.cat.common.optimizer.proposal.LintRepairProtocol.TestRepair;
import com.holdmyspot.cat.common.optimizer.proposal.ProfileEvidence;
import com.holdmyspot.cat.common.optimizer.proposal.TestRevisionProtocol;
import com.holdmyspot.cat.common.optimizer.proposal.TestRevisionProtocol.Examination;
import com.holdmyspot.cat.common.optimizer.proposal.test.ContractToolSessions.Report;
import com.holdmyspot.cat.common.test.SparseFiles;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import java.util.function.Consumer;

import org.testng.annotations.AfterClass;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Tests the new test cases that replace the held-out ones that lint trials ran: choosing the tests that need them,
 * the contract author's request, the validation of its result, the split of the new set, the checks that run on it and
 * the repair round that a failure opens.
 */
public final class FreshHeldOutTest
{
	private static final ProfileEvidence PROFILES = new ProfileEvidence(ContractFixtures.ONE_PROFILE,
		ContractFixtures.ranking(ContractFixtures.ONE_PROFILE), Map.of());
	private static final List<String> CLASSES = List.of("formal_tone", "casual_tone", "terse_tone");
	private static final List<String> AUDIENCES = List.of("a manager", "an intern", "a director");
	/**
	 * Words that the contract author's request must leave out, because they would say which test cases are held out.
	 */
	private static final List<String> PART_WORDS = List.of("held-out", "held out", "held_out", "development",
		"certif", "split", "salt");
	private final TemporaryDirectories directories = new TemporaryDirectories();
	private final JsonMapper json = JsonMapper.builder().build();
	private final ContractAuthorProtocol contractAuthor = ContractToolSessions.contractAuthor(json,
		_ -> OptionalLong.empty());
	private final FreshHeldOutProtocol protocol = new FreshHeldOutProtocol(json, new ProposalSchema(json),
		contractAuthor);
	private final LintRepairProtocol repairProtocol = new LintRepairProtocol(json, new ProposalSchema(json),
		contractAuthor);
	private final TestRevisionProtocol revisionProtocol = new TestRevisionProtocol(json, new ProposalSchema(json),
		contractAuthor);

	/**
	 * Creates the test.
	 */
	public FreshHeldOutTest()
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
	 * Returns the salts that the split is drawn with.
	 *
	 * @return the salts
	 */
	@DataProvider
	public Object[][] salts()
	{
		return new Object[][]{{1L}, {2L}, {3L}, {ContractFixtures.SALT}, {99_999L}};
	}

	/**
	 * Returns a proposal of {@code derivation.json}, whose draft directory lies in a session's project.
	 *
	 * @param salt   the salt of the split
	 * @param change edits the item of the test {@code formatting}
	 * @return the proposal
	 * @throws IOException              if a file cannot be read or written
	 * @throws InvalidProposalException if the proposal is refused
	 */
	private DerivedProposal proposal(long salt, Consumer<ObjectNode> change)
		throws IOException, InvalidProposalException
	{
		Path project = directories.add(Files.createTempDirectory("contract-author-"));
		ContractToolSessions.write(json, contractAuthor, PROFILES, ContractToolSessions.derivation(json,
			derivation -> change.accept((ObjectNode) derivation.get("tests").get(0))), project);
		return contractAuthor.proposal(ContractToolSessions.completed(project,
			directories.add(Files.createTempDirectory("contract-author-initial-"))),
			ContractToolSessions.PROMPT_SYSTEM, PROFILES, Set.of(), salt);
	}

	/**
	 * Returns a proposal of {@code derivation.json}.
	 *
	 * @return the proposal
	 * @throws IOException              if a file cannot be read or written
	 * @throws InvalidProposalException if the proposal is refused
	 */
	private DerivedProposal proposal() throws IOException, InvalidProposalException
	{
		return proposal(ContractFixtures.SALT, _ ->
		{
		});
	}

	/**
	 * Returns a new test case of the prompt test {@code formatting}, as its values file holds it.
	 *
	 * @param tone            the tone
	 * @param audience        the audience
	 * @param expectedOutcome the expected outcome
	 * @param boundaryClass   the boundary class
	 * @return the test case
	 */
	private ObjectNode formattingCase(String tone, String audience, String expectedOutcome, String boundaryClass)
	{
		ObjectNode testCase = json.createObjectNode();
		ObjectNode values = testCase.putObject("values");
		values.put("tone", tone);
		values.put("audience", audience);
		testCase.put("expected_outcome", expectedOutcome);
		testCase.put("boundary_class", boundaryClass);
		return testCase;
	}

	/**
	 * Returns new test cases of the prompt test {@code formatting}, some for each class.
	 *
	 * @param perClass the number of test cases of each class, each with its own expected outcome
	 * @return the test cases
	 */
	private List<ObjectNode> formattingCases(int perClass)
	{
		List<ObjectNode> cases = new ArrayList<>();
		for (String boundaryClass : CLASSES)
		{
			String tone = "a " + boundaryClass.substring(0, boundaryClass.indexOf('_'));
			for (String audience : AUDIENCES.subList(0, perClass))
			{
				cases.add(formattingCase(tone, audience, tone + " summary shortened for " + audience + " reader",
					boundaryClass));
			}
		}
		return cases;
	}

	/**
	 * Returns what a new set is requested for.
	 *
	 * @param proposal the current proposal
	 * @param tests    the identifiers of the tests
	 * @return the request's input
	 */
	private static Fresh fresh(DerivedProposal proposal, String... tests)
	{
		return new Fresh(proposal, PROFILES, List.of(tests));
	}

	/**
	 * Writes the project of a session that adds test cases to its tests' values files.
	 *
	 * @param fresh     what the session adds test cases for
	 * @param additions the test cases to add, by test identifier
	 * @return the session's project
	 * @throws IOException if a file cannot be written
	 */
	private Path session(Fresh fresh, Map<String, List<ObjectNode>> additions) throws IOException
	{
		Path project = directories.add(Files.createTempDirectory("fresh-held-out-"));
		protocol.request(ContractToolSessions.PROMPT_SYSTEM, fresh).files().write(project);
		Path draft = project.resolve(ContractContext.read(json, contextFile(project)).draft());
		for (Map.Entry<String, List<ObjectNode>> entry : additions.entrySet())
		{
			Path values = draft.resolve(testDirectory(entry.getKey())).resolve("values.json");
			ObjectNode root = (ObjectNode) json.readTree(Files.readString(values, UTF_8));
			ArrayNode testCases = (ArrayNode) root.get("test_cases");
			for (ObjectNode testCase : entry.getValue())
				testCases.add(testCase);
			Files.writeString(values, json.writerWithDefaultPrettyPrinter().writeValueAsString(root), UTF_8);
		}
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
		return ContractToolSessions.completed(project, directories.add(Files.createTempDirectory("fresh-init-")));
	}

	/**
	 * Returns the outcome of a session when it ends.
	 *
	 * @param project the session's project
	 * @param fresh   what the session adds test cases for
	 * @return the result
	 * @throws IOException              if a directory cannot be created
	 * @throws InvalidProposalException if the result is refused
	 */
	private Result result(Path project, Fresh fresh) throws IOException, InvalidProposalException
	{
		return protocol.result(completed(project), ContractToolSessions.PROMPT_SYSTEM, fresh);
	}

	/**
	 * Returns the problems for which a session's result is refused when it ends.
	 *
	 * @param project the session's project
	 * @param fresh   what the session adds test cases for
	 * @return the problems
	 * @throws IOException if a directory cannot be created
	 */
	private List<String> refusal(Path project, Fresh fresh) throws IOException
	{
		try
		{
			result(project, fresh);
			throw new AssertionError("The result was accepted");
		}
		catch (InvalidProposalException e)
		{
			return e.problems();
		}
	}

	/**
	 * Returns the lint results of a test whose lint trials ran some test cases.
	 *
	 * @param test      the test
	 * @param testCases the test cases that its trials ran
	 * @return the lint result
	 * @throws IOException if a directory cannot be created
	 */
	private LintResult lintTrials(PromptTest test, List<TestCase> testCases) throws IOException
	{
		Path project = directories.add(Files.createTempDirectory("lint-trial-"));
		SessionResult.Completed session = completed(project);
		List<Sha256> plan = new ArrayList<>();
		List<LintTrial> trials = new ArrayList<>();
		for (TestCase testCase : testCases)
		{
			for (LintRole role : LintRole.values())
			{
				int position = LintPlan.position(trials.size() / 2, role);
				Sha256 key = Sha256.of(("trial " + position).getBytes(UTF_8));
				plan.add(key);
				trials.add(new LintTrial(position, role, testCase, key, session, Map.of(), Map.of(), Map.of(), "",
					Optional.empty(), List.of()));
			}
		}
		return new LintResult(test.id(), Harness.CLAUDE, "cell", 1, plan, trials, null, false, Map.of());
	}

	/**
	 * Verifies that only a test whose lint trials ran a held-out test case needs new ones: a test that a lint record
	 * matched ran no trial, and a test whose trials ran development test cases only saw no held-out input.
	 *
	 * @throws IOException              if a file cannot be read or written
	 * @throws InvalidProposalException if a proposal is refused
	 */
	@Test
	public void choosesTestsWhoseTrialsRanHeldOut() throws IOException, InvalidProposalException
	{
		// Requirement: R-I97
		Contract contract = proposal().contract();
		Split split = contract.split();
		PromptTest formatting = contract.findTest("formatting").orElseThrow();
		PromptTest plainList = contract.findTest("plain_list").orElseThrow();
		PromptTest safety = contract.findTest("safety").orElseThrow();
		LintResult everyCase = lintTrials(formatting, formatting.allTestCases());
		LintResult developmentOnly = lintTrials(plainList, split.testCases(plainList, Part.DEVELOPMENT));
		LintResult heldOutOnly = lintTrials(safety, split.testCases(safety, Part.HELD_OUT));

		Map<String, LintResult> results = new LinkedHashMap<>();
		results.put("plain_list", developmentOnly);
		results.put("formatting", everyCase);
		results.put("safety", heldOutOnly);
		requireThat(FreshHeldOut.affected(contract, results), "affected").isEqualTo(List.of("formatting", "safety"));
		requireThat(FreshHeldOut.affected(contract, Map.of("plain_list", developmentOnly)), "developmentOnly").
			isEmpty();
		requireThat(FreshHeldOut.affected(contract, Map.of()), "recordMatched").isEmpty();
	}

	/**
	 * Verifies that one request covers every affected test, gives the tests' existing test cases and boundary
	 * classes, and names no part of the split, in its text or in its project.
	 *
	 * @throws IOException              if a file cannot be read or written
	 * @throws InvalidProposalException if a proposal is refused
	 */
	@Test
	public void oneRequestCoversEveryTestAndNamesNoPart() throws IOException, InvalidProposalException
	{
		// Requirement: R-I97
		SessionRequest request = protocol.request(ContractToolSessions.PROMPT_SYSTEM,
			fresh(proposal(), "formatting", "plain_list"));
		String turn = request.turns().getFirst();

		requireThat(request.turns().size(), "turns").isEqualTo(1);
		requireThat(turn, "turn").contains("`formatting`").contains("`plain_list`").
			contains("a formal summary shortened for an expert reader").contains("`casual_tone`").
			contains("three colors").contains("`item_kind`").doesNotContain("`safety`");
		String lowerCase = turn.toLowerCase(java.util.Locale.ROOT);
		for (String word : PART_WORDS)
			requireThat(lowerCase, "turn").withContext(word, "word").doesNotContain(word);
		requireThat(request.followUp().isPresent(), "followUp").isTrue();

		Path project = directories.add(Files.createTempDirectory("fresh-held-out-"));
		request.files().write(project);
		ContractContext context = ContractContext.read(json, contextFile(project));
		requireThat(context.revision().orElseThrow().kind(), "kind").
			isEqualTo(ContractContext.Revision.Kind.FRESH_HELD_OUT);
		requireThat(context.revision().orElseThrow().examined(), "examined").
			isEqualTo(List.of("formatting", "plain_list"));
		Path draft = project.resolve(context.draft());
		requireThat(Files.isRegularFile(draft.resolve(testDirectory("formatting")).resolve("values.json")), "formatting").
			isTrue();
		requireThat(Files.isRegularFile(draft.resolve(testDirectory("plain_list")).resolve("values.json")),
			"plain_list").isTrue();
		requireThat(Files.exists(draft.resolve(testDirectory("safety"))), "safety").isFalse();
	}

	/**
	 * Verifies that every earlier test case moves to the development part, whatever part it was in, that the new test
	 * cases are added, and that the proposal records the earlier test cases and how many held-out ones they replaced.
	 *
	 * @throws IOException              if a file cannot be read or written
	 * @throws InvalidProposalException if a proposal is refused
	 */
	@Test
	public void movesEveryEarlierTestCaseToDevelopment() throws IOException, InvalidProposalException
	{
		// Requirement: R-I97
		DerivedProposal before = proposal();
		PromptTest earlier = before.contract().findTest("formatting").orElseThrow();
		List<TestCase> earlierCases = earlier.allTestCases();
		int heldOut = before.contract().split().testCases(earlier, Part.HELD_OUT).size();
		requireThat(heldOut, "heldOutBefore").isGreaterThan(0);
		Fresh fresh = fresh(before, "formatting");

		Result result = result(session(fresh, Map.of("formatting", formattingCases(1))), fresh);

		Contract contract = result.proposal().contract();
		PromptTest test = contract.findTest("formatting").orElseThrow();
		for (TestCase testCase : earlierCases)
			requireThat(contract.split().partOf(test, testCase), "part").withContext(testCase, "testCase").
				isEqualTo(Part.DEVELOPMENT);
		requireThat(test.allTestCases().size(), "testCases").isEqualTo(earlierCases.size() + 3);
		requireThat(test.committedTestCases(), "committed").isEqualTo(earlierCases);
		List<TestCase> written = test.allTestCases().subList(earlierCases.size(), test.allTestCases().size());
		requireThat(result.proposal().replaced(), "replaced").
			isEqualTo(Map.of("formatting", new Replaced(earlierCases, heldOut, Optional.of(written))));
		requireThat(result.proposal().contract().findTest("safety"), "safety").
			isEqualTo(before.contract().findTest("safety"));
		requireThat(result.proposal().derivation(), "derivation").isEqualTo(before.derivation());
		String values = Files.readString(result.proposal().draft().resolve(testDirectory("formatting")).
			resolve("values.json"), UTF_8);
		requireThat(values, "values").contains("a manager reader").contains("a formal summary shortened for an expert");
	}

	/**
	 * Verifies that two new outcomes of a class both go to the held-out part when the class's earlier outcomes count
	 * as development, whatever the salt.
	 *
	 * @param salt the salt of the split
	 * @throws IOException              if a file cannot be read or written
	 * @throws InvalidProposalException if a proposal is refused
	 */
	@Test(dataProvider = "salts")
	public void putsTwoNewOutcomesHeldOut(long salt) throws IOException, InvalidProposalException
	{
		// Requirement: R-I97
		DerivedProposal before = proposal(salt, _ ->
		{
		});
		Fresh fresh = fresh(before, "formatting");
		List<ObjectNode> added = formattingCases(2);

		Result result = result(session(fresh, Map.of("formatting", added)), fresh);

		Contract contract = result.proposal().contract();
		PromptTest test = contract.findTest("formatting").orElseThrow();
		Set<String> outcomes = new HashSet<>();
		for (ObjectNode testCase : added)
			outcomes.add(testCase.get("expected_outcome").asString());
		for (TestCase testCase : test.testCases())
		{
			requireThat(outcomes.remove(testCase.expectedOutcome()), "isNew").
				withContext(testCase.expectedOutcome(), "outcome").isTrue();
			requireThat(contract.split().partOf(test, testCase), "part").
				withContext(testCase.expectedOutcome(), "outcome").isEqualTo(Part.HELD_OUT);
		}
		requireThat(outcomes, "unplaced").isEmpty();
		for (String boundaryClass : CLASSES)
		{
			requireThat(contract.split().outcomeCount(test, Part.HELD_OUT, boundaryClass), boundaryClass).isEqualTo(2);
		}
	}

	/**
	 * Verifies that a new test case whose expected outcome equals an existing one's, ignoring case and spacing, is
	 * refused with a problem that names the class and no part.
	 *
	 * @throws IOException              if a file cannot be read or written
	 * @throws InvalidProposalException if a proposal is refused
	 */
	@Test
	public void refusesAnOutcomeEqualToAnExistingOne() throws IOException, InvalidProposalException
	{
		// Requirement: R-I97
		Fresh fresh = fresh(proposal(), "formatting");
		List<ObjectNode> added = formattingCases(1);
		added.add(formattingCase("a formal", "a lawyer", "A  FORMAL summary shortened   for an expert reader",
			"formal_tone"));
		Path project = session(fresh, Map.of("formatting", added));

		List<String> problems = refusal(project, fresh);

		requireThat(problems.size(), "problems").isEqualTo(1);
		String problem = problems.getFirst();
		requireThat(problem, "problem").contains("formal_tone").
			contains("A  FORMAL summary shortened   for an expert reader").contains("values.json");
		assertNamesNoPart(problem);
		String correction = correction(project, fresh).orElseThrow();
		requireThat(correction, "correction").contains("formal_tone");
		assertNamesNoPart(correction);
	}

	/**
	 * Verifies that an earlier test case that the values file holds again under another boundary class is refused, with
	 * a problem that names the class that it keeps and no part, and that the problem is the only one.
	 *
	 * @throws IOException              if a file cannot be read or written
	 * @throws InvalidProposalException if a proposal is refused
	 */
	@Test
	public void refusesRetaggedEarlierTestCase() throws IOException, InvalidProposalException
	{
		// Requirement: R-I97
		Fresh fresh = fresh(proposal(), "formatting");
		List<ObjectNode> added = formattingCases(1);
		added.add(formattingCase("a formal", "an expert", "a formal summary shortened for an expert reader",
			"terse_tone"));
		Path project = session(fresh, Map.of("formatting", added));

		List<String> problems = refusal(project, fresh);

		requireThat(problems.size(), "problems").isEqualTo(1);
		String problem = problems.getFirst();
		requireThat(problem, "problem").contains("values.json").
			contains("a formal summary shortened for an expert reader").contains("keeps its boundary class `formal_tone`");
		assertNamesNoPart(problem);
	}

	/**
	 * Verifies that a class without a new outcome is refused with a problem that names the class and no part.
	 *
	 * @throws IOException              if a file cannot be read or written
	 * @throws InvalidProposalException if a proposal is refused
	 */
	@Test
	public void refusesAClassWithoutANewOutcome() throws IOException, InvalidProposalException
	{
		// Requirement: R-I97
		Fresh fresh = fresh(proposal(), "formatting");
		List<ObjectNode> added = new ArrayList<>(formattingCases(2).subList(0, 4));
		Path project = session(fresh, Map.of("formatting", added));

		List<String> problems = refusal(project, fresh);

		requireThat(problems.size(), "problems").isEqualTo(1);
		requireThat(problems.getFirst(), "problem").contains("terse_tone").doesNotContain("formal_tone").
			doesNotContain("casual_tone");
		assertNamesNoPart(problems.getFirst());
		requireThat(correction(project, fresh).orElseThrow(), "correction").contains("terse_tone");
	}

	/**
	 * Verifies that a test with fewer than two new outcomes in total is refused, naming the test.
	 *
	 * @throws IOException              if a file cannot be read or written
	 * @throws InvalidProposalException if a proposal is refused
	 */
	@Test
	public void refusesFewerThanTwoNewOutcomes() throws IOException, InvalidProposalException
	{
		// Requirement: R-I97
		Fresh fresh = fresh(proposal(), "plain_list");
		ObjectNode only = json.createObjectNode();
		only.putObject("values").put("kind", "birds");
		only.put("expected_outcome", "three birds");
		only.put("boundary_class", "item_kind");
		Path project = session(fresh, Map.of());
		Path file = project.resolve(ContractContext.read(json, contextFile(project)).draft()).
			resolve(testDirectory("plain_list")).resolve("values.json");
		ObjectNode root = (ObjectNode) json.readTree(Files.readString(file, UTF_8));
		((ArrayNode) root.get("test_cases")).add(only);
		Files.writeString(file, json.writeValueAsString(root), UTF_8);

		List<String> problems = refusal(project, fresh);

		requireThat(problems.size(), "problems").isEqualTo(1);
		requireThat(problems.getFirst(), "problem").contains("plain_list").contains("2");
		assertNamesNoPart(problems.getFirst());
	}

	/**
	 * Verifies that a result that changes a file other than the affected tests' values files is refused, and that a
	 * result that changes a test that was not asked for is refused.
	 *
	 * @throws IOException              if a file cannot be read or written
	 * @throws InvalidProposalException if a proposal is refused
	 */
	@Test
	public void refusesChangesOutsideTheValuesFiles() throws IOException, InvalidProposalException
	{
		// Requirement: R-I97
		Fresh fresh = fresh(proposal(), "formatting");
		Path project = session(fresh, Map.of("formatting", formattingCases(1)));
		Path draft = project.resolve(ContractContext.read(json, contextFile(project)).draft());
		Path scenario = testDirectory("formatting").resolve("scenario.md");
		Files.writeString(draft.resolve(scenario), "Changed.\n", UTF_8);

		List<String> problems = refusal(project, fresh);

		requireThat(problems.toString(), "problems").contains(scenario.toString().replace('\\', '/'));
	}

	/**
	 * Returns the correction turn that a session receives after it ends.
	 *
	 * @param project the session's project
	 * @param fresh   what the session adds test cases for
	 * @return the turn, or empty if the result is valid
	 * @throws IOException if a directory cannot be created
	 */
	private Optional<String> correction(Path project, Fresh fresh) throws IOException
	{
		FollowUp followUp = protocol.request(ContractToolSessions.PROMPT_SYSTEM, fresh).followUp().orElseThrow();
		return followUp.next(completed(project));
	}

	/**
	 * Verifies that a text names no part of the split.
	 *
	 * @param text the text
	 */
	private static void assertNamesNoPart(String text)
	{
		String lowerCase = text.toLowerCase(java.util.Locale.ROOT);
		for (String word : PART_WORDS)
			requireThat(lowerCase, "text").withContext(word, "word").doesNotContain(word);
	}

	/**
	 * Verifies that {@code contract check} in the session accepts a valid new set and refuses an invalid one with the
	 * problems that CAT reports when the session ends.
	 *
	 * @throws IOException              if a file cannot be read or written
	 * @throws InvalidProposalException if a proposal is refused
	 */
	@Test
	public void contractCheckAppliesTheSameRules() throws IOException, InvalidProposalException
	{
		// Requirement: R-I97
		Fresh fresh = fresh(proposal(), "formatting");
		Path valid = session(fresh, Map.of("formatting", formattingCases(1)));
		Report accepted = ContractToolSessions.check(json, contextFile(valid));
		requireThat(accepted.exitCode(), "exitCode").withContext(accepted.output(), "output").isEqualTo(0);

		Path invalid = session(fresh, Map.of("formatting", new ArrayList<>(formattingCases(2).subList(0, 4))));
		Report refused = ContractToolSessions.check(json, contextFile(invalid));
		requireThat(refused.exitCode(), "exitCode").isNotEqualTo(0);
		requireThat(refused.output(), "output").contains("terse_tone");
		assertNamesNoPart(refused.output());
	}

	/**
	 * Verifies that a session whose draft directory holds more than the byte limit is refused when it ends, and by
	 * {@code contract check} in the session, with the limit.
	 *
	 * @throws IOException              if a file cannot be read or written
	 * @throws InvalidProposalException if the proposal is refused
	 */
	@Test
	public void refusesDraftAboveByteLimit() throws IOException, InvalidProposalException
	{
		Fresh fresh = fresh(proposal(), "formatting");
		Path project = session(fresh, Map.of("formatting", formattingCases(1)));
		Path draft = project.resolve(ContractContext.read(json, contextFile(project)).draft());
		SparseFiles.create(draft.resolve("large.bin"), 256 * 1024 * 1024 + 1L);

		List<String> problems = refusal(project, fresh);
		Report checked = ContractToolSessions.check(json, contextFile(project));

		String limit = "the files in this folder hold more than 268435456 bytes, the limit";
		requireThat(problems, "problems").size().isEqualTo(1);
		requireThat(problems.getFirst(), "problem").contains(limit);
		requireThat(checked.exitCode(), "exitCode").isNotEqualTo(0);
		requireThat(checked.output(), "output").contains(limit);
	}

	/**
	 * The checks that run no evaluator, and the layout that every launch denies.
	 *
	 * @param checks the checks
	 * @param layout the layout
	 */
	private record Fixture(LintChecks checks, HeldOutLayout layout)
	{
	}

	/**
	 * Returns checks that run no evaluator, and the layout that denies the directory that their secrecy check denies.
	 *
	 * @param scope owns the directories
	 * @return the checks and the layout
	 * @throws IOException if a directory cannot be created
	 */
	private Fixture fixture(TemporaryDirectories scope) throws IOException
	{
		Path heldOut = scope.add(Files.createTempDirectory("fresh-denied-"));
		HeldOutLayout layout = new HeldOutLayout(Set.of(heldOut), Set.of(heldOut.resolve("values.json")));
		return new Fixture(new LintChecks(new EvaluatorPrompt(json,
			scope.add(Files.createTempDirectory("fresh-evaluator-"))),
			new FixedCalibrator(FixedCalibrator.STANDARD_CAP), new HeldOutSecrecy(_ -> Set.of(heldOut)),
			scope.add(Files.createTempDirectory("fresh-checks-"))), layout);
	}

	/**
	 * Verifies that a staging failure in the new set fails the checks that run on the set, and opens a repair round
	 * that names the check and the test, with a request for the round that holds the test.
	 *
	 * @throws IOException              if a file cannot be read or written
	 * @throws InvalidProposalException if a proposal is refused
	 */
	@Test
	public void stagingFailureOpensRepairRound() throws IOException, InvalidProposalException
	{
		// Requirement: R-I97
		DerivedProposal before = proposal(ContractFixtures.SALT, test -> ((ArrayNode) test.get("workspace_files")).
			addObject().put("path", "notes/{{tone}}.md").put("content", "Notes."));
		requireThat(passes(before.contract(), "before"), "before").isTrue();
		Fresh fresh = fresh(before, "formatting");
		List<ObjectNode> added = formattingCases(1);
		// The value is within the limit of a value in a file name, but with ".md" the file name is longer than a file
		// system accepts, so only staging finds it
		added.set(0, formattingCase("a" + "x".repeat(252), "a manager", "a formal summary shortened for a manager reader",
			"formal_tone"));
		Result result = result(session(fresh, Map.of("formatting", added)), fresh);

		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Fixture fixture = fixture(scope);
			LintOutcome outcome = FreshHeldOut.check(fixture.checks(), result.proposal().contract(), fixture.layout());

			LintReport report = ((LintOutcome.Checked) outcome).report();
			requireThat(report.failedTests(), "failedTests").isEqualTo(Set.of("formatting"));
			LintFailure failure = report.failures("formatting").getFirst();
			requireThat(failure.check(), "check").isEqualTo(LintCheck.STAGING);
			TestRepair test = new TestRepair("formatting", report.failures("formatting"), List.of());
			LintRepair loop = LintRepair.start();
			requireThat(loop.notice(List.of(test.lint())), "notice").contains("`formatting`").contains("staging").
				contains("round 1");
			Repair repair = new Repair(result.proposal(), PROFILES, loop.nextRound(), List.of(test), List.of(), "");
			SessionRequest request = repairProtocol.request(ContractToolSessions.PROMPT_SYSTEM, repair);
			requireThat(request.turns().getFirst(), "turn").contains("`formatting`").contains("staging");
		}
	}

	/**
	 * Returns whether every test of a contract passes the checks that run no trial.
	 *
	 * @param contract the contract
	 * @param name     the contract's name in a message
	 * @return {@code true} if no test fails
	 * @throws IOException if a directory cannot be created
	 */
	private boolean passes(Contract contract, String name) throws IOException
	{
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Fixture fixture = fixture(scope);
			LintOutcome outcome = FreshHeldOut.check(fixture.checks(), contract, fixture.layout());
			requireThat(outcome, name).isInstanceOf(LintOutcome.Checked.class);
			return ((LintOutcome.Checked) outcome).report().failures().isEmpty();
		}
	}

	/**
	 * Verifies that after a later round changes an assertion, the earlier test cases stay in the development part, the
	 * new ones stay added, and no lint trial runs a new test case.
	 *
	 * @throws IOException              if a file cannot be read or written
	 * @throws InvalidProposalException if a proposal is refused
	 */
	@Test
	public void laterChangeRunsNoTrialOnNewCase() throws IOException, InvalidProposalException
	{
		// Requirement: R-I97
		DerivedProposal before = proposal();
		List<TestCase> earlierCases = before.contract().findTest("formatting").orElseThrow().allTestCases();
		Fresh fresh = fresh(before, "formatting");
		DerivedProposal fresher = result(session(fresh, Map.of("formatting", formattingCases(1))), fresh).proposal();
		ObjectNode revised = formattingItem(formattingCases(1));
		((ObjectNode) revised.get("assertions").get(0)).put("statement",
			"The summary's first sentence shows the requested tone.");

		DerivedProposal proposal = round(fresher, revised);
		Contract contract = proposal.contract();
		PromptTest test = contract.findTest("formatting").orElseThrow();
		requireThat(test.assertions().getFirst().assertion().statement(), "statement").
			isEqualTo("The summary's first sentence shows the requested tone.");
		for (TestCase testCase : earlierCases)
			requireThat(contract.split().partOf(test, testCase), "part").withContext(testCase, "testCase").
				isEqualTo(Part.DEVELOPMENT);
		requireThat(proposal.replaced(), "replaced").isEqualTo(fresher.replaced());
		Map<String, Set<TestCase>> added = FreshHeldOut.added(contract, proposal.replaced());
		requireThat(added.keySet(), "tests").isEqualTo(Set.of("formatting"));
		requireThat(added.get("formatting").size(), "added").isEqualTo(3);
		requireThat(LintPlan.testCases(test, added.get("formatting")), "lintTrials").isEqualTo(earlierCases);
	}

	/**
	 * Verifies that a stored proposal restores with the test cases that a new set replaced as committed ones, so that
	 * they stay in the development part, and that restoring without them draws the split again.
	 *
	 * @throws IOException              if a file cannot be read or written
	 * @throws InvalidProposalException if a proposal is refused
	 */
	@Test
	public void restoreKeepsReplacedInDevelopment() throws IOException, InvalidProposalException
	{
		// Requirement: R-I97
		DerivedProposal before = proposal();
		Fresh fresh = fresh(before, "formatting");
		DerivedProposal fresher = result(session(fresh, Map.of("formatting", formattingCases(1))), fresh).proposal();
		List<TestCase> earlierCases = fresher.replaced().get("formatting").earlier();

		DerivedProposal restored = contractAuthor.proposal(fresher.derivation(), fresher.draft(),
			fresher.observedSources(), PROFILES, ContractFixtures.SALT, fresher.replaced());

		PromptTest test = restored.contract().findTest("formatting").orElseThrow();
		requireThat(restored.replaced(), "replaced").isEqualTo(fresher.replaced());
		requireThat(test.committedTestCases(), "committed").isEqualTo(earlierCases);
		requireThat(restored.contract(), "contract").isEqualTo(fresher.contract());
		for (TestCase testCase : earlierCases)
		{
			requireThat(restored.contract().split().partOf(test, testCase), "part").
				withContext(testCase, "testCase").isEqualTo(Part.DEVELOPMENT);
		}
	}

	/**
	 * Returns the item of the prompt test {@code formatting} that a lint repair round or a test revision returns: the
	 * test of {@code derivation.json} with more test cases.
	 *
	 * @param more the test cases to add, as {@link #formattingCase} returns them
	 * @return the item, whose test cases hold their values inline
	 */
	private ObjectNode formattingItem(List<ObjectNode> more)
	{
		ObjectNode item = (ObjectNode) json.readTree(ContractToolSessions.derivation(json, _ ->
		{
		})).get("tests").get(0);
		ArrayNode testCases = (ArrayNode) item.get("test_cases");
		for (ObjectNode added : more)
		{
			ObjectNode testCase = testCases.addObject();
			ArrayNode values = testCase.putArray("values");
			for (Map.Entry<String, JsonNode> value : added.get("values").properties())
				values.addObject().put("variable", value.getKey()).put("text", value.getValue().asString());
			testCase.put("expected_outcome", added.get("expected_outcome").asString());
			testCase.put("boundary_class", added.get("boundary_class").asString());
		}
		return item;
	}

	/**
	 * Returns the proposal of a lint repair round that returns the prompt test {@code formatting} as revised.
	 *
	 * @param current the proposal that the round repairs
	 * @param item    the test's item that the round returns
	 * @return the round's proposal
	 * @throws IOException              if a file cannot be read or written
	 * @throws InvalidProposalException if the round's result is refused
	 */
	private DerivedProposal round(DerivedProposal current, ObjectNode item) throws IOException,
		InvalidProposalException
	{
		LintFailure failure = new LintFailure("formatting", LintCheck.SUFFICIENCY, "Boundary class `formal_tone` has " +
			"too few test cases for a verdict.");
		Repair repair = new Repair(current, PROFILES, 1, List.of(new TestRepair("formatting", List.of(failure),
			List.of())), List.of(), "");
		Path project = directories.add(Files.createTempDirectory("lint-repair-"));
		repairProtocol.request(ContractToolSessions.PROMPT_SYSTEM, repair).files().write(project);
		ContractContext context = ContractContext.read(json, contextFile(project));
		ObjectNode entry = json.createObjectNode();
		entry.put("id", "formatting");
		entry.put("result", "revised");
		entry.put("reasons", "The test needed other test cases.");
		entry.set("test", item);
		entry.putNull("proposed_change");
		ObjectNode output = json.createObjectNode();
		output.putArray("tests").add(entry);
		String roundResult = DraftFixtures.writeLintRound(json, json.writeValueAsString(output),
			project.resolve(context.draft()), Path.of("CLAUDE.md"), Map.of());
		Files.writeString(project.resolve(context.proposalFile()), roundResult, UTF_8);
		Round round = repairProtocol.result(completed(project), ContractToolSessions.PROMPT_SYSTEM, repair, _ ->
		{
		});
		return round.proposal().orElseThrow();
	}

	/**
	 * Returns the expected outcomes of test cases.
	 *
	 * @param testCases the test cases
	 * @return the expected outcomes
	 */
	private static Set<String> outcomes(Collection<TestCase> testCases)
	{
		Set<String> outcomes = new HashSet<>();
		for (TestCase testCase : testCases)
			outcomes.add(testCase.expectedOutcome());
		return outcomes;
	}

	/**
	 * Returns the expected outcomes of new test cases.
	 *
	 * @param testCases the test cases, as {@link #formattingCase} returns them
	 * @return the expected outcomes
	 */
	private static Set<String> nodeOutcomes(List<ObjectNode> testCases)
	{
		Set<String> outcomes = new HashSet<>();
		for (ObjectNode testCase : testCases)
			outcomes.add(testCase.get("expected_outcome").asString());
		return outcomes;
	}

	/**
	 * Returns the test cases of a test that have some expected outcomes.
	 *
	 * @param test     the test
	 * @param outcomes the expected outcomes
	 * @return the test cases, in the order of the test
	 */
	private static List<TestCase> withOutcomes(PromptTest test, Set<String> outcomes)
	{
		return test.allTestCases().stream().filter(testCase -> outcomes.contains(testCase.expectedOutcome())).
			toList();
	}

	/**
	 * Verifies that a test case that a repair round changes or adds after a new set gets lint trials, while the new
	 * set's unchanged test cases get none; that lint trials of a held-out one of them ask for another new set; and
	 * that the next new set keeps the earlier set's unchanged test cases out of lint trials and adds the held-out test
	 * cases that it replaced to the count.
	 *
	 * @throws IOException              if a file cannot be read or written
	 * @throws InvalidProposalException if a proposal is refused
	 */
	@Test
	public void roundWrittenCasesGetLintTrials() throws IOException, InvalidProposalException
	{
		// Requirement: R-I97
		DerivedProposal before = proposal();
		List<TestCase> earlierCases = before.contract().findTest("formatting").orElseThrow().allTestCases();
		List<ObjectNode> set = new ArrayList<>(formattingCases(1));
		set.add(formattingCase("a formal", "an intern", "a formal summary shortened for an intern reader",
			"formal_tone"));
		Fresh fresh = fresh(before, "formatting");
		DerivedProposal fresher = result(session(fresh, Map.of("formatting", set)), fresh).proposal();
		List<ObjectNode> written = List.of(
			formattingCase("a terse", "a director", "a terse summary shortened for a director reader", "terse_tone"),
			formattingCase("a casual", "a director", "a casual summary shortened for a director reader",
				"casual_tone"));
		List<ObjectNode> unchanged = new ArrayList<>(set);
		unchanged.remove(2);
		List<ObjectNode> after = new ArrayList<>(unchanged);
		after.addAll(written);

		DerivedProposal repaired = round(fresher, formattingItem(after));

		Contract contract = repaired.contract();
		PromptTest test = contract.findTest("formatting").orElseThrow();
		Set<TestCase> added = FreshHeldOut.added(contract, repaired.replaced()).get("formatting");
		requireThat(outcomes(added), "added").isEqualTo(nodeOutcomes(unchanged));
		List<TestCase> writtenCases = withOutcomes(test, nodeOutcomes(written));
		List<TestCase> lintTrials = new ArrayList<>(earlierCases);
		lintTrials.addAll(writtenCases);
		requireThat(LintPlan.testCases(test, added), "lintTrials").isEqualTo(lintTrials);
		Split split = contract.split();
		boolean anyHeldOut = false;
		for (TestCase testCase : writtenCases)
		{
			boolean heldOut = split.partOf(test, testCase) == Part.HELD_OUT;
			anyHeldOut |= heldOut;
			List<String> affected = FreshHeldOut.affected(contract, Map.of("formatting",
				lintTrials(test, List.of(testCase))));
			List<String> expected = List.of();
			if (heldOut)
				expected = List.of("formatting");
			requireThat(affected, "affected").withContext(testCase, "testCase").isEqualTo(expected);
		}
		requireThat(anyHeldOut, "anyHeldOut").isTrue();

		Fresh again = fresh(repaired, "formatting");
		List<ObjectNode> second = new ArrayList<>();
		for (String boundaryClass : CLASSES)
		{
			String tone = "a " + boundaryClass.substring(0, boundaryClass.indexOf('_'));
			second.add(formattingCase(tone, "a client", tone + " summary shortened for a client reader",
				boundaryClass));
		}
		DerivedProposal secondSet = result(session(again, Map.of("formatting", second)), again).proposal();

		Set<String> stillAdded = new HashSet<>(nodeOutcomes(unchanged));
		stillAdded.addAll(nodeOutcomes(second));
		requireThat(outcomes(FreshHeldOut.added(secondSet.contract(), secondSet.replaced()).get("formatting")),
			"secondAdded").isEqualTo(stillAdded);
		int replacedBefore = repaired.replaced().get("formatting").heldOut();
		requireThat(replacedBefore, "replacedBefore").isEqualTo(fresher.replaced().get("formatting").heldOut());
		requireThat(secondSet.replaced().get("formatting").heldOut(), "heldOut").
			isEqualTo(replacedBefore + split.testCases(test, Part.HELD_OUT).size());
	}

	/**
	 * Verifies that the test cases that a test revision writes after a new set get lint trials: a revision replaces the
	 * new set's test cases, so none of the test's test cases is one that a new set wrote.
	 *
	 * @throws IOException              if a file cannot be read or written
	 * @throws InvalidProposalException if a proposal is refused
	 */
	@Test
	public void revisionWrittenCasesGetLintTrials() throws IOException, InvalidProposalException
	{
		// Requirement: R-I97
		DerivedProposal before = proposal();
		List<TestCase> earlierCases = before.contract().findTest("formatting").orElseThrow().allTestCases();
		List<ObjectNode> set = formattingCases(1);
		Fresh fresh = fresh(before, "formatting");
		DerivedProposal fresher = result(session(fresh, Map.of("formatting", set)), fresh).proposal();
		PromptAuthorKind kind = new PromptAuthorKind("tone_named_in_turn", List.of("f1"), FailureKind.TEST_DEFECT,
			List.of(), "The first turn names the tone that the assertion expects.");
		Examination examined = new Examination(fresher, PROFILES, new TestRevisionRequest("formatting",
			TestRevisionRequest.Trigger.TEST_DEFECT, List.of(kind), Map.of()), Map.of());
		Path project = directories.add(Files.createTempDirectory("test-revision-"));
		revisionProtocol.request(ContractToolSessions.PROMPT_SYSTEM, examined).files().write(project);
		ContractContext context = ContractContext.read(json, contextFile(project));
		List<ObjectNode> revisionWritten = new ArrayList<>();
		for (String boundaryClass : CLASSES)
		{
			String tone = "a " + boundaryClass.substring(0, boundaryClass.indexOf('_'));
			revisionWritten.add(formattingCase(tone, "a director", tone + " summary shortened for a director reader",
				boundaryClass));
		}
		ObjectNode output = json.createObjectNode();
		output.put("result", "revised");
		output.put("reasons", "The test needed a test case for a director.");
		output.set("test", formattingItem(revisionWritten));
		output.putNull("proposed_change");
		String written = DraftFixtures.writeRevision(json, json.writeValueAsString(output),
			project.resolve(context.draft()), Path.of("CLAUDE.md"), Map.of());
		Files.writeString(project.resolve(context.proposalFile()), written, UTF_8);

		TestRevisionProtocol.Result result = revisionProtocol.result(completed(project),
			ContractToolSessions.PROMPT_SYSTEM, examined);

		DerivedProposal revised = ((TestRevisionProtocol.Result.Revised) result).proposal();
		PromptTest test = revised.contract().findTest("formatting").orElseThrow();
		Set<TestCase> added = FreshHeldOut.added(revised.contract(), revised.replaced()).get("formatting");
		requireThat(added, "added").isEmpty();
		List<TestCase> lintTrials = new ArrayList<>(earlierCases);
		lintTrials.addAll(withOutcomes(test, nodeOutcomes(revisionWritten)));
		requireThat(lintTrials.size(), "lintTrials").isEqualTo(earlierCases.size() + revisionWritten.size());
		requireThat(LintPlan.testCases(test, added), "lintTrials").isEqualTo(lintTrials);
	}

	/**
	 * Verifies that a proposal stored before the test cases that new sets wrote were recorded counts every test case
	 * besides the earlier ones as written by a new set, so lint trials run none of them.
	 *
	 * @throws IOException              if a file cannot be read or written
	 * @throws InvalidProposalException if a proposal is refused
	 */
	@Test
	public void storedWithoutWrittenCasesCountsLaterOnes() throws IOException, InvalidProposalException
	{
		// Requirement: R-I97
		DerivedProposal before = proposal();
		List<TestCase> earlierCases = before.contract().findTest("formatting").orElseThrow().allTestCases();
		List<ObjectNode> set = formattingCases(1);
		Fresh fresh = fresh(before, "formatting");
		DerivedProposal fresher = result(session(fresh, Map.of("formatting", set)), fresh).proposal();
		List<ObjectNode> after = new ArrayList<>(set);
		after.add(formattingCase("a casual", "a director", "a casual summary shortened for a director reader",
			"casual_tone"));
		DerivedProposal repaired = round(fresher, formattingItem(after));
		Replaced stored = repaired.replaced().get("formatting");

		Map<String, Set<TestCase>> added = FreshHeldOut.added(repaired.contract(), Map.of("formatting",
			new Replaced(stored.earlier(), stored.heldOut(), Optional.empty())));

		PromptTest test = repaired.contract().findTest("formatting").orElseThrow();
		requireThat(outcomes(added.get("formatting")), "added").isEqualTo(nodeOutcomes(after));
		requireThat(LintPlan.testCases(test, added.get("formatting")), "lintTrials").isEqualTo(earlierCases);
	}
}
