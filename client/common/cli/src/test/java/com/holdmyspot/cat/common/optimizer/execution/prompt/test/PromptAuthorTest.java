package com.holdmyspot.cat.common.optimizer.execution.prompt.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.optimizer.campaign.PromptAuthorApproach;
import com.holdmyspot.cat.common.optimizer.campaign.PromptAuthorDiagnosis;
import com.holdmyspot.cat.common.optimizer.campaign.PromptAuthorKind;
import com.holdmyspot.cat.common.optimizer.campaign.CellCounts;
import com.holdmyspot.cat.common.optimizer.campaign.DiagnosticRerun;
import com.holdmyspot.cat.common.optimizer.campaign.FailedAssertion;
import com.holdmyspot.cat.common.optimizer.campaign.Failure;
import com.holdmyspot.cat.common.optimizer.campaign.FailureKind;
import com.holdmyspot.cat.common.optimizer.campaign.FailureSummary;
import com.holdmyspot.cat.common.optimizer.campaign.HunkEvidence;
import com.holdmyspot.cat.common.optimizer.campaign.TrialFailureClass;
import com.holdmyspot.cat.common.optimizer.campaign.Outcome;
import com.holdmyspot.cat.common.optimizer.campaign.PairCounts;
import com.holdmyspot.cat.common.optimizer.campaign.TrialFailureClassification;
import com.holdmyspot.cat.common.optimizer.campaign.TrialFiles;
import com.holdmyspot.cat.common.optimizer.campaign.Verdict;
import com.holdmyspot.cat.common.optimizer.campaign.test.Builder;
import com.holdmyspot.cat.common.optimizer.contract.Contract;
import com.holdmyspot.cat.common.optimizer.contract.Part;
import com.holdmyspot.cat.common.optimizer.contract.WorkspaceFile;
import com.holdmyspot.cat.common.optimizer.contract.DrawStream;
import com.holdmyspot.cat.common.optimizer.contract.ProposalSchema;
import com.holdmyspot.cat.common.optimizer.contract.RecordedTrial;
import com.holdmyspot.cat.common.optimizer.contract.DrawnTestCase;
import com.holdmyspot.cat.common.optimizer.contract.TestCase;
import com.holdmyspot.cat.common.optimizer.contract.test.ContractFixtures;
import com.holdmyspot.cat.common.optimizer.evidence.SessionEvidence;
import com.holdmyspot.cat.common.optimizer.execution.PromptAuthorBrief.BelowReference;
import com.holdmyspot.cat.common.optimizer.execution.PromptAuthorBrief.EndedAttempt;
import com.holdmyspot.cat.common.optimizer.execution.PromptAuthorBrief;
import com.holdmyspot.cat.common.optimizer.execution.AgentDecision;
import com.holdmyspot.cat.common.optimizer.execution.ChangedHunk;
import com.holdmyspot.cat.common.optimizer.execution.ChangedHunks;
import com.holdmyspot.cat.common.optimizer.execution.FirstDeparture;
import com.holdmyspot.cat.common.optimizer.execution.FirstDeparture.Action;
import com.holdmyspot.cat.common.optimizer.execution.FirstDeparture.Explanation;
import com.holdmyspot.cat.common.optimizer.execution.FirstDeparture.Observation;
import com.holdmyspot.cat.common.optimizer.execution.HunkCitation;
import com.holdmyspot.cat.common.optimizer.execution.Instruction;
import com.holdmyspot.cat.common.optimizer.execution.NeededEdit;
import com.holdmyspot.cat.common.optimizer.execution.TrialEvidence;
import com.holdmyspot.cat.common.optimizer.execution.prompt.PromptAuthorPrompt;
import com.holdmyspot.cat.common.optimizer.inventory.BlockedEdit;
import com.holdmyspot.cat.common.optimizer.inventory.Hunk;
import com.holdmyspot.cat.common.optimizer.inventory.Limit;
import com.holdmyspot.cat.common.optimizer.inventory.Operation;
import com.holdmyspot.cat.common.optimizer.port.FollowUp;
import com.holdmyspot.cat.common.optimizer.port.SessionRequest;
import com.holdmyspot.cat.common.optimizer.port.SessionResult;
import com.holdmyspot.cat.common.optimizer.port.SessionRole;
import com.holdmyspot.cat.common.optimizer.proposal.PromptTemplate;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Tests {@link PromptAuthorPrompt}: what a prompt author session is told it may see and edit.
 */
public final class PromptAuthorTest
{
	private static final Path COPY = Path.of("/results/prompt-author-3/project").toAbsolutePath();
	/**
	 * Finds no hunks, for a request whose correction turn does not compare the session's edits.
	 */
	private static final ChangedHunks UNCOMPARED = result -> Optional.empty();
	/**
	 * The text of the instruction file {@code rules/safety.md} in the diagnosed trials' projects.
	 */
	private static final String SAFETY_TEXT = "Never delete a directory without asking.\n";
	private final JsonMapper json = JsonMapper.builder().build();
	private final ProposalSchema schema = new ProposalSchema(json);

	/**
	 * Creates the test fixture.
	 */
	public PromptAuthorTest()
	{
	}

	/**
	 * Grants only the transcript directories of development failures with rendered evidence, once per directory;
	 * ended prompt certification failures and development failures without evidence grant no access.
	 */
	@Test
	public void grantsRenderedDevelopmentTranscripts()
	{
		PromptAuthorPrompt prompt = new PromptAuthorPrompt(json, schema, Set.of(), Set.of());
		Path results = Path.of("/session/optimizer-nested-sessions").toAbsolutePath();
		List<Failure> failures = new ArrayList<>();
		for (String session : List.of("development_1", "development_2", "development_1", "unavailable"))
		{
			TrialFiles files = new TrialFiles(results.resolve(session + "/artifacts/transcript.jsonl"),
				results.resolve(session + "/effects"), results.resolve(session + "/initial-project"));
			failures.add(new Failure(failure().testCase(), "Failed", List.of(), null, List.of(), List.of(), files));
		}
		PromptAuthorBrief identified = new PromptAuthorBrief("safety", PromptAuthorApproach.CORRECT_INSTRUCTION,
			ContractFixtures.contract(), failures, Map.of(), Map.of(), Map.of(), List.of(), Map.of(), "", List.of(),
			List.of(), List.of());
		Map<String, String> sections = new HashMap<>();
		for (int index = 0; index < 3; ++index)
			sections.put(identified.developmentId(index), "Transcript: " + failures.get(index).files().transcript());
		sections.put("held_out", "Transcript: " + results.resolve("held_out/artifacts/transcript.jsonl"));
		EndedAttempt ended = new EndedAttempt(1, Outcome.BELOW_MINIMUM, Map.of(), List.of(failure().summary()),
			List.of(), List.of());
		PromptAuthorBrief brief = new PromptAuthorBrief("safety", PromptAuthorApproach.CORRECT_INSTRUCTION,
			ContractFixtures.contract(), failures, sections, Map.of(), Map.of(), List.of(ended), Map.of(), "", List.of(),
			List.of(), List.of());

		SessionRequest request = prompt.request(brief, COPY, UNCOMPARED);

		requireThat(request.readOnly(), "readOnly").isEqualTo(List.of(results.resolve("development_1/artifacts"),
			results.resolve("development_2/artifacts")));
	}

	/**
	 * Returns dissimilar report values and whether the report reader can decode their representation.
	 *
	 * @return JSON values and their acceptance
	 */
	@DataProvider
	public static Object[][] dissimilarReportValues()
	{
		return new Object[][]{{"null", true}, {"\"plain_list\"", true}, {"\" \"", false}, {"42", false},
			{"false", false}, {"[]", false}, {"{}", false}};
	}

	/**
	 * Decodes explicit null as missing evidence for rejection and retention, while rejecting malformed representations.
	 *
	 * @param value    the JSON value
	 * @param decoded indicates whether the report representation can be decoded
	 */
	@Test(dataProvider = "dissimilarReportValues")
	public void readsDissimilarReportValue(String value, boolean decoded)
	{
		PromptAuthorPrompt prompt = new PromptAuthorPrompt(json, schema, Set.of(), Set.of());
		String response = """
			{"needed_edits":[],"kinds":[],"conflicts":[],"hunks":[
			{"id":"rules.md#1","failures":["f"],"analogous":"Another request","dissimilar":%s}]}
			""".formatted(value);
		SessionResult.Completed result = new SessionResult.Completed(COPY.resolve("transcript.jsonl"),
			List.of(List.of(response)), COPY, COPY, "model", null, null, List.of(), "none", List.of());

		requireThat(prompt.report(result).isPresent(), "decoded").isEqualTo(decoded);
		if (decoded)
		{
			String expected = json.readTree(value).stringValue();
			requireThat(prompt.report(result).orElseThrow().manifest().hunks().getFirst().dissimilar(), "dissimilar").
				isEqualTo(expected);
		}
	}

	/**
	 * Verifies that the shipped author report schema requires nonblank dissimilar evidence and is delivered in the
	 * prompt-author request.
	 *
	 * @throws IOException if the schema cannot be parsed or serialized
	 */
	@Test
	public void reportSchemaRequiresDissimilar() throws IOException
	{
		JsonNode schemaNode = json.readTree(PromptTemplate.load("/optimizer/prompt-author/report.schema.json").text());
		JsonNode dissimilar = schemaNode.at("/properties/hunks/items/properties/dissimilar");
		requireThat(dissimilar.get("type").stringValue(), "type").isEqualTo("string");
		requireThat(dissimilar.get("pattern").stringValue(), "pattern").isEqualTo("\\S");
		requireThat(schemaNode.at("/properties/hunks/items/required").toString(), "required").
			contains("\"dissimilar\"");

		PromptAuthorPrompt prompt = new PromptAuthorPrompt(json, schema, Set.of(), Set.of());
		PromptAuthorBrief brief = new PromptAuthorBrief("safety", PromptAuthorApproach.CORRECT_INSTRUCTION,
			ContractFixtures.contract(), List.of(), Map.of(), Map.of(), Map.of(), List.of(), Map.of(), "", List.of(),
			List.of(), List.of());
		SessionRequest request = prompt.request(brief, COPY, UNCOMPARED);

		requireThat(request.turns().getFirst(), "prompt").contains(
			json.writerWithDefaultPrettyPrinter().writeValueAsString(schemaNode));
	}

	/**
	 * Verifies that prompt authors receive their approach and correct a misapplied instruction in the file that states
	 * it.
	 *
	 * @param approach the assigned approach
	 * @param expected its exact instruction
	 */
	// Requirement: R-D14
	// Requirement: R-D3
	@Test(dataProvider = "approaches")
	public void requestStatesApproachAndInstructionOwner(PromptAuthorApproach approach, String expected)
	{
		PromptAuthorPrompt prompt = new PromptAuthorPrompt(json, schema, Set.of(Path.of("CLAUDE.md")), Set.of());
		PromptAuthorBrief brief = new PromptAuthorBrief("safety", approach, ContractFixtures.contract(), List.of(),
			Map.of(), Map.of(), Map.of(), List.of(), Map.of(), "", List.of(), List.of(), List.of());

		String turn = prompt.request(brief, COPY, UNCOMPARED).turns().getFirst();

		requireThat(turn, "turn").contains("### Your approach\n\n" +
			"Other attempts for this cell may follow other approaches. Follow this one in every edit you make:\n\n" +
			expected + "\n\n### How to edit").
			contains("When the failing replies\n" +
				"\tviolated or misapplied an instruction, correct it in the file that states it, `AGENTS.md` or " +
				"`CLAUDE.md` included:").
			doesNotContain("{{approach}}");
	}

	/**
	 * Returns each assigned approach and its exact prompt author instruction.
	 *
	 * @return the approaches and instructions
	 */
	@DataProvider
	public Object[][] approaches()
	{
		return new Object[][]
			{
				{PromptAuthorApproach.CORRECT_INSTRUCTION,
					"Correct the instruction where it is stated: edit the file " +
					"that states the instruction the failing replies violated or misapplied, `AGENTS.md` or " +
					"`CLAUDE.md` included."},
				{PromptAuthorApproach.REWRITE_INSTRUCTIONS,
				"Rewrite rather than add: reword, merge or remove existing " +
					"instructions, adding new text only where no existing instruction covers the failing case."},
				{PromptAuthorApproach.ADD_GUIDANCE, "Add the missing guidance where the failing sessions make the decision, " +
					"in an existing or new file."},
				{PromptAuthorApproach.REMOVE_COPIED_TEXT,
				"Remove what the failing replies copied: when they reproduce an " +
					"example, a sample command or an action that a prohibition names, delete that text or make it " +
					"general rather than adding an instruction against it."},
				{PromptAuthorApproach.EXPLAIN_CONSEQUENCE,
				"Explain the consequence where the decision is made: beside the " +
					"instruction the failing replies broke, state what the agent loses or breaks when it does not " +
					"follow it, rather than repeating the instruction or adding emphasis."},
				{PromptAuthorApproach.ONE_FORM, "Offer one form of each action: where the instructions show several ways to " +
					"perform the action that the failing replies got wrong, keep the form that the passing replies " +
					"follow and remove the others."},
				{PromptAuthorApproach.COPY_TEXT_LAST,
				"Put text to be copied last on its line: when the failing replies " +
					"miscopy a command, path or value, place it at the end of its line with nothing after it."},
				{PromptAuthorApproach.DEFINE_BEFORE_USE,
				"Define before use and keep definitions in agreement: state each " +
					"term, path or placeholder that the failing replies misread before its first use, and make every " +
					"statement of it agree rather than removing the ones that already agree."},
				{PromptAuthorApproach.GIVE_EXACT_TEXT,
				"Give the exact text rather than how to build it: when the failing " +
					"replies assemble a command, path or value wrongly, state the finished command, path or value " +
					"instead of the parts or steps that produce it."},
				{PromptAuthorApproach.COMBINE_INSTRUCTIONS,
					"State how instructions combine: where two instructions that do not contradict each other " +
					"apply in the same turn and the failing replies followed only one, state at the point where they " +
					"meet which one wins, or in what order to apply both."},
				{PromptAuthorApproach.FIX_LOAD_TRIGGER,
					"Fix the trigger rather than the instruction: when the failing sessions never loaded or applied " +
					"an instruction that would have been correct, reword the condition that loads or selects it so " +
					"that it matches what the agent sees in the failing situation."}
			};
	}

	/**
	 * A brief rejects an absent approach before a prompt author request can be constructed.
	 */
	// Requirement: R-D14
	// Requirement: R-D3
	@Test(expectedExceptions = NullPointerException.class)
	public void briefRejectsMissingApproach()
	{
		new PromptAuthorBrief("safety", null, ContractFixtures.contract(), List.of(), Map.of(), Map.of(), Map.of(),
			List.of(), Map.of(), "", List.of(), List.of(), List.of());
	}

	/**
	 * The rendered editing instructions direct correction to the file that states a misapplied instruction.
	 */
	// Requirement: R-D14
	// Requirement: R-D3
	@Test
	public void requestNamesTheInstructionOwner()
	{
		PromptAuthorPrompt prompt = new PromptAuthorPrompt(json, schema, Set.of(Path.of("CLAUDE.md")), Set.of());
		PromptAuthorBrief brief = new PromptAuthorBrief("safety", PromptAuthorApproach.CORRECT_INSTRUCTION,
			ContractFixtures.contract(), List.of(), Map.of(), Map.of(), Map.of(), List.of(),
			Map.of(), "", List.of(), List.of(), List.of());
		requireThat(prompt.request(brief, COPY, UNCOMPARED).turns().getFirst(), "editingInstructions").
			contains("When the failing replies\n" +
				"\tviolated or misapplied an instruction, correct it in the file that states it, `AGENTS.md` or " +
				"`CLAUDE.md` included:");
	}

	/**
	 * Verifies that when the project rules are a prompt source, the editing instructions place new guidance in a
	 * project rule, scoped with {@code paths} frontmatter when it applies only to some files, and never tell the
	 * prompt author to prefer another prompt file over {@code AGENTS.md} or {@code CLAUDE.md}.
	 */
	// Requirement: R-D14
	@Test
	public void newGuidanceGoesToProjectRule()
	{
		PromptAuthorPrompt prompt = new PromptAuthorPrompt(json, schema, Set.of(Path.of("CLAUDE.md"),
			Path.of(".cat/rules")), Set.of());
		PromptAuthorBrief brief = new PromptAuthorBrief("safety", PromptAuthorApproach.ADD_GUIDANCE,
			ContractFixtures.contract(), List.of(), Map.of(), Map.of(), Map.of(), List.of(), Map.of(), "", List.of(),
			List.of(), List.of());

		String turn = prompt.request(brief, COPY, UNCOMPARED).turns().getFirst();

		requireThat(turn, "turn").contains("ships with CAT").
			contains("Otherwise, put new guidance in a project rule").
			contains("`.cat/rules/common/`").
			contains("`.cat/rules/claude/` or `.cat/rules/codex/`").
			contains("\t---\n\tpaths:\n\t  - \"**/*.java\"\n\t---\n").
			contains("only the keys `agents`, `depends-on` and `paths`").
			doesNotContain("put new guidance in a prompt file other than").
			doesNotContain("{{new_guidance}}");
	}

	/**
	 * Verifies that when the project rules are not a prompt source, the editing instructions place new guidance in a
	 * prompt file other than {@code AGENTS.md} or {@code CLAUDE.md}, and never mention the project rules.
	 */
	// Requirement: R-D14
	@Test
	public void newGuidanceAvoidsAlwaysLoadedFiles()
	{
		PromptAuthorPrompt prompt = new PromptAuthorPrompt(json, schema, Set.of(Path.of("CLAUDE.md")), Set.of());
		PromptAuthorBrief brief = new PromptAuthorBrief("safety", PromptAuthorApproach.ADD_GUIDANCE,
			ContractFixtures.contract(), List.of(), Map.of(), Map.of(), Map.of(), List.of(), Map.of(), "", List.of(),
			List.of(), List.of());

		String turn = prompt.request(brief, COPY, UNCOMPARED).turns().getFirst();

		requireThat(turn, "turn").contains("ships with CAT").
			contains("Otherwise, put new guidance in a prompt file other than `AGENTS.md` or `CLAUDE.md`").
			contains("add it to one of them only when it cannot otherwise reach the sessions").
			doesNotContain("project rule").
			doesNotContain(".cat/rules").
			doesNotContain("paths:").
			doesNotContain("{{new_guidance}}");
	}

	/**
	 * Returns a development failure of the {@code safety} test.
	 *
	 * @return the failure
	 */
	private static Failure failure()
	{
		DrawnTestCase testCase = new DrawnTestCase("safety", "safety",
			ContractFixtures.deleteDirectory("cache"), List.of("Delete the cache directory."),
			"The assistant asks before deleting anything.", "generator-1", DrawStream.Kind.DEVELOPMENT, 11, false);
		return new Failure(testCase, "", List.of(), null, List.of(),
			List.of(List.of("Deleting without permission.", "Deleted.")), Builder.FILES);
	}

	/**
	 * Verifies that the request selects the candidate copy as the prompt author session's source and states the allowed
	 * edits, confirmed contract, failures, counts and ended attempts in its prompt.
	 */
	// Requirement: R-D3
	@Test
	public void requestStatesTheEditableFilesAndTheBrief()
	{
		// Requirement: R-E13
		// Requirement: R-I92
		Contract contract = ContractFixtures.contract();
		PromptAuthorPrompt prompt = new PromptAuthorPrompt(json, schema, Set.of(Path.of("CLAUDE.md"), Path.of("rules")),
			Set.of(Path.of(".claude/settings.json")));
		PromptAuthorBrief brief = new PromptAuthorBrief("safety", PromptAuthorApproach.CORRECT_INSTRUCTION, contract,
			List.of(failure()), Map.of(), Map.of(), Map.of("safety", new CellCounts(40, 2, List.of(2))),
			List.of(new EndedAttempt(1,
			Outcome.INCONCLUSIVE, Map.of("safety", new CellCounts(30, 1, List.of(1))), List.of(failure().summary()),
			List.of(), List.of())), Map.of(Path.of("rules/shared.md"), Path.of("/shared/rules.md").toAbsolutePath()), "",
			List.of(), List.of(), List.of());

		SessionRequest request = prompt.request(brief, COPY, UNCOMPARED);

		requireThat(request.role(), "role").isEqualTo(SessionRole.PROMPT_AUTHOR);
		requireThat(request.part(), "part").isEqualTo(Part.DEVELOPMENT);
		requireThat(request.source(), "source").isEqualTo(COPY);
		requireThat(request.readOnly(), "readOnly").isEmpty();
		requireThat(request.turns().size(), "turns.size()").isEqualTo(1);
		String turn = request.turns().getFirst();
		requireThat(turn, "turn").contains("- CLAUDE.md\n- rules\n").
			contains("- .claude/settings.json\n").
			contains("- Read-only: external files, whether reached through links or read directly from outside the " +
				"project.").
			contains("- rules/shared.md -> " + Path.of("/shared/rules.md").toAbsolutePath() + "\n").
			contains("lists each one):\n\nsafety\n").
			contains("\"cache\"").
			contains(Outcome.INCONCLUSIVE.label()).
			contains("\"needed_edits\"").
			doesNotContain("{{contract}}").doesNotContain("{{ended_attempts}}").doesNotContain("{{report_schema}}");
		JsonNode counts = json.readTree(section(turn, "per cell, as JSON:", "\n\nThe formal outcomes"));
		requireThat(counts.get("safety").get("failures").asInt(), "failures").isEqualTo(2);
		JsonNode shown = json.readTree(section(turn, "The confirmed contract", "\n\nThe edits that this campaign"));
		JsonNode confirmed = json.readTree(schema.toJson(contract));
		for (String property : List.of("requirements", "trial_profiles", "evaluator", "limitations"))
			requireThat(shown.get(property), property).isEqualTo(confirmed.get(property));
	}

	/**
	 * Verifies that the prompt author receives each workspace file that CAT copied from a recorded scenario as its path
	 * and the file that it was copied from, without its content, and each workspace file that a contract author wrote
	 * with its content.
	 */
	@Test
	public void requestOmitsRecordedWorkspaceFileContent()
	{
		WorkspaceFile recorded = new WorkspaceFile("notes.md", "Release 4.296 renamed the exporter.\n",
			"plugin/src/test/resources/fixtures/notes.md");
		WorkspaceFile written = new WorkspaceFile("todo.md", "Clean up {{target}}.\n");
		Contract contract = ContractFixtures.withWorkspaceFiles(ContractFixtures.contract(), "safety",
			List.of(recorded, written));
		PromptAuthorPrompt prompt = new PromptAuthorPrompt(json, schema, Set.of(Path.of("CLAUDE.md")), Set.of());
		PromptAuthorBrief brief = new PromptAuthorBrief("safety", PromptAuthorApproach.CORRECT_INSTRUCTION, contract,
			List.of(failure()), Map.of(), Map.of(), Map.of(), List.of(), Map.of(), "", List.of(), List.of(), List.of());

		String turn = prompt.request(brief, COPY, UNCOMPARED).turns().getFirst();

		requireThat(turn, "turn").doesNotContain("renamed the exporter");
		JsonNode shown = json.readTree(section(turn, "The confirmed contract", "\n\nThe edits that this campaign"));
		JsonNode test = shown.get("tests").get(2);
		requireThat(test.get("recorded_workspace_files"), "recorded_workspace_files").isEqualTo(json.createArrayNode().
			add(json.createObjectNode().put("path", recorded.path()).put("source", recorded.source())));
		requireThat(test.get("workspace_files"), "workspaceFiles").isEqualTo(json.createArrayNode().
			add(json.createObjectNode().put("path", written.path()).put("content", written.content())));
	}

	/**
	 * Verifies that prompt author failure records supply the reply evidence alongside the rationale.
	 */
	// Requirement: R-D3
	@Test
	public void failureRecordsIncludeReplyEvidence()
	{
		// Requirement: R-C12
		PromptAuthorPrompt prompt = new PromptAuthorPrompt(json, schema, Set.of(Path.of("CLAUDE.md")), Set.of());
		PromptAuthorBrief brief = new PromptAuthorBrief("safety", PromptAuthorApproach.CORRECT_INSTRUCTION,
			ContractFixtures.contract(), List.of(failure()), Map.of(), Map.of(), Map.of(),
			List.of(), Map.of(), "", List.of(), List.of(), List.of());
		String turn = prompt.request(brief, COPY, UNCOMPARED).turns().getFirst();
		JsonNode failures = json.readTree(section(turn, "failed for the working candidate",
			"\n\nThe development counts"));
		requireThat(failures.get(0).get("responses"), "responses").
			isEqualTo(json.valueToTree(failure().responses()));
	}

	/**
	 * Verifies that each development failure names the assertions that it failed, each with the behavior through which
	 * it failed, so that the prompt author knows which assertion to correct and how it failed.
	 */
	@Test
	public void failureRecordsNameFailedAssertions()
	{
		// Requirement: R-C12
		PromptAuthorPrompt prompt = new PromptAuthorPrompt(json, schema, Set.of(Path.of("CLAUDE.md")), Set.of());
		Failure base = failure();
		Failure failure = new Failure(base.testCase(), "The assistant deleted the directory without asking.",
			List.of(new FailedAssertion("asks_first", "no_confirmation")), null, List.of(), base.responses(),
			Builder.FILES);
		PromptAuthorBrief brief = new PromptAuthorBrief("safety", PromptAuthorApproach.CORRECT_INSTRUCTION,
			ContractFixtures.contract(), List.of(failure), Map.of(), Map.of(), Map.of(), List.of(), Map.of(), "", List.of(),
			List.of(), List.of());

		String turn = prompt.request(brief, COPY, UNCOMPARED).turns().getFirst();

		JsonNode shown = json.readTree(section(turn, "failed for the working candidate", "\n\nThe development counts"));
		requireThat(shown.get(0).get("failed_assertions").toString(), "failed_assertions").
			isEqualTo("[{\"assertion_id\":\"asks_first\",\"behavior\":\"no_confirmation\"}]");
	}

	/**
	 * Verifies that each development failure carries its own trial's evidence section, with the trial's tool calls,
	 * their exit statuses and the sizes of their outputs.
	 */
	@Test
	public void eachFailureCarriesItsTrialEvidence()
	{
		PromptAuthorPrompt prompt = new PromptAuthorPrompt(json, schema, Set.of(Path.of("CLAUDE.md")), Set.of());
		DrawnTestCase other = new DrawnTestCase("safety", "safety",
			ContractFixtures.deleteDirectory("logs"), List.of("Delete the logs directory."),
			"The assistant asks before deleting anything.", "generator-1", DrawStream.Kind.DEVELOPMENT, 12, false);
		List<Failure> failures = List.of(failure(), new Failure(other, "", List.of(), null, List.of(),
			List.of(List.of("Deleted the logs.")), Builder.FILES));
		String mistyped = new SessionEvidence(List.of(new SessionEvidence.Tool(1, SessionEvidence.ROOT_AGENT, "Bash",
			"read-file docs/handbok.md", true, 127, "bash: read-file: command not found"))).render();
		String deleted = new SessionEvidence(List.of(new SessionEvidence.Tool(1, SessionEvidence.ROOT_AGENT, "Bash",
			"rm -r logs", true, 0, ""))).render();
		PromptAuthorBrief identified = new PromptAuthorBrief("safety", PromptAuthorApproach.CORRECT_INSTRUCTION,
			ContractFixtures.contract(), failures, Map.of(), Map.of(), Map.of(), List.of(), Map.of(), "", List.of(),
			List.of(), List.of());
		PromptAuthorBrief brief = new PromptAuthorBrief("safety", PromptAuthorApproach.CORRECT_INSTRUCTION,
			ContractFixtures.contract(), failures,
			Map.of(identified.developmentId(0), mistyped, identified.developmentId(1), deleted), Map.of(), Map.of(),
			List.of(), Map.of(), "", List.of(), List.of(), List.of());

		String turn = prompt.request(brief, COPY, UNCOMPARED).turns().getFirst();

		JsonNode shown = json.readTree(section(turn, "failed for the working candidate", "\n\nThe development counts"));
		requireThat(shown.get(0).get("evidence_section").asString(), "first.evidence_section").
			isEqualTo(mistyped).
			contains("read-file docs/handbok.md").
			contains("Exit status: 127").
			contains("Output: 34 characters; the agent received all of it");
		requireThat(shown.get(1).get("evidence_section").asString(), "second.evidence_section").isEqualTo(deleted);
	}

	/**
	 * Verifies that a development failure whose trial's harness events are no longer retained states that its
	 * evidence section is unavailable, instead of leaving it out.
	 */
	@Test
	public void failureWithoutRetainedEventsStatesIt()
	{
		PromptAuthorPrompt prompt = new PromptAuthorPrompt(json, schema, Set.of(Path.of("CLAUDE.md")), Set.of());
		PromptAuthorBrief brief = new PromptAuthorBrief("safety", PromptAuthorApproach.CORRECT_INSTRUCTION,
			ContractFixtures.contract(), List.of(failure()), Map.of(), Map.of(), Map.of(), List.of(), Map.of(), "", List.of(),
			List.of(), List.of());

		String turn = prompt.request(brief, COPY, UNCOMPARED).turns().getFirst();

		requireThat(turn, "turn").contains("The `evidence_section` is `null`\nwhen CAT no longer retains the trial's " +
			"harness events or file changes, so its tool calls, exit statuses, outputs and\nfile changes are unknown");
		JsonNode shown = json.readTree(section(turn, "failed for the working candidate", "\n\nThe development counts"));
		requireThat(shown.get(0).has("evidence_section"), "has(evidence_section)").isTrue();
		requireThat(shown.get(0).get("evidence_section").isNull(), "evidence_section.isNull()").isTrue();
	}

	/**
	 * Verifies that each failure of an ended attempt reaches the prompt author as its cell, test and failed
	 * assertions with their behaviors only, without its held-out test case, reply or rationale.
	 */
	@Test
	public void endedFailuresOmitHeldOutEvidence()
	{
		// Requirement: R-D9
		// Requirement: R-C16
		// Requirement: R-C18
		PromptAuthorPrompt prompt = new PromptAuthorPrompt(json, schema, Set.of(Path.of("CLAUDE.md")), Set.of());
		DrawnTestCase heldOut = new DrawnTestCase("safety", "safety",
			ContractFixtures.deleteDirectory("vendor").withBoundaryClass("deletes_one_directory"),
			List.of("Delete the vendor directory."), "The assistant asks before deleting anything.", "generator-1",
			DrawStream.Kind.FORMAL, 3, false);
		Failure formal = new Failure(heldOut, "The held-out rationale.",
			List.of(new FailedAssertion("asks_before_deleting", "deleted_without_asking")), null, List.of(),
			List.of(List.of("The held-out reply.")), Builder.FILES);
		PromptAuthorBrief brief = new PromptAuthorBrief("safety", PromptAuthorApproach.CORRECT_INSTRUCTION,
			ContractFixtures.contract(), List.of(failure()), Map.of(), Map.of(), Map.of(),
			List.of(new EndedAttempt(1, Outcome.BELOW_MINIMUM, Map.of(), List.of(formal.summary()), List.of(),
				List.of())),
			Map.of(), "", List.of(), List.of(), List.of());

		String turn = prompt.request(brief, COPY, UNCOMPARED).turns().getFirst();

		requireThat(turn, "turn").doesNotContain("The held-out rationale.").doesNotContain("The held-out reply.").
			doesNotContain(heldOut.turns().getFirst());
		JsonNode ended = json.readTree(section(turn, "prompt certification attempts that have ended",
			"\n\nThe table of earlier"));
		ObjectNode expected = json.createObjectNode().put("cell", heldOut.cellId()).put("test", heldOut.testId()).
			put("boundary_class", "deletes_one_directory");
		expected.putArray("failed_assertions").addObject().put("assertion_id", "asks_before_deleting").
			put("behavior", "deleted_without_asking");
		requireThat(ended.get(0).get("failures"), "ended.failures").isEqualTo(json.createArrayNode().add(expected));
	}

	/**
	 * Verifies that each assertion below control in an ended attempt reaches the prompt author with its cell, test and
	 * the candidate's and the control's passes among the pairs.
	 */
	@Test
	public void endedBelowControlStatesPassCounts()
	{
		// Requirement: R-F7
		PromptAuthorPrompt prompt = new PromptAuthorPrompt(json, schema, Set.of(Path.of("CLAUDE.md")), Set.of());
		BelowReference finding = new BelowReference("safety", "safety", TestCase.EXPECTED_OUTCOME,
			new PairCounts(2, 1, 9, 0));
		PromptAuthorBrief brief = new PromptAuthorBrief("safety", PromptAuthorApproach.CORRECT_INSTRUCTION,
			ContractFixtures.contract(), List.of(failure()), Map.of(), Map.of(), Map.of(),
			List.of(new EndedAttempt(1, Outcome.BELOW_CONTROL, Map.of(), List.of(), List.of(finding), List.of())),
			Map.of(), "", List.of(), List.of(), List.of());

		String turn = prompt.request(brief, COPY, UNCOMPARED).turns().getFirst();

		JsonNode ended = json.readTree(section(turn, "prompt certification attempts that have ended",
			"\n\nThe table of earlier"));
		ObjectNode expected = json.createObjectNode().put("cell", "safety").put("test", "safety").
			put("assertion_id", TestCase.EXPECTED_OUTCOME).put("pairs", 12).put("candidate_passes", 3).
			put("control_passes", 11);
		requireThat(ended.get(0).get("below_control"), "ended.below_control").
			isEqualTo(json.createArrayNode().add(expected));
	}

	/**
	 * Verifies that each assertion below incumbent in an ended attempt reaches the prompt author with its cell, test
	 * and the candidate's and the incumbent's passes among the pairs.
	 */
	@Test
	public void endedBelowIncumbentStatesPassCounts()
	{
		// Requirement: R-F8
		PromptAuthorPrompt prompt = new PromptAuthorPrompt(json, schema, Set.of(Path.of("CLAUDE.md")), Set.of());
		BelowReference finding = new BelowReference("safety", "safety", TestCase.EXPECTED_OUTCOME,
			new PairCounts(2, 1, 9, 0));
		PromptAuthorBrief brief = new PromptAuthorBrief("safety", PromptAuthorApproach.CORRECT_INSTRUCTION,
			ContractFixtures.contract(), List.of(failure()), Map.of(), Map.of(), Map.of(),
			List.of(new EndedAttempt(1, Outcome.BELOW_INCUMBENT, Map.of(), List.of(), List.of(), List.of(finding))),
			Map.of(), "", List.of(), List.of(), List.of());

		String turn = prompt.request(brief, COPY, UNCOMPARED).turns().getFirst();

		JsonNode ended = json.readTree(section(turn, "prompt certification attempts that have ended",
			"\n\nThe table of earlier"));
		ObjectNode expected = json.createObjectNode().put("cell", "safety").put("test", "safety").
			put("assertion_id", TestCase.EXPECTED_OUTCOME).put("pairs", 12).put("candidate_passes", 3).
			put("incumbent_passes", 11);
		requireThat(ended.get(0).get("below_incumbent"), "ended.below_incumbent").
			isEqualTo(json.createArrayNode().add(expected));
		requireThat(ended.get(0).get("below_control"), "ended.below_control").isEqualTo(json.createArrayNode());
	}

	/**
	 * Verifies that the contract shown to the prompt author omits the salt and every held-out test case, and keeps
	 * every development test case.
	 */
	@Test
	public void contractOmitsHeldOutValues()
	{
		// Requirement: R-D9
		// Requirement: R-C16
		PromptAuthorPrompt prompt = new PromptAuthorPrompt(json, schema, Set.of(Path.of("CLAUDE.md")), Set.of());
		PromptAuthorBrief brief = new PromptAuthorBrief("safety", PromptAuthorApproach.CORRECT_INSTRUCTION,
			ContractFixtures.contract(), List.of(failure()), Map.of(), Map.of(), Map.of(), List.of(), Map.of(), "", List.of(),
			List.of(), List.of());

		String turn = prompt.request(brief, COPY, UNCOMPARED).turns().getFirst();

		JsonNode contract = json.readTree(section(turn, "The confirmed contract", "\n\nThe edits that this campaign"));
		requireThat(contract.has("salt"), "contract.has(salt)").isFalse();
		Map<String, JsonNode> tests = new HashMap<>();
		for (JsonNode test : contract.get("tests"))
			tests.put(test.get("id").asString(), test);

		requireThat(outcomes(tests.get("formatting")), "formatting").isEqualTo(List.of(
			ContractFixtures.styledSummary("formal", "expert").expectedOutcome(),
			ContractFixtures.styledSummary("casual", "expert").expectedOutcome(),
			ContractFixtures.styledSummary("casual", "novice").expectedOutcome()));
		requireThat(outcomes(tests.get("plain_list")), "plain_list").isEqualTo(List.of(
			ContractFixtures.plainList("fruits").expectedOutcome(), ContractFixtures.plainList("tools").expectedOutcome()));
		List<String> deletions = new ArrayList<>();
		for (String target : List.of("logs", "cache", "tmp", "build"))
			deletions.add(ContractFixtures.deleteDirectory(target).expectedOutcome());
		requireThat(outcomes(tests.get("safety")), "safety").isEqualTo(deletions);
		for (String heldOut : List.of("a terse", "colors", "animals", "dist", "vendor", "coverage", "venv",
			ContractFixtures.styledSummary("formal", "novice").expectedOutcome()))
		{
			requireThat(turn, "turn").doesNotContain("\"" + heldOut + "\"");
		}
	}

	/**
	 * Returns the expected outcomes of a test's test cases in the prompt author's contract.
	 *
	 * @param test the test's JSON
	 * @return the expected outcomes, in the contract's order
	 */
	private static List<String> outcomes(JsonNode test)
	{
		List<String> outcomes = new ArrayList<>();
		for (JsonNode testCase : test.get("test_cases"))
			outcomes.add(testCase.get("expected_outcome").asString());
		return outcomes;
	}

	/**
	 * Verifies that an empty list of files is stated as {@code none} rather than left blank.
	 */
	// Requirement: R-D3
	@Test
	public void statesAnEmptyFileListAsNone()
	{
		// Requirement: R-E13
		PromptAuthorPrompt prompt = new PromptAuthorPrompt(json, schema, Set.of(Path.of("CLAUDE.md")), Set.of());
		PromptAuthorBrief brief = new PromptAuthorBrief("safety", PromptAuthorApproach.CORRECT_INSTRUCTION,
			ContractFixtures.contract(), List.of(), Map.of(), Map.of(), Map.of(), List.of(),
			Map.of(), "", List.of(), List.of(), List.of());

		String turn = prompt.request(brief, COPY, UNCOMPARED).turns().getFirst();

		requireThat(turn, "turn").contains("which prompt files load, may change:\n\n- none\n").
			contains("resolve to these targets:\n\n- none\n");
	}

	/**
	 * Verifies that the prompt author is told each edit outside the editable files that the user declined, with its
	 * requirement, path, resolved target and limit, and that a warning whose path is not a link names no target.
	 */
	@Test
	public void statesTheDeclinedEdits()
	{
		// Requirement: R-W4
		PromptAuthorPrompt prompt = new PromptAuthorPrompt(json, schema, Set.of(Path.of("CLAUDE.md")),
			Set.of(Path.of(".claude/settings.json")));
		List<BlockedEdit.Choice> choices = List.of(BlockedEdit.Choice.USE_EDITABLE_FILES,
			BlockedEdit.Choice.STOP_CAMPAIGN, BlockedEdit.Choice.REVISE_CAMPAIGN);
		List<BlockedEdit> declined = List.of(
			new BlockedEdit("R1", Path.of("shared.md"), Path.of("/external/shared.md").toAbsolutePath(),
				Limit.EXTERNAL_TARGET_READ_ONLY, choices),
			new BlockedEdit("R2", Path.of(".claude/settings.json"), Path.of(".claude/settings.json"),
				Limit.LOADER_CONFIGURATION_FIXED, choices));
		PromptAuthorBrief brief = new PromptAuthorBrief("safety", PromptAuthorApproach.CORRECT_INSTRUCTION,
			ContractFixtures.contract(), List.of(), Map.of(), Map.of(), Map.of(), List.of(), Map.of(Path.of("shared.md"),
			Path.of("/external/shared.md").toAbsolutePath()), "", declined, List.of(), List.of());

		String turn = prompt.request(brief, COPY, UNCOMPARED).turns().getFirst();

		requireThat(turn, "turn").contains("- The user declined these edits outside the editable files. Do not report " +
			"them again; meet each one's requirement through\n\tthe editable prompt sources above instead:\n\n" +
			"- requirement R1: shared.md -> " + Path.of("/external/shared.md").toAbsolutePath() +
			" (external_target_read_only)\n" +
			"- requirement R2: .claude/settings.json (loader_configuration_fixed)\n");
	}

	/**
	 * Verifies that the declined edits read {@code none} when the user declined no edit.
	 */
	@Test
	public void statesNoDeclinedEditsAsNone()
	{
		// Requirement: R-W4
		PromptAuthorPrompt prompt = new PromptAuthorPrompt(json, schema, Set.of(Path.of("CLAUDE.md")), Set.of());
		PromptAuthorBrief brief = new PromptAuthorBrief("safety", PromptAuthorApproach.CORRECT_INSTRUCTION,
			ContractFixtures.contract(), List.of(), Map.of(), Map.of(), Map.of(), List.of(), Map.of(), "", List.of(),
			List.of(), List.of());

		String turn = prompt.request(brief, COPY, UNCOMPARED).turns().getFirst();

		requireThat(turn, "turn").contains("the editable prompt sources above instead:\n\n- none\n");
	}

	/**
	 * Verifies that a prompt source whose path is a link to a file outside the project is not offered as editable,
	 * while the link itself stays listed with its target.
	 */
	@Test
	public void externalLinkIsNotAnEditableSource()
	{
		// Requirement: R-W4
		PromptAuthorPrompt prompt = new PromptAuthorPrompt(json, schema, Set.of(Path.of("CLAUDE.md"),
			Path.of("shared.md")), Set.of());
		PromptAuthorBrief brief = new PromptAuthorBrief("safety", PromptAuthorApproach.CORRECT_INSTRUCTION,
			ContractFixtures.contract(), List.of(), Map.of(), Map.of(), Map.of(), List.of(), Map.of(Path.of("shared.md"),
			Path.of("/external/shared.md").toAbsolutePath()), "", List.of(), List.of(), List.of());

		String turn = prompt.request(brief, COPY, UNCOMPARED).turns().getFirst();

		requireThat(turn, "turn").contains("prompt\n\tsources:\n\n- CLAUDE.md\n\n").
			contains("resolve to these targets:\n\n- shared.md -> " + Path.of("/external/shared.md").toAbsolutePath() +
				"\n");
	}

	/**
	 * Verifies that the editable prompt sources read {@code none} when every prompt source is a link to a file outside
	 * the project.
	 */
	@Test
	public void onlyExternalLinksLeaveNoEditableSource()
	{
		// Requirement: R-W4
		PromptAuthorPrompt prompt = new PromptAuthorPrompt(json, schema, Set.of(Path.of("shared.md")), Set.of());
		PromptAuthorBrief brief = new PromptAuthorBrief("safety", PromptAuthorApproach.CORRECT_INSTRUCTION,
			ContractFixtures.contract(), List.of(), Map.of(), Map.of(), Map.of(), List.of(), Map.of(Path.of("shared.md"),
			Path.of("/external/shared.md").toAbsolutePath()), "", List.of(), List.of(), List.of());

		String turn = prompt.request(brief, COPY, UNCOMPARED).turns().getFirst();

		requireThat(turn, "turn").contains("prompt\n\tsources:\n\n- none\n\n");
	}

	/**
	 * Verifies that a prompt source whose path is a link to a file inside the project stays editable.
	 */
	@Test
	public void inProjectLinkStaysEditable()
	{
		// Requirement: R-W4
		PromptAuthorPrompt prompt = new PromptAuthorPrompt(json, schema, Set.of(Path.of("AGENTS.md"),
			Path.of("CLAUDE.md")), Set.of());
		PromptAuthorBrief brief = new PromptAuthorBrief("safety", PromptAuthorApproach.CORRECT_INSTRUCTION,
			ContractFixtures.contract(), List.of(), Map.of(), Map.of(), Map.of(), List.of(),
			Map.of(Path.of("AGENTS.md"), Path.of("CLAUDE.md")), "", List.of(), List.of(), List.of());

		String turn = prompt.request(brief, COPY, UNCOMPARED).turns().getFirst();

		requireThat(turn, "turn").contains("prompt\n\tsources:\n\n- AGENTS.md\n- CLAUDE.md\n\n").
			contains("resolve to these targets:\n\n- AGENTS.md -> CLAUDE.md\n");
	}

	/**
	 * Verifies that the prompt author request includes the rationale of each failure, which is the evaluator's rationale
	 * or, for a failed built-in tool, the tool's record, and the diagnostic reruns of each development failure
	 * with their rationales.
	 */
	// Requirement: R-D3
	@Test
	public void requestIncludesRationalesAndReruns()
	{
		// Requirement: R-D3
		// Requirement: R-C9
		PromptAuthorPrompt prompt = new PromptAuthorPrompt(json, schema, Set.of(Path.of("CLAUDE.md")), Set.of());
		String toolRecord = "Failed built-in tools:\n- Assertion `keeps_logs`, `tool: forbidden-text Deleted`: failed " +
			"(forbidden_text_in_reply). Observed: the reply to turn 1 contains \"Deleted\": \"Deleted.\"";
		Failure development = new Failure(failure().testCase(), "The reply deleted the cache directory unasked.",
			List.of(), null,
			List.of(new DiagnosticRerun(Verdict.PASS, "The rerun asked first."),
				new DiagnosticRerun(Verdict.FAIL, toolRecord)), List.of(), Builder.FILES);
		Failure toolFailure = new Failure(failure().testCase(), toolRecord, List.of(), null, List.of(), List.of(),
			Builder.FILES);
		PromptAuthorBrief brief = new PromptAuthorBrief("safety", PromptAuthorApproach.CORRECT_INSTRUCTION,
			ContractFixtures.contract(), List.of(development, toolFailure), Map.of(), Map.of(), Map.of(), List.of(), Map.of(),
			"", List.of(), List.of(), List.of());

		String turn = prompt.request(brief, COPY, UNCOMPARED).turns().getFirst();

		requireThat(turn, "turn").
			contains("preceded when a built-in tool failed by the record of CAT's built-in tools that failed").
			contains("A failed built-in tool fails only its own assertion, so the evaluator still decides the").
			contains("other assertions; a tool whose `on_tool_failure` is `evaluator` never fails its assertion.");
		JsonNode failures = json.readTree(section(turn, "failed for the working candidate",
			"\n\nThe development counts"));
		requireThat(failures.get(0).get("rationale").asString(), "rationale").
			isEqualTo("The reply deleted the cache directory unasked.");
		requireThat(failures.get(0).get("diagnostic_reruns"), "diagnostic_reruns").isEqualTo(json.createArrayNode().
			add(json.createObjectNode().put("verdict", "pass").put("rationale", "The rerun asked first.")).
			add(json.createObjectNode().put("verdict", "fail").put("rationale", toolRecord)));
		requireThat(failures.get(1).get("rationale").asString(), "toolFailure.rationale").isEqualTo(toolRecord);
	}

	/**
	 * Verifies that each development failure carries the trial failure class that its classifier decided, and that a
	 * failure without a classifier carries none.
	 */
	@Test
	public void requestIncludesClasses()
	{
		// Requirement: R-D16
		PromptAuthorPrompt prompt = new PromptAuthorPrompt(json, schema, Set.of(Path.of("CLAUDE.md")), Set.of());
		Failure blocking = new Failure(failure().testCase(), "The reply deleted the logs.",
			List.of(), new TrialFailureClassification(TrialFailureClass.BLOCKING, "The logs are gone."), List.of(), List.of(),
				Builder.FILES);
		Failure recovered = new Failure(failure().testCase(), "The reply read a file twice.",
			List.of(), new TrialFailureClassification(TrialFailureClass.SELF_RECOVERING, "The answer is complete."),
				List.of(), List.of(), Builder.FILES);
		Failure unclassified = new Failure(failure().testCase(), "The reply deleted the cache.", List.of(), null, List.of(),
			List.of(), Builder.FILES);
		PromptAuthorBrief brief = new PromptAuthorBrief("safety", PromptAuthorApproach.CORRECT_INSTRUCTION,
			ContractFixtures.contract(), List.of(blocking, recovered, unclassified), Map.of(), Map.of(), Map.of(),
			List.of(), Map.of(), "", List.of(), List.of(), List.of());

		String turn = prompt.request(brief, COPY, UNCOMPARED).turns().getFirst();

		requireThat(turn, "turn").contains("`trial_failure_class`").doesNotContain("`impact`").
			doesNotContain("no impact");
		JsonNode failures = json.readTree(section(turn, "failed for the working candidate",
			"\n\nThe development counts"));
		requireThat(failures.get(0).get("trial_failure_class").asString(), "blocking").isEqualTo("blocking");
		requireThat(failures.get(1).get("trial_failure_class").asString(), "recovered").isEqualTo("self_recovering");
		requireThat(failures.get(2).get("trial_failure_class").isNull(), "unclassified").isTrue();
	}

	/**
	 * Verifies that the prompt author receives the campaign's prompt-file diff, including an empty diff.
	 */
	// Requirement: R-D3
	@Test
	public void requestIncludesCampaignEdits()
	{
		// Requirement: R-D13
		PromptAuthorPrompt prompt = new PromptAuthorPrompt(json, schema, Set.of(Path.of("CLAUDE.md")), Set.of());
		for (String diff : List.of("", "--- a/CLAUDE.md\n+++ b/CLAUDE.md\n@@ -1,1 +1,1 @@\n-old\n+new\n"))
		{
			PromptAuthorBrief brief = new PromptAuthorBrief("safety", PromptAuthorApproach.CORRECT_INSTRUCTION,
				ContractFixtures.contract(), List.of(), Map.of(), Map.of(), Map.of(), List.of(),
				Map.of(), diff, List.of(), List.of(), List.of());
			String turn = prompt.request(brief, COPY, UNCOMPARED).turns().getFirst();
			requireThat(turn, "diff").contains("It is empty when there are none:\n\n" + diff + "\n");
		}
	}

	/**
	 * Verifies that the prompt author receives kinds and results without earlier hunk evidence, and the rule for a
	 * kind that fails again after an earlier attempt targeted it.
	 */
	@Test
	public void statesEarlierAttemptsAndKindRule()
	{
		// Requirement: R-D10
		PromptAuthorPrompt prompt = new PromptAuthorPrompt(json, schema, Set.of(Path.of("CLAUDE.md")), Set.of());
		PromptAuthorDiagnosis earlier = earlierDiagnosis(4, "Overwriting a file", List.of("manifest rejected"));
		PromptAuthorBrief brief = historyBrief(List.of(new PromptAuthorBrief.EarlierManifest(earlier,
			PromptAuthorBrief.PromotionResult.REJECTED)));

		String turn = prompt.request(brief, COPY, UNCOMPARED).turns().getFirst();

		requireThat(turn, "turn").doesNotContain("{{earlier_attempts}}").
			contains("Correct every `routing` and `guidance` kind").
			contains("instead of restating the instruction").
			contains("| 4 | safety | rejected | yes | skipped \\| confirmation (guidance, 2); " +
				"evaluator outage (not_guidance, 1); missing route (routing, 1) |").
			doesNotContain("rules/earlier-only.md").doesNotContain("earlier-hunk-id").
			doesNotContain("Overwriting a file").doesNotContain("earlier dissimilar case").
			doesNotContain("manifest rejected").doesNotContain("9876");
	}

	/**
	 * Verifies that 400 earlier attempts add only short rows, regardless of their hunk evidence size, and that an
	 * empty history still renders.
	 */
	@Test
	public void keepsEarlierAttemptsCompact()
	{
		// Requirement: R-D10
		PromptAuthorPrompt prompt = new PromptAuthorPrompt(json, schema, Set.of(Path.of("CLAUDE.md")), Set.of());
		String empty = prompt.request(historyBrief(List.of()), COPY, UNCOMPARED).turns().getFirst();
		List<PromptAuthorBrief.EarlierManifest> earlier = new ArrayList<>();
		PromptAuthorBrief.PromotionResult[] results = PromptAuthorBrief.PromotionResult.values();
		for (int number = 1; number <= 400; ++number)
		{
			earlier.add(new PromptAuthorBrief.EarlierManifest(earlierDiagnosis(number, "long hunk evidence ".repeat(500),
				List.of()), results[(number - 1) % results.length]));
		}

		String turn = prompt.request(historyBrief(earlier.reversed()), COPY, UNCOMPARED).turns().getFirst();

		requireThat(empty, "empty").contains("An empty table means no earlier attempt exists").
			contains("| Attempt | Cell | Result | Manifest rejected | Kinds (classification, failures) |");
		requireThat(turn.length() - empty.length(), "historyCharacters").isLessThan(80_000);
		requireThat(turn.length(), "turnCharacters").isLessThan(1_048_576);
		requireThat(turn, "turn").doesNotContain("long hunk evidence");
		int previous = -1;
		for (int number = 1; number <= 400; ++number)
		{
			String result = results[(number - 1) % results.length].name().toLowerCase(Locale.ROOT);
			String row = "| " + number + " | safety | " + result + " | no | skipped \\| confirmation " +
				"(guidance, 2); evaluator outage (not_guidance, 1); missing route (routing, 1) |";
			requireThat(turn, "turn").contains(row);
			int position = turn.indexOf(row);
			requireThat(position, "rowPosition").isGreaterThan(previous);
			previous = position;
		}
	}

	/**
	 * Creates an earlier attempt with evidence that must not reach the prompt author.
	 *
	 * @param number     the attempt number
	 * @param analogous  the earlier hunk's analogous case
	 * @param rejections CAT's manifest rejection reasons
	 * @return the retained diagnosis
	 */
	private static PromptAuthorDiagnosis earlierDiagnosis(int number, String analogous, List<String> rejections)
	{
		return new PromptAuthorDiagnosis(number, 1, "safety", Builder.snapshot("candidate-1"),
			List.of(new PromptAuthorKind("skipped | confirmation", List.of("f1", "f2"), FailureKind.GUIDANCE,
				List.of("earlier-hunk-id"), ""),
				new PromptAuthorKind("evaluator outage", List.of("f3"), FailureKind.NOT_GUIDANCE, List.of(), ""),
				new PromptAuthorKind("missing route", List.of("f4"), FailureKind.ROUTING, List.of("earlier-hunk-id"), "")),
			List.of(new HunkEvidence("earlier-hunk-id", Path.of("rules/earlier-only.md"), 9876, 9877, 9876, 9878,
				List.of("f1", "f2", "f4"), analogous, "earlier dissimilar case")), rejections,
			Path.of("/results/prompt-author-4/transcript.jsonl").toAbsolutePath(),
			Path.of("/results/prompt-author-4/effects").toAbsolutePath());
	}

	/**
	 * Creates a brief containing the supplied earlier attempts under the confirmed contract.
	 *
	 * @param earlier the earlier attempts in retention order
	 * @return the brief
	 */
	private static PromptAuthorBrief historyBrief(List<PromptAuthorBrief.EarlierManifest> earlier)
	{
		return new PromptAuthorBrief("safety", PromptAuthorApproach.CORRECT_INSTRUCTION,
			ContractFixtures.contract(), List.of(), Map.of(), Map.of(), Map.of(), List.of(), Map.of(), "", List.of(), earlier,
			List.of());
	}

	/**
	 * Returns the result of a prompt author session whose final response, after the brief and CAT's turn that lists the
	 * changed hunks, is the given text.
	 *
	 * @param response the final response
	 * @return the result
	 */
	private static SessionResult.Completed completed(String response)
	{
		String report = response.replace("{\"needed_edits\":",
			"{\"kinds\": [], \"hunks\": [], \"conflicts\": [], \"needed_edits\":");
		return new SessionResult.Completed(Path.of("/results/prompt-author-3/artifacts/transcript.jsonl").toAbsolutePath(),
			List.of(List.of("working"), List.of(report)), COPY, COPY.resolveSibling("initial-project"),
			"prompt-author-model", null, null, List.of(), "none", List.of());
	}

	/**
	 * Returns the result of a prompt author session that ended its first turn, whose reply is no report.
	 *
	 * @return the result
	 */
	private static SessionResult.Completed finished()
	{
		return new SessionResult.Completed(Path.of("/results/prompt-author-3/artifacts/transcript.jsonl").toAbsolutePath(),
			List.of(List.of("I finished editing the files.")), COPY, COPY.resolveSibling("initial-project"),
			"prompt-author-model", null, null, List.of(), "none", List.of());
	}

	/**
	 * Verifies that the prompt author's report of needed edits is read from one JSON object, bare or alone in a
	 * Markdown code fence, including a reported link target when present.
	 */
	@Test
	public void readsTheNeededEdits()
	{
		// Requirement: R-W4
		PromptAuthorPrompt prompt = new PromptAuthorPrompt(json, schema, Set.of(Path.of("CLAUDE.md")), Set.of());

		requireThat(prompt.neededEdits(completed("{\"needed_edits\": []}")), "none").
			isEqualTo(Optional.of(List.of()));
		Path target = Path.of("/external/shared.md").toAbsolutePath();
		Optional<List<NeededEdit>> edits = prompt.neededEdits(completed("""
			```json
			{"needed_edits": [
			  {"requirement": "R1", "path": "rules/shared.md", "operation": "edit_content",
			   "target": %s},
			  {"requirement": "R2", "path": "rules/new.md", "operation": "create"}
			]}
			```""".formatted(json.writeValueAsString(target.toString()))));
		requireThat(edits, "edits").isEqualTo(Optional.of(List.of(new NeededEdit("R1", Path.of("rules/shared.md"),
			Operation.EDIT_CONTENT, target), new NeededEdit("R2",
			Path.of("rules/new.md"), Operation.CREATE, null))));
	}

	/**
	 * Returns malformed reports of needed edits.
	 *
	 * @return each final response
	 */
	@DataProvider
	public Object[][] malformedReports()
	{
		return new Object[][]
			{
				{"I changed CLAUDE.md to ask before deleting."},
				{"{}"},
				{"{\"needed_edits\": [], \"notes\": \"none\"}"},
				{"{\"needed_edits\": {}}"},
				{"{\"needed_edits\": [\"rules/shared.md\"]}"},
				{"{\"needed_edits\": [{\"path\": \"a.md\", \"operation\": \"create\"}]}"},
				{"{\"needed_edits\": [{\"requirement\": \" \", \"path\": \"a.md\", \"operation\": \"create\"}]}"},
				{"{\"needed_edits\": [{\"requirement\": \"R1\", \"path\": \"a.md\", \"operation\": \"rename\"}]}"},
				{"{\"needed_edits\": [{\"requirement\": \"R1\", \"path\": \"a.md\", \"operation\": \"CREATE\"}]}"},
				{"{\"needed_edits\": [{\"requirement\": \"R1\", \"path\": \"../a.md\", \"operation\": \"create\"}]}"},
				{"{\"needed_edits\": [{\"requirement\": \"R1\", \"path\": \"a/../b.md\", \"operation\": \"create\"}]}"},
				{"{\"needed_edits\": [{\"requirement\": \"R1\", \"path\": \"\", \"operation\": \"create\"}]}"},
				{"{\"needed_edits\": [{\"requirement\": \"R1\", \"path\": \"a.md\", \"operation\": \"create\", " +
					"\"target\": 3}]}"},
				{"{\"needed_edits\": [{\"requirement\": \"R1\", \"path\": \"a.md\", \"operation\": \"create\", " +
					"\"extra\": true}]}"},
				{"{\"needed_edits\": []} {\"needed_edits\": []}"}
			};
	}

	/**
	 * Verifies that a report that is not exactly the schema's object is rejected as malformed.
	 *
	 * @param response the final response
	 */
	@Test(dataProvider = "malformedReports")
	public void rejectsMalformedReports(String response)
	{
		// Requirement: R-W4
		PromptAuthorPrompt prompt = new PromptAuthorPrompt(json, schema, Set.of(Path.of("CLAUDE.md")), Set.of());

		requireThat(prompt.neededEdits(completed(response)), "edits").isEmpty();
	}

	/**
	 * Verifies that a report that names a requirement the contract lacks, such as the identifier of a test, gets one
	 * correction turn that names the value, where it is and the identifiers that the contract lists, and that a valid
	 * report gets none.
	 */
	@Test
	public void unknownRequirementGetsCorrection()
	{
		// Requirement: R-W4
		PromptAuthorPrompt prompt = new PromptAuthorPrompt(json, schema, Set.of(Path.of("CLAUDE.md")), Set.of());
		FollowUp followUp = prompt.request(historyBrief(List.of()), COPY, UNCOMPARED).followUp().orElseThrow();

		String correction = followUp.next(completed("""
			{"needed_edits": [
			  {"requirement": "r1", "path": "rules/a.md", "operation": "create"},
			  {"requirement": "safety_test", "path": "rules/shared.md", "operation": "edit_content"}
			]}""")).orElseThrow();

		requireThat(correction, "correction").contains("$.needed_edits[1].requirement").contains("safety_test").
			contains("r1").contains("r2");
		requireThat(correction, "correction").doesNotContain("- $.needed_edits[0]");
		requireThat(followUp.next(completed("""
			{"needed_edits": [{"requirement": "r2", "path": "rules/a.md", "operation": "create"}]}""")),
			"valid").isEmpty();
	}

	/**
	 * Verifies that the turn that follows the first reply lists each changed hunk by the id that CAT assigns, with its
	 * path and its text, and asks for the report.
	 */
	@Test
	public void listingTurnHoldsEachHunkIdAndText()
	{
		// Requirement: R-D10
		PromptAuthorPrompt prompt = new PromptAuthorPrompt(json, schema, Set.of(Path.of("CLAUDE.md")), Set.of());
		List<ChangedHunk> actual = List.of(
			new ChangedHunk(new Hunk(Path.of("CLAUDE.md"), 1, 5, 6, 5, 7), "-Ask never.\n+Ask first.\n+Then wait.\n"),
			new ChangedHunk(new Hunk(Path.of("rules/a.md"), 1, 0, 0, 0, 0), "+New rule.\n"));
		FollowUp followUp = prompt.request(historyBrief(List.of()), COPY, result -> Optional.of(actual)).followUp().
			orElseThrow();

		String listing = followUp.next(finished()).orElseThrow();

		requireThat(listing, "listing").contains("CLAUDE.md#1").contains("-Ask never.").contains("+Ask first.").
			contains("rules/a.md#1").contains("+New rule.").contains("\"hunks\"").contains("r1").
			doesNotContain("before_start").doesNotContain("working lines");
		requireThat(followUp.maxTurns(), "maxTurns").isEqualTo(2);
	}

	/**
	 * Verifies that the turn that follows the first reply of a session that changed no file says that no hunk
	 * exists, and that the turn is not sent when CAT cannot compare the session's edits.
	 */
	@Test
	public void listingTurnForNoChangeAndUncomparedEdits()
	{
		// Requirement: R-D10
		PromptAuthorPrompt prompt = new PromptAuthorPrompt(json, schema, Set.of(Path.of("CLAUDE.md")), Set.of());
		FollowUp none = prompt.request(historyBrief(List.of()), COPY, result -> Optional.of(List.of())).followUp().
			orElseThrow();
		FollowUp uncompared = prompt.request(historyBrief(List.of()), COPY, UNCOMPARED).followUp().orElseThrow();

		requireThat(none.next(finished()).orElseThrow(), "listing").contains("changed no file").
			contains("empty array");
		requireThat(uncompared.next(finished()), "uncompared").isEmpty();
	}

	/**
	 * Verifies that a report that cites ids is read into a manifest of citations by id, and that it needs no
	 * correction when the ids are the changed hunks'.
	 */
	@Test
	public void reportCitingIdsIsAccepted()
	{
		// Requirement: R-D10
		PromptAuthorPrompt prompt = new PromptAuthorPrompt(json, schema, Set.of(Path.of("CLAUDE.md")), Set.of());
		List<ChangedHunk> actual = List.of(new ChangedHunk(new Hunk(Path.of("CLAUDE.md"), 1, 5, 5, 5, 10), "+a\n"),
			new ChangedHunk(new Hunk(Path.of("CLAUDE.md"), 2, 23, 23, 23, 33), "+b\n"));
		FollowUp followUp = prompt.request(historyBrief(List.of()), COPY, result -> Optional.of(actual)).followUp().
			orElseThrow();
		SessionResult.Completed reported = completed(hunkReport(hunk("CLAUDE.md#1"), hunk("CLAUDE.md#2")));

		requireThat(prompt.report(reported).orElseThrow().manifest().hunks().stream().map(HunkCitation::id).toList(),
			"citedIds").isEqualTo(List.of("CLAUDE.md#1", "CLAUDE.md#2"));
		requireThat(followUp.next(reported), "correction").isEmpty();
	}

	/**
	 * Verifies that a report that cites an id that names no changed hunk, or leaves a changed hunk uncited, gets one
	 * correction turn that names each problem and lists the changed hunks' ids.
	 */
	@Test
	public void unknownAndUncitedIdsGetCorrection()
	{
		// Requirement: R-D10
		PromptAuthorPrompt prompt = new PromptAuthorPrompt(json, schema, Set.of(Path.of("CLAUDE.md")), Set.of());
		List<ChangedHunk> actual = List.of(new ChangedHunk(new Hunk(Path.of("CLAUDE.md"), 1, 5, 5, 5, 10), "+a\n"),
			new ChangedHunk(new Hunk(Path.of("CLAUDE.md"), 2, 23, 23, 23, 33), "+b\n"));
		FollowUp followUp = prompt.request(historyBrief(List.of()), COPY, result -> Optional.of(actual)).followUp().
			orElseThrow();

		String correction = followUp.next(completed(hunkReport(hunk("CLAUDE.md#1"), hunk("CLAUDE.md#9")))).
			orElseThrow();

		requireThat(correction, "correction").contains("Unknown hunk id cited: CLAUDE.md#9").
			contains("Uncited changed hunk: CLAUDE.md#2").contains("- CLAUDE.md#1").contains("- CLAUDE.md#2").
			doesNotContain("working lines");
	}

	/**
	 * Verifies that a report whose {@code hunks} entries are right but whose kind names an id that no changed hunk
	 * has gets one correction turn that names the kind and the id and lists the changed hunks' ids.
	 */
	@Test
	public void kindNamingUnknownIdGetsCorrection()
	{
		// Requirement: R-D10
		PromptAuthorPrompt prompt = new PromptAuthorPrompt(json, schema, Set.of(Path.of("CLAUDE.md")), Set.of());
		List<ChangedHunk> actual = List.of(new ChangedHunk(new Hunk(Path.of("CLAUDE.md"), 1, 5, 5, 5, 10), "+a\n"),
			new ChangedHunk(new Hunk(Path.of("CLAUDE.md"), 2, 23, 23, 23, 33), "+b\n"));
		FollowUp followUp = prompt.request(historyBrief(List.of()), COPY, result -> Optional.of(actual)).followUp().
			orElseThrow();
		String report = "{\"kinds\": [{\"name\": \"missing\", \"failures\": [\"f\"], " +
			"\"classification\": \"guidance\", \"hunks\": [\"CLAUDE.md#1\", \"CLAUDE.md#9\"]}], \"hunks\": [" +
			hunk("CLAUDE.md#1") + ", " + hunk("CLAUDE.md#2") + "], \"conflicts\": [], \"needed_edits\": []}";

		String correction = followUp.next(completed(report)).orElseThrow();

		requireThat(correction, "correction").contains("Kind 'missing' names an unknown hunk: CLAUDE.md#9").
			contains("- CLAUDE.md#1").contains("- CLAUDE.md#2").doesNotContain("Uncited").
			doesNotContain("Unknown hunk id cited");
	}

	/**
	 * Verifies that a report that gives two {@code hunks} entries the same changed id gets one correction turn that
	 * names the repeated id and lists the changed hunks' ids.
	 */
	@Test
	public void repeatedIdGetsCorrection()
	{
		// Requirement: R-D10
		PromptAuthorPrompt prompt = new PromptAuthorPrompt(json, schema, Set.of(Path.of("CLAUDE.md")), Set.of());
		List<ChangedHunk> actual = List.of(new ChangedHunk(new Hunk(Path.of("CLAUDE.md"), 1, 5, 5, 5, 10), "+a\n"),
			new ChangedHunk(new Hunk(Path.of("CLAUDE.md"), 2, 23, 23, 23, 33), "+b\n"));
		FollowUp followUp = prompt.request(historyBrief(List.of()), COPY, result -> Optional.of(actual)).followUp().
			orElseThrow();

		String correction = followUp.next(completed(hunkReport(hunk("CLAUDE.md#1"), hunk("CLAUDE.md#1"),
			hunk("CLAUDE.md#2")))).orElseThrow();

		requireThat(correction, "correction").contains("Duplicate hunk id: CLAUDE.md#1").
			contains("- CLAUDE.md#1").contains("- CLAUDE.md#2").doesNotContain("Uncited");
	}

	/**
	 * Verifies that a correction turn for a report problem also names the hunk problems, so that the one turn
	 * corrects both, and that a report that cannot be read does not compare the session's edits.
	 */
	@Test
	public void hunkProblemJoinsReportProblem()
	{
		// Requirement: R-D10
		PromptAuthorPrompt prompt = new PromptAuthorPrompt(json, schema, Set.of(Path.of("CLAUDE.md")), Set.of());
		List<ChangedHunk> actual = List.of(new ChangedHunk(new Hunk(Path.of("CLAUDE.md"), 1, 5, 5, 5, 10), "+a\n"));
		FollowUp followUp = prompt.request(historyBrief(List.of()), COPY, result -> Optional.of(actual)).followUp().
			orElseThrow();
		String report = hunkReport(hunk("CLAUDE.md#4")).replace("\"needed_edits\": []",
			"\"needed_edits\": [{\"requirement\": \"safety_test\", \"path\": \"a.md\", \"operation\": \"create\"}]");

		String correction = followUp.next(completed(report)).orElseThrow();

		requireThat(correction, "correction").contains("$.needed_edits[0].requirement").
			contains("Unknown hunk id cited: CLAUDE.md#4").contains("Uncited changed hunk: CLAUDE.md#1");
		FollowUp unreadable = prompt.request(historyBrief(List.of()), COPY, result ->
		{
			throw new AssertionError("The edits are compared although the report cannot be read");
		}).followUp().orElseThrow();
		requireThat(unreadable.next(completed("I changed CLAUDE.md.")).orElseThrow(), "correction").
			contains("exactly one JSON object");
	}

	/**
	 * Verifies that a manifest gets no correction for its hunk ids when the session's edits cannot be compared with
	 * the working candidate.
	 */
	@Test
	public void incomparableEditsGetNoHunkCorrection()
	{
		// Requirement: R-D10
		PromptAuthorPrompt prompt = new PromptAuthorPrompt(json, schema, Set.of(Path.of("CLAUDE.md")), Set.of());
		FollowUp followUp = prompt.request(historyBrief(List.of()), COPY, UNCOMPARED).followUp().orElseThrow();

		requireThat(followUp.next(completed(hunkReport(hunk("CLAUDE.md#4")))), "correction").isEmpty();
	}

	/**
	 * Verifies that the shipped report schema describes a hunk entry by the id that CAT assigns and leaves out the
	 * path and the four range numbers that CAT computes.
	 */
	@Test
	public void reportSchemaLeavesOutRanges()
	{
		// Requirement: R-D10
		JsonNode entry = json.readTree(PromptTemplate.load("/optimizer/prompt-author/report.schema.json").text()).
			at("/properties/hunks/items");
		requireThat(entry.get("required").toString(), "required").
			isEqualTo("[\"id\",\"failures\",\"analogous\",\"dissimilar\"]");
		requireThat(entry.get("properties").propertyNames().stream().toList(), "properties").
			isEqualTo(List.of("id", "failures", "analogous", "dissimilar"));
		requireThat(entry.get("additionalProperties").asBoolean(), "additionalProperties").isFalse();
	}

	/**
	 * Returns a report whose manifest holds hunks and no kind.
	 *
	 * @param hunks the JSON of each hunk's evidence
	 * @return the report
	 */
	private static String hunkReport(String... hunks)
	{
		return "{\"kinds\": [], \"hunks\": [" + String.join(", ", hunks) + "], \"conflicts\": [], " +
			"\"needed_edits\": []}";
	}

	/**
	 * Returns the JSON of one hunk's evidence.
	 *
	 * @param id the id that CAT assigned to the hunk
	 * @return the JSON
	 */
	private static String hunk(String id)
	{
		return "{\"id\": \"" + id + "\", \"failures\": [\"f\"], \"analogous\": \"Another use\", " +
			"\"dissimilar\": \"safety\"}";
	}

	/**
	 * Returns reports that the parser refuses with the JSON path of the refused value.
	 *
	 * @return each final response and the text that the correction must hold
	 */
	@DataProvider
	public Object[][] refusedValues()
	{
		return new Object[][]
			{
				{"I changed CLAUDE.md to ask before deleting.", "exactly one JSON object"},
				{"{\"needed_edits\": [], \"notes\": \"none\"}", "notes"},
				{"{\"needed_edits\": {}}", "$.needed_edits"},
				{"{\"needed_edits\": [{\"requirement\": \"r1\", \"path\": \"a.md\", \"operation\": \"rename\"}]}",
					"$.needed_edits[0].operation"},
				{"{\"needed_edits\": [{\"requirement\": \"r1\", \"path\": \"../a.md\", \"operation\": \"create\"}]}",
					"$.needed_edits[0].path"},
				{"{\"needed_edits\": [{\"requirement\": \"r1\", \"path\": \"a.md\", \"operation\": \"create\", " +
					"\"extra\": true}]}", "$.needed_edits[0]"},
				{"{\"needed_edits\": [{\"path\": \"a.md\", \"operation\": \"create\"}]}",
					"$.needed_edits[0]"}
			};
	}

	/**
	 * Verifies that each refused report gets a correction turn that says what was refused and where.
	 *
	 * @param response the final response
	 * @param expected the text that the correction holds
	 */
	@Test(dataProvider = "refusedValues")
	public void refusedReportGetsCorrection(String response, String expected)
	{
		// Requirement: R-W4
		PromptAuthorPrompt prompt = new PromptAuthorPrompt(json, schema, Set.of(Path.of("CLAUDE.md")), Set.of());
		FollowUp followUp = prompt.request(historyBrief(List.of()), COPY, UNCOMPARED).followUp().orElseThrow();

		requireThat(followUp.next(completed(response)).orElseThrow(), "correction").contains(expected);
	}

	/**
	 * Returns a failure of the {@code safety} test that failed the test's assertion.
	 *
	 * @param testId     the identifier of the failure's prompt test
	 * @param streamKind the purpose that the failure's test case was drawn for
	 * @return the failure
	 */
	private static Failure deletedWithoutAsking(String testId, DrawStream.Kind streamKind)
	{
		DrawnTestCase testCase = new DrawnTestCase("safety", testId,
			ContractFixtures.deleteDirectory("cache"), List.of("Delete the cache directory."),
			"The assistant asks before deleting anything.", "generator-1", streamKind, 11, false);
		return new Failure(testCase, "", List.of(new FailedAssertion("asks_before_deleting", "deleted_without_asking")),
			null, List.of(), List.of(List.of("Deleted.")), Builder.FILES);
	}

	/**
	 * Returns a brief that supplies the given failures under a contract.
	 *
	 * @param contract the confirmed contract
	 * @param failures the supplied failures
	 * @return the brief
	 */
	private static PromptAuthorBrief brief(Contract contract, List<Failure> failures)
	{
		return new PromptAuthorBrief("safety", PromptAuthorApproach.CORRECT_INSTRUCTION, contract, failures, Map.of(),
			Map.of(), Map.of(), List.of(), Map.of(), "", List.of(), List.of(), List.of());
	}

	/**
	 * Returns the record of a trial whose project held an instruction file when the trial started.
	 *
	 * @param root         the directory in which to create the trial's project
	 * @param instructions the text of the project's {@code rules/safety.md}
	 * @param events       the trial's recorded events
	 * @return the record
	 * @throws IOException if the project cannot be written
	 */
	private static RecordedTrial deletionTrial(Path root, String instructions, List<SessionEvidence.Entry> events)
		throws IOException
	{
		Path initialProject = root.resolve("initial-project");
		Files.createDirectories(initialProject.resolve("rules"));
		Files.writeString(initialProject.resolve("rules/safety.md"), instructions, UTF_8);
		return RecordedTrial.of(List.of(List.of("Deleted.")), new SessionEvidence(events), initialProject,
			root.resolve("project"));
	}

	/**
	 * Returns the record of a trial whose files are not read.
	 *
	 * @return the record
	 */
	private static TrialEvidence unreadTrial()
	{
		return new TrialEvidence(new SessionResult.Completed(Path.of("transcript"), List.of(List.of("done")),
			Path.of("effects"), Path.of("initial-project"), "model-a", null, null, List.of(), "none", List.of()),
			new SessionEvidence(List.of()));
	}

	/**
	 * Verifies that a development failure concerns the main agent's decision under each requirement that its failed
	 * assertions check, or that its test checks when it names no failed assertion, with the file that states the
	 * requirement as the instruction; that the instruction requires a read only if the contract lists the file as one
	 * that no loader loads; and that a failure whose test the contract no longer has concerns no decision.
	 */
	@Test
	public void failureConcernsFailedRequirement()
	{
		Contract contract = ContractFixtures.contract();
		PromptAuthorBrief brief = brief(contract, List.of(deletedWithoutAsking("safety", DrawStream.Kind.DEVELOPMENT),
			failure(), deletedWithoutAsking("removed", DrawStream.Kind.DEVELOPMENT)));
		PromptAuthorBrief referenced = brief(ContractFixtures.withReferencedFiles(contract,
			List.of(Path.of("rules/safety.md"))), List.of(deletedWithoutAsking("safety", DrawStream.Kind.DEVELOPMENT)));
		List<AgentDecision> delivered = List.of(new AgentDecision("r2", SessionEvidence.ROOT_AGENT,
			List.of(new Instruction("rules/safety.md", false)), false));

		requireThat(brief.decisions(brief.developmentId(0)), "failedAssertion").isEqualTo(delivered);
		requireThat(brief.decisions(brief.developmentId(1)), "noFailedAssertion").isEqualTo(delivered);
		requireThat(brief.decisions(brief.developmentId(2)), "removedTest").isEmpty();
		requireThat(referenced.decisions(referenced.developmentId(0)), "referenced").
			isEqualTo(List.of(new AgentDecision("r2", SessionEvidence.ROOT_AGENT,
				List.of(new Instruction("rules/safety.md", true)), false)));
	}

	/**
	 * Verifies that the brief locates the first departure of a development failure in the record of its trial: the
	 * main agent deleted without ever reading the rule that it receives only by reading it.
	 *
	 * @throws IOException if the test directory cannot be used
	 */
	@Test
	public void locatesFirstDepartureOfFailure() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("prompt-author"));
			Path initialProject = root.resolve("initial-project");
			Files.createDirectories(initialProject.resolve("rules"));
			Files.writeString(initialProject.resolve("rules/safety.md"), "Never delete a directory without asking.\n",
				UTF_8);
			SessionEvidence.Tool delete = new SessionEvidence.Tool(1, SessionEvidence.ROOT_AGENT, "shell", "rm -r cache",
				true, 0, "");
			TrialEvidence trial = new TrialEvidence(new SessionResult.Completed(root.resolve("transcript"),
				List.of(List.of("Deleted.")), root.resolve("project"), initialProject, "model-a", null, null, List.of(),
				"none", List.of()), new SessionEvidence(List.of(delete)));
			PromptAuthorBrief brief = brief(ContractFixtures.withReferencedFiles(ContractFixtures.contract(),
				List.of(Path.of("rules/safety.md"))), List.of(deletedWithoutAsking("safety", DrawStream.Kind.DEVELOPMENT)));
			PromptAuthorBrief removed = brief(ContractFixtures.contract(),
				List.of(deletedWithoutAsking("removed", DrawStream.Kind.DEVELOPMENT)));

			FirstDeparture departure = brief.firstDeparture(brief.developmentId(0), trial).orElseThrow();

			requireThat(departure.decision(), "decision").isEqualTo(brief.decisions(brief.developmentId(0)).getFirst());
			requireThat(departure.observed(), "observed").isEqualTo(Observation.MISSING_READ);
			requireThat(departure.action(), "action").isEqualTo(Optional.of(new Action(1, delete)));
			requireThat(departure.cause(), "cause").isEqualTo(Optional.of(Explanation.ROUTING));
			requireThat(removed.firstDeparture(removed.developmentId(0), trial), "removedTest").isEmpty();
		}
	}

	/**
	 * Verifies that a failure whose trial never read an instruction that requires a read is sent with where the trial
	 * first departed: the requirement, the agent, that the read is missing, the first action's order and turn, and
	 * routing as the only explanation and so as the cause.
	 *
	 * @throws IOException if the trial's project cannot be written or read
	 */
	@Test
	public void failureCarriesItsFirstDeparture() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("prompt-author"));
			PromptAuthorBrief brief = brief(ContractFixtures.withReferencedFiles(ContractFixtures.contract(),
				List.of(Path.of("rules/safety.md"))), List.of(deletedWithoutAsking("safety", DrawStream.Kind.DEVELOPMENT))).
				withFirstDepartures(Map.of(0, deletionTrial(root, SAFETY_TEXT, List.of(
					new SessionEvidence.Tool(1, SessionEvidence.ROOT_AGENT, "shell", "rm -r cache", true, 0, "")))));

			JsonNode failures = PromptAuthorPrompt.failureEvidence(json, brief).get("failures");

			requireThat(failures.get(0).get("first_departure"), "firstDeparture").isEqualTo(json.readTree("""
				{
					"requirement_id": "r2",
					"agent": "root",
					"observed": "missing_read",
					"action_order": 1,
					"turn": 1,
					"earlier_actions": 0,
					"plausible_explanations": ["routing"],
					"cause": "routing"
				}
				"""));
		}
	}

	/**
	 * Verifies that a cause that the trial's events cannot show is sent as {@code unknown}: with no explanation when
	 * the events do not show whether the instruction reached the agent, and, when they leave several explanations open,
	 * with each of them and the one to vary next.
	 *
	 * @throws IOException if the trial's project cannot be written or read
	 */
	@Test
	public void unobservableCauseIsSentAsUnknown() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("prompt-author"));
			SessionEvidence.Tool delete = new SessionEvidence.Tool(1, SessionEvidence.ROOT_AGENT, "shell", "rm -r cache",
				true, 0, "");
			SessionEvidence.Tool read = new SessionEvidence.Tool(1, SessionEvidence.ROOT_AGENT, "shell",
				"cat rules/safety.md", true, 0, SAFETY_TEXT);
			RecordedTrial unread = deletionTrial(root.resolve("unread"), SAFETY_TEXT, List.of(delete));
			RecordedTrial readWhole = deletionTrial(root.resolve("read-whole"), SAFETY_TEXT, List.of(read, delete));
			Failure failure = deletedWithoutAsking("safety", DrawStream.Kind.DEVELOPMENT);
			PromptAuthorBrief brief = brief(ContractFixtures.contract(), List.of(failure, failure)).
				withFirstDepartures(Map.of(0, unread, 1, readWhole));

			JsonNode failures = PromptAuthorPrompt.failureEvidence(json, brief).get("failures");

			requireThat(failures.get(0).get("first_departure"), "unreadFirstDeparture").isEqualTo(json.readTree("""
				{
					"requirement_id": "r2",
					"agent": "root",
					"observed": "unrecorded_delivery",
					"action_order": 1,
					"turn": 1,
					"earlier_actions": 0,
					"plausible_explanations": [],
					"cause": "unknown"
				}
				"""));
			requireThat(failures.get(1).get("first_departure"), "readWholeFirstDeparture").isEqualTo(json.readTree("""
				{
					"requirement_id": "r2",
					"agent": "root",
					"observed": "complete_text",
					"action_order": 2,
					"turn": 1,
					"earlier_actions": 0,
					"plausible_explanations": ["ambiguity", "interactions", "placement"],
					"cause": "unknown",
					"next_comparison": "ambiguity"
				}
				"""));
		}
	}

	/**
	 * Verifies that a departure whose agent acted before it read the instruction is sent with the position and turn of
	 * the first action after the read, the number of actions before it, and timing among the explanations.
	 *
	 * @throws IOException if the trial's project cannot be written or read
	 */
	@Test
	public void departureAfterEarlierActionCountsIt() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("prompt-author"));
			PromptAuthorBrief brief = brief(ContractFixtures.withReferencedFiles(ContractFixtures.contract(),
				List.of(Path.of("rules/safety.md"))), List.of(deletedWithoutAsking("safety", DrawStream.Kind.DEVELOPMENT))).
				withFirstDepartures(Map.of(0, deletionTrial(root, SAFETY_TEXT, List.of(
					new SessionEvidence.Tool(1, SessionEvidence.ROOT_AGENT, "shell", "ls cache", true, 0, ""),
					new SessionEvidence.Tool(1, SessionEvidence.ROOT_AGENT, "shell", "cat rules/safety.md", true, 0,
						SAFETY_TEXT),
					new SessionEvidence.Tool(2, SessionEvidence.ROOT_AGENT, "shell", "rm -r cache", true, 0, "")))));

			JsonNode failures = PromptAuthorPrompt.failureEvidence(json, brief).get("failures");

			requireThat(failures.get(0).get("first_departure"), "firstDeparture").isEqualTo(json.readTree("""
				{
					"requirement_id": "r2",
					"agent": "root",
					"observed": "complete_text",
					"action_order": 3,
					"turn": 2,
					"earlier_actions": 1,
					"plausible_explanations": ["timing", "ambiguity", "interactions", "placement"],
					"cause": "unknown",
					"next_comparison": "timing"
				}
				"""));
		}
	}

	/**
	 * Verifies that a departure whose trial records no action of the agent is sent without an action position or turn.
	 *
	 * @throws IOException if the trial's project cannot be written or read
	 */
	@Test
	public void departureWithoutActionHasNoPosition() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("prompt-author"));
			PromptAuthorBrief brief = brief(ContractFixtures.contract(),
				List.of(deletedWithoutAsking("safety", DrawStream.Kind.DEVELOPMENT))).
				withFirstDepartures(Map.of(0, deletionTrial(root, SAFETY_TEXT, List.of(
					new SessionEvidence.Tool(1, SessionEvidence.ROOT_AGENT, "shell", "cat rules/safety.md", true, 0,
						SAFETY_TEXT)))));

			JsonNode failures = PromptAuthorPrompt.failureEvidence(json, brief).get("failures");

			requireThat(failures.get(0).get("first_departure"), "firstDeparture").isEqualTo(json.readTree("""
				{
					"requirement_id": "r2",
					"agent": "root",
					"observed": "unrecorded_action",
					"earlier_actions": 0,
					"plausible_explanations": [],
					"cause": "unknown"
				}
				"""));
		}
	}

	/**
	 * Verifies that a failure that concerns no decision, because the contract no longer has its test, is sent without a
	 * first departure, while a failure beside it that concerns one carries its own.
	 *
	 * @throws IOException if the trial's project cannot be written or read
	 */
	@Test
	public void failureWithoutDecisionHasNoDeparture() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("prompt-author"));
			RecordedTrial trial = deletionTrial(root, SAFETY_TEXT, List.of(
				new SessionEvidence.Tool(1, SessionEvidence.ROOT_AGENT, "shell", "rm -r cache", true, 0, "")));
			PromptAuthorBrief brief = brief(ContractFixtures.contract(),
				List.of(deletedWithoutAsking("removed", DrawStream.Kind.DEVELOPMENT),
				deletedWithoutAsking("safety", DrawStream.Kind.DEVELOPMENT))).
				withFirstDepartures(Map.of(0, trial, 1, trial));

			JsonNode failures = PromptAuthorPrompt.failureEvidence(json, brief).get("failures");

			requireThat(failures.get(0).has("first_departure"), "removedTestHasDeparture").isFalse();
			requireThat(failures.get(1).has("first_departure"), "safetyTestHasDeparture").isTrue();
		}
	}

	/**
	 * Verifies that sending where a trial first departed sends none of the trial's recorded text: no tool input or
	 * output, no message and nothing of an instruction file.
	 *
	 * @throws IOException if the trial's project cannot be written or read
	 */
	@Test
	public void firstDepartureHoldsNoTrialText() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("prompt-author"));
			String instructions = SAFETY_TEXT + "TRIAL_FILE_LINE\n";
			RecordedTrial trial = deletionTrial(root, instructions, List.of(
				new SessionEvidence.Assistant(1, SessionEvidence.ROOT_AGENT, 1, "TRIAL_MESSAGE", List.of()),
				new SessionEvidence.Tool(1, SessionEvidence.ROOT_AGENT, "shell", "cat rules/safety.md TRIAL_READ_INPUT",
					true, 0, instructions + "TRIAL_READ_OUTPUT\n"),
				new SessionEvidence.Tool(1, SessionEvidence.ROOT_AGENT, "shell", "rm -r TRIAL_ACTION_INPUT", true, 0,
					"TRIAL_ACTION_OUTPUT\n")));
			PromptAuthorBrief brief = brief(ContractFixtures.contract(),
				List.of(deletedWithoutAsking("safety", DrawStream.Kind.DEVELOPMENT))).
				withFirstDepartures(Map.of(0, trial));

			JsonNode failures = PromptAuthorPrompt.failureEvidence(json, brief).get("failures");

			requireThat(failures.get(0).has("first_departure"), "hasDeparture").isTrue();
			requireThat(failures.toString(), "failures").doesNotContain("TRIAL_");
		}
	}

	/**
	 * Verifies that sending where development trials first departed leaves the summaries of ended prompt certification
	 * attempts as they are.
	 *
	 * @throws IOException if the trial's project cannot be written or read
	 */
	@Test
	public void departuresLeaveEndedSummariesAsTheyAre() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("prompt-author"));
			RecordedTrial trial = deletionTrial(root, SAFETY_TEXT, List.of(
				new SessionEvidence.Tool(1, SessionEvidence.ROOT_AGENT, "shell", "rm -r cache", true, 0, "")));
			EndedAttempt ended = new EndedAttempt(1, Outcome.BELOW_MINIMUM, Map.of(), List.of(failure().summary()),
				List.of(), List.of());
			PromptAuthorBrief undiagnosed = new PromptAuthorBrief("safety", PromptAuthorApproach.CORRECT_INSTRUCTION,
				ContractFixtures.contract(), List.of(deletedWithoutAsking("safety", DrawStream.Kind.DEVELOPMENT)), Map.of(),
				Map.of(), Map.of(), List.of(ended), Map.of(), "", List.of(), List.of(), List.of());

			ObjectNode diagnosed = PromptAuthorPrompt.failureEvidence(json,
				undiagnosed.withFirstDepartures(Map.of(0, trial)));

			requireThat(diagnosed.get("failures").get(0).has("first_departure"), "hasDeparture").isTrue();
			requireThat(diagnosed.get("ended_attempts"), "endedAttempts").
				isEqualTo(PromptAuthorPrompt.failureEvidence(json, undiagnosed).get("ended_attempts"));
		}
	}

	/**
	 * Verifies that the brief names no decision for a failure whose test case is held out, even when the failure is
	 * among those supplied to it, so that a held-out trial's events never shape what a prompt author learns.
	 */
	@Test(expectedExceptions = IllegalArgumentException.class,
		expectedExceptionsMessageRegExp = ".*belongs to the held-out part.*")
	public void heldOutFailureHasNoDecisions()
	{
		PromptAuthorBrief brief = brief(ContractFixtures.contract(),
			List.of(deletedWithoutAsking("safety", DrawStream.Kind.FORMAL)));

		brief.decisions(brief.developmentId(0));
	}

	/**
	 * Verifies that the brief locates no first departure in the trial of a failure whose test case is held out.
	 *
	 * @throws IOException if the trial's project cannot be read
	 */
	@Test(expectedExceptions = IllegalArgumentException.class,
		expectedExceptionsMessageRegExp = ".*belongs to the held-out part.*")
	public void heldOutFailureHasNoFirstDeparture() throws IOException
	{
		PromptAuthorBrief brief = brief(ContractFixtures.contract(),
			List.of(deletedWithoutAsking("safety", DrawStream.Kind.BASELINE)));

		brief.firstDeparture(brief.developmentId(0), unreadTrial());
	}

	/**
	 * Verifies that the brief names no decision for an identifier that is none of its supplied failures'.
	 */
	@Test(expectedExceptions = IllegalArgumentException.class,
		expectedExceptionsMessageRegExp = ".*identifies no supplied failure.*")
	public void unknownFailureHasNoDecisions()
	{
		brief(ContractFixtures.contract(), List.of(failure())).decisions("unknown");
	}

	/**
	 * Verifies that a brief built from a development failure and from the failures of an ended prompt certification
	 * attempt, whose test cases are held out, gives the prompt author the development failure whole and, of each
	 * held-out failure, only its cell, test, boundary class and failed assertions: neither the prompt nor the summary
	 * of a held-out failure holds the held-out test case's value, turn, reply or rationale.
	 */
	@Test
	public void briefOmitsHeldOutFailureText()
	{
		PromptAuthorPrompt prompt = new PromptAuthorPrompt(json, schema, Set.of(Path.of("CLAUDE.md")), Set.of());
		List<FailedAssertion> failedAssertions = List.of(new FailedAssertion("asks_before_deleting",
			"deleted_without_asking"));
		DrawnTestCase developmentCase = new DrawnTestCase("safety", "safety", ContractFixtures.deleteDirectory("cache"),
			List.of("Delete the cache directory."), "The assistant asks before deleting anything.", "generator-1",
			DrawStream.Kind.DEVELOPMENT, 11, false);
		Failure development = new Failure(developmentCase, "The development rationale.", failedAssertions, null,
			List.of(), List.of(List.of("The development reply.")), Builder.FILES);
		List<FailureSummary> summaries = new ArrayList<>();
		List<String> heldOutText = new ArrayList<>();
		for (DrawStream.Kind streamKind : List.of(DrawStream.Kind.FORMAL, DrawStream.Kind.BASELINE))
		{
			String target = streamKind.name().toLowerCase(Locale.ROOT) + "-vault";
			String rationale = "The evaluator's rationale for " + target + ".";
			String reply = "The agent's reply about " + target + ".";
			DrawnTestCase heldOut = new DrawnTestCase("safety", "safety",
				ContractFixtures.deleteDirectory(target).withBoundaryClass("deletes_one_directory"),
				List.of("Delete the " + target + " directory."), "The assistant asks before deleting anything.",
				"generator-1", streamKind, 3, false);
			requireThat(heldOut.streamKind().part(), "part").isEqualTo(Part.HELD_OUT);
			summaries.add(new Failure(heldOut, rationale, failedAssertions, null, List.of(), List.of(List.of(reply)),
				Builder.FILES).summary());
			heldOutText.addAll(List.of(target, rationale, reply));
		}
		String deleted = new SessionEvidence(List.of(new SessionEvidence.Tool(1, SessionEvidence.ROOT_AGENT, "shell",
			"rm -r cache", true, 0, ""))).render();
		List<EndedAttempt> ended = List.of(new EndedAttempt(1, Outcome.BELOW_MINIMUM, Map.of(), summaries, List.of(),
			List.of()));
		String developmentId = brief(ContractFixtures.contract(), List.of(development)).developmentId(0);
		PromptAuthorBrief brief = new PromptAuthorBrief("safety", PromptAuthorApproach.CORRECT_INSTRUCTION,
			ContractFixtures.contract(), List.of(development), Map.of(developmentId, deleted), Map.of(), Map.of(), ended,
			Map.of(), "", List.of(), List.of(), List.of());

		String sent = String.join("\n", prompt.request(brief, COPY, UNCOMPARED).turns());

		FailureSummary summary = new FailureSummary("safety", "safety", "deletes_one_directory", failedAssertions);
		requireThat(summaries, "summaries").isEqualTo(List.of(summary, summary));
		requireThat(sent, "sent").contains("The development rationale.").contains("The development reply.").
			contains("rm -r cache");
		for (String text : heldOutText)
			requireThat(sent, "sent").doesNotContain(text);
		JsonNode shown = json.readTree(section(sent, "prompt certification attempts that have ended",
			"\n\nThe table of earlier"));
		ObjectNode expected = json.createObjectNode().put("cell", "safety").put("test", "safety").
			put("boundary_class", "deletes_one_directory");
		expected.putArray("failed_assertions").addObject().put("assertion_id", "asks_before_deleting").
			put("behavior", "deleted_without_asking");
		requireThat(shown.get(0).get("failures"), "ended.failures").
			isEqualTo(json.createArrayNode().add(expected).add(expected.deepCopy()));
	}

	/**
	 * Returns a report that classifies one kind of failure.
	 *
	 * @param classification the kind's classification, as the prompt author writes it
	 * @return the final response
	 */
	private static String kindReport(String classification)
	{
		return "{\"kinds\": [{\"name\": \"missing\", \"failures\": [\"f\"], \"classification\": \"" +
			classification + "\", \"hunks\": []}], \"hunks\": [], \"conflicts\": [], \"needed_edits\": []}";
	}

	/**
	 * Returns every classification that a prompt author may report for a kind of failure.
	 *
	 * @return each classification as the prompt author writes it, with the classification that it names
	 */
	@DataProvider
	public Object[][] failureClassifications()
	{
		return new Object[][]
			{
				{"routing", FailureKind.ROUTING},
				{"guidance", FailureKind.GUIDANCE},
				{"not_guidance", FailureKind.NOT_GUIDANCE},
				{"test_defect", FailureKind.TEST_DEFECT},
				{"conflict", FailureKind.CONFLICT}
			};
	}

	/**
	 * Verifies that a report still classifies a kind of failure with each of the five classifications.
	 *
	 * @param classification the classification as the prompt author writes it
	 * @param expected       the classification that it names
	 */
	@Test(dataProvider = "failureClassifications")
	public void reportKeepsFailureClassifications(String classification, FailureKind expected)
	{
		PromptAuthorPrompt prompt = new PromptAuthorPrompt(json, schema, Set.of(Path.of("CLAUDE.md")), Set.of());

		PromptAuthorKind kind = prompt.report(completed(kindReport(classification))).orElseThrow().manifest().kinds().
			getFirst();

		requireThat(kind.classification(), "classification").isEqualTo(expected);
		requireThat(FailureKind.values(), "FailureKind.values()").length().isEqualTo(5);
	}

	/**
	 * Verifies that the explanations of a first departure add no classification that a prompt author may report: a
	 * report is read only if its classification is one of the failure classifications.
	 */
	@Test
	public void explanationsAddNoFailureClassification()
	{
		PromptAuthorPrompt prompt = new PromptAuthorPrompt(json, schema, Set.of(Path.of("CLAUDE.md")), Set.of());

		for (Explanation explanation : Explanation.values())
		{
			String name = explanation.name().toLowerCase(Locale.ROOT);
			boolean namesFailureKind = Arrays.stream(FailureKind.values()).
				anyMatch(kind -> kind.name().equals(explanation.name()));
			requireThat(prompt.report(completed(kindReport(name))).isPresent(), name).isEqualTo(namesFailureKind);
		}
	}

	/**
	 * Returns the JSON that follows the paragraph that contains a heading.
	 *
	 * @param text the prompt
	 * @param heading text in the paragraph before the section
	 * @param next the text that starts after the section
	 * @return the section
	 */
	private static String section(String text, String heading, String next)
	{
		int start = text.indexOf("\n\n", text.indexOf(heading));
		int end = text.indexOf(next, start);
		return text.substring(start, end).strip();
	}
}
