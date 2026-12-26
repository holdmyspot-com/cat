package com.holdmyspot.cat.common.optimizer.contract;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.PortablePaths;
import com.holdmyspot.cat.common.optimizer.campaign.Harness;
import com.holdmyspot.cat.common.optimizer.inventory.FileContent;
import com.holdmyspot.cat.common.optimizer.report.EnumNames;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.random.RandomGenerator;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Reads and writes the JSON form of a proposed contract, validating the output of the agent that proposes its
 * requirements and tests (the contract author).
 * <p>
 * The shape of the proposal is defined once, in {@code optimizer/contract/proposal.schema.json}. Validation first
 * checks the shape, which rejects a missing item, an unknown item and an aggregate count in place of a list. It then
 * builds the contract, whose constructors enforce the rules that a schema cannot express, such as test cases that
 * give a value to each declared variable, references that name a listed requirement and {@code tool} values that name
 * a built-in tool with arguments that suit it. Both the confirmation of contract author output and the loading of a
 * stored contract parse through this class, so both apply these rules.
 */
public final class ProposalSchema
{
	private static final String SCHEMA_RESOURCE = "/optimizer/contract/proposal.schema.json";
	/**
	 * The schema of one prompt test of a proposal file, whose properties that the full prompt test also has are
	 * copied from the proposal schema.
	 */
	private static final String PROPOSAL_FILE_TEST_RESOURCE = "/optimizer/contract/proposal-file-test.schema.json";
	/**
	 * The property that holds the trial profiles, which CAT computes rather than the contract author.
	 */
	public static final String TRIAL_PROFILES = "trial_profiles";
	private static final String HARNESSES = "evaluators";

	/**
	 * The proposal field holding the paths of recorded scenarios covered by a test.
	 */
	private static final String REGRESSION_SCENARIOS = "regression_scenarios";
	/**
	 * The property of a test that holds the prompt test files that CAT copies from the draft directory.
	 */
	private static final String DRAFT = "draft";
	/**
	 * Test properties retired when CAT stopped adding the expected outcome assertion.
	 */
	private static final List<String> RETIRED_TEST_FIELDS = List.of("expected_outcome_tool",
		"expected_outcome_evaluator_reason", "expected_outcome_judge_reason");
	/**
	 * The property that holds the assertion evaluator.
	 */
	private static final String EVALUATOR = "evaluator";
	/**
	 * The name that earlier versions of CAT stored for {@value #EVALUATOR}.
	 */
	private static final String EARLIER_EVALUATOR = "judge";
	/**
	 * The name that earlier versions of CAT stored for {@value #PROFILES}.
	 */
	private static final String EARLIER_PROFILES = "certification_profiles";
	/**
	 * The property of a proposal that holds the profiles for which the proposed tests may be prompt certified.
	 */
	private static final String PROFILES = "prompt_certification_profiles";
	/**
	 * The property of an assertion that holds the reason why the evaluator decides it.
	 */
	private static final String EVALUATOR_REASON = "evaluator_reason";
	/**
	 * The name that earlier versions of CAT stored for {@value #EVALUATOR_REASON}.
	 */
	private static final String EARLIER_REASON = "judge_reason";
	/**
	 * The name that earlier versions of CAT stored for the identifier of a faulty evaluator-trial that evaluator
	 * selection replaced.
	 */
	private static final String EARLIER_FAULTY_ID = "voided_id";
	/**
	 * The property of an assertion that holds what a failure of its tool means.
	 */
	private static final String ON_TOOL_FAILURE = "on_tool_failure";
	/**
	 * The key of the criteria that an evaluator applies: those of every assertion under the evaluator, those of one
	 * assertion under that assertion.
	 */
	private static final String RUBRIC = "rubric";
	/**
	 * The key of when an evaluator passes and fails an assertion: for every assertion under the evaluator, for one
	 * assertion under that assertion.
	 */
	private static final String DECISION_RULE = "decision_rule";
	/**
	 * The property that earlier versions of CAT stored on a test, which stored contracts may still hold and which
	 * reading ignores.
	 */
	private static final String RETIRED_NEAR_MISSES = "near_misses";
	/**
	 * The property of a test's {@value #DRAFT} that holds the links of its workspace directory whose targets lie
	 * outside that directory, each with its path and target, which delivery writes as links.
	 */
	public static final String COPIED_LINKS = "copied_links";
	private static final String EXAMPLE_FILES = "example_files";
	private static final String EXAMPLE_DIRECTORIES = "example_directories";
	/**
	 * The property of a test that holds the test cases that an earlier campaign committed, which CAT reads rather than
	 * the contract author writes.
	 */
	public static final String COMMITTED_TEST_CASES = "committed_test_cases";
	/**
	 * The property of a test that holds the workspace files of the recorded scenarios that it cites, which CAT copies
	 * from the scenarios' files rather than the contract author writes.
	 */
	public static final String RECORDED_WORKSPACE_FILES = "recorded_workspace_files";
	/**
	 * The property of a prompt test that names the directory of its workspace that holds its stub programs.
	 */
	public static final String STUB_DIRECTORY = "stub_directory";
	/**
	 * The property of a recorded workspace file that is {@code true} when the file is not text and its {@code content}
	 * holds its bytes in Base64. A text file or link lacks it, so a contract stored before files that are not text
	 * reached trials reads as it did.
	 */
	private static final String BINARY = "binary";
	/**
	 * The property of a recorded workspace file that is {@code true} when the file is executable. Any other file, and a
	 * link, lacks it, so a contract stored before trials received executable files reads as it did.
	 */
	private static final String EXECUTABLE = "executable";
	/**
	 * The property that holds the contract's salt, which CAT draws rather than the contract author.
	 */
	private static final String SALT = "salt";
	/**
	 * The property that holds the dependents of the target prompt file.
	 */
	private static final String DEPENDENTS = "dependents";
	/**
	 * The property that holds the project files that the target prompt file refers to in its text.
	 */
	public static final String REFERENCED_FILES = "referenced_files";
	/**
	 * The property that holds the certified assertion evaluator of each evaluated assertion.
	 */
	private static final String EVALUATOR_SETTINGS = "evaluator_settings";
	private final JsonMapper json;
	private final String schemaText;
	private final SchemaValidator validator;
	private final SchemaValidator evaluated;
	private final ObjectNode derivationSchema;
	private final SchemaValidator derivation;
	private final ObjectNode proposalFileSchema;
	private final SchemaValidator proposalFileValidator;

	/**
	 * Creates a schema reader.
	 *
	 * @param json the operation-owned JSON mapper
	 * @throws NullPointerException if {@code json} is null
	 * @throws UncheckedIOException if the packaged schema cannot be read
	 */
	public ProposalSchema(JsonMapper json)
	{
		requireThat(json, "json").isNotNull();
		this.json = json;
		schemaText = readResource(SCHEMA_RESOURCE);
		validator = new SchemaValidator(json.readTree(schemaText));
		evaluated = new SchemaValidator(evaluatedSchema(json, schemaText));
		derivationSchema = derivationSchema(json, schemaText);
		derivation = new SchemaValidator(derivationSchema);
		proposalFileSchema = proposalFileSchema(json, derivationSchema);
		proposalFileValidator = new SchemaValidator(proposalFileSchema);
	}

	/**
	 * Defines harness assignments in stored contracts using the individual profile schema for each harness.
	 *
	 * @param json       the operation-owned JSON mapper
	 * @param schemaText the base contract schema
	 * @return the schema for a contract with recorded harness assignments
	 */
	private static ObjectNode evaluatedSchema(JsonMapper json, String schemaText)
	{
		ObjectNode root = (ObjectNode) json.readTree(schemaText);
		ObjectNode properties = (ObjectNode) root.get("properties");
		JsonNode local = properties.get(TRIAL_PROFILES);
		ObjectNode assigned = (ObjectNode) json.readTree("""
			{
			  "type": "object",
			  "additionalProperties": false,
			  "required": ["evaluators"],
			  "properties": {
			    "evaluators": {
			      "type": "array",
			      "minItems": 1,
			      "items": {
			        "type": "object",
			        "additionalProperties": false,
			        "required": ["evaluator", "profiles"],
			        "properties": { "evaluator": { "type": "string" } }
			      }
			    }
			  }
			}
			""");
		ObjectNode harness = (ObjectNode) assigned.get("properties").get(HARNESSES).get("items").get("properties");
		harness.set("profiles", local);
		properties.set(TRIAL_PROFILES, assigned);
		return root;
	}

	/**
	 * Returns the schema of a proposal file: the derivation schema whose prompt tests each hold only their directory in
	 * the draft directory, the requirement of each assertion and the fields that belong to the contract rather than to
	 * the prompt test.
	 *
	 * @param json the operation-owned JSON mapper
	 * @param derivationSchema the schema of a proposal that CAT has not completed yet
	 * @return the schema
	 * @throws UncheckedIOException if the packaged schema of a proposal file's prompt test cannot be read
	 */
	private static ObjectNode proposalFileSchema(JsonMapper json, ObjectNode derivationSchema)
	{
		ObjectNode root = derivationSchema.deepCopy();
		ObjectNode tests = (ObjectNode) root.get("properties").get("tests");
		JsonNode fullProperties = tests.get("items").get("properties");
		ObjectNode test = (ObjectNode) json.readTree(readResource(PROPOSAL_FILE_TEST_RESOURCE));
		ObjectNode properties = (ObjectNode) test.get("properties");
		// The fields that the full prompt test shares keep their one definition
		for (JsonNode name : test.get("required"))
		{
			if (!properties.has(name.asString()))
				properties.set(name.asString(), fullProperties.get(name.asString()).deepCopy());
		}
		tests.set("items", test);
		tests.put("description", "Every prompt test, each by its directory in the draft directory. Each has its own " +
			"claim in each of its cells.");
		return root;
	}

	/**
	 * Reads a packaged resource as UTF-8 text.
	 *
	 * @param resource the resource's absolute name
	 * @return the text
	 * @throws UncheckedIOException if the resource is missing or cannot be read
	 */
	private static String readResource(String resource)
	{
		try (InputStream in = ProposalSchema.class.getResourceAsStream(resource))
		{
			if (in == null)
				throw new IOException("The packaged resource " + resource + " is missing");
			return new String(in.readAllBytes(), StandardCharsets.UTF_8);
		}
		catch (IOException e)
		{
			throw new UncheckedIOException(e);
		}
	}

	/**
	 * Returns the proposal schema without the parts that CAT computes: the salt, the trial profiles, each test's
	 * committed test cases and recorded workspace files.
	 *
	 * @param json the operation-owned JSON mapper
	 * @param schemaText the proposal schema
	 * @return the schema of a proposal that CAT has not completed yet
	 */
	private static ObjectNode derivationSchema(JsonMapper json, String schemaText)
	{
		ObjectNode root = (ObjectNode) json.readTree(schemaText);
		removeProperty(json, root, TRIAL_PROFILES);
		removeProperty(json, root, SALT);
		ObjectNode test = (ObjectNode) root.get("properties").get("tests").get("items");
		removeProperty(json, test, COMMITTED_TEST_CASES);
		removeProperty(json, test, RECORDED_WORKSPACE_FILES);
		return root;
	}

	/**
	 * Removes a property from an object schema and from its required properties.
	 *
	 * @param json the operation-owned JSON mapper
	 * @param schema the object schema
	 * @param name the property's name
	 */
	private static void removeProperty(JsonMapper json, ObjectNode schema, String name)
	{
		((ObjectNode) schema.get("properties")).remove(name);
		ArrayNode required = json.createArrayNode();
		for (JsonNode requiredName : schema.get("required"))
		{
			if (!requiredName.asString().equals(name))
				required.add(requiredName);
		}
		schema.set("required", required);
	}

	/**
	 * Returns the JSON schema of a stored contract.
	 *
	 * @return the schema
	 */
	public String schemaText()
	{
		return schemaText;
	}

	/**
	 * Returns the JSON schema of contract author output: the proposal schema without the salt, the trial profiles, the
	 * committed test cases and the recorded workspace files that CAT supplies.
	 *
	 * @return a copy of the schema, which the caller may change
	 */
	public ObjectNode derivationSchema()
	{
		return derivationSchema.deepCopy();
	}

	/**
	 * Returns the JSON schema of a proposal file, which a contract author writes beside its draft directory: the
	 * proposal schema without the parts that CAT computes, whose prompt tests each hold only their directory in the
	 * draft directory and what the contract says about them.
	 *
	 * @return a copy of the schema, which the caller may change
	 */
	public ObjectNode proposalFileSchema()
	{
		return proposalFileSchema.deepCopy();
	}

	/**
	 * Returns the problems of a proposal file that its schema finds. A file that holds the names that earlier versions
	 * stored for the evaluator is renamed in place first.
	 *
	 * @param proposalFile the proposal file, completed with the evaluator fields that CAT supplies
	 * @return each problem with its JSON path, empty if the file satisfies the schema
	 * @throws NullPointerException if {@code proposalFile} is null
	 */
	public List<String> proposalFileViolations(JsonNode proposalFile)
	{
		requireThat(proposalFile, "proposalFile").isNotNull();
		if (proposalFile instanceof ObjectNode root)
		{
			List<String> conflicts = renameEarlierNames(root);
			if (!conflicts.isEmpty())
				return conflicts;
		}
		return authoredViolations(proposalFileValidator, proposalFile);
	}

	/**
	 * Renames, in place, the properties that earlier versions of CAT stored under other names: the proposal's
	 * {@code judge} and {@code certification_profiles}, each assertion's {@code judge_reason} and the value
	 * {@code judge} of an assertion's {@code on_tool_failure}, and in each evaluator setting the reason and the
	 * {@code voided_id} of each replaced trial. A proposal that holds a property under both names with
	 * equal values keeps one.
	 *
	 * @param proposal the proposal, stored contract or draft to rename the properties of
	 * @return a problem with its JSON path for each property that the proposal holds under both names with different
	 *   values, empty if every property was renamed
	 * @throws NullPointerException if {@code proposal} is null
	 */
	public static List<String> renameEarlierNames(ObjectNode proposal)
	{
		requireThat(proposal, "proposal").isNotNull();
		List<String> conflicts = new ArrayList<>();
		renameProperty(proposal, "$", EARLIER_EVALUATOR, EVALUATOR, conflicts);
		renameProperty(proposal, "$", EARLIER_PROFILES, PROFILES, conflicts);
		renameEvaluatorSettings(proposal, conflicts);
		JsonNode tests = proposal.get("tests");
		if (tests == null || !tests.isArray())
			return conflicts;
		for (int testIndex = 0; testIndex < tests.size(); ++testIndex)
		{
			JsonNode assertions = tests.get(testIndex).get("assertions");
			if (assertions == null || !assertions.isArray())
				continue;
			for (int assertionIndex = 0; assertionIndex < assertions.size(); ++assertionIndex)
			{
				if (!(assertions.get(assertionIndex) instanceof ObjectNode assertion))
					continue;
				String path = "$.tests[" + testIndex + "].assertions[" + assertionIndex + "]";
				renameProperty(assertion, path, EARLIER_REASON, EVALUATOR_REASON, conflicts);
				if (assertion.path(ON_TOOL_FAILURE).isString() &&
					assertion.get(ON_TOOL_FAILURE).asString().equals(EARLIER_EVALUATOR))
				{
					assertion.put(ON_TOOL_FAILURE, EVALUATOR);
				}
			}
		}
		return conflicts;
	}

	/**
	 * Renames, in place, the names that earlier versions stored in each evaluator setting: the reason of an xhigh-tier
	 * setting and the {@code voided_id} of each trial that evaluator selection replaced.
	 *
	 * @param proposal  the proposal, stored contract or draft
	 * @param conflicts receives the problem for each trial that holds the identifier under both names with different
	 *                  values
	 */
	private static void renameEvaluatorSettings(ObjectNode proposal, List<String> conflicts)
	{
		JsonNode settings = proposal.get(EVALUATOR_SETTINGS);
		if (settings == null || !settings.isArray())
			return;
		for (int settingIndex = 0; settingIndex < settings.size(); ++settingIndex)
		{
			if (!(settings.get(settingIndex) instanceof ObjectNode setting))
				continue;
			if (setting.path("reason").isString())
				setting.put("reason", EarlierEvaluatorReasons.current(setting.get("reason").asString()));
			JsonNode replaced = setting.path("evidence").path("replaced_trials");
			if (!replaced.isArray())
				continue;
			for (int trialIndex = 0; trialIndex < replaced.size(); ++trialIndex)
			{
				if (replaced.get(trialIndex) instanceof ObjectNode trial)
				{
					String path = "$." + EVALUATOR_SETTINGS + "[" + settingIndex + "].evidence.replaced_trials[" +
						trialIndex + "]";
					renameProperty(trial, path, EARLIER_FAULTY_ID, "faulty_id", conflicts);
				}
			}
		}
	}

	/**
	 * Renames one property, recording a conflict instead of throwing.
	 *
	 * @param node      the object that holds the property
	 * @param path      the object's JSON path
	 * @param earlier   the property's earlier name
	 * @param current   the property's current name
	 * @param conflicts receives the problem if the object holds both names with different values
	 */
	private static void renameProperty(ObjectNode node, String path, String earlier, String current,
		List<String> conflicts)
	{
		try
		{
			StoredNames.rename(node, earlier, current);
		}
		catch (IllegalArgumentException e)
		{
			conflicts.add(path + ": " + e.getMessage());
		}
	}

	/**
	 * Removes retired data from a trusted copy of an earlier prompt test: the expected outcome assertion's fields and
	 * the near misses.
	 *
	 * @param test the recorded test to normalize in place
	 */
	public static void normalizeRecordedTest(ObjectNode test)
	{
		requireThat(test, "test").isNotNull();
		test.remove(RETIRED_TEST_FIELDS);
		test.remove(RETIRED_NEAR_MISSES);
	}

	/**
	 * Checks a new proposal, with specific repair instructions for retired test properties.
	 *
	 * @param schema the schema for this form of proposal
	 * @param proposal the proposed contract
	 * @return the validation problems
	 */
	private static List<String> authoredViolations(SchemaValidator schema, JsonNode proposal)
	{
		List<String> violations = schema.violations(proposal);
		JsonNode tests = proposal.path("tests");
		if (!tests.isArray())
			return violations;
		List<String> problems = new ArrayList<>();
		for (int index = 0; index < tests.size(); ++index)
		{
			for (String field : RETIRED_TEST_FIELDS)
			{
				if (tests.get(index).has(field))
				{
					problems.add("$.tests[" + index + "]." + field + ": The expected outcome assertion was removed. " +
						"Give its tool to an assertion of this test that names a requirement.");
				}
			}
		}
		problems.addAll(violations);
		return problems;
	}

	/**
	 * Validates a stored contract and converts it to a contract.
	 *
	 * @param proposal the contract's JSON form
	 * @return the contract that the proposal describes
	 * @throws NullPointerException if {@code proposal} is null
	 * @throws InvalidProposalException if {@code proposal} is not valid JSON, violates the schema or breaks a rule
	 *   that the schema cannot express
	 */
	public Contract parse(String proposal) throws InvalidProposalException
	{
		requireThat(proposal, "proposal").isNotNull();
		return parse(proposal, null, null, null, Map.of(), Map.of(), Set.of());
	}

	/**
	 * Reads a stored campaign's contract and checks its assignments against the campaign header.
	 *
	 * @param proposal   the contract's JSON form
	 * @param harnesses the evaluation harnesses from the saved campaign header
	 * @return the contract with its cells assigned to harnesses
	 * @throws NullPointerException     if either argument is null
	 * @throws IllegalArgumentException if the supplied harness set is empty
	 * @throws InvalidProposalException if the contract is invalid or disagrees with the campaign's harnesses
	 */
	public Contract parseRecorded(String proposal, Set<Harness> harnesses) throws InvalidProposalException
	{
		requireThat(proposal, "proposal").isNotNull();
		requireThat(harnesses, "harnesses").isNotEmpty();
		return parse(proposal, null, null, null, Map.of(), Map.of(), Set.copyOf(harnesses));
	}

	/**
	 * Validates contract author output that holds no salt, no trial profiles, no committed test cases and no recorded
	 * workspace files, computes the profiles, adds the committed test cases and the recorded workspace files, and
	 * converts the output to a contract.
	 *
	 * @param proposal the contract author's JSON output, without {@value #SALT}, {@value #TRIAL_PROFILES},
	 *   {@value #COMMITTED_TEST_CASES} and {@value #RECORDED_WORKSPACE_FILES}
	 * @param profiles computes the trial profiles from the proposal's requirements and tests
	 * @param salt the salt that CAT drew for the proposal
	 * @param seeds the source of the seeds that CAT adds to each generator call
	 * @param committed the test cases that earlier campaigns committed, by the identifier of the prompt test that
	 *   receives them; a prompt test that it does not name has none
	 * @param recorded the workspace files of the recorded scenarios that each prompt test cites, by the identifier of the
	 *   prompt test that receives them, each with its source; a prompt test that it does not name has none
	 * @return the contract that the proposal describes
	 * @throws NullPointerException if any of the arguments are null
	 * @throws InvalidProposalException if {@code proposal} is not valid JSON, violates the schema, holds a salt or
	 *   trial profiles, states only one of a generator call's seed and version, writes a workspace file at the path of a
	 *   workspace file that {@code recorded} gives its test, breaks a rule that the schema cannot express, or
	 *   {@code profiles} rejects it
	 */
	public Contract parse(String proposal, ProfileRule profiles, long salt, RandomGenerator seeds,
		Map<String, List<TestCase>> committed, Map<String, List<WorkspaceFile>> recorded) throws InvalidProposalException
	{
		requireThat(proposal, "proposal").isNotNull();
		requireThat(profiles, "profiles").isNotNull();
		requireThat(seeds, "seeds").isNotNull();
		requireThat(committed, "committed").isNotNull();
		requireThat(recorded, "recorded").isNotNull();
		return parse(proposal, profiles, salt, seeds, committed, recorded, Set.of());
	}

	/**
	 * The evaluator, requirements and completed tests whose model data can be read independently of contract acceptance.
	 *
	 * @param evaluator the evaluator that the proposal would freeze
	 * @param requirements the proposal's requirements, by identifier
	 * @param tests the tests that could be read, in proposal order
	 */
	public record DraftFacts(AssertionEvaluatorProfile evaluator, Map<String, Requirement> requirements,
		List<PromptTest> tests)
	{
		/**
		 * Copies the requirements and tests of a draft.
		 *
		 * @param evaluator the evaluator that the proposal would freeze
		 * @param requirements the proposal's requirements, by identifier
		 * @param tests the tests that could be read, in proposal order
		 * @throws NullPointerException if an argument or element is null
		 */
		public DraftFacts
		{
			requireThat(evaluator, "evaluator").isNotNull();
			requirements = Map.copyOf(requirements);
			tests = List.copyOf(tests);
		}
	}

	/**
	 * Reads evaluator inputs from the completed test items of a draft that failed full validation. Null test items
	 * retain the positions of tests that could not be assembled. The resulting facts cannot confirm a contract.
	 *
	 * @param draft the draft with its independently assembled tests
	 * @param seeds the source of seeds for generator calls that state none
	 * @param committed the recorded cases, by test identifier
	 * @param recorded the recorded workspace files, by test identifier
	 * @param problems receives any newly discovered problem of a completed test, with its JSON path
	 * @return the readable draft facts, or empty if the evaluator or requirements cannot be read
	 * @throws NullPointerException if an argument is null
	 */
	public Optional<DraftFacts> draftFacts(ObjectNode draft, RandomGenerator seeds, Map<String, List<TestCase>> committed,
		Map<String, List<WorkspaceFile>> recorded, List<String> problems)
	{
		requireThat(draft, "draft").isNotNull();
		requireThat(seeds, "seeds").isNotNull();
		requireThat(committed, "committed").isNotNull();
		requireThat(recorded, "recorded").isNotNull();
		requireThat(problems, "problems").isNotNull();
		List<String> conflicts = renameEarlierNames(draft);
		if (!conflicts.isEmpty())
		{
			problems.addAll(conflicts);
			return Optional.empty();
		}
		List<String> violations = derivation.violations(draft);
		if (violations.stream().anyMatch(violation -> violation.startsWith("$.requirements") ||
			violation.startsWith("$.evaluator")))
		{
			return Optional.empty();
		}
		List<String> modelProblems = new ArrayList<>();
		Builder builder = new Builder(modelProblems, seeds, committed, recorded);
		List<Requirement> requirements = builder.requirements(draft.get("requirements"));
		AssertionEvaluatorProfile evaluator = builder.evaluator(draft.get(EVALUATOR));
		if (!modelProblems.isEmpty())
			return Optional.empty();
		Map<String, Requirement> byId = new HashMap<>();
		for (Requirement requirement : requirements)
		{
			if (byId.putIfAbsent(requirement.id(), requirement) != null)
				return Optional.empty();
		}
		JsonNode items = draft.path("tests");
		if (!items.isArray())
			return Optional.empty();
		builder.takeStatedSeeds(draft);
		List<PromptTest> tests = new ArrayList<>();
		for (int i = 0; i < items.size(); ++i)
		{
			JsonNode item = items.get(i);
			if (item.isNull())
				continue;
			String location = "$.tests[" + i + "]";
			List<String> invalid = violations.stream().filter(violation -> violation.startsWith(location)).toList();
			if (!invalid.isEmpty())
			{
				problems.addAll(invalid);
				continue;
			}
			PromptTest test = builder.test(item, location);
			if (test != null && validReferences(test, location, byId, problems))
				tests.add(test);
		}
		problems.addAll(modelProblems);
		return Optional.of(new DraftFacts(evaluator, byId, tests));
	}

	/**
	 * Checks that the requirements named by a recovered prompt test are available.
	 *
	 * @param test the recovered prompt test
	 * @param location the location of the prompt test
	 * @param requirements the known requirements, by identifier
	 * @param problems receives any unmet reference
	 * @return whether the test's references are valid
	 */
	private static boolean validReferences(PromptTest test, String location, Map<String, Requirement> requirements,
		List<String> problems)
	{
		int before = problems.size();
		for (String id : test.requirementIds())
		{
			if (!requirements.containsKey(id))
				problems.add(location + ": The test '" + test.id() + "' checks an unlisted requirement '" + id + "'");
		}
		for (String id : test.absentTriggers())
		{
			Requirement requirement = requirements.get(id);
			if (requirement == null || requirement.trigger() == null)
				problems.add(location + ": The test '" + test.id() + "' names an absent trigger that does not exist: " + id);
		}
		return problems.size() == before;
	}

	/**
	 * Validates a proposal and converts it to a contract.
	 *
	 * @param proposal the JSON text
	 * @param profiles computes the trial profiles, or {@code null} to read them from the proposal
	 * @param salt the contract's salt, or {@code null} to read it from the proposal
	 * @param seeds the source of the seeds that CAT adds to each generator call, or {@code null} if each call carries
	 *   its seed and version
	 * @param committed the committed test cases that CAT adds, by prompt test identifier, to tests whose JSON holds none
	 * @param recorded the recorded workspace files that CAT adds, by prompt test identifier, to tests whose JSON holds
	 *   none
	 * @param harnesses the evaluation harnesses from the campaign header, or empty for a standalone proposal
	 * @return the contract
	 * @throws InvalidProposalException if the proposal is invalid
	 */
	private Contract parse(String proposal, ProfileRule profiles, Long salt, RandomGenerator seeds,
		Map<String, List<TestCase>> committed, Map<String, List<WorkspaceFile>> recorded, Set<Harness> harnesses)
		throws InvalidProposalException
	{
		JsonNode root;
		try
		{
			root = json.readTree(proposal);
		}
		catch (JacksonException e)
		{
			throw new InvalidProposalException(List.of("$: not valid JSON: " + e.getOriginalMessage()));
		}
		if (root == null || root.isMissingNode())
			throw new InvalidProposalException(List.of("$: not valid JSON: the proposal is empty"));

		if (root instanceof ObjectNode proposalRoot)
		{
			List<String> conflicts = renameEarlierNames(proposalRoot);
			if (!conflicts.isEmpty())
				throw new InvalidProposalException(conflicts);
		}
		SchemaValidator schema = derivation;
		if (profiles == null)
		{
			schema = validator;
			if (root.path(TRIAL_PROFILES).has(HARNESSES))
				schema = evaluated;
		}
		List<String> violations;
		if (harnesses.isEmpty())
			violations = authoredViolations(schema, root);
		else
		{
			for (JsonNode item : root.path("tests"))
			{
				if (item instanceof ObjectNode test)
					normalizeRecordedTest(test);
			}
			violations = schema.violations(root);
		}
		if (!violations.isEmpty())
			throw new InvalidProposalException(violations);

		List<String> problems = new ArrayList<>();
		Contract contract = new Builder(problems, seeds, committed, recorded).contract(root, profiles, salt, harnesses);
		if (contract == null)
			throw new InvalidProposalException(problems);
		return contract;
	}

	/**
	 * Writes a contract in the proposal schema.
	 *
	 * @param contract the contract
	 * @return the contract's JSON text
	 * @throws NullPointerException if {@code contract} is null
	 */
	public String toJson(Contract contract)
	{
		requireThat(contract, "contract").isNotNull();
		ObjectNode root = json.createObjectNode();
		ArrayNode requirements = root.putArray("requirements");
		for (Requirement requirement : contract.requirements())
			write(requirement, requirements.addObject());
		ArrayNode tests = root.putArray("tests");
		for (PromptTest test : contract.tests())
			write(test, tests.addObject());
		writeProfiles(contract.profiles(), root.putObject(TRIAL_PROFILES));
		write(contract.evaluator(), root.putObject(EVALUATOR));
		ArrayNode limitations = root.putArray("limitations");
		contract.limitations().forEach(limitations::add);
		root.put("minimum_pass_rate", contract.minimumPassRate());
		root.put(SALT, contract.salt());
		writeDependents(contract.dependents(), root);
		writeReferencedFiles(contract, root);
		writeEvaluatorSettings(contract, root);
		return json.writeValueAsString(root);
	}

	/**
	 * Writes one prompt test of a contract with the requirements that it checks, the evaluator and the dependents of the
	 * target prompt file: everything that decides how its trials run and how they are decided.
	 *
	 * @param contract the contract
	 * @param test a prompt test of {@code contract}
	 * @return the JSON text: an object whose {@code test} holds the prompt test as the proposal schema writes it,
	 *   whose {@code requirements} holds, in contract order, each requirement that the test checks, whose
	 *   {@code evaluator} holds the evaluator, whose {@code dependents}, present only when the contract lists dependents,
	 *   holds them, and whose {@code referenced_files}, present only when the contract lists referenced files, holds
	 *   them
	 * @throws NullPointerException if any of the arguments are null
	 */
	public String toJson(Contract contract, PromptTest test)
	{
		return toJson(contract, test, null);
	}

	/**
	 * Writes a prompt test definition for one harness's control trials.
	 *
	 * @param contract the contract
	 * @param test a prompt test of {@code contract}
	 * @param harness whose packaged dependents to retain, or null to retain every dependent
	 * @return the definition with the test, checked requirements, evaluator, applicable dependents and referenced files
	 * @throws NullPointerException if a required argument is null
	 */
	public String toJson(Contract contract, PromptTest test, Harness harness)
	{
		requireThat(contract, "contract").isNotNull();
		requireThat(test, "test").isNotNull();
		ObjectNode root = json.createObjectNode();
		write(test, root.putObject("test"));
		ArrayNode requirements = root.putArray("requirements");
		for (Requirement requirement : contract.requirements())
		{
			if (test.requirementIds().contains(requirement.id()))
				write(requirement, requirements.addObject());
		}
		write(contract.evaluator(), root.putObject(EVALUATOR));
		List<Dependent> dependents = contract.dependents();
		if (harness != null)
		{
			dependents = dependents.stream().
				filter(dependent -> dependent.harness().isEmpty() || dependent.harness().orElseThrow() == harness).
				toList();
		}
		writeDependents(dependents, root);
		writeReferencedFiles(contract, root);
		return json.writeValueAsString(root);
	}

	/**
	 * Writes the definition used to identify a prompt test's evaluated assertion checks, even before contract acceptance.
	 *
	 * @param test the test whose checks the definition identifies
	 * @param requirements the proposal requirements, by identifier
	 * @param evaluator the evaluator that decides the checks
	 * @return the test, the requirements it checks in its declared order, and the evaluator, as JSON
	 * @throws NullPointerException if an argument is null
	 * @throws IllegalArgumentException if a requirement that the test checks is missing
	 */
	public String evaluatedCheckDefinition(PromptTest test, Map<String, Requirement> requirements,
		AssertionEvaluatorProfile evaluator)
	{
		requireThat(test, "test").isNotNull();
		requireThat(requirements, "requirements").isNotNull();
		requireThat(evaluator, "evaluator").isNotNull();
		ObjectNode root = json.createObjectNode();
		write(test, root.putObject("test"));
		ArrayNode checked = root.putArray("requirements");
		for (String id : test.requirementIds())
		{
			Requirement requirement = requirements.get(id);
			if (requirement == null)
				throw new IllegalArgumentException("The test '" + test.id() + "' checks the missing requirement '" + id + "'");
			write(requirement, checked.addObject());
		}
		write(evaluator, root.putObject(EVALUATOR));
		return json.writeValueAsString(root);
	}

	/**
	 * Writes the project files that the target prompt file refers to in its text, if the contract lists any.
	 *
	 * @param contract the contract
	 * @param root the object that receives the {@value #REFERENCED_FILES} property
	 */
	private static void writeReferencedFiles(Contract contract, ObjectNode root)
	{
		// A contract without referenced files keeps the identity that it had before the property existed
		if (contract.referencedFiles().isEmpty())
			return;
		ArrayNode files = root.putArray(REFERENCED_FILES);
		for (Path file : contract.referencedFiles())
			files.add(PortablePaths.text(file));
	}

	/**
	 * Writes the certified assertion evaluator of each evaluated assertion, if the contract records any.
	 *
	 * @param contract the contract
	 * @param root the object that receives the {@value #EVALUATOR_SETTINGS} property
	 */
	private static void writeEvaluatorSettings(Contract contract, ObjectNode root)
	{
		// A contract without settings keeps the identity that it had before the property existed
		if (contract.evaluatorSettings().isEmpty())
			return;
		ArrayNode settings = root.putArray(EVALUATOR_SETTINGS);
		for (AssertionEvaluatorSetting setting : contract.evaluatorSettings())
		{
			ObjectNode node = settings.addObject();
			node.put("harness", setting.harness().commandName());
			node.put("test_id", setting.testId());
			node.put("assertion_id", setting.assertionId());
			node.put("agent", setting.resolution().agent());
			node.put("model", setting.resolution().model());
			node.put("effort", setting.resolution().effort());
			if (setting.reason() != null)
				node.put("reason", setting.reason());
			if (setting.tunedText() != null)
				node.put("tuned_text", setting.tunedText());
			if (setting.evidence() != null)
			{
				SelectionEvidence evidence = setting.evidence();
				ObjectNode evidenceNode = node.putObject("evidence");
				evidenceNode.put("rewrites", evidence.rewrites());
				evidenceNode.put("attempts", evidence.attempts());
				evidenceNode.put("trial_count", evidence.trialCount());
				evidenceNode.put("weaker_check", evidence.weakerCheck());
				ArrayNode replaced = evidenceNode.putArray("replaced_trials");
				for (SelectionEvidence.ReplacedTrial trial : evidence.replacedTrials())
					replaced.addObject().put("faulty_id", trial.faultyId()).put("replacement_id", trial.replacementId());
			}
		}
	}

	/**
	 * Writes an evaluator.
	 *
	 * @param evaluator the evaluator
	 * @param node the object that receives the evaluator's properties
	 */
	private void write(AssertionEvaluatorProfile evaluator, ObjectNode node)
	{
		write(evaluator.profile(), node);
		node.put("prompt", evaluator.prompt());
		// A contract confirmed before replies were evaluated on their own keeps the identity that it had
		if (evaluator.responsePrompt() != null)
			node.put("response_prompt", evaluator.responsePrompt());
		node.put(RUBRIC, evaluator.rubric());
		node.put(DECISION_RULE, evaluator.decisionRule());
		node.set("result_schema", json.readTree(evaluator.resultSchema()));
	}

	/**
	 * Writes the dependents of the target prompt file, if the contract lists any.
	 *
	 * @param selected the dependents to write in order
	 * @param root the object that receives the {@value #DEPENDENTS} property
	 */
	private static void writeDependents(List<Dependent> selected, ObjectNode root)
	{
		// A contract without dependents keeps the identity that it had before the property existed
		if (selected.isEmpty())
			return;
		ArrayNode dependents = root.putArray(DEPENDENTS);
		for (Dependent dependent : selected)
		{
			ObjectNode node = dependents.addObject();
			node.put("location", EnumNames.lowerCase(dependent.location()));
			if (dependent.plugin().isEmpty())
				node.putNull("plugin");
			else
				node.put("plugin", dependent.plugin());
			dependent.harness().ifPresent(harness -> node.put("evaluator", harness.commandName()));
			node.put("path", PortablePaths.text(dependent.path()));
			node.putNull("text");
			node.putNull("event");
			node.putNull("command");
			switch (dependent.removal())
			{
				case Dependent.WholeFile _ -> node.put("removes", "file");
				case Dependent.Span span ->
				{
					node.put("removes", "span");
					node.put("text", span.text());
				}
				case Dependent.HookRegistration hook ->
				{
					node.put("removes", "hook_registration");
					node.put("event", hook.event());
					node.put("command", hook.command());
				}
			}
			node.put("serves", dependent.serves());
		}
	}

	/**
	 * Writes one requirement.
	 *
	 * @param requirement the requirement
	 * @param node the object that receives its properties
	 */
	private static void write(Requirement requirement, ObjectNode node)
	{
		node.put("id", requirement.id());
		node.put("description", requirement.description());
		node.put("source", requirement.source());
		node.put("trigger", requirement.trigger());
		ArrayNode behaviors = node.putArray("behaviors");
		requirement.behaviors().forEach(behaviors::add);
	}

	/**
	 * Writes the trial profiles.
	 *
	 * @param profiles the trial profiles
	 * @param node the object that receives their properties
	 */
	private static void writeProfiles(TrialProfiles profiles, ObjectNode node)
	{
		if (profiles.byHarness().isEmpty())
		{
			write(profiles, node);
			return;
		}
		ArrayNode harnesses = node.putArray(HARNESSES);
		profiles.byHarness().forEach((harness, local) ->
		{
			ObjectNode entry = harnesses.addObject();
			entry.put("evaluator", harness.commandName());
			write(local, entry.putObject("profiles"));
		});
	}

	/**
	 * Writes one harness's trial profiles.
	 *
	 * @param profiles the trial profiles
	 * @param node     the object that receives their properties
	 */
	private static void write(TrialProfiles profiles, ObjectNode node)
	{
		node.put("inventory_source", profiles.inventory().source());
		ArrayNode inventory = node.putArray("inventory");
		for (TrialProfile profile : profiles.inventory().profiles())
			write(profile, inventory.addObject());
		ObjectNode ranking = node.putObject("ranking");
		ranking.put("source", profiles.ranking().source());
		ArrayNode families = ranking.putArray("families");
		profiles.ranking().families().forEach(families::add);
		ArrayNode bindings = node.putArray("bindings");
		for (ProfileBinding binding : profiles.bindings())
		{
			ObjectNode bindingNode = bindings.addObject();
			bindingNode.put("file", binding.file());
			write(binding.profile(), bindingNode);
		}
		ArrayNode restriction = node.putArray("restriction");
		for (TrialProfile pattern : profiles.restriction())
			write(pattern, restriction.addObject());
		ArrayNode described = node.putArray("described");
		for (TrialProfile pattern : profiles.described())
			write(pattern, described.addObject());
		if (profiles.scope() == null)
			node.putNull("scope");
		else
			node.put("scope", EnumNames.lowerCase(profiles.scope()));
		ArrayNode cells = node.putArray("cells");
		for (Cell cell : profiles.cells())
		{
			ObjectNode cellNode = cells.addObject();
			cellNode.put("id", cell.id());
			cellNode.put("test", cell.testId());
			write(cell.profile(), cellNode);
		}
		if (!profiles.dropped().isEmpty())
		{
			ArrayNode dropped = node.putArray("dropped");
			profiles.dropped().forEach(dropped::add);
		}
	}

	/**
	 * Writes a profile's dimensions.
	 *
	 * @param profile the profile
	 * @param node the object that receives its {@code model} and {@code effort}
	 */
	private static void write(TrialProfile profile, ObjectNode node)
	{
		node.put("model", profile.model());
		node.put("effort", profile.effort());
	}

	/**
	 * Writes the prompt test files that CAT copies from a draft.
	 *
	 * @param draft the draft record
	 * @param node  the object that receives the draft properties
	 * @throws NullPointerException if either argument is null
	 */
	public static void writeDraft(PromptTest.Draft draft, ObjectNode node)
	{
		requireThat(draft, "draft").isNotNull();
		requireThat(node, "node").isNotNull();
		node.put("directory", PortablePaths.text(draft.directory()));
		node.put("scenario", draft.scenario());
		// Omit empty optional properties to preserve the identity of older contracts
		if (!draft.copiedLinks().isEmpty())
		{
			ArrayNode links = node.putArray(COPIED_LINKS);
			for (Map.Entry<String, String> link : draft.copiedLinks().entrySet())
				links.addObject().put("path", link.getKey()).put("target", link.getValue());
		}
		if (!draft.exampleFiles().isEmpty())
		{
			ArrayNode files = node.putArray(EXAMPLE_FILES);
			Base64.Encoder encoder = Base64.getEncoder();
			for (Map.Entry<String, FileContent> file : draft.exampleFiles().entrySet())
			{
				FileContent content = file.getValue();
				files.addObject().put("path", file.getKey()).put("sha256", content.hash().hex()).
					put("content", encoder.encodeToString(content.bytes()));
			}
		}
		if (!draft.exampleDirectories().isEmpty())
		{
			ArrayNode directories = node.putArray(EXAMPLE_DIRECTORIES);
			draft.exampleDirectories().forEach(directories::add);
		}
	}

	/**
	 * Removes assertion example evidence from a serialized prompt test for a role that cannot see it.
	 *
	 * @param test the serialized test
	 * @throws NullPointerException if {@code test} is null
	 */
	public static void omitExamples(ObjectNode test)
	{
		requireThat(test, "test").isNotNull();
		if (test.get(DRAFT) instanceof ObjectNode draft)
			draft.remove(List.of(EXAMPLE_FILES, EXAMPLE_DIRECTORIES));
	}

	/**
	 * Writes one prompt test.
	 *
	 * @param test the prompt test
	 * @param node the object that receives its properties
	 */
	private static void write(PromptTest test, ObjectNode node)
	{
		node.put("id", test.id());
		node.put("risk_rank", test.riskRank().position());
		ArrayNode requirementIds = node.putArray("requirement_ids");
		test.requirementIds().forEach(requirementIds::add);
		ArrayNode absentTriggers = node.putArray("absent_triggers");
		test.absentTriggers().forEach(absentTriggers::add);
		node.put("applicability", test.applicability());
		ArrayNode turns = node.putArray("turns");
		test.turns().forEach(turns::add);
		node.put("time_limit_seconds", test.timeLimit().toSeconds());
		node.put("expected_behavior", test.expectedBehaviour());
		ArrayNode uncovered = node.putArray("uncovered_interactions");
		test.uncoveredInteractions().forEach(uncovered::add);
		ArrayNode scenarios = node.putArray(REGRESSION_SCENARIOS);
		test.regressionScenarios().forEach(scenarios::add);
		// A test without a draft directory keeps the identity that it had before the property existed
		test.draft().ifPresent(draft -> writeDraft(draft, node.putObject(DRAFT)));
		// A test without a stub directory keeps the identity that it had before the property existed
		test.stubDirectory().ifPresent(stubDirectory -> node.put(STUB_DIRECTORY, stubDirectory));
		ArrayNode workspaceFiles = node.putArray("workspace_files");
		ArrayNode recorded = null;
		for (WorkspaceFile workspaceFile : test.workspaceFiles())
		{
			ObjectNode workspaceFileNode;
			if (workspaceFile.source().isEmpty())
				workspaceFileNode = workspaceFiles.addObject();
			else
			{
				// A test without recorded workspace files keeps the identity that it had before the property existed
				if (recorded == null)
					recorded = node.putArray(RECORDED_WORKSPACE_FILES);
				workspaceFileNode = recorded.addObject();
			}
			write(workspaceFile, workspaceFileNode);
		}
		ArrayNode variables = node.putArray("variables");
		for (VariableDeclaration variable : test.variables())
		{
			ObjectNode variableNode = variables.addObject();
			variableNode.put("name", variable.name());
			variableNode.put("description", variable.description());
		}
		write(test.committedTestCases(), node.putArray(COMMITTED_TEST_CASES));
		write(test.testCases(), node.putArray("test_cases"));
		ArrayNode assertions = node.putArray("assertions");
		for (MappedAssertion mapped : test.assertions())
		{
			Assertion assertion = mapped.assertion();
			ObjectNode assertionNode = assertions.addObject();
			assertionNode.put("id", assertion.id());
			assertionNode.put("kind", EnumNames.lowerCase(assertion.kind()));
			assertionNode.put("tool", assertion.tool());
			assertionNode.put(ON_TOOL_FAILURE, EnumNames.lowerCase(assertion.onToolFailure()));
			assertionNode.put("statement", assertion.statement());
			if ((assertion.tool() == null || assertion.onToolFailure() == OnToolFailure.EVALUATOR) &&
				assertion.evaluatorReason() != null)
				assertionNode.put(EVALUATOR_REASON, assertion.evaluatorReason());
			// An assertion that declares no scope keeps the identity that its contract had before scopes existed
			if (assertion.evidenceScope() != null)
				assertionNode.put("evidence_scope", EnumNames.lowerCase(assertion.evidenceScope()));
			// An assertion without its own criteria keeps the identity that its contract had before they existed
			if (assertion.rubric() != null)
				assertionNode.put(RUBRIC, assertion.rubric());
			if (assertion.decisionRule() != null)
				assertionNode.put(DECISION_RULE, assertion.decisionRule());
			assertionNode.put("requirement_id", mapped.requirementId());
		}
	}

	/**
	 * Writes a workspace file as a stored contract holds it. A property that a file does not have is left out, so a
	 * file without it keeps the identity that it had before the property existed.
	 *
	 * @param workspaceFile the workspace file
	 * @param node          the object that receives its properties
	 * @throws NullPointerException if any of the arguments are null
	 */
	public static void write(WorkspaceFile workspaceFile, ObjectNode node)
	{
		requireThat(workspaceFile, "workspaceFile").isNotNull();
		requireThat(node, "node").isNotNull();
		node.put("path", workspaceFile.path());
		node.put("content", workspaceFile.content());
		if (!workspaceFile.source().isEmpty())
			node.put("source", workspaceFile.source());
		if (workspaceFile.link())
			node.put("link", true);
		if (workspaceFile.binary())
			node.put(BINARY, true);
		if (workspaceFile.executable())
			node.put(EXECUTABLE, true);
		else if (workspaceFile.executableRemoved())
			node.put(EXECUTABLE, false);
	}

	/**
	 * Reads a recorded workspace file that {@link #write(WorkspaceFile, ObjectNode)} wrote.
	 *
	 * @param node the recorded workspace file, which satisfies the schema
	 * @return the workspace file
	 * @throws NullPointerException     if {@code node} is null
	 * @throws IllegalArgumentException if {@link WorkspaceFile} rejects a value
	 */
	public static WorkspaceFile recordedWorkspaceFile(JsonNode node)
	{
		requireThat(node, "node").isNotNull();
		return new WorkspaceFile(node.get("path").asString(), node.get("content").asString(),
			node.get("source").asString(), node.path("link").asBoolean(false), node.path(BINARY).asBoolean(false),
			node.path(EXECUTABLE).asBoolean(false), node.has(EXECUTABLE) && !node.get(EXECUTABLE).asBoolean());
	}

	/**
	 * Writes test cases.
	 *
	 * @param testCases the test cases
	 * @param node the array that receives them
	 */
	private static void write(List<TestCase> testCases, ArrayNode node)
	{
		for (TestCase testCase : testCases)
		{
			ObjectNode testCaseNode = node.addObject();
			TestValueJson.write(testCase.values(), testCaseNode.putArray("values"));
			testCaseNode.put(TestCase.EXPECTED_OUTCOME, testCase.expectedOutcome());
			if (!testCase.boundaryClass().isEmpty())
				testCaseNode.put(ValuesFile.BOUNDARY_CLASS, testCase.boundaryClass());
		}
	}

	/**
	 * Builds a contract from a proposal that satisfies the schema, reporting rejected model values.
	 * <p>
	 * A node whose child failed is not built, so a failure is reported once, at the innermost object that is wrong.
	 * A builder method returns null after it adds a problem.
	 */
	private static final class Builder
	{
		private final List<String> problems;
		private final RandomGenerator seeds;
		private final Map<String, List<TestCase>> committed;
		private final Map<String, List<WorkspaceFile>> recorded;
		private final Set<Long> taken = new HashSet<>();

		/**
		 * Creates a builder.
		 *
		 * @param problems receives one message per rejected object
		 * @param seeds the source of the seeds that CAT adds to each generator call, or {@code null} if each call
		 *   carries its seed and version
		 * @param committed the committed test cases that CAT adds, by prompt test identifier, to tests whose JSON
		 *   holds none
		 * @param recorded the recorded workspace files that CAT adds, by prompt test identifier, to tests whose JSON holds
		 *   none
		 */
		Builder(List<String> problems, RandomGenerator seeds, Map<String, List<TestCase>> committed,
			Map<String, List<WorkspaceFile>> recorded)
		{
			this.problems = problems;
			this.seeds = seeds;
			this.committed = committed;
			this.recorded = recorded;
			for (List<TestCase> testCases : committed.values())
			{
				for (TestCase testCase : testCases)
				{
					for (TestValue value : testCase.values().values())
					{
						if (value instanceof TestValue.Generated generated)
							taken.add(generated.seed());
					}
				}
			}
		}

		/**
		 * Builds the contract.
		 *
		 * @param root the proposal
		 * @param rule computes the trial profiles, or {@code null} to read them from the proposal
		 * @param salt the contract's salt, or {@code null} to read it from the proposal
		 * @param harnesses the evaluation harnesses saved with the contract, or empty outside a campaign
		 * @return the contract, or null if a problem was added
		 */
		Contract contract(JsonNode root, ProfileRule rule, Long salt, Set<Harness> harnesses)
		{
			if (seeds != null)
				takeStatedSeeds(root);
			int problemsBefore = problems.size();
			List<Requirement> requirements = requirements(root.get("requirements"));
			List<PromptTest> tests = list(root.get("tests"), "$.tests", this::test);
			AssertionEvaluatorProfile evaluator = evaluator(root.get(EVALUATOR));
			List<Dependent> dependents = List.of();
			JsonNode dependentsNode = root.get(DEPENDENTS);
			if (dependentsNode != null && !dependentsNode.isNull())
			{
				dependents = list(dependentsNode, "$." + DEPENDENTS, (node, location) ->
					attempt(location, () -> dependent(node)));
			}
			List<Path> referencedFiles = List.of();
			JsonNode referencedNode = root.get(REFERENCED_FILES);
			if (referencedNode != null && !referencedNode.isNull())
			{
				List<Path> parsed = attempt("$." + REFERENCED_FILES,
					() -> strings(referencedNode).stream().map(Path::of).toList());
				if (parsed != null)
					referencedFiles = parsed;
			}
			List<AssertionEvaluatorSetting> evaluatorSettings = evaluatorSettings(root, rule);
			if (problems.size() > problemsBefore)
				return null;
			TrialProfiles profiles;
			if (rule == null)
				profiles = attempt("$." + TRIAL_PROFILES, () -> storedProfiles(root.get(TRIAL_PROFILES), harnesses));
			else
				profiles = attempt("$." + TRIAL_PROFILES, () -> rule.profiles(requirements, tests));
			if (profiles == null)
				return null;
			long contractSalt;
			if (salt == null)
				contractSalt = root.get(SALT).asLong();
			else
				contractSalt = salt;
			List<Dependent> contractDependents = dependents;
			List<Path> contractReferencedFiles = referencedFiles;
			List<AssertionEvaluatorSetting> contractSettings = evaluatorSettings;
			return attempt("$", () -> new Contract(requirements, tests, profiles, evaluator,
				strings(root.get("limitations")), root.get("minimum_pass_rate").decimalValue(), contractSalt,
				contractDependents, contractReferencedFiles, contractSettings));
		}

		/**
		 * Reads the certified evaluator of each assertion that has one.
		 *
		 * @param root the contract
		 * @param rule computes the trial profiles, or {@code null} to read them from the proposal
		 * @return the settings that the contract records, or none if the author derives it, because only CAT records
		 *   settings
		 */
		private List<AssertionEvaluatorSetting> evaluatorSettings(JsonNode root, ProfileRule rule)
		{
			JsonNode settingsNode = root.get(EVALUATOR_SETTINGS);
			if (rule != null || settingsNode == null || settingsNode.isNull())
				return List.of();
			return list(settingsNode, "$." + EVALUATOR_SETTINGS, (node, location) ->
				attempt(location, () -> evaluatorSetting(node)));
		}

		/**
		 * Reads the certified evaluator of one assertion.
		 *
		 * @param node the setting object
		 * @return the setting
		 * @throws IllegalArgumentException if the setting names an unknown harness or holds a blank value
		 */
		private AssertionEvaluatorSetting evaluatorSetting(JsonNode node)
		{
			String harnessName = text(node, "harness");
			Harness harness = Harness.fromCommandName(harnessName).orElseThrow(() ->
				new IllegalArgumentException("Unknown harness '" + harnessName + "'"));
			return new AssertionEvaluatorSetting(harness, text(node, "test_id"), text(node, "assertion_id"),
				new AssertionEvaluatorTierResolution(text(node, "agent"), text(node, "model"), text(node, "effort")),
				optionalText(node, "reason"), optionalText(node, "tuned_text"), evidence(node.get("evidence")));
		}

		/**
		 * Reads what evaluator selection did before it certified a tier.
		 *
		 * @param node the evidence object, or {@code null} if the setting has none
		 * @return the evidence, or {@code null} if the setting has none
		 * @throws IllegalArgumentException if a property is missing or invalid
		 */
		private static SelectionEvidence evidence(JsonNode node)
		{
			if (node == null || node.isNull())
				return null;
			List<SelectionEvidence.ReplacedTrial> replaced = new ArrayList<>();
			for (JsonNode trial : node.path("replaced_trials"))
			{
				replaced.add(new SelectionEvidence.ReplacedTrial(text(trial, "faulty_id"),
					text(trial, "replacement_id")));
			}
			return new SelectionEvidence(node.path("rewrites").asInt(), node.path("attempts").asInt(),
				node.path("trial_count").asInt(), node.path("weaker_check").asBoolean(), replaced);
		}

		/**
		 * Reads the requirements of the draft.
		 *
		 * @param nodes the requirements array
		 * @return the successfully read requirements
		 */
		private List<Requirement> requirements(JsonNode nodes)
		{
			return list(nodes, "$.requirements", (node, location) -> attempt(location, () ->
				new Requirement(text(node, "id"), text(node, "description"), text(node, "source"),
					optionalText(node, "trigger"), strings(node.get("behaviors")))));
		}

		/**
		 * Reads the evaluator that the draft would freeze.
		 *
		 * @param node the evaluator object
		 * @return the evaluator, or null if a problem was added
		 */
		private AssertionEvaluatorProfile evaluator(JsonNode node)
		{
			return attempt("$.evaluator", () -> new AssertionEvaluatorProfile(sessionProfile(node), text(node, "prompt"),
				text(node, RUBRIC), text(node, DECISION_RULE), node.get("result_schema").toString(),
				optionalText(node, "response_prompt")));
		}

		/**
		 * Adds to the taken seeds each seed that a generator call of the proposal states, so that no call that
		 * receives a new seed receives one of them.
		 *
		 * @param root the proposal
		 */
		private void takeStatedSeeds(JsonNode root)
		{
			for (JsonNode test : root.path("tests"))
			{
				for (JsonNode testCase : test.path("test_cases"))
				{
					for (JsonNode value : testCase.path("values"))
					{
						JsonNode seed = value.path("call").path("seed");
						if (seed.isIntegralNumber() && seed.canConvertToLong())
							taken.add(seed.asLong());
					}
				}
			}
		}

		/**
		 * Builds a dependent of the target prompt file.
		 *
		 * @param node an item of the {@value #DEPENDENTS} array
		 * @return the dependent
		 * @throws IllegalArgumentException if the item lacks the property that its kind of removal needs, or a model
		 *   constructor rejects a value
		 */
		private static Dependent dependent(JsonNode node)
		{
			Dependent.Location location = EnumNames.parse(text(node, "location"), Dependent.Location.class);
			String removes = text(node, "removes");
			Dependent.Removal removal = switch (removes)
			{
				case "file" -> new Dependent.WholeFile();
				case "span" -> new Dependent.Span(required(node, "text", removes));
				case "hook_registration" -> new Dependent.HookRegistration(required(node, "event", removes),
					required(node, "command", removes));
				default -> throw new IllegalArgumentException("removes must be file, span or hook_registration: " +
					removes);
			};
			String plugin = optionalText(node, "plugin");
			if (plugin == null)
				plugin = "";
			Optional<Harness> harness = Optional.ofNullable(optionalText(node, "evaluator")).map(name ->
				Harness.fromCommandName(name).orElseThrow(() ->
					new IllegalArgumentException("Unknown dependent harness '" + name + "'")));
			return new Dependent(location, plugin, Path.of(text(node, "path")), removal, text(node, "serves"),
				harness);
		}

		/**
		 * Reads a string property that a kind of removal needs.
		 *
		 * @param node the dependent
		 * @param name the name of the property
		 * @param removes the kind of removal
		 * @return the value
		 * @throws IllegalArgumentException if the value is null
		 */
		private static String required(JsonNode node, String name, String removes)
		{
			String value = optionalText(node, name);
			if (value == null)
				throw new IllegalArgumentException("A dependent that removes a " + removes + " gives " + name);
			return value;
		}

		/**
		 * Reads the profile sets, assigning an earlier individual set to the harness in its saved header.
		 *
		 * @param node       the {@value #TRIAL_PROFILES} object
		 * @param harnesses the saved evaluation harnesses, or empty for a standalone profile document
		 * @return the trial profiles
		 * @throws IllegalArgumentException if a harness assignment conflicts with the recorded scope
		 */
		private static TrialProfiles storedProfiles(JsonNode node, Set<Harness> harnesses)
		{
			if (!node.has(HARNESSES))
			{
				TrialProfiles local = profiles(node, Optional.empty());
				if (harnesses.isEmpty())
					return local;
				if (harnesses.size() != 1)
					throw new IllegalArgumentException("A shared campaign must record every harness's profiles");
				return TrialProfiles.forHarnesses(Map.of(harnesses.iterator().next(), local));
			}
			Map<Harness, TrialProfiles> assigned = new EnumMap<>(Harness.class);
			for (JsonNode entry : node.get(HARNESSES))
			{
				String name = text(entry, "evaluator");
				Harness harness = Harness.fromCommandName(name).orElseThrow(() ->
					new IllegalArgumentException("Unknown evaluation harness '" + name + "'"));
				if (assigned.put(harness, profiles(entry.get("profiles"), Optional.of(harness))) != null)
					throw new IllegalArgumentException("Repeated evaluation harness '" + name + "'");
			}
			if (!harnesses.isEmpty() && !assigned.keySet().equals(harnesses))
				throw new IllegalArgumentException("The stored profile sets do not match the campaign's evaluation harnesses");
			return TrialProfiles.forHarnesses(assigned);
		}

		/**
		 * Builds the individual trial profiles that a proposal holds.
		 *
		 * @param node      the individual trial profiles object
		 * @param harness the recorded harness, or empty before assignment
		 * @return the trial profiles
		 * @throws IllegalArgumentException if a model constructor rejects a value
		 */
		private static TrialProfiles profiles(JsonNode node, Optional<Harness> harness)
		{
			List<TrialProfile> inventory = new ArrayList<>();
			for (JsonNode profileNode : node.get("inventory"))
				inventory.add(sessionProfile(profileNode));
			List<ProfileBinding> bindings = new ArrayList<>();
			for (JsonNode bindingNode : node.get("bindings"))
				bindings.add(new ProfileBinding(text(bindingNode, "file"), profile(bindingNode)));
			List<TrialProfile> restriction = new ArrayList<>();
			for (JsonNode patternNode : node.get("restriction"))
				restriction.add(profile(patternNode));
			List<TrialProfile> described = new ArrayList<>();
			for (JsonNode patternNode : node.get("described"))
				described.add(profile(patternNode));
			JsonNode rankingNode = node.get("ranking");
			CapabilityRanking ranking = new CapabilityRanking(strings(rankingNode.get("families")),
				text(rankingNode, "source"));
			PromptCertificationScope scope = null;
			if (!node.get("scope").isNull())
				scope = EnumNames.parse(node.get("scope").asString(), PromptCertificationScope.class);
			List<Cell> cells = new ArrayList<>();
			for (JsonNode cellNode : node.get("cells"))
				cells.add(new Cell(text(cellNode, "id"), text(cellNode, "test"), sessionProfile(cellNode), harness));
			List<String> dropped = new ArrayList<>();
			if (node.has("dropped"))
				dropped.addAll(strings(node.get("dropped")));
			return new TrialProfiles(new ProfileCatalog(text(node, "inventory_source"), inventory), ranking,
				bindings, restriction, described, scope, cells, dropped);
		}

		/**
		 * Reads a pattern's dimensions, either of which may be open.
		 *
		 * @param node an object with {@code model} and {@code effort}
		 * @return the pattern
		 */
		private static TrialProfile profile(JsonNode node)
		{
			return new TrialProfile(text(node, "model"), text(node, "effort"));
		}

		/**
		 * Reads the profile that a session runs under. A stored empty effort, which stands for a model without
		 * reasoning efforts, is read as {@value TrialProfile#NO_REASONING}.
		 *
		 * @param node an object with {@code model} and {@code effort}
		 * @return the profile
		 */
		private static TrialProfile sessionProfile(JsonNode node)
		{
			return TrialProfile.stored(text(node, "model"), text(node, "effort"));
		}

		/**
		 * Builds one prompt test and its variables.
		 *
		 * @param node the prompt test
		 * @param location the location of the prompt test
		 * @return the prompt test, or null if a problem was added
		 */
		private PromptTest test(JsonNode node, String location)
		{
			int problemsBefore = problems.size();
			List<VariableDeclaration> variables = list(node.get("variables"), location + ".variables",
				(variableNode, variableLocation) -> attempt(variableLocation, () ->
					new VariableDeclaration(text(variableNode, "name"), text(variableNode, "description"))));
			List<WorkspaceFile> workspaceFiles = recordedWorkspaceFiles(node, location);
			List<WorkspaceFile> written = list(node.get("workspace_files"), location + ".workspace_files",
				(workspaceFileNode, at) -> attempt(at, () -> written(workspaceFileNode, workspaceFiles)));
			workspaceFiles.addAll(written);
			List<TestCase> committedTestCases = committed.getOrDefault(node.get("id").asString(), List.of());
			JsonNode committedNode = node.get(COMMITTED_TEST_CASES);
			if (committedNode != null)
				committedTestCases = list(committedNode, location + "." + COMMITTED_TEST_CASES, this::testCase);
			List<TestCase> testCases = list(node.get("test_cases"), location + ".test_cases", this::testCase);
			List<MappedAssertion> assertions = list(node.get("assertions"), location + ".assertions",
				this::assertion);
			if (problems.size() > problemsBefore)
				return null;
			List<TestCase> committed = committedTestCases;
			Optional<PromptTest.Draft> draft = Optional.ofNullable(node.get(DRAFT)).
				map(draftNode -> attempt(location + "." + DRAFT, () -> draft(draftNode)));
			if (problems.size() > problemsBefore)
				return null;
			PromptTest test = attempt(location, () -> new PromptTest(text(node, "id"),
				new RiskRank(node.get("risk_rank").asInt()), strings(node.get("requirement_ids")),
				strings(node.get("absent_triggers")), text(node, "applicability"), strings(node.get("turns")),
				Duration.ofSeconds(node.get("time_limit_seconds").asLong()), text(node, "expected_behavior"),
				strings(node.get("uncovered_interactions")), variables, committed, testCases, assertions,
				strings(node.get(REGRESSION_SCENARIOS)), workspaceFiles, draft,
				Optional.ofNullable(node.get(STUB_DIRECTORY)).map(stubNode -> text(node, STUB_DIRECTORY))));
			if (test == null)
				return null;
			// Delivery writes every prompt test as a scenario.md
			if (attempt(location, () -> test.scenario().render()) == null)
				return null;
			return test;
		}

		/**
		 * Reads the prompt test files from its draft record.
		 *
		 * @param node the draft object
		 * @return the draft record
		 * @throws IllegalArgumentException if the draft has an invalid path or inconsistent example evidence
		 */
		private static PromptTest.Draft draft(JsonNode node)
		{
			Map<String, String> copiedLinks = new HashMap<>();
			for (JsonNode link : node.path(COPIED_LINKS))
				copiedLinks.put(text(link, "path"), text(link, "target"));
			Map<String, FileContent> exampleFiles = new HashMap<>();
			for (JsonNode file : node.path(EXAMPLE_FILES))
			{
				String path = text(file, "path");
				FileContent content;
				try
				{
					content = new FileContent(Base64.getDecoder().decode(text(file, "content")));
				}
				catch (IllegalArgumentException e)
				{
					throw new IllegalArgumentException("The example file '" + path + "' has invalid Base64 content.", e);
				}
				if (!content.hash().hex().equals(text(file, "sha256")))
				{
					throw new IllegalArgumentException("The example file '" + path + "' does not match its SHA-256 digest.");
				}
				if (exampleFiles.putIfAbsent(path, content) != null)
					throw new IllegalArgumentException("The example file '" + path + "' appears more than once.");
			}
			Set<String> exampleDirectories = new HashSet<>();
			for (JsonNode directory : node.path(EXAMPLE_DIRECTORIES))
			{
				String path = directory.asString();
				if (!exampleDirectories.add(path))
					throw new IllegalArgumentException("The example directory '" + path + "' appears more than once.");
			}
			return new PromptTest.Draft(Path.of(text(node, "directory")), text(node, "scenario"), copiedLinks,
				exampleFiles, exampleDirectories);
		}

		/**
		 * Returns the recorded workspace files of one prompt test: those that its JSON holds, or else those that CAT adds.
		 *
		 * @param node the prompt test
		 * @param location the location of the prompt test
		 * @return a list that the caller may change, holding the workspace files that could be built
		 */
		private List<WorkspaceFile> recordedWorkspaceFiles(JsonNode node, String location)
		{
			JsonNode recordedNode = node.get(RECORDED_WORKSPACE_FILES);
			if (recordedNode == null)
				return new ArrayList<>(recorded.getOrDefault(node.get("id").asString(), List.of()));
			return list(recordedNode, location + "." + RECORDED_WORKSPACE_FILES, (workspaceFileNode, at) ->
				attempt(at, () -> recordedWorkspaceFile(workspaceFileNode)));
		}

		/**
		 * Builds a workspace file that the contract author wrote.
		 *
		 * @param node the workspace file
		 * @param recordedWorkspaceFiles the recorded workspace files of the same prompt test
		 * @return the workspace file
		 * @throws IllegalArgumentException if a recorded workspace file has the same path, or a model constructor rejects a
		 *   value
		 */
		private static WorkspaceFile written(JsonNode node, List<WorkspaceFile> recordedWorkspaceFiles)
		{
			WorkspaceFile workspaceFile = new WorkspaceFile(text(node, "path"), text(node, "content"));
			for (WorkspaceFile recordedWorkspaceFile : recordedWorkspaceFiles)
			{
				if (recordedWorkspaceFile.path().equals(workspaceFile.path()))
				{
					throw new IllegalArgumentException("CAT adds the workspace file '" + workspaceFile.path() +
						"' from the file '" + recordedWorkspaceFile.source() + "' of a cited scenario. Leave it out of " +
						"workspace_files.");
				}
			}
			return workspaceFile;
		}

		/**
		 * Builds one assertion and the requirement that it checks.
		 *
		 * @param node the assertion
		 * @param location the location of the assertion
		 * @return the assertion, or null if a problem was added
		 */
		private MappedAssertion assertion(JsonNode node, String location)
		{
			return attempt(location, () -> new MappedAssertion(new Assertion(text(node, "id"),
				EnumNames.parse(text(node, "kind"), AssertionKind.class), optionalText(node, "tool"),
				EnumNames.parse(text(node, "on_tool_failure"), OnToolFailure.class), text(node, "statement"),
				optionalText(node, EVALUATOR_REASON), evidenceScope(node), optionalText(node, RUBRIC),
				optionalText(node, DECISION_RULE)), text(node, "requirement_id")));
		}

		/**
		 * Returns the evidence scope that an assertion declares.
		 *
		 * @param node the assertion
		 * @return the scope, or {@code null} if the assertion declares none
		 */
		private EvidenceScope evidenceScope(JsonNode node)
		{
			String scope = optionalText(node, "evidence_scope");
			if (scope == null)
				return null;
			return EnumNames.parse(scope, EvidenceScope.class);
		}

		/**
		 * Builds one test case.
		 *
		 * @param node the test case
		 * @param location the location of the test case
		 * @return the test case, or null if a problem was added
		 */
		private TestCase testCase(JsonNode node, String location)
		{
			return attempt(location, () ->
			{
				Map<String, TestValue> values;
				if (seeds == null)
					values = TestValueJson.read(node.get("values"));
				else
					values = TestValueJson.readCalls(node.get("values"), seeds, taken);
				return new TestCase(values, text(node, TestCase.EXPECTED_OUTCOME),
					node.path(ValuesFile.BOUNDARY_CLASS).asString(""));
			});
		}

		/**
		 * Builds every item of an array, skipping an item that cannot be built after reporting why.
		 *
		 * @param <T> the type of item
		 * @param array the array
		 * @param location the location of the array
		 * @param builder builds one item from its node and location
		 * @return the items that could be built
		 */
		private <T> List<T> list(JsonNode array, String location, BiFunction<JsonNode, String, T> builder)
		{
			List<T> items = new ArrayList<>();
			for (int i = 0; i < array.size(); ++i)
			{
				T item = builder.apply(array.get(i), location + "[" + i + "]");
				if (item != null)
					items.add(item);
			}
			return items;
		}

		/**
		 * Runs a model-building operation and records its argument rejection.
		 *
		 * @param <T> the type of object
		 * @param location the location of the object
		 * @param construction builds the model value
		 * @return the value, or null if the operation rejected its arguments
		 */
		private <T> T attempt(String location, Supplier<T> construction)
		{
			try
			{
				return construction.get();
			}
			catch (IllegalArgumentException e)
			{
				problems.add(location + ": " + e.getMessage());
				return null;
			}
		}

		/**
		 * Reads a string property.
		 *
		 * @param node the object
		 * @param name the property name
		 * @return the string value
		 */
		private static String text(JsonNode node, String name)
		{
			return node.get(name).asString();
		}

		/**
		 * Reads a string property that may be null.
		 *
		 * @param node the object
		 * @param name the name of the property
		 * @return the value, or {@code null} if it is null
		 */
		private static String optionalText(JsonNode node, String name)
		{
			JsonNode value = node.get(name);
			if (value == null || value.isNull())
				return null;
			return value.asString();
		}

		/**
		 * Reads an array of strings.
		 *
		 * @param array the array
		 * @return its items
		 */
		private static List<String> strings(JsonNode array)
		{
			return array.valueStream().map((Function<JsonNode, String>) JsonNode::asString).toList();
		}
	}
}
