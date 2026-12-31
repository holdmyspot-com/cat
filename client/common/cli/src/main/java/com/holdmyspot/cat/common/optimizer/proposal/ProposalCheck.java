package com.holdmyspot.cat.common.optimizer.proposal;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.common.Identifier;
import com.holdmyspot.cat.common.PortablePaths;
import com.holdmyspot.cat.common.optimizer.campaign.Harness;
import com.holdmyspot.cat.common.optimizer.contract.Assertion;
import com.holdmyspot.cat.common.optimizer.contract.BareValue;
import com.holdmyspot.cat.common.optimizer.contract.BuiltInTool;
import com.holdmyspot.cat.common.optimizer.contract.CapabilityRanking;
import com.holdmyspot.cat.common.optimizer.contract.Contract;
import com.holdmyspot.cat.common.optimizer.contract.ExpectedBehavior;
import com.holdmyspot.cat.common.optimizer.contract.WorkspaceFile;
import com.holdmyspot.cat.common.optimizer.contract.WorkspaceLimitException;
import com.holdmyspot.cat.common.optimizer.contract.WorkspaceReadBudget;
import com.holdmyspot.cat.common.optimizer.execution.AssertionRewrite.MeasurableCondition;
import com.holdmyspot.cat.common.optimizer.contract.InvalidProposalException;
import com.holdmyspot.cat.common.optimizer.contract.AssertionEvaluatorProfile;
import com.holdmyspot.cat.common.optimizer.contract.MappedAssertion;
import com.holdmyspot.cat.common.optimizer.contract.OnToolFailure;
import com.holdmyspot.cat.common.optimizer.contract.PromptTest;
import com.holdmyspot.cat.common.optimizer.contract.PromptTestFiles;
import com.holdmyspot.cat.common.optimizer.contract.PromptTestLocations;
import com.holdmyspot.cat.common.optimizer.contract.ProposalSchema;
import com.holdmyspot.cat.common.optimizer.contract.Requirement;
import com.holdmyspot.cat.common.optimizer.contract.Scenario;
import com.holdmyspot.cat.common.optimizer.contract.ScenarioFormatException;
import com.holdmyspot.cat.common.optimizer.contract.TestCase;
import com.holdmyspot.cat.common.optimizer.contract.TestValueJson;
import com.holdmyspot.cat.common.optimizer.contract.TrialProfile;
import com.holdmyspot.cat.common.optimizer.contract.TrialProfiles;
import com.holdmyspot.cat.common.optimizer.contract.ValuesFile;
import com.holdmyspot.cat.common.optimizer.contract.ValuesFile.DraftTestCase;
import com.holdmyspot.cat.common.optimizer.contract.VariableDeclaration;
import com.holdmyspot.cat.common.optimizer.inventory.FileContent;
import com.holdmyspot.cat.common.optimizer.inventory.FileDelta;
import com.holdmyspot.cat.common.optimizer.inventory.InventoryScanner;
import com.holdmyspot.cat.common.optimizer.inventory.UnifiedDiff;
import com.holdmyspot.cat.common.optimizer.lint.LintRecordFile;
import com.holdmyspot.cat.common.optimizer.report.EnumNames;
import com.holdmyspot.cat.common.secrets.WorkspaceReadBudgetSecrets;

import java.io.IOException;
import java.io.InputStream;
import java.io.StringReader;
import java.io.StringWriter;
import java.io.UncheckedIOException;
import java.nio.charset.CharacterCodingException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.SplittableRandom;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Validates a contract author's proposal file together with the prompt tests of its draft directory, and builds the
 * contract that they describe.
 * <p>
 * The proposal file names each prompt test by its directory in the draft directory. The prompt test's turns, variables,
 * expected behavior, time limit and assertions come from its {@value PromptTestFiles#SCENARIO}, its test cases from its
 * {@value ValuesFile#NAME} and its workspace files from the files that its patterns select. A recorded prompt test of
 * the target keeps its directory and receives the test cases that earlier campaigns committed; a new one lies directly
 * in the target's test directory and is named by its identifier.
 * <p>
 * Every problem names the file and line, or the JSON path of the proposal file, that it concerns. The session end, the
 * restoring of a stored proposal and the contract author's {@code contract check} all validate through this class.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 */
public final class ProposalCheck
{
	/**
	 * The placeholder by which an assertion's statement refers to the test case's expected outcome.
	 */
	private static final String EXPECTED_OUTCOME_PLACEHOLDER = "{{" + TestCase.EXPECTED_OUTCOME + "}}";
	/**
	 * Matches a problem that concerns one prompt test of the completed proposal: its index, the rest of its JSON path
	 * and its message.
	 */
	private static final Pattern TEST_PROBLEM = Pattern.compile("^\\$\\.tests\\[(\\d+)]([^:]*): (.*)$",
		Pattern.DOTALL);
	/**
	 * Matches the JSON path of a test case of a completed prompt test: its index and the rest of the path.
	 */
	private static final Pattern TEST_CASE_PATH = Pattern.compile("^\\.test_cases\\[(\\d+)](.*)$");
	/**
	 * The key of the criteria that an evaluator applies, to every assertion or to one.
	 */
	private static final String RUBRIC = "rubric";
	/**
	 * The key of when an evaluator passes and fails an assertion, for every assertion or for one.
	 */
	private static final String DECISION_RULE = "decision_rule";
	/**
	 * Matches the JSON path of an assertion of a completed prompt test: its index and the rest of the path.
	 */
	private static final Pattern ASSERTION_PATH = Pattern.compile("^\\.assertions\\[(\\d+)](.*)$");
	/**
	 * The fields of a completed prompt test whose values come from its {@value PromptTestFiles#SCENARIO}.
	 */
	private static final Set<String> SCENARIO_FIELDS = Set.of(".turns", ".variables", ".expected_behavior",
		".time_limit_seconds", "." + ProposalSchema.STUB_DIRECTORY);
	/**
	 * The file name suffix of a scenario in an earlier format.
	 */
	private static final String MARKDOWN = ".md";
	private final JsonMapper json;
	private final ProposalSchema schema;
	private final EvaluatorTemplate evaluator;
	private final Path target;
	private final Path scenarioDirectory;
	private final boolean reportsExitStatus;
	/**
	 * The recorded prompt tests of the target, by their directory in the draft directory.
	 */
	private final Map<Path, RecordedTest> recorded;
	/**
	 * The paths, relative to the project, that the campaign can edit: a blocked edit or a referenced file at one of
	 * them is refused when a proposal is authored.
	 */
	private final Set<Path> editablePaths;

	/**
	 * A recorded prompt test of the campaign's target.
	 *
	 * @param citation         the recorded scenario's citation, relative to the project
	 * @param directory        the prompt test's directory in the draft directory, which is also its path relative to
	 *                         the project
	 * @param committed        the test cases that earlier campaigns committed to it
	 * @param linkTargetSource where a check gets the files and directories that the test's workspace links reach in
	 *                         the user's project, which example checks do not see
	 */
	public record RecordedTest(String citation, Path directory, List<TestCase> committed,
		LinkTargetSource linkTargetSource)
	{
		/**
		 * Creates a recorded prompt test.
		 *
		 * @param citation         the recorded scenario's citation, relative to the project
		 * @param directory        the prompt test's directory in the draft directory
		 * @param committed        the test cases that earlier campaigns committed to it
		 * @param linkTargetSource where a check gets the files and directories that the test's workspace links reach in
		 *                         the user's project, which example checks do not see
		 * @throws NullPointerException     if any of the arguments are null
		 * @throws IllegalArgumentException if {@code citation} is blank or {@code directory} is absolute
		 */
		public RecordedTest
		{
			requireThat(citation, "citation").isNotBlank();
			requireThat(PortablePaths.isRooted(directory), "isRooted(directory)").isFalse();
			committed = List.copyOf(committed);
			requireThat(linkTargetSource, "linkTargetSource").isNotNull();
		}

		/**
		 * Returns what the workspace links of the cited recorded scenario reach in the user's project.
		 *
		 * @return the link targets; none if the citation does not name a {@value PromptTestFiles#SCENARIO} in a
		 *   directory of the project
		 * @throws IOException if a file cannot be read
		 */
		FoundLinkTargets findLinkTargets() throws IOException
		{
			Optional<Path> citedDirectory = citedDirectory();
			if (citedDirectory.isEmpty())
				return FoundLinkTargets.NONE;
			return linkTargetSource.find(citedDirectory.get());
		}

		/**
		 * Returns the directory of the cited recorded scenario, which can hold a workspace.
		 *
		 * @return the directory, relative to the project, or empty if the citation does not name a
		 *   {@value PromptTestFiles#SCENARIO} in a directory of the project
		 */
		private Optional<Path> citedDirectory()
		{
			Path scenario = Path.of(citation).normalize();
			Path parent = scenario.getParent();
			if (PortablePaths.isRooted(scenario) || parent == null ||
				!scenario.getFileName().toString().equals(PromptTestFiles.SCENARIO))
			{
				return Optional.empty();
			}
			return Optional.of(parent);
		}
	}

	/**
	 * Where a check gets what the workspace links of a recorded prompt test reach in the user's project.
	 */
	public sealed interface LinkTargetSource
	{
		/**
		 * Returns what the workspace links of a recorded prompt test reach.
		 *
		 * @param testDirectory the recorded prompt test's directory, relative to the project
		 * @return the link targets
		 * @throws IOException if a file cannot be read
		 */
		FoundLinkTargets find(Path testDirectory) throws IOException;
	}

	/**
	 * Looks up link targets in the user's project, for a process that can read that project.
	 *
	 * @param userProject the user's project
	 */
	public record UserProjectLinkSource(Path userProject) implements LinkTargetSource
	{
		/**
		 * Creates a source that looks up link targets in the user's project.
		 *
		 * @param userProject the user's project
		 * @throws NullPointerException if {@code userProject} is null
		 */
		public UserProjectLinkSource
		{
			requireThat(userProject, "userProject").isNotNull();
		}

		@Override
		public FoundLinkTargets find(Path testDirectory) throws IOException
		{
			try
			{
				// A check may have read this test in another directory already, so this read takes its own room
				return new FoundLinkTargets(linkedTargets(userProject, userProject, testDirectory,
					new WorkspaceReadBudget()), Optional.empty());
			}
			catch (WorkspaceLimitException e)
			{
				return new FoundLinkTargets(Set.of(), Optional.of(e.getMessage()));
			}
		}
	}

	/**
	 * Link targets that a process found in the user's project, for this process or for one that cannot read that
	 * project, such as a contract author's session.
	 *
	 * @param paths        the files and directories that the links reach, relative to the project
	 * @param limitProblem why not all targets are known, because a workspace exceeds a limit, or empty if all are
	 *                     known
	 */
	public record FoundLinkTargets(Set<Path> paths, Optional<String> limitProblem) implements LinkTargetSource
	{
		/**
		 * The link targets of a recorded prompt test whose links reach nothing.
		 */
		public static final FoundLinkTargets NONE = new FoundLinkTargets(Set.of(), Optional.empty());

		/**
		 * Creates the link targets that were found.
		 *
		 * @param paths        the files and directories that the links reach, relative to the project
		 * @param limitProblem why not all targets are known, because a workspace exceeds a limit, or empty if all are
		 *                     known
		 * @throws NullPointerException     if any of the arguments are null
		 * @throws IllegalArgumentException if a path of {@code paths} is absolute
		 */
		public FoundLinkTargets
		{
			paths = Set.copyOf(paths);
			for (Path path : paths)
				requireThat(PortablePaths.isRooted(path), "isRooted(path)").isFalse();
			requireThat(limitProblem, "limitProblem").isNotNull();
		}

		@Override
		public FoundLinkTargets find(Path testDirectory)
		{
			return this;
		}
	}

	/**
	 * Returns the recorded prompt tests of a target, each at the directory that a draft directory gives it.
	 *
	 * @param scenarios the recorded scenarios of the target
	 * @return the recorded prompt tests, in citation order
	 * @throws NullPointerException if {@code scenarios} is null
	 */
	public static List<RecordedTest> recorded(RegressionScenarios scenarios)
	{
		List<RecordedTest> tests = new ArrayList<>();
		LinkTargetSource linkTargetSource = new UserProjectLinkSource(scenarios.project());
		for (Map.Entry<String, Path> entry : DraftDirectory.testDirectories(scenarios).entrySet())
		{
			tests.add(new RecordedTest(entry.getKey(), entry.getValue(),
				scenarios.committedTestCases(List.of(entry.getKey())), linkTargetSource));
		}
		return tests;
	}

	/**
	 * The mechanical validation of a draft, with evaluator inputs for tests that passed their own checks.
	 *
	 * @param proposal the parsed proposal, or empty when the draft cannot be assembled or parsed
	 * @param problems the reasons that prevent acceptance
	 * @param examples the mechanically valid examples with their selected cases
	 * @param evaluatorInputs the inputs for evaluating eligible tests independently of accepting the proposal
	 */
	public record Assessment(Optional<DerivedProposal> proposal, List<String> problems,
		List<AssertionChecks.PreparedExample> examples, Optional<EvaluatorInputs> evaluatorInputs)
	{
		/**
		 * Creates a mechanical assessment.
		 *
		 * @param proposal the parsed proposal, if any
		 * @param problems the reasons that prevent acceptance
		 * @param examples the mechanically valid examples with their selected cases
		 * @param evaluatorInputs the inputs for evaluating eligible tests
		 * @throws NullPointerException if an argument or a list member is null
		 */
		public Assessment
		{
			requireThat(proposal, "proposal").isNotNull();
			problems = List.copyOf(problems);
			examples = List.copyOf(examples);
			requireThat(evaluatorInputs, "evaluatorInputs").isNotNull();
		}

		/**
		 * Creates an assessment that has no separate evaluator inputs.
		 *
		 * @param proposal the parsed proposal, if any
		 * @param problems the reasons that prevent acceptance
		 * @param examples the mechanically valid examples with their selected cases
		 * @throws NullPointerException if an argument or a list member is null
		 */
		public Assessment(Optional<DerivedProposal> proposal, List<String> problems,
			List<AssertionChecks.PreparedExample> examples)
		{
			this(proposal, problems, examples, Optional.empty());
		}

		/**
		 * Returns this assessment of a proposal that its contract author wrote whole, which also refuses an evaluator
		 * rubric or decision rule that names an assertion. Every evaluator session receives that text, also a session
		 * that does not decide the named assertion. A test revision or a lint repair is not assessed this way, because
		 * it cannot change the evaluator of the confirmed contract.
		 *
		 * @return the assessment with a problem for each evaluator text that names an assertion
		 */
		public Assessment asWholeProposal()
		{
			if (proposal.isEmpty())
				return this;
			Contract contract = proposal.get().contract();
			Set<String> ids = new TreeSet<>();
			for (PromptTest test : contract.tests())
			{
				for (Assertion assertion : test.allAssertions())
					ids.add(assertion.id());
			}
			AssertionEvaluatorProfile evaluator = contract.evaluator();
			List<String> found = new ArrayList<>(problems);
			Map<String, String> textByName = new LinkedHashMap<>();
			textByName.put(RUBRIC, evaluator.rubric());
			textByName.put(DECISION_RULE, evaluator.decisionRule());
			for (Map.Entry<String, String> text : textByName.entrySet())
			{
				Set<String> named = namedAssertions(text.getValue(), ids);
				if (!named.isEmpty())
				{
					found.add("$.evaluator." + text.getKey() + ": the evaluator's " + text.getKey().replace('_', ' ') +
						" names the assertions " + named + ", but every evaluator session receives it, also one that " +
						"decides none of them. Keep in it only what applies to every evaluated assertion, and move " +
						"what applies to one assertion to that assertion's own " + text.getKey() + " in its item of " +
						"the test's assertions.");
				}
			}
			if (found.size() == problems.size())
				return this;
			return new Assessment(proposal, found, examples, evaluatorInputs);
		}

		/**
		 * Returns the proposal when every mechanical check passes.
		 *
		 * @return the accepted proposal
		 * @throws InvalidProposalException if the assessment contains problems
		 */
		DerivedProposal requireValid() throws InvalidProposalException
		{
			if (!problems.isEmpty())
				throw new InvalidProposalException(problems);
			return proposal.orElseThrow();
		}
	}

	/**
	 * The frozen evaluator and authored tests that the mechanical checks permit the evaluator to review.
	 *
	 * @param evaluator the evaluator that the proposal would freeze
	 * @param requirements the proposal's requirements, by identifier
	 * @param tests the mechanically eligible tests, in proposal order
	 */
	public record EvaluatorInputs(AssertionEvaluatorProfile evaluator, Map<String, Requirement> requirements,
		List<PromptTest> tests)
	{
		/**
		 * Copies the requirements and tests used for evaluated checks.
		 *
		 * @param evaluator the evaluator that the proposal would freeze
		 * @param requirements the proposal's requirements, by identifier
		 * @param tests the mechanically eligible tests, in proposal order
		 * @throws NullPointerException if an argument or a collection entry is null
		 */
		public EvaluatorInputs
		{
			requireThat(evaluator, "evaluator").isNotNull();
			requirements = Map.copyOf(requirements);
			tests = List.copyOf(tests);
		}
	}

	/**
	 * Creates a validator that refuses no blocked edit or referenced file for being editable.
	 *
	 * @param json              the operation-owned JSON mapper
	 * @param schema            the proposal schema
	 * @param evaluator             the evaluator fields that CAT adds to every proposal
	 * @param target            the campaign's target, relative to the project
	 * @param reportsExitStatus {@code true} if the harness reports the exit status of commands, so that a built-in
	 *                          check that needs it can be decided
	 * @param recorded          the recorded prompt tests of the target
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code target} is absolute
	 */
	public ProposalCheck(JsonMapper json, ProposalSchema schema, EvaluatorTemplate evaluator, Path target,
		boolean reportsExitStatus, List<RecordedTest> recorded)
	{
		this(json, schema, evaluator, target, reportsExitStatus, recorded, Set.of());
	}

	/**
	 * Creates a validator.
	 *
	 * @param json              the operation-owned JSON mapper
	 * @param schema            the proposal schema
	 * @param evaluator             the evaluator fields that CAT adds to every proposal
	 * @param target            the campaign's target, relative to the project
	 * @param reportsExitStatus {@code true} if the harness reports the exit status of commands, so that a built-in
	 *                          check that needs it can be decided
	 * @param recorded          the recorded prompt tests of the target
	 * @param editablePaths     the paths, relative to the project, that the campaign can edit, which no blocked edit
	 *                          or referenced file of a proposal that is being authored may name
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code target} is absolute
	 */
	public ProposalCheck(JsonMapper json, ProposalSchema schema, EvaluatorTemplate evaluator, Path target,
		boolean reportsExitStatus, List<RecordedTest> recorded, Set<Path> editablePaths)
	{
		requireThat(json, "json").isNotNull();
		requireThat(schema, "schema").isNotNull();
		requireThat(evaluator, "evaluator").isNotNull();
		requireThat(recorded, "recorded").isNotNull();
		requireThat(editablePaths, "editablePaths").isNotNull();
		this.editablePaths = Set.copyOf(editablePaths);
		this.json = json;
		this.schema = schema;
		this.evaluator = evaluator;
		this.target = target;
		this.scenarioDirectory = PromptTestLocations.scenarioDirectory(target);
		this.reportsExitStatus = reportsExitStatus;
		Map<Path, RecordedTest> byDirectory = new LinkedHashMap<>();
		for (RecordedTest test : recorded)
			byDirectory.put(test.directory(), test);
		this.recorded = byDirectory;
	}

	/**
	 * Returns this validation for a campaign whose editable files differ.
	 *
	 * @param editablePaths the paths, relative to the project, that the campaign can edit
	 * @return a validation that differs from this one only in the paths that it refuses
	 * @throws NullPointerException if {@code editablePaths} is null
	 */
	public ProposalCheck withEditablePaths(Set<Path> editablePaths)
	{
		return new ProposalCheck(json, schema, evaluator, target, reportsExitStatus, List.copyOf(recorded.values()),
			editablePaths);
	}

	/**
	 * Validates a proposal file and its draft directory as a contract author session leaves them.
	 *
	 * @param proposalFile    the proposal file, which this method changes
	 * @param project         the session's project, which holds the draft directory; problems name files relative to
	 *                        it, and a new prompt test's directory must not exist in it
	 * @param draft           the draft directory
	 * @param observedSources the prompt sources that the harness reported loading in the contract author session
	 * @param profiles        the profile inventory, its shipped capability ranking and the bindings that CAT read
	 *                        when the contract author ran
	 * @param salt            the salt that CAT drew for the proposal, which splits each test's outcome-changing
	 *                        combinations into the development part and the held-out part, and from which the seeds
	 *                        of the generator calls derive
	 * @return the proposal, without derived sources and without its prompt tests' changes
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws InvalidProposalException if the proposal file violates its schema, supplies an evaluator field, the trial
	 *                                  profiles or the derived sources that CAT owns, names a directory that is not a
	 *                                  recorded prompt test or a new one in the target's test directory, leaves out a
	 *                                  recorded prompt test, names a prompt test whose files are missing or malformed,
	 *                                  whose scenario has no expected behavior or whose assertions it does not map
	 *                                  one to one, leaves a bare expected outcome to an evaluator without a tool that
	 *                                  checks the value, declares an assertion whose built-in tool needs exit statuses
	 *                                  that the harness does not report, names an assertion in the evaluator's rubric
	 *                                  or decision rule, or breaks a rule of the contract model. The exception lists
	 *                                  every problem found.
	 * @throws UncheckedIOException     if a file cannot be read
	 */
	public DerivedProposal check(ObjectNode proposalFile, Path project, Path draft, String observedSources,
		ProfileEvidence profiles, long salt) throws InvalidProposalException
	{
		requireThat(project, "project").isNotNull();
		return inspect(proposalFile, project, draft, observedSources, profiles, salt, Map.of()).asWholeProposal().
			requireValid();
	}

	/**
	 * Validates a proposal file and a draft directory that holds the files of only some of its prompt tests, as a
	 * test revision session leaves them: the other prompt tests are given in the form that a completed proposal holds
	 * them.
	 *
	 * @param proposalFile    the proposal file, which this method changes
	 * @param project         the session's project, which holds the draft directory; problems name files relative to
	 *                        it, and a new prompt test's directory must not exist in it
	 * @param draft           the draft directory
	 * @param observedSources the prompt sources that the harness reported loading in the contract author session
	 * @param profiles        the profile inventory, its shipped capability ranking and the bindings that CAT read
	 *                        when the contract author ran
	 * @param salt            the salt that CAT drew for the proposal
	 * @param fixed           the completed form of each prompt test whose files the draft directory need not hold, by
	 *                        its directory, as {@link ProposalSchema#toJson(Contract)} writes it
	 * @return the proposal, without derived sources and without its prompt tests' changes
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws InvalidProposalException if the proposal breaks a rule that
	 *                                  {@link #check(ObjectNode, Path, Path, String, ProfileEvidence, long)} lists,
	 *                                  apart from naming an assertion in the evaluator's rubric or decision rule
	 * @throws UncheckedIOException     if a file cannot be read
	 */
	public DerivedProposal check(ObjectNode proposalFile, Path project, Path draft, String observedSources,
		ProfileEvidence profiles, long salt, Map<Path, ObjectNode> fixed) throws InvalidProposalException
	{
		requireThat(project, "project").isNotNull();
		requireThat(fixed, "fixed").isNotNull();
		return inspect(proposalFile, project, draft, observedSources, profiles, salt, fixed).requireValid();
	}

	/**
	 * Assesses a newly authored draft for a proposal or test revision.
	 *
	 * @param proposalFile the proposal file, which this method changes
	 * @param project the session's project directory
	 * @param draft the draft directory
	 * @param observedSources the prompt sources that the session observed loading
	 * @param profiles the profile inventory and capability ranking
	 * @param salt the salt that CAT drew for the proposal
	 * @param fixed completed tests that the draft directory need not hold, by their directory
	 * @return the mechanically checked draft and any problems
	 * @throws NullPointerException if any argument is null
	 * @throws UncheckedIOException if a file cannot be read
	 */
	public Assessment inspect(ObjectNode proposalFile, Path project, Path draft, String observedSources,
		ProfileEvidence profiles, long salt, Map<Path, ObjectNode> fixed)
	{
		requireThat(project, "project").isNotNull();
		return inspect(proposalFile, project, project, draft, observedSources, profiles, salt, fixed);
	}

	/**
	 * Assesses a newly authored draft for a proposal or test revision, reading the declared referenced files and the
	 * targets of prompt tests' workspace links in the directory that the contract author saw them in. A finished
	 * session's returned project leaves out the project's symbolic links, so a referenced file that is a link, or a
	 * link target that is or goes through one, is read there, as the author's {@code contract check} read it. A prompt
	 * test's workspace file, or a new prompt test's directory, that lands on a path that either directory holds is a
	 * problem.
	 * <p>
	 * Example checks do not see what the workspace links of a recorded prompt test reach in the user's project, even
	 * when Git does not track that test, and a workspace file may land there.
	 *
	 * @param proposalFile the proposal file, which this method changes
	 * @param project the session's returned project directory, which holds the draft directory
	 * @param authored the directory that held the project's files, with each symbolic link intact, when the contract
	 *   author ran
	 * @param draft the draft directory
	 * @param observedSources the prompt sources that the session observed loading
	 * @param profiles the profile inventory and capability ranking
	 * @param salt the salt that CAT drew for the proposal
	 * @param fixed completed tests that the draft directory need not hold, by their directory
	 * @return the mechanically checked draft and any problems
	 * @throws NullPointerException if any argument is null
	 * @throws UncheckedIOException if a file cannot be read
	 */
	public Assessment inspect(ObjectNode proposalFile, Path project, Path authored, Path draft,
		String observedSources, ProfileEvidence profiles, long salt, Map<Path, ObjectNode> fixed)
	{
		return inspect(proposalFile, project, authored, draft, observedSources, profiles, salt, fixed, Map.of());
	}

	/**
	 * Assesses a newly authored draft for a test revision or a lint repair round, whose prompt tests keep the test
	 * cases that a new set replaced. A prompt test's workspace file, or a new prompt test's directory, that lands on a
	 * path that {@code project} or {@code authored} holds is a problem.
	 *
	 * @param proposalFile    the proposal file, which this method changes
	 * @param project         the session's returned project directory, which holds the draft directory
	 * @param authored        the directory that held the project's files, with each symbolic link intact, when the
	 *                        contract author ran
	 * @param draft           the draft directory
	 * @param observedSources the prompt sources that the session observed loading
	 * @param profiles        the profile inventory and capability ranking
	 * @param salt            the salt that CAT drew for the proposal
	 * @param fixed           completed tests that the draft directory need not hold, by their directory
	 * @param earlier         the test cases that a new set replaced, by prompt test identifier, which count as
	 *                        committed even though no recorded scenario holds them
	 * @return the mechanically checked draft and any problems
	 * @throws NullPointerException if any argument is null
	 * @throws UncheckedIOException if a file cannot be read
	 */
	public Assessment inspect(ObjectNode proposalFile, Path project, Path authored, Path draft,
		String observedSources, ProfileEvidence profiles, long salt, Map<Path, ObjectNode> fixed,
		Map<String, List<TestCase>> earlier)
	{
		requireThat(project, "project").isNotNull();
		requireThat(authored, "authored").isNotNull();
		requireThat(fixed, "fixed").isNotNull();
		requireThat(earlier, "earlier").isNotNull();
		return assess(proposalFile, project, authored, draft, observedSources, profiles, salt, true, fixed, earlier);
	}

	/**
	 * Validates a stored proposal file and its stored draft directory again.
	 *
	 * @param proposalFile    the proposal file, which this method changes
	 * @param project         the user's project, which holds every target of a prompt test's link that the draft
	 *                        directory does not, and which problems name files relative to
	 * @param draft           the stored draft directory
	 * @param observedSources the prompt sources that the harness reported loading in the contract author session
	 * @param profiles        the profile inventory, its shipped capability ranking and the bindings that CAT read
	 *                        when the contract author ran
	 * @param salt            the salt that CAT drew for the proposal
	 * @return the proposal, without derived sources and without its prompt tests' changes
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws InvalidProposalException if the proposal breaks a rule that
	 *                                  {@link #check(ObjectNode, Path, Path, String, ProfileEvidence, long)} lists,
	 *                                  apart from checks for authoring a proposal
	 * @throws UncheckedIOException     if a file cannot be read
	 */
	public DerivedProposal restore(ObjectNode proposalFile, Path project, Path draft, String observedSources,
		ProfileEvidence profiles, long salt) throws InvalidProposalException
	{
		requireThat(project, "project").isNotNull();
		requireThat(draft, "draft").isNotNull();
		return restore(proposalFile, project, draft, observedSources, profiles, salt, Map.of());
	}

	/**
	 * Validates a stored proposal file and its stored draft directory again, when a new set of test cases replaced
	 * earlier ones, which the draft directory's values file still holds.
	 *
	 * @param proposalFile    the proposal file, which this method changes
	 * @param project         the user's project, which holds every target of a prompt test's link that the draft
	 *                        directory does not, and which problems name files relative to
	 * @param draft           the stored draft directory
	 * @param observedSources the prompt sources that the harness reported loading in the contract author session
	 * @param profiles        the profile inventory, its shipped capability ranking and the bindings that CAT read
	 *                        when the contract author ran
	 * @param salt            the salt that CAT drew for the proposal
	 * @param earlier         the test cases that a new set replaced, by prompt test identifier, which count as
	 *                        committed even though no recorded scenario holds them
	 * @return the proposal, without derived sources and without its prompt tests' changes
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws InvalidProposalException if the proposal breaks a rule that
	 *                                  {@link #check(ObjectNode, Path, Path, String, ProfileEvidence, long)} lists,
	 *                                  apart from checks for authoring a proposal
	 * @throws UncheckedIOException     if a file cannot be read
	 */
	public DerivedProposal restore(ObjectNode proposalFile, Path project, Path draft, String observedSources,
		ProfileEvidence profiles, long salt, Map<String, List<TestCase>> earlier) throws InvalidProposalException
	{
		requireThat(project, "project").isNotNull();
		requireThat(draft, "draft").isNotNull();
		requireThat(earlier, "earlier").isNotNull();
		return assess(proposalFile, project, project, draft, observedSources, profiles, salt, false, Map.of(),
			earlier).requireValid();
	}

	/**
	 * Assesses a stored draft directory again, in which a new set of test cases replaced earlier ones, without the
	 * checks for authoring a proposal, so that the draft directory need not hold the assertion examples that CAT keeps
	 * in the stored one.
	 *
	 * @param proposalFile    the proposal file, which this method changes
	 * @param project         the directory that problems name files relative to
	 * @param authored        the directory in which the declared referenced files and the targets of workspace links
	 *                        are read
	 * @param draft           the draft directory
	 * @param observedSources the prompt sources that the harness reported loading in the contract author session
	 * @param profiles        the profile inventory, its shipped capability ranking and the bindings that CAT read
	 *                        when the contract author ran
	 * @param salt            the salt that CAT drew for the proposal
	 * @param fixed           the completed form of each prompt test whose files the draft directory need not hold, by
	 *                        its directory
	 * @param earlier         the test cases that a new set replaced, by prompt test identifier, which count as
	 *                        committed even though no recorded scenario holds them
	 * @return the assessment
	 * @throws NullPointerException if any of the arguments are null
	 * @throws UncheckedIOException if a file cannot be read
	 */
	public Assessment inspectStored(ObjectNode proposalFile, Path project, Path authored, Path draft,
		String observedSources, ProfileEvidence profiles, long salt, Map<Path, ObjectNode> fixed,
		Map<String, List<TestCase>> earlier)
	{
		requireThat(project, "project").isNotNull();
		requireThat(authored, "authored").isNotNull();
		requireThat(fixed, "fixed").isNotNull();
		requireThat(earlier, "earlier").isNotNull();
		return assess(proposalFile, project, authored, draft, observedSources, profiles, salt, false, fixed, earlier);
	}

	/**
	 * Validates a proposal file and its draft directory. A draft directory that exceeds a limit that
	 * {@link WorkspaceReadBudget} sets is not read: the assessment then holds only that problem.
	 *
	 * @param proposalFile     the proposal file, which this method changes
	 * @param project          the directory that problems name files relative to
	 * @param authored         the directory in which the declared referenced files and the targets of workspace links
	 *                         are read
	 * @param draft            the draft directory
	 * @param observedSources  the prompt sources that the harness reported loading in the contract author session
	 * @param profiles         the profile inventory, its shipped capability ranking and the bindings
	 * @param salt             the salt that CAT drew for the proposal
	 * @param authoring        whether to apply the checks for authoring a proposal
	 * @param fixed            the completed form of each prompt test whose files the draft directory need not hold,
	 *                         by its directory
	 * @param earlier          the test cases that a new set replaced, by prompt test identifier, which count as
	 *                         committed
	 * @return the assessment
	 */
	private Assessment assess(ObjectNode proposalFile, Path project, Path authored, Path draft,
		String observedSources, ProfileEvidence profiles, long salt, boolean authoring, Map<Path, ObjectNode> fixed,
		Map<String, List<TestCase>> earlier)
	{
		requireThat(proposalFile, "proposalFile").isNotNull();
		requireThat(draft, "draft").isNotNull();
		requireThat(observedSources, "observedSources").isNotNull();
		requireThat(profiles, "profiles").isNotNull();
		try
		{
			DraftDirectory.requireCheckable(draft);
		}
		catch (InvalidProposalException e)
		{
			return new Assessment(Optional.empty(), e.problems(), List.of());
		}
		Set<String> fixedDirectories = new HashSet<>();
		for (Path directory : fixed.keySet())
			fixedDirectories.add(PortablePaths.text(directory));
		for (JsonNode item : proposalFile.path("tests"))
		{
			if (item instanceof ObjectNode test &&
				(!authoring || fixedDirectories.contains(test.path("directory").asString())))
			{
				ProposalSchema.normalizeRecordedTest(test);
				listNoConditions(test);
			}
		}
		List<String> problems = new ArrayList<>(ProposalSchema.renameEarlierNames(proposalFile));
		String derivation = json.writerWithDefaultPrettyPrinter().writeValueAsString(proposalFile);

		Set<Path> refusedPaths = Set.of();
		if (authoring)
			refusedPaths = editablePaths;
		Findings findings = new Findings(problems, refusedPaths);
		JsonNode scopeNode = proposalFile.remove(Findings.SCOPE_CONDITIONS);
		JsonNode conflictsNode = proposalFile.remove(Findings.CONFLICTS);
		List<Conflict> conflicts = findings.conflicts(conflictsNode);
		JsonNode blockedNode = proposalFile.remove(Findings.BLOCKED_EDITS);
		List<BlockedEditFinding> blockedEdits = findings.blockedEdits(blockedNode, conflicts);
		List<ScopeCondition> scopeConditions = findings.scopeConditions(scopeNode);
		List<TrialProfile> restriction = findings.profileRestriction(
			proposalFile.remove(Findings.PROFILE_RESTRICTION));
		List<TrialProfile> described = findings.promptCertificationProfiles(
			proposalFile.remove(Findings.PROMPT_CERTIFICATION_PROFILES));
		Optional<CapabilityRanking> ranking = findings.capabilityRanking(proposalFile.remove(Findings.CAPABILITY_RANKING));
		if (proposalFile.remove(ProposalSchema.TRIAL_PROFILES) != null)
		{
			problems.add("$." + ProposalSchema.TRIAL_PROFILES +
				": CAT computes the trial profiles, so the contract author must leave them out");
		}
		if (proposalFile.remove(Findings.DERIVED_SOURCES) != null)
		{
			problems.add("$." + Findings.DERIVED_SOURCES +
				": CAT computes the derived sources, so the contract author must leave them out");
		}
		if (proposalFile.get("evaluator") instanceof ObjectNode evaluatorNode)
		{
			for (String field : EvaluatorTemplate.OWNED_FIELDS)
			{
				if (evaluatorNode.has(field))
				{
					problems.add("$.evaluator." + field +
						": CAT supplies this field, so the contract author must leave it out");
				}
			}
			evaluatorNode.remove(EvaluatorTemplate.OWNED_FIELDS);
			evaluator.complete(evaluatorNode);
		}

		List<String> violations = schema.proposalFileViolations(proposalFile);
		problems.addAll(violations);
		// The files of a prompt test whose item satisfies the schema are read even when another part of the proposal
		// file breaks it, so that every problem is reported at once
		DraftAssembly assembled = new DraftAssembly(project, authored, draft, authoring, fixed, earlier, problems);
		boolean complete = assembled.assemble(proposalFile, invalidTests(violations));
		problems.addAll(assembled.exampleLayoutProblems());
		// Read from the raw file so that a missing recorded prompt test is reported even when the schema rejects it
		problems.addAll(missingRecorded(proposalFile));
		if (!complete || !violations.isEmpty())
			return assembled.recoverAssessment(salt, true);

		Contract contract;
		try
		{
			contract = schema.parse(json.writeValueAsString(assembled.proposal()), (requirements, tests) ->
					trialProfiles(profiles, ranking, restriction, described, requirements, tests),
				salt, new SplittableRandom(salt),
				assembled.committed(), assembled.workspaceFiles());
		}
		catch (InvalidProposalException e)
		{
			for (String problem : e.problems())
				problems.add(assembled.locate(problem));
			return assembled.recoverAssessment(salt, false);
		}

		Set<String> refused = refusedExitStatusTests(contract.tests(), problems);
		problems.addAll(referencedFileProblems(contract, authored, authoring));
		CheckedExamples checked = new CheckedExamples(List.of(), List.of());
		if (authoring)
			checked = assembled.checkExamples(contract.tests(), refused, false);
		findings.checkRequirements(scopeNode, Findings.SCOPE_CONDITIONS, contract);
		findings.checkRequirements(conflictsNode, Findings.CONFLICTS, contract);
		findings.checkRequirements(blockedNode, Findings.BLOCKED_EDITS, contract);
		List<AssertionExampleCheck> exampleChecks = checked.examples().stream().
			map(AssertionChecks.PreparedExample::check).toList();
		DerivedProposal proposal = new DerivedProposal(contract, List.of(), scopeConditions, conflicts,
			blockedEdits, observedSources, derivation, draft, Map.of(), exampleChecks, Map.of(), Map.of(),
			authorConditions(proposalFile, assembled.proposal()));
		Optional<EvaluatorInputs> inputs = Optional.empty();
		if (!checked.tests().isEmpty())
		{
			Map<String, Requirement> requirements = new HashMap<>();
			for (Requirement requirement : contract.requirements())
				requirements.put(requirement.id(), requirement);
			inputs = Optional.of(new EvaluatorInputs(contract.evaluator(), requirements, checked.tests()));
		}
		return new Assessment(Optional.of(proposal), problems, checked.examples(), inputs);
	}

	/**
	 * Gives each assertion of a recorded prompt test item that has no {@code measurable_conditions} list an empty one.
	 * Campaigns stored in the earlier proposal file form, whose assertions have no such list, are still loaded, and
	 * their items must satisfy the proposal file's schema.
	 *
	 * @param test the recorded item, which this method changes
	 */
	private static void listNoConditions(ObjectNode test)
	{
		for (JsonNode assertion : test.path("assertions"))
		{
			if (assertion instanceof ObjectNode item && !item.has("measurable_conditions"))
				item.putArray("measurable_conditions");
		}
	}

	/**
	 * Returns the measurable conditions that a proposal file lists for its assertions.
	 *
	 * @param proposalFile a proposal file that satisfies its schema
	 * @param completed    the proposal assembled from the file, whose prompt tests are in the file's order and hold
	 *                     their identifiers
	 * @return the conditions, in the file's order
	 */
	private static List<DerivedProposal.AuthorCondition> authorConditions(ObjectNode proposalFile, ObjectNode completed)
	{
		List<DerivedProposal.AuthorCondition> conditions = new ArrayList<>();
		JsonNode items = proposalFile.get("tests");
		for (int i = 0; i < items.size(); ++i)
		{
			String testId = completed.get("tests").get(i).get("id").asString();
			for (JsonNode assertion : items.get(i).get("assertions"))
			{
				for (JsonNode listed : assertion.get("measurable_conditions"))
				{
					conditions.add(new DerivedProposal.AuthorCondition(testId, assertion.get("id").asString(),
						new MeasurableCondition(listed.get("degree_word").asString(), listed.get("condition").asString())));
				}
			}
		}
		return conditions;
	}

	/**
	 * Computes one profile set per evaluation harness, using only its inventory, bindings and model-family order.
	 *
	 * @param profiles the owner and harness profile evidence
	 * @param ranking a proposal-supplied capability ranking, if any
	 * @param restriction the profile patterns that restrict trials
	 * @param described the profile patterns for the described scope
	 * @param requirements the requirements covered by the tests
	 * @param tests the prompt tests of the proposal
	 * @return the trial profiles
	 */
	private static TrialProfiles trialProfiles(ProfileEvidence profiles, Optional<CapabilityRanking> ranking,
		List<TrialProfile> restriction, List<TrialProfile> described, List<Requirement> requirements,
		List<PromptTest> tests)
	{
		if (profiles.byHarness().isEmpty())
		{
			return TrialProfiles.compute(profiles.inventory(), ranking.orElse(profiles.ranking()),
				profiles.bindingsOf(requirements), restriction, described, requirements, tests);
		}
		for (TrialProfile pattern : Stream.concat(restriction.stream(), described.stream()).toList())
		{
			if (profiles.byHarness().values().stream().noneMatch(local -> supports(local, pattern)))
				throw new IllegalArgumentException("The profile " + pattern.label() + " matches no selected harness");
		}
		Map<Harness, TrialProfiles> assigned = new EnumMap<>(Harness.class);
		for (Map.Entry<Harness, ProfileEvidence> entry : new EnumMap<>(profiles.byHarness()).entrySet())
		{
			Harness harness = entry.getKey();
			ProfileEvidence local = entry.getValue();
			List<TrialProfile> selected = restriction.stream().filter(pattern -> supports(local, pattern)).toList();
			List<TrialProfile> scoped = described.stream().filter(pattern -> supports(local, pattern)).toList();
			if ((!restriction.isEmpty() && selected.isEmpty()) || (!described.isEmpty() && scoped.isEmpty()))
				throw new IllegalArgumentException("The profile selection leaves " + harness.productName() +
					" without an eligible profile");
			try
			{
				assigned.put(harness, TrialProfiles.compute(local.inventory(), localRanking(local, ranking),
					local.bindingsOf(requirements), selected, scoped, requirements, tests));
			}
			catch (IllegalArgumentException e)
			{
				throw new IllegalArgumentException(harness.productName() + ": " + e.getMessage(), e);
			}
		}
		return TrialProfiles.forHarnesses(assigned);
	}

	/**
	 * Returns whether the harness offers a profile matched by the pattern.
	 *
	 * @param profiles the harness profile evidence
	 * @param pattern the requested profile pattern
	 * @return whether the inventory contains a match
	 */
	private static boolean supports(ProfileEvidence profiles, TrialProfile pattern)
	{
		return profiles.inventory().profiles().stream().anyMatch(profile -> profile.matches(pattern));
	}

	/**
	 * Applies a supplied model-family order to the harness whose inventory offers those families.
	 *
	 * @param profiles the harness profile evidence
	 * @param ranking a proposal-supplied ranking, if any
	 * @return the harness's capability ranking
	 */
	private static CapabilityRanking localRanking(ProfileEvidence profiles, Optional<CapabilityRanking> ranking)
	{
		if (ranking.isEmpty())
			return profiles.ranking();
		Set<String> inventory = new HashSet<>();
		for (TrialProfile profile : profiles.inventory().profiles())
			inventory.add(CapabilityRanking.family(profile.model()));
		List<String> families = ranking.get().families().stream().filter(inventory::contains).toList();
		if (families.isEmpty())
			return profiles.ranking();
		return new CapabilityRanking(families, ranking.get().source());
	}

	/**
	 * Returns the prompt tests of a proposal file whose items break its schema.
	 *
	 * @param violations the proposal file's schema violations
	 * @return the index of each item of {@code tests} that a violation concerns
	 */
	private static Set<Integer> invalidTests(List<String> violations)
	{
		Set<Integer> invalid = new HashSet<>();
		for (String violation : violations)
		{
			Matcher matcher = TEST_PROBLEM.matcher(violation);
			if (matcher.matches())
				invalid.add(Integer.parseInt(matcher.group(1)));
		}
		return invalid;
	}

	/**
	 * Returns a problem for each recorded prompt test that no prompt test of a proposal file names.
	 *
	 * @param proposalFile the proposal file, which may violate its schema
	 * @return the problems, in the order of the recorded prompt tests
	 */
	private List<String> missingRecorded(ObjectNode proposalFile)
	{
		Set<Path> named = new HashSet<>();
		JsonNode tests = proposalFile.get("tests");
		if (tests != null && tests.isArray())
		{
			for (JsonNode test : tests)
			{
				JsonNode directory = test.get("directory");
				if (directory != null && directory.isString())
					named.add(Path.of(directory.asString()).normalize());
			}
		}
		List<String> problems = new ArrayList<>();
		for (RecordedTest test : recorded.values())
		{
			if (!named.contains(test.directory()))
			{
				problems.add("$.tests: no item names the recorded prompt test `" +
					PortablePaths.text(test.directory()) + "`, recorded at `" + test.citation() + "`. Every recorded " +
					"prompt test of the target stays in the proposal; add an item with its directory.");
			}
		}
		return problems;
	}

	/**
	 * Returns a problem for each referenced file that trials cannot receive as a file that no candidate changes: one
	 * that is not a regular file of the project, that lies in Git metadata or CAT's session directories, that is the
	 * target prompt file, or that a symbolic link directory leads to, which could lead out of the project. The file
	 * itself may be a symbolic link. A proposal that is being authored also may not declare a file that the campaign
	 * can edit.
	 *
	 * @param contract the proposed contract
	 * @param project the directory that the referenced files are relative to
	 * @param authoring whether the proposal is being authored
	 * @return the problems, empty if every referenced file qualifies
	 */
	private List<String> referencedFileProblems(Contract contract, Path project, boolean authoring)
	{
		List<String> problems = new ArrayList<>();
		List<Path> files = contract.referencedFiles();
		for (int i = 0; i < files.size(); ++i)
		{
			Path file = files.get(i);
			String at = "$." + ProposalSchema.REFERENCED_FILES + "[" + i + "]: `" + PortablePaths.text(file) + "` ";
			Path absolute = project.resolve(file);
			if (InventoryScanner.isOmitted(file))
			{
				problems.add(at + "lies in Git metadata or CAT's session files, which no trial receives");
				continue;
			}
			if (hasLinkedDirectory(project, file))
			{
				problems.add(at + "lies below a symbolic link to a directory. Give the path of a file that a " +
					"regular directory of the project holds; the file itself may be a symbolic link");
				continue;
			}
			if (!Files.isRegularFile(absolute))
			{
				problems.add(at + "is not a file of the project, or is a symbolic link to something other than an " +
					"existing file. Give each referenced file as a path relative to the project root");
				continue;
			}
			if (isTarget(project, absolute))
			{
				problems.add(at + "is the target prompt file, which the campaign optimizes. Leave it out of " +
					ProposalSchema.REFERENCED_FILES);
			}
			else if (authoring && editablePaths.contains(file.normalize()))
			{
				problems.add(at + "is a file that the campaign can edit, so it is not a file that no candidate " +
					"changes. Leave it out of " + ProposalSchema.REFERENCED_FILES);
			}
		}
		return problems;
	}

	/**
	 * Indicates whether a directory that holds a file, below the project, is a symbolic link.
	 *
	 * @param project the project directory
	 * @param file the file, relative to the project
	 * @return {@code true} if a proper ancestor of {@code file} below the project is a symbolic link
	 */
	private static boolean hasLinkedDirectory(Path project, Path file)
	{
		for (Path directory = file.getParent(); directory != null; directory = directory.getParent())
		{
			if (Files.isSymbolicLink(project.resolve(directory)))
				return true;
		}
		return false;
	}

	/**
	 * Indicates whether a file is the target prompt file, whether it names the target or a symbolic link that
	 * resolves to it.
	 *
	 * @param project the project directory
	 * @param file the existing file
	 * @return {@code true} if {@code file} and the target are the same file
	 */
	private boolean isTarget(Path project, Path file)
	{
		try
		{
			return Files.isSameFile(file, project.resolve(target));
		}
		catch (IOException _)
		{
			// The target cannot be compared, so it is not known to be the file
			return false;
		}
	}

	/**
	 * Returns a problem for each assertion whose built-in tool needs exit statuses when the harness does not report
	 * them.
	 *
	 * @param tests the proposed prompt tests
	 * @param problems receives a problem for each unsupported assertion
	 * @return the identifiers of tests whose tools need unreported exit statuses
	 */
	private Set<String> refusedExitStatusTests(List<PromptTest> tests, List<String> problems)
	{
		Set<String> refused = new HashSet<>();
		if (reportsExitStatus)
			return refused;
		for (PromptTest test : tests)
		{
			for (MappedAssertion mapped : test.assertions())
			{
				Assertion assertion = mapped.assertion();
				if (assertion.builtInTool().map(BuiltInTool::needsExitStatus).orElse(false))
				{
					refused.add(test.id());
					problems.add("test '" + test.id() + "', assertion '" + assertion.id() + "': this harness does " +
						"not report the exit status of commands, so `tool: " + assertion.tool() + "` cannot be " +
						"decided. Use another built-in tool or let the evaluator decide the assertion.");
				}
			}
		}
		return refused;
	}

	/**
	 * Returns the assertions that a text names. A text names an assertion when it holds the assertion's identifier as
	 * a whole word, or in backticks for an identifier of one word, which prose may also use as a plain word.
	 *
	 * @param text the text
	 * @param ids  the identifiers of the assertions
	 * @return the identifiers that the text names, in order
	 */
	private static Set<String> namedAssertions(String text, Set<String> ids)
	{
		Set<String> named = new TreeSet<>();
		for (String id : ids)
		{
			String pattern;
			if (id.contains("_"))
				pattern = "(?<![A-Za-z0-9_])" + Pattern.quote(id) + "(?![A-Za-z0-9_])";
			else
				pattern = "`" + Pattern.quote(id) + "`";
			if (Pattern.compile(pattern).matcher(text).find())
				named.add(id);
		}
		return named;
	}

	/**
	 * Reads the test cases of a completed prompt test's JSON.
	 *
	 * @param testCases the JSON array of test cases, each with its values, expected outcome and boundary class
	 * @return the test cases, in order
	 */
	static List<TestCase> testCases(JsonNode testCases)
	{
		List<TestCase> list = new ArrayList<>();
		for (JsonNode testCase : testCases)
		{
			list.add(new TestCase(TestValueJson.read(testCase.get("values")),
				testCase.get(TestCase.EXPECTED_OUTCOME).asString(),
				testCase.path(ValuesFile.BOUNDARY_CLASS).asString("")));
		}
		return list;
	}

	/**
	 * Writes into each prompt test's {@value ValuesFile#NAME} in a draft directory the seed and the version that
	 * validation gave each generator call that stated neither, so that reading the draft again gives the same test
	 * cases. A values file whose calls all state their seed is left unchanged.
	 *
	 * @param contract the contract that {@link #check(ObjectNode, Path, Path, String, ProfileEvidence, long)} returned
	 *                 for the draft
	 * @param draft    the draft directory
	 * @throws NullPointerException if any of the arguments are null
	 * @throws IOException          if a values file cannot be read or written
	 */
	public void writeSeeds(Contract contract, Path draft) throws IOException
	{
		requireThat(contract, "contract").isNotNull();
		requireThat(draft, "draft").isNotNull();
		for (PromptTest test : contract.tests())
		{
			if (test.draft().isEmpty())
				continue;
			Path valuesFile = draft.resolve(test.draft().get().directory()).resolve(ValuesFile.NAME);
			if (!hasUnseededCall(valuesFile))
				continue;
			StringWriter text = new StringWriter();
			ValuesFile.write(json, test.allTestCases(), text);
			Files.writeString(valuesFile, text.toString(), UTF_8);
		}
	}

	/**
	 * Indicates whether a values file in a draft directory has a generator call that states no seed.
	 *
	 * @param valuesFile the values file
	 * @return {@code true} if a call states no seed
	 * @throws IOException if the file cannot be read
	 */
	private boolean hasUnseededCall(Path valuesFile) throws IOException
	{
		List<DraftTestCase> testCases;
		try
		{
			testCases = readDraftValues(valuesFile, valuesFile.toString());
		}
		catch (WorkspaceLimitException e)
		{
			throw new IOException(e.getMessage(), e);
		}
		catch (ScenarioFormatException e)
		{
			// Validation read the same file before
			throw new AssertionError(e);
		}
		for (DraftTestCase testCase : testCases)
		{
			for (JsonNode value : testCase.testCase().get("values"))
			{
				JsonNode call = value.get("call");
				if (call != null && !call.has("seed"))
					return true;
			}
		}
		return false;
	}

	/**
	 * Reads the test cases of a values file in a draft directory, refusing a file above the byte limit of a
	 * {@link WorkspaceReadBudget}.
	 *
	 * @param valuesFile the values file
	 * @param location   the file, as a problem names it
	 * @return the test cases
	 * @throws IOException             if the file cannot be read
	 * @throws ScenarioFormatException if the file does not follow the format
	 * @throws WorkspaceLimitException if the file holds more bytes than the limit
	 */
	private List<DraftTestCase> readDraftValues(Path valuesFile, String location)
		throws IOException, ScenarioFormatException, WorkspaceLimitException
	{
		String content = WorkspaceReadBudgetSecrets.getWorkspaceReadBudgetAccess().readTextWithinLimit(
			new WorkspaceReadBudget(), valuesFile, location);
		return ValuesFile.readDraft(json, new StringReader(content), location);
	}

	/**
	 * Returns how each prompt test of a contract relates to the prompt tests that a project records.
	 *
	 * @param contract the contract that {@link #check(ObjectNode, Path, Path, String, ProfileEvidence, long)} returned
	 * @param draft    the contract's draft directory
	 * @param project  the project whose recorded prompt tests the draft started from
	 * @return the change of each prompt test, by its identifier, in contract order
	 * @throws NullPointerException if any of the arguments are null
	 * @throws UncheckedIOException if a file cannot be read, or the workspace of a compared prompt test, in the project
	 *                              or in the draft, exceeds a limit on its size or shape
	 */
	public Map<String, DraftChange> changes(Contract contract, Path draft, Path project)
	{
		requireThat(contract, "contract").isNotNull();
		requireThat(draft, "draft").isNotNull();
		requireThat(project, "project").isNotNull();
		Map<String, DraftChange> changes = new LinkedHashMap<>();
		try
		{
			for (PromptTest test : contract.tests())
			{
				if (test.draft().isEmpty())
					continue;
				Path directory = test.draft().get().directory();
				RecordedTest recordedTest = recorded.get(directory);
				if (recordedTest == null)
				{
					changes.put(test.id(), new DraftChange(DraftChange.Kind.CREATED, "", false));
					continue;
				}
				List<FileDelta> deltas = deltas(recordedTest, draft, project);
				if (deltas.isEmpty())
				{
					changes.put(test.id(), new DraftChange(DraftChange.Kind.RECORDED, "", false));
					continue;
				}
				// The proposal lists the values file's test cases, so a difference of the file would repeat them
				Path valuesFile = directory.resolve(ValuesFile.NAME);
				List<FileDelta> shown = deltas.stream().filter(delta -> !delta.path().equals(valuesFile)).toList();
				changes.put(test.id(), new DraftChange(DraftChange.Kind.EDITED, UnifiedDiff.of(shown),
					shown.size() < deltas.size()));
			}
		}
		catch (IOException e)
		{
			throw new UncheckedIOException(e);
		}
		catch (WorkspaceLimitException e)
		{
			// The differences would omit the files that the links reach past the limit
			throw new UncheckedIOException(new IOException(e.getMessage(), e));
		}
		return changes;
	}

	/**
	 * Returns the differences between a recorded prompt test's files in the project and in a draft directory. A
	 * scenario in an earlier format is compared with the {@value PromptTestFiles#SCENARIO} that converts it.
	 *
	 * @param test    the recorded prompt test
	 * @param draft   the draft directory
	 * @param project the project
	 * @return the differences, by path
	 * @throws IOException             if a file cannot be read
	 * @throws WorkspaceLimitException if the prompt test's workspace exceeds a limit on its size or shape
	 */
	private static List<FileDelta> deltas(RecordedTest test, Path draft, Path project)
		throws IOException, WorkspaceLimitException
	{
		Path directory = test.directory();
		Set<Path> paths = new TreeSet<>();
		Map<Path, Path> before = new HashMap<>();
		if (test.citation().endsWith(MARKDOWN) && !test.citation().endsWith("/" + PromptTestFiles.SCENARIO) &&
			!test.citation().equals(PromptTestFiles.SCENARIO))
		{
			// A scenario in an earlier format becomes the scenario of a new directory
			Path scenario = directory.resolve(PromptTestFiles.SCENARIO);
			before.put(scenario, project.resolve(test.citation()));
			paths.add(scenario);
		}
		else
		{
			Set<Path> trees = new TreeSet<>();
			trees.add(directory);
			trees.addAll(linkedTargets(project, project, directory, new WorkspaceReadBudget()));
			trees.addAll(linkedTargets(project, draft, directory, new WorkspaceReadBudget()));
			for (Path tree : trees)
			{
				for (Path file : files(project, tree))
				{
					before.put(file, project.resolve(file));
					paths.add(file);
				}
			}
		}
		Set<Path> drafted = new TreeSet<>();
		drafted.add(directory);
		drafted.addAll(linkedTargets(project, draft, directory, new WorkspaceReadBudget()));
		for (Path tree : drafted)
			paths.addAll(files(draft, tree));

		// CAT owns the lint record, which seeding leaves out of the draft, so it is no change of the test
		Path lintFile = directory.resolve(LintRecordFile.NAME);
		List<FileDelta> deltas = new ArrayList<>();
		for (Path path : paths)
		{
			if (path.equals(lintFile))
				continue;
			FileContent old = content(before.get(path));
			FileContent current = content(draft.resolve(path));
			if (old == null && current == null)
				continue;
			if (old != null && old.equals(current))
				continue;
			deltas.add(new FileDelta(path, old, current, Set.of()));
		}
		return deltas;
	}

	/**
	 * Returns the files and directories of a test root that the links of a prompt test reach in a tree.
	 *
	 * @param project   the project
	 * @param tree      the directory that holds the prompt test at its path relative to the project: the project or a
	 *                  draft directory
	 * @param directory the prompt test's directory, relative to the project
	 * @param budget    the room that is left for reading workspaces
	 * @return the targets, relative to the project, or an empty set if a link is refused, which checking the prompt
	 *   test reports
	 * @throws IOException             if a file cannot be read
	 * @throws WorkspaceLimitException if the workspace exceeds a limit, so that not all targets are known
	 */
	private static Set<Path> linkedTargets(Path project, Path tree, Path directory, WorkspaceReadBudget budget)
		throws IOException, WorkspaceLimitException
	{
		try
		{
			return PromptTestFiles.linkedTargets(project, tree, directory, budget);
		}
		catch (WorkspaceLimitException e)
		{
			throw e;
		}
		catch (ScenarioFormatException _)
		{
			return Set.of();
		}
	}

	/**
	 * Returns the regular files and symbolic links at or below a path.
	 *
	 * @param root      the directory that {@code directory} is relative to
	 * @param directory the regular file or directory, relative to {@code root}
	 * @return each file, relative to {@code root}, or an empty list if nothing exists at the path
	 * @throws IOException if the directory cannot be read
	 */
	private static List<Path> files(Path root, Path directory) throws IOException
	{
		Path absolute = root.resolve(directory);
		if (Files.isRegularFile(absolute, LinkOption.NOFOLLOW_LINKS))
			return List.of(directory);
		if (!Files.isDirectory(absolute, LinkOption.NOFOLLOW_LINKS))
			return List.of();
		try (Stream<Path> walk = Files.walk(absolute))
		{
			return walk.filter(file -> Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) ||
				Files.isSymbolicLink(file)).map(root::relativize).toList();
		}
	}

	/**
	 * Reads a regular file or a symbolic link.
	 *
	 * @param file the file, or {@code null}
	 * @return the content of a regular file, the text {@code symbolic link to } followed by the target of a link, or
	 *   {@code null} if {@code file} is null or neither
	 * @throws IOException if the file cannot be read
	 */
	private static FileContent content(Path file) throws IOException
	{
		if (file == null)
			return null;
		if (Files.isSymbolicLink(file))
		{
			String target = PortablePaths.text(Files.readSymbolicLink(file));
			return new FileContent(("symbolic link to " + target).getBytes(UTF_8));
		}
		if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS))
			return null;
		return new FileContent(Files.readAllBytes(file));
	}

	/**
	 * The prompt tests of one proposal file read from a draft directory.
	 */
	private final class DraftAssembly
	{
		private final Path project;
		/**
		 * The directory that held the project's files, with each symbolic link intact, when the draft was written.
		 * Delivery writes the recorded files that it holds, a prompt test's workspace links resolve in it, and neither a
		 * workspace file nor a new prompt test's directory may land on a path that it holds.
		 */
		private final Path authored;
		private final Path draft;
		/**
		 * Whether to check the draft against the requirements for authoring a proposal.
		 */
		private final boolean authoring;
		/**
		 * The completed form of each prompt test whose files the draft directory need not hold, by its directory.
		 */
		private final Map<Path, ObjectNode> fixed;
		/**
		 * The test cases that a new set replaced, by prompt test identifier.
		 */
		private final Map<String, List<TestCase>> earlier;
		private final List<String> problems;
		/**
		 * The room that all reads of the check's prompt test workspaces share.
		 */
		private final WorkspaceReadBudget readBudget = new WorkspaceReadBudget();
		/**
		 * The room that the copies of workspace files into the contract share. They read again what the check has read,
		 * so they take their own room instead of counting each file twice.
		 */
		private final WorkspaceReadBudget copyBudget = new WorkspaceReadBudget();
		/**
		 * The files of each prompt test, by its index in the proposal file.
		 */
		private final Map<Integer, TestFiles> testFiles = new HashMap<>();
		private final Map<String, List<TestCase>> committed = new HashMap<>();
		private final Map<String, List<WorkspaceFile>> workspaceFiles = new HashMap<>();
		private final Map<String, ExampleInputs> exampleInputs = new HashMap<>();
		private final List<String> exampleLayoutProblems = new ArrayList<>();
		private ObjectNode proposal;

		/**
		 * Creates a reader.
		 *
		 * @param project   the directory that problems name files relative to
		 * @param authored  the directory that holds the recorded files that delivery writes and the targets of
		 *                  workspace links, which a session's copy of the project need not match
		 * @param draft     the draft directory
		 * @param authoring whether to apply the checks for authoring a proposal
		 * @param fixed     the completed form of each prompt test whose files the draft directory need not hold, by
		 *                  its directory
		 * @param earlier   the test cases that a new set replaced, by prompt test identifier, which count as
		 *                  committed
		 * @param problems  receives each problem
		 */
		DraftAssembly(Path project, Path authored, Path draft, boolean authoring, Map<Path, ObjectNode> fixed,
			Map<String, List<TestCase>> earlier, List<String> problems)
		{
			this.project = project;
			this.authored = authored;
			this.draft = draft;
			this.authoring = authoring;
			this.fixed = fixed;
			this.earlier = earlier;
			this.problems = problems;
		}

		/**
		 * Returns the proposal with each prompt test completed from its files.
		 *
		 * @return the proposal
		 */
		ObjectNode proposal()
		{
			return proposal;
		}

		/**
		 * Returns the example layout problems without mixing them with errors assembling the contract.
		 *
		 * @return the example layout problems
		 */
		List<String> exampleLayoutProblems()
		{
			return exampleLayoutProblems;
		}

		/**
		 * Returns the test cases that earlier campaigns committed to the recorded prompt tests.
		 *
		 * @return the test cases, by prompt test identifier
		 */
		Map<String, List<TestCase>> committed()
		{
			return committed;
		}

		/**
		 * Returns the text workspace files of each prompt test, each with its file in the draft directory as its source,
		 * which is also the file that delivery writes.
		 *
		 * @return the workspace files, by prompt test identifier
		 */
		Map<String, List<WorkspaceFile>> workspaceFiles()
		{
			return workspaceFiles;
		}

		/**
		 * Assesses the completed test items while keeping the draft refused.
		 *
		 * @param salt the salt used to seed any unstated generator calls
		 * @param reportRecoveryProblems whether full contract parsing did not run and test diagnostics are new
		 * @return the refusal, with inputs for any eligible test that can still be evaluated
		 */
		Assessment recoverAssessment(long salt, boolean reportRecoveryProblems)
		{
			if (!authoring || proposal == null || exampleInputs.isEmpty())
				return new Assessment(Optional.empty(), problems, List.of());
			List<String> recoveredProblems = new ArrayList<>();
			Optional<ProposalSchema.DraftFacts> facts = schema.draftFacts(proposal, new SplittableRandom(salt), committed,
				workspaceFiles, recoveredProblems);
			if (reportRecoveryProblems)
			{
				for (String problem : recoveredProblems)
					problems.add(locate(problem));
			}
			if (facts.isEmpty())
				return new Assessment(Optional.empty(), problems, List.of());
			ProposalSchema.DraftFacts available = facts.get();
			Set<String> refused = refusedExitStatusTests(available.tests(), problems);
			CheckedExamples checked = checkExamples(available.tests(), refused, true);
			Optional<EvaluatorInputs> evaluatorInputs = Optional.empty();
			if (!checked.tests().isEmpty())
				evaluatorInputs = Optional.of(new EvaluatorInputs(available.evaluator(), available.requirements(),
					checked.tests()));
			return new Assessment(Optional.empty(), problems, checked.examples(), evaluatorInputs);
		}

		/**
		 * Adds the project locations of recorded tests that the exclusions of {@code tests} can miss. For each recorded
		 * test, these include what its workspace links reach in the user's project: a test that Git does not track is
		 * missing from {@code authored}, but its links can reach a file that {@code authored} holds.
		 * <p>
		 * A refused test might have named a recorded test before its assembly failed, so when {@code partial} is
		 * {@code true}, each recorded test that no test of {@code tests} cites also adds its directory and what its
		 * workspace links reach in {@code authored}. A cited one does not, because the exclusions of {@code tests} hold
		 * those paths and reading its workspace in {@code authored} again would count it twice toward the budget.
		 *
		 * @param excluded receives the recorded test paths
		 * @param tests    the prompt tests that could be read
		 * @param partial  whether {@code tests} lack some project locations from the full draft
		 * @return why not all link targets in the user's project are known, because a recorded test's workspace there
		 *   exceeds a limit, or empty if all are known
		 * @throws IOException             if a recorded test cannot be read
		 * @throws WorkspaceLimitException if a recorded test's workspace in {@code authored} exceeds a limit
		 */
		private Optional<String> excludeRecordedTests(Set<Path> excluded, List<PromptTest> tests, boolean partial)
			throws IOException, WorkspaceLimitException
		{
			Set<Path> cited = new HashSet<>();
			for (PromptTest test : tests)
			{
				for (String citation : test.regressionScenarios())
					cited.add(Path.of(citation).normalize());
			}
			for (RecordedTest test : recorded.values())
			{
				Path citation = Path.of(test.citation()).normalize();
				if (PortablePaths.isRooted(citation))
					continue;
				FoundLinkTargets linkTargets = test.findLinkTargets();
				if (linkTargets.limitProblem().isPresent())
					return linkTargets.limitProblem();
				excluded.addAll(linkTargets.paths());

				boolean mightBeNamedByRefusedTest = partial && !cited.contains(citation);
				if (!mightBeNamedByRefusedTest)
					continue;
				Optional<Path> citedDirectory = test.citedDirectory();
				if (citedDirectory.isEmpty())
				{
					excluded.add(citation);
					continue;
				}
				excluded.add(citedDirectory.get());
				excluded.addAll(linkedTargets(authored, authored, citedDirectory.get(), readBudget));
			}
			return Optional.empty();
		}

		/**
		 * Renders each test's authored examples and runs its tools, using the values file's case order.
		 *
		 * @param tests the prompt tests that could be read
		 * @param refused the identifiers of tests that have refused tools
		 * @param partial whether the available tests lack some project locations from the full draft
		 * @return the mechanical results and their eligible tests, or none if a workspace exceeds a limit, which adds a
		 *   problem
		 * @throws UncheckedIOException if a source or temporary workspace cannot be read
		 */
		CheckedExamples checkExamples(List<PromptTest> tests, Set<String> refused, boolean partial)
		{
			try
			{
				List<AssertionChecks.PreparedExample> checked = new ArrayList<>();
				List<PromptTest> eligible = new ArrayList<>();
				Set<Path> excluded = new HashSet<>(PromptTestLocations.excludedForTests(tests, target, authored, readBudget));
				Optional<String> limitProblem = excludeRecordedTests(excluded, tests, partial);
				if (limitProblem.isPresent())
				{
					// Without all paths that staging leaves out, no example can be checked against them
					problems.add(limitProblem.get());
					return new CheckedExamples(List.of(), List.of());
				}
				excluded.add(project.relativize(draft));
				excluded.add(Path.of(".git"));
				for (PromptTest test : tests)
				{
					ExampleInputs input = exampleInputs.get(test.id());
					if (input == null)
						continue;
					List<TestCase> ordered = new ArrayList<>();
					for (DraftCase position : input.order())
					{
						List<TestCase> cases;
						if (position.committed())
							cases = test.committedTestCases();
						else
							cases = test.testCases();
						ordered.add(cases.get(position.index()));
					}
					int before = problems.size();
					List<AssertionChecks.PreparedExample> checks = ExampleChecks.check(json, test, input.files(), ordered,
						project, authored, excluded, problems);
					if (problems.size() == before && !refused.contains(test.id()))
					{
						checked.addAll(checks);
						eligible.add(test);
					}
				}
				return new CheckedExamples(checked, eligible);
			}
			catch (WorkspaceLimitException e)
			{
				// Without all paths that staging leaves out, no example can be checked against them
				problems.add(e.getMessage());
				return new CheckedExamples(List.of(), List.of());
			}
			catch (IOException e)
			{
				throw new UncheckedIOException(e);
			}
		}

		/**
		 * Completes each prompt test of a proposal file from its files.
		 *
		 * @param proposalFile a proposal file
		 * @param invalid      the indexes of the items of {@code tests} that break the proposal file's schema, which
		 *                     are left out
		 * @return whether the files describe a complete proposal, even if some examples are invalid
		 */
		boolean assemble(ObjectNode proposalFile, Set<Integer> invalid)
		{
			if (!(proposalFile.get("tests") instanceof ArrayNode items))
				return false;
			int problemsBefore = problems.size();
			proposal = proposalFile.deepCopy();
			ArrayNode tests = proposal.putArray("tests");
			Set<String> ids = new HashSet<>();
			for (int i = 0; i < items.size(); ++i)
			{
				if (invalid.contains(i))
					tests.addNull();
				else
					tests.add(test((ObjectNode) items.get(i), i, ids));
			}
			return problems.size() == problemsBefore;
		}

		/**
		 * Completes one prompt test of a proposal file from its files.
		 *
		 * @param item  the proposal file's item
		 * @param index the item's index
		 * @param ids   the identifiers of the prompt tests before it; receives this one's
		 * @return the completed prompt test, or {@code null} if a problem was added
		 */
		private ObjectNode test(ObjectNode item, int index, Set<String> ids)
		{
			String location = "$.tests[" + index + "]";
			String text = item.get("directory").asString();
			String at = location + ".directory";
			Path directory = directory(text, at);
			if (directory == null)
				return null;
			ObjectNode fixedTest = fixed.get(directory);
			if (fixedTest != null)
			{
				if (!ids.add(fixedTest.get("id").asString()))
				{
					problems.add(at + ": another prompt test has the identifier `" + fixedTest.get("id").asString() +
						"`");
					return null;
				}
				return fixedTest(fixedTest);
			}
			RecordedTest recordedTest = recorded.get(directory);
			String id;
			if (recordedTest != null)
				id = DraftDirectory.snakeCase(directory.getFileName().toString());
			else
			{
				id = directory.getFileName().toString();
				if (!newDirectory(directory, id, at))
					return null;
			}
			if (!ids.add(id))
			{
				problems.add(at + ": another prompt test has the identifier `" + id + "`, which is the last name of " +
					"its directory in lowercase words joined by underscores");
				return null;
			}

			Path testDirectory = draft.resolve(directory);
			Path scenarioFile = testDirectory.resolve(PromptTestFiles.SCENARIO);
			if (!Files.isRegularFile(scenarioFile, LinkOption.NOFOLLOW_LINKS))
			{
				problems.add(display(scenarioFile) + ": the file is missing. Each prompt test's directory in the " +
					"draft directory holds its " + PromptTestFiles.SCENARIO + ".");
				problems.add(uncheckedExamples(id, PromptTestFiles.SCENARIO));
				return null;
			}
			Path lintFile = testDirectory.resolve(LintRecordFile.NAME);
			if (Files.exists(lintFile, LinkOption.NOFOLLOW_LINKS))
			{
				problems.add(display(lintFile) + ": CAT writes this file when it delivers a prompt test that passed " +
					"lint, and the contract author does not write it. Delete it from the draft directory.");
				return null;
			}
			PromptTestFiles files;
			String content;
			try
			{
				Path root = draft.resolve(PromptTestLocations.rootOf(directory).orElseThrow());
				if (authoring)
					files = PromptTestFiles.readScenario(project, authored, draft, root, testDirectory, readBudget);
				else
					files = PromptTestFiles.readRecordedScenario(project, authored, draft, root, testDirectory, readBudget);
				content = Files.readString(scenarioFile, UTF_8);
			}
			catch (ScenarioFormatException e)
			{
				problems.add(e.getMessage());
				problems.add(uncheckedExamples(id, PromptTestFiles.SCENARIO));
				return null;
			}
			catch (CharacterCodingException _)
			{
				problems.add(display(scenarioFile) + ": the file is not UTF-8 text");
				problems.add(uncheckedExamples(id, PromptTestFiles.SCENARIO));
				return null;
			}
			catch (IOException e)
			{
				throw new UncheckedIOException(e);
			}
			Scenario scenario = files.scenario();
			boolean behaviorMissing = scenario.expectedBehavior().isEmpty();
			if (behaviorMissing)
			{
				problems.add(display(scenarioFile) + ": the scenario has no ## Expected Behavior section. Add one " +
					"between ## Scenario and ## Assertions with a description of what a compliant reply does and, if the " +
					"default time limit does not fit, its time_limit_seconds.");
			}

			List<TestCase> committedTestCases = new ArrayList<>();
			if (recordedTest != null)
				committedTestCases.addAll(recordedTest.committed());
			for (TestCase replaced : earlier.getOrDefault(id, List.of()))
			{
				if (!committedTestCases.contains(replaced))
					committedTestCases.add(replaced);
			}
			TestFiles filesOfTest = new TestFiles(display(testDirectory), display(scenarioFile),
				display(testDirectory.resolve(ValuesFile.NAME)), new ArrayList<>(), new ArrayList<>());
			List<DraftCase> order = new ArrayList<>();
			Set<String> readClasses = new HashSet<>();
			ArrayNode testCases = testCases(testDirectory, committedTestCases, filesOfTest, order, readClasses);
			boolean bareOutcomes = authoring && testCases != null && hasOnlyBareOutcomes(testCases, committedTestCases);
			boolean requireEvaluatorReasons = authoring && recordedTest == null;
			ArrayNode assertions = assertions(item, location, id, scenario, filesOfTest, requireEvaluatorReasons,
				bareOutcomes);
			List<String> exampleProblems = List.of();
			if (authoring)
			{
				// The examples that the scenario's assertions and the values file's boundary classes require do not depend
				// on the rest of the test, so a test that fails elsewhere still reports them
				Optional<Set<String>> boundaryClasses = Optional.empty();
				if (testCases != null)
				{
					Set<String> classes = new HashSet<>();
					for (JsonNode testCase : testCases)
						classes.add(testCase.get(ValuesFile.BOUNDARY_CLASS).asString());
					boundaryClasses = Optional.of(classes);
				}
				else if (!readClasses.isEmpty())
					boundaryClasses = Optional.of(readClasses);
				exampleProblems = ExampleChecks.layoutProblems(id, files, boundaryClasses);
				exampleLayoutProblems.addAll(exampleProblems);
				if (boundaryClasses.isEmpty())
					exampleLayoutProblems.add(uncheckedExamples(id, ValuesFile.NAME));
			}
			if (testCases == null || assertions == null || behaviorMissing)
				return null;
			Optional<List<WorkspaceFile>> readWorkspaceFiles = contractWorkspaceFiles(files);
			if (readWorkspaceFiles.isEmpty())
				return null;
			List<WorkspaceFile> testWorkspaceFiles = readWorkspaceFiles.get();

			ObjectNode test = json.createObjectNode();
			test.put("id", id);
			test.set("risk_rank", item.get("risk_rank"));
			test.set("requirement_ids", item.get("requirement_ids"));
			test.set("absent_triggers", item.get("absent_triggers"));
			test.set("applicability", item.get("applicability"));
			ArrayNode turns = test.putArray("turns");
			scenario.turns().forEach(turns::add);
			ExpectedBehavior expected = scenario.expectedBehavior().get();
			test.put("time_limit_seconds", expected.timeLimit().toSeconds());
			test.put("expected_behavior", expected.description());
			scenario.stubDirectory().ifPresent(stubDirectory -> test.put(ProposalSchema.STUB_DIRECTORY, stubDirectory));
			test.set("uncovered_interactions", item.get("uncovered_interactions"));
			ArrayNode citations = test.putArray("regression_scenarios");
			if (recordedTest != null)
				citations.add(recordedTest.citation());
			PromptTest.Draft storedDraft;
			try
			{
				storedDraft = draftWithExamples(directory, content, files);
			}
			catch (IllegalArgumentException e)
			{
				problems.add(filesOfTest.directory() + ": " + e.getMessage());
				return null;
			}
			ProposalSchema.writeDraft(storedDraft, test.putObject("draft"));
			if (authoring && exampleProblems.isEmpty())
				exampleInputs.put(id, new ExampleInputs(files, order));
			ArrayNode variables = test.putArray("variables");
			for (VariableDeclaration variable : scenario.variables())
			{
				ObjectNode variableNode = variables.addObject();
				variableNode.put("name", variable.name());
				variableNode.put("description", variable.description());
			}
			test.putArray("workspace_files");
			test.set("test_cases", testCases);
			test.set("assertions", assertions);

			if (!committedTestCases.isEmpty())
				committed.put(id, committedTestCases);
			if (!testWorkspaceFiles.isEmpty())
				workspaceFiles.put(id, testWorkspaceFiles);
			testFiles.put(index, filesOfTest);
			return test;
		}

		/**
		 * Captures the test's draft and the raw bytes of its assertion examples.
		 *
		 * @param directory the test's directory relative to the draft
		 * @param scenario the scenario text
		 * @param files the source files of the test
		 * @return the immutable copy used in the confirmed contract
		 * @throws UncheckedIOException if an example cannot be read
		 */
		private static PromptTest.Draft draftWithExamples(Path directory, String scenario, PromptTestFiles files)
		{
			Map<String, FileContent> examples = new LinkedHashMap<>();
			for (Map.Entry<String, Path> example : files.exampleSources().entrySet())
			{
				try (InputStream input = Files.newInputStream(example.getValue(), LinkOption.NOFOLLOW_LINKS))
				{
					examples.put(example.getKey(), new FileContent(input.readAllBytes()));
				}
				catch (IOException e)
				{
					throw new UncheckedIOException(e);
				}
			}
			return new PromptTest.Draft(directory, scenario, files.copiedLinks(), examples, files.exampleDirectories());
		}

		/**
		 * Indicates whether a prompt test has at least one test case and every expected outcome is a bare value.
		 *
		 * @param testCases          the test cases that the values file holds, apart from committed ones
		 * @param committedTestCases the test cases that an earlier campaign committed
		 * @return {@code true} if the test has a test case and every expected outcome is a bare value
		 */
		private static boolean hasOnlyBareOutcomes(ArrayNode testCases, List<TestCase> committedTestCases)
		{
			List<String> outcomes = new ArrayList<>();
			for (JsonNode testCase : testCases)
				outcomes.add(testCase.get(TestCase.EXPECTED_OUTCOME).asString());
			for (TestCase committed : committedTestCases)
				outcomes.add(committed.expectedOutcome());
			return BareValue.areAllBareValues(outcomes);
		}

		/**
		 * Returns a prompt test whose completed form the caller supplied, in the form that the other tests take: its
		 * committed test cases and its workspace files, which come from files, move to {@link #committed()} and
		 * {@link #workspaceFiles()}.
		 *
		 * @param completed the prompt test in the form that a completed proposal holds it
		 * @return the prompt test without its committed test cases and workspace files
		 */
		private ObjectNode fixedTest(ObjectNode completed)
		{
			ObjectNode test = completed.deepCopy();
			ProposalSchema.normalizeRecordedTest(test);
			String id = test.get("id").asString();
			List<TestCase> committedTestCases = ProposalCheck.testCases(test.remove(ProposalSchema.COMMITTED_TEST_CASES));
			if (!committedTestCases.isEmpty())
				committed.put(id, committedTestCases);
			List<WorkspaceFile> testWorkspaceFiles = new ArrayList<>();
			JsonNode recordedWorkspaceFiles = test.remove(ProposalSchema.RECORDED_WORKSPACE_FILES);
			if (recordedWorkspaceFiles != null)
			{
				for (JsonNode workspaceFile : recordedWorkspaceFiles)
					testWorkspaceFiles.add(ProposalSchema.recordedWorkspaceFile(workspaceFile));
			}
			if (!testWorkspaceFiles.isEmpty())
				workspaceFiles.put(id, testWorkspaceFiles);
			return test;
		}

		/**
		 * Reads a prompt test's directory in the draft directory.
		 *
		 * @param text the directory as the proposal file states it
		 * @param at   the JSON path of the directory
		 * @return the directory, relative to the draft directory, or {@code null} if a problem was added
		 */
		private Path directory(String text, String at)
		{
			Path directory = Path.of(text);
			if (text.contains("\\") || PortablePaths.isRooted(directory) || !directory.normalize().equals(directory) ||
				directory.startsWith("..") || text.endsWith("/"))
			{
				problems.add(at + ": `" + text + "` is not a directory relative to the draft directory, with / " +
					"separators and no . or .. names");
				return null;
			}
			if (PromptTestLocations.rootOf(directory).isEmpty())
			{
				problems.add(at + ": `" + text + "` lies outside the target's test directory `" +
					PortablePaths.text(scenarioDirectory) + "`");
				return null;
			}
			return directory;
		}

		/**
		 * Checks the directory of a prompt test that the project does not record.
		 *
		 * @param directory the directory, relative to the draft directory
		 * @param id        the prompt test's identifier, the directory's last name
		 * @param at        the JSON path of the directory
		 * @return {@code true} if the directory is valid; otherwise a problem was added
		 */
		private boolean newDirectory(Path directory, String id, String at)
		{
			String text = PortablePaths.text(directory);
			if (!scenarioDirectory.equals(directory.getParent()))
			{
				problems.add(at + ": `" + text + "` is neither a recorded prompt test of the target nor a directory " +
					"directly in the target's test directory `" + PortablePaths.text(scenarioDirectory) + "`");
				return false;
			}
			if (!Identifier.SNAKE_CASE.matcher(id).matches())
			{
				problems.add(at + ": the last name of a new prompt test's directory is its identifier, in lowercase " +
					"words joined by underscores, but `" + id + "` is not");
				return false;
			}
			if (authoring && (Files.exists(authored.resolve(directory), LinkOption.NOFOLLOW_LINKS) ||
				Files.exists(project.resolve(directory), LinkOption.NOFOLLOW_LINKS)))
			{
				problems.add(at + ": the project already holds `" + text + "`, which is not a recorded prompt test " +
					"of the target. Choose another directory for the new prompt test.");
				return false;
			}
			return true;
		}

		/**
		 * Returns the note that a prompt test's assertion examples cannot be checked until one of its files parses.
		 *
		 * @param id   the prompt test's identifier
		 * @param file the name of the file that does not parse
		 * @return the note
		 */
		private static String uncheckedExamples(String id, String file)
		{
			return "Prompt test `" + id + "` is not checked until its " + file + " parses: the assertion examples that " +
				"it requires are not computed, and the examples are not run against the assertion tools.";
		}

		/**
		 * Reads the test cases of a prompt test's {@value ValuesFile#NAME}, leaving out those that earlier campaigns
		 * committed, which CAT adds, and checks the boundary classes of all of them.
		 *
		 * @param testDirectory the prompt test's directory
		 * @param committed     the test cases that earlier campaigns committed to it; each that the values file holds
		 *                      takes the values file's boundary class
		 * @param files         receives the line of each test case that the result holds
		 * @param order         receives each draft case's position in its committed or new list
		 * @param readClasses   receives the boundary class of each test case that the values file holds and that names one
		 *                      correctly, even if the result is {@code null}; it stays empty if the file cannot be read
		 * @return the test cases, or {@code null} if a problem was added
		 */
		private ArrayNode testCases(Path testDirectory, List<TestCase> committed, TestFiles files, List<DraftCase> order,
			Set<String> readClasses)
		{
			Path valuesFile = testDirectory.resolve(ValuesFile.NAME);
			if (!Files.isRegularFile(valuesFile, LinkOption.NOFOLLOW_LINKS))
			{
				problems.add(files.values() + ": the file is missing. Each prompt test's directory holds its test " +
					"cases in " + ValuesFile.NAME + ".");
				return null;
			}
			List<DraftTestCase> drafted;
			try
			{
				drafted = readDraftValues(valuesFile, files.values());
			}
			catch (ScenarioFormatException e)
			{
				problems.add(relativize(e.getMessage()));
				return null;
			}
			catch (IOException e)
			{
				throw new UncheckedIOException(e);
			}
			ArrayNode testCases = json.createArrayNode();
			List<BoundaryClassCheck.Entry> entries = new ArrayList<>();
			Set<Integer> drafts = new HashSet<>();
			int problemsBefore = problems.size();
			for (int i = 0; i < drafted.size(); ++i)
			{
				DraftTestCase testCase = drafted.get(i);
				String location = files.values() + ":" + testCase.line() + ": test case " + (i + 1);
				String boundaryClass = testCase.testCase().path(ValuesFile.BOUNDARY_CLASS).asString("");
				String expectedOutcome = testCase.testCase().get(TestCase.EXPECTED_OUTCOME).asString();
				int index = committedIndex(testCase.testCase(), committed);
				if (index < 0)
				{
					order.add(new DraftCase(testCases.size(), false));
					testCases.add(testCase.testCase());
					files.testCases().add(new TestCaseLine(testCase.line(), i + 1));
				}
				else
				{
					order.add(new DraftCase(index, true));
					drafts.add(index);
				}
				if (!boundaryClass.isEmpty() && !Identifier.SNAKE_CASE.matcher(boundaryClass).matches())
				{
					problems.add(location + ": " + ValuesFile.BOUNDARY_CLASS + " must be lowercase words joined by " +
						"underscores, but it is \"" + boundaryClass + "\"");
					continue;
				}
				if (!boundaryClass.isEmpty())
					readClasses.add(boundaryClass);
				entries.add(new BoundaryClassCheck.Entry(location, expectedOutcome, boundaryClass, index >= 0));
				if (index >= 0 && !boundaryClass.isEmpty())
					committed.set(index, committed.get(index).withBoundaryClass(boundaryClass));
			}
			for (int i = 0; i < committed.size(); ++i)
			{
				if (drafts.contains(i))
					continue;
				TestCase testCase = committed.get(i);
				entries.add(new BoundaryClassCheck.Entry(files.values() + ": the committed test case with the " +
					"expected outcome \"" + testCase.expectedOutcome() + "\", which the file leaves out,",
					testCase.expectedOutcome(), testCase.boundaryClass(), true));
			}
			if (authoring)
				problems.addAll(BoundaryClassCheck.problems(files.values(), entries));
			if (problems.size() > problemsBefore)
				return null;
			return testCases;
		}

		/**
		 * Returns the position of the committed test case that a test case of a values file is.
		 *
		 * @param testCase  the test case as the values file holds it
		 * @param committed the committed test cases
		 * @return the index of the committed test case that equals the test case, which states the seed of each
		 *   call, or {@code -1} if there is none
		 */
		private static int committedIndex(ObjectNode testCase, List<TestCase> committed)
		{
			if (committed.isEmpty())
				return -1;
			try
			{
				return committed.indexOf(new TestCase(TestValueJson.read(testCase.get("values")),
					testCase.get(TestCase.EXPECTED_OUTCOME).asString()));
			}
			catch (IllegalArgumentException _)
			{
				// A new test case may leave out its calls' seeds
				return -1;
			}
		}

		/**
		 * Completes the assertions of a prompt test from its scenario.
		 *
		 * @param item                the proposal file's item
		 * @param location            the item's JSON path
		 * @param testId              the prompt test's identifier
		 * @param scenario            the prompt test's scenario
		 * @param files               the prompt test's files, which receive the identifier of each assertion
		 * @param requireEvaluatorReasons whether missing evaluator reasons are a proposal problem
		 * @param bareOutcomes        whether every test case has a bare expected outcome in a proposal being authored
		 * @return the assertions, in the item's order, or {@code null} if a problem was added
		 */
		private ArrayNode assertions(ObjectNode item, String location, String testId, Scenario scenario, TestFiles files,
			boolean requireEvaluatorReasons, boolean bareOutcomes)
		{
			String scenarioFile = files.scenario();
			int problemsBefore = problems.size();
			Map<String, Assertion> declared = new LinkedHashMap<>();
			for (Assertion assertion : scenario.assertions())
				declared.put(assertion.id(), assertion);
			Set<String> mapped = new HashSet<>();
			ArrayNode assertions = json.createArrayNode();
			JsonNode items = item.get("assertions");
			for (int k = 0; k < items.size(); ++k)
			{
				String id = items.get(k).get("id").asString();
				String at = location + ".assertions[" + k + "].id";
				Assertion assertion = declared.get(id);
				if (assertion == null)
				{
					problems.add(at + ": " + scenarioFile + " declares no assertion `" + id + "`. Declared: " +
						declared.keySet());
					continue;
				}
				if (!mapped.add(id))
				{
					problems.add(at + ": the assertion `" + id + "` has another item. Map each assertion of " +
						scenarioFile + " to one requirement.");
					continue;
				}
				boolean evaluated = assertion.tool() == null || assertion.onToolFailure() == OnToolFailure.EVALUATOR;
				if (bareOutcomes && evaluated && assertion.statement().contains(EXPECTED_OUTCOME_PLACEHOLDER))
				{
					boolean toolChecksOutcome = assertion.builtInTool().
						map(tool -> tool.placeholders().contains(TestCase.EXPECTED_OUTCOME)).orElse(false);
					if (!toolChecksOutcome)
					{
						problems.add(scenarioFile + ": the prompt test `" + testId + "` leaves assertion `" + id +
							"` to the evaluator for an expected outcome that is a bare value in every test case. Give the " +
							"assertion a text tool such as `pattern \"{{expected_outcome}}\"`. Use " +
							"`on_tool_failure: evaluator` when other wordings of the value are valid. Move any separate " +
							"check that depends on meaning into its own evaluated assertion.");
						continue;
					}
				}
				if (requireEvaluatorReasons && evaluated && assertion.evaluatorReason() == null)
				{
					problems.add(scenarioFile + ": assertion `" + id + "` is evaluated but has no evaluator_reason; add one " +
						"sentence explaining why no built-in tool decides it");
					continue;
				}
				// A recorded scenario that predates the key parses, but every evaluated assertion that a proposal holds
				// declares what its evaluator reads
				if (authoring && evaluated && assertion.evidenceScope() == null)
				{
					problems.add(scenarioFile + ": assertion `" + id + "` is evaluated but has no evidence_scope; add " +
						"- **evidence_scope**: response if it is about what the agent says, or actions if it is about " +
						"what the agent does, needs both or is unclear");
					continue;
				}
				JsonNode assertionItem = items.get(k);
				if (!evaluated && (assertionItem.has(RUBRIC) || assertionItem.has(DECISION_RULE)))
				{
					problems.add(location + ".assertions[" + k + "]: the assertion `" + id + "` is decided by its tool, " +
						"so no evaluator applies a rubric or a decision rule to it. Remove its rubric and decision_rule, " +
						"or set its on_tool_failure to evaluator in " + scenarioFile + ".");
					continue;
				}
				Set<String> others = new TreeSet<>(declared.keySet());
				others.remove(id);
				for (String criterion : List.of(RUBRIC, DECISION_RULE))
				{
					if (!assertionItem.has(criterion))
						continue;
					Set<String> named = namedAssertions(assertionItem.get(criterion).asString(), others);
					if (!named.isEmpty())
					{
						problems.add(location + ".assertions[" + k + "]." + criterion + ": the " +
							criterion.replace('_', ' ') + " of the assertion `" + id + "` names the other assertions " +
							named + ", whose evaluator may be another session that never receives this text. State " +
							"what decides `" + id + "` without naming another assertion.");
					}
				}
				ObjectNode full = assertions.addObject();
				files.assertionIds().add(id);
				full.put("id", id);
				full.put("kind", EnumNames.lowerCase(assertion.kind()));
				full.put("tool", assertion.tool());
				full.put("on_tool_failure", EnumNames.lowerCase(assertion.onToolFailure()));
				full.put("statement", assertion.statement());
				if (evaluated && assertion.evaluatorReason() != null)
					full.put("evaluator_reason", assertion.evaluatorReason());
				if (evaluated && assertion.evidenceScope() != null)
					full.put("evidence_scope", EnumNames.lowerCase(assertion.evidenceScope()));
				for (String criterion : List.of(RUBRIC, DECISION_RULE))
				{
					if (assertionItem.has(criterion))
						full.put(criterion, assertionItem.get(criterion).asString());
				}
				full.put("requirement_id", assertionItem.get("requirement_id").asString());
			}
			for (String id : declared.keySet())
			{
				if (!mapped.contains(id))
				{
					problems.add(location + ".assertions: " + scenarioFile + " declares the assertion `" + id +
						"`, which no item maps to the requirement that it checks");
				}
			}
			if (problems.size() > problemsBefore)
				return null;
			return assertions;
		}

		/**
		 * Reads a prompt test's workspace files: its text files, the files that are not text and its links.
		 *
		 * @param files the prompt test's files
		 * @return the workspace files, each with its file or link relative to the draft directory as its source, or empty
		 *   if a problem was added
		 */
		private Optional<List<WorkspaceFile>> contractWorkspaceFiles(PromptTestFiles files)
		{
			List<WorkspaceFile> contractWorkspaceFiles = new ArrayList<>();
			for (PromptTestFiles.WorkspaceEntry workspaceFile : files.workspaceFiles())
			{
				Path source = files.source(workspaceFile);
				// A link's target that the draft directory does not hold is read from the project with its links
				Path relative;
				if (source.startsWith(draft))
					relative = draft.relativize(source);
				else
					relative = authored.relativize(source);
				try
				{
					// The recorded file at the source's path is the one that delivery writes
					contractWorkspaceFiles.add(files.contractFile(workspaceFile, PortablePaths.text(relative), copyBudget).
						comparedWithRecorded(authored.resolve(relative)));
				}
				catch (IllegalArgumentException e)
				{
					problems.add(display(source) + ": " + e.getMessage());
					return Optional.empty();
				}
				catch (ScenarioFormatException e)
				{
					problems.add(e.getMessage());
					return Optional.empty();
				}
				catch (IOException e)
				{
					throw new UncheckedIOException(e);
				}
			}
			return Optional.of(contractWorkspaceFiles);
		}

		/**
		 * Returns a problem of the completed proposal with the file and line, or the JSON path of the proposal
		 * file, that it concerns.
		 *
		 * @param problem a problem whose location is a JSON path of the completed proposal
		 * @return the problem
		 */
		String locate(String problem)
		{
			Matcher matcher = TEST_PROBLEM.matcher(problem);
			if (!matcher.matches())
				return problem;
			int index = Integer.parseInt(matcher.group(1));
			String path = matcher.group(2);
			String message = matcher.group(3);
			TestFiles files = testFiles.get(index);
			// A prompt test given in its completed form has no files to name
			if (files == null)
				return problem;
			String location = "$.tests[" + index + "]";
			if (path.isEmpty())
				return location + " (" + files.directory() + "): " + message;
			if (path.equals(".id"))
				return location + ".directory: " + message;
			Matcher testCase = TEST_CASE_PATH.matcher(path);
			if (testCase.matches())
			{
				TestCaseLine line = files.testCases().get(Integer.parseInt(testCase.group(1)));
				return files.values() + ":" + line.line() + ": test case " + line.number() + testCase.group(2) + ": " +
					message;
			}
			Matcher assertion = ASSERTION_PATH.matcher(path);
			if (assertion.matches())
			{
				int k = Integer.parseInt(assertion.group(1));
				return location + ".assertions[" + k + "]" + assertion.group(2) + " (" + files.scenario() +
					", assertion `" + files.assertionIds().get(k) + "`): " + message;
			}
			for (String field : SCENARIO_FIELDS)
			{
				if (path.startsWith(field))
					return files.scenario() + ": " + message;
			}
			return location + path + ": " + message;
		}

		/**
		 * Returns a path as problems name it: relative to the project when it lies inside it.
		 *
		 * @param file the absolute path
		 * @return the path's text
		 */
		private String display(Path file)
		{
			if (file.startsWith(project))
				return PortablePaths.text(project.relativize(file));
			return file.toString();
		}

		/**
		 * Replaces the absolute path of the project in a message with paths relative to it.
		 *
		 * @param message the message
		 * @return the message
		 */
		private String relativize(String message)
		{
			return message.replace(project.toString() + project.getFileSystem().getSeparator(), "");
		}
	}

	/**
	 * The files of one prompt test, as problems name them.
	 *
	 * @param directory    the prompt test's directory
	 * @param scenario     its {@value PromptTestFiles#SCENARIO}
	 * @param values       its {@value ValuesFile#NAME}
	 * @param testCases    the line and number of each test case that the completed prompt test holds, in order
	 * @param assertionIds the identifier of each assertion that the completed prompt test holds, in order
	 */
	private record TestFiles(String directory, String scenario, String values, List<TestCaseLine> testCases,
		List<String> assertionIds)
	{
	}

	/**
	 * Where a test case lies in its values file.
	 *
	 * @param line   the line on which it starts
	 * @param number its position in the file, starting at 1
	 */
	private record TestCaseLine(int line, int number)
	{
	}

	/**
	 * A case's position in the completed test, recorded in draft order.
	 *
	 * @param index the position in the committed or new list
	 * @param committed whether the case belongs to the committed list
	 */
	private record DraftCase(int index, boolean committed)
	{
	}

	/**
	 * The checked examples and their eligible test owners, including eligible tests with no examples.
	 *
	 * @param examples the examples of eligible tests
	 * @param tests the eligible tests, in proposal order
	 */
	private record CheckedExamples(List<AssertionChecks.PreparedExample> examples, List<PromptTest> tests)
	{
	}

	/**
	 * The files and cases from which a test's assertion examples are rendered.
	 *
	 * @param files the test's files
	 * @param order the position of each draft case in the completed test
	 */
	private record ExampleInputs(PromptTestFiles files, List<DraftCase> order)
	{
	}
}
